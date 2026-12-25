import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Dialogues for OpenXTalk (DIALOGUE-SPEC-ja.md §9, §17), which has none: before a stack goes to OXT-HyperZebra-Converter
 * (tools/oxt-export, PlaceScenes) each {@code dialogue "…" … end dialogue} becomes a handler that waits with messages while
 * its line is shown, in the same place of the same script:
 * <pre>
 * Guard (Worried): Halt! {greet()}?  → hzTalkSay "Guard", "Worried", "Halt! " &amp; (greet()) &amp; "?", …
 * choose / - Pay [if gGold > 9] / …  → hzTalkAsk / if (gGold > 9) then hzTalkOption 1, "Pay", … / hzTalkChoose / if … is 1 then …
 * ! wait 2 seconds                   → hzTalkWait 2000
 * => Story                           → hzTalkNext "Story", empty, empty
 * start dialogue "Gate" with 3       → hzTalkStart "Gate", empty, empty, the long id of me, 3
 * </pre>
 * The handlers that play them (the window, the typewriter, the keys and clicks, the messages) go into the stack's script once,
 * and a hidden button's script stands in front of the others while a window shows, so that its keys and clicks do not reach
 * the cards. The rubies stay behind (the base text goes), as do the faces (the converter carries no icons).
 */
final class DialogueExport {

	/** The button whose script takes the keys and clicks of a dialogue's window */
	static final String KEYS = "hzTalkKeys";

	private final OStack st;
	/** The dialogues' names in lower case: their numbers; as they are written */
	private final Map<String, Integer> numbers = new HashMap<>();
	private final List<String> names = new ArrayList<>();
	private int dialogues, lines;
	private boolean once;

	private DialogueExport(OStack st) { this.st = st; }

