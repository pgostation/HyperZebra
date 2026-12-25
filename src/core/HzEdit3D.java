/**
 * Editing the card's 3D space in the browser player's card window (3D-BASIC-SPEC-ja.md §10, 0.5): what the desktop's
 * Scene3DCardEdit does with a Swing view, with the same editor ({@link Scene3DEditor}) driven by the player's loop and drawn
 * over the card by CardRenderer. Objects ▸ Edit 3D Space starts and ends it; New Model 3D / New Camera 3D / New Light 3D put
 * one in front of the card's camera and start it with that chosen. A press chooses and drags handles (W/E/R: move, turn,
 * size; Shift snaps), Option- or Control-drag orbits an editor's camera of its own (its picture over the card then), the
 * wheel comes closer, F frames the chosen thing, Esc (or another card) ends it. While the background is edited, its space is.
 */
final class HzEdit3D {
	private HzEdit3D() {}

	private static Scene3DEditor ed;
	private static OCard card;
	private static boolean pressing;

	static boolean active() {
		OStack st = HZ.stack();
		if (ed != null && (st == null || st.curCard != card)) stop(); // (another card: it ends)
		return ed != null;
	}
	/** The editor while editing (tests) */
	static Scene3DEditor editor() { return active() ? ed : null; }
	/**
	 * The card's space is edited from the editor's own camera (orbiting, F, the wheel): CardRenderer leaves out the card's
	 * own drawing of it, from the card's camera, which showed under the editor's picture (its sky see-through): everything twice
	 */
	static boolean ownView(OCard cd) { Scene3DEditor e = ed; return e != null && cd != null && cd == card && !e.throughCamera; }

	static void toggle() { if (active()) stop(); else start(null); }
	/** Objects ▸ View Through Card Camera: back to what the card shows after orbiting, F or the wheel (or away from it) */
	static void toggleCameraView() { if (active()) ed.setCameraView(!ed.throughCamera); }

	private static OCardBase owner() {
		OStack st = HZ.stack();
		if (st == null || st.curCard == null) return null;
		OCard cd = st.curCard;
		return HZ.editingBackground() && cd.bg != null ? cd.bg : cd;
	}

	static void start(ONode3D choose) {
		OCardBase owner = owner();
		if (owner == null) return;
		OStack st = HZ.stack();
		if (HzAuthTool.active() || HzPaint.active()) { try { TTalk.doScriptforMenu("choose browse tool"); } catch (xTalkException ignored) {} } // (their clicks are not the editor's)
		Scene3DPart world = Scene3DWorld.of(owner, true);
		Scene3DEditor e = new Scene3DEditor(world);
		e.overCard = true;
		e.throughCamera = true;
		e.width = Math.max(1, st.width); e.height = Math.max(1, st.height);
		e.onClose = HzEdit3D::stop;
		e.onChanged = () -> { owner.changed = true; world.changed(); };
		ed = e; card = st.curCard;
		if (choose != null) e.choose(choose);
	}

	static void stop() {
		ed = null; card = null; pressing = false;
		OStack st = HZ.stack();
		Scene3DPart w = st == null || st.curCard == null ? null : Scene3DWorld.of(st.curCard, false);
		if (w != null) w.repaint();
	}

	/** Objects ▸ New Model 3D / New Camera 3D / New Light 3D */
	static void newNode(int kind) {
		OCardBase owner = owner();
		if (owner == null) return;
		// (a camera: from where the editor looks now, its own camera; already editing this space: it goes on, its view kept)
		Render3DScene.Camera from = active() && !ed.throughCamera ? ed.camera() : null;
		ONode3D n = Scene3DWorld.newNode(owner, kind, from); // (the player keeps no authoring undo)
		if (active() && ed.part == Scene3DWorld.of(owner, false)) ed.choose(n);
		else start(n);
	}

	// ================================================================== the pointer and keys (PlayerLoop)

