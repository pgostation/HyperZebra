import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A dialogue as it is written in a script (DIALOGUE-SPEC-ja.md §3): {@code dialogue "Gate" price … end dialogue}, beside the
 * handlers. This is the one place that reads it; what runs it ({@link Dialogues}), the script editor, the checker and the
 * translations all ask here.
 * <p>
 * The mark a line starts with says what it is, so a line of talk is written without quotes:
 * <pre>
 * Guard: Halt!                 a line; Guard (Worried): … with a face
 * : The wind rose.             narration
 * &amp; It grew dark.              goes on in the same window, on a line of its own
 * choose / - Pay [if gGold >= 10] / … / end choose
 * ! add 1 to gKeys             HyperZebraTalk
 * => Gate again with 3         on to another dialogue
 * </pre>
 * At the end of a line: [if …], [enabled if …] (a choice), [once] (shown, or chosen, one time), [voice "a sound"], [cancel]
 * (the choice the cancel key takes).
 * The lines are turned into steps in a row (say, choose, run, wait, jump): {@code ! if} and {@code ! repeat} round talk are
 * jumps in it, so a dialogue that waits is nothing but the number of its step and its variables.
 */
final class DialogueScript {
	enum Kind { BLANK, COMMENT, SAY, MORE, CHOOSE, OPTION, END_CHOOSE, RUN, RUN_MORE, JUMP, BAD }

	/** A text with {expressions} in it: pieces.get(0) {0} pieces.get(1) {1} … */
	static final class Words {
		final ArrayList<String> pieces = new ArrayList<>(), expressions = new ArrayList<>();
		xTalkException problem;

		static Words of(String text) {
			Words w = new Words();
			StringBuilder b = new StringBuilder();
			for (int i = 0; i < text.length(); i++) {
				char c = text.charAt(i);
				if (c != '{') { b.append(c); continue; }
				if (i + 1 < text.length() && text.charAt(i + 1) == '{') { b.append('{'); i++; continue; }
				int end = closing(text, i);
				String inside = end < 0 ? "" : text.substring(i + 1, end).strip();
				if (inside.isEmpty()) {
					if (w.problem == null) w.problem = new xTalkException("Write an expression between { and } ({{ is the character { itself)");
					b.append(c);
					continue;
				}
				w.pieces.add(b.toString());
				b.setLength(0);
				w.expressions.add(inside);
				i = end;
			}
			w.pieces.add(b.toString());
			return w;
		}
		/** The } of the { at i (those in quotes and inner braces left out), or -1 */
		private static int closing(String text, int i) {
			int depth = 0;
			boolean quoted = false;
			for (int k = i; k < text.length(); k++) {
				char c = text.charAt(k);
				if (c == '"') quoted = !quoted;
				else if (quoted) continue;
				else if (c == '{') depth++;
				else if (c == '}' && --depth == 0) return k;
			}
			return -1;
		}
		/** The text goes on on another line */
		void newLine(Words more) {
			int last = pieces.size() - 1;
			pieces.set(last, pieces.get(last) + "\n" + more.pieces.get(0));
			pieces.addAll(more.pieces.subList(1, more.pieces.size()));
			expressions.addAll(more.expressions);
			if (problem == null) problem = more.problem;
		}
		boolean isEmpty() { return expressions.isEmpty() && pieces.get(0).isEmpty(); }

		/** The text a translation is found by: the expressions as {1}, {2} …, the readings of the rubies left out */
		String key() {
			StringBuilder b = new StringBuilder(pieces.get(0));
			for (int i = 0; i < expressions.size(); i++) b.append('{').append(i + 1).append('}').append(pieces.get(i + 1));
			return plain(b.toString());
		}
		/** The text with the values in it, in ruby notation (a value is plain text: a 《 in it is that character) */
		String filled(List<String> values) {
			StringBuilder b = new StringBuilder(pieces.get(0));
			for (int i = 0; i < expressions.size(); i++) b.append(Ruby.toNotation(values.get(i), null)).append(pieces.get(i + 1));
			return b.toString();
		}
	}
	/** Ruby notation without its readings */
	static String plain(String notation) { return (String) Ruby.fromNotation(notation)[0]; }

