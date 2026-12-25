import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The buttons, fields and shapes of a card as ground for walk2D (PATHFINDING-2D-SPEC-ja.md §4.1, stage 3): the shapes that
 * are {@code walkable} are the floor - with one there, sprites walk inside them only, hidden ones too (an area drawn over a
 * picture and hidden when it is done) - and the parts that are an {@code obstacle} close the cells they touch while they are
 * shown. A shape counts by its outline, turned as it is; an open line that is not filled is a wall as thick as its stroke.
 * <p>
 * Parts do not scroll with the sprites: their places are read as points of the stage, where one sees them with the stage not
 * scrolled and not zoomed. So the floor of a stage wider than the card is a shape that goes on past the card's edge.
 */
final class WalkParts {
	private WalkParts() {}

	/** What the place and the outline of a part come from: as long as it is equal they are the same */
	private record Key(OObject part, int left, int top, int width, int height, String kind, String path, int sides, float radius, float rotation, float line) {}

	private static Key key(OObject p) {
		if (p instanceof OShape s && !box(s)) return new Key(s, s.left, s.top, s.width, s.height, s.kind, s.pathData, s.sides, s.roundRadius, s.rotation, lined(s) ? s.strokeWidth : -1);
		return new Key(p, p.left, p.top, p.width, p.height, "", "", 0, 0, p instanceof OShape s ? s.rotation : 0, -1);
	}
	/** A shape that counts by its rectangle (a text one as when it is clicked) */
	private static boolean box(OShape s) { return s.scene3d != null || s.kind.equals("text") || s.kind.equals("rectangle") && s.roundRadius <= 0; }
	/** Drawn as a line only (nothing fills it) */
	private static boolean lined(OShape s) { return s.kind.equals("line") && s.pathData.isEmpty() || s.fillColor == null && s.texturePng == null && (s.gradientStart == null || s.gradientEnd == null); }

	// ================================================================== which parts count

	private static boolean flat(OObject p) { return p.place3d == null && !(p instanceof OShape s && s.scene3d != null); }
	/** The walkable shapes of a card and its background */
	static List<OShape> floors(OCard cd) {
		List<OShape> out = List.of();
		for (OCardBase o : new OCardBase[] {cd.bg, cd}) if (o != null && o.shapeList != null) for (OShape s : o.shapeList.toArray(new OShape[0])) {
			if (s == null || !s.walkable || !flat(s)) continue;
			if (out.isEmpty()) out = new ArrayList<>();
			out.add(s);
		}
		return out;
	}
	/** The parts in the way now: those with obstacle that are shown */
	static List<OObject> obstacles(OCard cd) {
		List<OObject> out = List.of();
		for (OCardBase o : new OCardBase[] {cd.bg, cd}) {
			if (o == null) continue;
			for (List<? extends OObject> l : new List[] {o.partsList, o.shapeList}) {
				if (l == null) continue;
				for (OObject p : l.toArray(new OObject[0])) {
					if (p == null || !p.obstacle || !p.isShown() || !flat(p)) continue;
					if (out.isEmpty()) out = new ArrayList<>();
					out.add(p);
				}
			}
		}
		return out;
	}
	/** What the floors are now (to compare with what they were) */
	static List<Object> keys(List<OShape> floors) {
		List<Object> out = new ArrayList<>(floors.size());
		for (OShape s : floors) out.add(key(s));
		return out;
	}

	// ================================================================== outlines

	/** The edges of an outline on the stage: x0, y0, x1, y1 each; whether it is filled by its winding (else by even and odd) */
	private record Outline(double[] edges, int count, boolean winding) {}

	private static final class Edges {
		double[] v = new double[64];
		int n;
		void add(double x0, double y0, double x1, double y1) {
			if (x0 == x1 && y0 == y1) return;
			if (n + 4 > v.length) v = Arrays.copyOf(v, v.length * 2);
			v[n++] = x0; v[n++] = y0; v[n++] = x1; v[n++] = y1;
		}
	}

