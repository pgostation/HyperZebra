import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.SwingUtilities;

/**
 * HyperCard's card window as externals of XCMDs_AOL (Oct 24 2026) need it: FindWindow answers it for a point on the card (Drag
 * Window.CIT's windowDrag, Grow Stack's dragGrowWindow and Mask It!'s growBox found no window and did nothing), HideWindow and
 * ShowWindow of its record hide and show HyperZebra's card window (HideHyper), the card port's fore and back colours colour
 * HyperCard's copy of the card (HyperThings' CardColor: red on yellow at unlock screen), and a window of the external that closes
 * over such a card gets the card's update there, coloured again (Card Control Palette: ShowList's dialog left a white hole in
 * ColorizeHC's backdrop). The externals are assembled here; runs a copy of the test stack in a scratch folder and needs a screen.
 */
public class App68kAolCardWindowTest {
	static int failures = 0;
	static void check(boolean ok, String name){ if(!ok){ failures++; System.out.println("FAIL: "+name); } }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzaolcard");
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
		App68kMyssdCardWindowTest.Check[] checks = {() -> findWindowAnswersTheCard(d), () -> hideAndShowTheCard(d), () -> cardPortColours(d)};
		for(App68kMyssdCardWindowTest.Check c : checks){
			try{ c.run(); }catch(Throwable t){ t.printStackTrace(); failures++; }
		}
		if(failures==0) System.out.println("App68kAolCardWindowTest passed");
		else System.out.println(failures+" card window test(s) failed.");
		System.exit(failures==0 ? 0 : 1);
	}

	/** The card's (10,10) to global, FindWindow: inContent (3) and the card window's record, the port the external was entered with. */
	static void findWindowAnswersTheCard(File dir) throws Exception {
		try{
			String got = App68kMyssdCardWindowTest.run(dir, "FindCard", findCard());
			check("103".equals(got), "FindWindow on the card: inContent of the card window (103), got "+got);
		}finally{ Xcmd68k.stackClosing(null); }
	}

	/** HideWindow of the card window's record hides HyperZebra's card window, ShowWindow shows it again. */
	static void hideAndShowTheCard(File dir) throws Exception {
		try{
			App68kMyssdCardWindowTest.run(dir, "HideCard", showCard(false));
			SwingUtilities.invokeAndWait(() -> {}); SwingUtilities.invokeAndWait(() -> {});
			check(!PCARD.pc.isVisible(), "HideWindow hides the card window");
			App68kMyssdCardWindowTest.run(dir, "ShowCard", showCard(true));
			SwingUtilities.invokeAndWait(() -> {}); SwingUtilities.invokeAndWait(() -> {});
			check(PCARD.pc.isVisible(), "ShowWindow shows it again");
		}finally{
			Xcmd68k.stackClosing(null);
			SwingUtilities.invokeAndWait(() -> { if(!PCARD.pc.isVisible()) PCARD.pc.setVisible(true); });
		}
	}

	/** ForeColor(red)/BackColor(yellow) on the card port of a VM that lives on: HyperCard's copy of the card (unlock screen, go) is
	 *  red on yellow; a window opened and closed over it leaves no hole; black on white again, the copy is HyperZebra's card. */
	static void cardPortColours(File dir) throws Exception {
		CardWindow68k.cardRedrawn();
		try{
			App68kMyssdCardWindowTest.run(dir, "Colors", cardColor(205, 69));
			check(Xcmd68k.cardDrawingHooked(PCARD.pc.stack), "the coloured card port counts as drawing the card at every copy");
			check(Xcmd68k.redrawHookedCards(PCARD.pc.stack), "unlock screen's copy of the card goes through the external's VM");
			BufferedImage drawn = CardWindow68k.overlay;
			check(drawn!=null && redOrYellow(drawn, 40, 30) && redOrYellow(drawn, 200, 150), "the card comes out red on yellow");
			// a window over card points h 10..70, v 10..50 opened and closed in one call: the card's update there is coloured too
			App68kMyssdCardWindowTest.run(dir, "OpenClose", openAndClose());
			drawn = CardWindow68k.overlay;
			check(drawn!=null && redOrYellow(drawn, 40, 30), "where the closed window was the card is coloured again, no hole: "
				+(drawn==null ? "no drawing" : Integer.toHexString(drawn.getRGB(40, 30))));
			App68kMyssdCardWindowTest.run(dir, "Plain", cardColor(33, 30));
			check(!Xcmd68k.cardDrawingHooked(PCARD.pc.stack), "black on white: HyperZebra draws its card again");
		}finally{
			Xcmd68k.stackClosing(null);
			CardWindow68k.cardRedrawn();
			SwingUtilities.invokeAndWait(() -> PCARD.pc.mainPane.repaint());
		}
	}
	static boolean redOrYellow(BufferedImage image, int x, int y){
		int p = image.getRGB(x, y);
		return (p>>>24)!=0 && ((p&0xffffff)==0xff0000 || (p&0xffffff)==0xffff00);
	}

	// ------------------------------------------------------------------ the externals

	/** GetPort; LocalToGlobal((10,10)); FindWindow: the part, plus 100 when the window is the port. */
	static byte[] findCard(){
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.peaPc("port"); a.w(0xa874);                        // GetPort(&port)
		a.peaPc("pt"); a.w(0xa870);                          // LocalToGlobal(&pt)
		a.w(0x4267); a.leaPc("pt", 0); a.w(0x2f10);          // CLR.W -(SP); MOVE.L pt,-(SP)
		a.peaPc("win"); a.w(0xa92c, 0x301f);                 // FindWindow(pt, &win); MOVE.W (SP)+,D0
		a.w(0x48c0);                                         // EXT.L D0
		a.leaPc("port", 0); a.w(0x2210);                     // MOVE.L port,D1
		a.leaPc("win", 1); a.w(0xb291, 0x6606);              // CMP.L win,D1; BNE.S past the ADDI
		a.w(0x0680).l(100);                                  // ADDI.L #100,D0
		App68kMyssdCardWindowTest.returnD0(a);
		a.label("port"); a.l(0);
		a.label("win"); a.l(0);
		a.label("pt"); a.w(10, 10);
		return a.assemble();
	}
	/** GetPort, then HideWindow or ShowWindow of it (HideHyper: FrontWindow, HideWindow). */
	static byte[] showCard(boolean show){
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.peaPc("port"); a.w(0xa874);
		a.leaPc("port", 0); a.w(0x2f10, show ? 0xa915 : 0xa916, 0x4e75);
		a.label("port"); a.l(0);
		return a.assemble();
	}
	/** ForeColor(fore); BackColor(back) on the card port, and a Ptr left behind so that the VM lives on with them. */
	static byte[] cardColor(int fore, int back){
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x2f3c).l(fore); a.w(0xa862);
		a.w(0x2f3c).l(back); a.w(0xa863);
		a.w(0x7010, 0xa11e, 0x4e75);                         // MOVEQ #16,D0; _NewPtr
		return a.assemble();
	}
	/** A plainDBox window over card points h 10..70, v 10..50, a QuickDraw call while it is up, DisposeWindow, another QuickDraw call. */
	static byte[] openAndClose(){
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.peaPc("saved"); a.w(0xa874);
		a.peaPc("pt"); a.w(0xa870);
		a.leaPc("pt", 0); a.leaPc("wrect", 1);
		a.w(0x3010, 0x3280, 0x0640, 40, 0x3340, 4, 0x3028, 2, 0x3340, 2, 0x0640, 60, 0x3340, 6);
		a.w(0x42a7, 0x42a7); a.peaPc("wrect"); a.peaPc("title");
		a.w(0x3f3c, 0x0100, 0x3f3c, 2, 0x2f3c, 0xffff, 0xffff, 0x4267, 0x42a7, 0xa913, 0x2e1f); // NewWindow; MOVE.L (SP)+,D7
		a.leaPc("saved", 0); a.w(0x2f10, 0xa873);            // SetPort(saved): the card port
		a.peaPc("saved"); a.w(0xa874);                       // GetPort: the window is in front of the card
		a.w(0x2f07, 0xa914);                                 // DisposeWindow(D7)
		a.peaPc("saved"); a.w(0xa874);                       // GetPort: it is gone
		a.w(0x4e75);
		a.label("saved"); a.l(0);
		a.label("pt"); a.w(10, 10);
		a.label("wrect"); a.w(0, 0, 0, 0);
		a.label("title"); a.pstr("W");
		return a.assemble();
	}
}
