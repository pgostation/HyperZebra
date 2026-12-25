import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;

/**
 * The words of tweens (TWEEN-SPEC-ja.md §3), read here and run by {@link Tweens}:
 * <pre>
 * tween the property of object [from value] to|by value in time seconds|ticks|milliseconds [options]
 * tween name from value to|by value in time … [options]
 * options, in any order: with easing curve, after time unit, looping [n times], back and forth, as name
 * stop tween name | stop tweens [of object]  [at end]
 * </pre>
 * The "in" of the time is looked for from the end: the one with a unit of time after its value, before the options. The words
 * in quotes and in parentheses are not looked at, so an object's name or an expression may have any of them.
 */
final class TweenWords {
	private TweenWords() {}

	/** (the texts as literals where they are thrown: the translations are collected from there, tools/i18n) */
	private static xTalkException usage(boolean property) {
		return property ? new xTalkException("Use tween the <property> of <object> to <value> in <time> seconds")
			: new xTalkException("Use tween <name> from <value> to <value> in <time> seconds");
	}
	private static xTalkException noUnit() { return new xTalkException("tween needs a unit for its time: in 0.5 seconds, in 30 ticks"); }
	/** The words of a time's unit; those an option starts with (the script checker) */
	static final String[] UNITS = {"seconds", "second", "secs", "sec", "ticks", "tick", "milliseconds", "millisecond", "millisecs", "millisec", "ms"};
	static final Set<String> OPTIONS = Set.of("with", "after", "looping", "back", "as");

	/** The statement's words, their types and where it runs */
	record Words(ArrayList<String> list, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) {
		int size() { return list.size(); }
		/** The word at k, lower case; "" for a quoted one, a number, or past the end */
		String at(int k) { return k < 0 || k >= list.size() || types[k] == TTalk.wordType.STRING ? "" : list.get(k).toLowerCase(Locale.ROOT); }
		String value(int from, int to) throws xTalkException {
			return TTalk.Evalution(new ArrayList<>(list), types.clone(), from, to, mem, object, target);
		}
		/** The parentheses and brackets open before each word (a word inside them is an expression's, not the statement's) */
		int[] depths() {
			int[] d = new int[list.size()];
			int n = 0;
			for (int k = 0; k < d.length; k++) {
				TTalk.wordType t = types[k];
				if (t == TTalk.wordType.RBRACKET || t == TTalk.wordType.RFUNC || t == TTalk.wordType.RCOLLECTION || t == TTalk.wordType.RDICTIONARY) n--;
				d[k] = n;
				if (t == TTalk.wordType.LBRACKET || t == TTalk.wordType.LFUNC || t == TTalk.wordType.LCOLLECTION || t == TTalk.wordType.LDICTIONARY) n++;
			}
			return d;
		}
		/** A value with commas of its own (320,200 or x + 1, y): its items worked out one by one */
		String list(int from, int to, int[] depth) throws xTalkException { return list(from, to, depth, usage(true)); }
		String list(int from, int to, int[] depth, xTalkException wrong) throws xTalkException {
			StringBuilder b = new StringBuilder();
			int start = from;
			for (int k = from; k <= to + 1; k++) {
				if (k <= to && !(types[k] == TTalk.wordType.COMMA && depth[k] == 0)) continue;
				if (start > k - 1) throw wrong;
				if (start > from) b.append(',');
				b.append(value(start, k - 1).trim());
				start = k + 1;
			}
			return b.toString();
		}
	}

	private static final Set<String> SECONDS = Set.of("seconds", "second", "secs", "sec"), TICKS = Set.of("ticks", "tick"),
		MILLISECONDS = Set.of("milliseconds", "millisecond", "millisecs", "millisec", "ms");
	/** Seconds in one of the unit, or 0 when the word is none */
	static double unit(String w) { return SECONDS.contains(w) ? 1 : TICKS.contains(w) ? 1 / 60.0 : MILLISECONDS.contains(w) ? 0.001 : 0; }

	/** An option starts at k */
	private static boolean option(Words w, int[] depth, int k) {
		if (depth[k] != 0) return false;
		switch (w.at(k)) {
			case "with": return w.at(k + 1).equals("easing");
			case "back": return w.at(k + 1).equals("and") && w.at(k + 2).equals("forth");
			case "after": case "looping": case "as": return true;
			default: return false;
		}
	}
	private static int nextOption(Words w, int[] depth, int from) {
		int k = from;
		while (k < w.size() && !option(w, depth, k)) k++;
		return k;
	}

