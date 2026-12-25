import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.TexturePaint;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;

/**
 * P2: the core's Gfx on a BufferedImage (the JVM): to see what the browser player draws and to compare it with the desktop
 * (RenderCheck). Fonts as the browser picks them (HzFonts), so the lines break where the page's do.
 */
public class Java2DGfx implements Gfx {
	final BufferedImage image;
	private Graphics2D g;
	private final ArrayDeque<Graphics2D> saved = new ArrayDeque<>();
	private int tx, ty;
	private final ArrayDeque<int[]> savedT = new ArrayDeque<>();

	/** the image's pixels a pixel drawn (a page for the printer: PlayerSim.printCanvas) */
	private final int scale;

	public Java2DGfx(BufferedImage image) { this(image, 1); }
	public Java2DGfx(BufferedImage image, int scale) {
		this.image = image; this.scale = scale;
		g = image.createGraphics();
		if (scale != 1) g.scale(scale, scale);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	}
	public Gfx offscreen(int w,int h) { return new Java2DGfx(new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB)); }

	public int width() { return image.getWidth() / scale; }
	public int height() { return image.getHeight() / scale; }
	@Override public double pixelScale() { return scale; }
	public void save() { saved.push(g); savedT.push(new int[]{tx, ty}); g = (Graphics2D) g.create(); }
	public void restore() { g.dispose(); g = saved.pop(); int[] t = savedT.pop(); tx = t[0]; ty = t[1]; }
	public void clip(int x, int y, int w, int h) { g.clipRect(x, y, w, h); }
	public void translate(int dx, int dy) { g.translate(dx, dy); tx += dx; ty += dy; }
	@Override public void clearRect(int x, int y, int w, int h) {
		java.awt.Composite was = g.getComposite();
		g.setComposite(AlphaComposite.Clear); g.fillRect(x, y, w, h); g.setComposite(was);
	}
	public void transform(PartTransform t) { g.transform(new java.awt.geom.AffineTransform(t.a(),t.b(),t.c(),t.d(),t.x(),t.y())); }
	// (a blend set before stays: a shape's or a sprite's mode, then its opacity, as the canvas keeps them apart)
	public void setAlpha(float a) { g.setComposite(g.getComposite() instanceof BlendComposite bc ? new BlendComposite(bc.mode, a) : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a)); }
	@Override public void setBlendMode(int mode) {
		java.awt.Composite c = g.getComposite();
		float a = c instanceof AlphaComposite ac ? ac.getAlpha() : c instanceof BlendComposite bc ? bc.alpha : 1;
		g.setComposite(BlendModes.drawn(mode) ? new BlendComposite(mode, a) : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
	}
	private int color = 0xFF000000;
	private HzStrikeFont strike;
	// (the opacity and the blend set before stay, as on the page's canvas: setPaintMode would put SRC_OVER back; xor() leaves
	// the paint mode itself)
	public void setColor(int c) { color = c; g.setColor(new Color(c, true)); }
	public void fillRect(int x, int y, int w, int h) { g.fillRect(x, y, w, h); }
	public void fillRoundRect(int x, int y, int w, int h, int arc) { g.fill(new RoundRectangle2D.Float(x, y, w, h, arc, arc)); }
	public void fillOval(int x, int y, int w, int h) { g.fillOval(x, y, w, h); }
	public void drawRect(int x, int y, int w, int h) { g.drawRect(x, y, w - 1, h - 1); }
	public void drawRoundRect(int x, int y, int w, int h, int arc) { g.drawRoundRect(x, y, w, h, arc, arc); }
	public void drawOval(int x, int y, int w, int h) { g.drawOval(x, y, w - 1, h - 1); }
	public void drawLine(int x1, int y1, int x2, int y2) { g.drawLine(x1, y1, x2, y2); }
	private void xor(Runnable r) { Color c = g.getColor(); g.setXORMode(Color.WHITE); g.setColor(Color.BLACK); r.run(); g.setPaintMode(); g.setColor(c); }
	public void invertRect(int x, int y, int w, int h) { xor(() -> g.fillRect(x, y, w, h)); }
	public void invertRoundRect(int x, int y, int w, int h, int arc) { xor(() -> g.fill(new RoundRectangle2D.Float(x, y, w, h, arc, arc))); }
	public void invertOval(int x, int y, int w, int h) { xor(() -> g.fillOval(x, y, w, h)); }
	public void fillCheckerboard(int x, int y, int w, int h) {
		BufferedImage tile = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
		int c = g.getColor().getRGB();
		tile.setRGB(0, 0, c); tile.setRGB(1, 1, c);
		java.awt.Paint old = g.getPaint();
		g.setPaint(new TexturePaint(tile, new java.awt.Rectangle(-tx, -ty, 2, 2)));
		g.fillRect(x, y, w, h);
		g.setPaint(old);
	}
	private static BufferedImage of(HzImage img) {
		if (img.drawable instanceof BufferedImage b) {
			if (img.drawnVersion != img.version) { long pt = Prof3D.t(); b.setRGB(0, 0, img.width, img.height, img.argb, 0, img.width); img.drawnVersion = img.version; Prof3D.add(Prof3D.HOST_UPLOAD, pt); }
			return b;
		}
		BufferedImage b = new BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_ARGB);
		b.setRGB(0, 0, img.width, img.height, img.argb, 0, img.width);
		img.drawable = b; img.drawnVersion = img.version;
		return b;
	}
	public void drawImage(HzImage img, int x, int y) { g.drawImage(of(img), x, y, null); }
	public void drawImage(HzImage img, int x, int y, int w, int h, boolean smooth) {
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, smooth ? RenderingHints.VALUE_INTERPOLATION_BILINEAR : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
		g.drawImage(of(img), x, y, w, h, null);
	}
	/** The font the browser takes: the first family of the player's CSS list (HzFonts.families) this computer has, the
	 *  stack's own strike first (the desktop's OObject.stackFont, whose stand-ins need the desktop's font list) */
	public void setFont(String name, int size, int style) {
		String n = name == null || name.isEmpty() ? "Geneva" : name;
		strike = HzStrikeFont.of(n, Math.max(1, size));
		Font own = UiHost.get().stackStrikeFont(n, style & 3, Math.max(1, size));
		String family = own != null ? null : browserFamily(n);
		g.setFont(own != null ? own : family != null ? new Font(family, style & 3, Math.max(1, size)) : OObject.stackFont(n, style & 3, Math.max(1, size)));
	}
	private static final java.util.Map<String, String> families = new java.util.concurrent.ConcurrentHashMap<>();
	private static java.util.Set<String> installed;
	private static String browserFamily(String name) {
		String f = families.get(name);
		if (f != null) return f.isEmpty() ? null : f;
		if (installed == null) installed = new java.util.HashSet<>(java.util.Arrays.asList(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
		f = "";
		for (String c : HzFonts.families(name).split(",")) {
			c = c.trim().replace("'", "");
			if (installed.contains(c)) { f = c; break; }
		}
		families.put(name, f);
		return f.isEmpty() ? null : f;
	}
	private FontMetrics fm() { return g.getFontMetrics(); }
	public int textWidth(String s) { return strike != null ? strike.width(s) : fm().stringWidth(s); }
	public int ascent() { return strike != null ? strike.ascent() : fm().getAscent(); }
	public int descent() { return strike != null ? strike.descent() : fm().getDescent(); }
	public int leading() { return strike != null ? strike.leading() : fm().getLeading(); }
	public void drawText(String s, int x, int y) { if (strike != null) strike.draw(this, s, x, y, color); else g.drawString(s, x, y); }
	@Override public void drawTextOutline(String s, int x, int y, float width) {
		if (s == null || s.isEmpty() || width <= 0) return;
		if (strike != null) { strike.outline(this, s, x, y, color, width); return; }
		java.awt.Shape shape = ClassicGlyphs.textOutline(g, s, x, y); // (the letters where drawString puts them, fallback fonts too)
		java.awt.Graphics2D o = (java.awt.Graphics2D) g.create();
		try {
			o.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
			o.setStroke(new java.awt.BasicStroke(width * 2, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
			o.draw(shape); o.fill(shape);
		} finally { o.dispose(); }
	}
	public int[] getPixels(int x, int y, int w, int h) {
		if (scale == 1) return image.getRGB(x + tx, y + ty, w, h, null, 0, w);
		int[] out = new int[w * h];
		for (int j = 0, o = 0; j < h; j++) for (int i = 0; i < w; i++) out[o++] = image.getRGB((x + tx + i) * scale + scale / 2, (y + ty + j) * scale + scale / 2);
		return out;
	}
	public void putPixels(int[] argb, int x, int y, int w, int h) {
		if (scale == 1) { image.setRGB(x + tx, y + ty, w, h, argb, 0, w); return; }
		for (int j = 0, o = 0; j < h; j++) for (int i = 0; i < w; i++, o++)
			for (int v = 0; v < scale; v++) for (int u = 0; u < scale; u++) image.setRGB((x + tx + i) * scale + u, (y + ty + j) * scale + v, argb[o]);
	}
}
