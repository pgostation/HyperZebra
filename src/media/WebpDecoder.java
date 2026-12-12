import java.util.ArrayList;
import java.util.List;

/**
 * WebP pictures (ENGINE-ASSETS-SPEC-ja.md §13.2, F3) as ARGB pixels, for taking them in as PNG: the RIFF container (simple
 * and extended), lossless VP8L (prefix codes, colour cache, backward references, the predictor, cross-colour, subtract-green
 * and colour-indexing transforms), lossy VP8 key frames (RFC 6386: boolean decoder, intra prediction, the inverse DCT and
 * WHT, the simple and normal loop filters, YUV 4:2:0 to RGB with the bilinear chroma upsampling libwebp uses), the ALPH
 * chunk (raw or VP8L-coded, with its filters) and animations (ANMF frames composed on the canvas). The fixed tables come
 * from libwebp (WebpTables); the decoding is HyperZebra's own, written after the specifications. No AWT, so the core can
 * use it. Broken data is an IllegalArgumentException; sizes are limited.
 */
final class WebpDecoder {
	private WebpDecoder() {}

	static final int MAX_PIXELS = 1 << 26, MAX_FRAMES = 2000;

	/** Pixels (0xAARRGGBB, not premultiplied) */
	static final class Image {
		final int width, height; final int[] argb;
		Image(int w, int h, int[] argb) { width = w; height = h; this.argb = argb; }
	}
	/** An animation's frames, each the whole canvas as it shows then, and how long it shows (ms) */
	static final class Animation {
		int width, height, loops, background;
		/** the part of the canvas the last frame clears before the next one is put on it */
		int[] pendingDispose;
		final List<Image> frames = new ArrayList<>(); final List<Integer> durations = new ArrayList<>();
	}

	static boolean looksLikeWebp(byte[] b) {
		return b != null && b.length >= 16 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
	}

	/** The picture (an animation's first frame) */
	static Image decode(byte[] b) {
		Animation a = frames(b);
		return a.frames.get(0);
	}

