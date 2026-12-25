import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What a stack's 68K externals ask the Mac for beside the screen, in the web player (RTF Maker's Make RTF File, StickerStack's
 * labels): SFPutFile and SFGetFile show the page's own dialogs (PlayerFiles: the name typed, the player's files of the types
 * asked for, Save to Computer… which hands the file to the viewer once it is written), and a document drawn through the
 * Printing Manager goes to the page's printer as pages (PrintDevice68k). Run by test.sh with -Dhz.portable68k=true.
 */
public class PlayerExternalFiles68kTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** SFPutFile("Save it as:", "Report"); when good, the file made and "Zebra" written: 1 saved, 0 cancelled */
	static byte[] saveIt() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x2f3c, 0x0040, 0x0040).peaPc("prompt").peaPc("name").w(0x42a7).peaPc("reply").w(0x3f3c, 1, 0xa9ea); // SFPutFile
		good(a);
		a.w(0xa008, 0xa000);                                       // _Create; _Open
		a.leaPc("text", 1); a.w(0x2149, 32);                       // ioBuffer
		a.w(0x217c, 0, 5, 36);                                     // move.l #5,ioReqCount(a0)
		a.w(0x4268, 44, 0xa003, 0xa001);                           // clr.w ioPosMode(a0); _Write; _Close
		a.w(0x7001);                                               // moveq #1,d0
		return end(a);
	}
	/** SFGetFile of 'TEXT' files: the first character of the one chosen, 0 when cancelled */
	static byte[] openIt() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x2f3c, 0x0040, 0x0040).peaPc("prompt").w(0x42a7, 0x3f3c, 1).peaPc("text2").w(0x42a7).peaPc("reply").w(0x3f3c, 2, 0xa9ea); // SFGetFile
		good(a);
		a.w(0xa000);                                               // _Open
		a.leaPc("char", 1); a.w(0x2149, 32);                       // ioBuffer
		a.w(0x217c, 0, 1, 36);                                     // ioReqCount = 1
		a.w(0x4268, 44, 0xa002, 0xa001);                           // _Read; _Close
		a.leaPc("char", 1); a.w(0x7000, 0x1011);                   // the character
		return end(a);
	}
	/** D0 = the reply's good (0: to the end); then A0 = a parameter block for the file it names */
	static void good(Mini68kAssembler a) {
		a.leaPc("reply", 1); a.w(0x7000, 0x1011, 0x4a00);          // moveq #0,d0; move.b (a1),d0; tst.b d0
		a.branch(0x67, "back");
		a.leaPc("pb", 0); a.leaPc("reply", 1);
		a.w(0x3169, 6, 22);                                        // move.w vRefNum(a1),ioVRefNum(a0)
		a.w(0x43e9, 10, 0x2149, 18);                               // lea fName(a1),a1; move.l a1,ioNamePtr(a0)
	}
	static byte[] end(Mini68kAssembler a) {
		a.label("back");
		CorePlayer68kTest.returnD0(a);
		a.label("prompt"); a.pstr("Save it as:");
		a.label("name"); a.pstr("Report");
		a.label("text"); a.bytes("Zebra".getBytes(StandardCharsets.US_ASCII));
		a.label("text2"); a.bytes("TEXT".getBytes(StandardCharsets.US_ASCII));
		a.label("char"); a.w(0);
		a.label("reply"); for (int i = 0; i < 40; i++) a.w(0);
		a.label("pb"); for (int i = 0; i < 40; i++) a.w(0);
		return a.assemble();
	}
	/** Two pages through the Printing Manager, a black square on each, after its two dialogs; PrError */
	static byte[] printIt() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.peaPc("old"); a.w(0xa874);                               // _GetPort
		a.w(0x203c, 0, 120, 0xa322).leaPc("h", 1).w(0x2288);       // move.l #120,d0; _NewHandle ,CLEAR; h
		a.w(0x2f3c, 0xc800, 0, 0xa8fd);                            // PrOpen
		pushed(a, "h").w(0x2f3c, 0x2004, 0x0480, 0xa8fd);          // PrintDefault(h)
		a.w(0x4267); pushed(a, "h").w(0x2f3c, 0x2a04, 0x0484, 0xa8fd, 0x301f); // PrStlDialog(h)
		a.w(0x4267); pushed(a, "h").w(0x2f3c, 0x3204, 0x0488, 0xa8fd, 0x301f); // PrJobDialog(h): the page's print dialog comes later
		a.w(0x4a40); a.branch(0x67, "none");
		a.w(0x42a7); pushed(a, "h").w(0x42a7, 0x42a7, 0x2f3c, 0x0400, 0x0c00, 0xa8fd).leaPc("port", 1).w(0x229f); // PrOpenDoc
		for (int page = 0; page < 2; page++) {
			pushed(a, "port").w(0x42a7, 0x2f3c, 0x1000, 0x0808, 0xa8fd); // PrOpenPage(port, nil)
			a.peaPc("rect"); a.w(0xa8a2);                          // _PaintRect
			pushed(a, "port").w(0x2f3c, 0x1800, 0x040c, 0xa8fd);   // PrClosePage(port)
		}
		pushed(a, "port").w(0x2f3c, 0x0800, 0x0484, 0xa8fd);       // PrCloseDoc(port)
		a.w(0x7000, 0x4267, 0x2f3c, 0xba00, 0, 0xa8fd, 0x301f);    // PrError
		a.w(0x2f3c, 0xd000, 0, 0xa8fd);                            // PrClose
		a.leaPc("old", 1); a.w(0x2f11, 0xa873);                    // _SetPort
		a.branch(0x60, "back");
		a.label("none"); a.w(0x7063);                              // moveq #99,d0
		a.label("back");
		CorePlayer68kTest.returnD0(a);
		a.label("rect"); a.w(100, 100, 150, 200);
		for (String n : new String[] {"h", "port", "old"}) { a.label(n); a.w(0, 0); }
		return a.assemble();
	}
	static Mini68kAssembler pushed(Mini68kAssembler a, String label) { return a.leaPc(label, 1).w(0x2f11); } // move.l (a1),-(sp)

	static String run(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put empty into gOut");
		CorePlayerTest.msg(sim, "put " + expr + " into gOut");
		return CorePlayerTest.global("gOut");
	}

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		Path dir = Files.createTempDirectory("hzexternalfiles").toRealPath(), folder = Files.createTempDirectory("hzexternalfiles-src").resolve("Files68k.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		String[] names = {"SaveIt", "OpenIt", "PrintIt"};
		byte[][] code = {saveIt(), openIt(), printIt()};
		StringBuilder entries = new StringBuilder();
		for (int i = 0; i < names.length; i++) {
			String file = "XFCN_68k_" + (i + 1) + "_" + names[i] + ".data";
			Files.write(folder.resolve(file), code[i]);
			entries.append("\t<externalcommand type=\"function\" platform=\"68k\" id=\"").append(i + 1).append("\" size=\"").append(code[i].length)
				.append("\" name=\"").append(names[i]).append("\" file=\"").append(file).append("\"/>\n");
		}
		// an XCMD named like a built-in command (MacinTalk Stack's Speak)
		byte[] speak = CorePlayer68kTest.keyHeld();
		Files.write(folder.resolve("XCMD_68k_9_Speak.data"), speak);
		entries.append("\t<externalcommand type=\"command\" platform=\"68k\" id=\"9\" size=\"").append(speak.length).append("\" name=\"Speak\" file=\"XCMD_68k_9_Speak.data\"/>\n");
		// and one that speaks through MacinTalk's driver: the same code, the driver's name after it as in MacinTalk's glue
		byte[] talk = java.util.Arrays.copyOf(speak, speak.length + 20);
		System.arraycopy("\7.SPEECH\11MacinTalk".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), 0, talk, speak.length, 18);
		Files.write(folder.resolve("XCMD_68k_10_Talk.data"), talk);
		entries.append("\t<externalcommand type=\"command\" platform=\"68k\" id=\"10\" size=\"").append(talk.length).append("\" name=\"Talk\" file=\"XCMD_68k_10_Talk.data\"/>\n");
		Path xml = folder.resolve("_stack.xml");
		Files.writeString(xml, Files.readString(xml).replace("</stackfile>", entries + "</stackfile>"));
		Path hzb = dir.resolve("Files68k.hzb");
		try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(hzb)); java.util.stream.Stream<Path> w = Files.list(folder)) {
			for (Path p : (Iterable<Path>) w::iterator) { z.putNextEntry(new java.util.zip.ZipEntry(p.getFileName().toString())); z.write(Files.readAllBytes(p)); z.closeEntry(); }
		}
		Externals68k.Runner.current = new PlayerExternals68k();
		HeadlessStacks.unpack = true;
		PlayerSim sim = PlayerSim.open(hzb.toString(), "en");
		TTalk.lockErrorDialogs = true;
		File files = PlayerUiHost.documentsFolder();

		// Save: the name typed, in the player's files, kept by the page
		sim.dialogReplies.add(2); sim.dialogTexts.add("My Report"); // (1 Cancel, 2 Save, 3 Save to Computer…)
		String saved = run(sim, "SaveIt()");
		check(saved.equals("1"), "SFPutFile, Save: [" + saved + "] " + sim.dialogs);
		check(sim.dialogs.get(sim.dialogs.size() - 1).contains("Save it as:"), "the external's prompt: " + sim.dialogs);
		check("Report".equals(sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1)), "its default name: " + sim.dialogTextsShown);
		File report = new File(files, "My Report");
		check(report.isFile() && Files.readString(report.toPath()).equals("Zebra"), "the file written: " + report);
		check(sim.keptDocs.containsKey(report.getAbsolutePath()), "and kept by the page: " + sim.keptDocs.keySet());
		check(sim.downloads.isEmpty(), "not handed to the viewer: " + sim.downloads.size());
		// Cancel
		sim.dialogReplies.add(1); sim.dialogTexts.add("Never");
		check(run(sim, "SaveIt()").equals("0") && !new File(files, "Never").exists(), "SFPutFile, Cancel");
		// Save to Computer…: written, then handed to the viewer
		sim.dialogReplies.add(3); sim.dialogTexts.add("Letter");
		check(run(sim, "SaveIt()").equals("1"), "SFPutFile, Save to Computer…");
		sim.turns(200);
		check(sim.downloads.size() == 1 && sim.downloads.get(0)[0].equals("Letter") && new String((byte[]) sim.downloads.get(0)[1], StandardCharsets.US_ASCII).equals("Zebra"),
			"the file handed to the viewer once written: " + sim.downloads.size());

		// Open: the files of the type asked for (a script's are 'TEXT'), not the stack
		File notes = new File(files, "Notes");
		Files.writeString(notes.toPath(), "Quagga");
		sim.dialogReplies.add(2); sim.dialogTexts.add("Notes");
		String first = run(sim, "OpenIt()");
		String list = sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1);
		check(list != null && list.contains("Notes") && !list.contains("Files68k.hzb"), "SFGetFile lists the player's files: [" + list + "]");
		check(first.equals(String.valueOf((int) 'Q')), "the file chosen is read: [" + first + "]");
		sim.dialogReplies.add(1);
		check(run(sim, "OpenIt()").equals("0"), "SFGetFile, Cancel");

		// print: one job of two pages, in points as large as the paper's imageable area
		int jobs = sim.printed.size();
		String error = run(sim, "PrintIt()");
		check(error.equals("0"), "PrError: [" + error + "]");
		check(sim.printed.size() == jobs + 1 && sim.printed.get(jobs).size() == 2, "one job of two pages: " + sim.printed.size());
		BufferedImage page = (BufferedImage) sim.printed.get(jobs).get(1);
		check(page.getWidth() == 576 && page.getHeight() == 756, "a US Letter page: " + page.getWidth() + "x" + page.getHeight());
		check((page.getRGB(150, 120) & 0xffffff) == 0 && (page.getRGB(50, 120) & 0xffffff) == 0xffffff, "what the external drew: " + Integer.toHexString(page.getRGB(150, 120)));

		// Speak is the stack's XCMD, not HyperCard's speak: its parameters are its own, and it answers
		int dialogs = sim.dialogs.size();
		HZ.stack().curCard.setScript("on tSpeak\nglobal gOut\nput empty into gOut\nspeak voice,natural\nput the result into gOut\nend tSpeak");
		CorePlayerTest.msg(sim, "tSpeak");
		check(CorePlayerTest.global("gOut").equals("0") && sim.dialogs.size() == dialogs && sim.spoken.isEmpty(), "the stack's own Speak runs: [" + CorePlayerTest.global("gOut") + "] " + sim.dialogs.subList(dialogs, sim.dialogs.size()) + sim.spoken);

		// Talk needs MacinTalk's driver, which a page does not have: the browser's voice says it at its rate and pitch, and the
		// handler goes on when all is said - or after a slow reader's time where the engine never tells of the end
		sim.speechNanos = 2_000_000_000L;
		long before = sim.nanoTime();
		HZ.stack().curCard.setScript("on tTalk\nglobal gOut\nput \"x\" into gOut\ntalk \"Hello\" && \"there.\",300,220\nput the result into gOut\nend tTalk");
		CorePlayerTest.msg(sim, "tTalk");
		double waited = (sim.nanoTime() - before) / 1e9;
		check(sim.spoken.equals(java.util.List.of("|en|Hello there.")) && sim.speechRate == 2 && sim.speechPitch == 2, "Talk in the browser's voice: " + sim.spoken + " " + sim.speechRate + " " + sim.speechPitch);
		check(CorePlayerTest.global("gOut").isEmpty() && waited >= 2 && waited < 4, "no error, after it is said: [" + CorePlayerTest.global("gOut") + "] " + waited + " s");
		// MacinTalk Stack's forms
		Result form = new Result();
		sim.speechNanos = 1;
		OStack talker = new OStack(null);
		talker.rsrc = new Rsrc(talker); talker.file = folder.resolve("_stack.xml").toFile();
		talker.rsrc.addXcmd(new Rsrc.xcmdClass("10", "command", "Speak", "XCMD_68k_10_Talk.data", "mac68k", "" + talk.length));
		String forms = "";
		for (String[] f : new String[][] {{"rate", "75"}, {"pitch", "55"}, {"voice", "robotic"}, {"words", "Hi"}, {"convert", "Type here"}, {"phonemes", "Type here"}, {"phonemes", "MIY4. #"}}) {
			check(PlayerMacinTalk.call(sim, talker, "Speak", f, false, form), f[0]);
			forms += form.theResult + "|";
		}
		check(forms.equals("75|55|||Type here|Ok|Ok|") && sim.spoken.equals(java.util.List.of("|en|Hello there.", "|en|Hi", "|en|Type here")) && sim.speechRate == 0.5 && sim.speechPitch == 0.5,
			"Speak's other forms: " + forms + " " + sim.spoken + " " + sim.speechRate + " " + sim.speechPitch);
		sim.speechNanos = 0; before = sim.nanoTime();
		CorePlayerTest.msg(sim, "tTalk");
		waited = (sim.nanoTime() - before) / 1e9;
		check(CorePlayerTest.global("gOut").isEmpty() && waited >= 3 && waited < 8, "an engine that never ends: " + waited + " s");
		// with the file MacinTalk in the System Folder its own code runs
		java.io.File driver = new java.io.File(UiHost.get().appPathsBootVolumeDirectory(), "System Folder/MacinTalk");
		driver.getParentFile().mkdirs(); Files.write(driver.toPath(), new byte[1]);
		int said = sim.spoken.size();
		CorePlayerTest.msg(sim, "tTalk");
		check(CorePlayerTest.global("gOut").equals("0") && sim.spoken.size() == said, "the external's own code: [" + CorePlayerTest.global("gOut") + "] " + sim.spoken);
		driver.delete();

		// the card made larger by a script while an external's drawing holds the screen: the new part is blank, the old one stays
		// (チープDEディープ: "Coordinate out of bounds" stopped its openStack at unlock screen)
		OStack st = HZ.stack();
		int w = st.width, h = st.height;
		st.width = w + 40; st.height = h + 30;
		PlayerLoop.holdScreen();
		check(CardOverlay.held.width == w + 40 && CardOverlay.held.get(w + 20, h + 10) == 0xFFFFFFFF, "a larger card's new part is blank while held");
		PlayerLoop.releaseScreen();
		st.width = w; st.height = h;
		System.out.println("PlayerExternalFiles68kTest passed");
		Runtime.getRuntime().halt(0);
	}
}
