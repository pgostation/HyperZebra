import java.util.ArrayList;
import java.util.List;

/**
 * The particle emitters of the card shown (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4): made, spawned and deleted, found by name,
 * number or id; their particles sent out, moved at each game step (after the sprites move: §4.3) and drawn.
 * <p>
 * The particles are not objects: each emitter keeps them in one number array (place, speed, age, life, turn, spin) and no
 * message or script runs for them. Their random numbers come from the emitter's seed (its id unless set), started again on
 * each visit of the card, so a replay, {@code hz movie} and the browser send the same particles to the same places.
 * They are drawn by the core alike on the desktop, the player and the browser: an emitter's particles painted into one
 * picture of the size they cover (add: the colours of the ones that overlap added), drawn in the sprite layer at the emitter's
 * depth. The game clock moves them, so a paused game holds them still and one step moves them once.
 */
final class Emitters {
	private Emitters() {}

	/** The most particles on a card at once (all its emitters) */
	static final int CARD_MAX = 50_000;
	/** numbers kept for each particle: x, y, vx, vy, age, life, turn, spin */
	static final int STRIDE = 8;

	// ================================================================== the emitters

	static OEmitter create(OCardBase owner, String name, String preset) throws xTalkException {
		OEmitter e = new OEmitter(owner, SpriteLayer.nextId(owner));
		e.name = name == null ? "" : name;
		OStack st = owner.stack;
		e.x = st == null ? 256 : st.width / 2.0; e.y = st == null ? 171 : st.height / 2.0;
		if (preset != null && !preset.isEmpty()) { e.quiet = true; try { e.applyPreset(preset); } finally { e.quiet = false; } }
		owner.emitters.add(e);
		owner.changed = true;
		shownChanged(owner);
		return e;
	}
	/** spawn emitter2D: one of the card shown that is not saved and goes with the card; with a burst preset it goes when done */
	static OEmitter spawn(OCardBase owner, OCard cd, String name, String preset, double[] at) throws xTalkException {
		SpriteLayer.follow(cd);
		int id = SpriteLayer.spawnIdFor();
		OEmitter e = new OEmitter(owner, id);
		e.spawned = true;
		e.name = name == null ? "" : name;
		OStack st = owner.stack;
		e.x = st == null ? 256 : st.width / 2.0; e.y = st == null ? 171 : st.height / 2.0;
		if (at != null) { e.x = at[0]; e.y = at[1]; }
		if (preset != null && !preset.isEmpty()) { e.quiet = true; try { e.applyPreset(preset); } finally { e.quiet = false; } }
		owner.emitters.add(e);
		SpriteLayer.noteSpawned(e);
		shownChanged(owner);
		return e;
	}
	private static void shownChanged(OCardBase owner) {
		OStack st = owner.stack;
		if (st != null && st.curCard != null && (owner == st.curCard || owner == st.curCard.bg)) UiHost.get().spriteLayerBuilt(st.curCard);
	}
	static void delete(OEmitter e) {
		OCardBase o = e.owner();
		if (o == null) return;
		repaint(e);
		o.emitters.remove(e);
		e.count = 0;
		if (e.spawned) SpriteLayer.forgetSpawned(e); else o.changed = true;
		synchronized (CANVASES) { CANVASES.remove(e); }
	}
	/** A copy of an emitter (duplicate): its settings, no particles */
	static OEmitter duplicate(OEmitter original) {
		OCardBase owner = original.owner();
		OEmitter c = original.copy(owner, SpriteLayer.nextId(owner));
		owner.emitters.add(c);
		owner.changed = true;
		shownChanged(owner);
		return c;
	}

	static OEmitter find(OCardBase owner, String ref, boolean byId) {
		if (owner == null) return null;
		String r = ref.trim();
		if (byId) { for (OEmitter e : owner.emitters) if (Integer.toString(e.id).equals(r)) return e; return null; }
		for (OEmitter e : owner.emitters) if (!e.name.isEmpty() && e.name.equalsIgnoreCase(r)) return e;
		if (!r.isEmpty() && r.length() < 9 && r.chars().allMatch(Character::isDigit)) {
			int n = Integer.parseInt(r);
			if (n >= 1 && n <= owner.emitters.size()) return owner.emitters.get(n - 1);
		}
		return null;
	}

