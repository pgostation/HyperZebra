/**
 * A Photoshop file's merged picture (ENGINE-ASSETS-SPEC-ja.md §2, F3): the composite Photoshop keeps after the layers
 * (PSD and PSB; raw, PackBits or zip image data; bitmap, greyscale, indexed, RGB, CMYK, duotone, multichannel and Lab at
 * 1, 8, 16 or 32 bits). The layers themselves are not read. The merged picture has transparency when the layer count is
 * negative (Photoshop's flag for "the first extra channel is the merged alpha"). Broken data is an IllegalArgumentException.
 */
final class PsdReader {
	private PsdReader() {}

	static final int MAX_PIXELS = 1 << 26;

	static final class Image {
		final int width, height; final int[] argb;
		Image(int w, int h, int[] argb) { width = w; height = h; this.argb = argb; }
	}

	static boolean looksLikePsd(byte[] b) {
		return b != null && b.length >= 26 && b[0] == '8' && b[1] == 'B' && b[2] == 'P' && b[3] == 'S' && b[4] == 0 && (b[5] == 1 || b[5] == 2);
	}

	static Image decode(byte[] b) {
		if (!looksLikePsd(b)) throw new IllegalArgumentException("This is not a Photoshop file");
		try {
			boolean psb = b[5] == 2;
			int channels = u16(b, 12);
			long h = u32(b, 14), w = u32(b, 18);
			int depth = u16(b, 22), mode = u16(b, 24);
			if (channels < 1 || channels > 56 || w < 1 || h < 1 || w * h > MAX_PIXELS) throw new IllegalArgumentException("The Photoshop picture is too large");
			if (depth != 1 && depth != 8 && depth != 16 && depth != 32) throw new IllegalArgumentException("The Photoshop file has an unknown depth");
			int at = 26;
			long colorLen = u32(b, at);
			int palette = at + 4;
			at = (int) (at + 4 + colorLen);
			long resLen = u32(b, at);
			at = (int) (at + 4 + resLen);
			long layerLen = psb ? u64(b, at) : u32(b, at);
			int layerStart = at + (psb ? 8 : 4);
			boolean mergedAlpha = false;
			if (layerLen >= (psb ? 12 : 6)) {
				long infoLen = psb ? u64(b, layerStart) : u32(b, layerStart);
				if (infoLen >= 2) { int count = (short) u16(b, layerStart + (psb ? 8 : 4)); mergedAlpha = count < 0; }
			}
			at = (int) (layerStart + layerLen);
			int comp = u16(b, at);
			at += 2;
			int W = (int) w, H = (int) h, base = mode == 3 ? 3 : mode == 4 ? 4 : mode == 9 ? 3 : 1;
			int use = Math.min(channels, base + (mergedAlpha ? 1 : 0));
			int rowBytes = depth == 1 ? (W + 7) / 8 : W * depth / 8;
			byte[][] planes = new byte[use][];
			if (comp == 0) {
				for (int c = 0; c < use; c++) {
					planes[c] = new byte[rowBytes * H];
					System.arraycopy(b, at, planes[c], 0, planes[c].length);
					at += planes[c].length;
				}
			} else if (comp == 1) {
				int cw = psb ? 4 : 2;
				int counts = at;
				at += channels * H * cw;
				for (int c = 0; c < channels; c++) {
					byte[] plane = c < use ? new byte[rowBytes * H] : null;
					for (int y = 0; y < H; y++) {
						int n = (int) (psb ? u32(b, counts + (c * H + y) * 4) : u16(b, counts + (c * H + y) * 2));
						if (plane != null) unpack(b, at, n, plane, y * rowBytes, rowBytes);
						at += n;
					}
					if (c < use) planes[c] = plane;
				}
			} else if (comp == 2 || comp == 3) {
				// zip (with prediction for 3) over all channels at once
				byte[] all = inflate(b, at, b.length - at, rowBytes * H * channels);
				for (int c = 0; c < use; c++) {
					planes[c] = new byte[rowBytes * H];
					System.arraycopy(all, c * rowBytes * H, planes[c], 0, rowBytes * H);
					if (comp == 3) unpredict(planes[c], W, H, depth);
				}
			} else throw new IllegalArgumentException("The Photoshop file has an unknown compression");
			int[] argb = new int[W * H];
			for (int i = 0; i < W * H; i++) {
				int[] v = new int[use];
				for (int c = 0; c < use; c++) v[c] = sample(planes[c], i, W, rowBytes, depth);
				int a = mergedAlpha && use > base ? v[base] : 255, r, g, bl;
				switch (mode) {
					case 0: r = g = bl = v[0]; break; // bitmap: sample gives 0 for a set (black) bit
					case 2: { int k = v[0]; r = b[palette + k] & 0xff; g = b[palette + 256 + k] & 0xff; bl = b[palette + 512 + k] & 0xff; break; }
					case 3: r = v[0]; g = v[1]; bl = v[2]; break;
					case 4: { int k = use > 3 ? v[3] : 255; r = v[0] * k / 255; g = v[1] * k / 255; bl = v[2] * k / 255; break; }
					case 9: { int[] rgb = lab(v[0], v[1], v[2]); r = rgb[0]; g = rgb[1]; bl = rgb[2]; break; }
					default: r = g = bl = v[0];
				}
				argb[i] = a << 24 | r << 16 | g << 8 | bl;
			}
			return new Image(W, H, argb);
		} catch (ArrayIndexOutOfBoundsException | NegativeArraySizeException e) {
			throw new IllegalArgumentException("The Photoshop file is cut short");
		}
	}

