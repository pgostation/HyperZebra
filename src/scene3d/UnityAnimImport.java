import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Unity animation clips (.anim, Generic: transform curves; ENGINE-ASSETS-SPEC-ja.md §2, F4) added to the model they move.
 * The clips are the ones an Animator's controller (.controller, its states' and blend trees' motions) or a legacy Animation
 * component names. Each clip's position, rotation (quaternion or Euler) and scale curves are evaluated as Unity does
 * (Hermite between keys, a step for an infinite slope) and sampled at 30 frames a second, the values turned from Unity's
 * mirrored view of the file back into the file's own axes (x the other way; the rotation's y and z), and added to the
 * model's .glb as glTF clips, their channels on the nodes whose name paths the curves give. Curves of the animated object
 * itself (the empty path), of other components and of names the model does not have are counted in the report.
 */
final class UnityAnimImport {
	private UnityAnimImport() {}

	static final float FPS = 30;

	/** The .anim files a controller (by its guid) uses: its states' motions and their blend trees' */
	static List<String> clipsOfController(EngineAssetImport.Run run, String guid) {
		List<String> out = new ArrayList<>();
		String path = guid == null ? null : run.pkg.guids.get(guid);
		if (path == null) return out;
		run.usedByScenes.add(path);
		String text = run.pkg.text(path);
		if (text == null) return out;
		Set<String> found = new LinkedHashSet<>();
		try { for (UnityYaml.Document d : UnityYaml.documents(text)) collectMotions(d.body, found, run, 0); } catch (IllegalArgumentException e) { return out; }
		out.addAll(found);
		return out;
	}
	@SuppressWarnings("unchecked")
	private static void collectMotions(Object v, Set<String> into, EngineAssetImport.Run run, int depth) {
		if (depth > 32) return;
		if (v instanceof Map<?, ?> m) {
			for (Map.Entry<?, ?> e : m.entrySet()) {
				if (e.getKey().equals("m_Motion") || e.getKey().equals("m_Animation")) {
					String g = UnityYaml.text(e.getValue(), "guid");
					String p = g == null ? null : run.pkg.guids.get(g);
					if (p != null && p.toLowerCase(java.util.Locale.ROOT).endsWith(".anim")) into.add(p);
				}
				collectMotions(e.getValue(), into, run, depth + 1);
			}
		} else if (v instanceof List<?> l) for (Object o : l) collectMotions(o, into, run, depth + 1);
	}
	/** The clips a legacy Animation component lists */
	static List<String> clipsOfAnimation(EngineAssetImport.Run run, Map<String,Object> body) {
		Set<String> found = new LinkedHashSet<>();
		collectMotions(body, found, run, 0);
		Object list = body.get("m_Animations");
		if (list instanceof List<?> l) for (Object o : l) { String g = UnityYaml.text(o, "guid"); String p = g == null ? null : run.pkg.guids.get(g); if (p != null) found.add(p); }
		return new ArrayList<>(found);
	}

