import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import javax.swing.JComponent;
import javax.swing.JMenuBar;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;

/**
 * A see-through button (blendingMode blend, blendingLevel below 100) in the desktop's card window, against the card renderer's
 * (CardRenderer: the player, the browser and an exported movie): the button whole - its body, its frame, its name and its icon
 * - put over the card at its level. The window drew the body before the level was set, so it came out opaque. Every style, at
 * the card's own size and enlarged (-Dhz.zoom=2). A button alone painted again (a name changed, the pointer in it) is drawn
 * over the card anew, not over itself.
 */
public class ButtonBlendSwingTest {
	static final int W = 360, H = 240;
	static final Rectangle PART = new Rectangle(60, 40, 150, 60); // the button tried, in card pixels
	static PCARD frame; static OStack stack; static OCard card;
	static int checks;
	static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

	/** The card window's panel, with what RepaintManager puts on the screen kept (VisualEffectsTest.PaintingPane) */
	static BufferedImage screen;
	static class Pane extends MyPanel {
		Pane(PCARD owner) { super(owner); }
		@Override public Graphics getGraphics() {
			if (screen == null) screen = new BufferedImage(getWidth(), getHeight(), BufferedImage.TYPE_INT_RGB);
			return screen.createGraphics();
		}
	}

	static BufferedImage desktop() {
		BufferedImage out = new BufferedImage(frame.mainPane.getWidth(), frame.mainPane.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = out.createGraphics();
		frame.mainPane.paint(g);
		g.dispose();
		return out;
	}
	/** The card renderer's card, with the looks the card window has (its fonts, its standard buttons), at the window's zoom */
	static BufferedImage renderer() {
		int zoom = (int) PCARD.scale();
		BufferedImage out = new BufferedImage(W * zoom, H * zoom, BufferedImage.TYPE_INT_RGB);
		SwingMediaGfx g = new SwingMediaGfx(out, null, zoom).asCardWindow();
		CardRenderer.draw(g, stack);
		g.dispose();
		return out;
	}
	static int worst(BufferedImage a, BufferedImage b, Rectangle r) {
		int worst = 0;
		for (int y = r.y; y < r.y + r.height; y++) for (int x = r.x; x < r.x + r.width; x++) worst = Math.max(worst, apart(a.getRGB(x, y), b.getRGB(x, y)));
		return worst;
	}
	static int apart(int p, int q) {
		return Math.max(Math.abs((p & 255) - (q & 255)), Math.max(Math.abs((p >> 8 & 255) - (q >> 8 & 255)), Math.abs((p >> 16 & 255) - (q >> 16 & 255))));
	}
	static Rectangle window(Rectangle r) { int z = (int) PCARD.scale(); return new Rectangle(r.x * z, r.y * z, r.width * z, r.height * z); }

	static OButton button(int style, String name) {
		card.btnList.clear(); card.partsList.clear();
		OButton b = new OButton(card, 5);
		b.style = style; b.name = name; b.showName = !name.isEmpty();
		b.left = PART.x; b.top = PART.y; b.width = PART.width; b.height = PART.height;
		b.bgColor = new Color(0x102040); b.color = new Color(0xF0E0A0); b.textSize = 14; b.autoHilite = false;
		AuthoringUndoTest.add(card, b);
		return b;
	}
	static void show() { OCard.reloadCurrentCard(); card = stack.curCard; }

	/** What is under the button: the card without it */
	static BufferedImage under;
	/**
	 * The button of the card, set up already, at level 100 and at the level: at the card's own size the window's picture and the
	 * renderer's are the same at the level as they are at 100; at any zoom the window's at the level is its own at 100 faded over the card
	 * @param letters a name or a line is drawn: its letters' smoothing is another in a picture (grey, not the screen's colours)
	 */
	static void seeThrough(OButton b, int level, boolean letters, String label) {
		Rectangle r = window(PART);
		b.blendMode = BlendModes.BLEND; b.blendLevel = 100; show();
		BufferedImage solid = desktop(), solidCore = renderer();
		b.blendLevel = level; show();
		BufferedImage seen = desktop(), seenCore = renderer();
		if (PCARD.scale() == 1) for (int y = r.y; y < r.y + r.height; y++) for (int x = r.x; x < r.x + r.width; x++) {
			// (where the two draw a look differently at 100, a disabled button's grey up to its edge, they do so as far as the level)
			int already = apart(solid.getRGB(x, y), solidCore.getRGB(x, y)), now = apart(seen.getRGB(x, y), seenCore.getRGB(x, y));
			if (now > already * level / 100 + 2) check(false, label + " at " + level + ": as the card renderer, " + now + " apart at " + x + "," + y + " (at 100 " + already + ")");
		}
		int worst = 0;
		for (int y = r.y; y < r.y + r.height; y++) for (int x = r.x; x < r.x + r.width; x++)
			worst = Math.max(worst, apart(faded(solid.getRGB(x, y), under.getRGB(x, y), level), seen.getRGB(x, y)));
		check(worst <= (letters ? 3 + level * 3 / 4 : 3), label + " at " + level + ": the whole button faded over the card, " + worst + " apart");
		// the pixels around it stay the card's
		check(apart(seen.getRGB(r.x - 1, r.y), under.getRGB(r.x - 1, r.y)) == 0, label + ": beside it the card");
	}
	static int faded(int over, int under, int level) {
		int out = 0;
		for (int s = 0; s <= 16; s += 8) out |= Math.round(((over >> s & 255) * level + (under >> s & 255) * (100 - level)) / 100f) << s;
		return out;
	}

	static void styles() {
		for (int style = 0; style <= 10; style++) for (String name : new String[]{"", "Talk"}) {
			OButton b = button(style, name);
			String label = "style " + style + (name.isEmpty() ? "" : " with a name");
			if (style == 8) { b.setText("One\nTwo"); b.selectedLine = 1; b.titleWidth = name.isEmpty() ? 0 : 50; }
			boolean letters = !name.isEmpty() || style == 8; // (a pop-up shows its line)
			show();
			if (PCARD.scale() == 1) check(worst(desktop(), renderer(), window(PART)) <= 1, label + ": the window and the card renderer draw it alike");
			seeThrough(b, 50, letters, label);
			seeThrough(b, 84, letters, label);
		}
	}
	/** Hilited, disabled, filled with a hiliteColor, with an icon (its own size and scaled), with an animated GIF */
	static void looks() throws Exception {
		for (int style : new int[]{2, 3, 4, 5}) {
			OButton b = button(style, ""); b.hilite = true; b.color = Color.BLACK; // (the window hilites in black whatever the button's colour)
			seeThrough(b, 50, false, "hilited style " + style);
			b = button(style, ""); b.hilite = true; b.hiliteColor = new Color(0xC02080);
			seeThrough(b, 50, false, "style " + style + " with a hiliteColor");
			b = button(style, ""); b.enabled = false;
			seeThrough(b, 50, false, "disabled style " + style);
		}
		BufferedImage png = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
		for (int y = 4; y < 28; y++) for (int x = 4; x < 28; x++) png.setRGB(x, y, 0xFF000000 | x * 8 << 16 | y * 8 << 8 | 0x40);
		int icon = MediaImport.addIcon(stack.rsrc, "Square", png, 5000);
		for (int style : new int[]{1, 2, 3, 4, 5}) for (boolean scaled : new boolean[]{false, true}) {
			OButton b = button(style, ""); b.icon = icon; b.scaleIcon = scaled;
			Rectangle r = window(PART);
			seeThrough(b, 50, false, "style " + style + " with " + (scaled ? "a scaled icon" : "an icon"));
			check(!same(desktop(), under, r), "style " + style + " with an icon is drawn");
			b.blendMode = BlendModes.MULTIPLY; b.blendLevel = 100; show();
			check(!same(desktop(), under, r), "an icon button multiplied over the card"); // (its body's fill asks for the clip)
		}
		java.io.File gif = java.io.File.createTempFile("blend", ".gif");
		GifAnimationTest.gif(gif, 0);
		OButton b = button(1, "");
		b.media = new ButtonMedia(MediaImport.addAnimation(stack.rsrc, gif, 6000), "", "stretch", "script", 0);
		seeThrough(b, 50, false, "an animated GIF");
	}
	/** A hilited transparent or oval button inverts the card under it: as far as its level, not whole and not at all */
	static void inversion() {
		for (int style : new int[]{1, 7}) {
			OButton b = button(style, ""); b.hilite = true;
			Rectangle r = window(PART);
			int x = r.x + r.width / 2, y = r.y + r.height / 2, card = under.getRGB(x, y) & 0xffffff;
			b.blendMode = BlendModes.BLEND; b.blendLevel = 100; show();
			check(apart(desktop().getRGB(x, y), ~card) == 0, "style " + style + " inverts the card: " + hex(desktop().getRGB(x, y)));
			b.blendLevel = 40; show();
			check(apart(desktop().getRGB(x, y), faded(~card, card, 40)) <= 2, "style " + style + " inverts it as far as its level: " + hex(desktop().getRGB(x, y)));
		}
	}
	/** Level 100 and the mode copy are drawn as they always were; level 0 shows nothing, but the Button tool shows where it is */
	static void ends() {
		Rectangle r = window(PART);
		for (int style = 0; style <= 10; style++) {
			OButton b = button(style, "Talk"); show();
			BufferedImage copy = desktop();
			b.blendLevel = 30; show();
			check(same(copy, desktop(), r), "style " + style + ": copy has no level");
			b.blendMode = BlendModes.BLEND; b.blendLevel = 100; show();
			check(same(copy, desktop(), r), "style " + style + ": blend at 100 is copy");
			b.blendLevel = 0; show();
			check(same(under, desktop(), r), "style " + style + ": nothing at 0");
		}
		OButton b = button(5, ""); b.blendMode = BlendModes.BLEND; b.blendLevel = 0; show();
		ButtonTool tool = new ButtonTool();
		AuthTool.tool = tool;
		try {
			check(Host.get().authToolActive(), "the Button tool is chosen");
			check(hex(desktop().getRGB(r.x, r.y + r.height / 2)).equals("0"), "the Button tool outlines a button that cannot be seen");
		}
		finally { AuthTool.tool = null; }
	}
	/** The button alone painted again, as a press or a changed name does it: over the card, not over itself */
	static void again() {
		RepaintManager manager = RepaintManager.currentManager(frame.mainPane);
		for (int style : new int[]{0, 2, 5, 8, 9}) {
			OButton b = button(style, "Talk"); b.blendMode = BlendModes.BLEND; b.blendLevel = 50; show();
			JComponent view = (JComponent) b.getComponent();
			check(!view.isOpaque(), "style " + style + ": what is under it is painted too");
			manager.paintDirtyRegions();
			frame.mainPane.paintImmediately(0, 0, frame.mainPane.getWidth(), frame.mainPane.getHeight());
			BufferedImage first = copy(screen);
			check(!same(first, under, window(PART)), "style " + style + " on the screen");
			for (int i = 0; i < 5; i++) { view.repaint(); manager.paintDirtyRegions(); }
			check(same(first, screen, new Rectangle(0, 0, first.getWidth(), first.getHeight())), "style " + style + " painted again alone looks as before");
			manager.addDirtyRegion(view, view.getWidth() / 3, 3, 21, view.getHeight() / 2); manager.paintDirtyRegions();
			check(same(first, screen, new Rectangle(0, 0, first.getWidth(), first.getHeight())), "style " + style + ": a part of it painted again too");
		}
	}
	static BufferedImage copy(BufferedImage in) {
		BufferedImage out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = out.createGraphics(); g.drawImage(in, 0, 0, null); g.dispose();
		return out;
	}
	static boolean same(BufferedImage a, BufferedImage b, Rectangle r) { return worst(a, b, r) == 0; }
	static String hex(int rgb) { return Integer.toHexString(rgb & 0xffffff); }

	static void run() throws Exception {
		frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new Pane(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		stack = frame.stack = new OStack(frame); stack.createdByVersion = "3.0.5";
		stack.file = Files.createTempDirectory("button-blend-test").resolve("_stack.xml").toFile();
		stack.width = W; stack.height = H;
		card = AuthoringUndoTest.setup(stack);
		card.bitmapName = ""; card.bg.bitmapName = "";
		stack.cdCacheList.add(card); stack.cardIdList.add(card.id);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		int zoom = (int) PCARD.scale();
		frame.mainPane.setPreferredSize(new Dimension(W * zoom, H * zoom));
		frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		// what is under the button: stripes of colour, the same in both drawings
		int[] colours = {0xE04040, 0x40C060, 0xF0F0F0, 0x3060D0};
		for (int i = 0; i < 12; i++) {
			OShape s = OShape.create(card.bg, 100 + i, "rectangle");
			s.name = "Stripe " + i; s.left = i * 30; s.top = 0; s.width = 30; s.height = H; s.fillColor = new Color(colours[i % 4]); s.strokeColor = null;
			card.bg.shapeList.add(s);
		}
		card.bg.viewCard = card;
		show();
		under = desktop();
		styles();
		looks();
		inversion();
		ends();
		again();
	}

	public static void main(String[] args) throws Exception {
		try {
			SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
			System.out.println("ButtonBlendSwingTest OK (" + checks + " checks, zoom " + System.getProperty("hz.zoom", "default") + ")");
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) w.dispose(); });
		}
		System.exit(0);
	}
}