	/** Every frame (one for a still picture) */
	static Animation frames(byte[] b) {
		if (!looksLikeWebp(b)) throw new IllegalArgumentException("This is not a WebP file");
		int end = (int) Math.min(b.length, 8L + le32(b, 4));
		Animation out = new Animation();
		int at = 12;
		boolean extended = false, animated = false;
		byte[] alpha = null; int alphaOff = 0, alphaLen = 0;
		while (at + 8 <= end) {
			String id = new String(b, at, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
			int len = (int) Math.min(le32(b, at + 4), end - at - 8);
			int data = at + 8;
			switch (id) {
				case "VP8X":
					extended = true;
					if (len < 10) throw new IllegalArgumentException("The WebP file is broken");
					animated = (b[data] & 2) != 0;
					out.width = (int) (le24(b, data + 4) + 1); out.height = (int) (le24(b, data + 7) + 1);
					checkSize(out.width, out.height);
					break;
				case "ANIM":
					if (len >= 6) { out.background = (int) le32(b, data); out.loops = b[data + 4] & 0xff | (b[data + 5] & 0xff) << 8; }
					break;
				case "ANMF":
					if (out.frames.size() >= MAX_FRAMES) throw new IllegalArgumentException("The WebP animation has too many frames");
					frame(b, data, len, out);
					break;
				case "ALPH": alpha = b; alphaOff = data; alphaLen = len; break;
				case "VP8 ": case "VP8L": {
					Image img = id.equals("VP8L") ? lossless(b, data, len) : lossy(b, data, len, alpha, alphaOff, alphaLen);
					if (!animated) {
						if (out.width == 0) { out.width = img.width; out.height = img.height; }
						out.frames.add(img); out.durations.add(0);
						return out;
					}
					break;
				}
				default:
			}
			at = data + len + (len & 1);
		}
		if (out.frames.isEmpty()) throw new IllegalArgumentException("The WebP file has no picture");
		return out;
	}

	/** One ANMF frame put on the canvas as the frame before left it */
	private static void frame(byte[] b, int at, int len, Animation a) {
		if (len < 16 || a.width == 0) throw new IllegalArgumentException("The WebP animation is broken");
		int x = (int) le24(b, at) * 2, y = (int) le24(b, at + 3) * 2;
		int w = (int) le24(b, at + 6) + 1, h = (int) le24(b, at + 9) + 1;
		int duration = (int) le24(b, at + 12);
		int flags = b[at + 15] & 0xff;
		boolean noBlend = (flags & 2) != 0, dispose = (flags & 1) != 0;
		Image img = null;
		int p = at + 16, end = at + len;
		byte[] alpha = null; int ao = 0, al = 0;
		while (p + 8 <= end) {
			String id = new String(b, p, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
			int l = (int) Math.min(le32(b, p + 4), end - p - 8);
			if (id.equals("ALPH")) { alpha = b; ao = p + 8; al = l; }
			else if (id.equals("VP8L")) img = lossless(b, p + 8, l);
			else if (id.equals("VP8 ")) img = lossy(b, p + 8, l, alpha, ao, al);
			p += 8 + l + (l & 1);
		}
		if (img == null) throw new IllegalArgumentException("A WebP frame has no picture");
		int[] canvas;
		if (a.frames.isEmpty()) canvas = new int[a.width * a.height];
		else {
			canvas = a.frames.get(a.frames.size() - 1).argb.clone();
			if (a.pendingDispose != null) { int[] r = a.pendingDispose; for (int yy = r[1]; yy < r[1] + r[3]; yy++) for (int xx = r[0]; xx < r[0] + r[2]; xx++) canvas[yy * a.width + xx] = 0; }
		}
		a.pendingDispose = null;
		for (int yy = 0; yy < Math.min(h, img.height); yy++) {
			int cy = y + yy;
			if (cy >= a.height) break;
			for (int xx = 0; xx < Math.min(w, img.width); xx++) {
				int cx = x + xx;
				if (cx >= a.width) break;
				int src = img.argb[yy * img.width + xx];
				int i = cy * a.width + cx;
				canvas[i] = noBlend ? src : over(src, canvas[i]);
			}
		}
		if (dispose) a.pendingDispose = new int[]{x, y, Math.min(w, a.width - x), Math.min(h, a.height - y)};
		a.frames.add(new Image(a.width, a.height, canvas));
		a.durations.add(duration);
	}
	/** src over dst, not premultiplied */
	static int over(int s, int d) {
		int sa = s >>> 24;
		if (sa == 255) return s;
		if (sa == 0) return d;
		int da = d >>> 24;
		int dA = da * (255 - sa) / 255, oa = sa + dA;
		if (oa == 0) return 0;
		int r = (((s >> 16) & 255) * sa + ((d >> 16) & 255) * dA) / oa;
		int g = (((s >> 8) & 255) * sa + ((d >> 8) & 255) * dA) / oa;
		int bl = ((s & 255) * sa + (d & 255) * dA) / oa;
		return oa << 24 | r << 16 | g << 8 | bl;
	}

	static long le32(byte[] b, int at) { return (b[at] & 0xffL) | (b[at + 1] & 0xffL) << 8 | (b[at + 2] & 0xffL) << 16 | (b[at + 3] & 0xffL) << 24; }
	static long le24(byte[] b, int at) { return (b[at] & 0xffL) | (b[at + 1] & 0xffL) << 8 | (b[at + 2] & 0xffL) << 16; }
	private static void checkSize(int w, int h) {
		if (w < 1 || h < 1 || (long) w * h > MAX_PIXELS) throw new IllegalArgumentException("The WebP picture is too large");
	}

	// ==================================================================== VP8L

	/** LSB-first bits; past the end every bit is 0 and eos is set */
	static final class LBits {
		final byte[] b; final int end; int pos; long val; int nbits; boolean eos;
		LBits(byte[] b, int off, int len) { this.b = b; this.pos = off; this.end = Math.min(b.length, off + len); }
		private void fill() { while (nbits <= 56 && pos < end) { val |= (b[pos++] & 0xffL) << nbits; nbits += 8; } }
		int peek(int n) { if (nbits < n) fill(); return (int) (val & ((1L << n) - 1)); }
		void skip(int n) {
			if (nbits < n) { fill(); if (nbits < n) { eos = true; val = 0; nbits = 0; return; } }
			val >>>= n; nbits -= n;
		}
		int read(int n) { if (n == 0) return 0; int v = peek(n); skip(n); return v; }
	}
	private static LBits lbits(byte[] b, int off, int len) { return new LBits(b, off, len); }

	/** A canonical prefix code (VP8L): lengths → a table of FAST bits and a tree for longer codes; one symbol = no bits */
	static final class Prefix {
		static final int FAST = 8;
		int single = -1;
		int[] fast; int[] tree; int nodes;
		int read(LBits r) {
			if (single >= 0) return single;
			int v = fast[r.peek(FAST)];
			if (v >= 0) { r.skip(v >>> 16); return v & 0xffff; }
			r.skip(FAST);
			int node = (-v) - 1;
			for (int i = 0; i < 16; i++) {
				int c = tree[node * 2 + r.read(1)];
				if (c < 0) return ~c;
				if (c == 0) throw new IllegalArgumentException("The WebP file has a broken prefix code");
				node = c;
			}
			throw new IllegalArgumentException("The WebP file has a broken prefix code");
		}
	}

	static Prefix prefix(int[] lengths, int count) {
		Prefix p = new Prefix();
		int used = 0, only = -1, max = 0;
		for (int i = 0; i < count; i++) if (lengths[i] > 0) { used++; only = i; max = Math.max(max, lengths[i]); }
		if (used == 0) throw new IllegalArgumentException("The WebP file has an empty prefix code");
		if (used == 1) { p.single = only; return p; }
		int[] bl = new int[16];
		for (int i = 0; i < count; i++) if (lengths[i] > 0) bl[lengths[i]]++;
		long kraft = 0;
		for (int l = 1; l <= 15; l++) kraft += (long) bl[l] << (15 - l);
		if (kraft != 1 << 15) throw new IllegalArgumentException("The WebP file has a broken prefix code");
		int[] next = new int[16];
		int code = 0;
		for (int l = 1; l <= 15; l++) { code = (code + bl[l - 1]) << 1; next[l] = code; }
		p.fast = new int[1 << Prefix.FAST];
		java.util.Arrays.fill(p.fast, Integer.MIN_VALUE);
		p.tree = new int[64]; p.nodes = 0;
		// the subtrees under each FAST-bit prefix of longer codes: node numbers stored as -(node+1)
		for (int s = 0; s < count; s++) {
			int l = lengths[s];
			if (l == 0) continue;
			int c = next[l]++;
			int rev = Integer.reverse(c) >>> (32 - l);
			if (l <= Prefix.FAST) {
				for (int f = 0; f < 1 << (Prefix.FAST - l); f++) p.fast[rev | f << l] = s | l << 16;
			} else {
				int low = rev & ((1 << Prefix.FAST) - 1);
				int root;
				if (p.fast[low] == Integer.MIN_VALUE) { root = newNode(p); p.fast[low] = -(root + 1); }
				else root = -p.fast[low] - 1;
				int node = root;
				for (int b = Prefix.FAST; b < l; b++) {
					int bit = (rev >>> b) & 1;
					int slot = node * 2 + bit;
					if (b == l - 1) { p.tree[slot] = ~s; break; }
					int child = p.tree[slot];
					if (child == 0) { child = newNode(p); p.tree[slot] = child; }
					node = child;
				}
			}
		}
		for (int i = 0; i < p.fast.length; i++) if (p.fast[i] == Integer.MIN_VALUE) p.fast[i] = -1 - newNode(p); // (unused codes: an empty subtree)
		return p;
	}
	private static int newNode(Prefix p) {
		int n = ++p.nodes; // node 0 is never used, so a child of 0 means "none"
		if (n * 2 + 2 > p.tree.length) p.tree = java.util.Arrays.copyOf(p.tree, p.tree.length * 2);
		return n;
	}

	private static final int[] CODE_LENGTH_ORDER = {17, 18, 0, 1, 2, 3, 4, 5, 16, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};

	private static Prefix readPrefix(LBits r, int alphabet) {
		int[] lengths = new int[alphabet];
		if (r.read(1) == 1) {
			int n = r.read(1) + 1;
			int first = r.read(r.read(1) == 0 ? 1 : 8);
			if (first >= alphabet) throw new IllegalArgumentException("The WebP file has a broken prefix code");
			lengths[first] = 1;
			if (n == 2) {
				int second = r.read(8);
				if (second >= alphabet) throw new IllegalArgumentException("The WebP file has a broken prefix code");
				lengths[second] = 1;
			}
		} else {
			int[] cl = new int[19];
			int num = r.read(4) + 4;
			for (int i = 0; i < num; i++) cl[CODE_LENGTH_ORDER[i]] = r.read(3);
			Prefix clp = prefix(cl, 19);
			int max = alphabet;
			if (r.read(1) == 1) {
				int nbits = 2 + 2 * r.read(3);
				max = 2 + r.read(nbits);
				if (max > alphabet) throw new IllegalArgumentException("The WebP file has a broken prefix code");
			}
			int s = 0, prev = 8;
			while (s < alphabet) {
				if (max-- == 0) break;
				int c = clp.read(r);
				if (r.eos) throw new IllegalArgumentException("The WebP file is cut short");
				if (c < 16) { lengths[s++] = c; if (c != 0) prev = c; }
				else {
					int extra = c == 16 ? 2 : c == 17 ? 3 : 7, off = c == 18 ? 11 : 3;
					int rep = r.read(extra) + off;
					if (s + rep > alphabet) throw new IllegalArgumentException("The WebP file has a broken prefix code");
					int l = c == 16 ? prev : 0;
					while (rep-- > 0) lengths[s++] = l;
				}
			}
		}
		return prefix(lengths, alphabet);
	}

	private static final class Transform { int type, bits, xsize, ysize; int[] data; }

	/** A VP8L chunk (with its 5-byte header) */
	static Image lossless(byte[] b, int off, int len) {
		if (len < 5 || (b[off] & 0xff) != 0x2f) throw new IllegalArgumentException("The WebP file is broken");
		LBits r = lbits(b, off + 1, len - 1);
		int w = r.read(14) + 1, h = r.read(14) + 1;
		r.read(1);
		if (r.read(3) != 0) throw new IllegalArgumentException("Only version 0 of WebP lossless can be read");
		checkSize(w, h);
		return new Image(w, h, imageStream(r, w, h, true));
	}

	/** An ALPH chunk's VP8L-coded alpha (no header: its size is the frame's), the alpha in green */
	static int[] losslessAlpha(byte[] b, int off, int len, int w, int h) {
		return imageStream(lbits(b, off, len), w, h, true);
	}

	private static int[] imageStream(LBits r, int w, int h, boolean level0) {
		List<Transform> ts = new ArrayList<>();
		int xs = w;
		if (level0) {
			int seen = 0;
			while (r.read(1) == 1) {
				Transform t = new Transform();
				t.type = r.read(2);
				if ((seen & 1 << t.type) != 0) throw new IllegalArgumentException("The WebP file is broken");
				seen |= 1 << t.type;
				t.xsize = xs; t.ysize = h;
				switch (t.type) {
					case 0: case 1:
						t.bits = r.read(3) + 2;
						t.data = imageStream(r, sub(xs, t.bits), sub(h, t.bits), false);
						break;
					case 3: {
						int n = r.read(8) + 1;
						t.bits = n > 16 ? 0 : n > 4 ? 1 : n > 2 ? 2 : 3;
						int[] map = imageStream(r, n, 1, false);
						int[] full = new int[1 << (8 >> t.bits)];
						for (int i = 0; i < n && i < full.length; i++) full[i] = i == 0 ? map[0] : addPixels(map[i], full[i - 1]);
						t.data = full;
						xs = sub(xs, t.bits);
						break;
					}
					default:
				}
				ts.add(t);
			}
		}
		int cacheBits = 0;
		if (r.read(1) == 1) {
			cacheBits = r.read(4);
			if (cacheBits < 1 || cacheBits > 11) throw new IllegalArgumentException("The WebP file is broken");
		}
		int metaBits = 0; int[] meta = null; int groups = 1;
		if (level0 && r.read(1) == 1) {
			metaBits = r.read(3) + 2;
			meta = imageStream(r, sub(xs, metaBits), sub(h, metaBits), false);
			for (int i = 0; i < meta.length; i++) { meta[i] = (meta[i] >> 8) & 0xffff; groups = Math.max(groups, meta[i] + 1); }
			if (groups > 1 << 14) throw new IllegalArgumentException("The WebP file has too many prefix codes");
		}
		int cacheSize = cacheBits > 0 ? 1 << cacheBits : 0;
		Prefix[][] codes = new Prefix[groups][5];
		for (int g = 0; g < groups; g++) {
			codes[g][0] = readPrefix(r, 256 + 24 + cacheSize);
			codes[g][1] = readPrefix(r, 256);
			codes[g][2] = readPrefix(r, 256);
			codes[g][3] = readPrefix(r, 256);
			codes[g][4] = readPrefix(r, 40);
			if (r.eos) throw new IllegalArgumentException("The WebP file is cut short");
		}
		int total = xs * h;
		int[] px = new int[total];
		int[] cache = cacheSize > 0 ? new int[cacheSize] : null;
		int metaW = meta == null ? 0 : sub(xs, metaBits);
		int mask = meta == null ? -1 : (1 << metaBits) - 1;
		int x = 0, y = 0, pos = 0;
		Prefix[] g = codes[0];
		int cached = 0; // pixels before this are in the cache
		while (pos < total) {
			if (meta != null && ((x & mask) == 0 || g == null)) g = codes[meta[(y >> metaBits) * metaW + (x >> metaBits)]];
			int c = g[0].read(r);
			if (r.eos) throw new IllegalArgumentException("The WebP file is cut short");
			if (c < 256) {
				int red = g[1].read(r), blue = g[2].read(r), alpha = g[3].read(r);
				px[pos++] = alpha << 24 | red << 16 | c << 8 | blue;
				if (++x >= xs) { x = 0; y++; }
			} else if (c < 256 + 24) {
				int length = copy(c - 256, r);
				int ds = g[4].read(r);
				int dist = planeDistance(xs, copy(ds, r));
				if (dist > pos || pos + length > total) throw new IllegalArgumentException("The WebP file is broken");
				for (int i = 0; i < length; i++) { px[pos] = px[pos - dist]; pos++; }
				x += length;
				while (x >= xs) { x -= xs; y++; }
				if (meta != null) g = null;
			} else {
				int k = c - 280;
				if (cache == null || k >= cacheSize) throw new IllegalArgumentException("The WebP file is broken");
				while (cached < pos) { int v = px[cached++]; cache[(0x1e35a7bd * v) >>> (32 - cacheBits)] = v; }
				px[pos++] = cache[k];
				if (++x >= xs) { x = 0; y++; }
			}
			if (cache != null) while (cached < pos) { int v = px[cached++]; cache[(0x1e35a7bd * v) >>> (32 - cacheBits)] = v; }
		}
		for (int i = ts.size() - 1; i >= 0; i--) px = inverse(ts.get(i), px);
		return px;
	}

	private static int sub(int size, int bits) { return (size + (1 << bits) - 1) >> bits; }
	private static int copy(int sym, LBits r) {
		if (sym < 4) return sym + 1;
		int extra = (sym - 2) >> 1, off = (2 + (sym & 1)) << extra;
		return off + r.read(extra) + 1;
	}
	private static int planeDistance(int xs, int code) {
		if (code > 120) return code - 120;
		int d = WebpTables.CODE_TO_PLANE[code - 1];
		int yo = d >> 4, xo = 8 - (d & 0xf);
		int dist = yo * xs + xo;
		return dist >= 1 ? dist : 1;
	}
	static int addPixels(int a, int b) {
		return ((a & 0xff00ff00) + (b & 0xff00ff00)) & 0xff00ff00 | ((a & 0x00ff00ff) + (b & 0x00ff00ff)) & 0x00ff00ff;
	}

	private static int[] inverse(Transform t, int[] in) {
		int w = t.xsize, h = t.ysize;
		switch (t.type) {
			case 2:
				for (int i = 0; i < in.length; i++) {
					int p = in[i], g = (p >> 8) & 0xff;
					in[i] = p & 0xff00ff00 | (((p >> 16) + g) & 0xff) << 16 | ((p + g) & 0xff);
				}
				return in;
			case 1: {
				int bw = sub(w, t.bits);
				for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
					int m = t.data[(y >> t.bits) * bw + (x >> t.bits)];
					int g2r = (byte) m, g2b = (byte) (m >> 8), r2b = (byte) (m >> 16);
					int i = y * w + x, p = in[i];
					int green = (byte) (p >> 8);
					int red = ((p >> 16) + ((g2r * green) >> 5)) & 0xff;
					int blue = (p + ((g2b * green) >> 5) + ((r2b * (byte) red) >> 5)) & 0xff;
					in[i] = p & 0xff00ff00 | red << 16 | blue;
				}
				return in;
			}
			case 0: {
				int bw = sub(w, t.bits);
				int[] o = in;
				for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
					int i = y * w + x;
					int pred;
					if (y == 0) pred = x == 0 ? 0xff000000 : o[i - 1];
					else if (x == 0) pred = o[i - w];
					else {
						int mode = (t.data[(y >> t.bits) * bw + (x >> t.bits)] >> 8) & 0xf;
						int L = o[i - 1], T = o[i - w], TL = o[i - w - 1], TR = o[i - w + 1];
						switch (mode) {
							case 1: pred = L; break;
							case 2: pred = T; break;
							case 3: pred = TR; break;
							case 4: pred = TL; break;
							case 5: pred = avg2(avg2(L, TR), T); break;
							case 6: pred = avg2(L, TL); break;
							case 7: pred = avg2(L, T); break;
							case 8: pred = avg2(TL, T); break;
							case 9: pred = avg2(T, TR); break;
							case 10: pred = avg2(avg2(L, TL), avg2(T, TR)); break;
							case 11: pred = select(T, L, TL); break;
							case 12: pred = clampFull(L, T, TL); break;
							case 13: pred = clampHalf(avg2(L, T), TL); break;
							default: pred = 0xff000000;
						}
					}
					o[i] = addPixels(o[i], pred);
				}
				return o;
			}
			case 3: {
				int[] out = new int[w * h];
				int bits = t.bits, xs = sub(w, bits);
				if (bits == 0) { for (int i = 0; i < out.length; i++) out[i] = t.data[(in[i] >> 8) & 0xff]; return out; }
				int bpp = 8 >> bits, per = 1 << bits, bm = (1 << bpp) - 1;
				for (int y = 0; y < h; y++) {
					int packed = 0;
					for (int x = 0; x < w; x++) {
						if ((x & (per - 1)) == 0) packed = (in[y * xs + (x >> bits)] >> 8) & 0xff;
						out[y * w + x] = t.data[packed & bm];
						packed >>= bpp;
					}
				}
				return out;
			}
			default: return in;
		}
	}
	private static int avg2(int a, int b) { return (((a ^ b) & 0xfefefefe) >>> 1) + (a & b); }
	private static int select(int a, int b, int c) {
		int d = 0;
		for (int s = 0; s < 32; s += 8) {
			int x = (a >>> s) & 0xff, y = (b >>> s) & 0xff, z = (c >>> s) & 0xff;
			d += Math.abs(y - z) - Math.abs(x - z);
		}
		return d <= 0 ? a : b;
	}
	private static int clampFull(int a, int b, int c) {
		int o = 0;
		for (int s = 0; s < 32; s += 8) o |= clip255(((a >>> s) & 0xff) + ((b >>> s) & 0xff) - ((c >>> s) & 0xff)) << s;
		return o;
	}
	private static int clampHalf(int a, int b) {
		int o = 0;
		for (int s = 0; s < 32; s += 8) { int x = (a >>> s) & 0xff, y = (b >>> s) & 0xff; o |= clip255(x + (x - y) / 2) << s; }
		return o;
	}
	static int clip255(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }

