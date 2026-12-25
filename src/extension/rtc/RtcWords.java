import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * The WebRTC extension's words (RTC-ja.md) and its messages to the scripts. There is one room at a time; it belongs to the
 * stack whose script joined it: its messages go to the card shown of that stack, they wait while another stack's window is in
 * front, and closing the stack leaves the room.
 */
final class RtcWords implements Rtc.Runtime {
	static final RtcWords INSTANCE = new RtcWords();
	private RtcWords() {}

	private volatile RtcRoom room;
	private volatile RtcBackend backend;
	private OStack owner;
	/** the owner is in a window of its own, remembered as this (ScriptTasks.stackSuspended) */
	private String suspendedKey;
	/** set by tests (null: UiHost's) */
	static volatile java.util.function.Supplier<RtcBackend> backendForTest;

	// ---------------------------------------------------------------- the messages

	private static final class Pending {
		final RtcRoom room; final String message; final String[] params; final boolean fast;
		Pending(RtcRoom room, String message, String[] params, boolean fast) { this.room = room; this.message = message; this.params = params; this.fast = fast; }
	}
	/** what the scripts have not been told yet (guarded by itself; no other lock is taken inside) */
	private final ArrayDeque<Pending> pending = new ArrayDeque<>();
	private boolean posted;
	private long pendingSize;
	/** of one sender's fast messages of one name, how many may wait while the scripts are busy */
	private static final int FAST_WAITING = 4;
	private static final long PENDING_MOST = 64 << 20;

	private final class Sink implements RtcRoom.Sink {
		RtcRoom room;
		@Override public void message(String name, String... params) {
			if (name.equals("rtcFailed")) params[1] = text(params[0], params[1]);
			add(new Pending(room, name, params, false), null);
		}
		@Override public void fast(String from, String name, String data) { add(new Pending(room, "rtcMessage", new String[] {from, name, data}, true), "fast"); }
		@Override public void changed(String from, String key, String value) { add(new Pending(room, "rtcChanged", new String[] {from, key, value}, false), "changed"); }
	}
	/** rtcFailed's text for its code, in the language of HyperZebra's menus; detail: a name, an address, what the system says */
	static String text(String code, String detail) {
		String more = detail == null || detail.isBlank() || detail.equals("insecure") ? "" : " (" + detail + ")";
		boolean insecure = "insecure".equals(detail);
		return switch (code) {
			case "noServer" -> NO_ADDRESS.equals(detail) ? International.t("rtcJoin needs the address of a signaling server: rtcJoin \"room\", \"my name\", \"192.168.1.5:8747\"") : insecure ? International.t("A page opened over https:// can only use a signaling server at a wss:// address") : International.t("The signaling server cannot be reached") + more;
			case "noRoom" -> International.t("There is no such room at this address");
			case "roomFull" -> International.t("The room is full");
			case "version" -> International.t("The signaling server is of another version of HyperZebra");
			case "permissionDenied" -> International.t("The connection with other people was not allowed");
			case "microphoneRefused" -> International.t("The microphone was not allowed");
			case "noMicrophone" -> insecure ? International.t("The browser gives the microphone only to a page opened over https://") : International.t("The microphone cannot be used") + more;
			case "noConnection" -> International.t("No connection with {0} could be made: the networks between do not let it through", detail);
			case "connectionLost" -> International.t("The connection with {0} broke", detail);
			case "badCode" -> International.t("The code is not a reply to an invitation of this room");
			case "notHere" -> International.t("A web page cannot be a signaling server: use rtcJoin with the address of one, or rtcInvite");
			case "network" -> International.t("No connection can be opened") + more;
			default -> International.t("The signaling server refused") + more;
		};
	}
	private static int size(Pending p) { int n = 64; for (String s : p.params) n += s.length(); return n; }
	private void add(Pending p, String kind) {
		synchronized (pending) {
			if (kind != null) {
				int same = 0;
				for (Iterator<Pending> i = pending.descendingIterator(); i.hasNext(); ) {
					Pending q = i.next();
					if (q.fast != p.fast || q.room != p.room || !q.message.equals(p.message) || !q.params[0].equals(p.params[0]) || !q.params[1].equalsIgnoreCase(p.params[1])) continue;
					if (!p.fast) { q.params[2] = p.params[2]; return; } // (a value: its newest)
					if (++same >= FAST_WAITING) { pendingSize -= size(q); i.remove(); break; }
				}
			}
			if (pendingSize > PENDING_MOST) return; // (a script that never ends, and others that send without end)
			pending.add(p);
			pendingSize += size(p);
			if (posted || suspendedKey != null) return;
			posted = true;
		}
		TTalk.runOnScriptThread(this::deliver, true);
	}
	/** On the script thread, between messages: a few of them, then whatever else waits (idle, the user's clicks) */
	private void deliver() {
		for (int i = 0; ; i++) {
			Pending p;
			synchronized (pending) {
				if (i == 0) posted = false;
				if (suspendedKey != null) return;
				if (i == 12 && !pending.isEmpty() && !posted) { posted = true; TTalk.runOnScriptThread(this::deliver, true); return; }
				p = pending.poll();
				if (p == null) return;
				pendingSize -= size(p);
			}
			OStack s = HZ.stack();
			if (p.room != room || owner == null || s != owner || s.curCard == null) continue;
			Message m = new Message();
			m.message = p.message;
			m.object = s.curCard;
			m.params = p.params;
			TTalk t = TTalk.talk;
			if (t == null) continue;
			Rtc.telling = p.message.equals("rtcMessage") || p.message.equals("rtcChanged");
			try { t.dispatch(m); } finally { Rtc.telling = false; }
		}
	}
	private void forget() { synchronized (pending) { pending.clear(); pendingSize = 0; } }

