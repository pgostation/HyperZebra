import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32C;

/**
 * The data channels' transport (RFC 8831): SCTP (RFC 9260) inside DTLS. What the channels need of it: the association's
 * start from either side, messages cut into chunks and put together again, ordered or not, acknowledged and sent again, the
 * congestion window, and partial reliability (RFC 3758: a message of a channel that does not repeat is given up when it is
 * lost). The channels are agreed on beforehand (RtcPeer: 0 reliable and ordered, 1 neither), so there is no DCEP.
 *
 * Everything is done holding the connection's lock.
 */
final class RtcSctp {
	interface Listener {
		void send(byte[] packet);
		void open();
		void message(int stream, int protocol, byte[] data);
		void closed(String why);
	}
	private static final int DATA = 0, INIT = 1, INIT_ACK = 2, SACK = 3, HEARTBEAT = 4, HEARTBEAT_ACK = 5, ABORT = 6, SHUTDOWN = 7, SHUTDOWN_ACK = 8, COOKIE_ECHO = 10, COOKIE_ACK = 11,
		SHUTDOWN_COMPLETE = 14, RE_CONFIG = 130, FORWARD_TSN = 192;
	private static final int PORT = 5000, MTU = 1150, PIECE = MTU - 28;
	/** what may wait in this side's memory before the other is told to stop */
	private static final int WINDOW = 4 << 20;
	/** the largest message taken (the room's frames are 16 KB, RtcRoom) */
	private static final int MAX_MESSAGE = 1 << 20;

	private final boolean active;
	private final Listener listener;
	private final SecureRandom random = new SecureRandom();
	private final int myTag;
	private int peerTag;
	private boolean started, open, over, peerForwards;
	private byte[] myCookie, peerCookie;
	private long againAt;
	private int repeats;

	RtcSctp(boolean active, Listener listener) {
		this.active = active; this.listener = listener;
		int t; do t = random.nextInt(); while (t == 0);
		myTag = t;
		nextTsn = random.nextInt();
		acked = forwardPoint = nextTsn - 1;
		firstTsn = nextTsn;
	}
	private final int firstTsn;

	boolean isOpen() { return open && !over; }

	/** DTLS is done. The active side begins; the other waits a moment for it (browsers always begin) */
	void start(long now) { if (started) return; started = true; againAt = active ? now : now + 1500; tick(now); }

	// ---------------------------------------------------------------- packets

	private static int s32(byte[] b, int at) { return (b[at] & 0xff) << 24 | (b[at + 1] & 0xff) << 16 | (b[at + 2] & 0xff) << 8 | b[at + 3] & 0xff; }
	private static int u16(byte[] b, int at) { return (b[at] & 0xff) << 8 | b[at + 1] & 0xff; }
	private static void put32(byte[] b, int at, int v) { b[at] = (byte) (v >> 24); b[at + 1] = (byte) (v >> 16); b[at + 2] = (byte) (v >> 8); b[at + 3] = (byte) v; }
	private static void put16(byte[] b, int at, int v) { b[at] = (byte) (v >> 8); b[at + 1] = (byte) v; }
	/** a before b, as the numbers go round */
	private static boolean before(int a, int b) { return a - b < 0; }

	private static byte[] chunk(int type, int flags, byte[] value) {
		byte[] c = new byte[4 + value.length + 3 & ~3];
		c[0] = (byte) type; c[1] = (byte) flags;
		put16(c, 2, 4 + value.length);
		System.arraycopy(value, 0, c, 4, value.length);
		return c;
	}
	private void packet(int tag, byte[] chunks, int length) {
		byte[] p = new byte[12 + length];
		put16(p, 0, PORT); put16(p, 2, PORT);
		put32(p, 4, tag);
		System.arraycopy(chunks, 0, p, 12, length);
		CRC32C crc = new CRC32C();
		crc.update(p);
		put32(p, 8, Integer.reverseBytes((int) crc.getValue()));
		listener.send(p);
	}
	private void packet(int tag, byte[] chunk) { packet(tag, chunk, chunk.length); }

