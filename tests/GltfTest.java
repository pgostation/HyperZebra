import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * glTF import (3D-BASIC-SPEC-ja.md §6): GltfReader on files made here - nodes placed by their transforms (a parent's
 * included), indexed and strip primitives, flat normals where a file has none, two materials with names, a texture
 * embedded in the GLB (nearest filtering, cutout), a sparse accessor, an unnamed animation clip; the files
 * it refuses with a message (Draco, version 1, cut short, an index out of range); a .gltf with its .bin and .png beside it
 * packed into one .glb. Then in the player's loop: create model3D … from file, the stack keeping the file once under
 * assets/3d, material3D slots by number and by name with this model's own colour, a click on the model, save and open again.
 */
public class GltfTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	// ------------------------------------------------------------------ making glTF files

	/** The binary part and the JSON the test model needs; uris null: embedded in a GLB */
	static final class Made { byte[] bin; String json; byte[] png; }

	private static byte[] png2x2() throws Exception {
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, 0xffff0000); img.setRGB(1, 0, 0xff00ff00); img.setRGB(0, 1, 0xff0000ff); img.setRGB(1, 1, 0x00ffffff);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		javax.imageio.ImageIO.write(img, "png", out);
		return out.toByteArray();
	}

	/**
	 * Root node (translation 0,1,0) with two children: "Panel" (mesh 0: a 1x1 quad in XY, indexed, scale 2, material 0
	 * "Painted" textured and cutout) and "Wedge" (mesh 1: a triangle strip of 4 vertices, no normals, no indices, material 1
	 * "Green" metal, moved 3 along X). Positions of the wedge come from a sparse accessor (one vertex moved).
	 */
	static Made model(String bufferUri, String imageUri) throws Exception {
		Made m = new Made();
		m.png = png2x2();
		ByteBuffer b = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
		// 0: quad positions (4 vec3) at 0
		float[] qp = {-0.5f,-0.5f,0, 0.5f,-0.5f,0, 0.5f,0.5f,0, -0.5f,0.5f,0};
		for (float f : qp) b.putFloat(f);
		// 1: quad normals at 48
		for (int i = 0; i < 4; i++) { b.putFloat(0); b.putFloat(0); b.putFloat(1); }
		// 2: quad uvs at 96 (v down: the top of the quad is v 0)
		float[] uv = {0,1, 1,1, 1,0, 0,0};
		for (float f : uv) b.putFloat(f);
		// 3: quad indices (u16) at 128
		short[] ix = {0,1,2, 0,2,3};
		for (short s : ix) b.putShort(s);
		// pad to 140; 4: strip positions at 140: a 1 wide, 1 tall square in XY (the base; the sparse one moves vertex 3)
		b.position(140);
		float[] sp = {0,0,0, 1,0,0, 0,1,0, 1,1,0};
		for (float f : sp) b.putFloat(f);
		// 5: sparse indices (u8) at 188, values (vec3) at 192: vertex 3 to 1,2,0
		b.position(188); b.put((byte)3); b.position(192); b.putFloat(1); b.putFloat(2); b.putFloat(0);
		int binLen = 204;
		m.bin = java.util.Arrays.copyOf(b.array(), binLen);
		String image = imageUri == null ? "{\"bufferView\":6,\"mimeType\":\"image/png\"}" : "{\"uri\":\"" + imageUri + "\"}";
		String pngView = imageUri == null ? ",{\"buffer\":0,\"byteOffset\":" + binLen + ",\"byteLength\":" + m.png.length + "}" : "";
		int bufLen = binLen + (imageUri == null ? m.png.length : 0);
		m.json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],"
			+ "\"nodes\":[{\"name\":\"Root\",\"translation\":[0,1,0],\"children\":[1,2]},"
			+ "{\"name\":\"Panel\",\"mesh\":0,\"scale\":[2,2,2]},{\"name\":\"Wedge\",\"mesh\":1,\"translation\":[3,0,0]}],"
			+ "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"NORMAL\":1,\"TEXCOORD_0\":2},\"indices\":3,\"material\":0}]},"
			+ "{\"primitives\":[{\"attributes\":{\"POSITION\":4},\"mode\":5,\"material\":1}]}],"
			+ "\"materials\":[{\"name\":\"Painted\",\"pbrMetallicRoughness\":{\"baseColorTexture\":{\"index\":0},\"metallicFactor\":0},\"alphaMode\":\"MASK\"},"
			+ "{\"name\":\"Green\",\"pbrMetallicRoughness\":{\"baseColorFactor\":[0,1,0,1],\"metallicFactor\":1,\"roughnessFactor\":0.3},\"doubleSided\":true}],"
			+ "\"textures\":[{\"source\":0,\"sampler\":0}],\"samplers\":[{\"magFilter\":9728,\"minFilter\":9728}],"
			+ "\"images\":[" + image + "],"
			+ "\"accessors\":["
			+ "{\"bufferView\":0,\"componentType\":5126,\"count\":4,\"type\":\"VEC3\",\"min\":[-0.5,-0.5,0],\"max\":[0.5,0.5,0]},"
			+ "{\"bufferView\":1,\"componentType\":5126,\"count\":4,\"type\":\"VEC3\"},"
			+ "{\"bufferView\":2,\"componentType\":5126,\"count\":4,\"type\":\"VEC2\"},"
			+ "{\"bufferView\":3,\"componentType\":5123,\"count\":6,\"type\":\"SCALAR\"},"
			+ "{\"bufferView\":4,\"componentType\":5126,\"count\":4,\"type\":\"VEC3\",\"sparse\":{\"count\":1,"
			+ "\"indices\":{\"bufferView\":5,\"componentType\":5121},\"values\":{\"bufferView\":7}}}],"
			+ "\"bufferViews\":[{\"buffer\":0,\"byteOffset\":0,\"byteLength\":48},{\"buffer\":0,\"byteOffset\":48,\"byteLength\":48},"
			+ "{\"buffer\":0,\"byteOffset\":96,\"byteLength\":32},{\"buffer\":0,\"byteOffset\":128,\"byteLength\":12},"
			+ "{\"buffer\":0,\"byteOffset\":140,\"byteLength\":48},{\"buffer\":0,\"byteOffset\":188,\"byteLength\":1}" + pngView
			+ (imageUri == null ? "" : ",{\"buffer\":0,\"byteOffset\":0,\"byteLength\":0}") // keep view 7 at 7
			+ ",{\"buffer\":0,\"byteOffset\":192,\"byteLength\":12}],"
			+ "\"animations\":[{\"channels\":[],\"samplers\":[]}],"
			+ "\"buffers\":[{" + (bufferUri == null ? "" : "\"uri\":\"" + bufferUri + "\",") + "\"byteLength\":" + bufLen + "}]}";
		if (imageUri == null) {
			byte[] all = new byte[bufLen];
			System.arraycopy(m.bin, 0, all, 0, binLen);
			System.arraycopy(m.png, 0, all, binLen, m.png.length);
			m.bin = all;
		}
		return m;
	}

	static byte[] glb(String json, byte[] bin) {
		byte[] js = json.getBytes(StandardCharsets.UTF_8);
		int jl = (js.length + 3) & ~3, bl = (bin.length + 3) & ~3;
		ByteBuffer o = ByteBuffer.allocate(12 + 8 + jl + 8 + bl).order(ByteOrder.LITTLE_ENDIAN);
		o.putInt(0x46546C67).putInt(2).putInt(o.capacity());
		o.putInt(jl).putInt(0x4E4F534A).put(js);
		for (int i = js.length; i < jl; i++) o.put((byte) ' ');
		o.putInt(bl).putInt(0x004E4942).put(bin);
		return o.array();
	}

	private static String refused(byte[] data) {
		try { GltfReader.read(data, null); } catch (IllegalArgumentException e) { return e.getMessage(); }
		return null;
	}

	// ------------------------------------------------------------------ the reader

	private static void checkModel(GltfReader.Model m, String what) {
		Render3DScene.Mesh mesh = m.mesh;
		check(mesh.vertexCount() == 8 && mesh.triangleCount() == 4, what + ": 4 + 4 vertices, 2 + 2 triangles: " + mesh.vertexCount() + " " + mesh.triangleCount());
		check(m.materialNames.equals(java.util.List.of("Painted", "Green")), what + ": material names " + m.materialNames);
		check(mesh.slots.size() == 2 && mesh.triangleSlots[0] == 0 && mesh.triangleSlots[3] == 1, what + ": slots by material");
		// the panel: scaled 2 and raised 1 by its parent: x -1..1, y 0..2
		check(mesh.positions[0] == -1 && mesh.positions[1] == 0 && mesh.positions[7] == 2, what + ": the parent's and the node's transforms");
		// the wedge: 3 along X, up 1; vertex 3 moved by the sparse accessor to 1,2,0 → world 4,3,0
		check(mesh.positions[7 * 3] == 4 && mesh.positions[7 * 3 + 1] == 3, what + ": the sparse accessor: " + mesh.positions[21] + "," + mesh.positions[22]);
		// flat normals for the wedge (no NORMAL): it lies in XY, so ±Z
		check(Math.abs(Math.abs(mesh.normals[4 * 3 + 2]) - 1) < 1e-5, what + ": normals made where the file has none");
		// the strip's second triangle is turned round: both face the same way
		float[] p = mesh.positions; int[] t = mesh.indices;
		float z1 = cross(p, t[6], t[7], t[8]), z2 = cross(p, t[9], t[10], t[11]);
		check(z1 * z2 > 0, what + ": a strip's triangles all face the same way");
		Render3DScene.Material painted = mesh.slots.get(0), green = mesh.slots.get(1);
		check(painted.cutout && painted.baseTexture != null && !painted.baseTexture.smooth, what + ": cutout, its texture, nearest filtering");
		check(painted.baseTexture.width == 2 && painted.baseTexture.argb[0] == 0xffff0000 && (painted.baseTexture.argb[3] >>> 24) == 0, what + ": the PNG decoded");
		check(green.metallic == 1 && Math.abs(green.roughness - 0.3f) < 1e-6 && green.doubleSided && green.baseColor[1] == 1, what + ": the metal's factors");
		check(m.animation != null && m.animation.clips.size() == 1 && m.animation.clips.get(0).name.equals("Animation 1"), what + ": an unnamed clip gets a name");
	}
	private static float cross(float[] p, int a, int b, int c) {
		float ux = p[b*3]-p[a*3], uy = p[b*3+1]-p[a*3+1], vx = p[c*3]-p[a*3], vy = p[c*3+1]-p[a*3+1];
		return ux * vy - uy * vx;
	}

	public static void main(String[] args) throws Exception {
		Made embedded = model(null, null);
		byte[] glbBytes = glb(embedded.json, embedded.bin);
		check(GltfReader.looksLikeGltf(glbBytes), "a GLB is recognised");
		checkModel(GltfReader.read(glbBytes, null), "GLB");

		// a texture on the second UV set (a baked lightmap / AO on TEXCOORD_1) is left out, not laid on the first UVs
		String ao = embedded.json.replace("\"metallicFactor\":0},\"alphaMode\"", "\"metallicFactor\":0},\"occlusionTexture\":{\"index\":0,\"texCoord\":%d},\"alphaMode\"");
		check(!ao.equals(embedded.json), "the AO put in");
		GltfReader.Model first = GltfReader.read(glb(String.format(ao, 0), embedded.bin), null);
		check(first.mesh.slots.get(0).occlusionTexture != null && first.notShown.isEmpty(), "AO on the first UVs is read");
		GltfReader.Model second = GltfReader.read(glb(String.format(ao, 1), embedded.bin), null);
		check(second.mesh.slots.get(0).occlusionTexture == null && second.mesh.slots.get(0).baseTexture != null
			&& second.notShown.contains(GltfReader.SECOND_UV), "AO on TEXCOORD_1 is left out, the base texture kept: " + second.notShown);

		// refused, with a message for the author
		String draco = refused(glb(embedded.json.replace("{\"asset\":", "{\"extensionsRequired\":[\"KHR_draco_mesh_compression\"],\"asset\":"), embedded.bin));
		check(draco != null && draco.contains("KHR_draco_mesh_compression"), "Draco is refused by name: " + draco);
		String v1 = refused(glb(embedded.json.replace("\"version\":\"2.0\"", "\"version\":\"1.0\""), embedded.bin));
		check(v1 != null && v1.contains("2.0"), "glTF 1 is refused: " + v1);
		check(refused(java.util.Arrays.copyOf(glbBytes, 40)) != null, "a cut GLB is refused");
		String badIndex = refused(glb(embedded.json, patch(embedded.bin, 128, (short) 99)));
		check(badIndex != null && badIndex.contains("index"), "an index past the vertices is refused: " + badIndex);
		check(refused(glb(embedded.json.replace("\"count\":6", "\"count\":600000"), embedded.bin)) != null, "an accessor past its buffer is refused");

		// a .gltf with its buffer and picture beside it: read, and packed into one .glb
		Path dir = Files.createTempDirectory("hz-gltf");
		Made apart = model("parts%20data.bin", "skin.png");
		Files.write(dir.resolve("parts data.bin"), apart.bin);
		Files.write(dir.resolve("skin.png"), apart.png);
		Files.write(dir.resolve("thing.gltf"), apart.json.getBytes(StandardCharsets.UTF_8));
		GltfReader.Files beside = uri -> { Path f = dir.resolve(uri); return Files.isRegularFile(f) ? Files.readAllBytes(f) : null; };
		byte[] text = Files.readAllBytes(dir.resolve("thing.gltf"));
		check(GltfReader.looksLikeGltf(text), "a .gltf is recognised");
		checkModel(GltfReader.read(text, beside), ".gltf with files beside it");
		String outside = null;
		try { GltfReader.read(apart.json.replace("skin.png", "../skin.png").getBytes(StandardCharsets.UTF_8), beside); } catch (IllegalArgumentException e) { outside = e.getMessage(); }
		check(outside != null && outside.contains("outside"), "a file outside the model's folder is refused: " + outside);
		byte[] packed = Scene3DAssets.pack(text, beside);
		checkModel(GltfReader.read(packed, null), "packed .gltf");

		player(dir, glbBytes);
		System.out.println("GltfTest ok");
	}

	private static byte[] patch(byte[] bin, int at, short value) {
		byte[] b = bin.clone();
		b[at] = (byte) value; b[at + 1] = (byte) (value >> 8);
		return b;
	}

	// ------------------------------------------------------------------ in a stack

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
	private static long assetFiles(Path stackFolder) throws Exception {
		Path a = stackFolder.resolve("assets/3d");
		if (!Files.isDirectory(a)) return 0;
		try (var s = Files.list(a)) { return s.filter(p -> p.toString().endsWith(".glb")).count(); }
	}

	private static void player(Path dir, byte[] glbBytes) throws Exception {
		Path glbFile = dir.resolve("thing.glb");
		Files.write(glbFile, glbBytes);
		Path folder = dir.resolve("Models.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create scene3D \"Stage\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "set the rect of scene3D \"Stage\" to 0,0,320,240");
		msg(sim, "create model3D \"Thing\" from file \"" + glbFile + "\"");
		String asset = fn(sim, "the asset of model3D \"Thing\"");
		check(asset.matches("assets/3d/[0-9a-f]{64}\\.glb"), "the model's file is kept in the stack: " + asset);
		check(Files.isRegularFile(folder.resolve(asset)) && java.util.Arrays.equals(Files.readAllBytes(folder.resolve(asset)), glbBytes), "as it came");
		check(fn(sim, "the file of model3D \"Thing\"").equals("thing.glb"), "the file it came from");
		check(fn(sim, "the materials of model3D \"Thing\"").equals("Painted\nGreen"), "its materials: " + fn(sim, "the materials of model3D \"Thing\""));
		check(fn(sim, "the primitive of model3D \"Thing\"").isEmpty(), "a model from a file has no primitive");
		check(fn(sim, "the color of material3D \"Green\" of model3D \"Thing\"").equals("0,255,0"), "material3D by name");
		check(fn(sim, "the metallic of material3D 2 of model3D \"Thing\"").equals("1"), "material3D by number");
		check(fn(sim, "the name of material3D 2 of model3D \"Thing\"").equals("material3D \"Green\""), "its name: " + fn(sim, "the name of material3D 2 of model3D \"Thing\""));
		msg(sim, "set the color of material3D \"Green\" of model3D \"Thing\" to 255,0,0");
		check(fn(sim, "the color of material3D 2 of model3D \"Thing\"").equals("255,0,0"), "this model's own colour");
		check(GltfReader.read(Files.readAllBytes(folder.resolve(asset)), null).mesh.slots.get(1).baseColor[1] == 1, "the file is not changed");

		// the same file again: one copy in the stack
		msg(sim, "create model3D \"Again\" from file \"" + glbFile + "\"");
		msg(sim, "create model3D \"Shared\"");
		msg(sim, "set the asset of model3D \"Shared\" to the asset of model3D \"Thing\"");
		check(assetFiles(folder) == 1, "the stack keeps the file once: " + assetFiles(folder));
		check(fn(sim, "the color of material3D 2 of model3D \"Shared\"").equals("0,255,0"), "another model's colour is its own");
		msg(sim, "hide model3D \"Again\"");
		msg(sim, "hide model3D \"Shared\"");
		// errors
		CorePlayerTest.msg(sim, "create model3D \"Nothing\" from file \"" + dir.resolve("missing.glb") + "\"");
		check(fn(sim, "the nodes of scene3D 1").split("\n").length == 5, "a model whose file is missing is not made");

		// a click on the wedge (red now): the model
		msg(sim, "set the position of camera3D 1 to 2,2,8");
		CorePlayerTest.msg(sim, "set the script of model3D \"Thing\" to \"on mouseUp\" & return & \"put the long id of the target into gHit\" & return & \"end mouseUp\"");
		msg(sim, "set the script of this card to \"global gHit\" & return & \"on mouseUp\" & return & \"end mouseUp\"");
		String wedge = fn(sim, "screenLoc3D(3.6,1.5,0)");
		check(!wedge.isEmpty(), "the wedge is in view");
		String[] xy = wedge.split(",");
		sim.click(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
		sim.turns(10);
		check(fn(sim, "clickNode3D()").startsWith("model3D id"), "the click hit the model: " + fn(sim, "clickNode3D()"));
		java.awt.image.BufferedImage pic = null;
		for (OShape s : stack.curCard.shapeList) if (s.scene3d != null) pic = s.scene3d.picture(320, 240);
		int c = pic.getRGB(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
		check((c >> 16 & 255) > 2 * (c >> 8 & 255), "the wedge is drawn red: " + Integer.toHexString(c));

		// saved and opened again
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + cardId);
		check(fn(sim, "the asset of model3D \"Thing\"").equals(asset), "the asset comes back");
		check(fn(sim, "the color of material3D 2 of model3D \"Thing\"").equals("255,0,0"), "this model's colour comes back");
		check(fn(sim, "the color of material3D 2 of model3D \"Shared\"").equals("0,255,0"), "the other's too");
		check(fn(sim, "the materials of model3D \"Thing\"").equals("Painted\nGreen"), "read from the stack's copy");
		msg(sim, "set the color of material3D 2 of model3D \"Thing\" to empty");
		check(fn(sim, "the color of material3D 2 of model3D \"Thing\"").equals("0,255,0"), "empty takes the change back");
	}
}
