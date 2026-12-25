import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * A room: the people in it, connected each with each (WebRTC), what they send one another, and the values each one shares.
 * The same on the desktop and in the browser (RtcBackend carries it), so both can be in one room (RTC-ja.md).
 *
 * The signaling server (hz signal, rtcHost) only brings the descriptions from one to the other and tells who comes; everything
 * else goes straight between them. A newcomer makes the offers. Without a server, an invitation code and its reply do the
 * server's work (rtcInvite, rtcAccept): the guests are then connected with the one who invited them, not with each other.
 *
 * Any thread may call: what is in the room is guarded by this object, and the scripts' messages go out through the Sink.
 */
final class RtcRoom implements RtcBackend.Events {
	/** What the scripts are told */
	interface Sink {
		/** a message for the card: rtcPeerJoined and its parameters */
		void message(String name, String... params);
		/** rtcMessage of rtcSendFast: one of several waiting may be dropped for a newer one */
		void fast(String from, String name, String data);
		/** rtcChanged: only the newest value of one that waits is worth telling */
		void changed(String from, String key, String value);
	}

	static final int VERSION = 1;
	static final int PIECE = 16000, MAX_MESSAGE = 16 << 20, MAX_WAITING = 64 << 20, MAX_FAST = 16000;
	static final int MAX_KEYS = 256, MAX_VALUE = 64 << 10, MAX_KEY = 200;
	/** The share of a link's send buffer used before waiting for it to drain */
	private static final int HIGH_WATER = 256 << 10;
	private static final int HELLO = 1, MESSAGE = 2, VALUE = 3, CHUNK = 4, PING = 5, PONG = 6, BYE = 7, READY = 8;
	private static final long CONNECT_TIME = 25000;
	/** the value every side sets by itself: what its microphone does */
	static final String MICROPHONE = "microphone";

	/** another in the room, by number */
	private static final class Peer {
		final int id;
		String name = "";
		/** its connection now (0: none), the number of that connection as both sides know it, and what it has come to */
		int link, round;
		boolean offered, connected, open, hello, ready, gone;
		long since, retryAt;
		int tries;
		final Map<String, String> values = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		/** frames that wait for the connection: what is first may have gone in part */
		final ArrayDeque<byte[]> queue = new ArrayDeque<>();
		int sent;
		long queued;
		/** the keys of this side's values that it does not have yet */
		final Set<String> dirty = new LinkedHashSet<>();
		java.io.ByteArrayOutputStream pieces;
		long pingAt;
		int ping = -1, volume = 100;
		Peer(int id) { this.id = id; }
	}

	private final RtcBackend backend;
	private final Sink sink;
	private final Map<Integer, Peer> peers = new TreeMap<>();
	private final Map<String, String> values = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	private String room = "", name = "", url, key = "", state = "";
	private int me, links;
	private String ice = "[]";
	private boolean over, told, invited, guest;
	private long joinAt, socketAt;
	private int socketTries;
	private boolean socketOpen;

	RtcRoom(RtcBackend backend, Sink sink) { this.backend = backend; this.sink = sink; }

	private static long now() { return System.nanoTime() / 1000000; }

	// ---------------------------------------------------------------- coming and going

	/** Joins the room at a signaling server (ws:// or wss://) */
	synchronized void join(String room, String name, String url) throws RtcBackend.Refused {
		this.room = room; this.name = name; this.url = url;
		state = "joining";
		joinAt = now();
		backend.start(this);
		backend.connect(url);
	}
	/** Makes a room of invited ones, this side in its middle; an invitation's code comes as rtcInvitation */
	synchronized void invite(String name) throws RtcBackend.Refused {
		if (state.isEmpty()) {
			this.name = name;
			me = 1; invited = true; state = "joined";
			backend.start(this);
			sink.message("rtcJoined", "");
			told = true;
		}
		int id = 2;
		while (peers.containsKey(id)) id++;
		if (id > 64) throw new RtcBackend.Refused("roomFull", "");
		Peer p = new Peer(id);
		peers.put(id, p);
		p.round = 1 + (int) (Math.random() * 0x7ffffff0);
		link(p, true);
	}
	/** An invitation taken up (its reply comes as rtcReply), or the reply to one of this side's invitations */
	synchronized void accept(RtcSdp.Code code, String name) throws RtcBackend.Refused {
		if (code.sdp().type.equals("offer")) {
			this.name = name;
			guest = invited = true; me = Math.max(2, code.guest()); state = "joining";
			backend.start(this);
			Peer p = new Peer(1);
			p.name = code.name(); p.round = code.invitation();
			peers.put(1, p);
			link(p, false);
			backend.remote(p.link, "offer", code.sdp().write());
			return;
		}
		for (Peer p : peers.values()) if (p.round == code.invitation() && !p.connected && !p.offered) {
			if (p.name.isEmpty()) p.name = code.name();
			p.offered = true; // (the reply is here: this is the one who connects)
			backend.remote(p.link, "answer", code.sdp().write());
			return;
		}
		throw new RtcBackend.Refused("badCode", "");
	}

