import java.util.ArrayList;
import java.util.IdentityHashMap;

/**
 * The cells of an array a compiled loop works on (TalkWasmLoops): kept as numbers in the variable, and in the loop modules'
 * shared memory (TalkWasm.store) while loops use them. Both kinds have it: arrays of pixels (TalkPixels.Grid) and arrays of
 * numbers (TalkNumbers.Grid). The memory holds them from {@link #base}; what the interpreter changed since they went there
 * (java…) is put there before the next loop, what loops wrote there (wasm…) comes back only when the interpreter reads it.
 */
abstract class TalkCells {
	int base = -1, javaFirst = Integer.MAX_VALUE, javaLast = -1, wasmFirst = Integer.MAX_VALUE, wasmLast = -1;
	abstract int length();
	/** Bytes in the memory (a multiple of 16) */
	abstract long bytes();
	/** Entries of the undo log one write of a cell takes (one per 32-bit word it changes) */
	abstract int logWords();
	/** All the cells to base */
	abstract void putAll(TalkWasm.Store store);
	/** cells first..last (what the interpreter changed) to their place */
	abstract void putChanged(TalkWasm.Store store, int first, int last);
	/** What compiled loops wrote comes back (before anything here reads or changes the cells) */
	abstract void pull();
	/** Whether a compiled loop may work on the cells */
	abstract boolean plain();
	/** The interpreter changes cell i (call pull() first): it goes to the memory before the next loop */
	final void changed(int i) { if (base >= 0) { if (i < javaFirst) javaFirst = i; if (i > javaLast) javaLast = i; } }
}

/**
 * Arrays of numbers kept as numbers while compiled loops work on them: a 1-D array (x[i], a particle's coordinate) or an
 * array of rows of one length (u[y][x], a grid, a matrix). The text of every element stays what the interpreter stored:
 *
 * - A cell is a number only when its text is the one the interpreter writes for that number into an element (an element
 *   holds the text the numberFormat gave: 1/3 is "0.333333", -0.5 is "-.5", 3*1.0 is "3"): {@link #text(double)} of it.
 *   Anything else ("3.0", " 5", "1e3", a word, a collection) keeps its text and the array is no grid for loops (an override).
 * - The string object itself is kept ({@code cache}): an element reads as the very string that was put there. That matters
 *   for literals: the script's unquoted 7 is the interned token, which the numberFormat formats later, a computed "7" not.
 *   tags say which cells hold such a literal object (2 + its number in {@link #literals}); compiled loops copy them, and
 *   write 1 for a computed value (its text made again from the number when read) or 2 + the literal they put there.
 *
 * Memory layout: f64 cells (row by row) then i32 tags, little-endian.
 */
final class TalkNumbers {
	private TalkNumbers() {}

	/** |whole number| at most this (the interpreter's integer texts, isRealNumber false), else no cell */
	static final double WHOLE = 2147483647d;
	/** |number with a fraction| below this: the 6th decimal is exact in a double's product with 1e6 (2^40 / 1e6) */
	static final double FRACTION = 1099511.0;

	static final class Grid extends TalkCells {
		final int w, h;
		final double[] cells;
		/** the text of each cell when known (the very object stored), else null: text(cells[i]) */
		final String[] cache;
		/** 0 a computed text, 2+k literal k's object, -1 an override (cache has its text, cells[i] means nothing) */
		final int[] tags;
		int overrides;
		/** a row stopped being a row of this grid (it grew, or holds a collection) */
		boolean broken;
		Grid(int w, int h, double[] cells, String[] cache, int[] tags) {
			this.w = w; this.h = h; this.cells = cells; this.cache = cache; this.tags = tags;
			for (int t : tags) if (t < 0) overrides++;
		}
		int length() { return cells.length; }
		long bytes() { return ((long) cells.length * 12 + 15) & ~15L; }
		int logWords() { return 3; }
		boolean plain() { return !broken && overrides == 0; }
		int tagBase() { return base + cells.length * 8; }

