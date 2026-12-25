import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * glTF animation (3D-BASIC-SPEC-ja.md 0.2): a file made here with a node that slides (linear) and hops (step), a skinned
 * strip whose upper bone bends, and a quad with a morph target that grows. GltfAnimation.pose on a mesh of its own (the
 * model's stays at rest), cubic spline keys; then in the player's loop: the animations of a model3D, play animation …
 * [looping], the clip time on the player's clock, animationEnd3D at the end, stop animation, the animationTime, a click on
 * where the model moved to, saved and opened again, duplicate posed on its own.
 */
public class GltfAnimationTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static boolean near(float a, float b) { return Math.abs(a - b) < 1e-3f; }

	/** The binary part and its accessors, appended one after another */
	static final class Bin {
		final ByteArrayOutputStream out = new ByteArrayOutputStream();
		final List<String> views = new ArrayList<>(), accessors = new ArrayList<>();
		int floats(float[] v, String type) {
			ByteBuffer b = ByteBuffer.allocate(v.length * 4).order(ByteOrder.LITTLE_ENDIAN);
			for (float f : v) b.putFloat(f);
			return add(b.array(), 5126, v.length / per(type), type);
		}
		int shorts(int[] v, String type) {
			ByteBuffer b = ByteBuffer.allocate((v.length * 2 + 3) & ~3).order(ByteOrder.LITTLE_ENDIAN);
			for (int x : v) b.putShort((short) x);
			return add(b.array(), 5123, v.length / per(type), type);
		}
		private int add(byte[] bytes, int componentType, int count, String type) {
			int offset = out.size();
			out.write(bytes, 0, bytes.length);
			views.add("{\"buffer\":0,\"byteOffset\":" + offset + ",\"byteLength\":" + bytes.length + "}");
			accessors.add("{\"bufferView\":" + (views.size() - 1) + ",\"componentType\":" + componentType + ",\"count\":" + count + ",\"type\":\"" + type + "\"}");
			return accessors.size() - 1;
		}
		private static int per(String type) { return switch (type) { case "VEC2" -> 2; case "VEC3" -> 3; case "VEC4" -> 4; case "MAT4" -> 16; default -> 1; }; }
	}

	static byte[] model() {
		Bin b = new Bin();
		// mesh 0: a 1 x 1 quad round the origin, facing +Z
		int qPos = b.floats(new float[]{-0.5f,-0.5f,0, 0.5f,-0.5f,0, 0.5f,0.5f,0, -0.5f,0.5f,0}, "VEC3");
		int qNrm = b.floats(new float[]{0,0,1, 0,0,1, 0,0,1, 0,0,1}, "VEC3");
		int qIdx = b.shorts(new int[]{0,1,2, 0,2,3}, "SCALAR");
		// mesh 1: a strip 0.2 wide from y 0 to 2 at x 5 (bound to the root joint at 5,0,0 below and the bone at 5,1,0 above)
		int sPos = b.floats(new float[]{4.9f,0,0, 5.1f,0,0, 4.9f,1,0, 5.1f,1,0, 4.9f,2,0, 5.1f,2,0}, "VEC3");
		int sNrm = b.floats(new float[]{0,0,1, 0,0,1, 0,0,1, 0,0,1, 0,0,1, 0,0,1}, "VEC3");
		int sIdx = b.shorts(new int[]{0,1,3, 0,3,2, 2,3,5, 2,5,4}, "SCALAR");
		int sJoints = b.shorts(new int[]{0,0,0,0, 0,0,0,0, 1,0,0,0, 1,0,0,0, 1,0,0,0, 1,0,0,0}, "VEC4");
		int sWeights = b.floats(new float[]{1,0,0,0, 1,0,0,0, 1,0,0,0, 1,0,0,0, 1,0,0,0, 1,0,0,0}, "VEC4");
		int ibm = b.floats(new float[]{1,0,0,0, 0,1,0,0, 0,0,1,0, -5,0,0,1,  1,0,0,0, 0,1,0,0, 0,0,1,0, -5,-1,0,1}, "MAT4");
		// mesh 2: a quad at x 10 whose morph target raises its top by 1
		int mPos = b.floats(new float[]{9.5f,-0.5f,0, 10.5f,-0.5f,0, 10.5f,0.5f,0, 9.5f,0.5f,0}, "VEC3");
		int mDelta = b.floats(new float[]{0,0,0, 0,0,0, 0,1,0, 0,1,0}, "VEC3");
		// clips
		int t01 = b.floats(new float[]{0, 1}, "SCALAR");
		int slide = b.floats(new float[]{0,0,0, 2,0,0}, "VEC3");
		int t005 = b.floats(new float[]{0, 0.5f}, "SCALAR");
		int hop = b.floats(new float[]{0,0,0, 0,1,0}, "VEC3");
		float s45 = (float) Math.sin(Math.PI / 4);
		int bend = b.floats(new float[]{0,0,0,1, 0,0,s45,s45}, "VEC4");
		int grow = b.floats(new float[]{0, 1}, "SCALAR");
		byte[] bin = b.out.toByteArray();
		String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0,1,2,4]}],"
			+ "\"nodes\":[{\"name\":\"Mover\",\"mesh\":0},{\"name\":\"Skinned\",\"mesh\":1,\"skin\":0},"
			+ "{\"name\":\"Root\",\"translation\":[5,0,0],\"children\":[3]},{\"name\":\"Bone\",\"translation\":[0,1,0]},"
			+ "{\"name\":\"Blob\",\"mesh\":2}],"
			+ "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":" + qPos + ",\"NORMAL\":" + qNrm + "},\"indices\":" + qIdx + "}]},"
			+ "{\"primitives\":[{\"attributes\":{\"POSITION\":" + sPos + ",\"NORMAL\":" + sNrm + ",\"JOINTS_0\":" + sJoints + ",\"WEIGHTS_0\":" + sWeights + "},\"indices\":" + sIdx + "}]},"
			+ "{\"primitives\":[{\"attributes\":{\"POSITION\":" + mPos + "},\"indices\":" + qIdx + ",\"targets\":[{\"POSITION\":" + mDelta + "}]}],\"weights\":[0]}],"
			+ "\"skins\":[{\"joints\":[2,3],\"inverseBindMatrices\":" + ibm + "}],"
			+ "\"animations\":["
			+ "{\"name\":\"Slide\",\"channels\":[{\"sampler\":0,\"target\":{\"node\":0,\"path\":\"translation\"}}],\"samplers\":[{\"input\":" + t01 + ",\"output\":" + slide + "}]},"
			+ "{\"name\":\"Hop\",\"channels\":[{\"sampler\":0,\"target\":{\"node\":0,\"path\":\"translation\"}}],\"samplers\":[{\"input\":" + t005 + ",\"output\":" + hop + ",\"interpolation\":\"STEP\"}]},"
			+ "{\"name\":\"Bend\",\"channels\":[{\"sampler\":0,\"target\":{\"node\":3,\"path\":\"rotation\"}}],\"samplers\":[{\"input\":" + t01 + ",\"output\":" + bend + "}]},"
			+ "{\"name\":\"Grow\",\"channels\":[{\"sampler\":0,\"target\":{\"node\":4,\"path\":\"weights\"}}],\"samplers\":[{\"input\":" + t01 + ",\"output\":" + grow + "}]}],"
			+ "\"accessors\":[" + String.join(",", b.accessors) + "],\"bufferViews\":[" + String.join(",", b.views) + "],"
			+ "\"buffers\":[{\"byteLength\":" + bin.length + "}]}";
		return GltfTest.glb(json, bin);
	}

	public static void main(String[] args) throws Exception {
		byte[] glbBytes = model();
		GltfReader.Model m = GltfReader.read(glbBytes, null);
		GltfAnimation rig = m.animation;
		check(rig != null && rig.clips.size() == 4, "four clips: " + (rig == null ? null : rig.clips.size()));
		check(rig.clip("hop") == 1 && rig.clip("3") == 2 && rig.clip("nope") < 0, "clips by name and number");
		check(near(rig.clips.get(0).duration, 1) && near(rig.clips.get(1).duration, 0.5f), "durations");
		Render3DScene.Mesh rest = m.mesh;
		check(rest.vertexCount() == 14, "4 + 6 + 4 vertices: " + rest.vertexCount());
		check(near(rest.positions[9 * 3], 5.1f) && near(rest.positions[9 * 3 + 1], 2), "the skinned strip at rest is where the file puts it");
		Render3DScene.Mesh posed = rest.posable();
		check(posed.indices == rest.indices && posed.positions != rest.positions, "a posed mesh has vertices of its own");

		int v = posed.version;
		rig.pose(0, 0.5f, posed);
		check(posed.version != v, "a pose is a new version (drawn and picked again)");
		check(near(posed.positions[0], 0.5f), "Slide at 0.5 s: half way: " + posed.positions[0]);
		check(near(rest.positions[0], -0.5f), "the model's own mesh stays at rest");
		check(near(posed.bounds()[0], 0.5f) && near(rest.bounds()[0], -0.5f), "the bounds follow: " + posed.bounds()[0]);
		rig.pose(1, 0.25f, posed);
		check(near(posed.positions[1], -0.5f), "Hop (step) at 0.25 s: the first key still");
		rig.pose(1, 0.5f, posed);
		check(near(posed.positions[1], 0.5f), "Hop at 0.5 s: the second");
		rig.pose(2, 1, posed);
		check(near(posed.positions[9 * 3], 4) && near(posed.positions[9 * 3 + 1], 1.1f), "Bend at 1 s: the top of the strip turned 90° round the bone: "
			+ posed.positions[27] + "," + posed.positions[28]);
		check(near(posed.positions[4 * 3], 4.9f) && near(posed.positions[4 * 3 + 1], 0), "the root joint's vertices stay");
		check(near(posed.positions[0], -0.5f), "a clip moves only what it names (Mover at rest)");
		rig.pose(3, 0.5f, posed);
		check(near(posed.positions[12 * 3 + 1], 1), "Grow at 0.5 s: the top half way up: " + posed.positions[37]);
		check(near(posed.positions[10 * 3 + 1], -0.5f), "the bottom stays");
		check(Math.abs(posed.normals[12 * 3 + 2]) > 0.5f, "made normals still face the quad's way");
		rig.pose(3, 5, posed);
		check(near(posed.positions[12 * 3 + 1], 1.5f), "after the last key: the last value");

		// cubic spline keys (in-tangent, value, out-tangent)
		GltfAnimation.Channel c = new GltfAnimation.Channel();
		c.path = GltfAnimation.TRANSLATION; c.width = 1; c.interpolation = GltfAnimation.CUBIC;
		c.times = new float[]{0, 1}; c.values = new float[]{0,0,0, 0,1,0};
		float[] out = new float[1];
		GltfAnimation.sample(c, 0.5f, out);
		check(near(out[0], 0.5f), "cubic, flat tangents: " + out[0]);
		c.values = new float[]{0,0,2, 0,1,0};
		GltfAnimation.sample(c, 0.5f, out);
		check(near(out[0], 0.75f), "cubic, out-tangent 2: " + out[0]);

		player(glbBytes);
		camerasAndMoreJoints();
		System.out.println("GltfAnimationTest ok");
	}

	/** a file's cameras (perspective, orthographic) as camera3D nodes in the model; a skin with eight joints a vertex (JOINTS_1) */
	static void camerasAndMoreJoints() throws Exception {
		Bin b = new Bin();
		int sPos = b.floats(new float[]{4.9f,0,0, 5.1f,0,0, 4.9f,1,0, 5.1f,1,0, 4.9f,2,0, 5.1f,2,0}, "VEC3");
		int sIdx = b.shorts(new int[]{0,1,3, 0,3,2, 2,3,5, 2,5,4}, "SCALAR");
		// the upper four vertices' weight is all in the second set (JOINTS_1 / WEIGHTS_1), on the bone
		int j0 = b.shorts(new int[]{0,0,0,0, 0,0,0,0, 0,0,0,0, 0,0,0,0, 0,0,0,0, 0,0,0,0}, "VEC4");
		int w0 = b.floats(new float[]{1,0,0,0, 1,0,0,0, 0,0,0,0, 0,0,0,0, 0,0,0,0, 0,0,0,0}, "VEC4");
		int j1 = b.shorts(new int[]{0,0,0,0, 0,0,0,0, 0,0,0,1, 0,0,0,1, 0,0,0,1, 0,0,0,1}, "VEC4");
		int w1 = b.floats(new float[]{0,0,0,0, 0,0,0,0, 0,0,0,1, 0,0,0,1, 0,0,0,1, 0,0,0,1}, "VEC4");
		int ibm = b.floats(new float[]{1,0,0,0, 0,1,0,0, 0,0,1,0, -5,0,0,1,  1,0,0,0, 0,1,0,0, 0,0,1,0, -5,-1,0,1}, "MAT4");
		int t01 = b.floats(new float[]{0, 1}, "SCALAR");
		float s45 = (float) Math.sin(Math.PI / 4);
		int bend = b.floats(new float[]{0,0,0,1, 0,0,s45,s45}, "VEC4");
		byte[] bin = b.out.toByteArray();
		String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0,1,3,4]}],"
			+ "\"nodes\":[{\"name\":\"Skinned\",\"mesh\":0,\"skin\":0},{\"name\":\"Root\",\"translation\":[5,0,0],\"children\":[2]},{\"name\":\"Bone\",\"translation\":[0,1,0]},"
			+ "{\"name\":\"Front\",\"camera\":0,\"translation\":[0,1,5]},"
			+ "{\"name\":\"Above\",\"camera\":1,\"translation\":[0,10,0],\"rotation\":[" + (-s45) + ",0,0," + s45 + "]}],"
			+ "\"cameras\":[{\"name\":\"Front\",\"type\":\"perspective\",\"perspective\":{\"yfov\":0.6,\"znear\":0.1,\"zfar\":50}},"
			+ "{\"name\":\"Above\",\"type\":\"orthographic\",\"orthographic\":{\"xmag\":3,\"ymag\":2,\"znear\":0.5,\"zfar\":20}}],"
			+ "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":" + sPos + ",\"JOINTS_0\":" + j0 + ",\"WEIGHTS_0\":" + w0 + ",\"JOINTS_1\":" + j1 + ",\"WEIGHTS_1\":" + w1 + "},\"indices\":" + sIdx + "}]}],"
			+ "\"skins\":[{\"joints\":[1,2],\"inverseBindMatrices\":" + ibm + "}],"
			+ "\"animations\":[{\"name\":\"Bend\",\"channels\":[{\"sampler\":0,\"target\":{\"node\":2,\"path\":\"rotation\"}}],\"samplers\":[{\"input\":" + t01 + ",\"output\":" + bend + "}]}],"
			+ "\"accessors\":[" + String.join(",", b.accessors) + "],\"bufferViews\":[" + String.join(",", b.views) + "],"
			+ "\"buffers\":[{\"byteLength\":" + bin.length + "}]}";
		byte[] glbBytes = GltfTest.glb(json, bin);
		GltfReader.Model m = GltfReader.read(glbBytes, null);
		Render3DScene.Mesh posed = m.mesh.posable();
		m.animation.pose(0, 1, posed);
		check(near(posed.positions[5 * 3], 4) && near(posed.positions[5 * 3 + 1], 1.1f), "a vertex moved by its second joint set (JOINTS_1) bends with the bone: "
			+ posed.positions[15] + "," + posed.positions[16]);
		check(near(posed.positions[1 * 3], 5.1f) && near(posed.positions[1 * 3 + 1], 0), "one on the root stays");
		check(m.cameras.size() == 2, "two cameras: " + m.cameras.size());
		GltfReader.Camera front = m.cameras.get(0), above = m.cameras.get(1);
		check("Front".equals(front.name) && !front.orthographic && near(front.yfov, 0.6f) && near(front.near, 0.1f) && near(front.far, 50) && near(front.position[2], 5),
			"the perspective camera as in the file");
		check(above.orthographic && near(above.ymag, 2) && near(above.position[1], 10), "the orthographic one");
		// in a scene: camera3D nodes inside the model, as the file has them, saved with it
		Path dir = Files.createTempDirectory("hz-gltf-cams");
		Path glbFile = dir.resolve("cams.glb");
		Files.write(glbFile, glbBytes);
		Path folder = dir.resolve("Cams.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "create model3D \"C\" from file \"" + glbFile + "\"");
		check(fn(sim, "the projection of camera3D \"Front\" of scene3D \"Stage\"").equals("perspective")
			&& Math.abs(Float.parseFloat(fn(sim, "the fieldOfView of camera3D \"Front\" of scene3D \"Stage\"")) - (float) Math.toDegrees(0.6)) < 0.01f
			&& fn(sim, "the near of camera3D \"Front\" of scene3D \"Stage\"").equals("0.1") && fn(sim, "the far of camera3D \"Front\" of scene3D \"Stage\"").equals("50"),
			"the file's perspective camera is a camera3D");
		check(fn(sim, "the projection of camera3D \"Above\" of scene3D \"Stage\"").equals("orthographic") && fn(sim, "the height of camera3D \"Above\" of scene3D \"Stage\"").equals("4"),
			"and its orthographic one (height twice ymag)");
		check(fn(sim, "the position of camera3D \"Front\" of scene3D \"Stage\"").equals("0,1,5"), "placed as in the file: " + fn(sim, "the position of camera3D \"Front\" of scene3D \"Stage\""));
		msg(sim, "set the position of model3D \"C\" to 2,0,0");
		check(fn(sim, "item 1 of the worldPosition of camera3D \"Front\" of scene3D \"Stage\"").equals("2"), "and they move with the model");
		msg(sim, "set the camera of scene3D \"Stage\" to \"Front\"");
		String mid = fn(sim, "screenLoc3D(2,1,0, \"Stage\")");
		String rect = fn(sim, "the rect of scene3D \"Stage\"");
		String[] r = rect.split(","), xy = mid.split(",");
		check(Math.abs(Integer.parseInt(xy[0]) - (Integer.parseInt(r[0]) + Integer.parseInt(r[2])) / 2) <= 1 && Math.abs(Integer.parseInt(xy[1]) - (Integer.parseInt(r[1]) + Integer.parseInt(r[3])) / 2) <= 1,
			"looking through it, the point straight ahead is in the middle: " + mid + " in " + rect);
		// the file read again: its cameras made again, not doubled
		int before = cameras(), fromFile = 0;
		msg(sim, "set the file of model3D \"C\" to \"" + glbFile + "\"");
		for (OShape sh : HZ.stack().curCard.shapeList) if (sh.scene3d != null) for (ONode3D n : sh.scene3d.nodes) if (n.kind == ONode3D.CAMERA && n.fromFile) fromFile++;
		check(cameras() == before && fromFile == 2, "read again, the same cameras: " + before + " → " + cameras() + ", from the file " + fromFile);
	}
	private static int cameras() {
		int n = 0;
		for (OShape sh : HZ.stack().curCard.shapeList) if (sh.scene3d != null) for (ONode3D x : sh.scene3d.nodes) if (x.kind == ONode3D.CAMERA) n++;
		return n;
	}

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
	private static float time(PlayerSim sim) { return Float.parseFloat(fn(sim, "the animationTime of model3D \"M\"")); }
	private static boolean hits(PlayerSim sim, float x, float y, float z) {
		String at = fn(sim, "screenLoc3D(" + x + "," + y + "," + z + ")");
		String[] xy = at.split(",");
		sim.click(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
		sim.turns(5);
		return fn(sim, "clickNode3D()").startsWith("model3D");
	}

	private static void player(byte[] glbBytes) throws Exception {
		Path dir = Files.createTempDirectory("hz-gltf-anim");
		Path glbFile = dir.resolve("moves.glb");
		Files.write(glbFile, glbBytes);
		Path folder = dir.resolve("Moves.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "set the rect of scene3D \"Stage\" to 0,0,320,240");
		msg(sim, "create model3D \"M\" from file \"" + glbFile + "\"");
		check(fn(sim, "the animations of model3D \"M\"").equals("Slide\nHop\nBend\nGrow"), "the animations: " + fn(sim, "the animations of model3D \"M\""));
		check(fn(sim, "the animation of model3D \"M\"").isEmpty() && fn(sim, "the animationPlaying of model3D \"M\"").equals("false"), "at rest");
		msg(sim, "set the position of camera3D 1 to 1,0,6");
		msg(sim, "lookAt camera3D 1 toward 1,0,0");
		check(hits(sim, 0, 0, 0) && !hits(sim, 2, 0, 0), "at rest the quad is at the middle");
		CorePlayerTest.msg(sim, "set the script of model3D \"M\" to \"on animationEnd3D c\" & return & \"global gEnd\" & return & \"put c & comma & the animationPlaying of me into gEnd\" & return & \"end animationEnd3D\"");

		msg(sim, "play animation \"Slide\" of model3D \"M\"");
		check(fn(sim, "the animation of model3D \"M\"").equals("Slide") && fn(sim, "the animationPlaying of model3D \"M\"").equals("true"), "playing");
		check(fn(sim, "the animationDuration of model3D \"M\"").equals("1"), "its length");
		float t0 = time(sim);
		msg(sim, "wait 30 ticks");
		float t1 = time(sim);
		check(t1 - t0 > 0.45f && t1 - t0 < 0.6f, "the clip time follows the player's clock: " + t0 + " → " + t1);
		msg(sim, "wait 1 second");
		sim.turns(20);
		check(fn(sim, "the animationPlaying of model3D \"M\"").equals("false") && time(sim) == 1, "played once, it stops at the end");
		check(fn(sim, "gEnd").equals("Slide,false"), "animationEnd3D at the end: " + fn(sim, "gEnd"));
		check(hits(sim, 2, 0, 0) && !hits(sim, 0, 0, 0), "a click finds the model where it moved to");

		msg(sim, "set the animationTime of model3D \"M\" to 0.25");
		check(time(sim) == 0.25f, "the animationTime poses it: " + time(sim));
		msg(sim, "play animation \"Grow\" of model3D \"M\" looping");
		float g0 = time(sim);
		msg(sim, "wait 90 ticks");
		float g = time(sim);
		check(g >= 0 && g < 1 && Math.abs(g - g0) > 0.05f, "looping: past the end it starts again: " + g0 + " → " + g);
		check(fn(sim, "the animationPlaying of model3D \"M\"").equals("true"), "still playing");
		msg(sim, "stop animation of model3D \"M\"");
		float held = time(sim);
		msg(sim, "wait 30 ticks");
		check(time(sim) == held && fn(sim, "the animationPlaying of model3D \"M\"").equals("false"), "stop keeps the pose");
		msg(sim, "set the animationSpeed of model3D \"M\" to 2");
		msg(sim, "set the animationPlaying of model3D \"M\" to true");
		msg(sim, "wait 6 ticks");
		check(time(sim) > held + 0.15f, "twice as fast, from where it stopped: " + held + " → " + time(sim));
		msg(sim, "stop animation of model3D \"M\"");
		msg(sim, "set the animationTime of model3D \"M\" to 0.5");

		String e = error(sim, "play animation \"Nope\" of model3D \"M\"");
		check(e != null && e.contains("Nope"), "no such animation: " + e);
		msg(sim, "duplicate model3D \"M\"");
		msg(sim, "set the name of model3D 2 to \"M2\"");
		msg(sim, "set the animation of model3D \"M2\" to \"Bend\"");
		msg(sim, "set the animationTime of model3D \"M2\" to 1");
		check(fn(sim, "the animation of model3D \"M\"").equals("Grow") && time(sim) == 0.5f, "the copy is posed on its own");
		ONode3D a = null, b2 = null;
		for (OShape s : stack.curCard.shapeList) if (s.scene3d != null) for (ONode3D n : s.scene3d.nodes) { if (n.name.equals("M")) a = n; if (n.name.equals("M2")) b2 = n; }
		check(a.mesh() != b2.mesh() && near(a.mesh().positions[12 * 3 + 1], 1) && near(b2.mesh().positions[9 * 3], 4), "each mesh in its own pose");
		msg(sim, "play animation of model3D \"M2\"");
		check(fn(sim, "the animation of model3D \"M2\"").equals("Slide"), "play animation without a name: the first");
		msg(sim, "stop animation of model3D \"M2\"");

		// saved and opened again: the pose (a clip and a time), the speed
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + cardId);
		check(fn(sim, "the animation of model3D \"M\"").equals("Grow") && time(sim) == 0.5f, "the pose comes back: " + fn(sim, "the animation of model3D \"M\"") + " " + time(sim));
		check(fn(sim, "the animationSpeed of model3D \"M\"").equals("2") && fn(sim, "the animationPlaying of model3D \"M\"").equals("false"), "the speed; not playing");
		msg(sim, "set the animation of model3D \"M\" to empty");
		check(fn(sim, "the animation of model3D \"M\"").isEmpty() && time(sim) == 0, "empty: at rest again");
	}
}
