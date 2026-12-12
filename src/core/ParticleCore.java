/**
 * What the 2D and the 3D particles share (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4, PARTICLE-3D-SPEC-ja.md §5.1): the random
 * numbers (SplitMix64 from an emitter's seed, the same bits on every machine and in the browser) and the way their settings
 * are read from a script's text (numbers, ranges "a,b", colours "r,g,b[,r,g,b]", true / false), with the same errors.
 */
final class ParticleCore {
	private ParticleCore() {}

	/** what each random number moves the state on by (SplitMix64) */
	static final long GOLDEN = 0x9E3779B97F4A7C15L;

	/** An emitter's first random state from its seed (its id when the seed is 0) */
	static long seedState(long seed) { return seed * GOLDEN + 0x2545F4914F6CDD1DL; }

	/** The random number 0 ≤ r < 1 of a state already moved on by GOLDEN */
	static double unit(long state) {
		long z = state;
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		z ^= z >>> 31;
		return (z >>> 11) * 0x1.0p-53;
	}

	/** A sequence of random numbers of its own */
	static final class Random {
		long state;
		Random(long seed) { state = seedState(seed); }
		double next() { return unit(state += GOLDEN); }
		double between(double a, double b) { return a == b ? a : a + (b - a) * next(); }
	}

	// ================================================================== settings as text

	/** least to most numbers apart by commas */
	static double[] numbers(String v, int least, int most, String name) throws xTalkException {
		String[] it = v.isEmpty() ? new String[0] : v.split(",");
		String want = least == most ? Integer.toString(least) : least + "-" + most;
		if (it.length < least || it.length > most) throw new xTalkException("{0} requires {1} numbers", name, want);
		double[] out = new double[it.length];
		try { for (int i = 0; i < it.length; i++) out[i] = Double.parseDouble(it[i].trim()); }
		catch (NumberFormatException e) { throw new xTalkException("{0} requires {1} numbers", name, want); }
		for (double d : out) if (Double.isNaN(d) || Double.isInfinite(d)) throw new xTalkException("{0} requires {1} numbers", name, Integer.toString(least));
		return out;
	}
	/** one number or two ("a,b": a range, or a start and an end) */
	static double[] range(String v, String name) throws xTalkException {
		double[] o = numbers(v, 1, 2, name);
		return o.length == 1 ? new double[]{o[0], o[0]} : o;
	}
	static boolean bool(String v, String name) throws xTalkException {
		if (v.equalsIgnoreCase("true")) return true;
		if (v.equalsIgnoreCase("false")) return false;
		throw new xTalkException("{0} requires true or false", name);
	}
	/** warmUp: 0 to MOST_WARM_UP seconds, run in steps of 1/WARM_RATE */
	static final double MOST_WARM_UP = 60;
	static final int WARM_RATE = 60;
	static double warmUp(double d) throws xTalkException {
		if (!(d >= 0 && d <= MOST_WARM_UP)) throw new xTalkException("{0} is 0 to {1} seconds", "warmUp", "60");
		return d;
	}
	/** The seconds an emitter with a cycle sends out in its first t seconds: its duration (0: all) in each cycle */
	static double sendingTime(double t, double duration, double cycle) {
		double on = duration > 0 ? Math.min(duration, cycle) : cycle;
		double k = Math.floor(t / cycle);
		return k * on + Math.min(t - k * cycle, on);
	}

	static double atLeast0(double d, String name) throws xTalkException {
		if (d < 0) throw new xTalkException("{0} cannot be below 0", name);
		return d;
	}
	/** r,g,b (one colour) or r,g,b,r,g,b (the start and the end); "to", "->", "→" or a return may come between the two */
	static int[] colors(String v) throws xTalkException {
		String t = v.replace("→", ",").replace("->", ",").replace('\n', ',').replace('\r', ',');
		// (" to " as a word, any case: no regular expressions, the web core runs this too)
		StringBuilder b = new StringBuilder();
		String lower = t.toLowerCase(java.util.Locale.ROOT);
		for (int i = 0; i < t.length(); i++) {
			if (i + 2 < t.length() && lower.startsWith("to", i) && i > 0 && Character.isWhitespace(t.charAt(i - 1)) && Character.isWhitespace(t.charAt(i + 2))) { b.append(','); i++; continue; }
			b.append(t.charAt(i));
		}
		String[] it = b.toString().split(",");
		if (it.length != 3 && it.length != 6) throw new xTalkException("color is r,g,b or r,g,b,r,g,b (start and end)");
		int[] c = new int[it.length];
		try { for (int i = 0; i < it.length; i++) c[i] = (int) Math.max(0, Math.min(255, Math.round(Double.parseDouble(it[i].trim())))); }
		catch (NumberFormatException e) { throw new xTalkException("color is r,g,b or r,g,b,r,g,b (start and end)"); }
		int a = c[0] << 16 | c[1] << 8 | c[2];
		int e = it.length == 6 ? c[3] << 16 | c[4] << 8 | c[5] : a;
		return new int[]{a, e};
	}
	static String rgb(int c) { return ((c >> 16) & 255) + "," + ((c >> 8) & 255) + "," + (c & 255); }

