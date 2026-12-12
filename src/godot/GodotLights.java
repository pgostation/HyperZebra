import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Godot's 2D lighting of the scene's own canvas (GODOT-INTEROP-SPEC-ja.md §9.2), drawn into the pictures that come in: what
 * a node shows times the light where it is, the CanvasModulate's colour (white without one) with each light's added
 * (PointLight2D: its texture, centred on it, moved by its offset and scaled by its texture_scale and the node; its colour
 * times its energy; DirectionalLight2D: everywhere), taken away (blend_mode subtract) or mixed in; a light that casts shadows
 * reaches no further than the edges of the occluders (LightOccluder2D) its shadow_item_cull_mask takes (one inside a
 * closed occluder lights only its inside, as Godot does). A light reaches a
 * node whose light_mask shares a bit with its range_item_cull_mask. A picture with a normal map (a CanvasTexture's) takes
 * each light by how much its normal faces it (the light's height above the stage, 0 by default, Godot's way), and a
 * specular map's shine besides. Brighter than white is kept until the colour is drawn:
 * a colour times light over 1 is held at 1 as Godot holds it. The light is where Godot has it when the scene opens: it is
 * not moved with the sprites or the lights afterwards.
 */
final class GodotLights implements EngineMaps2D.CanvasLights {
	/** One light: the stage place of its texture's pixels (null: everywhere, a DirectionalLight2D), its colour times its energy */
	static final class Light {
		BufferedImage texture; int[] texels; AffineTransform toStage, toTexture;
		double r, g, b, a = 1;
		int mode; // 0 add, 1 subtract, 2 mix
		int itemMask = 1, shadowMask = 1;
		boolean shadows;
		double[] shadowColour = {0, 0, 0, 0};
		/** How far its shadows' edges are softened (stage pixels; 0: hard, shadow_filter none) */
		double softness;
		double x, y; // (where it shines from)
		double height; // (above the stage, for normal maps: a PointLight2D's pixels, a DirectionalLight2D's 0 to 1)
		double dx, dy = 1; // (a DirectionalLight2D: the way it shines)
		double[] bounds; // (stage rectangle it reaches: x0, y0, x1, y1; null: everywhere)
	}

	/** A CanvasTexture's maps for a picture: its normal map, its specular map (or null), the specular colour and shininess */
	static final class Surface { BufferedImage normal, specular; double[] specularColour = {1, 1, 1}; double shininess = 1; }

	/** An occluder's outline on the stage (x, y…), whether closed, its occluder_light_mask */
	static final class Occluder { double[] pts; boolean closed = true; int mask = 1; }

	/** The CanvasModulate's colour (r, g, b, 0 to 1) */
	double[] ambient = {1, 1, 1};
	final List<Light> lights = new ArrayList<>();
	final List<Occluder> occluders = new ArrayList<>();
	boolean smooth = true;

	/** Whether anything is lit other than white light (a CanvasModulate or a light) */
	boolean lights() { return !lights.isEmpty() || ambient[0] != 1 || ambient[1] != 1 || ambient[2] != 1; }

	/** A PointLight2D: its texture's w × h pixels centred at its offset, scaled by scale, put on the stage by its node's transform */
	Light point(BufferedImage tex, AffineTransform node, double[] offset, double scale) {
		Light l = new Light();
		l.texture = tex;
		int w = tex.getWidth(), h = tex.getHeight();
		l.texels = tex.getRGB(0, 0, w, h, null, 0, w);
		l.toStage = new AffineTransform(node);
		l.toStage.scale(scale, scale);
		l.toStage.translate(-w / 2.0 + offset[0], -h / 2.0 + offset[1]);
		try { l.toTexture = l.toStage.createInverse(); } catch (NoninvertibleTransformException e) { return null; }
		java.awt.geom.Rectangle2D r = l.toStage.createTransformedShape(new java.awt.Rectangle(w, h)).getBounds2D();
		l.bounds = new double[] {r.getMinX(), r.getMinY(), r.getMaxX(), r.getMaxY()};
		l.x = node.getTranslateX(); l.y = node.getTranslateY();
		lights.add(l);
		return l;
	}

	/** A DirectionalLight2D: the same light everywhere (no shadows here) */
	Light everywhere() { Light l = new Light(); lights.add(l); return l; }

	/**
	 * The light on the stage rectangle (x0, y0, w × h pixels; a pixel's centre at x0 + i + ½) for a node of light_mask mask:
	 * r, g, b for each pixel
	 */
	float[] map(int x0, int y0, int w, int h, int mask) {
		float[] out = new float[w * h * 3];
		for (int i = 0; i < w * h; i++) { out[i * 3] = (float) ambient[0]; out[i * 3 + 1] = (float) ambient[1]; out[i * 3 + 2] = (float) ambient[2]; }
		for (Light l : lights) {
			if ((l.itemMask & mask) == 0) continue;
			int i0 = 0, j0 = 0, i1 = w, j1 = h;
			if (l.bounds != null) {
				i0 = Math.max(0, (int) Math.floor(l.bounds[0] - x0)); j0 = Math.max(0, (int) Math.floor(l.bounds[1] - y0));
				i1 = Math.min(w, (int) Math.ceil(l.bounds[2] - x0)); j1 = Math.min(h, (int) Math.ceil(l.bounds[3] - y0));
				if (i0 >= i1 || j0 >= j1) continue;
			}
			Shade shade = new Shade(l, x0 + i0, y0 + j0, i1 - i0, j1 - j0);
			double[] p = new double[2], v = new double[4];
			for (int j = j0; j < j1; j++) for (int i = i0; i < i1; i++) {
				if (!value(l, x0 + i + 0.5, y0 + j + 0.5, shade, p, v)) continue;
				int at = (j * w + i) * 3;
				if (l.mode == 1) { out[at] -= v[0] * v[3]; out[at + 1] -= v[1] * v[3]; out[at + 2] -= v[2] * v[3]; }
				else if (l.mode == 2) { out[at] += (v[0] - out[at]) * v[3]; out[at + 1] += (v[1] - out[at + 1]) * v[3]; out[at + 2] += (v[2] - out[at + 2]) * v[3]; }
				else { out[at] += v[0] * v[3]; out[at + 1] += v[1] * v[3]; out[at + 2] += v[2] * v[3]; }
			}
		}
		return out;
	}

	/** A light's shadows on a stage rectangle (null: none there) */
	private final class Shade {
		final byte[] px; final int x0, y0, w, h;
		Shade(Light l, int x0, int y0, int w, int h) {
			this.x0 = x0; this.y0 = y0; this.w = w; this.h = h;
			px = l.shadows && l.bounds != null && w > 0 && h > 0 ? shadows(l, x0, y0, w, h) : null;
		}
		/** How much a stage point is in shadow, 0 to 1 */
		double at(double x, double y) {
			if (px == null) return 0;
			int i = (int) Math.floor(x) - x0, j = (int) Math.floor(y) - y0;
			return i < 0 || j < 0 || i >= w || j >= h ? 0 : (px[j * w + i] & 255) / 255.0;
		}
	}

	/** A light at a stage point (r, g, b, a in v; p: room for a point): false where it does not reach */
	private boolean value(Light l, double x, double y, Shade shade, double[] p, double[] v) {
		v[0] = l.r; v[1] = l.g; v[2] = l.b; v[3] = l.a;
		if (l.texture != null) {
			int tw = l.texture.getWidth(), th = l.texture.getHeight();
			p[0] = x; p[1] = y;
			l.toTexture.transform(p, 0, p, 0, 1);
			if (p[0] < 0 || p[1] < 0 || p[0] >= tw || p[1] >= th) return false;
			int t = GodotPolygons.sample(l.texels, tw, th, p[0], p[1], GodotPolygons.CLAMP, smooth);
			v[0] *= ((t >> 16) & 255) / 255.0; v[1] *= ((t >> 8) & 255) / 255.0; v[2] *= (t & 255) / 255.0; v[3] *= (t >>> 24) / 255.0;
		}
		double f = shade == null ? 0 : shade.at(x, y);
		if (f > 0) {
			// (in its shadow: the light becomes its shadow_color, at a soft edge partly)
			for (int k = 0; k < 4; k++) v[k] += (l.shadowColour[k] - v[k]) * f;
		}
		return true;
	}

	/** Where a light's occluders shade the rectangle (1 a pixel in shadow): each edge's shadow, from it away from the light */
	private byte[] shadows(Light l, int x0, int y0, int w, int h) {
		BufferedImage mask = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
		java.awt.Graphics2D g = mask.createGraphics();
		g.translate(-x0, -y0);
		g.setColor(java.awt.Color.WHITE);
		double far = 4 * (Math.hypot(w, h) + Math.hypot(l.x - x0, l.y - y0)) + 1;
		boolean any = false;
		for (Occluder o : occluders) {
			if ((o.mask & l.shadowMask) == 0) continue;
			int n = o.pts.length / 2;
			for (int k = 0; k < (o.closed ? n : n - 1); k++) {
				double ax = o.pts[k * 2], ay = o.pts[k * 2 + 1], bx = o.pts[(k + 1) % n * 2], by = o.pts[(k + 1) % n * 2 + 1];
				double da = Math.hypot(ax - l.x, ay - l.y), db = Math.hypot(bx - l.x, by - l.y);
				if (da < 1e-9 || db < 1e-9) continue;
				Path2D.Double q = new Path2D.Double();
				q.moveTo(ax, ay); q.lineTo(bx, by);
				q.lineTo(bx + (bx - l.x) / db * far, by + (by - l.y) / db * far);
				q.lineTo(ax + (ax - l.x) / da * far, ay + (ay - l.y) / da * far);
				q.closePath();
				g.fill(q);
				any = true;
			}
		}
		g.dispose();
		if (!any) return null;
		byte[] px = ((java.awt.image.DataBufferByte) mask.getRaster().getDataBuffer()).getData();
		int r = (int) Math.round(l.softness);
		if (r > 0) for (int pass = 0; pass < 2; pass++) { blur(px, w, h, r, true); blur(px, w, h, r, false); } // (a box twice: near a Gaussian, as Godot's PCF looks)
		return px;
	}

	/** A box blur of radius r across (or down) a w × h mask */
	private static void blur(byte[] px, int w, int h, int r, boolean across) {
		int n = across ? w : h, lines = across ? h : w;
		int[] line = new int[n];
		for (int k = 0; k < lines; k++) {
			for (int i = 0; i < n; i++) line[i] = px[across ? k * w + i : i * w + k] & 255;
			int sum = 0;
			for (int i = -r; i <= r; i++) sum += line[Math.max(0, Math.min(n - 1, i))];
			for (int i = 0; i < n; i++) {
				px[across ? k * w + i : i * w + k] = (byte) ((sum + r) / (2 * r + 1));
				sum += line[Math.min(n - 1, i + r + 1)] - line[Math.max(0, i - r)];
			}
		}
	}

	/** The light where a point of the stage is (r, g, b), for a node of light_mask mask */
	float[] at(double x, double y, int mask) { return map((int) Math.floor(x), (int) Math.floor(y), 1, 1, mask); }

	/**
	 * A picture lit: each pixel's colour times the light at its place on the stage (toStage: the picture's pixels there),
	 * held at 1; its alpha kept
	 */
	@Override public BufferedImage bake(BufferedImage img, AffineTransform toStage, int mask) { return bake(img, toStage, mask, null); }

	/** A picture lit, with its CanvasTexture's maps (surface; null: none) */
	BufferedImage bake(BufferedImage img, AffineTransform toStage, int mask, Surface surface) {
		int w = img.getWidth(), h = img.getHeight();
		java.awt.geom.Rectangle2D r = toStage.createTransformedShape(new java.awt.Rectangle(w, h)).getBounds2D();
		int x0 = (int) Math.floor(r.getMinX()), y0 = (int) Math.floor(r.getMinY());
		int mw = Math.max(1, (int) Math.ceil(r.getMaxX()) - x0), mh = Math.max(1, (int) Math.ceil(r.getMaxY()) - y0);
		if ((long) mw * mh > 1 << 25) return img;
		if (surface != null && surface.normal != null) return shaded(img, toStage, mask, surface, x0, y0, mw, mh);
		float[] light = map(x0, y0, mw, mh, mask);
		int[] px = img.getRGB(0, 0, w, h, null, 0, w);
		boolean straight = toStage.getShearX() == 0 && toStage.getShearY() == 0 && toStage.getScaleX() == 1 && toStage.getScaleY() == 1;
		double[] p = new double[2];
		for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
			int c = px[j * w + i];
			if ((c >>> 24) == 0) continue;
			int mx, my;
			if (straight) { mx = (int) Math.floor(toStage.getTranslateX() + i) - x0; my = (int) Math.floor(toStage.getTranslateY() + j) - y0; }
			else { p[0] = i + 0.5; p[1] = j + 0.5; toStage.transform(p, 0, p, 0, 1); mx = (int) Math.floor(p[0]) - x0; my = (int) Math.floor(p[1]) - y0; }
			mx = Math.max(0, Math.min(mw - 1, mx)); my = Math.max(0, Math.min(mh - 1, my));
			int at = (my * mw + mx) * 3;
			px[j * w + i] = times(c, light[at], light[at + 1], light[at + 2]);
		}
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		out.setRGB(0, 0, w, h, px, 0, w);
		return out;
	}

	/**
	 * A picture with a normal map lit as Godot's canvas shader lights it: each pixel's colour times the CanvasModulate's,
	 * then each light's colour times the colour times how much the normal faces the light (and a specular map's Blinn shine)
	 */
	private BufferedImage shaded(BufferedImage img, AffineTransform toStage, int mask, Surface s, int x0, int y0, int mw, int mh) {
		int w = img.getWidth(), h = img.getHeight();
		int[] px = img.getRGB(0, 0, w, h, null, 0, w);
		int nw = s.normal.getWidth(), nh = s.normal.getHeight();
		int[] nm = s.normal.getRGB(0, 0, nw, nh, null, 0, nw);
		int sw = s.specular == null ? 0 : s.specular.getWidth(), sh = s.specular == null ? 0 : s.specular.getHeight();
		int[] sp = s.specular == null ? null : s.specular.getRGB(0, 0, sw, sh, null, 0, sw);
		List<Light> ls = new ArrayList<>();
		List<Shade> shades = new ArrayList<>();
		for (Light l : lights) {
			if ((l.itemMask & mask) == 0) continue;
			ls.add(l);
			shades.add(new Shade(l, x0, y0, mw, mh));
		}
		// (the picture's axes on the stage: its normals turn and flip with them)
		double ax = toStage.getScaleX(), ay = toStage.getShearY(), bx = toStage.getShearX(), by = toStage.getScaleY();
		double la = Math.hypot(ax, ay), lb = Math.hypot(bx, by);
		if (la > 0) { ax /= la; ay /= la; }
		if (lb > 0) { bx /= lb; by /= lb; }
		double[] p = new double[2], q = new double[2], v = new double[4];
		for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
			int c = px[j * w + i];
			if ((c >>> 24) == 0) continue;
			p[0] = i + 0.5; p[1] = j + 0.5;
			toStage.transform(p, 0, p, 0, 1);
			int t = nm[Math.min(nh - 1, j * nh / h) * nw + Math.min(nw - 1, i * nw / w)];
			double nx = ((t >> 16) & 255) / 127.5 - 1, ny = ((t >> 8) & 255) / 127.5 - 1; // (green down the stage, as Godot lights it)
			double nz = Math.sqrt(Math.max(0, 1 - nx * nx - ny * ny));
			double sx = ax * nx + bx * ny, sy = ay * nx + by * ny;
			double br = ((c >> 16) & 255) / 255.0, bg = ((c >> 8) & 255) / 255.0, bb = (c & 255) / 255.0;
			double r = br * ambient[0], g = bg * ambient[1], b = bb * ambient[2];
			// (its specular map, white without one, times the specular colour and shininess: shininess 1 shines next to nothing)
			int st = sp == null ? 0xffffffff : sp[Math.min(sh - 1, j * sh / h) * sw + Math.min(sw - 1, i * sw / w)];
			double[] spec = {((st >> 16) & 255) / 255.0 * s.specularColour[0], ((st >> 8) & 255) / 255.0 * s.specularColour[1], (st & 255) / 255.0 * s.specularColour[2], (st >>> 24) / 255.0 * s.shininess};
			for (int k = 0; k < ls.size(); k++) {
				Light l = ls.get(k);
				if (!value(l, p[0], p[1], shades.get(k), q, v)) continue;
				double lx, ly, lz;
				if (l.texture == null) { lx = -l.dx * (1 - l.height); ly = -l.dy * (1 - l.height); lz = l.height; }
				else { lx = l.x - p[0]; ly = l.y - p[1]; lz = l.height; }
				double len = Math.sqrt(lx * lx + ly * ly + lz * lz);
				if (len < 1e-9) continue;
				lx /= len; ly /= len; lz /= len;
				double d = Math.max(0, sx * lx + sy * ly + nz * lz);
				double cr = v[0] * br * d, cg = v[1] * bg * d, cb = v[2] * bb * d;
				{
					// (Blinn: the view straight down at the stage)
					double hx = lx, hy = ly, hz = lz + 1, hl = Math.sqrt(hx * hx + hy * hy + hz * hz);
					double nh2 = Math.max(0, (sx * hx + sy * hy + nz * hz) / hl), nv = Math.max(0, nz);
					double e = Math.pow(2, 15 * spec[3] + 1) * 0.25;
					double blinn = Math.pow(nh2, e) * (e + 8) / (8 * Math.PI);
					double f = blinn / Math.max(4 * nv * d, 0.75);
					cr += spec[0] * v[0] * f; cg += spec[1] * v[1] * f; cb += spec[2] * v[2] * f;
				}
				if (l.mode == 1) { r -= cr * v[3]; g -= cg * v[3]; b -= cb * v[3]; }
				else if (l.mode == 2) { r += (cr - r) * v[3]; g += (cg - g) * v[3]; b += (cb - b) * v[3]; }
				else { r += cr * v[3]; g += cg * v[3]; b += cb * v[3]; }
			}
			px[j * w + i] = c & 0xff000000 | clamp((int) Math.round(r * 255)) << 16 | clamp((int) Math.round(g * 255)) << 8 | clamp((int) Math.round(b * 255));
		}
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		out.setRGB(0, 0, w, h, px, 0, w);
		return out;
	}

	/** A picture times one light (r, g, b), held at 1 */
	static BufferedImage times(BufferedImage img, float[] rgb) {
		int w = img.getWidth(), h = img.getHeight();
		int[] px = img.getRGB(0, 0, w, h, null, 0, w);
		for (int i = 0; i < px.length; i++) px[i] = times(px[i], rgb[0], rgb[1], rgb[2]);
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		out.setRGB(0, 0, w, h, px, 0, w);
		return out;
	}

	/** An ARGB colour times a light, held at 0 and 255 */
	static int times(int c, float r, float g, float b) {
		int cr = (int) Math.round(((c >> 16) & 255) * (double) r), cg = (int) Math.round(((c >> 8) & 255) * (double) g), cb = (int) Math.round((c & 255) * (double) b);
		return c & 0xff000000 | clamp(cr) << 16 | clamp(cg) << 8 | clamp(cb);
	}
	private static int clamp(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }
}
