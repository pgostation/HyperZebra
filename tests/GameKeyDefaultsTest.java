import java.nio.file.Files;
import java.nio.file.Path;

/**
 * HyperCard's own key moves and the game's actions (INPUT-TOUCH-PWA-SPEC-ja.md §3.7), in the player's loop: Esc goes back and
 * the arrows go to the next card as before while no game reads them; while the game loop runs the card and its script has read
 * an action bound to the key (Esc is the standard cancel, the arrows are left/right/up/down and move), the key still sends
 * keyDown and arrowKey but does not move to another card; with the loop stopped (stepRate 0) Esc goes back again.
 * Prism Isles: its islands' cancel went to the map and Esc's go back took the player straight back to the island.
 */
public class GameKeyDefaultsTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; for (int i = 0; i < 100_000 && sim.nanoTime() < end; i++) sim.turns(1); }
	private static void press(PlayerSim sim, int code, char ch) {
		sim.events.add(new int[]{PlayerHost.KEY_DOWN, 0, 0, 0, code, ch, 0});
		run(sim, 80_000_000L);
		sim.events.add(new int[]{PlayerHost.KEY_UP, 0, 0, 0, code, 0, 0});
		run(sim, 150_000_000L);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-gamekeys");
		Path folder = dir.resolve("GameKeys.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		sim.nanosPerLook = 1_000_000L;
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String first = fn(sim, "the number of this card");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String game = fn(sim, "the number of this card");
		check(!first.equals(game), "two new cards: " + first + " " + game);

		// no game: Esc is go back, → is go next (HyperCard)
		CorePlayerTest.msg(sim, "go card " + first);
		CorePlayerTest.msg(sim, "go card " + game);
		press(sim, 27, (char) 27);
		check(fn(sim, "the number of this card").equals(first), "Esc went back: " + fn(sim, "the number of this card"));
		press(sim, 39, (char) 0);
		check(fn(sim, "the number of this card").equals(game), "→ went to the next card: " + fn(sim, "the number of this card"));

		// the game card reads cancel and move in its ticks; arrowKey is passed on
		OStack stack = HZ.stack();
		stack.curCard.setScript(String.join("\n", "on stepFrame", "  global gLog, gVec",
			"  if actionPressed(\"cancel\") then put \"C\" after gLog", "  put actionVector(\"move\") into gVec", "end stepFrame",
			"on arrowKey d", "  global gArrows", "  put d after gArrows", "  pass arrowKey", "end arrowKey"));
		CorePlayerTest.msg(sim, "set the stepRate of this card to 60");
		CorePlayerTest.msg(sim, "put empty into gLog");
		CorePlayerTest.msg(sim, "put empty into gArrows");
		CorePlayerTest.msg(sim, "go card " + first);
		CorePlayerTest.msg(sim, "go card " + game);
		run(sim, 200_000_000L);
		press(sim, 27, (char) 27);
		check(fn(sim, "gLog").equals("C"), "Esc pressed cancel once: " + fn(sim, "gLog"));
		check(fn(sim, "the number of this card").equals(game), "Esc did not go back from the game: " + fn(sim, "the number of this card"));
		press(sim, 39, (char) 0);
		check(fn(sim, "gArrows").equals("right"), "arrowKey still sent: " + fn(sim, "gArrows"));
		check(fn(sim, "the number of this card").equals(game), "→ did not go to the next card: " + fn(sim, "the number of this card"));
		// a script's arrowKey command still moves (only the keys bound to the game's actions stay)
		CorePlayerTest.msg(sim, "arrowKey left");
		check(fn(sim, "the number of this card").equals(first), "arrowKey left from a script: " + fn(sim, "the number of this card"));

		// the loop stopped (stepRate 0): Esc goes back again
		CorePlayerTest.msg(sim, "go card " + game);
		CorePlayerTest.msg(sim, "set the stepRate of this card to 0");
		CorePlayerTest.msg(sim, "go card " + first);
		CorePlayerTest.msg(sim, "go card " + game);
		run(sim, 100_000_000L);
		press(sim, 27, (char) 27);
		check(fn(sim, "the number of this card").equals(first), "Esc went back with the loop stopped: " + fn(sim, "the number of this card"));
		System.out.println("GameKeyDefaultsTest ok");
		System.exit(0);
	}
}
