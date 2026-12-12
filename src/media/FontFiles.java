/**
 * Font files taken into a stack (ENGINE-ASSETS-SPEC-ja.md §2, F3): TrueType and OpenType as they are, WOFF 1 turned back
 * into the sfnt it packs (its tables inflated, the table directory rebuilt; WOFF2 needs Brotli and is not read), and the
 * family name an sfnt's 'name' table gives (typographic family first, Windows Unicode before Macintosh Roman).
 */
final class FontFiles {
	private FontFiles() {}

	static final int MAX_BYTES = 32 << 20;

	static boolean isSfnt(byte[] b) {
		if (b == null || b.length < 12) return false;
		int tag = be32(b, 0);
		return tag == 0x00010000 || tag == 0x4F54544F /* OTTO */ || tag == 0x74727565 /* true */;
	}
	static boolean isWoff(byte[] b) { return b != null && b.length >= 44 && be32(b, 0) == 0x774F4646; }
	static boolean isWoff2(byte[] b) { return b != null && b.length >= 4 && be32(b, 0) == 0x774F4632; }

	/** The sfnt of a TrueType/OpenType or WOFF file */
	static byte[] sfnt(byte[] b) {
		if (isSfnt(b)) return b;
		if (isWoff2(b)) throw new IllegalArgumentException("WOFF2 fonts cannot be read: use the TTF or WOFF version");
		if (!isWoff(b)) throw new IllegalArgumentException("This is not a font file (.ttf, .otf or .woff)");
		int flavor = be32(b, 4), n = be16(b, 12);
		long total = be32(b, 16) & 0xffffffffL;
		if (n < 1 || n > 1000 || total > MAX_BYTES) throw new IllegalArgumentException("The font file is broken");
		byte[][] data = new byte[n][]; int[] tags = new int[n], sums = new int[n];
		for (int i = 0; i < n; i++) {
			int e = 44 + i * 20;
			tags[i] = be32(b, e);
			int off = be32(b, e + 4), comp = be32(b, e + 8), orig = be32(b, e + 12);
			sums[i] = be32(b, e + 16);
			if (off < 0 || comp < 0 || orig < 0 || orig > MAX_BYTES || (long) off + comp > b.length) throw new IllegalArgumentException("The font file is broken");
			if (comp == orig) { data[i] = new byte[orig]; System.arraycopy(b, off, data[i], 0, orig); }
			else {
				java.util.zip.Inflater inf = new java.util.zip.Inflater();
				inf.setInput(b, off, comp);
				data[i] = new byte[orig];
				try {
					int got = 0;
					while (got < orig && !inf.finished()) { int k = inf.inflate(data[i], got, orig - got); if (k == 0 && inf.needsInput()) break; got += k; }
					if (got != orig) throw new IllegalArgumentException("The font file is broken");
				} catch (java.util.zip.DataFormatException x) { throw new IllegalArgumentException("The font file is broken");
				} finally { inf.end(); }
			}
		}
		int size = 12 + 16 * n;
		for (byte[] d : data) size += (d.length + 3) & ~3;
		byte[] out = new byte[size];
		put32(out, 0, flavor); put16(out, 4, n);
		int pow = 1, log = 0; while (pow * 2 <= n) { pow *= 2; log++; }
		put16(out, 6, pow * 16); put16(out, 8, log); put16(out, 10, n * 16 - pow * 16);
		int at = 12 + 16 * n;
		for (int i = 0; i < n; i++) {
			int r = 12 + 16 * i;
			put32(out, r, tags[i]); put32(out, r + 4, sums[i]); put32(out, r + 8, at); put32(out, r + 12, data[i].length);
			System.arraycopy(data[i], 0, out, at, data[i].length);
			at += (data[i].length + 3) & ~3;
		}
		return out;
	}

	/** The family name in an sfnt's 'name' table, or null */
	static String family(byte[] s) {
		try {
			int n = be16(s, 4);
			for (int i = 0; i < n; i++) {
				int r = 12 + 16 * i;
				if (be32(s, r) != 0x6E616D65) continue; // 'name'
				int t = be32(s, r + 8);
				int count = be16(s, t + 2), strings = t + be16(s, t + 4);
				String best = null; int score = -1;
				for (int k = 0; k < count; k++) {
					int e = t + 6 + k * 12;
					int platform = be16(s, e), enc = be16(s, e + 2), lang = be16(s, e + 4), id = be16(s, e + 6), len = be16(s, e + 8), off = be16(s, e + 10);
					if (id != 1 && id != 16) continue;
					String v;
					if (platform == 3 || platform == 0) v = new String(s, strings + off, len, java.nio.charset.StandardCharsets.UTF_16BE);
					else if (platform == 1 && enc == 0) v = new String(s, strings + off, len, java.nio.charset.StandardCharsets.ISO_8859_1);
					else continue;
					int sc = (id == 16 ? 4 : 0) + (platform == 3 ? 2 : 0) + (platform == 3 && lang == 0x409 || platform == 1 && lang == 0 ? 1 : 0);
					if (sc > score && !v.isBlank()) { score = sc; best = v.trim(); }
				}
				return best;
			}
		} catch (RuntimeException e) { /* broken */ }
		return null;
	}

	static int be32(byte[] b, int at) { return (b[at] & 0xff) << 24 | (b[at + 1] & 0xff) << 16 | (b[at + 2] & 0xff) << 8 | (b[at + 3] & 0xff); }
	static int be16(byte[] b, int at) { return (b[at] & 0xff) << 8 | (b[at + 1] & 0xff); }
	private static void put32(byte[] b, int at, int v) { b[at] = (byte) (v >> 24); b[at + 1] = (byte) (v >> 16); b[at + 2] = (byte) (v >> 8); b[at + 3] = (byte) v; }
	private static void put16(byte[] b, int at, int v) { b[at] = (byte) (v >> 8); b[at + 1] = (byte) v; }
}