	// ==================================================================== VP8 (lossy)

	/** The boolean entropy decoder of RFC 6386 §7 */
	static final class Bool {
		final byte[] b; int pos; final int end; int value, range = 255, count; boolean eof;
		Bool(byte[] b, int off, int len) {
			this.b = b; this.pos = off; this.end = Math.min(b.length, off + Math.max(0, len));
			value = next() << 8 | next();
		}
		private int next() { if (pos < end) return b[pos++] & 0xff; eof = true; return 0; }
		int bit(int prob) {
			int split = 1 + (((range - 1) * prob) >> 8), big = split << 8, r;
			if (value >= big) { r = 1; range -= split; value -= big; } else { r = 0; range = split; }
			while (range < 128) { value <<= 1; range <<= 1; if (++count == 8) { count = 0; value |= next(); } }
			return r;
		}
		int literal(int n) { int v = 0; while (n-- > 0) v = v << 1 | bit(128); return v; }
		int signed(int n) { int v = literal(n); return bit(128) == 1 ? -v : v; }
		boolean flag() { return bit(128) == 1; }
	}

	private static final int[] ZIGZAG = {0, 1, 4, 8, 5, 2, 3, 6, 9, 12, 13, 10, 7, 11, 14, 15};
	private static final int[] BANDS = {0, 1, 2, 3, 6, 4, 5, 6, 6, 6, 6, 6, 6, 6, 6, 7, 0};
	private static final int[][] CAT = {{173, 148, 140}, {176, 155, 140, 135}, {180, 157, 141, 134, 130}, {254, 254, 243, 230, 196, 177, 153, 140, 133, 130, 129}};
	/** modes in libwebp's order (WebpTables.BMODES_PROBA) */
	private static final int B_DC = 0, B_TM = 1, B_VE = 2, B_HE = 3, B_RD = 4, B_VR = 5, B_LD = 6, B_VL = 7, B_HD = 8, B_HU = 9;
	private static final int DC_PRED = B_DC, V_PRED = B_VE, H_PRED = B_HE, TM_PRED = B_TM;

