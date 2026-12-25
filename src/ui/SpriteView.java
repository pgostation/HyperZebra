import java.awt.AlphaComposite;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/**
 * The desktop's sprite layer (SPRITE-GAMELOOP-SPEC-ja.md §3.3): one view over the whole card, among the card's part views at
 * the card's spriteLayer, that draws every sprite the card shows (SpriteLayer.shown) - no Swing component per sprite. It takes
 * the mouse only where a pickable sprite is (contains), so clicks elsewhere go on to the parts and the card under it, and
 * sends a sprite mouseDown, mouseStillDown, mouseUp and mouseDoubleClick as a shape's view does (GShape).
 */
final class SpriteView extends JComponent implements MouseListener {
	private static final long serialVersionUID = 1L;
	private final OCard card;
	/** The view on the card window now, or null */
	private static SpriteView shown;

	private SpriteView(OCard card) {
		this.card = card;
		setOpaque(false);
		addMouseListener(this);
	}

	/** Puts the card's sprite view among its part views (a new one each time the card is built: the pane was emptied) */
	static void install(OCard cd) {
		Runnable run = () -> {
			PCARD pc = PCARD.pc;
			if (pc == null || pc.mainPane == null || pc.stack == null || pc.stack.curCard != cd) return;
			if (shown != null && shown.getParent() != null) shown.getParent().remove(shown);
			SpriteView v = new SpriteView(cd);
			v.setBounds(PCARD.toPhysical(0, 0, cd.stack.width, cd.stack.height));
			pc.mainPane.add(v, place(cd, pc));
			shown = v;
			v.repaint();
			if (SpriteWindow.isOpen()) SpriteWindow.refresh(); // (another card: its sprites)
		};
		if (SwingUtilities.isEventDispatchThread()) run.run(); else SwingUtilities.invokeLater(run);
	}
	/** Whether the card shown has its view in the pane */
	static boolean installed(OCard cd) { SpriteView v = shown; return v != null && v.card == cd && v.getParent() != null && PCARD.pc != null && v.getParent() == PCARD.pc.mainPane; }

	/** Its place in the pane's order (0: the front): just behind the card's parts that are over the layer */
	private static int place(OCard cd, PCARD pc) {
		java.util.List<OObject> order = cd.stacking();
		int behind = -1;
		for (int i = Math.min(cd.spriteLayer, order.size()); i < order.size(); i++) {
			for (JComponent c : PartViews.views3DOf(order.get(i))) {
				java.awt.Component top = c;
				while (top.getParent() != null && top.getParent() != pc.mainPane) top = top.getParent();
				if (top.getParent() == pc.mainPane) behind = Math.max(behind, pc.mainPane.getComponentZOrder(top));
			}
		}
		return Math.min(behind + 1, pc.mainPane.getComponentCount());
	}

	@Override public boolean contains(int x, int y) {
		if (HZ.stack() == null || HZ.stack().curCard != card) return false;
		if (SpriteWindow.moving) { double s = Host.get().scale(); return SpriteLayer.at(card, x / s, y / s) != null || dragging != null; }
		if (!GShape.receivesMouse()) return false;
		double s = Host.get().scale();
		return SpriteLayer.at(card, x / s, y / s) != null;
	}

	// ================================================================== drawing

	/** The pictures as Swing draws them, with the HzImage version each holds (a tile layer's chunk is made again in place) */
	private record Kept(BufferedImage image, int version) {}
	private static final java.util.Map<HzImage, Kept> PICTURES = new java.util.WeakHashMap<>();
	private static BufferedImage picture(HzImage p) {
		synchronized (PICTURES) {
			Kept k = PICTURES.get(p);
			if (k == null || k.version != p.version) {
				BufferedImage b = k != null ? k.image : new BufferedImage(p.width, p.height, BufferedImage.TYPE_INT_ARGB);
				// the same ints into the raster in one copy (setRGB went through the colour model a pixel at a time: an emitter's
				// picture, new every frame, was most of Hozuki Night's title on the event thread). The raster stays managed
				b.getRaster().setDataElements(0, 0, p.width, p.height, p.argb);
				k = new Kept(b, p.version);
				PICTURES.put(p, k);
			}
			return k.image;
		}
	}

