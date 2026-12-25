import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The browser player (68K parts, -Dhz.portable68k=true) with an external that draws whenever HyperCard copies the card into
 * the window - ColorizeHC patches _CopyBits with SetTrapAddress and paints its colour picture there (Colorizing HyperCard,
 * G'S LAIR). Hook(), an XFCN of a few instructions in its place: Hook("i") puts its patch on _CopyBits, Hook("r")/Hook("b")
 * only choose the colour it paints next (red/blue), as ColorizeHC "add" only draws into its own buffer. The patch paints
 * 200,100 - 240,120 in that colour instead of the copy. HyperCard copies the card - and so the colour shows - at:
 * - unlock screen in a handler (Colorizing HyperCard's splash: the player never had the external draw there, the card stayed white)
 * - the end of a handler that left the screen locked (its "Copy to Destination Rect": the copy showed only on the next card)
 * - a go while the screen is locked, to the same card too: the picture the locked screen showed had the external's colour in it,
 *   so the same colour drawn again looked like no drawing at all and was gone at the unlock (the splash after go to card 1)
 * And the Toolbox parts its colorPicker() and popUpMenu() XFCNs use, which the browser had none of (no dialog, no menu):
 * - GetColor (Pack12 9, PickColor here): the page's colour dialog ("color", #rrggbb both ways); Cancel leaves the colour
 * - PopUpMenuSelect (PopMenu here): the page's pop-up list as a dialog ("popupMenu"), its items with their flags; the item
 *   chosen comes back; with the button up since the external was entered, no menu and 0 (MacAppHost's rule)
 */
public class CorePlayerColorizing68kTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("  ok  " + what); }

	/** Hook(c): "i" a handle and SetToolTrapAddress(_CopyBits, the patch); "b" blue next, else red next. The patch pops CopyBits'
	 *  22 bytes of arguments and paints the box with ForeColor(the colour), then ForeColor(black). */
	static byte[] hook() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x206f, 0x0004);                          // movea.l 4(sp),a0: paramPtr
		a.w(0x2268, 0x0002, 0x2251, 0x1011);          // movea.l params[0](a0),a1; movea.l (a1),a1; move.b (a1),d0
		a.w(0x0c00, 0x0069); a.branch(0x67, "install"); // cmpi.b #'i',d0; beq install
		a.w(0x0c00, 0x0062); a.branch(0x67, "blue");  // cmpi.b #'b',d0; beq blue
		a.leaPc("col", 1); a.w(0x22bc, 0x0000, 205);  // lea col,a1; move.l #redColor,(a1)
		a.branch(0x60, "done");
		a.label("blue"); a.leaPc("col", 1); a.w(0x22bc, 0x0000, 409); // move.l #blueColor,(a1)
		a.branch(0x60, "done");
		// a block of its own as ColorizeHC's buffers (state left behind: the VM and so the patch stay)
		a.label("install"); a.w(0x7010, 0xa122);     // moveq #16,d0; _NewHandle
		a.leaPc("patch", 0); a.w(0x303c, 0xa8ec, 0xa647); // lea patch,a0; move.w #$A8EC,d0; _SetToolTrapAddress
		a.label("done"); a.w(0x7000);                 // moveq #0,d0
		CorePlayer68kTest.returnD0(a);
		a.label("patch");
		a.w(0x205f, 0x4fef, 0x0016, 0x2f08);          // movea.l (sp)+,a0; lea 22(sp),sp; move.l a0,-(sp)
		a.leaPc("col", 1); a.w(0x2f11, 0xa862);       // move.l col,-(sp); _ForeColor
		a.peaPc("r"); a.w(0xa8a2);                    // pea r; _PaintRect
		a.w(0x2f3c, 0x0000, 33, 0xa862);              // move.l #blackColor,-(sp); _ForeColor
		a.w(0x4e75);                                  // rts
		a.label("col"); a.l(205);
		a.label("r"); a.w(100, 200, 120, 240);
		return a.assemble();
	}

	/** PickColor(): GetColor(0,0, "Pick", red, outColor) - outColor's green, plus $100000 when OK was clicked */
	static byte[] pickColor() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.leaPc("outC", 1); a.w(0x4291, 0x4269, 0x0004); // lea outC,a1; clr.l (a1); clr.w 4(a1)
		a.w(0x4267, 0x42a7);                          // clr.w -(sp) (Boolean); clr.l -(sp) (where)
		a.peaPc("prompt"); a.peaPc("inC"); a.peaPc("outC");
		a.w(0x3f3c, 0x0009, 0xa82e);                  // move.w #9,-(sp); _Pack12 (GetColor)
		a.w(0x321f, 0x7000);                          // move.w (sp)+,d1; moveq #0,d0
		a.leaPc("outC", 1); a.w(0x3029, 0x0002);      // move.w 2(a1),d0: green
		a.w(0x4a41); a.branch(0x67, "cancelled");     // tst.w d1; beq
		a.w(0x0080, 0x0010, 0x0000);                  // ori.l #$100000,d0
		a.label("cancelled");
		CorePlayer68kTest.returnD0(a);
		a.label("prompt"); a.pstr("Pick");
		a.label("inC"); a.w(0xffff, 0, 0);
		a.label("outC"); a.w(0, 0, 0);
		return a.assemble();
	}
	/** PopMenu(): NewMenu(200, "M") with One;Two;(Three;Four, PopUpMenuSelect(it, top 50, left 60, item 2): the item chosen */
	static byte[] popMenu() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x42a7, 0x3f3c, 200); a.peaPc("title"); a.w(0xa931); // clr.l -(sp); move.w #200,-(sp); pea title; _NewMenu
		a.w(0x245f, 0x2f0a); a.peaPc("items"); a.w(0xa933);       // movea.l (sp)+,a2; move.l a2,-(sp); pea items; _AppendMenu
		a.w(0x42a7, 0x2f0a, 0x3f3c, 50, 0x3f3c, 60, 0x3f3c, 2, 0xa80b); // clr.l -(sp); menu; top; left; item; _PopUpMenuSelect
		a.w(0x201f, 0x0280, 0x0000, 0xffff);          // move.l (sp)+,d0; andi.l #$FFFF,d0: the item
		CorePlayer68kTest.returnD0(a);
		a.label("title"); a.pstr("M");
		a.label("items"); a.pstr("One;Two;(Three;Four");
		return a.assemble();
	}

	static int screen(PlayerSim sim) { return sim.image.getRGB(220, 110) & 0xffffff; }
	static boolean red(int p) { int r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255; return r > 150 && g < 80 && b < 80; }
	static boolean blue(int p) { int r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255; return b > 150 && r < 80 && g < 120; }

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		Path dir = Files.createTempDirectory("hzhook68k");
		Path folder = dir.resolve("Hook68k.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		String[] names = {"Hook", "PickColor", "PopMenu"};
		byte[][] codes = {hook(), pickColor(), popMenu()};
		StringBuilder entries = new StringBuilder();
		for (int i = 0; i < names.length; i++) {
			String file = "XFCN_68k_" + (i + 1) + "_" + names[i] + ".data";
			Files.write(folder.resolve(file), codes[i]);
			entries.append("\t<externalcommand type=\"function\" platform=\"68k\" id=\"").append(i + 1).append("\" size=\"").append(codes[i].length)
				.append("\" name=\"").append(names[i]).append("\" file=\"").append(file).append("\"/>\n");
		}
		Path xml = folder.resolve("_stack.xml");
		Files.writeString(xml, Files.readString(xml).replace("</stackfile>", entries + "</stackfile>"));
		Externals68k.Runner.current = new PlayerExternals68k();
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "go to card 1");
		sim.turns(5);
		check(screen(sim) == 0xffffff, "the card is white where the box goes (" + Integer.toHexString(screen(sim)) + ")");
		CorePlayerTest.msg(sim, "get Hook(\"i\")");
		sim.turns(5);

		CorePlayerTest.msg(sim, "do \"lock screen\" & return & \"get Hook(\" & quote & \"r\" & quote & \")\" & return & \"unlock screen\"");
		sim.turns(5);
		check(red(screen(sim)), "unlock screen: HyperCard copies the card, the patch paints red (" + Integer.toHexString(screen(sim)) + ")");

		CorePlayerTest.msg(sim, "do \"lock screen\" & return & \"get Hook(\" & quote & \"b\" & quote & \")\"");
		sim.turns(5);
		check(!HZ.lockedScreen && blue(screen(sim)), "a handler that ends with the screen locked: copied at its end, blue (" + Integer.toHexString(screen(sim)) + ")");

		CorePlayerTest.msg(sim, "go to this card");
		sim.turns(5);
		check(blue(screen(sim)), "go to the same card: the patch's blue again over the card, not lost with the locked picture (" + Integer.toHexString(screen(sim)) + ")");
		CorePlayerTest.msg(sim, "get Hook(\"r\")");
		CorePlayerTest.msg(sim, "go to card 2");
		sim.turns(5);
		check(red(screen(sim)), "go to another card: drawn there too (" + Integer.toHexString(screen(sim)) + ")");

		// GetColor: the page's colour dialog, the colour in it as #rrggbb, the one chosen back
		sim.dialogReplies.add(2); sim.dialogTexts.add("#00a050");
		CorePlayerTest.msg(sim, "put PickColor() into gC");
		check(sim.dialogs.get(sim.dialogs.size() - 1).startsWith("color: Pick") && "#ff0000".equals(sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1)),
			"GetColor shows the page's colour dialog with the colour given (" + sim.dialogs.get(sim.dialogs.size() - 1) + " " + sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1) + ")");
		check(Integer.toString(0x100000 | 0xa0a0).equals(CorePlayerTest.global("gC")), "OK: true, the colour chosen in 16 bits a component (" + CorePlayerTest.global("gC") + ")");
		sim.dialogReplies.add(1);
		CorePlayerTest.msg(sim, "put PickColor() into gC");
		check("0".equals(CorePlayerTest.global("gC")), "Cancel: false, the colour not written (" + CorePlayerTest.global("gC") + ")");

		// PopUpMenuSelect: pressed, the page's list with the items' states; the item chosen comes back
		int before = sim.dialogs.size();
		sim.down = true;
		sim.dialogReplies.add(4);
		CorePlayerTest.msg(sim, "put PopMenu() into gP");
		sim.down = false;
		check(sim.dialogs.size() == before + 1 && sim.dialogs.get(before).startsWith("popupMenu"), "a pop-up menu on the page (" + sim.dialogs.subList(before, sim.dialogs.size()) + ")");
		String shown = sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1);
		check(shown.startsWith("60,50,61,50\n2\n") && shown.endsWith("\nE\tOne\nE\tTwo\nD\tThree\nE\tFour"), "at its place, item 2 at the top, Three disabled: " + shown.replace("\n", " | "));
		check("4".equals(CorePlayerTest.global("gP")), "the item chosen (" + CorePlayerTest.global("gP") + ")");
		before = sim.dialogs.size();
		CorePlayerTest.msg(sim, "put PopMenu() into gP");
		check(sim.dialogs.size() == before && "0".equals(CorePlayerTest.global("gP")), "called with the button up: no menu, 0 (" + CorePlayerTest.global("gP") + ")");
		System.out.println("CorePlayerColorizing68kTest passed");
		System.exit(0);
	}
}
