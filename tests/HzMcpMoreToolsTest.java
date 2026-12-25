import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's protocol additions and the tools that came with them: a ping answered while a run goes on, a run stopped by
 * notifications/cancelled (no reply for it, the server goes on), progress notifications for play and run_tests, the
 * resources (the HyperZebraTalk reference, the open stack, a script) and prompts, search_reference, run_tests (the tools'
 * unsaved changes in the stack it tests, the stack's file untouched), godot_check/godot_export/godot_import, and the input
 * tools (type_text and press_keys through keyDown, drag followed by a mouseDown loop, double_click), and convert_hypercard.
 * Everything is under a temporary folder.
 */
public class HzMcpMoreToolsTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	@SuppressWarnings("unchecked")
	static Map<String, Object> line(HzMcpTest.Client c) throws Exception {
		String l = c.out.readLine();
		check(l != null, "a line from the server");
		return (Map<String, Object>) LspJson.parse(l);
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-more");
		Files.createDirectories(work.resolve("home"));
		File calc = work.resolve("Calc.hzb").toFile();

		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			Map<String, Object> init = c.request("initialize", LspJson.obj("protocolVersion", "2025-06-18"));
			Map<String, Object> caps = LspJson.map(LspJson.map(init, "result"), "capabilities");
			check(caps.containsKey("resources") && caps.containsKey("prompts"), "resources and prompts offered: " + init);
			String tools = LspJson.write(c.request("tools/list", LspJson.obj()));
			for (String n : List.of("run_tests", "search_reference", "godot_check", "godot_export", "godot_import"))
				check(tools.contains("\"" + n + "\""), "the tool " + n + " is listed");

			HzMcpTest.Result r = c.call("new_stack", "path", calc.getPath());
			check(!r.error, "made: " + r.text());
			byte[] fileBefore = Files.readAllBytes(calc.toPath());

			// ---- a ping while a run goes on; the run cancelled: no reply for it, the server goes on
			c.send(LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", 901, "method", "tools/call",
				"params", LspJson.obj("name", "run_script", "arguments", LspJson.obj("script", "repeat forever\n  add 1 to x\nend repeat", "timeout", 60)))));
			c.send(LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", 902, "method", "ping")));
			Map<String, Object> m = line(c);
			check(((Number) m.get("id")).intValue() == 902, "the ping is answered while the run goes on: " + m);
			c.send(LspJson.write(LspJson.obj("jsonrpc", "2.0", "method", "notifications/cancelled", "params", LspJson.obj("requestId", 901, "reason", "test"))));
			c.send(LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", 903, "method", "tools/call",
				"params", LspJson.obj("name", "evaluate", "arguments", LspJson.obj("expression", "6 * 7")))));
			long started = System.nanoTime();
			m = line(c);
			check(((Number) m.get("id")).intValue() == 903 && LspJson.write(m).contains("42"), "no reply for the cancelled run; the next request answered: " + m);
			check(System.nanoTime() - started < 20_000_000_000L, "the cancel stopped the run (not the 60 s limit)");

			// ---- progress: play with a token
			c.send(LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", 904, "method", "tools/call",
				"params", LspJson.obj("name", "play", "arguments", LspJson.obj("seconds", 3), "_meta", LspJson.obj("progressToken", "p1")))));
			List<Map<String, Object>> notes = new ArrayList<>();
			for (m = line(c); m.get("id") == null; m = line(c)) notes.add(m);
			check(((Number) m.get("id")).intValue() == 904, "play's reply: " + m);
			check(!notes.isEmpty() && "notifications/progress".equals(LspJson.str(notes.get(notes.size() - 1), "method")), "progress notifications: " + notes);
			Map<String, Object> last = LspJson.map(notes.get(notes.size() - 1), "params");
			check("p1".equals(last.get("progressToken")) && LspJson.num(last, "progress", 0) == 3 && LspJson.num(last, "total", 0) == 3, "the last says 3 of 3 seconds: " + last);

			// ---- resources and prompts
			Map<String, Object> res = LspJson.map(c.request("resources/list", LspJson.obj()), "result");
			String list = LspJson.write(res);
			check(list.contains("hyperzebra://stack") && list.contains("hyperzebra://reference/cmd"), "resources: " + list);
			check(LspJson.write(c.request("resources/templates/list", LspJson.obj())).contains("hyperzebra://script/{key}"), "a template for scripts");
			Object read = c.request("resources/read", LspJson.obj("uri", "hyperzebra://reference/cmd"));
			check(LspJson.write(read).contains("## sort"), "the commands of the reference: " + LspJson.write(read).substring(0, 200));
			r = c.call("set_script", "object", "stack", "script", "function addUp a, b\n  return a + b\nend addUp");
			check(!r.error, "a function: " + r.text());
			read = c.request("resources/read", LspJson.obj("uri", "hyperzebra://script/stack"));
			check(LspJson.write(read).contains("function addUp"), "a script as a resource (the working copy's): " + LspJson.write(read));
			Map<String, Object> bad = c.request("resources/read", LspJson.obj("uri", "hyperzebra://nothing"));
			check(bad.get("error") != null, "no such resource: an error: " + bad);
			String prompts = LspJson.write(c.request("prompts/list", LspJson.obj()));
			check(prompts.contains("build_stack") && prompts.contains("write_tests"), "prompts: " + prompts);
			Map<String, Object> p = c.request("prompts/get", LspJson.obj("name", "build_stack", "arguments", LspJson.obj("idea", "a vocabulary quiz")));
			check(LspJson.write(p).contains("a vocabulary quiz") && LspJson.write(p).contains("new_stack"), "the prompt with its idea: " + p);
			check(c.request("prompts/get", LspJson.obj("name", "build_stack")).get("error") != null, "a prompt without what it needs: an error");

			// ---- search_reference
			r = c.call("search_reference", "query", "sort lines", "limit", 2);
			check(!r.error && r.text().contains("sort lines|items") && r.text().contains("```"), "found with its syntax and example: " + r.text());

			// ---- run_tests: the unsaved function is in the stack tested; a failure's message and line; progress per test
			c.send(LspJson.write(LspJson.obj("jsonrpc", "2.0", "id", 905, "method", "tools/call",
				"params", LspJson.obj("name", "run_tests", "arguments", LspJson.obj("text", String.join("\n",
					"on testAdd", "  assertEqual addUp(2, 2), 4", "end testAdd",
					"on testWrong", "  assertEqual addUp(2, 2), 5, \"wrong on purpose\"", "end testWrong")),
					"_meta", LspJson.obj("progressToken", 7)))));
			notes.clear();
			for (m = line(c); m.get("id") == null; m = line(c)) notes.add(m);
			check(notes.size() == 2, "a progress notification per test: " + notes);
			Map<String, Object> out = HzMcpTest.m(LspJson.parse(LspJson.str(LspJson.list(LspJson.map(m, "result"), "content").get(0), "text")));
			check(LspJson.num(out, "passed", -1) == 1 && LspJson.num(out, "failed", -1) == 1, "1 passed, 1 failed: " + out);
			Object f = LspJson.list(out, "failures").get(0);
			check(LspJson.str(f, "test").equals("text: testWrong") && LspJson.str(f, "message").contains("wrong on purpose")
				&& LspJson.str(f, "detail").contains("text.test.hts:5"), "the failure, where: " + f);
			Path beside = work.resolve("calc.test.hts");
			Files.writeString(beside, "on testBeside\n  assertEqual addUp(1, 2), 3\nend testBeside\n");
			r = c.call("run_tests");
			check(!r.error && LspJson.num(r.json(), "passed", -1) == 1 && LspJson.num(r.json(), "failed", -1) == 0, "the tests beside the stack: " + r.text());
			check(java.util.Arrays.equals(fileBefore, Files.readAllBytes(calc.toPath())), "the stack's file is not written by run_tests");

			// ---- input: typing through keyDown, keys on the card, a drag a mouseDown loop follows, a double click
			r = c.call("new_part", "kind", "field", "name", "Notes", "rect", List.of(20, 20, 300, 120));
			check(!r.error, "a field: " + r.text());
			r = c.call("new_part", "kind", "button", "name", "Drag", "rect", List.of(20, 200, 120, 230));
			check(!r.error, "a button: " + r.text());
			check(!c.call("set_script", "object", "card field \"Notes\"", "script", "on keyDown k\n  if k is \"x\" then exit keyDown\n  pass keyDown\nend keyDown").error, "the field's script");
			check(!c.call("set_script", "object", "card button \"Drag\"", "script", String.join("\n",
				"on mouseDown", "  repeat while the mouse is down", "    set the loc of me to the mouseLoc", "  end repeat", "end mouseDown",
				"on mouseUp", "  global gUp", "  put \"up\" into gUp", "end mouseUp",
				"on mouseDoubleClick", "  global gD", "  put \"dbl\" into gD", "end mouseDoubleClick")).error, "the button's script");
			check(!c.call("set_script", "object", "this card", "script", "on returnKey\n  global gR\n  put \"R\" into gR\nend returnKey").error, "the card's script");
			r = c.call("type_text", "field", "card field \"Notes\"", "text", "axHello\nWorld");
			check(!r.error && "aHello\nWorld".equals(HzMcpTest.m(r.json()).get("fieldText")), "typed through keyDown (x kept back by the field's handler): " + r.text());
			check(!c.call("run_script", "script", "select empty").error, "the field closed");
			r = c.call("press_keys", "keys", List.of("return"));
			check(!r.error && c.call("evaluate", "expression", "gR").text().contains("\"R\""), "Return on the card: returnKey: " + r.text());
			r = c.call("drag", "from", "card button \"Drag\"", "to", List.of(300, 260));
			check(!r.error, "dragged: " + r.text());
			r = c.call("evaluate", "expression", "the loc of card button \"Drag\" & \"/\" & gUp");
			check(r.text().contains("300,260/up"), "the button followed the pointer, then mouseUp: " + r.text());
			r = c.call("double_click", "object", "card button \"Drag\"");
			check(!r.error && c.call("evaluate", "expression", "gD").text().contains("\"dbl\""), "mouseDoubleClick: " + r.text());
			r = c.call("double_click", "x", 40, "y", 29);
			check(!r.error && c.call("evaluate", "expression", "the selectedText").text().contains("\"aHello\""), "a word selected in the field: " + c.call("evaluate", "expression", "the selectedText").text());
			check(c.call("press_keys", "keys", List.of("bogus")).error, "no such key: an error");

			// ---- Godot
			r = c.call("godot_check");
			check(!r.error && r.text().contains("\"summary\"") && r.text().contains("\"warnings\""), "what would not run in Godot: " + r.text());
			r = c.call("godot_export", "folder", "CalcGodot");
			check(!r.error && LspJson.num(r.json(), "written", 0) > 0 && new File(work.toFile(), "CalcGodot/project.godot").isFile(), "exported: " + r.text());
			r = c.call("godot_export", "folder", "CalcGodot");
			check(!r.error && LspJson.num(r.json(), "written", -1) == 0, "again: nothing changed, nothing written: " + r.text());
			r = c.call("godot_import", "folder", "CalcGodot");
			check(r.error && r.text().contains("not saved"), "not with unsaved changes: " + r.text());
			r = c.call("save_stack");
			check(!r.error, "saved: " + r.text());
			r = c.call("godot_import", "folder", "CalcGodot");
			check(!r.error && Boolean.TRUE.equals(HzMcpTest.m(r.json()).get("imported")), "nothing changed in Godot: imported as it is: " + r.text());
			r = c.call("evaluate", "expression", "addUp(20, 22)");
			check(!r.error && r.text().contains("42"), "the stack opened again works: " + r.text());
		}
		// ---- a HyperCard stack converted (HomeStackTest's: three cards, a background picture, a stack script, ICON 1000 and an
		// XFCN in its resource fork), opened, and converted again beside it under the next name
		File hc = work.resolve("HCStacks").resolve("Home").toFile();
		Files.createDirectories(hc.getParentFile().toPath());
		HomeStackTest.makeHome(hc);
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2025-06-18"));
			HzMcpTest.Result r = c.call("convert_hypercard", "path", hc.getPath());
			check(!r.error, "converted: " + r.text());
			Map<String, Object> m = HzMcpTest.m(r.json());
			check(new File(hc.getPath() + ".hzb").isFile() && LspJson.str(m, "path").endsWith("Home.hzb"), "beside it as Home.hzb: " + r.text());
			check(LspJson.num(m, "cards", 0) == 3 && LspJson.num(m, "backgrounds", 0) == 1 && LspJson.num(m, "resources", 0) >= 1 && "roman".equals(m.get("encoding")), "what it has: " + r.text());
			check(m.get("opened") != null, "opened: " + r.text());
			r = c.call("evaluate", "expression", "the number of cards & \"/\" & the name of card 3");
			check(r.text().contains("3/card \\\"Last\\\""), "its cards: " + r.text());
			r = c.call("get_script", "object", "stack");
			check(r.text().contains("go to card \"Last\""), "its stack script: " + r.text());
			r = c.call("convert_hypercard", "path", hc.getPath(), "open", false);
			check(!r.error && LspJson.str(r.json(), "path").endsWith("Home 2.hzb"), "again: Home 2.hzb: " + r.text());
			r = c.call("convert_hypercard", "path", work.resolve("Calc.hzb").toString(), "open", false);
			check(r.error && r.text().contains("not a HyperCard stack"), "an .hzb is not converted: " + r.text());
		}
		System.out.println("HzMcpMoreToolsTest: all checks passed");
		System.exit(0);
	}
}
