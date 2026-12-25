import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;

/**
 * The words of the 2D way finding (PATHFINDING-2D-SPEC-ja.md §3), read here and run by {@link Walk2D} and {@link PathGrid2D}:
 * <pre>
 * walk2D sprite to x,y | to cell column,row [of tileLayer2D] | to sprite [within distance]  [at speed pixels a second]
 * stop walk2D sprite
 * walkPath2D(sprite, x, y)                where its loc would turn on the way there, a line each; empty: it can't get there
 * walkPoint2D(x, y [, width, height])     the point nearest to it where a box so big stands
 * cellPath(map, column, row, toColumn, toRow [, walls [, 4 or 8]])   the cells of the way with the fewest steps on a map of characters
 * cellReach(map, column, row, steps [, walls [, 4 or 8]])            the cells within so many steps: column,row,steps
 * </pre>
 */
final class Walk2DWords {
	private Walk2DWords() {}

	static final Set<String> FUNCTIONS = Set.of("walkpath2d", "walkpoint2d", "cellpath", "cellreach");
	private static final Set<String> CARD = Set.of("card", "cd", "background", "bkgnd", "bg");

	private static xTalkException usage() { return new xTalkException("Use walk2D <sprite> to <x,y, cell c,r or a sprite> [within d] [at speed s]"); }

	/** walk2D …: what the result is after it (empty, or unreachable) */
	static String walk(ArrayList<String> list, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) throws xTalkException {
		TweenWords.Words w = new TweenWords.Words(list, types, mem, object, target);
		int[] depth = w.depths();
		int n = w.size(), to = -1, within = -1, speed = -1;
		for (int k = 2; k < n; k++) {
			if (depth[k] != 0) continue;
			String s = w.at(k);
			if (to < 0) { if (s.equals("to") && !TTalk.chunkRangeTo(list, types, k)) to = k; }
			else if (k == to + 1) continue;
			else if (within < 0 && s.equals("within")) within = k;
			else if (speed < 0 && s.equals("at") && w.at(k + 1).equals("speed")) speed = k;
		}
		int end = Math.min(within < 0 ? n : within, speed < 0 ? n : speed) - 1;
		if (to < 0 || end <= to || within == n - 1 || speed >= n - 2) throw usage();
		if (!(TweenWords.objectAt(w, 1, to - 1) instanceof OSprite who)) throw new xTalkException("walk2D moves a sprite");

		// where to: a cell, a sprite (its words, or an expression that names one), else a point
		double[] point = null;
		int[] cell = null;
		OTileLayer layer = null;
		OSprite toward = null;
		String first = w.at(to + 1);
		if (first.equals("cell") && end > to + 1) {
			int of = -1;
			for (int k = to + 3; k < end; k++)
				if (depth[k] == 0 && w.at(k).equals("of") && w.at(CARD.contains(w.at(k + 1)) ? k + 2 : k + 1).equals("tilelayer2d")) of = k;
			if (of > 0) {
				if (!(TweenWords.objectAt(w, of + 1, end) instanceof OTileLayer l) || l.tileset() == null) throw usage();
				layer = l;
			}
			double[] c = numbers(w.list(to + 2, of > 0 ? of - 1 : end, depth, usage()));
			if (c == null) throw new xTalkException("walk2D needs a cell's column,row after cell");
			cell = new int[] {(int) Math.floor(c[0]), (int) Math.floor(c[1])};
		} else {
			if (first.equals("sprite") || first.equals("me") || CARD.contains(first) && w.at(to + 2).equals("sprite")) {
				OObject o = TweenWords.objectAt(w, to + 1, end);
				if (!(o instanceof OSprite s)) throw new xTalkException("walk2D goes to a sprite, a cell or x,y");
				toward = s;
			} else {
				String v = w.list(to + 1, end, depth, usage());
				point = numbers(v);
				if (point == null) {
					if (!TTalk.isObjectDescriptor(v)) throw new xTalkException("walk2D goes to a sprite, a cell or x,y");
					toward = SpriteWords.sprite(v);
				}
			}
		}
		double near = 0;
		if (within > 0) {
			near = number(w.value(within + 1, (speed > within ? speed : n) - 1), "within");
			if (near < 0) throw new xTalkException("{0} cannot be below 0", "within");
			if (toward == null) throw new xTalkException("within goes with walking to a sprite");
		}
		if (speed > 0) who.setProperty("walkspeed", w.value(speed + 2, (within > speed ? within : n) - 1).trim());
		return Walk2D.start(who, point, cell, layer, toward, near);
	}

