import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The card being edited does not run, as in HyperCard (3D-BASIC-SPEC-ja.md §7, §10; GameClock): while the button, field or a
 * paint tool is chosen, or the card's 3D space is edited, no stepFrame comes, physics does not step and the 3D clock stands
 * still; Browse goes on from where it stopped (a falling crate does not jump). A click with the button tool on a model chooses
 * it in the 3D editor (HzEdit3D), as HyperCard's tools take what is clicked; Esc ends the editing and the 3D runs again.
 */
public class Edit3DPauseTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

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
	private static String script(String... lines) { return "\"" + String.join("\" & return & \"", lines) + "\""; }
	private static int steps(PlayerSim sim) { return Integer.parseInt(fn(sim, "the uSteps of this card")); }
	private static float crateY(PlayerSim sim) { return Float.parseFloat(fn(sim, "item 2 of the position of model3D \"Crate\"")); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-edit3d-pause");
		Path folder = dir.resolve("Pause.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,2,8");
		msg(sim, "create model3D \"Floor\"");
		msg(sim, "set the primitive of model3D \"Floor\" to \"box 4,0.1,4\"");
		msg(sim, "set the physics of model3D \"Floor\" to static");
		msg(sim, "create model3D \"Crate\"");
		msg(sim, "set the primitive of model3D \"Crate\" to \"box 0.4,0.4,0.4\"");
		msg(sim, "set the position of model3D \"Crate\" to 0,20,0");
		msg(sim, "set the uSteps of this card to 0");
		msg(sim, "set the script of this card to " + script("on stepFrame dt", "set the uSteps of this card to the uSteps of this card + 1", "end stepFrame"));
		msg(sim, "set the physics of model3D \"Crate\" to dynamic");

		// browsing: steps come, the crate falls
		sim.turns(30);
		int s0 = steps(sim);
		float y0 = crateY(sim);
		check(s0 > 0 && y0 < 20, "browsing runs: " + s0 + " steps, the crate at " + y0);
		check(!GameClock.stopped(), "the 3D clock runs while browsing");

		// the button tool: nothing runs, the clock stands still
		msg(sim, "choose button tool");
		sim.turns(5);
		int s1 = steps(sim);
		float y1 = crateY(sim);
		long c1 = GameClock.now();
		sim.now += 2_000_000_000L; // (two seconds go by on the player's clock)
		sim.turns(40);
		check(GameClock.stopped(), "the button tool stops the 3D clock");
		check(steps(sim) == s1 && crateY(sim) == y1, "no stepFrame, no physics with the button tool: " + (steps(sim) - s1) + " steps, " + y1 + " → " + crateY(sim));
		check(GameClock.now() == c1, "the 3D clock stands still");

		// Browse again: it goes on from there (no two seconds caught up at once)
		msg(sim, "choose browse tool");
		sim.turns(1);
		float y2 = crateY(sim);
		check(!GameClock.stopped() && GameClock.now() - c1 < 1_000_000_000L, "the clock goes on from where it stopped: " + (GameClock.now() - c1));
		check(y1 - y2 < 1.0f, "the crate does not jump: " + y1 + " → " + y2);
		sim.turns(30);
		check(steps(sim) > s1 && crateY(sim) < y1, "and runs again: " + steps(sim) + " steps, the crate at " + crateY(sim));

		// a paint tool too
		msg(sim, "choose brush tool");
		sim.turns(3);
		int s3 = steps(sim);
		sim.turns(30);
		check(steps(sim) == s3 && GameClock.stopped(), "a paint tool stops it too");
		msg(sim, "choose browse tool");

		// the button tool's click on the crate: chosen in the 3D editor, which keeps the 3D still
		msg(sim, "set the physics of model3D \"Crate\" to none");
		msg(sim, "set the position of model3D \"Crate\" to 0,0.6,0");
		String[] at = fn(sim, "screenLoc3D(0,0.6,0)").split(",");
		msg(sim, "choose button tool");
		sim.click(Integer.parseInt(at[0].trim()), Integer.parseInt(at[1].trim()));
		Scene3DEditor ed = HzEdit3D.editor();
		check(ed != null && ed.chosen != null && ed.chosen.name.equals("Crate"), "the button tool's click chooses the crate in the 3D editor: " + (ed == null ? "no editor" : String.valueOf(ed.chosen)));
		check(fn(sim, "the tool").equals("browse tool"), "the 3D editor took over from the button tool: " + fn(sim, "the tool"));
		int s4 = steps(sim);
		sim.turns(30);
		check(steps(sim) == s4 && GameClock.stopped(), "editing the 3D space keeps it still");
		sim.key(27, 27);
		check(HzEdit3D.editor() == null, "Esc ends the editing");
		sim.turns(30);
		check(steps(sim) > s4 && !GameClock.stopped(), "and it runs again: " + steps(sim));
		System.out.println("Edit3DPauseTest: OK");
	}
}