	/** One line of the script inside a dialogue */
	static final class Row {
		/** its place in the script's lines, from 0 */
		final int line;
		final Kind kind;
		/** who speaks (null: narration), the face, the text; the conditions of [if …] and [enabled if …], null without them */
		Words name, text;
		String face = "", condition, enabled;
		/** [once]: shown, or a choice taken, one time only (§7). [voice …]: the sound's name, an expression (null without it) */
		boolean once;
		String voice;
		/** [cancel]: the choice the action cancel takes */
		boolean cancel;
		/** RUN: the statement. JUMP: the dialogue's name, and the words after its with */
		String code = "", with = "";
		xTalkException problem;
		/** Places in the line as it is written, for the editor's colours: the name, the face, where the [if …] start (-1: none) */
		int nameFrom = -1, nameTo = -1, faceFrom = -1, faceTo = -1, tagsFrom = -1;
		Row(int line, Kind kind) { this.line = line; this.kind = kind; }
		Row bad(xTalkException e) { if (problem == null) problem = e; return this; }
	}

	/** What a dialogue does, one after another */
	enum Op { SAY, CHOOSE, RUN, WAIT, START, JUMP, GO, UNLESS, LOOP }

	static final class Step {
		final Op op;
		/** the line it comes from */
		final int line;
		/** where it goes on: GO, UNLESS (not true), LOOP (over), CHOOSE (nothing to choose) */
		int to = -1;
		/** RUN: the lines from line to last of {@link #code}; or the one statement in text */
		int last;
		/** a condition, a statement, the words of a repeat */
		String text;
		Row row;
		/** SAY: the text with the lines that go on */
		Words words;
		final List<Choice> choices;
		/** RUN: the LOOP round it, for exit repeat and next repeat (-1: none) */
		int loop = -1;
		Step(Op op, int line) { this.op = op; this.line = line; this.last = line; choices = op == Op.CHOOSE ? new ArrayList<>() : null; }
	}
	static final class Choice {
		final Row row;
		int to;
		Choice(Row row) { this.row = row; }
	}

	/** A script's lines as its dialogues run them: their HyperZebraTalk lines without the "!" in their places, so that an error,
	 *  a checkpoint and the editor have the script's line numbers (TTalk.scriptOwner) */
	static final class Lines extends ArrayList<String> {
		/** The script they were read from */
		final List<String> source;
		Lines(List<String> source) { super(java.util.Collections.nCopies(source.size(), "")); this.source = source; }
	}
	/** Stands where a line of talk is, so that the interpreter's search for an else does not go past it */
	private static final String TALK = "dialogueText";

	/** A mistake in the writing and its line */
	record Problem(int line, xTalkException error) { }

	final String name;
	final String[] parameters;
	/** The lines of "dialogue" and "end dialogue" (the last one read, when that is missing) */
	final int first, last;
	final List<Row> rows = new ArrayList<>();
	final List<Problem> problems = new ArrayList<>();
	final Lines code;
	private List<Step> steps;

	private DialogueScript(String name, String[] parameters, int first, int last, Lines code) {
		this.name = name;
		this.parameters = parameters;
		this.first = first;
		this.last = last;
		this.code = code;
	}

	// ================================================================== finding them

	private static final java.util.regex.Pattern HEAD = java.util.regex.Pattern.compile("(?i)\\s*dialogue\\s+\"([^\"]*)\"(.*)", java.util.regex.Pattern.DOTALL);