	/** area: an open line counts as closed (a floor); else one that is only a line is as thick as its stroke */
	private static Outline outline(OObject p, boolean area) {
		Edges e = new Edges();
		double w = p.width, h = p.height, turn = p instanceof OShape s ? Math.toRadians(s.rotation) : 0, sin = turn == 0 ? 0 : Math.sin(turn), cos = turn == 0 ? 1 : Math.cos(turn);
		double cx = w / 2, cy = h / 2, ox = p.left + cx, oy = p.top + cy;
		if (!(p instanceof OShape s) || box(s)) {
			double[] x = {-cx, cx, cx, -cx}, y = {-cy, -cy, cy, cy};
			for (int i = 0; i < 4; i++) {
				int j = (i + 1) % 4;
				e.add(ox + x[i] * cos - y[i] * sin, oy + x[i] * sin + y[i] * cos, ox + x[j] * cos - y[j] * sin, oy + x[j] * sin + y[j] * cos);
			}
			return new Outline(e.v, e.n, true);
		}
		boolean line = !area && lined(s);
		PathIterator it = s.geometry().getPathIterator(null);
		List<double[]> sub = new ArrayList<>();
		boolean winding = it.getWindingRule() == PathIterator.WIND_NON_ZERO;
		double[] c = new double[6];
		double x = 0, y = 0, x0 = 0, y0 = 0; // (where the path is, and where its part began)
		for (; !it.isDone(); it.next()) {
			int t = it.currentSegment(c);
			if (t == PathIterator.SEG_CLOSE) { // (what comes next without a move goes on from the part's beginning)
				finish(e, sub, true, line, s.strokeWidth);
				if (sub.size() > 1) sub.subList(1, sub.size()).clear();
				x = x0; y = y0;
				continue;
			}
			if (t == PathIterator.SEG_MOVETO) { finish(e, sub, false, line, s.strokeWidth); sub.clear(); x0 = c[0]; y0 = c[1]; }
			int legs = t == PathIterator.SEG_CUBICTO ? legs(Math.max(bend(x, y, c[0], c[1], c[2], c[3]), bend(c[0], c[1], c[2], c[3], c[4], c[5])) * 3)
				: t == PathIterator.SEG_QUADTO ? legs(bend(x, y, c[0], c[1], c[2], c[3])) : 1;
			int to = t == PathIterator.SEG_CUBICTO ? 4 : t == PathIterator.SEG_QUADTO ? 2 : 0;
			for (int k = 1; k <= legs; k++) {
				double u = (double) k / legs, v = 1 - u, px = c[to], py = c[to + 1];
				if (k < legs && to == 4) { px = v * v * v * x + 3 * v * v * u * c[0] + 3 * v * u * u * c[2] + u * u * u * c[4]; py = v * v * v * y + 3 * v * v * u * c[1] + 3 * v * u * u * c[3] + u * u * u * c[5]; }
				else if (k < legs) { px = v * v * x + 2 * v * u * c[0] + u * u * c[2]; py = v * v * y + 2 * v * u * c[1] + u * u * c[3]; }
				px -= cx; py -= cy;
				sub.add(new double[] {ox + px * cos - py * sin, oy + px * sin + py * cos});
			}
			x = c[to]; y = c[to + 1];
		}
		finish(e, sub, false, line, s.strokeWidth);
		return new Outline(e.v, e.n, winding || line);
	}
	/** How far a point of a curve is from the middle of its neighbours, twice; how many legs keep a curve that bends so within a
	 *  quarter of a pixel of itself. (Not Java's own flattening: the browser's is another one, and the ways would differ) */
	private static double bend(double x0, double y0, double x1, double y1, double x2, double y2) {
		double dx = x0 - 2 * x1 + x2, dy = y0 - 2 * y1 + y2;
		return Math.sqrt(dx * dx + dy * dy);
	}
	private static int legs(double bends) { return Math.max(1, Math.min(256, (int) Math.ceil(Math.sqrt(bends)))); }