	static void tween(ArrayList<String> list, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) throws xTalkException {
		Words w = new Words(list, types, mem, object, target);
		int[] depth = w.depths();
		int n = w.size();
		boolean property = w.at(1).equals("the");
		if (n < 2) throw usage(true);
		// the time: the last "in" whose value ends with a unit before the options
		int in = -1, options = n;
		for (int k = n - 2; k > 1 && in < 0; k--) {
			if (depth[k] != 0 || !w.at(k).equals("in")) continue;
			int o = nextOption(w, depth, k + 1);
			if (o - 1 > k + 1 && unit(w.at(o - 1)) > 0) { in = k; options = o; }
		}
		if (in < 0) throw hasWord(w, depth, "in") ? noUnit() : usage(property);
		// the words before it: from, to or by
		int first = property ? 4 : 2, from = -1, to = -1;
		for (int k = first; k < in; k++) {
			if (depth[k] != 0) continue;
			String s = w.at(k);
			if (s.equals("from") && from < 0 && to < 0) from = k;
			else if (to < 0 && (s.equals("by") || s.equals("to") && !TTalk.chunkRangeTo(list, types, k))) to = k;
		}
		int head = from >= 0 ? from : to;
		if (to < 0 || to + 1 >= in || from >= 0 && from + 1 >= to || !property && from < 0) throw usage(property);
		boolean by = w.at(to).equals("by");

		double seconds = number(w, in + 1, options - 2, "in") * unit(w.at(options - 1));
		double delay = 0;
		int loops = 1;
		boolean back = false;
		Easing easing = Easing.EASE;
		String name = "";
		for (int k = options; k < n; ) {
			int end = nextOption(w, depth, k + 1), last = end - 1;
			switch (w.at(k)) {
				case "with": {
					if (last < k + 2) throw usage(property);
					String curve = w.value(k + 2, last);
					easing = Easing.named(curve);
					if (easing == null) throw new xTalkException("No such easing: {0}. Use one of: {1}", curve, Easing.words());
					break;
				}
				case "after": {
					double u = unit(w.at(last));
					if (u == 0 || last < k + 2) throw noUnit();
					delay = number(w, k + 1, last - 1, "after") * u;
					break;
				}
				case "looping": {
					if (last == k) { loops = 0; break; }
					if (!w.at(last).equals("times") && !w.at(last).equals("time") || last < k + 2) throw usage(property);
					loops = (int) Math.min(1_000_000_000, Math.round(number(w, k + 1, last - 1, "looping")));
					if (loops < 1) throw new xTalkException("{0} must be above 0", "looping");
					break;
				}
				case "back":
					if (last != k + 2) throw usage(property);
					back = true;
					break;
				case "as":
					if (last < k + 1 || !property) throw usage(property);
					name = w.value(k + 1, last).trim();
					break;
				default: throw usage(property); // (a word after the time that is no option)
			}
			k = end;
		}
		Tweens.Timing time = new Tweens.Timing(Math.max(0, seconds), Math.max(0, delay), loops, back, easing);
		String start = from < 0 ? null : w.list(from + 1, to - 1, depth), goal = w.list(to + 1, in - 1, depth);
		if (!property) {
			name = w.value(1, head - 1).trim();
			if (name.isEmpty()) throw usage(property);
			Tweens.startValue(name, start, goal, by, time, object);
			return;
		}
		if (!w.at(3).equals("of") || head < 5) throw usage(property);
		OObject o = objectAt(w, 4, head - 1);
		if (o == null) throw new xTalkException("Cannot identify the object to change with {0}", "tween");
		String p = list.get(2);
		Tweens.start(TUtil.backgroundPartOfView(o, p), p, name, start, goal, by, time, object, target, mem);
	}

	private static boolean hasWord(Words w, int[] depth, String word) {
		for (int k = 2; k < w.size(); k++) if (depth[k] == 0 && w.at(k).equals(word)) return true;
		return false;
	}
	private static double number(Words w, int from, int to, String what) throws xTalkException {
		if (to < from) throw usage(true);
		String v = w.value(from, to).trim();
		try {
			double d = Double.parseDouble(v);
			if (Double.isFinite(d)) return d;
		} catch (NumberFormatException e) { /* (below) */ }
		throw new xTalkException("tween needs a number for its {0}: {1}", what, v);
	}

	/** The object the words name, as set takes them: an object, a variable or an expression that holds one's name */
	static OObject objectAt(Words w, int from, int to) throws xTalkException {
		xTalkException why = null;
		try {
			OObject o = TTalk.getObject(new ArrayList<>(w.list), w.types.clone(), from, to, w.mem, w.object, w.target);
			if (o != null) return o;
		} catch (xTalkException e) { why = e; }
		try {
			String v = w.value(from, to);
			if (v != null && TTalk.isObjectDescriptor(v)) { OObject o = TTalk.getObject(v, w.mem, w.target); if (o != null) return o; }
		} catch (xTalkException e) { if (why == null) why = e; }
		if (why != null) throw why;
		return null;
	}

	/** stop tween … and stop tweens …: false when the statement is another stop */
	static boolean stop(ArrayList<String> list, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) throws xTalkException {
		Words w = new Words(list, types, mem, object, target);
		boolean one = w.at(1).equals("tween");
		if (!one && !w.at(1).equals("tweens")) return false;
		int last = w.size() - 1;
		boolean end = last >= 3 && w.at(last).equals("end") && w.at(last - 1).equals("at");
		if (end) last -= 2;
		if (one) {
			if (last < 2) throw new xTalkException("Use stop tween <name>, stop tweens of <object> or stop tweens");
			Tweens.stop(w.value(2, last), null, end);
		} else if (last == 1) Tweens.stop(null, null, end);
		else {
			if (!w.at(2).equals("of") || last < 3) throw new xTalkException("Use stop tween <name>, stop tweens of <object> or stop tweens");
			OObject o = objectAt(w, 3, last);
			if (o == null) throw new xTalkException("Cannot identify the object to change with {0}", "stop tweens");
			Tweens.stop(null, o, end);
		}
		return true;
	}
}