	void receive(byte[] b, int off, int len, long now) {
		if (over || len < 16) return;
		byte[] p = Arrays.copyOfRange(b, off, off + len);
		int sum = s32(p, 8), tag = s32(p, 4);
		put32(p, 8, 0);
		CRC32C crc = new CRC32C();
		crc.update(p);
		if (Integer.reverseBytes((int) crc.getValue()) != sum) return;
		if (tag != myTag && !(tag == 0 && p[12] == INIT)) return;
		boolean data = false;
		for (int at = 12; at + 4 <= len && !over; ) {
			int type = p[at] & 0xff, flags = p[at + 1] & 0xff, n = u16(p, at + 2);
			if (n < 4 || at + n > len) break;
			byte[] v = Arrays.copyOfRange(p, at + 4, at + n);
			switch (type) {
				case DATA: if (open) data |= took(flags, v); break;
				case INIT: init(v); break;
				case INIT_ACK: initAck(v, now); break;
				case COOKIE_ECHO: if (myCookie != null && Arrays.equals(myCookie, v)) { packet(peerTag, chunk(COOKIE_ACK, 0, new byte[0])); opened(now); } break;
				case COOKIE_ACK: if (peerCookie != null) opened(now); break;
				case SACK: if (open && v.length >= 12) sack(v, now); break;
				case HEARTBEAT: if (peerTag != 0) packet(peerTag, chunk(HEARTBEAT_ACK, 0, v)); break;
				case FORWARD_TSN: if (open && v.length >= 4) { forwarded(v); data = true; } break;
				case RE_CONFIG: reconfig(v); break;
				case ABORT: end("the other side ended the connection"); break;
				case SHUTDOWN: packet(peerTag, chunk(SHUTDOWN_ACK, 0, new byte[0])); end(""); break;
				case SHUTDOWN_ACK: packet(peerTag, chunk(SHUTDOWN_COMPLETE, 0, new byte[0])); end(""); break;
				default: break;
			}
			at += n + 3 & ~3;
		}
		if (data && !over) sendSack();
		if (open) pump(now);
	}
	private void end(String why) { if (over) return; over = true; listener.closed(why); }

	// ---------------------------------------------------------------- the start

	private byte[] hello() {
		byte[] v = new byte[16 + 4 + 8];
		put32(v, 0, myTag); put32(v, 4, WINDOW);
		put16(v, 8, 1024); put16(v, 10, 1024);
		put32(v, 12, firstTsn);
		put16(v, 16, 0xC000); put16(v, 18, 4); // partial reliability
		put16(v, 20, 0x8008); put16(v, 22, 6); v[24] = (byte) FORWARD_TSN; v[25] = (byte) RE_CONFIG;
		return v;
	}
	private void takeHello(byte[] v) {
		peerTag = s32(v, 0);
		peerWindow = s32(v, 4) & 0xffffffffL;
		received = s32(v, 12) - 1;
		for (int at = 16; at + 4 <= v.length; ) {
			int type = u16(v, at), n = u16(v, at + 2);
			if (n < 4) break;
			if (type == 0xC000) peerForwards = true;
			if (type == 7 && at + n <= v.length) peerCookie = Arrays.copyOfRange(v, at + 4, at + n);
			at += n + 3 & ~3;
		}
	}
	private void init(byte[] v) {
		if (v.length < 16 || s32(v, 0) == 0) return;
		if (!open) takeHello(v); // (its first one again after the start: only answered)
		if (myCookie == null) { myCookie = new byte[16]; random.nextBytes(myCookie); }
		byte[] h = hello(), a = new byte[h.length + 20];
		System.arraycopy(h, 0, a, 0, h.length);
		put16(a, h.length, 7); put16(a, h.length + 2, 20);
		System.arraycopy(myCookie, 0, a, h.length + 4, 16);
		packet(s32(v, 0), chunk(INIT_ACK, 0, a));
		if (!open) againAt = Long.MAX_VALUE; // (the other side leads)
	}
	private void initAck(byte[] v, long now) {
		if (open || v.length < 16 || peerCookie != null) return;
		takeHello(v);
		if (peerCookie == null) { end("no cookie"); return; }
		packet(peerTag, chunk(COOKIE_ECHO, 0, peerCookie));
		againAt = now + 500; repeats = 0;
	}
	private void opened(long now) {
		if (open) return;
		open = true;
		againAt = Long.MAX_VALUE;
		listener.open();
		pump(now);
	}

