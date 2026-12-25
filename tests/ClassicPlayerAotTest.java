import java.io.File;
import java.lang.invoke.MethodHandles;
import java.nio.file.Files;
import java.util.List;

/**
 * A PowerPC application's code compiled ahead of time as the web export does it (ClassicAppWebExport.codeSections,
 * PpcJit.compileAhead), its classes defined here as the export's player has them built in (PpcAotCode: PpcAot.section and
 * region), then the application run by the classic player with the browser's parts (-Dhz.portable68k=true): PpcHelloApp's
 * busy variant (a loop of integer and floating-point work between event calls) loads its fragment where the CFM
 * puts it, the compiled regions enter there (PpcAot.placed) and run, the window shows "Busy, PowerPC!" and 'q' quits it.
 * -Dhzppc.aot=false runs the same without the compiled code (the interpreter alone, to compare).
 */
public class ClassicPlayerAotTest {
	static final int W = 640, H = 480;

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		boolean off = "false".equals(System.getProperty("hzppc.aot"));
		Thread watchdog = new Thread(() -> { try { Thread.sleep(120_000); System.err.println("ClassicPlayerAotTest: timed out"); System.exit(2); } catch (InterruptedException e) {} });
		watchdog.setDaemon(true); watchdog.start();
		// (paced, as the page by default: PlayerSim's clock moves on when the player parks, so an unpaced program never sees 'q')
		File dir = Files.createTempDirectory("hzclassicaot").toFile();
		File app = PpcHelloApp.buildBusy(new File(dir, "BusyPPC"));
		List<byte[]> sections = ClassicAppWebExport.codeSections(dir, app);
		if (sections.isEmpty()) throw new AssertionError("no code section found in " + app);
		MethodHandles.Lookup lookup = MethodHandles.lookup();
		int regions = 0;
		for (byte[] code : sections) {
			PpcAot.section(PpcAot.hash(code, 0, code.length), code.length);
			for (PpcJit.AotRegion r : PpcJit.compileAhead(code, "ClassicAotR" + regions + "_", 1 << 20)) {
				PpcAot.region((PpcCode) lookup.defineClass(r.bytes).getDeclaredConstructor().newInstance(), PpcAot.layout(r.entries, r.ranges));
				regions++;
			}
		}
		if (regions == 0) throw new AssertionError("nothing compiled");
		PlayerSim sim = new PlayerSim();
		ClassicPlayer p = ClassicPlayer.setUp(sim, "en", W, H);
		final boolean[] shown = new boolean[1];
		final long[] seenAt = new long[1];
		sim.onPresent = s -> {
			if (!shown[0] && ClassicPlayerTest.darkIn(s.image, 60, 60, 360, 260) > 20) {
				shown[0] = true;
				s.at(3_000_000_000L, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 81, 'q', 0});
				s.at(3_050_000_000L, new int[] {PlayerHost.KEY_UP, 0, 0, 0, 81, 'q', 0});
			}
		};
		long t0 = System.nanoTime();
		MacApp68k run = p.run(app);
		long ms = (System.nanoTime() - t0) / 1_000_000;
		ClassicPlayer.current = null;
		if (!run.powerPC) throw new AssertionError("it did not run as PowerPC");
		if (!shown[0]) throw new AssertionError("the window never showed: " + run.exitMessage);
		if (!run.finished || run.exitMessage != null) throw new AssertionError("'q' did not quit it: " + run.exitMessage);
		String stats = run.ppc.cpu.jit == null ? "no jit" : run.ppc.cpu.jit.statistics();
		System.out.println("compiled " + sections.size() + " sections, " + regions + " regions; " + run.ppc.cpu.instructions + " instructions in " + ms + " ms; " + stats);
		if (!off) {
			if (!(run.ppc.cpu.jit instanceof PpcAot)) throw new AssertionError("not the compiled code: " + stats);
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("dropped, (\\d+) runs").matcher(stats);
			if (!m.find() || Long.parseLong(m.group(1)) < 1000) throw new AssertionError("the compiled code hardly ran: " + stats);
		}
		System.out.println("ClassicPlayerAotTest passed");
		System.exit(0);
	}
}
