import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The dialogues of a whole stack (DIALOGUE-SPEC-ja.md §10): what each one says, line by line (hz dialogue: the table for who
 * reads the talk or records it), and where each one goes: its choices, its =&gt; and start dialogue, also those of the
 * handlers its lines run (the Dialogue Flow window). {@link DialogueScript} reads the scripts; nothing is run.
 */
final class DialogueMap {
	/** A dialogue and the object whose script has it */
	static final class Entry {
		final OObject object;
		final DialogueScript script;
		/** What shows of it as a box: its choices and where it goes on, in their order */
		final List<Spot> spots = new ArrayList<>();
		/** What starts it from a handler: "on mouseUp" */
		final List<Start> starts = new ArrayList<>();
		Entry(OObject object, DialogueScript script) { this.object = object; this.script = script; }
		String name() { return script.name; }
	}
	/** A line of a dialogue that leads somewhere, or a choice. depth: the choices it is in; line: from 0 */
	static final class Spot {
		final boolean choice;
		final String text;
		final int line, depth;
		final List<Link> links = new ArrayList<>();
		Spot(boolean choice, String text, int line, int depth) { this.choice = choice; this.text = text; this.line = line; this.depth = depth; }
	}
	/** On to a dialogue. to: null when the stack has none of the name ("": worked out as it runs); through: the handler that
	 *  starts it, or null */
	record Link(String name, Entry to, String through) { }
	record Start(OObject object, String handler, int line) { }

	/** A line of the table. number: from 1 in its dialogue, talk and choices together; text: {0} as it is written, with its
	 *  {values}; key: what a translation finds it by; line: in the script, from 0 */
	record Line(Entry in, int number, boolean choice, String name, String face, String text, String key, String voice, String when, int line) { }

	final List<Entry> entries = new ArrayList<>();
	private final Map<OObject, List<Entry>> byObject = new HashMap<>();
	private final Map<OObject, Map<String, int[]>> handlers = new HashMap<>();

	static DialogueMap of(OStack st) {
		DialogueMap m = new DialogueMap();
		if (st == null) return m;
		List<OObject> all = HzMcp.allObjects(st);
		for (OObject o : all) for (DialogueScript d : DialogueScript.of(script(o))) {
			Entry e = new Entry(o, d);
			m.entries.add(e);
			m.byObject.computeIfAbsent(o, k -> new ArrayList<>()).add(e);
		}
		if (m.entries.isEmpty()) return m;
		for (Entry e : m.entries) m.read(e);
		for (OObject o : all) m.readStarts(o, false);
		for (OObject o : all) m.readStarts(o, true);
		for (Entry e : m.entries) e.starts.sort(java.util.Comparator.comparing((Start a) -> a.object != e.object).thenComparingInt(Start::line));
		return m;
	}
	/** The lines of an object's script as they are now (a copy: the script may be changed while it is looked at) */
	private static List<String> script(OObject o) {
		List<String> s = o.scriptList;
		if (s == null) return List.of();
		try { return new ArrayList<>(s); } catch (RuntimeException e) { return List.of(); }
	}

	// ================================================================== the table