	// ---------------------------------------------------------------- sending

	private static final class Chunk {
		int tsn, sent, missing;
		long at;
		byte[] bytes; // the whole chunk
		boolean acked, resend, inFlight;
		Message message;
		int size() { return bytes.length; }
	}
	private static final class Message { int stream, protocol, order, repeatsLeft; boolean ordered, givenUp; byte[] data; final List<Chunk> chunks = new ArrayList<>(); }
	/** messages not begun: those of the fast channel go first */
	private final ArrayDeque<Message> waiting = new ArrayDeque<>(), fast = new ArrayDeque<>();
	private long waitingBytes;
	private int nextTsn, acked, forwardPoint;
	/** chunks with a number, not acknowledged cumulatively, by number (kept in order of sending) */
	private final ArrayDeque<Chunk> outstanding = new ArrayDeque<>();
	private int flightBytes, window = 10 * MTU, threshold = Integer.MAX_VALUE, partly;
	private long peerWindow = 1 << 16, timerAt = Long.MAX_VALUE, timeout = 600;
	private double roundTrip = -1, variation;
	private boolean recovering;
	private int recoverUntil;
	private final Map<Integer, Integer> orders = new HashMap<>();
	private static final int FAST_QUEUE = 64;

	/** Sends a message; ordered and sent until it arrives, or neither (repeats: how often it may be sent again) */
	void send(int stream, int protocol, byte[] data, boolean reliable) {
		if (over) return;
		Message m = new Message();
		m.stream = stream; m.protocol = protocol; m.data = data; m.ordered = reliable; m.repeatsLeft = reliable ? Integer.MAX_VALUE : 0;
		if (reliable) waiting.add(m);
		else {
			fast.add(m);
			if (fast.size() > FAST_QUEUE) waitingBytes -= fast.poll().data.length; // (the newest are worth more than the oldest)
		}
		waitingBytes += data.length;
		if (open) pump(now());
	}
	private static long now() { return System.nanoTime() / 1000000; }
	/** The bytes not yet sent or not yet known to have arrived */
	long waiting() { long n = waitingBytes; for (Chunk c : outstanding) if (!c.acked && !c.message.givenUp) n += c.size() - 16; return n; }

	private void number(Message m) {
		waitingBytes -= m.data.length;
		if (m.ordered) { m.order = orders.getOrDefault(m.stream, 0); orders.put(m.stream, m.order + 1 & 0xffff); }
		int at = 0;
		do {
			int n = Math.min(PIECE, m.data.length - at);
			byte[] v = new byte[12 + n];
			put32(v, 0, nextTsn); put16(v, 4, m.stream); put16(v, 6, m.order); put32(v, 8, m.protocol);
			System.arraycopy(m.data, at, v, 12, n);
			Chunk c = new Chunk();
			c.tsn = nextTsn++; c.message = m;
			c.bytes = chunk(DATA, (at == 0 ? 2 : 0) | (at + n == m.data.length ? 1 : 0) | (m.ordered ? 0 : 4), v);
			m.chunks.add(c);
			outstanding.add(c);
			at += n;
		} while (at < m.data.length);
		m.data = null;
	}

