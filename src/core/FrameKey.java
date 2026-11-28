/**
 * A Gfx that draws nothing: it sums up the drawing calls the card makes (CardRenderer.screen) into a key, so the player
 * can tell a frame that would come out the same as the last one and not draw or send it (PlayerLoop.draw). An idle handler
 * that locks, shows what already shows and unlocks 60 times a second (MONOKLOCK) sent ~100 frames a second for nothing.
 * Text sizes come from the real Gfx. Reading pixels back, or a picture whose pixels the real Gfx has not taken yet, makes
 * the frame one to draw (unsure).
 */
final class FrameKey implements Gfx {
	private final Gfx real;
	private long key = 1125899906842597L;
	/** the frame can't be told from its calls: draw it */
	boolean unsure;

	FrameKey(Gfx real) { this.real = real; }
	/** the kind of Gfx that measures this frame's text (CardRenderer's kept layouts) */
	Class<?> realClass() { return real.getClass(); }

	void effect(VisualEffects effect) { if (depth == 0) layered = true; mix(effect.text.hashCode()); mix(Float.floatToIntBits(effect.strength)); }
	void effectVersion(long version) { mix(version); }
	long key() { return key; }
	private void mix(long v) {
		if (quiet > 0) return;
		key = (key ^ v) * 0x100000001B3L + 31;
		if (depth > 0) item = (item ^ v) * 0x100000001B3L + 31; else outside = (outside ^ v) * 0x100000001B3L + 31;
	}

	// ---------------------------------------------------------------- the parts one by one (PlayerLoop draws only what changed)

	/** the calls made outside every part (the card's colour and pictures, palettes, windows, ants…) */
	private long outside = 7;
	/** a filter or effect over a whole layer or the screen (its pixels depend on all under it), or pixels read back: the
	 *  frame is drawn whole */
	private boolean layered, readBack;
	private int depth;
	private long item;
	private int count;
	/** the parts by identity (identityHashCode, not the objects: the key is kept a frame and must not keep a closed stack
	 *  alive, HeadlessStacks holds them weakly). Two parts of the same number drawn the same calls in the same place draw
	 *  the same pixels, so a clash costs nothing */
	private int[] objects = new int[64];
	private long[] hashes = new long[64];
	private int[] bounds = new int[256];
	/** the part's one picture (none or more: null) when it fills the part's ink (inkIsImage), and its version */
	private HzImage[] images = new HzImage[64];
	/** the part draws lines, text and curves itself (a button, a field, a panel run): a clip's edge through it is drawn
	 *  differently (the browser's canvas antialiases a path cut by a clip otherwise), so a rectangle that meets it takes it whole */
	private boolean[] vector = new boolean[64];
	private boolean itemVector;
	/** calls only measuring (CardRenderer.fittedLayout laying text out): not part of the key, so lines kept or laid out again
	 *  give the same key */
	private int quiet;
	void quiet(boolean on) { quiet += on ? 1 : -1; }
	private int[] imageVersions = new int[64];
	private boolean inkIsImage;
	private int itemImages, itemImageVersion;
	private HzImage itemImage;

	/** A part (or a filtered panel run) starts: what it draws until endItem is its own, inside left, top, right, bottom
	 *  (card pixels, with its shadows, filters and pose). A part inside one counts with it. */
	void beginItem(Object o, int l, int t, int r, int b) { beginItem(o, l, t, r, b, false, true); }
	/** inkIsImage: what it draws is one picture into exactly that rectangle (a shape: HzShapes) */
	void beginItem(Object o, int l, int t, int r, int b, boolean inkIsImage, boolean drawsPaths) {
		if (depth++ > 0) return;
		if (count == objects.length) {
			objects = java.util.Arrays.copyOf(objects, count * 2); hashes = java.util.Arrays.copyOf(hashes, count * 2);
			bounds = java.util.Arrays.copyOf(bounds, count * 8);
			images = java.util.Arrays.copyOf(images, count * 2); imageVersions = java.util.Arrays.copyOf(imageVersions, count * 2);
			vector = java.util.Arrays.copyOf(vector, count * 2);
		}
		this.inkIsImage = inkIsImage; itemImages = 0; itemImage = null; itemVector = drawsPaths;
		objects[count] = System.identityHashCode(o);
		bounds[count * 4] = l; bounds[count * 4 + 1] = t; bounds[count * 4 + 2] = r; bounds[count * 4 + 3] = b;
		item = 17;
	}
	void endItem() {
		if (--depth > 0) return;
		boolean one = inkIsImage && itemImages == 1;
		images[count] = one ? itemImage : null; imageVersions[count] = one ? itemImageVersion : 0;
		vector[count] = itemVector;
		// (otherwise the pictures' versions count with the rest)
		if (!one && itemImages > 0) item = (item ^ (itemImage == null ? 0 : itemImageVersion)) * 0x100000001B3L + itemImages;
		hashes[count++] = item;
	}

