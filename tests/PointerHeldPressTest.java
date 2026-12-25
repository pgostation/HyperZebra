import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A click that comes with the pointer's move onto a part, in the player: the part's mouseEnter handler runs first, and the
 * press and release that arrive while it runs (the player looks at the input every 256 statements of a handler) are kept
 * for after it, then reach the part (mouseDown, mouseUp), as HyperCard leaves the click in its event queue. A mouseEnter
 * handler that reads the mouseClick takes the click instead (no mouseDown or mouseUp after it). Before, a press during any
 * handler was only the mouseClick: Prism Isles' map in the browser lit an isle up and lost the click on it.
 */
public class PointerHeldPressTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; for (int i = 0; i < 100_000 && sim.nanoTime() < end; i++) sim.turns(1); }
	private static void move(PlayerSim sim, int x, int y) {
		sim.mouseX = x; sim.mouseY = y;
		sim.events.add(new int[]{PlayerHost.MOVE, x, y, 0, 0, 0, 0});
	}
	/** the pointer off the part, then onto it and a click at once: the press and release arrive while its mouseEnter runs */
	private static String clickWithMove(PlayerSim sim) {
		move(sim, 5, 5);
		run(sim, 300_000_000L);
		CorePlayerTest.msg(sim, "put empty into gLog");
		move(sim, 150, 130);
		sim.turns(1); // the move: mouseEnter queued
		sim.events.add(new int[]{PlayerHost.DOWN, 150, 130, 0, 0, 0, 1});
		sim.events.add(new int[]{PlayerHost.UP, 150, 130, 0, 0, 0, 1});
		run(sim, 400_000_000L);
		return fn(sim, "gLog");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-heldpress");
		Path folder = dir.resolve("Held.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		sim.nanosPerLook = 1_000_000L;
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "create button \"Isle\"");
		CorePlayerTest.msg(sim, "set the rect of button \"Isle\" to 100,100,200,160");
		HZ.stack().curCard.setScript("");
		OButton isle = null;
		for (OButton b : HZ.stack().curCard.btnList) if (b.name.equals("Isle")) isle = b;
		check(isle != null, "the button");
		isle.setScript(String.join("\n",
			"on mouseEnter", "  global gLog, gTake, gN", "  put \"E\" after gLog",
			"  repeat 400", "    add 1 to gN", "  end repeat", // (long enough for the player to look at the input inside it)
			"  if gTake then put the mouseClick after gLog", "end mouseEnter",
			"on mouseLeave", "  global gLog", "  put \"L\" after gLog", "end mouseLeave",
			"on mouseDown", "  global gLog", "  put \"D\" after gLog", "end mouseDown",
			"on mouseUp", "  global gLog", "  put \"U\" after gLog", "end mouseUp"));
		CorePlayerTest.msg(sim, "put false into gTake");

		// the click waits for the mouseEnter handler, then reaches the button
		String log = clickWithMove(sim);
		check(log.equals("EDU"), "mouseEnter, then the click's mouseDown and mouseUp: " + log);
		// a mouseEnter that reads the mouseClick takes the click
		CorePlayerTest.msg(sim, "put true into gTake");
		log = clickWithMove(sim);
		check(log.equals("Etrue"), "the mouseEnter took the click with the mouseClick: " + log);
		// a plain click on the button as before
		CorePlayerTest.msg(sim, "put false into gTake");
		run(sim, 200_000_000L);
		CorePlayerTest.msg(sim, "put empty into gLog");
		sim.click(150, 130);
		run(sim, 200_000_000L);
		check(fn(sim, "gLog").equals("DU"), "a click on the button: " + fn(sim, "gLog"));
		System.out.println("PointerHeldPressTest ok");
		System.exit(0);
	}
}