	/** stop walk2D …: false when the statement is another stop */
	static boolean stop(ArrayList<String> list, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) throws xTalkException {
		TweenWords.Words w = new TweenWords.Words(list, types, mem, object, target);
		if (!w.at(1).equals("walk2d")) return false;
		if (w.size() < 3 || !(TweenWords.objectAt(w, 2, w.size() - 1) instanceof OSprite who)) throw new xTalkException("stop walk2D stops a sprite");
		Walk2D.stop(who);
		return true;
	}

	/** Two numbers apart by a comma, or null */
	private static double[] numbers(String v) {
		String[] it = v.split(",", -1);
		if (it.length != 2) return null;
		try {
			double[] out = {Double.parseDouble(it[0].trim()), Double.parseDouble(it[1].trim())};
			return Double.isFinite(out[0]) && Double.isFinite(out[1]) ? out : null;
		} catch (NumberFormatException e) { return null; }
	}
	private static double number(String v, String what) throws xTalkException {
		try { double d = Double.parseDouble(v.trim()); if (Double.isFinite(d)) return d; } catch (NumberFormatException e) { /* (below) */ }
		throw new xTalkException("{0} requires a number", what);
	}

	// ================================================================== the functions (§3.4, §3.5)

	static boolean handles(String message, boolean isFunc) { return isFunc && FUNCTIONS.contains(message.toLowerCase(Locale.ROOT)); }

	/** The numbers among the parameters from one on: so many; a point or a cell may be one parameter ("3,4"). at: the next parameter */
	private static final class Numbers {
		final double[] value;
		int at;
		Numbers(String[] p, int from, int count, xTalkException usage) throws xTalkException {
			value = new double[count];
			at = from;
			for (int k = 0; k < count; at++) {
				if (at >= p.length) throw usage;
				for (String s : p[at].split(",", -1)) {
					if (k == count) throw usage;
					try { value[k++] = Double.parseDouble(s.trim()); } catch (NumberFormatException e) { throw new xTalkException("Expected a number here: {0}", s); }
				}
			}
		}
		int whole(int k) { return (int) Math.floor(value[k]); }
	}

	static String run(String message, String[] params) throws xTalkException {
		String[] p = params == null ? new String[0] : params;
		switch (message.toLowerCase(Locale.ROOT)) {
			case "walkpath2d": {
				xTalkException usage = new xTalkException("Use walkPath2D(sprite, x, y)");
				if (p.length < 2) throw usage;
				Numbers n = new Numbers(p, 1, 2, usage);
				return Walk2D.path(SpriteWords.sprite(p[0]), n.value[0], n.value[1]);
			}
			case "walkpoint2d": {
				xTalkException usage = new xTalkException("Use walkPoint2D(x, y [, width, height])");
				Numbers n = new Numbers(p, 0, 2, usage);
				double[] size = n.at < p.length ? new Numbers(p, n.at, 2, usage).value : new double[2];
				return Walk2D.point(n.value[0], n.value[1], size[0], size[1]);
			}
			case "cellpath": {
				xTalkException usage = new xTalkException("Use cellPath(map, column, row, toColumn, toRow [, walls [, 4 or 8]])");
				if (p.length < 2) throw usage;
				Numbers n = new Numbers(p, 1, 4, usage);
				int ways = ways(p, n.at + 1);
				synchronized (PathGrid2D.class) { return board(p, n.at).cellPath(n.whole(0), n.whole(1), n.whole(2), n.whole(3), ways); }
			}
			case "cellreach": {
				xTalkException usage = new xTalkException("Use cellReach(map, column, row, steps [, walls [, 4 or 8]])");
				if (p.length < 2) throw usage;
				Numbers n = new Numbers(p, 1, 3, usage);
				return board(p, n.at).cellReach(n.whole(0), n.whole(1), n.whole(2), ways(p, n.at + 1));
			}
		}
		throw new xTalkException("Unknown function {0}", message);
	}
	private static PathGrid2D board(String[] p, int walls) throws xTalkException {
		PathGrid2D g = PathGrid2D.board(p[0], walls < p.length && !p[walls].isEmpty() ? p[walls] : "#");
		if (g == null) throw new xTalkException("This map is too big to walk on: {0} cells at most", Integer.toString(PathGrid2D.MAX_CELLS));
		return g;
	}
	private static int ways(String[] p, int at) throws xTalkException {
		String v = at < p.length ? p[at].trim() : "";
		if (v.isEmpty() || v.equals("4")) return 4;
		if (v.equals("8")) return 8;
		throw new xTalkException("The ways to step are 4 or 8: {0}", v);
	}
}