	/** The emitters a card shows: its background's, then its own */
	static List<OEmitter> shown(OCard cd) {
		List<OEmitter> out = new ArrayList<>();
		if (cd == null) return out;
		if (cd.bg != null) out.addAll(cd.bg.emitters);
		out.addAll(cd.emitters);
		return out;
	}
	static boolean any(OCard cd) { return cd != null && (!cd.emitters.isEmpty() || cd.bg != null && !cd.bg.emitters.isEmpty()); }

	/** Whether an emitter shown has particles or sends them out now (the game loop runs the card for it) */
	static boolean busy(OCard cd) {
		if (!any(cd)) return false;
		for (OEmitter e : shown(cd)) if (e.count > 0 || e.getVisible() && e.emitting && e.emitRate > 0 && !e.finished) return true;
		return false;
	}
	/** The particles on the card now */
	static int particles(OCard cd) {
		int n = 0;
		if (any(cd)) for (OEmitter e : shown(cd)) n += e.count;
		return n;
	}

	/** A visit of the card begins: its emitters start again (no particles, their time and random numbers from the start) */
	static void visit(OCard cd) {
		for (OEmitter e : shown(cd)) reset(e);
	}
	private static void reset(OEmitter e) {
		e.count = 0; e.owed = 0; e.elapsed = 0; e.started = false; e.finished = false; e.emittedAny = false;
		e.random = seedOf(e);
		synchronized (CANVASES) { CANVASES.remove(e); }
	}
	private static long seedOf(OEmitter e) { return ParticleCore.seedState(e.seed != 0 ? e.seed : e.id); }

	/** start emitter2D: it sends particles out again from its start (its duration counted afresh) */
	static void start(OEmitter e) {
		e.emitting = true; e.finished = false; e.elapsed = 0; e.owed = 0;
		e.changed();
	}
	/** stop emitter2D: no more particles (those out live out their time) */
	static void stop(OEmitter e) {
		e.emitting = false;
		e.changed();
	}

	// ================================================================== the particles

	/** A random number 0 ≤ r < 1 from the emitter's own sequence (SplitMix64) */
	private static double rnd(OEmitter e) { return ParticleCore.unit(e.random += ParticleCore.GOLDEN); }
	private static double between(OEmitter e, double a, double b) { return a == b ? a : a + (b - a) * rnd(e); }

	/**
	 * emit n from emitter2D … [at x,y]: n particles at once, from its emit shape round its loc (or the point given); how many
	 * came out (fewer at its maxParticles or the card's CARD_MAX)
	 */
	static int emit(OEmitter e, OCard cd, int n, double[] at) {
		if (!e.started) begin(e, cd);
		int room = Math.min(e.maxParticles - e.count, CARD_MAX - (cd == null ? 0 : particles(cd)));
		n = Math.max(0, Math.min(n, room));
		for (int i = 0; i < n; i++) add(e, at, 0);
		if (n > 0) { e.emittedAny = true; e.steps++; repaint(e); }
		return n;
	}
	/** It begins (a card's visit, made, a preview again): its random numbers from the start; warmUp: run that long already */
	private static void begin(OEmitter e, OCard cd) {
		e.started = true;
		e.random = seedOf(e);
		int n = (int) Math.round(Math.min(e.warmUp, ParticleCore.MOST_WARM_UP) * ParticleCore.WARM_RATE);
		int room = CARD_MAX - (cd == null ? e.count : particles(cd));
		for (int i = 0; i < n; i++) room = tick(e, cd, 1.0 / ParticleCore.WARM_RATE, room);
	}
	/** One particle out: where the emit shape gives, at the speed, direction and spread; moved on for {@code ahead} seconds */
	private static void add(OEmitter e, double[] at, double ahead) {
		if (e.parts.length < (e.count + 1) * STRIDE) e.parts = java.util.Arrays.copyOf(e.parts, Math.max(64 * STRIDE, Math.min(e.maxParticles, Math.max(e.count * 2, 64)) * STRIDE));
		double ox = 0, oy = 0;
		switch (e.shape) {
			case "circle": { double r = e.shapeA * Math.sqrt(rnd(e)), a = rnd(e) * Math.PI * 2; ox = r * Math.cos(a); oy = r * Math.sin(a); break; }
			case "rect": { ox = (rnd(e) - 0.5) * e.shapeA; oy = (rnd(e) - 0.5) * e.shapeB; break; }
			case "line": { double u = rnd(e); ox = e.shapeA + (e.shapeC - e.shapeA) * u; oy = e.shapeB + (e.shapeD - e.shapeB) * u; break; }
			default: break;
		}
		double bx = at != null ? at[0] : e.x, by = at != null ? at[1] : e.y;
		boolean local = e.space.equals("local");
		double px = (local ? bx - e.x : bx) + ox, py = (local ? by - e.y : by) + oy;
		double ang = Math.toRadians(e.direction + (rnd(e) - 0.5) * e.spread);
		double sp = between(e, e.speedMin, e.speedMax);
		double vx = sp * Math.cos(ang), vy = sp * Math.sin(ang);
		double life = between(e, e.lifeMin, e.lifeMax);
		double spin = between(e, e.spinMin, e.spinMax);
		double turn = e.particle.equals("circle") || e.particle.equals("spark") ? 0 : between(e, e.angleMin, e.angleMax); // (0,360: any)
		int k = e.count * STRIDE;
		float[] p = e.parts;
		p[k] = (float) (px + vx * ahead); p[k + 1] = (float) (py + vy * ahead); p[k + 2] = (float) vx; p[k + 3] = (float) vy;
		p[k + 4] = (float) ahead; p[k + 5] = (float) life; p[k + 6] = (float) (turn + spin * ahead); p[k + 7] = (float) spin;
		e.count++;
	}

