import java.util.ArrayList;
import java.util.List;

/**
 * The picture layers of the card shown (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3): made and deleted, found by name, number
 * or id, drawn (repeated as they say, at the layer's scroll times their parallax, flowed by their scrollSpeed), stepped by the
 * game loop. A layer is drawn where it is: card x = (origin + flow - scroll × parallax) × zoom.
 */
final class PictureLayers {
	private PictureLayers() {}

	static OPictureLayer create(OCardBase owner, String name, String picture) {
		OPictureLayer l = new OPictureLayer(owner, SpriteLayer.nextId(owner));
		l.name = name == null ? "" : name;
		l.picture = picture == null ? "" : picture;
		owner.pictureLayers.add(l);
		owner.changed = true;
		OStack st = owner.stack;
		if (st != null && st.curCard != null && (owner == st.curCard || owner == st.curCard.bg)) UiHost.get().spriteLayerBuilt(st.curCard);
		repaint(l);
		return l;
	}
	static void delete(OPictureLayer l) {
		OCardBase o = l.owner();
		if (o == null) return;
		repaint(l);
		o.pictureLayers.remove(l);
		o.changed = true;
	}

	static OPictureLayer find(OCardBase owner, String ref, boolean byId) {
		if (owner == null) return null;
		String r = ref.trim();
		if (byId) { for (OPictureLayer l : owner.pictureLayers) if (Integer.toString(l.id).equals(r)) return l; return null; }
		for (OPictureLayer l : owner.pictureLayers) if (!l.name.isEmpty() && l.name.equalsIgnoreCase(r)) return l;
		if (!r.isEmpty() && r.length() < 9 && r.chars().allMatch(Character::isDigit)) {
			int n = Integer.parseInt(r);
			if (n >= 1 && n <= owner.pictureLayers.size()) return owner.pictureLayers.get(n - 1);
		}
		return null;
	}

	/** The picture layers a card shows: its background's, then its own */
	static List<OPictureLayer> shown(OCard cd) {
		List<OPictureLayer> out = new ArrayList<>();
		if (cd == null) return out;
		if (cd.bg != null) out.addAll(cd.bg.pictureLayers);
		out.addAll(cd.pictureLayers);
		return out;
	}
	static boolean any(OCard cd) { return cd != null && (!cd.pictureLayers.isEmpty() || cd.bg != null && !cd.bg.pictureLayers.isEmpty()); }

	/** Whether a shown layer flows by itself (the game loop steps the card for it) */
	static boolean flowing(OCard cd) {
		if (!any(cd)) return false;
		for (OPictureLayer l : shown(cd)) if (l.getVisible() && (l.scrollSpeedX != 0 || l.scrollSpeedY != 0)) return true;
		return false;
	}
	/** A game step of dt seconds: the flowing layers flow (and are drawn again) */
	static void step(OCard cd, double dt) {
		if (!any(cd)) return;
		boolean moved = false;
		for (OPictureLayer l : shown(cd)) {
			if (l.scrollSpeedX == 0 && l.scrollSpeedY == 0) continue;
			int[] wh = size(l);
			l.flowX += l.scrollSpeedX * dt; l.flowY += l.scrollSpeedY * dt;
			// (kept within one picture when it repeats that way, so it does not grow without end)
			if (wh[0] > 0 && l.repeat.contains("x")) l.flowX %= wh[0];
			if (wh[1] > 0 && l.repeat.contains("y")) l.flowY %= wh[1];
			if (l.getVisible()) moved = true;
		}
		if (moved) SpriteLayer.repaintAll(cd);
	}

