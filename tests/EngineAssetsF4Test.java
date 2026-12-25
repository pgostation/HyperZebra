import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Game-engine assets, F4 (ENGINE-ASSETS-SPEC-ja.md §4.4, §5.2, §7.4): a Unity scene (.unity) into the card's 3D space - its
 * camera as the view with its solid background as the sky, RenderSettings' fog and ambient light, a built-in cube, an FBX's
 * prefab instance renamed and moved whose Animator's controller gives a Generic .anim (position and Euler curves, Unity's
 * mirrored axes back to the file's) added to the model's .glb, a Tilemap (Tile assets, sprites of a sheet, a flip) as a map
 * on a card; a Godot scene's TileMapLayer (tile_map_data, a TileSet's atlas, physics and custom data) and a Godot 4.2
 * TileMap's layer as maps, its WorldEnvironment's fog; CREDITS.txt and the licence documents written for an export.
 */
public class EngineAssetsF4Test {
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

	static final String HERO = "aaaa0000000000000000000000000001", CTRL = "aaaa0000000000000000000000000002", ANIM = "aaaa0000000000000000000000000003",
		TILES = "aaaa0000000000000000000000000004", WALL = "aaaa0000000000000000000000000005", FLOOR = "aaaa0000000000000000000000000006",
		SCENE = "aaaa0000000000000000000000000007";
	static String meta(String guid) { return "fileFormatVersion: 2\nguid: " + guid + "\n"; }

