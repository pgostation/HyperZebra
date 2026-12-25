import java.util.ArrayList;
import java.util.List;

/**
 * The cloths and soft bodies of the 3D physics (Soft3D, 3D-BASIC-SPEC-ja.md §14.1): a curtain hangs from its top, a sheet
 * drapes over a ball and lies on the floor, a soft ball keeps its volume (and swells with pressure), the wind blows a flag,
 * a hammock catches a box, pinned points follow the node, the queries see them, the same run gives the same result.
 */
public class Soft3DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static final double[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

	private static Physics3D world() {
		Physics3D w = new Physics3D();
		Physics3D.Body floor = w.add(Physics3D.Shape.box(20, 1, 20), Physics3D.STATIC);
		floor.position = new double[]{0, -0.5, 0};
		return w;
	}
	private static void run(Physics3D w, double seconds) { for (int i = 0; i < Math.round(seconds * 60); i++) w.step(1 / 60.0); }
	private static double[] at(double x, double y, double z) {
		double[] m = IDENTITY.clone(); m[12] = x; m[13] = y; m[14] = z; return m;
	}

	/** a sheet of n×n cells of size, flat in x and (vertical: y, else z), its points and triangles */
	private static Object[] sheet(int n, double size, boolean vertical) {
		double[][] pts = new double[(n + 1) * (n + 1)][];
		for (int i = 0; i <= n; i++) for (int j = 0; j <= n; j++) {
			double u = (i - n / 2.0) * size / n, v = (j - n / 2.0) * size / n;
			pts[i * (n + 1) + j] = vertical ? new double[]{u, v, 0} : new double[]{u, 0, v};
		}
		int[] tris = new int[n * n * 6];
		int t = 0;
		for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
			int a = i * (n + 1) + j, b = a + 1, c = a + n + 1, d = c + 1;
			tris[t++] = a; tris[t++] = b; tris[t++] = d;
			tris[t++] = a; tris[t++] = d; tris[t++] = c;
		}
		return new Object[]{pts, tris};
	}
	/** a ball of radius r: rings × segments, its poles one point each, triangles counter-clockwise from outside */
	private static Object[] ball(double r, int rings, int segs) {
		List<double[]> pts = new ArrayList<>();
		pts.add(new double[]{0, r, 0});
		for (int i = 1; i < rings; i++) {
			double th = Math.PI * i / rings;
			for (int j = 0; j < segs; j++) {
				double ph = 2 * Math.PI * j / segs;
				pts.add(new double[]{r * Math.sin(th) * Math.cos(ph), r * Math.cos(th), r * Math.sin(th) * Math.sin(ph)});
			}
		}
		pts.add(new double[]{0, -r, 0});
		int bottom = pts.size() - 1;
		List<Integer> t = new ArrayList<>();
		for (int j = 0; j < segs; j++) { int a = 1 + j, b = 1 + (j + 1) % segs; t.add(0); t.add(b); t.add(a); }
		for (int i = 0; i < rings - 2; i++) for (int j = 0; j < segs; j++) {
			int a = 1 + i * segs + j, b = 1 + i * segs + (j + 1) % segs, c = a + segs, d = b + segs;
			t.add(a); t.add(b); t.add(d);
			t.add(a); t.add(d); t.add(c);
		}
		for (int j = 0; j < segs; j++) { int a = 1 + (rings - 2) * segs + j, b = 1 + (rings - 2) * segs + (j + 1) % segs; t.add(bottom); t.add(a); t.add(b); }
		int[] tris = new int[t.size()];
		for (int i = 0; i < tris.length; i++) tris[i] = t.get(i);
		return new Object[]{pts.toArray(new double[0][]), tris};
	}
	private static Soft3D cloth(Physics3D w, Object[] mesh, String pinned, double[] pose) {
		double[][] pts = (double[][]) mesh[0];
		double[] world = new double[pts.length * 3];
		int[] map = new int[pts.length];
		for (int i = 0; i < pts.length; i++) { double[] p = Soft3D.transform(pose, pts[i]); System.arraycopy(p, 0, world, 3 * i, 3); map[i] = i; }
		Soft3D s = new Soft3D(pts, (int[]) mesh[1], false, Soft3D.pinnedOf(pinned, world, pts.length, map), pose);
		w.softs.add(s);
		return s;
	}
	private static double[] p(Soft3D s, int i) { return new double[]{s.x[3 * i], s.x[3 * i + 1], s.x[3 * i + 2]}; }
	private static double longestStretch(Soft3D s, double[][] rest) {
		double most = 0;
		for (int t = 0; t + 2 < s.tris.length; t += 3) for (int k = 0; k < 3; k++) {
			int a = s.tris[t + k], b = s.tris[t + (k + 1) % 3];
			double now = Math.sqrt(Physics3D.dist2(p(s, a), p(s, b))), was = Math.sqrt(Physics3D.dist2(rest[a], rest[b]));
			most = Math.max(most, now / was - 1);
		}
		return most;
	}

	public static void main(String[] args) {
		pinning();
		curtain();
		drape();
		softBall();
		wind();
		hammock();
		asking();
		sameAgain();
		clothOnCloth();
		folded();
		net();
		trampoline();
		System.out.println("Soft3DTest ok");
	}

	static void pinning() {
		Object[] m = sheet(4, 1, true);
		double[][] pts = (double[][]) m[0];
		double[] world = new double[pts.length * 3];
		int[] map = new int[pts.length];
		for (int i = 0; i < pts.length; i++) { System.arraycopy(pts[i], 0, world, 3 * i, 3); map[i] = i; }
		int top = 0, corners = 0, topCorners = 0, left = 0;
		boolean[] t = Soft3D.pinnedOf("top", world, pts.length, map), c = Soft3D.pinnedOf("corners", world, pts.length, map),
			tc = Soft3D.pinnedOf("top corners", world, pts.length, map), l = Soft3D.pinnedOf("left, 1", world, pts.length, map);
		for (int i = 0; i < pts.length; i++) { if (t[i]) top++; if (c[i]) corners++; if (tc[i]) topCorners++; if (l[i]) left++; }
		check(top == 5 && corners == 4 && topCorners == 2 && left == 5, "pinned words: top " + top + " corners " + corners + " top corners " + topCorners + " left " + left);
		check(Soft3D.pinnedOf("none", world, pts.length, map)[0] == false && Soft3D.pinnedOf("3", world, pts.length, map)[2], "none and a vertex number");
		check(Soft3D.pinnedTextOk("top corners, 3, left") && !Soft3D.pinnedTextOk("upwards"), "the words it knows");
	}

	static void curtain() {
		// a 1 m curtain of 16×16 cells hanging from its top at 2 m: its bottom hangs below, it hardly stretches
		Physics3D w = world();
		Object[] m = sheet(16, 1, true);
		Soft3D s = cloth(w, m, "top", at(0, 2, 0));
		s.mass = 0.3;
		int topLeft = 16, bottomMiddle = 8 * 17; // (i*(n+1)+j: j = 16 is the top)
		run(w, 3);
		double[] tl = p(s, topLeft), bm = p(s, bottomMiddle);
		check(Math.abs(tl[0] + 0.5) < 1e-9 && Math.abs(tl[1] - 2.5) < 1e-9, "the pinned top stays: " + tl[0] + "," + tl[1]);
		check(bm[1] < 1.6 && bm[1] > 1.4, "the bottom hangs 1 m below the top: " + bm[1]);
		double[][] rest = new double[s.count][];
		for (int i = 0; i < s.count; i++) rest[i] = Soft3D.transform(at(0, 2, 0), ((double[][]) m[0])[i]);
		check(longestStretch(s, rest) < 0.05, "it hardly stretches: " + longestStretch(s, rest));
		// the node moves 1 m to the right: the top goes with it, the rest follows
		for (int k = 1; k <= 30; k++) { s.place(at(k / 30.0, 2, 0)); w.step(1 / 60.0); } // (moved along over half a second)
		run(w, 3);
		check(Math.abs(p(s, topLeft)[0] - 0.5) < 1e-9 && Math.abs(p(s, bottomMiddle)[0] - 1) < 0.3 && p(s, bottomMiddle)[0] > 0.6, "it follows its node (swinging): " + p(s, topLeft)[0] + " " + p(s, bottomMiddle)[0]);
		// stiffness 0.5 stretches more
		Physics3D w2 = world();
		Soft3D loose = cloth(w2, sheet(16, 1, true), "top", at(0, 2, 0));
		loose.mass = 0.3; loose.stiffness = 0.5;
		run(w2, 3);
		check(p(loose, bottomMiddle)[1] < bm[1] - 0.05, "a looser one hangs lower: " + p(loose, bottomMiddle)[1] + " vs " + bm[1]);
	}

	static void drape() {
		// a 2 m sheet dropped over a ball of 0.5 m on the floor: it lies over the ball, nothing of it inside, its rim on the floor
		Physics3D w = world();
		Physics3D.Body ball = w.add(Physics3D.Shape.sphere(0.5), Physics3D.STATIC);
		ball.position = new double[]{0, 0.5, 0};
		Soft3D s = cloth(w, sheet(20, 2, false), "", at(0, 1.3, 0));
		run(w, 4);
		int middle = 10 * 21 + 10, corner = 0;
		double r = s.thickness;
		check(Math.abs(p(s, middle)[1] - (1 + r)) < 0.02, "its middle lies on the ball's top: " + p(s, middle)[1]);
		double inside = 1e30, lowest = 1e30;
		for (int i = 0; i < s.count; i++) {
			inside = Math.min(inside, Math.sqrt(Physics3D.dist2(p(s, i), ball.position)));
			lowest = Math.min(lowest, p(s, i)[1]);
		}
		check(inside > 0.5 + r * 0.5, "none of it inside the ball: " + inside);
		check(lowest > r * 0.5 && p(s, corner)[1] < 0.1, "its rim on the floor, not through it: " + lowest + " corner " + p(s, corner)[1]);
		check(!s.awake || s.normals() != null, "it settles");
		// collide3D: the sheet and the ball
		boolean met = false;
		for (Physics3D.Body[] pair : w.began) if (pair[0] == s.self && pair[1] == ball) met = true;
		check(met, "the touch begins (collide3D)");
	}

	static void softBall() {
		// a soft ball dropped on the floor keeps about its volume and comes to rest on it
		Physics3D w = world();
		Object[] m = ball(0.5, 10, 16);
		double[][] pts = (double[][]) m[0];
		Soft3D s = new Soft3D(pts, (int[]) m[1], true, new boolean[pts.length], at(0, 1.5, 0));
		w.softs.add(s);
		double v0 = s.volume();
		check(Math.abs(v0 - 4 / 3.0 * Math.PI * 0.125) < 0.08, "its volume is a ball's: " + v0);
		run(w, 4);
		double lowest = 1e30, highest = -1e30;
		for (int i = 0; i < s.count; i++) { lowest = Math.min(lowest, p(s, i)[1]); highest = Math.max(highest, p(s, i)[1]); }
		check(Math.abs(s.volume() / v0 - 1) < 0.1, "it keeps its volume: " + s.volume() / v0);
		check(lowest > 0 && lowest < 0.05 && highest > 0.6, "it rests on the floor, still round enough: " + lowest + " to " + highest);
		// pressure 2: it swells
		s.pressure = 2; s.wake();
		run(w, 2);
		check(s.volume() / v0 > 1.6, "pressure 2 swells it: " + s.volume() / v0);
		// a cushion (a ball flattened by its node's scale): a plate dropped on it squashes it some and rests on it, nothing of it through the plate
		w = world();
		double[] flat = at(0, 0.3, 0); flat[5] = 0.4;
		Soft3D cushion = new Soft3D(pts, (int[]) m[1], true, new boolean[pts.length], flat);
		cushion.damping = 1;
		w.softs.add(cushion);
		run(w, 1);
		Physics3D.Body plate = w.add(Physics3D.Shape.box(0.8, 0.1, 0.8), Physics3D.DYNAMIC);
		plate.position = new double[]{0, 0.8, 0};
		plate.mass = 2; plate.update();
		run(w, 3);
		int inside = 0;
		for (int i = 0; i < cushion.count; i++) if (Soft3D.pushOut(plate, p(cushion, i), 1e-4) != null) inside++;
		check(plate.position[1] > 0.2 && plate.position[1] < 0.6 && inside == 0 && Math.abs(plate.position[0]) < 0.3, "a plate rests on the cushion: " + plate.position[1] + " x " + plate.position[0] + ", " + inside + " points inside it");
	}

	static void wind() {
		// a flag pinned at its left side: in still air it hangs; in a wind along +z it flies off to +z
		Physics3D w = world();
		Soft3D still = cloth(w, sheet(10, 1, true), "left", at(0, 2, 0));
		Physics3D w2 = world();
		Soft3D flag = cloth(w2, sheet(10, 1, true), "left", at(0, 2, 0));
		still.mass = flag.mass = 0.1;
		flag.wind = new double[]{0, 0, 8};
		run(w, 3); run(w2, 3);
		int far = 10 * 11 + 5;
		check(Math.abs(p(still, far)[2]) < 0.05, "in still air it hangs flat: " + p(still, far)[2]);
		check(p(flag, far)[2] > 0.2, "the wind blows it: " + p(flag, far)[2]);
	}

	static void hammock() {
		// a hammock pinned at its four corners 1 m up catches a box dropped onto it
		Physics3D w = world();
		Soft3D s = cloth(w, sheet(14, 2, false), "corners", at(0, 1, 0));
		s.mass = 1;
		run(w, 1);
		Physics3D.Body box = w.add(Physics3D.Shape.box(0.4, 0.4, 0.4), Physics3D.DYNAMIC);
		box.position = new double[]{0, 2, 0};
		box.mass = 2; box.update();
		run(w, 4);
		check(box.position[1] > 0.5 && box.position[1] < 1.15 && Math.abs(box.position[0]) < 0.3 && Math.abs(box.velocity[1]) < 0.2,
			"the hammock holds the box above the floor: " + box.position[1] + " x " + box.position[0] + " vy " + box.velocity[1]);
		double sag = 1e30;
		for (int i = 0; i < s.count; i++) sag = Math.min(sag, p(s, i)[1]);
		check(sag < 0.95 && sag > 0.4, "it sags under the box: " + sag);
	}

	static void asking() {
		Physics3D w = world();
		Soft3D s = cloth(w, sheet(8, 2, false), "corners", at(0, 1, 0));
		s.self.owner = "sheet";
		Physics3D.Hit h = w.rayCast(new double[]{0.1, 3, 0.1}, new double[]{0, -5, 0}, null);
		check(h != null && h.body == s.self && Math.abs(h.point[1] - 1) < 1e-6 && h.normal[1] > 0.99, "a ray down meets the sheet: " + (h == null ? "none" : h.point[1]));
		check(w.rayCast(new double[]{0.1, 3, 0.1}, new double[]{0, -5, 0}, null, 2L) == null || w.rayCast(new double[]{0.1, 3, 0.1}, new double[]{0, -5, 0}, null, 2L).body != s.self, "but not for group 2");
		check(w.touching(Physics3D.Shape.sphere(0.2), new double[]{0, 1.1, 0}, null).contains(s.self), "a ball on it touches it");
		check(!w.touching(Physics3D.Shape.sphere(0.2), new double[]{0, 1.5, 0}, null).contains(s.self), "one above it does not");
		h = w.sphereCast(0.1, new double[]{0.3, 3, 0.3}, new double[]{0, -5, 0}, null);
		check(h != null && h.body == s.self && Math.abs((3 - 5 * h.fraction) - 1.12) < 0.03, "a ball moving down stops on it: " + (h == null ? "none" : 3 - 5 * h.fraction));
		s.push(new double[]{0, 2, 0});
		check(s.v[3 * 40 + 1] > 1.5, "push3D lifts it: " + s.v[3 * 40 + 1]);
	}

	static void clothOnCloth() {
		// two sheets dropped one above the other onto a table: the upper lies on the lower, not through it
		Physics3D w = world();
		Physics3D.Body table = w.add(Physics3D.Shape.box(1, 1, 1), Physics3D.STATIC);
		table.position = new double[]{0, 0.5, 0};
		Soft3D lower = cloth(w, sheet(12, 1.6, false), "", at(0, 1.2, 0)), upper = cloth(w, sheet(12, 1.6, false), "", at(0.05, 1.4, 0.05));
		run(w, 3);
		int mid = 6 * 13 + 6;
		double gap = p(upper, mid)[1] - p(lower, mid)[1];
		check(gap > lower.thickness + upper.thickness - 0.01 && gap < 0.08, "the upper sheet lies on the lower one: " + gap);
		boolean met = false;
		for (Physics3D.Body[] pair : w.began) if (pair[0] == upper.self && pair[1] == lower.self) met = true;
		check(met, "they touch (collide3D)");
		// not when their groups do not meet
		Physics3D w2 = world();
		Physics3D.Body t2 = w2.add(Physics3D.Shape.box(1, 1, 1), Physics3D.STATIC);
		t2.position = new double[]{0, 0.5, 0};
		Soft3D a = cloth(w2, sheet(12, 1.6, false), "", at(0, 1.2, 0)), b = cloth(w2, sheet(12, 1.6, false), "", at(0.05, 1.4, 0.05));
		b.groups = 2; b.meets = 2 | 1; a.meets = 1;
		run(w2, 3);
		check(Math.abs(p(b, mid)[1] - p(a, mid)[1]) < 0.01, "groups that do not meet pass: " + (p(b, mid)[1] - p(a, mid)[1]));
	}

	/** a towel folded once: two layers 5 cm apart joined along one edge */
	static Object[] towel(int n, double size, double gap) {
		int row = n + 1;
		double[][] pts = new double[2 * row * row - row][];
		int[][] id = new int[2][row * row];
		int k = 0;
		for (int layer = 0; layer < 2; layer++) for (int i = 0; i <= n; i++) for (int j = 0; j <= n; j++) {
			if (layer == 1 && i == n) { id[1][i * row + j] = id[0][i * row + j]; continue; } // (the fold: shared)
			pts[k] = new double[]{(i - n / 2.0) * size / n, layer * gap, (j - n / 2.0) * size / n};
			id[layer][i * row + j] = k++;
		}
		java.util.List<Integer> t = new java.util.ArrayList<>();
		for (int layer = 0; layer < 2; layer++) for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
			int a = id[layer][i * row + j], b = id[layer][i * row + j + 1], c = id[layer][(i + 1) * row + j], d = id[layer][(i + 1) * row + j + 1];
			if (layer == 0) { t.add(a); t.add(b); t.add(d); t.add(a); t.add(d); t.add(c); }
			else { t.add(a); t.add(d); t.add(b); t.add(a); t.add(c); t.add(d); }
		}
		int[] tris = t.stream().mapToInt(Integer::intValue).toArray();
		return new Object[]{java.util.Arrays.copyOf(pts, k), tris};
	}
	static void folded() {
		// a folded towel dropped on the floor: its upper layer stays on its lower one (a cloth meets itself); without, it falls through
		for (boolean self : new boolean[]{true, false}) {
			Physics3D w = world();
			Object[] m = towel(10, 1, 0.06);
			Soft3D s = cloth(w, m, "", at(0, 0.5, 0));
			s.selfContact = self;
			run(w, 3);
			// the middles of the two layers (i = 5, j = 5)
			int lowerMid = 5 * 11 + 5, upperMid = 11 * 11 + 5 * 11 + 5 - 0;
			double lo = p(s, lowerMid)[1], up = p(s, 121 + 5 * 11 + 5)[1];
			if (self) check(up - lo > 1.5 * s.thickness, "folded, the upper layer lies on the lower: " + (up - lo));
			else check(up - lo < 0.5 * s.thickness, "without meeting itself it falls through: " + (up - lo));
		}
	}

	static void net() {
		// a coarse net (25 cm between its points) pinned at its corners: a small fast ball thrown at it between its points is caught
		Physics3D w = world();
		Soft3D s = cloth(w, sheet(8, 2, false), "corners", at(0, 1.5, 0));
		s.mass = 0.5;
		run(w, 1);
		Physics3D.Body ball = w.add(Physics3D.Shape.sphere(0.06), Physics3D.DYNAMIC);
		ball.position = new double[]{0.125, 3, 0.125};
		ball.mass = 0.2; ball.update();
		ball.velocity = new double[]{0, -15, 0};
		run(w, 1.5);
		check(ball.position[1] > 0.8, "the net catches the ball (it does not slip between its points): " + ball.position[1]);
	}

	static void trampoline() {
		// a pinned sheet with bounce throws back what falls on it; without, it only stops it
		double[] highest = new double[2];
		for (int k = 0; k < 2; k++) {
			Physics3D w = world();
			Soft3D s = cloth(w, sheet(14, 2, false), "corners", at(0, 1, 0));
			s.bounce = k == 0 ? 0 : 0.8;
			run(w, 1);
			Physics3D.Body box = w.add(Physics3D.Shape.box(0.4, 0.4, 0.4), Physics3D.DYNAMIC);
			box.position = new double[]{0, 2.5, 0};
			box.mass = 2; box.update();
			boolean landed = false;
			for (int i = 0; i < 180; i++) {
				w.step(1 / 60.0);
				if (box.velocity[1] > 0.5) landed = true;
				if (landed) highest[k] = Math.max(highest[k], box.position[1]);
			}
		}
		check(highest[0] < 1.3, "without bounce it is not thrown back up: " + highest[0]);
		check(highest[1] > 1.6, "with bounce 0.8 it is thrown back up: " + highest[1]);
	}

	static void sameAgain() {
		double[] first = null;
		for (int k = 0; k < 2; k++) {
			Physics3D w = world();
			Physics3D.Body ball = w.add(Physics3D.Shape.sphere(0.4), Physics3D.DYNAMIC);
			ball.position = new double[]{0.2, 2, 0};
			Soft3D s = cloth(w, sheet(10, 2, false), "corners", at(0, 1, 0));
			run(w, 2);
			double[] got = s.x.clone();
			if (first == null) first = got;
			else for (int i = 0; i < got.length; i++) check(got[i] == first[i], "the same run gives the same cloth");
		}
	}
}
