import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 3D particles from game engines (PARTICLE-3D-SPEC-ja.md §9, stage 4): a Godot 4 GPUParticles3D (ParticleProcessMaterial: a
 * box, speeds, a scale curve, a colour ramp, damping, collision with a sub-emitter at a hit; a QuadMesh with an additive,
 * flipbook material) and a CPUParticles3D, a Godot 3 Particles (local, one shot); a Unity ParticleSystem (a cone, two
 * constant lifetimes, the colour and size over life, world space, a burst, collision with the world and a collision
 * sub-emitter, a stretched renderer with an additive material) turned so its z is the emitter's y; the report names what was
 * only near.
 */
public class Particle3DImportTest {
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
	private static String p(PlayerSim sim, String prop, String name) { return fn(sim, "the " + prop + " of emitter3D \"" + name + "\""); }

	static final String GODOT4 = String.join("\n",
		"[gd_scene load_steps=8 format=3]",
		"",
		"[ext_resource type=\"Texture2D\" path=\"res://fx/smoke.png\" id=\"1_tex\"]",
		"",
		"[sub_resource type=\"Curve\" id=\"Curve_a\"]",
		"_data = [Vector2(0, 0.5), 0.0, 0.0, 0, 0, Vector2(1, 2), 0.0, 0.0, 0, 0]",
		"point_count = 2",
		"",
		"[sub_resource type=\"CurveTexture\" id=\"CurveTexture_a\"]",
		"curve = SubResource(\"Curve_a\")",
		"",
		"[sub_resource type=\"Gradient\" id=\"Gradient_a\"]",
		"colors = PackedColorArray(1, 1, 0, 1, 1, 0, 0, 0)",
		"",
		"[sub_resource type=\"GradientTexture1D\" id=\"GradientTexture1D_a\"]",
		"gradient = SubResource(\"Gradient_a\")",
		"",
		"[sub_resource type=\"ParticleProcessMaterial\" id=\"PPM_a\"]",
		"emission_shape = 3",
		"emission_box_extents = Vector3(2, 0.5, 1)",
		"direction = Vector3(0, 1, 0)",
		"spread = 20.0",
		"gravity = Vector3(0, -2, 0)",
		"initial_velocity_min = 1.0",
		"initial_velocity_max = 3.0",
		"damping_min = 1.0",
		"damping_max = 1.0",
		"scale_curve = SubResource(\"CurveTexture_a\")",
		"color_ramp = SubResource(\"GradientTexture1D_a\")",
		"collision_mode = 1",
		"collision_bounce = 0.4",
		"sub_emitter_mode = 3",
		"sub_emitter_amount_at_collision = 3",
		"",
		"[sub_resource type=\"StandardMaterial3D\" id=\"Mat_a\"]",
		"transparency = 1",
		"blend_mode = 1",
		"shading_mode = 0",
		"billboard_mode = 3",
		"particles_anim_h_frames = 4",
		"particles_anim_v_frames = 2",
		"albedo_texture = ExtResource(\"1_tex\")",
		"",
		"[sub_resource type=\"QuadMesh\" id=\"Quad_a\"]",
		"material = SubResource(\"Mat_a\")",
		"size = Vector2(0.5, 0.5)",
		"",
		"[node name=\"Fx\" type=\"Node3D\"]",
		"",
		"[node name=\"Fountain\" type=\"GPUParticles3D\" parent=\".\"]",
		"transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 1, 2, 3)",
		"amount = 40",
		"lifetime = 2.0",
		"sub_emitter = NodePath(\"../Drips\")",
		"process_material = SubResource(\"PPM_a\")",
		"draw_pass_1 = SubResource(\"Quad_a\")",
		"",
		"[node name=\"Drips\" type=\"CPUParticles3D\" parent=\".\"]",
		"emitting = false",
		"amount = 30",
		"lifetime = 0.5",
		"local_coords = true",
		"emission_shape = 1",
		"emission_sphere_radius = 0.2",
		"spread = 180.0",
		"initial_velocity_min = 0.5",
		"initial_velocity_max = 0.5",
		"color = Color(0.5, 0.5, 1, 0.8)",
		"trail_enabled = true",
		"");

	static final String GODOT3 = String.join("\n",
		"[gd_scene load_steps=3 format=2]",
		"",
		"[sub_resource type=\"ParticlesMaterial\" id=1]",
		"emission_shape = 1",
		"emission_sphere_radius = 0.5",
		"initial_velocity = 4.0",
		"initial_velocity_random = 0.5",
		"",
		"[sub_resource type=\"QuadMesh\" id=2]",
		"",
		"[node name=\"Puff\" type=\"Particles\"]",
		"amount = 20",
		"lifetime = 0.5",
		"one_shot = true",
		"explosiveness = 0.0",
		"process_material = SubResource( 1 )",
		"draw_pass_1 = SubResource( 2 )",
		"");