	/** Sends what the windows allow: lost chunks first, then new ones */
	private void pump(long now) {
		ByteArrayOutputStream out = new ByteArrayOutputStream(MTU);
		Iterator<Chunk> it = outstanding.iterator();
		while (true) {
			Chunk next = null;
			while (it.hasNext()) { Chunk c = it.next(); if (!c.acked && !c.message.givenUp && (c.resend || c.sent == 0)) { next = c; break; } }
			if (next == null) {
				Message m = fast.isEmpty() ? waiting.peek() : fast.peek();
				if (m == null || flightBytes >= window || outstanding.size() > 8192) break;
				if (fast.isEmpty()) waiting.poll(); else fast.poll();
				int skip = outstanding.size();
				number(m);
				it = outstanding.iterator();
				for (int i = 0; i < skip; i++) it.next();
				continue;
			}
			if (flightBytes > 0 && (flightBytes + next.size() > window || next.sent == 0 && flightBytes + next.size() > peerWindow)) break;
			if (out.size() > 0 && out.size() + next.size() > MTU - 12) { packet(peerTag, out.toByteArray(), out.size()); out.reset(); }
			out.write(next.bytes, 0, next.size());
			next.sent++; next.at = now; next.resend = false; next.missing = 0;
			if (!next.inFlight) { next.inFlight = true; flightBytes += next.size(); }
			if (timerAt == Long.MAX_VALUE) timerAt = now + timeout;
		}
		if (out.size() > 0) packet(peerTag, out.toByteArray(), out.size());
	}

	private void landed(Chunk c, long now) {
		if (c.acked) return;
		c.acked = true;
		if (c.inFlight) { c.inFlight = false; flightBytes -= c.size(); }
		if (c.sent == 1) { // (one sent again says nothing about the time)
			double r = Math.max(1, now - c.at);
			if (roundTrip < 0) { roundTrip = r; variation = r / 2; }
			else { variation += (Math.abs(r - roundTrip) - variation) / 4; roundTrip += (r - roundTrip) / 8; }
			timeout = Math.max(200, Math.min(5000, Math.round(roundTrip + 4 * variation)));
		}
	}

	private void sack(byte[] v, long now) {
		int cumulative = s32(v, 0), gaps = u16(v, 8);
		if (before(cumulative, acked) || before(nextTsn - 1, cumulative)) return;
		long credit = s32(v, 4) & 0xffffffffL;
		boolean moved = before(acked, cumulative);
		int landedBytes = flightBytes;
		for (Chunk c : outstanding) { if (before(cumulative, c.tsn)) break; landed(c, now); }
		acked = cumulative;
		while (!outstanding.isEmpty() && !before(cumulative, outstanding.peek().tsn)) outstanding.poll();
		int highest = cumulative;
		if (gaps > 0 && 12 + gaps * 4 <= v.length) {
			int[] from = new int[gaps], to = new int[gaps];
			for (int i = 0; i < gaps; i++) { from[i] = cumulative + u16(v, 12 + 4 * i); to[i] = cumulative + u16(v, 14 + 4 * i); }
			int g = 0;
			for (Chunk c : outstanding) {
				while (g < gaps && before(to[g], c.tsn)) g++;
				if (g >= gaps) break;
				if (!before(c.tsn, from[g])) { if (!c.acked) { landed(c, now); highest = c.tsn; } }
			}
			boolean lost = false;
			for (Chunk c : outstanding) {
				if (!before(c.tsn, highest)) break;
				if (c.acked || c.sent == 0 || c.resend || c.message.givenUp) continue;
				if (++c.missing >= 3) { lose(c); lost = true; }
			}
			if (lost && !recovering) {
				recovering = true; recoverUntil = nextTsn - 1;
				threshold = Math.max(window / 2, 4 * MTU); window = threshold; partly = 0;
			}
		}
		landedBytes -= flightBytes;
		if (recovering && !before(cumulative, recoverUntil)) recovering = false;
		if (landedBytes > 0 && !recovering) {
			if (window <= threshold) window += Math.min(landedBytes, 4 * MTU);
			else { partly += landedBytes; if (partly >= window) { partly -= window; window += MTU; } }
			window = Math.min(window, 8 << 20);
		}
		peerWindow = credit + flightBytes;
		if (moved) repeats = 0;
		giveUp();
		boolean any = false;
		for (Chunk c : outstanding) if (c.inFlight) { any = true; break; }
		timerAt = any || before(acked, forwardPoint) ? (moved || timerAt == Long.MAX_VALUE ? now + timeout : timerAt) : Long.MAX_VALUE;
	}
	/** A chunk lost on its way: sent again, or its message given up */
	private void lose(Chunk c) {
		if (c.inFlight) { c.inFlight = false; flightBytes -= c.size(); }
		if (c.message.repeatsLeft > 0 || !peerForwards) { if (c.message.repeatsLeft != Integer.MAX_VALUE) c.message.repeatsLeft--; c.resend = true; return; }
		c.message.givenUp = true;
		for (Chunk o : c.message.chunks) if (o.inFlight) { o.inFlight = false; flightBytes -= o.size(); }
	}
	/** Tells the other side not to wait for what was given up (FORWARD-TSN) */
	private void giveUp() {
		int point = before(forwardPoint, acked) ? acked : forwardPoint;
		for (Chunk c : outstanding) { if (before(point, c.tsn - 1)) break; if (c.acked || c.message.givenUp) { if (before(point, c.tsn)) point = c.tsn; } else break; }
		forwardPoint = point;
		if (!before(acked, forwardPoint)) return;
		byte[] v = new byte[4]; // (the messages given up are never ordered ones: no streams to name)
		put32(v, 0, forwardPoint);
		packet(peerTag, chunk(FORWARD_TSN, 0, v));
	}

