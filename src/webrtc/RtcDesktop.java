import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * The desktop's side of a room (RtcBackend): HyperZebra's own WebRTC connections (RtcPeer), Java's WebSocket to the signaling
 * server, the sound (RtcAudio), and the signaling server of rtcHost. What happens is told to the room one after another from
 * one thread, which holds no lock of a connection.
 *
 * The user is asked before the first connection (Sandbox): the others of the room learn this computer's network address. The
 * microphone is asked for by itself.
 */
final class RtcDesktop implements RtcBackend {
	/** Asks the user (the app: Sandbox.allowOther; tests) */
	interface Gate { boolean allow(String what, String detail); }
	static final String JOIN = "wants to connect directly with other people (they learn this computer's network address) through:",
		HOST = "wants to accept connections of other computers for the room:", INVITE = "wants to connect directly with another person (who learns this computer's network address) by:",
		MICROPHONE = "wants to send the microphone's sound to the other people in the room:";

	private static final ScheduledExecutorService ticks = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "hz-rtc-tick"); t.setDaemon(true); return t; });

	private final Gate gate;
	private final ExecutorService told = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "hz-rtc-events"); t.setDaemon(true); return t; });
	private volatile Events events;
	private final Map<Integer, RtcPeer> peers = new HashMap<>();
	private final Set<String> allowed = new HashSet<>();
	private RtcAudio audio;
	private RtcSignalServer server;
	private volatile WebSocket socket;
	private ScheduledFuture<?> ticking;
	private String what = "";
	private boolean mayConnect;

	RtcDesktop(Gate gate) { this.gate = gate; }

	private interface Telling { void to(Events e); }
	private void tell(Telling t) {
		try { told.execute(() -> { Events e = events; if (e != null) try { t.to(e); } catch (RuntimeException x) { x.printStackTrace(); } }); }
		catch (RejectedExecutionException ignored) {} // (over)
	}

	@Override public void start(Events events) {
		this.events = events;
		audio = new RtcAudio((g722, muLaw, frame) -> { for (RtcPeer p : all()) p.say(g722, muLaw, frame); }, (state, text) -> tell(e -> e.microphone(state, text)));
		int[] n = {0};
		ticking = ticks.scheduleAtFixedRate(() -> {
			for (RtcPeer p : all()) try { p.tick(); } catch (RuntimeException e) { e.printStackTrace(); }
			if (++n[0] % 10 == 0) tell(Events::tick);
		}, 20, 20, TimeUnit.MILLISECONDS);
	}
	private List<RtcPeer> all() { synchronized (peers) { return new ArrayList<>(peers.values()); } }
	@Override public void stop() {
		events = null;
		if (ticking != null) ticking.cancel(false);
		if (audio != null) audio.close();
		List<RtcPeer> all = all();
		synchronized (peers) { peers.clear(); }
		for (RtcPeer p : all) p.close();
		disconnect();
		RtcSignalServer s = server;
		server = null;
		// (the last ones hear that this one left before the server is gone)
		if (s != null) ticks.schedule(s::close, 300, TimeUnit.MILLISECONDS);
		told.shutdown();
	}

	private void ask(String verb, String detail) throws Refused {
		synchronized (allowed) { if (allowed.contains(verb + detail)) return; }
		if (!gate.allow(verb, detail)) throw new Refused(verb.equals(MICROPHONE) ? "microphoneRefused" : "permissionDenied", "");
		synchronized (allowed) { allowed.add(verb + detail); }
	}

	// ---------------------------------------------------------------- the signaling server

	@Override public int serve(int port, String room) throws Refused {
		ask(HOST, room);
		what = room; mayConnect = true;
		try { server = new RtcSignalServer(new RtcSignalServer.Options(null, port, null, null, 16, List.of(), room)); }
		catch (IOException e) { throw new Refused("noServer", "port " + port + ": " + e.getMessage()); }
		return server.port();
	}
	@Override public String served() { RtcSignalServer s = server; return s == null ? "" : RtcSignalServer.addresses(s.port()); }
	@Override public String defaultServer() { return null; }

	private static volatile HttpClient http;
	private static HttpClient http() {
		HttpClient h = http;
		if (h == null) http = h = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).executor(Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "hz-rtc-http"); t.setDaemon(true); return t; })).build();
		return h;
	}
	@Override public void connect(String url) throws Refused {
		URI uri;
		try { uri = URI.create(url); } catch (IllegalArgumentException e) { throw new Refused("noServer", url); }
		if (!mayConnect) { ask(JOIN, uri.getAuthority()); what = uri.getAuthority(); mayConnect = true; }
		http().newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10)).buildAsync(uri, new WebSocket.Listener() {
			private final StringBuilder text = new StringBuilder();
			@Override public void onOpen(WebSocket w) {
				if (events == null) { w.abort(); return; }
				socket = w;
				tell(Events::socketOpen);
				w.request(1);
			}
			@Override public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
				text.append(data);
				if (text.length() > 4 << 20) { w.abort(); over(w); return null; }
				if (last) { String whole = text.toString(); text.setLength(0); tell(e -> e.socketText(whole)); }
				w.request(1);
				return null;
			}
			@Override public CompletionStage<?> onClose(WebSocket w, int code, String reason) { over(w); return null; }
			@Override public void onError(WebSocket w, Throwable e) { over(w); }
			private void over(WebSocket w) { if (socket == w) { socket = null; tell(e -> e.socketClosed(uri.getAuthority())); } }
		}).exceptionally(e -> { tell(x -> x.socketClosed(uri.getAuthority())); return null; });
	}
	/** the last text being sent: the next waits for it */
	private java.util.concurrent.CompletableFuture<?> sending = java.util.concurrent.CompletableFuture.completedFuture(null);
	@Override public synchronized void sendText(String text) {
		WebSocket w = socket;
		if (w != null) sending = sending.handle((a, b) -> null).thenCompose(x -> w.sendText(text, true)).exceptionally(e -> null);
	}
	@Override public synchronized void disconnect() {
		WebSocket w = socket;
		socket = null;
		if (w != null) sending.handle((a, b) -> null).thenCompose(x -> w.sendClose(WebSocket.NORMAL_CLOSURE, "")).whenComplete((a, b) -> ticks.schedule(w::abort, 2, TimeUnit.SECONDS));
	}

	// ---------------------------------------------------------------- the connections

	/** RTCPeerConnection's iceServers as this side's ICE takes them (over UDP) */
	static List<RtcIce.Server> servers(String json) {
		List<RtcIce.Server> out = new ArrayList<>();
		Object all = HzJson.parse(json);
		if (all instanceof List<?> list) for (Object o : list) {
			if (!(o instanceof Map<?, ?> m) || !(m.get("urls") instanceof String url)) continue;
			java.util.regex.Matcher u = java.util.regex.Pattern.compile("(stun|turn):(\\[[0-9A-Fa-f:.]+\\]|[^:?]+)(?::([0-9]+))?(?:\\?transport=(udp|tcp))?").matcher(url);
			if (!u.matches() || "tcp".equals(u.group(4))) continue;
			int port = u.group(3) == null ? 3478 : Integer.parseInt(u.group(3));
			if (port < 1 || port > 65535) continue;
			out.add(new RtcIce.Server(u.group(1).equals("turn"), u.group(2).replaceAll("[\\[\\]]", ""), port, m.get("username") instanceof String s ? s : null, m.get("credential") instanceof String s ? s : null));
		}
		return out;
	}
	@Override public void open(int link, boolean offer, String ice) throws Refused {
		if (!mayConnect) { ask(INVITE, "rtcInvite"); what = "rtcInvite"; mayConnect = true; }
		RtcPeer p;
		try {
			p = new RtcPeer(offer, servers(ice), audio, new RtcPeer.Listener() {
				@Override public void description(String type, String sdp) { tell(e -> e.description(link, type, sdp)); }
				@Override public void candidate(String line) { tell(e -> e.candidate(link, line)); }
				@Override public void gathered() { tell(e -> e.gathered(link)); }
				@Override public void state(String state) { tell(e -> e.state(link, state)); }
				@Override public void open() { tell(e -> e.open(link)); }
				@Override public void data(int channel, byte[] data) { tell(e -> e.data(link, channel, data)); }
				@Override public void drained() { tell(e -> e.drained(link)); }
			});
			synchronized (peers) { peers.put(link, p); }
			p.start();
		} catch (IOException e) { throw new Refused("network", String.valueOf(e.getMessage())); }
	}
	private RtcPeer peer(int link) { synchronized (peers) { return peers.get(link); } }
	@Override public void remote(int link, String type, String sdp) { RtcPeer p = peer(link); if (p != null) p.remote(type, sdp); }
	@Override public void candidate(int link, String candidate) { RtcPeer p = peer(link); if (p != null) p.remoteCandidate(candidate); }
	@Override public void send(int link, int channel, byte[] data) { RtcPeer p = peer(link); if (p != null) p.send(channel, data); }
	@Override public long waiting(int link) { RtcPeer p = peer(link); return p == null ? 0 : p.waiting(); }
	@Override public void close(int link) { RtcPeer p; synchronized (peers) { p = peers.remove(link); } if (p != null) p.close(); }

	// ---------------------------------------------------------------- the sound

	@Override public void microphone(String mode, boolean headphones) throws Refused {
		if (!mode.equals("off")) ask(MICROPHONE, what);
		RtcAudio a = audio;
		if (a != null) a.microphone(mode, headphones);
	}
	@Override public void volume(int link, int percent) { RtcPeer p = peer(link); if (p != null && p.voice() != null) p.voice().volume(percent); }
	@Override public int level(int link) {
		RtcAudio a = audio;
		if (a == null) return 0;
		if (link == 0) return a.microphoneLevel();
		RtcPeer p = peer(link);
		return p == null || p.voice() == null ? 0 : p.voice().level();
	}
}