		void putAll(TalkWasm.Store store) { putChanged(store, 0, cells.length - 1); }
		void putChanged(TalkWasm.Store store, int first, int last) {
			int n = last - first + 1;
			int[] words = new int[n * 2];
			for (int i = 0; i < n; i++) {
				long b = Double.doubleToRawLongBits(cells[first + i]);
				words[2 * i] = (int) b; words[2 * i + 1] = (int) (b >>> 32);
			}
			store.put(words, 0, words.length, base + first * 8);
			int[] t = new int[n];
			for (int i = 0; i < n; i++) t[i] = Math.max(0, tags[first + i]);
			store.put(t, 0, n, tagBase() + first * 4);
		}
		void pull() {
			if (wasmLast < wasmFirst) return;
			int first = wasmFirst, n = wasmLast - wasmFirst + 1;
			wasmFirst = Integer.MAX_VALUE; wasmLast = -1;
			int[] words = new int[n * 2], t = new int[n];
			TalkWasm.store.get(words, 0, words.length, base + first * 8);
			TalkWasm.store.get(t, 0, n, tagBase() + first * 4);
			boolean computed = false;
			for (int i = 0; i < n; i++) {
				int k = first + i;
				cells[k] = Double.longBitsToDouble((long) words[2 * i + 1] << 32 | words[2 * i] & 0xffffffffL);
				if (t[i] == 1) { cache[k] = null; tags[k] = 0; t[i] = 0; computed = true; }
				else if (t[i] >= 2) { cache[k] = literal(t[i] - 2); tags[k] = t[i]; }
			}
			if (computed) TalkWasm.store.put(t, 0, n, tagBase() + first * 4); // written computed = 0 again: the cache holds no text
		}

		String cell(int i) {
			if (wasmLast >= i && wasmFirst <= i) pull();
			String s = cache[i];
			if (s == null) cache[i] = s = text(cells[i]);
			return s;
		}
		void set(int i, String value) {
			pull();
			changed(i);
			double d = number(value);
			boolean was = tags[i] < 0;
			if (d == d) {
				cells[i] = d; cache[i] = value; tags[i] = literalTag(value);
				if (was) overrides--;
			} else {
				cache[i] = value; tags[i] = -1;
				if (!was) overrides++;
			}
		}
		/** Cell i as a computed number (its text is text(cells[i]), no literal's object): what compiled code reads without its
		 *  text (TalkJit); NaN when it holds a literal or an override */
		double computed(int i) {
			if (wasmLast >= i && wasmFirst <= i) pull();
			return tags[i] == 0 ? cells[i] : Double.NaN;
		}
		/** set(i, text(d)) for a computed number d whose element text is text(d) (d is number(text(d))), without the text */
		void setComputed(int i, double d) {
			pull();
			changed(i);
			if (tags[i] < 0) overrides--;
			cells[i] = d; cache[i] = null; tags[i] = 0;
		}
		/** Row y's texts */
		ArrayList<String> row(int y) {
			pull();
			ArrayList<String> out = new ArrayList<>(w);
			for (int x = 0; x < w; x++) out.add(cell(y * w + x));
			return out;
		}
		Grid copy() { pull(); return new Grid(w, h, cells.clone(), cache.clone(), tags.clone()); }
	}

	// ---- the text of a number in an element: what applyNumberFormat with the default numberFormat makes of it ----

	/** The text the interpreter gives a computed number under the default numberFormat (an element's text) */
	static String text(double d) {
		if (d == Math.rint(d) && Math.abs(d) < 1e15 && !(d == 0 && 1 / d < 0)) return Long.toString((long) d);
		if (Math.abs(d) < FRACTION && d == d) { // the 6 decimals, rounded as HzNumbers.format: the exact value, ties to even
			long u = round6(d);
			boolean minus = d < 0 || d == 0 && 1 / d < 0;
			u = Math.abs(u);
			long whole = u / 1000000, frac = u % 1000000;
			if (frac == 0) return (minus ? "-" : "") + whole; // 2.9999999 -> "3", -1e-7 -> "-0" (the JDK keeps the sign)
			StringBuilder s = new StringBuilder(16);
			if (minus) s.append('-');
			if (whole != 0 || !minus) s.append(whole); // below 1 the minus sign takes the zero: "-.5"
			s.append('.');
			String digits = Long.toString(frac + 1000000).substring(1);
			int end = digits.length();
			while (digits.charAt(end - 1) == '0') end--;
			return s.append(digits, 0, end).toString();
		}
		return TTalk.negativeSignTakesZero(Platform.get().formatNumber(TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE, d), TTalk.DEFAULT_NUMBER_FORMAT);
	}