	/** A game step of dt seconds (§4.3, after the sprites moved): every emitter shown moves its particles and sends out new ones */
	static void step(OCard cd, double dt) {
		if (!any(cd)) return;
		int room = CARD_MAX - particles(cd);
		for (OEmitter e : shown(cd)) room = stepOne(e, cd, dt, room);
	}
	/** One emitter's step (cd null: a preview, apart from any card); the room left on the card after it */
	private static int stepOne(OEmitter e, OCard cd, double dt, int room) {
		{
			if (cd != null) follow(e, cd);
			if (!e.started) { int had = e.count; begin(e, cd); room -= e.count - had; }
			int[] was = e.drawn;
			int before = e.count;
			room = tick(e, cd, dt, room);
			if (e.count > 0 || before > 0) {
				e.steps++;
				if (cd != null) { e.drawn = bounds(e, cd); repaint(cd, was, e.drawn); }
			}
			if (cd != null && e.deleteWhenDone && e.count == 0 && e.emittedAny && (e.finished || !e.emitting || e.emitRate <= 0)) {
				if (e.spawned) delete(e);
				else e.emitting = false; // (a kept one stays, still: deleting it would change the stack)
			}
		}
		return room;
	}

	/** dt seconds of its particles: they move, new ones come out (at its emitRate, in its duration or each cycle's); the room left */
	private static int tick(OEmitter e, OCard cd, double dt, int room) {
		int before = e.count;
		move(e, dt);
		room += before - e.count;
		if (e.emitting && !e.finished && (e.getVisible() || cd == null)) {
			double t = e.cycle > 0 ? Math.max(0, ParticleCore.sendingTime(e.elapsed + dt, e.duration, e.cycle) - ParticleCore.sendingTime(e.elapsed, e.duration, e.cycle))
				: e.duration > 0 ? Math.max(0, Math.min(dt, e.duration - e.elapsed)) : dt;
			e.owed += e.emitRate * t;
			int n = (int) (e.owed + 1e-9); // (a burst of n: n, not n - 1 from rounding)
			e.owed -= n;
			e.elapsed += dt;
			if (e.cycle <= 0 && e.duration > 0 && e.elapsed >= e.duration) e.finished = true;
			n = Math.max(0, Math.min(n, Math.min(e.maxParticles - e.count, room)));
			// (spread over the step: each one as if it came out at its own moment in it)
			for (int i = 0; i < n; i++) add(e, null, dt * (n - i - 0.5) / n * rnd(e));
			if (n > 0) e.emittedAny = true;
			room -= n;
		}
		return room;
	}

	// ------------------------------------------------------------------ a preview (the particle window, §4.4)

