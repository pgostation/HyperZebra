import java.util.Arrays;
import java.util.Random;

/**
 * The PowerPC code the web export links into the player (src/web/PpcWasmCode, PpcWasmLink) against the interpreter, in the
 * browser (ppclinkcheck.sh): thousands of PpcJitTest's random programs - every one a code section of its own whose regions
 * were translated to WebAssembly and linked into this module - run once interpreted and once compiled from the same state;
 * every register and the memory they used must come out the same. Then what leaves a region in the middle: a store that
 * rewrites the running code, a failing memory access, native routines called in place (one that writes over its caller, one
 * that fails), the scheduler's polls, a loop large enough to time.
 * <p>
 * The same class runs twice: on the desktop first (tests/PpcWasmLinkTest makes the programs this way and compiles them:
 * {@link #compiler}), then in the page (tools/wasm-core/PpcLinkCheckPage) with the code linked in. Programs, addresses and order are the same there.
 */
public class PpcLinkCheck {
	/** On the desktop: takes each program's code, to compile it; null in the browser (the code is in the module) */
	static java.util.function.Consumer<int[]> compiler;
	static final long SEED = 20261215;
	static final int PROGRAMS = 4000;
	private static PpcCpu cpu; private static M68kMemory memory; private static int code;
	private static int ranCompiled, nan; static boolean page; // (page: in the browser, where the compiled code runs)

	static void run(long seed, int programs) throws Exception {
		memory = PpcJitTest.memory = new M68kMemory(32 * 1024 * 1024, 0x10000);
		cpu = PpcJitTest.cpu = new PpcCpu(memory, (c, index) -> { c.r[3] = c.r[3] * 3 + index; });
		memory.allocate(0x1234, 16); // (the code lies elsewhere than the compile origin)
		code = PpcJitTest.code = memory.allocate(4 * PpcJitTest.CODE_WORDS, 16); PpcJitTest.buffer = memory.allocate(PpcJitTest.BUFFER + 64, 32);
		PpcJitTest.stack = memory.allocate(0x40000, 16); cpu.r[1] = PpcJitTest.stack + 0x3ff00;
		sum(); ownCodeChanges(); failingLoad(); gates(); polls(); manyEntries();
		System.out.println("PpcLinkCheck: directed checks pass");
		Random random = new SameRandom(seed);
		for (int i = 0; i < programs; i++) randomProgram(random, i);
		System.out.println("PpcLinkCheck: " + programs + " random programs, compiled code ran in " + ranCompiled + "; " + nan + " parted only in a NaN payload; " + statistics(cpu));
		if (page && (ranCompiled < programs * 3 / 4 || nan > programs / 10)) throw new AssertionError("too few compared");
	}

	private static void compile(int[] words) { if (compiler != null) compiler.accept(words); }
	/** The program at {@code at}, with its compiled code (mode 1) or without */
	private static void place(int at, int[] words, int mode) throws Exception {
		cpu.useJit(false); PpcJitTest.put(at, words);
		if (mode == 1) { cpu.useJit(true); PpcAot.placed(memory, at, 4 * words.length); }
	}
	private static String statistics(PpcCpu c) { return c.jit == null ? "no compiled code" : c.jit.statistics(); }
	private static long runs(PpcCpu c) {
		String s = statistics(c); int at = s.indexOf(" runs)");
		return at < 0 ? 0 : Long.parseLong(s.substring(s.lastIndexOf(' ', at - 1) + 1, at));
	}
	private static void ran(PpcCpu c, long before, String what) { if (page && runs(c) <= before) throw new AssertionError(what + ": the compiled code did not run (" + statistics(c) + ")"); }

	// ------------------------------------------------------------------ directed checks

