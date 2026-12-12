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
 *   hz mcp [<stack>] [--timeout <s>] [--real-time] [--lang <tag>] [--quiet]
 *
 * JSON-RPC 2.0, one message per line on standard input and output (the MCP "stdio" transport). It runs the command line's
 * headless core (CliSession: no windows, the browser player's HyperTalk), on a working copy of the stack: what scripts do
 * while they run (fields filled, cards gone to) stays in the copy. The scripts the assistant changes are written to the
 * stack's own file only by save_stack, which by default writes those scripts and nothing else, and keeps what they
 * replaced in the Script Editor's history (Script Editor ▸ 変更と履歴), so a change can be taken back there.
 *
 * Objects are named by a key that stays when they are renamed ("stack", "card:3001", "bg:2305", "card:3001:button:2",
 * "bg:2305:field:1", "behavior:5") or by any HyperTalk reference the stack understands ('card button "OK" of card 2').
 */
final class HzMcp {
	static final String[] PROTOCOLS = {"2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"};

	private final CliSession s;
	/** The stack as the user named it (its .hzb file or folder), the working copy, the stack opened from the copy */
	private File original, copy;
	private OStack stack;
	private boolean startUpRan;
	/** The scripts changed by set_script/edit_script since the stack was opened or saved, by key */
	private final LinkedHashMap<String, String> edited = new LinkedHashMap<>();
	/** What those scripts were when the stack was opened (or last saved) */
	private final LinkedHashMap<String, String> before = new LinkedHashMap<>();
	/** the stack's shaders changed by set_shader3d and not saved: name → text (null: given up), put in again on reset */
	private final LinkedHashMap<String, String> editedShaders = new LinkedHashMap<>();

	private HzMcp(CliSession s) { this.s = s; }

	static int main(String[] a) throws Exception {
		String stackPath = null, lang = "en";
		boolean realTime = false, quiet = false;
		long timeout = 30_000;
		for (int i = 0; i < a.length; i++) {
			String o = a[i];
			try {
				switch (o) {
					case "--timeout": timeout = Math.round(Double.parseDouble(a[++i]) * 1000); break;
					case "--real-time": realTime = true; break;
					case "--lang": lang = a[++i]; break;
					case "--quiet": case "-q": quiet = true; break;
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
		if (stackPath != null) {
			try { server.openStack(new File(stackPath), true); }
			catch (IOException e) { s.err.println("hz mcp: " + e.getMessage()); }
		}
		for (String line; (line = in.readLine()) != null; ) {
			if (line.isBlank()) continue;
			String reply;
			try { reply = server.handle(line); }
			catch (RuntimeException e) {
				e.printStackTrace(s.err);
				reply = LspJson.write(error(null, -32603, "Internal error: " + e));
			}
			if (reply != null) synchronized (s.out) { s.out.println(reply); s.out.flush(); }
		}
		return HzCli.OK;
	}

	// ------------------------------------------------------------------------------------------------ JSON-RPC

	/** One message in; the reply's text, or null for a notification */
	String handle(String line) {
		Object msg;
		try { msg = LspJson.parse(line); }
		catch (RuntimeException e) { return LspJson.write(error(null, -32700, "Parse error: " + e.getMessage())); }
		if (!(msg instanceof Map)) return LspJson.write(error(null, -32600, "Invalid request"));
		@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) msg;
		String method = LspJson.str(m, "method");
		Object id = m.get("id");
		if (method == null) return null; // a response to us: we ask nothing
		Map<String, Object> params = LspJson.map(m, "params");
		boolean notification = !m.containsKey("id");
		Map<String, Object> result;
		switch (method) {
			case "initialize": result = initialize(params); break;
			case "ping": result = new LinkedHashMap<>(); break;
			case "tools/list": result = LspJson.obj("tools", HzMcpTools.list()); break;
			case "tools/call": result = callTool(LspJson.str(params, "name"), LspJson.map(params, "arguments")); break;
			case "resources/list": result = LspJson.obj("resources", new ArrayList<>()); break;
			case "prompts/list": result = LspJson.obj("prompts", new ArrayList<>()); break;
			default:
				if (notification) return null; // notifications/initialized, notifications/cancelled …
				return LspJson.write(error(id, -32601, "Method not found: " + method));
		}
		if (notification) return null;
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
		String asked = LspJson.str(params, "protocolVersion");
		String version = PROTOCOLS[0];
		for (String p : PROTOCOLS) if (p.equals(asked)) version = p;
		return LspJson.obj(
			"protocolVersion", version,
			"capabilities", LspJson.obj("tools", LspJson.obj("listChanged", false)),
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

	/** A mistake the assistant can put right (no stack open, no such object): its text is the tool's error */
	static final class ToolError extends Exception {
		ToolError(String message) { super(message); }
	}

	private Map<String, Object> callTool(String name, Map<String, Object> args) {
		if (args == null) args = new LinkedHashMap<>();
		Reply r;
		try {
			r = tool(name == null ? "" : name, args);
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
		}
		return r.toMap();
	}

	private Reply tool(String name, Map<String, Object> a) throws ToolError, IOException {
		switch (name) {
			case "open_stack": {
				String path = need(a, "path");
				if ((!edited.isEmpty() || !editedShaders.isEmpty()) && !bool(a, "discard_unsaved", false))
					throw new ToolError("The open stack has " + edited.size() + " changed script(s)" + (editedShaders.isEmpty() ? "" : " and " + editedShaders.size() + " changed shader(s)")
						+ " not saved: call save_stack first, or open_stack again with discard_unsaved: true");
				String password = str(a, "password");
				s.ui.stackPassword = password == null || password.isEmpty() ? null : password;
				CliSession.Outcome o = openStack(new File(path), bool(a, "run_startup", true));
				Map<String, Object> m = stackSummary();
				if (o != null && !o.ok()) m.put("startupError", errorJson(o));
				return new Reply().json(m);
			}
			case "reset_stack": {
				needStack();
				CliSession.Outcome o = reopen(bool(a, "run_startup", true));
				Map<String, Object> m = stackSummary();
				m.put("scriptsKept", new ArrayList<Object>(edited.keySet()));
				if (!editedShaders.isEmpty()) m.put("shadersKept", new ArrayList<Object>(editedShaders.keySet()));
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
				String text = need(a, "text");
				boolean regex = bool(a, "regex", false), cs = bool(a, "case_sensitive", false);
				int max = num(a, "max_results", 200);
				java.util.regex.Pattern p;
				try { p = java.util.regex.Pattern.compile(regex ? text : java.util.regex.Pattern.quote(text), cs ? 0 : java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE); }
				catch (java.util.regex.PatternSyntaxException e) { throw new ToolError("Not a regular expression: " + e.getDescription()); }
				return new Reply().json(onScriptThread(() -> search(p, max)));
			}
			case "check_scripts": {
				needStack();
				String ref = str(a, "object");
				return new Reply().json(onScriptThread(() -> check(ref)));
			}
			case "run_handler": {
				needStack();
				String message = need(a, "message");
				String target = str(a, "target");
				boolean function = bool(a, "function", false);
				List<String> params = new ArrayList<>();
				for (Object v : LspJson.list(a, "args")) params.add(v == null ? "" : v instanceof Double || v instanceof Long ? LspJson.write(v) : v.toString());
				return run(a, memData -> {
					OObject receiver = target == null || target.isBlank() ? stack.curCard : objectOfOrThrow(target, memData);
					String[] ps = params.toArray(new String[0]);
					TTalk.messageReachedSystem = false;
					Result r = function
						? TTalk.talk.callFunction(message, ps, receiver, receiver, memData)
						: TTalk.talk.ReceiveMessage(message, ps, receiver, receiver, memData);
					if (!function && TTalk.messageReachedSystem && !HzCli.hasHandler(receiver, message))
						throw new xTalkException("No handler took the message {0}", message);
					return r == null || r.theResult == null ? "" : r.theResult;
				});
			}
			case "evaluate": {
				needStack();
				String expr = need(a, "expression");
				// evaluated as an expression, its globals seen without global as in the message box (the message box's own way -
				// TTalk.messageBoxValue - sends the line as a message first: "gScore + 1" failed there, "Missing value to the
				// left of +", and a first word that is a handler's name ran it)
				return run(a, memData -> {
					MemoryData box = CliSession.newMemory();
					box.allGlobal = true;
					OObject cd = HZ.stack() == null ? stack.curCard : HZ.stack().curCard;
					String v = TTalk.evaluateValueText(expr.trim(), box, cd, cd);
					if (v == null) return "";
					try { return TalkCollection.display(v); } catch (xTalkException notCollection) { return v; }
				});
			}
			case "run_script": {
				needStack();
				String script = need(a, "script");
				return run(a, memData -> HzCli.scriptValue(script, memData));
			}
			case "go_card": {
				needStack();
				String card = need(a, "card");
				String ref = card.matches("(?i)(card|cd|next|prev|previous|first|last|recent|back)\\b.*") ? card : "card " + HzCli.cardReference(card);
				if (isKey(card)) {
					OObject o = onScriptThread(() -> objectOf(card));
					if (!(o instanceof OCard)) throw new ToolError(card + " is not a card");
					ref = "card id " + o.id;
				}
				String go = "go to " + ref;
				return run(a, memData -> HzCli.scriptValue(go, memData));
			}
			case "click": {
				needStack();
				String at;
				if (a.get("x") instanceof Number && a.get("y") instanceof Number) at = num(a, "x", 0) + "," + num(a, "y", 0);
				else {
					String ref = str(a, "object");
					if (ref == null) throw new ToolError("click needs x and y, or an object");
					OObject o = onScriptThread(() -> objectOf(ref));
					at = (o.getLeft() + o.getWidth() / 2) + "," + (o.getTop() + o.getHeight() / 2);
				}
				String mods = "";
				List<String> ks = new ArrayList<>();
				for (Object k : LspJson.list(a, "with")) if (k instanceof String && ((String) k).matches("(?i)shift|option|command|control")) ks.add(((String) k).toLowerCase(Locale.ROOT) + "Key");
				if (!ks.isEmpty()) mods = " with " + String.join(",", ks);
				String click = "click at " + at + mods;
				Reply r = run(a, memData -> HzCli.scriptValue(click, memData));
				if (bool(a, "screenshot", false) && !r.error) r.image(screenshot(Math.max(1, Math.min(4, num(a, "scale", 1)))));
				return r;
			}
			case "play": { needStack(); return play(a); }
			case "list_presets3d": return new Reply().json(HzMcp3D.listPresets(a));
			case "describe_preset3d": return new Reply().json(HzMcp3D.describe(a));
			case "make_model3d": { needStack(); return new Reply().json(onScriptThread(() -> HzMcp3D.make(stack, a))); }
			case "make_emitter3d": { needStack(); return new Reply().json(onScriptThread(() -> HzMcp3D.makeEmitter(stack, a))); }
			case "build_scene3d": { needStack(); return new Reply().json(onScriptThread(() -> HzMcp3D.build(stack, a))); }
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
				return new Reply().json(onScriptThread(() -> {
					@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) HzMcp3D.set(stack, fa);
					if (sc != null) {
						ONode3D n = HzMcp3D.find(stack, need(fa, "node"));
						Map<String, Object> done = replaceScript(n, sc);
						m.put("scriptLines", lines(n));
						m.put("problems", done.get("problems"));
						m.put("scriptSaved", false);
					}
					return m;
				}));
			}
			case "list_shaders3d": { needStack(); return new Reply().json(onScriptThread(() -> HzMcpShaders.list(stack))); }
			case "describe_shader3d": { needStack(); String n = need(a, "name"); return new Reply().json(onScriptThread(() -> HzMcpShaders.describe(stack, n))); }
			case "set_shader3d": {
				needStack();
				String n = str(a, "name"), text = a.get("text") instanceof String ? normalize((String) a.get("text")) : null;
				boolean delete = bool(a, "delete", false);
				Map<String, Object> m = onScriptThread(() -> HzMcpShaders.set(stack, n, text, delete));
				if (delete) editedShaders.put(n.trim(), null);
				else if (Boolean.TRUE.equals(m.get("applied"))) {
					String made = (String) m.get("name");
					editedShaders.put(made, onScriptThread(() -> StackShaders3D.of(stack).get(made).text));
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
				byte[] png = view != null && !view.isBlank() && !view.equals("camera") ? onScriptThread(() -> HzMcp3D.view(stack, a, scale)) : screenshot(scale);
				Map<String, Object> info = onScriptThread(() -> {
					Map<String, Object> m = cardHead(stack.curCard);
					m.put("size", List.of(stack.width, stack.height));
					if (scale > 1) m.put("scale", scale);
					return m;
				});
				return r.json(info).image(png);
			}
			case "save_stack": {
				needStack();
				String mode = str(a, "mode");
				if (mode == null || mode.isBlank()) mode = "scripts";
				if (!mode.equals("scripts") && !mode.equals("all")) throw new ToolError("mode is \"scripts\" or \"all\"");
				return new Reply().json(mode.equals("all") ? saveAll() : saveScripts());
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
		original = given.getCanonicalFile();
		edited.clear();
		before.clear();
		editedShaders.clear();
		try {
			return reopen(startUp);
		} catch (IOException e) {
			if (!XMLRead.lockedOut) throw e;
			throw new IOException(s.ui.stackPassword == null
				? "The stack is protected with a password and Private Access: ask the user for its password and give it to open_stack as password"
				: "The password is not right for this stack (Private Access)");
		}
	}

	/** A fresh copy of the stack opened; the unsaved script changes put into it again */
	private CliSession.Outcome reopen(boolean startUp) throws IOException {
		copy = s.copyOf(original, true);
		CliSession.clearGlobals();
		stack = null;
		stack = s.open(copy, false);
		if (!edited.isEmpty() || !editedShaders.isEmpty()) {
			onScriptThreadQuietly(() -> {
				for (Map.Entry<String, String> e : edited.entrySet()) {
					OObject o = byKey(stack, e.getKey());
					if (o != null) o.setScript(e.getValue());
				}
				putShaders(stack);
				return null;
			});
		}
		startUpRan = startUp;
		if (!startUp) return null;
		synchronized (TTalk.messageList) { TTalk.messageList.clear(); }
		return s.runScript(memData -> {
			for (String msg : new String[] {"startUp", "openStack", "openBackground", "openCard"}) TTalk.CallMessage(msg, stack.curCard);
			return "";
		});
	}

	private void needStack() throws ToolError {
		if (stack == null) throw new ToolError("No stack is open: call open_stack with the path of an .hzb stack first");
		if (HZ.stack() != stack) HZ.setStack(stack);
	}

	private Map<String, Object> stackSummary() throws ToolError {
		return onScriptThread(() -> {
			Map<String, Object> m = LspJson.obj("stack", stack.name, "path", original.getPath(),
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

	private Map<String, Object> structure(int offset, int limit, boolean parts) {
		Map<String, Object> m = LspJson.obj("stack", stack.name, "path", original.getPath(), "size", List.of(stack.width, stack.height),
			"key", "stack", "scriptLines", lines(stack), "userLevel", stack.userLevel, "cantModify", stack.cantModify);
		if (!stack.behaviors.isEmpty()) {
			List<Object> bs = new ArrayList<>();
			for (OBehavior b : new ArrayList<>(stack.behaviors)) bs.add(LspJson.obj("key", "behavior:" + b.id, "name", b.name, "scriptLines", lines(b)));
			m.put("behaviors", bs);
		}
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

	private Map<String, Object> cardHead(OCard cd) {
		return LspJson.obj("key", "card:" + cd.id, "number", stack.cardIdList.indexOf(cd.id) + 1, "id", cd.id, "name", cd.name == null ? "" : cd.name);
	}

	private Map<String, Object> cardDetail(OCard cd, int maxText) {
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
		return m;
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

	static String kindOf(OObject o) {
		return o instanceof OButton ? "button" : o instanceof OField ? "field" : o instanceof OShape ? "shape" : o instanceof OPanel ? "panel"
			: o instanceof OSprite ? "sprite" : o instanceof ONode3D ? "node3D" : null;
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
		return s != null && s.trim().matches("(?i)stack|(card|bg|behavior):\\d+(:(button|field|shape|panel|sprite|node3d):\\d+)?");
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
	private OObject objectOf(String ref) throws ToolError {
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

	private OCard cardOf(String card) throws ToolError {
		String c = card.trim();
		if (isKey(c)) {
			OObject o = byKey(stack, c);
			if (!(o instanceof OCard)) throw new ToolError("No card " + c);
			return (OCard) o;
		}
		String ref = c.matches("(?i)(card|cd)\\b.*") ? c : "card " + HzCli.cardReference(c);
		OObject o = objectOf(ref);
		if (!(o instanceof OCard)) throw new ToolError(card + " is not a card");
		return (OCard) o;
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
			case "node3d": { Scene3DPart w = Scene3DWorld.of(owner, false); in = w == null ? null : w.nodes; break; }
			default: return null;
		}
		if (in != null) for (OObject o : new ArrayList<>(in)) if (o.id == pid && !o.spawned) return o;
		return null;
	}

	private Map<String, Object> objectHead(OObject o) {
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
	private List<OObject> allObjects() {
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
		Scene3DPart w = Scene3DWorld.of(owner, false);
		if (w != null) list.addAll(new ArrayList<>(w.nodes));
	}

	// ------------------------------------------------------------------------------------------------ scripts

	private Map<String, Object> scriptList(OObject within) {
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

	private Map<String, Object> replaceScript(OObject obj, String text) throws ToolError {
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
		Map<String, Object> m = objectHead(obj);
		m.put("lines", text.isEmpty() ? 0 : text.split("\n", -1).length);
		List<Object> problems = lint(obj, text);
		m.put("problems", problems);
		m.put("saved", false);
		m.put("note", "Changed in the working copy: run_handler/evaluate use it now; save_stack writes it to the stack file.");
		return m;
	}

	private List<Object> lint(OObject obj, String text) {
		List<Object> list = new ArrayList<>();
		if (text.isBlank()) return list;
		String[] ls = text.split("\n", -1);
		ScriptLint.Names names = namesFor(obj);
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
		List<OStack> stacks = new ArrayList<>();
		stacks.add(stack);
		if (stack.usingStacks != null) for (OStack st : new ArrayList<>(stack.usingStacks)) if (st != null && !stacks.contains(st)) stacks.add(st);
		for (OStack st : stacks) {
			List<OObject> objs = st == stack ? allObjects() : List.of(st);
			for (OObject o : objs) {
				if (o == obj) continue;
				for (String line : scriptText(o).split("\n", -1)) {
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
		}
		// built-in commands a handler on the script's path takes for itself (TYPE alone for an on TYPE): not checked as built-ins
		ScriptLint.takenOnPath(obj, stacks, names.takenOnPath);
		return names;
	}

	private Map<String, Object> check(String ref) throws ToolError {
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

	private Map<String, Object> search(java.util.regex.Pattern p, int max) {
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
	private Reply play(Map<String, Object> a) throws ToolError {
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
		s.ui.heldKeys = held;
		try {
			return run(a, () -> s.play(nanos, frames), m -> {
				m.put("seconds", secs);
				m.put("frames", frames[0]);
				if (GameLoop.paused()) m.put("gamePaused", true);
			});
		} finally {
			s.ui.heldKeys = null;
		}
	}

	private Reply run(Map<String, Object> a, java.util.function.Supplier<CliSession.Outcome> runner, java.util.function.Consumer<Map<String, Object>> more) {
		List<String> output = new ArrayList<>();
		s.ui.reset();
		for (Object r : LspJson.list(a, "replies")) {
			if (r instanceof String) s.ui.replies.add(new String[] {(String) r, null});
			else if (r instanceof Map) s.ui.replies.add(new String[] {LspJson.str(r, "button"), LspJson.str(r, "text")});
		}
		s.ui.output = output::add;
		long keep = s.timeoutMillis;
		if (a.get("timeout") instanceof Number) s.timeoutMillis = Math.round(((Number) a.get("timeout")).doubleValue() * 1000);
		List<TalkWarnings.Warning> warned = java.util.Collections.synchronizedList(new ArrayList<>());
		TalkWarnings.listener = (w, first) -> HzCli.collect(warned, w);
		CliSession.Outcome o;
		try { o = runner.get(); }
		finally { s.timeoutMillis = keep; s.ui.output = text -> {}; TalkWarnings.listener = null; }
		Map<String, Object> m = LspJson.obj("ok", o.ok(), "value", o.value);
		if (more != null) more.accept(m);
		if (!output.isEmpty()) m.put("messageBox", output);
		if (!warned.isEmpty()) m.put("warnings", warningsJson(warned));
		if (!s.ui.dialogs.isEmpty()) m.put("dialogs", new ArrayList<>(s.ui.dialogs));
		OStack now = HZ.stack();
		if (now != null && now != stack) m.put("stackNow", now.name);
		if (stack.curCard != null) m.put("card", cardHead(stack.curCard));
		if (!o.ok()) m.put("error", errorJson(o));
		Reply r = new Reply().json(m);
		r.error = !o.ok();
		if (bool(a, "screenshot", false)) {
			try { r.image(screenshot(Math.max(1, Math.min(4, num(a, "scale", 1))))); }
			catch (ToolError e) { r.text(e.getMessage()); }
		}
		return r;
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

	/** The changed scripts into the stack's own file (nothing else of the working copy), each change kept in its history */
	private Map<String, Object> saveScripts() throws ToolError, IOException {
		if (edited.isEmpty() && editedShaders.isEmpty()) return LspJson.obj("saved", 0, "path", original.getPath(), "note", "No script was changed, nor any shader, since the stack was opened or saved.");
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
				boolean opened = HeadlessStacks.open(t, folder.getPath(), false);
				synchronized (TTalk.messageList) { TTalk.messageList.clear(); }
				if (!opened) throw new ToolError("Could not open " + original + " to write the scripts into it");
				t.path = new File(direct ? original : folder, "_stack.xml").getPath();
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
		Map<String, Object> m = LspJson.obj("saved", written.size(), "scripts", written, "path", original.getPath(),
			"note", "Only the scripts" + (shaders.isEmpty() ? "" : " and the stack's shaders") + " were written; the replaced code is in the Script Editor's history (変更と履歴).");
		if (!shaders.isEmpty()) m.put("shaders", shaders);
		if (!missing.isEmpty()) m.put("notFound", missing);
		return m;
	}

	/** The working copy as it is now (scripts, field contents, the card shown…) over the stack's own file */
	private Map<String, Object> saveAll() throws ToolError, IOException {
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
		int n = edited.size();
		edited.clear();
		before.clear();
		editedShaders.clear();
		return LspJson.obj("saved", "all", "scripts", n, "path", original.getPath(),
			"note", "The whole working copy was written: scripts and what the runs changed (field text, the current card).");
	}

	/** The shaders set_shader3d changed (made, made again, given up) put into that stack */
	private void putShaders(OStack into) {
		for (Map.Entry<String, String> e : editedShaders.entrySet()) {
			try {
				if (e.getValue() == null) { StackShaders3D own = StackShaders3D.peek(into); if (own != null) own.remove(e.getKey()); }
				else StackShaders3D.of(into).define(e.getKey(), e.getValue());
				into.changed = true;
			} catch (ShaderText3D.Error x) { s.err.println("hz mcp: the shader " + e.getKey() + ": " + x.getMessage()); }
		}
	}

	// ------------------------------------------------------------------------------------------------ helpers

	interface Work<T> { T run() throws ToolError; }

	/** Work on the script thread (where the stack's objects are touched), its value; a ToolError it throws comes back here */
	private <T> T onScriptThread(Work<T> w) throws ToolError {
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