	/** The layer's picture, or null (a stack icon, colour icon or picture resource by name or id, or a picture file) */
	private static final java.util.Map<OPictureLayer, Object[]> PICTURES = new java.util.WeakHashMap<>();
	static HzImage picture(OPictureLayer l) {
		if (l.picture.isEmpty()) return null;
		synchronized (PICTURES) {
			Object[] kept = PICTURES.get(l);
			if (kept != null && kept[0].equals(l.picture)) return (HzImage) kept[1];
			OStack st = l.stack();
			HzImage img = null;
			if (st != null) for (String type : new String[]{"ICON", "cicn", "PICT"}) {
				int id = SpriteLayer.resourceId(st, l.picture, type);
				if (id != 0) { img = type.equals("ICON") ? HzImages.icon(st, id) : HzImages.resource(st, id, type); if (img != null) break; }
			}
			if (img == null && st != null) img = HzImages.file(st, l.picture);
			PICTURES.put(l, new Object[]{l.picture, img});
			return img;
		}
	}
	/** Its picture's width and height (0,0: none) */
	static int[] size(OPictureLayer l) { HzImage p = picture(l); return p == null ? new int[]{0, 0} : new int[]{p.width, p.height}; }

	/** Where its copies of the picture go on the card now (card pixels; empty: nothing to draw) */
	static List<TileLayers.Piece> pieces(OCard cd, OPictureLayer l) {
		List<TileLayers.Piece> out = new ArrayList<>();
		OStack st = cd.stack;
		if (st == null || !l.getVisible() || l.opacity <= 0) return out;
		HzImage p = picture(l);
		if (p == null || p.width == 0 || p.height == 0) return out;
		double z = cd.spriteZoom;
		double x0 = (l.originX + l.flowX - SpriteLayer.viewX(cd, l.parallaxX)) * z, y0 = (l.originY + l.flowY - SpriteLayer.viewY(cd, l.parallaxY)) * z;
		double w = p.width * z, h = p.height * z;
		boolean rx = l.repeat.contains("x"), ry = l.repeat.contains("y");
		int i0 = 0, i1 = 0, j0 = 0, j1 = 0;
		if (rx) { i0 = (int) Math.floor(-x0 / w); i1 = (int) Math.floor((st.width - x0) / w); }
		if (ry) { j0 = (int) Math.floor(-y0 / h); j1 = (int) Math.floor((st.height - y0) / h); }
		if ((long) (i1 - i0 + 1) * (j1 - j0 + 1) > 100_000) return out; // (a picture of a pixel or two zoomed far out: not drawn)
		for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
			int ax = (int) Math.round(x0 + i * w), bx = (int) Math.round(x0 + (i + 1) * w);
			int ay = (int) Math.round(y0 + j * h), by = (int) Math.round(y0 + (j + 1) * h);
			if (bx <= 0 || by <= 0 || ax >= st.width || ay >= st.height) continue;
			out.add(new TileLayers.Piece(p, ax, ay, bx - ax, by - ay));
		}
		return out;
	}

	static void draw(Gfx g, OCard cd, OPictureLayer l) {
		List<TileLayers.Piece> ps = pieces(cd, l);
		if (ps.isEmpty()) return;
		FrameKey key = g instanceof FrameKey k ? k : null;
		int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
		for (TileLayers.Piece p : ps) { left = Math.min(left, p.x()); top = Math.min(top, p.y()); right = Math.max(right, p.x() + p.w()); bottom = Math.max(bottom, p.y() + p.h()); }
		if (key != null) key.beginItem(l, left, top, right, bottom);
		g.save();
		try {
			float alpha = (float) Math.min(1, l.opacity / 100);
			if (alpha < 1) g.setAlpha(alpha);
			for (TileLayers.Piece p : ps) {
				if (p.w() == p.picture().width && p.h() == p.picture().height) g.drawImage(p.picture(), p.x(), p.y());
				else g.drawImage(p.picture(), p.x(), p.y(), p.w(), p.h(), false);
			}
		} finally {
			g.restore();
			if (key != null) key.endItem();
		}
	}

	static void repaint(OPictureLayer l) {
		OStack st = l.stack();
		OCardBase o = l.owner();
		if (st == null || st.curCard == null || o != st.curCard && o != st.curCard.bg || !Host.get().hasCardWindow()) return;
		synchronized (PICTURES) { PICTURES.remove(l); }
		UiHost.get().spritesChanged(st.curCard, 0, 0, st.width, st.height);
	}
}