	@Override protected void paintComponent(Graphics g0) {
		if (card.stack == null) return; // (its stack closed: the view goes with the card window's next card)
		Rectangle want = PCARD.toPhysical(0, 0, card.stack.width, card.stack.height);
		if (!getBounds().equals(want)) setBounds(want); // (another zoom)
		Graphics2D g = (Graphics2D) g0.create();
		try {
			double s = Host.get().scale();
			g.scale(s, s);
			PartTransform shake = SpriteLayer.shakeTransform(card); // (shake camera: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2)
			if (shake != null) g.transform(new java.awt.geom.AffineTransform(shake.a(), shake.b(), shake.c(), shake.d(), shake.x(), shake.y()));
			AlphaComposite opaque = AlphaComposite.SrcOver;
			for (Object o : SpriteLayer.stacked(card)) {
				if (o instanceof OPictureLayer pl) {
					// a picture layer: its copies of the picture on the screen (§5.3)
					java.util.List<TileLayers.Piece> ps = PictureLayers.pieces(card, pl);
					if (ps.isEmpty()) continue;
					float alpha = (float) Math.min(1, pl.opacity / 100);
					g.setComposite(alpha >= 1 ? opaque : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
					g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
					for (TileLayers.Piece pc : ps) g.drawImage(picture(pc.picture()), pc.x(), pc.y(), pc.w(), pc.h(), null);
					continue;
				}
				if (o instanceof OEmitter em) {
					// an emitter: its particles painted by the core into one picture (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.3)
					TileLayers.Piece pc = Emitters.piece(card, em);
					if (pc == null) continue;
					g.setComposite(opaque);
					g.drawImage(picture(pc.picture()), pc.x(), pc.y(), null);
					continue;
				}
				if (o instanceof OTileLayer tl) {
					// a tile layer: its chunks on the screen (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.2)
					java.util.List<TileLayers.Piece> ps = TileLayers.pieces(card, tl);
					if (ps.isEmpty()) continue;
					float alpha = (float) Math.min(1, tl.opacity / 100) * TileLayers.editAlpha(tl);
					if (tl == TileLayers.editLayer && (!tl.getVisible() || tl.opacity <= 0)) alpha = 0.6f; // (a hidden layer being painted)
					g.setComposite(alpha >= 1 ? opaque : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
					g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
					for (TileLayers.Piece pc : ps) g.drawImage(picture(pc.picture()), pc.x(), pc.y(), pc.w(), pc.h(), null);
					continue;
				}
				OSprite sp = (OSprite) o;
				if (!sp.getVisible() || sp.opacity <= 0) continue;
				HzImage p = SpriteLayer.picture(sp);
				if (p == null && sp.fill == 0) continue;
				sp.drawn = SpriteLayer.screenBounds(sp, card);
				Object[] at = SpriteLayer.placed(sp, card); // (with a timeline's pose of it)
				if (at == null) continue;
				PartTransform t = (PartTransform) at[0];
				float alpha = (Float) at[1];
				// (its blendingMode: added, multiplied … over what is under it, pixel by pixel as the core and the browser do it)
				g.setComposite(BlendModes.drawn(sp.blendMode) ? new BlendComposite(sp.blendMode, alpha)
					: alpha >= 1 ? opaque : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
				double w = sp.width(), h = sp.height();
				int iw = (int) Math.round(w), ih = (int) Math.round(h);
				if (iw <= 0 || ih <= 0) continue;
				double cx = t.px(sp.x, sp.y), cy = t.py(sp.x, sp.y); // (where its centre goes)
				if (t.b() == 0 && t.c() == 0 && t.a() == 1 && t.d() == 1) {
					// only moved: the picture as it is (or the rectangle)
					int x = (int) Math.round(cx - w / 2), y = (int) Math.round(cy - h / 2);
					if (p != null) {
						g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, sp.smooth ? RenderingHints.VALUE_INTERPOLATION_BILINEAR : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
						g.drawImage(picture(p), x, y, iw, ih, null);
					} else {
						g.setColor(new java.awt.Color(sp.fill, true));
						g.fillRect(x, y, iw, ih);
					}
					continue;
				}
				// turned, scaled or flipped: the picture so made once and kept (many sprites share a few turns), then put in place
				Turned tp = turned(p, sp.fill, iw, ih, t.a(), t.b(), t.c(), t.d(), sp.smooth);
				g.drawImage(tp.image, (int) Math.round(cx + tp.ox), (int) Math.round(cy + tp.oy), null);
			}
		} finally { g.dispose(); }
	}

	/** A turned picture and where its top left is from the sprite's centre */
	private record Turned(BufferedImage image, int ox, int oy) {}
	/** The turned pictures, by what they show and the turn (rounded): the last ones used */
	private static final java.util.Map<String, Turned> TURNED = new java.util.LinkedHashMap<>(256, 0.75f, true) {
		@Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Turned> e) { return size() > 4096; }
	};
	private static Turned turned(HzImage p, int fill, int iw, int ih, double a, double b, double c, double d, boolean smooth) {
		// (a turn of 1/2 degree and a scale of 1/256 look the same)
		long qa = Math.round(a * 512), qb = Math.round(b * 512), qc = Math.round(c * 512), qd = Math.round(d * 512);
		String key = (p == null ? "f" + fill : "p" + System.identityHashCode(p)) + ":" + iw + "x" + ih + ":" + qa + "," + qb + "," + qc + "," + qd + (smooth ? "s" : "");
		synchronized (TURNED) {
			Turned t = TURNED.get(key);
			if (t != null) return t;
			AffineTransform lin = new AffineTransform(qa / 512.0, qb / 512.0, qc / 512.0, qd / 512.0, 0, 0);
			java.awt.geom.Rectangle2D box = lin.createTransformedShape(new java.awt.geom.Rectangle2D.Double(-iw / 2.0, -ih / 2.0, iw, ih)).getBounds2D();
			int ox = (int) Math.floor(box.getMinX()), oy = (int) Math.floor(box.getMinY());
			int bw = Math.max(1, (int) Math.ceil(box.getMaxX()) - ox), bh = Math.max(1, (int) Math.ceil(box.getMaxY()) - oy);
			BufferedImage img = new BufferedImage(Math.min(bw, 4096), Math.min(bh, 4096), BufferedImage.TYPE_INT_ARGB_PRE);
			Graphics2D g = img.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, smooth ? RenderingHints.VALUE_INTERPOLATION_BILINEAR : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
			g.translate(-ox, -oy);
			g.transform(lin);
			if (p != null) g.drawImage(picture(p), -iw / 2, -ih / 2, iw, ih, null);
			else { g.setColor(new java.awt.Color(fill, true)); g.fillRect(-iw / 2, -ih / 2, iw, ih); }
			g.dispose();
			t = new Turned(img, ox, oy);
			TURNED.put(key, t);
			return t;
		}
	}

	// ================================================================== the mouse (as GShape)

	private OSprite pressed;
	private boolean mouseDownSent, secondClick;
	/** Objects > Sprites…'s Move on Card: the sprite dragged, where the press was from its centre, the undo step */
	private OSprite dragging;
	private double dragDx, dragDy;
	private AuthoringUndo.Snapshot dragBefore;
	/** The sprite the pointer is over (mouseEnter sent), or null */
	private OSprite over;
	private final java.awt.event.MouseMotionAdapter drag = new java.awt.event.MouseMotionAdapter() {
		@Override public void mouseMoved(MouseEvent e) { pointer(at(e)); }
		@Override public void mouseDragged(MouseEvent e) {
			if (dragging == null) return;
			double s = Host.get().scale();
			dragging.x = Math.round(e.getX() / s - dragDx); dragging.y = Math.round(e.getY() / s - dragDy);
			dragging.changed();
		}
	};
	{ addMouseMotionListener(drag); }

	private OSprite at(MouseEvent e) { double s = Host.get().scale(); return SpriteLayer.at(card, e.getX() / s, e.getY() / s); }

	@Override public void mousePressed(MouseEvent e) {
		if (SpriteWindow.moving) {
			OSprite s = at(e);
			if (s == null) return;
			double sc = Host.get().scale();
			dragging = s; dragDx = e.getX() / sc - s.x; dragDy = e.getY() / sc - s.y;
			dragBefore = AuthoringUndo.capture();
			SpriteWindow.select(s);
			return;
		}
		mouseDownSent = false;
		GUI.mouseDowned();
		if (HZ.editMode != 0 || PCARD.pc.stack == null) return;
		GUI.reclaimFocusFromField();
		GUI.noteClickLoc(e);
		pressed = at(e);
		if (pressed == null) return;
		SpriteLayer.noteClick(pressed);
		mouseDownSent = TTalk.idle;
		if (mouseDownSent) TTalk.closeOpenFieldByUser();
		secondClick = mouseDownSent && GUI.doublePress(e, pressed);
		if (mouseDownSent && !secondClick) {
			TTalk.CallMessage("mouseDown", pressed);
			GUI.startStillDown(pressed);
		}
	}
	@Override public void mouseReleased(MouseEvent e) {
		if (dragging != null) {
			OSprite s = dragging;
			dragging = null;
			if (dragBefore != null) AuthoringUndo.commit(dragBefore);
			dragBefore = null;
			SpriteWindow.select(s);
			return;
		}
		GUI.mouseUped();
		boolean sent = mouseDownSent;
		mouseDownSent = false;
		OSprite to = pressed;
		pressed = null;
		if (HZ.editMode != 0 || to == null) return;
		if (at(e) != to) return; // (let go elsewhere: no mouseUp, as a button)
		if (sent) {
			TTalk.CallMessage(secondClick ? "mouseDoubleClick" : "mouseUp", to);
			GUI.mouseDown = false;
		} else GUI.mouseClicked();
	}
	@Override public void mouseClicked(MouseEvent e) {}
	@Override public void mouseEntered(MouseEvent e) { pointer(at(e)); }
	@Override public void mouseExited(MouseEvent e) { pointer(null); }
	/** mouseLeave and mouseEnter as the pointer goes from one sprite to another, as a shape's view in a 3D scene does */
	private void pointer(OSprite now) {
		if (now == over || SpriteWindow.moving) return;
		OSprite was = over;
		over = now;
		if (!TTalk.idle || HZ.editMode != 0 || !GShape.receivesMouse()) return;
		if (was != null && SpriteLayer.alive(was)) TTalk.CallMessage("mouseLeave", was);
		if (now != null) TTalk.CallMessage("mouseEnter", now);
	}
}
