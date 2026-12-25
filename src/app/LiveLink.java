import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The live link (LIVE-LINK-SPEC-ja.md): an AI assistant's hz mcp works on the stack open in this app, and the user sees
 * each change at once. Off until the user turns it on (Script Editor ▸ File ▸ Allow AI Assistant Connections, remembered);
 * then the app listens on the loopback interface (127.0.0.1, a port the system picks) and writes the port and a new random
 * token into live-link.json in its state folder, readable by the user alone and refused to stacks and programs (Sandbox's
 * HyperZebra-own files). A client's first line is hello with that token; a wrong token, or a first line that is not JSON (a
 * web page's HTTP request), closes the connection. The user is then asked once a session per client (Sandbox.allowOther,
 * AI_CONNECT). After that each line is a tools/call, done by LiveLinkTools on a thread of the connection's own (in turn) and
 * answered with its MCP result; a ping; or a cancel of a call by its id. While a call is not answered, a "pending"
 * notification says every few seconds what it waits for (the user's answer to a question, its turn, its work), so that hz
 * mcp waits as long as the user takes (LIVE-LINK-SPEC-ja.md §3). A cancelled call that is queued or waits for the user is
 * answered at once and does nothing afterwards; a cancelled run stops as with Command-period. A connection that closes drops
 * its calls the same way.
 *
 * {@code -Dhz.livelink=on} listens from the start whatever the setting says, {@code off} never (tests, harnesses).
 */
final class LiveLink {
	/** The connection file's name in the state folder (hz mcp reads it: HzMcpLive) */
	static final String FILE_NAME = "live-link.json";
	/** The version of what goes over the link; hz mcp says its own in hello */
	static final int PROTOCOL = 2; // (2: pending notifications, cancel by id)
	/** How often an unanswered call's "pending" notification is sent (hz mcp gives up after a minute without a line) */
	static long keepAliveMillis() { return Long.getLong("hz.livelink.keepalive", 5_000L); }

	/** A tools/call of a connection not answered yet */
	private static final class Pending {
		final Object id;
		volatile boolean started, cancelled;
		/** set by whichever answers it: its worker, or a cancel that comes while it is queued or waits for the user */
		final java.util.concurrent.atomic.AtomicBoolean answered = new java.util.concurrent.atomic.AtomicBoolean();
		Pending(Object id) { this.id = id; }
		String state() { return Sandbox.asking() ? "user" : started ? "working" : "queued"; }
	}
	private static final String PREF = "allowAiConnections";

	private static ServerSocket server;
	/** this run's token (null: not listening); read by the connections' threads */
	private static volatile String token;
	private static boolean hooked;
	private static final List<Socket> connections = StackSpaces.liveLinkSockets;
	/** The clients connected now (their requester names), for the menu and the notices */
	static final List<String> clients = new CopyOnWriteArrayList<>();

	private LiveLink() {}

	static File file() { return new File(AppPaths.stateDirectory(), FILE_NAME); }

	static boolean isOn() { return StackSpaces.liveLinkToken != null; }

	private static java.util.prefs.Preferences prefs() {
		try { return java.util.prefs.Preferences.userNodeForPackage(LiveLink.class); } catch (RuntimeException e) { return null; }
	}

	/** The user's setting (the menu item's check) */
	static boolean allowed() {
		java.util.prefs.Preferences p = prefs();
		return p != null && p.getBoolean(PREF, false);
	}

	/** At launch: listening when the user allowed AI connections (or -Dhz.livelink=on) */
	static void startUp() {
		AppErrorLog.install(); // (the errors the user meets, for an assistant that connects later)
		String forced = System.getProperty("hz.livelink", "");
		boolean on = forced.equalsIgnoreCase("on") || !forced.equalsIgnoreCase("off") && allowed();
		if (!on) return;
		try { start(); }
		catch (IOException e) { System.err.println("[live link] could not listen: " + e.getMessage()); }
	}

	/** The menu item: on (listening) or off (connections closed, the file gone), remembered. Null: done; else why not */
	static String setAllowed(boolean on) {
		if (StackSpace.EXTRA) return StackSpaces.launcher.allowLiveLink(on);
		java.util.prefs.Preferences p = prefs();
		if (p != null) try { p.putBoolean(PREF, on); } catch (RuntimeException ignored) { }
		if (!on) { stop(); return null; }
		try { start(); return null; }
		catch (IOException e) { return e.getMessage(); }
	}

	/** Listens (when not already) and writes the connection file */
	static synchronized void start() throws IOException {
		AppErrorLog.install();
		if (server != null && !server.isClosed()) return;
		ServerSocket ss = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
		byte[] t = new byte[32];
		new SecureRandom().nextBytes(t);
		StringBuilder hex = new StringBuilder();
		for (byte b : t) hex.append(String.format("%02x", b & 0xFF));
		try {
			writeFile(ss.getLocalPort(), hex.toString());
		} catch (IOException e) {
			ss.close();
			throw e;
		}
		server = ss;
		token = hex.toString();
		StackSpaces.liveLinkToken = token;
		if (!hooked) {
			hooked = true;
			Runtime.getRuntime().addShutdownHook(new Thread(LiveLink::removeFile, "HyperZebra live link file"));
		}
		Thread acceptor = new Thread(() -> accept(ss), "HyperZebra live link");
		acceptor.setDaemon(true);
		acceptor.start();
	}

	/** Stops listening, closes the connections, removes the connection file */
	static synchronized void stop() {
		ServerSocket ss = server;
		server = null;
		if (ss != null) try { ss.close(); } catch (IOException ignored) { }
		for (Socket s : connections) try { s.close(); } catch (IOException ignored) { }
		connections.clear();
		removeFile();
		token = null;
		StackSpaces.liveLinkToken = null;
	}

	/** The file, when it is this run's (another HyperZebra started later may have written its own) */
	private static synchronized void removeFile() {
		File f = file();
		String mine = token;
		try {
			if (mine != null && f.isFile() && Files.readString(f.toPath(), StandardCharsets.UTF_8).contains(mine)) Files.delete(f.toPath());
		} catch (IOException | RuntimeException ignored) { }
	}

	private static void writeFile(int port, String token) throws IOException {
		File f = file();
		Path dir = f.getParentFile().toPath();
		Files.createDirectories(dir);
		Path tmp = dir.resolve("." + FILE_NAME + ".tmp");
		Files.deleteIfExists(tmp);
		// readable by the user alone, before the token goes in
		try {
			Files.createFile(tmp, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
		} catch (UnsupportedOperationException e) {
			Files.createFile(tmp);
			File tf = tmp.toFile();
			tf.setReadable(false, false); tf.setWritable(false, false);
			tf.setReadable(true, true); tf.setWritable(true, true);
		}
		String text = LspJson.write(LspJson.obj("app", "HyperZebra", "version", HZ.longVersion, "protocol", PROTOCOL, "port", port, "token", token,
			"pid", ProcessHandle.current().pid())) + "\n";
		Files.write(tmp, text.getBytes(StandardCharsets.UTF_8));
		Files.move(tmp, f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	private static void accept(ServerSocket ss) {
		while (!ss.isClosed()) {
			Socket s;
			try { s = ss.accept(); }
			catch (IOException e) { break; }
			// the stack whose window was in front last: its space does this assistant's tools
			StackSpaces.Space space = StackSpaces.last();
			Thread t = new Thread(() -> { if (space == null) serve(s); else space.serveLiveLink(s); }, "HyperZebra live link: client");
			t.setDaemon(true);
			t.start();
		}
	}

	static void serve(Socket socket) {
		String requester = null;
		java.util.concurrent.ExecutorService worker = null;
		java.util.Map<String, Pending> pending = new java.util.concurrent.ConcurrentHashMap<>();
		Thread beat = null;
		connections.add(socket);
		try (socket) {
			socket.setSoTimeout(10_000); // hello comes at once
			BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
			Writer out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
			String line = in.readLine();
			Map<String, Object> hello = message(line);
			if (hello == null) return; // not ours (an HTTP request from a web page): no answer
			Object id = hello.get("id");
			if (!"hello".equals(LspJson.str(hello, "method"))) { reply(out, id, null, "Say hello first"); return; }
			Map<String, Object> p = LspJson.map(hello, "params");
			String given = p == null ? null : LspJson.str(p, "token");
			String mine = StackSpaces.liveLinkToken;
			if (given == null || mine == null || !MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), mine.getBytes(StandardCharsets.UTF_8))) {
				reply(out, id, null, "Not HyperZebra's token (live-link.json is made anew each time AI connections are turned on)");
				return;
			}
			Object protocol = p.get("protocol");
			if (protocol instanceof Number n && n.intValue() != PROTOCOL) {
				reply(out, id, null, "This hz mcp speaks the live link's version " + n.intValue() + ", HyperZebra " + HZ.longVersion + " speaks " + PROTOCOL
					+ ": use the hz of the same HyperZebra");
				return;
			}
			requester = requesterName(LspJson.str(p, "client"));
			socket.setSoTimeout(0);
			// from now on hz mcp hears every few seconds what its calls wait for (hello too: the user is asked about the client)
			Pending greeting = new Pending(id);
			greeting.started = true;
			pending.put(key(id), greeting);
			beat = new Thread(() -> {
				try {
					while (!socket.isClosed()) {
						Thread.sleep(keepAliveMillis());
						for (Pending q : pending.values())
							if (!q.answered.get()) notify(out, "pending", LspJson.obj("id", q.id, "state", q.state()));
					}
				} catch (InterruptedException | IOException e) { /* (closed) */ }
			}, "HyperZebra live link: pending");
			beat.setDaemon(true);
			beat.start();
			// the user says whether this assistant may work on the stacks open here (once a session per client)
			if (!Sandbox.allowOther(requester, Sandbox.AI_CONNECT, International.t("the stacks open in HyperZebra: it can read their scripts and change them (each change is kept in the Script Editor's history)"))) {
				reply(out, id, null, "The user did not allow " + requester + " to work on the stacks open in HyperZebra");
				return;
			}
			if (!isOn()) return; // (turned off meanwhile)
			clients.add(requester);
			pending.remove(key(id));
			reply(out, id, LiveLinkTools.helloResult(requester), null);
			String who = requester;
			// the tools are done in turn on a thread of this connection's own: this one goes on reading (a cancel, a ping)
			worker = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
				Thread t = new Thread(r, "HyperZebra live link: " + who);
				t.setDaemon(true);
				return t;
			});
			for (String l; (l = in.readLine()) != null; ) {
				if (l.isBlank()) continue;
				Map<String, Object> m = message(l);
				if (m == null) { reply(out, null, null, "Not a JSON-RPC message"); continue; }
				Object mid = m.get("id");
				String method = LspJson.str(m, "method");
				if ("ping".equals(method)) { reply(out, mid, new java.util.LinkedHashMap<>(), null); continue; }
				if ("cancel".equals(method)) {
					Map<String, Object> cp = LspJson.map(m, "params");
					Pending q = cp == null || cp.get("id") == null ? null : pending.get(key(cp.get("id")));
					if (q == null) continue; // (answered already)
					q.cancelled = true;
					if (q.started) LiveRun.cancel(socket); // (its run stops as with Command-period; nothing else is going on for this connection)
					// queued, or waiting for the user: answered now, and it does nothing when its turn or the user's answer comes
					if ((!q.started || Sandbox.asking()) && q.answered.compareAndSet(false, true))
						reply(out, q.id, cancelledResult(q.started), null);
					continue;
				}
				if (!"tools/call".equals(method)) { if (mid != null) reply(out, mid, null, "Unknown method: " + method); continue; }
				Map<String, Object> params = LspJson.map(m, "params");
				String tool = params == null ? null : LspJson.str(params, "name");
				Map<String, Object> args = params == null ? null : LspJson.map(params, "arguments");
				Pending q = new Pending(mid);
				if (mid != null) pending.put(key(mid), q);
				worker.execute(() -> {
					try {
						q.started = true;
						if (q.cancelled) return; // (answered when it was cancelled)
						Map<String, Object> result = LiveLinkTools.call(socket, who, tool == null ? "" : tool, args, () -> q.cancelled);
						if (q.answered.compareAndSet(false, true)) reply(out, mid, result, null);
					} catch (IOException e) {
						/* (the client went) */
					} finally {
						if (mid != null) pending.remove(key(mid));
					}
				});
			}
		} catch (SocketTimeoutException e) {
			// (no hello in time)
		} catch (IOException e) {
			// (the client went, or the link was turned off)
		} finally {
			connections.remove(socket);
			// (the client went, or hz mcp gave up waiting: what is queued is dropped, what waits for the user does nothing afterwards)
			for (Pending q : pending.values()) q.cancelled = true;
			LiveRun.cancel(socket); // (its run stops)
			if (worker != null) worker.shutdownNow();
			if (beat != null) beat.interrupt();
			if (requester != null && clients.remove(requester)) LiveLinkTools.disconnected(requester);
		}
	}

	/** The name the user sees in the dialog and the notices: the MCP client's own name, as hz mcp got it */
	static String requesterName(String client) {
		String c = client == null ? "" : client.replaceAll("[\\p{Cntrl}\"]", "").trim();
		if (c.length() > 60) c = c.substring(0, 60);
		return c.isEmpty() || c.equals("hz mcp") ? "hz mcp" : c + " (hz mcp)";
	}

	private static Map<String, Object> message(String line) {
		if (line == null) return null;
		Object o;
		try { o = LspJson.parse(line); } catch (RuntimeException e) { return null; }
		if (!(o instanceof Map)) return null;
		@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
		return m;
	}

	private static String key(Object id) {
		if (id instanceof Number n) return n.doubleValue() == Math.rint(n.doubleValue()) ? String.valueOf(n.longValue()) : String.valueOf(n);
		return String.valueOf(id);
	}

	/** The answer to a call cancelled before it did anything (queued, or waiting for the user's answer) */
	private static Map<String, Object> cancelledResult(boolean asking) {
		Map<String, Object> m = LspJson.obj("content", List.of(LspJson.obj("type", "text", "text", asking
			? "Cancelled while HyperZebra was asking the user a question: the call goes no further, whatever the user answers."
			: "Cancelled before its turn came: nothing was done.")));
		m.put("isError", true);
		m.put("cancelled", true);
		return m;
	}

	private static void notify(Writer out, String method, Map<String, Object> params) throws IOException {
		synchronized (out) {
			out.write(LspJson.write(LspJson.obj("jsonrpc", "2.0", "method", method, "params", params)) + "\n");
			out.flush();
		}
	}

	private static void reply(Writer out, Object id, Object result, String error) throws IOException {
		Map<String, Object> m = LspJson.obj("jsonrpc", "2.0", "id", id);
		if (error != null) m.put("error", LspJson.obj("code", -32001, "message", error));
		else m.put("result", result);
		synchronized (out) { // (the reading thread and the worker both answer)
			out.write(LspJson.write(m) + "\n");
			out.flush();
		}
	}
}
