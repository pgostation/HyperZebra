import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Dialogues (DIALOGUE-SPEC-ja.md §10) for the script editor, the checker, completion and the language server: the colours of
 * their lines, the indentation, what is wrong in them, and the names that {@code start dialogue} and {@code =>} may say.
 * {@link DialogueScript} reads the lines.
 */
final class DialogueLint {
	private DialogueLint() {}

	// ================================================================== the names

	/** The names (lower case) of the dialogues a script has */
	static void names(List<String> script, Set<String> out) {
		if (script == null || !DialogueScript.any(script)) return;
		for (DialogueScript d : DialogueScript.of(script)) if (!d.name.isEmpty()) out.add(d.name.toLowerCase(Locale.ROOT));
	}

	private static final java.util.regex.Pattern START = java.util.regex.Pattern.compile("(?i)\\bstart\\s+dialogue\\b\\s*(\"([^\"]*)\"\\s*(?=$|with\\b|in\\b|else\\b))?");

	/** Before a name among the started ones: it is started in a window of its own, start dialogue "name" in panel "Ask" */
	private static final String ELSEWHERE = "\u0000";
	private static final java.util.regex.Pattern IN = java.util.regex.Pattern.compile("(?i)^\\s*(with\\b.*\\b)?in\\s+(panel(?!\\s+\"" + Dialogues.PANEL + "\")|field|card|cd|background|bg|bkgnd|fld)\\b.*");
	private static void started(java.util.regex.Matcher m, String code, Set<String> out) {
		String name = m.group(1) == null ? "" : m.group(2).strip().toLowerCase(Locale.ROOT);
		out.add(name);
		if (IN.matcher(code.substring(m.end())).matches()) out.add(ELSEWHERE + name);
	}

	/** The names (lower case) of the dialogues a script starts, with start dialogue and =>; "": one it works out as it runs */
	static void started(List<String> script, Set<String> out) {
		if (script == null) return;
		for (String line : new ArrayList<>(script)) {
			if (line == null || !line.toLowerCase(Locale.ROOT).contains("dialogue")) continue;
			String code = TTalk.withoutComment(line).stripTrailing();
			java.util.regex.Matcher m = START.matcher(code);
			while (m.find()) started(m, code, out);
		}
		if (DialogueScript.any(script)) for (DialogueScript d : DialogueScript.of(script))
			for (DialogueScript.Row r : d.rows) if (r.kind == DialogueScript.Kind.JUMP) out.add(r.code.toLowerCase(Locale.ROOT));
	}

	/** How many choices the window of the dialogues of an object's script can show: the Choice buttons of the panel Dialogue on
	 *  its card or background, of every one in the stack for the stack's own script; -1: there is none, or it cannot be told */
	static int choices(OObject obj) {
		OCardBase on = null;
		for (OObject o = obj; o != null && on == null; o = o.ownerObject()) if (o instanceof OCardBase b) on = b;
		if (on instanceof OCard c && c.panelNamed(Dialogues.PANEL) == null && c.bg != null) on = c.bg;
		if (on != null) return choicesOf(on.panelNamed(Dialogues.PANEL));
		OStack st = ScriptLint.stackOf(obj);
		int most = -1;
		if (st != null) {
			for (OBackground b : st.backgroundsInOrder()) most = Math.max(most, choicesOf(b.panelNamed(Dialogues.PANEL)));
			for (OCard c : new ArrayList<>(st.cdCacheList)) if (c.stack == st) most = Math.max(most, choicesOf(c.panelNamed(Dialogues.PANEL)));
		}
		return most;
	}
	private static int choicesOf(OPanel p) {
		if (p == null) return -1;
		HashSet<String> names = new HashSet<>();
		for (OObject o : p.members()) if (o instanceof OButton && o.name != null) names.add(o.name.strip().toLowerCase(Locale.ROOT));
		int n = 0;
		while (names.contains("choice " + (n + 1))) n++;
		return n;
	}

	// ================================================================== the checker

