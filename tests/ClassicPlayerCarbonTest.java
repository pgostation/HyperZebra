import java.io.File;
import java.nio.file.Files;

/**
 * The Web export of a classic application, CarbonLib in the browser: the Carbon tests' bodies run as Carbon programs in
 * ClassicPlayer with the browser's parts (-Dhz.portable68k=true): CarbonLib without HTML rendering, URL Access and nibs, and
 * CarbonHost's plain versions of what the browser's class library lacks (text breaks, collation, XML property lists and
 * CFXMLParser on HzPullParser, ISO 8601 dates, fixed time zones). Expected as on the desktop:
 * - Core Foundation (PpcCoreFoundationTest: strings, numbers, collections, dates and zones, URLs, bundles and preferences
 *   written to the startup disk's Preferences folder and read back, XML property lists, character sets)
 * - the Unicode utilities (PpcCarbonUtilitiesTest: collation, collation keys, text breaks, …), CarbonLib 1.6's utilities
 *   (PpcCarbon16UtilTest), ATSUI / MLTE / Text Services without glyph outlines (PpcCarbon16TextTest)
 * - the Keychain and Internet Config (PpcUrlAccessTest's keychain and internetConfig: PpcKeychainIc, apart from URL Access)
 * - the Communications Resource Manager's serial ports (PpcCommunicationsResourceManagerTest)
 * - URL Access answers as without a network, nibs are never found, HTML Rendering is unimpErr
 */
public class ClassicPlayerCarbonTest {
	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		Thread watchdog = new Thread(() -> { try { Thread.sleep(300_000); System.err.println("ClassicPlayerCarbonTest: timed out"); System.exit(2); } catch (InterruptedException e) {} });
		watchdog.setDaemon(true); watchdog.start();
		System.setProperty("hzppc.jit", "false");
		// the startup disk (the browser's is "/HyperZebra/Boot Volume" in its own file system)
		File boot = new File(Files.createTempDirectory("hzclassiccarbon").toFile(), "Boot Volume");
		boot.mkdirs();
		System.setProperty("hz.classic.boot", boot.getPath());

