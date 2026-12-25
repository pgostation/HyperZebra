import java.util.Random;

/**
 * The 3D picture's bloom (Post3D.bloom, the stack's bloom3D) gives the very same pixels as the plain way it was first
 * written (kept here as the reference): pictures with bright and dark parts, see-through pixels and odd sizes; radii under 9
 * (worked at full size) and wider (on a smaller picture), thresholds and strengths high and low, and 2 picture pixels a card
 * pixel. The faster bloom skips dark pixels and faint glow, reads the blur's columns in blocks and works on all cores.
 */
public class Post3DBloomTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) {
		Random rnd = new Random(11);
		int cases = 0;
		for (int[] size : new int[][]{{64, 48}, {161, 97}, {320, 180}, {1280, 720}})
			for (float radius : new float[]{2, 5, 8, 14, 30})
				for (float threshold : new float[]{0.2f, 0.7f, 0.95f})
					for (float strength : new float[]{0.4f, 1.5f}) {
						if (size[0] == 1280 && (radius != 5 && radius != 30 || threshold != 0.7f)) continue; // (the big one: a few)
						int w = size[0], h = size[1];
						int[] px = picture(rnd, w, h);
						int[] want = px.clone(), got = px.clone();
						reference(want, w, h, strength, threshold, radius);
						Post3D.bloom(got, w, h, strength, threshold, radius);
						for (int i = 0; i < px.length; i++)
							check(want[i] == got[i], "bloom " + w + "x" + h + " radius " + radius + " threshold " + threshold + " strength " + strength
								+ ": pixel " + (i % w) + "," + (i / w) + " is " + Integer.toHexString(got[i]) + ", not " + Integer.toHexString(want[i]));
						cases++;
					}
		System.out.println("Post3DBloomTest: OK (" + cases + " pictures)");
	}

	/** dark ground, a few lights of every colour, soft gradients, some see-through and half see-through parts */
	static int[] picture(Random rnd, int w, int h) {
		int[] px = new int[w * h];
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
			int v = (x * 7 + y * 3) % 90;
			int a = (x / 23 + y / 17) % 5 == 0 ? 0 : (x / 31 + y / 13) % 4 == 0 ? 128 : 255;
			px[y * w + x] = a << 24 | v << 16 | (v / 2) << 8 | (90 - v);
		}
		for (int k = 0; k < 12; k++) {
			int cx = rnd.nextInt(w), cy = rnd.nextInt(h), rad = 1 + rnd.nextInt(Math.max(2, w / 20));
			int c = 0xff000000 | rnd.nextInt(0x1000000) | 0x404040;
			for (int y = Math.max(0, cy - rad); y < Math.min(h, cy + rad); y++)
				for (int x = Math.max(0, cx - rad); x < Math.min(w, cx + rad); x++) px[y * w + x] = c;
		}
		return px;
	}

	// ================================================================== the plain way (Post3D.bloom as first written)

	static void reference(int[] px, int w, int h, float strength, float threshold, float radius) {
		int ds = Math.max(1, Math.round(radius / 6));
		int bw = (w + ds - 1) / ds, bh = (h + ds - 1) / ds;
		float[] r = new float[bw * bh], g = new float[bw * bh], b = new float[bw * bh];
		float knee = Math.max(1e-3f, 1 - threshold);
		for (int by = 0; by < bh; by++) for (int bx = 0; bx < bw; bx++) {
			int x0 = bx * ds, y0 = by * ds, x1 = Math.min(w, x0 + ds), y1 = Math.min(h, y0 + ds);
			float sr = 0, sg = 0, sb = 0;
			for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
				int p = px[y * w + x];
				float a = (p >>> 24) / 255f;
				if (a == 0) continue;
				float pr = (p >> 16 & 255) / 255f, pg = (p >> 8 & 255) / 255f, pb = (p & 255) / 255f;
				float l = Math.max(pr, Math.max(pg, pb));
				float k = (l - threshold) / knee;
				if (k <= 0) continue;
				k = Math.min(1, k) * a;
				sr += pr * k; sg += pg * k; sb += pb * k;
			}
			float n = (x1 - x0) * (y1 - y0);
			int i = by * bw + bx;
			r[i] = sr / n; g[i] = sg / n; b[i] = sb / n;
		}
		float sigma = Math.max(0.5f, radius / ds / 2);
		int box = Math.max(1, Math.round((float) Math.sqrt(12 * sigma * sigma / 3 + 1)));
		int half = box / 2;
		float[] t = new float[Math.max(bw, bh)], o = new float[Math.max(bw, bh)];
		for (float[] ch : new float[][]{r, g, b}) for (int pass = 0; pass < 3; pass++) {
			for (int y = 0; y < bh; y++) boxLine(ch, y * bw, 1, bw, half, t, o);
			for (int x = 0; x < bw; x++) boxLine(ch, x, bw, bh, half, t, o);
		}
		float s = strength;
		for (int y = 0; y < h; y++) {
			float fy = (y + 0.5f) / ds - 0.5f;
			int y0 = (int) Math.floor(fy);
			float ty = fy - y0;
			int ya = Math.max(0, Math.min(bh - 1, y0)), yb = Math.max(0, Math.min(bh - 1, y0 + 1));
			for (int x = 0; x < w; x++) {
				float fx = (x + 0.5f) / ds - 0.5f;
				int x0 = (int) Math.floor(fx);
				float tx = fx - x0;
				int xa = Math.max(0, Math.min(bw - 1, x0)), xb = Math.max(0, Math.min(bw - 1, x0 + 1));
				int i00 = ya * bw + xa, i10 = ya * bw + xb, i01 = yb * bw + xa, i11 = yb * bw + xb;
				float gr = s * lerp2(r, i00, i10, i01, i11, tx, ty), gg = s * lerp2(g, i00, i10, i01, i11, tx, ty), gb = s * lerp2(b, i00, i10, i01, i11, tx, ty);
				if (gr <= 0.002f && gg <= 0.002f && gb <= 0.002f) continue;
				gr = Math.min(1, gr); gg = Math.min(1, gg); gb = Math.min(1, gb);
				int p = px[y * w + x];
				float a = (p >>> 24) / 255f;
				float pr = (p >> 16 & 255) / 255f * a, pg = (p >> 8 & 255) / 255f * a, pb = (p & 255) / 255f * a;
				float ga = Math.max(gr, Math.max(gg, gb));
				float or = pr + gr - pr * gr, og = pg + gg - pg * gg, ob = pb + gb - pb * gb, oa = a + ga - a * ga;
				if (oa <= 0) continue;
				px[y * w + x] = byteOf(oa) << 24 | byteOf(or / oa) << 16 | byteOf(og / oa) << 8 | byteOf(ob / oa);
			}
		}
	}
	private static void boxLine(float[] ch, int start, int step, int n, int half, float[] t, float[] o) {
		for (int i = 0; i < n; i++) t[i] = ch[start + i * step];
		float sum = 0;
		for (int i = -half; i <= half; i++) sum += t[Math.max(0, Math.min(n - 1, i))];
		float inv = 1f / (2 * half + 1);
		for (int i = 0; i < n; i++) {
			o[i] = sum * inv;
			sum += t[Math.min(n - 1, i + half + 1)] - t[Math.max(0, i - half)];
		}
		for (int i = 0; i < n; i++) ch[start + i * step] = o[i];
	}
	private static float lerp2(float[] c, int i00, int i10, int i01, int i11, float tx, float ty) {
		float top = c[i00] + (c[i10] - c[i00]) * tx, bottom = c[i01] + (c[i11] - c[i01]) * tx;
		return top + (bottom - top) * ty;
	}
	private static int byteOf(float v) { return Math.max(0, Math.min(255, Math.round(v * 255))); }
}
