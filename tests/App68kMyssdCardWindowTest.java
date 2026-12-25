import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/**
 * The card window as externals of XCMDs_myssd (Oct 21 2026) need it: a window of the external in front of the card clips the card
 * port (Best of HC Externals' Progress dialog showed the next card's text, xWindowFrame's black PaintRect blackened the card for
 * good), drawing on the card window shows while the screen is locked (ANIMATE's intro runs from openCard under the closeCard's
 * lock screen) and goes at the unlock, a gamma table set through the video driver dims the card window (Fade) and is in force
 * for the next VM too, an icon of a stack put in use after the card was built shows when the button paints (Content Selector's
 * Home button after go stack), and a hilited transparent button draws its name in the inverse colour, not in XOR (CD Editor's
 * "Time Remaining:"). The externals are assembled here; runs the test stack copy in a scratch folder and needs a screen.
 */
public class App68kMyssdCardWindowTest {
	static int failures = 0;
	static void check(boolean ok, String name){ if(!ok){ failures++; System.out.println("FAIL: "+name); } }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzmyssdcard");
		Path main = dir.resolve("Card.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), main);
		new Thread(() -> { try{ PCARD.main(new String[]{main.toString()}); }catch(Exception e){ e.printStackTrace(); } }).start();
		long t0 = System.currentTimeMillis();
		while(PCARD.pc==null || PCARD.pc.stack==null || PCARD.pc.stack.curCard==null || !TTalk.idle){
			Thread.sleep(200);
			if(System.currentTimeMillis()-t0>60000){ System.out.println("FAIL: boot timeout"); System.exit(1); }
		}
		Thread.sleep(1000);
		File d = dir.toFile();
		Check[] checks = {() -> frontWindowClipsTheCard(d), () -> cardActivatedInFront(d), () -> drawingShowsWhileLocked(d), () -> gammaDimsTheCard(d),
			() -> iconFromAStackPutInUseLater(d), App68kMyssdCardWindowTest::hilitedTransparentName};
		for(Check c : checks){
			try{ c.run(); }catch(Throwable t){ t.printStackTrace(); failures++; }
		}
		if(failures==0) System.out.println("App68kMyssdCardWindowTest passed");
		else System.out.println(failures+" card window test(s) failed.");
		System.exit(failures==0 ? 0 : 1);
	}

	interface Check { void run() throws Exception; }

	// ------------------------------------------------------------------ windows in front of the card

	/** NewWindow over card points (10..70, 10..50), SetPort back to the card window, then PaintRect red over the whole card: on a Mac
	 *  the window clips the card port (its visRgn), unless it was made behind the card (behind = 0). */
	static void frontWindowClipsTheCard(File dir) throws Exception {
		for(int behind : new int[]{-1, 0}){
			CardWindow68k.cardRedrawn();
			run(dir, "Front"+(behind==-1 ? "A" : "B"), paintCard(true, behind));
			BufferedImage drawn = CardWindow68k.overlay;
			check(drawn!=null && alpha(drawn, 100, 100)!=0, "PaintRect through the card port draws on the card (behind "+behind+")");
			if(behind==-1) check(drawn!=null && alpha(drawn, 40, 30)==0, "a window in front of the card keeps the card's drawing off it");
			else check(drawn!=null && alpha(drawn, 40, 30)!=0, "a window made behind the card does not clip it");
			Xcmd68k.stackClosing(null); // the VM with its window ends
		}
		CardWindow68k.cardRedrawn();
		SwingUtilities.invokeAndWait(() -> PCARD.pc.mainPane.repaint());
	}

	/** The user clicks the card window over an external's document window (Dartmouth's ListWindow, CalendarPallete): the window is
	 *  behind the card and no longer clips the card port; activated (clicked) again, it is in front and clips it again. */
	static void cardActivatedInFront(File dir) throws Exception {
		CardWindow68k.cardRedrawn();
		try{
			run(dir, "KeepWin", keepWindow());
			java.util.List<Xcmd68k.Session> sessions = Xcmd68k.sessions();
			check(sessions.size()==1, "the external's VM lives on with its window: "+sessions.size());
			if(sessions.size()!=1) return;
			Toolbox68k tb = sessions.get(0).macApi.application();
			MacAppHost host = MacAppHost.of(tb);
			int record = tb.windows.order.isEmpty() ? 0 : tb.windows.order.get(0).record;
			check(record!=0 && !host.behindHyperCard(record), "the new window is in front of the card");
			run(dir, "PaintA", paintCard(false, 0));
			check(CardWindow68k.overlay!=null && alpha(CardWindow68k.overlay, 40, 30)==0, "in front, it clips the card port");
			// the card window becomes the active window (the user clicks it): the window is behind the card now
			SwingUtilities.invokeAndWait(() -> PCARD.pc.dispatchEvent(new java.awt.event.WindowEvent(PCARD.pc, java.awt.event.WindowEvent.WINDOW_ACTIVATED)));
			check(host.behindHyperCard(record), "activating the card window puts the overlapping window behind it");
			CardWindow68k.cardRedrawn();
			run(dir, "PaintB", paintCard(false, 0));
			check(CardWindow68k.overlay!=null && alpha(CardWindow68k.overlay, 40, 30)!=0, "behind the card, it does not clip the card port");
			// the window is activated again (clicked): in front once more
			SwingUtilities.invokeAndWait(() -> host.activateHost(host.window(record)));
			check(!host.behindHyperCard(record), "activated, the window is in front of the card again");
			CardWindow68k.cardRedrawn();
			run(dir, "PaintC", paintCard(false, 0));
			check(CardWindow68k.overlay!=null && alpha(CardWindow68k.overlay, 40, 30)==0, "in front again, it clips the card port again");
		}finally{
			Xcmd68k.stackClosing(null);
			CardWindow68k.cardRedrawn();
			SwingUtilities.invokeAndWait(() -> PCARD.pc.mainPane.repaint());
		}
	}