	/** One part of a path: a closed one (or one that counts as closed) its edges, a line a thin box along each of its legs */
	private static void finish(Edges e, List<double[]> p, boolean closed, boolean line, float stroke) {
		int n = p.size();
		if (n < 2) return;
		double[] a = p.get(0), z = p.get(n - 1);
		if (!line || closed || n > 3 && a[0] == z[0] && a[1] == z[1]) {
			for (int i = 0; i < n; i++) { double[] q = p.get(i), r = p.get((i + 1) % n); e.add(q[0], q[1], r[0], r[1]); }
			return;
		}
		double half = Math.max(0.5, stroke / 2);
		for (int i = 1; i < n; i++) {
			double[] q = p.get(i - 1), r = p.get(i);
			double dx = r[0] - q[0], dy = r[1] - q[1], d = Math.sqrt(dx * dx + dy * dy);
			if (d < 1e-9) continue;
			double nx = -dy / d * half, ny = dx / d * half;
			e.add(q[0] + nx, q[1] + ny, r[0] + nx, r[1] + ny); e.add(r[0] + nx, r[1] + ny, r[0] - nx, r[1] - ny);
			e.add(r[0] - nx, r[1] - ny, q[0] - nx, q[1] - ny); e.add(q[0] - nx, q[1] - ny, q[0] + nx, q[1] + ny);
		}
	}

	/** The rectangle round some shapes: left, top, right, bottom; null: they have no area */
	static double[] bounds(List<OShape> shapes) {
		double[] b = null;
		for (OShape s : shapes) {
			Outline o = outline(s, true);
			for (int i = 0; i < o.count; i += 2) {
				double x = o.edges[i], y = o.edges[i + 1];
				if (b == null) b = new double[] {x, y, x, y};
				b[0] = Math.min(b[0], x); b[1] = Math.min(b[1], y); b[2] = Math.max(b[2], x); b[3] = Math.max(b[3], y);
			}
		}
		return b;
	}

	// ================================================================== outlines on the cells

	/** Where a row of cells' middles is inside an outline: the first and the last column of each stretch go to a list */
	private static void across(Outline o, double y, double left, double cw, int cols, List<int[]> out) {
		double[] xs = new double[8];
		int n = 0;
		for (int i = 0; i < o.count; i += 4) {
			double y0 = o.edges[i + 1], y1 = o.edges[i + 3];
			if (y0 <= y == y1 <= y) continue;
			if (n + 2 > xs.length) xs = Arrays.copyOf(xs, xs.length * 2);
			double x = o.edges[i] + (y - y0) * (o.edges[i + 2] - o.edges[i]) / (y1 - y0);
			int k = n; // (kept in order: there are few)
			while (k > 0 && xs[k - 2] > x) { xs[k] = xs[k - 2]; xs[k + 1] = xs[k - 1]; k -= 2; }
			xs[k] = x; xs[k + 1] = y1 > y0 ? 1 : -1;
			n += 2;
		}
		int wound = 0;
		for (int k = 0; k + 2 < n; k += 2) {
			wound += o.winding ? (int) xs[k + 1] : 1;
			if (o.winding ? wound == 0 : (wound & 1) == 0) continue;
			int c0 = Math.max(0, (int) Math.ceil((xs[k] - left) / cw - 0.5)), c1 = Math.min(cols - 1, (int) Math.ceil((xs[k + 2] - left) / cw - 0.5) - 1);
			if (c0 <= c1) out.add(new int[] {c0, c1});
		}
	}
	/** The cells whose middle is inside one of the floors stay as they are, the others are closed (cost 0) */
	static void keepInside(List<OShape> floors, float[] cost, int cols, int rows, double left, double top, double cw, double ch) {
		boolean[] in = new boolean[cols * rows];
		List<int[]> runs = new ArrayList<>();
		for (OShape s : floors) {
			Outline o = outline(s, true);
			for (int j = 0; j < rows; j++) {
				runs.clear();
				across(o, top + (j + 0.5) * ch, left, cw, cols, runs);
				for (int[] r : runs) Arrays.fill(in, j * cols + r[0], j * cols + r[1] + 1, true);
			}
		}
		for (int k = 0; k < cost.length; k++) if (!in[k]) cost[k] = 0;
	}