	/** most rectangles a frame is drawn in (more are merged) */
	static final int MAX_RECTS = 16;
	/** around each part's ink: antialiased edges, a shadow field's frame */
	static final int MARGIN = 2;

	/** The rectangles (x, y, w, h each, card pixels) where this frame differs from prev, the frame drawn before it on the same
	 *  canvas: the parts that changed, came or went, before and after. null: draw it whole (something outside the parts
	 *  changed, a layer filter, parts in another order, or most of the card). An empty array: nothing changed. */
	int[] damage(FrameKey prev) {
		why = null;
		if (prev == null || depth != 0) return whole("no last frame");
		if (layered || prev.layered) return whole("layer filter");
		if (readBack || prev.readBack) return whole("pixels read");
		if (outside != prev.outside) return whole("outside the parts");
		int w = real.width(), h = real.height();
		java.util.HashMap<Integer, Integer> at = new java.util.HashMap<>(prev.count * 2);
		for (int i = 0; i < prev.count; i++) if (at.put(prev.objects[i], i) != null) return whole("a part drawn twice");
		boolean[] kept = new boolean[prev.count];
		int[] rects = new int[64];
		int n = 0, last = -1;
		for (int i = 0; i < count; i++) {
			Integer j = at.get(objects[i]);
			boolean differs;
			if (j == null) differs = true;
			else {
				if (kept[j]) return whole("a part drawn twice");
				if (j < last) return whole("the parts' order"); // the parts' order changed: whole
				last = j; kept[j] = true;
				differs = hashes[i] != prev.hashes[j] || bounds[i * 4] != prev.bounds[j * 4] || bounds[i * 4 + 1] != prev.bounds[j * 4 + 1]
					|| bounds[i * 4 + 2] != prev.bounds[j * 4 + 2] || bounds[i * 4 + 3] != prev.bounds[j * 4 + 3];
				if (!differs && (images[i] != prev.images[j] || imageVersions[i] != prev.imageVersions[j])) {
					HzImage img = images[i];
					// the same part where it was, its picture redrawn over the last one in some regions only (HzShapes.changedRuns):
					// those regions, at the part's place
					if (img != null && img == prev.images[j] && imageVersions[i] == prev.imageVersions[j] + 1 && img.regionsVersion == imageVersions[i]
							&& img.version == imageVersions[i] && img.regions != null) {
						int l = bounds[i * 4], t = bounds[i * 4 + 1], bw = bounds[i * 4 + 2] - l, bh = bounds[i * 4 + 3] - t;
						double sx = (double) bw / Math.max(1, img.width), sy = (double) bh / Math.max(1, img.height);
						for (int q = 0; q < img.regionCount; q++) {
							int rx = img.regions[q * 4], ry = img.regions[q * 4 + 1], rw = img.regions[q * 4 + 2], rh = img.regions[q * 4 + 3];
							int[] one = {l + (int) Math.floor(rx * sx), t + (int) Math.floor(ry * sy), l + (int) Math.ceil((rx + rw) * sx), t + (int) Math.ceil((ry + rh) * sy)};
							rects = add(rects, n, one, 0, w, h); if (rects[n * 4 + 2] > 0) n++;
						}
						continue;
					}
					differs = true;
				}
				if (differs) { rects = add(rects, n, prev.bounds, j, w, h); if (rects[n * 4 + 2] > 0) n++; }
			}
			if (differs) { rects = add(rects, n, bounds, i, w, h); if (rects[n * 4 + 2] > 0) n++; }
		}
		for (int j = 0; j < prev.count; j++) if (!kept[j]) { rects = add(rects, n, prev.bounds, j, w, h); if (rects[n * 4 + 2] > 0) n++; }
		// a part drawn with paths that a rectangle meets is drawn whole (its edges, its text), and so on for what that meets
		boolean[] taken = new boolean[count];
		for (boolean grew = n > 0; grew; ) {
			grew = false;
			for (int i = 0; i < count; i++) {
				if (!vector[i] || taken[i]) continue;
				int l = bounds[i * 4] - MARGIN, t = bounds[i * 4 + 1] - MARGIN, r = bounds[i * 4 + 2] + MARGIN, b = bounds[i * 4 + 3] + MARGIN;
				for (int q = 0; q < n; q++) {
					if (l < rects[q * 4] + rects[q * 4 + 2] && rects[q * 4] < r && t < rects[q * 4 + 1] + rects[q * 4 + 3] && rects[q * 4 + 1] < b) {
						taken[i] = true;
						rects = add(rects, n, bounds, i, w, h); if (rects[n * 4 + 2] > 0) n++;
						grew = true;
						break;
					}
				}
			}
		}
		n = merge(rects, n);
		long area = 0;
		for (int k = 0; k < n; k++) area += (long) rects[k * 4 + 2] * rects[k * 4 + 3];
		// (nearly all of it: whole, no clip. A clip of most of the card draws as fast as the whole card)
		if (area * 100 > (long) w * h * 85) return whole("most of the card");
		return java.util.Arrays.copyOf(rects, n * 4);
	}
	/** why damage said whole (PlayerLoop's hz.player.partialcheck counts them) */
	String why;
	private int[] whole(String why) { this.why = why; return null; }
	/** that part's ink with the margin, on the canvas, as x, y, w, h at rects[n] (w 0: off the canvas) */
	private static int[] add(int[] rects, int n, int[] b, int i, int w, int h) {
		if (n * 4 + 4 > rects.length) rects = java.util.Arrays.copyOf(rects, rects.length * 2);
		int l = Math.max(0, b[i * 4] - MARGIN), t = Math.max(0, b[i * 4 + 1] - MARGIN);
		int r = Math.min(w, b[i * 4 + 2] + MARGIN), btm = Math.min(h, b[i * 4 + 3] + MARGIN);
		rects[n * 4] = l; rects[n * 4 + 1] = t; rects[n * 4 + 2] = Math.max(0, r - l); rects[n * 4 + 3] = r > l ? Math.max(0, btm - t) : 0;
		if (rects[n * 4 + 3] == 0) rects[n * 4 + 2] = 0;
		return rects;
	}
	/** Overlapping or touching rectangles become their bounding box, and the two that grow least while there are too many */
	static int merge(int[] r, int n) {
		boolean again = true;
		while (again) {
			again = false;
			for (int a = 0; a < n && !again; a++) for (int b = a + 1; b < n && !again; b++) {
				if (r[a*4] <= r[b*4] + r[b*4+2] && r[b*4] <= r[a*4] + r[a*4+2] && r[a*4+1] <= r[b*4+1] + r[b*4+3] && r[b*4+1] <= r[a*4+1] + r[a*4+3]) {
					join(r, a, b); r[b*4] = r[(n-1)*4]; r[b*4+1] = r[(n-1)*4+1]; r[b*4+2] = r[(n-1)*4+2]; r[b*4+3] = r[(n-1)*4+3]; n--; again = true;
				}
			}
		}
		while (n > MAX_RECTS) {
			long best = Long.MAX_VALUE; int ba = 0, bb = 1;
			for (int a = 0; a < n; a++) for (int b = a + 1; b < n; b++) {
				int l = Math.min(r[a*4], r[b*4]), t = Math.min(r[a*4+1], r[b*4+1]);
				int rr = Math.max(r[a*4] + r[a*4+2], r[b*4] + r[b*4+2]), bt = Math.max(r[a*4+1] + r[a*4+3], r[b*4+1] + r[b*4+3]);
				long grow = (long) (rr - l) * (bt - t) - (long) r[a*4+2] * r[a*4+3] - (long) r[b*4+2] * r[b*4+3];
				if (grow < best) { best = grow; ba = a; bb = b; }
			}
			join(r, ba, bb); r[bb*4] = r[(n-1)*4]; r[bb*4+1] = r[(n-1)*4+1]; r[bb*4+2] = r[(n-1)*4+2]; r[bb*4+3] = r[(n-1)*4+3]; n--;
			n = merge(r, n);
		}
		return n;
	}
	private static void join(int[] r, int a, int b) {
		int l = Math.min(r[a*4], r[b*4]), t = Math.min(r[a*4+1], r[b*4+1]);
		int rr = Math.max(r[a*4] + r[a*4+2], r[b*4] + r[b*4+2]), bt = Math.max(r[a*4+1] + r[a*4+3], r[b*4+1] + r[b*4+3]);
		r[a*4] = l; r[a*4+1] = t; r[a*4+2] = rr - l; r[a*4+3] = bt - t;
	}
	private void op(int code, int a, int b, int c, int d) { mix(code); mix(a); mix(b); mix(c); mix(d); }

