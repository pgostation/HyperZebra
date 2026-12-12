import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * What a Godot Polygon2D with a texture shows, as Godot draws it (GODOT-INTEROP-SPEC-ja.md §9.2): the texture laid on the
 * polygon by its uv (texture pixels) or, when it has none, by its points, through texture_offset, texture_rotation and
 * texture_scale; each triangle of the polygon (or of its polygons, the lists of points a skinned polygon is cut into) taking
 * its part of the texture; the texture repeated, mirrored or held at its edge pixels as texture_repeat says, read smooth or
 * by the nearest pixel as texture_filter says, and tinted by the polygon's color. Also the pictures of the textures Godot
 * makes from a Gradient (GradientTexture2D, GradientTexture1D).
 */
final class GodotPolygons {
	private GodotPolygons() {}

	/** How a texture is read past its edges: held at its edge pixels (Godot's texture_repeat disabled), repeated, mirrored */
	static final int CLAMP = 0, REPEAT = 1, MIRROR = 2;

	/**
	 * The picture of a textured polygon: w × h pixels whose pixel (i, j) is the point (x0 + i + ½, y0 + j + ½) of the
	 * polygon's space. pts are the points there (x, y, x, y…), uv the texture pixels each point shows; polys the lists of
	 * points to fill (null: all the points, one polygon). Where the uv are a plain (affine) map of the points the whole
	 * picture is filled (the shape's outline cuts it out); else each triangle gets its own part, a pixel and a half past its
	 * edges too unless polys are given (their edges are the picture's).
	 */
	static BufferedImage draw(double[] pts, double[] uv, List<int[]> polys, BufferedImage tex, int repeat, boolean smooth, int tint, double x0, double y0, int w, int h) {
		int tw = tex.getWidth(), th = tex.getHeight();
		int[] texel = tex.getRGB(0, 0, tw, th, null, 0, tw);
		int[] out = new int[w * h];
		double[] m = polys == null ? affine(pts, uv) : null;
		if (m != null) {
			for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
				double x = x0 + i + 0.5, y = y0 + j + 0.5;
				out[j * w + i] = EngineMaps2D.times(sample(texel, tw, th, m[0] * x + m[1] * y + m[2], m[3] * x + m[4] * y + m[5], repeat, smooth), tint);
			}
		} else {
			List<int[]> lists = polys;
			if (lists == null) { int[] all = new int[pts.length / 2]; for (int k = 0; k < all.length; k++) all[k] = k; lists = List.of(all); }
			double margin = polys == null ? 1.5 : 0;
			byte[] got = new byte[w * h]; // 2: inside a triangle, 1: within its margin
			for (int[] list : lists) {
				int[] tri = triangles(pts, list);
				for (int k = 0; k + 2 < tri.length; k += 3) fill(out, got, w, h, pts, uv, tri[k], tri[k + 1], tri[k + 2], texel, tw, th, repeat, smooth, tint, x0, y0, margin);
			}
		}
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, w, h, out, 0, w);
		return img;
	}

	/** One triangle's pixels: uv taken across it (and a margin past it, where no triangle has drawn); a later triangle over an earlier one */
	private static void fill(int[] out, byte[] got, int w, int h, double[] p, double[] uv, int a, int b, int c, int[] texel, int tw, int th,
			int repeat, boolean smooth, int tint, double x0, double y0, double margin) {
		double ax = p[a * 2], ay = p[a * 2 + 1], bx = p[b * 2], by = p[b * 2 + 1], cx = p[c * 2], cy = p[c * 2 + 1];
		double area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
		if (Math.abs(area) < 1e-9) return;
		double s = Math.signum(area);
		double lab = Math.hypot(bx - ax, by - ay), lbc = Math.hypot(cx - bx, cy - by), lca = Math.hypot(ax - cx, ay - cy);
		int i0 = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx)) - margin - x0)), i1 = Math.min(w - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx)) + margin - x0));
		int j0 = Math.max(0, (int) Math.floor(Math.min(ay, Math.min(by, cy)) - margin - y0)), j1 = Math.min(h - 1, (int) Math.ceil(Math.max(ay, Math.max(by, cy)) + margin - y0));
		for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
			double x = x0 + i + 0.5, y = y0 + j + 0.5;
			// (each edge's side, as a distance: ≥ 0 inside)
			double eA = s * ((cx - bx) * (y - by) - (cy - by) * (x - bx)), eB = s * ((ax - cx) * (y - cy) - (ay - cy) * (x - cx)), eC = s * ((bx - ax) * (y - ay) - (by - ay) * (x - ax));
			double dA = eA / lbc, dB = eB / lca, dC = eC / lab;
			int q = dA >= 0 && dB >= 0 && dC >= 0 ? 2 : dA >= -margin && dB >= -margin && dC >= -margin && margin > 0 ? 1 : 0;
			int at = j * w + i;
			if (q == 0 || q < got[at] || q == 1 && got[at] == 1) continue;
			got[at] = (byte) q;
			double la = eA / Math.abs(area), lb = eB / Math.abs(area), lc = eC / Math.abs(area);
			double u = la * uv[a * 2] + lb * uv[b * 2] + lc * uv[c * 2], v = la * uv[a * 2 + 1] + lb * uv[b * 2 + 1] + lc * uv[c * 2 + 1];
			out[at] = EngineMaps2D.times(sample(texel, tw, th, u, v, repeat, smooth), tint);
		}
	}

	/** The affine map {a, b, c, d, e, f} (u = a x + b y + c, v = d x + e y + f) the uv are of the points, or null when they are not one */
	static double[] affine(double[] p, double[] uv) {
		int n = Math.min(p.length, uv.length) / 2;
		if (n < 3) return null;
		// (three points far apart: the first, the farthest from it, the farthest from the line through those two)
		int bi = 0, bj = 0, bk = 0; double far = -1, best = -1;
		for (int j = 1; j < n; j++) { double d = Math.hypot(p[j * 2] - p[0], p[j * 2 + 1] - p[1]); if (d > far) { far = d; bj = j; } }
		for (int k = 1; k < n; k++) {
			double a = Math.abs((p[bj * 2] - p[0]) * (p[k * 2 + 1] - p[1]) - (p[bj * 2 + 1] - p[1]) * (p[k * 2] - p[0]));
			if (a > best) { best = a; bk = k; }
		}
		if (bj == 0 || bk == 0 || bk == bj || best < 1e-6 * Math.max(1, far * far)) return null;
		double x1 = p[bi * 2], y1 = p[bi * 2 + 1], x2 = p[bj * 2], y2 = p[bj * 2 + 1], x3 = p[bk * 2], y3 = p[bk * 2 + 1];
		double det = (x2 - x1) * (y3 - y1) - (x3 - x1) * (y2 - y1);
		double[] m = new double[6];
		for (int r = 0; r < 2; r++) {
			double u1 = uv[bi * 2 + r], u2 = uv[bj * 2 + r], u3 = uv[bk * 2 + r];
			double a = ((u2 - u1) * (y3 - y1) - (u3 - u1) * (y2 - y1)) / det, b = ((x2 - x1) * (u3 - u1) - (x3 - x1) * (u2 - u1)) / det;
			m[r * 3] = a; m[r * 3 + 1] = b; m[r * 3 + 2] = u1 - a * x1 - b * y1;
		}
		for (int i = 0; i < n; i++) {
			double x = p[i * 2], y = p[i * 2 + 1];
			if (Math.abs(m[0] * x + m[1] * y + m[2] - uv[i * 2]) > 0.05 || Math.abs(m[3] * x + m[4] * y + m[5] - uv[i * 2 + 1]) > 0.05) return null;
		}
		return m;
	}

	/** A polygon (the points list names, in order) cut into triangles by ear clipping: three point numbers each */
	static int[] triangles(double[] p, int[] list) {
		int n = list.length;
		if (n < 3) return new int[0];
		List<Integer> v = new ArrayList<>(n);
		for (int i : list) if (i >= 0 && i * 2 + 1 < p.length) v.add(i);
		double area = 0;
		for (int i = 0; i < v.size(); i++) { int a = v.get(i), b = v.get((i + 1) % v.size()); area += p[a * 2] * p[b * 2 + 1] - p[b * 2] * p[a * 2 + 1]; }
		double s = area >= 0 ? 1 : -1;
		int[] out = new int[Math.max(0, (v.size() - 2) * 3)];
		int at = 0, guard = 0;
		while (v.size() > 3 && guard++ < n * n + 10) {
			boolean cut = false;
			for (int i = 0; i < v.size(); i++) {
				int a = v.get((i + v.size() - 1) % v.size()), b = v.get(i), c = v.get((i + 1) % v.size());
				double cross = (p[b * 2] - p[a * 2]) * (p[c * 2 + 1] - p[a * 2 + 1]) - (p[b * 2 + 1] - p[a * 2 + 1]) * (p[c * 2] - p[a * 2]);
				if (cross * s <= 1e-12) continue; // (a reflex or flat corner: not an ear)
				boolean empty = true;
				for (int k : v) {
					if (k == a || k == b || k == c) continue;
					if (inside(p, a, b, c, k, s)) { empty = false; break; }
				}
				if (!empty) continue;
				out[at++] = a; out[at++] = b; out[at++] = c;
				v.remove(i);
				cut = true;
				break;
			}
			if (!cut) break;
		}
		// (what is left: a fan, for a polygon that crosses itself)
		for (int i = 1; i + 1 < v.size() && at + 3 <= out.length; i++) { out[at++] = v.get(0); out[at++] = v.get(i); out[at++] = v.get(i + 1); }
		return at == out.length ? out : Arrays.copyOf(out, at);
	}
	private static boolean inside(double[] p, int a, int b, int c, int k, double s) {
		double x = p[k * 2], y = p[k * 2 + 1];
		double d1 = s * ((p[b * 2] - p[a * 2]) * (y - p[a * 2 + 1]) - (p[b * 2 + 1] - p[a * 2 + 1]) * (x - p[a * 2]));
		double d2 = s * ((p[c * 2] - p[b * 2]) * (y - p[b * 2 + 1]) - (p[c * 2 + 1] - p[b * 2 + 1]) * (x - p[b * 2]));
		double d3 = s * ((p[a * 2] - p[c * 2]) * (y - p[c * 2 + 1]) - (p[a * 2 + 1] - p[c * 2 + 1]) * (x - p[c * 2]));
		return d1 >= 0 && d2 >= 0 && d3 >= 0;
	}

	/** The texture's colour at (u, v) (texture pixels): the nearest pixel, or the four round it mixed */
	static int sample(int[] px, int w, int h, double u, double v, int repeat, boolean smooth) {
		if (!smooth) return px[wrap((int) Math.floor(v), h, repeat) * w + wrap((int) Math.floor(u), w, repeat)];
		double fu = u - 0.5, fv = v - 0.5;
		int iu = (int) Math.floor(fu), iv = (int) Math.floor(fv);
		double tu = fu - iu, tv = fv - iv;
		int u0 = wrap(iu, w, repeat), u1 = wrap(iu + 1, w, repeat), v0 = wrap(iv, h, repeat), v1 = wrap(iv + 1, h, repeat);
		int c00 = px[v0 * w + u0], c10 = px[v0 * w + u1], c01 = px[v1 * w + u0], c11 = px[v1 * w + u1];
		// (mixed premultiplied, so a clear pixel's colour does not bleed in)
		double a = 0, r = 0, g = 0, b = 0;
		double[] wt = {(1 - tu) * (1 - tv), tu * (1 - tv), (1 - tu) * tv, tu * tv};
		int[] cs = {c00, c10, c01, c11};
		for (int k = 0; k < 4; k++) {
			double ca = (cs[k] >>> 24) / 255.0 * wt[k];
			a += ca; r += ((cs[k] >> 16) & 255) * ca; g += ((cs[k] >> 8) & 255) * ca; b += (cs[k] & 255) * ca;
		}
		if (a <= 0) return 0;
		return (int) Math.round(a * 255) << 24 | (int) Math.round(r / a) << 16 | (int) Math.round(g / a) << 8 | (int) Math.round(b / a);
	}
	private static int wrap(int i, int n, int repeat) {
		if (repeat == REPEAT) return Math.floorMod(i, n);
		if (repeat == MIRROR) { int m = Math.floorMod(i, 2 * n); return m < n ? m : 2 * n - 1 - m; }
		return Math.max(0, Math.min(n - 1, i));
	}

	// ------------------------------------------------------------------------------------------------ textures of a Gradient

	/**
	 * The picture of a GradientTexture2D (its width × height, the gradient laid linear, radial or square from fill_from to
	 * fill_to, held, repeated or mirrored past them) or GradientTexture1D (the gradient across its width), or null for
	 * another type. sub: the scene's sub resources (its Gradient).
	 */
	static BufferedImage gradient(GodotText.Section tex, Map<String, GodotText.Section> sub) {
		String type = tex.attr("type");
		boolean two = "GradientTexture2D".equals(type);
		if (!two && !"GradientTexture1D".equals(type)) return null;
		Object gv = tex.props.get("gradient");
		GodotText.Section g = gv instanceof GodotText.Call c && c.name.equals("SubResource") ? sub.get(c.first()) : null;
		double[] offs = {0, 1};
		int[] cols = {0xff000000, 0xffffffff};
		boolean constant = false;
		if (g != null) {
			if (g.props.get("offsets") instanceof GodotText.Call c) offs = c.numbers();
			if (g.props.get("colors") instanceof GodotText.Call c) {
				double[] n = c.numbers();
				cols = new int[n.length / 4];
				for (int i = 0; i < cols.length; i++) cols[i] = argb(n[i * 4], n[i * 4 + 1], n[i * 4 + 2], n[i * 4 + 3]);
			}
			constant = g.props.get("interpolation_mode") instanceof Double d && d == 1;
		}
		int stops = Math.min(offs.length, cols.length);
		Integer[] order = new Integer[stops];
		for (int i = 0; i < stops; i++) order[i] = i;
		final double[] o = offs;
		Arrays.sort(order, (a, b) -> Double.compare(o[a], o[b]));
		double[] so = new double[stops]; int[] sc = new int[stops];
		for (int i = 0; i < stops; i++) { so[i] = offs[order[i]]; sc[i] = cols[order[i]]; }
		int w = Math.max(1, Math.min(4096, (int) num(tex.props.get("width"), two ? 64 : 256))), h = two ? Math.max(1, Math.min(4096, (int) num(tex.props.get("height"), 64))) : 1;
		int fill = (int) num(tex.props.get("fill"), 0), rep = (int) num(tex.props.get("repeat"), 0);
		double[] from = vec(tex.props.get("fill_from"), 0, 0), to = vec(tex.props.get("fill_to"), 1, 0);
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
			double ofs;
			if (!two) ofs = w > 1 ? (double) x / (w - 1) : 0;
			else {
				double px = w > 1 ? (double) x / (w - 1) : 0, py = h > 1 ? (double) y / (h - 1) : 0;
				double dx = to[0] - from[0], dy = to[1] - from[1], len = Math.hypot(dx, dy);
				if (len == 0) ofs = 0;
				else if (fill == 1) ofs = Math.hypot(px - from[0], py - from[1]) / len;
				else if (fill == 2) ofs = Math.max(Math.abs(px - from[0]), Math.abs(py - from[1])) / Math.max(Math.abs(dx), Math.abs(dy));
				else ofs = ((px - from[0]) * dx + (py - from[1]) * dy) / (len * len);
				if (rep == 1) { ofs = ofs % 1.0; if (ofs < 0) ofs += 1; }
				else if (rep == 2) { ofs = Math.abs(ofs) % 2.0; if (ofs > 1) ofs = 2 - ofs; }
				else ofs = Math.max(0, Math.min(1, ofs));
			}
			img.setRGB(x, y, colourAt(so, sc, ofs, constant));
		}
		return img;
	}
	private static int colourAt(double[] offs, int[] cols, double t, boolean constant) {
		int n = offs.length;
		if (n == 0) return 0xff000000;
		if (t <= offs[0]) return cols[0];
		if (t >= offs[n - 1]) return cols[n - 1];
		int i = 0;
		while (i + 1 < n && offs[i + 1] < t) i++;
		if (constant) return cols[i];
		double f = offs[i + 1] == offs[i] ? 0 : (t - offs[i]) / (offs[i + 1] - offs[i]);
		int a = cols[i], b = cols[i + 1], r = 0;
		for (int sh = 0; sh < 32; sh += 8) r |= (int) Math.round(((a >>> sh) & 255) * (1 - f) + ((b >>> sh) & 255) * f) << sh;
		return r;
	}
	private static int argb(double r, double g, double b, double a) { return c255(a) << 24 | c255(r) << 16 | c255(g) << 8 | c255(b); }
	private static int c255(double v) { return (int) Math.round(Math.max(0, Math.min(1, Double.isNaN(v) ? 0 : v)) * 255); }
	private static double num(Object v, double def) { return v instanceof Double d ? d : def; }
	private static double[] vec(Object v, double x, double y) {
		if (v instanceof GodotText.Call c) { double[] n = c.numbers(); if (n.length >= 2) return new double[]{n[0], n[1]}; }
		return new double[]{x, y};
	}
}
