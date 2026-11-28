import java.io.File;
import java.io.IOException;

/**
 * What the PowerPC VM needs from the JVM beyond plain Java: the fused multiply-add of fmadd/fmsub (Math.fma), the JIT
 * (PpcJit: hidden classes) and a file's bytes. The desktop's PpcHostDesktop (found by name) has all three; without it (the
 * browser's classic player: no Math.fma in TeaVM's class library, no class loading) the multiply-add is done in software and
 * every program runs on the interpreter.
 */
class PpcHost {
	static final PpcHost IMPL = find();
	private static PpcHost find() {
		// -Dhz.portable68k=true: the browser player's parts on a JVM too (tests of the player's path)
		if (Boolean.getBoolean("hz.portable68k")) return new PpcHost();
		try { return (PpcHost) Class.forName("PpcHostDesktop").getDeclaredConstructor().newInstance(); }
		catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return new PpcHost(); }
	}

	/** a*b+c with one rounding (fmadd and its kin) */
	static double fma(double a, double b, double c) { return IMPL.doFma(a, b, c); }

	/**
	 * a*b+c from double-double arithmetic: the product's error term from Veltkamp/Dekker splitting (exact unless a*b over-
	 * or underflows), the sum's from TwoSum. Correctly rounded but for rare halfway cases (Wasm has no scalar FMA).
	 */
	double doFma(double a, double b, double c) {
		double p = a * b;
		if (Double.isInfinite(p) || Double.isNaN(p) || p == 0 || Double.isInfinite(c) || Double.isNaN(c)
			|| Math.abs(a) > 1e290 || Math.abs(b) > 1e290 || Math.abs(p) < 1e-290) return p + c; // (splitting would overflow / lose the tiny)
		final double split = 134217729.0; // 2^27+1
		double ta = split * a, ah = ta - (ta - a), al = a - ah;
		double tb = split * b, bh = tb - (tb - b), bl = b - bh;
		double pe = ((ah * bh - p) + ah * bl + al * bh) + al * bl; // a*b = p + pe exactly
		double s = p + c, bb = s - p, se = (p - (s - bb)) + (c - bb); // p+c = s + se exactly
		return s + (se + pe);
	}
	/** Whether a program's PowerPC code runs through a Jit (the setting, the program's own; PpcJit.wanted on the desktop): here
	 *  the decoded-block cache (PpcBlocks), off with -Dhzppc.blocks=false */
	boolean jitWanted(Boolean program) { return !"false".equals(System.getProperty("hzppc.blocks")); }
	/** A daemon thread that calls once() every millisecond while going() (InputSprocket's poller), not started yet; null in the browser's single thread (each read polls instead) */
	Thread poller(Runnable once, java.util.function.BooleanSupplier going, String name) { return null; }
	/** Starts a thread poller() made */
	void start(Thread t) {}
	/** The last moments of a timed wait (DrawSprocket's frame): the browser parks in the host (which shows the frame) */
	void spinWait(long remainingNanos) { Platform.get().parkNanos(remainingNanos); }
	/** The JIT for cpu (PpcJit.attach on the desktop): here the code the web export compiled ahead of time (PpcAot) with the
	 *  interpreter's decoded-block cache, or the cache alone */
	PpcCpu.Jit attachJit(M68kMemory memory, PpcCpu cpu) { return PpcAot.any() ? PpcAot.attach(memory, cpu) : PpcBlocks.attach(memory, cpu); }
	/** A file's bytes */
	byte[] read(File f) throws IOException { return Files68k.read(f); }
}