	// ---------------------------------------------------------------- the stack

	/** Leaves without a message */
	private void end() {
		RtcRoom r = room;
		room = null; backend = null; owner = null; suspendedKey = null;
		forget();
		if (r != null) r.leave();
	}
	@Override public void stackClosed(OStack stack) { if (room != null && owner == stack && suspendedKey == null) end(); }
	@Override public void stackSuspended(OStack stack, String key) { if (key != null && room != null && owner == stack) synchronized (pending) { suspendedKey = key; } }
	@Override public void stackResumed(OStack stack, String key) {
		if (key == null || stack == null || !key.equals(suspendedKey)) return;
		owner = stack;
		synchronized (pending) {
			suspendedKey = null;
			if (posted || pending.isEmpty()) return;
			posted = true;
		}
		TTalk.runOnScriptThread(this::deliver, true);
	}
	@Override public void windowStackClosed(String key) { if (suspendedKey != null && (key == null || key.equals(suspendedKey))) end(); }

	@Override public RtcBackend page(PlayerHost host) { return RtcPage.of(host); }
	@Override public void pageEvent() { RtcPage.event(); }

	// ---------------------------------------------------------------- the words

	private static final int NAME = 64, ROOM = 100;
	private static final String NO_ROOM = "Not in a room", NO_ADDRESS = "no address";

