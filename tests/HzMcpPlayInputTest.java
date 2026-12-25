import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's play with inputs at times of its clock (a key held from 0.2 s to 0.5 s moves a counter only then; a key pressed
 * sends keyDown and arrowKey), hover (mouseEnter, mouseWithin, mouseLeave as the pointer goes from part to part; the pointer
 * stays for later plays and goes to what click clicks), play's film (a sheet, the frames, a GIF written beside the stack) and
 * the sounds a run made heard (play with notes, a sound the stack lacks, beep, speak). Everything under a temporary folder.
 */
public class HzMcpPlayInputTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static Map<String, Object> map(Object o) { return HzMcpMediaTextTest.map(o); }
	static List<Object> list(Object o) { return HzMcpMediaTextTest.list(o); }
	static String value(HzMcpTest.Client c, String expr) throws Exception { return String.valueOf(map(c.call("evaluate", "expression", expr).json()).get("value")); }

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-play-input");
		Files.createDirectories(work.resolve("home"));
		Path game = work.resolve("Game.hzb");
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			check(!c.call("new_stack", "path", game.toString()).error, "made");
			check(!c.call("set_script", "object", "stack", "script", String.join("\n",
				"on keyDown k", "  global gLog", "  put k after gLog", "  pass keyDown", "end keyDown",
				"on arrowKey d", "  global gLog", "  put \"[\" & d & \"]\" after gLog", "end arrowKey",
				"on idle", "  global gX, gTimes", "  if keyHeld(\"right\") then", "    add 1 to gX", "    put the ticks into gTimes", "  end if", "end idle")).error, "the stack script");
			inputs(c);
			hover(c);
			film(c, work);
			sounds(c);
			for (String t : new String[] {"get_user_focus", "get_app_errors", "wait_for_user"}) {
				HzMcpTest.Result r = c.call(t);
				check(r.error && r.text().contains("attach_app"), t + " needs the app: " + r.text());
			}
		}
		System.out.println("HzMcpPlayInputTest passed");
	}

	static void inputs(HzMcpTest.Client c) throws Exception {
		HzMcpTest.Result r = c.call("play", "seconds", 1, "inputs", List.of(
			LspJson.obj("at", 0.2, "down", "right"), LspJson.obj("at", 0.5, "up", "right"),
			LspJson.obj("at", 0.7, "press", "a"), LspJson.obj("at", 0.8, "press", "left", "for", 0.05)));
		check(!r.error, "played: " + r.text());
		Map<String, Object> m = map(r.json());
		List<Object> done = list(m.get("inputsDone"));
		check(done.size() == 6 && "right".equals(map(done.get(0)).get("down")) && num(map(done.get(0)).get("atMs")) == 200
			&& "right".equals(map(done.get(1)).get("up")) && num(map(done.get(1)).get("atMs")) == 500, "the inputs at their times: " + r.text());
		int x = Integer.parseInt(value(c, "gX"));
		check(x >= 12 && x <= 24, "right held for 0.3 s of idles at 1/60 s: " + x);
		String log = value(c, "gLog");
		check(log.contains("[right]") && log.contains("a") && log.contains("[left]"), "the keys' messages: " + log);
		// (nothing held after the play)
		check(!c.call("play", "seconds", 0.3).error && Integer.parseInt(value(c, "gX")) == x, "the key was let go");
		check(c.call("play", "seconds", 1, "inputs", List.of(LspJson.obj("at", 2, "press", "a"))).error, "at past the end");
		HzMcpTest.Result bad = c.call("play", "seconds", 1, "inputs", List.of(LspJson.obj("at", 0, "press", "nokey")));
		check(bad.error && bad.text().contains("no key named"), "an unknown key: " + bad.text());
	}

	static void hover(HzMcpTest.Client c) throws Exception {
		String parts = String.join("\n",
			"on mouseEnter", "  global gHover", "  put \"enter \" & the short name of me & return after gHover", "end mouseEnter",
			"on mouseLeave", "  global gHover", "  put \"leave \" & the short name of me & return after gHover", "end mouseLeave",
			"on mouseWithin", "  global gWithin", "  add 1 to gWithin", "end mouseWithin",
			"on mouseUp", "  global gHover", "  put \"click \" & the short name of me & return after gHover", "end mouseUp");
		check(!c.call("new_part", "kind", "button", "name", "A", "rect", List.of(10, 10, 110, 40), "script", parts).error, "A");
		check(!c.call("new_part", "kind", "button", "name", "B", "rect", List.of(10, 60, 110, 90), "script", parts).error, "B");
		String keyA = keyOf(c, "A"), keyB = keyOf(c, "B");
		HzMcpTest.Result r = c.call("hover", "to", "card button \"A\"", "stay", 0.5);
		Map<String, Object> p = map(map(r.json()).get("pointer"));
		check(!r.error && keyA.equals(p.get("over")) && list(p.get("messages")).size() == 1
			&& num(map(p.get("mouseWithin")).get(keyA)) >= 3, "on A: mouseEnter, then mouseWithin: " + r.text());
		r = c.call("hover", "to", "card button \"B\"");
		p = map(map(r.json()).get("pointer"));
		List<Object> msgs = list(p.get("messages"));
		check(!r.error && keyB.equals(p.get("over")) && msgs.size() == 2 && "mouseLeave".equals(map(msgs.get(0)).get("message"))
			&& keyA.equals(map(msgs.get(0)).get("to")) && "mouseEnter".equals(map(msgs.get(1)).get("message")), "A left, B entered: " + r.text());
		int within = Integer.parseInt(value(c, "gWithin"));
		r = c.call("play", "seconds", 0.5);
		check(!r.error && Integer.parseInt(value(c, "gWithin")) > within, "a later play: mouseWithin to B still: " + r.text());
		r = c.call("hover", "to", List.of(300, 250));
		check(!r.error && "card".equals(map(map(r.json()).get("pointer")).get("over")), "off the buttons: " + r.text());
		r = c.call("click", "object", "card button \"A\"");
		check(!r.error, "clicked: " + r.text());
		String hovered = value(c, "gHover");
		check(hovered.endsWith("enter A\nclick A\n") || hovered.endsWith("enter A\rclick A\r"), "the pointer got to A before the click: " + hovered);
		check(c.call("hover").error, "hover needs to");
	}

	static String keyOf(HzMcpTest.Client c, String name) throws Exception {
		for (Object o : list(map(c.call("get_card").json()).get("cardParts"))) if (name.equals(map(o).get("name"))) return String.valueOf(map(o).get("key"));
		throw new AssertionError("no part " + name);
	}

	static void film(HzMcpTest.Client c, Path work) throws Exception {
		check(!c.call("set_script", "object", "card button \"A\"", "script", "on idle\nend idle").error, "A quiet");
		HzMcpTest.Result r = c.call("play", "seconds", 1, "film", LspJson.obj("max", 5, "gif", "Anim.gif"));
		Map<String, Object> m = map(r.json());
		List<Object> frames = list(m.get("film"));
		check(!r.error && frames.size() == 5 && num(map(frames.get(0)).get("atMs")) == 0 && num(map(frames.get(4)).get("atMs")) == 1000
			&& r.images.size() == 1, "five frames on one sheet: " + r.text());
		byte[] gif = Files.readAllBytes(work.resolve("Anim.gif"));
		check(new String(gif, 0, 6, java.nio.charset.StandardCharsets.US_ASCII).equals("GIF89a"), "the GIF beside the stack");
		r = c.call("play", "seconds", 0.5, "film", LspJson.obj("max", 3, "gif", "Anim.gif"));
		check(String.valueOf(map(r.json()).get("filmError")).contains("there already"), "no GIF written over: " + r.text());
		r = c.call("play", "seconds", 0.5, "film", LspJson.obj("max", 3, "as", "frames"));
		check(!r.error && r.images.size() == 3, "a picture each: " + r.text());
		r = c.call("hover", "to", "card button \"B\"", "film", true);
		check(!r.error && r.images.size() == 1 && !list(map(r.json()).get("film")).isEmpty(), "hover filmed: " + r.text());
		check(c.call("play", "film", LspJson.obj("max", 99)).error, "too many frames");
	}

	static void sounds(HzMcpTest.Client c) throws Exception {
		HzMcpTest.Result r = c.call("run_script", "script", String.join("\n",
			"play \"boing\"", "play \"harpsichord\" \"c4q e g\"", "beep 2", "speak \"Hello there\"", "play \"nosuch\"", "play stop"));
		check(!r.error, "ran: " + r.text());
		Map<String, Object> m = map(r.json());
		List<Object> heard = list(m.get("sounds"));
		check(heard.size() == 6, "six things heard: " + r.text());
		check("boing".equals(map(heard.get(0)).get("play")) && "builtIn".equals(map(heard.get(0)).get("from")), "boing: " + heard.get(0));
		Map<String, Object> h = map(heard.get(1));
		check("harpsichord".equals(h.get("play")) && "c4q e4q g4q".equals(h.get("notes")) && ((Number) h.get("seconds")).doubleValue() == 1.5, "the notes: " + h);
		check(num(map(heard.get(2)).get("beep")) == 2, "beep 2: " + heard.get(2));
		check("Hello there".equals(map(heard.get(3)).get("speak")), "speak: " + heard.get(3));
		check(Boolean.TRUE.equals(map(heard.get(4)).get("notFound")) && String.valueOf(m.get("soundNote")).contains("Couldn't load sound"), "not found: " + r.text());
		check("play stop".equals(map(heard.get(5)).get("stop")), "stopped: " + heard.get(5));
		// sound channels (SOUND-MIXER-SPEC-ja.md): the channel and the fade of a line; the notes of one line are one entry
		r = c.call("run_script", "script", String.join("\n", "play \"boing\" on soundChannel \"Music\" looping with fade 1.5 seconds", "play \"BOING\" on soundChannel \"Music\" looping",
			"play \"harpsichord\" \"c4q e g\" on soundChannel \"Effects\"", "play \"nosuch\" on soundChannel \"Effects\"", "put the result into why", "play stop on soundChannel \"Music\" with fade 30 ticks",
			"play \"boing\" on soundChannel 2", "put the playing of soundChannel \"Effects\" && why"));
		check(!r.error, "ran: " + r.text());
		heard = list(map(r.json()).get("sounds"));
		check(heard.size() == 5, "the same tune again is not played again: " + heard);
		h = map(heard.get(0));
		check("boing".equals(h.get("play")) && "Music".equals(h.get("channel")) && Boolean.TRUE.equals(h.get("looping")) && ((Number) h.get("fade")).doubleValue() == 1.5 && "builtIn".equals(h.get("from")), "a looping sound: " + h);
		h = map(heard.get(1));
		check("Effects".equals(h.get("channel")) && "c4q e4q g4q".equals(h.get("notes")) && ((Number) h.get("seconds")).doubleValue() == 1.5 && h.get("fade") == null, "notes on a channel: " + h);
		check(Boolean.TRUE.equals(map(heard.get(2)).get("notFound")) && "Effects".equals(map(heard.get(2)).get("channel")), "not found: " + heard.get(2));
		h = map(heard.get(3));
		check("play stop".equals(h.get("stop")) && "Music".equals(h.get("channel")) && ((Number) h.get("fade")).doubleValue() == 0.5, "stopped: " + h);
		check(num(map(heard.get(4)).get("channel")) == 2, "a numbered channel: " + heard.get(4));
		check(r.text().contains("true Couldn't load sound"), "what the script sees: " + r.text());
		r = c.call("run_script", "script", "put 1 into x");
		check(map(r.json()).get("sounds") == null, "a quiet run lists none: " + r.text());
	}

	static int num(Object o) { return o == null ? -1 : ((Number) o).intValue(); }
}
