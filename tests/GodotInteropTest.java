import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Stacks as Godot projects and back (GODOT-INTEROP-SPEC-ja.md, G1): every stack of samples/ and tests/data/formats/ (and
 * tests/data/stacktext/Sample.hzb) comes back from its project as the same stack (the same XML, the same files); two
 * exports give the same bytes; a project made from a stack, read back and exported again, is the same project; what was
 * changed in Godot (a part's rect, shown or hidden, name, a field's text, a button's highlight, a card's name) reaches the
 * stack; an export refuses to write over files changed in Godot unless forced; hz godot export / import / check / compile.
 * The script compiler: the spec's example, the forms of if and repeat, chunks, the unsupported marker. With a Godot
 * (HZ_GODOT or /Applications/Godot.app) the project is also opened headless and must give no script errors.
 */
public class GodotInteropTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String read(Path p) throws Exception { return Files.readString(p, StandardCharsets.UTF_8); }

	static Path root;

	interface Body { void run(Path work, Path sample, String exe) throws Exception; }
	/** One step of the test: its part (test.sh runs the parts side by side, a JVM each), whether it needs a Godot. The steps
	 *  of a part run in this order in one work folder; a step may use only what one of its own part left (plugin opens the
	 *  stack made makes). */
	record Step(int part, String name, boolean godot, Body body) {}
	/** Every step; a new one goes here, into the part that takes the least time (each prints its own; a part is to stay
	 *  under two minutes). 0: what needs no Godot, and the sample opened in one */
	static final List<Step> STEPS = List.of(
		new Step(0, "uids", false, (w, s, exe) -> uids()),
		new Step(0, "compiler", false, (w, s, exe) -> compiler()),
		new Step(0, "sampleProject", false, (w, s, exe) -> sampleProject(w, s)),
		new Step(0, "edits", false, (w, s, exe) -> edits(w, s)),
		new Step(0, "refusals", false, (w, s, exe) -> refusals(w, s)),
		new Step(0, "cli", false, (w, s, exe) -> cli(w, s)),
		new Step(0, "hcExport", false, (w, s, exe) -> hcResources(w, null)),
		new Step(1, "roundTrips", false, (w, s, exe) -> roundTrips(w)),
		new Step(0, "byScripts", false, (w, s, exe) -> byScripts(w)),
		new Step(0, "drawn", false, (w, s, exe) -> drawn(w)),
		new Step(0, "backdrop", false, (w, s, exe) -> backdrop(w)),
		new Step(0, "stage3", false, (w, s, exe) -> stage3(w)),
		new Step(0, "keyed", false, (w, s, exe) -> keyed(w)),
		new Step(0, "stage4", false, (w, s, exe) -> stage4(w)),
		new Step(0, "stage5", false, (w, s, exe) -> stage5(w)),
		new Step(0, "arm", false, (w, s, exe) -> arm(w)),
		new Step(0, "buses", false, (w, s, exe) -> buses(w)),
		new Step(0, "opened", true, (w, s, exe) -> opened(w, s, exe)),
		new Step(5, "hcResources", true, (w, s, exe) -> hcResources(w, exe)),
		new Step(5, "loops", true, (w, s, exe) -> loops(w, exe)),
		new Step(5, "emitters", true, (w, s, exe) -> emitters(w, exe)),
		new Step(3, "scene3d", true, (w, s, exe) -> scene3d(w, exe)),
		new Step(3, "windows", true, (w, s, exe) -> windows(w, exe)),
		new Step(3, "shapes", true, (w, s, exe) -> shapes(w, exe)),
		new Step(3, "presets", true, (w, s, exe) -> presets(w, exe)),
		new Step(4, "sculpted", true, (w, s, exe) -> sculpted(w, exe)),
		new Step(4, "held", true, (w, s, exe) -> held(w, exe)),
		new Step(4, "late", true, (w, s, exe) -> late(w, exe)),
		new Step(3, "merge", true, (w, s, exe) -> merge(w, exe)),
		new Step(3, "kept", true, (w, s, exe) -> kept(w, exe)),
		new Step(3, "made", true, (w, s, exe) -> made(w, exe)),
		new Step(3, "plugin", true, (w, s, exe) -> plugin(w, exe)),
		new Step(5, "languages", true, (w, s, exe) -> languages(w, exe)),
		new Step(5, "oxtStacks", true, (w, s, exe) -> oxtStacks(w, exe)),
		new Step(5, "compiledForms", true, (w, s, exe) -> compiledForms(w, exe)),
		new Step(5, "touch", true, (w, s, exe) -> touch(w, exe)),
		new Step(5, "replay", true, (w, s, exe) -> replay(w, exe)),
		new Step(6, "tweens", true, (w, s, exe) -> tweens(w, exe)),
		new Step(6, "dialogues", true, (w, s, exe) -> dialogues(w, exe)),
		new Step(6, "mixer", true, (w, s, exe) -> mixer(w, exe)),
		new Step(6, "walks", true, (w, s, exe) -> walks(w, exe)),
		new Step(6, "ways", true, (w, s, exe) -> ways(w, exe)),
		new Step(6, "follows", true, (w, s, exe) -> follows(w, exe)),
		new Step(6, "states", true, (w, s, exe) -> states(w, exe)),
		new Step(6, "creates", true, (w, s, exe) -> creates(w, exe)),
		new Step(2, "timelines", true, (w, s, exe) -> timelines(w, exe)));

	/** HZ_GODOT_ONLY=name: these steps alone (or name a step of STEPS) */
	static final Map<String, List<String>> ONLY = Map.ofEntries(
		Map.entry("rt", List.of("roundTrips")), // (every stack there and back, without Godot)
		Map.entry("scripts", List.of("byScripts", "drawn", "backdrop", "stage3", "keyed", "stage4", "stage5", "arm", "ways")), // (the game's scripts on the cards: no Godot)
		Map.entry("game", List.of("emitters", "scene3d", "windows", "shapes", "languages", "touch", "replay", "tweens")), // (the G3 and G4 parts)
		Map.entry("tween", List.of("tweens")), Map.entry("dialogue", List.of("dialogues")),
		Map.entry("walk", List.of("walks", "ways")), // (way finding)
		Map.entry("follow", List.of("follows")), // (the 3D cameras that follow)
		Map.entry("create", List.of("creates")), // (what scripts make)
		Map.entry("3d", List.of("scene3d", "windows", "shapes", "presets", "sculpted", "held", "late")), // (the G4 checks)
		Map.entry("presets", List.of("presets", "sculpted")), Map.entry("held", List.of("held", "late")), // (what figures hold, what scripts make as they run)
		Map.entry("g5", List.of("merge", "kept", "made", "plugin")), // (Godot to HyperZebra)
		Map.entry("timeline", List.of("timelines")), Map.entry("oxt", List.of("oxtStacks")), Map.entry("hc", List.of("hcResources")),
		Map.entry("sound", List.of("buses", "loops", "mixer")), Map.entry("fast", List.of("compiledForms")));

	/** The steps to run: HZ_GODOT_ONLY's; else -Dhz.godot.part's; else all of them */
	static List<Step> chosen() {
		String only = System.getenv("HZ_GODOT_ONLY"), part = System.getProperty("hz.godot.part");
		if (only != null) {
			List<String> names = ONLY.getOrDefault(only, List.of(only));
			List<Step> l = STEPS.stream().filter(s -> only.equals("base") ? s.part == 0 || s.name.equals("roundTrips") : names.contains(s.name)).toList();
			check(!l.isEmpty(), "HZ_GODOT_ONLY=" + only + ": no such step");
			return l;
		}
		return part == null ? STEPS : STEPS.stream().filter(s -> s.part == Integer.parseInt(part)).toList();
	}

	/** test.sh has a line for each part, and each step is in one of them: none is left out unnoticed */
	static void partsInTestSh() throws Exception {
		Set<Integer> lines = new java.util.TreeSet<>(), parts = new java.util.TreeSet<>();
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\"\\$java_command\".* -Dhz\\.godot\\.part=(\\d+) .*GodotInteropTest\\r?$").matcher(read(root.resolve("test.sh")));
		while (m.find()) check(lines.add(Integer.parseInt(m.group(1))), "test.sh runs part " + m.group(1) + " twice");
		for (Step s : STEPS) parts.add(s.part);
		check(lines.equals(parts), "test.sh runs the parts " + lines + " of " + parts);
	}

	public static void main(String[] args) throws Exception {
		root = Path.of(System.getProperty("user.dir"));
		if (!Files.isDirectory(root.resolve("samples"))) root = root.resolve("HyperZebra");
		Path work = Files.createTempDirectory("hz-godot-test");
		List<String> done = new ArrayList<>();
		try {
			Path sample = root.resolve("tests/data/stacktext/Sample.hzb");
			List<Step> steps = chosen();
			if (steps.stream().anyMatch(s -> s.part == 0)) partsInTestSh();
			String exe = null;
			if (steps.stream().anyMatch(s -> s.godot) && !"scripts".equals(System.getenv("HZ_GODOT_ONLY"))) {
				File g = GodotRuntime.godotProgram();
				if (g == null) TestSkip.part("no Godot (HZ_GODOT): the project is not opened in Godot");
				else {
					godotHome = work.resolve("godot-home");
					Files.createDirectories(godotHome);
					exe = g.getPath();
				}
			}
			for (Step s : steps) {
				if (s.godot && exe == null && !s.name.equals("ways")) continue; // (ways checks what it can without one)
				long t = System.nanoTime();
				s.body.run(work, sample, exe);
				done.add(s.name);
				System.out.printf("  %-14s %6.1f s%n", s.name, (System.nanoTime() - t) / 1e9);
			}
			if (exe != null && "1".equals(System.getenv("HZ_GODOT_ALL")) && steps.stream().anyMatch(s -> s.name.equals("opened"))) allStacks(work, exe);
		} finally {
			CliSession.deleteTree(work);
		}
		System.out.println("GodotInteropTest: OK (" + String.join(" ", done) + ")");
	}

	// ------------------------------------------------------------------------------------------------ uids

	static void uids() {
		// the stack's name (in the project and its uids) is the same from the file, its folder and HyperZebra's working copy
		check(GodotExport.nameOf(new File("a/My Stack.hzb")).equals("My Stack") && GodotExport.nameOf(new File("a/My Stack.hzb/_stack.xml")).equals("My Stack")
			&& GodotExport.nameOf(new File("a/My Stack/hzstack.txt")).equals("My Stack"), "the stack's name");
		check(GodotTextWriter.uidText(0).equals("a"), "uid 0 is a");
		check(GodotTextWriter.uidText(1).equals("b"), "uid 1 is b");
		check(GodotTextWriter.uidText(24).equals("y"), "uid 24 is y");
		check(GodotTextWriter.uidText(25).equals("0"), "uid 25 is 0");
		check(GodotTextWriter.uidText(34).equals("ba"), "uid 34 is ba");
		String u = GodotTextWriter.uid("x");
		check(u.equals(GodotTextWriter.uid("x")) && !u.equals(GodotTextWriter.uid("y")), "uids are stable and differ");
		check(u.matches("uid://[a-y0-8]+"), "a uid has Godot's letters: " + u);
		// a 3D JPEG whose colour profile's part is numbered 0 of 0 (Godot refuses the picture) is kept as a file; 1 of 1 is not
		for (int part = 0; part < 2; part++) {
			byte[] jpeg = ("\u00ff\u00d8\u00ff\u00e2\0\22ICC_PROFILE\0" + (char)part + (char)part + "ab\u00ff\u00da\0\2").getBytes(StandardCharsets.ISO_8859_1);
			check(GodotExport.badProfile("assets/3d/x.jpg", jpeg) == (part == 0) && !GodotExport.badProfile("pictures/x.jpg", jpeg), "a JPEG's colour profile " + part);
		}
		check(GodotTextWriter.real(36).equals("36.0") && GodotTextWriter.real(0.5).equals("0.5"), "floats as Godot writes them");
		check(GodotTextWriter.str("a\"b\\c\nd").equals("\"a\\\"b\\\\c\nd\""), "strings as Godot writes them");
	}

	// ------------------------------------------------------------------------------------------------ the script compiler

	static GodotScriptCompiler.Output gd(String script) {
		return GodotScriptCompiler.compile(script, "HZButton", "cards/1/button-1.hts");
	}

	static void has(GodotScriptCompiler.Output o, String... lines) {
		for (String l : lines) check(o.gdscript.contains(l), "the GDScript has " + l + ":\n" + o.gdscript);
	}

	static void compiler() {
		// the spec's example (§7.9)
		GodotScriptCompiler.Output o = gd("global gCount\n\non mouseUp\n  put field \"名前\" into tName\n  if tName is empty then\n"
			+ "    answer \"名前を入れてください。\"\n    exit mouseUp\n  end if\n  add 1 to gCount\n  go card \"結果\"\nend mouseUp\n");
		has(o, "@tool\nextends HZButton\n", "func on_mouseup(m: HZMessage) -> Variant:  # hts:3",
			"\tvar it: Variant = &\"it\"", "\tvar tName: Variant = &\"tName\"",
			"\ttName = HZ.value_of(m, HZ.part(m, &\"field\", &\"\", \"名前\", true))  # hts:4", "\tHZ.result = \"\"  # hts:4",
			"\tif HZ.is_empty(tName):  # hts:5", "\t\tit = await HZ.answer(m, \"名前を入れてください。\")  # hts:6",
			"\t\tif m.stopped: return HZ.STOP", "\t\treturn null  # hts:7",
			"\tHZ.set_global(&\"gcount\", HZ.add(m, HZ.global(&\"gcount\"), 1))  # hts:9",
			"\tawait HZ.go(m, (HZ.card(m, \"結果\", true)) if HZ.going(m) else null)  # hts:10");
		check(o.problems.isEmpty() && o.compiled == o.lines, "the example is all made: " + o.problems);
		// if: one line, else on the next line, else if, nested
		o = gd("on t x\n  if x > 1 then put 1 into y else put 2 into y\n  if x = 2 then beep\n  else beep 2\n"
			+ "  if x is 3 then\n    put 3 into y\n  else if x is 4 then\n    put 4 into y\n  else\n    put 5 into y\n  end if\nend t\n");
		has(o, "\tvar x: Variant = m.arg(0)", "\tif HZ.gt(x, 1):  # hts:2", "\telse:\n\t\ty = 2", "\tif HZ.eq(x, 2):  # hts:3",
			"\t\tHZ.beep(m, 1)", "\t\tHZ.beep(m, 2)", "\telif HZ.eq(x, 4):  # hts:7", "\t\ty = 5");
		has(gd("on t\n  put the name of the interpreter into y\n  put the version of the interpreter into y\nend t\n"),
			"\ty = HZ.fn(m, &\"xionname\", [])", "\ty = HZ.fn(m, &\"xionversion\", [])");
		check(o.problems.isEmpty(), "if forms: " + o.problems + "\n" + o.gdscript);
		// repeat: with, while, until, times, for each; chunks
		o = gd("on r\n  repeat with i = 1 to 3\n    put i after s\n  end repeat\n  repeat while the number of words of s < 4\n"
			+ "    put \" a\" after s\n  end repeat\n  repeat 2\n    next repeat\n  end repeat\n  repeat for each word w in s\n    put w into item 2 of z\n"
			+ "  end repeat\n  put char 2 to 3 of the last word of s into it\n  repeat until x is 5\n    exit repeat\n  end repeat\nend r\n");
		has(o, "\tvar _n1: float = 1 - (1)", "\t\ti = HZ.number(_n1)", "\t\tif await HZ.tick(m, true): return HZ.STOP",
			"\t\ts = HZ.place(s, &\"after\", i)", "\twhile HZ.lt(HZ.number_of_chunks(m, s, &\"word\"), 4):",
			"\tfor _i3 in range(HZ.integer(m, 2)):", "\t\tcontinue", "\tfor _e4 in HZ.chunks(m, s, &\"word\"):", "\t\tw = _e4",
			"\t\tz = HZ.put_chunk(m, z, &\"item\", 2, 2, &\"into\", w)",
			"\tit = HZ.chunk(m, HZ.chunk(m, s, &\"word\", &\"last\", &\"last\"), &\"char\", 2, 3)", "\twhile not (HZ.eq(\"x\", 5)):", "\t\tbreak");
		check(o.problems.isEmpty(), "repeat forms: " + o.problems + "\n" + o.gdscript);
		// pass, send, user commands and functions, set, visual effect, unsupported lines
		o = gd("on mouseUp\n  visual effect wipe left fast\n  go next card\n  send \"doIt 1\" to card button 2\n  doIt 3, \"a\"\n"
			+ "  put total(2) + 1 into n\n  set the hilite of me to true\n  hide bg field 1\n  play \"boing\" \"c d e\"\n  pass mouseUp\nend mouseUp\n"
			+ "function total a\n  return a * 2\nend total\non doIt\n  find \"x\"\n  do \"go first\"\nend doIt\n");
		has(o, "\tHZ.visual(m, \"wipe left\", \"fast\", \"\")", "\tawait HZ.go(m, (HZ.card_at(m, &\"next\")) if HZ.going(m) else null)",
			"\tawait HZ.send(m, HZ.part(m, &\"button\", &\"card\", 2), \"doIt 1\", null, _L)", "\tawait HZ.command(m, &\"doIt\", [3, \"a\"])",
			"\tn = HZ.add(m, (await HZ.call_function(m, &\"total\", [2])), 1)", "\tHZ.set_prop(m, m.me, &\"hilite\", true)",
			"\tHZ.set_prop(m, HZ.part(m, &\"field\", &\"background\", 1), &\"visible\", false)", "\tHZ.play(m, \"boing\", \"c d e\", 0)",
			"\treturn HZ.PASS", "func fn_total(m: HZMessage) -> Variant:", "\treturn HZ.mul(m, a, 2)",
			"\tawait HZ.run(m, \"find \\\"x\\\"\", _L)  # hts:16", "\tawait HZ.go(m, (HZ.card_at(m, &\"first\")) if HZ.going(m) else null)");
		check(o.problems.size() == 1 && o.problems.get(0).line == 16 && o.problems.get(0).kind.equals("interpreted") && o.compiled == o.lines,
			"one line for the interpreter (G2): " + o.problems);
		// play … looping, play stop looping (TTalk's play): "looping" the last word, never the notes; a variable by that name, a 3D
		// node's sound and notes before looping (an error in HyperZebra) are the interpreter's
		o = gd("on p s\n  play \"pad\" looping\n  play \"mus\" & s looping\n  play total(2) looping\n  play stop looping\n  play stop\n  play looping\n"
			+ "  play \"pad\" \"c d\"\n  set the playLoudness to 30\n  put the playLoudness into x\nend p\nfunction total a\n  return a\nend total\n");
		has(o, "\tHZ.play_looping(m, \"pad\")  # hts:2", "\tHZ.play_looping(m, HZ.cat(\"mus\", s))  # hts:3",
			"\tHZ.play_looping(m, (await HZ.call_function(m, &\"total\", [2])))  # hts:4", "\tHZ.play_stop_looping(m)  # hts:5", "\tHZ.play_stop(m)  # hts:6",
			"\tHZ.play(m, \"looping\", \"\", 0)  # hts:7", "\tHZ.play(m, \"pad\", \"c d\", 0)  # hts:8", "\tHZ.set_global_prop(m, &\"playloudness\", 30)  # hts:9",
			"\tx = HZ.get_global_prop(m, &\"playloudness\")  # hts:10");
		check(o.problems.isEmpty(), "play … looping and the playLoudness made: " + o.problems + "\n" + o.gdscript);
		o = gd("on p\n  play \"a\" at model3D \"B\" looping\n  play \"pad\" \"c d\" looping\n  put \"c4\" into looping\n  play \"pad\" looping\nend p\n");
		check(o.problems.size() == 3 && o.problems.stream().allMatch(x -> x.kind.equals("interpreted")) && !o.gdscript.contains("play_looping"),
			"play … looping left to the interpreter: " + o.problems);
		// what the runtime does not do yet is a line that does not run (§7.7), unless a handler of the stack takes the command
		o = gd("on mouseUp\n  picture \"Map\", resource\n  print card\n  close window \"Tools\"\n  open \"x\"\nend mouseUp\non open\nend open\n");
		check(o.problems.toString().equals("[unsupported 2: picture \"Map\" does not run in Godot yet, unsupported 3: print card does not run in Godot yet, "
			+ "interpreted 4: \"close\" is not made for Godot yet, interpreted 5: \"open\" is not made for Godot yet]")
			&& o.compiled == o.lines - 2, "lines the runtime refuses: " + o.problems);
		o = gd("on mouseUp\n  post \"a=1\" to URL \"https://example.com/\"\n  start task \"fetchURL\" with \"https://example.com/\" sending \"a\"\n  post 5\nend mouseUp\non post x\nend post\n");
		check(o.problems.toString().equals("[unsupported 2: post \"a=1\" does not run in Godot yet, unsupported 3: start task does not run in Godot yet, "
			+ "interpreted 4: \"post\" is not made for Godot yet]"), "web requests: " + o.problems);
		check(GodotScriptCompiler.compile("on mouseUp\n  print card\nend mouseUp\n", "HZButton", "b.hts", Set.of("print")).problems.get(0).kind.equals("interpreted"),
			"print taken by a handler elsewhere in the stack");
		// functions the runtime does not have (§7.7 未対応) do not run; value() of a text made while running is the interpreter's
		o = gd("on f x\n  put rtcName(x) into y\n  put value(x & 1) into z\nend f\n");
		check(o.problems.toString().equals("[unsupported 2: the function rtcName is not in Godot yet, interpreted 3: value of a text made while running (the small interpreter)]"),
			"functions not in Godot: " + o.problems);
		// the functions for data (HZData): binaryDecode puts into the variables it is given; the JSON of is ArrayToJSON;
		// a put into a chunk of a field, before or after it keeps the other characters' looks and readings (HZ.set_text's last)
		o = gd("on f x\n  put binaryEncode(\"C\", x) into y\n  put binaryDecode(\"C\", y, z) into n\n  put the prettified JSON of x into j\n"
			+ "  put \"a\" after field 1\n  put \"b\" into field 1\n  set the followTarget of camera3D 1 to 2\n  save game\nend f\n");
		has(o, "HZ.call_function(m, &\"binaryEncode\", [\"C\", x])", "await HZ.run(m, \"put binaryDecode(",
			"HZ.fn(m, &\"arraytojson\", [x, \"\", true])");
		check(o.problems.stream().noneMatch(p -> p.kind.equals("unsupported") || p.kind.equals("approximated")), "functions for data: " + o.problems);
		check(o.gdscript.lines().filter(l -> l.contains("HZ.set_text(")).map(l -> l.contains(", true)")).toList().equals(List.of(true, false)),
			"a put after keeps the looks: " + o.gdscript);
		// G3: 2D physics and part effects are told as not in Godot yet, once a word, with their feature (§17); the
		// timelines' lines run in the runtime's interpreter (§5.6, since 2026-12-08)
		o = gd("on f\n  set the rubyText of field 1 to \"|東京《とうきょう》\"\n  push2D button 1 by 3,0\n  put bodies2D() into b\n"
			+ "  animation play \"Intro\" of this stack\n  set the physics of me to \"dynamic\"\n  put the bounce into bounce\n  put bounce into x\n"
			+ "  if the grounded of me then beep\nend f\n");
		check(o.problems.toString().equals("[unsupported 3: push2D: the 2D physics is not in the Godot runtime yet, unsupported 4: bodies2D: the 2D physics is not in the Godot runtime yet, "
			+ "interpreted 5: the timelines' words are read by the interpreter, unsupported 6: physics: the 2D physics is not in the Godot runtime yet, "
			+ "unsupported 7: bounce: the 2D physics is not in the Godot runtime yet, unsupported 9: grounded: the 2D physics is not in the Godot runtime yet]")
			&& o.compiled == o.lines - 5,
			"G3 features not in Godot yet: " + o.problems);
		// G4: the physics of a 3D node is in Godot (not told as missing): of a model3D, and of "me" in a 3D node's own script
		o = gd("on f\n  set the physics of model3D \"Box\" to \"dynamic\"\n  put the grounded of model3D 1 into g\nend f\n");
		check(o.problems.stream().noneMatch(x -> x.kind.equals("unsupported")), "the 3D physics of a model3D runs: " + o.problems);
		o = GodotScriptCompiler.compile("on f\n  set the physics of me to \"dynamic\"\n  put the bounce into b\nend f\n", "HZNode3D", "cards/1/node3d-1.hts");
		check(o.problems.stream().noneMatch(x -> x.kind.equals("unsupported")), "the 3D physics of a node's own script runs: " + o.problems);
		// G2: regular expressions, JSON, arrays and dictionaries, files, URLs, save stack (§7.7)
		o = gd("on g x\n  put matchText(x, \"a(b)\") into y\n  put replaceText(x, \"a\", \"b\") into y\n  put JSONValue(x, \"a.1\") into y\nend g\n");
		has(o, "\ty = HZ.fn(m, &\"matchtext\", [x, \"a(b)\"])", "\ty = HZ.fn(m, &\"replacetext\", [x, \"a\", \"b\"])",
			"\ty = HZ.fn(m, &\"jsonvalue\", [x, \"a.1\"])");
		check(o.problems.isEmpty(), "regex and JSON functions made: " + o.problems + "\n" + o.gdscript);
		// (the groups go into the variables: the interpreter's, also in a condition, and the variables come back)
		o = gd("on g x\n  get matchText(x, \"(a)(b)\", p, q)\n  if matchText(x, \"(c)\", r) then beep\n  put p & q & r into s\nend g\n");
		check(o.problems.size() == 2 && o.problems.get(0).kind.equals("interpreted") && o.problems.get(1).kind.equals("interpreted")
			&& o.compiled == o.lines, "matchText with variables: " + o.problems);
		has(o, "\ts = HZ.cat(HZ.cat(p, q), r)");
		o = gd("on f n\n  open file n for write\n  write \"a\" to file n\n  read from file n until eof\n  close file n\n"
			+ "  put URL (\"file:\" & n) into t\n  put [1, 2] into a\n  put {k: 1} into d\n  save this stack\n  save stack as \"x\"\nend f\n");
		check(o.problems.stream().noneMatch(p -> p.kind.equals("unsupported") && p.line < 10)
			&& o.problems.stream().anyMatch(p -> p.kind.equals("unsupported") && p.line == 10), "files, URLs, collections, save stack: " + o.problems);
		// OpenXTalk's handler heads (TTalk.handlerKeywords)
		o = gd("private command tidy x\n  beep x\nend tidy\ncommand go2\n  beep\nend go2\n");
		has(o, "func on_tidy(m: HZMessage) -> Variant:  # hts:1", "func on_go2(m: HZMessage) -> Variant:  # hts:4");
		check(o.problems.isEmpty(), "command handlers: " + o.problems);
		check(GodotScriptCompiler.handlersOfBuiltins(List.of("private command answer x\nend answer\ncommand find\nend find")).equals(Set.of("answer", "find")),
			"command handlers of built-ins");
		// a word that is not a variable is itself; a variable is its name until put into
		o = gd("on w\n  put hello into x\n  put x & y into z\n  put 1 into y\nend w\n");
		has(o, "\tx = \"hello\"", "\tz = HZ.cat(x, \"y\")", "\tvar y: Variant = &\"y\"");
		// ¬ joins lines; numbers stay as they are written
		o = gd("on n\n  put 1.50 + ¬\n    2 into a\n  put 007 into b\nend n\n");
		has(o, "\ta = HZ.add(m, 1.50, 2)  # hts:2", "\tb = 7  # hts:4");
		// speed: the number functions straight, pi a number in arithmetic and its text elsewhere
		o = gd("on f x\n  put x * pi into a\n  put pi into b\n  put sin(x) + the sqrt of x + len(\"a (\") + atan2(1, x) into c\n"
			+ "  put round(x) + round(x, 2) + atan2(x) into d\nend f\n");
		has(o, "\ta = HZ.mul(m, x, 3.14159265358979323846)", "\tb = \"3.14159265358979323846\"", "HZ.f_sin(m, x)", "HZ.f_sqrt(m, x)",
			"HZ.f_length(m, \"a (\")", "HZ.f_atan2(m, 1, x)", "HZ.f_round(m, x)", "HZ.fn(m, &\"round\", [x, 2])", "HZ.fn(m, &\"atan2\", [x])");
		// speed: elements of arrays, 3D nodes named in a line and chunks with a number in parentheses are GDScript, not lines
		// for the interpreter (an element put into a variable changes it only when put_element made the array)
		o = gd("on f x\n  put \"a\" into t[1]\n  put x after t[\"k\"][x]\n  add 2 to t[3]\n  put item 2 of t[1] into y\n  global gA\n"
			+ "  put 5 into gA[x]\n  put gA[x] + 1 into it\n  set the visible of model3D \"Box\" to false\n  put the position of light3D id 3 into p\n"
			+ "  if there is a model3D \"G\" then beep\n  if there is not a camera3D 1 then beep\n  put char (x) of \"abc\" & (char 2 of \"xy\") into c\nend f\n");
		check(o.problems.isEmpty() && o.compiled == o.lines, "elements, 3D nodes and chunks in parentheses made: " + o.problems + "\n" + o.gdscript);
		has(o, "\tvar _el1: Variant = HZ.put_element(m, t, [1], \"a\", \"into\")  # hts:2", "\tif _el1 != null: t = _el1  # hts:2",
			"HZ.put_element(m, t, [\"k\", x], x, \"after\")", "HZ.put_element(m, t, [3], HZ.add(m, HZ.element(m, t, 3), 2), \"into\")",
			"\ty = HZ.chunk(m, HZ.element(m, t, 1), &\"item\", 2, 2)", "HZ.put_element(m, HZ.global(&\"ga\"), [x], 5, \"into\")",
			"if _el4 != null: HZ.set_global(&\"ga\", _el4)", "\tit = HZ.add(m, HZ.element(m, HZ.global(&\"ga\"), x), 1)",
			"HZ.set_prop(m, HZ.find_object(m, \"model3d\", \"\", \"key\", \"Box\", null, false), &\"visible\", false)",
			"HZ.get_prop(m, HZ.find_object(m, \"light3d\", \"\", \"id\", 3, null, false), &\"position\")",
			"if (HZ.find_object(m, \"model3d\", \"\", \"key\", \"G\", null, true) != null):",
			"if (HZ.find_object(m, \"camera3d\", \"\", \"key\", 1, null, true) == null):",
			"\tc = HZ.cat(HZ.chunk(m, \"abc\", &\"char\", x, x), HZ.chunk(m, \"xy\", &\"char\", 2, 2))");
		// (a 3D node of a part or a card, and an element whose key waits for a function of the stack, stay the interpreter's)
		o = gd("on f\n  put the position of model3D \"Arm\" of model3D \"Body\" into p\n  put 1 into t[total(2)]\nend f\n");
		check(o.problems.size() == 2 && o.problems.stream().allMatch(x -> x.kind.equals("interpreted")), "lines left to the interpreter: " + o.problems);
		// a repeat that only computes says so to HZ.tick (it then draws less often); the screen, input, the clock, a handler or
		// a function of the stack, or a line for the interpreter does not
		o = gd("on f\n  repeat with i = 1 to 9\n    put \"set ( # await\" & sin(i) & line i of field 1 into y\n  end repeat\n"
			+ "  repeat 2\n    set the hilite of me to true\n  end repeat\n  repeat 2\n    put 1 into field 1\n  end repeat\n"
			+ "  repeat until the mouseClick\n  end repeat\n  repeat until the ticks > 9\n  end repeat\n  repeat 2\n    put total(1) into y\n  end repeat\n"
			+ "  repeat 2\n    find \"x\"\n  end repeat\n  repeat 2\n    repeat 3\n      add 1 to x\n    end repeat\n    doIt\n  end repeat\nend f\n");
		String quiet = "if await HZ.tick(m, true): return HZ.STOP", drawn = "if await HZ.tick(m): return HZ.STOP";
		check(o.gdscript.lines().filter(l -> l.contains("HZ.tick(")).map(String::strip).toList()
			.equals(List.of(quiet, drawn, drawn, drawn, drawn, drawn, drawn, drawn, quiet)), "which repeats only compute:\n" + o.gdscript);
		lint();
	}

	/** The Script Editor's marks for the lines that do not run in Godot (only for a stack exported for Godot), and where it
	 *  keeps that the stack was (LauncherStore's godotFolder) */
	static void lint() {
		String src = "on mouseUp\n  put 1 into x\n  picture \"Nav\", resource\n  open \"a.txt\"\n  close window \"Tools\"\n  set the userLevel to 5\n"
			+ "  print card\nend mouseUp\nput 3 into y\non print\n  pass print\nend print\n";
		ScriptLint.Names names = new ScriptLint.Names();
		StringBuilder plain = new StringBuilder(), godot = new StringBuilder();
		for (ScriptArea.ScriptDiagnostic d : ScriptArea.analyzeScript(src, names)) plain.append(d.line + 1).append(' ').append(d.english).append('\n');
		names.godot = true;
		for (ScriptArea.ScriptDiagnostic d : ScriptArea.analyzeScript(src, names)) godot.append(d.line + 1).append(' ').append(d.english).append('\n');
		check(!plain.toString().contains("Godot"), "no Godot marks unless asked: " + plain);
		check(godot.toString().equals(plain + "3 Does not run in Godot.\n4 Does not run in Godot.\n")
			|| sortedLines(godot.toString()).equals(sortedLines(plain + "3 Does not run in Godot.\n4 Does not run in Godot.\n")),
			"Godot marks: picture and open (a program, not a file: G2), not print (the script's own handler takes it) nor the line outside handlers:\n" + godot);
		java.util.Properties p = new java.util.Properties();
		AppSettings s = new AppSettings();
		check(s.isEmpty(), "new settings are empty");
		s.godotFolder = "/tmp/Game Godot";
		check(!s.isEmpty() && s.copy().godotFolder.equals(s.godotFolder), "the Godot folder is a setting");
		LauncherStore.writeSettings(p, "app.1", s);
		check("/tmp/Game Godot".equals(LauncherStore.readSettings(p, "app.1").godotFolder), "the Godot folder is stored: " + p);
	}

	static List<String> sortedLines(String s) {
		List<String> l = new java.util.ArrayList<>(List.of(s.split("\n")));
		java.util.Collections.sort(l);
		return l;
	}

	// ------------------------------------------------------------------------------------------------ a project

	static TreeMap<String, byte[]> files(Path dir) throws Exception {
		TreeMap<String, byte[]> out = new TreeMap<>();
		try (java.util.stream.Stream<Path> w = Files.walk(dir)) {
			for (Path p : (Iterable<Path>) w::iterator)
				if (Files.isRegularFile(p)) out.put(dir.relativize(p).toString().replace(File.separatorChar, '/'), Files.readAllBytes(p));
		}
		return out;
	}

	static void sampleProject(Path work, Path sample) throws Exception {
		Path a = work.resolve("a"), b = work.resolve("b");
		GodotExport.Written w = GodotExport.export(sample.toFile(), a.toFile(), false);
		GodotExport.export(sample.toFile(), b.toFile(), false);
		check(w.changedInGodot.isEmpty() && w.written > 10, "written: " + w.written);
		TreeMap<String, byte[]> fa = files(a), fb = files(b);
		check(fa.keySet().equals(fb.keySet()), "two exports, the same files");
		for (String k : fa.keySet()) check(java.util.Arrays.equals(fa.get(k), fb.get(k)), "two exports, the same bytes: " + k);
		for (String need : new String[] {"project.godot", "stack/stack.tscn", "stack/stack.tres", "stack/cards/1447/card.tscn",
			"stack/backgrounds/1690/background.tscn", "stack/backgrounds/1690/background.hts", "stack/backgrounds/1690/background.hz.gd",
			"stack/cards/1447/button-1.hts", "stack/cards/1447/button-1.hz.gd", "stack/cards/1447/button-1.hz.gd.uid", "hz/hzgodot.json",
			"hz/.gdignore", "hz/text/stack.xml", "hz/text/fonts.xml", "addons/hyperzebra/runtime/hz.gd", "addons/hyperzebra/runtime/hz.gd.uid",
			"addons/hyperzebra/plugin.cfg", "CREDITS.txt", ".gitignore"})
			check(fa.containsKey(need), "the project has " + need + ": " + fa.keySet());
		String card = new String(fa.get("stack/cards/1447/card.tscn"), StandardCharsets.UTF_8);
		check(card.startsWith("[gd_scene load_steps="), "a scene: " + card);
		// (the export's fingerprint: the player's changes the runtime keeps are for it; the stack is not locked)
		String data = new String(fa.get("stack/stack.tres"), StandardCharsets.UTF_8);
		check(data.matches("(?s).*\nfingerprint = \"[0-9a-f]{24}\"\n.*") && !data.contains("cant_modify"), "stack.tres: " + data);
		check(card.contains("[node name=\"Background\" parent=\".\" instance=ExtResource("), "the card has its background: " + card);
		check(card.contains("[node name=\"実行テスト\" type=\"Control\" parent=\".\"]") && card.contains("offset_left = 36.0")
			&& card.contains("hz_style = \"checkbox\"") && card.contains("auto_hilite = true"), "the button: " + card);
		check(card.contains("text = \"日本語の入力テスト\n2行目：123 ABC\n3行目：保存確認\""), "the field's text: " + card);
		check(card.contains("[node name=\"楕円テスト\" type=\"Control\" parent=\".\"]") && card.contains("kind = \"ellipse\""), "the shape: " + card);
		// the shape is above the two parts (its layer is 2)
		check(card.indexOf("楕円テスト\" type") > card.indexOf("入力欄\" type"), "the drawing order");
		String project = new String(fa.get("project.godot"), StandardCharsets.UTF_8);
		check(project.contains("run/main_scene=\"res://stack/stack.tscn\"") && project.contains("HZ=\"*res://addons/hyperzebra/runtime/hz.gd\"")
			&& project.contains("window/size/viewport_width=512"), "project.godot: " + project);
		// every file Godot reads parses
		for (String k : fa.keySet()) if (k.endsWith(".tscn") || k.endsWith(".tres") || k.equals("project.godot")) GodotText.parse(new String(fa.get(k), StandardCharsets.UTF_8));
		// back: the same stack; exported again: the same project
		GodotReturn.Result r = GodotReturn.read(a.toFile());
		sameStack(sample.toFile(), r, "Sample");
		// (a stack of the same name in another folder: the name is in the project, and in its uids when the stack has no saveId)
		Path back = work.resolve("back/Sample.hzb");
		GodotReturn.write(r, back.toFile(), false);
		Path c = work.resolve("c");
		GodotExport.export(back.toFile(), c.toFile(), false);
		TreeMap<String, byte[]> fc = files(c);
		check(fa.keySet().equals(fc.keySet()), "exported again: the same files " + diffKeys(fa, fc));
		for (String k : fa.keySet()) check(java.util.Arrays.equals(fa.get(k), fc.get(k)), "exported again, the same bytes: " + k);
	}

	static String diffKeys(Map<String, byte[]> a, Map<String, byte[]> b) {
		List<String> d = new ArrayList<>();
		for (String k : a.keySet()) if (!b.containsKey(k)) d.add("-" + k);
		for (String k : b.keySet()) if (!a.containsKey(k)) d.add("+" + k);
		return d.toString();
	}

	/** The stack a project came back as is the stack it was made from */
	static void sameStack(File stack, GodotReturn.Result r, String what) throws Exception {
		StackFiles.Source src = new StackFiles.Source(stack);
		String want = StackText.canonical(GodotExport.current(StackFiles.openable(src.xml())));
		String got = StackText.canonical(r.xml);
		check(want.equals(got), what + ": the same XML back; first difference: " + StackText.firstDifference(want, got));
		Map<String, byte[]> others = src.otherFiles();
		check(others.keySet().equals(r.others.keySet()), what + ": the same files back " + diffKeys(others, r.others));
		for (String k : others.keySet()) check(java.util.Arrays.equals(others.get(k), r.others.get(k)), what + ": the same bytes of " + k);
	}

	// ------------------------------------------------------------------------------------------------ changes made in Godot

	static void edits(Path work, Path sample) throws Exception {
		Path p = work.resolve("e");
		GodotExport.export(sample.toFile(), p.toFile(), false);
		Path cardFile = p.resolve("stack/cards/1447/card.tscn");
		String card = read(cardFile);
		card = card.replace("offset_left = 36.0\n", "offset_left = 40.0\n")
			.replace("hz_name = \"実行テスト\"\n", "hz_name = \"押す\"\nvisible = false\nhilite = true\n")
			.replace("text = \"日本語の入力テスト\n", "text = \"直した\n")
			.replace("hz_name = \"楕円テスト\"\n", "hz_name = \"丸\"\n");
		// the card's name (it has none)
		card = card.replaceFirst("(?s)(\\[node name=\"Card 1447\" type=\"Control\"\\]\n)", "$1hz_name = \"表紙\"\n");
		Files.writeString(cardFile, card);
		GodotReturn.Result r = GodotReturn.read(p.toFile());
		String xml = new String(r.xml, StandardCharsets.UTF_8);
		check(xml.contains("<left>40</left>"), "the rect came back: " + xml);
		check(xml.contains("<name>押す</name>") && !xml.contains("実行テスト"), "the name came back");
		check(xml.matches("(?s).*<visible> <false /> </visible>.*<name>押す</name>.*"), "hidden came back");
		check(xml.matches("(?s).*<highlight> <true /> </highlight>.*<name>押す</name>.*"), "the highlight came back");
		check(xml.contains("<text>直した\n2行目：123 ABC\n3行目：保存確認</text>"), "the text came back");
		check(xml.contains("name=\"丸\""), "the shape's name came back");
		check(xml.contains("<name>表紙</name>"), "the card's name came back: " + r.edits);
		check(r.edits.size() >= 6, "the edits: " + r.edits);
	}

	// ------------------------------------------------------------------------------------------------ what export refuses

	static void refusals(Path work, Path sample) throws Exception {
		Path p = work.resolve("f");
		GodotExport.export(sample.toFile(), p.toFile(), false);
		Path card = p.resolve("stack/cards/1447/card.tscn");
		Files.writeString(card, read(card) + "\n");
		GodotExport.Written w = GodotExport.export(sample.toFile(), p.toFile(), false);
		check(w.changedInGodot.equals(List.of("stack/cards/1447/card.tscn")) && w.written == 0, "a changed file is not written over: " + w.changedInGodot);
		w = GodotExport.export(sample.toFile(), p.toFile(), true);
		check(w.written == 1 && read(card).equals(read(work.resolve("a/stack/cards/1447/card.tscn"))), "forced: written over");
		w = GodotExport.export(sample.toFile(), p.toFile(), false);
		check(w.written == 0 && w.unchanged > 10, "nothing changed: nothing written");
		// a folder that is not empty and not a project of ours
		Path other = work.resolve("other");
		Files.createDirectories(other);
		Files.writeString(other.resolve("notes.txt"), "x");
		try { GodotExport.export(sample.toFile(), other.toFile(), false); check(false, "refused: a folder of other things"); }
		catch (java.io.IOException e) { check(e.getMessage().contains("not empty"), e.getMessage()); }
		try { GodotReturn.read(other.toFile()); check(false, "refused: not a project HyperZebra wrote"); }
		catch (java.io.IOException e) { check(e.getMessage().contains("hzgodot.json"), e.getMessage()); }
	}

	// ------------------------------------------------------------------------------------------------ hz godot

	static void cli(Path work, Path sample) throws Exception {
		Path p = work.resolve("cli-project");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "export", sample.toString(), p.toString());
		check(r.code == HzCli.OK && Files.isRegularFile(p.resolve("project.godot")), "hz godot export: " + r.out + r.err);
		r = HzCliTest.hz(work, "godot", "check", sample.toString());
		check(r.code == HzCli.OK && r.out.contains("2 script(s)"), "hz godot check: " + r.out + r.err);
		r = HzCliTest.hz(work, "godot", "check", "--json", sample.toString());
		check(r.code == HzCli.OK && r.out.trim().startsWith("{") && r.out.contains("\"warnings\""), "hz godot check --json: " + r.out);
		r = HzCliTest.hz(work, "godot", "compile", p.resolve("stack/cards/1447/button-1.hts").toString());
		check(r.code == HzCli.OK && r.out.contains("func on_mouseup(m: HZMessage)"), "hz godot compile: " + r.out + r.err);
		Path back = work.resolve("cli back.hzb");
		r = HzCliTest.hz(work, "godot", "import", p.toString(), back.toString());
		check(r.code == HzCli.OK && Files.isRegularFile(back), "hz godot import: " + r.out + r.err);
		sameStack(sample.toFile(), GodotReturn.read(p.toFile()), "hz godot import");
		r = HzCliTest.hz(work, "godot", "import", p.toString(), back.toString());
		check(r.code != HzCli.OK, "hz godot import does not write over a stack");
		r = HzCliTest.hz(work, "godot", "export", sample.toString(), work.resolve("other").toString());
		check(r.code == HzCli.FAILED, "hz godot export refuses a folder of other things: " + r.err);
	}

	// ------------------------------------------------------------------------------------------------ every stack

	static void roundTrips(Path work) throws Exception {
		List<File> stacks = new ArrayList<>();
		for (String dir : new String[] {"samples", "tests/data/formats"}) {
			File[] l = root.resolve(dir).toFile().listFiles((d, n) -> n.endsWith(".hzb"));
			if (l != null) { java.util.Arrays.sort(l); stacks.addAll(List.of(l)); }
		}
		check(stacks.size() > 20, "the stacks: " + stacks.size());
		int n = 0, lines = 0, made = 0;
		for (File f : stacks) {
			GodotExport.Result a = GodotExport.build(f), b = GodotExport.build(f);
			check(a.files.keySet().equals(b.files.keySet()), f.getName() + ": the same files twice");
			for (String k : a.files.keySet()) check(java.util.Arrays.equals(a.files.get(k), b.files.get(k)), f.getName() + ": the same bytes twice: " + k);
			Path p = work.resolve("rt-" + n);
			GodotExport.export(f, p.toFile(), false);
			GodotReturn.Result r = GodotReturn.read(p.toFile());
			sameStack(f, r, f.getName());
			// the stack that came back gives the same project again
			Path back = work.resolve("rt-back-" + n + "/" + f.getName());
			GodotReturn.write(r, back.toFile(), false);
			GodotExport.Result again = GodotExport.build(back.toFile());
			check(a.files.keySet().equals(again.files.keySet()), f.getName() + ": back and exported again, the same files " + diffKeys(a.files, again.files));
			for (String k : a.files.keySet()) check(java.util.Arrays.equals(a.files.get(k), again.files.get(k)), f.getName() + ": back and exported again, the same bytes: " + k);
			CliSession.deleteTree(back.getParent());
			n++;
			lines += a.lines;
			made += a.compiled;
			CliSession.deleteTree(p);
		}
		System.out.println("GodotInteropTest: " + stacks.size() + " stacks round trip; " + made + " of " + lines + " script lines made into GDScript");
	}

	// ------------------------------------------------------------------------------------------------ Godot itself

	/** HyperZebraTalk's messages of the navigation stack, in HyperCard's order (HyperZebra gives them; Godot must too) */
	static final List<String> NAV_MESSAGES = List.of("openStack", "openBackground Pages", "openCard One", "note first",
		"mouseUp Next", "closeCard One", "openCard Two", "note second",
		"arrowKey right", "closeCard Two", "closeBackground Pages", "openBackground End", "openCard Three",
		"mouseUp Home", "closeCard Three", "closeBackground End", "openBackground Pages", "openCard One", "note first");

	/**
	 * In Godot (GodotRuntime.godotProgram: HZ_GODOT, the usual places; skipped without one): the sample project imports, every
	 * script and scene of it loads, it runs, and Godot changes none of our files; a HyperCard-style stack (two backgrounds,
	 * three cards, a background button, an arrow key, a card button) gets the same messages in the same order as in
	 * HyperZebra, clicked and keyed through Godot's input.
	 */
	static void opened(Path work, Path sample, String exe) throws Exception {
		Path p = work.resolve("godot-run");
		GodotExport.export(sample.toFile(), p.toFile(), false);
		String out = run(work, exe, "--headless", "--path", p.toString(), "--import");
		check(clean(out), "Godot imports the project:\n" + out);
		out = run(work, exe, "--headless", "--path", p.toString(), "--script", tool("loadall.gd"));
		check(clean(out) && out.contains("LOADALL") && !out.contains("NOT "), "every script and scene loads in Godot:\n" + out);
		out = run(work, exe, "--headless", "--path", p.toString(), "--quit-after", "30");
		check(clean(out), "Godot runs the project:\n" + out);
		// changed nothing a second export would refuse (Godot's own files: .godot/, .import)
		GodotExport.Written w = GodotExport.export(sample.toFile(), p.toFile(), false);
		check(w.changedInGodot.isEmpty(), "Godot changed files of ours: " + w.changedInGodot);
		sameStack(sample.toFile(), GodotReturn.read(p.toFile()), "after Godot opened it");

		// the messages of a HyperCard-style stack, in HyperZebra and in Godot
		Path nav = work.resolve("Nav.hzb");
		Files.createDirectories(nav);
		Files.writeString(nav.resolve("_stack.xml"), navStackXml(), StandardCharsets.UTF_8);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", nav.toString(), "--script", "click at the loc of bg button \"Next\"",
			"--script", "send \"arrowKey right\" to this card", "--script", "click at the loc of card button \"Home\"");
		check(hz.code == 0 && lines(hz.out).equals(NAV_MESSAGES), "the navigation stack in HyperZebra: " + hz.out + hz.err);
		Path np = work.resolve("nav-godot");
		GodotExport.Written nw = GodotExport.export(nav.toFile(), np.toFile(), false);
		check(nw.result.compiled == nw.result.lines, "the navigation stack's scripts are all GDScript: " + nw.result.issues);
		run(work, exe, "--headless", "--path", np.toString(), "--import");
		out = run(work, exe, "--headless", "--path", np.toString(), "--script", tool("drive.gd"), "--", "click:Next", "key:right", "click:Home");
		check(clean(out) && out.contains("DRIVE done"), "Godot plays the navigation stack:\n" + out);
		List<String> got = new ArrayList<>();
		boolean in = false;
		for (String l : lines(out)) {
			if (l.equals("openStack")) in = true;
			if (l.equals("DRIVE done")) break;
			if (in) got.add(l);
		}
		check(got.equals(NAV_MESSAGES), "the same messages in the same order in Godot:\n" + got + "\nHyperZebra:\n" + NAV_MESSAGES);
		System.out.println("GodotInteropTest: Godot " + run(work, exe, "--version").trim() + ": the sample loads and runs, the navigation stack's messages match");
	}

	/** HZ_GODOT_ALL=1: every stack of roundTrips is loaded in Godot too */
	static void allStacks(Path work, String exe) throws Exception {
		int n = 0;
		for (String dir : new String[] {"samples", "tests/data/formats"}) {
			File[] l = root.resolve(dir).toFile().listFiles((d, name) -> name.endsWith(".hzb"));
			if (l == null) continue;
			java.util.Arrays.sort(l);
			for (File f : l) {
				Path ap = work.resolve("godot-all-" + (n++));
				GodotExport.export(f, ap.toFile(), false);
				String out = run(work, exe, "--headless", "--path", ap.toString(), "--import");
				check(clean(out), f.getName() + ": Godot imports it:\n" + out);
				out = run(work, exe, "--headless", "--path", ap.toString(), "--script", tool("loadall.gd"));
				check(clean(out) && out.contains("LOADALL") && !out.contains("NOT "), f.getName() + ": every script and scene loads:\n" + out);
				CliSession.deleteTree(ap);
			}
		}
		System.out.println("GodotInteropTest: " + n + " stacks load in Godot");
	}

	/** The sample stacks whose timelines and card animations Godot plays as HyperZebra does (HZ_GODOT_TIMELINES: others,
	 *  their names joined with commas) */
	static final List<String> TIMELINE_STACKS = List.of("Tidewatch", "Timeline Showcase", "Animation Stress Lab", "Neon Stack");

	/**
	 * Timelines and card animations (GODOT-INTEROP-SPEC-ja.md §5.6) in Godot as in HyperZebra: each sample stack's, with its
	 * scripts taken out (so only the timelines move things; a stack handler no one calls asks for the sound's analysis), each
	 * card animation and timeline sought to times through it (TimelineDump's plan): every part's corners as drawn, its
	 * opacity, whether it shows, the colours and icon a timeline gives it, what the timelines give 3D nodes and the card's
	 * look, the beat, the time, the status, the sound's level, onset and bands, a track's volume and pan. Then a stack made
	 * for what the samples do not have (TimelineDump.checksStack): every curve, text colours and icon frames, a guide turned
	 * along at changing speed, a background button, the starts on opening, idle, a click and the stack opening, the markers,
	 * beats and card switches in order, a script's change, the animation properties, pause and seek, on a clock both move
	 * the same. HyperZebra's player (TimelineDump) and Godot (timeline.gd) give the same, the corners within a hundredth of
	 * a pixel.
	 */
	static void timelines(Path work, String exe) throws Exception {
		List<String> names = System.getenv("HZ_GODOT_TIMELINES") == null ? TIMELINE_STACKS
			: List.of(System.getenv("HZ_GODOT_TIMELINES").split(","));
		int[] n = new int[2];
		for (String name : names) {
			String slug = name.replaceAll("[^A-Za-z0-9]+", "-");
			Path text = work.resolve("tl-" + slug), stack = work.resolve("tl-" + slug + ".hzb");
			HzCliTest.Run u = HzCliTest.hz(work, "unpack", root.resolve("samples/" + name + ".hzb").toString(), text.toString());
			check(u.code == 0, name + ": unpacked: " + u.out + u.err);
			try (var files = Files.walk(text)) {
				for (Path f : files.filter(f -> f.toString().endsWith(".hts")).toList()) Files.writeString(f, "", StandardCharsets.UTF_8);
			}
			String sx = read(text.resolve("stack.xml"));
			if (!sx.contains("hz-file=\"stack.hts\"")) {
				// (the stack's script, empty: from its file now)
				int at = sx.lastIndexOf("<script></script>", sx.indexOf("</stack>"));
				check(at > 0, name + ": the stack's script element");
				Files.writeString(text.resolve("stack.xml"), sx.substring(0, at) + "<script hz-file=\"stack.hts\"/>"
					+ sx.substring(at + "<script></script>".length()), StandardCharsets.UTF_8);
			}
			Files.writeString(text.resolve("stack.hts"), TimelineDump.SCRIPT, StandardCharsets.UTF_8);
			HzCliTest.Run pk = HzCliTest.hz(work, "pack", text.toString(), stack.toString());
			check(pk.code == 0, name + ": packed: " + pk.out + pk.err);
			timelineRun(work, exe, name, stack, List.of(), List.of(), n);
		}
		if (System.getenv("HZ_GODOT_TIMELINES") == null) {
			Path checks = TimelineDump.checksStack(work);
			timelineRun(work, exe, "Timeline Checks", checks, List.of(TimelineDump.CHECK_FIRST), TimelineDump.checkSteps(), n);
		}
		System.out.println("GodotInteropTest: timelines: " + n[0] + " times, " + n[1] + " values the same in Godot");
	}

	/** One stack's plan (with steps before and after it) run by HyperZebra's player and by Godot: the same dumps */
	static void timelineRun(Path work, String exe, String name, Path stack, List<String> before, List<String> after, int[] n) throws Exception {
		String slug = name.replaceAll("[^A-Za-z0-9]+", "-");
		Path steps = work.resolve("tl-" + slug + ".steps");
		HzCliTest.Run plan = java(work, "TimelineDump", "plan", stack.toString());
		check(plan.code == 0 && plan.out.contains("dump:"), name + ": the plan: " + plan.out + plan.err);
		List<String> all = new ArrayList<>(before);
		all.addAll(lines(plan.out));
		all.addAll(after);
		Files.write(steps, all, StandardCharsets.UTF_8);
		HzCliTest.Run hz = java(work, "TimelineDump", "run", stack.toString(), steps.toString());
		check(hz.code == 0 && hz.out.contains("DUMP ") && !hz.out.contains("ERR "), name + ": HyperZebra's player: " + hz.out + hz.err);
		Path gp = work.resolve("tl-godot-" + slug);
		GodotExport.export(stack.toFile(), gp.toFile(), false);
		run(work, exe, "--headless", "--path", gp.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", gp.toString(), "--script", tool("timeline.gd"), "--", steps.toString());
		check(clean(out) && out.contains("TIMELINE done") && !out.contains("HyperZebra: "), name + ": Godot runs the steps:\n" + out);
		int[] d = sameDumps(name, lines(hz.out), lines(out.substring(0, out.indexOf("TIMELINE done"))));
		n[0] += d[0];
		n[1] += d[1];
		CliSession.deleteTree(gp);
	}

	/** A Java class of the tests run with the tests' class path (its own process: the player is the whole program's) */
	static HzCliTest.Run java(Path work, String main, String... args) throws Exception {
		List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
			"-Duser.home=" + work.resolve("home"), "-Djava.awt.headless=true", "-Xss16m", "-cp", HzCliTest.absoluteClassPath(), main));
		cmd.addAll(List.of(args));
		ProcessBuilder pb = new ProcessBuilder(cmd).directory(work.toFile());
		Path out = work.resolve("java-out.txt"), err = work.resolve("java-err.txt");
		pb.redirectOutput(out.toFile()).redirectError(err.toFile());
		Process p = pb.start();
		check(p.waitFor(600, java.util.concurrent.TimeUnit.SECONDS), main + " ended within 600 s");
		HzCliTest.Run r = new HzCliTest.Run();
		r.code = p.exitValue();
		r.out = Files.readString(out, StandardCharsets.UTF_8);
		r.err = Files.readString(err, StandardCharsets.UTF_8);
		return r;
	}

	/** The dumps of HyperZebra (want) and Godot (got) line by line: the same words, the numbers within a hundredth (the
	 *  corners) or a thousandth (the rest); the number of dumps and of values compared */
	static int[] sameDumps(String name, List<String> want, List<String> got) {
		int from = 0;
		while (from < got.size() && !got.get(from).startsWith("DUMP ") && !got.get(from).startsWith("VAL ")) from++;
		got = got.subList(from, got.size());
		int dumps = 0, values = 0;
		String where = "";
		for (int i = 0; i < Math.max(want.size(), got.size()); i++) {
			String w = i < want.size() ? want.get(i) : "(nothing)", g = i < got.size() ? got.get(i) : "(nothing)";
			if (w.startsWith("DUMP ")) { where = w; dumps++; }
			String[] a = w.split(" "), b = g.split(" ");
			boolean same = a.length == b.length;
			for (int k = 0; same && k < a.length; k++) {
				if (a[k].equals(b[k])) continue;
				String[] x = a[k].split("[,=]", -1), y = b[k].split("[,=]", -1);
				same = x.length == y.length;
				for (int j = 0; same && j < x.length; j++) {
					if (x[j].equals(y[j])) continue;
					try {
						double tol = a[0].equals("P") && k <= 5 ? 0.011 : 0.0011;
						same = Math.abs(Double.parseDouble(x[j]) - Double.parseDouble(y[j])) <= tol;
					} catch (NumberFormatException e) { same = false; }
				}
			}
			check(same, name + ": " + where + "\n  HyperZebra: " + w + "\n  Godot:      " + g);
			values++;
		}
		return new int[] {dumps, values};
	}

	/**
	 * emitter2D (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4, GODOT-INTEROP-SPEC-ja.md §15 G3) in HyperZebra and in Godot: a kept
	 * emitter's settings as the stack holds them, the properties as text, a preset, the settings' text forms (ranges, colours
	 * "a to b", shapes, clamps), spawn from a preset, emit and its result at the maxParticles, stop and start, the number,
	 * delete; a picture layer's properties and their text forms (§5.3): the same lines
	 */
	static void emitters(Path work, String exe) throws Exception {
		Path st = work.resolve("Emit.hzb");
		Files.createDirectories(st);
		String script = String.join("\n", "on emitterChecks",
			"  put the emitRate of emitter2D \"Fire\" && the emitShape of emitter2D \"Fire\" && the blend of emitter2D \"Fire\" && the preset of emitter2D \"Fire\"",
			"  put the loc of emitter2D 1 && the depth of emitter2D id 2 && the number of emitter2D \"Fire\" && the visible of emitter2D \"Fire\" && the emitting of emitter2D \"Fire\"",
			"  put the properties of emitter2D \"Fire\" into p", "  replace return with \"|\" in p", "  put p",
			"  set the preset of emitter2D \"Fire\" to \"Smoke\"",
			"  put the emitRate of emitter2D \"Fire\" && the size of emitter2D \"Fire\" && the color of emitter2D \"Fire\" && the drag of emitter2D \"Fire\" && the preset of emitter2D \"Fire\"",
			"  set the emitShape of emitter2D \"Fire\" to \"rect 10,-4\"", "  set the color of emitter2D \"Fire\" to \"10,20,30 to 40,50,300\"",
			"  set the spread of emitter2D \"Fire\" to 400", "  set the opacity of emitter2D \"Fire\" to 50", "  set the lifetime of emitter2D \"Fire\" to \"0.25, 1.5\"",
			"  put the emitShape of emitter2D \"Fire\" && the color of emitter2D \"Fire\" && the spread of emitter2D \"Fire\" && the opacity of emitter2D \"Fire\" && the lifetime of emitter2D \"Fire\"",
			"  set the properties of emitter2D \"Fire\" to \"speed: 5,6\" & return & \"particle: Star\"",
			"  put the speed of emitter2D \"Fire\" && the particle of emitter2D \"Fire\"",
			// (values over the life: sizes, opacities and colours between the start and the end; the turn a particle comes out at; a picture coloured)
			"  set the size of emitter2D \"Fire\" to \"2, 8,4\"", "  set the opacity of emitter2D \"Fire\" to \"0,100,50,0\"",
			"  set the color of emitter2D \"Fire\" to \"255,0,0 to 0,255,0 to 0,0,255\"", "  set the angle of emitter2D \"Fire\" to \"10, 20\"",
			"  set the tint of emitter2D \"Fire\" to true",
			"  put the size of emitter2D \"Fire\" && the opacity of emitter2D \"Fire\" && the color of emitter2D \"Fire\" && the angle of emitter2D \"Fire\" && the tint of emitter2D \"Fire\"",
			"  set the size of emitter2D \"Fire\" to 6", "  set the color of emitter2D \"Fire\" to \"1,2,3,4,5,6\"",
			"  put the size of emitter2D \"Fire\" && the color of emitter2D \"Fire\" && the opacity of emitter2D \"Fire\"",
			"  set the preset of emitter2D \"Fire\" to \"magic\"", "  put the angle of emitter2D \"Fire\" && the tint of emitter2D \"Fire\" && the opacity of emitter2D \"Fire\"",
			// (bursts again every cycle; warmed up: as if it had run already, the same particles out in Godot)
			"  set the cycle of emitter2D \"Fire\" to 0.5", "  set the warmUp of emitter2D \"Fire\" to 1.25",
			"  put the cycle of emitter2D \"Fire\" && the warmUp of emitter2D \"Fire\"",
			"  set the preset of emitter2D \"Fire\" to \"magic\"", "  put the cycle of emitter2D \"Fire\" && the warmUp of emitter2D \"Fire\"",
			"  create emitter2D \"Warm\"",
			"  set the properties of emitter2D \"Warm\" to \"emitRate: 600\" & return & \"duration: 0.05\" & return & \"cycle: 0.5\" & return & \"lifetime: 0.2\" & return & \"speed: 0\" & return & \"warmUp: 0.55\"",
			"  emit 0 from emitter2D \"Warm\"", "  put \"warmed\" && the particleCount of emitter2D \"Warm\"", "  delete emitter2D \"Warm\"",
			"  spawn emitter2D \"Boom\" from preset \"hit\" at 10,20", "  put it",
			"  put the loc of emitter2D \"Boom\" && the duration of emitter2D \"Boom\" && the particle of emitter2D \"Boom\" && the deleteWhenDone of emitter2D \"Boom\"",
			"  emit 5 from emitter2D \"Boom\"", "  put the particleCount of emitter2D \"Boom\" && \"[\" & the result & \"]\"",
			"  set the maxParticles of emitter2D \"Boom\" to 7", "  emit 5 from emitter2D \"Boom\" at 1,2",
			"  put the particleCount of emitter2D \"Boom\" && \"[\" & the result & \"]\"",
			"  stop emitter2D \"Fire\"", "  put the emitting of emitter2D \"Fire\"", "  start emitter2D \"Fire\"", "  put the emitting of emitter2D \"Fire\"",
			"  put the number of emitter2D \"Boom\"", "  delete emitter2D \"Boom\"", "  put the number of emitter2D \"Fire\"",
			// (a picture layer: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3)
			"  put the picture of pictureLayer2D \"Hills\" && the repeat of pictureLayer2D 1 && the origin of pictureLayer2D id 1 && the parallax of pictureLayer2D \"Hills\"",
			"  put the scrollSpeed of pictureLayer2D \"Hills\" && the depth of pictureLayer2D \"Hills\" && the size of pictureLayer2D \"Hills\" && the rect of pictureLayer2D \"Hills\"",
			"  set the parallax of pictureLayer2D \"Hills\" to \"0.5, 0.25\"", "  set the repeat of pictureLayer2D \"Hills\" to \"both\"",
			"  set the opacity of pictureLayer2D \"Hills\" to 140", "  set the origin of pictureLayer2D \"Hills\" to \"-3, 7.5\"",
			"  put the parallax of pictureLayer2D \"Hills\" && the repeat of pictureLayer2D \"Hills\" && the opacity of pictureLayer2D \"Hills\" && the origin of pictureLayer2D \"Hills\" && the number of pictureLayer2D \"Hills\" && \"done\"",
			// (a tileset and a tile layer, their cells and tiles, the tile functions: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3)
			"  put the tileset of tileLayer2D \"Ground\" && the size of tileLayer2D 1 && the cellSize of tileLayer2D \"Ground\" && the rect of tileLayer2D \"Ground\" && the tileCount of tileLayer2D id 3 && the parallax of tileLayer2D \"Ground\" && the depth of card tileLayer2D \"Ground\"",
			"  put the cells of tileLayer2D \"Ground\" into c", "  replace return with \"|\" in c", "  put c",
			"  put tileAt(20, 20) && tileAt(\"20,20\") && tileTypeAt(40, 20) && solidAt(20, 20) && solidAt(5, 5) && cellAt(20, 20) && cellRect(2, 1) && tileAt(20, 20, \"Ground\") && tileAt(1000, 1000) && cellAt(1000, 1000) && tileTypeAt(5, 5)",
			"  put the tile of cell 1,1 of tileLayer2D \"Ground\" into a", "  put the type of cell 2, 1 of tileLayer2D \"Ground\" into b",
			"  put the solid of cell 1,1 of tileLayer2D \"Ground\" into c", "  put the rect of cell 1,1 of tileLayer2D \"Ground\" into d",
			"  put the type of cell 3,2 of tileLayer2D \"Ground\" into e", "  put the loc of cell 3,2 of tileLayer2D \"Ground\" into f",
			"  put a && b && c && d && e && f",
			"  put 2 into k", "  set the tile of cell k, 2 of tileLayer2D \"Ground\" to 3", "  set the tile of cells 0,0 to 1,0 of tileLayer2D \"Ground\" to 2",
			"  put the tile of cells 0,0 to 3,2 of tileLayer2D \"Ground\" into c", "  replace return with \"|\" in c", "  put c",
			"  put the solid of tile 1 of tileset2D \"Blocks\" into a", "  put the type of tile 3 of tileset2D \"Blocks\" into b",
			"  put the frames of tile 3 of tileset2D 1 into c", "  put the solid of tile 2 of tileset2D \"Blocks\" into d",
			"  put a && b && c && d && the tileSize of tileset2D \"Blocks\" && the spacing of tileset2D id 1",
			"  set the platform of tile 4 of tileset2D \"Blocks\" to true", "  set the myKind of tile 4 of tileset2D \"Blocks\" to \"wood\"",
			"  put the properties of tile 4 of tileset2D \"Blocks\" into c", "  replace return with \"|\" in c", "  put the number of tile 4 of tileset2D \"Blocks\" into a", "  put c && a",
			"  put tileMapFromText(\"#-o\" & return & \" =#\" & return & return, \"#=1,-=4,o=3,==2\") into c", "  replace return with \"|\" in c", "  put c",
			"  put stageLoc(10, 20) && cardLoc(10, 20, 0.5) && stageLoc(\"3,4\")",
			"  set the cells of tileLayer2D \"Ground\" to tileMapFromText(\"##\", \"#=1\")", "  put the cells of tileLayer2D \"Ground\" into c", "  replace return with \"|\" in c",
			"  put c && the size of tileLayer2D \"Ground\"",
			"  set the size of tileLayer2D \"Ground\" to \"3,1\"", "  put the cells of tileLayer2D \"Ground\"",
			"  set the origin of tileLayer2D \"Ground\" to \"-3, 7.5\"", "  set the parallax of tileLayer2D \"Ground\" to \"0.5,2\"",
			"  put the origin of tileLayer2D \"Ground\" && the parallax of tileLayer2D \"Ground\" && the number of tileLayer2D \"Ground\"",
			"  set the tile of cell 0,0 of tileLayer2D \"Ground\" to 2147483649", "  put the tile of cell 0,0 of tileLayer2D \"Ground\" into a", "  put a && tileAt(-2, 8) && the tileCount of tileLayer2D \"Ground\"",
			"  set the spacing of tileset2D \"Blocks\" to 2", "  set the tileSize of tileset2D \"Blocks\" to \"8, 8\"",
			"  put the spacing of tileset2D \"Blocks\" && the tileSize of tileset2D \"Blocks\" && the cellSize of tileLayer2D \"Ground\" && cellRect(1, 0)",
			"  put \"tiles done\"",
			// (the part of the card the following view is seen in: saved, exported, set and cleared)
			"  put the spriteFollowRect of this card", "  set the spriteFollowRect of this card to \"8, 40, 300.5, 200\"",
			"  put the spriteFollowRect of this card", "  set the spriteFollowRect of this card to empty",
			"  put \"[\" & the spriteFollowRect of this card & \"] camera done\"",
			"end emitterChecks");
		String fire = "\t\t<sprites lastId=\"2\" followRect=\"16,72,300,200\">\n\t\t\t<emitter id=\"2\" name=\"Fire\" loc=\"100,80\" depth=\"3\" emitRate=\"60\" emitShape=\"rect 14,4\""
			+ " lifetime=\"0.4,0.9\" speed=\"30,70\" spread=\"25\" gravity=\"0,-40\" size=\"14,3\" color=\"255,210,90,230,40,0\" opacity=\"90,0\""
			+ " blend=\"add\" preset=\"fire\"></emitter>\n"
			+ "\t\t\t<picturelayer id=\"1\" name=\"Hills\" picture=\"Mountains\" repeat=\"x\" origin=\"0,200\" depth=\"-1\" parallax=\"0.5\" scrollSpeed=\"-20,0\"></picturelayer>\n"
			+ "\t\t\t<tilelayer id=\"3\" name=\"Ground\" tileset=\"1\" size=\"4,3\" depth=\"2\"><cells>\n0,0,0,0\n1,1,3,0\n0,0,0,2\n</cells></tilelayer>\n"
			+ "\t\t</sprites>\n";
		String tilesets = "\t\t<tilesets2d>\n\t\t\t<tileset2d id=\"1\" name=\"Blocks\" picture=\"blocks\" tileSize=\"16,16\">\n"
			+ "\t\t\t\t<tile n=\"1\" solid=\"true\"></tile>\n\t\t\t\t<tile n=\"2\" platform=\"true\"></tile>\n"
			+ "\t\t\t\t<tile n=\"3\" type=\"coin\" frames=\"3,4\" rate=\"4\"></tile>\n\t\t\t</tileset2d>\n\t\t</tilesets2d>\n";
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(script) + "</script>\n" + tilesets + "\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "Sky", "2000", fire) + "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--handler", "emitterChecks");
		List<String> want = lines(hz.out);
		check(hz.code == 0 && !want.isEmpty() && want.get(want.size() - 1).endsWith("done"), "the emitter checks in HyperZebra: " + hz.out + hz.err);
		Path ep = work.resolve("emit-godot");
		GodotExport.Written w = GodotExport.export(st.toFile(), ep.toFile(), false);
		String scene = read(ep.resolve("stack/cards/3001/card.tscn"));
		check(scene.contains("hz_emitter_2d.gd") && scene.contains("settings = \"loc: 100,80"), "the kept emitter is an HZEmitter2D with its settings:\n" + scene);
		check(scene.contains("hz_picture_layer_2d.gd") && scene.contains("parallax_x = 0.5"), "the picture layer is an HZPictureLayer2D:\n" + scene);
		check(scene.contains("hz_tile_layer.gd") && scene.contains("cells = PackedInt32Array(0, 0, 0, 0, 1, 1, 3, 0, 0, 0, 0, 2)"), "the tile layer is an HZTileLayer:\n" + scene);
		check(scene.contains("follow_rect = PackedFloat64Array(16, 72, 300, 200)"), "the layer's followRect on the card's root:\n" + scene);
		check(read(ep.resolve("stack/stack.tres")).contains("tilesets_json = \"[{"), "the tilesets are in stack.tres");
		check(w.result.issues.stream().noneMatch(i -> i.toString().contains("<emitter>") || i.toString().contains("<picturelayer>") || i.toString().contains("<tilelayer>")),
			"the emitter, the picture layer and the tile layer are no kept elements: " + w.result.issues);
		run(work, exe, "--headless", "--path", ep.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", ep.toString(), "--script", tool("drive.gd"), "--", "msg:emitterChecks");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the emitter checks:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0))) continue;
			got.add(l);
		}
		check(got.equals(want), "the same emitter, picture layer and tile answers in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", want));
	}

	/**
	 * The card's 3D space (3D-BASIC-SPEC-ja.md, GODOT-INTEROP-SPEC-ja.md §15 G4) in HyperZebra and in Godot: the sky and the fog,
	 * a model's material and place, a child and its world position, the nodes by name, a light, a camera looking at a point
	 * and its projection, an emitter3D from a preset, a template3D and a model made from it, distance3D; a button placed in
	 * the space (space3D, position3D), its label, blending, cooldown and colours (r,g,b, #RRGGBB, the older 16-bit form);
	 * format and keysDown; then a button with a cooldown clicked twice through Godot's input: the second click comes within
	 * the wait and sends nothing. The same lines
	 */
	static void scene3d(Path work, String exe) throws Exception {
		Path st = work.resolve("Space.hzb");
		Files.createDirectories(st);
		String script = String.join("\n",
			"on scene3DChecks", "  set the skyColor of this card to 14,20,32", "  set the fog of this card to 14,20,32,9,20",
			"  put the skyColor of this card && the fog of this card", "  create model3D \"Core\"", "  put it",
			"  set the color of model3D \"Core\" to 111,214,196", "  set the metallic of model3D \"Core\" to 0.7",
			"  set the roughness of model3D \"Core\" to 0.25", "  set the emissive of model3D \"Core\" to 10,20,30",
			"  set the position of model3D \"Core\" to 1, 2, 3", "  set the rotation of model3D \"Core\" to 0, 90, 0",
			"  set the scale of model3D \"Core\" to 2, 1, 1",
			"  put the color of model3D \"Core\" && the metallic of model3D \"Core\" && the roughness of model3D \"Core\" && the emissive of model3D \"Core\"",
			"  put the position of model3D \"Core\" && the rotation of model3D \"Core\" && the scale of model3D \"Core\"", "  create model3D \"Moon\"",
			"  set the parent of model3D \"Moon\" to \"Core\"", "  set the position of model3D \"Moon\" to 1, 0, 0",
			"  put the parent of model3D \"Moon\" && the position of model3D \"Moon\" && the number of model3D \"Moon\"",
			"  put the children of model3D \"Core\" && the worldPosition of model3D \"Moon\"", "  put the nodes of this card into n",
			"  replace return with \"|\" in n", "  put n", "  create light3D \"Lamp\"", "  set the color of light3D \"Lamp\" to 255,170,80",
			"  set the intensity of light3D \"Lamp\" to 6", "  set the range of light3D \"Lamp\" to 8",
			"  put the color of light3D \"Lamp\" && the intensity of light3D \"Lamp\" && the range of light3D \"Lamp\"", "  create camera3D \"Eye\"",
			"  set the position of camera3D \"Eye\" to 0, 5, 5", "  lookAt camera3D \"Eye\" toward 0, 0, 0",
			"  put the rotation of camera3D \"Eye\" && the fieldOfView of camera3D \"Eye\"", "  set the projection of camera3D \"Eye\" to orthographic",
			"  put the projection of camera3D \"Eye\"", "  create emitter3D \"Sparks\" from preset \"fire\"",
			"  put the emitRate of emitter3D \"Sparks\" && the lifetime of emitter3D \"Sparks\" && the color of emitter3D \"Sparks\" && the number of emitter3D \"Sparks\"",
			"  create template3D \"Coin\" from model3D \"Moon\"", "  put it", "  create model3D \"Coin 2\" from template3D \"Coin\"",
			"  put it && the parent of model3D \"Coin 2\"", "  put distance3D(\"Core\", \"Eye\")", "  set the space3D of button \"Hit\" to world",
			"  set the position3D of button \"Hit\" to 1,2,3", "  put the space3D of button \"Hit\" && the position3D of button \"Hit\"",
			"  set the label of button \"Hit\" to \"Ouch\"", "  set the blendingMode of button \"Hit\" to blend",
			"  set the blendingLevel of button \"Hit\" to 40", "  set the cooldown of button \"Hit\" to 1.5", "  set the textColor of button \"Hit\" to 255,0,0",
			"  set the backColor of button \"Hit\" to \"#00ff00\"",
			"  put the label of button \"Hit\" && the short name of button \"Hit\" && the blendingLevel of button \"Hit\" && the blendingMode of button \"Hit\"",
			"  put the cooldown of button \"Hit\" && the cooldownLeft of button \"Hit\" && the color of button \"Hit\" && the backColor of button \"Hit\" && the textColor of button \"Hit\"",
			"  set the cooldownLeft of button \"Hit\" to 0", "  put the cooldownLeft of button \"Hit\"", "  set the textColor of button \"Hit\" to 65535,32768,0",
			"  put the textColor of button \"Hit\"", "  put format(\"%05.2f|%-4s|%x|%e|%d%%\", 3.14159, \"ab\", 255, 1234.5, 7)",
			"  put \"[\" & keysDown() & \"]\"", "  put \"3d done\"", "end scene3DChecks");
		String parts = navPart("button", 1, "Hit", 40, 290, 140, 316, "")
			+ navPart("button", 2, "Ready", 200, 290, 300, 316, "on mouseUp\n  put \"up \" & (the cooldownLeft of me > 1)\nend mouseUp")
				.replace("\t\t\t<name>Ready</name>", "\t\t\t<cooldown>1.5</cooldown>\n\t\t\t<name>Ready</name>");
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(script) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "Space", "2000", parts) + "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		String last = "put the cooldown of button \"Ready\" && \"clicks done\"";
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--handler", "scene3DChecks",
			"--script", "click at the loc of button \"Ready\"", "--script", "click at the loc of button \"Ready\"", "--script", last);
		List<String> want = lines(hz.out);
		check(hz.code == 0 && want.contains("3d done") && want.contains("up true") && want.get(want.size() - 1).equals("1.5 clicks done")
			&& want.indexOf("up true") == want.lastIndexOf("up true"), "the 3D checks in HyperZebra: " + hz.out + hz.err);
		Path sp = work.resolve("space-godot");
		GodotExport.export(st.toFile(), sp.toFile(), false);
		String scene = read(sp.resolve("stack/cards/3001/card.tscn"));
		check(scene.contains("cooldown = 1.5"), "the button's cooldown is in its scene:\n" + scene);
		run(work, exe, "--headless", "--path", sp.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", sp.toString(), "--script", tool("drive.gd"), "--", "msg:scene3DChecks",
			"click:Ready", "click:Ready", "msg:" + last);
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the 3D checks:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0))) continue;
			got.add(l);
		}
		check(got.equals(want), "the same 3D answers in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", want));
	}

	/**
	 * A scene3D window (a shape of kind scene3d, 3D-BASIC-SPEC-ja.md §4.1.1; GODOT-INTEROP-SPEC-ja.md §17) in HyperZebra and in
	 * Godot: its saved nodes (a camera and a box), their names and long ids; a node made in it (it: "model3D id 12 of
	 * card scene3D id 5"), one made with no "in" (the card's space is empty: into the window), a copy and a delete; a mesh
	 * made with add vertex and add triangle; a model from OBJ and MTL text (its slot names and textureFile); the window's own
	 * settings before the shape's; screenLoc3D, ray3D and rayCast3D with the window's name, and with none. The same lines
	 */
	static void windows(Path work, String exe) throws Exception {
		Path st = work.resolve("Windows.hzb");
		Files.createDirectories(st);
		String script = String.join("\n",
			"on windowChecks", "  put the nodes of scene3D \"View\" into n", "  replace return with \"|\" in n", "  put n",
			"  put word 1 to 12 of the long id of camera3D 1 of scene3D \"View\"",
			"  put the name of model3D \"Box\" && the id of model3D \"Box\" of scene3D \"View\" && the number of scene3D \"View\"",
			"  put the fieldOfView of camera3D \"Eye\" && the position of camera3D 1 of scene3D 1",
			"  create model3D \"Ball\" in scene3D \"View\"", "  put it", "  set the primitive of model3D \"Ball\" to \"sphere 0.4,24,12\"",
			"  set the position of model3D \"Ball\" to 1.5,0,0", "  put the primitive of model3D \"Ball\" && the position of model3D \"Ball\"",
			"  duplicate model3D \"Ball\" of scene3D \"View\"", "  put word 1 to 7 of it", "  put the number of lines of the nodes of scene3D \"View\"",
			"  delete node3D id (word 3 of it) of scene3D \"View\"", "  put the number of lines of the nodes of scene3D \"View\"",
			"  create model3D \"Auto\"", "  put it", "  delete model3D \"Auto\"",
			"  create model3D \"Tri\" from mesh in scene3D \"View\"", "  add vertex 0,0,0 to model3D \"Tri\"", "  add vertex 1,0,0 to model3D \"Tri\"",
			"  add vertex 0,1,0 to model3D \"Tri\"", "  put it", "  add triangle 1,2,3 to model3D \"Tri\"", "  put it",
			"  put the vertices of model3D \"Tri\" into v", "  replace return with \"|\" in v", "  put v && the triangles of model3D \"Tri\"",
			"  put \"mtllib h.mtl\" & return & \"v 0 0 0\" & return & \"v 1 0 0\" & return & \"v 0 1 0\" & return & \"v 0 0 1\" & return & \"usemtl walls\" & return & \"f 1 2 3\" & return & \"usemtl roof\" & return & \"f 1 3 4\" into o",
			"  put \"newmtl walls\" & return & \"Kd 1 0 0\" & return & \"map_Kd -s 2 2 bricks.png\" & return & \"newmtl roof\" & return & \"Kd 0 0 1\" into t",
			"  create model3D \"House\" from obj o with mtl t in scene3D \"View\"", "  put the materials of model3D \"House\" into ms",
			"  replace return with \"|\" in ms", "  put ms && the textureFile of material3D 1 of model3D \"House\" && \"[\" & the textureFile of material3D 2 of model3D \"House\" & \"]\"",
			"  delete model3D \"House\"", "  delete model3D \"Tri\"",
			"  set the backgroundColor of scene3D \"View\" to 10,20,30", "  set the ambientColor of scene3D \"View\" to 100,104,118",
			"  put the backgroundColor of scene3D \"View\" && the transparent of scene3D \"View\" && the camera of scene3D \"View\" && the ambientColor of scene3D \"View\" && the clickNodes of scene3D \"View\"",
			"  put the left of scene3D \"View\" && the width of scene3D \"View\" && the kind of scene3D \"View\"",
			"  put screenLoc3D(0,0,0,\"View\") && screenLoc3D(1.5,0,0) && screenLoc3D(0,0,0,1)", "  put ray3D(200,150,\"View\")",
			"  put item 1 to 4 of rayCast3D(\"0,5,0,0,-1,0\",\"View\") && word 1 to 3 of item 5 of rayCast3D(\"0,5,0,0,-1,0\",\"View\")",
			"  put \"[\" & rayCast3D(\"5,5,5,0,1,0\",\"View\") & \"]\"",
			"  put \"windows done\"", "end windowChecks");
		String window = "\t\t<shape id=\"5\" name=\"View\" kind=\"scene3d\" x=\"40\" y=\"30\" width=\"320\" height=\"240\" visible=\"true\" path=\"\""
			+ " text=\"\" font=\"SansSerif\" fontSize=\"24\" sides=\"5\" fill=\"none\" stroke=\"none\" strokeWidth=\"2.0\" stretchTexture=\"false\" layer=\"0\">"
			+ "<scene3d camera=\"\" ambient=\"#FF646876\" ambientIntensity=\"1\" background=\"#FF181C28\" antialias=\"2\" stepRate=\"0\" clickNodes=\"false\" lastNodeId=\"11\">"
			+ "<node3d kind=\"camera\" id=\"10\" name=\"Eye\" position=\"0,1,6\" rotation=\"0,0,0,1\" fieldOfView=\"45\"></node3d>"
			+ "<node3d kind=\"model\" id=\"11\" name=\"Box\" position=\"0,0,0\" rotation=\"0,0,0,1\" primitive=\"box 0.5,0.5,0.5\"></node3d>"
			+ "</scene3d></shape>\n";
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(script) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "Windows", "2000", window) + "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--handler", "windowChecks");
		List<String> want = lines(hz.out);
		check(hz.code == 0 && want.size() > 15 && want.get(want.size() - 1).equals("windows done"), "the scene3D window checks in HyperZebra: " + hz.out + hz.err);
		Path sp = work.resolve("windows-godot");
		GodotExport.Result r = GodotExport.export(st.toFile(), sp.toFile(), false).result;
		check(r.issues.stream().noneMatch(i -> i.what.contains("scene window")), "a scene3D window is exported, not kept: " + r.tsv());
		String scene = read(sp.resolve("stack/cards/3001/card.tscn"));
		check(scene.contains("[node name=\"World3D\" type=\"Node3D\" parent=\"View\"]") && scene.contains("parent=\"View/World3D\""),
			"the window's world and nodes are in the shape:\n" + scene);
		run(work, exe, "--headless", "--path", sp.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", sp.toString(), "--script", tool("drive.gd"), "--", "msg:windowChecks");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the scene3D window checks:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0))) continue;
			got.add(l);
		}
		check(got.equals(want), "the same scene3D window answers in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", want));	}

	/**
	 * A shape's own properties (G4: GODOT-INTEROP-SPEC-ja.md §5.3) the same in Godot as in HyperZebra (TUtil and
	 * OShape.scriptProperty / setScriptProperty): fill and stroke as #AARRGGBB or none (backColor/foreColor their other names),
	 * strokeWidth as Java prints a float, opacity 0-100, rotation turned into (-180, 180], roundRadius, the gradient's colours,
	 * type, points and angle (a radial one from the centre, as Shape Info starts it), outlines and shadows line by line and
	 * their first one's own properties, a text shape's font, size and style (its top left kept as it takes its natural size)
	 */
	static void shapes(Path work, String exe) throws Exception {
		Path st = work.resolve("Shapes.hzb");
		Files.createDirectories(st);
		String script = String.join("\n",
			"on shapeChecks", "  put the fill of card shape \"Badge\" && the stroke of card shape \"Badge\" && the strokeWidth of card shape \"Badge\" && the opacity of card shape \"Badge\" && the rotation of card shape \"Badge\"",
			"  set the fill of card shape \"Badge\" to \"255,128,0\"", "  set the stroke of card shape \"Badge\" to \"#336699\"",
			"  set the strokeWidth of card shape \"Badge\" to 3", "  set the opacity of card shape \"Badge\" to 50", "  set the rotation of card shape \"Badge\" to 270",
			"  set the roundRadius of card shape \"Badge\" to 6", "  put the fill of card shape \"Badge\" && the stroke of card shape \"Badge\" && the strokeWidth of card shape \"Badge\" && the opacity of card shape \"Badge\" && the rotation of card shape \"Badge\" && the roundRadius of card shape \"Badge\"",
			"  set the backColor of card shape \"Badge\" to \"red\"", "  set the foreColor of card shape \"Badge\" to \"none\"",
			"  put the fill of card shape \"Badge\" && the backColor of card shape \"Badge\" && the stroke of card shape \"Badge\" && the kind of card shape \"Badge\"",
			"  set the gradientStart of card shape \"Badge\" to \"#ff0000\"", "  set the gradientEnd of card shape \"Badge\" to \"0,0,255\"",
			"  set the gradientType of card shape \"Badge\" to \"radial\"", "  put the gradientStart of card shape \"Badge\" && the gradientEnd of card shape \"Badge\" && the gradientType of card shape \"Badge\" && the gradientPoints of card shape \"Badge\"",
			"  set the gradientPoints of card shape \"Badge\" to \"0.5,0.5,0.75,0\"", "  put the gradientPoints of card shape \"Badge\" && the fill of card shape \"Badge\"",
			"  set the outlines of card shape \"Label\" to \"3,#ff000080\" & return & \"1.5,black\"", "  set the shadows of card shape \"Label\" to \"2,3,1,4,#80000000\"",
			"  put the outlines of card shape \"Label\" into o", "  replace return with \"|\" in o", "  put o && the shadows of card shape \"Label\"",
			"  put the text of card shape \"Label\" && the textFont of card shape \"Label\" && the textSize of card shape \"Label\" && the textStyle of card shape \"Label\"",
			"  set the textStyle of card shape \"Label\" to \"plain\"", "  set the textSize of card shape \"Label\" to 30", "  put the textStyle of card shape \"Label\" && the textSize of card shape \"Label\" && the left of card shape \"Label\" && the top of card shape \"Label\"",
			"  set the strokeWidth of card shape \"Badge\" to 2.5", "  set the rotation of card shape \"Badge\" to -190.5", "  set the opacity of card shape \"Badge\" to 0",
			"  put the strokeWidth of card shape \"Badge\" && the rotation of card shape \"Badge\" && the opacity of card shape \"Badge\" && the visible of card shape \"Badge\"",
			"  set the sides of card shape \"Badge\" to 7", "  put the sides of card shape \"Badge\" && the blendLevel of card shape \"Badge\"",
			"  set the gradientAngle of card shape \"Badge\" to 90", "  put the gradientAngle of card shape \"Badge\" && the gradientPoints of card shape \"Badge\"",
			"  set the outlineWidth of card shape \"Badge\" to 4", "  set the shadowOffset of card shape \"Badge\" to \"3,-2\"",
			"  set the shadowBlur of card shape \"Badge\" to 5", "  put the outlineWidth of card shape \"Badge\" && the outlineColor of card shape \"Badge\" && the shadowOffset of card shape \"Badge\" && the shadowBlur of card shape \"Badge\" && the shadowWidth of card shape \"Badge\" && the shadowColor of card shape \"Badge\"",
			// (the card is named "Shapes": the number of card shapes is still a count, not that card's number)
			"  put the number of card shapes && the number of shapes && the number of bg shapes && the number of card controls && the number of controls",
			"  put the name of card shape \"Badge\" && the short name of card shape \"Badge\" && word 1 to 4 of the long id of card shape \"Badge\"",
			// (a shape's and a sprite's blendingMode: HZDraw.blend_material draws add and multiply)
			"  put the blendingMode of card shape \"Badge\" && the blendingMode of card shape \"Label\" && the blendingMode of card sprite \"Spark\"",
			"  set the blendingMode of card shape \"Label\" to \"multiply\"", "  set the blendingMode of card sprite \"Spark\" to \"difference\"",
			"  set the blendingMode of card shape \"Badge\" to \"copy\"",
			"  put the blendingMode of card shape \"Label\" && the blendingMode of card sprite \"Spark\" && the blendingMode of card shape \"Badge\"",
			"  put \"shapes done\"", "end shapeChecks");
		String shapes = "\t\t<shape id=\"1\" name=\"Badge\" kind=\"rectangle\" x=\"40\" y=\"40\" width=\"120\" height=\"60\" visible=\"true\""
			+ " path=\"\" text=\"\" font=\"SansSerif\" fontSize=\"24\" sides=\"5\" fill=\"#FF6FD6C4\" stroke=\"#FF000000\" strokeWidth=\"2.0\""
			+ " stretchTexture=\"false\" layer=\"0\" blendingMode=\"add\"/>\n"
			+ "\t\t<sprites lastId=\"1\">\n\t\t\t<sprite id=\"1\" name=\"Spark\" loc=\"300,200\" width=\"10\" height=\"10\" fill=\"255,0,0\" blendingMode=\"add\"/>\n\t\t</sprites>\n"
			+ "\t\t<shape id=\"2\" name=\"Label\" kind=\"text\" x=\"200\" y=\"40\" width=\"160\" height=\"40\" visible=\"true\" path=\"\""
			+ " text=\"Hello\" font=\"Helvetica\" fontSize=\"24\" bold=\"true\" sides=\"5\" fill=\"#FFFFF6DC\" stroke=\"none\" strokeWidth=\"2.0\""
			+ " stretchTexture=\"false\" layer=\"0\" gradientStart=\"#FFFFF6DC\" gradientEnd=\"#FFFFB347\" gradientRadial=\"false\""
			+ " gradientX1=\"0.0\" gradientY1=\"0.0\" gradientX2=\"0.0\" gradientY2=\"1.0\"><outline width=\"7.0\" color=\"#FF2A1E5C\"/>"
			+ "<shadow dx=\"4.0\" dy=\"5.0\" blur=\"6.0\" spread=\"2.0\" color=\"#96000000\"/></shape>\n";
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(script) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "Shapes", "2000", shapes) + "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--handler", "shapeChecks");
		List<String> want = lines(hz.out);
		check(hz.code == 0 && want.size() > 10 && want.get(want.size() - 1).equals("shapes done"), "the shape checks in HyperZebra: " + hz.out + hz.err);
		Path sp = work.resolve("shapes-godot");
		GodotExport.Result r = GodotExport.export(st.toFile(), sp.toFile(), false).result;
		check(r.issues.stream().noneMatch(i -> i.what.contains("kept but does nothing")), "a shape's properties are not told as kept only: " + r.tsv());
		String cardScene = read(sp.resolve("stack/cards/3001/card.tscn"));
		check(cardScene.split("blending_mode = \"add\"", -1).length == 3, "the shape's and the sprite's blendingMode in the scene:\n" + cardScene);
		run(work, exe, "--headless", "--path", sp.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", sp.toString(), "--script", tool("drive.gd"), "--", "msg:shapeChecks");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the shape checks:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0))) continue;
			got.add(l);
		}
		check(got.equals(want), "the same shape answers in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", want));
	}

	/**
	 * The 3D presets (GODOT-INTEROP-SPEC-ja.md §6.1, §17 「残りのプリセット 32 種」): each one with its defaults, and the 32 last
	 * put in Godot with other values too (PRESET_VARIANTS), makes the same in Godot (HZPresets3D, tests/data/godot/presets3d.gd)
	 * as in HyperZebra (Presets3D, presetDump): the vertex and triangle counts, the places and UVs (0.0001; normals 0.001), the
	 * triangles in order with their slots, the slots' looks, the parts (key, name, number, parent, place, turn, look, hinge,
	 * light, board, spin axis), a ground's heights and its colours' picture, a dungeon's rooms
	 */
	static void presets(Path work, String exe) throws Exception {
		List<String> recipes = new ArrayList<>();
		for (Presets3D.Info i : Presets3D.list()) recipes.add(i.id);
		recipes.addAll(List.of(PRESET_VARIANTS));
		// (the runtime's own makers make a preset's first version; the second's shapes come with the project: sculpted)
		recipes.replaceAll(t -> { String id = Recipe3D.idOf(t); return Presets3D.kind(id).version > 1 ? id + "@1" + t.substring(id.length()) : t; });
		Path list = work.resolve("presets.txt");
		Files.write(list, recipes, StandardCharsets.UTF_8);
		Path st = work.resolve("Presets.hzb");
		Files.createDirectories(st);
		// (and what scripts read of them: a terrain's own texture, the ground's height, a dungeon's rooms, a shop's part nodes: its
		// sign is a button in HyperZebra, not a node, and not made in Godot yet)
		String script = String.join("\n", "on presetCheck", "  create model3D \"Hills\" from preset \"ground/terrain\"",
			"  put the texture of model3D \"Hills\" && the color of model3D \"Hills\"",
			"  put height3D(3, 4) && height3D(100, 100) && height3D(-7.5, 12, \"Hills\")",
			"  create model3D \"Cave\" from preset \"room/dungeon\" with \"rooms 5\"", "  set the position of model3D \"Cave\" to 100, 0, 0",
			"  put rooms3D(\"Cave\") into r", "  put the number of lines of r && line 1 of r && height3D(100, 0, \"Cave\")",
			"  create model3D \"Shop\" from preset \"building/shop\"", "  create model3D \"Bike\" from preset \"vehicle/bicycle\"",
			"  put the number of lines of the nodes of this card", "  put \"presets done\"", "end presetCheck");
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(script) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "Presets", "2000", "") + "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		Path pp = work.resolve("presets-godot");
		GodotExport.export(st.toFile(), pp.toFile(), false);
		check(Files.isRegularFile(pp.resolve("stack/3d/presets3d.json")), "the presets' table is in the project");
		run(work, exe, "--headless", "--path", pp.toString(), "--import");
		Path made = work.resolve("presets-godot.txt");
		String out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("presets3d.gd"), "--", list.toString(), made.toString());
		check(clean(out) && out.contains("PRESETS done"), "Godot makes the presets:\n" + out);
		String diff = presetDiff(presetDump(recipes), Files.readAllLines(made, StandardCharsets.UTF_8));
		check(diff.isEmpty(), "the presets the same in Godot as in HyperZebra:\n" + diff);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--handler", "presetCheck");
		List<String> want = lines(hz.out);
		check(hz.code == 0 && want.size() == 5 && want.get(4).equals("presets done"), "the preset checks in HyperZebra: " + hz.out + hz.err);
		out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("drive.gd"), "--", "msg:presetCheck");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the preset checks:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0))) continue;
			got.add(l);
		}
		check(got.equals(want), "the same preset answers in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", want));
	}

	/**
	 * The presets of version 2 (3D-MODELER-SPEC-ja.md §19.6): every one with its defaults and some with other values
	 * (SCULPTED_VARIANTS), named by a stack's node, in quotes in its scripts, or "with" its parameters, is the same in Godot as
	 * in HyperZebra: the meshes, slots and parts (presetDump), and the figures' looks, bones, clips, expressions and hand poses and
	 * their skin at rest, in each clip and with each expression (figureDump). A recipe put together at run time is the same too
	 * when only its size, its colours, a choice or a seed made at the export are (LATE); one near no shape made is version 1's.
	 */
	static void sculpted(Path work, String exe) throws Exception {
		List<String> recipes = new ArrayList<>();
		for (Presets3D.Info i : Presets3D.list()) if (i.kind.version > 1) recipes.add(i.id);
		recipes.addAll(List.of(SCULPTED_VARIANTS));
		check(recipes.size() > 40, "the presets of version 2: " + recipes.size());
		String[] choice = {"figure/pig", "vehicle/bus"};
		recipes.removeAll(List.of(choice));
		StringBuilder script = new StringBuilder("on shapes n\n");
		for (String t : recipes) script.append("  put \"").append(t).append("\" into line 1 of s\n");
		for (String t : LATE_SCRIPT) script.append("  if n > 9 then put ").append(t).append(" into line 1 of s\n");
		script.append("  put \"shape/box,").append(String.join(",", choice)).append("\" into s\n"); // (a list to take one of)
		script.append("  create model3D \"D\" from preset \"figure/dog\" with \"size 0.7\"\n  create model3D \"C\" from preset \"figure/cat\" with \"size\" && n\n")
			.append("  put the bones of model3D \"D\" & return & the animations of model3D \"D\" & return & the expressions of model3D \"D\" into s\n")
			.append("  replace return with \",\" in s\n  put s\n")
			.append("  put the number of lines of the nodes of this card && the recipe of model3D \"C\"\n  put \"shapes done\"\nend shapes\n")
			.append("on shapeCheck\n  shapes 0.3\nend shapeCheck");
		String saved = Presets3D.recipe("nature/tree height 7 seed 11", null).canonical();
		String space = "\t\t<world3d><scene3d><node3d kind=\"model\" id=\"1\" name=\"Oak\" recipe=\"" + saved + "\"/></scene3d></world3d>\n";
		Path st = work.resolve("Sculpted.hzb");
		Files.createDirectories(st);
		Files.writeString(st.resolve("_stack.xml"), "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(script.toString()) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "Shapes", "2000", space) + "</stackfile>\n", StandardCharsets.UTF_8);
		Path pp = work.resolve("sculpted-godot");
		GodotExport.Written w = GodotExport.export(st.toFile(), pp.toFile(), false);
		String told = String.valueOf(w.result.issues.stream().map(i -> i.kind + " " + i.where).filter(t -> t.contains("preset ")).toList());
		check(told.equals("[approximated preset nature/tree, approximated preset nature/flower, approximated preset town/mailbox]"),
			"the export tells of the recipes made at run time that may be only near, and of no other: " + told);
		recipes.add(saved);
		recipes.add("figure/dog size 0.7");
		recipes.addAll(List.of(choice));
		for (String t : recipes)
			check(Files.isRegularFile(pp.resolve(GodotPresets3D.path(Presets3D.recipe(t, null)))), "the shape is in the project: " + t);
		List<String> late = new ArrayList<>(List.of(LATE));
		for (Map.Entry<String, String> e : GodotPresets3D.SCALE.entrySet()) { // (each size, a little under and over: the grids of the smallest and largest differ)
			Recipe3D.Param p = Presets3D.info(e.getKey()).kind.param(e.getValue());
			late.add(e.getKey() + " " + p.name + " " + Recipe3D.num((float)(p.def * 0.83)));
			late.add(e.getKey() + " " + p.name + " " + Recipe3D.num((float)(p.def * 1.21)));
		}
		for (String t : late)
			check(!Files.exists(pp.resolve(GodotPresets3D.path(Presets3D.recipe(t, null)))), "a shape the stack does not name is not in the project: " + t);
		run(work, exe, "--headless", "--path", pp.toString(), "--import");
		List<String> all = new ArrayList<>(recipes);
		String far = "figure/human heads 3";
		all.add(far);
		Path list = work.resolve("sculpted.txt"), made = work.resolve("sculpted-godot.txt");
		Files.write(list, all, StandardCharsets.UTF_8);
		String out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("presets3d.gd"), "--", list.toString(), made.toString());
		check(clean(out) && out.contains("PRESETS done"), "Godot reads the shapes:\n" + out);
		List<String> want = presetDump(recipes), first = presetDump(List.of(far.replace("human", "human@1")));
		first.set(0, first.get(0).replace("figure/human@1", "figure/human@2"));
		want.addAll(first);
		String diff = presetDiff(want, Files.readAllLines(made, StandardCharsets.UTF_8));
		check(diff.isEmpty(), "the version-2 shapes the same in Godot as in HyperZebra:\n" + diff);
		List<String> figures = new ArrayList<>();
		for (String t : recipes) if (t.startsWith("figure/")) figures.add(t);
		Files.write(list, figures, StandardCharsets.UTF_8);
		out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("figures3d.gd"), "--", list.toString(), made.toString(), "17");
		check(clean(out) && out.contains("FIGURES done"), "Godot moves the figures:\n" + out);
		diff = figureDiff(figureDump(figures, 17), Files.readAllLines(made, StandardCharsets.UTF_8));
		check(diff.isEmpty(), "the figures move in Godot as in HyperZebra:\n" + diff);
		// the recipes put together at run time: the nearest shape at the recipe's size, in its colours
		Files.write(list, late, StandardCharsets.UTF_8);
		out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("presets3d.gd"), "--", list.toString(), made.toString());
		check(clean(out) && out.contains("PRESETS done"), "Godot makes the shapes of run time:\n" + out);
		diff = lateDiff(presetDump(late), Files.readAllLines(made, StandardCharsets.UTF_8));
		check(diff.isEmpty(), "the shapes of recipes made at run time as in HyperZebra:\n" + diff);
		figures.clear();
		for (String t : LATE) if (t.startsWith("figure/")) figures.add(t);
		Files.write(list, figures, StandardCharsets.UTF_8);
		out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("figures3d.gd"), "--", list.toString(), made.toString(), "17");
		check(clean(out) && out.contains("FIGURES done"), "Godot moves the figures of run time:\n" + out);
		diff = lateDiff(figureDump(figures, 17), Files.readAllLines(made, StandardCharsets.UTF_8));
		check(diff.isEmpty(), "the figures of run time move as in HyperZebra:\n" + diff);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--handler", "shapeCheck");
		List<String> said = lines(hz.out);
		check(hz.code == 0 && said.size() == 3 && said.get(2).equals("shapes done"), "the shapes' script in HyperZebra: " + hz.out + hz.err);
		out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("drive.gd"), "--", "msg:shapeCheck");
		check(clean(out) && lines(out).containsAll(said), "the shapes' script says the same in Godot:\n" + out + "\nHyperZebra:\n" + hz.out);
	}

	/**
	 * What figures hold (attach3D, attachBone: 3D-MODELER-SPEC-ja.md §5, §19.6) is at the same place in Godot as in HyperZebra:
	 * a thing at a hand, a finger, the head or an animal's back, by two points of it, in figures of version 1 and 2 (one brought
	 * to its size at run time, its grip too), at rest and in clips, the figure turned and scaled, the thing moved and turned in
	 * the hand; one saved with the stack; put from hand to hand, let go; and as drawn (the skeleton's pose: drive.gd held:)
	 */
	static void held(Path work, String exe) throws Exception {
		String[][] figures = { // (recipe, the bones, the clips)
			{"figure/human", "rightHand leftHand head leftIndexDistal upperChest", "walk run wave idle swing"},
			{"figure/human@1", "rightHand leftHand head leftIndexDistal upperChest", "walk run wave idle swing"},
			{"figure/human@1 height 1.2, heads 4", "rightHand", "walk"},
			{"figure/dog", "spine head tail2", "walk sit"},
			{"figure/dog@1", "spine head tail2", "walk sit"},
			{"figure/bird@1", "head", "idle"}};
		StringBuilder b = new StringBuilder(String.join("\n", "on told what", "  put what && the worldPosition of model3D \"Tip\" && the worldPosition of model3D \"Side\"", "end told",
			"on holdIn who, clip, bones", "  repeat with i = 1 to the number of words of bones", "    attach3D model3D \"Sword\" to model3D who at word i of bones",
			"    put the attachBone of model3D \"Sword\" && the parent of model3D \"Sword\" && the position of model3D \"Sword\"",
			"    told who && \"rest\"", "    repeat with c = 1 to the number of words of clip", "      play animation (word c of clip) of model3D who looping",
			"      stop animation of model3D who", "      repeat with k = 0 to 2", "        set the animationTime of model3D who to k * 0.21",
			"        told who && word c of clip && k", "      end repeat", "    end repeat", "    set the animation of model3D who to empty", "  end repeat", "end holdIn",
			"on heldChecks n", "  told \"saved\"", "")).append('\n');
		for (int i = 0; i < figures.length; i++) {
			b.append("  create model3D \"F").append(i).append("\" from preset \"").append(figures[i][0]).append("\"\n")
				.append("  set the position of model3D \"F").append(i).append("\" to ").append(i).append(", 0.5, -1\n")
				.append("  set the rotation of model3D \"F").append(i).append("\" to 10, 70, 5\n  set the scale of model3D \"F").append(i).append("\" to 1.5, 1.5, 1.5\n")
				.append("  holdIn \"F").append(i).append("\", \"").append(figures[i][2]).append("\", \"").append(figures[i][1]).append("\"\n");
		}
		b.append(String.join("\n", "  create model3D \"Late\" from preset (\"figure/human height\" && n)", "  holdIn \"Late\", \"walk\", \"leftHand rightHand\"",
			"  create model3D \"Pup\" from preset (\"figure/dog size\" && n / 2)", "  holdIn \"Pup\", \"walk\", \"spine head\"",
			"  attach3D model3D \"Sword\" to model3D \"Late\" at \"rightHand\"",
			"  set the position of model3D \"Sword\" to 0.1, 0.2, -0.1", "  set the rotation of model3D \"Sword\" to 20, 30, 40", "  told \"moved\"",
			"  set the attachBone of model3D \"Sword\" to \"leftHand\"", "  told \"the other hand\"",
			"  set the worldPosition of model3D \"Sword\" to 1, 2, 3", "  told \"set\"",
			"  set the attachBone of model3D \"Sword\" to \"rightHand\"", "  attach3D model3D \"Sword\" to none",
			"  put \"[\" & the attachBone of model3D \"Sword\" & the parent of model3D \"Sword\" & \"]\"", "  told \"let go\"",
			"  attach3D model3D \"Sword\" to model3D \"F0\" at \"rightHand\"", "  set the animation of model3D \"F0\" to \"run\"", "  set the animationTime of model3D \"F0\" to 0.3",
			"  attach3D model3D \"Bag\" to model3D \"F1\" at \"leftHand\"", "  set the animation of model3D \"F1\" to \"walk\"", "  set the animationTime of model3D \"F1\" to 0.2",
			"  put \"held done\"", "end heldChecks", "on wrong what", "  if what is 1 then attach3D model3D \"Sword\" to model3D \"F0\" at \"wing\"",
			"  if what is 2 then attach3D model3D \"Sword\" to model3D \"Bag\" at \"head\"", "  if what is 3 then attach3D model3D \"F0\" to model3D \"F0\" at \"head\"", "end wrong"));
		String space = "\t\t<world3d><scene3d><node3d kind=\"model\" id=\"1\" name=\"Hero\" position=\"0,0,2\" recipe=\"" + Presets3D.recipe("figure/human", null).canonical()
			+ "\" animation=\"walk\" animationTime=\"0.25\"/><node3d kind=\"model\" id=\"2\" name=\"Sword\" parent=\"1\" attachBone=\"rightHand\" position=\"0,0.1,0\"/>"
			+ "<node3d kind=\"model\" id=\"3\" name=\"Tip\" parent=\"2\" position=\"0,1,0\"/><node3d kind=\"model\" id=\"4\" name=\"Side\" parent=\"2\" position=\"1,0,0\"/>"
			+ "<node3d kind=\"model\" id=\"5\" name=\"Bag\"/></scene3d></world3d>\n";
		Path st = work.resolve("Held.hzb");
		Files.createDirectories(st);
		Files.writeString(st.resolve("_stack.xml"), "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(b.toString()) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "Held", "2000", space) + "</stackfile>\n", StandardCharsets.UTF_8);
		Path pp = work.resolve("held-godot");
		GodotExport.Written w = GodotExport.export(st.toFile(), pp.toFile(), false);
		check(w.result.issues.stream().noneMatch(i -> i.what.contains("attachBone")), "the export has nothing to say of a held thing");
		String at = "put the worldPosition of model3D \"", drawn = at + "Sword\" && the worldPosition of model3D \"Tip\"", bag = at + "Bag\"";
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--script", "heldChecks 1.3", "--script", drawn, "--script", bag);
		List<String> want = lines(hz.out);
		check(hz.code == 0 && want.contains("held done") && want.size() > 100, "the held things in HyperZebra: " + hz.out + hz.err);
		run(work, exe, "--headless", "--path", pp.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("drive.gd"), "--", "msg:heldChecks 1.3", "held:Sword,Tip", "held:Bag");
		check(clean(out) && out.contains("DRIVE done"), "Godot holds things:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.startsWith("saved ")) continue;
			got.add(l.replaceFirst("^HELD ", ""));
		}
		StringBuilder diff = new StringBuilder(want.size() == got.size() ? "" : want.size() + " lines in HyperZebra, " + got.size() + " in Godot\n");
		for (int i = 0; i < Math.min(want.size(), got.size()); i++)
			if (!near(want.get(i), got.get(i), 0.001)) diff.append("HyperZebra ").append(want.get(i)).append(", Godot ").append(got.get(i)).append('\n');
		check(diff.length() == 0, "held at the same places in Godot as in HyperZebra:\n" + diff);
		// (what cannot be held says the same)
		for (int k = 1; k <= 3; k++) {
			hz = HzCliTest.hz(work, "run", st.toString(), "--script", "heldChecks 1.3", "--script", "wrong " + k);
			String told = hz.out + hz.err;
			String words = new String[] {"No such bone: wing. Use one of: hips, spine,", "attach3D attaches to a figure model3D (figure/human …)", "A node cannot be attached to itself or to what is in it"}[k - 1];
			out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("drive.gd"), "--", "msg:heldChecks 1.3", "msg:wrong " + k);
			check(told.contains(words) && out.contains(words), "the error of a wrong attach3D: HyperZebra " + told + "\nGodot:\n" + out);
		}
	}

	/** Lines whose do or send puts into a variable no line of the handler puts into, at every place such a variable is read */
	static final String[] LATE_TEXTS = {
		"on quad a, b, scale", "  repeat for each item p in \"a,b\"", "    do \"put\" && p && \"into q\"",
		"    put item 1 of q / scale & \",\" & item 2 of q && the number of items of q && q", "  end repeat",
		"  if q is b then put \"q is b\"", "  put w && q into z", "  put z", "end quad",
		// (read above the do: on the first round itself, then what the do gave it; and one a later line puts into)
		"on rounds", "  repeat with i = 1 to 2", "    put v && u", "    put \"put\" && i * 5 && \"into\" into t", "    do t && \"v\"", "    do t && \"u\"", "  end repeat",
		"  put v + u", "  put 1 into u", "  put v + u", "end rounds",
		// (what the interpreter reads sees it too: a value, a condition, a function's answer)
		"on looks n", "  do \"put\" && n && \"into q\"", "  put value(\"q + 1\")", "  if value(\"q\") is n then put \"the same\"", "  repeat while q < n + 2",
		"    do \"add 1 to q\"", "  end repeat", "  put q", "  put twice(n)", "end looks", "function twice n", "  do \"put\" && n * 2 && \"into q\"", "  return q", "end twice",
		"on sent", "  send \"put 7 into n\" to this card", "  put n", "end sent",
		"on textChecks", "  quad \"3,4,5\", \"6,8\", 2", "  rounds", "  looks 4", "  sent", "  put \"texts done\"", "end textChecks"};

	/** Made textures of every preset whose colours a script gives, those it gives a seed, a number and a choice, a preset or a list of parameters */
	static String[] lateNoise() {
		List<String> out = new ArrayList<>(List.of("on noises c, n, kind, look", "  put \"noise rock size 64, cracks 1, color1 150,140,190, color2 50,40,80, seed\" && n into t",
			"  put \"noise sand size 64, scale\" && n into t", "  put \"noise stripes size 32, direction\" && look into t", "  put \"noise\" && kind && \"seed 3\" into t",
			"  put \"noise leather\" && look into t", "  put \"dirt size 48, pebbles 1\" into kind", "  put \"scale 9, size 40\" into look",
			"  set the normalTexture of model3D 1 to t", "  put \"noise in the hall: \" & t"));
		for (String id : NoiseTexture.presets()) {
			StringBuilder b = new StringBuilder("  put \"noise ").append(id).append(" size 48");
			for (Recipe3D.Param p : NoiseTexture.kind(id).params) if (p.kind == Recipe3D.COLOUR) b.append(", ").append(p.name).append("\" && c & \"");
			out.add(b.append("\" into t").toString());
		}
		out.add("end noises");
		return out.toArray(new String[0]);
	}

	/**
	 * What scripts put together while they run (Starwell's rooms): a variable that first gets its value inside a do or a sent
	 * line, a figure's walk or run at a speed (play animation "run speed 3": Presets3D.Made.paces, of both versions' figures, of
	 * a size made at run time, and walked), and made textures (GodotNoise): the pictures the export made are HyperZebra's, in
	 * colours of run time within 3 of 255, and a seed or number not made is the nearest that is
	 */
	static void late(Path work, String exe) throws Exception {
		String[] figures = {"figure/human", "figure/human@1", "figure/human@1 height 1.2, heads 4", "figure/dog", "figure/dog@1", "figure/horse", "figure/bird",
			"figure/bird@1", "figure/fish", "figure/fish@1"};
		StringBuilder b = new StringBuilder(String.join("\n", LATE_TEXTS)).append('\n').append(String.join("\n", lateNoise())).append('\n')
			.append(String.join("\n", "on paced who, clip", "  play animation clip of model3D who looping",
				"  put clip && the animation of model3D who && the animationSpeed of model3D who && the animationLooping of model3D who", "  play animation clip of model3D who",
				"  put the animationLooping of model3D who", "  set the animationSpeed of model3D who to 1", "end paced", "on paceChecks n", ""));
		for (int i = 0; i < figures.length; i++) {
			b.append("  create model3D \"F").append(i).append("\" from preset \"").append(figures[i]).append("\"\n");
			for (String c : (figures[i].contains("fish") ? "swim speed 0.5" : figures[i].contains("bird") ? "walk speed 0.3" : "walk speed 1.4,Run  Speed 3,run speed -2.5").split(","))
				b.append("  paced \"F").append(i).append("\", \"").append(c).append("\"\n");
		}
		b.append(String.join("\n", "  create model3D \"Late\" from preset (\"figure/human height\" && n)", "  paced \"Late\", \"walk speed 2\"", "  paced \"Late\", \"run speed\" && n",
			"  create model3D \"Pup\" from preset (\"figure/dog size\" && n / 5)", "  paced \"Pup\", \"walk speed 1\"", "  paced \"Pup\", \"run speed 4\"",
			"  set the walkAnimation of model3D \"F0\" to \"walk\"", "  set the walkSpeed of model3D \"F0\" to 2.2", "  create model3D \"Floor\"", "  set the primitive of model3D \"Floor\" to \"plane 30,30\"", "  set the walkable of model3D \"Floor\" to true", "  walk3D model3D \"F0\" to 5,0,0", "  put the animationSpeed of model3D \"F0\"",
			"  create model3D \"House\" from preset \"building/house\" with \"windows 2, seed\" && n * 2", "  put the recipe of model3D \"House\" && the number of lines of the nodes of this card",
			"  put \"paces done\"", "end paceChecks", "on wrong what", "  if what is 1 then play animation \"wave speed 2\" of model3D \"F0\"",
			"  if what is 2 then play animation \"walk speed 1.2.3\" of model3D \"F0\"", "  if what is 3 then play animation \"hop\" of model3D \"F0\"", "end wrong"));
		Path st = work.resolve("Late.hzb");
		Files.createDirectories(st);
		Files.writeString(st.resolve("_stack.xml"), "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(b.toString()) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "Late", "2000", "") + "</stackfile>\n", StandardCharsets.UTF_8);
		Path pp = work.resolve("late-godot");
		GodotExport.Written w = GodotExport.export(st.toFile(), pp.toFile(), false);
		String told = String.valueOf(w.result.issues.stream().map(i -> i.where).filter(t -> t.startsWith("texture ")).toList());
		check(told.equals("[texture noise rock, texture noise sand]"), "the export tells of the textures that may be only near, and of no other: " + told);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--script", "textChecks", "--script", "paceChecks 1.5");
		List<String> want = lines(hz.out);
		check(hz.code == 0 && want.contains("texts done") && want.contains("paces done"), "the late checks in HyperZebra: " + hz.out + hz.err);
		run(work, exe, "--headless", "--path", pp.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("drive.gd"), "--", "msg:textChecks", "msg:paceChecks 1.5");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the late checks:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0))) continue;
			got.add(l);
		}
		StringBuilder diff = new StringBuilder(want.size() == got.size() ? "" : want.size() + " lines in HyperZebra, " + got.size() + " in Godot\n");
		for (int i = 0; i < Math.min(want.size(), got.size()); i++)
			if (!near(want.get(i), got.get(i), 0.0005)) diff.append("HyperZebra ").append(want.get(i)).append(", Godot ").append(got.get(i)).append('\n');
		check(diff.length() == 0, "what scripts make as they run, in Godot as in HyperZebra:\n" + diff + out);
		String[] wrong = {"Only a figure's walk or run has a speed: wave speed 2", "A speed is a number: walk speed 1.2.3", "No such animation: hop"};
		out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("drive.gd"), "--", "msg:paceChecks 1.5", "msg:wrong 1", "msg:wrong 2", "msg:wrong 3");
		for (int k = 1; k <= 3; k++) {
			hz = HzCliTest.hz(work, "run", st.toString(), "--script", "paceChecks 1.5", "--script", "wrong " + k);
			check((hz.out + hz.err).contains(wrong[k - 1]) && out.contains(wrong[k - 1]), "the error of a wrong speed: HyperZebra " + hz.out + hz.err + "\nGodot:\n" + out);
		}

		// (map, the text a script makes, the text whose picture it gets, how far a pixel may be)
		List<String[]> texts = new ArrayList<>();
		String rock = "noise rock size 64, cracks 1, color1 150,140,190, color2 50,40,80, seed ";
		texts.add(new String[] {"0", rock + "5", rock + "5", "0"});
		texts.add(new String[] {"1", rock + "5", rock + "5", "0"});
		texts.add(new String[] {"0", rock + "20", rock + "4", "0"}); // (a seed not made: one of the 16, its bumps with it)
		texts.add(new String[] {"1", rock + "20", rock + "4", "0"});
		texts.add(new String[] {"0", rock + "-3", rock + "13", "0"});
		texts.add(new String[] {"0", "noise sand size 64, scale 120", "noise sand size 64, scale 128", "0"});
		for (String d : new String[] {"vertical", "horizontal", "diagonal"}) texts.add(new String[] {"0", "noise stripes size 32, direction " + d, "noise stripes size 32, direction " + d, "0"});
		texts.add(new String[] {"0", "noise dirt size 48, pebbles 1, seed 3", "noise dirt size 48, pebbles 1 seed 3", "0"});
		texts.add(new String[] {"0", "noise leather scale 9, size 40", "noise leather scale 9, size 40", "0"});
		for (String id : NoiseTexture.presets()) {
			StringBuilder t = new StringBuilder("noise ").append(id).append(" size 48");
			int k = 0;
			for (Recipe3D.Param p : NoiseTexture.kind(id).params) if (p.kind == Recipe3D.COLOUR) t.append(", ").append(p.name).append(' ').append(new String[] {"250,20,90", "10,200,60", "70,90,240", "200,190,30"}[k++]);
			texts.add(new String[] {"0", t.toString(), t.toString(), "3"});
		}
		Path list = work.resolve("noise.txt"), made = work.resolve("noise-godot");
		Files.write(list, texts.stream().map(t -> t[0] + " " + t[1]).toList(), StandardCharsets.UTF_8);
		out = run(work, exe, "--headless", "--path", pp.toString(), "--script", tool("noise3d.gd"), "--", list.toString(), made.toString());
		check(clean(out) && out.contains("NOISE done"), "Godot gives the made textures:\n" + out);
		List<String> said = lines(out).stream().filter(l -> l.startsWith("NOISE ")).toList();
		for (int i = 0; i < texts.size(); i++) {
			String[] t = texts.get(i);
			Recipe3D asked = NoiseTexture.recipe(t[1].substring(6), null), of = NoiseTexture.recipe(t[2].substring(6), null);
			int size = NoiseTexture.picture(of).size;
			check(said.get(i).equals("NOISE " + size + " noise " + asked.canonical()), "a made texture's value: " + said.get(i) + ", HyperZebra noise " + asked.canonical());
			int[] px = NoiseTexture.pixels(of, Integer.parseInt(t[0]));
			byte[] g = Files.readAllBytes(Path.of(made + "." + i));
			int far = 0;
			for (int p = 0; p < px.length; p++) for (int c = 0; c < 3; c++) far = Math.max(far, Math.abs((px[p] >> 16 - 8 * c & 255) - (g[p * 3 + c] & 255)));
			check(g.length == px.length * 3 && far <= Integer.parseInt(t[3]), "the picture of " + t[1] + " (map " + t[0] + ") is " + far + " of 255 from HyperZebra's");
		}
	}

	/** Two lines the same but for their numbers, each within by */
	private static boolean near(String p, String q, double by) {
		String[] x = p.split("[ ,]+"), y = q.split("[ ,]+");
		if (x.length != y.length) return false;
		for (int k = 0; k < x.length; k++) {
			if (x[k].equals(y[k])) continue;
			try { if (!(Math.abs(Double.parseDouble(x[k]) - Double.parseDouble(y[k])) <= by)) return false; }
			catch (NumberFormatException e) { return false; }
		}
		return true;
	}

	static final String[] SCULPTED_VARIANTS = {
		"figure/human height 1.2, heads 4, hair ponytail, bottom skirt, glasses true",
		"figure/human style lowpoly, build 0.9, top jacket, hat cap",
		"figure/human sex female, hair long, bottom dress",
		"figure/human face anime, sex female, hair twintails, top sailor, bottom skirt, socks knee, style toon",
		"figure/human top blazer",
		"figure/human face anime, top hoodie, hair spiky, style toon",
		"figure/dog style lowpoly",
		"figure/deer size 1.4 seed 5",
		"figure/bird beak 0.8, beakcolor 200,40,40",
		"nature/tree kind pine, height 9 seed 3",
		"building/temple tiers 4",
		"vehicle/car body pickup, color blue",
		"vehicle/train kind bullet, cars 2"};

	/** Expressions that put a recipe together at run time, and recipes they may make: the same in Godot */
	static final String[] LATE_SCRIPT = {
		"(\"figure/human height\" && n & \", skin\" && n & \", haircolor\" && n & \", topcolor\" && n)",
		"(\"figure/dog size 0.55, style toon, fur\" && n & \", second\" && n)",
		"(\"nature/tree kind\" && n & \", seed\" && n)",
		"(\"nature/flower seed\" && n)",
		"(\"town/mailbox height\" && n)"};
	static final String[] LATE = {
		"figure/human height 1.55, skin 120,80,60, haircolor 200,170,90, topcolor 30,140,70",
		"figure/dog size 0.7, style toon, fur 70,96,74, second 150,200,140",
		"figure/dog size 0.55, fur 76,64,130, second 170,150,240 seed 9",
		"figure/bird beak 0.8, beakcolor 200,40,40 seed 4", // (two recipes of one shape, which they share)
		"figure/bird beak 0.8, beakcolor 200,40,40 seed 5",
		"nature/tree kind pine, height 4 seed 2",
		"nature/flower height 0.5 seed 5",
		"nature/bush size 2",
		"vehicle/car length 5, color white"};

	/**
	 * Where a baked shape brought to a recipe differs from the recipe's own, in two dumps: a place by more than 6 mm or 0.3 % of the thing, a
	 * normal by more than 0.15 (tiny triangles' go with the size), a colour by more than 3 of 255. A mesh of another count of
	 * vertices (the grid of a small animal is another) is compared by its bounds, within 3 % of its size.
	 */
	static String lateDiff(List<String> a, List<String> b) {
		StringBuilder out = new StringBuilder();
		String recipe = "";
		int bad = 0, i = 0, j = 0;
		while (i < a.size() && j < b.size() && bad < 8) {
			String p = a.get(i), q = b.get(j);
			if (p.startsWith("RECIPE ")) recipe = p.replaceAll("^RECIPE (\\S+).*", "$1");
			if (lateRun(p) && lateRun(q)) {
				int m = i, n = j;
				while (m < a.size() && lateRun(a.get(m))) m++;
				while (n < b.size() && lateRun(b.get(n))) n++;
				String d = "";
				int turned = Math.max(2, (m - i) / 100); // (the tip of a sail, where both its sides meet: either's normal; a square cut the other way)
				double[] z = lateBounds(a.subList(i, m));
				double by = Math.max(0.006, 0.003 * Math.max(z[3] - z[0], Math.max(z[4] - z[1], z[5] - z[2])));
				if (m - i == n - j) for (int k = 0; k < m - i && d.isEmpty(); k++) {
					String u = a.get(i + k), v = b.get(j + k);
					if (!lateSame(u, v, by) && !(turned-- > 0 && (u.startsWith("T ") || lateSame(noNormal(u), noNormal(v), by)))) d = cut(u) + ", Godot " + cut(v);
				}
				else {
					double[] x = lateBounds(a.subList(i, m)), y = lateBounds(b.subList(j, n));
					double size = Math.max(x[3] - x[0], Math.max(x[4] - x[1], x[5] - x[2]));
					for (int k = 0; k < 6; k++) if (!(Math.abs(x[k] - y[k]) <= 0.03 * size)) d = java.util.Arrays.toString(x) + ", Godot " + java.util.Arrays.toString(y);
				}
				if (!d.isEmpty()) { out.append(recipe).append(": HyperZebra ").append(d).append('\n'); bad++; }
				i = m; j = n;
				continue;
			}
			if (!p.startsWith("MESH ") && !lateSame(p, q, 0.006)) { out.append(recipe).append(": HyperZebra ").append(p).append(", Godot ").append(q).append('\n'); bad++; }
			i++; j++;
		}
		if (bad < 8 && (i < a.size() || j < b.size())) out.append("lines left: ").append(a.size() - i).append(" of HyperZebra's, ").append(b.size() - j).append(" of Godot's\n");
		return out.toString();
	}

	private static boolean lateRun(String l) { return l.startsWith("V ") || l.startsWith("T "); }

	private static String noNormal(String l) {
		String[] w = l.split(" ");
		return w[0].equals("V") ? "V " + w[1] + " " + w[2] + " " + w[3] + " 0.0 0.0 0.0 " + w[7] + " " + w[8] : l;
	}

	private static double[] lateBounds(List<String> run) {
		double[] b = {9e9, 9e9, 9e9, -9e9, -9e9, -9e9};
		for (String l : run) if (l.startsWith("V ")) for (int k = 0; k < 3; k++) {
			double v = Double.parseDouble(l.split(" ")[k + 1]);
			b[k] = Math.min(b[k], v);
			b[k + 3] = Math.max(b[k + 3], v);
		}
		return b;
	}

	private static boolean lateSame(String p, String q, double place) {
		if (p.equals(q)) return true;
		if (p.startsWith("LOOK ")) { p = p.replaceAll(" [0-9a-f]+ (?=\\d+\\.)", " "); q = q.replaceAll(" [0-9a-f]+ (?=\\d+\\.)", " "); } // (the hex is the r,g,b before it)
		String[] x = p.split("[ ,|=]"), y = q.split("[ ,|=]");
		if (x.length != y.length) return false;
		for (int k = 0; k < x.length; k++) {
			if (x[k].equals(y[k])) continue;
			try {
				double u = Double.parseDouble(x[k]), v = Double.parseDouble(y[k]);
				boolean vertex = p.startsWith("V ");
				double by = vertex && k > 6 ? Math.max(place, 0.02) : vertex && k > 3 ? 0.15 : !x[k].contains(".") ? 3 : place * Math.max(1, Math.abs(u));
				if (!(Math.abs(u - v) <= by)) return false;
			} catch (NumberFormatException e) { return false; }
		}
		return true;
	}

	/** What each figure does in HyperZebra, line by line as figures3d.gd writes what Godot's does */
	static List<String> figureDump(List<String> recipes, int step) {
		List<String> out = new ArrayList<>();
		for (String line : recipes) {
			Presets3D.Made m = Presets3D.made(Presets3D.recipe(line, null));
			GltfAnimation rig = m.rig;
			out.add("RECIPE " + line);
			List<String> looks = new ArrayList<>(List.of(m.ownLook));
			looks.addAll(m.slotLooks);
			for (String id : looks) {
				MaterialPresets3D.Look l = MaterialPresets3D.look(id);
				out.add("LOOK " + id + (l == null ? " none" : " " + Integer.toHexString(l.color & 0xffffff) + " " + f6(l.roughness) + " " + f6(l.metallic)));
			}
			out.add("HANDS " + (m.handPoses == null ? "" : String.join(",", m.handPoses)));
			for (int b = 0; b < m.bones.size(); b++) out.add("BONE " + m.bones.get(b) + " " + m.skeleton.parents.get(b));
			figurePose(out, "rest", m, -1, 0, -1, step);
			for (int c = 0; c < rig.clips.size(); c++) {
				GltfAnimation.Clip clip = rig.clips.get(c);
				out.add("CLIP " + clip.name + " " + f6(clip.duration));
				for (double part : new double[] {0, 0.37, 0.8}) figurePose(out, clip.name, m, c, (float)(clip.duration * part), -1, step);
			}
			for (int f = 0; f < m.morphs.size(); f++) figurePose(out, "face " + m.morphs.get(f), m, -1, 0, f, step == 1 ? 1 : 3);
		}
		return out;
	}

	static void figurePose(List<String> out, String label, Presets3D.Made m, int clip, float time, int face, int step) {
		out.add("POSE " + label);
		Render3DScene.Mesh posed = Presets3D.copy(m.mesh).posable();
		m.rig.pose(clip, time, posed, face < 0 ? null : (t, r, s, w) -> w[0][face] = 1);
		for (int v = 0; v < posed.vertexCount(); v += step)
			out.add("P " + f6(posed.positions[v * 3]) + " " + f6(posed.positions[v * 3 + 1]) + " " + f6(posed.positions[v * 3 + 2]));
	}

	/** Where two figure dumps differ (the first few): the words the same, a place within 0.3 mm a metre (Godot keeps weights in 16 bits) */
	static String figureDiff(List<String> a, List<String> b) {
		StringBuilder out = new StringBuilder();
		if (a.size() != b.size()) out.append(a.size()).append(" lines in HyperZebra, ").append(b.size()).append(" in Godot\n");
		String recipe = "", pose = "";
		int bad = 0;
		for (int i = 0; i < Math.min(a.size(), b.size()) && bad < 8; i++) {
			String p = a.get(i), q = b.get(i);
			if (p.startsWith("RECIPE ")) recipe = p;
			if (p.startsWith("POSE ")) pose = p;
			if (p.equals(q)) continue;
			boolean same = p.startsWith("P ") && q.startsWith("P ") || p.startsWith("CLIP ") && q.startsWith("CLIP ");
			String[] x = p.split(" "), y = q.split(" ");
			for (int k = 1; same && k < x.length; k++) {
				if (p.startsWith("CLIP ") && k == 1) { same = x[1].equals(y[1]); continue; }
				double u = Double.parseDouble(x[k]), v = Double.parseDouble(y[k]);
				same = Math.abs(u - v) <= 3e-4 * Math.max(1, Math.abs(u));
			}
			if (!same) { out.append(recipe).append(", ").append(pose).append(": HyperZebra ").append(cut(p)).append(", Godot ").append(cut(q)).append('\n'); bad++; }
		}
		return out.toString();
	}

	/** The 32 presets put in Godot last, with values other than their defaults (the defaults are checked with all the others) */
	static final String[] PRESET_VARIANTS = {
		"room/box width 4, depth 7, outside true, ceiling false, lamp false",
		"room/openings door north, windowwall north, windows 3, outside true",
		"room/openings door east, windowwall west, windows 5, windowwidth 2.5, doorwidth 6",
		"room/corridor shape l, ends true",
		"room/corridor shape t, ceiling false",
		"room/corridor shape cross, ends true, length 6, width 3",
		"room/stage shape round, height 0",
		"room/stage backdrop false, height 0",
		"room/dungeon rooms 12, size 60 seed 5",
		"ground/terrain colours false, resolution 20, height 30 seed 3",
		"ground/island resolution 32, flatradius 0 seed 9",
		"ground/heightmap base 1, width 10, depth 6",
		"ground/heightmap heights AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8gISIjJCUmJygpKissLS4vMDEyMzQ1Njc4OTo7PD0+P0BBQkNERUZHSElKS0xNTk9QUVJTVFVWV1hZWltcXV5fYGFiY2RlZmdoaWprbG1ub3BxcnN0dXZ3eHl6e3x9fn+AgYKDhIWGh4iJiouMjY6PkJGSk5SVlpeYmZqbnJ2en6ChoqOkpaanqKmqq6ytrq+wsbKztLW2t7i5uru8vb6/wMHCw8TFxsfIycrLzM3Oz9DR0tPU1dbX2Nna29zd3t/g4eLj5OXm5+jp6uvs7e7v8PHy8/T19vf4+fr7/P3+/w==, width 30, depth 30, height 5",
		"building/house roof hip, floors 3, windows 5, walls brick, roofcolor green",
		"building/house roof shed, width 5, depth 9, lamps false",
		"building/house roof flat, windows 0, floors 1",
		"building/tower sides 6, top spire",
		"building/tower sides 32, top dome, height 80",
		"building/shop awning yellow, width 10",
		"building/block buildings 9 seed 4",
		"building/castle towers 6, roofs false",
		"building/temple tiers 5",
		"vehicle/car body suv, color blue",
		"vehicle/car body pickup",
		"vehicle/car body sports, length 5",
		"vehicle/car body hatchback",
		"vehicle/car body wagon",
		"vehicle/train kind locomotive, cars 4",
		"vehicle/train kind bullet, cars 2",
		"vehicle/boat kind motor",
		"vehicle/boat kind rowing",
		"road/street path 0,0;20,0;20,20;0,30, lanes 3, pavement 0",
		"road/street path -10,0,0;0,2,5;10,0,0, lines false",
		"road/path path 0,0;5,1;8,8;3,12, corner 4",
		"road/rail path 0,0;30,0;60,30",
		"road/fence path 0,0;7,0;7,7, rails 1, spacing 1.5",
		"road/wall path 0,0;5,0;5,5;0,6",
		"road/river path 0,0;30,10;60,0, width 12",
		"road/network blocksx 2, blocksz 4, lanes 3",
		"town/district buildings houses seed 3",
		"town/district buildings offices, blocksx 2, blocksz 2, trees false seed 8",
		"town/district perblock 1, blocksx 1, blocksz 1 seed 2",
		"shape/extrude outline 0,0;1,0;1,1;0,1|0.25,0.25;0.75,0.25;0.75,0.75;0.25,0.75, depth 0.2, bevel 0.03",
		"shape/extrude outline 0,0;2,0;2,1;0,1|0.2,0.2;0.8,0.2;0.8,0.8;0.2,0.8|1.2,0.2;1.8,0.2;1.8,0.8;1.2,0.8|1.4,0.4;1.6,0.4;1.6,0.6;1.4,0.6, smooth false"};

	/** What Presets3D makes of each recipe, line by line as presets3d.gd writes what HZPresets3D makes */
	static List<String> presetDump(List<String> recipes) {
		List<String> out = new ArrayList<>();
		for (String line : recipes) {
			Recipe3D r = Presets3D.recipe(line, null);
			if (r == null) { out.add("NO RECIPE " + line); continue; }
			out.add("RECIPE " + r.canonical());
			Presets3D.Made m = Presets3D.made(r);
			out.add("MADE slots=" + String.join("|", m.slotLooks) + " material=" + Presets3D.materialFor(r) + " own=" + m.ownLook + " flat=" + m.flat
				+ " texture=" + (m.texture == null ? 0 : m.textureSize) + " heights=" + (m.heights == null ? 0 : m.heights.length) + " res=" + m.res
				+ " size=" + f6(m.size) + " rooms=" + (m.rooms == null ? -1 : m.rooms.size()));
			if (m.texture != null) {
				long h = 0;
				for (int p : m.texture) h = h * 31 + (p & 0xffffff);
				out.add("TEX " + h + " " + Integer.toHexString(m.texture[0] & 0xffffff) + " " + Integer.toHexString(m.texture[m.texture.length / 2 + 7] & 0xffffff));
			}
			if (m.heights != null) {
				StringBuilder b = new StringBuilder("H");
				for (float h : m.heights) b.append(' ').append(f6(h));
				out.add(b.toString());
			}
			if (m.rooms != null) for (float[] p : m.rooms) out.add("ROOM " + f6(p[0]) + " " + f6(p[1]) + " " + f6(p[2]));
			presetMesh(out, "model", m.mesh);
			for (Presets3D.Part p : m.parts) {
				out.add("PART " + p.key + "|" + p.name + "|" + p.number + "|" + p.under + "|" + f6(p.position[0]) + " " + f6(p.position[1]) + " " + f6(p.position[2])
					+ "|" + f6(p.rotation[0]) + " " + f6(p.rotation[1]) + " " + f6(p.rotation[2]) + "|" + p.material + "|" + p.hinge + "|" + f6(p.light)
					+ "|" + String.join(",", p.slotLooks) + "|" + (p.board == null ? "-" : f6(p.board[0]) + " " + f6(p.board[1]))
					+ "|" + (p.spinAxis == 0 ? "-" : String.valueOf(p.spinAxis))
					+ "|" + f6(p.hingeAxis[0]) + " " + f6(p.hingeAxis[1]) + " " + f6(p.hingeAxis[2]) + "|" + f6(p.hingeAngle));
				presetMesh(out, p.key, p.mesh);
			}
			out.add("END");
		}
		return out;
	}

	static void presetMesh(List<String> out, String label, Render3DScene.Mesh m) {
		if (m == null) { out.add("MESH " + label + " none"); return; }
		int vc = m.positions.length / 3, tc = m.indices.length / 3;
		out.add("MESH " + label + " v=" + vc + " t=" + tc);
		for (int i = 0; i < vc; i++)
			out.add("V " + f6(m.positions[i * 3]) + " " + f6(m.positions[i * 3 + 1]) + " " + f6(m.positions[i * 3 + 2]) + " " + f6(m.normals[i * 3]) + " "
				+ f6(m.normals[i * 3 + 1]) + " " + f6(m.normals[i * 3 + 2]) + " " + f6(m.uvs[i * 2]) + " " + f6(m.uvs[i * 2 + 1]));
		for (int t = 0; t < tc; t++)
			out.add("T " + m.indices[t * 3] + " " + m.indices[t * 3 + 1] + " " + m.indices[t * 3 + 2] + " " + m.triangleSlots[t]);
	}

	static String f6(float v) { return String.format(java.util.Locale.ROOT, "%.6f", v); }

	/**
	 * Where two preset dumps differ, recipe by recipe (the first few): the words the same, the numbers within 0.0001 (a vertex's
	 * normal within 0.001); empty when they agree
	 */
	static String presetDiff(List<String> a, List<String> b) {
		List<List<String>> x = presetBlocks(a), y = presetBlocks(b);
		StringBuilder out = new StringBuilder();
		if (x.size() != y.size()) out.append(x.size()).append(" recipes in HyperZebra, ").append(y.size()).append(" in Godot\n");
		int bad = 0;
		for (int k = 0; k < Math.min(x.size(), y.size()) && bad < 6; k++) {
			List<String> p = x.get(k), q = y.get(k);
			String why = p.size() != q.size() ? p.size() + " lines in HyperZebra, " + q.size() + " in Godot" : null;
			for (int i = 0; why == null && i < p.size(); i++)
				if (!presetSame(p.get(i), q.get(i))) why = "HyperZebra: " + cut(p.get(i)) + "\n    Godot:      " + cut(q.get(i));
			if (why != null) { out.append(cut(p.get(0))).append("\n    ").append(why).append('\n'); bad++; }
		}
		return out.toString();
	}

	static List<List<String>> presetBlocks(List<String> lines) {
		List<List<String>> out = new ArrayList<>();
		for (String l : lines) {
			if (l.startsWith("RECIPE ") || l.startsWith("NO RECIPE ") || out.isEmpty()) out.add(new ArrayList<>());
			out.get(out.size() - 1).add(l);
		}
		return out;
	}

	static boolean presetSame(String a, String b) {
		if (a.equals(b)) return true;
		String[] p = a.replace("|", " | ").trim().split(" +"), q = b.replace("|", " | ").trim().split(" +");
		if (p.length != q.length) return false;
		boolean vertex = a.startsWith("V ");
		for (int i = 0; i < p.length; i++) {
			if (p[i].equals(q[i])) continue;
			try {
				double d = Math.abs(Double.parseDouble(p[i]) - Double.parseDouble(q[i]));
				if (d > (vertex && i >= 4 && i <= 6 ? 1e-3 : 1e-4)) return false;
			} catch (NumberFormatException e) {
				return false;
			}
		}
		return true;
	}

	static String cut(String s) { return s.length() > 200 ? s.substring(0, 200) + "…" : s; }

	// ------------------------------------------------------------------------------------------------ G5: back into the stack

	/** The stack of the G5 checks: a title card (a button Start, a field Note), a stage card (a button Jump, a tile layer Ground of a 4×2 tileset) */
	static Path mergeStack(Path st) throws Exception {
		Files.createDirectories(st);
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(64, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) img.setRGB(x, y, 0xFF000000 | ((x / 16) * 60) << 16 | ((y / 16) * 120) << 8 | 0x40);
		javax.imageio.ImageIO.write(img, "png", st.resolve("tiles.png").toFile());
		String stackScript = String.join("\n", "on tileChecks", "  go card \"Stage\"",
			"  put the size of tileLayer2D \"Ground\" && the tileCount of tileLayer2D \"Ground\"",
			"  put the cells of tileLayer2D \"Ground\" into c", "  replace return with \"|\" in c", "  put c", "  put \"tiles done\"", "end tileChecks");
		String ground = "\t\t<sprites lastId=\"1\">\n\t\t\t<tilelayer id=\"1\" name=\"Ground\" tileset=\"1\" size=\"4,3\"><cells>\n1,2,0,0\n0,0,3,0\n5,6,7,8\n</cells></tilelayer>\n\t\t</sprites>\n";
		String title = navPart("button", 1, "Start", 20, 20, 120, 44, "on mouseUp\n  go next card\nend mouseUp")
			+ navPart("field", 2, "Note", 20, 60, 220, 90, "")
			+ "\t\t<content>\n\t\t\t<layer>card</layer>\n\t\t\t<id>2</id>\n\t\t\t<text>Made in HyperZebra</text>\n\t\t</content>\n";
		String stage = navPart("button", 3, "Jump", 300, 20, 400, 44, "on mouseUp\n  beep\nend mouseUp") + ground;
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>2</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(stackScript) + "</script>\n"
			+ "\t\t<tilesets2d>\n\t\t\t<tileset2d id=\"1\" name=\"Blocks\" picture=\"tiles\" tileSize=\"16,16\"></tileset2d>\n\t\t</tilesets2d>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "Title", "2000", title) + navLayer("card", 3002, "Stage", "2000", stage)
			+ "\t<media>\n\t\t<id>500</id>\n\t\t<type>ICON</type>\n\t\t<name>tiles</name>\n\t\t<file>tiles.png</file>\n\t</media>\n</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		return st;
	}

	/**
	 * A project changed in Godot put back into the stack it was exported from, which was changed too since (GODOT-INTEROP-SPEC-ja.md
	 * §9.1, §15 G5): in Godot a card's button moved and the scene saved by Godot itself (tests/data/godot/edit.gd), the button's
	 * .hts changed, tiles drawn on a tile layer (flipped ones, one past the layer's right edge, one erased); in the stack (its
	 * text form) a field's text and another button's script changed. The merge takes exactly those 3 from Godot and keeps the
	 * stack's 2; the tiles run the same in Godot (its runtime reads the TileMapLayer) as the merged stack in HyperZebra. Then a
	 * script changed on both sides is a conflict: nothing written until --take decides it. A second merge after Godot changes
	 * nothing more takes nothing; the stack exported again over the project writes over Godot's scenes without refusing.
	 */
	static void merge(Path work, String exe) throws Exception {
		Path st = mergeStack(work.resolve("Merge.hzb"));
		// the stack in its text form (as under git): the merge goes into it
		Path text = work.resolve("Merge-text");
		HzCliTest.Run u = HzCliTest.hz(work, "unpack", st.toString(), text.toString());
		check(u.code == 0, "unpacked: " + u.out + u.err);
		Path proj = work.resolve("merge-godot");
		GodotExport.Result ex = GodotExport.export(text.toFile(), proj.toFile(), false).result;
		check(Files.isRegularFile(proj.resolve("stack/tilesets/tileset-1.tres")) && read(proj.resolve("stack/cards/3002/card.tscn")).contains("[node name=\"Tiles\" type=\"TileMapLayer\" parent=\"Sprites/Ground\"]"),
			"the tile layer is a TileMapLayer of a TileSet in Godot: " + ex.tsv());
		check(read(proj.resolve(GodotExport.RECORD)).contains("\"objects\""), "the record has each object's digest");
		run(work, exe, "--headless", "--path", proj.toString(), "--import");

		// in Godot: the Start button moved, its script changed, tiles drawn (tile 2 flipped across, 4 turned, one past the right edge, 1 erased)
		Path editTool = proj.resolve("hz_edit_tool.gd");
		Files.copy(Path.of(tool("edit.gd")), editTool);
		String out = run(work, exe, "--headless", "--path", proj.toString(), "--script", "res://hz_edit_tool.gd", "--", "scene:res://stack/cards/3001/card.tscn", "move:Start:10,5");
		check(out.contains("EDITED"), "Godot saved the moved button:\n" + out);
		out = run(work, exe, "--headless", "--path", proj.toString(), "--script", "res://hz_edit_tool.gd", "--", "scene:res://stack/cards/3002/card.tscn",
			"tiles:Sprites/Ground/Tiles:0,0,-1,0/3,0,1,0,4096/1,1,3,0,24576/4,2,0,1");
		check(out.contains("EDITED"), "Godot saved the drawn tiles:\n" + out);
		Files.delete(editTool);
		Files.deleteIfExists(proj.resolve("hz_edit_tool.gd.uid"));
		Files.writeString(proj.resolve("stack/cards/3001/button-1.hts"), "on mouseUp\n  go card \"Stage\"\nend mouseUp\n");
		// in the stack: the Note's text, the Jump button's script
		Path note = text.resolve("cards/3001/field-2.txt"), jump = text.resolve("cards/3002/button-3.hts");
		check(Files.isRegularFile(note) && Files.isRegularFile(jump), "the text form's files: " + note + " " + jump);
		Files.writeString(note, "Changed in HyperZebra\n");
		Files.writeString(jump, "on mouseUp\n  put \"jump\"\nend mouseUp\n");
		java.util.LinkedHashMap<String, byte[]> stackSide = new StackFiles.Source(text.toFile()).textFiles();

		GodotReturn.Result g = GodotReturn.read(proj.toFile());
		GodotReturn.Merge m = GodotReturn.merge(g, proj.toFile(), text.toFile(), null);
		check(m.conflicts.isEmpty() && m.issues.isEmpty(), "no conflict: " + m.conflicts + " " + m.issues);
		check(m.fromGodot.equals(List.of("cards/3001/button-1.hts", "cards/3001/button-1.xml", "cards/3002/card.xml")), "the 3 changes from Godot: " + m.fromGodot + " " + g.edits);
		check(m.fromStack.equals(List.of("cards/3001/field-2.txt", "cards/3002/button-3.hts")), "the stack's 2 changes kept: " + m.fromStack);
		GodotReturn.writeInto(m, g.stackName);
		GodotReturn.taken(g, proj.toFile());
		java.util.LinkedHashMap<String, byte[]> merged = new StackFiles.Source(text.toFile()).textFiles();
		check(merged.keySet().equals(stackSide.keySet()), "the same files: " + merged.keySet());
		for (Map.Entry<String, byte[]> e : merged.entrySet()) {
			boolean godot = m.fromGodot.contains(e.getKey());
			byte[] want = godot ? g.text.get(e.getKey()) : stackSide.get(e.getKey());
			check(java.util.Arrays.equals(e.getValue(), want), e.getKey() + " is " + (godot ? "Godot's" : "the stack's") + ":\n" + new String(e.getValue(), StandardCharsets.UTF_8));
		}
		String b1 = read(text.resolve("cards/3001/button-1.xml")), c2 = read(text.resolve("cards/3002/card.xml"));
		check(b1.contains("<left>30</left>") && b1.contains("<top>25</top>") && b1.contains("<right>130</right>") && b1.contains("<bottom>49</bottom>"), "the moved rect: " + b1);
		check(c2.contains("size=\"5,3\"") && c2.contains("0,2,0,2147483650,0\n0,1610612740,3,0,0\n5,6,7,8,5\n"), "the drawn tiles: " + c2);
		check(read(text.resolve("cards/3001/button-1.hts")).contains("go card \"Stage\"") && read(jump).contains("put \"jump\"") && read(note).startsWith("Changed in HyperZebra"),
			"the scripts and the text");

		// the drawn tiles in Godot's runtime and in HyperZebra: the same
		HzCliTest.Run hz = HzCliTest.hz(work, "run", text.toString(), "--handler", "tileChecks");
		List<String> want = lines(hz.out);
		check(hz.code == 0 && want.contains("tiles done") && want.contains("5,3 9"), "the tiles in HyperZebra: " + hz.out + hz.err);
		out = run(work, exe, "--headless", "--path", proj.toString(), "--script", tool("drive.gd"), "--", "msg:tileChecks");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the tile checks:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0))) continue;
			got.add(l);
		}
		check(got.equals(want), "the same tiles in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", want));

		// nothing more changed in Godot: a second merge takes nothing
		GodotReturn.Merge again = GodotReturn.merge(GodotReturn.read(proj.toFile()), proj.toFile(), text.toFile(), null);
		check(again.conflicts.isEmpty() && again.fromGodot.isEmpty(), "a second merge takes nothing: " + again.fromGodot + again.conflicts);
		// the same script changed on both sides: a conflict, nothing written until it is decided
		Files.writeString(proj.resolve("stack/cards/3001/button-1.hts"), "on mouseUp\n  answer \"Godot\"\nend mouseUp\n");
		Path b1hts = text.resolve("cards/3001/button-1.hts");
		Files.writeString(b1hts, "on mouseUp\n  answer \"HyperZebra\"\nend mouseUp\n");
		HzCliTest.Run c = HzCliTest.hz(work, "godot", "import", proj.toString(), "--into", text.toString());
		check(c.code == 1 && c.err.contains("cards/3001/button-1.hts changed in Godot and in the stack") && read(b1hts).contains("HyperZebra"),
			"the conflict is listed and nothing written: " + c.out + c.err);
		c = HzCliTest.hz(work, "godot", "import", proj.toString(), "--into", text.toString(), "--take", "cards/3001/button-1.hts=godot");
		check(c.code == 0 && read(b1hts).contains("answer \"Godot\"") && c.out.contains("decided"), "--take decides it: " + c.out + c.err);
		// a generated script changed by hand in Godot: not taken, a copy kept, not written over by the next export (§9.1)
		Path b3gd = proj.resolve("stack/cards/3002/button-3.hz.gd");
		String made = read(b3gd), mine = made + "# changed by hand\n";
		Files.writeString(b3gd, mine);
		c = HzCliTest.hz(work, "godot", "import", proj.toString(), "--into", text.toString());
		check(c.code == 0 && c.out.contains("stack/cards/3002/button-3.hz.gd") && c.out.contains("changed by hand in Godot: not taken")
			&& read(jump).contains("put \"jump\""), "a generated script changed by hand is not taken: " + c.out + c.err);
		check(mine.equals(read(proj.resolve(GodotReturn.CONFLICTS + "stack/cards/3002/button-3.hz.gd"))), "a copy of it in hz/conflicts/");
		GodotExport.Written w0 = GodotExport.export(text.toFile(), proj.toFile(), false);
		check(w0.changedInGodot.equals(List.of("stack/cards/3002/button-3.hz.gd")) && w0.written == 0 && read(b3gd).equals(mine),
			"the next export does not write over it: " + w0.changedInGodot);
		Files.writeString(b3gd, made);
		// the stack exported again over the project: Godot's scenes are written over without being called changed in Godot
		GodotExport.Written w = GodotExport.export(text.toFile(), proj.toFile(), false);
		check(w.changedInGodot.isEmpty() && w.written > 0, "exported again after the merge: " + w.changedInGodot);
		sameStack(text.toFile(), GodotReturn.read(proj.toFile()), "the merged stack exported again");
		System.out.println("GodotInteropTest: Godot's changes (a moved button, its script, drawn tiles) merged into the changed stack; conflicts listed; a .hz.gd changed by hand kept");
	}

	/**
	 * The author's own Godot files in a project HyperZebra exported (預かり物, GODOT-INTEROP-SPEC-ja.md §9.3, G5): a script that
	 * extends the Start button's (put on it in Godot), a script of its own (put on the Note field), a shader, nothing of them
	 * HyperZebra's. Back as a stack they are in its godot/ as they were, with godotKept naming the objects they were on; exported
	 * again into an empty folder they are back in their places byte for byte, the Start button's on its node again (it extends
	 * the script HyperZebra makes for it), the other named on its node; the project loads in Godot and comes back the same.
	 */
	static void kept(Path work, String exe) throws Exception {
		Path st = mergeStack(work.resolve("Kept.hzb"));
		Path proj = work.resolve("kept-godot");
		GodotExport.export(st.toFile(), proj.toFile(), false);
		Map<String, String> mine = new TreeMap<>();
		mine.put("my/start_plus.gd", "extends \"res://stack/cards/3001/button-1.hz.gd\"\n## the author's own, on the Start button\n\n\nfunc author_note() -> String:\n\treturn \"kept\"\n");
		mine.put("my/helper.gd", "extends Node\n## a helper of the author's\n\n\nfunc twice(n: int) -> int:\n\treturn n * 2\n");
		mine.put("shaders/glow.gdshader", "shader_type canvas_item;\n\nvoid fragment() {\n\tCOLOR.rgb *= 1.2;\n}\n");
		for (Map.Entry<String, String> e : mine.entrySet()) {
			Files.createDirectories(proj.resolve(e.getKey()).getParent());
			Files.writeString(proj.resolve(e.getKey()), e.getValue());
		}
		run(work, exe, "--headless", "--path", proj.toString(), "--import");
		Path editTool = proj.resolve("hz_edit_tool.gd");
		Files.copy(Path.of(tool("edit.gd")), editTool);
		String out = run(work, exe, "--headless", "--path", proj.toString(), "--script", "res://hz_edit_tool.gd", "--", "scene:res://stack/cards/3001/card.tscn",
			"script:Start:res://my/start_plus.gd", "script:Note:res://my/helper.gd");
		check(out.contains("EDITED"), "Godot put the author's scripts on the nodes:\n" + out);
		Files.delete(editTool);
		Files.deleteIfExists(proj.resolve("hz_edit_tool.gd.uid"));
		check(Files.isRegularFile(proj.resolve("my/start_plus.gd.uid")), "Godot gave the author's script its uid");
		Map<String, byte[]> files = new TreeMap<>();
		try (java.util.stream.Stream<Path> w = Files.walk(proj.resolve("my"))) { for (Path f : (Iterable<Path>) w::iterator) if (Files.isRegularFile(f)) files.put(proj.relativize(f).toString().replace('\\', '/'), Files.readAllBytes(f)); }
		files.put("shaders/glow.gdshader", Files.readAllBytes(proj.resolve("shaders/glow.gdshader")));

		GodotReturn.Result r = GodotReturn.read(proj.toFile());
		for (Map.Entry<String, byte[]> e : files.entrySet())
			check(java.util.Arrays.equals(r.others.get(GodotKept.FOLDER + e.getKey()), e.getValue()), "kept in the stack as it is: " + e.getKey() + " " + r.others.keySet());
		for (String k : r.others.keySet()) check(!k.startsWith(GodotKept.FOLDER) || files.containsKey(k.substring(GodotKept.FOLDER.length())) || k.endsWith(".uid"),
			"only the author's files are kept: " + k);
		String xml = new String(r.xml, StandardCharsets.UTF_8);
		check(xml.contains("<file path=\"my/start_plus.gd\" node=\"card 3001 button 1\" nodePath=\"Start\"></file>")
			&& xml.contains("<file path=\"my/helper.gd\" node=\"card 3001 field 2\" nodePath=\"Note\"></file>"), "godotKept names the nodes: " + r.edits);
		Path back = work.resolve("Kept back.hzb");
		GodotReturn.write(r, back.toFile(), false);
		// HyperZebra opens it and runs it (it knows nothing of the kept files)
		HzCliTest.Run hz = HzCliTest.hz(work, "run", back.toString(), "--script", "put the number of cards");
		check(hz.code == 0 && hz.out.contains("2"), "HyperZebra runs the stack that keeps Godot files: " + hz.out + hz.err);

		Path proj2 = work.resolve("kept-godot-2");
		GodotExport.Result again = GodotExport.export(back.toFile(), proj2.toFile(), false).result;
		for (Map.Entry<String, byte[]> e : files.entrySet())
			check(java.util.Arrays.equals(Files.readAllBytes(proj2.resolve(e.getKey())), e.getValue()), "back in its place as it was: " + e.getKey());
		String card = read(proj2.resolve("stack/cards/3001/card.tscn"));
		check(card.matches("(?s).*\\[ext_resource type=\"Script\" uid=\"uid://[a-z0-9]+\" path=\"res://my/start_plus.gd\" id=\"[^\"]+\"\\].*")
			&& nodeSection(card, "Start").contains("\nscript = ExtResource(\"" + extId(card, "res://my/start_plus.gd") + "\")\n"),
			"the Start button's script is the author's again:\n" + card);
		check(nodeSection(card, "Note").contains("\nmetadata/godot_script = \"res://my/helper.gd\"\n")
			&& again.tsv().contains("my/helper.gd is back in its place but not on the node (it extends Node"), "the Note field names the script it cannot have: " + again.tsv());
		out = run(work, exe, "--headless", "--path", proj2.toString(), "--import");
		check(clean(out), "Godot imports the project with the kept files:\n" + out);
		out = run(work, exe, "--headless", "--path", proj2.toString(), "--script", tool("loadall.gd"));
		check(clean(out) && out.contains("LOADALL") && !out.contains("NOT "), "every script and scene loads, the author's too:\n" + out);
		sameStack(back.toFile(), GodotReturn.read(proj2.toFile()), "the stack with kept files, exported again");
		System.out.println("GodotInteropTest: the author's Godot files kept in the stack and put back (" + files.size() + " files, a script on its node again)");
	}

	/**
	 * A scene's sprites as godot-demo-projects has them (GODOT-INTEROP-SPEC-ja.md §9.2): a WebP picture, an AnimatedSprite2D
	 * whose frames are regions of one picture (AtlasTexture) showing frame 1 of "fly", a ColorRect over the whole screen drawn
	 * first and a HUD Label in a CanvasLayer before them in the tree. The sprites are made with their pictures, and the sprite
	 * layer is over the ColorRect (it hid them all) and under the HUD.
	 */
	static void sceneSprites(Path work) throws Exception {
		Path proj = work.resolve("sprites");
		Files.createDirectories(proj);
		Files.copy(root.resolve("tests/data/engine-f3/lossless.webp"), proj.resolve("coin.webp"));
		Files.copy(root.resolve("tests/data/godot/made/art/tiles.png"), proj.resolve("tiles.png"));
		Files.writeString(proj.resolve("project.godot"), "config_version=5\n\n[application]\n\nconfig/name=\"Sprites\"\nrun/main_scene=\"res://stage.tscn\"\n\n"
			+ "[display]\n\nwindow/size/viewport_width=320\nwindow/size/viewport_height=180\n");
		String atlas = "[sub_resource type=\"AtlasTexture\" id=\"A%d\"]\natlas = ExtResource(\"2_t\")\nregion = Rect2(%d, 0, 16, 16)\n\n";
		Files.writeString(proj.resolve("stage.tscn"), "[gd_scene load_steps=6 format=3]\n\n"
			+ "[ext_resource type=\"Texture2D\" path=\"res://coin.webp\" id=\"1_c\"]\n[ext_resource type=\"Texture2D\" path=\"res://tiles.png\" id=\"2_t\"]\n\n"
			+ String.format(atlas, 0, 0) + String.format(atlas, 1, 16)
			+ "[sub_resource type=\"SpriteFrames\" id=\"F\"]\nanimations = [{\n\"frames\": [{\n\"duration\": 1.0,\n\"texture\": SubResource(\"A0\")\n}],\n\"loop\": true,\n"
			+ "\"name\": &\"default\",\n\"speed\": 5.0\n}, {\n\"frames\": [{\n\"duration\": 1.0,\n\"texture\": SubResource(\"A0\")\n}, {\n\"duration\": 1.0,\n"
			+ "\"texture\": SubResource(\"A1\")\n}],\n\"loop\": true,\n\"name\": &\"fly\",\n\"speed\": 5.0\n}]\n\n"
			+ "[node name=\"Stage\" type=\"Node2D\"]\n\n"
			+ "[node name=\"Sky\" type=\"ColorRect\" parent=\".\"]\noffset_right = 320.0\noffset_bottom = 180.0\ncolor = Color(0.2, 0.4, 0.8, 1)\n\n"
			+ "[node name=\"HUD\" type=\"CanvasLayer\" parent=\".\"]\n\n"
			+ "[node name=\"Score\" type=\"Label\" parent=\"HUD\"]\noffset_right = 100.0\noffset_bottom = 20.0\ntext = \"Score: 0\"\n\n"
			+ "[node name=\"Coin\" type=\"Sprite2D\" parent=\".\"]\nposition = Vector2(100, 90)\ntexture = ExtResource(\"1_c\")\n\n"
			+ "[node name=\"Bird\" type=\"AnimatedSprite2D\" parent=\".\"]\nposition = Vector2(200, 60)\nsprite_frames = SubResource(\"F\")\nanimation = &\"fly\"\nframe = 1\n");
		Path stack = work.resolve("Sprites.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "MIT");
		check(r.code == HzCli.OK && !r.out.contains("does not read here") && !r.out.contains("no picture"), "the scene's sprites made: " + r.out + r.err);
		Map<String, byte[]> zip = new TreeMap<>();
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) {
			for (java.util.zip.ZipEntry e : java.util.Collections.list(z.entries())) if (!e.isDirectory()) zip.put(e.getName(), z.getInputStream(e).readAllBytes());
		}
		String xml = new String(zip.get("_stack.xml"), StandardCharsets.UTF_8);
		java.util.regex.Matcher coin = java.util.regex.Pattern.compile("<sprite id=\"\\d+\" name=\"Coin\"[^>]*icon=\"(\\d+)\"").matcher(xml);
		java.util.regex.Matcher bird = java.util.regex.Pattern.compile("<sprite id=\"\\d+\" name=\"Bird\"[^>]*icon=\"(\\d+)\"").matcher(xml);
		check(coin.find() && zip.containsKey("ICON_" + coin.group(1) + ".png") && bird.find() && !bird.group(1).equals(coin.group(1)), "the WebP sprite and the animated one have pictures:\n" + xml);
		java.awt.image.BufferedImage shown = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(zip.get("ICON_" + bird.group(1) + ".png")));
		java.awt.image.BufferedImage frame = javax.imageio.ImageIO.read(proj.resolve("tiles.png").toFile()).getSubimage(16, 0, 16, 16);
		boolean same = shown.getWidth() == 16 && shown.getHeight() == 16;
		for (int y = 0; same && y < 16; y++) for (int x = 0; x < 16; x++) if (shown.getRGB(x, y) != frame.getRGB(x, y)) { same = false; break; }
		check(same, "the animated sprite shows frame 1 of fly: the region at 16,0 of tiles.png");
		check(xml.contains("<sprites layer=\"1\"") && xml.contains("name=\"Sky\"") && xml.contains("<name>Score</name>"),
			"the sprite layer over the ColorRect (the first part), under the HUD's Label:\n" + xml);
		System.out.println("GodotInteropTest: a scene's WebP sprite and AtlasTexture frames, the sprite layer over its background ColorRect");
	}

	/**
	 * A project's 3D scene among 2D ones (the 140 demos, 2026-12-11): the scenes an exported variable and an autoload's own
	 * scene change go to are cards; the clear colour is not a rectangle over the 3D card (its background's part would hide the
	 * 3D) but each 2D card's own, under its parts; the 3D card's sky is the environment's procedural sky; a torus, a prism, a
	 * cone and a CSG polygon are presets' recipes; Label3D and Sprite3D are a field and a button in the 3D space
	 */
	static void scene3DCards(Path work) throws Exception {
		Path proj = work.resolve("spaces");
		Files.createDirectories(proj);
		java.awt.image.BufferedImage dot = new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) dot.setRGB(x, y, 0xffff0000);
		javax.imageio.ImageIO.write(dot, "png", proj.resolve("dot.png").toFile());
		Files.writeString(proj.resolve("project.godot"), "config_version=5\n\n[application]\n\nconfig/name=\"Spaces\"\nrun/main_scene=\"res://menu.tscn\"\n\n"
			+ "[autoload]\n\nglobal=\"*res://global.gd\"\n\n[display]\n\nwindow/size/viewport_width=320\nwindow/size/viewport_height=180\n");
		Files.writeString(proj.resolve("menu.gd"), "extends Button\n\n@export_file var scene_to_change_to: String = \"\"\n\nfunc _pressed():\n\tget_tree().change_scene_to_file(scene_to_change_to)\n");
		Files.writeString(proj.resolve("global.gd"), "extends Node\n\nfunc goto_scene(path: String) -> void:\n\tvar packed: PackedScene = ResourceLoader.load(path)\n"
			+ "\tvar scene := packed.instantiate()\n\tget_tree().root.add_child(scene)\n\tget_tree().current_scene = scene\n");
		Files.writeString(proj.resolve("world.gd"), "extends Node3D\n\nfunc _on_done() -> void:\n\tglobal.goto_scene(\"res://end.tscn\")\n");
		Files.writeString(proj.resolve("menu.tscn"), "[gd_scene load_steps=2 format=3]\n\n[ext_resource type=\"Script\" path=\"res://menu.gd\" id=\"1_m\"]\n\n"
			+ "[node name=\"Menu\" type=\"Control\"]\n\n[node name=\"Play\" type=\"Button\" parent=\".\"]\noffset_right = 80.0\noffset_bottom = 30.0\ntext = \"Play\"\n"
			+ "script = ExtResource(\"1_m\")\nscene_to_change_to = \"res://world.tscn\"\n");
		Files.writeString(proj.resolve("end.tscn"), "[gd_scene load_steps=2 format=3]\n\n"
			+ "[sub_resource type=\"LabelSettings\" id=\"L\"]\nfont_size = 22\noutline_size = 6\noutline_color = Color(1, 0, 0, 1)\n\n"
			+ "[node name=\"End\" type=\"Control\"]\n\n"
			+ "[node name=\"Over\" type=\"Label\" parent=\".\"]\noffset_right = 80.0\noffset_bottom = 30.0\n"
			+ "theme_override_colors/font_outline_color = Color(0, 0, 1, 1)\ntheme_override_constants/outline_size = 4\ntext = \"The end\"\n\n"
			+ "[node name=\"Sign\" type=\"Label\" parent=\".\"]\noffset_top = 40.0\noffset_right = 120.0\noffset_bottom = 80.0\n"
			+ "label_settings = SubResource(\"L\")\ntext = \"Thanks\"\n");
		Files.writeString(proj.resolve("world.tscn"), "[gd_scene load_steps=9 format=3]\n\n"
			+ "[ext_resource type=\"Script\" path=\"res://world.gd\" id=\"1_w\"]\n[ext_resource type=\"Texture2D\" path=\"res://dot.png\" id=\"2_d\"]\n\n"
			+ "[sub_resource type=\"ProceduralSkyMaterial\" id=\"S\"]\nsky_top_color = Color(0.2, 0.4, 0.8, 1)\nsky_horizon_color = Color(0.8, 0.8, 0.6, 1)\n\n"
			+ "[sub_resource type=\"Sky\" id=\"K\"]\nsky_material = SubResource(\"S\")\n\n"
			+ "[sub_resource type=\"Environment\" id=\"E\"]\nbackground_mode = 2\nsky = SubResource(\"K\")\n\n"
			+ "[sub_resource type=\"TorusMesh\" id=\"T\"]\n\n[sub_resource type=\"PrismMesh\" id=\"P\"]\nsize = Vector3(2, 1, 0.5)\n\n"
			+ "[sub_resource type=\"CylinderMesh\" id=\"C\"]\ntop_radius = 0.0\n\n"
			+ "[node name=\"World\" type=\"Node3D\"]\nscript = ExtResource(\"1_w\")\n\n"
			+ "[node name=\"WorldEnvironment\" type=\"WorldEnvironment\" parent=\".\"]\nenvironment = SubResource(\"E\")\n\n"
			+ "[node name=\"Camera3D\" type=\"Camera3D\" parent=\".\"]\ntransform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 6)\n\n"
			+ "[node name=\"Ring\" type=\"MeshInstance3D\" parent=\".\"]\nmesh = SubResource(\"T\")\n\n"
			+ "[node name=\"Roof\" type=\"MeshInstance3D\" parent=\".\"]\ntransform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 3, 0, 0)\nmesh = SubResource(\"P\")\n\n"
			+ "[node name=\"Cone\" type=\"MeshInstance3D\" parent=\".\"]\ntransform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, -3, 0, 0)\nmesh = SubResource(\"C\")\n\n"
			+ "[node name=\"Step\" type=\"CSGPolygon3D\" parent=\".\"]\npolygon = PackedVector2Array(0, 0, 1, 0, 1, 1)\ndepth = 0.5\n\n"
			+ "[node name=\"Group\" type=\"Node3D\" parent=\".\"]\ntransform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 2, 0)\n\n"
			+ "[node name=\"Hello\" type=\"Label3D\" parent=\"Group\"]\npixel_size = 0.01\nbillboard = 1\ntext = \"Hello\"\n\n"
			+ "[node name=\"Plain\" type=\"Label3D\" parent=\".\"]\ntransform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, -2, 0)\noutline_size = 0\ntext = \"Plain\"\n\n"
			+ "[node name=\"Dot\" type=\"Sprite3D\" parent=\"Group\"]\ntransform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 1, 0, 0)\ntexture = ExtResource(\"2_d\")\n");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), "--list");
		check(r.code == HzCli.OK && r.out.contains("scene\tworld.tscn\tcard \"World\"\tchange_scene_to_file in menu.gd (its scene_to_change_to in menu.tscn)")
			&& r.out.contains("scene\tend.tscn\tcard \"End\"\tan autoload's scene change in world.gd"), "the exported variable's and the autoload's scenes are cards:\n" + r.out + r.err);
		Path stack = work.resolve("Spaces.hzb");
		r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "MIT");
		check(r.code == HzCli.OK && r.out.contains("world.tscn → 3 Label3D and Sprite3D as fields and buttons in the 3D space") && !r.out.contains("not taken in"),
			"the 3D scene's labels, sprites and shapes taken in: " + r.out + r.err);
		String xml;
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) { xml = new String(z.getInputStream(z.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8); }
		java.util.regex.Matcher bg = java.util.regex.Pattern.compile("<background>.*?</background>", java.util.regex.Pattern.DOTALL).matcher(xml);
		check(bg.find() && !bg.group().contains("Clear Color"), "no rectangle of the clear colour over the 3D card's background:\n" + xml);
		List<String> cards = new ArrayList<>();
		java.util.regex.Matcher cm = java.util.regex.Pattern.compile("<card>.*?</card>", java.util.regex.Pattern.DOTALL).matcher(xml);
		while (cm.find()) cards.add(cm.group());
		check(cards.size() == 3, "three cards:\n" + xml);
		String ground = "<shape id=\"\\d+\" name=\"Clear Color\" kind=\"rectangle\" x=\"0\" y=\"0\" width=\"320\" height=\"180\"[^>]*fill=\"#FF4D4D4D\"[^>]*layer=\"0\"";
		check(java.util.regex.Pattern.compile(ground).matcher(cards.get(0)).find() && java.util.regex.Pattern.compile(ground).matcher(cards.get(2)).find()
			&& !cards.get(1).contains("Clear Color"), "the 2D cards have the clear colour under their parts, the 3D card none:\n" + xml);
		String w = cards.get(1);
		check(w.contains("sky3d=\"gradient@1 top 51,102,204, horizon 204,204,153, bottom 51,43,34") && w.contains("background=\"#FFCCCC99\""),
			"the procedural sky's colours as the space's gradient sky, its horizon the sky colour:\n" + w);
		check(w.contains("name=\"Ring\"") && w.contains("recipe=\"shape/torus@1 radius 0.75, thickness 0.5,")
			&& w.contains("recipe=\"shape/extrude@1 outline -1,-0.5;1,-0.5;0,0.5, depth 0.5,")
			&& w.contains("recipe=\"shape/cone@1 radius 0.5, topradius 0, height 2,")
			&& java.util.regex.Pattern.compile("name=\"Step\" position=\"0,0,-0.25\"[^>]*recipe=\"shape/extrude@1 outline 0,0;1,0;1,1, depth 0.5,").matcher(w).find(),
			"the torus, prism, cone and CSG polygon as presets' recipes (the polygon from its node back along -Z):\n" + w);
		// (the field's centre 4 pixels under its text's: room under the text for the outline)
		check(java.util.regex.Pattern.compile("<name>Hello</name>.*?<place3d position=\"0,1.96,0\" rotation=\"0,0,0,1\" billboard=\"true\">", java.util.regex.Pattern.DOTALL).matcher(w).find()
			&& java.util.regex.Pattern.compile("<place3d position=\"1,2,0\" rotation=\"0,0,0,1\">").matcher(w).find() && w.contains(">Hello<"),
			"the Label3D a field and the Sprite3D a button in the space, where their nodes are, the label turned to the camera:\n" + w);
		// the outlines round the letters: Label3D's (12 by default, black: half that past the letters), none at outline_size 0;
		// a Label's theme override and a LabelSettings' (its font size too)
		check(java.util.regex.Pattern.compile("<textOutlineWidth>6</textOutlineWidth>\\s*<name>Hello</name>").matcher(w).find()
			&& java.util.regex.Pattern.compile("</bgColor>\\s*<name>Plain</name>").matcher(w).find() && !w.contains("<textOutlineColor>"),
			"Label3D's outline as the field's, none at 0:\n" + w);
		String end = cards.get(2);
		check(java.util.regex.Pattern.compile("<textOutlineWidth>2</textOutlineWidth>\\s*<textOutlineColor>#FF0000FF</textOutlineColor>\\s*<name>Over</name>").matcher(end).find()
			&& java.util.regex.Pattern.compile("<textSize>22</textSize>.*?<textOutlineWidth>3</textOutlineWidth>\\s*<textOutlineColor>#FFFF0000</textOutlineColor>\\s*<name>Sign</name>",
				java.util.regex.Pattern.DOTALL).matcher(end).find(), "a Label's outline and a LabelSettings' as the fields':\n" + end);
		System.out.println("GodotInteropTest: a 3D scene among 2D ones: its sky, no clear colour over it, presets for the torus, prism, cone and CSG polygon, Label3D and Sprite3D as parts in the space (their outlines), Labels' outlines, cards from an exported variable and an autoload");
	}

	/** Where Godot puts a cell's centre (EngineMaps2D.godotCentre) for every tile shape, layout and axis: as Godot 4.7 said (tests/data/godot/map-to-local.txt) */
	static void mapToLocal() throws Exception {
		int[][] cells = {{0, 0}, {1, 0}, {0, 1}, {1, 1}, {-1, 2}, {3, -2}, {2, 5}, {-3, -1}};
		int lines = 0;
		for (String line : Files.readAllLines(root.resolve("tests/data/godot/map-to-local.txt"))) {
			if (line.isBlank() || line.startsWith("#")) continue;
			String[] f = line.trim().split(" ");
			int shape = Integer.parseInt(f[0]), layout = Integer.parseInt(f[1]), axis = Integer.parseInt(f[2]);
			for (int i = 0; i < cells.length; i++) {
				String[] xy = f[3 + i].split(",");
				double[] c = EngineMaps2D.godotCentre(shape, layout, axis, 128, 64, cells[i][0], cells[i][1]);
				check(Math.abs(c[0] - Double.parseDouble(xy[0])) < 1e-9 && Math.abs(c[1] - Double.parseDouble(xy[1])) < 1e-9,
					"shape " + shape + " layout " + layout + " axis " + axis + " cell " + cells[i][0] + "," + cells[i][1] + ": Godot " + f[3 + i] + ", here " + c[0] + "," + c[1]);
			}
			lines++;
		}
		check(lines == 48, "all 4 shapes × 6 layouts × 2 axes: " + lines);
		System.out.println("GodotInteropTest: cell centres of every Godot tile shape, layout and axis as Godot puts them");
	}

	/**
	 * A scene's isometric map, textured polygon, tinted sprite and scaled parent as Godot draws them (§9.2): the map a picture
	 * layer where Godot shows it (its cells' centres, a tile's texture_origin, an alternative's flip); a sprite before the map
	 * under it; the polygon's texture by its uv; a child scaled by its parent; the cards' ground the project's clear colour
	 */
	static void sceneMaps(Path work) throws Exception {
		Path proj = work.resolve("maps");
		Files.createDirectories(proj);
		Files.copy(root.resolve("tests/data/godot/made/art/tiles.png"), proj.resolve("tiles.png"));
		Files.writeString(proj.resolve("project.godot"), "config_version=5\n\n[application]\n\nconfig/name=\"Maps\"\nrun/main_scene=\"res://stage.tscn\"\n\n"
			+ "[display]\n\nwindow/size/viewport_width=320\nwindow/size/viewport_height=180\n\n[rendering]\n\nenvironment/defaults/default_clear_color=Color(0.2, 0.4, 0.6, 1)\n");
		// cells (0,0) tile 0:0; (1,0) tile 1:0 flipped (alternative 1); (0,1) tile 1:0
		StringBuilder data = new StringBuilder("0, 0");
		for (int[] c : new int[][] {{0, 0, 0, 0, 0, 0}, {1, 0, 0, 1, 0, 1}, {0, 1, 0, 1, 0, 0}}) for (int v : c) data.append(", ").append(v & 255).append(", ").append(v >> 8 & 255);
		Files.writeString(proj.resolve("stage.tscn"), "[gd_scene load_steps=4 format=3]\n\n"
			+ "[ext_resource type=\"Texture2D\" path=\"res://tiles.png\" id=\"2_t\"]\n\n"
			+ "[sub_resource type=\"TileSetAtlasSource\" id=\"S\"]\ntexture = ExtResource(\"2_t\")\ntexture_region_size = Vector2i(16, 16)\n"
			+ "0:0/0 = 0\n0:0/0/texture_origin = Vector2i(0, 4)\n1:0/0 = 0\n1:0/1 = 1\n1:0/1/flip_h = true\n\n"
			+ "[sub_resource type=\"TileSet\" id=\"T\"]\ntile_shape = 1\ntile_layout = 5\ntile_size = Vector2i(32, 16)\nsources/0 = SubResource(\"S\")\n\n"
			+ "[node name=\"Stage\" type=\"Node2D\"]\n\n"
			+ "[node name=\"Glow\" type=\"Sprite2D\" parent=\".\"]\nmodulate = Color(0.5, 0.5, 0.5, 1)\nposition = Vector2(40, 40)\ntexture = ExtResource(\"2_t\")\n\n"
			+ "[node name=\"World\" type=\"Node2D\" parent=\".\"]\nposition = Vector2(100, 50)\n\n"
			+ "[node name=\"Ground\" type=\"TileMapLayer\" parent=\"World\"]\ntile_map_data = PackedByteArray(" + data + ")\ntile_set = SubResource(\"T\")\n\n"
			+ "[node name=\"Hero\" type=\"Sprite2D\" parent=\".\"]\nposition = Vector2(60, 60)\ntexture = ExtResource(\"2_t\")\n\n"
			+ "[node name=\"Rug\" type=\"Polygon2D\" parent=\".\"]\nposition = Vector2(10, 120)\ntexture_filter = 1\ntexture = ExtResource(\"2_t\")\n"
			+ "polygon = PackedVector2Array(0, 0, 16, 0, 16, 16, 0, 16)\nuv = PackedVector2Array(16, 0, 32, 0, 32, 16, 16, 16)\n\n"
			+ "[node name=\"Small\" type=\"Node2D\" parent=\".\"]\nposition = Vector2(200, 100)\nscale = Vector2(0.5, 0.5)\n\n"
			+ "[node name=\"Mat\" type=\"Polygon2D\" parent=\"Small\"]\nposition = Vector2(20, 0)\ncolor = Color(1, 0, 0, 1)\npolygon = PackedVector2Array(0, 0, 40, 0, 40, 20, 0, 20)\n");
		Path stack = work.resolve("Maps.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "MIT");
		check(r.code == HzCli.OK && r.out.contains("drawn as picture layers: an isometric map"), "the isometric map drawn: " + r.out + r.err);
		Map<String, byte[]> zip = new TreeMap<>();
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) {
			for (java.util.zip.ZipEntry e : java.util.Collections.list(z.entries())) if (!e.isDirectory()) zip.put(e.getName(), z.getInputStream(e).readAllBytes());
		}
		String xml = new String(zip.get("_stack.xml"), StandardCharsets.UTF_8);
		java.awt.image.BufferedImage tiles = javax.imageio.ImageIO.read(proj.resolve("tiles.png").toFile());
		// the map: centres (16,8) (32,16) (0,16) + World (100,50); 16×16 tiles centred there, tile 0:0 4 higher: from 92,46, 48×28
		java.util.regex.Matcher pl = java.util.regex.Pattern.compile("<picturelayer id=\"\\d+\" name=\"Ground\" picture=\"(\\d+)\" origin=\"92,46\" depth=\"([-0-9.]+)\">").matcher(xml);
		check(pl.find() && zip.containsKey("ICON_" + pl.group(1) + ".png"), "the map a picture layer at 92,46 with its turn's depth:\n" + xml);
		double mapDepth = Double.parseDouble(pl.group(2));
		java.awt.image.BufferedImage map = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(zip.get("ICON_" + pl.group(1) + ".png")));
		check(map.getWidth() == 48 && map.getHeight() == 28, "the map's picture 48×28: " + map.getWidth() + "×" + map.getHeight());
		int wrong = 0;
		for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
			if (tiles.getRGB(x, y) >>> 24 == 255 && map.getRGB(16 + x, y) != tiles.getRGB(x, y)) wrong++;            // cell (0,0): tile 0:0
			if (tiles.getRGB(31 - x, y) >>> 24 == 255 && map.getRGB(32 + x, 12 + y) != tiles.getRGB(31 - x, y)) wrong++; // cell (1,0): tile 1:0 flipped
			if (tiles.getRGB(16 + x, y) >>> 24 == 255 && map.getRGB(x, 12 + y) != tiles.getRGB(16 + x, y)) wrong++;  // cell (0,1): tile 1:0
		}
		check(wrong == 0, "each tile where Godot draws it, the alternative flipped: " + wrong + " pixels wrong");
		java.util.regex.Matcher glow = java.util.regex.Pattern.compile("<sprite id=\"\\d+\" name=\"Glow\"[^>]*depth=\"([-0-9.]+)\"[^>]*icon=\"(\\d+)\"").matcher(xml);
		java.util.regex.Matcher hero = java.util.regex.Pattern.compile("<sprite id=\"\\d+\" name=\"Hero\"[^>]*depth=\"([-0-9.]+)\"").matcher(xml);
		check(glow.find() && hero.find() && Double.parseDouble(glow.group(1)) < mapDepth && mapDepth < Double.parseDouble(hero.group(1)),
			"Godot's drawing order: the sprite before the map under it, the one after it over it:\n" + xml);
		java.awt.image.BufferedImage tinted = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(zip.get("ICON_" + glow.group(2) + ".png")));
		check(tinted.getRGB(3, 3) == EngineMaps2D.times(tiles.getRGB(3, 3), 0xff808080), "the sprite's modulate in its picture");
		java.util.regex.Matcher rug = java.util.regex.Pattern.compile("<shape id=\"\\d+\" name=\"Rug\"[^>]*>(.*?)</shape>", java.util.regex.Pattern.DOTALL).matcher(xml);
		java.util.regex.Matcher tex = rug.find() ? java.util.regex.Pattern.compile("<texture>([^<]+)</texture>").matcher(rug.group(1)) : null;
		check(tex != null && tex.find(), "the textured polygon has its picture:\n" + xml);
		java.awt.image.BufferedImage shown = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(tex.group(1))));
		wrong = shown.getWidth() == 16 && shown.getHeight() == 16 ? 0 : -1;
		for (int y = 0; wrong >= 0 && y < 16; y++) for (int x = 0; x < 16; x++) if (shown.getRGB(x, y) != tiles.getRGB(16 + x, y)) wrong++;
		check(wrong == 0, "the polygon shows the texture by its uv (tile 1:0, nearest): " + wrong + " wrong, " + shown.getWidth() + "×" + shown.getHeight());
		check(xml.contains("name=\"Mat\" kind=\"polygon\" x=\"210\" y=\"100\" width=\"20\" height=\"10\""), "the child of a half-size parent at half size, moved half as far:\n" + xml);
		check(!java.util.regex.Pattern.compile("<bitmap>[^<]+</bitmap>").matcher(xml).find(), "no card or background picture:\n" + xml);
		check(java.util.regex.Pattern.compile("<shape id=\"\\d+\" name=\"Clear Color\" kind=\"rectangle\" x=\"0\" y=\"0\" width=\"320\" height=\"\\d+\"[^>]* fill=\"#FF336699\"[^>]* layer=\"0\"").matcher(xml).find(),
			"the ground the project's clear colour, a rectangle under the background's parts:\n" + xml);
		System.out.println("GodotInteropTest: an isometric map, a textured polygon, a tinted sprite and a scaled parent as Godot draws them; the clear colour");
	}

	/**
	 * A scene's lights drawn into its pictures (§9.2): the CanvasModulate's colour times each picture, a light's colour added
	 * where its texture reaches and an occluder does not shade, a CanvasTexture's normal map facing the light; a Label on a
	 * flipped Node2D where Godot shows it; a ParallaxLayer with motion_mirroring a repeated picture layer; a Line2D with
	 * round caps as Godot's LineBuilder draws it
	 */
	/**
	 * A CanvasItemMaterial's blend_mode as the blendingMode of the sprite or shape made of the node: its own material, its
	 * parent's when it uses that, one from a .tres; subtract drawn as mix and noted
	 */
	static void sceneBlends(Path work) throws Exception {
		Path proj = work.resolve("blends");
		Files.createDirectories(proj);
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) img.setRGB(x, y, 0xff808080);
		javax.imageio.ImageIO.write(img, "png", proj.resolve("grey.png").toFile());
		Files.writeString(proj.resolve("project.godot"), "config_version=5\n\n[application]\n\nconfig/name=\"Blends\"\nrun/main_scene=\"res://glow.tscn\"\n\n"
			+ "[display]\n\nwindow/size/viewport_width=320\nwindow/size/viewport_height=180\n");
		Files.writeString(proj.resolve("add.tres"), "[gd_resource type=\"CanvasItemMaterial\" format=3]\n\n[resource]\nblend_mode = 1\n");
		Files.writeString(proj.resolve("glow.tscn"), "[gd_scene format=3]\n\n"
			+ "[ext_resource type=\"Texture2D\" path=\"res://grey.png\" id=\"g\"]\n[ext_resource type=\"Material\" path=\"res://add.tres\" id=\"a\"]\n\n"
			+ "[sub_resource type=\"CanvasItemMaterial\" id=\"add\"]\nblend_mode = 1\n\n"
			+ "[sub_resource type=\"CanvasItemMaterial\" id=\"mul\"]\nblend_mode = 3\n\n"
			+ "[sub_resource type=\"CanvasItemMaterial\" id=\"sub\"]\nblend_mode = 2\n\n"
			+ "[node name=\"Stage\" type=\"Node2D\"]\n\n"
			+ "[node name=\"Glow\" type=\"Sprite2D\" parent=\".\"]\nmaterial = SubResource(\"add\")\nposition = Vector2(40, 40)\ntexture = ExtResource(\"g\")\n\n"
			+ "[node name=\"Shade\" type=\"Node2D\" parent=\".\"]\nmaterial = SubResource(\"mul\")\n\n"
			+ "[node name=\"Paw\" type=\"Polygon2D\" parent=\"Shade\"]\nuse_parent_material = true\npolygon = PackedVector2Array(60, 60, 80, 60, 80, 80)\n\n"
			+ "[node name=\"Own\" type=\"Sprite2D\" parent=\"Shade\"]\nposition = Vector2(100, 40)\ntexture = ExtResource(\"g\")\n\n"
			+ "[node name=\"Minus\" type=\"Sprite2D\" parent=\".\"]\nmaterial = SubResource(\"sub\")\nposition = Vector2(140, 40)\ntexture = ExtResource(\"g\")\n\n"
			+ "[node name=\"Lamp\" type=\"Sprite2D\" parent=\".\"]\nmaterial = ExtResource(\"a\")\nposition = Vector2(180, 40)\ntexture = ExtResource(\"g\")\n\n"
			+ "[node name=\"Trail\" type=\"Line2D\" parent=\".\"]\nmaterial = SubResource(\"add\")\npoints = PackedVector2Array(10, 120, 90, 120)\nwidth = 6.0\n");
		Path stack = work.resolve("Blends.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "MIT");
		check(r.code == HzCli.OK, "the blends imported: " + r.out + r.err);
		check(r.out.contains("Minus: its material's subtract blend drawn as mix") || r.out.contains("Minus") && r.out.contains("subtract blend drawn as mix"), "subtract noted: " + r.out);
		String xml;
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) { xml = new String(z.getInputStream(z.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8); }
		java.util.function.BiFunction<String, String, String> mode = (tag, name) -> {
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("<" + tag + " id=\"\\d+\" name=\"" + name + "\"[^>]*>").matcher(xml);
			check(m.find(), "the " + tag + " " + name + ":\n" + xml);
			java.util.regex.Matcher b = java.util.regex.Pattern.compile("blendingMode=\"(\\w+)\"").matcher(m.group());
			return b.find() ? b.group(1) : "copy";
		};
		check(mode.apply("sprite", "Glow").equals("add"), "its own material's add: " + mode.apply("sprite", "Glow"));
		check(mode.apply("sprite", "Paw").equals("multiply"), "the parent's multiply (use_parent_material), kept by the sprite made of the polygon among the sprites: " + mode.apply("sprite", "Paw"));
		check(mode.apply("sprite", "Own").equals("copy"), "not the parent's without use_parent_material: " + mode.apply("sprite", "Own"));
		check(mode.apply("sprite", "Minus").equals("copy"), "subtract as mix: " + mode.apply("sprite", "Minus"));
		check(mode.apply("sprite", "Lamp").equals("add"), "a material from a .tres: " + mode.apply("sprite", "Lamp"));
		check(mode.apply("shape", "Trail").equals("add"), "a Line2D's: " + mode.apply("shape", "Trail"));
	}

	/**
	 * Godot's 2D particles as emitter2Ds (GODOT-INTEROP-SPEC-ja.md §9.2): a CPUParticles2D's own values and a GPUParticles2D's
	 * process material's, turned and scaled with the node: how many and for how long (a one-shot's in its time), the emission
	 * shape, direction, spread, speed, gravity, damping as drag, spin; the size along its scale curve, the colours along its
	 * colour ramp (spread evenly over the life), its modulate's alpha; the texture the picture (a sheet's first frame, its
	 * black not drawn when added), coloured; local coordinates; stopped; a GPUParticles2D without a process material not made;
	 * a script's restart and emitting drafted as start and stop; bursts each lifetime (explosiveness, looping) as a cycle,
	 * preprocess as warmUp
	 */
	/** A scene's AnimationPlayer (§9.6.1): its library of value, 3D, method and audio tracks, the animation it plays as it is ready, keys eased */
	static void sceneAnimations(Path work) throws Exception {
		Path proj = work.resolve("anims");
		Files.createDirectories(proj);
		Files.writeString(proj.resolve("project.godot"), "config_version=5\n\n[application]\n\nconfig/name=\"AnimT\"\nrun/main_scene=\"res://main.tscn\"\n");
		Files.writeString(proj.resolve("go.gd"), "extends Button\n\nfunc _pressed():\n\tget_tree().change_scene_to_file(\"res://spin.tscn\")\n\tprint(ease(0.5, 2.0), \" \", ease(0.5, 0.5), \" \", ease(0.25, -2.0))\n");
		Files.writeString(proj.resolve("pop.gd"), "extends Node2D\n\nfunc boom(n):\n\tprint(\"boom \", n)\n");
		// (a short sound: 8-bit mono WAV, 1100 samples at 11025 Hz)
		int rate = 11025, count = 1100;
		java.nio.ByteBuffer wav = java.nio.ByteBuffer.allocate(44 + count).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		wav.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + count).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII))
			.putInt(16).putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate).putShort((short) 1).putShort((short) 8)
			.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(count);
		for (int i = 0; i < count; i++) wav.put((byte) (128 + 60 * Math.sin(i * 2 * Math.PI * 880 / rate)));
		Files.write(proj.resolve("ding.wav"), wav.array());
		Files.writeString(proj.resolve("main.tscn"), "[gd_scene load_steps=6 format=3]\n\n[ext_resource type=\"Script\" path=\"res://go.gd\" id=\"1_g\"]\n[ext_resource type=\"Script\" path=\"res://pop.gd\" id=\"2_p\"]\n[ext_resource type=\"AudioStream\" path=\"res://ding.wav\" id=\"3_d\"]\n"
			+ "\n[sub_resource type=\"Animation\" id=\"slide\"]\nlength = 2.0\ntracks/0/type = \"value\"\ntracks/0/imported = false\ntracks/0/enabled = true\ntracks/0/path = NodePath(\"Box:position\")\n"
			+ "tracks/0/interp = 1\ntracks/0/loop_wrap = true\ntracks/0/keys = {\n\"times\": PackedFloat32Array(0, 1),\n\"transitions\": PackedFloat32Array(1, 1),\n\"update\": 0,\n"
			+ "\"values\": [Vector2(0, 0), Vector2(100, 50)]\n}\ntracks/1/type = \"value\"\ntracks/1/imported = false\ntracks/1/enabled = true\ntracks/1/path = NodePath(\"Box:visible\")\n"
			+ "tracks/1/interp = 1\ntracks/1/loop_wrap = true\ntracks/1/keys = {\n\"times\": PackedFloat32Array(0, 1.5),\n\"transitions\": PackedFloat32Array(1, 1),\n\"update\": 1,\n"
			+ "\"values\": [true, false]\n}\n\n[sub_resource type=\"Animation\" id=\"eased\"]\nlength = 1.0\ntracks/0/type = \"value\"\ntracks/0/imported = false\ntracks/0/enabled = true\n"
			+ "tracks/0/path = NodePath(\"Box:position:x\")\ntracks/0/interp = 1\ntracks/0/loop_wrap = true\ntracks/0/keys = {\n\"times\": PackedFloat32Array(0, 1),\n\"transitions\": PackedFloat32Array(2, 1),\n"
			+ "\"update\": 0,\n\"values\": [0.0, 100.0]\n}\n\n[sub_resource type=\"AnimationLibrary\" id=\"lib\"]\n_data = {\n&\"eased\": SubResource(\"eased\"),\n&\"slide\": SubResource(\"slide\")\n"
			+ "}\n\n[sub_resource type=\"Animation\" id=\"pop\"]\nlength = 1.0\ntracks/0/type = \"method\"\ntracks/0/imported = false\ntracks/0/enabled = true\ntracks/0/path = NodePath(\".\")\n"
			+ "tracks/0/interp = 1\ntracks/0/loop_wrap = true\ntracks/0/keys = {\n\"times\": PackedFloat32Array(0.5, 1),\n\"transitions\": PackedFloat32Array(1, 1),\n\"values\": [{\n"
			+ "\"args\": [3],\n\"method\": &\"boom\"\n}, {\n\"args\": [],\n\"method\": &\"queue_free\"\n}]\n}\ntracks/1/type = \"audio\"\ntracks/1/imported = false\ntracks/1/enabled = true\n"
			+ "tracks/1/path = NodePath(\"Ding\")\ntracks/1/interp = 1\ntracks/1/loop_wrap = true\ntracks/1/keys = {\n\"clips\": [{\n\"end_offset\": 0.0,\n\"start_offset\": 0.0,\n\"stream\": ExtResource(\"3_d\")\n"
			+ "}],\n\"times\": PackedFloat32Array(0.25)\n}\ntracks/1/use_blend = true\n\n[sub_resource type=\"AnimationLibrary\" id=\"poplib\"]\n_data = {\n&\"pop\": SubResource(\"pop\")\n"
			+ "}\n\n[node name=\"Main\" type=\"Node2D\"]\n\n[node name=\"Box\" type=\"ColorRect\" parent=\".\"]\noffset_right = 20.0\noffset_bottom = 20.0\ncolor = Color(1, 0, 0, 1)\n\n"
			+ "[node name=\"Anim\" type=\"AnimationPlayer\" parent=\".\"]\nlibraries = {\n&\"\": SubResource(\"lib\")\n}\nautoplay = &\"slide\"\n\n[node name=\"Go\" type=\"Button\" parent=\".\"]\n"
			+ "offset_top = 100.0\noffset_right = 60.0\noffset_bottom = 130.0\ntext = \"Go\"\nscript = ExtResource(\"1_g\")\n\n[node name=\"Pop\" type=\"Node2D\" parent=\".\"]\nscript = ExtResource(\"2_p\")\n"
			+ "\n[node name=\"Ding\" type=\"AudioStreamPlayer\" parent=\"Pop\"]\n\n[node name=\"PopAnim\" type=\"AnimationPlayer\" parent=\"Pop\"]\nlibraries/ = SubResource(\"poplib\")\n");
		Files.writeString(proj.resolve("spin.tscn"), "[gd_scene load_steps=4 format=3]\n\n[sub_resource type=\"Animation\" id=\"spin\"]\nlength = 1.0\nloop_mode = 1\ntracks/0/type = \"rotation_3d\"\ntracks/0/imported = false\n"
			+ "tracks/0/enabled = true\ntracks/0/path = NodePath(\"Cube\")\ntracks/0/interp = 1\ntracks/0/loop_wrap = true\ntracks/0/keys = PackedFloat32Array(0, 1, 0, 0, 0, 1, 0.5, 1, 0, 0.7071068, 0, 0.7071068)\n"
			+ "tracks/1/type = \"position_3d\"\ntracks/1/imported = false\ntracks/1/enabled = true\ntracks/1/path = NodePath(\"Cube\")\ntracks/1/interp = 1\ntracks/1/loop_wrap = true\n"
			+ "tracks/1/keys = PackedFloat32Array(0, 1, 0, 0, 0, 0.5, 1, 0, 2, 0)\n\n[sub_resource type=\"AnimationLibrary\" id=\"lib\"]\n_data = {\n&\"spin\": SubResource(\"spin\")\n"
			+ "}\n\n[sub_resource type=\"BoxMesh\" id=\"box\"]\n\n[node name=\"Spin\" type=\"Node3D\"]\n\n[node name=\"Camera3D\" type=\"Camera3D\" parent=\".\"]\ntransform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 6)\n"
			+ "\n[node name=\"Cube\" type=\"MeshInstance3D\" parent=\".\"]\nmesh = SubResource(\"box\")\n\n[node name=\"AnimationPlayer\" type=\"AnimationPlayer\" parent=\".\"]\nlibraries/ = SubResource(\"lib\")\n"
			+ "autoplay = &\"spin\"\n");
		Path stack = work.resolve("AnimT.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("8 nodes are made the game's as the card opens"), "the animated nodes the game's (no script touches the cube): " + r.out + r.err);
		// (Godot: the first step after play() shows the start; a discrete track jumps; ease(0.5, 2) = 0.25 of the way; the 3D
		// tracks' quaternion as angles; a looping animation from its last key round to its first; the method and audio keys as
		// the player passes them: the sound at 0.25, boom(3) at 0.5, queue_free at 1 (the player with its node))
		r = HzCliTest.hz(work, "run", stack.toString(), "-e", String.join("\n",
			"global gdNodes, gdErrors, gdLog, gdObjects",
			"put gdNodes[\"node:/root/Main/Box\"] into b",
			"put gdNodes[\"node:/root/Main/Anim\"] into p",
			"repeat 4 times",
			"  gdFrame 0.5",
			"  put gdNGet(b, \"position\") && gdNGet(b, \"visible\") && gdNGet(p, \"current_animation_position\")",
			"end repeat",
			"gdAnimPlay p, \"eased\"",
			"gdFrame 0.5",
			"gdFrame 0.5",
			"put \"eased\" && gdNGet(b, \"position\")",
			"put gdNodes[\"node:/root/Main/Pop\"] into q",
			"put gdNodes[\"node:/root/Main/Pop/PopAnim\"] into pa",
			"gdAnimPlay pa, \"pop\"",
			"repeat 5 times",
			"  gdFrame 0.25",
			"  put gdObjects[pa][\"current_animation_position\"] & \",\" & gdObjects[gdNodes[\"node:/root/Main/Pop/Ding\"]][\"@playing\"] & \",\" & (gdObjects[q][\"@class\"] is not empty)",
			"end repeat",
			"go_2_pressed",
			"gdFrame 0.016",
			"put the short name of this card",
			"put gdNodes[\"node:/root/Spin/Cube\"] into c",
			"repeat 4 times",
			"  gdFrame 0.25",
			"  put gd3Flush(c) into ni",
			"  put gdNGet(c, \"position\") && \"|\" && the position of node3D id ni && \"|\" && the rotation of node3D id ni",
			"end repeat",
			"put gdLog & \"/\" & gdErrors"));
		String want = "0,0 true 0\n50,25 true 0.5\n100,50 true 1\n100,50 false 1.5\neased 25,50\n0,,true\n0.25,true,true\n0.5,true,true\n0.75,true,true\n,,false\n"
			+ "Spin\n0,1,0 | 0,1,0 | 0,45,0\n0,2,0 | 0,2,0 | 0,90,0\n0,1,0 | 0,1,0 | 0,45,0\n0,0,0 | 0,0,0 | 0,0,0\nboom 3\n0.25 0.75 0.125\n/\n";
		check(r.code == HzCli.OK && r.out.equals(want), "the scene's animations played:\n" + r.out + r.err);
	}

	static void sceneParticles(Path work) throws Exception {
		Path proj = work.resolve("particles");
		Files.createDirectories(proj);
		java.awt.image.BufferedImage dot = new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) dot.setRGB(x, y, 0xff808080);
		javax.imageio.ImageIO.write(dot, "png", proj.resolve("dot.png").toFile());
		java.awt.image.BufferedImage sheet = new java.awt.image.BufferedImage(16, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 8; y++) for (int x = 0; x < 16; x++) sheet.setRGB(x, y, x < 8 ? (y < 4 ? 0xff000000 : 0xffffffff) : 0xffff0000);
		javax.imageio.ImageIO.write(sheet, "png", proj.resolve("sheet.png").toFile());
		Files.writeString(proj.resolve("project.godot"), "config_version=5\n\n[application]\n\nconfig/name=\"Particles\"\nrun/main_scene=\"res://sky.tscn\"\n\n"
			+ "[display]\n\nwindow/size/viewport_width=320\nwindow/size/viewport_height=180\n");
		Files.writeString(proj.resolve("sky.gd"), "extends Node2D\n\nfunc _ready():\n\t$Sparks.restart()\n\nfunc calm():\n\t$Smoke.emitting = false\n");
		Files.writeString(proj.resolve("sky.tscn"), "[gd_scene format=3]\n\n"
			+ "[ext_resource type=\"Texture2D\" path=\"res://dot.png\" id=\"d\"]\n[ext_resource type=\"Texture2D\" path=\"res://sheet.png\" id=\"s\"]\n"
			+ "[ext_resource type=\"Script\" path=\"res://sky.gd\" id=\"sc\"]\n\n"
			+ "[sub_resource type=\"Curve\" id=\"fall\"]\n_data = [Vector2(0, 1), 0.0, -1.0, 0, 0, Vector2(1, 0), -1.0, 0.0, 0, 0]\npoint_count = 2\n\n"
			+ "[sub_resource type=\"Gradient\" id=\"rgb\"]\noffsets = PackedFloat32Array(0, 0.5, 1)\ncolors = PackedColorArray(1, 0, 0, 1, 0, 1, 0, 1, 0, 0, 1, 1)\n\n"
			+ "[sub_resource type=\"Gradient\" id=\"fade\"]\noffsets = PackedFloat32Array(0, 1)\ncolors = PackedColorArray(1, 1, 1, 1, 1, 1, 1, 0)\n\n"
			+ "[sub_resource type=\"GradientTexture1D\" id=\"fadeT\"]\ngradient = SubResource(\"fade\")\n\n"
			+ "[sub_resource type=\"CanvasItemMaterial\" id=\"glow\"]\nblend_mode = 1\nparticles_animation = true\nparticles_anim_h_frames = 2\nparticles_anim_v_frames = 1\n\n"
			+ "[sub_resource type=\"ParticleProcessMaterial\" id=\"puff\"]\nemission_shape = 1\nemission_sphere_radius = 5.0\nspread = 180.0\n"
			+ "initial_velocity_min = 20.0\ninitial_velocity_max = 20.0\ngravity = Vector3(0, -50, 0)\nscale_min = 0.5\nscale_max = 0.5\n"
			+ "color = Color(0.5, 0.5, 0.5, 1)\ncolor_ramp = SubResource(\"fadeT\")\n\n"
			+ "[node name=\"Stage\" type=\"Node2D\"]\nscript = ExtResource(\"sc\")\n\n"
			+ "[node name=\"Sparks\" type=\"CPUParticles2D\" parent=\".\"]\nmodulate = Color(1, 1, 1, 0.5)\nposition = Vector2(40, 40)\nscale = Vector2(2, 2)\n"
			+ "emitting = false\namount = 20\nlifetime = 2.0\none_shot = true\nexplosiveness = 0.5\ntexture = ExtResource(\"d\")\n"
			+ "emission_shape = 3\nemission_rect_extents = Vector2(4, 2)\ndirection = Vector2(0, -1)\nspread = 30.0\ngravity = Vector2(0, 98)\n"
			+ "initial_velocity_min = 10.0\ninitial_velocity_max = 30.0\nangular_velocity_min = 90.0\nangular_velocity_max = 90.0\n"
			+ "scale_amount_curve = SubResource(\"fall\")\ncolor_ramp = SubResource(\"rgb\")\n\n"
			+ "[node name=\"Smoke\" type=\"GPUParticles2D\" parent=\".\"]\nmaterial = SubResource(\"glow\")\nposition = Vector2(100, 60)\namount = 10\n"
			+ "explosiveness = 0.75\npreprocess = 2.0\n"
			+ "texture = ExtResource(\"s\")\nlocal_coords = true\nprocess_material = SubResource(\"puff\")\n\n"
			+ "[node name=\"Bad\" type=\"GPUParticles2D\" parent=\".\"]\nposition = Vector2(10, 10)\n");
		Path stack = work.resolve("Particles.hzb");
		// (own work: the script converted)
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK, "the particles imported: " + r.out + r.err);
		check(r.out.contains("GPUParticles2D (no process material)"), "a GPUParticles2D without a process material not made: " + r.out);
		Map<String, byte[]> zip = new TreeMap<>();
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) {
			for (java.util.zip.ZipEntry e : java.util.Collections.list(z.entries())) if (!e.isDirectory()) zip.put(e.getName(), z.getInputStream(e).readAllBytes());
		}
		String xml = new String(zip.get("_stack.xml"), StandardCharsets.UTF_8);
		java.util.function.Function<String, String> emitter = name -> {
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("<emitter id=\"\\d+\" name=\"" + name + "\"[^>]*>").matcher(xml);
			check(m.find(), "the emitter " + name + ":\n" + xml);
			return m.group();
		};
		java.util.function.BiFunction<String, String, String> attr = (tag, a) -> {
			java.util.regex.Matcher m = java.util.regex.Pattern.compile(" " + a + "=\"([^\"]*)\"").matcher(tag);
			return m.find() ? m.group(1) : null;
		};
		String sparks = emitter.apply("Sparks"), smoke = emitter.apply("Smoke");
		// (an attribute at its default is not written: emitRate 20, direction 270, opacity 100,0)
		Map<String, String> unwritten = Map.of("emitRate", "20", "direction", "270", "opacity", "100,0");
		java.util.function.BiConsumer<String[], String> is = (w, tag) -> {
			String got = attr.apply(tag, w[0]);
			check(w[1].equals(got) || got == null && w[1].equals(unwritten.get(w[0])), w[0] + " " + w[1] + ": " + tag);
		};
		// (CPUParticles2D: one-shot, half of it at once: 20 in a second; scaled by 2: the rect, the speed, the size)
		for (String[] w : new String[][] {{"loc", "40,40"}, {"emitRate", "20"}, {"duration", "1"}, {"lifetime", "2"}, {"emitShape", "rect 16,8"},
			{"direction", "270"}, {"spread", "60"}, {"speed", "20,60"}, {"gravity", "0,98"}, {"spin", "90"}, {"angle", "0"}, {"size", "16,0"},
			{"opacity", "50"}, {"tint", "true"}, {"maxParticles", "20"}, {"emitting", "false"}})
			is.accept(w, sparks);
		String colour = attr.apply(sparks, "color");
		check(colour != null && colour.startsWith("255,0,0,") && colour.endsWith(",0,0,255") && colour.split(",").length == 24, "its colour ramp over its life, 8 colours: " + colour);
		check(attr.apply(sparks, "particle") != null && attr.apply(sparks, "particle").matches("\\d+"), "its texture an icon: " + sparks);
		// (GPUParticles2D: its process material's; a sheet's first frame, added; local)
		// (looping, three quarters at once: all 10 in the first quarter of each lifetime, again each lifetime; warmed up for its preprocess)
		for (String[] w : new String[][] {{"loc", "100,60"}, {"emitRate", "40"}, {"duration", "0.25"}, {"cycle", "1"}, {"warmUp", "2"}, {"maxParticles", "20"},
			{"lifetime", "1"}, {"emitShape", "circle 5"}, {"direction", "0"},
			{"spread", "360"}, {"speed", "20"}, {"gravity", "0,-50"}, {"size", "4"}, {"color", "128,128,128"}, {"opacity", "100,0"},
			{"blend", "add"}, {"space", "local"}, {"tint", "true"}})
			is.accept(w, smoke);
		// (the script converted, §9.6.1: the particle nodes the game's as the card opens, the emitter2Ds hidden while it plays;
		// the GPUParticles2D a CPUParticles2D with its process material's values)
		String script = xml.replace("&quot;", "\"");
		check(script.contains("gdPartRestart gdNodes[\"node:/root/Stage/Sparks\"]") && script.contains("gdNSet gdNodes[\"node:/root/Stage/Smoke\"], \"emitting\", false")
			&& script.contains("  gdPartShow \"emitter2D 1\", false\n  gdPartShow \"emitter2D 2\", false\n  gdCard_sky\n")
			&& script.contains("put gdUiNew(\"CPUParticles2D\") into gdN2") && script.contains("gdNSet gdN2, \"gravity\", \"0,-50\"")
			&& script.contains("gdNSet gdN2, \"scale_amount_min\", 0.5"), "restart() and emitting = false converted: " + xml);
		// (the sheet's first frame, its black not drawn: 8 by 8, its top half see-through, its bottom half white)
		java.awt.image.BufferedImage pic = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(zip.get("ICON_" + attr.apply(smoke, "particle") + ".png")));
		check(pic.getWidth() == 8 && pic.getHeight() == 8, "the first frame: " + pic.getWidth() + "x" + pic.getHeight());
		check((pic.getRGB(2, 1) >>> 24) == 0 && pic.getRGB(2, 6) == 0xffffffff, "its black see-through, its white kept: "
			+ Integer.toHexString(pic.getRGB(2, 1)) + " " + Integer.toHexString(pic.getRGB(2, 6)));
		System.out.println("GodotInteropTest: CPUParticles2D and GPUParticles2D as emitter2Ds");
	}

	static void sceneLights(Path work) throws Exception {
		Path proj = work.resolve("lights");
		Files.createDirectories(proj);
		java.util.function.BiConsumer<String, int[]> png = (name, c) -> {
			java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(c[0], c[0], java.awt.image.BufferedImage.TYPE_INT_ARGB);
			for (int y = 0; y < c[0]; y++) for (int x = 0; x < c[0]; x++) img.setRGB(x, y, c[1]);
			try { javax.imageio.ImageIO.write(img, "png", proj.resolve(name).toFile()); } catch (java.io.IOException e) { throw new RuntimeException(e); }
		};
		png.accept("white.png", new int[] {8, 0xffffffff});
		png.accept("right.png", new int[] {8, 0xffff8080}); // (a normal map facing right: x 1, y 0, z 0)
		png.accept("light.png", new int[] {64, 0xffffffff});
		Files.writeString(proj.resolve("project.godot"), "config_version=5\n\n[application]\n\nconfig/name=\"Lights\"\nrun/main_scene=\"res://lit.tscn\"\n\n"
			+ "[display]\n\nwindow/size/viewport_width=320\nwindow/size/viewport_height=180\n");
		Files.writeString(proj.resolve("lit.tscn"), "[gd_scene format=3]\n\n"
			+ "[ext_resource type=\"Texture2D\" path=\"res://white.png\" id=\"w\"]\n[ext_resource type=\"Texture2D\" path=\"res://right.png\" id=\"n\"]\n"
			+ "[ext_resource type=\"Texture2D\" path=\"res://light.png\" id=\"l\"]\n\n"
			+ "[sub_resource type=\"CanvasTexture\" id=\"ct\"]\ndiffuse_texture = ExtResource(\"w\")\nnormal_texture = ExtResource(\"n\")\n\n"
			+ "[sub_resource type=\"OccluderPolygon2D\" id=\"o\"]\npolygon = PackedVector2Array(0, 0, 4, 0, 4, 40, 0, 40)\n\n"
			+ "[node name=\"Stage\" type=\"Node2D\"]\n\n"
			+ "[node name=\"Dark\" type=\"CanvasModulate\" parent=\".\"]\ncolor = Color(0.25, 0.25, 0.25, 1)\n\n"
			+ "[node name=\"Lamp\" type=\"PointLight2D\" parent=\".\"]\nposition = Vector2(100, 100)\ncolor = Color(1, 0.5, 0, 1)\nshadow_enabled = true\ntexture = ExtResource(\"l\")\n\n"
			+ "[node name=\"Wall\" type=\"LightOccluder2D\" parent=\".\"]\nposition = Vector2(110, 80)\noccluder = SubResource(\"o\")\n\n"
			+ "[node name=\"Near\" type=\"Sprite2D\" parent=\".\"]\nposition = Vector2(90, 100)\ntexture = ExtResource(\"w\")\n\n"
			+ "[node name=\"Behind\" type=\"Sprite2D\" parent=\".\"]\nposition = Vector2(125, 100)\ntexture = ExtResource(\"w\")\n\n"
			+ "[node name=\"Far\" type=\"Sprite2D\" parent=\".\"]\nposition = Vector2(200, 100)\ntexture = ExtResource(\"w\")\n\n"
			+ "[node name=\"Bumped\" type=\"Sprite2D\" parent=\".\"]\nposition = Vector2(90, 130)\ntexture = SubResource(\"ct\")\n\n"
			+ "[node name=\"Flip\" type=\"Node2D\" parent=\".\"]\nposition = Vector2(200, 50)\nscale = Vector2(1, -1)\n\n"
			+ "[node name=\"Tag\" type=\"Label\" parent=\"Flip\"]\noffset_top = -30.0\noffset_right = 40.0\noffset_bottom = -16.0\nscale = Vector2(1, -1)\ntext = \"Hi\"\n\n"
			+ "[node name=\"Back\" type=\"ParallaxBackground\" parent=\".\"]\n\n"
			+ "[node name=\"Hills\" type=\"ParallaxLayer\" parent=\"Back\"]\nmotion_scale = Vector2(0.5, 1)\nmotion_mirroring = Vector2(64, 0)\n\n"
			+ "[node name=\"Hill\" type=\"Sprite2D\" parent=\"Back/Hills\"]\nposition = Vector2(32, 150)\ntexture = ExtResource(\"l\")\n\n"
			+ "[node name=\"Over\" type=\"CanvasLayer\" parent=\".\"]\n\n"
			+ "[node name=\"Path\" type=\"Line2D\" parent=\"Over\"]\npoints = PackedVector2Array(10, 160, 60, 160)\nwidth = 10.0\ndefault_color = Color(0, 1, 0, 1)\nbegin_cap_mode = 2\nend_cap_mode = 2\n");
		Path stack = work.resolve("Lights.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "MIT");
		check(r.code == HzCli.OK && r.out.contains("its light drawn into the pictures"), "the light drawn into the pictures: " + r.out + r.err);
		Map<String, byte[]> zip = new TreeMap<>();
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) {
			for (java.util.zip.ZipEntry e : java.util.Collections.list(z.entries())) if (!e.isDirectory()) zip.put(e.getName(), z.getInputStream(e).readAllBytes());
		}
		String xml = new String(zip.get("_stack.xml"), StandardCharsets.UTF_8);
		java.util.function.Function<String, Integer> centre = name -> {
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("<sprite id=\"\\d+\" name=\"" + name + "\"[^>]*icon=\"(\\d+)\"").matcher(xml);
			check(m.find(), "the sprite " + name + ":\n" + xml);
			try { return javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(zip.get("ICON_" + m.group(1) + ".png"))).getRGB(4, 4) & 0xffffff; }
			catch (java.io.IOException e) { throw new RuntimeException(e); }
		};
		check(centre.apply("Near") == 0xffbf40, "lit: the dark (0.25) and the lamp (1, 0.5, 0) added: " + Integer.toHexString(centre.apply("Near")));
		check(centre.apply("Behind") == 0x404040, "behind the wall: the dark only: " + Integer.toHexString(centre.apply("Behind")));
		check(centre.apply("Far") == 0x404040, "past the lamp's texture: the dark only: " + Integer.toHexString(centre.apply("Far")));
		// (the normal facing right, the lamp up and to the right of the pixel's centre: the light times the cosine)
		double lx = 100 - 90.5, ly = 100 - 130.5, cos = lx / Math.hypot(lx, ly);
		int bumped = centre.apply("Bumped"), want = (int) Math.round(Math.min(1, 0.25 + cos) * 255) << 16 | (int) Math.round((0.25 + cos / 2) * 255) << 8 | 0x40;
		check(Math.abs((bumped >> 16) - (want >> 16)) <= 3 && Math.abs((bumped >> 8 & 255) - (want >> 8 & 255)) <= 3 && Math.abs((bumped & 255) - 0x40) <= 3,
			"the normal map: lit as much as it faces the lamp: " + Integer.toHexString(bumped) + ", Godot " + Integer.toHexString(want));
		java.util.regex.Matcher tag = java.util.regex.Pattern.compile("<part>(?:(?!</part>).)*<top>(-?\\d+)</top>(?:(?!</part>).)*<name>Tag</name>", java.util.regex.Pattern.DOTALL).matcher(xml);
		check(tag.find() && Integer.parseInt(tag.group(1)) >= 70 && Integer.parseInt(tag.group(1)) <= 85,
			"the Label on the flipped node below it (its own flip undoing it), not above:\n" + xml);
		check(java.util.regex.Pattern.compile("<picturelayer id=\"\\d+\" name=\"Hills\"[^>]*repeat=\"x\"[^>]*parallax=\"0.5,").matcher(xml).find(),
			"the mirrored ParallaxLayer a picture layer repeated across, moving half as fast:\n" + xml);
		java.util.regex.Matcher path = java.util.regex.Pattern.compile("<shape id=\"\\d+\" name=\"Path\"[^>]*x=\"(-?\\d+)\" y=\"(-?\\d+)\" width=\"(\\d+)\" height=\"(\\d+)\"").matcher(xml);
		check(path.find() && Math.abs(Integer.parseInt(path.group(1)) - 5) <= 1 && Math.abs(Integer.parseInt(path.group(3)) - 60) <= 1 && Math.abs(Integer.parseInt(path.group(4)) - 10) <= 1,
			"the Line2D's round caps reach half its width past its ends:\n" + xml);
		System.out.println("GodotInteropTest: a scene's lights, shadow and normal map in its pictures; a Label on a flipped node; a mirrored parallax layer; Line2D caps");
	}

	/**
	 * A project made in Godot (GODOT-INTEROP-SPEC-ja.md §9.2-§9.4, G5; tests/data/godot/made): its title screen, 2D stage and
	 * 3D stage become three cards (buttons, fields, a shape, a sprite, tile layers, the 3D space), its scripts made into
	 * HyperZebraTalk (§9.6.1) and kept; exported for Godot again, the author's GDScript is back where it was
	 */
	static void made(Path work, String exe) throws Exception {
		Path src = root.resolve("tests/data/godot/made"), proj = work.resolve("made");
		CliSession.copyTree(src, proj);
		String out = run(work, exe, "--headless", "--path", proj.toString(), "--import");
		check(clean(out), "the test project is one Godot imports:\n" + out);
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), "--list");
		check(r.code == HzCli.OK && r.out.contains("Garden Run\t320x180") && r.out.contains("scene\tscenes/title.tscn\tcard \"Title\"\tmain scene")
			&& r.out.contains("scene\tscenes/stage2d.tscn\tcard \"Stage2D\"\tchange_scene_to_file in ui/title.gd")
			&& r.out.contains("scene\tscenes/stage3d.tscn\tcard \"Stage3D\"\tchange_scene_to_file in game/stage2d.gd")
			&& r.out.contains("autoload\tGlobal\tgame/global.gd") && r.out.contains("action\tjump: space, pad 1"), "the plan: the main scene (by its uid) and where the scripts go:\n" + r.out + r.err);
		Path stack = work.resolve("Garden.hzb");
		r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString());
		check(r.code == HzCli.USAGE && r.err.contains("--license") && !Files.exists(stack), "whose the project is must be said: " + r.err);
		// a repository of several projects (godot-demo-projects): its LICENSE at the top, a demo's README naming one sound's licence
		Path repo = work.resolve("demos"), demo = repo.resolve("2d/mini"), lone = work.resolve("lone");
		Files.createDirectories(repo.resolve(".git"));
		Files.createDirectories(demo);
		Files.createDirectories(lone);
		Files.writeString(repo.resolve("LICENSE.md"), "Permission is hereby granted, free of charge, to any person obtaining a copy\n");
		Files.writeString(demo.resolve("LICENSE.Noto.txt"), "This Font Software is licensed under the SIL Open Font License, Version 1.1.\n");
		for (Path p : List.of(demo, lone)) {
			Files.writeString(p.resolve("project.godot"), "config_version=5\n\n[application]\n\nconfig/name=\"Mini\"\n");
			Files.writeString(p.resolve("README.md"), "# Mini\n\n## License\n\n`music.ogg` by someone, CC-BY 3.0: Attribution.\n");
		}
		r = HzCliTest.hz(work, "godot", "import", demo.toString(), "--list");
		check(r.code == HzCli.OK && r.out.startsWith("Mini\t1152x648\tMIT\n"), "the licence file at the repository's top before the demo's README and font licence:\n" + r.out + r.err);
		r = HzCliTest.hz(work, "godot", "import", lone.toString(), "--list");
		check(r.code == HzCli.OK && r.out.startsWith("Mini\t1152x648\tCC-BY-3.0\n"), "no licence file: the README's:\n" + r.out + r.err);
		sceneSprites(work);
		mapToLocal();
		sceneMaps(work);
		sceneLights(work);
		sceneBlends(work);
		sceneParticles(work);
		sceneAnimations(work);
		scene3DCards(work);
		r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && Files.isRegularFile(stack), "made a stack: " + r.out + r.err);
		String xml;
		Map<String, byte[]> zip = new TreeMap<>();
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) {
			for (java.util.zip.ZipEntry e : java.util.Collections.list(z.entries())) if (!e.isDirectory()) zip.put(e.getName(), z.getInputStream(e).readAllBytes());
		}
		xml = new String(zip.get("_stack.xml"), StandardCharsets.UTF_8).replace("&quot;", "\"");
		// (a draft's heading is in the user's language: as one line naming its script)
		xml = xml.replaceAll("(?m)^-- (?!Godot: )[^\\n]*res://([\\w/.]+\\.gd)[^\\n]*$", "-- DRAFT res://$1");
		List<String> names = new ArrayList<>();
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?s)<card>.*?</card>").matcher(xml);
		List<String> cards = new ArrayList<>();
		while (m.find()) { cards.add(m.group()); java.util.regex.Matcher n = java.util.regex.Pattern.compile("(?s).*<name>([^<]*)</name>\\s*<script>").matcher(m.group()); names.add(n.find() ? n.group(1) : "?"); }
		check(cards.size() == 3 && names.equals(List.of("Title", "Stage2D", "Stage3D")), "three cards, named as the scenes' roots: " + names);
		check(xml.contains("<width>320</width>") && xml.contains("<height>180</height>") && xml.contains("<actions>jump: space, pad 1</actions>"), "the screen's size and the actions");
		String title = cards.get(0), stage2d = cards.get(1), stage3d = cards.get(2);
		check(title.contains("<name>Start</name>") && title.contains("<style>roundrect</style>") && title.contains("<name>Sound</name>") && title.contains("<style>checkbox</style>")
			&& title.contains("<name>Heading</name>") && title.contains("<text>Garden</text>") && title.contains("kind=\"rectangle\"") && title.contains("name=\"Back\""),
			"the title's Controls as parts:\n" + title);
		// (own work laid out in its scenes: its scripts made into HyperZebraTalk and run, §9.6.1; no drafts)
		check(r.out.contains("4 scripts, 25 of 25 lines run (100 %)") && r.out.contains("10 nodes are made the game's as the card opens") && !r.out.contains("drafts in HyperZebraTalk"),
			"the game's scripts converted, not drafted:\n" + r.out);
		check(title.contains("<script>-- Godot: pressed → _on_start_pressed (res://ui/title.gd)</script>") && !title.contains("-- DRAFT"),
			"Start's script names its signal (the node the scene's button, made the game's as the card opens):\n" + title);
		check(title.contains("  gdEnter\n  gdPartShow \"field 3\", false\n  gdPartShow \"button 4\", false\n  gdPartShow \"button 5\", false\n  gdCard_title\n  gdShown\n  gdUiShown\nend openCard"),
			"the title's Heading, Start and Sound the game's as the card opens, their parts hidden then:\n" + title);
		check(stage2d.contains("<tilelayer") && stage2d.contains("name=\"Player\"") && stage2d.contains("<name>Score</name>") && stage2d.contains("  gdCard_stage2d\n")
			&& stage3d.contains("  gdCard_stage3d\n"), "the 2D stage: tiles, a sprite, the HUD, its scene made as the card opens:\n" + stage2d);
		check(stage3d.contains("<world3d") && stage3d.contains("kind=\"camera\"") && stage3d.contains("kind=\"light\"") && stage3d.contains("name=\"Box\""), "the 3D stage's space:\n" + stage3d);
		check(xml.contains("<file path=\"ui/title.gd\" node=\"card 3001\" nodePath=\".\"/>") && xml.contains("<file path=\"game/global.gd\" autoload=\"Global\"/>")
			&& xml.contains("on Global_2_add_points n\n  global Global_2_score\n  add n to Global_2_score\nend Global_2_add_points")
			&& xml.contains("on title_on_start_pressed\n  global Global_2_score, title_clicks\n  add 1 to title_clicks\n  gdPrint \"start \" &amp; gdStr(title_clicks)\n"
				+ "  put 0 into Global_2_score\n  gdGoScene \"res://scenes/stage2d.tscn\"\nend title_on_start_pressed")
			&& xml.contains("function gdSceneCard p\n  if p is \"res://scenes/title.tscn\" then return \"Title\"\n  if p is \"res://scenes/stage2d.tscn\" then return \"Stage2D\"\n"),
			"godotKept; the autoload's function and change_scene_to_file in the stack's script (the scene's card)");
		for (String f : List.of("ui/title.gd", "ui/title.gd.uid", "game/global.gd", "game/stage2d.gd", "game/stage3d.gd", "shaders/glow.gdshader"))
			check(java.util.Arrays.equals(zip.get("godot/" + f), Files.readAllBytes(proj.resolve(f))), "kept as it is: " + f + " " + zip.keySet());
		check(!zip.containsKey("godot/art/tiles.tres") && !zip.containsKey("godot/scenes/title.tscn") && !zip.containsKey("godot/project.godot"), "what became cards is not kept again: " + zip.keySet());
		// the game played in HyperZebra: Start goes on to the 2D stage as the next step begins (Godot changes scenes at the frame's
		// end), the player falls and runs right on to the 3D stage, Back goes to the title again (the nodes made afresh, no parts left)
		HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", String.join("\n",
			"global gdNodes, gdErrors, gdObjects, gdLog, Global_2_score, title_clicks",
			"gdNEmit gdNodes[\"node:/root/Title/Menu/Start\"], \"pressed\"",
			"put the short name of this card & \",\" & Global_2_score & \",\" & title_clicks",
			"gdFrame 0.016",
			"gdFrame 0.5",
			"put the short name of this card & \",\" & gdObjects[gdNodes[\"node:/root/Stage2D/HUD/Score\"]][\"text\"] & \",\" & gdObjects[gdNodes[\"node:/root/Stage2D/Player\"]][\"position\"]",
			"put the tile of cell 12,3 of tileLayer2D \"Ground\" & \",\" & the tile of cell 0,4 of tileLayer2D \"Ground\" & \",\" & the tile of cell 6,0 of tileLayer2D \"Ground\"",
			"repeat 5 times",
			"  gdFrame 0.5",
			"end repeat",
			"put the short name of this card & \",\" & gdObjects[gdNodes[\"node:/root/Stage3D/Caption\"]][\"text\"]",
			// (the 3D stage's Box the game's: its script turns it, the import's Box hidden while it plays, §9.6.1)
			"gdFrame 0.5",
			"put (item 2 of the rotation of node3D id (gdObjects[gdNodes[\"node:/root/Stage3D/Box\"]][\"@3id\"]) > 0) & \",\" & the visible of node3D \"Box\"",
			"go card \"Stage2D\"",
			"put the number of card fields into nf",
			"gdNEmit gdNodes[\"node:/root/Stage2D/HUD/Back\"], \"pressed\"",
			"gdFrame 0.016",
			"put the short name of this card & \",\" & the visible of card button \"Start\"",
			"go card \"Stage2D\"",
			"put (the number of card fields = nf) & \",\" & gdLog & gdErrors"));
		check(hz.code == 0 && hz.out.equals("Title,0,1\nStage2D,Score: 0,101.92,247.3024\n2147483651,1,2\nStage3D,3D stage\ntrue,false\nTitle,false\ntrue,start 1\n3D stage\n\n"),
			"HyperZebra plays the game (Start goes on to the 2D stage, the player falls and runs on to the 3D stage, its Box turns, Back to the title) and has the tiles "
			+ "(12,3 flipped: its alternative 4096 is Godot's FLIP_H): [" + hz.out + "] " + hz.err);

		// exported for Godot again: the author's scripts back where they were
		Path again = work.resolve("made-again");
		GodotExport.Result ex = GodotExport.export(stack.toFile(), again.toFile(), false).result;
		check(ex.tsv().contains("game/stage2d.gd is back in its place but not on the node") && ex.tsv().contains("game/stage3d.gd is back in its place but not on the node"),
			"each card's script named on its node: " + ex.tsv());
		for (String f : List.of("ui/title.gd", "ui/title.gd.uid", "game/global.gd", "game/stage2d.gd", "game/stage3d.gd", "shaders/glow.gdshader"))
			check(java.util.Arrays.equals(Files.readAllBytes(again.resolve(f)), Files.readAllBytes(proj.resolve(f))), "the author's file back in its place: " + f);
		check(read(again.resolve("project.godot")).contains("\n[autoload]\n\nHZ=\"*res://addons/hyperzebra/runtime/hz.gd\"\nGlobal=\"*res://game/global.gd\"\n"), "the autoload back after HyperZebra's");
		check(nodeSection(read(again.resolve("stack/cards/3001/card.tscn")), "Title").contains("\nmetadata/godot_script = \"res://ui/title.gd\"\n")
			&& ex.tsv().contains("ui/title.gd is back in its place but not on the node"), "the title's script named on the card's node: " + ex.tsv());
		out = run(work, exe, "--headless", "--path", again.toString(), "--import");
		check(clean(out), "Godot imports the project made again:\n" + out);
		out = run(work, exe, "--headless", "--path", again.toString(), "--script", tool("loadall.gd"), "--", "res://ui", "res://game");
		check(clean(out) && out.contains("LOADALL") && !out.contains("NOT "), "every script loads, the author's too (Global is there):\n" + out);
		System.out.println("GodotInteropTest: a project made in Godot made three cards (title, 2D, 3D), its scripts converted and kept; exported again, the author's GDScript back in place");
	}

	/**
	 * The game's scripts made into HyperZebraTalk on the cards of its scenes, without Godot (GODOT-INTEROP-SPEC-ja.md §9.6,
	 * GODOT-NODES-SPEC-ja.md). tests/data/godot/played: a game whose screens its script makes (the scene a root and its
	 * script): one card with no picture, the script's functions run (a shared dictionary, the action). tests/data/godot/bound:
	 * a scene's labels named by the script ($Score in a member, %Note) bound to their fields, the button the scene connects
	 * calling the function.
	 */
	static void byScripts(Path work) throws Exception {
		Path proj = work.resolve("played");
		CliSession.copyTree(root.resolve("tests/data/godot/played"), proj);
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), "--list");
		check(r.code == HzCli.OK && r.out.contains("cards\tthe scenes (they are made by their scripts: the cards have what the scene files hold)")
			&& r.out.contains("scene\tmain.tscn\tcard \"Main\"") && r.out.contains("action\tconfirm"), "the plan: the scenes, made by their scripts:\n" + r.out + r.err);
		Path stack = work.resolve("Paper Run.hzb");
		r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && Files.isRegularFile(stack) && r.out.contains("main.tscn → card \"Main\" (0 objects)")
			&& r.out.contains("the game's scripts made into HyperZebraTalk in the stack's script: 2 scripts, ")
			&& r.out.contains("lines run (100 %)") && !r.out.contains("is not made yet"), "made a stack without Godot (its Quit button's get_tree().quit() too): " + r.out + r.err);
		Map<String, byte[]> zip = new TreeMap<>();
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) {
			for (java.util.zip.ZipEntry e : java.util.Collections.list(z.entries())) if (!e.isDirectory()) zip.put(e.getName(), z.getInputStream(e).readAllBytes());
		}
		String xml = new String(zip.get("_stack.xml"), StandardCharsets.UTF_8).replace("&quot;", "\"");
		check(!java.util.regex.Pattern.compile("<bitmap>[^<]+</bitmap>").matcher(xml).find()
			&& java.util.regex.Pattern.compile("<shape id=\"\\d+\" name=\"Clear Color\" kind=\"rectangle\"[^>]* fill=\"#FF4D4D4D\"[^>]* layer=\"0\"").matcher(xml).find(),
			"no card or background picture, Godot's grey a rectangle:\n" + xml);
		check(xml.contains("<script>on openCard\n  set the stepRate of this card to 60\n  gdEnter\n  gdCard_main\n  gdShown\n  gdUiShown\nend openCard\n\n"
			+ "on closeCard\n  gdCardClear \"node:/root/Main\"\n  pass closeCard\nend closeCard\n\non stepFrame dt\n  gdFrame dt\nend stepFrame\n\n"
			+ "on mouseDown\n  gdUiMouse true\nend mouseDown\n\non mouseUp\n  gdUiMouse false\nend mouseUp</script>"),
			"the card starts and steps the game's scripts (its scene's _ready as it opens, its nodes freed as it closes, §9.6.1), its clicks go to the buttons they make:\n" + xml);
		String stackScript = xml.replaceAll("(?s).*?<stack>.*?<script>(.*?)</script>.*", "$1").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">");
		check(stackScript.contains("on openStack\n  global gdQuitting\n  put empty into gdQuitting\n  gdStart\n")
			&& stackScript.contains("\non gdQuit\n") && stackScript.contains("doMenu \"Quit HyperCard\"") && stackScript.contains("\non main_add points\n  global State_score, gdObjects, main_score_label\n  add points to State_score\n  put State_on_deck() into gdT1\n"
			+ "  repeat with gdT2 = 0 to gdLen(gdT1) - 1\n    put gdT1[gdT2] into member\n    add points to gdObjects[member][\"points\"]\n  end repeat\n"
			+ "  gdNSet main_score_label, \"text\", \"Score: \" & State_score\nend main_add\n")
			&& stackScript.contains("put gdArr(gdDict(\"name\", \"Ann\", \"points\", 0), gdDict(\"name\", \"Bo\", \"points\", 0, \"away\", true)) into State_crew")
			&& stackScript.contains("\non main_unhandled_input event\n") && stackScript.contains("  put gdUiNew(\"ColorRect\") into myBack\n  gdNSet myBack, \"color\", \"0.1,0.15,0.3\"\n")
			&& stackScript.contains("  gdNConnect main_button(\"Start\", \"110,80,100,30\"), \"pressed\", \"main_on_start\"\n")
			&& stackScript.contains("  put gdUiNew(\"Sprite2D\") into sun\n  gdNSet sun, \"name\", \"Sun\"\n") && !stackScript.contains("-- on "),
			"the game's scripts in HyperZebraTalk in the stack's script (the controls and the sprite they make made, §9.2):\n" + stackScript);
		check(java.util.Arrays.equals(zip.get("godot/main.gd"), Files.readAllBytes(proj.resolve("main.gd")))
			&& java.util.Arrays.equals(zip.get("godot/state.gd"), Files.readAllBytes(proj.resolve("state.gd"))), "the author's scripts kept: " + zip.keySet());
		// the game's code runs (§9.6): Start, Bonus twice adds 4 to State.score and gives Ann (on deck: a shared dictionary) 4 points, Enter pauses
		HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", "main_on_start\nmain_add 2\nmain_add 2\n"
			+ "global State_score, State_screen, gdErrors, State_crew, gdObjects\nput State_score & \"/\" & State_screen & \"/\" & gdErrors\n"
			+ "put gdObjects[State_crew[0]][\"points\"] & \",\" & gdObjects[State_crew[1]][\"points\"]\n"
			+ "gdKey 4194309, \"return\"\nput State_screen & \"/\" & gdErrors");
		check(hz.code == 0 && hz.out.equals("4/game/\n4,0\npaused/\n"), "the game's functions run: [" + hz.out + "] " + hz.err);
		// the controls the script makes (GODOT-NODES-SPEC-ja.md stage 2): parts spawned in the tree's order, Start's pressed
		// signal to the game screen, Bonus with its bound argument, Enter's pause over it all
		hz = HzCliTest.hz(work, "run", stack.toString(), "-e", String.join("\n",
			"global gdErrors, State_screen, gdObjects",
			"put the number of card fields & \"/\" & the number of card shapes & \"/\" & gdErrors",
			"put card field 1 & \"/\" & the rect of card field 1 & \"/\" & the textSize of card field 1 & \"/\" & the textColor of card field 1",
			"put the rect of card shape 1 && the fill of card shape 1 && the rect of card shape 2 && the fill of card shape 2 && the visible of card shape 3",
			"put card field 2 & \"/\" & card field 3",
			"gdNEmit gdUiHit(\"160,95\"), \"pressed\"",
			"gdFrame 0.016",
			"put State_screen & \"/\" & card field 1 & \"/\" & the number of card fields & \"/\" & gdErrors",
			"gdNEmit gdUiHit(\"280,125\"), \"pressed\"",
			"gdFrame 0.016",
			"put card field 1 & \"/\" & gdErrors",
			"gdKey 4194309, \"return\"",
			"gdFrame 0.016",
			"put State_screen & \"/\" & card field (the number of card fields) & \"/\" & gdErrors"));
		check(hz.code == 0 && hz.out.equals("3/5/\nPaper Run/-4,22,324,63/24/255,242,178\n0,0,320,180 #FF1A264C 110,80,210,111 #991A1A1A false\nStart/Quit\n"
			+ "game/Score: 0/4/\nScore: 2/\npaused/Paused/\n"),
			"the title's label and buttons spawned over the backdrop (a button at least as tall as Godot makes it: 31 for 16-point text); Start, Bonus and Enter run the game: [" + hz.out + "] " + hz.err);
		// a scene's nodes the script names (§9.6.1): made the game's as the card opens (the label and the button the import
		// made of them hidden while it plays), _ready after them; the button the scene connects calls the function
		proj = work.resolve("bound");
		CliSession.copyTree(root.resolve("tests/data/godot/bound"), proj);
		stack = work.resolve("Counter.hzb");
		r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("0 buttons call the game's functions, 0 parts are bound to their nodes, 2 nodes are made the game's as the card opens")
			&& !r.out.contains("is not made yet") && !r.out.contains("nodes not made into anything yet"), "the counter made: " + r.out + r.err);
		hz = HzCliTest.hz(work, "run", stack.toString(), "-e", String.join("\n",
			"global gdErrors, gdNodes, gdObjects",
			"put the script of this card",
			"put gdNodes[\"unique:Score\"] into s",
			"put gdObjects[s][\"text\"] & \"/\" & gdObjects[gdNodes[\"node:/root/Counter/Add\"]][\"text\"] & \"/\" & gdObjects[s][\"visible\"] & \"/\" & (gdNodes[\"main_score_label\"] is s)",
			"gdNEmit gdUiHit(\"60,115\"), \"pressed\"",
			"put gdObjects[s][\"text\"] & \"/\" & gdObjects[s][\"visible\"]",
			"gdNEmit gdUiHit(\"60,115\"), \"pressed\"",
			"gdFrame 0.016",
			"put gdObjects[s][\"text\"] & \"/\" & gdObjects[s][\"visible\"] & \"/\" & gdErrors",
			"put the visible of card field 1 & \"/\" & the visible of card button \"Add\" & \"/\" & card field (the number of card fields)"));
		check(hz.code == 0 && hz.out.equals("on openCard\n  set the stepRate of this card to 60\n  gdEnter\n  gdPartShow \"field 1\", false\n  gdPartShow \"button 2\", false\n"
			+ "  gdCard_main\n  gdShown\n  gdUiShown\nend openCard\n\non closeCard\n  gdCardClear \"node:/root/Counter\"\n  gdPartShow \"field 1\", true\n  gdPartShow \"button 2\", true\n  pass closeCard\nend closeCard\n\n"
			+ "on stepFrame dt\n  gdFrame dt\nend stepFrame\n\non mouseDown\n  gdUiMouse true\nend mouseDown\n\non mouseUp\n  gdUiMouse false\nend mouseUp\n"
			+ "Score: 0/Add/false/true\nScore: 5/false\nScore: 10/true/\nfalse/false/Add\n"),
			"$Score (a member), %Score and $Add the same live nodes; _ready names them and hides the score, Add calls _on_add: [" + hz.out + "] " + hz.err);
		liveScene(work);
		System.out.println("GodotInteropTest: the game's scripts run on the cards of its scenes without Godot (no card pictures; nodes bound to parts, the scene's button connections)");
	}

	/**
	 * A game laid out in its scene under a permissive licence (GODOT-INTEROP-SPEC-ja.md §9.6.1): tests/data/godot/dodger
	 * (MIT) has its scripts converted with its copyright kept at the head of the stack's script and its licence in the ledger;
	 * as the card opens its nodes become the game's, the root's exported PackedScene read; a Timer's timeout makes rocks
	 * (RigidBody2D with a VisibleOnScreenNotifier2D) on a PathFollow2D's point; they fall, and the Area2D's body_entered ends
	 * the game, freeing them with call_group.
	 */
	static void liveScene(Path work) throws Exception {
		Path proj = work.resolve("dodger");
		CliSession.copyTree(root.resolve("tests/data/godot/dodger"), proj);
		Path stack = work.resolve("Dodger.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString());
		check(r.code == HzCli.OK && r.out.contains("2 scripts, 16 of 16 lines run (100 %)") && r.out.contains("6 nodes are made the game's as the card opens")
			&& !r.out.contains("nodes not made into anything yet"), "the MIT game's scripts converted: " + r.out + r.err);
		String xml;
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) {
			xml = new String(z.getInputStream(z.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8).replace("&quot;", "\"");
		}
		check(xml.contains("-- Made from the GDScript of \"Dodger\" (MIT).\n-- Copyright (c) 2026 Test Author\n-- The licence's text is kept in the stack's asset ledger (Credits).\n")
			&& xml.contains("script:stack") && xml.contains("Permission is hereby granted"), "the copyright at the head of the stack's script, the licence in the ledger");
		HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", String.join("\n",
			"global gdErrors, gdNodes, gdObjects, main_score, main_over, main_rock_scene",
			"put main_rock_scene & \"/\" & gdObjects[gdNodes[\"node:/root/Main/RockTimer\"]][\"@class\"] & \"/\" & gdObjects[gdNodes[\"node:/root/Main/Ship\"]][\"@class\"]",
			"repeat 40 times",
			"  gdFrame 1/60",
			"end repeat",
			"put gdNGroup(\"rocks\") into g",
			"put main_score & \"/\" & main_over & \"/\" & gdLen(g) & \"/\" & gdObjects[g[0]][\"@class\"] & \"/\" & gdObjects[g[0]][\"position\"] & \"/\" & gdObjects[gdNodes[\"node:/root/Main/Score\"]][\"text\"] & \"/\" & gdErrors",
			"repeat 30 times",
			"  gdFrame 1/60",
			"end repeat",
			"put main_score & \"/\" & main_over & \"/\" & gdLen(gdNGroup(\"rocks\")) & \"/\" & gdObjects[gdNodes[\"node:/root/Main/Score\"]][\"text\"] & \"/\" & gdErrors"));
		check(hz.code == 0 && hz.out.equals("res://rock.tscn/Timer/Area2D\n1/false/1/RigidBody2D/160,100/1/\n1/true/0/Over/\n"),
			"a rock half way along the top edge, falling at 600 a second; the ship it reaches ends the game and the rocks go: [" + hz.out + "] " + hz.err);
		System.out.println("GodotInteropTest: an MIT game laid out in its scene plays: its copyright kept, its nodes the game's as the card opens (timers, rigid bodies, an area, a path, groups)");
	}

	/**
	 * A scene's backdrop (GODOT-NODES-SPEC-ja.md §7.6): a TextureRect over the whole card, the first thing drawn, with no
	 * script, becomes the card's picture (stretched to the card); the label over it stays a field.
	 */
	/**
	 * Stage 3 of GODOT-NODES-SPEC-ja.md without Godot. tests/data/godot/timed (§9.4): a timer, a tween, the next frame, a
	 * signal and a function that waits, each awaited in turn, and two Timer nodes, all moved on by gdFrame.
	 * tests/data/godot/bodies (§9.5): a TileMapLayer the script fills (drawn by a spawned tileset2D and tileLayer2D), a
	 * CharacterBody2D that falls onto a StaticBody2D, slides off onto the tiles and stops at a wall cell.
	 */
	static void stage3(Path work) throws Exception {
		Path proj = work.resolve("timed");
		CliSession.copyTree(root.resolve("tests/data/godot/timed"), proj);
		Path stack = work.resolve("Timed.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("2 scripts, 43 of 43 lines run (100 %)"), "the timed game made: " + r.out + r.err);
		String steps = "put empty into s\nrepeat with i = 0 to gdLen(main_steps) - 1\n  put main_steps[i] & \"/\" after s\nend repeat\n";
		HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", "global main_steps, main_ticks, main_box, Bus_jobs, gdErrors, gdObjects\n"
			+ "repeat 20 times\n  gdFrame 0.1\nend repeat\n" + steps
			+ "put s & \"|\" & main_ticks & \"|\" & gdLen(Bus_jobs) & \"|\" & (gdObjects[main_box][\"@class\"] is empty) & \"|\" & gdErrors");
		check(hz.code == 0 && hz.out.equals("start/once/timer 3/tween 100/heard/job done start/|3|1|true|\n"),
			"each await goes on when its timer, tween, frame or signal comes; the ticker stops at 3, the box freed by a timer: [" + hz.out + "] " + hz.err);
		proj = work.resolve("bodies");
		CliSession.copyTree(root.resolve("tests/data/godot/bodies"), proj);
		Files.copy(root.resolve("tests/data/godot/made/art/tiles.png"), proj.resolve("tiles.png"));
		stack = work.resolve("Bodies.hzb");
		r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("1 script, 50 of 50 lines run (100 %)") && !r.out.contains("is not made yet"), "the bodies game made: " + r.out + r.err);
		hz = HzCliTest.hz(work, "run", stack.toString(), "-e", "global main_steps, main_box, gdErrors, gdObjects\n"
			+ "repeat 60 times\n  gdFrame 0.05\nend repeat\n" + steps
			+ "put s & \"|\" & gdObjects[main_box][\"position\"] & \"|\" & gdErrors\n"
			+ "put the tile of cell 12,9 of tileLayer2D 1 & \"/\" & the tile of cell 11,9 of tileLayer2D 1 & \"/\" & the tile of cell 3,10 of tileLayer2D 1 & \"/\" & the origin of tileLayer2D 1");
		check(hz.code == 0 && hz.out.equals("block/floor/wall 0/|184,152|\n2/0/2/0,0\n"),
			"the box lands on the block, slides onto the floor of tiles and stops at the wall cell; the cells drawn: [" + hz.out + "] " + hz.err);
	}

	/**
	 * Stage 4 (GODOT-NODES-SPEC-ja.md §12). tests/data/godot/stage4: an AnimationPlayer sliding a box (its end heard), a file
	 * written to user:// and read back, a CONNECT_ONE_SHOT connection emitted twice, sort_custom, groups and find_children,
	 * Area2D overlaps, a SpriteFrames .tres of AtlasTextures (its sheet made here), bits, a Rect2i's centre, trim_prefix,
	 * call_deferred("hide") and get_tree().quit() made into a handler that closes the stack.
	 */
	static void stage4(Path work) throws Exception {
		Path proj = work.resolve("stage4");
		CliSession.copyTree(root.resolve("tests/data/godot/stage4"), proj);
		java.awt.image.BufferedImage sheet = new java.awt.image.BufferedImage(16, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 8; y++) for (int x = 0; x < 16; x++) sheet.setRGB(x, y, x < 8 ? 0xFFFF0000 : 0xFF0000FF);
		javax.imageio.ImageIO.write(sheet, "png", proj.resolve("sheet.png").toFile());
		Path stack = work.resolve("Stage4.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("1 script, ") && r.out.contains("lines run (100 %)"), "the stage 4 game made: " + r.out + r.err);
		String steps = "put empty into s\nrepeat with i = 0 to gdLen(main_steps) - 1\n  put main_steps[i] & \"/\" after s\nend repeat\n";
		HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", "global main_steps, main_box, main_pings, main_hits, gdErrors, gdObjects\n"
			+ "repeat 15 times\n  gdFrame 0.1\nend repeat\n" + steps
			+ "put s & \"|\" & main_pings & \"|\" & main_hits & \"|\" & gdObjects[main_box][\"position\"] & \"|\" & gdObjects[main_box][\"visible\"] & \"|\" & gdErrors\n"
			+ "put (\"doMenu \" & quote & \"Quit HyperCard\" & quote) is in the script of this stack");
		check(hz.code == 0 && hz.out.equals("kept/[3, 2, 1]/2/3/2/false/2/7/16/3,3/9/slid/|1|2|100,40|false|\ntrue\n"),
			"the file read back, sorted, grouped, found, the frames counted, the bits, the centre, the prefix, the slide's end; one ping; "
			+ "two areas meet each other; the box slid and hidden; quit closes the stack: [" + hz.out + "] " + hz.err);
		System.out.println("GodotInteropTest: stage 4 (animations, user:// files, one-shot connections, sorting, groups, areas, frames, quit)");
	}

	/**
	 * Stage 5 (GODOT-NODES-SPEC-ja.md §13): tests/data/godot/stage5, a 3D game whose script makes a floor, a box, a camera, a light,
	 * a body that falls and a scrolled list. The answers are Godot 4.7.2's (run headless at 60 fps): an action made as it runs
	 * (InputMap), AABB's has_point and intersects_segment (null: none), a vector's parts set by their number, the camera's
	 * forward (-basis.z), a SurfaceTool mesh's surfaces, a dictionary of 300 cells asked has and get, a script's function
	 * called through a table of scripts; the list's rows clipped by the ScrollContainer and scrolled to the focused one
	 * (follow_focus: 66, the rows 31 high as Godot makes a button); the body on the floor (y 1, a capsule's half height).
	 */
	static void stage5(Path work) throws Exception {
		Path proj = work.resolve("stage5");
		CliSession.copyTree(root.resolve("tests/data/godot/stage5"), proj);
		Path stack = work.resolve("Stage5.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("3 scripts, ") && r.out.contains("lines run (100 %)"), "the stage 5 game made: " + r.out + r.err);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", String.join("\n",
			"global main_steps, main_body, main_rows, gdErrors, gdObjects",
			"repeat 3 times", "  gdFrame 0.0166", "end repeat",
			"put empty into s", "repeat with i = 0 to gdLen(main_steps) - 1", "  put main_steps[i] & \"/\" after s", "end repeat",
			"put s & \"|\" & gdActionKeys(\"go\") & \"|\" & gdObjects[main_rows[3]][\"@gcut\"] & \",\" & gdObjects[main_rows[0]][\"@gcut\"]",
			"gdNFocus main_rows[3]", "gdFrame 0.0166",
			"put gdObjects[gdObjects[main_rows[0]][\"@parent\"]][\"@parent\"] into sc",
			"put gdObjects[sc][\"scroll_vertical\"] && gdObjects[main_rows[3]][\"@gcut\"] && gdObjects[main_rows[0]][\"@gcut\"] && gdObjects[gdObjects[main_rows[0]][\"@parent\"]][\"size\"]",
			"repeat 120 times", "  gdFrame 0.0166", "end repeat",
			"put item 1 of gdObjects[main_body][\"position\"] & \",\" & (abs(item 2 of gdObjects[main_body][\"position\"] - 1) < 0.05) & \",\" & item 3 of gdObjects[main_body][\"position\"] && gdObjects[main_body][\"@floor\"] & \"|\" & gdErrors"));
		check(hz.code == 0 && hz.out.equals("true/true/0,1,1/true/10,20,30/0,-.39,-.92/1/true/-1/blue/|g|true,false\n66 false true 100,171\n0,true,0 true|\n"),
			"the action made, the box's AABB, the parts by number, the camera's forward, the mesh, the cells, the table's script; "
			+ "the rows clipped and scrolled to the focused one; the body on the floor, as Godot: [" + hz.out + "] " + hz.err);
		System.out.println("GodotInteropTest: stage 5 (3D nodes, physics, actions made as the game runs, AABB, surfaces, a scrolled list)");
	}

	/**
	 * A SpringArm3D whose script turns it (FOLLOW-CAMERA-3D-SPEC-ja.md §8): tests/data/godot/arm, a player that walks along x and
	 * turns its arm 0.01 a step round and 0.005 down, 6 m long after ten steps. Its Camera3D is the import's camera3D that follows
	 * the game's own copy of the player's mesh; the arm's turn and length are its followYaw, followPitch and followDistance.
	 */
	static void arm(Path work) throws Exception {
		Path proj = work.resolve("arm");
		CliSession.copyTree(root.resolve("tests/data/godot/arm"), proj);
		Path stack = work.resolve("Arm.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("SpringArm3D became camera3D \"Cam\" following \"Body\"") && r.out.contains("lines run (100 %)"),
			"the arm's game made: " + r.out + r.err);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", String.join("\n",
			"global gdErrors", "put the followYaw of camera3D \"Cam\" & \",\" & the followPitch of camera3D \"Cam\" into s",
			"repeat 20 times", "  gdFrame 0.0166", "end repeat",
			"put s && (char 1 to 10 of the followTarget of camera3D \"Cam\") && the followYaw of camera3D \"Cam\" & \",\" & the followPitch of camera3D \"Cam\" & \",\" "
				+ "& the followDistance of camera3D \"Cam\" & \",\" & the followAvoid of camera3D \"Cam\" && the camera of this card & \"|\" & gdErrors"));
		check(hz.code == 0 && hz.out.equals("0,20 gdFollowed 11.4592,25.7296,6,true Cam|\n"),
			"the camera follows the game's player; the arm turned and made longer by the script is its followYaw, followPitch and followDistance: ["
			+ hz.out + "] " + hz.err);
		System.out.println("GodotInteropTest: a SpringArm3D turned by the game's script is its camera's followYaw, followPitch and followDistance");
	}

	/**
	 * Key colours (GODOT-NODES-SPEC-ja.md §11). tests/data/godot/keyed: a sheet on a magenta background (made here), drawn by two
	 * sprites, one with a ShaderMaterial whose key_background the script turns on: that sprite's keyColor is the background's
	 * colour the import found (backgroundKey), the other's none. Then a stack's keyed sprite exported to Godot (key_colors).
	 */
	static void keyed(Path work) throws Exception {
		// (the background's colours from a picture's edges: one plain colour with noise; none when the edges are clear)
		java.awt.image.BufferedImage sheet = new java.awt.image.BufferedImage(40, 40, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 40; y++) for (int x = 0; x < 40; x++)
			sheet.setRGB(x, y, x >= 10 && x < 30 && y >= 10 && y < 30 ? 0xFF2040C0 : (x + y) % 2 == 0 ? 0xFFFF00FF : 0xFFF404F4);
		String key = GodotProjectImport.backgroundKey(sheet);
		check(key != null && key.matches("2(49|50),2,2(49|50)\n([6-9]|1[0-2])\n[4-6]"), "the magenta background found: " + key);
		java.awt.image.BufferedImage clear = new java.awt.image.BufferedImage(40, 40, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		clear.setRGB(20, 20, 0xFF000000);
		check(GodotProjectImport.backgroundKey(clear) == null, "clear edges: no background");
		Path proj = work.resolve("keyed");
		CliSession.copyTree(root.resolve("tests/data/godot/keyed"), proj);
		javax.imageio.ImageIO.write(sheet, "png", proj.resolve("sheet.png").toFile());
		Path stack = work.resolve("Keyed.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("1 script, ") && r.out.contains("lines run (100 %)"), "the keyed game made: " + r.out + r.err);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", "global main_hero, main_plain, gdErrors, gdObjects\n"
			+ "gdFrame 0.1\ngdFrame 0.1\n"
			+ "put gdObjects[main_hero][\"@sprite\"] into h\nput gdObjects[main_plain][\"@sprite\"] into p\n"
			+ "put the keyColor of sprite id h & \"|\" & the keyTolerance of sprite id h & \"|\" & the keyFeather of sprite id h & \"|\" & (p is empty) & \"|\" & gdErrors");
		check(hz.code == 0 && hz.out.matches("2(49|50),2,2(49|50)\\|([6-9]|1[0-2])\\|[4-6]\\|true\\|\n"),
			"the hero's material takes the background out (a sprite with its keyColor), the plain one is drawn as it is (a shape): [" + hz.out + "] " + hz.err);
		// (a stack's keyed sprite in Godot: its key colours, tolerance and feather on the HZSprite node)
		Path gp = work.resolve("sprite-key-godot");
		GodotExport.export(root.resolve("tests/data/formats/sprite-key.hzb").toFile(), gp.toFile(), false);
		StringBuilder scenes = new StringBuilder();
		try (java.util.stream.Stream<Path> all = Files.walk(gp)) {
			for (Path f : (Iterable<Path>) all.filter(f -> f.toString().endsWith(".tscn"))::iterator) scenes.append(Files.readString(f));
		}
		check(scenes.indexOf("key_colors = PackedStringArray(\"255,0,255\", \"241,241,241\")") >= 0 && scenes.indexOf("key_tolerance = 12") >= 0
			&& scenes.indexOf("key_feather = 20") >= 0, "the key exported to Godot");
		System.out.println("GodotInteropTest: a sprite whose shader takes its sheet's background out gets its keyColor; exported to Godot");
	}

	static void backdrop(Path work) throws Exception {
		Path proj = work.resolve("backdrop");
		CliSession.copyTree(root.resolve("tests/data/godot/backdrop"), proj);
		Path stack = work.resolve("Backdrop.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("main.tscn → card \"Main\" (1 object)") && r.out.contains("Back: the picture over the whole card made the card's picture"),
			"the backdrop made the card's picture: " + r.out + r.err);
		Map<String, byte[]> zip = new TreeMap<>();
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack.toFile())) {
			for (java.util.zip.ZipEntry e : java.util.Collections.list(z.entries())) if (!e.isDirectory()) zip.put(e.getName(), z.getInputStream(e).readAllBytes());
		}
		String xml = new String(zip.get("_stack.xml"), StandardCharsets.UTF_8);
		java.awt.image.BufferedImage pic = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(zip.get("BMAP_3001.png")));
		check(xml.contains("<bitmap>BMAP_3001.png</bitmap>") && !xml.contains("<button") && pic.getWidth() == 320 && pic.getHeight() == 180,
			"the card's picture is the backdrop stretched to the card, no button for it: " + zip.keySet() + "\n" + xml);
		System.out.println("GodotInteropTest: a scene's backdrop over the whole card made the card's picture");
	}

	/**
	 * What _draw draws (GODOT-NODES-SPEC-ja.md stage 1): spawned shapes and fields kept from step to step (a part changed only
	 * when what it draws changes), the text over the shapes (spawned again over a shape added after it, in the same step), a picture the
	 * script preloads kept as a stack property, a SystemFont's names, a ConfigFile in the save data, _notification, + of
	 * values whose type the script does not give, and a drawing that waits as long as the one before took.
	 */
	static void drawn(Path work) throws Exception {
		Path proj = work.resolve("drawn");
		CliSession.copyTree(root.resolve("tests/data/godot/drawn"), proj);
		Path stack = work.resolve("Drawn.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("1 script, 43 of 43 lines run (100 %)") && r.out.contains("tick.wav → sound \"tick\"") && !r.out.contains("is not made yet"), "the drawing game made: " + r.out + r.err);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", String.join("\n",
			"global gdErrors, gdDrawNext, main_away",
			"gdFrame 0.016",
			"put the number of card shapes & \"/\" & the number of card fields",
			"put 0 into gdDrawNext",
			"gdFrame 0.016",
			"put the number of card shapes & \"/\" & the number of card fields & \"/\" & gdErrors",
			"repeat with i = 1 to 4",
			"  put the kind of card shape i && the rect of card shape i && the fill of card shape i && the stroke of card shape i && (the texture of card shape i is not empty)",
			"end repeat",
			"get the rect of card field 1",
			"put card field 1 && the textFont of card field 1 && the textSize of card field 1 && item 1 to 2 of it && item 4 of it && the lockText of card field 1",
			"put the gdPicture1Size of this stack && (the gdPicture1 of this stack is not empty)",
			"put the milliseconds + 100000 into gdDrawNext",
			"gdFrame 0.016",
			"put the rect of card shape 3",
			"put 0 into gdDrawNext",
			"gdFrame 0.016",
			"put the rect of card shape 3 && the number of card shapes",
			"main_keep 70",
			"put 0 into gdDrawNext",
			"gdFrame 0.016",
			"put card field 1 && the number of card fields",
			"put the savedValue of \"user://best.cfg\"",
			"gdNotify 2017",
			"put main_away & \"/\" & gdErrors",
			// sounds: a tone's samples as a WAV, played at -6 dB; a sound file the import made a stack sound, looping, muted and back
			"global gdObjects, gdAudioLoop, main_beep, main_music",
			"main_tone",
			"put gdAudioData(gdObjects[main_beep][\"stream\"]) into w",
			"get binaryDecode(\"a4ia4a4issiissa4is4\", w, r, n, wv, f, z, p, c, rate, bps, al, bits, d, dn, s1, s2, s3, s4)",
			"put the length of w && r && n && rate && bits && dn && s1 && s2 && s3 && s4",
			"put gdObjects[main_beep][\"@playing\"] && gdObjects[main_beep][\"@loud\"] && the playLoudness",
			"put the gdSoundLoops of this stack",
			"main_start_music",
			"put gdAudioData(gdObjects[main_music][\"stream\"]) && gdObjects[gdObjects[main_music][\"stream\"]][\"loop_mode\"] && (gdAudioLoop[\"Master\"] is main_music)",
			"main_mute true",
			"put gdObjects[main_music][\"@playing\"] && gdObjects[main_music][\"@loud\"]",
			"main_mute false",
			"put gdObjects[main_music][\"@playing\"] && gdObjects[main_music][\"@loud\"]",
			"main_stop_music",
			"put gdObjects[main_music][\"@playing\"] & \"/\" & gdAudioLoop[\"Master\"] & \"/\" & gdErrors"));
		check(hz.code == 0 && hz.out.equals("4/1\n4/1/\n"
			+ "rectangle 10,20,110,60 #FF20304A none false\nrectangle 10,20,110,60 none #FFFFFFFF false\n"
			+ "ellipse 52,42,68,58 #FFFF8000 none false\nrectangle 200,40,232,72 none none true\n"
			+ "Best 0 SansSerif 18 17,105 134 true\n32,32 true\n52,42,68,58\n72,42,88,58 4\nBest 70 1\n{\"record/best\": 70}\n1/\n"
			+ "52 RIFF 44 8000 16 8 -300 -100 100 300\ntrue 50 100\ntick\ntick 1 true\ntrue 0\ntrue 100\nfalse//\n"),
			"_draw as spawned shapes and a field over them; the spot moves each step, drawn again only when the wait is over; "
			+ "the best score in the save data; sounds made from samples and a sound file played with play: [" + hz.out + "] " + hz.err);
		System.out.println("GodotInteropTest: _draw made into shapes and fields there while the card is shown, a ConfigFile in the save data, sounds played with play");
	}

	/**
	 * The Godot editor plugin (GODOT-INTEROP-SPEC-ja.md §11.3, G5), on the stack made() made: the export turns it on, the
	 * editor loads it without a word and .hts becomes one of its text files. What its dock does (tests/data/godot/stacktools.gd
	 * runs it without the editor): a card added after the first with the background, an edited .hts made into its .hz.gd by
	 * hz as the export makes it (without hz: said to be made when the project goes back). The card added, the cards put in a
	 * new order in stack.tres and the script come back into the stack.
	 */
	static void plugin(Path work, String exe) throws Exception {
		Path stack = work.resolve("Garden.hzb"), proj = work.resolve("plugin");
		GodotExport.export(stack.toFile(), proj.toFile(), false);
		check(read(proj.resolve("project.godot")).contains("\n[editor_plugins]\n\nenabled=PackedStringArray(\"res://addons/hyperzebra/plugin.cfg\")\n"), "the export turns the plugin on");
		String out = run(work, exe, "--headless", "--path", proj.toString(), "--import");
		check(clean(out), "Godot imports the project with the plugin on:\n" + out);
		out = run(work, exe, "--headless", "--editor", "--path", proj.toString(), "--quit-after", "300");
		check(clean(out), "the editor loads the plugin without a word:\n" + out);
		Path settings = null;
		try (java.util.stream.Stream<Path> w = Files.walk(godotHome)) {
			for (Path f : (Iterable<Path>) w::iterator) if (f.getFileName().toString().matches("editor_settings-[\\d.]+\\.tres")) settings = f;
		}
		check(settings != null && read(settings).matches("(?s).*\ndocks/filesystem/textfile_extensions = \"[^\"\n]*,hts\".*"),
			"the plugin makes .hts one of the editor's text files: " + (settings == null ? "no editor settings" : read(settings)));

		// the dock's work: a card added, a script made again (without hz, then with it)
		String src = "on mouseUp\n  put \"go\" into msg\n  go next card\nend mouseUp";
		Files.writeString(proj.resolve("stack/cards/3001/button-4.hts"), src + "\n");
		out = run(work, exe, "--headless", "--path", proj.toString(), "--script", tool("stacktools.gd"), "--", "add:Bonus:2305:0",
			"hz:", "compile:res://stack/cards/3001/button-4.hts", "hz:" + root.resolve("tools/cli/hz").toAbsolutePath(), "compile:res://stack/cards/3001/button-4.hts", "cards");
		check(clean(out) && out.contains("STACKTOOLS done"), "the dock's work runs:\n" + out);
		java.util.regex.Matcher added = java.util.regex.Pattern.compile("ADDED (\\d+) res://stack/cards/(\\d+)/card\\.tscn 1\n").matcher(out);
		check(added.find() && added.group(1).equals(added.group(2)), "a card added after the first:\n" + out);
		String id = added.group(1);
		check(out.contains("CARDS 3001:Title," + id + ":Bonus,3002:Stage2D,3003:Stage3D\n"), "in the stack's list:\n" + out);
		check(out.contains("COMPILED not button-4.hts: "), "without hz the script is not made here, and that is said:\n" + out);
		check(out.contains("COMPILED ok wrote " + proj.resolve("stack/cards/3001/button-4.hz.gd").toRealPath()) || out.contains("COMPILED ok wrote " + proj.resolve("stack/cards/3001/button-4.hz.gd")),
			"with hz the .hz.gd is made again:\n" + out);
		List<String> scripts = new ArrayList<>();
		try (java.util.stream.Stream<Path> w = Files.walk(proj.resolve("stack"))) {
			for (Path f : (Iterable<Path>) w::iterator) if (f.toString().endsWith(".hts")) scripts.add(read(f));
		}
		String made = GodotScriptCompiler.compile(src, "HZButton", "cards/3001/button-4.hts", GodotScriptCompiler.handlersOfBuiltins(scripts)).gdscript;
		check(read(proj.resolve("stack/cards/3001/button-4.hz.gd")).equals(made), "the .hz.gd as the export makes it:\n" + read(proj.resolve("stack/cards/3001/button-4.hz.gd")));
		// the cards in a new order (Stage3D before Stage2D), as the inspector would leave stack.tres
		Path tres = proj.resolve("stack/stack.tres");
		String t = read(tres);
		String t2 = t.replace("card_ids = PackedInt32Array(3001, " + id + ", 3002, 3003)", "card_ids = PackedInt32Array(3001, " + id + ", 3003, 3002)")
			.replace("\"res://stack/cards/3002/card.tscn\", \"res://stack/cards/3003/card.tscn\"", "\"res://stack/cards/3003/card.tscn\", \"res://stack/cards/3002/card.tscn\"")
			.replace("\"Stage2D\", \"Stage3D\"", "\"Stage3D\", \"Stage2D\"");
		check(!t2.equals(t), "stack.tres as Godot saved it:\n" + t);
		Files.writeString(tres, t2);
		out = run(work, exe, "--headless", "--path", proj.toString(), "--import");
		check(clean(out), "Godot imports the project with the card added:\n" + out);
		out = run(work, exe, "--headless", "--path", proj.toString(), "--script", tool("loadall.gd"));
		check(clean(out) && out.contains("LOADALL") && !out.contains("NOT "), "the card added and the script made load:\n" + out);

		// back into the stack
		Path back = work.resolve("Garden-back.hzb");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), "--into", stack.toString(), back.toString());
		check(r.code == HzCli.OK && r.out.contains("cards/" + id + "/card.tscn: a card added in Godot") && r.out.contains("godot\tcards/3001/button-4.hts")
			&& r.out.contains("godot\tstack.xml") && !r.out.contains("changed by hand"), "the card, its place and the script come back (the .hz.gd the plugin made is not one changed by hand): " + r.out + r.err);
		r = HzCliTest.hz(work, "run", back.toString(), "-e", "put empty into l\nrepeat with i = 1 to the number of cards\n  put the short name of card i & \",\" after l\nend repeat\nput l",
			"-e", "go card \"Bonus\"\nput the short id of this card & \",\" & the short id of this background", "--eval", "the script of card button \"Start\" of card 1");
		check(r.code == 0 && r.out.equals("Title,Bonus,Stage3D,Stage2D,\n" + id + ",2305\n" + src + "\n"), "the stack has them: [" + r.out + "] " + r.err);
		Path again = work.resolve("plugin-again");
		GodotExport.export(back.toFile(), again.toFile(), false);
		check(read(again.resolve("stack/cards/3001/button-4.hz.gd")).equals(made), "exported again, the same .hz.gd the plugin made");
		System.out.println("GodotInteropTest: the editor plugin loads; its dock adds a card and makes a .hts into GDScript; both come back (card " + id + ", the new order)");
	}

	/** A node's section of a scene (its [node] line to the next section), "" none */
	static String nodeSection(String scene, String name) {
		int a = scene.indexOf("[node name=\"" + name + "\"");
		if (a < 0) return "";
		int b = scene.indexOf("\n[", a + 1);
		return scene.substring(a, b < 0 ? scene.length() : b + 1);
	}

	/** The id of a scene's ext_resource of a path */
	static String extId(String scene, String path) {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("path=\"" + java.util.regex.Pattern.quote(path) + "\" id=\"([^\"]+)\"").matcher(scene);
		return m.find() ? m.group(1) : "?";
	}

	/**
	 * The stack's own translations (Languages/<tag>.po, StackLanguages; GODOT-INTEROP-SPEC-ja.md §15 G3) in HyperZebra (hz run
	 * --lang en-US) and in Godot (its locale en_US): localizedText the same (the most specific catalog first, an indent kept,
	 * templates and their values two levels deep, fuzzy, empty and context entries left out, line by line, {n} values), the
	 * scripts still seeing the own names and texts; and what Godot draws: a button's name, a locked field line by line (a
	 * translation's returns as spaces, blank lines as they are) as HyperZebra's StackShown, an unlocked field its own text
	 */
	static void languages(Path work, String exe) throws Exception {
		Path st = work.resolve("Lang.hzb");
		Files.createDirectories(st.resolve("Languages"));
		Files.writeString(st.resolve("Languages/en.po"), String.join("\n",
			"msgid \"\"", "msgstr \"\"", "\"Content-Type: text/plain; charset=UTF-8\\n\"", "",
			"msgid \"はじめる\"", "msgstr \"Start\"", "", "msgid \"{1}位です！\"", "msgstr \"You are number {1}!\"", "",
			"msgid \"剣士\"", "msgstr \"Swordsman\"", "", "msgid \"{1}の攻撃！\"", "msgstr \"{1} attacks!\"", "",
			"msgid \"▶ {1}\"", "msgstr \"> {1}\"", "", "msgid \"もどる\"", "msgstr \"Back\"", "",
			"#, fuzzy", "msgid \"あいまい\"", "msgstr \"Fuzzy\"", "", "msgctxt \"menu\"", "msgid \"ファイル\"", "msgstr \"File\"", "",
			"msgid \"空\"", "msgstr \"\"", "", "msgid \"二行\"", "msgstr \"\"", "\"Two\\n\"", "\"lines\"", "",
			"msgid \"値 {1} と {2}\"", "msgstr \"{2} and {1}\"", ""), StandardCharsets.UTF_8);
		Files.writeString(st.resolve("Languages/en-US.po"), String.join("\n",
			"msgid \"もどる\"", "msgstr \"Go back\"", ""), StandardCharsets.UTF_8);
		String script = String.join("\n", "on langChecks",
			"  put localizedText(\"はじめる\") && localizedText(\"もどる\") && localizedText(\"  はじめる　\")",
			"  put localizedText(\"7位です！\") && localizedText(\"{1}位です！\", 12) && localizedText(\"剣士の攻撃！\") && localizedText(\"▶ 剣士の攻撃！\")",
			"  put localizedText(\"あいまい\") && localizedText(\"ファイル\") && localizedText(\"空\") && localizedText(\"値 {1} と {2}\", \"a\", \"b\")",
			"  put localizedText(\"はじめる\" & return & \"剣士\" & return & \"ないもの\") into t", "  replace return with \"|\" in t", "  put t",
			"  put localizedText(\"二行\") into t", "  replace return with \"|\" in t", "  put t",
			"  put localizedText(\"{2}-{1}-{3}\", \"x\", \"y\") && localizedText(\"ないもの\")",
			"  put the short name of card button 1 && the number of card button \"はじめる\" && line 1 of card field 1",
			"  put \"lang done\"",
			"end langChecks",
			// (the typewriter, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4: the game clock stands still in both, so a reveal at
			// 1 character a second shows its first character at once and no more)
			"on revealChecks",
			"  set the shownChars of field \"Shown\" to 3",
			"  put the shownChars of field \"Shown\" && the revealing of field \"Shown\"",
			"  reveal field \"Shown\" at 1 chars per second from 2",
			"  put the shownChars of field \"Shown\" && the revealing of field \"Shown\"",
			"  set the shownChars of field \"Shown\" to -1",
			"  put the shownChars of field \"Shown\" && the revealing of field \"Shown\"",
			"  put the revealSpeed of field \"Shown\" && the revealPause of field \"Shown\" && \"[\" & the revealSound of field \"Shown\" & \"]\"",
			"  set the revealSpeed of field \"Shown\" to 12.5", "  set the revealPause of field \"Shown\" to \"。=1\"",
			"  put the revealSpeed of field \"Shown\" && the revealPause of field \"Shown\"",
			"  reveal field \"Shown\" at 1 chars per second", "  put \"other\" into field \"Shown\"",
			"  put the shownChars of field \"Shown\" && the revealing of field \"Shown\"",
			"  put \"reveal done\"",
			"end revealChecks");
		String parts = navPart("button", 1, "はじめる", 10, 10, 110, 40, "")
			+ navPart("button", 2, "▶ 剣士の攻撃！", 10, 50, 210, 80, "")
			+ navPart("field", 3, "Shown", 10, 90, 300, 200, "on revealDone\n  put \"revealDone\"\nend revealDone")
			+ navPart("field", 4, "Typed", 10, 210, 300, 260, "").replace("<lockText> <true /> </lockText>", "<lockText> <false /> </lockText>")
			+ "\t\t<content>\n\t\t\t<layer>card</layer>\n\t\t\t<id>3</id>\n\t\t\t<text>" + StackText.escape("はじめる\n7位です！\n\n　剣士\n二行\nないもの") + "</text>\n\t\t</content>\n"
			+ "\t\t<content>\n\t\t\t<layer>card</layer>\n\t\t\t<id>4</id>\n\t\t\t<text>はじめる</text>\n\t\t</content>\n";
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(script) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "One", "2000", parts) + "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--lang", "en-US", "--handler", "langChecks");
		List<String> want = lines(hz.out);
		check(hz.code == 0 && !want.isEmpty() && want.get(want.size() - 1).equals("lang done"), "the translation checks in HyperZebra: " + hz.out + hz.err);
		HzCliTest.Run rv = HzCliTest.hz(work, "run", st.toString(), "--handler", "revealChecks");
		List<String> wantReveal = lines(rv.out);
		check(rv.code == 0 && wantReveal.contains("reveal done"), "the typewriter checks in HyperZebra: " + rv.out + rv.err);
		Path lp = work.resolve("lang-godot");
		GodotExport.export(st.toFile(), lp.toFile(), false);
		check(Files.isRegularFile(lp.resolve("stack/files/Languages/en.po")), "the catalogs go with the project");
		run(work, exe, "--headless", "--path", lp.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", lp.toString(), "--script", tool("drive.gd"), "--", "locale:en_US", "msg:langChecks",
			"shown:はじめる", "shown:▶ 剣士の攻撃！", "shown:Shown", "shown:Typed", "locale:fr", "shown:はじめる", "shown:Shown",
			"msg:revealChecks");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the translation checks:\n" + out);
		List<String> got = new ArrayList<>(), shown = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (l.startsWith("SHOWN ")) shown.add(l.substring(6));
			else if (!got.isEmpty() || l.equals(want.get(0))) got.add(l);
		}
		List<String> all = new ArrayList<>(want);
		all.addAll(wantReveal);
		check(got.equals(all), "the same translations and typewriter in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", all));
		List<String> drawn = List.of("Start", "> Swordsman attacks!", "Start|You are number 7!||　Swordsman|Two lines|ないもの", "はじめる",
			"はじめる", "はじめる|7位です！||　剣士|二行|ないもの");
		check(shown.equals(drawn), "Godot draws the translations as HyperZebra's player does:\n" + shown + "\nnot\n" + drawn);
		System.out.println("GodotInteropTest: the stack's own translations and the typewriter are the same in Godot (" + all.size() + " lines)");
	}

	/**
	 * A stack converted from OpenXTalk (origin OXT, GODOT-INTEROP-SPEC-ja.md §17 「OXT から変換したスタック」) answers in Godot as
	 * in HyperZebra: script constants and locals (kept as the object's members while the interpreter runs a line: a switch
	 * that calls a handler changing them), local with values, try/catch/finally, a condition that is not true is false,
	 * empty against numbers, any/random with one choice still taking a number, preOpenCard before openCard, cancel, the
	 * points of a shape, itemOffset/lineOffset/wordOffset, a part's own properties, the number of groups, stack "name",
	 * textEncode/textDecode, base64 of binary data and the byte chunk, the itemDelimiter of each handler, group for panel
	 */
	static void oxtStacks(Path work, String exe) throws Exception {
		Path st = work.resolve("OxtChecks.hzb");
		Files.createDirectories(st);
		String script = """
			constant kSize = 104
			constant kName = "best.txt"
			constant kNeg = -3
			local sCount, sList
			local sCell
			on oxtChecks
			  put kSize && kName && kNeg && (kSize + 1)
			  put "[" & sCount & "]" && "[" & sList & "]"
			  bump
			  bump
			  put sCount
			  local a, b = 5, c = "x" & "y"
			  put "[" & a & "]" && b && c
			  repeat with i = 1 to 4
			    put i * 10 into sCell[i]
			  end repeat
			  put sCell[3] && the number of lines of the keys of sCell
			  put tLine("left", 2, 3) && tLine("right", 2, 3) && tLine("up", 2, 3) && tLine("down", 2, 3)
			  put fall(1) && fall(2) && fall(3) && noSel(5) && noSel(50)
			  try
			    doesNotExist 3
			    put "not here"
			  catch tErr
			    put "caught" && (tErr is not empty)
			  finally
			    put "finally"
			  end try
			  switch "go"
			    case "go"
			      bump
			      put "in switch" && sCount
			      put "s;" after sList
			      break
			  end switch
			  put "after switch" && sCount && sList
			  if empty then put "empty is true" else put "empty is false"
			  put (0 > empty) && (0 = empty) && (empty < 1) && (-1 < empty) && ("a" > empty)
			  set the randomSeed to 7
			  put any item of "5" && random(1) && random(100) && any item of "a,b,c"
			  put sPre
			  send "never" to me in 100 seconds
			  cancel the result
			  put "cancelled"
			  put the interpreter && the name of the interpreter && the xionName && (the version of the interpreter is the version) && (the long version of the interpreter is the long version)
			  do "put the interpreter && the name of the interpreter && the xionName && (the version of the interpreter is the xionVersion) && (the long version of the interpreter is the long version)"
			  set the points of card shape "Poly" to "10,10" & return & "50,10" & return & "30,41"
			  put the rect of card shape "Poly" && the path of card shape "Poly"
			  put itemOffset("c", "a,b,c") && lineOffset("x", "a" & return & "x") && wordOffset("b", "a b c") && itemOffset("z", "a,b")
			  put the cNote of card button "Note"
			  set the cNote of card button "Note" to "changed"
			  put the cNote of card button "Note" && the number of groups
			  put the short name of stack "OxtChecks"
			  put textEncode("aé" & return & "x", "UTF-8") into t
			  put the number of chars of t && charToNum(char 2 of t) && (char 4 of t is return) && base64Encode(t)
			  put textDecode(t, "UTF-8") is ("aé" & return & "x") && textDecode(base64Decode("5pel5pys"), "utf8")
			  put base64Encode(numToByte(0) & numToByte(255) & numToByte(128)) && byteToNum(byte 2 of base64Decode("AP+A"))
			  put the number of bytes of base64Decode("AP+A") && base64Encode(textEncode("ab" & return, "MacRoman"))
			  put base64Encode(textEncode("aé", "UTF-16")) && textDecode(textEncode("Zé", "UTF-16"), "UTF-16")
			  put 5 into byte
			  put byte + 1 && the last byte of "abc"
			  set the itemDelimiter to ";"
			  put ownDelimiter() && item 2 of "a;b,c"
			  set the itemDelimiter to comma
			  put (there is a group "Nope") && (there is a card group "Nope")
			  controls
			  put "oxt done"
			end oxtChecks
			-- controls, graphics and groups as OpenXTalk names them (Kanban Board, Easing Demo, Box2Dxt Platformer)
			command controls
			  put the number of controls && the number of graphics && the number of images && the number of controls of group "Grp"
			  put the short name of control 1 && the short name of control 2 && the short name of control 4
			  put word 1 to 3 of the long id of button "Note" && the id of button "Note" && word 1 to 3 of the long id of graphic "Poly"
			  put word 4 to 6 of the long id of button "Note" && word 1 to 3 of the long id of group "Grp"
			  put the short name of field "GF" of group "Grp" && the short name of button 1 of group "Grp"
			  put "Note" into tB
			  put the short name of button tB of me && the uMark of this stack
			  put the long id of this card into tC
			  put the number of controls of tC && the short name of this card of stack "OxtChecks"
			  put the number of items of the working screenRect && the number of items of line 1 of the working screenRects && the number of items of the screenLoc
			  create shape "Box"
			  put word 1 to 2 of it && the number of graphics && the style of graphic "Box"
			  set the style of graphic "Box" to "oval"
			  put the style of graphic "Box"
			  set the style of graphic "Box" to "roundrect"
			  put the style of graphic "Box"
			  set the filled of graphic "Box" to false
			  set the lineSize of graphic "Box" to 3
			  put the filled of graphic "Box" && the lineSize of graphic "Box"
			  delete control "Box"
			  put the number of graphics && (there is a graphic "Box")
			  put "one" into field "Hint"
			  put the formattedHeight of field "Hint" into h1
			  put "a long line of words that wraps in the narrow field more than once" into field "Hint"
			  put (the formattedHeight of field "Hint" > h1) && (the formattedWidth of field "Hint" <= 100) && (the formattedTop of char 60 of field "Hint" > 2)
			  set the topLeft of group "Grp" to 20,200
			  put the topLeft of button "GB" && the topLeft of field "GF" && the topLeft of graphic "GS"
			  copy group "Grp"
			  put word 1 of it && the number of groups && the number of controls
			  put word 3 of it into tCopy
			  delete group id tCopy
			  put the number of groups && the number of controls
			  delete group "Grp"
			  put the number of groups && the number of controls && (there is a button "GB")
			end controls
			function ownDelimiter
			  put item 1 of "x,y" into r
			  set the itemDelimiter to tab
			  return r
			end ownDelimiter
			local sPre
			on preOpenCard
			  put "pre" & sPre into sPre
			end preOpenCard
			on openCard
			  put sPre & "+open" into sPre
			end openCard
			command bump
			  add 1 to sCount
			  put sCount & "," after sList
			end bump
			function tLine pDir, pLine, pPlace
			  switch pDir
			    case "left"
			      return (pLine - 1) * 4 + pPlace
			    case "right"
			      return (pLine - 1) * 4 + 5 - pPlace
			    case "up"
			      return (pPlace - 1) * 4 + pLine
			    default
			      return (4 - pPlace) * 4 + pLine
			  end switch
			end tLine
			function fall p
			  local r
			  switch p
			    case 1
			    case 2
			      put "low" into r
			      break
			    default
			      put "other" into r
			  end switch
			  return r
			end fall
			function noSel n
			  switch
			    case n < 10
			      return "small"
			    case n < 100
			      return "middle"
			  end switch
			  return "big"
			end noSel
			""".replace("\t\t\t", "");
		String note = navPart("button", 1, "Note", 10, 10, 110, 40, "")
			.replace("\t\t</part>\n", "\t\t\t<userProps><p n=\"cnote\">hello</p></userProps>\n\t\t</part>\n");
		String poly = "\t\t<shape id=\"2\" name=\"Poly\" kind=\"polygon\" x=\"200\" y=\"40\" width=\"60\" height=\"40\" visible=\"true\""
			+ " path=\"M 0,40 L 30,0 L 60,40 Z\" text=\"\" font=\"SansSerif\" fontSize=\"24\" sides=\"5\" fill=\"#FF6FD6C4\" stroke=\"#FF000000\""
			+ " strokeWidth=\"2.0\" stretchTexture=\"false\" layer=\"0\"/>\n";
		// a field, and a group (OpenXTalk's word for a panel) of a button, a field and a graphic
		String inGroup = "\t\t\t<panel>10</panel>\n\t\t</part>\n";
		poly += navPart("field", 3, "Hint", 10, 60, 110, 80, "")
			+ navPart("button", 4, "GB", 10, 100, 60, 120, "").replace("\t\t</part>\n", inGroup)
			+ navPart("field", 5, "GF", 70, 100, 170, 120, "").replace("\t\t</part>\n", inGroup)
			+ "\t\t<shape id=\"6\" name=\"GS\" kind=\"rectangle\" x=\"180\" y=\"100\" width=\"40\" height=\"20\" visible=\"true\" layer=\"0\""
			+ " panel=\"10\" fill=\"#FFFFFFFF\" stroke=\"#FF000000\" strokeWidth=\"1.0\"/>\n"
			+ "\t\t<panel id=\"10\" name=\"Grp\" visible=\"true\" />\n";
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile origin=\"OXT\">\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<userProps><p n=\"umark\">7</p></userProps>\n\t\t<script></script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "")
			+ navLayer("card", 3001, "Checks", "2000", note + poly).replace("<script></script>\n\t</card>", "<script>" + StackText.escape(script) + "</script>\n\t</card>")
			+ "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--handler", "oxtChecks");
		List<String> want = lines(hz.out);
		check(hz.code == 0 && want.size() > 20 && want.get(want.size() - 1).equals("oxt done"), "the OXT checks in HyperZebra: " + hz.out + hz.err);
		// (what OpenXTalk answers: the controls and groups of the card, a graphic's style, filled and lineSize, a group moved, copied
		// and deleted with its controls)
		for (String line : List.of("6 2 0 3", "button id 1 1 graphic id 2", "GF GB", "Note 7", "6 Checks", "4 4 2", "shape id 3 rectangle", "oval",
				"roundrect", "false 3", "2 false", "true true true", "20,200 80,200 190,200", "panel 2 9", "1 6", "0 3 false"))
			check(want.contains(line), "HyperZebra answers " + line + " in the OXT checks:\n" + hz.out);
		Path op = work.resolve("oxt-godot");
		GodotExport.Result r = GodotExport.export(st.toFile(), op.toFile(), false).result;
		check(r.count("unsupported") == 0, "every line of the OXT checks is converted: " + r.tsv());
		run(work, exe, "--headless", "--path", op.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", op.toString(), "--script", tool("drive.gd"), "--", "msg:oxtChecks");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the OXT checks:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0))) continue;
			got.add(l);
		}
		check(got.equals(want), "the same OXT answers in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", want));
		System.out.println("GodotInteropTest: a stack from OpenXTalk answers the same in Godot (" + want.size() + " lines)");
		oxtWords(work, exe);
	}

	/**
	 * OpenXTalk's words a converted stack uses (tests/data/oxt/OxtWords.hzb; GODOT-INTEROP-SPEC-ja.md §17): last control, last
	 * group, group 2, control i of a card's or group's long id in a variable, exists(), negative chunk numbers in delete, delete
	 * file and delete folder, deleting by those words. The stack script's oxtWords, oxtFiles and oxtDeletes answer the same in
	 * HyperZebra and Godot (tests/hts/oxt-words.test.hts checks HyperZebra's further); Godot deletes only the program's own
	 * files in user://, so a file elsewhere stays
	 */
	static void oxtWords(Path work, String exe) throws Exception {
		Path st = work.resolve("OxtWords.hzb");
		CliSession.copyTree(root.resolve("tests/data/oxt/OxtWords.hzb"), st);
		List<String> want = new ArrayList<>();
		for (String h : List.of("oxtWords", "oxtFiles", "oxtDeletes")) {
			HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--handler", h);
			check(hz.code == 0, "the OXT words in HyperZebra (" + h + "): " + hz.out + hz.err);
			want.addAll(lines(hz.out));
		}
		// (HyperZebra's answers, as OpenXTalk gives them: the controls in their stacking, the groups, control i of a card's and a
		// group's long id, exists, a long id read back, negative chunks from the end, files and folders, deleting)
		check(want.equals(List.of("Poly Last Last", "Poly,GS,Note,Hint,GB,GF,Last,", "Tail Grp Tail panel id 11", "GS Last", "Poly,GS,Note,",
				"FarShape Far Far", "1 button", "Poly Last", "GF GS 3", "true false true false true true", "true true true true false false", "Poly 3",
				"abc|abce|a,b|xyz|one", "oxt words done", "true", "[] false", "[can't delete that file]", "[can't delete that file] true", "[]",
				"[can't delete that file]", "1 6 false", "5", "0 3", "true", "false 2")),
			"HyperZebra's answers to the OXT words:\n" + String.join("\n", want));
		Path op = work.resolve("oxt-words-godot");
		GodotExport.Result r = GodotExport.export(st.toFile(), op.toFile(), false).result;
		check(r.count("unsupported") == 0, "every line of the OXT words is converted: " + r.tsv());
		run(work, exe, "--headless", "--path", op.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", op.toString(), "--script", tool("drive.gd"), "--", "msg:oxtWords", "msg:oxtFiles",
			"msg:oxtDeletes");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the OXT words:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0))) continue;
			got.add(l);
		}
		check(got.equals(want), "the same answers to the OXT words in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", want));
		// (a file outside the program's own files: Godot does not delete it)
		Path keep = work.resolve("keep-oxt.txt");
		Files.writeString(keep, "kept");
		out = run(work, exe, "--headless", "--path", op.toString(), "--script", tool("drive.gd"), "--",
			"msg:oxtKeep \"" + keep.toAbsolutePath().toString().replace('\\', '/') + "\"");
		check(clean(out) && out.contains("[can't delete that file]") && Files.exists(keep), "Godot deletes no file outside user://:\n" + out);
		System.out.println("GodotInteropTest: OpenXTalk's words answer the same in Godot (" + want.size() + " lines), a file outside user:// stays");
	}

	/**
	 * The lines made faster for Godot (GODOT-INTEROP-SPEC-ja.md §7.4) answer as in HyperZebra: elements of an array (put
	 * into, after and before one, nested keys, a global's and it's, add to one, a chunk of one, one not there), a 3D node
	 * named in a line (its properties, hide and show, there is a / there is not a, by number and by id), a chunk whose number
	 * is in parentheses, lines and items of a long text read again and again and after a change (the runtime keeps where
	 * the lines are), a field written and read in the same handler (Godot draws it once a frame), the stack's own handlers
	 * and functions, and & of texts; an element put into a text that is not an array stops the handler; and all of it is
	 * GDScript but the lines that make 3D nodes
	 */
	static void compiledForms(Path work, String exe) throws Exception {
		Path st = work.resolve("Fast.hzb");
		CliSession.deleteTree(st);
		Files.createDirectories(st);
		String script = String.join("\n",
			"on fastChecks",
			"  put \"a,b\" into t[1]", "  put \"x\" into t[\"k\"][\"j\"]", "  put \"z\" after t[1]", "  put \"<\" before t[1]",
			"  add 2 to t[3]", "  add 2 to t[3]",
			"  put item 2 of t[1] & \"|\" & t[1] & \"|\" & t[\"k\"][\"j\"] & \"|\" & t[3] & \"|\" & t[9] & \"|\" & the number of lines of the keys of t",
			"  global gArr", "  put empty into gArr", "  put 5 into gArr[\"q\"]", "  put gArr[\"q\"] + 1 into it", "  put it",
			"  put 7 into u[2]", "  get u", "  put u[2] * 3 into it[\"w\"]", "  put it[\"w\"] & \"/\" & it[2] & \"/\" & u[2] & \"/\" & gArr[\"q\"]",
			"  create model3D \"Box\"", "  set the position of model3D \"Box\" to 1,2,3", "  put the position of model3D \"Box\"",
			"  set the visible of model3D \"Box\" to false", "  put the visible of model3D \"Box\"", "  show model3D \"Box\"",
			"  put the visible of model3D 1", "  hide model3D 1", "  put the visible of model3D \"Box\"",
			"  put (there is a model3D \"Box\") && (there is a model3D \"Ghost\") && (there is not a light3D \"Lamp\")",
			"  create light3D \"Lamp\"", "  set the intensity of light3D 1 to 3", "  put the intensity of light3D \"Lamp\" && (there is not a light3D \"Lamp\")",
			"  if there is a model3D \"Box\" then put \"box here\"", "  if there is not a camera3D \"Eye\" then put \"no eye\"",
			"  put 2 into n", "  put char (n) of \"abcdef\" & (char 2 of \"xyz\") & word (n - 1) to n of \"a b c d\" & line (n) of (\"l1\" & return & \"l2\")",
			"  put empty into s", "  repeat with i = 1 to 600", "    put \"line\" && i & \",\" & i * 2 & return after s", "  end repeat",
			"  put line 300 of s & \"|\" & line 300 of s & \"|\" & item 2 of line 599 of s & \"|\" & the number of lines of s & \"|\" & the number of items of s",
			"  put line 1 of s & \"|\" & line 600 of s & \"|\" & line 601 of s & \"|\" & line 0 of s & \"|\" & line 3 to 4 of s",
			"  put the number of lines of (s & \"x\") & \"|\" & the number of lines of s & \"|\" & the number of words of line 9 of s",
			"  put \"a\" into line 2 of s", "  put line 2 of s & \"|\" & line 3 of s & \"|\" & line 2 of s & \"|\" & the number of lines of s",
			"  set the itemDelimiter to \"e\"", "  put item 2 of line 5 of s & \"|\" & item 2 of line 5 of s & \"|\" & the number of items of s",
			"  set the itemDelimiter to \",\"", "  put item 3 of s & \"|\" & item 3 of s & \"|\" & item 1200 of s",
			"  put \"one\" & return & \"two\" into field \"F\"", "  put the number of lines of field \"F\" & \"|\" & line 2 of field \"F\"",
			"  put \"three\" after field \"F\"", "  put field \"F\" into f", "  put line 1 of f & \"/\" & line 2 of f & \"/\" & the number of chars of field \"F\"",
			"  put twice(4) & \"|\" & twice(twice(1))", "  addOne 5", "  put the result", "  put \"a\" & \"b\" & 1 & 2.50 & empty & \"c\" && \"d\"",
			"  set the numberFormat to \"0.############\"", // (the last digits: what a small argument keeps, whole logarithms)
			"  put exp1(1e-10)*1e10 && exp1(1) && exp1(-50) && ln1(1e-10)*1e10 && ln1(1) && ln1(-0.5)",
			"  put log2(2^29) && log2(2^100) && log2(2^(-29)) && log2(10) && log2(0.3)",
			"  put annuity(0,5) && annuity(0.1,10) && annuity(1e-10,12) && annuity(0.5,-3) && annuity(0.02,400)",
			"  put compound(0,5) && compound(0.1,10) && compound(1e-10,1e10) && compound(0.5,3) && compound(0.02,-400)",
			"  put \"fast done\"", "end fastChecks",
			"function twice n", "  return n * 2", "end twice", "on addOne n", "  return n + 1", "end addOne",
			"on fastError", "  put \"abc\" into v", "  put \"before\"", "  put 4 into v[1]", "  put \"not here\"", "end fastError");
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(script) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + navLayer("card", 3001, "One", "2000", navPart("field", 1, "F", 10, 10, 300, 200, ""))
			+ "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		HzCliTest.Run hz = HzCliTest.hz(work, "run", st.toString(), "--handler", "fastChecks");
		List<String> want = lines(hz.out);
		check(hz.code == 0 && !want.isEmpty() && want.get(want.size() - 1).equals("fast done"), "the fast lines in HyperZebra: " + hz.out + hz.err);
		// (an element put into a variable holding a text that is not an array: an error, the handler stops)
		HzCliTest.Run he = HzCliTest.hz(work, "run", st.toString(), "--handler", "fastError");
		check(lines(he.out).equals(List.of("before")) && he.err.contains("Cannot understand"), "an element of a text in HyperZebra: " + he.out + he.err);
		want.add("before");
		Path op = work.resolve("fast-godot");
		GodotExport.Result r = GodotExport.export(st.toFile(), op.toFile(), false).result;
		check(r.count("unsupported") == 0 && r.count("interpreted") == 2, "only the lines that make 3D nodes go to the interpreter: " + r.tsv());
		run(work, exe, "--headless", "--path", op.toString(), "--import");
		String out = run(work, exe, "--headless", "--path", op.toString(), "--script", tool("drive.gd"), "--", "msg:fastChecks", "msg:fastError");
		check(clean(out) && out.contains("DRIVE done") && out.contains("HyperZebra: An array or a dictionary is required"), "Godot runs the fast lines:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (got.isEmpty() && !l.equals(want.get(0)) || l.startsWith("HyperZebra: ")) continue;
			got.add(l);
		}
		check(got.equals(want), "the same answers to the fast lines in Godot:\n" + String.join("\n", got) + "\nHyperZebra:\n" + String.join("\n", want));
		System.out.println("GodotInteropTest: the lines made faster answer the same in Godot (" + want.size() + " lines)");
	}

	/**
	 * Touch in Godot (INPUT-TOUCH-PWA-SPEC-ja.md §4, GODOT-INTEROP-SPEC-ja.md §15 G3) as HyperZebra's TouchInput answers: the
	 * fingers on the card (the touches, touchLoc), touchStart, touchMove and touchEnd to what each finger started on, the
	 * card's touchControls (a stick for move, buttons for ok and the stack's own action with its label), fingers on them not
	 * in the touches, the actions reading them (actionHeld, actionAxis), and an action left off them not moved by them
	 */
	/**
	 * A HyperCard stack's icons and sounds (§5.4): HyperZebra keeps an imported stack's ICON, cicn and 'snd ' resources as
	 * their bytes (.data), which Godot cannot import, so the export shows PNGs made of them in stack/media/ as HyperZebra
	 * draws them (the white round an ICON clear), a cicn before the ICON of its ID, and plays a 16-bit WAV of each sound with
	 * its base note in stack.tres; the stack's own files stay in stack/files/ and come back as they were. In Godot (exe not
	 * null) every scene loads without an error, a button shows the PNG, also after a script's set icon, and play's notes go
	 * against the sound's base note. (Godot used to fail on the card: "No loader found for resource:
	 * res://stack/files/ICON_2002.data", and found no sound)
	 */
	static void hcResources(Path work, String exe) throws Exception {
		Path st = work.resolve("Icons.hzb");
		CliSession.deleteTree(st);
		Files.createDirectories(st);
		// a square ring: the white outside it clear, the white inside it white
		byte[] ring = new byte[128];
		for (int y = 4; y < 28; y++) for (int x = 4; x < 28; x++)
			if (x == 4 || x == 27 || y == 4 || y == 27) ring[y * 4 + x / 8] |= (byte) (0x80 >> (x % 8));
		byte[] cicn = SystemResources68k.alertCicn(1);
		Files.write(st.resolve("ICON_200.data"), ring);
		Files.write(st.resolve("ICON_300.data"), ring);
		Files.write(st.resolve("cicn_300.data"), cicn);
		byte[] snd = sndResource(72, 100);
		Files.write(st.resolve("SND_400.data"), snd);
		String parts = iconPart(1, "A", 0, 200) + iconPart(2, "B", 40, 300);
		Files.writeString(st.resolve("_stack.xml"), "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n"
			+ "\t\t<format>11</format>\n\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n"
			+ "\t\t<cardCount>1</cardCount>\n\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n"
			+ "\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n\t\t</cardSize>\n\t\t<script></script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Back", null, "") + navLayer("card", 3001, "One", "2000", parts)
			+ media(200, "ICON", "Ring", "ICON_200.data") + media(300, "ICON", "", "ICON_300.data") + media(300, "cicn", "", "cicn_300.data")
			+ media(400, "SND", "Beep", "SND_400.data")
			+ "</stackfile>\n", StandardCharsets.UTF_8);
		Path p = work.resolve("icons-godot");
		CliSession.deleteTree(p);
		GodotExport.export(st.toFile(), p.toFile(), false);
		TreeMap<String, byte[]> f = files(p);
		check(f.containsKey("stack/files/ICON_200.data") && f.containsKey("stack/files/cicn_300.data"), "the stack's own files are there: " + f.keySet());
		List<String> made = new ArrayList<>();
		for (String k : f.keySet()) if (k.startsWith("stack/media/")) made.add(k);
		check(made.equals(List.of("stack/media/ICON_200.png", "stack/media/SND_400.wav", "stack/media/cicn_300.png")),
			"the PNGs and WAV made (ICON 300 is not shown: cicn 300 is): " + made);
		samePixels(HCResource.decodeICON(ring), f.get("stack/media/ICON_200.png"), "ICON 200");
		samePixels(HCResource.decodeCicn(cicn), f.get("stack/media/cicn_300.png"), "cicn 300");
		String card = new String(f.get("stack/cards/3001/card.tscn"), StandardCharsets.UTF_8);
		check(card.contains("path=\"res://stack/media/ICON_200.png\"") && card.contains("path=\"res://stack/media/cicn_300.png\"")
			&& !card.contains(".data\""), "the buttons show the PNGs: " + card);
		String data = new String(f.get("stack/stack.tres"), StandardCharsets.UTF_8);
		check(data.contains("\"200\": \"res://stack/media/ICON_200.png\"") && data.contains("\"ring\": \"res://stack/media/ICON_200.png\"")
			&& data.contains("\"300\": \"res://stack/media/cicn_300.png\""), "the stack's icons are the PNGs: " + data);
		check(data.contains("sounds = {\n\"400\": \"res://stack/media/SND_400.wav\",\n\"beep\": \"res://stack/media/SND_400.wav\"\n}")
			&& data.contains("sound_notes = {\n\"400\": \"72\",\n\"beep\": \"72\"\n}"), "the stack's sound is the WAV, with its base note: " + data);
		// the WAV: the samples HyperZebra plays, 16 bits, at the rate rounded (22254.54… Hz → 22255)
		HzSound want = HzSound.decode(snd);
		byte[] wav = f.get("stack/media/SND_400.wav");
		java.nio.ByteBuffer wb = java.nio.ByteBuffer.wrap(wav).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		check(wav.length == 44 + 200 && new String(wav, 0, 4, StandardCharsets.US_ASCII).equals("RIFF") && wb.getShort(20) == 1 && wb.getShort(22) == 1
			&& wb.getInt(24) == 22255 && wb.getShort(34) == 16 && wb.getInt(40) == 200, "the WAV's header: " + wav.length);
		for (int i = 0; i < 100; i++) check(wb.getShort(44 + i * 2) == want.left[i], "the WAV's sample " + i);
		sameStack(st.toFile(), GodotReturn.read(p.toFile()), "Icons");
		if (exe == null) return;
		String out = run(work, exe, "--headless", "--path", p.toString(), "--import");
		check(clean(out), "Godot imports the icons' project:\n" + out);
		out = run(work, exe, "--headless", "--path", p.toString(), "--script", tool("loadall.gd"));
		check(clean(out) && out.contains("LOADALL") && !out.contains("NOT "), "the icons' card loads in Godot:\n" + out);
		out = run(work, exe, "--headless", "--path", p.toString(), "--script", tool("drive.gd"), "--", "icon:A", "icon:B",
			"msg:set icon of card button \"A\" to 300", "icon:A", "msg:set icon of card button \"B\" to \"ring\"", "icon:B",
			"msg:play \"Beep\"", "sound", "msg:play \"beep\" \"c4e\"", "sound", "msg:play 400 \"c5e\"", "sound");
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) if (l.startsWith("ICON ") || l.startsWith("SOUND ")) got.add(l);
		// (play's notes against the base note 72, as PlayerSound: c4 an octave down, c5 as recorded)
		check(clean(out) && got.equals(List.of("ICON 200 res://stack/media/ICON_200.png 32x32", "ICON 300 res://stack/media/cicn_300.png 32x32",
			"ICON 300 res://stack/media/cicn_300.png 32x32", "ICON 200 res://stack/media/ICON_200.png 32x32",
			"SOUND res://stack/media/SND_400.wav 0.004 1.0000", "SOUND res://stack/media/SND_400.wav 0.004 0.5000",
			"SOUND res://stack/media/SND_400.wav 0.004 1.0000")), "the icons and sound in Godot: " + got + "\n" + out);
		System.out.println("GodotInteropTest: a HyperCard stack's ICON, cicn and 'snd ' show and play in Godot");
	}

	/**
	 * play … looping, play stop looping and the playLoudness in Godot (TTalk's play, TSound.playLooping): one sound round after
	 * round beside what play gives, a new one in its place, stopped alone or with the others; each sound as loud as the playLoudness
	 * was when it started; a WAV's and an Ogg file's bytes loop too. Lines made into GDScript (the handlers) and lines of the interpreter.
	 */
	static void loops(Path work, String exe) throws Exception {
		Path st = work.resolve("Loops.hzb");
		Files.createDirectories(st);
		Files.write(st.resolve("SND_400.data"), sndResource(60, 2226)); // (0.1 s)
		Files.write(st.resolve("SND_403.data"), sndResource(60, 222550)); // (10 s)
		Files.copy(root.resolve("tests/data/engine-f3/tone-lr.ogg"), st.resolve("SND_401.ogg"));
		Files.copy(root.resolve("tests/data/mp3/clicks-48k.mp3"), st.resolve("SND_402.mp3"));
		byte[] wav = new byte[44 + 4410]; // (0.2 s, 11025 Hz, with bytes 0, 10 and 13 in it)
		java.nio.ByteBuffer w = java.nio.ByteBuffer.wrap(wav).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		w.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + 4410).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1)
			.putShort((short) 1).putInt(11025).putInt(22050).putShort((short) 2).putShort((short) 16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt(4410);
		for (int i = 0; i < 2205; i++) w.putShort((short) (i * 13));
		java.util.Base64.Encoder b64 = java.util.Base64.getEncoder();
		String script = String.join("\n", "on loopIt n", "  play n looping", "  put \"result\" && the result", "end loopIt",
			"on twice", "  play \"Beep\" looping", "  play \"Long\"", "  set the playLoudness to 50", "end twice",
			"on stopIt", "  play stop looping", "end stopIt",
			"on stopAll", "  play stop", "end stopAll",
			"on named", "  put \"c5w\" into looping", "  play \"Beep\" looping", "end named",
			"on wavData", "  put base64Decode(\"" + b64.encodeToString(wav) + "\") into d", "  play d looping", "  put \"result\" && the result", "end wavData",
			"on oggData", "  put base64Decode(\"" + b64.encodeToString(Files.readAllBytes(st.resolve("SND_401.ogg"))) + "\") into d", "  play d looping", "  put \"result\" && the result",
				"  play d", "  put \"ogg\" && the sound", "end oggData",
			"on playData", "  put base64Decode(\"" + b64.encodeToString(wav) + "\") into d", "  play d", "  put \"data\" && the result & \",\" & the sound", "  play d \"c5w\"", "end playData",
			"on playIt n", "  play n", "  put \"played\" && the result & \",\" & the sound", "end playIt",
			"on loud v", "  set the playLoudness to v", "  put \"loudness\" && the playLoudness", "end loud");
		Files.writeString(st.resolve("_stack.xml"), "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n"
			+ "\t\t<format>11</format>\n\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n"
			+ "\t\t<cardCount>1</cardCount>\n\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n"
			+ "\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n\t\t</cardSize>\n\t\t<script>" + script.replace("&", "&amp;") + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Back", null, "") + navLayer("card", 3001, "One", "2000", "")
			+ media(400, "SND", "Beep", "SND_400.data") + media(401, "SND", "Ogg", "SND_401.ogg") + media(402, "SND", "Mp3", "SND_402.mp3") + media(403, "SND", "Long", "SND_403.data")
			+ "</stackfile>\n", StandardCharsets.UTF_8);
		Path p = work.resolve("loops-godot");
		GodotExport.export(st.toFile(), p.toFile(), false);
		String out = run(work, exe, "--headless", "--path", p.toString(), "--import");
		check(clean(out), "Godot imports the loops' project:\n" + out);
		out = run(work, exe, "--headless", "--path", p.toString(), "--script", tool("drive.gd"), "--",
			"msg:loopIt \"Beep\"", "wait:0.5", "playing", // (five rounds on)
			"msg:stopIt", "playing",
			"msg:twice", "playing", "msg:stopIt", "playing", "msg:twice", "playing", "msg:stopAll", "playing", // (beside a sound of 10 s: the loop stops alone, then both; the second 10 s wait for the first, as loud as it began)
			"msg:loud 30.7", "msg:play \"Beep\" looping", "playing", "msg:loud 300", "playing", "msg:play \"beep\" looping", "playing", "msg:play stop looping", "playing",
			"msg:play \"Beep\" looping", "msg:play stop", "playing", "msg:loud 0", "msg:loopIt \"Beep\"", "playing", "msg:loud -5", "msg:loud 100",
			"msg:named", "sound", "msg:stopAll",
			"msg:wavData", "wait:0.5", "playing", "msg:loopIt \"Nothing\"", "playing", "msg:oggData", "wait:1", "playing", "msg:loopIt \"FORMxxxxAIFF....\"", "playing",
			"msg:playData", "wait:0.5", "sound", "msg:stopAll", "msg:playIt \"FORMxxxxAIFF....\"", // (the data with no looping, then an octave up)
			"msg:loopIt \"Ogg\"", "wait:1", "playing", "msg:loopIt \"Mp3\"", "playing", "msg:loud \"x\"");
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) if (l.startsWith("PLAYING ") || l.startsWith("SOUND ") || l.startsWith("result") || l.startsWith("loudness") || l.startsWith("ogg ") || l.startsWith("data ") || l.startsWith("played ")
			|| l.startsWith("HyperZebra: ")) got.add(l.strip());
		List<String> want = List.of("result", "PLAYING - loop 0.100@100", "PLAYING - loop -",
			"PLAYING 10.000@100 loop 0.100@100", "PLAYING 10.000@100 loop -", "PLAYING 10.000@100 loop 0.100@50", "PLAYING - loop -",
			"loudness 30", "PLAYING - loop 0.100@30", "loudness 100", "PLAYING - loop 0.100@30", "PLAYING - loop 0.100@100", "PLAYING - loop -",
			"PLAYING - loop -", "loudness 0", "result", "PLAYING - loop 0.100@0", "loudness 0", "loudness 100",
			"SOUND res://stack/media/SND_400.wav 0.100 2.0000", // (a variable named looping holds the notes)
			"result", "PLAYING - loop 0.200@100", "result Couldn't load sound", "PLAYING - loop -", "result", "ogg data", "PLAYING - loop 0.502@100",
			"result Couldn't load sound", "PLAYING - loop -", "data ,data", "SOUND  0.200 2.0000", "played Couldn't load sound,done", "result", "PLAYING - loop 0.502@100", "result", "PLAYING - loop 1.000@100",
			"HyperZebra: Specify a number for playLoudness");
		check(!out.contains("SCRIPT ERROR") && out.contains("DRIVE done") && got.equals(want), "the looping sounds in Godot:\n" + got + "\nwanted:\n" + want + "\n" + out);
		System.out.println("GodotInteropTest: play … looping plays on in Godot, sound data plays with looping and without, and the playLoudness is heard");
	}

	/** A 'snd ' resource of format 1 (one sampled synth, one bufferCmd) with a standard header: 8-bit samples (a ramp) at
	 *  22254.54 Hz recorded at that base note */
	static byte[] sndResource(int baseNote, int frames) {
		java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(20 + 22 + frames);
		b.putShort((short) 1).putShort((short) 1).putShort((short) 5).putInt(0x80); // format 1, one synth: sampledSynth, initMono
		b.putShort((short) 1).putShort((short) 0x8051).putShort((short) 0).putInt(20); // one command: bufferCmd, its header at 20
		b.putInt(0).putInt(frames).putInt(0x56EE8BA3).putInt(0).putInt(0).put((byte) 0).put((byte) baseNote); // standard header
		for (int i = 0; i < frames; i++) b.put((byte) (i * 2));
		return b.array();
	}

	static String iconPart(int id, String name, int left, int icon) {
		return "\t\t<part>\n\t\t\t<id>" + id + "</id>\n\t\t\t<type>button</type>\n\t\t\t<visible> <true /> </visible>\n"
			+ "\t\t\t<enabled> <true /> </enabled>\n\t\t\t<rect>\n\t\t\t\t<left>" + left + "</left>\n\t\t\t\t<top>0</top>\n"
			+ "\t\t\t\t<right>" + (left + 32) + "</right>\n\t\t\t\t<bottom>32</bottom>\n\t\t\t</rect>\n\t\t\t<style>transparent</style>\n"
			+ "\t\t\t<showName> <false /> </showName>\n\t\t\t<icon>" + icon + "</icon>\n\t\t\t<textAlign>center</textAlign>\n"
			+ "\t\t\t<textFontID>0</textFontID>\n\t\t\t<textSize>12</textSize>\n\t\t\t<textStyle>plain</textStyle>\n"
			+ "\t\t\t<name>" + name + "</name>\n\t\t\t<script></script>\n\t\t</part>\n";
	}

	static String media(int id, String type, String name, String file) {
		return "\t<media>\n\t\t<id>" + id + "</id>\n\t\t<type>" + type + "</type>\n\t\t<name>" + name + "</name>\n\t\t<file>" + file + "</file>\n\t</media>\n";
	}

	/** A PNG has the pixels of that picture (all of them, alpha too) */
	static void samePixels(java.awt.image.BufferedImage want, byte[] png, String what) throws Exception {
		java.awt.image.BufferedImage got = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
		check(got != null && got.getWidth() == want.getWidth() && got.getHeight() == want.getHeight(), what + ": the PNG's size");
		for (int y = 0; y < want.getHeight(); y++) for (int x = 0; x < want.getWidth(); x++) {
			int a = want.getRGB(x, y), b = got.getRGB(x, y);
			check(a == b || (a >>> 24) == 0 && (b >>> 24) == 0, what + ": pixel " + x + "," + y + " " + Integer.toHexString(a) + " ≠ " + Integer.toHexString(b));
		}
	}

	static void touch(Path work, String exe) throws Exception {
		Path st = work.resolve("Touch.hzb");
		Files.createDirectories(st);
		String script = String.join("\n",
			"on touchStart n", "  put \"start\" && n && touchLoc(n) && the short name of the target", "end touchStart",
			"on touchMove n", "  put \"move\" && n && touchLoc(n)", "end touchMove",
			"on touchEnd n", "  put \"end\" && n && the short name of the target", "end touchEnd",
			"on readActions", "  put actionHeld(\"ok\") && actionHeld(\"jump\") && actionAxis(\"move x\") && actionHeld(\"right\")", "end readActions",
			"on readTouches", "  put the touches into t", "  replace return with \"|\" in t", "  put \"touches\" && t", "end readTouches");
		String parts = navPart("button", 1, "Pad", 10, 10, 110, 40, "");
		String card = navLayer("card", 3001, "One", "2000", parts).replace("\t\t<content>", "\t\t<touchControls>move, ok, jump</touchControls>\n\t\t<content>");
		if (!card.contains("<touchControls>")) card = card.replace("\t\t<name>One</name>", "\t\t<touchControls>move, ok, jump</touchControls>\n\t\t<name>One</name>");
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>1</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<actions>jump: j, touch, \"Jump!\"</actions>\n\t\t<script>" + StackText.escape(script) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Plain", null, "") + card + "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		Path tp = work.resolve("touch-godot");
		GodotExport.export(st.toFile(), tp.toFile(), false);
		check(read(tp.resolve("stack/cards/3001/card.tscn")).contains("touchControls"), "the card's touchControls go with its scene");
		run(work, exe, "--headless", "--path", tp.toString(), "--import");
		// (the controls on a 512×342 card: the stick anywhere low on the left, button 1 (ok) nearest the right thumb at 471,301)
		String out = run(work, exe, "--headless", "--path", tp.toString(), "--script", tool("drive.gd"), "--", "pad:on",
			"msg:readActions", "msg:readTouches", "touch:0,50,60", "msg:readTouches", "drag:0,70,80", "touch:1,60,25",
			"touch:2,471,301", "msg:readActions", "touch:3,100,250", "drag:3,160,250", "msg:readActions", "msg:readTouches",
			"lift:2", "lift:0", "lift:1", "msg:readActions", "lift:3", "msg:readActions", "msg:readTouches");
		check(clean(out) && out.contains("DRIVE done"), "Godot runs the touch checks:\n" + out);
		List<String> got = new ArrayList<>();
		for (String l : lines(out)) {
			if (l.equals("DRIVE done")) break;
			if (l.startsWith("start ") || l.startsWith("move ") || l.startsWith("end ") || l.startsWith("touches") || l.matches("(true|false) .*")) got.add(l.strip());
		}
		List<String> want = List.of("false false 0 false", "touches", "start 1 50,60 One", "touches 1,50,60", "move 1 70,80",
			"start 2 60,25 Pad", "true false 0 false", "true false 1 false", "touches 1,70,80|2,60,25",
			"end 1 One", "end 2 Pad", "false false 1 false", "false false 0 false", "touches");
		check(got.equals(want), "touch in Godot as HyperZebra answers it:\n" + String.join("\n", got) + "\nnot\n" + String.join("\n", want));
		System.out.println("GodotInteropTest: fingers, touch messages and touch controls work in Godot");
	}

	/**
	 * The G3 replay (GODOT-INTEROP-SPEC-ja.md §15 G3): Sprite Shooter, and the platformer of 2D Game Frameworks (tiles, coins
	 * told by spriteHitTile, an emitter that goes with the hero, the stack's actions), played with the same keys and randomSeed
	 * in HyperZebra's player loop (GameReplayCheck, in a JVM of its own) and in Godot (game.gd): every tick the same sprites at
	 * the same places and the same particles, the same score and lives at the end, and Godot's loop well over 60 ticks a second
	 */
	static void replay(Path work, String exe) throws Exception {
		replay(work, exe, "Sprite Shooter", "shooter", "seed:42", "ticks:900", "card:Sprite Shooter", "away:Speed");
		replay(work, exe, "2D Game Frameworks", "frameworks", "seed:42", "ticks:900", "card:プラットフォーマー", "away:目次", "input:runner",
			"score:Coins", "lives:Lives");
	}

	/** tween (TWEEN-SPEC-ja.md §14): the same steps in HyperZebra and in Godot - the last values, the errors and the order of
	 *  the tweenDones the same (tools/godot/tween.sh alone) */
	static void tweens(Path work, String exe) throws Exception {
		Path home = work.resolve("tween-home"), stack = work.resolve("Tweens.hzb"), gp = work.resolve("tween-godot");
		Path steps = root.resolve("tests/data/tween/steps.txt");
		Files.createDirectories(home);
		List<String> java = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Djava.awt.headless=true",
			"-Dhz.sandbox=allow", "-Duser.home=" + home, "-Dhz.root=" + root, "-Xss16m", "-cp", System.getProperty("java.class.path"), "TweenExportCheck");
		List<String> make = new ArrayList<>(java), play = new ArrayList<>(java);
		make.addAll(List.of("make", stack.toString()));
		play.addAll(List.of("play", stack.toString(), steps.toString()));
		String made = run(work, make.toArray(new String[0]));
		check(made.contains("made "), "the tween stack: " + made);
		List<String> hz = lines(run(work, play.toArray(new String[0])));
		check(hz.contains("END"), "HyperZebra plays the tween steps: " + String.join("\n", hz.subList(Math.max(0, hz.size() - 20), hz.size())));
		GodotExport.export(stack.toFile(), gp.toFile(), false);
		run(work, exe, "--headless", "--path", gp.toString(), "--import");
		String gd = run(work, exe, "--headless", "--fixed-fps", "60", "--path", gp.toString(), "--script", tool("tween.gd"), "--", "steps:" + steps, "timeout:120");
		check(clean(gd), "Godot plays the tween steps:\n" + gd);
		List<String> bad = TweenExportCheck.compare(hz, lines(gd));
		check(bad.isEmpty(), "tweens differ in Godot:\n" + String.join("\n", bad));
		System.out.println("GodotInteropTest: tweens end the same in Godot (" + TweenExportCheck.values(hz).size() + " values)");
	}

	/** Dialogues (DIALOGUE-SPEC-ja.md §9, §11): the same steps in HyperZebra and in Godot - the lines, the choices, the messages,
	 *  the variables and the errors the same (tools/godot/dialogue.sh alone); and the marks of what was read */
	static void dialogues(Path work, String exe) throws Exception {
		Path home = work.resolve("dialogue-home"), stack = work.resolve("Dialogues.hzb"), gp = work.resolve("dialogue-godot");
		Path steps = root.resolve("tests/data/dialogue/steps.txt");
		Files.createDirectories(home);
		List<String> java = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Djava.awt.headless=true",
			"-Dhz.sandbox=allow", "-Duser.home=" + home, "-Dhz.root=" + root, "-Xss16m", "-cp", System.getProperty("java.class.path"), "DialogueExportCheck");
		List<String> make = new ArrayList<>(java), play = new ArrayList<>(java), prints = new ArrayList<>(java);
		make.addAll(List.of("make", stack.toString()));
		play.addAll(List.of("play", stack.toString(), steps.toString()));
		prints.add("prints");
		String made = run(work, make.toArray(new String[0]));
		check(made.contains("made "), "the dialogue stack: " + made);
		GodotExport.export(stack.toFile(), gp.toFile(), false); // (before it is played: its "save this stack")
		List<String> hz = lines(run(work, play.toArray(new String[0])));
		check(hz.contains("END"), "HyperZebra plays the dialogue steps: " + String.join("\n", hz.subList(Math.max(0, hz.size() - 20), hz.size())));
		run(work, exe, "--headless", "--path", gp.toString(), "--import");
		String gd = run(work, exe, "--headless", "--fixed-fps", "60", "--path", gp.toString(), "--script", tool("dialogue.gd"), "--", "steps:" + steps, "timeout:120");
		// (the steps name a sound there is none of, on purpose: Godot says so)
		check(clean(gd.replaceAll("WARNING: HyperZebra: [Nn]o sound (named )?\"nosuch\"", "")), "Godot plays the dialogue steps:\n" + gd);
		List<String> bad = TweenExportCheck.compare(hz, lines(gd));
		check(bad.isEmpty(), "dialogues differ in Godot:\n" + String.join("\n", bad));
		List<String> read = lines(gd).stream().filter(l -> l.startsWith("PRINT ")).map(l -> l.substring(6)).toList();
		check(read.size() == 4 && lines(run(work, prints.toArray(new String[0]))).containsAll(read), "the marks of what was read: " + read);
		System.out.println("GodotInteropTest: dialogues go the same in Godot (" + TweenExportCheck.values(hz).size() + " values)");
	}

	/** The sound channels (SOUND-MIXER-SPEC-ja.md §16): the same steps in HyperZebra and in Godot - what plays on each, their
	 *  values and the errors the same (tools/godot/mixer.sh alone; how they sound: tools/godot/mixer.sh sound) */
	static void mixer(Path work, String exe) throws Exception {
		Path home = work.resolve("mixer-home"), stack = work.resolve("Mixer.hzb"), gp = work.resolve("mixer-godot");
		Path steps = root.resolve("tests/data/mixer/steps.txt");
		Files.createDirectories(home);
		List<String> java = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Djava.awt.headless=true",
			"-Dhz.sandbox=allow", "-Duser.home=" + home, "-Dhz.root=" + root, "-Xss16m", "-cp", System.getProperty("java.class.path"), "SoundExportCheck");
		List<String> make = new ArrayList<>(java), play = new ArrayList<>(java);
		make.addAll(List.of("make", stack.toString()));
		play.addAll(List.of("play", stack.toString(), steps.toString()));
		String made = run(work, make.toArray(new String[0]));
		check(made.contains("made "), "the stack with sound channels: " + made);
		List<String> hz = lines(run(work, play.toArray(new String[0])));
		check(hz.contains("END"), "HyperZebra plays the channels' steps: " + String.join("\n", hz.subList(Math.max(0, hz.size() - 20), hz.size())));
		GodotExport.export(stack.toFile(), gp.toFile(), false);
		run(work, exe, "--headless", "--path", gp.toString(), "--import");
		String gd = run(work, exe, "--headless", "--fixed-fps", "60", "--path", gp.toString(), "--script", tool("tween.gd"), "--", "steps:" + steps, "timeout:300");
		// (the steps ask for a sound there is none of: a warning; a sound that ends as Godot quits is one of its own)
		check(!gd.contains("SCRIPT ERROR") && !gd.contains("Parse Error") && gd.contains("END"), "Godot plays the channels' steps:\n" + gd);
		List<String> bad = TweenExportCheck.compare(hz, lines(gd));
		check(bad.isEmpty(), "sound channels differ in Godot:\n" + String.join("\n", bad));
		System.out.println("GodotInteropTest: sound channels go the same in Godot (" + TweenExportCheck.values(hz).size() + " values)");
	}

	/** Godot's audio buses taken in as sound channels (SOUND-MIXER-SPEC-ja.md §16, tests/data/godot/buses): the layout's volumes,
	 *  low-pass filters and reverbs as the channels' first values, a player's bus, AudioServer's lines with the buses' sends */
	static void buses(Path work) throws Exception {
		Path stack = work.resolve("Buses.hzb"), text = work.resolve("buses-text");
		HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", root.resolve("tests/data/godot/buses").toString(), stack.toString(), "--license", "Own work");
		check(r.code == HzCli.OK && r.out.contains("11 of 12 lines run") && r.out.contains("play \"hum\" on soundChannel \"Music\"") && r.out.contains("AudioEffectChorus"), "the project with buses: " + r.out + r.err);
		r = HzCliTest.hz(work, "unpack", stack.toString(), text.toString());
		check(r.code == HzCli.OK, "its text: " + r.err);
		String script = Files.readString(text.resolve("stack.hts"), StandardCharsets.UTF_8);
		for (String l : List.of("volume of soundChannel \"Music\" to 50", "muffle of soundChannel \"Music\" to 50", "volume of soundChannel \"Cave\" to 70.6", "reverbSize of soundChannel \"Cave\" to 70.1",
				"reverb of soundChannel \"Cave\" to 45.6", "volume of soundChannel \"UI\" to 50", "muted of soundChannel \"UI\" to true"))
			check(script.contains("\n  set the " + l + "\n"), "openStack sets the " + l + ":\n" + script.substring(0, Math.min(2000, script.length())));
		check(script.contains("-- (the bus \"Music\" also had AudioEffectChorus") && script.contains("-- [Godot] AudioServer.set_bus_effect_enabled(1, 0, false)"), "what a channel has not: comments");
		r = HzCliTest.hz(work, "run", stack.toString(), "--script", String.join("\n",
			"global gdErrors, gdBus",
			"put the soundChannels",
			"put the playingSounds of soundChannel \"Music\"",
			"put the volume of soundChannel \"Music\" && the muffle of soundChannel \"Music\" && the volume of soundChannel \"Cave\" && the reverb of soundChannel \"Cave\" && the reverbSize of soundChannel \"Cave\" && the muted of soundChannel \"UI\"",
			"main_drip",
			"main_click",
			"put the playingSounds of soundChannel \"Cave\" & \"/\" & the playingSounds of soundChannel \"Master\" & \"/\" & the sound",
			"main_quieter -26.0206",
			"put the volume of soundChannel \"Music\" && round(the volume of soundChannel \"Cave\", 2) && the volume of soundChannel \"Master\" && main_told()",
			"main_share 0.5",
			"put round(the volume of soundChannel \"Music\", 2) && the volume of soundChannel \"Master\" && the volume of soundChannel \"UI\"",
			"main_silence true",
			"put the muted of soundChannel \"Music\" && the muted of soundChannel \"Cave\" && the muted of soundChannel \"Master\"",
			"main_silence false",
			"put the muted of soundChannel \"Music\" && the muted of soundChannel \"UI\"",
			"main_away",
			"put the playingSounds of soundChannel \"Music\" & \"/\" & the playingSounds of soundChannel \"UI\"",
			"main_stopped",
			"put the playingSounds of soundChannel \"UI\" & \"/\" & gdErrors"));
		List<String> got = lines(r.out), want = List.of("Music", "Cave", "UI", "hum", "50 50 70.6 45.6 70.1 true", "tick/tick/done", "5 7.06 100 Music 4 -1 true -26.0206", "2.5 50 25", "true true true", "false true", "/hum", "/");
		check(r.code == HzCli.OK && got.equals(want), "the game's lines on the channels:\n" + got + "\nwanted:\n" + want + "\n" + r.err);
		System.out.println("GodotInteropTest: Godot's audio buses come in as sound channels");
	}

	/** walk2D, walkPath2D, cellPath… (PATHFINDING-2D-SPEC-ja.md §8): the same steps in HyperZebra and in Godot - the points of
	 *  the ways, where the sprites are and what they were told the same (tools/godot/walk2d.sh alone) */
	static void walks(Path work, String exe) throws Exception {
		Path home = work.resolve("walk-home"), stack = work.resolve("Walks.hzb"), gp = work.resolve("walk-godot");
		Path steps = root.resolve("tests/data/walk2d/steps.txt");
		Files.createDirectories(home);
		List<String> java = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Djava.awt.headless=true",
			"-Dhz.sandbox=allow", "-Duser.home=" + home, "-Dhz.root=" + root, "-Xss16m", "-cp", System.getProperty("java.class.path"), "Walk2DExportCheck");
		List<String> make = new ArrayList<>(java), play = new ArrayList<>(java);
		make.addAll(List.of("make", stack.toString()));
		play.addAll(List.of("play", stack.toString(), steps.toString()));
		String made = run(work, make.toArray(new String[0]));
		check(made.contains("made "), "the walk2D stack: " + made);
		List<String> hz = lines(run(work, play.toArray(new String[0])));
		check(hz.contains("END"), "HyperZebra plays the walk2D steps: " + String.join("\n", hz.subList(Math.max(0, hz.size() - 20), hz.size())));
		GodotExport.export(stack.toFile(), gp.toFile(), false);
		run(work, exe, "--headless", "--path", gp.toString(), "--import");
		String gd = run(work, exe, "--headless", "--fixed-fps", "60", "--path", gp.toString(), "--script", tool("tween.gd"), "--", "steps:" + steps, "timeout:120");
		check(clean(gd), "Godot plays the walk2D steps:\n" + gd);
		List<String> bad = TweenExportCheck.compare(hz, lines(gd));
		check(bad.isEmpty(), "walk2D differs in Godot:\n" + String.join("\n", bad));
		System.out.println("GodotInteropTest: walk2D goes the same way in Godot (" + TweenExportCheck.values(hz).size() + " values)");
	}

	/** 3D cameras that follow (FOLLOW-CAMERA-3D-SPEC-ja.md §10): the same steps in HyperZebra and in Godot - the camera's place
	 *  and turn at each step, where a point falls on the picture (a change of camera, viewOffset), the properties and the errors
	 *  the same (tools/godot/follow3d.sh alone) */
	static void follows(Path work, String exe) throws Exception {
		Path home = work.resolve("follow-home"), stack = work.resolve("Follow.hzb"), gp = work.resolve("follow-godot");
		Path steps = root.resolve("tests/data/follow3d/steps.txt");
		Files.createDirectories(home);
		List<String> java = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Djava.awt.headless=true",
			"-Dhz.sandbox=allow", "-Duser.home=" + home, "-Dhz.root=" + root, "-Xss16m", "-cp", System.getProperty("java.class.path"), "FollowExportCheck");
		List<String> make = new ArrayList<>(java), play = new ArrayList<>(java);
		make.addAll(List.of("make", stack.toString()));
		play.addAll(List.of("play", stack.toString(), steps.toString()));
		String made = run(work, make.toArray(new String[0]));
		check(made.contains("made "), "the follow stack: " + made);
		List<String> hz = lines(run(work, play.toArray(new String[0])));
		check(hz.contains("END"), "HyperZebra plays the follow steps: " + String.join("\n", hz.subList(Math.max(0, hz.size() - 20), hz.size())));
		GodotExport.export(stack.toFile(), gp.toFile(), false);
		run(work, exe, "--headless", "--path", gp.toString(), "--import");
		String gd = run(work, exe, "--headless", "--fixed-fps", "60", "--path", gp.toString(), "--script", tool("tween.gd"), "--", "steps:" + steps, "timeout:300");
		check(clean(gd), "Godot plays the follow steps:\n" + gd);
		List<String> bad = TweenExportCheck.compare(hz, lines(gd));
		check(bad.isEmpty(), "the cameras that follow differ in Godot:\n" + String.join("\n", bad));
		System.out.println("GodotInteropTest: 3D cameras follow the same way in Godot (" + TweenExportCheck.values(hz).size() + " values)");
	}

	/** State machines (STATE-MACHINE-SPEC-ja.md §9): the same steps in HyperZebra and in Godot - the order of exitState and
	 *  enterState, the waiting changes, the states and their times read in the game's steps (stateSpeed, pause, another card),
	 *  a spawned copy and the errors the same (tools/godot/states.sh alone) */
	static void states(Path work, String exe) throws Exception {
		Path home = work.resolve("states-home"), stack = work.resolve("States.hzb"), gp = work.resolve("states-godot");
		Path steps = root.resolve("tests/data/states/steps.txt");
		Files.createDirectories(home);
		List<String> java = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Djava.awt.headless=true",
			"-Dhz.sandbox=allow", "-Duser.home=" + home, "-Dhz.root=" + root, "-Xss16m", "-cp", System.getProperty("java.class.path"), "StatesExportCheck");
		List<String> make = new ArrayList<>(java), play = new ArrayList<>(java);
		make.addAll(List.of("make", stack.toString()));
		play.addAll(List.of("play", stack.toString(), steps.toString()));
		String made = run(work, make.toArray(new String[0]));
		check(made.contains("made "), "the states stack: " + made);
		List<String> hz = lines(run(work, play.toArray(new String[0])));
		check(hz.contains("END"), "HyperZebra plays the states steps: " + String.join("\n", hz.subList(Math.max(0, hz.size() - 20), hz.size())));
		GodotExport.export(stack.toFile(), gp.toFile(), false);
		run(work, exe, "--headless", "--path", gp.toString(), "--import");
		String gd = run(work, exe, "--headless", "--fixed-fps", "60", "--path", gp.toString(), "--script", tool("tween.gd"), "--", "steps:" + steps, "timeout:120");
		check(clean(gd), "Godot plays the states steps:\n" + gd);
		List<String> bad = TweenExportCheck.compare(hz, lines(gd));
		check(bad.isEmpty(), "the states differ in Godot:\n" + String.join("\n", bad));
		System.out.println("GodotInteropTest: the states change the same way in Godot (" + TweenExportCheck.values(hz).size() + " values)");
	}

	/** create tileset2D, tileLayer2D, pictureLayer2D, template2D, sprite (GODOT-INTEROP-SPEC-ja.md §5.5): the same steps in
	 *  HyperZebra and in Godot - the ids, numbers, sizes and properties of what they make, it and the errors the same
	 *  (tools/godot/create2d.sh alone); and the lines are told as running in Godot */
	static void creates(Path work, String exe) throws Exception {
		Path home = work.resolve("create-home"), stack = work.resolve("Made.hzb"), gp = work.resolve("create-godot");
		Path steps = root.resolve("tests/data/create2d/steps.txt");
		Files.createDirectories(home);
		List<String> java = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Djava.awt.headless=true",
			"-Dhz.sandbox=allow", "-Duser.home=" + home, "-Dhz.root=" + root, "-Xss16m", "-cp", System.getProperty("java.class.path"), "CreateExportCheck");
		List<String> make = new ArrayList<>(java), play = new ArrayList<>(java);
		make.addAll(List.of("make", stack.toString()));
		play.addAll(List.of("play", stack.toString(), steps.toString()));
		String made = run(work, make.toArray(new String[0]));
		check(made.contains("made "), "the create stack: " + made);
		List<String> hz = lines(run(work, play.toArray(new String[0])));
		check(hz.contains("END"), "HyperZebra plays the create steps: " + String.join("\n", hz.subList(Math.max(0, hz.size() - 20), hz.size())));
		GodotExport.export(stack.toFile(), gp.toFile(), false);
		run(work, exe, "--headless", "--path", gp.toString(), "--import");
		String gd = run(work, exe, "--headless", "--fixed-fps", "60", "--path", gp.toString(), "--script", tool("tween.gd"), "--", "steps:" + steps, "timeout:120");
		check(clean(gd), "Godot plays the create steps:\n" + gd);
		List<String> bad = TweenExportCheck.compare(hz, lines(gd));
		check(bad.isEmpty(), "what create makes differs in Godot:\n" + String.join("\n", bad));
		System.out.println("GodotInteropTest: create makes the same in Godot (" + TweenExportCheck.values(hz).size() + " values)");
	}

	/**
	 * Godot's way finding taken in (PATHFINDING-2D-SPEC-ja.md §8). tests/data/godot/ways: an AStarGrid2D round the cells of a
	 * scene's TileMapLayer and on 32 made-up grids (each diagonal_mode with each heuristic, with and without weights, ways that
	 * come only partly), its answers Godot 4.7.2's (ways.txt; asked of Godot again when there is one); a NavigationRegion2D with
	 * a hole and one from a binary .res the card's walkable shapes, a NavigationAgent2D sent through them by clicks.
	 */
	static void ways(Path work, String exe) throws Exception {
		Path proj = work.resolve("ways");
		if (!Files.isDirectory(proj)) CliSession.copyTree(root.resolve("tests/data/godot/ways"), proj);
		List<String> want = numbers(Files.readString(root.resolve("tests/data/godot/ways.txt"), StandardCharsets.UTF_8));
		Path stack = work.resolve("Ways.hzb");
		if (!Files.exists(stack)) {
			HzCliTest.Run r = HzCliTest.hz(work, "godot", "import", proj.toString(), stack.toString(), "--license", "Own work");
			check(r.code == HzCli.OK && r.out.contains("2 scripts, ") && r.out.contains("lines run (100 %)"), "the way finding made: " + r.out + r.err);
			HzCliTest.Run hz = HzCliTest.hz(work, "run", stack.toString(), "-e", "global gdLog, gdErrors\nput gdLog & return & \"errors \" & gdErrors");
			List<String> got = numbers(hz.out);
			check(hz.code == 0 && got.size() == want.size() + 1 && got.get(want.size()).equals("errors"), "the grids without an error: [" + hz.out + "] " + hz.err);
			for (int i = 0; i < want.size(); i++) check(got.get(i).equals(want.get(i)), "a grid's ways as Godot's:\n" + got.get(i) + "\nGodot:\n" + want.get(i));
			// (a click sends the agent, with the Control key - Godot's right button - it is put there; the island cannot be reached)
			Files.createDirectories(work.resolve("home"));
			try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
				check(!c.call("open_stack", "path", stack.toString()).error, "opened");
				String at = "global walker_told, gdErrors, gdNodes, gdObjects\nput gdNGet(gdNodes[\"node:/root/Main/Walker\"], \"global_position\")";
				String said = at + " && walker_told & gdNGet(gdNodes[\"walker_agent\"], \"@navThere\") & gdErrors";
				int[][] to = {{290, 180, 1}, {250, 140, 1}, {370, 170, 0}, {30, 180, 1}};
				for (int[] p : to) {
					for (int k = 0; k < 14; k++) { // (a quarter of a second at a time: never in the hole)
						HzMcpTest.Result r1 = k > 0 ? c.call("play", "seconds", 0.25) : c.call("play", "seconds", 0.25, "inputs", List.of(LspJson.obj("at", 0.02, "click", List.of(p[0], p[1]))));
						check(!r1.error && !r1.text().contains("\"error\""), "played: " + r1.text());
						double[] w = place(c, at);
						check(!(w[0] > 101 && w[0] < 199 && w[1] > 151 && w[1] < 209) && w[0] > 9 && w[0] < 311 && w[1] > 129 && w[1] < 231, "on the ground: " + w[0] + "," + w[1]);
					}
					String t = c.call("run_script", "script", said).text();
					double[] w = place(c, at);
					check(t.contains(p[2] == 1 ? "reached finished true\"" : " finished false\"") && (p[2] == 1 ? Math.hypot(w[0] - p[0], w[1] - p[1]) < 3.01 : w[0] > 295), "to " + p[0] + "," + p[1] + ": " + t);
				}
				c.call("click", "x", 60, "y", 200, "with", List.of("control"));
				c.call("play", "seconds", 0.25);
				double[] w = place(c, at);
				check(w[0] == 60 && w[1] == 200, "put there by the second button: " + w[0] + "," + w[1]);
				String t = c.call("run_script", "script", "put the visible of shape \"Ground\" & the walkable of shape \"Ground\" & the visible of shape \"Island\" & the walkable of shape \"Island\"").text();
				check(t.contains("\"falsetruefalsetrue\""), "hidden walkable shapes: " + t);
			}
		}
		if (exe != null) {
			String gd = run(work, exe, "--headless", "--path", proj.toString(), "--import");
			gd = run(work, exe, "--headless", "--path", proj.toString(), "--quit-after", "3");
			List<String> got = numbers(gd.substring(Math.max(0, gd.indexOf("tiles "))));
			check(got.size() >= want.size() && got.subList(0, want.size()).equals(want), "ways.txt is what Godot says now:\n" + gd);
		}
		// (Godot's binary resources: cut short, compressed, another file)
		byte[] res = Files.readAllBytes(root.resolve("tests/data/godot/ways/island.res"));
		GodotText.Section s = GodotResource.read(res).main;
		check(s.attr("type").equals("NavigationPolygon") && GodotNavigation.ground(s).size() == 1 && GodotNavigation.ground(s).get(0).length == 8, "a polygon of a binary resource: " + s);
		for (int cut = 0; cut < res.length; cut += 7) {
			try { GodotResource.read(java.util.Arrays.copyOf(res, cut)); check(cut > res.length - 8, "cut at " + cut + " read"); }
			catch (IllegalArgumentException e) { check(e.getMessage() != null, "said why"); }
		}
		byte[] small = res.clone();
		small[2] = 'C';
		try { GodotResource.read(small); check(false, "a compressed one read"); } catch (IllegalArgumentException e) { check(e.getMessage().contains("compressed"), e.getMessage()); }
		System.out.println("GodotInteropTest: AStarGrid2D, NavigationRegion2D and NavigationAgent2D taken in (" + want.size() + " lines as Godot's)");
	}
	/** What a script puts into the message box, as a point */
	private static double[] place(HzMcpTest.Client c, String script) throws Exception {
		String t = c.call("run_script", "script", script).text();
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"(-?[\\d.]+),(-?[\\d.]+)\"").matcher(t);
		check(m.find(), "a place: " + t);
		return new double[] {Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))};
	}
	/** The lines with their numbers written one way: (8.0, 24.5) and 8,24.5 both 8,24.5 */
	private static List<String> numbers(String text) {
		List<String> out = new ArrayList<>();
		for (String l : lines(text)) {
			if (l.isBlank()) continue;
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?\\d*\\.\\d+").matcher(l.strip().replace("(", "").replace(")", "").replace(", ", ","));
			out.add(m.replaceAll(x -> { double d = Double.parseDouble(x.group()); return d == Math.rint(d) ? Long.toString((long) d) : Double.toString(d); }));
		}
		return out;
	}

	static void replay(Path work, String exe, String name, String dir, String... args) throws Exception {
		Path sample = root.resolve("samples/" + name + ".hzb");
		Path gp = work.resolve(dir + "-godot");
		GodotExport.export(sample.toFile(), gp.toFile(), false);
		run(work, exe, "--headless", "--path", gp.toString(), "--import");
		List<String> cmd = new ArrayList<>(List.of(exe, "--headless", "--path", gp.toString(), "--script", tool("game.gd"), "--"));
		cmd.addAll(List.of(args));
		String gd = run(work, cmd.toArray(new String[0]));
		check(clean(gd) && gd.contains("END "), "Godot plays " + name + ":\n" + gd);
		Path home = work.resolve(dir + "-replay-home");
		Files.createDirectories(home);
		List<String> jc = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Djava.awt.headless=true",
			"-Dhz.sandbox=allow", "-Duser.home=" + home, "-Xss16m", "-cp", System.getProperty("java.class.path"), "GameReplayCheck", sample.toString()));
		jc.addAll(List.of(args));
		String hz = run(work, jc.toArray(new String[0]));
		List<String> h = new ArrayList<>(), g = new ArrayList<>();
		for (String l : lines(hz)) if (l.startsWith("T ") || l.startsWith("END ")) h.add(l);
		check(!h.isEmpty() && h.get(h.size() - 1).startsWith("END 900 "), "HyperZebra plays " + name + ":\n" + hz);
		// (HyperZebra's first ticks run inside the message box's go and set, which print nothing)
		int first = Integer.parseInt(h.get(0).split(" ")[1]);
		for (String l : lines(gd)) if (l.startsWith("END ") || l.startsWith("T ") && Integer.parseInt(l.split(" ")[1]) >= first) g.add(l);
		for (int i = 0; i < Math.max(h.size(), g.size()); i++) {
			String a = i < h.size() ? h.get(i) : "(none)", b = i < g.size() ? g.get(i) : "(none)";
			check(a.equals(b), name + ": the replay parts at line " + (i + 1) + ":\nHyperZebra " + a + "\nGodot      " + b);
		}
		double fps = 0;
		for (String l : lines(gd)) if (l.startsWith("FPS ")) fps = Double.parseDouble(l.split(" ")[1]);
		check(fps >= 60, name + ": Godot's game loop runs at 60 ticks a second at least: " + fps);
		System.out.println("GodotInteropTest: " + name + " replays the same in Godot (" + h.get(h.size() - 1) + ", " + Math.round(fps) + " ticks/s headless)");
	}


	/** No error of a script, of loading or of Godot itself in its output */
	static boolean clean(String out) {
		return !out.contains("SCRIPT ERROR") && !out.contains("Parse Error") && !out.contains("ERROR:") && !out.contains("WARNING:");
	}

	static String tool(String name) {
		return root.resolve("tests/data/godot/" + name).toAbsolutePath().toString();
	}

	static List<String> lines(String s) {
		List<String> out = new ArrayList<>();
		for (String l : s.split("\r?\n")) if (!l.isBlank()) out.add(l.strip());
		return out;
	}

	/** Two backgrounds (Pages with a Next button and a Note field of its own on each card; End), three cards (Three has a Home
	 *  button); the stack's script puts each message it gets into the message box */
	static String navStackXml() {
		String stackScript = String.join("\n", "on openStack", "  log \"openStack\"", "end openStack",
			"on openBackground", "  log \"openBackground \" & the short name of this background", "end openBackground",
			"on openCard", "  log \"openCard \" & the short name of this card", "  if the number of bg fields > 0 then log \"note \" & field \"Note\"", "end openCard",
			"on closeCard", "  log \"closeCard \" & the short name of this card", "end closeCard",
			"on closeBackground", "  log \"closeBackground \" & the short name of this background", "end closeBackground",
			"on arrowKey which", "  log \"arrowKey \" & which", "  pass arrowKey", "end arrowKey",
			"on log what", "  put what into msg", "end log");
		String next = navPart("button", 1, "Next", 380, 290, 480, 316,
			"on mouseUp\n  log \"mouseUp \" & the short name of me\n  go next card\nend mouseUp");
		String note = navPart("field", 2, "Note", 40, 40, 300, 120, "");
		String home = navPart("button", 1, "Home", 40, 290, 140, 316,
			"on mouseUp\n  log \"mouseUp \" & the short name of me\n  go card \"One\"\nend mouseUp");
		return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>2</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>3</cardCount>\n"
			+ "\t\t<firstCardID>3001</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>512</width>\n\t\t\t<height>342</height>\n"
			+ "\t\t</cardSize>\n\t\t<script>" + StackText.escape(stackScript) + "</script>\n\t</stack>\n"
			+ navLayer("background", 2000, "Pages", null, next + note) + navLayer("background", 2001, "End", null, "")
			+ navLayer("card", 3001, "One", "2000", navText(2, "first")) + navLayer("card", 3002, "Two", "2000", navText(2, "second"))
			+ navLayer("card", 3003, "Three", "2001", home) + "</stackfile>\n";
	}

	static String navLayer(String tag, int id, String name, String bg, String inside) {
		return "\t<" + tag + ">\n\t\t<id>" + id + "</id>\n\t\t<bitmap></bitmap>\n\t\t<cantDelete> <false /> </cantDelete>\n"
			+ "\t\t<showPict> <true /> </showPict>\n\t\t<dontSearch> <false /> </dontSearch>\n"
			+ (bg != null ? "\t\t<background>" + bg + "</background>\n" : "") + inside
			+ "\t\t<name>" + name + "</name>\n\t\t<script></script>\n\t</" + tag + ">\n";
	}

	static String navPart(String type, int id, String name, int l, int t, int r, int b, String script) {
		String common = "\t\t\t<rect>\n\t\t\t\t<left>" + l + "</left>\n\t\t\t\t<top>" + t + "</top>\n\t\t\t\t<right>" + r
			+ "</right>\n\t\t\t\t<bottom>" + b + "</bottom>\n\t\t\t</rect>\n";
		String own = type.equals("button")
			? "\t\t\t<visible> <true /> </visible>\n\t\t\t<enabled> <true /> </enabled>\n" + common + "\t\t\t<style>roundRect</style>\n"
				+ "\t\t\t<showName> <true /> </showName>\n\t\t\t<highlight> <false /> </highlight>\n\t\t\t<family>0</family>\n"
				+ "\t\t\t<autoHighlight> <true /> </autoHighlight>\n\t\t\t<textAlign>center</textAlign>\n"
			: "\t\t\t<visible> <true /> </visible>\n\t\t\t<sharedText> <false /> </sharedText>\n\t\t\t<lockText> <true /> </lockText>\n"
				+ common + "\t\t\t<style>rectangle</style>\n\t\t\t<textAlign>left</textAlign>\n";
		return "\t\t<part>\n\t\t\t<id>" + id + "</id>\n\t\t\t<type>" + type + "</type>\n" + own
			+ "\t\t\t<textFontID>0</textFontID>\n\t\t\t<textSize>12</textSize>\n\t\t\t<textStyle>plain</textStyle>\n"
			+ "\t\t\t<name>" + name + "</name>\n\t\t\t<script>" + StackText.escape(script) + "</script>\n\t\t</part>\n";
	}

	static String navText(int id, String text) {
		return "\t\t<content>\n\t\t\t<layer>background</layer>\n\t\t\t<id>" + id + "</id>\n\t\t\t<text>" + text + "</text>\n\t\t</content>\n";
	}

	/** Godot's own data (editor settings, caches) in the test's folder, not the user's */
	static Path godotHome;

	static String run(Path work, String... cmd) throws Exception {
		ProcessBuilder pb = new ProcessBuilder(cmd).directory(work.toFile()).redirectErrorStream(true);
		if (godotHome != null) pb.environment().put("HOME", godotHome.toString());
		Process pr = pb.start();
		String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		pr.waitFor();
		return out;
	}
}