	/** A loop that calls a leaf, at two places (the code is relocated) */
	private static void sum() throws Exception {
		int[] w = {PpcJitTest.li(3, 0), PpcJitTest.li(4, 1000), PpcJitTest.mtspr(9, 4), PpcJitTest.mfspr(0, 8),
			PpcJitTest.mfspr(5, 9), PpcJitTest.b(20, 1), PpcJitTest.bc(16, 0, -8, 0), PpcJitTest.mtspr(8, 0), PpcJitTest.BLR, PpcJitTest.ori(0, 0, 0),
			PpcJitTest.x(3, 3, 5, 266, 0), PpcJitTest.BLR};
		compile(w);
		int other = memory.allocate(4 * w.length + 64, 16);
		for (int at : new int[]{code, other}) { place(at, w, 1); PpcJitTest.runAt(at); PpcJitTest.eq("sum", 500500, cpu.r[3]); ran(cpu, 0, "sum"); }
	}

	/** A store into the running code rewrites its next instruction */
	private static void ownCodeChanges() throws Exception {
		int[] v = {PpcJitTest.lis(5, 0x3860), PpcJitTest.ori(5, 5, 0x0003), PpcJitTest.li(3, 1), PpcJitTest.d(36, 5, 4, 16), PpcJitTest.li(3, 1), PpcJitTest.BLR};
		compile(v); place(code, v, 1); cpu.r[4] = code;
		PpcJitTest.runAt(code); PpcJitTest.eq("the next instruction rewritten", 3, cpu.r[3]); ran(cpu, 0, "rewritten");
	}

	/** A load that fails: what is before it is done, it is not */
	private static void failingLoad() throws Exception {
		int bad = memory.size() - 2;
		int[] w = {PpcJitTest.li(3, 11), PpcJitTest.li(4, 12), PpcJitTest.lis(5, bad >>> 16), PpcJitTest.ori(5, 5, bad & 0xffff), PpcJitTest.d(14, 6, 6, 1), PpcJitTest.d(32, 7, 5, 0), PpcJitTest.li(3, 99), PpcJitTest.BLR};
		compile(w);
		int[] pc = new int[2]; int[][] regs = new int[2][]; String[] message = new String[2];
		for (int mode = 0; mode < 2; mode++) {
			place(code, w, mode); cpu.r[6] = 100; cpu.r[7] = -5;
			try { PpcJitTest.runAt(code); throw new AssertionError("no fault"); } catch (M68kCpuException e) { pc[mode] = cpu.pc; regs[mode] = cpu.r.clone(); message[mode] = e.getMessage(); }
			if (mode == 1) ran(cpu, 0, "a failing load");
		}
		PpcJitTest.eq("fault pc", pc[0], pc[1]); PpcJitTest.eq("r6", 101, regs[1][6]); PpcJitTest.eq("r7", -5, regs[1][7]);
		for (int i = 0; i < 32; i++) PpcJitTest.eq("r" + i + " at the fault", regs[0][i], regs[1][i]);
		if (!message[0].equals(message[1])) throw new AssertionError(message[0] + " / " + message[1]);
	}