	/** Leaves; the others are told */
	synchronized void leave() {
		if (over) return;
		for (Peer p : peers.values()) if (p.open) backend.send(p.link, RtcBackend.RELIABLE, new byte[] {BYE});
		if (socketOpen) backend.sendText("{\"t\":\"leave\"}");
		end();
	}
	/** Ends without a message of its own */
	private void end() {
		over = true;
		state = "";
		for (Peer p : peers.values()) if (p.link != 0) backend.close(p.link);
		backend.disconnect();
		backend.stop();
	}
	/** code: rtcFailed's; detail: what its text names (RtcWords.text) */
	private void fail(String code, String detail) {
		if (over) return;
		boolean was = told;
		end();
		sink.message("rtcFailed", code, detail);
		if (was) sink.message("rtcLeft", code);
	}
	boolean isOver() { return over; }

	// ---------------------------------------------------------------- the signaling server

	@Override public synchronized void socketOpen() {
		if (over) return;
		socketOpen = true;
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("t", "join"); m.put("v", VERSION); m.put("room", room); m.put("name", name);
		if (me != 0) { m.put("id", me); m.put("key", key); }
		backend.sendText(HzJson.write(m, false));
	}
	@Override public synchronized void socketClosed(String why) {
		if (over || invited) return;
		socketOpen = false;
		if (me == 0) { fail("noServer", why); return; }
		// the connections between the others go on; the server is only needed for the next one who comes
		state = "reconnecting";
		socketAt = now() + Math.min(15000, 500L << Math.min(5, socketTries++));
	}
	@Override public synchronized void socketText(String text) {
		if (over) return;
		Map<String, Object> m;
		try { m = HzJson.object(text); } catch (RuntimeException e) { return; }
		if (m == null) return;
		String t = HzJson.text(m, "t");
		if (t == null) return;
		switch (t) {
			case "joined": joined(m); break;
			case "peer": {
				Peer p = peer(number(m, "id"));
				if (p == null) break;
				p.name = clean(HzJson.text(m, "name"));
				p.gone = false;
				break;
			}
			case "left": {
				Peer p = peers.get(number(m, "id"));
				if (p == null) break;
				p.gone = true; // (while its connection lives it is still here)
				if (!p.connected) drop(p, true);
				break;
			}
			case "signal": signal(m); break;
			case "error": fail(text(m, "code", "server"), text(m, "text", "")); break;
			case "ping": backend.sendText("{\"t\":\"pong\"}"); break;
			default: break;
		}
	}
	private static String text(Map<String, Object> m, String key, String otherwise) { String s = HzJson.text(m, key); return s == null || s.isEmpty() ? otherwise : s; }
	private static int number(Map<String, Object> m, String key) { Object v = m.get(key); return v instanceof Number n ? n.intValue() : 0; }
	private static String clean(String s) {
		if (s == null) return "";
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < s.length() && b.length() < 64; i++) b.append(s.charAt(i) < ' ' ? ' ' : s.charAt(i));
		return b.toString().trim();
	}
	private Peer peer(int id) {
		if (id <= 0 || id == me || peers.size() > 64) return null;
		return peers.computeIfAbsent(id, Peer::new);
	}

	private void joined(Map<String, Object> m) {
		int id = number(m, "id");
		if (id <= 0) return;
		boolean again = me == id;
		if (me != 0 && !again) for (Peer p : new ArrayList<>(peers.values())) drop(p, true); // (the server forgot this one: it comes anew)
		me = id;
		key = text(m, "key", "");
		state = "joined";
		socketTries = 0;
		ice = servers(m);
		if (!told) { told = true; sink.message("rtcJoined", room); }
		Set<Integer> there = new LinkedHashSet<>();
		for (Map<String, Object> o : HzJson.objects(m, "peers")) {
			Peer p = peer(number(o, "id"));
			if (p == null) continue;
			there.add(p.id);
			p.name = clean(HzJson.text(o, "name"));
			p.gone = false;
			if (p.link == 0) begin(p);
		}
		for (Peer p : new ArrayList<>(peers.values())) if (!there.contains(p.id)) { p.gone = true; if (!p.connected) drop(p, true); }
	}
	/** RTCPeerConnection's iceServers: what the server says, and the server itself (it answers STUN too) */
	private String servers(Map<String, Object> m) {
		List<Object> out = new ArrayList<>();
		int stun = number(m, "stun");
		String host = url.replaceFirst("^[A-Za-z]+://", "").replaceFirst("[/?].*$", "").replaceFirst(":[0-9]*$", "");
		if (stun > 0 && stun < 65536 && !host.isEmpty()) { Map<String, Object> s = new LinkedHashMap<>(); s.put("urls", "stun:" + host + ":" + stun); out.add(s); }
		for (Map<String, Object> o : HzJson.objects(m, "ice")) {
			String urls = HzJson.text(o, "urls");
			if (urls == null || !urls.matches("(stun|turn|turns):[A-Za-z0-9.\\[\\]:_-]+(\\?transport=(udp|tcp))?") || out.size() >= 6) continue;
			Map<String, Object> s = new LinkedHashMap<>();
			s.put("urls", urls);
			if (HzJson.text(o, "username") != null) { s.put("username", HzJson.text(o, "username")); s.put("credential", text(o, "credential", "")); }
			out.add(s);
		}
		return HzJson.write(out, false);
	}

	/** A connection with this one: the later comer offers, the earlier asks it to */
	private void begin(Peer p) {
		p.retryAt = 0;
		if (me > p.id) {
			p.round = 1 + (int) (Math.random() * 0x7ffffff0);
			try { link(p, true); } catch (RtcBackend.Refused e) { fail(e.code, e.detail); }
		}
		else send(p, Map.of("type", "want"));
	}
	private void link(Peer p, boolean offer) throws RtcBackend.Refused {
		unlink(p);
		p.link = ++links;
		p.since = now();
		backend.open(p.link, offer, ice);
		backend.volume(p.link, p.volume);
	}
	private void unlink(Peer p) {
		if (p.link != 0) backend.close(p.link);
		p.link = 0;
		p.offered = p.connected = p.open = p.hello = p.ready = false;
		p.queue.clear(); p.queued = 0; p.sent = 0;
		p.pieces = null;
		p.ping = -1;
		p.dirty.clear();
	}
	private void send(Peer p, Map<String, Object> data) {
		if (!socketOpen) return;
		Map<String, Object> d = new LinkedHashMap<>(data), m = new LinkedHashMap<>();
		d.put("c", p.round);
		m.put("t", "signal"); m.put("to", p.id); m.put("data", d);
		backend.sendText(HzJson.write(m, false));
	}
	private void signal(Map<String, Object> m) {
		Peer p = peer(number(m, "from"));
		if (p == null || !(m.get("data") instanceof Map<?, ?> raw)) return;
		@SuppressWarnings("unchecked") Map<String, Object> d = (Map<String, Object>) raw;
		int round = number(d, "c");
		String type = text(d, "type", "");
		switch (type) {
			case "want": if (me > p.id && !p.connected) begin(p); break;
			case "offer":
				if (me > p.id) break; // (not its part)
				if (p.ready) lost(p); // (it begins again: the old connection is gone)
				p.round = round;
				try { link(p, false); } catch (RtcBackend.Refused e) { fail(e.code, e.detail); return; }
				backend.remote(p.link, "offer", text(d, "sdp", ""));
				break;
			case "answer": if (round == p.round && p.link != 0) backend.remote(p.link, "answer", text(d, "sdp", "")); break;
			case "candidate": if (round == p.round && p.link != 0) backend.candidate(p.link, text(d, "candidate", "")); break;
			default: break;
		}
	}

	// ---------------------------------------------------------------- the connections

	private Peer of(int link) { for (Peer p : peers.values()) if (p.link == link) return p; return null; }

	/** an invitation's description and candidates, kept until all are known */
	private final Map<Integer, RtcSdp> codes = new LinkedHashMap<>();

	@Override public synchronized void description(int link, String type, String sdp) {
		Peer p = over ? null : of(link);
		if (p == null) return;
		if (invited) { codes.put(link, RtcSdp.parse(type, sdp)); return; }
		send(p, Map.of("type", type, "sdp", sdp));
	}
	@Override public synchronized void candidate(int link, String candidate) {
		Peer p = over || candidate.isEmpty() ? null : of(link);
		if (p == null) return;
		if (invited) { RtcSdp d = codes.get(link); if (d != null && !d.candidates.contains(candidate)) d.candidates.add(candidate); return; }
		send(p, Map.of("type", "candidate", "candidate", candidate));
	}
	@Override public synchronized void gathered(int link) {
		Peer p = over ? null : of(link);
		RtcSdp d = codes.remove(link);
		if (p == null || !invited || d == null) return;
		sink.message(d.type.equals("offer") ? "rtcInvitation" : "rtcReply", RtcSdp.code(d, p.round, guest ? me : p.id, name));
	}

	@Override public synchronized void state(int link, String now) {
		Peer p = over ? null : of(link);
		if (p == null) return;
		switch (now) {
			case "connected": p.connected = true; p.tries = 0; break;
			case "disconnected": break; // (it may come back by itself)
			case "failed": case "closed":
				if (invited && !p.connected && now.equals("failed")) break; // (the reply may come much later: it still connects)
				broken(p);
				break;
			default: break;
		}
	}
	/** The connection with this one broke (or never came): it left, as far as the scripts know, and another is tried */
	private void broken(Peer p) {
		boolean was = p.connected;
		lost(p);
		unlink(p);
		if (invited) { drop(p, false); if (guest) fail("connectionLost", p.name); return; }
		if (p.gone || !socketOpen && !was) { drop(p, false); return; }
		if (++p.tries > 3) {
			sink.message("rtcFailed", "noConnection", p.name.isEmpty() ? "#" + p.id : p.name);
			p.retryAt = now() + 60000; p.tries = 0;
			return;
		}
		p.retryAt = now() + 400L * p.tries;
	}
	/** tells the scripts that this one is gone, when they know of it */
	private void lost(Peer p) {
		if (!p.ready) return;
		p.ready = false;
		p.values.clear();
		sink.message("rtcPeerLeft", String.valueOf(p.id), p.name);
	}
	private void drop(Peer p, boolean tell) {
		lost(p);
		unlink(p);
		peers.remove(p.id);
	}

	@Override public synchronized void open(int link) {
		Peer p = over ? null : of(link);
		if (p == null || p.open) return;
		p.open = p.connected = true;
		p.tries = 0;
		Map<String, Object> hello = new LinkedHashMap<>();
		hello.put("v", VERSION); hello.put("id", me); hello.put("name", name);
		enqueue(p, frame(HELLO, HzJson.write(hello, false).getBytes(StandardCharsets.UTF_8)));
		for (Map.Entry<String, String> v : values.entrySet()) enqueue(p, value(v.getKey(), v.getValue()));
		enqueue(p, new byte[] {READY});
		pump(p);
	}
	private static byte[] frame(int type, byte[] body) { byte[] f = new byte[body.length + 1]; f[0] = (byte) type; System.arraycopy(body, 0, f, 1, body.length); return f; }
	private static byte[] named(int type, String name, String text) {
		byte[] n = name.getBytes(StandardCharsets.UTF_8), t = text.getBytes(StandardCharsets.UTF_8), f = new byte[3 + n.length + t.length];
		f[0] = (byte) type; f[1] = (byte) (n.length >> 8); f[2] = (byte) n.length;
		System.arraycopy(n, 0, f, 3, n.length);
		System.arraycopy(t, 0, f, 3 + n.length, t.length);
		return f;
	}
	private static byte[] value(String key, String value) { return named(VALUE, key, value); }

	private void enqueue(Peer p, byte[] frame) { p.queue.add(frame); p.queued += frame.length; }
	/** Gives the connection what it takes: the newest values, then the messages in their order, a large one in pieces */
	private void pump(Peer p) {
		while (p.open && p.link != 0 && backend.waiting(p.link) < HIGH_WATER) {
			if (p.sent == 0 && !p.dirty.isEmpty()) {
				Iterator<String> i = p.dirty.iterator();
				String key = i.next(), v = values.get(key);
				i.remove();
				if (v != null) whole(p, value(key, v));
				continue;
			}
			byte[] f = p.queue.peek();
			if (f == null) return;
			if (f.length <= PIECE) { p.queue.poll(); p.queued -= f.length; backend.send(p.link, RtcBackend.RELIABLE, f); continue; }
			int n = Math.min(PIECE, f.length - p.sent);
			byte[] piece = new byte[n + 2];
			piece[0] = CHUNK;
			piece[1] = (byte) ((p.sent == 0 ? 1 : 0) | (p.sent + n == f.length ? 2 : 0));
			System.arraycopy(f, p.sent, piece, 2, n);
			backend.send(p.link, RtcBackend.RELIABLE, piece);
			p.sent += n; p.queued -= n;
			if (p.sent == f.length) { p.queue.poll(); p.sent = 0; }
		}
	}
	/** A value's frame (no other is in pieces now) */
	private void whole(Peer p, byte[] f) {
		if (f.length <= PIECE) { backend.send(p.link, RtcBackend.RELIABLE, f); return; }
		p.queue.addFirst(f);
		p.queued += f.length;
		int n = PIECE;
		byte[] piece = new byte[n + 2];
		piece[0] = CHUNK; piece[1] = 1;
		System.arraycopy(f, 0, piece, 2, n);
		backend.send(p.link, RtcBackend.RELIABLE, piece);
		p.sent = n; p.queued -= n;
	}
	@Override public synchronized void drained(int link) { Peer p = over ? null : of(link); if (p != null) pump(p); }

	@Override public synchronized void data(int link, int channel, byte[] b) {
		Peer p = over || b.length == 0 ? null : of(link);
		if (p == null) return;
		if (b[0] == CHUNK && channel == RtcBackend.RELIABLE && b.length >= 2) {
			if ((b[1] & 1) != 0) p.pieces = new java.io.ByteArrayOutputStream();
			if (p.pieces == null) return;
			if (p.pieces.size() + b.length > MAX_MESSAGE + 1024) { p.pieces = null; broken(p); return; }
			p.pieces.write(b, 2, b.length - 2);
			if ((b[1] & 2) == 0) return;
			b = p.pieces.toByteArray();
			p.pieces = null;
			if (b.length == 0 || b[0] == CHUNK) return;
		}
		String from = String.valueOf(p.id);
		switch (b[0]) {
			case HELLO: {
				Map<String, Object> m;
				try { m = HzJson.object(new String(b, 1, b.length - 1, StandardCharsets.UTF_8)); } catch (RuntimeException e) { return; }
				if (m == null) return;
				if (p.name.isEmpty()) p.name = clean(HzJson.text(m, "name"));
				p.hello = true;
				break;
			}
			case READY:
				if (!p.hello || p.ready) return;
				p.ready = true;
				if (!told) { told = true; state = "joined"; sink.message("rtcJoined", ""); }
				sink.message("rtcPeerJoined", from, p.name);
				break;
			case MESSAGE: case VALUE: {
				if (!p.hello || b.length < 3) return;
				int n = (b[1] & 0xff) << 8 | b[2] & 0xff;
				if (3 + n > b.length) return;
				String name = new String(b, 3, n, StandardCharsets.UTF_8), text = new String(b, 3 + n, b.length - 3 - n, StandardCharsets.UTF_8);
				if (b[0] == MESSAGE) {
					if (!p.ready) return;
					if (channel == RtcBackend.FAST) sink.fast(from, name, text); else sink.message("rtcMessage", from, name, text);
					return;
				}
				if (channel != RtcBackend.RELIABLE || text.length() > MAX_VALUE || name.length() > MAX_KEY || !p.values.containsKey(name) && p.values.size() > MAX_KEYS) return;
				p.values.put(name, text);
				if (p.ready) sink.changed(from, name, text);
				break;
			}
			case PING: b[0] = PONG; if (b.length == 9 && p.open) backend.send(p.link, RtcBackend.FAST, b); break;
			case PONG: {
				if (b.length != 9) return;
				long t = 0;
				for (int i = 1; i < 9; i++) t = t << 8 | b[i] & 0xff;
				long ms = now() - t;
				if (ms >= 0 && ms < 60000) p.ping = (int) (p.ping < 0 ? ms : (p.ping * 3L + ms + 2) / 4);
				break;
			}
			case BYE:
				if (invited && guest) { lost(p); boolean was = told; end(); if (was) sink.message("rtcLeft", "closed"); return; }
				drop(p, true);
				break;
			default: break;
		}
	}

	@Override public synchronized void tick() {
		if (over) return;
		long now = now();
		if (!invited && !socketOpen) {
			if (me == 0) { if (now - joinAt > 15000) fail("noServer", ""); }
			else if (socketAt != 0 && now >= socketAt) {
				socketAt = 0;
				try { backend.connect(url); } catch (RtcBackend.Refused e) { fail(e.code, e.detail); return; }
			}
		}
		for (Peer p : new ArrayList<>(peers.values())) {
			if (over) return;
			if (p.link != 0 && !p.open && !invited && now - p.since > CONNECT_TIME) { broken(p); continue; }
			if (p.link == 0 && p.retryAt != 0 && now >= p.retryAt && socketOpen) { p.since = now; begin(p); if (p.link == 0) p.retryAt = now + CONNECT_TIME; continue; }
			if (!p.open) continue;
			pump(p);
			if (now >= p.pingAt) {
				p.pingAt = now + (p.ping < 0 ? 500 : 2000);
				byte[] f = new byte[9];
				f[0] = PING;
				for (int i = 0; i < 8; i++) f[1 + i] = (byte) (now >> (56 - 8 * i));
				backend.send(p.link, RtcBackend.FAST, f);
			}
		}
	}

	// ---------------------------------------------------------------- what the scripts do

	/** The numbers of those that are there */
	synchronized List<Integer> peers() { List<Integer> out = new ArrayList<>(); for (Peer p : peers.values()) if (p.ready) out.add(p.id); return out; }
	synchronized int me() { return over ? 0 : me; }
	/** The one who has been here longest: every side says the same */
	synchronized int host() { if (over || me == 0 || state.equals("joining")) return 0; for (Peer p : peers.values()) if (p.ready && p.id < me) return p.id; return me; }
	synchronized String state() { return over ? "" : state; }
	synchronized String name(int id) { if (id == me) return name; Peer p = peers.get(id); return p == null ? "" : p.name; }
	synchronized String value(int id, String key) {
		if (id == me) return values.getOrDefault(key, "");
		Peer p = peers.get(id);
		return p == null ? "" : p.values.getOrDefault(key, "");
	}
	synchronized int ping(int id) { Peer p = peers.get(id); return p == null || !p.ready ? -1 : p.ping; }
	synchronized long waiting(int id) {
		long n = 0;
		for (Peer p : peers.values()) if (p.open && (id == 0 || p.id == id)) n += p.queued + backend.waiting(p.link);
		return n;
	}
	synchronized int level(int id) {
		if (id == me || id == 0) return over ? 0 : backend.level(0);
		Peer p = peers.get(id);
		return p == null || p.link == 0 ? 0 : backend.level(p.link);
	}
	/** to: numbers; null: everyone. The answer: null, or why it could not be sent */
	synchronized String send(String name, String text, List<Integer> to, boolean fast) {
		byte[] f = named(MESSAGE, name, text);
		if (f.length > (fast ? MAX_FAST : MAX_MESSAGE)) return "too large";
		String problem = null;
		for (Peer p : peers.values()) {
			if (to != null && !to.contains(p.id) || !p.ready) continue;
			if (fast) { if (backend.waiting(p.link) < HIGH_WATER * 4L) backend.send(p.link, RtcBackend.FAST, f); continue; }
			if (p.queued + f.length > MAX_WAITING) { problem = "too much is waiting"; continue; }
			enqueue(p, f);
			pump(p);
		}
		return problem;
	}
	synchronized String set(String key, String value) {
		if (value.equals(values.get(key))) return null;
		if (!values.containsKey(key) && values.size() >= MAX_KEYS) return "too many values";
		values.put(key, value);
		for (Peer p : peers.values()) if (p.open) { p.dirty.remove(key); p.dirty.add(key); pump(p); }
		return null;
	}
	/** (not holding the room: the desktop may ask the user first) */
	void microphone(String mode, boolean headphones) throws RtcBackend.Refused { backend.microphone(mode, headphones); }
	/** Takes in what came since (the browser: RtcPage) */
	void poll() { backend.poll(); }
	@Override public synchronized void microphone(String state, String text) {
		if (over) return;
		if (state.equals("refused") || state.equals("failed")) {
			sink.message("rtcFailed", state.equals("refused") ? "microphoneRefused" : "noMicrophone", text);
			set(MICROPHONE, "off");
		}
		else set(MICROPHONE, state);
	}
	synchronized void volume(int id, int percent) {
		for (Peer p : peers.values()) if (id == 0 || p.id == id) { p.volume = percent; if (p.link != 0) backend.volume(p.link, percent); }
	}
}
