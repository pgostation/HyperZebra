import java.io.File;
import java.nio.file.Files;

/**
 * The Communications Toolbox of a classic program in the browser player (ClassicPlayer, -Dhz.portable68k=true): HyperCard 2.4
 * and HyperCard Player 2.4.1 look for the modem's serial port at their start - InitCRM, then CRMSearch from the port found last
 * until it answers NIL. The player had no Communications Toolbox and every call answered -1: they went on for ever behind their
 * menu bar, without a window, a menu that opened or Quit (Dec 18 2026).
 * - a program that walks the ports so gets the two there are (Modem Port, Printer Port), then NIL, and comes to its end
 * - a VM without a Communications Toolbox (an external's in the player): Gestalt knows none, InitCRM fails, and CRMSearch
 *   answers NIL, so that the same walk ends there too
 * The PowerPC way to the same calls (HyperCard 2.4 runs its PowerPC code) is in ClassicPlayerCarbonTest.
 */
public class ClassicPlayerCommToolboxTest {
	/** Where the program leaves what it found: ApplScratch (12 bytes of low memory for the application) */
	static final int FOUND = 0xa78;
	/** The walk stops there if NIL never comes */
	static final int LIMIT = 50;

	/** ApplScratch: the number of ports (a word), InitCRM's answer (a word), Gestalt 'ctbv' (a long) */
	static byte[] walk() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x0000, 0x0001);
		ClassicPlayerAppsTest.init(a);
		a.w(0x203c).l(0x63746276).w(0xa1ad, 0x21c8, FOUND + 4);  // Gestalt('ctbv'); MOVE.L A0,FOUND+4
		a.w(0x3f3c, 0x0501, 0x204f, 0xa08b, 0x544f);             // InitCRM: the selector on the stack, A0 at it, _CommToolboxDispatch
		a.w(0x31c0, FOUND + 2);                                  // MOVE.W D0,FOUND+2
		a.w(0x7022, 0xa31e, 0x2648);                             // NewPtrClear(34) -> A3: the CRMRec to search with
		a.w(0x277c, 0x0000, 0x0001, 0x000e);                     // crmDeviceType = crmSerialDevice (crmDeviceID 0: from the first)
		a.w(0x7800);                                             // MOVEQ #0,D4
		a.label("next");
		a.w(0x4853, 0x3f3c, 0x0505, 0x204f, 0xa08b, 0x5c4f);     // CRMSearch(A3)
		a.w(0x4a80); a.branch(0x67, "done");                     // NIL: no more
		a.w(0x5244, 0x0c44, LIMIT); a.branch(0x67, "done");      // counted
		a.w(0x2240, 0x2769, 0x0012, 0x0012);                     // crmDeviceID = the found one's
		a.branch(0x60, "next");
		a.label("done");
		a.w(0x31c4, FOUND, 0xa9f4);                              // MOVE.W D4,FOUND; _ExitToShell
		return a.assemble();
	}

	static void program() throws Exception {
		File dir = Files.createTempDirectory("hzclassicctb").toFile();
		File file = ClassicPlayerAppsTest.write(new File(dir, "Ports"), walk());
		ClassicPlayer p = ClassicPlayer.setUp(new PlayerSim(), "en", 640, 480);
		MacApp68k app = p.run(file);
		ClassicPlayer.current = null;
		if (!app.finished || app.exitMessage != null) throw new AssertionError("the program did not end by itself: " + app.exitMessage);
		M68kMemory m = app.memory;
		equal("Gestalt 'ctbv'", 2, m.readLong(FOUND + 4));
		equal("InitCRM", 0, (short) m.readWord(FOUND + 2));
		equal("the serial ports CRMSearch walks before NIL", 2, m.readWord(FOUND));
	}

	/** An external's VM in the player: no Communications Toolbox there */
	static void without() throws Exception {
		M68kMemory m = new M68kMemory(); Mac68kApi api = new Mac68kApi(m); M68kCpu cpu = new M68kCpu(m, 0x1000, api); int top = 0x00fff000;
		int port = m.allocate(4, 2); cpu.a[7] = top - 4; m.writeLong(cpu.a[7], port); api.handle(cpu, 0xa874, 0x40fe); // (a first trap gives the Toolbox its CPU)
		for (String s : new String[] {"ctbv", "crm ", "conn", "fxfr", "term"}) {
			cpu.d[0] = ResourceFile68k.fourcc(s); api.handle(cpu, 0xa1ad, 0x4300);
			equal("Gestalt '" + s + "' is not defined", -5551, (short) cpu.d[0]);
		}
		int search = m.allocate(34, 2); m.fill(search, 34, 0); m.writeLong(search + 14, 1);
		equal("InitCRM fails", -1, call(m, api, cpu, top - 16, 0x0501, 0));
		equal("CRMSearch finds nothing", 0, call(m, api, cpu, top - 16, 0x0505, search));
		equal("CMNew makes no connection", 0, call(m, api, cpu, top - 64, 0x0108, 0));
	}
	static int call(M68kMemory m, Mac68kApi api, M68kCpu cpu, int at, int selector, int argument) throws Exception {
		m.writeWord(at, selector); m.writeLong(at + 2, argument); cpu.a[0] = at; cpu.a[7] = at;
		api.handle(cpu, 0xa08b, 0x4302);
		return cpu.d[0];
	}
	static void equal(String what, int expected, int got) { if (expected != got) throw new AssertionError(what + ": " + got + ", not " + expected); }

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		Thread watchdog = new Thread(() -> { try { Thread.sleep(60_000); System.err.println("ClassicPlayerCommToolboxTest: timed out"); System.exit(2); } catch (InterruptedException e) {} });
		watchdog.setDaemon(true); watchdog.start();
		program();
		without();
		System.out.println("ClassicPlayerCommToolboxTest passed");
		System.exit(0);
	}
}
