/**
 * Shapes (OShape) in the browser player, drawn as the desktop's ShapeView draws them: OShape.renderOpaque - its shadows,
 * outlines, fill (colour, linear or radial gradient, texture) and stroke, antialiased and rotated - into a picture of the
 * shape's rectangle with its padding around it, at the screen's pixel scale (up to 4, as OShape.render), then that picture
 * faded by the shape's opacity over the card at (left, top) less the padding. In the browser, java.awt is the web class
 * library's (THzGraphics: the paints, ConvolveOp for blurred shadows, glyph ink areas for text shapes); on the JVM it is
 * Java2D, so PlayerSim and RenderCheck draw them as the desktop does.
 *
 * A shape's picture is kept until something it is drawn from changes (moving it or fading it needs no new one); a picture of
 * the same size is drawn over in place (HzImage.repainted), so an animation does not make a new canvas a frame. The pictures
 * kept are at most KEEP_BYTES, the ones drawn least recently dropped first. SVG filters use the shared SvgFilter renderer.
 * A blurred shadow of a rotated shape is placed unrotated (the class library draws images
 * axis-aligned).
 */
final class HzShapes {
	private HzShapes() {}

	static final long KEEP_BYTES = 96L << 20;
	private static final class Kept { String key; HzImage image; int pad; long bytes; }
	private static final java.util.LinkedHashMap<OShape, Kept> kept = new java.util.LinkedHashMap<>(64, 0.75f, true);
	private static long keptBytes;

	static void draw(Gfx g, OShape s) { draw(g, s, 1); }
	/** Drawn faded by alpha (an animation's opacity) as well as by the shape's own opacity. */
	static void draw(Gfx g, OShape s, float alpha) {
		if (s.opacity <= 0 || alpha <= 0 || s.width < 0 || s.height < 0) return;
		double scale = Math.max(1, Math.min(4, g.pixelScale()));
		Kept k = picture(s, scale);
		if (k == null) return;
		int x = s.left - k.pad, y = s.top - k.pad, w = s.width + 2 * k.pad, h = s.height + 2 * k.pad;
		g.save();
		if (s.opacity * alpha < 1) g.setAlpha(s.opacity * alpha);
		if (k.image.width == w && k.image.height == h) g.drawImage(k.image, x, y);
		else g.drawImage(k.image, x, y, w, h, true);
		g.restore();
	}

