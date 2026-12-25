import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * State machines (STATE-MACHINE-SPEC-ja.md, stage 1) in the player's loop (PlayerSim): exitState then enterState with the
 * states they leave and enter, the target the object; the same state entered again; a state set in those handlers waits
 * for the change under way; 100 in a row is an error; lock messages; the states' names; previousState; the errors; the
 * stateTime on the game clock (a stepping card and a plain one, pause game, editing, another card, a background's, a
 * stack's, set), grown by the steps' dt at 20, 60 and 144 a second; the stateSpeed (stage 2: 0 holds, 0.5 half, kept by
 * a change, a paused game's step, not saved, a spawned copy from 1); the states as items in one line; a sprite spawned
 * from a template2D (its state, then enterState after spawned); saved and read again (and the text form), the time not; a
 * custom property of the name already there; a HyperCard stack. The stateTimeout (stage 4, §15): it goes when the time
 * comes, a change takes it away, the stateSpeed holds it, enterState sets the next one's, an empty name, the errors (when
 * set, and when it comes: a name no longer among the states), on a stepping card after the stepFrames of the step it
 * comes in (20, 60, 144 a second), saved and read again, a spawned copy's.
 */
public class StatesTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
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
	private static String global(String n) { return CorePlayerTest.global(n); }
	private static void near(double v, double want, double by, String what) { check(Math.abs(v - want) <= by, what + ": " + v + ", not " + want); }

	static final String W = "card button \"W\"";

	public static void main(String[] args) throws Exception {
		if (System.getProperty("statestest.web") != null) { web(System.getProperty("statestest.web")); System.exit(0); }
		Path dir = Files.createTempDirectory("hz-states");
		Path folder = dir.resolve("States.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard cd = stack.curCard;
		cd.setName("Game");
		cd.setScript("on enterState s, p\nglobal gLog\nput \"+\" & s & \"<\" & p & \"@\" & the state of the target & \";\" after gLog\n"
			+ "if s is \"wind\" then\nset the state of the target to \"slash\"\nput \"(\" & the state of the target & \")\" after gLog\nend if\n"
			+ "if s is \"ping\" then set the state of the target to \"pong\"\nif s is \"pong\" then set the state of the target to \"ping\"\n"
			+ "if s is \"tick\" then set the stateTimeout of the target to \"0.1,tock\"\nif s is \"tock\" then set the stateTimeout of the target to \"0.1,end\"\n"
			+ "global gTimed, gDoneAt, gSteps\nif s is \"run\" and gTimed is true then set the stateTimeout of the target to \"0.5,done\"\n"
			+ "if s is \"done\" then put gSteps into gDoneAt\n"
			+ "end enterState\n"
			+ "on exitState a, b\nglobal gLog\nput \"-\" & a & \">\" & b & \"@\" & the state of the target & \";\" after gLog\nend exitState\n"
			+ "on spawned\nglobal gLog\nput \"spawned;\" after gLog\nend spawned\n"
			+ "on lockedSet\nlock messages\nset the state of card button \"W\" to \"quiet\"\nend lockedSet\n"
			+ "on stepFrame dt\nglobal gRun, gSum, gWorst, gSteps\nif gRun is not true then exit stepFrame\n"
			+ "if gSteps is empty then\nset the state of card button \"W\" to \"run\"\nput 0 into gSum\nput 0 into gWorst\nput 0 into gSteps\nexit stepFrame\nend if\n"
			+ "add dt to gSum\nadd 1 to gSteps\nput max(gWorst, abs(gSum - the stateTime of card button \"W\")) into gWorst\nend stepFrame");
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton b = cd.btnList.get(cd.btnList.size() - 1);
		b.setName("W");
		msg(sim, "global gLog, gRun, gSum, gWorst, gSteps");
		msg(sim, "put empty into gLog");

		order(sim, b);
		names(sim);
		time(sim, cd, b);
		speed(sim, b);
		rates(sim);
		timeouts(sim, cd, b);
		spawn(sim, cd);
		compatibility(sim, b);
		saved(sim, folder, stack);
		System.out.println("StatesTest: OK");
		System.exit(0);
	}

	/** -Dstatestest.web=<folder>: a stack with a game card (stepRate 60: a button "W", a sprite "Guard" in state "rest" with
	 * its states, a template2D "Bat") exported for the web twice, <folder>/plain and <folder>/compiled (the scripts compiled
	 * ahead of time): tools/wasm-core/states-browser.cjs plays them in headless Chrome. */
	private static void web(String folder) throws Exception {
		Path dir = Files.createTempDirectory("hz-states-web");
		Path stackFolder = dir.resolve("States.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stackFolder);
		PlayerSim sim = PlayerSim.open(stackFolder.toString());
		TTalk.lockErrorDialogs = true;
		OStack stack = HZ.stack();
		stack.setScript("");
		CorePlayerTest.msg(sim, "doMenu \"New Background\"");
		CorePlayerTest.msg(sim, "set the editBkgnd to false");
		CorePlayerTest.msg(sim, "set the name of this card to \"Game\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OCard game = stack.curCard;
		game.setScript("on enterState s, p\n  global gLog\n  put \"+\" & s & \"<\" & p & \"@\" & the short name of the target & \";\" after gLog\n"
			+ "  if s is \"wind\" then set the state of the target to \"slash\"\n"
			+ "  if s is \"blink\" then set the stateTimeout of the target to \"0.3,dark\"\nend enterState\n\n"
			+ "on exitState a, b\n  global gLog\n  put \"-\" & a & \">\" & b & \";\" after gLog\nend exitState\n\n"
			+ "on spawned\n  global gLog\n  put \"spawned;\" after gLog\nend spawned\n\n"
			+ "on stepFrame dt\n  global gSum, gWorst, gTicks\n  add 1 to gTicks\n  if gSum is empty then exit stepFrame\n"
			+ "  if gSum is \"start\" then\n    -- (in a step: the state's time and the sum of the dt from the same step on)\n"
			+ "    set the state of card button \"W\" to \"run\"\n    put 0 into gSum\n    put 0 into gWorst\n    exit stepFrame\n  end if\n"
			+ "  add dt to gSum\n  put max(gWorst, abs(gSum - the stateTime of card button \"W\")) into gWorst\nend stepFrame\n\n"
			+ "on swing\n  set the state of card button \"W\" to \"wind\"\nend swing\n\n"
			+ "on runFrom\n  global gSum\n  put \"start\" into gSum\nend runFrom");
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		game.btnList.get(game.btnList.size() - 1).setName("W");
		msg(sim, "set the rect of card button \"W\" to 20,30,100,54");
		msg(sim, "create sprite \"Bat\"");
		msg(sim, "set the states of sprite \"Bat\" to \"home\" & return & \"chase\"");
		msg(sim, "set the state of sprite \"Bat\" to \"home\"");
		msg(sim, "create template2D \"Bat\" from sprite \"Bat\"");
		msg(sim, "delete sprite \"Bat\"");
		msg(sim, "create sprite \"Guard\"");
		msg(sim, "set the states of sprite \"Guard\" to \"rest\" & return & \"watch\"");
		msg(sim, "set the state of sprite \"Guard\" to \"rest\"");
		msg(sim, "set the stateTimeout of sprite \"Guard\" to \"600,watch\"");
		msg(sim, "set the stepRate of this card to 60");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		check(stack.saveXML.saveStackNow(), "save the Web fixture");
		Files.createDirectories(Path.of(folder));
		java.io.File player = new java.io.File("build/wasm-core/web-player");
		WebExport.export(stack, player, new java.io.File(folder, "plain"));
		WebExport.Options options = new WebExport.Options();
		options.compileScripts = true;
		WebExport.export(stack, player, new java.io.File(folder, "compiled"), options);
		check(options.compiled != null && options.compiled.failure == null, "compiled ahead of time: " + (options.compiled == null ? "no compiler" : options.compiled.failure));
		System.out.println("StatesTest: exported to " + folder + " (" + options.compiled.summary + ")");
	}

	/** exitState, enterState, the same again, the waiting change, empty, 100 in a row, lock messages, the errors */
	private static void order(PlayerSim sim, OButton b) {
		check(fn(sim, "the state of " + W).isEmpty() && fn(sim, "the stateTime of " + W).equals("0") && fn(sim, "the previousState of " + W).isEmpty(),
			"no state at first");
		msg(sim, "set the state of " + W + " to \"walk\"");
		check(global("gLog").equals("+walk<@walk;"), "entered from none: " + global("gLog"));
		msg(sim, "put empty into gLog");
		msg(sim, "set the state of " + W + " to \"walk\"");
		check(global("gLog").equals("-walk>walk@walk;+walk<walk@walk;"), "the same state entered again: " + global("gLog"));
		msg(sim, "put empty into gLog");
		msg(sim, "set the state of " + W + " to \"wind\"");
		check(global("gLog").equals("-walk>wind@walk;+wind<walk@wind;(wind)-wind>slash@wind;+slash<wind@slash;"),
			"a state set in enterState waits for the change under way: " + global("gLog"));
		check(fn(sim, "the state of " + W).equals("slash") && fn(sim, "the previousState of " + W).equals("wind"), "then it is the state");
		check(b.userProp("state") == null && b.userProps == null, "not a custom property");
		msg(sim, "put empty into gLog");
		msg(sim, "set the state of " + W + " to empty");
		check(global("gLog").equals("-slash>@slash;"), "to none: exitState only: " + global("gLog"));
		check(fn(sim, "the state of " + W).isEmpty() && fn(sim, "the previousState of " + W).equals("slash"), "none, after slash");
		// states that keep setting each other: an error at 100, then all is well again
		msg(sim, "put empty into gLog");
		String e = error(sim, "set the state of " + W + " to \"ping\"");
		check(e.contains("100"), "100 in a row: " + e);
		int changes = global("gLog").split("\\+").length - 1;
		check(changes >= 99 && changes <= 101, "about 100 changes: " + changes);
		msg(sim, "put empty into gLog");
		msg(sim, "set the state of " + W + " to \"walk\"");
		check(global("gLog").startsWith("-p") && global("gLog").endsWith("+walk<" + fn(sim, "the previousState of " + W) + "@walk;"), "after it, as before: " + global("gLog"));
		// lock messages: changed, nothing sent
		msg(sim, "put empty into gLog");
		msg(sim, "lockedSet");
		check(global("gLog").isEmpty() && fn(sim, "the state of " + W).equals("quiet"), "lock messages: " + global("gLog"));
		// the errors
		check(error(sim, "set the previousState of " + W + " to \"x\"").contains("previousState"), "previousState can't be set");
		check(error(sim, "set the stateTime of " + W + " to \"soon\"").contains("stateTime"), "a stateTime is a number");
		check(error(sim, "set the state of " + W + " to \"a\" & return & \"b\"").toLowerCase().contains("one line"), "a state is one line");
		msg(sim, "put empty into gLog");
	}

	/** the states: the names a line each, trimmed, once; a name not among them is an error; empty clears them */
	private static void names(PlayerSim sim) {
		msg(sim, "set the states of " + W + " to \"walk\" & return & \"rest\" & return & \"walk\" & return & return & \" Rest \"");
		check(fn(sim, "the states of " + W).equals("walk\nrest"), "the names: " + fn(sim, "the states of " + W));
		String e = error(sim, "set the state of " + W + " to \"fly\"");
		check(e.contains("fly") && fn(sim, "the state of " + W).equals("quiet"), "not among them: " + e);
		msg(sim, "set the state of " + W + " to \"REST\"");
		check(fn(sim, "the state of " + W).equals("REST"), "case is not told apart, the name kept as set");
		msg(sim, "set the state of " + W + " to empty");
		msg(sim, "set the states of " + W + " to empty");
		msg(sim, "set the state of " + W + " to \"fly\"");
		check(fn(sim, "the state of " + W).equals("fly"), "any name without them");
		// in one line: items (§13)
		msg(sim, "set the states of " + W + " to \"fly, rest,fly,,walk\"");
		check(fn(sim, "the states of " + W).equals("fly\nrest\nwalk"), "items: " + fn(sim, "the states of " + W));
		msg(sim, "set the states of " + W + " to \"a,b\" & return & \"c\"");
		check(fn(sim, "the states of " + W).equals("a,b\nc"), "lines: a comma is part of a name then");
		msg(sim, "set the states of " + W + " to empty");
		msg(sim, "put empty into gLog");
	}

	/** the stateSpeed: 1 unless set, 0 holds, 0.5 half; kept when the state changes; a paused game's step at its speed */
	private static void speed(PlayerSim sim, OButton b) {
		msg(sim, "set the state of " + W + " to \"wait\"");
		check(fn(sim, "the stateSpeed of " + W).equals("1"), "1 unless set");
		msg(sim, "set the stateSpeed of " + W + " to 0");
		grows(sim, b, 500, 0, 0.001, "held at 0");
		msg(sim, "set the stateSpeed of " + W + " to 0.5");
		grows(sim, b, 400, 0.2, 0.012, "half as fast");
		long before = sim.nanoTime();
		msg(sim, "set the state of " + W + " to \"again\"");
		double fresh = st(b), most = 0.5 * (sim.nanoTime() - before) / 1e9 + 0.001;
		check(fn(sim, "the stateSpeed of " + W).equals("0.5") && fresh <= most, "a new state keeps its speed, its time from 0: " + fresh + ", at most " + most);
		grows(sim, b, 200, 0.1, 0.012, "and half as fast in it");
		msg(sim, "set the stepRate of this card to 60");
		msg(sim, "pause game");
		double held = st(b);
		GameLoop.stepOnce();
		sim.turns(3);
		near(st(b) - held, 0.5 / 60.0, 0.001, "a step of the paused game at its speed");
		msg(sim, "resume game");
		msg(sim, "set the stepRate of this card to 0");
		msg(sim, "set the stateSpeed of " + W + " to 2");
		grows(sim, b, 300, 0.6, 0.03, "twice as fast");
		check(error(sim, "set the stateSpeed of " + W + " to -1").contains("stateSpeed"), "not below 0");
		check(error(sim, "set the stateSpeed of " + W + " to \"fast\"").contains("stateSpeed"), "a number");
		msg(sim, "set the stateSpeed of " + W + " to 1");
		msg(sim, "put empty into gLog");
	}

	private static double st(OObject o) { return Double.parseDouble(States.get(o, "statetime")); }
	/** how much the object's stateTime grows in a run of so many milliseconds */
	private static void grows(PlayerSim sim, OObject o, long millis, double want, double by, String what) {
		double a = st(o);
		run(sim, millis);
		near(st(o) - a, want, by, what);
	}

	/** seconds on the game clock: a plain card, a stepping one, pause game, editing, away, a background's, a stack's, set */
	private static void time(PlayerSim sim, OCard cd, OButton b) {
		msg(sim, "set the state of " + W + " to \"wait\"");
		grows(sim, b, 500, 0.5, 0.02, "half a second on a plain card");
		msg(sim, "set the stepRate of this card to 60");
		msg(sim, "set the state of " + W + " to \"wait\"");
		grows(sim, b, 400, 0.4, 0.02, "on a card that steps");
		msg(sim, "pause game");
		grows(sim, b, 1000, 0, 0.001, "still under pause game");
		double held = st(b);
		GameLoop.stepOnce();
		sim.turns(3);
		near(st(b) - held, 1 / 60.0, 0.001, "a step of the paused game counts its dt");
		msg(sim, "resume game");
		grows(sim, b, 200, 0.2, 0.02, "on again");
		// a card being edited: the clock stands
		msg(sim, "choose button tool");
		run(sim, 100);
		grows(sim, b, 800, 0, 0.001, "still while the card is edited");
		msg(sim, "choose browse tool");
		// another card: the button's time stands, the background's (on a card of it) and the stack's go on
		msg(sim, "set the state of this background to \"bg\"");
		msg(sim, "set the state of this stack to \"play\"");
		OStack stack = HZ.stack();
		OBackground bg = cd.bg;
		msg(sim, "go card 1");
		check(stack.curCard != cd, "on another card");
		boolean sameBg = stack.curCard.bg == bg;
		double bgWas = st(bg), stackWas = st(stack);
		grows(sim, b, 1000, 0, 0.001, "not counted while its card is not shown");
		near(st(bg) - bgWas, sameBg ? 1 : 0, 0.02, "a background's counts on its cards (same: " + sameBg + ")");
		near(st(stack) - stackWas, 1, 0.02, "a stack's all the time");
		msg(sim, "go card \"Game\"");
		check(stack.curCard == cd, "on the card again");
		grows(sim, b, 300, 0.3, 0.02, "and on from there");
		msg(sim, "set the stateTime of " + W + " to 2");
		check(st(b) >= 2 && st(b) < 2.6, "set: " + st(b));
		grows(sim, b, 100, 0.1, 0.02, "and on from it");
		msg(sim, "set the state of this stack to empty");
		msg(sim, "set the state of this background to empty");
		msg(sim, "set the stepRate of this card to 0");
		msg(sim, "put empty into gLog");
	}

	/** in the steps: the stateTime is the sum of the steps' dt since the state was set, whatever their rate */
	private static void rates(PlayerSim sim) {
		for (int rate : new int[] {20, 60, 144}) {
			msg(sim, "set the stepRate of this card to " + rate);
			msg(sim, "put empty into gSteps");
			msg(sim, "put true into gRun");
			run(sim, 1500);
			msg(sim, "put false into gRun");
			double worst = Double.parseDouble(global("gWorst"));
			int steps = Integer.parseInt(global("gSteps"));
			check(steps > rate, rate + " a second: " + steps + " steps");
			check(worst < 3e-4, rate + " a second: the stateTime is the sum of dt (" + worst + " apart)");
		}
		msg(sim, "set the stepRate of this card to 0");
		msg(sim, "put empty into gLog");
	}

	/** the stateTimeout: on a card the loop does not step (by the game clock), then in the steps of a stepping card (a line
	 *  of the message box moves the sim's clock on about a second: the plain card's times are long, read without one) */
	private static void timeouts(PlayerSim sim, OCard cd, OButton b) {
		msg(sim, "set the stepRate of this card to 0");
		msg(sim, "set the states of " + W + " to empty");
		msg(sim, "set the state of " + W + " to \"go\"");
		msg(sim, "put empty into gLog");
		msg(sim, "set the stateTimeout of " + W + " to \" 10.0 , rest \"");
		check(States.get(b, "statetimeout").equals("10,rest"), "read as set: " + States.get(b, "statetimeout"));
		run(sim, 5000);
		check(States.get(b, "state").equals("go") && global("gLog").isEmpty(), "not yet: " + global("gLog") + " " + States.get(b, "statetime"));
		run(sim, 6000);
		check(States.get(b, "state").equals("rest") && global("gLog").equals("-go>rest@go;+rest<go@rest;") && States.get(b, "statetimeout").isEmpty(),
			"it went, with exitState and enterState, and is gone: " + global("gLog") + " " + States.get(b, "statetimeout"));
		check(States.recent().get(States.recent().size() - 1).timed(), "the Game Monitor's change: by the time");
		// a change takes it away, the same state again too
		msg(sim, "set the stateTimeout of " + W + " to \"10,go\"");
		msg(sim, "set the state of " + W + " to \"rest\"");
		check(States.get(b, "statetimeout").isEmpty(), "taken away by a change");
		run(sim, 12000);
		check(States.get(b, "state").equals("rest"), "and does not go");
		// the stateSpeed holds it
		msg(sim, "set the state of " + W + " to \"rest\"");
		msg(sim, "set the stateTimeout of " + W + " to \"10,go\"");
		msg(sim, "set the stateSpeed of " + W + " to 0");
		run(sim, 15000);
		check(States.get(b, "state").equals("rest"), "held by stateSpeed 0: " + States.get(b, "statetime"));
		msg(sim, "set the stateSpeed of " + W + " to 1");
		run(sim, 10000);
		check(States.get(b, "state").equals("go"), "then goes");
		// set later than its time: it counts from the state's start, so it goes at once
		msg(sim, "set the stateTime of " + W + " to 50");
		msg(sim, "set the stateTimeout of " + W + " to \"1,rest\"");
		run(sim, 50);
		check(States.get(b, "state").equals("rest"), "its time already past: it goes at once");
		// enterState sets the next one's: tick, tock, end
		msg(sim, "put empty into gLog");
		msg(sim, "set the state of " + W + " to \"tick\"");
		run(sim, 400);
		check(global("gLog").equals("-rest>tick@rest;+tick<rest@tick;-tick>tock@tick;+tock<tick@tock;-tock>end@tock;+end<tock@end;"), "one after another: " + global("gLog"));
		// an empty name: no state
		msg(sim, "set the stateTimeout of " + W + " to \"0,\"");
		run(sim, 50);
		check(fn(sim, "the state of " + W).isEmpty() && fn(sim, "the previousState of " + W).equals("end"), "to no state");
		// the errors when set
		check(error(sim, "set the stateTimeout of " + W + " to 0.5").contains("seconds and a state"), "no state in it");
		check(error(sim, "set the stateTimeout of " + W + " to \"-1,go\"").contains("0 or more"), "below 0");
		check(error(sim, "set the stateTimeout of " + W + " to \"soon,go\"").contains("must be a number"), "not a number");
		msg(sim, "set the states of " + W + " to \"a,b\"");
		check(error(sim, "set the stateTimeout of " + W + " to \"1,c\"").contains("has no state"), "not among the states");
		// ... and when it comes: a name no longer among them (shown as a script's error)
		msg(sim, "set the state of " + W + " to \"a\"");
		msg(sim, "set the stateTimeout of " + W + " to \"10,b\"");
		msg(sim, "set the states of " + W + " to \"a,c\"");
		int before = sim.posts.size();
		run(sim, 12000);
		String shown = String.join(" | ", sim.posts.subList(before, sim.posts.size()));
		check(shown.contains("has no state \"b\"") && States.get(b, "state").equals("a") && States.get(b, "statetimeout").isEmpty(), "the error when it came: " + shown);
		msg(sim, "set the states of " + W + " to empty");
		// in the steps: after the stepFrames of the step its time comes in
		msg(sim, "put true into gTimed");
		for (int rate : new int[] {20, 60, 144}) {
			msg(sim, "set the stepRate of this card to " + rate);
			msg(sim, "put empty into gSteps");
			msg(sim, "put empty into gDoneAt");
			msg(sim, "put true into gRun");
			run(sim, 900);
			msg(sim, "put false into gRun");
			check(global("gDoneAt").equals(Integer.toString(rate / 2)), rate + " a second: done after the stepFrame of step " + rate / 2 + ", not " + global("gDoneAt"));
		}
		msg(sim, "put false into gTimed");
		msg(sim, "set the stepRate of this card to 0");
		msg(sim, "put empty into gLog");
	}

	/** a sprite spawned from a template2D: its state and states; spawned, then enterState with it */
	private static void spawn(PlayerSim sim, OCard cd) {
		msg(sim, "create sprite \"Bat\"");
		msg(sim, "set the states of sprite \"Bat\" to \"home\" & return & \"chase\"");
		msg(sim, "set the state of sprite \"Bat\" to \"home\"");
		msg(sim, "set the stateSpeed of sprite \"Bat\" to 0.5");
		msg(sim, "set the stateTimeout of sprite \"Bat\" to \"30,chase\"");
		msg(sim, "create template2D \"Bat\" from sprite \"Bat\"");
		msg(sim, "delete sprite \"Bat\"");
		msg(sim, "put empty into gLog");
		long before = sim.nanoTime();
		msg(sim, "spawn sprite from template2D \"Bat\" at 100,100");
		check(global("gLog").equals("spawned;+home<@home;"), "spawned, then enterState: " + global("gLog"));
		msg(sim, "put it into gSum");
		String bat = global("gSum");
		check(fn(sim, "the states of " + bat).equals("home\nchase") && fn(sim, "the previousState of " + bat).isEmpty(), "its states");
		OSprite one = cd.sprites.get(cd.sprites.size() - 1);
		check(st(one) <= (sim.nanoTime() - before) / 1e9 + 0.001, "its time from its spawn: " + st(one));
		check(fn(sim, "the stateSpeed of " + bat).equals("1"), "its speed from 1, as its time from 0 (not kept in the template): " + fn(sim, "the stateSpeed of " + bat));
		check(fn(sim, "the stateTimeout of " + bat).equals("30,chase"), "its stateTimeout: " + fn(sim, "the stateTimeout of " + bat));
		grows(sim, one, 300, 0.3, 0.02, "and on");
		msg(sim, "spawn sprite from template2D \"Bat\" at 140,100");
		msg(sim, "put it into gSteps");
		msg(sim, "set the state of " + bat + " to \"chase\"");
		check(fn(sim, "the state of " + global("gSteps")).equals("home"), "each its own state");
		check(error(sim, "set the state of " + bat + " to \"sleep\"").contains("sleep"), "its states hold");
		msg(sim, "delete " + bat);
		msg(sim, "delete " + global("gSteps"));
		msg(sim, "put empty into gLog");
	}

	/** a custom property of the name is kept as one; a HyperCard stack has no states */
	private static void compatibility(PlayerSim sim, OButton b) {
		msg(sim, "doMenu \"New Button\"");
		msg(sim, "choose browse tool");
		OButton c = HZ.stack().curCard.btnList.get(HZ.stack().curCard.btnList.size() - 1);
		c.setName("Old");
		c.setUserProp("state", "mine");
		check(fn(sim, "the state of card button \"Old\"").equals("mine"), "a custom property state read as one");
		msg(sim, "set the state of card button \"Old\" to \"theirs\"");
		check(global("gLog").isEmpty() && c.userProp("state").equals("theirs") && c.stateRec == null, "and set as one: " + global("gLog"));
		OStack st = HZ.stack();
		String was = st.compatText;
		st.compatText = StackCompat.HC2.id;
		try {
			CorePlayerTest.msg(sim, "set the state of " + W + " to \"hc\"");
			check(global("gLog").isEmpty() && !"hc".equals(b.stateRec.state), "a HyperCard stack: no states: " + global("gLog"));
		} finally { st.compatText = was; }
		b.userProps = null; // (what the HyperCard stack made a custom property)
	}

	/** saved with the object and read again (the text form too); the time and the previous state not */
	private static void saved(PlayerSim sim, Path folder, OStack stack) throws Exception {
		msg(sim, "set the states of " + W + " to \"guard\" & return & \"rest\"");
		msg(sim, "set the state of " + W + " to \"guard\"");
		msg(sim, "set the stateTime of " + W + " to 50");
		msg(sim, "set the stateSpeed of " + W + " to 0.25");
		msg(sim, "set the stateTimeout of " + W + " to \"600,rest\"");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		check(stack.saveXML.saveStackNow(), "saved");
		byte[] xml = Files.readAllBytes(folder.resolve("_stack.xml"));
		String text = new String(xml, StandardCharsets.UTF_8);
		check(text.contains("<state>guard</state>") && text.contains("<states>guard\nrest</states>") && text.contains("<stateTimeout>600,rest</stateTimeout>"), "in the file");
		check(StackText.canonical(StackText.assemble(StackText.split(xml)::get)).equals(StackText.canonical(xml)), "the text form round trip");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go card \"Game\"");
		check(fn(again, "the state of " + W).equals("guard") && fn(again, "the states of " + W).equals("guard\nrest") && fn(again, "the stateTimeout of " + W).equals("600,rest"), "read again");
		double t = Double.parseDouble(fn(again, "the stateTime of " + W));
		check(fn(again, "the previousState of " + W).isEmpty() && t < 50 && t <= again.nanoTime() / 1e9 + 0.001, "its time from 0: " + t);
		check(fn(again, "the stateSpeed of " + W).equals("1") && !text.toLowerCase().contains("speed>0.25"), "its speed is not kept: " + fn(again, "the stateSpeed of " + W));
	}
}
