/**
 * Windows bitmaps (BMP) for the browser's player and hz, which have no ImageIO: 1, 4, 8, 16, 24 and 32 bits, rows from the
 * bottom or the top, RLE4 and RLE8, bit fields; written as 24 bits.
 */
final class HzBmp {
	private HzBmp() {}

	static boolean isBmp(byte[] b) { return b != null && b.length > 26 && b[0] == 'B' && b[1] == 'M'; }

	/** The picture, or null when it is none or broken */
	static HzImage decode(byte[] b) {
		if (!isBmp(b)) return null;
		try { return read(b); } catch (ArrayIndexOutOfBoundsException e) { return null; }
	}

	private static HzImage read(byte[] b) {
		int offset = i32(b, 10), header = i32(b, 14), w, h, depth, compression = 0, used = 0;
		boolean os2 = header == 12;
		if (os2) { w = i16(b, 18); h = i16(b, 20); depth = i16(b, 24); }
		else {
			if (header < 40) return null;
			w = i32(b, 18); h = i32(b, 22); depth = i16(b, 28); compression = i32(b, 30); used = i32(b, 46);
		}
		boolean top = h < 0;
		if (top) h = -h;
		if (w <= 0 || h <= 0 || (long) w * h > 100_000_000L) return null;
		int at = 14 + header, red = 0, green = 0, blue = 0, alpha = 0;
		if (depth == 16) { red = 0x7C00; green = 0x3E0; blue = 0x1F; }
		if (depth == 32) { red = 0xFF0000; green = 0xFF00; blue = 0xFF; }
		if (compression == 3 || compression == 6) {
			red = i32(b, 54); green = i32(b, 58); blue = i32(b, 62);
			if (compression == 6 || header >= 56) alpha = i32(b, 66);
			if (header == 40) at += compression == 6 ? 16 : 12;
		}
		else if (compression != 0 && !(compression == 1 && depth == 8) && !(compression == 2 && depth == 4)) return null;
		int[] table = null;
		if (depth <= 8) {
			if (depth != 1 && depth != 4 && depth != 8) return null;
			int n = used > 0 && used <= 256 ? used : 1 << depth, size = os2 ? 3 : 4;
			table = new int[256];
			java.util.Arrays.fill(table, 0xFF000000);
			for (int i = 0; i < n && at + 2 < offset; i++, at += size) table[i] = 0xFF000000 | (b[at + 2] & 255) << 16 | (b[at + 1] & 255) << 8 | b[at] & 255;
		}
		else if (depth != 16 && depth != 24 && depth != 32) return null;
		int[] argb = new int[w * h];
		if (compression == 1 || compression == 2) { runs(b, offset, w, h, depth, top, table, argb); return new HzImage(w, h, argb); }
		long row = ((long) w * depth + 31) / 32 * 4;
		if (offset < 0 || offset + row * h > b.length) return null; // (cut off)
		for (int y = 0; y < h; y++) {
			int p = (int) (offset + row * (top ? y : h - 1 - y)), o = y * w;
			for (int x = 0; x < w; x++) {
				switch (depth) {
					case 1: argb[o + x] = table[b[p + (x >> 3)] >> (7 - (x & 7)) & 1]; break;
					case 4: argb[o + x] = table[b[p + (x >> 1)] >> ((x & 1) == 0 ? 4 : 0) & 15]; break;
					case 8: argb[o + x] = table[b[p + x] & 255]; break;
					case 24: argb[o + x] = 0xFF000000 | (b[p + x * 3 + 2] & 255) << 16 | (b[p + x * 3 + 1] & 255) << 8 | b[p + x * 3] & 255; break;
					default: {
						int v = depth == 16 ? i16(b, p + x * 2) : i32(b, p + x * 4);
						argb[o + x] = (alpha == 0 ? 255 : field(v, alpha)) << 24 | field(v, red) << 16 | field(v, green) << 8 | field(v, blue);
					}
				}
			}
		}
		return new HzImage(w, h, argb);
	}

	/** RLE4 and RLE8: what the runs leave out is colour 0, as ImageIO has it */
	private static void runs(byte[] b, int at, int w, int h, int depth, boolean top, int[] table, int[] argb) {
		int x = 0, y = 0;
		java.util.Arrays.fill(argb, table[0]);
		while (at + 1 < b.length && y < h) {
			int n = b[at++] & 255, v = b[at++] & 255;
			if (n > 0) { // a run of one colour (RLE4: two in turn)
				for (int i = 0; i < n; i++, x++) set(argb, w, h, x, y, top, table[depth == 8 ? v : (i & 1) == 0 ? v >> 4 : v & 15]);
				continue;
			}
			if (v == 0) { x = 0; y++; }
			else if (v == 1) return;
			else if (v == 2) { x += b[at++] & 255; y += b[at++] & 255; }
			else {
				for (int i = 0; i < v; i++, x++) set(argb, w, h, x, y, top, table[depth == 8 ? b[at + i] & 255 : b[at + (i >> 1)] >> ((i & 1) == 0 ? 4 : 0) & 15]);
				int bytes = depth == 8 ? v : (v + 1) / 2;
				at += bytes + (bytes & 1);
			}
		}
	}
	private static void set(int[] argb, int w, int h, int x, int y, boolean top, int c) { if (x < w && y < h) argb[(top ? y : h - 1 - y) * w + x] = c; }

	/** The bits of v under the mask as 0-255 */
	private static int field(int v, int mask) {
		if (mask == 0) return 0;
		int shift = Integer.numberOfTrailingZeros(mask), max = mask >>> shift;
		return (int) (((long) ((v & mask) >>> shift & 0xFFFFFFFFL) * 255 + (max & 0xFFFFFFFFL) / 2) / (max & 0xFFFFFFFFL));
	}

	private static int i16(byte[] b, int at) { return b[at] & 255 | (b[at + 1] & 255) << 8; }
	private static int i32(byte[] b, int at) { return i16(b, at) | i16(b, at + 2) << 16; }

	/** 24 bits, rows from the bottom (the alpha is not looked at) */
	static byte[] encode(int[] rgb, int w, int h) {
		int row = (w * 3 + 3) / 4 * 4;
		byte[] b = new byte[Math.addExact(54, Math.multiplyExact(row, h))];
		b[0] = 'B'; b[1] = 'M';
		put(b, 2, b.length); put(b, 10, 54); put(b, 14, 40); put(b, 18, w); put(b, 22, h);
		b[26] = 1; b[28] = 24;
		put(b, 34, b.length - 54); put(b, 38, 2835); put(b, 42, 2835); // (72 dots an inch)
		for (int y = 0; y < h; y++) {
			int p = 54 + (h - 1 - y) * row;
			for (int x = 0; x < w; x++, p += 3) { int c = rgb[y * w + x]; b[p] = (byte) c; b[p + 1] = (byte) (c >> 8); b[p + 2] = (byte) (c >> 16); }
		}
		return b;
	}
	private static void put(byte[] b, int at, int v) { for (int i = 0; i < 4; i++) b[at + i] = (byte) (v >> 8 * i); }
}
