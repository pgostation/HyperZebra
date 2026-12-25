import java.io.File;
import java.nio.file.Files;

/**
 * The Web export of a classic application, step 3: files and saving. SaveApp (below) changes its folder each run:
 * - "Counter", a resource-fork document (CreateResFile, OpenResFile, Get1Resource / AddResource 'CNT ' 128, ChangedResource,
 *   CloseResFile): the runs counted in it
 * - "Log", a data fork it adds one byte to (HCreate, HOpen, SetFPos to the end, Write, Close)
 * - "Temp A" renamed to "Temp B" and back each run (HRename), made the first time
 * - "Junk" made one run, deleted the next (HCreate / HDelete)
 * and shows "Runs: n" in its window. The player (ClassicPlayer.keepFiles, ClassicFiles) tells the page each changed and
 * gone file; here the page is a map like player.js's IndexedDB records, and a reload is a new folder with the application's
 * own files and then the kept ones put over them (WebClassicMain): three runs must count 1, 2, 3 with the renames and
 * deletes carried over, and the changes must come while the program runs (the look each second), not only at its end.
 */
public class ClassicPlayerFilesTest {
	static final int W = 640, H = 480;

	static byte[] code1() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x0000, 0x0001);
		a.w(0x486d, 0xfffc, 0xa86e);                // InitGraf
		a.w(0xa8fe, 0xa912, 0xa930, 0xa9cc);        // InitFonts InitWindows InitMenus TEInit
		a.w(0x42a7, 0xa97b, 0xa850);                // InitDialogs(nil) InitCursor
		// ---- Log: one more byte at its end
		a.leaPc("pb", 0); a.leaPc("logName", 1); a.w(0x2149, 0x0012); a.w(0xa208);       // HCreate (dupFNErr the next times)
		a.leaPc("pb", 0); a.w(0x117c, 0x0003, 0x001b); a.w(0xa200);                       // HOpen read/write
		a.w(0x4a40); a.branch(0x66, "logDone");                                            // TST.W D0; BNE
		a.w(0x317c, 0x0002, 0x002c, 0x42a8, 0x002e); a.w(0xa044);                         // SetFPos fsFromLEOF 0
		a.leaPc("one", 1); a.w(0x2149, 0x0020); a.w(0x217c, 0x0000, 0x0001, 0x0024); a.w(0x4268, 0x002c); a.w(0xa003); // Write 1 byte
		a.w(0xa001);                                                                       // Close
		a.label("logDone");
		// ---- Temp A <-> Temp B
		a.leaPc("rpb", 0); a.leaPc("nameA", 1); a.w(0x2149, 0x0012); a.leaPc("nameB", 1); a.w(0x2149, 0x001c); a.w(0xa20b); // HRename A -> B
		a.w(0x4a40); a.branch(0x67, "renamed");
		a.leaPc("rpb", 0); a.leaPc("nameB", 1); a.w(0x2149, 0x0012); a.leaPc("nameA", 1); a.w(0x2149, 0x001c); a.w(0xa20b); // B -> A
		a.w(0x4a40); a.branch(0x67, "renamed");
		a.leaPc("rpb", 0); a.leaPc("nameA", 1); a.w(0x2149, 0x0012); a.w(0xa208);       // neither: HCreate "Temp A"
		a.label("renamed");
		// ---- Junk: deleted if there, else made
		a.leaPc("jpb", 0); a.leaPc("junk", 1); a.w(0x2149, 0x0012); a.w(0xa209);         // HDelete
		a.w(0x4a40); a.branch(0x67, "junkDone");
		a.leaPc("jpb", 0); a.leaPc("junk", 1); a.w(0x2149, 0x0012); a.w(0xa208);         // HCreate
		a.label("junkDone");
		// ---- Counter: 'CNT ' 128 in its resource fork, one more
		a.peaPc("counter"); a.w(0xa9b1);                                                   // CreateResFile (exists the next times)
		a.w(0x554f); a.peaPc("counter"); a.w(0xa997); a.w(0x3b5f, 0xff34);                 // OpenResFile -> -204(A5)
		a.w(0x598f, 0x2f3c); a.l(ResourceFile68k.fourcc("CNT ")); a.w(0x3f3c, 0x0080, 0xa81f, 0x245f); // Get1Resource -> A2
		a.w(0x200a); a.branch(0x66, "have");                                               // MOVE.L A2,D0; BNE
		a.w(0x7002, 0xa122, 0x2448, 0x2252, 0x4251);                                       // NewHandle(2) -> A2; CLR.W (A1)
		a.w(0x2f0a, 0x2f3c); a.l(ResourceFile68k.fourcc("CNT ")); a.w(0x3f3c, 0x0080); a.peaPc("empty"); a.w(0xa9ab); // AddResource
		a.label("have");
		a.w(0x2252, 0x5251, 0x3b51, 0xff38);                                               // ADDQ.W #1,(A1); count -> -200(A5)
		a.w(0x2f0a, 0xa9aa);                                                               // ChangedResource
		a.w(0x3f2d, 0xff34, 0xa99a);                                                       // CloseResFile
		// ---- the menu and the window
		a.w(0x598f, 0x3f3c, 0x0001); a.peaPc("fileTitle"); a.w(0xa931);
		a.w(0x2b5f, 0xff54);
		a.w(0x2f2d, 0xff54); a.peaPc("items"); a.w(0xa933);
		a.w(0x2f2d, 0xff54, 0x4267, 0xa935);
		a.w(0xa937);
		a.w(0x598f, 0x42a7); a.peaPc("bounds"); a.peaPc("title");
		a.w(0x3f3c, 0x0100, 0x3f3c, 0x0000, 0x2f3c, 0xffff, 0xffff, 0x3f3c, 0x0100, 0x42a7, 0xa913);
		a.w(0x2b5f, 0xff5c);
		a.w(0x2f2d, 0xff5c, 0xa873);
		a.label("loop");
		a.w(0x558f, 0x3f3c, 0xffff, 0x486d, 0xff60, 0x2f3c, 0x0000, 0x000a, 0x42a7, 0xa860);
		a.w(0x4a5f); a.branch(0x67, "loop");
		a.w(0x302d, 0xff60);
		a.w(0x0c40, 0x0006); a.branch(0x67, "update");
		a.w(0x0c40, 0x0001); a.branch(0x67, "mouse");
		a.w(0x0c40, 0x0003); a.branch(0x67, "key");
		a.branch(0x60, "loop");
		a.label("update");
		a.w(0x2f2d, 0xff5c, 0xa922);
		a.w(0x3f3c, 0x0014, 0x3f3c, 0x0028, 0xa893);  // MoveTo(20,40)
		a.peaPc("runs"); a.w(0xa884);                  // DrawString "Runs: "
		a.w(0x302d, 0xff38, 0x48c0); a.leaPc("num", 0); a.w(0x4267, 0xa9ee); // NumToString(count)
		a.peaPc("num"); a.w(0xa884);
		a.w(0x2f2d, 0xff5c, 0xa923);
		a.branch(0x60, "loop");
		a.label("mouse");
		a.w(0x558f, 0x2f2d, 0xff6a, 0x486d, 0xff58, 0xa92c);
		a.w(0x301f);
		a.w(0x0c40, 0x0006); a.branch(0x67, "goaway");
		a.w(0x0c40, 0x0001); a.branch(0x67, "menu");
		a.branch(0x60, "loop");
		a.label("goaway");
		a.w(0x558f, 0x2f2d, 0xff58, 0x2f2d, 0xff6a, 0xa91e);
		a.w(0x4a5f); a.branch(0x67, "loop");
		a.w(0xa9f4);
		a.label("menu");
		a.w(0x598f, 0x2f2d, 0xff6a, 0xa93d);
		a.w(0x201f, 0x0280, 0x0000, 0xffff);
		a.w(0x0c40, 0x0002); a.branch(0x67, "quit");
		a.branch(0x60, "loop");
		a.label("key");
		a.w(0x302d, 0xff64, 0x0240, 0x00ff, 0x0c40, 0x0071); a.branch(0x67, "quit");
		a.branch(0x60, "loop");
		a.label("quit");
		a.w(0xa9f4);
		a.label("fileTitle"); a.pstr("File");
		a.label("items"); a.pstr("New/N;Quit/Q");
		a.label("bounds"); a.w(60, 60, 260, 360);
		a.label("title"); a.pstr("Saver");
		a.label("runs"); a.pstr("Runs: ");
		a.label("num"); a.bytes(new byte[16]);
		a.label("logName"); a.pstr("Log");
		a.label("nameA"); a.pstr("Temp A");
		a.label("nameB"); a.pstr("Temp B");
		a.label("junk"); a.pstr("Junk");
		a.label("counter"); a.pstr("Counter");
		a.label("empty"); a.pstr("");
		a.label("one"); a.bytes(new byte[] {'x', 0});
		a.label("pb"); a.bytes(new byte[128]);
		a.label("rpb"); a.bytes(new byte[128]);
		a.label("jpb"); a.bytes(new byte[128]);
		return a.assemble();
	}

	static File build(File file) throws Exception {
		ResourceFile68k rf = new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 0, null, 0, App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 1, "Main", 0, code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"), -1, null, 0, new byte[] {0x58, 0, 0, 4, 0, 0, 0, 4, 0, 0}));
		rf.write();
		return file;
	}

	/** The page's records (player.js kept.docs): path -> bytes, null for a file kept as gone; in the order of their keys
	 *  (IndexedDB's cursor) */
	static final java.util.TreeMap<String, byte[]> page = new java.util.TreeMap<>();

	/** One visit: a new folder with the application's own files, the kept records over them, the program run until 'q' */
	static int visit(File work, File shipped, int n, java.util.List<String> log) throws Exception {
		File vol = new File(work, "visit" + n + "/HyperZebra HD"), boot = new File(work, "visit" + n + "/Boot Volume");
		vol.mkdirs(); boot.mkdirs();
		for (File f : shipped.listFiles()) Files.copy(f.toPath(), new File(vol, f.getName()).toPath());
		String root = new File(work, "visit" + n).getAbsolutePath().replace('\\', '/');
		// what was kept, put back over them (as WebClassicMain does; the page's paths here are from the visit's folder, a new
		// one each visit, where the browser has the same paths each time)
		for (java.util.Map.Entry<String, byte[]> e : page.entrySet()) {
			File into = new File(root + e.getKey());
			if (e.getValue() == null) { delete(into); continue; }
			if (e.getKey().endsWith("/")) { into.mkdirs(); continue; }
			into.getParentFile().mkdirs();
			Files.write(into.toPath(), e.getValue());
		}
		System.setProperty("hz.classic.boot", boot.getAbsolutePath());
		final long[] keyAt = {0};
		final int[] keptBeforeQuit = {0}; // (the program's own files kept before the key that quits it: as it closed them)
		java.util.List<String> sent = new java.util.ArrayList<>();
		// the page: player.js's records (keepFile puts the bytes, dropFile a null)
		PlayerSim sim = new PlayerSim() {
			@Override public void keepFile(String path, byte[] bytes) { String k = path.substring(root.length()); page.put(k, bytes.clone()); sent.add("+" + k); if ((keyAt[0] == 0 || now < keyAt[0]) && k.startsWith("/HyperZebra HD/")) keptBeforeQuit[0]++; }
			@Override public void dropFile(String path) { String k = path.substring(root.length()); page.put(k, null); sent.add("-" + k); }
		};
		ClassicPlayer p = ClassicPlayer.setUp(sim, "en", W, H);
		p.keepFiles(java.util.Arrays.asList(vol, boot), 50L << 20);
		final java.awt.image.BufferedImage[] shot = new java.awt.image.BufferedImage[1];
		sim.onPresent = s -> {
			if (keyAt[0] == 0 && ClassicPlayerTest.darkIn(s.image, 60, 60, 360, 260) > 20) {
				shot[0] = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_ARGB);
				shot[0].getGraphics().drawImage(s.image, 0, 0, null);
				// 'q' after 2.5 s: the looks each second have sent the changes by then
				keyAt[0] = s.now + 2_500_000_000L;
				s.at(2_500_000_000L, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 81, 'q', 0});
				s.at(2_550_000_000L, new int[] {PlayerHost.KEY_UP, 0, 0, 0, 81, 'q', 0});
			}
		};
		MacApp68k run = p.run(new File(vol, "SaveApp"));
		if (!run.finished || run.exitMessage != null) throw new AssertionError("visit " + n + ": the program did not quit: " + run.exitMessage);
		if (shot[0] == null) throw new AssertionError("visit " + n + ": no window");
		javax.imageio.ImageIO.write(shot[0], "png", new File(work, "visit" + n + ".png"));
		log.add("visit " + n + ": " + sent.size() + " told (" + keptBeforeQuit[0] + " of the program's while it ran): " + sent);
		if (keptBeforeQuit[0] <= 0) throw new AssertionError("visit " + n + ": nothing was kept while the program ran (only at its end): " + sent);
		// the count, from the page's records alone
		byte[] fork = null;
		for (java.util.Map.Entry<String, byte[]> e : page.entrySet()) if (e.getKey().equals("/HyperZebra HD/._Counter")) fork = e.getValue();
		if (fork == null) throw new AssertionError("visit " + n + ": the Counter's resource fork was not kept: " + page.keySet());
		ClassicPlayer.current = null;
		return countOf(new File(work, "read" + n), fork);
	}
	/** 'CNT ' 128 of the Counter, its fork from the page's record read as the player reads a "._name" file */
	static int countOf(File dir, byte[] appleDouble) throws Exception {
		dir.mkdirs();
		File doc = new File(dir, "Counter");
		Files.write(doc.toPath(), new byte[0]);
		Files.write(new File(dir, "._Counter").toPath(), appleDouble);
		ResourceFile68k.Resource r = ResourceFile68k.open(doc).get(ResourceFile68k.fourcc("CNT "), 128);
		if (r == null) throw new AssertionError("no 'CNT ' 128 in the Counter");
		byte[] d = r.data();
		return ((d[0] & 255) << 8) | (d[1] & 255);
	}
	static void delete(File f) {
		File[] in = f.isDirectory() ? f.listFiles() : null;
		if (in != null) for (File c : in) delete(c);
		f.delete();
	}
	static boolean present(String name) {
		for (java.util.Map.Entry<String, byte[]> e : page.entrySet()) if (e.getKey().equals("/HyperZebra HD/" + name) && e.getValue() != null) return true;
		return false;
	}

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		if (!Boolean.getBoolean("hz.appledouble")) throw new AssertionError("run with -Dhz.appledouble=true (forks as ._name, as in the browser)");
		Thread watchdog = new Thread(() -> { try { Thread.sleep(120_000); System.err.println("ClassicPlayerFilesTest: timed out"); System.exit(2); } catch (InterruptedException e) {} });
		watchdog.setDaemon(true); watchdog.start();
		File work = Files.createTempDirectory("hzclassicfiles").toFile();
		File shipped = new File(work, "shipped");
		shipped.mkdirs();
		PortableProgram.copyFile(build(new File(work, "SaveApp")), new File(shipped, "SaveApp"), true);
		java.util.List<String> log = new java.util.ArrayList<>();
		for (int n = 1; n <= 3; n++) {
			int count = visit(work, shipped, n, log);
			System.out.println(log.get(log.size() - 1));
			if (count != n) throw new AssertionError("visit " + n + ": the Counter says " + count);
			boolean odd = (n & 1) == 1;
			if (present("Junk") != odd) throw new AssertionError("visit " + n + ": Junk " + (odd ? "missing" : "still there"));
			if (present("Temp A") != odd || present("Temp B") == odd) throw new AssertionError("visit " + n + ": the rename was not carried over (A " + present("Temp A") + ", B " + present("Temp B") + ")");
			byte[] logBytes = null;
			for (java.util.Map.Entry<String, byte[]> e : page.entrySet()) if (e.getKey().equals("/HyperZebra HD/Log")) logBytes = e.getValue();
			if (logBytes == null || logBytes.length != n) throw new AssertionError("visit " + n + ": the Log has " + (logBytes == null ? "nothing" : logBytes.length + " bytes"));
			System.out.println("visit " + n + ": Runs " + count + ", Junk " + present("Junk") + ", Temp " + (present("Temp A") ? "A" : "B") + ", Log " + logBytes.length + " bytes; screen " + new File(work, "visit" + n + ".png"));
		}
		System.out.println("ClassicPlayerFilesTest passed");
		System.exit(0);
	}
}
