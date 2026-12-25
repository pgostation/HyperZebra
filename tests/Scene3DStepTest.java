import java.nio.file.Files;
import java.nio.file.Path;

/**
 * stepFrame (3D-BASIC-SPEC-ja.md §7, 0.3) on the player's clock: 60 a second to a scene whose path handles it, dt in seconds;
 * to a node whose own script handles it (it moves itself) and to models of a template3D whose script does; stepRate (30, 0:
 * none); at most four steps at once when the loop was late; none while no scene is shown; saved.
 */
public class Scene3DStepTest {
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
	/** The player's loop for a while of its clock */
	private static void run(PlayerSim sim, long nanos) {
		long end = sim.nanoTime() + nanos;
		while (sim.nanoTime() < end) sim.turns(1);
	}
	/** Steps counted over about a second of the clock, and how many the clock says there should be */
	private static double[] rate(PlayerSim sim, double perSecond) {
		int a = steps(sim);
		long t0 = sim.nanoTime();
		run(sim, 1_000_000_000L);
		int b = steps(sim);
		long t1 = sim.nanoTime(); // (after the reading: its own turns stepped too)
		return new double[]{b - a, (t1 - t0) / 1e9 * perSecond};
	}
	private static int steps(PlayerSim sim) { String s = fn(sim, "gSteps"); return s.isEmpty() ? 0 : Integer.parseInt(s); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-step3d");
		Path folder = dir.resolve("Steps.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		msg(sim, "set the script of this card to \"on stepFrame dt\" & return & \"global gSteps, gDt\" & return & \"add 1 to gSteps\" & return & \"put dt into gDt\" & return & \"end stepFrame\"");
		msg(sim, "put 0 into gSteps");
		run(sim, 300_000_000L);
		check(steps(sim) == 0, "no scene: no steps");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "set the rect of scene3D \"Stage\" to 0,0,320,240");
		double[] r = rate(sim, 60);
		check(Math.abs(r[0] - r[1]) <= 3, "60 a second: " + r[0] + " for " + r[1]);
		check(fn(sim, "gDt").equals("0.016667"), "dt in seconds: " + fn(sim, "gDt"));

		// a node moves itself; models of a template too
		msg(sim, "create model3D \"Runner\"");
		msg(sim, "set the script of model3D \"Runner\" to \"on stepFrame dt\" & return & \"set the position of me to (item 1 of the position of me + dt),0,0\" & return & \"end stepFrame\"");
		msg(sim, "create model3D \"Enemy\"");
		msg(sim, "set the position of model3D \"Enemy\" to 0,0,-2");
		msg(sim, "set the script of model3D \"Enemy\" to \"on stepFrame dt\" & return & \"set the position of me to item 1 of the position of me,(item 2 of the position of me + dt),item 3 of the position of me\" & return & \"end stepFrame\"");
		msg(sim, "create template3D \"Enemy\" from model3D \"Enemy\"");
		msg(sim, "create model3D \"Enemy 2\" from template3D \"Enemy\"");
		float x0 = Float.parseFloat(fn(sim, "item 1 of the position of model3D \"Runner\""));
		float a0 = Float.parseFloat(fn(sim, "item 2 of the position of model3D \"Enemy\""));
		float b0 = Float.parseFloat(fn(sim, "item 2 of the position of model3D \"Enemy 2\""));
		long t0 = sim.nanoTime();
		run(sim, 1_000_000_000L);
		float x = Float.parseFloat(fn(sim, "item 1 of the position of model3D \"Runner\""));
		float a1 = Float.parseFloat(fn(sim, "item 2 of the position of model3D \"Enemy\""));
		float b1 = Float.parseFloat(fn(sim, "item 2 of the position of model3D \"Enemy 2\""));
		double secs = (sim.nanoTime() - t0) / 1e9;
		check(Math.abs((x - x0) - secs) < 0.08, "a node's own stepFrame moved it a metre a second: " + (x - x0) + " in " + secs);
		check(Math.abs((a1 - a0) - secs) < 0.1 && Math.abs((b1 - b0) - secs) < 0.1, "the template's handler moved both of its models: " + (a1 - a0) + " " + (b1 - b0) + " in " + secs);
		r = rate(sim, 60);
		check(Math.abs(r[0] - r[1]) <= 3, "the card still steps once a frame (the nodes handle theirs): " + r[0] + " for " + r[1]);

		// late: at most four at once
		msg(sim, "put 0 into gSteps");
		sim.turns(3);
		int before = steps(sim);
		long late0 = sim.nanoTime();
		sim.sleep(500_000_000L);
		sim.turns(2);
		int burst = steps(sim) - before;
		double rest = ((sim.nanoTime() - late0) / 1e9 - 0.5) * 60; // the steps the turns and the reading took on their own
		check(burst >= 4 && burst <= 4 + rest + 2, "half a second late: four steps at once, not thirty: " + burst + " (" + rest + " more for the time after)");

		// stepRate
		msg(sim, "set the stepRate of scene3D \"Stage\" to 30");
		r = rate(sim, 30);
		check(Math.abs(r[0] - r[1]) <= 2, "stepRate 30: " + r[0] + " for " + r[1]);
		check(fn(sim, "the stepRate of scene3D \"Stage\"").equals("30"), "the stepRate");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		check(new String(Files.readAllBytes(folder.resolve("_stack.xml")), java.nio.charset.StandardCharsets.UTF_8).contains("stepRate=\"30\""), "the stepRate is saved");
		msg(sim, "set the stepRate of scene3D \"Stage\" to 0");
		msg(sim, "put 0 into gSteps");
		run(sim, 500_000_000L);
		check(steps(sim) == 0, "stepRate 0: none");

