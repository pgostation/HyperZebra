import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What a Godot Line2D shows, as Godot draws it (GODOT-INTEROP-SPEC-ja.md §9.2). Godot's LineBuilder made again: the strip of
 * quads along the points, each joint sharp (a mitre; beveled past sharp_limit), beveled or round (round_precision steps a half
 * turn), the ends none, a box or round, the width along the line by width_curve, the colour by gradient (else default_color),
 * the texture tiled (one texture height a width) or stretched along it. Its triangles are drawn one after another, each over
 * those before (a pixel whose centre is inside; colours and texture places mixed across the triangle), as the GPU fills them.
 * Also the Curve and Gradient resources of Godot (a width curve; colours along a line or a gradient texture).
 */
final class GodotLines {
	private GodotLines() {}

	/** joint_mode, begin_cap_mode / end_cap_mode, texture_mode */
	static final int SHARP = 0, BEVEL = 1, ROUND = 2;
	static final int CAP_NONE = 0, CAP_BOX = 1, CAP_ROUND = 2;
	static final int TEXTURE_NONE = 0, TEXTURE_TILE = 1, TEXTURE_STRETCH = 2;

	/** A Line2D's properties */
	static final class Line {
		double[] points = new double[0];
		boolean closed;
		double width = 10, sharpLimit = 2;
		int roundPrecision = 8, joint = SHARP, beginCap = CAP_NONE, endCap = CAP_NONE, textureMode = TEXTURE_NONE;
		/** default_color (ARGB), used when there is no gradient */
		int colour = 0xffffffff;
		Curve widthCurve;
		Gradient gradient;
		/** The texture's width over its height (1 without one) */
		double tileAspect = 1;
	}

	/** A line's triangles: points (x, y…), each one's colour (ARGB) and texture place (u, v from 0 to 1), three point numbers a triangle */
	static final class Mesh {
		double[] pts = new double[64], uv = new double[64];
		int[] colours = new int[32], tris = new int[96];
		int points, corners;
		int add(double x, double y, int colour, double u, double v) {
			if (points * 2 + 2 > pts.length) { pts = Arrays.copyOf(pts, pts.length * 2); uv = Arrays.copyOf(uv, uv.length * 2); colours = Arrays.copyOf(colours, colours.length * 2); }
			pts[points * 2] = x; pts[points * 2 + 1] = y; uv[points * 2] = u; uv[points * 2 + 1] = v; colours[points] = colour;
			return points++;
		}
		void tri(int a, int b, int c) {
			if (corners + 3 > tris.length) tris = Arrays.copyOf(tris, tris.length * 2);
			tris[corners++] = a; tris[corners++] = b; tris[corners++] = c;
		}
	}

	// ------------------------------------------------------------------------------------------------ the builder

	/** The builder's state: the mesh and the last point of the strip's upper and lower side */
	private static final class Builder {
		final Line l; final Mesh m = new Mesh();
		int lastUp, lastDown;
		Builder(Line l) { this.l = l; }
		boolean textured() { return l.textureMode != TEXTURE_NONE; }
		int colourOf(int c) { return l.gradient != null ? c : l.colour; }

