import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * get_script_history and restore_script: the Script Editor's Changes and History (ScriptHistory) for hz mcp, on its working
 * copy (the history read from disk, as the app keeps it for the stack's file) and, through the live link, on the stack open
 * in HyperZebra (LiveLinkTools: the app's own history). A kept version is the code a save replaced, newest first, as the
 * Script Editor's History lists it; a save has an id (its time in milliseconds) and the scripts it changed.
 */
final class HzMcpHistory {
	private HzMcpHistory() {}

	static final int DEFAULT_LIMIT = 20, MAX_LIMIT = 200;
	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

	/** A script the tools look at: its key in the history and in these tools, its label, its text now and its object (both null:
	 *  the object is gone, its saves are still on record) */
	record Script(String historyKey, String key, String label, String now, OObject obj) {}

	/** Sets an object's script as the tool does where it runs (hz mcp's working copy, or a save in the app); its reply */
	interface Put { Map<String, Object> put(OObject obj, String text) throws HzMcp.ToolError; }
	/** Refuses a script that cannot be put back now (the user is editing it in the app), before anything is changed */
	interface Check { void check(OObject obj) throws HzMcp.ToolError; }

	// ------------------------------------------------------------------------------------------------ keys and times

	/** A history key ("cd 3001 btn 2") as these tools name the object ("card:3001:button:2"); null when it is not one of them */
	static String toolKey(String hk) {
		if (hk == null) return null;
		String[] w = hk.trim().split(" ");
		if (w.length == 1) return w[0].equals("stack") ? "stack" : null;
		if (w.length != 2 && w.length != 4) return null;
		String owner = w[0].equals("cd") ? "card" : w[0].equals("bg") ? "bg" : null;
		if (owner == null || !w[1].matches("\\d+")) return null;
		if (w.length == 2) return owner + ":" + w[1];
		if (!w[3].matches("\\d+")) return null;
		String kind = w[2].equals("btn") ? "button" : w[2].equals("fld") ? "field" : w[2].toLowerCase(Locale.ROOT);
		String k = owner + ":" + w[1] + ":" + kind + ":" + w[3];
		return HzMcp.isKey(k) ? k : null;
	}

	/** A tool's key as the history has it (null: a behavior's, which has no record of its own) */
	static String historyKey(String key) {
		String[] k = key.trim().toLowerCase(Locale.ROOT).split(":");
		if (k[0].equals("stack")) return "stack";
		if (!k[0].equals("card") && !k[0].equals("bg") || k.length < 2) return null;
		String owner = k[0].equals("card") ? "cd" : "bg";
		if (k.length == 2) return owner + " " + k[1];
		String kind = k[2].equals("button") ? "btn" : k[2].equals("field") ? "fld" : k[2];
		return owner + " " + k[1] + " " + kind + " " + k[3];
	}

	static String when(long millis) { return WHEN.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())); }

	private static int lines(String text) { return text == null || text.isEmpty() ? 0 : text.split("\n", -1).length; }

	private static int limit(Map<String, Object> a) {
		int n = HzMcp.num(a, "limit", DEFAULT_LIMIT);
		return Math.max(1, Math.min(MAX_LIMIT, n));
	}

	/** The script a reference names (on the thread that may read the stack): its object, else - a key - one that is gone but
	 *  still in the history */
	static Script script(HzMcp v, ScriptHistory h, String ref) throws HzMcp.ToolError {
		try {
			OObject o = v.objectOf(ref);
			if (o instanceof OBehavior) throw new HzMcp.ToolError(v.label(o) + "'s script has no history of its own (the Script Editor keeps none for behaviors)");
			if (HzMcp.key(o) == null) throw new HzMcp.ToolError(v.label(o) + " has no script kept in the stack, so no history");
			return new Script(ScriptHistory.keyOf(o), HzMcp.key(o), ScriptHistory.labelOf(o), HzMcp.scriptText(o), o);
		} catch (HzMcp.ToolError e) {
			String hk = HzMcp.isKey(ref) ? historyKey(ref) : null;
			ScriptHistory.Save last = hk == null ? null : h.lastSaveOf(hk);
			if (last == null) throw e;
			return new Script(hk, ref.trim(), last.changeOf(hk).label, null, null);
		}
	}

	// ------------------------------------------------------------------------------------------------ reading

	/** The newest saves of the stack (no object asked) */
	static HzMcp.Reply saves(ScriptHistory h, Map<String, Object> a, OStack now) {
		int limit = limit(a);
		List<ScriptHistory.Save> all;
		synchronized (h) { all = new ArrayList<>(h.saves); }
		List<Object> list = new ArrayList<>();
		for (int i = all.size() - 1; i >= 0 && list.size() < limit; i--) list.add(saveJson(all.get(i), now));
		Map<String, Object> m = LspJson.obj("saves", list);
		if (all.size() > limit) m.put("more", all.size() - limit);
		m.put("note", all.isEmpty()
			? "No save is on record for this stack: the Script Editor's history keeps the code each save of a script replaced (set_script in the app, save_stack here, the user's saves)."
			: "Newest first. get_script_history {save_id} shows what one save changed; {object} lists one script's kept versions. "
				+ "restore_script {save_id} puts back every script of a save as it was before it; {object, version} one script.");
		return new HzMcp.Reply().json(m);
	}

	/** A save's script: its object in the stack now (null: gone) */
	private static OObject objectOf(OStack now, ScriptHistory.Change c) { return now == null ? null : ScriptHistory.find(now, c.key); }
	/** Its label: the object's now (in the language of the labels of its versions), else the one kept with the save */
	private static String labelOf(OObject o, ScriptHistory.Change c) { return o == null ? c.label : ScriptHistory.labelOf(o); }

	private static Map<String, Object> saveJson(ScriptHistory.Save s, OStack now) {
		List<Object> scripts = new ArrayList<>();
		for (ScriptHistory.Change c : s.changes) {
			int[] n = ScriptHistory.counts(ScriptHistory.diff(c.before, c.after));
			OObject o = objectOf(now, c);
			Map<String, Object> m = LspJson.obj("object", toolKey(c.key), "label", labelOf(o, c), "added", n[0], "removed", n[1]);
			if (o == null) m.put("gone", true);
			else if (!HzMcp.scriptText(o).equals(c.after)) m.put("changedSince", true);
			scripts.add(m);
		}
		Map<String, Object> m = LspJson.obj("saveId", s.time, "time", when(s.time));
		if (s.all) m.put("saveAll", true);
		m.put("scripts", scripts);
		return m;
	}

	/** One save: each script it changed, compared (save_id) */
	static HzMcp.Reply oneSave(ScriptHistory h, Map<String, Object> a, OStack now) throws HzMcp.ToolError {
		ScriptHistory.Save s = saveOf(h, a);
		StringBuilder b = new StringBuilder();
		for (ScriptHistory.Change c : s.changes) {
			if (b.length() > 0) b.append('\n');
			b.append("=== ").append(labelOf(objectOf(now, c), c)).append(toolKey(c.key) == null ? "" : " (" + toolKey(c.key) + ")").append('\n');
			b.append(diffText(c.before, c.after, "before the save of " + when(s.time), "what the save made it"));
		}
		Map<String, Object> m = saveJson(s, now);
		m.put("note", "Each script as the save changed it. restore_script {save_id: " + s.time + "} puts all of them back as they were before it"
			+ " (a script marked changedSince was changed again after it: that later change is undone too, and kept in the history).");
		return new HzMcp.Reply().json(m).text(b.toString());
	}

	static ScriptHistory.Save saveOf(ScriptHistory h, Map<String, Object> a) throws HzMcp.ToolError {
		long id;
		Object v = a.get("save_id");
		if (v instanceof Number n) id = n.longValue();
		else {
			try { id = Long.parseLong(String.valueOf(v).trim()); }
			catch (NumberFormatException e) { throw new HzMcp.ToolError("save_id: the saveId of a save, as get_script_history lists it"); }
		}
		ScriptHistory.Save s = h.saveAt(id);
		if (s == null) throw new HzMcp.ToolError("No save " + id + " is on record for this stack (get_script_history lists them; the oldest go after 400 saves)");
		return s;
	}

	/** One script's kept versions; with version, that version's text or a comparison as text */
	static HzMcp.Reply versions(ScriptHistory h, Script s, Map<String, Object> a, Map<String, Object> more) throws HzMcp.ToolError {
		List<ScriptHistory.Version> vs = h.versionsOf(s.historyKey);
		int limit = limit(a);
		Map<String, Object> m = LspJson.obj("object", s.key, "label", s.label);
		if (s.now == null) m.put("gone", true);
		else m.put("lines", lines(s.now));
		if (more != null) m.putAll(more);
		List<Object> list = new ArrayList<>();
		for (int i = 0; i < vs.size() && i < limit; i++) list.add(versionJson(vs.get(i), i + 1, s));
		m.put("versions", list);
		if (vs.size() > limit) m.put("more", vs.size() - limit);
		String text = null;
		if (a.get("version") != null) {
			int n = version(a, vs.size(), s);
			ScriptHistory.Version v = vs.get(n - 1);
			m.put("version", versionJson(v, n, s));
			String diff = HzMcp.str(a, "diff");
			if (diff == null || diff.isBlank()) text = v.text;
			else if (diff.equals("save")) text = diffText(v.text, v.save.changeOf(s.historyKey).after, "version " + n, "what the save of " + when(v.save.time) + " made it");
			else if (diff.equals("now")) {
				if (s.now == null) throw new HzMcp.ToolError(s.label + " is gone: there is no script now to compare with (diff \"save\", or no diff for the text)");
				text = diffText(v.text, s.now, "version " + n, "the script now");
			} else throw new HzMcp.ToolError("diff: \"save\" (what the save that replaced this version changed) or \"now\" (this version against the script now)");
		}
		m.put("note", vs.isEmpty()
			? "No save of this script is on record (the Script Editor's history keeps the code each save replaced)."
			: "Version 1 is the code the newest save of this script replaced, version 2 the one before it… "
				+ (text == null ? "get_script_history {object, version} gives one's text (diff \"now\" or \"save\" compares it); " : "")
				+ "restore_script {object, version} puts one back.");
		HzMcp.Reply r = new HzMcp.Reply().json(m);
		if (text != null) r.text(text);
		return r;
	}

	private static Map<String, Object> versionJson(ScriptHistory.Version v, int n, Script s) {
		Map<String, Object> m = LspJson.obj("version", n, "lines", lines(v.text), "replaced", when(v.save.time), "saveId", v.save.time);
		if (v.save.all) m.put("replacedBySaveAll", true);
		if (v.savedAt > 0) m.put("made", when(v.savedAt));
		if (s.now != null) {
			if (v.text.equals(s.now)) m.put("sameAsNow", true);
			else {
				int[] c = ScriptHistory.counts(ScriptHistory.diff(v.text, s.now));
				m.put("againstNow", LspJson.obj("added", c[0], "removed", c[1]));
			}
		}
		return m;
	}

	private static int version(Map<String, Object> a, int count, Script s) throws HzMcp.ToolError {
		int n = HzMcp.num(a, "version", 0);
		if (count == 0) throw new HzMcp.ToolError("No save of " + s.label + " is on record: there is no version to take");
		if (n < 1 || n > count) throw new HzMcp.ToolError("version: 1 (the code the newest save replaced) to " + count);
		return n;
	}

	/** a and b compared as a unified diff (2 lines around each change) */
	static String diffText(String a, String b, String from, String to) {
		List<ScriptHistory.DiffLine> d = ScriptHistory.diff(a, b);
		StringBuilder out = new StringBuilder("--- ").append(from).append("\n+++ ").append(to).append('\n');
		int n = d.size();
		boolean[] keep = new boolean[n];
		boolean any = false;
		for (int i = 0; i < n; i++)
			if (d.get(i).kind != ScriptHistory.SAME) { any = true; for (int j = Math.max(0, i - 2); j <= Math.min(n - 1, i + 2); j++) keep[j] = true; }
		if (!any) return out.append("(the same)\n").toString();
		for (int i = 0; i < n; ) {
			if (!keep[i]) { i++; continue; }
			int j = i, oldAt = -1, newAt = -1, olds = 0, news = 0;
			for (; j < n && keep[j]; j++) {
				ScriptHistory.DiffLine l = d.get(j);
				if (l.oldLine >= 0) { if (oldAt < 0) oldAt = l.oldLine; olds++; }
				if (l.newLine >= 0) { if (newAt < 0) newAt = l.newLine; news++; }
			}
			out.append("@@ -").append(oldAt + 1).append(',').append(olds).append(" +").append(newAt + 1).append(',').append(news).append(" @@\n");
			for (int k = i; k < j; k++) {
				ScriptHistory.DiffLine l = d.get(k);
				out.append(l.kind == ScriptHistory.ADDED ? '+' : l.kind == ScriptHistory.REMOVED ? '-' : ' ').append(l.text).append('\n');
			}
			i = j;
		}
		return out.toString();
	}

	// ------------------------------------------------------------------------------------------------ putting back

	/**
	 * restore_script: one script's kept version (object, version), or every script a save changed as it was before it
	 * (save_id), put back by put; check refuses before anything changes. st: the stack the objects are found in.
	 */
	static Map<String, Object> restore(HzMcp v, OStack st, ScriptHistory h, Map<String, Object> a, Check check, Put put) throws HzMcp.ToolError {
		boolean bySave = a.get("save_id") != null;
		if (bySave == (a.get("object") != null)) throw new HzMcp.ToolError("restore_script needs object and version (one script), or save_id (every script of one save)");
		if (!bySave) {
			Script s = script(v, h, HzMcp.need(a, "object"));
			List<ScriptHistory.Version> vs = h.versionsOf(s.historyKey);
			if (a.get("version") == null) throw new HzMcp.ToolError("restore_script needs \"version\" (get_script_history {object} lists them; 1 is the code the newest save replaced)");
			int n = version(a, vs.size(), s);
			if (s.obj == null) throw new HzMcp.ToolError(s.label + " is not in the stack any more: its code is kept (get_script_history {object, version} gives it), but there is no object to put it in");
			check.check(s.obj);
			Map<String, Object> m = put.put(s.obj, vs.get(n - 1).text);
			m.put("restored", "version " + n + " (the code the save of " + when(vs.get(n - 1).save.time) + " replaced)");
			return m;
		}
		ScriptHistory.Save save = saveOf(h, a);
		List<Object[]> back = new ArrayList<>();
		List<Object> gone = new ArrayList<>(), changedSince = new ArrayList<>();
		for (ScriptHistory.Change c : save.changes) {
			OObject o = ScriptHistory.find(st, c.key);
			if (o == null || HzMcp.key(o) == null) { gone.add(c.label); continue; }
			if (o.osaScript != null) { gone.add(c.label + " (a compiled AppleScript now)"); continue; }
			check.check(o);
			if (!HzMcp.scriptText(o).equals(c.after)) changedSince.add(HzMcp.key(o));
			back.add(new Object[] {o, c.before});
		}
		if (back.isEmpty()) throw new HzMcp.ToolError("Nothing to put back: no script that save changed is in the stack any more");
		List<Object> restored = new ArrayList<>();
		for (Object[] b : back) {
			Map<String, Object> r = put.put((OObject) b[0], (String) b[1]);
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("key", r.get("key"));
			one.put("object", r.get("object"));
			one.put("lines", r.get("lines"));
			if (r.get("problems") instanceof List<?> p && !p.isEmpty()) one.put("problems", p);
			restored.add(one);
		}
		Map<String, Object> m = LspJson.obj("saveId", save.time, "time", when(save.time), "restored", restored);
		if (!gone.isEmpty()) m.put("gone", gone);
		if (!changedSince.isEmpty()) m.put("changedSince", changedSince);
		return m;
	}
}
