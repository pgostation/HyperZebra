import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's debugging and the rest of the authoring tools. debug_run: breakpoints at a line and at a handler's start (with a
 * condition), the handlers calling and their variables, watch expressions, the trace with the variables each statement
 * changed, the variables where an error happened, stopAtHit ending the run; profile: the handlers' times, with lines.
 * copy_part, copy_card, move_card, set_layer, get_timeline/set_timeline, set_behavior, get_menus/set_menus and paint, all
 * kept by save_stack mode "changes" (and again after reset_stack). Everything is under a temporary folder.
 */
public class HzMcpDebugAuthoringTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	@SuppressWarnings("unchecked")
	static Map<String, Object> map(Object o) { return (Map<String, Object>) o; }
	@SuppressWarnings("unchecked")
	static List<Object> list(Object o) { return (List<Object>) o; }

	static final String SCRIPT = String.join("\n",
		"on mouseUp",
		"  put 0 into total",
		"  repeat with i = 1 to 3",
		"    add square(i) to total",
		"  end repeat",
		"  put total into card field 1",
		"end mouseUp",
		"",
		"function square n",
		"  put n * n into r",
		"  return r",
		"end square",
		"",
		"on broken",
		"  put 7 into x",
		"  put y + into z",
		"end broken",
		"",
		"on busy",
		"  repeat 2000",
		"    get slow()",
		"  end repeat",
		"end busy",
		"",
		"function slow",
		"  put empty into s",
		"  repeat 20",
		"    put \"x\" after s",
		"  end repeat",
		"  return length(s)",
		"end slow");

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-debug-authoring");
		Files.createDirectories(work.resolve("home"));
		File game = work.resolve("Game.hzb").toFile();
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("new_stack", "path", game.getPath());
			check(!r.error, "made: " + r.text());
			r = c.call("new_part", "kind", "field", "name", "Out", "rect", List.of(10, 200, 200, 230));
			check(!r.error, "a field: " + r.text());
			r = c.call("new_part", "kind", "button", "name", "Go", "rect", List.of(10, 10, 110, 40));
			check(!r.error, "a button: " + r.text());
			String go = LspJson.str(r.json(), "key");
			r = c.call("set_script", "object", go, "script", SCRIPT);
			check(!r.error, "its script: " + r.text());

			debugging(c, go);
			authoring(c, go, game);
		}
		System.out.println("HzMcpDebugAuthoringTest passed");
	}

	static int pixel(byte[] png, int x, int y) throws Exception {
		return javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png)).getRGB(x, y);
	}
	static byte[] zipEntry(File hzb, String name) throws Exception {
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(hzb)) {
			java.util.zip.ZipEntry e = z.getEntry(name);
			return e == null ? null : z.getInputStream(e).readAllBytes();
		}
	}
	static String script(HzMcpTest.Client c, String key) throws Exception {
		HzMcpTest.Result r = c.call("get_script", "object", key);
		check(!r.error, "get_script " + key + ": " + r.text());
		return r.texts.size() > 1 ? r.texts.get(1) : "";
	}

	static void authoring(HzMcpTest.Client c, String go, File game) throws Exception {
		Map<String, Object> card1 = map(HzMcpTest.m(c.call("get_card").json()));
		String one = String.valueOf(card1.get("key"));

		// copy_part: the button (its script edited and not saved yet), beside it; a shape, onto the same card
		HzMcpTest.Result r = c.call("copy_part", "object", go, "name", "Go 2");
		check(!r.error, "copy_part: " + r.text());
		String go2 = LspJson.str(HzMcpTest.m(r.json()), "key");
		check(go2 != null && !go2.equals(go) && go2.startsWith(one + ":button:"), "a new button: " + r.text());
		check(script(c, go2).contains("function square"), "with the script it had");
		r = c.call("evaluate", "expression", "the rect of " + "card button \"Go 2\"");
		check("22,22,122,52".equals(LspJson.str(HzMcpTest.m(r.json()), "value")), "12 points across: " + r.text());
		r = c.call("new_part", "kind", "shape", "type", "oval", "rect", List.of(200, 50, 260, 110));
		check(!r.error, "a shape: " + r.text());
		String oval = LspJson.str(HzMcpTest.m(r.json()), "key");
		r = c.call("copy_part", "object", oval, "rect", List.of(300, 50, 380, 130));
		check(!r.error && LspJson.str(HzMcpTest.m(r.json()), "key").contains(":shape:"), "a shape copied: " + r.text());
		String oval2 = LspJson.str(HzMcpTest.m(r.json()), "key");

		// set_layer: across buttons, fields and shapes
		r = c.call("set_layer", "object", oval2, "layer", "back");
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("layer")).intValue() == 1, "at the back: " + r.text());
		check(oval2.equals(list(HzMcpTest.m(r.json()).get("backToFront")).get(0)), "first from the back: " + r.text());
		r = c.call("set_layer", "object", go, "layer", "front");
		List<Object> order = list(HzMcpTest.m(r.json()).get("backToFront"));
		check(go.equals(order.get(order.size() - 1)), "Go in front: " + r.text());
		r = c.call("set_layer", "object", go, "layer", 99);
		check(r.error && r.text().contains("1 (at the back)"), "no such place: " + r.text());

		// paint: a red rectangle, a blue text, an erased hole, a filled area
		r = c.call("paint", "actions", List.of(
			LspJson.obj("type", "rect", "rect", List.of(10, 60, 110, 160), "fill", "red", "color", "black", "lineSize", 2),
			LspJson.obj("type", "erase", "rect", List.of(40, 90, 60, 110)),
			LspJson.obj("type", "oval", "rect", List.of(150, 150, 190, 190), "color", "#0000ff"),
			LspJson.obj("type", "fill", "at", List.of(170, 170), "fill", List.of(0, 160, 0)),
			LspJson.obj("type", "text", "at", List.of(10, 300), "text", "Hello", "size", 18, "color", "blue")));
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("steps")).intValue() == 5, "paint: " + r.text());
		String bmap = LspJson.str(HzMcpTest.m(r.json()), "picture");
		r = c.call("paint", "actions", List.of(LspJson.obj("type", "rect", "rect", List.of(10, 10, 5, 5))));
		check(r.error && r.text().contains("step 1"), "a wrong step changes nothing: " + r.text());
		r = c.call("paint", "actions", List.of(LspJson.obj("type", "star")));
		check(r.error && r.text().contains("roundRect"), "no such step: " + r.text());

		// another card, then a copy of the first card after it, moved to the front
		r = c.call("new_card", "name", "Second");
		check(!r.error, "a second card: " + r.text());
		String two = LspJson.str(HzMcpTest.m(r.json()), "key");
		r = c.call("copy_card", "card", one, "after", two, "name", "Copy");
		check(!r.error, "copy_card: " + r.text());
		String three = LspJson.str(HzMcpTest.m(r.json()), "key");
		check(((Number) HzMcpTest.m(r.json()).get("number")).intValue() == 3, "third: " + r.text());
		r = c.call("move_card", "card", three, "after", "first");
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("number")).intValue() == 1 && ((Number) HzMcpTest.m(r.json()).get("was")).intValue() == 3, "moved first: " + r.text());
		r = c.call("move_card", "card", two, "number", 3);
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("number")).intValue() == 3, "two last: " + r.text());
		r = c.call("run_handler", "message", "mouseUp", "target", "card button \"Go\" of card \"Copy\"");
		check(!r.error, "the copy's button runs: " + r.text());
		r = c.call("evaluate", "expression", "card field 1 of card \"Copy\"");
		check("14".equals(LspJson.str(HzMcpTest.m(r.json()), "value")), "on its own card: " + r.text());
		r = c.call("go_card", "card", three);
		r = c.call("screenshot");
		check(r.image != null && (pixel(r.image, 30, 80) & 0xffffff) == 0xff0000, "the copy has the painted picture");

		// timelines: a card's, an animation, and what the reader did not keep
		String show = "<show name=\"Intro\" scope=\"card\" start=\"OPEN_CARD\" end=\"2000\"><marker ms=\"500\" name=\"half\"/></show>";
		r = c.call("set_timeline", "card", one, "xml", show);
		check(!r.error && list(HzMcpTest.m(r.json()).get("names")).contains("Intro") && HzMcpTest.m(r.json()).get("notKept") == null, "a card timeline: " + r.text());
		r = c.call("set_timeline", "card", one, "xml", "<show name=\"Wide\" scope=\"stack\" start=\"OPEN_STACK\"/>");
		check(r.error && r.text().contains("scope"), "a stack timeline is not a card's: " + r.text());
		r = c.call("set_timeline", "scope", "stack", "xml", "<show name=\"Wide\" scope=\"stack\" start=\"OPEN_STACK\"/>");
		check(!r.error && list(HzMcpTest.m(r.json()).get("names")).contains("Wide"), "the stack's: " + r.text());
		String goId = go.substring(go.lastIndexOf(':') + 1);
		String anim = "<timeline name=\"Bounce\" duration=\"1000\" delay=\"0\" repeat=\"1\" trigger=\"SCRIPT\">"
			+ "<track background=\"0\" type=\"button\" id=\"" + goId + "\" property=\"POSITION\"><key ms=\"0\" x=\"10\" y=\"10\" curve=\"LINEAR\"/>"
			+ "<key ms=\"1000\" x=\"100\" y=\"10\" curve=\"EASE\"/></track>"
			+ "<track background=\"0\" type=\"button\" id=\"" + goId + "\" property=\"NOT_A_PROPERTY\"><key ms=\"0\" x=\"1\" y=\"1\" curve=\"LINEAR\"/></track></timeline>";
		r = c.call("set_timeline", "scope", "animation", "card", one, "xml", anim);
		check(!r.error && list(HzMcpTest.m(r.json()).get("names")).contains("Bounce"), "an animation: " + r.text());
		check(String.valueOf(HzMcpTest.m(r.json()).get("notKept")).contains("track"), "the track it could not read is said: " + r.text());
		r = c.call("get_timeline", "card", one, "name", "Intro");
		check(LspJson.str(HzMcpTest.m(r.json()), "xml").contains("name=\"half\""), "read back: " + r.text());
		r = c.call("set_timeline", "card", one, "xml", "<show name=\"Extra\" scope=\"card\" start=\"MANUAL\"/>");
		r = c.call("set_timeline", "card", one, "delete", "Extra");
		check(!r.error && !list(HzMcpTest.m(r.json()).get("names")).contains("Extra") && list(HzMcpTest.m(r.json()).get("names")).contains("Intro"), "one deleted: " + r.text());

		// a behavior given to a new button
		r = c.call("go_card", "card", one);
		r = c.call("new_part", "kind", "button", "name", "B", "rect", List.of(10, 250, 110, 280));
		String b = LspJson.str(HzMcpTest.m(r.json()), "key");
		r = c.call("set_behavior", "name", "Clicker", "script", "on mouseUp\n  put \"behaved\" into card field 1\nend mouseUp", "assign", List.of(b));
		check(!r.error && Boolean.TRUE.equals(HzMcpTest.m(r.json()).get("made")) && list(HzMcpTest.m(r.json()).get("assigned")).contains(b), "set_behavior: " + r.text());
		String behavior = LspJson.str(HzMcpTest.m(r.json()), "key");
		r = c.call("run_handler", "message", "mouseUp", "target", b);
		r = c.call("evaluate", "expression", "card field 1");
		check("behaved".equals(LspJson.str(HzMcpTest.m(r.json()), "value")), "its handler runs: " + r.text());
		r = c.call("set_behavior", "name", "Clicker", "delete", true);
		check(r.error && r.text().contains("still used"), "not deleted while used: " + r.text());
		r = c.call("set_behavior", "name", "Clicker", "rename", "Clicky");
		check(!r.error && "Clicky".equals(LspJson.str(HzMcpTest.m(r.json()), "name")), "renamed: " + r.text());
		r = c.call("set_behavior", "name", "Spare", "script", "on idle\nend idle");
		r = c.call("set_behavior", "name", "Spare", "delete", true);
		check(!r.error && LspJson.str(HzMcpTest.m(r.json()), "deleted").startsWith("behavior:"), "an unused one deleted: " + r.text());

		// menus: written as hzMakeMenus, called at openStack, made now
		r = c.call("set_script", "object", "stack", "script", "on openStack\n  put \"opened\" into card field 1\nend openStack");
		check(!r.error, "a stack script: " + r.text());
		r = c.call("set_menus", "menus", List.of(LspJson.obj("name", "Game", "items", List.of("Pause", "-",
			LspJson.obj("name", "New Game", "message", "newGame", "key", "n"), LspJson.obj("name", "Sound", "checked", true),
			LspJson.obj("name", "Say \"Hi\"", "enabled", false)))));
		check(!r.error && HzMcpTest.m(r.json()).get("runError") == null, "set_menus: " + r.text());
		Map<String, Object> gameMenu = null;
		for (Object m : list(HzMcpTest.m(r.json()).get("menus"))) if ("Game".equals(map(m).get("name"))) gameMenu = map(m);
		check(gameMenu != null && list(gameMenu.get("items")).size() == 5, "the menu is there: " + r.text());
		Map<String, Object> newGame = map(list(gameMenu.get("items")).get(2));
		check("newGame".equals(newGame.get("message")) && "N".equals(newGame.get("key")), "its message and key: " + gameMenu);
		check(Boolean.TRUE.equals(map(list(gameMenu.get("items")).get(3)).get("checked")) && Boolean.FALSE.equals(map(list(gameMenu.get("items")).get(4)).get("enabled")), "checked, disabled: " + gameMenu);
		check("-".equals(list(gameMenu.get("items")).get(1)) && "Say \"Hi\"".equals(map(list(gameMenu.get("items")).get(4)).get("name")), "a line, a quote: " + gameMenu);
		String stackScript = script(c, "stack");
		check(stackScript.contains("on hzMakeMenus") && stackScript.split("\n")[1].trim().equals("hzMakeMenus"), "called first in openStack: " + stackScript);
		r = c.call("set_menus", "menus", List.of(LspJson.obj("name", "Game", "items", List.of("Only"))));
		stackScript = script(c, "stack");
		check(stackScript.split("on hzMakeMenus", -1).length == 2 && stackScript.split("\n  hzMakeMenus", -1).length == 2, "made again, once: " + stackScript);
		r = c.call("get_menus");
		boolean only = false;
		for (Object m : list(HzMcpTest.m(r.json()).get("menus"))) if ("Game".equals(map(m).get("name"))) only = list(map(m).get("items")).size() == 1;
		check(only, "one item now: " + r.text());

		// all kept by save_stack "changes", and again after reset_stack
		r = c.call("save_stack", "mode", "changes");
		check(!r.error, "saved: " + r.text());
		String xml = HzMcpImportExportTest.xmlOf(game);
		check(xml.contains("Clicky") && xml.contains("hzMakeMenus") && xml.contains("name=\"Intro\"") && xml.contains("name=\"Wide\"") && xml.contains("name=\"Bounce\""), "in the file: behavior, menus, timelines");
		byte[] pic = zipEntry(game, bmap);
		check(pic != null && (pixel(pic, 30, 80) & 0xffffff) == 0xff0000 && (pixel(pic, 50, 100) >>> 24) == 0, "the picture: red, with a hole");
		check((pixel(pic, 170, 170) & 0xffffff) == 0x00a000, "the area filled");
		r = c.call("reset_stack");
		check(!r.error, "reset: " + r.text());
		r = c.call("get_stack");
		List<Object> cards = list(HzMcpTest.m(r.json()).get("cards"));
		check(cards.size() == 3 && three.equals(map(cards.get(0)).get("key")) && two.equals(map(cards.get(2)).get("key")), "the cards in their order: " + r.text());
		check(script(c, three + go2.substring(go2.indexOf(":button:"))).contains("function square"), "the copied card's copy kept its script");
		r = c.call("go_card", "card", one);
		r = c.call("run_handler", "message", "mouseUp", "target", b);
		r = c.call("evaluate", "expression", "card field 1");
		check("behaved".equals(LspJson.str(HzMcpTest.m(r.json()), "value")), "the behavior, renamed, still on the button: " + r.text());
	}

	static void debugging(HzMcpTest.Client c, String go) throws Exception {
		// a breakpoint at a line of a function, hit three times, with the call stack, the variables and a watch
		HzMcpTest.Result r = c.call("debug_run", "message", "mouseUp", "target", go,
			"breakpoints", List.of(LspJson.obj("object", go, "line", 11)), "watch", List.of("n + 1", "total"));
		check(!r.error, "debug_run: " + r.text());
		Map<String, Object> d = map(HzMcpTest.m(r.json()).get("debug"));
		check(((Number) d.get("hitCount")).intValue() == 3, "three hits: " + r.text());
		Map<String, Object> h3 = map(list(d.get("hits")).get(2));
		check("square".equalsIgnoreCase(String.valueOf(h3.get("handler"))) && ((Number) h3.get("line")).intValue() == 11, "in square, line 11: " + h3);
		check("9".equals(String.valueOf(map(h3.get("variables")).get("r"))), "r is 9 at the third: " + h3);
		List<Object> calls = list(h3.get("calls"));
		check(calls.size() >= 2 && "mouseUp".equalsIgnoreCase(String.valueOf(map(calls.get(0)).get("handler"))), "called from mouseUp: " + calls);
		check(((Number) map(calls.get(0)).get("line")).intValue() == 4, "at its line 4: " + calls);
		check("4".equals(String.valueOf(map(h3.get("watch")).get("n + 1"))), "a watch in the frame: " + h3);
		check(String.valueOf(map(h3.get("watch")).get("total")).isEmpty() || "total".equals(map(h3.get("watch")).get("total")),
			"total is not square's (empty or its name): " + h3);
		r = c.call("evaluate", "expression", "card field 1");
		check("14".equals(LspJson.str(r.json(), "value")), "it ran to its end: " + r.text());

		// at a handler's start, only when a condition holds; stopAtHit ends the run there
		c.call("run_script", "script", "put empty into card field 1");
		r = c.call("debug_run", "message", "mouseUp", "target", go, "breakpoints",
			List.of(LspJson.obj("object", go, "handler", "square", "when", "n = 2")), "stopAtHit", 1);
		check(!r.error && Boolean.TRUE.equals(HzMcpTest.m(r.json()).get("ok")), "ended at the hit, not an error: " + r.text());
		d = map(HzMcpTest.m(r.json()).get("debug"));
		check(((Number) d.get("hitCount")).intValue() == 1 && String.valueOf(map(list(d.get("hits")).get(0)).get("params")).contains("2"), "n = 2 only: " + r.text());
		check(d.get("stopped") != null, "says it stopped: " + r.text());
		r = c.call("evaluate", "expression", "card field 1");
		check(LspJson.str(r.json(), "value").isEmpty(), "what came after the hit did not run: " + r.text());
		// the stack's idle messages go on after it, and after a run its time limit stopped (play sent none after either)
		c.call("set_script", "object", "this card", "script", "on idle\n  global gIdles\n  add 1 to gIdles\n  pass idle\nend idle", "show", false);
		c.call("run_script", "script", "global gIdles\nput 0 into gIdles");
		c.call("play", "seconds", 0.5);
		r = c.call("evaluate", "expression", "gIdles");
		check(Integer.parseInt(LspJson.str(r.json(), "value")) > 5, "idle after stopAtHit: " + r.text());
		r = c.call("run_script", "script", "repeat forever\n  get 1\nend repeat", "timeout", 0.3);
		check(r.error && r.text().toLowerCase().contains("timed out"), "the time limit: " + r.text());
		c.call("run_script", "script", "global gIdles\nput 0 into gIdles");
		c.call("play", "seconds", 0.5);
		r = c.call("evaluate", "expression", "gIdles");
		check(Integer.parseInt(LspJson.str(r.json(), "value")) > 5, "idle after a time limit: " + r.text());
		c.call("set_script", "object", "this card", "script", "", "show", false);

		// the trace: each statement, with what it changed
		r = c.call("debug_run", "message", "mouseUp", "target", go, "trace", 50);
		check(!r.error, "trace: " + r.text());
		d = map(HzMcpTest.m(r.json()).get("debug"));
		List<Object> steps = list(d.get("trace"));
		check(steps.size() > 10, "statements: " + r.text());
		boolean sawTotal = false;
		for (Object s : steps) if (map(s).get("changed") != null && map(map(s).get("changed")).containsKey("total")) sawTotal = true;
		check(sawTotal, "total's changes: " + r.text());

		// an error: the variables where it happened
		r = c.call("debug_run", "message", "broken", "target", go, "watch", List.of("x * 2"));
		check(HzMcpTest.m(r.json()).get("error") != null, "the run's error: " + r.text());
		d = map(HzMcpTest.m(r.json()).get("debug"));
		Map<String, Object> err = map(d.get("error"));
		check("7".equals(String.valueOf(map(err.get("variables")).get("x"))) && ((Number) err.get("line")).intValue() == 16, "x at line 16: " + err);
		check("14".equals(String.valueOf(map(err.get("watch")).get("x * 2"))), "the watch at the error: " + err);

		// refusals
		r = c.call("debug_run", "message", "mouseUp", "target", go, "breakpoints", List.of(LspJson.obj("object", go, "line", 8)));
		check(r.error && r.text().contains("empty"), "not on an empty line: " + r.text());
		r = c.call("debug_run", "message", "mouseUp", "target", go, "breakpoints", List.of(LspJson.obj("object", go, "handler", "nothing")));
		check(r.error && r.text().contains("no handler"), "no such handler: " + r.text());
		r = c.call("debug_run", "message", "mouseUp", "target", go);
		check(r.error && r.text().contains("breakpoints"), "something to watch: " + r.text());

		// profile: handlers, then lines
		r = c.call("profile", "message", "busy", "target", go);
		check(!r.error, "profile: " + r.text());
		Map<String, Object> p = map(HzMcpTest.m(r.json()).get("profile"));
		Map<String, Object> slow = null;
		for (Object h : list(p.get("handlers"))) if (String.valueOf(map(h).get("handler")).toLowerCase().contains("slow")) slow = map(h);
		check(slow != null && ((Number) slow.get("calls")).intValue() == 2000, "slow called 2000 times: " + r.text());
		r = c.call("profile", "message", "busy", "target", go, "lines", true, "limit", 5);
		p = map(HzMcpTest.m(r.json()).get("profile"));
		check(!r.error && list(p.get("lines")).size() > 0 && list(p.get("lines")).size() <= 5, "lines: " + r.text());
		boolean afterLine = false;
		for (Object l : list(p.get("lines"))) if (((Number) map(l).get("line")).intValue() == 28) afterLine = ((Number) map(l).get("count")).intValue() == 40000;
		check(afterLine, "put after s ran 40000 times: " + r.text());
		r = c.call("evaluate", "expression", "the number of lines of (\"a\" & return & \"b\")");
		check("2".equals(LspJson.str(r.json(), "value")), "runs as usual after: " + r.text());
	}
}