	/** The clips added to the model node's .glb (a new asset); the number of curves left out */
	static void apply(EngineAssetImport.Run run, EngineAssetImport.Choice c, ONode3D model, List<String> clips) throws IOException {
		if (clips.isEmpty()) return;
		if (model == null || model.asset == null || model.asset.isEmpty()) {
			run.rep.notes.add(International.t("{0}: {1} clips left: they move nodes that are not one model", c.entry.path, String.valueOf(clips.size())));
			return;
		}
		byte[] glb = Scene3DAssets.bytes(run.st, model.asset);
		if (glb == null) return;
		GlbAnimations.Glb g = GlbAnimations.read(glb);
		List<String> paths = g.paths();
		List<String> have = g.clipNames();
		int added = 0, leftCurves = 0;
		for (String p : clips) {
			run.usedByScenes.add(p);
			EngineAssetImport.Choice cv = run.coverFor(c, p);
			if (AssetLicenses.classOf(cv.license).equals(AssetLicenses.NOT_TAKEN)) { run.rep.left.add(p + " — " + International.t("its licence keeps it out of an open stack: {0}", cv.license)); continue; }
			String text = run.pkg.text(p);
			if (text == null) continue;
			List<UnityYaml.Document> docs;
			try { docs = UnityYaml.documents(text); } catch (IllegalArgumentException e) { run.rep.left.add(p + " — " + e.getMessage()); continue; }
			for (UnityYaml.Document d : docs) {
				if (!d.type.equals("AnimationClip")) continue;
				String name = String.valueOf(d.body.getOrDefault("m_Name", TileMaps.stem(p)));
				if (have.contains(name)) continue;
				int[] left = {0};
				GlbAnimations.Clip clip = clip(name, d.body, g, paths, left);
				leftCurves += left[0];
				if (clip.channels.isEmpty()) { run.rep.notes.add(International.t("{0}: no curve of clip {1} moves the model", p, name)); continue; }
				g.add(clip);
				have.add(name);
				added++;
			}
		}
		if (added == 0) return;
		String asset = Scene3DAssets.store(run.st, g.write());
		AssetLedger l = AssetLedger.of(run.st, true);
		String oldRef = AssetLedger.ref3d(model.asset);
		boolean shared = false;
		for (ONode3D o : run.world.nodes) if (o != model && model.asset.equals(o.asset)) shared = true;
		for (AssetLedger.Row r : new ArrayList<>(l.rows)) if (r.ref.equals(oldRef)) {
			if (!shared) { r.ref = AssetLedger.ref3d(asset); continue; } // (the file without the clips is used by nothing else)
			AssetLedger.Row n = r.copy();
			n.ref = AssetLedger.ref3d(asset);
			l.put(n, r.text == 0 ? null : l.texts.get(r.text));
		}
		model.asset = asset;
		model.changed();
		run.rep.taken.add(c.entry.path + " → " + International.t("{0} clips on model3D \"{1}\"", String.valueOf(added), model.name));
		if (leftCurves > 0) run.rep.notes.add(International.t("{0}: {1} curves left (the object itself, other components or names the model does not have)", c.entry.path, String.valueOf(leftCurves)));
	}

