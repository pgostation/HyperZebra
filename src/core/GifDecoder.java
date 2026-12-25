/** The first picture of a GIF (87a, 89a), for the browser's players, which have no ImageIO: its colours, its transparent one, interlaced or not. */
final class GifDecoder {
	private GifDecoder() {}

	static boolean isGif(byte[] b) { return b != null && b.length > 13 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8'; }

	/** The picture on its screen's size, null when it is none or broken before the first picture */
	static HzImage decode(byte[] b) {
		if (!isGif(b)) return null;
		try { return first(b); } catch (ArrayIndexOutOfBoundsException e) { return null; }
	}
	private static HzImage first(byte[] b) {
		int w = le(b, 6), h = le(b, 8), at = 13, clear = -1;
		int[] table = null;
		if ((b[10] & 0x80) != 0) { int n = 2 << (b[10] & 7); table = table(b, at, n); at += 3 * n; }
		while (true) {
			int kind = b[at++] & 255;
			if (kind == 0x21) { // an extension: the graphic control one names the transparent colour
				if ((b[at] & 255) == 0xF9 && b[at + 1] == 4 && (b[at + 2] & 1) != 0) clear = b[at + 5] & 255;
				at = skip(b, at + 1);
				continue;
			}
			if (kind != 0x2C) return null;
			int left = le(b, at), top = le(b, at + 2), iw = le(b, at + 4), ih = le(b, at + 6), flags = b[at + 8];
			at += 9;
			if ((flags & 0x80) != 0) { int n = 2 << (flags & 7); table = table(b, at, n); at += 3 * n; }
			if (w <= 0 || h <= 0) { w = left + iw; h = top + ih; }
			if (table == null || iw <= 0 || ih <= 0 || (long) w * h > 100_000_000L || (long) iw * ih > 100_000_000L) return null;
			byte[] px = lzw(b, at, iw * ih);
			int[] argb = new int[w * h];
			int row = 0, pass = 0; boolean interlaced = (flags & 0x40) != 0;
			for (int i = 0; i < ih; i++) {
				int y = top + row;
				if (y < h) for (int x = 0; x < iw && left + x < w; x++) { int c = px[i * iw + x] & 255; if (c != clear && c < table.length) argb[y * w + left + x] = table[c]; }
				if (!interlaced) { row++; continue; }
				row += pass == 0 ? 8 : 16 >> pass;
				while (row >= ih && pass < 3) { pass++; row = 8 >> pass; }
			}
			return new HzImage(w, h, argb);
		}
	}
	private static int le(byte[] b, int at) { return b[at] & 255 | (b[at + 1] & 255) << 8; }
	private static int[] table(byte[] b, int at, int n) {
		int[] t = new int[n];
		for (int i = 0; i < n; i++, at += 3) t[i] = 0xFF000000 | (b[at] & 255) << 16 | (b[at + 1] & 255) << 8 | b[at + 2] & 255;
		return t;
	}
	private static int skip(byte[] b, int at) { while (b[at] != 0) at += 1 + (b[at] & 255); return at + 1; }

	/** The picture's LZW data (its sub-blocks from at): count colour numbers, the rest 0 where it ends early */
	private static byte[] lzw(byte[] b, int at, int count) {
		byte[] out = new byte[count], suffix = new byte[4096], first = new byte[4096];
		int[] prefix = new int[4096], length = new int[4096];
		int min = b[at++] & 255;
		if (min < 1 || min > 11) return out;
		int clear = 1 << min, end = clear + 1, next = end + 1, size = min + 1, old = -1, n = 0;
		for (int i = 0; i < clear; i++) { suffix[i] = first[i] = (byte) i; length[i] = 1; }
		int held = 0, bits = 0, left = 0;
		while (n < count) {
			while (bits < size) {
				if (left == 0) { if (at >= b.length || (left = b[at++] & 255) == 0) return out; }
				if (at >= b.length) return out;
				held |= (b[at++] & 255) << bits; bits += 8; left--;
			}
			int code = held & (1 << size) - 1;
			held >>>= size; bits -= size;
			if (code == clear) { size = min + 1; next = end + 1; old = -1; continue; }
			if (code == end || code > next || code == next && old < 0) return out;
			if (old >= 0 && next < 4096) {
				prefix[next] = old; first[next] = first[old]; suffix[next] = code == next ? first[old] : first[code]; length[next] = length[old] + 1;
				if (++next == 1 << size && size < 12) size++;
			}
			if (code >= next) return out;
			int l = length[code];
			for (int k = n + l - 1, c = code; k >= n; k--) { if (k < count) out[k] = suffix[c]; c = prefix[c]; }
			n += l; old = code;
		}
		return out;
	}
}