		void stripBegin(double[] up, double[] down, int colour, double uvx) {
			lastUp = m.add(up[0], up[1], colourOf(colour), uvx, 0);
			lastDown = m.add(down[0], down[1], colourOf(colour), uvx, 1);
		}
		void stripAddQuad(double[] up, double[] down, int colour, double uvx) {
			int vi = m.add(up[0], up[1], colourOf(colour), uvx, 0);
			m.add(down[0], down[1], colourOf(colour), uvx, 1);
			m.tri(lastUp, vi + 1, lastDown);
			m.tri(lastUp, vi, vi + 1);
			lastUp = vi; lastDown = vi + 1;
		}
		/** A triangle on the strip's side opposite the joint's (it shares the joint's last point) */
		void stripAddTri(double[] p, boolean up) {
			int opposite = up ? lastDown : lastUp, same = up ? lastUp : lastDown;
			int vi = m.add(p[0], p[1], m.colours[m.points - 1], m.uv[opposite * 2], m.uv[opposite * 2 + 1]);
			m.tri(opposite, vi, same);
			if (up) lastDown = vi; else lastUp = vi;
		}
		void stripAddArc(double[] centre, double angleDelta, boolean up) {
			int opposite = up ? lastDown : lastUp;
			double bx = m.pts[opposite * 2] - centre[0], by = m.pts[opposite * 2 + 1] - centre[1];
			double radius = Math.hypot(bx, by), step = Math.PI / l.roundPrecision, steps = Math.abs(angleDelta) / step;
			if (angleDelta < 0) step = -step;
			double t = Math.atan2(by, bx), end = t + angleDelta;
			for (int ti = 0; ti < steps; ti++, t += step) stripAddTri(new double[] {centre[0] + Math.cos(t) * radius, centre[1] + Math.sin(t) * radius}, up);
			stripAddTri(new double[] {centre[0] + Math.cos(end) * radius, centre[1] + Math.sin(end) * radius}, up);
		}
		/** A cap's half disc of its own: a fan round the centre, its texture places a square of the texture (uv: x, y, w, h) */
		void newArc(double[] centre, double bx, double by, double angleDelta, int colour, double[] uv) {
			double radius = Math.hypot(bx, by), step = Math.PI / l.roundPrecision, steps = Math.abs(angleDelta) / step;
			if (angleDelta < 0) step = -step;
			double t = Math.atan2(by, bx), end = t + angleDelta, ttBegin = -Math.PI / 2, tt = ttBegin;
			int c = colourOf(colour);
			int vi = m.add(centre[0], centre[1], c, uv[0] + uv[2] * 0.5, uv[1] + uv[3] * 0.5);
			int first = vi;
			for (int ti = 0; ti < steps; ti++, t += step) {
				m.add(centre[0] + Math.cos(t) * radius, centre[1] + Math.sin(t) * radius, c,
					uv[0] + uv[2] * 0.5 * (Math.cos(tt) + 1), uv[1] + uv[3] * 0.5 * (Math.sin(tt) + 1));
				tt += step;
			}
			tt = ttBegin + angleDelta;
			m.add(centre[0] + Math.cos(end) * radius, centre[1] + Math.sin(end) * radius, c, uv[0] + uv[2] * 0.5 * (Math.cos(tt) + 1), uv[1] + uv[3] * 0.5 * (Math.sin(tt) + 1));
			for (int ti = 0; ti < steps; ti++) { m.tri(first, vi + 1, vi + 2); vi++; }
		}
	}