	@Override public int width() { return real.width(); }
	@Override public int height() { return real.height(); }
	@Override public void save() { mix(1); }
	@Override public void restore() { mix(2); }
	@Override public void clip(int x, int y, int w, int h) { op(3, x, y, w, h); }
	@Override public void translate(int dx, int dy) { op(4, dx, dy, 0, 0); }
	@Override public void transform(PartTransform t) {
		mix(t.hashCode());
	}
	@Override public void setAlpha(float alpha) { op(5, Float.floatToIntBits(alpha), 0, 0, 0); }
	@Override public void setColor(int argb) { op(6, argb, 0, 0, 0); }
	@Override public void fillRect(int x, int y, int w, int h) { op(7, x, y, w, h); }
	@Override public void fillRoundRect(int x, int y, int w, int h, int arc) { op(8, x, y, w, h); mix(arc); }
	@Override public void fillOval(int x, int y, int w, int h) { op(9, x, y, w, h); }
	@Override public void drawRect(int x, int y, int w, int h) { op(10, x, y, w, h); }
	@Override public void drawRoundRect(int x, int y, int w, int h, int arc) { op(11, x, y, w, h); mix(arc); }
	@Override public void drawOval(int x, int y, int w, int h) { op(12, x, y, w, h); }
	@Override public void drawLine(int x1, int y1, int x2, int y2) { op(13, x1, y1, x2, y2); }
	@Override public void invertRect(int x, int y, int w, int h) { op(14, x, y, w, h); }
	@Override public void invertRoundRect(int x, int y, int w, int h, int arc) { op(15, x, y, w, h); mix(arc); }
	@Override public void invertOval(int x, int y, int w, int h) { op(16, x, y, w, h); }
	@Override public void fillCheckerboard(int x, int y, int w, int h) { op(17, x, y, w, h); }
	@Override public void drawImage(HzImage img, int x, int y) { image(img); op(18, x, y, 0, 0); }
	@Override public void drawImage(HzImage img, int x, int y, int w, int h, boolean smooth) { image(img); op(19, x, y, w, h); mix(smooth ? 1 : 0); }
	/** a picture by which one it is and its changes (HzImage.changed/repainted: the real Gfx's copy is made again then) */
	private void image(HzImage img) {
		if (img == null) { mix(0); return; }
		if (img.drawable == null || img.drawnVersion != img.version) unsure = true;
		mix(System.identityHashCode(img)); mix(img.width); mix(img.height);
		// (a part's picture: its version kept apart, so a shape redrawn in a few places of its picture is drawn again only there)
		if (depth > 0) { key = (key ^ img.version) * 0x100000001B3L + 31; itemImages++; itemImage = img; itemImageVersion = img.version; }
		else mix(img.version);
	}
	@Override public void setFont(String name, int size, int style) { real.setFont(name, size, style); mix(name == null ? 0 : name.hashCode()); mix(size); mix(style); }
	@Override public int textWidth(String s) { return real.textWidth(s); }
	@Override public int ascent() { return real.ascent(); }
	@Override public int descent() { return real.descent(); }
	@Override public int leading() { return real.leading(); }
	@Override public void drawText(String s, int x, int y) { op(20, x, y, s == null ? 0 : s.hashCode(), s == null ? 0 : s.length()); }
	@Override public double pixelScale() { return real.pixelScale(); }
	@Override public int[] getPixels(int x, int y, int w, int h) { unsure = true; readBack = true; return new int[Math.max(0, w) * Math.max(0, h)]; }
	@Override public void putPixels(int[] argb, int x, int y, int w, int h) { op(21, x, y, w, h); mix(java.util.Arrays.hashCode(argb)); }
}