	/** Native routines called in place: the registers they see and change, one that writes over its caller, one that fails */
	private static void gates() throws Exception {
		int gate = code + 4 * 32; int[] calls = new int[1], kind = new int[1];
		PpcCpu g = new PpcCpu(memory, (c, index) -> {
			calls[0]++; c.r[3] = c.r[3] * 3 + index; c.r[7] = c.r[6];
			if (kind[0] == 1 && calls[0] == 3) memory.writeLong(code + 4 * 9, PpcJitTest.li(6, 77));
			if (kind[0] == 2 && calls[0] == 3) throw new M68kCpuException(c.pc, "the routine failed");
			if (kind[0] == 3 && calls[0] == 3) throw new IllegalStateException("the routine broke");
		});
		int[] w = {PpcJitTest.mfspr(20, 8), PpcJitTest.li(3, 1), PpcJitTest.li(5, 4), PpcJitTest.li(6, 0),
			PpcJitTest.lis(12, gate >>> 16), PpcJitTest.ori(12, 12, gate & 0xffff), PpcJitTest.mtspr(9, 12), 0x4e800421,
			PpcJitTest.d(14, 3, 3, 1), PpcJitTest.d(14, 6, 6, 1), PpcJitTest.d(14, 5, 5, -1), PpcJitTest.d(11, 0, 5, 0), PpcJitTest.bc(4, 2, -32, 0),
			PpcJitTest.mtspr(8, 20), PpcJitTest.BLR};
		compile(w);
		String[] names = {"gate calls", "a gate writing over its caller", "a gate that fails", "a gate that breaks"};
		for (kind[0] = 0; kind[0] < 4; kind[0]++) {
			int[][] regs = new int[2][]; long[] counts = new long[2]; int[] pc = new int[2]; String[] message = new String[2];
			for (int mode = 0; mode < 2; mode++) {
				cpu.useJit(false); g.useJit(false); PpcJitTest.put(code, w); memory.writeLong(gate, 0x04000000 | 7); calls[0] = 0;
				if (mode == 1) { g.useJit(true); PpcAot.placed(memory, code, 4 * w.length); }
				g.r[1] = PpcJitTest.stack + 0x3ff00; g.r[12] = g.r[20] = 0;
				long before = g.instructions; g.lr = PpcCpu.RETURN_SENTINEL; g.pc = code;
				try { g.run(); } catch (M68kException | RuntimeException e) { message[mode] = e.toString(); }
				counts[mode] = g.instructions - before; regs[mode] = g.r.clone(); pc[mode] = g.pc;
				if (mode == 1 && kind[0] < 2) ran(g, 0, names[kind[0]]); // (a run that ends with an exception is not counted)
			}
			String what = names[kind[0]];
			if (kind[0] >= 2 && message[0] == null || !String.valueOf(message[0]).equals(String.valueOf(message[1]))) throw new AssertionError(what + ": " + message[0] + " / " + message[1]);
			for (int i = 0; i < 32; i++) PpcJitTest.eq(what + ": r" + i, regs[0][i], regs[1][i]);
			PpcJitTest.eq(what + ": pc", pc[0], pc[1]);
			if (kind[0] < 2) PpcJitTest.eq(what + ": instructions", counts[0], counts[1]);
		}
		g.useJit(false);
	}

	/** A long loop still lets the scheduler poll every 4096 instructions */
	private static void polls() throws Exception {
		int[] w = {PpcJitTest.lis(3, 2), PpcJitTest.mtspr(9, 3), PpcJitTest.li(4, 0), PpcJitTest.d(14, 4, 4, 1), PpcJitTest.bc(16, 0, -4, 0), PpcJitTest.BLR};
		compile(w); place(code, w, 1);
		int[] polls = new int[1]; cpu.setScheduler(c -> polls[0]++);
		long before = cpu.instructions; PpcJitTest.runAt(code); long ran = cpu.instructions - before;
		cpu.setScheduler(null);
		PpcJitTest.eq("loop count", 0x20000, cpu.r[4]); ran(cpu, 0, "polls");
		if (ran < 0x40000 || polls[0] < ran / 4096 - 1) throw new AssertionError("ran " + ran + " instructions with " + polls[0] + " polls");
	}

