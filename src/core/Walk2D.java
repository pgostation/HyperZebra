import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sprites walking by themselves (PATHFINDING-2D-SPEC-ja.md): {@code walk2D sprite "Cat" to x,y | to cell c,r | to sprite
 * "Hero" [within d]} looks for a way round the walls (PathGrid2D) and goes along it at the sprite's walkSpeed. The walls are
 * those of tileCollide - the solid and platform tiles of the card's tile layers - and cells whose tile has a walkCost of 0 or
 * that a sprite or a part with obstacle is on; on a card without such layers the card in squares of its walkCell. Where a
 * shape is walkable they stay inside the walkable shapes ({@link WalkParts}).
 * <p>
 * What walks is the sprite's hit box: the way is the way of its centre. Where it is comes from the time since it set off
 * ({@link GameClock}), never from the place before; it is put there in the card's game loop after the tweens and before the
 * sprites' own motion ({@link #step}), and while a handler waits ({@link #pollInWait}). At the end the sprite gets
 * {@code walkEnd2D true} (false: as near as it could get); with walkWays 4 or 8 {@code walkStep2D column, row} at the centre
 * of each next cell.
 * <p>
 * One that walks to a sprite follows it: it looks every {@link #LOOK} seconds and takes a new way when that one has moved.
 * While it walks it shows its walkAnimation, when it stands its idleAnimation ({@link #show}, {@link #stand}).
 * When the ground changes (a tile, an obstacle) a way that is shut is looked for again from where the walker is. The searches
 * of one step of the game share out {@link #WORK} places; the rest is done in the next steps.
 */
final class Walk2D {
	/** How often one that follows looks where the other is (seconds) */
	static final double LOOK = 0.25;
	/** Places the searches of one step may look at, all together (about 3 ms); at least one search is done */
	static final int WORK = 30_000;
	/** Between two steps while a handler waits */
	private static final long PERIOD = 16_000_000L;

	/** Those that walk, in the order they set off */
	private static final Map<OSprite, Walk2D> WALKS = new LinkedHashMap<>();
	/** Those whose walk is over and whose walkEnd2D is not sent yet: a stop, a set or another walk2D before it keeps it from being sent */
	private static final Map<OSprite, Walk2D> ENDING = new HashMap<>();
	private static volatile long lastStep = Long.MIN_VALUE / 2;
	private static boolean advancing;
	/** The places looked at from one step to the next, of the last second's steps (the Game Monitor) */
	private static final int[] SEARCHED = new int[60];
	private static int searchedAt;
	private static long lookedBefore;

	/** A message to send once all are in their places; end: walkEnd2D */
	private record Say(OSprite to, String message, String[] params, Walk2D walk, boolean end) {}

	final OSprite sprite;
	/** the one it follows (null: a point), how near to it it stops; whether that one was deleted */
	private final OSprite target;
	private final double within;
	private boolean targetGone;
	/** where it goes (the centre of its box), for one that follows: where the other was when it last looked */
	private double goalX, goalY;

	/** the way: the centres of its box on the stage, the cell each is the middle of (null: none), how far along each is */
	private volatile double[][] points; // (made whole before it is set: the IDE draws it, ahead)
	private int[][] cells;
	private double[] along;
	private boolean reached;
	/** the next of the points it has not come to */
	private int next;
	/** the ground it was made on, and its box then */
	private Ground.Grid grid;
	private double boxW, boxH;
	/** on the game clock: when it set off (as if at the walkSpeed it has now), when it last looked; left: its card was left then (-1: it is shown) */
	private long begins, looked, left = -1;
	/** it needs a new way (there was no time left for it in the step); how far along the way it was put last */
	private boolean waits;
	private double at;
	/** the walk clip it was given last (§3.2; null: none) */
	private String clip;
	private int[] lastCell;

	private Walk2D(OSprite s, OSprite target, double within) { sprite = s; this.target = target; this.within = within; }

	static synchronized boolean none() { return WALKS.isEmpty(); }
	static synchronized int count() { return WALKS.size(); }
	private static synchronized Walk2D of(OSprite s) { return WALKS.get(s); }
	private static synchronized List<Walk2D> all() { return WALKS.isEmpty() ? List.of() : new ArrayList<>(WALKS.values()); }
	private static synchronized boolean remove(Walk2D w) { return WALKS.remove(w.sprite, w); }
	/** Whether a sprite of the owner walks (the game loop ticks for it: SpriteLayer.moving) */
	static synchronized boolean on(OCard cd) {
		if (WALKS.isEmpty()) return false;
		for (OSprite s : WALKS.keySet()) if (s.owner() == cd || s.owner() == cd.bg) return true;
		return false;
	}

	// ================================================================== walk2D … (§3.1)

	private static OCard current() { OStack st = HZ.stack(); return st == null || !Host.get().hasCardWindow() ? null : st.curCard; }
	private static boolean shown(OSprite s, OCard cd) { OCardBase o = s.owner(); return cd != null && o != null && (o == cd || o == cd.bg); }

	/** A sprite set walking to a point (its loc goes there), to a cell of a layer (the middle of its box goes there; layer null: the
	 *  one the ways are made by) or to a sprite (its box to that one's, stopping within so far); the result: empty, or "unreachable" */
	static String start(OSprite s, double[] to, int[] cell, OTileLayer layer, OSprite target, double within) throws xTalkException {
		OCard cd = current();
		if (!shown(s, cd)) throw new xTalkException("walk2D moves a sprite of the card shown");
		if (target != null && !shown(target, cd)) throw new xTalkException("walk2D goes to a sprite of the card shown");
		if (target == s) throw new xTalkException("A sprite can't walk to itself");
		String body = Physics2D.get(s, "physics");
		if (body != null && (body.equals("dynamic") || body.equals("character"))) throw new xTalkException("walk2D moves a sprite without physics or a kinematic one ({0})", body);
		double[] box = s.hitRect();
		Walk2D w = new Walk2D(s, target, within);
		synchronized (Walk2D.class) {
			Walk2D was = WALKS.remove(s); // (one walk after another: the cell it came to was told)
			if (was != null) { w.lastCell = was.lastCell; w.clip = was.clip; }
			ENDING.remove(s);
			if (WALKS.isEmpty()) { java.util.Arrays.fill(SEARCHED, 0); lookedBefore = PathGrid2D.looked; }
			WALKS.put(s, w); // (one that walks is no obstacle, not to itself either)
		}
		try {
			Ground ground = Ground.of(cd);
			if (target != null) { /* (plan looks where it is) */ }
			else if (cell != null) {
				if (layer != null) { double[] r = TileLayers.cellRect(layer, cell[0], cell[1]); w.goalX = (r[0] + r[2]) / 2; w.goalY = (r[1] + r[3]) / 2; }
				else { w.goalX = ground.left + (cell[0] - ground.firstCol + 0.5) * ground.cw; w.goalY = ground.top + (cell[1] - ground.firstRow + 0.5) * ground.ch; }
			}
			else { w.goalX = to[0] + (box[0] + box[2]) / 2 - s.x; w.goalY = to[1] + (box[1] + box[3]) / 2 - s.y; }
			w.plan(cd, ground, false);
		} catch (xTalkException e) { if (remove(w)) w.stand(); throw e; }
		Tweens.wasSet(s, "loc"); // (the walk places it from here on)
		if (s.vx != 0 || s.vy != 0) { s.vx = s.vy = 0; s.changed(); }
		return w.reached ? "" : "unreachable";
	}
	private static double[] centre(OSprite s) { double[] r = s.hitRect(); return new double[] {(r[0] + r[2]) / 2, (r[1] + r[3]) / 2}; }
	private static synchronized int many(Walk2D w) {
		int n = 0;
		for (Walk2D o : WALKS.values()) if (w.target != null ? o.target == w.target : o.target == null && o.goalX == w.goalX && o.goalY == w.goalY) n++;
		return n;
	}

	/** A new way from where it is now; onward: it walks already (its cell and its time go on) */
	private void plan(OCard cd, Ground ground, boolean onward) {
		long now = GameClock.now();
		double x, y;
		double[] box = sprite.hitRect();
		if (onward) {
			double d = walked(now), end = along[along.length - 1];
			double[] at = placeAt(d);
			x = at[0]; y = at[1];
			begins = d > end ? begins + Math.round(end / sprite.walkSpeed * 1e9) : now; // (the way was over some time ago: on from there)
		} else {
			x = (box[0] + box[2]) / 2; y = (box[1] + box[3]) / 2;
			begins = now;
		}
		boxW = box[2] - box[0]; boxH = box[3] - box[1];
		if (target != null && !targetGone) { double[] c = centre(target); goalX = c[0]; goalY = c[1]; }
		grid = ground.without(target);
		PathGrid2D g = grid.cells;
		PathGrid2D.Way way;
		synchronized (PathGrid2D.class) {
			way = g.way(boxW, boxH, x - ground.left, y - ground.top, goalX - ground.left, goalY - ground.top, sprite.walkWays, many(this));
		}
		if (target != null && within > 0) stopShort(way, goalX - ground.left, goalY - ground.top);
		int n = way.points.size();
		double[][] points = new double[n][];
		cells = new int[n][];
		along = new double[n];
		PathGrid2D.Room room = g.room(boxW, boxH);
		for (int q = 0; q < n; q++) {
			points[q] = new double[] {way.points.get(q)[0] + ground.left, way.points.get(q)[1] + ground.top};
			int k = way.places.get(q);
			cells[q] = k < 0 || sprite.walkWays == 0 ? null : new int[] {k % g.cols + (room.n - 1) / 2 + ground.firstCol, k / g.cols + (room.m - 1) / 2 + ground.firstRow};
			if (q > 0) along[q] = along[q - 1] + length(points[q - 1], points[q]);
		}
		if (lastCell == null && sprite.walkWays != 0) // (the cell it stands in is not one it comes to)
			lastCell = new int[] {(int) Math.floor((x - ground.left) / ground.cw) + ground.firstCol, (int) Math.floor((y - ground.top) / ground.ch) + ground.firstRow};
		if (cells[0] != null) lastCell = cells[0];
		this.points = points;
		reached = way.reached;
		next = 1;
		at = 0;
		waits = false;
		looked = now;
		if (n > 1) turn(1);
	}
	private static double length(double[] a, double[] b) { double dx = b[0] - a[0], dy = b[1] - a[1]; return Math.sqrt(dx * dx + dy * dy); }

	/** The way cut where it first comes as near to the goal as within says (by the cells: at the first centre that is as near) */
	private void stopShort(PathGrid2D.Way w, double gx, double gy) {
		double[] to = {gx, gy};
		int n = w.points.size();
		for (int q = 0; q < n; q++) {
			if (length(w.points.get(q), to) > within && !(q > 0 && sprite.walkWays == 0)) continue;
			if (q > 0 && sprite.walkWays == 0) {
				double[] a = w.points.get(q - 1), b = w.points.get(q);
				double dx = b[0] - a[0], dy = b[1] - a[1], fx = a[0] - gx, fy = a[1] - gy;
				double aa = dx * dx + dy * dy, half = fx * dx + fy * dy, c = fx * fx + fy * fy - within * within, root = half * half - aa * c;
				double t = aa < 1e-12 || root < 0 ? 2 : (-half - Math.sqrt(root)) / aa; // (where it goes into the circle round the goal)
				if (!(t >= 0 && t <= 1)) continue;
				w.points.set(q, new double[] {a[0] + dx * t, a[1] + dy * t});
			}
			while (w.points.size() > q + 1) { w.points.remove(q + 1); w.places.remove(q + 1); }
			w.reached = true; // (as near as it was to come, whether one can stand there or not)
			return;
		}
	}

	// ================================================================== stop, set, delete (§5)

	/** stop walk2D: it stays where it is (a change as a set's), no walkEnd2D */
	static void stop(OSprite s) { if (drop(s)) kept(s); }
	private static boolean drop(OSprite s) {
		Walk2D w;
		synchronized (Walk2D.class) { ENDING.remove(s); w = WALKS.remove(s); }
		if (w != null) w.stand();
		return w != null;
	}
	private static void kept(OSprite s) { OCardBase o = s.owner(); if (o != null && !s.spawned) o.changed = true; }

	/** A property was set or tweened: what puts a sprite somewhere or gives it a speed ends its walk */
	static void wasSet(OObject o, String property) {
		if (!(o instanceof OSprite s)) return;
		synchronized (Walk2D.class) { if (WALKS.isEmpty() && ENDING.isEmpty()) return; }
		switch (property.toLowerCase(java.util.Locale.ROOT)) {
			case "loc": case "location": case "left": case "right": case "top": case "bottom": case "topleft": case "botright": case "bottomright":
			case "rect": case "rectangle": case "velocity": drop(s); break;
			default: break;
		}
	}

	/** the walking of a sprite (one whose way is over by the clock is done first: a loop that asks comes to its end) */
	static boolean walking(OSprite s) {
		Walk2D w = of(s);
		if (w == null) return false;
		OCard cd = current();
		if (cd != null && TTalk.onScriptThread() && w.left < 0 && shown(s, cd) && w.walked(GameClock.now()) >= w.along[w.along.length - 1]) {
			post(cd, advance(cd, List.of(w), 0));
			return of(s) != null;
		}
		return true;
	}
	/** Another walkSpeed: from here on */
	static void speed(OSprite s, double to) {
		Walk2D w = of(s);
		if (w != null && w.left < 0) {
			long now = GameClock.now();
			double d = Math.min(w.walked(now), w.along[w.along.length - 1]);
			w.begins = now - Math.round(d / to * 1e9);
		} else if (w != null) w.begins = w.left - Math.round((w.left - w.begins) * (s.walkSpeed / to));
		s.walkSpeed = to;
	}

	/** The card is left for another (null: the stack closes) before it is kept: those on it stay where they are, and go on when
	 *  it is shown again; those of a background the next card has too go on */
	static void leave(OCard next) {
		if (next == null) synchronized (Walk2D.class) { ENDING.clear(); }
		if (none()) return;
		long now = GameClock.now();
		for (Walk2D w : all()) {
			OCardBase on = w.sprite.owner();
			if (next == null) { if (remove(w) && SpriteLayer.alive(w.sprite)) { w.stand(); kept(w.sprite); } continue; }
			if (on instanceof OBackground && on.id == next.bgid && on.stack == next.stack || on == next) continue;
			if (w.left < 0) { w.left = now; if (SpriteLayer.alive(w.sprite)) { w.stand(); kept(w.sprite); } } // (kept standing: the stack may be opened next on it)
		}
	}

	// ================================================================== where it is

	/** How far it has come at a time on the game clock */
	private double walked(long now) { return Math.max(0, (now - begins) / 1e9 * sprite.walkSpeed); }
	private double[] placeAt(double d) {
		int last = points.length - 1;
		if (last == 0 || d >= along[last]) return points[last];
		int q = Math.max(1, Math.min(next, last));
		while (q > 1 && along[q - 1] > d) q--;
		while (q < last && along[q] <= d) q++;
		double leg = along[q] - along[q - 1], u = leg > 0 ? (d - along[q - 1]) / leg : 1;
		double[] a = points[q - 1], b = points[q];
		return new double[] {a[0] + (b[0] - a[0]) * u, a[1] + (b[1] - a[1]) * u};
	}
	/** The way it faces on the leg to a point; between two ways the one it has, when it is one of them */
	private void turn(int q) {
		double dx = points[q][0] - points[q - 1][0], dy = points[q][1] - points[q - 1][1], ax = Math.abs(dx), ay = Math.abs(dy);
		if (ax < 1e-9 && ay < 1e-9) return;
		String across = dx > 0 ? "right" : "left", down = dy > 0 ? "down" : "up";
		if (Math.abs(ax - ay) < 1e-3 * (ax + ay)) { if (!sprite.walkDirection.equals(down)) sprite.walkDirection = across; }
		else sprite.walkDirection = ax > ay ? across : down;
		if (ax > 1e-3 * ay) sprite.walkSide = across;
		show();
	}

	// ================================================================== what it shows (§3.2)

	/** The stack's animation a name stands for with the way the sprite faces for its * (a way there is none for: the side it went to last) */
	private String clipOf(String name) {
		if (name.isEmpty()) return null;
		OStack st = sprite.stack();
		String n = name.replace("*", sprite.walkDirection);
		if (SpriteLayer.animation(st, n) != null) return n;
		n = name.replace("*", sprite.walkSide);
		return SpriteLayer.animation(st, n) != null ? n : null;
	}
	/** The walkAnimation for the way it faces: when it sets off and when that changes (one a script sets meanwhile stays until
	 *  then). Another way's clip goes on from where the one before was, and so does a walk right after another */
	private void show() {
		String n = clipOf(sprite.walkAnimation);
		if (n == null || n.equals(clip)) return;
		double from = clip != null && sprite.animation.equalsIgnoreCase(clip) ? sprite.animationTime
			: clip == null && GameClock.now() - sprite.walkStood < 100_000_000L ? sprite.walkPhase : 0;
		clip = n;
		if (sprite.animation.equalsIgnoreCase(n) && sprite.frame == 0) return; // (it plays already)
		sprite.animation = n;
		sprite.frame = 0;
		sprite.animationTime = from;
		sprite.changed();
	}
	/** It walks no more, or its card is left: its idleAnimation; with none the walk clip's first frame */
	private void stand() {
		boolean walked = clip != null && sprite.animation.equalsIgnoreCase(clip);
		if (walked) { sprite.walkPhase = sprite.animationTime; sprite.walkStood = GameClock.now(); }
		clip = null;
		String n = clipOf(sprite.idleAnimation);
		if (n == null && !walked || n != null && sprite.animation.equalsIgnoreCase(n) && sprite.frame == 0) return;
		if (n != null) { sprite.animation = n; sprite.frame = 0; }
		else sprite.frame = 1;
		sprite.animationTime = 0;
		sprite.changed();
	}
	/** The centres it has come past (walkStep2D), and the way it faces after them */
	private void pass(double d, List<Say> says) {
		for (int last = points.length - 1; next <= last && along[next] <= d; ) {
			int[] c = cells[next];
			if (c != null && !java.util.Arrays.equals(c, lastCell)) { lastCell = c; says.add(new Say(sprite, "walkStep2D", new String[] {Integer.toString(c[0]), Integer.toString(c[1])}, this, false)); }
			if (++next <= last) turn(next);
		}
	}
	/** Puts the middle of the sprite's box, as big as it is now, where its walk has brought it (as OSprite.setProperty and
	 *  TUtil.SetProperty do): one whose box is at its feet stays on its way when its scale changes as it comes nearer */
	private void place(double[] at) {
		double[] off = sprite.hitOffset();
		double x = at[0] - off[0], y = at[1] - off[1];
		if (sprite.x == x && sprite.y == y) return;
		sprite.x = x; sprite.y = y;
		sprite.changed();
		Physics2D.moved(sprite, "loc");
		AnimationSession.modelPropertyChanged(sprite, "loc");
	}

	// ================================================================== moving

	/** Whether the way from here on is still open on a ground that has changed */
	private boolean open(Ground g, Ground.Grid now, double d) {
		double[] at = placeAt(d);
		int q = next;
		while (q < points.length && along[q] <= d) q++;
		for (; q < points.length; q++) {
			if (now.cells.slide(at[0] - g.left, at[1] - g.top, points[q][0] - g.left, points[q][1] - g.top, boxW / 2, boxH / 2) == Double.MAX_VALUE) return false;
			at = points[q];
		}
		return true;
	}

	/**
	 * Every walker where the game clock says: first the new ways (those whose way is shut, then those that follow, the ones that
	 * have waited longest first) as far as the work goes, then all in their places, then what there is to send.
	 */
	private static List<Say> advance(OCard cd, List<Walk2D> which, int work) {
		synchronized (Walk2D.class) { if (advancing || which.isEmpty()) return List.of(); advancing = true; }
		List<Say> says = new ArrayList<>();
		try {
			long now = GameClock.now();
			List<Walk2D> here = new ArrayList<>(which.size());
			for (Walk2D w : which) {
				if (of(w.sprite) != w) continue;
				if (!SpriteLayer.alive(w.sprite)) { remove(w); continue; } // (deleted: quietly)
				if (!shown(w.sprite, cd)) { if (w.left < 0) w.left = now; continue; }
				if (w.left >= 0) { w.begins += now - w.left; w.looked += now - w.left; w.left = -1; w.show(); } // (its card is shown again)
				here.add(w);
			}
			if (here.isEmpty()) return says;
			Ground ground;
			try { ground = Ground.of(cd); }
			catch (xTalkException e) { // (the map has grown too big meanwhile)
				for (Walk2D w : here) { w.reached = false; w.end(says); }
				return says;
			}
			List<Walk2D> shut = new ArrayList<>(), follow = new ArrayList<>();
			for (Walk2D w : here) {
				double d = w.walked(now);
				boolean ended = d >= w.along[w.along.length - 1], look = (now - w.looked) / 1e9 >= LOOK;
				if (ground.without(w.target) != w.grid) {
					Ground.Grid g = ground.without(w.target);
					if (!w.open(ground, g, Math.min(d, w.at))) { shut.add(w); continue; } // (from where it was put last: what came since may be in the door)
					if (w.reached || w.targetGone) w.grid = g; // (one that could not get there looks again: it may be open now)
					else if (look) { follow.add(w); continue; }
				}
				if (w.waits) { follow.add(w); continue; }
				if (w.target == null || w.targetGone) continue;
				boolean gone = !(SpriteLayer.alive(w.target) && shown(w.target, cd));
				if (!gone && !look && !(ended && w.reached)) continue;
				double[] c = centre(w.target); // (one that is gone: where it was last)
				double moved = Math.max(Math.abs(c[0] - w.goalX) / ground.cw, Math.abs(c[1] - w.goalY) / ground.ch);
				if (gone) { w.targetGone = true; w.goalX = c[0]; w.goalY = c[1]; }
				if (moved > 0.5) follow.add(w);
				else if (look) w.looked = now;
			}
			if (follow.size() > 1) follow.sort((a, b) -> Long.compare(a.looked, b.looked)); // (a stable sort: of the same time in their order)
			int closed = shut.size(), q = 0;
			shut.addAll(follow);
			long from = PathGrid2D.looked;
			boolean first = true;
			for (Walk2D w : shut) {
				if (q++ < closed) w.begins = Math.max(w.begins, now - Math.round(w.at / w.sprite.walkSpeed * 1e9)); // (its way is shut: it goes on from where it stands, and stands until it has another way)
				if (!first && work > 0 && PathGrid2D.looked - from >= work) { w.waits = true; continue; }
				first = false;
				w.pass(w.walked(now), says);
				w.plan(cd, ground, true);
			}
			boolean card = cd.changed, bg = cd.bg != null && cd.bg.changed, stack = cd.stack != null && cd.stack.changed;
			List<Walk2D> ended = new ArrayList<>();
			for (Walk2D w : here) {
				double d = w.walked(now);
				int last = w.points.length - 1;
				boolean end = d >= w.along[last];
				w.place(w.placeAt(d));
				w.at = Math.min(d, w.along[last]);
				w.pass(d, says);
				if (end && !w.waits) ended.add(w);
			}
			// (the places on the way are not changes to save; the last one is)
			if (!card) cd.changed = false;
			if (!bg && cd.bg != null) cd.bg.changed = false;
			if (!stack && cd.stack != null) cd.stack.changed = false;
			for (Walk2D w : ended) w.end(says);
		} finally { synchronized (Walk2D.class) { advancing = false; } }
		return says;
	}

	private void end(List<Say> says) {
		synchronized (Walk2D.class) { if (!WALKS.remove(sprite, this)) return; ENDING.put(sprite, this); }
		stand();
		kept(sprite);
		says.add(new Say(sprite, "walkEnd2D", new String[] {Boolean.toString(reached && !targetGone)}, this, true));
	}

	/** In a step of the card's game loop (GameLoop.tick, on the script thread), after the tweens and before the sprites' own
	 *  motion; shift: the seconds the Game Monitor's "Step" goes on while the clock stands still */
	static void step(OCard cd, double shift) {
		if (none()) return;
		if (shift > 0) for (Walk2D w : all()) { w.begins -= Math.round(shift * 1e9); w.looked -= Math.round(shift * 1e9); }
		lastStep = Platform.get().nanoTime();
		List<Say> says = advance(cd, all(), WORK);
		synchronized (Walk2D.class) {
			SEARCHED[searchedAt] = (int) Math.min(Integer.MAX_VALUE, PathGrid2D.looked - lookedBefore); // (with those of the walk2D lines since the last step)
			lookedBefore = PathGrid2D.looked;
			searchedAt = (searchedAt + 1) % SEARCHED.length;
		}
		deliver(cd, says);
	}
	/** The most places one step of the last second looked at (0: nothing walks) */
	static synchronized int searched() {
		if (WALKS.isEmpty()) return 0;
		int most = 0;
		for (int n : SEARCHED) most = Math.max(most, n);
		return most;
	}
	/** A handler waits: they walk on, what there is to send is sent after it; whether any walks */
	static boolean pollInWait() {
		if (none() || GameClock.stopped()) return false;
		OCard cd = current();
		if (cd == null || !on(cd)) return false;
		long now = Platform.get().nanoTime();
		if (now - lastStep >= PERIOD - 1_000_000L) { lastStep = now; post(cd, advance(cd, all(), WORK)); }
		return true;
	}

	private static void post(OCard cd, List<Say> says) { if (!says.isEmpty()) TTalk.runOnScriptThread(() -> deliver(cd, says), true); }
	private static void deliver(OCard cd, List<Say> says) {
		TTalk talk = TTalk.talk;
		if (talk == null) return;
		for (int i = 0; i < says.size(); i++) {
			Say s = says.get(i);
			if (TTalk.stop) { post(cd, new ArrayList<>(says.subList(i, says.size()))); return; } // (Command-period: the rest after it)
			boolean still; // (a message before may have stopped it, or set it walking somewhere else)
			synchronized (Walk2D.class) { still = s.end ? ENDING.remove(s.to, s.walk) : WALKS.get(s.to) == s.walk || ENDING.get(s.to) == s.walk; }
			if (!still || !SpriteLayer.alive(s.to) || !shown(s.to, current())) continue; // (deleted, or another card)
			try { talk.ReceiveMessage(s.message, s.params, s.to, null, false); }
			catch (xTalkException e) { post(cd, new ArrayList<>(says.subList(i + 1, says.size()))); return; } // (the error was shown)
		}
	}

	// ================================================================== asking for a way only (§3.4)

	/** walkPath2D: where the sprite's loc would turn on its way to a point (the first: where it is), a line each; empty: there is none */
	static String path(OSprite s, double x, double y) throws xTalkException {
		OCard cd = current();
		if (!shown(s, cd)) throw new xTalkException("walk2D moves a sprite of the card shown");
		Ground g = Ground.of(cd, s);
		double[] box = s.hitRect();
		double cx = (box[0] + box[2]) / 2, cy = (box[1] + box[3]) / 2, ox = cx - s.x, oy = cy - s.y;
		PathGrid2D.Way way;
		synchronized (PathGrid2D.class) {
			way = g.without(null).cells.way(box[2] - box[0], box[3] - box[1], cx - g.left, cy - g.top, x + ox - g.left, y + oy - g.top, s.walkWays, 0);
		}
		if (!way.reached) return "";
		StringBuilder b = new StringBuilder();
		int n = way.points.size();
		for (int q = 0; q < n; q++) {
			double[] p = way.points.get(q);
			if (q > 0 && q < n - 1) { // (by the cells: only where it turns)
				double[] a = way.points.get(q - 1), c = way.points.get(q + 1);
				if (Math.abs((p[0] - a[0]) * (c[1] - p[1]) - (p[1] - a[1]) * (c[0] - p[0])) < 1e-9) continue;
			}
			if (b.length() > 0) b.append('\n');
			b.append(OSprite.num(p[0] + g.left - ox)).append(',').append(OSprite.num(p[1] + g.top - oy));
		}
		return b.toString();
	}
	/** walkPoint2D: the point nearest to one where a box so big stands (w 0: a cell); empty: there is none */
	static String point(double x, double y, double w, double h) throws xTalkException {
		OCard cd = current();
		if (cd == null) return "";
		Ground g = Ground.of(cd);
		synchronized (PathGrid2D.class) {
			double[] p = g.without(null).cells.stand(w > 0 ? w : g.cw, h > 0 ? h : g.ch, x - g.left, y - g.top);
			return p == null ? "" : OSprite.num(p[0] + g.left) + "," + OSprite.num(p[1] + g.top);
		}
	}

	/** What is left of a sprite's way, for the IDE's line over the card (any thread): the centre of its box now, then the places
	 *  it goes through (stage points); null: it does not walk */
	static double[][] ahead(OSprite s) {
		Walk2D w = of(s);
		double[][] p = w == null ? null : w.points;
		if (p == null) return null;
		int from = Math.max(0, Math.min(w.next, p.length - 1));
		double[][] out = new double[p.length - from + 1][];
		out[0] = centre(s);
		System.arraycopy(p, from, out, 1, p.length - from);
		return out;
	}
	/** The ground as the IDE shows it: the cells' corner and size on the stage, how dear each is (0: closed), where one is landed on from above only */
	record Shown(double left, double top, double cw, double ch, int cols, int rows, float[] cost, boolean[] edge) {}
	private static Ground.Grid shownGrid;
	private static Shown shownGround;
	/** The card's ground now, its obstacles closed (the script thread); null: none, or a map that is too big. The same object while it is the same */
	static Shown shownGround(OCard cd) {
		if (cd == null) return null;
		try {
			Ground g = Ground.of(cd);
			Ground.Grid now = g.without(null);
			if (now != shownGrid) { shownGrid = now; shownGround = new Shown(g.left, g.top, g.cw, g.ch, g.cols, g.rows, now.cells.cost, now.cells.edge); }
			return shownGround;
		} catch (xTalkException e) { return null; }
	}

	/** (tests) the places its way goes through now */
	static double[][] wayOf(OSprite s) { Walk2D w = of(s); return w == null ? null : w.points; }
	/** (tests) */
	static synchronized void clear() { WALKS.clear(); ENDING.clear(); Ground.forget(); shownGrid = null; shownGround = null; }

	// ================================================================== the ground (§4.1)

	/** The cells of a card: the tile layers' (or the card in squares of its walkCell), and the obstacles that stand on them now */
	static final class Ground {
		/** the cells' corner on the stage and their size, and the number of the first column and row in the layer they are from */
		final double left, top, cw, ch;
		final int cols, rows, firstCol, firstRow;
		private final float[] cost;
		private final boolean[] edge;
		private final List<Object> key;
		/** The cells with the obstacles of some rectangles closed: the last few, so the same stays the same object */
		private final LinkedHashMap<List<Integer>, Grid> grids = new LinkedHashMap<>();
		/** the obstacles now and the cells each is over (its own, columns and rows), and the grid of all of them */
		private Map<OObject, int[]> stones = Map.of();
		private final Map<OObject, WalkParts.Touched> touched = new HashMap<>();
		private Grid whole;

		/** The cells as they are with some obstacles */
		static final class Grid { final PathGrid2D cells; private Grid(PathGrid2D g) { cells = g; } }

		private static Ground last;
		static void forget() { last = null; }

		static Ground of(OCard cd) throws xTalkException { return of(cd, null); }
		/** The ground of a card as it is now; but: a sprite that is no obstacle for this */
		static Ground of(OCard cd, OSprite but) throws xTalkException {
			synchronized (Walk2D.class) {
				List<OTileLayer> layers = layers(cd);
				List<OShape> floors = WalkParts.floors(cd);
				List<Object> key = WalkParts.keys(floors);
				double[] area = null;
				double cell = 0;
				if (layers.isEmpty()) {
					boolean bounds = cd.spriteBounds != null && cd.spriteBounds[2] > cd.spriteBounds[0] && cd.spriteBounds[3] > cd.spriteBounds[1];
					area = bounds ? cd.spriteBounds.clone() : new double[] {0, 0, cd.stack.width, cd.stack.height, floors.isEmpty() ? 0 : 1}; // (1: as far as the floors go)
					cell = cellOf(cd, !floors.isEmpty());
					for (double v : area) key.add(v);
					key.add(cell);
				}
				for (OTileLayer l : layers) {
					OTileset t = l.tileset();
					key.add(System.identityHashCode(l)); key.add(l.revision); key.add(System.identityHashCode(t)); key.add(t.revision);
					key.add(l.originX); key.add(l.originY); key.add(l.cols); key.add(l.rows);
				}
				Ground g = last;
				if (g == null || !g.key.equals(key)) last = g = layers.isEmpty() ? new Ground(area, cell, floors, key) : new Ground(layers, floors, key);
				g.stonesNow(cd, but);
				return g;
			}
		}
		/** The layers that count: those that stop a sprite (TileLayers.hitLayers: the hidden ones too) and those with a walkCost */
		private static List<OTileLayer> layers(OCard cd) {
			List<OTileLayer> out = new ArrayList<>();
			for (OTileLayer l : TileLayers.shown(cd)) { OTileset t = l.tileset(); if (t != null && l.cols > 0 && l.rows > 0 && t.anyGround()) out.add(l); }
			return out;
		}

		private Ground(double[] area, double cell, List<OShape> floors, List<Object> key) throws xTalkException {
			this.key = key;
			cw = ch = cell;
			double[] b = area.length > 4 && area[4] == 1 ? WalkParts.bounds(floors) : null; // (the cells stay where the card's are, on past its edges)
			firstCol = b == null ? 0 : (int) Math.max(-1e6, Math.min(0, Math.floor(b[0] / cell))); firstRow = b == null ? 0 : (int) Math.max(-1e6, Math.min(0, Math.floor(b[1] / cell)));
			left = area[0] + firstCol * cell; top = area[1] + firstRow * cell;
			cols = count(((b == null ? area[2] : Math.max(area[2], b[2])) - left) / cell, 1); rows = count(((b == null ? area[3] : Math.max(area[3], b[3])) - top) / cell, cols);
			cost = new float[cols * rows];
			java.util.Arrays.fill(cost, 1);
			edge = null;
			if (!floors.isEmpty()) WalkParts.keepInside(floors, cost, cols, rows, left, top, cw, ch);
		}
		private static int count(double cells, int other) throws xTalkException {
			double n = Math.max(1, Math.ceil(cells - 1e-6));
			if (n * other > PathGrid2D.MAX_CELLS) throw new xTalkException("This map is too big to walk on: {0} cells at most", Integer.toString(PathGrid2D.MAX_CELLS));
			return (int) n;
		}

		/** All the layers on the cells of the finest of them (of several as fine the biggest), as far as any of them goes; with
		 *  walkable shapes as far as those go (past the layers they alone say where) */
		private Ground(List<OTileLayer> layers, List<OShape> floors, List<Object> key) throws xTalkException {
			this.key = key;
			OTileLayer fine = null;
			double l = Double.MAX_VALUE, t = l, r = -l, b = -l;
			for (OTileLayer y : layers) {
				OTileset s = y.tileset();
				if (fine == null || area(s) < area(fine.tileset()) || area(s) == area(fine.tileset()) && (long) y.cols * y.rows > (long) fine.cols * fine.rows) fine = y;
				l = Math.min(l, y.originX); t = Math.min(t, y.originY);
				r = Math.max(r, y.originX + (double) y.cols * s.tileW); b = Math.max(b, y.originY + (double) y.rows * s.tileH);
			}
			double[] f = floors.isEmpty() ? null : WalkParts.bounds(floors);
			if (f != null) { l = Math.min(l, f[0]); t = Math.min(t, f[1]); r = Math.max(r, f[2]); b = Math.max(b, f[3]); }
			cw = fine.tileset().tileW; ch = fine.tileset().tileH;
			firstCol = (int) Math.floor((l - fine.originX) / cw + 1e-6); firstRow = (int) Math.floor((t - fine.originY) / ch + 1e-6);
			left = fine.originX + firstCol * cw; top = fine.originY + firstRow * ch;
			cols = count((r - left) / cw, 1); rows = count((b - top) / ch, cols);
			float[] cost = new float[cols * rows];
			boolean[] edge = null;
			java.util.Arrays.fill(cost, -1); // (nothing said: 1)
			for (OTileLayer y : layers) {
				OTileset s = y.tileset();
				int most = 0;
				for (int n : s.tiles.keySet()) most = Math.max(most, n);
				float[] costs = new float[most + 1];
				boolean[] stops = new boolean[most + 1];
				for (int n = 0; n <= most; n++) { costs[n] = n == 0 ? -1 : s.solid(n) ? 0 : s.walkCost(n); stops[n] = n > 0 && !s.solid(n) && s.platform(n); }
				for (int j = 0; j < y.rows; j++) {
					int j0 = (int) Math.floor((y.originY + (double) j * s.tileH - top) / ch + 1e-6), j1 = (int) Math.ceil((y.originY + (j + 1.0) * s.tileH - top) / ch - 1e-6) - 1;
					for (int i = 0; i < y.cols; i++) {
						int n = y.cells[j * y.cols + i] & OTileLayer.TILE;
						if (n == 0 || n > most || costs[n] < 0 && !stops[n]) continue;
						int i0 = (int) Math.floor((y.originX + (double) i * s.tileW - left) / cw + 1e-6), i1 = (int) Math.ceil((y.originX + (i + 1.0) * s.tileW - left) / cw - 1e-6) - 1;
						for (int q = j0; q <= j1; q++) for (int p = i0; p <= i1; p++) {
							int k = q * cols + p;
							if (costs[n] == 0) cost[k] = 0;
							else if (cost[k] != 0 && costs[n] > cost[k]) cost[k] = costs[n];
							if (stops[n] && q == j0) { if (edge == null) edge = new boolean[cols * rows]; edge[k] = true; }
						}
					}
				}
			}
			for (int k = 0; k < cost.length; k++) if (cost[k] < 0) cost[k] = 1;
			if (!floors.isEmpty()) WalkParts.keepInside(floors, cost, cols, rows, left, top, cw, ch);
			this.cost = cost; this.edge = edge;
		}
		private static long area(OTileset s) { return (long) s.tileW * s.tileH; }

		/** The obstacles that stand on it now: the visible sprites with obstacle, but not those that walk themselves, and the
		 *  buttons, fields and shapes with obstacle */
		private void stonesNow(OCard cd, OSprite but) {
			Map<OObject, int[]> now = Map.of();
			for (OCardBase o : new OCardBase[] {cd.bg, cd}) if (o != null) for (OSprite s : o.sprites) {
				if (!s.obstacle || s == but || !s.getVisible() || WALKS.containsKey(s)) continue;
				double[] b = s.hitRect();
				int c0 = Math.max(0, (int) Math.floor((b[0] + PathGrid2D.SKIN - left) / cw)), c1 = Math.min(cols - 1, (int) Math.floor((b[2] - PathGrid2D.SKIN - left) / cw));
				int r0 = Math.max(0, (int) Math.floor((b[1] + PathGrid2D.SKIN - top) / ch)), r1 = Math.min(rows - 1, (int) Math.floor((b[3] - PathGrid2D.SKIN - top) / ch));
				if (c0 > c1 || r0 > r1) continue;
				if (now.isEmpty()) now = new LinkedHashMap<>();
				now.put(s, new int[] {c0, r0, c1, r1});
			}
			for (OObject p : WalkParts.obstacles(cd)) {
				int[] at = touched.computeIfAbsent(p, k -> new WalkParts.Touched()).of(p, cols, rows, left, top, cw, ch);
				if (at.length == 0) continue;
				if (now.isEmpty()) now = new LinkedHashMap<>();
				now.put(p, at);
			}
			stones = now;
			whole = null;
		}
		/** The cells with the obstacles closed, but not the one that is walked to */
		Grid without(OSprite target) {
			boolean one = target != null && stones.containsKey(target);
			if (!one && whole != null) return whole;
			List<Integer> k = new ArrayList<>(stones.size() * 4);
			for (Map.Entry<OObject, int[]> e : stones.entrySet()) if (e.getKey() != target) for (int v : e.getValue()) k.add(v);
			Grid g = grids.get(k);
			if (g == null) {
				float[] c = cost;
				if (!k.isEmpty()) {
					c = cost.clone();
					for (int q = 0; q < k.size(); q += 4) for (int r = k.get(q + 1); r <= k.get(q + 3); r++) for (int i = k.get(q); i <= k.get(q + 2); i++) c[r * cols + i] = 0;
				}
				if (grids.size() >= 16) grids.remove(grids.keySet().iterator().next());
				grids.put(k, g = new Grid(new PathGrid2D(cols, rows, cw, ch, c, edge)));
			}
			if (!one) whole = g;
			return g;
		}
	}
	/** A card without tile layers is walked on in squares so big (its walkCell); with a walkable shape, whose edge is seldom
	 *  along them, in smaller ones */
	static final double DEFAULT_CELL = 16, FLOOR_CELL = 8;
	static double cellOf(OCard cd) { return cellOf(cd, !WalkParts.floors(cd).isEmpty()); }
	private static double cellOf(OCard cd, boolean floors) { return cd.walkCell > 0 ? cd.walkCell : cd.bg != null && cd.bg.walkCell > 0 ? cd.bg.walkCell : floors ? FLOOR_CELL : DEFAULT_CELL; }
}