		// another card: none
		msg(sim, "set the stepRate of scene3D \"Stage\" to 60");
		CorePlayerTest.msg(sim, "go first card");
		msg(sim, "put 0 into gSteps");
		run(sim, 500_000_000L);
		check(steps(sim) == 0, "the scene is not shown: no steps");
		CorePlayerTest.msg(sim, "go " + card);
		run(sim, 500_000_000L);
		check(steps(sim) > 20, "back on its card: steps again");
		// a send … in loop runs on a headless clock: the loop waits until it is due
		CorePlayerTest.msg(sim, "go " + card);
		HZ.stack().curCard.setScript("on tick\n  global gTicks\n  add 1 to gTicks\n  send \"tick\" to me in 16 milliseconds\nend tick");
		msg(sim, "put 0 into gTicks");
		msg(sim, "send \"tick\" to this card");
		long tickFrom = sim.nanoTime();
		run(sim, 1_000_000_000L);
		double tickSecs = (sim.nanoTime() - tickFrom) / 1e9;
		int ticks = Integer.parseInt(fn(sim, "gTicks"));
		check(ticks > tickSecs * 40 && ticks < tickSecs * 70, "send … in 16 milliseconds, again and again: " + ticks + " in " + tickSecs + " s");
		// its parameters are evaluated when the send runs, as without "in": a quoted name arrives without its quotes, an
		// expression as its value, a comma inside parentheses stays in its parameter (Hozuki Night's normal strike sent
		// "Wisp 1" with the quotes, and no wisp was ever hit, 2026-12-06)
		HZ.stack().curCard.setScript("on hit who, n, p\n  global gHit\n  put who & \"|\" & n & \"|\" & p into gHit\nend hit\n"
			+ "on later\n  put \"Wisp\" into w\n  send \"hit\" && quote & w && 1 & quote & \", 2 + 3, max(4, 6)\" to me in 10 milliseconds\nend later");
		msg(sim, "put empty into gHit");
		msg(sim, "send \"later\" to this card");
		run(sim, 200_000_000L);
		check(fn(sim, "gHit").equals("Wisp 1|5|6"), "send … in: the parameters evaluated: " + fn(sim, "gHit"));
		// OpenXTalk's mouseMove (a stack converted from OpenXTalk): to the card under the pointer, its x and y
		HZ.stack().oxtOrigin = true;
		HZ.stack().curCard.setScript("on mouseMove pX, pY\n  global gMove\n  put pX & \",\" & pY into gMove\nend mouseMove");
		msg(sim, "put empty into gMove");
		sim.events.add(new int[]{PlayerHost.MOVE, 300, 280, 0, 0, 0, 0});
		sim.turns(5);
		check(fn(sim, "gMove").equals("300,280"), "mouseMove x, y: " + fn(sim, "gMove"));
		// passed on, it ends at the end of the path as OpenXTalk's system message does (no "mouseMove" error)
		HZ.stack().curCard.setScript("on mouseMove pX, pY\n  global gMove\n  put pX into gMove\n  pass mouseMove\nend mouseMove");
		int postsBefore = sim.posts.size();
		sim.events.add(new int[]{PlayerHost.MOVE, 305, 280, 0, 0, 0, 0});
		sim.turns(5);
		check(fn(sim, "gMove").equals("305"), "passed mouseMove ran: " + fn(sim, "gMove"));
		for (int i = postsBefore; i < sim.posts.size(); i++) check(!sim.posts.get(i).toLowerCase().contains("error"), "passed mouseMove: " + sim.posts.get(i));
		// add to a global the handler declared keeps adding (it was set empty first, as an unset local: always 1)
		HZ.stack().curCard.setScript("function hzCount\n  global gCount\n  add 1 to gCount\n  return gCount\nend hzCount");
		msg(sim, "put empty into gCount");
		check(fn(sim, "hzCount() & hzCount() & hzCount()").equals("123"), "add 1 to a global: " + fn(sim, "hzCount()"));
		// there is a field: the card's own field too (LiveCode), as reading it finds it
		msg(sim, "create field \"CardLog\"");
		check(fn(sim, "there is a field \"CardLog\"").equals("true"), "there is a field finds the card's field");
		// LiveCode's whole milliseconds; and formattedWidth: a field that does not wrap is as wide as its text, bold wider
		check(fn(sim, "the milliseconds").matches("[0-9]+"), "whole milliseconds: " + fn(sim, "the milliseconds"));
		msg(sim, "create field \"Badge\"");
		msg(sim, "set the width of field \"Badge\" to 20");
		msg(sim, "set the dontWrap of field \"Badge\" to true");
		msg(sim, "put \"63 fps   12.5 ms\" into field \"Badge\"");
		int plain = Integer.parseInt(fn(sim, "the formattedWidth of field \"Badge\""));
		msg(sim, "set the textStyle of field \"Badge\" to bold");
		int bold = Integer.parseInt(fn(sim, "the formattedWidth of field \"Badge\""));
		check(plain > 60 && bold > plain, "formattedWidth past the field's width, bold wider: " + plain + ", " + bold);
		HZ.stack().oxtOrigin = false;
		msg(sim, "put empty into gMove");
		sim.events.add(new int[]{PlayerHost.MOVE, 310, 280, 0, 0, 0, 0});
		sim.turns(5);
		check(fn(sim, "gMove").isEmpty(), "a HyperCard stack gets no mouseMove");
		check(fn(sim, "the milliseconds").contains("."), "a HyperCard stack keeps the finer milliseconds");
		check(fn(sim, "round(acos(0) * 1000)").equals("1571") && fn(sim, "round(asin(1) * 1000)").equals("1571"), "acos and asin (OpenXTalk)");
		System.out.println("Scene3DStepTest ok");
	}
}