	/** The cells parts in the way touch, as rectangles of cells (column, row, column, row each): kept while the part is the same */
	static final class Touched {
		private Key key;
		private int[] cells;
		int[] of(OObject p, int cols, int rows, double left, double top, double cw, double ch) {
			Key k = key(p);
			if (!k.equals(key)) { key = k; cells = touched(outline(p, false), cols, rows, left, top, cw, ch); }
			return cells;
		}
	}
	/** A cell is touched when its middle is inside, or an edge goes through it (not along its side) */
	private static int[] touched(Outline o, int cols, int rows, double left, double top, double cw, double ch) {
		double skin = PathGrid2D.SKIN, y0 = Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
		for (int i = 1; i < o.count; i += 2) { y0 = Math.min(y0, o.edges[i]); y1 = Math.max(y1, o.edges[i]); }
		int[] out = new int[16];
		int n = 0;
		boolean[] row = new boolean[cols], before = new boolean[cols];
		int first = -1; // (where the rows that are all the same began: their rectangles go on down)
		List<int[]> runs = new ArrayList<>();
		for (int j = Math.max(0, (int) Math.floor((y0 - top) / ch)), end = Math.min(rows - 1, (int) Math.floor((y1 - top) / ch)); j <= end; j++) {
			Arrays.fill(row, false);
			double a = top + j * ch, b = a + ch;
			runs.clear();
			across(o, a + ch / 2, left, cw, cols, runs);
			for (int[] r : runs) Arrays.fill(row, r[0], r[1] + 1, true);
			for (int i = 0; i < o.count; i += 4) {
				double ax = o.edges[i], ay = o.edges[i + 1], bx = o.edges[i + 2], by = o.edges[i + 3], lo = Math.min(ay, by), hi = Math.max(ay, by);
				if ((int) Math.floor((lo + skin - top) / ch) > j || (int) Math.floor((hi - skin - top) / ch) < j) continue;
				double xa = ax, xb = bx;
				if (lo < a || hi > b) { // (only its part in this row)
					double t = (bx - ax) / (by - ay), p = Math.max(lo, a), q = Math.min(hi, b);
					xa = ax + (p - ay) * t; xb = ax + (q - ay) * t;
				}
				int c0 = (int) Math.floor((Math.min(xa, xb) + skin - left) / cw), c1 = (int) Math.floor((Math.max(xa, xb) - skin - left) / cw);
				for (int c = Math.max(0, c0); c <= Math.min(cols - 1, c1); c++) row[c] = true;
			}
			if (first >= 0 && Arrays.equals(row, before)) { for (int q = first; q < n; q += 4) out[q + 3] = j; continue; }
			first = n;
			for (int c = 0; c < cols; c++) {
				if (!row[c]) continue;
				int from = c;
				while (c + 1 < cols && row[c + 1]) c++;
				if (n + 4 > out.length) out = Arrays.copyOf(out, out.length * 2);
				out[n++] = from; out[n++] = j; out[n++] = c; out[n++] = j;
			}
			boolean[] s = before; before = row; row = s;
		}
		return Arrays.copyOf(out, n);
	}

	// ================================================================== the properties

	/** the obstacle of a button, field or shape, the walkable of a shape; null: not such a part or property */
	static String get(OObject p, String property) {
		if (property.equals("obstacle") && (p instanceof OButton || p instanceof OField || p instanceof OShape s && s.scene3d == null)) return Boolean.toString(p.obstacle);
		if (property.equals("walkable") && p instanceof OShape s && s.scene3d == null) return Boolean.toString(s.walkable);
		return null;
	}
	static boolean set(OObject p, String property, String value) throws xTalkException {
		if (get(p, property) == null) return false;
		boolean obstacle = property.equals("obstacle"), v = TUtil.propertyBoolean(obstacle ? "obstacle" : "walkable", value.trim());
		OObject own = p instanceof OField f && f.viewOf != null ? f.viewOf : p; // (another card's view of a background field)
		if (obstacle ? own.obstacle == v : ((OShape) own).walkable == v) return true;
		if (obstacle) { own.obstacle = v; p.obstacle = v; }
		else ((OShape) own).walkable = v;
		own.partChanged();
		return true;
	}
	static void write(OObject p, XmlOut w) throws XmlException { // (buttons and fields: only when it is in the way)
		if (!p.obstacle) return;
		w.writeStartElement("obstacle");
		w.writeCharacters("true");
		w.writeEndElement();
		w.writeCharacters("\n\t\t\t");
	}
}
