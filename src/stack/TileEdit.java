import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the tile editor does to a tile layer (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.5), apart from Swing so that tests run it
 * as the editor does: stamps (a block of tiles) put with the pen, a rectangle or a fill, the eraser, a selection copied, moved,
 * flipped and turned, and the terrains (autotile) that pick each cell's tile from its neighbours. Every change goes through a
 * {@link Change}, which keeps each cell's value before and after: one drag is one step to undo (AuthoringUndo.commitStep), and
 * only the cells it changed are kept.
 * <p>
 * A terrain's tiles are listed in the order of their neighbour masks: 16 tiles for the four sides (north 1, east 2, south 4,
 * west 8: tile k is the one whose same-terrain neighbours add up to k), 47 for the sides and the corners (north 1, north-east 2,
 * east 4, south-east 8, south 16, south-west 32, west 64, north-west 128; a corner counts only when both sides next to it are
 * the terrain, which leaves 47 masks, listed from the smallest). Outside the layer counts as the same terrain (the map's edge
 * draws no border).
 */
final class TileEdit {
	private TileEdit() {}

	// ================================================================== stamps

	/** A block of tile values (0: a stamp leaves that cell as it is) */
	static final class Stamp {
		final int w, h;
		final int[] tiles;
		Stamp(int w, int h, int[] tiles) { this.w = Math.max(1, w); this.h = Math.max(1, h); this.tiles = tiles; }
		static Stamp of(int v) { return new Stamp(1, 1, new int[]{v}); }
		int at(int c, int r) { return c < 0 || r < 0 || c >= w || r >= h ? 0 : tiles[r * w + c]; }
		boolean single() { return w == 1 && h == 1; }
		boolean isEmpty() { for (int v : tiles) if (v != 0) return false; return true; }
		/** mirrored left to right (each tile too) */
		Stamp flippedH() { int[] t = new int[tiles.length]; for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) t[r * w + (w - 1 - c)] = transform(at(c, r), H); return new Stamp(w, h, t); }
		/** mirrored top to bottom */
		Stamp flippedV() { int[] t = new int[tiles.length]; for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) t[(h - 1 - r) * w + c] = transform(at(c, r), V); return new Stamp(w, h, t); }
		/** turned a quarter clockwise */
		Stamp rotated() {
			int[] t = new int[tiles.length];
			for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) t[c * h + (h - 1 - r)] = transform(at(c, r), CW);
			return new Stamp(h, w, t);
		}
	}

	// ================================================================== flips as Tiled keeps them

	/** dest → source on the tile's own centred coordinates, (u, t) = (a x + b y, c x + d y) */
	private static final int[] H = {-1, 0, 0, 1}, V = {1, 0, 0, -1}, CW = {0, 1, -1, 0};
	private static int[] mul(int[] p, int[] q) { return new int[]{p[0] * q[0] + p[1] * q[2], p[0] * q[1] + p[1] * q[3], p[2] * q[0] + p[3] * q[2], p[2] * q[1] + p[3] * q[3]}; }
	/** The matrix of a value's flip bits: Tiled undoes them as vertical, horizontal, then the anti-diagonal (TileLayers.make) */
	private static int[] matrix(int v) {
		int[] m = {1, 0, 0, 1};
		if ((v & OTileLayer.FLIP_V) != 0) m = mul(m, V); // (the source is D(H(V(dest))): V is applied first)
		if ((v & OTileLayer.FLIP_H) != 0) m = mul(H, m);
		if ((v & OTileLayer.FLIP_D) != 0) m = mul(new int[]{0, 1, 1, 0}, m);
		return m;
	}
	private static final int[] FLAGS = {0, OTileLayer.FLIP_H, OTileLayer.FLIP_V, OTileLayer.FLIP_D, OTileLayer.FLIP_H | OTileLayer.FLIP_V,
		OTileLayer.FLIP_H | OTileLayer.FLIP_D, OTileLayer.FLIP_V | OTileLayer.FLIP_D, OTileLayer.FLIP_H | OTileLayer.FLIP_V | OTileLayer.FLIP_D};
	/** A tile value as it shows when its picture is turned or mirrored by m (empty stays empty) */
	static int transform(int v, int[] m) {
		if ((v & OTileLayer.TILE) == 0) return v;
		int[] want = mul(matrix(v), m);
		for (int f : FLAGS) if (java.util.Arrays.equals(matrix(f), want)) return (v & OTileLayer.TILE) | f;
		return v;
	}
	static int flippedH(int v) { return transform(v, H); }
	static int flippedV(int v) { return transform(v, V); }
	static int rotated(int v) { return transform(v, CW); }

	// ================================================================== a step

	/** The cells one stroke changed, each one's value before and after: the step to undo */
	static final class Change implements AuthoringUndo.Step {
		final OTileLayer layer;
		private final int cols, rows;
		/** cell index → {before, after} */
		final Map<Integer, int[]> cells = new LinkedHashMap<>();
		private int c0 = Integer.MAX_VALUE, r0 = Integer.MAX_VALUE, c1 = -1, r1 = -1;
		private int pc0 = Integer.MAX_VALUE, pr0 = Integer.MAX_VALUE, pc1 = -1, pr1 = -1;
		Change(OTileLayer layer) { this.layer = layer; cols = layer.cols; rows = layer.rows; }

		/** Sets a cell (outside the layer: nothing); whether it changed */
		boolean set(int c, int r, int v) {
			if (c < 0 || r < 0 || c >= cols || r >= rows || layer.cols != cols) return false;
			int i = r * cols + c;
			int old = layer.cells[i];
			if (old == v) return false;
			int[] e = cells.get(i);
			if (e == null) cells.put(i, new int[]{old, v}); else e[1] = v;
			layer.cells[i] = v;
			c0 = Math.min(c0, c); r0 = Math.min(r0, r); c1 = Math.max(c1, c); r1 = Math.max(r1, r);
			pc0 = Math.min(pc0, c); pr0 = Math.min(pr0, r); pc1 = Math.max(pc1, c); pr1 = Math.max(pr1, r);
			return true;
		}
		int cell(int c, int r) { return layer.cell(c, r); }
		/** The cells set since the last flush are drawn again (the owner marked changed) */
		void flush() {
			if (pc1 < 0) return;
			layer.changed(pc0, pr0, pc1, pr1);
			pc0 = pr0 = Integer.MAX_VALUE; pc1 = pr1 = -1;
		}
		/** Whether the stroke changed nothing in the end (painted and painted back) */
		boolean isEmpty() { cells.values().removeIf(e -> e[0] == e[1]); return cells.isEmpty(); }
		private void apply(boolean after) {
			if (layer.cols != cols || layer.rows != rows) return; // (the layer was made another size since: AuthoringUndo puts that back first)
			for (Map.Entry<Integer, int[]> e : cells.entrySet()) layer.cells[e.getKey()] = e.getValue()[after ? 1 : 0];
			if (c1 >= 0) layer.changed(c0, r0, c1, r1);
		}
		@Override public void undo() { apply(false); }
		@Override public void redo() { apply(true); }
		/** the rectangle it changed: c0, r0, c1, r1 (null: nothing) */
		int[] bounds() { return c1 < 0 ? null : new int[]{c0, r0, c1, r1}; }
	}

	// ================================================================== painting

	/** The stamp with its top left on the cell (its empty cells leave the layer as it is) */
	static void stamp(Change ch, Stamp s, int c, int r) {
		for (int y = 0; y < s.h; y++) for (int x = 0; x < s.w; x++) { int v = s.at(x, y); if (v != 0) ch.set(c + x, r + y, v); }
	}
	/** A rectangle of cells (corners in any order) filled with the stamp, repeated from its top left */
	static void rect(Change ch, Stamp s, int ca, int ra, int cb, int rb) {
		int c0 = Math.min(ca, cb), r0 = Math.min(ra, rb), c1 = Math.max(ca, cb), r1 = Math.max(ra, rb);
		c0 = Math.max(0, c0); r0 = Math.max(0, r0); c1 = Math.min(ch.layer.cols - 1, c1); r1 = Math.min(ch.layer.rows - 1, r1);
		for (int r = r0; r <= r1; r++) for (int c = c0; c <= c1; c++) {
			int v = s.at(Math.floorMod(c - Math.min(ca, cb), s.w), Math.floorMod(r - Math.min(ra, rb), s.h));
			if (v != 0) ch.set(c, r, v);
		}
	}
	/** Empties a rectangle of cells */
	static void erase(Change ch, int ca, int ra, int cb, int rb) {
		OTileset ts = ch.layer.tileset();
		int c0 = Math.min(ca, cb), r0 = Math.min(ra, rb), c1 = Math.max(ca, cb), r1 = Math.max(ra, rb);
		List<OTileset.Terrain> touched = new ArrayList<>();
		for (int r = r0; r <= r1; r++) for (int c = c0; c <= c1; c++) {
			int old = ch.cell(c, r);
			if (old == 0) continue;
			OTileset.Terrain t = ts == null ? null : ts.terrainOf(old & OTileLayer.TILE);
			if (t != null && !touched.contains(t)) touched.add(t);
			ch.set(c, r, 0);
		}
		// (a terrain's tiles round what was erased take their edges)
		for (OTileset.Terrain t : touched) fixTerrain(ch, t, c0 - 1, r0 - 1, c1 + 1, r1 + 1);
	}
	/** The cells joined to this one that have its tile (by their sides) filled with the stamp, repeated from this cell; how many */
	static int fill(Change ch, Stamp s, int c, int r) {
		OTileLayer l = ch.layer;
		if (c < 0 || r < 0 || c >= l.cols || r >= l.rows) return 0;
		int target = l.cell(c, r);
		if (s.single() && s.tiles[0] == target) return 0;
		boolean[] seen = new boolean[l.cols * l.rows];
		int[] queue = new int[64];
		int head = 0, tail = 0, n = 0;
		queue[tail++] = r * l.cols + c; seen[r * l.cols + c] = true;
		List<Integer> region = new ArrayList<>();
		while (head < tail) {
			int i = queue[head++];
			region.add(i);
			int x = i % l.cols, y = i / l.cols;
			int[][] next = {{x + 1, y}, {x - 1, y}, {x, y + 1}, {x, y - 1}};
			for (int[] p : next) {
				if (p[0] < 0 || p[1] < 0 || p[0] >= l.cols || p[1] >= l.rows) continue;
				int j = p[1] * l.cols + p[0];
				if (seen[j] || l.cells[j] != target) continue;
				seen[j] = true;
				if (tail == queue.length) {
					if (head > queue.length / 2) { System.arraycopy(queue, head, queue, 0, tail - head); tail -= head; head = 0; }
					else queue = java.util.Arrays.copyOf(queue, queue.length * 2);
				}
				queue[tail++] = j;
			}
		}
		for (int i : region) {
			int x = i % l.cols, y = i / l.cols;
			int v = s.at(Math.floorMod(x - c, s.w), Math.floorMod(y - r, s.h));
			if (v != 0 || s.single()) { if (ch.set(x, y, v)) n++; }
		}
		return n;
	}

	// ================================================================== a selection

	/** The cells of a rectangle as a stamp (outside the layer: empty) */
	static Stamp copy(OTileLayer l, int ca, int ra, int cb, int rb) {
		int c0 = Math.min(ca, cb), r0 = Math.min(ra, rb), w = Math.abs(cb - ca) + 1, h = Math.abs(rb - ra) + 1;
		int[] t = new int[w * h];
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) t[y * w + x] = l.cell(c0 + x, r0 + y);
		return new Stamp(w, h, t);
	}
	/** Moves a rectangle's cells by (dc, dr): they leave empty cells behind, and cover what is under them (their empty cells do not) */
	static void move(Change ch, int ca, int ra, int cb, int rb, int dc, int dr) {
		if (dc == 0 && dr == 0) return;
		Stamp s = copy(ch.layer, ca, ra, cb, rb);
		int c0 = Math.min(ca, cb), r0 = Math.min(ra, rb);
		for (int y = 0; y < s.h; y++) for (int x = 0; x < s.w; x++) ch.set(c0 + x, r0 + y, 0);
		stamp(ch, s, c0 + dc, r0 + dr);
	}
	/** A rectangle's cells mirrored (horizontal: true) or turned a quarter clockwise in place (turned: a square one only) */
	static void flip(Change ch, int ca, int ra, int cb, int rb, String how) {
		Stamp s = copy(ch.layer, ca, ra, cb, rb);
		Stamp t = how.equals("h") ? s.flippedH() : how.equals("v") ? s.flippedV() : s.rotated();
		int c0 = Math.min(ca, cb), r0 = Math.min(ra, rb);
		for (int y = 0; y < s.h; y++) for (int x = 0; x < s.w; x++) ch.set(c0 + x, r0 + y, 0);
		for (int y = 0; y < t.h; y++) for (int x = 0; x < t.w; x++) ch.set(c0 + x, r0 + y, t.at(x, y));
	}

	// ================================================================== terrains (autotile)

	static final int N = 1, NE = 2, E = 4, SE = 8, S = 16, SW = 32, W = 64, NW = 128;
	/** The 47 masks of the sides and the corners, from the smallest (a terrain of 47 lists its tiles in this order) */
	static final int[] MASKS47;
	static {
		List<Integer> m = new ArrayList<>();
		for (int i = 0; i < 256; i++) if (reduce(i) == i) m.add(i);
		MASKS47 = m.stream().mapToInt(Integer::intValue).toArray();
	}
	/** A corner counts only when both sides next to it are set */
	static int reduce(int m) {
		if ((m & N) == 0 || (m & E) == 0) m &= ~NE;
		if ((m & S) == 0 || (m & E) == 0) m &= ~SE;
		if ((m & S) == 0 || (m & W) == 0) m &= ~SW;
		if ((m & N) == 0 || (m & W) == 0) m &= ~NW;
		return m;
	}
	/** Where a mask's tile is in a terrain's list */
	static int index(OTileset.Terrain t, int mask) {
		if (t.kind() == 16) return (mask & N) | ((mask & E) != 0 ? 2 : 0) | ((mask & S) != 0 ? 4 : 0) | ((mask & W) != 0 ? 8 : 0);
		int r = reduce(mask);
		int i = java.util.Arrays.binarySearch(MASKS47, r);
		return i < 0 ? MASKS47.length - 1 : i;
	}
	private static boolean member(OTileLayer l, OTileset.Terrain t, int c, int r) {
		if (c < 0 || r < 0 || c >= l.cols || r >= l.rows) return true;
		return t.has(l.cell(c, r) & OTileLayer.TILE);
	}
	/** The mask of a cell's neighbours that are the terrain */
	static int mask(OTileLayer l, OTileset.Terrain t, int c, int r) {
		int m = 0;
		if (member(l, t, c, r - 1)) m |= N;
		if (member(l, t, c + 1, r - 1)) m |= NE;
		if (member(l, t, c + 1, r)) m |= E;
		if (member(l, t, c + 1, r + 1)) m |= SE;
		if (member(l, t, c, r + 1)) m |= S;
		if (member(l, t, c - 1, r + 1)) m |= SW;
		if (member(l, t, c - 1, r)) m |= W;
		if (member(l, t, c - 1, r - 1)) m |= NW;
		return m;
	}
	/** Every cell of the terrain in a rectangle takes the tile its neighbours say */
	static void fixTerrain(Change ch, OTileset.Terrain t, int c0, int r0, int c1, int r1) {
		OTileLayer l = ch.layer;
		c0 = Math.max(0, c0); r0 = Math.max(0, r0); c1 = Math.min(l.cols - 1, c1); r1 = Math.min(l.rows - 1, r1);
		for (int r = r0; r <= r1; r++) for (int c = c0; c <= c1; c++) {
			if (!t.has(l.cell(c, r) & OTileLayer.TILE)) continue;
			ch.set(c, r, t.tiles()[index(t, mask(l, t, c, r))]);
		}
	}
	/** The terrain painted on a rectangle of cells (one cell: the pen), with the edges round it made again */
	static void paintTerrain(Change ch, OTileset.Terrain t, int ca, int ra, int cb, int rb) {
		int c0 = Math.min(ca, cb), r0 = Math.min(ra, rb), c1 = Math.max(ca, cb), r1 = Math.max(ra, rb);
		int full = t.tiles()[t.tiles().length - 1];
		for (int r = r0; r <= r1; r++) for (int c = c0; c <= c1; c++) ch.set(c, r, full);
		fixTerrain(ch, t, c0 - 1, r0 - 1, c1 + 1, r1 + 1);
	}
	/** The terrain filled into the cells joined to this one that have its tile */
	static int fillTerrain(Change ch, OTileset.Terrain t, int c, int r) {
		int full = t.tiles()[t.tiles().length - 1];
		int n = fill(ch, Stamp.of(full), c, r);
		int[] b = ch.bounds();
		if (b != null) fixTerrain(ch, t, b[0] - 1, b[1] - 1, b[2] + 1, b[3] + 1);
		return n;
	}

	// ================================================================== the eyedropper

	/** The tile under a stage point: the layer's own when it has one there, else the front layer's that has one; 0: none */
	static int pick(OCard cd, OTileLayer layer, double x, double y) {
		if (layer != null) {
			int[] c = TileLayers.cellAt(layer, x, y);
			int v = layer.cell(c[0], c[1]);
			if (v != 0) return v;
		}
		OTileLayer front = TileLayers.layerAt(cd, x, y);
		if (front == null) return 0;
		int[] c = TileLayers.cellAt(front, x, y);
		return front.cell(c[0], c[1]);
	}

	// ================================================================== a layer's size, as one step

	/** A layer made another size (the cells kept where they are), undone as one step */
	static AuthoringUndo.Step resize(OTileLayer l, int cols, int rows) throws xTalkException {
		int[] before = l.cells.clone();
		int bc = l.cols, br = l.rows;
		l.resize(cols, rows);
		int[] after = l.cells.clone();
		int ac = l.cols, ar = l.rows;
		return new AuthoringUndo.Step() {
			@Override public void undo() { l.cells = before.clone(); l.cols = bc; l.rows = br; l.changedAll(); }
			@Override public void redo() { l.cells = after.clone(); l.cols = ac; l.rows = ar; l.changedAll(); }
		};
	}
}
