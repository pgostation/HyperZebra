/**
 * A baseline JPEG (JFIF) of a picture, for the browser's players, which have no ImageIO: Y'CbCr with the colour halved both ways
 * (4:2:0), the standard's quantization tables (Annex K.1) scaled by the quality as ImageIO scales them, and its typical Huffman
 * tables (K.3). JpegDecoder and any other decoder read it.
 */
final class JpegEncoder {
	private static final int[] ZIGZAG = {0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33, 40, 48, 41, 34, 27, 20, 13, 6, 7, 14, 21, 28,
		35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51, 58, 59, 52, 45, 38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63};
	private static final int[] LUMINANCE = {16, 11, 10, 16, 24, 40, 51, 61, 12, 12, 14, 19, 26, 58, 60, 55, 14, 13, 16, 24, 40, 57, 69, 56, 14, 17, 22, 29, 51, 87, 80, 62,
		18, 22, 37, 56, 68, 109, 103, 77, 24, 35, 55, 64, 81, 104, 113, 92, 49, 64, 78, 87, 103, 121, 120, 101, 72, 92, 95, 98, 112, 100, 103, 99};
	private static final int[] CHROMINANCE = {17, 18, 24, 47, 99, 99, 99, 99, 18, 21, 26, 66, 99, 99, 99, 99, 24, 26, 56, 99, 99, 99, 99, 99, 47, 66, 99, 99, 99, 99, 99, 99,
		99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99};
	// the Huffman tables: how many codes of each length 1-16, then the values in code order, as hexadecimal text
	private static final String DC_Y = "00010501010101010100000000000000" + "000102030405060708090a0b";
	private static final String DC_C = "00030101010101010101010000000000" + "000102030405060708090a0b";
	private static final String AC_Y = "0002010303020403050504040000017d"
		+ "01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282090a161718191a25262728292a3435363738393a434445464748494a"
		+ "535455565758595a636465666768696a737475767778797a838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9ca"
		+ "d2d3d4d5d6d7d8d9dae1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9fa";
	private static final String AC_C = "00020102040403040705040400010277"
		+ "000102031104052131061241510761711322328108144291a1b1c109233352f0156272d10a162434e125f11718191a262728292a35363738393a434445464748494a"
		+ "535455565758595a636465666768696a737475767778797a82838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9ca"
		+ "d2d3d4d5d6d7d8d9dae2e3e4e5e6e7e8e9eaf2f3f4f5f6f7f8f9fa";

	private final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
	private int bits, held;

	private JpegEncoder() {}

	/** rgb: w x h pixels (the alpha is not looked at); quality 0 to 1 as ImageIO's */
	static byte[] encode(int[] rgb, int w, int h, float quality) {
		if (w <= 0 || h <= 0 || w > 65535 || h > 65535 || rgb.length < w * h) throw new IllegalArgumentException("JPEG size " + w + " x " + h);
		JpegEncoder e = new JpegEncoder();
		e.write(rgb, w, h, quality);
		return e.out.toByteArray();
	}

	private void write(int[] rgb, int w, int h, float quality) {
		float q = Math.max(0.01f, Math.min(1f, quality)), scale = q < 0.5f ? 0.5f / q : 2 - 2 * q;
		int[] qy = scaled(LUMINANCE, scale), qc = scaled(CHROMINANCE, scale);
		word(0xFFD8);
		word(0xFFE0); word(16); for (int c : new int[] {'J', 'F', 'I', 'F', 0, 1, 1, 0, 0, 1, 0, 1, 0, 0}) out.write(c);
		word(0xFFDB); word(2 + 2 * 65);
		out.write(0); for (int i : ZIGZAG) out.write(qy[i]);
		out.write(1); for (int i : ZIGZAG) out.write(qc[i]);
		word(0xFFC0); word(17); out.write(8); word(h); word(w); out.write(3);
		for (int c : new int[] {1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1}) out.write(c);
		String[] tables = {DC_Y, AC_Y, DC_C, AC_C}; int[] ids = {0x00, 0x10, 0x01, 0x11};
		int[][] codes = new int[4][];
		for (int i = 0; i < 4; i++) {
			word(0xFFC4); word(3 + tables[i].length() / 2); out.write(ids[i]);
			for (int k = 0; k < tables[i].length(); k += 2) out.write(Integer.parseInt(tables[i].substring(k, k + 2), 16));
			codes[i] = codes(tables[i]);
		}
		word(0xFFDA); word(12); for (int c : new int[] {3, 1, 0x00, 2, 0x11, 3, 0x11, 0, 63, 0}) out.write(c);

		float[] y = new float[256], cb = new float[256], cr = new float[256], block = new float[64];
		int[] last = new int[3];
		for (int my = 0; my < h; my += 16) for (int mx = 0; mx < w; mx += 16) {
			for (int j = 0; j < 16; j++) for (int i = 0; i < 16; i++) { // (past the right and bottom edges the last pixel goes on)
				int p = rgb[Math.min(h - 1, my + j) * w + Math.min(w - 1, mx + i)], r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255, k = j * 16 + i;
				y[k] = 0.299f * r + 0.587f * g + 0.114f * b - 128;
				cb[k] = -0.168736f * r - 0.331264f * g + 0.5f * b;
				cr[k] = 0.5f * r - 0.418688f * g - 0.081312f * b;
			}
			for (int n = 0; n < 4; n++) {
				for (int j = 0; j < 8; j++) for (int i = 0; i < 8; i++) block[j * 8 + i] = y[((n >> 1) * 8 + j) * 16 + (n & 1) * 8 + i];
				last[0] = block(block, qy, last[0], codes[0], codes[1]);
			}
			for (int c = 1; c < 3; c++) {
				float[] from = c == 1 ? cb : cr;
				for (int j = 0; j < 8; j++) for (int i = 0; i < 8; i++) { int k = j * 32 + i * 2; block[j * 8 + i] = (from[k] + from[k + 1] + from[k + 16] + from[k + 17]) / 4; }
				last[c] = block(block, qc, last[c], codes[2], codes[3]);
			}
		}
		if (bits > 0) put(0x7F, 7); // the last byte filled with ones
		word(0xFFD9);
	}

