import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Tweens (TWEEN-SPEC-ja.md, stage 1) in the player's loop (PlayerSim), on a stack of level hz1: the curves (the timelines'
 * five, bounce and elastic, 0 and 1 at the ends); tween the property of … on a plain card (no stepRate) and on a card whose
 * game loop ticks; to, by, from, after, looping, back and forth, as; whole numbers without drift; scale given as one number,
 * colours, a 3D turn the short way and by more than a whole turn; a value of its own (tweenStep); tweenDone once, after all the
 * values are in, in the order started, and a next tween from it; a set, a later tween, stop tween, a deleted object, another
 * card, pause game; wait until not the tweening of …, a loop without a wait; the mark that the card has changes only at the end;
 * a setProp handler; the errors are the statement's; "tween" as a handler's, a variable's name and in a HyperCard stack.
 */
public class TweenTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static boolean near(double a, double b, double by) { return Math.abs(a - b) <= by; }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
	private static void run(PlayerSim sim, long millis) { long end = sim.nanoTime() + millis * 1_000_000L; while (sim.nanoTime() < end) sim.turns(1); }
	/** runs; whether the card ever had changes to save (the player saves them by itself soon after) */
	private static boolean runMarked(PlayerSim sim, OCard cd, long millis) {
		boolean marked = cd.changed;
		for (long end = sim.nanoTime() + millis * 1_000_000L; sim.nanoTime() < end; marked |= cd.changed) sim.turns(1);
		return marked;
	}
	private static String global(String n) { return CorePlayerTest.global(n); }
	/** Both sides of a moment: the value is between what the formula gives a little before and a little after */
	private static void within(double v, double a, double b, String what) { check(v >= Math.min(a, b) - 1e-6 && v <= Math.max(a, b) + 1e-6, what + ": " + v + " not in " + a + " to " + b); }

	public static void main(String[] args) throws Exception {
		if (System.getProperty("tweentest.web") != null) { web(System.getProperty("tweentest.web")); System.exit(0); }
		curves();
		authoring();
		Path dir = Files.createTempDirectory("hz-tween");
		Path folder = dir.resolve("Tween.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard cd = stack.curCard;
		String card = fn(sim, "the id of this card");
		cd.setScript("on tweenDone n, p\nglobal gLog\nput n & \":\" & p & \":\" & the short name of the target & \";\" after gLog\nend tweenDone\n"
			+ "on tweenStep n, v\nglobal gSteps, gValue, gLog\nadd 1 to gSteps\nput v into gValue\nif v is 10 then put \"step10;\" after gLog\nend tweenStep\n"
			+ "on waitForIt\nglobal gSaw\ntween the loc of card button \"B\" to 300,200 in 0.3 seconds\nwait until not the tweening of card button \"B\"\nput the loc of card button \"B\" into gSaw\nend waitForIt\n"
			+ "on spinForIt\nglobal gSaw\ntween the loc of card button \"B\" to 100,100 in 0.1 seconds\nput 0 into k\nrepeat while the tweening of card button \"B\"\nadd 1 to k\nend repeat\nput the loc of card button \"B\" into gSaw\nend spinForIt\n"
			+ "on valueOf\ntween \"score\" from 0 to 10 in 0.6 seconds with easing \"linear\"\nend valueOf");
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton b = cd.btnList.get(cd.btnList.size() - 1);
		b.setName("B");
		msg(sim, "global gLog, gSteps, gValue, gSaw");
		msg(sim, "put empty into gLog");
		msg(sim, "put 0 into gSteps");
		msg(sim, "send \"tweenDone\" to this stack"); // (no handler there takes it: quiet)

		plainCard(sim, cd, b);
		values(sim, cd);
		sprites(sim, cd);
		rules(sim, cd, b, card);
		compatibility(sim, dir);
		System.out.println("TweenTest: OK");
	}

	/** -Dtweentest.web=<folder>: a stack of a plain card and a game card exported for the web twice, <folder>/plain and
	 *  <folder>/compiled (scripts compiled ahead of time); tools/wasm-core/tween-browser.cjs plays them in Chrome (stage 2) */
	private static void web(String folder) throws Exception {
		Path dir = Files.createTempDirectory("hz-tween-web");
		Path stackFolder = dir.resolve("Tween.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stackFolder);
		PlayerSim sim = PlayerSim.open(stackFolder.toString());
		TTalk.lockErrorDialogs = true;
		OStack stack = HZ.stack();
		stack.setScript("");
		String log = "on tweenDone n, p\n  global gLog\n  put n & \":\" & p & \":\" & the short name of the target & \";\" after gLog\nend tweenDone\n\n";
		for (String name : new String[]{"Plain", "Game"}) {
			CorePlayerTest.msg(sim, "doMenu \"New Background\"");
			CorePlayerTest.msg(sim, "set the editBkgnd to false");
			CorePlayerTest.msg(sim, "set the name of this card to \"" + name + "\"");
			CorePlayerTest.msg(sim, "choose browse tool");
		}
		msg(sim, "go card \"Plain\"");
		OCard plain = stack.curCard;
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		plain.fldList.get(plain.fldList.size() - 1).name = "Score";
		msg(sim, "set the rect of card field \"Score\" to 20,300,200,324");
		msg(sim, "create shape \"Box\"");
		plain.setScript(log + "on tweenStep n, v\n  global gSteps, gValue\n  add 1 to gSteps\n  put v into gValue\n  put round(v) into card field \"Score\"\nend tweenStep\n\n"
			+ "on setBox\n  set the kind of card shape \"Box\" to rectangle\n  set the stroke of card shape \"Box\" to none\n  set the rect of card shape \"Box\" to 80,120,120,160\n  set the fill of card shape \"Box\" to \"255,0,0\"\nend setBox\n\n"
			+ "on goBox\n  tween the loc of card shape \"Box\" to 400,240 in 1 second as \"go\"\n  tween the fill of card shape \"Box\" to \"0,0,255\" in 1 second\nend goBox\n\n"
			+ "on count\n  tween \"score\" from 0 to 120 in 0.8 seconds with easing \"easeOut\"\nend count\n\n"
			+ "on waitForIt\n  global gSaw\n  tween the loc of card shape \"Box\" to 300,200 in 0.3 seconds\n  wait until not the tweening of card shape \"Box\"\n  put the loc of card shape \"Box\" into gSaw\nend waitForIt\n\n"
			+ "on spinForIt\n  global gSaw\n  tween the loc of card shape \"Box\" to 100,140 in 0.2 seconds\n  put 0 into k\n  repeat while the tweening of card shape \"Box\"\n    add 1 to k\n  end repeat\n  put the loc of card shape \"Box\" into gSaw\nend spinForIt");
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton b = plain.btnList.get(plain.btnList.size() - 1);
		b.setName("Go");
		msg(sim, "set the rect of card button \"Go\" to 20,30,100,54");
		b.setScript("on mouseUp\n  goBox\nend mouseUp");
		msg(sim, "send \"setBox\" to this card");
		msg(sim, "go card \"Game\"");
		OCard game = stack.curCard;
		msg(sim, "create sprite \"Boy\"");
		game.setScript(log + "on stepFrame dt\n  global gTicks\n  add 1 to gTicks\nend stepFrame\n\n"
			+ "on goBoy\n  set the loc of sprite \"Boy\" to 10,10\n  set the rotation of sprite \"Boy\" to 0\n  tween the loc of sprite \"Boy\" to 210.5,110 in 1 second as \"go\"\n"
			+ "  tween the rotation of sprite \"Boy\" by 90 in 0.4 seconds looping 2 times back and forth as \"spin\"\nend goBoy");
		msg(sim, "set the stepRate of this card to 60");
		msg(sim, "go card \"Plain\"");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		check(stack.saveXML.saveStackNow(), "save the Web fixture");
		Files.createDirectories(Path.of(folder));
		java.io.File player = new java.io.File("build/wasm-core/web-player");
		WebExport.export(stack, player, new java.io.File(folder, "plain"));
		WebExport.Options options = new WebExport.Options();
		options.compileScripts = true;
		WebExport.export(stack, player, new java.io.File(folder, "compiled"), options);
		check(options.compiled != null && options.compiled.failure == null, "compiled ahead of time: " + (options.compiled == null ? "no compiler" : options.compiled.failure));
		System.out.println("TweenTest: exported to " + folder + " (" + options.compiled.summary + ")");
	}

	private static void curves() {
		Easing[] mine = {Easing.LINEAR, Easing.EASE, Easing.EASE_IN, Easing.EASE_OUT, Easing.OVERSHOOT};
		Timeline.Curve[] theirs = {Timeline.Curve.LINEAR, Timeline.Curve.EASE, Timeline.Curve.EASE_IN, Timeline.Curve.EASE_OUT, Timeline.Curve.OVERSHOOT};
		for (int i = 0; i < mine.length; i++)
			for (int k = 0; k <= 100; k++) check(near(mine[i].apply(k / 100.0), theirs[i].apply(k / 100.0), 1e-12), mine[i] + " is the timelines' at " + k);
		for (Easing e : Easing.values()) {
			check(e.apply(0) == 0 && e.apply(1) == 1 && e.apply(-1) == 0 && e.apply(2) == 1, e + " starts at 0 and ends at 1");
			double last = 0;
			for (int k = 1; k <= 2000; k++) { double v = e.apply(k / 2000.0); check(near(v, last, 0.03), e + " has no jump at " + k + ": " + last + " to " + v); last = v; }
			check(Easing.named(e.word.toUpperCase()) == e, e + " found by its name in any case");
		}
		check(Easing.named("wobble") == null, "an unknown curve");
		int touches = 0;
		for (int k = 1; k < 2000; k++) { double v = Easing.BOUNCE.apply(k / 2000.0); if (v > Easing.BOUNCE.apply((k - 1) / 2000.0) && v > Easing.BOUNCE.apply((k + 1) / 2000.0)) touches++; check(v <= 1 + 1e-9, "bounce stays under 1"); }
		check(touches == 3, "bounce touches the end three times on the way: " + touches);
		double most = 0;
		for (int k = 0; k <= 1000; k++) most = Math.max(most, Easing.ELASTIC.apply(k / 1000.0));
		check(most > 1.2 && most < 1.5, "elastic goes past the end: " + most);
	}

	/** Check Syntax and the export to Godot: the built-in forms, and a stack's own tween */
	private static void authoring() {
		String at = "tween the loc of sprite \"Boy\" to 320,200 in ";
		check(lint(at + "0.5 seconds with easing \"easeOut\" after 1 second looping 3 times back and forth as \"go\"").isEmpty(), "a good line");
		check(lint("tween \"score\" from 0 to the number of words in field \"A\" in 30 ticks").isEmpty(), "a value of its own, an in of an expression");
		check(lint(at + "0.5 seconds with easing the ease of me").isEmpty(), "a curve worked out as it runs");
		check(lint(at + "0.5").toString().contains("unit"), "no unit: " + lint(at + "0.5"));
		check(lint(at + "1 second with easing \"wobble\"").toString().contains("No such easing"), "no such curve");
		check(lint("tween the loc of me to 1,2").toString().contains("Use tween the"), "no time");
		check(lint("tween ref, \"position\", \"0,0,0\", 0.2, \"out\", empty", "end f", "on tween ref, prop, v, dur, ease, msg", "put 1 into x").isEmpty(), "the stack's own tween is not checked");
		// (stage 3: the runtime does them - a line it interprets, no line that does nothing: tools/godot/tween.sh)
		for (String runs : new String[] {"tween the loc of sprite \"Boy\" to 320,200 in 0.5 seconds", "tween \"score\" from 0 to 10 in 1 second", "stop tweens", "stop tween \"a\" at end"})
			check(godot(runs).startsWith("[interpreted ") && !godot(runs).contains("unsupported"), "Godot: " + runs + ": " + godot(runs));
		for (String runs : new String[] {"put the tweening of me into x", "put the tweens into x", "wait until not the tweening of me"})
			check(godot(runs).equals("[]"), "Godot: " + runs + ": " + godot(runs));
		check(godot("tween ref, \"position\", \"0,0,0\", 0.2, \"out\", empty").equals("[]"), "Godot: a stack's own tween is a call: " + godot("tween ref, \"position\", \"0,0,0\", 0.2, \"out\", empty"));
	}
	private static java.util.List<String> lint(String... lines) {
		java.util.List<String> script = new java.util.ArrayList<>(java.util.List.of("on f"));
		script.addAll(java.util.List.of(lines));
		script.add(lines.length > 2 ? "end tween" : "end f");
		java.util.List<String> said = new java.util.ArrayList<>();
		ScriptLint.check(script, new ScriptLint.Names(), (line, warning, message, args) -> { if (!warning) said.add(line + ": " + message); });
		return said;
	}
	private static String godot(String line) { return GodotScriptCompiler.compile("on f ref\n  " + line + "\nend f\n", "HZButton", "b.hts").problems.toString(); }

	/** A card with no stepRate, sprites or 3D: a button, a field's size, colours, a shape */
	private static void plainCard(PlayerSim sim, OCard cd, OButton b) throws Exception {
		msg(sim, "set the rect of card button \"B\" to 80,90,120,110");
		check(!GameLoop.drives(cd), "a plain card");
		sim.turns(5);
		cd.changed = false;
		long t0 = sim.nanoTime();
		msg(sim, "tween the loc of card button \"B\" to 300,200 in 1 second with easing \"linear\"");
		long t1 = sim.nanoTime();
		check(fn(sim, "the tweening of card button \"B\"").equals("true") && fn(sim, "the tweens").equals(",loc,card button id " + b.id), "it goes on: " + fn(sim, "the tweens"));
		boolean marked = runMarked(sim, cd, 400);
		String[] at = fn(sim, "the loc of card button \"B\"").split(",");
		long t2 = sim.nanoTime();
		within(Double.parseDouble(at[0]), 100 + 200 * ((t2 - t1) / 1e9 - 0.08) - 1, 100 + 200 * (t2 - t0) / 1e9 + 1, "half way across");
		check(near((Double.parseDouble(at[0]) - 100) / 2, Double.parseDouble(at[1]) - 100, 1), "on the line: " + at[0] + "," + at[1]);
		check(!marked && !cd.changed, "the values on the way are no change to save");
		check(global("gLog").isEmpty(), "not done yet: " + global("gLog"));
		marked = runMarked(sim, cd, 900);
		check(fn(sim, "the loc of card button \"B\"").equals("300,200") && fn(sim, "the tweening of card button \"B\"").equals("false") && fn(sim, "the tweens").isEmpty(), "at the end: " + fn(sim, "the loc of card button \"B\""));
		check(marked, "the last value is a change to save");
		check(global("gLog").equals(":loc:B;"), "tweenDone once, to the button and up to the card: " + global("gLog"));

		// whole numbers: seven pixels in a second does not drift; by; a name; ticks and milliseconds
		msg(sim, "put empty into gLog");
		msg(sim, "tween the loc of card button \"B\" by 7,-7 in 60 ticks as \"slow\"");
		check(fn(sim, "the tweens").startsWith("slow,loc,"), "its name");
		run(sim, 1200);
		check(fn(sim, "the loc of card button \"B\"").equals("307,193") && global("gLog").equals("slow:loc:B;"), "by, exactly there: " + fn(sim, "the loc of card button \"B\"") + " " + global("gLog"));
		msg(sim, "tween the left of card button \"B\" to 10 in 600 milliseconds");
		msg(sim, "tween the top of card button \"B\" to 20 in 700 ms");
		check(fn(sim, "the number of lines in the tweens").equals("2"), "across and down are two things");
		run(sim, 900);
		check(fn(sim, "the topLeft of card button \"B\"").equals("10,20"), "both there: " + fn(sim, "the topLeft of card button \"B\""));

		// from is there at once, also while the delay lasts; without from it starts at what it is then
		msg(sim, "tween the width of card button \"B\" from 40 to 90 in 0.1 seconds after 0.4 seconds");
		check(b.width == 40, "from at once: " + b.width);
		run(sim, 200);
		check(b.width == 40 && fn(sim, "the tweening of card button \"B\"").equals("true"), "it waits");
		run(sim, 500);
		check(b.width == 90, "after the delay: " + b.width);
		msg(sim, "tween the height of card button \"B\" to 60 in 0.1 seconds after 0.3 seconds");
		msg(sim, "put the height of card button \"B\" into gSaw");
		check(global("gSaw").equals("20"), "as it is until then: " + global("gSaw"));
		run(sim, 600);
		check(b.height == 60, "the height: " + b.height);

		// looping n times, back and forth, until stopped
		msg(sim, "put empty into gLog");
		msg(sim, "tween the loc of card button \"B\" from 100,100 to 200,100 in 0.1 seconds looping 3 times back and forth as \"swing\"");
		run(sim, 300);
		check(fn(sim, "the tweening of card button \"B\"").equals("true"), "three times there and back take 0.6 seconds");
		run(sim, 500);
		check(fn(sim, "the loc of card button \"B\"").equals("100,100") && global("gLog").equals("swing:loc:B;"), "it ends where it began: " + fn(sim, "the loc of card button \"B\"") + " " + global("gLog"));
		cd.changed = false;
		msg(sim, "tween the width of card button \"B\" to 120 in 0.2 seconds looping back and forth as \"pulse\"");
		marked = runMarked(sim, cd, 1500);
		check(fn(sim, "the tweening of card button \"B\"").equals("true") && !marked, "until it is stopped, nothing to save");
		msg(sim, "stop tween \"pulse\" at end");
		check(b.width == 90 && fn(sim, "the tweens").isEmpty(), "stopped where it ends: " + b.width);
		msg(sim, "tween the width of card button \"B\" to 120 in 1 second as \"pulse\"");
		run(sim, 400);
		msg(sim, "stop tween \"PULSE\"");
		int stopped = b.width;
		run(sim, 900);
		check(b.width == stopped && stopped > 90 && stopped < 120, "stopped on the way: " + stopped);
		msg(sim, "stop tween \"none of that name\"");

		// colours, a custom property, 0 seconds
		msg(sim, "set the backColor of card button \"B\" to 0,0,0");
		msg(sim, "tween the backColor of card button \"B\" to \"red\" in 1 second with easing \"linear\"");
		run(sim, 500);
		String[] c = fn(sim, "the backColor of card button \"B\"").split(",");
		check(Integer.parseInt(c[0]) > 60 && Integer.parseInt(c[0]) < 240 && c[1].equals("0"), "half way to red: " + String.join(",", c));
		run(sim, 800);
		check(fn(sim, "the backColor of card button \"B\"").equals("255,0,0"), "red: " + fn(sim, "the backColor of card button \"B\""));
		msg(sim, "set the power of card button \"B\" to 0");
		msg(sim, "tween the power of card button \"B\" to 1 in 1 second with easing \"linear\"");
		run(sim, 500);
		double p = Double.parseDouble(fn(sim, "the power of card button \"B\""));
		check(p > 0.3 && p < 0.95, "a property of the script's own, with its fraction: " + p);
		msg(sim, "put empty into gLog");
		msg(sim, "tween the loc of card button \"B\" to 150,150 in 0 seconds as \"now\"");
		check(fn(sim, "the loc of card button \"B\"").equals("150,150"), "0 seconds: there at once");
		run(sim, 50);
		check(global("gLog").contains("now:loc:B;"), "and done: " + global("gLog"));
		msg(sim, "stop tweens");

		// an expression's own in, to and from; a variable that holds the object's name; me
		msg(sim, "put \"card button B\" into gObj");
		msg(sim, "tween the loc of card button (\"B\") to (the number of chars in \"abc\") * 50, item 2 of \"1,160,3\" in (the number of words in \"a b\") / 20 seconds");
		run(sim, 300);
		check(fn(sim, "the loc of card button \"B\"").equals("150,160"), "expressions: " + fn(sim, "the loc of card button \"B\""));

		// a shape: the opacity is whole numbers of 0 to 100, its fill keeps its alpha
		msg(sim, "create shape \"S\"");
		msg(sim, "set the opacity of shape \"S\" to 50");
		msg(sim, "tween the opacity of shape \"S\" to 100 in 0.2 seconds with easing \"overshoot\"");
		msg(sim, "set the fill of shape \"S\" to \"#80000000\"");
		msg(sim, "tween the fill of shape \"S\" to \"#80FF0000\" in 0.2 seconds");
		run(sim, 100);
		String fill = fn(sim, "the fill of shape \"S\"");
		check(fill.startsWith("#80") && !fill.equals("#80000000"), "the fill's alpha stays: " + fill);
		run(sim, 400);
		check(fn(sim, "the opacity of shape \"S\"").equals("100") && fn(sim, "the fill of shape \"S\"").equals("#80FF0000"), "the shape: " + fn(sim, "the opacity of shape \"S\"") + " " + fn(sim, "the fill of shape \"S\""));
		// nothing is on its way: the loop has nothing to wake for
		check(Tweens.none() && GameLoop.poll() < 0, "nothing left to look at");
	}

	/** tween name from … to … */
	private static void values(PlayerSim sim, OCard cd) throws Exception {
		msg(sim, "put empty into gLog");
		msg(sim, "put 0 into gSteps");
		msg(sim, "valueOf");
		check(fn(sim, "the tweens").equals("score,,"), "a value of its own: " + fn(sim, "the tweens"));
		run(sim, 100);
		double v = Double.parseDouble(global("gValue"));
		check(v > 0 && v < 10 && Integer.parseInt(global("gSteps")) >= 2, "on its way: " + v + " in " + global("gSteps"));
		run(sim, 700);
		check(global("gValue").equals("10") && global("gLog").startsWith("step10;score::"), "the last value, then tweenDone: " + global("gLog"));
		// the same name takes it over; stop tween
		msg(sim, "valueOf");
		msg(sim, "valueOf");
		check(fn(sim, "the number of lines in the tweens").equals("1"), "one of a name");
		msg(sim, "stop tween \"score\"");
		check(fn(sim, "the tweens").isEmpty(), "stopped");
	}

	/** On a card whose game loop ticks: sprites and 3D nodes */
	private static void sprites(PlayerSim sim, OCard cd) throws Exception {
		msg(sim, "create sprite \"Boy\"");
		OSprite s = cd.sprites.get(cd.sprites.size() - 1);
		msg(sim, "set the loc of sprite \"Boy\" to 10,10");
		check(GameLoop.drives(cd), "the game loop runs it");
		msg(sim, "put empty into gLog");
		msg(sim, "tween the loc of sprite \"Boy\" to 110.5,60 in 0.5 seconds as \"go\"");
		msg(sim, "tween the scale of sprite \"Boy\" to 2 in 0.5 seconds");
		msg(sim, "tween the opacity of sprite \"Boy\" to 0 in 0.5 seconds with easing \"easeOut\"");
		long frames = GameLoop.frameCount();
		run(sim, 250);
		check(GameLoop.frameCount() > frames, "its ticks go on while a tween does");
		check(s.x != Math.rint(s.x) || s.y != Math.rint(s.y), "with its fraction: " + s.x + "," + s.y);
		check(near((s.x - 10) / 100.5, (s.y - 10) / 50, 1e-6) && s.scaleX > 1 && s.scaleX < 2 && s.opacity < 100, "all of them: " + s.x + " " + s.scaleX + " " + s.opacity);
		run(sim, 500);
		check(s.x == 110.5 && s.y == 60 && s.scaleX == 2 && s.opacity == 0, "there: " + s.x + "," + s.y + " " + s.scaleX + " " + s.opacity);
		check(global("gLog").equals("go:loc:Boy;:scale:Boy;:opacity:Boy;"), "done in the order they were started: " + global("gLog"));
		long still = GameLoop.frameCount();
		run(sim, 200);
		check(GameLoop.frameCount() == still, "then nothing steps");

		// two that end at the same moment: the values of both are in when the first tweenDone comes; the next starts from it
		s.setScript("on tweenDone n, p\nglobal gSaw\nif n is \"first\" then\nput the rotation of me into gSaw\ntween the loc of me to 5,5 in 0.1 seconds as \"next\"\nend if\npass tweenDone\nend tweenDone");
		msg(sim, "put empty into gLog");
		sim.turns(3);
		msg(sim, "do \"tween the loc of sprite \" & quote & \"Boy\" & quote & \" to 0,0 in 0.1 seconds as first\" & return & \"tween the rotation of sprite 1 by 90 in 0.1 seconds as second\"");
		run(sim, 500);
		check(global("gSaw").equals("90"), "the other's value is in: " + global("gSaw"));
		check(global("gLog").equals("first:loc:Boy;second:rotation:Boy;next:loc:Boy;") && s.x == 5, "and the next one from it: " + global("gLog"));
		s.setScript("");

		// a size that goes past its end does not turn over
		msg(sim, "set the scale of sprite \"Boy\" to 1,1");
		msg(sim, "tween the scale of sprite \"Boy\" to 0 in 0.5 seconds with easing \"overshoot\"");
		for (int i = 0; i < 30; i++) { run(sim, 20); check(s.scaleX >= 0, "not below 0: " + s.scaleX); }
		check(s.scaleX == 0, "0 at the end");
		msg(sim, "set the scale of sprite \"Boy\" to 1");
		msg(sim, "tween the scale of sprite \"Boy\" to 3,2 in 0.1 seconds");
		run(sim, 300);
		check(s.scaleX == 3 && s.scaleY == 2, "one number to two: " + s.scaleX + "," + s.scaleY);
		check(error(sim, "tween the tint of sprite \"Boy\" to \"red\" in 1 second").contains("with from"), "no tint now: from is needed");
		msg(sim, "tween the tint of sprite \"Boy\" from \"white\" to \"red\" in 0.1 seconds");
		run(sim, 300);
		check(fn(sim, "the tint of sprite \"Boy\"").equals("255,0,0"), "the tint: " + fn(sim, "the tint of sprite \"Boy\""));

		// 3D: a place, a turn the short way, by more than a whole turn, scale from one number
		msg(sim, "create model3D \"M\"");
		ONode3D m = Scene3DWorld.shown(cd).shownNodes().stream().filter(n -> n.name.equals("M")).findFirst().orElseThrow();
		msg(sim, "set the rotation of model3D \"M\" to 0,170,0");
		msg(sim, "tween the rotation of model3D \"M\" to 0,-170,0 in 0.5 seconds with easing \"linear\"");
		msg(sim, "tween the position of model3D \"M\" to 1,2,3 in 0.5 seconds with easing \"linear\"");
		msg(sim, "tween the scale of model3D \"M\" to 0.05 in 0.5 seconds");
		run(sim, 250);
		double yaw = Math.toDegrees(2 * Math.atan2(Math.abs(m.rotation[1]), Math.abs(m.rotation[3])));
		check(yaw > 169.5, "the short way, over 180: " + yaw);
		check(m.position[0] > 0.1 && near(m.position[1], 2 * m.position[0], 1e-5) && near(m.position[2], 3 * m.position[0], 1e-5), "on the line in space: " + m.position[0]);
		run(sim, 500);
		check(fn(sim, "the position of model3D \"M\"").equals("1,2,3") && fn(sim, "the rotation of model3D \"M\"").equals("0,-170,0") && fn(sim, "the scale of model3D \"M\"").equals("0.05"), "there: " + fn(sim, "the rotation of model3D \"M\""));
		msg(sim, "set the rotation of model3D \"M\" to 0,0,0");
		msg(sim, "tween the rotation of model3D \"M\" by 0,720,0 in 1 second with easing \"linear\"");
		boolean opposite = false, home = false;
		for (int i = 0; i < 45; i++) { run(sim, 10); double c = Math.abs(m.rotation[3]); if (c < 0.2) opposite = true; else if (opposite && c > 0.95) home = true; }
		check(opposite && home, "by 720 turns twice: a whole turn before the half of its time");
		run(sim, 900);
		check(near(Math.abs(m.rotation[3]), 1, 1e-4), "and ends as it was");
		check(error(sim, "tween the rotation of model3D \"M\" to 90 in 1 second").contains("3"), "a 3D turn needs three numbers");
		msg(sim, "delete model3D \"M\"");
	}

	/** set, another tween, a deleted object, the pause, another card, waiting, errors */
	private static void rules(PlayerSim sim, OCard cd, OButton b, String card) throws Exception {
		msg(sim, "set the loc of card button \"B\" to 100,100");
		msg(sim, "put empty into gLog");
		// a set takes it over; what is not the place does not
		msg(sim, "tween the loc of card button \"B\" to 400,100 in 1 second");
		run(sim, 200);
		msg(sim, "set the name of card button \"B\" to \"B\"");
		check(fn(sim, "the tweening of card button \"B\"").equals("true"), "another property: it goes on");
		msg(sim, "set the rect of card button \"B\" to 10,10,50,30");
		check(fn(sim, "the tweening of card button \"B\"").equals("false"), "a set of its place ends it");
		run(sim, 1100);
		check(fn(sim, "the rect of card button \"B\"").equals("10,10,50,30") && global("gLog").isEmpty(), "where the set put it, no tweenDone: " + global("gLog"));
		// a later tween goes on from where it is
		msg(sim, "tween the loc of card button \"B\" to 400,20 in 1 second");
		run(sim, 500);
		int mid = b.left;
		msg(sim, "tween the loc of card button \"B\" to 30,20 in 0.5 seconds");
		check(fn(sim, "the number of lines in the tweens").equals("1") && Math.abs(b.left - mid) < 60, "one at a time, from where it is: " + mid + " " + b.left);
		run(sim, 800);
		check(fn(sim, "the loc of card button \"B\"").equals("30,20") && global("gLog").equals(":loc:B;"), "one tweenDone: " + global("gLog"));
		// stop tweens of an object
		msg(sim, "tween the loc of card button \"B\" to 400,20 in 1 second");
		msg(sim, "tween the loc of sprite \"Boy\" to 50,50 in 1 second");
		msg(sim, "stop tweens of card button \"B\" at end");
		check(fn(sim, "the loc of card button \"B\"").equals("400,20") && fn(sim, "the tweens").contains("sprite"), "that object's only");
		msg(sim, "stop tweens");
		check(fn(sim, "the tweens").isEmpty(), "all of them");
		// its object deleted: quietly gone
		msg(sim, "put empty into gLog");
		msg(sim, "create sprite \"Gone\"");
		msg(sim, "tween the loc of sprite \"Gone\" to 50,50 in 0.2 seconds");
		msg(sim, "delete sprite \"Gone\"");
		run(sim, 500);
		check(global("gLog").isEmpty() && Tweens.none(), "nothing for a deleted object: " + global("gLog"));

		// pause game: still, then on from there; the Game Monitor's step
		msg(sim, "set the loc of sprite \"Boy\" to 0,0");
		OSprite s = cd.sprites.get(0);
		msg(sim, "tween the loc of sprite \"Boy\" to 600,0 in 1 second with easing \"linear\"");
		run(sim, 300);
		msg(sim, "pause game");
		double held = s.x;
		run(sim, 1000);
		check(s.x == held && held > 0, "still while the game is paused: " + s.x);
		GameLoop.stepOnce();
		sim.turns(3);
		// (a step is 10 across; up to one more lies between the last step and the pause)
		check(s.x - held > 9.9 && s.x - held < 20.5, "a step of the paused game: " + (s.x - held));
		msg(sim, "resume game");
		run(sim, 100);
		check(s.x > held && s.x < 600, "on from there: " + s.x);
		run(sim, 1000);
		check(s.x == 600, "and to its end");

		// a handler that waits, one that only looks
		msg(sim, "set the loc of card button \"B\" to 10,10");
		msg(sim, "waitForIt");
		check(global("gSaw").equals("300,200"), "wait until not the tweening: " + global("gSaw"));
		sim.nanosPerLook = 1_000_000L; // (the simulated clock goes on while a handler runs)
		msg(sim, "spinForIt");
		sim.nanosPerLook = 0;
		check(global("gSaw").equals("100,100"), "a loop without a wait: " + global("gSaw"));
		run(sim, 100);

		// a setProp handler gets the values
		b.setScript("setProp level v\nglobal gSaw\nput v into gSaw\npass level\nend level");
		msg(sim, "set the level of card button \"B\" to 0");
		msg(sim, "tween the level of card button \"B\" to 5 in 0.2 seconds");
		run(sim, 100);
		double lv = Double.parseDouble(global("gSaw"));
		check(lv > 0 && lv < 5, "setProp on the way: " + lv);
		run(sim, 300);
		check(global("gSaw").equals("5") && fn(sim, "the level of card button \"B\"").equals("5"), "setProp at the end: " + global("gSaw"));
		b.setScript("");

		// another card: at its end, kept with the card, no tweenDone; one that loops is back where it was
		msg(sim, "put empty into gLog");
		msg(sim, "set the rect of card button \"B\" to 80,90,120,110");
		run(sim, 50);
		msg(sim, "tween the loc of card button \"B\" to 250,150 in 5 seconds");
		msg(sim, "tween the width of shape \"S\" to 333 in 0.2 seconds looping back and forth");
		String width = fn(sim, "the width of shape \"S\"");
		run(sim, 130);
		msg(sim, "go to first card");
		run(sim, 200);
		check(Tweens.none() && global("gLog").isEmpty(), "gone with the card: " + global("gLog"));
		msg(sim, "go to " + card);
		check(fn(sim, "the loc of card button \"B\"").equals("250,150"), "at its last value: " + fn(sim, "the loc of card button \"B\""));
		int w = Integer.parseInt(fn(sim, "the width of shape \"S\""));
		check(w < 333, "the one that loops at its first: " + w + " (" + width + ")");
		// an object of a card not shown: as a set
		msg(sim, "go to first card");
		msg(sim, "tween the loc of card button \"B\" of " + card + " to 77,78 in 3 seconds");
		check(Tweens.none(), "nothing to see there");
		msg(sim, "go to " + card);
		check(fn(sim, "the loc of card button \"B\"").equals("77,78"), "as a set does: " + fn(sim, "the loc of card button \"B\""));

		// errors: the statement's
		check(error(sim, "tween the loc of card button \"B\" to 1,2 in 1").contains("unit"), "a time without its unit");
		check(error(sim, "tween the loc of card button \"B\" to 1,2,3 in 1 second").contains("2"), "three numbers for a place");
		check(error(sim, "tween the loc of card button \"B\" to \"x,y\" in 1 second").contains("x,y"), "no numbers");
		check(error(sim, "tween the loc of card button \"B\" to 1,2 in 1 second with easing \"wobble\"").contains("elastic"), "an unknown curve: the names there are");
		check(error(sim, "tween the script of card button \"B\" to 1 in 1 second").contains("script"), "no tween of a script");
		check(error(sim, "tween the visible of card button \"B\" to false in 1 second").contains("visible"), "nor of visible");
		check(error(sim, "tween the loc of card button \"Nobody\" to 1,2 in 1 second").contains("Nobody"), "no such object");
		check(error(sim, "tween the loc of card button \"B\" to 1,2 in 0 seconds looping").contains("above 0"), "forever in no time");
		check(error(sim, "tween \"n\" to 5 in 1 second").contains("from"), "a value needs from");
		check(error(sim, "tween the opacity of shape \"S\" to 150 in 1 second").contains("100"), "an opacity over 100");
		check(error(sim, "set the tweening of card button \"B\" to true").contains("tweening"), "the tweening cannot be set");
		check(Tweens.none(), "none of them started one");

		// many at once, started and stepped quickly
		msg(sim, "repeat with i = 1 to 300\ncreate sprite (\"N\" & i)\ntween the loc of sprite (\"N\" & i) to 300,200 in 0.5 seconds\nend repeat");
		check(Tweens.count() == 300, "three hundred: " + Tweens.count());
		run(sim, 800);
		int there = 0;
		for (OSprite n : cd.sprites) if (n.name.startsWith("N") && n.x == 300 && n.y == 200) there++;
		check(there == 300 && Tweens.none(), "all there: " + there);
	}

	/** tween is still a name a stack may use */
	private static void compatibility(PlayerSim sim, Path dir) throws Exception {
		OCard cd = HZ.stack().curCard;
		// a handler of its own comes first, with its values apart by commas (Prism Isles' tween ref, prop, to, dur, ease, msg)
		cd.setScript("on tween ref, prop, toValue, dur, ease, doneMsg, blocks\nglobal gSaw\nput ref & \"|\" & prop & \"|\" & toValue & \"|\" & dur & \"|\" & ease & \"|\" & doneMsg & \"|\" & blocks into gSaw\nend tween\n"
			+ "on tryIt\nput 3 into k\nput 2 into x\ntween \"model3D\" && quote & \"Lv Crate\" && k & quote, \"position\", x * 1.5 & \",0,\" & x, 0.2, \"out\", \"crateMoved\" && k\nend tryIt\n"
			+ "on tryTwo\nput \"me\" into ref\ntween ref, \"rotation\", \"0,\" & 90 & \",0\", 0.1, \"out\", empty, false\nend tryTwo\n"
			+ "on tryName\nglobal gSaw\nput 5 into tween\nadd 2 to tween\nput tween * 2 into gSaw\nend tryName\n"
			+ "on tryNames\nglobal gSaw\nput 3 into tweens\nput \"yes\" into tweening\nadd 1 to tweens\nput tweens & tweening into gSaw\nend tryNames");
		msg(sim, "tryIt");
		check(global("gSaw").equals("model3D \"Lv Crate 3\"|position|3,0,2|0.2|out|crateMoved 3|"), "the stack's own tween: " + global("gSaw"));
		msg(sim, "tryTwo");
		check(global("gSaw").equals("me|rotation|0,90,0|0.1|out||false"), "with empty values: " + global("gSaw"));
		msg(sim, "tryName");
		check(global("gSaw").equals("14"), "a variable of that name: " + global("gSaw"));
		msg(sim, "tryNames");
		check(global("gSaw").equals("4yes"), "variables tweens and tweening: " + global("gSaw"));
		check(Tweens.none(), "the engine's did not start");
		// a HyperCard stack has no tween: the word is as unknown as any
		OStack st = HZ.stack();
		String was = st.compatText;
		st.compatText = StackCompat.HC2.id;
		try {
			msg(sim, "tryNames");
			check(global("gSaw").equals("4yes"), "the variables in a HyperCard stack: " + global("gSaw"));
			msg(sim, "tryName");
			check(global("gSaw").equals("14"), "tween as a variable there: " + global("gSaw"));
			msg(sim, "tryTwo");
			check(global("gSaw").startsWith("me|rotation|"), "a handler named tween there: " + global("gSaw"));
			cd.setScript("");
			error(sim, "tween the loc of card button \"B\" to 1,2 in 1 second");
			check(Tweens.none(), "no tween in a HyperCard stack");
		} finally { st.compatText = was; }
	}
}