	/** Whether the line starts a dialogue */
	static boolean isHead(String line) { return startsWithWord(line, "dialogue") && HEAD.matcher(line).matches(); }
	static boolean isEnd(String line) { return endOf(line, "dialogue"); }
	static boolean endOf(String line, String word) {
		if (!startsWithWord(line, "end")) return false;
		String[] w = words(line);
		return w.length >= 2 && w[0].equalsIgnoreCase("end") && w[1].equalsIgnoreCase(word);
	}
	private static String[] words(String line) { return TTalk.splitScriptWords(TTalk.withoutComment(line)); }
	/** The line starts with the word (the quick look before any other: most lines of a script are none of ours) */
	private static boolean startsWithWord(String line, String word) {
		int i = 0, n = line.length();
		while (i < n && Character.isWhitespace(line.charAt(i))) i++;
		if (!line.regionMatches(true, i, word, 0, word.length())) return false;
		i += word.length();
		return i == n || Character.isWhitespace(line.charAt(i));
	}
	/** The name of the handler the line starts (lower case), or null */
	private static String handler(String line) {
		String[] w = TTalk.handlerKeywords(words(line));
		return w.length >= 2 && (w[0].equalsIgnoreCase("on") || w[0].equalsIgnoreCase("function")) ? w[1].toLowerCase(Locale.ROOT) : null;
	}

	/** Whether a script may have any (no other line is looked at when no line starts with the word) */
	static boolean any(List<String> script) {
		if (script == null) return false;
		for (int i = 0; i < script.size(); i++) { String s = script.get(i); if (s != null && startsWithWord(s, "dialogue")) return true; }
		return false;
	}

	/** The dialogues of a script, in their order (empty: none) */
	static List<DialogueScript> of(List<String> script) {
		if (!any(script)) return List.of();
		ArrayList<DialogueScript> all = new ArrayList<>();
		Lines code = new Lines(script);
		String inside = null;
		for (int i = 0; i < script.size(); i++) {
			String line = script.get(i);
			if (inside != null) { if (endOf(line, inside)) inside = null; continue; }
			if (startsWithWord(line, "dialogue")) {
				DialogueScript d = read(script, i, code);
				if (d != null) { all.add(d); i = d.last; }
				continue;
			}
			inside = handler(line);
		}
		return all;
	}

	private static DialogueScript read(List<String> script, int first, Lines code) {
		// its end: "end dialogue", or the line before a handler or another dialogue when that is missing
		int end = first + 1;
		while (end < script.size() && !isEnd(script.get(end)) && !isHead(script.get(end)) && handler(script.get(end)) == null) end++;
		boolean closed = end < script.size() && isEnd(script.get(end));
		java.util.regex.Matcher m = HEAD.matcher(script.get(first));
		if (!m.matches()) {
			// (words of a note outside the handlers, unless the dialogue's end is there)
			if (!closed) return null;
			DialogueScript d = new DialogueScript("", new String[0], first, end, code);
			d.problem(first, new xTalkException("A dialogue starts with its name in quotes: dialogue \"name\""));
			return d;
		}
		String rest = TTalk.withoutComment(m.group(2)).strip();
		ArrayList<String> parameters = new ArrayList<>();
		xTalkException wrong = null;
		if (!rest.isEmpty()) for (String p : rest.split("[,、]", -1)) {
			String n = p.strip();
			if (!TTalk.isVariableName(n)) wrong = new xTalkException("This is not a name for a variable: {0}", n);
			else parameters.add(n);
		}
		DialogueScript d = new DialogueScript(m.group(1).strip(), parameters.toArray(new String[0]), first, closed ? end : end - 1, code);
		if (d.name.isEmpty()) d.problem(first, new xTalkException("A dialogue starts with its name in quotes: dialogue \"name\""));
		if (wrong != null) d.problem(first, wrong);
		if (!closed) d.problem(first, new xTalkException("Cannot find end dialogue"));
		d.readRows(script, end - 1);
		return d;
	}
	private void problem(int line, xTalkException e) { problems.add(new Problem(line, e)); }

	// ================================================================== the lines