	static void down(int x, int y, int mods) {
		if (!active()) return;
		pressing = true;
		ed.press(x, y, (mods & (PlayerHost.OPTION | PlayerHost.CONTROL)) != 0, (mods & PlayerHost.SHIFT) != 0);
	}
	static void drag(int x, int y, int mods) { if (active() && pressing) ed.drag(x, y, (mods & PlayerHost.SHIFT) != 0); }
	static void up() { if (active() && pressing) { pressing = false; ed.release(); } }
	static boolean pressing() { return pressing; }
	static void hover(int x, int y) { if (active() && !pressing) ed.hover(x, y); }
	static void wheel(double amount) { if (active()) ed.wheel(amount); }
	/** A key while editing: true when the editor took it (W/E/R/F, Esc) */
	static boolean key(int code, int ch) {
		if (!active()) return false;
		return ed.key(ch > 0 && ch < 0x10000 ? (char) ch : '\0', code == 27 || ch == 27);
	}

	// ================================================================== drawing (CardRenderer, over the card)

	private static int[] pixels;

	static void draw(Gfx g) {
		if (!active()) return;
		int w = ed.width, h = ed.height;
		if (!ed.throughCamera) { // orbiting: the editor's own view of the space over the card
			if (pixels == null || pixels.length != w * h) pixels = new int[w * h];
			if (ed.render(w, h, pixels)) g.drawImage(new HzImage(w, h, pixels.clone()), 0, 0);
		}
		ed.draw(new GfxPainter(g));
	}

	/** The editor's drawing with the core's Gfx: wide lines as a few side by side, the arrow heads filled row by row */
	private static final class GfxPainter implements Scene3DEditor.Painter {
		private final Gfx g;
		private int width = 1;
		private boolean dashed;
		GfxPainter(Gfx g) { this.g = g; }
		public void color(int argb) { g.setColor(argb); }
		public void stroke(float w, boolean d) { width = Math.max(1, Math.round(w)); dashed = d; }
		public void line(int x1, int y1, int x2, int y2) {
			if (dashed) {
				double len = Math.hypot(x2 - x1, y2 - y1);
				int n = (int) Math.max(1, len / 7);
				for (int i = 0; i < n; i += 1) {
					double a = i / (double) n, b = Math.min(1, (i + 4.0 / 7) / n);
					g.drawLine((int) Math.round(x1 + (x2 - x1) * a), (int) Math.round(y1 + (y2 - y1) * a), (int) Math.round(x1 + (x2 - x1) * b), (int) Math.round(y1 + (y2 - y1) * b));
				}
				return;
			}
			int half = width / 2;
			boolean steep = Math.abs(y2 - y1) > Math.abs(x2 - x1);
			for (int k = -half; k <= width - 1 - half; k++) {
				if (steep) g.drawLine(x1 + k, y1, x2 + k, y2); else g.drawLine(x1, y1 + k, x2, y2 + k);
			}
		}
		public void rect(int x, int y, int w, int h) { int o = width / 2; for (int k = 0; k < width; k++) g.drawRect(x - o + k, y - o + k, w + 2 * (o - k), h + 2 * (o - k)); }
		public void fillRect(int x, int y, int w, int h) { g.fillRect(x, y, w, h); }
		public void oval(int x, int y, int w, int h) { g.drawOval(x, y, w, h); }
		public void fillPolygon(int[] xs, int[] ys) {
			int top = Integer.MAX_VALUE, bottom = Integer.MIN_VALUE;
			for (int y : ys) { top = Math.min(top, y); bottom = Math.max(bottom, y); }
			for (int y = top; y <= bottom; y++) {
				double l = Double.MAX_VALUE, r = -Double.MAX_VALUE;
				for (int i = 0; i < xs.length; i++) {
					int j = (i + 1) % xs.length;
					int ya = ys[i], yb = ys[j];
					if (ya == yb) { if (ya == y) { l = Math.min(l, Math.min(xs[i], xs[j])); r = Math.max(r, Math.max(xs[i], xs[j])); } continue; }
					if (y < Math.min(ya, yb) || y > Math.max(ya, yb)) continue;
					double x = xs[i] + (xs[j] - xs[i]) * (y - ya) / (double) (yb - ya);
					l = Math.min(l, x); r = Math.max(r, x);
				}
				if (l <= r) g.fillRect((int) Math.round(l), y, Math.max(1, (int) Math.round(r - l)), 1);
			}
		}
		public void text(String s, int x, int y, float size) { g.setFont("Geneva", Math.round(size), 0); g.drawText(s, x, y); }
		public int textWidth(String s, float size) { g.setFont("Geneva", Math.round(size), 0); return g.textWidth(s); }
		public int textHeight(float size) { g.setFont("Geneva", Math.round(size), 0); return g.ascent() + g.descent(); }
	}
}