	/** The triangles Godot draws for a line (LineBuilder::build); a closed line's last joint is drawn as its first */
	static Mesh build(Line l) {
		Builder b = new Builder(l);
		double[] P = l.points;
		int n = P.length / 2;
		if (n < 2) return b.m;
		double hw = l.width / 2, hwSq = hw * hw, sharpSq = l.sharpLimit * l.sharpLimit;
		boolean wrap = l.closed && n > 2, interp = l.gradient != null, curve = l.widthCurve != null;
		boolean distance = interp || curve || l.textureMode == TEXTURE_TILE || l.textureMode == TEXTURE_STRETCH;
		double[] pos0 = {P[0], P[1]}, pos1 = {P[2], P[3]};
		double[] f0 = norm(sub(pos1, pos0)), u0 = orth(f0);
		int colour0 = 0, colour1 = 0;
		double dist1 = 0, total = 0, wf = 1, mhw = hw;
		if (curve) { wf = l.widthCurve.baked(0); mhw = hw * wf; }
		if (distance) {
			for (int i = 1; i < n; i++) total += Math.hypot(P[i * 2] - P[i * 2 - 2], P[i * 2 + 1] - P[i * 2 - 1]);
			if (wrap) total += Math.hypot(P[n * 2 - 2] - P[0], P[n * 2 - 1] - P[1]);
			else {
				if (l.beginCap == CAP_BOX || l.beginCap == CAP_ROUND) total += mhw;
				if (l.endCap == CAP_BOX || l.endCap == CAP_ROUND) total += curve ? hw * l.widthCurve.baked(1) : hw;
			}
		}
		if (total <= 0) total = 1;
		if (interp) colour0 = l.gradient.colour(0);
		double uvx0 = 0, uvx1 = 0;
		double[] posUp0 = add(pos0, mul(u0, mhw)), posDown0 = add(pos0, mul(u0, -mhw));
		if (!wrap) {
			if (l.beginCap == CAP_BOX) {
				posUp0 = add(posUp0, mul(f0, -mhw)); posDown0 = add(posDown0, mul(f0, -mhw));
				dist1 = mhw;
			} else if (l.beginCap == CAP_ROUND) {
				if (l.textureMode == TEXTURE_TILE) uvx0 = wf * 0.5 / l.tileAspect;
				else if (l.textureMode == TEXTURE_STRETCH) uvx0 = l.width * wf / total;
				b.newArc(pos0, posUp0[0] - pos0[0], posUp0[1] - pos0[1], -Math.PI, colour0, new double[] {0, 0, uvx0 * 2, 1});
				dist1 = mhw;
			}
			b.stripBegin(posUp0, posDown0, colour0, uvx0);
		}
		int segments = wrap ? n : n - 2, first = wrap ? -1 : 1;
		for (int i = first; i <= segments; i++) {
			pos1 = point(P, i == -1 ? n - 1 : i % n);
			double[] pos2 = point(P, (i + 1) % n);
			double[] f1 = norm(sub(pos2, pos1)), u1 = orth(f1);
			boolean up = dot(u0, f1) > 0;
			if (distance && i >= 1) dist1 += Math.hypot(pos1[0] - pos0[0], pos1[1] - pos0[1]);
			if (interp) colour1 = l.gradient.at(dist1 / total);
			if (curve) { wf = l.widthCurve.baked(dist1 / total); mhw = hw * wf; }
			double[] in0 = mul(u0, up ? mhw : -mhw), in1 = mul(u1, up ? mhw : -mhw);
			double[] cornerIn = intersection(add(pos0, in0), add(pos1, in0), add(pos1, in1), add(pos2, in1)), cornerOut;
			boolean crossing = cornerIn != null;
			if (crossing) cornerOut = sub(mul(pos1, 2), cornerIn);
			else { cornerIn = add(pos1, in0); cornerOut = sub(pos1, in0); }
			double[] cornerUp = up ? cornerIn : cornerOut, cornerDown = up ? cornerOut : cornerIn;
			int joint = l.joint;
			double[] posUp1, posDown1;
			if (crossing) {
				if (joint == SHARP && distSq(cornerOut, pos1) / (hwSq * wf * wf) > sharpSq) joint = BEVEL;
				if (joint == SHARP) { posUp1 = cornerUp; posDown1 = cornerDown; }
				else if (up) { posUp1 = cornerUp; posDown1 = sub(pos1, mul(u0, mhw)); }
				else { posUp1 = add(pos1, mul(u0, mhw)); posDown1 = cornerDown; }
			} else {
				if (joint == SHARP) joint = BEVEL;
				posUp1 = cornerUp; posDown1 = cornerDown;
			}
			if (l.textureMode == TEXTURE_TILE) uvx1 = dist1 / (l.width * l.tileAspect);
			else if (l.textureMode == TEXTURE_STRETCH) uvx1 = dist1 / total;
			colour0 = colour1; u0 = u1; f0 = f1; pos0 = pos1;
			if (crossing && joint == SHARP) { posUp0 = posUp1; posDown0 = posDown1; }
			else if (crossing && up) { posUp0 = cornerUp; posDown0 = sub(pos1, mul(u1, mhw)); }
			else if (crossing) { posUp0 = add(pos1, mul(u1, mhw)); posDown0 = cornerDown; }
			else { posUp0 = add(pos1, mul(u1, mhw)); posDown0 = sub(pos1, mul(u1, mhw)); }
			if (i == -1) continue; // (a closed line: the walk from its last point to its first, drawing nothing)
			if (wrap && i == 0) { b.stripBegin(posUp1, posDown1, colour1, uvx1); continue; }
			b.stripAddQuad(posUp1, posDown1, colour1, uvx1);
			if (joint != SHARP && !(wrap && i == segments)) {
				double[] cBegin = up ? posDown1 : posUp1, cEnd = up ? posDown0 : posUp0;
				if (joint == BEVEL) b.stripAddTri(cEnd, up);
				else {
					double[] vb = sub(cBegin, pos1), ve = sub(cEnd, pos1);
					double cross = vb[0] * ve[1] - vb[1] * ve[0];
					if (cross == 0) cross = 0; // (-0 would make the turn -π, not π)
					b.stripAddArc(pos1, Math.atan2(cross, dot(vb, ve)), up);
				}
				if (!crossing) b.stripBegin(posUp0, posDown0, colour1, uvx1);
			}
		}
		if (wrap) return b.m;
		pos1 = point(P, n - 1);
		if (distance) dist1 += Math.hypot(pos1[0] - pos0[0], pos1[1] - pos0[1]);
		if (interp) colour1 = l.gradient.colour(l.gradient.offsets.length - 1);
		if (curve) { wf = l.widthCurve.baked(1); mhw = hw * wf; }
		double[] posUp1 = add(pos1, mul(u0, mhw)), posDown1 = sub(pos1, mul(u0, mhw));
		if (l.endCap == CAP_BOX) { posUp1 = add(posUp1, mul(f0, mhw)); posDown1 = add(posDown1, mul(f0, mhw)); dist1 += mhw; }
		if (l.textureMode == TEXTURE_TILE) uvx1 = dist1 / (l.width * l.tileAspect);
		else if (l.textureMode == TEXTURE_STRETCH) uvx1 = dist1 / total;
		b.stripAddQuad(posUp1, posDown1, colour1, uvx1);
		if (l.endCap == CAP_ROUND) {
			int c = interp ? l.gradient.colour(l.gradient.offsets.length - 1) : 0;
			double d = l.textureMode == TEXTURE_TILE ? wf / l.tileAspect : l.textureMode == TEXTURE_STRETCH ? l.width * wf / total : 0;
			b.newArc(pos1, posUp1[0] - pos1[0], posUp1[1] - pos1[1], Math.PI, c, new double[] {uvx1 - 0.5 * d, 0, d, 1});
		}
		return b.m;
	}