	@Override public String run(String word, String[] p) throws xTalkException {
		RtcRoom r = room;
		if (r != null) { r.poll(); if (r.isOver()) r = null; }
		switch (word) {
			case "rtcjoin": {
				count("rtcJoin", p, 1, 3, "rtcJoin \"room\" [, \"my name\" [, \"server:8747\"]]");
				String name = line(p, 1, NAME), where = p.length > 2 ? p[2].trim() : "", which = room(p[0]);
				return begin(b -> {
					String url = where.isEmpty() ? b.defaultServer() : address(where);
					if (url == null) throw new RtcBackend.Refused("noServer", NO_ADDRESS); // (a web page has its own: the same script asks there)
					room.join(which, name, url);
				});
			}
			case "rtchost": {
				count("rtcHost", p, 1, 3, "rtcHost \"room\" [, \"my name\" [, port]]");
				String name = line(p, 1, NAME), which = room(p[0]);
				int port = p.length > 2 && !p[2].isBlank() ? (int) number("rtcHost", p[2], 0, 65535) : DEFAULT_PORT;
				return begin(b -> room.join(which, name, "ws://127.0.0.1:" + b.serve(port, which) + "/rtc"));
			}
			case "rtcinvite": {
				count("rtcInvite", p, 0, 1, "rtcInvite [\"my name\"]");
				String name = line(p, 0, NAME);
				if (r == null) return begin(b -> room.invite(name));
				try { r.invite(name); } catch (RtcBackend.Refused e) { return refused(e); }
				return "";
			}
			case "rtcaccept": {
				count("rtcAccept", p, 1, 2, "rtcAccept code [, \"my name\"]");
				RtcSdp.Code code = RtcSdp.decode(p[0]);
				if (code == null) return "Not an invitation code, or not all of it";
				String name = line(p, 1, NAME);
				if (code.sdp().type.equals("offer")) return begin(b -> room.accept(code, name));
				if (r == null) return NO_ROOM;
				try { r.accept(code, name); } catch (RtcBackend.Refused e) { return text(e.code, e.detail); }
				return "";
			}
			case "rtcleave": {
				count("rtcLeave", p, 0, 0, "rtcLeave");
				if (r == null) return NO_ROOM;
				OStack s = owner;
				end();
				if (s != null && s == HZ.stack() && s.curCard != null) TTalk.runOnScriptThread(() -> left(s), true);
				return "";
			}
			case "rtcsend": case "rtcsendfast": {
				boolean fast = word.equals("rtcsendfast");
				String w = fast ? "rtcSendFast" : "rtcSend";
				count(w, p, 1, 3, w + " \"name\" [, data [, to]]");
				if (r == null) return NO_ROOM;
				String data = p.length > 1 ? p[1] : "", to = p.length > 2 ? p[2].trim() : "";
				if (data.length() > (fast ? RtcRoom.MAX_FAST : RtcRoom.MAX_MESSAGE)) throw new xTalkException("{0}: the data is too large ({1} bytes at most)", w, fast ? RtcRoom.MAX_FAST : RtcRoom.MAX_MESSAGE);
				String why = r.send(named(w, p[0]), data, to.isEmpty() || to.equalsIgnoreCase("all") ? null : ids(r, w, to), fast);
				if ("too large".equals(why)) throw new xTalkException("{0}: the data is too large ({1} bytes at most)", w, fast ? RtcRoom.MAX_FAST : RtcRoom.MAX_MESSAGE);
				return why == null ? "" : "Not sent: " + why;
			}
			case "rtcset": {
				count("rtcSet", p, 2, 2, "rtcSet \"key\", value");
				if (r == null) return NO_ROOM;
				String key = named("rtcSet", p[0]);
				if (key.equalsIgnoreCase(RtcRoom.MICROPHONE)) throw new xTalkException("rtcSet: \"microphone\" is set by rtcMicrophone");
				if (p[1].length() > RtcRoom.MAX_VALUE) throw new xTalkException("{0}: the data is too large ({1} bytes at most)", "rtcSet", RtcRoom.MAX_VALUE);
				String why = r.set(key, p[1]);
				if (why != null) throw new xTalkException("rtcSet: {0} values at most", RtcRoom.MAX_KEYS);
				return "";
			}
			case "rtcmicrophone": {
				count("rtcMicrophone", p, 1, 2, "rtcMicrophone \"on\" | \"mute\" | \"off\" [, \"headphones\"]");
				String mode = p[0].trim().toLowerCase(Locale.ROOT), how = p.length > 1 ? p[1].trim() : "";
				if (mode.equals("true")) mode = "on";
				if (mode.equals("false")) mode = "off";
				if (!mode.equals("on") && !mode.equals("off") && !mode.equals("mute") || !how.isEmpty() && !how.equalsIgnoreCase("headphones"))
					throw new xTalkException("Usage: {0}", "rtcMicrophone \"on\" | \"mute\" | \"off\" [, \"headphones\"]");
				if (r == null) return mode.equals("off") ? "" : NO_ROOM;
				try { r.microphone(mode, how.equalsIgnoreCase("headphones")); } catch (RtcBackend.Refused e) { return refused(e); }
				return "";
			}
			case "rtcvolume": {
				count("rtcVolume", p, 1, 2, "rtcVolume [id,] 0 … 100");
				if (r == null) return NO_ROOM;
				int percent = (int) Math.round(number("rtcVolume", p[p.length - 1], 0, 100));
				if (p.length == 1 || p[0].trim().equalsIgnoreCase("all")) r.volume(0, percent);
				else for (int id : ids(r, "rtcVolume", p[0])) r.volume(id, percent);
				return "";
			}
			case "rtcpeers": {
				count("rtcPeers", p, 0, 0, "rtcPeers()");
				StringBuilder b = new StringBuilder();
				if (r != null) for (int id : r.peers()) { if (b.length() > 0) b.append('\n'); b.append(id); }
				return b.toString();
			}
			case "rtcme": count("rtcMe", p, 0, 0, "rtcMe()"); return r == null || r.me() == 0 ? "" : String.valueOf(r.me());
			case "rtchostid": count("rtcHostID", p, 0, 0, "rtcHostID()"); return r == null || r.host() == 0 ? "" : String.valueOf(r.host());
			case "rtcstate": count("rtcState", p, 0, 0, "rtcState()"); return r == null ? "" : r.state();
			case "rtcaddress": { count("rtcAddress", p, 0, 0, "rtcAddress()"); RtcBackend b = backend; return r == null || b == null ? "" : b.served(); }
			case "rtcname": count("rtcName", p, 1, 1, "rtcName(id)"); return r == null ? "" : r.name(id(r, "rtcName", p[0]));
			case "rtcget": count("rtcGet", p, 2, 2, "rtcGet(id, \"key\")"); return r == null ? "" : r.value(id(r, "rtcGet", p[0]), p[1].trim());
			case "rtcping": { count("rtcPing", p, 1, 1, "rtcPing(id)"); int ms = r == null ? -1 : r.ping(id(r, "rtcPing", p[0])); return ms < 0 ? "" : String.valueOf(ms); }
			case "rtclevel": count("rtcLevel", p, 0, 1, "rtcLevel([id])"); return r == null ? "0" : String.valueOf(r.level(p.length == 0 || p[0].isBlank() ? 0 : id(r, "rtcLevel", p[0])));
			case "rtcwaiting": count("rtcWaiting", p, 0, 1, "rtcWaiting([id])"); return r == null ? "0" : String.valueOf(r.waiting(p.length == 0 || p[0].isBlank() ? 0 : id(r, "rtcWaiting", p[0])));
			default: throw new xTalkException("Unknown word: {0}", word);
		}
	}
	static final int DEFAULT_PORT = 8747;