	/** A preview's step: the emitter alone, no card; one that ended starts again (the window shows it over and over) */
	static void previewStep(OEmitter e, double dt) {
		if (e.started && e.count == 0 && (e.finished || e.emitRate <= 0)) { reset(e); if (e.emitRate <= 0) { begin(e, null); for (int i = 0; i < 40; i++) add(e, null, 0); } }
		stepOne(e, null, dt, CARD_MAX - e.count);
	}
	/** A preview's picture, w × h, the emitter's loc in its middle */
	static HzImage previewImage(OEmitter e, int w, int h) {
		Canvas c;
		synchronized (CANVASES) { c = CANVASES.computeIfAbsent(e, k -> new Canvas()); }
		synchronized (c) {
			if (c.image == null || c.image.width != w || c.image.height != h) { c.image = new HzImage(w, h); c.buf = new float[w * h * 4]; }
			c.x = 0; c.y = 0; c.w = w; c.h = h; c.key = -1;
			paint(e, c, 1, e.x - w / 2.0, e.y - h / 2.0);
			c.image.repainted();
			return c.image;
		}
	}
	/** The particles grow older (the ones past their life go), slowed by the drag, pulled by the gravity, moved and turned */
	private static void move(OEmitter e, double dt) {
		float[] p = e.parts;
		int w = 0;
		double keep = e.drag <= 0 ? 1 : Math.pow(1 - Math.min(0.999999, e.drag), dt);
		float gx = (float) (e.gravityX * dt), gy = (float) (e.gravityY * dt);
		for (int i = 0; i < e.count; i++) {
			int k = i * STRIDE;
			float age = p[k + 4] + (float) dt;
			if (age >= p[k + 5]) continue;
			float vx = (float) (p[k + 2] * keep) + gx, vy = (float) (p[k + 3] * keep) + gy;
			int o = w * STRIDE;
			p[o] = p[k] + vx * (float) dt; p[o + 1] = p[k + 1] + vy * (float) dt; p[o + 2] = vx; p[o + 3] = vy;
			p[o + 4] = age; p[o + 5] = p[k + 5]; p[o + 6] = p[k + 6] + p[k + 7] * (float) dt; p[o + 7] = p[k + 7];
			w++;
		}
		e.count = w;
	}
	/** attachTo: the emitter at the sprite (name, or id n) and its offset */
	private static void follow(OEmitter e, OCard cd) {
		if (e.attachTo.isEmpty()) return;
		String r = e.attachTo.trim();
		boolean byId = r.toLowerCase(java.util.Locale.ROOT).startsWith("id ");
		if (byId) r = r.substring(3).trim();
		else if (r.toLowerCase(java.util.Locale.ROOT).startsWith("sprite ")) { r = r.substring(7).trim(); if (r.toLowerCase(java.util.Locale.ROOT).startsWith("id ")) { byId = true; r = r.substring(3).trim(); } }
		if (r.length() > 1 && r.startsWith("\"") && r.endsWith("\"")) r = r.substring(1, r.length() - 1);
		OSprite s = SpriteLayer.find(cd, r, byId);
		if (s == null && cd.bg != null) s = SpriteLayer.find(cd.bg, r, byId);
		if (s == null) return;
		e.x = s.x + e.offsetX; e.y = s.y + e.offsetY;
	}

	// ================================================================== drawing

	/** Where an emitter's particles are on the card now (card pixels: left, top, right, bottom), null when none */
	static int[] bounds(OEmitter e, OCard cd) {
		if (e.count == 0 || cd == null) return null;
		double z = cd.spriteZoom, vx0 = SpriteLayer.viewX(cd, 1), vy0 = SpriteLayer.viewY(cd, 1);
		boolean local = e.space.equals("local");
		double bx = local ? e.x : 0, by = local ? e.y : 0;
		double l = Double.MAX_VALUE, t = Double.MAX_VALUE, r = -Double.MAX_VALUE, b = -Double.MAX_VALUE;
		float[] p = e.parts;
		for (int i = 0; i < e.count; i++) {
			int k = i * STRIDE;
			double x = p[k] + bx, y = p[k + 1] + by;
			l = Math.min(l, x); t = Math.min(t, y); r = Math.max(r, x); b = Math.max(b, y);
		}
		double most = Math.max(e.sizeStart, e.sizeEnd);
		for (double d : e.sizeMiddle) most = Math.max(most, d);
		double m = most / 2 + 2;
		if (e.particle.equals("spark")) m += Math.max(Math.abs(e.speedMin), Math.abs(e.speedMax)) * SPARK + 40; // (a spark is longer, by its speed)
		else if (isPicture(e)) {
			// (its width the size, turned any way: half its diagonal)
			HzImage pic = picture(e);
			double tall = pic == null || pic.width <= 0 ? 1 : (double) pic.height / pic.width;
			m = Math.max(most, most * Math.hypot(1, tall) / 2) + 2;
		}
		return new int[]{(int) Math.floor((l - m - vx0) * z), (int) Math.floor((t - m - vy0) * z), (int) Math.ceil((r + m - vx0) * z), (int) Math.ceil((b + m - vy0) * z)};
	}
	/** a spark's length beyond its size: this many seconds of its speed */
	static final double SPARK = 0.04;

