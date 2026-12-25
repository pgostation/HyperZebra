import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Walking in a 3D space (3D-RPG-SAMPLE-SPEC-ja.md §4.1-4.2, N1/N2): a 10 m floor that is walkable, a wall across it that is an
 * obstacle, a low step onto a platform and a high one. walk3D … to x,y,z goes round the wall (no point of its path near the wall),
 * on the 3D clock (the same place at the same time), turns to its legs and ends with walkEnd3D true; walk3D … to model3D … within
 * d stops that far off and faces it; a goal inside the wall is "unreachable" (walkEnd3D false, as near as it could); the low step
 * is climbed, the high one is not; walkPoint3D, walkPath3D, distance3D; placing it stops the walk; saved and read again. Then a
 * model with clips: animationBlend mixes the pose it was in into the next clip's, its walkAnimation plays while it walks at the
 * speed its walkStride says and it goes back to rest at the end.
 */
public class Walk3DTest {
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
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("answer:") || sim.posts.get(i).toLowerCase().contains("error")) return sim.posts.get(i);
		return null;
	}
	/** a walk, and the result it left */
	private static String walk(PlayerSim sim, String args) {
		String cmd = ("walk3D " + args).replace("\"", "\" & quote & \"");
		msg(sim, "do \"" + cmd + "\" & return & \"global gR\" & return & \"put the result into gR\"");
		return fn(sim, "gR");
	}
	private static void run(PlayerSim sim, long nanos) {
		long end = sim.nanoTime() + nanos;
		while (sim.nanoTime() < end) sim.turns(1);
	}
	private static float[] pos(PlayerSim sim, String node) {
		String[] p = fn(sim, "the position of " + node).split(",");
		return new float[]{Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2])};
	}
	private static float yaw(PlayerSim sim, String node) { return Float.parseFloat(fn(sim, "item 2 of the rotation of " + node)); }
	private static float angle(float a, float b) { float d = (a - b) % 360; if (d > 180) d -= 360; if (d < -180) d += 360; return Math.abs(d); }
	/** runs until the walk ends (at most the seconds given) */
	private static void walkOut(PlayerSim sim, String node, float seconds) {
		long end = sim.nanoTime() + (long) (seconds * 1e9);
		while (sim.nanoTime() < end && fn(sim, "the walking of " + node).equals("true")) run(sim, 100_000_000L);
		sim.turns(5);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-walk3d");
		Path folder = dir.resolve("Walk.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		String boy = "model3D \"Boy\"";

		// nowhere to walk yet
		msg(sim, "create model3D \"Boy\"");
		msg(sim, "set the primitive of " + boy + " to \"box 0.2,0.5,0.2\"");
		msg(sim, "set the position of " + boy + " to -3,0,0");
		String e = error(sim, "walk3D " + boy + " to 3,0,0");
		check(e != null && e.contains("walkable"), "no walkable model: " + e);

		msg(sim, "create model3D \"Floor\"");
		msg(sim, "set the primitive of model3D \"Floor\" to \"plane 5,5\"");
		msg(sim, "set the walkable of model3D \"Floor\" to true");
		msg(sim, "create model3D \"Wall\"");
		msg(sim, "set the primitive of model3D \"Wall\" to \"box 0.2,1,3\"");
		msg(sim, "set the position of model3D \"Wall\" to 0,1,0");
		msg(sim, "set the obstacle of model3D \"Wall\" to true");
		check(fn(sim, "the walkable of model3D \"Floor\"").equals("true") && fn(sim, "the obstacle of model3D \"Wall\"").equals("true"), "walkable, obstacle");

		// the path round the wall
		String[] path = fn(sim, "walkPath3D(\"Boy\", 3,0,0)").split("\n");
		check(path.length >= 3, "round the wall, not through it: " + String.join(" | ", path));
		float[] first = nums(path[0]), last = nums(path[path.length - 1]);
		check(Math.abs(first[0] + 3) < 0.01f && Math.abs(first[2]) < 0.01f, "from where it stands: " + path[0]);
		check(Math.abs(last[0] - 3) < 0.01f && Math.abs(last[2]) < 0.01f, "to the goal: " + path[path.length - 1]);
		for (int i = 1; i < path.length; i++) {
			float[] a = nums(path[i - 1]), b = nums(path[i]);
			for (int s = 0; s <= 50; s++) {
				float x = a[0] + (b[0] - a[0]) * s / 50f, z = a[2] + (b[2] - a[2]) * s / 50f;
				check(!(Math.abs(x) < 0.2f + 0.29f && Math.abs(z) < 3 + 0.29f), "the path keeps its radius off the wall: " + x + "," + z);
			}
		}
		String wp = fn(sim, "walkPoint3D(0,0,0)");
		check(Math.abs(nums(wp)[0]) >= 0.48f, "walkPoint3D: beside the wall, not in it: " + wp);
		check(fn(sim, "walkPoint3D(20,0,0)").length() > 0 && nums(fn(sim, "walkPoint3D(20,0,0)"))[0] <= 4.75f, "off the floor: the nearest edge");
		check(fn(sim, "distance3D(the long id of " + boy + ", 0,0,0)").equals("3") && fn(sim, "distance3D(1,2,2, 0,0,0)").equals("3"), "distance3D");

		// walking: the same place on the 3D clock, round the wall, walkEnd3D at the end
		CorePlayerTest.msg(sim, "set the script of " + boy + " to \"on walkEnd3D r\" & return & \"global gEnd\" & return & \"put r & comma & the walking of me into gEnd\" & return & \"end walkEnd3D\"");
		msg(sim, "put empty into gEnd");
		msg(sim, "set the walkSpeed of " + boy + " to 4");
		check(walk(sim, boy + " to 3,0,0").isEmpty(), "reachable: no result");
		check(fn(sim, "the walking of " + boy).equals("true"), "walking");
		long t0 = sim.nanoTime();
		boolean sawSide = false;
		while (fn(sim, "the walking of " + boy).equals("true") && sim.nanoTime() - t0 < 10_000_000_000L) {
			run(sim, 50_000_000L);
			float[] p = pos(sim, boy);
			check(!(Math.abs(p[0]) < 0.45f && Math.abs(p[2]) < 3.25f), "never through the wall: " + p[0] + "," + p[2]);
			if (Math.abs(p[2]) > 3.2f) sawSide = true;
		}
		sim.turns(5);
		float[] p = pos(sim, boy);
		check(sawSide, "it went round the end of the wall");
		check(Math.abs(p[0] - 3) < 0.01f && Math.abs(p[2]) < 0.01f && Math.abs(p[1]) < 0.01f, "it got there: " + p[0] + "," + p[1] + "," + p[2]);
		check(fn(sim, "gEnd").equals("true,false"), "walkEnd3D true at the end, not walking then: " + fn(sim, "gEnd"));
		float[] lastLeg = nums(path[path.length - 2]);
		float want = (float) Math.toDegrees(Math.atan2(3 - lastLeg[0], 0 - lastLeg[2]));
		check(angle(yaw(sim, boy), want) < 1, "faces its last leg's way (+Z ahead): " + yaw(sim, boy) + " for " + want);

		// the same walk again: the same places at the same times (the 3D clock)
		msg(sim, "set the position of " + boy + " to -3,0,0");
		msg(sim, "set the rotation of " + boy + " to 0,0,0");
		msg(sim, "walk3D " + boy + " to 3,0,0");
		Walk3D w = walkOf(stack, "Boy");
		float length = 0;
		for (int i = 1; i < path.length; i++) { float[] a = nums(path[i - 1]), b = nums(path[i]); length += (float) Math.hypot(b[0] - a[0], b[2] - a[2]); }
		check(Math.abs(w.along[w.along.length - 1] - length) < 1e-3f, "it walks the path walkPath3D gave");
		float[] half = w.placeAt(length / 8), end = w.placeAt(length / 4), before = w.placeAt(length / 4 - 0.05f);
		check(Math.abs(end[0] - 3) < 1e-4f && Math.abs(end[2]) < 1e-4f && Math.hypot(before[0] - 3, before[2]) > 0.15f, "at 4 m/s it is there after length/4 s, not before");
		check(java.util.Arrays.equals(half, w.placeAt(length / 8)), "the same place at the same time");
		float[] y1 = w.yawAt(0.5f), y2 = w.yawAt(0.5f);
		check(y1[0] == y2[0] && w.yawAt(1000)[1] == 1 && w.yawAt(0)[1] == 0, "where it faces is a matter of the time alone");
		// placing it stops the walk, no walkEnd3D
		msg(sim, "put empty into gEnd");
		run(sim, 200_000_000L);
		msg(sim, "set the position of " + boy + " to -3,0,0");
		check(fn(sim, "the walking of " + boy).equals("false"), "placed: no longer walking");
		run(sim, 300_000_000L);
		check(pos(sim, boy)[0] == -3 && fn(sim, "gEnd").isEmpty(), "it stays where it was put, no walkEnd3D");
		msg(sim, "walk3D " + boy + " to 3,0,0");
		run(sim, 200_000_000L);
		msg(sim, "stop walk3D " + boy);
		float[] held = pos(sim, boy);
		run(sim, 300_000_000L);
		float[] still = pos(sim, boy);
		check(held[0] == still[0] && held[2] == still[2] && fn(sim, "the walking of " + boy).equals("false"), "stop walk3D: it stays");

		// to a node, within d: stops that far off and faces it
		msg(sim, "create model3D \"Cat\"");
		msg(sim, "set the primitive of model3D \"Cat\" to \"box 0.2,0.2,0.3\"");
		msg(sim, "set the position of model3D \"Cat\" to -3,0,3");
		msg(sim, "set the position of " + boy + " to -3,0,-2");
		msg(sim, "put empty into gEnd");
		msg(sim, "walk3D " + boy + " to model3D \"Cat\" within 1");
		walkOut(sim, boy, 5);
		p = pos(sim, boy);
		float off = (float) Math.hypot(p[0] + 3, p[2] - 3);
		check(Math.abs(off - 1) < 0.05f, "stops 1 m from the cat: " + off);
		check(angle(yaw(sim, boy), 0) < 1, "and faces it (it is ahead along +Z): " + yaw(sim, boy));
		check(fn(sim, "gEnd").equals("true,false"), "walkEnd3D true: " + fn(sim, "gEnd"));
		msg(sim, "set the position of " + boy + " to -3,0,-2");
		msg(sim, "set the rotation of " + boy + " to 0,180,0");
		msg(sim, "walk3D " + boy + " to model3D \"Cat\" at speed 2");
		check(fn(sim, "the walkSpeed of " + boy).equals("2"), "at speed sets its walkSpeed");
		walkOut(sim, boy, 8);
		p = pos(sim, boy);
		off = (float) Math.hypot(p[0] + 3, p[2] - 3);
		check(off > 0.6f && off < 1, "without within: its radius and a little: " + off);

		// a goal inside the wall: as near as it can, "unreachable", walkEnd3D false
		msg(sim, "set the position of " + boy + " to -3,0,0");
		msg(sim, "put empty into gEnd");
		String r = walk(sim, boy + " to 0,0,0");
		check(r.equals("unreachable"), "unreachable: " + r);
		walkOut(sim, boy, 5);
		p = pos(sim, boy);
		check(Math.abs(p[0] + 0.5f) < 0.1f && Math.abs(p[2]) < 0.1f, "as near as it could get: " + p[0] + "," + p[2]);
		check(fn(sim, "gEnd").equals("false,false"), "walkEnd3D false: " + fn(sim, "gEnd"));

		// a low step is climbed, a high one is not
		msg(sim, "create model3D \"Low\"");
		msg(sim, "set the primitive of model3D \"Low\" to \"box 1,0.1,1\"");
		msg(sim, "set the position of model3D \"Low\" to 3,0.1,-3");
		msg(sim, "set the walkable of model3D \"Low\" to true");
		msg(sim, "create model3D \"High\"");
		msg(sim, "set the primitive of model3D \"High\" to \"box 1,0.5,1\"");
		msg(sim, "set the position of model3D \"High\" to 3,0.5,3");
		msg(sim, "set the walkable of model3D \"High\" to true");
		msg(sim, "set the position of " + boy + " to 3,0,0");
		msg(sim, "walk3D " + boy + " to 3,0,-3");
		walkOut(sim, boy, 5);
		p = pos(sim, boy);
		check(Math.abs(p[1] - 0.2f) < 0.02f && Math.abs(p[2] + 3) < 0.05f, "up the low step: " + p[0] + "," + p[1] + "," + p[2]);
		r = walk(sim, boy + " to 3,1,3");
		check(r.equals("unreachable"), "the high one cannot be climbed: " + r);
		walkOut(sim, boy, 8);
		p = pos(sim, boy);
		check(p[1] < 0.05f && (p[0] < 2 || p[0] > 4 || p[2] < 2 || p[2] > 4) && Math.hypot(p[0] - 3, p[2] - 3) < 1.6f, "it stops at its foot: " + p[0] + "," + p[1] + "," + p[2]);

		character(sim);

		// a dynamic body is not walked; errors
		msg(sim, "create model3D \"Ball\"");
		msg(sim, "set the primitive of model3D \"Ball\" to \"sphere 0.2\"");
		msg(sim, "set the position of model3D \"Ball\" to -4,3,-4");
		msg(sim, "set the physics of model3D \"Ball\" to dynamic");
		e = error(sim, "walk3D model3D \"Ball\" to -4,0,4");
		check(e != null && e.contains("character"), "a dynamic body is not walked: " + e);
		msg(sim, "delete model3D \"Ball\"");
		e = error(sim, "walk3D model3D \"Nobody\" to 1,0,1");
		check(e != null, "no such model: " + e);
		e = error(sim, "set the walkSpeed of " + boy + " to 0");
		check(e != null, "walkSpeed above 0: " + e);

		// saved and read again
		msg(sim, "set the walkRadius of " + boy + " to 0.25");
		msg(sim, "set the turnSpeed of " + boy + " to 360");
		msg(sim, "set the animationBlend of " + boy + " to 0.2");
		msg(sim, "set the walkStride of " + boy + " to 1.2");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + cardId);
		check(fn(sim, "the walkable of model3D \"Floor\"").equals("true") && fn(sim, "the obstacle of model3D \"Wall\"").equals("true")
			&& fn(sim, "the walkable of model3D \"Wall\"").equals("false"), "walkable and obstacle come back");
		check(fn(sim, "the walkSpeed of " + boy).equals("2") && fn(sim, "the walkRadius of " + boy).equals("0.25") && fn(sim, "the turnSpeed of " + boy).equals("360")
			&& fn(sim, "the animationBlend of " + boy).equals("0.2") && fn(sim, "the walkStride of " + boy).equals("1.2"), "the walker's settings come back");
		check(fn(sim, "the walkSpeed of model3D \"Cat\"").equals("1.4") && fn(sim, "the turnSpeed of model3D \"Cat\"").equals("540")
			&& fn(sim, "the walkRadius of model3D \"Cat\"").equals("0.3"), "the defaults");
		msg(sim, "walk3D " + boy + " to -3,0,0");
		check(fn(sim, "the walking of " + boy).equals("true"), "it walks after reading again");
		msg(sim, "stop walk3D " + boy);

		clips(sim, dir);
		figure(sim);
		System.out.println("Walk3DTest ok");
	}

	/** a physics character walks its path through its walk (round the wall), turns, ends true; stuck behind a body that is not
	 *  an obstacle it ends false; setting its walk stops the walk3D */
	private static void character(PlayerSim sim) {
		msg(sim, "set the physics of model3D \"Floor\" to static");
		msg(sim, "set the physics of model3D \"Wall\" to static");
		String hero = "model3D \"Hero\"";
		msg(sim, "create model3D \"Hero\"");
		msg(sim, "set the primitive of " + hero + " to \"capsule 0.25,0.5\"");
		msg(sim, "set the position of " + hero + " to -3,0.6,1");
		msg(sim, "set the physics of " + hero + " to character");
		CorePlayerTest.msg(sim, "set the script of " + hero + " to \"on walkEnd3D r\" & return & \"global gHero\" & return & \"put r into gHero\" & return & \"end walkEnd3D\"");
		run(sim, 500_000_000L);
		String r = walk(sim, hero + " to 1.5,0,0");
		check(r.isEmpty(), "a character walks: " + r);
		check(fn(sim, "the walking of " + hero).equals("true"), "the character is walking");
		float maxZ = 0;
		long t0 = sim.nanoTime();
		while (fn(sim, "the walking of " + hero).equals("true") && sim.nanoTime() - t0 < 15_000_000_000L) {
			float[] p = pos(sim, hero);
			maxZ = Math.max(maxZ, Math.abs(p[2]));
			check(!(Math.abs(p[0]) < 0.2f && Math.abs(p[2]) < 3), "the character keeps out of the wall: " + p[0] + "," + p[2]);
			run(sim, 100_000_000L);
		}
		float[] p = pos(sim, hero);
		check(fn(sim, "gHero").equals("true") && Math.hypot(p[0] - 1.5, p[2]) < 0.15, "the character got there: " + fn(sim, "gHero") + " " + p[0] + "," + p[2]);
		check(maxZ > 2.9f, "round the wall's end: " + maxZ);
		check(fn(sim, "the walk of " + hero).replace(" ", "").matches("(0(\\.0+)?,){2}0(\\.0+)?|"), "it stands still: " + fn(sim, "the walk of " + hero));
		// a body that is not an obstacle: stuck, walkEnd3D false
		msg(sim, "create model3D \"Crate\"");
		msg(sim, "set the primitive of model3D \"Crate\" to \"box 0.2,1,1.5\"");
		msg(sim, "set the position of model3D \"Crate\" to 2.75,1,0");
		msg(sim, "set the physics of model3D \"Crate\" to static");
		msg(sim, "put empty into gHero");
		msg(sim, "walk3D " + hero + " to 4,0,0");
		walkOut(sim, hero, 8);
		p = pos(sim, hero);
		check(fn(sim, "gHero").equals("false") && p[0] < 2.6f, "stuck behind the crate: " + fn(sim, "gHero") + " " + p[0]);
		// its walk set by a script stops the walk3D
		msg(sim, "walk3D " + hero + " to -3,0,1");
		check(fn(sim, "the walking of " + hero).equals("true"), "walking back");
		msg(sim, "set the walk of " + hero + " to 1,0,0");
		check(fn(sim, "the walking of " + hero).equals("false"), "setting its walk stops the walk3D");
		msg(sim, "delete " + hero);
		msg(sim, "delete model3D \"Crate\"");
		msg(sim, "set the physics of model3D \"Floor\" to none");
		msg(sim, "set the physics of model3D \"Wall\" to none");
	}

	/** animationBlend, walkAnimation and walkStride on a model with clips (GltfAnimationTest's: Slide moves its quad 2 m in 1 s) */
	private static void clips(PlayerSim sim, Path dir) throws Exception {
		Path glbFile = dir.resolve("moves.glb");
		Files.write(glbFile, GltfAnimationTest.model());
		msg(sim, "create model3D \"M\" from file \"" + glbFile + "\"");
		String m = "model3D \"M\"";
		ONode3D node = nodeNamed("M");
		msg(sim, "set the animation of " + m + " to \"Slide\"");
		msg(sim, "set the animationTime of " + m + " to 1");
		check(Math.abs(node.mesh().positions[0] - 1.5f) < 1e-3f, "Slide at its end: the quad 2 m along: " + node.mesh().positions[0]);
		// no blend: at once
		msg(sim, "set the animation of " + m + " to empty");
		check(Math.abs(node.mesh().positions[0] + 0.5f) < 1e-3f, "no blend: at rest at once");
		msg(sim, "set the animation of " + m + " to \"Slide\"");
		msg(sim, "set the animationTime of " + m + " to 1");
		msg(sim, "set the animationBlend of " + m + " to 0.5");
		msg(sim, "set the animation of " + m + " to empty");
		// (the player's clock moves while the script reads: the pose matches the blend's weight now, 1.5 → -0.5 straight)
		float w1 = node.blendWeight(), a = node.mesh().positions[0];
		check(w1 < 1 && Math.abs(a - (1.5f - 2 * w1)) < 0.02f, "a blend starts from the pose it was in: " + a + " at " + w1);
		check(node.animationRunning(), "frames keep coming while it blends");
		run(sim, 100_000_000L);
		float w2 = node.blendWeight(), b = node.mesh().positions[0];
		check(w2 > w1 && (w2 >= 1 ? Math.abs(b + 0.5f) < 1e-3f : Math.abs(b - (1.5f - 2 * w2)) < 0.02f), "on through the blend: " + b + " at " + w2);
		run(sim, 400_000_000L);
		check(Math.abs(node.mesh().positions[0] + 0.5f) < 1e-3f && !node.animationRunning(), "the blend over: at rest");

		// walking plays its walk clip, as fast as its stride says, and goes back to rest
		e(sim, "set the walkAnimation of " + m + " to \"Nope\"", "Nope");
		msg(sim, "set the walkAnimation of " + m + " to \"slide\"");
		check(fn(sim, "the walkAnimation of " + m).equals("Slide"), "the clip's own name: " + fn(sim, "the walkAnimation of " + m));
		msg(sim, "set the walkStride of " + m + " to 0.5");
		msg(sim, "set the walkSpeed of " + m + " to 1");
		msg(sim, "set the position of " + m + " to -3,0,2");
		msg(sim, "walk3D " + m + " to -3,0,4");
		check(fn(sim, "the animation of " + m).equals("Slide") && fn(sim, "the animationPlaying of " + m).equals("true")
			&& fn(sim, "the animationLooping of " + m).equals("true"), "walking: its walk clip, looping");
		check(fn(sim, "the animationSpeed of " + m).equals("2"), "1 m/s over a 0.5 m stride of a 1 s clip: twice as fast: " + fn(sim, "the animationSpeed of " + m));
		walkOut(sim, m, 5);
		check(fn(sim, "the animation of " + m).isEmpty(), "at the end, no idle clip: at rest");
		msg(sim, "set the idleAnimation of " + m + " to \"Grow\"");
		msg(sim, "walk3D " + m + " to -3,0,2");
		walkOut(sim, m, 5);
		check(fn(sim, "the animation of " + m).equals("Grow") && fn(sim, "the animationPlaying of " + m).equals("true")
			&& fn(sim, "the animationSpeed of " + m).equals("1"), "at the end: its idle clip, at its own speed");
	}
	/** a made figure: its walk clip as fast as its own steps carry it, blended in and out, idle at the end */
	private static void figure(PlayerSim sim) {
		msg(sim, "create model3D \"Hero\" from preset \"figure/human\" with \"style toon\"");
		String h = "model3D \"Hero\"";
		msg(sim, "set the position of " + h + " to -3,0,-3");
		msg(sim, "set the walkAnimation of " + h + " to \"walk\"");
		msg(sim, "set the animationBlend of " + h + " to 0.2");
		msg(sim, "set the walkSpeed of " + h + " to 1.4");
		msg(sim, "walk3D " + h + " to -3,0,-1");
		ONode3D n = nodeNamed("Hero");
		Presets3D.Made fig = Scene3DFigures.figure(n);
		float pace = fig.paces.get("walk");
		check(Math.abs(Float.parseFloat(fn(sim, "the animationSpeed of " + h)) - 1.4f / pace) < 1e-3f, "its steps carry it at its walkSpeed: " + fn(sim, "the animationSpeed of " + h) + " for pace " + pace);
		check(n.mesh() != null && n.blendWeight() <= 1, "posed while it blends into the walk");
		walkOut(sim, h, 5);
		check(fn(sim, "the animation of " + h).isEmpty() && Math.abs(pos(sim, h)[2] + 1) < 0.02f, "there, back at rest");
	}
	private static void e(PlayerSim sim, String line, String says) {
		String got = error(sim, line);
		check(got != null && got.contains(says), line + " → " + got);
	}
	private static ONode3D nodeNamed(String name) {
		Scene3DPart w = Scene3DWorld.shown(HZ.stack().curCard);
		for (ONode3D n : w.shownNodes()) if (n.name.equals(name)) return n;
		throw new AssertionError("no node " + name);
	}
	private static Walk3D walkOf(OStack stack, String name) throws Exception {
		java.lang.reflect.Field f = Walk3D.class.getDeclaredField("WALKS");
		f.setAccessible(true);
		@SuppressWarnings("unchecked") java.util.Map<ONode3D, Walk3D> m = (java.util.Map<ONode3D, Walk3D>) f.get(null);
		return m.get(nodeNamed(name));
	}
	private static float[] nums(String s) {
		String[] p = s.split(",");
		float[] v = new float[p.length];
		for (int i = 0; i < p.length; i++) v[i] = Float.parseFloat(p[i].trim());
		return v;
	}
}
