import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's script history and touch tools. get_script_history: the saves save_stack made are kept where the app keeps the
 * stack file's history (the .hzb, canonical: LauncherStore.identity, not the working folder), listed newest first, one
 * save's diffs, a script's kept versions with a version's text and diffs, a deleted part's saves; restore_script: a version
 * back, a whole save back (changedSince), refusals. touch: tap, swipe, pinch, long press with a handler that loops on the mouse,
 * fingers that come and go apart, mouse off, the touch controls held (actionHeld, actionAxis), refusals. Everything is under a
 * temporary folder.
 */
public class HzMcpHistoryTouchTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static Map<String, Object> map(Object o) { return HzMcpMediaTextTest.map(o); }
	static List<Object> list(Object o) { return HzMcpMediaTextTest.list(o); }

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-history-touch");
		Files.createDirectories(work.resolve("home"));
		// (this JVM finds HyperZebra's state folder where the server does: the Script Editor's history)
		System.setProperty("user.home", work.resolve("home").toString());
		File game = work.resolve("Pad.hzb").toFile();
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("new_stack", "path", game.getPath());
			check(!r.error, "made: " + r.text());
			history(c, game);
			touch(c);
		}
		System.out.println("HzMcpHistoryTouchTest passed");
	}

	static void history(HzMcpTest.Client c, File game) throws Exception {
		String v1 = "on openStack\n  put 1 into x\nend openStack", v2 = "on openStack\n  put 2 into x\nend openStack", v3 = "on openStack\n  put 3 into x\nend openStack";
		String b1 = "on mouseUp\n  beep\nend mouseUp";
		HzMcpTest.Result r = c.call("new_part", "kind", "button", "name", "Go", "rect", List.of(20, 20, 120, 50));
		check(!r.error, "a button: " + r.text());
		String button = (String) map(r.json()).get("key");
		check(!c.call("save_stack", "mode", "changes").error, "the button written");
		check(!c.call("set_script", "object", "stack", "script", v1).error && !c.call("save_stack").error, "save 1");
		check(!c.call("set_script", "object", "stack", "script", v2).error && !c.call("set_script", "object", button, "script", b1).error
			&& !c.call("save_stack").error, "save 2");
		check(!c.call("set_script", "object", "stack", "script", v3).error && !c.call("save_stack").error, "save 3");

		// ---- kept under the stack file, as the app names it (not hz mcp's working folder)
		File root = new File(AppPaths.stateDirectory(), "ScriptHistory");
		File[] kept = root.listFiles(File::isDirectory);
		check(kept != null && kept.length == 1, "one history: " + java.util.Arrays.toString(kept));
		String named = Files.readString(new File(kept[0], "stack.txt").toPath(), StandardCharsets.UTF_8).trim();
		check(named.equals(LauncherStore.identity(game)) && named.endsWith("Pad.hzb"), "the stack file's: " + named);
		check(ScriptHistory.peek(game).saves.size() == 3, "the app reads the three saves: " + ScriptHistory.peek(game).saves.size());

		// ---- the saves, newest first
		r = c.call("get_script_history");
		check(!r.error, "saves: " + r.text());
		List<Object> saves = list(map(r.json()).get("saves"));
		check(saves.size() == 3, "three: " + r.text());
		Map<String, Object> second = map(saves.get(1));
		List<Object> scripts = list(second.get("scripts"));
		check(scripts.size() == 2 && r.text().contains("\"object\":\"" + button + "\""), "save 2 changed the stack and the button: " + r.text());
		check(scripts.stream().anyMatch(s -> "stack".equals(map(s).get("object")) && Boolean.TRUE.equals(map(s).get("changedSince"))), "the stack changed again later: " + r.text());
		long save2 = ((Number) second.get("saveId")).longValue();
		r = c.call("get_script_history", "limit", 1);
		check(list(map(r.json()).get("saves")).size() == 1 && ((Number) map(r.json()).get("more")).intValue() == 2, "limit: " + r.text());
		r = c.call("get_script_history", "save_id", save2);
		check(!r.error && r.texts.get(1).contains("-  put 1 into x\n+  put 2 into x") && r.texts.get(1).contains("+  beep"), "save 2's diffs: " + r.text());

		// ---- one script's kept versions
		r = c.call("get_script_history", "object", "stack");
		check(!r.error, "versions: " + r.text());
		List<Object> versions = list(map(r.json()).get("versions"));
		check(versions.size() == 3 && ((Number) map(versions.get(0)).get("saveId")).longValue() > save2, "three kept versions, newest first: " + r.text());
		check(map(versions.get(0)).get("made") != null, "version 1 was made by a save: " + r.text());
		r = c.call("get_script_history", "object", "this stack", "version", 1);
		check(!r.error && r.texts.get(1).equals(v2), "version 1 is the code save 3 replaced: " + r.text());
		r = c.call("get_script_history", "object", "stack", "version", 2, "diff", "now");
		check(!r.error && r.texts.get(1).contains("-  put 1 into x\n+  put 3 into x"), "version 2 against now: " + r.text());
		r = c.call("get_script_history", "object", "stack", "version", 2, "diff", "save");
		check(!r.error && r.texts.get(1).contains("+  put 2 into x"), "what save 2 made of it: " + r.text());
		r = c.call("get_script_history", "object", "stack", "version", 4);
		check(r.error && r.text().contains("1 (the code the newest save replaced) to 3"), "no version 4: " + r.text());

		// ---- one version back, in the working copy
		r = c.call("restore_script", "object", "stack", "version", 2);
		check(!r.error && String.valueOf(map(r.json()).get("restored")).startsWith("version 2"), "restored: " + r.text());
		r = c.call("get_script", "object", "stack");
		check(r.texts.get(1).equals(v1) && Boolean.TRUE.equals(map(r.json()).get("unsaved")), "the working copy has v1, unsaved: " + r.text());
		r = c.call("get_script_history", "object", "stack");
		check(Boolean.TRUE.equals(map(r.json()).get("unsaved")), "the history says the working copy differs: " + r.text());

		// ---- a whole save back: the stack as before save 2 (v1, already), the button empty again
		r = c.call("restore_script", "save_id", save2);
		check(!r.error && list(map(r.json()).get("restored")).size() == 2, "save 2 taken back: " + r.text());
		check(list(map(r.json()).get("changedSince")).contains("stack"), "the stack had changed since: " + r.text());
		r = c.call("get_script", "object", button);
		check(r.texts.size() < 2 || r.texts.get(1).isEmpty(), "the button's script is gone again: " + r.text());
		check(!c.call("save_stack").error, "written");
		r = c.call("get_script_history", "limit", 1);
		Map<String, Object> newest = map(list(map(r.json()).get("saves")).get(0));
		check(list(newest.get("scripts")).size() == 2, "the restore is a save of its own (it can be taken back): " + r.text());
		check(Files.isRegularFile(game.toPath()) && ScriptHistory.peek(game).saves.size() == 4, "four saves on record");

		// ---- a deleted part's saves are still there by its key
		check(!c.call("delete_part", "object", button).error, "the button deleted");
		r = c.call("get_script_history", "object", button);
		check(!r.error && Boolean.TRUE.equals(map(r.json()).get("gone")) && list(map(r.json()).get("versions")).size() == 2, "a gone part's versions: " + r.text());
		r = c.call("restore_script", "object", button, "version", 1);
		check(r.error && r.text().contains("not in the stack any more"), "nothing to put it in: " + r.text());

		// ---- refusals
		r = c.call("restore_script", "object", "stack", "save_id", save2);
		check(r.error && r.text().contains("or save_id"), "one or the other: " + r.text());
		r = c.call("restore_script", "save_id", 12345);
		check(r.error && r.text().contains("No save 12345"), "an unknown save: " + r.text());
		r = c.call("restore_script", "object", "stack");
		check(r.error && r.text().contains("needs \"version\""), "a version is needed: " + r.text());
	}

	static void touch(HzMcpTest.Client c) throws Exception {
		HzMcpTest.Result r = c.call("new_part", "kind", "button", "name", "OK", "rect", List.of(20, 20, 120, 60),
			"script", "on mouseUp\n  global gLog\n  put \"up \" after gLog\nend mouseUp");
		check(!r.error, "a button: " + r.text());
		r = c.call("set_script", "object", "stack", "script", String.join("\n",
			"on touchStart id", "  global gLog", "  put \"start\" && id && the touchLoc of id & \";\" after gLog", "end touchStart",
			"on touchMove id", "  global gMoves, gMost, gLast", "  add 1 to gMoves", "  put max(gMost, the number of lines of the touches) into gMost",
			"  put the touchLoc of id into line id of gLast", "end touchMove",
			"on touchEnd id", "  global gLog", "  put \"end\" && id & \";\" after gLog", "end touchEnd",
			"on mouseDown", "  global gLog", "  put \"down;\" after gLog", "end mouseDown"));
		check(!r.error && list(map(r.json()).get("problems")).isEmpty(), "the touch handlers: " + r.text());
		String clear = "global gLog, gMoves, gMost, gLast\nput empty into gLog\nput 0 into gMoves\nput 0 into gMost\nput empty into gLast";

		// ---- a tap on the button: the mouse's messages and the touch's, in the player's order
		r = c.call("touch", "x", 70, "y", 40);
		check(!r.error, "tap: " + r.text());
		List<Object> sent = list(map(r.json()).get("sent"));
		check(sent.get(0).equals("mouseDown") && sent.get(1).equals("touchStart 1") && sent.contains("mouseUp") && sent.get(sent.size() - 1).equals("touchEnd 1"), "sent: " + sent);
		check("tap".equals(map(r.json()).get("gesture")) && list(map(r.json()).get("fingers")).size() == 1, "one finger: " + r.text());
		check(value(c, "gLog").equals("down;start 1 70,40;up end 1;"), "the handlers ran: " + value(c, "gLog"));
		check(value(c, "the mouse").equals("up") && value(c, "the mouseLoc").equals("70,40"), "the mouse is up where the finger left");

		// ---- a swipe over the card: moves, the mouse follows the finger
		check(!c.call("run_script", "script", clear).error, "cleared");
		r = c.call("touch", "gesture", "swipe", "from", List.of(300, 200), "to", List.of(100, 200));
		check(!r.error, "swipe: " + r.text());
		sent = list(map(r.json()).get("sent"));
		check(sent.stream().anyMatch(s -> String.valueOf(s).matches("touchMove 1 ×\\d+")), "moves counted: " + sent);
		check(value(c, "gLog").equals("down;start 1 300,200;end 1;") && Integer.parseInt(value(c, "gMoves")) >= 10, "swiped: " + value(c, "gLog") + " " + value(c, "gMoves"));
		check(value(c, "the mouseLoc").equals("100,200"), "the mouse at the end: " + value(c, "the mouseLoc"));
		// (the last touchMove's handler still finds the finger, at the end: it goes at the next turn, as on a page)
		check(value(c, "line 1 of gLast").equals("100,200"), "the last move's touchLoc: " + value(c, "line 1 of gLast"));

		// ---- a pinch: two fingers at once, the touches has both
		check(!c.call("run_script", "script", clear).error, "cleared");
		r = c.call("touch", "gesture", "pinch", "center", List.of(256, 171), "from_distance", 200, "to_distance", 50);
		check(!r.error && list(map(r.json()).get("fingers")).size() == 2, "pinch: " + r.text());
		check(value(c, "gLog").equals("down;start 1 156,171;start 2 356,171;end 1;end 2;") && value(c, "gMost").equals("2"), "two fingers: " + value(c, "gLog") + " " + value(c, "gMost"));
		check(value(c, "line 1 of gLast").equals("231,171") && value(c, "line 2 of gLast").equals("281,171"), "pinched in to the ends: " + value(c, "line 1 of gLast") + " " + value(c, "line 2 of gLast"));

		// ---- fingers that come and go apart: the second is not the mouse
		check(!c.call("run_script", "script", clear).error, "cleared");
		r = c.call("touch", "fingers", List.of(
			LspJson.obj("path", List.of(List.of(200, 100), List.of(200, 300)), "seconds", 0.4),
			LspJson.obj("path", List.of(List.of(400, 100)), "start", 0.1, "seconds", 0.1)));
		check(!r.error, "fingers: " + r.text());
		check(value(c, "gLog").equals("down;start 1 200,100;start 2 400,100;end 2;end 1;"), "in their order: " + value(c, "gLog"));
		check(list(map(r.json()).get("sent")).stream().filter("mouseDown"::equals).count() == 1, "one mouseDown: " + r.text());

		// ---- mouse false: only the touch messages
		r = c.call("touch", "x", 70, "y", 40, "mouse", false);
		check(!r.error && !list(map(r.json()).get("sent")).contains("mouseDown") && map(r.json()).get("mouse") == null, "no mouse: " + r.text());

		// ---- a long press on a button that loops while the mouse is down: a frame a look, then let go
		r = c.call("set_script", "object", "card button \"OK\"", "script", "on mouseDown\n  global gN\n  put 0 into gN\n  repeat while the mouse is down\n    add 1 to gN\n  end repeat\nend mouseDown");
		check(!r.error, "the loop: " + r.text());
		r = c.call("touch", "gesture", "long_press", "object", "card button \"OK\"", "timeout", 20);
		check(!r.error, "long press: " + r.text());
		int n = Integer.parseInt(value(c, "gN"));
		check(n >= 50 && n <= 70, "about 60 looks in a second: " + n);

		// ---- the touch controls: a button and the stick held, read by the actions
		r = c.call("run_script", "script", "set the actions of this stack to \"jump: space, touch\" & return & \"move x: left right, touch\"\n"
			+ "set the touchControls of this card to \"jump, move\"");
		check(!r.error, "actions: " + r.text());
		r = c.call("set_script", "object", "this card", "script", "on idle\n  global gJ, gX\n  if actionHeld(\"jump\") then add 1 to gJ\n  put actionAxis(\"move x\") into gX\nend idle");
		check(!r.error, "the card reads them: " + r.text());
		r = c.call("touch", "controls", LspJson.obj("buttons", List.of("jump"), "stick", List.of(1, 0)), "seconds", 0.5);
		check(!r.error && "controls".equals(map(r.json()).get("gesture")), "held: " + r.text());
		check(r.text().contains("{\"button\":\"jump\",\"label\":\"jump\"}") && r.text().contains("\"stick\":[\"move x\",\"move y\"]"), "the controls shown: " + r.text());
		check(Integer.parseInt(value(c, "gJ")) > 5 && value(c, "gX").equals("1"), "jump held, the stick right: " + value(c, "gJ") + " " + value(c, "gX"));
		r = c.call("touch", "controls", LspJson.obj("buttons", List.of("fly")), "seconds", 0.1);
		check(!r.error && list(map(r.json()).get("controlsNotShown")).contains("fly") && map(r.json()).get("controlsNote") != null, "not shown: " + r.text());
		check(!c.call("set_script", "object", "this card", "script", "").error, "the idle handler gone");

		// ---- refusals
		r = c.call("touch", "x", 900, "y", 10);
		check(r.error && r.text().contains("not on the card"), "outside: " + r.text());
		r = c.call("touch");
		check(r.error && r.text().contains("needs a gesture"), "nothing to do: " + r.text());
		r = c.call("touch", "controls", LspJson.obj("stick", List.of(2, 0)));
		check(r.error && r.text().contains("-1 to 1"), "a stick too far: " + r.text());
		r = c.call("touch", "gesture", "wave", "x", 1, "y", 1);
		check(r.error && r.text().contains("tap, long_press"), "an unknown gesture: " + r.text());
		List<Object> many = new ArrayList<>();
		for (int i = 0; i < 11; i++) many.add(LspJson.obj("path", List.of(List.of(10 + i, 10))));
		r = c.call("touch", "fingers", many);
		check(r.error && r.text().contains("at most 10"), "too many fingers: " + r.text());
	}

	static String value(HzMcpTest.Client c, String expression) throws Exception {
		HzMcpTest.Result r = c.call("evaluate", "expression", expression);
		check(!r.error, expression + ": " + r.text());
		return String.valueOf(map(r.json()).get("value"));
	}
}