	void tick(long now) {
		if (over || !started) return;
		if (!open) {
			if (now < againAt) return;
			if (++repeats > 20) { end("the other side does not answer"); return; }
			againAt = now + Math.min(3000, 400L * repeats);
			if (peerCookie != null && peerTag != 0) packet(peerTag, chunk(COOKIE_ECHO, 0, peerCookie));
			else packet(0, chunk(INIT, 0, hello()));
			return;
		}
		if (now < timerAt) return;
		if (++repeats > 15) { end("the other side does not answer"); return; }
		timeout = Math.min(5000, timeout * 2);
		threshold = Math.max(window / 2, 4 * MTU);
		window = 2 * MTU; partly = 0; recovering = false;
		for (Chunk c : new ArrayList<>(outstanding)) if (c.inFlight) lose(c);
		giveUp();
		timerAt = before(acked, forwardPoint) ? now + timeout : Long.MAX_VALUE;
		pump(now);
	}

	// ---------------------------------------------------------------- receiving

	/** all up to this number are in */
	private int received;
	/** chunks beyond a gap, by distance from {@link #received} at the time they are looked at: kept by number */
	private final TreeMap<Long, Object[]> pieces = new TreeMap<>(); // number (unwrapped) → {flags, stream, order, protocol, data}
	private long unwrapped; // received, counted on without going round
	private final TreeMap<Long, Boolean> beyond = new TreeMap<>();
	private int heldBytes;
	private final Map<Integer, Integer> nextOrder = new HashMap<>();
	private final Map<Integer, Map<Integer, Object[]>> early = new HashMap<>(); // stream → order → {protocol, data}

	private boolean took(int flags, byte[] v) {
		if (v.length < 13) return false;
		int tsn = s32(v, 0), distance = tsn - received;
		if (distance <= 0 || distance > 20000) return true; // (again: acknowledged again)
		long number = unwrapped + distance;
		if (beyond.containsKey(number) || heldBytes > WINDOW * 2) return true;
		byte[] data = Arrays.copyOfRange(v, 12, v.length);
		pieces.put(number, new Object[] {flags, u16(v, 4), u16(v, 6), s32(v, 8), data});
		heldBytes += data.length;
		beyond.put(number, true);
		advance();
		whole(number);
		return true;
	}
	private void advance() { while (beyond.remove(unwrapped + 1) != null) { unwrapped++; received++; } }

