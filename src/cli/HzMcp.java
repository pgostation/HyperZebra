import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * HyperZebra as an MCP server (Model Context Protocol): an AI assistant (Claude and others) reads a stack's structure as
 * text, reads and rewrites its scripts, runs its handlers and looks at its cards, all through tools.
 *
 *   hz mcp [<stack>] [--timeout <s>] [--real-time] [--lang <tag>] [--quiet] [--attach]
 *
 * JSON-RPC 2.0, one message per line on standard input and output (the MCP "stdio" transport). It runs the command line's
 * headless core (CliSession: no windows, the browser player's HyperTalk), on a working copy of the stack: what scripts do
 * while they run (fields filled, cards gone to) stays in the copy. The scripts the assistant changes are written to the
 * stack's own file only by save_stack, which by default writes those scripts and nothing else, and keeps what they
 * replaced in the Script Editor's history (Script Editor ▸ 変更と履歴), so a change can be taken back there.
 *
 * Objects are named by a key that stays when they are renamed ("stack", "card:3001", "bg:2305", "card:3001:button:2",
 * "bg:2305:field:1", "behavior:5") or by any HyperTalk reference the stack understands ('card button "OK" of card 2').
 *
 * new_stack makes a stack; new_card, delete_card, new_part, delete_part, set_properties and import_media change its cards,
 * parts (2D layers and tilesets too), properties and files (HzMcpAuthoring), and so do the 3D tools: kept as changes done
 * again on the stack as its file has it when save_stack (mode "changes", the default) writes them, so what the runs did is
 * not written with them. convert_hypercard makes a HyperCard stack into one (HzConvert).
 *
 * Besides the tools: run_tests (HzMcpTests: hz test in a child process), the user's input (double_click, drag, type_text,
 * press_keys: HeadlessPointer, HeadlessKeys), Godot (HzMcpGodot), resources and search_reference (HzMcpResources), prompts
 * (HzMcpPrompts). A reader thread takes the requests, so ping is answered and notifications/cancelled stops a run while a
 * tool works; notifications/progress goes to a request with a progressToken.
 *
 * attach_app (or --attach) connects to the HyperZebra app the user has open (HzMcpLive, LIVE-LINK-SPEC-ja.md): the stack
 * tools it does (HzMcpLive.TOOLS) then go to the stack in front of the user's card window, done there by LiveLinkTools with
 * this class's view of a stack (viewOf); the others wait for detach_app.
 */
final class HzMcp {
	static final String[] PROTOCOLS = {"2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"};

	private final CliSession s;
	/** The stack as the user named it (its .hzb file or folder), the working copy, the stack opened from the copy */
	private File original, copy;
	private OStack stack;
	private boolean startUpRan;
	/** The scripts changed by set_script/edit_script since the stack was opened or saved, by key */
	private LinkedHashMap<String, String> edited = new LinkedHashMap<>();
	/** What those scripts were when the stack was opened (or last saved) */
	private LinkedHashMap<String, String> before = new LinkedHashMap<>();
	/** the stack's shaders changed by set_shader3d and not saved: name → text (null: given up), put in again on reset */
	private LinkedHashMap<String, String> editedShaders = new LinkedHashMap<>();
	/** the cards, parts and properties new_card, delete_card, new_part, delete_part and set_properties changed, not saved */
	private HzMcpAuthoring authoring = new HzMcpAuthoring();
	/** what reset_stack could not do again (the changes left out), for its reply */
	private List<String> droppedAtReopen = List.of();
	/** a copy of the stack's file was kept in Stack Backups before this server first wrote it (or new_stack made it) */
	private boolean backedUp;
	/** the changes above in the order the tools made them (list_changes, undo_change) */
	private List<Change> log = new ArrayList<>();

	/**
	 * One change a tool made and has not saved: a script's new text (kind "script": previous is its text before), a shader's
	 * (kind "shader": previous its text before, null when there was none; had/hadValue what editedShaders held), or a change of
	 * cards, parts and properties (kind "change": op)
	 */
	record Change(String tool, String kind, String key, String what, String previous, boolean had, String hadValue, HzMcpAuthoring.Op op) {}

	/**
	 * One stack's own state, kept apart (the fields above are the current one's): the stack opened here (home) and each other
	 * one a run went to (go stack, open stack …). The tools work on the stack the scripts are in, so a stack of several stacks
	 * is changed where it is run; each keeps its changes until its save_stack, and they are done again when the session reads
	 * it again from its copy (reset_stack, a changed file) rather than as it kept it.
	 */
	private static final class StackState {
		File original, copy;
		OStack stack;
		boolean startUpRan, backedUp;
		LinkedHashMap<String, String> edited = new LinkedHashMap<>(), before = new LinkedHashMap<>(), editedShaders = new LinkedHashMap<>();
		HzMcpAuthoring authoring = new HzMcpAuthoring();
		List<String> droppedAtReopen = List.of();
		List<Change> log = new ArrayList<>();
		/** the name the session keeps the stack left under (HeadlessStacks.saved), when it is known */
		String kept;
		/** a recording resumed (resume_recording): the .hzreplay; the stack is a copy in the work folder, never saved */
		File recording;
		/** the stack read last that has the changes in it (done again in it, or as the session kept it) */
		OStack hasThem;
		boolean hasChanges() { return !edited.isEmpty() || !editedShaders.isEmpty() || !authoring.ops.isEmpty(); }
	}
	/** Each stack's state by the canonical path of the user's stack (the stack opened here first) */
	private final LinkedHashMap<String, StackState> states = new LinkedHashMap<>();
	/** the stack opened here (open_stack, new_stack), and the one the scripts are in now */
	private StackState home, cur;
	/** The run of debug_start, waiting at a pause on its own thread (HzMcpPause); null: none */
	private volatile HzMcpPause debugging;
	/** The tools that only look, done while a debug run waits (with the debugger's own) */
	static final List<String> PAUSED_LOOKS = List.of("get_stack", "get_card", "list_scripts", "get_script", "search_scripts", "search_stacks", "check_scripts",
		"screenshot", "get_text", "list_media", "search_reference");
	static final java.util.Set<String> PAUSED_OK = new java.util.HashSet<>(List.of("debug_start", "debug_step", "debug_evaluate", "debug_stop"));
	static { PAUSED_OK.addAll(PAUSED_LOOKS); }
	/** Where the pointer is on the card, from the first hover (or play's move or click) on; null: none placed (HzMcpPlay) */
	private HzMcpPlay.Pointer pointer;
	/** the tool being done (the changes' log) */
	private String doing = "";

	/** The current stack's fields written back into its state */
	private void store() {
		if (cur == null) return;
		cur.original = original; cur.copy = copy; cur.stack = stack; cur.startUpRan = startUpRan; cur.backedUp = backedUp;
		cur.edited = edited; cur.before = before; cur.editedShaders = editedShaders; cur.authoring = authoring;
		cur.droppedAtReopen = droppedAtReopen; cur.log = log;
	}
	/** Another stack's state made the current one */
	private void switchTo(StackState w) {
		if (w == cur) return;
		store();
		cur = w;
		original = w.original; copy = w.copy; stack = w.stack; startUpRan = w.startUpRan; backedUp = w.backedUp;
		edited = w.edited; before = w.before; editedShaders = w.editedShaders; authoring = w.authoring;
		droppedAtReopen = w.droppedAtReopen; log = w.log;
	}
	/** Every stack's state as it is now (the current one written back first) */
	private java.util.Collection<StackState> allStates() { store(); return states.values(); }

	/** the language the server speaks (--lang), for the processes it starts (run_tests) */
	private String lang = "en";

	private HzMcp(CliSession s) {
		this.s = s;
		if (s != null) HeadlessStacks.opened = this::stackOpened; // (a reader of the app's stack runs nothing: viewOf)
	}

	/** A reader of a stack this server did not open: the one open in HyperZebra, for the tools the app does over the live link
	 *  (LiveLinkTools): its structure, parts, scripts and problems as these tools give them; it runs nothing */
	static HzMcp viewOf(OStack stack, File path) {
		HzMcp v = new HzMcp(null);
		v.stack = stack;
		v.original = path;
		return v;
	}

	// ------------------------------------------------------------------------------------------------ the live link

	/** The connection to the HyperZebra app (attach_app, --attach), or null (LIVE-LINK-SPEC-ja.md) */
	private HzMcpLive live;
	/** The stack tools go to the app (attach_app, or --attach: connected at the first of them) */
	private boolean attached;
	/** The MCP client's name (initialize's clientInfo), for the dialog in which the user allows it */
	private String clientName;

	private Map<String, Object> attach() throws ToolError {
		if (live != null) live.close();
		live = null;
		try { live = HzMcpLive.connect(clientName); }
		catch (HzMcpLive.Unreachable e) { throw new ToolError(e.getMessage()); }
		attached = true;
		Map<String, Object> m = LspJson.obj("attached", true);
		m.putAll(live.hello);
		m.put("note", live.hello.get("stack") == null
			? "Connected, but no stack is open in HyperZebra: ask the user to open one. Then get_stack, get_script, set_script … work on it."
			: "The stack tools now work on the stack in front of the user's card window: they see each change at once, and the app saves it "
				+ "(a run's changes too, as the user's own play; save_stack saves now). run_tests and the Godot export work on a copy of it; "
				+ "open_stack, new_stack, godot_import and reset_stack ask the user. detach_app goes back to this server's working copy.");
		return m;
	}

	private Map<String, Object> detach() {
		boolean was = attached;
		if (live != null) live.close();
		live = null;
		attached = false;
		Map<String, Object> m = LspJson.obj("attached", false, "wasAttached", was);
		m.put("workingCopy", stack == null ? null : original.getPath());
		m.put("note", stack == null ? "The stack tools work on this server's working copy again: open_stack or new_stack first." : "The stack tools work on this server's working copy again, as it was.");
		return m;
	}

	/**
	 * run_tests, godot_check, godot_export while attached (LIVE-LINK-SPEC-ja.md §5.6): the app writes the stack in front by its
	 * own rules and copies it into a temporary folder (copy_stack); this server works on that copy as on its own working copy's
	 * (the stack's file as the user has it, for the folder around it), then removes it
	 */
	private Reply onLiveCopy(String name, Map<String, Object> a) throws ToolError, IOException {
		Reply got = liveTool("copy_stack", new LinkedHashMap<>());
		if (got.error) return got;
		Map<String, Object> info = asMap(LspJson.parse(LspJson.str(got.content.get(0), "text")));
		File copyFolder = new File(LspJson.str(info, "copy")), stackFile = new File(LspJson.str(info, "stackFile"));
		try {
			Map<String, Object> m;
			switch (name) {
				case "run_tests":
					m = HzMcpTests.run(this, stackFile, copyFolder, s.scratchFolder("tests"), a, lang,
						a.get("timeout") instanceof Number n ? Math.round(n.doubleValue() * 1000) : s.timeoutMillis);
					if (cancelledNow) m.put("cancelled", true);
					// (not the working copy's "as save_stack would write it": the app's stack as it is now, what runs changed too)
					m.put("stack", "a copy of the stack as HyperZebra has it now (saved first by the app's rules; what runs changed is in it too)");
					break;
				case "godot_check": {
					Object o = HzMcpGodot.check(copyFolder, stackFile);
					m = o instanceof Map<?, ?> ? asMap(o) : LspJson.obj("result", o);
					break;
				}
				case "export_stack":
					m = HzMcpExport.exportStack(this, copyFolder, stackFile, a);
					m.put("stack", "a copy of the stack as HyperZebra has it now (saved first by the app's rules)");
					break;
				case "check_web": {
					Reply checked = HzMcpWebCheck.run(this, copyFolder, stackFile, a);
					m = asMap(LspJson.parse(LspJson.str(checked.content.get(0), "text")));
					m.put("stack", "a copy of the stack as HyperZebra has it now (saved first by the app's rules)");
					Map<String, Object> out = LspJson.obj("live", true);
					out.putAll(m);
					Reply r = new Reply().json(out);
					for (int i = 1; i < checked.content.size(); i++) r.content.add(checked.content.get(i));
					return r;
				}
				case "export_movie":
					m = HzMcpExport.exportMovie(this, copyFolder, stackFile, a);
					m.put("stack", "a copy of the stack as HyperZebra has it now (saved first by the app's rules); its scripts ran on the movie's own clock");
					break;
				default:
					m = HzMcpGodot.export(copyFolder, stackFile, besideStack(need(a, "folder"), stackFile), bool(a, "force", false));
			}
			Map<String, Object> out = LspJson.obj("live", true);
			out.putAll(m);
			out.put("note", "Done on a copy of " + LspJson.str(info, "stack") + " as HyperZebra has it now (saved first by the app's rules); the stack itself is not changed");
			Reply r = new Reply().json(out);
			if (name.equals("run_tests")) r.error = !Boolean.TRUE.equals(m.get("ok")) && m.get("failures") == null;
			return r;
		} finally {
			try { CliSession.deleteTree(copyFolder.getParentFile().toPath()); } catch (IOException ignored) { }
		}
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> asMap(Object o) { return o instanceof Map ? new LinkedHashMap<>((Map<String, Object>) o) : new LinkedHashMap<>(); }

	/** A tool done by the app on its open stack: its result as the app gave it */
	private Reply liveTool(String name, Map<String, Object> a) throws ToolError {
		if (live == null || !live.isOpen()) attach();
		Map<String, Object> result;
		HzMcpLive link = live;
		if (HzMcpLive.RUNS.contains(name)) {
			// a run in the app: under this server's time limit (--timeout) unless the call gives its own, and stopped there
			// by the client's notifications/cancelled (as Command-period)
			if (!(a.get("timeout") instanceof Number) && s.timeoutMillis > 0) {
				a = new LinkedHashMap<>(a);
				a.put("timeout", s.timeoutMillis / 1000.0);
			}
		}
		// (any live call: the client's notifications/cancelled cancels it in the app - a call queued or waiting for the user's
		// answer is answered at once and does nothing afterwards, a run stops as with Command-period)
		onCancel = link::cancel;
		long[] told = {0};
		try {
			result = link.call(name, a, state -> {
				// the user is being asked in HyperZebra: the client hears it (its own time limit may start again on progress)
				if ("user".equals(state)) progress(++told[0], 0, "Waiting for the user to answer HyperZebra's question");
			});
		} catch (HzMcpLive.NoAnswer e) {
			if (!link.isOpen()) live = null;
			throw new ToolError(e.getMessage() + " attach_app connects again; detach_app goes back to this server's working copy.");
		} catch (IOException e) {
			link.close();
			live = null;
			throw new ToolError("The connection to HyperZebra is gone (" + e.getMessage() + "): it quit, or the user turned AI connections off. "
				+ "attach_app connects again; detach_app goes back to this server's working copy.");
		}
		Reply r = new Reply();
		if (result.get("content") instanceof List<?> l) r.content.addAll(l);
		r.error = Boolean.TRUE.equals(result.get("isError"));
		return r;
	}

	static int main(String[] a) throws Exception {
		String stackPath = null, lang = "en";
		boolean realTime = false, quiet = false, attach = false;
		long timeout = 30_000;
		for (int i = 0; i < a.length; i++) {
			String o = a[i];
			try {
				switch (o) {
					case "--timeout": timeout = Math.round(Double.parseDouble(a[++i]) * 1000); break;
					case "--real-time": realTime = true; break;
					case "--lang": lang = a[++i]; break;
					case "--quiet": case "-q": quiet = true; break;
					case "--attach": attach = true; break;
					default:
						if (o.startsWith("-")) return HzCli.usage("unknown option " + o);
						if (stackPath != null) return HzCli.usage("one stack only (" + stackPath + ", " + o + ")");
						stackPath = o;
				}
			} catch (ArrayIndexOutOfBoundsException e) {
				return HzCli.usage(o + " needs a value");
			} catch (NumberFormatException e) {
				return HzCli.usage(o + " needs a number");
			}
		}
		BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
		// the interpreter's own log goes to stderr (an MCP client keeps it in its log); --quiet keeps it in memory
		CliSession s = new CliSession(!quiet);
		s.setUp(lang, realTime);
		TalkWarnings.enabled = true; //each run's result lists what its scripts did that is most likely a mistake
		s.timeoutMillis = timeout;
		HeadlessStacks.unpack = true; // a packed .hzb is opened as a folder, so that the copy can be written
		s.onHardTimeout = () -> s.err.println("hz mcp: a script did not stop within 10 s of the time limit; the server ends");
		HzMcp server = new HzMcp(s);
		server.lang = lang;
		server.attached = attach; // (connected at the first stack tool: HyperZebra need not be running yet)
		// (a double click in a field measures its text to find the word)
		HeadlessPointer.textGfx = () -> new SwingMediaGfx(new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB));
		if (stackPath != null) {
			try { server.openStack(new File(stackPath), true); }
			catch (IOException e) { s.err.println("hz mcp: " + e.getMessage()); }
		}
		// read on a thread of its own, so that a cancel (and a ping) is seen while a tool runs
		java.util.concurrent.LinkedBlockingQueue<String> lines = new java.util.concurrent.LinkedBlockingQueue<>();
		String end = new String("end of input");
		Thread reader = new Thread(() -> {
			try {
				for (String line; (line = in.readLine()) != null; ) {
					if (line.isBlank()) continue;
					try { if (server.handledAtOnce(line)) continue; }
					catch (RuntimeException e) { e.printStackTrace(s.err); }
					lines.add(line);
				}
			} catch (IOException e) {
				s.err.println("hz mcp: " + e.getMessage());
			} finally {
				lines.add(end);
			}
		}, "hz mcp: input");
		reader.setDaemon(true);
		reader.start();
		for (String line; (line = lines.take()) != end; ) {
			String reply;
			try { reply = server.handle(line); }
			catch (RuntimeException e) {
				e.printStackTrace(s.err);
				reply = LspJson.write(error(null, -32603, "Internal error: " + e));
			}
			if (reply != null) server.write(reply);
		}
		return HzCli.OK;
	}

	/** A line out (a reply, a notification), whole */
	void write(String line) { synchronized (s.out) { s.out.println(line); s.out.flush(); } }

	// ------------------------------------------------------------------------------------------------ cancel, progress

	/** the request being handled (its id as idKey gives it), null between requests */
	private volatile String running;
	/** requests cancelled before they were handled (their ids) */
	private final java.util.Set<String> cancelledEarly = java.util.concurrent.ConcurrentHashMap.newKeySet();
	/** the request being handled was cancelled: no reply is sent (MCP: the client no longer waits for one) */
	private volatile boolean cancelledNow;
	/** the progress token of the request being handled (null: the client asked for no progress) */
	private volatile Object progressToken;
	private long progressSentAt;
	private double progressSent = -1;
	/** what stops a tool's work that is not a script (run_tests' process) when it is cancelled */
	volatile Runnable onCancel;

	static String idKey(Object id) {
		if (id instanceof Number n) return n.doubleValue() == Math.rint(n.doubleValue()) ? String.valueOf(n.longValue()) : String.valueOf(n);
		return String.valueOf(id);
	}

	/** On the input thread: a cancel (notifications/cancelled) and a ping are handled as they come; true: handled */
	boolean handledAtOnce(String line) {
		Object msg;
		try { msg = LspJson.parse(line); } catch (RuntimeException e) { return false; }
		if (!(msg instanceof Map)) return false;
		@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) msg;
		String method = LspJson.str(m, "method");
		if ("ping".equals(method) && m.containsKey("id")) {
			write(LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", m.get("id"), "result", new LinkedHashMap<>())));
			return true;
		}
		if ("notifications/cancelled".equals(method)) {
			Map<String, Object> p = LspJson.map(m, "params");
			Object id = p == null ? null : p.get("requestId");
			if (id == null) return true;
			String k = idKey(id);
			if (k.equals(running)) {
				cancelledNow = true;
				s.cancel();
				Runnable c = onCancel;
				if (c != null) try { c.run(); } catch (RuntimeException e) { e.printStackTrace(s.err); }
			} else cancelledEarly.add(k);
			return true;
		}
		return false;
	}

	/** Tells the client how far the request has got (when it asked: _meta.progressToken), at most 4 times a second */
	void progress(double done, double total, String message) {
		Object token = progressToken;
		if (token == null || done <= progressSent) return;
		long now = System.nanoTime();
		if (done < total && now - progressSentAt < 250_000_000L) return;
		progressSentAt = now;
		progressSent = done;
		Map<String, Object> p = LspJson.obj("progressToken", token, "progress", done);
		if (total > 0) p.put("total", total);
		if (message != null) p.put("message", message);
		write(LspJson.write(LspJson.obj("jsonrpc", "2.0", "method", "notifications/progress", "params", p)));
	}

	// ------------------------------------------------------------------------------------------------ JSON-RPC

	/** One message in; the reply's text, or null for a notification */
	String handle(String line) {
		Object msg;
		try { msg = LspJson.parse(line); }
		catch (RuntimeException e) { return LspJson.write(error(null, -32700, "Parse error: " + e.getMessage())); }
		if (msg instanceof List<?> batch && !batch.isEmpty()) {
			// (a JSON-RPC batch, which a client of 2025-03-26 may send: each message in turn, the replies in one array)
			List<String> replies = new ArrayList<>();
			for (Object one : batch) { String r = handleOne(one); if (r != null) replies.add(r); }
			return replies.isEmpty() ? null : "[" + String.join(",", replies) + "]";
		}
		return handleOne(msg);
	}

