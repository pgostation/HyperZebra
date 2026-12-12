import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A WebAssembly 1.0 interpreter for the desktop: the official extensions' modules (box2d.wasm) run here exactly as the browser
 * runs the same bytes in the web player, so a stack behaves the same in both (Extensions.java). Not used in the web player.
 *
 * What it runs: WebAssembly 1.0 (numbers, structured control, calls through tables, one memory, globals, data and element
 * segments), the sign-extension operators, the non-trapping float-to-int conversions and memory.copy/fill. Imported functions
 * come from the Java side (Host); a module that imports anything else is refused.
 *
 * How: each function is decoded once into an int[] of operations with its branches resolved to positions and to the stack height
 * they unwind to (worked out from the operand stack's static height, as validation does). Values live in one long[] (i32 and
 * f32 as their 32 bits, i64 and f64 as 64); a call's locals start where its arguments are. Floats use Java's float and double
 * arithmetic, which is IEEE 754's with round to nearest, as WebAssembly's is: the same results bit for bit (NaN payloads aside).
 */
final class WasmVm {
	/** The desktop's extension modules: the jar's extensions/<module> (build.sh), else the project's native/box2d/ (a run from
	 *  the classes of a test); a stack that calls an extension it does not declare gets the declaration */
	static synchronized void install() {
		if (Extensions.loader != null) return;
		Extensions.declareOnUse = true;
		Extensions.loader = info -> {
			byte[] bytes = null;
			try (java.io.InputStream in = WasmVm.class.getResourceAsStream("/extensions/" + info.module())) {
				if (in != null) bytes = in.readAllBytes();
			}
			if (bytes == null) {
				java.io.File f = new java.io.File("native/" + info.id() + "/" + info.module());
				if (f.isFile()) bytes = java.nio.file.Files.readAllBytes(f.toPath());
			}
			if (bytes == null) return null;
			WasmVm vm = new WasmVm(bytes, null);
			return new Extensions.Module() {
				public int function(String name) { return vm.function(name); }
				public double call(int function, double... args) { return vm.call(function, args); }
				public int i32(int address) { return vm.i32(address); }
				public void readFloats(int address, float[] to, int count) { vm.readFloats(address, to, count); }
				public void readInts(int address, int[] to, int count) { vm.readInts(address, to, count); }
			};
		};
		Extensions.bytesLoader = (key, bytes) -> {
			WasmVm vm = new WasmVm(bytes, null); // (no imports: a module that imports anything is refused)
			return new Extensions.Module() {
				public int function(String name) { return vm.function(name); }
				public double call(int function, double... args) { return vm.call(function, args); }
				public int i32(int address) { return vm.i32(address); }
				public void readFloats(int address, float[] to, int count) { vm.readFloats(address, to, count); }
				public void readInts(int address, int[] to, int count) { vm.readInts(address, to, count); }
				public void write(int address, byte[] b) { vm.writeBytes(address, b); }
				public byte[] read(int address, int length) { return vm.readBytes(address, length); }
			};
		};
	}

	/** A trap (unreachable, out-of-bounds memory, division by zero, a bad indirect call…): the call is abandoned. */
	static final class Trap extends RuntimeException {
		Trap(String why) { super(why, null, false, false); }
	}
	/** An imported function: its arguments as raw bits (i32/f32 in the low 32 bits), the result likewise (ignored if none). */
	interface Host { long call(long[] args); }