	/** Two loops, one in the other, with calls in both: the region is entered after every call, inside the loops */
	private static void manyEntries() throws Exception {
		int leaf = 20;
		int[] w = {PpcJitTest.mfspr(20, 8), PpcJitTest.li(3, 0), PpcJitTest.li(5, 7),
			PpcJitTest.li(6, 5), PpcJitTest.b(4 * (leaf - 4), 1), // outer (3): r6 = 5; leaf
			PpcJitTest.d(14, 3, 3, 1), PpcJitTest.b(4 * (leaf - 6), 1), // inner (5): r3++; leaf
			PpcJitTest.d(11, 1 << 2, 3, 40), PpcJitTest.bc(12, 4, 8, 0), PpcJitTest.b(4 * (leaf - 9), 1), // r3 < 40 ? past the leaf
			PpcJitTest.d(14, 6, 6, -1), PpcJitTest.d(11, 0, 6, 0), PpcJitTest.bc(4, 2, -4 * 7, 0), // --r6 != 0 → inner
			PpcJitTest.b(4 * (leaf - 13), 1),
			PpcJitTest.d(14, 5, 5, -1), PpcJitTest.d(11, 0, 5, 0), PpcJitTest.bc(4, 2, -4 * 13, 0), // --r5 != 0 → outer
			PpcJitTest.mtspr(8, 20), PpcJitTest.BLR, PpcJitTest.ori(0, 0, 0),
			PpcJitTest.d(14, 3, 3, 2), PpcJitTest.BLR};
		compile(w);
		int[] got = new int[2]; long[] counts = new long[2];
		for (int mode = 0; mode < 2; mode++) {
			place(code, w, mode); long before = cpu.instructions; PpcJitTest.runAt(code); got[mode] = cpu.r[3]; counts[mode] = cpu.instructions - before;
			if (mode == 1) ran(cpu, 0, "loops in loops");
		}
		PpcJitTest.eq("loops in loops", got[0], got[1]); PpcJitTest.eq("loops in loops: instructions", counts[0], counts[1]);
	}

	// ------------------------------------------------------------------ random programs

	/** The same numbers on the desktop and in the page (java.util.Random's are TeaVM's own there): xorshift64* */
	private static final class SameRandom extends Random {
		private static final long serialVersionUID = 1L;
		private long state;
		SameRandom(long seed) { super(0); state = seed * 0x9E3779B97F4A7C15L | 1; }
		@Override public long nextLong() { state ^= state >>> 12; state ^= state << 25; state ^= state >>> 27; return state * 0x2545F4914F6CDD1DL; }
		@Override protected int next(int bits) { return (int) (nextLong() >>> 64 - bits); }
		@Override public int nextInt() { return (int) (nextLong() >>> 32); }
		@Override public int nextInt(int bound) { return (int) ((nextLong() >>> 33) % bound); }
		@Override public boolean nextBoolean() { return nextLong() < 0; }
		@Override public double nextDouble() { return (nextLong() >>> 11) * 0x1.0p-53; }
		@Override public void nextBytes(byte[] b) { for (int i = 0; i < b.length; i++) b[i] = (byte) (nextLong() >>> 40); }
	}

