import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The browser's side of a room (RtcBackend): the page has the RTCPeerConnections, the WebSocket and the sound (rtc.js); the
 * player's worker, where the scripts and the room are, tells it what to do (PlayerHost.rtcDo, rtcSend) and takes in what
 * happened as records of a buffer both share (PlayerHost.rtcTake): with each RTC event, and whenever a script uses one of the
 * words, so a loop that asks rtcGet again and again sees what is new. All of it on the player's one thread.
 */
final class RtcPage implements RtcBackend {
	private static RtcPage current;
	private final PlayerHost host;
	private Events events;
	private boolean taking;
	/** the bytes given to each link so far (the page says how many of them have gone) */
	private final Map<Integer, Integer> given = new HashMap<>();

	private RtcPage(PlayerHost host) { this.host = host; }

	static RtcPage of(PlayerHost host) { return host == null || !host.rtcAvailable() ? null : new RtcPage(host); }
	/** An RTC event from the page */
	static void event() { RtcPage p = current; if (p != null) p.poll(); }

	private void tell(String what, Object... more) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("op", what);
		for (int i = 0; i + 1 < more.length; i += 2) m.put((String) more[i], more[i + 1]);
		host.rtcDo(HzJson.write(m, false));
	}

	@Override public void start(Events events) {
		this.events = events;
		if (current != null && current != this) current.events = null;
		current = this;
		while (host.rtcTake() != null) { } // (of a room before)
		tell("start");
	}
	@Override public void stop() { events = null; if (current == this) { current = null; tell("stop"); } }

	private static final int SOCKET_OPEN = 1, SOCKET_TEXT = 2, SOCKET_CLOSED = 3, DESCRIPTION = 4, CANDIDATE = 5, GATHERED = 6, STATE = 7, OPEN = 8, DATA = 9, DRAINED = 10, MICROPHONE = 11, TICK = 12;

	@Override public void poll() {
		if (taking) return;
		taking = true;
		try {
			byte[] r;
			while (events != null && (r = host.rtcTake()) != null) {
				if (r.length < 5) continue;
				int link = (r[1] & 0xff) << 24 | (r[2] & 0xff) << 16 | (r[3] & 0xff) << 8 | r[4] & 0xff;
				Events e = events;
				switch (r[0]) {
					case SOCKET_OPEN: e.socketOpen(); break;
					case SOCKET_TEXT: e.socketText(text(r)); break;
					case SOCKET_CLOSED: e.socketClosed(text(r)); break;
					case DESCRIPTION: { String t = text(r); int line = t.indexOf('\n'); e.description(link, t.substring(0, line), t.substring(line + 1)); break; }
					case CANDIDATE: e.candidate(link, text(r)); break;
					case GATHERED: e.gathered(link); break;
					case STATE: e.state(link, text(r)); break;
					case OPEN: e.open(link); break;
					case DATA: if (r.length > 6) e.data(link, r[5], java.util.Arrays.copyOfRange(r, 6, r.length)); break;
					case DRAINED: e.drained(link); break;
					case MICROPHONE: { String t = text(r); int line = t.indexOf('\n'); e.microphone(t.substring(0, line), t.substring(line + 1)); break; }
					case TICK: e.tick(); break;
					default: break;
				}
			}
		} finally { taking = false; }
	}
	private static String text(byte[] r) { return new String(r, 5, r.length - 5, StandardCharsets.UTF_8); }

	@Override public int serve(int port, String room) throws Refused { throw new Refused("notHere", ""); }
	@Override public String served() { return ""; }
	@Override public String defaultServer() { String s = host.rtcServer(); return s == null || s.isEmpty() ? null : s; }
	@Override public void connect(String url) { tell("connect", "url", url); }
	@Override public void sendText(String text) { tell("text", "text", text); }
	@Override public void disconnect() { tell("disconnect"); }
	@Override public void open(int link, boolean offer, String ice) { given.put(link, 0); tell("open", "link", link, "offer", offer, "ice", ice); }
	@Override public void remote(int link, String type, String sdp) { tell("remote", "link", link, "type", type, "sdp", sdp); }
	@Override public void candidate(int link, String candidate) { tell("candidate", "link", link, "candidate", candidate); }
	@Override public void send(int link, int channel, byte[] data) {
		Integer n = given.get(link);
		if (n == null) return;
		given.put(link, n + data.length);
		host.rtcSend(link, channel, data);
	}
	@Override public long waiting(int link) { Integer n = given.get(link); return n == null ? 0 : Math.max(0, n - host.rtcGone(link)); }
	@Override public void close(int link) { given.remove(link); tell("close", "link", link); }
	@Override public void microphone(String mode, boolean headphones) { tell("microphone", "mode", mode, "headphones", headphones); }
	@Override public void volume(int link, int percent) { tell("volume", "link", link, "percent", percent); }
	@Override public int level(int link) { return host.rtcLevel(link); }
}