	private static boolean isPicture(OEmitter e) { return !java.util.Set.of("circle", "square", "spark", "star").contains(e.particle); }

	/** The pictures of particles, their places and what is drawn again go by this many card pixels: few sizes reach the GPU */
	static final int STEP = 64;
	private static int stepUp(int v) { return (v + STEP - 1) / STEP * STEP; }

	/** An emitter's particles painted into one picture (kept for each emitter) and where it goes on the card */
	private static final class Canvas {
		HzImage image;
		float[] buf;
		int x, y, w, h;
		long key;
	}
	private static final java.util.Map<OEmitter, Canvas> CANVASES = new java.util.WeakHashMap<>();

	/** The emitter's particles as one picture at a card place (null: nothing to draw), painted again when they moved */
	static TileLayers.Piece piece(OCard cd, OEmitter e) {
		if (e.count == 0 || !e.getVisible() || cd == null || cd.stack == null) return null;
		int[] r = bounds(e, cd);
		if (r == null) return null;
		int cw = cd.stack.width, ch = cd.stack.height;
		int l = Math.max(0, r[0]), t = Math.max(0, r[1]), rr = Math.min(cw, r[2]), b = Math.min(ch, r[3]);
		if (rr <= l || b <= t) return null;
		// (its place in steps too: a picture put anywhere stuck out past the card's edge by another amount each frame, and Java2D
		// keeps a texture on the GPU for each size it has sent: Hozuki Night 2's title took 30 MB a second, up to 2 GB)
		l = l / STEP * STEP; t = t / STEP * STEP;
		Canvas c;
		synchronized (CANVASES) { c = CANVASES.computeIfAbsent(e, k -> new Canvas()); }
		long key = ((long) e.steps << 20) ^ Double.doubleToLongBits(SpriteLayer.viewX(cd, 1)) * 31 ^ Double.doubleToLongBits(SpriteLayer.viewY(cd, 1)) * 17
			^ Double.doubleToLongBits(cd.spriteZoom) ^ (long) l << 40 ^ (long) t << 50;
		synchronized (c) {
			if (c.image != null && c.key == key) return new TileLayers.Piece(c.image, c.x, c.y, c.image.width, c.image.height);
			// (the picture grows in steps of 64 pixels (STEP) and is used again while it is big enough: the browser makes few canvases)
			int w = rr - l, h = b - t;
			if (c.image == null || c.image.width < w || c.image.height < h || c.image.width > Math.max(w, 64) * 2 + 64 || c.image.height > Math.max(h, 64) * 2 + 64) {
				int aw = Math.min(cw, stepUp(w)), ah = Math.min(ch, stepUp(h));
				c.image = new HzImage(Math.max(aw, w), Math.max(ah, h));
				c.buf = new float[c.image.width * c.image.height * 4];
			}
			c.x = l; c.y = t; c.w = w; c.h = h; c.key = key;
			paint(e, c, cd.spriteZoom, SpriteLayer.viewX(cd, 1), SpriteLayer.viewY(cd, 1));
			c.image.repainted();
			return new TileLayers.Piece(c.image, c.x, c.y, c.image.width, c.image.height);
		}
	}