	/** How many dialogues were made handlers and how many other lines were rewritten (0, 0: a stack without any) */
	static int[] toScripts(OStack st) {
		DialogueExport x = new DialogueExport(st);
		Set<OObject> all = new java.util.LinkedHashSet<>(); // (a behavior may be found twice)
		all.add(st);
		if (st.bgCacheList != null) for (OBackground bg : st.bgCacheList) { all.add(bg); all.addAll(bg.partsList); }
		if (st.cdCacheList != null) for (OCard cd : st.cdCacheList) { all.add(cd); all.addAll(cd.partsList); }
		if (st.behaviors != null) all.addAll(st.behaviors);
		for (OObject o : all) if (o.scriptList != null) for (DialogueScript d : DialogueScript.of(o.scriptList)) x.number(d.name);
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			String was = String.join("\n", o.scriptList), now = x.rewrite(o.scriptList, o.objectType + " " + o.id + "/");
			if (now.equals(was)) continue;
			o.setScript(now);
			if (o instanceof OCardBase cb) cb.changed = true;
		}
		if (x.dialogues + x.lines == 0) return new int[2];
		String own = st.scriptList == null ? "" : String.join("\n", st.scriptList);
		st.setScript(own + (own.isBlank() ? "" : "\n\n") + x.handlers());
		if (st.cdCacheList != null && !st.cdCacheList.isEmpty()) {
			OCard first = st.cdCacheList.get(0);
			OButton b = new OButton(first, first.newPartId());
			first.partsList.add(b);
			first.btnList.add(b);
			b.setRect(0, 0, 10, 10);
			b.setName(KEYS);
			b.setVisible(false);
			b.setScript(FRONT);
			first.changed = true;
		}
		st.changed = true;
		return new int[] {x.dialogues, x.lines};
	}

	/** Whether the stack's script has the handlers (actionHeld then asks whether an action is a dialogue's) */
	static boolean in(OStack st) { return st.scriptList != null && st.scriptList.contains("function hzTalkMutes pName"); }

	/** How many dialogues these objects' scripts have, and how many lines that start, advance or stop one or ask about it: what
	 *  HyperCard's export says */
	static int[] count(Iterable<? extends OObject> all) {
		int[] n = new int[2];
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			boolean[] talk = new boolean[o.scriptList.size()];
			for (DialogueScript d : DialogueScript.of(o.scriptList)) {
				n[0]++;
				for (int i = d.first; i <= d.last && i < talk.length; i++) talk[i] = true;
			}
			DialogueExport x = new DialogueExport(null);
			for (int i = 0; i < talk.length; i++) if (!talk[i]) x.line(o.scriptList.get(i), null);
			n[1] += x.lines;
		}
		return n;
	}

	private int number(String name) {
		return numbers.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> { names.add(name); return names.size(); });
	}

	// ------------------------------------------------------------------------------------------------ the lines of a script

	/** One script with its dialogues as handlers and its lines about them OpenXTalk's; where: the object, for the [once] marks */
	private String rewrite(ArrayList<String> script, String where) {
		List<DialogueScript> all = DialogueScript.of(script);
		List<String> out = new ArrayList<>();
		Set<String> had = new java.util.HashSet<>();
		int next = 0;
		for (int i = 0; i < script.size(); i++) {
			if (next < all.size() && all.get(next).first == i) {
				DialogueScript d = all.get(next++);
				i = d.last;
				// (HyperZebra plays the first of two by one name)
				if (d.name.isEmpty() || !had.add(d.name.toLowerCase(Locale.ROOT))) { out.add("-- (a dialogue HyperZebra does not play was left out here: " + lit(d.name) + ")"); continue; }
				new Handler(d, where, out).write();
				dialogues++;
				continue;
			}
			String line = script.get(i);
			// (a statement that goes on in the next line: one line)
			if (line.toLowerCase(Locale.ROOT).contains("dialogue") && !line.stripLeading().startsWith("--"))
				while (i + 1 < script.size() && (line.stripTrailing().endsWith("¬") || line.stripTrailing().endsWith("\\"))) {
					String head = line.stripTrailing();
					line = head.substring(0, head.length() - 1).stripTrailing() + " " + script.get(++i).strip();
				}
			out.add(line(line, null));
		}
		return String.join("\n", out);
	}

	/** One line for the tests, outside a dialogue */
	static String rewrite(String line) { return new DialogueExport(null).line(line, null); }
	/** A whole script for the tests */
	static String script(String script) {
		ArrayList<String> l = new ArrayList<>(List.of(script.split("\n", -1)));
		DialogueExport x = new DialogueExport(null);
		for (DialogueScript d : DialogueScript.of(l)) x.number(d.name);
		return x.rewrite(l, "");
	}

	private static final Set<String> CHUNKS = Set.of("char", "character", "word", "item", "line", "paragraph", "sentence", "token", "byte"),
		BEFORE_CHUNK = Set.of("each", "the", "last", "first", "second", "third", "middle", "any"),
		AFTER_VARIABLE = Set.of(")", "]", "[", ",", "&", "&&", "+", "-", "*", "/", "^", "=", "<", ">", "≠", "≤", "≥", "is", "contains", "mod", "div",
			"and", "or", "in", "into", "before", "after", "then", "else", "to", "with", "by", "from", "down", "times", "as", "at", "for", "until", "while");
	private static final Map<String, String> ASKED = Map.of("currentdialogue", "name", "dialogueauto", "auto", "dialogueskip", "skip", "dialoguelog", "log");

	/** A line with its words about dialogues rewritten; inside: the handler a dialogue became (its exit dialogue), or null */
	private String line(String line, String inside) {
		line = speed(line);
		if (!line.toLowerCase(Locale.ROOT).contains("dialogue")) return line;
		List<TweenExport.Word> w = TweenExport.words(line);
		boolean any = false;
		// the statements: at the start, after then or else
		for (int i = w.size() - 1; i >= 0; i--) {
			if (!(i == 0 || w.get(i).depth() == 0 && (w.get(i - 1).text().equals("then") || w.get(i - 1).text().equals("else")))) continue;
			int end = i + 1;
			while (end < w.size() && !(w.get(end).depth() == 0 && w.get(end).text().equals("else"))) end++;
			String now = statement(line, w.subList(i, end), inside);
			if (now == null) continue;
			any = true;
			line = line.substring(0, w.get(i).start()) + now + line.substring(w.get(end - 1).end());
		}
		// the values in what is there now: the currentDialogue, the dialogueAuto …
		w = TweenExport.words(line);
		for (int i = w.size() - 2; i >= 0; i--) {
			String key = ASKED.get(w.get(i + 1).text());
			if (key == null || !w.get(i).text().equals("the")) continue;
			any = true;
			line = line.substring(0, w.get(i).start()) + "hzTalkGet(\"" + key + "\")" + line.substring(w.get(i + 1).end());
		}
		if (any) lines++;
		return line;
	}

	/** The revealSpeed (a game's speed of the text) as a property of the field's own, that the dialogues read */
	private String speed(String line) {
		if (numbers.isEmpty() || !line.toLowerCase(Locale.ROOT).contains("revealspeed")) return line;
		List<TweenExport.Word> w = TweenExport.words(line);
		for (int i = w.size() - 2; i >= 0; i--)
			if (w.get(i).text().equals("revealspeed") && TweenExport.at(w, i + 1).equals("of") && (i == 0 || Set.of("the", "set").contains(w.get(i - 1).text())))
				line = line.substring(0, w.get(i).start()) + "hzRevealSpeed" + line.substring(w.get(i).end());
		return line;
	}

	private String statement(String s, List<TweenExport.Word> w, String inside) {
		int n = w.size();
		String first = TweenExport.at(w, 0), second = TweenExport.at(w, 1);
		if (first.equals("exit") && second.equals("dialogue")) return inside == null || n > 2 ? null : "exit " + inside;
		if (first.equals("set")) {
			int at = second.equals("the") ? 2 : 1;
			String key = ASKED.get(TweenExport.at(w, at));
			if (key == null || key.equals("name") || !TweenExport.at(w, at + 1).equals("to") || at + 2 >= n) return null;
			return "hzTalkSet \"" + key + "\", " + TweenExport.value(s, w, at + 2, n);
		}
		if (!second.equals("dialogue")) return null;
		switch (first) {
			case "stop": return n == 2 ? "hzTalkStop" : null;
			case "advance":
				if (n == 2) return "hzTalkAdvance";
				return n >= 5 && TweenExport.at(w, 2).equals("with") && TweenExport.at(w, 3).equals("choice") ? "hzTalkAdvance " + TweenExport.value(s, w, 4, n) : null;
			case "start": { String[] r = request(s, w); return r == null ? null : "hzTalkStart " + r[0] + ", the long id of me" + r[1]; }
			default: return null;
		}
	}

	/** start dialogue name [with …] [in panel … | in field …]: "name, panel, field" and ", value, value" (DialogueWords.request) */
	private static String[] request(String s, List<TweenExport.Word> w) {
		int n = w.size(), with = -1, in = -1;
		for (int k = 2; k < n; k++) {
			if (w.get(k).depth() != 0) continue;
			String t = TweenExport.at(w, k);
			if (t.equals("with") && with < 0 && in < 0) with = k;
			else if (t.equals("in") && k + 2 < n && (TweenExport.at(w, k + 1).equals("panel") || fieldWord(TweenExport.at(w, k + 1))
				|| cardWord(TweenExport.at(w, k + 1)) && fieldWord(TweenExport.at(w, k + 2)))) in = k;
		}
		int end = in >= 0 ? in : n, nameEnd = with >= 0 ? with : end;
		if (nameEnd <= 2 || with >= 0 && with + 1 >= end) return null;
		String panel = "empty", field = "empty";
		if (in >= 0) {
			if (TweenExport.at(w, in + 1).equals("panel")) panel = TweenExport.value(s, w, in + 2, n);
			else field = "the long id of " + TweenExport.span(s, w, in + 1, n);
		}
		return new String[] {TweenExport.value(s, w, 2, nameEnd) + ", " + panel + ", " + field, with >= 0 ? values(s, w, with + 1, end) : ""};
	}
	private static boolean fieldWord(String w) { return w.equals("field") || w.equals("fld"); }
	private static boolean cardWord(String w) { return w.equals("card") || w.equals("cd") || w.equals("background") || w.equals("bkgnd") || w.equals("bg"); }

	/** Values with commas between them as parameters, each after a comma */
	private static String values(String s, List<TweenExport.Word> w, int from, int to) {
		StringBuilder b = new StringBuilder();
		int start = from;
		for (int k = from; k <= to; k++) {
			if (k < to && !(w.get(k).depth() == 0 && TweenExport.at(w, k).equals(","))) continue;
			if (k > start) b.append(", ").append(TweenExport.value(s, w, start, k));
			start = k + 1;
		}
		return b.toString();
	}

	/** A text as OpenXTalk writes it: quotes and line breaks joined in */
	static String lit(String text) {
		if (text.isEmpty()) return "empty";
		List<String> parts = new ArrayList<>();
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c != '"' && c != '\n') { b.append(c); continue; }
			if (b.length() > 0) { parts.add("\"" + b + "\""); b.setLength(0); }
			parts.add(c == '"' ? "quote" : "return");
		}
		if (b.length() > 0) parts.add("\"" + b + "\"");
		return String.join(" & ", parts);
	}

	// ------------------------------------------------------------------------------------------------ one dialogue

	private final class Handler {
		final DialogueScript d;
		final String where, name;
		final List<String> out;
		final DialogueScript.Row[] rows;
		int choices;

		Handler(DialogueScript d, String where, List<String> out) {
			this.d = d;
			this.where = where;
			this.out = out;
			name = "hzTalk_" + number(d.name);
			rows = new DialogueScript.Row[d.code.size()];
			for (DialogueScript.Row r : d.rows) rows[r.line] = r;
		}

		void write() {
			out.add("-- dialogue " + lit(d.name));
			List<String> given = new ArrayList<>();
			for (String p : d.parameters) given.add(chunk(p) ? "hz_" + p : p);
			out.add("on " + name + (given.isEmpty() ? "" : " " + String.join(", ", given)));
			put(1, "hzTalkBegin the long id of me");
			d.steps(); // (the mistakes in the writing)
			if (!d.problems.isEmpty()) {
				DialogueScript.Problem p = d.problems.get(0);
				put(1, "throw " + lit("The dialogue " + d.name + " cannot be read at line " + (p.line() + 1) + ": " + p.error().getMessage()));
			}
			else range(d.first + 1, d.rows.isEmpty() ? d.first : d.rows.get(d.rows.size() - 1).line, 1);
			out.add("end " + name);
		}

		private void put(int depth, String line) { out.add("  ".repeat(depth) + line); }
		private boolean chunk(String p) {
			return CHUNKS.contains(p.toLowerCase(Locale.ROOT));
		}
		/** A line of the dialogue, or an expression: a parameter named item, word, line … by another name (the converter renames
		 *  such a variable in the whole stack, item 1 of x with it); its words about dialogues OpenXTalk's */
		private String mine(String text) { return mine(text, null); }
		private String mine(String text, String inside) {
			for (String p : d.parameters) {
				if (!chunk(p)) continue;
				List<TweenExport.Word> w = TweenExport.words(text);
				for (int i = w.size() - 1; i >= 0; i--) {
					if (!w.get(i).text().equals(p.toLowerCase(Locale.ROOT)) || i > 0 && BEFORE_CHUNK.contains(w.get(i - 1).text())) continue;
					// (item 2 of x, word k of x: what comes after it is a number)
					String next = TweenExport.at(w, i + 1);
					if (!next.isEmpty() && !AFTER_VARIABLE.contains(next) || next.equals("-") && TweenExport.at(w, i + 3).equals("of")) continue;
					text = text.substring(0, w.get(i).start()) + "hz_" + p + text.substring(w.get(i).end());
				}
			}
			return line(text, inside);
		}
		/** After what waits: the dialogue may be no more. The result, not a function: then the result is empty for what comes next
		 *  (a block: OpenXTalk gives the else on the next line to a one-line if before it) */
		private void over(int depth) {
			put(depth, "if the result is \"over\" then");
			put(depth + 1, "exit " + name);
			put(depth, "end if");
		}

		private void range(int from, int to, int depth) {
			for (int i = from; i <= to; i++) {
				DialogueScript.Row r = rows[i];
				if (r == null) continue;
				switch (r.kind) {
					case SAY: i = say(i, to, depth); break;
					case CHOOSE: i = choose(i, to, depth); break;
					case JUMP: {
						String all = "x with " + r.with;
						List<TweenExport.Word> w = TweenExport.words(all);
						put(depth, "hzTalkNext " + lit(r.code) + ", empty, empty" + (r.with.isEmpty() ? "" : mine(values(all, w, 2, w.size()))));
						put(depth, "exit " + name);
						break;
					}
					case RUN: i = statement(i, to, depth); break;
					default: break; // (a note; what goes on was read with its first line)
				}
			}
		}

		/** The text with its values joined in: the base of the rubies */
		private String text(DialogueScript.Words words) {
			if (words == null) return "empty";
			StringBuilder b = new StringBuilder(words.pieces.get(0));
			for (int i = 0; i < words.expressions.size(); i++) b.append((char) (0xE000 + i)).append(words.pieces.get(i + 1));
			String base = DialogueScript.plain(b.toString());
			List<String> parts = new ArrayList<>();
			int from = 0;
			for (int i = 0; i <= base.length(); i++) {
				int at = i < base.length() ? base.charAt(i) - 0xE000 : -1;
				boolean value = at >= 0 && at < words.expressions.size();
				if (i < base.length() && !value) continue;
				if (i > from) parts.add(lit(base.substring(from, i)));
				if (value) parts.add("(" + mine(words.expressions.get(at), null) + ")");
				from = i + 1;
			}
			return parts.isEmpty() ? "empty" : String.join(" & ", parts);
		}

		/** The mark of a line with [once] */
		private String mark(DialogueScript.Row r) { once = true; return "\"" + DialogueScript.print(where + d.mark(r)) + "\""; }

		/** The conditions a line or a choice comes under: the depth of what is inside them (one more when there are any) */
		private int when(DialogueScript.Row r, int depth) {
			if (r.condition == null && !r.once) return depth;
			String first = r.once ? "hzTalkFirst(" + mark(r) + ")" : "", when = r.condition == null ? "" : "(" + mine(r.condition, null) + ")";
			put(depth, "if " + first + (first.isEmpty() || when.isEmpty() ? "" : " and ") + when + " then");
			return depth + 1;
		}

		private int say(int i, int to, int depth) {
			DialogueScript.Row r = rows[i];
			int last = i;
			for (int k = i + 1; k <= to; k++) {
				DialogueScript.Row m = rows[k];
				if (m == null || m.kind == DialogueScript.Kind.BLANK || m.kind == DialogueScript.Kind.COMMENT) continue;
				if (m.kind != DialogueScript.Kind.MORE) break;
				last = k;
			}
			List<DialogueScript.Step> steps = d.steps();
			int k = 0;
			while (!(steps.get(k).op == DialogueScript.Op.SAY && steps.get(k).row == r)) k++;
			DialogueScript.Words words = steps.get(k++).words;
			// (its choices come by themselves as it is all out, also past the end of an if)
			for (int guard = steps.size(); guard > 0 && k < steps.size() && steps.get(k).op == DialogueScript.Op.GO; guard--) k = steps.get(k).to;
			boolean asks = k < steps.size() && steps.get(k).op == DialogueScript.Op.CHOOSE;
			int in = when(r, depth);
			put(in, "hzTalkSay " + text(r.name) + ", " + lit(r.face) + ", " + text(words) + ", " + asks + ", \""
				+ DialogueScript.print((r.name == null ? "" : r.name.key()) + ":" + words.key()) + "\", " + (r.once ? mark(r) : "empty") + ", "
				+ (r.voice == null ? "empty" : "(" + mine(r.voice, null) + ")"));
			over(in);
			if (in > depth) put(depth, "end if");
			return last;
		}

		private int choose(int i, int to, int depth) {
			List<DialogueScript.Row> options = new ArrayList<>();
			List<int[]> bodies = new ArrayList<>();
			int inner = 0, end = to;
			for (int k = i + 1; k <= to; k++) {
				DialogueScript.Row r = rows[k];
				if (r == null) continue;
				if (r.kind == DialogueScript.Kind.CHOOSE) inner++;
				else if (r.kind == DialogueScript.Kind.END_CHOOSE && inner-- == 0) { end = k; break; }
				else if (r.kind == DialogueScript.Kind.OPTION && inner == 0) {
					if (!bodies.isEmpty()) bodies.get(bodies.size() - 1)[1] = k - 1;
					options.add(r);
					bodies.add(new int[] {k + 1, to});
				}
			}
			bodies.get(bodies.size() - 1)[1] = end - 1;
			String taken = "hzChoice" + ++choices;
			// (none of them may be there: then they are looked at again as the player goes on from the line before)
			put(depth, "put -1 into " + taken);
			put(depth, "repeat while " + taken + " is -1");
			put(depth + 1, "hzTalkAsk");
			for (int k = 0; k < options.size(); k++) {
				DialogueScript.Row r = options.get(k);
				int in = when(r, depth + 1);
				put(in, "hzTalkOption " + (k + 1) + ", " + text(r.text) + ", " + (r.enabled == null ? "true" : "(" + mine(r.enabled, null) + ")") + ", " + r.cancel + ", " + (r.once ? mark(r) : "empty"));
				if (in > depth + 1) put(depth + 1, "end if");
			}
			put(depth + 1, "hzTalkChoose");
			put(depth + 1, "put the result into " + taken);
			put(depth, "end repeat");
			put(depth, "if " + taken + " is \"over\" then");
			put(depth + 1, "exit " + name);
			put(depth, "end if");
			for (int k = 0; k < options.size(); k++) {
				put(depth, (k == 0 ? "if " : "else if ") + taken + " is " + (k + 1) + " then");
				range(bodies.get(k)[0], bodies.get(k)[1], depth + 1);
			}
			put(depth, "end if");
			return end;
		}

		/** The statement on line i with the block it starts; the last line it has (as DialogueScript.statement) */
		private int statement(int i, int to, int depth) {
			String text = d.code.get(i);
			List<TweenExport.Word> w = TweenExport.words(text);
			String word = TweenExport.at(w, 0);
			try {
				switch (word) {
					case "if": {
						TTalk.IfStructure s = TTalk.ifStructure(d.code, i, to);
						branches(s, depth, "if ");
						return s.endLine;
					}
					case "repeat": {
						int end = TTalk.findEndRepeat(null, d.code, i, to);
						put(depth, mine(text.strip(), name));
						range(i + 1, end - 1, depth + 1);
						put(depth, "end repeat");
						return end;
					}
					case "switch": return lines(i, TTalk.findEndSwitch(d.code, i, to), depth);
					case "try": return lines(i, TTalk.findEndTry(d.code, i, to), depth);
					case "create": if (TweenExport.at(w, 1).equals("closure")) return lines(i, TalkClosure.endLine(d.code, i, to), depth);
						// (else a create of one line)
					default: one(text, depth); return i;
				}
			}
			catch (xTalkException e) { put(depth, "throw " + lit(String.valueOf(e.getMessage()))); return i; }
		}
		/** A block with no talk in it, as it is */
		private int lines(int from, int to, int depth) {
			for (int i = from; i <= to; i++) if (rows[i] != null && rows[i].kind == DialogueScript.Kind.RUN) put(depth, mine(d.code.get(i).strip(), name));
			return to;
		}

		/** An if: each branch a block */
		private void branches(TTalk.IfStructure s, int depth, String head) throws xTalkException {
			for (TTalk.IfBranch b : s.branches) {
				put(depth, b.condition == null ? "else" : head + mine(b.condition.strip(), null) + " then");
				head = "else if ";
				if (b.nested != null) branches(b.nested, depth + 1, "if ");
				else if (b.inlineScript != null) inline(b.inlineScript.strip(), depth + 1);
				else range(b.bodyStart, b.bodyEnd, depth + 1);
			}
			put(depth, "end if");
		}
		private void inline(String text, int depth) throws xTalkException {
			if (text.isEmpty()) return;
			if (TweenExport.at(TweenExport.words(text), 0).equals("if")) {
				ArrayList<String> alone = new ArrayList<>(List.of(text));
				branches(TTalk.ifStructure(alone, 0, 0), depth, "if ");
			}
			else one(text, depth);
		}

		/** One statement: a wait or a start dialogue is the dialogue's */
		private void one(String text, int depth) {
			text = text.strip();
			List<TweenExport.Word> w = TweenExport.words(text);
			int n = w.size();
			String first = TweenExport.at(w, 0), second = TweenExport.at(w, 1);
			if (first.equals("start") && second.equals("dialogue")) {
				String[] r = request(text, w);
				if (r == null) { put(depth, "throw " + lit("Use start dialogue \"name\" [with <values>] [in panel \"name\"]")); return; }
				put(depth, mine("hzTalkNext " + r[0] + r[1], null));
				put(depth, "exit " + name);
				return;
			}
			// (exit to HyperCard: the handler that plays the dialogues would not hear of it)
			if (first.equals("exit") && second.equals("to")) { put(depth, "hzTalkStop"); put(depth, "exit " + name); return; }
			if (!first.equals("wait") || n < 2) { put(depth, mine(text, name)); return; }
			if (n > 3 && TweenExport.at(w, n - 1).equals("messages") && TweenExport.at(w, n - 2).equals("with")) n -= 2;
			if (second.equals("until") || second.equals("while")) {
				put(depth, "repeat " + second + " " + mine(TweenExport.span(text, w, 2, n), null));
				put(depth + 1, "hzTalkLook");
				over(depth + 1);
				put(depth, "end repeat");
				return;
			}
			int from = second.equals("for") ? 2 : 1;
			double unit = TweenExport.unit(TweenExport.at(w, n - 1));
			int to = unit > 0 ? n - 1 : n;
			put(depth, mine("hzTalkWait " + TweenExport.time(text, w, from, to, unit > 0 ? unit : 1000.0 / 60), null));
			over(depth);
		}
	}

	// ------------------------------------------------------------------------------------------------ the stack's handlers

	/** The handlers of the stack's script with what is this stack's own: its dialogues' names, its keys, its windows' speeds */
	private String handlers() {
		StringBuilder b = new StringBuilder(HANDLERS).append(once ? ONCE : NEVER);
		b.append("-- the handler of a dialogue by its name, and its name as it is written\nfunction hzTalkHandler pName\n  switch pName\n");
		for (int i = 0; i < names.size(); i++)
			b.append("    case ").append(lit(names.get(i))).append("\n      return \"hzTalk_").append(i + 1).append("\" & return & ").append(lit(names.get(i))).append('\n');
		b.append("  end switch\n  return empty\nend hzTalkHandler\n");
		b.append("-- what a key does to a dialogue (the stack's actions)\nfunction hzTalkAction pCode\n  switch pCode\n");
		Map<String, String> actions = new LinkedHashMap<>();
		Map<String, InputActions.Action> all = InputActions.of(st);
		for (String n : new String[] {"ok", "up", "left", "down", "right", "cancel"}) {
			InputActions.Action a = all.get(n);
			if (a != null) for (InputActions.Binding k : a.bindings) if (k.kind == InputActions.KEY) actions.putIfAbsent(Integer.toString(TUtil.KEYS_DOWN_CODES[k.a]), n);
		}
		actions.forEach((code, n) -> b.append("    case ").append(code).append("\n      return \"").append(n).append("\"\n"));
		b.append("  end switch\n  return empty\nend hzTalkAction\n");
		b.append("-- the characters a second of a window's text, the milliseconds more after 。 and after 、\nfunction hzTalkSpeed pCard, pWindow\n  switch pCard & comma & pWindow\n");
		int card = 0;
		if (st.cdCacheList != null) for (OCard cd : st.cdCacheList) {
			card++;
			List<OCardBase> owners = cd.bg == null ? List.of(cd) : List.of(cd, cd.bg);
			for (OCardBase o : owners) for (OPanel p : o.panelList) for (OField f : o.fldList) {
				if (f.panelId != p.id || !f.name.equalsIgnoreCase("Text")) continue;
				Map<Character, Double> pauses = Reveals.pauses(f.revealPause);
				String speed = Tweens.text(f.revealSpeed > 0 ? f.revealSpeed : 30) + "," + Math.round(pauses.getOrDefault('。', 0.0) * 1000) + "," + Math.round(pauses.getOrDefault('、', 0.0) * 1000);
				if (!speed.equals(SPEED)) b.append("    case ").append(lit(card + "," + p.name)).append("\n      return \"").append(speed).append("\"\n");
			}
		}
		return b.append("  end switch\n  return \"" + SPEED + "\"\nend hzTalkSpeed").toString();
	}
	private static final String SPEED = "30,300,100";

	/**
	 * What plays the dialogues in OpenXTalk. sTalk has the one that plays (or is about to): name, me (the object whose script it
	 * is in), panel, field; card (the one it was last on), box (its panel's long id), up (its window shows); who, words, shown
	 * (how many characters), state (talk, choosing, waiting), next (the mark to go on), point; option[n]; queued (the one that
	 * comes after it); over (it has been stopped, or another came); busy (its handler waits); acts (what the player and
	 * advance dialogue did, a line each); held and muted (the keys); auto, skip, read, log.
	 */
	static final String HANDLERS = """
		-- dialogues, carried from HyperZebra (dialogue "…" … end dialogue; HyperZebra's tools/oxt-export): each is a handler
		-- hzTalk_1, hzTalk_2 … that waits with messages while its line is shown
		local sTalk
		on hzTalkStart pName, pPanel, pField, pFrom
		  put hzTalkNew(pName, pPanel, pField) into tNew
		  put pFrom into tNew["me"]
		  repeat with i = 5 to the paramCount
		    put param(i) into tNew["value"][i - 4]
		  end repeat
		  if sTalk["name"] is not empty then
		    put true into sTalk["over"]
		    if tNew["panel"] is not sTalk["panel"] or tNew["field"] is not sTalk["field"] then hzTalkAway
		  end if
		  put tNew into sTalk["queued"]
		  put tNew["name"] into sTalk["name"]
		  put "starting" into sTalk["state"]
		  put false into sTalk["begun"]
		  put empty into sTalk["acts"]
		  hzTalkSoon
		end hzTalkStart
		-- => and a start dialogue in a dialogue: in the same window unless it says another
		on hzTalkNext pName, pPanel, pField
		  if hzTalkOver() then exit hzTalkNext
		  put hzTalkNew(pName, pPanel, pField) into tNew
		  if pPanel is empty and pField is empty then
		    put sTalk["panel"] into tNew["panel"]
		    put sTalk["field"] into tNew["field"]
		  else if tNew["panel"] is not sTalk["panel"] or tNew["field"] is not sTalk["field"] then
		    hzTalkAway
		  end if
		  put sTalk["me"] into tNew["me"]
		  repeat with i = 4 to the paramCount
		    put param(i) into tNew["value"][i - 3]
		  end repeat
		  put tNew into sTalk["queued"]
		end hzTalkNext
		function hzTalkNew pName, pPanel, pField
		  put hzTalkHandler(word 1 to -1 of pName) into tFound
		  if tFound is empty then throw "There is no dialogue named " & pName
		  put line 1 of tFound into tNew["handler"]
		  put line 2 to -1 of tFound into tNew["name"]
		  if pPanel is empty then
		    put "Dialogue" into tNew["panel"]
		  else
		    put pPanel into tNew["panel"]
		  end if
		  put pField into tNew["field"]
		  return tNew
		end hzTalkNew
		on hzTalkSoon
		  if sTalk["sent"] is true then exit hzTalkSoon
		  put true into sTalk["sent"]
		  send "hzTalkRun" to me in 0 milliseconds
		end hzTalkSoon
		-- one after another: the dialogue, the one it goes on to
		on hzTalkRun
		  put false into sTalk["sent"]
		  if sTalk["queued"]["handler"] is empty then exit hzTalkRun
		  if sTalk["busy"] is true then
		    -- (the one before is on its way out: its handler waits below this one)
		    put true into sTalk["sent"]
		    send "hzTalkRun" to me in 10 milliseconds
		    exit hzTalkRun
		  end if
		  put true into sTalk["busy"]
		  repeat while sTalk["queued"]["handler"] is not empty
		    put sTalk["queued"] into tNow
		    delete variable sTalk["queued"]
		    put tNow["name"] into sTalk["name"]
		    put tNow["me"] into sTalk["me"]
		    put tNow["panel"] into sTalk["panel"]
		    put tNow["field"] into sTalk["field"]
		    put "starting" into sTalk["state"]
		    put false into sTalk["over"]
		    put the short id of this card into sTalk["card"]
		    put tNow["handler"] into tHandler
		    put tNow["me"] into tTo
		    put empty into tFailed
		    try
		      dispatch tHandler to tTo with tNow["value"][1], tNow["value"][2], tNow["value"][3], tNow["value"][4], tNow["value"][5], tNow["value"][6], tNow["value"][7], tNow["value"][8]
		      if it is "unhandled" then
		        dispatch tHandler to this card with tNow["value"][1], tNow["value"][2], tNow["value"][3], tNow["value"][4], tNow["value"][5], tNow["value"][6], tNow["value"][7], tNow["value"][8]
		        if it is "unhandled" then put "There is no dialogue named " & tNow["name"] into tFailed
		      end if
		    catch tError
		      put tError into tFailed
		    end try
		    if tFailed is not empty then
		      put false into sTalk["busy"]
		      hzTalkEnd
		      throw tFailed
		    end if
		    if sTalk["over"] is true or sTalk["queued"]["handler"] is not empty then next repeat
		    put sTalk["name"] into tName
		    put sTalk["me"] into tTo
		    hzTalkEnd
		    dispatch "dialogueDone" to tTo with tName
		  end repeat
		  put false into sTalk["busy"]
		end hzTalkRun
		-- the first line of each dialogue: the object whose script it is in
		on hzTalkBegin pMe
		  put pMe into sTalk["me"]
		end hzTalkBegin
		on hzTalkEnd
		  put empty into sTalk["name"]
		  put true into sTalk["over"]
		  hzTalkAway
		end hzTalkEnd
		on hzTalkStop
		  if sTalk["name"] is empty then exit hzTalkStop
		  delete variable sTalk["queued"]
		  hzTalkEnd
		end hzTalkStop
		-- whether the dialogue is no more: stopped, another one started, or a card without its script or its window
		function hzTalkOver
		  if sTalk["over"] is true then return true
		  if the short name of me is not among the lines of the openStacks then
		    -- (its stack was closed)
		    hzTalkStop
		    return true
		  end if
		  if the short id of this card is not sTalk["card"] then
		    put the short id of this card into sTalk["card"]
		    put (sTalk["up"] is true) into tShown
		    hzTalkAway
		    if not hzTalkThere(sTalk["me"]) then
		      hzTalkEnd
		    else if sTalk["state"] is not "starting" then
		      if hzTalkFind() is not empty then
		        hzTalkEnd
		      else if tShown then
		        hzTalkDraw
		        hzTalkShow
		      end if
		    end if
		  end if
		  return sTalk["over"]
		end hzTalkOver
		-- whether the object is the stack, the card shown or on it
		function hzTalkThere pObject
		  if word 1 of pObject is "stack" then return true
		  if word 1 of pObject is "card" then return word 3 of pObject is the short id of this card
		  return value("there is a" && word 1 to 3 of pObject && "of this card")
		end hzTalkThere
		-- the window on the card shown: empty, or what is missing
		function hzTalkFind
		  put empty into sTalk["box"]
		  if sTalk["field"] is not empty then
		    if hzTalkThere(sTalk["field"]) then return empty
		    return "The field of the dialogue is not on this card"
		  end if
		  put sTalk["panel"] into tPanel
		  if there is not a group tPanel of this card then return "There is no panel " & tPanel & " for the dialogue on this card. Make one with Objects > New Dialogue Window"
		  if there is not a field "Text" of group tPanel of this card then return "The panel " & tPanel & " has no field " & quote & "Text" & quote
		  put the long id of group tPanel of this card into sTalk["box"]
		  if sTalk["was"]["box"] is not sTalk["box"] then hzTalkRemember
		  return empty
		end hzTalkFind
		-- how the author left the window's parts
		on hzTalkRemember
		  delete variable sTalk["was"]
		  put sTalk["box"] into sTalk["was"]["box"]
		  repeat for each line tName in hzTalkNames()
		    put hzTalkPart(word 1 of tName, word 2 to -1 of tName) into tPart
		    if tPart is empty then next repeat
		    put the visible of tPart into sTalk["was"][tName]["shown"]
		    if tName contains "Choice" then
		      put the label of tPart into sTalk["was"][tName]["label"]
		      if sTalk["was"][tName]["label"] is empty then put the short name of tPart into sTalk["was"][tName]["label"]
		      put the enabled of tPart into sTalk["was"][tName]["enabled"]
		      put the hilite of tPart into sTalk["was"][tName]["hilite"]
		    end if
		  end repeat
		end hzTalkRemember
		function hzTalkNames
		  put "field Name" & return & "field Next" & return & "button Face" into tNames
		  repeat with i = 1 to 8
		    put return & "button Choice" && i after tNames
		  end repeat
		  return tNames
		end hzTalkNames
		on hzTalkNeed
		  put hzTalkFind() into tMissing
		  if tMissing is not empty then throw tMissing
		end hzTalkNeed
		-- a part of the window by its kind and its name: its long id, or empty
		function hzTalkPart pKind, pName
		  if sTalk["box"] is empty then return empty
		  put pKind && quote & pName & quote && "of" && sTalk["box"] into tPart
		  if value("there is a" && tPart) then return value("the long id of" && tPart)
		  return empty
		end hzTalkPart
		on hzTalkVisible pPart, pShows
		  if pPart is empty then exit hzTalkVisible
		  if the visible of pPart is not pShows then set the visible of pPart to pShows
		end hzTalkVisible
		on hzTalkLetters
		  put sTalk["field"] into tText
		  if tText is empty then put hzTalkPart("field", "Text") into tText
		  if tText is empty then exit hzTalkLetters
		  put sTalk["words"] into tWords
		  put sTalk["shown"] into tCount
		  if tCount is empty then
		    set the text of tText to tWords
		  else
		    set the text of tText to char 1 to tCount of tWords
		  end if
		end hzTalkLetters
		-- the window as it is now: the name, the text, the mark, the choices
		on hzTalkDraw
		  lock screen
		  hzTalkLetters
		  if sTalk["box"] is not empty then
		    put hzTalkPart("field", "Name") into tPart
		    if tPart is not empty and sTalk["who"] is not empty then set the text of tPart to sTalk["who"]
		    hzTalkVisible tPart, (sTalk["who"] is not empty)
		    hzTalkVisible hzTalkPart("field", "Next"), (sTalk["next"] is true)
		    hzTalkVisible hzTalkPart("button", "Face"), false
		    repeat with i = 1 to 8
		      put hzTalkPart("button", "Choice" && i) into tPart
		      if tPart is empty then next repeat
		      put (sTalk["state"] is "choosing" and i <= sTalk["count"]) into tThere
		      if tThere then
		        set the label of tPart to sTalk["option"][i]["words"]
		        set the enabled of tPart to sTalk["option"][i]["enabled"]
		        set the hilite of tPart to (i is sTalk["point"])
		      end if
		      hzTalkVisible tPart, tThere
		    end repeat
		  end if
		  unlock screen
		end hzTalkDraw
		on hzTalkShow
		  if sTalk["box"] is not empty then
		    hzTalkVisible sTalk["box"], true
		    if sTalk["up"] is not true then
		      put true into sTalk["up"]
		      -- (what is held as the window comes is not for it)
		      put the keysDown into sTalk["held"]
		      put empty into sTalk["muted"]
		      insert the script of button "hzTalkKeys" of card 1 of me into front
		    end if
		  else if sTalk["field"] is not empty and sTalk["up"] is not true then
		    put true into sTalk["up"]
		    put the keysDown into sTalk["held"]
		    put empty into sTalk["muted"]
		    insert the script of button "hzTalkKeys" of card 1 of me into front
		  end if
		end hzTalkShow
		-- the window goes; the keys held are the game's again once they were let go
		on hzTalkHide
		  if sTalk["box"] is not empty then hzTalkVisible sTalk["box"], false
		  if sTalk["up"] is true then
		    put false into sTalk["up"]
		    put sTalk["held"] into sTalk["muted"]
		    if sTalk["muted"] is empty then hzTalkKeysOut
		  end if
		end hzTalkHide
		on hzTalkKeysOut
		  if sTalk["up"] is not true then remove the script of button "hzTalkKeys" of card 1 of me from front
		end hzTalkKeysOut
		-- the window goes, emptied and as the author left it: nothing of the dialogue stays on the card
		on hzTalkAway
		  hzTalkHide
		  if sTalk["field"] is not empty then
		    put sTalk["field"] into tText
		    if there is a tText then
		      set the text of tText to empty
		    end if
		  else if sTalk["box"] is not empty then
		    put sTalk["box"] into tBox
		    if there is a tBox then
		      put hzTalkPart("field", "Text") into tPart
		      if tPart is not empty then set the text of tPart to empty
		      put hzTalkPart("field", "Name") into tPart
		      if tPart is not empty then set the text of tPart to empty
		      if sTalk["was"]["box"] is tBox then
		        repeat for each line tName in hzTalkNames()
		          put hzTalkPart(word 1 of tName, word 2 to -1 of tName) into tPart
		          if tPart is empty or sTalk["was"][tName]["shown"] is empty then next repeat
		          if tName contains "Choice" then
		            set the label of tPart to sTalk["was"][tName]["label"]
		            set the enabled of tPart to sTalk["was"][tName]["enabled"]
		            set the hilite of tPart to sTalk["was"][tName]["hilite"]
		          end if
		          hzTalkVisible tPart, sTalk["was"][tName]["shown"]
		        end repeat
		      end if
		    end if
		  end if
		  put empty into sTalk["box"]
		end hzTalkAway
		-- what comes next: an act of the player or of advance dialogue; "time" (the dialogueSkip, the dialogueAuto, pTime milliseconds
		-- from now); "over". pLine: a line that is all out, which the dialogueSkip and the dialogueAuto go on from
		function hzTalkAct pTime, pLine
		  put the milliseconds into tFrom
		  repeat forever
		    if hzTalkOver() then return "over"
		    if sTalk["acts"] is not empty then
		      put line 1 of sTalk["acts"] into tAct
		      delete line 1 of sTalk["acts"]
		      return tAct
		    end if
		    put pTime into tWait
		    if pLine then
		      if sTalk["skip"] is true then
		        put 50 into tWait
		      else if sTalk["auto"] is not empty then
		        put sTalk["auto"] * 1000 into tWait
		        -- (shown all at once: the time it takes to come out is there to read it)
		        if sTalk["slow"] > 0 then add sTalk["slow"] to tWait
		      end if
		    end if
		    if tWait is not empty then
		      put tFrom + tWait - the milliseconds into tWait
		      if tWait <= 0 then return "time"
		      wait min(16, tWait) milliseconds with messages
		    else
		      wait 16 milliseconds with messages
		    end if
		  end repeat
		end hzTalkAct
		on hzTalkPut pAct
		  if sTalk["acts"] is empty then
		    put pAct into sTalk["acts"]
		  else
		    put return & pAct after sTalk["acts"]
		  end if
		end hzTalkPut
		-- something new is shown: what the player did was for what was there before
		on hzTalkFresh
		  put empty into tKept
		  repeat for each line tAct in sTalk["acts"]
		    if word 1 of tAct is "press" or word 1 of tAct is "choice" then put tAct & return after tKept
		  end repeat
		  if tKept is not empty then delete char -1 of tKept
		  put tKept into sTalk["acts"]
		end hzTalkFresh
		-- a line: it comes out letter by letter and waits for the player (pAsks: its choices come as soon as it is all out)
		on hzTalkSay pWho, pFace, pWords, pAsks, pMark, pOnce, pVoice
		  if hzTalkOver() then return "over"
		  hzTalkNeed
		  if sTalk["skip"] is true and pMark is not among the lines of sTalk["read"] then put false into sTalk["skip"]
		  hzTalkLog pWho, pWords
		  hzTalkKeep pOnce
		  put sTalk["me"] into tTo
		  dispatch "dialogueLine" to tTo with pWho, pFace, pWords
		  if hzTalkOver() then return "over"
		  hzTalkNeed
		  put pWho into sTalk["who"]
		  put pWords into sTalk["words"]
		  put "talk" into sTalk["state"]
		  put false into sTalk["next"]
		  put 0 into sTalk["count"]
		  hzTalkFresh
		  put hzTalkPace() into tSpeed
		  put the number of chars of pWords into tAll
		  put (sTalk["skip"] is true) into tAtOnce
		  put 0 into sTalk["slow"]
		  if tAtOnce then
		    put empty into sTalk["shown"]
		    repeat with i = 1 to tAll
		      add hzTalkPause(char i of pWords, tSpeed) to sTalk["slow"]
		    end repeat
		  else
		    put min(1, tAll) into sTalk["shown"]
		  end if
		  hzTalkDraw
		  hzTalkShow
		  if pVoice is not empty and not tAtOnce then play pVoice
		  if not tAtOnce then
		    put the milliseconds into tFrom
		    put 0 into tDue
		    put min(1, tAll) into tCount
		    repeat while tCount < tAll
		      add hzTalkPause(char tCount of pWords, tSpeed) to tDue
		      put tFrom + tDue - the milliseconds into tLeft
		      if tLeft > 0 then
		        put hzTalkAct(tLeft, false) into tAct
		        if tAct is "over" then return "over"
		        if word 1 of tAct is "choice" then hzTalkAgain tAct
		        if tAct is "ok" or tAct is "press" or word 1 of tAct is "choice" then exit repeat
		        if tAct is not "time" then subtract hzTalkPause(char tCount of pWords, tSpeed) from tDue
		        if tAct is not "time" then next repeat
		      end if
		      add 1 to tCount
		      put tCount into sTalk["shown"]
		      if tLeft > -20 or tCount = tAll then hzTalkLetters
		    end repeat
		    put empty into sTalk["shown"]
		    hzTalkLetters
		  end if
		  if pMark is not among the lines of sTalk["read"] then put pMark & return after sTalk["read"]
		  if pAsks then return empty
		  hzTalkGoOn
		  if hzTalkOver() then return "over"
		  return empty
		end hzTalkSay
		-- an act that is for what comes next goes first in the line again
		on hzTalkAgain pAct
		  if sTalk["acts"] is empty then
		    put pAct into sTalk["acts"]
		  else
		    put pAct & return before sTalk["acts"]
		  end if
		end hzTalkAgain
		-- the characters a second (the revealSpeed, also as a script set it), the milliseconds more after 。 and after 、
		function hzTalkPace
		  put hzTalkSpeed(the number of this card, sTalk["panel"]) into tSpeed
		  put sTalk["field"] into tText
		  if tText is empty then put hzTalkPart("field", "Text") into tText
		  if tText is empty then return tSpeed
		  put the hzRevealSpeed of tText into tSet
		  if tSet is a number and tSet > 0 then put tSet into item 1 of tSpeed
		  return tSpeed
		end hzTalkPace
		function hzTalkPause pChar, pSpeed
		  put 1000 / item 1 of pSpeed into tTime
		  if pChar is return or pChar is among the chars of "。．｡.！？!?" then return tTime + item 2 of pSpeed
		  if pChar is among the chars of "、，､," then return tTime + item 3 of pSpeed
		  return tTime
		end hzTalkPause
		-- the mark, and the player's ok (a click, a key), the dialogueAuto's or the dialogueSkip's time, advance dialogue
		on hzTalkGoOn
		  put true into sTalk["next"]
		  hzTalkFresh
		  hzTalkVisible hzTalkPart("field", "Next"), true
		  repeat forever
		    put hzTalkAct(empty, true) into tAct
		    if tAct is "ok" and sTalk["skip"] is true then
		      put false into sTalk["skip"]
		      next repeat
		    end if
		    if tAct is among the items of "over,time,ok,press" then exit repeat
		    if word 1 of tAct is "choice" then throw "There is nothing to choose now"
		  end repeat
		  put false into sTalk["next"]
		end hzTalkGoOn
		on hzTalkAsk
		  put 0 into sTalk["asked"]
		  delete variable sTalk["list"]
		end hzTalkAsk
		on hzTalkOption pNumber, pWords, pEnabled, pCancel, pOnce
		  add 1 to sTalk["asked"]
		  put sTalk["asked"] into i
		  put pNumber into sTalk["list"][i]["number"]
		  put pWords into sTalk["list"][i]["words"]
		  put (pEnabled is true) into sTalk["list"][i]["enabled"]
		  put (pCancel is true) into sTalk["list"][i]["cancel"]
		  put pOnce into sTalk["list"][i]["once"]
		end hzTalkOption
		-- the choice taken by its number in the script; 0: none to show; "over"; -1: none, and the player went on (they are looked at again)
		on hzTalkChoose
		  if hzTalkOver() then return "over"
		  if sTalk["asked"] is 0 then
		    if sTalk["state"] is not "talk" then return 0
		    hzTalkGoOn
		    if hzTalkOver() then return "over"
		    put empty into sTalk["state"]
		    return -1
		  end if
		  hzTalkNeed
		  if sTalk["field"] is not empty then throw "A dialogue shown in a field cannot have choices"
		  repeat with i = 1 to sTalk["asked"]
		    if i > 8 then throw "A choose shows 8 choices at most"
		    if hzTalkPart("button", "Choice" && i) is empty then throw "The panel " & sTalk["panel"] & " has no button " & quote & "Choice" && i & quote
		  end repeat
		  put false into sTalk["skip"]
		  put sTalk["list"] into sTalk["option"]
		  put sTalk["asked"] into sTalk["count"]
		  put 0 into sTalk["point"]
		  repeat with i = 1 to sTalk["count"]
		    if sTalk["option"][i]["enabled"] then
		      put i into sTalk["point"]
		      exit repeat
		    end if
		  end repeat
		  put "choosing" into sTalk["state"]
		  put false into sTalk["next"]
		  hzTalkFresh
		  hzTalkDraw
		  hzTalkShow
		  put 0 into tTaken
		  repeat while tTaken is 0
		    put hzTalkAct(empty, false) into tAct
		    put word 2 of tAct into tNumber
		    switch word 1 of tAct
		      case "over"
		        return "over"
		      case "ok"
		      case "press"
		        put sTalk["point"] into tTaken
		        break
		      case "choice"
		        put hzTalkNumber(word 2 to -1 of tAct) into tTaken
		        break
		      case "pick"
		        if tNumber <= sTalk["count"] then
		          if sTalk["option"][tNumber]["enabled"] then put tNumber into tTaken
		        end if
		        break
		      case "point"
		        if tNumber <= sTalk["count"] then
		          if sTalk["option"][tNumber]["enabled"] then hzTalkPoint tNumber
		        end if
		        break
		      case "up"
		      case "left"
		        hzTalkPoint hzTalkBeside(-1)
		        break
		      case "down"
		      case "right"
		        hzTalkPoint hzTalkBeside(1)
		        break
		      case "cancel"
		        repeat with i = 1 to sTalk["count"]
		          if sTalk["option"][i]["cancel"] and sTalk["option"][i]["enabled"] then
		            put i into tTaken
		            exit repeat
		          end if
		        end repeat
		        break
		    end switch
		  end repeat
		  put sTalk["option"][tTaken] into tOne
		  put empty into sTalk["state"]
		  hzTalkDraw
		  hzTalkKeep tOne["once"]
		  put sTalk["me"] into tTo
		  dispatch "dialogueChoice" to tTo with tTaken, tOne["words"]
		  if hzTalkOver() then return "over"
		  return tOne["number"]
		end hzTalkChoose
		on hzTalkPoint pNumber
		  if pNumber is 0 or pNumber is sTalk["point"] then exit hzTalkPoint
		  put hzTalkPart("button", "Choice" && sTalk["point"]) into tPart
		  if tPart is not empty then set the hilite of tPart to false
		  put pNumber into sTalk["point"]
		  put hzTalkPart("button", "Choice" && pNumber) into tPart
		  if tPart is not empty then set the hilite of tPart to true
		end hzTalkPoint
		-- the next choice that can be chosen, round
		function hzTalkBeside pBy
		  put sTalk["point"] into tAt
		  if tAt is 0 then return 0
		  repeat sTalk["count"] times
		    put ((tAt - 1 + pBy + sTalk["count"]) mod sTalk["count"]) + 1 into tAt
		    if sTalk["option"][tAt]["enabled"] then return tAt
		  end repeat
		  return 0
		end hzTalkBeside
		-- the choice advance dialogue names: its words or its number
		function hzTalkNumber pChoice
		  put 0 into tAt
		  repeat with i = 1 to sTalk["count"]
		    if sTalk["option"][i]["words"] is pChoice then
		      put i into tAt
		      exit repeat
		    end if
		  end repeat
		  if tAt is 0 and pChoice is a number then put round(pChoice) into tAt
		  if tAt < 1 or tAt > sTalk["count"] then throw "There is no choice " & pChoice
		  if not sTalk["option"][tAt]["enabled"] then throw "The choice " & sTalk["option"][tAt]["words"] & " cannot be chosen now"
		  return tAt
		end hzTalkNumber
		-- wait: the window goes meanwhile; the rest of the stack goes on
		on hzTalkWait pTime
		  if sTalk["skip"] is not true and not hzTalkOver() then hzTalkPass pTime
		  if hzTalkOver() then return "over"
		  return empty
		end hzTalkWait
		-- wait until, wait while: a moment
		on hzTalkLook
		  if not hzTalkOver() then hzTalkPass 16
		  if hzTalkOver() then return "over"
		  return empty
		end hzTalkLook
		on hzTalkPass pTime
		  put "waiting" into sTalk["state"]
		  hzTalkHide
		  put the milliseconds + pTime into tUntil
		  repeat forever
		    put tUntil - the milliseconds into tLeft
		    if tLeft <= 0 then exit repeat
		    put hzTalkAct(tLeft, false) into tAct
		    if tAct is "over" then exit repeat
		    if word 1 of tAct is "choice" then throw "There is nothing to choose now"
		  end repeat
		end hzTalkPass
		-- advance dialogue [with choice x]: done as soon as the handler that says it has ended
		on hzTalkAdvance pChoice
		  if sTalk["name"] is empty then exit hzTalkAdvance
		  if the paramCount is 0 then
		    if sTalk["state"] is "starting" and sTalk["begun"] is not true then
		      -- (in the handler that started it: the first one only begins it)
		      put true into sTalk["begun"]
		      exit hzTalkAdvance
		    end if
		    hzTalkPut "press"
		    exit hzTalkAdvance
		  end if
		  if sTalk["state"] is "choosing" and sTalk["acts"] is empty then get hzTalkNumber(word 1 to -1 of pChoice)
		  if sTalk["state"] is "waiting" or sTalk["state"] is "talk" and sTalk["next"] is true then throw "There is nothing to choose now"
		  hzTalkPut "choice" && word 1 to -1 of pChoice
		end hzTalkAdvance
		-- the currentDialogue, the dialogueAuto, the dialogueSkip, the dialogueLog
		function hzTalkGet pWhat
		  if pWhat is "skip" then return sTalk["skip"] is true
		  return sTalk[pWhat]
		end hzTalkGet
		on hzTalkSet pWhat, pValue
		  switch pWhat
		    case "auto"
		      if pValue is not empty and pValue is not "false" then
		        if pValue is not a number or pValue < 0 then throw "dialogueAuto is a number of seconds, or empty: " & pValue
		      end if
		      if pValue is "false" then put empty into pValue
		      break
		    case "skip"
		      if pValue is not true and pValue is not false then throw "dialogueSkip is true or false: " & pValue
		      break
		  end switch
		  put pValue into sTalk[pWhat]
		end hzTalkSet
		on hzTalkLog pWho, pWords
		  put empty into tLine
		  if pWho is not empty then put pWho & ": " into tLine
		  repeat for each line tPart in pWords
		    -- (words of letters need a space where the line broke, Japanese does not)
		    if tLine is not empty and tPart is not empty and char -1 of tLine is not space then
		      if codepointToNum(char -1 of tLine) < 11904 then put space after tLine
		    end if
		    put word 1 to -1 of tPart after tLine
		  end repeat
		  if sTalk["log"] is empty then
		    put tLine into sTalk["log"]
		  else
		    put return & tLine after sTalk["log"]
		  end if
		  if the number of lines of sTalk["log"] > 200 then delete line 1 of sTalk["log"]
		end hzTalkLog
		-- a key, from the script in front: whether it is the dialogue's, then nothing else gets it
		function hzTalkKey pCode
		  if sTalk["up"] is not true then return pCode is among the items of sTalk["muted"]
		  put the focusedObject into tField
		  if word 1 of tField is "field" then
		    if not the lockText of tField then return false
		  end if
		  put hzTalkAction(pCode) into tAct
		  if tAct is empty and sTalk["state"] is "choosing" and pCode >= 49 and pCode <= 56 then put "pick" && (pCode - 48) into tAct
		  if tAct is empty then return false
		  -- (a key held down sends its message again and again)
		  if pCode is not among the items of sTalk["held"] then
		    if sTalk["held"] is empty then
		      put pCode into sTalk["held"]
		    else
		      put comma & pCode after sTalk["held"]
		    end if
		    if tAct is "ok" or sTalk["state"] is "choosing" then hzTalkPut tAct
		  end if
		  return true
		end hzTalkKey
		function hzTalkKeyUp pCode
		  put itemOffset(pCode, sTalk["held"]) into tHeld
		  if tHeld > 0 then delete item tHeld of sTalk["held"]
		  put itemOffset(pCode, sTalk["muted"]) into tMuted
		  if tMuted > 0 then
		    delete item tMuted of sTalk["muted"]
		    if sTalk["muted"] is empty then send "hzTalkKeysOut" to me in 0 milliseconds
		  end if
		  return tHeld + tMuted > 0
		end hzTalkKeyUp
		-- whether an action is the dialogue's now, not the game's (actionHeld and the others)
		function hzTalkMutes pName
		  if pName is not among the items of "ok,cancel,up,down,left,right,move x,move y" then return false
		  if sTalk["up"] is true then return true
		  if sTalk["muted"] is empty then return false
		  put the keysDown into tDown
		  repeat for each item tCode in sTalk["muted"]
		    if tCode is among the items of tDown then return true
		  end repeat
		  return false
		end hzTalkMutes
		-- a click, from the script in front: whether it is the dialogue's (the author's own buttons get theirs)
		function hzTalkClick pWhat, pTarget
		  put (sTalk["up"] is true) into tOurs
		  put 0 into tChoice
		  if word 1 of pTarget is "button" then
		    if tOurs then put (the long id of the owner of pTarget is sTalk["box"]) into tOurs
		    if tOurs and word 1 of the short name of pTarget is "Choice" then put word 2 of the short name of pTarget into tChoice
		  end if
		  switch pWhat
		    case "enter"
		      if tChoice > 0 and sTalk["state"] is "choosing" then hzTalkPut "point" && tChoice
		      return false
		    case "down"
		      put tOurs into sTalk["pressed"]
		      return tOurs
		    case "release"
		      put (sTalk["pressed"] is true) into tTaken
		      put false into sTalk["pressed"]
		      return tTaken
		    case "up"
		      put (sTalk["pressed"] is true) into tTaken
		      put false into sTalk["pressed"]
		      if tTaken and tOurs then
		        if tChoice > 0 then
		          hzTalkPut "pick" && tChoice
		        else if sTalk["state"] is "talk" then
		          hzTalkPut "ok"
		        end if
		      end if
		      return tTaken
		  end switch
		  return false
		end hzTalkClick
		""".replaceAll("\t", "");

	/** [once]: the marks are kept in the save data's slot (SpriteExport.savesToScripts makes its functions), as in HyperZebra */
	private static final String ONCE = """
		-- [once]: what was shown, or chosen, is in the save slot
		function hzTalkFirst pMark
		  return pMark is not among the words of savedValue("dialogueOnce")
		end hzTalkFirst
		on hzTalkKeep pMark
		  if pMark is empty then exit hzTalkKeep
		  if not hzTalkFirst(pMark) then exit hzTalkKeep
		  put savedValue("dialogueOnce") && pMark into tMarks
		  set the savedValue of "dialogueOnce" to (word 1 to -1 of tMarks)
		end hzTalkKeep
		""".replaceAll("\t", "");
	private static final String NEVER = """
		on hzTalkKeep pMark
		end hzTalkKeep
		""".replaceAll("\t", "");

	/** The script in front of the others while a dialogue's window shows */
	static final String FRONT = """
		-- in front of the other scripts while a dialogue's window shows: its keys and clicks do not reach the cards
		on rawKeyDown pCode
		  if not hzTalkKey(pCode) then pass rawKeyDown
		end rawKeyDown
		on rawKeyUp pCode
		  if not hzTalkKeyUp(pCode) then pass rawKeyUp
		end rawKeyUp
		on mouseDown pButton
		  if not hzTalkClick("down", the long id of the target) then pass mouseDown
		end mouseDown
		on mouseUp pButton
		  if not hzTalkClick("up", the long id of the target) then pass mouseUp
		end mouseUp
		on mouseDoubleDown pButton
		  if not hzTalkClick("down", the long id of the target) then pass mouseDoubleDown
		end mouseDoubleDown
		on mouseDoubleUp pButton
		  if not hzTalkClick("up", the long id of the target) then pass mouseDoubleUp
		end mouseDoubleUp
		on mouseRelease pButton
		  if not hzTalkClick("release", the long id of the target) then pass mouseRelease
		end mouseRelease
		on mouseEnter
		  if not hzTalkClick("enter", the long id of the target) then pass mouseEnter
		end mouseEnter""".replaceAll("\t", "");
}