	/** The most values a 2D emitter's size, opacity or colour may go through in its particles' life (start, …, end) */
	static final int MOST_STOPS = 8;
	/** one number (all its life) or two to MOST_STOPS ("a,b,c": spread evenly over its life, start to end) */
	static double[] stops(String v, String name) throws xTalkException {
		double[] o = numbers(v, 1, MOST_STOPS, name);
		return o.length == 1 ? new double[]{o[0], o[0]} : o;
	}
	/** r,g,b (all its life) or two to MOST_STOPS colours spread evenly over its life; "to", "->", "→" or a return may come between them */
	static int[] colorStops(String v) throws xTalkException {
		String t = v.replace("→", ",").replace("->", ",").replace('\n', ',').replace('\r', ',');
		StringBuilder b = new StringBuilder();
		String lower = t.toLowerCase(java.util.Locale.ROOT);
		for (int i = 0; i < t.length(); i++) {
			if (i + 2 < t.length() && lower.startsWith("to", i) && i > 0 && Character.isWhitespace(t.charAt(i - 1)) && Character.isWhitespace(t.charAt(i + 2))) { b.append(','); i++; continue; }
			b.append(t.charAt(i));
		}
		String[] it = b.toString().split(",");
		if (it.length % 3 != 0 || it.length < 3 || it.length > 3 * MOST_STOPS) throw new xTalkException("color is r,g,b or 2 to 8 colours r,g,b,r,g,b,… (start to end)");
		int[] c = new int[it.length / 3];
		try {
			for (int i = 0; i < c.length; i++) {
				int r = (int) Math.max(0, Math.min(255, Math.round(Double.parseDouble(it[i * 3].trim()))));
				int g = (int) Math.max(0, Math.min(255, Math.round(Double.parseDouble(it[i * 3 + 1].trim()))));
				int bl = (int) Math.max(0, Math.min(255, Math.round(Double.parseDouble(it[i * 3 + 2].trim()))));
				c[i] = r << 16 | g << 8 | bl;
			}
		} catch (NumberFormatException e) { throw new xTalkException("color is r,g,b or 2 to 8 colours r,g,b,r,g,b,… (start to end)"); }
		return c.length == 1 ? new int[]{c[0], c[0]} : c;
	}
	/** A value f (0 start … 1 end) of the way through stops spread evenly: start, the middle ones, end */
	static double at(double start, double[] middle, double end, double f) {
		int n = middle.length + 1;
		if (n == 1) return start + (end - start) * f;
		double u = Math.max(0, Math.min(1, f)) * n;
		int i = Math.min(n - 1, (int) u);
		double a = i == 0 ? start : middle[i - 1], b = i == n - 1 ? end : middle[i];
		return a + (b - a) * (u - i);
	}
	/** A colour f of the way through colour stops spread evenly (each part as at) */
	static int colorAt(int start, int[] middle, int end, double f) {
		int n = middle.length + 1;
		if (n == 1) return mix(start, end, f);
		double u = Math.max(0, Math.min(1, f)) * n;
		int i = Math.min(n - 1, (int) u);
		return mix(i == 0 ? start : middle[i - 1], i == n - 1 ? end : middle[i], u - i);
	}
	/** a colour part from start to end, t from 0 to 1 */
	static int mix(int a, int b, double t) {
		int r = (int) Math.round((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * t);
		int g = (int) Math.round((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * t);
		int bl = (int) Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
		return r << 16 | g << 8 | bl;
	}
}