	private void readRows(List<String> script, int to) {
		Row says = null; // the line of talk an & goes on with
		for (int i = first + 1; i <= to; i++) {
			String line = script.get(i);
			Row r = row(line == null ? "" : line, i);
			if (r.kind == Kind.RUN) {
				// a statement that goes on on the next lines (¬, an open { … }): they are its
				int from = i;
				StringBuilder b = new StringBuilder(r.code);
				rows.add(r);
				while (i < to && TTalk.goesOn(b.toString())) {
					String code = TTalk.withoutComment(b.toString()).stripTrailing();
					b.setLength(0);
					b.append(TTalk.endsWithContinuation(code) ? code.substring(0, code.length() - 1) : code).append(' ').append(script.get(++i));
					rows.add(new Row(i, Kind.RUN_MORE));
				}
				r.code = b.toString();
				code.set(from, r.code);
				if (r.code.isBlank()) r.bad(new xTalkException("Write a HyperZebraTalk line after the !"));
			}
			else {
				if (r.kind != Kind.BLANK && r.kind != Kind.COMMENT) code.set(i, TALK);
				if (r.kind == Kind.MORE && says == null) r.bad(new xTalkException("A line with & goes on with the line of talk before it"));
				rows.add(r);
			}
			if (r.kind == Kind.SAY) says = r;
			else if (r.kind != Kind.MORE && r.kind != Kind.BLANK && r.kind != Kind.COMMENT) says = null;
			if (r.text != null && r.text.problem != null) r.bad(r.text.problem);
			if (r.name != null && r.name.problem != null) r.bad(r.name.problem);
			if (r.problem != null) problem(r.line, r.problem);
		}
	}

	/** What one line inside a dialogue is */
	static Row row(String line, int at) {
		int from = 0, to = line.length();
		while (from < to && Character.isWhitespace(line.charAt(from))) from++;
		while (to > from && Character.isWhitespace(line.charAt(to - 1))) to--;
		if (from == to) return new Row(at, Kind.BLANK);
		char c = line.charAt(from), next = from + 1 < to ? line.charAt(from + 1) : 0;
		if (c == '-' && next == '-') return new Row(at, Kind.COMMENT);
		if (c == '!') { Row r = new Row(at, Kind.RUN); r.code = line.substring(from + 1, to).strip(); return r; }
		if (c == '=' && next == '>') return jump(line, from + 2, to, at);
		if (c == '-') return talk(new Row(at, Kind.OPTION), line, from + 1, to);
		if (c == '&') return talk(new Row(at, Kind.MORE), line, from + 1, to);
		if (c == ':' || c == '：') return talk(new Row(at, Kind.SAY), line, from + 1, to);
		String[] w = words(line);
		if (w.length == 1 && w[0].equalsIgnoreCase("choose")) return new Row(at, Kind.CHOOSE);
		if (endOf(line, "choose")) return new Row(at, Kind.END_CHOOSE);
		int colon = colon(line, from, to);
		// (the words handlers and declarations start with: those lines are read by others than us)
		String[] start = TTalk.splitScriptWords(line.substring(from, colon < 0 ? to : colon));
		String word = start.length == 0 ? "" : start[0].toLowerCase(Locale.ROOT);
		if (NOT_NAMES.contains(word)) return new Row(at, Kind.BAD).bad(new xTalkException("A speaker's name cannot start with {0}", line.substring(from, from + word.length())));
		if (colon < 0) return new Row(at, Kind.BAD).bad(new xTalkException("This line of the dialogue cannot be read. A line is name: text, : text, & text, - a choice, ! HyperZebraTalk, => a dialogue, choose or end choose"));
		Row r = new Row(at, Kind.SAY);
		int nameTo = colon;
		while (nameTo > from && Character.isWhitespace(line.charAt(nameTo - 1))) nameTo--;
		// the face: the last ( … ) before the colon
		if (nameTo > from && (line.charAt(nameTo - 1) == ')' || line.charAt(nameTo - 1) == '）')) {
			int open = Math.max(line.lastIndexOf('(', nameTo - 1), line.lastIndexOf('（', nameTo - 1));
			if (open > from) {
				r.faceFrom = open + 1;
				r.faceTo = nameTo - 1;
				r.face = line.substring(open + 1, nameTo - 1).strip();
				nameTo = open;
				while (nameTo > from && Character.isWhitespace(line.charAt(nameTo - 1))) nameTo--;
			}
		}
		r.nameFrom = from;
		r.nameTo = nameTo;
		r.name = Words.of(line.substring(from, nameTo));
		return talk(r, line, colon + 1, to);
	}
	static final java.util.Set<String> NOT_NAMES = java.util.Set.of("on", "function", "end", "private", "command", "setprop", "getprop",
		"local", "constant", "global");