	private static int[] scaled(int[] table, float scale) {
		int[] t = new int[64];
		for (int i = 0; i < 64; i++) t[i] = Math.max(1, Math.min(255, (int) (table[i] * scale + 0.5f)));
		return t;
	}
	/** For each value its code and the code's length: code << 8 | length */
	private static int[] codes(String table) {
		int[] codes = new int[256];
		int code = 0, at = 32;
		for (int length = 1; length <= 16; length++, code <<= 1)
			for (int n = Integer.parseInt(table.substring(length * 2 - 2, length * 2), 16); n > 0; n--, code++, at += 2)
				codes[Integer.parseInt(table.substring(at, at + 2), 16)] = code << 8 | length;
		return codes;
	}

	private static final float[] COS = new float[64];
	static { for (int u = 0; u < 8; u++) for (int x = 0; x < 8; x++) COS[u * 8 + x] = (float) ((u == 0 ? Math.sqrt(0.125) : 0.5) * Math.cos((2 * x + 1) * u * Math.PI / 16)); }
	private final float[] rows = new float[64];
	private final int[] zz = new int[64];
	/** One 8 x 8 block: the DCT (rows, then columns), quantized, its DC as the difference from the block before it, its AC in runs of zeros */
	private int block(float[] s, int[] quant, int last, int[] dc, int[] ac) {
		for (int y = 0; y < 8; y++) for (int u = 0; u < 8; u++) { float v = 0; for (int x = 0; x < 8; x++) v += s[y * 8 + x] * COS[u * 8 + x]; rows[y * 8 + u] = v; }
		for (int i = 0; i < 64; i++) {
			int at = ZIGZAG[i], u = at & 7, v = at >> 3; float sum = 0;
			for (int y = 0; y < 8; y++) sum += rows[y * 8 + u] * COS[v * 8 + y];
			zz[i] = Math.round(sum / quant[at]);
		}
		int d = zz[0] - last, size = size(d);
		put(dc[size] >> 8, dc[size] & 255); number(d, size);
		int zeros = 0;
		for (int i = 1; i < 64; i++) {
			if (zz[i] == 0) { zeros++; continue; }
			for (; zeros > 15; zeros -= 16) put(ac[0xF0] >> 8, ac[0xF0] & 255);
			size = size(zz[i]);
			int c = ac[zeros << 4 | size];
			put(c >> 8, c & 255); number(zz[i], size); zeros = 0;
		}
		if (zeros > 0) put(ac[0] >> 8, ac[0] & 255);
		return zz[0];
	}
	private static int size(int v) { return 32 - Integer.numberOfLeadingZeros(Math.abs(v)); }
	private void number(int v, int size) { if (size > 0) put(v < 0 ? v + (1 << size) - 1 : v, size); }
	private void put(int value, int count) {
		for (int i = count - 1; i >= 0; i--) {
			held = held << 1 | value >> i & 1;
			if (++bits == 8) { out.write(held); if ((held & 255) == 255) out.write(0); bits = held = 0; }
		}
	}
	private void word(int v) { out.write(v >> 8); out.write(v); }
}
