import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * State machines from Godot and Unity (STATE-MACHINE-SPEC-ja.md §7): a Godot project's StateChart (tests/data/godot/states,
 * the addon's scripts there empty stand-ins) gives the object it is on its states and the state it starts in, nested compound
 * states as one list of their atomic states; a chart with parallel states the card's, said in the report; its transitions
 * after a time (no event, no guard) stateTimeouts set in the object's enterState, the start state's saved (stage 4, §15); the
 * other transitions, LimboAI's LimboHSM and an AnimationTree's state machine in the report. A Unity scene's Animator: its
 * controller's states the node's, an exit time without conditions its state's stateTimeout (the exit time times the clip's
 * length over the state's speed), the transitions on parameters in the report.
 */
public class StateImportTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String e) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + e);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + e + ": " + sim.posts.subList(before, sim.posts.size()));
	}

	static String unityScene() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:",
			"--- !u!1 &100", "GameObject:", "  m_Component:", "  - component: {fileID: 101}", "  - component: {fileID: 102}", "  - component: {fileID: 103}",
			"  m_Name: Hero", "  m_IsActive: 1",
			"--- !u!4 &101", "Transform:", "  m_GameObject: {fileID: 100}", "  m_LocalRotation: {x: 0, y: 0, z: 0, w: 1}", "  m_LocalPosition: {x: 0, y: 2, z: -8}",
			"  m_LocalScale: {x: 1, y: 1, z: 1}", "  m_Children: []", "  m_Father: {fileID: 0}",
			"--- !u!20 &102", "Camera:", "  m_GameObject: {fileID: 100}", "  m_ClearFlags: 1", "  field of view: 60", "  near clip plane: 0.3", "  far clip plane: 1000", "  orthographic: 0",
			"--- !u!95 &103", "Animator:", "  m_GameObject: {fileID: 100}", "  m_Enabled: 1",
			"  m_Controller: {fileID: 9100000, guid: bbbb0000000000000000000000000091, type: 2}", "");
	}

	static String unityController() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:",
			"--- !u!91 &9100000", "AnimatorController:", "  m_Name: Hero", "  m_AnimatorLayers:", "  - serializedVersion: 5", "    m_Name: Base Layer",
			"    m_StateMachine: {fileID: 1107000}",
			"--- !u!1107 &1107000", "AnimatorStateMachine:", "  m_Name: Base Layer", "  m_ChildStates:", "  - serializedVersion: 1",
			"    m_State: {fileID: 1102001}", "  - serializedVersion: 1", "    m_State: {fileID: 1102002}", "  - serializedVersion: 1", "    m_State: {fileID: 1102003}",
			"  m_DefaultState: {fileID: 1102002}",
			"--- !u!1102 &1102001", "AnimatorState:", "  m_Name: Run", "  m_Speed: 1", "  m_Transitions:", "  - {fileID: 1101001}", "  m_Motion: {fileID: 0}",
			"--- !u!1102 &1102002", "AnimatorState:", "  m_Name: Idle", "  m_Speed: 1", "  m_Transitions: []", "  m_Motion: {fileID: 0}",
			"--- !u!1102 &1102003", "AnimatorState:", "  m_Name: Jump", "  m_Speed: 2", "  m_Transitions:", "  - {fileID: 1101002}",
			"  m_Motion: {fileID: 7400000, guid: bbbb0000000000000000000000000074, type: 2}",
			// Run → Idle on a parameter; Jump → Idle at 0.9 of its clip (0.8 s at speed 2: 0.36 s)
			"--- !u!1101 &1101001", "AnimatorStateTransition:", "  m_Conditions:", "  - m_ConditionMode: 2", "    m_ConditionEvent: Moving", "    m_EventTreshold: 0",
			"  m_DstState: {fileID: 1102002}", "  m_HasExitTime: 0", "  m_ExitTime: 0.75",
			"--- !u!1101 &1101002", "AnimatorStateTransition:", "  m_Conditions: []", "  m_DstState: {fileID: 1102002}", "  m_HasExitTime: 1", "  m_ExitTime: 0.9", "");
	}

	static String unityJumpClip() {
		return String.join("\n", "%YAML 1.1", "%TAG !u! tag:unity3d.com,2011:", "--- !u!74 &7400000", "AnimationClip:", "  m_Name: Jump",
			"  m_PositionCurves: []", "  m_RotationCurves: []", "  m_ScaleCurves: []", "  m_FloatCurves: []",
			"  m_AnimationClipSettings:", "    m_StartTime: 0", "    m_StopTime: 0.8", "    m_LoopTime: 0", "");
	}

	public static void main(String[] args) throws Exception {
		PCARD.language = "en";
		Path dir = Files.createTempDirectory("hz-state-import");
		Path root = Path.of(System.getProperty("hz.root", "."));

		// ---- Godot: a project's StateCharts
		GodotProjectImport.Plan p = GodotProjectImport.plan(root.resolve("tests/data/godot/states").toFile());
		p.license = "Own work";
		File made = dir.resolve("Charts.hzb").toFile();
		EngineAssetImport.Report r = GodotProjectImport.run(p, made);
		String rep = String.join("\n", r.taken) + "\n" + String.join("\n", r.notes);
		check(rep.contains("main.tscn: the StateChart Player/StateChart → the states of card shape \"Body\": Idle, Walk, Sleep, Air; it starts in Idle"),
			"the player's chart: its atomic states, the nested one's start: " + rep);
		check(rep.contains("main.tscn: the transitions after a time of the StateChart Player/StateChart → stateTimeouts set in the enterState of card shape \"Body\": Idle → Sleep after 5 s; Air → Idle after 0.8 s"),
			"its transitions after a time: " + rep);
		check(rep.contains("main.tscn: the StateChart Level → the states of card \"Main\": Calm, Loud, Day, Night; it starts in Calm")
			&& rep.contains("the StateChart Level has parallel states: here they are one list"), "a chart with parallel states: the card's, said: " + rep);
		check(rep.contains("Idle → Walk (on \"move\"); Walk → Idle (on \"stop\", after 0.5 s); Ground → Air (on \"jump\"); Idle → Walk (after 9 s)")
			&& !rep.contains("Air → Ground"), "the other transitions in the report (a state's longer one after a time too): " + rep);
		check(rep.contains("the AnimationTree Anim has a state machine, not taken in") && rep.contains("(its states: idle, run)"), "the AnimationTree's: " + rep);
		check(rep.contains("LimboAI's state machine Brain is not taken in (its states: Patrol, Chase)"), "LimboAI's: " + rep);
		Path folder = dir.resolve("Open.hzb");
		NavigationTest.copyDir(HzMigrate.unzipped(made).toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OObject body = null;
		for (OShape pt : HZ.stack().curCard.shapeList) if (pt.getShortName().contains("Body")) body = pt;
		check(States.get(body, "state").equals("Idle") && States.get(body, "states").equals("Idle\nWalk\nSleep\nAir") && States.get(body, "statetimeout").equals("5,Sleep"),
			"the shape's states in the stack, its start's timeout saved: " + States.get(body, "states") + " " + States.get(body, "statetimeout"));
		// (by the time: Air → Idle after 0.8 s, then Idle's own again; the sim's clock goes on in the message itself)
		CorePlayerTest.msg(sim, "set the state of card shape \"Body\" to \"Air\"");
		for (long end = sim.nanoTime() + 2_000_000_000L; sim.nanoTime() < end; ) sim.turns(1);
		check(States.get(body, "state").equals("Idle") && States.get(body, "previousstate").equals("Air") && States.get(body, "statetimeout").equals("5,Sleep"),
			"Air went to Idle by its time: " + States.get(body, "state") + " " + States.get(body, "previousstate") + " " + States.get(body, "statetimeout"));
		for (long end = sim.nanoTime() + 6_000_000_000L; sim.nanoTime() < end; ) sim.turns(1);
		check(States.get(body, "state").equals("Sleep") && States.get(body, "statetimeout").isEmpty(), "then Idle to Sleep: " + States.get(body, "state"));
		check(fn(sim, "the state of this card").equals("Calm") && fn(sim, "the states of this card").equals("Calm\nLoud\nDay\nNight"), "the card's");
		CorePlayerTest.msg(sim, "set the state of card shape \"Body\" to \"Fly\"");
		check(fn(sim, "the state of card shape \"Body\"").equals("Sleep"), "its states hold: Fly is none of them");

		// ---- Unity: an Animator's states said
		Path u = dir.resolve("UnityHero");
		Files.createDirectories(u.resolve("Assets"));
		Files.writeString(u.resolve("LICENSE.txt"), "CC0 1.0 Universal (Creative Commons Zero)\n");
		Files.writeString(u.resolve("Assets/Main.unity"), unityScene());
		Files.writeString(u.resolve("Assets/Main.unity.meta"), "fileFormatVersion: 2\nguid: bbbb0000000000000000000000000077\n");
		Files.writeString(u.resolve("Assets/Hero.controller"), unityController());
		Files.writeString(u.resolve("Assets/Hero.controller.meta"), "fileFormatVersion: 2\nguid: bbbb0000000000000000000000000091\n");
		Files.writeString(u.resolve("Assets/Jump.anim"), unityJumpClip());
		Files.writeString(u.resolve("Assets/Jump.anim.meta"), "fileFormatVersion: 2\nguid: bbbb0000000000000000000000000074\n");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "importAssets3D \"" + u + "\"");
		rep = fn(sim, "it");
		check(rep.contains("the Animator Hero.controller → the states of card camera3D \"Hero\": Run, Idle, Jump; it starts in Idle; each state plays its clip as it comes"),
			"the Animator's states taken in: " + rep);
		check(rep.contains("the exit times of the Animator Hero.controller → stateTimeouts: Jump → Idle after 0.36 s")
			&& rep.contains("the Animator Hero.controller's transitions on its parameters are not taken in (a script sets the state): Run → Idle"), "its exit time, its parameters': " + rep);
		check(fn(sim, "the state of card camera3D \"Hero\"").equals("Idle") && fn(sim, "the states of card camera3D \"Hero\"").equals("Run\nIdle\nJump"), "the node's states");
		CorePlayerTest.msg(sim, "set the state of card camera3D \"Hero\" to \"Jump\"");
		for (long end = sim.nanoTime() + 1_000_000_000L; sim.nanoTime() < end; ) sim.turns(1);
		check(fn(sim, "the state of card camera3D \"Hero\"").equals("Idle") && fn(sim, "the previousState of card camera3D \"Hero\"").equals("Jump"),
			"Jump went back to Idle at its exit time: " + fn(sim, "the state of card camera3D \"Hero\""));
		System.out.println("StateImportTest: OK");
		System.exit(0);
	}
}