	/** The shape's picture at that scale: the kept one, or drawn now */
	private static Kept picture(OShape s, double scale) {
		String key = key(s, scale);
		Kept k = kept.get(s);
		if (k != null && k.key.equals(key)) return k;
		int pad = s.padding();
		int iw = (int) Math.ceil((s.width + 2 * pad) * scale), ih = (int) Math.ceil((s.height + 2 * pad) * scale);
		if (iw <= 0 || ih <= 0) return null;
		if ((long) iw * ih > 16_000_000) { // (as OShape.render: too large to draw apart at this scale) once at 1
			scale = 1; iw = s.width + 2 * pad; ih = s.height + 2 * pad;
			if ((long) iw * ih > 16_000_000) return null;
		}
		long pt = Prof3D.t();
		int[] px = scenePixels(s, scale, pad, iw, ih, k != null && k.image.width == iw && k.image.height == ih);
		if (px == null) {
			java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(iw, ih, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D g2 = bi.createGraphics();
			g2.scale(scale, scale);
			g2.translate(pad, pad);
			try { s.renderOpaque(g2); }
			catch (RuntimeException e) { System.out.println("Shape " + s.id + " not drawn: " + e); }
			finally { g2.dispose(); }
			Prof3D.add(Prof3D.SHAPE_RENDER, pt);
			pt = Prof3D.t();
			px = bi.getRGB(0, 0, iw, ih, null, 0, iw);
			Prof3D.add(Prof3D.SHAPE_GETRGB, pt);
		} else Prof3D.add(Prof3D.SHAPE_RENDER, pt);
		pt = Prof3D.t();
		try {
		if (k != null && k.image.width == iw && k.image.height == ih) {
			int n = changedRuns(k.image.argb, px, iw, ih);
			System.arraycopy(px, 0, k.image.argb, 0, px.length);
			// (a copy: the next shape redrawn in the frame reuses runs before this one's canvas takes its regions)
			if (n >= 0) k.image.repainted(java.util.Arrays.copyOf(runs, n * 4), n); else k.image.repainted();
		} else {
			if (k != null) keptBytes -= k.bytes;
			k = new Kept();
			k.image = new HzImage(iw, ih, px);
			k.bytes = 4L * iw * ih;
			keptBytes += k.bytes;
			kept.put(s, k);
		}
		} finally { Prof3D.add(Prof3D.SHAPE_DIFF, pt); }
		k.key = key;
		k.pad = pad;
		// the least recently drawn go (this one is the most recent)
		for (java.util.Iterator<java.util.Map.Entry<OShape, Kept>> it = kept.entrySet().iterator(); keptBytes > KEEP_BYTES && it.hasNext(); ) {
			java.util.Map.Entry<OShape, Kept> e = it.next();
			if (e.getValue() == k) break;
			keptBytes -= e.getValue().bytes;
			it.remove();
		}
		return k;
	}

	/** The pixels a 3D scene's shape draws, copied from its picture as they are: what renderOpaque gives when it draws that
	 *  picture at 1:1 (no rotation, filter or sprite; the pad and the size whole pixels at this scale, at most 3 as
	 *  Scene3DPart.paint takes it), without drawing it into a BufferedImage and reading that back (two copies of a 1080p picture
	 *  at every frame). Null: draw it the usual way. reuse: the result is copied out at once (a buffer kept for it) */
	private static int[] scenePixels(OShape s, double scale, int pad, int iw, int ih, boolean reuse) {
		Scene3DPart p = s.scene3d;
		if (p == null || s.spriteFrame != null || s.rotation % 360 != 0 || UiHost.get().svgFilterActive(s.svgFilter) || scale > 3) return null;
		double ops = pad * scale, pws = s.width * scale, phs = s.height * scale;
		int op = (int) Math.round(ops), pw = (int) Math.round(pws), ph = (int) Math.round(phs);
		if (ops != op || pws != pw || phs != ph || pw <= 0 || ph <= 0 || iw != pw + 2 * op || ih != ph + 2 * op) return null;
		if (p.world) UiHost.get().boards3DPictures(p);
		java.awt.image.BufferedImage img = p.picture(pw, ph);
		if (img == null || img.getType() != java.awt.image.BufferedImage.TYPE_INT_ARGB) return null; // (the reason drawn the usual way)
		int[] src = ((java.awt.image.DataBufferInt) img.getRaster().getDataBuffer()).getData();
		int[] px;
		if (reuse) {
			if (scratch.length != iw * ih) scratch = new int[iw * ih];
			px = scratch;
			// the frame round the picture: clear (the buffer had another shape's pixels)
			java.util.Arrays.fill(px, 0, op * iw, 0);
			java.util.Arrays.fill(px, (op + ph) * iw, iw * ih, 0);
			for (int y = op; y < op + ph; y++) { java.util.Arrays.fill(px, y * iw, y * iw + op, 0); java.util.Arrays.fill(px, y * iw + op + pw, (y + 1) * iw, 0); }
		} else px = new int[iw * ih];
		for (int y = 0; y < ph; y++) System.arraycopy(src, y * pw, px, (y + op) * iw + op, pw);
		return px;
	}
	private static int[] scratch = new int[0];

	/** Tiles of TILE x TILE pixels compared; changed ones next to each other in a band make one run */
	static final int TILE = 32;
	private static int[] runs = new int[64];
	/** The regions where now differs from was (runs of changed tiles, band by band, into runs as {x, y, w, h}), how many;
	 *  -1 when most of it changed (then the whole picture goes) */
	static int changedRuns(int[] was, int[] now, int w, int h) {
		int n = 0, changed = 0, tilesX = (w + TILE - 1) / TILE;
		for (int ty = 0; ty < h; ty += TILE) {
			int th = Math.min(TILE, h - ty), runStart = -1;
			for (int tx = 0; tx <= tilesX; tx++) {
				boolean diff = false;
				if (tx < tilesX) {
					int x0 = tx * TILE, tw = Math.min(TILE, w - x0);
					for (int y = ty; y < ty + th && !diff; y++) {
						for (int i = y * w + x0, end = i + tw; i < end; i++) if (was[i] != now[i]) { diff = true; break; }
					}
				}
				if (diff) { changed++; if (runStart < 0) runStart = tx; continue; }
				if (runStart >= 0) {
					if (n * 4 + 4 > runs.length) runs = java.util.Arrays.copyOf(runs, runs.length * 2);
					int x0 = runStart * TILE;
					runs[n * 4] = x0; runs[n * 4 + 1] = ty; runs[n * 4 + 2] = Math.min(w, tx * TILE) - x0; runs[n * 4 + 3] = th;
					n++; runStart = -1;
				}
			}
		}
		int tiles = tilesX * ((h + TILE - 1) / TILE);
		return changed * 2 > tiles ? -1 : n;
	}

	/** Everything the shape's picture is drawn from (not its place on the card, not its opacity) */
	static String key(OShape s, double scale) {
		StringBuilder b = new StringBuilder(96);
		b.append(scale).append('|').append(s.kind).append('|').append(s.width).append('x').append(s.height).append('|').append(s.rotation)
			.append('|').append(s.pathData).append('|').append(s.text).append('|').append(s.fontFamily).append(s.fontSize).append(s.bold)
			.append('|').append(s.sides).append('|').append(rgb(s.fillColor)).append(rgb(s.strokeColor)).append(s.strokeWidth)
			.append('|').append(rgb(s.gradientStart)).append(rgb(s.gradientEnd)).append(s.radialGradient)
			.append(UiHost.get().svgFilterText(s.svgFilter)).append(s.gradientX1).append(',').append(s.gradientY1).append(',').append(s.gradientX2).append(',').append(s.gradientY2)
			.append('|').append(System.identityHashCode(s.texturePng)).append(s.stretchTexture)
			.append("|c").append(s.lookKey()); // a timeline's fill and stroke colours, a text shape's translation (StackShown.shapeText)
		if (s.scene3d != null) b.append("|3d").append(s.scene3d.revisionNow()).append(',').append(Scene3DPart.frameGeneration); // a 3D scene: its nodes, and pictures come back later
		for (OShape.Outline o : s.outlines) b.append("|o").append(o.width).append(rgb(o.color));
		for (OShape.Shadow d : s.shadows) b.append("|s").append(d.dx).append(',').append(d.dy).append(',').append(d.blur).append(',').append(d.spread).append(rgb(d.color));
		return b.toString();
	}
	private static String rgb(java.awt.Color c) { return c == null ? "n;" : Integer.toHexString(c.getRGB()) + ";"; }

	/** Forgets the kept pictures (a stack closed) */
	static void clear() { kept.clear(); keptBytes = 0; }
}
