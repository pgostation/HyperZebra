import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Taking in assets made for game engines (ENGINE-ASSETS-SPEC-ja.md F1): MagicaVoxel, STL and PLY models made into .glb;
 * the readers of Godot's text files, Unity's YAML and tar; the licence guesses and classes (E10: "no redistribution of the
 * material" keeps an asset out); a Godot project's scene into the card's 3D space (primitives with their materials, an
 * instanced glTF, a body folded into its child, lights, the current camera, an Area3D as a trigger that sends enterTrigger3D,
 * WorldEnvironment as the sky colour, a script named on its node); asset packs and a .unitypackage with the ledger, the
 * credits (the assetCredits of this stack), the ledger kept through a save, a reopen and the git text form, and a row going
 * with its asset; hz import --list.
 */
public class EngineAssetsTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static boolean near(float a, float b) { return Math.abs(a - b) < 1e-3f; }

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

	// ------------------------------------------------------------------ fixtures made here

	/** A .vox: one 2x1x1 model (colour 1 at x 0, colour 2 at x 1) and a palette whose colours 1 and 2 are red and blue */
	static byte[] vox(boolean palette) {
		ByteArrayOutputStream kids = new ByteArrayOutputStream();
		chunk(kids, "SIZE", ints(2, 1, 1), null);
		ByteBuffer xyzi = ByteBuffer.allocate(4 + 8).order(ByteOrder.LITTLE_ENDIAN);
		xyzi.putInt(2).put(new byte[]{0, 0, 0, 1}).put(new byte[]{1, 0, 0, 2});
		chunk(kids, "XYZI", xyzi.array(), null);
		if (palette) {
			ByteBuffer rgba = ByteBuffer.allocate(256 * 4);
			for (int i = 0; i < 256; i++) {
				if (i == 0) rgba.put(new byte[]{(byte) 255, 0, 0, (byte) 255});
				else if (i == 1) rgba.put(new byte[]{0, 0, (byte) 255, (byte) 255});
				else rgba.put(new byte[]{9, 9, 9, (byte) 255});
			}
			chunk(kids, "RGBA", rgba.array(), null);
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes("VOX ".getBytes(StandardCharsets.ISO_8859_1));
		out.writeBytes(ints(150));
		chunk(out, "MAIN", new byte[0], kids.toByteArray());
		return out.toByteArray();
	}
	private static byte[] ints(int... v) {
		ByteBuffer b = ByteBuffer.allocate(v.length * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (int x : v) b.putInt(x);
		return b.array();
	}
	private static void chunk(ByteArrayOutputStream o, String id, byte[] content, byte[] children) {
		o.writeBytes(id.getBytes(StandardCharsets.ISO_8859_1));
		o.writeBytes(ints(content.length, children == null ? 0 : children.length));
		o.writeBytes(content);
		if (children != null) o.writeBytes(children);
	}

	/** A binary STL of one triangle in millimetres, in the XY plane (Z up) */
	static byte[] stl() {
		ByteBuffer b = ByteBuffer.allocate(84 + 50).order(ByteOrder.LITTLE_ENDIAN);
		b.put(new byte[80]).putInt(1);
		b.putFloat(0).putFloat(0).putFloat(1);
		b.putFloat(0).putFloat(0).putFloat(0);
		b.putFloat(100).putFloat(0).putFloat(0);
		b.putFloat(0).putFloat(100).putFloat(0);
		b.putShort((short) 0);
		return b.array();
	}

	/** A Godot 4 scene of the room (§4.4) */
	static final String SCENE = String.join("\n",
		"[gd_scene load_steps=8 format=3 uid=\"uid://b1room\"]",
		"",
		"[ext_resource type=\"PackedScene\" uid=\"uid://c2crate\" path=\"res://models/crate.glb\" id=\"1_crate\"]",
		"[ext_resource type=\"Script\" path=\"res://scripts/goal.gd\" id=\"2_goal\"]",
		"[ext_resource type=\"Texture2D\" path=\"res://textures/brick.png\" id=\"3_brick\"]",
		"",
		"[sub_resource type=\"BoxMesh\" id=\"BoxMesh_floor\"]",
		"size = Vector3(4, 0.2, 4)",
		"",
		"[sub_resource type=\"StandardMaterial3D\" id=\"Mat_red\"]",
		"albedo_color = Color(1, 0, 0, 1)",
		"metallic = 0.25",
		"roughness = 0.5",
		"albedo_texture = ExtResource(\"3_brick\")",
		"",
		"[sub_resource type=\"SphereMesh\" id=\"Ball\"]",
		"radius = 0.3",
		"",
		"[sub_resource type=\"BoxShape3D\" id=\"GoalShape\"]",
		"size = Vector3(1, 2, 1)",
		"",
		"[sub_resource type=\"Environment\" id=\"Env\"]",
		"background_mode = 1",
		"background_color = Color(0.2, 0.4, 0.6, 1)",
		"",
		"[node name=\"Room\" type=\"Node3D\"]",
		"",
		"[node name=\"Floor\" type=\"MeshInstance3D\" parent=\".\"]",
		"transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, -0.1, 0)",
		"mesh = SubResource(\"BoxMesh_floor\")",
		"surface_material_override/0 = SubResource(\"Mat_red\")",
		"",
		"[node name=\"Crate\" parent=\".\" instance=ExtResource(\"1_crate\")]",
		"transform = Transform3D(0, 0, 1, 0, 1, 0, -1, 0, 0, 1.5, 0, 0)",
		"",
		"[node name=\"Body\" type=\"StaticBody3D\" parent=\".\"]",
		"transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, -1, 0, 0)",
		"",
		"[node name=\"Ball\" type=\"MeshInstance3D\" parent=\"Body\"]",
		"transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0.5, 0)",
		"mesh = SubResource(\"Ball\")",
		"",
		"[node name=\"Sun\" type=\"DirectionalLight3D\" parent=\".\"]",
		"transform = Transform3D(1, 0, 0, 0, 0.5, 0.866025, 0, -0.866025, 0.5, 0, 4, 0)",
		"light_color = Color(1, 0.9, 0.8, 1)",
		"light_energy = 1.5",
		"shadow_enabled = true",
		"",
		"[node name=\"Lamp\" type=\"OmniLight3D\" parent=\".\"]",
		"transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 2, 0)",
		"omni_range = 7.5",
		"",
		"[node name=\"View\" type=\"Camera3D\" parent=\".\"]",
		"transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1.5, 6)",
		"current = true",
		"fov = 60.0",
		"",
		"[node name=\"Goal\" type=\"Area3D\" parent=\".\"]",
		"transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1, -2)",
		"script = ExtResource(\"2_goal\")",
		"",
		"[node name=\"CollisionShape3D\" type=\"CollisionShape3D\" parent=\"Goal\"]",
		"shape = SubResource(\"GoalShape\")",
		"",
		"[node name=\"Sparks\" type=\"GPUParticles3D\" parent=\".\"]",
		"",
		"[node name=\"WorldEnvironment\" type=\"WorldEnvironment\" parent=\".\"]",
		"environment = SubResource(\"Env\")",
		"",
		"[connection signal=\"body_entered\" from=\"Goal\" to=\"Goal\" method=\"_on_body_entered\"]",
		"");

	static byte[] png(int argb) {
		HzImage img = new HzImage(2, 2);
		java.util.Arrays.fill(img.argb, argb);
		return HzPng.encode(img);
	}
	static byte[] wav() {
		int n = 800;
		ByteBuffer b = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes(StandardCharsets.ISO_8859_1)).putInt(36 + n * 2).put("WAVE".getBytes(StandardCharsets.ISO_8859_1));
		b.put("fmt ".getBytes(StandardCharsets.ISO_8859_1)).putInt(16).putShort((short) 1).putShort((short) 1).putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16);
		b.put("data".getBytes(StandardCharsets.ISO_8859_1)).putInt(n * 2);
		for (int i = 0; i < n; i++) b.putShort((short) (Math.sin(i / 4.0) * 8000));
		return b.array();
	}
	static final String OBJ = "o Rock\nv 0 0 0\nv 1 0 0\nv 0 1 0\nv 0 0 1\nf 1 3 2\nf 1 2 4\nf 1 4 3\nf 2 3 4\n";

	static void write(Path p, byte[] b) throws Exception { Files.createDirectories(p.getParent()); Files.write(p, b); }
	static void write(Path p, String s) throws Exception { write(p, s.getBytes(StandardCharsets.UTF_8)); }

	static void zip(Path zip, Path folder) throws Exception {
		try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip));
		     java.util.stream.Stream<Path> w = Files.walk(folder)) {
			for (Path p : (Iterable<Path>) w.sorted()::iterator) {
				if (Files.isDirectory(p)) continue;
				z.putNextEntry(new java.util.zip.ZipEntry(folder.relativize(p).toString().replace('\\', '/')));
				z.write(Files.readAllBytes(p));
				z.closeEntry();
			}
		}
	}

	/** A .unitypackage (tar.gz of GUID folders) holding the files given (path → bytes) */
	static byte[] unitypackage(Map<String, byte[]> files) throws Exception {
		ByteArrayOutputStream raw = new ByteArrayOutputStream();
		int k = 0;
		for (Map.Entry<String, byte[]> e : files.entrySet()) {
			String guid = String.format("%032x", ++k);
			tarFile(raw, guid + "/pathname", e.getKey().getBytes(StandardCharsets.UTF_8));
			tarFile(raw, guid + "/asset", e.getValue());
			tarFile(raw, guid + "/asset.meta", ("fileFormatVersion: 2\nguid: " + guid + "\n").getBytes(StandardCharsets.UTF_8));
		}
		raw.write(new byte[1024]);
		ByteArrayOutputStream gz = new ByteArrayOutputStream();
		try (java.util.zip.GZIPOutputStream g = new java.util.zip.GZIPOutputStream(gz)) { g.write(raw.toByteArray()); }
		return gz.toByteArray();
	}
	private static void tarFile(ByteArrayOutputStream o, String name, byte[] data) {
		byte[] h = new byte[512];
		byte[] n = name.getBytes(StandardCharsets.UTF_8);
		System.arraycopy(n, 0, h, 0, n.length);
		put(h, 100, "0000644");
		put(h, 108, "0000000");
		put(h, 116, "0000000");
		put(h, 124, String.format("%011o", data.length));
		put(h, 136, "00000000000");
		h[156] = '0';
		put(h, 257, "ustar");
		h[263] = '0'; h[264] = '0';
		for (int i = 148; i < 156; i++) h[i] = ' ';
		int sum = 0;
		for (byte x : h) sum += x & 255;
		put(h, 148, String.format("%06o", sum));
		h[154] = 0; h[155] = ' ';
		o.writeBytes(h);
		o.writeBytes(data);
		o.writeBytes(new byte[(512 - data.length % 512) % 512]);
	}
	private static void put(byte[] h, int at, String s) { byte[] b = s.getBytes(StandardCharsets.US_ASCII); System.arraycopy(b, 0, h, at, b.length); }

	public static void main(String[] args) throws Exception {
		PCARD.language = "en";
		Path dir = Files.createTempDirectory("hz-engine");

		// ---- MagicaVoxel
		check(VoxReader.defaultPalette()[1] == 0xffffffff && VoxReader.defaultPalette()[215] == 0xff000033
			&& VoxReader.defaultPalette()[216] == 0xffee0000 && VoxReader.defaultPalette()[255] == 0xff111111, "MagicaVoxel's default palette");
		check(java.util.Arrays.equals(VoxReader.rotation(4), new int[]{1, 0, 0, 0, 1, 0, 0, 0, 1}), "rotation byte 4 is no turn");
		byte[] voxGlb = VoxReader.toGlb(vox(true));
		check(java.util.Arrays.equals(voxGlb, VoxReader.toGlb(vox(true))), "the same .glb every time");
		GltfReader.Model vm = GltfReader.read(voxGlb, null);
		check(vm.mesh.triangleCount() == 20, "two voxels side by side: their 10 outer faces: " + vm.mesh.triangleCount());
		float[] vb = vm.mesh.bounds();
		check(near(vb[0], -0.1f) && near(vb[3], 0.1f) && near(vb[1], 0) && near(vb[4], 0.1f) && near(vb[2], -0.05f) && near(vb[5], 0.05f),
			"0.1 m voxels, centred, standing on y 0: " + java.util.Arrays.toString(vb));
		Render3DScene.Texture vt = vm.mesh.slots.get(0).baseTexture;
		check(vt != null && !vt.smooth, "the palette texture, sampled without smoothing");
		boolean red = false, blue = false;
		for (int i = 0; i < vm.mesh.vertexCount(); i++) {
			float u = vm.mesh.uvs[i * 2], v = vm.mesh.uvs[i * 2 + 1];
			int c = vt.argb[Math.min(vt.height - 1, (int) (v * vt.height)) * vt.width + Math.min(vt.width - 1, (int) (u * vt.width))];
			if (vm.mesh.positions[i * 3] < -0.05f) red |= c == 0xffff0000;
			if (vm.mesh.positions[i * 3] > 0.05f) blue |= c == 0xff0000ff;
		}
		check(red && blue, "each voxel shows its palette colour");
		GltfReader.read(VoxReader.toGlb(vox(false)), null); // (no RGBA chunk: the default palette)

		// ---- STL
		GltfReader.Model sm = GltfReader.read(StlReader.toGlb(stl()), null);
		float[] sb = sm.mesh.bounds();
		check(sm.mesh.triangleCount() == 1 && near(sb[3], 0.1f) && near(sb[2], -0.1f) && near(sb[4], 0) && near(sb[1], 0),
			"millimetres to metres, Z up to Y up: " + java.util.Arrays.toString(sb));
		check(near(sm.mesh.normals[1], 1), "its normal from the corners (Y up): " + sm.mesh.normals[1]);
		String ascii = "solid t\nfacet normal 0 0 0\nouter loop\nvertex 0 0 0\nvertex 10 0 0\nvertex 0 10 0\nendloop\nendfacet\nendsolid t\n";
		check(StlReader.looksLikeStl(ascii.getBytes(StandardCharsets.US_ASCII), "a.stl"), "an ASCII STL is recognised");
		check(GltfReader.read(StlReader.toGlb(ascii.getBytes(StandardCharsets.US_ASCII)), null).mesh.triangleCount() == 1, "an ASCII STL reads");

		// ---- PLY
		String ply = String.join("\n", "ply", "format ascii 1.0", "element vertex 4", "property float x", "property float y", "property float z",
			"property uchar red", "property uchar green", "property uchar blue", "element face 1", "property list uchar int vertex_indices", "end_header",
			"0 0 0 255 0 0", "1 0 0 255 0 0", "1 1 0 0 255 0", "0 1 0 0 255 0", "4 0 1 2 3", "");
		GltfReader.Model pm = GltfReader.read(PlyReader.toGlb(ply.getBytes(StandardCharsets.US_ASCII), null), null);
		check(pm.mesh.triangleCount() == 2, "a quad fanned into 2 triangles");
		Render3DScene.Texture pt = pm.mesh.slots.get(0).baseTexture;
		check(pt != null && pt.argb[0] == 0xffff0000 && pt.argb[1] == 0xff00ff00, "the vertex colours as a palette");
		ByteBuffer bin = ByteBuffer.allocate(3 * 12 + 1 + 12).order(ByteOrder.LITTLE_ENDIAN);
		bin.putFloat(0).putFloat(0).putFloat(0).putFloat(2).putFloat(0).putFloat(0).putFloat(0).putFloat(2).putFloat(0);
		bin.put((byte) 3).putInt(0).putInt(1).putInt(2);
		byte[] head = String.join("\n", "ply", "format binary_little_endian 1.0", "element vertex 3", "property float x", "property float y", "property float z",
			"element face 1", "property list uchar int vertex_index", "end_header", "").getBytes(StandardCharsets.US_ASCII);
		byte[] binPly = new byte[head.length + bin.capacity()];
		System.arraycopy(head, 0, binPly, 0, head.length);
		System.arraycopy(bin.array(), 0, binPly, head.length, bin.capacity());
		GltfReader.Model pb = GltfReader.read(PlyReader.toGlb(binPly, null), null);
		check(pb.mesh.triangleCount() == 1 && near(pb.mesh.bounds()[3], 2), "a binary PLY");
		String bad = null;
		try { PlyReader.toGlb("ply\nformat ascii 1.0\nelement vertex 1\nproperty float x\nproperty float y\nproperty float z\nend_header\n0 0 0\n".getBytes(StandardCharsets.US_ASCII), null); }
		catch (IllegalArgumentException e) { bad = e.getMessage(); }
		check(bad != null && bad.contains("point clouds"), "a point cloud is refused: " + bad);

		// ---- Godot's text, Unity's YAML
		List<GodotText.Section> secs = GodotText.parse(SCENE);
		check(secs.get(0).tag.equals("gd_scene") && "3".equals(secs.get(0).attr("format")), "the header section: " + secs.get(0));
		GodotText.Section floor = null;
		for (GodotText.Section s : secs) if ("Floor".equals(s.attr("name"))) floor = s;
		check(floor != null && floor.props.get("mesh") instanceof GodotText.Call c && c.name.equals("SubResource") && c.first().equals("BoxMesh_floor"), "SubResource(\"…\")");
		List<GodotText.Section> odd = GodotText.parse("[resource]\na = [1, \"two\", {\"k\": Vector2(1, 2)}]\nb = &\"name\"\nc = Array[int]([3, 4])\nd = \"say \\\"hi\\\"\"\n");
		Map<String, Object> rp = odd.get(0).props;
		check(rp.get("a") instanceof List<?> l && l.size() == 3 && l.get(1).equals("two") && l.get(2) instanceof Map, "arrays and dictionaries: " + rp.get("a"));
		check("name".equals(rp.get("b")) && rp.get("c") instanceof GodotText.Call tc && tc.name.equals("Array[int]") && "say \"hi\"".equals(rp.get("d")), "names, typed arrays, escapes: " + rp);
		String prefab = String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:", "--- !u!1 &100", "GameObject:", "  m_Name: Door",
			"  m_Component:", "  - component: {fileID: 400}", "  - component: {fileID: 2300}", "--- !u!4 &400", "Transform:",
			"  m_LocalPosition: {x: 1, y: 2.5, z: -3}", "  m_Children: []", "  m_Father: {fileID: 0}", "");
		List<UnityYaml.Document> docs = UnityYaml.documents(prefab);
		check(docs.size() == 2 && docs.get(0).classId == 1 && docs.get(0).fileId == 100 && docs.get(0).type.equals("GameObject")
			&& "Door".equals(docs.get(0).body.get("m_Name")), "Unity documents: " + docs.size());
		check(docs.get(0).body.get("m_Component") instanceof List<?> comps && comps.size() == 2
			&& "2300".equals(UnityYaml.text(comps.get(1), "component", "fileID")), "a list of maps with flow maps: " + docs.get(0).body);
		check("2.5".equals(UnityYaml.text(docs.get(1).body, "m_LocalPosition", "y")) && docs.get(1).body.get("m_Children") instanceof List, "flow maps and lists");

		// ---- licences
		check(AssetLicenses.guess("Creative Commons Zero, CC0 1.0 Universal").klass.equals(AssetLicenses.FREE), "CC0");
		check(AssetLicenses.guess("Licensed under Creative Commons Attribution 4.0 International").license.equals("CC-BY-4.0"), "CC BY");
		check(AssetLicenses.guess("Attribution-ShareAlike 3.0").license.equals("CC-BY-SA-3.0"), "CC BY-SA");
		check(AssetLicenses.guess("MIT License\nPermission is hereby granted, free of charge, to any person").license.equals("MIT"), "MIT");
		check(AssetLicenses.guess("Attribution-NonCommercial 4.0").klass.equals(AssetLicenses.NONCOMMERCIAL), "NC");
		check(AssetLicenses.guess("当サイトの素材は無料で使えます。素材そのものの再配布は禁止です。").klass.equals(AssetLicenses.NOT_TAKEN), "素材の再配布禁止 keeps it out (E10)");
		check(AssetLicenses.guess("You may use them in games, but you may not redistribute the assets as is.").klass.equals(AssetLicenses.NOT_TAKEN), "no redistribution as is (E10)");
		check(AssetLicenses.guess("Unity Asset Store End User License Agreement").klass.equals(AssetLicenses.NOT_TAKEN), "the Asset Store EULA");
		check(AssetLicenses.guess("Apache License\nVersion 2.0\n4. Redistribution. You may reproduce and distribute copies of the Work").license.equals("Apache-2.0"),
			"Apache's own Redistribution clause is no ban");
		check(!AssetLicenses.guess("hello").known(), "no licence words: unknown");
		check(AssetLicenses.author("Author: Kenji Sato\nLicense: CC-BY").equals("Kenji Sato"), "an author named");

		// ---- the stack
		Path folder = dir.resolve("Assets.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");

		// a Godot project (CC0 by its LICENSE)
		Path godot = dir.resolve("room-project");
		write(godot.resolve("project.godot"), "; Engine configuration file.\nconfig_version=5\n\n[application]\nconfig/name=\"Room\"\n");
		write(godot.resolve("LICENSE.txt"), "CC0 1.0 Universal (Creative Commons Zero)\n");
		write(godot.resolve("models/crate.glb"), ObjReader.toGlb(OBJ.getBytes(StandardCharsets.UTF_8), null));
		write(godot.resolve("textures/brick.png"), png(0xffaa5533));
		write(godot.resolve("scripts/goal.gd"), "extends Area3D\nfunc _on_body_entered(b):\n\tprint(b)\n");
		write(godot.resolve("main.tscn"), SCENE);
		write(godot.resolve(".godot/imported/crate.glb-123.scn"), new byte[]{1, 2, 3});
		try (EnginePackage pkg = EnginePackage.open(godot.toFile())) {
			check(pkg.kind == EnginePackage.Kind.GODOT_PROJECT, "a Godot project");
			check(pkg.entry("main.tscn") != null && pkg.entry("main.tscn").license.license.equals("CC0-1.0"), "its scene, CC0 by the project's LICENSE");
			check(pkg.entry("scripts/goal.gd") != null && !pkg.entry("scripts/goal.gd").takenIn(), "a script is listed, not taken in");
			for (EnginePackage.Entry e : pkg.entries) check(!e.path.startsWith(".godot"), "Godot's own imported files are not listed: " + e.path);
		}
		msg(sim, "importAssets3D \"" + godot.resolve("main.tscn").getParent() + "\"");
		String report = fn(sim, "it");
		check(report.contains("main.tscn") && report.contains("nodes in the 3D space"), "the report: " + report);
		OStack st = HZ.stack();
		check(fn(sim, "the primitive of model3D \"Floor\"").equals("box 2,0.1,2"), "a BoxMesh: " + fn(sim, "the primitive of model3D \"Floor\""));
		check(fn(sim, "the position of model3D \"Floor\"").equals("0,-0.1,0"), "its place: " + fn(sim, "the position of model3D \"Floor\""));
		check(fn(sim, "the color of model3D \"Floor\"").equals("255,0,0"), "its StandardMaterial3D's colour: " + fn(sim, "the color of model3D \"Floor\""));
		check(fn(sim, "the metallic of model3D \"Floor\"").equals("0.25") && fn(sim, "the roughness of model3D \"Floor\"").equals("0.5"), "metallic and roughness");
		check(fn(sim, "the texture of model3D \"Floor\"").matches("assets/3d/[0-9a-f]{64}\\.png"), "its albedo texture: " + fn(sim, "the texture of model3D \"Floor\""));
		check(fn(sim, "the asset of model3D \"Crate\"").matches("assets/3d/[0-9a-f]{64}\\.glb"), "the instanced glTF scene is a model from its file");
		check(fn(sim, "the rotation of model3D \"Crate\"").equals("0,90,0") && fn(sim, "the position of model3D \"Crate\"").equals("1.5,0,0"),
			"its Transform3D: " + fn(sim, "the rotation of model3D \"Crate\"") + " / " + fn(sim, "the position of model3D \"Crate\""));
		check(fn(sim, "the position of model3D \"Ball\"").equals("-1,0.5,0"), "a body folded into its child, its place kept: " + fn(sim, "the position of model3D \"Ball\""));
		check(fn(sim, "the primitive of model3D \"Ball\"").startsWith("sphere 0.3,"), "a SphereMesh");
		check(fn(sim, "the lightType of light3D \"Sun\"").equals("directional") && fn(sim, "the intensity of light3D \"Sun\"").equals("1.5")
			&& fn(sim, "the shadows of light3D \"Sun\"").equals("true"), "a DirectionalLight3D");
		check(fn(sim, "the lightType of light3D \"Lamp\"").equals("point") && fn(sim, "the range of light3D \"Lamp\"").equals("7.5"), "an OmniLight3D");
		check(fn(sim, "the camera of this card").equals("View") && fn(sim, "the fieldOfView of camera3D \"View\"").equals("60"), "the current Camera3D: " + fn(sim, "the camera of this card"));
		check(fn(sim, "the trigger of model3D \"Goal\"").equals("true") && fn(sim, "the visible of model3D \"Goal\"").equals("false")
			&& fn(sim, "the primitive of model3D \"Goal\"").equals("box 0.5,1,0.5"), "an Area3D's shape is a hidden trigger named after the area");
		check(fn(sim, "the engineScript3D of model3D \"Goal\"").equals("scripts/goal.gd"), "the area's script named on it");
		check(fn(sim, "the skyColor of this card").equals("51,102,153"), "WorldEnvironment's colour: " + fn(sim, "the skyColor of this card"));
		check(report.contains("physics bodies"), "what was left is told: " + report);
		// (a GPUParticles3D is an emitter3D since PARTICLE-3D-SPEC-ja.md stage 4; without its process material, named as near)
		check(fn(sim, "the emitRate of emitter3D \"Sparks\"").length() > 0 && report.contains("the particles of Sparks have near values for: process_material"),
			"the particles taken in: " + report);
		// the trigger works: the camera walks into it
		msg(sim, "set the script of this card to \"on enterTrigger3D t\" & return & \"set the uIn of this card to the name of t\" & return & \"end enterTrigger3D\"");
		msg(sim, "set the position of camera3D \"View\" to 0,1,-2");
		sim.turns(10);
		check(fn(sim, "the uIn of this card").contains("Goal"), "enterTrigger3D from the Area3D's trigger: " + fn(sim, "the uIn of this card"));
		check(fn(sim, "the assetCredits of this stack").isEmpty(), "CC0 wants no credit");
		AssetLedger led = AssetLedger.of(st, false);
		check(led != null && led.rows.size() == 2 && led.rows.get(0).license.equals("CC0-1.0") && led.rows.get(0).klass.equals("A"),
			"the crate and the brick texture in the ledger: " + (led == null ? "none" : led.rows.size()));
		check(led.rows.get(0).source.endsWith("textures/brick.png") || led.rows.get(1).source.endsWith("textures/brick.png"), "its source");
		check(led.texts.size() == 1 && led.texts.values().iterator().next().contains("CC0"), "the licence document kept once");

		// an asset pack ZIP with CC BY: a model, a picture and a sound, credited
		Path pack = dir.resolve("pack");
		write(pack.resolve("Nice Pack/License.txt"), "Nice Pack\nAuthor: Kenji Sato\nCreative Commons Attribution 4.0 International (CC BY 4.0)\n");
		write(pack.resolve("Nice Pack/Models/rock.vox"), vox(true));
		write(pack.resolve("Nice Pack/Textures/grass.png"), png(0xff22aa22));
		write(pack.resolve("Nice Pack/Sounds/jump.wav"), wav());
		write(pack.resolve("Nice Pack/Models/tree.fbx"), new byte[]{1, 2, 3});
		zip(dir.resolve("nicepack.zip"), pack);
		msg(sim, "importAssets3D \"" + dir.resolve("nicepack.zip") + "\"");
		report = fn(sim, "it");
		check(report.contains("Models/rock.vox") && report.contains("model3D \"rock\""), "the voxel model taken in: " + report);
		check(report.contains("tree.fbx") && report.contains("Cannot use the model"), "a broken FBX is left with the reason: " + report);
		String rockCard = fn(sim, "the short id of this card");
		check(st.rsrc.findByNameAll("grass", "ICON") != null && st.rsrc.findByNameAll("jump", "SND") != null, "the picture and the sound as resources");
		check(fn(sim, "the assetCredits of this stack").equals("rock by Kenji Sato (CC-BY-4.0)\njump by Kenji Sato (CC-BY-4.0)\ngrass by Kenji Sato (CC-BY-4.0)"),
			"the credits: " + fn(sim, "the assetCredits of this stack"));

		// "no redistribution of the material" (E10) and no licence at all
		Path banned = dir.resolve("banned");
		write(banned.resolve("readme.txt"), "フリー素材です。ゲームに使えます。素材そのものの再配布は禁止です。");
		write(banned.resolve("coin.png"), png(0xffffdd00));
		msg(sim, "importAssets3D \"" + banned + "\"");
		report = fn(sim, "it");
		check(report.startsWith("left") && report.contains("keeps it out"), "kept out: " + report);
		check(st.rsrc.findByNameAll("coin", "ICON") == null, "nothing of it was taken in");
		msg(sim, "importAssets3D \"" + banned + "\" with license \"CC0-1.0\"");
		check(st.rsrc.findByNameAll("coin", "ICON") == null, "a licence given does not override what the documents say");
		Path none = dir.resolve("mine");
		write(none.resolve("star.png"), png(0xffffffff));
		msg(sim, "importAssets3D \"" + none + "\"");
		check(fn(sim, "it").contains("choose its licence"), "no licence: not taken in: " + fn(sim, "it"));
		msg(sim, "importAssets3D \"" + none + "\" with license \"Own work\"");
		check(st.rsrc.findByNameAll("star", "ICON") != null, "with its licence given it is");

		// a .unitypackage: paths from the GUID folders, a script not taken in, a file outside refused
		Map<String, byte[]> files = new java.util.LinkedHashMap<>();
		files.put("Assets/Rocks/LICENSE.txt", "CC0 1.0 Universal\n".getBytes(StandardCharsets.UTF_8));
		files.put("Assets/Rocks/stone.obj", OBJ.getBytes(StandardCharsets.UTF_8));
		files.put("Assets/Rocks/Spin.cs", "using UnityEngine;".getBytes(StandardCharsets.UTF_8));
		Path upkg = dir.resolve("Rocks.unitypackage");
		Files.write(upkg, unitypackage(files));
		try (EnginePackage pkg = EnginePackage.open(upkg.toFile())) {
			check(pkg.kind == EnginePackage.Kind.UNITY_PACKAGE && pkg.guids.size() == 3 && pkg.guids.containsValue("Assets/Rocks/stone.obj"), "the GUID folders: " + pkg.guids);
			check(pkg.entry("Assets/Rocks/stone.obj").license.license.equals("CC0-1.0") && !pkg.entry("Assets/Rocks/Spin.cs").takenIn(), "its entries");
		}
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "importAssets3D \"" + upkg + "\" into background");
		check(fn(sim, "it").contains("model3D \"stone\""), "into the background's 3D space: " + fn(sim, "it"));
		Map<String, byte[]> evil = new java.util.LinkedHashMap<>();
		evil.put("../../evil.txt", new byte[]{1});
		Path epkg = dir.resolve("Evil.unitypackage");
		Files.write(epkg, unitypackage(evil));
		String refused = null;
		try (EnginePackage pkg = EnginePackage.open(epkg.toFile())) { /* opened */ } catch (java.io.IOException e) { refused = e.getMessage(); }
		check(refused != null && refused.contains("outside"), "a file outside the package is refused: " + refused);
		check(!Files.exists(dir.resolve("evil.txt")) && !Files.exists(dir.getParent().resolve("evil.txt")), "and nothing was written there");
		// a package Unity's Asset Store window downloaded
		Path store = dir.resolve("Asset Store-5.x").resolve("Publisher").resolve("Rocks.unitypackage");
		Files.createDirectories(store.getParent());
		Files.write(store, unitypackage(files));
		try (EnginePackage pkg = EnginePackage.open(store.toFile())) {
			check(pkg.entry("Assets/Rocks/stone.obj").license.klass.equals(AssetLicenses.NOT_TAKEN), "an Asset Store download is kept out (E10)");
		}

		// ---- saved, opened again, in the git text form
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(xml.contains("<assetLedger>") && xml.contains("license=\"CC-BY-4.0\"") && xml.contains("Kenji Sato"), "the ledger in the stack's XML");
		Map<String, byte[]> text = StackText.split(xml.getBytes(StandardCharsets.UTF_8));
		byte[] again = StackText.assemble(text::get);
		check(new String(again, StandardCharsets.UTF_8).contains("<assetLedger>") && new String(again, StandardCharsets.UTF_8).equals(StackText.canonical(xml.getBytes(StandardCharsets.UTF_8))),
			"the git text form keeps the ledger");
		PlayerSim sim2 = PlayerSim.open(folder.toString());
		check(fn(sim2, "the assetCredits of this stack").contains("rock by Kenji Sato (CC-BY-4.0)"), "the ledger read again");
		// a row goes with its asset (a later session's save)
		msg(sim2, "go card id " + rockCard);
		msg(sim2, "delete model3D \"rock\"");
		check(XMLwrite.withoutAutosave(HZ.stack()).saveStackNow(), "saved again");
		PlayerSim sim3 = PlayerSim.open(folder.toString());
		check(XMLwrite.withoutAutosave(HZ.stack()).saveStackNow(), "saved in a third session");
		String after = fn(sim3, "the assetCredits of this stack");
		check(!after.contains("rock by") && after.contains("grass by"), "the deleted model's row went, the others stayed: " + after);

		// ---- hz import --list
		java.io.PrintStream was = System.out;
		ByteArrayOutputStream listed = new ByteArrayOutputStream();
		System.setOut(new java.io.PrintStream(listed, true, StandardCharsets.UTF_8));
		int code;
		try { code = HzImport.main(new String[]{dir.resolve("nicepack.zip").toString(), "--list"}); } finally { System.setOut(was); }
		String l = listed.toString(StandardCharsets.UTF_8);
		check(code == HzCli.OK && l.contains("Models/rock.vox\tmodel\tCC-BY-4.0\tB\t"), "hz import --list: " + l);
		System.out.println("EngineAssetsTest OK");
	}
}
