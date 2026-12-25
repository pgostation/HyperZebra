import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finding a way over a grid of cells (PATHFINDING-2D-SPEC-ja.md §4, §7): only the arithmetic, it knows no sprites and no
 * screen. Each cell costs something to walk on (1: as usual, 3: as far as three, 0: closed); a cell may have a top edge that
 * stops what comes down onto it (a platform tile, as tileCollide). A box walks so that all the cells under it are open: for
 * a box of n x m cells the grid is seen as {@link Room}, its places the cell at the box's top left.
 * <p>
 * A way is looked for by A* ({@link #way}), or, when many want to go to one place, down a map of how far every place is from
 * it ({@link Distances}); for walkWays free it is then pulled straight as far as the box itself slides past every closed
 * cell. When the goal cannot be reached it goes to the place nearest to it. The same grid and the same start always give the
 * same way: plain double arithmetic (square roots, no other functions), a queue that takes equals in an order of its own.
 * <p>
 * Places and sizes here are from the grid's top left corner, in the units of its cells' sizes; Walk2D adds the corner.
 */
final class PathGrid2D {
	/** A grid with more cells than this is not made (2048 x 2048) */
	static final int MAX_CELLS = 1 << 22;
	/** How far into a closed cell a box may reach and still not touch it */
	static final double SKIN = 0.01;
	/** This many ways to one place: a map of the distances to it, not a search for each */
	static final int MANY = 10;
	private static final double FAR = Double.MAX_VALUE;
	/** Right, down, left, up, then the four between them */
	private static final int[] DI = {1, 0, -1, 0, 1, -1, -1, 1}, DJ = {0, 1, 0, -1, 1, 1, -1, -1};
	private static int back(int d) { return d & 4 | (d & 3) ^ 2; }

	final int cols, rows;
	/** a cell's width and height; what a step across, down and between costs (times the cell's cost), and a turn */
	final double cw, ch;
	private final double across, down, between, turn;
	/** what each cell costs, 0: closed */
	final float[] cost;
	/** cells whose top edge stops what comes down onto it, or null: none */
	final boolean[] edge;
	/** the least a step costs here (1, less with a cell cheaper than 1) */
	private final double least;
	private final Map<Integer, Room> rooms = new HashMap<>();

	PathGrid2D(int cols, int rows, double cw, double ch, float[] cost, boolean[] edge) {
		this(cols, rows, cw, ch, Math.sqrt(cw * cw + ch * ch), 1e-6 * Math.min(cw, ch), cost, edge);
	}
	private PathGrid2D(int cols, int rows, double cw, double ch, double between, double turn, float[] cost, boolean[] edge) {
		this.cols = cols; this.rows = rows; this.cw = cw; this.ch = ch;
		across = cw; down = ch; this.between = between; this.turn = turn;
		this.cost = cost; this.edge = edge;
		float low = 1;
		for (float c : cost) if (c > 0 && c < low) low = c;
		least = low;
	}

	/** Places looked at by the searches and the maps so far (the game loop's steps share out their work by it) */
	static long looked;

	// ================================================================== boxes

	private record Asked(double x, double y, int region) {}

	/** The grid for a box of n x m cells: a place is the cell at its top left, k = row * cols + column */
	final class Room {
		final int n, m;
		/** the dearest cell under the box at each place, 0: a closed one there, or the box would leave the grid */
		final float[] open;
		/** places the box cannot go down from (a platform's top edge is under it), or null */
		final boolean[] held;
		/** which places hang together (from 1; 0: closed), made when first asked for */
		private int[] region;
		private final Map<Asked, Integer> nearest = new HashMap<>();
		private final LinkedHashMap<Integer, Distances> maps = new LinkedHashMap<>();

		private Room(int n, int m) {
			this.n = n; this.m = m;
			open = n == 1 && m == 1 ? cost : dearest(n, m);
			boolean[] h = null;
			if (edge != null) {
				h = new boolean[cols * rows];
				for (int j = 0; j + m < rows; j++) for (int i = 0; i + n <= cols; i++)
					for (int a = 0; a < n; a++) if (edge[(j + m) * cols + i + a]) { h[j * cols + i] = true; break; }
			}
			held = h;
		}
		/** The centre of the box at a place */
		double x(int k) { return (k % cols + n / 2.0) * cw; }
		double y(int k) { return (k / cols + m / 2.0) * ch; }

		/** Whether the box may step from place k (i, j) the way d: the place is open, no corner is cut, no platform is in the way */
		private boolean step(int k, int i, int j, int d) {
			int a = i + DI[d], b = j + DJ[d];
			if (a < 0 || b < 0 || a >= cols || b >= rows || open[b * cols + a] == 0) return false;
			if (d >= 4 && (open[j * cols + a] == 0 || open[b * cols + i] == 0)) return false;
			return held == null || DJ[d] <= 0 || !held[k] && (d < 4 || !held[j * cols + a]);
		}
		private double length(int d) { return d >= 4 ? between : (d & 1) == 0 ? across : down; }

		/** The places that hang together, one-way edges or not (a step between two needs both sides open, so the four sides do) */
		int region(int k) {
			if (region == null) {
				int[] r = new int[cols * rows], queue = new int[1024];
				int next = 0;
				for (int s = 0; s < r.length; s++) {
					if (open[s] == 0 || r[s] != 0) continue;
					r[s] = ++next;
					int size = 0;
					queue[size++] = s;
					while (size > 0) {
						int c = queue[--size], i = c % cols, j = c / cols;
						if (size + 4 > queue.length) queue = Arrays.copyOf(queue, queue.length * 2);
						if (i + 1 < cols && open[c + 1] != 0 && r[c + 1] == 0) { r[c + 1] = next; queue[size++] = c + 1; }
						if (i > 0 && open[c - 1] != 0 && r[c - 1] == 0) { r[c - 1] = next; queue[size++] = c - 1; }
						if (j + 1 < rows && open[c + cols] != 0 && r[c + cols] == 0) { r[c + cols] = next; queue[size++] = c + cols; }
						if (j > 0 && open[c - cols] != 0 && r[c - cols] == 0) { r[c - cols] = next; queue[size++] = c - cols; }
					}
				}
				region = r;
			}
			return region[k];
		}

		/** The open place whose centre is nearest to a point, of one region (0: of any); -1: none. Looked for in rings round it */
		int nearest(double x, double y, int of) {
			int ci = clamp((int) Math.round(x / cw - n / 2.0), cols - n), cj = clamp((int) Math.round(y / ch - m / 2.0), rows - m);
			if (cols < n || rows < m) return -1;
			Asked key = of == 0 ? null : new Asked(x, y, of);
			if (key != null) { // (many that chase one who cannot be reached ask the same)
				Integer was = nearest.get(key);
				if (was != null) return was;
			}
			int best = -1;
			double bestD = FAR;
			for (int q = 0; q < cols + rows; q++) {
				// (the nearest a centre in this ring can be)
				double near = q * Math.min(cw, ch) - Math.max(off(x, ci, n, cw), off(y, cj, m, ch));
				if (best >= 0 && near > 0 && near * near > bestD) break;
				if (ci - q < 0 && cj - q < 0 && ci + q > cols && cj + q > rows) break;
				for (int j = Math.max(0, cj - q); j <= Math.min(rows - m, cj + q); j++) {
					boolean whole = j == cj - q || j == cj + q;
					for (int i = ci - q; i <= ci + q; i += whole || q == 0 ? 1 : 2 * q) {
						if (i < 0 || i > cols - n) continue;
						int k = j * cols + i;
						looked++;
						if (open[k] == 0 || of != 0 && region(k) != of) continue;
						double dx = x(k) - x, dy = y(k) - y, d = dx * dx + dy * dy;
						if (d < bestD) { bestD = d; best = k; }
					}
				}
			}
			if (key != null) { if (nearest.size() > 4000) nearest.clear(); nearest.put(key, best); }
			return best;
		}
		/** how far a point is from the centre of the place it was clamped to */
		private double off(double v, int c, int size, double cell) { return Math.abs(v - (c + size / 2.0) * cell); }

		/** The map of the distances to a place; the last few are kept (one chased moves on) */
		private Distances map(int goal, int ways) {
			int key = goal * 2 + (ways == 4 ? 1 : 0);
			Distances d = maps.get(key);
			if (d == null) {
				if (maps.size() >= 4) maps.remove(maps.keySet().iterator().next());
				maps.put(key, d = new Distances(this, goal, ways == 4 ? 4 : 8));
			}
			return d;
		}
	}
	private static int clamp(int v, int most) { return Math.max(0, Math.min(Math.max(0, most), v)); }

	/** How many cells a box of a size takes */
	static int cells(double size, double cell) { return Math.max(1, (int) Math.ceil((size - 2 * SKIN) / cell)); }
	/** The grid for a box w x h big */
	Room room(double w, double h) {
		int n = cells(w, cw), m = cells(h, ch);
		return rooms.computeIfAbsent(n * 65536 + m, k -> new Room(n, m));
	}
	private float[] dearest(int n, int m) {
		float[] line = new float[cost.length], out = new float[cost.length];
		for (int j = 0; j < rows; j++) for (int i = 0; i + n <= cols; i++) {
			float c = 0;
			for (int a = 0; a < n; a++) { float v = cost[j * cols + i + a]; if (v == 0) { c = 0; break; } c = Math.max(c, v); }
			line[j * cols + i] = c;
		}
		for (int j = 0; j + m <= rows; j++) for (int i = 0; i + n <= cols; i++) {
			float c = 0;
			for (int b = 0; b < m; b++) { float v = line[(j + b) * cols + i]; if (v == 0) { c = 0; break; } c = Math.max(c, v); }
			out[j * cols + i] = c;
		}
		return out;
	}

	// ================================================================== a box sliding straight (§4.3)

	/** What it costs a box (half its size: hw, hh) to slide straight from a to b: the length times the dearest cell it touches;
	 *  FAR when it touches a closed one, leaves the grid or comes down onto a platform's edge */
	double slide(double ax, double ay, double bx, double by, double hw, double hh) {
		double dx = bx - ax, dy = by - ay, dear = 0;
		hw = Math.max(0, hw - SKIN); hh = Math.max(0, hh - SKIN);
		int c0 = (int) Math.floor((Math.min(ax, bx) - hw) / cw), c1 = (int) Math.floor((Math.max(ax, bx) + hw) / cw);
		for (int c = c0; c <= c1; c++) {
			// the part of the way (0 to 1) the box is over this column
			double t0 = 0, t1 = 1, l = c * cw - hw, r = (c + 1) * cw + hw;
			if (Math.abs(dx) < 1e-9) { if (ax <= l || ax >= r) continue; }
			else {
				double u = (l - ax) / dx, v = (r - ax) / dx;
				if (u > v) { double s = u; u = v; v = s; }
				t0 = Math.max(0, u); t1 = Math.min(1, v);
				if (t0 >= t1) continue;
			}
			if (c < 0 || c >= cols) return FAR;
			double y0 = ay + dy * t0, y1 = ay + dy * t1;
			int r0 = (int) Math.floor((Math.min(y0, y1) - hh) / ch), r1 = (int) Math.floor((Math.max(y0, y1) + hh) / ch);
			for (int j = r0; j <= r1; j++) {
				if (j < 0 || j >= rows) return FAR;
				float k = cost[j * cols + c];
				if (k == 0) return FAR;
				if (k > dear) dear = k;
				if (edge != null && dy > 0 && edge[j * cols + c] && j * ch >= y0 + hh - SKIN && j * ch < y1 + hh) return FAR;
			}
		}
		return Math.sqrt(dx * dx + dy * dy) * dear;
	}
	private boolean stands(double x, double y, double hw, double hh) { return slide(x, y, x, y, hw, hh) != FAR; }

	// ================================================================== a way

	/** A way from where a box is: the centres it goes through (the first: where it is) and the place each is the centre of (-1:
	 *  none); whether it ends at the goal. cost: its length times what it walks on */
	static final class Way {
		final List<double[]> points = new ArrayList<>();
		final List<Integer> places = new ArrayList<>();
		boolean reached;
		double cost;
		private void add(double x, double y, int place) {
			int last = points.size() - 1;
			if (last >= 0 && Math.abs(points.get(last)[0] - x) < 1e-9 && Math.abs(points.get(last)[1] - y) < 1e-9) { if (place >= 0) places.set(last, place); return; }
			points.add(new double[] {x, y}); places.add(place);
		}
	}

	/**
	 * The way of a box w x h big from its centre sx, sy to gx, gy: ways 0 any way, as straight as it can (free); 8 or 4 from
	 * the centre of a cell to the centre of the next. many: how many are on their way there (MANY: one map for all of them).
	 * Always one, if only to where it stands.
	 */
	Way way(double w, double h, double sx, double sy, double gx, double gy, int ways, int many) {
		Room r = room(w, h);
		double hw = w / 2, hh = h / 2;
		Way out = new Way();
		out.add(sx, sy, -1);
		// where it starts: the places round it that it slides to without touching anything; inside a wall or off the grid: the
		// nearest open one, straight
		int[] from = new int[4];
		double[] first = new double[4];
		int starts = 0;
		for (int k : around(r, sx, sy)) {
			double c = ways == 4 ? corner(sx, sy, r.x(k), r.y(k), hw, hh, null) : slide(sx, sy, r.x(k), r.y(k), hw, hh);
			if (c != FAR) { from[starts] = k; first[starts++] = c; }
		}
		if (starts == 0) {
			int k = r.nearest(sx, sy, 0);
			if (k < 0) return out; // (nowhere to stand: it stays)
			from[starts++] = k;
		}
		// where it goes: exactly there when it can stand there; the point at a wall: beside it; a closed place: the nearest to it
		int goal = -1;
		double ex = gx, ey = gy;
		boolean exact = stands(gx, gy, hw, hh);
		if (exact) {
			for (int k : around(r, gx, gy)) if (slide(r.x(k), r.y(k), gx, gy, hw, hh) != FAR) { goal = k; break; }
			if (goal < 0) exact = false;
			else if (ways == 0) { // (straight there over the cheapest there is: no way can be better)
				double c = slide(sx, sy, gx, gy, hw, hh), dx = gx - sx, dy = gy - sy;
				if (c <= Math.sqrt(dx * dx + dy * dy) * least + 1e-9) { out.add(gx, gy, -1); out.reached = true; out.cost = c; return out; }
			}
		}
		if (!exact) {
			int i = (int) Math.round(gx / cw - r.n / 2.0), j = (int) Math.round(gy / ch - r.m / 2.0);
			if (i >= 0 && j >= 0 && i <= cols - r.n && j <= rows - r.m && r.open[j * cols + i] != 0) goal = j * cols + i;
		}
		out.reached = goal >= 0;
		if (goal < 0 || r.region(goal) != r.region(from[0])) {
			out.reached = false;
			goal = r.nearest(gx, gy, r.region(from[0]));
		}
		int[] cells = go(r, from, first, starts, goal, ways, many);
		if (cells == null) { // (one way only: the nearest place the search came to)
			out.reached = false;
			goal = nearestDone(r, gx, gy, ways);
			cells = trail(r, goal, ways);
		}
		// from the first place to the last
		int start = cells[0];
		if (ways == 4) corner(sx, sy, r.x(start), r.y(start), hw, hh, out);
		for (int k : cells) out.add(r.x(k), r.y(k), k);
		if (ways != 0) { out.cost = cost(r, cells); return out; }
		double[] end = exact && out.reached ? new double[] {gx, gy} : beside(r, goal, gx, gy, hw, hh);
		out.add(end[0], end[1], -1);
		pull(out, r, cells, hw, hh);
		return out;
	}
	private double cost(Room r, int[] cells) {
		double c = 0;
		for (int q = 1; q < cells.length; q++) c += stepLength(cells[q - 1], cells[q]) * r.open[cells[q]];
		return c;
	}
	private double stepLength(int a, int b) { return a / cols == b / cols ? across : a % cols == b % cols ? down : between; }

	/** The open places whose centres are less than a cell from a point across and down, the nearest first */
	private int[] around(Room r, double x, double y) {
		double u = x / cw - r.n / 2.0, v = y / ch - r.m / 2.0;
		int i0 = (int) Math.floor(u + 1e-9), j0 = (int) Math.floor(v + 1e-9);
		int[] k = new int[4];
		double[] far = new double[4];
		int size = 0;
		for (int b = 0; b < 2; b++) for (int a = 0; a < 2; a++) {
			int i = i0 + a, j = j0 + b;
			if (a == 1 && u - i0 < 1e-9 || b == 1 && v - j0 < 1e-9) continue; // (on the centre line: only that one)
			if (i < 0 || j < 0 || i > cols - r.n || j > rows - r.m || r.open[j * cols + i] == 0) continue;
			double dx = (u - i) * cw, dy = (v - j) * ch, d = dx * dx + dy * dy;
			int at = size++;
			while (at > 0 && far[at - 1] > d) { far[at] = far[at - 1]; k[at] = k[at - 1]; at--; }
			far[at] = d; k[at] = j * cols + i;
		}
		return Arrays.copyOf(k, size);
	}
	/** Across and down to a place (walkWays 4 from off the centres): what it costs; the corner goes into out */
	private double corner(double sx, double sy, double x, double y, double hw, double hh, Way out) {
		double a = slide(sx, sy, x, sy, hw, hh), b = a == FAR ? FAR : slide(x, sy, x, y, hw, hh);
		if (b != FAR) { if (out != null) out.add(x, sy, -1); return a + b; }
		a = slide(sx, sy, sx, y, hw, hh); b = a == FAR ? FAR : slide(sx, y, x, y, hw, hh);
		if (b == FAR) return FAR;
		if (out != null) out.add(sx, y, -1);
		return a + b;
	}
	/** Where in an open place a box stands nearest to a point */
	private double[] beside(Room r, int k, double gx, double gy, double hw, double hh) {
		double kx = r.x(k), ky = r.y(k), roomX = Math.max(0, r.n * cw / 2 - hw), roomY = Math.max(0, r.m * ch / 2 - hh);
		double x = Math.max(kx - roomX, Math.min(kx + roomX, gx)), y = Math.max(ky - roomY, Math.min(ky + roomY, gy));
		// (along a wall the point itself one way)
		if (Math.abs(gy - ky) < ch && slide(kx, ky, x, gy, hw, hh) != FAR) return new double[] {x, gy};
		if (Math.abs(gx - kx) < cw && slide(kx, ky, gx, y, hw, hh) != FAR) return new double[] {gx, y};
		return new double[] {x, y};
	}

	/** Pulls a way straight: from each point on to the last one in a row the box slides to and that is no dearer that way */
	private void pull(Way w, Room r, int[] cells, double hw, double hh) {
		List<double[]> p = new ArrayList<>(w.points);
		int n = p.size();
		double[] along = new double[n];
		for (int q = 1; q < n; q++) {
			int a = w.places.get(q - 1), b = w.places.get(q);
			double[] u = p.get(q - 1), v = p.get(q);
			double c = a >= 0 && b >= 0 ? stepLength(a, b) * r.open[b] : slide(u[0], u[1], v[0], v[1], hw, hh);
			if (c == FAR) c = Math.sqrt((u[0] - v[0]) * (u[0] - v[0]) + (u[1] - v[1]) * (u[1] - v[1]));
			along[q] = along[q - 1] + c;
		}
		w.points.clear(); w.places.clear();
		w.points.add(p.get(0)); w.places.add(-1);
		w.cost = 0;
		int at = 0;
		while (at < n - 1) {
			int next = at + 1;
			double c = along[next] - along[at];
			while (next + 1 < n) {
				double[] u = p.get(at), v = p.get(next + 1);
				double s = slide(u[0], u[1], v[0], v[1], hw, hh);
				if (s == FAR || s > along[next + 1] - along[at] + 1e-9) break;
				next++;
				c = s;
			}
			int last = w.points.size() - 1;
			if (last > 0 && onward(w.points.get(last - 1), w.points.get(last), p.get(next))) w.points.set(last, p.get(next)); // (into mud and out, straight on)
			else { w.points.add(p.get(next)); w.places.add(-1); }
			w.cost += c;
			at = next;
		}
	}

	/** Whether the way goes straight on at b */
	private static boolean onward(double[] a, double[] b, double[] c) {
		double ux = b[0] - a[0], uy = b[1] - a[1], vx = c[0] - b[0], vy = c[1] - b[1];
		return Math.abs(ux * vy - uy * vx) < 1e-9 && ux * vx + uy * vy > 0;
	}

	// ================================================================== searching

	/** What a search keeps for each place (or each place and the way it was come to), used again by the next */
	private static double[] best = new double[0];
	private static int[] came = new int[0], seen = new int[0];
	private static boolean[] done = new boolean[0];
	private static int search;
	private static final Heap QUEUE = new Heap();
	private static void begin(int size) {
		if (seen.length < size) { best = new double[size]; came = new int[size]; seen = new int[size]; done = new boolean[size]; search = 0; }
		if (++search == Integer.MAX_VALUE) { Arrays.fill(seen, 0); search = 1; }
		QUEUE.size = 0;
	}
	private static boolean offer(int s, double c, int from) {
		if (seen[s] == search) { if (done[s] || c >= best[s]) return false; }
		else { seen[s] = search; done[s] = false; }
		best[s] = c; came[s] = from;
		return true;
	}

	/** The places from one of the starts to the goal, or null: it cannot be reached (what the search came to is still there) */
	private int[] go(Room r, int[] from, double[] first, int starts, int goal, int ways, int many) {
		if (many >= MANY) {
			Distances map = r.map(goal, ways);
			int s = -1;
			double c = FAR;
			for (int q = 0; q < starts; q++) if (map.to(from[q]) && first[q] + map.far[from[q]] < c) { c = first[q] + map.far[from[q]]; s = from[q]; }
			if (s >= 0) return map.down(s);
		}
		return ways == 4 ? turns(r, from, first, starts, goal) : search(r, from, first, starts, goal, ways == 8 ? turn : 0);
	}

	/** A*: eight ways. A turn costs next to nothing, but of two ways as long the one with fewer is taken (nearly always) */
	private int[] search(Room r, int[] from, double[] first, int starts, int goal, double turn) {
		int gi = goal % cols, gj = goal / cols;
		begin(cols * rows);
		for (int q = 0; q < starts; q++) if (offer(from[q], first[q], -1)) QUEUE.push(from[q], first[q] + estimate(from[q] % cols, from[q] / cols, gi, gj));
		while (QUEUE.size > 0) {
			int k = QUEUE.pop();
			if (done[k]) continue;
			done[k] = true;
			looked++;
			if (k == goal) return trail(r, goal, 8);
			int i = k % cols, j = k / cols, was = came[k];
			for (int d = 0; d < 8; d++) {
				if (!r.step(k, i, j, d)) continue;
				int to = k + DJ[d] * cols + DI[d];
				double c = best[k] + r.length(d) * r.open[to];
				if (turn > 0 && was >= 0 && k - was != to - k) c += turn;
				if (offer(to, c, k)) QUEUE.push(to, c + estimate(i + DI[d], j + DJ[d], gi, gj));
			}
		}
		return null;
	}
	private double estimate(int i, int j, int gi, int gj) {
		int dx = Math.abs(i - gi), dy = Math.abs(j - gj), both = Math.min(dx, dy);
		return (both * between + (dx - both) * across + (dy - both) * down) * least;
	}

	/** A*: four ways, of the ways as long the one with the fewest turns - each place once for each way it is come to */
	private int[] turns(Room r, int[] from, double[] first, int starts, int goal) {
		int gi = goal % cols, gj = goal / cols;
		begin(cols * rows * 4);
		for (int q = 0; q < starts; q++) for (int d = 0; d < 4; d++) {
			int s = from[q] * 4 + d;
			if (offer(s, first[q], -1)) QUEUE.push(s, first[q] + estimate4(from[q] % cols, from[q] / cols, d, gi, gj));
		}
		while (QUEUE.size > 0) {
			int s = QUEUE.pop();
			if (done[s]) continue;
			done[s] = true;
			looked++;
			int k = s >> 2, i = k % cols, j = k / cols;
			if (k == goal) { came4 = s; return trail(r, goal, 4); }
			for (int d = 0; d < 4; d++) {
				if (!r.step(k, i, j, d)) continue;
				int to = k + DJ[d] * cols + DI[d];
				double c = best[s] + r.length(d) * r.open[to] + (d == (s & 3) ? 0 : turn);
				if (offer(to * 4 + d, c, s)) QUEUE.push(to * 4 + d, c + estimate4(i + DI[d], j + DJ[d], d, gi, gj));
			}
		}
		return null;
	}
	/** the way the four-way search came to its goal */
	private static int came4;
	private double estimate4(int i, int j, int d, int gi, int gj) {
		int dx = gi - i, dy = gj - j;
		// (the turns it needs at least: so an open floor is not searched all over for ways as long)
		int turns = dx == 0 && dy == 0 ? 0 : DI[d] * dx > 0 || DJ[d] * dy > 0 ? (dx != 0 && dy != 0 ? 1 : 0) : DI[d] * dx < 0 || DJ[d] * dy < 0 ? 2 : 1;
		return (Math.abs(dx) * across + Math.abs(dy) * down) * least + turns * turn;
	}

	/** The places the last search came through to one */
	private int[] trail(Room r, int end, int ways) {
		int s = end;
		if (ways == 4) {
			s = came4;
			if (s >> 2 != end || seen[s] != search || !done[s]) {
				s = -1;
				for (int d = 0; d < 4; d++) if (seen[end * 4 + d] == search && done[end * 4 + d] && (s < 0 || best[end * 4 + d] < best[s])) s = end * 4 + d;
			}
		}
		int count = 0;
		for (int q = s; q >= 0; q = came[q]) count++;
		int[] out = new int[count];
		for (int q = s; q >= 0; q = came[q]) out[--count] = ways == 4 ? q >> 2 : q;
		return out;
	}
	/** Of the places the last search came to, the one nearest to a point */
	private int nearestDone(Room r, double x, double y, int ways) {
		int out = -1, per = ways == 4 ? 4 : 1;
		double bestD = FAR;
		for (int s = 0; s < cols * rows * per; s++) {
			if (seen[s] != search || !done[s]) continue;
			int k = s / per;
			double dx = r.x(k) - x, dy = r.y(k) - y, d = dx * dx + dy * dy;
			if (d < bestD) { bestD = d; out = k; }
		}
		return out;
	}

	/** How far every place is from one, spread from it only as far as it was asked for (§7.3) */
	private final class Distances {
		final Room r;
		final int dirs;
		final double[] far;
		private final boolean[] known;
		private final Heap queue = new Heap();
		Distances(Room r, int goal, int dirs) {
			this.r = r; this.dirs = dirs;
			far = new double[cols * rows];
			known = new boolean[cols * rows];
			Arrays.fill(far, FAR);
			far[goal] = 0;
			queue.push(goal, 0);
		}
		/** Whether one can come from a place; its distance is known then */
		boolean to(int place) {
			while (!known[place] && queue.size > 0) {
				int k = queue.pop();
				if (known[k]) continue;
				known[k] = true;
				looked++;
				int i = k % cols, j = k / cols;
				for (int d = 0; d < dirs; d++) {
					int a = i + DI[d], b = j + DJ[d];
					if (a < 0 || b < 0 || a >= cols || b >= rows) continue;
					int from = b * cols + a;
					if (known[from] || r.open[from] == 0 || !r.step(from, a, b, back(d))) continue;
					double c = far[k] + r.length(d) * r.open[k];
					if (c < far[from]) { far[from] = c; queue.push(from, c); }
				}
			}
			return known[place];
		}
		/** The places from one down to the goal, straight on where that is as short */
		int[] down(int place) {
			int[] out = new int[64];
			int size = 0, k = place, last = -1;
			out[size++] = k;
			while (far[k] > 0) {
				int i = k % cols, j = k / cols, take = -1;
				double least = FAR;
				for (int q = -1; q < dirs; q++) {
					int d = q < 0 ? last : q;
					if (d < 0 || q == last && q >= 0 || !r.step(k, i, j, d)) continue;
					int to = k + DJ[d] * cols + DI[d];
					if (!known[to]) continue;
					double c = far[to] + r.length(d) * r.open[to];
					if (c < least - 1e-7) { least = c; take = d; }
				}
				k += DJ[take] * cols + DI[take];
				last = take;
				if (size == out.length) out = Arrays.copyOf(out, size * 2);
				out[size++] = k;
			}
			return Arrays.copyOf(out, size);
		}
	}

	/** The queue: the least first; equals in the order this makes of them, the same every time */
	private static final class Heap {
		int[] item = new int[256];
		double[] pri = new double[256];
		int size;
		void push(int c, double p) {
			if (size == item.length) { item = Arrays.copyOf(item, size * 2); pri = Arrays.copyOf(pri, size * 2); }
			int i = size++;
			while (i > 0) { int up = (i - 1) / 2; if (pri[up] <= p) break; item[i] = item[up]; pri[i] = pri[up]; i = up; }
			item[i] = c; pri[i] = p;
		}
		int pop() {
			int top = item[0], c = item[--size];
			double p = pri[size];
			int i = 0;
			while (true) {
				int l = 2 * i + 1;
				if (l >= size) break;
				int m = l + 1 < size && pri[l + 1] < pri[l] ? l + 1 : l;
				if (pri[m] >= p) break;
				item[i] = item[m]; pri[i] = pri[m]; i = m;
			}
			item[i] = c; pri[i] = p;
			return top;
		}
	}

	// ================================================================== a point to stand on (walkPoint2D)

	/** Where a box w x h big stands nearest to a point, or null: nowhere */
	double[] stand(double w, double h, double x, double y) {
		if (stands(x, y, w / 2, h / 2)) return new double[] {x, y};
		Room r = room(w, h);
		int k = r.nearest(x, y, 0);
		return k < 0 ? null : beside(r, k, x, y, w / 2, h / 2);
	}

	// ================================================================== a board written as text (cellPath, cellReach: §3.5)

	/** A map of characters, a line a row: the characters of walls closed, and what is missing at the end of a short line */
	static PathGrid2D board(String map, String walls) {
		String[] lines = map.split("\r\n|\r|\n", -1);
		int rows = lines.length, cols = 0;
		while (rows > 0 && lines[rows - 1].isEmpty()) rows--;
		for (int j = 0; j < rows; j++) cols = Math.max(cols, lines[j].codePointCount(0, lines[j].length()));
		if ((long) cols * rows > MAX_CELLS) return null;
		float[] cost = new float[cols * rows];
		for (int j = 0; j < rows; j++) {
			String s = lines[j];
			for (int p = 0, i = 0; p < s.length(); i++) {
				int c = s.codePointAt(p);
				cost[j * cols + i] = walls.indexOf(c) >= 0 ? 0 : 1;
				p += Character.charCount(c);
			}
		}
		// (a step between the sides counts as one step too; of the ways with as many steps the one with fewer of them. In whole
		// numbers: ways as long are exactly as long, wherever they are added up - in Godot and in OpenXTalk (WalkExport) too)
		return new PathGrid2D(cols, rows, 1e8, 1e8, 1.00001e8, 1, cost, null);
	}
	private boolean inside(int c, int r) { return c >= 0 && r >= 0 && c < cols && r < rows; }

	/** The cells from c, r to c2, r2 with the fewest steps, a line each; empty: there is no way */
	String cellPath(int c, int r, int c2, int r2, int ways) {
		if (!inside(c, r) || !inside(c2, r2)) return "";
		int from = r * cols + c, goal = r2 * cols + c2;
		if (from == goal) return c + "," + r;
		Room room = room(1, 1);
		if (room.open[goal] == 0) return "";
		int[] start = {from};
		int[] cells = ways == 4 ? turns(room, start, new double[1], 1, goal) : search(room, start, new double[1], 1, goal, turn);
		if (cells == null) return "";
		StringBuilder b = new StringBuilder();
		for (int k : cells) { if (b.length() > 0) b.append('\n'); b.append(k % cols).append(',').append(k / cols); }
		return b.toString();
	}
	/** The cells within so many steps, a line each with its steps, the near ones first (where it stands: 0) */
	String cellReach(int c, int r, int steps, int ways) {
		if (!inside(c, r)) return "";
		Room room = room(1, 1);
		StringBuilder b = new StringBuilder();
		boolean[] there = new boolean[cols * rows];
		int[] now = {r * cols + c};
		there[now[0]] = true;
		for (int n = 0; now.length > 0 && n <= steps; n++) {
			Arrays.sort(now);
			int[] next = new int[Math.max(8, now.length * 2)];
			int size = 0;
			for (int k : now) {
				if (b.length() > 0) b.append('\n');
				b.append(k % cols).append(',').append(k / cols).append(',').append(n);
				for (int d = 0; d < ways; d++) {
					if (!room.step(k, k % cols, k / cols, d)) continue;
					int to = k + DJ[d] * cols + DI[d];
					if (there[to]) continue;
					there[to] = true;
					if (size == next.length) next = Arrays.copyOf(next, size * 2);
					next[size++] = to;
				}
			}
			now = Arrays.copyOf(next, size);
		}
		return b.toString();
	}
}
