import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.GZIPInputStream;

/**
 * Brotli decompression (RFC 7932) for the prebuilt web players (tools/wasm-core/build.sh compresses them), when an export
 * changes one ({@link PpcWasmLink}): the decoder of tools/wasm-core/web/unbrotli.js in Java. Brotli's static dictionary and
 * tables (124 KB) are read out of that file, which always stands beside the players, not kept a second time here.
 */
final class Unbrotli {
	/** Words of each length 4..24: the number of index bits and where they start in the dictionary */
	private static final int[] SIZE_BITS = {0, 0, 0, 0, 10, 10, 11, 11, 10, 10, 10, 10, 10, 9, 9, 8, 7, 7, 8, 7, 7, 6, 6, 5, 5}, OFFSETS = new int[25];
	static { for (int i = 4; i < 24; i++) OFFSETS[i + 1] = OFFSETS[i] + (i << SIZE_BITS[i]); }
	private static final int[] BLOCK_LENGTH_BASE = {1, 5, 9, 13, 17, 25, 33, 41, 49, 65, 81, 97, 113, 145, 177, 209, 241, 305, 369, 497, 753, 1265, 2289, 4337, 8433, 16625},
		BLOCK_LENGTH_BITS = {2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 7, 8, 9, 10, 11, 12, 13, 24},
		INSERT_BASE = {0, 1, 2, 3, 4, 5, 6, 8, 10, 14, 18, 26, 34, 50, 66, 98, 130, 194, 322, 578, 1090, 2114, 6210, 22594},
		INSERT_BITS = {0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 12, 14, 24},
		COPY_BASE = {2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 14, 18, 22, 30, 38, 54, 70, 102, 134, 198, 326, 582, 1094, 2118},
		COPY_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 24},
		CELL_INSERT = {0, 0, 0, 0, 8, 8, 0, 16, 8, 16, 16}, CELL_COPY = {0, 8, 0, 8, 0, 8, 16, 0, 16, 8, 16},
		CODE_LENGTH_ORDER = {1, 2, 3, 4, 0, 5, 17, 6, 16, 7, 8, 9, 10, 11, 12, 13, 14, 15},
		CL_LENGTH = {2, 2, 2, 3, 2, 2, 2, 4, 2, 2, 2, 3, 2, 2, 2, 4}, CL_VALUE = {0, 4, 3, 2, 0, 4, 3, 1, 0, 4, 3, 2, 0, 4, 3, 5};
	private static final int ROOT = 8;

	/** What unbrotli.js holds: the dictionary, the word transforms with their prefixes and suffixes, the literals' contexts */
	private final byte[] dictionary, affixes, context; private final int[] transforms, affixAt;

	private final byte[] input; private int inPos, bits, count;
	private byte[] out; private int pos;

	private Unbrotli(String js, byte[] input) throws IOException {
		try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(between(js, "DICTIONARY_GZ = \"", "\""))))) { dictionary = in.readAllBytes(); }
		transforms = numbers(between(js, "TRANSFORMS = [", "]")); affixAt = numbers(between(js, "AFFIX_AT = [", "]"));
		affixes = Base64.getDecoder().decode(between(js, "AFFIXES = b64(\"", "\"")); context = Base64.getDecoder().decode(between(js, "CONTEXT = b64(\"", "\""));
		if (dictionary.length != 122784 || transforms.length != 121 * 3 || context.length != 2048) throw new IOException("unbrotli.js: not the tables expected");
		this.input = input; out = new byte[Math.max(1024, input.length * 7)];
	}
	private static String between(String s, String before, String after) throws IOException {
		int a = s.indexOf(before), b = a < 0 ? -1 : s.indexOf(after, a + before.length());
		if (b < 0) throw new IOException("unbrotli.js: no " + before.trim());
		return s.substring(a + before.length(), b);
	}
	private static int[] numbers(String s) { return Arrays.stream(s.split(",")).mapToInt(x -> Integer.parseInt(x.trim())).toArray(); }

	/** The bytes of {@code file}, unpacked: Brotli (with the tables of {@code js}, the player folder's unbrotli.js), gzip or plain WebAssembly */
	static byte[] module(File file, File js) throws IOException {
		byte[] b = Files.readAllBytes(file.toPath());
		if (b.length > 4 && b[0] == 0 && b[1] == 'a' && b[2] == 's' && b[3] == 'm') return b;
		if (b.length > 2 && (b[0] & 0xff) == 0x1f && (b[1] & 0xff) == 0x8b) try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(b))) { return in.readAllBytes(); }
		return decode(b, new String(Files.readAllBytes(js.toPath()), StandardCharsets.UTF_8));
	}
	/** {@code js}: unbrotli.js */
	static byte[] decode(byte[] brotli, String js) throws IOException {
		Unbrotli u = new Unbrotli(js, brotli);
		try { u.run(); } catch (IndexOutOfBoundsException e) { throw u.fail("damaged"); }
		return u.pos == u.out.length ? u.out : Arrays.copyOf(u.out, u.pos);
	}
	private IOException fail(String why) { return new IOException("Brotli: " + why + " (byte " + inPos + ")"); }

	// ------------------------------------------------------------------ prefix codes

	/** A canonical prefix code as a lookup table: an entry is (length << 16 | symbol), or ~(start << 4 | bits) for the
	 *  second-level table of the codes longer than ROOT bits that begin with that entry's bits */
	private static int[] table(byte[] lengths, int size) {
		int max = 0; int[] counts = new int[16], next = new int[16];
		for (int i = 0; i < size; i++) { int l = lengths[i]; if (l != 0) { counts[l]++; if (l > max) max = l; } }
		for (int l = 1, code = 0; l < 16; l++) { code = (code + counts[l - 1]) << 1; next[l] = code; }
		int sub = max > ROOT ? max - ROOT : 0, mask = (1 << ROOT) - 1, tableSize = 1 << ROOT;
		int[] second = new int[1 << ROOT], codes = new int[size];
		for (int i = 0; i < size; i++) {
			int l = lengths[i];
			if (l == 0) continue;
			int r = Integer.reverse(next[l]++) >>> 32 - l;
			codes[i] = r;
			if (l > ROOT && second[r & mask] == 0) { second[r & mask] = tableSize; tableSize += 1 << sub; }
		}
		int[] table = new int[tableSize];
		for (int r = 0; r <= mask; r++) if (second[r] != 0) table[r] = ~(second[r] << 4 | sub);
		for (int i = 0; i < size; i++) {
			int l = lengths[i];
			if (l == 0) continue;
			int r = codes[i], entry = l << 16 | i;
			if (l <= ROOT) for (int k = r; k <= mask; k += 1 << l) table[k] = entry;
			else for (int k = r >>> ROOT, start = second[r & mask]; k < 1 << sub; k += 1 << l - ROOT) table[start + k] = entry;
		}
		return table;
	}
	private static int[] single(int symbol) { int[] t = new int[1 << ROOT]; Arrays.fill(t, symbol); return t; }

	private void fill() { while (count <= 24) { bits |= (inPos < input.length ? input[inPos] & 0xff : 0) << count; inPos++; count += 8; } }
	private int read(int n) { fill(); int v = bits & (1 << n) - 1; bits >>>= n; count -= n; return v; }
	private int symbol(int[] table) {
		fill();
		int e = table[bits & 255];
		if (e < 0) { e = ~e; e = table[(e >>> 4) + (bits >>> ROOT & (1 << (e & 15)) - 1)]; }
		int l = e >>> 16;
		bits >>>= l; count -= l;
		return e & 0xffff;
	}
	private int varLenUint8() { if (read(1) == 0) return 0; int n = read(3); return n == 0 ? 1 : (1 << n) + read(n); }

	private int[] prefixCode(int size) throws IOException {
		int hskip = read(2); byte[] lengths = new byte[size];
		if (hskip == 1) {
			int bitsPer = 0; while (1 << bitsPer < size) bitsPer++;
			int n = read(2) + 1; int[] s = new int[n];
			for (int i = 0; i < n; i++) { s[i] = read(bitsPer); if (s[i] >= size) throw fail("bad symbol"); }
			if (n == 1) return single(s[0]);
			int[] l = n == 2 ? new int[]{1, 1} : n == 3 ? new int[]{1, 2, 2} : read(1) == 0 ? new int[]{2, 2, 2, 2} : new int[]{1, 2, 3, 3};
			for (int i = 0; i < n; i++) lengths[s[i]] = (byte) l[i];
			return table(lengths, size);
		}
		byte[] cl = new byte[18]; int space = 32, nonzero = 0, last = 0;
		for (int i = hskip; i < 18; i++) {
			fill();
			int p = bits & 15, l = CL_LENGTH[p], v = CL_VALUE[p];
			bits >>>= l; count -= l;
			cl[CODE_LENGTH_ORDER[i]] = (byte) v;
			if (v != 0) { space -= 32 >> v; nonzero++; last = CODE_LENGTH_ORDER[i]; if (space <= 0) break; }
		}
		if (nonzero != 1 && space != 0) throw fail("bad code length code");
		int[] clTable = nonzero == 1 ? single(last) : table(cl, 18);
		int s = 0, previous = 8, repeat = 0, repeatLength = 0, left = 32768;
		while (s < size && left > 0) {
			int c = symbol(clTable);
			if (c < 16) { repeat = 0; lengths[s++] = (byte) c; if (c != 0) { previous = c; left -= 32768 >> c; } continue; }
			int extra = c == 16 ? 2 : 3, length = c == 16 ? previous : 0;
			if (repeatLength != length) { repeat = 0; repeatLength = length; }
			int old = repeat;
			if (repeat > 0) repeat = repeat - 2 << extra;
			repeat += read(extra) + 3;
			int delta = repeat - old;
			if (s + delta > size) throw fail("too many code lengths");
			for (int k = 0; k < delta; k++) lengths[s++] = (byte) length;
			if (length != 0) left -= delta * (32768 >> length);
		}
		if (left != 0) throw fail("incomplete prefix code");
		return table(lengths, size);
	}
	private int blockLength(int[] table) { int c = symbol(table); return BLOCK_LENGTH_BASE[c] + read(BLOCK_LENGTH_BITS[c]); }
	private int[] contextMap(int size, int trees) throws IOException {
		int[] map = new int[size];
		if (trees < 2) return map;
		int rle = read(1) != 0 ? read(4) + 1 : 0; int[] table = prefixCode(trees + rle);
		for (int i = 0; i < size; ) {
			int c = symbol(table);
			if (c == 0) i++;
			else if (c <= rle) { i += (1 << c) + read(c); if (i > size) throw fail("context map too long"); }
			else map[i++] = c - rle;
		}
		if (read(1) != 0) { // the inverse move-to-front transform
			int[] mtf = new int[256];
			for (int i = 0; i < 256; i++) mtf[i] = i;
			for (int i = 0; i < size; i++) { int k = map[i], v = mtf[k]; map[i] = v; System.arraycopy(mtf, 0, mtf, 1, k); mtf[0] = v; }
		}
		return map;
	}

	// ------------------------------------------------------------------ dictionary words

	private int upper(int at) {
		int c = out[at] & 0xff;
		if (c < 0xc0) { if (c >= 'a' && c <= 'z') out[at] ^= 32; return 1; }
		if (c < 0xe0) { out[at + 1] ^= 32; return 2; }
		out[at + 2] ^= 5; return 3;
	}
	private void affix(int which) { int a = affixAt[which]; for (int n = affixes[a++]; n > 0; n--) out[pos++] = affixes[a++]; }
	private void word(int offset, int length, int t) {
		int type = transforms[t * 3 + 1], skip = 0, l = length;
		affix(transforms[t * 3]);
		if (type <= 9) l -= type; else if (type >= 12 && type <= 20) { skip = type - 11; l -= skip; }
		int start = pos;
		for (int i = 0; i < l; i++) out[pos++] = dictionary[offset + skip + i];
		if (type == 10 && l > 0) upper(start);
		else if (type == 11) for (int at = start, left = l; left > 0; ) { int step = upper(at); at += step; left -= step; }
		affix(transforms[t * 3 + 2]);
	}

	// ------------------------------------------------------------------ the stream

	/** The literals' (0), commands' (1) and distances' (2) blocks of a meta-block: how many types, the codes, what is left of the current block, its type and the one before */
	private final int[] types = new int[3], left = new int[3], current = new int[3], before = new int[3];
	private final int[][] typeTables = new int[3][], lengthTables = new int[3][];
	private void switchBlock(int k) {
		int c = symbol(typeTables[k]), t = c == 0 ? before[k] : c == 1 ? current[k] + 1 : c - 2;
		if (t >= types[k]) t -= types[k];
		before[k] = current[k]; current[k] = t; left[k] = blockLength(lengthTables[k]);
	}

	private void run() throws IOException {
		int wbits = 16;
		if (read(1) != 0) {
			int n = read(3);
			if (n != 0) wbits = 17 + n;
			else { int m = read(3); if (m == 1) throw fail("large windows are not supported"); wbits = m != 0 ? 8 + m : 17; }
		}
		int maxBackward = (1 << wbits) - 16, distanceIndex = 0; int[] distances = {16, 15, 11, 4};
		for (;;) {
			boolean isLast = read(1) != 0;
			if (isLast && read(1) != 0) return;
			int nibbles = read(2);
			if (nibbles == 3) { // metadata: skipped
				if (read(1) != 0) throw fail("reserved bit set");
				int skipBytes = read(2), skip = 0;
				for (int i = 0; i < skipBytes; i++) skip |= read(8) << 8 * i;
				if (skipBytes != 0) skip++;
				read(count & 7);
				while (skip > 0 && count >= 8) { read(8); skip--; }
				inPos += skip;
				if (isLast) return;
				continue;
			}
			int length = 0;
			for (int i = 0; i < nibbles + 4; i++) length |= read(4) << 4 * i;
			length++;
			if (inPos > input.length + 4) throw fail("truncated");
			if (pos + length + 32 > out.length) out = Arrays.copyOf(out, Math.max(pos + length + 32, out.length * 2));
			int end = pos + length;
			if (!isLast && read(1) != 0) { // not compressed
				read(count & 7);
				while (pos < end && count >= 8) out[pos++] = (byte) read(8);
				int n = end - pos;
				if (n > 0) { if (inPos + n > input.length) throw fail("truncated"); System.arraycopy(input, inPos, out, pos, n); inPos += n; pos += n; }
				continue;
			}
			for (int k = 0; k < 3; k++) {
				left[k] = 1 << 28; current[k] = 0; before[k] = 1;
				types[k] = varLenUint8() + 1;
				if (types[k] >= 2) { typeTables[k] = prefixCode(types[k] + 2); lengthTables[k] = prefixCode(26); left[k] = blockLength(lengthTables[k]); }
			}
			int postfix = read(2), direct = read(4) << postfix, postfixMask = (1 << postfix) - 1;
			int[] modes = new int[types[0]];
			for (int i = 0; i < types[0]; i++) modes[i] = read(2);
			int literalTrees = varLenUint8() + 1; int[] literalMap = contextMap(64 * types[0], literalTrees);
			int distanceTrees = varLenUint8() + 1; int[] distanceMap = contextMap(4 * types[2], distanceTrees);
			int[][] literals = new int[literalTrees][], commands = new int[types[1]][], distanceCodes = new int[distanceTrees][];
			for (int i = 0; i < literalTrees; i++) literals[i] = prefixCode(256);
			for (int i = 0; i < types[1]; i++) commands[i] = prefixCode(704);
			for (int i = 0; i < distanceTrees; i++) distanceCodes[i] = prefixCode(16 + direct + (48 << postfix));

			int lut = modes[0] << 9, mapAt = 0;
			while (pos < end) {
				if (left[1] == 0) switchBlock(1);
				left[1]--;
				int command = symbol(commands[current[1]]), cell = command >>> 6;
				int insertCode = CELL_INSERT[cell] + (command >>> 3 & 7), copyCode = CELL_COPY[cell] + (command & 7);
				int insert = INSERT_BASE[insertCode] + read(INSERT_BITS[insertCode]), copy = COPY_BASE[copyCode] + read(COPY_BITS[copyCode]);
				if (pos + insert > end) throw fail("literals past the meta-block");
				for (int i = 0; i < insert; i++) {
					if (left[0] == 0) { switchBlock(0); lut = modes[current[0]] << 9; mapAt = current[0] << 6; }
					left[0]--;
					int p1 = pos > 0 ? out[pos - 1] & 0xff : 0, p2 = pos > 1 ? out[pos - 2] & 0xff : 0;
					out[pos++] = (byte) symbol(literals[literalMap[mapAt + (context[lut + p1] | context[lut + 256 + p2])]]);
				}
				if (pos >= end) break;
				int distance, code = 0;
				if (cell < 2) { distanceIndex--; distance = distances[distanceIndex & 3]; }
				else {
					if (left[2] == 0) switchBlock(2);
					left[2]--;
					code = symbol(distanceCodes[distanceMap[(current[2] << 2) + (copy > 4 ? 3 : copy - 2)]]);
					if (code == 0) { distanceIndex--; distance = distances[distanceIndex & 3]; }
					else if (code < 4) distance = distances[distanceIndex + 3 - code & 3];
					else if (code < 16) {
						int base = code < 10 ? code - 4 : code - 10;
						distance = distances[distanceIndex + (code < 10 ? 3 : 2) & 3] + (0x605142 >>> 4 * base & 15) - 3;
						if (distance <= 0) distance = 0x7fffffff;
					} else if (code < 16 + direct) distance = code - 15;
					else {
						int d = code - direct - 16, h = d >>> postfix, n = 1 + (h >>> 1);
						distance = ((2 + (h & 1) << n) - 4 + read(n) << postfix) + (d & postfixMask) + direct + 1;
					}
				}
				int max = Math.min(pos, maxBackward);
				if (distance <= max) {
					distances[distanceIndex & 3] = distance; distanceIndex++;
					if (pos + copy > end) throw fail("copy past the meta-block");
					if (distance >= copy) { System.arraycopy(out, pos - distance, out, pos, copy); pos += copy; }
					else for (int i = 0; i < copy; i++, pos++) out[pos] = out[pos - distance];
				} else {
					if (copy < 4 || copy > 24) throw fail("bad dictionary reference");
					int id = distance - max - 1, nbits = SIZE_BITS[copy], t = id >>> nbits;
					if (t >= 121) throw fail("bad transform");
					word(OFFSETS[copy] + (id & (1 << nbits) - 1) * copy, copy, t);
					if (pos > end) throw fail("word past the meta-block");
				}
			}
			if (pos != end) throw fail("meta-block length");
			if (isLast) return;
		}
	}
}
