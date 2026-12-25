/**
 * The sums of a camera that follows (FOLLOW-CAMERA-3D-SPEC-ja.md §4.1, §10), alone: the same movement followed at 20, 30, 60,
 * 120 and 144 steps a second takes the same path (less than 1 mm from a step of 1/2400 s), with the lag, the look ahead and
 * behind it; where the camera is and its turn from the distance and the angles; it turns behind the near way; the bounds
 * (open sides too), the deadzone and the look ahead; walking straight at the camera does not swing it round; the first step
 * and a jump put it there at once; another target and following again lag from where it is.
 */
public class FollowView3DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static boolean near(double a, double b, double d) { return Math.abs(a - b) <= d; }

	/** walks, stops, turns back, runs, goes round a corner (as in a game): where it is at t */
	static double[] walker(double t) {
		double v = 2.2;
		if (t < 2) return new double[]{v * t, 0, 0};
		if (t < 3) return new double[]{2 * v, 0, 0};
		if (t < 5) return new double[]{2 * v - (t - 3) * v, 0.1 * (t - 3), 0};
		if (t < 6) return new double[]{(t - 5) * 2 * v, 0.2, 0};
		return new double[]{2 * v, 0.2, (t - 6) * 2 * v};
	}
	/** the way it faces: turning as it goes (a car on a bend), round and back */
	static double bodyYaw(double t) { return FollowView3D.wrap(t < 3 ? 90 + 40 * t : t < 5 ? 210 - 70 * (t - 3) : 70 + 120 * (t - 5)); }

	/** follows the walker for 7 s at hz steps a second: the look point and the camera's place at each whole 1/20 s */
	static double[][] follow(int hz, double lag, double ahead, int behind) {
		FollowView3D v = new FollowView3D();
		v.lagSide = lag; v.lagUp = lag; v.lookAhead = ahead; v.behind = behind; v.turnLag = 0.9;
		int n = 7 * hz;
		double[][] out = new double[141][];
		for (int i = 0; i <= n; i++) {
			double t = i / (double) hz;
			v.step(1.0 / hz, walker(t), bodyYaw(t));
			double k = t * 20;
			if (Math.abs(k - Math.rint(k)) < 1e-9) {
				double[] p = v.position();
				out[(int) Math.rint(k)] = new double[]{v.look[0], v.look[1], v.look[2], p[0], p[1], p[2], v.heading};
			}
		}
		return out;
	}

	public static void main(String[] args) {
		// ---- the same path at any rate (the lag is the exact answer for a goal moving in a line)
		for (double lag : new double[]{0.9, 0.96}) for (double ahead : new double[]{0, 0.3}) {
			double[][] ref = follow(2400, lag, ahead, FollowView3D.NONE);
			for (int hz : new int[]{20, 30, 60, 120, 144}) {
				double[][] got = follow(hz, lag, ahead, FollowView3D.NONE);
				double worst = 0;
				for (int i = 0; i < ref.length; i++) {
					if (got[i] == null) continue; // (144 Hz has no step at some 1/20 s)
					for (int a = 0; a < 6; a++) worst = Math.max(worst, Math.abs(got[i][a] - ref[i][a]));
				}
				check(worst < 0.001, "lag " + lag + ", look ahead " + ahead + ": " + hz + " Hz is " + worst + " m from the fine steps");
			}
		}
		// ---- the camera from the distance and the angles: 5 m, 20° down, from +Z; turned to look down at it
		FollowView3D v = new FollowView3D();
		v.lagSide = 0; v.lagUp = 0;
		v.step(0, new double[]{1, 0, 2}, 0);
		double[] p = v.position(), r = v.rotation();
		check(near(v.look[0], 1, 1e-9) && near(v.look[1], 1, 1e-9) && near(v.look[2], 2, 1e-9), "it looks 1 m over what it follows (followOffset 0,1,0)");
		check(near(p[0], 1, 1e-9) && near(p[1], 1 + 5 * Math.sin(Math.toRadians(20)), 1e-9) && near(p[2], 2 + 5 * Math.cos(Math.toRadians(20)), 1e-9), "5 m back on the +Z side, 20° up");
		check(near(r[0], -20, 1e-9) && near(r[1], 0, 1e-9) && r[2] == 0, "turned 20° down");
		v.yaw = 90; v.pitch = 90; v.step(0.1, new double[]{1, 0, 2}, 0);
		p = v.position();
		check(near(p[0], 1, 1e-9) && near(p[1], 6, 1e-9) && near(p[2], 2, 1e-9) && near(v.rotation()[0], -90, 1e-9), "followPitch 90: straight down from over it");
		v.pitch = 0; v.step(0.1, new double[]{1, 0, 2}, 0);
		p = v.position();
		check(near(p[0], 6, 1e-9) && near(p[1], 1, 1e-9) && near(p[2], 2, 1e-9), "followYaw 90: from the right (+X)");
		// the offset as the camera sees it: right, up, away
		v = new FollowView3D(); v.lagSide = 0; v.lagUp = 0; v.yaw = 90; v.offset = new double[]{1, 2, 3};
		v.step(0, new double[]{0, 0, 0}, 0);
		check(near(v.look[0], -3, 1e-9) && near(v.look[1], 2, 1e-9) && near(v.look[2], -1, 1e-9), "followOffset right, up, away as a camera on the +X side sees it");

		// ---- the first step and a jump: at once
		v = new FollowView3D(); v.lagSide = 0.96; v.lagUp = 0.96;
		v.step(0.016, new double[]{10, 0, 0}, 0);
		check(near(v.look[0], 10, 1e-9), "the first step: there at once");
		v.step(0.016, new double[]{10.5, 0, 0}, 0);
		check(v.look[0] > 10 && v.look[0] < 10.5, "a small move: it lags");
		v.step(0.016, new double[]{30, 0, 0}, 0);
		check(near(v.look[0], 30, 1e-9), "further than twice the distance in a step: there at once");
		// another target: from where it looks, lagging
		v.retarget(new double[]{34, 0, 0});
		v.step(0.016, new double[]{34, 0, 0}, 0);
		check(v.look[0] > 30 && v.look[0] < 31, "another target: it lags there (" + v.look[0] + ")");
		for (int i = 0; i < 600; i++) v.step(1 / 60.0, new double[]{34, 0, 0}, 0);
		check(near(v.look[0], 34, 1e-4) && v.settled(), "and comes to rest there");
		// following again from a camera put elsewhere: the camera stays where it is, then goes back
		v.resume(new double[]{40, 3, 8}, 0, new double[]{34, 0, 0});
		check(near(v.position()[0], 40, 1e-9) && near(v.position()[1], 3, 1e-9) && near(v.position()[2], 8, 1e-9), "following again: the camera where it was put");
		v.step(1 / 60.0, new double[]{34, 0, 0}, 0);
		check(v.position()[0] < 40 && v.position()[0] > 39, "then lagging back");

		// ---- the bounds (an empty item: open that way) and the deadzone
		v = new FollowView3D(); v.lagSide = 0; v.lagUp = 0; v.offset = new double[]{0, 0, 0};
		v.bounds = new double[]{-3, Double.NaN, -1, 3, Double.NaN, 1};
		v.step(0, new double[]{8, 5, -4}, 0);
		check(near(v.look[0], 3, 1e-9) && near(v.look[1], 5, 1e-9) && near(v.look[2], -1, 1e-9), "kept in the bounds, open up and down");
		v.bounds = new double[]{3, Double.NaN, Double.NaN, -3, Double.NaN, Double.NaN};
		v.step(0.1, new double[]{-8, 0, 0}, 0);
		check(near(v.look[0], -3, 1e-9), "the edges either way round");
		v = new FollowView3D(); v.lagSide = 0; v.lagUp = 0; v.offset = new double[]{0, 0, 0}; v.deadzone = 1;
		v.step(0, new double[]{0, 0, 0}, 0);
		v.step(0.1, new double[]{0.8, 0, 0}, 0);
		check(near(v.look[0], 0, 1e-9), "inside the deadzone the camera does not move");
		v.step(0.1, new double[]{1.5, 0, 0}, 0);
		check(near(v.look[0], 0.5, 1e-9), "past it, it moves by what is past");
		v.step(0.1, new double[]{1.5, 0.7, 0}, 0);
		check(near(v.look[1], 0.7, 1e-9), "the deadzone is across the ground only");
		// the look ahead: speed × seconds, along the way it goes
		v = new FollowView3D(); v.lagSide = 0; v.lagUp = 0; v.offset = new double[]{0, 0, 0}; v.lookAhead = 0.5;
		for (int i = 0; i <= 600; i++) v.step(1 / 60.0, new double[]{4 * i / 60.0, 0, 0}, 90);
		check(near(v.look[0] - 40, 2, 1e-3), "4 m/s with followLookAhead 0.5: 2 m ahead (" + (v.look[0] - 40) + ")");
		for (int i = 0; i < 600; i++) v.step(1 / 60.0, new double[]{40, 0, 0}, 90);
		check(near(v.look[0], 40, 1e-3), "stopped: no longer ahead");

		// ---- behind it: the near way round, slower toward the camera
		v = new FollowView3D(); v.lagSide = 0; v.lagUp = 0; v.behind = FollowView3D.FRONT; v.turnLag = 0.5;
		v.step(0, new double[]{0, 0, 0}, 170);
		check(near(v.heading, 170, 1e-9) && near(v.cameraYaw(), -10, 1e-9), "behind what faces 170°: the camera at -10°");
		v.step(1 / 60.0, new double[]{0, 0, 0}, -170);
		check(v.heading > 170 || v.heading < -170, "from 170° to -170° the near way (" + v.heading + ")");
		v = new FollowView3D(); v.lagSide = 0; v.lagUp = 0; v.behind = FollowView3D.MOVING;
		v.step(0, new double[]{0, 0, 0}, 0); // (not moved yet: its body's way, +Z)
		check(near(v.cameraYaw(), 180, 1e-9) || near(v.cameraYaw(), -180, 1e-9), "not moved yet: behind its body (+Z ahead)");
		for (int i = 1; i <= 120; i++) v.step(1 / 60.0, new double[]{0, 0, 3 * i / 60.0}, 0);
		check(near(v.heading, 0, 0.01), "walking +Z: the camera stays behind");
		double was = v.heading;
		for (int i = 1; i <= 60; i++) v.step(1 / 60.0, new double[]{0, 0, 6 - 3 * i / 60.0}, 0);
		check(near(v.heading, was, 0.01), "walking straight at the camera: it does not swing round");
		for (int i = 1; i <= 240; i++) v.step(1 / 60.0, new double[]{3 * i / 60.0, 0, 3}, 0);
		check(near(v.heading, 90, 0.5), "walking +X: it goes round behind (" + v.heading + ")");
		double[] stood = {v.heading};
		for (int i = 0; i < 60; i++) v.step(1 / 60.0, new double[]{12, 0, 3}, -90);
		check(near(v.heading, stood[0], 0.01), "stopped: the way it last went");
		// behind it, the same at any rate too
		double[][] ref = follow(2400, 0.9, 0, FollowView3D.FRONT);
		for (int hz : new int[]{30, 60, 144}) {
			double[][] got = follow(hz, 0.9, 0, FollowView3D.FRONT);
			double worst = 0;
			for (int i = 0; i < ref.length; i++) if (got[i] != null) worst = Math.max(worst, Math.abs(FollowView3D.wrap(got[i][6] - ref[i][6])));
			check(worst < 0.5, "behind it at " + hz + " Hz: within 0.5° of the fine steps (" + worst + ")");
		}
		// lag 0: no lag at all
		check(FollowView3D.lagged(3, 1, 2, FollowView3D.rate(0), 0.5) == 2, "followLag 0: at the goal");
		// ---- walls (followAvoid, §4.2): in at once, out by 5% of what is left each 1/60 s whatever the rate, 0.3 m at the least
		for (int hz : new int[]{30, 60, 144}) {
			FollowView3D w = new FollowView3D();
			w.step(0, new double[]{0, 0, 0}, 0);
			w.wall(2, 1.0 / hz);
			check(Math.abs(w.armNow() - 2) < 1e-12, "a wall: in at once");
			for (int i = 0; i < hz; i++) w.wall(5, 1.0 / hz);
			double want = 5 - 3 * Math.pow(0.95, 60);
			check(Math.abs(w.armNow() - want) < 1e-9, hz + " Hz: back out after 1 s the same: " + w.armNow() + " for " + want);
			check(!w.settled(), "going back out: not at rest");
		}
		FollowView3D w = new FollowView3D();
		w.step(0, new double[]{0, 0, 0}, 0);
		w.wall(0.05, 1 / 60.0);
		check(Math.abs(w.armNow() - FollowView3D.ARM_MIN) < 1e-12, "never nearer than 0.3 m: " + w.armNow());
		w.wall(5, 1 / 60.0);
		for (int i = 0; i < 600; i++) w.wall(9, 1 / 60.0);
		check(Math.abs(w.armNow() - 5) < 1e-6 && w.settled(), "out to followDistance and no further");
		w.distance = 8;
		w.wall(9, 1 / 60.0);
		check(Math.abs(w.armNow() - 8) < 1e-12, "held by no wall: followDistance made longer (a tween) is not slowed: " + w.armNow());
		double[] at = w.position(), look = w.look;
		double dx = at[0] - look[0], dy = at[1] - look[1], dz = at[2] - look[2];
		check(Math.abs(Math.sqrt(dx * dx + dy * dy + dz * dz) - 8) < 1e-9, "the camera on the line from the point it looks at");
		w.noWall();
		check(w.armNow() == 8, "followAvoid off: followDistance");

		// ---- the player turns it (followControl): behind it only slowly, only walking away (not across), not just after a turn
		{
			FollowView3D sv = new FollowView3D();
			sv.behind = FollowView3D.MOVING;
			sv.steered = true;
			sv.targetWalks = true;
			double[] go = {0, 0, 0};
			sv.step(0, go, 180); // (facing -Z: the camera on +Z)
			double start = sv.heading;
			for (int i = 0; i < 60; i++) { go[0] += 3 / 60.0; sv.step(1 / 60.0, go.clone(), 90); }
			check(Math.abs(FollowView3D.wrap(sv.heading - start)) < 1e-9,
				"walking across the picture: it does not swing round (" + sv.heading + ")");
			double way = 150, rad = Math.toRadians(way);
			for (int i = 0; i < 36; i++) { go[0] += 3 / 60.0 * Math.sin(rad); go[2] += 3 / 60.0 * Math.cos(rad); sv.step(1 / 60.0, go.clone(), way); }
			double left = Math.abs(FollowView3D.wrap(way - sv.heading));
			check(left > 14 && left < 16.5, "walking 30° off away from it: half way round in 0.6 s, not at once (" + left + "° left)");
			sv.turnHeld = true;
			double h = sv.heading;
			for (int i = 0; i < 30; i++) { go[0] += 3 / 60.0 * Math.sin(rad); go[2] += 3 / 60.0 * Math.cos(rad); sv.step(1 / 60.0, go.clone(), way); }
			check(sv.heading == h, "just after the player turned it: not at all");
			sv.turnHeld = false;
			sv.targetWalks = false;
			sv.step(1 / 60.0, go.clone(), way);
			check(sv.heading == h, "standing: not at all");
			sv.steered = false;
			sv.targetWalks = true;
			for (int i = 0; i < 30; i++) { go[0] += 3 / 60.0 * Math.sin(rad); go[2] += 3 / 60.0 * Math.cos(rad); sv.step(1 / 60.0, go.clone(), way); }
			double want = Math.abs(FollowView3D.wrap(way - h)) * Math.pow(0.96, 30);
			check(Math.abs(Math.abs(FollowView3D.wrap(way - sv.heading)) - want) < 0.05, "not steered: by followTurnLag as before (" + sv.heading + ", " + want + "° left)");
		}

		// several it follows (§3.6): the distance goes out to what shows them all by followLag, the same at any rate of pictures
		{
			double[] got = new double[4];
			int[] rates = {30, 60, 144, 2400};
			for (int ri = 0; ri < rates.length; ri++) {
				FollowView3D g = new FollowView3D();
				g.lagSide = g.lagUp = 0.9;
				g.spread = 5;
				g.step(0, new double[]{0, 0, 0}, 0);
				int steps = (int) Math.round(1.5 * rates[ri]);
				for (int i = 1; i <= steps; i++) {
					double t = i / (double) rates[ri];
					g.spread = 5 + 7 * Math.min(1, t); // (they go apart for a second: the goal from 5 m to 12 m)
					g.step(1.0 / rates[ri], new double[]{0, 0, 0}, 0);
				}
				got[ri] = g.distanceNow();
			}
			for (int ri = 0; ri < 3; ri++) check(Math.abs(got[ri] - got[3]) < 1e-3, "the distance at " + rates[ri] + " Hz as at 2400 Hz: " + got[ri] + " " + got[3]);
			check(got[3] > 11 && got[3] < 12, "by its lag, nearly there half a second after: " + got[3]);
			FollowView3D one = new FollowView3D();
			one.step(0, new double[]{0, 0, 0}, 0);
			one.step(1 / 60.0, new double[]{0, 0, 0}, 0);
			check(one.distanceNow() == 5 && Math.abs(one.position()[2] - 5 * Math.cos(Math.toRadians(20))) < 1e-9, "one only: followDistance as before");
		}

		System.out.println("FollowView3DTest passed");
	}
}
