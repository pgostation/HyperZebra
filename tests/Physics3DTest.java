import java.util.ArrayList;
import java.util.List;

/**
 * HyperZebra's own 3D physics engine (Physics3D, 3D-BASIC-SPEC-ja.md §14.3) on its own: things fall onto a floor and rest at
 * the right height, a stack of crates stands, a ball bounces, a gem (a hull of six points) and a lying capsule come to rest,
 * still groups sleep, touches begin and end, and the same run gives the same numbers.
 */
public class Physics3DTest {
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
	private static void run(Physics3D w, double seconds) { for (int i = 0; i < Math.round(seconds * 60); i++) w.step(1 / 60.0); }
	/** how far the body's up axis leans from the world's, in degrees */
	private static double lean(Physics3D.Body b) {
		double[] up = Physics3D.rotate(b.rotation, new double[]{0, 1, 0});
		return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, Math.abs(up[1])))));
	}

	public static void main(String[] args) {
		// a box falls and rests on the floor (its centre half its height up)
		Physics3D w = world();
		Physics3D.Body box = drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), 0, 3, 0);
		run(w, 3);
		check(Math.abs(box.position[1] - 0.25) < 0.02, "a box rests on the floor: y " + box.position[1]);
		check(lean(box) < 1, "and stays upright: " + lean(box));
		check(!box.awake, "and sleeps");

		// three crates stacked stand for ten seconds
		w = world();
		List<Physics3D.Body> stack = new ArrayList<>();
		for (int i = 0; i < 3; i++) stack.add(drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), 0, 0.25 + i * 0.5, 0));
		run(w, 10);
		for (int i = 0; i < 3; i++) {
			Physics3D.Body b = stack.get(i);
			check(Math.abs(b.position[1] - (0.25 + i * 0.5)) < 0.03 && Math.abs(b.position[0]) < 0.02 && Math.abs(b.position[2]) < 0.02,
				"crate " + (i + 1) + " stays in the stack: " + b.position[0] + "," + b.position[1] + "," + b.position[2]);
		}

		// a pyramid of six crates (rows of 3, 2, 1) stands
		w = world();
		List<Physics3D.Body> pyramid = new ArrayList<>();
		for (int row = 0; row < 3; row++)
			for (int c = 0; c < 3 - row; c++) pyramid.add(drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), (c - (2 - row) / 2.0) * 0.52, 0.25 + row * 0.5, 0));
		run(w, 10);
		Physics3D.Body top = pyramid.get(pyramid.size() - 1);
		check(Math.abs(top.position[1] - 1.25) < 0.05, "the pyramid's top crate stays up: " + top.position[1]);

		// a sphere rests; a bouncy ball bounces back up
		w = world();
		Physics3D.Body ball = drop(w, Physics3D.Shape.sphere(0.5), 0, 2, 0);
		run(w, 4);
		check(Math.abs(ball.position[1] - 0.5) < 0.02, "a ball rests: y " + ball.position[1]);
		w = world();
		Physics3D.Body bouncy = drop(w, Physics3D.Shape.sphere(0.25), 0, 3, 0);
		bouncy.bounce = 0.8;
		double highest = 0; boolean landed = false;
		for (int i = 0; i < 180; i++) {
			w.step(1 / 60.0);
			if (bouncy.position[1] < 0.3) landed = true;
			if (landed) highest = Math.max(highest, bouncy.position[1]);
		}
		check(highest > 1.2, "a ball with bounce 0.8 comes back up: " + highest);

		// a gem (six points) and a capsule lying down come to rest
		w = world();
		List<double[]> gemPoints = new ArrayList<>();
		for (double[] p : new double[][]{{0, 0.7, 0}, {0, -0.7, 0}, {0.5, 0, 0}, {-0.5, 0, 0}, {0, 0, 0.5}, {0, 0, -0.5}}) gemPoints.add(p);
		Physics3D.Shape gem = Physics3D.Shape.hull(gemPoints);
		check(gem != null && gem.faces.length == 8, "the gem's hull has 8 faces: " + (gem == null ? "none" : gem.faces.length));
		Physics3D.Body g = drop(w, gem, 0, 2, 0);
		g.spin = new double[]{0.3, 0, 0.2};
		Physics3D.Body cap = drop(w, Physics3D.Shape.capsule(0.2, 1.2), 2, 1, 0);
		cap.rotation = new double[]{0, 0, Math.sin(Math.PI / 4), Math.cos(Math.PI / 4)}; // lying along x
		run(w, 8);
		check(g.position[1] > 0.2 && g.position[1] < 0.75 && len(g.velocity) < 0.05, "the gem rests on the floor: y " + g.position[1]);
		check(Math.abs(cap.position[1] - 0.2) < 0.03, "the capsule lies on the floor: y " + cap.position[1]);

		// touches begin and end
		w = world();
		Physics3D.Body faller = drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), 0, 1, 0);
		boolean began = false;
		for (int i = 0; i < 120 && !began; i++) { w.step(1 / 60.0); for (Physics3D.Body[] p : w.began) if (p[0] == faller || p[1] == faller) began = true; }
		check(began, "the box began touching the floor");
		w.began.clear();
		faller.velocity = new double[]{0, 6, 0}; faller.wake();
		boolean ended = false;
		for (int i = 0; i < 30 && !ended; i++) { w.step(1 / 60.0); for (Physics3D.Body[] p : w.ended) if (p[0] == faller || p[1] == faller) ended = true; }
		check(ended, "and stopped when thrown up");

		// a force holds a box up against gravity; a torque spins one
		w = world();
		Physics3D.Body held = drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), 0, 2, 0);
		held.force = new double[]{0, 9.81 * held.mass, 0};
		run(w, 2);
		check(Math.abs(held.position[1] - 2) < 0.01, "a force as strong as gravity holds it: y " + held.position[1]);
		held.force = new double[3];
		held.torque = new double[]{0, 0.5, 0};
		run(w, 0.5);
		check(Math.abs(held.spin[1]) > 1, "a torque spins it: " + held.spin[1]);

		// a body of two parts (a slab and a ball above it) rests on its slab
		w = world();
		Physics3D.Body two = w.add(null, Physics3D.DYNAMIC);
		two.parts = new ArrayList<>(List.of(new Physics3D.Part(Physics3D.Shape.box(1, 0.2, 1), new double[3]),
			new Physics3D.Part(Physics3D.Shape.sphere(0.2), new double[]{0, 0.4, 0})));
		two.update();
		two.position = new double[]{0, 2, 0};
		run(w, 4);
		check(Math.abs(two.position[1] - 0.1) < 0.03, "the slab of a two-part body lies on the floor: " + two.position[1]);
		check(lean(two) < 3, "and it stands upright: " + lean(two));

		// a fast small ball does not pass through a thin wall
		w = world();
		Physics3D.Body wall = w.add(Physics3D.Shape.box(2, 0.02, 2), Physics3D.STATIC);
		wall.position = new double[]{0, 1, 0};
		Physics3D.Body bullet = drop(w, Physics3D.Shape.sphere(0.05), 0, 3, 0);
		bullet.velocity = new double[]{0, -80, 0};
		run(w, 0.5);
		check(bullet.position[1] > 1, "a ball at 80 m/s stops on a 2 cm wall: y " + bullet.position[1]);

		// joints: a pendulum keeps its length; a hinged door turns about its axis only; fixed pairs fall together
		w = world();
		Physics3D.Body bob = drop(w, Physics3D.Shape.sphere(0.1), 1, 3, 0);
		w.join(Physics3D.BALL, null, bob, new double[]{0, 3, 0}, null);
		double lowest = 3;
		for (int i = 0; i < 120; i++) { w.step(1 / 60.0); lowest = Math.min(lowest, bob.position[1]); }
		double reach = Math.sqrt(bob.position[0] * bob.position[0] + Math.pow(bob.position[1] - 3, 2) + bob.position[2] * bob.position[2]);
		check(Math.abs(reach - 1) < 0.05, "a pendulum keeps its length: " + reach);
		check(lowest < 2.2, "and swings down: " + lowest);

		w = world();
		w.gravity = new double[3];
		Physics3D.Body door = drop(w, Physics3D.Shape.box(1, 2, 0.1), 0.5, 1, 0);
		w.join(Physics3D.HINGE, null, door, new double[]{0, 1, 0}, new double[]{0, 1, 0});
		Physics3D.push(door, new double[]{0, 0, 2}, new double[]{1, 1, 0});
		run(w, 1);
		double r = Math.hypot(door.position[0], door.position[2]);
		check(Math.abs(r - 0.5) < 0.03 && Math.abs(door.position[1] - 1) < 0.03, "a hinged door turns round its hinge: r " + r + " y " + door.position[1]);
		check(Math.abs(door.position[2]) > 0.1, "it turned: z " + door.position[2]);
		check(lean(door) < 2, "about its upright axis only: " + lean(door));

		w = world();
		Physics3D.Body left = drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), -0.25, 2, 0), right = drop(w, Physics3D.Shape.box(0.5, 0.5, 0.5), 0.25, 2, 0);
		w.join(Physics3D.FIXED, left, right, new double[]{0, 2, 0}, null);
		run(w, 3);
		double gap = Math.hypot(right.position[0] - left.position[0], right.position[1] - left.position[1]);
		check(Math.abs(gap - 0.5) < 0.03 && Math.abs(left.position[1] - 0.25) < 0.05, "fixed boxes fall and land together: gap " + gap + " y " + left.position[1]);

		// a slider moves along its axis only; a distance chain hangs
		w = world();
		Physics3D.Body car = drop(w, Physics3D.Shape.box(0.4, 0.2, 0.2), 0, 2, 0);
		w.join(Physics3D.SLIDER, null, car, new double[]{0, 2, 0}, new double[]{1, 0, 0});
		car.velocity = new double[]{1, 0, 0};
		run(w, 1);
		check(Math.abs(car.position[1] - 2) < 0.02 && car.position[0] > 0.5, "a slider does not fall and runs along x: " + car.position[0] + "," + car.position[1]);
		w = world();
		Physics3D.Body link1 = drop(w, Physics3D.Shape.sphere(0.1), 0.5, 3, 0), link2 = drop(w, Physics3D.Shape.sphere(0.1), 1, 3, 0);
		w.join(Physics3D.DISTANCE, null, link1, new double[]{0, 3, 0}, null);
		w.join(Physics3D.DISTANCE, link1, link2, link1.position.clone(), null);
		run(w, 3);
		double l1 = Math.sqrt(Physics3D.dist2(link1.position, new double[]{0, 3, 0})), l2 = Math.sqrt(Physics3D.dist2(link1.position, link2.position));
		check(Math.abs(l1 - 0.5) < 0.05 && Math.abs(l2 - 0.5) < 0.05, "a chain of two keeps its links: " + l1 + ", " + l2);

		// limits and motors: a door stops at 45 degrees; a motor turns a wheel; a slider stops at its end and is driven; a rope
		w = world();
		w.gravity = new double[3];
		Physics3D.Body gate = drop(w, Physics3D.Shape.box(1, 2, 0.1), 0.5, 1, 0);
		Physics3D.Joint hinge = w.join(Physics3D.HINGE, null, gate, new double[]{0, 1, 0}, new double[]{0, 1, 0});
		hinge.setLimits(0, Math.toRadians(45));
		Physics3D.push(gate, new double[]{0, 0, -6}, new double[]{1, 1, 0});
		double widest = 0;
		for (int i = 0; i < 120; i++) { w.step(1 / 60.0); widest = Math.max(widest, Math.abs(Math.toDegrees(hinge.angle()))); }
		check(widest > 30 && widest < 49, "a hinge limited to 45 degrees stops there: " + widest);

		w = world();
		w.gravity = new double[3];
		Physics3D.Body wheel = drop(w, Physics3D.Shape.capsule(0.5, 1), 0, 1, 0);
		Physics3D.Joint axle = w.join(Physics3D.HINGE, null, wheel, new double[]{0, 1, 0}, new double[]{0, 1, 0});
		axle.setMotor(Math.PI, 100);
		run(w, 1);
		check(Math.abs(wheel.spin[1] - Math.PI) < 0.05, "a motor turns it at its speed: " + wheel.spin[1]);
		axle.setMotor(Math.PI, 0.001);
		wheel.spin = new double[]{0, 0, 0};
		run(w, 1);
		check(Math.abs(wheel.spin[1]) < 0.1, "but no faster than its torque allows: " + wheel.spin[1]);

		w = world();
		Physics3D.Body cart = drop(w, Physics3D.Shape.box(0.4, 0.2, 0.2), 0, 2, 0);
		Physics3D.Joint rail = w.join(Physics3D.SLIDER, null, cart, new double[]{0, 2, 0}, new double[]{1, 0, 0});
		rail.setLimits(-0.5, 0.5);
		cart.velocity = new double[]{2, 0, 0};
		run(w, 1);
		check(cart.position[0] < 0.56 && cart.position[0] > 0.4, "a slider stops at its end: " + cart.position[0]);
		rail.clearLimits();
		rail.setMotor(-1, 100);
		run(w, 1);
		check(cart.position[0] < 0 && Math.abs(cart.velocity[0] + 1) < 0.05, "a slider's motor drives it back: " + cart.position[0] + " at " + cart.velocity[0]);

		w = world();
		Physics3D.Body weight = drop(w, Physics3D.Shape.sphere(0.1), 0, 2.5, 0);
		Physics3D.Joint rope = w.join(Physics3D.DISTANCE, null, weight, new double[]{0, 3, 0}, null);
		rope.setLimits(0, 1);
		run(w, 0.15);
		check(weight.position[1] < 2.45 && weight.position[1] > 2, "a rope lets it fall while slack: " + weight.position[1]);
		run(w, 2);
		check(Math.abs(weight.position[1] - 2) < 0.05, "and holds it a rope's length down: " + weight.position[1]);

		// the same run gives the same numbers
		check(scatter() .equals(scatter()), "the same run twice gives the same result");
		System.out.println("Physics3DTest ok");
	}

	private static String scatter() {
		Physics3D w = world();
		List<Physics3D.Body> bs = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			Physics3D.Shape s = i % 3 == 0 ? Physics3D.Shape.sphere(0.3) : i % 3 == 1 ? Physics3D.Shape.box(0.4, 0.4, 0.4) : Physics3D.Shape.capsule(0.15, 0.6);
			Physics3D.Body b = drop(w, s, (i % 5) * 0.3 - 0.6, 1 + i * 0.4, (i % 4) * 0.25 - 0.4);
			b.spin = new double[]{(i % 3) - 1, 0.5, ((i + 1) % 3) - 1};
			bs.add(b);
		}
		run(w, 5);
		StringBuilder sb = new StringBuilder();
		for (Physics3D.Body b : bs) sb.append(b.position[0]).append(',').append(b.position[1]).append(';');
		return sb.toString();
	}
	private static double len(double[] v) { return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); }
}