	private static double[] point(double[] p, int i) { return new double[] {p[i * 2], p[i * 2 + 1]}; }
	private static double[] add(double[] a, double[] b) { return new double[] {a[0] + b[0], a[1] + b[1]}; }
	private static double[] sub(double[] a, double[] b) { return new double[] {a[0] - b[0], a[1] - b[1]}; }
	private static double[] mul(double[] a, double k) { return new double[] {a[0] * k, a[1] * k}; }
	private static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1]; }
	private static double distSq(double[] a, double[] b) { double x = a[0] - b[0], y = a[1] - b[1]; return x * x + y * y; }
	private static double[] norm(double[] a) { double l = Math.hypot(a[0], a[1]); return l == 0 ? new double[] {0, 0} : new double[] {a[0] / l, a[1] / l}; }
	/** Godot's Vector2.orthogonal(): (y, −x) */
	private static double[] orth(double[] a) { return new double[] {a[1], -a[0]}; }
	/** Where segment a-b crosses segment c-d (Geometry2D.segment_intersects_segment), or null */
	private static double[] intersection(double[] a, double[] b, double[] c, double[] d) {
		double[] B = sub(b, a), C = sub(c, a), D = sub(d, a);
		double abLen = dot(B, B);
		if (abLen <= 0) return null;
		double[] ax = {B[0] / abLen, B[1] / abLen};
		C = new double[] {C[0] * ax[0] + C[1] * ax[1], C[1] * ax[0] - C[0] * ax[1]};
		D = new double[] {D[0] * ax[0] + D[1] * ax[1], D[1] * ax[0] - D[0] * ax[1]};
		if ((C[1] < -1e-6 && D[1] < -1e-6) || (C[1] > 1e-6 && D[1] > 1e-6)) return null;
		if (Math.abs(D[1] - C[1]) < 1e-12) return null;
		double abPos = D[0] + (C[0] - D[0]) * D[1] / (D[1] - C[1]);
		if (abPos < 0 || abPos > 1) return null;
		return new double[] {a[0] + B[0] * abPos, a[1] + B[1] * abPos};
	}

	// ------------------------------------------------------------------------------------------------ drawing

	/**
	 * A mesh drawn as Godot fills it: w × h pixels whose pixel (i, j) is the point (x0 + i + ½, y0 + j + ½) of the mesh's
	 * space; each triangle's colour (times tint) and texture (null: none; read as GodotPolygons.sample) over what is drawn
	 */
	static BufferedImage draw(Mesh m, BufferedImage tex, int repeat, boolean smooth, int tint, double x0, double y0, int w, int h) {
		int[] out = new int[w * h];
		int tw = tex == null ? 1 : tex.getWidth(), th = tex == null ? 1 : tex.getHeight();
		int[] texel = tex == null ? null : tex.getRGB(0, 0, tw, th, null, 0, tw);
		for (int k = 0; k + 2 < m.corners; k += 3) {
			int a = m.tris[k], b = m.tris[k + 1], c = m.tris[k + 2];
			double ax = m.pts[a * 2], ay = m.pts[a * 2 + 1], bx = m.pts[b * 2], by = m.pts[b * 2 + 1], cx = m.pts[c * 2], cy = m.pts[c * 2 + 1];
			double area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
			if (Math.abs(area) < 1e-12) continue;
			if (area < 0) { int t = b; b = c; c = t; double tx = bx, ty = by; bx = cx; by = cy; cx = tx; cy = ty; area = -area; }
			int i0 = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx)) - x0)), i1 = Math.min(w - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx)) - x0));
			int j0 = Math.max(0, (int) Math.floor(Math.min(ay, Math.min(by, cy)) - y0)), j1 = Math.min(h - 1, (int) Math.ceil(Math.max(ay, Math.max(by, cy)) - y0));
			for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
				double x = x0 + i + 0.5, y = y0 + j + 0.5;
				double ea = edge(bx, by, cx, cy, x, y), eb = edge(cx, cy, ax, ay, x, y), ec = edge(ax, ay, bx, by, x, y);
				if (!in(ea, bx, by, cx, cy) || !in(eb, cx, cy, ax, ay) || !in(ec, ax, ay, bx, by)) continue;
				double la = ea / area, lb = eb / area, lc = ec / area;
				int col = mix(m.colours[a], m.colours[b], m.colours[c], la, lb, lc);
				if (texel != null) {
					double u = (la * m.uv[a * 2] + lb * m.uv[b * 2] + lc * m.uv[c * 2]) * tw, v = (la * m.uv[a * 2 + 1] + lb * m.uv[b * 2 + 1] + lc * m.uv[c * 2 + 1]) * th;
					col = EngineMaps2D.times(GodotPolygons.sample(texel, tw, th, u, v, repeat, smooth), col);
				}
				col = EngineMaps2D.times(col, tint);
				out[j * w + i] = over(col, out[j * w + i]);
			}
		}
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, w, h, out, 0, w);
		return img;
	}
	/** Which side of the edge p-q the point is on (≥ 0: the triangle's, its points turning as the area's sign says) */
	private static double edge(double px, double py, double qx, double qy, double x, double y) { return (qx - px) * (y - py) - (qy - py) * (x - px); }
	/** Inside by one edge: past it, or on it when it is a top or left edge (no pixel drawn twice by two triangles that share it) */
	private static boolean in(double e, double px, double py, double qx, double qy) {
		if (e > 0) return true;
		if (e < 0) return false;
		double dy = qy - py, dx = qx - px;
		return dy < 0 || dy == 0 && dx > 0;
	}
	private static int mix(int a, int b, int c, double la, double lb, double lc) {
		if (a == b && b == c) return a;
		int r = 0;
		for (int sh = 0; sh < 32; sh += 8) r |= Math.max(0, Math.min(255, (int) Math.round(((a >>> sh) & 255) * la + ((b >>> sh) & 255) * lb + ((c >>> sh) & 255) * lc))) << sh;
		return r;
	}
	/** src over dst, both ARGB not premultiplied */
	static int over(int src, int dst) {
		int sa = src >>> 24;
		if (sa == 255 || (dst >>> 24) == 0) return sa == 0 ? dst : src;
		if (sa == 0) return dst;
		double s = sa / 255.0, d = (dst >>> 24) / 255.0 * (1 - s), a = s + d;
		int r = (int) Math.round((((src >> 16) & 255) * s + ((dst >> 16) & 255) * d) / a);
		int g = (int) Math.round((((src >> 8) & 255) * s + ((dst >> 8) & 255) * d) / a);
		int bl = (int) Math.round(((src & 255) * s + (dst & 255) * d) / a);
		return (int) Math.round(a * 255) << 24 | r << 16 | g << 8 | bl;
	}

	// ------------------------------------------------------------------------------------------------ Curve, Gradient

	/** A Godot Curve: points with tangents, read as Godot reads it (sample_baked: 100 samples, straight between them) */
	static final class Curve {
		final double[] x, y, left, right;
		private double[] baked;
		Curve(double[] x, double[] y, double[] left, double[] right) { this.x = x; this.y = y; this.left = left; this.right = right; }

		/** A Curve resource's points (its _data: position, left and right tangent, their modes, again and again), or null */
		static Curve of(GodotText.Section s) {
			if (s == null || !(s.props.get("_data") instanceof List<?> data)) return null;
			List<double[]> pts = new ArrayList<>();
			for (int i = 0; i + 2 < data.size(); i += 5) {
				if (!(data.get(i) instanceof GodotText.Call p)) break;
				double[] v = p.numbers();
				double lt = data.get(i + 1) instanceof Double d ? d : 0, rt = data.get(i + 2) instanceof Double d ? d : 0;
				if (v.length >= 2) pts.add(new double[] {v[0], v[1], lt, rt});
			}
			if (pts.isEmpty()) return null;
			pts.sort((a, b) -> Double.compare(a[0], b[0]));
			double[] x = new double[pts.size()], y = new double[pts.size()], l = new double[pts.size()], r = new double[pts.size()];
			for (int i = 0; i < x.length; i++) { x[i] = pts.get(i)[0]; y[i] = pts.get(i)[1]; l[i] = pts.get(i)[2]; r[i] = pts.get(i)[3]; }
			return new Curve(x, y, l, r);
		}
		/** Curve::sample: the Bézier between the two points round it */
		double sample(double at) {
			int n = x.length;
			if (n == 1 || at <= x[0]) return y[0];
			if (at >= x[n - 1]) return y[n - 1];
			int i = 0;
			while (i + 1 < n && x[i + 1] <= at) i++;
			if (i == n - 1) return y[i];
			double d = x[i + 1] - x[i];
			if (Math.abs(d) < 1e-9) return y[i + 1];
			double t = (at - x[i]) / d;
			d /= 3;
			double yac = y[i] + d * right[i], ybc = y[i + 1] - d * left[i + 1], o = 1 - t;
			return y[i] * o * o * o + yac * o * o * t * 3 + ybc * o * t * t * 3 + y[i + 1] * t * t * t;
		}
		/** Curve::sample_baked (the curve from 0 to 1 in 100 samples) */
		double baked(double at) {
			if (baked == null) {
				baked = new double[100];
				for (int i = 1; i < 99; i++) baked[i] = sample(i / 99.0);
				baked[0] = y[0]; baked[99] = y[y.length - 1];
			}
			double fi = at * 99;
			int i = (int) Math.floor(fi);
			if (i < 0) { i = 0; fi = 0; } else if (i >= 100) { i = 99; fi = 0; }
			if (i + 1 < 100) return baked[i] + (baked[i + 1] - baked[i]) * (fi - i);
			return baked[99];
		}
	}

	/** A Godot Gradient: colours at offsets (sorted), mixed straight between them (or held: interpolation_mode constant) */
	static final class Gradient {
		final double[] offsets; final int[] colours; final boolean constant;
		Gradient(double[] offsets, int[] colours, boolean constant) { this.offsets = offsets; this.colours = colours; this.constant = constant; }

		/** A Gradient resource (no offsets: black to white, as Godot makes a new one), or null */
		static Gradient of(GodotText.Section g) {
			if (g == null) return null;
			double[] offs = {0, 1};
			int[] cols = {0xff000000, 0xffffffff};
			if (g.props.get("offsets") instanceof GodotText.Call c) offs = c.numbers();
			if (g.props.get("colors") instanceof GodotText.Call c) {
				double[] n = c.numbers();
				cols = new int[n.length / 4];
				for (int i = 0; i < cols.length; i++) cols[i] = argb(n[i * 4], n[i * 4 + 1], n[i * 4 + 2], n[i * 4 + 3]);
			}
			int stops = Math.min(offs.length, cols.length);
			if (stops == 0) return null;
			Integer[] order = new Integer[stops];
			for (int i = 0; i < stops; i++) order[i] = i;
			final double[] o = offs;
			Arrays.sort(order, (a, b) -> Double.compare(o[a], o[b]));
			double[] so = new double[stops]; int[] sc = new int[stops];
			for (int i = 0; i < stops; i++) { so[i] = offs[order[i]]; sc[i] = cols[order[i]]; }
			return new Gradient(so, sc, g.props.get("interpolation_mode") instanceof Double d && d == 1);
		}
		/** The colour of its point i (Gradient::get_color) */
		int colour(int i) { return colours[Math.max(0, Math.min(colours.length - 1, i))]; }
		/** Gradient::get_color_at_offset */
		int at(double t) {
			int n = offsets.length;
			if (t <= offsets[0]) return colours[0];
			if (t >= offsets[n - 1]) return colours[n - 1];
			int i = 0;
			while (i + 1 < n && offsets[i + 1] < t) i++;
			if (constant) return colours[i];
			double f = offsets[i + 1] == offsets[i] ? 0 : (t - offsets[i]) / (offsets[i + 1] - offsets[i]);
			int a = colours[i], b = colours[i + 1], r = 0;
			for (int sh = 0; sh < 32; sh += 8) r |= (int) Math.round(((a >>> sh) & 255) * (1 - f) + ((b >>> sh) & 255) * f) << sh;
			return r;
		}
		private static int argb(double r, double g, double b, double a) { return c255(a) << 24 | c255(r) << 16 | c255(g) << 8 | c255(b); }
		private static int c255(double v) { return (int) Math.round(Math.max(0, Math.min(1, Double.isNaN(v) ? 0 : v)) * 255); }
	}
}