	private String handleOne(Object msg) {
		if (!(msg instanceof Map)) return LspJson.write(error(null, -32600, "Invalid request"));
		@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) msg;
		String method = LspJson.str(m, "method");
		Object id = m.get("id");
		if (method == null) return null; // a response to us: we ask nothing
		Map<String, Object> params = LspJson.map(m, "params");
		boolean notification = !m.containsKey("id");
		if (!notification && cancelledEarly.remove(idKey(id))) return null; // (cancelled before it was handled)
		Map<String, Object> meta = params == null ? null : LspJson.map(params, "_meta");
		progressToken = meta == null ? null : meta.get("progressToken");
		progressSent = -1;
		progressSentAt = 0;
		cancelledNow = false;
		running = notification ? null : idKey(id);
		try { return answer(method, id, params, notification); }
		finally {
			running = null;
			progressToken = null;
			onCancel = null;
		}
	}

	private String answer(String method, Object id, Map<String, Object> params, boolean notification) {
		Map<String, Object> result;
		switch (method) {
			case "initialize": result = initialize(params); break;
			case "ping": result = new LinkedHashMap<>(); break;
			case "tools/list": result = LspJson.obj("tools", HzMcpTools.list()); break;
			case "tools/call": result = callTool(LspJson.str(params, "name"), LspJson.map(params, "arguments")); break;
			case "resources/list": result = LspJson.obj("resources", HzMcpResources.list(this)); break;
			case "resources/templates/list": result = LspJson.obj("resourceTemplates", HzMcpResources.templates()); break;
			case "resources/read": {
				String uri = LspJson.str(params, "uri");
				Object contents;
				try { contents = HzMcpResources.read(this, uri); }
				catch (ToolError e) { return LspJson.write(error(id, -32002, e.getMessage())); }
				result = LspJson.obj("contents", contents);
				break;
			}
			case "prompts/list": result = LspJson.obj("prompts", HzMcpPrompts.list()); break;
			case "prompts/get": {
				try { result = HzMcpPrompts.get(LspJson.str(params, "name"), LspJson.map(params, "arguments")); }
				catch (ToolError e) { return LspJson.write(error(id, -32602, e.getMessage())); }
				break;
			}
			default:
				if (notification) return null; // notifications/initialized …
				return LspJson.write(error(id, -32601, "Method not found: " + method));
		}
		if (notification || cancelledNow) return null;
		return LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", id, "result", result));
	}

	static Map<String, Object> error(Object id, int code, String message) {
		return LspJson.obj("jsonrpc", "2.0", "id", id, "error", LspJson.obj("code", code, "message", message));
	}

	/** JSON as an assistant reads it best: the top object one key a line, a list of objects one object a line, the rest
	 *  compact (indented JSON costs several times the tokens) */
	static String tidy(Object v) {
		if (!(v instanceof Map)) return LspJson.write(v);
		StringBuilder b = new StringBuilder("{");
		boolean first = true;
		for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
			b.append(first ? "\n  " : ",\n  ");
			first = false;
			b.append(LspJson.write(String.valueOf(e.getKey()))).append(": ");
			Object x = e.getValue();
			if (x instanceof List && !((List<?>) x).isEmpty() && (((List<?>) x).get(0) instanceof Map || ((List<?>) x).get(0) instanceof List)) {
				b.append('[');
				List<?> l = (List<?>) x;
				for (int i = 0; i < l.size(); i++) b.append(i == 0 ? "\n    " : ",\n    ").append(LspJson.write(l.get(i)));
				b.append("\n  ]");
			} else b.append(LspJson.write(x));
		}
		return b.append(first ? "}" : "\n}").toString();
	}

	private Map<String, Object> initialize(Map<String, Object> params) {
		Map<String, Object> client = params == null ? null : LspJson.map(params, "clientInfo");
		if (client != null) clientName = LspJson.str(client, "name");
		String asked = LspJson.str(params, "protocolVersion");
		String version = PROTOCOLS[0];
		for (String p : PROTOCOLS) if (p.equals(asked)) version = p;
		return LspJson.obj(
			"protocolVersion", version,
			"capabilities", LspJson.obj("tools", LspJson.obj("listChanged", false), "resources", LspJson.obj("subscribe", false, "listChanged", false),
				"prompts", LspJson.obj("listChanged", false)),
			"serverInfo", LspJson.obj("name", "hyperzebra", "title", "HyperZebra", "version", HZ.longVersion),
			"instructions", HzMcpTools.INSTRUCTIONS);
	}

	/** A tool's result: its texts (and image), isError when it failed */
	static final class Reply {
		final List<Object> content = new ArrayList<>();
		boolean error;
		Reply json(Object value) { content.add(LspJson.obj("type", "text", "text", tidy(value))); return this; }
		Reply text(String t) { content.add(LspJson.obj("type", "text", "text", t)); return this; }
		Reply image(byte[] png) {
			content.add(LspJson.obj("type", "image", "data", java.util.Base64.getEncoder().encodeToString(png), "mimeType", "image/png"));
			return this;
		}
		Map<String, Object> toMap() {
			Map<String, Object> m = LspJson.obj("content", content);
			if (error) m.put("isError", true);
			return m;
		}
	}

	/** The argument that names a file of this server's, by tool: relative, it is the server's (the app has another working folder) */
	private static final Map<String, String> FILE_ARGUMENT = Map.of("import_media", "file", "import_package", "package", "export_media", "to", "install_extension", "file");

	/** The arguments with the file the tool names made absolute ("out/" stays a folder); others (a card, a path beside the stack) as given */
	static Map<String, Object> absolutePaths(String tool, Map<String, Object> a) {
		String k = FILE_ARGUMENT.get(tool);
		if (k == null || !(a.get(k) instanceof String v) || v.isBlank() || new File(v).isAbsolute()) return a;
		Map<String, Object> b = new LinkedHashMap<>(a);
		String abs = new File(v).getAbsolutePath();
		b.put(k, v.endsWith("/") || v.endsWith(File.separator) ? abs + File.separator : abs);
		return b;
	}

	/** A mistake the assistant can put right (no stack open, no such object): its text is the tool's error */
	static final class ToolError extends Exception {
		ToolError(String message) { super(message); }
	}

	private Map<String, Object> callTool(String name, Map<String, Object> args) {
		if (args == null) args = new LinkedHashMap<>();
		Reply r;
		doing = name == null ? "" : name;
		StackState at = cur;
		int mark = log.size();
		try {
			try { r = tool(name == null ? "" : name, args); }
			finally { syncLog(at, mark); } // (a tool that failed part way: what it changed is its own)
		} catch (ToolError e) {
			r = new Reply().text(e.getMessage());
			r.error = true;
		} catch (IOException e) {
			r = new Reply().text("Error: " + e.getMessage());
			r.error = true;
		} catch (RuntimeException e) {
			e.printStackTrace(s.err);
			r = new Reply().text("HyperZebra failed: " + e);
			r.error = true;
		} catch (StackOverflowError | OutOfMemoryError e) {
			// (a regular expression that goes too deep, a picture too large …: this call fails, the server goes on)
			s.err.println("hz mcp: " + name + ": " + e);
			r = new Reply().text("HyperZebra failed: " + (e instanceof StackOverflowError ? "it went too deep (a regular expression or a nesting too deep?)"
				: "not enough memory") + " (" + e + ")");
			r.error = true;
		}
		return r.toMap();
	}

	private Reply tool(String name, Map<String, Object> a) throws ToolError, IOException {
		HzMcpPause d = debugging;
		if (d != null && d.ended()) debugging = d = null;
		if (d != null && !PAUSED_OK.contains(name))
			throw new ToolError("A debug run is waiting at " + d.where() + ": debug_step, debug_evaluate or debug_stop first (meanwhile the tools "
				+ "that only look work: " + String.join(", ", PAUSED_LOOKS) + ")");
		if (d != null) return pausedTool(d, name, a);
		if (!attached && pausedLook == null) follow();
		if (name.equals("attach_app")) return new Reply().json(attach());
		// (made of get_script, set_script and run_handler: on the app's stack while attached, on the working copy else)
		if (name.equals("set_menus")) return setMenus(a);
		if (name.equals("detach_app")) return new Reply().json(detach());
		// (what a package holds: no stack needed, done here while attached too)
		if (name.equals("import_package") && bool(a, "list", false)) return new Reply().json(HzMcpAuthoring.listPackage(packageOf(a)));
		if (HzMcpLive.FILES.contains(name) && !(attached && name.equals("make_extension") && bool(a, "use", false))) return fileTool(name, a);
		if (name.equals("search_stacks")) return new Reply().json(HzMcpSearch.search(a, stacksFolder()));
		if (attached && !HzMcpLive.LOCAL.contains(name)) {
			if (name.equals("open_stack") || name.equals("new_stack")) {
				// (a path of this server's: the app has another working folder)
				Map<String, Object> b = new LinkedHashMap<>(a);
				b.put("path", new File(need(a, "path")).getAbsolutePath());
				return liveTool(name, b);
			}
			if (name.equals("debug_start") || name.equals("debug_step") || name.equals("debug_evaluate") || name.equals("debug_stop"))
				throw new ToolError(name + ": the debugger that pauses works on this server's working copy (detach_app). In HyperZebra the user's "
					+ "own debugger pauses (checkpoints in the Script Editor, Step, Trace); debug_run watches a run there without pausing.");
			if (name.equals("make_recording"))
				throw new ToolError("make_recording works on this server's working copy (detach_app): in HyperZebra the user records with "
					+ "Record & Replay ▸ Record Stack… (read_recording reads what they made).");
			if (name.equals("hover") || name.equals("play") && !LspJson.list(a, "inputs").isEmpty())
				throw new ToolError((name.equals("hover") ? "hover" : "play's inputs") + " is not done in HyperZebra: the user's own pointer and keys "
					+ "are theirs (play with keys held and film works there). detach_app to move the pointer and press keys on this server's "
					+ "working copy.");
			if (name.equals("add_extension") && a.get("file") != null) // (before the app: its add knows no package made here)
				throw new ToolError("add_extension {file} is for this server's working copy: in HyperZebra install_extension {file} first "
					+ "(the user is asked), then add_extension {id}");
			if (HzMcpLive.TOOLS.contains(name)) return liveTool(name, absolutePaths(name, a));
			if (HzMcpLive.ON_COPY.contains(name)) return onLiveCopy(name, a);
			if (name.equals("make_extension"))
				throw new ToolError("make_extension with use is not done on the stack open in HyperZebra: make it without use, then install_extension {file} "
					+ "(HyperZebra shows the user what it is and asks) and add_extension {id}");
			if (name.equals("set_save_data") || name.equals("delete_save_data"))
				throw new ToolError(name + " is for this server's own save data: the user's saves (get_save_data reads them) are theirs to change, "
					+ "in HyperZebra's File ▸ Save Data… window. detach_app to try save data on the working copy.");
			if (name.equals("resume_recording"))
				throw new ToolError("resume_recording is done on this server's working copy (detach_app). In HyperZebra the user resumes a "
					+ "recording in its replay window (Resume Operations Here); read_recording reads one here either way.");
			if (name.equals("list_changes") || name.equals("undo_change"))
				throw new ToolError(name + " is for this server's working copy. In HyperZebra the tools' changes to the card shown are steps of the "
					+ "user's Edit ▸ Undo (the replies say undo: true), a script's earlier versions are in its history (get_script_history, "
					+ "restore_script), and the app saves the changes as the user's own edits. detach_app to work on the working copy.");
			if (name.equals("touch"))
				throw new ToolError("touch is not done on the stack open in HyperZebra: the desktop app has no touch messages (its mouse held down is "
					+ "finger 1 of the touches: click and drag do that there). detach_app to try a phone's fingers on this server's working copy, "
					+ "as the web player and an exported app have them.");
			throw new ToolError(name + " is not done on the stack open in HyperZebra (attach_app): detach_app first to work on this server's working copy.");
		}
		switch (name) {
			case "open_stack": {
				String path = need(a, "path");
				refuseUnsaved(a, "open_stack");
				String password = str(a, "password");
				s.ui.stackPassword = password == null || password.isEmpty() ? null : password;
				CliSession.Outcome o = openStack(new File(path), bool(a, "run_startup", true));
				Map<String, Object> m = stackSummary();
				if (o != null && !o.ok()) m.put("startupError", errorJson(o));
				return new Reply().json(m);
			}
			case "new_stack": {
				refuseUnsaved(a, "new_stack");
				File made = newStack(need(a, "path"), num(a, "width", 512), num(a, "height", 342));
				s.ui.stackPassword = null;
				CliSession.Outcome o = openStack(made, true);
				backedUp = true; // (nothing to keep: the file is new)
				Map<String, Object> m = LspJson.obj("created", true);
				m.putAll(stackSummary());
				if (o != null && !o.ok()) m.put("startupError", errorJson(o));
				return new Reply().json(m);
			}
			case "new_card": {
				needStack();
				needModifiable();
				Map<String, Object> m = onScriptThread(() -> authoring.newCard(this, stack, a));
				return new Reply().json(unsavedNote(m));
			}
			case "delete_card": {
				needStack();
				needModifiable();
				Map<String, Object> m = onScriptThread(() -> authoring.deleteCard(this, stack, a));
				forgetScripts((String) m.get("deleted"));
				if (m.get("backgroundDeleted") != null) forgetScripts((String) m.get("backgroundDeleted"));
				return new Reply().json(unsavedNote(m));
			}
			case "new_part": {
				needStack();
				needModifiable();
				String script = a.get("script") instanceof String ? normalize((String) a.get("script")) : null;
				Object props = a.get("properties");
				if (props != null && !(props instanceof Map<?, ?>)) throw new ToolError("properties: an object of property names and values");
				boolean someProps = props instanceof Map<?, ?> pm && !pm.isEmpty();
				String kindAsked = str(a, "kind");
				if ("tileset2D".equalsIgnoreCase(kindAsked == null ? "" : kindAsked.trim()) && (someProps || script != null))
					throw new ToolError("A tileset2D takes no properties or script here: give its picture and tileSize");
				return new Reply().json(onScriptThread(() -> {
					String k = authoring.newPart(this, stack, a);
					if (k.startsWith("tileset2D:"))
						return unsavedNote(LspJson.obj("made", k, "kind", "tileset2D", "ref", "tileset2D id " + k.substring(10),
							"note", "new_part kind tileLayer2D with tileset: \"id " + k.substring(10) + "\" (or its name) lays its tiles out"));
					OObject part = byKey(stack, k);
					List<Object> errors = someProps ? authoring.setProperties(this, stack, part, props, str(a, "card")) : List.of();
					Map<String, Object> done = script == null || script.isEmpty() ? null : replaceScript(part, script);
					Map<String, Object> m = partInfo(part, str(a, "card"));
					if (!errors.isEmpty()) m.put("errors", errors);
					if (done != null) { m.put("scriptLines", lines(part)); m.put("problems", done.get("problems")); }
					return unsavedNote(m);
				}));
			}
			case "import_media": {
				needStack();
				needModifiable();
				File from = new File(need(a, "file")).getAbsoluteFile();
				if (!from.isFile()) throw new ToolError("No such file: " + from.getPath());
				if (from.length() > (256L << 20)) throw new ToolError("The file is over 256 MB");
				// (a 3D model is copied with the files it names beside it, into a folder of its own: HzMcpAuthoring.importModel)
				if (HzMcpAuthoring.mediaKind(need(a, "as")).equals("model3D"))
					return new Reply().json(onScriptThread(() -> unsavedNote(authoring.importMedia(this, stack, a, from, from.getName()))));
				File copy;
				try {
					// the server's own copy: save_stack puts it in, even when the file has changed or gone by then
					copy = new File(s.scratchFolder("media"), from.getName());
					java.nio.file.Files.copy(from.toPath(), copy.toPath());
				} catch (IOException e) { throw new ToolError("Could not read " + from.getPath() + ": " + e.getMessage()); }
				File c = copy;
				return new Reply().json(onScriptThread(() -> unsavedNote(authoring.importMedia(this, stack, a, c, from.getName()))));
			}
			case "import_package": {
				needStack();
				needModifiable();
				File pkg = packageOf(a);
				File copy = pkg;
				if (pkg.isFile()) {
					// the server's own copy of a package file: save_stack takes it in again, even when the file has changed or gone
					if (pkg.length() > (1L << 30)) throw new ToolError("The package is over 1 GB");
					try {
						copy = new File(s.scratchFolder("packages"), System.nanoTime() + "-" + pkg.getName());
						java.nio.file.Files.copy(pkg.toPath(), copy.toPath());
					} catch (IOException e) { throw new ToolError("Could not read " + pkg.getPath() + ": " + e.getMessage()); }
				}
				File c = copy;
				Map<String, Object> m = onScriptThread(() -> unsavedNote(authoring.importPackage(this, stack, a, c)));
				if (pkg.isDirectory()) m.put("folder", "save_stack reads the package folder again: keep " + pkg.getPath() + " as it is until then");
				return new Reply().json(m);
			}
			case "export_stack": {
				needStack();
				return new Reply().json(HzMcpExport.exportStack(this, writtenAsSaved(), original, a));
			}
			case "check_web": {
				needStack();
				return HzMcpWebCheck.run(this, writtenAsSaved(), original, a);
			}
			case "export_movie": {
				needStack();
				return new Reply().json(HzMcpExport.exportMovie(this, writtenAsSaved(), original, a));
			}
			case "copy_part": case "copy_card": case "move_card": case "set_layer": case "set_timeline": case "set_behavior": case "paint": {
				needStack();
				needModifiable();
				Map<String, Object> m = onScriptThread(() -> switch (name) {
					case "copy_part" -> HzMcpEdits.copyPart(authoring, this, stack, a);
					case "copy_card" -> HzMcpEdits.copyCard(authoring, this, stack, a);
					case "move_card" -> HzMcpEdits.moveCard(authoring, this, stack, a);
					case "set_layer" -> HzMcpEdits.setLayer(authoring, this, stack, a);
					case "set_timeline" -> HzMcpEdits.setTimeline(authoring, this, stack, a);
					case "set_behavior" -> HzMcpEdits.setBehavior(authoring, this, stack, a);
					default -> HzMcpEdits.paint(authoring, this, stack, a);
				});
				if (m.get("deleted") instanceof String k && k.startsWith("behavior:")) forgetScripts(k);
				return new Reply().json(unsavedNote(m));
			}
			case "get_translations": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpLanguages.get(this, stack, a))); }
			case "set_translations": {
				needStack();
				needModifiable();
				return new Reply().json(onScriptThread(() -> unsavedNote(HzMcpLanguages.set(authoring, this, stack, a))));
			}
			// (kept by the app on this computer, not in the stack: read as it last wrote them, changed only through it)
			case "get_stack_settings": { needStack(); return new Reply().json(HzMcpSettings.get(original)); }
			case "set_stack_settings": throw HzMcpSettings.notHere();
			case "list_extensions": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpExtensions.list(stack, a))); }
			case "add_extension": case "remove_extension": {
				needStack();
				needModifiable();
				return new Reply().json(onScriptThread(() -> unsavedNote(name.equals("add_extension")
					? HzMcpExtensions.add(authoring, stack, a) : HzMcpExtensions.remove(authoring, stack, a))));
			}
			case "install_extension": throw HzMcpExtensions.notHere();
			case "update_extensions": {
				needStack();
				if (bool(a, "registry", false)) {
					Map<String, Object> m = onScriptThread(() -> HzMcpExtensions.update(authoring, stack, a));
					m.putAll(HzMcpExtensions.newerInRegistries(StackExtensions.declared(stack), str(a, "id")));
					return new Reply().json(unsavedNote(m));
				}
				needModifiable();
				return new Reply().json(onScriptThread(() -> unsavedNote(HzMcpExtensions.update(authoring, stack, a))));
			}
			case "list_media": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpMedia.list(this, stack, a))); }
			case "export_media": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpMedia.export(this, stack, a))); }
			case "get_text": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpText.getText(this, stack, a))); }
			case "delete_media": case "rename_media": case "set_text_style": case "replace_text": {
				needStack();
				if (!(name.equals("replace_text") && bool(a, "dryRun", false))) needModifiable();
				Map<String, Object> m = onScriptThread(() -> switch (name) {
					case "delete_media" -> HzMcpMedia.delete(authoring, this, stack, a);
					case "rename_media" -> HzMcpMedia.rename(authoring, this, stack, a);
					case "set_text_style" -> HzMcpText.setTextStyle(authoring, this, stack, a);
					default -> HzMcpText.replaceText(authoring, this, stack, a);
				});
				return new Reply().json(unsavedNote(m));
			}
			case "sort_cards": case "mark_cards": {
				needStack();
				needModifiable();
				boolean sort = name.equals("sort_cards");
				String statement = onScriptThread(() -> sort ? HzMcpText.sortStatement(this, stack, a) : HzMcpText.markStatement(this, stack, a));
				List<Integer> order = onScriptThread(() -> new ArrayList<>(stack.cardIdList));
				Map<Integer, Boolean> marks = onScriptThread(() -> HzMcpText.marks(stack));
				// run as a script runs it (sort … by: the expression on each card, its handlers called), then what it changed recorded
				return run(a, () -> s.runScript(memData -> HzCli.scriptValue(statement, memData)), m -> {
					m.put("ran", statement);
					try { HzMcpText.recordRun(authoring, stack, sort, order, marks, m); }
					catch (ToolError e) { m.put("notRecorded", e.getMessage()); }
					unsavedNote(m);
				});
			}
			case "get_timeline": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpEdits.getTimeline(this, stack, a))); }
			case "get_menus": { needStack(); return new Reply().json(onScriptThread(() -> LspJson.obj("menus", HzMcpMenus.read()))); }
			case "delete_part": {
				needStack();
				needModifiable();
				Map<String, Object> m = onScriptThread(() -> authoring.deletePart(this, stack, a));
				forgetScripts((String) m.get("deleted"));
				return new Reply().json(unsavedNote(m));
			}
			case "set_properties": {
				needStack();
				String ref = need(a, "object");
				Object props = a.get("properties");
				// (a stack that cannot be modified takes only its own cantModify)
				if (!(props instanceof Map<?, ?> pm && pm.size() == 1 && "cantmodify".equalsIgnoreCase(String.valueOf(pm.keySet().iterator().next()))))
					needModifiable();
				return new Reply().json(onScriptThread(() -> {
					OObject o = objectOf(ref);
					List<Object> errors = authoring.setProperties(this, stack, o, props, str(a, "card"));
					Map<String, Object> m = objectHead(o);
					int done = ((Map<?, ?>) props).size() - errors.size();
					m.put("set", done);
					if (!errors.isEmpty()) m.put("errors", errors);
					return unsavedNote(m);
				}));
			}
			case "read_recording": {
				File here = stack != null && cur != null && cur.recording == null ? original : null;
				return HzMcpRecording.read(a, here);
			}
			case "resume_recording": {
				needStack();
				return new Reply().json(resume(a));
			}
			case "get_save_data": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpSaves.get(stack, a))); }
			case "set_save_data": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpSaves.set(stack, a))); }
			case "delete_save_data": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpSaves.delete(stack, a))); }
			case "check_access": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpAccess.check(this, stack, a))); }
			case "list_changes": {
				needStack();
				syncLog(null, 0);
				return new Reply().json(changes(bool(a, "diffs", true)));
			}
			case "undo_change": {
				needStack();
				syncLog(null, 0);
				Map<String, Object> m = undo(a);
				return new Reply().json(m);
			}
			case "reset_stack": {
				needStack();
				CliSession.Outcome o = reopen(bool(a, "run_startup", true));
				Map<String, Object> m = stackSummary();
				m.put("scriptsKept", new ArrayList<Object>(edited.keySet()));
				if (!editedShaders.isEmpty()) m.put("shadersKept", new ArrayList<Object>(editedShaders.keySet()));
				if (!authoring.ops.isEmpty()) { List<Object> kept = new ArrayList<>(); for (HzMcpAuthoring.Op op : authoring.ops) kept.add(op.what()); m.put("changesKept", kept); }
				if (!droppedAtReopen.isEmpty()) m.put("changesLeftOut", new ArrayList<Object>(droppedAtReopen));
				List<Object> others = new ArrayList<>();
				for (StackState w : allStates()) if (w != home && w.hasChanges()) others.add(w.original.getPath());
				if (!others.isEmpty()) m.put("otherStacksKeepChanges", others); // (done again when the scripts go to them)
				if (o != null && !o.ok()) m.put("startupError", errorJson(o));
				return new Reply().json(m);
			}
			case "get_stack": {
				needStack();
				int offset = Math.max(0, num(a, "card_offset", 0)), limit = Math.max(0, num(a, "card_limit", 200));
				boolean parts = bool(a, "include_parts", true);
				return new Reply().json(onScriptThread(() -> structure(offset, limit, parts)));
			}
			case "get_card": {
				needStack();
				String card = str(a, "card");
				int maxText = num(a, "max_text", 2000);
				return new Reply().json(onScriptThread(() -> {
					OCard cd = card == null || card.isBlank() ? stack.curCard : cardOf(card);
					return cardDetail(cd, maxText);
				}));
			}
			case "list_scripts": {
				needStack();
				String within = str(a, "within");
				return new Reply().json(onScriptThread(() -> scriptList(within == null || within.isBlank() ? null : objectOf(within))));
			}
			case "get_script": {
				needStack();
				String ref = need(a, "object");
				boolean numbers = bool(a, "line_numbers", false);
				Object[] o = onScriptThread(() -> { OObject obj = objectOf(ref); return new Object[] {obj, scriptText(obj)}; });
				OObject obj = (OObject) o[0];
				String text = (String) o[1];
				Map<String, Object> m = objectHead(obj);
				m.put("lines", text.isEmpty() ? 0 : text.split("\n", -1).length);
				if (edited.containsKey(key(obj))) m.put("unsaved", true);
				Reply r = new Reply().json(m);
				if (numbers) {
					StringBuilder b = new StringBuilder();
					String[] lines = text.split("\n", -1);
					for (int i = 0; i < lines.length; i++) b.append(String.format(Locale.ROOT, "%4d  ", i + 1)).append(lines[i]).append('\n');
					r.text(b.toString());
				} else r.text(text);
				return r;
			}
			case "get_script_history": {
				needStack();
				// the history as the app keeps it for the stack's file (read from disk now: the user's saves in the app too)
				ScriptHistory h = ScriptHistory.peek(original);
				String ref = str(a, "object");
				return onScriptThread(() -> {
					if (ref == null || ref.isBlank()) return a.get("save_id") != null ? HzMcpHistory.oneSave(h, a, stack) : HzMcpHistory.saves(h, a, stack);
					HzMcpHistory.Script sc = HzMcpHistory.script(this, h, ref);
					Map<String, Object> more = sc.key() != null && edited.containsKey(sc.key())
						? LspJson.obj("unsaved", true, "unsavedNote", "The working copy's script differs from the stack file's (set_script/edit_script): save_stack records it as a save")
						: null;
					return HzMcpHistory.versions(h, sc, a, more);
				});
			}
			case "restore_script": {
				needStack();
				ScriptHistory h = ScriptHistory.peek(original);
				return new Reply().json(onScriptThread(() -> {
					Map<String, Object> m = HzMcpHistory.restore(this, stack, h, a, obj -> {}, this::replaceScript);
					m.put("note", "Put back in the working copy: run_handler/evaluate use it now; save_stack writes it, recorded in the history as a save (so it can be taken back too).");
					return m;
				}));
			}
			case "rename_symbol": {
				needStack();
				return new Reply().json(onScriptThread(() -> HzMcpRename.rename(this, stack, a, obj -> {}, this::replaceScript)));
			}
			case "set_script": {
				needStack();
				String ref = need(a, "object");
				String script = a.get("script") instanceof String ? (String) a.get("script") : null;
				if (script == null) throw new ToolError("set_script needs \"script\" (the whole new script; empty to remove it)");
				return new Reply().json(onScriptThread(() -> replaceScript(objectOf(ref), normalize(script))));
			}
			case "edit_script": {
				needStack();
				String ref = need(a, "object");
				String oldText = a.get("old_text") instanceof String ? normalize((String) a.get("old_text")) : null;
				String newText = a.get("new_text") instanceof String ? normalize((String) a.get("new_text")) : null;
				if (oldText == null || oldText.isEmpty() || newText == null) throw new ToolError("edit_script needs \"old_text\" (not empty) and \"new_text\"");
				boolean all = bool(a, "replace_all", false);
				return new Reply().json(onScriptThread(() -> {
					OObject obj = objectOf(ref);
					String text = scriptText(obj);
					int count = 0;
					for (int at = text.indexOf(oldText); at >= 0; at = text.indexOf(oldText, at + oldText.length())) count++;
					if (count == 0) throw new ToolError("old_text is not in the script of " + label(obj) + " (get_script shows it as it is now)");
					if (count > 1 && !all) throw new ToolError("old_text is " + count + " times in the script of " + label(obj) + ": give more lines around it, or replace_all: true");
					String changed = all ? text.replace(oldText, newText) : text.substring(0, text.indexOf(oldText)) + newText + text.substring(text.indexOf(oldText) + oldText.length());
					Map<String, Object> m = replaceScript(obj, changed);
					m.put("replaced", count);
					return m;
				}));
			}
			case "search_scripts": {
				needStack();
				String text = needText(a, "text");
				boolean regex = bool(a, "regex", false), cs = bool(a, "case_sensitive", false);
				int max = num(a, "max_results", 200);
				java.util.regex.Pattern p = searchPattern(text, regex, cs);
				return new Reply().json(onScriptThread(() -> search(p, max)));
			}
			case "check_scripts": {
				needStack();
				String ref = str(a, "object");
				return new Reply().json(onScriptThread(() -> check(ref)));
			}
			case "run_handler": {
				needStack();
				return run(a, handlerWork(a));
			}
			case "evaluate": {
				needStack();
				return run(a, evaluateWork(a));
			}
			case "run_script": {
				needStack();
				String script = need(a, "script");
				return run(a, memData -> HzCli.scriptValue(script, memData));
			}
			case "go_card": {
				needStack();
				String card = need(a, "card");
				String go = onScriptThread(() -> goStatement(card));
				return run(a, memData -> HzCli.scriptValue(go, memData));
			}
			case "click": {
				needStack();
				String at;
				if (a.get("x") instanceof Number && a.get("y") instanceof Number) at = num(a, "x", 0) + "," + num(a, "y", 0);
				else {
					String ref = str(a, "object");
					if (ref == null) throw new ToolError("click needs x and y, or an object");
					int[] centre = point(ref, "object");
					at = centre[0] + "," + centre[1];
				}
				String mods = "";
				List<String> ks = new ArrayList<>();
				for (Object k : LspJson.list(a, "with")) if (k instanceof String && ((String) k).matches("(?i)shift|option|command|control")) ks.add(((String) k).toLowerCase(Locale.ROOT) + "Key");
				if (!ks.isEmpty()) mods = " with " + String.join(",", ks);
				String click = "click at " + at + mods;
				int[] xy = parsePoint(at);
				return pointer == null ? run(a, memData -> HzCli.scriptValue(click, memData))
					: run(a, () -> s.runInTurn(List.of(pointerTo(xy), memData -> HzCli.scriptValue(click, memData))), this::pointerReport);
			}
			case "play": { needStack(); return play(a, null); }
			case "make_recording": { needStack(); return makeRecording(a); }
			case "hover": { needStack(); return hover(a); }
			case "get_user_focus": case "get_app_errors":
				throw new ToolError(name + " reads what the user does in HyperZebra: attach_app first (this server's working copy has no user)");
			case "wait_for_user": return waitForUser(a);
			case "touch": { needStack(); return touch(a); }
			case "debug_run": case "profile": { needStack(); return watched(name, a); }
			case "debug_start": {
				needStack();
				CliSession.ScriptWork work = HzMcpDebug.work(this, a);
				HzMcpPause p = new HzMcpPause(s, bool(a, "stop_on_error", true));
				HzMcpDebug.Recorder r = onScriptThread(() -> HzMcpDebug.Recorder.of(this, a, p));
				CliSession.ScriptWork watched = r.around(work);
				debugging = p;
				p.start(() -> {
					try { return run(a, () -> r.settle(s.runScript(watched)), r::report); }
					finally { r.disarm(); }
				});
				return debugReply(p, p.next(0, () -> cancelledNow));
			}
			case "debug_step": case "debug_evaluate": case "debug_stop":
				throw new ToolError("No debug run is waiting: debug_start starts one (it waits at its breakpoints, or at its first statement)");
			case "drag": {
				needStack();
				int[] from = point(a.get("from"), "from"), to = point(a.get("to"), "to");
				String drag = "drag from " + from[0] + "," + from[1] + " to " + to[0] + "," + to[1] + modifierWords(a);
				if (pointer == null) return run(a, memData -> HzCli.scriptValue(drag, memData));
				// (the pointer goes to where the drag starts, and is where it ended afterwards: its messages at the next look)
				return run(a, () -> s.runInTurn(List.of(pointerTo(from), memData -> {
					String v = HzCli.scriptValue(drag, memData);
					pointer.x = to[0];
					pointer.y = to[1];
					return v;
				})), this::pointerReport);
			}
			case "double_click": {
				needStack();
				int[] at = a.get("x") instanceof Number && a.get("y") instanceof Number ? new int[] {num(a, "x", 0), num(a, "y", 0)} : point(a.get("object"), "object");
				int[] mods = modifierCodes(a);
				CliSession.ScriptWork twice = memData -> {
					String[] held = HeadlessPointer.hold(mods);
					try { HeadlessPointer.doubleClick(at[0], at[1]); }
					finally { HeadlessPointer.release(held); }
					return "";
				};
				return pointer == null ? run(a, twice) : run(a, () -> s.runInTurn(List.of(pointerTo(at), twice)), this::pointerReport);
			}
			case "type_text": case "press_keys": {
				needStack();
				List<String> keys = new ArrayList<>();
				if (name.equals("type_text")) {
					String text = needText(a, "text").replace("\r\n", "\n").replace('\r', '\n');
					for (int i = 0; i < text.length(); i = text.offsetByCodePoints(i, 1)) keys.add(text.substring(i, text.offsetByCodePoints(i, 1)));
				} else {
					for (Object k : LspJson.list(a, "keys")) {
						String key = String.valueOf(k);
						if (!HeadlessKeys.known(key)) throw new ToolError("keys: " + key + " is not a key: one character, or " + HeadlessKeys.NAMES + ", space");
						keys.add(key);
					}
					if (keys.isEmpty()) throw new ToolError("keys: at least one key");
				}
				List<String> with = new ArrayList<>();
				for (Object k : LspJson.list(a, "with")) with.add(String.valueOf(k).toLowerCase(Locale.ROOT));
				boolean cmd = with.contains("command") || with.contains("cmd"), ctl = with.contains("control"), opt = with.contains("option"), sh = with.contains("shift");
				String fieldRef = str(a, "field");
				OField[] typedInto = {null};
				List<CliSession.ScriptWork> works = new ArrayList<>();
				if (fieldRef != null && !fieldRef.isBlank()) works.add(memData -> {
					OObject o;
					try { o = objectOf(fieldRef); } catch (ToolError e) { throw new xTalkException(e.getMessage()); }
					if (!(o instanceof OField f)) throw new xTalkException(fieldRef + " is not a field");
					if (f.enabled) throw new xTalkException(fieldRef + " is locked (lockText true): what is typed does not go into it");
					openForTyping(f);
					typedInto[0] = f;
					return "";
				});
				for (String k : keys) works.add(memData -> { HeadlessKeys.press(k, cmd, ctl, opt, sh); return ""; });
				Reply r = run(a, () -> s.runInTurn(works), m -> {
					m.put("keys", keys.size());
					OField f = TTalk.openField != null ? TTalk.openField : typedInto[0];
					if (f != null) {
						m.put("field", key(f));
						m.put("fieldText", f.getText() == null ? "" : f.getText().replace("\r\n", "\n").replace('\r', '\n'));
						m.put("fieldOpen", TTalk.openField == f);
					}
				});
				return r;
			}
			case "run_tests": {
				needStack();
				File asSaved = writtenAsSaved();
				Map<String, Object> m = HzMcpTests.run(this, original, asSaved, s.scratchFolder("tests"), a, lang,
					a.get("timeout") instanceof Number n ? Math.round(n.doubleValue() * 1000) : s.timeoutMillis);
				if (cancelledNow) m.put("cancelled", true);
				Reply r = new Reply().json(m);
				r.error = !Boolean.TRUE.equals(m.get("ok")) && m.get("failures") == null;
				return r;
			}
			case "godot_check": {
				needStack();
				return new Reply().json(HzMcpGodot.check(writtenAsSaved(), original));
			}
			case "godot_export": {
				needStack();
				File folder = besideStack(need(a, "folder"));
				return new Reply().json(HzMcpGodot.export(writtenAsSaved(), original, folder, bool(a, "force", false)));
			}
			case "godot_import": {
				needStack();
				refuseUnsaved(a, "godot_import");
				needModifiable();
				String take = str(a, "take");
				if (take != null && !take.equals("godot") && !take.equals("stack")) throw new ToolError("take is \"godot\" or \"stack\"");
				File folder = besideStack(need(a, "folder"));
				File kept = backUp();
				Map<String, Object> m = HzMcpGodot.back(folder, original, take);
				// (the stack's file changed: the working copy opened from it again)
				CliSession.Outcome o = openStack(original, bool(a, "run_startup", true));
				backedUp = true;
				if (kept != null) m.put("backup", kept.getPath());
				m.put("stack", stackSummary());
				if (o != null && !o.ok()) m.put("startupError", errorJson(o));
				return new Reply().json(m);
			}
			case "convert_hypercard": {
				File from = new File(need(a, "path"));
				String to = str(a, "to");
				StackTextEncoding fallback = lang.startsWith("ja") ? StackTextEncoding.JAPANESE : StackTextEncoding.ROMAN;
				StackConverter.Result c = StackConverter.convert(from, to == null || to.isBlank() ? null : new File(to), str(a, "encoding"), str(a, "password"), fallback);
				Map<String, Object> m = LspJson.obj("converted", true, "path", c.out().getPath(), "name", c.name(), "encoding", c.encoding(),
					"cards", c.cards(), "backgrounds", c.backgrounds(), "resources", c.resources());
				if (bool(a, "open", true) && attached) {
					// (attached: the app opens it, after the user says so)
					Reply opened = liveTool("open_stack", LspJson.obj("path", c.out().getAbsolutePath(), "run_startup", bool(a, "run_startup", true)));
					Object o = opened.content.isEmpty() ? null : LspJson.str(opened.content.get(0), "text");
					m.put("opened", opened.error ? null : o == null ? null : LspJson.parse((String) o));
					if (opened.error) m.put("notOpened", o);
				} else if (bool(a, "open", true)) {
					if (stack != null) refuseUnsaved(a, "convert_hypercard");
					CliSession.Outcome o = openStack(c.out(), bool(a, "run_startup", true));
					m.put("opened", stackSummary());
					if (o != null && !o.ok()) m.put("startupError", errorJson(o));
				}
				return new Reply().json(m);
			}
			case "search_reference": {
				String q = need(a, "query");
				int limit = Math.max(1, Math.min(30, num(a, "limit", 8)));
				return new Reply().text(HzMcpResources.search(q, str(a, "category"), limit));
			}
			case "list_presets3d": return new Reply().json(HzMcp3D.listPresets(a));
			case "describe_preset3d": return new Reply().json(HzMcp3D.describe(a));
			// (kept as changes that save_stack does again on the stack's file: HzMcpAuthoring.Tool3D)
			case "make_model3d": case "make_emitter3d": case "build_scene3d": {
				needStack();
				needModifiable();
				Object out = onScriptThread(() -> authoring.run3D(stack, name, a));
				if (out instanceof Map<?, ?> m) { @SuppressWarnings("unchecked") Map<String, Object> mm = (Map<String, Object>) m; out = unsavedNote(new LinkedHashMap<>(mm)); }
				return new Reply().json(out);
			}
			case "get_scene3d": { needStack(); return new Reply().json(onScriptThread(() -> HzMcp3D.scene(stack, a))); }
			case "set_node3d": {
				needStack();
				// its script is code as any other (problems, kept and saved with the scripts); the rest is content
				Map<String, Object> args = a;
				String script = null;
				if (a.get("props") instanceof Map<?, ?> pm) {
					Map<String, Object> rest = new LinkedHashMap<>();
					for (Map.Entry<?, ?> e : pm.entrySet()) {
						if ("script".equalsIgnoreCase(String.valueOf(e.getKey()))) script = normalize(String.valueOf(e.getValue()));
						else rest.put(String.valueOf(e.getKey()), e.getValue());
					}
					if (script != null) { args = new LinkedHashMap<>(a); args.put("props", rest); }
				}
				Map<String, Object> fa = args;
				String sc = script;
				if (fa.get("props") instanceof Map<?, ?> pm && !pm.isEmpty()) needModifiable();
				return new Reply().json(onScriptThread(() -> {
					@SuppressWarnings("unchecked") Map<String, Object> m = new LinkedHashMap<>((Map<String, Object>) authoring.run3D(stack, "set_node3d", fa));
					if (sc != null) {
						ONode3D n = HzMcp3D.find(stack, need(fa, "node"));
						Map<String, Object> done = replaceScript(n, sc);
						m.put("scriptLines", lines(n));
						m.put("problems", done.get("problems"));
						m.put("scriptSaved", false);
					}
					return unsavedNote(m);
				}));
			}
			case "list_shaders3d": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpShaders.list(stack))); }
			case "describe_shader3d": { needStack(); String n = need(a, "name"); return new Reply().json(onScriptThread(() -> HzMcpShaders.describe(stack, n))); }
			case "set_shader3d": {
				needStack();
				String n = str(a, "name"), text = a.get("text") instanceof String ? normalize((String) a.get("text")) : null;
				boolean delete = bool(a, "delete", false);
				String[] was = {null};
				Map<String, Object> m = onScriptThread(() -> {
					StackShaders3D.Entry old = n == null ? null : StackShaders3D.of(stack).get(n.trim());
					was[0] = old == null ? null : old.text;
					return HzMcpShaders.set(stack, n, text, delete);
				});
				String done = delete ? n.trim() : Boolean.TRUE.equals(m.get("applied")) ? (String) m.get("name") : null;
				if (done != null) {
					boolean had = editedShaders.containsKey(done);
					String hadValue = editedShaders.get(done);
					if (delete) editedShaders.put(done, null);
					else editedShaders.put(done, onScriptThread(() -> StackShaders3D.of(stack).get(done).text));
					log.add(new Change(doing, "shader", done, (delete ? "the shader " : "the text of the shader ") + done + (delete ? " deleted" : ""),
						was[0], had, hadValue, null));
				}
				if (!editedShaders.isEmpty()) m.put("unsaved", true);
				return new Reply().json(m);
			}
			case "screenshot": {
				needStack();
				String card = str(a, "card");
				Reply r = new Reply();
				if (card != null && !card.isBlank()) {
					Map<String, Object> m = new LinkedHashMap<>(a);
					m.put("card", card);
					Reply go = tool("go_card", m);
					if (go.error) return go;
				}
				int scale = Math.max(1, Math.min(4, num(a, "scale", 1)));
				String view = str(a, "view");
				// (in another language: the stack's own translations, Languages/<tag>.po, as a user with HyperZebra in it sees them)
				String language = str(a, "language");
				String shownIn = language == null || language.isBlank() ? null : HzMcpLanguages.tag(language);
				byte[] png;
				s.ui.shownLanguage = shownIn;
				try {
					png = view != null && !view.isBlank() && !view.equals("camera") ? onScriptThread(() -> HzMcp3D.view(stack, a, scale)) : screenshot(scale);
				} finally { s.ui.shownLanguage = null; }
				Map<String, Object> info = onScriptThread(() -> {
					Map<String, Object> m = cardHead(stack.curCard);
					m.put("size", List.of(stack.width, stack.height));
					if (scale > 1) m.put("scale", scale);
					if (shownIn != null) {
						m.put("language", shownIn);
						boolean has = false;
						for (String t : International.fallbackChain(shownIn)) has |= HzMcpLanguages.catalogs(stack).containsKey(t);
						if (!has)
							m.put("languageNote", "The stack has no translations into " + shownIn + ": it is shown as it is (get_translations lists its catalogs)");
					}
					return m;
				});
				return r.json(info).image(png);
			}
			case "save_stack": {
				needStack();
				if (cur.recording != null)
					throw new ToolError("The scripts are in a recording resumed (" + cur.recording.getName() + "), a copy in the server's work folder: "
						+ "it is not saved. Make the fix in " + home.original.getName() + " (run_script go stack \"" + home.original.getName().replaceFirst("(?i)\\.hzb$", "")
						+ "\", or reset_stack) and save_stack there.");
				String mode = str(a, "mode");
				if (mode == null || mode.isBlank()) mode = "changes";
				if (!mode.equals("changes") && !mode.equals("scripts") && !mode.equals("all")) throw new ToolError("mode is \"changes\", \"scripts\" or \"all\"");
				return new Reply().json(mode.equals("all") ? saveAll() : saveScripts(mode.equals("changes")));
			}
			default:
				throw new ToolError("Unknown tool: " + name);
		}
	}

	// ------------------------------------------------------------------------------------------------ the stack

	private CliSession.Outcome openStack(File f, boolean startUp) throws IOException {
		File given = f.getAbsoluteFile();
		if (given.getName().equals("_stack.xml") && given.getParentFile() != null) given = given.getParentFile();
		if (!given.exists()) throw new IOException("No such stack: " + f.getPath());
		if (given.isDirectory() ? !new File(given, "_stack.xml").isFile() && !StackBundle.isTextForm(given) : !given.getName().toLowerCase(Locale.ROOT).endsWith(".hzb"))
			throw new IOException("Not a HyperZebra stack (an .hzb file or folder): " + f.getPath() + " (a HyperCard stack is converted by opening it in HyperZebra first)");
		// (a new start: the stacks reached before, and their changes, are forgotten: refuseUnsaved asked first)
		states.clear();
		cur = null;
		home = new StackState();
		switchTo(home);
		original = given.getCanonicalFile();
		states.put(original.getPath(), home);
		backedUp = false;
		try {
			return reopen(startUp);
		} catch (IOException e) {
			if (!XMLRead.lockedOut) throw e;
			throw new IOException(s.ui.stackPassword == null
				? "The stack is protected with a password and Private Access: ask the user for its password and give it to open_stack as password"
				: "The password is not right for this stack (Private Access)");
		}
	}

	/** A fresh copy of the stack opened here; the unsaved script changes put into it again (the other stacks' when the scripts
	 *  go to them again) */
	private CliSession.Outcome reopen(boolean startUp) throws IOException {
		switchTo(home);
		pointer = null; // (the card is shown again: no pointer on it until a hover)
		copy = s.copyOf(original, true);
		CliSession.clearGlobals();
		stack = null;
		stack = s.open(copy, false);
		droppedAtReopen = List.of();
		onScriptThreadQuietly(() -> {
			// the cards, parts and properties the tools changed, done again (before the scripts: a new part's script goes in)
			droppedAtReopen = putChanges(stack);
			authoring.know(stack); // (what the file holds, with the changes: before any run)
			return null;
		});
		home.hasThem = stack;
		startUpRan = startUp;
		if (!startUp) return null;
		synchronized (TTalk.messageList) { TTalk.messageList.clear(); }
		return s.runScript(memData -> {
			for (String msg : new String[] {"startUp", "openStack", "openBackground", "openCard"}) TTalk.CallMessage(msg, stack.curCard);
			return "";
		});
	}

	/** Refuses to leave the stacks with changes not saved (the one opened here, and the others the scripts went to), unless
	 *  discard_unsaved */
	private void refuseUnsaved(Map<String, Object> a, String tool) throws ToolError {
		if (bool(a, "discard_unsaved", false)) return;
		List<String> stacks = new ArrayList<>();
		for (StackState w : allStates()) {
			if (!w.hasChanges()) continue;
			List<String> what = new ArrayList<>();
			if (!w.edited.isEmpty()) what.add(w.edited.size() + " changed script(s)");
			if (!w.editedShaders.isEmpty()) what.add(w.editedShaders.size() + " changed shader(s)");
			if (!w.authoring.ops.isEmpty()) what.add(w.authoring.ops.size() + " change(s) of cards, parts or properties");
			stacks.add((w == home ? "The open stack" : "The stack " + w.original.getName() + " (the scripts went to it)") + " has "
				+ String.join(" and ", what));
		}
		if (stacks.isEmpty()) return;
		throw new ToolError(String.join("; ", stacks) + " not saved: call save_stack first (where the scripts are in that stack; list_changes "
			+ "lists them), or " + tool + " again with discard_unsaved: true");
	}

	/** Refuses the authoring tools on a stack that cannot be modified (cantModify: the user's protection) */
	private void needModifiable() throws ToolError {
		if (stack.cantModify) throw new ToolError("The stack's cantModify is true (it is protected from changes). If the user wants it "
			+ "changed, set_properties {\"cantModify\": false} on the stack first.");
	}

	// ------------------------------------------------------------------------------------------------ file tools

	/**
	 * unpack_stack, pack_stack, get_stack_text, check_stack, migrate_stacks, make_extension: done here, attached or not (the
	 * stack read when none is given is a copy of the app's while attached); nothing written over the stack open here or in front
	 * of the app, nor over one another HyperZebra has unsaved changes of
	 */
	private Reply fileTool(String name, Map<String, Object> a) throws ToolError, IOException {
		File[] front = {null};
		boolean[] frontAsked = {false};
		HzMcpFiles.Here here = new HzMcpFiles.Here() {
			public HzMcpFiles.Source source() throws ToolError {
				if (attached) {
					Reply got = liveTool("copy_stack", new LinkedHashMap<>());
					if (got.error) throw new ToolError(LspJson.str(got.content.get(0), "text"));
					Map<String, Object> info = asMap(LspJson.parse(LspJson.str(got.content.get(0), "text")));
					File copy = new File(LspJson.str(info, "copy"));
					return new HzMcpFiles.Source(copy, "A copy of " + LspJson.str(info, "stack") + " as HyperZebra has it now (saved first by the app's rules)",
						() -> { try { CliSession.deleteTree(copy.getParentFile().toPath()); } catch (IOException ignored) { } });
				}
				needStack();
				String note = edited.isEmpty() && editedShaders.isEmpty() && authoring.ops.isEmpty() ? null
					: "The stack's file as it was last saved: the changes not saved yet are not in it (save_stack first to have them)";
				return new HzMcpFiles.Source(original, note, () -> {});
			}
			public void guard(File target) throws ToolError {
				File t = canonical(target);
				if (StackBundle.inWorkBase(t))
					throw new ToolError(target.getPath() + " is in HyperZebra's working folders (Open Stacks): the app's own copies of the stacks it "
						+ "has open, never written to from here");
				if (!attached && stack != null && original != null && same(t, canonical(original)))
					throw new ToolError(target.getPath() + " is the stack open on this server: not written over (open_stack another stack first)");
				if (attached) {
					if (!frontAsked[0]) {
						frontAsked[0] = true;
						try {
							Reply got = liveTool("front_stack", new LinkedHashMap<>());
							Object st = got.error ? null : asMap(LspJson.parse(LspJson.str(got.content.get(0), "text"))).get("stack");
							if (st instanceof Map<?, ?> m && m.get("path") != null) front[0] = canonical(new File(String.valueOf(m.get("path"))));
						} catch (ToolError e) {
							Object st = live == null ? null : live.hello.get("stack"); // (an app without front_stack: the one in front when attached)
							if (st instanceof Map<?, ?> m && m.get("path") != null) front[0] = canonical(new File(String.valueOf(m.get("path"))));
						}
					}
					if (front[0] != null && same(t, front[0]))
						throw new ToolError(target.getPath() + " is the stack in front of HyperZebra: not written over (the app saves its own changes there)");
				}
				if (StackBundle.heldElsewhere(target))
					throw new ToolError("HyperZebra has " + target.getName() + " open: ask the user to close it there first (while it is open, its saves "
						+ "write its own copy over the file)");
			}
			public HzMcp server() { return HzMcp.this; }
		};
		return switch (name) {
			case "unpack_stack" -> new Reply().json(HzMcpFiles.unpack(here, a));
			case "pack_stack" -> new Reply().json(HzMcpFiles.pack(here, a));
			case "get_stack_text" -> HzMcpFiles.text(here, a);
			case "check_stack" -> {
				Map<String, Object> m = HzMcpFiles.check(here, a);
				Reply r = new Reply().json(m);
				r.error = !Boolean.TRUE.equals(m.get("ok")) && m.get("problems") == null;
				yield r;
			}
			case "migrate_stacks" -> new Reply().json(HzMcpFiles.migrate(here, a));
			default -> { // make_extension
				boolean use = bool(a, "use", false);
				if (use) { needStack(); needModifiable(); }
				Map<String, Object> m = use ? onScriptThread(() -> unsavedNote(HzMcpExtensions.make(authoring, stack, a))) : HzMcpExtensions.make(authoring, null, a);
				yield new Reply().json(m);
			}
		};
	}

	private static File canonical(File f) {
		try { return f.getCanonicalFile(); } catch (IOException e) { return f.getAbsoluteFile(); }
	}

	private static boolean same(File a, File b) {
		if (a.equals(b)) return true;
		// (a .hzb file and the stack.xml inside its text-form folder, or the folder itself)
		File pa = a.getName().equals("stack.xml") ? a.getParentFile() : a, pb = b.getName().equals("stack.xml") ? b.getParentFile() : b;
		return pa != null && pa.equals(pb);
	}

	/** The reply of an authoring tool, with how many changes wait for save_stack */
	private Map<String, Object> unsavedNote(Map<String, Object> m) {
		m.put("unsavedChanges", authoring.ops.size());
		return m;
	}

	/** The changed scripts of an object that is gone, and of its parts, are not kept any more */
	private void forgetScripts(String key) {
		if (key == null) return;
		edited.keySet().removeIf(k -> k.equals(key) || k.startsWith(key + ":"));
		before.keySet().removeIf(k -> k.equals(key) || k.startsWith(key + ":"));
	}

	/** new_stack: an empty stack (one background, one card), written as a new .hzb file; never over a file */
	private File newStack(String path, int width, int height) throws ToolError, IOException {
		File f = new File(path).getAbsoluteFile();
		if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".hzb")) f = new File(f.getPath() + ".hzb");
		if (f.exists()) throw new ToolError("There is already a file at " + f.getPath() + ": new_stack never writes over one (open_stack opens a stack)");
		File dir = f.getParentFile();
		if (dir == null || !dir.isDirectory()) throw new ToolError("The folder " + (dir == null ? path : dir.getPath()) + " does not exist");
		if (width < 32 || height < 32 || width > 8192 || height > 8192) throw new ToolError("width and height are 32 to 8192 points");
		File folder = s.scratchFolder(f.getName());
		OStack keep = HZ.stack();
		try {
			int[] ids = NewStack.randomIds();
			boolean ja = International.uses("ja");
			OStack st = NewStack.make(null, new File(folder, "_stack.xml"), width, height, ids[0], ids[1], ja ? 16384 : 0, ja ? "Osaka" : "Chicago");
			HZ.setStack(st);
			for (int i = 0; i < st.Pattern.length; i++) st.Pattern[i] = ""; // (HyperCard's own patterns)
			XMLwrite w = XMLwrite.withoutAutosave(st);
			if (!w.saveStackNow()) throw new ToolError("The new stack could not be written: " + (w.lastError == null ? "?" : w.lastError));
		} finally {
			HZ.setStack(keep);
		}
		StackBundle.packFolder(folder, f);
		return f;
	}

	/** The stack as save_stack (mode "changes") would write it, in a copy in the work folder (the stack's file untouched):
	 *  the folder run_tests gives hz test */
	private File writtenAsSaved() throws ToolError, IOException {
		File c = s.copyOf(original, true);
		// (a packed copy is unpacked beside it, in the work folder: HeadlessStacks.unpack; a text-form folder through its working folder)
		File from = c.isDirectory() && StackBundle.isTextForm(c) ? StackBundle.open(c) : c;
		String[] failure = {null};
		File[] folder = {null};
		OStack keep = HZ.stack();
		try {
			onScriptThread(() -> {
				OStack t = new OStack(null);
				t.rsrc = new Rsrc(t);
				HZ.setStack(t);
				boolean opened = HeadlessStacks.openAsFiled(t, from.getPath());
				synchronized (TTalk.messageList) { TTalk.messageList.clear(); }
				if (!opened || t.path == null) throw new ToolError("Could not open a copy of " + original);
				folder[0] = new File(t.path).getAbsoluteFile().getParentFile();
				authoring.replay(t, false);
				for (Map.Entry<String, String> e : edited.entrySet()) {
					OObject o = byKey(t, e.getKey());
					if (o == null) continue;
					if (o instanceof OPanel) ((OPanel) o).setScript(e.getValue()); else o.setScript(e.getValue());
				}
				putShaders(t);
				t.changed = true;
				XMLwrite w = XMLwrite.withoutAutosave(t);
				if (t.tooNew != null) failure[0] = t.tooNew;
				else if (!w.saveStackNow()) failure[0] = w.lastError == null ? "the stack could not be written" : w.lastError;
				return null;
			});
		} finally {
			HZ.setStack(keep);
		}
		if (failure[0] != null) throw new ToolError("The stack could not be written as save_stack would write it: " + failure[0]);
		return folder[0];
	}

	/** import_package's package: a .unitypackage, a ZIP or a folder that is there */
	static File packageOf(Map<String, Object> a) throws ToolError {
		File f = new File(need(a, "package")).getAbsoluteFile();
		if (!f.exists()) throw new ToolError("No such file or folder: " + f.getPath());
		String n = f.getName().toLowerCase(Locale.ROOT);
		if (f.isFile() && !n.endsWith(".zip") && !n.endsWith(".unitypackage"))
			throw new ToolError("A package is a .unitypackage, a .zip or a folder (a Godot or Unity project, an asset pack); one file: import_media");
		return f;
	}

	/** A point of the card given as [x, y], or a part (a key or a reference) whose centre it is */
	int[] point(Object at, String what) throws ToolError { return point(at, what, false); }
	private int[] point(Object at, String what, boolean anyCard) throws ToolError {
		if (at instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number x && l.get(1) instanceof Number y)
			return new int[] {(int) Math.round(x.doubleValue()), (int) Math.round(y.doubleValue())};
		if (at instanceof String ref && !ref.isBlank()) {
			return onScriptThread(() -> {
				OObject o = objectOf(ref);
				return anyCard ? new int[] {o.getLeft() + o.getWidth() / 2, o.getTop() + o.getHeight() / 2} : centreOf(o);
			});
		}
		throw new ToolError(what + ": a point [x, y] of the card, or a part (a key or a reference)");
	}
	/** The centre of a part of the card shown; refused when it is on another card or background: a click there would go to
	 *  whatever the card shown has at that place (the live link's too) */
	int[] centreOf(OObject o) throws ToolError {
		OCard shown = stack.curCard;
		OCardBase on = o instanceof OCardBase cb ? cb : ownerOf(o);
		if (shown != null && on != null && on != shown && on != shown.getBg())
			throw new ToolError(label(o) + " is not on the card shown (card:" + shown.id + "): go_card to " + (on instanceof OBackground
				? "a card of its background" : "card:" + on.id) + " first");
		return new int[] {o.getLeft() + o.getWidth() / 2, o.getTop() + o.getHeight() / 2};
	}
	/** " with shiftKey,optionKey" for the with list (empty: none) */
	static String modifierWords(Map<String, Object> a) {
		List<String> ks = new ArrayList<>();
		for (Object k : LspJson.list(a, "with")) if (k instanceof String && ((String) k).matches("(?i)shift|option|command|control")) ks.add(((String) k).toLowerCase(Locale.ROOT) + "Key");
		return ks.isEmpty() ? "" : " with " + String.join(",", ks);
	}
	/** The with list as TTalk's modifier key numbers (11 shift, 12 option, 13 control, 14 command) */
	static int[] modifierCodes(Map<String, Object> a) {
		List<Integer> out = new ArrayList<>();
		for (Object k : LspJson.list(a, "with")) {
			switch (String.valueOf(k).toLowerCase(Locale.ROOT)) {
				case "shift": out.add(11); break;
				case "option": out.add(12); break;
				case "control": out.add(13); break;
				case "command": out.add(14); break;
				default:
			}
		}
		return out.stream().mapToInt(Integer::intValue).toArray();
	}
	/** A path the assistant gave: relative ones are in the stack's folder */
	private File besideStack(String path) { return besideStack(path, original); }
	/** A path the assistant gave: relative ones are in the folder of stackFile (the live link's too) */
	static File besideStack(String path, File stackFile) {
		File f = new File(path);
		if (!f.isAbsolute() && stackFile != null && stackFile.getAbsoluteFile().getParentFile() != null) f = new File(stackFile.getAbsoluteFile().getParentFile(), path);
		return f.getAbsoluteFile();
	}

	/** type_text's field opened for typing (script thread), the insertion point at the end of its text, as a click into it
	 *  leaves it (the live link's too: the app's own field takes the insertion point) */
	static void openForTyping(OField f) throws xTalkException {
		HZ.clickField = f;
		UiHost.get().fieldInsertionPointAt(f, f.left + f.width - 1, f.top + f.height - 1);
		TTalk.openFieldNow(f, true);
	}

	// ------------------------------------------------------------------------------------------------ for resources

	boolean stackOpen() { return stack != null || attached; }
	/** A read-only tool's reply as text (a resource) */
	String resourceText(String tool, Map<String, Object> args) throws ToolError {
		Reply r;
		try { r = tool(tool, args); } catch (IOException e) { throw new ToolError(e.getMessage()); }
		StringBuilder b = new StringBuilder();
		for (Object c : r.content) if ("text".equals(LspJson.str(c, "type"))) b.append(b.length() > 0 ? "\n" : "").append(LspJson.str(c, "text"));
		if (r.error) throw new ToolError(b.toString());
		return b.toString();
	}
	/** An object's script as the working copy has it (attached: as the app's stack has it) */
	String scriptText(String ref) throws ToolError {
		if (attached) {
			Reply r = liveTool("get_script", LspJson.obj("object", ref));
			List<String> texts = new ArrayList<>();
			for (Object c : r.content) if ("text".equals(LspJson.str(c, "type"))) texts.add(LspJson.str(c, "text"));
			if (r.error) throw new ToolError(String.join("\n", texts));
			return texts.size() > 1 ? texts.get(texts.size() - 1) : "";
		}
		needStack();
		return onScriptThread(() -> scriptText(objectOf(ref)));
	}

	/**
	 * A run went to another stack (go stack, open stack …, HyperCard's way: the stack left is closed, what it changed kept for
	 * the session): the server's stack is the one the scripts are in now, with its own state (StackState). Back in the stack
	 * opened here, that one again (read from its copy with what it changed); in another one (its own copy, never the user's
	 * file), the tools work on that one: its changes are its own, save_stack writes its file.
	 */
	private void follow() {
		OStack now = HZ.stack();
		if (now == null || now == stack || now.curCard == null || now.cdCacheList == null || now.path == null) return;
		if (stack != null && stack.curCard != null && stack.cdCacheList != null) return; // (the server's own is still open: a stack of a tool's for a while)
		if (home == null) { stack = now; return; } // (a reader of the app's stack: LiveRun)
		String id = TTalk.stackIdentityPath(now.path);
		if (id == null) id = new File(now.path).getAbsolutePath();
		store();
		StackState w = states.get(id);
		boolean fresh = w == null;
		if (fresh) {
			w = new StackState();
			w.original = new File(id);
			w.copy = new File(now.path).getAbsoluteFile().getParentFile();
			states.put(id, w);
		}
		switchTo(w);
		stack = now;
		HeadlessStacks.Origin origin = HeadlessStacks.originOf(now);
		if (origin != null) w.kept = origin.name;
		// read again as its copy has it (not as the session kept it when the scripts left it): the tools' changes done again
		// (done when it opened, before the scripts used it: stackOpened; here when it was opened another way)
		boolean again = origin == null || !origin.restored;
		boolean redo = again && w.hasChanges() && w.hasThem != now;
		if (fresh || redo) onScriptThreadQuietly(() -> {
			if (redo) { droppedAtReopen = putChanges(stack); forgetMissingScripts(); }
			authoring.know(stack);
			return null;
		});
		w.hasThem = now;
	}

	/**
	 * A stack the scripts opened (go stack, start using …: HeadlessStacks.opened), on the script thread before they use it:
	 * read as its copy has it (not as the session kept it), the tools' changes of it not saved are done again in it.
	 */
	private void stackOpened(OStack st) {
		if (st.path == null || states.isEmpty()) return;
		String id = TTalk.stackIdentityPath(st.path);
		StackState w = id == null ? null : states.get(id);
		if (w == null || w == cur && stack == st) return;
		HeadlessStacks.Origin origin = HeadlessStacks.originOf(st);
		if (origin != null) w.kept = origin.name;
		if (origin == null || !origin.restored) {
			if (!w.hasChanges()) return;
			try {
				// (the cards, parts and properties only in the stack the scripts go to: a stack only in use gets the scripts)
				if (HZ.stack() == st && !w.authoring.ops.isEmpty()) w.droppedAtReopen = w.authoring.replay(st, true);
				for (Map.Entry<String, String> e : w.edited.entrySet()) {
					OObject o = byKey(st, e.getKey());
					if (o == null) continue;
					if (o instanceof OPanel) ((OPanel) o).setScript(e.getValue()); else o.setScript(e.getValue());
				}
				for (Map.Entry<String, String> e : w.editedShaders.entrySet()) putShader(st, e.getKey(), e.getValue());
				if (HZ.stack() == st) w.authoring.know(st);
			} catch (ToolError | RuntimeException e) {
				if (s != null) s.err.println("hz mcp: the changes to " + w.original.getName() + " could not be done again: " + e.getMessage());
			}
		}
		if (HZ.stack() == st) w.hasThem = st;
	}

	/** The tools' changes not saved put into st (a stack read again): the cards, parts and properties, the scripts, the shaders;
	 *  the changes that could not be done again (left out) */
	private List<String> putChanges(OStack st) throws ToolError {
		List<String> dropped = authoring.ops.isEmpty() ? List.of() : authoring.replay(st, true);
		for (Map.Entry<String, String> e : edited.entrySet()) {
			OObject o = byKey(st, e.getKey());
			if (o == null) continue;
			if (o instanceof OPanel) ((OPanel) o).setScript(e.getValue()); else o.setScript(e.getValue());
		}
		putShaders(st);
		return dropped;
	}

	/** The changed scripts of objects the stack has no more (a change taken back made them) forgotten */
	private void forgetMissingScripts() {
		for (String k : new ArrayList<>(edited.keySet())) if (byKey(stack, k) == null) forgetScripts(k);
	}

	/**
	 * The changes' log made the same as the changes kept (after each tool): the cards, parts and properties a tool changed
	 * (at the place of the tool in the log: before the scripts it set), and nothing more of what was saved, taken back or left
	 * out when done again
	 */
	private void syncLog(StackState at, int mark) {
		for (StackState w : allStates()) {
			java.util.Set<HzMcpAuthoring.Op> now = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
			now.addAll(w.authoring.ops);
			java.util.Set<HzMcpAuthoring.Op> logged = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
			for (Change c : w.log) if (c.op() != null) logged.add(c.op());
			w.log.removeIf(c -> c.op() != null ? !now.contains(c.op())
				: c.kind().equals("script") ? !w.edited.containsKey(c.key()) : !w.editedShaders.containsKey(c.key()));
			int at2 = w == at ? Math.max(0, Math.min(mark, w.log.size())) : w.log.size();
			for (HzMcpAuthoring.Op op : w.authoring.ops)
				if (!logged.contains(op)) w.log.add(at2++, new Change(doing, "change", null, op.what(), null, false, null, op));
		}
	}

	/** list_changes: each stack's changes not saved (the current one first), its scripts compared with its file */
	private Map<String, Object> changes(boolean diffs) {
		List<Object> stacks = new ArrayList<>();
		List<StackState> order = new ArrayList<>(allStates());
		order.remove(cur);
		order.add(0, cur);
		int total = 0;
		for (StackState w : order) {
			if (w == null || !w.hasChanges() && w != cur) continue;
			Map<String, Object> m = LspJson.obj("stack", w.stack != null && w.stack.name != null ? w.stack.name : w.original.getName(),
				"path", w.original.getPath());
			if (w == cur) m.put("scriptsAreHere", true);
			if (w == home) m.put("openedHere", true);
			List<Object> list = new ArrayList<>();
			for (int i = 0; i < w.log.size(); i++) {
				Change c = w.log.get(i);
				Map<String, Object> e = LspJson.obj("change", i + 1, "tool", c.tool(), "kind", c.kind(), "what", c.what());
				if (c.kind().equals("script")) e.put("object", c.key());
				list.add(e);
			}
			m.put("changes", list);
			total += list.size();
			if (!w.edited.isEmpty()) {
				List<Object> scripts = new ArrayList<>();
				for (Map.Entry<String, String> e : w.edited.entrySet()) {
					String was = w.before.getOrDefault(e.getKey(), "");
					Map<String, Object> sc = LspJson.obj("object", e.getKey(), "lines", List.of(lineCount(was), lineCount(e.getValue())));
					if (diffs) sc.put("diff", HzMcpHistory.diffText(was, e.getValue(), "the stack's file", "the working copy"));
					scripts.add(sc);
				}
				m.put("scripts", scripts);
			}
			if (!w.editedShaders.isEmpty()) {
				List<Object> shaders = new ArrayList<>();
				for (Map.Entry<String, String> e : w.editedShaders.entrySet())
					shaders.add(LspJson.obj("name", e.getKey(), "state", e.getValue() == null ? "deleted" : "changed"));
				m.put("shaders", shaders);
			}
			int ops = w.authoring.ops.size(), scripts = w.edited.size() + w.editedShaders.size();
			m.put("saveStack", LspJson.obj(
				"changes", ops + scripts == 0 ? "nothing to write" : "writes all of these",
				"scripts", scripts == 0 ? "nothing to write" : "writes the " + w.edited.size() + " script(s) and " + w.editedShaders.size()
					+ " shader(s)" + (ops > 0 ? "; the " + ops + " change(s) of cards, parts and properties stay unsaved" : "")));
			stacks.add(m);
		}
		return LspJson.obj("stacks", stacks, "count", total,
			"note", total == 0 ? "No change waits to be saved." : "save_stack writes the changes of the stack the scripts are in (mode \"changes\": all of them; "
				+ "\"scripts\": its scripts and shaders). undo_change {\"change\": n} takes one back (the newest without change); a stack the "
				+ "scripts are not in is named with stack.");
	}

	private static int lineCount(String text) { return text == null || text.isEmpty() ? 0 : text.split("\n", -1).length; }

	/** A stack's state named by the user's file (a path, its name with or without .hzb) or by the stack's name */
	private StackState stateNamed(String name) throws ToolError {
		String n = name.trim();
		File f = new File(n);
		for (StackState w : allStates()) {
			if (f.isAbsolute() && canonical(f).equals(canonical(w.original))) return w;
			String file = w.original.getName();
			if (file.equalsIgnoreCase(n) || file.replaceFirst("(?i)\\.hzb$", "").equalsIgnoreCase(n)
					|| w.stack != null && w.stack.name != null && w.stack.name.equalsIgnoreCase(n)) return w;
		}
		throw new ToolError("No stack \"" + n + "\" in this session: list_changes names the stacks with changes");
	}

	/** What the session kept of a stack the scripts left, forgotten: read again from its copy, the tools' changes are done again */
	private static void forgetKept(StackState w) {
		if (w.kept != null) synchronized (HeadlessStacks.saved) { HeadlessStacks.saved.remove(w.kept); }
	}

	/** undo_change: one change taken back (and the later ones of the same script or shader, made on top of it) */
	private Map<String, Object> undo(Map<String, Object> a) throws ToolError, IOException {
		String named = str(a, "stack");
		StackState w = named == null || named.isBlank() ? cur : stateNamed(named);
		String where = w.original.getName();
		if (w.log.isEmpty()) throw new ToolError("No change of " + where + " waits to be saved (list_changes)");
		int n = num(a, "change", w.log.size());
		if (n < 1 || n > w.log.size()) throw new ToolError("change is 1 to " + w.log.size() + " (list_changes numbers them)");
		Change c = w.log.get(n - 1);
		boolean here = w == cur;
		if (!here && w == home)
			throw new ToolError(where + " is the stack opened here and the scripts are in another one: run_script go stack \""
				+ where.replaceFirst("(?i)\\.hzb$", "") + "\" first, then undo_change");
		if (here && w != home && c.op() != null)
			throw new ToolError("A change of cards, parts or properties of " + where + " is taken back while the scripts are in another stack "
				+ "(it is done again on the stack as its file has it): run_script go stack \"" + home.original.getName().replaceFirst("(?i)\\.hzb$", "")
				+ "\", then undo_change {\"stack\": \"" + where + "\", \"change\": " + n + "}");
		Map<String, Object> m = LspJson.obj("undone", c.what(), "tool", c.tool(), "stack", where);
		List<Change> gone = new ArrayList<>();
		for (int i = n - 1; i < w.log.size(); i++) {
			Change d = w.log.get(i);
			if (d == c || c.op() == null && c.kind().equals(d.kind()) && c.key().equals(d.key())) gone.add(d);
		}
		if (gone.size() > 1) m.put("alsoUndone", gone.subList(1, gone.size()).stream().map(Change::what).toList());
		switch (c.kind()) {
			case "script": {
				String to = c.previous();
				if (here) {
					onScriptThread(() -> {
						OObject o = byKey(stack, c.key());
						if (o == null) throw new ToolError(c.key() + " is not in the stack now: its script cannot be put back");
						replaceScript(o, to, false);
						return null;
					});
				} else {
					if (to.equals(w.before.get(c.key()))) { w.edited.remove(c.key()); w.before.remove(c.key()); }
					else w.edited.put(c.key(), to);
				}
				m.put("lines", lineCount(to));
				break;
			}
			case "shader": {
				if (here) onScriptThread(() -> HzMcpShaders.set(stack, c.key(), c.previous(), c.previous() == null));
				if (c.had()) w.editedShaders.put(c.key(), c.hadValue()); else w.editedShaders.remove(c.key());
				if (c.previous() == null) m.put("note", "The shader " + c.key() + " is gone again (it was made by the change taken back).");
				break;
			}
			default: {
				w.authoring.ops.removeIf(op -> op == c.op()); // (this one, not an earlier one just the same: records are equal by value)
				if (here) {
					// (the stack opened again as its file has it, the other changes done again: what runs changed is gone)
					reopen(startUpRan);
					onScriptThreadQuietly(() -> { forgetMissingScripts(); return null; });
					if (!droppedAtReopen.isEmpty()) m.put("alsoLeftOut", new ArrayList<Object>(droppedAtReopen));
					m.put("note", "The stack was opened again from its file with the other changes done again, as reset_stack does: what runs "
						+ "changed (field text, the card shown) is as it was then.");
				}
			}
		}
		w.log.removeIf(d -> { for (Change g : gone) if (g == d) return true; return false; });
		if (!here) {
			forgetKept(w);
			m.put("note", "Taken back from " + where + "'s changes: the next time the scripts go to it, it is read from its copy with the other changes done again.");
		}
		m.put("changesLeft", w.log.size());
		return m;
	}

	/** resume_recording: the checkpoint at or before at_ms opened as the replay window's Resume Operations Here does (a copy of
	 *  the stack with the recording's stack XML, no opening messages, the globals, animations and AddColor put back) */
	private Map<String, Object> resume(Map<String, Object> a) throws ToolError, IOException {
		File f = HzMcpRecording.fileOf(a);
		File scratch = s.scratchFolder("recording");
		long at = a.get("at_ms") instanceof Number n ? Math.round(n.doubleValue() * 1000) : Long.MAX_VALUE;
		HzMcpRecording.Checkpoint cp;
		java.nio.file.Path target;
		try (CardRecording r = HzMcpRecording.open(f)) {
			if (cur.recording != null || !r.source.equals(HzMcpRecording.sourceOf(original)))
				throw new ToolError("The recording is of another stack than " + original.getName() + ": open_stack the stack it was made of (read_recording "
					+ "reads any recording)");
			boolean refused = onScriptThread(() -> stack.cantPeek || stack.getPrivateAccess() || StackSeal.sealsXml(stack));
			if (refused) throw new ToolError("The stack is protected (Can't Peek, Private Access or sealed): its recordings keep no checkpoints to resume");
			String name = original.getName().replaceFirst("(?i)\\.hzb$", "");
			target = new File(scratch, name + "-Replay.hzb").toPath();
			long upTo = Math.min(at, r.duration);
			OStack from = stack;
			cp = onScriptThread(() -> HzMcpRecording.copyOut(r, upTo, from, target));
		}
		OStack from = stack;
		CliSession.Outcome o = s.runScript(memData -> {
			boolean lock = TTalk.lockMessages;
			TTalk.lockMessages = true; // (as the replay window: the stack is where it was, no opening messages)
			try {
				if (!TTalk.talk.goToStack(target.toString(), "card id " + cp.card(), memData, from.curCard, from.curCard))
					throw new xTalkException("Cannot open the resumed stack.");
				try { ReplayCheckpoint.restore(HZ.stack(), new java.io.ByteArrayInputStream(cp.state())); }
				catch (IOException e) { throw new xTalkException("The checkpoint could not be put back: " + e.getMessage()); }
			} finally {
				TTalk.lockMessages = lock;
			}
			return "";
		});
		if (!o.ok()) throw new ToolError("The checkpoint could not be resumed: " + (o.error == null ? "?" : o.error.message));
		follow();
		if (cur != home) cur.recording = f;
		Map<String, Object> m = LspJson.obj("resumed", true, "checkpointMs", HzMcpRecording.msNum(cp.us()), "card", "card:" + cp.card());
		m.putAll(stackSummary());
		awayNote(m);
		return m;
	}

	/** Whether the scripts are in the stack opened here (not in another one a run went to) */
	private boolean home() {
		return home == null || cur == home;
	}

	/** The user's stack the scripts are in: the one opened here, or another one a run went to (the session reads a copy of it) */
	private String stackPath() {
		return original.getPath();
	}

	/** In another stack a run went to: what get_stack and the runs add (where the stack opened here is, how to go back) */
	private void awayNote(Map<String, Object> m) {
		if (home()) return;
		m.put("openedHere", home.original.getPath());
		if (cur.recording != null) {
			m.put("resumedFrom", cur.recording.getPath());
			m.put("awayNote", "A checkpoint of the recording, resumed as the replay window does: a copy in the server's work folder. The tools look at "
				+ "it and run it, and set_script tries a fix in it; save_stack is refused (make the fix in " + home.original.getName() + "). "
				+ "run_script go stack \"" + home.original.getName().replaceFirst("(?i)\\.hzb$", "") + "\" goes back, as reset_stack does.");
			return;
		}
		m.put("awayNote", "The scripts went to this stack (go stack): the tools work on it now (set_script, new_part … change it; save_stack writes "
			+ original.getName() + "). Each stack keeps its own changes for the session (list_changes); run_script go stack \""
			+ home.original.getName().replaceFirst("(?i)\\.hzb$", "") + "\" goes back, as reset_stack does.");
	}

	private void needStack() throws ToolError {
		if (!attached && pausedLook == null) follow();
		if (stack == null) throw new ToolError("No stack is open: call open_stack with the path of an .hzb stack first");
		if (pausedLook == null && HZ.stack() != stack) HZ.setStack(stack);
	}

	private Map<String, Object> stackSummary() throws ToolError {
		return onScriptThread(() -> {
			Map<String, Object> m = LspJson.obj("stack", stack.name, "path", stackPath(),
				"size", List.of(stack.width, stack.height),
				"cards", stack.cardIdList.size(), "backgrounds", stack.backgroundsInOrder().size(),
				"currentCard", stack.curCard == null ? null : cardHead(stack.curCard),
				"startupMessagesSent", startUpRan);
			// a stack of a newer HyperZebra: read, run, never written (FORMAT-VERSIONING-SPEC-ja.md)
			if (stack.tooNew != null) m.put("readOnly", stack.tooNew + " save_stack will not write it.");
			if (stack.actions != null && !stack.actions.isBlank()) m.put("actions", stack.actions); // (the input actions: play holds their keys)
			List<String> problems = StackExtensions.problems(stack);
			if (!problems.isEmpty()) m.put("extensionProblems", new ArrayList<Object>(problems));
			return m;
		});
	}

	Map<String, Object> structure(int offset, int limit, boolean parts) {
		Map<String, Object> m = LspJson.obj("stack", stack.name, "path", stackPath(), "size", List.of(stack.width, stack.height),
			"key", "stack", "scriptLines", lines(stack), "userLevel", stack.userLevel, "cantModify", stack.cantModify);
		awayNote(m);
		if (!stack.behaviors.isEmpty()) {
			List<Object> bs = new ArrayList<>();
			for (OBehavior b : new ArrayList<>(stack.behaviors)) bs.add(LspJson.obj("key", "behavior:" + b.id, "name", b.name, "scriptLines", lines(b)));
			m.put("behaviors", bs);
		}
		if (stack.tilesets2d != null && !stack.tilesets2d.isEmpty()) {
			// the tilesets the tile layers use (new_part kind tileset2D makes one)
			List<Object> ts = new ArrayList<>();
			for (OTileset t : new ArrayList<>(stack.tilesets2d)) if (!t.spawned)
				ts.add(LspJson.obj("id", t.id, "name", t.name == null ? "" : t.name, "ref", "tileset2D id " + t.id, "picture", t.picture == null ? "" : t.picture,
					"tileSize", List.of(t.tileW, t.tileH)));
			if (!ts.isEmpty()) m.put("tilesets2D", ts);
		}
		List<Object> shows = timelines(stack.shows);
		if (!shows.isEmpty()) m.put("timelines", shows); // (the stack's own: export_movie films them)
		m.put("currentCard", stack.curCard == null ? null : cardHead(stack.curCard));
		List<Object> bgs = new ArrayList<>();
		for (OBackground bg : stack.backgroundsInOrder()) {
			Map<String, Object> b = LspJson.obj("key", "bg:" + bg.id, "id", bg.id, "name", bg.name == null ? "" : bg.name,
				"ref", ScriptCompletion.quoteName("bkgnd", bg.name, bg.id), "scriptLines", lines(bg));
			int n = 0;
			for (int id : stack.cardIdList) { OCard cd = stack.GetCardbyId(id); if (cd != null && cd.bgid == bg.id) n++; }
			b.put("cards", n);
			if (parts) { b.put("parts", parts(bg, null, -1)); layers(bg, b, false); }
			bgs.add(b);
		}
		m.put("backgrounds", bgs);
		List<Object> cards = new ArrayList<>();
		int total = stack.cardIdList.size();
		for (int i = offset; i < total && i < offset + limit; i++) {
			OCard cd = stack.GetCardbyId(stack.cardIdList.get(i));
			if (cd == null) continue;
			Map<String, Object> c = cardHead(cd);
			c.put("background", cd.bgid);
			c.put("scriptLines", lines(cd));
			if (parts) { c.put("parts", parts(cd, null, -1)); layers(cd, c, false); }
			cards.add(c);
		}
		m.put("cardCount", total);
		if (offset > 0 || offset + limit < total) m.put("cardsShown", List.of(offset + 1, Math.min(total, offset + limit)));
		m.put("cards", cards);
		return m;
	}

	Map<String, Object> cardHead(OCard cd) {
		return LspJson.obj("key", "card:" + cd.id, "number", stack.cardIdList.indexOf(cd.id) + 1, "id", cd.id, "name", cd.name == null ? "" : cd.name);
	}

	Map<String, Object> cardDetail(OCard cd, int maxText) {
		Map<String, Object> m = cardHead(cd);
		OBackground bg = cd.getBg();
		m.put("background", bg == null ? null : LspJson.obj("key", "bg:" + bg.id, "id", bg.id, "name", bg.name == null ? "" : bg.name, "scriptLines", lines(bg)));
		m.put("scriptLines", lines(cd));
		m.put("marked", cd.marked);
		m.put("showPict", cd.showPict);
		if (bg != null) {
			m.put("backgroundParts", parts(bg, cd, maxText));
			Map<String, Object> bgLayers = new LinkedHashMap<>();
			layers(bg, bgLayers, true);
			for (Map.Entry<String, Object> e : bgLayers.entrySet()) m.put("background" + Character.toUpperCase(e.getKey().charAt(0)) + e.getKey().substring(1), e.getValue());
		}
		m.put("cardParts", parts(cd, cd, maxText));
		layers(cd, m, true);
		// (export_movie films them: scope card, animation)
		List<Object> shows = timelines(cd.shows), clips = new ArrayList<>();
		if (!shows.isEmpty()) m.put("timelines", shows);
		for (Timeline.Clip c : new ArrayList<>(cd.timelines)) clips.add(LspJson.obj("name", c.name(), "ms", MovieExport.durationMs(c)));
		if (!clips.isEmpty()) m.put("animations", clips);
		return m;
	}

	/** Timelines with their names and lengths (ms) */
	private static List<Object> timelines(List<Show.Def> shows) {
		List<Object> l = new ArrayList<>();
		if (shows != null) for (Show.Def d : new ArrayList<>(shows)) l.add(LspJson.obj("name", d.name(), "ms", d.duration(), "loop", d.loop()));
		return l;
	}

	/** The parts of a card or background, in their stacking order; with the fields' text on card cd when cd is given */
	private List<Object> parts(OCardBase owner, OCard cd, int maxText) {
		List<Object> list = new ArrayList<>();
		ArrayList<OObject> all = owner.partsList == null ? new ArrayList<>() : new ArrayList<>(owner.partsList);
		if (owner.shapeList != null) for (OShape sh : new ArrayList<>(owner.shapeList)) if (!all.contains(sh)) all.add(sh);
		boolean bg = owner instanceof OBackground;
		for (int i = 0; i < all.size(); i++) {
			OObject o = all.get(i);
			String kind = kindOf(o);
			if (kind == null) continue;
			Map<String, Object> p = LspJson.obj("kind", kind, "id", o.id, "name", o.name == null ? "" : o.name, "partNumber", i + 1);
			if (o instanceof OButton) p.put("number", owner.btnList.indexOf(o) + 1);
			else if (o instanceof OField) p.put("number", owner.fldList.indexOf(o) + 1);
			p.put("key", key(o));
			p.put("ref", ref(o));
			p.put("rect", List.of(o.getLeft(), o.getTop(), o.getLeft() + o.getWidth(), o.getTop() + o.getHeight()));
			if (!o.getVisible()) p.put("visible", false);
			if (o.panelId > 0) p.put("panel", (bg ? "bg:" : "card:") + owner.id + ":panel:" + o.panelId);
			if (o instanceof OButton) {
				OButton b = (OButton) o;
				p.put("style", buttonStyle(b.style));
				if (b.icon != 0) p.put("icon", b.icon);
			} else if (o instanceof OField) {
				OField f = (OField) o;
				p.put("style", f.tableStyle ? "table" : f.outlineStyle ? "outline" : fieldStyle(f.style));
				if (bg && Boolean.TRUE.equals(f.sharedText)) p.put("sharedText", true);
				if (cd != null && maxText != 0) {
					String t;
					try { t = (bg ? f.forCard(cd) : f).getText(); } catch (RuntimeException e) { t = null; }
					if (t != null) {
						t = t.replace("\r\n", "\n").replace('\r', '\n');
						if (maxText > 0 && t.length() > maxText) { p.put("textLength", t.length()); t = t.substring(0, maxText) + "…"; }
						p.put("text", t);
					}
				}
			} else if (o instanceof OShape) {
				p.put("shapeKind", ((OShape) o).kind);
			}
			int n = lines(o);
			if (n > 0) p.put("scriptLines", n);
			list.add(p);
		}
		return list;
	}

	/** One part as get_card lists it (its text as card cardRef shows it, for a background field) */
	Map<String, Object> partInfo(OObject part, String cardRef) throws ToolError {
		OCardBase owner = ownerOf(part);
		OCard cd = owner instanceof OCard c ? c : cardRef != null && !cardRef.isBlank() ? cardOf(cardRef) : null;
		String k = key(part);
		for (Object e : parts(owner, cd, 2000)) if (e instanceof Map<?, ?> m && k.equals(m.get("key"))) {
			@SuppressWarnings("unchecked") Map<String, Object> mm = (Map<String, Object>) m;
			return mm;
		}
		if (owner != null) {
			// a panel, sprite, tile or picture layer or emitter: as get_card lists it
			Map<String, Object> listed = new java.util.LinkedHashMap<>();
			layers(owner, listed, false);
			for (Object list : listed.values()) if (list instanceof List<?> l) for (Object e : l)
				if (e instanceof Map<?, ?> m && k.equals(m.get("key"))) {
					@SuppressWarnings("unchecked") Map<String, Object> mm = new java.util.LinkedHashMap<>((Map<String, Object>) m);
					return mm;
				}
		}
		return objectHead(part);
	}

	static String kindOf(OObject o) {
		return o instanceof OButton ? "button" : o instanceof OField ? "field" : o instanceof OShape ? "shape" : o instanceof OPanel ? "panel"
			: o instanceof OSprite ? "sprite" : o instanceof ONode3D ? "node3D" : o instanceof OTileLayer ? "tileLayer2D"
			: o instanceof OPictureLayer ? "pictureLayer2D" : o instanceof OEmitter ? "emitter2D" : null;
	}

	/** The card or background a part is on (a 3D node: the one whose 3D space holds it; null: none, or a node of a scene3D part) */
	static OCardBase ownerOf(OObject o) {
		if (o instanceof ONode3D n) return n.inWorld() && n.scene().parent instanceof OCardBase cb ? cb : null;
		return o != null && o.parent instanceof OCardBase cb ? cb : null;
	}

	/** The panels and sprites of a card or background (not parts in HyperCard's order), put into m when it has any; with
	 *  detail (get_card) also how many sprites the run spawned and how many 3D nodes its space holds */
	private void layers(OCardBase owner, Map<String, Object> m, boolean detail) {
		List<Object> panels = new ArrayList<>();
		if (owner.panelList != null) for (OPanel p : new ArrayList<>(owner.panelList)) {
			Map<String, Object> e = LspJson.obj("kind", "panel", "id", p.id, "name", p.name == null ? "" : p.name, "key", key(p), "ref", ref(p),
				"rect", List.of(p.getLeft(), p.getTop(), p.getLeft() + p.getWidth(), p.getTop() + p.getHeight()));
			List<Object> members = new ArrayList<>();
			for (OObject x : p.members()) { String k = key(x); if (k != null) members.add(k); }
			e.put("members", members);
			if (!p.getVisible()) e.put("visible", false);
			int n = lines(p);
			if (n > 0) e.put("scriptLines", n);
			panels.add(e);
		}
		if (!panels.isEmpty()) m.put("panels", panels);
		List<Object> sprites = new ArrayList<>();
		int spawned = 0;
		for (OSprite sp : new ArrayList<>(owner.sprites)) {
			if (sp.spawned) { spawned++; continue; }
			double w = sp.width(), h = sp.height();
			Map<String, Object> e = LspJson.obj("kind", "sprite", "id", sp.id, "name", sp.name == null ? "" : sp.name, "key", key(sp), "ref", ref(sp),
				"rect", List.of((int) Math.floor(sp.x - w / 2), (int) Math.floor(sp.y - h / 2), (int) Math.floor(sp.x - w / 2) + (int) Math.round(w), (int) Math.floor(sp.y - h / 2) + (int) Math.round(h)));
			if (!sp.getVisible()) e.put("visible", false);
			OBehavior t = OBehavior.of(sp);
			if (t != null && t.isTemplate2D()) e.put("template", key(t));
			int n = lines(sp);
			if (n > 0) e.put("scriptLines", n);
			sprites.add(e);
		}
		if (!sprites.isEmpty()) m.put("sprites", sprites);
		// the tile layers, picture layers and 2D emitters (no scripts: set_properties, delete_part and evaluate reach them by key)
		List<Object> more = new ArrayList<>();
		if (owner.tileLayers != null) for (OTileLayer l : new ArrayList<>(owner.tileLayers)) {
			if (l.spawned) continue;
			OTileset ts = TileLayers.tileset(stack, l.tilesetId);
			Map<String, Object> e = LspJson.obj("kind", "tileLayer2D", "id", l.id, "name", l.name == null ? "" : l.name, "key", key(l), "ref", ref(l),
				"tileset", ts == null ? "" : ts.name == null || ts.name.isEmpty() ? "id " + ts.id : ts.name, "size", List.of(l.cols, l.rows));
			if (!l.getVisible()) e.put("visible", false);
			more.add(e);
		}
		if (owner.pictureLayers != null) for (OPictureLayer l : new ArrayList<>(owner.pictureLayers)) {
			if (l.spawned) continue;
			Map<String, Object> e = LspJson.obj("kind", "pictureLayer2D", "id", l.id, "name", l.name == null ? "" : l.name, "key", key(l), "ref", ref(l),
				"picture", l.picture == null ? "" : l.picture);
			if (!l.getVisible()) e.put("visible", false);
			more.add(e);
		}
		if (owner.emitters != null) for (OEmitter em : new ArrayList<>(owner.emitters)) {
			if (em.spawned) continue;
			Map<String, Object> e = LspJson.obj("kind", "emitter2D", "id", em.id, "name", em.name == null ? "" : em.name, "key", key(em), "ref", ref(em),
				"loc", List.of(Math.round(em.x), Math.round(em.y)));
			if (!em.getVisible()) e.put("visible", false);
			more.add(e);
		}
		if (!more.isEmpty()) m.put("layers2D", more);
		if (!detail) return;
		if (spawned > 0) m.put("spawnedSprites", spawned);
		Scene3DPart w = Scene3DWorld.of(owner, false);
		if (w != null && !w.nodes.isEmpty()) m.put("nodes3D", w.nodes.size() + " (get_scene3d lists them)");
	}

	static String buttonStyle(int style) {
		String[] n = {"standard", "transparent", "opaque", "rectangle", "shadow", "roundRect", "default", "oval", "popup", "checkBox", "radioButton"};
		return style >= 0 && style < n.length ? n[style] : String.valueOf(style);
	}

	static String fieldStyle(int style) {
		String[] n = {"transparent", "transparent", "opaque", "rectangle", "shadow", "scrolling"};
		return style >= 0 && style < n.length ? n[style] : String.valueOf(style);
	}

	// ------------------------------------------------------------------------------------------------ objects

	static boolean isKey(String s) {
		return s != null && s.trim().matches("(?i)stack|(card|bg|behavior):\\d+(:(button|field|shape|panel|sprite|node3d|tilelayer2d|picturelayer2d|emitter2d):\\d+)?");
	}

	/** The key of an object that can have a script (null: none - a spawned sprite, a node of a scene3D part, a menu …) */
	static String key(OObject o) {
		if (o instanceof OStack) return "stack";
		if (o instanceof OBehavior) return "behavior:" + o.id;
		if (o instanceof OBackground) return "bg:" + o.id;
		if (o instanceof OCard) return "card:" + o.id;
		if (o.spawned) return null; // (made by spawn for this run: gone when the card is left)
		OCardBase owner = ownerOf(o);
		String kind = kindOf(o);
		return owner == null || kind == null ? null : (owner instanceof OBackground ? "bg:" : "card:") + owner.id + ":" + kind + ":" + o.id;
	}

	/** How a script refers to the object, from anywhere in the stack */
	String ref(OObject o) {
		if (o instanceof OStack) return "this stack";
		if (o instanceof OBehavior) return ScriptCompletion.quoteName("behavior", o.name, o.id);
		if (o instanceof OCard) return "card id " + o.id;
		if (o instanceof OBackground) return "bkgnd id " + o.id;
		String kind = kindOf(o);
		OCardBase owner = ownerOf(o);
		if (kind == null || owner == null) return CliSession.describe(o);
		String word = o instanceof ONode3D n ? ONode3D.KIND_WORDS[n.kind] : kind;
		if (owner instanceof OBackground) {
			// a background's part is reached through one of its cards
			OCard first = null;
			for (int id : stack.cardIdList) { OCard cd = stack.GetCardbyId(id); if (cd != null && cd.bgid == owner.id) { first = cd; break; } }
			String own = (kind.equals("shape") ? "background shape" : "bkgnd " + word) + " id " + o.id;
			return first == null ? own : own + " of card id " + first.id;
		}
		return (kind.equals("shape") ? "card shape" : "card " + word) + " id " + o.id + " of card id " + owner.id;
	}

	String label(OObject o) { String k = o == null ? null : key(o); return o == null ? "?" : CliSession.describe(o) + (k == null ? "" : " (" + k + ")"); }

	/** The object a key or a HyperTalk reference names (on the script thread) */
	OObject objectOf(String ref) throws ToolError {
		String r = ref.trim();
		if (isKey(r)) {
			OObject o = byKey(stack, r);
			if (o == null) throw new ToolError("No object " + r + " in the stack (get_stack lists the keys)");
			return o;
		}
		try { return objectOfOrThrow(r, CliSession.newMemory()); }
		catch (xTalkException e) { throw new ToolError("No such object: " + r + " (" + e.getMessage() + ")"); }
	}

	private OObject objectOfOrThrow(String ref, MemoryData memData) throws xTalkException {
		String r = ref.trim();
		if (isKey(r)) {
			OObject o = byKey(stack, r);
			if (o == null) throw new xTalkException("No such object: {0}", r);
			return o;
		}
		if (r.equalsIgnoreCase("this stack") || r.equalsIgnoreCase("stack")) return stack;
		OObject o = TTalk.getObject(r, memData, stack.curCard);
		if (o == null) throw new xTalkException("No such object: {0}", r);
		// a bg field seen from another card is the field itself, for its script
		if (o instanceof OField && ((OField) o).viewOf != null) o = ((OField) o).viewOf;
		return o;
	}

	OCard cardOf(String card) throws ToolError {
		String c = card.trim();
		if (isKey(c)) {
			OObject o = byKey(stack, c);
			if (!(o instanceof OCard)) throw new ToolError("No card " + c);
			return (OCard) o;
		}
		OObject o = objectOf(cardReference(c));
		if (!(o instanceof OCard)) throw new ToolError(card + " is not a card");
		return (OCard) o;
	}

	/** What a script calls the card given as "Main", "2", "id 3001", 'card "Main"' or "first": a card of that very name before
	 *  anything else, so that a card named "Card List" or "Next Steps" is not read as the word it begins with */
	private String cardReference(String card) {
		String c = card.trim();
		if (!c.matches("(?i)next|prev|previous|first|last|recent|back"))
			for (int id : new ArrayList<>(stack.cardIdList)) {
				OCard cd = stack.GetCardbyId(id);
				if (cd != null && cd.name != null && !cd.name.isBlank() && c.matches("(?i)(card|cd|next|prev|previous|first|last|recent|back)\\b.*")
					&& cd.name.trim().equalsIgnoreCase(c)) return "card id " + id;
			}
		if (c.matches("(?i)(card|cd)\\b.*") || c.matches(CARD_WORDS)) return c;
		return "card " + HzCli.cardReference(c);
	}
	/** next, first card, last marked card, back …: words of go's own */
	private static final String CARD_WORDS = "(?i)(next|prev|previous|first|last|recent|back)(\\s+(marked\\s+)?(card|cd)\\b.*)?";

	/** The go statement for a card (go_card, screenshot; the live link's too): one there is not is refused here (go says it
	 *  only in the result, and the card shown stays) */
	String goStatement(String card) throws ToolError {
		String c = card.trim();
		if (isKey(c)) {
			if (!(objectOf(c) instanceof OCard cd)) throw new ToolError(card + " is not a card");
			return "go to card id " + cd.id;
		}
		String ref = cardReference(c);
		if (!ref.matches(CARD_WORDS)) {
			if (ref.matches("(?i).*\\bof\\s+(this\\s+)?(stack|bg|bkgnd|background)\\b.*")) return "go to " + ref; // (perhaps another stack's)
			OObject o = objectOf(ref);
			if (!(o instanceof OCard cd)) throw new ToolError(card + " is not a card");
			return "go to card id " + cd.id;
		}
		return "go to " + ref;
	}

	static OObject byKey(OStack st, String key) {
		String[] k = key.trim().toLowerCase(Locale.ROOT).split(":");
		if (k[0].equals("stack")) return st;
		int id;
		try { id = Integer.parseInt(k[1]); } catch (RuntimeException e) { return null; }
		if (k[0].equals("behavior")) {
			for (OBehavior b : new ArrayList<>(st.behaviors)) if (b.id == id) return b;
			return null;
		}
		OCardBase owner = null;
		if (k[0].equals("card")) owner = st.cardIdList.contains(id) ? st.GetCardbyId(id) : null;
		else for (OBackground bg : st.backgroundsInOrder()) if (bg.id == id) owner = bg;
		if (owner == null || k.length == 2) return owner;
		int pid;
		try { pid = Integer.parseInt(k[3]); } catch (RuntimeException e) { return null; }
		List<? extends OObject> in;
		switch (k[2]) {
			case "button": in = owner.btnList; break;
			case "field": in = owner.fldList; break;
			case "shape": in = owner.shapeList; break;
			case "panel": in = owner.panelList; break;
			case "sprite": in = owner.sprites; break;
			case "tilelayer2d": in = owner.tileLayers; break;
			case "picturelayer2d": in = owner.pictureLayers; break;
			case "emitter2d": in = owner.emitters; break;
			case "node3d": { Scene3DPart w = Scene3DWorld.of(owner, false); in = w == null ? null : w.nodes; break; }
			default: return null;
		}
		if (in != null) for (OObject o : new ArrayList<>(in)) if (o.id == pid && !o.spawned) return o;
		return null;
	}

	Map<String, Object> objectHead(OObject o) {
		Map<String, Object> m = LspJson.obj("object", CliSession.describe(o), "key", key(o), "ref", ref(o));
		return m;
	}

	static String scriptText(OObject o) {
		if (o instanceof OPanel) return ((OPanel) o).getScriptText();
		return o.scriptList == null ? "" : String.join("\n", o.scriptList);
	}

	static int lines(OObject o) {
		if (o == null || o.scriptList == null) return 0;
		int n = o.scriptList.size();
		while (n > 0 && o.scriptList.get(n - 1).isBlank()) n--;
		return n;
	}

	static String normalize(String script) { return script.replace("\r\n", "\n").replace('\r', '\n'); }

	/** Every object that can have a script: the stack, its behaviors, each background and its parts, each card and its parts
	 *  (buttons, fields, shapes, panels, then its sprites and the nodes of its 3D space) */
	private List<OObject> allObjects() { return allObjects(stack); }

	static List<OObject> allObjects(OStack stack) {
		List<OObject> list = new ArrayList<>();
		list.add(stack);
		list.addAll(new ArrayList<>(stack.behaviors));
		for (OBackground bg : stack.backgroundsInOrder()) { list.add(bg); addParts(list, bg); }
		for (int id : new ArrayList<>(stack.cardIdList)) {
			OCard cd = stack.GetCardbyId(id);
			if (cd == null) continue;
			list.add(cd);
			addParts(list, cd);
		}
		return list;
	}

	private static void addParts(List<OObject> list, OCardBase owner) {
		if (owner.btnList != null) list.addAll(new ArrayList<>(owner.btnList));
		if (owner.fldList != null) list.addAll(new ArrayList<>(owner.fldList));
		if (owner.shapeList != null) list.addAll(new ArrayList<>(owner.shapeList));
		if (owner.panelList != null) list.addAll(new ArrayList<>(owner.panelList));
		for (OSprite sp : new ArrayList<>(owner.sprites)) if (!sp.spawned) list.add(sp);
		if (owner.tileLayers != null) for (OTileLayer l : new ArrayList<>(owner.tileLayers)) if (!l.spawned) list.add(l);
		if (owner.pictureLayers != null) for (OPictureLayer l : new ArrayList<>(owner.pictureLayers)) if (!l.spawned) list.add(l);
		if (owner.emitters != null) for (OEmitter e : new ArrayList<>(owner.emitters)) if (!e.spawned) list.add(e);
		Scene3DPart w = Scene3DWorld.of(owner, false);
		if (w != null) list.addAll(new ArrayList<>(w.nodes));
	}

	// ------------------------------------------------------------------------------------------------ scripts

	Map<String, Object> scriptList(OObject within) {
		List<Object> list = new ArrayList<>();
		int total = 0;
		for (OObject o : allObjects()) {
			if (within != null && !(within instanceof OStack) && o != within && ownerOf(o) != within) continue;
			String text = scriptText(o);
			if (text.isBlank()) continue;
			total++;
			Map<String, Object> e = LspJson.obj("key", key(o), "object", CliSession.describe(o));
			e.put("lines", lines(o));
			List<Object> hs = new ArrayList<>();
			String[] ls = text.split("\n", -1);
			for (int i = 0; i < ls.length; i++) {
				ScriptCompletion.HandlerInfo h = ScriptCompletion.handlerLine(ls[i], "");
				if (h != null) hs.add((h.function ? "function " : "on ") + h.name + " (line " + (i + 1) + ")");
			}
			e.put("handlers", hs);
			if (edited.containsKey(key(o))) e.put("unsaved", true);
			list.add(e);
		}
		return LspJson.obj("scripts", list, "count", total, "unsavedChanges", edited.size());
	}

	private Map<String, Object> replaceScript(OObject obj, String text) throws ToolError { return replaceScript(obj, text, true); }

	/** A script changed in the working copy (logged: a step of list_changes, undo_change takes it back; not: the taking back) */
	private Map<String, Object> replaceScript(OObject obj, String text, boolean logged) throws ToolError {
		String k = key(obj);
		if (k == null) {
			OBehavior t = obj instanceof OSprite ? OBehavior.of(obj) : null;
			if (obj.spawned) throw new ToolError(CliSession.describe(obj) + " was spawned by this run and goes when the card is left"
				+ (t != null ? ": change the script of its template2D (" + key(t) + ") instead" : ""));
			throw new ToolError(CliSession.describe(obj) + " cannot have a script kept by this server");
		}
		String old = scriptText(obj);
		if (!before.containsKey(k)) before.put(k, old);
		if (obj instanceof OPanel) ((OPanel) obj).setScript(text); else obj.setScript(text);
		stack.userEdited = true;
		if (text.equals(before.get(k))) { edited.remove(k); before.remove(k); }
		else edited.put(k, text);
		if (!edited.containsKey(k)) log.removeIf(c -> c.kind().equals("script") && c.key().equals(k)); // (back as the file has it)
		else if (logged && cur != null && !text.equals(old)) log.add(new Change(doing, "script", k, "the script of " + CliSession.describe(obj), old, false, null, null));
		Map<String, Object> m = objectHead(obj);
		m.put("lines", text.isEmpty() ? 0 : text.split("\n", -1).length);
		List<Object> problems = lint(obj, text);
		m.put("problems", problems);
		m.put("saved", false);
		m.put("note", "Changed in the working copy: run_handler/evaluate use it now; save_stack writes it to the stack file.");
		return m;
	}

	List<Object> lint(OObject obj, String text) {
		return text.isBlank() ? new ArrayList<>() : lintText(text, namesFor(obj));
	}

	/** The checker's problems of a script, the handlers in names known besides the official extensions' words */
	static List<Object> lintText(String text, ScriptLint.Names names) {
		List<Object> list = new ArrayList<>();
		if (text.isBlank()) return list;
		String[] ls = text.split("\n", -1);
		// the official extensions' words (a stack that uses one is given its declaration): not unknown commands
		for (Extensions.Info x : Extensions.ALL) {
			names.commands.addAll(x.words());
			names.functions.addAll(x.words());
			if (x.prefix() == null) continue;
			java.util.regex.Matcher w = java.util.regex.Pattern.compile("(?i)(?<![A-Za-z0-9_])" + x.prefix() + "[A-Za-z0-9_]*").matcher(text);
			while (w.find()) { String word = w.group().toLowerCase(Locale.ROOT); names.commands.add(word); names.functions.add(word); }
		}
		for (ScriptArea.ScriptDiagnostic d : ScriptArea.analyzeScript(text, names)) {
			int line = Math.max(0, Math.min(d.line, ls.length - 1));
			list.add(LspJson.obj("line", line + 1, "severity", d.warning ? "warning" : "error", "message", d.message(), "fix", d.fix(), "text", ls[line].strip()));
		}
		return list;
	}

	/** The handlers and externals a script can call from outside itself: the stack's other scripts, its XCMDs, Home's */
	private ScriptLint.Names namesFor(OObject obj) {
		ScriptLint.Names names = new ScriptLint.Names();
		names.oxt = stack.oxtOrigin; // (word -1 of x counts from the end only there)
		names.channels = new java.util.HashSet<>();
		names.dialogues = new java.util.HashSet<>();
		names.startedDialogues = new java.util.HashSet<>();
		names.dialogueChoices = DialogueLint.choices(obj);
		List<OStack> stacks = new ArrayList<>();
		stacks.add(stack);
		if (stack.usingStacks != null) for (OStack st : new ArrayList<>(stack.usingStacks)) if (st != null && !stacks.contains(st)) stacks.add(st);
		for (OStack st : stacks) {
			List<OObject> objs = st == stack ? allObjects() : List.of(st);
			for (OObject o : objs) {
				if (o == obj) continue;
				String[] script = scriptText(o).split("\n", -1);
				ScriptLint.playedChannels(java.util.Arrays.asList(script), names.channels);
				DialogueLint.names(java.util.Arrays.asList(script), names.dialogues);
				DialogueLint.started(java.util.Arrays.asList(script), names.startedDialogues);
				for (String line : script) {
					ScriptCompletion.HandlerInfo h = ScriptCompletion.handlerLine(line, "");
					if (h != null) (h.function ? names.functions : names.commands).add(h.name.toLowerCase(Locale.ROOT));
				}
			}
			if (st.rsrc != null) {
				try {
					for (Rsrc.xcmdClass x : st.rsrc.getXcmdResources())
						if (x.name != null) ("function".equals(x.type) ? names.functions : names.commands).add(x.name.toLowerCase(Locale.ROOT));
				} catch (RuntimeException e) { /* no resources */ }
			}
			// the stack's third-party extensions (.hzext): their words answer at the end of the message path
			java.util.Set<String>[] words = StackExtensions.words(st);
			names.commands.addAll(words[0]);
			names.functions.addAll(words[1]);
			if (!StackExtensions.declared(st).isEmpty()) names.channels.add(""); // (an extension plays what it likes)
		}
		// built-in commands a handler on the script's path takes for itself (TYPE alone for an on TYPE): not checked as built-ins
		ScriptLint.takenOnPath(obj, stacks, names.takenOnPath);
		return names;
	}

	/** check_scripts: the problems of each script (ref: one object; null: all) - the live link's too (LiveLinkTools) */
	Map<String, Object> check(String ref) throws ToolError {
		List<OObject> objs = ref == null || ref.isBlank() ? allObjects() : List.of(objectOf(ref));
		List<Object> out = new ArrayList<>();
		int errors = 0, warnings = 0;
		for (OObject o : objs) {
			String text = scriptText(o);
			if (text.isBlank()) continue;
			List<Object> ps = lint(o, text);
			if (ps.isEmpty()) continue;
			for (Object p : ps) if ("error".equals(LspJson.str(p, "severity"))) errors++; else warnings++;
			Map<String, Object> e = objectHead(o);
			e.put("problems", ps);
			out.add(e);
		}
		return LspJson.obj("errors", errors, "warnings", warnings, "objects", out);
	}

	/** search_scripts' text as a pattern (a regular expression, or the text itself) */
	static java.util.regex.Pattern searchPattern(String text, boolean regex, boolean caseSensitive) throws ToolError {
		try { return java.util.regex.Pattern.compile(regex ? text : java.util.regex.Pattern.quote(text), caseSensitive ? 0 : java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE); }
		catch (java.util.regex.PatternSyntaxException e) { throw new ToolError("Not a regular expression: " + e.getDescription()); }
	}

	/** search_scripts: the lines that match - the live link's too (LiveLinkTools) */
	Map<String, Object> search(java.util.regex.Pattern p, int max) {
		List<Object> out = new ArrayList<>();
		int found = 0;
		for (OObject o : allObjects()) {
			String[] ls = scriptText(o).split("\n", -1);
			for (int i = 0; i < ls.length; i++) {
				if (!p.matcher(ls[i]).find()) continue;
				found++;
				if (out.size() < max) out.add(LspJson.obj("key", key(o), "object", CliSession.describe(o), "line", i + 1, "text", ls[i].strip()));
			}
		}
		Map<String, Object> m = LspJson.obj("matches", out, "count", found);
		if (found > out.size()) m.put("truncated", true);
		return m;
	}

	// ------------------------------------------------------------------------------------------------ running

	/** A run of HyperTalk: its value, what it put into the message box, the dialogs it showed, where it ended, its error */
	private Reply run(Map<String, Object> a, CliSession.ScriptWork work) { return run(a, () -> s.runScript(work), null); }

	/** play: the stack runs on for some seconds of its clock (idle, stepFrame, sprites, physics, timelines, sends in time) with
	 *  keys held; what ran as for a run, with the ticks it ran */
	/**
	 * set_menus: the stack script's hzMakeMenus made from the menus given (HzMcpMenus), set as set_script sets it (its problems
	 * read), then run so that the menus are there now, as they will be each time the stack opens; the menu bar as it is then
	 */
	private Reply setMenus(Map<String, Object> a) throws ToolError, IOException {
		if (!attached) needStack();
		Reply got = tool("get_script", LspJson.obj("object", "stack"));
		if (got.error) return got;
		String old = got.content.size() > 1 && got.content.get(1) instanceof Map<?, ?> t ? String.valueOf(t.get("text")) : "";
		String now = HzMcpMenus.withMenus(old, a);
		Map<String, Object> m = new LinkedHashMap<>();
		if (!now.equals(old)) {
			Reply set = tool("set_script", LspJson.obj("object", "stack", "script", now, "show", false));
			if (set.error) return set;
			Map<String, Object> done = asMap(LspJson.parse(String.valueOf(((Map<?, ?>) set.content.get(0)).get("text"))));
			if (done.get("problems") != null) m.put("problems", done.get("problems"));
		}
		boolean remove = bool(a, "remove", false);
		Reply ran = remove ? tool("run_script", LspJson.obj("script", "reset menubar"))
			: tool("run_handler", LspJson.obj("message", HzMcpMenus.HANDLER, "target", "stack"));
		Map<String, Object> r = asMap(LspJson.parse(String.valueOf(((Map<?, ?>) ran.content.get(0)).get("text"))));
		if (ran.error || r.get("error") != null) m.put("runError", r.get("error") != null ? r.get("error") : r);
		m.put(remove ? "removed" : "set", remove ? "hzMakeMenus and its call at openStack were taken out of the stack script; the menu bar was reset"
			: "hzMakeMenus in the stack script makes them, called at openStack (in HyperZebra and in a player)");
		Reply menus = tool("get_menus", new LinkedHashMap<>());
		if (!menus.error) m.putAll(asMap(LspJson.parse(String.valueOf(((Map<?, ?>) menus.content.get(0)).get("text")))));
		m.put("note", "The stack script is changed as set_script changes it: save_stack writes it (attached: the app saves it with the stack)");
		return new Reply().json(m);
	}

	/** debug_run, profile: the run (profile: or seconds of play) watched as it goes (HzMcpDebug); what was found in the reply */
	private Reply watched(String name, Map<String, Object> a) throws ToolError {
		boolean playing = name.equals("profile") && a.get("seconds") != null;
		CliSession.ScriptWork work = playing ? null : HzMcpDebug.work(this, a);
		HzMcpDebug.Watch w = onScriptThread(() -> HzMcpDebug.forTool(this, name, a));
		try {
			if (playing) { w.arm(); return play(a, w::report); }
			CliSession.ScriptWork watchedWork = w.around(work);
			return run(a, () -> w.settle(s.runScript(watchedWork)), w::report);
		} finally { w.disarm(); }
	}

	private Reply play(Map<String, Object> a, java.util.function.Consumer<Map<String, Object>> also) throws ToolError { return play(a, also, null); }

	/** play, with a take made as it runs (make_recording: recorder; its outcome in also) */
	private Reply play(Map<String, Object> a, java.util.function.Consumer<Map<String, Object>> also, HzMcpRecorder recorder) throws ToolError {
		double secs = a.get("seconds") instanceof Number n ? n.doubleValue() : a.get("seconds") == null ? 1 : Double.NaN;
		if (!(secs > 0) || secs > 600) throw new ToolError("seconds: a number more than 0 and at most 600 (default 1)");
		boolean[] held = null;
		for (Object k : LspJson.list(a, "keys")) {
			if (held == null) held = new boolean[TUtil.KEYS_DOWN_CODES.length];
			int at;
			try { at = GameInput.key("keyHeld", new String[] {String.valueOf(k)}); }
			catch (xTalkException e) { throw new ToolError("keys: there is no key named " + k + " (left, right, up, down, space, return, escape, shift, a … z, 0 … 9)"); }
			if (at >= 0 && at < held.length) held[at] = true;
		}
		long[] frames = {0};
		long nanos = Math.round(secs * 1e9);
		HzMcpPlay hook = new HzMcpPlay(s.ui, pointer, p -> pointer = p, held);
		hook.inputs(LspJson.list(a, "inputs"), secs, (at, what) -> point(at, what, true)); // (a part of a card the play goes to by then)
		Map<String, Object> filmArgs = HzMcpPlay.filmArgs(a);
		if (filmArgs != null) hook.film = HzMcpPlay.film(filmArgs, secs, this::cardNow);
		hook.recorder = recorder;
		s.ui.heldKeys = held;
		s.playProgress = played -> progress(played / 1e9, secs, null);
		s.playHook = hook;
		List<byte[]> shots = new ArrayList<>();
		try {
			Reply r = run(a, () -> s.play(nanos, frames), m -> {
				m.put("seconds", secs);
				m.put("frames", frames[0]);
				if (GameLoop.paused()) m.put("gamePaused", true);
				hook.report(m);
				filmInto(m, hook.film, filmArgs, shots);
				if (also != null) also.accept(m);
			});
			for (byte[] png : shots) r.image(png);
			return r;
		} finally {
			hook.release();
			s.ui.heldKeys = null;
			s.playProgress = null;
			s.playHook = null;
		}
	}

	/**
	 * make_recording: play with a take made as it runs (HzMcpRecorder), written to a new .hzreplay beside the stack (or where
	 * file says): what read_recording reads, and what the user opens in HyperZebra (Record & Replay ▸ Open Recording…)
	 */
	private Reply makeRecording(Map<String, Object> a) throws ToolError {
		String path = need(a, "file");
		File target = new File(path);
		if (!target.isAbsolute()) {
			if (original == null) throw new ToolError("file: a whole path here (the stack has no folder)");
			target = new File(original.getAbsoluteFile().getParentFile(), path);
		}
		target = target.getAbsoluteFile();
		if (!target.getName().toLowerCase(Locale.ROOT).endsWith(".hzreplay")) throw new ToolError("file: a .hzreplay file (a recording)");
		if (target.exists()) throw new ToolError("file: " + target.getPath() + " is there already: nothing is written over");
		if (StackBundle.inWorkBase(canonical(target)))
			throw new ToolError(target.getPath() + " is in HyperZebra's working folders (Open Stacks): never written to from here");
		double secs = a.get("seconds") instanceof Number n ? n.doubleValue() : a.get("seconds") == null ? 5 : Double.NaN;
		if (!(secs > 0) || secs > 120) throw new ToolError("seconds: more than 0 and at most 120 (default 5): a frame every 32 ms of them is kept");
		Map<String, Object> b = new LinkedHashMap<>(a);
		b.put("seconds", secs);
		boolean trace = bool(a, "trace", true), wantCheckpoints = bool(a, "checkpoints", true);
		File file = target;
		HzMcpRecorder rec = onScriptThread(() -> {
			boolean allowed = wantCheckpoints && stack.file != null && !stack.cantPeek && !stack.getPrivateAccess() && !StackSeal.sealsXml(stack)
				&& (original.getName().toLowerCase(Locale.ROOT).endsWith(".hzb") || CardRecording.allowsCheckpoints(stack));
			try {
				return new HzMcpRecorder(s, stack, HzMcpRecording.sourceOf(original), trace, allowed, () -> {
					java.util.function.LongSupplier c = s.ui.playClock;
					return c == null ? 0 : c.getAsLong();
				});
			} catch (IOException e) {
				throw new ToolError("The recording could not start: " + e.getMessage() + " (the card is " + stack.width + "×" + stack.height + ")");
			}
		});
		boolean[] done = {false};
		try {
			return play(b, m -> {
				Map<String, Object> r = new LinkedHashMap<>();
				long played = rec.endedAt >= 0 ? rec.endedAt : Math.round(secs * 1e9);
				try {
					done[0] = true;
					if (!rec.finish(played, file)) { m.put("recordingError", "No frame was kept: nothing was written"); return; }
					r.put("file", file.getPath());
					r.put("seconds", Math.round(played / 1e6) / 1000.0);
					r.put("frames", rec.frames);
					r.put("checkpoints", rec.checkpointsTaken);
					if (!rec.checkpointsAllowed()) r.put("checkpointsNote", wantCheckpoints
						? "no checkpoints: the stack is protected (private, can't peek, sealed) or not a .hzb, so nothing can go on from the take"
						: "no checkpoints (checkpoints: false)");
					r.put("trace", trace);
					r.put("bytes", file.length());
					if (!rec.problems.isEmpty()) r.put("problems", rec.problems);
					r.put("note", "read_recording {file} reads it (summary, messages, errors, frame at_ms)"
						+ (rec.checkpointsTaken > 0 ? "; resume_recording goes on from one of its checkpoints" : "")
						+ ". The user opens it in HyperZebra with Record & Replay ▸ Open Recording… to watch it"
						+ (rec.checkpointsTaken > 0 ? " and play on from a place in it" : "") + ". No sound is in it: sounds lists what was heard.");
					m.put("recording", r);
				} catch (IOException e) {
					m.put("recordingError", "The recording could not be written: " + e.getMessage());
				}
			}, rec);
		} finally {
			if (!done[0]) rec.discard();
		}
	}

	/** What the run made heard (play, beep, speak, stops: CliUiHost.heard), in its reply: an assistant cannot listen */
	private void sounds(Map<String, Object> m) {
		List<Map<String, Object>> heard;
		synchronized (s.ui.heard) { heard = new ArrayList<>(s.ui.heard); }
		if (heard.isEmpty()) return;
		m.put("sounds", heard);
		if (s.ui.heardDropped > 0) m.put("soundsLeftOut", s.ui.heardDropped);
		for (Map<String, Object> e : heard) if (Boolean.TRUE.equals(e.get("notFound"))) {
			m.put("soundNote", "notFound: the stack has no sound of that name (nor do the stacks it uses): in HyperZebra nothing is heard and "
				+ "the result is \"Couldn't load sound\" (list_media type sound lists the stack's own; import_media as sound adds one)");
			break;
		}
	}

	/** The folder of the stack in front (the app's while attached, else the one open here), or null */
	private File stacksFolder() {
		if (attached) {
			try {
				Reply got = liveTool("front_stack", new LinkedHashMap<>());
				Object st = got.error ? null : asMap(LspJson.parse(LspJson.str(got.content.get(0), "text"))).get("stack");
				String path = st instanceof Map ? LspJson.str(st, "path") : null;
				return path == null ? null : new File(path).getAbsoluteFile().getParentFile();
			} catch (ToolError | RuntimeException e) { return null; }
		}
		return original == null ? null : original.getAbsoluteFile().getParentFile();
	}

	/** A tool while a debug run waits: the debugger's, or one that only looks (done on this thread: the run waits) */
	private Reply pausedTool(HzMcpPause p, String name, Map<String, Object> a) throws ToolError, IOException {
		switch (name) {
			case "debug_start": throw new ToolError("A debug run is waiting at " + p.where() + ": debug_stop it first");
			case "debug_step": {
				String how = str(a, "how");
				HzMcpPause.How h;
				try { h = how == null || how.isBlank() ? HzMcpPause.How.OVER : HzMcpPause.How.valueOf(how.trim().toUpperCase(Locale.ROOT)); }
				catch (IllegalArgumentException e) { throw new ToolError("how: over (the default), into, out or continue"); }
				return debugReply(p, p.step(h, () -> cancelledNow));
			}
			case "debug_evaluate": return p.evaluate(a);
			case "debug_stop": return debugReply(p, p.stop());
			default:
				debugging = null; // (only for this look: onScriptThread does it on this thread, as the run waits)
				pausedLook = p;
				try { return tool(name, a); }
				finally { pausedLook = null; debugging = p; }
		}
	}
	/** The paused run while a look is done for a tool (onScriptThread runs it here) */
	private volatile HzMcpPause pausedLook;

	/** The pause, or the run's reply when it ended (then no run waits) */
	private Reply debugReply(HzMcpPause p, Reply r) {
		if (p.ended()) debugging = null;
		return r;
	}

	/** The card now, as screenshot draws it (play's film: on the script thread, between messages) */
	private java.awt.image.BufferedImage cardNow(int scale) {
		OStack st = HZ.stack();
		if (st == null) return null;
		long t0 = System.nanoTime();
		try { return HzMcpPlay.render(st, scale); }
		finally { Platform.get().takeBack(System.nanoTime() - t0); } // (the stack's clock does not move while its frame is drawn)
	}

	/** The film's frames into the reply (m: their times and cards, a GIF written; images: the pictures) */
	private void filmInto(Map<String, Object> m, HzMcpPlay.Film film, Map<String, Object> filmArgs, List<byte[]> images) {
		if (film == null) return;
		try { images.addAll(HzMcpPlay.filmReply(m, film, filmArgs, original == null ? null : original.getAbsoluteFile().getParentFile())); }
		catch (ToolError e) { m.put("filmError", e.getMessage()); }
	}

	/** "x,y" as numbers */
	private static int[] parsePoint(String xy) {
		String[] p = xy.split(",");
		return new int[] {Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())};
	}

	/** A run's first work when the pointer is on the card: it goes to the point first (mouseLeave, mouseEnter), as a real
	 *  pointer gets to what it clicks */
	private CliSession.ScriptWork pointerTo(int[] at) {
		return memData -> {
			HzMcpPlay.Pointer p = pointer;
			if (p == null) return "";
			p.x = at[0];
			p.y = at[1];
			HeadlessPointer.pointerAt(p.x, p.y);
			new HzMcpPlay(s.ui, p, q -> { }, null).track(0);
			return "";
		};
	}
	private void pointerReport(Map<String, Object> m) {
		HzMcpPlay.Pointer p = pointer;
		if (p == null) return;
		Map<String, Object> pm = new LinkedHashMap<>();
		pm.put("at", List.of(p.x, p.y));
		OStack st = HZ.stack();
		if (p.within != null && st != null && HzMcpPlay.onCard(p.within, st.curCard)) pm.put("over", HzMcpPlay.named(p.within));
		m.put("pointer", pm);
	}

	/**
	 * hover: the pointer moves to a point or part over seconds (from where it is, or from), then stays there: mouseLeave and
	 * mouseEnter as the part under it changes, mouseWithin to it with each idle, the stack running on its clock as in play.
	 */
	private Reply hover(Map<String, Object> a) throws ToolError {
		if (a.get("to") == null) throw new ToolError("hover needs to: a point [x, y] or an object");
		int[] to = point(a.get("to"), "to");
		double over = a.get("seconds") instanceof Number n ? n.doubleValue() : 0.3;
		double stay = a.get("stay") instanceof Number n ? n.doubleValue() : 0.5;
		if (!(over >= 0) || over > 60) throw new ToolError("seconds: the time the move takes, 0 to 60 (default 0.3)");
		if (!(stay >= 0) || stay > 600) throw new ToolError("stay: the seconds the pointer stays there, 0 to 600 (default 0.5)");
		if (a.get("from") != null) {
			int[] from = point(a.get("from"), "from");
			if (pointer == null) pointer = new HzMcpPlay.Pointer();
			pointer.x = from[0];
			pointer.y = from[1];
		}
		double secs = Math.max(over + stay, 1 / 60.0);
		long nanos = Math.round(secs * 1e9);
		HzMcpPlay hook = new HzMcpPlay(s.ui, pointer, p -> pointer = p, null);
		hook.moveAtStart(to, over);
		Map<String, Object> filmArgs = HzMcpPlay.filmArgs(a);
		if (filmArgs != null) hook.film = HzMcpPlay.film(filmArgs, secs, this::cardNow);
		long[] frames = {0};
		s.playHook = hook;
		List<byte[]> shots = new ArrayList<>();
		try {
			Reply r = run(a, () -> s.play(nanos, frames), m -> {
				m.put("seconds", Math.round(secs * 1000) / 1000.0);
				hook.report(m);
				filmInto(m, hook.film, filmArgs, shots);
			});
			for (byte[] png : shots) r.image(png);
			return r;
		} finally { s.playHook = null; }
	}

	/**
	 * wait_for_user (attached): waits until the user does something in HyperZebra (another stack, card or tool, a part or
	 * text selected, the Script Editor's tab or line, a script typed, an edit, a script error), at most seconds; what
	 * changed and what the user has now (get_user_focus). Looked at twice a second over the live link.
	 */
	private Reply waitForUser(Map<String, Object> a) throws ToolError {
		if (!attached) throw new ToolError("wait_for_user waits for the user in HyperZebra: attach_app first");
		double secs = a.get("seconds") instanceof Number n ? n.doubleValue() : 60;
		if (!(secs > 0) || secs > 600) throw new ToolError("seconds: more than 0 and at most 600 (default 60)");
		java.util.Set<String> want = new java.util.LinkedHashSet<>();
		for (Object w : LspJson.list(a, "for")) {
			String k = String.valueOf(w);
			if (!WAIT_KINDS.contains(k)) throw new ToolError("for: " + k + " is not one of " + String.join(", ", WAIT_KINDS));
			want.add(k);
		}
		if (want.isEmpty()) want.addAll(WAIT_KINDS);
		Map<String, Object> first = focus(), now = first;
		long start = System.nanoTime(), end = start + Math.round(secs * 1e9);
		List<String> changed = List.of();
		while (System.nanoTime() < end) {
			try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
			if (cancelledNow) break;
			progress((System.nanoTime() - start) / 1e9, secs, "waiting for the user");
			now = focus();
			changed = changes(first, now, want);
			if (!changed.isEmpty()) break;
		}
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("changed", changed);
		m.put("waitedSeconds", Math.round((System.nanoTime() - start) / 1e7) / 100.0);
		if (changed.isEmpty()) m.put("note", cancelledNow ? "Cancelled" : "Nothing the user did changed what was waited for in the time");
		if (changed.contains("error")) {
			Reply errs = liveTool("get_app_errors", LspJson.obj("since", first.get("appErrors")));
			if (!errs.error) m.put("errors", asMap(LspJson.parse(lastText(errs))).get("errors"));
		}
		m.put("focus", now);
		return new Reply().json(m);
	}

	static final List<String> WAIT_KINDS = List.of("stack", "card", "tool", "selection", "scriptEditor", "script", "edit", "error");

	private Map<String, Object> focus() throws ToolError {
		Reply r = liveTool("get_user_focus", new LinkedHashMap<>());
		if (r.error) throw new ToolError(lastText(r));
		return asMap(LspJson.parse(lastText(r)));
	}

	private static String lastText(Reply r) {
		String t = "";
		for (Object c : r.content) if ("text".equals(LspJson.str(c, "type"))) t = LspJson.str(c, "text");
		return t;
	}

	/** What differs between two looks at the user's focus, among the kinds wanted */
	static List<String> changes(Map<String, Object> was, Map<String, Object> now, java.util.Set<String> want) {
		List<String> out = new ArrayList<>();
		Map<String, Object> e0 = asMap(was.get("scriptEditor")), e1 = asMap(now.get("scriptEditor"));
		check(out, want, "stack", was.get("path"), now.get("path"));
		check(out, want, "card", asMap(was.get("card")).get("id"), asMap(now.get("card")).get("id"));
		check(out, want, "tool", was.get("tool"), now.get("tool"));
		check(out, want, "selection", List.of(String.valueOf(was.get("selectedPart")), String.valueOf(was.get("typingIn"))),
			List.of(String.valueOf(now.get("selectedPart")), String.valueOf(now.get("typingIn"))));
		check(out, want, "scriptEditor", List.of(String.valueOf(e0.get("object")), String.valueOf(e0.get("line"))),
			List.of(String.valueOf(e1.get("object")), String.valueOf(e1.get("line"))));
		check(out, want, "script", List.of(String.valueOf(e0.get("textMark")), String.valueOf(e0.get("unsaved"))),
			List.of(String.valueOf(e1.get("textMark")), String.valueOf(e1.get("unsaved"))));
		check(out, want, "edit", was.get("editMark"), now.get("editMark"));
		check(out, want, "error", was.get("appErrors"), now.get("appErrors"));
		return out;
	}
	private static void check(List<String> out, java.util.Set<String> want, String kind, Object a, Object b) {
		if (want.contains(kind) && !java.util.Objects.equals(a, b)) out.add(kind);
	}

	/** touch: a phone's fingers (and the touch controls) on the stack's clock, as play runs it (HzMcpTouch, HeadlessTouch) */
	private Reply touch(Map<String, Object> a) throws ToolError {
		String kind = HzMcpTouch.kind(a);
		int[] size = onScriptThread(() -> new int[] {stack.width, stack.height});
		HeadlessTouch.Gesture g = HzMcpTouch.gesture(a, kind, this::point, size[0], size[1]);
		long nanos = HzMcpTouch.runNanos(a, g);
		double secs = nanos / 1e9;
		long[] frames = {0};
		s.playProgress = played -> progress(played / 1e9, secs, null);
		Map<String, Object> filmArgs = HzMcpPlay.filmArgs(a);
		HzMcpPlay.Film film = filmArgs == null ? null : HzMcpPlay.film(filmArgs, secs, this::cardNow);
		if (film != null) {
			// (the fingers are the pointer here: only the film)
			HzMcpPlay hook = new HzMcpPlay(s.ui, null, p -> { }, null);
			hook.film = film;
			s.playHook = hook;
		}
		List<byte[]> shots = new ArrayList<>();
		HeadlessTouch.begin(g);
		try {
			Reply r = run(a, () -> s.play(nanos, frames), m -> {
				m.put("seconds", Math.round(secs * 1000) / 1000.0);
				m.put("frames", frames[0]);
				OStack now = HZ.stack();
				HzMcpTouch.describe(m, kind, g, TTalk.spritesOn(), now == null ? List.of() : TouchInput.controlsOf(now.curCard));
				if (GameLoop.paused()) m.put("gamePaused", true);
				filmInto(m, film, filmArgs, shots);
			});
			for (byte[] png : shots) r.image(png);
			return r;
		} finally {
			HeadlessTouch.end();
			s.playProgress = null;
			s.playHook = null;
		}
	}

	private Reply run(Map<String, Object> a, java.util.function.Supplier<CliSession.Outcome> runner, java.util.function.Consumer<Map<String, Object>> more) {
		List<String> output = new ArrayList<>();
		s.ui.reset();
		replies(a, s.ui.replies);
		s.ui.output = output::add;
		long keep = s.timeoutMillis;
		if (a.get("timeout") instanceof Number) s.timeoutMillis = Math.round(((Number) a.get("timeout")).doubleValue() * 1000);
		List<TalkWarnings.Warning> warned = java.util.Collections.synchronizedList(new ArrayList<>());
		TalkWarnings.listener = (w, first) -> HzCli.collect(warned, w);
		CliSession.Outcome o;
		try { o = runner.get(); }
		finally { s.timeoutMillis = keep; s.ui.output = text -> {}; TalkWarnings.listener = null; }
		Map<String, Object> m = runResult(o, more, output, warned, s.ui.dialogs, HZ.stack());
		sounds(m);
		Reply r = new Reply().json(m);
		r.error = !o.ok();
		if (bool(a, "screenshot", false)) {
			try { r.image(screenshot(Math.max(1, Math.min(4, num(a, "scale", 1))))); }
			catch (ToolError e) { r.text(e.getMessage()); }
		}
		return r;
	}

	/** run_handler's run: the message sent to the target (default the current card) up the message path, or the function
	 *  called; the result. On the script thread (the live link's in the app too: LiveLinkTools). */
	CliSession.ScriptWork handlerWork(Map<String, Object> a) throws ToolError {
		String message = need(a, "message");
		String target = str(a, "target");
		boolean function = bool(a, "function", false);
		List<String> params = new ArrayList<>();
		for (Object v : LspJson.list(a, "args")) params.add(v == null ? "" : v instanceof Double || v instanceof Long ? LspJson.write(v) : v.toString());
		return memData -> {
			OObject receiver = target == null || target.isBlank() ? stack.curCard : objectOfOrThrow(target, memData);
			String[] ps = params.toArray(new String[0]);
			TTalk.messageReachedSystem = false;
			Result r = function
				? TTalk.talk.callFunction(message, ps, receiver, receiver, memData)
				: TTalk.talk.ReceiveMessage(message, ps, receiver, receiver, memData);
			if (!function && TTalk.messageReachedSystem && !HzCli.hasHandler(receiver, message))
				throw new xTalkException("No handler took the message {0}", message);
			return r == null || r.theResult == null ? "" : r.theResult;
		};
	}

	/** evaluate's run: the expression's value on the current card, a list or a table as text */
	CliSession.ScriptWork evaluateWork(Map<String, Object> a) throws ToolError {
		String expr = need(a, "expression");
		// evaluated as an expression, its globals seen without global as in the message box (the message box's own way -
		// TTalk.messageBoxValue - sends the line as a message first: "gScore + 1" failed there, "Missing value to the
		// left of +", and a first word that is a handler's name ran it)
		return memData -> {
			MemoryData box = CliSession.newMemory();
			box.allGlobal = true;
			OObject cd = HZ.stack() == null ? stack.curCard : HZ.stack().curCard;
			String v = TTalk.evaluateValueText(expr.trim(), box, cd, cd);
			if (v == null) return "";
			try { return TalkCollection.display(v); } catch (xTalkException notCollection) { return v; }
		};
	}

	/** The replies a run's answer/ask dialogs take (its "replies": a button name, or {button, text}), into replies */
	static void replies(Map<String, Object> a, java.util.Collection<String[]> replies) {
		for (Object r : LspJson.list(a, "replies")) {
			if (r instanceof String) replies.add(new String[] {(String) r, null});
			else if (r instanceof Map) replies.add(new String[] {LspJson.str(r, "button"), LspJson.str(r, "text")});
		}
	}

	/** What a run gave, as run_handler, evaluate, run_script … say it (the live link's runs in the app too: LiveRun): its value,
	 *  the message box's lines, the warnings, the dialogs, the stack it ended in (now), the card, the error */
	Map<String, Object> runResult(CliSession.Outcome o, java.util.function.Consumer<Map<String, Object>> more, List<String> output,
			List<TalkWarnings.Warning> warned, List<String> dialogs, OStack now) {
		Map<String, Object> m = LspJson.obj("ok", o.ok(), "value", o.value);
		if (o.cancelled) m.put("cancelled", true);
		if (more != null) more.accept(m);
		if (!output.isEmpty()) m.put("messageBox", new ArrayList<>(output));
		if (!warned.isEmpty()) m.put("warnings", warningsJson(warned));
		if (!dialogs.isEmpty()) m.put("dialogs", new ArrayList<>(dialogs));
		StackState was = cur;
		if (!attached && now == HZ.stack()) follow();
		if (now != null && (attached || home == null ? now != stack : was != cur || !home())) m.put("stackNow", now.name);
		if (!attached) awayNote(m);
		if (stack != null && stack.curCard != null) m.put("card", cardHead(stack.curCard));
		if (!o.ok()) m.put("error", errorJson(o));
		return m;
	}

	/** What the run's scripts did that is most likely a mistake (TalkWarnings): the text, where, and how many times */
	private List<Object> warningsJson(List<TalkWarnings.Warning> warned) {
		List<Object> list = new ArrayList<>();
		synchronized (warned) {
			for (TalkWarnings.Warning w : warned) {
				Map<String, Object> j = LspJson.obj("message", w.english(), "kind", w.kind, "at", HzCli.warningPlace(w));
				if (w.object != null) { String k = key(w.object); if (k != null) j.put("key", k); }
				if (w.line >= 0) j.put("line", w.line + 1);
				if (w.count > 1) j.put("count", w.count);
				list.add(j);
			}
		}
		return list;
	}

	private Map<String, Object> errorJson(CliSession.Outcome o) {
		CliSession.ScriptError e = o.error;
		Map<String, Object> m = LspJson.obj("message", e == null ? "" : e.message);
		if (e == null) return m;
		if (e.object != null) { m.put("object", CliSession.describe(e.object)); String k = key(e.object); if (k != null) m.put("key", k); }
		if (e.line >= 0) m.put("line", e.line + 1);
		if (!e.statement.isEmpty()) m.put("statement", e.statement);
		if (e.timedOut) m.put("timedOut", true);
		List<Object> frames = new ArrayList<>();
		for (int i = e.frames.size() - 1; i >= 0; i--) {
			Object[] f = e.frames.get(i);
			OObject code = (OObject) f[1];
			frames.add(HzCli.handlerName(f) + " (" + CliSession.place(code, (Integer) f[3]) + ")");
		}
		if (!frames.isEmpty()) m.put("handlers", frames);
		m.put("text", HzCli.describeError(e, null));
		return m;
	}

	/** The card as the player shows it, as PNG */
	private byte[] screenshot(int scale) throws ToolError {
		byte[][] png = {null};
		onScriptThread(() -> {
			int w = Math.max(1, stack.width), h = Math.max(1, stack.height);
			java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			SwingMediaGfx g = new SwingMediaGfx(img);
			try { CardRenderer.screen(g, stack); } finally { g.dispose(); }
			if (scale > 1) {
				java.awt.image.BufferedImage big = new java.awt.image.BufferedImage(w * scale, h * scale, java.awt.image.BufferedImage.TYPE_INT_ARGB);
				java.awt.Graphics2D g2 = big.createGraphics();
				g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
				g2.drawImage(img, 0, 0, w * scale, h * scale, null);
				g2.dispose();
				img = big;
			}
			java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
			try { javax.imageio.ImageIO.write(img, "png", out); } catch (IOException e) { throw new ToolError("Could not make the PNG: " + e.getMessage()); }
			png[0] = out.toByteArray();
			return null;
		});
		return png[0];
	}

	// ------------------------------------------------------------------------------------------------ saving

	/** The changed scripts into the stack's own file (nothing else of the working copy), each change kept in its history; with
	 *  content, first the cards, parts and properties the authoring tools changed, done again on the stack as the file has it */
	private Map<String, Object> saveScripts(boolean content) throws ToolError, IOException {
		boolean changes = content && !authoring.ops.isEmpty();
		if (edited.isEmpty() && editedShaders.isEmpty() && !changes) {
			Map<String, Object> m = LspJson.obj("saved", 0, "path", original.getPath(), "note", "No script was changed, nor any shader"
				+ (content ? ", card, part or property" : "") + ", since the stack was opened or saved.");
			if (!authoring.ops.isEmpty()) m.put("unsavedChanges", authoring.ops.size() + " changes of cards, parts, properties or the 3D space (save_stack mode \"changes\" writes them)");
			return m;
		}
		File backup = changes ? backUp() : null;
		// an old .hzb folder is written as it is; a stack file and a text-form folder through their working folder
		boolean direct = original.isDirectory() && !StackBundle.isTextForm(original);
		File folder = direct ? original : StackBundle.open(original);
		List<Object> written = new ArrayList<>(), missing = new ArrayList<>();
		String[] failure = {null};
		OStack keep = HZ.stack();
		try {
			onScriptThread(() -> {
				OStack t = new OStack(null);
				t.rsrc = new Rsrc(t);
				HZ.setStack(t);
				boolean opened = HeadlessStacks.openAsFiled(t, folder.getPath()); // (not as the session kept it)
				synchronized (TTalk.messageList) { TTalk.messageList.clear(); }
				if (!opened) throw new ToolError("Could not open " + original + " to write the scripts into it");
				t.path = new File(direct ? original : folder, "_stack.xml").getPath();
				if (changes) authoring.replay(t, false); // (one that cannot be done: nothing is written)
				ScriptHistory.beginBatch();
				try {
					for (Map.Entry<String, String> e : edited.entrySet()) {
						OObject o = byKey(t, e.getKey());
						if (o == null) { missing.add(e.getKey()); continue; }
						String was = scriptText(o);
						ScriptHistory.recordSave(t, o, was, e.getValue());
						if (o instanceof OPanel) ((OPanel) o).setScript(e.getValue()); else o.setScript(e.getValue());
						written.add(e.getKey());
					}
				} finally { ScriptHistory.endBatch(); }
				putShaders(t);
				t.userEdited = true;
				t.changed = true;
				XMLwrite w = XMLwrite.withoutAutosave(t);
				if (t.tooNew != null) failure[0] = t.tooNew;
				else if (!w.saveStackNow()) failure[0] = w.lastError == null ? "the stack could not be written" : w.lastError;
				return null;
			});
		} finally {
			HZ.setStack(keep);
		}
		if (failure[0] != null) throw new ToolError("Not saved: " + failure[0]);
		for (Object k : written) { edited.remove(k); before.remove(k); }
		List<Object> shaders = new ArrayList<Object>(editedShaders.keySet());
		editedShaders.clear();
		List<Object> done = new ArrayList<>();
		if (changes) { for (HzMcpAuthoring.Op op : authoring.ops) done.add(op.what()); authoring.ops.clear(); }
		Map<String, Object> m = LspJson.obj("saved", written.size(), "scripts", written, "path", original.getPath(),
			"note", (changes ? "The changes the tools made and the scripts" : "Only the scripts") + (shaders.isEmpty() ? "" : " and the stack's shaders")
				+ " were written (not what runs changed); the replaced code is in the Script Editor's history (変更と履歴).");
		if (changes) m.put("changes", done);
		if (backup != null) m.put("backup", backup.getPath());
		if (!shaders.isEmpty()) m.put("shaders", shaders);
		if (!missing.isEmpty()) m.put("notFound", missing);
		if (!authoring.ops.isEmpty()) m.put("unsavedChanges", authoring.ops.size() + " changes of cards, parts, properties or the 3D space (save_stack mode \"changes\" writes them)");
		return m;
	}

	/** A copy of the stack's file in HyperZebra's Stack Backups, once per opened stack, before its cards and parts are first
	 *  written (a script change is kept in the Script Editor's history instead); null when already kept */
	private File backUp() throws ToolError {
		if (backedUp) return null;
		try {
			File kept = StackBackup.keepForAssistant(original, "hz mcp");
			backedUp = true;
			return kept;
		} catch (IOException | RuntimeException e) {
			throw new ToolError("Not saved: could not keep a copy of the stack in Stack Backups first (" + e.getMessage() + ")");
		}
	}

	/** The working copy as it is now (scripts, field contents, the card shown…) over the stack's own file */
	private Map<String, Object> saveAll() throws ToolError, IOException {
		File backup = backUp();
		String[] failure = {null};
		onScriptThread(() -> {
			XMLwrite w = XMLwrite.withoutAutosave(stack);
			stack.userEdited = true;
			if (stack.tooNew != null) failure[0] = stack.tooNew;
			else if (!w.saveStackNow()) failure[0] = w.lastError == null ? "the working copy could not be written" : w.lastError;
			return null;
		});
		if (failure[0] != null) throw new ToolError("Not saved: " + failure[0]);
		File folder = stack.file.getParentFile();
		if (StackBundle.isTextForm(original)) StackBundle.writeTextForm(folder, original);
		else if (original.isDirectory()) CliSession.copyTree(folder.toPath(), original.toPath());
		else StackBundle.packFolder(folder, original);
		// the code this save replaced, kept in the Script Editor's history of the user's stack (as saveScripts does)
		onScriptThreadQuietly(() -> {
			OStack filed = new OStack(null);
			filed.path = original.getPath();
			ScriptHistory.beginBatch();
			try {
				for (String k : edited.keySet()) {
					OObject o = byKey(stack, k);
					if (o != null) ScriptHistory.recordSave(filed, o, before.getOrDefault(k, ""), scriptText(o));
				}
			} finally { ScriptHistory.endBatch(); }
			return null;
		});
		int n = edited.size();
		edited.clear();
		before.clear();
		editedShaders.clear();
		int changes = authoring.ops.size();
		authoring.ops.clear();
		onScriptThreadQuietly(() -> { authoring.know(stack); return null; }); // (the file now holds what the runs made too)
		Map<String, Object> m = LspJson.obj("saved", "all", "scripts", n, "changes", changes, "path", original.getPath(),
			"note", "The whole working copy was written: scripts, the tools' changes and what the runs changed (field text, the current card).");
		if (backup != null) m.put("backup", backup.getPath());
		return m;
	}

	/** The shaders set_shader3d changed (made, made again, given up) put into that stack */
	private void putShaders(OStack into) {
		for (Map.Entry<String, String> e : editedShaders.entrySet()) putShader(into, e.getKey(), e.getValue());
	}
	/** One shader put into a stack as set_shader3d left it (null: given up) */
	private void putShader(OStack into, String name, String text) {
		try {
			if (text == null) { StackShaders3D own = StackShaders3D.peek(into); if (own != null) own.remove(name); }
			else StackShaders3D.of(into).define(name, text);
			into.changed = true;
		} catch (ShaderText3D.Error x) { if (s != null) s.err.println("hz mcp: the shader " + name + ": " + x.getMessage()); }
	}

	// ------------------------------------------------------------------------------------------------ helpers

	interface Work<T> { T run() throws ToolError; }

	/** Work on the script thread (where the stack's objects are touched), its value; a ToolError it throws comes back here */
	private <T> T onScriptThread(Work<T> w) throws ToolError {
		HzMcpPause paused = pausedLook;
		if (paused != null && paused.paused()) return w.run(); // (a look while a debug run waits on its thread: done here)
		Object[] value = {null};
		ToolError[] err = {null};
		CliSession.Outcome o = s.runScript(memData -> {
			try { value[0] = w.run(); } catch (ToolError e) { err[0] = e; }
			return "";
		});
		if (err[0] != null) throw err[0];
		if (o.error != null && o.error.message != null && o.error.message.startsWith("HyperZebra failed")) throw new ToolError(o.error.message);
		@SuppressWarnings("unchecked") T t = (T) value[0];
		return t;
	}

	private void onScriptThreadQuietly(Work<Object> w) {
		try { onScriptThread(w); } catch (ToolError e) { s.err.println("hz mcp: " + e.getMessage()); }
	}

	static String str(Map<String, Object> a, String k) { Object v = a.get(k); return v == null ? null : v instanceof String ? (String) v : LspJson.write(v); }
	static String need(Map<String, Object> a, String k) throws ToolError {
		String v = str(a, k);
		if (v == null || v.isBlank()) throw new ToolError("The argument \"" + k + "\" is needed");
		return v;
	}
	/** A text argument that may be spaces or returns only (typed, looked for) */
	static String needText(Map<String, Object> a, String k) throws ToolError {
		String v = str(a, k);
		if (v == null || v.isEmpty()) throw new ToolError("The argument \"" + k + "\" is needed");
		return v;
	}
	static boolean bool(Map<String, Object> a, String k, boolean otherwise) {
		Object v = a.get(k);
		if (v instanceof Boolean) return (Boolean) v;
		if (v instanceof String) return ((String) v).equalsIgnoreCase("true");
		return otherwise;
	}
	static int num(Map<String, Object> a, String k, int otherwise) {
		Object v = a.get(k);
		if (v instanceof Number) return ((Number) v).intValue();
		if (v instanceof String) try { return Integer.parseInt(((String) v).trim()); } catch (NumberFormatException e) { return otherwise; }
		return otherwise;
	}
}
