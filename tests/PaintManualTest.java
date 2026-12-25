import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;

/**
 * The paint keys of the HyperCard manual, table by table: Power Keys (table 5-1: one key does a Paint or Options command),
 * and dragging with Command, Shift or Option (table 5-3: "Tools that aren't listed aren't affected by modifiers"). The
 * double-click of the tools (table 5-2) is driven through the palettes by PaintDriveTest and IdeTest. Each check paints on
 * a card surface of its own and looks at the pixels.
 */
public class PaintManualTest {
	static int failures = 0;
	static void check(boolean ok, String message) {
		if (ok) return;
		failures++;
		System.out.println("FAIL: " + message);
	}

	static final int W = 120, H = 100;
	static final int BLACK = 0xFF000000, WHITE = 0xFFFFFFFF;
	static PCARDFrame frame;

	static void fresh() {
		frame = new PCARDFrame();
		frame.mainPane = new MyPanel(frame);
		frame.mainPane.setBounds(0, 0, W, H);
		frame.mainImg = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
		frame.bgImg = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) frame.bgImg.setRGB(x, y, WHITE);
		frame.fore = new CPButton(Color.BLACK, 0, 0, false);
		frame.back = new CPButton(Color.WHITE, 0, 1, false);
		frame.pat = null;
		frame.fill = false;
		PaintTool.owner = frame;
		HZ.editBackground = false;
	}
	static void square(int x, int y, int size) {
		for (int j = y; j < y + size; j++) for (int i = x; i < x + size; i++) frame.mainImg.setRGB(i, j, BLACK);
	}
	static void fillAll(int argb) {
		for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) frame.mainImg.setRGB(x, y, argb);
	}
	static boolean ink(int x, int y) { return (frame.mainImg.getRGB(x, y) >>> 24) != 0; }
	/** The box round the painted pixels (null when nothing is painted). */
	static Rectangle inked() {
		Rectangle r = null;
		for (int y = 0; y < H; y++) for (int x = 0; x < W; x++)
			if (ink(x, y)) { if (r == null) r = new Rectangle(x, y, 1, 1); else r.add(new Rectangle(x, y, 1, 1)); }
		return r;
	}
	/** The modifier keys as GUI.key[] holds them while a key is down (2): Shift 11, Option 12, Command 14. */
	static final int SHIFT = 1, OPTION = 2, COMMAND = 4;
	static void hold(int mods) {
		GUI.key[11] = (mods & SHIFT) != 0 ? 2 : 0;
		GUI.key[12] = (mods & OPTION) != 0 ? 2 : 0;
		GUI.key[14] = (mods & COMMAND) != 0 ? 2 : 0;
	}
	/** A drag with the tool through the points (the first one the press, the last the release), the keys held throughout. */
	static void drag(toolInterface tool, int mods, int... xy) {
		frame.tool = tool;
		hold(mods);
		try {
			PaintTool.mouseDown(xy[0], xy[1]);
			for (int i = 2; i < xy.length; i += 2) PaintTool.mouseStillDown(xy[i], xy[i + 1]);
			PaintTool.mouseUp(xy[xy.length - 2], xy[xy.length - 1]);
		} finally { hold(0); }
	}

	// ------------------------------------------------------------------ table 5-1: Power Keys

	static void powerKeys() {
		String[][] table = {
			{"D", "Darken"}, {"C", "Draw Centered"}, {"M", "Draw Multiple"}, {"F", "Fill"}, {"H", "Flip Horizontal"},
			{"V", "Flip Vertical"}, {"G", "Grid Snap"}, {"I", "Invert"}, {"L", "Lighten"}, {"O", "Opaque"}, {"P", "Pickup"},
			{"R", "Revert"}, {"[", "Rotate Left"}, {"]", "Rotate Right"}, {"S", "Select"}, {"A", "Select All"},
			{"B", "pattern:" + PaintTool.PATTERN_BLACK}, {"W", "pattern:" + PaintTool.PATTERN_WHITE}, {"E", "Trace Edges"},
			{"T", "Transparent"}};
		for (String[] row : table) {
			char k = row[0].charAt(0);
			check(row[1].equals(PaintTool.powerKeyCommand(k)), "power key " + k + " is " + row[1] + ": " + PaintTool.powerKeyCommand(k));
			check(row[1].equals(PaintTool.powerKeyCommand(Character.toLowerCase(k))), "power key " + k + " in lower case too");
		}
		for (char k : "123468".toCharArray())
			check(("lineSize:" + k).equals(PaintTool.powerKeyCommand(k)), "power key " + k + " is line size " + k);
		// S with a selection up: it closes in on the picture inside it, as Paint > Select does
		fresh();
		square(40, 40, 10);
		drag(new SelectTool(), 0, 20, 20, 80, 80);
		check(frame.floating != null && frame.floating.bounds().equals(new Rectangle(20, 20, 60, 60)), "a rectangle selection");
		boolean power = PaintTool.powerKeys;
		PaintTool.setPowerKeys(true);
		try {
			check(PaintTool.runPowerKey('s'), "S is a power key");
			check(frame.floating != null && frame.floating.bounds().equals(new Rectangle(40, 40, 10, 10)),
				"S closes the selection in on the picture: " + (frame.floating == null ? null : frame.floating.bounds()));
		} finally { PaintTool.setPowerKeys(power); }
	}

	// ------------------------------------------------------------------ table 5-3: dragging with modifier keys

	static void selection() {
		// Command: select tightly
		fresh(); square(40, 40, 10);
		drag(new SelectTool(), COMMAND, 20, 20, 50, 50, 80, 80);
		check(frame.floating != null && frame.floating.bounds().equals(new Rectangle(40, 40, 10, 10)),
			"Selection, Command: selects tightly round the picture: " + (frame.floating == null ? null : frame.floating.bounds()));
		fresh(); square(40, 40, 10);
		drag(new SelectTool(), 0, 20, 20, 50, 50, 80, 80);
		check(frame.floating != null && frame.floating.bounds().equals(new Rectangle(20, 20, 60, 60)), "Selection without Command: the rectangle as dragged");
		fresh();
		drag(new SelectTool(), COMMAND, 20, 20, 80, 80);
		check(frame.floating == null, "Selection, Command round nothing painted: nothing selected");
		// Shift: moves horizontally or vertically only
		fresh(); square(40, 40, 10);
		drag(new SelectTool(), 0, 40, 40, 50, 50);
		drag(frame.tool, SHIFT, 45, 45, 52, 47, 60, 48);
		check(frame.floating != null && frame.floating.bounds().getLocation().equals(new java.awt.Point(55, 40)),
			"Selection, Shift: moves straight across: " + (frame.floating == null ? null : frame.floating.bounds()));
		// Option: copies the selection
		fresh(); square(40, 40, 10);
		drag(new SelectTool(), 0, 40, 40, 50, 50);
		drag(frame.tool, OPTION, 45, 45, 60, 45, 70, 45);
		PaintTool.commitFloating();
		check(ink(45, 45) && ink(70, 45), "Selection, Option: a copy moves, the picture stays");
	}

	static void lasso() {
		int[] around = {30, 30, 70, 30, 70, 70, 30, 70, 30, 31};
		// Command: lasso everything (the empty part inside it too)
		fresh(); square(40, 40, 10);
		drag(new LassoTool(), COMMAND, around);
		check(frame.floating != null && frame.floating.contains(33, 33) && frame.floating.contains(45, 45),
			"Lasso, Command: everything inside it: " + (frame.floating == null ? null : frame.floating.bounds()));
		fresh(); square(40, 40, 10);
		drag(new LassoTool(), 0, around);
		check(frame.floating != null && frame.floating.bounds().equals(new Rectangle(40, 40, 10, 10)),
			"Lasso without Command: the picture only: " + (frame.floating == null ? null : frame.floating.bounds()));
		// Shift and Option move as with the selection
		drag(frame.tool, SHIFT, 45, 45, 50, 47, 60, 49);
		check(frame.floating != null && frame.floating.bounds().getLocation().equals(new java.awt.Point(55, 40)),
			"Lasso, Shift: moves straight across: " + (frame.floating == null ? null : frame.floating.bounds()));
		fresh(); square(40, 40, 10);
		drag(new LassoTool(), 0, around);
		drag(frame.tool, OPTION, 45, 45, 70, 45);
		PaintTool.commitFloating();
		check(ink(45, 45) && ink(70, 45), "Lasso, Option: a copy moves, the picture stays");
	}

	static void line() {
		float size = PaintTool.lineSize;
		PaintTool.lineSize = 1;
		try {
			fresh();
			drag(new LineTool(), SHIFT, 10, 50, 40, 53, 60, 56);
			Rectangle r = inked();
			check(r != null && r.height == 1 && r.y == 50, "Line, Shift: drawn at a multiple of 15 degrees (flat here): " + r);
			fresh();
			drag(new LineTool(), 0, 10, 50, 40, 53, 60, 56);
			check(inked() != null && inked().height > 1, "Line without Shift: as dragged");
			fresh();
			LineTool t = new LineTool();
			drag(t, OPTION, 10, 50, 60, 50);
			check(t.patternedStroke, "Line, Option: drawn with the pattern");
		} finally { PaintTool.lineSize = size; }
	}

	static void eraser() {
		// Command: erases in white (the background picture under the card does not show through)
		fresh(); fillAll(BLACK);
		drag(new EraserTool(), COMMAND, 30, 50, 60, 50);
		check(frame.mainImg.getRGB(45, 50) == WHITE, "Eraser, Command: erases in white: " + Integer.toHexString(frame.mainImg.getRGB(45, 50)));
		fresh(); fillAll(BLACK);
		drag(new EraserTool(), 0, 30, 50, 60, 50);
		check((frame.mainImg.getRGB(45, 50) >>> 24) == 0, "Eraser without Command: erased to the background");
		// Shift: straight across or down
		fresh(); fillAll(BLACK);
		drag(new EraserTool(), SHIFT, 30, 50, 45, 55, 60, 75);
		check(ink(60, 75) && !ink(60, 50), "Eraser, Shift: erases straight across");
	}

	static void pencil() {
		// Command: in and out of FatBits
		fresh();
		drag(new PencilTool(), COMMAND, 50, 50);
		check(frame.bit > 1, "Pencil, Command: into FatBits: " + frame.bit);
		PaintTool.leaveFatBits(frame);
		// Shift: straight across or down
		fresh();
		drag(new PencilTool(), SHIFT, 10, 50, 30, 53, 60, 58);
		Rectangle r = inked();
		check(r != null && r.height == 1 && r.y == 50, "Pencil, Shift: straight across: " + r);
	}

	static void shapes() {
		float size = PaintTool.lineSize;
		PaintTool.lineSize = 1;
		try {
			for (ShapeToolBase t : new ShapeToolBase[]{new RectTool(), new RoundRectTool(), new OvalTool()}) {
				fresh();
				drag(t, SHIFT, 10, 10, 40, 20, 70, 30);
				Rectangle r = inked();
				check(r != null && r.width == r.height, t.getName() + ", Shift: a square or circle: " + r);
				fresh();
				drag(t, OPTION, 10, 10, 70, 30);
				check(t.patternedStroke, t.getName() + ", Option: a patterned border");
			}
			fresh();
			CurveTool curve = new CurveTool();
			drag(curve, OPTION, 10, 10, 40, 30, 70, 10);
			check(curve.patternedStroke, "Curve, Option: a patterned border");
			// Regular polygon, Shift: turns in steps of 15 degrees (a square dragged 7 degrees off stays square to the card)
			int sides = PaintTool.regPolySides;
			PaintTool.regPolySides = 4;
			try {
				fresh();
				drag(new RegPolyTool(), SHIFT, 60, 50, 80, 52, 90, 54);
				Rectangle r = inked();
				check(r != null && Math.abs(r.width - r.height) <= 1, "Regular Polygon, Shift: turned by 15-degree steps: " + r);
				fresh();
				RegPolyTool t = new RegPolyTool();
				drag(t, OPTION, 60, 50, 90, 50);
				check(t.patternedStroke, "Regular Polygon, Option: a patterned border");
			} finally { PaintTool.regPolySides = sides; }
			// Polygon: Shift keeps each side at a multiple of 15 degrees, Option draws with the pattern
			fresh();
			PolyTool poly = new PolyTool();
			frame.tool = poly;
			hold(SHIFT);
			try {
				PaintTool.mouseDown(10, 50); PaintTool.mouseUp(10, 50);
				PaintTool.mouseDown(60, 54); PaintTool.mouseUp(60, 54);
				PaintTool.mouseDown(60, 54); PaintTool.mouseUp(60, 54); //double-click: done
			} finally { hold(0); }
			Rectangle side = inked();
			check(side != null && side.height == 1 && side.y == 50, "Polygon, Shift: the side at a multiple of 15 degrees (flat here): " + side);
			poly.end();
			fresh();
			poly = new PolyTool();
			frame.tool = poly;
			hold(OPTION);
			try { PaintTool.mouseDown(10, 50); PaintTool.mouseUp(10, 50); } finally { hold(0); }
			check(poly.patternedStroke, "Polygon, Option: drawn with the pattern");
			poly.end();
		} finally { PaintTool.lineSize = size; }
	}

	static void brushAndSpray() {
		int bs = PaintTool.brushSize, cb = PaintTool.classicBrush;
		boolean aa = PaintTool.antialias;
		PaintTool.antialias = false;
		try {
			PaintTool.brushSize = 4; PaintTool.classicBrush = 0;
			// Brush, Command: erases what it paints over
			fresh(); fillAll(BLACK);
			drag(new BrushTool(), COMMAND, 30, 50, 60, 50);
			check(frame.mainImg.getRGB(45, 50) == WHITE, "Brush, Command: erases what it paints over: " + Integer.toHexString(frame.mainImg.getRGB(45, 50)));
			// Brush, Shift: straight
			fresh();
			drag(new BrushTool(), SHIFT, 10, 50, 30, 55, 60, 70);
			check(!ink(60, 70) && ink(60, 50), "Brush, Shift: paints straight across");
			// Spray, Command: erases; Shift: straight
			fresh(); fillAll(BLACK);
			drag(new SprayTool(), COMMAND, 50, 50, 51, 50, 52, 50, 53, 50, 54, 50, 55, 50);
			boolean white = false;
			for (int y = 40; y < 60; y++) for (int x = 40; x < 65; x++) if (frame.mainImg.getRGB(x, y) == WHITE) white = true;
			check(white, "Spray, Command: sprays white over the picture");
			fresh();
			int[] path = new int[42];
			for (int i = 0; i < 21; i++) { path[2 * i] = 20 + 3 * i; path[2 * i + 1] = 20 + i * 3 / 2; }
			drag(new SprayTool(), SHIFT, path);
			Rectangle r = inked();
			int reach = Math.max(2, PaintTool.sprayRadius) + 1;
			check(r != null && r.y >= 20 - reach && r.y + r.height <= 20 + reach + 1, "Spray, Shift: sprays straight across: " + r);
		} finally { PaintTool.brushSize = bs; PaintTool.classicBrush = cb; PaintTool.antialias = aa; }
	}

	public static void main(String[] args) throws Exception {
		PCARD.pc = new PCARD();
		PCARD.pc.intl = new International("English");
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			powerKeys();
			selection();
			lasso();
			line();
			eraser();
			pencil();
			shapes();
			brushAndSpray();
		});
		if (failures > 0) { System.out.println(failures + " check(s) failed."); System.exit(1); }
		System.out.println("Paint manual tests passed.");
		System.exit(0);
	}
}
