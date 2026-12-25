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
 * Swing media buttons use the same portable button painter as the Wasm player.
 * Owns its Graphics2D; callers dispose after painting.
 */
final class SwingMediaGfx implements Gfx {
	final BufferedImage image;
	private Graphics2D g;
	private final ArrayDeque<Graphics2D> saved = new ArrayDeque<>();
	private int tx, ty;
	private final ArrayDeque<int[]> savedT = new ArrayDeque<>();

    private final java.util.List<SwingMediaGfx> frameLayers;

    /** Image pixels a card pixel takes (1: the card's own size). Drawn larger, text and shapes stay sharp: the card's 2D
     *  in VR, where it may take more pixels than the card has (ImmersiveExport.screenScale). */
    private final int scale;

	SwingMediaGfx(BufferedImage image) { this(image,null); }
    SwingMediaGfx(BufferedImage image,java.util.List<SwingMediaGfx> frameLayers) { this(image,frameLayers,1); }
    /** A card's drawing into image, which is scale times the card's size each way */
    SwingMediaGfx(BufferedImage image,java.util.List<SwingMediaGfx> frameLayers,int scale) {
		this.image = image;
        this.frameLayers=frameLayers;
        this.scale=Math.max(1,scale);
		g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (this.scale>1) {
            g.scale(this.scale,this.scale);
            // (the card's pictures drawn larger: smoothly; lines and text are drawn at the larger size)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        }
	}
    @Override public double pixelScale() { return scale; }
    /** Whether the card looks here as in the card window, not as in the browser: Swing draws its buttons, tables and outlines
     *  (HostButtonLook, HostFieldLook; on the EDT), rounded corners are smooth (RoundedCornerButton), text has the desktop's
     *  fonts and names its smoothing (FullButtonName). For the frames of a visual effect, shown between two pictures of that
     *  window. */
    private boolean cardWindow;
    SwingMediaGfx asCardWindow() { cardWindow=true; return this; }
    @Override public boolean hostButton(OButton button,OCard card,HzImage icon,boolean pictured) {
        if (!cardWindow || !HostButtonLook.draws(button)) return false;
        HostButtonLook.paint(g,button,card,icon==null?null:of(icon),pictured);
        return true;
    }
    @Override public boolean hostField(OField field,OCard card) { return cardWindow && HostFieldLook.paint(g,field,card); }
	public Gfx offscreen(int w,int h) {
        SwingMediaGfx layer=new SwingMediaGfx(new BufferedImage(w*scale,h*scale,BufferedImage.TYPE_INT_ARGB),frameLayers,scale);
        layer.cardWindow=cardWindow;
        if (frameLayers!=null) frameLayers.add(layer);
        return layer;
    }

	void dispose() { g.dispose(); }
	public int width() { return image.getWidth()/scale; }
	public int height() { return image.getHeight()/scale; }
	public void save() { saved.push(g); savedT.push(new int[]{tx, ty}); g = (Graphics2D) g.create(); }
	public void restore() { g.dispose(); g = saved.pop(); int[] t = savedT.pop(); tx = t[0]; ty = t[1]; }
	public void clip(int x, int y, int w, int h) { g.clipRect(x, y, w, h); }
	public void translate(int dx, int dy) { g.translate(dx, dy); tx += dx; ty += dy; }
	public void transform(PartTransform t) { g.transform(new java.awt.geom.AffineTransform(t.a(),t.b(),t.c(),t.d(),t.x(),t.y())); }
	public void setAlpha(float a) {
		// (a blend set before stays: a shape's or a sprite's mode, then its opacity; the canvas keeps them apart the same way)
		g.setComposite(g.getComposite() instanceof BlendComposite bc ? new BlendComposite(bc.mode, a) : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
	}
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
	public void fillRoundRect(int x, int y, int w, int h, int arc) { rounded(() -> g.fill(new RoundRectangle2D.Float(x, y, w, h, arc, arc))); }
	public void fillOval(int x, int y, int w, int h) { g.fillOval(x, y, w, h); }
	public void drawRect(int x, int y, int w, int h) { g.drawRect(x, y, w - 1, h - 1); }
	public void drawRoundRect(int x, int y, int w, int h, int arc) { rounded(() -> g.drawRoundRect(x, y, w, h, arc, arc)); }
	private void rounded(Runnable r) {
		if (cardWindow) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		r.run();
		if (cardWindow) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
	}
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
			if (img.drawnVersion != img.version) {
				b.getRaster().setDataElements(0, 0, img.width, img.height, img.argb);
				img.drawnVersion = img.version;
			}
			return b;
		}
		BufferedImage b = new BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_ARGB);
		// HzImage and TYPE_INT_ARGB already use the same packed pixels.
		b.getRaster().setDataElements(0, 0, img.width, img.height, img.argb);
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
		// (no name: the card window has the host's default font, OObject.stackFont)
		String n = name == null || name.isEmpty() ? cardWindow ? "" : "Geneva" : name;
		strike = HzStrikeFont.of(n, Math.max(1, size));
		Font own = UiHost.get().stackStrikeFont(n, style & 3, Math.max(1, size));
		String family = own != null || cardWindow ? null : browserFamily(n);
		g.setFont(own != null ? own : family != null ? new Font(family, style & 3, Math.max(1, size)) : OObject.stackFont(n, style & 3, Math.max(1, size)));
	}
	private boolean buttonName;
	@Override public void buttonName(boolean on) {
		if (!cardWindow) return;
		buttonName = on;
		Object hints = on ? java.awt.Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints") : null;
		if (hints instanceof java.util.Map<?,?> m) g.addRenderingHints(m);
		else g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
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
	public void drawText(String s, int x, int y) { if (strike != null) strike.draw(this, s, x, y, color); else if (cardWindow && !buttonName) MyTextArea.drawScreenText(g, s, x, y); else g.drawString(s, x, y); }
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
	/** BufferedImage.getRGB/setRGB convert every pixel through the colour model (3-4x slower than a raster copy); an int-packed
	 *  ARGB or RGB image already holds the pixels in the form Gfx wants, so the raster copies them in bulk. */
	public int[] getPixels(int x, int y, int w, int h) {
		if (scale>1) { // (card pixels: the middle of each scale x scale block)
			int[] px = new int[Math.max(0,w*h)];
			for (int j=0;j<h;j++) for (int i=0;i<w;i++) {
				int sx=Math.min(image.getWidth()-1,Math.max(0,(x+tx+i)*scale+scale/2)), sy=Math.min(image.getHeight()-1,Math.max(0,(y+ty+j)*scale+scale/2));
				px[j*w+i]=image.getRGB(sx,sy);
			}
			return px;
		}
		int type = image.getType();
		if ((type == BufferedImage.TYPE_INT_ARGB || type == BufferedImage.TYPE_INT_RGB) && w > 0 && h > 0) {
			int[] px = (int[]) image.getRaster().getDataElements(x + tx, y + ty, w, h, null);
			if (type == BufferedImage.TYPE_INT_RGB) for (int i = 0; i < px.length; i++) px[i] |= 0xFF000000;
			return px;
		}
		return image.getRGB(x + tx, y + ty, w, h, null, 0, w);
	}
	public void putPixels(int[] argb, int x, int y, int w, int h) {
		if (scale>1) { // (card pixels: drawn scale times larger)
			if (w<=0 || h<=0) return;
			BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			b.getRaster().setDataElements(0, 0, w, h, argb);
			java.awt.Composite c = g.getComposite();
			g.setComposite(AlphaComposite.Src);
			g.drawImage(b, x, y, null);
			g.setComposite(c);
			return;
		}
		int type = image.getType();
		if ((type == BufferedImage.TYPE_INT_ARGB || type == BufferedImage.TYPE_INT_RGB) && w > 0 && h > 0 && argb.length >= w * h) { image.getRaster().setDataElements(x + tx, y + ty, w, h, argb); return; }
		image.setRGB(x + tx, y + ty, w, h, argb, 0, w);
	}
}
