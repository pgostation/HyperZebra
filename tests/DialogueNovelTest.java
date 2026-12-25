import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Dialogues, stage 2 (DIALOGUE-SPEC-ja.md §3.1, §3.4, §3.5, §7) in the player's loop: [once] for lines and choices and its
 * marks in the save slot (another slot, an emptied one, the same words twice); [voice …], its stop, a sound that is not there;
 * the Face button; the dialogueAuto, also after a voice and at a line shown at once; the dialogueSkip over lines read, its
 * end at one not read, at choices and at the player's ok, the marks kept beside the slots; the dialogueLog with its rubies.
 */
public class DialogueNovelTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void same(Object want, Object got, String what) { check(want.equals(got), what + ": " + got + " (not " + want + ")"); }
	private static PlayerSim sim;
	private static OPanel panel;
	private static boolean isError(String p) { return p.startsWith("scripterror") || p.startsWith("answer:"); }
	private static String fn(String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (isError(sim.posts.get(i))) throw new AssertionError(line + " → " + sim.posts.get(i));
	}
	private static String error(String line) throws Exception {
		int before = sim.posts.size();
		HZ.setIntl(new International("en")); // (compared in English)
		CorePlayerTest.msg(sim, line);
		sim.turns(5);
		HZ.setIntl(new International("ja"));
		for (int i = before; i < sim.posts.size(); i++) if (isError(sim.posts.get(i))) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
	private static void run(double seconds) { long end = sim.nanoTime() + (long) (seconds * 1e9); while (sim.nanoTime() < end) sim.turns(1); }
	private static void ok() { press(32, ' '); }
	private static void press(int code, char ch) {
		sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, code, ch, 0}); sim.turns(4);
		sim.events.add(new int[] {PlayerHost.KEY_UP, 0, 0, 0, code, 0, 0}); sim.turns(4);
	}
	private static void script(String... lines) { HZ.stack().curCard.setScript(String.join("\n", lines)); }
	private static OObject part(String name) { for (OObject o : panel.members()) if (o.name.equals(name)) return o; throw new AssertionError("no part " + name); }
	private static String text() { return part("Text").getText(); }
	private static List<String> choices() {
		ArrayList<String> out = new ArrayList<>();
		for (int i = 1; i <= 4; i++) { OButton b = (OButton) part("Choice " + i); if (b.isShown()) out.add(b.label); }
		return out;
	}
	private static void start(String name) { msg("start dialogue \"" + name + "\""); sim.turns(3); }
	/** Through a dialogue with ok, the first choice each time: the lines it showed */
	private static String through(String name) {
		StringBuilder b = new StringBuilder();
		start(name);
		for (int i = 0; i < 30 && !Dialogues.none(); i++) {
			b.append(text()).append('/');
			List<String> c = choices();
			if (!c.isEmpty()) b.append(c);
			ok();
		}
		return b.toString();
	}

	private static Path saves;
	public static void main(String[] args) throws Exception {
		PCARD.language = "en"; // (the errors are compared in English)
		Path dir = Files.createTempDirectory("hz-novel");
		saves = dir.resolve("Saves");
		System.setProperty("hz.saves.dir", saves.toString());
		Path folder = dir.resolve("Novel.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		Files.createDirectories(folder.resolve("Languages"));
		Files.writeString(folder.resolve("Languages/en.po"), "msgid \"\"\nmsgstr \"Content-Type: text/plain; charset=UTF-8\\n\"\n\n"
			+ "msgid \"店主\"\nmsgstr \"Keeper\"\n\nmsgid \"今日は。\"\nmsgstr \"Good day.\"\n", StandardCharsets.UTF_8);
		sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		HZ.setIntl(new International("en"));
		reader();
		HZ.setIntl(new International("ja"));
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard cd = HZ.stack().curCard;
		for (OField f : new ArrayList<>(cd.bg.fldList)) f.setVisible(false);
		for (OButton b : new ArrayList<>(cd.bg.btnList)) b.setVisible(false);
		msg("create dialogue window");
		panel = cd.panelNamed("Dialogue");
		check(panel.members().size() == 9, "its parts, the Face among them: " + panel.members().size());
		msg("hide panel \"Dialogue\"");
		Reveals.instant = true; // (one ok a line)
		cancel();
		once();
		face();
		skip();
		log();
		Reveals.instant = false;
		auto();
		voice();
		atOnce();
		kept();
		System.out.println("DialogueNovelTest: OK");
		System.exit(0);
	}

	private static void reader() {
		DialogueScript d = DialogueScript.of(List.of("dialogue \"x\"", "  Guard: Halt! [once] [voice \"guard-\" & 1]", "  : [Enter] [if 1 is 1] [ONCE]", "  choose", "  - Go [once] [enabled if true] [cancel]", "  end choose", "  : Press [Cancel]", "end dialogue")).get(0);
		d.steps();
		check(d.problems.isEmpty(), "no problems: " + d.problems);
		DialogueScript.Row a = d.rows.get(0), b = d.rows.get(1), c = d.rows.get(3);
		check(a.once && a.voice.equals("\"guard-\" & 1") && a.text.key().equals("Halt!"), "[once] [voice …]: " + a.voice + ", " + a.text.key());
		check(b.once && b.condition.equals("1 is 1") && b.text.key().equals("[Enter]"), "with other words in brackets");
		check(c.once && c.cancel && c.enabled.equals("true") && c.text.key().equals("Go"), "a choice");
		check(d.rows.get(5).text.key().equals("Press [Cancel]"), "[cancel] is for choices: elsewhere it is text");
		check(DialogueScript.of(List.of("dialogue \"x\"", "choose", "- [Cancel]", "end choose", "end dialogue")).get(0).rows.get(1).text.key().equals("[Cancel]"), "and alone it is the choice's words");
		String[][] wrong = {{"a: x [voice]", "name of a sound"}, {"& x [once]", "first line of the talk"}, {"a: x [voice  ]", "name of a sound"}};
		for (String[] w : wrong) {
			DialogueScript x = DialogueScript.of(List.of("dialogue \"x\"", ": one", w[0], "end dialogue")).get(0);
			x.steps();
			check(!x.problems.isEmpty() && x.problems.get(0).error().getMessage().contains(w[1]), w[0] + ": " + x.problems);
		}
		DialogueScript x = DialogueScript.of(List.of("dialogue \"x\"", "choose", "- x [voice \"a\"]", "end choose", "end dialogue")).get(0);
		x.steps();
		check(!x.problems.isEmpty() && x.problems.get(0).error().getMessage().contains("for a line of talk"), "a choice has no voice");
		same(11, DialogueScript.print("今日は。").length(), "a mark's length");
		check(!DialogueScript.print("a").equals(DialogueScript.print("b")), "two marks");
	}

	/** [cancel]: the choice the cancel key takes; left and right go along the choices as up and down do */
	private static void cancel() throws Exception {
		script("on stepFrame", "  global gCancels", "  if actionPressed(\"cancel\") then add 1 to gCancels", "end stepFrame",
			"dialogue \"c\" may", "  Guard: Go in?", "  choose", "    - Yes", "      : in", "    - No [cancel] [enabled if may]", "      : out", "  end choose", "end dialogue");
		msg("set the stepRate of this card to 60");
		msg("global gCancels\nput 0 into gCancels");
		msg("start dialogue \"c\" with true");
		sim.turns(3);
		same(List.of("Yes", "No"), choices(), "a question");
		press(39, (char) 29);
		check(((OButton) part("Choice 2")).getHilite(), "right goes to the next");
		press(37, (char) 28);
		check(((OButton) part("Choice 1")).getHilite(), "left to the one before");
		press(27, (char) 27);
		same("out", text(), "Escape takes the one with [cancel]");
		ok();
		run(0.1);
		check(Dialogues.none(), "its end");
		same("0", CorePlayerTest.global("gCancels"), "the game saw no cancel");
		msg("start dialogue \"c\" with false");
		sim.turns(3);
		press(27, (char) 27);
		same(List.of("Yes", "No"), choices(), "not one that cannot be chosen");
		msg("stop dialogue");
		msg("set the stepRate of this card to 0");
	}

	private static void once() throws Exception {
		script("dialogue \"o\"", "  : first [once]", "  : always", "  & more", "  choose", "    - A [once]", "      : a", "    - B [once]", "      : b", "    - A [once]", "      : a again", "  end choose", "  : end", "end dialogue",
			"dialogue \"p\"", "  choose", "    - A [once]", "      : pa", "  end choose", "  : pend", "end dialogue");
		same("", fn("the savedValue of \"dialogueOnce\""), "nothing before");
		check(!new java.io.File(saves.toFile(), SaveData.idOf(HZ.stack())).exists(), "and no save file");
		same("first/always\nmore/[A, B, A]a/end/", through("o"), "the first time");
		same("always\nmore/[B, A]b/end/", through("o"), "the line and the choice were had");
		same(3, fn("the number of words in the savedValue of \"dialogueOnce\"").equals("3") ? 3 : 0, "three marks: " + fn("the savedValue of \"dialogueOnce\""));
		same("always\nmore/[A]a again/end/", through("o"), "the same words again are another choice");
		same("always\nmore/end/", through("o"), "no choice left: none are shown");
		same("/[A]pa/pend/", through("p"), "another dialogue has its own");
		same("pend/", through("p"), "had too");
		msg("set the saveSlot to \"2\"");
		same("first/always\nmore/[A, B, A]a/end/", through("o"), "another slot");
		msg("set the saveSlot to \"1\"");
		same("always\nmore/end/", through("o"), "back in the first");
		msg("copy save slot \"1\" to \"2\"\nset the saveSlot to \"2\"");
		same("always\nmore/end/", through("o"), "copied with the slot");
		msg("set the saveData to empty");
		same("first/always\nmore/[A, B, A]a/end/", through("o"), "emptied");
		check(SaveData.usedBy(HZ.stack()), "the stack uses save data");
		msg("set the saveSlot to \"1\"");
		// the same words on another object are another line's
		script("dialogue \"o\"", "  : gone [if false] [once]", "  : on the card [once]", "end dialogue");
		same("on the card/", through("o"), "one whose [if] is not true is not had");
		same("", through("o"), "nothing left to show: it ends");
	}

	private static void face() throws Exception {
		OButton b = (OButton) part("Face");
		for (int i = 0; i < 2; i++) {
			Files.write(new java.io.File(HZ.stack().file.getParentFile(), "ICON_" + (9101 + i) + ".data").toPath(), new byte[128]);
			HZ.stack().rsrc.addResource(9101 + i, "ICON", i == 0 ? "店主" : "店主 Smile", "ICON_" + (9101 + i) + ".data");
		}
		msg("set the icon of button \"Face\" of panel \"Dialogue\" to 1");
		int own = b.icon;
		script("dialogue \"f\"", "  店主: 今日は。", "  店主 (Smile): どうも。", "  店主 (Angry): む。", "  客: やあ。", "  : 風。", "end dialogue");
		start("f");
		check(b.isShown() && b.icon == 9101, "the speaker's icon: " + b.icon);
		ok();
		check(b.isShown() && b.icon == 9102, "with the face: " + b.icon);
		ok();
		check(b.isShown() && b.icon == 9101, "no icon for the face: the speaker's");
		sim.click(b.left + b.width / 2, b.top + b.height / 2);
		sim.turns(6);
		same("やあ。", text(), "a click on the face is the dialogue's");
		check(!b.isShown(), "no icon: hidden");
		ok();
		check(!b.isShown(), "narration");
		ok();
		check(Dialogues.none() && b.icon == own && b.getVisible(), "as the author left it: " + b.icon);
		HZ.setIntl(new International("en"));
		start("f");
		check(((OField) part("Name")).getText().equals("Keeper") && b.icon == 9101, "found by the name as it is written, translated or not");
		msg("stop dialogue");
		HZ.setIntl(new International("ja"));
	}

	private static void skip() throws Exception {
		String[] lines = {"on dialogueLine who, face, words", "  global gSaid", "  put words & the dialogueSkip & \"/\" after gSaid", "end dialogueLine",
			"dialogue \"s\"", "  : s1", "  ! wait 5 seconds", "  : s2 {the ticks}", "  ! global gGo", "  ! wait until gGo is 1", "  : s3", "  choose", "    - A", "    - B", "  end choose", "  : s4", "end dialogue",
			"dialogue \"n\"", "  : s1", "  : new", "  : s3", "end dialogue"};
		script(lines);
		msg("global gGo, gSaid\nput 1 into gGo\nput empty into gSaid");
		same("false", fn("the dialogueSkip"), "off at first");
		start("s");
		ok();
		run(5.2);
		check(text().startsWith("s2"), "played once: " + text());
		ok();
		ok();
		check(choices().isEmpty() && text().equals("s4"), "to the last line: " + text());
		msg("stop dialogue");
		msg("global gGo, gSaid\nput 0 into gGo\nput empty into gSaid");
		start("s");
		msg("set the dialogueSkip to true");
		run(0.3);
		check(!panel.getVisible() && !Dialogues.none(), "past s2, whose value is another, and the 5 seconds; what it waits for has to come");
		msg("global gGo\nput 1 into gGo");
		run(0.5);
		same(List.of("A", "B"), choices(), "it stops at the choices");
		same("false", fn("the dialogueSkip"), "which end it");
		check(CorePlayerTest.global("gSaid").matches("s1false/s2 \\d+true/s3true/"), "each line's message comes: " + CorePlayerTest.global("gSaid"));
		msg("stop dialogue\nset the dialogueSkip to true");
		// one that was not read
		msg("global gSaid\nput empty into gSaid");
		start("n");
		run(1);
		same("new", text(), "a line not read stops it");
		same("false", fn("the dialogueSkip"), "and it is off");
		same("s1true/newfalse/", CorePlayerTest.global("gSaid"), "off before its message");
		ok();
		same("s3", text(), "the player goes on");
		ok();
		check(Dialogues.none(), "to its end");
		// the player's ok stops it, then goes on
		msg("global gGo\nput 0 into gGo");
		script("dialogue \"l\"", "  ! repeat forever", "  : l1", "  ! end repeat", "end dialogue");
		start("l");
		msg("set the dialogueSkip to true");
		run(0.3);
		ok();
		same("false", fn("the dialogueSkip"), "ok stops it");
		msg("stop dialogue");
		check(error("set the dialogueSkip to 3").contains("true or false"), "not a yes or no");
	}

	private static void log() throws Exception {
		msg("set the dialogueLog to empty");
		script("dialogue \"g\"", "  店主: ｜山道《やまみち》を", "  & 行く。", "  Guard: one", "  & two", "  : 風。", "end dialogue",
			"dialogue \"many\"", "  ! repeat with i = 1 to 210", "  : line {i}", "  ! end repeat", "end dialogue");
		through("g");
		same("店主: ｜山道《やまみち》を行く。\nGuard: one two\n風。", fn("the dialogueLog"), "a line each, with its ruby");
		msg("doMenu \"New Field\"");
		msg("choose browse tool");
		OField f = HZ.stack().curCard.fldList.get(HZ.stack().curCard.fldList.size() - 1);
		msg("set the rubyText of card field id " + f.id + " to the dialogueLog");
		check(f.getText().startsWith("店主: 山道を行く。") && f.hasRubies(), "in a field: " + f.getText());
		f.setVisible(false);
		Dialogues.atOnce = true;
		script("on all", "  start dialogue \"many\"", "  repeat until the currentDialogue is empty", "    advance dialogue", "  end repeat", "end all",
			"dialogue \"many\"", "  ! repeat with i = 1 to 210", "  : line {i}", "  ! end repeat", "end dialogue");
		msg("all");
		Dialogues.atOnce = false;
		same("200,line 11,line 210", fn("the number of lines in the dialogueLog & \",\" & line 1 of the dialogueLog & \",\" & the last line of the dialogueLog"), "the last 200");
		msg("set the dialogueLog to \"kept\"");
		same("kept", fn("the dialogueLog"), "set by a script");
	}

	private static void auto() throws Exception {
		msg("set the revealSpeed of card field \"Text\" to 10");
		script("on dialogueDone", "  global gDone", "  put true into gDone", "end dialogueDone",
			"dialogue \"a\"", "  : 1234567890", "  : second", "  choose", "    - A", "    - B", "  end choose", "  : third", "end dialogue");
		same("", fn("the dialogueAuto"), "off at first");
		msg("set the dialogueAuto to 1.5");
		same("1.5", fn("the dialogueAuto"), "set");
		start("a");
		double at = sim.nanoTime() / 1e9;
		while (text().startsWith("12") && sim.nanoTime() / 1e9 - at < 10) sim.turns(1);
		double took = sim.nanoTime() / 1e9 - at;
		check(took > 2.2 && took < 2.8, "a second of letters, then 1.5 more: " + took);
		run(4);
		same(List.of("A", "B"), choices(), "it waits at the choices");
		msg("advance dialogue with choice 2");
		run(4);
		check(Dialogues.none(), "and goes to the end by itself");
		// at once, as the player's setting has it: the time the letters would take counts
		Reveals.instant = true;
		start("a");
		at = sim.nanoTime() / 1e9;
		while (text().startsWith("12") && sim.nanoTime() / 1e9 - at < 10) sim.turns(1);
		took = sim.nanoTime() / 1e9 - at;
		check(took > 2.2 && took < 2.8, "time to read it: " + took);
		Reveals.instant = false;
		msg("set the dialogueAuto to empty");
		run(6);
		same("second", text(), "off: it waits for the player");
		msg("stop dialogue");
		check(error("set the dialogueAuto to \"fast\"").contains("number of seconds"), "not a number");
		check(error("set the dialogueAuto to -1").contains("number of seconds"), "below 0");
	}

	private static void voice() throws Exception {
		SoundChannelTest.sound(9001, "guard-01", 3);
		SoundChannelTest.sound(9002, "Coin", 1);
		script("dialogue \"v\"", "  門番: 止まれ。 [voice \"guard-01\"]", "  門番: 次。", "  : none [voice \"no such\"]", "  門番: また。 [voice \"guard-\" & \"01\"]", "end dialogue");
		msg("set the revealSpeed of card field \"Text\" to 2"); // (the press comes while the letters do)
		start("v");
		same("guard-01", fn("the playingSounds of soundChannel \"Voice\""), "the voice");
		ok();
		same("guard-01", fn("the playingSounds of soundChannel \"Voice\""), "all the letters out: it goes on");
		ok();
		run(0.2);
		same("", fn("the playingSounds of soundChannel \"Voice\""), "the next line: it stops");
		msg("play \"Coin\" on soundChannel \"Voice\"");
		ok();
		ok();
		same("none", text(), "a line whose sound is not there shows all the same");
		same("Coin", fn("the playingSounds of soundChannel \"Voice\""), "a sound that is no line's is left alone");
		ok();
		ok();
		run(0.1);
		check(fn("the playingSounds of soundChannel \"Voice\"").contains("guard-01"), "its name worked out");
		msg("stop dialogue");
		run(0.2);
		same("", fn("the playingSounds of soundChannel \"Voice\""), "stopped with the dialogue");
		// the dialogueAuto waits for it
		msg("set the revealSpeed of card field \"Text\" to 30");
		msg("set the dialogueAuto to 0.5");
		start("v");
		double at = sim.nanoTime() / 1e9;
		while (text().startsWith("止") && sim.nanoTime() / 1e9 - at < 10) sim.turns(1);
		double took = sim.nanoTime() / 1e9 - at;
		check(took > 3.3 && took < 3.8, "3 seconds of voice, then 0.5 more: " + took);
		msg("stop dialogue\nset the dialogueAuto to empty");
		// skipping has no voices
		msg("set the dialogueSkip to true");
		int before = sim.voices.size();
		start("v");
		run(1);
		check(Dialogues.none() && sim.voices.size() == before, "none while skipping");
		msg("set the dialogueSkip to false");
	}

	/** hz run, hz test */
	private static void atOnce() throws Exception {
		script("on walk", "  global gSeen", "  put empty into gSeen", "  start dialogue \"q\"", "  repeat 9 times", "    advance dialogue",
			"    if the currentDialogue is empty then exit repeat", "    put card field \"Text\" & \"/\" after gSeen", "  end repeat", "end walk",
			"dialogue \"q\"", "  : q1", "  : q2", "  ! wait 1 second", "  : q3 [once]", "  choose", "    - A", "    - B", "  end choose", "  : q4", "end dialogue");
		Dialogues.atOnce = true;
		msg("walk");
		same("q1/q2/q3/q4/", CorePlayerTest.global("gSeen"), "line by line");
		msg("set the dialogueSkip to true\nwalk");
		same("q2/q4/", CorePlayerTest.global("gSeen"), "the lines read go by; the choices stop it");
		msg("set the dialogueSkip to false");
		Dialogues.atOnce = false;
	}

	/** The marks of what was read: beside the slots, kept for the next time the stack opens, in no list of slots */
	private static void kept() throws Exception {
		OStack st = HZ.stack();
		String id = SaveData.idOf(st);
		run(1.5);
		SaveData.flush();
		SaveData.closing(null);
		java.io.File f = new java.io.File(new java.io.File(saves.toFile(), id), "%002eread.json");
		check(f.isFile(), "its file: " + List.of(f.getParentFile().list()));
		String print = DialogueScript.print(":q2");
		check(Files.readString(f.toPath()).contains(print), "with the line");
		check(!fn("the saveSlots").contains("read") && SaveData.slotsOf(id).stream().noneMatch(r -> r[0].contains("read")), "no slot: " + fn("the saveSlots"));
		msg("set the saveData to empty\ndelete save slot \"1\"\ndelete save slot \"2\"");
		SaveData.reset();
		check(SaveData.wasRead(print) && !SaveData.wasRead(DialogueScript.print(":never")), "read again after the slots are gone");
		// the stack closes: the player's choices go with it
		msg("set the dialogueAuto to 3\nset the dialogueLog to \"x\"\nset the dialogueSkip to true");
		Dialogues.leave(null);
		same("/false/", fn("the dialogueAuto & \"/\" & the dialogueSkip & \"/\" & the dialogueLog"), "the next stack starts anew");
		// a stack that never says dialogueSkip keeps none
		SaveData.reset();
		Files.delete(f.toPath());
		new java.io.File(f.getPath() + ".bak").delete();
		script("dialogue \"z\"", "  : z1", "end dialogue");
		SaveData.read(DialogueScript.print(":z1"));
		SaveData.closing(null);
		check(!f.exists(), "no file nobody asks for");
	}
}
