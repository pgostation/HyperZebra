import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * What the IDE's Running Objects pane reads and changes while the game runs (SAVE-INSPECT-SPEC-ja.md §5.1, RunningObjects)
 * in the player's loop: the card's groups (card, sprites, the spawned ones per template); a sprite's properties read between
 * the steps and following its movement; one set while the game runs (the next steps start there); a property that is not
 * one refused; the object under a point; a deleted spawned sprite gone and another of its template found; the global
 * variables read and one set.
 */
public class RunningObjectsTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression);
	}
	private static String[] read(PlayerSim sim, OObject o, List<String> names) {
		AtomicReference<String[]> got = new AtomicReference<>();
		RunningObjects.read(o, names, got::set);
		for (int i = 0; i < 200 && got.get() == null; i++) sim.turns(1);
		check(got.get() != null, "read between the steps");
		return got.get();
	}
	private static String value(PlayerSim sim, OObject o, String name) { return read(sim, o, List.of(name))[0]; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-running");
		Path folder = dir.resolve("Running.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "create sprite \"Mover\" from icon 30001");
		CorePlayerTest.msg(sim, "set the loc of sprite \"Mover\" to 100,100");
		CorePlayerTest.msg(sim, "set the velocity of sprite \"Mover\" to 60,0");
		CorePlayerTest.msg(sim, "create sprite \"Enemy\" from icon 30001");
		CorePlayerTest.msg(sim, "set the loc of sprite \"Enemy\" to 300,40");
		CorePlayerTest.msg(sim, "create template2D \"Enemy\" from sprite \"Enemy\"");
		CorePlayerTest.msg(sim, "spawn sprite from template2D \"Enemy\" at 200,200");
		CorePlayerTest.msg(sim, "spawn sprite from template2D \"Enemy\" at 220,200");
		OCard cd = stack.curCard;
		OSprite mover = SpriteLayer.find(cd, "Mover", false);
		check(mover != null, "the sprite");

		// the groups
		List<RunningObjects.Group> groups = RunningObjects.groups(cd);
		check(groups.get(0).label.equals("Card") && groups.get(0).objects.get(0) == cd, "the card first");
		RunningObjects.Group own = null, spawned = null;
		for (RunningObjects.Group g : groups) { if (g.label.equals("Sprites")) own = g; if (g.label.equals("Spawned: Enemy")) spawned = g; }
		check(own != null && own.objects.contains(mover), "the card's sprites: " + groups.size());
		check(spawned != null && spawned.objects.size() == 2, "the spawned ones in their template's group");
		List<String> names = RunningObjects.propertyNames(mover);
		check(names.get(0).equals("name") && names.contains("loc") && names.contains("velocity"), "a sprite's properties: " + names);

		// read between the steps, following the movement
		String[] first = read(sim, mover, names);
		check(first[0].equals("Mover"), "its name: " + first[0]);
		String loc1 = first[names.indexOf("loc")];
		run(sim, 500_000_000L);
		String loc2 = value(sim, mover, "loc");
		check(!loc1.equals(loc2), "the loc follows the game: " + loc1 + " → " + loc2);

		// set while the game runs: the next steps start there
		AtomicReference<String> err = new AtomicReference<>();
		RunningObjects.set(mover, "loc", "40,150", err::set);
		run(sim, 20_000_000L);
		check("".equals(err.get()), "set: " + err.get());
		String[] xy = value(sim, mover, "loc").split(",");
		check(Integer.parseInt(xy[1]) == 150 && Integer.parseInt(xy[0]) >= 40 && Integer.parseInt(xy[0]) < 60, "moved there and going on: " + String.join(",", xy));
		RunningObjects.set(mover, "velocity", "0,0", err::set);
		run(sim, 20_000_000L);
		check(value(sim, mover, "velocity").equals("0,0"), "the velocity typed in");
		check(!RunningObjects.setNow(mover, "loc to 1,1 -- x", "5").isEmpty(), "not a property: refused");
		check(RunningObjects.literal("a\"b").equals("\"a\" & quote & \"b\"") && RunningObjects.literal("12").equals("12") && RunningObjects.literal("1,2").equals("\"1,2\""), "literals");

		// the object under a point
		String[] at = value(sim, mover, "loc").split(",");
		check(RunningObjects.at(cd, Integer.parseInt(at[0]), Integer.parseInt(at[1])) == mover, "the sprite under the point");
		check(RunningObjects.at(cd, 5, 300) == cd || RunningObjects.at(cd, 5, 300) instanceof OButton || RunningObjects.at(cd, 5, 300) instanceof OField, "else a part or the card");
		double[] b = RunningObjects.bounds(mover);
		check(b != null && b[2] > 0 && b[3] > 0, "its bounds");
		cd.spriteScrollX = 30; cd.spriteScrollY = 20; cd.spriteZoom = 2; // (the stage scrolled and zoomed: where it is seen)
		double[] c = RunningObjects.bounds(mover);
		check(Math.abs(c[0] - (b[0] - 30) * 2) < 1e-6 && Math.abs(c[1] - (b[1] - 20) * 2) < 1e-6 && Math.abs(c[2] - b[2] * 2) < 1e-6, "its bounds on a scrolled stage");
		check(RunningObjects.at(cd, c[0] + c[2] / 2, c[1] + c[3] / 2) == mover, "picked where it is seen");
		cd.spriteScrollX = cd.spriteScrollY = 0; cd.spriteZoom = 1;

		// a spawned sprite deleted: gone, another of its template
		OSprite one = (OSprite) spawned.objects.get(0), two = (OSprite) spawned.objects.get(1);
		CorePlayerTest.msg(sim, "delete sprite id " + one.id);
		run(sim, 50_000_000L);
		check(!RunningObjects.alive(one) && RunningObjects.alive(two), "gone");
		check(RunningObjects.sameTemplate(one, cd) == two, "another of its template");
		check(RunningObjects.bounds(one) == null, "no frame for it");

		// the global variables
		CorePlayerTest.msg(sim, "global gScore");
		CorePlayerTest.msg(sim, "put 7 into gScore");
		boolean listed = false;
		for (String[] g : RunningObjects.globals()) if (g[0].equals("gscore") && g[1].equals("7")) listed = true;
		check(listed, "gScore listed with its value");
		RunningObjects.setGlobal("gScore", "42");
		run(sim, 20_000_000L);
		check(fn(sim, "gScore").equals("42"), "set before the next step: " + fn(sim, "gScore"));
		System.out.println("RunningObjectsTest: OK");
		System.exit(0);
	}
}