		PpcCarbonHarness.run("CoreFoundation", h -> { PpcCoreFoundationTest.strings(h); PpcCoreFoundationTest.scalars(h); PpcCoreFoundationTest.collections(h);
			PpcCoreFoundationTest.time(h); PpcCoreFoundationTest.urls(h); PpcCoreFoundationTest.bundlesAndPreferences(h); PpcCoreFoundationTest.propertyLists(h);
			PpcCoreFoundationTest.characterSets(h); });
		PpcCarbonHarness.run("Strings", PpcCarbonUtilitiesTest::strings);
		PpcCarbonHarness.run("Unicode", PpcCarbonUtilitiesTest::unicode);
		PpcCarbonHarness.run("Time", PpcCarbonUtilitiesTest::time);
		PpcCarbonHarness.run("Locales", PpcCarbonUtilitiesTest::locales);
		PpcCarbonHarness.run("util16ICProfiles", PpcCarbon16UtilTest::internetConfigProfiles);
		PpcCarbonHarness.run("util16Files", PpcCarbon16UtilTest::filesAndFolders);
		PpcCarbonHarness.run("text16 glyphs", PpcCarbon16TextTest::glyphs);
		PpcCarbonHarness.run("text16 tabs and cursors", PpcCarbon16TextTest::tabsAndCursors);
		PpcCarbonHarness.run("text16 mlte", PpcCarbon16TextTest::mlte);
		PpcCarbonHarness.run("text16 services", PpcCarbon16TextTest::services);
		PpcCarbonHarness.run("Keychain", PpcUrlAccessTest::keychain);
		PpcCarbonHarness.run("InternetConfig", PpcUrlAccessTest::internetConfig);
		// the serial ports, walked until NIL (HyperCard 2.4 at its start: ClassicPlayerCommToolboxTest)
		PpcCarbonHarness.run("CrmSearchSerialPorts", PpcCommunicationsResourceManagerTest::serialPorts);
		PpcCarbonHarness.run("browser gaps", h -> {
			int ref = h.alloc(4);
			h.eq("URLNewReference: no scheme here", -30774, h.call("URLNewReference", h.cstr("http://example.com/"), ref));
			h.eq("URLSimpleDownload: no network", -3264, h.call("URLSimpleDownload", h.cstr("http://example.com/"), 0, h.alloc(4), 0, 0, 0));
			int version = h.alloc(4);
			h.eq("URLGetURLAccessVersion", 0, h.call("URLGetURLAccessVersion", version));
			h.eq("CreateNibReference: no nib", -10960, h.call("CreateNibReference", h.cfstr("main"), h.alloc(4)));
			h.eq("HRGetHTMLRenderingLibVersion: unimpErr", -4, h.call("HRGetHTMLRenderingLibVersion", h.alloc(4)));
			h.eq("HRIsHREvent: false", 0, h.call("HRIsHREvent", h.alloc(16)));
		});
		// printing: the pages go to the page, which opens the browser's print dialog on them
		PlayerSim page = new PlayerSim();
		PpcCarbonHarness.page = () -> page;
		PpcCarbonHarness.run("printing", h -> {
			int out = h.alloc(64);
			h.call("PMCreateSession", out); int session = h.readLong(out);
			h.call("PMCreatePageFormat", out); int format = h.readLong(out); h.eq("format", 0, h.call("PMSessionDefaultPageFormat", session, format));
			h.call("PMCreatePrintSettings", out); int settings = h.readLong(out); h.eq("settings", 0, h.call("PMSessionDefaultPrintSettings", session, settings));
			h.eq("the dialog is the browser's, later", 0, h.call("PMSessionPrintDialog", session, settings, format, out)); h.eq("accepted", 1, h.readByte(out));
			h.eq("begin", 0, h.call("PMSessionBeginDocument", session, settings, format));
			for (int i = 0; i < 2; i++) {
				h.eq("page", 0, h.call("PMSessionBeginPage", session, format, 0));
				h.eq("context", 0, h.call("PMSessionGetGraphicsContext", session, 0, out)); PpcPrintingTest.draw(h, h.readLong(out));
				h.eq("end page", 0, h.call("PMSessionEndPage", session));
			}
			h.eq("end", 0, h.call("PMSessionEndDocument", session));
			h.eq("one job", 1, page.printed.size()); h.eq("of two pages", 2, page.printed.get(0).size());
			java.awt.image.BufferedImage sheet = (java.awt.image.BufferedImage) page.printed.get(0).get(1); PpcPrintingTest.checkPage(h, sheet);
			h.eq("as wide as it is on the paper", sheet.getWidth(), (long) page.printedSizes.get(1)[0]);
		});
		// the clipboard's text: what a program copies goes to the page, what the page's paste event brings comes back
		PpcCarbonHarness.run("clipboard", h -> {
			int rect = h.alloc(8), event = h.alloc(16); h.call("SetRect", rect, 10, 10, 200, 100);
			h.call("SetPort", h.call("NewWindow", 0, rect, h.pstr("Clip"), 1, 0, -1, 0, 0)); int te = h.call("TENew", rect, rect);
			h.call("TESetText", h.cstr("caf\u008e one"), 8, te); h.call("TESetSelect", 0, 4, te); h.call("TECut", te);
			h.check("copied " + page.posts, page.posts.contains("copy: caf\u00e9"));
			h.call("ClearCurrentScrap"); h.eq("TEToScrap", 0, h.call("TEToScrap"));
			h.eq("only once", 1, page.posts.stream().filter(p -> p.startsWith("copy")).count());
			h.call("TESetSelect", 4, 4, te); h.call("TEPaste", te); h.eq("its own back", " onecaf\u008e", teText(h, te));
			page.typed = "two\r\nth\u00e9"; page.events.add(new int[] {PlayerHost.CLIPBOARD, 0, 0, 0, 0, 0, page.typed.length()});
			for (int i = 0; i < 4; i++) h.call("WaitNextEvent", 0, event, 1, 0);
			h.eq("TEFromScrap", 0, h.call("TEFromScrap")); h.call("TEPaste", te); h.eq("the page's", " onecaf\u008etwo\rth\u008e", teText(h, te));
			h.eq("not copied back", 1, page.posts.stream().filter(p -> p.startsWith("copy")).count());
		});
		// a window made in the record the program has just disposed of (Interactive Aquarium Guide): its own regions landed in it
		PpcCarbonHarness.run("disposed window record", h -> {
			int rect = h.alloc(8); h.call("SetRect", rect, 10, 60, 11, 61); int record = h.call("NewPtr", 256);
			for (int i = 0; i < 3; i++) {
				int w = h.call("NewCWindow", record, rect, h.pstr("W"), 1, 12, -1, 0, 0); h.eq("its record", record, w);
				int map = h.readLong(h.readLong(w + 2)); h.check("a PixMap " + Integer.toHexString(map), map != 0 && (h.readWord(map + 4) & 0x8000) != 0);
				h.call("CloseWindow", w); h.call("DisposePtr", record);
			}
		});
		System.out.println("ClassicPlayerCarbonTest passed");
		System.exit(0);
	}
	static String teText(PpcCarbonHarness h, int te) throws Exception {
		int text = h.call("TEGetText", te), at = h.readLong(text), n = h.readWord(h.readLong(te) + 60); StringBuilder b = new StringBuilder();
		for (int i = 0; i < n; i++) b.append((char) (h.readByte(at + i) & 255));
		return b.toString();
	}
}
