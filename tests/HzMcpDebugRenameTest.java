import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's debugger that pauses (debug_start at a breakpoint and at the first statement; debug_step over, into, out and
 * continue; debug_evaluate reading and setting a variable; a look while it waits, a run refused; a pause at an error;
 * debug_stop), the line of an error in a one-line if's then or else, rename_symbol (a dry run, the rename outside strings and comments, the places left, the names refused, a
 * change undone), search_stacks (scripts, field text and names in the stacks of a folder), make_recording (a take read back by
 * read_recording) and check_web (when a Chrome and the web player are here). Everything under a temporary folder.
 */
public class HzMcpDebugRenameTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static Map<String, Object> map(Object o) { return HzMcpMediaTextTest.map(o); }
	static List<Object> list(Object o) { return HzMcpMediaTextTest.list(o); }
	static String value(HzMcpTest.Client c, String expr) throws Exception { return String.valueOf(map(c.call("evaluate", "expression", expr).json()).get("value")); }
	static int num(Object o) { return ((Number) o).intValue(); }

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-debug-rename");
		Files.createDirectories(work.resolve("home"));
		Path stacks = work.resolve("stacks");
		Files.createDirectories(stacks);
		Path main = stacks.resolve("Main.hzb");
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			check(!c.call("new_stack", "path", main.toString()).error, "made");
			check(!c.call("set_script", "object", "stack", "script", String.join("\n",
				"on main", "  put 1 into x", "  put double(x) into y", "  put y + 1 into z", "  put z into msg", "end main",
				"function double n", "  put n * 2 into r", "  return r", "end double",
				"on bad", "  put 5 into q", "  put field \"nowhere\" into q", "end bad")).error, "the stack script");
			debugger(c);
			errorLines(c);
			rename(c);
			search(c, stacks);
			recording(c, stacks);
			web(c);
		}
		System.out.println("HzMcpDebugRenameTest passed");
	}

	static void debugger(HzMcpTest.Client c) throws Exception {
		HzMcpTest.Result r = c.call("debug_start", "message", "main", "breakpoints", List.of(LspJson.obj("object", "stack", "line", 3)));
		Map<String, Object> m = map(r.json());
		check(!r.error && Boolean.TRUE.equals(m.get("paused")) && num(m.get("line")) == 3 && "main".equals(m.get("handler"))
			&& "1".equals(map(m.get("variables")).get("x")), "waits at the breakpoint: " + r.text());
		HzMcpTest.Result refused = c.call("run_script", "script", "put 2 into w");
		check(refused.error && refused.text().contains("debug_step"), "no run while it waits: " + refused.text());
		check(!c.call("get_card").error, "a look while it waits");
		m = map(c.call("debug_step", "how", "into").json());
		check("double".equals(m.get("handler")) && num(m.get("line")) == 8 && list(m.get("calls")).size() == 2, "into double: " + m);
		m = map(c.call("debug_evaluate", "expression", List.of("n + 10", "foo("), "set", LspJson.obj("n", "20")).json());
		check("30".equals(map(m.get("values")).get("n + 10")) && String.valueOf(map(m.get("values")).get("foo(")).startsWith("error"), "evaluated after the set: " + m);
		m = map(c.call("debug_step").json());
		check(num(m.get("line")) == 9 && "40".equals(map(m.get("variables")).get("r")), "over: the set n was used: " + m);
		m = map(c.call("debug_step", "how", "out").json());
		check("main".equals(m.get("handler")) && num(m.get("line")) == 4 && "40".equals(map(m.get("variables")).get("y")), "out to main: " + m);
		r = c.call("debug_stop");
		m = map(r.json());
		check(Boolean.TRUE.equals(map(m.get("debug")).get("ended")) && map(m.get("debug")).get("stopped") != null && m.get("error") == null,
			"stopped, not an error: " + r.text());
		check(c.call("debug_step").error, "no run waits now");
		// at the first statement without breakpoints; continue to the end
		m = map(c.call("debug_start", "message", "main").json());
		check("step".equals(m.get("reason")) && num(m.get("line")) == 2, "the first statement: " + m);
		r = c.call("debug_step", "how", "continue");
		check(!r.error && Boolean.TRUE.equals(map(map(r.json()).get("debug")).get("ended")) && list(map(r.json()).get("messageBox")).contains("3"), "ran to its end: " + r.text());
		// an error stops it there
		c.call("debug_start", "message", "bad", "breakpoints", List.of(LspJson.obj("object", "stack", "line", 13)));
		m = map(c.call("debug_step").json());
		check(Boolean.TRUE.equals(m.get("paused")) && "error".equals(m.get("reason")) && m.get("error") != null, "waits at the error: " + m);
		c.call("debug_stop");
	}

	/** An error in the then or else statement of a one-line if: at the if's line of the script, not "line 1" of the statement
	 *  run apart; also in a loop that has become compiled code, in a handler called from a then, and in play */
	static void errorLines(HzMcpTest.Client c) throws Exception {
		check(!c.call("set_script", "object", "stack", "script", String.join("\n",
			"on thenError", "  put 1 into a", "  if a > 0 then put field \"None\" into z", "end thenError",
			"on elseError", "  put 1 into a", "  if a > 5 then beep else put field \"None\" into z", "end elseError",
			"on hotError", "  repeat with i = 1 to 100000", "    if i = 99999 then put field \"None\" into z", "  end repeat", "end hotError",
			"on calls", "  if 1 = 1 then thenError", "end calls",
			"on idle", "  if 1 = 1 then put field \"None\" into z", "end idle")).error, "the script");
		Object[][] at = {{"thenError", 3}, {"elseError", 7}, {"hotError", 11}, {"calls", 3}};
		for (Object[] w : at) {
			HzMcpTest.Result r = c.call("run_handler", "message", w[0]);
			Map<String, Object> e = map(map(r.json()).get("error"));
			check(r.error && num(e.get("line")) == (Integer) w[1] && String.valueOf(e.get("statement")).startsWith("if ")
				&& String.valueOf(e.get("message")).contains("None"), w[0] + " at line " + w[1] + ": " + r.text());
		}
		HzMcpTest.Result r = c.call("play", "seconds", 0.5);
		check(r.error && num(map(map(r.json()).get("error")).get("line")) == 18, "play's error: " + r.text());
	}

	static void rename(HzMcpTest.Client c) throws Exception {
		check(!c.call("set_script", "object", "stack", "script", "on doIt n\n  global gScore\n  add n to gScore -- doIt adds\n  send \"doIt 1\" to me\nend doIt").error, "script");
		check(!c.call("new_part", "kind", "button", "name", "Go", "script", "on mouseUp\n  DOIT 3\n  put \"doIt\" into x\nend mouseUp").error, "button");
		HzMcpTest.Result r = c.call("rename_symbol", "old", "doIt", "new", "addPoints", "dry_run", true);
		Map<String, Object> m = map(r.json());
		check(num(m.get("count")) == 3 && list(m.get("leftInStrings")).size() == 2 && list(m.get("leftInComments")).size() == 1 && m.get("dryRun") != null, "dry run: " + r.text());
		check(map(c.call("get_script", "object", "stack").json()) != null && c.call("get_script", "object", "stack").text().contains("on doIt"), "nothing changed");
		r = c.call("rename_symbol", "old", "doIt", "new", "addPoints");
		check(!r.error && num(map(r.json()).get("count")) == 3, "renamed: " + r.text());
		String stack = c.call("get_script", "object", "stack").text();
		check(stack.contains("on addPoints n") && stack.contains("end addPoints") && stack.contains("-- doIt adds") && stack.contains("\"doIt 1\""), "outside strings and comments: " + stack);
		r = c.call("rename_symbol", "old", "doIt", "new", "addPoints", "in_strings", true);
		check(!r.error && num(map(r.json()).get("count")) == 2, "in strings too: " + r.text());
		check(c.call("rename_symbol", "old", "gScore", "new", "mouseUp").error, "a word of the language as the new name");
		check(c.call("rename_symbol", "old", "put", "new", "xx").error, "a built-in word as the old name");
		check(c.call("rename_symbol", "old", "gScore", "new", "two words").error, "not a name");
		check(!c.call("set_script", "object", "stack", "script", "on addPoints n\nend addPoints\non other\nend other").error, "two handlers");
		r = c.call("rename_symbol", "old", "other", "new", "addPoints");
		check(r.error && r.text().contains("already has a handler"), "a name a handler has: " + r.text());
		check(!c.call("rename_symbol", "old", "other", "new", "another", "within", "stack").error, "within one object");
		check(c.call("get_script", "object", "stack").text().contains("on another"), "within renamed it");
	}

	static void search(HzMcpTest.Client c, Path stacks) throws Exception {
		check(!c.call("new_part", "kind", "field", "name", "Note").error, "a field");
		check(!c.call("run_script", "script", "put \"a hidden treasureWord here\" into field \"Note\"").error, "its text");
		check(!c.call("save_stack", "mode", "all").error, "saved");
		Path other = stacks.resolve("sub").resolve("Other.hzb");
		Files.createDirectories(other.getParent());
		// (a second stack in a folder below, made and left by a second session's working copy: open_stack goes back after)
		check(!c.call("new_stack", "path", other.toString()).error, "other made");
		check(!c.call("set_script", "object", "stack", "script", "on treasureWord\n  beep\nend treasureWord").error, "other script");
		check(!c.call("save_stack").error, "other saved");
		check(!c.call("open_stack", "path", stacks.resolve("Main.hzb").toString()).error, "back to Main");
		HzMcpTest.Result r = c.call("search_stacks", "text", "treasureword");
		Map<String, Object> m = map(r.json());
		check(!r.error && num(m.get("stacksSearched")) == 2 && num(m.get("count")) == 3, "in the script and the field: " + r.text());
		boolean text = false, script = false;
		for (Object o : list(m.get("matches"))) {
			Map<String, Object> e = map(o);
			if ("text".equals(e.get("in")) && String.valueOf(e.get("stack")).endsWith("Main.hzb")) text = true;
			if ("script".equals(e.get("in")) && "stack".equals(e.get("object")) && String.valueOf(e.get("stack")).endsWith("Other.hzb")) script = true;
		}
		check(text && script, "the field's text and the other stack's script: " + r.text());
		r = c.call("search_stacks", "text", "^Note$", "regex", true, "in", List.of("names"));
		check(num(map(r.json()).get("count")) == 1, "a name: " + r.text());
		check(num(map(c.call("search_stacks", "text", "treasureword", "depth", 0).json()).get("stacksSearched")) == 1, "depth 0: the folder only");
		check(c.call("search_stacks", "text", "x", "folder", stacks.resolve("none").toString()).error, "no such folder");
	}

	static void recording(HzMcpTest.Client c, Path stacks) throws Exception {
		check(!c.call("set_script", "object", "this card", "script", "on idle\n  global gN\n  add 1 to gN\nend idle").error, "idle");
		HzMcpTest.Result r = c.call("make_recording", "file", "take.hzreplay", "seconds", 1.5);
		Map<String, Object> rec = map(map(r.json()).get("recording"));
		check(!r.error && num(rec.get("frames")) >= 40 && num(rec.get("checkpoints")) >= 5 && Files.isRegularFile(stacks.resolve("take.hzreplay")), "a take: " + r.text());
		check(c.call("make_recording", "file", "take.hzreplay", "seconds", 1).error, "never written over");
		check(c.call("make_recording", "file", "take.txt").error, "a .hzreplay");
		r = c.call("read_recording", "file", stacks.resolve("take.hzreplay").toString());
		Map<String, Object> m = map(r.json());
		check(!r.error && Boolean.TRUE.equals(m.get("ofTheStackOpenHere")) && num(m.get("messages")) > 20 && Boolean.TRUE.equals(m.get("debugTrack")),
			"read back, with its idle messages: " + r.text());
		r = c.call("read_recording", "file", stacks.resolve("take.hzreplay").toString(), "part", "frame", "at_ms", 1000);
		check(!r.error && r.image != null, "a frame");
	}

	static void web(HzMcpTest.Client c) throws Exception {
		if (HzMcpWebCheck.browser() == null || WebExport.playerFolder() == null) {
			System.out.println("  (check_web not run: no Chrome or no web player here)");
			return;
		}
		check(!c.call("set_script", "object", "this card", "script", "on openCard\n  frobnicate 3\nend openCard").error, "an error for the browser");
		check(!c.call("save_stack").error, "saved");
		HzMcpTest.Result r = c.call("check_web", "seconds", 0.5);
		Map<String, Object> m = map(r.json());
		check(!r.error && m.get("firstFrameMs") != null && Boolean.FALSE.equals(m.get("ok")) && r.text().contains("frobnicate") && r.image != null,
			"the page ran, the player's script error and a picture: " + r.text());
	}
}