	// ------------------------------------------------------------------ lock screen

	/** lock screen freezes HyperCard's card, not an external's drawing on the window; unlock screen copies the card back over it. */
	static void drawingShowsWhileLocked(File dir) throws Exception {
		int before = panelPixel();
		SwingUtilities.invokeAndWait(() -> { VEffect.setOldOff(); HZ.lockedScreen = true; }); // lock screen with its picture
		check(VEffect.oldoff!=null, "the locked screen's picture");
		try{
			run(dir, "Locked", paintCard(false, 0));
			check(CardWindow68k.overlay!=null, "the external drew on the card while the screen is locked");
			check((panelPixel()&0xffffff)==0xff0000, "the drawing shows over the locked card: "+Integer.toHexString(panelPixel()));
		}finally{
			Xcmd68k.stackClosing(null);
			VEffect.visualEffect(0, 0, 3);
			SwingUtilities.invokeAndWait(() -> {});
		}
		check(!HZ.lockedScreen, "unlocked");
		check(CardWindow68k.overlay==null, "unlock screen puts HyperCard's card back over the drawing");
		check(panelPixel()==before, "the card is as before: "+Integer.toHexString(panelPixel())+" / "+Integer.toHexString(before));
	}

	// ------------------------------------------------------------------ gamma

	/** cscSetGamma with an all-zero table darkens the card window; a new VM's driver gives that table back (cscGetGamma); a linear one restores. */
	static void gammaDimsTheCard(File dir) throws Exception {
		int before = panelPixel();
		try{
			run(dir, "GammaBlack", setGamma(false));
			int[] gamma = CardWindow68k.gamma;
			check(gamma!=null && gamma[128]==0 && gamma[256+200]==0, "the card window takes the driver's gamma table");
			check((panelPixel()&0xffffff)==0, "the card window is dark: "+Integer.toHexString(panelPixel()));
			Xcmd68k.stackClosing(null);
			check("0".equals(run(dir, "GammaRead", readGamma())), "a new VM's driver has the dark table");
			Xcmd68k.stackClosing(null);
			run(dir, "GammaLinear", setGamma(true));
			check(CardWindow68k.gamma==null, "a linear table restores the card window");
			check(panelPixel()==before, "the card shows as before: "+Integer.toHexString(panelPixel()));
		}finally{
			Xcmd68k.stackClosing(null);
			CardWindow68k.gamma = null;
		}
	}

	// ------------------------------------------------------------------ icons of stacks in use

	/** go stack builds the first card before the stacks in use are handed over: an icon found only in one of them shows once the button paints. */
	static void iconFromAStackPutInUseLater(File dir) throws Exception {
		OButton button = null;
		for(OButton b : PCARD.pc.stack.curCard.btnList) if(b.btn!=null && b.getVisible() && b.icon==0){ button = b; break; }
		check(button!=null, "a visible button without an icon");
		if(button==null) return;
		final OButton b = button;
		OStack library = App68kRinaldiXcmdTest.stackIn(new File(dir, "Library"), "Library");
		byte[] icon = new byte[128]; // ICON: 32x32 pixels, all black
		java.util.Arrays.fill(icon, (byte)0xff);
		Files.write(new File(library.file.getParentFile(), "ICON_24242.data").toPath(), icon);
		library.rsrc.addResource(24242, "ICON", "lib", "ICON_24242.data");
		try{
			b.setIcon(24242);
			SwingUtilities.invokeAndWait(() -> {});
			check(b.btn.getIcon()==null, "the icon is nowhere yet");
			PCARD.pc.stack.usingStacks.add(0, library);
			SwingUtilities.invokeAndWait(() -> {
				BufferedImage image = new BufferedImage(PCARD.pc.mainPane.getWidth(), PCARD.pc.mainPane.getHeight(), BufferedImage.TYPE_INT_RGB);
				Graphics2D g = image.createGraphics();
				try{ PCARD.pc.mainPane.paint(g); }finally{ g.dispose(); }
			});
			check(b.btn.getIcon()!=null, "the button shows the icon of the stack put in use");
		}finally{
			PCARD.pc.stack.usingStacks.remove(library);
			b.setIcon(0);
			SwingUtilities.invokeAndWait(() -> {});
		}
	}

