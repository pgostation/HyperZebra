import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * The desktop's TalkWasm backend: the very modules the web player runs (TalkWasmLoops' pixel loops above all) translated to a
 * hidden JVM class, so the desktop runs the same checked code at HotSpot speed instead of TalkJit's String-valued statements.
 * The modules are the definition (the same bytes the browser validates and runs, TalkWasmLoopsTest checks them against the
 * interpreter); this is only a translator for the part of WebAssembly 1.0 they use: i32/i64/f64 numbers, locals, mutable globals,
 * block/loop/if/br/br_if/br_table/return, calls, select, loads and stores of one memory, math.pow and math.random. Anything else
 * (f32, tables, data, memory.grow, multi-value blocks) and the module stays untranslated: the loop stays the interpreter's.
 *
 * Shape of the code: one static method per Wasm function (its locals = JVM locals, the memory's int[] as the last parameter),
 * Wasm's operand stack on the JVM operand stack between labels; at every block/loop/if boundary and branch the values below are
 * kept in one JVM local per (stack depth, type), so the operand stack is empty at every label (JitClassFile's one-frame model).
 * Every local has one type for the whole method and is zeroed at entry; the busiest get the slots below 256. Traps (division by
 * zero, an out-of-range trunc, an address past the memory, unreachable) are RuntimeExceptions: runShared gives the pass back.
 *
 * Speed is HotSpot's budget (Translator.HUGE, SMALL): a method over 8000 bytes of bytecode is never compiled, and C2 inlines
 * callees only while the method plus what it inlined stays under 8000. The loops are big (3-7 KB), so memory accesses, copysign,
 * trunc and comparisons that feed an if/br_if are bytecode in the method (a comparison and its branch are one if_icmp/dcmp+if);
 * other comparisons are helper calls only while the budget holds. 320x240 blur: 752 ms (TalkJit) -> 55 (helpers everywhere) -> 3.9.
 */
final class TalkWasmJvm {
	private TalkWasmJvm() {}
	static int compiled, rejected;

	/** A Wasm memory as little-endian 32-bit words (byte address a = bit 8*(a&3) of word a>>2), whole 64 KiB pages. Words, not
	 *  bytes: an aligned i32 is one iaload/iastore in the translated code (a VarHandle per access used up HotSpot's inlining budget
	 *  in a big loop, 4x slower). A misaligned i32/f64 access traps (the pass goes back to the interpreter); the modules never make one. */
	static final class Memory {
		volatile int[] words;
		Memory(int pages) { words = new int[pages * 16384]; }
		void ensure(int size) {
			if (size <= (long) words.length * 4) return;
			// grow by half at least: every new array of pixels (put px into src in a filter) would copy all the memory otherwise
			long want = Math.max(((long) size + 65535) / 65536 * 16384, Math.min(words.length + (long) words.length / 2, (Integer.MAX_VALUE - 65536) / 4));
			if (want > (Integer.MAX_VALUE - 65536) / 4) throw new IllegalStateException("Wasm memory too large");
			words = java.util.Arrays.copyOf(words, (int) want);
		}
	}
	/** env.mem: the memory every loop module imports (TalkWasm.store) */
	static Memory shared;

	/** The translated class: its exports */
	public interface Module {
		double run(double[] args, int[] memory);
		void undo(int[] memory);
		int numeric();
	}

	private static final class Reject extends RuntimeException {
		Reject(String why) { super(why, null, false, false); }
	}
	private static void need(boolean ok, String why) { if (!ok) throw new Reject(why); }
	static final boolean TRACE = Boolean.getBoolean("hz.talk.wasm.jvmtrace");

	/** The desktop: loop modules as JVM code (TalkWasm.loopsOnly: whole functions and single statements stay TalkJit's) */
	static synchronized void install() {
		if (TalkWasm.backend != null || "false".equals(System.getProperty("hz.talk.wasm"))) return;
		shared = new Memory(17);
		TalkWasm.store = store(shared);
		TalkWasm.loopsOnly = !Boolean.getBoolean("hz.talk.wasm.alljvm");
		TalkWasm.backend = TalkWasmJvm::compile;
	}
	/** A test's backend: every kind of module, its own shared memory */
	static TalkWasm.Backend testBackend() {
		shared = new Memory(17);
		TalkWasm.store = store(shared);
		return TalkWasmJvm::compile;
	}
	static TalkWasm.Store store(Memory m) {
		return new TalkWasm.Store() {
			public void ensure(int bytes) {
				// at most a quarter of the heap: past it the loop stays TalkJit's (TalkWasmLoops.grids gives up), no OutOfMemoryError
				if (bytes > Runtime.getRuntime().maxMemory() / 4) throw new IllegalStateException("no room for the pixels");
				try { m.ensure(bytes); } catch (OutOfMemoryError e) { throw new IllegalStateException("no room for the pixels"); }
			}
			public void put(int[] cells, int from, int count, int address) {
				if ((address & 3) == 0) System.arraycopy(cells, from, m.words, address >> 2, count);
				else for (int i = 0; i < count; i++) stU(m.words, address + 4 * i, cells[from + i]);
			}
			public void get(int[] cells, int from, int count, int address) {
				if ((address & 3) == 0) System.arraycopy(m.words, address >> 2, cells, from, count);
				else for (int i = 0; i < count; i++) cells[from + i] = ldU(m.words, address + 4 * i);
			}
		};
	}

	static synchronized TalkWasm.Code compile(byte[] module) {
		long t0 = System.nanoTime();
		try {
			Parsed p = new Parsed(module);
			Memory memory = p.importsMemory ? shared : p.ownPages >= 0 ? new Memory(p.ownPages) : new Memory(0);
			need(memory != null, "no shared memory");
			if (PROFILE) NAME = "TalkWasmJvmModule" + (compiled + rejected);
			byte[] bytes = new Translator(p).generate();
			String dump = System.getProperty("hz.talk.wasm.jvmdump"); // a folder: the modules and their classes, for javap
			if (dump != null) {
				java.nio.file.Path dir = java.nio.file.Path.of(dump); java.nio.file.Files.createDirectories(dir);
				int k = compiled + rejected;
				java.nio.file.Files.write(dir.resolve("m" + k + ".wasm"), module);
				java.nio.file.Files.write(dir.resolve("m" + k + ".class"), bytes);
			}
			Class<?> cls = PROFILE ? Hidden.LOOKUP.defineClass(bytes) : Hidden.LOOKUP.defineHiddenClass(bytes, true).lookupClass();
			Module m = (Module) cls.getDeclaredConstructor().newInstance();
			compiled++;
			if (TRACE) System.err.printf("[talk wasm jvm] %s: %d bytes of Wasm -> %d bytes of class, %d us%n", cls.getName(), module.length, bytes.length, (System.nanoTime() - t0) / 1000);
			return new JvmCode(m, memory);
		} catch (Reject e) {
			rejected++;
			if (TRACE) System.err.println("[talk wasm jvm] not translated: " + e.getMessage());
			return null;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError | java.io.IOException e) {
			rejected++;
			if (TRACE) { System.err.println("[talk wasm jvm] failed: " + e); e.printStackTrace(); }
			return null;
		}
	}
	private static final class Hidden { static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup(); }

	private static final double[] NO_ARGS = new double[0];
	static final class JvmCode implements TalkWasm.Code {
		final Module m; final Memory memory;
		JvmCode(Module m, Memory memory) { this.m = m; this.memory = memory; }
		public double run(double[] args) { return m.run(args, memory.words); }
		public int kind() { return m.numeric(); }
		// (a plain array store: the module reads the word again every 65536 steps, after stores of its own, and sees it then)
		@Override public void signal(int index, double value) { stD(memory.words, 2 * index, value); }
		public double runMemory(double[] io) {
			int[] b = memory.words;
			for (int i = 0; i < io.length; i++) stD(b, 2 * i, io[i]);
			double r = m.run(NO_ARGS, b);
			for (int i = 0; i < io.length; i++) io[i] = ldD(b, 2 * i);
			return r;
		}
		public double runShared(double[] io) {
			int[] b = memory.words;
			for (int i = 0; i < io.length; i++) stD(b, 2 * i, io[i]);
			double r;
			try { r = m.run(NO_ARGS, b); }
			catch (RuntimeException | StackOverflowError e) { r = Double.NaN; } // a trap
			if (r != r) m.undo(b);
			for (int i = 0; i < io.length; i++) io[i] = ldD(b, 2 * i);
			return r;
		}
	}

	// ------------------------------------------------------------------ helpers the generated code calls (inlined by HotSpot)


	static RuntimeException trap() { return new ArithmeticException("Wasm trap"); }
	static int ea(int address, int offset) {
		long a = (address & 0xffffffffL) + (offset & 0xffffffffL);
		if (a > Integer.MAX_VALUE) throw trap();
		return (int) a;
	}
	/** The word index of an aligned 4-byte access at address a + off; negative (the array access traps) past 2^31 or misaligned */
	static int ix(int a, int off) { int e = a + off; return e >> 2 | -(e & 3) & Integer.MIN_VALUE | (a & Integer.MIN_VALUE); }
	static long ldJ(int[] m, int i) { return (long) m[i + 1] << 32 | m[i] & 0xffffffffL; }
	static double ldD(int[] m, int i) { return Double.longBitsToDouble((long) m[i + 1] << 32 | m[i] & 0xffffffffL); }
	static void stJ(int[] m, int i, long v) { m[i] = (int) v; m[i + 1] = (int) (v >>> 32); }
	static void stD(int[] m, int i, double v) { long b = Double.doubleToRawLongBits(v); m[i] = (int) b; m[i + 1] = (int) (b >>> 32); }
	static int byteAt(int[] m, int e) { return m[e >>> 2] >>> 8 * (e & 3) & 255; }
	static void byteAt(int[] m, int e, int v) { int s = 8 * (e & 3); m[e >>> 2] = m[e >>> 2] & ~(255 << s) | (v & 255) << s; }
	static int ldU(int[] m, int e) { return byteAt(m, e) | byteAt(m, e + 1) << 8 | byteAt(m, e + 2) << 16 | byteAt(m, e + 3) << 24; }
	static void stU(int[] m, int e, int v) { for (int k = 0; k < 4; k++) byteAt(m, e + k, v >>> 8 * k); }
	static int ld8s(int a, int[] m, int off) { return (byte) byteAt(m, ea(a, off)); }
	static int ld8u(int a, int[] m, int off) { return byteAt(m, ea(a, off)); }
	static int ld16s(int a, int[] m, int off) { int e = ea(a, off); return (short) (byteAt(m, e) | byteAt(m, e + 1) << 8); }
	static int ld16u(int a, int[] m, int off) { int e = ea(a, off); return byteAt(m, e) | byteAt(m, e + 1) << 8; }
	static void st8(int a, int v, int[] m, int off) { byteAt(m, ea(a, off), v); }
	static void st16(int a, int v, int[] m, int off) { int e = ea(a, off); byteAt(m, e, v); byteAt(m, e + 1, v >>> 8); }

	static int eqz(int a) { return a == 0 ? 1 : 0; }
	static int eq(int a, int b) { return a == b ? 1 : 0; }
	static int ne(int a, int b) { return a != b ? 1 : 0; }
	static int lts(int a, int b) { return a < b ? 1 : 0; }
	static int ltu(int a, int b) { return Integer.compareUnsigned(a, b) < 0 ? 1 : 0; }
	static int gts(int a, int b) { return a > b ? 1 : 0; }
	static int gtu(int a, int b) { return Integer.compareUnsigned(a, b) > 0 ? 1 : 0; }
	static int les(int a, int b) { return a <= b ? 1 : 0; }
	static int leu(int a, int b) { return Integer.compareUnsigned(a, b) <= 0 ? 1 : 0; }
	static int ges(int a, int b) { return a >= b ? 1 : 0; }
	static int geu(int a, int b) { return Integer.compareUnsigned(a, b) >= 0 ? 1 : 0; }
	static int eqz(long a) { return a == 0 ? 1 : 0; }
	static int eq(long a, long b) { return a == b ? 1 : 0; }
	static int ne(long a, long b) { return a != b ? 1 : 0; }
	static int lts(long a, long b) { return a < b ? 1 : 0; }
	static int ltu(long a, long b) { return Long.compareUnsigned(a, b) < 0 ? 1 : 0; }
	static int gts(long a, long b) { return a > b ? 1 : 0; }
	static int gtu(long a, long b) { return Long.compareUnsigned(a, b) > 0 ? 1 : 0; }
	static int les(long a, long b) { return a <= b ? 1 : 0; }
	static int leu(long a, long b) { return Long.compareUnsigned(a, b) <= 0 ? 1 : 0; }
	static int ges(long a, long b) { return a >= b ? 1 : 0; }
	static int geu(long a, long b) { return Long.compareUnsigned(a, b) >= 0 ? 1 : 0; }
	static int eq(double a, double b) { return a == b ? 1 : 0; }
	static int ne(double a, double b) { return a != b ? 1 : 0; }
	static int lt(double a, double b) { return a < b ? 1 : 0; }
	static int gt(double a, double b) { return a > b ? 1 : 0; }
	static int le(double a, double b) { return a <= b ? 1 : 0; }
	static int ge(double a, double b) { return a >= b ? 1 : 0; }

	static int clz(int a) { return Integer.numberOfLeadingZeros(a); }
	static int ctz(int a) { return Integer.numberOfTrailingZeros(a); }
	static int popcnt(int a) { return Integer.bitCount(a); }
	static int divs(int a, int b) { if (b == -1 && a == Integer.MIN_VALUE) throw trap(); return a / b; }
	static int divu(int a, int b) { return Integer.divideUnsigned(a, b); }
	static int remu(int a, int b) { return Integer.remainderUnsigned(a, b); }
	static int rotl(int a, int b) { return Integer.rotateLeft(a, b); }
	static int rotr(int a, int b) { return Integer.rotateRight(a, b); }
	static long clz(long a) { return Long.numberOfLeadingZeros(a); }
	static long ctz(long a) { return Long.numberOfTrailingZeros(a); }
	static long popcnt(long a) { return Long.bitCount(a); }
	static long divs(long a, long b) { if (b == -1 && a == Long.MIN_VALUE) throw trap(); return a / b; }
	static long divu(long a, long b) { return Long.divideUnsigned(a, b); }
	static long remu(long a, long b) { return Long.remainderUnsigned(a, b); }
	static long shl(long a, long b) { return a << b; }
	static long shrs(long a, long b) { return a >> b; }
	static long shru(long a, long b) { return a >>> b; }
	static long rotl(long a, long b) { return Long.rotateLeft(a, (int) b); }
	static long rotr(long a, long b) { return Long.rotateRight(a, (int) b); }
	static double trunc(double a) { return a < 0 ? Math.ceil(a) : Math.floor(a); }
	static int truncs(double a) { if (!(a > -2147483649.0 && a < 2147483648.0)) throw trap(); return (int) a; }
	static int truncu(double a) { if (!(a > -1.0 && a < 4294967296.0)) throw trap(); return (int) (long) a; }
	static long truncsJ(double a) { if (!(a >= -9.223372036854775808E18 && a < 9.223372036854775808E18)) throw trap(); return (long) a; }
	static long truncuJ(double a) {
		if (!(a > -1.0 && a < 1.8446744073709551616E19)) throw trap();
		return a < 9.223372036854775808E18 ? (long) a : (long) (a - 9.223372036854775808E18) ^ Long.MIN_VALUE;
	}
	static long extendu(int a) { return a & 0xffffffffL; }
	static double convu(int a) { return a & 0xffffffffL; }
	static double convu(long a) {
		if (a >= 0) return a;
		double d = (double) ((a >>> 1) | (a & 1)); // round to odd, then double: correctly rounded
		return d * 2;
	}
	static int sel(int a, int b, int c) { return c != 0 ? a : b; }
	static long sel(long a, long b, int c) { return c != 0 ? a : b; }
	static double sel(double a, double b, int c) { return c != 0 ? a : b; }

	// ------------------------------------------------------------------ the module

	static final char I = 'I', J = 'J', D = 'D';
	private static final int EQ = 0, NE = 1, LT = 2, GT = 3, LE = 4, GE = 5;
	private static char valType(int b) {
		switch (b) { case 0x7f: return I; case 0x7e: return J; case 0x7c: return D; default: throw new Reject("value type " + b); }
	}
	private static final class FuncType { char[] params; char result; }
	private static final class Global { char type; boolean mutable; long bits; }
	private static final class Body { int from, to; char[] locals; }

	/** The sections of a module (only what the translator takes) */
	static final class Parsed {
		final byte[] b; int pos;
		final ArrayList<FuncType> types = new ArrayList<>();
		/** function index -> type; imports first */
		final ArrayList<FuncType> funcs = new ArrayList<>();
		/** the imported functions' names (module.field) */
		final ArrayList<String> imports = new ArrayList<>();
		final ArrayList<Global> globals = new ArrayList<>();
		final ArrayList<Body> bodies = new ArrayList<>();
		boolean importsMemory; int ownPages = -1;
		int runExport = -1, undoExport = -1, numericExport = -1;

		Parsed(byte[] b) {
			this.b = b;
			need(b.length >= 8 && b[0] == 0 && b[1] == 'a' && b[2] == 's' && b[3] == 'm' && b[4] == 1 && b[5] == 0 && b[6] == 0 && b[7] == 0, "magic");
			pos = 8;
			while (pos < b.length) {
				int id = u8(), size = u32(), end = pos + size;
				need(end <= b.length, "section size");
				switch (id) {
					case 0: break;
					case 1: for (int n = u32(); n > 0; n--) {
						need(u8() == 0x60, "functype");
						FuncType t = new FuncType();
						t.params = new char[u32()];
						for (int i = 0; i < t.params.length; i++) t.params[i] = valType(u8());
						int results = u32();
						need(results <= 1, "results");
						t.result = results == 0 ? 0 : valType(u8());
						types.add(t);
					} break;
					case 2: for (int n = u32(); n > 0; n--) {
						String module = name(), field = name();
						int kind = u8();
						if (kind == 0) { funcs.add(types.get(u32())); imports.add(module + "." + field); }
						else if (kind == 2) {
							need(module.equals("env") && field.equals("mem") && !importsMemory, "memory import");
							int flags = u8(); u32(); if ((flags & 1) != 0) u32();
							importsMemory = true;
						}
						else throw new Reject("import kind " + kind);
					} break;
					case 3: for (int n = u32(); n > 0; n--) funcs.add(types.get(u32())); break;
					case 5: {
						int n = u32();
						need(n <= 1 && !importsMemory, "memories");
						if (n == 1) { int flags = u8(); ownPages = u32(); if ((flags & 1) != 0) u32(); need(ownPages <= 32768, "memory size"); }
					} break;
					case 6: for (int n = u32(); n > 0; n--) {
						Global g = new Global();
						g.type = valType(u8());
						g.mutable = u8() == 1;
						int op = u8();
						if (op == 0x41) { need(g.type == I, "global init"); g.bits = s32(); }
						else if (op == 0x42) { need(g.type == J, "global init"); g.bits = s64(); }
						else if (op == 0x44) { need(g.type == D, "global init"); g.bits = f64bits(); }
						else throw new Reject("global init op");
						need(u8() == 0x0b, "global init end");
						globals.add(g);
					} break;
					case 7: for (int n = u32(); n > 0; n--) {
						String name = name();
						int kind = u8(), index = u32();
						if (kind == 0 && name.equals("run")) runExport = index;
						else if (kind == 0 && name.equals("undo")) undoExport = index;
						else if (kind == 3 && name.equals("numeric")) numericExport = index;
					} break;
					case 10: for (int n = u32(); n > 0; n--) {
						int size2 = u32(), bodyEnd = pos + size2;
						Body body = new Body();
						StringBuilder locals = new StringBuilder();
						for (int groups = u32(); groups > 0; groups--) {
							int count = u32();
							need(count <= 4096 && locals.length() + count <= 4096, "locals");
							char t = valType(u8());
							for (int i = 0; i < count; i++) locals.append(t);
						}
						body.locals = locals.toString().toCharArray();
						body.from = pos; body.to = bodyEnd;
						bodies.add(body);
						pos = bodyEnd;
					} break;
					default: throw new Reject("section " + id);
				}
				pos = end;
			}
			need(bodies.size() == funcs.size() - imports.size(), "function bodies");
			for (String imp : imports) need(imp.equals("math.pow") || imp.equals("math.random"), "import " + imp);
		}
		int u8() { return b[pos++] & 255; }
		int u32() {
			long r = 0; int shift = 0;
			while (true) { int x = u8(); r |= (long) (x & 127) << shift; if ((x & 128) == 0) break; shift += 7; need(shift < 35, "leb"); }
			need(r <= Integer.MAX_VALUE, "u32");
			return (int) r;
		}
		int s32() { return (int) s64(); }
		long s64() {
			long r = 0; int shift = 0, x;
			do { x = u8(); r |= (long) (x & 127) << shift; shift += 7; } while ((x & 128) != 0 && shift < 70);
			if (shift < 64 && (x & 64) != 0) r |= -1L << shift;
			return r;
		}
		long f64bits() { long r = 0; for (int i = 0; i < 8; i++) r |= (long) u8() << (8 * i); return r; }
		String name() { int n = u32(); String s = new String(b, pos, n, java.nio.charset.StandardCharsets.UTF_8); pos += n; return s; }
	}

	// ------------------------------------------------------------------ translation

	/** -Dhz.talk.wasm.jvmprofile=true: modules as ordinary named classes (profilers show hidden classes' frames poorly) */
	private static final boolean PROFILE = Boolean.getBoolean("hz.talk.wasm.jvmprofile");
	private static String NAME = "TalkWasmJvmModule";
	private static final String H = "TalkWasmJvm", MEM = "[I";

	private static final class Translator {
		final Parsed p;
		final JitClassFile cf = new JitClassFile(NAME, "java/lang/Object", "TalkWasmJvm$Module");
		Translator(Parsed p) { this.p = p; }

		byte[] generate() {
			int imported = p.imports.size();
			for (int g = 0; g < p.globals.size(); g++) cf.declareField(0x0008, "g" + g, String.valueOf(p.globals.get(g).type));
			for (int f = imported; f < p.funcs.size(); f++) function(f, p.bodies.get(f - imported));
			// <clinit>: the globals' initial values
			JitClassFile.Code c = cf.method(0x0008, "<clinit>", "()V");
			for (int g = 0; g < p.globals.size(); g++) {
				Global gl = p.globals.get(g);
				if (gl.type == I) c.iconst((int) gl.bits); else if (gl.type == J) c.lconst(gl.bits); else c.dconst(Double.longBitsToDouble(gl.bits));
				c.op2(0xb3, cf.field(NAME, "g" + g, String.valueOf(gl.type)));
			}
			c.op(JitClassFile.RETURN);
			finish(c);
			c = cf.method(0x0001, "<init>", "()V");
			c.objectLocal(NAME);
			c.var(JitClassFile.ALOAD, 0);
			c.invokespecial("java/lang/Object", "<init>", "()V");
			c.op(JitClassFile.RETURN);
			finish(c);
			// run(double[] args, byte[] memory): the export "run" with its f64 arguments
			c = cf.method(0x0001, "run", "([D[I)D");
			c.objectLocal(NAME); c.objectLocal("[D"); c.objectLocal(MEM);
			if (p.runExport < 0) c.dconst(Double.NaN);
			else {
				FuncType t = p.funcs.get(p.runExport);
				need(p.runExport >= imported, "run is an import");
				for (int i = 0; i < t.params.length; i++) {
					need(t.params[i] == D, "run's parameters");
					c.var(JitClassFile.ALOAD, 1); c.iconst(i); c.op(0x31); // daload
				}
				c.var(JitClassFile.ALOAD, 2);
				c.invokestatic(NAME, "f" + p.runExport, descriptor(t));
				if (t.result == 0) c.dconst(0);
				else if (t.result == I) c.op(JitClassFile.I2D);
				else if (t.result == J) c.op(0x8a); // l2d
			}
			c.op(0xaf); // dreturn
			finish(c);
			c = cf.method(0x0001, "undo", "([I)V");
			c.objectLocal(NAME); c.objectLocal(MEM);
			if (p.undoExport >= imported) {
				FuncType t = p.funcs.get(p.undoExport);
				need(t.params.length == 0, "undo's parameters");
				c.var(JitClassFile.ALOAD, 1);
				c.invokestatic(NAME, "f" + p.undoExport, descriptor(t));
				if (t.result == I || t.result == 0) { if (t.result == I) c.op(JitClassFile.POP); } else c.op(JitClassFile.POP2);
			}
			c.op(JitClassFile.RETURN);
			finish(c);
			c = cf.method(0x0001, "numeric", "()I");
			c.objectLocal(NAME);
			if (p.numericExport >= 0 && p.globals.get(p.numericExport).type == I) c.op2(0xb2, cf.field(NAME, "g" + p.numericExport, "I"));
			else c.iconst(0);
			c.op(0xac); // ireturn
			finish(c);
			return cf.toBytes();
		}
		void finish(JitClassFile.Code c) { need(c.finish(), "method too long"); }

		static String descriptor(FuncType t) {
			StringBuilder s = new StringBuilder("(");
			for (char c : t.params) s.append(c);
			return s.append(MEM).append(')').append(t.result == 0 ? 'V' : t.result).toString();
		}

		/** HotSpot compiles no method over 8000 bytes of bytecode (HugeMethodLimit), and inlines callees into one only while the
		 *  method and what it has inlined stay under 8000 (DesiredMethodLimit): a big loop whose memory accesses were helper calls
		 *  ran out of that budget half way and ran 2-7x slower. So memory accesses are bytecode in the method itself, and only a
		 *  function that would pass 8000 bytes that way is written with the (smaller) helper calls. */
		static final int HUGE = 8000;
		/** While the method and the helpers it calls stay under this, comparisons that do not branch are helper calls (a?1:0,
		 *  which C2 makes a csel when it inlines them); over it the inlining budget left is too small (canon() calls and the rest
		 *  need room too) and they are dcmp/lcmp and a shift in the method itself. Measured: invert/sum 2x faster as helpers,
		 *  gray (3900+1800) 20% slower. */
		static final int SMALL = 5500;
		void function(int index, Body body) {
			int[][] modes = {{0, 1, SMALL}, {0, 0, HUGE}, {1, 0, Integer.MAX_VALUE}}; // compact, helper comparisons, accepted below
			for (int[] mode : modes) {
				// pass 1 finds the spill slots (one per stack depth and type) the code needs; pass 2 declares and zeroes them at entry
				FunctionWriter first = new FunctionWriter(new JitClassFile(NAME, "java/lang/Object"), index, body, null, mode[0] == 1, mode[1] == 1);
				first.translate();
				int before = cf.methodCount();
				FunctionWriter second = new FunctionWriter(cf, index, body, first, mode[0] == 1, mode[1] == 1);
				second.translate();
				if (TRACE) System.err.println("[talk wasm jvm] f" + index + " mode " + java.util.Arrays.toString(mode) + ": " + second.c.pos() + " bytes + " + second.inlined + " inlined");
				if ((mode[1] == 1 ? second.c.pos() + second.inlined : second.c.pos()) < mode[2]) {
					if (TRACE && second.c.pos() >= HUGE) System.err.println("[talk wasm jvm] f" + index + " has " + second.c.pos() + " bytes: HotSpot will not compile it");
					return;
				}
				cf.dropMethods(before);
			}
		}

		final class FunctionWriter {
			final JitClassFile file;
			final JitClassFile.Code c;
			final FuncType type;
			final Body body;
			final char[] localType;
			final int[] localSlot;
			final int memSlot;
			/** (depth << 2 | type code) -> JVM slot */
			final HashMap<Integer, Integer> spills = new HashMap<>();
			final boolean declared;
			final ArrayList<Entry> vs = new ArrayList<>();
			final ArrayList<Ctl> ctls = new ArrayList<>();
			int pos, words, maxWords;
			boolean unreachable;
			int skipDepth;

			final boolean compact, helperCompares;
			/** JVM slot -> how often the code reads or writes it (pass 1: pass 2 gives the busiest locals the slots below 256,
			 *  whose loads and stores take 2 bytes instead of wide's 4: it keeps big loops under HotSpot's 8000) */
			final HashMap<Integer, Integer> uses = new HashMap<>();
			FunctionWriter(JitClassFile file, int index, Body body, FunctionWriter first, boolean compact, boolean helperCompares) {
				this.file = file;
				this.compact = compact;
				this.helperCompares = helperCompares;
				this.body = body;
				type = p.funcs.get(index);
				c = file.method(0x0008, "f" + index, descriptor(type));
				int params = type.params.length, n = params + body.locals.length;
				localType = new char[n]; localSlot = new int[n];
				for (int i = 0; i < params; i++) { localType[i] = type.params[i]; localSlot[i] = declare(type.params[i]); }
				memSlot = c.objectLocal(MEM);
				for (int i = 0; i < body.locals.length; i++) localType[params + i] = body.locals[i];
				declared = first != null;
				if (!declared) for (int i = params; i < n; i++) localSlot[i] = declare(localType[i]);
				else {
					// Wasm locals (>= 0) and spill keys (-1 - key), busiest first
					ArrayList<long[]> order = new ArrayList<>();
					for (int i = params; i < n; i++) order.add(new long[]{i, first.uses.getOrDefault(first.localSlot[i], 0)});
					for (java.util.Map.Entry<Integer, Integer> e : first.spills.entrySet()) order.add(new long[]{-1 - e.getKey(), first.uses.getOrDefault(e.getValue(), 0)});
					order.sort((a, b) -> a[1] != b[1] ? Long.compare(b[1], a[1]) : Long.compare(a[0], b[0]));
					for (long[] o : order) {
						if (o[0] >= 0) localSlot[(int) o[0]] = declare(localType[(int) o[0]]);
						else { int key = (int) (-1 - o[0]); spills.put(key, declare(typeOf(key & 3))); }
					}
				}
				// zero every local the function declares (Wasm does; the frames say each has its type everywhere)
				for (int i = params; i < n; i++) zero(localType[i], localSlot[i]);
				if (declared) for (java.util.Map.Entry<Integer, Integer> e : spills.entrySet()) zero(typeOf(e.getKey() & 3), e.getValue());
			}
			/** c.var, counted */
			void v(int opcode, int slot) { c.var(opcode, slot); uses.merge(slot, 1, Integer::sum); }
			int declare(char t) { return t == I ? c.intLocal() : t == J ? c.longLocal() : c.doubleLocal(); }
			void zero(char t, int slot) {
				if (t == I) { c.iconst(0); v(JitClassFile.ISTORE, slot); }
				else if (t == J) { c.lconst(0); v(JitClassFile.LSTORE, slot); }
				else { c.dconst(0); v(JitClassFile.DSTORE, slot); }
			}
			char typeOf(int code) { return code == 0 ? I : code == 1 ? J : D; }
			int code(char t) { return t == I ? 0 : t == J ? 1 : 2; }
			int spill(int depth, char t) {
				int key = depth << 2 | code(t);
				Integer slot = spills.get(key);
				if (slot == null) {
					TalkWasmJvm.need(!declared, "spill slot not found");
					slot = declare(t);
					spills.put(key, slot);
				}
				return slot;
			}
			int load(char t) { return t == I ? JitClassFile.ILOAD : t == J ? JitClassFile.LLOAD : JitClassFile.DLOAD; }
			int store(char t) { return t == I ? JitClassFile.ISTORE : t == J ? JitClassFile.LSTORE : JitClassFile.DSTORE; }
			int size(char t) { return t == I ? 1 : 2; }

			// ---- the operand stack
			void push(char t) { vs.add(new Entry(t, true)); words += size(t); if (words > maxWords) maxWords = words; }
			Entry pop() { Entry e = vs.remove(vs.size() - 1); if (e.jvm) words -= size(e.type); return e; }
			char top() { TalkWasmJvm.need(!vs.isEmpty(), "stack underflow"); return vs.get(vs.size() - 1).type; }
			/** Every value on the JVM stack into its depth's local */
			void spillAll() {
				for (int i = vs.size() - 1; i >= 0 && vs.get(i).jvm; i--) {
					Entry e = vs.get(i);
					v(store(e.type), spill(i, e.type));
					e.jvm = false; words -= size(e.type);
				}
			}
			/** The top k values on the JVM stack, in order */
			void need(int k) {
				int n = vs.size();
				TalkWasmJvm.need(n >= k, "stack underflow");
				boolean all = true;
				for (int i = n - k; i < n; i++) if (!vs.get(i).jvm) { all = false; break; }
				if (all) return;
				spillAll();
				for (int i = n - k; i < n; i++) {
					Entry e = vs.get(i);
					v(load(e.type), spill(i, e.type));
					e.jvm = true; words += size(e.type); if (words > maxWords) maxWords = words;
				}
			}
			/** need(k) of types, popped */
			void args(char... types) {
				need(types.length);
				for (int i = types.length - 1; i >= 0; i--) TalkWasmJvm.need(pop().type == types[i], "operand type");
			}
			/** The top i32 alone on the JVM stack (everything below in locals), popped: for a branch on it */
			void condition() {
				int n = vs.size();
				TalkWasmJvm.need(n >= 1 && vs.get(n - 1).type == I, "condition");
				if (!vs.get(n - 1).jvm || n >= 2 && vs.get(n - 2).jvm) {
					spillAll();
					v(JitClassFile.ILOAD, spill(n - 1, I));
					vs.get(n - 1).jvm = true; words++;
				}
				pop();
			}

			void translate() {
				pos = body.from;
				Ctl fn = new Ctl(3, type.result, 0, null);
				ctls.add(fn);
				while (true) {
					TalkWasmJvm.need(pos < body.to, "body end");
					int op = u8();
					if (unreachable) {
						if (skip(op)) break;
						continue;
					}
					if (instruction(op)) break;
				}
				TalkWasmJvm.need(pos == body.to, "code after the end");
				c.maxStack = maxWords + 8;
				TalkWasmJvm.need(c.finish(), "function too long");
			}

			/** Unreachable code: only nesting matters until the end/else of the current block. True: the function ended */
			boolean skip(int op) {
				switch (op) {
					case 0x02: case 0x03: case 0x04: blockType(); skipDepth++; return false;
					case 0x05: if (skipDepth == 0) elseOf(); return false;
					case 0x0b: if (skipDepth > 0) { skipDepth--; return false; } return end();
					default: immediates(op); return false;
				}
			}
			void immediates(int op) {
				switch (op) {
					case 0x0c: case 0x0d: case 0x10: case 0x20: case 0x21: case 0x22: case 0x23: case 0x24: u32(); break;
					case 0x0e: for (int n = u32(); n >= 0; n--) u32(); break;
					case 0x11: u32(); u32(); break;
					case 0x1c: for (int n = u32(); n > 0; n--) u8(); break;
					case 0x3f: case 0x40: u8(); break;
					case 0x41: s64(); break;
					case 0x42: s64(); break;
					case 0x43: pos += 4; break;
					case 0x44: pos += 8; break;
					case 0xfc: u32(); throw new Reject("0xfc");
					default:
						if (op >= 0x28 && op <= 0x3e) { u32(); u32(); }
						break;
				}
			}
			char blockType() {
				int b = u8();
				if (b == 0x40) return 0;
				return valType(b);
			}

			/** One instruction; true at the function's end */
			boolean instruction(int op) {
				switch (op) {
					case 0x00: c.invokestatic(H, "trap", "()Ljava/lang/RuntimeException;"); c.op(JitClassFile.ATHROW); unreachable = true; return false;
					case 0x01: return false;
					case 0x02: { char t = blockType(); spillAll(); ctls.add(new Ctl(0, t, vs.size(), c.label())); return false; }
					case 0x03: { char t = blockType(); spillAll(); Ctl l = new Ctl(1, t, vs.size(), c.label()); ctls.add(l); c.bind(l.label); return false; }
					case 0x04: { char t = blockType(); condition(); Ctl l = new Ctl(2, t, vs.size(), c.label()); l.elseLabel = c.label(); ctls.add(l); c.jump(JitClassFile.IFEQ, l.elseLabel); return false; }
					case 0x05: elseOf(); return false;
					case 0x0b: return end();
					case 0x0c: branch(ctl(u32())); unreachable = true; return false;
					case 0x0d: branchIf(ctl(u32())); return false;
					case 0x0e: table(); return false;
					case 0x0f: branch(ctls.get(0)); unreachable = true; return false;
					case 0x10: call(u32()); return false;
					case 0x1a: { TalkWasmJvm.need(!vs.isEmpty(), "drop"); Entry e = pop(); if (e.jvm) c.op(size(e.type) == 1 ? JitClassFile.POP : JitClassFile.POP2); return false; }
					case 0x1b: select(); return false;
					case 0x1c: { int n = u32(); for (int i = 0; i < n; i++) u8(); select(); return false; }
					case 0x20: { int i = local(u32()); v(load(localType[i]), localSlot[i]); push(localType[i]); return false; }
					case 0x21: { int i = local(u32()); args(localType[i]); v(store(localType[i]), localSlot[i]); return false; }
					case 0x22: { int i = local(u32()); need(1); TalkWasmJvm.need(top() == localType[i], "tee type"); c.op(size(localType[i]) == 1 ? JitClassFile.DUP : JitClassFile.DUP2); v(store(localType[i]), localSlot[i]); return false; }
					case 0x23: { int g = global(u32()); char t = p.globals.get(g).type; c.op2(0xb2, file.field(NAME, "g" + g, String.valueOf(t))); push(t); return false; }
					case 0x24: { int g = global(u32()); Global gl = p.globals.get(g); TalkWasmJvm.need(gl.mutable, "immutable global"); args(gl.type); c.op2(0xb3, file.field(NAME, "g" + g, String.valueOf(gl.type))); return false; }
					case 0x28: aligned(I, false); return false;
					case 0x29: aligned(J, false); return false;
					case 0x2b: aligned(D, false); return false;
					case 0x2c: load(I, "ld8s"); return false;
					case 0x2d: load(I, "ld8u"); return false;
					case 0x2e: load(I, "ld16s"); return false;
					case 0x2f: load(I, "ld16u"); return false;
					case 0x36: aligned(I, true); return false;
					case 0x37: aligned(J, true); return false;
					case 0x39: aligned(D, true); return false;
					case 0x3a: store(I, "st8", "I"); return false;
					case 0x3b: store(I, "st16", "I"); return false;
					case 0x3f: u8(); v(JitClassFile.ALOAD, memSlot); c.op(0xbe); c.iconst(14); c.op(JitClassFile.IUSHR); push(I); return false;
					case 0x41: c.iconst(s32()); push(I); return false;
					case 0x42: c.lconst(s64()); push(J); return false;
					case 0x44: c.dconst(Double.longBitsToDouble(f64bits())); push(D); return false;
					default: numeric(op); return false;
				}
			}
			Ctl ctl(int depth) { TalkWasmJvm.need(depth < ctls.size(), "branch depth"); return ctls.get(ctls.size() - 1 - depth); }
			int local(int i) { TalkWasmJvm.need(i < localType.length, "local index"); return i; }
			int global(int g) { TalkWasmJvm.need(g < p.globals.size(), "global index"); return g; }

			void elseOf() {
				Ctl l = ctls.get(ctls.size() - 1);
				TalkWasmJvm.need(l.kind == 2 && !l.hadElse, "else");
				if (!unreachable) { result(l); spillAll(); c.jump(JitClassFile.GOTO, l.label); l.targeted = true; }
				l.hadElse = true;
				c.bind(l.elseLabel);
				truncate(l.height);
				unreachable = false; skipDepth = 0;
			}
			void result(Ctl l) {
				TalkWasmJvm.need(vs.size() == l.height + (l.result == 0 ? 0 : 1), "block's stack at its end");
				if (l.result != 0) TalkWasmJvm.need(top() == l.result, "block's result type");
			}
			boolean end() {
				Ctl l = ctls.remove(ctls.size() - 1);
				boolean fallsThrough = !unreachable;
				if (fallsThrough) { result(l); if (l.kind != 3) spillAll(); }
				skipDepth = 0;
				if (l.kind == 3) {
					if (fallsThrough) ret(l);
					return true;
				}
				if (l.kind == 2 && !l.hadElse) {
					TalkWasmJvm.need(l.result == 0, "if without else has a result");
					c.bind(l.elseLabel);
					fallsThrough = true;
				}
				truncate(l.height);
				if (l.kind == 1) unreachable = !fallsThrough;
				else if (l.targeted || fallsThrough) {
					if (fallsThrough && !l.targeted && l.kind == 0) { /* nothing jumps here: no label needed */ }
					else c.bind(l.label);
					unreachable = false;
				}
				else unreachable = true;
				if (l.result != 0) vs.add(new Entry(l.result, false));
				return false;
			}
			void truncate(int height) {
				while (vs.size() > height) { Entry e = vs.remove(vs.size() - 1); if (e.jvm) words -= size(e.type); }
				// (after a branch the JVM stack is empty; on a fall-through spillAll emptied it)
				words = 0;
				for (Entry e : vs) if (e.jvm) words += size(e.type);
			}
			void ret(Ctl fn) {
				if (fn.result == 0) { c.op(JitClassFile.RETURN); return; }
				need(1);
				TalkWasmJvm.need(top() == fn.result, "return type");
				c.op(fn.result == I ? 0xac : fn.result == J ? 0xad : 0xaf);
			}
			/** carries the branch's value (if any) into the target's slot and leaves the JVM stack empty, then jumps */
			void branch(Ctl l) {
				if (l.kind == 3) { ret(l); return; }
				char carry = l.kind == 1 ? 0 : l.result;
				int n = vs.size();
				if (carry != 0) {
					TalkWasmJvm.need(n >= l.height + 1 && vs.get(n - 1).type == carry, "branch value");
					Entry e = vs.get(n - 1);
					if (e.jvm) v(store(carry), spill(l.height, carry));
					else if (n - 1 != l.height) { v(load(carry), spill(n - 1, carry)); v(store(carry), spill(l.height, carry)); }
					n--;
				}
				for (int i = n - 1; i >= 0 && vs.get(i).jvm; i--) c.op(size(vs.get(i).type) == 1 ? JitClassFile.POP : JitClassFile.POP2);
				c.jump(JitClassFile.GOTO, l.label);
				l.targeted = true;
			}
			/** the branch from the state after condition(): everything in locals */
			void branchFromLocals(Ctl l) {
				if (l.kind == 3) { ret(l); return; }
				char carry = l.kind == 1 ? 0 : l.result;
				int n = vs.size();
				if (carry != 0) {
					TalkWasmJvm.need(n >= l.height + 1 && vs.get(n - 1).type == carry, "branch value");
					if (n - 1 != l.height) { v(load(carry), spill(n - 1, carry)); v(store(carry), spill(l.height, carry)); }
				}
				c.jump(JitClassFile.GOTO, l.label);
				l.targeted = true;
			}
			void branchIf(Ctl l) {
				condition();
				char carry = l.kind == 1 ? 0 : l.result;
				int n = vs.size();
				if (l.kind != 3 && (carry == 0 || n - 1 == l.height)) {
					if (carry != 0) TalkWasmJvm.need(n >= 1 && vs.get(n - 1).type == carry, "branch value");
					c.jump(JitClassFile.IFNE, l.label);
					l.targeted = true;
					return;
				}
				JitClassFile.Label skip = c.label();
				c.jump(JitClassFile.IFEQ, skip);
				branchFromLocals(l);
				c.bind(skip);
			}
			void table() {
				int n = u32();
				int[] depths = new int[n + 1];
				for (int i = 0; i <= n; i++) depths[i] = u32();
				condition();
				HashMap<Integer, JitClassFile.Label> pads = new HashMap<>();
				int[] keys = new int[n];
				JitClassFile.Label[] targets = new JitClassFile.Label[n];
				for (int i = 0; i <= n; i++) {
					JitClassFile.Label pad = pads.get(depths[i]);
					if (pad == null) { pad = c.label(); pads.put(depths[i], pad); }
					if (i < n) { keys[i] = i; targets[i] = pad; }
				}
				c.lookupswitch(keys, targets, pads.get(depths[n]));
				for (java.util.Map.Entry<Integer, JitClassFile.Label> e : pads.entrySet()) {
					c.bind(e.getValue());
					branchFromLocals(ctl(e.getKey()));
				}
				unreachable = true;
			}
			void call(int f) {
				TalkWasmJvm.need(f < p.funcs.size(), "function index");
				FuncType t = p.funcs.get(f);
				args(t.params);
				if (f < p.imports.size()) {
					String name = p.imports.get(f);
					if (name.equals("math.pow")) { TalkWasmJvm.need(t.params.length == 2 && t.params[0] == D && t.params[1] == D && t.result == D, "pow"); c.invokestatic("java/lang/Math", "pow", "(DD)D"); }
					else { TalkWasmJvm.need(t.params.length == 0 && t.result == D, "random"); c.invokestatic("HzRandom", "next", "()D"); } // (the randomSeed: HzRandom)
				} else {
					v(JitClassFile.ALOAD, memSlot);
					words++; if (words > maxWords) maxWords = words; words--;
					c.invokestatic(NAME, "f" + f, descriptor(t));
				}
				if (t.result != 0) push(t.result);
			}
			void select() {
				need(3);
				TalkWasmJvm.need(pop().type == I, "select condition");
				char t = pop().type;
				TalkWasmJvm.need(pop().type == t, "select types");
				c.invokestatic(H, "sel", "(" + t + t + "I)" + t);
				push(t);
			}
			/** i32/i64/f64 load or store as array accesses: iaload/iastore inline, i64/f64 as two words by a small helper */
			void aligned(char t, boolean store) {
				if (compact) { alignedCompact(t, store); return; }
				u32(); int offset = u32();
				int n = vs.size();
				if (store) {
					args(I, t);
					int value = spill(n - 1, t), index = spill(n - 2, I); // their own depths: free while they are on the JVM stack
					v(store(t), value);
					index(offset);
					if (t == I) { v(JitClassFile.ALOAD, memSlot); c.op(JitClassFile.SWAP); v(JitClassFile.ILOAD, value); c.op(JitClassFile.IASTORE); }
					else {
						v(JitClassFile.ISTORE, index);
						for (int half = 0; half < 2; half++) { // low word, then high word
							v(JitClassFile.ALOAD, memSlot);
							v(JitClassFile.ILOAD, index);
							if (half == 1) { c.iconst(1); c.op(JitClassFile.IADD); }
							v(load(t), value);
							if (t == D) c.invokestatic("java/lang/Double", "doubleToRawLongBits", "(D)J");
							if (half == 1) { c.iconst(32); c.op(JitClassFile.LUSHR); }
							c.op(JitClassFile.L2I);
							c.op(JitClassFile.IASTORE);
						}
					}
				} else {
					args(I);
					index(offset);
					if (t == I) { v(JitClassFile.ALOAD, memSlot); c.op(JitClassFile.SWAP); c.op(JitClassFile.IALOAD); }
					else {
						int index = spill(n - 1, I);
						v(JitClassFile.ISTORE, index);
						v(JitClassFile.ALOAD, memSlot); v(JitClassFile.ILOAD, index); c.iconst(1); c.op(JitClassFile.IADD); c.op(JitClassFile.IALOAD);
						c.op(JitClassFile.I2L); c.iconst(32); c.op(JitClassFile.LSHL);
						v(JitClassFile.ALOAD, memSlot); v(JitClassFile.ILOAD, index); c.op(JitClassFile.IALOAD);
						c.op(JitClassFile.I2L); c.lconst(0xffffffffL); c.op(JitClassFile.LAND);
						c.op(JitClassFile.LOR);
						if (t == D) c.invokestatic("java/lang/Double", "longBitsToDouble", "(J)D");
					}
					push(t);
				}
				words += 6; if (words > maxWords) maxWords = words; words -= 6;
			}
			/** [address] -> [word index] as ix(address, offset) does, in bytecode */
			/** (e >> 2) | (e << 30) with e = address + offset: a misaligned e sets bit 30 or 31 (an index past any memory, which is
			 *  under 2^29 words, or negative), so the array access traps; so does an address at or past 2^31. (An address within
			 *  offset below 2^32 would wrap to a small one instead of trapping: the modules compute no such address.) */
			void index(int offset) {
				if (offset != 0) { c.iconst(offset); c.op(JitClassFile.IADD); }
				c.op(JitClassFile.DUP); c.iconst(2); c.op(JitClassFile.ISHR); c.op(JitClassFile.SWAP); c.iconst(30); c.op(JitClassFile.ISHL); c.op(JitClassFile.IOR);
			}
			void alignedCompact(char t, boolean store) {
				u32(); int offset = u32();
				int n = vs.size();
				if (store) {
					args(I, t);
					int temp = spill(n - 1, t); // the value's own depth: free while it is on the JVM stack
					v(store(t), temp);
					v(JitClassFile.ALOAD, memSlot); c.op(JitClassFile.SWAP);
					c.iconst(offset); c.invokestatic(H, "ix", "(II)I");
					v(load(t), temp);
					if (t == I) c.op(JitClassFile.IASTORE);
					else c.invokestatic(H, t == J ? "stJ" : "stD", "([II" + t + ")V");
				} else {
					args(I);
					v(JitClassFile.ALOAD, memSlot); c.op(JitClassFile.SWAP);
					c.iconst(offset); c.invokestatic(H, "ix", "(II)I");
					if (t == I) c.op(JitClassFile.IALOAD);
					else c.invokestatic(H, t == J ? "ldJ" : "ldD", "([II)" + t);
					push(t);
				}
				words += 3; if (words > maxWords) maxWords = words; words -= 3;
			}
			void load(char t, String helper) {
				u32(); int offset = u32();
				args(I);
				v(JitClassFile.ALOAD, memSlot);
				c.iconst(offset);
				c.invokestatic(H, helper, "(I[II)" + t);
				push(t);
			}
			void store(char t, String helper, String desc) {
				u32(); int offset = u32();
				args(I, t);
				v(JitClassFile.ALOAD, memSlot);
				c.iconst(offset);
				words += 2; if (words > maxWords) maxWords = words; words -= 2;
				c.invokestatic(H, helper, "(I" + desc + "[II)V");
			}
			void op(int jvm, char result, char... operands) { args(operands); c.op(jvm); push(result); }
			/** Bytecode HotSpot would inline from the helpers this function calls (about: what decides SMALL's mode) */
			int inlined;
			void helper(String name, char result, char... operands) {
				inlined += 14;
				args(operands);
				StringBuilder d = new StringBuilder("(");
				for (char o : operands) d.append(o);
				c.invokestatic(H, name, d.append(')').append(result).toString());
				push(result);
			}
			void math(String name, String desc, char result, char... operands) { args(operands); c.invokestatic("java/lang/Math", name, desc); push(result); }

			/**
			 * Comparisons without branches (a helper's ?: is a diamond, and a big loop full of them ORed together ran 8x slower
			 * under C2 than under C1): dcmpg/dcmpl/lcmp give -1, 0 or 1 (NaN: the side that makes the comparison false), and a
			 * shift takes the answer's bit. i32 goes through lcmp (i2l of both); unsigned flips the sign bits first.
			 */
			void compare(char t, int kind, boolean unsigned) {
				int n = vs.size();
				if (fuses()) { // straight into the if/br_if after it: one compare-and-branch
					operands(2);
					int[] onR = {JitClassFile.IFEQ, JitClassFile.IFNE, JitClassFile.IFLT, JitClassFile.IFGT, JitClassFile.IFLE, JitClassFile.IFGE};
					if (t == D) { c.op(kind == LT || kind == LE ? 0x98 : 0x97); fused(onR[kind]); return; }
					if (unsigned) {
						int temp = spill(n - 1, t);
						v(store(t), temp);
						if (t == I) { c.iconst(Integer.MIN_VALUE); c.op(JitClassFile.IXOR); v(JitClassFile.ILOAD, temp); c.iconst(Integer.MIN_VALUE); c.op(JitClassFile.IXOR); }
						else { c.lconst(Long.MIN_VALUE); c.op(JitClassFile.LXOR); v(JitClassFile.LLOAD, temp); c.lconst(Long.MIN_VALUE); c.op(JitClassFile.LXOR); }
					}
					if (t == J) { c.op(0x94); fused(onR[kind]); return; }
					fused(onR[kind] - JitClassFile.IFEQ + JitClassFile.IF_ICMPEQ);
					return;
				}
				if (helperCompares) {
					String[] names = t == D ? new String[]{"eq", "ne", "lt", "gt", "le", "ge"} : unsigned ? new String[]{"eq", "ne", "ltu", "gtu", "leu", "geu"} : new String[]{"eq", "ne", "lts", "gts", "les", "ges"};
					helper(names[kind], I, t, t);
					return;
				}
				args(t, t);
				if (t == D) c.op(kind == LT || kind == LE ? 0x98 : 0x97); // dcmpg / dcmpl
				else if (t == J && !unsigned) c.op(0x94); // lcmp
				else {
					int temp = spill(n - 1, t);
					v(store(t), temp);
					if (t == I) {
						if (unsigned) { c.iconst(Integer.MIN_VALUE); c.op(JitClassFile.IXOR); }
						c.op(JitClassFile.I2L);
						v(JitClassFile.ILOAD, temp);
						if (unsigned) { c.iconst(Integer.MIN_VALUE); c.op(JitClassFile.IXOR); }
						c.op(JitClassFile.I2L);
					} else {
						c.lconst(Long.MIN_VALUE); c.op(JitClassFile.LXOR);
						v(JitClassFile.LLOAD, temp);
						c.lconst(Long.MIN_VALUE); c.op(JitClassFile.LXOR);
					}
					c.op(0x94);
				}
				words += 4; if (words > maxWords) maxWords = words; words -= 4;
				switch (kind) {
					case EQ: c.iconst(1); c.op(JitClassFile.IAND); c.iconst(1); c.op(JitClassFile.IXOR); break;
					case NE: c.iconst(1); c.op(JitClassFile.IAND); break;
					case LT: break;
					case LE: c.iconst(1); c.op(JitClassFile.ISUB); break;
					case GT: c.op(JitClassFile.INEG); break;
					default: c.op(JitClassFile.INEG); c.iconst(1); c.op(JitClassFile.ISUB); break;
				}
				if (kind != EQ && kind != NE) { c.iconst(31); c.op(JitClassFile.IUSHR); }
				push(I);
			}
			/** The next instruction is an if or br_if: a comparison branches itself instead of making an i32 0/1 */
			boolean fuses() { int next = p.b[pos] & 255; return next == 0x04 || next == 0x0d; }
			/** The top k values alone on the JVM stack (the rest in locals, as at a label), popped from the Wasm stack */
			void operands(int k) {
				int n = vs.size();
				TalkWasmJvm.need(n >= k, "stack underflow");
				boolean ok = n == k || !vs.get(n - k - 1).jvm;
				for (int i = n - k; i < n; i++) if (!vs.get(i).jvm) ok = false;
				if (!ok) {
					spillAll();
					for (int i = n - k; i < n; i++) { Entry e = vs.get(i); v(load(e.type), spill(i, e.type)); e.jvm = true; words += size(e.type); }
					if (words > maxWords) maxWords = words;
				}
				for (int i = 0; i < k; i++) pop();
				words = 0; // what is left is in locals
			}
			/** The if or br_if that follows, on the JVM branch {@code whenTrue} (an IFxx / IF_ICMPxx on what operands() left) */
			void fused(int whenTrue) {
				int next = u8();
				if (next == 0x04) {
					char t = blockType();
					Ctl l = new Ctl(2, t, vs.size(), c.label()); l.elseLabel = c.label(); ctls.add(l);
					c.jump(JitClassFile.negate(whenTrue), l.elseLabel);
					return;
				}
				Ctl l = ctl(u32());
				char carry = l.kind == 1 ? 0 : l.result;
				int n = vs.size();
				if (l.kind != 3 && (carry == 0 || n - 1 == l.height)) {
					if (carry != 0) TalkWasmJvm.need(n >= 1 && vs.get(n - 1).type == carry, "branch value");
					c.jump(whenTrue, l.label);
					l.targeted = true;
					return;
				}
				JitClassFile.Label skip = c.label();
				c.jump(JitClassFile.negate(whenTrue), skip);
				branchFromLocals(l);
				c.bind(skip);
			}
			/** f64.copysign as bits (Math.copySign is no C2 intrinsic here: a real call once the inlining budget is gone) */
			void copySign() {
				int n = vs.size();
				args(D, D);
				int temp = spill(n - 1, D);
				v(JitClassFile.DSTORE, temp);
				c.invokestatic("java/lang/Double", "doubleToRawLongBits", "(D)J");
				c.lconst(Long.MAX_VALUE); c.op(JitClassFile.LAND);
				v(JitClassFile.DLOAD, temp);
				c.invokestatic("java/lang/Double", "doubleToRawLongBits", "(D)J");
				c.lconst(Long.MIN_VALUE); c.op(JitClassFile.LAND);
				c.op(JitClassFile.LOR);
				c.invokestatic("java/lang/Double", "longBitsToDouble", "(J)D");
				push(D);
				words += 4; if (words > maxWords) maxWords = words; words -= 4;
			}
			void eqz(char t) {
				if (fuses()) { operands(1); if (t == J) { c.lconst(0); c.op(0x94); } fused(JitClassFile.IFEQ); return; }
				if (helperCompares) { helper("eqz", I, t); return; }
				args(t);
				if (t == I) { c.op(JitClassFile.DUP); c.op(JitClassFile.INEG); c.op(JitClassFile.IOR); c.iconst(31); c.op(JitClassFile.IUSHR); c.iconst(1); c.op(JitClassFile.IXOR); }
				else { c.lconst(0); c.op(0x94); c.iconst(1); c.op(JitClassFile.IAND); c.iconst(1); c.op(JitClassFile.IXOR); }
				words += 4; if (words > maxWords) maxWords = words; words -= 4;
				push(I);
			}
			void numeric(int op) {
				switch (op) {
					case 0x45: eqz(I); break;
					case 0x46: compare(I, EQ, false); break;
					case 0x47: compare(I, NE, false); break;
					case 0x48: compare(I, LT, false); break;
					case 0x49: compare(I, LT, true); break;
					case 0x4a: compare(I, GT, false); break;
					case 0x4b: compare(I, GT, true); break;
					case 0x4c: compare(I, LE, false); break;
					case 0x4d: compare(I, LE, true); break;
					case 0x4e: compare(I, GE, false); break;
					case 0x4f: compare(I, GE, true); break;
					case 0x50: eqz(J); break;
					case 0x51: compare(J, EQ, false); break;
					case 0x52: compare(J, NE, false); break;
					case 0x53: compare(J, LT, false); break;
					case 0x54: compare(J, LT, true); break;
					case 0x55: compare(J, GT, false); break;
					case 0x56: compare(J, GT, true); break;
					case 0x57: compare(J, LE, false); break;
					case 0x58: compare(J, LE, true); break;
					case 0x59: compare(J, GE, false); break;
					case 0x5a: compare(J, GE, true); break;
					case 0x61: compare(D, EQ, false); break;
					case 0x62: compare(D, NE, false); break;
					case 0x63: compare(D, LT, false); break;
					case 0x64: compare(D, GT, false); break;
					case 0x65: compare(D, LE, false); break;
					case 0x66: compare(D, GE, false); break;
					case 0x67: helper("clz", I, I); break;
					case 0x68: helper("ctz", I, I); break;
					case 0x69: helper("popcnt", I, I); break;
					case 0x6a: op(JitClassFile.IADD, I, I, I); break;
					case 0x6b: op(JitClassFile.ISUB, I, I, I); break;
					case 0x6c: op(JitClassFile.IMUL, I, I, I); break;
					case 0x6d: helper("divs", I, I, I); break;
					case 0x6e: helper("divu", I, I, I); break;
					case 0x6f: op(0x70, I, I, I); break; // irem: traps on 0, MIN % -1 = 0 as Wasm
					case 0x70: helper("remu", I, I, I); break;
					case 0x71: op(JitClassFile.IAND, I, I, I); break;
					case 0x72: op(JitClassFile.IOR, I, I, I); break;
					case 0x73: op(JitClassFile.IXOR, I, I, I); break;
					case 0x74: op(JitClassFile.ISHL, I, I, I); break;
					case 0x75: op(JitClassFile.ISHR, I, I, I); break;
					case 0x76: op(JitClassFile.IUSHR, I, I, I); break;
					case 0x77: helper("rotl", I, I, I); break;
					case 0x78: helper("rotr", I, I, I); break;
					case 0x79: helper("clz", J, J); break;
					case 0x7a: helper("ctz", J, J); break;
					case 0x7b: helper("popcnt", J, J); break;
					case 0x7c: op(JitClassFile.LADD, J, J, J); break;
					case 0x7d: op(JitClassFile.LSUB, J, J, J); break;
					case 0x7e: op(JitClassFile.LMUL, J, J, J); break;
					case 0x7f: helper("divs", J, J, J); break;
					case 0x80: helper("divu", J, J, J); break;
					case 0x81: op(0x71, J, J, J); break; // lrem
					case 0x82: helper("remu", J, J, J); break;
					case 0x83: op(JitClassFile.LAND, J, J, J); break;
					case 0x84: op(JitClassFile.LOR, J, J, J); break;
					case 0x85: op(JitClassFile.LXOR, J, J, J); break;
					case 0x86: helper("shl", J, J, J); break;
					case 0x87: helper("shrs", J, J, J); break;
					case 0x88: helper("shru", J, J, J); break;
					case 0x89: helper("rotl", J, J, J); break;
					case 0x8a: helper("rotr", J, J, J); break;
					case 0x99: math("abs", "(D)D", D, D); break;
					case 0x9a: op(JitClassFile.DNEG, D, D); break;
					case 0x9b: math("ceil", "(D)D", D, D); break;
					case 0x9c: math("floor", "(D)D", D, D); break;
					case 0x9d: // trunc = copySign(floor(abs(x)), x): no branch
						args(D); c.op(JitClassFile.DUP2);
						c.invokestatic("java/lang/Math", "abs", "(D)D"); c.invokestatic("java/lang/Math", "floor", "(D)D");
						c.op(0x5e); c.op(JitClassFile.POP2); // dup2_x2, pop2: floor under x
						push(D); push(D); copySign();
						words += 4; if (words > maxWords) maxWords = words; words -= 4;
						break;
					case 0x9e: math("rint", "(D)D", D, D); break;
					case 0x9f: math("sqrt", "(D)D", D, D); break;
					case 0xa0: op(JitClassFile.DADD, D, D, D); break;
					case 0xa1: op(JitClassFile.DSUB, D, D, D); break;
					case 0xa2: op(JitClassFile.DMUL, D, D, D); break;
					case 0xa3: op(JitClassFile.DDIV, D, D, D); break;
					case 0xa4: math("min", "(DD)D", D, D, D); break;
					case 0xa5: math("max", "(DD)D", D, D, D); break;
					case 0xa6: copySign(); break;
					case 0xa7: op(JitClassFile.L2I, I, J); break;
					case 0xaa: helper("truncs", I, D); break;
					case 0xab: helper("truncu", I, D); break;
					case 0xac: op(JitClassFile.I2L, J, I); break;
					case 0xad: helper("extendu", J, I); break;
					case 0xb0: helper("truncsJ", J, D); break;
					case 0xb1: helper("truncuJ", J, D); break;
					case 0xb7: op(JitClassFile.I2D, D, I); break;
					case 0xb8: args(I); c.op(JitClassFile.I2L); c.lconst(0xffffffffL); c.op(JitClassFile.LAND); c.op(0x8a); push(D); break;
					case 0xb9: op(0x8a, D, J); break; // l2d
					case 0xba: helper("convu", D, J); break;
					case 0xbd: args(D); c.invokestatic("java/lang/Double", "doubleToRawLongBits", "(D)J"); push(J); break;
					case 0xbf: args(J); c.invokestatic("java/lang/Double", "longBitsToDouble", "(J)D"); push(D); break;
					case 0xc0: op(JitClassFile.I2B, I, I); break;
					case 0xc1: op(JitClassFile.I2S, I, I); break;
					default: throw new Reject("opcode 0x" + Integer.toHexString(op));
				}
			}

			int u8() { return p.b[pos++] & 255; }
			int u32() { int save = p.pos; p.pos = pos; int v = p.u32(); pos = p.pos; p.pos = save; return v; }
			int s32() { return (int) s64(); }
			long s64() { int save = p.pos; p.pos = pos; long v = p.s64(); pos = p.pos; p.pos = save; return v; }
			long f64bits() { int save = p.pos; p.pos = pos; long v = p.f64bits(); pos = p.pos; p.pos = save; return v; }
		}
	}

	private static final class Entry {
		final char type; boolean jvm;
		Entry(char type, boolean jvm) { this.type = type; this.jvm = jvm; }
	}
	/** kind: 0 block, 1 loop, 2 if, 3 the function */
	private static final class Ctl {
		final int kind; final char result; final int height;
		final JitClassFile.Label label;
		JitClassFile.Label elseLabel;
		boolean targeted, hadElse;
		Ctl(int kind, char result, int height, JitClassFile.Label label) { this.kind = kind; this.result = result; this.height = height; this.label = label; }
	}
}