	/** The first : outside { } */
	private static int colon(String line, int from, int to) {
		int depth = 0;
		for (int i = from; i < to; i++) {
			char c = line.charAt(i);
			if (c == '{') depth++;
			else if (c == '}') depth = Math.max(0, depth - 1);
			else if (depth == 0 && (c == ':' || c == '：')) return i;
		}
		return -1;
	}

	/** The text of a line and what is in [ ] at its end */
	private static Row talk(Row r, String line, int from, int to) {
		while (true) {
			int open = tag(line, from, to);
			if (open < 0) break;
			String inside = line.substring(open + 1, to - 1).strip(), lower = inside.toLowerCase(Locale.ROOT);
			if (lower.startsWith("if ")) r.condition = inside.substring(3).strip();
			else if (lower.startsWith("enabled if ")) {
				if (r.kind != Kind.OPTION) r.bad(new xTalkException("[enabled if …] is for a choice"));
				r.enabled = inside.substring(11).strip();
			}
			else if (lower.equals("once")) r.once = true;
			else if (lower.equals("voice") || lower.startsWith("voice ")) {
				if (r.kind == Kind.OPTION) r.bad(new xTalkException("[voice …] is for a line of talk"));
				r.voice = inside.substring(5).strip();
				if (r.voice.isEmpty()) r.bad(new xTalkException("Write the name of a sound after voice"));
			}
			else if (lower.equals("cancel") && r.kind == Kind.OPTION && !line.substring(from, open).isBlank()) r.cancel = true;
			else break; // (other words in brackets are text: [Enter])
			if (r.kind == Kind.MORE) r.bad(new xTalkException("Write [{0}] at the end of the first line of the talk", inside));
			r.tagsFrom = open;
			to = open;
			while (to > from && Character.isWhitespace(line.charAt(to - 1))) to--;
		}
		while (from < to && Character.isWhitespace(line.charAt(from))) from++;
		r.text = Words.of(line.substring(Math.min(from, to), to));
		if (r.kind == Kind.OPTION && r.text.isEmpty()) r.bad(new xTalkException("Write the words of the choice after the -"));
		return r;
	}
	/** The [ of the [ … ] the text ends with, or -1 */
	private static int tag(String line, int from, int to) {
		if (to <= from || line.charAt(to - 1) != ']') return -1;
		int depth = 0;
		boolean quoted = false;
		for (int i = to - 1; i >= from; i--) {
			char c = line.charAt(i);
			if (c == '"') quoted = !quoted;
			else if (quoted) continue;
			else if (c == ']') depth++;
			else if (c == '[' && --depth == 0) return i;
		}
		return -1;
	}