	static final class Vp8 {
		int width, height, mbw, mbh;
		int[] proba = new int[4 * 8 * 3 * 11];
		boolean useSegment, updateMap, absDelta; int[] segQuant = new int[4], segFilter = new int[4]; int[] segProb = {255, 255, 255};
		boolean simple; int level, sharpness; boolean useLfDelta; int[] refDelta = new int[4], modeDelta = new int[4];
		int[][] y1 = new int[4][2], y2 = new int[4][2], uv = new int[4][2];
		boolean useSkip; int skipProb;
		int filterType;
		byte[] Y, U, V; int ys, uvs;
	}

	/** A "VP8 " chunk (and the ALPH chunk that goes with it, if any) */
	static Image lossy(byte[] b, int off, int len, byte[] alpha, int alphaOff, int alphaLen) {
		if (len < 10) throw new IllegalArgumentException("The WebP file is broken");
		int tag = b[off] & 0xff | (b[off + 1] & 0xff) << 8 | (b[off + 2] & 0xff) << 16;
		if ((tag & 1) != 0) throw new IllegalArgumentException("A WebP picture is not a key frame");
		int first = tag >>> 5;
		if ((b[off + 3] & 0xff) != 0x9d || (b[off + 4] & 0xff) != 0x01 || (b[off + 5] & 0xff) != 0x2a) throw new IllegalArgumentException("The WebP file is broken");
		Vp8 d = new Vp8();
		d.width = (b[off + 6] & 0xff | (b[off + 7] & 0xff) << 8) & 0x3fff;
		d.height = (b[off + 8] & 0xff | (b[off + 9] & 0xff) << 8) & 0x3fff;
		checkSize(d.width, d.height);
		d.mbw = (d.width + 15) >> 4; d.mbh = (d.height + 15) >> 4;
		int p = off + 10, end = off + len;
		if (p + first > end) throw new IllegalArgumentException("The WebP file is cut short");
		Bool br = new Bool(b, p, first);
		header(d, br);
		int parts = 1 << br.literal(2);
		int sizes = p + first, at = sizes + 3 * (parts - 1);
		if (at > end) throw new IllegalArgumentException("The WebP file is cut short");
		Bool[] tokens = new Bool[parts];
		for (int i = 0; i < parts; i++) {
			int l = i < parts - 1 ? (b[sizes + 3 * i] & 0xff | (b[sizes + 3 * i + 1] & 0xff) << 8 | (b[sizes + 3 * i + 2] & 0xff) << 16) : end - at;
			l = Math.max(0, Math.min(l, end - at));
			tokens[i] = new Bool(b, at, l);
			at += l;
		}
		quant(d, br);
		br.flag(); // refresh entropy probabilities (a single key frame)
		for (int i = 0; i < d.proba.length; i++) d.proba[i] = br.bit(WebpTables.COEFFS_UPDATE_PROBA[i]) == 1 ? br.literal(8) : WebpTables.COEFFS_PROBA0[i];
		d.useSkip = br.flag();
		if (d.useSkip) d.skipProb = br.literal(8);
		d.filterType = d.level == 0 ? 0 : d.simple ? 1 : 2;
		frame(d, br, tokens);
		int[] argb = toRgb(d);
		if (alpha != null) applyAlpha(argb, d.width, d.height, alpha, alphaOff, alphaLen);
		return new Image(d.width, d.height, argb);
	}

	private static void header(Vp8 d, Bool br) {
		br.literal(1); br.literal(1); // colour space, clamping
		d.useSegment = br.flag();
		if (d.useSegment) {
			d.updateMap = br.flag();
			if (br.flag()) {
				d.absDelta = br.flag();
				for (int s = 0; s < 4; s++) d.segQuant[s] = br.flag() ? br.signed(7) : 0;
				for (int s = 0; s < 4; s++) d.segFilter[s] = br.flag() ? br.signed(6) : 0;
			}
			if (d.updateMap) for (int s = 0; s < 3; s++) d.segProb[s] = br.flag() ? br.literal(8) : 255;
		}
		d.simple = br.flag();
		d.level = br.literal(6);
		d.sharpness = br.literal(3);
		d.useLfDelta = br.flag();
		if (d.useLfDelta && br.flag()) {
			for (int i = 0; i < 4; i++) if (br.flag()) d.refDelta[i] = br.signed(6);
			for (int i = 0; i < 4; i++) if (br.flag()) d.modeDelta[i] = br.signed(6);
		}
	}

	private static void quant(Vp8 d, Bool br) {
		int base = br.literal(7);
		int dy1dc = br.flag() ? br.signed(4) : 0, dy2dc = br.flag() ? br.signed(4) : 0, dy2ac = br.flag() ? br.signed(4) : 0;
		int duvdc = br.flag() ? br.signed(4) : 0, duvac = br.flag() ? br.signed(4) : 0;
		for (int s = 0; s < 4; s++) {
			int q = base;
			if (d.useSegment) { q = d.segQuant[s]; if (!d.absDelta) q += base; }
			d.y1[s][0] = WebpTables.DC_TABLE[clip(q + dy1dc, 127)];
			d.y1[s][1] = WebpTables.AC_TABLE[clip(q, 127)];
			d.y2[s][0] = WebpTables.DC_TABLE[clip(q + dy2dc, 127)] * 2;
			d.y2[s][1] = Math.max(8, (WebpTables.AC_TABLE[clip(q + dy2ac, 127)] * 101581) >> 16);
			d.uv[s][0] = WebpTables.DC_TABLE[clip(q + duvdc, 117)];
			d.uv[s][1] = WebpTables.AC_TABLE[clip(q + duvac, 127)];
		}
	}
	private static int clip(int v, int max) { return v < 0 ? 0 : v > max ? max : v; }

