import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A click while the game loop's stepFrame runs is a click (Kyoto RPG sample, 3D-RPG-SAMPLE-SPEC-ja.md 段階 5-3): a running
 * handler takes input every 256 statements (PlayerLoop.tick), and a press then was only a mouseClick, as in HyperCard while a
 * handler the user waits on runs. A heavy stepFrame each frame lost most clicks on the buttons over the 3D space (the
 * sample's はい never went). Input that comes during a game tick now waits for the step after it (GameLoop.inTick); on the
 * desktop, TTalk.idleForClicks lets the card window queue mouseDown/mouseUp for after the tick.
 */
public class CorePlayerTickClickTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayertickclick");
		Path stack = dir.resolve("TickClick.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard cd = st.curCard;
		// a shown 3D node: the game loop runs; a stepFrame long enough to take input more than once in each tick
		CorePlayerTest.msg(sim, "create model3D \"Box\"");
		cd.setScript(String.join("\n", "on stepFrame dt", "global gFrames", "add 1 to gFrames",
			"repeat with i = 1 to 2000", "put i into x", "end repeat", "end stepFrame"));
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton b = (OButton) cd.partsList.get(cd.partsList.size() - 1);
		b.setScript(String.join("\n", "on mouseUp", "global gClicks", "add 1 to gClicks", "end mouseUp"));
		CorePlayerTest.msg(sim, "put 0 into gClicks");
		CorePlayerTest.msg(sim, "put 0 into gFrames");
		for (int i = 0; i < 30; i++) sim.turns(1);
		check(Integer.parseInt(CorePlayerTest.global("gFrames")) > 3, "the game loop runs: " + CorePlayerTest.global("gFrames"));
		int x = b.left + b.width / 2, y = b.top + b.height / 2;
		for (int k = 0; k < 8; k++) {
			sim.events.add(new int[] {PlayerHost.DOWN, x, y, 0, 0, 0, 1});
			sim.turns(1);
			sim.events.add(new int[] {PlayerHost.UP, x, y, 0, 0, 0, 1});
			for (int i = 0; i < 6; i++) sim.turns(1);
		}
		for (int i = 0; i < 10; i++) sim.turns(1);
		check(CorePlayerTest.global("gClicks").equals("8"), "every click reached the button: " + CorePlayerTest.global("gClicks") + " of 8");
		check(!GameLoop.inTick, "no tick left running");
		System.out.println("CorePlayerTickClickTest ok");
		System.exit(0);
	}
}
