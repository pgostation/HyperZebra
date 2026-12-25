import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp (HzMcp): the MCP server an AI assistant talks to, run as a client runs it - a process of its own, JSON-RPC one line
 * each way. Checked: the handshake and the tool list, the stack's structure and a card's parts (a background field's text
 * per card), scripts read, replaced and edited (with the Script Editor's problems), handlers run with their results and
 * script errors (place, handlers that led there), dialogs answered, clicks, screenshots, a reset that keeps the script
 * changes, and saving: only the scripts by default (field text the runs changed stays out; the history keeps the old code),
 * the whole working copy on request, a packed .hzb, never before save_stack. Everything is under a temporary folder.
 */
public class HzMcpTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** A stack with a background button and a background field whose text is each card's own */
	static File buildNotes(File dir) throws Exception {
		File hzb = new File(dir, "Notes.hzb");
		hzb.mkdirs();
		OStack stack = new OStack(null);
		stack.file = new File(hzb, "_stack.xml");
		stack.name = "Notes";
		stack.rsrc = new Rsrc(stack);
		stack.scriptList = new ArrayList<String>();
		stack.width = 400; stack.height = 300; stack.userLevel = 5;
		stack.createdByVersion = HZ.longVersion; stack.lastCompactedVersion = HZ.longVersion; stack.firstEditedVersion = HZ.longVersion;
		for (int i = 0; i < stack.Pattern.length; i++) stack.Pattern[i] = "";
		HZ.setStack(stack);
		OBackground bg = new OBackground(stack);
		bg.id = 2400; bg.name = "Page"; bg.bitmapName = "";
		stack.AddNewBg(bg);
		stack.firstBg = bg.id;
		OField note = new OField(bg, 1);
		note.name = "Note"; note.style = 3; note.left = 10; note.top = 10; note.width = 200; note.height = 100;
		note.textFont = "Geneva"; note.textSize = 12; note.textHeight = 16;
		bg.partsList.add(note); bg.fldList.add(note);
		OButton next = new OButton(bg, 2);
		next.name = "Next"; next.style = 3; next.left = 250; next.top = 10; next.width = 80; next.height = 24;
		next.textFont = "Chicago"; next.textSize = 12;
		next.setScript("on mouseUp\n  go next card\nend mouseUp");
		bg.partsList.add(next); bg.btnList.add(next);
		HzCliTest.card(stack, bg, 4001, "One");
		HzCliTest.card(stack, bg, 4002, "Two");
		if (!XMLwrite.withoutAutosave(stack).saveStackNow()) throw new IllegalStateException("could not write " + hzb);
		return hzb;
	}

	// ---- an MCP client ----

	static final class Client implements AutoCloseable {
		final Process p;
		final Writer in;
		final BufferedReader out;
		int nextId = 1;
		Client(Path work, String... args) throws Exception {
			List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
				"-Duser.home=" + work.resolve("home"), "-Djava.awt.headless=true", "-Xss16m", "-cp", HzCliTest.absoluteClassPath(), "HzCli", "mcp", "--quiet"));
			cmd.addAll(List.of(args));
			ProcessBuilder pb = new ProcessBuilder(cmd).directory(work.toFile());
			pb.redirectError(work.resolve("mcp-stderr.txt").toFile());
			p = pb.start();
			in = new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8);
			out = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
		}
		void send(String json) throws Exception { in.write(json + "\n"); in.flush(); }
		Map<String, Object> request(String method, Object params) throws Exception {
			int id = nextId++;
			send(LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", id, "method", method, "params", params)));
			String line = out.readLine();
			check(line != null, method + ": a reply");
			@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) LspJson.parse(line);
			check(((Number) m.get("id")).intValue() == id, method + ": the reply has the request's id: " + line);
			return m;
		}
		/** tools/call: {texts, image, error} */
		Result call(String tool, Object... args) throws Exception {
			Map<String, Object> m = request("tools/call", LspJson.obj("name", tool, "arguments", LspJson.obj(args)));
			Map<String, Object> r = LspJson.map(m, "result");
			check(r != null, tool + ": a result: " + m);
			Result res = new Result();
			res.error = Boolean.TRUE.equals(r.get("isError"));
			for (Object c : LspJson.list(r, "content")) {
				if ("text".equals(LspJson.str(c, "type"))) res.texts.add(LspJson.str(c, "text"));
				else if ("image".equals(LspJson.str(c, "type"))) {
					byte[] png = java.util.Base64.getDecoder().decode(LspJson.str(c, "data"));
					if (res.image == null) res.image = png;
					res.images.add(png);
				}
			}
			return res;
		}
		@Override public void close() throws Exception {
			in.close();
			check(p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS), "the server ends at the end of its input");
			check(p.exitValue() == 0, "exit 0: " + p.exitValue());
		}
	}

	static final class Result {
		final List<String> texts = new ArrayList<>();
		byte[] image;
		/** every picture of the reply (image: the first) */
		final List<byte[]> images = new ArrayList<>();
		boolean error;
		Object json() { return LspJson.parse(texts.get(0)); }
		String text() { return String.join("\n", texts); }
	}

	@SuppressWarnings("unchecked")
	static Map<String, Object> m(Object o) { return (Map<String, Object>) o; }

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-test");
		Files.createDirectories(work.resolve("home"));
		File inventory = HzCliTest.buildInventory(work.toFile());
		File notes = buildNotes(work.toFile());
		String inventoryBefore = HzCliTest.digest(inventory.toPath());

		try (Client c = new Client(work)) {
			// the handshake
			Map<String, Object> init = c.request("initialize", LspJson.obj("protocolVersion", "2025-06-18", "capabilities", LspJson.obj(),
				"clientInfo", LspJson.obj("name", "test", "version", "1")));
			Map<String, Object> ir = LspJson.map(init, "result");
			check("2025-06-18".equals(LspJson.str(ir, "protocolVersion")), "the client's protocol version is taken: " + init);
			check(LspJson.map(LspJson.map(ir, "capabilities"), "tools") != null, "it has tools");
			check(LspJson.str(ir, "instructions").contains("open_stack"), "instructions say where to start");
			c.send("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"); // a notification: no reply
			List<Object> tools = LspJson.list(LspJson.map(c.request("tools/list", LspJson.obj()), "result"), "tools");
			List<String> names = new ArrayList<>();
			for (Object t : tools) {
				names.add(LspJson.str(t, "name"));
				check(LspJson.str(t, "description").length() > 20, "a description: " + t);
				check("object".equals(LspJson.str(LspJson.map(t, "inputSchema"), "type")), "an input schema: " + t);
			}
			for (String n : List.of("open_stack", "get_stack", "get_card", "list_scripts", "get_script", "set_script", "edit_script",
					"search_scripts", "check_scripts", "run_handler", "evaluate", "run_script", "go_card", "click", "screenshot",
					"reset_stack", "save_stack"))
				check(names.contains(n), "the tool " + n + " is listed: " + names);
			Map<String, Object> unknown = c.request("no/such/method", LspJson.obj());
			check(((Number) LspJson.map(unknown, "error").get("code")).intValue() == -32601, "an unknown method: " + unknown);

			// no stack yet; a wrong path
			Result r = c.call("get_stack");
			check(r.error && r.text().contains("open_stack"), "before open_stack: says what to do: " + r.text());
			r = c.call("open_stack", "path", "Nowhere.hzb");
			check(r.error && r.text().contains("No such stack"), "a missing stack: " + r.text());

			// the structure
			r = c.call("open_stack", "path", "Inventory.hzb");
			check(!r.error && LspJson.str(r.json(), "stack").equals("Inventory"), "opened: " + r.text());
			check(LspJson.num(LspJson.map(r.json(), "currentCard"), "id", 0) == 3001, "on the first card: " + r.text());
			r = c.call("get_stack");
			String structure = r.text();
			check(structure.contains("\"card:3001:button:2\"") && structure.contains("\"card:3001:field:1\"") && structure.contains("\"Settings\""),
				"the cards and their parts with keys: " + structure);
			check(structure.contains("\"rect\"") && structure.contains("\"roundRect\"") == false, "parts have rects");
			r = c.call("get_card", "card", "Main");
			check(r.text().contains("\"text\":\"apple\\t3\\npear\\t2\""), "a card's field text, lines by newline: " + r.text());

			// scripts: list, read
			r = c.call("list_scripts");
			check(r.text().contains("\"function itemCount (line 19)\"") && r.text().contains("\"key\":\"card:3002\""), "scripts and handlers: " + r.text());
			r = c.call("list_scripts", "within", "card:3002");
			check(LspJson.num(r.json(), "count", 0) == 1 && !r.text().contains("itemCount"), "list_scripts within one card: " + r.text());
			check(r.text().split("\n").length < 12, "one line per object, not indented JSON: " + r.text());
			r = c.call("get_script", "object", "card button \"Add\" of card \"Main\"");
			check(!r.error && r.texts.get(1).startsWith("on mouseUp\n  ask \"Which item?\""), "a script by HyperTalk reference: " + r.text());
			r = c.call("get_script", "object", "card:3001:button:2", "line_numbers", true);
			check(r.texts.get(1).contains("   2    ask \"Which item?\""), "with line numbers: " + r.texts.get(1));
			r = c.call("get_script", "object", "card:9999");
			check(r.error, "no such key: " + r.text());

			// running: a function, a handler's error with the handlers that led there
			r = c.call("run_handler", "message", "itemCount", "function", true);
			check(!r.error && "2".equals(LspJson.str(r.json(), "value")), "a function's value: " + r.text());
			r = c.call("run_handler", "message", "restock");
			check(r.error, "a script error is an error");
			Map<String, Object> err = LspJson.map(r.json(), "error");
			check(LspJson.num(err, "line", 0) == 41 && "stack".equals(LspJson.str(err, "key"))
				&& LspJson.list(err, "handlers").size() == 2 && LspJson.str(err, "statement").contains("supplierCode"), "the error's place: " + r.text());
			r = c.call("run_handler", "message", "noSuchMessage");
			check(r.error && r.text().contains("noSuchMessage"), "a message nothing takes: " + r.text());

			// changing scripts: edit (once, not found, ambiguous), the problems, the new behaviour at once
			r = c.call("edit_script", "object", "stack", "old_text", "  put supplierCode(pName) into code\n",
				"new_text", "  put \"S-\" & pName into code\n  return code\n");
			check(!r.error && LspJson.list(r.json(), "problems").isEmpty(), "edited, no problems: " + r.text());
			r = c.call("run_handler", "message", "checkSupplier", "args", List.of("north"));
			check(!r.error && "S-north".equals(LspJson.str(r.json(), "value")), "the edit runs at once: " + r.text());
			r = c.call("edit_script", "object", "stack", "old_text", "no such text", "new_text", "x");
			check(r.error && r.text().contains("not in the script"), "old_text not there: " + r.text());
			r = c.call("edit_script", "object", "stack", "old_text", "of cd \"Main\"", "new_text", "of card \"Main\"");
			check(r.error && r.text().contains("times"), "old_text more than once: " + r.text());
			r = c.call("set_script", "object", "card:3002", "script", "on openCard\n  if gX then\nend openCard\n\non hello\n  frobnicate 3\nend hello");
			List<Object> problems = LspJson.list(r.json(), "problems");
			check(!r.error && problems.size() == 2, "a syntax error and an unknown command: " + r.text());
			check(r.text().contains("\"severity\":\"error\"") && r.text().contains("\"severity\":\"warning\"") && r.text().contains("frobnicate"), "kinds of problems: " + r.text());
			r = c.call("check_scripts");
			check(LspJson.num(r.json(), "errors", 0) == 1 && LspJson.num(r.json(), "warnings", 0) == 1, "check_scripts: the whole stack: " + r.text());
			r = c.call("set_script", "object", "card:3002", "script", "on openCard\n  global gSettingsShown\n  add 1 to gSettingsShown\nend openCard");
			check(LspJson.list(r.json(), "problems").isEmpty(), "put back as it was");
			r = c.call("search_scripts", "text", "S-");
			check(LspJson.num(r.json(), "count", 0) == 1 && r.text().contains("\"line\":41"), "search: " + r.text());

			// the user's actions: a click on the button, its ask answered; evaluate; go; a screenshot
			r = c.call("click", "object", "card:3001:button:2", "replies", List.of(LspJson.obj("text", "kiwi")));
			check(!r.error && r.text().contains("ask: Which item? -> OK \\\"kiwi\\\""), "a click, the ask answered: " + r.text());
			r = c.call("evaluate", "expression", "line 3 of cd fld \"Items\"");
			check("kiwi\t1".equals(LspJson.str(r.json(), "value")), "the click's handler ran: " + r.text());
			r = c.call("run_script", "script", "put \"a\" & \"b\"\nput 6*7");
			check(r.text().contains("\"messageBox\"") && r.text().contains("\"42\""), "run_script and the message box: " + r.text());
			check(!r.text().contains("\"warnings\""), "no warnings for a run with no mistakes: " + r.text());
			// what the run's scripts did that is most likely a mistake (TalkWarnings): its text, where and how many times
			r = c.call("run_script", "script", "put \"a,b\" into t\nrepeat 3 times\n  put item 4 of t after x\nend repeat\nput x");
			check(!r.error && r.text().contains("\"warnings\"") && r.text().contains("{\"message\":\"There is no item 4: the text has only 2, so it reads as empty\"")
				&& r.text().contains("\"kind\":\"chunk\"") && r.text().contains("\"count\":3"), "run_script's warnings: " + r.text());
			r = c.call("go_card", "card", "Settings");
			check(!r.error && LspJson.num(LspJson.map(r.json(), "card"), "id", 0) == 3002, "go_card: " + r.text());
			r = c.call("screenshot", "card", "card:3001", "scale", 2);
			check(!r.error && r.image != null, "a PNG: " + r.text());
			java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(r.image));
			check(img.getWidth() == 1024 && img.getHeight() == 684, "the card at scale 2: " + img.getWidth() + "x" + img.getHeight());
			check((img.getRGB(40, 40) & 0xFFFFFF) == 0 && (img.getRGB(300, 300) & 0xFFFFFF) == 0xFFFFFF, "the field's frame drawn black on white");

			// a reset: the field as it was, the script change kept
			r = c.call("reset_stack");
			check(!r.error && r.text().contains("\"stack\""), "reset keeps the changed scripts: " + r.text());
			r = c.call("run_handler", "message", "itemCount", "function", true);
			check("2".equals(LspJson.str(r.json(), "value")), "the field as in the file: " + r.text());
			r = c.call("run_handler", "message", "checkSupplier", "args", List.of("x"));
			check("S-x".equals(LspJson.str(r.json(), "value")), "the edit still there: " + r.text());

			// nothing written yet; another stack refused while changes are unsaved
			check(inventoryBefore.equals(HzCliTest.digest(inventory.toPath())), "the stack file is untouched before save_stack");
			r = c.call("open_stack", "path", "Notes.hzb");
			check(r.error && r.text().contains("save_stack"), "unsaved changes keep the stack open: " + r.text());

			// saving the scripts only: the field text the click added stays out; the history has the old code
			c.call("click", "object", "card:3001:button:2", "replies", List.of(LspJson.obj("text", "plum")));
			r = c.call("save_stack");
			check(!r.error && LspJson.num(r.json(), "saved", 0) == 1, "saved one script: " + r.text());
			String xml = Files.readString(inventory.toPath().resolve("_stack.xml"), StandardCharsets.UTF_8);
			check(xml.contains("put \"S-\" &amp; pName into code") && !xml.contains("supplierCode"), "the script is in the file");
			check(!xml.contains("plum"), "the field text a run changed is not");
			boolean history = false;
			try (var w = Files.walk(work.resolve("home"))) { history = w.anyMatch(p -> p.getFileName().toString().equals("history.dat")); }
			check(history, "the Script Editor's history has the save");
			r = c.call("save_stack");
			check(!r.error && r.text().contains("No script was changed"), "nothing more to save: " + r.text());

			// another stack: a background's parts and its field's text per card, the whole copy saved
			r = c.call("open_stack", "path", "Notes.hzb");
			check(!r.error, "the next stack opens once saved: " + r.text());
			c.call("run_script", "script", "put \"first page\" into bg fld \"Note\"\ngo next card\nput \"second page\" into bg fld \"Note\"\ngo first card");
			r = c.call("get_card", "card", "2");
			check(r.text().contains("\"key\":\"bg:2400:field:1\"") && r.text().contains("\"text\":\"second page\""), "the bg field's text on card 2: " + r.text());
			r = c.call("get_card");
			check(r.text().contains("\"text\":\"first page\"") && r.text().contains("\"ref\":\"bkgnd button id 2 of card id 4001\""), "on card 1, the bg button's reference: " + r.text());
			r = c.call("evaluate", "expression", "the short name of bkgnd button id 2 of card id 4001");
			check("Next".equals(LspJson.str(r.json(), "value")), "the reference works: " + r.text());
			r = c.call("click", "x", 290, "y", 22);
			check(LspJson.num(LspJson.map(r.json(), "card"), "id", 0) == 4002, "a click at a point: the bg button went next: " + r.text());
			r = c.call("save_stack", "mode", "all");
			check(!r.error, "saved all: " + r.text());
			xml = Files.readString(notes.toPath().resolve("_stack.xml"), StandardCharsets.UTF_8);
			check(xml.contains("first page") && xml.contains("second page"), "the whole copy: the field texts are in the file");
		}

		// a packed stack (.hzb file), and the stack given on the command line
		File packed = new File(work.toFile(), "Packed.hzb");
		StackBundle.packFolder(inventory, packed);
		try (Client c = new Client(work, "Packed.hzb")) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			Result r = c.call("get_stack");
			check(!r.error && r.text().contains("\"Packed\""), "opened from the command line: " + r.text());
			r = c.call("edit_script", "object", "card:3001:button:2", "old_text", "ask \"Which item?\"", "new_text", "ask \"Which fruit?\"");
			check(!r.error, "edited: " + r.text());
			r = c.call("save_stack");
			check(!r.error, "saved into the packed file: " + r.text());
		}
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(packed)) {
			String xml = new String(z.getInputStream(z.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
			check(xml.contains("Which fruit?") && !xml.contains("Which item?"), "the packed file has the new script");
		}
		System.out.println("HzMcpTest: all checks passed");
		System.exit(0);
	}
}
