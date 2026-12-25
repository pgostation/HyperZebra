import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * hz mcp's rename_symbol: a name (a handler's, a function's, a variable's, a global's, a property's …) changed in every
 * script of the stack at once, as a whole word and in any case, outside comments, and outside quoted strings unless
 * in_strings (then a whole-word match inside a string changes too: send "doIt" to …). The places it stays (in strings, in
 * comments) are given for the assistant to look at; dry_run only shows what would change. A HyperZebraTalk word of the
 * language is never renamed, and a name a handler already has is refused unless force (the two would become one).
 * <p>
 * The same for the working copy (each script a change of list_changes) and for the stack open in the app (each a save in the
 * Script Editor, one record of its history: LiveLinkTools); put does the change, check refuses a script before anything.
 */
final class HzMcpRename {
	private HzMcpRename() {}

	/** The most lines shown for an object, the most places left shown */
	static final int LINES_SHOWN = 20, LEFT_SHOWN = 50;

	/** One script's change */
	record Edit(OObject object, String after, int count, List<Object> lines) {}

	static Map<String, Object> rename(HzMcp v, OStack st, Map<String, Object> a, HzMcpHistory.Check check, HzMcpHistory.Put put) throws HzMcp.ToolError {
		String from = HzMcp.need(a, "old").trim(), to = HzMcp.need(a, "new").trim();
		if (!isName(from)) throw new HzMcp.ToolError("old: one word (a handler's, a variable's … name), not \"" + from + "\"");
		if (!isName(to)) throw new HzMcp.ToolError("new: one word of letters, digits and _ that starts with a letter, not \"" + to + "\"");
		if (from.equals(to)) throw new HzMcp.ToolError("old and new are the same name");
		String fromLower = from.toLowerCase(Locale.ROOT), toLower = to.toLowerCase(Locale.ROOT);
		boolean inStrings = HzMcp.bool(a, "in_strings", false), dry = HzMcp.bool(a, "dry_run", false), force = HzMcp.bool(a, "force", false);
		if (builtIn(fromLower) && !force) throw new HzMcp.ToolError(from + " is a word of HyperZebraTalk too (a command, function or message): the "
			+ "statements that use the built-in one would change as well. dry_run: true shows what would change; force: true renames anyway");
		if (builtIn(toLower)) throw new HzMcp.ToolError(to + " is a word of HyperZebraTalk itself: give another name");
		String within = HzMcp.str(a, "within");
		List<OObject> all = HzMcp.allObjects(st);
		List<OObject> objects = within == null || within.isBlank() ? all : List.of(v.objectOf(within));
		if (!fromLower.equals(toLower) && !force) {
			// (two handlers would become one name: a handler of the old name and one of the new; the old name's places left
			// after a rename, in strings, may go to the new one)
			OObject hasOld = null, hasNew = null;
			for (OObject o : all) {
				String t = HzMcp.scriptText(o);
				if (hasOld == null && handles(t, fromLower)) hasOld = o;
				if (hasNew == null && handles(t, toLower)) hasNew = o;
			}
			if (hasOld != null && hasNew != null)
				throw new HzMcp.ToolError(v.label(hasNew) + " already has a handler " + to + " (and " + v.label(hasOld) + " one of " + from
					+ "): after the rename the two would be one name. Give another name, or force: true to rename anyway");
		}

		List<Edit> edits = new ArrayList<>();
		List<Object> inStr = new ArrayList<>(), inComments = new ArrayList<>();
		int[] leftCounts = {0, 0};
		int total = 0;
		for (OObject o : objects) {
			if (HzMcp.key(o) == null) continue; // (a spawned sprite: its template's script is the one)
			String text = HzMcp.scriptText(o);
			if (text.isEmpty() || !text.toLowerCase(Locale.ROOT).contains(fromLower)) continue;
			String[] lines = text.split("\n", -1);
			List<Object> shown = new ArrayList<>();
			int count = 0;
			for (int i = 0; i < lines.length; i++) {
				int[] n = {0, 0, 0}; // changed, in strings left, in comments
				String after = renameLine(lines[i], fromLower, to, inStrings, n);
				if (n[1] > 0) { leftCounts[0]++; if (inStr.size() < LEFT_SHOWN) inStr.add(place(v, o, i, lines[i])); }
				if (n[2] > 0) { leftCounts[1]++; if (inComments.size() < LEFT_SHOWN) inComments.add(place(v, o, i, lines[i])); }
				if (n[0] == 0) continue;
				count += n[0];
				if (shown.size() < LINES_SHOWN) shown.add(LspJson.obj("line", i + 1, "before", lines[i].strip(), "after", after.strip()));
				lines[i] = after;
			}
			if (count == 0) continue;
			total += count;
			edits.add(new Edit(o, String.join("\n", lines), count, shown));
		}

		Map<String, Object> m = new LinkedHashMap<>();
		m.put("renamed", from + " → " + to);
		m.put("count", total);
		if (!dry) for (Edit e : edits) check.check(e.object); // (refused before anything changes)
		List<Object> changed = new ArrayList<>();
		Map<String, Object> problems = new LinkedHashMap<>();
		for (Edit e : edits) {
			Map<String, Object> c = LspJson.obj("key", HzMcp.key(e.object), "object", v.label(e.object), "count", e.count, "lines", e.lines);
			if (e.lines.size() < e.count) c.put("linesNote", "the first " + e.lines.size() + " lines changed");
			changed.add(c);
			if (dry) continue;
			Map<String, Object> r = put.put(e.object, e.after);
			Object ps = r.get("problems");
			if (ps instanceof List<?> l && !l.isEmpty()) problems.put(HzMcp.key(e.object), ps);
		}
		m.put("changed", changed);
		if (leftCounts[0] > 0) {
			m.put("leftInStrings", inStr);
			m.put("stringsNote", leftCounts[0] + " line(s) have it inside quotes (send \"" + from + "\" to …, do, a name of a part): not changed; "
				+ "in_strings: true changes those too, when they name the same thing");
		}
		if (leftCounts[1] > 0) m.put("leftInComments", inComments);
		if (!problems.isEmpty()) m.put("problems", problems);
		if (dry) m.put("dryRun", "Nothing was changed: without dry_run these scripts change.");
		if (total == 0) m.put("note", "No script of " + (within == null || within.isBlank() ? "the stack" : v.label(objects.get(0))) + " has " + from + " as a word"
			+ (leftCounts[0] + leftCounts[1] > 0 ? " outside strings and comments" : ""));
		else m.put("otherStacks", "Only this stack's scripts: the stacks it uses (start using, another stack's behaviors) and Home are not changed "
			+ "(search_stacks finds " + from + " in the stacks around it)");
		return m;
	}