	/** One AnimationClip's transform curves as glTF channels on the glb's nodes */
	static GlbAnimations.Clip clip(String name, Map<String,Object> body, GlbAnimations.Glb g, List<String> paths, int[] left) {
		GlbAnimations.Clip clip = new GlbAnimations.Clip(name);
		String[][] kinds = {{"m_PositionCurves", "translation"}, {"m_RotationCurves", "rotation"}, {"m_EulerCurves", "euler"}, {"m_ScaleCurves", "scale"}};
		for (String[] k : kinds) {
			Object list = body.get(k[0]);
			if (!(list instanceof List<?> l)) continue;
			for (Object o : l) {
				String path = UnityYaml.text(o, "path");
				if (path == null) path = "";
				int node = g.node(path, paths);
				Object keys = UnityYaml.get(o, "curve", "m_Curve");
				if (node < 0 || !(keys instanceof List<?> kl) || kl.isEmpty()) { left[0]++; continue; }
				boolean euler = k[1].equals("euler"), rot = k[1].equals("rotation");
				int comps = rot ? 4 : 3;
				List<double[]> times = new ArrayList<>();
				for (Object key : kl) times.add(new double[]{UnityPrefabImport.d(UnityYaml.get(key, "time"), 0)});
				double end = 0;
				for (double[] t : times) end = Math.max(end, t[0]);
				int frames = Math.max(1, (int) Math.ceil(end * FPS - 1e-6)) + 1;
				float[] ts = new float[frames], vs = new float[frames * (euler ? 4 : comps)];
				String[] axes = {"x", "y", "z", "w"};
				float[] prev = null;
				for (int f = 0; f < frames; f++) {
					double t = Math.min(end, f / (double) FPS);
					ts[f] = (float) t;
					double[] v = new double[comps];
					for (int a = 0; a < comps; a++) v[a] = eval((List<?>) kl, axes[a], t);
					float[] out;
					if (euler) {
						double[] q = eulerZXY(v[0], v[1], v[2]);
						out = new float[]{(float) q[0], (float) -q[1], (float) -q[2], (float) q[3]};
					} else if (rot) {
						double len = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2] + v[3] * v[3]);
						if (len < 1e-9) len = 1;
						out = new float[]{(float) (v[0] / len), (float) (-v[1] / len), (float) (-v[2] / len), (float) (v[3] / len)};
					} else if (k[1].equals("translation")) out = new float[]{(float) -v[0], (float) v[1], (float) v[2]};
					else out = new float[]{(float) v[0], (float) v[1], (float) v[2]};
					// the shorter way round from one sample to the next
					if (out.length == 4 && prev != null && out[0] * prev[0] + out[1] * prev[1] + out[2] * prev[2] + out[3] * prev[3] < 0) for (int a = 0; a < 4; a++) out[a] = -out[a];
					System.arraycopy(out, 0, vs, f * out.length, out.length);
					prev = out;
				}
				clip.channels.add(new GlbAnimations.Channel(node, euler ? "rotation" : k[1], ts, vs));
			}
		}
		Object fl = body.get("m_FloatCurves");
		if (fl instanceof List<?> l) left[0] += l.size();
		return clip;
	}

	/** A curve's component at t: Hermite between the keys around it (their out and in slopes), a step when a slope is infinite */
	static double eval(List<?> keys, String axis, double t) {
		int n = keys.size();
		double t0 = UnityPrefabImport.d(UnityYaml.get(keys.get(0), "time"), 0);
		if (t <= t0 || n == 1) return comp(keys.get(0), "value", axis);
		for (int i = 0; i + 1 < n; i++) {
			Object a = keys.get(i), b = keys.get(i + 1);
			double ta = UnityPrefabImport.d(UnityYaml.get(a, "time"), 0), tb = UnityPrefabImport.d(UnityYaml.get(b, "time"), 0);
			if (t > tb && i + 2 < n) continue;
			if (t >= tb) return comp(b, "value", axis);
			double dt = tb - ta;
			double va = comp(a, "value", axis), vb = comp(b, "value", axis);
			double ma = comp(a, "outSlope", axis), mb = comp(b, "inSlope", axis);
			if (dt <= 0) return vb;
			if (Double.isInfinite(ma) || Double.isInfinite(mb) || Double.isNaN(ma) || Double.isNaN(mb)) return va;
			double s = (t - ta) / dt, s2 = s * s, s3 = s2 * s;
			return (2 * s3 - 3 * s2 + 1) * va + (s3 - 2 * s2 + s) * ma * dt + (-2 * s3 + 3 * s2) * vb + (s3 - s2) * mb * dt;
		}
		return comp(keys.get(n - 1), "value", axis);
	}
	private static double comp(Object key, String field, String axis) {
		Object v = UnityYaml.get(key, field);
		Object x = v instanceof Map<?, ?> m ? m.get(axis) : v;
		if (x == null) return 0;
		String s = String.valueOf(x).trim();
		if (s.equalsIgnoreCase("Infinity")) return Double.POSITIVE_INFINITY;
		if (s.equalsIgnoreCase("-Infinity")) return Double.NEGATIVE_INFINITY;
		try { return Double.parseDouble(s); } catch (NumberFormatException e) { return 0; }
	}

	/** Unity's Euler angles (degrees; z, then x, then y) as a quaternion x, y, z, w */
	static double[] eulerZXY(double x, double y, double z) {
		double[] qx = axis(1, 0, 0, x), qy = axis(0, 1, 0, y), qz = axis(0, 0, 1, z);
		return mul(qy, mul(qx, qz));
	}
	private static double[] axis(double ax, double ay, double az, double deg) {
		double h = Math.toRadians(deg) / 2, s = Math.sin(h);
		return new double[]{ax * s, ay * s, az * s, Math.cos(h)};
	}
	private static double[] mul(double[] a, double[] b) {
		return new double[]{
			a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
			a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
			a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
			a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
	}
}
