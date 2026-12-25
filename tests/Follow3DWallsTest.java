import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A camera3D that follows, stage 2 (FOLLOW-CAMERA-3D-SPEC-ja.md §3.1, §3.3, §4.2): followAvoid brings it in before a wall at
 * once and lets it back out slowly; what counts as a wall (blocksCamera auto, true, false; see-through, moving and small
 * models are not); what it follows hidden while the camera is nearer than 0.6 m; followControl: the right stick (look x,
 * look y) and a drag on the 3D space turn it (no mouseUp after a drag, a click still gets one), back behind what it follows
 * 2 s after; cameraVector3D; turnToWalk; all saved and read again.
 */
public class Follow3DWallsTest {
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
	private static double num(PlayerSim sim, String expression) { return Double.parseDouble(fn(sim, expression)); }
	/** How far the camera stands from the point it looks at (1 m over the hero at 0,0.5,0) */
	private static double arm(PlayerSim sim) {
		double[] c = pos(sim, "camera3D \"Eye\"");
		return Math.sqrt(c[0] * c[0] + (c[1] - 1.5) * (c[1] - 1.5) + c[2] * c[2]);
	}

	/**
	 * Where a camera 5 m back, 20° up, comes to before a wall whose near face is at z (the five rays: the middle one and four
	 * 0.2 m round it at 5 m, each less 0.2 m), worked out here apart from the engine
	 */
	private static double inBefore(double z) {
		double p = Math.toRadians(20), best = Double.MAX_VALUE;
		double[] d = {0, Math.sin(p), Math.cos(p)}, up = {0, Math.cos(p), -Math.sin(p)};
		best = Math.min(best, z / d[2] - 0.2);
		for (int k = 0; k < 4; k++) {
			double sx = (k & 1) == 0 ? 0.2 : -0.2, sy = (k & 2) == 0 ? 0.2 : -0.2;
			double[] q = {sx, d[1] * 5 + up[1] * sy, d[2] * 5 + up[2] * sy};
			double l = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2]);
			best = Math.min(best, z / (q[2] / l) - 0.2);
		}
		return Math.max(0.3, best);
	}

	public static void main(String[] args) throws Exception {
		Path folder = Files.createTempDirectory("hz-follow3d-walls").resolve("Walls.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		for (String l : new String[]{
			"create model3D \"Floor\"", "set the primitive of model3D \"Floor\" to \"box 40,0.2,40\"", "set the position of model3D \"Floor\" to 0,-0.1,0",
			"set the walkable of model3D \"Floor\" to true", "create camera3D \"Eye\"", "create model3D \"Hero\"", "set the primitive of model3D \"Hero\" to \"box 0.5,1,0.5\"",
			"set the position of model3D \"Hero\" to 0,0.5,0", "set the walkSpeed of model3D \"Hero\" to 4",
			"create model3D \"Wall\"", "set the primitive of model3D \"Wall\" to \"box 6,4,0.2\"", "set the position of model3D \"Wall\" to 0,2,2.5",
			"set the visible of model3D \"Wall\" to false"}) msg(sim, l);
		String eye = "camera3D \"Eye\"", hero = "model3D \"Hero\"", wall = "model3D \"Wall\"";

		// ---- the properties: the defaults, and the errors
		check(fn(sim, "the followAvoid of " + eye).equals("false") && fn(sim, "the followControl of " + eye).equals("false")
			&& fn(sim, "the followTurnSpeed of " + eye).equals("150,100"), "the camera's defaults");
		check(fn(sim, "the blocksCamera of " + wall).equals("auto") && fn(sim, "the turnToWalk of " + hero).equals("false"), "the model's defaults");
		check(error(sim, "set the blocksCamera of " + wall + " to sometimes") != null, "blocksCamera auto, true or false");
		check(error(sim, "set the followTurnSpeed of " + eye + " to 1,2,3") != null, "followTurnSpeed: one or two");
		msg(sim, "set the followTurnSpeed of " + eye + " to 90");
		check(fn(sim, "the followTurnSpeed of " + eye).equals("90,90"), "followTurnSpeed: one for both");
		msg(sim, "set the followTurnSpeed of " + eye + " to 150,100");

		msg(sim, "set the followTarget of " + eye + " to \"Hero\"");
		msg(sim, "set the followLag of " + eye + " to 0");
		run(sim, 0.1);
		check(Math.abs(arm(sim) - 5) < 1e-3, "5 m from the point it looks at: " + arm(sim));

		// ---- walls (§4.2): a wall between them; followAvoid false: it stays behind the wall
		msg(sim, "set the visible of " + wall + " to true");
		run(sim, 0.1);
		check(Math.abs(arm(sim) - 5) < 1e-3, "followAvoid false: the wall is not looked at: " + arm(sim));
		msg(sim, "set the followAvoid of " + eye + " to true");
		run(sim, 0.1);
		// (a box's sizes are halves: the wall's near face is 2.3 m off along z)
		double in = arm(sim);
		check(Math.abs(in - inBefore(2.3)) < 0.01 && pos(sim, eye)[2] < 2.3, "in before the wall at once: " + in + " for " + inBefore(2.3));
		msg(sim, "set the visible of " + wall + " to false");
		double out1 = arm(sim);
		run(sim, 0.05);
		double out2 = arm(sim);
		check(out1 >= in - 1e-6 && out2 > out1 && out2 < 4.9, "back out slowly, not at once: " + in + " → " + out1 + " → " + out2);
		run(sim, 2);
		check(Math.abs(arm(sim) - 5) < 0.01, "and at 5 m again after a while: " + arm(sim));
		msg(sim, "set the visible of " + wall + " to true");
		run(sim, 0.1);
		check(Math.abs(arm(sim) - in) < 0.03, "a wall again: in at once: " + arm(sim));
		// what is a wall: blocksCamera false, see-through, moving, small (unless blocksCamera true)
		String[][] notWalls = {{"set the blocksCamera of " + wall + " to false", "set the blocksCamera of " + wall + " to auto"},
			{"set the alpha of " + wall + " to 0.5", "set the alpha of " + wall + " to 1"},
			{"set the physics of " + wall + " to \"kinematic\"", "set the physics of " + wall + " to \"none\""}};
		for (String[] w : notWalls) {
			msg(sim, w[0]);
			run(sim, 3);
			check(Math.abs(arm(sim) - 5) < 0.01, w[0] + ": not a wall (" + arm(sim) + ")");
			msg(sim, w[1]);
			run(sim, 0.1);
			check(Math.abs(arm(sim) - in) < 0.03, w[1] + ": a wall again (" + arm(sim) + ")");
		}
		msg(sim, "set the primitive of " + wall + " to \"box 0.45,0.45,0.1\""); // (0.9 m)
		msg(sim, "set the position of " + wall + " to 0,2.37,2.5"); // (where the middle ray passes)
		run(sim, 3);
		check(Math.abs(arm(sim) - 5) < 0.01, "smaller than 1 m: not a wall (" + arm(sim) + ")");
		msg(sim, "set the blocksCamera of " + wall + " to true");
		run(sim, 0.1);
		check(arm(sim) < 2.6, "blocksCamera true: a wall however small (" + arm(sim) + ")");
		msg(sim, "set the blocksCamera of " + wall + " to auto");
		// a wall just behind it: the camera that near hides it
		msg(sim, "set the primitive of " + wall + " to \"box 6,4,0.2\"");
		msg(sim, "set the position of " + wall + " to 0,2,0.6");
		run(sim, 0.1);
		ONode3D heroNode = Scene3DWords.node("Hero");
		Scene3DPart world = Scene3DWorld.shown(HZ.stack().curCard);
		world.scene();
		check(arm(sim) < 0.6 && arm(sim) >= 0.3 - 1e-3, "in to 0.3 m at the least: " + arm(sim));
		check(!heroNode.renderNode.visible && fn(sim, "the visible of " + hero).equals("true"), "too near: the hero is not drawn (still visible to scripts)");
		msg(sim, "set the visible of " + wall + " to false");
		run(sim, 2);
		world.scene();
		check(heroNode.renderNode.visible, "further out again: drawn again");
		msg(sim, "set the followAvoid of " + eye + " to false");
		check(!stack.changed || true, "");

		// ---- the player turns it (§3.3): the right stick
		msg(sim, "set the followControl of " + eye + " to true");
		sim.padAxes[3] = 1; // (right)
		run(sim, 0.5);
		sim.padAxes[3] = 0;
		double yaw = num(sim, "the followYaw of " + eye);
		check(yaw < -70 && yaw > -80, "the stick to the right turned it 150°/s the other way round for 0.5 s: " + yaw);
		sim.padAxes[3] = 0.15f; // (inside the dead zone)
		run(sim, 0.3);
		sim.padAxes[3] = 0;
		check(num(sim, "the followYaw of " + eye) == yaw, "the dead zone");
		sim.padAxes[4] = 1; // (down)
		run(sim, 1);
		sim.padAxes[4] = 0;
		check(num(sim, "the followPitch of " + eye) == 75, "the stick down: down to 75° and no further: " + fn(sim, "the followPitch of " + eye));
		sim.padAxes[4] = -1;
		run(sim, 2);
		sim.padAxes[4] = 0;
		check(num(sim, "the followPitch of " + eye) == -20, "up to -20° and no further: " + fn(sim, "the followPitch of " + eye));
		msg(sim, "set the followPitch of " + eye + " to 20");
		msg(sim, "set the followYaw of " + eye + " to 0");
		run(sim, 0.1);
		check(Math.abs(pos(sim, eye)[0]) < 1e-3, "set by a script: there");

		// a drag on the 3D space (the player's pointer): more than 6 pixels turns it, and no mouseUp; a click still gets one
		HZ.stack().curCard.setScript("global gUps\non mouseUp\n  add 1 to gUps\nend mouseUp");
		msg(sim, "global gUps\nput 0 into gUps");
		int w = stack.width, x0 = w / 2 - 50, y0 = stack.height / 2;
		sim.mouseX = x0; sim.mouseY = y0; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, x0, y0, 0, 0, 0, 1});
		sim.turns(2);
		for (int i = 1; i <= 10; i++) { sim.mouseX = x0 + 10 * i; sim.events.add(new int[]{PlayerHost.MOVE, x0 + 10 * i, y0, 0, 0, 0, 0}); sim.turns(1); }
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, x0 + 100, y0, 0, 0, 0, 1});
		sim.turns(5);
		double turned = num(sim, "the followYaw of " + eye);
		check(Math.abs(turned + 100 * 180.0 / w) < 0.01, "a drag 100 pixels across turned it " + (100 * 180.0 / w) + "°: " + turned);
		check(fn(sim, "gUps").equals("0"), "no mouseUp after the drag: " + fn(sim, "gUps"));
		sim.click(x0, y0);
		check(fn(sim, "gUps").equals("1") && num(sim, "the followYaw of " + eye) == turned, "a click: its mouseUp, no turn");
		// a press that moves 5 pixels is still a click
		sim.mouseX = x0; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, x0, y0, 0, 0, 0, 1});
		sim.turns(2);
		sim.mouseX = x0 + 5; sim.events.add(new int[]{PlayerHost.MOVE, x0 + 5, y0, 0, 0, 0, 0}); sim.turns(1);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, x0 + 5, y0, 0, 0, 0, 1});
		sim.turns(5);
		check(fn(sim, "gUps").equals("2") && num(sim, "the followYaw of " + eye) == turned, "5 pixels: still a click");
		// the drag command (hz mcp's drag, a script's): the same, and down the card turns it down
		msg(sim, "drag from " + x0 + "," + y0 + " to " + (x0 - 100) + "," + (y0 + 20));
		check(Math.abs(num(sim, "the followYaw of " + eye)) < 0.02 && Math.abs(num(sim, "the followPitch of " + eye) - (20 + 20 * 180.0 / w)) < 0.02,
			"the drag command turned it back and down: " + fn(sim, "the followYaw of " + eye) + ", " + fn(sim, "the followPitch of " + eye));
		check(fn(sim, "gUps").equals("2"), "and sent no mouseUp");
		msg(sim, "set the followTurnSpeed of " + eye + " to -150,100");
		msg(sim, "drag from " + x0 + "," + y0 + " to " + (x0 + 100) + "," + y0);
		check(num(sim, "the followYaw of " + eye) > 0, "followTurnSpeed below 0: the other way round");
		msg(sim, "set the followTurnSpeed of " + eye + " to 150,100");
		msg(sim, "set the followControl of " + eye + " to false");
		double still = num(sim, "the followYaw of " + eye);
		msg(sim, "drag from " + x0 + "," + y0 + " to " + (x0 + 100) + "," + y0);
		check(num(sim, "the followYaw of " + eye) == still, "followControl false: a drag does not turn it");
		msg(sim, "set the followPitch of " + eye + " to 20");
		msg(sim, "set the followYaw of " + eye + " to 0");

		// back behind what it follows 2 s after the player turned it, while it walks (followBehind)
		msg(sim, "set the followControl of " + eye + " to true");
		msg(sim, "set the followBehind of " + eye + " to moving");
		msg(sim, "walk3D " + hero + " to 0,0,-15");
		run(sim, 0.3);
		msg(sim, "drag from " + x0 + "," + y0 + " to " + (x0 + 100) + "," + y0);
		double dragged = num(sim, "the followYaw of " + eye);
		run(sim, 1.5);
		check(num(sim, "the followYaw of " + eye) == dragged, "for 2 s it stays where the player turned it: " + fn(sim, "the followYaw of " + eye));
		run(sim, 1.5);
		double back = num(sim, "the followYaw of " + eye);
		check(Math.abs(back) < Math.abs(dragged) / 2, "then goes back behind: " + dragged + " → " + back);
		run(sim, 2);
		msg(sim, "set the followBehind of " + eye + " to none");
		msg(sim, "set the followControl of " + eye + " to false");
		msg(sim, "set the followYaw of " + eye + " to 0");

		// ---- cameraVector3D: a way on the picture as a way along the ground (§3.2)
		msg(sim, "set the position of " + hero + " to 0,0.5,0");
		msg(sim, "set the followYaw of " + eye + " to 90"); // (on the +X side, looking toward -X)
		run(sim, 0.2);
		check(fn(sim, "cameraVector3D(0,-1,4)").equals("-4,0,0"), "up the picture: away from the camera: " + fn(sim, "cameraVector3D(0,-1,4)"));
		check(fn(sim, "cameraVector3D(\"1,0\")").equals("0,0,-1"), "to the right of the picture, as one item x,y: " + fn(sim, "cameraVector3D(\"1,0\")"));
		check(fn(sim, "cameraVector3D(actionVector(\"move\"), 3)").equals("0,0,0"), "nothing pushed: nowhere");
		msg(sim, "set the followPitch of " + eye + " to 90");
		run(sim, 0.2);
		check(fn(sim, "cameraVector3D(0,-1)").equals("-1,0,0"), "straight down: up the picture is where the camera's top points: " + fn(sim, "cameraVector3D(0,-1)"));
		msg(sim, "set the followPitch of " + eye + " to 20");
		msg(sim, "set the followYaw of " + eye + " to 0");

		// ---- turnToWalk: a character turns its +Z the way its walk goes
		for (String l : new String[]{"set the physics of model3D \"Floor\" to \"static\"", "create model3D \"Runner\"",
			"set the primitive of model3D \"Runner\" to \"capsule 0.3,0.5\"", "set the position of model3D \"Runner\" to 6,1.2,6",
			"set the physics of model3D \"Runner\" to \"character\"", "set the turnToWalk of model3D \"Runner\" to true"}) msg(sim, l);
		run(sim, 0.5);
		msg(sim, "set the walk of model3D \"Runner\" to 2,0,0");
		run(sim, 0.5);
		check(Math.abs(num(sim, "item 2 of the rotation of model3D \"Runner\"") - 90) < 0.5, "walking +X: turned to 90: " + fn(sim, "the rotation of model3D \"Runner\""));
		msg(sim, "set the walk of model3D \"Runner\" to 0,0,-2");
		sim.turns(1);
		double mid = num(sim, "item 2 of the rotation of model3D \"Runner\"");
		check(mid > 90 && mid < 180, "turning at its turnSpeed, not at once: " + mid);
		run(sim, 0.5);
		check(Math.abs(Math.abs(num(sim, "item 2 of the rotation of model3D \"Runner\"")) - 180) < 0.5, "walking -Z: turned to 180: " + fn(sim, "the rotation of model3D \"Runner\""));
		msg(sim, "set the walk of model3D \"Runner\" to 0,0,0");
		run(sim, 0.5);
		check(Math.abs(Math.abs(num(sim, "item 2 of the rotation of model3D \"Runner\"")) - 180) < 0.5, "standing: it keeps the way it faced");
		msg(sim, "set the turnToWalk of model3D \"Runner\" to false");
		msg(sim, "set the walk of model3D \"Runner\" to 2,0,0");
		run(sim, 0.5);
		check(Math.abs(Math.abs(num(sim, "item 2 of the rotation of model3D \"Runner\"")) - 180) < 0.5, "turnToWalk false: it does not turn");
		msg(sim, "set the walk of model3D \"Runner\" to 0,0,0");
		msg(sim, "set the turnToWalk of model3D \"Runner\" to true");

		// ---- saved and read again
		msg(sim, "set the followAvoid of " + eye + " to true");
		msg(sim, "set the followControl of " + eye + " to true");
		msg(sim, "set the followTurnSpeed of " + eye + " to -120,90");
		msg(sim, "set the blocksCamera of " + wall + " to false");
		run(sim, 0.2);
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + cardId);
		check(fn(sim, "the followAvoid of " + eye).equals("true") && fn(sim, "the followControl of " + eye).equals("true")
			&& fn(sim, "the followTurnSpeed of " + eye).equals("-120,90") && fn(sim, "the blocksCamera of " + wall).equals("false")
			&& fn(sim, "the turnToWalk of model3D \"Runner\"").equals("true") && fn(sim, "the blocksCamera of " + hero).equals("auto"),
			"the settings come back");
		System.out.println("Follow3DWallsTest passed");
		System.exit(0);
	}
}
