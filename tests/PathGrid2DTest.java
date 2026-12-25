import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * The 2D way finding's arithmetic (PathGrid2D, PATHFINDING-2D-SPEC-ja.md §4, §7, §10), without a stack: on many random grids
 * (walls, dear cells, platforms, cells that are not square) and boxes a way never touches a closed cell nor comes down onto a
 * platform, is as long as a plain search says (walkWays 4 also with as few turns), is never longer than the cells' way when
 * pulled straight, and goes to the nearest place there is when the goal cannot be reached; a map of distances gives ways as
 * long; a wide box in a corridor as wide; corners are not cut; the same grid gives the same way; cellPath and cellReach.
 * -Dpathgrid.bench=true: how long it takes (64 x 64 to 2048 x 2048).
 */
public class PathGrid2DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static final double FAR = Double.MAX_VALUE;

	public static void main(String[] args) {
		if (Boolean.getBoolean("pathgrid.bench")) { bench(); return; }
		random();
		corridors();
		corners();
		platforms();
		costs();
		walls();
		boards();
		System.out.println("PathGrid2DTest: OK");
	}

	// ------------------------------------------------------------------ a plain search to compare with

	private static final int[] DI = {1, 0, -1, 0, 1, -1, -1, 1}, DJ = {0, 1, 0, -1, 1, 1, -1, -1};
	/** What a step of an n x m box from i, j costs, FAR: not allowed */
	private static double step(PathGrid2D g, int n, int m, int i, int j, int d) {
		int a = i + DI[d], b = j + DJ[d];
		double c = under(g, n, m, a, b);
		if (c == 0) return FAR;
		if (d >= 4 && (under(g, n, m, a, j) == 0 || under(g, n, m, i, b) == 0)) return FAR;
		if (DJ[d] > 0 && g.edge != null) for (int q = Math.min(i, a); q < Math.max(i, a) + n; q++) if (g.edge[(j + m) * g.cols + q]) return FAR;
		return c * Math.sqrt(DI[d] * DI[d] * g.cw * g.cw + DJ[d] * DJ[d] * g.ch * g.ch);
	}
	private static double under(PathGrid2D g, int n, int m, int i, int j) {
		if (i < 0 || j < 0 || i + n > g.cols || j + m > g.rows) return 0;
		double c = 0;
		for (int b = 0; b < m; b++) for (int a = 0; a < n; a++) { float v = g.cost[(j + b) * g.cols + i + a]; if (v == 0) return 0; c = Math.max(c, v); }
		return c;
	}
	/** The cost from one place to every other, over and over until nothing gets less; turns: {cost, turns} by the way come to */
	private static double[] plain(PathGrid2D g, int n, int m, int start, int dirs) {
		double[] best = new double[g.cols * g.rows];
		Arrays.fill(best, FAR);
		best[start] = 0;
		for (boolean more = true; more; ) {
			more = false;
			for (int k = 0; k < best.length; k++) {
				if (best[k] == FAR) continue;
				for (int d = 0; d < dirs; d++) {
					double c = step(g, n, m, k % g.cols, k / g.cols, d);
					if (c == FAR) continue;
					int to = k + DJ[d] * g.cols + DI[d];
					if (best[k] + c < best[to] - 1e-9) { best[to] = best[k] + c; more = true; }
				}
			}
		}
		return best;
	}
	private static int fewestTurns(PathGrid2D g, int n, int m, int start, int goal) {
		int N = g.cols * g.rows;
		double[] best = new double[N * 4];
		int[] turns = new int[N * 4];
		Arrays.fill(best, FAR);
		for (int d = 0; d < 4; d++) best[start * 4 + d] = 0;
		for (boolean more = true; more; ) {
			more = false;
			for (int s = 0; s < N * 4; s++) {
				if (best[s] == FAR) continue;
				int k = s / 4;
				for (int d = 0; d < 4; d++) {
					double c = step(g, n, m, k % g.cols, k / g.cols, d);
					if (c == FAR) continue;
					int to = (k + DJ[d] * g.cols + DI[d]) * 4 + d, t = turns[s] + (d == s % 4 ? 0 : 1);
					if (best[s] + c < best[to] - 1e-9 || best[s] + c < best[to] + 1e-9 && t < turns[to]) { best[to] = Math.min(best[to], best[s] + c); turns[to] = t; more = true; }
				}
			}
		}
		int out = Integer.MAX_VALUE;
		double least = FAR;
		for (int d = 0; d < 4; d++) least = Math.min(least, best[goal * 4 + d]);
		for (int d = 0; d < 4; d++) if (best[goal * 4 + d] < least + 1e-9) out = Math.min(out, turns[goal * 4 + d]);
		return out;
	}

	private static int turnsOf(PathGrid2D.Way w) {
		int t = 0;
		for (int q = 2; q < w.points.size(); q++) {
			double[] a = w.points.get(q - 2), b = w.points.get(q - 1), c = w.points.get(q);
			if (Math.abs((b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0])) > 1e-9) t++;
		}
		return t;
	}
	private static double length(PathGrid2D.Way w) {
		double l = 0;
		for (int q = 1; q < w.points.size(); q++) l += Math.hypot(w.points.get(q)[0] - w.points.get(q - 1)[0], w.points.get(q)[1] - w.points.get(q - 1)[1]);
		return l;
	}
	/** The box taken along the way in little steps: into no closed cell, down onto no platform */
	private static void clear(PathGrid2D g, PathGrid2D.Way w, double bw, double bh, int from, String what) {
		for (int q = 1 + from; q < w.points.size(); q++) {
			double[] a = w.points.get(q - 1), b = w.points.get(q);
			int parts = (int) Math.ceil(Math.hypot(a[0] - b[0], a[1] - b[1]) / 0.5) + 1;
			double feet = Double.NaN;
			int l0 = 0, l1 = -1; // (the columns it was over a step before: from the side it may go into a platform's cell)
			for (int p = 0; p <= parts; p++) {
				double x = a[0] + (b[0] - a[0]) * p / parts, y = a[1] + (b[1] - a[1]) * p / parts;
				int c0 = (int) Math.floor((x - bw / 2 + 0.02) / g.cw), c1 = (int) Math.floor((x + bw / 2 - 0.02) / g.cw);
				int r0 = (int) Math.floor((y - bh / 2 + 0.02) / g.ch), r1 = (int) Math.floor((y + bh / 2 - 0.02) / g.ch);
				check(c0 >= 0 && r0 >= 0 && c1 < g.cols && r1 < g.rows, what + ": left the grid at " + x + "," + y);
				for (int r = r0; r <= r1; r++) for (int c = c0; c <= c1; c++) {
					check(g.cost[r * g.cols + c] != 0, what + ": through the closed cell " + c + "," + r + " at " + x + "," + y);
					if (g.edge != null && g.edge[r * g.cols + c] && c >= l0 && c <= l1)
						check(!(feet <= r * g.ch && y + bh / 2 - 0.02 > r * g.ch + 0.02), what + ": down through the platform " + c + "," + r);
				}
				feet = y + bh / 2 - 0.02; l0 = c0; l1 = c1;
			}
		}
	}

	private static void random() {
		Random r = new Random(20261219);
		int ways = 0, unreached = 0, turned = 0, mapped = 0;
		double pulled = 0, cells = 0;
		for (int it = 0; it < 5000; it++) {
			int W = 6 + r.nextInt(18), H = 6 + r.nextInt(18);
			double cw = it % 5 == 0 ? 12 : 16, ch = it % 5 == 0 ? 20 : 16, density = r.nextDouble() * 0.4;
			float[] cost = new float[W * H];
			float[] dear = it % 3 == 0 ? new float[] {1, 3, 0.5f} : it % 3 == 1 ? new float[] {1, 4} : new float[] {1};
			for (int i = 0; i < cost.length; i++) cost[i] = r.nextDouble() < density ? 0 : r.nextInt(4) > 0 ? 1 : dear[r.nextInt(dear.length)];
			boolean[] edge = null;
			if (it % 4 == 0) { edge = new boolean[W * H]; for (int i = 0; i < edge.length; i++) edge[i] = cost[i] != 0 && r.nextDouble() < 0.08; }
			PathGrid2D g = new PathGrid2D(W, H, cw, ch, cost, edge);
			double bw = it % 3 == 0 ? cw : 4 + r.nextDouble() * 40, bh = it % 3 == 0 ? ch : 4 + r.nextDouble() * 40;
			PathGrid2D.Room room = g.room(bw, bh);
			int n = room.n, m = room.m;
			if (n > W || m > H) continue;
			int s = -1, t = -1;
			for (int q = 0; q < 80 && t < 0; q++) { int k = r.nextInt(W * H); if (room.open[k] != 0) { if (s < 0) s = k; else if (k != s) t = k; } }
			if (t < 0) continue;
			for (int k = 0; k < cost.length; k++) check(room.open[k] == (float) under(g, n, m, k % W, k / W), "the open places of a box of " + n + " x " + m);
			String what = "grid " + it + " (" + W + " x " + H + ", box " + bw + " x " + bh + ")";
			for (int dirs : new int[] {8, 4}) {
				double[] far = plain(g, n, m, s, dirs);
				PathGrid2D.Way way = g.way(bw, bh, room.x(s), room.y(s), room.x(t), room.y(t), dirs, 0);
				clear(g, way, bw, bh, 0, what + " ways " + dirs);
				ways++;
				int end = way.places.get(way.places.size() - 1);
				check(way.reached == (far[t] != FAR), what + " ways " + dirs + ": reached " + way.reached);
				if (way.reached) {
					check(end == t, what + ": does not end at the goal");
					check(Math.abs(way.cost - far[t]) < 1e-6, what + " ways " + dirs + ": costs " + way.cost + ", can be " + far[t]);
					if (dirs == 4) { int few = fewestTurns(g, n, m, s, t); check(turnsOf(way) == few, what + ": " + turnsOf(way) + " turns, can be " + few); turned++; }
					PathGrid2D.Way many = g.way(bw, bh, room.x(s), room.y(s), room.x(t), room.y(t), dirs, PathGrid2D.MANY);
					clear(g, many, bw, bh, 0, what + " by the map");
					check(many.reached && Math.abs(many.cost - far[t]) < 1e-6, what + " ways " + dirs + " by the map: costs " + many.cost + ", can be " + far[t]);
					mapped++;
				} else {
					unreached++;
					double least = FAR;
					for (int k = 0; k < far.length; k++) if (far[k] != FAR) least = Math.min(least, Math.hypot(room.x(k) - room.x(t), room.y(k) - room.y(t)));
					double got = Math.hypot(room.x(end) - room.x(t), room.y(end) - room.y(t));
					// (with one-way edges the place the search is sent to may be behind one: then the nearest it came to, all the same)
					check(Math.abs(got - least) < 1e-6, what + " ways " + dirs + ": ends " + got + " from the goal, can be " + least);
				}
				PathGrid2D.Way again = new PathGrid2D(W, H, cw, ch, cost, edge).way(bw, bh, room.x(s), room.y(s), room.x(t), room.y(t), dirs, 0);
				check(again.places.equals(way.places), what + ": another way the second time");
			}
			// free: from anywhere the box stands to any point
			double[] far = plain(g, n, m, s, 8);
			PathGrid2D.Way free = g.way(bw, bh, room.x(s), room.y(s), room.x(t), room.y(t), 0, 0);
			clear(g, free, bw, bh, 0, what + " free");
			check(free.reached == (far[t] != FAR), what + " free: reached " + free.reached);
			if (free.reached) {
				check(free.cost <= far[t] + 1e-6, what + " free: costs " + free.cost + ", the cells' way " + far[t]);
				double[] end = free.points.get(free.points.size() - 1);
				check(end[0] == room.x(t) && end[1] == room.y(t), what + " free: ends at " + end[0] + "," + end[1]);
				if (dear.length == 1) { pulled += length(free); cells += far[t]; }
			}
			double sx = r.nextDouble() * W * cw, sy = r.nextDouble() * H * ch, gx = r.nextDouble() * W * cw, gy = r.nextDouble() * H * ch;
			double[] at = g.stand(bw, bh, sx, sy), to = g.stand(bw, bh, gx, gy);
			check(at != null && to != null, what + ": nowhere to stand");
			for (int dirs : new int[] {0, 8, 4}) {
				PathGrid2D.Way any = g.way(bw, bh, at[0], at[1], gx, gy, dirs, 0);
				clear(g, any, bw, bh, 0, what + " ways " + dirs + " from " + at[0] + "," + at[1] + " to " + gx + "," + gy);
				if (dirs == 0) {
					double[] last = any.points.get(any.points.size() - 1);
					if (any.reached && to[0] == gx && to[1] == gy) check(last[0] == gx && last[1] == gy, what + " free: not at the point itself");
				}
				if (dirs == 4) for (int q = 1; q < any.points.size(); q++) {
					double[] a = any.points.get(q - 1), b = any.points.get(q);
					check(Math.abs(a[0] - b[0]) < 1e-6 || Math.abs(a[1] - b[1]) < 1e-6, what + " ways 4: a step between across and down");
				}
			}
		}
		check(ways > 6000 && unreached > 300 && turned > 1500 && mapped > 3000, "too few to tell: " + ways + ", " + unreached + ", " + turned + ", " + mapped);
		check(pulled < cells * 0.99, "not pulled straight: " + pulled + " of " + cells);
		System.out.printf("%d ways by the cells, %d of them could not reach the goal, %d with four ways' turns, %d by a map; free ways %.1f%% shorter%n", ways, unreached, turned, mapped, 100 * (1 - pulled / cells));
	}

	private static PathGrid2D grid(double cell, String... rows) {
		float[] c = new float[rows.length * rows[0].length()];
		boolean[] edge = new boolean[c.length];
		boolean any = false;
		for (int j = 0; j < rows.length; j++) for (int i = 0; i < rows[0].length(); i++) {
			char q = rows[j].charAt(i);
			c[j * rows[0].length() + i] = q == '#' ? 0 : q == '4' ? 4 : 1;
			if (q == '-') edge[j * rows[0].length() + i] = any = true;
		}
		return new PathGrid2D(rows[0].length(), rows.length, cell, cell, c, any ? edge : null);
	}
	private static String text(PathGrid2D.Way w) {
		StringBuilder b = new StringBuilder();
		for (double[] p : w.points) b.append(b.length() == 0 ? "" : " ").append(Math.round(p[0] * 100) / 100.0).append(',').append(Math.round(p[1] * 100) / 100.0);
		return b.toString();
	}

	/** A box as wide as the corridor goes through it, between its cells; one a little wider does not */
	private static void corridors() {
		PathGrid2D g = grid(16, "########", "#......#", "#......#", "########");
		for (int ways : new int[] {0, 4, 8}) {
			PathGrid2D.Way w = g.way(32, 32, 32, 32, 96, 32, ways, 0);
			check(w.reached && w.points.get(w.points.size() - 1)[0] == 96, "a 32 wide box in a corridor of 32, ways " + ways + ": " + text(w));
			clear(g, w, 32, 32, 0, "corridor");
		}
		check(text(g.way(20, 20, 30, 30, 96, 34, 0, 0)).equals("30.0,30.0 96.0,34.0"), "a 20 wide box straight: " + text(g.way(20, 20, 30, 30, 96, 34, 0, 0)));
		PathGrid2D.Way wide = g.way(33, 33, 32, 32, 96, 32, 0, 0);
		check(!wide.reached && wide.points.size() == 1, "a 33 wide box has nowhere to stand in it: " + text(wide));
		PathGrid2D narrow = grid(16, "#######", "#..#..#", "#..#..#", "#.....#", "#######");
		check(!narrow.way(20, 20, 32, 32, 80, 32, 0, 0).reached, "a 20 wide box through a gap of 16");
		check(narrow.way(16, 16, 24, 24, 72, 24, 0, 0).reached, "a 16 wide box through a gap of 16");
	}
	/** No corner is cut, whichever way; where a straight way passes a corner it passes by the box's size */
	private static void corners() {
		PathGrid2D g = grid(16, "...", ".#.", "...");
		PathGrid2D.Way w = g.way(16, 16, 8, 24, 24, 8, 8, 0);
		check(text(w).equals("8.0,24.0 8.0,8.0 24.0,8.0"), "round a corner, 8 ways: " + text(w));
		w = g.way(16, 16, 8, 24, 24, 8, 0, 0);
		check(text(w).equals("8.0,24.0 8.0,8.0 24.0,8.0"), "round a corner, free: " + text(w));
		w = g.way(4, 4, 8, 24, 24, 8, 0, 0); // (a small one nearer to it, but not through it)
		clear(g, w, 4, 4, 0, "a small box round a corner");
		PathGrid2D open = grid(16, "......", "......", "......", "......");
		check(text(open.way(16, 16, 8, 8, 88, 40, 0, 0)).equals("8.0,8.0 88.0,40.0"), "over an open floor: straight");
		check(open.way(16, 16, 8, 8, 88, 56, 4, 0).points.size() == 9 && turnsOf(open.way(16, 16, 8, 8, 88, 56, 4, 0)) == 1, "four ways over an open floor: one turn");
		check(turnsOf(open.way(16, 16, 8, 8, 88, 40, 8, 0)) == 1, "eight ways over an open floor: one turn, " + text(open.way(16, 16, 8, 8, 88, 40, 8, 0)));
		// off the centres: to the centre of a cell first, across and down with four ways
		w = open.way(10, 10, 11, 13, 88, 8, 4, 0);
		check(w.points.get(0)[0] == 11 && w.points.get(0)[1] == 13 && w.reached, "from off the centre, four ways: " + text(w));
		// from between two cells it goes on, not back to the one it came from
		w = open.way(16, 16, 20, 8, 88, 8, 4, 0);
		check(text(w).startsWith("20.0,8.0 24.0,8.0 40.0,8.0"), "from between two cells: " + text(w));
	}
	/** A platform: up through it, not down; along it as any floor */
	private static void platforms() {
		PathGrid2D g = grid(16, "....", "....", "----", "....", "....");
		for (int ways : new int[] {0, 8, 4}) {
			check(g.way(16, 16, 8, 56, 8, 24, ways, 0).reached, "up through a platform, ways " + ways);
			PathGrid2D.Way down = g.way(16, 16, 8, 24, 40, 72, ways, 0);
			check(!down.reached, "down through a platform, ways " + ways);
			double[] end = down.points.get(down.points.size() - 1);
			check(Math.abs(end[1] - 24) < 1e-6 && Math.abs(end[0] - 40) < 1e-6, "above the platform, as near as it gets: " + text(down));
			check(g.way(16, 16, 8, 40, 56, 40, ways, 0).reached, "along a platform, ways " + ways);
		}
		PathGrid2D gap = grid(16, "....", "....", "---.", "....", "....");
		PathGrid2D.Way w = gap.way(16, 16, 8, 24, 8, 56, 0, 0);
		check(w.reached, "round a platform's end");
		clear(gap, w, 16, 16, 0, "round a platform");
	}
	/** A dear cell is gone round when that is shorter by its cost, and gone through when it is not; none is walked to save nothing */
	private static void costs() {
		PathGrid2D g = grid(16, ".......", "..444..", "..444..", "..444..", ".......");
		for (int ways : new int[] {0, 8, 4}) {
			PathGrid2D.Way w = g.way(16, 16, 8, 40, 104, 40, ways, 0);
			for (int q = 0; q < w.points.size(); q++) check(g.cost[(int) (w.points.get(q)[1] / 16) * 7 + (int) (w.points.get(q)[0] / 16)] == 1, "round the mud, ways " + ways + ": " + text(w));
		}
		PathGrid2D wide = grid(16, ".4.", ".4.", ".4.", ".4.", ".4.", ".4.", ".4.", "...");
		PathGrid2D.Way w = wide.way(16, 16, 8, 8, 40, 8, 0, 0);
		check(text(w).equals("8.0,8.0 40.0,8.0") && w.cost > 32, "through a little mud: " + text(w));
		float[] road = new float[7 * 5];
		Arrays.fill(road, 1);
		for (int i = 0; i < 7; i++) road[4 * 7 + i] = 0.05f; // (85.6 by it, 96 straight)
		PathGrid2D r = new PathGrid2D(7, 5, 16, 16, road, null);
		w = r.way(16, 16, 8, 24, 104, 24, 4, 0);
		check(w.points.stream().anyMatch(p -> p[1] == 72), "down to a road that costs less: " + text(w));
	}
	/** A point in a wall or at one; a start in a wall or off the grid; nowhere to stand */
	private static void walls() {
		PathGrid2D g = grid(16, "#####", "#...#", "#...#", "#...#", "#####");
		PathGrid2D.Way w = g.way(12, 12, 24, 24, 62, 40, 0, 0);
		check(w.reached && text(w).endsWith("58.0,40.0"), "a point on the floor but at the wall: beside it, " + text(w));
		w = g.way(12, 12, 24, 24, 70, 40, 0, 0);
		check(!w.reached && text(w).endsWith("58.0,40.0"), "a point in the wall: as near as it gets, " + text(w));
		w = g.way(12, 12, -50, 24, 56, 24, 0, 0);
		check(w.reached && w.points.get(1)[0] > 16, "from off the grid: straight in, " + text(w));
		w = g.way(12, 12, 24, 24, 24, 24, 0, 0);
		check(w.reached && w.points.size() == 1, "where it is: " + text(w));
		check(grid(16, "##", "##").stand(8, 8, 4, 4) == null, "nowhere to stand");
		check(Arrays.equals(g.stand(12, 12, 3, 40), new double[] {22, 40}), "the point nearest to a wall's");
		check(Arrays.equals(g.stand(12, 12, 33, 41), new double[] {33, 41}), "a point that is free is itself");
	}

	/** cellPath and cellReach: boards written as text */
	private static void boards() {
		String map = "......\n.####.\n.#..#.\n.#.##.\n......";
		PathGrid2D b = PathGrid2D.board(map, "#");
		check(b.cellPath(0, 0, 3, 2, 4).isEmpty() == false, "a way in");
		check(b.cellPath(0, 0, 5, 0, 4).equals("0,0\n1,0\n2,0\n3,0\n4,0\n5,0"), "straight along");
		check(b.cellPath(0, 0, 2, 1, 4).isEmpty() && b.cellPath(0, 0, 9, 9, 4).isEmpty() && b.cellPath(-1, 0, 2, 0, 4).isEmpty(), "to a wall, off the board");
		check(b.cellPath(0, 0, 0, 0, 4).equals("0,0"), "where it is");
		check(PathGrid2D.board("#..", "#").cellPath(0, 0, 2, 0, 4).equals("0,0\n1,0\n2,0"), "from a closed cell (its own piece on it)");
		check(PathGrid2D.board("..\r\n.", "#").cellPath(0, 0, 1, 1, 8).isEmpty(), "short lines: what is missing is closed");
		check(PathGrid2D.board("あ壁い\nうえお\n", "壁").cellPath(0, 0, 2, 0, 4).equals("0,0\n0,1\n1,1\n2,1\n2,0"), "characters of any language");
		check(PathGrid2D.board("...\n...\n...", "#").cellReach(1, 1, 1, 4).equals("1,1,0\n1,0,1\n0,1,1\n2,1,1\n1,2,1"), "a step round");
		check(PathGrid2D.board("...\n...\n...", "#").cellReach(1, 1, 1, 8).split("\n").length == 9, "eight round");
		check(PathGrid2D.board(".#.\n#..\n...", "#").cellReach(1, 1, 1, 8).equals("1,1,0\n2,1,1\n1,2,1\n2,2,1"), "no corner cut");
		// as the plain search with one for every step: as long, and as far
		Random r = new Random(5);
		for (int it = 0; it < 1500; it++) {
			int W = 4 + r.nextInt(14), H = 4 + r.nextInt(14);
			StringBuilder t = new StringBuilder();
			for (int j = 0; j < H; j++) { for (int i = 0; i < W; i++) t.append(r.nextInt(100) < 28 ? '#' : '.'); t.append('\n'); }
			PathGrid2D g = PathGrid2D.board(t.toString(), "#");
			int s = r.nextInt(W * H), e = r.nextInt(W * H);
			if (g.cost[s] == 0 || g.cost[e] == 0) continue;
			for (int ways : new int[] {4, 8}) {
				int[] steps = new int[W * H];
				Arrays.fill(steps, -1);
				steps[s] = 0;
				List<Integer> queue = new ArrayList<>(List.of(s));
				for (int q = 0; q < queue.size(); q++) for (int d = 0; d < ways; d++) {
					int k = queue.get(q);
					if (step(g, 1, 1, k % W, k / W, d) == FAR) continue;
					int to = k + DJ[d] * W + DI[d];
					if (steps[to] < 0) { steps[to] = steps[k] + 1; queue.add(to); }
				}
				String way = g.cellPath(s % W, s / W, e % W, e / W, ways);
				check(way.isEmpty() ? steps[e] < 0 : way.split("\n").length - 1 == steps[e], "steps of cellPath, " + ways + " ways");
				String reach = g.cellReach(s % W, s / W, 5, ways);
				int within = 0;
				for (int k : steps) if (k >= 0 && k <= 5) within++;
				String[] lines = reach.split("\n");
				check(lines.length == within, "cells of cellReach, " + ways + " ways");
				for (String l : lines) { String[] p = l.split(","); check(steps[Integer.parseInt(p[1]) * W + Integer.parseInt(p[0])] == Integer.parseInt(p[2]), "steps of cellReach: " + l); }
			}
		}
	}

	// ------------------------------------------------------------------ how long

	/** Rooms of 16 cells with doors, things in them, some of them mud (as the trial of the spec, §7.3) */
	private static float[] rooms(int size, long seed) {
		Random r = new Random(seed);
		float[] c = new float[size * size];
		for (int j = 0; j < size; j++) for (int i = 0; i < size; i++) c[j * size + i] = i % 16 == 0 || j % 16 == 0 || i == size - 1 || j == size - 1 ? 0 : 1;
		for (int j = 0; j < size; j += 16) for (int i = 0; i < size; i += 16) {
			int a = i + 2 + r.nextInt(12), b = j + 2 + r.nextInt(12);
			for (int k = 0; k < 2; k++) { if (j > 0 && a + k < size - 1) c[j * size + a + k] = 1; if (i > 0 && b + k < size - 1) c[(b + k) * size + i] = 1; }
			for (int k = 0; k < 14; k++) { int x = i + 2 + r.nextInt(12), y = j + 2 + r.nextInt(12); if (x < size - 1 && y < size - 1) c[y * size + x] = r.nextDouble() < 0.3 ? 4 : 0; }
		}
		return c;
	}
	private static double ms(long from) { return (System.nanoTime() - from) / 1e6; }
	private static String times(double[] a) { Arrays.sort(a); return String.format("median %.3f ms, 99%% %.3f ms, worst %.3f ms", a[a.length / 2], a[(int) (a.length * 0.99)], a[a.length - 1]); }
	private static void bench() {
		for (int size : new int[] {64, 128, 256, 512, 1024, 2048}) {
			float[] cost = rooms(size, size);
			int N = size > 512 ? 60 : 300;
			Random r = new Random(5);
			List<double[]> ends = new ArrayList<>();
			while (ends.size() < N) { int a = r.nextInt(size * size), b = r.nextInt(size * size); if (cost[a] != 0 && cost[b] != 0) ends.add(new double[] {(a % size + .5) * 16, (a / size + .5) * 16, (b % size + .5) * 16, (b / size + .5) * 16}); }
			for (int ways : new int[] {0, 8, 4}) {
				double[] t = new double[N];
				long cells = 0;
				for (int round = 0; round < 3; round++) {
					PathGrid2D g = new PathGrid2D(size, size, 16, 16, cost, null);
					g.room(14, 14).region(1);
					cells = PathGrid2D.looked;
					for (int i = 0; i < N; i++) { double[] e = ends.get(i); long from = System.nanoTime(); g.way(14, 14, e[0], e[1], e[2], e[3], ways, 0); t[i] = ms(from); }
					cells = PathGrid2D.looked - cells;
				}
				System.out.printf("%d x %d, ways %d: %s (%d places looked at on average)%n", size, size, ways, times(t), cells / N);
			}
			double[] one = new double[9], first = new double[9];
			for (int round = 0; round < one.length; round++) {
				PathGrid2D g = new PathGrid2D(size, size, 16, 16, cost, null);
				long from = System.nanoTime();
				g.room(14, 14).region(1);
				first[round] = ms(from);
				from = System.nanoTime();
				for (int i = 0; i < 200; i++) { double[] e = ends.get(i % N); g.way(14, 14, e[0], e[1], ends.get(0)[2], ends.get(0)[3], 0, 200); }
				one[round] = ms(from);
			}
			System.out.printf("   200 to one place by a map: %s; a new grid's regions: %s%n", times(one), times(first));
		}
	}
}