	/** A sample as 0-255 (bitmap: 1 is black) */
	private static int sample(byte[] p, int i, int w, int rowBytes, int depth) {
		switch (depth) {
			case 1: { int y = i / w, x = i % w; return ((p[y * rowBytes + x / 8] >> (7 - x % 8)) & 1) != 0 ? 0 : 255; }
			case 8: return p[i] & 0xff;
			case 16: return p[i * 2] & 0xff;
			default: {
				int bits = (p[i * 4] & 0xff) << 24 | (p[i * 4 + 1] & 0xff) << 16 | (p[i * 4 + 2] & 0xff) << 8 | (p[i * 4 + 3] & 0xff);
				float f = Float.intBitsToFloat(bits);
				// 32-bit files are linear light
				double s = f <= 0 ? 0 : f >= 1 ? 1 : f <= 0.0031308 ? f * 12.92 : 1.055 * Math.pow(f, 1 / 2.4) - 0.055;
				return (int) Math.round(s * 255);
			}
		}
	}

	private static void unpack(byte[] b, int at, int n, byte[] out, int o, int len) {
		int end = Math.min(b.length, at + n), stop = o + len;
		while (at < end && o < stop) {
			int c = b[at++];
			if (c >= 0) { for (int i = 0; i <= c && at < end && o < stop; i++) out[o++] = b[at++]; }
			else if (c != -128) { byte v = at < end ? b[at++] : 0; for (int i = 0; i < 1 - c && o < stop; i++) out[o++] = v; }
		}
	}

	private static byte[] inflate(byte[] b, int at, int len, int size) {
		java.util.zip.Inflater inf = new java.util.zip.Inflater();
		inf.setInput(b, at, len);
		byte[] out = new byte[size];
		try {
			int n = 0;
			while (n < size && !inf.finished()) { int k = inf.inflate(out, n, size - n); if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break; n += k; }
		} catch (java.util.zip.DataFormatException e) {
			throw new IllegalArgumentException("The Photoshop file is broken");
		} finally { inf.end(); }
		return out;
	}
	private static void unpredict(byte[] p, int w, int h, int depth) {
		int bytes = depth / 8;
		if (bytes == 1) { for (int y = 0; y < h; y++) for (int x = 1; x < w; x++) p[y * w + x] += p[y * w + x - 1]; }
		else if (bytes == 2) {
			for (int y = 0; y < h; y++) for (int x = 1; x < w; x++) {
				int i = (y * w + x) * 2, j = i - 2;
				int v = ((p[i] & 0xff) << 8 | (p[i + 1] & 0xff)) + ((p[j] & 0xff) << 8 | (p[j + 1] & 0xff));
				p[i] = (byte) (v >> 8); p[i + 1] = (byte) v;
			}
		}
		// (32-bit prediction shuffles bytes per row; such files are left as read)
	}

	/** CIE L*a*b* (D50, as Photoshop keeps it: L 0-255, a and b offset by 128) → sRGB */
	private static int[] lab(int L, int A, int B) {
		double l = L * 100.0 / 255, a = A - 128, bb = B - 128;
		double fy = (l + 16) / 116, fx = fy + a / 500, fz = fy - bb / 200;
		double x = 0.9642 * f(fx), y = f(fy), z = 0.8249 * f(fz);
		double r = 3.1338561 * x - 1.6168667 * y - 0.4906146 * z;
		double g = -0.9787684 * x + 1.9161415 * y + 0.0334540 * z;
		double bl = 0.0719453 * x - 0.2289914 * y + 1.4052427 * z;
		return new int[]{gamma(r), gamma(g), gamma(bl)};
	}
	private static double f(double t) { return t > 6.0 / 29 ? t * t * t : 3 * (6.0 / 29) * (6.0 / 29) * (t - 4.0 / 29); }
	private static int gamma(double c) {
		c = c <= 0 ? 0 : c >= 1 ? 1 : c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
		return (int) Math.round(c * 255);
	}

	private static int u16(byte[] b, int at) { return (b[at] & 0xff) << 8 | (b[at + 1] & 0xff); }
	private static long u32(byte[] b, int at) { return (long) (b[at] & 0xff) << 24 | (b[at + 1] & 0xff) << 16 | (b[at + 2] & 0xff) << 8 | (b[at + 3] & 0xff); }
	private static long u64(byte[] b, int at) { return u32(b, at) << 32 | u32(b, at + 4); }
}
