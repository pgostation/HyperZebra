import java.awt.GraphicsEnvironment;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.SwingUtilities;

/**
 * The live link (LIVE-LINK-SPEC-ja.md): hz mcp works on the stack open in the HyperZebra app and the user sees it at once.
 * The app runs here (its card window and Script Editor, as PCARD.main starts them); hz mcp --attach is a process of its own,
 * spoken to as an MCP client does. Checked: nothing listens until the user turns it on (Script Editor ▸ File ▸ Allow AI
 * Assistant Connections); the connection file is the user's alone and refused to stacks; an HTTP request and a wrong token
 * are turned away; the user is asked once per assistant and a "Don't Allow" holds; the structure and scripts are read as hz
 * mcp's own tools give them; set_script shows in the open Script Editor tab, is kept in the editor's history and is written
 * by the app's autosave; a script the user is editing is not overwritten; edit_script, go_card and screenshot; the tools
 * that need a working copy are refused while attached and stack-free ones still work; detach_app and attach_app again (not
 * asked again); turned off, the assistant is told the connection is gone.
 *
 * run_handler and evaluate (LiveRun): the user is asked once per assistant and stack (a "Don't Allow" holds); a handler, a
 * function and an expression with the app's globals; answer and ask take the replies, else their default, and show no window;
 * the message box's lines; a script error with its object, line and handlers, no error dialog and the line marked for the
 * Script Editor; the warnings; a go; the time limit and the client's cancel stop a run that never ends (and no answer is sent
 * for the cancelled call); a run the script thread is too busy for is dropped and never runs; the app's error and warning
 * hooks are as they were afterwards.
 *
 * The authoring tools (LIVE-LINK-SPEC-ja.md §5.2): the user is asked once per assistant and stack (a "Don't Allow" holds); the
 * stack's file is copied into Stack Backups before the first change, once; new_part makes a button with its properties and
 * script (kept in the Script Editor's history) on the card shown, at once in the card window, and Edit ▸ Undo takes it back
 * (Redo makes it again); while the user edits the background a new part goes there; shapes, panels, sprites and emitters;
 * set_properties on the card shown (undo) and on another card (no undo, why); delete_part, not while the user has an unsaved
 * script of it; an icon and a card picture (shown at once); the 3D tools and a shader; new_card goes to the new card, a part
 * made there without on is on it; delete_card of the card shown goes on to the next; a Can't Modify stack is refused; the
 * autosave writes the changes.
 */
