import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The pairs of bodies a 3D physics step tries (Physics3D.overlappingPairs, sweep and prune along x on the last step's order):
 * exactly the pairs whose boxes overlap, in the order of the bodies, as trying every pair found them - the solver goes through
 * the contacts in that order, so the same scene keeps the same motion. Random piles of balls, boxes and capsules, moved
 * and stepped; boxes touching at an edge, bodies at the same x, a body with NaN in its place (it overlaps every box, as the
 * box test says), bodies added and removed between steps.
 */
public class Physics3DPairsTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** what every pair tried in turn found: i<j, boxes overlapping (no axis apart) */
	private static List<Long> everyPair(Physics3D w) {
		List<Long> out = new ArrayList<>();
		int n = w.bodies.size();
		for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) {
			Physics3D.Body a = w.bodies.get(i), b = w.bodies.get(j);
			boolean apart = false;
			for (int k = 0; k < 3; k++) if (a.hi[k] < b.lo[k] || b.hi[k] < a.lo[k]) apart = true;
			if (!apart) out.add(((long) i << 32) | j);
		}
		return out;
	}

	private static void same(Physics3D w, String when) {
		w.freshenForQueries(); // (the boxes where the bodies are now)
		long[] got = w.overlappingPairs();
		List<Long> want = everyPair(w);
		check(got.length == want.size(), when + ": " + got.length + " pairs, every pair tried finds " + want.size());
		for (int i = 0; i < got.length; i++) check(got[i] == want.get(i), when + ": pair " + i + " is " + Long.toHexString(got[i]) + ", not " + Long.toHexString(want.get(i)));
	}

	private static Physics3D.Body add(Physics3D w, Random r, double spread) {
		int kind = r.nextInt(3);
		Physics3D.Shape s = kind == 0 ? Physics3D.Shape.sphere(0.1 + r.nextDouble() * 0.4)
			: kind == 1 ? Physics3D.Shape.box(0.1 + r.nextDouble(), 0.1 + r.nextDouble(), 0.1 + r.nextDouble())
			: Physics3D.Shape.capsule(0.1 + r.nextDouble() * 0.3, 0.8 + r.nextDouble());
		Physics3D.Body b = w.add(s, r.nextInt(5) == 0 ? Physics3D.STATIC : Physics3D.DYNAMIC);
		b.position = new double[]{(r.nextDouble() - 0.5) * spread, r.nextDouble() * spread * 0.5, (r.nextDouble() - 0.5) * spread};
		double[] q = {r.nextGaussian(), r.nextGaussian(), r.nextGaussian(), r.nextGaussian()};
		double l = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
		for (int k = 0; k < 4; k++) q[k] /= l;
		b.rotation = q;
		b.update();
		return b;
	}

	public static void main(String[] args) {
		// random piles, dense and spread out, stepped a while (the order kept from step to step is sorted again as they move)
		for (int seed = 1; seed <= 12; seed++) {
			Random r = new Random(seed);
			Physics3D w = new Physics3D();
			Physics3D.Body floor = w.add(Physics3D.Shape.box(40, 1, 40), Physics3D.STATIC);
			floor.position = new double[]{0, -0.5, 0};
			int n = 20 + r.nextInt(180);
			double spread = seed % 3 == 0 ? 30 : 6;
			for (int i = 0; i < n; i++) add(w, r, spread);
			same(w, "seed " + seed + " at the start");
			for (int step = 1; step <= 90; step++) {
				w.step(1 / 60.0);
				if (step % 15 == 0) same(w, "seed " + seed + " after " + step + " steps");
				// bodies come and go between steps (the order is of places in the list, which shift)
				if (step == 30) { w.remove(w.bodies.get(1 + r.nextInt(w.bodies.size() - 1))); add(w, r, spread); same(w, "seed " + seed + " after a remove and an add"); }
			}
		}

		// boxes side by side touching at a face, and at the same x: every touch counted, once
		Physics3D w = new Physics3D();
		for (int i = 0; i < 6; i++) {
			Physics3D.Body b = w.add(Physics3D.Shape.box(1, 1, 1), Physics3D.STATIC);
			b.position = new double[]{i, 0, 0};
		}
		for (int i = 0; i < 6; i++) {
			Physics3D.Body b = w.add(Physics3D.Shape.box(1, 1, 1), Physics3D.STATIC);
			b.position = new double[]{2, 0, i * 3};
		}
		same(w, "boxes in rows");

		// a body with NaN in its place: its box overlaps every other (no comparison with NaN is true), as before
		Random r = new Random(99);
		w = new Physics3D();
		for (int i = 0; i < 40; i++) add(w, r, 8);
		w.bodies.get(7).position = new double[]{Double.NaN, 1, 0};
		w.bodies.get(23).position = new double[]{0, Double.NaN, Double.NaN};
		same(w, "two bodies at NaN");
		w.bodies.get(7).position = new double[]{0, 1, 0};
		same(w, "one of them back");

		System.out.println("Physics3DPairsTest: OK");
	}
}
