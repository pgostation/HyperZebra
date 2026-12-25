import java.io.File;
import java.io.PrintStream;
import java.util.*;

/**
 * The HyperZebraTalk reference (HyperTalkReference.DATA) kept true, as LibreXTalk keeps its dictionary (its DIC-2, DIC-3):
 * <ul>
 * <li>every command, function, property and constant the interpreter knows is in the reference, as an entry's key or a
 *     word of its syntax (a synonym is written as an alternative there: {@code the hilite|highlite of …}), unless
 *     {@link #NOT_IN_REFERENCE} says why not;</li>
 * <li>every example that runs ("> " lines) runs in an empty stack whose card has a button "OK" and a field "Notes", as a
 *     handler of the card's script (so its variables are the handler's own, as in the scripts people write), without an
 *     error, and puts into the message box exactly its "= " lines;</li>
 * <li>every example, also those only shown (">! "), has no line Check Syntax calls an error.</li>
 * </ul>
 * Headless (the command line's core, as hz test runs it).
 */
public class ReferenceExamplesTest {

	/** Names the interpreter knows that the reference leaves out, and why */
	static final Map<String, String> NOT_IN_REFERENCE = new TreeMap<>(Map.ofEntries(
		Map.entry("encrypt", "only in a stack that came from OpenXTalk (the engine checks the stack's origin); elsewhere it does nothing or is an error"),
		Map.entry("decrypt", "only in a stack that came from OpenXTalk (the engine checks the stack's origin); elsewhere it does nothing or is an error"),
		Map.entry("move", "only in a stack that came from OpenXTalk (the engine checks the stack's origin); elsewhere it does nothing or is an error"),
		Map.entry("globalnames", "only in a stack that came from OpenXTalk (the engine checks the stack's origin); elsewhere it does nothing or is an error"),
		Map.entry("revenvironmentuserpluginspath", "only in a stack that came from OpenXTalk (the engine checks the stack's origin); elsewhere it does nothing or is an error"),
		Map.entry("startvalue", "only on a scrollbar converted from OpenXTalk (button style 11): set the style cannot make one"),
		Map.entry("endvalue", "only on a scrollbar converted from OpenXTalk (button style 11): set the style cannot make one"),
		Map.entry("thumbsize", "only on a scrollbar converted from OpenXTalk (button style 11): set the style cannot make one"),
		Map.entry("thumbposition", "only on a scrollbar converted from OpenXTalk (button style 11): set the style cannot make one"),
		Map.entry("lineinc", "only on a scrollbar converted from OpenXTalk (button style 11): set the style cannot make one"),
		Map.entry("pageinc", "only on a scrollbar converted from OpenXTalk (button style 11): set the style cannot make one"),
		Map.entry("navigationarrows", "OpenXTalk's: only kept so its scripts run (nothing in HyperZebra reads it)"),
		Map.entry("tooltipdelay", "OpenXTalk's: only kept so its scripts run (nothing in HyperZebra reads it)"),
		Map.entry("usesystemdate", "OpenXTalk's: only kept so its scripts run (nothing in HyperZebra reads it)"),
		Map.entry("dialogdata", "OpenXTalk's: only kept so its scripts run (nothing in HyperZebra reads it)"),
		Map.entry("executioncontexts", "OpenXTalk's: always the same value (empty, or a fixed version), so its scripts run"),
		Map.entry("qtversion", "OpenXTalk's: always the same value (empty, or a fixed version), so its scripts run"),
		Map.entry("frontscripts", "OpenXTalk's: always the same value (empty, or a fixed version), so its scripts run"),
		Map.entry("backscripts", "OpenXTalk's: always the same value (empty, or a fixed version), so its scripts run"),
		Map.entry("buildnumber", "OpenXTalk's: always the same value (empty, or a fixed version), so its scripts run"),
		Map.entry("checkhcfont", "the HyperCard Home stack's own function, answered empty so its scripts run"),
		Map.entry("titelwidth", "an older HyperZebra misspelling of titleWidth, kept so stacks saved with it still read")
	));

	static PrintStream out;
	static final List<String> failures = new ArrayList<>();
	static void fail(String what) { failures.add(what); }

	public static void main(String[] args) throws Exception {
		CliSession s = new CliSession(false);
		s.setUp("en", false);
		out = s.out;
		if (TTalk.commandSet == null) {
			java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init");
			init.setAccessible(true);
			if (TTalk.talk == null) TTalk.talk = new TTalk();
			init.invoke(TTalk.talk);
		}
		int checked = coverage();
		int[] ran = examples(s);
		int linted = lint();
		out.println("ReferenceExamplesTest: " + checked + " names of the interpreter, " + ran[0] + " examples run ("
			+ ran[1] + " shown only), " + linted + " checked for syntax");
		for (String f : failures) out.println("FAIL: " + f);
		out.println(failures.isEmpty() ? "ReferenceExamplesTest: all passed" : "ReferenceExamplesTest: " + failures.size() + " failure(s)");
		out.flush();
		System.exit(failures.isEmpty() ? 0 : 1);
	}