	/** The script's dialogues as handlers of the script in {@code lines} (changed in place), so that the checks of handlers look
	 *  at their statements and expressions too; one that cannot be read is left out: it has errors of its own */
	static List<DialogueScript> asHandlers(ArrayList<String> lines) {
		List<DialogueScript> all = DialogueScript.of(lines);
		int n = 0;
		for (DialogueScript d : all) {
			d.steps();
			for (int i = d.first; i <= d.last; i++) lines.set(i, "");
			if (d.problems.isEmpty() && d.last > d.first) d.asHandler("hzdialogue" + ++n + "line", lines);
		}
		return all;
	}

	/** What is wrong with the dialogues as such: lines that cannot be read, names, choices there are no buttons for */
	static void check(List<DialogueScript> dialogues, List<String> lines, ScriptLint.Names names, ScriptLint.Sink sink) {
		HashMap<String, Integer> first = new HashMap<>();
		for (DialogueScript d : dialogues) {
			for (DialogueScript.Problem p : d.problems) sink.report(p.line(), false, p.error().template(), p.error().templateArgs());
			if (d.name.isEmpty()) continue;
			Integer at = first.putIfAbsent(d.name.toLowerCase(Locale.ROOT), d.first);
			if (at != null) sink.report(d.first, true, "The dialogue \"{0}\" is already on line {1}; this one is never shown.", d.name, at + 1);
		}
		if (names == null || names.dialogues == null) return; // (the script of no stack: the others are not known)
		HashSet<String> started = new HashSet<>(names.startedDialogues);
		for (int line = 0; line < lines.size(); line++) {
			String s = lines.get(line);
			if (s == null || !s.toLowerCase(Locale.ROOT).contains("dialogue")) continue;
			String code = TTalk.withoutComment(s).stripTrailing();
			java.util.regex.Matcher m = START.matcher(code);
			while (m.find()) {
				started(m, code, started);
				if (m.group(1) != null) known(m.group(2).strip(), line, first, names, sink);
			}
		}
		for (DialogueScript d : dialogues) for (DialogueScript.Row r : d.rows) if (r.kind == DialogueScript.Kind.JUMP && r.problem == null) {
			started.add(r.code.toLowerCase(Locale.ROOT));
			known(r.code, r.line, first, names, sink);
		}
		for (DialogueScript d : dialogues) {
			if (!d.name.isEmpty() && d.problems.isEmpty() && !started.contains("") && !started.contains(d.name.toLowerCase(Locale.ROOT)))
				sink.report(d.first, true, "Nothing starts this dialogue: start dialogue \"{0}\"", d.name);
			for (DialogueScript.Step s : d.steps()) {
				if (s.op != DialogueScript.Op.CHOOSE) continue;
				int always = 0;
				for (DialogueScript.Choice c : s.choices) if (c.row.condition == null) always++;
				if (always > Dialogues.CHOICES) sink.report(s.line, false, "A choose shows {0} choices at most", Dialogues.CHOICES);
				else if (names.dialogueChoices >= 0 && always > names.dialogueChoices && !started.contains(ELSEWHERE + d.name.toLowerCase(Locale.ROOT)))
					sink.report(s.line, true, "The panel Dialogue has buttons for {0} choices, and here are {1}", names.dialogueChoices, always);
			}
		}
	}
	private static void known(String name, int line, HashMap<String, Integer> here, ScriptLint.Names names, ScriptLint.Sink sink) {
		String k = name.toLowerCase(Locale.ROOT);
		if (!k.isEmpty() && !here.containsKey(k) && !names.dialogues.contains(k)) sink.report(line, true, "There is no dialogue named \"{0}\" in this stack", name);
	}

	// ================================================================== the editor

	/** What a part of a dialogue's line is, for its colour */
	enum Part { HEAD, NAME, FACE, MARK, VALUE, TAG, JUMP, COMMENT }
	record Span(int from, int to, Part part) { }