	private static final VarHandle I16 = MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.LITTLE_ENDIAN);
	private static final VarHandle I32 = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
	private static final VarHandle I64 = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
	private static final byte I32T = 0x7F, I64T = 0x7E, F32T = 0x7D, F64T = 0x7C;
	private static final int MAX_PAGES = 16384; // 1 GiB
	private static final int STACK = 1 << 20;   // values (8 MiB)
	private static final int MAX_DEPTH = 4000;  // nested calls

	private static final class Type {
		final byte[] params, results;
		Type(byte[] params, byte[] results) { this.params = params; this.results = results; }
		boolean same(Type o) { return Arrays.equals(params, o.params) && Arrays.equals(results, o.results); }
	}
	private static final class Func {
		Type type;
		Host host;
		int locals;  // params + declared locals
		int[] code;  // decoded
		int bodyStart, bodyEnd;
		byte[] localTypes;
	}

	private final List<Type> types = new ArrayList<>();
	private final List<Func> funcs = new ArrayList<>();
	private final Map<String,Integer> exports = new HashMap<>();
	private final Map<String,Integer> exportedGlobals = new HashMap<>();
	private long[] globals = new long[0];
	private byte[] globalTypes = new byte[0];
	private int[] table = new int[0];
	private byte[] mem = new byte[0];
	private int pages, maxPages = MAX_PAGES;
	private final long[] stack = new long[STACK];
	private int depth;
	private final byte[] module;

	/** Reads, decodes and instantiates the module; imports name Java functions ("module.name"). */
	WasmVm(byte[] module, Map<String,Host> imports) throws IOException {
		this.module = module;
		try { parse(imports == null ? Map.of() : imports); }
		catch (RuntimeException e) { throw new IOException("Invalid WebAssembly module: " + e, e); }
		for (Func f : funcs) if (f.host == null) {
			try { f.code = new Decoder(f).decode(); }
			catch (RuntimeException e) { throw new IOException("WebAssembly function " + funcs.indexOf(f) + " not supported: " + e.getMessage(), e); }
		}
	}

	/** The index of an exported function, -1 if none */
	int function(String name) { Integer i = exports.get(name); return i == null ? -1 : i; }
	/** The number of results the function has (0 or 1) */
	int results(int function) { return funcs.get(function).type.results.length; }

	/** Calls the function with numbers, each converted to its parameter's type (an i32 from a double: its whole part, as a
	 *  JavaScript caller's ToInt32); the result as a double (NaN when there is none). */
	synchronized double call(int function, double... args) {
		Func f = funcs.get(function);
		byte[] p = f.type.params;
		if (args.length != p.length) throw new IllegalArgumentException("wrong number of arguments");
		for (int i = 0; i < p.length; i++) stack[i] = toRaw(p[i], args[i]);
		invoke(function, 0);
		if (f.type.results.length == 0) return Double.NaN;
		return fromRaw(f.type.results[0], stack[0]);
	}
	/** Calls with raw values (i32/f32 bits, i64, f64 bits); the first result's raw value (0 if none). */
	synchronized long callRaw(int function, long... args) {
		System.arraycopy(args, 0, stack, 0, args.length);
		invoke(function, 0);
		return funcs.get(function).type.results.length == 0 ? 0 : stack[0];
	}
	private void invoke(int function, int fp) {
		depth = 0;
		try { exec(function, fp); }
		catch (Trap t) { throw t; }
		catch (IndexOutOfBoundsException | NegativeArraySizeException e) { throw new Trap("out of bounds memory access"); }
		catch (ArithmeticException e) { throw new Trap("integer divide by zero"); }
		catch (StackOverflowError e) { throw new Trap("call stack exhausted"); }
	}

	/** The memory now (it is replaced when it grows) */
	synchronized byte[] memory() { return mem; }
	synchronized void writeBytes(int address, byte[] b) {
		if (address < 0 || (long) address + b.length > mem.length) throw new Trap("out of bounds memory access");
		System.arraycopy(b, 0, mem, address, b.length);
	}
	synchronized byte[] readBytes(int address, int length) {
		if (address < 0 || length < 0 || (long) address + length > mem.length) throw new Trap("out of bounds memory access");
		return Arrays.copyOfRange(mem, address, address + length);
	}
	synchronized int i32(int address) { return (int) I32.get(mem, address); }
	synchronized float f32(int address) { return Float.intBitsToFloat((int) I32.get(mem, address)); }
	synchronized void readInts(int address, int[] to, int count) { for (int i = 0; i < count; i++) to[i] = (int) I32.get(mem, address + 4 * i); }
	synchronized void readFloats(int address, float[] to, int count) { for (int i = 0; i < count; i++) to[i] = Float.intBitsToFloat((int) I32.get(mem, address + 4 * i)); }

	static long toRaw(byte type, double v) {
		return switch (type) {
			case I32T -> toInt32(v) & 0xFFFFFFFFL;
			case I64T -> (long) v;
			case F32T -> Float.floatToRawIntBits((float) v) & 0xFFFFFFFFL;
			default -> Double.doubleToRawLongBits(v);
		};
	}
	static double fromRaw(byte type, long raw) {
		return switch (type) {
			case I32T -> (int) raw;
			case I64T -> raw;
			case F32T -> Float.intBitsToFloat((int) raw);
			default -> Double.longBitsToDouble(raw);
		};
	}
	/** JavaScript's ToInt32 */
	static int toInt32(double v) {
		if (Double.isNaN(v) || Double.isInfinite(v)) return 0;
		double t = v < 0 ? Math.ceil(v) : Math.floor(v);
		return (int) (long) (t % 4294967296.0);
	}

	// ---------------------------------------------------------------- parsing

	private int pos;
	private int u8() { return module[pos++] & 0xFF; }
	private int u32() {
		int result = 0, shift = 0, b;
		do { b = module[pos++] & 0xFF; result |= (b & 0x7F) << shift; shift += 7; } while ((b & 0x80) != 0);
		return result;
	}
	private int s32() {
		int result = 0, shift = 0, b;
		do { b = module[pos++] & 0xFF; result |= (b & 0x7F) << shift; shift += 7; } while ((b & 0x80) != 0);
		if (shift < 32 && (b & 0x40) != 0) result |= -1 << shift;
		return result;
	}
	private long s64() {
		long result = 0; int shift = 0, b;
		do { b = module[pos++] & 0xFF; result |= (long) (b & 0x7F) << shift; shift += 7; } while ((b & 0x80) != 0);
		if (shift < 64 && (b & 0x40) != 0) result |= -1L << shift;
		return result;
	}
	private String name() { int n = u32(); String s = new String(module, pos, n, StandardCharsets.UTF_8); pos += n; return s; }
	private byte[] valTypes() { int n = u32(); byte[] t = new byte[n]; for (int i = 0; i < n; i++) t[i] = (byte) u8(); return t; }
	private void limits(boolean memory) {
		int flags = u8(); int min = u32(); int max = (flags & 1) != 0 ? u32() : -1;
		if (memory) {
			if (min > MAX_PAGES) throw new IllegalStateException("memory too large");
			pages = min; maxPages = max < 0 ? MAX_PAGES : Math.min(max, MAX_PAGES);
			mem = new byte[min * 65536];
		} else table = new int[min];
		if (!memory) Arrays.fill(table, -1);
	}
	/** A constant expression: i32/i64/f32/f64.const or global.get, then end */
	private long constExpr() {
		int op = u8(); long v;
		switch (op) {
			case 0x41 -> v = s32() & 0xFFFFFFFFL;
			case 0x42 -> v = s64();
			case 0x43 -> { v = (module[pos] & 0xFFL) | (module[pos + 1] & 0xFFL) << 8 | (module[pos + 2] & 0xFFL) << 16 | (module[pos + 3] & 0xFFL) << 24; pos += 4; }
			case 0x44 -> { v = 0; for (int i = 0; i < 8; i++) v |= (module[pos + i] & 0xFFL) << (8 * i); pos += 8; }
			case 0x23 -> v = globals[u32()];
			default -> throw new IllegalStateException("constant expression " + op);
		}
		if (u8() != 0x0B) throw new IllegalStateException("constant expression end");
		return v;
	}

	private void parse(Map<String,Host> imports) {
		if (module.length < 8 || module[0] != 0 || module[1] != 'a' || module[2] != 's' || module[3] != 'm' || module[4] != 1)
			throw new IllegalStateException("not a WebAssembly 1 module");
		pos = 8;
		int[] funcTypes = new int[0];
		int imported = 0;
		List<long[]> dataLater = new ArrayList<>();
		while (pos < module.length) {
			int id = u8(), size = u32(), end = pos + size;
			switch (id) {
				case 1 -> { // types
					for (int n = u32(); n > 0; n--) {
						if (u8() != 0x60) throw new IllegalStateException("type form");
						types.add(new Type(valTypes(), valTypes()));
					}
				}
				case 2 -> { // imports
					for (int n = u32(); n > 0; n--) {
						String m = name(), field = name(); int kind = u8();
						if (kind != 0) throw new IllegalStateException("only function imports: " + m + "." + field);
						Func f = new Func(); f.type = types.get(u32());
						f.host = imports.get(m + "." + field);
						if (f.host == null) throw new IllegalStateException("no import " + m + "." + field);
						funcs.add(f); imported++;
					}
				}
				case 3 -> { // functions
					int n = u32(); funcTypes = new int[n];
					for (int i = 0; i < n; i++) { Func f = new Func(); f.type = types.get(u32()); funcs.add(f); }
				}
				case 4 -> { for (int n = u32(); n > 0; n--) { if (u8() != 0x70) throw new IllegalStateException("table type"); limits(false); } }
				case 5 -> { for (int n = u32(); n > 0; n--) limits(true); }
				case 6 -> { // globals
					int n = u32(); globals = new long[n]; globalTypes = new byte[n];
					for (int i = 0; i < n; i++) { globalTypes[i] = (byte) u8(); u8(); globals[i] = constExpr(); }
				}
				case 7 -> { // exports
					for (int n = u32(); n > 0; n--) {
						String name = name(); int kind = u8(), index = u32();
						if (kind == 0) exports.put(name, index);
						else if (kind == 3) exportedGlobals.put(name, index);
					}
				}
				case 8 -> u32(); // start: none of ours has one
				case 9 -> { // elements (active, table 0)
					for (int n = u32(); n > 0; n--) {
						int flags = u32();
						if (flags != 0) throw new IllegalStateException("element segment kind " + flags);
						int offset = (int) constExpr();
						for (int k = u32(), i = 0; i < k; i++) {
							int f = u32();
							if (offset + i >= table.length) throw new IllegalStateException("element segment past the table");
							table[offset + i] = f;
						}
					}
				}
				case 10 -> { // code
					int n = u32();
					for (int i = 0; i < n; i++) {
						int bodySize = u32(), bodyEnd = pos + bodySize;
						Func f = funcs.get(imported + i);
						int locals = f.type.params.length;
						List<Byte> lt = new ArrayList<>();
						for (byte b : f.type.params) lt.add(b);
						for (int groups = u32(); groups > 0; groups--) {
							int count = u32(); byte t = (byte) u8();
							locals += count; if (locals > 50000) throw new IllegalStateException("too many locals");
							for (int k = 0; k < count; k++) lt.add(t);
						}
						f.locals = locals; f.localTypes = new byte[lt.size()];
						for (int k = 0; k < lt.size(); k++) f.localTypes[k] = lt.get(k);
						f.bodyStart = pos; f.bodyEnd = bodyEnd;
						pos = bodyEnd;
					}
				}
				case 11 -> { // data (active, memory 0)
					for (int n = u32(); n > 0; n--) {
						int flags = u32();
						if (flags != 0) throw new IllegalStateException("data segment kind " + flags);
						int offset = (int) constExpr(), length = u32();
						dataLater.add(new long[]{offset, pos, length});
						pos += length;
					}
				}
				default -> { } // custom, datacount
			}
			pos = end;
		}
		for (long[] d : dataLater) System.arraycopy(module, (int) d[1], mem, (int) d[0], (int) d[2]);
	}

	// ---------------------------------------------------------------- decoding

	// operations of the decoded code that are not WebAssembly's own opcodes
	private static final int JUMP = 0x100;      // target
	private static final int JUMP_IF = 0x101;   // target (pops the condition)
	private static final int JUMP_UNLESS = 0x102;
	private static final int UNWIND = 0x103;    // target, height, arity
	private static final int UNWIND_IF = 0x104; // target, height, arity
	private static final int TABLE = 0x105;     // count, then (target, height, arity) × (count + 1)
	private static final int RET = 0x106;       // arity
	private static final int FC = 0x200;        // 0xFC n becomes FC + n

	private final class Decoder {
		final Func f;
		int[] out = new int[256]; int n;
		int height;          // operand values above the locals
		boolean dead;        // after br/return/unreachable until the block ends
		final ArrayList<Label> labels = new ArrayList<>();
		Decoder(Func f) { this.f = f; }
		final class Label {
			boolean loop; int start; int height; int arity; int params; boolean isIf; int elseFix = -1;
			final ArrayList<Integer> fixes = new ArrayList<>();
			int branchArity() { return loop ? params : arity; }
		}
		void emit(int v) { if (n == out.length) out = Arrays.copyOf(out, n * 2); out[n++] = v; }
		int base() { return f.locals; }

		int[] decode() {
			pos = f.bodyStart;
			Label top = new Label(); top.arity = f.type.results.length; top.height = 0;
			labels.add(top);
			int deadNest = 0; // blocks opened inside unreachable code
			while (true) {
				int op = u8();
				if (dead) {
					// after an unconditional branch nothing is emitted until the block it is in ends (or reaches its else)
					if (op == 0x02 || op == 0x03 || op == 0x04) { blockType(); deadNest++; continue; }
					if (op == 0x0B && deadNest > 0) { deadNest--; continue; }
					if (op != 0x05 && op != 0x0B) { skipImmediates(op); continue; }
					if (op == 0x05 && deadNest > 0) continue;
				}
				if (op == 0x0B && labels.size() == 1) { // the function's end
					if (!dead) { emit(RET); emit(top.arity); }
					for (int at : top.fixes) out[at] = n;
					if (!top.fixes.isEmpty()) { emit(RET); emit(top.arity); }
					break;
				}
				instruction(op);
			}
			if (pos != f.bodyEnd) throw new IllegalStateException("function body size");
			return Arrays.copyOf(out, n);
		}
		void skipImmediates(int op) {
			switch (op) {
				case 0x0C, 0x0D, 0x10, 0x20, 0x21, 0x22, 0x23, 0x24, 0x41 -> s32();
				case 0x0E -> { for (int k = u32() + 1; k > 0; k--) u32(); }
				case 0x11 -> { u32(); u32(); }
				case 0x42 -> s64();
				case 0x43 -> pos += 4;
				case 0x44 -> pos += 8;
				case 0x3F, 0x40 -> u8();
				case 0xFC -> { int sub = u32(); if (sub == 10) { u8(); u8(); } else if (sub == 11) u8(); }
				default -> { if (op >= 0x28 && op <= 0x3E) { u32(); u32(); } }
			}
		}
		/** params, results of a block type */
		int[] blockType() {
			int t = s32();
			if (t == -64) return new int[]{0, 0};              // 0x40: empty
			if (t < 0) return new int[]{0, 1};                 // a value type
			Type type = types.get(t); return new int[]{type.params.length, type.results.length};
		}
		Label open(boolean loop, boolean isIf) {
			int[] bt = blockType();
			if (isIf) pop(1);
			Label l = new Label(); l.loop = loop; l.isIf = isIf; l.params = bt[0]; l.arity = bt[1];
			l.height = height - bt[0]; l.start = n;
			labels.add(l);
			return l;
		}
		void elseOp() {
			Label l = labels.get(labels.size() - 1);
			if (!dead) { emit(JUMP); l.fixes.add(n); emit(0); }
			if (l.elseFix >= 0) { out[l.elseFix] = n; l.elseFix = -1; }
			height = l.height + l.params; dead = false;
		}
		void endOp() {
			Label l = labels.remove(labels.size() - 1);
			if (l.elseFix >= 0) out[l.elseFix] = n; // an if without else
			for (int at : l.fixes) out[at] = n;
			height = l.height + l.arity; dead = false;
		}
		void pop(int k) { height -= k; if (height < 0) throw new IllegalStateException("operand stack underflow"); }
		void push(int k) { height += k; }
		/** A branch to label depth d: a plain jump when the values are where the label wants them already */
		void branch(int d, boolean conditional) {
			if (conditional) pop(1);
			Label l = labels.get(labels.size() - 1 - d);
			int arity = l.branchArity();
			boolean plain = height == l.height + arity;
			if (plain) emit(conditional ? JUMP_IF : JUMP);
			else emit(conditional ? UNWIND_IF : UNWIND);
			if (l.loop) emit(l.start); else { l.fixes.add(n); emit(0); }
			if (!plain) { emit(base() + l.height); emit(arity); }
			if (!conditional) dead = true;
		}

		void instruction(int op) {
			switch (op) {
				case 0x00 -> { emit(0x00); dead = true; }
				case 0x01 -> { }
				case 0x02 -> open(false, false);
				case 0x03 -> { Label l = open(true, false); l.start = n; }
				case 0x04 -> { Label l = open(false, true); emit(JUMP_UNLESS); l.elseFix = n; emit(0); }
				case 0x05 -> elseOp();
				case 0x0B -> endOp();
				case 0x0C -> branch(u32(), false);
				case 0x0D -> branch(u32(), true);
				case 0x0E -> {
					int count = u32();
					pop(1);
					emit(TABLE); emit(count);
					for (int i = 0; i <= count; i++) {
						Label l = labels.get(labels.size() - 1 - u32());
						if (l.loop) emit(l.start); else { l.fixes.add(n); emit(0); }
						emit(base() + l.height); emit(l.branchArity());
					}
					dead = true;
				}
				case 0x0F -> { emit(RET); emit(f.type.results.length); dead = true; }
				case 0x10 -> {
					int callee = u32(); Type t = funcs.get(callee).type;
					emit(0x10); emit(callee); emit(base() + height - t.params.length);
					pop(t.params.length); push(t.results.length);
				}
				case 0x11 -> {
					int typeIndex = u32(); if (u8() != 0) throw new IllegalStateException("table index");
					Type t = types.get(typeIndex);
					pop(1);
					emit(0x11); emit(typeIndex); emit(base() + height - t.params.length);
					pop(t.params.length); push(t.results.length);
				}
				case 0x1A -> { emit(0x1A); pop(1); }
				case 0x1B -> { emit(0x1B); pop(2); }
				case 0x1C -> { for (int k = u32(); k > 0; k--) u8(); emit(0x1B); pop(2); } // select t
				case 0x20 -> { emit(0x20); emit(u32()); push(1); }
				case 0x21 -> { emit(0x21); emit(u32()); pop(1); }
				case 0x22 -> { emit(0x22); emit(u32()); }
				case 0x23 -> { emit(0x23); emit(u32()); push(1); }
				case 0x24 -> { emit(0x24); emit(u32()); pop(1); }
				case 0x3F -> { u8(); emit(0x3F); push(1); }
				case 0x40 -> { u8(); emit(0x40); }
				case 0x41 -> { emit(0x41); emit(s32()); push(1); }
				case 0x42 -> { long v = s64(); emit(0x42); emit((int) v); emit((int) (v >>> 32)); push(1); }
				case 0x43 -> {
					int v = (module[pos] & 0xFF) | (module[pos + 1] & 0xFF) << 8 | (module[pos + 2] & 0xFF) << 16 | (module[pos + 3] & 0xFF) << 24;
					pos += 4; emit(0x41); emit(v); push(1);
				}
				case 0x44 -> {
					long v = 0; for (int i = 0; i < 8; i++) v |= (module[pos + i] & 0xFFL) << (8 * i);
					pos += 8; emit(0x42); emit((int) v); emit((int) (v >>> 32)); push(1);
				}
				case 0xFC -> {
					int sub = u32();
					if (sub <= 7) { emit(FC + sub); }
					else if (sub == 10) { u8(); u8(); emit(FC + 10); pop(3); }
					else if (sub == 11) { u8(); emit(FC + 11); pop(3); }
					else throw new IllegalStateException("0xFC " + sub);
				}
				default -> {
					if (op >= 0x28 && op <= 0x35) { u32(); emit(op); emit(u32()); }          // loads: pop 1 push 1
					else if (op >= 0x36 && op <= 0x3E) { u32(); emit(op); emit(u32()); pop(2); }
					else if (op == 0x45 || op == 0x50 || op >= 0x67 && op <= 0x69 || op >= 0x79 && op <= 0x7B
							|| op >= 0x8B && op <= 0x91 || op >= 0x99 && op <= 0x9F || op >= 0xA7 && op <= 0xC4) emit(op); // unary
					else if (op >= 0x46 && op <= 0x66 || op >= 0x6A && op <= 0x78 || op >= 0x7C && op <= 0x8A
							|| op >= 0x92 && op <= 0x98 || op >= 0xA0 && op <= 0xA6) { emit(op); pop(1); } // binary
					else throw new IllegalStateException("opcode 0x" + Integer.toHexString(op));
				}
			}
		}
	}

	// ---------------------------------------------------------------- execution

	private static int ea(long base, int offset) {
		long a = (base & 0xFFFFFFFFL) + (offset & 0xFFFFFFFFL);
		if (a > Integer.MAX_VALUE - 8) throw new Trap("out of bounds memory access");
		return (int) a;
	}
	private static float f(long v) { return Float.intBitsToFloat((int) v); }
	private static long f(float v) { return Float.floatToRawIntBits(v) & 0xFFFFFFFFL; }
	private static double d(long v) { return Double.longBitsToDouble(v); }
	private static long d(double v) { return Double.doubleToRawLongBits(v); }
	private static long i(int v) { return v & 0xFFFFFFFFL; }
	private static long b(boolean v) { return v ? 1 : 0; }
	private static float truncF(float x) { return (float) (x < 0 ? Math.ceil(x) : Math.floor(x)); }
	private static double truncD(double x) { return x < 0 ? Math.ceil(x) : Math.floor(x); }
	private static float u64ToF32(long x) { return x >= 0 ? (float) x : (float) ((x >>> 1) | (x & 1)) * 2f; }
	private static double u64ToF64(long x) { return x >= 0 ? (double) x : (double) ((x >>> 1) | (x & 1)) * 2.0; }
	private static int truncI32(double x, boolean signed, boolean saturate) {
		if (Double.isNaN(x)) { if (saturate) return 0; throw new Trap("invalid conversion to integer"); }
		double t = truncD(x);
		if (signed) {
			if (t < -2147483648.0 || t > 2147483647.0) { if (saturate) return t < 0 ? Integer.MIN_VALUE : Integer.MAX_VALUE; throw new Trap("integer overflow"); }
			return (int) t;
		}
		if (t < 0 || t > 4294967295.0) { if (saturate) return t < 0 ? 0 : -1; throw new Trap("integer overflow"); }
		return (int) (long) t;
	}
	private static long truncI64(double x, boolean signed, boolean saturate) {
		if (Double.isNaN(x)) { if (saturate) return 0; throw new Trap("invalid conversion to integer"); }
		double t = truncD(x);
		if (signed) {
			if (t < -9.223372036854775808E18 || t >= 9.223372036854775808E18) { if (saturate) return t < 0 ? Long.MIN_VALUE : Long.MAX_VALUE; throw new Trap("integer overflow"); }
			return (long) t;
		}
		if (t < 0 || t >= 1.8446744073709551616E19) { if (saturate) return t < 0 ? 0 : -1L; throw new Trap("integer overflow"); }
		return t >= 9.223372036854775808E18 ? (long) (t - 9.223372036854775808E18) ^ Long.MIN_VALUE : (long) t;
	}
	private static float nearestF(float x) { return (float) Math.rint(x); }

	private void exec(int index, int fp) {
		Func fn = funcs.get(index);
		long[] s = stack;
		if (fn.host != null) {
			int np = fn.type.params.length;
			long r = fn.host.call(Arrays.copyOfRange(s, fp, fp + np));
			if (fn.type.results.length > 0) s[fp] = r;
			return;
		}
		if (++depth > MAX_DEPTH) throw new Trap("call stack exhausted");
		int[] c = fn.code;
		int np = fn.type.params.length;
		if (fp + fn.locals + 65536 > s.length) throw new Trap("call stack exhausted");
		for (int k = fp + np, e = fp + fn.locals; k < e; k++) s[k] = 0;
		int sp = fp + fn.locals; // next free slot
		int pc = 0;
		byte[] m = mem;
		while (true) {
			int op = c[pc++];
			switch (op) {
				case 0x00 -> throw new Trap("unreachable");
				case JUMP -> pc = c[pc];
				case JUMP_IF -> { if ((int) s[--sp] != 0) pc = c[pc]; else pc++; }
				case JUMP_UNLESS -> { if ((int) s[--sp] == 0) pc = c[pc]; else pc++; }
				case UNWIND -> {
					int to = fp + c[pc + 1], k = c[pc + 2];
					System.arraycopy(s, sp - k, s, to, k); sp = to + k; pc = c[pc];
				}
				case UNWIND_IF -> {
					if ((int) s[--sp] != 0) { int to = fp + c[pc + 1], k = c[pc + 2]; System.arraycopy(s, sp - k, s, to, k); sp = to + k; pc = c[pc]; }
					else pc += 3;
				}
				case TABLE -> {
					int count = c[pc], v = (int) s[--sp];
					int entry = pc + 1 + 3 * (v < 0 || v >= count ? count : v);
					int to = fp + c[entry + 1], k = c[entry + 2];
					System.arraycopy(s, sp - k, s, to, k); sp = to + k; pc = c[entry];
				}
				case RET -> {
					int k = c[pc];
					System.arraycopy(s, sp - k, s, fp, k);
					depth--;
					return;
				}
				case 0x10 -> {
					int callee = c[pc], at = fp + c[pc + 1]; pc += 2;
					exec(callee, at);
					m = mem;
					sp = at + funcs.get(callee).type.results.length;
				}
				case 0x11 -> {
					Type t = types.get(c[pc]); int at = fp + c[pc + 1]; pc += 2;
					int slot = (int) s[--sp];
					if (slot < 0 || slot >= table.length || table[slot] < 0) throw new Trap("undefined element");
					int callee = table[slot];
					if (!funcs.get(callee).type.same(t)) throw new Trap("indirect call type mismatch");
					exec(callee, at);
					m = mem;
					sp = at + t.results.length;
				}
				case 0x1A -> sp--;
				case 0x1B -> { sp -= 2; if ((int) s[sp + 1] == 0) s[sp - 1] = s[sp]; }
				case 0x20 -> s[sp++] = s[fp + c[pc++]];
				case 0x21 -> s[fp + c[pc++]] = s[--sp];
				case 0x22 -> s[fp + c[pc++]] = s[sp - 1];
				case 0x23 -> s[sp++] = globals[c[pc++]];
				case 0x24 -> globals[c[pc++]] = s[--sp];
				// loads
				case 0x28 -> { s[sp - 1] = i((int) I32.get(m, ea(s[sp - 1], c[pc++]))); }
				case 0x29 -> { s[sp - 1] = (long) I64.get(m, ea(s[sp - 1], c[pc++])); }
				case 0x2A -> { s[sp - 1] = i((int) I32.get(m, ea(s[sp - 1], c[pc++]))); }
				case 0x2B -> { s[sp - 1] = (long) I64.get(m, ea(s[sp - 1], c[pc++])); }
				case 0x2C -> { s[sp - 1] = i(m[ea(s[sp - 1], c[pc++])]); }
				case 0x2D -> { s[sp - 1] = m[ea(s[sp - 1], c[pc++])] & 0xFF; }
				case 0x2E -> { s[sp - 1] = i((short) I16.get(m, ea(s[sp - 1], c[pc++]))); }
				case 0x2F -> { s[sp - 1] = (short) I16.get(m, ea(s[sp - 1], c[pc++])) & 0xFFFF; }
				case 0x30 -> { s[sp - 1] = m[ea(s[sp - 1], c[pc++])]; }
				case 0x31 -> { s[sp - 1] = m[ea(s[sp - 1], c[pc++])] & 0xFFL; }
				case 0x32 -> { s[sp - 1] = (short) I16.get(m, ea(s[sp - 1], c[pc++])); }
				case 0x33 -> { s[sp - 1] = (short) I16.get(m, ea(s[sp - 1], c[pc++])) & 0xFFFFL; }
				case 0x34 -> { s[sp - 1] = (int) I32.get(m, ea(s[sp - 1], c[pc++])); }
				case 0x35 -> { s[sp - 1] = (int) I32.get(m, ea(s[sp - 1], c[pc++])) & 0xFFFFFFFFL; }
				// stores
				case 0x36, 0x38, 0x3E -> { sp -= 2; I32.set(m, ea(s[sp], c[pc++]), (int) s[sp + 1]); }
				case 0x37, 0x39 -> { sp -= 2; I64.set(m, ea(s[sp], c[pc++]), s[sp + 1]); }
				case 0x3A, 0x3C -> { sp -= 2; m[ea(s[sp], c[pc++])] = (byte) s[sp + 1]; }
				case 0x3B, 0x3D -> { sp -= 2; I16.set(m, ea(s[sp], c[pc++]), (short) s[sp + 1]); }
				case 0x3F -> s[sp++] = pages;
				case 0x40 -> { s[sp - 1] = i(grow((int) s[sp - 1])); m = mem; }
				case 0x41 -> s[sp++] = i(c[pc++]);
				case 0x42 -> { s[sp++] = (c[pc] & 0xFFFFFFFFL) | (long) c[pc + 1] << 32; pc += 2; }
				// i32 comparisons
				case 0x45 -> s[sp - 1] = b((int) s[sp - 1] == 0);
				case 0x46 -> { sp--; s[sp - 1] = b((int) s[sp - 1] == (int) s[sp]); }
				case 0x47 -> { sp--; s[sp - 1] = b((int) s[sp - 1] != (int) s[sp]); }
				case 0x48 -> { sp--; s[sp - 1] = b((int) s[sp - 1] < (int) s[sp]); }
				case 0x49 -> { sp--; s[sp - 1] = b(Integer.compareUnsigned((int) s[sp - 1], (int) s[sp]) < 0); }
				case 0x4A -> { sp--; s[sp - 1] = b((int) s[sp - 1] > (int) s[sp]); }
				case 0x4B -> { sp--; s[sp - 1] = b(Integer.compareUnsigned((int) s[sp - 1], (int) s[sp]) > 0); }
				case 0x4C -> { sp--; s[sp - 1] = b((int) s[sp - 1] <= (int) s[sp]); }
				case 0x4D -> { sp--; s[sp - 1] = b(Integer.compareUnsigned((int) s[sp - 1], (int) s[sp]) <= 0); }
				case 0x4E -> { sp--; s[sp - 1] = b((int) s[sp - 1] >= (int) s[sp]); }
				case 0x4F -> { sp--; s[sp - 1] = b(Integer.compareUnsigned((int) s[sp - 1], (int) s[sp]) >= 0); }
				// i64 comparisons
				case 0x50 -> s[sp - 1] = b(s[sp - 1] == 0);
				case 0x51 -> { sp--; s[sp - 1] = b(s[sp - 1] == s[sp]); }
				case 0x52 -> { sp--; s[sp - 1] = b(s[sp - 1] != s[sp]); }
				case 0x53 -> { sp--; s[sp - 1] = b(s[sp - 1] < s[sp]); }
				case 0x54 -> { sp--; s[sp - 1] = b(Long.compareUnsigned(s[sp - 1], s[sp]) < 0); }
				case 0x55 -> { sp--; s[sp - 1] = b(s[sp - 1] > s[sp]); }
				case 0x56 -> { sp--; s[sp - 1] = b(Long.compareUnsigned(s[sp - 1], s[sp]) > 0); }
				case 0x57 -> { sp--; s[sp - 1] = b(s[sp - 1] <= s[sp]); }
				case 0x58 -> { sp--; s[sp - 1] = b(Long.compareUnsigned(s[sp - 1], s[sp]) <= 0); }
				case 0x59 -> { sp--; s[sp - 1] = b(s[sp - 1] >= s[sp]); }
				case 0x5A -> { sp--; s[sp - 1] = b(Long.compareUnsigned(s[sp - 1], s[sp]) >= 0); }
				// f32 comparisons
				case 0x5B -> { sp--; s[sp - 1] = b(f(s[sp - 1]) == f(s[sp])); }
				case 0x5C -> { sp--; s[sp - 1] = b(f(s[sp - 1]) != f(s[sp])); }
				case 0x5D -> { sp--; s[sp - 1] = b(f(s[sp - 1]) < f(s[sp])); }
				case 0x5E -> { sp--; s[sp - 1] = b(f(s[sp - 1]) > f(s[sp])); }
				case 0x5F -> { sp--; s[sp - 1] = b(f(s[sp - 1]) <= f(s[sp])); }
				case 0x60 -> { sp--; s[sp - 1] = b(f(s[sp - 1]) >= f(s[sp])); }
				// f64 comparisons
				case 0x61 -> { sp--; s[sp - 1] = b(d(s[sp - 1]) == d(s[sp])); }
				case 0x62 -> { sp--; s[sp - 1] = b(d(s[sp - 1]) != d(s[sp])); }
				case 0x63 -> { sp--; s[sp - 1] = b(d(s[sp - 1]) < d(s[sp])); }
				case 0x64 -> { sp--; s[sp - 1] = b(d(s[sp - 1]) > d(s[sp])); }
				case 0x65 -> { sp--; s[sp - 1] = b(d(s[sp - 1]) <= d(s[sp])); }
				case 0x66 -> { sp--; s[sp - 1] = b(d(s[sp - 1]) >= d(s[sp])); }
				// i32 arithmetic
				case 0x67 -> s[sp - 1] = Integer.numberOfLeadingZeros((int) s[sp - 1]);
				case 0x68 -> s[sp - 1] = Integer.numberOfTrailingZeros((int) s[sp - 1]);
				case 0x69 -> s[sp - 1] = Integer.bitCount((int) s[sp - 1]);
				case 0x6A -> { sp--; s[sp - 1] = i((int) s[sp - 1] + (int) s[sp]); }
				case 0x6B -> { sp--; s[sp - 1] = i((int) s[sp - 1] - (int) s[sp]); }
				case 0x6C -> { sp--; s[sp - 1] = i((int) s[sp - 1] * (int) s[sp]); }
				case 0x6D -> { sp--; int a = (int) s[sp - 1], v = (int) s[sp]; if (v == 0) throw new Trap("integer divide by zero"); if (a == Integer.MIN_VALUE && v == -1) throw new Trap("integer overflow"); s[sp - 1] = i(a / v); }
				case 0x6E -> { sp--; int v = (int) s[sp]; if (v == 0) throw new Trap("integer divide by zero"); s[sp - 1] = i(Integer.divideUnsigned((int) s[sp - 1], v)); }
				case 0x6F -> { sp--; int v = (int) s[sp]; if (v == 0) throw new Trap("integer divide by zero"); s[sp - 1] = i(v == -1 ? 0 : (int) s[sp - 1] % v); }
				case 0x70 -> { sp--; int v = (int) s[sp]; if (v == 0) throw new Trap("integer divide by zero"); s[sp - 1] = i(Integer.remainderUnsigned((int) s[sp - 1], v)); }
				case 0x71 -> { sp--; s[sp - 1] = i((int) s[sp - 1] & (int) s[sp]); }
				case 0x72 -> { sp--; s[sp - 1] = i((int) s[sp - 1] | (int) s[sp]); }
				case 0x73 -> { sp--; s[sp - 1] = i((int) s[sp - 1] ^ (int) s[sp]); }
				case 0x74 -> { sp--; s[sp - 1] = i((int) s[sp - 1] << (int) s[sp]); }
				case 0x75 -> { sp--; s[sp - 1] = i((int) s[sp - 1] >> (int) s[sp]); }
				case 0x76 -> { sp--; s[sp - 1] = i((int) s[sp - 1] >>> (int) s[sp]); }
				case 0x77 -> { sp--; s[sp - 1] = i(Integer.rotateLeft((int) s[sp - 1], (int) s[sp])); }
				case 0x78 -> { sp--; s[sp - 1] = i(Integer.rotateRight((int) s[sp - 1], (int) s[sp])); }
				// f32 arithmetic
				case 0x8B -> s[sp - 1] = s[sp - 1] & 0x7FFFFFFFL;
				case 0x8C -> s[sp - 1] = s[sp - 1] ^ 0x80000000L;
				case 0x8D -> s[sp - 1] = f((float) Math.ceil(f(s[sp - 1])));
				case 0x8E -> s[sp - 1] = f((float) Math.floor(f(s[sp - 1])));
				case 0x8F -> s[sp - 1] = f(truncF(f(s[sp - 1])));
				case 0x90 -> s[sp - 1] = f(nearestF(f(s[sp - 1])));
				case 0x91 -> s[sp - 1] = f((float) Math.sqrt(f(s[sp - 1])));
				case 0x92 -> { sp--; s[sp - 1] = f(f(s[sp - 1]) + f(s[sp])); }
				case 0x93 -> { sp--; s[sp - 1] = f(f(s[sp - 1]) - f(s[sp])); }
				case 0x94 -> { sp--; s[sp - 1] = f(f(s[sp - 1]) * f(s[sp])); }
				case 0x95 -> { sp--; s[sp - 1] = f(f(s[sp - 1]) / f(s[sp])); }
				case 0x96 -> { sp--; s[sp - 1] = f(Math.min(f(s[sp - 1]), f(s[sp]))); }
				case 0x97 -> { sp--; s[sp - 1] = f(Math.max(f(s[sp - 1]), f(s[sp]))); }
				case 0x98 -> { sp--; s[sp - 1] = (s[sp - 1] & 0x7FFFFFFFL) | (s[sp] & 0x80000000L); }
				// f64 arithmetic
				case 0x99 -> s[sp - 1] = s[sp - 1] & Long.MAX_VALUE;
				case 0x9A -> s[sp - 1] = s[sp - 1] ^ Long.MIN_VALUE;
				case 0x9B -> s[sp - 1] = d(Math.ceil(d(s[sp - 1])));
				case 0x9C -> s[sp - 1] = d(Math.floor(d(s[sp - 1])));
				case 0x9D -> s[sp - 1] = d(truncD(d(s[sp - 1])));
				case 0x9E -> s[sp - 1] = d(Math.rint(d(s[sp - 1])));
				case 0x9F -> s[sp - 1] = d(Math.sqrt(d(s[sp - 1])));
				case 0xA0 -> { sp--; s[sp - 1] = d(d(s[sp - 1]) + d(s[sp])); }
				case 0xA1 -> { sp--; s[sp - 1] = d(d(s[sp - 1]) - d(s[sp])); }
				case 0xA2 -> { sp--; s[sp - 1] = d(d(s[sp - 1]) * d(s[sp])); }
				case 0xA3 -> { sp--; s[sp - 1] = d(d(s[sp - 1]) / d(s[sp])); }
				case 0xA4 -> { sp--; s[sp - 1] = d(Math.min(d(s[sp - 1]), d(s[sp]))); }
				case 0xA5 -> { sp--; s[sp - 1] = d(Math.max(d(s[sp - 1]), d(s[sp]))); }
				case 0xA6 -> { sp--; s[sp - 1] = (s[sp - 1] & Long.MAX_VALUE) | (s[sp] & Long.MIN_VALUE); }
				default -> sp = rare(op, s, sp, m);
			}
		}
	}

	/** The operations exec leaves out (i64 arithmetic, conversions, 0xFC): exec must stay under HotSpot's 8000 bytes of
	 *  bytecode, past which a method is never compiled (the interpreter itself then ran interpreted, 20x slower). */
	private static int rare(int op, long[] s, int sp, byte[] m) {
		switch (op) {
			// i64 arithmetic
			case 0x79 -> s[sp - 1] = Long.numberOfLeadingZeros(s[sp - 1]);
			case 0x7A -> s[sp - 1] = Long.numberOfTrailingZeros(s[sp - 1]);
			case 0x7B -> s[sp - 1] = Long.bitCount(s[sp - 1]);
			case 0x7C -> { sp--; s[sp - 1] += s[sp]; }
			case 0x7D -> { sp--; s[sp - 1] -= s[sp]; }
			case 0x7E -> { sp--; s[sp - 1] *= s[sp]; }
			case 0x7F -> { sp--; long a = s[sp - 1], v = s[sp]; if (v == 0) throw new Trap("integer divide by zero"); if (a == Long.MIN_VALUE && v == -1) throw new Trap("integer overflow"); s[sp - 1] = a / v; }
			case 0x80 -> { sp--; long v = s[sp]; if (v == 0) throw new Trap("integer divide by zero"); s[sp - 1] = Long.divideUnsigned(s[sp - 1], v); }
			case 0x81 -> { sp--; long v = s[sp]; if (v == 0) throw new Trap("integer divide by zero"); s[sp - 1] = v == -1 ? 0 : s[sp - 1] % v; }
			case 0x82 -> { sp--; long v = s[sp]; if (v == 0) throw new Trap("integer divide by zero"); s[sp - 1] = Long.remainderUnsigned(s[sp - 1], v); }
			case 0x83 -> { sp--; s[sp - 1] &= s[sp]; }
			case 0x84 -> { sp--; s[sp - 1] |= s[sp]; }
			case 0x85 -> { sp--; s[sp - 1] ^= s[sp]; }
			case 0x86 -> { sp--; s[sp - 1] <<= (int) s[sp]; }
			case 0x87 -> { sp--; s[sp - 1] >>= (int) s[sp]; }
			case 0x88 -> { sp--; s[sp - 1] >>>= (int) s[sp]; }
			case 0x89 -> { sp--; s[sp - 1] = Long.rotateLeft(s[sp - 1], (int) s[sp]); }
			case 0x8A -> { sp--; s[sp - 1] = Long.rotateRight(s[sp - 1], (int) s[sp]); }
			// conversions
			case 0xA7 -> s[sp - 1] = i((int) s[sp - 1]);
			case 0xA8 -> s[sp - 1] = i(truncI32(f(s[sp - 1]), true, false));
			case 0xA9 -> s[sp - 1] = i(truncI32(f(s[sp - 1]), false, false));
			case 0xAA -> s[sp - 1] = i(truncI32(d(s[sp - 1]), true, false));
			case 0xAB -> s[sp - 1] = i(truncI32(d(s[sp - 1]), false, false));
			case 0xAC -> s[sp - 1] = (int) s[sp - 1];
			case 0xAD -> s[sp - 1] = s[sp - 1] & 0xFFFFFFFFL;
			case 0xAE -> s[sp - 1] = truncI64(f(s[sp - 1]), true, false);
			case 0xAF -> s[sp - 1] = truncI64(f(s[sp - 1]), false, false);
			case 0xB0 -> s[sp - 1] = truncI64(d(s[sp - 1]), true, false);
			case 0xB1 -> s[sp - 1] = truncI64(d(s[sp - 1]), false, false);
			case 0xB2 -> s[sp - 1] = f((float) (int) s[sp - 1]);
			case 0xB3 -> s[sp - 1] = f((float) (s[sp - 1] & 0xFFFFFFFFL));
			case 0xB4 -> s[sp - 1] = f((float) s[sp - 1]);
			case 0xB5 -> s[sp - 1] = f(u64ToF32(s[sp - 1]));
			case 0xB6 -> s[sp - 1] = f((float) d(s[sp - 1]));
			case 0xB7 -> s[sp - 1] = d((double) (int) s[sp - 1]);
			case 0xB8 -> s[sp - 1] = d((double) (s[sp - 1] & 0xFFFFFFFFL));
			case 0xB9 -> s[sp - 1] = d((double) s[sp - 1]);
			case 0xBA -> s[sp - 1] = d(u64ToF64(s[sp - 1]));
			case 0xBB -> s[sp - 1] = d((double) f(s[sp - 1]));
			case 0xBC -> s[sp - 1] = s[sp - 1] & 0xFFFFFFFFL; // i32.reinterpret_f32
			case 0xBD, 0xBF -> { } // i64.reinterpret_f64, f64.reinterpret_i64
			case 0xBE -> s[sp - 1] = s[sp - 1] & 0xFFFFFFFFL; // f32.reinterpret_i32
			// sign extension
			case 0xC0 -> s[sp - 1] = i((byte) s[sp - 1]);
			case 0xC1 -> s[sp - 1] = i((short) s[sp - 1]);
			case 0xC2 -> s[sp - 1] = (byte) s[sp - 1];
			case 0xC3 -> s[sp - 1] = (short) s[sp - 1];
			case 0xC4 -> s[sp - 1] = (int) s[sp - 1];
			// non-trapping conversions
			case FC -> s[sp - 1] = i(truncI32(f(s[sp - 1]), true, true));
			case FC + 1 -> s[sp - 1] = i(truncI32(f(s[sp - 1]), false, true));
			case FC + 2 -> s[sp - 1] = i(truncI32(d(s[sp - 1]), true, true));
			case FC + 3 -> s[sp - 1] = i(truncI32(d(s[sp - 1]), false, true));
			case FC + 4 -> s[sp - 1] = truncI64(f(s[sp - 1]), true, true);
			case FC + 5 -> s[sp - 1] = truncI64(f(s[sp - 1]), false, true);
			case FC + 6 -> s[sp - 1] = truncI64(d(s[sp - 1]), true, true);
			case FC + 7 -> s[sp - 1] = truncI64(d(s[sp - 1]), false, true);
			case FC + 10 -> { // memory.copy
				sp -= 3; long to = s[sp] & 0xFFFFFFFFL, from = s[sp + 1] & 0xFFFFFFFFL, len = s[sp + 2] & 0xFFFFFFFFL;
				if (to + len > m.length || from + len > m.length) throw new Trap("out of bounds memory access");
				System.arraycopy(m, (int) from, m, (int) to, (int) len);
			}
			case FC + 11 -> { // memory.fill
				sp -= 3; long to = s[sp] & 0xFFFFFFFFL, len = s[sp + 2] & 0xFFFFFFFFL;
				if (to + len > m.length) throw new Trap("out of bounds memory access");
				Arrays.fill(m, (int) to, (int) (to + len), (byte) s[sp + 1]);
			}
			default -> throw new Trap("bad operation " + op);
		}
		return sp;
	}

	private int grow(int delta) {
		int old = pages;
		if (delta < 0 || (long) pages + delta > maxPages) return -1;
		if (delta == 0) return old;
		try { mem = Arrays.copyOf(mem, (pages + delta) * 65536); }
		catch (OutOfMemoryError e) { return -1; }
		pages += delta;
		return old;
	}
}
