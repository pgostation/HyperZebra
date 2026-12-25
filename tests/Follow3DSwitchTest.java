import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Cameras, stage 3 (FOLLOW-CAMERA-3D-SPEC-ja.md §3.4-§3.6): a camera's view (place, turn and field of view at once; a tween of
 * it the near way round; setting it sets a camera that follows aside), its viewOffset (the picture only, not kept),
 * {@code tween the camera of this card} (the camera is the new one at once, the picture mixes from what was shown: from the
 * other camera as it moves, from the picture held still when it changes again on the way or to the same camera; a set of the
 * camera ends it; clicks and ray3D answer for the picture), and a camera that follows several (the middle of them, as far as
 * it must stand to show them all, at most followDistance's second number; kept with the stack).
 */
public class Follow3DSwitchTest {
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
	private static double[] nums(PlayerSim sim, String expression) {
		String[] p = fn(sim, expression).split(",");
		double[] v = new double[p.length];
		for (int i = 0; i < p.length; i++) v[i] = Double.parseDouble(p[i]);
		return v;
	}
	/** The camera the card's 3D is drawn from now */
	private static Render3DScene.Camera drawn() { return Scene3DWorld.shown(HZ.stack().curCard).scene().camera; }
	private static double yaw(Render3DScene.Camera c) { return Math3D.eulerFromQuat(c.rotation)[1]; }
	private static boolean near(double[] a, double[] b, double tol) {
		for (int i = 0; i < a.length; i++) if (Math.abs(a[i] - b[i]) > tol) return false;
		return true;
	}
	private static double[] d3(float[] f) { return new double[]{f[0], f[1], f[2]}; }
	private static String s(double[] v) { return java.util.Arrays.toString(v); }

	public static void main(String[] args) throws Exception {
		Path folder = Files.createTempDirectory("hz-follow3d-switch").resolve("Switch.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		for (String l : new String[]{
			"create model3D \"Floor\"", "set the primitive of model3D \"Floor\" to \"box 40,0.2,40\"", "set the position of model3D \"Floor\" to 0,-0.1,0",
			"set the walkable of model3D \"Floor\" to true",
			"create camera3D \"Eye\"", "create camera3D \"Shop\"",
			"create model3D \"Hero\"", "set the primitive of model3D \"Hero\" to \"box 0.5,1,0.5\"", "set the position of model3D \"Hero\" to 0,0.5,0",
			"create model3D \"Other\"", "set the primitive of model3D \"Other\" to \"box 0.5,1,0.5\"", "set the position of model3D \"Other\" to 8,0.5,0",
			"set the camera of this card to \"Eye\""}) msg(sim, l);
		String eye = "camera3D \"Eye\"", shop = "camera3D \"Shop\"";

		// ---- view (§3.5): place, turn and field of view at once
		check(fn(sim, "the view of " + eye).equals("0,1.6,5,0,0,0,50"), "a new camera's view: " + fn(sim, "the view of " + eye));
		msg(sim, "set the view of " + eye + " to 0,2,10,-10,20,0,40");
		check(near(nums(sim, "the position of " + eye), new double[]{0, 2, 10}, 1e-4) && near(nums(sim, "the rotation of " + eye), new double[]{-10, 20, 0}, 1e-3)
			&& fn(sim, "the fieldOfView of " + eye).equals("40"), "set the view: " + fn(sim, "the view of " + eye));
		check(error(sim, "set the view of " + eye + " to 0,2,10,-10,20,40") != null, "view: seven numbers");
		check(error(sim, "set the view of " + eye + " to 0,2,10,-10,20,0,0") != null, "view: a field of view above 0");
		// a camera that follows is set aside by it, and follows again with following true (a tween of the view ended)
		msg(sim, "set the followLag of " + eye + " to 0");
		msg(sim, "set the followTarget of " + eye + " to \"Hero\"");
		run(sim, 0.1);
		check(fn(sim, "the following of " + eye).equals("true"), "it follows");
		msg(sim, "set the view of " + eye + " to 0,2,10,0,0,0,50");
		check(fn(sim, "the following of " + eye).equals("false") && near(nums(sim, "the position of " + eye), new double[]{0, 2, 10}, 1e-4), "set the view: set aside");
		msg(sim, "tween the view of " + eye + " to 0,3,12,0,0,0,50 in 2 seconds");
		run(sim, 0.2);
		msg(sim, "set the following of " + eye + " to true");
		run(sim, 0.3);
		check(fn(sim, "the following of " + eye).equals("true") && fn(sim, "the tweening of " + eye).equals("false"), "following true ends a tween that placed it");
		msg(sim, "set the followTarget of " + eye + " to empty");

		// ---- tween the view: the turn the near way round; it sets a camera that follows aside
		msg(sim, "set the view of " + shop + " to 10,2,0,0,170,0,30");
		msg(sim, "tween the view of " + shop + " to 10,2,0,0,-170,0,30 in 1 second with easing linear");
		run(sim, 0.5);
		double mid = nums(sim, "the rotation of " + shop)[1];
		check(Math.abs(Math.abs(mid) - 180) < 4, "the near way round 180, not through 0: " + mid);
		run(sim, 0.7);
		check(Math.abs(nums(sim, "the rotation of " + shop)[1] + 170) < 1e-3, "and there: " + fn(sim, "the rotation of " + shop));
		msg(sim, "set the view of " + shop + " to 10,2,0,0,90,0,30");

		// ---- viewOffset (§3.5): the picture moves, the camera does not; empty is none
		check(fn(sim, "the viewOffset of " + eye).equals("0,0,0,0,0,0,0"), "no viewOffset at first");
		msg(sim, "set the view of " + eye + " to 0,2,10,0,0,0,50");
		msg(sim, "set the viewOffset of " + eye + " to 0,1,0,0,0,10,5");
		Render3DScene.Camera c = drawn();
		check(near(nums(sim, "the position of " + eye), new double[]{0, 2, 10}, 1e-4) && Math.abs(c.position[1] - 3) < 1e-4
			&& Math.abs(c.fieldOfView - 55) < 1e-3 && Math.abs(Math3D.eulerFromQuat(c.rotation)[2] - 10) < 1e-2, "viewOffset: the picture only " + s(d3(c.position)));
		check(error(sim, "set the viewOffset of " + eye + " to 0,1,0") != null, "viewOffset: seven numbers");
		msg(sim, "set the viewOffset of " + eye + " to empty");
		check(fn(sim, "the viewOffset of " + eye).equals("0,0,0,0,0,0,0") && Math.abs(drawn().position[1] - 2) < 1e-4, "viewOffset empty: none");
		// (a camera drawn in a part of the card - a map, a mirror - moves its own picture too)
		String shopWas = fn(sim, "the view of camera3D \"Shop\"");
		msg(sim, "set the view of camera3D \"Shop\" to 4,3,0,0,0,0,40");
		msg(sim, "set the viewOffset of camera3D \"Shop\" to 0,0.5,0,0,0,0,0");
		Scene3DPart part = Scene3DWorld.shown(HZ.stack().curCard);
		Render3DScene.Camera v = part.sceneFor(part.find(ONode3D.CAMERA, "Shop", false)).camera;
		check(Math.abs(v.position[1] - 3.5) < 1e-4 && Math.abs(drawn().position[1] - 2) < 1e-4, "viewOffset: another camera's view too " + s(d3(v.position)));
		msg(sim, "set the viewOffset of camera3D \"Shop\" to empty");
		msg(sim, "set the view of camera3D \"Shop\" to " + shopWas);

		// ---- tween the camera (§3.4): the camera at once, the picture mixed; ray3D answers for the picture
		drawn();
		msg(sim, "tween the camera of this card to \"Shop\" in 1 second with easing linear");
		check(fn(sim, "the camera of this card").equals("Shop"), "the camera is the new one at once");
		run(sim, 0.5);
		c = drawn();
		double k = c.position[0] / 10;
		check(k > 0.35 && k < 0.65 && near(d3(c.position), new double[]{10 * k, 2, 10 * (1 - k)}, 1e-3) && Math.abs(yaw(c) - 90 * k) < 0.05
			&& Math.abs(c.fieldOfView - (50 - 20 * k)) < 1e-3, "half way: place, turn and field of view mixed " + s(d3(c.position)) + " " + yaw(c) + " " + c.fieldOfView);
		double[] ray = nums(sim, "ray3D(" + stack.width / 2 + "," + stack.height / 2 + ")");
		check(Math.abs(ray[0] + ray[2] - 10) < 1e-3 && Math.abs(ray[1] - 2) < 1e-3 && ray[0] > k * 10 - 1e-3 && ray[0] < 9.9, "ray3D from the picture's camera (on the way between them): " + s(ray));
		run(sim, 0.7);
		c = drawn();
		check(near(d3(c.position), new double[]{10, 2, 0}, 1e-4) && fn(sim, "the tweening of this card").equals("false"), "the end: the camera's own picture");
		// again on the way: from the picture shown then, held still
		msg(sim, "tween the camera of this card to \"Eye\" in 1 second with easing linear");
		run(sim, 0.5);
		double[] held = d3(drawn().position);
		msg(sim, "tween the camera of this card to \"Shop\" in 1 second with easing linear");
		double[] next = d3(drawn().position);
		check(near(next, held, 0.35) && fn(sim, "the camera of this card").equals("Shop"), "a change on the way starts from the picture shown: " + s(held) + " → " + s(next));
		run(sim, 0.5);
		c = drawn();
		k = (c.position[0] - held[0]) / (10 - held[0]);
		check(k > 0.4 && k < 0.8 && near(d3(c.position), new double[]{held[0] + (10 - held[0]) * k, 2, held[2] * (1 - k)}, 1e-3), "from the held picture to Shop " + s(d3(c.position)) + " from " + s(held));
		// a set of the camera ends it at once
		msg(sim, "set the camera of this card to \"Shop\"");
		check(near(d3(drawn().position), new double[]{10, 2, 0}, 1e-4) && fn(sim, "the tweening of this card").equals("false"), "a set ends the change");
		// to the camera shown: from the picture as the tween starts, held still, to where it is then put
		msg(sim, "tween the camera of this card to \"Shop\" in 1 second with easing linear");
		msg(sim, "set the view of " + shop + " to 20,2,0,0,90,0,30");
		check(drawn().position[0] < 12.5, "to the same camera: from what was shown (10), not where it is put (20): " + s(d3(drawn().position)));
		run(sim, 0.5);
		c = drawn();
		check(c.position[0] > 13 && c.position[0] < 17, "half way to its new place: " + s(d3(c.position)));
		run(sim, 0.7);
		check(Math.abs(drawn().position[0] - 20) < 1e-4, "there");
		// from a camera that moves: it goes on following meanwhile, the picture mixed with where it is
		msg(sim, "set the followTarget of " + eye + " to \"Hero\"");
		msg(sim, "set the fieldOfView of " + eye + " to 50");
		msg(sim, "set the camera of this card to \"Eye\"");
		run(sim, 0.1);
		drawn();
		msg(sim, "walk3D model3D \"Hero\" to 15,0,0 at speed 2");
		msg(sim, "tween the camera of this card to \"Shop\" in 1 second with easing linear");
		run(sim, 0.5);
		double[] e = nums(sim, "the position of " + eye);
		c = drawn();
		k = (50 - c.fieldOfView) / 20;
		// (the hero walks on at 2 m/s between the two reads: across by a few cm)
		check(e[0] > 0.5 && k > 0.3 && k < 0.7 && Math.abs(c.position[0] - (e[0] + (20 - e[0]) * k)) < 0.15
			&& near(new double[]{c.position[1], c.position[2]}, new double[]{e[1] + (2 - e[1]) * k, e[2] + (0 - e[2]) * k}, 1e-3),
			"mixed with the camera that goes on following: " + s(d3(c.position)) + " eye " + s(e) + " k " + k);
		run(sim, 0.7);
		msg(sim, "stop walk3D model3D \"Hero\"");
		msg(sim, "set the position of model3D \"Hero\" to 0,0.5,0");
		// no such camera; by; a perspective and an orthographic camera change at once
		check(error(sim, "tween the camera of this card to \"Nobody\" in 1 second") != null, "no such camera");
		check(error(sim, "tween the camera of this card by 1 in 1 second") != null, "tween the camera by: an error");
		msg(sim, "set the projection of " + shop + " to orthographic");
		msg(sim, "set the camera of this card to \"Eye\"");
		drawn();
		msg(sim, "tween the camera of this card to \"Shop\" in 1 second");
		run(sim, 0.3);
		check(drawn().projection == Render3DScene.Camera.ORTHOGRAPHIC && near(d3(drawn().position), new double[]{20, 2, 0}, 1e-4), "orthographic: at once");
		msg(sim, "set the projection of " + shop + " to perspective");
		run(sim, 1);
		msg(sim, "set the camera of this card to \"Eye\"");

		// ---- several (§3.6): the middle of them, far enough to show them all, at most followDistance's second number
		msg(sim, "set the followTarget of " + eye + " to \"Hero\" & return & \"Other\"");
		check(fn(sim, "the followTarget of " + eye).equals("Hero\nOther"), "followTarget: one a line");
		run(sim, 0.2);
		double[] cam = nums(sim, "the position of " + eye);
		double dist = Math.sqrt((cam[0] - 4) * (cam[0] - 4) + (cam[1] - 1.5) * (cam[1] - 1.5) + cam[2] * cam[2]);
		check(Math.abs(cam[0] - 4) < 1e-3 && dist > 6, "the middle of them, further than 5 m: " + s(cam) + " " + dist);
		// all of them in the picture, the furthest corner at 85% of the half (across or up)
		double most = 0;
		int w = stack.width, h = stack.height;
		for (String[] at : new String[][]{{"0", "-0.5"}, {"8", "7.5"}}) for (int q = 0; q < 8; q++) {
			double x = Double.parseDouble(at[1]) + ((q & 1) == 0 ? 0 : 1), y = (q & 2) == 0 ? 0 : 2, z = (q & 4) == 0 ? -0.5 : 0.5;
			double[] sl = nums(sim, "screenLoc3D(" + x + "," + y + "," + z + ")");
			most = Math.max(most, Math.max(Math.abs(sl[0] - w / 2.0) / (w / 2.0), Math.abs(sl[1] - h / 2.0) / (h / 2.0)));
		}
		check(Math.abs(most - Follow3D.FILL) < 0.03, "the furthest corner at 85%: " + most);
		msg(sim, "set the followDistance of " + eye + " to 5,6");
		check(fn(sim, "the followDistance of " + eye).equals("5,6"), "followDistance: the nearest and the furthest");
		run(sim, 0.2);
		cam = nums(sim, "the position of " + eye);
		dist = Math.sqrt((cam[0] - 4) * (cam[0] - 4) + (cam[1] - 1.5) * (cam[1] - 1.5) + cam[2] * cam[2]);
		check(Math.abs(dist - 6) < 1e-3, "no further than 6 m: " + dist);
		check(error(sim, "set the followTarget of " + eye + " to \"Hero\" & return & \"1,2\"") != null, "a line that is no object nor point");
		check(error(sim, "set the followDistance of " + eye + " to 1,2,3") != null, "followDistance: one or two");
		// the distance goes there by followLag
		msg(sim, "set the followDistance of " + eye + " to 5,40");
		msg(sim, "set the followLag of " + eye + " to 0.9");
		run(sim, 0.5);
		msg(sim, "set the position of model3D \"Other\" to 20,0.5,0");
		run(sim, 0.05);
		double[] c1 = nums(sim, "the position of " + eye);
		run(sim, 1.5);
		double[] c2 = nums(sim, "the position of " + eye);
		check(c2[2] > c1[2] + 1, "it goes further out by its lag: " + s(c1) + " → " + s(c2));
		msg(sim, "set the position of model3D \"Other\" to 8,0.5,0");
		msg(sim, "set the followDistance of " + eye + " to 5,6");

		// ---- saved and read again: several, and the furthest; not the viewOffset
		msg(sim, "set the viewOffset of " + eye + " to 0,1,0,0,0,0,0");
		run(sim, 0.2);
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = Files.readString(folder.resolve("_stack.xml"));
		check(xml.contains("followTarget=\"Hero\"") && xml.contains("followTarget2=\"Other\"") && xml.contains("followDistanceMax=\"6\""), "written as followTarget, followTarget2, followDistanceMax");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + cardId);
		check(fn(sim, "the followTarget of " + eye).equals("Hero\nOther") && fn(sim, "the followDistance of " + eye).equals("5,6")
			&& fn(sim, "the viewOffset of " + eye).equals("0,0,0,0,0,0,0"), "several and the furthest come back; the viewOffset does not");
		// one of them gone: the others
		msg(sim, "delete model3D \"Other\"");
		run(sim, 2.5); // (by its lag of 0.9)
		check(Math.abs(nums(sim, "the position of " + eye)[0]) < 0.01, "one gone: the other followed: " + fn(sim, "the position of " + eye));
		System.out.println("Follow3DSwitchTest passed");
		System.exit(0);
	}
}