	/** The coloured parts of one line inside a dialogue (its talk has none); of a ! line the mark alone */
	static List<Span> spans(String line, DialogueScript.Row r) {
		ArrayList<Span> out = new ArrayList<>();
		int from = 0, to = line.length();
		while (from < to && Character.isWhitespace(line.charAt(from))) from++;
		if (from == to) return out;
		switch (r.kind) {
			case COMMENT: out.add(new Span(from, to, Part.COMMENT)); return out;
			case CHOOSE: case END_CHOOSE: out.add(new Span(from, to, Part.MARK)); return out;
			case JUMP: out.add(new Span(from, to, Part.JUMP)); return out;
			case RUN: out.add(new Span(from, from + 1, Part.MARK)); return out;
			case SAY: case MORE: case OPTION: break;
			default: return out;
		}
		int text = from;
		if (r.nameTo > r.nameFrom) {
			out.add(new Span(r.nameFrom, r.nameTo, Part.NAME));
			if (r.faceTo > r.faceFrom) out.add(new Span(r.faceFrom, r.faceTo, Part.FACE));
			text = r.nameTo;
		}
		else out.add(new Span(from, from + 1, Part.MARK));
		int tags = r.tagsFrom > 0 ? Math.min(r.tagsFrom, to) : to;
		for (int i = text; i < tags; i++) {
			if (line.charAt(i) != '{') continue;
			if (i + 1 < tags && line.charAt(i + 1) == '{') { i++; continue; }
			int end = i + 1;
			while (end < tags && line.charAt(end) != '}') end++;
			if (end < tags) out.add(new Span(i, end + 1, Part.VALUE));
			i = end;
		}
		if (tags < to) out.add(new Span(tags, to, Part.TAG));
		return out;
	}

	/** The level (of two spaces) of each line of the dialogues, -1: a line of something else. The lines of choose and of its
	 *  choices' bodies are further in, and those of ! if, ! repeat … */
	static int[] indents(List<String> lines) {
		if (!DialogueScript.any(lines)) return null;
		int[] level = new int[lines.size()];
		java.util.Arrays.fill(level, -1);
		for (DialogueScript d : DialogueScript.of(lines)) {
			ArrayList<String> open = new ArrayList<>(); // choose, choice, then (an if), repeat …
			String before = ""; // the statement before: a one-line if may have an else of its own
			level[d.first] = 0;
			for (DialogueScript.Row r : d.rows) {
				int at = open.size() + 1;
				switch (r.kind) {
					case CHOOSE: open.add("choose"); break;
					case OPTION:
						if (top(open).equals("choice")) open.remove(open.size() - 1);
						at = open.size() + 1;
						open.add("choice");
						break;
					case END_CHOOSE: {
						int k = open.lastIndexOf("choose");
						if (k >= 0) while (open.size() > k) open.remove(open.size() - 1);
						at = open.size() + 1;
						break;
					}
					case RUN: {
						String[] w = TTalk.splitScriptWords(TTalk.withoutComment(r.code).toLowerCase(Locale.ROOT));
						if (w.length == 0 || w[0].isEmpty()) break;
						String last = w[w.length - 1], top = top(open);
						if (w[0].equals("end") && w.length > 1 && top.equals(w[1].equals("if") ? "then" : w[1])) { open.remove(open.size() - 1); at--; }
						else if (w[0].equals("else") && top.equals("then") && !before.equals("if")) { open.remove(open.size() - 1); at--; }
						else if (top.equals("switch") && (w[0].equals("case") || w[0].equals("default")) || top.equals("try") && (w[0].equals("catch") || w[0].equals("finally"))) at--;
						if (last.equals("then") || last.equals("else")) open.add("then");
						else if (w[0].equals("repeat") || w[0].equals("switch") || w[0].equals("try")) open.add(w[0]);
						else if (w[0].equals("create") && w.length > 1 && w[1].equals("closure")) open.add("closure");
						before = (w[0].equals("if") || w[0].equals("else") && w.length > 1 && w[1].equals("if")) && !last.equals("then") ? "if" : w[0];
						break;
					}
					case RUN_MORE: at++; break;
					default: break;
				}
				level[r.line] = at;
			}
			level[d.last] = DialogueScript.isEnd(lines.get(d.last)) ? 0 : level[d.last];
		}
		return level;
	}
	private static String top(ArrayList<String> open) { return open.isEmpty() ? "" : open.get(open.size() - 1); }

	// ================================================================== completion

	/** The row of a line inside one of the script's dialogues (not its first and last), or null */
	static DialogueScript.Row rowAt(List<String> lines, int line) {
		if (!DialogueScript.any(lines)) return null;
		for (DialogueScript d : DialogueScript.of(lines)) if (line > d.first && (line < d.last || line == d.last && !DialogueScript.isEnd(lines.get(line))))
			for (DialogueScript.Row r : d.rows) if (r.line == line) return r;
		return null;
	}
}