	// ---- every name the interpreter knows is in the reference ----

	static int coverage() {
		Set<String> words = new HashSet<>();
		StringBuilder all = new StringBuilder(" ");
		for (HyperTalkReference.Entry e : HyperTalkReference.entries()) {
			String text = (e.key + " " + e.syntax.replaceAll("<[^<>]*>", " ")).toLowerCase(Locale.ROOT).replace('`', ' ');
			for (String w : text.split("[^a-z0-9_]+")) if (!w.isEmpty()) words.add(w);
			all.append(text.replaceAll("[^a-z0-9_]+", " ")).append(' ');
		}
		Map<String, String> known = new TreeMap<>();
		for (String n : TTalk.commandSet) known.put(n, "command");
		for (String n : ScriptLint.functionNames()) known.put(n, "function");
		for (String n : Physics2D.COMMANDS) known.putIfAbsent(n.toLowerCase(Locale.ROOT), "command");
		for (String n : TTalk.propertySet) known.putIfAbsent(n, "property");
		for (String n : TTalk.constantSet) known.putIfAbsent(n, "constant");
		List<String> missing = new ArrayList<>();
		for (Map.Entry<String, String> k : known.entrySet()) {
			String name = k.getKey().toLowerCase(Locale.ROOT).strip();
			if (NOT_IN_REFERENCE.containsKey(name)) continue;
			boolean in = name.indexOf(' ') < 0 ? words.contains(name) : all.indexOf(" " + name + " ") >= 0;
			if (!in) missing.add(k.getValue() + " " + name);
		}
		for (String n : NOT_IN_REFERENCE.keySet())
			if (!known.containsKey(n)) fail("NOT_IN_REFERENCE lists " + n + ", which the interpreter does not know (take it out)");
		if (!missing.isEmpty())
			fail(missing.size() + " names the interpreter knows are not in the reference (an entry, or a word of a syntax): " + missing);
		return known.size();
	}

	// ---- the examples run as they say ----

	/** The parts every example's card has (HyperTalkReference's class comment says so) */
	static final String PARTS = "create button \"OK\"\ncreate field \"Notes\"";

	static int[] examples(CliSession s) throws Exception {
		int ran = 0, shown = 0;
		s.timeoutMillis = 10_000;
		for (HyperTalkReference.Entry e : HyperTalkReference.entries()) {
			if (!e.hasExample()) continue;
			if (!e.exampleRuns()) { shown++; continue; }
			ran++;
			s.ui.reset();
			CliSession.clearGlobals();
			File copy = s.blankStack(true);
			s.open(copy, false);
			CliSession.Outcome made = s.runScript(m -> HzCli.scriptValue(PARTS, m));
			if (!made.ok()) { fail("the parts of the examples' card: " + HzCli.describeError(made.error, null)); return new int[]{ ran, shown }; }
			List<String> got = new ArrayList<>();
			s.ui.output = got::add;
			String script = e.exampleScript();
			HZ.stack().curCard.setScript("on runReferenceExample\n" + script + "\nend runReferenceExample");
			CliSession.Outcome o = s.runScript(m -> HzCli.scriptValue("runReferenceExample", m));
			s.ui.output = text -> {};
			String expected = String.join("\n", e.exampleOutput());
			String actual = String.join("\n", got);
			String where = "the example of " + e.key + " (" + e.cats.get(0) + ")";
			if (!o.ok()) fail(where + " stopped: " + HzCli.describeError(o.error, null) + "\n    " + script.replace("\n", "\n    "));
			else if (!expected.equals(actual))
				fail(where + " put\n    [" + actual.replace("\n", "]\n    [") + "]\n  not\n    [" + expected.replace("\n", "]\n    [") + "]\n  running\n    "
					+ script.replace("\n", "\n    "));
		}
		return new int[]{ ran, shown };
	}

	// ---- and none of them has a syntax error ----

	static int lint() {
		int n = 0;
		ScriptLint.Names names = new ScriptLint.Names();
		for (HyperTalkReference.Entry e : HyperTalkReference.entries()) {
			if (!e.hasExample()) continue;
			n++;
			if (DialogueScript.isHead(e.exampleScript().split("\n")[0])) { // (it is written beside the handlers)
				for (ScriptArea.ScriptDiagnostic d : ScriptArea.analyzeScript(e.exampleScript(), null))
					if (!d.warning) fail("the example of " + e.key + ", line " + d.line + ": " + d.english);
				continue;
			}
			List<String> lines = new ArrayList<>();
			lines.add("on example");
			for (String l : e.exampleScript().split("\n")) lines.add("  " + l); // (the lines shown only too)
			lines.add("end example");
			ScriptLint.check(lines, names, (line, warning, message, a) -> {
				if (!warning) fail("the example of " + e.key + ", line " + line + ": " + International.format(message, a) + ": " + lines.get(Math.max(0, Math.min(lines.size() - 1, line))));
			});
		}
		return n;
	}
}