	// ------------------------------------------------------------------ hilited transparent buttons

	/** HyperCard draws a transparent button's name and inverts the rectangle: hilited, the button is the exact inverse of itself
	 *  unhilited. Drawn in XOR mode, a bold name (QuickDraw's smear: drawn twice) cancelled out into hollow letters. */
	static void hilitedTransparentName() throws Exception {
		String btn = "cd btn \"Compare\"";
		NavigationTest.run("set the style of "+btn+" to transparent\nset the autoHilite of "+btn+" to false\nset the textFont of "+btn+" to \"Chicago\"\n"
			+"set the textStyle of "+btn+" to bold\nset the textSize of "+btn+" to 12\nset the hilite of "+btn+" to false\nset the name of "+btn+" to \"MWM Time\"");
		btn = "cd btn \"MWM Time\"";
		NavigationTest.waitIdle();
		OButton b = null;
		for(OButton o : PCARD.pc.stack.curCard.btnList) if("MWM Time".equals(o.name)) b = o;
		check(b!=null && b.btn!=null, "the button");
		if(b==null || b.btn==null) return;
		java.awt.Rectangle r = b.btn.getBounds();
		BufferedImage plain = panel();
		NavigationTest.run("set the hilite of "+btn+" to true");
		NavigationTest.waitIdle();
		BufferedImage hilited = panel();
		int differ = 0, inked = 0, n = 0;
		for(int y=r.y; y<r.y+r.height; y++) for(int x=r.x; x<r.x+r.width; x++){
			int p = luminance(plain.getRGB(x, y)), h = luminance(hilited.getRGB(x, y));
			n++;
			if(p<128) inked++;
			if(Math.abs((255-p)-h)>96) differ++;
		}
		check(inked>0 && inked<n, "the button's name is drawn: "+inked+" of "+n);
		check(differ*100<n, "hilited, the button is the inverse of itself: "+differ+" of "+n+" pixels differ");
		NavigationTest.run("set the hilite of "+btn+" to false");
		NavigationTest.waitIdle();
	}

	// ------------------------------------------------------------------ externals

	/** GetPort; optionally a plainDBox window over card points h 10..70, v 10..50 (made {@code behind}) and SetPort back; then
	 *  RGBForeColor red and PaintRect over everything. */
	static byte[] paintCard(boolean window, int behind){
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.peaPc("saved"); a.w(0xa874);                       // GetPort(&saved)
		if(window){
			a.peaPc("pt"); a.w(0xa870);                      // LocalToGlobal(&pt): the card's (10,10) on the screen
			a.leaPc("pt", 0); a.leaPc("wrect", 1);
			a.w(0x3010, 0x3280);                             // top
			a.w(0x0640, 40, 0x3340, 4);                      // bottom = top+40
			a.w(0x3028, 2, 0x3340, 2);                       // left
			a.w(0x0640, 60, 0x3340, 6);                      // right = left+60
			a.w(0x42a7, 0x42a7); a.peaPc("wrect"); a.peaPc("title");
			a.w(0x3f3c, 0x0100, 0x3f3c, 2); a.w(0x2f3c).l(behind); a.w(0x4267, 0x42a7, 0xa913, 0x588f); // NewWindow, visible, plainDBox
			a.leaPc("saved", 0); a.w(0x2f10, 0xa873);        // SetPort(saved)
		}
		a.peaPc("red"); a.w(0xaa14);                         // RGBForeColor
		a.peaPc("all"); a.w(0xa8a2);                         // PaintRect
		a.w(0x4e75);
		a.label("saved"); a.l(0);
		a.label("pt"); a.w(10, 10);
		a.label("wrect"); a.w(0, 0, 0, 0);
		a.label("all"); a.w(0, 0, 2000, 2000);
		a.label("red"); a.w(0xffff, 0, 0);
		a.label("title"); a.pstr("W");
		return a.assemble();
	}