	static final String PS = "aaaa0000000000000000000000000011", MAT = "aaaa0000000000000000000000000012", TEX = "aaaa0000000000000000000000000013",
		SCENE = "aaaa0000000000000000000000000014";
	static String meta(String guid) { return "fileFormatVersion: 2\nguid: " + guid + "\n"; }

	static String unityScene() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:",
			"--- !u!1 &100", "GameObject:", "  m_Component:", "  - component: {fileID: 101}", "  - component: {fileID: 102}", "  - component: {fileID: 103}",
			"  m_Name: Sparks", "  m_IsActive: 1",
			"--- !u!4 &101", "Transform:", "  m_GameObject: {fileID: 100}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 1, y: 0, z: 2}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 0}",
			"--- !u!198 &102", "ParticleSystem:", "  m_GameObject: {fileID: 100}", "  lengthInSec: 2", "  looping: 1", "  prewarm: 1", "  playOnAwake: 1",
			"  moveWithTransform: 1",
			"  InitialModule:", "    enabled: 1",
			"    startLifetime:", "      serializedVersion: 2", "      minMaxState: 3", "      scalar: 1.5", "      minScalar: 0.5",
			"    startSpeed:", "      serializedVersion: 2", "      minMaxState: 0", "      scalar: 6",
			"    startSize:", "      serializedVersion: 2", "      minMaxState: 0", "      scalar: 0.2",
			"    startColor:", "      serializedVersion: 2", "      minMaxState: 0", "      maxColor: {r: 1, g: 0.5, b: 0, a: 1}",
			"    gravityModifier:", "      serializedVersion: 2", "      minMaxState: 0", "      scalar: 1",
			"    maxNumParticles: 500",
			"  ShapeModule:", "    enabled: 1", "    type: 4", "    angle: 15", "    radius:", "      value: 0.3",
			"  EmissionModule:", "    enabled: 1", "    rateOverTime:", "      serializedVersion: 2", "      minMaxState: 0", "      scalar: 50",
			"    m_BurstCount: 0", "    m_Bursts: []",
			"  ColorModule:", "    enabled: 1", "    gradient:", "      serializedVersion: 2", "      minMaxState: 1", "      maxGradient:",
			"        serializedVersion: 2", "        key0: {r: 1, g: 1, b: 1, a: 1}", "        key1: {r: 1, g: 0, b: 0, a: 0}",
			"        ctime0: 0", "        ctime1: 65535", "        atime0: 0", "        atime1: 65535", "        m_NumColorKeys: 2", "        m_NumAlphaKeys: 2",
			"  SizeModule:", "    enabled: 1", "    curve:", "      serializedVersion: 2", "      minMaxState: 1", "      scalar: 1",
			"      maxCurve:", "        serializedVersion: 2", "        m_Curve:", "        - serializedVersion: 3", "          time: 0", "          value: 1",
			"        - serializedVersion: 3", "          time: 1", "          value: 0.25",
			"  CollisionModule:", "    enabled: 1", "    type: 1", "    m_Bounce:", "      serializedVersion: 2", "      minMaxState: 0", "      scalar: 0.5",
			"    m_LifetimeLoss:", "      serializedVersion: 2", "      minMaxState: 0", "      scalar: 1",
			"  SubModule:", "    enabled: 1", "    subEmitters:", "    - serializedVersion: 3", "      emitter: {fileID: 202}", "      type: 1", "      properties: 0",
			"  TrailModule:", "    enabled: 1",
			"--- !u!199 &103", "ParticleSystemRenderer:", "  m_GameObject: {fileID: 100}", "  m_RenderMode: 1", "  m_VelocityScale: 0.05", "  m_LengthScale: 2",
			"  m_Materials:", "  - {fileID: 2100000, guid: " + MAT + ", type: 2}",
			"--- !u!1 &200", "GameObject:", "  m_Component:", "  - component: {fileID: 201}", "  - component: {fileID: 202}", "  m_Name: Flash", "  m_IsActive: 1",
			"--- !u!4 &201", "Transform:", "  m_GameObject: {fileID: 200}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 0, z: 0}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 0}",
			"--- !u!198 &202", "ParticleSystem:", "  m_GameObject: {fileID: 200}", "  lengthInSec: 1", "  looping: 0", "  playOnAwake: 0", "  moveWithTransform: 1",
			"  InitialModule:", "    startLifetime:", "      minMaxState: 0", "      scalar: 0.3",
			"  ShapeModule:", "    enabled: 1", "    type: 0", "    radius:", "      value: 0.1",
			"  EmissionModule:", "    enabled: 1", "    rateOverTime:", "      minMaxState: 0", "      scalar: 0",
			"    m_Bursts:", "    - serializedVersion: 2", "      time: 0", "      countCurve:", "        minMaxState: 0", "        scalar: 5", "      cycleCount: 1",
			"");
	}
	static String material() {
		return String.join("\n", "%YAML 1.1", "--- !u!21 &2100000", "Material:", "  m_Name: SparkAdditive",
			"  m_Shader: {fileID: 200, guid: 0000000000000000f000000000000000, type: 0}",
			"  m_SavedProperties:", "    m_TexEnvs:", "    - _MainTex:", "        m_Texture: {fileID: 2800000, guid: " + TEX + ", type: 3}",
			"    m_Floats:", "    - _InvFade: 1", "");
	}

	public static void main(String[] args) throws Exception {
		PCARD.language = "en";
		Path dir = Files.createTempDirectory("hz-particles-import");
		Path folder = dir.resolve("P.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");

		// ---- Godot 4 and 3
		Path g = dir.resolve("fx-project");
		Files.createDirectories(g.resolve("fx"));
		Files.writeString(g.resolve("project.godot"), "config_version=5\n");
		Files.writeString(g.resolve("LICENSE.txt"), "CC0 1.0 Universal (Creative Commons Zero)\n");
		Files.write(g.resolve("fx/smoke.png"), EngineAssetsTest.png(0xffcccccc));
		Files.writeString(g.resolve("fountain.tscn"), GODOT4);
		Files.writeString(g.resolve("puff.tscn"), GODOT3);
		msg(sim, "importAssets3D \"" + g + "\"");
		String rep = fn(sim, "it");
		check(rep.contains("the particles of Fountain have near values for: collision, damping"), "Fountain's near values: " + rep);
		check(rep.contains("the particles of Drips have near values for: trail"), "Drips' near values: " + rep);
		check(p(sim, "emitRate", "Fountain").equals("20") && p(sim, "lifetime", "Fountain").equals("2"), "amount / lifetime: " + p(sim, "emitRate", "Fountain"));
		check(p(sim, "emitShape", "Fountain").equals("box 4,1,2"), "the box's extents doubled: " + p(sim, "emitShape", "Fountain"));
		check(p(sim, "speed", "Fountain").equals("1,3") && p(sim, "spread", "Fountain").equals("20") && p(sim, "direction", "Fountain").equals("0,1,0")
			&& p(sim, "gravity", "Fountain").equals("0,-2,0"), "speeds, spread, direction, gravity");
		check(p(sim, "size", "Fountain").equals("0.25,1"), "quad 0.5 × the curve 0.5 → 2: " + p(sim, "size", "Fountain"));
		check(p(sim, "color", "Fountain").equals("255,255,0,255,0,0") && p(sim, "opacity", "Fountain").equals("100,0"), "the ramp: "
			+ p(sim, "color", "Fountain") + " / " + p(sim, "opacity", "Fountain"));
		check(p(sim, "blend", "Fountain").equals("add") && p(sim, "particle", "Fountain").startsWith("assets/3d/")
			&& p(sim, "particleFrames", "Fountain").startsWith("4,2"), "the material: add, the picture, the flipbook: " + p(sim, "particleFrames", "Fountain"));
		check(p(sim, "space", "Fountain").equals("world") && fn(sim, "the position of emitter3D \"Fountain\"").equals("1,2,3"), "world, its place");
		check(p(sim, "collide", "Fountain").equals("ground 0") && p(sim, "collideBounce", "Fountain").equals("0.4")
			&& p(sim, "subEmitter", "Fountain").equals("Drips") && p(sim, "subEmitCount", "Fountain").equals("3"), "collision and the sub-emitter at a hit");
		check(Double.parseDouble(p(sim, "drag", "Fountain")) > 0, "damping as drag");
		check(p(sim, "emitting", "Drips").equals("false") && p(sim, "space", "Drips").equals("local") && p(sim, "emitShape", "Drips").equals("sphere 0.2")
			&& p(sim, "color", "Drips").equals("128,128,255") && p(sim, "opacity", "Drips").equals("80"), "a CPUParticles3D: " + p(sim, "color", "Drips"));
		check(p(sim, "emitRate", "Puff").equals("40") && p(sim, "duration", "Puff").equals("0.5") && p(sim, "speed", "Puff").equals("2,4")
			&& p(sim, "space", "Puff").equals("local") && p(sim, "direction", "Puff").equals("1,0,0"), "Godot 3, one shot, local by default: "
			+ p(sim, "emitRate", "Puff") + " " + p(sim, "duration", "Puff") + " " + p(sim, "speed", "Puff"));

		// ---- Unity
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		Path u = dir.resolve("UnityFx");
		Path a = u.resolve("Assets");
		Files.createDirectories(a);
		Files.writeString(u.resolve("LICENSE.txt"), "CC0 1.0 Universal (Creative Commons Zero)\n");
		Files.writeString(a.resolve("Fx.unity"), unityScene()); Files.writeString(a.resolve("Fx.unity.meta"), meta(SCENE));
		Files.writeString(a.resolve("SparkAdditive.mat"), material()); Files.writeString(a.resolve("SparkAdditive.mat.meta"), meta(MAT));
		Files.write(a.resolve("spark.png"), EngineAssetsTest.png(0xffffffff)); Files.writeString(a.resolve("spark.png.meta"), meta(TEX));
		msg(sim, "importAssets3D \"" + u + "\"");
		rep = fn(sim, "it");
		check(rep.contains("the particles of Sparks have near values for: Trail, stretch"), "Sparks' near values: " + rep);
		check(p(sim, "lifetime", "Sparks").equals("0.5,1.5") && p(sim, "speed", "Sparks").equals("6") && p(sim, "gravity", "Sparks").equals("0,-9.81,0"), "the main module");
		check(p(sim, "emitShape", "Sparks").equals("cone 15,0.3") && p(sim, "direction", "Sparks").equals("0,1,0"), "a cone along the emitter's y");
		String[] rot = fn(sim, "the rotation of emitter3D \"Sparks\"").split(",");
		check(Math.abs(Double.parseDouble(rot[0]) + 90) < 0.05 && Math.abs(Double.parseDouble(rot[1])) < 0.05 && Math.abs(Double.parseDouble(rot[2])) < 0.05 && fn(sim, "the position of emitter3D \"Sparks\"").equals("1,0,-2"),
			"turned so Unity's z is its y: " + fn(sim, "the rotation of emitter3D \"Sparks\""));
		check(p(sim, "color", "Sparks").equals("255,128,0,255,0,0") && p(sim, "opacity", "Sparks").equals("100,0"), "start colour × colour over life: " + p(sim, "color", "Sparks"));
		check(p(sim, "size", "Sparks").equals("0.2,0.05") && p(sim, "space", "Sparks").equals("world") && p(sim, "prewarm", "Sparks").equals("2"), "size over life, world, prewarm");
		check(p(sim, "facing", "Sparks").equals("velocity") && p(sim, "stretch", "Sparks").equals("0.05") && p(sim, "blend", "Sparks").equals("add")
			&& p(sim, "particle", "Sparks").startsWith("assets/3d/"), "stretched, additive, the picture");
		check(p(sim, "collide", "Sparks").equals("physics") && p(sim, "collideBounce", "Sparks").equals("0.5") && p(sim, "collideLife", "Sparks").equals("0"),
			"collision with the world");
		check(p(sim, "subEmitter", "Sparks").equals("Flash") && p(sim, "subEmitCount", "Sparks").equals("5") && p(sim, "emitRate", "Flash").equals("0")
			&& p(sim, "emitting", "Flash").equals("false"), "the collision sub-emitter sends its burst: " + p(sim, "subEmitCount", "Sparks"));
		check(p(sim, "emitShape", "Flash").equals("sphere 0.1") && p(sim, "direction", "Flash").equals("outward"), "a sphere sends outward");
		check(fn(sim, "the maxParticles of emitter3D \"Sparks\"").equals("500"), "the most out");

		// ---- out to HyperCard and OpenXTalk (§9): a warning; the emitters left out, named in a comment, their lines made comments
		OStack st = HZ.stack();
		int all = StackFormat.emitters3D(st);
		check(all == 5, "the stack's emitters: " + all);
		java.io.File hc = dir.resolve("out.stack").toFile();
		HCExport.Result r = HCExport.exportStack(st, hc, StackTextEncoding.ROMAN);
		check(r.warnings.contains("5 3D particle emitter(s) were not exported (HyperCard has none)."), "HCExport's warning: " + r.warnings);
		OCard cd = st.curCard;
		cd.setScript("on openCard\n  start emitter3D \"Sparks\"\n  set the emitRate of emitter3D \"Sparks\" to 9\n  put 1 into x\nend openCard");
		int out = SpriteExport.emitters3DOut(st), lines = SpriteExport.emittersToScripts(st);
		String script = String.join("\n", cd.scriptList);
		check(out == 5 && StackFormat.emitters3D(st) == 0, "all left out: " + out);
		check(script.startsWith("-- emitter3D \"Sparks\" (not converted)\n-- emitter3D \"Flash\" (not converted)\non openCard"), "named in the card's script: " + script);
		check(lines >= 2 && script.contains("  -- (particles are not carried to OpenXTalk) start emitter3D") && script.contains("-- (particles are not carried to OpenXTalk) set the emitRate")
			&& script.contains("\n  put 1 into x"), "their lines made comments: " + script);
		System.out.println("Particle3DImportTest: OK");
		System.exit(0);
	}
}
