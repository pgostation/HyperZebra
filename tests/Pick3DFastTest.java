import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Hit tests made cheaper (Pick3D's bounding-sphere shortcut, Scene3DPart's pickable lookup and its last hit kept): the same
 * nearest hits as testing every triangle of every node, for random rays through boxes, spheres and planes turned, scaled
 * (unevenly, mirrored) and moved; and in a scene, the kept hit follows a node moved, made not pickable, hidden, deleted.
 */
public class Pick3DFastTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** The nearest hit distance among all triangles of the nodes, in world space (no hierarchy, no shortcut) */
	private static float brute(Render3DScene s, Pick3D.Ray r, Render3DScene.Node[] which) {
		float best = Float.MAX_VALUE;
		for (Render3DScene.Node n : s.nodes) {
			float[] m = n.world, p = n.mesh.positions;
			int[] ix = n.mesh.indices;
			for (int t = 0; t < ix.length / 3; t++) {
				float[][] v = new float[3][];
				for (int k = 0; k < 3; k++) v[k] = Math3D.transformPoint(m, p[ix[t * 3 + k] * 3], p[ix[t * 3 + k] * 3 + 1], p[ix[t * 3 + k] * 3 + 2]);
				float e1x = v[1][0] - v[0][0], e1y = v[1][1] - v[0][1], e1z = v[1][2] - v[0][2], e2x = v[2][0] - v[0][0], e2y = v[2][1] - v[0][1], e2z = v[2][2] - v[0][2];
				float px = r.dy * e2z - r.dz * e2y, py = r.dz * e2x - r.dx * e2z, pz = r.dx * e2y - r.dy * e2x;
				float det = e1x * px + e1y * py + e1z * pz;
				if (Math.abs(det) < 1e-12f) continue;
				float inv = 1 / det, sx = r.ox - v[0][0], sy = r.oy - v[0][1], sz = r.oz - v[0][2];
				float u = (sx * px + sy * py + sz * pz) * inv;
				if (u < 0 || u > 1) continue;
				float qx = sy * e1z - sz * e1y, qy = sz * e1x - sx * e1z, qz = sx * e1y - sy * e1x;
				float w = (r.dx * qx + r.dy * qy + r.dz * qz) * inv;
				if (w < 0 || u + w > 1) continue;
				float d = (e2x * qx + e2y * qy + e2z * qz) * inv;
				if (d > 0 && d < best) { best = d; which[0] = n; }
			}
		}
		return best;
	}

	private static void rays() {
		java.util.Random rnd = new java.util.Random(7);
		Render3DScene s = new Render3DScene();
		Render3DScene.Mesh[] meshes = {Primitives3D.box(0.5f, 0.3f, 0.8f), Primitives3D.sphere(0.6f, 12, 8), Primitives3D.plane(1, 0.5f, 1, 1), Primitives3D.box(0.05f, 2f, 0.05f)};
		for (int i = 0; i < 60; i++) {
			Render3DScene.Node n = new Render3DScene.Node();
			n.mesh = meshes[i % meshes.length];
			float sx = 0.2f + rnd.nextFloat() * 3, sy = 0.2f + rnd.nextFloat() * 3, sz = (rnd.nextBoolean() ? -1 : 1) * (0.2f + rnd.nextFloat() * 3);
			n.world = Math3D.trs(new float[]{rnd.nextFloat() * 20 - 10, rnd.nextFloat() * 20 - 10, rnd.nextFloat() * 20 - 10},
				Math3D.quatFromEuler(rnd.nextFloat() * 360, rnd.nextFloat() * 360, rnd.nextFloat() * 360), new float[]{sx, sy, sz});
			s.nodes.add(n);
		}
		int hits = 0;
		for (int k = 0; k < 4000; k++) {
			Pick3D.Ray r = new Pick3D.Ray(rnd.nextFloat() * 30 - 15, rnd.nextFloat() * 30 - 15, rnd.nextFloat() * 30 - 15,
				rnd.nextFloat() * 2 - 1, rnd.nextFloat() * 2 - 1, rnd.nextFloat() * 2 - 1);
			Render3DScene.Node[] which = {null};
			float want = brute(s, r, which);
			Pick3D.Hit h = Pick3D.cast(s, r, null);
			if (want == Float.MAX_VALUE) { check(h == null, "ray " + k + ": nothing there, yet a hit at " + (h == null ? 0 : h.distance)); continue; }
			hits++;
			check(h != null, "ray " + k + ": missed what is at " + want);
			check(Math.abs(h.distance - want) <= 1e-3f * Math.max(1, want), "ray " + k + ": hit at " + h.distance + ", nearest is " + want);
		}
		check(hits > 300, "enough rays hit something: " + hits);
		System.out.println("rays: " + hits + " of 4000 hit, all as every triangle tested");
	}

	/** A posed mesh (an animated model's: its vertices written in place, then moved()) keeps its tree, the boxes measured
	 *  again: the same nearest hits as every triangle, pose after pose, and nothing hit where it was before */
	private static void posed() {
		java.util.Random rnd = new java.util.Random(11);
		Render3DScene s = new Render3DScene();
		Render3DScene.Node n = new Render3DScene.Node();
		Render3DScene.Mesh rest = Primitives3D.sphere(0.8f, 24, 16);
		n.mesh = rest.posable();
		n.world = Math3D.trs(new float[]{0, 0, 0}, Math3D.quatFromEuler(0, 30, 0), new float[]{1, 1, 1});
		s.nodes.add(n);
		check(Pick3D.cast(s, new Pick3D.Ray(0, 0, 5, 0, 0, -1), null) != null, "the sphere at rest is hit");
		Pick3D.Bvh first = Pick3D.bvh(n.mesh);
		int hits = 0;
		for (int pose = 1; pose <= 12; pose++) {
			// a pose: the upper half swung aside and stretched, more each time (as an arm or a body leaning)
			float[] p = n.mesh.positions, r = rest.positions;
			for (int i = 0; i < p.length; i += 3) {
				float up = Math.max(0, r[i + 1]);
				p[i] = r[i] + up * pose * 0.35f;
				p[i + 1] = r[i + 1] * (1 + up * pose * 0.1f);
				p[i + 2] = r[i + 2] - up * pose * 0.2f;
			}
			n.mesh.moved();
			for (int k = 0; k < 400; k++) {
				// (aimed round where the posed sphere is: its top half goes off to +x and up as the poses grow)
				Pick3D.Ray ray = new Pick3D.Ray(-1.2f + rnd.nextFloat() * (2.4f + pose * 0.3f), -1.2f + rnd.nextFloat() * (2.4f + pose * 0.1f), 6,
					rnd.nextFloat() * 0.2f - 0.1f, rnd.nextFloat() * 0.2f - 0.1f, -1);
				Render3DScene.Node[] which = {null};
				float want = brute(s, ray, which);
				Pick3D.Hit h = Pick3D.cast(s, ray, null);
				if (want == Float.MAX_VALUE) { check(h == null, "pose " + pose + " ray " + k + ": nothing there, yet a hit at " + (h == null ? 0 : h.distance)); continue; }
				hits++;
				check(h != null, "pose " + pose + " ray " + k + ": missed what is at " + want);
				check(Math.abs(h.distance - want) <= 1e-3f * Math.max(1, want), "pose " + pose + " ray " + k + ": hit at " + h.distance + ", nearest is " + want);
			}
		}
		check(Pick3D.bvh(n.mesh) == first, "the tree is kept from pose to pose (its boxes measured again)");
		check(hits > 600, "enough rays hit the posed mesh: " + hits);
		System.out.println("posed: " + hits + " hits over 12 poses, all as every triangle tested, one tree");
	}

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression);
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}

	private static void scene() throws Exception {
		Path root = Files.createTempDirectory("hz-pick3d"), folder = root.resolve("Pick.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "set the rect of scene3D \"Stage\" to 0,0,200,200");
		msg(sim, "set the position of camera3D \"Camera\" to 0,0,5");
		msg(sim, "lookAt camera3D \"Camera\" toward 0,0,0");
		msg(sim, "create model3D \"Front\"");
		msg(sim, "set the primitive of model3D \"Front\" to \"box 1,1,1\"");
		msg(sim, "set the position of model3D \"Front\" to 0,0,1");
		msg(sim, "create model3D \"Back\"");
		msg(sim, "set the primitive of model3D \"Back\" to \"box 3,3,1\"");
		msg(sim, "set the position of model3D \"Back\" to 0,0,-2");
		OShape stage = null;
		for (OShape s : HZ.stack().curCard.shapeList) if (s.scene3d != null) stage = s;
		Scene3DPart p = stage.scene3d;
		String front = fn(sim, "the id of model3D \"Front\""), back = fn(sim, "the id of model3D \"Back\"");
		java.util.function.Supplier<String> at = () -> {
			ONode3D n = p.nodeOf(p.hit(100.5, 100.5));
			return n == null ? "none" : Integer.toString(n.id);
		};
		check(at.get().equals(front), "the front box first: " + at.get());
		check(at.get().equals(front), "asked again: the same");
		msg(sim, "set the pickable of model3D \"Front\" to false");
		check(at.get().equals(back), "front not pickable: the back one: " + at.get());
		msg(sim, "set the pickable of model3D \"Front\" to true");
		check(at.get().equals(front), "pickable again");
		msg(sim, "set the position of model3D \"Front\" to 4,0,1");
		check(at.get().equals(back), "front moved aside: " + at.get());
		msg(sim, "set the position of model3D \"Front\" to 0,0,1");
		check(at.get().equals(front), "moved back");
		msg(sim, "hide model3D \"Front\"");
		check(at.get().equals(back), "front hidden: " + at.get());
		msg(sim, "show model3D \"Front\"");
		check(at.get().equals(front), "shown again");
		msg(sim, "set the position of camera3D \"Camera\" to 0,0,-5");
		msg(sim, "lookAt camera3D \"Camera\" toward 0,0,0");
		check(at.get().equals(back), "seen from behind: the back box is nearer: " + at.get());
		msg(sim, "delete model3D \"Back\"");
		check(at.get().equals(front), "back deleted: " + at.get());
		msg(sim, "delete model3D \"Front\"");
		check(at.get().equals("none"), "nothing left: " + at.get());
		System.out.println("scene: kept hits follow the scene");
	}

	/** The kept hit-test trees do not keep their meshes (a tree holding the mesh kept its key alive: every model's
	 *  triangles stayed in memory after it was gone, card after card) */
	private static void treesLetMeshesGo() throws Exception {
		java.lang.ref.WeakReference<float[]> gone = castOnce(); // (in a method of its own: no local of this frame holds it)
		for (int i = 0; i < 50 && gone.get() != null; i++) { System.gc(); Thread.sleep(20); }
		check(gone.get() == null, "the mesh is let go once no node has it");
		System.out.println("trees: meshes let go");
	}

	private static java.lang.ref.WeakReference<float[]> castOnce() {
		Render3DScene s = new Render3DScene();
		Render3DScene.Node n = new Render3DScene.Node();
		n.mesh = Primitives3D.sphere(1, 24, 16);
		n.world = Math3D.trs(new float[]{0, 0, 0}, Math3D.quatFromEuler(0, 0, 0), new float[]{1, 1, 1});
		s.nodes.add(n);
		check(Pick3D.cast(s, new Pick3D.Ray(0, 0, 5, 0, 0, -1), null) != null, "the sphere is hit");
		check(Pick3D.bvh(n.mesh) != null, "a tree kept for it");
		return new java.lang.ref.WeakReference<>(n.mesh.positions);
	}

	/** The node's mesh set again and again by another thread while rays are cast (a figure with an outline: each frame its
	 *  plain mesh, then the one with the outline, twice the triangles, both posed): no ray runs past the end of either */
	private static void swapped() throws Exception {
		Render3DScene s = new Render3DScene();
		Render3DScene.Node n = new Render3DScene.Node();
		Render3DScene.Mesh small = Primitives3D.sphere(0.8f, 12, 8).posable(), big = Primitives3D.sphere(0.8f, 48, 32).posable();
		n.mesh = big;
		n.world = Math3D.trs(new float[]{0, 0, 0}, Math3D.quatFromEuler(0, 0, 0), new float[]{1, 1, 1});
		s.nodes.add(n);
		java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
		Thread t = new Thread(() -> {
			while (!stop.get()) { n.mesh = small; small.moved(); Thread.onSpinWait(); n.mesh = big; big.moved(); }
		});
		t.setDaemon(true); t.start();
		int hits = 0;
		try {
			long end = System.nanoTime() + 1_500_000_000L;
			while (System.nanoTime() < end) { if (Pick3D.cast(s, new Pick3D.Ray(0.1f, 0.1f, 5, 0, 0, -1), null) != null) hits++; }
		} finally { stop.set(true); t.join(); }
		check(hits > 1000, "rays hit while the mesh was swapped: " + hits);
		System.out.println("swapped: " + hits + " hits while the mesh was set by another thread");
	}

	public static void main(String[] args) throws Exception {
		treesLetMeshesGo();
		rays();
		posed();
		swapped();
		scene();
		System.out.println("Pick3DFastTest ok");
		System.exit(0);
	}
}
