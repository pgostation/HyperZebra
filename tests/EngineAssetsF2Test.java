import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Game-engine assets, F2 (ENGINE-ASSETS-SPEC-ja.md §4.1-§4.4, §13.2): FBX (ASCII, binary 7.4 and 7.5 with zlib arrays) made into
 * .glb - units, Z-up files made Y up, FBX's pivots and pre-rotation, materials with a texture, a skinned mesh whose two clips
 * pose as the matrices say; one mesh of an FBX as Unity keeps it (mirrored); Unity prefabs into the card's 3D space and a
 * template3D (Unity's left-handed transforms, a built-in cube with a .mat's colour, finish and texture, a trigger collider, a
 * script named, an empty holder, an FBX mesh by the model importer's name table, a Variant's changes, a nested prefab), a
 * second model made from the template with its nodes; VRM avatars' own terms (E10 keeps "no redistribution" out).
 */
public class EngineAssetsF2Test {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static boolean near(float a, float b) { return Math.abs(a - b) < 2e-3f; }
	private static String fn(PlayerSim sim, String e) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + e);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + e + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}

	// ------------------------------------------------------------------ FBX fixtures

	static String global(int up, int upSign, int front, int frontSign, double unit) {
		return String.join("\n", "GlobalSettings:  {", "\tVersion: 1000", "\tProperties70:  {",
			"\t\tP: \"UpAxis\", \"int\", \"Integer\", \"\"," + up, "\t\tP: \"UpAxisSign\", \"int\", \"Integer\", \"\"," + upSign,
			"\t\tP: \"FrontAxis\", \"int\", \"Integer\", \"\"," + front, "\t\tP: \"FrontAxisSign\", \"int\", \"Integer\", \"\"," + frontSign,
			"\t\tP: \"CoordAxis\", \"int\", \"Integer\", \"\",0", "\t\tP: \"CoordAxisSign\", \"int\", \"Integer\", \"\",1",
			"\t\tP: \"UnitScaleFactor\", \"double\", \"Number\", \"\"," + unit, "\t}", "}", "");
	}
	static final String HEAD = "; FBX 7.4.0 project file\nFBXHeaderExtension:  {\n\tFBXHeaderVersion: 1003\n\tFBXVersion: 7400\n}\n";

	/** A quad 100 x 100 cm in XY, the model moved 100 cm along x, a red material with brick.png */
	static String box(String globals) {
		return HEAD + globals + String.join("\n",
			"Objects:  {",
			"\tGeometry: 10, \"Geometry::Quad\", \"Mesh\" {",
			"\t\tVertices: *12 {", "\t\t\ta: 0,0,0,100,0,0,100,100,0,0,100,0", "\t\t}",
			"\t\tPolygonVertexIndex: *4 {", "\t\t\ta: 0,1,2,-4", "\t\t}",
			"\t\tLayerElementNormal: 0 {", "\t\t\tMappingInformationType: \"ByPolygonVertex\"", "\t\t\tReferenceInformationType: \"Direct\"",
			"\t\t\tNormals: *12 { a: 0,0,1,0,0,1,0,0,1,0,0,1 }", "\t\t}",
			"\t\tLayerElementUV: 0 {", "\t\t\tMappingInformationType: \"ByPolygonVertex\"", "\t\t\tReferenceInformationType: \"IndexToDirect\"",
			"\t\t\tUV: *8 { a: 0,0,1,0,1,1,0,1 }", "\t\t\tUVIndex: *4 { a: 0,1,2,3 }", "\t\t}",
			"\t\tLayerElementMaterial: 0 {", "\t\t\tMappingInformationType: \"AllSame\"", "\t\t\tReferenceInformationType: \"IndexToDirect\"",
			"\t\t\tMaterials: *1 { a: 0 }", "\t\t}",
			"\t}",
			"\tModel: 20, \"Model::Box\", \"Mesh\" {", "\t\tProperties70:  {", "\t\t\tP: \"Lcl Translation\", \"Lcl Translation\", \"\", \"A\",100,0,0", "\t\t}", "\t}",
			"\tMaterial: 30, \"Material::Red\", \"\" {", "\t\tProperties70:  {", "\t\t\tP: \"DiffuseColor\", \"Color\", \"\", \"A\",1,0,0", "\t\t}", "\t}",
			"\tTexture: 40, \"Texture::Brick\", \"\" {", "\t\tRelativeFilename: \"C:\\\\work\\\\brick.png\"", "\t}",
			"}",
			"Connections:  {", "\tC: \"OO\",20,0", "\tC: \"OO\",10,20", "\tC: \"OO\",30,20", "\tC: \"OP\",40,30, \"DiffuseColor\"", "}", "");
	}

	/** A bone chain (Root, Bone 100 cm up) and a quad at 150-170 cm skinned to Bone; clips Bend (Bone 0→90° about Z) and Lift (Root up 100 cm) */
	static String skinned() {
		String sec = "46186158000";
		return HEAD + global(1, 1, 2, 1, 1) + String.join("\n",
			"Objects:  {",
			"\tModel: 100, \"Model::Root\", \"LimbNode\" {", "\t}",
			"\tModel: 101, \"Model::Bone\", \"LimbNode\" {", "\t\tProperties70:  {", "\t\t\tP: \"Lcl Translation\", \"Lcl Translation\", \"\", \"A\",0,100,0", "\t\t}", "\t}",
			"\tModel: 102, \"Model::Flag\", \"Mesh\" {", "\t}",
			"\tGeometry: 110, \"Geometry::Flag\", \"Mesh\" {",
			"\t\tVertices: *12 { a: 0,150,0,10,150,0,10,170,0,0,170,0 }",
			"\t\tPolygonVertexIndex: *4 { a: 0,1,2,-4 }",
			"\t}",
			"\tDeformer: 120, \"Deformer::Skin\", \"Skin\" {", "\t}",
			"\tDeformer: 121, \"SubDeformer::Cluster\", \"Cluster\" {",
			"\t\tIndexes: *4 { a: 0,1,2,3 }", "\t\tWeights: *4 { a: 1,1,1,1 }",
			"\t\tTransform: *16 { a: 1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1 }",
			"\t\tTransformLink: *16 { a: 1,0,0,0,0,1,0,0,0,0,1,0,0,100,0,1 }",
			"\t}",
			"\tAnimationStack: 200, \"AnimStack::Bend\", \"\" {", "\t\tProperties70:  {",
			"\t\t\tP: \"LocalStart\", \"KTime\", \"Time\", \"\",0", "\t\t\tP: \"LocalStop\", \"KTime\", \"Time\", \"\"," + sec, "\t\t}", "\t}",
			"\tAnimationLayer: 210, \"AnimLayer::Base\", \"\" {", "\t}",
			"\tAnimationCurveNode: 220, \"AnimCurveNode::R\", \"\" {", "\t\tProperties70:  {",
			"\t\t\tP: \"d|X\", \"Number\", \"\", \"A\",0", "\t\t\tP: \"d|Y\", \"Number\", \"\", \"A\",0", "\t\t\tP: \"d|Z\", \"Number\", \"\", \"A\",0", "\t\t}", "\t}",
			"\tAnimationCurve: 230, \"AnimCurve::\", \"\" {", "\t\tKeyTime: *2 { a: 0," + sec + " }", "\t\tKeyValueFloat: *2 { a: 0,90 }", "\t}",
			"\tAnimationStack: 300, \"AnimStack::Lift\", \"\" {", "\t}",
			"\tAnimationLayer: 310, \"AnimLayer::Base\", \"\" {", "\t}",
			"\tAnimationCurveNode: 320, \"AnimCurveNode::T\", \"\" {", "\t}",
			"\tAnimationCurve: 330, \"AnimCurve::\", \"\" {", "\t\tKeyTime: *2 { a: 0," + sec + " }", "\t\tKeyValueFloat: *2 { a: 0,100 }", "\t}",
			"}",
			"Connections:  {",
			"\tC: \"OO\",100,0", "\tC: \"OO\",101,100", "\tC: \"OO\",102,0", "\tC: \"OO\",110,102", "\tC: \"OO\",120,110", "\tC: \"OO\",121,120", "\tC: \"OO\",101,121",
			"\tC: \"OO\",210,200", "\tC: \"OO\",220,210", "\tC: \"OP\",220,101, \"Lcl Rotation\"", "\tC: \"OP\",230,220, \"d|Z\"",
			"\tC: \"OO\",310,300", "\tC: \"OO\",320,310", "\tC: \"OP\",320,100, \"Lcl Translation\"", "\tC: \"OP\",330,320, \"d|Y\"",
			"}", "");
	}

	/** The same tree as a binary FBX (7400: 32-bit offsets; 7500: 64-bit), arrays zlib-packed */
	static byte[] binary(String ascii, int version) throws Exception {
		FbxReader.Node root = FbxReader.parse(ascii.getBytes(StandardCharsets.UTF_8));
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		o.write("Kaydara FBX Binary  \0".getBytes(StandardCharsets.ISO_8859_1));
		o.write(0x1a); o.write(0);
		o.write(le(version, 4));
		for (FbxReader.Node n : root.children) o.write(node(n, version, o.size()));
		o.write(new byte[version >= 7500 ? 25 : 13]);
		return o.toByteArray();
	}
	/** A node's bytes when it starts at that offset of the file */
	private static byte[] node(FbxReader.Node n, int version, long start) throws Exception {
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		boolean wide = version >= 7500;
		ByteArrayOutputStream props = new ByteArrayOutputStream();
		for (Object p : n.props) {
			if (p instanceof Long l) { props.write('L'); props.write(le(l, 8)); }
			else if (p instanceof Double d) { props.write('D'); props.write(le(Double.doubleToLongBits(d), 8)); }
			else if (p instanceof String s) {
				// names: ASCII "Class::Name" is binary "Name\0\1Class"
				int c = s.indexOf("::");
				String t = c > 0 ? s.substring(c + 2) + "\0\1" + s.substring(0, c) : s;
				byte[] b = t.getBytes(StandardCharsets.UTF_8);
				props.write('S'); props.write(le(b.length, 4)); props.write(b);
			} else if (p instanceof long[] a) {
				boolean wideValues = false;
				for (long x : a) if (x != (int) x) wideValues = true; // (KeyTime: FBX's ticks need 64 bits)
				ByteBuffer bb = ByteBuffer.allocate(a.length * (wideValues ? 8 : 4)).order(ByteOrder.LITTLE_ENDIAN);
				for (long x : a) { if (wideValues) bb.putLong(x); else bb.putInt((int) x); }
				array(props, wideValues ? 'l' : 'i', a.length, bb.array());
			} else if (p instanceof double[] a) {
				ByteBuffer bb = ByteBuffer.allocate(a.length * 8).order(ByteOrder.LITTLE_ENDIAN);
				for (double x : a) bb.putDouble(x);
				array(props, 'd', a.length, bb.array());
			}
		}
		byte[] name = n.name.getBytes(StandardCharsets.ISO_8859_1);
		int head = (wide ? 25 : 13) + name.length;
		ByteArrayOutputStream kids = new ByteArrayOutputStream();
		long kidsAt = start + head + props.size();
		for (FbxReader.Node c : n.children) kids.write(node(c, version, kidsAt + kids.size()));
		if (!n.children.isEmpty()) kids.write(new byte[wide ? 25 : 13]);
		long end = start + head + props.size() + kids.size();
		o.write(le(end, wide ? 8 : 4)); o.write(le(n.props.size(), wide ? 8 : 4)); o.write(le(props.size(), wide ? 8 : 4));
		o.write(name.length); o.write(name);
		o.write(props.toByteArray()); o.write(kids.toByteArray());
		return o.toByteArray();
	}
	private static void array(ByteArrayOutputStream props, char t, int n, byte[] raw) throws Exception {
		ByteArrayOutputStream z = new ByteArrayOutputStream();
		try (java.util.zip.DeflaterOutputStream d = new java.util.zip.DeflaterOutputStream(z)) { d.write(raw); }
		props.write(t); props.write(le(n, 4)); props.write(le(1, 4)); props.write(le(z.size(), 4)); props.write(z.toByteArray());
	}
	private static byte[] le(long v, int n) { byte[] b = new byte[n]; for (int i = 0; i < n; i++) b[i] = (byte) (v >> (8 * i)); return b; }

	/** The positions of the model posed in a clip at a time */
	static float[] posed(GltfReader.Model m, String clip, float t) {
		Render3DScene.Mesh out = m.mesh.posable();
		m.animation.pose(m.animation.clip(clip), t, out);
		return out.positions;
	}
	static boolean has(float[] p, float x, float y) {
		for (int i = 0; i + 2 < p.length; i += 3) if (near(p[i], x) && near(p[i + 1], y)) return true;
		return false;
	}

	// ------------------------------------------------------------------ Unity fixtures

	static String meta(String guid) { return "fileFormatVersion: 2\nguid: " + guid + "\n"; }
	static final String DOOR = "d00a0000000000000000000000000001", MAT = "d00a0000000000000000000000000002", BRICK = "d00a0000000000000000000000000003",
		SCRIPT = "d00a0000000000000000000000000004", VARIANT = "d00a0000000000000000000000000005", HOUSE = "d00a0000000000000000000000000006",
		CRATE = "d00a0000000000000000000000000007", SHELF = "d00a0000000000000000000000000008", LICENSE = "d00a0000000000000000000000000009";

	static String door() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:",
			"--- !u!1 &100", "GameObject:", "  m_Name: Door", "  m_IsActive: 1", "  m_Component:", "  - component: {fileID: 400}",
			"--- !u!4 &400", "Transform:", "  m_GameObject: {fileID: 100}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 0, z: 0}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children:", "  - {fileID: 401}", "  - {fileID: 402}", "  m_Father: {fileID: 0}",
			"--- !u!1 &101", "GameObject:", "  m_Name: Panel", "  m_IsActive: 1", "  m_Component:", "  - component: {fileID: 401}", "  - component: {fileID: 3301}", "  - component: {fileID: 2301}",
			"--- !u!4 &401", "Transform:", "  m_GameObject: {fileID: 101}", "  m_LocalRotation: {x: 0, y: 0.70710677, z: 0, w: 0.70710677}",
			"  m_LocalPosition: {x: 0, y: 1, z: 0.5}", "  m_LocalScale: {x: 1, y: 2, z: 0.1}", "  m_Children: []", "  m_Father: {fileID: 400}",
			"--- !u!33 &3301", "MeshFilter:", "  m_GameObject: {fileID: 101}", "  m_Mesh: {fileID: 10202, guid: 0000000000000000e000000000000000, type: 0}",
			"--- !u!23 &2301", "MeshRenderer:", "  m_GameObject: {fileID: 101}", "  m_Materials:", "  - {fileID: 2100000, guid: " + MAT + ", type: 2}",
			"--- !u!1 &102", "GameObject:", "  m_Name: Zone", "  m_IsActive: 1", "  m_Component:", "  - component: {fileID: 402}", "  - component: {fileID: 6501}", "  - component: {fileID: 11401}",
			"--- !u!4 &402", "Transform:", "  m_GameObject: {fileID: 102}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 1, z: 2}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 400}",
			"--- !u!65 &6501", "BoxCollider:", "  m_GameObject: {fileID: 102}", "  m_IsTrigger: 1", "  m_Size: {x: 2, y: 2, z: 1}", "  m_Center: {x: 0, y: 0, z: 0}",
			"--- !u!114 &11401", "MonoBehaviour:", "  m_GameObject: {fileID: 102}", "  m_Script: {fileID: 11500000, guid: " + SCRIPT + ", type: 3}", "  speed: 3",
			"");
	}
	static String mat() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:", "--- !u!21 &2100000", "Material:", "  m_Name: Red",
			"  m_Shader: {fileID: 46, guid: 0000000000000000f000000000000000, type: 0}", "  m_ShaderKeywords: ", "  m_SavedProperties:",
			"    serializedVersion: 3", "    m_TexEnvs:", "    - _MainTex:", "        m_Texture: {fileID: 2800000, guid: " + BRICK + ", type: 3}",
			"        m_Scale: {x: 1, y: 1}", "        m_Offset: {x: 0, y: 0}", "    - _BumpMap:", "        m_Texture: {fileID: 0}",
			"    m_Floats:", "    - _Glossiness: 0.75", "    - _Metallic: 0.5", "    - _Mode: 0",
			"    m_Colors:", "    - _Color: {r: 1, g: 0, b: 0, a: 1}", "");
	}
	static String variant() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:", "--- !u!1001 &900", "PrefabInstance:",
			"  m_Modification:", "    m_TransformParent: {fileID: 0}", "    m_Modifications:",
			"    - target: {fileID: 101, guid: " + DOOR + ", type: 3}", "      propertyPath: m_Name", "      value: BigPanel", "      objectReference: {fileID: 0}",
			"    - target: {fileID: 401, guid: " + DOOR + ", type: 3}", "      propertyPath: m_LocalScale.x", "      value: 3", "      objectReference: {fileID: 0}",
			"    m_RemovedComponents: []", "  m_SourcePrefab: {fileID: 100100000, guid: " + DOOR + ", type: 3}", "");
	}
	static String house() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:",
			"--- !u!1 &10", "GameObject:", "  m_Name: House", "  m_Component:", "  - component: {fileID: 40}",
			"--- !u!4 &40", "Transform:", "  m_GameObject: {fileID: 10}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 5, y: 0, z: 0}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children:", "  - {fileID: 77}", "  m_Father: {fileID: 0}",
			"--- !u!1001 &60", "PrefabInstance:", "  m_Modification:", "    m_TransformParent: {fileID: 40}", "    m_Modifications:",
			"    - target: {fileID: 400, guid: " + DOOR + ", type: 3}", "      propertyPath: m_LocalPosition.z", "      value: 4", "      objectReference: {fileID: 0}",
			"  m_SourcePrefab: {fileID: 100100000, guid: " + DOOR + ", type: 3}",
			"--- !u!4 &77 stripped", "Transform:", "  m_CorrespondingSourceObject: {fileID: 400, guid: " + DOOR + ", type: 3}", "  m_PrefabInstance: {fileID: 60}",
			"");
	}
	static String shelf() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:",
			"--- !u!1 &1", "GameObject:", "  m_Name: Shelf", "  m_Component:", "  - component: {fileID: 4}", "  - component: {fileID: 33}",
			"--- !u!4 &4", "Transform:", "  m_GameObject: {fileID: 1}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 0, z: 0}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 0}",
			"--- !u!33 &33", "MeshFilter:", "  m_GameObject: {fileID: 1}", "  m_Mesh: {fileID: -2468, guid: " + CRATE + ", type: 3}", "");
	}
	static String crateMeta() {
		return String.join("\n", "fileFormatVersion: 2", "guid: " + CRATE, "ModelImporter:", "  internalIDToNameTable:",
			"  - first:", "      43: -2468", "    second: Box", "  meshes:", "    globalScale: 1", "    useFileScale: 1", "");
	}

	static byte[] unitypackage(List<String[]> files, Map<String, byte[]> bytes) throws Exception {
		ByteArrayOutputStream raw = new ByteArrayOutputStream();
		for (String[] f : files) { // guid, path, meta
			tar(raw, f[0] + "/pathname", f[1].getBytes(StandardCharsets.UTF_8));
			tar(raw, f[0] + "/asset", bytes.get(f[1]));
			tar(raw, f[0] + "/asset.meta", f[2].getBytes(StandardCharsets.UTF_8));
		}
		raw.write(new byte[1024]);
		ByteArrayOutputStream gz = new ByteArrayOutputStream();
		try (java.util.zip.GZIPOutputStream g = new java.util.zip.GZIPOutputStream(gz)) { g.write(raw.toByteArray()); }
		return gz.toByteArray();
	}
	private static void tar(ByteArrayOutputStream o, String name, byte[] data) {
		byte[] h = new byte[512];
		byte[] n = name.getBytes(StandardCharsets.UTF_8);
		System.arraycopy(n, 0, h, 0, n.length);
		put(h, 100, "0000644"); put(h, 108, "0000000"); put(h, 116, "0000000");
		put(h, 124, String.format("%011o", data.length)); put(h, 136, "00000000000");
		h[156] = '0'; put(h, 257, "ustar"); h[263] = '0'; h[264] = '0';
		for (int i = 148; i < 156; i++) h[i] = ' ';
		int sum = 0; for (byte x : h) sum += x & 255;
		put(h, 148, String.format("%06o", sum)); h[154] = 0; h[155] = ' ';
		o.writeBytes(h); o.writeBytes(data); o.writeBytes(new byte[(512 - data.length % 512) % 512]);
	}
	private static void put(byte[] h, int at, String s) { byte[] b = s.getBytes(StandardCharsets.US_ASCII); System.arraycopy(b, 0, h, at, b.length); }

	/** A .glb with extensions added to its JSON (a VRM's meta) */
	@SuppressWarnings("unchecked")
	static byte[] withExtensions(byte[] glb, String extensionsJson) {
		int jl = (glb[12] & 255) | (glb[13] & 255) << 8 | (glb[14] & 255) << 16 | (glb[15] & 255) << 24;
		Map<String, Object> json = (Map<String, Object>) HzJson.parse(new String(glb, 20, jl, StandardCharsets.UTF_8));
		json.put("extensions", HzJson.parse(extensionsJson));
		byte[] js = HzJson.write(json, false).getBytes(StandardCharsets.UTF_8);
		byte[] bin = java.util.Arrays.copyOfRange(glb, 28 + jl, glb.length);
		int jl2 = (js.length + 3) & ~3;
		ByteBuffer b = ByteBuffer.allocate(12 + 8 + jl2 + 8 + bin.length).order(ByteOrder.LITTLE_ENDIAN);
		b.putInt(0x46546C67).putInt(2).putInt(b.capacity()).putInt(jl2).putInt(0x4E4F534A).put(js);
		for (int i = js.length; i < jl2; i++) b.put((byte) ' ');
		b.putInt(bin.length).putInt(0x004E4942).put(bin);
		return b.array();
	}

	public static void main(String[] args) throws Exception {
		PCARD.language = "en";
		Path dir = Files.createTempDirectory("hz-engine-f2");
		byte[] brick = EngineAssetsTest.png(0xffaa5533);
		GltfReader.Files beside = uri -> uri.endsWith("brick.png") ? brick : null;

		// ---- FBX: ASCII and binary give the same model
		String ascii = box(global(1, 1, 2, 1, 1));
		check(FbxReader.looksLikeFbx(ascii.getBytes(StandardCharsets.UTF_8), "box.fbx"), "an ASCII FBX is recognised");
		byte[] a = FbxReader.toGlb(ascii.getBytes(StandardCharsets.UTF_8), beside);
		check(java.util.Arrays.equals(a, FbxReader.toGlb(ascii.getBytes(StandardCharsets.UTF_8), beside)), "the same .glb every time");
		for (int v : new int[]{7400, 7500}) {
			byte[] b = binary(ascii, v);
			check(FbxReader.looksLikeFbx(b, null), "a binary FBX " + v + " is recognised");
			check(java.util.Arrays.equals(a, FbxReader.toGlb(b, beside)), "binary FBX " + v + " (zlib arrays) reads as the ASCII one");
		}
		GltfReader.Model bm = GltfReader.read(a, null);
		float[] bb = bm.mesh.bounds();
		check(bm.mesh.triangleCount() == 2 && near(bb[0], 1) && near(bb[3], 2) && near(bb[1], 0) && near(bb[4], 1),
			"centimetres made metres, the model's translation kept: " + java.util.Arrays.toString(bb));
		check(bm.materialNames.equals(List.of("Red")), "its material: " + bm.materialNames);
		Render3DScene.Material red = bm.mesh.slots.get(0);
		check(red.baseTexture != null && red.baseTexture.argb[0] == 0xffaa5533, "the texture found by its name beside (another machine's path)");
		check(near(bm.mesh.normals[2], 1), "its normals");
		// Z up (Blender) made Y up: the quad in the file's XY plane stands in X, -Z… : its file +Y is HyperZebra's -Z
		GltfReader.Model zm = GltfReader.read(FbxReader.toGlb(box(global(2, 1, 1, -1, 1)).getBytes(StandardCharsets.UTF_8), beside), null);
		float[] zb = zm.mesh.bounds();
		check(near(zb[1], 0) && near(zb[4], 0) && near(zb[2], -1) && near(zb[5], 0), "a Z-up file made Y up: " + java.util.Arrays.toString(zb));
		// a metre file (UnitScaleFactor 100)
		float[] mb = GltfReader.read(FbxReader.toGlb(box(global(1, 1, 2, 1, 100)).getBytes(StandardCharsets.UTF_8), beside), null).mesh.bounds();
		check(near(mb[3], 200), "UnitScaleFactor 100: a unit is a metre: " + mb[3]);
		// FBX's pivots: 90° about Z round the pivot (1,0,0) takes the origin to (1,-1,0)
		Map<String, List<Object>> props = new java.util.HashMap<>();
		props.put("Lcl Rotation", List.of(0.0, 0.0, 90.0));
		props.put("RotationPivot", List.of(1.0, 0.0, 0.0));
		float[] p = Math3D.transformPoint(FbxReader.localMatrix(props, null), 0, 0, 0);
		check(near(p[0], 1) && near(p[1], -1), "a rotation pivot: " + java.util.Arrays.toString(p));
		props.clear();
		props.put("PreRotation", List.of(-90.0, 0.0, 0.0));
		p = Math3D.transformPoint(FbxReader.localMatrix(props, null), 0, 1, 0);
		check(near(p[2], -1), "pre-rotation: " + java.util.Arrays.toString(p));
		// one mesh as Unity keeps it: its own space, mirrored (half a turn round Y)
		check(FbxReader.meshNames(ascii.getBytes(StandardCharsets.UTF_8)).equals(List.of("Box")), "the mesh names");
		float[] ub = GltfReader.read(FbxReader.meshGlb(ascii.getBytes(StandardCharsets.UTF_8), beside, "Box", true, 1, true), null).mesh.bounds();
		check(near(ub[0], -1) && near(ub[3], 0) && near(ub[4], 1), "Unity's mesh: without the model's place, half turned: " + java.util.Arrays.toString(ub));

		// ---- a skinned FBX and its two clips
		String sk = skinned();
		GltfReader.Model sm = GltfReader.read(FbxReader.toGlb(sk.getBytes(StandardCharsets.UTF_8), null), null);
		check(sm.animation != null && sm.animation.clip("Bend") >= 0 && sm.animation.clip("Lift") >= 0, "two clips");
		check(has(sm.mesh.positions, 0, 1.5f) && has(sm.mesh.positions, 0.1f, 1.7f), "at rest where the file has it");
		float[] bend = posed(sm, "Bend", 1);
		check(has(bend, -0.5f, 1.0f) && has(bend, -0.5f, 1.1f) && has(bend, -0.7f, 1.0f), "Bend at 1 s: the bone turned 90° about Z: " + java.util.Arrays.toString(bend));
		float[] half = posed(sm, "Bend", 0.5f);
		float c = (float) Math.cos(Math.PI / 4), s = (float) Math.sin(Math.PI / 4);
		check(has(half, -0.5f * s, 1 + 0.5f * c), "Bend at 0.5 s: 45°");
		float[] lift = posed(sm, "Lift", 1);
		check(has(lift, 0, 2.5f) && has(lift, 0.1f, 2.7f), "Lift at 1 s: the root up a metre: " + java.util.Arrays.toString(lift));
		byte[] skb = binary(sk, 7500);
		check(java.util.Arrays.equals(FbxReader.toGlb(skb, null), FbxReader.toGlb(sk.getBytes(StandardCharsets.UTF_8), null)), "the skinned one in binary too");

		// ---- VRM terms
		byte[] base = ObjReader.toGlb(EngineAssetsTest.OBJ.getBytes(StandardCharsets.UTF_8), null);
		check(AssetLicenses.vrm(base) == null, "a plain glTF is no VRM");
		check(AssetLicenses.vrm(withExtensions(base, "{\"VRM\":{\"meta\":{\"licenseName\":\"Redistribution_Prohibited\",\"allowedUserName\":\"Everyone\"}}}")).klass.equals(AssetLicenses.NOT_TAKEN), "VRM 0: Redistribution_Prohibited is kept out");
		check(AssetLicenses.vrm(withExtensions(base, "{\"VRM\":{\"meta\":{\"licenseName\":\"CC_BY\",\"allowedUserName\":\"OnlyAuthor\"}}}")).klass.equals(AssetLicenses.NOT_TAKEN), "VRM 0: only its author");
		check(AssetLicenses.vrm(withExtensions(base, "{\"VRM\":{\"meta\":{\"licenseName\":\"CC_BY\",\"allowedUserName\":\"Everyone\",\"commercialUssageName\":\"Allow\"}}}")).license.equals("CC-BY-4.0"), "VRM 0: CC BY");
		check(AssetLicenses.vrm(withExtensions(base, "{\"VRMC_vrm\":{\"meta\":{\"allowRedistribution\":false,\"avatarPermission\":\"everyone\"}}}")).klass.equals(AssetLicenses.NOT_TAKEN), "VRM 1: no redistribution");
		check(AssetLicenses.vrm(withExtensions(base, "{\"VRMC_vrm\":{\"meta\":{\"allowRedistribution\":true,\"avatarPermission\":\"everyone\",\"commercialUsage\":\"personalNonProfit\"}}}")).klass.equals(AssetLicenses.NONCOMMERCIAL), "VRM 1: non-profit");
		check(AssetLicenses.vrm(withExtensions(base, "{\"VRMC_vrm\":{\"meta\":{\"allowRedistribution\":true,\"avatarPermission\":\"everyone\",\"commercialUsage\":\"corporation\",\"creditNotation\":\"unnecessary\",\"authors\":[\"Mika\"]}}}")).klass.equals(AssetLicenses.FREE), "VRM 1: free");
		Path avatars = dir.resolve("avatars");
		Files.createDirectories(avatars);
		Files.write(avatars.resolve("closed.vrm"), withExtensions(base, "{\"VRMC_vrm\":{\"meta\":{\"allowRedistribution\":false,\"avatarPermission\":\"everyone\"}}}"));
		Files.write(avatars.resolve("open.vrm"), withExtensions(base, "{\"VRMC_vrm\":{\"meta\":{\"allowRedistribution\":true,\"avatarPermission\":\"everyone\",\"commercialUsage\":\"corporation\",\"creditNotation\":\"required\",\"authors\":[\"Mika\"]}}}"));

		// ---- the stack
		Path folder = dir.resolve("F2.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "importAssets3D \"" + avatars + "\"");
		String rep = fn(sim, "it");
		check(rep.contains("closed.vrm") && rep.contains("keeps it out") && rep.contains("model3D \"open\""), "the VRMs by their own terms: " + rep);
		check(fn(sim, "the assetCredits of this stack").equals("open by Mika (VRM-Public-License-1.0)"), "its credit: " + fn(sim, "the assetCredits of this stack"));
		// a loose FBX
		Path loose = dir.resolve("loose");
		Files.createDirectories(loose);
		Files.writeString(loose.resolve("LICENSE.txt"), "CC0 1.0 Universal");
		Files.writeString(loose.resolve("box.fbx"), ascii);
		Files.write(loose.resolve("brick.png"), brick);
		msg(sim, "importAssets3D \"" + loose + "\"");
		check(fn(sim, "it").contains("model3D \"box\""), "a loose FBX: " + fn(sim, "it"));
		check(fn(sim, "the materials of model3D \"box\"").equals("Red"), "with its material");

		// ---- Unity prefabs in a .unitypackage
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		Map<String, byte[]> bytes = new LinkedHashMap<>();
		List<String[]> files = new ArrayList<>();
		bytes.put("Assets/Doors/Door.prefab", door().getBytes(StandardCharsets.UTF_8)); files.add(new String[]{DOOR, "Assets/Doors/Door.prefab", meta(DOOR)});
		bytes.put("Assets/Doors/Red.mat", mat().getBytes(StandardCharsets.UTF_8)); files.add(new String[]{MAT, "Assets/Doors/Red.mat", meta(MAT)});
		bytes.put("Assets/Doors/brick.png", brick); files.add(new String[]{BRICK, "Assets/Doors/brick.png", meta(BRICK)});
		bytes.put("Assets/Doors/DoorZone.cs", "using UnityEngine;".getBytes(StandardCharsets.UTF_8)); files.add(new String[]{SCRIPT, "Assets/Doors/DoorZone.cs", meta(SCRIPT)});
		bytes.put("Assets/Doors/Door Red Variant.prefab", variant().getBytes(StandardCharsets.UTF_8)); files.add(new String[]{VARIANT, "Assets/Doors/Door Red Variant.prefab", meta(VARIANT)});
		bytes.put("Assets/Doors/House.prefab", house().getBytes(StandardCharsets.UTF_8)); files.add(new String[]{HOUSE, "Assets/Doors/House.prefab", meta(HOUSE)});
		bytes.put("Assets/Doors/crate.fbx", ascii.getBytes(StandardCharsets.UTF_8)); files.add(new String[]{CRATE, "Assets/Doors/crate.fbx", crateMeta()});
		bytes.put("Assets/Doors/Shelf.prefab", shelf().getBytes(StandardCharsets.UTF_8)); files.add(new String[]{SHELF, "Assets/Doors/Shelf.prefab", meta(SHELF)});
		bytes.put("Assets/Doors/LICENSE.txt", "CC0 1.0 Universal\n".getBytes(StandardCharsets.UTF_8)); files.add(new String[]{LICENSE, "Assets/Doors/LICENSE.txt", meta(LICENSE)});
		Path upkg = dir.resolve("Doors.unitypackage");
		Files.write(upkg, unitypackage(files, bytes));
		msg(sim, "importAssets3D \"" + upkg + "\"");
		rep = fn(sim, "it");
		check(rep.contains("template3D \"Door\"") && rep.contains("template3D \"Door Red Variant\"") && rep.contains("template3D \"House\"") && rep.contains("template3D \"Shelf\""),
			"the prefabs as templates: " + rep);
		check(!rep.contains("Red.mat") && !rep.contains("brick.png →"), "what the prefabs use comes in with them: " + rep);
		OStack st = HZ.stack();
		Scene3DPart world = Scene3DWorld.of(st.curCard, false);
		Map<String, List<ONode3D>> named = new java.util.HashMap<>();
		for (ONode3D n : world.nodes) named.computeIfAbsent(n.name, k -> new ArrayList<>()).add(n);
		// the Door prefab's own (the Variant's root is a Door too, with its panel renamed)
		ONode3D door = null, panel = null, zone = null;
		for (ONode3D d : named.get("Door")) for (ONode3D n : named.get("Panel")) if (d.parentNode() == null && n.parentNode() == d && door == null) { door = d; panel = n; }
		for (ONode3D n : named.get("Zone")) if (n.parentNode() == door) zone = n;
		check(door != null, "the Door prefab's nodes");
		check(door.primitive.equals("box 0,0,0") && !door.pickable, "an empty GameObject is a holder of no size");
		check(panel != null && panel.primitive.equals("box 0.5,0.5,0.5"), "Unity's Cube as a box");
		check(near(panel.position[0], 0) && near(panel.position[1], 1) && near(panel.position[2], -0.5f), "Unity's z made HyperZebra's -z: " + java.util.Arrays.toString(panel.position));
		float[] e = Math3D.eulerFromQuat(panel.rotation);
		check(near(e[1], -90) && near(e[0], 0) && near(e[2], 0), "Unity's left-handed 90° about Y is -90° here: " + java.util.Arrays.toString(e));
		check(near(panel.scale[1], 2) && near(panel.scale[2], 0.1f), "its scale");
		check((panel.color & 0xffffff) == 0xff0000 && near(panel.metallic, 0.5f) && near(panel.roughness, 0.25f) && panel.texture.matches("assets/3d/[0-9a-f]{64}\\.png"),
			"the .mat: colour, metallic, smoothness as roughness, the main texture: " + Integer.toHexString(panel.color) + " " + panel.metallic + " " + panel.roughness + " " + panel.texture);
		check(zone != null && zone.trigger && !zone.getVisible() && zone.primitive.equals("box 1,1,0.5") && near(zone.position[2], -2), "a trigger collider: a hidden trigger");
		check("Assets/Doors/DoorZone.cs".equals(zone.userProp("engineScript3D")), "its script named");
		ONode3D big = named.get("BigPanel") == null ? null : named.get("BigPanel").get(0);
		check(big != null && near(big.scale[0], 3) && near(big.scale[1], 2), "the Variant's changes: name and scale");
		ONode3D house = named.get("House").get(0);
		ONode3D nestedDoor = null;
		for (ONode3D n : named.get("Door")) if (n.parentNode() == house) nestedDoor = n;
		check(nestedDoor != null && near(nestedDoor.position[2], -4), "the nested Door in the House, moved as the House says");
		ONode3D shelf = named.get("Shelf").get(0);
		check(shelf.asset.matches("assets/3d/[0-9a-f]{64}\\.glb"), "the FBX's mesh by the importer's name table");
		float[] sb = shelf.mesh().bounds();
		check(near(sb[0], -1) && near(sb[3], 0) && near(sb[4], 1), "as Unity draws it, mirrored: " + java.util.Arrays.toString(sb));
		// a second Door from the template, with its nodes; the first stays as it is
		msg(sim, "create model3D \"Door 2\" from template3D \"Door\"");
		msg(sim, "set the position of model3D \"Door 2\" to 0,0,8");
		int panels = 0;
		ONode3D door2 = null;
		for (ONode3D n : world.nodes) if (n.name.equals("Door 2")) door2 = n;
		for (ONode3D n : world.nodes) if (n.name.equals("Panel") && n.parentNode() == door2) { panels++; check((n.color & 0xffffff) == 0xff0000, "the copy's panel is red too"); }
		check(door2 != null && panels == 1, "the template's model came with its panel: " + panels);
		check(near(door.position[2], 0), "the first Door did not move");
		check(fn(sim, "the template of model3D \"Door 2\"").equals("Door") || fn(sim, "the template of model3D \"Door 2\"").contains("Door"), "made from the template");

		// saved and read again: the template keeps its nodes
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		PlayerSim sim2 = PlayerSim.open(folder.toString());
		msg(sim2, "go card id " + st.curCard.id);
		msg(sim2, "create model3D \"Door 3\" from template3D \"Door\"");
		int found = 0;
		Scene3DPart w2 = Scene3DWorld.of(HZ.stack().curCard, false);
		ONode3D d3 = null;
		for (ONode3D n : w2.nodes) if (n.name.equals("Door 3")) d3 = n;
		for (ONode3D n : w2.nodes) if (n.parentNode() == d3 && (n.name.equals("Panel") || n.name.equals("Zone"))) found++;
		check(found == 2, "after a reopen the template still makes its nodes: " + found);
		System.out.println("EngineAssetsF2Test OK");
	}
}
