import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Puts a classic program's compiled PowerPC code into the built web player (player-classic.wasm, player-classic-3d.wasm),
 * for "Export as Application…": the regions {@link PpcJit#compileAhead} makes become functions of the player's WebAssembly
 * module ({@link PpcWasmCode}), added behind its own. TeaVM, which builds the player, does not run: the export takes about a
 * second where a new build of the whole player took most of a minute.
 * <p>
 * The player has places for this (tools/wasm-core/web-src/WebPpcLink.java): functions exported as "hzppc.…". Two of them get a
 * new body here - hzppc.run calls the region's function, hzppc.table gives the player the list of sections and regions -, the
 * others tell which structure, field, array and function of the module each name is; the module is TeaVM's output, its numbers
 * are others in every build. A player without them, or one that looks different from what is read here, is refused
 * ({@link PpcWasmCode.Unsupported}).
 * <p>
 * What is added stands behind what is there, so that no number in the player's own code changes: one function type, the
 * regions' functions, a table with them (the player has none of its own). So the new module is the player's bytes but for a
 * few, with the added ones between: the export keeps the player's file as it is (Brotli, made when the player was built)
 * and writes the rest into a small file of its own ({@link Result#patch}), from which the page's worker (worker.js linked)
 * makes the module. MandelBrowser's download is 4.6 MB in place of the 6.8 MB of the whole module with gzip.
 */
final class PpcWasmLink {
	/** A code section's compiled regions */
	static final class Section {
		/** PpcAot.hash and the length of the section's bytes: what the player knows it by */
		final long hash; final int length;
		final List<PpcJit.AotRegion> regions;
		Section(long hash, int length, List<PpcJit.AotRegion> regions) { this.hash = hash; this.length = length; this.regions = regions; }
	}

	/** What link() did: the regions in the module, those left to the interpreter (why, the first one) */
	static final class Result {
		/**
		 * How the module comes out of the player (numbers: 32 bits, little-endian): "HZPL", the format (1), the player's SHA-256
		 * (32 bytes) and length, the module's length, the number of pieces; for each piece where it stands in the player (-1: among
		 * the added bytes, which are taken in order) and its length; the added bytes. {@link #apply} and worker.js read it
		 */
		byte[] patch; int regions, instructions, left; String leftWhy;
		/** The bytes the module grew by */
		int added;
	}
	private static final int PATCH = 0x4c505a48, FORMAT = 1, HEAD = 8 + 32 + 12; // ("HZPL")

	/** The module: {@code patch}'s pieces of {@code player} (not compressed) and of its own */
	static byte[] apply(byte[] player, byte[] patch) {
		java.nio.ByteBuffer p = java.nio.ByteBuffer.wrap(patch).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		if (patch.length < HEAD || p.getInt() != PATCH || p.getInt() != FORMAT) throw new IllegalArgumentException("not a patch");
		byte[] hash = new byte[32]; p.get(hash);
		if (p.getInt() != player.length || !Arrays.equals(hash, sha256(player))) throw new IllegalArgumentException("a patch for another player");
		byte[] module = new byte[p.getInt()]; int pieces = p.getInt(), added = HEAD + 8 * pieces, n = 0;
		for (int i = 0; i < pieces; i++) {
			int from = p.getInt(), length = p.getInt();
			if (from >= 0) System.arraycopy(player, from, module, n, length); else { System.arraycopy(patch, added, module, n, length); added += length; }
			n += length;
		}
		if (n != module.length || added != patch.length) throw new IllegalArgumentException("a damaged patch");
		return module;
	}
	private static byte[] sha256(byte[] b) {
		try { return java.security.MessageDigest.getInstance("SHA-256").digest(b); } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}

	/** The sections of the player that this reads or changes, by WebAssembly's numbers */
	private static final int TYPE = 1, IMPORT = 2, FUNCTION = 3, TABLE = 4, EXPORT = 7, ELEMENT = 9, CODE = 10, TAG = 13;

	private final byte[] b;
	private final int[] from = new int[16], to = new int[16];
	/** Each type: its kind (0x60 a function, 0x5f a structure, 0x5e an array), the types in it (a function's: the parameters, then the results) */
	private final List<Integer> kinds = new ArrayList<>(); private final List<List<byte[]>> parts = new ArrayList<>(); private final List<Integer> parameters = new ArrayList<>();
	private int importedFunctions;
	private int[] functionTypes;
	/** Where each function's body is (its own functions, without the imported ones): the body after its size, and its end */
	private int[] bodyFrom, bodyTo;
	private final Map<String, Integer> functions = new HashMap<>(); // exported ones
	private int tag = -1; private byte[] tagType;

	private static PpcWasmCode.Unsupported no(String why) { return new PpcWasmCode.Unsupported("the web player cannot be linked: " + why); }

	// ------------------------------------------------------------------ reading the module

	/** A place in the module */
	private final class In {
		int p;
		In(int at) { p = at; }
		int u1() { if (p >= b.length) throw no("it is cut off"); return b[p++] & 0xff; }
		int u32() { int v = 0; for (int s = 0; ; s += 7) { int x = u1(); v |= (x & 0x7f) << s; if (x < 0x80) return v; if (s > 28) throw no("a number"); } }
		long s64() { long v = 0; for (int s = 0; ; s += 7) { int x = u1(); v |= (long) (x & 0x7f) << s; if (x < 0x80) return s + 7 < 64 && (x & 0x40) != 0 ? v | -1L << s + 7 : v; } }
		String name() { int n = u32(); String s = new String(b, p, n, java.nio.charset.StandardCharsets.UTF_8); p += n; return s; }
		byte[] type() {
			int at = p, t = u1();
			if (t == 0x63 || t == 0x64) s64(); else if (t < 0x60 || t > 0x7f) throw no("a type " + Integer.toHexString(t));
			return Arrays.copyOfRange(b, at, p);
		}
		void limits() { int f = u1(); u32(); if ((f & 1) != 0) u32(); }
		/** A constant expression */
		void expression() {
			for (;;) {
				int op = u1();
				if (op == 0x0b) return;
				if (op == 0x41 || op == 0x42 || op == 0xd0) s64(); else if (op == 0x23 || op == 0xd2) u32(); else throw no("an expression");
			}
		}
	}

	private PpcWasmLink(byte[] player) {
		b = player;
		if (b.length < 8 || b[0] != 0 || b[1] != 'a' || b[2] != 's' || b[3] != 'm') throw no("it is no WebAssembly module");
		for (In in = new In(8); in.p < b.length; ) {
			int id = in.u1(), size = in.u32();
			if (id > 0 && id < 16) { from[id] = in.p; to[id] = in.p + size; }
			in.p += size;
		}
		if (from[TYPE] == 0 || from[FUNCTION] == 0 || from[EXPORT] == 0 || from[CODE] == 0 || from[TAG] == 0) throw no("a section is missing");
		if (from[TABLE] != 0) throw no("it has a table"); // (regions' functions would need a table number behind it)
		types(); imports(); functions(); exports();
	}

	private void types() {
		In in = new In(from[TYPE]);
		for (int n = in.u32(); n > 0; n--) {
			int k = b[in.p] & 0xff, group = 1;
			if (k == 0x4e) { in.u1(); group = in.u32(); }
			while (group-- > 0) {
				k = in.u1();
				if (k == 0x50 || k == 0x4f) { for (int s = in.u32(); s > 0; s--) in.u32(); k = in.u1(); }
				List<byte[]> l = new ArrayList<>(); int count = 0;
				if (k == 0x60) { count = in.u32(); for (int i = 0; i < count; i++) l.add(in.type()); for (int i = in.u32(); i > 0; i--) l.add(in.type()); }
				else if (k == 0x5f) for (int i = in.u32(); i > 0; i--) { l.add(in.type()); in.u1(); }
				else if (k == 0x5e) { l.add(in.type()); in.u1(); }
				else throw no("a type " + Integer.toHexString(k));
				kinds.add(k); parts.add(l); parameters.add(count);
			}
		}
	}

	private void imports() {
		if (from[IMPORT] == 0) return;
		In in = new In(from[IMPORT]);
		for (int n = in.u32(); n > 0; n--) {
			in.name(); in.name();
			switch (in.u1()) {
				case 0: in.u32(); importedFunctions++; break;
				case 1: throw no("it has a table");
				case 2: in.limits(); break;
				case 3: in.type(); in.u1(); break;
				default: throw no("an import"); // (an imported tag would shift the tags' numbers)
			}
		}
	}

	private void functions() {
		In in = new In(from[FUNCTION]);
		functionTypes = new int[in.u32()];
		for (int i = 0; i < functionTypes.length; i++) functionTypes[i] = in.u32();
		bodyFrom = new int[functionTypes.length]; bodyTo = new int[functionTypes.length];
		in = new In(from[CODE]);
		if (in.u32() != functionTypes.length) throw no("its functions' count");
		for (int i = 0; i < bodyFrom.length; i++) { int size = in.u32(); bodyFrom[i] = in.p; in.p += size; bodyTo[i] = in.p; }
	}

	private void exports() {
		In in = new In(from[EXPORT]);
		for (int n = in.u32(); n > 0; n--) {
			String name = in.name(); int kind = in.u1(), index = in.u32();
			if (kind == 0 && name.startsWith("hzppc.")) functions.put(name.substring(6), index);
			if (kind == 4 && name.equals("teavm.javaException")) tag = index;
		}
		if (functions.isEmpty()) throw no("it has no places for compiled code (a player built before they came)");
		if (tag < 0) throw no("its exceptions");
		in = new In(from[TAG]);
		int tags = in.u32(), type = -1;
		for (int i = 0; i < tags; i++) { in.u1(); int t = in.u32(); if (i == tag) type = t; }
		if (type < 0 || parts.get(type).size() != 1) throw no("its exceptions");
		tagType = parts.get(type).get(0);
	}

	/** The type of an exported function's parameter, or of its result (i = the number of parameters) */
	private byte[] typeOf(String name, int i) { return parts.get(functionTypes[own(name)]).get(i); }
	/** An exported function's place among the module's own functions */
	private int own(String name) {
		Integer f = functions.get(name);
		if (f == null || f < importedFunctions) throw no("no function " + name);
		return f - importedFunctions;
	}
	/** The type a reference type is of: its number */
	private int index(byte[] ref) {
		if (ref[0] != 0x63 && ref[0] != 0x64) throw no("no reference");
		long v = 0; int s = 0;
		for (int i = 1; i < ref.length; i++, s += 7) v |= (long) (ref[i] & 0x7f) << s;
		if (v < 0 || v >= kinds.size() || (ref[ref.length - 1] & 0x40) != 0) throw no("a reference to no structure");
		return (int) v;
	}

	/** The structure field a getter or setter (hzppc.get.…, hzppc.set.…) uses: {structure, field, 1 when it is a packed one} */
	private int[] field(String name, boolean put) {
		int f = own(name); In in = new In(bodyFrom[f]); int[] found = null;
		for (int n = in.u32(); n > 0; n--) { in.u32(); in.type(); }
		while (in.p < bodyTo[f]) { // (the null check TeaVM puts before it, then the one access)
			int op = in.u1();
			switch (op) {
				case 0x00: case 0x0b: case 0x0f: case 0x1a: case 0xd1: case 0xd4: case 0x45: break;
				case 0x02: case 0x04: if (b[in.p] == 0x40) in.p++; else if ((b[in.p] & 0xff) >= 0x63 && (b[in.p] & 0xff) < 0x80) in.type(); else in.s64(); break;
				case 0x08: case 0x0c: case 0x0d: case 0x10: case 0x20: case 0x21: case 0x22: case 0xd5: case 0xd6: in.u32(); break;
				case 0xfb: {
					int gc = in.u1();
					if (gc < 2 || gc > 5 || found != null || put != (gc == 5)) throw no(name + " is not read");
					found = new int[]{in.u32(), in.u32(), gc == 3 || gc == 4 ? 1 : 0}; break;
				}
				default: throw no(name + " is not read (" + Integer.toHexString(op) + ")");
			}
		}
		if (found == null) throw no(name + " is not read");
		return found;
	}

	/** A Java array: {its structure, the field with the elements, the elements' array type} */
	private int[] array(byte[] ref, int element) {
		int t = index(ref); List<byte[]> fields = parts.get(t);
		if (kinds.get(t) != 0x5f) throw no("an array");
		for (int i = fields.size() - 1; i >= 0; i--) {
			byte[] f = fields.get(i);
			if (f[0] != 0x63 && f[0] != 0x64 || (f[f.length - 1] & 0x40) != 0) continue;
			int a = index(f);
			if (kinds.get(a) == 0x5e && parts.get(a).get(0)[0] == element) return new int[]{t, i, a};
		}
		throw no("an array's elements");
	}

	private PpcWasmCode.Player player() {
		PpcWasmCode.Player p = new PpcWasmCode.Player();
		p.cpu = typeOf("get.PpcCpu.pc", 0); p.memory = typeOf("get.PpcCpu.memory", 1);
		p.throwable = tagType; p.tag = tag;
		p.ints = array(typeOf("get.PpcCpu.r", 1), 0x7f); p.longs = array(typeOf("get.PpcCpu.f", 1), 0x7e);
		for (Map.Entry<String, Integer> e : functions.entrySet()) {
			String n = e.getKey();
			if (n.startsWith("get.PpcCpu.")) p.fields.put(n.substring(11), field(n, false));
			else if (n.startsWith("set.PpcCpu.")) p.fields.putIfAbsent(n.substring(11), field(n, true)); // (jitBranch is only set)
			else if (n.startsWith("call.")) p.calls.put(n.substring(5), e.getValue());
		}
		return p;
	}

	/** Whether code can be put into {@code player} (a module, not compressed) */
	static boolean linkable(byte[] player) {
		try { PpcWasmLink l = new PpcWasmLink(player); l.player(); l.own("run"); l.own("table"); return true; } catch (RuntimeException e) { return false; }
	}

	// ------------------------------------------------------------------ the new module

	/**
	 * The player with the regions of {@code sections} in it. A region this cannot translate is left out (the player
	 * interprets its code); {@link PpcWasmCode.Unsupported} when the player has no places for the code, or is not as expected.
	 */
	static Result link(byte[] player, List<Section> sections) {
		PpcWasmLink l = new PpcWasmLink(player);
		PpcWasmCode.Player p = l.player();
		l.own("run"); l.own("table");
		Result out = new Result();
		// the functions, on every core (a thread's stack large: the code's blocks nest)
		List<List<PpcJit.AotRegion>> linked = new ArrayList<>(); List<byte[]> bodies = new ArrayList<>();
		ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Runtime.getRuntime().availableProcessors()), r -> { Thread t = new Thread(null, r, "PowerPC to WebAssembly", 64 << 20); t.setDaemon(true); return t; });
		try {
			List<List<Future<byte[]>>> work = new ArrayList<>();
			for (Section s : sections) { List<Future<byte[]>> w = new ArrayList<>(); for (PpcJit.AotRegion r : s.regions) w.add(pool.submit(() -> PpcWasmCode.function(r.bytes, p))); work.add(w); }
			for (int i = 0; i < sections.size(); i++) {
				List<PpcJit.AotRegion> in = new ArrayList<>(); linked.add(in);
				for (int k = 0; k < work.get(i).size(); k++) {
					PpcJit.AotRegion r = sections.get(i).regions.get(k);
					try { bodies.add(work.get(i).get(k).get()); in.add(r); out.regions++; out.instructions += r.instructions; }
					catch (java.util.concurrent.ExecutionException e) { if (out.left++ == 0) out.leftWhy = r.name + ": " + (e.getCause() instanceof PpcWasmCode.Unsupported ? e.getCause().getMessage() : e.getCause().toString()); }
				}
			}
		} catch (InterruptedException e) { Thread.currentThread().interrupt(); throw no("interrupted"); }
		finally { pool.shutdownNow(); }
		Pieces module = l.write(p, bodies, table(sections, linked));
		out.patch = module.patch(player);
		out.added = module.length - player.length;
		return out;
	}

	/** What hzppc.table gives (WebPpcLink.install reads it) */
	private static int[] table(List<Section> sections, List<List<PpcJit.AotRegion>> linked) {
		int[] t = new int[1024]; int n = 0;
		for (int i = 0; i < sections.size(); i++) {
			List<PpcJit.AotRegion> regions = linked.get(i);
			if (regions.isEmpty()) continue;
			int size = 4; for (PpcJit.AotRegion r : regions) size += 2 + r.entries.length + r.ranges.length;
			if (n + size > t.length) t = Arrays.copyOf(t, Math.max(t.length * 2, n + size));
			Section s = sections.get(i);
			t[n++] = (int) (s.hash >>> 32); t[n++] = (int) s.hash; t[n++] = s.length; t[n++] = regions.size();
			for (PpcJit.AotRegion r : regions) {
				t[n++] = r.entries.length; t[n++] = r.ranges.length;
				for (int e : r.entries) t[n++] = e;
				for (int e : r.ranges) t[n++] = e;
			}
		}
		return Arrays.copyOf(t, n);
	}

	/** The new module while it is written: stretches of the player and added bytes, in their order */
	private static final class Pieces {
		/** Each piece: where in the player (-1: added) and how long; all the added bytes; the module's length */
		private int[] list = new int[64]; private int count; private final PpcWasmCode.Out added = new PpcWasmCode.Out(); int length;

		private void piece(int from, int n) {
			if (n == 0) return;
			length += n;
			if (count > 0 && (from < 0 ? list[count - 2] < 0 : list[count - 2] >= 0 && list[count - 2] + list[count - 1] == from)) { list[count - 1] += n; return; }
			if (count == list.length) list = Arrays.copyOf(list, count * 2);
			list[count++] = from; list[count++] = n;
		}
		/** The player's bytes {@code from} up to {@code to} */
		Pieces copy(int from, int to) { piece(from, to - from); return this; }
		Pieces add(PpcWasmCode.Out o) { added.bytes(o); piece(-1, o.n); return this; }
		Pieces add(byte[] b) { added.bytes(b); piece(-1, b.length); return this; }
		Pieces u32(int v) { return add(new PpcWasmCode.Out().u32(v)); }
		/** A section: its number, its size, {@code body} */
		Pieces section(int id, Pieces body) {
			add(new PpcWasmCode.Out().u1(id).u32(body.length));
			for (int i = 0; i < body.count; i += 2) piece(body.list[i], body.list[i + 1]);
			added.bytes(body.added);
			return this;
		}
		/** {@link Result#patch} */
		byte[] patch(byte[] player) {
			java.nio.ByteBuffer p = java.nio.ByteBuffer.allocate(HEAD + 4 * count + added.n).order(java.nio.ByteOrder.LITTLE_ENDIAN);
			p.putInt(PATCH).putInt(FORMAT).put(sha256(player)).putInt(player.length).putInt(length).putInt(count / 2);
			for (int i = 0; i < count; i++) p.putInt(list[i]);
			return p.put(added.b, 0, added.n).array();
		}
	}

	private Pieces write(PpcWasmCode.Player p, List<byte[]> bodies, int[] table) {
		int functionType = kinds.size(), first = importedFunctions + functionTypes.length;
		int run = own("run"), list = own("table");
		Pieces out = new Pieces().copy(0, 8);
		boolean tableDone = false, elementsDone = false;
		for (In in = new In(8); in.p < b.length; ) {
			int start = in.p, id = in.u1(), size = in.u32(), at = in.p, end = at + size;
			in.p = end;
			if (id == CODE && !elementsDone) { out.section(ELEMENT, new Pieces().u32(1).add(element(first, bodies.size()))); elementsDone = true; }
			if (id != 0 && id != TYPE && id != IMPORT && id != FUNCTION && !tableDone) { // a table of functions, as large as they are many
				out.section(TABLE, new Pieces().add(new PpcWasmCode.Out().u32(1).u1(0x70).u1(1).u32(bodies.size()).u32(bodies.size()))); tableDone = true;
			}
			In s = new In(at);
			Pieces o = new Pieces();
			if (id == TYPE) { // a function type: (base, cpu) -> count
				o.u32(s.u32() + 1).copy(s.p, end).add(new PpcWasmCode.Out().u1(0x60).u32(2).u1(0x7f).bytes(p.cpu).u32(1).u1(0x7f));
			} else if (id == FUNCTION) {
				o.u32(s.u32() + bodies.size()).copy(s.p, end);
				for (int i = 0; i < bodies.size(); i++) o.u32(functionType);
			} else if (id == ELEMENT) {
				elementsDone = true;
				o.u32(s.u32() + 1).copy(s.p, end).add(element(first, bodies.size()));
			} else if (id == CODE) {
				o.u32(functionTypes.length + bodies.size());
				s.u32(); int done = s.p;
				int[] replaced = run < list ? new int[]{run, list} : new int[]{list, run};
				for (int f : replaced) {
					int begin = f == 0 ? done : bodyTo[f - 1]; // (its size stands between the body before and its own)
					byte[] body = f == run ? runBody(functionType) : tableBody(p.ints, table);
					o.copy(done, begin).u32(body.length).add(body);
					done = bodyTo[f];
				}
				o.copy(done, end);
				for (byte[] f : bodies) o.u32(f.length).add(f);
			} else { out.copy(start, end); continue; }
			out.section(id, o);
		}
		return out;
	}
	/** The functions from {@code first} on, put into the table when the module starts */
	private static PpcWasmCode.Out element(int first, int count) {
		PpcWasmCode.Out o = new PpcWasmCode.Out();
		o.u32(0).u1(0x41).u1(0).u1(0x0b).u32(count);
		for (int i = 0; i < count; i++) o.u32(first + i);
		return o;
	}

	/** hzppc.run(index, base, cpu): the region's function, out of the table */
	private static byte[] runBody(int functionType) {
		return new PpcWasmCode.Out().u32(0).u1(0x20).u1(1).u1(0x20).u1(2).u1(0x20).u1(0).u1(0x11).u32(functionType).u32(0).u1(0x0b).toArray();
	}

	/** hzppc.table(into): the number of words; the words into the array when there is one */
	private static byte[] tableBody(int[] ints, int[] words) {
		// (array.new_fixed and array.copy a few words at a time: the player uses both itself, a data segment would be a first)
		final int step = 256;
		PpcWasmCode.Out o = new PpcWasmCode.Out();
		o.u32(1).u32(1).u1(0x63).s64(ints[2]); // a local: the elements
		o.u1(0x20).u1(0).u1(0xd1).u1(0x45).u1(0x04).u1(0x40); // if (into != null)
		o.u1(0x20).u1(0).u1(0xfb).u1(2).u32(ints[0]).u32(ints[1]).u1(0x21).u1(1);
		for (int i = 0; i < words.length; i += step) {
			int n = Math.min(step, words.length - i);
			o.u1(0x20).u1(1).u1(0x41).s64(i);
			for (int k = 0; k < n; k++) o.u1(0x41).s64(words[i + k]);
			o.u1(0xfb).u1(8).u32(ints[2]).u32(n).u1(0x41).u1(0).u1(0x41).s64(n).u1(0xfb).u1(17).u32(ints[2]).u32(ints[2]);
		}
		return o.u1(0x0b).u1(0x41).s64(words.length).u1(0x0b).toArray();
	}
}
