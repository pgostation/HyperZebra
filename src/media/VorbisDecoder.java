import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Ogg Vorbis (ENGINE-ASSETS-SPEC-ja.md §6, F3), written from the Vorbis I specification and the Ogg framing (RFC 3533):
 * the first Vorbis stream of an Ogg file decoded to 16-bit samples. Codebooks (Huffman with VQ lookup types 1 and 2), floor 0
 * (LSP) and floor 1, residue 0, 1 and 2, channel coupling, the windowed inverse MDCT (as a DCT-IV through a complex FFT) and
 * overlap-add; the granule positions trim the start and the end as the stream says. No JDK sound classes, so the browser
 * player has it too (HzSound); the desktop wraps {@link #stream} in an AudioInputStream (TSound).
 * Limits on sizes keep a hostile file small: a broken packet is skipped (its samples silent), a broken header is an error.
 */
final class VorbisDecoder {
	/** The samples of every channel, and the rate */
	static final class Pcm {
		final int channels, rate; final short[][] samples;
		Pcm(int channels, int rate, short[][] samples) { this.channels = channels; this.rate = rate; this.samples = samples; }
		int frames() { return samples.length == 0 ? 0 : samples[0].length; }
	}

	static final int MAX_CHANNELS = 8, MAX_SECONDS = 60 * 30;

	/** Whether the bytes are an Ogg file whose first stream is Vorbis */
	static boolean looksLikeVorbis(byte[] b) {
		if (b == null || b.length < 64 || b[0] != 'O' || b[1] != 'g' || b[2] != 'g' || b[3] != 'S') return false;
		int segs = b[26] & 0xff, at = 27 + segs;
		return at + 7 <= b.length && b[at] == 1 && b[at + 1] == 'v' && b[at + 2] == 'o' && b[at + 3] == 'r' && b[at + 4] == 'b' && b[at + 5] == 'i' && b[at + 6] == 's';
	}

	/** The whole sound */
	static Pcm decode(byte[] ogg) {
		Stream s = stream(ogg);
		List<short[][]> parts = new ArrayList<>();
		long total = 0;
		short[][] p;
		while ((p = s.next()) != null) { if (p[0].length > 0) { parts.add(p); total += p[0].length; } }
		if (total > (long) s.rate * MAX_SECONDS) throw new IllegalArgumentException("The sound is too long");
		short[][] out = new short[s.channels][(int) total];
		int at = 0;
		for (short[][] q : parts) { for (int c = 0; c < s.channels; c++) System.arraycopy(q[c], 0, out[c], at, q[c].length); at += q[0].length; }
		return new Pcm(s.channels, s.rate, out);
	}

	/** A decoder that gives the samples a packet at a time (the headers are read at once) */
	static Stream stream(byte[] ogg) { return new Stream(ogg); }

	// ============================================================ Ogg pages → packets

	/** The packets of the first Vorbis logical stream, with the granule position of the page each completes on */
	private static final class OggPackets {
		final byte[] b; int at; int serial = -1; boolean serialKnown;
		/** packets made but not handed out, their granules (-1: the page did not end there) and whether the page was the last */
		final ArrayList<byte[]> ready = new ArrayList<>(); final ArrayList<long[]> readyInfo = new ArrayList<>();
		java.io.ByteArrayOutputStream partial = new java.io.ByteArrayOutputStream();
		OggPackets(byte[] b) { this.b = b; }

		/** The next packet and its info {granule (or -1), last page 1/0}, or null at the end */
		byte[] next(long[] info) {
			while (ready.isEmpty()) if (!page()) return null;
			long[] i = readyInfo.remove(0);
			info[0] = i[0]; info[1] = i[1];
			return ready.remove(0);
		}

		/** Whether no packet is waiting and no page follows (a stream cut off, or one whose last page lacks the end flag) */
		boolean lastPage() {
			if (!ready.isEmpty()) return false;
			for (int n = at; n + 27 <= b.length; n++) if (b[n] == 'O' && b[n + 1] == 'g' && b[n + 2] == 'g' && b[n + 3] == 'S' && (int) le32(b, n + 14) == serial) return false;
			return true;
		}

		private boolean page() {
			while (true) {
				if (at + 27 > b.length) return false;
				if (b[at] != 'O' || b[at + 1] != 'g' || b[at + 2] != 'g' || b[at + 3] != 'S') {
					// lost: look for the next capture pattern
					int n = at + 1;
					while (n + 4 <= b.length && !(b[n] == 'O' && b[n + 1] == 'g' && b[n + 2] == 'g' && b[n + 3] == 'S')) n++;
					if (n + 27 > b.length) return false;
					at = n;
					continue;
				}
				int flags = b[at + 5] & 0xff;
				long granule = le64(b, at + 6);
				int ser = (int) le32(b, at + 14);
				int segs = b[at + 26] & 0xff;
				int body = at + 27 + segs;
				if (body > b.length) return false;
				int len = 0;
				for (int i = 0; i < segs; i++) len += b[at + 27 + i] & 0xff;
				boolean cut = body + len > b.length;
				if (cut) len = b.length - body;
				int start = at;
				at = body + len;
				if (!serialKnown) {
					// the first stream whose first packet is a Vorbis identification header
					if ((flags & 2) == 0 || segs == 0 || len < 7 || b[body] != 1 || b[body + 1] != 'v') continue;
					serial = ser; serialKnown = true;
				}
				if (ser != serial) continue;
				if ((flags & 1) == 0 && partial.size() > 0) partial.reset(); // a continued packet whose start was lost
				int p = body, made = 0;
				int lastComplete = -1;
				for (int i = 0; i < segs; i++) if ((b[start + 27 + i] & 0xff) < 255) lastComplete = i;
				// (a lacing value of 0 ends a packet too: one whose length is a multiple of 255, or an empty one; only a page cut
				// short stops early)
				for (int i = 0; i < segs && !(cut && p >= body + len); i++) {
					int l = Math.min(b[start + 27 + i] & 0xff, body + len - p);
					partial.write(b, p, l);
					p += l;
					if ((b[start + 27 + i] & 0xff) < 255) {
						if (partial.size() > 1 << 24) throw new IllegalArgumentException("An Ogg packet is too large");
						ready.add(partial.toByteArray());
						readyInfo.add(new long[]{i == lastComplete ? granule : -1, (flags & 4) != 0 && i == lastComplete ? 1 : 0});
						partial.reset();
						made++;
					}
				}
				if (made > 0) return true;
			}
		}
	}

	static long le32(byte[] b, int at) { return (b[at] & 0xffL) | (b[at + 1] & 0xffL) << 8 | (b[at + 2] & 0xffL) << 16 | (b[at + 3] & 0xffL) << 24; }
	static long le64(byte[] b, int at) { return le32(b, at) | le32(b, at + 4) << 32; }

	// ============================================================ bits

	/** Vorbis bit packing: least significant bit first; past the end every bit is 0 and eop is set */
	static final class Bits {
		final byte[] b; final int end; long pos; boolean eop;
		Bits(byte[] b) { this.b = b; this.end = b.length; }
		int read(int n) {
			if (n == 0) return 0;
			int v = 0;
			for (int i = 0; i < n; ) {
				int byteAt = (int) (pos >>> 3);
				if (byteAt >= end) { eop = true; pos += n - i; return v; }
				int bit = (int) (pos & 7);
				int take = Math.min(8 - bit, n - i);
				int bits = ((b[byteAt] & 0xff) >>> bit) & ((1 << take) - 1);
				v |= bits << i;
				i += take; pos += take;
			}
			return v;
		}
		long read64(int n) { long lo = read(Math.min(n, 24)) & 0xffffffL; return n > 24 ? lo | ((long) read(n - 24)) << 24 : lo; }
		/** The next n (≤ 24) bits without reading them (0 past the end) */
		int peek(int n) {
			int v = 0, i = 0;
			long p = pos;
			while (i < n) {
				int byteAt = (int) (p >>> 3);
				if (byteAt >= end) break;
				int bit = (int) (p & 7), take = Math.min(8 - bit, n - i);
				v |= (((b[byteAt] & 0xff) >>> bit) & ((1 << take) - 1)) << i;
				i += take; p += take;
			}
			return v;
		}
		long left() { return (long) end * 8 - pos; }
		boolean flag() { return read(1) != 0; }
	}

	static int ilog(long x) { int r = 0; while (x > 0) { r++; x >>>= 1; } return r; }

	// ============================================================ codebooks

	static final class Codebook {
		int dims, entries;
		byte[] lengths;
		/** the VQ vectors (entries × dims), or null for lookup type 0 */
		float[] vectors;
		/** decoding: a table of FAST bits (entry | length << 24, -1: longer or none) and a tree for longer codes */
		static final int FAST = 10;
		int[] fast;
		int[] tree; // node i: tree[2i], tree[2i+1] = child (≥ 0 node, < 0 ~entry, 0 at a node index > 0 never: root is 0)
		int nodes;
		int single = -1;

		int decode(Bits bits) {
			if (single >= 0) { bits.read(Math.max(1, lengths[single])); return bits.eop ? -1 : single; }
			if (fast == null) { bits.eop = true; return -1; }
			int v = fast[bits.peek(FAST)];
			if (v >= 0) {
				int len = v >>> 24;
				if (bits.left() < len) { bits.pos += len; bits.eop = true; return -1; }
				bits.pos += len;
				return v & 0xffffff;
			}
			int node = 0;
			for (int depth = 0; depth < 33; depth++) {
				int bit = bits.read(1);
				if (bits.eop) return -1;
				int child = tree[node * 2 + bit];
				if (child < 0) return ~child;
				if (child == 0) { bits.eop = true; return -1; } // an unused codeword
				node = child;
			}
			bits.eop = true;
			return -1;
		}
	}

	static Codebook codebook(Bits r) {
		if (r.read(24) != 0x564342) throw new IllegalArgumentException("A Vorbis codebook is broken");
		Codebook c = new Codebook();
		c.dims = r.read(16);
		c.entries = r.read(24);
		if (c.entries > 1 << 20 || c.dims == 0 && c.entries > 0) throw new IllegalArgumentException("A Vorbis codebook is too large");
		c.lengths = new byte[c.entries];
		boolean ordered = r.flag();
		if (!ordered) {
			boolean sparse = r.flag();
			for (int i = 0; i < c.entries; i++) {
				if (!sparse || r.flag()) c.lengths[i] = (byte) (r.read(5) + 1);
				else c.lengths[i] = 0;
			}
		} else {
			int cur = 0, len = r.read(5) + 1;
			while (cur < c.entries) {
				int num = r.read(ilog(c.entries - cur));
				if (cur + num > c.entries || len > 32) throw new IllegalArgumentException("A Vorbis codebook is broken");
				for (int i = 0; i < num; i++) c.lengths[cur + i] = (byte) len;
				cur += num; len++;
				if (r.eop) throw new IllegalArgumentException("A Vorbis codebook is cut short");
			}
		}
		int lookup = r.read(4);
		if (lookup == 1 || lookup == 2) {
			float min = float32(r.read64(32)), delta = float32(r.read64(32));
			int valueBits = r.read(4) + 1;
			boolean seq = r.flag();
			long values = lookup == 1 ? lookup1(c.entries, c.dims) : (long) c.entries * c.dims;
			if (values > 1 << 22 || (long) c.entries * c.dims > 1 << 24) throw new IllegalArgumentException("A Vorbis codebook is too large");
			int[] mult = new int[(int) values];
			for (int i = 0; i < values; i++) mult[i] = r.read(valueBits);
			c.vectors = new float[c.entries * c.dims];
			for (int e = 0; e < c.entries; e++) {
				if (c.lengths[e] == 0) continue;
				float last = 0;
				long div = 1;
				for (int i = 0; i < c.dims; i++) {
					int off = lookup == 1 ? (int) ((e / div) % values) : e * c.dims + i;
					float v = mult[off] * delta + min + last;
					if (seq) last = v;
					c.vectors[e * c.dims + i] = v;
					if (lookup == 1) div *= values;
				}
			}
		} else if (lookup != 0) throw new IllegalArgumentException("A Vorbis codebook has an unknown lookup type");
		if (r.eop) throw new IllegalArgumentException("The Vorbis setup header is cut short");
		build(c);
		return c;
	}

	/** Codewords as the specification assigns them (the lowest free codeword of each length, in entry order) */
	private static void build(Codebook c) {
		int used = 0, only = -1;
		for (int i = 0; i < c.entries; i++) if (c.lengths[i] > 0) { used++; only = i; }
		if (used == 0) return;
		if (used == 1) { c.single = only; return; }
		long[] available = new long[33];
		int[] code = new int[c.entries];
		int k = 0;
		while (c.lengths[k] == 0) k++;
		code[k] = 0;
		for (int i = 1; i <= c.lengths[k]; i++) available[i] = 1L << (32 - i);
		for (int i = k + 1; i < c.entries; i++) {
			int z = c.lengths[i];
			if (z == 0) continue;
			while (z > 0 && available[z] == 0) z--;
			if (z == 0) throw new IllegalArgumentException("A Vorbis codebook is overspecified");
			long res = available[z];
			available[z] = 0;
			code[i] = (int) res;
			for (int y = c.lengths[i]; y > z; y--) available[y] = res + (1L << (32 - y));
		}
		c.fast = new int[1 << Codebook.FAST];
		Arrays.fill(c.fast, -1);
		c.tree = new int[64];
		c.nodes = 1;
		for (int e = 0; e < c.entries; e++) {
			int len = c.lengths[e];
			if (len == 0) continue;
			int cw = code[e];
			if (len <= Codebook.FAST) {
				int rev = Integer.reverse(cw) & ((1 << len) - 1);
				for (int f = 0; f < 1 << (Codebook.FAST - len); f++) c.fast[rev | f << len] = e | len << 24;
			}
			int node = 0;
			for (int b = 0; b < len; b++) {
				int bit = (cw >>> (31 - b)) & 1;
				int slot = node * 2 + bit;
				if (b == len - 1) { c.tree[slot] = ~e; break; }
				int child = c.tree[slot];
				if (child <= 0) {
					if (child < 0) throw new IllegalArgumentException("A Vorbis codebook is broken");
					if (c.nodes * 2 + 2 > c.tree.length) c.tree = Arrays.copyOf(c.tree, c.tree.length * 2);
					child = c.nodes++;
					c.tree[slot] = child;
				}
				node = child;
			}
		}
	}

	static long lookup1(int entries, int dims) {
		long r = (long) Math.floor(Math.exp(Math.log(Math.max(entries, 1)) / dims));
		while (pow(r + 1, dims) <= entries) r++;
		while (r > 0 && pow(r, dims) > entries) r--;
		return r;
	}
	private static long pow(long b, int e) { long r = 1; for (int i = 0; i < e; i++) { r *= b; if (r > Integer.MAX_VALUE) return r; } return r; }

	static float float32(long x) {
		long mant = x & 0x1fffff, exp = (x & 0x7fe00000L) >>> 21;
		double m = (x & 0x80000000L) != 0 ? -mant : mant;
		return (float) (m * Math.pow(2, exp - 788));
	}

	// ============================================================ floors, residues, mappings, modes

	static final class Floor {
		int type;
		// floor 0
		int order, rate, barkSize, ampBits, ampOffset; int[] books0;
		// floor 1
		int[] partClass, classDims, classSub, classMaster; int[][] subBooks; int multiplier; int[] xs; int values;
		int[] sorted, low, high;
	}
	static final class Residue {
		int type, begin, end, partSize, classes, classbook; int[][] books;
	}
	static final class Mapping {
		int submaps; int[] magnitude, angle, mux, subFloor, subResidue;
	}
	static final class Mode { boolean block; int mapping; }

	private static Floor floor(Bits r, int books) {
		Floor f = new Floor();
		f.type = r.read(16);
		if (f.type == 0) {
			f.order = r.read(8); f.rate = r.read(16); f.barkSize = r.read(16); f.ampBits = r.read(6); f.ampOffset = r.read(8);
			int n = r.read(4) + 1;
			f.books0 = new int[n];
			for (int i = 0; i < n; i++) { f.books0[i] = r.read(8); if (f.books0[i] >= books) throw new IllegalArgumentException("A Vorbis floor names a missing codebook"); }
			if (f.order < 1 || f.barkSize < 1) throw new IllegalArgumentException("A Vorbis floor is broken");
			return f;
		}
		if (f.type != 1) throw new IllegalArgumentException("A Vorbis floor has an unknown type");
		int parts = r.read(5);
		f.partClass = new int[parts];
		int maxClass = -1;
		for (int i = 0; i < parts; i++) { f.partClass[i] = r.read(4); maxClass = Math.max(maxClass, f.partClass[i]); }
		f.classDims = new int[maxClass + 1]; f.classSub = new int[maxClass + 1]; f.classMaster = new int[maxClass + 1]; f.subBooks = new int[maxClass + 1][];
		for (int i = 0; i <= maxClass; i++) {
			f.classDims[i] = r.read(3) + 1;
			f.classSub[i] = r.read(2);
			if (f.classSub[i] > 0) { f.classMaster[i] = r.read(8); if (f.classMaster[i] >= books) throw new IllegalArgumentException("A Vorbis floor names a missing codebook"); }
			f.subBooks[i] = new int[1 << f.classSub[i]];
			for (int j = 0; j < f.subBooks[i].length; j++) { f.subBooks[i][j] = r.read(8) - 1; if (f.subBooks[i][j] >= books) throw new IllegalArgumentException("A Vorbis floor names a missing codebook"); }
		}
		f.multiplier = r.read(2) + 1;
		int rangeBits = r.read(4);
		int count = 2;
		for (int i = 0; i < parts; i++) count += f.classDims[f.partClass[i]];
		if (count > 65) throw new IllegalArgumentException("A Vorbis floor has too many points");
		f.xs = new int[count];
		f.xs[0] = 0; f.xs[1] = 1 << rangeBits;
		int at = 2;
		for (int i = 0; i < parts; i++) for (int j = 0; j < f.classDims[f.partClass[i]]; j++) f.xs[at++] = r.read(rangeBits);
		f.values = count;
		// the order of the points by x, and each point's neighbours among the points before it
		Integer[] idx = new Integer[count];
		for (int i = 0; i < count; i++) idx[i] = i;
		Arrays.sort(idx, (a, b) -> Integer.compare(f.xs[a], f.xs[b]));
		f.sorted = new int[count];
		for (int i = 0; i < count; i++) f.sorted[i] = idx[i];
		f.low = new int[count]; f.high = new int[count];
		for (int i = 2; i < count; i++) {
			int lo = 0, hi = 1, lx = -1, hx = Integer.MAX_VALUE;
			for (int j = 0; j < i; j++) {
				int x = f.xs[j];
				if (x < f.xs[i] && x > lx) { lx = x; lo = j; }
				if (x > f.xs[i] && x < hx) { hx = x; hi = j; }
			}
			f.low[i] = lo; f.high[i] = hi;
		}
		return f;
	}

	private static Residue readResidue(Bits r, int books) {
		Residue s = new Residue();
		s.type = r.read(16);
		if (s.type > 2) throw new IllegalArgumentException("A Vorbis residue has an unknown type");
		s.begin = r.read(24); s.end = r.read(24); s.partSize = r.read(24) + 1; s.classes = r.read(6) + 1; s.classbook = r.read(8);
		if (s.classbook >= books) throw new IllegalArgumentException("A Vorbis residue names a missing codebook");
		int[] cascade = new int[s.classes];
		for (int i = 0; i < s.classes; i++) {
			int low = r.read(3), high = r.flag() ? r.read(5) : 0;
			cascade[i] = high * 8 + low;
		}
		s.books = new int[s.classes][8];
		for (int i = 0; i < s.classes; i++) for (int j = 0; j < 8; j++) {
			s.books[i][j] = (cascade[i] & 1 << j) != 0 ? r.read(8) : -1;
			if (s.books[i][j] >= books) throw new IllegalArgumentException("A Vorbis residue names a missing codebook");
		}
		return s;
	}

	private static Mapping mapping(Bits r, int channels, int floors, int residues) {
		if (r.read(16) != 0) throw new IllegalArgumentException("A Vorbis mapping has an unknown type");
		Mapping m = new Mapping();
		m.submaps = r.flag() ? r.read(4) + 1 : 1;
		int steps = r.flag() ? r.read(8) + 1 : 0;
		m.magnitude = new int[steps]; m.angle = new int[steps];
		int bits = ilog(channels - 1);
		for (int i = 0; i < steps; i++) {
			m.magnitude[i] = r.read(bits); m.angle[i] = r.read(bits);
			if (m.magnitude[i] == m.angle[i] || m.magnitude[i] >= channels || m.angle[i] >= channels) throw new IllegalArgumentException("A Vorbis mapping is broken");
		}
		if (r.read(2) != 0) throw new IllegalArgumentException("A Vorbis mapping is broken");
		m.mux = new int[channels];
		if (m.submaps > 1) for (int i = 0; i < channels; i++) { m.mux[i] = r.read(4); if (m.mux[i] >= m.submaps) throw new IllegalArgumentException("A Vorbis mapping is broken"); }
		m.subFloor = new int[m.submaps]; m.subResidue = new int[m.submaps];
		for (int i = 0; i < m.submaps; i++) {
			r.read(8);
			m.subFloor[i] = r.read(8); m.subResidue[i] = r.read(8);
			if (m.subFloor[i] >= floors || m.subResidue[i] >= residues) throw new IllegalArgumentException("A Vorbis mapping is broken");
		}
		return m;
	}

	// ============================================================ the stream

	static final class Stream {
		final int channels, rate, block0, block1;
		private final OggPackets packets;
		private Codebook[] books; private Floor[] floors; private Residue[] residues; private Mapping[] mappings; private Mode[] modes;
		private float[][] prev; private int prevN;
		private final float[][] window = new float[2][];
		private final Imdct[] imdct = new Imdct[2];
		/** samples handed out, the granule the first page said (the start trim done), the end the last page says */
		private long made; private boolean startDone; private long endAt = -1; private boolean ended;
		private long skipFront;
		final String vendor;

		Stream(byte[] ogg) {
			packets = new OggPackets(ogg);
			long[] info = new long[2];
			byte[] id = packets.next(info);
			if (id == null || id.length < 30 || id[0] != 1) throw new IllegalArgumentException("This is not an Ogg Vorbis file");
			Bits r = new Bits(id);
			r.read(8); for (int i = 0; i < 6; i++) r.read(8);
			if (r.read(16) != 0 || r.read(16) != 0) throw new IllegalArgumentException("Only Vorbis I can be read");
			channels = r.read(8);
			rate = (int) r.read64(32);
			r.read64(32); r.read64(32); r.read64(32);
			block0 = 1 << r.read(4); block1 = 1 << r.read(4);
			if (channels < 1 || channels > MAX_CHANNELS || rate < 1 || rate > 384000 || block0 < 64 || block1 < block0 || block1 > 8192)
				throw new IllegalArgumentException("The Vorbis stream is broken");
			byte[] comment = packets.next(info);
			if (comment == null || comment.length < 7 || comment[0] != 3) throw new IllegalArgumentException("The Vorbis stream is broken");
			vendor = vendor(comment);
			byte[] setup = packets.next(info);
			if (setup == null || setup.length < 7 || setup[0] != 5) throw new IllegalArgumentException("The Vorbis stream is broken");
			setup(new Bits(setup));
			window[0] = new float[block0]; window[1] = new float[block1];
			imdct[0] = new Imdct(block0); imdct[1] = new Imdct(block1);
		}

		private static String vendor(byte[] c) {
			if (c.length < 11) return "";
			long len = le32(c, 7);
			if (len < 0 || 11 + len > c.length) return "";
			return new String(c, 11, (int) len, java.nio.charset.StandardCharsets.UTF_8);
		}

		private void setup(Bits r) {
			for (int i = 0; i < 7; i++) r.read(8);
			int n = r.read(8) + 1;
			books = new Codebook[n];
			for (int i = 0; i < n; i++) books[i] = codebook(r);
			int times = r.read(6) + 1;
			for (int i = 0; i < times; i++) if (r.read(16) != 0) throw new IllegalArgumentException("The Vorbis setup header is broken");
			floors = new Floor[r.read(6) + 1];
			for (int i = 0; i < floors.length; i++) floors[i] = floor(r, n);
			residues = new Residue[r.read(6) + 1];
			for (int i = 0; i < residues.length; i++) residues[i] = readResidue(r, n);
			mappings = new Mapping[r.read(6) + 1];
			for (int i = 0; i < mappings.length; i++) mappings[i] = mapping(r, channels, floors.length, residues.length);
			modes = new Mode[r.read(6) + 1];
			for (int i = 0; i < modes.length; i++) {
				Mode m = new Mode();
				m.block = r.flag();
				if (r.read(16) != 0 || r.read(16) != 0) throw new IllegalArgumentException("The Vorbis setup header is broken");
				m.mapping = r.read(8);
				if (m.mapping >= mappings.length) throw new IllegalArgumentException("The Vorbis setup header is broken");
				modes[i] = m;
			}
			if (!r.flag() || r.eop) throw new IllegalArgumentException("The Vorbis setup header is broken");
			for (Floor f : floors) if (f.type == 0) for (int b : f.books0) if (books[b].vectors == null) throw new IllegalArgumentException("The Vorbis setup header is broken");
		}

		/** The next decoded samples (none for the first packet), or null at the end */
		short[][] next() {
			while (true) {
				if (ended) return null;
				long[] info = new long[2];
				byte[] p = packets.next(info);
				if (p == null) { ended = true; return null; }
				short[][] out = packet(p);
				if (out == null) out = new short[channels][0];
				int len = out[0].length;
				// the end: the last page's granule is the stream's length in samples
				if (info[0] >= 0 && (info[1] == 1 || packets.lastPage())) endAt = info[0]; // (a last page without the end flag says it too)
				// the start: the first page that completes an audio packet says where its last sample is
				if (!startDone && info[0] >= 0) {
					startDone = true;
					long have = made + len;
					if (info[1] == 0 && have > info[0]) skipFront = have - info[0];
				}
				int from = 0;
				if (skipFront > 0) { int s = (int) Math.min(skipFront, len); from = s; skipFront -= s; }
				long upTo = len;
				if (endAt >= 0) upTo = Math.max(from, Math.min(len, endAt - made + from));
				if (from > 0 || upTo < len) {
					short[][] t = new short[channels][(int) (upTo - from)];
					for (int c = 0; c < channels; c++) System.arraycopy(out[c], from, t[c], 0, t[c].length);
					out = t;
				}
				made += out[0].length;
				if (endAt >= 0 && made >= endAt) ended = true;
				return out;
			}
		}

		/** One audio packet's samples (from the last window's centre to this one's), or null for the first or a broken one */
		private short[][] packet(byte[] p) {
			Bits r = new Bits(p);
			if (r.read(1) != 0) return null; // not an audio packet
			int modeNo = r.read(ilog(modes.length - 1));
			if (modeNo >= modes.length) return null;
			Mode mode = modes[modeNo];
			int n = mode.block ? block1 : block0;
			boolean prevLong = true, nextLong = true;
			if (mode.block) { prevLong = r.flag(); nextLong = r.flag(); }
			if (r.eop) return null;
			Mapping map = mappings[mode.mapping];
			int half = n / 2;
			float[][] floorCurve = new float[channels][];
			boolean[] noResidue = new boolean[channels];
			for (int c = 0; c < channels; c++) {
				Floor f = floors[map.subFloor[map.mux[c]]];
				float[] curve = new float[half];
				boolean used = f.type == 1 ? floor1(f, r, curve, half) : floor0(f, r, curve, half);
				if (r.eop) used = false;
				floorCurve[c] = used ? curve : null;
				noResidue[c] = !used;
			}
			r.eop = false; // (a floor cut short leaves its channel silent; the residue may still be there)
			for (int i = 0; i < map.magnitude.length; i++) {
				if (!noResidue[map.magnitude[i]] || !noResidue[map.angle[i]]) { noResidue[map.magnitude[i]] = false; noResidue[map.angle[i]] = false; }
			}
			float[][] res = new float[channels][half];
			for (int s = 0; s < map.submaps; s++) {
				int count = 0;
				for (int c = 0; c < channels; c++) if (map.mux[c] == s) count++;
				float[][] vs = new float[count][];
				boolean[] skip = new boolean[count];
				int k = 0;
				for (int c = 0; c < channels; c++) if (map.mux[c] == s) { vs[k] = res[c]; skip[k] = noResidue[c]; k++; }
				residue(residues[map.subResidue[s]], r, vs, skip, half);
			}
			for (int i = map.magnitude.length - 1; i >= 0; i--) {
				float[] mag = res[map.magnitude[i]], ang = res[map.angle[i]];
				for (int j = 0; j < half; j++) {
					float m = mag[j], a = ang[j], nm, na;
					if (m > 0) { if (a > 0) { nm = m; na = m - a; } else { na = m; nm = m + a; } }
					else { if (a > 0) { nm = m; na = m + a; } else { na = m; nm = m - a; } }
					mag[j] = nm; ang[j] = na;
				}
			}
			int bi = mode.block ? 1 : 0;
			float[][] cur = new float[channels][];
			float[] win = windowFor(n, mode.block, prevLong, nextLong);
			for (int c = 0; c < channels; c++) {
				float[] spec = res[c];
				float[] fc = floorCurve[c];
				if (fc == null) Arrays.fill(spec, 0);
				else for (int j = 0; j < half; j++) spec[j] *= fc[j];
				float[] t = imdct[bi].inverse(spec);
				for (int j = 0; j < n; j++) t[j] *= win[j];
				cur[c] = t;
			}
			short[][] out = null;
			if (prev != null) {
				int len = prevN / 4 + n / 4;
				out = new short[channels][len];
				for (int c = 0; c < channels; c++) {
					float[] pv = prev[c], cv = cur[c];
					short[] o = out[c];
					for (int k = 0; k < len; k++) {
						int t = prevN / 2 + k;
						int j = t - prevN * 3 / 4 + n / 4;
						float v = (t < prevN ? pv[t] : 0) + (j >= 0 && j < n ? cv[j] : 0);
						int s = Math.round(v * 32768f);
						o[k] = (short) (s > 32767 ? 32767 : s < -32768 ? -32768 : s);
					}
				}
			}
			prev = cur; prevN = n;
			return out;
		}

		private final java.util.HashMap<Integer, float[]> windows = new java.util.HashMap<>();
		/** The window of a block: the slopes as long as the neighbour blocks allow, 0 outside them, 1 between */
		private float[] windowFor(int n, boolean longBlock, boolean prevLong, boolean nextLong) {
			int key = n << 2 | (longBlock && !prevLong ? 1 : 0) | (longBlock && !nextLong ? 2 : 0);
			float[] w = windows.get(key);
			if (w != null) return w;
			w = new float[n];
			int ls, le, rs, re;
			if (longBlock && !prevLong) { ls = n / 4 - block0 / 4; le = n / 4 + block0 / 4; } else { ls = 0; le = n / 2; }
			if (longBlock && !nextLong) { rs = n * 3 / 4 - block0 / 4; re = n * 3 / 4 + block0 / 4; } else { rs = n / 2; re = n; }
			int ln = le - ls, rn = re - rs;
			for (int i = ls; i < le; i++) { double x = Math.sin((i - ls + 0.5) / ln * Math.PI / 2); w[i] = (float) Math.sin(Math.PI / 2 * x * x); }
			for (int i = le; i < rs; i++) w[i] = 1;
			for (int i = rs; i < re; i++) { double x = Math.sin((re - i - 0.5) / rn * Math.PI / 2); w[i] = (float) Math.sin(Math.PI / 2 * x * x); }
			windows.put(key, w);
			return w;
		}

		private static final int[] RANGE = {256, 128, 86, 64};

		private boolean floor1(Floor f, Bits r, float[] out, int half) {
			if (!r.flag()) return false;
			int range = RANGE[f.multiplier - 1];
			int[] y = new int[f.values];
			int bits = ilog(range - 1);
			y[0] = r.read(bits); y[1] = r.read(bits);
			int off = 2;
			for (int i = 0; i < f.partClass.length; i++) {
				int cls = f.partClass[i], cdim = f.classDims[cls], cbits = f.classSub[cls], csub = (1 << cbits) - 1, cval = 0;
				if (cbits > 0) { cval = books[f.classMaster[cls]].decode(r); if (cval < 0) return false; }
				for (int j = 0; j < cdim; j++) {
					int book = f.subBooks[cls][cval & csub];
					cval >>>= cbits;
					if (book >= 0) { int v = books[book].decode(r); if (v < 0) return false; y[off + j] = v; }
					else y[off + j] = 0;
				}
				off += cdim;
			}
			if (r.eop) return false;
			int[] fy = new int[f.values];
			boolean[] step2 = new boolean[f.values];
			fy[0] = y[0]; fy[1] = y[1]; step2[0] = step2[1] = true;
			for (int i = 2; i < f.values; i++) {
				int lo = f.low[i], hi = f.high[i];
				int pred = renderPoint(f.xs[lo], fy[lo], f.xs[hi], fy[hi], f.xs[i]);
				int val = y[i], highroom = range - pred, lowroom = pred;
				int room = highroom < lowroom ? highroom * 2 : lowroom * 2;
				if (val != 0) {
					step2[lo] = step2[hi] = step2[i] = true;
					if (val >= room) fy[i] = highroom > lowroom ? val - lowroom + pred : pred - val + highroom - 1;
					else fy[i] = (val & 1) != 0 ? pred - (val + 1) / 2 : pred + val / 2;
				} else fy[i] = pred;
			}
			int[] curve = new int[half];
			int lx = 0, ly = fy[f.sorted[0]] * f.multiplier, hx = 0, hy = ly;
			for (int k = 1; k < f.values; k++) {
				int i = f.sorted[k];
				if (step2[i]) {
					hy = fy[i] * f.multiplier; hx = f.xs[i];
					renderLine(lx, ly, hx, hy, curve, half);
					lx = hx; ly = hy;
				}
			}
			if (hx < half) renderLine(hx, hy, half, hy, curve, half);
			for (int i = 0; i < half; i++) out[i] = DB[Math.max(0, Math.min(255, curve[i]))];
			return true;
		}
		private static int renderPoint(int x0, int y0, int x1, int y1, int x) {
			int dy = y1 - y0, adx = x1 - x0, ady = Math.abs(dy);
			if (adx == 0) return y0;
			int err = ady * (x - x0), off = err / adx;
			return dy < 0 ? y0 - off : y0 + off;
		}
		private static void renderLine(int x0, int y0, int x1, int y1, int[] v, int n) {
			int dy = y1 - y0, adx = x1 - x0;
			if (adx <= 0) return;
			int ady = Math.abs(dy), base = dy / adx, x = x0, y = y0, err = 0;
			int sy = dy < 0 ? base - 1 : base + 1;
			ady -= Math.abs(base) * adx;
			if (x < n && x >= 0) v[x] = y;
			for (x = x0 + 1; x < x1; x++) {
				err += ady;
				if (err >= adx) { err -= adx; y += sy; } else y += base;
				if (x < n && x >= 0) v[x] = y;
			}
		}

		private boolean floor0(Floor f, Bits r, float[] out, int half) {
			int amp = r.read(f.ampBits);
			if (amp <= 0 || r.eop) return false;
			int bookNo = r.read(ilog(f.books0.length));
			if (bookNo >= f.books0.length) return false;
			Codebook book = books[f.books0[bookNo]];
			float[] coeff = new float[f.order + book.dims];
			int have = 0; float last = 0;
			while (have < f.order) {
				int e = book.decode(r);
				if (e < 0) return false;
				for (int k = 0; k < book.dims; k++) coeff[have + k] = book.vectors[e * book.dims + k] + last;
				last = coeff[have + book.dims - 1];
				have += book.dims;
			}
			int[] map = new int[half + 1];
			double barkNyq = bark(.5 * f.rate);
			for (int i = 0; i < half; i++) map[i] = (int) Math.min(f.barkSize - 1, Math.floor(bark(f.rate * (double) i / (2.0 * half)) * f.barkSize / barkNyq));
			map[half] = -1;
			double[] cosc = new double[f.order];
			for (int j = 0; j < f.order; j++) cosc[j] = Math.cos(coeff[j]);
			int i = 0;
			while (i < half) {
				double w = Math.PI * map[i] / f.barkSize, cw = Math.cos(w), p, q;
				if ((f.order & 1) != 0) {
					p = 1 - cw * cw;
					for (int j = 0; j <= (f.order - 3) / 2; j++) { double d = cosc[2 * j + 1] - cw; p *= 4 * d * d; }
					q = 0.25;
					for (int j = 0; j <= (f.order - 1) / 2; j++) { double d = cosc[2 * j] - cw; q *= 4 * d * d; }
				} else {
					p = 1 - cw; q = 1 + cw;
					for (int j = 0; j <= (f.order - 2) / 2; j++) { double d = cosc[2 * j + 1] - cw; p *= 4 * d * d; double e = cosc[2 * j] - cw; q *= 4 * e * e; }
				}
				double v = Math.exp(.11512925 * (amp * f.ampOffset / (((1 << f.ampBits) - 1) * Math.sqrt(p + q)) - f.ampOffset));
				int cond = map[i];
				do { out[i++] = (float) v; } while (i < half && map[i] == cond);
			}
			return true;
		}
		private static double bark(double x) { return 13.1 * Math.atan(.00074 * x) + 2.24 * Math.atan(.0000000185 * x * x) + .0001 * x; }

		private void residue(Residue s, Bits r, float[][] vs, boolean[] skip, int half) {
			int ch = vs.length;
			if (s.type == 2) {
				boolean any = false;
				for (boolean b : skip) if (!b) any = true;
				if (!any) return;
				float[] inter = new float[half * ch];
				residueVectors(s, r, new float[][]{inter}, new boolean[]{false}, half * ch, true);
				for (int i = 0; i < half; i++) for (int c = 0; c < ch; c++) vs[c][i] += inter[i * ch + c];
				return;
			}
			residueVectors(s, r, vs, skip, half, s.type == 1);
		}
		private void residueVectors(Residue s, Bits r, float[][] vs, boolean[] skip, int size, boolean interleaved) {
			int begin = Math.min(s.begin, size), end = Math.min(s.end, size);
			int toRead = end - begin;
			if (toRead <= 0) return;
			int parts = toRead / s.partSize;
			Codebook cb = books[s.classbook];
			int per = Math.max(1, cb.dims);
			int ch = vs.length;
			int[][] cls = new int[ch][parts + per];
			for (int pass = 0; pass < 8; pass++) {
				int pc = 0;
				while (pc < parts) {
					if (pass == 0) {
						for (int j = 0; j < ch; j++) {
							if (skip[j]) continue;
							int temp = cb.decode(r);
							if (temp < 0) return;
							for (int i = per - 1; i >= 0; i--) { cls[j][i + pc] = temp % s.classes; temp /= s.classes; }
						}
					}
					for (int i = 0; i < per && pc < parts; i++, pc++) {
						for (int j = 0; j < ch; j++) {
							if (skip[j]) continue;
							int book = s.books[cls[j][pc]][pass];
							if (book < 0) continue;
							Codebook b = books[book];
							if (b.vectors == null || b.dims == 0) return;
							int off = begin + pc * s.partSize;
							float[] v = vs[j];
							if (!interleaved) {
								int step = s.partSize / b.dims;
								for (int k = 0; k < step; k++) {
									int e = b.decode(r);
									if (e < 0) return;
									int vb = e * b.dims;
									for (int d = 0; d < b.dims; d++) { int at = off + k + d * step; if (at < v.length) v[at] += b.vectors[vb + d]; }
								}
							} else {
								int k = 0;
								while (k < s.partSize) {
									int e = b.decode(r);
									if (e < 0) return;
									int vb = e * b.dims;
									for (int d = 0; d < b.dims && k < s.partSize; d++, k++) { int at = off + k; if (at < v.length) v[at] += b.vectors[vb + d]; }
								}
							}
						}
					}
				}
			}
		}
	}

	/** floor1_inverse_dB_table: 140 dB in 256 steps of 0.546875 dB, the top one 1.0 */
	static final float[] DB = new float[256];
	static { for (int i = 0; i < 256; i++) DB[i] = (float) Math.pow(10, (i - 255) * 140.0 / 256 / 20); }

	// ============================================================ inverse MDCT

	/**
	 * y[i] = Σ X[k] cos(2π/N (i + 1/2 + N/4)(k + 1/2)) without scaling (the specification's), from a DCT-IV of N/2 points:
	 * the DCT-IV z through an N/4-point complex FFT (pre- and post-twiddle), then y from z by its symmetries.
	 */
	static final class Imdct {
		final int n, m, q;
		final float[] preCos, preSin, postCos, postSin, fftCos, fftSin;
		final int[] rev;
		Imdct(int n) {
			this.n = n; m = n / 2; q = m / 2;
			preCos = new float[q]; preSin = new float[q]; postCos = new float[q]; postSin = new float[q];
			for (int i = 0; i < q; i++) {
				double a = -Math.PI * (i + 0.25) / m; preCos[i] = (float) Math.cos(a); preSin[i] = (float) Math.sin(a);
				double b = -Math.PI * i / m; postCos[i] = (float) Math.cos(b); postSin[i] = (float) Math.sin(b);
			}
			fftCos = new float[q / 2 + 1]; fftSin = new float[q / 2 + 1];
			for (int i = 0; i <= q / 2; i++) { double a = -2 * Math.PI * i / q; fftCos[i] = (float) Math.cos(a); fftSin[i] = (float) Math.sin(a); }
			rev = new int[q];
			int bits = Integer.numberOfTrailingZeros(q);
			for (int i = 0; i < q; i++) rev[i] = bits == 0 ? 0 : Integer.reverse(i) >>> (32 - bits);
		}
		float[] inverse(float[] x) {
			float[] re = new float[q], im = new float[q];
			for (int i = 0; i < q; i++) {
				float a = x[2 * i], b = x[m - 1 - 2 * i];
				int j = rev[i];
				re[j] = a * preCos[i] - b * preSin[i];
				im[j] = a * preSin[i] + b * preCos[i];
			}
			for (int size = 2; size <= q; size <<= 1) {
				int halfSize = size / 2, step = q / size;
				for (int start = 0; start < q; start += size) {
					for (int k = 0; k < halfSize; k++) {
						float wr = fftCos[k * step], wi = fftSin[k * step];
						int a = start + k, b = a + halfSize;
						float tr = re[b] * wr - im[b] * wi, ti = re[b] * wi + im[b] * wr;
						re[b] = re[a] - tr; im[b] = im[a] - ti;
						re[a] += tr; im[a] += ti;
					}
				}
			}
			float[] z = new float[m];
			for (int k = 0; k < q; k++) {
				float ur = re[k] * postCos[k] - im[k] * postSin[k], ui = re[k] * postSin[k] + im[k] * postCos[k];
				z[2 * k] = ur; z[m - 1 - 2 * k] = -ui;
			}
			float[] y = new float[n];
			int h = m / 2;
			for (int i = 0; i < h; i++) y[i] = z[i + h];
			for (int i = h; i < 3 * h; i++) y[i] = -z[2 * m - 1 - (i + h)];
			for (int i = 3 * h; i < n; i++) y[i] = -z[i + h - 2 * m];
			return y;
		}
	}
}
