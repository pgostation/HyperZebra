import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Text shapes in a stack's own translations (StackLanguages: Languages/en.po inside its .hzb, read as the browser player reads
 * it): a text shape draws its text in HyperZebra's language, in the browser player's renderer (CardRenderer, HzShapes) and in
 * the desktop's drawing (OShape.render, which ShapeView paints with), lettered at the original's size and stretch, made
 * smaller to fit inside its rectangle when the translation is longer, and centred in it. Only the drawing changes: scripts
 * read its own text and rect, its own outline stays geometry(), the whole rectangle takes clicks; the page's "Original"
 * (hz.stack.languages=off) draws its own text again, the picture kept for the translation not reused.
 */
public class CorePlayerTextShapeLanguagesTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); System.out.println("ok: " + message); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzshapelang");
		Path folder = dir.resolve("src").resolve("Lang.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		Files.createDirectories(folder.resolve("Languages"));
		Files.write(folder.resolve("Languages").resolve("en.po"), String.join("\n",
			"msgid \"\"", "msgstr \"Content-Type: text/plain; charset=UTF-8\\n\"", "",
			"msgid \"星の井戸\"", "msgstr \"The Star Well\"", "",
			"msgid \"おしまい\"", "msgstr \"End\"", "").getBytes(StandardCharsets.UTF_8));
		// the stack as the page gives it: one .hzb ZIP, Languages/en.po inside
		Path hzb = dir.resolve("Lang.hzb");
		try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(hzb)); java.util.stream.Stream<Path> w = Files.walk(folder)) {
			for (Path p : (Iterable<Path>) w::iterator) {
				if (Files.isDirectory(p)) continue;
				z.putNextEntry(new java.util.zip.ZipEntry(folder.relativize(p).toString().replace('\\', '/')));
				z.write(Files.readAllBytes(p)); z.closeEntry();
			}
		}
		PlayerSim sim = PlayerSim.open(hzb.toString(), "en");
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		OCard cd = st.curCard;
		check(HeadlessStacks.sourceOf(st) != null, "read from the .hzb as it is");
		check(st.width >= 480 && st.height >= 300, "the card is large enough: " + st.width + "x" + st.height);
		st.setScript("on probe e\nglobal gResult\nput value(e) into gResult\nend probe\n"
			+ "on clearHit\nglobal gHit\nput empty into gHit\nend clearHit");
		cd.setScript("on mouseUp\nglobal gHit\nput \"card\" into gHit\nend mouseUp");
		if (cd.bg != null) cd.bg.setScript("");
		// hide what the card has, so the pixels round the shapes are the card's white
		for (OObject o : cd.stacking()) o.setVisible(false);
		if (cd.bg != null) for (OObject o : cd.bg.stacking()) o.setVisible(false);
		cd.showPict = false;
		if (cd.bg != null) cd.bg.showPict = false;

		// a title whose translation is longer (fitted to the width) and an ending whose translation is shorter (as large as the original's letters)
		OShape title = textShape(cd, 9101, "Title", "星の井戸", 20, 20, 440, 110);
		OShape end = textShape(cd, 9102, "End", "おしまい", 40, 180, 300, 80);

		check("The Star Well".equals(StackShown.shapeText(title)) && "End".equals(StackShown.shapeText(end)),
			"the shapes' texts in English: " + StackShown.shapeText(title) + " / " + StackShown.shapeText(end));
		OShape lines = OShape.create(cd, 9103, "text");
		lines.text = "星の井戸\nおまけ";
		check("The Star Well\nおまけ".equals(StackShown.shapeText(lines)), "line by line, a line without a translation as it is: " + StackShown.shapeText(lines));

		// the browser player's renderer
		BufferedImage card = render(st);
		for (OShape s : new OShape[]{title, end}) {
			String shown = StackShown.shapeText(s);
			int translated = differing(card, reference(s, shown), s), own = differing(card, reference(s, s.text), s);
			check(translated * 100 < area(s), s.name + ": drawn in English (" + translated + " pixels differ of " + area(s) + ")");
			check(own * 10 > area(s), s.name + ": not its own lettering (" + own + " pixels differ)");
			int[] ink = ink(card, s);
			check(ink != null && ink[0] >= s.left && ink[1] >= s.top && ink[2] <= s.left + s.width && ink[3] <= s.top + s.height,
				s.name + ": inside its rectangle " + java.util.Arrays.toString(ink));
		}
		int[] t = ink(card, title), e = ink(card, end);
		check(t[2] - t[0] >= title.width - 3 && t[3] - t[1] < title.height * 0.8, "the longer title fills the width and is smaller: " + java.util.Arrays.toString(t));
		check(Math.abs((t[1] - title.top) - (title.top + title.height - t[3])) <= 2, "the title is centred top to bottom: " + java.util.Arrays.toString(t));
		check(e[2] - e[0] < end.width * 0.75 && Math.abs((e[0] - end.left) - (end.left + end.width - e[2])) <= 2, "the shorter ending is centred across: " + java.util.Arrays.toString(e));
		Rectangle2D natural = glyphs(end, end.text).getBounds2D(), english = glyphs(end, "End").getBounds2D();
		double letters = english.getHeight() * end.height / natural.getHeight();
		check(Math.abs((e[3] - e[1]) - letters) <= 2.5, "the ending keeps the original's letter size: " + (e[3] - e[1]) + " vs " + letters);

		// only the drawing changed
		CorePlayerTest.msg(sim, "probe \"the text of card shape \" & quote & \"Title\" & quote");
		check(CorePlayerTest.global("gResult").equals("星の井戸"), "scripts read its own text: " + CorePlayerTest.global("gResult"));
		CorePlayerTest.msg(sim, "probe \"the rect of card shape \" & quote & \"Title\" & quote");
		check(CorePlayerTest.global("gResult").equals("20,20,460,130"), "its rect stays: " + CorePlayerTest.global("gResult"));
		Rectangle2D geometry = title.geometry().getBounds2D();
		check(Math.abs(geometry.getWidth() - title.width) < 0.5 && Math.abs(geometry.getHeight() - title.height) < 0.5, "its own outline is geometry(), filling the rectangle: " + geometry);
		// the whole rectangle takes clicks (beside the shorter English, where the Japanese reached)
		CorePlayerTest.msg(sim, "clearHit");
		sim.click(end.left + 6, end.top + end.height / 2);
		check(CorePlayerTest.global("gHit").equals("shape"), "a click in its rectangle beside the English letters: " + CorePlayerTest.global("gHit"));
		sim.click(end.left - 6, end.top + end.height / 2);
		check(CorePlayerTest.global("gHit").equals("card"), "a click outside it goes to the card: " + CorePlayerTest.global("gHit"));

		// the desktop draws it the same (ShapeView paints OShape.render)
		BufferedImage desktop = new BufferedImage(st.width, st.height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = desktop.createGraphics();
		g.setColor(Color.WHITE); g.fillRect(0, 0, st.width, st.height);
		Graphics2D sg = (Graphics2D) g.create(); sg.translate(title.left, title.top); title.render(sg); sg.dispose();
		g.dispose();
		check(differing(desktop, reference(title, "The Star Well"), title) * 100 < area(title), "the desktop's drawing in English too");
		String keyShown = title.lookKey();

		// the page's "Original": its own lettering again, not the picture kept for the English
		System.setProperty("hz.stack.languages", "off");
		try {
			check(StackShown.shapeText(title) == null && !title.lookKey().equals(keyShown), "no translation: the views' key changes");
			card = render(st);
			check(differing(card, reference(title, title.text), title) * 100 < area(title), "drawn in its own Japanese with the stack's translations off");
		} finally { System.clearProperty("hz.stack.languages"); }
		card = render(st);
		check(differing(card, reference(title, "The Star Well"), title) * 100 < area(title), "and in English again");
		System.out.println("CorePlayerTextShapeLanguagesTest OK");
		System.exit(0);
	}

	static OShape textShape(OCard cd, int id, String name, String text, int left, int top, int width, int height) {
		OShape s = OShape.create(cd, id, "text");
		s.name = name; s.text = text;
		s.left = left; s.top = top; s.width = width; s.height = height;
		s.fillColor = Color.BLACK; s.strokeColor = null;
		s.outlines.clear(); s.shadows.clear();
		s.setScript("on mouseUp\nglobal gHit\nput \"shape\" into gHit\nend mouseUp");
		cd.shapeList.add(s);
		return s;
	}

	static BufferedImage render(OStack st) {
		BufferedImage img = new BufferedImage(st.width, st.height, BufferedImage.TYPE_INT_ARGB);
		CardRenderer.screen(new Java2DGfx(img), st);
		return img;
	}

	static Shape glyphs(OShape s, String text) {
		Font font = OObject.stackFont(s.fontFamily, s.bold ? Font.BOLD : Font.PLAIN, Math.max(1, s.fontSize));
		return font.createGlyphVector(new FontRenderContext(null, true, true), text).getOutline();
	}

	/** The shape's rectangle as it should look with text in it: the scale that makes its own text fill the rectangle, less
	 *  where text would not fit, centred (its own text: filling it) */
	static BufferedImage reference(OShape s, String text) {
		Rectangle2D own = glyphs(s, s.text).getBounds2D();
		Shape letters = glyphs(s, text);
		Rectangle2D b = letters.getBounds2D();
		double sx = s.width / own.getWidth(), sy = s.height / own.getHeight();
		double fit = Math.min(1, Math.min(s.width / (b.getWidth() * sx), s.height / (b.getHeight() * sy)));
		sx *= fit; sy *= fit;
		AffineTransform t = new AffineTransform();
		t.translate(s.left + (s.width - b.getWidth() * sx) / 2, s.top + (s.height - b.getHeight() * sy) / 2);
		t.scale(sx, sy);
		t.translate(-b.getX(), -b.getY());
		BufferedImage img = new BufferedImage(s.left + s.width + 20, s.top + s.height + 20, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setColor(Color.WHITE); g.fillRect(0, 0, img.getWidth(), img.getHeight());
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(Color.BLACK); g.fill(t.createTransformedShape(letters));
		g.dispose();
		return img;
	}

	static int area(OShape s) { return s.width * s.height; }
	static int grey(int argb) { return ((argb >> 16 & 0xFF) + (argb >> 8 & 0xFF) + (argb & 0xFF)) / 3; }

	/** How many pixels in and round the shape's rectangle differ clearly between two pictures */
	static int differing(BufferedImage a, BufferedImage b, OShape s) {
		int n = 0;
		for (int y = Math.max(0, s.top - 8); y < s.top + s.height + 8; y++)
			for (int x = Math.max(0, s.left - 8); x < s.left + s.width + 8; x++)
				if (Math.abs(grey(a.getRGB(x, y)) - grey(b.getRGB(x, y))) > 96) n++;
		return n;
	}

	/** {left, top, right, bottom} of the dark pixels in and round the shape's rectangle, or null */
	static int[] ink(BufferedImage img, OShape s) {
		int l = Integer.MAX_VALUE, t = Integer.MAX_VALUE, r = -1, b = -1;
		for (int y = Math.max(0, s.top - 12); y < Math.min(img.getHeight(), s.top + s.height + 12); y++)
			for (int x = Math.max(0, s.left - 12); x < Math.min(img.getWidth(), s.left + s.width + 12); x++)
				if (grey(img.getRGB(x, y)) < 128) { l = Math.min(l, x); t = Math.min(t, y); r = Math.max(r, x + 1); b = Math.max(b, y + 1); }
		return r < 0 ? null : new int[]{l, t, r, b};
	}
}
