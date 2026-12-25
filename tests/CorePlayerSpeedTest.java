import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A stack's speed limit (Individual Stack Settings: Speed, StackSpeed) in the browser player: Export for Web writes the rate
 * as data-mips and the page gives it to the player (hz.stack.mips). Checked on PlayerSim's clock: a loop takes the time the
 * model gives at the rate (and none unlimited), a card change pays its display (the whole card composed and copied to the
 * window; only composed under lock screen), a part redrawn pays too, and idle comes at most 40 times a second, as HyperCard's.
 */
public class CorePlayerSpeedTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerspeed");
		Path stack = dir.resolve("Speed.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		sim.nanosPerLook = 100_000L;
		sim.turns(5);

		// a loop of 200 passes: no time unlimited, the model's time at 2 MIPS
		String loop = "do \"global gMs\" & return & \"put the ticks into s\" & return & \"repeat with i = 1 to 200\" & return"
			+ " & \"put i into x\" & return & \"end repeat\" & return & \"put (the ticks - s) * 1000 div 60 into gMs\"";
		StackSpeed.mips = 0;
		CorePlayerTest.msg(sim, loop);
		long free = Long.parseLong(CorePlayerTest.global("gMs"));
		StackSpeed.mips = 2;
		CorePlayerTest.msg(sim, loop);
		long limited = Long.parseLong(CorePlayerTest.global("gMs"));
		// a pass: the block, the put statement (4 words), the repeat's own line: about 22300+ instructions, 11 ms at 2 MIPS
		long model = 200L * (StackSpeed.BLOCK + StackSpeed.STATEMENT + 4L * StackSpeed.WORD) * 1000 / 2 / 1_000_000;
		check(free < 200, "unlimited the loop takes no paced time: " + free + " ms");
		check(limited >= model && limited < model * 2, "at 2 MIPS the loop takes the model's time: " + limited + " ms (at least " + model + ")");

		// card changes: the whole card composed and copied (more than under lock screen, where it is composed only)
		String cards = "do \"global gMs\" & return & \"put the ticks into s\" & return & \"repeat 10\" & return"
			+ " & \"go this card\" & return & \"end repeat\" & return & \"put (the ticks - s) * 1000 div 60 into gMs\"";
		CorePlayerTest.msg(sim, cards);
		long shown = Long.parseLong(CorePlayerTest.global("gMs"));
		// (lock screen in the handler: HyperCard unlocks at idle, after a message box line)
		CorePlayerTest.msg(sim, cards.replace("\"repeat 10\"", "\"lock screen\" & return & \"repeat 10\""));
		long locked = Long.parseLong(CorePlayerTest.global("gMs"));
		OStack st = HZ.stack();
		double scale = StackSpeed.displayScale();
		long cardCost = (long) (scale * (StackSpeed.REDRAW + StackSpeed.PIXEL * st.width * st.height));
		long cardsModel = 10L * cardCost * 1000 / 2 / 1_000_000;
		check(shown >= cardsModel, "10 card changes pay the card's display: " + shown + " ms (at least " + cardsModel + ")");
		check(locked < shown / 2, "under lock screen only the composing: " + locked + " vs " + shown + " ms");

		// a part redrawn pays for its rectangle: 20 hilites of a new button
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		String hilites = "do \"global gMs\" & return & \"put the ticks into s\" & return & \"repeat 20\" & return"
			+ " & \"set the hilite of last button to not the hilite of last button\" & return & \"end repeat\" & return"
			+ " & \"put (the ticks - s) * 1000 div 60 into gMs\"";
		StackSpeed.mips = 0;
		CorePlayerTest.msg(sim, hilites);
		check(Long.parseLong(CorePlayerTest.global("gMs")) < 200, "unlimited the hilites take no paced time");
		StackSpeed.mips = 2;
		CorePlayerTest.msg(sim, hilites);
		long drawn = Long.parseLong(CorePlayerTest.global("gMs"));
		long scriptOnly = 20L * (StackSpeed.BLOCK + StackSpeed.STATEMENT + 12L * StackSpeed.WORD) * 1000 / 2 / 1_000_000;
		long redrawOnly = (long) (20L * scale * StackSpeed.REDRAW * 1000 / 2 / 1_000_000);
		check(drawn >= scriptOnly + redrawOnly, "the hilites pay their redraws: " + drawn + " ms (script " + scriptOnly + " + redraws " + redrawOnly + ")");

		// idle: at most 40 a second under the limit (60 unlimited)
		CorePlayerTest.msg(sim, "set the script of this card to \"on idle\" & return & \"global gIdles\" & return & \"add 1 to gIdles\" & return & \"end idle\"");
		sim.nanosPerLook = 1_000_000L;
		StackSpeed.mips = 1000; // (fast: the idle handler's own cost is no limit here)
		int limitedIdles = idles(sim);
		StackSpeed.mips = 0;
		int freeIdles = idles(sim);
		check(limitedIdles <= 42 && limitedIdles >= 30, "under a limit idle comes about 40 times a second: " + limitedIdles);
		check(freeIdles >= 55, "unlimited idle comes 60 times a second: " + freeIdles);
		System.out.println("loop " + free + "/" + limited + " ms (model " + model + "), 10 cards " + shown + " ms (locked " + locked + "), 20 hilites "
			+ drawn + " ms, idles " + limitedIdles + "/" + freeIdles + " a second");
		System.out.println("CorePlayerSpeedTest OK");
		System.exit(0);
	}

	/** The idles in one second of the sim's clock (after the first second, when idle comes every 1/60 s once a handler ran) */
	static int idles(PlayerSim sim) {
		long t = sim.now;
		while (sim.now - t < 1_200_000_000L) sim.turns(1);
		CorePlayerTest.msg(sim, "put 0 into gIdles");
		int before = Integer.parseInt(CorePlayerTest.global("gIdles").isEmpty() ? "0" : CorePlayerTest.global("gIdles"));
		t = sim.now;
		while (sim.now - t < 1_000_000_000L) sim.turns(1);
		return Integer.parseInt(CorePlayerTest.global("gIdles")) - before;
	}
}