	/** Every macroblock: modes, coefficients, prediction and the inverse transforms; then the loop filter */
	private static void frame(Vp8 d, Bool br, Bool[] tokens) {
		d.ys = d.mbw * 16; d.uvs = d.mbw * 8;
		d.Y = new byte[d.ys * d.mbh * 16]; d.U = new byte[d.uvs * d.mbh * 8]; d.V = new byte[d.uvs * d.mbh * 8];
		int[] intraTop = new int[d.mbw * 4];
		int[] topNz = new int[d.mbw * 8], topDc = new int[d.mbw];
		// the filter of each macroblock: limit, interior limit, hev threshold, inner edges
		int[][] filt = new int[d.mbw * d.mbh][];
		int[] coeffs = new int[384];
		int[] wy = new int[21 * 17], wu = new int[9 * 9], wv = new int[9 * 9];
		int[] modes = new int[16];
		for (int my = 0; my < d.mbh; my++) {
			int[] intraLeft = new int[4];
			int[] leftNz = new int[8]; int leftDc = 0;
			Bool tk = tokens[my & (tokens.length - 1)];
			for (int mx = 0; mx < d.mbw; mx++) {
				int seg = 0;
				if (d.updateMap) seg = br.bit(d.segProb[0]) == 0 ? br.bit(d.segProb[1]) : br.bit(d.segProb[2]) + 2;
				boolean skip = d.useSkip && br.bit(d.skipProb) == 1;
				boolean i4 = br.bit(145) == 0;
				int ymode = 0;
				if (!i4) {
					ymode = br.bit(156) == 1 ? (br.bit(128) == 1 ? TM_PRED : H_PRED) : (br.bit(163) == 1 ? V_PRED : DC_PRED);
					for (int i = 0; i < 4; i++) { intraTop[mx * 4 + i] = ymode; intraLeft[i] = ymode; }
				} else {
					for (int y = 0; y < 4; y++) {
						int m = intraLeft[y];
						for (int x = 0; x < 4; x++) {
							int base = (intraTop[mx * 4 + x] * 10 + m) * 9;
							m = bmode(br, base);
							intraTop[mx * 4 + x] = m;
							modes[y * 4 + x] = m;
						}
						intraLeft[y] = m;
					}
				}
				int uvmode = br.bit(142) == 0 ? DC_PRED : br.bit(114) == 0 ? V_PRED : br.bit(183) == 1 ? TM_PRED : H_PRED;
				// the coefficients
				java.util.Arrays.fill(coeffs, 0);
				boolean anyNz = false;
				if (!skip) {
					int[] q1 = d.y1[seg], q2 = d.y2[seg], qu = d.uv[seg];
					int first;
					int acType;
					if (!i4) {
						int[] dc = new int[16];
						int ctx = topDc[mx] + leftDc;
						int nz = coeffsOf(tk, d.proba, 1, ctx, q2[0], q2[1], 0, dc, 0);
						topDc[mx] = leftDc = nz > 0 ? 1 : 0;
						if (nz > 1) wht(dc, coeffs);
						else { int dc0 = (dc[0] + 3) >> 3; for (int i = 0; i < 256; i += 16) coeffs[i] = dc0; }
						first = 1; acType = 0;
					} else { first = 0; acType = 3; }
					for (int y = 0; y < 4; y++) {
						int l = leftNz[y];
						for (int x = 0; x < 4; x++) {
							int ctx = l + topNz[mx * 8 + x];
							int nz = coeffsOf(tk, d.proba, acType, ctx, q1[0], q1[1], first, coeffs, (y * 4 + x) * 16);
							l = nz > first ? 1 : 0;
							topNz[mx * 8 + x] = l;
						}
						leftNz[y] = l;
					}
					for (int ch = 0; ch < 2; ch++) {
						for (int y = 0; y < 2; y++) {
							int l = leftNz[4 + ch * 2 + y];
							for (int x = 0; x < 2; x++) {
								int ctx = l + topNz[mx * 8 + 4 + ch * 2 + x];
								int nz = coeffsOf(tk, d.proba, 2, ctx, qu[0], qu[1], 0, coeffs, 256 + ch * 64 + (y * 2 + x) * 16);
								l = nz > 0 ? 1 : 0;
								topNz[mx * 8 + 4 + ch * 2 + x] = l;
							}
							leftNz[4 + ch * 2 + y] = l;
						}
					}
					for (int v : coeffs) if (v != 0) { anyNz = true; break; }
				} else {
					for (int i = 0; i < 8; i++) { leftNz[i] = 0; topNz[mx * 8 + i] = 0; }
					if (!i4) { leftDc = 0; topDc[mx] = 0; }
				}
				reconstruct(d, mx, my, i4, ymode, modes, uvmode, coeffs, wy, wu, wv);
				if (d.filterType > 0) {
					int[] f = strength(d, seg, i4);
					if (f != null) filt[my * d.mbw + mx] = new int[]{f[0], f[1], f[2], (i4 || anyNz) ? 1 : 0};
				}
			}
		}
		if (d.filterType > 0) for (int my = 0; my < d.mbh; my++) for (int mx = 0; mx < d.mbw; mx++) {
			int[] f = filt[my * d.mbw + mx];
			if (f != null) filter(d, mx, my, f[0], f[1], f[2], f[3] == 1);
		}
	}

	private static int bmode(Bool br, int base) {
		short[] P = WebpTables.BMODES_PROBA;
		if (br.bit(P[base]) == 0) return B_DC;
		if (br.bit(P[base + 1]) == 0) return B_TM;
		if (br.bit(P[base + 2]) == 0) return B_VE;
		if (br.bit(P[base + 3]) == 0) return br.bit(P[base + 4]) == 0 ? B_HE : br.bit(P[base + 5]) == 0 ? B_RD : B_VR;
		if (br.bit(P[base + 6]) == 0) return B_LD;
		if (br.bit(P[base + 7]) == 0) return B_VL;
		return br.bit(P[base + 8]) == 0 ? B_HD : B_HU;
	}

	/** One block's tokens (RFC 6386 §13), dequantised into out[at..at+16) in raster order; the index after the last one read */
	private static int coeffsOf(Bool br, int[] P, int type, int ctx, int dcq, int acq, int n, int[] out, int at) {
		int p = ((type * 8 + BANDS[n]) * 3 + ctx) * 11;
		for (; n < 16; ++n) {
			if (br.bit(P[p]) == 0) return n;
			while (br.bit(P[p + 1]) == 0) {
				if (++n == 16) return 16;
				p = ((type * 8 + BANDS[n]) * 3) * 11;
			}
			int v, next;
			if (br.bit(P[p + 2]) == 0) { v = 1; next = 1; }
			else { v = large(br, P, p); next = 2; }
			if (br.bit(128) == 1) v = -v;
			out[at + ZIGZAG[n]] = v * (n > 0 ? acq : dcq);
			p = ((type * 8 + BANDS[n + 1]) * 3 + next) * 11;
		}
		return 16;
	}
	private static int large(Bool br, int[] P, int p) {
		int v;
		if (br.bit(P[p + 3]) == 0) {
			if (br.bit(P[p + 4]) == 0) v = 2; else v = 3 + br.bit(P[p + 5]);
		} else if (br.bit(P[p + 6]) == 0) {
			if (br.bit(P[p + 7]) == 0) v = 5 + br.bit(159);
			else { v = 7 + 2 * br.bit(165); v += br.bit(145); }
		} else {
			int b1 = br.bit(P[p + 8]), b0 = br.bit(P[p + 9 + b1]);
			int cat = 2 * b1 + b0;
			v = 0;
			for (int t : CAT[cat]) v += v + br.bit(t);
			v += 3 + (8 << cat);
		}
		return v;
	}

	private static void wht(int[] in, int[] out) {
		int[] t = new int[16];
		for (int i = 0; i < 4; i++) {
			int a0 = in[i] + in[12 + i], a1 = in[4 + i] + in[8 + i], a2 = in[4 + i] - in[8 + i], a3 = in[i] - in[12 + i];
			t[i] = a0 + a1; t[8 + i] = a0 - a1; t[4 + i] = a3 + a2; t[12 + i] = a3 - a2;
		}
		for (int i = 0; i < 4; i++) {
			int dc = t[i * 4] + 3;
			int a0 = dc + t[3 + i * 4], a1 = t[1 + i * 4] + t[2 + i * 4], a2 = t[1 + i * 4] - t[2 + i * 4], a3 = dc - t[3 + i * 4];
			int o = i * 64;
			out[o] = (a0 + a1) >> 3; out[o + 16] = (a3 + a2) >> 3; out[o + 32] = (a0 - a1) >> 3; out[o + 48] = (a3 - a2) >> 3;
		}
	}

