import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * hz mcp's side of the live link (LIVE-LINK-SPEC-ja.md): the connection to the HyperZebra app the user has open, so that the
 * assistant works on the stack in front of the user's card window and the user sees each change at once.
 *
 * The app (LiveLink) listens on the loopback interface only while the user allows AI connections (Script Editor ▸ File ▸
 * Allow AI Assistant Connections); its port and a token are in live-link.json in HyperZebra's state folder, which only the
 * user can read. hz mcp reads it, connects, says hello with the token (the user is asked once to allow the client) and then
 * hands the live tools (TOOLS) over as they come: the app does them (LiveLinkTools) and answers with the tool's result as
 * an MCP result, which goes back to the client as it is. One JSON-RPC message a line, each way. While a call is not answered
 * the app says every few seconds what it waits for ("pending": the user's answer to a question, its turn, its work): the
 * time the user takes is not counted, and a minute with no line at all means the app no longer answers. cancel() sends a
 * cancel for the call waiting now: the app answers a call that is queued or waits for the user at once (it then does
 * nothing), and stops a run as Command-period does. When this side gives up it cancels the call first, so that it never runs
 * later (LIVE-LINK-SPEC-ja.md §3).
 */
final class HzMcpLive implements AutoCloseable {
	/** The tools the app does on its open stack */
	static final Set<String> TOOLS = Set.of("rename_symbol", "get_user_focus", "get_app_errors", "get_save_data", "check_access", "get_stack", "get_card", "list_scripts", "get_script", "set_script", "edit_script", "get_script_history", "restore_script", "go_card", "screenshot",
		"search_scripts", "check_scripts", "run_handler", "evaluate", "run_script", "click", "double_click", "drag", "type_text", "press_keys", "play",
		"debug_run", "profile",
		"new_card", "delete_card", "new_part", "delete_part", "set_properties", "import_media", "import_package",
		"copy_part", "copy_card", "move_card", "set_layer", "get_timeline", "set_timeline", "set_behavior", "paint", "get_menus",
		"list_media", "delete_media", "rename_media", "export_media", "get_text", "set_text_style", "replace_text", "sort_cards", "mark_cards",
		"get_translations", "set_translations", "get_stack_settings", "set_stack_settings", "list_extensions", "add_extension", "remove_extension", "install_extension", "update_extensions",
		"make_model3d", "make_emitter3d", "build_scene3d", "set_node3d", "get_scene3d", "list_shaders3d", "describe_shader3d", "set_shader3d",
		"save_stack", "reset_stack", "godot_import", "open_stack", "new_stack");
	/** Of those, the runs of HyperZebraTalk (on the app's script thread, under a time limit, stopped by cancel) */
	static final Set<String> RUNS = Set.of("run_handler", "evaluate", "run_script", "go_card", "click", "double_click", "drag", "type_text", "press_keys", "play",
		"debug_run", "profile", "sort_cards", "mark_cards");
	/** The tools that need no stack: done here while attached too (convert_hypercard's open: the app opens it) */
	static final Set<String> LOCAL = Set.of("wait_for_user", "read_recording", "search_reference", "list_presets3d", "describe_preset3d", "convert_hypercard", "attach_app", "detach_app");
	/** Made here of other tools, which go to the app while attached (set_menus: get_script, set_script, run_handler, get_menus) */
	static final Set<String> COMPOSED = Set.of("set_menus");
	/**
	 * The file tools: done here, attached or not (HzMcp.fileTool): the stack read when none is given is a copy of the app's
	 * (copy_stack), and nothing is written over the stack in front of it (front_stack). make_extension with use goes to the app
	 * while attached (refused: the user installs the package there)
	 */
	static final Set<String> FILES = Set.of("unpack_stack", "pack_stack", "get_stack_text", "check_stack", "migrate_stacks", "make_extension");
	/** The tools done here on a copy of the stack in front of the app as it is now (the app writes it: copy_stack) */
	static final Set<String> ON_COPY = Set.of("run_tests", "godot_check", "godot_export", "export_stack", "export_movie", "check_web");

	/** The connection is gone (the app quit, or the user turned AI connections off) */
	static final class Gone extends IOException {
		Gone(String message) { super(message); }
	}

	/** HyperZebra did not answer the call in time; the text says what became of the call (cancelled first: it does not run later) */
	static final class NoAnswer extends IOException {
		NoAnswer(String message) { super(message); }
	}

	/** No line at all for this long: the app no longer answers (it says "pending" every few seconds: LiveLink.keepAliveMillis) */
	static long idleMillis() { return Long.getLong("hz.livelink.idle", 60_000L); }
	/** After a cancel at the time limit, how long the app's answer is waited for */
	static long graceMillis() { return Long.getLong("hz.livelink.grace", 15_000L); }

	/** HyperZebra cannot be reached, or refused: the text says what the user can do */
	static final class Unreachable extends Exception {
		Unreachable(String message) { super(message); }
	}

	static final String TURN_ON = "ask the user to start HyperZebra, open the stack and turn on Script Editor ▸ File ▸ Allow AI Assistant Connections";

	/** What the app said to hello: its name and version, the stack in front */
	final Map<String, Object> hello;
	private final Socket socket;
	private final BufferedReader in;
	private final Writer out;
	private int nextId = 1;
	/** the id of the tools/call waiting for its answer (0: none), for cancel */
	private volatile int waiting;

	private HzMcpLive(Socket socket, BufferedReader in, Writer out, Map<String, Object> hello) {
		this.socket = socket;
		this.in = in;
		this.out = out;
		this.hello = hello;
	}

	/** Where the app says how to reach it (HyperZebra's state folder: hz.state.dir moves it for both) */
	static File connectionFile() { return new File(AppPaths.stateDirectory(), LiveLink.FILE_NAME); }

	/** Connects and says hello as client (the name the MCP client gave in initialize); waits while the user is asked */
	static HzMcpLive connect(String client) throws Unreachable {
		File f = connectionFile();
		if (!f.isFile()) throw new Unreachable("HyperZebra is not running, or it does not allow AI connections: " + TURN_ON + ".");
		Map<String, Object> info;
		try {
			Object o = LspJson.parse(Files.readString(f.toPath(), StandardCharsets.UTF_8));
			if (!(o instanceof Map)) throw new IOException("not a JSON object");
			@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
			info = m;
		} catch (IOException | RuntimeException e) {
			throw new Unreachable("Could not read " + f.getPath() + " (" + e.getMessage() + "): " + TURN_ON + ".");
		}
		Object port = info.get("port"), token = info.get("token"), pid = info.get("pid");
		if (!(port instanceof Number) || !(token instanceof String)) throw new Unreachable(f.getPath() + " is not HyperZebra's: " + TURN_ON + ".");
		if (pid instanceof Number n && !ProcessHandle.of(n.longValue()).map(ProcessHandle::isAlive).orElse(false))
			throw new Unreachable("The HyperZebra that allowed AI connections is no longer running: " + TURN_ON + ".");
		Object protocol = info.get("protocol");
		if (protocol instanceof Number n && n.intValue() != LiveLink.PROTOCOL)
			throw new Unreachable("HyperZebra " + info.get("version") + " speaks another version of the live link (" + n.intValue() + ", this hz " + LiveLink.PROTOCOL
				+ "): use the hz of the same HyperZebra.");
		Socket s = new Socket();
		try {
			s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), ((Number) port).intValue()), 3000);
			BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
			Writer out = new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8);
			HzMcpLive live = new HzMcpLive(s, in, out, new LinkedHashMap<>());
			// the user is asked to allow the client: give them time to answer
			Map<String, Object> reply = live.request("hello", LspJson.obj("token", token, "client", client == null || client.isBlank() ? "hz mcp" : client,
				"pid", ProcessHandle.current().pid(), "protocol", LiveLink.PROTOCOL), 600_000, false, null);
			Object error = reply.get("error");
			if (error != null) {
				live.close();
				throw new Unreachable("HyperZebra refused: " + LspJson.str(error, "message"));
			}
			Map<String, Object> result = LspJson.map(reply, "result");
			if (result != null) live.hello.putAll(result);
			return live;
		} catch (IOException e) {
			try { s.close(); } catch (IOException ignored) { }
			throw new Unreachable("Could not connect to HyperZebra (" + e.getMessage() + "): " + TURN_ON + ".");
		}
	}

	/** A tool done by the app: its MCP result (content, isError). Gone when the connection is gone; NoAnswer when the app
	 *  did not answer in time (the call was cancelled first). waiting hears what the call waits for ("user", "queued",
	 *  "working") each time the app says it. The time limit is counted while the app works on it, not while it waits for the
	 *  user: 10 minutes, or the run's own time limit and a minute */
	synchronized Map<String, Object> call(String tool, Map<String, Object> arguments, java.util.function.Consumer<String> waiting) throws IOException {
		Map<String, Object> args = arguments == null ? new LinkedHashMap<>() : arguments;
		long limit = Long.getLong("hz.livelink.limit", 0L);
		if (limit <= 0) {
			double own = Math.max(args.get("timeout") instanceof Number n ? n.doubleValue() : 0, args.get("seconds") instanceof Number n ? n.doubleValue() : 0);
			limit = Math.max(600_000L, Math.round(own * 1000) + 60_000L);
		}
		Map<String, Object> reply = request("tools/call", LspJson.obj("name", tool, "arguments", args), limit, true, waiting);
		Object error = reply.get("error");
		if (error != null) {
			// (a mistake of the link itself, not of the tool: given as the tool's error)
			Map<String, Object> m = LspJson.obj("content", List.of(LspJson.obj("type", "text", "text", "HyperZebra: " + LspJson.str(error, "message"))));
			m.put("isError", true);
			return m;
		}
		Map<String, Object> result = LspJson.map(reply, "result");
		if (result == null) throw new IOException("HyperZebra gave no result");
		if (reply.get("timedOut") instanceof Number t) {
			// (given up at the time limit: the app's answer to the cancel says what became of it)
			List<Object> content = new java.util.ArrayList<>();
			content.add(LspJson.obj("type", "text", "text", "HyperZebra had not finished after " + t.longValue() / 1000 + " s of work, so hz mcp cancelled the call "
				+ "(it does not run later). HyperZebra's answer follows."));
			if (result.get("content") instanceof List<?> l) content.addAll(l);
			result = new LinkedHashMap<>(result);
			result.put("content", content);
			result.put("isError", true);
		}
		return result;
	}

	/** Stops the run the app is doing for the call waiting now (any thread: hz mcp's input thread, at the client's
	 *  notifications/cancelled); its answer then says cancelled */
	void cancel() {
		int id = waiting;
		if (id == 0) return;
		try { send(LspJson.obj("jsonrpc", "2.0", "method", "cancel", "params", LspJson.obj("id", id))); }
		catch (IOException e) { /* (the connection is gone: the call finds out) */ }
	}

	private void send(Map<String, Object> message) throws IOException {
		synchronized (out) {
			out.write(LspJson.write(message) + "\n");
			out.flush();
		}
	}

	private Map<String, Object> request(String method, Map<String, Object> params, long limitMillis, boolean cancellable,
			java.util.function.Consumer<String> waitingFor) throws IOException {
		int id = nextId++;
		try { send(LspJson.obj("jsonrpc", "2.0", "id", id, "method", method, "params", params)); }
		catch (IOException e) { throw new Gone("HyperZebra closed the connection (" + e.getMessage() + ")"); }
		if (cancellable) waiting = id;
		try { return answerTo(id, limitMillis, waitingFor); }
		finally { waiting = 0; }
	}

	/** The app's answer to id. The time limit counts the time the app says it works on the call (or says nothing new), not
	 *  the time it waits for the user's answer; at the limit the call is cancelled, and its answer (it says cancelled) is
	 *  waited for a little; if none comes, the connection is closed, which drops the call in the app (LiveLink.serve) */
	private Map<String, Object> answerTo(int id, long limitMillis, java.util.function.Consumer<String> waitingFor) throws IOException {
		long counted = 0, mark = System.nanoTime(), cancelledAt = 0;
		String state = "working";
		for (;;) {
			int wait = (int) Math.max(1, cancelledAt != 0 ? Math.min(idleMillis(), graceMillis() - (System.nanoTime() - cancelledAt) / 1_000_000) : idleMillis());
			socket.setSoTimeout(wait);
			String line;
			try { line = in.readLine(); }
			catch (SocketTimeoutException e) {
				close(); // (the line under way may be cut: the connection is not trusted any more; the app drops the call)
				if (cancelledAt != 0)
					throw new NoAnswer("HyperZebra had not finished after " + limitMillis / 1000 + " s and did not stop when asked: hz mcp closed the connection, "
						+ "so the call cannot run later (it may have done part of its work). Ask the user to look at HyperZebra.");
				throw new NoAnswer("HyperZebra did not answer for " + idleMillis() / 1000 + " s (it may be hung or very busy): hz mcp closed the connection, "
					+ "so the call cannot run later. Ask the user to look at HyperZebra.");
			} catch (IOException e) {
				throw new Gone("HyperZebra closed the connection (" + e.getMessage() + ")");
			}
			if (line == null) throw new Gone("HyperZebra closed the connection");
			long now = System.nanoTime();
			if (!"user".equals(state)) counted += (now - mark) / 1_000_000;
			mark = now;
			if (line.isBlank()) continue;
			Object o;
			try { o = LspJson.parse(line); } catch (RuntimeException e) { continue; }
			if (!(o instanceof Map)) continue;
			@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
			Object rid = m.get("id");
			if (rid instanceof Number n && n.intValue() == id) {
				if (cancelledAt != 0) m.put("timedOut", limitMillis);
				return m;
			}
			if ("pending".equals(LspJson.str(m, "method"))) {
				Map<String, Object> p = LspJson.map(m, "params");
				if (p != null && p.get("id") instanceof Number n && n.intValue() == id && LspJson.str(p, "state") != null) {
					state = LspJson.str(p, "state");
					if (waitingFor != null) waitingFor.accept(state);
				}
			}
			// (anything else - an answer to a call given up before, a notification of a later version - is passed over)
			if (cancelledAt == 0 && counted >= limitMillis) {
				if (waiting != id) { // (hello: nothing to cancel)
					close();
					throw new NoAnswer("HyperZebra did not answer within " + limitMillis / 1000 + " s: hz mcp closed the connection.");
				}
				cancel(); // (the app answers it soon: a run stops as with Command-period)
				cancelledAt = System.nanoTime();
			}
		}
	}

	boolean isOpen() { return !socket.isClosed(); }

	@Override public void close() {
		try { socket.close(); } catch (IOException ignored) { }
	}
}
