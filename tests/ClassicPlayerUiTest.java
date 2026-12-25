import java.io.File;
import java.nio.file.Files;

/**
 * The Web export of a classic application, step 4: what the player's host does in place of the desktop's (menus, frames, the
 * page's dialogs), with PlayerSim as the page and the browser's parts (-Dhz.portable68k=true).
 * MenuApp, a zoomDocProc window with a grow icon:
 * - MenuSelect follows the pointer: press, drag, release; a click that leaves the menu open; a hierarchical submenu (its own menu
 *   ID in the result); the arrow keys and Return; Escape and a click elsewhere give 0; MBarHook is called while the menu opens
 * - PopUpMenuSelect opens with the asked item under the pointer
 * - the zoom box (TrackBox + ZoomWindow, out and back), the size box (GrowWindow + SizeWindow)
 * - GetColor asks the page, SetCursor hands it the program's cursor, SysBeep beeps there
 * - an accented letter of the page's input arrives as its MacRoman byte
 * - a program that hides its menu bar (MBarHeight 0): a press in its rows is no menu's
 * - what the Toolbox draws itself is there at 32 bits, where the page has no Java2D over the VM's memory: the size box's lines
 * AlertApp: CautionAlert with an edit field - the ring round the default button, the icon, the field's frame, one frame round it all
 * LaunchApp:
 * - _Launch of the old form ends it and the player runs the other program in its place
 * - with launchContinue the other one runs at once, the launcher goes on afterwards with its window
 * CompactApp: no SIZE resource, writes the screen through ScrnBase in steps of 64 bytes: 512 x 342 at 1 bit, and the page's
 * screen again for the next program.
 */
public class ClassicPlayerUiTest {
	static final int W = 640, H = 480;
	static volatile String where = "start";

	// globals: the results the test reads (offsets from A5)
	static final int MENU_RESULT = 0xff00, MENU_CALLS = 0xff04, POP_RESULT = 0xff08, LAST_CHAR = 0xff0c, COLOR = 0xff10, COLOR_OK = 0xff16, HOOKS = 0xff18, LAUNCHED = 0xff1c;
	static final int FILE_H = 0xff40, EDIT_H = 0xff44, SUB_H = 0xff48, POP_H = 0xff4c, WIN = 0xff50, EVENT = 0xff60;

