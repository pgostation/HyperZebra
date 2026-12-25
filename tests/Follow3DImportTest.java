import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Cameras that follow, from Godot and Unity (FOLLOW-CAMERA-3D-SPEC-ja.md §8): a SpringArm3D's Camera3D in a player's scene
 * follows the player (followDistance its spring_length, followAvoid, round and up as the arm is turned, no lag); Phantom
 * Cameras in their Simple and Third Person modes follow their target (damping as followLag), the one of the highest priority
 * is the view, another mode is said in the report and stays where it was saved; the cameras follow as the stack plays. A Unity
 * scene's Cinemachine components are said in the report, its first camera is the view where it was saved.
 */
public class Follow3DImportTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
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
	private static double[] nums(String s) {
		String[] p = s.split(",");
		double[] v = new double[p.length];
		for (int i = 0; i < p.length; i++) v[i] = Double.parseDouble(p[i]);
		return v;
	}
	private static boolean near(String got, double d, double... want) {
		double[] g = nums(got);
		if (g.length != want.length) return false;
		for (int i = 0; i < g.length; i++) if (Math.abs(g[i] - want[i]) > d) return false;
		return true;
	}
	private static void run(PlayerSim sim, double seconds) {
		long end = sim.nanoTime() + (long) (seconds * 1e9);
		while (sim.nanoTime() < end) sim.turns(1);
	}

	static final String PCAM = "res://addons/phantom_camera/scripts/phantom_camera/phantom_camera_3d.gd";

	/** A player: a body (folded into its mesh), an arm turned 30° round and 20° up, 4 m long, a camera on it */
	static String player() {
		return String.join("\n", "[gd_scene load_steps=2 format=3]", "",
			"[sub_resource type=\"BoxMesh\" id=\"BodyMesh\"]", "size = Vector3(0.6, 1.8, 0.6)", "",
			"[node name=\"Player\" type=\"CharacterBody3D\"]", "",
			"[node name=\"Body\" type=\"MeshInstance3D\" parent=\".\"]", "position = Vector3(0, 0.9, 0)", "mesh = SubResource(\"BodyMesh\")", "",
			"[node name=\"Arm\" type=\"SpringArm3D\" parent=\".\"]", "position = Vector3(0, 1.5, 0)", "rotation = Vector3(-0.3490659, 0.5235988, 0)", "spring_length = 4.0", "",
			"[node name=\"Cam\" type=\"Camera3D\" parent=\"Arm\"]", "position = Vector3(0, 0, 4)", "fov = 70.0", "");
	}
	/** A level: the player at 2,0,0 (a body, its mesh, the arm as in player()), a hero, the scene's own camera, three Phantom Cameras */
	static String level() {
		return String.join("\n", "[gd_scene load_steps=5 format=3]", "",
			"[ext_resource type=\"Script\" path=\"" + PCAM + "\" id=\"2_pc\"]", "",
			"[sub_resource type=\"BoxMesh\" id=\"BodyMesh\"]", "size = Vector3(0.6, 1.8, 0.6)", "",
			"[sub_resource type=\"BoxMesh\" id=\"FloorMesh\"]", "size = Vector3(20, 0.2, 20)", "",
			"[sub_resource type=\"BoxMesh\" id=\"HeroMesh\"]", "size = Vector3(0.5, 1.6, 0.5)", "",
			"[sub_resource type=\"Resource\" id=\"Lens\"]", "fov = 60.0", "",
			"[node name=\"World\" type=\"Node3D\"]", "",
			"[node name=\"Floor\" type=\"MeshInstance3D\" parent=\".\"]", "position = Vector3(0, -0.1, 0)", "mesh = SubResource(\"FloorMesh\")", "",
			"[node name=\"Player\" type=\"CharacterBody3D\" parent=\".\"]", "position = Vector3(2, 0, 0)", "",
			"[node name=\"Body\" type=\"MeshInstance3D\" parent=\"Player\"]", "position = Vector3(0, 0.9, 0)", "mesh = SubResource(\"BodyMesh\")", "",
			"[node name=\"Arm\" type=\"SpringArm3D\" parent=\"Player\"]", "position = Vector3(0, 1.5, 0)", "rotation = Vector3(-0.3490659, 0.5235988, 0)", "spring_length = 4.0", "",
			"[node name=\"Cam\" type=\"Camera3D\" parent=\"Player/Arm\"]", "position = Vector3(0, 0, 4)", "fov = 70.0", "",
			"[node name=\"Main\" type=\"Camera3D\" parent=\".\"]", "position = Vector3(0, 5, 10)", "current = true", "",
			"[node name=\"Host\" type=\"Node\" parent=\"Main\"]", "",
			// (Simple: 30° down, follow_offset 6 m back along that and 1 m to the right; damped)
			"[node name=\"PSimple\" type=\"Node3D\" parent=\".\"]", "rotation = Vector3(-0.5235988, 0, 0)", "script = ExtResource(\"2_pc\")",
			"priority = 1", "follow_mode = 2", "follow_target = NodePath(\"../Hero\")", "follow_offset = Vector3(1, 3, 5.196152)",
			"follow_damping = true", "follow_damping_value = Vector3(0.2, 0.1, 0.2)", "camera_3d_resource = SubResource(\"Lens\")", "",
			// (Third Person: from +X, 20° up, 6 m; the highest priority)
			"[node name=\"PThird\" type=\"Node3D\" parent=\".\"]", "rotation = Vector3(-0.3490659, 1.5707963, 0)", "script = ExtResource(\"2_pc\")",
			"priority = 5", "follow_mode = 6", "follow_target = NodePath(\"../Hero\")", "follow_offset = Vector3(0, 1, 0)", "spring_length = 6.0", "",
			"[node name=\"PFramed\" type=\"Node3D\" parent=\".\"]", "position = Vector3(0, 3, 8)", "script = ExtResource(\"2_pc\")",
			"follow_mode = 5", "follow_target = NodePath(\"../Hero\")", "",
			// (the hero after the cameras that follow it)
			"[node name=\"Hero\" type=\"MeshInstance3D\" parent=\".\"]", "position = Vector3(-4, 0.8, 0)", "mesh = SubResource(\"HeroMesh\")", "");
	}

	static String unityScene() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:",
			"--- !u!1 &100", "GameObject:", "  m_Component:", "  - component: {fileID: 101}", "  - component: {fileID: 102}", "  - component: {fileID: 103}",
			"  m_Name: Main Camera", "  m_IsActive: 1",
			"--- !u!4 &101", "Transform:", "  m_GameObject: {fileID: 100}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 2, z: -8}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 0}",
			"--- !u!20 &102", "Camera:", "  m_GameObject: {fileID: 100}", "  m_ClearFlags: 1", "  field of view: 60", "  near clip plane: 0.3", "  far clip plane: 1000", "  orthographic: 0",
			"--- !u!114 &103", "MonoBehaviour:", "  m_GameObject: {fileID: 100}", "  m_Script: {fileID: 11500000, guid: 72ece51f2901e7445ab60da3685d6b5f, type: 3}",
			"  m_EditorClassIdentifier: Unity.Cinemachine::Unity.Cinemachine.CinemachineBrain", "  DefaultBlend:", "    Style: 1", "    Time: 2",
			"--- !u!1 &200", "GameObject:", "  m_Component:", "  - component: {fileID: 201}", "  - component: {fileID: 202}", "  - component: {fileID: 203}",
			"  m_Name: Follow Cam", "  m_IsActive: 1",
			"--- !u!4 &201", "Transform:", "  m_GameObject: {fileID: 200}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 4, z: -6}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 0}",
			"--- !u!114 &202", "MonoBehaviour:", "  m_GameObject: {fileID: 200}", "  m_Script: {fileID: 11500000, guid: f9dfa5b682dcd46bda6128250e975f58, type: 3}",
			"  m_EditorClassIdentifier: ", "  Priority:", "    Enabled: 1", "    m_Value: 10", "  Target:", "    TrackingTarget: {fileID: 0}", "  Lens:", "    FieldOfView: 50",
			"--- !u!114 &203", "MonoBehaviour:", "  m_GameObject: {fileID: 200}", "  m_Script: {fileID: 11500000, guid: aaaa00000000000000000000000000ff, type: 3}",
			"  m_EditorClassIdentifier: ", "  FollowOffset: {x: 0, y: 4, z: -6}", "  TrackerSettings:", "    BindingMode: 1",
			"--- !u!1 &300", "GameObject:", "  m_Component:", "  - component: {fileID: 301}", "  - component: {fileID: 302}", "  m_Name: Old Vcam", "  m_IsActive: 1",
			"--- !u!4 &301", "Transform:", "  m_GameObject: {fileID: 300}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 3, y: 4, z: -6}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 0}",
			"--- !u!114 &302", "MonoBehaviour:", "  m_GameObject: {fileID: 300}", "  m_Script: {fileID: 11500000, guid: 45e653bab7fb20e499bda25e1b646fea, type: 3}",
			"  m_EditorClassIdentifier: ", "  m_Priority: 10", "  m_Follow: {fileID: 0}", "  m_LookAt: {fileID: 0}", "  m_Lens:", "    FieldOfView: 40", "");
	}

	public static void main(String[] args) throws Exception {
		PCARD.language = "en";
		Path dir = Files.createTempDirectory("hz-follow-import");
		Path folder = dir.resolve("Import.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());

		// ---- Godot: a SpringArm3D and Phantom Cameras
		Path g = dir.resolve("Arena");
		Files.createDirectories(g.resolve("addons/phantom_camera/scripts/phantom_camera"));
		Files.writeString(g.resolve("project.godot"), "; Engine configuration file.\nconfig_version=5\n\n[application]\nconfig/name=\"Arena\"\n");
		Files.writeString(g.resolve("LICENSE.txt"), "CC0 1.0 Universal (Creative Commons Zero)\n");
		Files.writeString(g.resolve("addons/phantom_camera/scripts/phantom_camera/phantom_camera_3d.gd"), "@tool\nclass_name PhantomCamera3D\nextends Node3D\n");
		Files.writeString(g.resolve("main.tscn"), level());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "importAssets3D \"" + g + "\"");
		String rep = fn(sim, "it");
		check(rep.contains("SpringArm3D became camera3D \"Cam\" following \"Body\""), "the arm's camera follows the player's mesh: " + rep);
		check(rep.contains("Phantom Camera (Simple) became camera3D \"PSimple\" following \"Hero\"")
			&& rep.contains("Phantom Camera (Third Person) became camera3D \"PThird\" following \"Hero\""), "Simple and Third Person follow: " + rep);
		check(rep.contains("PFramed: Phantom Camera's Framed follow mode is not taken in"), "another mode is said: " + rep);
		check(!rep.matches("(?s).*not taken in: [^\n]*SpringArm3D.*"), "the arm is not left: " + rep);

		// the arm: 4 m from 0.6 m over the body's middle (the arm's place on the player), 30° round, 20° up, walls, no lag
		check(fn(sim, "the followTarget of camera3D \"Cam\"").equals("Body"), "the arm's camera follows " + fn(sim, "the followTarget of camera3D \"Cam\""));
		check(fn(sim, "the followDistance of camera3D \"Cam\"").equals("4"), "spring_length: " + fn(sim, "the followDistance of camera3D \"Cam\""));
		check(near(fn(sim, "the followYaw of camera3D \"Cam\""), 1e-3, 30) && near(fn(sim, "the followPitch of camera3D \"Cam\""), 1e-3, 20),
			"round and up as the arm: " + fn(sim, "the followYaw of camera3D \"Cam\"") + " / " + fn(sim, "the followPitch of camera3D \"Cam\""));
		check(near(fn(sim, "the followOffset of camera3D \"Cam\""), 1e-3, 0, 0.6, 0), "the arm's place: " + fn(sim, "the followOffset of camera3D \"Cam\""));
		check(fn(sim, "the followAvoid of camera3D \"Cam\"").equals("true") && fn(sim, "the followLag of camera3D \"Cam\"").equals("0"), "walls, no lag");
		check(fn(sim, "the fieldOfView of camera3D \"Cam\"").equals("70"), "its lens: " + fn(sim, "the fieldOfView of camera3D \"Cam\""));
		double c20 = Math.cos(Math.toRadians(20)), s20 = Math.sin(Math.toRadians(20));
		check(near(fn(sim, "the position of camera3D \"Cam\""), 2e-3, 2 + 4 * c20 * 0.5, 1.5 + 4 * s20, 4 * c20 * Math.cos(Math.toRadians(30))),
			"at the arm's end: " + fn(sim, "the position of camera3D \"Cam\""));
		check(near(fn(sim, "the rotation of camera3D \"Cam\""), 2e-3, -20, 30, 0), "looking at the arm's root: " + fn(sim, "the rotation of camera3D \"Cam\""));

		// Simple: where follow_offset puts it, turned as it was put (6 m along the way it looks, 1 m to the right); damped
		check(fn(sim, "the followDistance of camera3D \"PSimple\"").equals("6") && near(fn(sim, "the followPitch of camera3D \"PSimple\""), 1e-3, 30)
			&& near(fn(sim, "the followYaw of camera3D \"PSimple\""), 1e-3, 0), "Simple's arm: " + fn(sim, "the followDistance of camera3D \"PSimple\""));
		check(near(fn(sim, "the followOffset of camera3D \"PSimple\""), 1e-3, 1, 0, 0), "the rest of its offset: " + fn(sim, "the followOffset of camera3D \"PSimple\""));
		check(near(fn(sim, "the position of camera3D \"PSimple\""), 2e-3, -3, 3.8, 5.196152), "where Phantom Camera puts it: " + fn(sim, "the position of camera3D \"PSimple\""));
		check(near(fn(sim, "the followLag of camera3D \"PSimple\""), 1e-3, Math.exp(-10.0 / 60), Math.exp(-20.0 / 60)), "its damping as followLag: " + fn(sim, "the followLag of camera3D \"PSimple\""));
		check(fn(sim, "the followAvoid of camera3D \"PSimple\"").equals("false") && fn(sim, "the fieldOfView of camera3D \"PSimple\"").equals("60"), "no walls; its lens");

		// Third Person: the view (the highest priority); from +X, 20° up, 6 m from 1 m over the hero, walls
		check(fn(sim, "the camera of this card").equals("PThird"), "the Phantom Camera of the highest priority is the view: " + fn(sim, "the camera of this card"));
		check(fn(sim, "the followDistance of camera3D \"PThird\"").equals("6") && near(fn(sim, "the followYaw of camera3D \"PThird\""), 1e-3, 90)
			&& near(fn(sim, "the followPitch of camera3D \"PThird\""), 1e-3, 20) && near(fn(sim, "the followOffset of camera3D \"PThird\""), 1e-3, 0, 1, 0)
			&& fn(sim, "the followAvoid of camera3D \"PThird\"").equals("true") && fn(sim, "the followLag of camera3D \"PThird\"").equals("0"),
			"Third Person: " + fn(sim, "the followYaw of camera3D \"PThird\"") + " " + fn(sim, "the followOffset of camera3D \"PThird\""));
		check(fn(sim, "the followTarget of camera3D \"PFramed\"").isEmpty() && near(fn(sim, "the position of camera3D \"PFramed\""), 1e-3, 0, 3, 8),
			"Framed stays where it was saved");
		check(fn(sim, "the followTarget of camera3D \"Main\"").isEmpty() && near(fn(sim, "the position of camera3D \"Main\""), 1e-3, 0, 5, 10), "the scene's own camera");

		// as the stack plays: the hero moves, the cameras go with it
		msg(sim, "set the position of model3D \"Hero\" to -4,0.8,-3");
		run(sim, 0.2);
		check(near(fn(sim, "the position of camera3D \"PThird\""), 2e-3, -4 + 6 * c20, 1.8 + 6 * s20, -3), "Third Person follows: " + fn(sim, "the position of camera3D \"PThird\""));
		run(sim, 3);
		check(near(fn(sim, "the position of camera3D \"PSimple\""), 2e-2, -3, 3.8, 2.196152), "Simple follows, damped: " + fn(sim, "the position of camera3D \"PSimple\""));

		// ---- a player's own scene: the arm on its root, a body, follows the body's mesh (the root of a level is no such thing)
		Path solo = dir.resolve("Solo");
		Files.createDirectories(solo);
		Files.writeString(solo.resolve("project.godot"), "config_version=5\n");
		Files.writeString(solo.resolve("LICENSE.txt"), "CC0 1.0 Universal (Creative Commons Zero)\n");
		Files.writeString(solo.resolve("player.tscn"), player());
		Files.writeString(solo.resolve("level.tscn"), String.join("\n", "[gd_scene format=3]", "", "[sub_resource type=\"BoxMesh\" id=\"M\"]", "",
			"[node name=\"Level\" type=\"Node3D\"]", "", "[node name=\"Rock\" type=\"MeshInstance3D\" parent=\".\"]", "mesh = SubResource(\"M\")", "",
			"[node name=\"Pole\" type=\"SpringArm3D\" parent=\".\"]", "position = Vector3(0, 2, 0)", "collision_mask = 0", "",
			"[node name=\"PoleCam\" type=\"Camera3D\" parent=\"Pole\"]", ""));
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "importAssets3D \"" + solo + "\"");
		rep = fn(sim, "it");
		check(rep.contains("player.tscn: SpringArm3D became camera3D \"Cam\" following \"Body\"") && fn(sim, "the followTarget of camera3D \"Cam\"").equals("Body")
			&& near(fn(sim, "the position of camera3D \"Cam\""), 2e-3, 4 * c20 * 0.5, 1.5 + 4 * s20, 4 * c20 * Math.cos(Math.toRadians(30))), "a player's scene: " + rep);
		check(rep.contains("level.tscn: PoleCam: what it follows is not in the scene") && fn(sim, "the followTarget of camera3D \"PoleCam\"").isEmpty(),
			"an arm on a level's root follows nothing: " + rep);

		// ---- Unity: Cinemachine said, the first camera the view where it was saved
		Path u = dir.resolve("UnityCams");
		Files.createDirectories(u.resolve("Assets"));
		Files.writeString(u.resolve("LICENSE.txt"), "CC0 1.0 Universal (Creative Commons Zero)\n");
		Files.writeString(u.resolve("Assets/Main.unity"), unityScene());
		Files.writeString(u.resolve("Assets/Main.unity.meta"), "fileFormatVersion: 2\nguid: aaaa0000000000000000000000000077\n");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "importAssets3D \"" + u + "\"");
		rep = fn(sim, "it");
		check(rep.contains("Cinemachine is not taken in, the cameras stay where they were saved: CinemachineBrain (Main Camera), CinemachineCamera (Follow Cam), "
			+ "Cinemachine follow (Follow Cam), CinemachineVirtualCamera (Old Vcam)"), "Cinemachine said: " + rep);
		check(!rep.contains("MonoBehaviour"), "not as unknown parts: " + rep);
		check(fn(sim, "the camera of this card").equals("Main Camera"), "the first camera is the view: " + fn(sim, "the camera of this card"));
		check(near(fn(sim, "the position of camera3D \"Main Camera\""), 1e-3, 0, 2, 8), "where it was saved (Unity's z turned round): " + fn(sim, "the position of camera3D \"Main Camera\""));
		check(fn(sim, "the followTarget of camera3D \"Main Camera\"").isEmpty(), "following nothing");
		System.out.println("Follow3DImportTest: OK");
		System.exit(0);
	}
}
