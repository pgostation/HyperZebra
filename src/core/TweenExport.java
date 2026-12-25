import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tweens for OpenXTalk (TWEEN-SPEC-ja.md §8, §14), which has none: before a stack goes to OXT-HyperZebra-Converter
 * (tools/oxt-export, PlaceScenes) its tween lines are rewritten, as SpriteExport does with reveal:
 * <pre>
 * tween the loc of card button "B" to 300,200 in 0.5 seconds as "go"
 *   → hzTween the long id of card button "B", "loc", empty, "300,200", "to", 500, "ease", 0, 1, false, "go", the long id of me
 * stop tween "go" at end → hzStopTween "go", true          stop tweens of x → hzStopTweens the long id of x, false
 * the tweening of x → hzTweening(the long id of x)          the tweens → hzTweens()
 * </pre>
 * and handlers that do the moving (send … in, 60 times a second) go into the stack's script, once for the whole stack: the
 * same curves, the same last values and the same order of the tweenDones as HyperZebra. In such a stack a wait (which keeps
 * OpenXTalk's timed messages back) becomes hzTweenWait, and wait until and wait while a loop that moves the tweens; pause
 * game and resume game hold them and let them go on. What OpenXTalk has no object for (a 3D node, a spawned sprite, an
 * emitter, a layer) keeps its time and sends its tweenDone to the card; what it has no property for (the scale of a sprite
 * that became a button) is kept as a property of the object's own (hzTweened_scale).
 */
final class TweenExport {
	private TweenExport() {}

	/** The stack's tween lines rewritten and the handlers put into its script; how many lines (0: a stack without any) */
	static int toScripts(OStack st) {
		Set<OObject> all = new java.util.LinkedHashSet<>(); // (a behavior may be found twice)
		all.add(st);
		if (st.bgCacheList != null) for (OBackground bg : st.bgCacheList) { all.add(bg); all.addAll(bg.partsList); }
		if (st.cdCacheList != null) for (OCard cd : st.cdCacheList) { all.add(cd); all.addAll(cd.partsList); }
		if (st.behaviors != null) all.addAll(st.behaviors);
		boolean any = false;
		for (OObject o : all) any |= uses(o);
		if (!any) return 0;
		int n = 0;
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			int[] count = new int[2];
			String was = String.join("\n", o.scriptList), now = rewrite(was, count);
			if (count[0] + count[1] == 0) continue;
			n += count[0];
			o.setScript(now);
			if (o instanceof OCardBase cb) cb.changed = true;
		}
		String own = st.scriptList == null ? "" : String.join("\n", st.scriptList);
		st.setScript(own + (own.isBlank() ? "" : "\n\n") + HANDLERS);
		st.changed = true;
		return n;
	}

	private static boolean uses(OObject o) {
		if (o.scriptList == null) return false;
		for (String line : o.scriptList) {
			if (!line.toLowerCase(Locale.ROOT).contains("tween")) continue;
			int[] count = new int[2];
			rewrite(line, count);
			if (count[0] > 0) return true;
		}
		return false;
	}

	// ------------------------------------------------------------------------------------------------ the words of a line

	/** A word: where it is, the word in lower case ("" for a text in quotes), the parentheses open round it */
	record Word(int start, int end, String text, int depth) {}

	/** The words of a line up to its comment */
	static List<Word> words(String s) {
		List<Word> out = new ArrayList<>();
		int depth = 0;
		for (int i = 0; i < s.length(); ) {
			char c = s.charAt(i);
			if (Character.isWhitespace(c)) { i++; continue; }
			if (c == '-' && s.startsWith("--", i)) break;
			int from = i;
			if (c == '"') {
				i = s.indexOf('"', i + 1);
				i = i < 0 ? s.length() : i + 1;
				out.add(new Word(from, i, "", depth));
				continue;
			}
			if (Character.isLetterOrDigit(c) || c == '_' || c == '.' && i + 1 < s.length() && Character.isDigit(s.charAt(i + 1))) {
				while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_' || s.charAt(i) == '.' && Character.isDigit(c) || s.charAt(i) == '.' && c == '.')) i++;
			} else i++;
			if (c == ')' || c == ']' || c == '}') depth--;
			out.add(new Word(from, i, s.substring(from, i).toLowerCase(Locale.ROOT), depth));
			if (c == '(' || c == '[' || c == '{') depth++;
		}
		return out;
	}

	/** One script with its tween words (and its waits) OpenXTalk's; count[0]: how many places, the waits and pauses in count[1] */
	static String rewrite(String script, int[] count) {
		String[] lines = script.split("\n", -1);
		List<String> out = new ArrayList<>();
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			// (a statement that goes on in the next line: one line)
			String lower = line.toLowerCase(Locale.ROOT);
			if (lower.contains("tween") && !lower.stripLeading().startsWith("--"))
				while (i + 1 < lines.length && (line.stripTrailing().endsWith("¬") || line.stripTrailing().endsWith("\\"))) {
					String head = line.stripTrailing();
					line = head.substring(0, head.length() - 1).stripTrailing() + " " + lines[++i].strip();
				}
			out.add(line(line, count));
		}
		return String.join("\n", out);
	}

	private static String line(String line, int[] count) {
		List<Word> w = words(line);
		if (w.isEmpty()) return line;
		// the values in it: the tweening of x, the tweens
		StringBuilder b = new StringBuilder();
		int done = 0;
		for (int i = 0; i + 1 < w.size(); i++) {
			if (!w.get(i).text.equals("the")) continue;
			String p = w.get(i + 1).text;
			if (p.equals("tweens") && !(i + 2 < w.size() && w.get(i + 2).text.equals("of"))) {
				b.append(line, done, w.get(i).start).append("hzTweens()");
				done = w.get(i + 1).end;
				count[0]++;
			} else if (p.equals("tweening") && i + 3 < w.size() && w.get(i + 2).text.equals("of")) {
				int end = reference(w, i + 3);
				if (end < 0) continue;
				b.append(line, done, w.get(i).start).append("hzTweening(").append(object(line, w, i + 3, end)).append(')');
				done = w.get(end - 1).end;
				count[0]++;
				i = end - 1;
			}
		}
		if (done > 0) { line = b.append(line.substring(done)).toString(); w = words(line); }
		// the statements: at the start, after then or else
		for (int i = w.size() - 1; i >= 0; i--) {
			boolean starts = i == 0 || w.get(i).depth == 0 && (w.get(i - 1).text.equals("then") || w.get(i - 1).text.equals("else"));
			if (!starts) continue;
			int end = i + 1;
			while (end < w.size() && !(w.get(end).depth == 0 && w.get(end).text.equals("else"))) end++;
			String now = statement(line, w.subList(i, end), i == 0 && end == w.size());
			if (now == null) continue;
			count[at(w, i).contains("tween") || at(w, i).equals("stop") ? 0 : 1]++;
			line = line.substring(0, w.get(i).start) + now + line.substring(w.get(end - 1).end);
		}
		return line;
	}

	static String at(List<Word> w, int k) { return k >= 0 && k < w.size() ? w.get(k).text : ""; }
	static String span(String s, List<Word> w, int from, int to) { return s.substring(w.get(from).start, w.get(to - 1).end); }

	private static String statement(String s, List<Word> w, boolean whole) {
		switch (at(w, 0)) {
			case "tween": return tween(s, w);
			case "stop": {
				boolean one = at(w, 1).equals("tween");
				if (!one && !at(w, 1).equals("tweens")) return null;
				int last = w.size();
				boolean end = last >= 4 && at(w, last - 1).equals("end") && at(w, last - 2).equals("at");
				if (end) last -= 2;
				if (one) return last < 3 ? null : "hzStopTween " + value(s, w, 2, last) + ", " + end;
				if (last == 2) return "hzStopTweens empty, " + end;
				return at(w, 2).equals("of") && last > 3 ? "hzStopTweens " + object(s, w, 3, last) + ", " + end : null;
			}
			case "pause": return w.size() == 2 && at(w, 1).equals("game") ? "hzPauseTweens" : null;
			case "resume": return w.size() == 2 && at(w, 1).equals("game") ? "hzResumeTweens" : null;
			case "wait": return waiting(s, w, whole);
			default: return null;
		}
	}

	/** wait 0.5 seconds, wait until x: OpenXTalk sends no timed message meanwhile and looks at x four times a second */
	private static String waiting(String s, List<Word> w, boolean whole) {
		int n = w.size();
		if (n < 2 || at(w, n - 1).equals("messages") && at(w, n - 2).equals("with")) return null;
		String first = at(w, 1);
		if (first.equals("until") || first.equals("while")) {
			if (!whole || n < 3) return null; // (after then: as it is)
			String indent = s.substring(0, w.get(0).start);
			return "repeat " + first + " " + span(s, w, 2, n) + "\n" + indent + "  hzTweenWait 10\n" + indent + "end repeat";
		}
		int from = first.equals("for") ? 2 : 1;
		double unit = unit(at(w, n - 1));
		int to = unit > 0 ? n - 1 : n;
		return to <= from ? null : "hzTweenWait " + time(s, w, from, to, unit > 0 ? unit : 1000.0 / 60);
	}

	// ------------------------------------------------------------------------------------------------ tween (TweenWords)

	/** A word of time in milliseconds, or 0 */
	static double unit(String w) {
		switch (w) {
			case "seconds": case "second": case "secs": case "sec": return 1000;
			case "ticks": case "tick": return 1000.0 / 60;
			case "milliseconds": case "millisecond": case "millisecs": case "millisec": case "ms": return 1;
			default: return 0;
		}
	}
	private static boolean option(List<Word> w, int k) {
		if (w.get(k).depth != 0) return false;
		switch (at(w, k)) {
			case "with": return at(w, k + 1).equals("easing");
			case "back": return at(w, k + 1).equals("and") && at(w, k + 2).equals("forth");
			case "after": case "looping": case "as": return true;
			default: return false;
		}
	}
	private static int nextOption(List<Word> w, int from) {
		int k = from;
		while (k < w.size() && !option(w, k)) k++;
		return k;
	}

	/** The statement as a call of hzTween, or null when it is none (a handler of the stack's own by that name, an error) */
	private static String tween(String s, List<Word> w) {
		int n = w.size();
		boolean property = at(w, 1).equals("the");
		int in = -1, options = n;
		for (int k = n - 2; k > 1 && in < 0; k--) {
			if (w.get(k).depth != 0 || !at(w, k).equals("in")) continue;
			int o = nextOption(w, k + 1);
			if (o - 1 > k + 1 && unit(at(w, o - 1)) > 0) { in = k; options = o; }
		}
		if (in < 0) return null;
		int from = -1, to = -1;
		for (int k = property ? 4 : 2; k < in; k++) {
			if (w.get(k).depth != 0) continue;
			if (at(w, k).equals("from") && from < 0 && to < 0) from = k;
			else if (to < 0 && (at(w, k).equals("by") || at(w, k).equals("to") && !range(w, k))) to = k;
		}
		int head = from >= 0 ? from : to;
		if (to < 0 || to + 1 >= in || from >= 0 && from + 1 >= to || !property && from < 0) return null;
		String curve = "\"ease\"", delay = "0", loops = "1", back = "false", name = "empty";
		for (int k = options; k < n; ) {
			int end = nextOption(w, k + 1);
			switch (at(w, k)) {
				case "with": if (end < k + 3) return null; curve = value(s, w, k + 2, end); break;
				case "after": {
					double u = unit(at(w, end - 1));
					if (u == 0 || end < k + 3) return null;
					delay = time(s, w, k + 1, end - 1, u);
					break;
				}
				case "looping":
					if (end == k + 1) { loops = "0"; break; }
					if (!at(w, end - 1).equals("times") && !at(w, end - 1).equals("time") || end < k + 3) return null;
					loops = value(s, w, k + 1, end - 1);
					break;
				case "back": if (end != k + 3) return null; back = "true"; break;
				case "as": if (end < k + 2 || !property) return null; name = value(s, w, k + 1, end); break;
				default: return null;
			}
			k = end;
		}
		String object = "empty", p = "empty";
		if (property) {
			if (!at(w, 3).equals("of") || head < 5) return null;
			object = object(s, w, 4, head);
			p = "\"" + at(w, 2) + "\"";
		} else name = value(s, w, 1, head);
		return "hzTween " + object + ", " + p + ", " + (from < 0 ? "empty" : list(s, w, from + 1, to)) + ", " + list(s, w, to + 1, in) + ", \""
			+ (from < 0 ? "" : "from ") + at(w, to) + "\", " + time(s, w, in + 1, options - 1, unit(at(w, options - 1))) + ", " + curve + ", " + delay + ", " + loops
			+ ", " + back + ", " + name + ", the long id of me";
	}

	private static final Set<String> CHUNKS = Set.of("char", "character", "word", "item", "line", "byte");
	/** The "to" of char 2 to 4 of x (TTalk.chunkRangeTo) */
	private static boolean range(List<Word> w, int k) {
		for (int j = k - 1; j >= 1 && j >= k - 4; j--) {
			if (at(w, j).equals("of") || at(w, j).equals("in")) return false;
			if (CHUNKS.contains(at(w, j))) return j < k - 1;
		}
		return false;
	}

	/** One value as a parameter: by itself when it is one word, else in parentheses */
	static String value(String s, List<Word> w, int from, int to) {
		String t = span(s, w, from, to);
		return to == from + 1 ? t : "(" + t + ")";
	}
	static String time(String s, List<Word> w, int from, int to, double unit) {
		String t = span(s, w, from, to);
		if (t.matches("[0-9]*\\.?[0-9]+")) return Tweens.text(Double.parseDouble(t) * unit);
		return unit == 1 ? value(s, w, from, to) : unit == 1000 ? "(" + t + ") * 1000" : "(" + t + ") * 1000 / 60";
	}
	/** A value with commas of its own (320,200 or x + 1, y): one text */
	private static String list(String s, List<Word> w, int from, int to) {
		List<String> items = new ArrayList<>();
		int start = from;
		boolean plain = true;
		for (int k = from; k <= to; k++) {
			if (k < to && !(w.get(k).depth == 0 && at(w, k).equals(","))) continue;
			if (k == start) return value(s, w, from, to);
			String one = span(s, w, start, k);
			plain &= one.matches("- ?[0-9.]+|[0-9.]+");
			items.add(one);
			start = k + 1;
		}
		if (items.size() == 1) return value(s, w, from, to);
		if (plain) return "\"" + String.join(",", items).replace(" ", "") + "\"";
		return "(" + items.get(0) + ")" + items.subList(1, items.size()).stream().map(i -> " & \",\" & (" + i + ")").reduce("", String::concat);
	}

	private static final Set<String> LAYERS = Set.of("card", "cd", "bkgnd", "background", "bg");
	private static final Set<String> KINDS = Set.of("button", "btn", "field", "fld", "shape", "sprite", "graphic", "image", "group", "panel", "player");
	/** What OpenXTalk has no object for (the 3D nodes are drawn by render3dxt as they were saved) */
	private static final Set<String> NOT_THERE = Set.of("model3d", "node3d", "camera3d", "light3d", "emitter3d", "sound3d", "material3d", "template3d",
		"emitter2d", "tilelayer2d", "picturelayer2d", "tileset2d", "template2d", "window", "soundchannel");

	/** Where the object's reference that starts at k ends (the first word after it), or -1 */
	static int reference(List<Word> w, int k) {
		String first = at(w, k);
		if (first.equals("me")) return k + 1;
		if (first.equals("the")) return at(w, k + 1).equals("target") ? k + 2 : -1;
		if (first.equals("this") && (LAYERS.contains(at(w, k + 1)) || at(w, k + 1).equals("stack"))) return k + 2;
		if (first.equals("(")) return closing(w, k);
		int i = k;
		if (LAYERS.contains(first) && (KINDS.contains(at(w, k + 1)) || NOT_THERE.contains(at(w, k + 1)))) i++;
		boolean part = KINDS.contains(at(w, i)) || NOT_THERE.contains(at(w, i));
		if (!part && !LAYERS.contains(at(w, i)) && !at(w, i).equals("stack")) return k < w.size() && !first.isEmpty() && Character.isLetter(first.charAt(0)) ? k + 1 : -1; // (a variable)
		i++;
		if (at(w, i).equals("id")) i++;
		if (i >= w.size()) return -1;
		i = at(w, i).equals("(") ? closing(w, i) : i + 1;
		if (i > 0 && part && at(w, i).equals("of")) {
			String next = at(w, i + 1);
			if (next.equals("this") || LAYERS.contains(next) || KINDS.contains(next) || NOT_THERE.contains(next) || next.equals("next") || next.equals("previous") || next.equals("prev")) {
				if (next.equals("next") || next.equals("previous") || next.equals("prev")) return i + 3;
				int more = reference(w, i + 1);
				return more < 0 ? i : more;
			}
		}
		return i;
	}
	private static int closing(List<Word> w, int k) {
		for (int i = k + 1; i < w.size(); i++) if (w.get(i).depth == w.get(k).depth && at(w, i).equals(")")) return i + 1;
		return -1;
	}

	/** The object as a parameter: its long id, or the name of what OpenXTalk has no object for ("model3D Crate") */
	static String object(String s, List<Word> w, int from, int to) {
		int kind = LAYERS.contains(at(w, from)) && from + 1 < to ? from + 1 : from;
		if (at(w, kind).equals("sprite") && kind + 1 < to) {
			// a sprite: the button it became, when it was one of the card's own (a spawned one is not carried)
			int end = kind + 1;
			while (end < to && !(w.get(end).depth == 0 && at(w, end).equals("of"))) end++;
			if (at(w, kind + 1).equals("id")) return kind + 2 < end ? "(\"sprite id \" & (" + span(s, w, kind + 2, end) + "))" : "\"sprite\"";
			if (end == to || at(w, end + 1).equals("this")) return "hzTweenSprite(" + span(s, w, kind + 1, end) + ")";
		}
		if (!NOT_THERE.contains(at(w, kind)) || kind + 1 >= to) return "the long id of " + span(s, w, from, to);
		String word = s.substring(w.get(kind).start, w.get(kind).end);
		int of = kind + 1;
		while (of < to && !(w.get(of).depth == 0 && at(w, of).equals("of"))) of++;
		String rest = span(s, w, kind + 1, of);
		if (rest.matches("\"[^\"]*\"")) return "\"" + word + " " + rest.substring(1);
		if (rest.matches("(?i)(id\\s+)?[0-9]+")) return "\"" + word + " " + rest + "\"";
		return "(\"" + word + " \" & (" + (at(w, kind + 1).equals("id") && kind + 2 < of ? span(s, w, kind + 2, of) : rest) + "))";
	}

	// ------------------------------------------------------------------------------------------------ OpenXTalk's handlers

	/**
	 * What moves the tweens in OpenXTalk. sTween[n] is one: object (its long id; empty: a value of its own, or "model3D Crate":
	 * nothing there to move), key ("button id 1003": it stays when the card changes), property, holds (the sides and sizes it
	 * moves, or the property), kind, from, to, by, fromText, toText, last (what the object had after the last step: something
	 * else there now is a set's, which ends the tween). sOrder: their numbers in the order they were started.
	 */
	static final String HANDLERS = """
		-- tweens, carried from HyperZebra (tween the … of … to … in …; HyperZebra's tools/oxt-export): the same curves, last
		-- values and order of the tweenDones
		local sTween, sOrder, sNext, sSays, sCard, sPending, sSaying, sLooked, sHeld
		on hzTween pObject, pProperty, pFrom, pTo, pHow, pTime, pCurve, pDelay, pLoops, pBack, pName, pAsker
		  hzTweenLook false
		  if pCurve is not among the items of "linear,ease,easeIn,easeOut,overshoot,bounce,elastic" then throw "No such easing: " & pCurve
		  if pTime is not a number or pDelay is not a number or pLoops is not a number then throw "tween needs numbers for its times"
		  if pLoops < 1 and pTime <= 0 then throw "A tween that loops until it is stopped needs a time above 0"
		  add 1 to sNext
		  put sNext into tId
		  put empty into tNew
		  put pName into tNew["name"]
		  put pObject into tNew["object"]
		  put hzTweenKey(pObject) into tNew["key"]
		  put pProperty into tNew["property"]
		  put pAsker into tNew["asker"]
		  put pCurve into tNew["curve"]
		  put max(0, pTime) into tNew["time"]
		  put pLoops into tNew["loops"]
		  put pBack into tNew["back"]
		  put the milliseconds into tClock
		  if sHeld is not empty then put sHeld into tClock
		  put tClock + max(0, pDelay) into tNew["begins"]
		  put (pDelay <= 0) into tNew["moving"]
		  put (word 1 of pHow is "from") into tNew["given"]
		  put (pObject is not empty and not hzTweenThere(pObject)) into tNew["nothing"]
		  put hzTweenHolds(pObject, pProperty) into tNew["holds"]
		  put (the last word of pHow is "by") into tBy
		  if pObject is empty then
		    put pFrom into tNow
		  else if tNew["nothing"] then
		    put pTo into tNow
		  else
		    put hzTweenGet(pObject, pProperty) into tNow
		  end if
		  if hzTweenIsColour(pObject, pProperty, tNow, pTo) then
		    put "colour" into tNew["kind"]
		    put hzTweenColour(pTo) into tNew["to"]
		    if tNew["given"] then
		      put hzTweenColour(pFrom) into tNew["from"]
		    else
		      put hzTweenColour(tNow) into tNew["from"]
		    end if
		    if tNew["to"] is empty or tNew["from"] is empty or tBy then
		      throw "tween: " & pProperty & " needs a colour (r,g,b)"
		    end if
		  else
		    put "numbers" into tNew["kind"]
		    put hzTweenWhole(pObject, pProperty) into tNew["whole"]
		    if tNew["given"] then put pFrom into tNow
		    put pTo into tGoal
		    if not hzTweenNumbers(tNow) or not hzTweenNumbers(tGoal) then throw "tween needs numbers for the " & pProperty & ": " & tNow & " / " & tGoal
		    if pProperty is "scale" then
		      if the number of items of tGoal is 1 then
		        put hzTweenSpread(tGoal, the number of items of tNow) into tGoal
		      else if the number of items of tNow is 1 then
		        put hzTweenSpread(tNow, the number of items of tGoal) into tNow
		      end if
		    end if
		    if the number of items of tNow is not the number of items of tGoal then throw "tween needs as many numbers as the " & pProperty & " has (" & the number of items of tNow & "): " & tGoal
		    put tNow into tNew["from"]
		    if tBy then
		      put tGoal into tNew["by"]
		      put hzTweenAdd(tNow, tGoal, tNew["whole"]) into tNew["to"]
		    else if tNew["whole"] then
		      put hzTweenTrunc(tGoal) into tNew["to"]
		    else
		      put tGoal into tNew["to"]
		    end if
		  end if
		  if tNew["given"] then
		    put pFrom into tNew["fromText"]
		  else
		    put tNow into tNew["fromText"]
		  end if
		  if tBy then
		    put empty into tNew["toText"]
		  else if tNew["whole"] is true then
		    put tNew["to"] into tNew["toText"]
		  else
		    put pTo into tNew["toText"]
		  end if
		  -- the first value is in at once; one that had the same property ends where it is
		  if tNew["given"] and pObject is not empty and not tNew["nothing"] then hzTweenSet pObject, pProperty, tNew["fromText"]
		  put sOrder into tOthers
		  repeat for each item tOther in tOthers
		    if pObject is empty and sTween[tOther]["object"] is empty then
		      if sTween[tOther]["name"] is pName then
		        hzTweenDrop tOther
		      end if
		    else if pObject is empty then
		      next repeat
		    else if sTween[tOther]["key"] is tNew["key"] and hzTweenMeet(sTween[tOther]["holds"], tNew["holds"]) then
		      hzTweenDrop tOther
		    end if
		  end repeat
		  put tNew into sTween[tId]
		  put the short id of this card into sCard
		  put (pLoops * pTime * hzTweenWays(pBack)) into tAll
		  if pDelay <= 0 and pTime <= 0 then
		    hzTweenEnd tId
		    put "tweenStep" & comma & tId & return & "tweenDone" & comma & tId & return into tSays
		    if pObject is not empty then delete line 1 of tSays
		    put tSays after sSays
		    hzTweenTell
		    exit hzTween
		  end if
		  put tAll into sTween[tId]["all"]
		  if sOrder is empty then
		    put tId into sOrder
		  else
		    put comma & tId after sOrder
		  end if
		  hzTweenKeep
		  hzTweenAgain
		end hzTween
		-- the next step, a 60th of a second on (one message waits at a time)
		on hzTweenAgain
		  if sPending is true or sOrder is empty or sHeld is not empty then exit hzTweenAgain
		  put true into sPending
		  send "hzTweenStep" to me in 16 milliseconds
		end hzTweenAgain
		on hzTweenStep
		  put false into sPending
		  hzTweenLook true
		  hzTweenAgain
		  hzTweenSay
		end hzTweenStep
		-- every tween where the clock says: the values on the way first, then the last ones, then what there is to say
		on hzTweenLook pSteps
		  if sOrder is empty then exit hzTweenLook
		  hzTweenVisit
		  hzTweenSets
		  if sOrder is empty or sHeld is not empty then exit hzTweenLook
		  put the milliseconds into tClock
		  put (pSteps or tClock - sLooked >= 10) into tMoves
		  put empty into tOver
		  put empty into tSteps
		  put empty into tDones
		  repeat for each item tId in sOrder
		    put tClock - sTween[tId]["begins"] into tElapsed
		    if tElapsed < 0 then next repeat
		    if not sTween[tId]["moving"] then hzTweenBegin tId
		    if sTween[tId]["loops"] > 0 and tElapsed >= sTween[tId]["all"] then
		      put tId & comma after tOver
		      next repeat
		    end if
		    if not tMoves then next repeat
		    put hzTweenText(tId, hzTweenWay(tId, tElapsed)) into tValue
		    if sTween[tId]["object"] is empty then
		      if pSteps then
		        put tValue into sTween[tId]["step"]
		        put "tweenStep" & comma & tId & return after tSteps
		      end if
		    else if not sTween[tId]["nothing"] then
		      hzTweenSet sTween[tId]["object"], sTween[tId]["property"], tValue
		    end if
		  end repeat
		  if tMoves then put tClock into sLooked
		  repeat for each item tId in tOver
		    hzTweenEnd tId
		    if sTween[tId]["object"] is empty then put "tweenStep" & comma & tId & return after tSteps
		    put "tweenDone" & comma & tId & return after tDones
		    delete item itemOffset(tId, sOrder) of sOrder
		  end repeat
		  put tSteps & tDones after sSays
		  hzTweenKeep
		  if not pSteps then hzTweenTell
		end hzTweenLook
		-- the messages, once the values are in: tweenStep name, value; tweenDone name, property (dispatch: none need take them)
		on hzTweenTell
		  if sSays is empty or sSaying is true then exit hzTweenTell
		  put true into sSaying
		  send "hzTweenSay" to me in 0 milliseconds
		end hzTweenTell
		on hzTweenSay
		  put false into sSaying
		  put the short id of this card into tCard
		  repeat while sSays is not empty
		    put line 1 of sSays into tSay
		    delete line 1 of sSays
		    put item 2 of tSay into tId
		    if sTween[tId] is empty then next repeat
		    put sTween[tId] into tOne
		    put (tId is not among the items of sOrder) into tLast
		    if item 1 of tSay is "tweenDone" then delete variable sTween[tId]
		    if tOne["object"] is empty or tOne["nothing"] then
		      if the short id of this card is not tCard then next repeat
		      put tOne["asker"] into tTo
		      if tOne["nothing"] then
		        put the long id of this card into tTo
		      end if
		    else
		      put tOne["object"] into tTo
		      if not hzTweenShown(tOne["key"]) then
		        next repeat
		      end if
		    end if
		    if item 1 of tSay is "tweenStep" then
		      dispatch "tweenStep" to tTo with tOne["name"], tOne["step"]
		    else
		      dispatch "tweenDone" to tTo with tOne["name"], tOne["property"]
		    end if
		  end repeat
		end hzTweenSay
		-- its delay is over: without from it starts at what the property is now
		on hzTweenBegin pId
		  put true into sTween[pId]["moving"]
		  if sTween[pId]["object"] is empty or sTween[pId]["nothing"] or sTween[pId]["given"] then exit hzTweenBegin
		  put hzTweenGet(sTween[pId]["object"], sTween[pId]["property"]) into tNow
		  if sTween[pId]["kind"] is "colour" then
		    put hzTweenColour(tNow) into tFrom
		    if tFrom is empty then
		      exit hzTweenBegin
		    end if
		  else
		    put tNow into tFrom
		    if not hzTweenNumbers(tFrom) then exit hzTweenBegin
		    if the number of items of tFrom is not the number of items of sTween[pId]["from"] then exit hzTweenBegin
		    if sTween[pId]["by"] is not empty then put hzTweenAdd(tFrom, sTween[pId]["by"], sTween[pId]["whole"]) into sTween[pId]["to"]
		  end if
		  put tFrom into sTween[pId]["from"]
		  put tNow into sTween[pId]["fromText"]
		end hzTweenBegin
		-- its last value, as it was written
		on hzTweenEnd pId
		  if sTween[pId]["back"] or sTween[pId]["loops"] < 1 then
		    put sTween[pId]["fromText"] into tValue
		    if sTween[pId]["kind"] is "colour" then
		      put hzTweenText(pId, 0) into tValue
		    end if
		  else
		    put sTween[pId]["toText"] into tValue
		    if tValue is empty or sTween[pId]["kind"] is "colour" then
		      put hzTweenText(pId, 1) into tValue
		    end if
		  end if
		  put tValue into sTween[pId]["step"]
		  if sTween[pId]["object"] is empty or sTween[pId]["nothing"] then exit hzTweenEnd
		  if not hzTweenThere(sTween[pId]["object"]) then exit hzTweenEnd
		  hzTweenSet sTween[pId]["object"], sTween[pId]["property"], tValue
		end hzTweenEnd
		on hzTweenDrop pId
		  if pId is among the items of sOrder then delete item itemOffset(pId, sOrder) of sOrder
		  delete variable sTween[pId]
		end hzTweenDrop
		-- what each object has now: something else there at the next look was put there by a script
		on hzTweenKeep
		  repeat for each item tId in sOrder
		    if sTween[tId]["object"] is empty or sTween[tId]["nothing"] then next repeat
		    put hzTweenGet(sTween[tId]["object"], sTween[tId]["property"]) into sTween[tId]["last"]
		  end repeat
		end hzTweenKeep
		on hzTweenSets
		  put sOrder into tAll
		  repeat for each item tId in tAll
		    if sTween[tId]["object"] is empty or sTween[tId]["nothing"] then next repeat
		    if not hzTweenThere(sTween[tId]["object"]) then
		      hzTweenDrop tId
		    else if hzTweenGet(sTween[tId]["object"], sTween[tId]["property"]) is not sTween[tId]["last"] then
		      hzTweenDrop tId
		    end if
		  end repeat
		end hzTweenSets
		-- another card is shown: what is not on it is over, at its last value, and says nothing
		on hzTweenVisit
		  if the short id of this card is sCard then exit hzTweenVisit
		  put the short id of this card into sCard
		  put sOrder into tAll
		  repeat for each item tId in tAll
		    if sTween[tId]["object"] is not empty and not sTween[tId]["nothing"] then
		      if hzTweenShown(sTween[tId]["key"]) then next repeat
		      hzTweenEnd tId
		    end if
		    hzTweenDrop tId
		  end repeat
		end hzTweenVisit
		-- stop tween name [at end], stop tweens [of x] [at end]
		on hzStopTween pName, pAtEnd
		  hzTweenLook false
		  put sOrder into tAll
		  repeat for each item tId in tAll
		    if pName is not empty and sTween[tId]["name"] is pName then hzTweenStop tId, pAtEnd
		  end repeat
		end hzStopTween
		on hzStopTweens pObject, pAtEnd
		  hzTweenLook false
		  put hzTweenKey(pObject) into tKey
		  put sOrder into tAll
		  repeat for each item tId in tAll
		    if pObject is empty or sTween[tId]["key"] is tKey then hzTweenStop tId, pAtEnd
		  end repeat
		end hzStopTweens
		on hzTweenStop pId, pAtEnd
		  if pAtEnd then
		    put max(1, sTween[pId]["loops"]) into sTween[pId]["loops"]
		    hzTweenEnd pId
		  end if
		  hzTweenDrop pId
		end hzTweenStop
		function hzTweening pObject
		  hzTweenLook false
		  put hzTweenKey(pObject) into tKey
		  repeat for each item tId in sOrder
		    if sTween[tId]["key"] is tKey then return true
		  end repeat
		  return false
		end hzTweening
		function hzTweens
		  hzTweenLook false
		  put empty into tList
		  repeat for each item tId in sOrder
		    put sTween[tId]["name"] & comma & sTween[tId]["property"] & comma & sTween[tId]["key"] & return after tList
		  end repeat
		  delete char -1 of tList
		  return tList
		end hzTweens
		on hzPauseTweens
		  hzTweenLook false
		  if sHeld is empty then put the milliseconds into sHeld
		end hzPauseTweens
		on hzResumeTweens
		  if sHeld is empty then exit hzResumeTweens
		  put the milliseconds - sHeld into tHeld
		  put empty into sHeld
		  repeat for each item tId in sOrder
		    add tHeld to sTween[tId]["begins"]
		  end repeat
		  hzTweenAgain
		end hzResumeTweens
		-- a wait: the tweens go on, no other message runs (as in HyperZebra)
		on hzTweenWait pTime
		  put the milliseconds + pTime into tUntil
		  repeat forever
		    hzTweenLook false
		    put tUntil - the milliseconds into tLeft
		    if tLeft <= 0 then exit repeat
		    wait min(10, tLeft) milliseconds
		  end repeat
		end hzTweenWait
		function hzTweenKey pObject
		  if pObject is empty then return empty
		  if word 2 of pObject is "id" then return word 1 to 3 of pObject
		  return pObject
		end hzTweenKey
		function hzTweenSprite pName
		  if there is a button pName of this card then return the long id of button pName of this card
		  return "sprite" && pName
		end hzTweenSprite
		function hzTweenThere pObject
		  if word 2 of pObject is not "id" and word 1 of pObject is not "stack" then return false
		  return value("there is a" && pObject)
		end hzTweenThere
		-- whether it is on the card shown (a background's is on each of its cards)
		function hzTweenShown pKey
		  if word 1 of pKey is "stack" then return true
		  if word 1 of pKey is "card" then return word 3 of pKey is the short id of this card
		  return value("there is a" && pKey && "of this card")
		end hzTweenShown
		function hzTweenWays pBack
		  if pBack then return 2
		  return 1
		end hzTweenWays
		-- where it is on its way, 0 to 1 (past it for overshoot and elastic)
		function hzTweenWay pId, pElapsed
		  if sTween[pId]["time"] <= 0 then return 1
		  put pElapsed / sTween[pId]["time"] into tPart
		  put tPart mod hzTweenWays(sTween[pId]["back"]) into tPart
		  if tPart > 1 then put 2 - tPart into tPart
		  return hzTweenCurve(sTween[pId]["curve"], tPart)
		end hzTweenWay
		function hzTweenCurve pCurve, pTime
		  if pTime <= 0 then return 0
		  if pTime >= 1 then return 1
		  switch pCurve
		    case "ease"
		      return pTime * pTime * (3 - 2 * pTime)
		    case "easeIn"
		      return pTime * pTime
		    case "easeOut"
		      return 1 - (1 - pTime) * (1 - pTime)
		    case "overshoot"
		      put pTime - 1 into tLeft
		      return 1 + 2.70158 * tLeft * tLeft * tLeft + 1.70158 * tLeft * tLeft
		    case "bounce"
		      if pTime < 1 / 2.75 then return 7.5625 * pTime * pTime
		      if pTime < 2 / 2.75 then return 7.5625 * (pTime - 1.5 / 2.75) ^ 2 + 0.75
		      if pTime < 2.5 / 2.75 then return 7.5625 * (pTime - 2.25 / 2.75) ^ 2 + 0.9375
		      return 7.5625 * (pTime - 2.625 / 2.75) ^ 2 + 0.984375
		    case "elastic"
		      return 2 ^ (-10 * pTime) * sin((pTime - 0.075) * 2 * pi / 0.3) + 1
		  end switch
		  return pTime
		end hzTweenCurve
		-- the value at a part of its way, as text
		function hzTweenText pId, pWay
		  set the numberFormat to "0.######"
		  put sTween[pId]["from"] into tFrom
		  put sTween[pId]["to"] into tTo
		  put empty into tText
		  repeat with i = 1 to the number of items of tFrom
		    put item i of tFrom + (item i of tTo - item i of tFrom) * pWay into tValue
		    if sTween[pId]["kind"] is "colour" then
		      put max(0, min(255, round(tValue))) into tValue
		    else if sTween[pId]["whole"] is true then
		      put round(tValue) into tValue
		    end if
		    put (tValue + 0) & comma after tText
		  end repeat
		  delete char -1 of tText
		  if sTween[pId]["property"] is "opacity" then put max(0, min(100, tText)) into tText
		  return tText
		end hzTweenText
		function hzTweenNumbers pText
		  if pText is empty then return false
		  repeat for each item tItem in pText
		    if tItem is not a number then return false
		  end repeat
		  return true
		end hzTweenNumbers
		function hzTweenSpread pValue, pCount
		  put pValue into tAll
		  repeat pCount - 1
		    put comma & pValue after tAll
		  end repeat
		  return tAll
		end hzTweenSpread
		function hzTweenAdd pFrom, pBy, pWhole
		  set the numberFormat to "0.######"
		  repeat with i = 1 to the number of items of pFrom
		    put item i of pFrom + item i of pBy into tSum
		    if pWhole is true then put round(tSum) into tSum
		    put tSum into item i of pFrom
		  end repeat
		  return pFrom
		end hzTweenAdd
		function hzTweenTrunc pList
		  repeat with i = 1 to the number of items of pList
		    put trunc(item i of pList) into item i of pList
		  end repeat
		  return pList
		end hzTweenTrunc
		-- what a property is: the sides and sizes it moves, or itself
		function hzTweenHolds pObject, pProperty
		  switch pProperty
		    case "left"
		    case "right"
		      return "x"
		    case "top"
		    case "bottom"
		      return "y"
		    case "loc"
		    case "location"
		    case "topLeft"
		    case "botRight"
		    case "bottomRight"
		      return "x,y"
		    case "width"
		      return "w"
		    case "height"
		      return "h"
		    case "rect"
		    case "rectangle"
		      return "x,y,w,h"
		    case "position"
		    case "loc3D"
		    case "worldPosition"
		      return "place"
		    case "rotation"
		    case "quaternion"
		    case "worldRotation"
		      return "turn"
		    case "transform"
		      return "place,turn"
		  end switch
		  return hzTweenName(pObject, pProperty)
		end hzTweenHolds
		function hzTweenMeet pOne, pOther
		  repeat for each item tItem in pOne
		    if tItem is among the items of pOther then return true
		  end repeat
		  return false
		end hzTweenMeet
		-- HyperZebra's name for a property as OpenXTalk has it (a shape is a graphic, a sprite a button)
		function hzTweenName pObject, pProperty
		  put (word 1 of pObject is "graphic") into tShape
		  switch pProperty
		    case "fill"
		    case "backColor"
		    case "backgroundColor"
		      if tShape or pProperty is not "fill" then return "backgroundColor"
		      break
		    case "stroke"
		      if tShape then return "foregroundColor"
		      break
		    case "color"
		    case "colour"
		    case "textColor"
		    case "foreColor"
		    case "foregroundColor"
		      return "foregroundColor"
		    case "opacity"
		    case "blendLevel"
		    case "blendingLevel"
		      return "blendLevel"
		    case "location"
		      return "loc"
		    case "rectangle"
		      return "rect"
		    case "botRight"
		      return "bottomRight"
		  end switch
		  return pProperty
		end hzTweenName
		-- takes whole numbers only
		function hzTweenWhole pObject, pProperty
		  if pObject is empty or hzTweenOwn(pObject, pProperty) then return false
		  return hzTweenName(pObject, pProperty) is among the items of "loc,left,top,right,bottom,topLeft,bottomRight,rect,width,height,textSize,textHeight,lineSize,blendLevel,scroll,hScroll,vScroll,startValue,endValue,thumbSize,thumbPosition,lineInc,pageInc"
		end hzTweenWhole
		-- a property of the script's own (a shape's fill set by a script the converter left as it was is none)
		function hzTweenOwn pObject, pProperty
		  if word 1 of pObject is "graphic" and pProperty is among the items of "fill,stroke,opacity" then return false
		  if not hzTweenThere(pObject) then return false
		  return pProperty is among the lines of the customKeys of pObject
		end hzTweenOwn
		function hzTweenGet pObject, pProperty
		  put "hzTweened_" & pProperty into tKept
		  if hzTweenOwn(pObject, pProperty) then return the pProperty of pObject
		  put hzTweenName(pObject, pProperty) into tName
		  if tName is among the items of "foregroundColor,backgroundColor" then
		    put the tName of pObject into tValue
		    if tValue is empty and tName is "foregroundColor" then return the effective foregroundColor of pObject
		    if tValue is empty then return the effective backgroundColor of pObject
		    return tValue
		  end if
		  if pProperty is "opacity" then return 100 - the blendLevel of pObject
		  if pProperty is "rotation" and word 1 of pObject is "graphic" then
		    put the hzRotation of pObject into tValue
		    if tValue is empty then return 0
		    return tValue
		  end if
		  if pProperty is among the items of "scale,rotation,tint,depth,velocity" then
		    put the tKept of pObject into tValue
		    if tValue is not empty then return tValue
		    if pProperty is "scale" then return 1
		    if pProperty is "tint" then return "255,255,255"
		    if pProperty is "velocity" then return "0,0"
		    return 0
		  end if
		  try
		    put the tName of pObject into tValue
		  catch tError
		    put the tKept of pObject into tValue
		  end try
		  return tValue
		end hzTweenGet
		on hzTweenSet pObject, pProperty, pValue
		  put "hzTweened_" & pProperty into tKept
		  if hzTweenOwn(pObject, pProperty) then
		    set the pProperty of pObject to pValue
		    exit hzTweenSet
		  end if
		  put hzTweenName(pObject, pProperty) into tName
		  if pProperty is "opacity" then
		    set the blendLevel of pObject to 100 - pValue
		  else if pProperty is "rotation" and word 1 of pObject is "graphic" then
		    set the rotation of pObject to pValue
		  else if pProperty is among the items of "scale,rotation,tint,depth,velocity" then
		    set the tKept of pObject to pValue
		  else if tName is among the items of "width,height" then
		    -- (a shape grows to the right and down; the rest about the middle, in whole numbers: no drift, as HyperZebra does)
		    put the rect of pObject into tRect
		    put 1 into tSide
		    if tName is "height" then put 2 into tSide
		    put item tSide of tRect into tFirst
		    if word 1 of pObject is not "graphic" then
		      put tFirst + (item tSide + 2 of tRect - tFirst) div 2 - pValue div 2 into tFirst
		    end if
		    put tFirst into item tSide of tRect
		    put tFirst + pValue into item tSide + 2 of tRect
		    set the rect of pObject to tRect
		  else
		    try
		      set the tName of pObject to pValue
		    catch tError
		      set the tKept of pObject to pValue
		    end try
		  end if
		end hzTweenSet
		function hzTweenIsColour pObject, pProperty, pNow, pTo
		  if pObject is empty then return not (hzTweenNumbers(pNow) and hzTweenNumbers(pTo))
		  if pProperty is "keyColor" then return false
		  if hzTweenOwn(pObject, pProperty) then
		    return not hzTweenNumbers(pNow) and hzTweenColour(pNow) is not empty and hzTweenColour(pTo) is not empty
		  end if
		  return pProperty ends with "color" or pProperty ends with "colour" or pProperty is among the items of "fill,stroke,tint,emissive,gradientStart,gradientEnd"
		end hzTweenIsColour
		-- red, green, blue of a colour's text (255,0,0, #FF0000, #AARRGGBB, its name), or empty
		function hzTweenColour pText
		  put word 1 to -1 of pText into tText
		  if tText is empty or tText is "none" then return empty
		  if comma is in tText then
		    if not hzTweenNumbers(tText) then return empty
		    if the number of items of tText < 3 or the number of items of tText > 4 then return empty
		    put item 1 to 3 of tText into tText
		    if max(item 1 of tText, item 2 of tText, item 3 of tText) > 255 then
		      return trunc(item 1 of tText / 256) & comma & trunc(item 2 of tText / 256) & comma & trunc(item 3 of tText / 256)
		    end if
		    return tText
		  end if
		  if char 1 of tText is not "#" then
		    put lineOffset(tText & space, hzTweenColours()) into tLine
		    if tLine is 0 then return empty
		    return word 2 of line tLine of hzTweenColours()
		  end if
		  delete char 1 of tText
		  if the length of tText is 8 then delete char 1 to 2 of tText
		  if the length of tText is not 6 then return empty
		  return baseConvert(char 1 to 2 of tText, 16, 10) & comma & baseConvert(char 3 to 4 of tText, 16, 10) & comma & baseConvert(char 5 to 6 of tText, 16, 10)
		end hzTweenColour
		function hzTweenColours
		  return @COLOURS@
		end hzTweenColours
		""".stripTrailing().replace("@COLOURS@", colours());

	/** The colour names HyperZebra knows, with their red, green and blue */
	private static String colours() {
		StringBuilder b = new StringBuilder();
		for (String n : new String[] {"black", "white", "red", "green", "blue", "yellow", "gray", "grey"}) {
			java.awt.Color c = OShape.color(n);
			if (b.length() > 0) b.append(" & return & ");
			b.append('"').append(n).append(' ').append(c.getRed()).append(',').append(c.getGreen()).append(',').append(c.getBlue()).append('"');
		}
		return b.toString();
	}
}