	/** The message round this piece, when all of it is there */
	private void whole(long number) {
		long first = number, last = number;
		Object[] p;
		int size = 0;
		while (true) { p = pieces.get(first); if (p == null) return; size += ((byte[]) p[4]).length; if (((Integer) p[0] & 2) != 0) break; first--; }
		while (true) { p = pieces.get(last); if (p == null) return; if (last != number) size += ((byte[]) p[4]).length; if (((Integer) p[0] & 1) != 0) break; last++; }
		ByteArrayOutputStream all = new ByteArrayOutputStream(size);
		Object[] head = pieces.get(first);
		for (long n = first; n <= last; n++) { byte[] d = (byte[]) pieces.remove(n)[4]; heldBytes -= d.length; all.write(d, 0, d.length); }
		if (size > MAX_MESSAGE) { end("a message is too large"); return; }
		int stream = (Integer) head[1], order = (Integer) head[2], protocol = (Integer) head[3];
		if (((Integer) head[0] & 4) != 0) { listener.message(stream, protocol, all.toByteArray()); return; }
		Map<Integer, Object[]> waits = early.computeIfAbsent(stream, k -> new HashMap<>());
		waits.put(order, new Object[] {protocol, all.toByteArray()});
		deliver(stream);
	}
	private void deliver(int stream) {
		Map<Integer, Object[]> waits = early.get(stream);
		for (Object[] m; waits != null && !over && (m = waits.remove(nextOrder.getOrDefault(stream, 0))) != null; ) {
			nextOrder.put(stream, nextOrder.getOrDefault(stream, 0) + 1 & 0xffff);
			listener.message(stream, (Integer) m[0], (byte[]) m[1]);
		}
	}
	private void forwarded(byte[] v) {
		int to = s32(v, 0), distance = to - received;
		if (distance > 0 && distance <= 20000) {
			received = to; unwrapped += distance;
			for (Iterator<Map.Entry<Long, Object[]>> i = pieces.headMap(unwrapped, true).entrySet().iterator(); i.hasNext(); ) {
				Map.Entry<Long, Object[]> e = i.next();
				if (((Integer) e.getValue()[0] & 4) != 0) { heldBytes -= ((byte[]) e.getValue()[4]).length; i.remove(); }
			}
			beyond.headMap(unwrapped, true).clear();
			advance();
		}
		for (int at = 4; at + 4 <= v.length; at += 4) { // (ordered messages given up: the next ones are no longer held)
			int stream = u16(v, at), order = u16(v, at + 2), next = nextOrder.getOrDefault(stream, 0);
			if ((order - next & 0xffff) < 0x8000) { nextOrder.put(stream, order + 1 & 0xffff); deliver(stream); }
		}
	}
	private void sendSack() {
		List<long[]> gaps = new ArrayList<>();
		for (long n : beyond.keySet()) {
			if (n - unwrapped > 65535) break;
			long[] last = gaps.isEmpty() ? null : gaps.get(gaps.size() - 1);
			if (last != null && last[1] + 1 == n) last[1] = n;
			else { if (gaps.size() >= 200) break; gaps.add(new long[] {n, n}); }
		}
		byte[] v = new byte[12 + 4 * gaps.size()];
		put32(v, 0, received); put32(v, 4, Math.max(0, WINDOW - heldBytes)); put16(v, 8, gaps.size());
		for (int i = 0; i < gaps.size(); i++) { put16(v, 12 + 4 * i, (int) (gaps.get(i)[0] - unwrapped)); put16(v, 14 + 4 * i, (int) (gaps.get(i)[1] - unwrapped)); }
		packet(peerTag, chunk(SACK, 0, v));
	}
	/** A browser that closes one channel asks for its stream's reset: granted (the connection ends as a whole, RtcPeer) */
	private void reconfig(byte[] v) {
		if (v.length < 8 || u16(v, 0) != 13) return;
		byte[] a = new byte[12];
		put16(a, 0, 16); put16(a, 2, 12);
		System.arraycopy(v, 4, a, 4, 4);
		put32(a, 8, 1);
		packet(peerTag, chunk(RE_CONFIG, 0, a));
	}

	void close() { if (!over && open) packet(peerTag, chunk(ABORT, 0, new byte[0])); over = true; }
}