	/** MOVE.L (SP)+,d(A5) */
	static void pop(Mini68kAssembler a, int d) { a.w(0x2b5f, d); }
	static void menu(Mini68kAssembler a, int id, String title, String items, int handle, int before) {
		a.w(0x42a7, 0x3f3c, id); a.peaPc(title); a.w(0xa931); pop(a, handle); // NewMenu
		a.w(0x2f2d, handle); a.peaPc(items); a.w(0xa933);                      // AppendMenu
		a.w(0x2f2d, handle, 0x3f3c, before, 0xa935);                           // InsertMenu
	}
	static byte[] menuApp() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x0000, 0x0001);
		ClassicPlayerAppsTest.init(a);
		for (int d : new int[] {MENU_RESULT, MENU_CALLS, POP_RESULT, LAST_CHAR, COLOR, COLOR + 4, HOOKS}) a.w(0x42ad, d); // CLR.L d(A5)
		menu(a, 128, "fileTitle", "fileItems", FILE_H, 0);
		menu(a, 129, "editTitle", "editItems", EDIT_H, 0);
		menu(a, 130, "subTitle", "subItems", SUB_H, 0xffff);
		menu(a, 131, "popTitle", "popItems", POP_H, 0xffff);
		a.w(0xa937);                                                              // DrawMenuBar
		a.leaPc("hook", 0); a.w(0x21c8, 0x0a2c);                                   // MOVE.L A0,MBarHook
		a.w(0x598f, 0x42a7); a.peaPc("bounds"); a.peaPc("title");
		a.w(0x3f3c, 0x0100, 0x3f3c, 0x0008, 0x2f3c, 0xffff, 0xffff, 0x3f3c, 0x0100, 0x42a7, 0xa913); // NewWindow(visible, zoomDocProc, in front, goAway)
		pop(a, WIN);
		a.w(0x2f2d, WIN, 0xa873);                                                  // SetPort
		a.label("loop");
		a.w(0x558f, 0x3f3c, 0xffff, 0x486d, EVENT, 0x2f3c, 0x0000, 0x000a, 0x42a7, 0xa860); // WaitNextEvent
		a.w(0x4a5f); a.branch(0x67, "loop");
		a.w(0x302d, EVENT);
		a.w(0x0c40, 0x0006); a.branch(0x67, "update");
		a.w(0x0c40, 0x0001); a.branch(0x67, "mouse");
		a.w(0x0c40, 0x0003); a.branch(0x67, "key");
		a.branch(0x60, "loop");
		a.label("update");
		a.w(0x2f2d, WIN, 0xa922, 0x2f2d, WIN, 0xa904, 0x2f2d, WIN, 0xa923);        // BeginUpdate DrawGrowIcon EndUpdate
		a.branch(0x60, "loop");
		a.label("mouse");
		a.w(0x558f, 0x2f2d, EVENT + 10, 0x486d, 0xff58, 0xa92c, 0x301f);           // FindWindow(where,&which) -> D0
		a.w(0x0c40, 0x0001); a.branch(0x67, "inMenuBar");
		a.w(0x0c40, 0x0003); a.branch(0x67, "content");
		a.w(0x0c40, 0x0005); a.branch(0x67, "grow");
		a.w(0x0c40, 0x0007); a.branch(0x67, "zoom");
		a.w(0x0c40, 0x0008); a.branch(0x67, "zoom");
		a.branch(0x60, "loop");
		a.label("inMenuBar");
		a.w(0x42a7, 0x2f2d, EVENT + 10, 0xa93d); pop(a, MENU_RESULT);              // MenuSelect(where)
		a.w(0x52ad, MENU_CALLS, 0x4267, 0xa938);                                    // ADDQ.L #1; HiliteMenu(0)
		a.w(0x0cad, 0x0080, 0x0004, MENU_RESULT); a.branch(0x67, "quit");         // File > Quit
		a.branch(0x60, "loop");
		a.label("content"); // PopUpMenuSelect(menu, 150 (top), 100 (left), item 2)
		a.w(0x42a7, 0x2f2d, POP_H, 0x3f3c, 150, 0x3f3c, 100, 0x3f3c, 2, 0xa80b); pop(a, POP_RESULT);
		a.branch(0x60, "loop");
		a.label("grow");
		a.w(0x42a7, 0x2f2d, WIN, 0x2f2d, EVENT + 10); a.peaPc("limits"); a.w(0xa92b, 0x201f); // GrowWindow -> D0
		a.branch(0x67, "loop");
		a.w(0x2f2d, WIN, 0x3f00, 0x4840, 0x3f00, 0x3f3c, 0x0100, 0xa91d);          // SizeWindow(win, lo, hi, true)
		a.branch(0x60, "loop");
		a.label("zoom");
		a.w(0x3b40, 0xff5c);                                                       // MOVE.W D0,part
		a.w(0x558f, 0x2f2d, WIN, 0x2f2d, EVENT + 10, 0x3f2d, 0xff5c, 0xa83b, 0x4a1f); a.branch(0x67, "loop"); // TrackBox
		a.w(0x2f2d, WIN, 0x3f2d, 0xff5c, 0x4267, 0xa83a);                          // ZoomWindow(win, part, false)
		a.branch(0x60, "loop");
		a.label("key");
		a.w(0x102d, EVENT + 5, 0x4880, 0x0240, 0x00ff, 0x3b40, LAST_CHAR);         // the character
		a.w(0x0c40, 'c'); a.branch(0x67, "color");
		a.w(0x0c40, 'k'); a.branch(0x67, "cursor");
		a.w(0x0c40, 'b'); a.branch(0x67, "beep");
		a.w(0x0c40, 'h'); a.branch(0x67, "hide");
		a.w(0x0c40, 'q'); a.branch(0x67, "quit");
		a.branch(0x60, "loop");
		a.label("color"); // GetColor(where 0, prompt, in, out)
		a.w(0x558f, 0x42a7); a.peaPc("prompt"); a.peaPc("red"); a.w(0x486d, COLOR, 0x3f3c, 9, 0xa82e);
		a.w(0x3b5f, COLOR_OK);
		a.branch(0x60, "loop");
		a.label("cursor"); a.peaPc("curs"); a.w(0xa851); a.branch(0x60, "loop");
		a.label("beep"); a.w(0x3f3c, 1, 0xa9c8); a.branch(0x60, "loop");
		a.label("hide"); a.w(0x4278, 0x0baa); a.branch(0x60, "loop");              // CLR.W MBarHeight
		a.label("quit"); a.w(0xa9f4);
		a.label("hook"); a.w(0x52ad, HOOKS, 0x7000, 0x205f, 0x588f, 0x4ed0);        // MBarHook(menuRect ptr): D0 = 0, drops its argument
		a.label("bounds"); a.w(80, 60, 280, 300);
		a.label("limits"); a.w(80, 60, 430, 600);
		a.label("red"); a.w(0xffff, 0, 0);
		a.label("title"); a.pstr("Doc");
		a.label("prompt"); a.pstr("Pick one");
		a.label("fileTitle"); a.pstr("File"); a.label("fileItems"); a.pstr("Open/O;Other;-;Quit/Q");
		a.label("editTitle"); a.pstr("Edit"); a.label("editItems"); a.pstr("Cut/X;Sub/\u001b!\u0082");
		a.label("subTitle"); a.pstr("Sub"); a.label("subItems"); a.pstr("One;Two");
		a.label("popTitle"); a.pstr("Pop"); a.label("popItems"); a.pstr("Red;Green;Blue");
		a.label("curs");
		for (int i = 0; i < 16; i++) a.w(i < 8 ? 0xff00 : 0); // data
		for (int i = 0; i < 16; i++) a.w(i < 8 ? 0xff00 : 0); // mask
		a.w(3, 4);                                              // the hot spot (v, h)
		return a.assemble();
	}

	/** Its window "Launcher"; a key 'o': the old _Launch of "Second"; 'n': with launchContinue, then the launched result in LAUNCHED */
	static byte[] launchApp() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x0000, 0x0001);
		ClassicPlayerAppsTest.init(a);
		a.w(0x42ad, LAUNCHED);
		a.w(0x598f, 0x42a7); a.peaPc("bounds"); a.peaPc("title");
		a.w(0x3f3c, 0x0100, 0x3f3c, 0x0000, 0x2f3c, 0xffff, 0xffff, 0x3f3c, 0x0100, 0x42a7, 0xa913);
		pop(a, WIN);
		a.label("loop");
		a.w(0x558f, 0x3f3c, 0xffff, 0x486d, EVENT, 0x2f3c, 0x0000, 0x000a, 0x42a7, 0xa860);
		a.w(0x4a5f); a.branch(0x67, "loop");
		a.w(0x302d, EVENT);
		a.w(0x0c40, 0x0006); a.branch(0x67, "update");
		a.w(0x0c40, 0x0003); a.branch(0x67, "key");
		a.branch(0x60, "loop");
		a.label("update");
		a.w(0x2f2d, WIN, 0xa922, 0x2f2d, WIN, 0xa923);
		a.branch(0x60, "loop");
		a.label("key");
		a.w(0x102d, EVENT + 5, 0x4880, 0x3b40, LAST_CHAR);
		a.w(0x0c40, 'o'); a.branch(0x67, "old");
		a.w(0x0c40, 'n'); a.branch(0x67, "beside");
		a.w(0x0c40, 'q'); a.branch(0x67, "quit");
		a.branch(0x60, "loop");
		a.label("old");
		a.leaPc("second", 0); a.w(0x2b48, 0xff20, 0x426d, 0xff24, 0x41ed, 0xff20, 0xa9f2); // {name, 0}: _Launch does not come back
		a.branch(0x60, "loop");
		a.label("beside");
		a.w(0x558f, 0x4267, 0x42a7); a.peaPc("second"); a.w(0x486d, 0xfe80, 0x7001, 0xaa52, 0x301f); // FSMakeFSSpec(0, 0, "Second", &spec)
		a.w(0x41ed, 0xfe40);                                                       // LEA block,A0: LaunchParamBlockRec
		a.w(0x4290, 0x4268, 4, 0x317c, 0x4c43, 6, 0x217c, 0, 32, 8, 0x4268, 12, 0x317c, 0xc800, 14); // 'LC', length 32, launchContinue + noFileFlags
		a.w(0x43ed, 0xfe80, 0x2149, 16, 0x42a8, 40);                               // launchAppSpec, no parameters
		a.w(0xa9f2);
		a.w(0x3b40, LAUNCHED + 2, 0x3b7c, 1, LAUNCHED);                            // its result, and that it came back
		a.branch(0x60, "loop");
		a.label("quit"); a.w(0xa9f4);
		a.label("bounds"); a.w(60, 40, 200, 300);
		a.label("title"); a.pstr("Launcher");
		a.label("second"); a.pstr("Second");
		return a.assemble();
	}

	/** Rows of black from ScrnBase in steps of 64 bytes (a compact Mac's screen), then Button() until a click */
	static byte[] compactApp() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x0000, 0x0001);
		ClassicPlayerAppsTest.init(a);
		a.w(0x2078, 0x0824);                     // MOVEA.L ScrnBase,A0
		a.w(0xd0fc, 64 * 100);                   // row 100
		a.w(0x303c, 49);
		a.label("row"); a.w(0x20bc, 0xffff, 0xffff, 0xd0fc, 64); a.dbra(0, "row"); // 50 rows of 32 black pixels
		a.label("spin");
		a.w(0x554f, 0xa974, 0x4a1f); a.branch(0x67, "spin");
		a.w(0xa9f4);
		return a.assemble();
	}

	/** CautionAlert(128), and out */
	static byte[] alertApp() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x0000, 0x0001);
		ClassicPlayerAppsTest.init(a);
		a.w(0x558f, 0x3f3c, 128, 0x42a7, 0xa988, 0x301f); // CautionAlert(128, NIL)
		a.w(0xa9f4);
		return a.assemble();
	}
	private static void w(java.io.ByteArrayOutputStream o, int... v) { for (int i : v) { o.write(i >> 8); o.write(i); } }
	static byte[] alrt() { java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); w(o, 100, 100, 220, 400, 128, 0x5555); return o.toByteArray(); }
	static byte[] alertItems() {
		java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
		w(o, 1, 0, 0, 80, 200, 100, 270); o.write(4); o.write(2); o.write('O'); o.write('K');
		w(o, 0, 0, 30, 80, 46, 260); o.write(16); o.write(0);
		return o.toByteArray();
	}

	/** A page that wants every frame: the steps are looked at also while nothing changes on the screen */
	static PlayerSim page() { return new PlayerSim() { @Override public boolean redrawWanted() { return true; } }; }
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(where + ": " + what); }
	static MacApp68k app() { return MacApp68k.activeApplication; }
	static int l(int d) { try { M68kMemory m = app().memory; return m.readLong(m.readLong(0x904) + (short) d); } catch (M68kCpuException e) { throw new AssertionError(e); } }
	static int word(int d) { return l(d) >>> 16; }
	static void key(PlayerSim s, long at, int code, int ch) {
		s.at(at, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, code, ch, 0});
		s.at(at + 20_000_000L, new int[] {PlayerHost.KEY_UP, 0, 0, 0, code, ch, 0});
	}
	static void type(PlayerSim s, char c) { key(s, 30_000_000L, Character.toUpperCase(c), c); }
	static void down(PlayerSim s, long at, int x, int y) { s.at(at, new int[] {PlayerHost.DOWN, x, y, 0, 0, 0, 0}); }
	static void move(PlayerSim s, long at, int x, int y) { s.at(at, new int[] {PlayerHost.MOVE, x, y, 0, 0, 0, 0}); }
	static void up(PlayerSim s, long at, int x, int y) { s.at(at, new int[] {PlayerHost.UP, x, y, 0, 0, 0, 0}); }

	/** A step of a scenario: looked at with each frame until it is true, then the next one */
	interface Step { boolean done(PlayerSim s, ClassicVmHost h) throws Exception; }
	static MacApp68k play(File file, PlayerSim sim, String name, String[] names, Step... steps) throws Exception {
		final int[] at = {0};
		final Throwable[] failed = {null};
		sim.nanosPerLook = 200_000L;
		MacApp68k run = ClassicPlayerAppsTest.run(file, sim, s -> {
			ClassicVmHost h = ClassicPlayerAppsTest.hostOf();
			if (h == null || app() == null || failed[0] != null) return false;
			where = name + ": " + names[Math.min(at[0], names.length - 1)];
			try { if (at[0] < steps.length && steps[at[0]].done(s, h)) at[0]++; }
			catch (Throwable t) { failed[0] = t; app().kill(); }
			return at[0] >= steps.length;
		});
		if (failed[0] != null) throw new AssertionError(where, failed[0]);
		check(at[0] == steps.length, "stopped at step " + at[0] + ": " + run.exitMessage);
		check(run.finished && run.exitMessage == null, "did not quit: " + run.exitMessage);
		return run;
	}
	static ClassicVmHost.Shown shown(ClassicVmHost h, String title) { for (ClassicVmHost.Shown w : h.order) if (title.equals(w.title)) return w; return null; }

	/** Open Transport's libraries are there without a network: they start, their own work goes on, nothing opens */
	static void noNetwork(Toolbox68k tb) throws Exception {
		check(tb.openTransport() instanceof OpenTransportOffline, "Open Transport is " + tb.openTransport());
		check(tb.gestaltValue(ResourceFile68k.fourcc("otan")) == 0x33 && tb.gestaltValue(ResourceFile68k.fourcc("mtcp")) == 0x0203, "Gestalt: Open Transport and MacTCP");
		macTcp(tb);
		int err = tb.memory.allocate(4, 4);
		check(tb.openTransport().function("InitOpenTransport").impl.call(new int[4]) == 0, "InitOpenTransport");
		tb.memory.writeLong(err, 0);
		check(tb.openTransport().function("OTOpenEndpoint").impl.call(new int[] {OpenTransportCore.CONFIG_INVALID, 0, 0, err}) == 0 && tb.memory.readLong(err) == -3205, "OTOpenEndpoint: " + tb.memory.readLong(err));
		check(tb.openTransport().function("OTBind").impl.call(new int[3]) == -3201 || tb.openTransport().function("OTBind").impl.call(new int[3]) < 0, "OTBind of no endpoint");
	}
	/** MacTCP's driver on a page: programs make their streams as they start, a connection fails, the stream's buffer comes back */
	private static void macTcp(Toolbox68k tb) throws Exception {
		check(tb.macTcp instanceof MacTcpOffline, "MacTCP is " + tb.macTcp);
		int pb = tb.memory.allocate(128, 4), buffer = tb.memory.allocate(8192, 4);
		int[] codes = {30, 32, 42, 42}, wanted = {0, MacTcpCore.OPEN_FAILED, 0, MacTcpCore.INVALID_STREAM}; // TCPCreate, TCPActiveOpen, TCPRelease, and again
		for (int i = 0; i < codes.length; i++) {
			tb.memory.writeWord(pb + MacTcpCore.CS_CODE, codes[i]); tb.memory.writeLong(pb + MacTcpCore.CS, buffer); tb.memory.writeLong(pb + MacTcpCore.CS + 4, 8192);
			check(tb.macTcp.control(tb.app.cpu, pb, 0x04, false) && (short) tb.memory.readWord(pb + 16) == wanted[i], "MacTCP csCode " + codes[i] + " gave " + (short) tb.memory.readWord(pb + 16));
			check(tb.macTcp.openStreams() == (i < 2 ? 1 : 0), "open streams after csCode " + codes[i] + ": " + tb.macTcp.openStreams());
		}
		check(tb.memory.readLong(pb + MacTcpCore.CS) == buffer, "TCPRelease did not give the buffer back");
		check(AppleTalk68k.Hub.get().alone(), "AppleTalk on a page is not alone on its segment");
	}
	/** Publish & Subscribe's dialogs on the page: a name for the edition, Cancel */
	static void editions(PlayerSim s, Toolbox68k tb, File dir) {
		check(Toolbox68k.PARTS.editionDialogs(tb), "no edition dialogs");
		s.dialogReplies.addFirst(2); s.dialogTexts.addFirst("Report edition 2");
		File f = Toolbox68k.PARTS.editionPublish(tb, dir, "Report edition 1", 0, null);
		check(f != null && f.getName().equals("Report edition 2") && f.getParentFile().equals(dir), "Create Publisher gave " + f + " " + s.dialogs);
		s.dialogReplies.addFirst(1); s.dialogTexts.addFirst("");
		check(Toolbox68k.PARTS.editionPublish(tb, dir, "Report edition 1", 0, null) == null, "Cancel gave an edition");
		s.dialogs.clear(); s.dialogTextsShown.clear();
	}

	static void menus(File dir) throws Exception {
		PlayerSim sim = page();
		final int[] calls = {0};
		sim.dialogReplies.add(2); sim.dialogTexts.add("#336699");
		play(ClassicPlayerAppsTest.write(new File(dir, "MenuApp"), menuApp()), sim, "menus",
			new String[] {"shown, with the size box's lines", "File open, dragged to Other", "Other chosen", "a click left Edit open", "the submenu", "One chosen", "keys in File", "Open chosen by keys", "Escape",
				"pop-up", "Blue chosen", "zoomed out", "zoomed back", "sized", "GetColor", "cursor", "beep", "é", "bar hidden", "a press where the bar was", "quit"},
			(s, h) -> { // the bar has its two titles: press File, hold
				if (shown(h, "Doc") == null || h.menuCount() != 2 || h.titleX(1) == 0) return false;
				ClassicVmHost.Shown w = shown(h, "Doc");
				int r = w.contentLeft + w.imageWidth, b = w.contentTop + w.imageHeight;
				check(w.imageDepth == 32, "the window has " + w.imageDepth + " bits");
				if (ClassicPlayerAppsTest.darkIn(s, r - 15, w.contentTop, r - 14, b) != w.imageHeight) return false; // its update is to come
				check(ClassicPlayerAppsTest.darkIn(s, w.contentLeft, b - 15, r, b - 14) == w.imageWidth, "no line of the horizontal scroll bar");
				noNetwork(app().toolbox);
				editions(s, app().toolbox, dir);
				down(s, 30_000_000L, h.titleX(0) + 8, 10); return true; },
			(s, h) -> {
				if (h.menuTracking().openMenus().isEmpty()) return false;
				check("File".equals(h.menuTracking().openMenus().get(0).title), "another menu opened");
				check(l(HOOKS) > 0, "MBarHook was not called");
				int[] to = h.menuTracking().itemPlace(2);
				move(s, 300_000_000L, to[0], to[1]); up(s, 600_000_000L, to[0], to[1]); return true; },
			(s, h) -> {
				if (l(MENU_CALLS) != 1) return false;
				check(l(MENU_RESULT) == (128 << 16 | 2), "MenuSelect gave " + Integer.toHexString(l(MENU_RESULT)));
				ClassicPlayerAppsTest.click(s, 30_000_000L, h.titleX(1) + 8, 10); return true; },
			(s, h) -> { // let go at once: the menu stays; the pointer on the item with a submenu
				if (h.menuTracking().openMenus().isEmpty() || s.mouseIsDown()) return false;
				int[] to = h.menuTracking().itemPlace(2);
				move(s, 300_000_000L, to[0], to[1]); return true; },
			(s, h) -> {
				if (h.menuTracking().openMenus().size() < 2) return false;
				check(h.menuTracking().openMenus().get(1).id == 130, "another submenu");
				int[] to = h.menuTracking().itemPlace(1);
				move(s, 100_000_000L, to[0], to[1]); ClassicPlayerAppsTest.click(s, 600_000_000L, to[0], to[1]); return true; },
			(s, h) -> {
				if (l(MENU_CALLS) != 2) return false;
				check(l(MENU_RESULT) == (130 << 16 | 1), "the submenu's item gave " + Integer.toHexString(l(MENU_RESULT)));
				ClassicPlayerAppsTest.click(s, 30_000_000L, h.titleX(0) + 8, 10); return true; },
			(s, h) -> { // down, down (Other), up (Open), Return
				if (h.menuTracking().openMenus().isEmpty() || s.mouseIsDown()) return false;
				key(s, 100_000_000L, 40, 0); key(s, 200_000_000L, 40, 0); key(s, 300_000_000L, 38, 0); key(s, 400_000_000L, 13, 13); return true; },
			(s, h) -> {
				if (l(MENU_CALLS) != 3) return false;
				check(l(MENU_RESULT) == (128 << 16 | 1), "the keys gave " + Integer.toHexString(l(MENU_RESULT)));
				ClassicPlayerAppsTest.click(s, 30_000_000L, h.titleX(0) + 8, 10); key(s, 500_000_000L, 27, 0); return true; },
			(s, h) -> {
				if (l(MENU_CALLS) != 4) return false;
				check(l(MENU_RESULT) == 0, "Escape gave " + Integer.toHexString(l(MENU_RESULT)));
				check((l(LAST_CHAR) >>> 16) == 0, "a key of the menu reached the program");
				down(s, 30_000_000L, 120, 158); return true; }, // the content: the pop-up at 100,150 with Green (item 2) there
			(s, h) -> {
				if (h.menuTracking().openMenus().isEmpty()) return false;
				int[] green = h.menuTracking().itemPlace(2), blue = h.menuTracking().itemPlace(3);
				check(Math.abs(green[1] - 158) <= 8, "item 2 is at " + green[1] + ", not at the place asked for");
				move(s, 300_000_000L, blue[0], blue[1]); up(s, 600_000_000L, blue[0], blue[1]); return true; },
			(s, h) -> {
				if (l(POP_RESULT) == 0) return false;
				check((l(POP_RESULT) & 0xffff) == 3, "PopUpMenuSelect gave " + Integer.toHexString(l(POP_RESULT)));
				ClassicVmHost.Shown w = shown(h, "Doc"); // its zoom box: 19..8 from the right end, in the middle of the 18 rows over the content
				ClassicPlayerAppsTest.click(s, 30_000_000L, w.contentLeft + w.imageWidth - 13, w.contentTop - 10); return true; },
			(s, h) -> {
				ClassicVmHost.Shown w = shown(h, "Doc");
				if (w.imageWidth <= 240) return false;
				check(w.imageWidth > W - 40 && w.imageHeight > H - 80, "zoomed to " + w.imageWidth + " x " + w.imageHeight);
				ClassicPlayerAppsTest.click(s, 300_000_000L, w.contentLeft + w.imageWidth - 13, w.contentTop - 10); return true; },
			(s, h) -> {
				ClassicVmHost.Shown w = shown(h, "Doc");
				if (w.imageWidth != 240) return false;
				check(w.imageHeight == 200 && w.contentLeft == 60 && w.contentTop == 80, "zoomed back to " + w.contentLeft + "," + w.contentTop + " " + w.imageWidth + " x " + w.imageHeight);
				int x = 60 + 240 - 7, y = 80 + 200 - 7;
				down(s, 300_000_000L, x, y); move(s, 400_000_000L, x + 20, y + 10); move(s, 500_000_000L, x + 40, y + 30); up(s, 600_000_000L, x + 40, y + 30); return true; },
			(s, h) -> {
				ClassicVmHost.Shown w = shown(h, "Doc");
				if (w.imageWidth == 240) return false;
				check(w.imageWidth == 280 && w.imageHeight == 230, "sized to " + w.imageWidth + " x " + w.imageHeight);
				type(s, 'c'); return true; },
			(s, h) -> {
				if (word(COLOR_OK) == 0) return false;
				check(s.dialogs.size() == 1 && s.dialogs.get(0).startsWith("color: Pick one") && "#ff0000".equals(s.dialogTextsShown.get(0)), "the page was asked " + s.dialogs + " " + s.dialogTextsShown);
				check(l(COLOR) == 0x33336666 && word(COLOR + 4) == 0x9999, "GetColor gave " + Integer.toHexString(l(COLOR)) + " " + Integer.toHexString(word(COLOR + 4)));
				type(s, 'k'); return true; },
			(s, h) -> { // the pointer over its window: the program's cursor with its hot spot
				String last = null; for (String p : s.posts) if (p.startsWith("cursor: ")) last = p;
				if (last == null || !last.contains("url(")) return false;
				check(last.matches("(?s).*\\) 4 3.*"), "the hot spot: " + last.substring(Math.max(0, last.length() - 40)));
				type(s, 'b'); return true; },
			(s, h) -> { if (!s.posts.contains("beep: ")) return false; s.at(30_000_000L, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 0, 0xe9, 0}); return true; },
			(s, h) -> { if (word(LAST_CHAR) != 0x8e) return false; type(s, 'h'); return true; },
			(s, h) -> {
				if (h.barHeight() != 0) return false;
				calls[0] = l(MENU_CALLS);
				ClassicPlayerAppsTest.click(s, 30_000_000L, 12, 10); type(s, 'x'); return true; },
			(s, h) -> {
				if (word(LAST_CHAR) != 'x') return false;
				check(l(MENU_CALLS) == calls[0], "a press where the hidden bar was opened a menu");
				type(s, 'q'); return true; });
		System.out.println("menus, pop-up, zoom, size box, colour, cursor, beep, accented letter, hidden bar ok");
	}

	/** The points that are darker than a light grey (the Toolbox's own frames are dark greys) */
	static int inked(PlayerSim s, int x0, int y0, int x1, int y1) { int n = 0; for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if ((ClassicPlayerAppsTest.rgb(s, x, y) & 255) < 160) n++; return n; }
	static void alerts(File dir) throws Exception {
		File app = ClassicPlayerAppsTest.write(new File(dir, "AlertApp"), alertApp(), new ResourceFile68k.Resource(ResourceFile68k.fourcc("ALRT"), 128, null, 0, alrt()),
			new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"), 128, null, 0, alertItems()));
		play(app, page(), "alert", new String[] {"drawn"},
			(s, h) -> {
				if (h.order.isEmpty() || !h.order.get(h.order.size() - 1).visible) return false;
				ClassicVmHost.Shown w = h.order.get(h.order.size() - 1);
				WindowManager68k.Window content = app().toolbox.windows.window(w.record); // inside the modal dialog's frame, which the Window Manager draws
				int x = content.left, y = content.top;
				if (inked(s, x + 200, y + 79, x + 270, y + 101) < 140) return false;
				check(w.imageDepth == 32, "the alert has " + w.imageDepth + " bits");
				check(inked(s, x + 215, y + 74, x + 255, y + 78) >= 80, "no ring round OK");
				check(ClassicPlayerAppsTest.darkIn(s, x + 77, y + 26, x + 263, y + 29) >= 180, "no frame round the field");
				check(inked(s, x + 20, y + 10, x + 52, y + 42) > 200, "no icon");
				check(x > w.contentLeft && inked(s, x, y, x + content.width, y + 3) == 0, "a second frame inside the first");
				ClassicPlayerAppsTest.click(s, 30_000_000L, x + 235, y + 90); return true; });
		System.out.println("an alert at 32 bits: ring, icon, field, one frame ok");
	}

	static void launches(File dir) throws Exception {
		File launcher = ClassicPlayerAppsTest.write(new File(dir, "LaunchApp"), launchApp());
		ClassicPlayerAppsTest.write(new File(dir, "Second"), ClassicPlayerAppsTest.twoWindows());
		final MacApp68k[] first = {null};
		Step closeBeta = (s, h) -> { ClassicVmHost.Shown w = shown(h, "Beta"); if (w == null) return false; ClassicPlayerAppsTest.click(s, 300_000_000L, w.contentLeft + 13, w.contentTop - 10); return true; };
		Step closeAlpha = (s, h) -> { ClassicVmHost.Shown w = shown(h, "Alpha"); if (w == null || shown(h, "Beta") != null) return false; ClassicPlayerAppsTest.click(s, 300_000_000L, w.contentLeft + 13, w.contentTop - 10); return true; };
		// beside it: Second runs inside the launcher's call; then the launcher's window again, and Launch said noErr
		play(launcher, page(), "launchContinue", new String[] {"the launcher", "Second: Beta", "Second: Alpha", "the launcher again"},
			(s, h) -> { if (shown(h, "Launcher") == null) return false; first[0] = app(); type(s, 'n'); return true; },
			closeBeta, closeAlpha,
			(s, h) -> {
				if (shown(h, "Launcher") == null || word(LAUNCHED) == 0) return false;
				check(app() == first[0], "another program is active");
				check((l(LAUNCHED) & 0xffff) == 0, "Launch said " + (short) l(LAUNCHED));
				type(s, 'q'); return true; });
		// in its place: the launcher has ended, and the run ends with the second program
		MacApp68k last = play(launcher, page(), "the old Launch", new String[] {"the launcher", "Second: Beta", "Second: Alpha"},
			(s, h) -> { if (shown(h, "Launcher") == null) return false; first[0] = app(); type(s, 'o'); return true; },
			closeBeta, closeAlpha);
		check(first[0].finished && last != first[0] && "Second".equals(last.name), "the run ended with " + last.name);
		System.out.println("_Launch: beside the launcher, in its place ok");
	}

	static void compact(File dir) throws Exception {
		ResourceFile68k rf = new ResourceFile68k(new File(dir, "CompactApp"));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 0, null, 0, App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 1, "Main", 0, compactApp()));
		rf.write();
		PlayerSim sim = page();
		play(new File(dir, "CompactApp"), sim, "compact", new String[] {"its rows"},
			(s, h) -> {
				if (ClassicPlayerAppsTest.darkIn(s, 0, 100, 32, 150) < 1600) return false;
				check(s.image.getWidth() == 512 && s.image.getHeight() == 342, "the screen is " + s.image.getWidth() + " x " + s.image.getHeight());
				check(ClassicPlayerAppsTest.darkIn(s, 33, 101, 200, 149) == 0, "the rows are not 64 bytes apart");
				ClassicPlayerAppsTest.click(s, 30_000_000L, 300, 200); return true; });
		// told the page's screen is right for it too: the property of the manifest's reader
		System.setProperty("hz.classic.compact", "false");
		try {
			PlayerSim wide = page();
			play(new File(dir, "CompactApp"), wide, "compact off", new String[] {"its screen"},
				(s, h) -> { check(s.image.getWidth() == W && s.image.getHeight() == H, "the screen is " + s.image.getWidth()); ClassicPlayerAppsTest.click(s, 100_000_000L, 300, 200); return true; });
		} finally { System.clearProperty("hz.classic.compact"); }
		System.out.println("a compact Mac's program: 512 x 342 at 1 bit ok");
	}

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		File dir = Files.createTempDirectory("hzclassicui").toFile();
		Thread watchdog = new Thread(() -> { try { Thread.sleep(120_000); } catch (InterruptedException e) { return; } System.err.println("ClassicPlayerUiTest: timed out at " + where); System.exit(1); });
		watchdog.setDaemon(true); watchdog.start();
		menus(dir);
		alerts(dir);
		launches(dir);
		compact(dir);
		System.out.println("ClassicPlayerUiTest passed");
	}
}
