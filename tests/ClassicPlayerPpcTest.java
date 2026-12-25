import java.io.File;
import java.nio.file.Files;

/**
 * The Web export of a classic application, step 5: a PowerPC-only application (PpcHelloApp: a hand-built PEF fragment calling
 * InterfaceLib) run alone by the classic player on the JVM with the browser's parts (-Dhz.portable68k=true) and the PowerPC
 * interpreter (no JIT: the browser has none):
 * - it runs as PowerPC (MacApp68k.powerPC), its window shows with "Hello, PowerPC!" drawn in it under the menu bar
 * - 'q' typed while it waits in WaitNextEvent reaches it and it quits (ExitToShell) without a failure
 */
public class ClassicPlayerPpcTest {
	static final int W = 640, H = 480;

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		Thread watchdog = new Thread(() -> { try { Thread.sleep(120_000); System.err.println("ClassicPlayerPpcTest: timed out"); System.exit(2); } catch (InterruptedException e) {} });
		watchdog.setDaemon(true); watchdog.start();
		System.setProperty("hzppc.jit", "false");
		File dir = Files.createTempDirectory("hzclassicppc").toFile();
		File app = PpcHelloApp.build(new File(dir, "HelloPPC"));
		PlayerSim sim = new PlayerSim();
		ClassicPlayer p = ClassicPlayer.setUp(sim, "en", W, H);
		final java.awt.image.BufferedImage[] shot = new java.awt.image.BufferedImage[1];
		sim.onPresent = s -> {
			if (shot[0] == null && ClassicPlayerTest.darkIn(s.image, 60, 60, 360, 260) > 20) {
				shot[0] = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_ARGB);
				shot[0].getGraphics().drawImage(s.image, 0, 0, null);
				s.at(300_000_000L, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 81, 'q', 0});
				s.at(350_000_000L, new int[] {PlayerHost.KEY_UP, 0, 0, 0, 81, 'q', 0});
			}
		};
		long t0 = System.nanoTime();
		MacApp68k run = p.run(app);
		long ms = (System.nanoTime() - t0) / 1_000_000;
		ClassicPlayer.current = null;
		if (!run.powerPC) throw new AssertionError("it did not run as PowerPC");
		if (shot[0] == null) throw new AssertionError("the window with its text never showed: " + run.exitMessage + " frames=" + p.frames);
		javax.imageio.ImageIO.write(shot[0], "png", new File(dir, "classic-ppc.png"));
		if (ClassicPlayerTest.darkIn(shot[0], 60, 41, 360, 59) < 100) throw new AssertionError("no title bar over the window");
		if (ClassicPlayerTest.darkIn(shot[0], 70, 80, 220, 110) < 30) throw new AssertionError("no \"Hello, PowerPC!\" in the window");
		if (!run.finished || run.exitMessage != null) throw new AssertionError("'q' did not quit it: " + run.exitMessage);
		System.out.println("PowerPC hello: " + (run.ppc == null ? "?" : run.ppc.cpu.instructions) + " PowerPC instructions, " + p.frames + " frames, " + ms + " ms; screen " + new File(dir, "classic-ppc.png"));
		System.out.println("ClassicPlayerPpcTest passed");
		System.exit(0);
	}
}