	static String scene() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:",
			"--- !u!104 &2", "RenderSettings:", "  m_Fog: 1", "  m_FogColor: {r: 0.5, g: 0.6, b: 0.7, a: 1}", "  m_FogMode: 1", "  m_FogDensity: 0.01",
			"  m_LinearFogStart: 5", "  m_LinearFogEnd: 50", "  m_AmbientSkyColor: {r: 0.2, g: 0.4, b: 0.6, a: 1}", "  m_AmbientIntensity: 1.5",
			"--- !u!1 &100", "GameObject:", "  m_Component:", "  - component: {fileID: 101}", "  - component: {fileID: 102}", "  m_Name: Main Camera", "  m_IsActive: 1",
			"--- !u!4 &101", "Transform:", "  m_GameObject: {fileID: 100}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 1, z: -10}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 0}",
			"--- !u!20 &102", "Camera:", "  m_GameObject: {fileID: 100}", "  m_ClearFlags: 2", "  m_BackGroundColor: {r: 0.1, g: 0.2, b: 0.3, a: 0}",
			"  field of view: 50", "  near clip plane: 0.3", "  far clip plane: 1000", "  orthographic: 0",
			"--- !u!1 &200", "GameObject:", "  m_Component:", "  - component: {fileID: 201}", "  - component: {fileID: 202}", "  m_Name: Cube", "  m_IsActive: 1",
			"--- !u!4 &201", "Transform:", "  m_GameObject: {fileID: 200}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 2, y: 0, z: 3}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 0}",
			"--- !u!33 &202", "MeshFilter:", "  m_GameObject: {fileID: 200}", "  m_Mesh: {fileID: 10202, guid: 0000000000000000e000000000000000, type: 0}",
			"--- !u!1001 &300", "PrefabInstance:", "  m_Modification:", "    m_TransformParent: {fileID: 0}", "    m_Modifications:",
			"    - target: {fileID: 400000, guid: " + HERO + ", type: 3}", "      propertyPath: m_Name", "      value: Hero", "      objectReference: {fileID: 0}",
			"    - target: {fileID: 400000, guid: " + HERO + ", type: 3}", "      propertyPath: m_LocalPosition.x", "      value: -2", "      objectReference: {fileID: 0}",
			"    - target: {fileID: 9500000, guid: " + HERO + ", type: 3}", "      propertyPath: m_Controller", "      value: ",
			"      objectReference: {fileID: 9100000, guid: " + CTRL + ", type: 2}",
			"  m_SourcePrefab: {fileID: 100100000, guid: " + HERO + ", type: 3}",
			"--- !u!1 &500", "GameObject:", "  m_Component:", "  - component: {fileID: 501}", "  - component: {fileID: 502}", "  m_Name: Grid", "  m_IsActive: 1",
			"--- !u!4 &501", "Transform:", "  m_GameObject: {fileID: 500}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 0, z: 0}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children:", "  - {fileID: 601}", "  m_Father: {fileID: 0}",
			"--- !u!156049354 &502", "Grid:", "  m_GameObject: {fileID: 500}", "  m_CellSize: {x: 1, y: 1, z: 0}",
			"--- !u!1 &600", "GameObject:", "  m_Component:", "  - component: {fileID: 601}", "  - component: {fileID: 602}", "  - component: {fileID: 603}", "  m_Name: Ground", "  m_IsActive: 1",
			"--- !u!4 &601", "Transform:", "  m_GameObject: {fileID: 600}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 0, z: 0}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 501}",
			"--- !u!1839735485 &602", "Tilemap:", "  m_GameObject: {fileID: 600}", "  m_Tiles:",
			"  - first: {x: 0, y: 0, z: 0}", "    second:", "      serializedVersion: 2", "      m_TileIndex: 0", "      m_TileSpriteIndex: 0", "      m_TileMatrixIndex: 0",
			"  - first: {x: 1, y: 0, z: 0}", "    second:", "      serializedVersion: 2", "      m_TileIndex: 1", "      m_TileSpriteIndex: 1", "      m_TileMatrixIndex: 1",
			"  - first: {x: 0, y: 1, z: 0}", "    second:", "      serializedVersion: 2", "      m_TileIndex: 0", "      m_TileSpriteIndex: 0", "      m_TileMatrixIndex: 0",
			"  m_TileAssetArray:", "  - m_RefCount: 2", "    m_Data: {fileID: 11400000, guid: " + WALL + ", type: 2}",
			"  - m_RefCount: 1", "    m_Data: {fileID: 11400000, guid: " + FLOOR + ", type: 2}",
			"  m_TileSpriteArray:", "  - m_RefCount: 2", "    m_Data: {fileID: 1001, guid: " + TILES + ", type: 3}",
			"  - m_RefCount: 1", "    m_Data: {fileID: 1002, guid: " + TILES + ", type: 3}",
			"  m_TileMatrixArray:", "  - m_RefCount: 2", "    m_Data: {e00: 1, e01: 0, e02: 0, e03: 0, e10: 0, e11: 1, e12: 0, e13: 0}",
			"  - m_RefCount: 1", "    m_Data: {e00: -1, e01: 0, e02: 0, e03: 0, e10: 0, e11: 1, e12: 0, e13: 0}",
			"--- !u!483693784 &603", "TilemapRenderer:", "  m_GameObject: {fileID: 600}", "");
	}
	static String controller() {
		return String.join("\n", "%YAML 1.1", "--- !u!91 &9100000", "AnimatorController:", "  m_Name: Hero", "  m_AnimatorLayers:", "  - serializedVersion: 5",
			"    m_Name: Base Layer", "    m_StateMachine: {fileID: 1107000}",
			"--- !u!1102 &1102000", "AnimatorState:", "  m_Name: Swing", "  m_Motion: {fileID: 7400000, guid: " + ANIM + ", type: 2}", "");
	}
	static String key(double t, String v, String in, String out) {
		return String.join("\n", "      - serializedVersion: 3", "        time: " + t, "        value: " + v, "        inSlope: " + in, "        outSlope: " + out, "        tangentMode: 0");
	}
	/** Box moves from x -1 to -3 in Unity's view (+1 to +3 in the file's) and turns 90° about y; a float curve and a missing path are left */
	static String anim() {
		return String.join("\n", "%YAML 1.1", "--- !u!74 &7400000", "AnimationClip:", "  m_Name: Swing", "  m_RotationCurves: []",
			"  m_EulerCurves:", "  - curve:", "      serializedVersion: 2", "      m_Curve:",
			key(0, "{x: 0, y: 0, z: 0}", "{x: 0, y: 90, z: 0}", "{x: 0, y: 90, z: 0}"),
			key(1, "{x: 0, y: 90, z: 0}", "{x: 0, y: 90, z: 0}", "{x: 0, y: 90, z: 0}"),
			"    path: Box",
			"  m_PositionCurves:", "  - curve:", "      serializedVersion: 2", "      m_Curve:",
			key(0, "{x: -1, y: 0, z: 0}", "{x: -2, y: 0, z: 0}", "{x: -2, y: 0, z: 0}"),
			key(1, "{x: -3, y: 0, z: 0}", "{x: -2, y: 0, z: 0}", "{x: -2, y: 0, z: 0}"),
			"    path: Box",
			"  - curve:", "      serializedVersion: 2", "      m_Curve:", key(0, "{x: 0, y: 0, z: 0}", "{x: 0, y: 0, z: 0}", "{x: 0, y: 0, z: 0}"), "    path: Nowhere",
			"  m_ScaleCurves: []",
			"  m_FloatCurves:", "  - curve:", "      serializedVersion: 2", "      m_Curve: []", "    attribute: m_IsActive", "    path: Box", "    classID: 1", "");
	}
	static String tilesMeta() {
		return String.join("\n", "fileFormatVersion: 2", "guid: " + TILES, "TextureImporter:", "  spriteMode: 2", "  spritePixelsToUnits: 16", "  spriteSheet:", "    sprites:",
			"    - serializedVersion: 2", "      name: t_0", "      rect:", "        serializedVersion: 2", "        x: 0", "        y: 0", "        width: 16", "        height: 16", "      internalID: 1001",
			"    - serializedVersion: 2", "      name: t_1", "      rect:", "        serializedVersion: 2", "        x: 16", "        y: 0", "        width: 16", "        height: 16", "      internalID: 1002", "");
	}
	static String tile(String name, int collider) {
		return String.join("\n", "%YAML 1.1", "--- !u!114 &11400000", "MonoBehaviour:", "  m_Name: " + name, "  m_Sprite: {fileID: 1001, guid: " + TILES + ", type: 3}", "  m_ColliderType: " + collider, "");
	}

	static String godotTiles() {
		return String.join("\n",
			"[sub_resource type=\"TileSetAtlasSource\" id=\"Atlas_1\"]", "texture = ExtResource(\"1_t\")", "texture_region_size = Vector2i(16, 16)",
			"0:0/0 = 0", "1:0/0 = 0", "1:0/0/physics_layer_0/polygon_0/points = PackedVector2Array(-8, -8, 8, -8, 8, 8, -8, 8)", "1:0/0/custom_data_0 = \"lava\"", "2:0/0 = 0", "",
			"[sub_resource type=\"TileSet\" id=\"TileSet_1\"]", "physics_layer_0/collision_layer = 1", "custom_data_layer_0/name = \"kind\"", "custom_data_layer_0/type = 4",
			"sources/0 = SubResource(\"Atlas_1\")", "");
	}
	static String godotLevel() {
		ByteBuffer b = ByteBuffer.allocate(2 + 12 * 3).order(ByteOrder.LITTLE_ENDIAN);
		b.putShort((short) 0);
		int[][] cells = {{0, 0, 0, 0, 0}, {1, 0, 0, 1, 0}, {2, 1, 0, 2, 0}};
		for (int[] c : cells) b.putShort((short) c[0]).putShort((short) c[1]).putShort((short) c[2]).putShort((short) c[3]).putShort((short) c[4]).putShort((short) 0);
		String data = java.util.Base64.getEncoder().encodeToString(b.array());
		return String.join("\n", "[gd_scene load_steps=5 format=3]", "", "[ext_resource type=\"Texture2D\" path=\"res://tiles.png\" id=\"1_t\"]", "", godotTiles(),
			"[sub_resource type=\"Environment\" id=\"Env_1\"]", "background_mode = 1", "background_color = Color(0.1, 0.1, 0.2, 1)", "fog_enabled = true",
			"fog_light_color = Color(0.8, 0.8, 0.9, 1)", "fog_density = 0.03", "",
			"[node name=\"Level\" type=\"Node2D\"]", "",
			"[node name=\"Ground\" type=\"TileMapLayer\" parent=\".\"]", "tile_map_data = PackedByteArray(\"" + data + "\")", "tile_set = SubResource(\"TileSet_1\")", "",
			"[node name=\"Env\" type=\"WorldEnvironment\" parent=\".\"]", "environment = SubResource(\"Env_1\")", "");
	}
	static String godotOld() {
		return String.join("\n", "[gd_scene load_steps=4 format=3]", "", "[ext_resource type=\"Texture2D\" path=\"res://tiles.png\" id=\"1_t\"]", "", godotTiles(),
			"[node name=\"Old\" type=\"TileMap\"]", "tile_set = SubResource(\"TileSet_1\")", "format = 2", "layer_0/name = \"Walls\"",
			"layer_0/tile_data = PackedInt32Array(0, 65536, 0, 65537, 0, 0)", "");
	}

	/** An accessor's floats in a glb */
	@SuppressWarnings("unchecked")
	static float[] floats(GlbAnimations.Glb g, int accessor) {
		Map<String,Object> a = (Map<String,Object>) g.list("accessors").get(accessor);
		Map<String,Object> v = (Map<String,Object>) g.list("bufferViews").get(((Double) a.get("bufferView")).intValue());
		int off = ((Double) v.get("byteOffset")).intValue(), len = ((Double) v.get("byteLength")).intValue();
		ByteBuffer b = ByteBuffer.wrap(g.bin.toByteArray(), off, len).order(ByteOrder.LITTLE_ENDIAN);
		float[] out = new float[len / 4];
		for (int i = 0; i < out.length; i++) out[i] = b.getFloat();
		return out;
	}

	@SuppressWarnings("unchecked")
	private static int rgb(PlayerSim sim, int x, int y) { sim.turns(3); return sim.image.getRGB(x, y) & 0xFFFFFF; }

	public static void main(String[] args) throws Exception {
		PCARD.language = "en";
		Path dir = Files.createTempDirectory("hz-engine-f4");

		// ---- Euler and Hermite as Unity has them
		double[] q = UnityAnimImport.eulerZXY(0, 90, 0);
		check(Math.abs(q[1] - Math.sqrt(0.5)) < 1e-9 && Math.abs(q[3] - Math.sqrt(0.5)) < 1e-9, "Euler y 90: " + java.util.Arrays.toString(q));
		double[] q2 = UnityAnimImport.eulerZXY(90, 0, 90); // z first, then x
		check(Math.abs(q2[0] - 0.5) < 1e-9 && Math.abs(q2[1] + 0.5) < 1e-9 && Math.abs(q2[2] - 0.5) < 1e-9, "Unity's order z, x, y: " + java.util.Arrays.toString(q2));

		// ---- a Unity project folder
		Path u = dir.resolve("UnityDemo");
		Path a = u.resolve("Assets");
		Files.createDirectories(a);
		Files.writeString(u.resolve("LICENSE.txt"), "Creative Commons Attribution 4.0 International (CC BY 4.0)\nAuthor: Tilesmith\n");
		Files.writeString(a.resolve("Main.unity"), scene()); Files.writeString(a.resolve("Main.unity.meta"), meta(SCENE));
		Files.writeString(a.resolve("hero.fbx"), EngineAssetsF2Test.box(EngineAssetsF2Test.global(1, 1, 2, 1, 1)));
		Files.writeString(a.resolve("hero.fbx.meta"), meta(HERO) + "ModelImporter:\n  globalScale: 1\n  useFileScale: 1\n");
		Files.writeString(a.resolve("Hero.controller"), controller()); Files.writeString(a.resolve("Hero.controller.meta"), meta(CTRL));
		Files.writeString(a.resolve("Swing.anim"), anim()); Files.writeString(a.resolve("Swing.anim.meta"), meta(ANIM));
		Files.write(a.resolve("tiles.png"), EngineAssetsF3Test.png(48, 16, EngineAssetsF3Test.tilesPixels())); Files.writeString(a.resolve("tiles.png.meta"), tilesMeta());
		Files.writeString(a.resolve("Wall.asset"), tile("Wall", 1)); Files.writeString(a.resolve("Wall.asset.meta"), meta(WALL));
		Files.writeString(a.resolve("Floor.asset"), tile("Floor", 0)); Files.writeString(a.resolve("Floor.asset.meta"), meta(FLOOR));

		Path folder = dir.resolve("F4.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OStack st = HZ.stack();
		int sceneCard = st.curCard.id;
		msg(sim, "importAssets3D \"" + u + "\" with baked maps");
		String rep = fn(sim, "it");
		check(rep.contains("Main.unity → ") && rep.contains("nodes in the 3D space"), "the scene's nodes: " + rep);
		check(rep.contains("1 clips on model3D \"Hero\""), "the Animator's clip on the model: " + rep);
		check(rep.contains("curves left"), "the curves that move nothing are counted: " + rep);
		check(!rep.contains("Swing.anim →") && !rep.contains("Hero.controller →") && !rep.contains("Wall.asset"), "the clips, controller and tiles come in with the scene: " + rep);
		check(rep.contains("the picture of card"), "the Tilemap as a map: " + rep);
		Scene3DPart w = Scene3DWorld.of(st.curCard, false);
		ONode3D cam = null, cube = null, hero = null;
		for (ONode3D n : w.nodes) { if (n.name.equals("Main Camera")) cam = n; if (n.name.equals("Cube")) cube = n; if (n.name.equals("Hero")) hero = n; }
		check(cam != null && cam.kind == ONode3D.CAMERA && near(cam.position[2], 10) && near(cam.fieldOfView, 50), "the camera, z turned round");
		check(Scene3DWorld.property(st.curCard, "camera").equals("Main Camera"), "the scene's camera is the view");
		check(Scene3DWorld.property(st.curCard, "skycolor").equals("26,51,77"), "its solid background is the sky: " + Scene3DWorld.property(st.curCard, "skycolor"));
		check(Scene3DWorld.property(st.curCard, "fog").equals("128,153,179,5,50"), "linear fog: " + Scene3DWorld.property(st.curCard, "fog"));
		check(Scene3DWorld.property(st.curCard, "ambientcolor").equals("51,102,153") && Scene3DWorld.property(st.curCard, "ambientintensity").equals("1.5"), "ambient light");
		check(cube != null && near(cube.position[0], 2) && near(cube.position[2], -3), "the cube at its place");
		check(hero != null && near(hero.position[0], -2), "the FBX prefab renamed and moved: " + (hero == null ? "none" : java.util.Arrays.toString(hero.position)));
		check(fn(sim, "the animations of model3D \"Hero\"").equals("Swing"), "the clip is the model's: " + fn(sim, "the animations of model3D \"Hero\""));
		GlbAnimations.Glb g = GlbAnimations.read(Scene3DAssets.bytes(st, hero.asset));
		Map<String,Object> clip = (Map<String,Object>) g.list("animations").get(0);
		List<Object> chans = (List<Object>) clip.get("channels"), samps = (List<Object>) clip.get("samplers");
		check(chans.size() == 2, "two channels (the position and the Euler curves): " + chans.size());
		float[] tr = null, rot = null, times = null;
		for (int i = 0; i < chans.size(); i++) {
			Map<String,Object> ch = (Map<String,Object>) chans.get(i);
			String path = (String) ((Map<String,Object>) ch.get("target")).get("path");
			Map<String,Object> sm = (Map<String,Object>) samps.get(((Double) ch.get("sampler")).intValue());
			times = floats(g, ((Double) sm.get("input")).intValue());
			float[] out = floats(g, ((Double) sm.get("output")).intValue());
			if (path.equals("translation")) tr = out; else rot = out;
		}
		check(times.length == 31 && near(times[30], 1), "sampled at 30 fps: " + times.length);
		check(near(tr[0], 1) && near(tr[15 * 3], 2) && near(tr[30 * 3], 3), "x mirrored back to the file's: " + tr[0] + " " + tr[45] + " " + tr[90]);
		float s = (float) Math.sqrt(0.5);
		check(near(rot[30 * 4 + 1], -s) && near(rot[30 * 4 + 3], s), "y 90° in Unity is -90° about the file's y: " + rot[121] + " " + rot[123]);
		// the Tilemap: its own card (the scene's 3D space is on this one); Unity's y up
		OCard mapCard = null;
		for (int id : st.cardIdList) { OCard cd = OCard.getOCard(st, id, true); if (cd.userProp("mapPiece2D") != null && cd.userProp("mapPiece2D").startsWith("Ground")) mapCard = cd; }
		check(mapCard == null || mapCard.id != sceneCard, "");
		OCard tm = mapCard != null ? mapCard : st.curCard;
		check("1,0\n1,2".equals(tm.userProp("tiles2D")), "the Tilemap's tiles2D: " + tm.userProp("tiles2D"));
		check(tm.userProp("tileInfo2D") != null && tm.userProp("tileInfo2D").contains("1\tname=Wall,collision=true") && tm.userProp("tileInfo2D").contains("2\tname=Floor"), "its Tile assets: " + tm.userProp("tileInfo2D"));
		HzImage pic = HzImages.file(st, tm.bitmapName);
		check(pic != null && pic.width == 32 && pic.height == 32, "16 pixels a cell (the sheet's pixels per unit)");
		check(pic.argb[24 * 32 + 4] == 0xffff0000, "a Wall tile (red)");
		check(pic.argb[24 * 32 + 16 + 4] == 0xff00ff00 && pic.argb[24 * 32 + 16 + 12] == 0xff0000ff, "the Floor tile flipped by its matrix");

		// ---- Godot scenes: a TileMapLayer, a 4.2 TileMap, fog
		Path gd = dir.resolve("GodotDemo");
		Files.createDirectories(gd);
		Files.writeString(gd.resolve("project.godot"), "config_version=5\n");
		Files.writeString(gd.resolve("LICENSE.txt"), "CC0 1.0 Universal\n");
		Files.write(gd.resolve("tiles.png"), EngineAssetsF3Test.png(48, 16, EngineAssetsF3Test.tilesPixels()));
		Files.writeString(gd.resolve("level.tscn"), godotLevel());
		Files.writeString(gd.resolve("old.tscn"), godotOld());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		int godotCard = st.curCard.id;
		msg(sim, "importAssets3D \"" + gd + "\" with baked maps");
		rep = fn(sim, "it");
		check(rep.contains("level.tscn → the picture of card") && rep.contains("old.tscn"), "the Godot maps: " + rep);
		check(!rep.contains("tiles.png →"), "the atlas picture comes with them: " + rep);
		check(Scene3DWorld.property(st.curCard, "fog").equals("204,204,230,0,100"), "Godot 4's fog: " + Scene3DWorld.property(st.curCard, "fog"));
		OCard level = null, old = null;
		for (int id : st.cardIdList) {
			OCard cd = OCard.getOCard(st, id, true);
			if (cd.userProp("tiles2D") == null) continue;
			if (cd.userProp("tiles2D").equals("1,2,0\n0,0,3")) level = cd;
			if (cd.userProp("tiles2D").equals("2,0\n0,1")) old = cd;
		}
		check(level != null, "the TileMapLayer's cells");
		check(level.userProp("tileInfo2D").contains("2\tcollision=true,kind=lava"), "its tile's physics and custom data: " + level.userProp("tileInfo2D"));
		check(old != null, "the Godot 4.2 TileMap layer's cells");
		HzImage lp = HzImages.file(st, level.bitmapName);
		check(lp.width == 48 && lp.height == 32 && lp.argb[8 * 48 + 20] == 0xff0000ff && lp.argb[24 * 48 + 40] == 0xffffff00, "the TileMapLayer drawn");

		// ---- the credits of an export
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		Path out = dir.resolve("credits");
		Files.createDirectories(out);
		check(AssetCredits.write(st.assetLedger, "F4", out), "written");
		String credits = Files.readString(out.resolve("CREDITS.txt"));
		check(credits.contains("Credits") && credits.contains("Tilesmith") && credits.contains("CC-BY-4.0"), "CREDITS.txt: " + credits);
		check(credits.contains("UnityDemo:Assets/hero.fbx") && credits.contains("UnityDemo:Assets/Main.unity") && credits.contains("Licenses/license-"), "every asset, its licence document: " + credits);
		check(credits.indexOf("Assets/hero.fbx") == credits.lastIndexOf("Assets/hero.fbx"), "an asset once: " + credits);
		File[] docs = out.resolve("Licenses").toFile().listFiles();
		check(docs != null && docs.length >= 2 && Files.readString(docs[0].toPath()).length() > 5, "the licence documents");
		// a portable program's folder: the stack's own ledger read from its file
		Path portable = dir.resolve("Portable");
		NavigationTest.copyDir(folder, portable.resolve("F4.hzb"));
		AssetCredits.addTo(portable.toFile());
		check(Files.readString(portable.resolve("CREDITS.txt")).contains("Tilesmith"), "CREDITS.txt in a portable program's folder");
		// the web export, when the web player has been built
		File player = new File("build/wasm-core/web-player");
		if (WebExport.hasPlayer(player)) {
			File web = dir.resolve("web").toFile();
			WebExport.export(st, player, web);
			check(new File(web, "CREDITS.txt").isFile() && new File(web, "Licenses").isDirectory(), "the web export has CREDITS.txt and the licences");
		}
		// and after a reopen the clip is still the model's
		PlayerSim sim2 = PlayerSim.open(folder.toString());
		msg(sim2, "go card id " + sceneCard);
		check(fn(sim2, "the animations of model3D \"Hero\"").equals("Swing"), "after a reopen");
		// ---- the same maps as tile layers (the default, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.6)
		CorePlayerTest.msg(sim2, "doMenu \"New Card\"");
		msg(sim2, "importAssets3D \"" + gd + "\"");
		rep = fn(sim2, "it");
		check(rep.contains("level.tscn") && rep.contains("tile layers on card") && !rep.contains("level.tscn → the picture of card"), "the Godot maps as tile layers: " + rep);
		check(!HZ.stack().curCard.tileLayers.isEmpty() && fn(sim2, "tileAt(20, 8)").equals("2"), "a TileMapLayer's cell: " + fn(sim2, "tileAt(20, 8)"));
		check(rgb(sim2, 20, 8) == 0x0000ff, "drawn: " + Integer.toHexString(rgb(sim2, 20, 8)));
		Path u2 = dir.resolve("UnityAgain");
		NavigationTest.copyDir(u, u2);
		CorePlayerTest.msg(sim2, "doMenu \"New Card\"");
		msg(sim2, "importAssets3D \"" + u2 + "\"");
		rep = fn(sim2, "it");
		check(rep.contains("(Ground) → 2 tile layers") || rep.contains("(Ground) → 1 tile layers"), "the Unity Tilemap as a tile layer: " + rep);

		System.out.println("EngineAssetsF4Test OK");
	}
}
