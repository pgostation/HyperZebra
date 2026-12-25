import java.util.List;

/**
 * The 3D physics engine's later parts (3D-BASIC-SPEC-ja.md §14.1): groups that pass through each other, a mesh as the ground
 * (a valley, flat ground with no bumps between its triangles, one-sided), asking the world (a ray, a moving ball, what is in a
 * place), a ball joint's cone, twist and spin motor, springs, joints that break, and a character that walks, slides along
 * walls, steps up a ledge, stands on a gentle slope and slides off a steep one.
 */
public class Physics3DMoreTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static Physics3D world() {
		Physics3D w = new Physics3D();
		Physics3D.Body floor = w.add(Physics3D.Shape.box(20, 1, 20), Physics3D.STATIC);
		floor.position = new double[]{0, -0.5, 0};
		return w;
	}
	private static Physics3D.Body drop(Physics3D w, Physics3D.Shape s, double x, double y, double z) {
		Physics3D.Body b = w.add(s, Physics3D.DYNAMIC);
		b.position = new double[]{x, y, z};
		return b;
	}
	private static Physics3D.Body wall(Physics3D w, double x, double y, double z, double sx, double sy, double sz) {
		Physics3D.Body b = w.add(Physics3D.Shape.box(sx, sy, sz), Physics3D.STATIC);
		b.position = new double[]{x, y, z};
		return b;
	}
	private static void run(Physics3D w, double seconds) { for (int i = 0; i < Math.round(seconds * 60); i++) w.step(1 / 60.0); }
	private static double[] quat(double[] axis, double degrees) {
		double h = Math.toRadians(degrees) / 2, l = Math.sqrt(axis[0] * axis[0] + axis[1] * axis[1] + axis[2] * axis[2]);
		return new double[]{axis[0] / l * Math.sin(h), axis[1] / l * Math.sin(h), axis[2] / l * Math.sin(h), Math.cos(h)};
	}
	private static Physics3D.Body character(Physics3D w, double x, double y, double z) {
		Physics3D.Body c = w.add(Physics3D.Shape.capsule(0.3, 1.8), Physics3D.DYNAMIC);
		c.character = true; c.mass = 70; c.update();
		c.position = new double[]{x, y, z};
		return c;
	}
	/** a grid mesh of n×n cells of size, its height from a function of x,z */
	private static Physics3D.Shape ground(int n, double size, java.util.function.DoubleBinaryOperator height) {
		double[][] pts = new double[(n + 1) * (n + 1)][];
		for (int i = 0; i <= n; i++) for (int j = 0; j <= n; j++) {
			double x = (i - n / 2.0) * size, z = (j - n / 2.0) * size;
			pts[i * (n + 1) + j] = new double[]{x, height.applyAsDouble(x, z), z};
		}
		int[][] tris = new int[n * n * 2][];
		int t = 0;
		for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
			int a = i * (n + 1) + j, b = a + 1, c = a + n + 1, d = c + 1;
			// counter-clockwise seen from above (+y)
			tris[t++] = new int[]{a, b, d};
			tris[t++] = new int[]{a, d, c};
		}
		return Physics3D.Shape.mesh(pts, tris);
	}

	public static void main(String[] args) {
		groups();
		meshes();
		queries();
		ballJoints();
		springs();
		breaking();
		characters();
		System.out.println("Physics3DMoreTest ok");
	}

	static void groups() {
		// a ghost (group 2, meets only group 2) falls through the floor (group 1); a crate rests on it
		Physics3D w = world();
		Physics3D.Body ghost = drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), 0, 2, 0);
		ghost.groups = 2; ghost.meets = 2;
		Physics3D.Body crate = drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), 2, 2, 0);
		run(w, 2);
		check(ghost.position[1] < -3, "a body in another group falls through the floor: " + ghost.position[1]);
		check(Math.abs(crate.position[1] - 0.25) < 0.02, "the crate rests: " + crate.position[1]);
		// two of a group that does not meet itself pass through each other; the floor still holds them
		w = world();
		Physics3D.Body low = drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), 0, 0.25, 0);
		Physics3D.Body high = drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), 0, 1.5, 0);
		low.groups = high.groups = 4; low.meets = high.meets = 1;
		run(w, 2);
		check(Math.abs(high.position[1] - 0.25) < 0.03 && Math.abs(low.position[1] - 0.25) < 0.03, "they pass through each other onto the floor: " + low.position[1] + " " + high.position[1]);
	}

	static void meshes() {
		// a valley (|x| rising): a ball rolls to the bottom and rests there
		Physics3D w = new Physics3D();
		Physics3D.Body valley = w.add(ground(16, 0.5, (x, z) -> Math.abs(x) * 0.5), Physics3D.STATIC);
		check(valley.shape.kind == Physics3D.Shape.MESH, "a mesh shape");
		Physics3D.Body ball = drop(w, Physics3D.Shape.sphere(0.2), 2, 2, 0.3);
		run(w, 8);
		check(Math.abs(ball.position[0]) < 0.25 && ball.position[1] > 0.15 && ball.position[1] < 0.35, "the ball rolls to the bottom of the valley: " + ball.position[0] + "," + ball.position[1]);
		// flat ground of many triangles: a crate rests at its height, and slides across it without bumping
		w = new Physics3D();
		w.add(ground(16, 0.5, (x, z) -> 0), Physics3D.STATIC);
		Physics3D.Body crate = drop(w, Physics3D.Shape.box(0.4, 0.4, 0.4), -2, 1, 0.1);
		run(w, 2);
		check(Math.abs(crate.position[1] - 0.2) < 0.02, "a crate rests on the mesh: " + crate.position[1]);
		crate.friction = 0.05; crate.wake();
		crate.velocity = new double[]{3, 0, 0};
		double highest = 0;
		for (int i = 0; i < 60; i++) { w.step(1 / 60.0); highest = Math.max(highest, crate.position[1]); }
		check(crate.position[0] > -0.5 && highest < 0.23, "it slides over the triangles' edges without hopping: x " + crate.position[0] + " highest " + highest);
		// a capsule lying on it
		Physics3D.Body pill = drop(w, Physics3D.Shape.capsule(0.15, 0.8), 2, 1, 1);
		pill.rotation = quat(new double[]{0, 0, 1}, 90);
		run(w, 3);
		check(Math.abs(pill.position[1] - 0.15) < 0.03, "a capsule lies on the mesh: " + pill.position[1]);
		// one-sided: a ball thrown up from below passes through
		Physics3D.Body up = drop(w, Physics3D.Shape.sphere(0.1), 3, -1, -3);
		up.velocity = new double[]{0, 8, 0};
		run(w, 0.4);
		check(up.position[1] > 0.5, "a ball from below passes up through the mesh: " + up.position[1]);
	}

	static void queries() {
		Physics3D w = world();
		Physics3D.Body crate = w.add(Physics3D.Shape.box(1, 1, 1), Physics3D.STATIC);
		crate.position = new double[]{3, 0.5, 0};
		Physics3D.Body ball = w.add(Physics3D.Shape.sphere(0.5), Physics3D.STATIC);
		ball.position = new double[]{-3, 0.5, 0};
		Physics3D.Body pill = w.add(Physics3D.Shape.capsule(0.25, 1.5), Physics3D.STATIC);
		pill.position = new double[]{0, 0.75, 3};
		Physics3D.Body mesh = w.add(ground(4, 0.5, (x, z) -> 0), Physics3D.STATIC);
		mesh.position = new double[]{0, 2, -3};
		// a ray down onto the floor
		Physics3D.Hit h = w.rayCast(new double[]{0, 5, 0}, new double[]{0, -10, 0}, null);
		check(h != null && h.body == w.bodies.get(0) && Math.abs(h.point[1]) < 1e-6 && h.normal[1] > 0.999 && Math.abs(h.fraction - 0.5) < 1e-6,
			"a ray down meets the floor's top: " + (h == null ? "none" : h.point[1] + " n " + h.normal[1] + " f " + h.fraction));
		check(w.rayCast(new double[]{0, 5, 0}, new double[]{0, -4, 0}, null) == null, "a ray too short meets nothing");
		h = w.rayCast(new double[]{0, 0.5, 0}, new double[]{10, 0, 0}, null);
		check(h != null && h.body == crate && Math.abs(h.point[0] - 2.5) < 1e-6 && h.normal[0] < -0.999, "sideways onto the crate's face: " + (h == null ? "none" : h.point[0]));
		h = w.rayCast(new double[]{0, 0.5, 0}, new double[]{-10, 0, 0}, null);
		check(h != null && h.body == ball && Math.abs(h.point[0] + 2.5) < 1e-6, "onto the ball: " + (h == null ? "none" : h.point[0]));
		h = w.rayCast(new double[]{0, 1, 0}, new double[]{0, 0, 10}, null);
		check(h != null && h.body == pill && Math.abs(h.point[2] - 2.75) < 1e-6, "onto the capsule's side: " + (h == null ? "none" : h.point[2]));
		h = w.rayCast(new double[]{0, 5, -3}, new double[]{0, -10, 0}, null);
		check(h != null && h.body == mesh && Math.abs(h.point[1] - 2) < 1e-6, "onto the mesh: " + (h == null ? "none" : h.point[1]));
		check(w.rayCast(new double[]{0, 1, -3}, new double[]{0, 10, 0}, null) == null, "not onto the mesh from behind");
		h = w.rayCast(new double[]{3, 0.5, 0}, new double[]{0, 10, 0}, null);
		check(h == null, "a ray starting inside the crate leaves it out");
		h = w.rayCast(new double[]{0, 5, 0}, new double[]{0, -10, 0}, w.bodies.get(0));
		check(h == null, "the body it skips");
		// a ball moving down stops on the floor with its centre its radius up
		h = w.sphereCast(0.5, new double[]{0, 5, 0}, new double[]{0, -10, 0}, null);
		check(h != null && Math.abs(5 - 10 * h.fraction - 0.5) < 0.01 && h.normal[1] > 0.99, "a ball moving down touches the floor: " + (h == null ? "none" : 5 - 10 * h.fraction));
		h = w.sphereCast(0.25, new double[]{0, 0.5, 0}, new double[]{10, 0, 0}, null);
		check(h != null && h.body == crate && Math.abs(10 * h.fraction - 2.25) < 0.01, "a ball moving sideways meets the crate: " + (h == null ? "none" : 10 * h.fraction));
		// what is in a place
		List<Physics3D.Body> in = w.touching(Physics3D.Shape.sphere(0.6), new double[]{3, 1.5, 0}, null);
		check(in.size() == 1 && in.get(0) == crate, "a ball over the crate touches it: " + in.size());
		in = w.touching(Physics3D.Shape.box(10, 0.2, 10), new double[]{0, 0.5, 0}, null);
		check(in.contains(crate) && in.contains(ball) && in.contains(pill) && !in.contains(w.bodies.get(0)), "a slab through them: " + in.size());
		// only some groups: the crate in group 2
		crate.groups = 1L << 1;
		long two = 1L << 1, one = 1L;
		h = w.rayCast(new double[]{0, 0.5, 0}, new double[]{10, 0, 0}, null, one);
		check(h == null, "a ray for group 1 goes through the group-2 crate");
		h = w.rayCast(new double[]{0, 0.5, 0}, new double[]{10, 0, 0}, null, two);
		check(h != null && h.body == crate, "a ray for group 2 meets it");
		h = w.rayCast(new double[]{0, 5, 0}, new double[]{0, -10, 0}, null, two);
		check(h == null, "and not the group-1 floor");
		h = w.sphereCast(0.25, new double[]{0, 0.5, 0}, new double[]{10, 0, 0}, null, one);
		check(h == null, "a ball for group 1 passes the crate (and the floor it starts on)");
		h = w.sphereCast(0.25, new double[]{0, 0.6, 0}, new double[]{10, 0, 0}, null, two);
		check(h != null && h.body == crate, "a ball for group 2 meets the crate");
		in = w.touching(Physics3D.Shape.box(10, 0.2, 10), new double[]{0, 0.5, 0}, null, one);
		check(!in.contains(crate) && in.contains(ball), "a slab for group 1 leaves the crate out: " + in.size());
		in = w.touching(Physics3D.Shape.sphere(0.6), new double[]{3, 1.5, 0}, null, two | one);
		check(in.size() == 1 && in.get(0) == crate, "groups 1 and 2 both");
		crate.groups = 1;
	}

	static void ballJoints() {
		// a rod hanging from a ball joint with a cone of 30 degrees: pushed hard, it leans no more than that
		Physics3D w = world();
		Physics3D.Body rod = drop(w, Physics3D.Shape.box(0.1, 1, 0.1), 0, 3.5, 0);
		Physics3D.Joint j = w.join(Physics3D.BALL, null, rod, new double[]{0, 4, 0}, new double[]{0, -1, 0});
		j.cone = Math.toRadians(30);
		Physics3D.push(rod, new double[]{8, 0, 0}, new double[]{0, 3, 0});
		double most = 0;
		for (int i = 0; i < 180; i++) {
			w.step(1 / 60.0);
			double[] down = Physics3D.rotate(rod.rotation, new double[]{0, -1, 0});
			most = Math.max(most, Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, -down[1])))));
		}
		check(most > 25 && most < 33, "the cone holds it to 30 degrees: " + most);
		// twisting: limited to ±20 degrees round its axis
		w = new Physics3D(); w.gravity = new double[3];
		rod = drop(w, Physics3D.Shape.box(0.3, 1, 0.1), 0, 3.5, 0);
		j = w.join(Physics3D.BALL, null, rod, new double[]{0, 4, 0}, new double[]{0, -1, 0});
		j.setLimits(Math.toRadians(-20), Math.toRadians(20));
		rod.spin = new double[]{0, 3, 0};
		run(w, 1);
		check(Math.abs(Math.toDegrees(j.angle())) < 22 && Math.abs(Math.toDegrees(j.angle())) > 15, "the twist stops at 20 degrees: " + Math.toDegrees(j.angle()));
		// a spin motor turns it at its speed round y
		w = new Physics3D(); w.gravity = new double[3];
		rod = drop(w, Physics3D.Shape.box(0.3, 1, 0.1), 0, 3.5, 0);
		j = w.join(Physics3D.BALL, null, rod, new double[]{0, 4, 0}, new double[]{0, -1, 0});
		j.setSpinMotor(new double[]{0, Math.PI, 0}, 100);
		run(w, 1);
		check(Math.abs(rod.spin[1] - Math.PI) < 0.05 && j.drives(), "the spin motor holds π rad/s: " + rod.spin[1]);
	}

	static void springs() {
		// a door on a springy hinge, pushed open, swings back to closed
		Physics3D w = new Physics3D(); w.gravity = new double[3];
		Physics3D.Body door = drop(w, Physics3D.Shape.box(1, 2, 0.05), 0.5, 1, 0);
		Physics3D.Joint j = w.join(Physics3D.HINGE, null, door, new double[]{0, 1, 0}, new double[]{0, 1, 0});
		j.setSpring(1, 0.7);
		door.spin = new double[]{0, 4, 0};
		run(w, 0.3);
		double open = Math.toDegrees(j.angle());
		run(w, 4);
		check(open > 5 && Math.abs(Math.toDegrees(j.angle())) < 3, "the spring closes the door: " + open + " → " + Math.toDegrees(j.angle()));
		// a weight on a springy slider (vertical) sags and bobs, then settles a little lower
		w = new Physics3D();
		Physics3D.Body weight = drop(w, Physics3D.Shape.box(0.3, 0.3, 0.3), 0, 3, 0);
		j = w.join(Physics3D.SLIDER, null, weight, new double[]{0, 3, 0}, new double[]{0, 1, 0});
		j.setSpring(2, 0.5);
		run(w, 4);
		double sag = 3 - weight.position[1]; // k = m(2π·2)² ≈ 158 N/m: 9.81/158 ≈ 0.062 m
		check(Math.abs(sag - 0.062) < 0.01, "a sprung weight sags by g/k: " + sag);
		// a springy weld bends under a weight and stays joined
		w = new Physics3D();
		Physics3D.Body arm = drop(w, Physics3D.Shape.box(1, 0.1, 0.1), 0.5, 2, 0);
		j = w.join(Physics3D.FIXED, null, arm, new double[]{0, 2, 0}, null);
		j.setSpring(3, 1);
		run(w, 3);
		double[] along = Physics3D.rotate(arm.rotation, new double[]{1, 0, 0});
		check(along[1] < -0.005 && along[1] > -0.3 && Math.abs(arm.position[0] - 0.5) < 0.05, "the springy weld bends a little: " + along[1]);
	}

	static void breaking() {
		// a 1 kg crate on a weld that breaks above 5 N: it falls; one that holds 50 N holds it
		Physics3D w = world();
		Physics3D.Body weak = drop(w, Physics3D.Shape.box(0.3, 0.3, 0.3), 0, 3, 0);
		Physics3D.Joint jw = w.join(Physics3D.FIXED, null, weak, new double[]{0, 3.2, 0}, null);
		jw.breakForce = 5;
		Physics3D.Body strong = drop(w, Physics3D.Shape.box(0.3, 0.3, 0.3), 2, 3, 0);
		Physics3D.Joint js = w.join(Physics3D.FIXED, null, strong, new double[]{2, 3.2, 0}, null);
		js.breakForce = 50;
		run(w, 2);
		check(w.broken.contains(jw) && !w.joints.contains(jw) && weak.position[1] < 0.5, "the weak weld breaks and the crate falls: " + weak.position[1]);
		check(w.joints.contains(js) && Math.abs(strong.position[1] - 3) < 0.05, "the strong one holds: " + strong.position[1]);
	}

	static void characters() {
		// walking on flat ground: 2 m/s for a second, upright, on the ground
		Physics3D w = world();
		Physics3D.Body c = character(w, 0, 0.9, 0);
		run(w, 1);
		check(c.grounded && Math.abs(c.position[1] - 0.9) < 0.03, "a character stands on the floor: " + c.position[1]);
		c.walk = new double[]{2, 0, 0};
		run(w, 1);
		check(c.position[0] > 1.6 && c.position[0] < 2.1, "it walks 2 m/s: " + c.position[0]);
		double[] up = Physics3D.rotate(c.rotation, new double[]{0, 1, 0});
		check(up[1] > 0.999, "it stays upright");
		c.walk = new double[3];
		run(w, 0.5);
		double stop = c.position[0];
		run(w, 0.5);
		check(Math.abs(c.position[0] - stop) < 0.02, "it stops when it stops walking");
		// into a wall: it stops at the wall; walking slantwise, it slides along it
		w = world();
		wall(w, 2, 1, 0, 0.2, 2, 10);
		c = character(w, 0, 0.9, 0);
		c.walk = new double[]{2, 0, 0};
		run(w, 2);
		check(c.position[0] > 1.55 && c.position[0] < 1.65, "it stops against the wall: " + c.position[0]);
		c.walk = new double[]{2, 0, 2};
		run(w, 1);
		check(c.position[2] > 1.5 && c.position[0] < 1.65, "slantwise it slides along the wall: " + c.position[0] + "," + c.position[2]);
		// a 0.2 m ledge it steps onto; a 0.6 m block it does not
		w = world();
		wall(w, 3, 0.1, 0, 2, 0.2, 2);
		wall(w, 3, 0.3, 4, 2, 0.6, 2);
		c = character(w, 0, 0.9, 0);
		Physics3D.Body c2 = character(w, 0, 0.9, 4);
		c.walk = new double[]{2, 0, 0};
		c2.walk = new double[]{2, 0, 0};
		run(w, 2);
		check(c.position[0] > 2.5 && c.position[1] > 1.05, "it steps up onto a low ledge: " + c.position[0] + "," + c.position[1]);
		check(c2.position[0] < 1.8, "but not onto a high block: " + c2.position[0]);
		// a 30-degree slope: it stands; a 60-degree one: it slides down
		w = new Physics3D();
		Physics3D.Body gentle = wall(w, 0, 0, 0, 10, 0.5, 4);
		gentle.rotation = quat(new double[]{0, 0, 1}, 30);
		Physics3D.Body steep = wall(w, 0, 0, 8, 10, 0.5, 4);
		steep.rotation = quat(new double[]{0, 0, 1}, 60);
		c = character(w, 0, 1.6, 0);
		c2 = character(w, 0, 1.8, 8);
		run(w, 1);
		double x0 = c.position[0], x2 = c2.position[0];
		run(w, 1);
		check(Math.abs(c.position[0] - x0) < 0.03 && c.grounded, "it stands on a gentle slope: " + x0 + " → " + c.position[0]);
		check(c2.position[0] < x2 - 0.3 || c2.position[1] < 0, "it slides off a steep one: " + x2 + " → " + c2.position[0]);
		// a heavy ball rolled into a standing character does not shove it; the character walking into a box pushes the box
		w = world();
		c = character(w, 0, 0.9, 0);
		run(w, 0.5);
		Physics3D.Body boulder = drop(w, Physics3D.Shape.sphere(0.5), -3, 0.5, 0);
		boulder.mass = 500; boulder.update();
		boulder.velocity = new double[]{6, 0, 0};
		run(w, 1.5);
		check(Math.abs(c.position[0]) < 0.02 && Math.abs(c.position[2]) < 0.02, "a rolling boulder does not shove it: " + c.position[0] + "," + c.position[2]);
		check(boulder.position[0] < -0.75, "the boulder stops at it: " + boulder.position[0]);
		Physics3D.Body crate = drop(w, Physics3D.Shape.box(0.8, 0.8, 0.8), 1.5, 0.4, 0);
		run(w, 0.5);
		c.walk = new double[]{1.5, 0, 0};
		run(w, 2);
		check(crate.position[0] > 2.6 && c.position[0] > 2, "walking, it pushes a box along: " + c.position[0] + " box " + crate.position[0]);
		// standing on a dynamic box still weighs on it (and it stands)
		w = world();
		Physics3D.Body block = drop(w, Physics3D.Shape.box(1, 1, 1), 0, 0.5, 0);
		block.mass = 20; block.update();
		c = character(w, 0, 1.95, 0);
		run(w, 1.5);
		check(c.grounded && Math.abs(c.position[1] - 1.9) < 0.05, "it stands on a box: " + c.position[1]);
	}
}