public class LiveLinkTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** an MCP client for a hz mcp process that shares this app's state folder */
	static final class Client implements AutoCloseable {
		final Process p;
		final Writer in;
		final BufferedReader out;
		int nextId = 1;
		Client(Path work, File state, String name, String... jvm) throws Exception {
			List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
				"-Duser.home=" + work.resolve("home"), "-Dhz.state.dir=" + state.getAbsolutePath(), "-Djava.awt.headless=true", "-Xss16m"));
			cmd.addAll(List.of(jvm));
			cmd.addAll(List.of("-cp", HzCliTest.absoluteClassPath(), "HzCli", "mcp", "--quiet", "--attach"));
			ProcessBuilder pb = new ProcessBuilder(cmd).directory(work.toFile());
			pb.redirectError(work.resolve("mcp-stderr-" + name + ".txt").toFile());
			p = pb.start();
			in = new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8);
			out = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
			request("initialize", LspJson.obj("protocolVersion", "2025-06-18", "capabilities", LspJson.obj(), "clientInfo", LspJson.obj("name", name, "version", "1")));
			in.write("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}\n");
			in.flush();
		}
		Map<String, Object> request(String method, Object params) throws Exception {
			int id = nextId++;
			in.write(LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", id, "method", method, "params", params)) + "\n");
			in.flush();
			String line = out.readLine();
			check(line != null, method + ": a reply");
			@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) LspJson.parse(line);
			check(((Number) m.get("id")).intValue() == id, method + ": the reply's id: " + line);
			return m;
		}
		HzMcpTest.Result call(String tool, Object... args) throws Exception {
			Map<String, Object> m = request("tools/call", LspJson.obj("name", tool, "arguments", LspJson.obj(args)));
			return result(tool, m);
		}
		/** A request sent, its answer not read yet: its id */
		int send(String method, Object params) throws Exception {
			int id = nextId++;
			in.write(LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", id, "method", method, "params", params)) + "\n");
			in.flush();
			return id;
		}
		void notification(String method, Object params) throws Exception {
			in.write(LspJson.write(LspJson.obj("jsonrpc", "2.0", "method", method, "params", params)) + "\n");
			in.flush();
		}
		static HzMcpTest.Result result(String tool, Map<String, Object> m) {
			Map<String, Object> r = LspJson.map(m, "result");
			check(r != null, tool + ": a result: " + m);
			HzMcpTest.Result res = new HzMcpTest.Result();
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
			check(p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS), "hz mcp ends at the end of its input");
		}
	}

	static Map<String, Object> m(Object o) { return HzMcpTest.m(o); }

	static void edt(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }

	static <T> T onEdt(java.util.concurrent.Callable<T> c) throws Exception {
		Object[] out = {null};
		Exception[] failed = {null};
		SwingUtilities.invokeAndWait(() -> { try { out[0] = c.call(); } catch (Exception e) { failed[0] = e; } });
		if (failed[0] != null) throw failed[0];
		@SuppressWarnings("unchecked") T t = (T) out[0];
		return t;
	}

	static OObject button() { return HzMcp.byKey(PCARD.pc.stack, "bg:2400:button:2"); }

	static final String RUNS_SCRIPT = String.join("\n",
		"on addUp a, b", "  return a + b", "end addUp",
		"function twice n", "  return n * 2", "end twice",
		"on setG", "  global gLive", "  put 7 into gLive", "end setG",
		"on greet", "  answer \"Hello?\" with \"No\" or \"Yes\"", "  put it into msg", "  ask \"Your name?\" with \"Taro\"", "  put it into field \"Note\"", "end greet",
		"on broken", "  put 1 into x", "  put field \"Nowhere\" into x", "end broken",
		"on spin", "  global gSpins", "  repeat forever", "    add 1 to gSpins", "  end repeat", "end spin",
		"on mark", "  global gMarked", "  put \"yes\" into gMarked", "end mark",
		"on goOne", "  go to card \"One\"", "end goOne",
		"on itemFour", "  put \"a,b\" into t", "  put item 4 of t into x", "end itemFour");

	/** A statement run on the app's script thread (as the message box would), waited for */
	static void statement(String line) throws Exception {
		java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
		TTalk.runOnScriptThread(() -> {
			try { TTalk.runExternalStatement(line, PCARD.pc.stack.curCard); }
			catch (xTalkException e) { e.printStackTrace(); }
			finally { done.countDown(); }
		}, true);
		check(done.await(10, java.util.concurrent.TimeUnit.SECONDS), "ran: " + line);
		edt(() -> { });
	}

	static int rgbAt(byte[] png, int x, int y) throws Exception {
		return javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png)).getRGB(x, y) & 0xffffff;
	}

	/**
	 * debug_run and profile on the app's script thread (nothing left watching after), and the authoring tools added with
	 * them: copy_part, set_layer, copy_card (gone to), move_card, set_timeline/get_timeline, set_behavior, paint, get_menus
	 * and set_menus (made of the live get_script, set_script and run_handler)
	 */
	/** The card window's bar (the copy GMenu.menuUpdate keeps of the menus) has a menu of that name */
	static boolean windowBarHas(String name) {
		javax.swing.JMenuBar bar = PCARD.pc.getJMenuBar();
		for (int i = 0; bar != null && i < bar.getMenuCount(); i++) if (bar.getMenu(i) != null && name.equals(bar.getMenu(i).getText())) return true;
		return false;
	}

	static void debugAndEdits(Client c) throws Exception {
		// (reset_stack in remaining() took the runs' handlers away)
		HzMcpTest.Result r = c.call("set_script", "object", "stack", "script", RUNS_SCRIPT, "show", false);
		check(!r.error, "the runs' handlers again: " + r.text());
		r = c.call("debug_run", "message", "addUp", "target", "stack", "args", List.of("2", "3"),
			"breakpoints", List.of(LspJson.obj("object", "stack", "handler", "addUp")), "watch", List.of("a + b"), "trace", true);
		check(!r.error, "debug_run in the app: " + r.text());
		Map<String, Object> d = LspJson.map(m(r.json()), "debug");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")) && "5".equals(m(r.json()).get("value")), "debug_run in the app: " + r.text());
		Map<String, Object> hit = m(((List<?>) d.get("hits")).get(0));
		check(((Number) d.get("hitCount")).intValue() == 1 && "5".equals(String.valueOf(m(hit.get("watch")).get("a + b"))), "the hit, its watch: " + r.text());
		check(!((List<?>) d.get("trace")).isEmpty(), "the trace: " + r.text());
		r = c.call("debug_run", "message", "broken", "target", "stack", "trace", 10);
		d = LspJson.map(m(r.json()), "debug");
		check(m(r.json()).get("error") != null && "1".equals(String.valueOf(LspJson.map(LspJson.map(d, "error"), "variables").get("x"))), "the variables at the error: " + r.text());
		r = c.call("profile", "message", "addUp", "target", "stack", "args", List.of("1", "1"));
		check(!r.error && r.text().contains("\"handlers\"") && r.text().toLowerCase().contains("addup"), "profile in the app: " + r.text());
		check(ScriptDebugger.probe == null, "nothing left watching the runs");

		r = c.call("copy_part", "object", "bg:2400:button:2", "to", "card:4001", "name", "Copied");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")), "copy_part in the app: " + r.text());
		String copied = LspJson.str(r.json(), "key");
		check(onEdt(() -> HzMcp.byKey(PCARD.pc.stack, copied)) instanceof OButton, "the app's card has it");
		r = c.call("set_layer", "object", copied, "layer", "back");
		check(!r.error && ((Number) m(r.json()).get("layer")).intValue() == 1, "set_layer: " + r.text());

		r = c.call("copy_card", "card", "card:4001", "name", "Copy of One");
		check(!r.error, "copy_card: " + r.text());
		int copy = ((Number) m(r.json()).get("id")).intValue();
		check(onEdt(() -> PCARD.pc.stack.curCard.id) == copy, "the card window went to the copy");
		r = c.call("move_card", "card", "card:" + copy, "after", "first");
		check(!r.error && onEdt(() -> PCARD.pc.stack.cardIdList.get(0)) == copy, "moved first: " + r.text());

		r = c.call("set_timeline", "card", "card:4001", "xml", "<show name=\"Live\" scope=\"card\" start=\"MANUAL\"/>");
		check(!r.error && onEdt(() -> PCARD.pc.stack.GetCardbyId(4001).shows.stream().anyMatch(x -> x.name().equals("Live"))), "a timeline on the app's card: " + r.text());
		r = c.call("get_timeline", "card", "card:4001");
		check(!r.error && r.text().contains("Live"), "get_timeline: " + r.text());

		r = c.call("set_behavior", "name", "LiveB", "script", "on mouseUp\nend mouseUp", "assign", List.of(copied));
		check(!r.error && onEdt(() -> {
			OBehavior b = OBehavior.named(PCARD.pc.stack, "LiveB");
			return b != null && HzMcp.byKey(PCARD.pc.stack, copied).behaviorId == b.id;
		}), "a behavior, given: " + r.text());

		r = c.call("paint", "on", "card:4001", "actions", List.of(LspJson.obj("type", "rect", "rect", List.of(10, 10, 60, 60), "fill", "red")));
		check(!r.error && Boolean.FALSE.equals(m(r.json()).get("undo")) && String.valueOf(m(r.json()).get("undoNote")).contains("outside"), "paint in the app: " + r.text());
		byte[] pic = onEdt(() -> HzImages.bytes(PCARD.pc.stack, PCARD.pc.stack.GetCardbyId(4001).bitmapName));
		check(pic != null && rgbAt(pic, 30, 30) == 0xff0000, "the card's picture is painted");

		r = c.call("set_menus", "menus", List.of(LspJson.obj("name", "LiveMenu", "items", List.of(LspJson.obj("name", "Hello", "message", "beep")))));
		check(!r.error && r.text().contains("LiveMenu"), "set_menus through the app: " + r.text());
		check(onEdt(() -> TTalk.menuList().stream().anyMatch(x -> TTalk.scriptMenuName(x).equals("LiveMenu"))), "the app's menu bar has it");
		check(HzMcp.scriptText(PCARD.pc.stack).contains("on hzMakeMenus"), "in the stack script");
		check(onEdt(() -> windowBarHas("LiveMenu")), "the card window's own bar shows it");
		r = c.call("set_menus", "remove", true);
		check(!r.error && !HzMcp.scriptText(PCARD.pc.stack).contains("hzMakeMenus"), "taken out: " + r.text());
		check(onEdt(() -> TTalk.menuList().stream().noneMatch(x -> TTalk.scriptMenuName(x).equals("LiveMenu"))), "the menu bar reset");
		check(onEdt(() -> !windowBarHas("LiveMenu")), "gone from the card window's own bar too");
		r = c.call("delete_card", "card", "card:" + copy);
		check(!r.error, "the copy deleted again: " + r.text());
	}

	/** The media, text and card tools on the stack open in the app */
	/** What the user was asked about a stack's settings and installing extensions; the answer to installing */
	static final List<String> ownAsked = new CopyOnWriteArrayList<>();
	static volatile boolean installAllowed;

	/**
	 * get_script_history and restore_script on the app's own history (what File ▸ Changes and History… shows): a kept version
	 * read and put back as a save in the app, that save taken back as one record; a script the user is editing unsaved is left
	 * alone. touch is refused (the desktop has no touch messages).
	 */
	static void historyAndTouch(Client c) throws Exception {
		ScriptHistory h = onEdt(() -> ScriptHistory.of(PCARD.pc.stack));
		String hk = onEdt(() -> ScriptHistory.keyOf(button()));
		List<ScriptHistory.Version> kept = onEdt(() -> h.versionsOf(hk));
		check(kept.size() >= 2, "the button's earlier saves are kept: " + kept.size());
		HzMcpTest.Result r = c.call("get_script_history", "object", "bg:2400:button:2");
		check(!r.error && ((List<?>) m(r.json()).get("versions")).size() == Math.min(kept.size(), 20), "the app's versions: " + r.text());
		r = c.call("get_script_history", "object", "bg:2400:button:2", "version", 1);
		check(!r.error && r.texts.get(1).equals(kept.get(0).text), "version 1's text: " + r.text());
		r = c.call("get_script_history", "limit", 3);
		check(!r.error && ((List<?>) m(r.json()).get("saves")).size() == Math.min(3, onEdt(() -> h.saves.size())), "the app's saves: " + r.text());

		// ---- a version back: a save in the app, recorded
		String was = onEdt(() -> HzMcp.scriptText(button()));
		int before = onEdt(() -> h.saves.size());
		r = c.call("restore_script", "object", "bg:2400:button:2", "version", 1, "show", false);
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("changed")) && String.valueOf(m(r.json()).get("restored")).startsWith("version 1"), "restored: " + r.text());
		check(onEdt(() -> HzMcp.scriptText(button())).equals(kept.get(0).text), "the button has version 1");
		ScriptHistory.Save made = onEdt(() -> h.saves.get(h.saves.size() - 1));
		check(onEdt(() -> h.saves.size()) == before + 1 && !made.all && made.changes.get(0).before.equals(was), "one save of one script, recorded: " + made.all);

		// ---- that restore taken back as a whole save (one record, as a Save All)
		r = c.call("restore_script", "save_id", made.time);
		check(!r.error && ((List<?>) m(r.json()).get("restored")).size() == 1, "taken back: " + r.text());
		check(onEdt(() -> HzMcp.scriptText(button())).equals(was), "the button as it was");
		check(onEdt(() -> h.saves.get(h.saves.size() - 1).all), "one record for the save's scripts");

		// ---- the user is editing it: nothing is put back
		r = c.call("set_script", "object", "bg:2400:button:2", "script", was);
		check(!r.error, "shown in the editor: " + r.text());
		edt(() -> ScriptEditor.areaFor(button()).replaceAllText("on mouseUp\n  beep 2\nend mouseUp"));
		r = c.call("restore_script", "object", "bg:2400:button:2", "version", 1);
		check(r.error && r.text().contains("has not saved"), "refused: " + r.text());
		r = c.call("get_script_history", "object", "bg:2400:button:2");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("editing")), "the history says the user is editing it: " + r.text());
		check(onEdt(() -> ScriptEditor.areaFor(button()).getText()).contains("beep 2") && onEdt(() -> HzMcp.scriptText(button())).equals(was), "the user's text stays");
		edt(() -> { ScriptArea a = ScriptEditor.areaFor(button()); a.replaceAllText(HzMcp.scriptText(button())); a.savedScript(); });

		// ---- rename_symbol in the app: refused while the user edits a script it changes; else one save, taken back as one
		edt(() -> ScriptEditor.areaFor(button()).replaceAllText(HzMcp.scriptText(button()) + "\n-- typing"));
		r = c.call("rename_symbol", "old", "mouseUpCount", "new", "clickCount2", "dry_run", true);
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")), "a dry run in the app: " + r.text());
		String stackWas = onEdt(() -> HzMcp.scriptText(PCARD.pc.stack));
		edt(() -> PCARD.pc.stack.setScript(stackWas + "\non renameMe\n  renameMe2\nend renameMe"));
		String buttonWas = onEdt(() -> HzMcp.scriptText(button()));
		edt(() -> button().setScript(buttonWas + "\n-- renameMe\non other\n  renameMe\nend other"));
		edt(() -> { ScriptArea a = ScriptEditor.areaFor(button()); a.replaceAllText(HzMcp.scriptText(button()) + "\n-- typing"); });
		r = c.call("rename_symbol", "old", "renameMe", "new", "renamedNow");
		check(r.error && r.text().contains("has not saved") && onEdt(() -> HzMcp.scriptText(PCARD.pc.stack)).contains("on renameMe"),
			"refused before anything changed: " + r.text());
		edt(() -> { ScriptArea a = ScriptEditor.areaFor(button()); a.replaceAllText(HzMcp.scriptText(button())); a.savedScript(); });
		int savesBefore = onEdt(() -> h.saves.size());
		r = c.call("rename_symbol", "old", "renameMe", "new", "renamedNow", "show", false);
		check(!r.error && ((Number) m(r.json()).get("count")).intValue() == 3 && onEdt(() -> HzMcp.scriptText(PCARD.pc.stack)).contains("on renamedNow")
			&& onEdt(() -> HzMcp.scriptText(button())).contains("-- renameMe") && onEdt(() -> HzMcp.scriptText(button())).contains("  renamedNow"),
			"renamed in the app, the comment left: " + r.text());
		check(onEdt(() -> h.saves.size()) == savesBefore + 1, "one save in the history");
		edt(() -> { PCARD.pc.stack.setScript(stackWas); button().setScript(buttonWas); });

		// ---- touch: the desktop has none
		r = c.call("touch", "x", 10, "y", 10);
		check(r.error && r.text().contains("no touch messages") && r.text().contains("detach_app"), "touch refused: " + r.text());
	}

	/**
	 * What the user does in the app, for the assistant: get_user_focus (the stack, card, tool, the Script Editor's tab and the
	 * caret's line), get_app_errors (an error the user met, apart from the assistant's own), wait_for_user (the user goes to
	 * another card), play's film in the app; hover and play's inputs refused (the user's pointer and keys are theirs).
	 */
	static void userFocus(Client c) throws Exception {
		HzMcpTest.Result r = c.call("get_user_focus");
		check(!r.error, "get_user_focus: " + r.text());
		Map<String, Object> f = m(r.json());
		String cardName = onEdt(() -> PCARD.pc.stack.curCard.name);
		check(Boolean.TRUE.equals(f.get("live")) && "Notes".equals(f.get("stack")) && cardName.equals(m(f.get("card")).get("name"))
			&& "browse tool".equals(f.get("tool")) && f.get("editMark") != null, "the user's stack, card and tool: " + r.text());
		// (the assistant's own error, from runs: marked as the assistant's)
		r = c.call("get_app_errors");
		check(!r.error && r.text().contains("\"byAssistant\":true") && r.text().contains("Nowhere"), "the assistant's error, marked: " + r.text());
		int errors = ((Number) m(r.json()).get("count")).intValue();

		// ---- the Script Editor's tab and the caret's line
		String script = "on userBroken\n  put 1 into x\n  if x = 1 then put field \"Nowhere\" into x\nend userBroken"; // (a one-line if: its own line)
		r = c.call("set_script", "object", "stack", "script", script);
		check(!r.error, "the stack's script, shown: " + r.text());
		edt(() -> { ScriptArea a = ScriptEditor.areaFor(PCARD.pc.stack); a.setCaretPosition(a.getText().indexOf("put field")); });
		r = c.call("get_user_focus");
		Map<String, Object> e = m(m(r.json()).get("scriptEditor"));
		check(!r.error && "stack".equals(e.get("object")) && ((Number) e.get("line")).intValue() == 3 && e.get("unsaved") == null, "the tab and line: " + r.text());

		// ---- an error the user meets (a message the app sends, as a click does): kept for the assistant
		java.util.concurrent.CountDownLatch ran = new java.util.concurrent.CountDownLatch(1);
		TTalk.runOnScriptThread(() -> {
			try { TTalk.CallMessage("userBroken", PCARD.pc.stack.curCard); }
			finally { ran.countDown(); }
		}, true);
		check(ran.await(10, java.util.concurrent.TimeUnit.SECONDS), "sent");
		long by = System.currentTimeMillis() + 10_000;
		while (AppErrorLog.count() == errors && System.currentTimeMillis() < by) Thread.sleep(50);
		r = c.call("get_app_errors", "since", errors);
		List<?> list = (List<?>) m(r.json()).get("errors");
		check(!r.error && list.size() == 1, "one more: " + r.text());
		Map<String, Object> err = m(list.get(0));
		check(err.get("byAssistant") == null && "stack".equals(err.get("object")) && ((Number) err.get("line")).intValue() == 3
			&& String.valueOf(err.get("statement")).contains("Nowhere"), "the user's error, where: " + err);
		check(((Number) m(c.call("get_user_focus").json()).get("appErrors")).intValue() == errors + 1, "counted");

		// ---- wait_for_user: the user goes to the next card
		Thread user = new Thread(() -> {
			try { Thread.sleep(1200); statement("go next card"); } catch (Exception x) { x.printStackTrace(); }
		}, "the user");
		user.start();
		long t0 = System.nanoTime();
		r = c.call("wait_for_user", "seconds", 20, "for", List.of("card"));
		user.join(15_000);
		Map<String, Object> w = m(r.json());
		check(!r.error && w.get("changed").equals(List.of("card")) && (System.nanoTime() - t0) / 1e9 < 10
			&& !cardName.equals(m(m(w.get("focus")).get("card")).get("name")), "noticed the card: " + r.text());
		r = c.call("wait_for_user", "seconds", 1, "for", List.of("tool"));
		check(!r.error && ((List<?>) m(r.json()).get("changed")).isEmpty() && r.text().contains("Nothing the user did"), "nothing in a second: " + r.text());
		check(c.call("wait_for_user", "for", List.of("nothing")).error, "an unknown kind");
		statement("go card \"" + cardName + "\"");

		// ---- play's film in the app; the user's pointer and keys are theirs
		r = c.call("play", "seconds", 0.6, "film", LspJson.obj("max", 3));
		check(!r.error && r.images.size() == 1 && !((List<?>) m(r.json()).get("film")).isEmpty(), "filmed in the app: " + r.text());
		r = c.call("hover", "to", List.of(10, 10));
		check(r.error && r.text().contains("pointer"), "hover refused: " + r.text());
		r = c.call("play", "seconds", 0.5, "inputs", List.of(LspJson.obj("at", 0, "press", "a")));
		check(r.error && r.text().contains("play's inputs"), "play's inputs refused: " + r.text());
		r = c.call("set_script", "object", "stack", "script", "", "show", false);
		check(!r.error, "the stack's script as it was");
	}

	/**
	 * The stack's translations (Languages/<tag>.po in the app's stack, read by the app at once, outside Undo), its Individual
	 * Stack Settings (changed in the app's store and applied to the open stack: asked once; the access refused), and extensions
	 * (an official one declared and taken away; one installed from a package folder only when the user allows it, then used:
	 * its word works in the app)
	 */
	static void languagesAndExtensions(Client c, Path work) throws Exception {
		String tag = onEdt(International::language);
		HzMcpTest.Result r = c.call("new_part", "kind", "field", "name", "Hello", "rect", List.of(20, 270, 300, 300), "properties", LspJson.obj("text", "Good morning"));
		String fld = LspJson.str(r.json(), "key");
		r = c.call("set_translations", "language", tag, "entries", LspJson.obj("Good morning", "Bright morning to you"));
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")) && Boolean.FALSE.equals(m(r.json()).get("undo")), "set_translations in the app: " + r.text());
		check(onEdt(() -> "Bright morning to you".equals(StackLanguages.lookup(PCARD.pc.stack, "Good morning"))), "the app shows the translation at once");
		check(onEdt(() -> new File(new File(StackLanguages.folderOf(PCARD.pc.stack), "Languages"), tag + ".po").isFile()), "the catalog in the app's stack");
		r = c.call("get_translations", "language", tag);
		check(!r.error && ((Number) m(r.json()).get("total")).intValue() == 1, "get_translations in the app: " + r.text());
		r = c.call("set_translations", "language", tag, "remove", List.of("Good morning"));
		check(!r.error && onEdt(() -> StackLanguages.lookup(PCARD.pc.stack, "Good morning")) == null, "taken out again: " + r.text());
		c.call("delete_part", "object", fld);

		// ---- Individual Stack Settings: the app's store (on for this part: the scratch state folder)
		LauncherStore.enabled = true;
		try {
			r = c.call("get_stack_settings");
			check(!r.error && "default".equals(m(r.json()).get("zoom")), "get_stack_settings in the app: " + r.text());
			r = c.call("set_stack_settings", "settings", LspJson.obj("accessPolicy", "allow"));
			check(r.error && r.text().contains("user's to set") && ownAsked.isEmpty(), "the access is refused before asking: " + r.text());
			r = c.call("set_stack_settings", "settings", LspJson.obj("noShake", true, "instantText", true));
			check(!r.error && Boolean.TRUE.equals(m(r.json()).get("noShake")) && String.valueOf(m(r.json()).get("changed")).contains("instantText"), "set: " + r.text());
			check(CameraShake.off && Reveals.instant, "the open stack has them at once");
			check(onEdt(() -> Boolean.TRUE.equals(AppSettings.of(StackTranslation.fileOf(PCARD.pc.stack)).noShake)), "kept in the app's store");
			r = c.call("set_stack_settings", "settings", LspJson.obj("noShake", "default", "instantText", "default"));
			check(!r.error && !CameraShake.off && !Reveals.instant, "back: " + r.text());
			check(ownAsked.size() == 1 && ownAsked.get(0).startsWith("settings "), "asked once: " + ownAsked);
		} finally { LauncherStore.enabled = false; }

		// ---- extensions
		r = c.call("list_extensions");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")) && LspJson.list(r.json(), "official").size() == Extensions.ALL.size(), "list_extensions in the app: " + r.text());
		// (an official one the stack does not declare yet: earlier parts made timelines)
		String official = onEdt(() -> Extensions.ALL.stream().map(x -> x.id()).filter(x -> !Extensions.declares(PCARD.pc.stack, Extensions.byId(x))).findFirst().orElseThrow());
		r = c.call("add_extension", "id", official);
		check(!r.error && Boolean.FALSE.equals(m(r.json()).get("undo")) && onEdt(() -> Extensions.declares(PCARD.pc.stack, Extensions.byId(official))), official + " declared: " + r.text());
		r = c.call("remove_extension", "id", official);
		check(!r.error && onEdt(() -> !Extensions.declares(PCARD.pc.stack, Extensions.byId(official))), "and taken away: " + r.text());
		Path pkg = work.resolve("loud-pkg");
		Files.createDirectories(pkg);
		Files.writeString(pkg.resolve("hzext.json"), "{\"id\":\"acme.loud\",\"name\":\"Loud\",\"version\":\"1.2.0\",\"publisher\":\"Acme\",\"words\":[\"shout\"],\"permissions\":[]}");
		Files.writeString(pkg.resolve("script.hts"), "function shout x\n  return toUpper(x) & \"!\"\nend shout\n");
		installAllowed = false;
		r = c.call("install_extension", "file", pkg.toString(), "use", true);
		check(r.error && r.text().contains("did not allow") && ExtensionStore.installed().isEmpty(), "the user said no: nothing installed: " + r.text());
		installAllowed = true;
		r = c.call("install_extension", "file", pkg.toString(), "use", true);
		check(!r.error && r.text().contains("acme.loud") && r.text().contains("\"trust\":\"not signed\"") && ExtensionStore.installed().size() == 1, "installed on the user's yes: " + r.text());
		check(onEdt(() -> PCARD.pc.stack.extensions.contains("acme.loud@^1.2.0")), "and the stack uses it");
		check(ownAsked.size() == 3 && ownAsked.get(1).equals("install Loud 1.2.0 (acme.loud)") && ownAsked.get(2).equals(ownAsked.get(1)), "asked each time: " + ownAsked);
		r = c.call("evaluate", "expression", "shout(\"hi\")");
		check(r.text().contains("HI!"), "its word in the app: " + r.text());
		r = c.call("install_extension", "missing", true);
		check(!r.error && r.text().contains("Everything the stack declares is here") && ownAsked.size() == 3, "nothing missing, nothing asked: " + r.text());
		// a package of this server's goes to its working copy only: in the app it is the user's to install (hz mcp refuses before the app)
		r = c.call("add_extension", "file", pkg.toString());
		check(r.error && r.text().contains("install_extension {file} first") && ownAsked.size() == 3, "add_extension {file} refused while attached: " + r.text());
		r = c.call("make_extension", "folder", work.resolve("made-pkg").toString(), "id", "acme.made", "version", "1.0.0",
			"script", "function twice x\n  return x & x\nend twice", "use", true);
		check(r.error && r.text().contains("install_extension {file}") && !Files.exists(work.resolve("made-pkg")), "make_extension use refused while attached: " + r.text());
		// update_extensions in the app: the newest installed in the range, at once
		r = c.call("update_extensions");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")) && r.text().contains("acme.loud 1.2.0"), "nothing newer: " + r.text());
		Files.writeString(pkg.resolve("hzext.json"), "{\"id\":\"acme.loud\",\"name\":\"Loud\",\"version\":\"1.3.0\",\"publisher\":\"Acme\",\"words\":[\"shout\"],\"permissions\":[]}");
		Files.writeString(pkg.resolve("script.hts"), "function shout x\n  return toUpper(x) & \"!!\"\nend shout\n");
		r = c.call("install_extension", "file", pkg.toString());
		check(!r.error && ExtensionStore.installed().size() == 2 && ownAsked.size() == 4, "1.3.0 installed on the user's yes: " + r.text());
		r = c.call("update_extensions");
		check(!r.error && r.text().contains("\"from\":\"1.2.0\",\"to\":\"1.3.0\""), "updated to 1.3.0: " + r.text());
		check(onEdt(() -> "1.3.0".equals(StackExtensions.locks(PCARD.pc.stack).get("acme.loud").version())), "locked in the stack: " + onEdt(() -> StackExtensions.locks(PCARD.pc.stack)));
		r = c.call("evaluate", "expression", "shout(\"hi\")");
		check(r.text().contains("HI!!"), "the new version runs at once: " + r.text());
		r = c.call("remove_extension", "id", "acme.loud");
		check(!r.error && onEdt(() -> !String.join(",", PCARD.pc.stack.extensions).contains("acme.loud")), "taken away: " + r.text());
	}

	static void mediaAndText(Client c, Path work) throws Exception {
		int shown = onEdt(() -> PCARD.pc.stack.curCard.id);
		String card = "card:" + shown;
		// ---- media: listed, renamed, exported, deleted (its file to the Trash, outside Undo)
		java.awt.image.BufferedImage blue = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
		File png = work.resolve("blue.png").toFile();
		javax.imageio.ImageIO.write(blue, "png", png);
		HzMcpTest.Result r = c.call("import_media", "file", png.getPath(), "as", "icon", "name", "Blue");
		check(!r.error, "an icon: " + r.text());
		int id = ((Number) m(r.json()).get("id")).intValue();
		r = c.call("list_media", "type", "icon");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")) && r.text().contains("\"Blue\""), "list_media in the app: " + r.text());
		r = c.call("new_part", "kind", "button", "name", "Iconic", "on", card, "rect", List.of(320, 20, 360, 60), "properties", LspJson.obj("icon", id));
		String iconic = LspJson.str(r.json(), "key");
		Object top = onEdt(() -> AuthoringUndo.current() == null ? null : AuthoringUndo.current().newest());
		r = c.call("rename_media", "type", "icon", "id", id, "newName", "Navy", "newId", id + 500);
		// (the button on the card shown followed: no step of Undo, which would take the button back to an id no longer there)
		check(!r.error && Boolean.FALSE.equals(m(r.json()).get("undo")) && r.text().contains(iconic), "rename_media in the app: " + r.text());
		check(onEdt(() -> "Navy".equals(PCARD.pc.stack.rsrc.rsrcIdMap.get("ICON" + (id + 500)).name)), "the app's stack has the new name");
		check(onEdt(() -> ((OButton) HzMcp.byKey(PCARD.pc.stack, iconic)).icon) == id + 500, "the button followed");
		check(onEdt(() -> AuthoringUndo.current() == null ? null : AuthoringUndo.current().newest()) == top, "no step of Edit ▸ Undo for it");
		r = c.call("delete_part", "object", iconic);
		check(!r.error, "the button deleted again: " + r.text());
		r = c.call("export_media", "type", "icon", "name", "Navy", "to", work.resolve("navy.png").toString());
		check(!r.error && work.resolve("navy.png").toFile().isFile(), "export_media from the app: " + r.text());
		r = c.call("delete_media", "type", "icon", "name", "Navy");
		check(!r.error && String.valueOf(m(r.json()).get("undoNote")).contains("Trash"), "delete_media in the app: " + r.text());
		check(onEdt(() -> PCARD.pc.stack.rsrc.rsrcIdMap.get("ICON" + id) == null), "gone from the app's stack");

		// ---- a field's styles on the card shown: under Edit ▸ Undo; replace_text
		r = c.call("new_part", "kind", "field", "name", "Fruits", "on", card, "rect", List.of(20, 220, 300, 260));
		String fld = LspJson.str(r.json(), "key");
		r = c.call("set_properties", "object", fld, "properties", LspJson.obj("text", "red apple, green apple"));
		check(!r.error, "its text: " + r.text());
		r = c.call("set_text_style", "field", fld, "text", "apple", "textStyle", "bold");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")) && Boolean.TRUE.equals(m(r.json()).get("undo")), "set_text_style in the app: " + r.text());
		check(onEdt(() -> ((OField) HzMcp.byKey(PCARD.pc.stack, fld)).textStyleAt(5).style) == 1, "bold on the app's field");
		r = c.call("get_text", "field", fld);
		check(!r.error && LspJson.list(r.json(), "runs").size() == 2, "get_text in the app: " + r.text());
		r = c.call("replace_text", "find", "apple", "replace", "pear", "field", fld, "dryRun", true);
		check(!r.error && ((Number) m(r.json()).get("found")).intValue() == 2, "found in the app: " + r.text());
		r = c.call("replace_text", "find", "apple", "replace", "pear", "field", fld);
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("undo")), "replace_text in the app: " + r.text());
		check("red pear, green pear".equals(onEdt(() -> ((OField) HzMcp.byKey(PCARD.pc.stack, fld)).getText())), "the app's field has the new text");
		check(onEdt(() -> ((OField) HzMcp.byKey(PCARD.pc.stack, fld)).textStyleAt(5).style) == 1, "still bold");

		// ---- mark_cards and sort_cards run in the app (one card marked: the marked sort moves nothing)
		// (the stack script's "on mark" of the runs takes the command first, as in HyperCard: the reply says so)
		r = c.call("mark_cards", "cards", List.of(card));
		check(!r.error && ((Number) m(r.json()).get("markedCards")).intValue() == 0 && String.valueOf(m(r.json()).get("handlerNote")).contains("on mark"), "taken by the stack's on mark: " + r.text());
		r = c.call("set_script", "object", "stack", "script", "", "show", false);
		check(!r.error, "the stack script emptied: " + r.text());
		r = c.call("mark_cards", "cards", List.of(card));
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")) && ((Number) m(r.json()).get("markedCards")).intValue() == 1, "mark_cards in the app: " + r.text());
		check(onEdt(() -> Boolean.TRUE.equals(PCARD.pc.stack.GetCardbyId(shown).marked)), "marked in the app's stack");
		List<Integer> order = onEdt(() -> new ArrayList<>(PCARD.pc.stack.cardIdList));
		r = c.call("sort_cards", "by", "the short name of this card", "marked", true);
		check(!r.error && ((Number) m(r.json()).get("moved")).intValue() == 0 && String.valueOf(m(r.json()).get("ran")).startsWith("sort marked cards"), "sort_cards in the app: " + r.text());
		check(order.equals(onEdt(() -> new ArrayList<>(PCARD.pc.stack.cardIdList))), "the order as it was");
		r = c.call("mark_cards", "all", true, "unmark", true);
		check(!r.error && ((Number) m(r.json()).get("markedCards")).intValue() == 0, "unmarked: " + r.text());
		r = c.call("delete_part", "object", fld);
		check(!r.error, "the field deleted again: " + r.text());
	}

	/** The authoring tools on the stack open in the app (LiveLinkTools, §5.2) */
	static void authoring(Client c, Path work, File state, List<String> editAsked, File notes) throws Exception {
		check(editAsked.isEmpty(), "nothing asked about changes yet: " + editAsked);
		check("One".equals(onEdt(() -> PCARD.pc.stack.curCard.name)), "on card One");

		// ---- a button with properties and a script, on the card shown: asked once, the stack copied first, at once on screen
		HzMcpTest.Result r = c.call("new_part", "kind", "button", "name", "Hello", "rect", List.of(20, 150, 120, 180),
			"properties", LspJson.obj("textSize", 14), "script", "on mouseUp\n  beep\nend mouseUp");
		Map<String, Object> res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("live")) && Boolean.TRUE.equals(res.get("undo")), "a new button, undoable: " + r.text());
		String hello = (String) res.get("key");
		check(hello != null && hello.startsWith("card:4001:button:"), "on card One: " + r.text());
		check(editAsked.equals(List.of("live-test (hz mcp) Notes")), "the user was asked about changes in Notes: " + editAsked);
		File backups = new File(state, StackBackup.FOLDER);
		String[] kept = backups.list();
		check(res.get("backup") != null && kept != null && kept.length == 1 && kept[0].startsWith("Notes (live-test (hz mcp))"), "the stack copied first: " + res.get("backup") + " " + java.util.Arrays.toString(kept));
		check(new File((String) res.get("backup")).isDirectory() && new File((String) res.get("backup"), "_stack.xml").isFile(), "the copy is the stack folder");
		OButton b = (OButton) HzMcp.byKey(PCARD.pc.stack, hello);
		check(b != null && b.textSize == 14 && "Hello".equals(b.name), "the button, its properties");
		check(onEdt(() -> b.getComponent() != null && b.getComponent().isShowing()), "shown in the card window at once");
		check(HzMcp.scriptText(b).contains("beep"), "its script");
		ScriptHistory h = ScriptHistory.of(PCARD.pc.stack);
		check(h.saves.get(h.saves.size() - 1).changes.get(0).after.contains("beep"), "the script is kept in the Script Editor's history");

		// ---- Edit ▸ Undo takes it back, Redo makes it again
		edt(() -> AuthoringUndoView.perform(false));
		check(HzMcp.byKey(PCARD.pc.stack, hello) == null && onEdt(() -> !b.getComponent().isShowing()), "undone: gone from the card and the window");
		edt(() -> AuthoringUndoView.perform(true));
		check(HzMcp.byKey(PCARD.pc.stack, hello) == b && onEdt(() -> b.getComponent() != null && b.getComponent().isShowing()), "redone: back");

		// ---- set_properties on it (undo), on another card (no undo: why)
		r = c.call("set_properties", "object", hello, "properties", LspJson.obj("name", "Hi", "rect", List.of(20, 150, 140, 190)));
		res = m(r.json());
		check(!r.error && ((Number) res.get("set")).intValue() == 2 && Boolean.TRUE.equals(res.get("undo")) && res.get("backup") == null, "set, undoable, copied only once: " + r.text());
		check("Hi".equals(b.name) && b.width == 120 && onEdt(() -> b.getComponent().getWidth() > 0), "the button has them");
		r = c.call("set_properties", "object", "card:4002", "properties", LspJson.obj("name", "Second"));
		res = m(r.json());
		check(!r.error && Boolean.FALSE.equals(res.get("undo")) && String.valueOf(res.get("undoNote")).contains("card shown")
			&& String.valueOf(res.get("undoNote")).contains(StackBackup.FOLDER), "another card: not in Edit ▸ Undo, and why: " + r.text());
		check("Second".equals(PCARD.pc.stack.GetCardbyId(4002).name), "card 2 renamed");

		// ---- while the user edits the background, a new part goes on it
		statement("set editBkgnd to true");
		r = c.call("new_part", "kind", "field", "name", "Extra");
		String extra = LspJson.str(r.json(), "key");
		check(!r.error && extra != null && extra.startsWith("bg:2400:field:") && Boolean.TRUE.equals(m(r.json()).get("undo")), "on the background: " + r.text());
		statement("set editBkgnd to false");

		// ---- the other kinds
		for (Object[] k : new Object[][] {{"shape", "card:4001:shape:"}, {"panel", "card:4001:panel:"}, {"sprite", "card:4001:sprite:"}, {"emitter2D", "card:4001:emitter2D:"}}) {
			r = c.call("new_part", "kind", k[0], "name", "My " + k[0], "type", "ellipse", "preset", "fire");
			check(!r.error && String.valueOf(LspJson.str(r.json(), "key")).startsWith((String) k[1]), "a " + k[0] + ": " + r.text());
		}

		// ---- delete_part: not while the user has an unsaved script of it, then gone (undo)
		edt(() -> { ScriptEditor.openIn(PCARD.pc, b, -1, false, false, false); ScriptEditor.areaFor(b).replaceAllText("on mouseUp\n  put 1\nend mouseUp"); });
		r = c.call("delete_part", "object", hello);
		check(r.error && r.text().contains("has not saved") && HzMcp.byKey(PCARD.pc.stack, hello) == b, "not deleted while the user edits its script: " + r.text());
		edt(() -> { ScriptArea a = ScriptEditor.areaFor(b); a.replaceAllText(HzMcp.scriptText(b)); a.savedScript(); });
		r = c.call("delete_part", "object", extra);
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("undo")) && HzMcp.byKey(PCARD.pc.stack, extra) == null, "the background field deleted: " + r.text());

		// ---- an icon, the card's picture (shown at once)
		java.awt.image.BufferedImage red = new java.awt.image.BufferedImage(400, 300, java.awt.image.BufferedImage.TYPE_INT_RGB);
		java.awt.Graphics2D g = red.createGraphics();
		g.setColor(java.awt.Color.RED);
		g.fillRect(0, 0, 400, 300);
		g.dispose();
		File png = work.resolve("red.png").toFile();
		javax.imageio.ImageIO.write(red, "png", png);
		r = c.call("import_media", "file", png.getPath(), "as", "icon", "name", "Red");
		res = m(r.json());
		check(!r.error && "ICON".equals(res.get("imported")) && Boolean.FALSE.equals(res.get("undo")) && String.valueOf(res.get("undoNote")).contains("outside"), "an icon: " + r.text());
		r = c.call("screenshot");
		check(rgbAt(r.image, 380, 280) == 0xffffff, "the card is white there");
		r = c.call("import_media", "file", png.getPath(), "as", "picture");
		check(!r.error, "the card's picture: " + r.text());
		r = c.call("screenshot");
		check(rgbAt(r.image, 380, 280) == 0xff0000, "the picture shows at once: " + Integer.toHexString(rgbAt(r.image, 380, 280)));
		// a cursor and a package of assets (a model with its licence) into the app's stack
		java.awt.image.BufferedImage hand = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		File handPng = work.resolve("hand.png").toFile();
		javax.imageio.ImageIO.write(hand, "png", handPng);
		r = c.call("import_media", "file", handPng.getPath(), "as", "cursor", "hotspot", List.of(2, 2));
		check(!r.error && "crsr".equals(m(r.json()).get("imported")) && Boolean.TRUE.equals(m(r.json()).get("live")), "a cursor: " + r.text());
		java.nio.file.Path pack = work.resolve("pack");
		Files.createDirectories(pack.resolve("models"));
		Files.writeString(pack.resolve("LICENSE.txt"), "CC0 1.0 Universal (Creative Commons Zero)\n");
		Files.write(pack.resolve("models/rock.glb"), ObjReader.toGlb("o Rock\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n".getBytes(java.nio.charset.StandardCharsets.UTF_8), null));
		r = c.call("import_package", "package", pack.toString(), "list", true);
		check(!r.error && r.text().contains("models/rock.glb"), "listed here, while attached: " + r.text());
		r = c.call("import_package", "package", pack.toString());
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("live")) && !LspJson.list(r.json(), "nodes3D").isEmpty(), "a package into the app's stack: " + r.text());
		check(Boolean.FALSE.equals(res.get("undo")) && String.valueOf(res.get("undoNote")).contains("outside"), "outside Undo: " + r.text());

		// ---- 3D, a shader
		r = c.call("make_model3d", "preset", "shape/box", "name", "Table", "position", List.of(0, 0, 0));
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("undo")), "a model in the card's 3D space: " + r.text());
		r = c.call("set_node3d", "node", "Table", "props", LspJson.obj("position", List.of(1, 0, 2)));
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("undo")), "moved: " + r.text());
		r = c.call("get_scene3d");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")) && r.text().contains("Table"), "the app's 3D space: " + r.text());
		r = c.call("set_shader3d", "text", HzMcpShaderTest.pulse("255,40,30", "fresnel"));
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("applied")) && Boolean.FALSE.equals(res.get("undo")), "a shader: " + r.text());
		r = c.call("list_shaders3d");
		check(!r.error && r.text().contains("pulse"), "listed: " + r.text());

		// ---- new_card goes to the new card; a part made there without on is on it; delete_card of it goes on to the next
		r = c.call("new_card", "name", "Three");
		res = m(r.json());
		int three = ((Number) res.get("id")).intValue();
		check(!r.error && Boolean.FALSE.equals(res.get("undo")) && LspJson.str(LspJson.map(res, "currentCard"), "name").equals("Three"), "a new card, gone to: " + r.text());
		check(onEdt(() -> PCARD.pc.stack.curCard.id) == three && PCARD.pc.stack.cardIdList.indexOf(three) == 1, "the card window shows it, after card One");
		r = c.call("new_part", "kind", "button", "name", "There");
		check(!r.error && LspJson.str(r.json(), "key").startsWith("card:" + three + ":") && Boolean.TRUE.equals(m(r.json()).get("undo")), "on the new card: " + r.text());
		r = c.call("delete_card", "card", "card:" + three);
		res = m(r.json());
		check(!r.error && ("card:" + three).equals(res.get("deleted")) && "Second".equals(LspJson.str(LspJson.map(res, "currentCard"), "name")), "deleted, on to the next: " + r.text());
		check(onEdt(() -> PCARD.pc.stack.curCard.id) == 4002 && PCARD.pc.stack.cardIdList.size() == 2, "the card window shows card 2");

		// ---- a stack that can't be modified is refused
		edt(() -> PCARD.pc.stack.cantModify = true);
		try {
			r = c.call("new_part", "kind", "button");
			check(r.error && r.text().contains("cantModify"), "refused: " + r.text());
			r = c.call("set_properties", "object", "stack", "properties", LspJson.obj("cantModify", false));
			check(r.error && r.text().contains("cantModify") && PCARD.pc.stack.cantModify, "not unprotected either: " + r.text());
		} finally { edt(() -> PCARD.pc.stack.cantModify = false); }

		// ---- an assistant the user does not let change the stack: refused, asked once
		try (Client d = new Client(work, state, "noedit")) {
			r = d.call("new_card");
			check(r.error && r.text().contains("did not allow"), "not allowed to change: " + r.text());
			r = d.call("set_properties", "object", "stack", "properties", LspJson.obj("name", "X"));
			check(r.error && r.text().contains("did not allow"), "still not: " + r.text());
			r = d.call("get_stack");
			check(!r.error, "it still reads the stack: " + r.text());
		}
		check(editAsked.equals(List.of("live-test (hz mcp) Notes", "noedit (hz mcp) Notes")), "asked once each: " + editAsked);
		check(backups.list().length == 1, "one copy in Stack Backups");

		// ---- the autosave writes the changes, as the user's own edits
		Path xml = notes.toPath().resolve("_stack.xml");
		long saveBy = System.currentTimeMillis() + 15_000;
		while (!(Files.readString(xml).contains("Second") && Files.readString(xml).contains(">Hi<")) && System.currentTimeMillis() < saveBy) Thread.sleep(200);
		check(Files.readString(xml).contains("Second") && Files.readString(xml).contains(">Hi<"), "the autosave wrote the changes");
	}

	/**
	 * hz mcp waits as long as the user takes to answer HyperZebra's question, gives a call up only for the app's own work, and
	 * cancels it first so that it never runs later; a call cancelled while the user is asked does nothing when they answer; the
	 * first authoring change really shows the dialog (LIVE-LINK-SPEC-ja.md §3, §4)
	 */
	static void waiting(Client c, Path work, File state, List<String> editAsked) throws Exception {
		System.setProperty("hz.livelink.keepalive", "200"); // (the app says what a call waits for every 0.2 s)
		check(!c.call("run_script", "script", "global gLate, gCancelled\nput empty into gLate\nput empty into gCancelled").error, "globals emptied");
		try (Client d = new Client(work, state, "slowuser", "-Dhz.livelink.limit=1000")) {
			long t0 = System.currentTimeMillis();
			HzMcpTest.Result r = d.call("run_script", "script", "global gSlow\nput 5 into gSlow");
			long took = System.currentTimeMillis() - t0;
			check(!r.error && took >= 2400, "waited for the user's answer past hz mcp's 1 s limit (" + took + " ms): " + r.text());
			r = c.call("evaluate", "expression", "gSlow");
			check("5".equals(m(r.json()).get("value")), "and then ran: " + r.text());
			// at the limit while the app works: cancelled first (it does not go on later); the message says so, and not "gone"
			t0 = System.currentTimeMillis();
			r = d.call("run_script", "script", "wait 3 seconds\nglobal gLate\nput 1 into gLate", "timeout", 20);
			took = System.currentTimeMillis() - t0;
			check(r.error && r.text().contains("had not finished after 1 s") && r.text().contains("does not run later") && took < 2800,
				"given up at the limit, cancelled (" + took + " ms): " + r.text());
			check(!r.text().contains("is gone"), "not said to be gone: " + r.text());
			r = d.call("get_stack");
			check(!r.error, "the connection is still there: " + r.text());
		}
		Thread.sleep(3000);
		HzMcpTest.Result r = c.call("evaluate", "expression", "gLate");
		check("".equals(m(r.json()).get("value")), "the run given up did not go on: " + r.text());

		// cancelled by the client while the user is asked: answered at once in the app, nothing done when the user then allows it
		try (Client d = new Client(work, state, "slowcancel")) {
			int id = d.send("tools/call", LspJson.obj("name", "run_script", "arguments", LspJson.obj("script", "global gCancelled\nput 1 into gCancelled")));
			Thread.sleep(800);
			d.notification("notifications/cancelled", LspJson.obj("requestId", id, "reason", "test"));
			Thread.sleep(2500); // (the user allows it meanwhile)
			HzMcpTest.Result g = d.call("get_stack"); // (its reply is the next line: none came for the cancelled call)
			check(!g.error, "the next call works: " + g.text());
		}
		r = c.call("evaluate", "expression", "gCancelled");
		check("".equals(m(r.json()).get("value")), "the cancelled run did not run after the user allowed it: " + r.text());

		// the first change to the cards and parts asks with the dialog itself (no decider's answer here): its Allow is clicked
		try (Client d = new Client(work, state, "dialogcheck")) {
			String allow = PCARD.pc.intl.getDialogText("Allow");
			boolean[] seen = {false};
			Thread clicker = new Thread(() -> {
				long end = System.currentTimeMillis() + 30_000;
				while (!seen[0] && System.currentTimeMillis() < end) {
					try {
						SwingUtilities.invokeAndWait(() -> {
							for (java.awt.Window w : java.awt.Window.getWindows()) {
								if (!(w instanceof javax.swing.JDialog) || !w.isShowing()) continue;
								javax.swing.AbstractButton b = findButton(((javax.swing.JDialog) w).getContentPane(), allow);
								if (b != null) { seen[0] = true; b.doClick(); return; }
							}
						});
						Thread.sleep(100);
					} catch (Exception e) { return; }
				}
			}, "Allow clicker");
			clicker.start();
			r = d.call("new_part", "kind", "button", "name", "Asked", "rect", List.of(300, 260, 360, 290));
			clicker.join(5000);
			check(!r.error && seen[0], "the dialog was shown and allowed: " + r.text());
			check(editAsked.get(editAsked.size() - 1).startsWith("dialogcheck (hz mcp) "), "the one asked: " + editAsked);
		}
	}

	static javax.swing.AbstractButton findButton(java.awt.Container c, String text) {
		for (java.awt.Component k : c.getComponents()) {
			if (k instanceof javax.swing.AbstractButton b && text.equals(b.getText())) return b;
			if (k instanceof java.awt.Container cc) {
				javax.swing.AbstractButton b = findButton(cc, text);
				if (b != null) return b;
			}
		}
		return null;
	}

	/** The rest of the tools on the stack open in the app (§5.3-§5.6): reading, running, input, play, saving, copies, other stacks */
	static void remaining(Client c, Path work, File state, List<String> runAsked, List<String> bigAsked, File notes) throws Exception {
		check("Second".equals(onEdt(() -> PCARD.pc.stack.curCard.name)), "on card Second");
		int runAsks = runAsked.size();

		// ---- search_scripts, check_scripts: the app's saved scripts
		HzMcpTest.Result r = c.call("search_scripts", "text", "addUp");
		Map<String, Object> res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("live")) && ((Number) res.get("count")).intValue() >= 1 && r.text().contains("\"key\":\"stack\""), "found in the stack's script: " + r.text());
		r = c.call("check_scripts");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")) && m(r.json()).containsKey("errors"), "checked: " + r.text());

		// ---- run_script: statements, as the message box runs them
		r = c.call("run_script", "script", "global gRS\nput 3 * 4 into gRS");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("ok")), "run_script: " + r.text());
		r = c.call("evaluate", "expression", "gRS");
		check("12".equals(m(r.json()).get("value")), "its global: " + r.text());

		// ---- click, double_click: the app's own click at, the messages of the user's mouse
		r = c.call("new_part", "kind", "button", "name", "Clicker", "rect", List.of(300, 200, 380, 230), "script",
			"on mouseUp\n  global gClicked\n  put \"yes\" into gClicked\nend mouseUp\non mouseDoubleClick\n  global gDouble\n  put \"two\" into gDouble\nend mouseDoubleClick");
		String clicker = LspJson.str(r.json(), "key");
		check(!r.error && clicker != null, "a button to click: " + r.text());
		r = c.call("click", "object", clicker);
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")), "clicked: " + r.text());
		r = c.call("evaluate", "expression", "gClicked");
		check("yes".equals(m(r.json()).get("value")), "its mouseUp ran: " + r.text());
		r = c.call("double_click", "x", 340, "y", 215);
		check(!r.error, "double-clicked: " + r.text());
		r = c.call("evaluate", "expression", "gDouble");
		check("two".equals(m(r.json()).get("value")), "its mouseDoubleClick ran: " + r.text());

		// ---- type_text into a field, press_keys on the card
		r = c.call("new_part", "kind", "field", "name", "Typing", "rect", List.of(20, 200, 200, 240));
		String typing = LspJson.str(r.json(), "key");
		check(!r.error && typing != null, "a field to type into: " + r.text());
		r = c.call("type_text", "field", typing, "text", "Hi!");
		res = m(r.json());
		check(!r.error && "Hi!".equals(res.get("fieldText")) && ((Number) res.get("keys")).intValue() == 3, "typed into it: " + r.text());
		check("Hi!".equals(((OField) HzMcp.byKey(PCARD.pc.stack, typing)).getText()), "the field has it");
		r = c.call("set_script", "object", "card:4002", "script", "on keyDown k\n  global gKey\n  put k into gKey\nend keyDown", "show", false);
		check(!r.error, "a keyDown handler on the card: " + r.text());
		r = c.call("click", "x", 390, "y", 290); // (on the card: the field closes)
		check(!r.error, "clicked on the card: " + r.text());
		r = c.call("press_keys", "keys", List.of("x"));
		check(!r.error, "pressed x: " + r.text());
		r = c.call("evaluate", "expression", "gKey");
		check("x".equals(m(r.json()).get("value")), "the card's keyDown had it: " + r.text());
		r = c.call("drag", "from", List.of(390, 280), "to", List.of(395, 290));
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("ok")), "dragged: " + r.text());
		// a drag by the model, never the OS pointer (PointerUI.modelDrag): a mouseDown handler that follows the mouse moves its button along
		r = c.call("new_part", "kind", "button", "name", "Dragger", "rect", List.of(100, 240, 160, 270), "script",
			"on mouseDown\n  repeat while the mouse is down\n    set the loc of me to the mouseLoc\n  end repeat\nend mouseDown");
		check(!r.error, "a button that follows the mouse: " + r.text());
		r = c.call("drag", "from", List.of(130, 255), "to", List.of(220, 280));
		check(!r.error, "dragged it: " + r.text());
		r = c.call("evaluate", "expression", "the loc of card button \"Dragger\"");
		check("220,280".equals(m(r.json()).get("value")), "it followed the drag to its end: " + r.text());
		// the input tools are the browse tool's: with another tool chosen they do nothing
		r = c.call("run_script", "script", "choose button tool");
		check(!r.error, "the button tool: " + r.text());
		r = c.call("click", "x", 390, "y", 290);
		check(r.error && r.text().contains("browse tool"), "a click is refused with another tool: " + r.text());
		r = c.call("run_script", "script", "choose browse tool");
		check(!r.error, "the browse tool again: " + r.text());

		// ---- play: the real clock, keys held for keyHeld (added to the user's), let go afterwards
		r = c.call("edit_script", "object", "stack", "old_text", "on addUp a, b", "new_text",
			"on idle\n  global gHeld\n  if keyHeld(\"space\") then put \"held\" into gHeld\n  pass idle\nend idle\non addUp a, b", "show", false);
		check(!r.error, "an idle handler: " + r.text());
		long t0 = System.currentTimeMillis();
		r = c.call("play", "seconds", 1, "keys", List.of("space"));
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("live")) && ((Number) res.get("seconds")).doubleValue() >= 0.9 && System.currentTimeMillis() - t0 >= 900, "played a second: " + r.text());
		r = c.call("evaluate", "expression", "gHeld");
		check("held".equals(m(r.json()).get("value")), "keyHeld(space) was true meanwhile: " + r.text());
		check(LiveRun.heldKeys() == null, "the keys are let go");
		r = c.call("run_script", "script", "global gHeld\nput empty into gHeld\nwait 20 ticks");
		r = c.call("evaluate", "expression", "gHeld");
		check("".equals(m(r.json()).get("value")), "not held afterwards: " + r.text());
		check(runAsked.size() == runAsks, "the input and play asked nothing more (asked once for runs): " + runAsked);

		// ---- screenshot's view: the card's 3D space from another place (the user's camera stays)
		r = c.call("screenshot", "card", "card:4001", "view", "front");
		check(!r.error && r.image != null && "One".equals(m(r.json()).get("name")), "a view of the 3D space: " + r.text());

		// ---- save_stack: the app's autosave now
		r = c.call("save_stack");
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("live")), "saved: " + r.text());
		check(Files.readString(notes.toPath().resolve("_stack.xml")).contains("Clicker"), "the file has the new button");

		// ---- run_tests, godot_check, godot_export: on a copy as the app has it now
		r = c.call("run_tests", "text", "on testTwice\n  assertEqual 8, twice(4)\nend testTwice");
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("live")) && Boolean.TRUE.equals(res.get("ok")), "the tests passed on the copy: " + r.text());
		check(String.valueOf(res.get("stack")).contains("as HyperZebra has it now"), "the copy is said to be the app's stack as it is: " + res.get("stack"));
		r = c.call("godot_check");
		check(!r.error && Boolean.TRUE.equals(m(r.json()).get("live")), "checked for Godot: " + r.text());
		r = c.call("godot_export", "folder", "NotesGodot");
		check(!r.error && new File(work.toFile(), "NotesGodot/project.godot").isFile(), "exported beside the stack: " + r.text());
		r = c.call("export_stack", "format", "hypercard", "to", "Notes HC");
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("live")) && new File(String.valueOf(res.get("file"))).isFile(), "a HyperCard stack from the app's copy: " + r.text());
		check(String.valueOf(res.get("stack")).contains("as HyperZebra has it now"), "the app's stack as it is: " + res.get("stack"));

		// ---- godot_import: asked each time; the stack copied, closed, written, opened again
		r = c.call("godot_import", "folder", "NotesGodot");
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("imported")) && "Notes".equals(res.get("stack")) && res.get("kept") != null, "imported, opened again: " + r.text());
		check(bigAsked.equals(List.of("godot live-test (hz mcp) Notes")), "the user was asked: " + bigAsked);
		check(onEdt(() -> PCARD.pc.stack != null && "Notes".equals(PCARD.pc.stack.name)), "Notes is in front again");

		// ---- reset_stack: back to the copy made before the first change (the user asked each time), the stack now kept first
		r = c.call("reset_stack");
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("reverted")) && "Notes".equals(res.get("stack")) && new File((String) res.get("kept")).isDirectory(), "put back: " + r.text());
		check(bigAsked.size() == 2 && bigAsked.get(1).equals("revert live-test (hz mcp) Notes"), "asked: " + bigAsked);
		check(onEdt(() -> "Two".equals(PCARD.pc.stack.GetCardbyId(4002).name) && HzMcp.byKey(PCARD.pc.stack, clicker) == null), "as it was before the first change");
		try (Client d = new Client(work, state, "noreset")) {
			r = d.call("reset_stack");
			check(r.error && r.text().contains("did not let"), "the user said no: " + r.text());
		}
		check(bigAsked.size() == 3, "asked: " + bigAsked);

		// ---- new_stack, open_stack: asked once per stack; the app opens them as the user does
		File other = work.resolve("Other.hzb").toFile();
		r = c.call("new_stack", "path", other.getPath(), "width", 640, "height", 480);
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("created")) && other.isFile() && String.valueOf(res.get("path")).endsWith("Other.hzb"), "made and opened: " + r.text());
		check(onEdt(() -> PCARD.pc.stack.width == 640), "the new stack is in front");
		r = c.call("open_stack", "path", notes.getPath());
		res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("opened")) && "Notes".equals(res.get("stack")), "Notes opened again: " + r.text());
		check(bigAsked.subList(3, bigAsked.size()).equals(List.of("new live-test (hz mcp) Other.hzb", "open live-test (hz mcp) Notes.hzb")), "asked: " + bigAsked);
		r = c.call("open_stack", "path", notes.getPath());
		check(!r.error && Boolean.FALSE.equals(m(r.json()).get("opened")), "in front already: " + r.text());
	}

	/** run_handler and evaluate on the stack open in the app (LiveRun) */
	static void runs(Client c, Path work, File state, List<String> runAsked) throws Exception {
		TTalk.ScriptErrorListener keptListener = TTalk.scriptErrorListener; // (the app's error log: AppErrorLog)
		HzMcpTest.Result r = c.call("set_script", "object", "stack", "script", RUNS_SCRIPT, "show", false);
		check(!r.error && ((List<?>) m(r.json()).get("problems")).isEmpty(), "the stack's handlers for the runs: " + r.text());
		check(runAsked.equals(List.of("live-test (hz mcp) Notes")), "asked about runs once, at go_card (it runs the stack's handlers): " + runAsked);

		// ---- a handler, a function, expressions with the app's globals; asked once
		r = c.call("run_handler", "message", "addUp", "args", List.of(2, 3));
		Map<String, Object> res = m(r.json());
		check(!r.error && Boolean.TRUE.equals(res.get("live")) && Boolean.TRUE.equals(res.get("ok")) && "5".equals(res.get("value")), "addUp 2, 3: " + r.text());
		check("Two".equals(LspJson.str(LspJson.map(res, "card"), "name")), "on card Two: " + r.text());
		check(runAsked.equals(List.of("live-test (hz mcp) Notes")), "not asked again: " + runAsked);
		r = c.call("run_handler", "message", "twice", "args", List.of(21), "function", true);
		check(!r.error && "42".equals(m(r.json()).get("value")), "twice(21): " + r.text());
		r = c.call("run_handler", "message", "setG");
		check(!r.error, "setG: " + r.text());
		r = c.call("evaluate", "expression", "gLive * 6 + twice(1) + the number of cards");
		check(!r.error && "46".equals(m(r.json()).get("value")), "an expression with the app's global and the stack's function: " + r.text());
		check(runAsked.size() == 1, "asked once: " + runAsked);

		// ---- dialogs: the replies, else the default; no window; the message box
		r = c.call("run_handler", "message", "greet", "replies", List.of("No", LspJson.obj("button", "OK", "text", "Hanako")));
		res = m(r.json());
		check(!r.error && res.get("dialogs").equals(List.of("answer: Hello? [No, Yes] -> No", "ask: Your name? -> OK \"Hanako\"")), "the dialogs took the replies: " + r.text());
		check(List.of("No").equals(res.get("messageBox")), "the message box's line: " + r.text());
		check("No".equals(onEdt(() -> GMsg.area.getText())), "the user's message box shows it: " + onEdt(() -> GMsg.area.getText()));
		r = c.call("evaluate", "expression", "field \"Note\"");
		check("Hanako".equals(m(r.json()).get("value")), "ask's text went into the field: " + r.text());
		r = c.call("run_handler", "message", "greet");
		check(!r.error && m(r.json()).get("dialogs").equals(List.of("answer: Hello? [No, Yes] -> Yes", "ask: Your name? -> OK \"Taro\"")), "no replies: the defaults: " + r.text());

		// ---- a script error: its place for the assistant; no error dialog in the app; the line marked for the Script Editor
		java.util.function.IntSupplier keptDialog = TTalk.errorDialogForTest;
		boolean keptLock = TTalk.lockErrorDialogs;
		TTalk.errorDialogForTest = null; // (as in the app the user has: an error shows the dialog - not for a live run)
		TTalk.lockErrorDialogs = false;
		try {
			r = c.call("run_handler", "message", "broken");
			res = m(r.json());
			Map<String, Object> error = LspJson.map(res, "error");
			int line = java.util.Arrays.asList(RUNS_SCRIPT.split("\n")).indexOf("  put field \"Nowhere\" into x") + 1;
			check(r.error && Boolean.FALSE.equals(res.get("ok")) && error != null && "stack".equals(error.get("key"))
				&& ((Number) error.get("line")).intValue() == line && String.valueOf(error.get("handlers")).contains("broken"), "the error, where: " + r.text());
			check(PCARD.pc.stack.lastErrorLine == line - 1, "the Script Editor marks the line: " + PCARD.pc.stack.lastErrorLine);
			r = c.call("run_handler", "message", "noSuchMessage");
			check(r.error && r.text().contains("noSuchMessage"), "a message no handler takes: " + r.text());
		} finally {
			TTalk.errorDialogForTest = keptDialog;
			TTalk.lockErrorDialogs = keptLock;
		}
		r = c.call("run_handler", "message", "itemFour");
		check(!r.error && r.text().contains("There is no item 4"), "the run's warnings: " + r.text());

		// ---- the time limit stops a run that never ends
		long t0 = System.currentTimeMillis();
		r = c.call("run_handler", "message", "spin", "timeout", 1);
		res = m(r.json());
		check(r.error && Boolean.TRUE.equals(LspJson.map(res, "error").get("timedOut")) && System.currentTimeMillis() - t0 < 9000, "stopped at the time limit: " + r.text());
		r = c.call("evaluate", "expression", "1 + 1");
		check(!r.error && "2".equals(m(r.json()).get("value")), "the app runs again: " + r.text());

		// ---- the client's cancel stops it at once; the cancelled call gets no answer, the next one does
		int spinId = c.send("tools/call", LspJson.obj("name", "run_handler", "arguments", LspJson.obj("message", "spin", "timeout", 60)));
		long by = System.currentTimeMillis() + 15_000;
		while (LiveRun.standingIn() == null && System.currentTimeMillis() < by) Thread.sleep(20);
		check(LiveRun.standingIn() != null, "the run is going on in the app");
		Thread.sleep(300);
		t0 = System.currentTimeMillis();
		c.notification("notifications/cancelled", LspJson.obj("requestId", spinId));
		r = c.call("evaluate", "expression", "1 + 2");
		check(!r.error && "3".equals(m(r.json()).get("value")) && System.currentTimeMillis() - t0 < 9000, "cancelled, then the next call: " + r.text());

		// ---- the script thread busy (the user's own handler) for all the time limit: dropped, and it never runs
		java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(1);
		TTalk.runOnScriptThread(() -> { busy.countDown(); try { Thread.sleep(3000); } catch (InterruptedException e) { } });
		check(busy.await(10, java.util.concurrent.TimeUnit.SECONDS), "the script thread is busy");
		r = c.call("run_handler", "message", "mark", "timeout", 1);
		check(r.error && r.text().contains("Did not start"), "dropped: " + r.text());
		r = c.call("evaluate", "expression", "gMarked is \"yes\"", "timeout", 10);
		check(!r.error && "false".equals(m(r.json()).get("value")), "the dropped run never ran: " + r.text());
		r = c.call("run_handler", "message", "mark");
		r = c.call("evaluate", "expression", "gMarked is \"yes\"");
		check("true".equals(m(r.json()).get("value")), "a run that starts does: " + r.text());

		// ---- a go; the card after it, with a picture
		r = c.call("run_handler", "message", "goOne", "screenshot", true);
		check(!r.error && "One".equals(LspJson.str(LspJson.map(m(r.json()), "card"), "name")) && r.image != null, "went to card One, a picture: " + r.text());
		check("One".equals(onEdt(() -> PCARD.pc.stack.curCard.name)), "the user's window shows card One");

		// ---- the app's hooks as they were
		check(LiveRun.standingIn() == null && TTalk.scriptErrorListener == keptListener && keptListener != null && TalkWarnings.listener == null && TTalk.errorDialogForTest == keptDialog,
			"nothing of the runs is left in the app");

		// ---- another assistant the user lets connect but not run anything: refused, asked once
		try (Client d = new Client(work, state, "norun")) {
			r = d.call("run_handler", "message", "addUp", "args", List.of(1, 2));
			check(r.error && r.text().contains("did not allow"), "not allowed to run: " + r.text());
			r = d.call("evaluate", "expression", "1 + 1");
			check(r.error && r.text().contains("did not allow"), "still not: " + r.text());
			r = d.call("get_script", "object", "stack");
			check(!r.error && r.texts.get(1).contains("on addUp"), "it still reads scripts: " + r.text());
		}
		check(runAsked.equals(List.of("live-test (hz mcp) Notes", "norun (hz mcp) Notes")), "asked once each: " + runAsked);
	}

	public static void main(String[] args) throws Exception {
		if (GraphicsEnvironment.isHeadless()) { TestSkip.whole("the live link's test needs the card window and the Script Editor (a display)"); return; }
		Path work = Files.createTempDirectory("hz-live-link");
		Files.createDirectories(work.resolve("home"));
		File state = work.resolve("state").toFile();
		state.mkdirs();
		System.setProperty("hz.state.dir", state.getAbsolutePath()); // (before anything asks for the state folder: hz mcp gets the same)
		File notes = HzMcpTest.buildNotes(work.toFile());

		// the user's answers: "Don't Allow" for the assistant called "nope", "Allow" for the others; no runs for "norun";
		// everything else allowed
		List<String> asked = new CopyOnWriteArrayList<>(), runAsked = new CopyOnWriteArrayList<>(), editAsked = new CopyOnWriteArrayList<>(),
			bigAsked = new CopyOnWriteArrayList<>();
		Sandbox.decider = r -> {
			if (Sandbox.AI_OPEN.equals(r.verb) || Sandbox.AI_NEW_STACK.equals(r.verb) || Sandbox.AI_GODOT_IMPORT.equals(r.verb) || Sandbox.AI_REVERT.equals(r.verb)) {
				String what = Sandbox.AI_OPEN.equals(r.verb) ? "open" : Sandbox.AI_NEW_STACK.equals(r.verb) ? "new" : Sandbox.AI_GODOT_IMPORT.equals(r.verb) ? "godot" : "revert";
				bigAsked.add(what + " " + r.requester + " " + new File(r.subject.split("\n")[0]).getName());
				return r.requester.startsWith("noreset") ? Sandbox.Answer.DENY : Sandbox.Answer.ALLOW_ONCE;
			}
			if (Sandbox.AI_SETTINGS.equals(r.verb) || Sandbox.AI_INSTALL.equals(r.verb)) {
				boolean install = Sandbox.AI_INSTALL.equals(r.verb);
				ownAsked.add((install ? "install " : "settings ") + r.subject.split("\n")[0]);
				return !install || installAllowed ? Sandbox.Answer.ALLOW_ONCE : Sandbox.Answer.DENY;
			}
			if (Sandbox.AI_EDIT.equals(r.verb)) {
				editAsked.add(r.requester + " " + r.subject);
				if (r.requester.startsWith("dialogcheck")) return null; // (the dialog itself: waiting() clicks its Allow)
				return r.requester.startsWith("noedit") ? Sandbox.Answer.DENY : Sandbox.Answer.ALLOW_ONCE;
			}
			if (Sandbox.AI_RUN.equals(r.verb)) {
				// a user who takes a while to answer (longer than hz mcp's time limit in waiting())
				if (r.requester.startsWith("slow")) try { Thread.sleep(2500); } catch (InterruptedException e) { return Sandbox.Answer.DENY; }
				runAsked.add(r.requester + " " + r.subject);
				return r.requester.startsWith("norun") ? Sandbox.Answer.DENY : Sandbox.Answer.ALLOW_ONCE;
			}
			if (!Sandbox.AI_CONNECT.equals(r.verb)) return Sandbox.Answer.ALLOW_FOLDER;
			asked.add(r.requester);
			return r.requester.startsWith("nope") ? Sandbox.Answer.DENY : Sandbox.Answer.ALLOW_ONCE;
		};

		new Thread(() -> { try { PCARD.main(new String[] {notes.getPath()}); } catch (Exception e) { e.printStackTrace(); } }, "app").start();
		long t0 = System.currentTimeMillis();
		while (PCARD.pc == null || PCARD.pc.stack == null || PCARD.pc.stack.curCard == null || !"Notes".equals(PCARD.pc.stack.name) || !TTalk.idle) {
			Thread.sleep(100);
			check(System.currentTimeMillis() - t0 < 60_000, "the app opened the stack");
		}
		Thread.sleep(500);
		TTalk.errorDialogForTest = () -> 0;
		TTalk.lockErrorDialogs = true;
		File connection = new File(state, LiveLink.FILE_NAME);
		try {
			// ---- off until the user turns it on
			check(!LiveLink.isOn() && !connection.exists(), "nothing listens at first");
			try (Client c = new Client(work, state, "live-test")) {
				HzMcpTest.Result r = c.call("get_stack");
				check(r.error && r.text().contains("Allow AI Assistant Connections"), "--attach before it is on: what the user turns on: " + r.text());
			}

			// ---- the Script Editor, open on the background button; its File menu turns the link on
			OObject btn = button();
			edt(() -> ScriptEditor.openIn(PCARD.pc, btn, -1, false, false, false));
			ScriptEditor editor = PCARD.pc.stack.scriptEditor;
			check(editor != null, "the Script Editor is open");
			JCheckBoxMenuItem item = onEdt(() -> {
				JMenuBar bar = editor.getJMenuBar();
				for (int i = 0; i < bar.getMenuCount(); i++) {
					JMenu menu = bar.getMenu(i);
					for (int j = 0; menu != null && j < menu.getItemCount(); j++)
						if (menu.getItem(j) instanceof JCheckBoxMenuItem cb && cb.getText().equals(PCARD.pc.intl.getText("Allow AI Assistant Connections"))) return cb;
				}
				return null;
			});
			check(item != null && !item.isSelected(), "File ▸ Allow AI Assistant Connections, not checked");
			edt(item::doClick);
			check(LiveLink.isOn() && item.isSelected() && LiveLink.allowed(), "on and remembered");
			check(connection.isFile(), "the connection file is written");
			Map<String, Object> info = m(LspJson.parse(Files.readString(connection.toPath())));
			int port = ((Number) info.get("port")).intValue();
			String token = (String) info.get("token");
			check(token.length() == 64 && port > 0, "a port and a 256-bit token: " + info);
			try {
				String perms = java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(connection.toPath()));
				check(perms.equals("rw-------"), "the user's alone: " + perms);
			} catch (UnsupportedOperationException e) { /* (not POSIX) */ }
			check(!Sandbox.allowFile(connection, Sandbox.Access.READ, "Notes"), "a stack may not read it (HyperZebra's own file)");

			// ---- turned away: a web page's HTTP request, a wrong token
			try (Socket s = new Socket(InetAddress.getLoopbackAddress(), port)) {
				s.getOutputStream().write("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
				s.setSoTimeout(5000);
				check(new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine() == null, "HTTP: closed with no answer");
			}
			try (Socket s = new Socket(InetAddress.getLoopbackAddress(), port)) {
				s.getOutputStream().write((LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", 1, "method", "hello", "params",
					LspJson.obj("token", "0".repeat(64), "client", "intruder", "protocol", 1))) + "\n").getBytes(StandardCharsets.UTF_8));
				s.setSoTimeout(5000);
				BufferedReader rd = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
				String line = rd.readLine();
				check(line != null && line.contains("\"error\"") && line.contains("token"), "a wrong token: refused: " + line);
				check(rd.readLine() == null, "and closed");
			}
			check(asked.isEmpty(), "the user was not asked for those: " + asked);

			// ---- the user says no: the assistant is told, and the answer holds for the session
			try (Client c = new Client(work, state, "nope")) {
				HzMcpTest.Result r = c.call("attach_app");
				check(r.error && r.text().contains("did not allow"), "not allowed: " + r.text());
				r = c.call("get_stack");
				check(r.error && r.text().contains("did not allow"), "still not: " + r.text());
			}
			check(asked.size() == 1 && asked.get(0).equals("nope (hz mcp)"), "asked once, by the client's name: " + asked);

			try (Client c = new Client(work, state, "live-test")) {
				// ---- the structure and scripts, as hz mcp's own tools give them
				HzMcpTest.Result r = c.call("get_stack");
				check(!r.error, "get_stack: " + r.text());
				Map<String, Object> st = m(r.json());
				check(Boolean.TRUE.equals(st.get("live")) && "Notes".equals(st.get("stack")) && ((Number) st.get("cardCount")).intValue() == 2, "the open stack: " + r.text());
				check(String.valueOf(st.get("path")).endsWith("Notes.hzb"), "its file as the user knows it: " + st.get("path"));
				check(asked.size() == 2 && asked.get(1).equals("live-test (hz mcp)"), "the user was asked about this one: " + asked);
				r = c.call("get_card");
				Map<String, Object> card = m(r.json());
				check(!r.error && "One".equals(card.get("name")) && r.text().contains("\"Note\""), "the current card with its background field: " + r.text());
				r = c.call("list_scripts");
				check(!r.error && r.text().contains("bg:2400:button:2") && !r.text().contains("unsavedChanges"), "the scripts: " + r.text());
				r = c.call("get_script", "object", "bg:2400:button:2");
				check(!r.error && r.texts.get(1).equals("on mouseUp\n  go next card\nend mouseUp"), "the button's script: " + r.text());
				// ---- the resources read the app's stack too; save data and the access check on it, the session-only tools refused
				String res = String.valueOf(c.request("resources/read", LspJson.obj("uri", "hyperzebra://script/bg:2400:button:2")));
				check(res.contains("go next card"), "the script resource: the app's: " + res);
				res = String.valueOf(c.request("resources/read", LspJson.obj("uri", "hyperzebra://stack")));
				check(res.contains("Notes.hzb") && res.contains("live"), "the stack resource: the app's: " + res);
				r = c.call("get_save_data");
				check(!r.error && r.text().contains("saveId"), "the user's save data, read: " + r.text());
				r = c.call("set_save_data", "values", LspJson.obj("best", 1));
				check(r.error && r.text().contains("Save Data"), "the user's save data is theirs to change: " + r.text());
				r = c.call("check_access", "card", "1");
				check(!r.error && r.text().contains("\"reads\""), "the access check on the app's card: " + r.text());
				r = c.call("list_changes");
				check(r.error && r.text().contains("Undo"), "no list of the server's changes while attached: " + r.text());

				// ---- set_script: in the open tab at once, kept in the history, marked for the autosave
				String newer = "on mouseUp\n  go prev card\nend mouseUp";
				r = c.call("set_script", "object", "bg:2400:button:2", "script", newer);
				check(!r.error, "set_script: " + r.text());
				Map<String, Object> set = m(r.json());
				check(Boolean.TRUE.equals(set.get("changed")) && Boolean.TRUE.equals(set.get("shown")) && ((List<?>) set.get("problems")).isEmpty(), "changed, shown, no problems: " + r.text());
				check(HzMcp.scriptText(button()).equals(newer), "the button has it");
				String[] tab = onEdt(() -> { ScriptArea a = ScriptEditor.areaFor(button()); return new String[] {a == null ? null : a.getText(), a == null ? null : String.valueOf(a.saved)}; });
				check(newer.equals(tab[0]) && "true".equals(tab[1]), "the open tab shows it, saved: " + tab[0] + " " + tab[1]);
				ScriptHistory h = ScriptHistory.of(PCARD.pc.stack);
				ScriptHistory.Save last = h.saves.get(h.saves.size() - 1);
				ScriptHistory.Change change = last.changes.get(0);
				check(change.before.contains("go next card") && change.after.equals(newer), "the history keeps what it replaced");
				// the app's autosave writes it, as the user's own edit
				Path xml = notes.toPath().resolve("_stack.xml");
				long saveBy = System.currentTimeMillis() + 15_000;
				while (!Files.readString(xml).contains("go prev card") && System.currentTimeMillis() < saveBy) Thread.sleep(200);
				check(Files.readString(xml).contains("go prev card"), "the autosave wrote the stack");

				// problems are given as the Script Editor finds them
				r = c.call("set_script", "object", "bg:2400:button:2", "script", "on mouseUp\n  if x then\nend mouseUp", "show", false);
				check(!r.error && !((List<?>) m(r.json()).get("problems")).isEmpty(), "a mistake's problems: " + r.text());

				// ---- the user is editing: their unsaved text is not overwritten
				edt(() -> ScriptEditor.areaFor(button()).replaceAllText("on mouseUp\n  beep\nend mouseUp"));
				check(!onEdt(() -> ScriptEditor.areaFor(button()).saved), "the user's edit is unsaved");
				r = c.call("set_script", "object", "bg:2400:button:2", "script", newer);
				check(r.error && r.text().contains("has not saved"), "not overwritten: " + r.text());
				check(onEdt(() -> ScriptEditor.areaFor(button()).getText()).contains("beep"), "the user's text stays");
				r = c.call("get_script", "object", "bg:2400:button:2");
				check(!r.error && Boolean.TRUE.equals(m(r.json()).get("editorHasUnsavedEdits")) && r.texts.get(1).contains("if x then"), "get_script: the saved script, and a note: " + r.text());
				r = c.call("list_scripts");
				check(r.text().contains("editorHasUnsavedEdits"), "list_scripts says so too: " + r.text());
				edt(() -> { ScriptArea a = ScriptEditor.areaFor(button()); a.replaceAllText(HzMcp.scriptText(button())); a.savedScript(); });
				r = c.call("set_script", "object", "bg:2400:button:2", "script", newer);
				check(!r.error && HzMcp.scriptText(button()).equals(newer), "after the user saved or discarded: changed");

				// ---- edit_script on the card (not open in the editor: show false keeps it out)
				r = c.call("set_script", "object", "card:4001", "script", "on openCard\n  put 1 into x\nend openCard", "show", false);
				check(!r.error && Boolean.FALSE.equals(m(r.json()).get("shown")), "a card script, not shown: " + r.text());
				r = c.call("edit_script", "object", "card:4001", "old_text", "put 1 into x", "new_text", "put 2 into x");
				check(!r.error && ((Number) m(r.json()).get("replaced")).intValue() == 1, "edit_script: " + r.text());
				check(HzMcp.scriptText(PCARD.pc.stack.GetCardbyId(4001)).contains("put 2 into x"), "the card has it");
				r = c.call("set_script", "object", "card:4001", "script", "on openCard\n  put 2 into x\nend openCard");
				check(!r.error && Boolean.FALSE.equals(m(r.json()).get("changed")), "the same script again: nothing changes: " + r.text());

				// ---- go_card and screenshot: the user's card window
				r = c.call("go_card", "card", "Two");
				check(!r.error && r.text().contains("\"Two\"") && "Two".equals(PCARD.pc.stack.curCard.name), "went to card Two: " + r.text());
				r = c.call("screenshot", "scale", 2);
				check(!r.error && r.image != null, "a screenshot: " + r.text());
				java.awt.image.BufferedImage shot = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(r.image));
				check(shot.getWidth() == 800 && shot.getHeight() == 600, "the card at scale 2: " + shot.getWidth() + "x" + shot.getHeight());
				check(m(r.json()).get("name").equals("Two"), "of card Two: " + r.text());

				runs(c, work, state, runAsked);
				authoring(c, work, state, editAsked, notes);
				remaining(c, work, state, runAsked, bigAsked, notes);
				waiting(c, work, state, editAsked);
				debugAndEdits(c);
				mediaAndText(c, work);
				languagesAndExtensions(c, work);
				historyAndTouch(c);
				userFocus(c);

				// ---- stack-free tools still work here
				r = c.call("search_reference", "query", "go");
				check(!r.error, "search_reference still works: " + r.text());

				// ---- detach, attach again: not asked again this session
				r = c.call("detach_app");
				check(!r.error && Boolean.FALSE.equals(m(r.json()).get("attached")), "detached: " + r.text());
				r = c.call("get_stack");
				check(r.error && r.text().contains("open_stack"), "the working copy again (none open): " + r.text());
				r = c.call("attach_app");
				check(!r.error && Boolean.TRUE.equals(m(r.json()).get("attached")) && r.text().contains("\"Notes\""), "attached again: " + r.text());
				check(asked.size() == 8, "not asked again (the others: norun, noedit, noreset, slowuser, slowcancel, dialogcheck): " + asked);

				// ---- turned off: the connections go, the file goes, the assistant is told
				edt(item::doClick);
				check(!LiveLink.isOn() && !connection.exists() && !LiveLink.allowed(), "off, the file removed, remembered");
				r = c.call("get_stack");
				check(r.error && (r.text().contains("gone") || r.text().contains("Allow AI Assistant Connections")), "told it is gone: " + r.text());
			}
		} finally {
			LiveLink.stop();
		}
		System.out.println("LiveLinkTest OK");
		System.exit(0);
	}
}