	private static int mul1(int a) { return ((a * 20091) >> 16) + a; }
	private static int mul2(int a) { return (a * 35468) >> 16; }
	/** The inverse DCT of one 4x4 block added to dst (stride s) */
	private static void idct(int[] in, int at, int[] dst, int d, int s) {
		int[] c = new int[16];
		for (int i = 0; i < 4; i++) {
			int a = in[at + i] + in[at + 8 + i], b = in[at + i] - in[at + 8 + i];
			int cc = mul2(in[at + 4 + i]) - mul1(in[at + 12 + i]), dd = mul1(in[at + 4 + i]) + mul2(in[at + 12 + i]);
			c[i * 4] = a + dd; c[i * 4 + 1] = b + cc; c[i * 4 + 2] = b - cc; c[i * 4 + 3] = a - dd;
		}
		for (int i = 0; i < 4; i++) {
			int dc = c[i] + 4;
			int a = dc + c[8 + i], b = dc - c[8 + i];
			int cc = mul2(c[4 + i]) - mul1(c[12 + i]), dd = mul1(c[4 + i]) + mul2(c[12 + i]);
			int o = d + i * s;
			dst[o] = clip255(dst[o] + ((a + dd) >> 3));
			dst[o + 1] = clip255(dst[o + 1] + ((b + cc) >> 3));
			dst[o + 2] = clip255(dst[o + 2] + ((b - cc) >> 3));
			dst[o + 3] = clip255(dst[o + 3] + ((a - dd) >> 3));
		}
	}
	private static boolean nonZero(int[] c, int at) { for (int i = 0; i < 16; i++) if (c[at + i] != 0) return true; return false; }

	/** Prediction and residue of one macroblock into the (unfiltered) planes */
	private static void reconstruct(Vp8 d, int mx, int my, boolean i4, int ymode, int[] modes, int uvmode, int[] coeffs, int[] wy, int[] wu, int[] wv) {
		final int S = 21;
		int px = mx * 16, py = my * 16;
		// the edges: 127 above the picture, 129 left of it
		for (int i = 0; i < S; i++) wy[i] = 127;
		if (my > 0) {
			for (int i = 0; i < 16; i++) wy[1 + i] = d.Y[(py - 1) * d.ys + px + i] & 0xff;
			wy[0] = mx > 0 ? d.Y[(py - 1) * d.ys + px - 1] & 0xff : 129;
			if (mx < d.mbw - 1) for (int i = 0; i < 4; i++) wy[17 + i] = d.Y[(py - 1) * d.ys + px + 16 + i] & 0xff;
			else for (int i = 0; i < 4; i++) wy[17 + i] = wy[16];
		}
		for (int r = 1; r <= 16; r++) wy[r * S] = mx > 0 ? d.Y[(py + r - 1) * d.ys + px - 1] & 0xff : 129;
		if (!i4) {
			predict16(wy, S, S + 1, ymode, mx > 0, my > 0);
			for (int b = 0; b < 16; b++) if (nonZero(coeffs, b * 16)) idct(coeffs, b * 16, wy, S + 1 + (b >> 2) * 4 * S + (b & 3) * 4, S);
		} else {
			// the top-right of the right column's lower blocks is the macroblock's top-right
			for (int r = 4; r <= 12; r += 4) for (int i = 0; i < 4; i++) wy[r * S + 17 + i] = wy[17 + i];
			for (int b = 0; b < 16; b++) {
				int at = S + 1 + (b >> 2) * 4 * S + (b & 3) * 4;
				predict4(wy, S, at, modes[b]);
				if (nonZero(coeffs, b * 16)) idct(coeffs, b * 16, wy, at, S);
			}
		}
		for (int r = 0; r < 16; r++) for (int i = 0; i < 16; i++) d.Y[(py + r) * d.ys + px + i] = (byte) wy[(r + 1) * S + 1 + i];
		for (int ch = 0; ch < 2; ch++) {
			byte[] plane = ch == 0 ? d.U : d.V;
			int[] w = ch == 0 ? wu : wv;
			int cx = mx * 8, cy = my * 8;
			for (int i = 0; i < 9; i++) w[i] = 127;
			if (my > 0) {
				for (int i = 0; i < 8; i++) w[1 + i] = plane[(cy - 1) * d.uvs + cx + i] & 0xff;
				w[0] = mx > 0 ? plane[(cy - 1) * d.uvs + cx - 1] & 0xff : 129;
			}
			for (int r = 1; r <= 8; r++) w[r * 9] = mx > 0 ? plane[(cy + r - 1) * d.uvs + cx - 1] & 0xff : 129;
			predict8(w, 9, 10, uvmode, mx > 0, my > 0);
			for (int b = 0; b < 4; b++) {
				int c = 256 + ch * 64 + b * 16;
				if (nonZero(coeffs, c)) idct(coeffs, c, w, 10 + (b >> 1) * 4 * 9 + (b & 1) * 4, 9);
			}
			for (int r = 0; r < 8; r++) for (int i = 0; i < 8; i++) plane[(cy + r) * d.uvs + cx + i] = (byte) w[(r + 1) * 9 + 1 + i];
		}
	}

