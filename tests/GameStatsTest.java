import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * What a game's frames cost (SAVE-INSPECT-SPEC-ja.md §4, GameStats) in the player's loop: nothing counted until the monitor
 * counts; then each step's phases, and the handlers - the card's stepFrame once a step, the handler it calls as often, its
 * time within stepFrame's, stepFrame's own time less than its whole; the counts; the line over the card; nothing counted
 * after the monitor closes. The stack's showStats: read and set, saved, and the page gets the line twice a second (and an
 * empty one when it goes). Step: one step of the paused game.
 */
public class GameStatsTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression);
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	private static String lastStats(PlayerSim sim) {
		for (int i = sim.posts.size() - 1; i >= 0; i--) if (sim.posts.get(i).startsWith("stats:")) return sim.posts.get(i).substring(6).trim();
		return null;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-stats");
		Path folder = dir.resolve("Stats.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "create sprite \"Mover\"");
		CorePlayerTest.msg(sim, "set the velocity of sprite \"Mover\" to 30,0");
		stack.curCard.setScript(String.join("\n",
			"on stepFrame dt", "  global gSteps", "  add 1 to gSteps", "  work 300", "end stepFrame",
			"on work n", "  put 0 into x", "  repeat n times", "    add 1 to x", "  end repeat", "end work"));

		// off: nothing counted
		check(!GameStats.on && !GameStats.handlers, "off at the start");
		run(sim, 200_000_000L);
		check(GameStats.frameCount() == 0 && GameStats.handlerRows().isEmpty(), "nothing counted while off");

		// the monitor counts
		GameStats.monitor(true);
		CorePlayerTest.msg(sim, "put 0 into gSteps"); // (a global of the message box: the same gSteps)
		CorePlayerTest.msg(sim, "global gSteps");
		run(sim, 1_000_000_000L);
		long frames = GameStats.frameCount();
		check(frames >= 50 && frames <= 70, "about 60 steps in a second: " + frames);
		float[][] steps = GameStats.steps();
		check(steps.length == frames, "each step kept: " + steps.length);
		for (float[] s : steps) for (float f : s) check(f >= 0, "no phase below 0");
		double step = 0; for (float[] s : steps) step += s[GameStats.STEP];
		check(step > 0, "stepFrame's phase took time");
		List<GameStats.Row> rows = GameStats.handlerRows();
		GameStats.Row sf = null, work = null;
		for (GameStats.Row r : rows) {
			if (r.object == stack.curCard && r.handler.equalsIgnoreCase("stepFrame")) sf = r;
			if (r.object == stack.curCard && r.handler.equalsIgnoreCase("work")) work = r;
		}
		check(sf != null && work != null, "stepFrame and work in the table: " + rows.size());
		check(Math.abs(sf.calls - frames) <= 1, "stepFrame once a step: " + sf.calls + " / " + frames);
		check(work.calls == sf.calls, "work as often: " + work.calls);
		check(work.total <= sf.total && sf.own < sf.total && sf.own >= 0, "work's time within stepFrame's; its own less: " + sf.own + " / " + sf.total + " / " + work.total);
		check(GameStats.objectName(sf.object).startsWith("card"), "the object's name: " + GameStats.objectName(sf.object));
		check(GameStats.fps() >= 50, "fps: " + GameStats.fps());
		String line = GameStats.line(stack.curCard);
		check(line.matches("\\d+ fps  \\d+\\.\\d ms  sprites 1"), "the line: " + line);
		String tsv = GameStats.tsv(stack.curCard);
		check(tsv.startsWith("step\tInput ms") && tsv.contains("\nobject\thandler\tcalls") && tsv.contains("card ") && tsv.contains("\twork\t"), "TSV");
		GameStats.monitor(false);
		long after = GameStats.frameCount();
		int calls = (int) sf.calls;
		run(sim, 300_000_000L);
		check(GameStats.frameCount() == after, "nothing counted after the monitor closed");
		for (GameStats.Row r : GameStats.handlerRows()) if (r.handler.equalsIgnoreCase("stepFrame")) check(r.calls <= calls + 1, "no handler counted after");

		// the tweens going on (TWEEN-SPEC-ja.md §10 stage 2): counted while they go, not in the line when there are none
		CorePlayerTest.msg(sim, "tween \"a\" from 0 to 1 in 10 seconds");
		CorePlayerTest.msg(sim, "tween \"b\" from 0 to 1 in 10 seconds");
		check(GameStats.line(stack.curCard).endsWith("  sprites 1  tweens 2"), "the line counts the tweens: " + GameStats.line(stack.curCard));
		check(GameStats.tsv(stack.curCard).contains("\ntweens\t2\n"), "TSV counts the tweens");
		CorePlayerTest.msg(sim, "stop tweens");
		check(!GameStats.line(stack.curCard).contains("tweens") && GameStats.tsv(stack.curCard).contains("\ntweens\t0\n"), "no tweens: not in the line, 0 in the TSV");
		// what walks, and the most places one step looked at (PATHFINDING-2D-SPEC-ja.md §9)
		CorePlayerTest.msg(sim, "create sprite \"Walker\"");
		CorePlayerTest.msg(sim, "set the rect of sprite \"Walker\" to 20,20,32,32");
		CorePlayerTest.msg(sim, "create sprite \"Rock\"");
		CorePlayerTest.msg(sim, "set the rect of sprite \"Rock\" to 200,100,260,220");
		CorePlayerTest.msg(sim, "set the obstacle of sprite \"Rock\" to true");
		CorePlayerTest.msg(sim, "walk2D sprite \"Walker\" to 400,300 at speed 10"); // (round the rock)
		run(sim, 100_000_000L);
		check(GameStats.line(stack.curCard).endsWith("  walkers 1"), "the line counts what walks: " + GameStats.line(stack.curCard));
		String walks = GameStats.tsv(stack.curCard);
		check(walks.contains("\nwalkers\t1\n") && walks.matches("(?s).*\ncells searched\t[1-9]\\d*\n"), "the TSV too, and the cells searched: " + walks.substring(walks.indexOf("\nwalkers")));
		run(sim, 1_200_000_000L);
		check(GameStats.tsv(stack.curCard).endsWith("\ncells searched\t0\n"), "none searched in the last second");
		CorePlayerTest.msg(sim, "delete sprite \"Walker\"");
		CorePlayerTest.msg(sim, "delete sprite \"Rock\"");
		run(sim, 50_000_000L);
		check(!GameStats.line(stack.curCard).contains("walkers"), "none walk: not in the line: " + GameStats.line(stack.curCard));

		// showStats: the line to the page, twice a second
		check(fn(sim, "the showStats of this stack").equals("false"), "showStats false at first");
		CorePlayerTest.msg(sim, "set the showStats of this stack to true");
		check(GameStats.showing() && GameStats.on && !GameStats.handlers, "shown: the steps counted, not the handlers");
		run(sim, 1_200_000_000L);
		String posted = lastStats(sim);
		check(posted != null && posted.matches("\\d+ fps  \\d+\\.\\d ms  sprites 1"), "the page's line: " + posted);
		stack.userEdited = true;
		check(XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		check(new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8).contains("<showStats>true</showStats>"), "<showStats> written");
		CorePlayerTest.msg(sim, "set the showStats of this stack to false");
		run(sim, 600_000_000L);
		check(!GameStats.showing() && !GameStats.on && "".equals(lastStats(sim)), "gone: an empty line to the page: " + lastStats(sim));

		// step: one step of the paused game
		CorePlayerTest.msg(sim, "pause game");
		run(sim, 100_000_000L);
		long before = Long.parseLong(fn(sim, "the frameCount"));
		GameLoop.stepOnce();
		run(sim, 300_000_000L);
		long one = Long.parseLong(fn(sim, "the frameCount"));
		check(one == before + 1, "one step: " + before + " → " + one);
		run(sim, 300_000_000L);
		check(Long.parseLong(fn(sim, "the frameCount")) == one, "and still paused");
		System.out.println("GameStatsTest: OK");
		System.exit(0);
	}
}
