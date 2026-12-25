import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The engine's game loop on a 2D card (SPRITE-GAMELOOP-SPEC-ja.md §5, stage 1), in the player's loop (PlayerSim): a card with no
 * 3D and no stepRate of its own gets no stepFrame (an older stack's card); one with a stepRate gets it at that rate with dt in
 * seconds, the screen locked during the step; the stepRate is saved as the card's own; the frameCount and the gameTime count
 * its ticks; the keys and the mouse are taken once a tick (keyPressed / keyReleased true in one tick only, keyHeld while held,
 * named keys and LiveCode codes, an unknown key an error); pause game / resume game stop and restart it with gamePaused and
 * gameResumed to the card; a tool other than Browse stops it; another card stops it and the counts start again; the
 * background's stepRate runs its cards.
 */
public class GameLoopTest {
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
	private static void run(PlayerSim sim, long nanos) {
		long end = sim.nanoTime() + nanos;
		while (sim.nanoTime() < end) sim.turns(1);
	}
	private static int num(PlayerSim sim, String global) { String s = fn(sim, global); return s.isEmpty() ? 0 : Integer.parseInt(s); }
	private static double[] rate(PlayerSim sim, double perSecond) {
		int a = num(sim, "gSteps");
		long t0 = sim.nanoTime();
		run(sim, 1_000_000_000L);
		int b = num(sim, "gSteps");
		return new double[]{b - a, (sim.nanoTime() - t0) / 1e9 * perSecond};
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-gameloop");
		Path folder = dir.resolve("Loop.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		HZ.stack().curCard.setScript(String.join("\n",
			"on stepFrame dt",
			"  global gSteps, gDt, gLock, gHeld, gPressed, gReleased, gMouse",
			"  add 1 to gSteps",
			"  put dt into gDt",
			"  put the lockScreen into gLock",
			"  if keyHeld(\"z\") then add 1 to gHeld",
			"  if keyPressed(\"z\") then add 1 to gPressed",
			"  if keyReleased(90+32) then add 1 to gReleased",
			"  if mousePressed() then add 1 to gMouse",
			"  global gMH",
			"  if mouseHeld() then add 1 to gMH",
			"end stepFrame",
			"on gamePaused",
			"  global gPause",
			"  put \"paused\" into gPause",
			"end gamePaused",
			"on gameResumed",
			"  global gPause",
			"  put \"resumed\" into gPause",
			"end gameResumed"));
		msg(sim, "put 0 into gSteps");
		run(sim, 300_000_000L);
		check(num(sim, "gSteps") == 0, "no 3D, no stepRate: no steps");
		check(fn(sim, "the frameCount").equals("0"), "the frameCount 0: " + fn(sim, "the frameCount"));

		msg(sim, "set the stepRate of this card to 60");
		double[] r = rate(sim, 60);
		check(Math.abs(r[0] - r[1]) <= 3, "stepRate 60: " + r[0] + " for " + r[1]);
		check(fn(sim, "gDt").equals("0.016667"), "dt in seconds: " + fn(sim, "gDt"));
		check(fn(sim, "gLock").equals("true"), "the screen is locked during a step: " + fn(sim, "gLock"));
		check(fn(sim, "the lockScreen").equals("false"), "and unlocked after it");
		int stepped = num(sim, "gSteps");
		long frames = Long.parseLong(fn(sim, "the frameCount"));
		check(frames >= stepped, "the frameCount counts the ticks: " + frames + " ≥ " + stepped);
		String[] both = fn(sim, "the gameTime & \",\" & the frameCount").split(","); // (read together: the loop goes on between two reads)
		double time = Double.parseDouble(both[0]);
		check(Math.abs(time - Long.parseLong(both[1]) / 60.0) < 0.001, "the gameTime = ticks / 60: " + time + " for " + both[1]);

		msg(sim, "set the stepRate of this card to 30");
		r = rate(sim, 30);
		check(Math.abs(r[0] - r[1]) <= 2, "stepRate 30: " + r[0] + " for " + r[1]);
		check(fn(sim, "gDt").equals("0.033333"), "dt at 30: " + fn(sim, "gDt"));
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), java.nio.charset.StandardCharsets.UTF_8);
		check(xml.contains("stepRate=\"30\"") && xml.contains("own=\"steprate\""), "the card's own stepRate is saved");
		msg(sim, "set the stepRate of this card to 60");

		// the keys, once a tick: z (DOM code 90) held for a while, then let go
		msg(sim, "put 0 into gHeld");
		msg(sim, "put 0 into gPressed");
		msg(sim, "put 0 into gReleased");
		sim.events.add(new int[]{PlayerHost.KEY_DOWN, 0, 0, 0, 90, 'z', 0});
		run(sim, 300_000_000L);
		check(num(sim, "gPressed") == 1, "keyPressed in one tick: " + num(sim, "gPressed"));
		check(num(sim, "gHeld") > 10, "keyHeld while held: " + num(sim, "gHeld"));
		check(fn(sim, "keyHeld(\"z\")").equals("true"), "keyHeld outside a tick: now");
		check(fn(sim, "keyPressed(\"z\")").equals("false"), "keyPressed outside a tick: false");
		check(num(sim, "gReleased") == 0, "not released yet");
		sim.events.add(new int[]{PlayerHost.KEY_UP, 0, 0, 0, 90, 'z', 0});
		run(sim, 300_000_000L);
		check(num(sim, "gReleased") == 1, "keyReleased (by LiveCode code 122) in one tick: " + num(sim, "gReleased"));
		check(fn(sim, "keyHeld(\"z\")").equals("false"), "let go");
		// a tap shorter than a step: down and up before the next tick, still pressed once and released once
		msg(sim, "put 0 into gPressed");
		msg(sim, "put 0 into gReleased");
		sim.events.add(new int[]{PlayerHost.KEY_DOWN, 0, 0, 0, 90, 'z', 0});
		sim.events.add(new int[]{PlayerHost.KEY_UP, 0, 0, 0, 90, 'z', 0});
		run(sim, 200_000_000L);
		check(num(sim, "gPressed") == 1 && num(sim, "gReleased") == 1, "a short tap: pressed " + num(sim, "gPressed") + ", released " + num(sim, "gReleased"));
		check(fn(sim, "keyHeld(\"left\") & keyHeld(65361) & keyHeld(\"space\") & keyHeld(\"esc\")").equals("falsefalsefalsefalse"), "named keys and codes");
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put keyHeld(\"nokey\")");
		boolean erred = false;
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("nokey")) erred = true;
		check(erred, "an unknown key is an error: " + sim.posts.subList(before, sim.posts.size()));

		// the mouse: a press in one tick
		msg(sim, "put 0 into gMouse");
		msg(sim, "put 0 into gMH");
		sim.nanosPerLook = 1_000_000L; // (a held button sends mouseStillDown at every turn without a pause: let the clock move)
		sim.at(1, new int[]{PlayerHost.DOWN, 400, 300, 0, 0, 0, 0}); // (scheduled: the button is down from then)
		sim.at(200_000_000L, new int[]{PlayerHost.UP, 400, 300, 0, 0, 0, 0});
		run(sim, 400_000_000L);
		sim.nanosPerLook = 0;
		check(num(sim, "gMouse") == 1, "mousePressed in one tick: " + num(sim, "gMouse"));
		check(num(sim, "gMH") > 5, "mouseHeld while down: " + num(sim, "gMH"));

		// the game controllers: button 1 and the hat's up taken once a tick, an axis
		String keep = String.join("\n", HZ.stack().curCard.scriptList);
		HZ.stack().curCard.setScript(keep.replace("  if mousePressed() then add 1 to gMouse",
			"  if mousePressed() then add 1 to gMouse\n  global gPad, gPadHeld, gUp\n  if padPressed(1) then add 1 to gPad\n  if padHeld(\"button 1\") then add 1 to gPadHeld\n  if padPressed(\"up\") then add 1 to gUp\n  global gStick\n  if actionPressed(\"right\") then add 1 to gStick"));
		msg(sim, "put 0 into gPad");
		msg(sim, "put 0 into gPadHeld");
		msg(sim, "put 0 into gUp");
		sim.pad = 1L | (1L << 32);
		sim.padAxes[0] = -0.75f;
		run(sim, 300_000_000L);
		check(fn(sim, "gPad").equals("1") && Integer.parseInt(fn(sim, "gPadHeld")) > 10 && fn(sim, "gUp").equals("1"), "padPressed once, padHeld while held, the hat: " + fn(sim, "gPad") + " " + fn(sim, "gPadHeld") + " " + fn(sim, "gUp"));
		check(fn(sim, "padAxis(\"x\")").equals("-0.75") && fn(sim, "padAxis(2)").equals("0"), "padAxis: " + fn(sim, "padAxis(\"x\")"));
		sim.pad = 0; sim.padAxes[0] = 0;
		run(sim, 100_000_000L);

		// pause game, resume game
		msg(sim, "pause game");
		sim.turns(3);
		check(fn(sim, "gPause").equals("paused") && fn(sim, "the gamePaused").equals("true"), "gamePaused sent, the gamePaused true");
		msg(sim, "put 0 into gSteps");
		String pausedTime = fn(sim, "the gameTime");
		run(sim, 400_000_000L);
		check(num(sim, "gSteps") == 0, "paused: no steps");
		check(fn(sim, "the gameTime").equals(pausedTime), "the game time stood still while paused: " + pausedTime + " → " + fn(sim, "the gameTime"));
		msg(sim, "resume game");
		sim.turns(3);
		check(fn(sim, "gPause").equals("resumed") && fn(sim, "the gamePaused").equals("false"), "gameResumed sent");
		run(sim, 400_000_000L);
		check(num(sim, "gSteps") > 15, "resumed: steps again: " + num(sim, "gSteps"));

		// a tool other than Browse
		msg(sim, "choose button tool");
		msg(sim, "put 0 into gSteps");
		run(sim, 400_000_000L);
		check(num(sim, "gSteps") == 0, "the button tool: no steps");
		msg(sim, "choose browse tool");
		run(sim, 400_000_000L);
		check(num(sim, "gSteps") > 15, "browse: steps again");

		// another card: none; back: the counts start again
		CorePlayerTest.msg(sim, "go first card");
		msg(sim, "put 0 into gSteps");
		run(sim, 400_000_000L);
		check(num(sim, "gSteps") == 0, "another card: no steps");
		check(fn(sim, "the frameCount").equals("0"), "another card: the frameCount 0");
		// a controller's button and stick held while the card changes: held on the new card, not pressed there; pressed again, once
		msg(sim, "put 0 into gPad");
		msg(sim, "put 0 into gStick");
		sim.padAxes[0] = 1;
		msg(sim, "put 0 into gPadHeld");
		sim.pad = 1;
		CorePlayerTest.msg(sim, "go " + card);
		run(sim, 300_000_000L);
		check(fn(sim, "gPad").equals("0") && Integer.parseInt(fn(sim, "gPadHeld")) > 5, "a button held from the card before: held, not pressed: " + fn(sim, "gPad") + " " + fn(sim, "gPadHeld"));
		check(fn(sim, "gStick").equals("0"), "a stick held from the card before: not pressed: " + fn(sim, "gStick"));
		sim.pad = 0;
		sim.padAxes[0] = 0;
		run(sim, 100_000_000L);
		sim.pad = 1;
		sim.padAxes[0] = 1;
		run(sim, 100_000_000L);
		check(fn(sim, "gPad").equals("1"), "let go and pressed again: pressed once: " + fn(sim, "gPad"));
		check(fn(sim, "gStick").equals("1"), "the stick let go and held again: pressed once: " + fn(sim, "gStick"));
		sim.pad = 0;
		sim.padAxes[0] = 0;
		CorePlayerTest.msg(sim, "go first card");
		run(sim, 100_000_000L);
		CorePlayerTest.msg(sim, "go " + card);
		run(sim, 300_000_000L);
		long again = Long.parseLong(fn(sim, "the frameCount"));
		check(again > 5 && again < 30, "back: counted from 0: " + again);

		// a tick queued while a handler runs, thrown away with the pending messages when the handler ends in exit to HyperCard
		// (an error, an abort): the loop goes on. It waited for that tick for ever: no stepFrame again on any card (the music
		// video's lyrics stayed hidden in the browser for the rest of a run)
		sim.now += 100_000_000L;
		int queued = TTalk.messageList.size();
		GameLoop.poll(); // (as the player's loop or the script thread's idle loop does when a tick is due)
		check(TTalk.messageList.size() == queued + 1, "a tick queued: " + queued + " → " + TTalk.messageList.size());
		TTalk.cancelPendingMessages(); // (what a handler ending in exit to HyperCard does with the pending messages)
		msg(sim, "put 0 into gSteps");
		run(sim, 400_000_000L);
		check(num(sim, "gSteps") > 15, "steps go on after a handler ended in exit to HyperCard: " + num(sim, "gSteps"));

		// the background's stepRate runs its cards
		msg(sim, "set the stepRate of this card to empty");
		msg(sim, "set the stepRate of this background to 60");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		HZ.stack().curCard.setScript("on stepFrame\n  global gSteps\n  add 1 to gSteps\nend stepFrame");
		msg(sim, "put 0 into gSteps");
		run(sim, 400_000_000L);
		check(num(sim, "gSteps") > 15, "the background's stepRate: " + num(sim, "gSteps"));
		msg(sim, "set the stepRate of this background to 0");
		msg(sim, "put 0 into gSteps");
		run(sim, 300_000_000L);
		check(num(sim, "gSteps") == 0, "stepRate 0: none");
		System.out.println("GameLoopTest ok");
	}
}