	/** => name [with values]: the name with or without quotes */
	private static Row jump(String line, int from, int to, int at) {
		Row r = new Row(at, Kind.JUMP);
		String s = TTalk.withoutComment(line.substring(from, to)).strip();
		int with = -1;
		boolean quoted = false;
		for (int i = 0; i < s.length() && with < 0; i++) {
			if (s.charAt(i) == '"') quoted = !quoted;
			else if (!quoted && i > 0 && Character.isWhitespace(s.charAt(i - 1)) && s.regionMatches(true, i, "with", 0, 4)
				&& i + 4 < s.length() && Character.isWhitespace(s.charAt(i + 4))) with = i;
		}
		if (with >= 0) { r.with = s.substring(with + 4).strip(); s = s.substring(0, with).strip(); }
		if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1).strip();
		r.code = s;
		if (s.isEmpty()) r.bad(new xTalkException("Write the name of a dialogue after =>"));
		return r;
	}

	// ================================================================== the steps

	/** Its steps; {@link #problems} has what could not be made one */
	List<Step> steps() {
		if (steps == null) {
			steps = new ArrayList<>();
			byLine = new Row[code.size()];
			for (Row r : rows) byLine[r.line] = r;
			range(first + 1, rows.isEmpty() ? first : rows.get(rows.size() - 1).line, -1);
			byLine = null;
			problems.sort(java.util.Comparator.comparingInt(Problem::line));
		}
		return steps;
	}
	private Row[] byLine;
	/** The last step is a RUN that the next statement can go on in (nothing jumps to between them) */
	private boolean open;

	private Step add(Step s, int loop) { s.loop = loop; steps.add(s); open = s.op == Op.RUN && s.text == null; return s; }
	/** The place of the next step, for something that jumps there */
	private int here() { open = false; return steps.size(); }

	private void range(int from, int to, int loop) {
		for (int i = from; i <= to; i++) {
			Row r = byLine[i];
			if (r == null || r.problem != null) continue;
			switch (r.kind) {
				case SAY: {
					Step s = new Step(Op.SAY, i);
					s.row = r;
					s.words = new Words();
					s.words.pieces.addAll(r.text.pieces);
					s.words.expressions.addAll(r.text.expressions);
					for (int k = i + 1; k <= to; k++) {
						Row m = byLine[k];
						if (m == null || m.kind == Kind.BLANK || m.kind == Kind.COMMENT) continue;
						if (m.kind != Kind.MORE) break;
						s.words.newLine(m.text);
						i = k;
					}
					add(s, loop);
					break;
				}
				case CHOOSE: i = choose(i, to, loop); break;
				case OPTION: problem(i, new xTalkException("A choice is written between choose and end choose")); break;
				case END_CHOOSE: problem(i, new xTalkException("There is no choose for this end choose")); break;
				case JUMP: { Step s = new Step(Op.JUMP, i); s.row = r; add(s, loop); break; }
				case RUN: i = statement(i, to, loop); break;
				default: break;
			}
		}
	}

	/** choose … end choose from line i; the line of its end */
	private int choose(int i, int to, int loop) {
		Step c = new Step(Op.CHOOSE, i);
		ArrayList<int[]> bodies = new ArrayList<>();
		int depth = 0, end = -1;
		for (int k = i + 1; k <= to && end < 0; k++) {
			Row r = byLine[k];
			if (r == null) continue;
			if (r.kind == Kind.CHOOSE) depth++;
			else if (r.kind == Kind.END_CHOOSE && depth-- == 0) { end = k; break; }
			else if (r.kind == Kind.OPTION && depth == 0) {
				if (!bodies.isEmpty()) bodies.get(bodies.size() - 1)[1] = k - 1;
				if (r.text != null) c.choices.add(new Choice(r));
				bodies.add(new int[] {k + 1, to});
			}
			else if (bodies.isEmpty() && r.kind != Kind.BLANK && r.kind != Kind.COMMENT && depth == 0)
				problem(k, new xTalkException("After choose comes a choice: a line that starts with -"));
		}
		if (end < 0) { problem(i, new xTalkException("Cannot find end choose")); end = to; }
		else if (!bodies.isEmpty()) bodies.get(bodies.size() - 1)[1] = end - 1;
		if (bodies.isEmpty()) problem(i, new xTalkException("This choose has no choices"));
		add(c, loop);
		ArrayList<Step> outs = new ArrayList<>();
		for (int b = 0; b < bodies.size() && b < c.choices.size(); b++) {
			c.choices.get(b).to = here();
			range(bodies.get(b)[0], bodies.get(b)[1], loop);
			if (b < bodies.size() - 1) outs.add(add(new Step(Op.GO, i), loop));
		}
		c.to = here();
		for (Step o : outs) o.to = c.to;
		return end;
	}

	/** The statement on line i, with the block it starts; the last line it has */
	private int statement(int i, int to, int loop) {
		String text = code.get(i);
		String[] w = words(text);
		String word = w.length == 0 ? "" : w[0].toLowerCase(Locale.ROOT), second = w.length < 2 ? "" : w[1].toLowerCase(Locale.ROOT);
		int end = i;
		try {
			switch (word) {
				case "": return i;
				case "if": end = TTalk.ifStructure(code, i, to).endLine; break;
				case "repeat": end = TTalk.findEndRepeat(null, code, i, to); break;
				case "switch": end = TTalk.findEndSwitch(code, i, to); break;
				case "try": end = TTalk.findEndTry(code, i, to); break;
				case "create": if (second.equals("closure")) end = TalkClosure.endLine(code, i, to); break;
				case "else": problem(i, new xTalkException("There is no if for this else")); return i;
				case "end": problem(i, new xTalkException("There is no {0} for this end {0}", second)); return i;
				default: break;
			}
		}
		catch (xTalkException e) { problem(i, e); return i; }
		if (onlyRuns(i, end)) {
			Step last = steps.isEmpty() ? null : steps.get(steps.size() - 1);
			if (open && last != null && last.loop == loop) last.last = end;
			else add(new Step(Op.RUN, i), loop).last = end;
			return end;
		}
		switch (word) {
			case "if":
				try { branches(TTalk.ifStructure(code, i, to), i, loop); } catch (xTalkException e) { problem(i, e); }
				return end;
			case "repeat": {
				Step l = new Step(Op.LOOP, i);
				l.text = text;
				int at = here();
				add(l, loop);
				range(i + 1, end - 1, at);
				Step back = add(new Step(Op.GO, i), loop);
				back.to = at;
				l.to = here();
				return end;
			}
			case "switch": case "try": case "create":
				problem(i, new xTalkException("Lines of talk and wait can be inside ! if and ! repeat, not inside ! {0}", word));
				return end;
			default: one(text, i, loop); return end;
		}
	}

	/** An if with talk or a wait in it: each branch's lines as steps, the conditions as jumps over them */
	private void branches(TTalk.IfStructure s, int line, int loop) {
		ArrayList<Step> outs = new ArrayList<>();
		for (TTalk.IfBranch b : s.branches) {
			Step unless = null;
			if (b.condition != null) {
				unless = new Step(Op.UNLESS, b.bodyStart > 0 ? b.bodyStart - 1 : line);
				unless.text = b.condition;
				add(unless, loop);
			}
			if (b.nested != null) branches(b.nested, line, loop);
			else if (b.inlineScript != null) { if (!b.inlineScript.isBlank()) one(b.inlineScript, line, loop); }
			else range(b.bodyStart, b.bodyEnd, loop);
			if (unless == null) break; // (else: the last)
			outs.add(add(new Step(Op.GO, line), loop));
			unless.to = here();
		}
		int end = here();
		for (Step o : outs) o.to = end;
	}

	/** One statement that may be a wait or a start dialogue */
	private void one(String text, int line, int loop) {
		Step s = new Step(startsWithWord(text, "wait") ? Op.WAIT : startsDialogue(text) ? Op.START : Op.RUN, line);
		s.text = text.strip();
		add(s, loop);
	}
	private static boolean startsDialogue(String text) {
		String[] w = words(text);
		return w.length >= 2 && w[0].equalsIgnoreCase("start") && w[1].equalsIgnoreCase("dialogue");
	}

	private static final java.util.regex.Pattern AFTER = java.util.regex.Pattern.compile("(?i)\\b(then|else)\\s+(wait|start\\s+dialogue)\\b");

	/** The lines are HyperZebraTalk only, with nothing the dialogue itself has to do (wait, start dialogue): they run as they are */
	private boolean onlyRuns(int from, int to) {
		for (int i = from; i <= to; i++) {
			Row r = byLine[i];
			if (r == null || r.kind == Kind.BLANK || r.kind == Kind.COMMENT || r.kind == Kind.RUN_MORE) continue;
			if (r.kind != Kind.RUN) return false;
			if (startsWithWord(r.code, "wait") || startsDialogue(r.code)) return false;
			if (AFTER.matcher(TTalk.withoutComment(r.code).replaceAll("\"[^\"]*\"", "\"\"")).find()) return false;
		}
		return true;
	}

	// ================================================================== the marks of what was shown (§7)

	/** What a line with [once] is kept as: the dialogue, the line's own words, and which of the same ones it is. A line whose
	 *  words are changed is another one */
	String mark(Row row) {
		String k = said(row);
		int same = 0;
		for (Row r : rows) { if (r == row) break; if (r.once && r.kind == row.kind && said(r).equals(k)) same++; }
		return name.toLowerCase(Locale.ROOT) + "\n" + (row.kind == Kind.OPTION ? "-" : "") + k + "\n" + same;
	}
	private static String said(Row r) { return (r.name == null ? "" : r.name.key()) + ":" + (r.text == null ? "" : r.text.key()); }

	/** 64 bits of a text, as 11 characters (FNV-1a, its bits mixed) */
	static String print(String text) {
		long h = 0xcbf29ce484222325L;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			h = (h ^ (c & 0xff)) * 0x100000001b3L;
			h = (h ^ (c >>> 8)) * 0x100000001b3L;
		}
		h = (h ^ (h >>> 33)) * 0xff51afd7ed558ccdL;
		h = (h ^ (h >>> 33)) * 0xc4ceb9fe1a85ec53L;
		h ^= h >>> 33;
		char[] out = new char[11];
		for (int i = 0; i < 11; i++) { out[i] = DIGITS.charAt((int) (h & 63)); h >>>= 6; }
		return new String(out);
	}
	private static final String DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_";

	// ================================================================== for the tools

	/** Its lines as those of a handler, so that the script checker can look at them: the statements, the expressions in the talk
	 *  and the conditions, each on its own line; the other lines are empty. {@code out} has the script's length */
	void asHandler(String handler, List<String> out) {
		out.set(first, "on " + handler + " " + String.join(",", parameters));
		for (Row r : rows) {
			if (r.kind == Kind.RUN) { out.set(r.line, r.code.replaceFirst("(?i)\\bexit\\s+dialogue\\b", "exit " + handler)); continue; }
			ArrayList<String> e = new ArrayList<>();
			if (r.name != null) e.addAll(r.name.expressions);
			if (r.text != null) e.addAll(r.text.expressions);
			if (r.condition != null) e.add(r.condition);
			if (r.enabled != null) e.add(r.enabled);
			if (r.voice != null) e.add(r.voice);
			if (!e.isEmpty()) out.set(r.line, "get (" + String.join(") & (", e) + ")");
		}
		if (last > first) out.set(last, "end " + handler);
	}

	/** The texts a translation has: the speakers' names, the talk (with the lines that go on) and the choices */
	List<String> texts() {
		java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
		Words talk = null;
		for (Row r : rows) {
			if (r.kind == Kind.MORE && talk != null && r.text != null) { talk.newLine(r.text); continue; }
			if (r.kind == Kind.BLANK || r.kind == Kind.COMMENT) continue;
			if (talk != null) { all.add(talk.key()); talk = null; }
			if (r.name != null) all.add(r.name.key());
			if (r.kind == Kind.SAY && r.text != null) { talk = new Words(); talk.pieces.addAll(r.text.pieces); talk.expressions.addAll(r.text.expressions); }
			else if (r.kind == Kind.OPTION && r.text != null) all.add(r.text.key());
		}
		if (talk != null) all.add(talk.key());
		all.removeIf(String::isBlank);
		return new ArrayList<>(all);
	}

	/** Those of them that are choices */
	java.util.Set<String> choiceTexts() {
		java.util.HashSet<String> all = new java.util.HashSet<>();
		for (Row r : rows) if (r.kind == Kind.OPTION && r.text != null) all.add(r.text.key());
		return all;
	}

	/** Which lines of a script are read by the dialogue alone (talk, choices, notes): no ¬ or { of theirs goes on on the next
	 *  line (TTalk.joinContinuationLines). Null: the script has no dialogue */
	static boolean[] talkLines(List<String> script) {
		if (!any(script)) return null;
		boolean[] talk = null;
		for (DialogueScript d : of(script)) {
			if (talk == null) talk = new boolean[script.size()];
			talk[d.first] = true;
			for (Row r : d.rows) if (r.kind != Kind.RUN && r.kind != Kind.RUN_MORE) talk[r.line] = true;
		}
		return talk;
	}
}
