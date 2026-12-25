import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A camera3D that follows (FOLLOW-CAMERA-3D-SPEC-ja.md §3, §5-§7): the follow… properties, their defaults and the errors; a
 * new followTarget puts the camera where it should be at once; what it follows never shakes in the picture, walked by walk3D,
 * a character body or a stepFrame handler, with the lag, at 50, 60 and 144 pictures a second; a script that places the camera
 * sets it aside (the following false) and following true takes it up again from there; a point x,y,z; following does not
 * change the stack; saved and read again (the properties, what a later version wrote in a node3d).
 */
public class Follow3DTest {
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
	private static void run(PlayerSim sim, double seconds) {
		long end = sim.nanoTime() + (long) (seconds * 1e9);
		while (sim.nanoTime() < end) sim.turns(1);
	}
	private static double[] pos(PlayerSim sim, String node) {
		String[] p = fn(sim, "the position of " + node).split(",");
		return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2])};
	}
	private static boolean near(double[] a, double[] b, double d) {
		return Math.abs(a[0] - b[0]) <= d && Math.abs(a[1] - b[1]) <= d && Math.abs(a[2] - b[2]) <= d;
	}
	/** where a camera with the defaults stands for something at x,y,z: 5 m back on +Z, 20° up, looking at 1 m over it */
	private static double[] behind(double x, double y, double z) {
		double p = Math.toRadians(20);
		return new double[]{x, y + 1 + 5 * Math.sin(p), z + 5 * Math.cos(p)};
	}

	private static Path stackCopy(String name) throws Exception {
		Path folder = Files.createTempDirectory("hz-follow3d").resolve(name + ".hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		return folder;
	}
	private static final String[] SCENE = {
		"create model3D \"Floor\"", "set the primitive of model3D \"Floor\" to \"box 80,0.2,20\"", "set the position of model3D \"Floor\" to 0,-0.1,0",
		"set the walkable of model3D \"Floor\" to true", "create camera3D \"Eye\"", "create model3D \"Hero\"",
		"set the primitive of model3D \"Hero\" to \"box 0.5,1,0.5\"", "set the position of model3D \"Hero\" to -30,0.5,0",
		"set the walkSpeed of model3D \"Hero\" to 4", "set the walkRadius of model3D \"Hero\" to 0.3"};

	/**
	 * How often what the camera follows moves in the picture: it walks for 5 s at 4 m/s (by walk3D, a character body or a
	 * stepFrame handler) and the camera follows with followLag 0.9; at each refresh of a screen of hz, the model's place less
	 * the camera's; the times it changes by more than 5 mm (a shake)
	 */
	static int shakes(String how, int hz) throws Exception {
		Path folder = stackCopy("Shake");
		PlayerSim sim = PlayerSim.open(new PlayerSim() { public long framePeriodNanos() { return 1_000_000_000L / hz; } }, folder.toString(), "en");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		for (String l : SCENE) msg(sim, l);
		msg(sim, "set the followTarget of camera3D \"Eye\" to \"Hero\"");
		msg(sim, "set the followLag of camera3D \"Eye\" to 0.9");
		if (how.equals("character")) { msg(sim, "set the physics of model3D \"Floor\" to \"static\""); msg(sim, "set the physics of model3D \"Hero\" to \"character\""); }
		OCard cd = HZ.stack().curCard;
		if (how.equals("script")) cd.setScript("global gGo\non stepFrame dt\n  if gGo is true then set the position of model3D \"Hero\" to item 1 of the position of model3D \"Hero\" + 4 * dt, 0.5, 0\nend stepFrame");
		else cd.setScript("on stepFrame dt\nend stepFrame");
		sim.turns(40);
		if (how.equals("script")) msg(sim, "global gGo\nput true into gGo"); else msg(sim, "walk3D model3D \"Hero\" to 30,0,0");
		ONode3D hero = Scene3DWords.node("Hero"), eye = Scene3DWords.node("Eye");
		List<Double> off = new ArrayList<>();
		long period = 1_000_000_000L / hz, from = sim.nanoTime() + 1_000_000_000L, end = from + 5_000_000_000L;
		double[] last = {0};
		long[] refresh = {from};
		sim.onPresent = x -> {
			while (x.nanoTime() > refresh[0] && refresh[0] < end) { off.add(last[0]); refresh[0] += period; }
			last[0] = hero.position[0] - eye.position[0];
		};
		while (sim.nanoTime() < end) sim.turns(1);
		sim.onPresent = null;
		check(off.size() > hz * 4, how + " " + hz + " Hz: refreshes counted (" + off.size() + ")");
		check(hero.position[0] > -14 && eye.position[0] > -15, how + " " + hz + " Hz: it walked and the camera went with it (" + hero.position[0] + ", " + eye.position[0] + ")");
		check(Collections.max(off) < 1.5 && Collections.min(off) > 0, how + " " + hz + " Hz: the camera a little behind (" + Collections.min(off) + " to " + Collections.max(off) + ")");
		int changes = 0;
		for (int i = 1; i < off.size(); i++) if (Math.abs(off.get(i) - off.get(i - 1)) > 0.005) changes++;
		return changes;
	}

	public static void main(String[] args) throws Exception {
		Path folder = stackCopy("Follow");
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		for (String l : SCENE) msg(sim, l);
		String eye = "camera3D \"Eye\"", hero = "model3D \"Hero\"";

		// ---- the properties: the defaults, and the errors
		check(fn(sim, "the followTarget of " + eye).isEmpty() && fn(sim, "the following of " + eye).equals("false"), "no followTarget: not following");
		check(fn(sim, "the followDistance of " + eye).equals("5") && fn(sim, "the followPitch of " + eye).equals("20") && fn(sim, "the followYaw of " + eye).equals("0")
			&& fn(sim, "the followOffset of " + eye).equals("0,1,0") && fn(sim, "the followBehind of " + eye).equals("none")
			&& fn(sim, "the followLag of " + eye).equals("0.9") && fn(sim, "the followTurnLag of " + eye).equals("0.96")
			&& fn(sim, "the followLookAhead of " + eye).equals("0") && fn(sim, "the followDeadzone of " + eye).equals("0")
			&& fn(sim, "the followBounds of " + eye).isEmpty(), "the defaults");
		check(error(sim, "set the followPitch of " + eye + " to 100") != null, "followPitch past 90");
		check(error(sim, "set the followDistance of " + eye + " to -1") != null, "followDistance below 0");
		check(error(sim, "set the followBehind of " + eye + " to sideways") != null, "followBehind none, moving or front");
		check(error(sim, "set the followLag of " + eye + " to 1") != null, "followLag 1 would never move");
		check(error(sim, "set the followLag of " + eye + " to 0.5,0.5,0.5") != null, "followLag: one or two");
		check(error(sim, "set the followOffset of " + eye + " to 1,2") != null, "followOffset: three");
		check(error(sim, "set the followBounds of " + eye + " to 1,2,3") != null, "followBounds: six");
		String e = error(sim, "set the followTarget of " + eye + " to \"Eye\"");
		check(e != null && e.contains("itself"), "not itself: " + e);
		check(error(sim, "set the followTarget of " + eye + " to \"1,2\"") != null, "a point is three numbers");
		msg(sim, "set the followBounds of " + eye + " to \"-3,,-2,3,,2\"");
		check(fn(sim, "the followBounds of " + eye).equals("-3,,-2,3,,2"), "followBounds with open sides: " + fn(sim, "the followBounds of " + eye));
		msg(sim, "set the followBounds of " + eye + " to empty");
		msg(sim, "set the followLag of " + eye + " to 0.8,0.95");
		check(fn(sim, "the followLag of " + eye).equals("0.8,0.95"), "followLag across and up and down");
		msg(sim, "set the followLag of " + eye + " to 0.9");

		// ---- a new followTarget: there at once (the first picture shows it right)
		stack.changed = false;
		msg(sim, "set the followTarget of " + eye + " to \"Hero\"");
		check(fn(sim, "the following of " + eye).equals("true"), "following");
		check(near(pos(sim, eye), behind(-30, 0.5, 0), 1e-3), "at once behind it: " + fn(sim, "the position of " + eye));
		check(fn(sim, "the rotation of " + eye).startsWith("-20,0,"), "looking 20° down at it: " + fn(sim, "the rotation of " + eye));
		// it walks: the camera goes with it, lagging a little, and comes to rest behind where it stopped
		msg(sim, "walk3D " + hero + " to -26,0,0");
		run(sim, 0.5);
		double[] c = pos(sim, eye), h = pos(sim, hero);
		check(c[0] > -30 && c[0] < h[0], "the camera goes with it, lagging: camera " + c[0] + ", hero " + h[0]);
		run(sim, 3);
		h = pos(sim, hero);
		check(Math.abs(h[0] + 26) < 0.05, "it walked there: " + h[0]);
		double[] rest = behind(h[0], h[1], h[2]);
		check(near(pos(sim, eye), rest, 0.01), "at rest behind it: " + fn(sim, "the position of " + eye) + ", hero " + fn(sim, "the position of " + hero));
		check(!stack.changed, "following does not change the stack");

		// ---- a script places the camera: set aside there; following true takes it up again from there
		msg(sim, "set the position of " + eye + " to -20,6,8");
		check(fn(sim, "the following of " + eye).equals("false") && fn(sim, "the followTarget of " + eye).equals("Hero"), "placed: set aside, the target kept");
		run(sim, 0.5);
		check(near(pos(sim, eye), new double[]{-20, 6, 8}, 1e-4), "it stays where it was put");
		msg(sim, "set the following of " + eye + " to true");
		run(sim, 0.05);
		c = pos(sim, eye);
		check(c[0] < -20 && c[0] > -25.5, "following again: from where it was, lagging back (" + c[0] + ")");
		run(sim, 3);
		check(near(pos(sim, eye), rest, 0.01), "and back behind it");
		msg(sim, "set the following of " + eye + " to false");
		msg(sim, "set the position of " + hero + " to -24,0.5,0");
		run(sim, 0.5);
		check(near(pos(sim, eye), rest, 1e-4), "following false: it stays");
		msg(sim, "set the following of " + eye + " to true");
		run(sim, 3);
		check(near(pos(sim, eye), behind(-24, 0.5, 0), 0.01), "following true: after it again");
		// lookAt sets it aside too
		msg(sim, "lookAt " + eye + " toward 0,0,0");
		check(fn(sim, "the following of " + eye).equals("false"), "lookAt: set aside");
		msg(sim, "set the following of " + eye + " to true");

		// ---- a point; the settings; another target
		msg(sim, "set the followLag of " + eye + " to 0");
		msg(sim, "set the followTarget of " + eye + " to \"5,0,2\"");
		run(sim, 0.05);
		check(near(pos(sim, eye), behind(5, 0, 2), 1e-3), "a point: " + fn(sim, "the position of " + eye));
		msg(sim, "set the followDistance of " + eye + " to 8");
		msg(sim, "set the followPitch of " + eye + " to 90");
		run(sim, 0.05);
		check(near(pos(sim, eye), new double[]{5, 9, 2}, 1e-3), "followDistance 8, followPitch 90: over it: " + fn(sim, "the position of " + eye));
		msg(sim, "set the followPitch of " + eye + " to 20");
		msg(sim, "set the followDistance of " + eye + " to 5");
		msg(sim, "set the followBounds of " + eye + " to \"-3,,-3,3,,3\"");
		run(sim, 0.05);
		check(near(pos(sim, eye), behind(3, 0, 2), 1e-3), "kept in its bounds: " + fn(sim, "the position of " + eye));
		msg(sim, "set the followBounds of " + eye + " to empty");
		msg(sim, "set the followTarget of " + eye + " to \"Hero\"");
		run(sim, 0.05);
		check(near(pos(sim, eye), behind(-24, 0.5, 0), 1e-3), "another target, followLag 0: there");
		msg(sim, "set the followLag of " + eye + " to 0.9");
		double[] before = pos(sim, eye);
		msg(sim, "global gAt\nset the followTarget of " + eye + " to \"5,0,2\"\nput the position of " + eye + " into gAt");
		c = Arrays.stream(fn(sim, "gAt").split(",")).mapToDouble(Double::parseDouble).toArray();
		check(c[0] >= before[0] && c[0] < 0, "another target with a lag: it does not jump there (" + before[0] + " → " + c[0] + ")");
		run(sim, 4);
		check(near(pos(sim, eye), behind(5, 0, 2), 0.01), "and comes to rest there: " + fn(sim, "the position of " + eye));
		msg(sim, "set the followTarget of " + eye + " to \"Hero\"");
		run(sim, 4);
		// empty: it stops where it is
		msg(sim, "set the followTarget of " + eye + " to empty");
		c = pos(sim, eye);
		msg(sim, "set the position of " + hero + " to -20,0.5,0");
		run(sim, 0.5);
		check(near(pos(sim, eye), c, 1e-4) && fn(sim, "the following of " + eye).equals("false"), "followTarget empty: it stops");
		msg(sim, "set the position of " + hero + " to -24,0.5,0");

		// ---- saved and read again
		msg(sim, "set the followTarget of " + eye + " to \"Hero\"");
		msg(sim, "set the followBehind of " + eye + " to moving");
		msg(sim, "set the followOffset of " + eye + " to 0.5,1.2,0");
		msg(sim, "set the followYaw of " + eye + " to 15");
		msg(sim, "set the followLookAhead of " + eye + " to 0.3");
		msg(sim, "set the followDeadzone of " + eye + " to 0.4");
		msg(sim, "set the followTurnLag of " + eye + " to 0.9");
		msg(sim, "set the followBounds of " + eye + " to \"-40,,-5,40,,5\"");
		run(sim, 0.2);
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + cardId);
		check(fn(sim, "the followTarget of " + eye).equals("Hero") && fn(sim, "the followBehind of " + eye).equals("moving")
			&& fn(sim, "the followOffset of " + eye).equals("0.5,1.2,0") && fn(sim, "the followYaw of " + eye).equals("15")
			&& fn(sim, "the followLookAhead of " + eye).equals("0.3") && fn(sim, "the followDeadzone of " + eye).equals("0.4")
			&& fn(sim, "the followTurnLag of " + eye).equals("0.9") && fn(sim, "the followBounds of " + eye).equals("-40,,-5,40,,5")
			&& fn(sim, "the following of " + eye).equals("true"), "the settings come back");
		msg(sim, "walk3D " + hero + " to -20,0,0");
		run(sim, 4);
		h = pos(sim, hero);
		c = pos(sim, eye);
		check(Math.abs(h[0] + 20) < 0.05 && c[0] < h[0] && c[0] > h[0] - 7, "it follows after reading again: camera " + c[0] + ", hero " + h[0]);

		// ---- shake camera shakes the card's 3D picture too (§3.6): the camera turned so the middle moves as the sprites would
		OCard card = HZ.stack().curCard;
		Scene3DPart world = Scene3DWorld.shown(card);
		float[] still = world.scene().camera.rotation.clone();
		msg(sim, "shake camera 8 for 0.5 seconds");
		run(sim, 0.06);
		double[] o = CameraShake.offset(card, false);
		check(o != null && Math.hypot(o[0], o[1]) > 0.5, "it shakes: " + Arrays.toString(o));
		Render3DScene.Camera shaken = world.scene().camera;
		float[] ahead = Math3D.rotate(still, new float[]{0, 0, -1});
		float[] q = shaken.rotation, inv = {-q[0], -q[1], -q[2], q[3]};
		float[] seen = Math3D.rotate(inv, ahead); // (where the old middle is, as the shaken camera sees it)
		double f = world.shape.height / 2 / Math.tan(Math.toRadians(shaken.fieldOfView) / 2);
		double px = f * seen[0] / -seen[2], py = -f * seen[1] / -seen[2];
		o = CameraShake.offset(card, false);
		check(Math.abs(px - o[0]) < 0.05 && Math.abs(py - o[1]) < 0.05, "the middle moves by the shake: " + px + "," + py + " for " + Arrays.toString(o));
		check(near(new double[]{shaken.position[0], shaken.position[1], shaken.position[2]}, pos(sim, eye), 1e-3), "turned, not moved");
		run(sim, 0.6);
		check(CameraShake.offset(card, false) == null && Arrays.equals(world.scene().camera.rotation, Scene3DWords.node("Eye").worldRotation()), "and still again after it");

		// ---- never a shake in the picture, whatever moves it and whatever the screen's rate
		for (String how : new String[]{"walk", "character", "script"}) for (int hz : new int[]{60, 144, 50}) {
			int n = shakes(how, hz);
			check(n <= (how.equals("character") ? 2 : 0), how + " at " + hz + " Hz: what the camera follows shook " + n + " times in the picture");
		}
		System.out.println("Follow3DTest passed");
		System.exit(0);
	}
}
