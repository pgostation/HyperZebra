import java.io.File;
import java.nio.file.Files;

/**
 * The Web export of a classic application, step 1: App68kSmokeTest's HelloApp run alone by the player (ClassicPlayer) on the
 * JVM with the browser's parts of the 68K VM (-Dhz.portable68k=true: no Swing) and PlayerSim as the page:
 * - the program's window shows on the player's screen (its title bar, "Hello, 68K!" drawn in it) under the program's menu bar
 * - a press on the menu bar's "File" opens the menu on the screen, and letting go over "Quit" quits the program (MenuSelect)
 * - run again, a key typed while it waits in WaitNextEvent ('q') reaches it and it quits
 * - a quick click on a menu title leaves the menu open (Mac OS 8's sticky menus); a click on an item chooses it
 */
public class ClassicPlayerTest {
	static final int W = 640, H = 480;

	static int darkIn(java.awt.image.BufferedImage img, int x0, int y0, int x1, int y1) {
		int n = 0;
		for (int y = Math.max(0, y0); y < Math.min(img.getHeight(), y1); y++) for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x++) {
			int p = img.getRGB(x, y), lum = ((p >> 16) & 255) + ((p >> 8) & 255) + (p & 255);
			if (lum < 200) n++;
		}
		return n;
	}

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		File dir = Files.createTempDirectory("hzclassic").toFile();
		File app = App68kSmokeTest.buildApplication(new File(dir, "HelloApp"));

		// 1: the window, then File > Quit through the menu bar drawn on the screen
		PlayerSim sim = new PlayerSim();
		ClassicPlayer p = ClassicPlayer.setUp(sim, "en", W, H);
		java.util.List<String> seen = new java.util.ArrayList<>();
		final java.awt.image.BufferedImage[] shot = new java.awt.image.BufferedImage[1];
		final boolean[] menuShown = new boolean[1];
		sim.onPresent = s -> {
			// the window's content: (60,60)-(360,260); its text at (80,100)
			if (shot[0] == null && darkIn(s.image, 60, 60, 360, 260) > 20) {
				shot[0] = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_ARGB);
				shot[0].getGraphics().drawImage(s.image, 0, 0, null);
				// File > Quit: press on the title, move down to the second item, let go
				s.at(50_000_000L, new int[] {PlayerHost.DOWN, 24, 10, 0, 0, 0, 0});
				s.at(100_000_000L, new int[] {PlayerHost.MOVE, 30, 28, 0, 0, 0, 0});
				s.at(150_000_000L, new int[] {PlayerHost.MOVE, 30, 44, 0, 0, 0, 0});
				s.at(400_000_000L, new int[] {PlayerHost.UP, 30, 44, 0, 0, 0, 0});
			}
			// the menu open: its list under the title, "Quit" highlighted (black) at y 36..52
			if (shot[0] != null && !menuShown[0] && darkIn(s.image, 12, 37, 60, 51) > 300) menuShown[0] = true;
		};
		long t0 = System.nanoTime();
		MacApp68k run = p.run(app);
		long ms = (System.nanoTime() - t0) / 1_000_000;
		if (shot[0] == null) throw new AssertionError("the window with its text never showed: " + run.exitMessage + " frames=" + p.frames);
		javax.imageio.ImageIO.write(shot[0], "png", new File(dir, "classic-hello.png"));
		if (darkIn(shot[0], 60, 41, 360, 59) < 100) throw new AssertionError("no title bar over the window");
		if (darkIn(shot[0], 0, 19, W, 20) < W - 10) throw new AssertionError("no menu bar line");
		if (darkIn(shot[0], 10, 2, 60, 18) < 10) throw new AssertionError("no \"File\" in the menu bar");
		if (!menuShown[0]) throw new AssertionError("the File menu never showed with Quit highlighted");
		if (!run.finished) throw new AssertionError("the program did not finish");
		if (run.exitMessage != null) throw new AssertionError("the program failed: " + run.exitMessage);
		System.out.println("menu quit: " + run.cpu.instructions + " instructions, " + p.frames + " frames, " + ms + " ms real; screen " + new File(dir, "classic-hello.png"));

		// 2: 'q' typed while it waits in WaitNextEvent
		PlayerSim sim2 = new PlayerSim();
		ClassicPlayer p2 = ClassicPlayer.setUp(sim2, "en", W, H);
		final boolean[] typed = new boolean[1];
		sim2.onPresent = s -> {
			if (!typed[0] && darkIn(s.image, 60, 60, 360, 260) > 20) {
				typed[0] = true;
				s.at(30_000_000L, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 81, 'q', 0});
				s.at(60_000_000L, new int[] {PlayerHost.KEY_UP, 0, 0, 0, 81, 'q', 0});
			}
		};
		MacApp68k run2 = p2.run(app);
		if (!typed[0]) throw new AssertionError("second run: no window");
		if (!run2.finished || run2.exitMessage != null) throw new AssertionError("second run: 'q' did not quit: " + run2.exitMessage);
		System.out.println("key quit: " + run2.cpu.instructions + " instructions, " + p2.frames + " frames");
		// 3: a quick click on "File" leaves the menu open (sticky, as Mac OS 8); a click on Quit then chooses it
		PlayerSim sim3 = new PlayerSim();
		ClassicPlayer p3 = ClassicPlayer.setUp(sim3, "en", W, H);
		final int[] stage = {0};
		sim3.onPresent = s -> {
			if (stage[0] == 0 && darkIn(s.image, 60, 60, 360, 260) > 20) {
				stage[0] = 1;
				s.at(30_000_000L, new int[] {PlayerHost.DOWN, 24, 10, 0, 0, 0, 0});
				s.at(80_000_000L, new int[] {PlayerHost.UP, 24, 10, 0, 0, 0, 0});
			} else if (stage[0] == 1 && darkIn(s.image, 12, 21, 100, 51) > 30) { // the list under the title, still shown after the release
				stage[0] = 2;
				s.at(300_000_000L, new int[] {PlayerHost.MOVE, 30, 44, 0, 0, 0, 0});
				s.at(350_000_000L, new int[] {PlayerHost.DOWN, 30, 44, 0, 0, 0, 0});
				s.at(400_000_000L, new int[] {PlayerHost.UP, 30, 44, 0, 0, 0, 0});
			}
		};
		MacApp68k run3 = p3.run(app);
		if (stage[0] < 2) throw new AssertionError("third run: the menu did not stay open after a quick click (stage " + stage[0] + ")");
		if (!run3.finished || run3.exitMessage != null) throw new AssertionError("third run: Quit from the open menu did not quit: " + run3.exitMessage);
		System.out.println("sticky menu quit: " + p3.frames + " frames");
		// 4: the item under the release chooses it, whatever the last move said: in the browser a move still on its way from the
		// menu title arrived after the press on the item and left "no item" (Glider PRO's Game > New Game did nothing)
		PlayerSim sim4 = new PlayerSim();
		ClassicPlayer p4 = ClassicPlayer.setUp(sim4, "en", W, H);
		final int[] stage4 = {0};
		sim4.onPresent = s -> {
			if (stage4[0] == 0 && darkIn(s.image, 60, 60, 360, 260) > 20) {
				stage4[0] = 1;
				s.at(30_000_000L, new int[] {PlayerHost.DOWN, 24, 10, 0, 0, 0, 0});
				s.at(80_000_000L, new int[] {PlayerHost.UP, 24, 10, 0, 0, 0, 0});
			} else if (stage4[0] == 1 && darkIn(s.image, 12, 21, 100, 51) > 30) {
				stage4[0] = 2;
				s.at(350_000_000L, new int[] {PlayerHost.DOWN, 30, 44, 0, 0, 0, 0});
				s.at(370_000_000L, new int[] {PlayerHost.MOVE, 24, 10, 0, 0, 0, 0});
				s.at(400_000_000L, new int[] {PlayerHost.UP, 30, 44, 0, 0, 0, 0});
			}
		};
		MacApp68k run4 = p4.run(app);
		if (stage4[0] < 2) throw new AssertionError("fourth run: the menu did not stay open after a quick click (stage " + stage4[0] + ")");
		if (!run4.finished || run4.exitMessage != null) throw new AssertionError("fourth run: a release on Quit after a stale move did not quit: " + run4.exitMessage);
		System.out.println("tap menu quit: " + p4.frames + " frames");
		ClassicPlayer.current = null;
		System.out.println("ClassicPlayerTest passed");
	}
}