	/** All that is said, in the order it is written. ruby: the texts with their readings (｜漢字《よみ》) */
	List<Line> lines(boolean ruby) {
		List<Line> out = new ArrayList<>();
		for (Entry e : entries) {
			int n = 0;
			List<DialogueScript.Row> rows = e.script.rows;
			for (int i = 0; i < rows.size(); i++) {
				DialogueScript.Row r = rows.get(i);
				boolean choice = r.kind == DialogueScript.Kind.OPTION;
				if (!choice && r.kind != DialogueScript.Kind.SAY || r.text == null) continue;
				DialogueScript.Words w = new DialogueScript.Words();
				w.pieces.addAll(r.text.pieces);
				w.expressions.addAll(r.text.expressions);
				for (int k = i + 1; !choice && k < rows.size(); k++) {
					DialogueScript.Row more = rows.get(k);
					if (more.kind == DialogueScript.Kind.BLANK || more.kind == DialogueScript.Kind.COMMENT) continue;
					if (more.kind != DialogueScript.Kind.MORE || more.text == null) break;
					w.newLine(more.text);
				}
				out.add(new Line(e, ++n, choice, r.name == null ? "" : written(r.name, ruby), r.face, written(w, ruby), w.key(),
					r.voice == null ? "" : r.voice.matches("\"[^\"]*\"") ? r.voice.substring(1, r.voice.length() - 1) : r.voice, when(r), r.line));
			}
		}
		return out;
	}
	/** A text as the writer sees it: {expressions} in it */
	private static String written(DialogueScript.Words w, boolean ruby) {
		StringBuilder b = new StringBuilder(w.pieces.get(0));
		for (int i = 0; i < w.expressions.size(); i++) b.append('{').append(w.expressions.get(i)).append('}').append(w.pieces.get(i + 1));
		return ruby ? b.toString() : DialogueScript.plain(b.toString());
	}
	/** The [ ] at the line's end but its voice, as they are written */
	private static String when(DialogueScript.Row r) {
		StringBuilder b = new StringBuilder();
		if (r.condition != null) b.append("[if ").append(r.condition).append("] ");
		if (r.enabled != null) b.append("[enabled if ").append(r.enabled).append("] ");
		if (r.once) b.append("[once] ");
		if (r.cancel) b.append("[cancel] ");
		return b.toString().stripTrailing();
	}

	// ================================================================== where they go

	private void read(Entry e) {
		ArrayList<Spot> in = new ArrayList<>(); // the choices open now, the innermost last (null: a choose before its first choice)
		for (DialogueScript.Row r : e.script.rows) {
			Spot now = null;
			for (Spot s : in) if (s != null) now = s;
			switch (r.kind) {
				case CHOOSE: in.add(null); break;
				case END_CHOOSE: if (!in.isEmpty()) in.remove(in.size() - 1); break;
				case OPTION: {
					if (in.isEmpty() || r.text == null) break;
					Spot s = new Spot(true, written(r.text, false), r.line, in.size() - 1);
					e.spots.add(s);
					in.set(in.size() - 1, s);
					break;
				}
				case JUMP:
					if (r.problem == null) link(e, now, "=> " + r.code, r.line, in.size(), new Link(r.code, find(e.object, r.code), null));
					break;
				case RUN: {
					LinkedHashMap<String, Link> found = new LinkedHashMap<>();
					started(e.object, r.code, null, found, new HashSet<>());
					for (Link l : found.values()) link(e, now, r.code, r.line, in.size(), l);
					break;
				}
				default: break;
			}
		}
	}
	private static void link(Entry e, Spot in, String text, int line, int depth, Link l) {
		Spot last = e.spots.isEmpty() ? null : e.spots.get(e.spots.size() - 1);
		Spot s = in != null ? in : last != null && last.line == line ? last : null;
		if (s == null) e.spots.add(s = new Spot(false, text, line, depth));
		for (Link o : s.links) if (o.name.equalsIgnoreCase(l.name)) return;
		s.links.add(l);
	}

	/** The dialogue of the name along the message path of an object, or the only one of the stack that has it */
	private Entry find(OObject from, String name) {
		int guard = 0;
		for (OObject o = from; o != null && guard < 64; o = TTalk.nextInPath(o), guard++)
			for (OObject code : new OObject[] {o, TTalk.behaviorCode(o)}) if (code != null)
				for (Entry e : byObject.getOrDefault(code, List.of())) if (e.name().equalsIgnoreCase(name)) return e;
		Entry only = null;
		for (Entry e : entries) if (e.name().equalsIgnoreCase(name)) { if (only != null) return null; only = e; }
		return only;
	}

	private static final java.util.regex.Pattern START = java.util.regex.Pattern.compile("(?i)\\bstart\\s+dialogue\\b\\s*(?:\"([^\"]*)\"\\s*(?=$|with\\b|in\\b|else\\b))?");
	/** The message a statement sends: its first word, or the one after then and else, or the one in send "…" */
	private static final java.util.regex.Pattern CALL = java.util.regex.Pattern.compile("(?i)(?:\\bthen\\b|\\belse\\b|^)\\s*(?:send\\s+\"\\s*)?([\\p{L}_][\\p{L}\\p{N}_]*)");