	/** The particles painted into the canvas (premultiplied colour sums, then its ARGB pixels) */
	private static void paint(OEmitter e, Canvas c, double z, double vx0, double vy0) {
		float[] buf = c.buf;
		int W = c.image.width, H = c.image.height;
		java.util.Arrays.fill(buf, 0, W * Math.min(H, c.h + 1) * 4, 0f);
		boolean local = e.space.equals("local"), add = e.blend.equals("add");
		double bx = local ? e.x : 0, by = local ? e.y : 0;
		int kind = switch (e.particle) { case "circle" -> 0; case "square" -> 1; case "spark" -> 2; case "star" -> 3; default -> 4; };
		HzImage pic = kind == 4 ? picture(e) : null;
		if (kind == 4 && pic == null) kind = 0;
		float[] p = e.parts;
		boolean stops = e.colorMiddle.length > 0;
		int r0 = (e.colorStart >> 16) & 255, g0 = (e.colorStart >> 8) & 255, b0 = e.colorStart & 255;
		int r1 = (e.colorEnd >> 16) & 255, g1 = (e.colorEnd >> 8) & 255, b1 = e.colorEnd & 255;
		for (int i = 0; i < e.count; i++) {
			int k = i * STRIDE;
			double f = Math.min(1, p[k + 4] / p[k + 5]);
			// (start to end, through the values between when it has them: evenly over its life)
			double size = ParticleCore.at(e.sizeStart, e.sizeMiddle, e.sizeEnd, f) * z;
			double alpha = ParticleCore.at(e.opacityStart, e.opacityMiddle, e.opacityEnd, f) / 100;
			if (size <= 0 || alpha <= 0) continue;
			float cr, cg, cb;
			if (stops) { int cc = ParticleCore.colorAt(e.colorStart, e.colorMiddle, e.colorEnd, f); cr = ((cc >> 16) & 255) / 255f; cg = ((cc >> 8) & 255) / 255f; cb = (cc & 255) / 255f; }
			else { cr = (float) ((r0 + (r1 - r0) * f) / 255); cg = (float) ((g0 + (g1 - g0) * f) / 255); cb = (float) ((b0 + (b1 - b0) * f) / 255); }
			double cx = (p[k] + bx - vx0) * z - c.x, cy = (p[k + 1] + by - vy0) * z - c.y;
			double turn = Math.toRadians(p[k + 6]);
			switch (kind) {
				case 0 -> disc(buf, W, c.w, c.h, cx, cy, size / 2, cr, cg, cb, (float) alpha, add);
				case 1 -> square(buf, W, c.w, c.h, cx, cy, size / 2, turn, cr, cg, cb, (float) alpha, add);
				case 2 -> {
					double sp = Math.hypot(p[k + 2], p[k + 3]);
					double len = size + sp * SPARK * z; // (card pixels: its size and its speed's streak)
					double ux = sp > 0 ? p[k + 2] / sp : 1, uy = sp > 0 ? p[k + 3] / sp : 0;
					spark(buf, W, c.w, c.h, cx, cy, cx - ux * len, cy - uy * len, Math.max(0.5, size / 4), cr, cg, cb, (float) alpha, add);
				}
				case 3 -> star(buf, W, c.w, c.h, cx, cy, size / 2, turn, cr, cg, cb, (float) alpha, add);
				default -> image(buf, W, c.w, c.h, cx, cy, size, turn, pic, e.tint ? cr : 1, e.tint ? cg : 1, e.tint ? cb : 1, (float) alpha, add);
			}
		}
		int[] out = c.image.argb;
		for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
			int o = y * W + x;
			if (x >= c.w || y >= c.h) { out[o] = 0; continue; }
			int q = o * 4;
			float a = Math.min(1f, buf[q + 3]);
			if (a <= 0.002f) { out[o] = 0; continue; }
			int rr = (int) Math.min(255, buf[q] / a * 255 + 0.5f), gg = (int) Math.min(255, buf[q + 1] / a * 255 + 0.5f), bb = (int) Math.min(255, buf[q + 2] / a * 255 + 0.5f);
			out[o] = (int) (a * 255 + 0.5f) << 24 | rr << 16 | gg << 8 | bb;
		}
	}
	/** One pixel's share: over what is there (normal), or added to it */
	private static void put(float[] buf, int W, int x, int y, float cr, float cg, float cb, float a, boolean add) {
		int q = (y * W + x) * 4;
		if (add) { buf[q] += cr * a; buf[q + 1] += cg * a; buf[q + 2] += cb * a; buf[q + 3] = buf[q + 3] + a - buf[q + 3] * a; }
		else { float k = 1 - a; buf[q] = cr * a + buf[q] * k; buf[q + 1] = cg * a + buf[q + 1] * k; buf[q + 2] = cb * a + buf[q + 2] * k; buf[q + 3] = a + buf[q + 3] * k; }
	}
	/** a soft round dot */
	private static void disc(float[] buf, int W, int w, int h, double cx, double cy, double r, float cr, float cg, float cb, float a, boolean add) {
		if (r < 0.75) { // (smaller than a pixel: one pixel, as much as it covers)
			int x = (int) Math.floor(cx), y = (int) Math.floor(cy);
			if (x >= 0 && y >= 0 && x < w && y < h) put(buf, W, x, y, cr, cg, cb, (float) (a * Math.min(1, r * r * Math.PI)), add);
			return;
		}
		int x0 = Math.max(0, (int) Math.floor(cx - r)), x1 = Math.min(w - 1, (int) Math.ceil(cx + r)), y0 = Math.max(0, (int) Math.floor(cy - r)), y1 = Math.min(h - 1, (int) Math.ceil(cy + r));
		double inner = Math.max(0, r - Math.max(1, r * 0.6));
		for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
			double d = Math.hypot(x + 0.5 - cx, y + 0.5 - cy);
			if (d >= r) continue;
			double v = d <= inner ? 1 : 1 - (d - inner) / (r - inner);
			v = v * v * (3 - 2 * v);
			put(buf, W, x, y, cr, cg, cb, (float) (a * v), add);
		}
	}
	/** a turned square of half side s */
	private static void square(float[] buf, int W, int w, int h, double cx, double cy, double s, double turn, float cr, float cg, float cb, float a, boolean add) {
		double c = Math.cos(turn), sn = Math.sin(turn), m = s * 1.4143 + 1;
		int x0 = Math.max(0, (int) Math.floor(cx - m)), x1 = Math.min(w - 1, (int) Math.ceil(cx + m)), y0 = Math.max(0, (int) Math.floor(cy - m)), y1 = Math.min(h - 1, (int) Math.ceil(cy + m));
		for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
			double dx = x + 0.5 - cx, dy = y + 0.5 - cy;
			double lx = Math.abs(dx * c + dy * sn), ly = Math.abs(-dx * sn + dy * c);
			double v = clamp(s + 0.5 - lx) * clamp(s + 0.5 - ly);
			if (v > 0) put(buf, W, x, y, cr, cg, cb, (float) (a * v), add);
		}
	}
	/** a streak from (x0,y0) back to (x1,y1), bright at its head */
	private static void spark(float[] buf, int W, int w, int h, double hx, double hy, double tx, double ty, double r, float cr, float cg, float cb, float a, boolean add) {
		int x0 = Math.max(0, (int) Math.floor(Math.min(hx, tx) - r - 1)), x1 = Math.min(w - 1, (int) Math.ceil(Math.max(hx, tx) + r + 1));
		int y0 = Math.max(0, (int) Math.floor(Math.min(hy, ty) - r - 1)), y1 = Math.min(h - 1, (int) Math.ceil(Math.max(hy, ty) + r + 1));
		double dx = tx - hx, dy = ty - hy, len2 = dx * dx + dy * dy;
		for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
			double px = x + 0.5 - hx, py = y + 0.5 - hy;
			double u = len2 <= 0 ? 0 : Math.max(0, Math.min(1, (px * dx + py * dy) / len2));
			double d = Math.hypot(px - u * dx, py - u * dy);
			double v = clamp(r + 0.5 - d) * (1 - u * 0.85);
			if (v > 0) put(buf, W, x, y, cr, cg, cb, (float) (a * v), add);
		}
	}
	/** a four-pointed star of radius r, turned */
	private static void star(float[] buf, int W, int w, int h, double cx, double cy, double r, double turn, float cr, float cg, float cb, float a, boolean add) {
		if (r < 1) { disc(buf, W, w, h, cx, cy, r, cr, cg, cb, a, add); return; }
		double c = Math.cos(turn), sn = Math.sin(turn);
		int x0 = Math.max(0, (int) Math.floor(cx - r)), x1 = Math.min(w - 1, (int) Math.ceil(cx + r)), y0 = Math.max(0, (int) Math.floor(cy - r)), y1 = Math.min(h - 1, (int) Math.ceil(cy + r));
		for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
			double dx = x + 0.5 - cx, dy = y + 0.5 - cy;
			double lx = Math.abs(dx * c + dy * sn) / r, ly = Math.abs(-dx * sn + dy * c) / r;
			double v = Math.max(clamp((1 - lx - ly * 4) * r), clamp((1 - ly - lx * 4) * r));
			double core = clamp((0.3 - Math.hypot(lx, ly)) * r);
			v = Math.max(v, core);
			if (v > 0) put(buf, W, x, y, cr, cg, cb, (float) (a * v), add);
		}
	}
	/** the emitter's picture, its width the particle's size, turned; its colours times tr, tg, tb (tint: the particle's colour) */
	private static void image(float[] buf, int W, int w, int h, double cx, double cy, double size, double turn, HzImage pic, float tr, float tg, float tb, float a, boolean add) {
		double sc = size / Math.max(1, pic.width), hw = pic.width * sc / 2, hh = pic.height * sc / 2, m = Math.hypot(hw, hh) + 1;
		double c = Math.cos(turn), sn = Math.sin(turn);
		int x0 = Math.max(0, (int) Math.floor(cx - m)), x1 = Math.min(w - 1, (int) Math.ceil(cx + m)), y0 = Math.max(0, (int) Math.floor(cy - m)), y1 = Math.min(h - 1, (int) Math.ceil(cy + m));
		for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
			double dx = x + 0.5 - cx, dy = y + 0.5 - cy;
			double lx = dx * c + dy * sn + hw, ly = -dx * sn + dy * c + hh;
			int ix = (int) Math.floor(lx / sc), iy = (int) Math.floor(ly / sc);
			if (ix < 0 || iy < 0 || ix >= pic.width || iy >= pic.height) continue;
			int px = pic.argb[iy * pic.width + ix];
			float pa = ((px >>> 24) & 255) / 255f * a;
			if (pa <= 0) continue;
			put(buf, W, x, y, ((px >> 16) & 255) / 255f * tr, ((px >> 8) & 255) / 255f * tg, (px & 255) / 255f * tb, pa, add);
		}
	}
	private static double clamp(double v) { return v <= 0 ? 0 : v >= 1 ? 1 : v; }

	/** The emitter's own picture (particle: an icon, colour icon or PICT by name or id, or a picture file), or null */
	private static final java.util.Map<OEmitter, Object[]> PICTURES = new java.util.WeakHashMap<>();
	static HzImage picture(OEmitter e) {
		synchronized (PICTURES) {
			Object[] kept = PICTURES.get(e);
			if (kept != null && kept[0].equals(e.particle)) return (HzImage) kept[1];
			OStack st = e.stack();
			HzImage img = null;
			if (st != null) for (String type : new String[]{"ICON", "cicn", "PICT"}) {
				int id = SpriteLayer.resourceId(st, e.particle, type);
				if (id != 0) { img = type.equals("ICON") ? HzImages.icon(st, id) : HzImages.resource(st, id, type); if (img != null) break; }
			}
			if (img == null && st != null) img = HzImages.file(st, e.particle);
			PICTURES.put(e, new Object[]{e.particle, img});
			return img;
		}
	}

	static void draw(Gfx g, OCard cd, OEmitter e) {
		TileLayers.Piece pc = piece(cd, e);
		if (pc == null) return;
		FrameKey key = g instanceof FrameKey k ? k : null;
		if (key != null) key.beginItem(e, pc.x(), pc.y(), pc.x() + pc.w(), pc.y() + pc.h());
		try { g.drawImage(pc.picture(), pc.x(), pc.y()); }
		finally { if (key != null) key.endItem(); }
	}

	/** An emitter changed: where its particles are is drawn again */
	static void repaint(OEmitter e) {
		OStack st = e.stack();
		OCardBase o = e.owner();
		if (st == null || st.curCard == null || o != st.curCard && o != st.curCard.bg || !Host.get().hasCardWindow()) return;
		synchronized (PICTURES) { PICTURES.remove(e); }
		e.steps++;
		int[] now = bounds(e, st.curCard);
		repaint(st.curCard, e.drawn, now);
		e.drawn = now;
	}
	private static void repaint(OCard cd, int[] was, int[] now) {
		if (cd == null || cd.stack == null || !Host.get().hasCardWindow()) return;
		int[] r = was == null ? now : now == null ? was : new int[]{Math.min(was[0], now[0]), Math.min(was[1], now[1]), Math.max(was[2], now[2]), Math.max(was[3], now[3])};
		if (r == null) return;
		int l = Math.max(0, r[0] - 1), t = Math.max(0, r[1] - 1), rr = Math.min(cd.stack.width, r[2] + 1), b = Math.min(cd.stack.height, r[3] + 1);
		if (rr <= l || b <= t) return;
		l = l / STEP * STEP; t = t / STEP * STEP; rr = Math.min(cd.stack.width, stepUp(rr)); b = Math.min(cd.stack.height, stepUp(b)); // (piece)
		UiHost.get().spritesChanged(cd, l, t, rr - l, b - t);
	}
}