	private static void predict16(int[] w, int s, int at, int mode, boolean left, boolean top) {
		switch (mode) {
			case DC_PRED: {
				int v;
				if (top && left) { int dc = 16; for (int j = 0; j < 16; j++) dc += w[at - 1 + j * s] + w[at + j - s]; v = dc >> 5; }
				else if (left) { int dc = 8; for (int j = 0; j < 16; j++) dc += w[at - 1 + j * s]; v = dc >> 4; }
				else if (top) { int dc = 8; for (int j = 0; j < 16; j++) dc += w[at + j - s]; v = dc >> 4; }
				else v = 128;
				fill(w, s, at, 16, v);
				break;
			}
			case V_PRED: for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) w[at + y * s + x] = w[at - s + x]; break;
			case H_PRED: for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) w[at + y * s + x] = w[at + y * s - 1]; break;
			default: tm(w, s, at, 16);
		}
	}
	private static void predict8(int[] w, int s, int at, int mode, boolean left, boolean top) {
		switch (mode) {
			case DC_PRED: {
				int v;
				if (top && left) { int dc = 8; for (int j = 0; j < 8; j++) dc += w[at - 1 + j * s] + w[at + j - s]; v = dc >> 4; }
				else if (left) { int dc = 4; for (int j = 0; j < 8; j++) dc += w[at - 1 + j * s]; v = dc >> 3; }
				else if (top) { int dc = 4; for (int j = 0; j < 8; j++) dc += w[at + j - s]; v = dc >> 3; }
				else v = 128;
				fill(w, s, at, 8, v);
				break;
			}
			case V_PRED: for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) w[at + y * s + x] = w[at - s + x]; break;
			case H_PRED: for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) w[at + y * s + x] = w[at + y * s - 1]; break;
			default: tm(w, s, at, 8);
		}
	}
	private static void fill(int[] w, int s, int at, int n, int v) { for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) w[at + y * s + x] = v; }
	private static void tm(int[] w, int s, int at, int n) {
		int tl = w[at - s - 1];
		for (int y = 0; y < n; y++) { int l = w[at + y * s - 1]; for (int x = 0; x < n; x++) w[at + y * s + x] = clip255(l + w[at - s + x] - tl); }
	}
	private static int avg3(int a, int b, int c) { return (a + 2 * b + c + 2) >> 2; }
	private static int avg2i(int a, int b) { return (a + b + 1) >> 1; }

	private static void predict4(int[] w, int s, int at, int mode) {
		int top = at - s;
		int X = w[top - 1], A = w[top], B = w[top + 1], C = w[top + 2], D = w[top + 3], E = w[top + 4], F = w[top + 5], G = w[top + 6], H = w[top + 7];
		int I = w[at - 1], J = w[at - 1 + s], K = w[at - 1 + 2 * s], L = w[at - 1 + 3 * s];
		int[] o = new int[16];
		switch (mode) {
			case B_DC: { int dc = 4 + A + B + C + D + I + J + K + L; java.util.Arrays.fill(o, dc >> 3); break; }
			case B_TM: for (int y = 0; y < 4; y++) { int l = w[at - 1 + y * s]; for (int x = 0; x < 4; x++) o[y * 4 + x] = clip255(l + w[top + x] - X); } break;
			case B_VE: { int[] v = {avg3(X, A, B), avg3(A, B, C), avg3(B, C, D), avg3(C, D, E)}; for (int y = 0; y < 4; y++) System.arraycopy(v, 0, o, y * 4, 4); break; }
			case B_HE: { int[] v = {avg3(X, I, J), avg3(I, J, K), avg3(J, K, L), avg3(K, L, L)}; for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) o[y * 4 + x] = v[y]; break; }
			case B_RD:
				set(o, 0, 3, avg3(J, K, L));
				set(o, 1, 3, avg3(I, J, K)); set(o, 0, 2, avg3(I, J, K));
				set(o, 2, 3, avg3(X, I, J)); set(o, 1, 2, avg3(X, I, J)); set(o, 0, 1, avg3(X, I, J));
				set(o, 3, 3, avg3(A, X, I)); set(o, 2, 2, avg3(A, X, I)); set(o, 1, 1, avg3(A, X, I)); set(o, 0, 0, avg3(A, X, I));
				set(o, 3, 2, avg3(B, A, X)); set(o, 2, 1, avg3(B, A, X)); set(o, 1, 0, avg3(B, A, X));
				set(o, 3, 1, avg3(C, B, A)); set(o, 2, 0, avg3(C, B, A));
				set(o, 3, 0, avg3(D, C, B));
				break;
			case B_LD:
				set(o, 0, 0, avg3(A, B, C));
				set(o, 1, 0, avg3(B, C, D)); set(o, 0, 1, avg3(B, C, D));
				set(o, 2, 0, avg3(C, D, E)); set(o, 1, 1, avg3(C, D, E)); set(o, 0, 2, avg3(C, D, E));
				set(o, 3, 0, avg3(D, E, F)); set(o, 2, 1, avg3(D, E, F)); set(o, 1, 2, avg3(D, E, F)); set(o, 0, 3, avg3(D, E, F));
				set(o, 3, 1, avg3(E, F, G)); set(o, 2, 2, avg3(E, F, G)); set(o, 1, 3, avg3(E, F, G));
				set(o, 3, 2, avg3(F, G, H)); set(o, 2, 3, avg3(F, G, H));
				set(o, 3, 3, avg3(G, H, H));
				break;
			case B_VR:
				set(o, 0, 0, avg2i(X, A)); set(o, 1, 2, avg2i(X, A));
				set(o, 1, 0, avg2i(A, B)); set(o, 2, 2, avg2i(A, B));
				set(o, 2, 0, avg2i(B, C)); set(o, 3, 2, avg2i(B, C));
				set(o, 3, 0, avg2i(C, D));
				set(o, 0, 3, avg3(K, J, I));
				set(o, 0, 2, avg3(J, I, X));
				set(o, 0, 1, avg3(I, X, A)); set(o, 1, 3, avg3(I, X, A));
				set(o, 1, 1, avg3(X, A, B)); set(o, 2, 3, avg3(X, A, B));
				set(o, 2, 1, avg3(A, B, C)); set(o, 3, 3, avg3(A, B, C));
				set(o, 3, 1, avg3(B, C, D));
				break;
			case B_VL:
				set(o, 0, 0, avg2i(A, B));
				set(o, 1, 0, avg2i(B, C)); set(o, 0, 2, avg2i(B, C));
				set(o, 2, 0, avg2i(C, D)); set(o, 1, 2, avg2i(C, D));
				set(o, 3, 0, avg2i(D, E)); set(o, 2, 2, avg2i(D, E));
				set(o, 0, 1, avg3(A, B, C));
				set(o, 1, 1, avg3(B, C, D)); set(o, 0, 3, avg3(B, C, D));
				set(o, 2, 1, avg3(C, D, E)); set(o, 1, 3, avg3(C, D, E));
				set(o, 3, 1, avg3(D, E, F)); set(o, 2, 3, avg3(D, E, F));
				set(o, 3, 2, avg3(E, F, G));
				set(o, 3, 3, avg3(F, G, H));
				break;
			case B_HU:
				set(o, 0, 0, avg2i(I, J));
				set(o, 2, 0, avg2i(J, K)); set(o, 0, 1, avg2i(J, K));
				set(o, 2, 1, avg2i(K, L)); set(o, 0, 2, avg2i(K, L));
				set(o, 1, 0, avg3(I, J, K));
				set(o, 3, 0, avg3(J, K, L)); set(o, 1, 1, avg3(J, K, L));
				set(o, 3, 1, avg3(K, L, L)); set(o, 1, 2, avg3(K, L, L));
				set(o, 3, 2, L); set(o, 2, 2, L); set(o, 0, 3, L); set(o, 1, 3, L); set(o, 2, 3, L); set(o, 3, 3, L);
				break;
			default: // B_HD
				set(o, 0, 0, avg2i(I, X)); set(o, 2, 1, avg2i(I, X));
				set(o, 0, 1, avg2i(J, I)); set(o, 2, 2, avg2i(J, I));
				set(o, 0, 2, avg2i(K, J)); set(o, 2, 3, avg2i(K, J));
				set(o, 0, 3, avg2i(L, K));
				set(o, 3, 0, avg3(A, B, C));
				set(o, 2, 0, avg3(X, A, B));
				set(o, 1, 0, avg3(I, X, A)); set(o, 3, 1, avg3(I, X, A));
				set(o, 1, 1, avg3(J, I, X)); set(o, 3, 2, avg3(J, I, X));
				set(o, 1, 2, avg3(K, J, I)); set(o, 3, 3, avg3(K, J, I));
				set(o, 1, 3, avg3(L, K, J));
		}
		for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) w[at + y * s + x] = o[y * 4 + x];
	}
	private static void set(int[] o, int x, int y, int v) { o[y * 4 + x] = v; }

	/** {limit, interior limit, hev threshold} of a segment's macroblocks (null: not filtered) */
	private static int[] strength(Vp8 d, int seg, boolean i4) {
		int level = d.level;
		if (d.useSegment) { level = d.segFilter[seg]; if (!d.absDelta) level += d.level; }
		if (d.useLfDelta) { level += d.refDelta[0]; if (i4) level += d.modeDelta[0]; }
		level = clip(level, 63);
		if (level == 0) return null;
		int il = level;
		if (d.sharpness > 0) { il >>= d.sharpness > 4 ? 2 : 1; if (il > 9 - d.sharpness) il = 9 - d.sharpness; }
		if (il < 1) il = 1;
		return new int[]{2 * level + il, il, level >= 40 ? 2 : level >= 15 ? 1 : 0};
	}

	private static void filter(Vp8 d, int mx, int my, int limit, int il, int hev, boolean inner) {
		byte[] Y = d.Y; int ys = d.ys;
		int y0 = my * 16 * ys + mx * 16;
		if (d.filterType == 1) {
			if (mx > 0) for (int i = 0; i < 16; i++) simple(Y, y0 + i * ys, 1, limit + 4);
			if (inner) for (int k = 4; k < 16; k += 4) for (int i = 0; i < 16; i++) simple(Y, y0 + k + i * ys, 1, limit);
			if (my > 0) for (int i = 0; i < 16; i++) simple(Y, y0 + i, ys, limit + 4);
			if (inner) for (int k = 4; k < 16; k += 4) for (int i = 0; i < 16; i++) simple(Y, y0 + k * ys + i, ys, limit);
			return;
		}
		int uvs = d.uvs, c0 = my * 8 * uvs + mx * 8;
		if (mx > 0) {
			loop(Y, y0, 1, ys, 16, limit + 4, il, hev, true);
			loop(d.U, c0, 1, uvs, 8, limit + 4, il, hev, true);
			loop(d.V, c0, 1, uvs, 8, limit + 4, il, hev, true);
		}
		if (inner) {
			for (int k = 4; k < 16; k += 4) loop(Y, y0 + k, 1, ys, 16, limit, il, hev, false);
			loop(d.U, c0 + 4, 1, uvs, 8, limit, il, hev, false);
			loop(d.V, c0 + 4, 1, uvs, 8, limit, il, hev, false);
		}
		if (my > 0) {
			loop(Y, y0, ys, 1, 16, limit + 4, il, hev, true);
			loop(d.U, c0, uvs, 1, 8, limit + 4, il, hev, true);
			loop(d.V, c0, uvs, 1, 8, limit + 4, il, hev, true);
		}
		if (inner) {
			for (int k = 4; k < 16; k += 4) loop(Y, y0 + k * ys, ys, 1, 16, limit, il, hev, false);
			loop(d.U, c0 + 4 * uvs, uvs, 1, 8, limit, il, hev, false);
			loop(d.V, c0 + 4 * uvs, uvs, 1, 8, limit, il, hev, false);
		}
	}
	private static int u(byte[] p, int i) { return p[i] & 0xff; }
	private static int sclip1(int v) { return v < -128 ? -128 : v > 127 ? 127 : v; }
	private static int sclip2(int v) { return v < -16 ? -16 : v > 15 ? 15 : v; }
	private static void simple(byte[] p, int at, int step, int thresh) {
		int t2 = 2 * thresh + 1;
		int p1 = u(p, at - 2 * step), p0 = u(p, at - step), q0 = u(p, at), q1 = u(p, at + step);
		if (4 * Math.abs(p0 - q0) + Math.abs(p1 - q1) > t2) return;
		filter2(p, at, step);
	}
	private static void filter2(byte[] p, int at, int step) {
		int p1 = u(p, at - 2 * step), p0 = u(p, at - step), q0 = u(p, at), q1 = u(p, at + step);
		int a = 3 * (q0 - p0) + sclip1(p1 - q1);
		int a1 = sclip2((a + 4) >> 3), a2 = sclip2((a + 3) >> 3);
		p[at - step] = (byte) clip255(p0 + a2);
		p[at] = (byte) clip255(q0 - a1);
	}
	private static void filter4(byte[] p, int at, int step) {
		int p1 = u(p, at - 2 * step), p0 = u(p, at - step), q0 = u(p, at), q1 = u(p, at + step);
		int a = 3 * (q0 - p0);
		int a1 = sclip2((a + 4) >> 3), a2 = sclip2((a + 3) >> 3), a3 = (a1 + 1) >> 1;
		p[at - 2 * step] = (byte) clip255(p1 + a3);
		p[at - step] = (byte) clip255(p0 + a2);
		p[at] = (byte) clip255(q0 - a1);
		p[at + step] = (byte) clip255(q1 - a3);
	}
	private static void filter6(byte[] p, int at, int step) {
		int p2 = u(p, at - 3 * step), p1 = u(p, at - 2 * step), p0 = u(p, at - step), q0 = u(p, at), q1 = u(p, at + step), q2 = u(p, at + 2 * step);
		int a = sclip1(3 * (q0 - p0) + sclip1(p1 - q1));
		int a1 = (27 * a + 63) >> 7, a2 = (18 * a + 63) >> 7, a3 = (9 * a + 63) >> 7;
		p[at - 3 * step] = (byte) clip255(p2 + a3);
		p[at - 2 * step] = (byte) clip255(p1 + a2);
		p[at - step] = (byte) clip255(p0 + a1);
		p[at] = (byte) clip255(q0 - a1);
		p[at + step] = (byte) clip255(q1 - a2);
		p[at + 2 * step] = (byte) clip255(q2 - a3);
	}
	/** The normal filter along an edge: h = across the edge, v = along it */
	private static void loop(byte[] p, int at, int h, int v, int size, int thresh, int il, int hevT, boolean edge) {
		int t2 = 2 * thresh + 1;
		for (int i = 0; i < size; i++, at += v) {
			int p3 = u(p, at - 4 * h), p2 = u(p, at - 3 * h), p1 = u(p, at - 2 * h), p0 = u(p, at - h);
			int q0 = u(p, at), q1 = u(p, at + h), q2 = u(p, at + 2 * h), q3 = u(p, at + 3 * h);
			if (4 * Math.abs(p0 - q0) + Math.abs(p1 - q1) > t2) continue;
			if (Math.abs(p3 - p2) > il || Math.abs(p2 - p1) > il || Math.abs(p1 - p0) > il || Math.abs(q3 - q2) > il || Math.abs(q2 - q1) > il || Math.abs(q1 - q0) > il) continue;
			boolean hv = Math.abs(p1 - p0) > hevT || Math.abs(q1 - q0) > hevT;
			if (hv) filter2(p, at, h);
			else if (edge) filter6(p, at, h);
			else filter4(p, at, h);
		}
	}

	/** YUV 4:2:0 → RGB as libwebp does it: the chroma upsampled 9-3-3-1 (with its two-step rounding), its fixed-point matrix */
	private static int[] toRgb(Vp8 d) {
		int w = d.width, h = d.height, cw = (w + 1) >> 1, ch = (h + 1) >> 1;
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			int ny = y >> 1, fy = (y & 1) != 0 ? ny + 1 : ny - 1;
			if (fy < 0 || fy >= ch) fy = ny;
			for (int x = 0; x < w; x++) {
				int nx = x >> 1, fx = (x & 1) != 0 ? nx + 1 : nx - 1;
				boolean edge = x == 0 || ((w & 1) == 0 && x == w - 1);
				if (fx < 0 || fx >= cw) fx = nx;
				int uu = up(d.U, d.uvs, nx, ny, fx, fy, edge), vv = up(d.V, d.uvs, nx, ny, fx, fy, edge);
				int yy = d.Y[y * d.ys + x] & 0xff;
				int r = clip8(((yy * 19077) >> 8) + ((vv * 26149) >> 8) - 14234);
				int g = clip8(((yy * 19077) >> 8) - ((uu * 6419) >> 8) - ((vv * 13320) >> 8) + 8708);
				int b = clip8(((yy * 19077) >> 8) + ((uu * 33050) >> 8) - 17685);
				out[y * w + x] = 0xff000000 | r << 16 | g << 8 | b;
			}
		}
		return out;
	}
	private static int up(byte[] p, int s, int nx, int ny, int fx, int fy, boolean edge) {
		int a = p[ny * s + nx] & 0xff, c = p[fy * s + nx] & 0xff;
		if (edge) return (3 * a + c + 2) >> 2;
		int b = p[ny * s + fx] & 0xff, dd = p[fy * s + fx] & 0xff;
		return (((a + 3 * b + 3 * c + dd + 8) >> 3) + a) >> 1;
	}
	private static int clip8(int v) { return (v & ~((256 << 6) - 1)) == 0 ? v >> 6 : v < 0 ? 0 : 255; }

	/** The ALPH chunk: raw or VP8L-coded, then its prediction filter undone */
	private static void applyAlpha(int[] argb, int w, int h, byte[] b, int off, int len) {
		if (len < 1) return;
		int hdr = b[off] & 0xff, method = hdr & 3, filt = (hdr >> 2) & 3;
		int[] a = new int[w * h];
		if (method == 0) { for (int i = 0; i < a.length && 1 + i < len; i++) a[i] = b[off + 1 + i] & 0xff; }
		else if (method == 1) { int[] px = losslessAlpha(b, off + 1, len - 1, w, h); for (int i = 0; i < a.length; i++) a[i] = (px[i] >> 8) & 0xff; }
		else throw new IllegalArgumentException("The WebP file has an unknown alpha compression");
		if (filt != 0) for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
			int i = y * w + x, pred;
			if (x == 0 && y == 0) pred = 0;
			else if (y == 0) pred = a[i - 1];
			else if (x == 0) pred = a[i - w];
			else if (filt == 1) pred = a[i - 1];
			else if (filt == 2) pred = a[i - w];
			else pred = clip255(a[i - 1] + a[i - w] - a[i - w - 1]);
			a[i] = (a[i] + pred) & 0xff;
		}
		for (int i = 0; i < argb.length; i++) argb[i] = argb[i] & 0xffffff | a[i] << 24;
	}
}
