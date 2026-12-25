import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.image.BufferedImage;

/**
 * Outlined text (a field's textOutlineWidth) drawn from its kept picture (MyTextArea.outlineText → OutlinePictures) looks as it
 * did drawn straight onto the card: in an opaque colour the very same pixels; in a see-through colour at most 3 apart (the
 * stroke and the fill are blended into the picture first, then onto the card). At 1× and 2×, at whole and half pixels, the
 * same text drawn again elsewhere (the picture used again), several widths, over an opaque card and a see-through one. A
 * see-through drawing (an alpha composite) does not use a picture: it is the very same as before.
 */
public class OutlineTextPicturesTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) {
		String[] texts = {"Hello, outline!", "縁取りの文字 ABC", "g y j ¶ ~"};
		int cases = 0, worst = 0, worstOpaque = 0, worstSolid = 0;
		for (int type : new int[]{BufferedImage.TYPE_INT_RGB, BufferedImage.TYPE_INT_ARGB_PRE})
			for (double scale : new double[]{1, 2})
				for (double shift : new double[]{0, 0.5})
					for (float width : new float[]{1, 2.5f, 4})
						for (String text : texts) {
							Color colour = width > 2 ? new Color(30, 60, 200) : new Color(250, 240, 20, 200);
							Font font = new Font(Font.SANS_SERIF, Font.BOLD, 20);
							// twice: the second time at another place, from the kept picture
							for (int[] at : new int[][]{{12, 40}, {37, 71}}) {
								BufferedImage a = background(type), b = background(type);
								draw(a, scale, shift, font, colour, g -> MyTextArea.outlineText(g, text, at[0], at[1], width));
								draw(b, scale, shift, font, colour, g -> direct(g, text, at[0], at[1], width));
								int d = maxDifference(a, b);
								worst = Math.max(worst, d);
								if (type == BufferedImage.TYPE_INT_RGB) worstOpaque = Math.max(worstOpaque, d);
								if (colour.getAlpha() == 255) worstSolid = Math.max(worstSolid, d);
								check(colour.getAlpha() == 255 ? d == 0 : d <= 3, "outlined " + text + " at " + at[0] + "," + at[1] + " scale " + scale + " shift " + shift + " width " + width
									+ " on type " + type + ": a pixel " + d + " apart from drawing it on the card");
								cases++;
							}
						}
		// an alpha composite draws the shapes as before (no picture): the very same pixels
		BufferedImage a = background(BufferedImage.TYPE_INT_RGB), b = background(BufferedImage.TYPE_INT_RGB);
		Font font = new Font(Font.SERIF, Font.PLAIN, 24);
		for (BufferedImage img : new BufferedImage[]{a, b}) {
			boolean kept = img == a;
			draw(img, 1, 0, font, Color.RED, g -> {
				g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
				if (kept) MyTextArea.outlineText(g, "half", 10, 50, 3); else direct(g, "half", 10, 50, 3);
			});
		}
		check(maxDifference(a, b) == 0, "a see-through outline is drawn as before");
		System.out.println("OutlineTextPicturesTest: OK (" + cases + " drawings, largest difference " + worst + "; on an opaque card "
			+ worstOpaque + ", in an opaque colour " + worstSolid + ")");
	}

	interface Draw { void run(Graphics2D g); }
	static void draw(BufferedImage img, double scale, double shift, Font font, Color colour, Draw d) {
		Graphics2D g = img.createGraphics();
		try {
			g.translate(shift, shift);
			g.scale(scale, scale);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.setFont(font);
			g.setColor(colour);
			d.run(g);
		} finally { g.dispose(); }
	}
	/** As outlined text was drawn before: the shape stroked twice the width wide, round, and filled, antialiased */
	static void direct(Graphics2D g, String text, int x, int y, float width) {
		Shape shape = ClassicGlyphs.textOutline(g, text, x, y);
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
			g2.setStroke(new BasicStroke(width * 2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g2.draw(shape);
			g2.fill(shape);
		} finally { g2.dispose(); }
	}
	/** a card: stripes of colour (opaque), or half see-through in places */
	static BufferedImage background(int type) {
		int w = 460, h = 200;
		BufferedImage img = new BufferedImage(w, h, type);
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
			int a = type == BufferedImage.TYPE_INT_RGB || (x / 40) % 3 != 0 ? 255 : (x / 40) % 2 == 0 ? 0 : 120;
			img.setRGB(x, y, a << 24 | ((x * 3) & 255) << 16 | ((y * 5) & 255) << 8 | ((x + y) & 255));
		}
		return img;
	}
	static int maxDifference(BufferedImage a, BufferedImage b) {
		int worst = 0;
		for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
			int p = a.getRGB(x, y), q = b.getRGB(x, y);
			for (int s = 0; s <= 24; s += 8) worst = Math.max(worst, Math.abs((p >>> s & 255) - (q >>> s & 255)));
		}
		return worst;
	}
}
