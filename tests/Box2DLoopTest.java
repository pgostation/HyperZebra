import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The Box2D world on a card the game loop runs (SPRITE-GAMELOOP-SPEC-ja.md §5.2 ⑤, §5.6): with a stepRate the world goes on
 * in the loop's ticks (the time of a ball at a steady speed tells), stands still while the game is paused or the card
 * edited with another tool, and goes on after; a card without a stepRate keeps the world's own clock as before.
 */
public class Box2DLoopTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static OShape shape(OCard card, String name, String kind, int x, int y, int w, int h) {
		OShape s = OShape.create(card, card.newPartId(), kind);
		s.name = name; s.left = x; s.top = y; s.width = w; s.height = h;
		card.shapeList.add(s);
		return s;
	}
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	private static double num(PlayerSim sim, String e) { return Double.parseDouble(fn(sim, e)); }

	public static void main(String[] args) throws Exception {
		WasmVm.install();
		Path root = Files.createTempDirectory("hz-box2d-loop"), folder = root.resolve("Physics.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard card = stack.curCard;
		shape(card, "Ball", "ellipse", 0, 40, 20, 20);
		// no gravity, 10 px/s to the right: the ball's x is the world's time (a tenth of a millisecond … 100 ms a pixel)
		card.setScript(String.join("\n",
			"on openCard",
			"  set the gravity2D of this card to 0,0",
			"  set the physics of shape \"Ball\" to dynamic",
			"  set the velocity of shape \"Ball\" to 10,0",
			"end openCard",
			"function worldTime",
			"  return (item 1 of the loc of shape \"Ball\" - 10) * 100",
			"end worldTime"));
		CorePlayerTest.msg(sim, "go next card");
		CorePlayerTest.msg(sim, "go prev card");

		// its own clock (no stepRate): as before
		check(!GameLoop.drives(card), "a card without a stepRate is not the loop's");
		run(sim, 500_000_000L);
		check(num(sim, "worldTime()") > 300, "the world's own clock: " + fn(sim, "worldTime()"));

		// the game loop's ticks
		CorePlayerTest.msg(sim, "set the stepRate of this card to 60");
		check(GameLoop.drives(card), "with a stepRate the loop drives it");
		double t0 = num(sim, "worldTime()");
		long c0 = sim.nanoTime();
		run(sim, 1_000_000_000L);
		double moved = num(sim, "worldTime()") - t0, secs = (sim.nanoTime() - c0) / 1e9;
		check(Math.abs(moved - secs * 1000) < 120, "the world goes on in the ticks: " + moved + " ms in " + secs + " s");

		// paused, edited: still
		CorePlayerTest.msg(sim, "pause game");
		double p0 = num(sim, "worldTime()");
		run(sim, 500_000_000L);
		check(num(sim, "worldTime()") == p0, "paused: the world stands still");
		CorePlayerTest.msg(sim, "resume game");
		run(sim, 300_000_000L);
		check(num(sim, "worldTime()") > p0 + 150, "resumed: it goes on");
		CorePlayerTest.msg(sim, "choose button tool");
		double e0 = num(sim, "worldTime()");
		run(sim, 400_000_000L);
		check(num(sim, "worldTime()") == e0, "the button tool: still");
		CorePlayerTest.msg(sim, "choose browse tool");
		run(sim, 300_000_000L);
		check(num(sim, "worldTime()") > e0 + 150, "browse: on again");
		System.out.println("Box2DLoopTest ok");
	}
}
