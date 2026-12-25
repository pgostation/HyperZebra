import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The script errors met in HyperZebra while it runs (the user's play, a click, an idle handler …), kept in memory for an AI
 * assistant connected over the live link to read (get_app_errors, get_user_focus, wait_for_user): what the user saw in the
 * error dialog. Installed at launch (LiveLink.startUp) as TTalk's error listener, chained to the one there; an assistant's own
 * run (LiveRun) chains to it in turn, and its errors are marked as the assistant's. The newest 100 are kept.
 */
final class AppErrorLog {
	private AppErrorLog() {}

	/** One error where it happened (the innermost statement) */
	record Entry(int number, long at, String message, OObject object, int line, String statement, String inMessage, boolean byAssistant) {}

	private static final int KEPT = 100;
	private static final ArrayDeque<Entry> entries = new ArrayDeque<>();
	private static int count;
	/** the error noted last: the same one unwinding through its handlers is told again (TTalk), noted once */
	private static Throwable last;
	private static boolean installed;

	static synchronized void install() {
		if (installed) return;
		installed = true;
		TTalk.ScriptErrorListener kept = TTalk.scriptErrorListener;
		TTalk.scriptErrorListener = (e, object, script, line) -> {
			note(e, object, script, line);
			if (kept != null) kept.scriptError(e, object, script, line);
		};
	}

	private static synchronized void note(xTalkException e, OObject object, ArrayList<String> script, int line) {
		for (Throwable t = e; t != null; t = t.getCause()) if (t == last) { last = e; return; }
		last = e;
		if (e.repeated) return; // (the error whose dialog was just cancelled, again: HyperZebra shows nothing)
		String statement = script != null && line >= 0 && line < script.size() ? script.get(line).trim() : "";
		count++;
		entries.addLast(new Entry(count, System.currentTimeMillis(), LiveRun.english(e), object, line, statement, TTalk.runningMessage(),
			LiveRun.active()));
		while (entries.size() > KEPT) entries.removeFirst();
	}

	/** How many errors were met since launch */
	static synchronized int count() { return count; }

	/** The errors kept whose number is above since, oldest first (at most limit: the newest of them) */
	static synchronized List<Entry> since(int since, int limit) {
		List<Entry> out = new ArrayList<>();
		for (Entry e : entries) if (e.number > since) out.add(e);
		return out.size() > limit ? new ArrayList<>(out.subList(out.size() - limit, out.size())) : out;
	}

	/** An entry as the assistant reads it; view names the objects of the stack in front (else only by key) */
	static Map<String, Object> json(Entry e, HzMcp view, OStack front) {
		Map<String, Object> m = LspJson.obj("number", e.number, "at", java.time.Instant.ofEpochMilli(e.at).toString(), "error", e.message);
		if (e.object != null) {
			m.put("object", HzMcp.key(e.object));
			OStack of = TTalk.stackOf(e.object);
			if (view != null && of == front) { try { m.put("ref", view.ref(e.object)); } catch (RuntimeException ignored) { } }
			else if (of != null) m.put("stack", of.name);
		}
		if (e.line >= 0) m.put("line", e.line + 1);
		if (!e.statement.isEmpty()) m.put("statement", e.statement);
		if (e.inMessage != null && !e.inMessage.isEmpty()) m.put("inMessage", e.inMessage);
		if (e.byAssistant) m.put("byAssistant", true);
		return m;
	}
}