	/** The number an element holds when the interpreter puts computed number d into it under the default numberFormat:
	 *  number(text(d)), without the text; NaN when it would hold no number cell (text stays) */
	static double element(double d) {
		if (d == Math.rint(d)) return Math.abs(d) <= WHOLE ? d : Double.NaN;
		if (!(Math.abs(d) < FRACTION)) return Double.NaN;
		long u = round6(d);
		if (u % 1000000 == 0) { // 2.9999999 -> "3", -1e-7 -> "-0"
			double whole = u / 1000000;
			return whole == 0 && (d < 0) ? -0.0 : whole;
		}
		return u / 1e6;
	}

	/** d * 10^6 rounded to a whole number as the exact product rounds (ties to even), |d| < FRACTION: the double product
	 *  rounds the same way unless its fraction is exactly .5, and then its rounding error decides (TalkWasmLoops.elementNumber) */
	static long round6(double d) {
		double p = d * 1e6, lo = Math.floor(p);
		if (p - lo != 0.5) return (long) Math.rint(p);
		double hi = d * 134217729; hi = hi - (hi - d);
		double err = (hi * 1e6 - p) + (d - hi) * 1e6;
		return (long) (err > 0 || err == 0 && Math.floor(lo * 0.5) * 2 != lo ? lo + 1 : lo);
	}

	/** The number whose element text s is (text(d) is s), within the cells' ranges; NaN when s is no such text */
	static double number(String s) {
		if (s == null) return Double.NaN;
		int n = s.length();
		if (n == 0 || n > 24) return Double.NaN;
		for (int i = 0; i < n; i++) { char c = s.charAt(i); if ((c < '0' || c > '9') && c != '-' && c != '.') return Double.NaN; }
		double d;
		try { d = TTalk.parseNumber(s); } catch (NumberFormatException e) { return Double.NaN; }
		if (!Double.isFinite(d)) return Double.NaN;
		if (d == Math.rint(d) ? Math.abs(d) > WHOLE : Math.abs(d) >= 1e15) return Double.NaN;
		return text(d).equals(s) ? d : Double.NaN;
	}

	// ---- literal objects: the script's tokens whose identity the interpreter keeps (numberFormat formats them later) ----
	private static final ArrayList<String> literalList = new ArrayList<>();
	private static final IdentityHashMap<String, Integer> literalIds = new IdentityHashMap<>();

	/** The string is the script's token (interned, or a quoted number literal): its identity is part of the value */
	static boolean literalObject(String s) {
		return TTalk.isQuotedNumberLiteral(s) || new String(s).intern() == s; // new String: asking never pools s itself
	}
	/** 2 + the literal's number when s is a literal object, else 0 (a computed text) */
	static synchronized int literalTag(String s) {
		if (!literalObject(s)) return 0;
		Integer id = literalIds.get(s);
		if (id == null) {
			if (literalList.size() >= 1 << 20) return 0; // (never: literals are tokens of scripts)
			id = literalList.size();
			literalList.add(s);
			literalIds.put(s, id);
		}
		return 2 + id;
	}
	static synchronized String literal(int id) { return literalList.get(id); }

	// ---- decoded arrays by their text (an array passed to a handler, put into another variable): no reading again ----
	private static final int CACHE = 4;
	private static final String[] cachedText = new String[CACHE];
	private static final Grid[] cachedGrid = new Grid[CACHE];
	private static final boolean[] cachedVector = new boolean[CACHE];
	private static final long[] cachedUse = new long[CACHE];
	private static long uses;

	/** text is the array text of this grid (a 1-D array when vector); the grid is kept as it is (a copy) */
	static synchronized void remember(String text, Grid g, boolean vector) {
		if (text == null || !g.plain() || (long) g.cells.length > 5_000_000L) return;
		int slot = 0;
		for (int k = 0; k < CACHE; k++) {
			if (cachedText[k] == text) { slot = k; break; }
			if (cachedUse[k] < cachedUse[slot]) slot = k;
		}
		cachedText[slot] = text; cachedGrid[slot] = g.copy(); cachedVector[slot] = vector; cachedUse[slot] = ++uses;
	}
	/** {grid copy, vector?} of remembered array text, or null */
	static synchronized Object[] lookup(String text) {
		if (text == null) return null;
		for (int k = 0; k < CACHE; k++) {
			String t = cachedText[k];
			if (t != null && (t == text || t.length() == text.length() && t.equals(text))) {
				cachedUse[k] = ++uses;
				return new Object[]{cachedGrid[k].copy(), cachedVector[k]};
			}
		}
		return null;
	}
}
