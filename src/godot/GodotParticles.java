import java.util.ArrayList;
import java.util.List;

/**
 * Godot's particle values as an emitter2D's (GODOT-INTEROP-SPEC-ja.md §9.2): a Gradient's colours and a Curve's values over
 * a particle's life as values spread evenly over it (OEmitter's size, color and opacity: start, the ones between, end), and
 * the other numbers Godot and HyperZebra count differently.
 */
final class GodotParticles {
	private GodotParticles() {}

	/** How many values a gradient or a curve is read at, start to end (ParticleCore.MOST_STOPS) */
	static final int STOPS = 8;

	/**
	 * A Gradient's colour at t (0 … 1): r, g, b, a (as Godot has them: 1 full, more for a bright colour). Its points by their
	 * offsets; linear between them, or the one before held (interpolation_mode 1, constant). Without a section: Godot's own,
	 * black to white.
	 */
	static double[] gradientAt(GodotText.Section g, double t) {
		double[] offs = g != null && g.props.get("offsets") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 1};
		double[] cols = g != null && g.props.get("colors") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 0, 0, 1, 1, 1, 1, 1};
		int n = Math.min(offs.length, cols.length / 4);
		if (n == 0) return new double[] {1, 1, 1, 1};
		Integer[] order = new Integer[n];
		for (int i = 0; i < n; i++) order[i] = i;
		java.util.Arrays.sort(order, (a, b) -> Double.compare(offs[a], offs[b]));
		boolean constant = g != null && g.props.get("interpolation_mode") instanceof Double d && d == 1;
		if (t <= offs[order[0]]) return colour(cols, order[0]);
		for (int k = 0; k + 1 < n; k++) {
			int a = order[k], b = order[k + 1];
			if (t > offs[b]) continue;
			if (constant) return colour(cols, a);
			double span = offs[b] - offs[a], f = span <= 0 ? 1 : (t - offs[a]) / span;
			double[] ca = colour(cols, a), cb = colour(cols, b);
			return new double[] {ca[0] + (cb[0] - ca[0]) * f, ca[1] + (cb[1] - ca[1]) * f, ca[2] + (cb[2] - ca[2]) * f, ca[3] + (cb[3] - ca[3]) * f};
		}
		return colour(cols, order[n - 1]);
	}
	private static double[] colour(double[] cols, int i) { return new double[] {cols[i * 4], cols[i * 4 + 1], cols[i * 4 + 2], cols[i * 4 + 3]}; }

	/**
	 * A Curve's value at x (Godot's Curve.sample): its points' values, a cubic Bézier between two points with the control
	 * points a third of the way along their tangents; the first point's value before it, the last's after it; 1 without points
	 */
	static double curveAt(GodotText.Section c, double x) {
		List<double[]> pts = points(c);
		if (pts.isEmpty()) return 1;
		if (x <= pts.get(0)[0]) return pts.get(0)[1];
		for (int i = 0; i + 1 < pts.size(); i++) {
			double[] a = pts.get(i), b = pts.get(i + 1);
			if (x > b[0]) continue;
			double d = b[0] - a[0];
			if (d <= 1e-9) return b[1];
			double t = (x - a[0]) / d, third = d / 3;
			double yac = a[1] + third * a[3], ybc = b[1] - third * b[2];
			double u = 1 - t;
			return u * u * u * a[1] + 3 * u * u * t * yac + 3 * u * t * t * ybc + t * t * t * b[1];
		}
		return pts.get(pts.size() - 1)[1];
	}
	/** A Curve's points: x, y, left tangent, right tangent (its _data: Vector2, left, right, left mode, right mode for each) */
	private static List<double[]> points(GodotText.Section c) {
		List<double[]> out = new ArrayList<>();
		if (c == null || !(c.props.get("_data") instanceof List<?> data)) return out;
		for (int i = 0; i < data.size(); i++) {
			if (!(data.get(i) instanceof GodotText.Call v) || v.numbers().length < 2) continue;
			double left = i + 1 < data.size() && data.get(i + 1) instanceof Double l ? l : 0;
			double right = i + 2 < data.size() && data.get(i + 2) instanceof Double r ? r : 0;
			out.add(new double[] {v.numbers()[0], v.numbers()[1], left, right});
		}
		out.sort((a, b) -> Double.compare(a[0], b[0]));
		return out;
	}

	/**
	 * Values read evenly over a life (STOPS of them, start to end) made as few as show the same: one when they are all
	 * (near) the same, two when they go in a straight line; within tol of each other
	 */
	static double[] fewest(double[] v, double tol) {
		boolean same = true, straight = true;
		int n = v.length;
		for (int i = 1; i < n; i++) if (Math.abs(v[i] - v[0]) > tol) same = false;
		if (same) return new double[] {v[0]};
		for (int i = 1; i < n - 1; i++) if (Math.abs(v[i] - (v[0] + (v[n - 1] - v[0]) * i / (n - 1.0))) > tol) straight = false;
		return straight ? new double[] {v[0], v[n - 1]} : v;
	}

	/** Numbers apart by commas, each as HyperZebra writes it */
	static String text(double[] v) {
		StringBuilder b = new StringBuilder();
		for (double d : v) { if (b.length() > 0) b.append(','); b.append(OSprite.num(Math.round(d * 1000) / 1000.0)); }
		return b.toString();
	}

	/**
	 * Godot's damping (the speed less this many pixels a second, each second) as emitter2D's drag (the speed times
	 * (1 − drag) each second): the drag that halves the speed when the damping does, at a particle's mean speed
	 */
	static double drag(double damping, double speed) {
		if (damping <= 0) return 0;
		if (speed <= 0) return 0.99;
		return Math.max(0, Math.min(0.99, 1 - Math.pow(0.5, 2 * damping / speed)));
	}

	/**
	 * A colour (r, g, b, 0 … 1 or more) turned in hue by an angle in radians as Godot's particles turn it (their
	 * hue_variation: rotate_hue's matrix, its constants as Godot has them; white is turned too)
	 */
	static double[] hue(double[] c, double angle) {
		if (angle == 0) return c;
		double co = Math.cos(angle), si = Math.sin(angle);
		// (each row: the part of r, g and b in that colour; the same, cos and sin matrices added)
		double[][] m0 = {{0.299, 0.299, 0.299}, {0.587, 0.587, 0.587}, {0.114, 0.114, 0.114}};
		double[][] m1 = {{0.701, -0.299, -0.300}, {-0.587, 0.413, -0.588}, {-0.114, -0.114, 0.886}};
		double[][] m2 = {{0.168, -0.328, 1.250}, {0.330, 0.035, -1.050}, {-0.497, 0.292, -0.203}};
		double[] out = c.clone();
		for (int r = 0; r < 3; r++) {
			double v = 0;
			for (int k = 0; k < 3; k++) v += (m0[r][k] + m1[r][k] * co + m2[r][k] * si) * c[k];
			out[r] = Math.max(0, v);
		}
		return out;
	}

	/**
	 * A picture Godot adds (blend add) as one emitter2D's add draws the same: its colours added as they are. Godot adds
	 * colour × alpha; emitter2D's add dims what is under by the alpha, then adds colour × alpha: so the alpha is made as small
	 * as the colour lets (a black part not there), the colour as bright, the colour × alpha kept
	 */
	static java.awt.image.BufferedImage added(java.awt.image.BufferedImage img) {
		int w = img.getWidth(), h = img.getHeight();
		int[] px = img.getRGB(0, 0, w, h, null, 0, w);
		for (int i = 0; i < px.length; i++) {
			int p = px[i], a = p >>> 24, r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255, m = Math.max(r, Math.max(g, b));
			if (m == 0 || a == 0) { px[i] = 0; continue; }
			px[i] = (a * m + 127) / 255 << 24 | (r * 255 + m / 2) / m << 16 | (g * 255 + m / 2) / m << 8 | (b * 255 + m / 2) / m;
		}
		java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		out.setRGB(0, 0, w, h, px, 0, w);
		return out;
	}

	/** An angle in degrees as 0 ≤ a < 360 */
	static double degrees(double a) { a %= 360; return a < 0 ? a + 360 : a; }
}
