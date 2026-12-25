/**
 * What the card renderer draws with (P2): a canvas of card pixels. The browser's is the worker's OffscreenCanvas
 * (tools/wasm-core/web-src/CanvasGfx), the JVM's a BufferedImage (tools/wasm-core/Java2DGfx, for checks against the
 * desktop). Colours are 0xAARRGGBB; shapes are filled or framed inside their rectangle, without antialiasing.
 */
interface Gfx {
	default Gfx offscreen(int width, int height) { throw new UnsupportedOperationException("offscreen"); }
	int width();
	int height();

	void save();
	void restore();
	/** Drawing from now on only inside this rectangle (and the clips before it). */
	void clip(int x, int y, int w, int h);
	/** Drawing from now on only inside these rectangles (x, y, w, h each, card pixels), widened to whole screen pixels so
	 *  the edges are not blended: the parts of a frame that changed (PlayerLoop.draw). Here their bounding box. */
	default void clipRects(int[] r) {
		int l = Integer.MAX_VALUE, t = Integer.MAX_VALUE, rr = Integer.MIN_VALUE, b = Integer.MIN_VALUE;
		for (int k = 0; k + 3 < r.length; k += 4) { l = Math.min(l, r[k]); t = Math.min(t, r[k + 1]); rr = Math.max(rr, r[k] + r[k + 2]); b = Math.max(b, r[k + 1] + r[k + 3]); }
		if (l < rr && t < b) clip(l, t, rr - l, b - t); else clip(0, 0, 0, 0);
	}
	void translate(int dx, int dy);
	/** The rectangle (inside the clips) made transparent: the layer over the card's 3D space drawn again there (PlayerLoop,
	 *  where the page composes the 3D: 3D-BASIC-SPEC-ja.md §9). */
	default void clearRect(int x, int y, int w, int h) { throw new UnsupportedOperationException("clearRect"); }
	/** Concatenate a transform for drawing an already composed part. */
	void transform(PartTransform transform);
	/** Opacity of what is drawn from now on, 0-1. */
	void setAlpha(float alpha);
	/** How what is drawn from now on goes over what is there (BlendModes: a button's add, multiply, screen …; copy and blend:
	 *  drawn over it as it is), with the opacity setAlpha gave; restore takes it back. Call it after setAlpha. */
	default void setBlendMode(int mode) {}

	void setColor(int argb);
	void fillRect(int x, int y, int w, int h);
	/** A rounded rectangle whose corners are arc pixels across. */
	void fillRoundRect(int x, int y, int w, int h, int arc);
	void fillOval(int x, int y, int w, int h);
	/** A one-pixel frame on the edge pixels of the rectangle. */
	void drawRect(int x, int y, int w, int h);
	void drawRoundRect(int x, int y, int w, int h, int arc);
	void drawOval(int x, int y, int w, int h);
	void drawLine(int x1, int y1, int x2, int y2);

	/** The colours under the rectangle inverted (black to white and back): a hilite. */
	void invertRect(int x, int y, int w, int h);
	void invertRoundRect(int x, int y, int w, int h, int arc);
	void invertOval(int x, int y, int w, int h);
	/** The pixels where (card x + card y) is even, in the colour: HyperCard's grey over a disabled button. */
	void fillCheckerboard(int x, int y, int w, int h);

	/** The picture at x,y, unscaled. */
	void drawImage(HzImage img, int x, int y);
	/** The picture into the rectangle, scaled (smooth: interpolated, else nearest pixel). */
	void drawImage(HzImage img, int x, int y, int w, int h, boolean smooth);

	/** The font to write with: a classic Mac font name (HzFonts maps it), its size in card pixels, HyperCard's textStyle
	 *  bits (1 bold, 2 italic; the others are drawn by the renderer). */
	void setFont(String name, int size, int style);
	int textWidth(String s);
	int ascent();
	int descent();
	int leading();
	/** The text with its baseline at y. */
	void drawText(String s, int x, int y);
	/** The outline round the text's letters (a field's textOutlineWidth), in the colour: the letters' shape widened by width
	 *  card pixels all round, drawn under the text. Here (a Gfx without its own) the text again at the points of a disc of
	 *  that radius, which darkens a see-through colour where the copies overlap; the canvas and Java2D stroke the letters'
	 *  shape (round joins), and a stack's own bitmap font draws its glyphs grown by the disc as one picture
	 *  (HzStrikeFont.outline). */
	default void drawTextOutline(String s, int x, int y, float width) {
		if (s == null || s.isEmpty() || width <= 0) return;
		int r = Math.max(1, Math.round(width));
		for (int dy = -r; dy <= r; dy++)
			for (int dx = -r; dx <= r; dx++) if (dx * dx + dy * dy <= r * r + r) drawText(s, x + dx, y + dy);
	}

	/** Screen pixels a card pixel takes (the page's fit to the window and the display's density): pictures drawn from vectors
	 *  (shapes) are drawn at that size to stay sharp. */
	default double pixelScale() { return 1; }
	/** Whether pictures may come in this Gfx's own byte order (HzImage.canvasOrder: the browser's canvas, R G B A bytes) */
	default boolean canvasOrder() { return false; }

	/** Draws a button that the desktop leaves to the computer's look-and-feel (standard, default, pop-up) as the card window
	 *  shows it, whole, at 0, 0: the frames of the desktop's visual effects. Nothing is drawn when false: the renderer draws
	 *  its own likeness (the browser, exported movies). icon: the one it shows now (null: none); pictured: it is the picture
	 *  of a PICT button, which shows no name. */
	default boolean hostButton(OButton button, OCard card, HzImage icon, boolean pictured) { return false; }

	/** Draws a table or outline field (tableStyle, outlineStyle) of the card the same way, whole, at 0, 0; false: not drawn */
	default boolean hostField(OField field, OCard card) { return false; }

	/** The text drawn from now on is a button's name (true), or not any more: the card window writes names with the computer's
	 *  own text smoothing, as its other controls, and fields without it. */
	default void buttonName(boolean on) {}

	/** The pixels of the rectangle (ARGB), for visual effects. */
	int[] getPixels(int x, int y, int w, int h);
	void putPixels(int[] argb, int x, int y, int w, int h);
}