	private static Map<String, Object> place(HzMcp v, OObject o, int line, String text) {
		return LspJson.obj("key", HzMcp.key(o), "object", v.label(o), "line", line + 1, "text", text.strip());
	}

	/** A name: letters, digits and _, from a letter */
	static boolean isName(String s) {
		if (s.isEmpty() || !Character.isLetter(s.charAt(0))) return false;
		for (int i = 0; i < s.length(); i++) if (!ScriptCompletion.isWordChar(s.charAt(i)) || s.charAt(i) == '.') return false;
		return true;
	}

	/** A word of the language (a keyword, a command, a function, a system message's command) */
	static boolean builtIn(String lower) {
		return ScriptLint.builtinCommands().contains(lower) || ScriptLint.builtinFunctions().contains(lower)
			|| List.of("on", "end", "function", "if", "then", "else", "repeat", "exit", "next", "pass", "return", "global", "do", "send",
				"me", "it", "the", "of", "to", "into", "with", "and", "or", "not", "is", "in", "card", "background", "stack", "button", "field").contains(lower);
	}

	/** Whether the script has a handler of that name (on, function, getProp, setProp, private …) */
	static boolean handles(String script, String lower) {
		for (String l : script.split("\n")) {
			String[] w = l.trim().toLowerCase(Locale.ROOT).split("\\s+");
			if (w.length >= 2 && (w[0].equals("on") || w[0].equals("function") || w[0].equals("getprop") || w[0].equals("setprop"))
				&& w[1].equals(lower)) return true;
			if (w.length >= 3 && w[0].equals("private") && (w[1].equals("on") || w[1].equals("function")) && w[2].equals(lower)) return true;
		}
		return false;
	}

	/** The line with the word renamed where it stands as a word: n[0] changed, n[1] left in strings, n[2] in its comment */
	static String renameLine(String line, String fromLower, String to, boolean inStrings, int[] n) {
		int comment = LspWorkspace.commentStart(line);
		int end = comment < 0 ? line.length() : comment;
		StringBuilder b = new StringBuilder(line.length() + 8);
		boolean q = false;
		int i = 0;
		while (i < end) {
			char ch = line.charAt(i);
			if (ch == '"') { q = !q; b.append(ch); i++; continue; }
			if (!ScriptCompletion.isWordChar(ch) || i > 0 && ScriptCompletion.isWordChar(line.charAt(i - 1))) { b.append(ch); i++; continue; }
			int e = i;
			while (e < end && ScriptCompletion.isWordChar(line.charAt(e))) e++;
			String word = line.substring(i, e);
			if (word.toLowerCase(Locale.ROOT).equals(fromLower)) {
				if (!q || inStrings) { b.append(to); n[0]++; }
				else { b.append(word); n[1]++; }
			} else b.append(word);
			i = e;
		}
		if (comment >= 0) {
			String rest = line.substring(comment);
			if (wordIn(rest, fromLower)) n[2]++;
			b.append(rest);
		}
		return b.toString();
	}

	private static boolean wordIn(String text, String lower) {
		String t = text.toLowerCase(Locale.ROOT);
		for (int at = t.indexOf(lower); at >= 0; at = t.indexOf(lower, at + 1)) {
			boolean before = at == 0 || !ScriptCompletion.isWordChar(t.charAt(at - 1));
			int e = at + lower.length();
			boolean after = e >= t.length() || !ScriptCompletion.isWordChar(t.charAt(e));
			if (before && after) return true;
		}
		return false;
	}
}
