import java.nio.file.Files;
import java.nio.file.Path;

/**
 * HyperCard's paint tools in the browser player (HzPaint through PlayerSim): a script's choose … tool / drag / click at
 * paints the card's picture (rectangle with its pattern inside, pencil, bucket, brush, eraser, text), the tool's name, the
 * select tool and the Paint menu (Copy / Clear / Paste Picture, Invert, Undo), picture "x","clipboard", painting with the
 * mouse, editBkgnd, and the painted picture kept with the stack (a PNG beside its _stack.xml).
 */
public class CorePlayerPaintTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static String eval(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put " + expr + " into gResult");
		return CorePlayerTest.global("gResult");
	}
	/** a pixel of the card's picture being painted (0: transparent) */
	static int px(OCardBase cb, int x, int y) { HzImage img = HzImages.picture(cb); return img == null ? 0 : img.get(x, y); }
	static boolean black(int c) { return c == 0xFF000000; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerpaint");
		Path stack = dir.resolve("Paint.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		st.setScript("");
		CorePlayerTest.msg(sim, "global gResult");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard card = st.curCard;
		card.setScript("");
		check(card.bitmapName == null || card.bitmapName.isEmpty(), "a new card without a picture");

		// a filled rectangle: its edge black on 10 and 20, its inside the pattern (1: white)
		CorePlayerTest.msg(sim, "choose rect tool");
		check(eval(sim, "the tool").equals("rectangle tool"), "the tool: " + eval(sim, "the tool"));
		CorePlayerTest.msg(sim, "set the filled to true");
		CorePlayerTest.msg(sim, "set the pattern to 1");
		CorePlayerTest.msg(sim, "drag from 10,10 to 20,20");
		check(black(px(card, 10, 15)) && black(px(card, 20, 15)) && black(px(card, 15, 10)) && black(px(card, 15, 20)), "the rectangle's edge");
		check(px(card, 15, 15) == 0xFFFFFFFF, "its inside the white pattern: " + Integer.toHexString(px(card, 15, 15)));
		check(px(card, 21, 15) == 0 && px(card, 9, 15) == 0, "nothing outside it (the card's picture stays transparent)");
		sim.turns(3);
		check(sim.image.getRGB(10, 15) == 0xFF000000, "the card shows it");
		CorePlayerTest.msg(sim, "set the filled to false");
		CorePlayerTest.msg(sim, "set the pattern to 12");

		// the pencil
		CorePlayerTest.msg(sim, "choose tool 6");
		check(eval(sim, "the tool").equals("pencil tool"), "tool 6 is the pencil");
		CorePlayerTest.msg(sim, "drag from 30,30 to 40,30");
		check(black(px(card, 30, 30)) && black(px(card, 35, 30)) && black(px(card, 40, 30)) && px(card, 35, 31) == 0, "a pencil line");

		// the bucket inside a frame
		CorePlayerTest.msg(sim, "choose rectangle tool");
		CorePlayerTest.msg(sim, "drag from 40,40 to 60,60");
		CorePlayerTest.msg(sim, "choose bucket tool");
		CorePlayerTest.msg(sim, "click at 50,50");
		check(black(px(card, 50, 50)) && black(px(card, 41, 59)) && px(card, 62, 50) == 0, "the bucket fills inside the frame only");

		// the brush (1: a 16 x 16 square) and the eraser
		CorePlayerTest.msg(sim, "choose brush tool");
		CorePlayerTest.msg(sim, "set the brush to 1");
		CorePlayerTest.msg(sim, "click at 100,100");
		check(black(px(card, 92, 92)) && black(px(card, 107, 107)) && px(card, 108, 100) == 0 && px(card, 91, 100) == 0, "brush 1");
		CorePlayerTest.msg(sim, "choose eraser tool");
		CorePlayerTest.msg(sim, "click at 100,100");
		check(px(card, 100, 100) == 0, "the eraser leaves the card's picture transparent");

		// the select tool: Copy Picture, the picture of the clipboard, Clear Picture, Undo, Paste Picture
		CorePlayerTest.msg(sim, "choose select tool");
		CorePlayerTest.msg(sim, "drag from 5,5 to 26,26");
		CorePlayerTest.msg(sim, "doMenu \"Copy Picture\"");
		check(HzPaint.clipboard != null && HzPaint.clipboard.width == 21 && HzPaint.clipboard.height == 21, "copied: the selection");
		CorePlayerTest.msg(sim, "picture \"Copied\",\"clipboard\",\"rect\",\"false\"");
		check(eval(sim, "there is a window \"Copied\"").equals("true") && eval(sim, "the pictureWidth of window \"Copied\"").equals("21"), "picture … \"clipboard\": the copied picture");
		CorePlayerTest.msg(sim, "close window \"Copied\"");
		CorePlayerTest.msg(sim, "doMenu \"Clear Picture\"");
		check(px(card, 10, 15) == 0, "cleared");
		CorePlayerTest.msg(sim, "doMenu \"Undo\"");
		check(black(px(card, 10, 15)), "undone");
		// Delete with the selection (type numToChar(8), and the key): the selected picture goes, the message box keeps its text
		card.setScript("on delSel\nput \"keep\"\nchoose browse tool\nchoose select tool\ndrag from 5,5 to 26,26\ntype numToChar(8)\nend delSel");
		CorePlayerTest.msg(sim, "delSel");
		check(px(card, 10, 15) == 0, "type numToChar(8) clears the selection");
		check(UiHost.get().msgText().equals("keep"), "the message box is not typed into: " + UiHost.get().msgText());
		CorePlayerTest.msg(sim, "doMenu \"Undo\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "choose select tool");
		CorePlayerTest.msg(sim, "drag from 5,5 to 26,26");
		sim.key(8, 8);
		check(px(card, 10, 15) == 0, "the Delete key clears the selection");
		CorePlayerTest.msg(sim, "doMenu \"Undo\"");
		check(black(px(card, 10, 15)), "undone");
		CorePlayerTest.msg(sim, "hide msg");
		CorePlayerTest.msg(sim, "doMenu \"Select All\"");
		CorePlayerTest.msg(sim, "doMenu \"Invert\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		check(px(card, 10, 15) == 0xFFFFFFFF && black(px(card, 200, 200)), "Select All, Invert: " + Integer.toHexString(px(card, 10, 15)));
		CorePlayerTest.msg(sim, "doMenu \"Undo\"");
		CorePlayerTest.msg(sim, "choose select tool");
		check(px(card, 10, 15) == 0xFF000000 && px(card, 9, 15) == 0, "undone again: as before the selection " + Integer.toHexString(px(card, 9, 15)));
		CorePlayerTest.msg(sim, "doMenu \"Paste Picture\"");
		check(HzPaint.floating != null && HzPaint.floating.x == 5 && HzPaint.floating.y == 5, "pasted where it was copied");
		CorePlayerTest.msg(sim, "drag from 10,10 to 110,10");
		CorePlayerTest.msg(sim, "choose browse tool");
		check(black(px(card, 110, 15)), "the pasted picture moved by a drag from inside it");

		// the mouse paints while a paint tool is chosen (no mouseDown to the card)
		card.setScript("on mouseDown\nglobal gResult\nput \"down\" into gResult\nend mouseDown");
		CorePlayerTest.msg(sim, "put empty into gResult");
		CorePlayerTest.msg(sim, "choose line tool");
		sim.mouseX = 150; sim.mouseY = 150; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, 150, 150, 0, 0, 0, 1});
		sim.turns(2);
		sim.mouseX = 190; sim.mouseY = 150;
		sim.turns(2);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, 190, 150, 0, 0, 0, 1});
		sim.turns(3);
		check(black(px(card, 150, 150)) && black(px(card, 170, 150)) && black(px(card, 190, 150)), "a line painted with the mouse");
		check(CorePlayerTest.global("gResult").isEmpty(), "no mouseDown while painting");
		card.setScript("");

		// the text tool
		CorePlayerTest.msg(sim, "choose text tool");
		CorePlayerTest.msg(sim, "click at 250,100");
		card.setScript("on paintText\ntype \"Hello\"\nend paintText");
		CorePlayerTest.msg(sim, "paintText");
		int dark = 0;
		for (int y = 85; y < 105; y++) for (int x = 248; x < 300; x++) if (black(px(card, x, y))) dark++;
		check(dark > 10, "typed text painted: " + dark);
		// the textAlign places the line by the clicked point (HyperCard J-2.3, Hyper-Wordle's chart): right ends there,
		// center is centred on it
		int[] sides = new int[4];
		CorePlayerTest.msg(sim, "set the textAlign to right");
		CorePlayerTest.msg(sim, "click at 400,250");
		CorePlayerTest.msg(sim, "paintText");
		CorePlayerTest.msg(sim, "set the textAlign to center");
		CorePlayerTest.msg(sim, "click at 400,300");
		CorePlayerTest.msg(sim, "paintText");
		CorePlayerTest.msg(sim, "set the textAlign to left");
		for (int x = 340; x < 460; x++) {
			for (int y = 235; y < 255; y++) if (black(px(card, x, y))) sides[x < 401 ? 0 : 1]++;
			for (int y = 285; y < 305; y++) if (black(px(card, x, y))) sides[x < 400 ? 2 : 3]++;
		}
		check(sides[0] > 10 && sides[1] == 0, "right-aligned text ends at the point: " + sides[0] + " left of it, " + sides[1] + " right");
		check(sides[2] > 10 && sides[3] > 10 && Math.abs(sides[2] - sides[3]) < Math.max(sides[2], sides[3]) / 2, "centred text: " + sides[2] + " / " + sides[3]);
		CorePlayerTest.msg(sim, "choose browse tool");

		// optionKey: the line in the pattern; commandKey: the brush erases in its shape (HyperPiece 2 card 72, Paint の隠し業)
		CorePlayerTest.msg(sim, "choose line tool");
		CorePlayerTest.msg(sim, "set the pattern to 22");
		CorePlayerTest.msg(sim, "set the lineSize to 4");
		CorePlayerTest.msg(sim, "drag from 200,200 to 260,200 with optionKey");
		int blackOnes = 0, whiteOnes = 0;
		for (int x = 205; x < 255; x++) { int c = px(card, x, 200); if (black(c)) blackOnes++; else if (c == 0xFFFFFFFF) whiteOnes++; }
		check(blackOnes > 10 && whiteOnes > 10, "an Option line in the pattern: " + blackOnes + " black, " + whiteOnes + " white");
		CorePlayerTest.msg(sim, "set the lineSize to 1");
		CorePlayerTest.msg(sim, "set the pattern to 12");
		CorePlayerTest.msg(sim, "choose rect tool");
		CorePlayerTest.msg(sim, "set the filled to true");
		CorePlayerTest.msg(sim, "drag from 300,20 to 340,60");
		CorePlayerTest.msg(sim, "set the filled to false");
		CorePlayerTest.msg(sim, "choose brush tool");
		CorePlayerTest.msg(sim, "set the brush to 1");
		CorePlayerTest.msg(sim, "drag from 312,40 to 328,40 with commandKey");
		check(px(card, 320, 40) == 0 && black(px(card, 302, 40)), "a Command brush erases: " + Integer.toHexString(px(card, 320, 40)));
		CorePlayerTest.msg(sim, "choose browse tool");

		// the polygon: a drag for its first side, clicks for its corners, a click on the first corner closes it (filled)
		CorePlayerTest.msg(sim, "choose polygon tool");
		check(eval(sim, "the tool").equals("polygon tool"), "the polygon tool: " + eval(sim, "the tool"));
		CorePlayerTest.msg(sim, "set the filled to true");
		CorePlayerTest.msg(sim, "drag from 350,150 to 400,150");
		CorePlayerTest.msg(sim, "click at 400,200");
		CorePlayerTest.msg(sim, "click at 350,200");
		check(black(px(card, 375, 150)) && black(px(card, 400, 175)) && px(card, 375, 175) == 0, "the sides so far, nothing inside yet");
		CorePlayerTest.msg(sim, "click at 350,150");
		check(black(px(card, 350, 175)) && black(px(card, 375, 175)), "closed and filled");
		CorePlayerTest.msg(sim, "set the filled to false");
		// Darken over an empty area adds dots, Lighten takes them away again
		CorePlayerTest.msg(sim, "choose select tool");
		CorePlayerTest.msg(sim, "drag from 380,250 to 412,282");
		CorePlayerTest.msg(sim, "doMenu \"Darken\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		int dots = 0;
		for (int y = 250; y < 282; y++) for (int x = 380; x < 412; x++) if (black(px(card, x, y))) dots++;
		check(dots > 20 && dots < 600, "Darken: some dots " + dots);

		// editBkgnd: the background's picture
		OBackground bg = card.bg;
		int bgBefore = px(bg, 300, 250), cardBefore = px(card, 300, 250);
		CorePlayerTest.msg(sim, "set the editBkgnd to true");
		CorePlayerTest.msg(sim, "choose pencil tool");
		CorePlayerTest.msg(sim, "click at 300,250");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "set the editBkgnd to false");
		check(px(bg, 300, 250) != bgBefore && (black(px(bg, 300, 250)) || px(bg, 300, 250) == 0xFFFFFFFF) && px(card, 300, 250) == cardBefore,
			"editBkgnd paints the background: " + Integer.toHexString(bgBefore) + " -> " + Integer.toHexString(px(bg, 300, 250)) + ", card " + Integer.toHexString(px(card, 300, 250)));

		// kept: the picture as a PNG with the stack
		PlayerSaving.flush(sim);
		check(card.bitmapName != null && card.bitmapName.endsWith(".png"), "the card got its picture file: " + card.bitmapName);
		byte[] png = sim.keptFiles.get(card.bitmapName);
		check(png != null, "kept with the stack: " + sim.keptFiles.keySet());
		HzImage back = PngDecoder.decode(png);
		check(back != null && back.width == st.width && black(back.get(150, 150)) && (back.get(9, 15) >>> 24) == 0, "the PNG has the painting, transparent around it");
		byte[] xml = (byte[]) sim.kept.get(sim.kept.size() - 1)[2];
		check(new String(xml, java.nio.charset.StandardCharsets.UTF_8).contains(card.bitmapName), "the stack file names it");
		System.out.println("CorePlayerPaintTest OK");
		System.exit(0);
	}
}