	/** The dialogues a line of HyperZebraTalk starts, itself and through the handlers it calls (those of the message path) */
	private void started(OObject from, String code, String through, Map<String, Link> out, Set<String> seen) {
		for (String part : code.split("\n")) {
			String line = TTalk.withoutComment(part).strip();
			if (line.isEmpty()) continue;
			java.util.regex.Matcher m = START.matcher(line);
			while (m.find()) {
				String name = m.group(1) == null ? "" : m.group(1).strip();
				out.putIfAbsent(name.toLowerCase(Locale.ROOT), new Link(name, name.isEmpty() ? null : find(from, name), through));
			}
			m = CALL.matcher(line);
			while (m.find()) {
				String called = m.group(1).toLowerCase(Locale.ROOT);
				int guard = 0;
				for (OObject o = from; o != null && guard < 64; o = TTalk.nextInPath(o), guard++) {
					OObject code1 = handlers(o).containsKey(called) ? o : null;
					OObject b = TTalk.behaviorCode(o);
					if (code1 == null && b != null && handlers(b).containsKey(called)) code1 = b;
					if (code1 == null) continue;
					if (seen.add(System.identityHashCode(code1) + " " + called)) {
						int[] at = handlers(code1).get(called);
						List<String> s = script(code1);
						for (int i = at[0] + 1; i < at[1] && i < s.size(); i++) started(from, s.get(i) == null ? "" : s.get(i), through == null ? m.group(1) : through, out, seen);
					}
					break;
				}
			}
		}
	}

	/** A script's handlers: the name in lower case, its first and last line */
	private Map<String, int[]> handlers(OObject o) {
		return handlers.computeIfAbsent(o, k -> {
			Map<String, int[]> out = new HashMap<>();
			List<String> s = script(k);
			boolean[] talk = new boolean[s.size()];
			for (DialogueScript d : DialogueScript.of(s)) for (int i = d.first; i <= d.last && i < talk.length; i++) talk[i] = true;
			String inside = null;
			int first = 0;
			for (int i = 0; i < s.size(); i++) {
				String line = s.get(i);
				if (line == null || talk[i]) continue;
				if (inside != null) {
					if (DialogueScript.endOf(line, inside)) { out.putIfAbsent(inside, new int[] {first, i}); inside = null; }
					continue;
				}
				ScriptCompletion.HandlerInfo h = ScriptCompletion.handlerLine(line, "");
				if (h != null) { inside = h.name.toLowerCase(Locale.ROOT); first = i; }
			}
			return out;
		});
	}

	private static final java.util.regex.Pattern QUOTED = java.util.regex.Pattern.compile("\"([^\"]*)\"");

	/** What starts the dialogues from the handlers of an object's script. named: a dialogue no start dialogue names may have its
	 *  name given to a handler that starts it (holdBack "x", 3, "no way back"): the lines with its name in them */
	private void readStarts(OObject o, boolean named) {
		Set<Entry> without = new HashSet<>();
		if (named) for (Entry e : entries) if (e.starts.isEmpty() && !e.name().isEmpty()) without.add(e);
		if (named && without.isEmpty()) return;
		List<String> s = script(o);
		for (Map.Entry<String, int[]> h : handlers(o).entrySet())
			for (int i = h.getValue()[0] + 1; i < h.getValue()[1]; i++) {
				String line = s.get(i);
				if (line == null || !(named ? line.indexOf('"') >= 0 : line.toLowerCase(Locale.ROOT).contains("dialogue"))) continue;
				java.util.regex.Matcher m = (named ? QUOTED : START).matcher(TTalk.withoutComment(line).stripTrailing());
				while (m.find()) if (m.group(1) != null) {
					Entry e = find(o, m.group(1).strip());
					if (e != null && (!named || without.contains(e))) e.starts.add(new Start(o, s.get(h.getValue()[0]).strip(), i));
				}
			}
	}
}