	private static void left(OStack s) {
		if (HZ.stack() != s || s.curCard == null) return;
		Message m = new Message();
		m.message = "rtcLeft"; m.object = s.curCard; m.params = new String[] {"left"};
		if (TTalk.talk != null) TTalk.talk.dispatch(m);
	}

	private interface Beginning { void with(RtcBackend b) throws RtcBackend.Refused, xTalkException; }
	/** A new room (the one before is left) */
	private String begin(Beginning how) throws xTalkException {
		OStack s = HZ.stack();
		if (s == null || s.curCard == null) throw new xTalkException("A room needs an open stack");
		end();
		RtcBackend b = backendForTest != null ? backendForTest.get() : UiHost.get().rtcBackend();
		if (b == null) throw new xTalkException("WebRTC is not available here");
		Sink sink = new Sink();
		RtcRoom r = new RtcRoom(b, sink);
		sink.room = r;
		owner = s; backend = b; room = r;
		try { how.with(b); }
		catch (RtcBackend.Refused e) { String why = refused(e); r.leave(); return why; }
		catch (xTalkException e) { end(); throw e; }
		return "";
	}
	/** rtcFailed and the result */
	private String refused(RtcBackend.Refused e) {
		String text = text(e.code, e.detail);
		add(new Pending(room, "rtcFailed", new String[] {e.code, text}, false), null);
		return text;
	}

