import java.io.File;
import java.nio.file.Files;

/**
 * The Web export of a classic application, step 2: programs beyond HelloApp run alone by the player (ClassicPlayer, the
 * browser's parts of the 68K VM: -Dhz.portable68k=true) with PlayerSim as the page.
 * - two windows: the one made last is in front; a click in the one behind brings it to the front (SelectWindow) on the screen
 *   too; a window dragged by its title bar moves for the program (the Window Manager's place) and on the screen; a close box
 *   closes that window only (TrackGoAway + DisposeWindow), the program quits with its last window
 * - App68kDialogTest's dialog (GetNewDialog + ModalDialog): it shows, the check box and the edit text take a click and a key,
 *   OK ends the program
 * - App68kDirectScreenTest's program: its direct writes under the window show on the player's screen (adopted into the
 *   window's buffer, ScreenWrites68k), with the hole QuickDraw erased afterwards
 * - a program that never waits: a synchronous SndPlay is heard (the page gets the mix), then it writes the screen memory
 *   itself outside any window and loops on Button(): the screen shows its writes and a click ends it (the CPU's scheduler poll
 *   gives it its input and frames)
 */
public class ClassicPlayerAppsTest {
	static final int W = 640, H = 480;

	static int rgb(PlayerSim s, int x, int y) { return s.image.getRGB(x, y) & 0xffffff; }
	static boolean dark(int rgb) { return ((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255) < 200; }
	/** Dark pixels in the rectangle (x0,y0)-(x1,y1) of the screen */
	static int darkIn(PlayerSim s, int x0, int y0, int x1, int y1) { int n = 0; for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if (dark(rgb(s, x, y))) n++; return n; }
	static boolean trace = Boolean.getBoolean("hz.classictest.trace");
	static void click(PlayerSim s, long at, int x, int y) {
		s.at(at, new int[] {PlayerHost.DOWN, x, y, 0, 0, 0, 0});
		s.at(at + 40_000_000L, new int[] {PlayerHost.UP, x, y, 0, 0, 0, 0});
	}
	static File write(File file, byte[] code1, ResourceFile68k.Resource... more) throws Exception {
		ResourceFile68k rf = new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 0, null, 0, App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 1, "Main", 0, code1));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"), -1, null, 0, new byte[] {0x58, 0, 0, 4, 0, 0, 0, 4, 0, 0}));
		for (ResourceFile68k.Resource r : more) rf.add(r);
		rf.write();
		return file;
	}
	static void init(Mini68kAssembler a) {
		a.w(0x486d, 0xfffc, 0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe, 0xa912, 0xa930, 0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7, 0xa97b, 0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
	}

	/** Two document windows with close boxes: A (-176(A5)) at 40,40-240,200, B (-180(A5)) in front at 140,100-340,260 */
	static byte[] twoWindows() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x0000, 0x0001);
		init(a);
		for (String[] win : new String[][] {{"boundsA", "titleA", "ff50"}, {"boundsB", "titleB", "ff4c"}}) {
			a.w(0x598f, 0x42a7); a.peaPc(win[0]); a.peaPc(win[1]);
			a.w(0x3f3c, 0x0100, 0x3f3c, 0x0000, 0x2f3c, 0xffff, 0xffff, 0x3f3c, 0x0100, 0x42a7, 0xa913); // NewWindow(visible, documentProc, in front, goAway)
			a.w(0x2b5f, Integer.parseInt(win[2], 16));                                                   // MOVE.L (SP)+,win(A5)
		}
		a.label("loop");
		a.w(0x558f, 0x3f3c, 0xffff, 0x486d, 0xff60, 0x2f3c, 0x0000, 0x000a, 0x42a7, 0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f); a.branch(0x67, "loop");
		a.w(0x302d, 0xff60);
		a.w(0x0c40, 0x0006); a.branch(0x67, "update");
		a.w(0x0c40, 0x0001); a.branch(0x67, "mouse");
		a.branch(0x60, "loop");
		a.label("update");
		a.w(0x2f2d, 0xff62, 0xa922);             // BeginUpdate(message)
		a.w(0x2f2d, 0xff62, 0xa873);             // SetPort(message)
		a.w(0x3f3c, 0x000a, 0x3f3c, 0x0014, 0xa893); // MoveTo(10,20)
		a.peaPc("text"); a.w(0xa884);            // DrawString
		a.w(0x2f2d, 0xff62, 0xa923);             // EndUpdate
		a.branch(0x60, "loop");
		a.label("mouse");
		a.w(0x558f, 0x2f2d, 0xff6a, 0x486d, 0xff58, 0xa92c, 0x301f); // FindWindow(where,&which) -> D0
		a.w(0x0c40, 0x0003); a.branch(0x67, "content");
		a.w(0x0c40, 0x0006); a.branch(0x67, "goaway");
		a.branch(0x60, "loop");
		a.label("content");
		a.w(0x598f, 0xa924, 0x201f, 0xb0ad, 0xff58); a.branch(0x67, "loop"); // FrontWindow == which: nothing to do
		a.w(0x2f2d, 0xff58, 0xa91f);             // SelectWindow(which)
		a.branch(0x60, "loop");
		a.label("goaway");
		a.w(0x558f, 0x2f2d, 0xff58, 0x2f2d, 0xff6a, 0xa91e, 0x4a5f); a.branch(0x67, "loop"); // TrackGoAway(which,where)
		a.w(0x2f2d, 0xff58, 0xa914);             // DisposeWindow(which)
		a.w(0x598f, 0xa924, 0x4a9f); a.branch(0x66, "loop"); // a window left: go on
		a.w(0xa9f4);                             // ExitToShell
		a.label("boundsA"); a.w(40, 40, 200, 240);
		a.label("boundsB"); a.w(100, 140, 260, 340);
		a.label("titleA"); a.pstr("Alpha");
		a.label("titleB"); a.pstr("Beta");
		a.label("text"); a.pstr("Window text");
		return a.assemble();
	}

	/** SndPlay(nil, 'snd ' 129, false), then black written straight into the screen memory at 60,60 (100x50, no window), then
	 *  Button() in a loop until a click: ExitToShell */
	static byte[] busy() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x0000, 0x0001);
		init(a);
		a.w(0x598f, 0x2f3c, 0x736e, 0x6420, 0x3f3c, 129, 0xa9a0, 0x245f); // GetResource('snd ',129) -> A2
		a.w(0x554f, 0x42a7, 0x2f0a, 0x4267, 0xa805, 0x301f);              // SndPlay(nil, A2, false)
		a.w(0x42a7, 0xaa2a, 0x205f, 0x2050);     // GetMainDevice: its PixMap
		a.w(0x2068, 0x0016, 0x2050, 0x2250);     // MOVEA.L gdPMap(A0),A0; (A0),A0; baseAddr -> A1
		a.w(0x3228, 0x0004, 0x0241, 0x3fff);     // rowBytes -> D1
		a.w(0x3428, 0x0020, 0xe64a);             // bytes per pixel -> D2
		a.w(0x303c, 0x003b); a.label("rows"); a.w(0xd2c1); a.dbra(0, "rows");
		a.w(0x303c, 0x003b); a.label("cols"); a.w(0xd2c2); a.dbra(0, "cols");
		a.w(0x3a02, 0xcafc, 0x0064, 0x363c, 0x0031);
		a.label("row"); a.w(0x2449, 0x3805, 0x5344);
		a.label("byte"); a.w(0x50da); a.dbra(4, "byte"); // ST (A2)+: $FF, black on the 8-bit screen these programs get (no Gestalt)
		a.w(0xd2c1); a.dbra(3, "row");
		a.label("spin");
		a.w(0x554f, 0xa974, 0x4a1f); a.branch(0x67, "spin"); // Button() until it is down
		a.w(0xa9f4);
		return a.assemble();
	}

	interface Check { void at(PlayerSim s, ClassicPlayer p) throws Exception; }
	/** Runs the program with the page sim; onFrame is called with each frame until it returns true (then not again) */
	static MacApp68k run(File app, PlayerSim sim, java.util.function.Predicate<PlayerSim> onFrame) throws Exception {
		ClassicPlayer p = ClassicPlayer.setUp(sim, "en", W, H);
		final boolean[] done = new boolean[1];
		sim.onPresent = s -> { if (!done[0] && onFrame.test(s)) done[0] = true; };
		MacApp68k run = p.run(app);
		ClassicPlayer.current = null;
		return run;
	}

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		File dir = Files.createTempDirectory("hzclassic2").toFile();
		// a program left waiting by a failed check never returns: the watchdog ends the test
		Thread watchdog = new Thread(() -> { try { Thread.sleep(120_000); } catch (InterruptedException e) { return; } System.err.println("ClassicPlayerAppsTest: timed out at " + where); System.exit(1); });
		watchdog.setDaemon(true); watchdog.start();

		// ---- two windows
		{
			File app = write(new File(dir, "TwoWindows"), twoWindows());
			PlayerSim sim = new PlayerSim();
			final int[] stage = {0};
			final String[] fail = {null};
			MacApp68k run = run(app, sim, s -> {
				ClassicVmHost h = hostOf();
				if (h == null || h.order.isEmpty()) return false;
				ClassicVmHost.Shown front = h.order.get(h.order.size() - 1), beta = null;
				for (ClassicVmHost.Shown w : h.order) if ("Beta".equals(w.title)) beta = w;
				if (trace) System.err.println("stage " + stage[0] + " front " + front.title + " windows " + h.order.size() + " text " + darkIn(s, 148, 106, 230, 124) + (beta == null ? "" : " beta " + beta.contentLeft + "," + beta.contentTop));
				where = "two windows, stage " + stage[0];
				switch (stage[0]) {
					case 0: // both drawn, Beta in front: its text over Alpha's content where they overlap
						if (h.order.size() < 2 || !"Beta".equals(front.title) || darkIn(s, 148, 106, 230, 124) < 20) return false;
						stage[0] = 1;
						click(s, 30_000_000L, 60, 60); // in Alpha's content (not under Beta)
						return false;
					case 1: // Alpha in front now, on the screen too: its content white where Beta's text was
						if (!"Alpha".equals(front.title) || darkIn(s, 148, 106, 230, 124) > 0) return false;
						stage[0] = 2;
						// Beta's title bar (its content's top is 100: the bar 81..99), dragged 60 right and 50 down
						s.at(30_000_000L, new int[] {PlayerHost.DOWN, 300, 90, 0, 0, 0, 0});
						for (int i = 1; i <= 5; i++) s.at(30_000_000L + i * 20_000_000L, new int[] {PlayerHost.MOVE, 300 + 12 * i, 90 + 10 * i, 0, 0, 0, 0});
						s.at(160_000_000L, new int[] {PlayerHost.UP, 360, 140, 0, 0, 0, 0});
						return false;
					case 2: // Beta on the screen where it was dragged; then Alpha's close box (Alpha at 40,40: its bar 21..39, the box 48..59 x 25..36)
						if (beta == null || beta.contentLeft != 200 || beta.contentTop != 150) return false;
						stage[0] = 3;
						click(s, 300_000_000L, 53, 30);
						return false;
					case 3: { // Alpha closed, Beta left where the program's Window Manager has it too: its close box ends the program
						if (h.order.size() != 1 || beta == null) return false;
						WindowManager68k.Window wm = MacApp68k.activeApplication.toolbox.windows.window(beta.record);
						if (wm == null || wm.left != 200 || wm.top != 150) fail[0] = "the Window Manager has Beta at " + (wm == null ? "-" : wm.left + "," + wm.top);
						stage[0] = 4;
						click(s, 30_000_000L, 213, 140);
						return true;
					}
					default: return true;
				}
			});
			if (fail[0] != null) throw new AssertionError("two windows: " + fail[0]);
			if (stage[0] < 4) throw new AssertionError("two windows: stopped at stage " + stage[0] + " (" + run.exitMessage + ")");
			if (!run.finished || run.exitMessage != null) throw new AssertionError("two windows: did not quit with its last window: " + run.exitMessage);
			System.out.println("two windows: front/back, drag, close boxes ok; " + run.cpu.instructions + " instructions");
		}
		// ---- a modal dialog (App68kDialogTest's: DLOG 128 at 100,100-400,260, dBoxProc)
		{
			File app = App68kDialogTest.build(new File(dir, "DialogApp"));
			PlayerSim sim = new PlayerSim();
			final int[] stage = {0};
			final String[] text = {null};
			MacApp68k run = run(app, sim, s -> {
				ClassicVmHost h = hostOf();
				where = "dialog, stage " + stage[0];
				if (h == null || h.order.isEmpty()) return false;
				MacApp68k p = MacApp68k.activeApplication;
				int record = h.order.get(h.order.size() - 1).record;
				switch (stage[0]) {
					case 0: // the dialog with its OK button (item 1 at 200,120-260,140 local) and its text
						if (darkIn(s, 300, 220, 360, 240) < 40 || darkIn(s, 120, 150, 200, 170) < 20) return false;
						stage[0] = 1;
						click(s, 30_000_000L, 130, 130); // the check box
						s.at(150_000_000L, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 88, 'x', 0});
						s.at(170_000_000L, new int[] {PlayerHost.KEY_UP, 0, 0, 0, 88, 'x', 0});
						return false;
					case 1: {
						DialogManager68k.Item edit = p.toolbox.dialogs.item(record, 4);
						try { text[0] = new String(p.toolbox.textEdit.text(edit.teHandle), "ISO-8859-1"); } catch (Exception e) { return false; }
						if (!text[0].endsWith("x")) return false;
						stage[0] = 2;
						click(s, 30_000_000L, 330, 230); // OK
						return true;
					}
					default: return true;
				}
			});
			if (stage[0] < 2) throw new AssertionError("dialog: stopped at stage " + stage[0] + " (" + run.exitMessage + ")");
			if (!run.finished || run.exitMessage != null) throw new AssertionError("dialog: OK did not end it: " + run.exitMessage);
			System.out.println("dialog: shown, typed '" + text[0] + "', OK ended it");
		}

		// ---- direct screen writes under a window (App68kDirectScreenTest's program: a plainDBox at 60,60-360,260)
		{
			File app = write(new File(dir, "DirectScreenApp"), blackWrites(App68kDirectScreenTest.code1()));
			PlayerSim sim = new PlayerSim();
			final java.awt.image.BufferedImage[] shot = {null};
			MacApp68k run = run(app, sim, s -> {
				where = "direct screen";
				// black written into the device under the window's top-left 100x50, the hole erased through QuickDraw after it
				if (darkIn(s, 62, 62, 158, 108) < 3000 || dark(rgb(s, 80, 80))) return false;
				shot[0] = s.image;
				MacApp68k.activeApplication.kill(); // (it waits for ever)
				return true;
			});
			if (shot[0] == null) throw new AssertionError("direct screen: the writes under the window never showed: " + run.exitMessage);
			if (dark(rgb(sim, 200, 200))) throw new AssertionError("direct screen: pixels outside the written area changed");
			System.out.println("direct screen: writes under the window shown, QuickDraw's hole over them");
		}

		// ---- a program that never waits: SndPlay, the screen memory written outside any window, Button() until a click
		{
			File app = write(new File(dir, "BusyApp"), busy(),
				new ResourceFile68k.Resource(ResourceFile68k.fourcc("snd "), 129, "Square", 0, snd(11025, 60, 2205)));
			PlayerSim sim = new PlayerSim();
			sim.nanosPerLook = 1_000_000L; // (the sim's clock moves on while the program runs without waiting)
			final boolean[] clicked = {false};
			MacApp68k run = run(app, sim, s -> {
				where = "busy, frames " + s.frames + " audio " + s.audioFrames;
				if (darkIn(s, 62, 62, 158, 108) < 4000) return false;
				clicked[0] = true;
				click(s, 30_000_000L, 400, 400);
				return true;
			});
			if (!clicked[0]) throw new AssertionError("busy: the screen writes never showed: " + run.exitMessage);
			if (!run.finished || run.exitMessage != null) throw new AssertionError("busy: the click did not end it: " + run.exitMessage);
			if (sim.audioFrames < 2205 || sim.audioPeak < 1000) throw new AssertionError("busy: SndPlay was not heard: " + sim.audioFrames + " frames, peak " + sim.audioPeak);
			System.out.println("busy: SndPlay heard (" + sim.audioFrames + " frames, peak " + sim.audioPeak + "), screen writes shown, Button() got the click");
		}
		System.out.println("ClassicPlayerAppsTest passed");
	}
	/** A sampled 'snd ' (format 2, 8-bit, square wave): CorePlayerTest's */
	static byte[] snd(int rate, int baseNote, int frames) {
		java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(14 + 22 + frames);
		b.putShort((short) 2).putShort((short) 0).putShort((short) 1).putShort((short) 0x8051).putShort((short) 0).putInt(14);
		b.putInt(0).putInt(frames).putInt(rate << 16).putInt(0).putInt(0).put((byte) 0).put((byte) baseNote);
		for (int i = 0; i < frames; i++) b.put((byte) ((i / 25) % 2 == 0 ? 0xC0 : 0x40));
		return b.array();
	}
	/** The program's CLR.B (A2)+ writes made ST (A2)+: $FF, black on the 8-bit screen a program without Gestalt gets (zero is white there) */
	static byte[] blackWrites(byte[] code) {
		int n = 0;
		for (int i = 0; i + 1 < code.length; i += 2) if ((code[i] & 0xff) == 0x42 && (code[i + 1] & 0xff) == 0x1a) { code[i] = 0x50; code[i + 1] = (byte) 0xda; n++; }
		if (n != 1) throw new AssertionError("expected one CLR.B (A2)+ in the program, found " + n);
		return code;
	}
	static volatile String where = "start";
	static ClassicVmHost hostOf() { ClassicPlayer p = ClassicPlayer.current; return p == null ? null : p.vm(); }
}
