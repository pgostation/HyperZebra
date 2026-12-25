import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Dialogues (DIALOGUE-SPEC-ja.md, stage 1) in the player's loop (PlayerSim): the example of the spec played as it is written
 * (talk, values in it, a face, choices, if, repeat, ! lines, wait, => another); the window made by create dialogue window, its
 * parts shown, emptied and hidden; ok, a click, the arrows and the digits, and the game not getting them; the three messages;
 * start, stop, advance, the currentDialogue and their errors; going to another card; the translation; the lines of talk that
 * look like scripts; what hz run and hz test do.
 */
public class DialogueTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void same(Object want, Object got, String what) { check(want.equals(got), what + ": " + got + " (not " + want + ")"); }
	private static PlayerSim sim;
	private static String fn(String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static boolean isError(String p) { return p.startsWith("scripterror") || p.startsWith("answer:"); }
	private static void msg(String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		noErrors(before, line);
	}
	private static void noErrors(int before, String what) {
		for (int i = before; i < sim.posts.size(); i++) if (isError(sim.posts.get(i))) throw new AssertionError(what + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static String error(String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		sim.turns(5);
		return errorSince(before, line);
	}
	private static String errorSince(int before, String what) {
		for (int i = before; i < sim.posts.size(); i++) if (isError(sim.posts.get(i))) return sim.posts.get(i);
		throw new AssertionError("no error for " + what + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void run(double seconds) { long end = sim.nanoTime() + (long) (seconds * 1e9); while (sim.nanoTime() < end) sim.turns(1); }
	/** Until the line is all out and what comes by itself after it is there */
	private static void allOut() { for (int i = 0; i < 600 && Reveals.revealing((OField) part("Text")); i++) run(0.02); run(0.1); }
	private static void key(boolean down, int code, char ch) { sim.events.add(new int[] {down ? PlayerHost.KEY_DOWN : PlayerHost.KEY_UP, 0, 0, 0, code, ch, 0}); sim.turns(4); }
	private static void press(int code, char ch) { key(true, code, ch); key(false, code, (char) 0); sim.turns(4); }
	private static void ok() { press(32, ' '); }
	private static void script(String... lines) { HZ.stack().curCard.setScript(String.join("\n", lines)); }

	private static OPanel panel;
	private static OObject part(String name) { for (OObject o : panel.members()) if (o.name.equals(name)) return o; throw new AssertionError("no part " + name); }
	private static String text(String name) { return part(name).getText(); }
	private static boolean shown(String name) { return part(name).isShown(); }
	private static List<String> choices() {
		ArrayList<String> out = new ArrayList<>();
		for (int i = 1; i <= 4; i++) { OButton b = (OButton) part("Choice " + i); if (b.isShown()) out.add((b.getHilite() ? "*" : "") + (b.enabled ? "" : "-") + b.label); }
		return out;
	}

	public static void main(String[] args) throws Exception {
		PCARD.language = "en"; // (the errors are compared in English)
		reader();
		Path dir = Files.createTempDirectory("hz-dialogue");
		Path folder = dir.resolve("Dialogue.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		Files.createDirectories(folder.resolve("Languages"));
		Files.writeString(folder.resolve("Languages/en.po"), "msgid \"\"\nmsgstr \"Content-Type: text/plain; charset=UTF-8\\n\"\n\n"
			+ "msgid \"店主\"\nmsgstr \"Keeper\"\n\nmsgid \"{1}は{2}枚だ。\"\nmsgstr \"{2} coins for the {1}.\"\n\nmsgid \"買う\"\nmsgstr \"Buy\"\n", StandardCharsets.UTF_8);
		sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard cd = HZ.stack().curCard;
		for (OField f : new ArrayList<>(cd.bg.fldList)) f.setVisible(false);
		for (OButton b : new ArrayList<>(cd.bg.btnList)) b.setVisible(false);

		// ---- without a window
		script("dialogue \"a\"", "  : one", "end dialogue");
		check(error("start dialogue \"a\"").contains("There is no panel Dialogue"), "no window: an error");
		same("", fn("the currentDialogue"), "and it has ended");

		// ---- the window
		msg("create dialogue window");
		panel = cd.panelNamed("Dialogue");
		check(panel != null && panel.members().size() == 9, "its parts");
		check(error("create dialogue window").contains("already"), "not twice");
		msg("hide panel \"Dialogue\"");
		gate();
		input();
		statements();
		Reveals.instant = true; // (one ok a line from here on)
		messages();
		words();
		cards();
		translation();
		errors();
		Reveals.instant = false;
		atOnce();
		System.out.println("DialogueTest: OK");
		System.exit(0);
	}

	/** The reader alone */
	private static void reader() throws Exception {
		List<String> s = List.of("on x", "end x", "dialogue \"門番\" who, n", "  門番 (Worried): 止まれ。--「\"だれ\"」 [Enter] で {n + 1}: {{x}}", "  & 続き ¬", "", "  -- a note",
			"  choose", "    - 帰る [if n > 1] [enabled if \"]\" is who]", "      ! get {", "        a: 1}", "    - 残る", "  end choose", "  ： 地の文", "  => \"別\" with 1, 2", "end dialogue", "on y", "end y");
		List<DialogueScript> all = DialogueScript.of(s);
		same(1, all.size(), "one dialogue");
		DialogueScript d = all.get(0);
		d.steps();
		check(d.problems.isEmpty(), "no problems: " + (d.problems.isEmpty() ? "" : d.problems.get(0).line() + " " + d.problems.get(0).error().getMessage()));
		same("門番", d.name, "its name");
		same(List.of("who", "n"), List.of(d.parameters), "its parameters");
		same(List.of("門番", "止まれ。--「\"だれ\"」 [Enter] で {1}: {x}}\n続き ¬", "帰る", "残る", "地の文"), d.texts(), "the texts to translate");
		boolean[] talk = DialogueScript.talkLines(s);
		check(talk[3] && talk[4] && !talk[9] && !talk[10] && !talk[16], "the lines of talk");
		ArrayList<String> joined = new ArrayList<>(s);
		TTalk.joinContinuationLines(joined);
		same(s.get(3), joined.get(3), "{{ in talk joins nothing");
		same(s.get(5), joined.get(5), "¬ in talk joins nothing");
		String[][] wrong = {
			{"what is this", "cannot be read"}, {"on: text", "cannot start with on"}, {"& more", "goes on with"}, {"- a choice", "between choose and end choose"},
			{"end choose", "no choose"}, {"choose", "Cannot find end choose"}, {"! if 1 then", "if"}, {"! end repeat", "repeat"}, {"!", "after the !"}, {"=>", "name of a dialogue"},
			{"a: {1", "}"}, {"a: x [voice]", "name of a sound"}, {": x [enabled if 1]", "for a choice"}};
		for (String[] w : wrong) {
			DialogueScript x = DialogueScript.of(List.of("dialogue \"x\"", w[0], "end dialogue")).get(0);
			x.steps();
			check(!x.problems.isEmpty() && x.problems.get(0).line() == 1 && x.problems.get(0).error().getMessage().contains(w[1]), w[0] + ": " + (x.problems.isEmpty() ? "none" : x.problems.get(0).error().getMessage()));
		}
	}

	/** The example of the spec's §3.2 */
	private static void gate() throws Exception {
		script("on go", "  global gLog, gKeys", "  put empty into gLog", "  start dialogue \"門番\"", "  put the currentDialogue & \"/\" after gLog", "end go",
			"function greet", "  return \"旅の人\"", "end greet",
			"on dialogueLine who, face, words", "  global gLog", "  put \"L:\" & who & \"|\" & face & \"|\" & words & \"/\" after gLog", "end dialogueLine",
			"on dialogueChoice n, words", "  global gLog", "  put \"C\" & n & words & \"/\" after gLog", "end dialogueChoice",
			"on dialogueDone name", "  global gLog", "  put \"D:\" & name & \"/\" after gLog", "end dialogueDone",
			"dialogue \"門番\"",
			"  ! global gKeys",
			"  門番 (Worried): ｜止《と》まれ。{greet()}か。",
			"  & 何かが来る。",
			"  choose",
			"    - 鍵を見せる [if gKeys > 0]",
			"      ! subtract 1 from gKeys",
			"      門番: よし、通れ。",
			"    - 話を聞く",
			"      => 昔話",
			"    - 金をわたす [enabled if gKeys > 9]",
			"      : わたした。",
			"    - 帰る",
			"      : 門番は黙っている。",
			"  end choose",
			"  : 鍵は{gKeys}本。",
			"end dialogue",
			"dialogue \"昔話\"",
			"  門番: むかし、",
			"end dialogue");
		msg("global gKeys\nput 2 into gKeys");
		check(!panel.getVisible(), "hidden before");
		CorePlayerTest.msg(sim, "go");
		sim.turns(3);
		same("門番/L:門番|Worried|止まれ。旅の人か。\n何かが来る。/", CorePlayerTest.global("gLog"), "it starts after the handler; the line's message");
		same("門番", fn("the currentDialogue"), "the currentDialogue");
		check(panel.getVisible() && shown("Name") && text("Name").equals("門番") && text("Text").equals("止まれ。旅の人か。\n何かが来る。"), "the window: " + text("Name") + ": " + text("Text"));
		OField f = (OField) part("Text");
		check(f.hasRubies() && Reveals.revealing(f) && !shown("Next") && choices().isEmpty(), "its ruby, letter by letter, no mark yet");
		allOut();
		check(!Reveals.revealing(f), "all out");
		same(List.of("*鍵を見せる", "話を聞く", "-金をわたす", "帰る"), choices(), "the choices come by themselves, the ones that can be chosen");
		check(!shown("Next"), "no mark with choices");
		String page = PartAccess.cardText(HZ.stack());
		check(page.endsWith("\nL\t門番: 止まれ。旅の人か。 何かが来る。\t1: 鍵を見せる, 2: 話を聞く, 3: 金をわたす, 4: 帰る\n"), "what a screen reader is told: " + page.substring(page.lastIndexOf('L')));
		msg("advance dialogue with choice 1");
		sim.turns(2);
		same("よし、通れ。", text("Text"), "the first choice's line");
		check(choices().isEmpty(), "the buttons went");
		check(CorePlayerTest.global("gLog").endsWith("C1鍵を見せる/L:門番||よし、通れ。/"), "dialogueChoice: " + CorePlayerTest.global("gLog"));
		ok();
		check(!Reveals.revealing(f) && shown("Next"), "ok: all of it at once, the mark");
		ok();
		same("鍵は1本。", text("Text"), "a line after the choices, the value in it");
		check(!shown("Name"), "no name");
		ok();
		ok();
		sim.turns(2);
		same("", fn("the currentDialogue"), "its end");
		check(CorePlayerTest.global("gLog").endsWith("D:門番/"), "dialogueDone");
		check(!panel.getVisible() && text("Text").isEmpty() && text("Name").isEmpty(), "emptied and hidden");
		check(!PartAccess.cardText(HZ.stack()).contains("\nL\t"), "nothing more to say");
		// the other ways
		msg("global gKeys\nput 0 into gKeys");
		CorePlayerTest.msg(sim, "go");
		sim.turns(3);
		allOut();
		same(List.of("*話を聞く", "-金をわたす", "帰る"), choices(), "[if] takes a choice out");
		check(error("advance dialogue with choice \"金をわたす\"").contains("cannot be chosen"), "one that cannot be chosen");
		msg("advance dialogue with choice \"話を聞く\"");
		sim.turns(2);
		same("昔話", fn("the currentDialogue"), "=> another");
		same("むかし、", text("Text"), "in the same window");
		msg("stop dialogue");
		same("", fn("the currentDialogue"), "stopped");
		// advanced in the handler that started it: each line is said once
		msg("global gLog\nput empty into gLog\nstart dialogue \"昔話\"\nadvance dialogue");
		sim.turns(5);
		same("L:門番||むかし、/", CorePlayerTest.global("gLog"), "started and advanced in one handler");
		msg("stop dialogue");
		check(!panel.getVisible() && !CorePlayerTest.global("gLog").contains("D:昔話"), "stop: hidden, no dialogueDone");
	}

	/** Who gets the keys and the clicks (§3.5) */
	private static void input() throws Exception {
		script("on stepFrame", "  global gJump, gHeld", "  if actionPressed(\"ok\") then add 1 to gJump", "  put actionHeld(\"ok\") & actionAxis(\"move y\") into gHeld", "end stepFrame",
			"on mouseUp", "  global gClicks", "  add 1 to gClicks", "end mouseUp",
			"on keyDown k", "  global gKeysSeen", "  put k after gKeysSeen", "end keyDown", "on arrowKey", "end arrowKey",
			"dialogue \"i\"", "  : one", "  choose", "    - A", "    - B [enabled if false]", "    - C", "  end choose", "  : two", "end dialogue",
			"dialogue \"last\"", "  : one", "  choose", "    - A", "    - B", "  end choose", "end dialogue");
		msg("set the stepRate of this card to 60");
		msg("global gJump, gClicks, gKeysSeen\nput 0 into gJump\nput 0 into gClicks\nput empty into gKeysSeen");
		ok();
		run(0.1);
		same("1", CorePlayerTest.global("gJump"), "ok is the game's without a dialogue");
		same(" ", CorePlayerTest.global("gKeysSeen"), "and its keyDown");
		msg("set the revealSpeed of card field \"Text\" to 3"); // (slow: the press comes while the letters do)
		msg("start dialogue \"i\"");
		run(0.1);
		key(true, 32, ' ');
		run(0.2);
		same("false0", CorePlayerTest.global("gHeld"), "held for the dialogue: not for the game");
		check(choices().equals(List.of("*A", "-B", "C")), "ok: the line all out, its choices: " + choices());
		key(false, 32, (char) 0);
		press(40, (char) 31);
		same(List.of("A", "-B", "*C"), choices(), "down goes over the one that cannot be chosen");
		press(40, (char) 31);
		same(List.of("*A", "-B", "C"), choices(), "and round");
		press(38, (char) 30);
		same(List.of("A", "-B", "*C"), choices(), "up");
		press(50, '2');
		check(choices().size() == 3, "2: not the one that cannot be chosen");
		press(51, '3');
		check(choices().isEmpty() && text("Text").equals("two"), "3 chooses C");
		// a click on the card: the dialogue's, not the card's
		sim.click(300, 10);
		sim.turns(6);
		check(shown("Next"), "a click: all of the line");
		key(true, 32, ' ');
		run(0.2);
		same("", fn("the currentDialogue"), "ok ends it");
		same("1", CorePlayerTest.global("gJump"), "the ok that ended it is not a jump");
		same("false0", CorePlayerTest.global("gHeld"), "nor held, until it is let go");
		key(false, 32, (char) 0);
		run(0.1);
		same("0", CorePlayerTest.global("gClicks"), "the card got no click");
		same(" ", CorePlayerTest.global("gKeysSeen"), "and no keyDown");
		ok();
		run(0.1);
		same("2", CorePlayerTest.global("gJump"), "then it is the game's again");
		sim.click(300, 10);
		sim.turns(4);
		same("1", CorePlayerTest.global("gClicks"), "a click too");
		// the choice buttons and the author's own button
		msg("set the revealSpeed of card field \"Text\" to 30");
		OButton c = (OButton) part("Choice 3");
		msg("start dialogue \"i\"");
		run(0.3);
		check(choices().size() == 3, "the choices");
		sim.click(c.left + 20, c.top + 8);
		sim.turns(6);
		check(choices().isEmpty() && text("Text").equals("two"), "a click on a choice");
		// the mouse left there points at nothing the next time, until it moves; then the keys have it again
		msg("stop dialogue");
		msg("start dialogue \"i\"");
		run(0.5);
		same(List.of("*A", "-B", "C"), choices(), "the mouse resting where a choice comes");
		sim.mouseX++;
		sim.events.add(new int[]{PlayerSim.MOVE, sim.mouseX, sim.mouseY, 0, 0, 0, 0});
		run(0.5);
		same(List.of("A", "-B", "*C"), choices(), "it moves: that one");
		press(38, (char) 30);
		run(0.5);
		same(List.of("*A", "-B", "C"), choices(), "up, with the mouse at rest on the other");
		// one whose taking ends the dialogue, and its window with it, from the button's own click
		msg("stop dialogue");
		OButton c1 = (OButton) part("Choice 1");
		java.io.PrintStream err = System.err;
		java.io.ByteArrayOutputStream told = new java.io.ByteArrayOutputStream();
		msg("start dialogue \"last\"");
		run(0.3);
		System.setErr(new java.io.PrintStream(told, true));
		sim.click(c1.left + 20, c1.top + 8);
		sim.turns(6);
		System.setErr(err);
		check(Dialogues.none() && told.size() == 0, "a click on a choice that ends it: " + told);
		msg("start dialogue \"i\"");
		run(0.3);
		sim.click(c.left + 20, c.top + 8);
		sim.turns(6);
		same("two", text("Text"), "and the next one takes its click");
		msg("doMenu \"New Button\"");
		msg("choose browse tool");
		OButton own = HZ.stack().curCard.btnList.get(HZ.stack().curCard.btnList.size() - 1);
		own.setRect(5, 5, 60, 25);
		own.setScript("on mouseUp\nglobal gOwn\nadd 1 to gOwn\nend mouseUp");
		msg("global gOwn\nput 0 into gOwn");
		sim.click(20, 15);
		sim.turns(6);
		same("1", CorePlayerTest.global("gOwn"), "the author's button gets its click");
		check(text("Text").equals("two") && !fn("the currentDialogue").isEmpty(), "and the dialogue stays");
		msg("stop dialogue");
		own.setVisible(false);
		msg("set the stepRate of this card to 0");
		// the pad's button 1
		msg("set the revealSpeed of card field \"Text\" to 3");
		msg("start dialogue \"i\"");
		run(0.1);
		sim.pad = 1L;
		run(0.1);
		check(choices().size() == 3, "pad 1 is ok");
		sim.pad = 0;
		run(0.1);
		msg("stop dialogue");
	}

	/** ! lines: variables, if, repeat, wait, exit (§3.2) */
	private static void statements() throws Exception {
		script("local sCount", "on setCount n", "  put n into sCount", "end setCount", "function count", "  return sCount", "end count",
			"on stepFrame", "  global gFrames", "  add 1 to gFrames", "end stepFrame",
			"dialogue \"v\" item, price",
			"  ! put 1 into n",
			"  ! add 1 to n",
			"  : {item}は{price}、{n}",
			"  ! setCount 5",
			"  : {count()} {sCount}",
			"  ! if n = 2 then",
			"    : two",
			"  ! else if n = 3 then",
			"    : three",
			"  ! else",
			"    : other",
			"  ! end if",
			"  ! repeat with i = 1 to 3",
			"    ! if i = 2 then next repeat",
			"    : i{i}",
			"  ! end repeat",
			"  ! repeat for each word w in \"a b c\"",
			"    ! if w = \"b\" then exit repeat",
			"    : w{w}",
			"  ! end repeat",
			"  ! repeat 2 times",
			"    : r",
			"  ! end repeat",
			"  ! put 0 into k",
			"  ! repeat while k < 2",
			"    ! add 1 to k",
			"    : k{k}",
			"  ! end repeat",
			"  ! put item into ¬",
			"  other",
			"  : {other}! [if n = 2]",
			"  : never [if n = 3]",
			"  ! if n = 2 then exit dialogue",
			"  : never",
			"end dialogue",
			"dialogue \"w\"", "  : before", "  ! wait 0.5 seconds", "  : after", "  ! wait until sCount = 9", "  : nine", "end dialogue");
		msg("set the revealSpeed of card field \"Text\" to 30");
		Reveals.instant = true; // (the player's "show text at once": one ok a line)
		msg("start dialogue \"v\" with \"りんご\", 100 + 20");
		ArrayList<String> said = new ArrayList<>();
		for (int i = 0; i < 30 && !Dialogues.current().isEmpty(); i++) {
			sim.turns(3);
			if (!Dialogues.current().isEmpty()) said.add(text("Text"));
			CorePlayerTest.msg(sim, "advance dialogue");
			sim.turns(2);
		}
		same(List.of("りんごは120、2", "5 5", "two", "i1", "i3", "wa", "r", "r", "k1", "k2", "りんご!"), said, "the lines in their order");
		Reveals.instant = false;
		// wait: the dialogue's only; its window goes meanwhile
		msg("set the stepRate of this card to 60");
		msg("start dialogue \"w\"");
		sim.turns(3);
		ok();
		ok();
		msg("global gFrames\nput 0 into gFrames");
		run(0.3);
		check(!panel.getVisible() && !Dialogues.holds(), "the window goes while it waits");
		check(Integer.parseInt(CorePlayerTest.global("gFrames")) >= 12, "the game loop goes on: " + CorePlayerTest.global("gFrames"));
		run(0.4);
		check(panel.getVisible() && text("Text").equals("after"), "after the wait");
		ok();
		ok();
		run(0.2);
		check(!panel.getVisible(), "wait until");
		msg("setCount 9");
		run(0.1);
		same("nine", text("Text"), "until it is so");
		// paused: nothing goes on
		msg("stop dialogue");
		msg("start dialogue \"w\"");
		sim.turns(3);
		ok();
		ok();
		msg("pause game");
		run(1);
		check(!panel.getVisible(), "paused: the wait stands still");
		msg("resume game");
		run(0.6);
		check(panel.getVisible() && text("Text").equals("after"), "and goes on");
		msg("stop dialogue");
		// started while the window is in the back (pauseWhenInactive): it begins as the window comes to the front
		boolean pauses = HZ.stack().pauseWhenInactive;
		HZ.stack().pauseWhenInactive = true;
		GameLoop.hostActive(false);
		run(0.1);
		msg("start dialogue \"w\"");
		run(1);
		check(Dialogues.current().equals("w") && !panel.getVisible(), "in the back: it has its name and has not begun");
		GameLoop.hostActive(true);
		run(0.2);
		check(panel.getVisible(), "in front: it begins");
		HZ.stack().pauseWhenInactive = pauses;
		msg("stop dialogue");
		msg("set the stepRate of this card to 0");
	}

	private static void messages() throws Exception {
		// a handler that stops it, one that starts another, one that is not there
		script("on dialogueLine who, face, words", "  if words = \"stop\" then stop dialogue", "end dialogueLine",
			"on dialogueDone name", "  global gDone", "  put name & \",\" after gDone", "  if name = \"m1\" then start dialogue \"m2\"", "end dialogueDone",
			"dialogue \"m1\"", "  : a", "end dialogue", "dialogue \"m2\"", "  : b", "  : stop", "  : never", "end dialogue");
		msg("global gDone\nput empty into gDone");
		msg("start dialogue \"m1\"");
		sim.turns(3);
		ok();
		sim.turns(3);
		same("m2", Dialogues.current(), "dialogueDone starts another");
		same("b", text("Text"), "its line");
		ok();
		sim.turns(3);
		same("", Dialogues.current(), "stopped in dialogueLine");
		same("m1,", CorePlayerTest.global("gDone"), "only the one that came to its end");
		check(!panel.getVisible(), "hidden");
	}

	/** start, stop, advance and their errors (§3.3) */
	private static void words() throws Exception {
		script("dialogue \"a\"", "  : a1", "  : a2", "end dialogue", "dialogue \"b\"", "  : b1", "end dialogue",
			"on waits", "  start dialogue \"a\"", "  wait until the currentDialogue is empty", "end waits");
		check(error("start dialogue \"none\"").contains("no dialogue named none"), "no such dialogue");
		check(error("start dialogue").contains("Use start dialogue"), "no name");
		msg("advance dialogue"); // (nothing goes on: nothing)
		msg("stop dialogue");
		check(error("waits").contains("cannot wait for a dialogue"), "a handler cannot wait for it");
		msg("stop dialogue");
		msg("start dialogue \"a\"");
		sim.turns(3);
		check(error("advance dialogue with choice 1").contains("nothing to choose"), "no choices");
		msg("start dialogue \"b\"");
		sim.turns(3);
		check(Dialogues.current().equals("b") && text("Text").equals("b1") && panel.getVisible(), "another: the first ends");
		msg("stop dialogue");
		// in a field, the field as it was afterwards
		msg("doMenu \"New Field\"");
		msg("choose browse tool");
		OField f = HZ.stack().curCard.fldList.get(HZ.stack().curCard.fldList.size() - 1);
		f.setVisible(false);
		msg("start dialogue \"a\" in card field id " + f.id);
		sim.turns(3);
		check(f.getVisible() && f.getText().equals("a1") && !panel.getVisible(), "in a field: " + f.getText());
		ok();
		same("a2", f.getText(), "its next line");
		ok();
		check(!f.getVisible() && f.getText().isEmpty() && Dialogues.none(), "the field as it was");
		// a panel of another name
		msg("create dialogue window \"Balloon\"");
		msg("hide panel \"Balloon\"");
		OPanel first = panel;
		panel = HZ.stack().curCard.panelNamed("Balloon");
		msg("start dialogue \"a\" in panel \"Balloon\"");
		sim.turns(3);
		check(panel.getVisible() && text("Text").equals("a1") && !first.getVisible(), "in panel");
		msg("stop dialogue");
		panel = first;
	}

	/** Another card (§5) */
	private static void cards() throws Exception {
		OStack st = HZ.stack();
		OCard one = st.curCard;
		String stackScript = String.join("\n", st.scriptList);
		st.setScript("dialogue \"s\"\n  : s1\n  : s2\nend dialogue");
		script("dialogue \"c\"", "  : c1", "end dialogue");
		msg("start dialogue \"c\"");
		sim.turns(3);
		msg("go next card");
		sim.turns(5);
		check(Dialogues.none(), "the card's own ends with it");
		msg("go card id " + one.id);
		sim.turns(3);
		check(!panel.getVisible() && text("Text").isEmpty(), "its window is empty and hidden");
		msg("start dialogue \"s\"");
		sim.turns(3);
		same("s1", text("Text"), "the stack's, found from the card");
		msg("doMenu \"New Card\"");
		sim.turns(5);
		check(Dialogues.none(), "no window there: it ends");
		OCard two = st.curCard;
		msg("create dialogue window");
		msg("hide panel \"Dialogue\"");
		msg("go card id " + one.id);
		msg("start dialogue \"s\"");
		sim.turns(3);
		msg("go card id " + two.id);
		sim.turns(5);
		OPanel first = panel;
		panel = st.curCard.panelNamed("Dialogue");
		check(!Dialogues.none() && panel.getVisible() && text("Text").equals("s1") && !first.getVisible(), "the window is there too: it goes on");
		ok();
		same("s2", text("Text"), "with its next line");
		msg("stop dialogue");
		msg("go card id " + one.id);
		sim.turns(3);
		panel = first;
		st.setScript(stackScript);
	}

	/** The stack's own translation (§6) */
	private static void translation() throws Exception {
		script("on dialogueLine who, face, words", "  global gSaid", "  put who & \"|\" & words into gSaid", "end dialogueLine",
			"on dialogueChoice n, words", "  global gChose", "  put n & words into gChose", "end dialogueChoice",
			"dialogue \"t\"", "  店主: {item()}は{100 + 20}枚《まい》だ。", "  choose", "    - 買《か》う", "    - やめる", "  end choose", "end dialogue",
			"function item", "  return \"りんご\"", "end item");
		HZ.setIntl(new International("en"));
		msg("start dialogue \"t\"");
		run(0.3);
		same("120 coins for the りんご.", text("Text"), "translated, the values where the translation has them");
		same("Keeper", text("Name"), "the name");
		same(List.of("*Buy", "やめる"), choices(), "the choices; one without a translation as it is");
		same("店主|120 coins for the りんご.", CorePlayerTest.global("gSaid"), "dialogueLine: the name as it is written, the words shown");
		msg("advance dialogue with choice \"Buy\"");
		same("1買う", CorePlayerTest.global("gChose"), "dialogueChoice: the words as they are written");
		HZ.setIntl(new International("ja"));
		msg("stop dialogue");
		msg("start dialogue \"t\"");
		run(0.3);
		same("りんごは120枚だ。", text("Text"), "in its own language");
		check(((OField) part("Text")).hasRubies(), "with its ruby");
		msg("stop dialogue");
		// what the translation tools list
		java.util.Map<String, String> all = HzMcpLanguages.shownTexts(HZ.stack());
		for (String t : new String[] {"店主", "{1}は{2}枚だ。", "買う", "やめる"}) check(all.containsKey(t), "listed for translating: " + t);
	}

	private static void errors() throws Exception {
		HZ.setIntl(new International("en"));
		PCARD.language = "en";
		script("dialogue \"bad\"", "  : a", "  what", "end dialogue",
			"dialogue \"e1\"", "  : {nothing of}", "end dialogue",
			"dialogue \"e2\"", "  : a", "  ! put 1 into", "  : b", "end dialogue",
			"dialogue \"e3\"", "  => none", "end dialogue",
			"dialogue \"many\"", "  choose", "  - 1", "  - 2", "  - 3", "  - 4", "  - 5", "  end choose", "end dialogue");
		String e = error("start dialogue \"bad\"");
		check(e.contains("line 3") && e.contains("cannot be read"), "a line that cannot be read: " + e);
		for (String name : new String[] {"e1", "e2", "e3", "many"}) {
			int before = sim.posts.size();
			CorePlayerTest.msg(sim, "start dialogue \"" + name + "\"");
			sim.turns(3);
			if (name.equals("e2")) ok();
			String got = errorSince(before, name);
			check(Dialogues.none() && !panel.getVisible(), name + ": it ends there");
			if (name.equals("e3")) check(got.contains("none"), got);
			if (name.equals("many")) check(got.contains("Choice 5"), got);
		}
	}

	/** hz run, hz test: advance dialogue goes through it in a handler (§5) */
	private static void atOnce() throws Exception {
		script("on walk", "  global gSeen", "  put empty into gSeen", "  start dialogue \"o\"", "  repeat 9 times", "    advance dialogue",
			"    if the currentDialogue is empty then exit repeat", "    put card field \"Text\" & \"/\" after gSeen",
			"    if card field \"Text\" = \"two\" then", "      advance dialogue with choice \"B\"", "      put card field \"Text\" & \"/\" after gSeen", "    end if", "  end repeat", "end walk",
			"dialogue \"o\"", "  : one", "  ! wait 1 second", "  : two", "  choose", "  - A", "    : a", "  - B", "    : b", "  end choose", "end dialogue");
		msg("set the revealSpeed of card field \"Text\" to 10");
		Dialogues.atOnce = true;
		msg("walk");
		Dialogues.atOnce = false;
		same("one/two/b/", CorePlayerTest.global("gSeen"), "line by line in one handler");
		check(Dialogues.none() && !panel.getVisible(), "to its end");
	}
}