	/** A plainDBox window over card points h 10..70, v 10..50, left open (the VM lives on for it). */
	static byte[] keepWindow(){
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.peaPc("pt"); a.w(0xa870);
		a.leaPc("pt", 0); a.leaPc("wrect", 1);
		a.w(0x3010, 0x3280, 0x0640, 40, 0x3340, 4, 0x3028, 2, 0x3340, 2, 0x0640, 60, 0x3340, 6);
		a.w(0x42a7, 0x42a7); a.peaPc("wrect"); a.peaPc("title");
		a.w(0x3f3c, 0x0100, 0x3f3c, 2, 0x2f3c, 0xffff, 0xffff, 0x4267, 0x42a7, 0xa913, 0x588f);
		a.w(0x4e75);
		a.label("pt"); a.w(10, 10);
		a.label("wrect"); a.w(0, 0, 0, 0);
		a.label("title"); a.pstr("W");
		return a.assemble();
	}

	/** _Control on the screen's video driver (refNum -33), cscSetGamma: one 8-bit channel of 256 entries, zeros or linear. */
	static byte[] setGamma(boolean linear){
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.leaPc("pb", 0);
		a.w(0x317c, 0xffdf, 24, 0x317c, 4, 26);              // ioCRefNum -33, csCode 4
		a.leaPc("rec", 1); a.w(0x2149, 28);                  // csParam: the VDGammaRecord
		a.leaPc("gtab", 2); a.w(0x228a);                     // csGTable
		a.w(0xa004, 0x4e75);                                 // _Control
		a.label("pb"); for(int i=0; i<26; i++) a.w(0);
		a.label("rec"); a.l(0);
		a.label("gtab"); a.w(0, 0, 0, 1, 256, 8);
		byte[] data = new byte[256];
		if(linear) for(int i=0; i<256; i++) data[i] = (byte)i;
		a.bytes(data);
		return a.assemble();
	}

	/** _Status cscGetGamma: the driver's table entry for 128, returned as the result. */
	static byte[] readGamma(){
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.leaPc("pb", 0);
		a.w(0x317c, 0xffdf, 24, 0x317c, 8, 26);              // ioCRefNum -33, csCode 8
		a.leaPc("rec", 1); a.w(0x2149, 28, 0xa005);          // csParam, _Status
		a.leaPc("rec", 1); a.w(0x2251);                      // A1 = the table
		a.w(0x3029, 4, 0xd2c0);                              // past gFormulaSize
		a.w(0x7000, 0x1029, 12+128);                         // D0 = entry 128
		returnD0(a);
		a.label("pb"); for(int i=0; i<26; i++) a.w(0);
		a.label("rec"); a.l(0);
		return a.assemble();
	}

	/** The external's result: D0 as an unsigned number (LongToStr, PasToZero). */
	static void returnD0(Mini68kAssembler a){
		a.w(0x206f, 0x0004);
		a.w(0x2140, 0x0050);
		a.leaPc("buf", 1); a.w(0x2149, 0x0054);
		a.w(0x317c, 0x000d, 0x004c);                         // request 13 LongToStr
		a.w(0x2268, 0x0048, 0x4e91);
		a.w(0x206f, 0x0004);
		a.leaPc("buf", 1); a.w(0x2149, 0x0050);
		a.w(0x317c, 0x0007, 0x004c);                         // request 7 PasToZero
		a.w(0x2268, 0x0048, 0x4e91);
		a.w(0x206f, 0x0004); a.w(0x2168, 0x0070, 0x0042);   // returnValue = outArgs[0]
		a.w(0x4e75);
		a.label("buf"); for(int i=0; i<32; i++) a.w(0);
	}

	static String run(File dir, String name, byte[] code) throws Exception {
		File f = new File(dir, "XFCN_68k_1_"+name+".data");
		Files.write(f.toPath(), code);
		return Xcmd68k.execute(f, new String[0], StackTextEncoding.ROMAN, PCARD.pc.stack);
	}

	// ------------------------------------------------------------------ helpers

	static int alpha(BufferedImage image, int x, int y){ return image.getRGB(x, y)>>>24; }
	static int luminance(int rgb){ return (((rgb>>16)&255)*30+((rgb>>8)&255)*59+(rgb&255)*11)/100; }

	/** The card panel as it paints on the screen. */
	static BufferedImage panel() throws Exception {
		BufferedImage[] out = new BufferedImage[1];
		SwingUtilities.invokeAndWait(() -> {
			JComponent pane = PCARD.pc.mainPane;
			BufferedImage image = new BufferedImage(pane.getWidth(), pane.getHeight(), BufferedImage.TYPE_INT_RGB);
			Graphics2D g = image.createGraphics();
			try{ pane.paint(g); }finally{ g.dispose(); }
			out[0] = image;
		});
		return out[0];
	}
	/** The pixel of the card panel at card point (100, 100). */
	static int panelPixel() throws Exception {
		BufferedImage image = panel();
		int s = PCARD.scalePercent();
		return image.getRGB(DisplayZoom.scale(100, s), DisplayZoom.scale(100, s))&0xffffff;
	}
}