	// ---------------------------------------------------------------- the parameters

	private static void count(String word, String[] p, int least, int most, String usage) throws xTalkException {
		if (p.length < least || p.length > most) throw new xTalkException("Usage: {0}", usage);
	}
	private static String line(String[] p, int i, int most) {
		String s = i < p.length ? p[i].replace('\n', ' ').replace('\r', ' ').trim() : "";
		return s.length() > most ? s.substring(0, most) : s;
	}
	private static String room(String s) throws xTalkException {
		String r = s.trim();
		if (r.isEmpty() || r.length() > ROOM || r.indexOf('\n') >= 0 || r.indexOf('\r') >= 0) throw new xTalkException("A room's name is 1 to {0} characters in one line", ROOM);
		return r;
	}
	private static String named(String word, String s) throws xTalkException {
		String n = s.trim();
		if (n.isEmpty() || n.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > RtcRoom.MAX_KEY) throw new xTalkException("{0}: a name of 1 to {1} bytes", word, RtcRoom.MAX_KEY);
		return n;
	}
	private static double number(String word, String s, double least, double most) throws xTalkException {
		double v;
		try { v = Double.parseDouble(s.trim()); } catch (NumberFormatException e) { v = Double.NaN; }
		if (!(v >= least && v <= most)) throw new xTalkException("{0}: a number from {1} to {2} is expected", word, (int) least, (int) most);
		return v;
	}
	/** One of the room: its number, "me", "host" */
	private static int id(RtcRoom r, String word, String s) throws xTalkException {
		String t = s.trim();
		if (t.equalsIgnoreCase("me")) return r.me() == 0 ? -1 : r.me();
		if (t.equalsIgnoreCase("host")) return r.host() == 0 ? -1 : r.host();
		try { return Integer.parseInt(t); }
		catch (NumberFormatException e) { throw new xTalkException("{0}: an id of rtcPeers(), \"me\" or \"host\" is expected, not \"{1}\"", word, t.length() > 40 ? t.substring(0, 40) + "…" : t); }
	}
	private static List<Integer> ids(RtcRoom r, String word, String s) throws xTalkException {
		List<Integer> out = new ArrayList<>();
		for (String one : s.split("[,\n\r]")) if (!one.isBlank()) out.add(id(r, word, one));
		return out;
	}
	/** A server as a person writes it: "192.168.1.5", "example.com:8747", "wss://example.com/rtc", "https://…" */
	static String address(String s) throws xTalkException {
		String t = s.trim(), low = t.toLowerCase(Locale.ROOT);
		if (low.startsWith("http://")) t = "ws://" + t.substring(7);
		else if (low.startsWith("https://")) t = "wss://" + t.substring(8);
		else if (low.startsWith("wss://")) t = "wss://" + t.substring(6);
		else if (low.startsWith("ws://")) t = "ws://" + t.substring(5);
		else if (t.matches("[A-Za-z0-9.-]+|\\[[0-9A-Fa-f:.]+\\]")) t = "ws://" + t + ":" + DEFAULT_PORT;
		else t = "ws://" + t;
		if (!t.matches("wss?://([A-Za-z0-9.-]+|\\[[0-9A-Fa-f:.]+\\])(:[0-9]{1,5})?([/?][!-~]*)?")) throw new xTalkException("Not the address of a signaling server: {0}", s.length() > 80 ? s.substring(0, 80) + "…" : s);
		int slash = t.indexOf('/', 6);
		if (slash < 0) t += "/rtc";
		else if (slash == t.length() - 1) t += "rtc";
		return t;
	}
}
