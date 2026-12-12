/**
 * The scripts' random numbers (random(), any chunk, any card…): Math.random until a script sets the randomSeed, then a
 * java.util.Random from that seed, so a game started with the same seed and played with the same input comes out the same
 * (SPRITE-GAMELOOP-SPEC-ja.md §5.5, GODOT-INTEROP-SPEC-ja.md §5.5: the Godot runtime's HZRandom is the same generator).
 * <p>
 * the randomSeed gives the number it was last set to (0 before). Setting it again starts the same numbers again.
 */
public final class HzRandom {
	private HzRandom() {}

	private static java.util.Random seeded;
	private static String seedText = "0";

	/** A number from 0 (included) to 1 (not included) */
	public static synchronized double next() {
		return seeded == null ? Math.random() : seeded.nextDouble();
	}

	/** Whether a script has set the randomSeed (the browser's loop modules then leave random() to the interpreter) */
	public static synchronized boolean seeded() { return seeded != null; }

	/** set the randomSeed to v: a whole number (a fraction is cut off); empty: Math.random again */
	static synchronized void setSeed(String v) throws xTalkException {
		String t = v == null ? "" : v.trim();
		if (t.isEmpty()) { seeded = null; seedText = "0"; return; }
		double d;
		try { d = Double.parseDouble(t); } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "randomSeed"); }
		if (Double.isNaN(d) || Double.isInfinite(d)) throw new xTalkException("{0} requires a number", "randomSeed");
		long n = (long) d;
		seeded = new java.util.Random(n);
		seedText = Long.toString(n);
	}

	static synchronized String seedText() { return seedText; }

	/** A new stack: unseeded again */
	static synchronized void reset() { seeded = null; seedText = "0"; }
}
