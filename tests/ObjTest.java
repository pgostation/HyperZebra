import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * OBJ/MTL import (3D-BASIC-SPEC-ja.md §6.2): ObjReader makes a .glb that GltfReader reads - quads and polygons as fans,
 * v/vt/vn, v//vn and negative indices, vt turned for glTF, flat faces (no smoothing group) and smooth groups where the file
 * gives no normals, materials from the MTL (Kd, Ks/Ns as roughness, Ke, a black Kd with a texture, map_Kd with options and a
 * path from another machine), BMP and TGA (RLE) textures, transparent texels making a cutout material, the Phong values
 * kept in extras, the same bytes every time; refusals; and create model3D … from file with an .obj in the player's loop.
 */
public class ObjTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static boolean near(float a, float b) { return Math.abs(a - b) < 1e-4f; }

	/** A 2x2 24-bit BMP: top row red, green; bottom row blue, white */
	static byte[] bmp() {
		int row = 8; // 2 pixels * 3 bytes = 6, padded to 8
		ByteBuffer b = ByteBuffer.allocate(54 + row * 2).order(ByteOrder.LITTLE_ENDIAN);
		b.put((byte) 'B').put((byte) 'M').putInt(b.capacity()).putInt(0).putInt(54);
		b.putInt(40).putInt(2).putInt(2).putShort((short) 1).putShort((short) 24).putInt(0).putInt(row * 2).putInt(2835).putInt(2835).putInt(0).putInt(0);
		// bottom row first: blue, white
		b.put(new byte[]{(byte) 255, 0, 0, (byte) 255, (byte) 255, (byte) 255, 0, 0});
		// top row: red, green
		b.put(new byte[]{0, 0, (byte) 255, 0, (byte) 255, 0, 0, 0});
		return b.array();
	}
	/** A 2x1 32-bit RLE TGA, top first: an opaque green pixel, then a clear one */
	static byte[] tga() {
		ByteBuffer b = ByteBuffer.allocate(18 + 1 + 4 + 1 + 4).order(ByteOrder.LITTLE_ENDIAN);
		b.put((byte) 0).put((byte) 0).put((byte) 10).put(new byte[5]).putShort((short) 0).putShort((short) 0).putShort((short) 2).putShort((short) 1)
			.put((byte) 32).put((byte) 0x28);
		b.put((byte) 0x80).put(new byte[]{0, (byte) 255, 0, (byte) 255}); // run of 1: green
		b.put((byte) 0x80).put(new byte[]{0, 0, 0, 0});                    // run of 1: clear
		return b.array();
	}

	static final String MTL = String.join("\n",
		"# three materials",
		"newmtl Wood",
		"Kd 0 0 0",
		"map_Kd -s 1 1 1 -clamp on C:\\textures\\wood.bmp",
		"newmtl Glow",
		"Kd 1 0 0",
		"Ks 0.5 0.5 0.5",
		"Ns 100",
		"Ke 0.2 0 0",
		"newmtl Leaf",
		"Kd 1 1 1",
		"map_Kd leaf.tga");
	static final String OBJ = String.join("\n",
		"mtllib parts.mtl",
		"o Thing",
		"v 0 0 0", "v 1 0 0", "v 1 1 0", "v 0 1 0",          // 1-4: a quad in XY
		"vt 0 0", "vt 1 0", "vt 1 1", "vt 0 1",
		"vn 0 0 1",
		"usemtl Wood",
		"f 1/1/1 2/2/1 3/3/1 4/4/1",                           // a quad: 2 triangles
		"v 2 0 0", "v 3 0 0", "v 2 1 0",                        // 5-7
		"usemtl Glow",
		"f -3//1 -2//1 -1//1",                                  // negative indices
		"s off",
		"v 0 0 2", "v 1 0 2", "v 0 0 3",                        // 8-10: flat, no normals: +Y? (x→z order)
		"f 8 10 9",
		"usemtl Leaf",
		"s 1",
		"v 5 0 0", "v 6 0 0", "v 5.5 1 0", "v 5.5 0 -1",       // 11-14: two faces sharing an edge, smoothed
		"f 11 12 13",
		"f 12 14 13");

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-obj");
		Files.write(dir.resolve("thing.obj"), OBJ.getBytes(StandardCharsets.UTF_8));
		Files.write(dir.resolve("parts.mtl"), MTL.getBytes(StandardCharsets.UTF_8));
		Files.write(dir.resolve("wood.bmp"), bmp());
		Files.write(dir.resolve("leaf.tga"), tga());
		GltfReader.Files beside = uri -> { Path f = dir.resolve(uri); return Files.isRegularFile(f) ? Files.readAllBytes(f) : null; };

		check(ObjReader.looksLikeObj(OBJ.getBytes(StandardCharsets.UTF_8)), "an OBJ is recognised");
		check(!ObjReader.looksLikeObj("hello".getBytes(StandardCharsets.UTF_8)), "plain text is not");
		byte[] glb = ObjReader.toGlb(OBJ.getBytes(StandardCharsets.UTF_8), beside);
		check(java.util.Arrays.equals(glb, ObjReader.toGlb(OBJ.getBytes(StandardCharsets.UTF_8), beside)), "the same .glb every time");
		GltfReader.Model m = GltfReader.read(glb, null);
		Render3DScene.Mesh mesh = m.mesh;
		check(m.materialNames.equals(java.util.List.of("Wood", "Glow", "Leaf")), "the MTL's materials, in use order: " + m.materialNames);
		check(mesh.triangleCount() == 2 + 1 + 1 + 2, "the quad as 2 triangles and the rest: " + mesh.triangleCount());

		// the quad: vt turned (OBJ's v 0 at the bottom is glTF's v 1)
		int q = -1;
		for (int i = 0; i < mesh.vertexCount(); i++) if (mesh.positions[i * 3] == 0 && mesh.positions[i * 3 + 1] == 0 && mesh.positions[i * 3 + 2] == 0) q = i;
		check(q >= 0 && near(mesh.uvs[q * 2], 0) && near(mesh.uvs[q * 2 + 1], 1), "vt 0 0 is glTF's 0,1");
		check(near(mesh.normals[q * 3 + 2], 1), "the file's normal is kept");

		// the negative indices: the Glow triangle is at x 2..3
		int glowTri = -1;
		for (int t = 0; t < mesh.triangleCount(); t++) if (mesh.triangleSlots[t] == 1 && glowTri < 0) glowTri = t;
		check(glowTri >= 0 && mesh.positions[mesh.indices[glowTri * 3] * 3] == 2, "negative indices count back from the last vertex");

		// the flat face (s off, no vn): its own normal, facing +Y for 8 10 9 (counter-clockwise from above)
		int flatTri = -1;
		for (int t = 0; t < mesh.triangleCount(); t++) if (mesh.positions[mesh.indices[t * 3] * 3 + 2] == 2) flatTri = t;
		int fv = mesh.indices[flatTri * 3];
		check(near(mesh.normals[fv * 3 + 1], 1), "a face with no group gets its own normal: " + mesh.normals[fv * 3] + "," + mesh.normals[fv * 3 + 1] + "," + mesh.normals[fv * 3 + 2]);

		// the smooth group: the shared vertex 12 (6,0,0) has one normal, between the two faces'
		int shared = 0, sharedVertex = -1;
		for (int i = 0; i < mesh.vertexCount(); i++) if (mesh.positions[i * 3] == 6) { shared++; sharedVertex = i; }
		check(shared == 1, "a smoothed vertex is shared by its faces");
		float nx = mesh.normals[sharedVertex * 3], nz = mesh.normals[sharedVertex * 3 + 2];
		check(Math.abs(nz) > 0.1 && Math.abs(nx) > 0.1 || Math.abs(mesh.normals[sharedVertex * 3 + 1]) > 0.1, "its normal is between the faces'");

		// materials
		Render3DScene.Material wood = mesh.slots.get(0), glow = mesh.slots.get(1), leaf = mesh.slots.get(2);
		check(wood.baseColor[0] == 1 && wood.baseTexture != null, "a black Kd with a texture shows the texture as it is");
		check(wood.baseTexture.argb[0] == 0xffff0000 && wood.baseTexture.argb[1] == 0xff00ff00 && wood.baseTexture.argb[2] == 0xff0000ff,
			"the BMP (found by its name although the MTL gave another machine's path) top row first: " + Integer.toHexString(wood.baseTexture.argb[0]));
		check(!wood.baseTexture.repeat, "-clamp on");
		check(glow.baseColor[0] == 1 && glow.baseColor[1] == 0 && glow.baseTexture == null, "Kd");
		check(Math.abs(glow.roughness - Math.sqrt(2 / 102.0)) < 1e-4 && glow.metallic == 0, "Ns as roughness: " + glow.roughness);
		check(near(glow.emissive[0], 0.2f), "Ke as glow");
		check(leaf.cutout && leaf.baseTexture.argb[0] == 0xff00ff00 && (leaf.baseTexture.argb[1] >>> 24) == 0, "the RLE TGA, its clear texel making a cutout");
		check(new String(glb, StandardCharsets.UTF_8).contains("\"HZ_phong\":{\"Kd\":[1,0,0],\"Ks\":[0.5,0.5,0.5],\"Ns\":100"), "the Phong values are kept");

		// refused
		String bad = null;
		try { ObjReader.toGlb("v 0 0 0\nf 1 2 3\n".getBytes(StandardCharsets.UTF_8), beside); } catch (IllegalArgumentException e) { bad = e.getMessage(); }
		check(bad != null && bad.contains("line 2"), "a face naming a missing vertex: " + bad);
		bad = null;
		try { ObjReader.toGlb("v 0 0 0\n".getBytes(StandardCharsets.UTF_8), beside); } catch (IllegalArgumentException e) { bad = e.getMessage(); }
		check(bad != null && bad.contains("no faces"), "no faces: " + bad);
		// a missing MTL: the model still comes, with plain materials
		GltfReader.Model plain = GltfReader.read(ObjReader.toGlb(OBJ.getBytes(StandardCharsets.UTF_8), uri -> null), null);
		check(plain.mesh.triangleCount() == 6 && plain.mesh.slots.get(0).baseTexture == null, "without its MTL the shape comes with plain materials");

		// ---- in a stack
		Path folder = dir.resolve("Objects.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "create scene3D \"Stage\"");
		CorePlayerTest.msg(sim, "create model3D \"Thing\" from file \"" + dir.resolve("thing.obj") + "\"");
		String asset = answer(sim, "the asset of model3D \"Thing\"");
		check(asset.matches("assets/3d/[0-9a-f]{64}\\.glb") && java.util.Arrays.equals(Files.readAllBytes(folder.resolve(asset)), glb), "the stack keeps the OBJ as that .glb: " + asset);
		check(answer(sim, "the file of model3D \"Thing\"").equals("thing.obj"), "the file it came from");
		check(answer(sim, "the materials of model3D \"Thing\"").equals("Wood\nGlow\nLeaf"), "its materials");
		check(answer(sim, "the roughness of material3D \"Glow\" of model3D \"Thing\"").equals("0.14"), "material3D of an OBJ model");

		// ---- OBJ text (create model3D … from obj): nothing read from disk; the slots say which pictures they want
		HZ.stack().setUserProp("objtext", OBJ);
		HZ.stack().setUserProp("mtltext", MTL);
		HZ.stack().setUserProp("bare", OBJ.replace("mtllib parts.mtl", ""));
		CorePlayerTest.msg(sim, "create model3D \"FromText\" from obj the objText of this stack with mtl the mtlText of this stack");
		check(answer(sim, "the materials of model3D \"FromText\"").equals("Wood\nGlow\nLeaf"), "OBJ text with its MTL text: " + answer(sim, "the materials of model3D \"FromText\""));
		check(answer(sim, "the roughness of material3D \"Glow\" of model3D \"FromText\"").equals("0.14"), "the MTL's values");
		check(answer(sim, "the asset of model3D \"FromText\"").matches("assets/3d/[0-9a-f]{64}\\.glb"), "kept in the stack as a .glb");
		check(answer(sim, "the textureFile of material3D \"Leaf\" of model3D \"FromText\"").equals("leaf.tga"), "the picture a slot wants: " + answer(sim, "the textureFile of material3D \"Leaf\" of model3D \"FromText\""));
		check(answer(sim, "the textured of material3D \"Leaf\" of model3D \"FromText\"").equals("false"), "not loaded: no files are read");
		CorePlayerTest.msg(sim, "create model3D \"NoMtlLine\" from obj the bare of this stack with mtl the mtlText of this stack");
		check(answer(sim, "the materials of model3D \"NoMtlLine\"").equals("Wood\nGlow\nLeaf"), "an MTL given to an OBJ without mtllib");
		CorePlayerTest.msg(sim, "create model3D \"Plain\" from obj the objText of this stack");
		check(answer(sim, "the roughness of material3D 2 of model3D \"Plain\"").equals("0.8"), "without its MTL: plain materials");
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "create model3D \"Bad\" from obj \"v 0 0 0\"");
		boolean refused = false;
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).contains("no faces")) refused = true;
		check(refused && !answer(sim, "the nodes of scene3D 1").contains("Bad"), "not a model: refused, nothing made");
		System.out.println("ObjTest ok");
	}

	private static String answer(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
}