	private static void randomProgram(Random r, int index) throws Exception {
		PpcJitTest.Program p = PpcJitTest.generate(r); if (p == null) return;
		int[] words = p.words;
		compile(words);
		byte[][] after = new byte[2][]; String[] failed = new String[2];
		int[][] gpr = new int[2][], special = new int[2][]; long[][] fpr = new long[2][];
		for (int mode = 0; mode < 2; mode++) {
			cpu.useJit(false); PpcJitTest.load(p);
			if (mode == 1) { cpu.useJit(true); PpcAot.placed(memory, code, 4 * words.length); }
			try { PpcJitTest.runAt(code); } catch (Throwable t) { failed[mode] = String.valueOf(t); }
			if (mode == 1 && runs(cpu) > 0) ranCompiled++;
			gpr[mode] = cpu.r.clone(); fpr[mode] = cpu.f.clone(); special[mode] = new int[]{cpu.cr, cpu.xer, cpu.fpscr, cpu.ctr, cpu.lr, cpu.pc, cpu.reservation ? 1 : 0};
			after[mode] = memory.readBytes(PpcJitTest.buffer, PpcJitTest.BUFFER + 64);
		}
		// (arithmetic on two NaNs gives either one's payload; which one is the engine's choice, for the interpreter too)
		boolean otherNaN = false;
		StringBuilder different = new StringBuilder();
		if (!String.valueOf(failed[0]).equals(String.valueOf(failed[1]))) different.append(" end: ").append(failed[0]).append(" / ").append(failed[1]);
		for (int i = 0; i < 32; i++) {
			if (gpr[0][i] != gpr[1][i]) different.append(" r").append(i).append(" ").append(Integer.toHexString(gpr[0][i])).append("/").append(Integer.toHexString(gpr[1][i]));
			long a = fpr[0][i], b = fpr[1][i];
			if (a == b) continue;
			if (Double.isNaN(Double.longBitsToDouble(a)) && Double.isNaN(Double.longBitsToDouble(b))) otherNaN = true;
			else different.append(" f").append(i).append(" ").append(Long.toHexString(a)).append("/").append(Long.toHexString(b));
		}
		String[] names = {"cr", "xer", "fpscr", "ctr", "lr", "pc", "reservation"};
		for (int i = 0; i < names.length; i++) if (special[0][i] != special[1][i]) different.append(" ").append(names[i]).append(" ").append(Integer.toHexString(special[0][i])).append("/").append(Integer.toHexString(special[1][i]));
		if (!Arrays.equals(after[0], after[1])) { int i = 0; while (after[0][i] == after[1][i]) i++; different.append(" memory at buffer+").append(i); }
		if (otherNaN) { nan++; return; } // (the payload may have gone on into memory, the FPSCR (mtfsf) and from there anywhere)
		if (different.length() == 0) return;
		StringBuilder l = new StringBuilder("random program ").append(index).append(" (interpreter/compiled):").append(different).append("\n");
		for (int i = 0; i < words.length; i++) l.append("  ").append(Integer.toHexString(code + 4 * i)).append(": ").append(Integer.toHexString(words[i])).append("\n");
		throw new AssertionError(l.toString());
	}

	// ------------------------------------------------------------------ speed

	/** A loop of the instructions programs are full of (a checksum over a buffer, with a compare and a floating-point sum) */
	static final int[] BUSY = {PpcJitTest.lis(3, 0x0010), PpcJitTest.mtspr(9, 3), PpcJitTest.li(4, 0), PpcJitTest.li(5, 0), // ctr = 1048576
		PpcJitTest.m(21, 5, 6, 2, 22, 29, 0), PpcJitTest.x(7, 31, 6, 23, 0), // loop: r6 = r5 * 4 & 1020; r7 = buffer[r6]
		PpcJitTest.x(4, 4, 7, 266, 0), PpcJitTest.m(21, 4, 4, 3, 0, 31, 0), PpcJitTest.d(14, 5, 5, 1), // r4 = rotl(r4 + r7, 3); r5++
		PpcJitTest.d(11, 0, 4, 0), PpcJitTest.bc(12, 1, 8, 0), PpcJitTest.d(26, 4, 4, 0x55), // if (!(r4 > 0)) r4 ^= 0x55
		PpcJitTest.d(36, 4, 31, 1024), PpcJitTest.fa(63, 1, 1, 2, 0, 21, 0), PpcJitTest.bc(16, 0, -40, 0), PpcJitTest.BLR};
	static void speed() throws Exception {
		for (int mode = 0; mode < 2; mode++) {
			place(code, BUSY, mode); cpu.r[31] = PpcJitTest.buffer; cpu.f[2] = Double.doubleToRawLongBits(1.5);
			double best = 0;
			for (int i = 0; i < 12; i++) {
				long before = cpu.instructions, t = System.nanoTime(); PpcJitTest.runAt(code); t = System.nanoTime() - t;
				best = Math.max(best, (cpu.instructions - before) * 1000.0 / t);
			}
			System.out.println("PpcLinkCheck: " + (mode == 0 ? "interpreted " : "compiled ") + Math.round(best) + " MIPS");
		}
	}
	/** (on the desktop, after run: the code speed() runs) */
	static void compileSpeed() { compile(BUSY); }
}
