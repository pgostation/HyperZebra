import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * hz test: unit tests written in HyperTalk.
 *
 * A test file (name.test.hts) is a script whose "on test…" handlers are the tests. It names the stack it tests in a comment
 * near the top (-- @stack ../MyStack.hzb, relative to the file) or the command line gives one (--stack). For every test the
 * stack is opened afresh from a copy, as HyperCard opens it (its opening messages run), so tests do not see each other's
 * changes and the file itself is never written. The test file's script is a stack in use ahead of it, the way a library
 * stack is: its handlers call the stack's handlers and refer to the current card's parts as any library would. setUp and
 * tearDown run around every test.
 *
 * The assertions are handlers of the test file (the library below), so a stack's own handler of the same name does not
 * take them: assert, assertFalse, assertEqual, assertNotEqual, assertContains, assertNotContains, assertMatches,
 * assertError, fail, skip; respondWith gives the next dialog's reply; dialogLog() and messageLog() are what was shown. A
 * failure is reported at the line of the test file that made the assertion.
 */
final class HzTest {
	private HzTest() {}

	/** The assertions and helpers (HyperTalk), after the test file's own lines. hzTest… are the runner's (TUtil's
	 *  systemMessageHook): they come at the end of the message path, after the stack's own handlers. */
	static final String LIBRARY = String.join("\n",
		"",
		"-- ---- hz test: the assertions (added by the runner) ----",
		"on assert pCondition, pMessage",
		"  hzTestCheck \"assert\", pCondition, empty, pMessage",
		"end assert",
		"on assertTrue pCondition, pMessage",
		"  hzTestCheck \"assert\", pCondition, empty, pMessage",
		"end assertTrue",
		"on assertFalse pCondition, pMessage",
		"  hzTestCheck \"assertFalse\", pCondition, empty, pMessage",
		"end assertFalse",
		"on assertEqual pActual, pExpected, pMessage",
		"  hzTestCheck \"assertEqual\", pActual, pExpected, pMessage",
		"end assertEqual",
		"on assertNotEqual pActual, pUnexpected, pMessage",
		"  hzTestCheck \"assertNotEqual\", pActual, pUnexpected, pMessage",
		"end assertNotEqual",
		"on assertContains pText, pPart, pMessage",
		"  hzTestCheck \"assertContains\", pText, pPart, pMessage",
		"end assertContains",
		"on assertNotContains pText, pPart, pMessage",
		"  hzTestCheck \"assertNotContains\", pText, pPart, pMessage",
		"end assertNotContains",
		"on assertMatches pText, pPattern, pMessage",
		"  hzTestCheck \"assertMatches\", pText, pPattern, pMessage",
		"end assertMatches",
		"on assertError pStatements, pExpected, pMessage",
		"  put \"none\" into tHzOutcome",
		"  put empty into tHzError",
		"  try",
		"    do pStatements",
		"  catch tHzError",
		"    put \"error\" into tHzOutcome",
		"  end try",
		"  hzTestCheckError tHzOutcome, tHzError, pExpected, pMessage, pStatements",
		"end assertError",
		"on fail pMessage",
		"  hzTestFail pMessage",
		"end fail",
		"on skip pReason",
		"  hzTestSkip pReason",
		"end skip",
		"on respondWith pButton, pText",
		"  hzTestRespond pButton, pText, the paramCount",
		"end respondWith",
		"function dialogLog",
		"  return hzTestLog(\"dialogs\")",
		"end dialogLog",
		"function messageLog",
		"  return hzTestLog(\"messages\")",
		"end messageLog",
		"");

	/** An assertion that did not hold: a script error of its own, at the test file's line */
	static final class Failure extends xTalkException {
		private static final long serialVersionUID = 1L;
		final String where; final int fileLine;
		Failure(String message, String where, int fileLine) { super("{0}", message); this.where = where; this.fileLine = fileLine; }
	}
	/** skip: the test ends, neither passed nor failed */
	static final class Skipped extends xTalkException {
		private static final long serialVersionUID = 1L;
		Skipped(String reason) { super("{0}", reason); }
	}

	/** A test file read */
	static final class TestFile {
		File file; String shownPath; List<String> lines = new ArrayList<>();
		String stack; String card; boolean startUp = true; Long timeoutMillis;
		List<String> tests = new ArrayList<>(); List<Integer> testLines = new ArrayList<>();
		boolean setUp, tearDown;
		String problem; // why it cannot run (no stack, two tests of one name)
	}

	enum Status { PASS, FAIL, ERROR, SKIP }

	static final class TestResult {
		TestFile file; String name; int line; Status status = Status.PASS; String message = ""; String detail = "";
		String where = ""; int failLine = -1; long millis; List<String> output = new ArrayList<>(), dialogs = new ArrayList<>();
	}

	private static final Pattern TEST_HANDLER = Pattern.compile("^\\s*on\\s+(test[A-Za-z0-9_]*)\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern HANDLER = Pattern.compile("^\\s*on\\s+([A-Za-z_][A-Za-z0-9_]*)\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern DIRECTIVE = Pattern.compile("^\\s*--\\s*@(stack|card|timeout|startup)\\s*(.*?)\\s*$", Pattern.CASE_INSENSITIVE);

	static int main(String[] a) throws Exception {
		List<String> paths = new ArrayList<>(), filters = new ArrayList<>();
		String stack = null, junit = null, lang = "en";
		boolean tap = false, failFast = false, list = false, verbose = false, realTime = false, warnings = false;
		long timeout = 30_000;
		for (int i = 0; i < a.length; i++) {
			String o = a[i];
			try {
				switch (o) {
					case "--stack": stack = a[++i]; break;
					case "--filter": filters.add(a[++i].toLowerCase(Locale.ROOT)); break;
					case "--junit": junit = a[++i]; break;
					case "--tap": tap = true; break;
					case "--fail-fast": failFast = true; break;
					case "--list": list = true; break;
					case "--timeout": timeout = Math.round(Double.parseDouble(a[++i]) * 1000); break;
					case "--real-time": realTime = true; break;
					case "--lang": lang = a[++i]; break;
					case "--verbose": case "-v": verbose = true; break;
					case "--warnings": warnings = true; break;
					default:
						if (o.startsWith("-")) return HzCli.usage("unknown option " + o);
						paths.add(o);
				}
			} catch (ArrayIndexOutOfBoundsException e) {
				return HzCli.usage(o + " needs a value");
			} catch (NumberFormatException e) {
				return HzCli.usage(o + " needs a number");
			}
		}
		if (paths.isEmpty()) paths.add(new File("tests").isDirectory() ? "tests" : ".");
		List<File> files = new ArrayList<>();
		for (String p : paths) {
			File f = new File(p);
			if (!f.exists()) return HzCli.usage("no such file or folder: " + p);
			if (f.isDirectory()) find(f, files); else files.add(f);
		}
		Collections.sort(files);
		List<TestFile> tests = new ArrayList<>();
		for (File f : files) tests.add(read(f, stack));

		PrintStream out = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
		int total = 0;
		for (TestFile t : tests) for (String n : t.tests) if (selected(t, n, filters)) total++;
		if (list) {
			for (TestFile t : tests) for (int k = 0; k < t.tests.size(); k++)
				if (selected(t, t.tests.get(k), filters)) out.println(t.shownPath + ":" + t.testLines.get(k) + " " + t.tests.get(k));
			return HzCli.OK;
		}
		boolean problems = false;
		for (TestFile t : tests) if (t.problem != null) problems = true;
		if (total == 0 && !problems) {
			System.err.println("hz test: no tests found (" + (files.isEmpty() ? "no *.test.hts files in " + String.join(", ", paths) : "no on test… handlers") + ")");
			return HzCli.USAGE;
		}

		CliSession s = new CliSession(verbose);
		s.setUp(lang, realTime);
		TalkWarnings.enabled = false; //the desktop's setting (PCARD) is not the command line's
		if (warnings) HzCli.watchWarnings(s, true);
		Runner r = new Runner(s, tap, failFast, timeout, filters, junit, total);
		return r.runAll(tests);
	}

	static boolean selected(TestFile t, String test, List<String> filters) {
		if (filters.isEmpty()) return true;
		String key = (t.shownPath + "::" + test).toLowerCase(Locale.ROOT);
		for (String f : filters) if (key.contains(f)) return true;
		return false;
	}

	/** The *.test.hts files in a folder and below (not in hidden folders, stacks, build or node_modules) */
	static void find(File dir, List<File> into) {
		File[] list = dir.listFiles();
		if (list == null) return;
		for (File f : list) {
			String n = f.getName();
			if (f.isDirectory()) {
				if (n.startsWith(".") || n.equals("node_modules") || n.equals("build") || n.toLowerCase(Locale.ROOT).endsWith(".hzb")) continue;
				find(f, into);
			} else if (n.toLowerCase(Locale.ROOT).endsWith(".test.hts")) into.add(f);
		}
	}

	static TestFile read(File f, String defaultStack) throws IOException {
		TestFile t = new TestFile();
		t.file = f;
		t.shownPath = shown(f);
		String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
		if (text.startsWith("\uFEFF")) text = text.substring(1);
		for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) t.lines.add(line);
		for (int i = 0; i < t.lines.size(); i++) {
			String line = t.lines.get(i);
			Matcher d = DIRECTIVE.matcher(line);
			if (d.matches()) {
				String key = d.group(1).toLowerCase(Locale.ROOT), value = d.group(2);
				if (value.length() > 1 && value.startsWith("\"") && value.endsWith("\"")) value = value.substring(1, value.length() - 1);
				switch (key) {
					case "stack": t.stack = new File(value).isAbsolute() ? value : new File(f.getAbsoluteFile().getParentFile(), value).getPath(); break;
					case "card": t.card = value; break;
					case "timeout": try { t.timeoutMillis = Math.round(Double.parseDouble(value) * 1000); } catch (NumberFormatException e) { t.problem = "@timeout needs a number of seconds (line " + (i + 1) + ")"; } break;
					case "startup": t.startUp = !value.equalsIgnoreCase("off") && !value.equalsIgnoreCase("false") && !value.equalsIgnoreCase("no"); break;
				}
				continue;
			}
			Matcher m = HANDLER.matcher(line);
			if (!m.find()) continue;
			String name = m.group(1);
			if (name.equalsIgnoreCase("setUp")) t.setUp = true;
			else if (name.equalsIgnoreCase("tearDown")) t.tearDown = true;
			else if (TEST_HANDLER.matcher(line).find()) {
				for (String other : t.tests) if (other.equalsIgnoreCase(name)) t.problem = "two handlers named " + name + " (line " + (i + 1) + ")";
				t.tests.add(name);
				t.testLines.add(i + 1);
			}
		}
		if (t.stack == null && defaultStack != null) t.stack = defaultStack;
		return t;
	}

	/** A path as the user gave it, relative to the current folder when it is inside it, with / (CI annotations) */
	static String shown(File f) {
		try {
			java.nio.file.Path here = new File("").getAbsoluteFile().toPath().normalize();
			java.nio.file.Path p = f.getAbsoluteFile().toPath().normalize();
			String s = p.startsWith(here) ? here.relativize(p).toString() : p.toString();
			return s.replace(File.separatorChar, '/');
		} catch (RuntimeException e) {
			return f.getPath();
		}
	}

	/** Runs the files' tests and reports them */
	static final class Runner {
		final CliSession s; final boolean tap, failFast; final long timeout; final List<String> filters; final String junit;
		final int total; final PrintStream out;
		final List<TestResult> results = new ArrayList<>();
		final boolean github = "true".equals(System.getenv("GITHUB_ACTIONS"));
		/** the test running now and the test file's stack in use (the library) */
		volatile TestResult current; OStack library; TestFile file;
		int tapNumber;
		long started;
		/** each stack copy as it was when a test opened it */
		final java.util.Map<File, String> copyContents = new java.util.HashMap<>();

		Runner(CliSession s, boolean tap, boolean failFast, long timeout, List<String> filters, String junit, int total) {
			this.s = s; this.tap = tap; this.failFast = failFast; this.timeout = timeout; this.filters = filters; this.junit = junit;
			this.total = total; this.out = s.out;
		}

		int runAll(List<TestFile> files) {
			started = System.nanoTime();
			TUtil.systemMessageHook = this::native_;
			s.ui.output = line -> { TestResult r = current; if (r != null) r.output.add(line); };
			s.onHardTimeout = () -> {
				TestResult r = current;
				if (r != null) { r.status = Status.ERROR; r.message = "Timed out and did not stop"; if (!results.contains(r)) results.add(r); }
				writeJunit();
			};
			if (tap) { out.println("TAP version 13"); out.println("1.." + total); }
			boolean stop = false;
			for (TestFile t : files) {
				if (stop) break;
				List<String> chosen = new ArrayList<>();
				for (String n : t.tests) if (selected(t, n, filters)) chosen.add(n);
				if (chosen.isEmpty() && t.problem == null) continue;
				if (!tap) out.println(t.shownPath);
				if (t.problem != null) {
					TestResult r = new TestResult();
					r.file = t; r.name = "(file)"; r.line = 1; r.status = Status.ERROR; r.message = t.problem;
					report(r);
					if (failFast) stop = true;
					continue;
				}
				library = libraryFor(t);
				file = t;
				for (String name : chosen) {
					TestResult r = runOne(t, name);
					report(r);
					if (failFast && (r.status == Status.FAIL || r.status == Status.ERROR)) { stop = true; break; }
				}
			}
			current = null;
			TUtil.systemMessageHook = null;
			summary();
			writeJunit();
			for (TestResult r : results) if (r.status == Status.FAIL || r.status == Status.ERROR) return HzCli.FAILED;
			return HzCli.OK;
		}

		/** The test file's script as a stack of its own (not opened: a library the test handlers are in) */
		OStack libraryFor(TestFile t) {
			OStack lib = new OStack(null);
			lib.name = t.file.getName().replaceFirst("(?i)\\.test\\.hts$", "").replaceFirst("(?i)\\.hts$", "");
			lib.rsrc = new Rsrc(lib);
			lib.setScript(String.join("\n", t.lines) + "\n" + LIBRARY);
			lib.changed = false;
			return lib;
		}

		TestResult runOne(TestFile t, String name) {
			TestResult r = new TestResult();
			r.file = t; r.name = name; r.line = t.testLines.get(t.tests.indexOf(name));
			current = r;
			long t0 = System.nanoTime();
			s.timeoutMillis = t.timeoutMillis != null ? t.timeoutMillis : timeout;
			s.ui.reset();
			CliSession.clearGlobals();
			try {
				File copy = t.stack == null ? s.blankStack(false) : s.copyOf(new File(t.stack), false);
				String before = copyContents.get(copy);
				if (before != null && !before.equals(CliSession.contents(copy))) // the last test wrote into it
					copy = t.stack == null ? s.blankStack(true) : s.copyOf(new File(t.stack), true);
				copyContents.put(copy, CliSession.contents(copy));
				s.open(copy, t.startUp);
			} catch (IOException e) {
				r.status = Status.ERROR; r.message = e.getMessage();
				return finish(r, t0);
			}
			CliSession.Outcome o = s.runQueued();
			if (!o.ok()) return failed(r, o, "while the stack opened", t0);
			if (t.card != null) {
				String go = "go to card " + HzCli.cardReference(t.card);
				o = s.runScript(m -> HzCli.scriptValue(go, m));
				if (!o.ok()) return failed(r, o, "going to the @card", t0);
				if (HZ.stack() == null || HZ.stack().curCard == null || !cardMatches(HZ.stack().curCard, t.card)) {
					r.status = Status.ERROR; r.message = "No card " + t.card + " (@card)";
					return finish(r, t0);
				}
			}
			boolean setUpFine = true;
			if (t.setUp) {
				o = send("setUp");
				if (!o.ok()) { failed(r, o, "in setUp", t0); setUpFine = false; }
			}
			if (setUpFine) {
				o = send(name);
				if (!o.ok()) failed(r, o, null, t0);
			}
			if (t.tearDown) {
				CliSession.Outcome down = send("tearDown");
				if (!down.ok() && r.status == Status.PASS) failed(r, down, "in tearDown", t0);
			}
			r.dialogs.addAll(s.ui.dialogs);
			return finish(r, t0);
		}

		/** Whether the card is the one @card names (go to a card that does not exist leaves the stack where it was) */
		static boolean cardMatches(OCard c, String spec) {
			String v = spec.trim();
			if (v.startsWith("\"") && v.endsWith("\"") && v.length() > 1) v = v.substring(1, v.length() - 1);
			if (v.matches("(?i)id\\s+\\d+")) return c.id == Integer.parseInt(v.replaceAll("\\D", ""));
			if (v.matches("\\d+") || v.matches("(?i)(first|last|next|prev|previous)")) return true;
			return c.name != null && c.name.equalsIgnoreCase(v);
		}

		/** The message sent to the test file's script, as the test runner's own (me: the test file) */
		CliSession.Outcome send(String message) {
			OStack lib = library;
			return s.runScript(m -> {
				Result r = TTalk.talk.ReceiveMessage(message, new String[0], lib, lib, m);
				return r == null || r.theResult == null ? "" : r.theResult;
			});
		}

		TestResult failed(TestResult r, CliSession.Outcome o, String during, long t0) {
			CliSession.ScriptError e = o.error;
			xTalkException cause = e == null ? null : e.cause;
			if (cause instanceof Skipped) {
				r.status = Status.SKIP; r.message = cause.getMessage();
				return finish(r, t0);
			}
			if (cause instanceof Failure) {
				Failure f = (Failure) cause;
				r.status = Status.FAIL; r.message = f.getMessage(); r.where = f.where; r.failLine = f.fileLine;
			} else {
				r.status = Status.ERROR;
				r.message = (e == null ? "error" : e.message) + (during == null ? "" : " (" + during + ")");
				if (e != null) {
					// where it failed and the handlers that led there ("at checkSupplier (stack "Inventory", line 41): …",
					// "in restock (…)", "in testRestock (tests/inventory.test.hts:46)"); r.where is the test file's line
					StringBuilder calls = new StringBuilder();
					for (String l : HzCli.describeError(e, this::fileLine).split("\n")) if (l.startsWith("    ")) calls.append(l.trim()).append('\n');
					r.detail = calls.toString().trim();
					int[] line = {-1};
					String at = testFilePlace(e, line);
					r.where = at != null ? at : e.object != null || e.line >= 0 ? HzCli.place(e.object, e.line, this::fileLine) : "";
					r.failLine = line[0];
				}
			}
			return r;
		}

		/** The deepest place of the error in the test file itself, line[0] its line number */
		String testFilePlace(CliSession.ScriptError e, int[] line) {
			if (e.object == library && e.line >= 0 && e.line < file.lines.size()) { line[0] = e.line + 1; return file.shownPath + ":" + line[0]; }
			for (int i = e.frames.size() - 1; i >= 0; i--) {
				Object[] f = e.frames.get(i);
				int l = (Integer) f[3];
				if (f[1] == library && l >= 0 && l < file.lines.size()) { line[0] = l + 1; return file.shownPath + ":" + line[0]; }
			}
			return null;
		}

		/** "path:line" for the test file's own lines, "the assertions" for the library's; null for other objects */
		String fileLine(OObject o, int line) {
			if (o != library || library == null) return null;
			if (line >= 0 && line < file.lines.size()) return file.shownPath + ":" + (line + 1);
			return "hz test's assertions";
		}

		TestResult finish(TestResult r, long t0) {
			r.millis = (System.nanoTime() - t0) / 1_000_000;
			return r;
		}

		// ---- the runner's commands (hzTest…), at the end of the message path ----

		Result native_(String message, String[] params, OObject target, MemoryData memData, boolean isFunc) throws xTalkException {
			if (!message.regionMatches(true, 0, "hzTest", 0, 6)) return null;
			String m = message.toLowerCase(Locale.ROOT);
			String p0 = param(params, 0), p1 = param(params, 1), p2 = param(params, 2), p3 = param(params, 3);
			if (isFunc && m.equals("hztestlog")) {
				List<String> l = p0.equalsIgnoreCase("dialogs") ? s.ui.dialogs : s.ui.lines;
				return value(String.join("\n", l));
			}
			if (isFunc) return null;
			switch (m) {
				case "hztestcheck": check(p0, p1, p2, p3); return value("");
				case "hztestcheckerror": {
					String outcome = p0, error = p1, expected = p2, msg = p3, statements = param(params, 4);
					if (outcome.equals("none")) throw failure(msg, "expected an error from " + show(statements) + " but it ran without one");
					if (!expected.isEmpty() && !error.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT)))
						throw failure(msg, "expected an error containing " + show(expected) + " but got " + show(error));
					return value("");
				}
				case "hztestfail": throw failure(p0, "failed");
				case "hztestskip": throw new Skipped(p0.isEmpty() ? "skipped" : p0);
				case "hztestrespond": {
					int count = 0;
					try { count = (int) Double.parseDouble(p2.trim()); } catch (NumberFormatException ignored) {}
					s.ui.replies.add(new String[] {p0, count >= 2 ? p1 : null});
					return value("");
				}
				default: return null;
			}
		}

		static String param(String[] p, int i) { return p != null && i < p.length && p[i] != null ? p[i] : ""; }

		void check(String kind, String a, String b, String message) throws Failure {
			switch (kind) {
				case "assert":
					if (!isTrue(a)) throw failure(message, "expected true but was " + show(a));
					break;
				case "assertFalse":
					if (!a.trim().equalsIgnoreCase("false")) throw failure(message, "expected false but was " + show(a));
					break;
				case "assertEqual":
					if (!same(a, b)) throw failure(message, "expected " + show(b) + " but was " + show(a) + difference(a, b));
					break;
				case "assertNotEqual":
					if (same(a, b)) throw failure(message, "expected anything but " + show(b));
					break;
				case "assertContains":
					if (!a.contains(b)) throw failure(message, "expected " + show(a) + " to contain " + show(b));
					break;
				case "assertNotContains":
					if (a.contains(b)) throw failure(message, "expected " + show(a) + " not to contain " + show(b));
					break;
				case "assertMatches": {
					boolean found;
					try { found = Pattern.compile(b).matcher(a).find(); }
					catch (java.util.regex.PatternSyntaxException e) { throw failure(message, "not a regular expression: " + show(b)); }
					if (!found) throw failure(message, "expected " + show(a) + " to match /" + b + "/");
					break;
				}
				default: throw failure(message, "unknown check " + kind);
			}
		}

		static boolean isTrue(String v) { return v.trim().equalsIgnoreCase("true"); }

		/** Equal as texts, or as numbers when both are numbers ("1.0" and "1") */
		static boolean same(String a, String b) {
			if (a.equals(b)) return true;
			Double x = number(a), y = number(b);
			return x != null && y != null && x.doubleValue() == y.doubleValue();
		}
		static Double number(String s) {
			String t = s.trim();
			if (t.isEmpty() || !t.matches("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?")) return null;
			try { return Double.parseDouble(t); } catch (NumberFormatException e) { return null; }
		}

		/** Where two texts of more than a line first differ (a long field's text) */
		static String difference(String a, String b) {
			if (a.indexOf('\n') < 0 && b.indexOf('\n') < 0 && a.indexOf('\r') < 0 && b.indexOf('\r') < 0) {
				if (a.equalsIgnoreCase(b)) return " (they differ only in case)";
				return "";
			}
			String[] x = a.split("[\r\n]", -1), y = b.split("[\r\n]", -1);
			for (int i = 0; i < Math.max(x.length, y.length); i++) {
				String p = i < x.length ? x[i] : null, q = i < y.length ? y[i] : null;
				if (p == null || q == null || !p.equals(q))
					return "\n  line " + (i + 1) + ": expected " + (q == null ? "no line" : show(q)) + " but was " + (p == null ? "no line" : show(p));
			}
			return "";
		}

		/** A value quoted, its returns and tabs visible, cut at 200 characters */
		static String show(String v) {
			String t = v.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t");
			if (t.length() > 200) t = t.substring(0, 200) + "… (" + v.length() + " characters)";
			return "\"" + t + "\"";
		}

		/** The failure at the test file's line that made the assertion (the innermost one there) */
		Failure failure(String message, String what) {
			String text = message == null || message.isEmpty() ? what : message + ": " + what;
			List<Object[]> frames = ScriptDebugger.frameSnapshot();
			for (int i = frames.size() - 1; i >= 0; i--) {
				Object[] f = frames.get(i);
				int line = (Integer) f[3];
				if (f[1] == library && line >= 0 && line < file.lines.size()) return new Failure(text, file.shownPath + ":" + (line + 1), line + 1);
			}
			for (int i = frames.size() - 1; i >= 0; i--) {
				Object[] f = frames.get(i);
				if (f[1] != library) return new Failure(text, CliSession.place((OObject) f[1], (Integer) f[3]), -1);
			}
			return new Failure(text, file.shownPath, -1);
		}

		// ---- reports ----

		void report(TestResult r) {
			results.add(r);
			if (tap) { tapLine(r); return; }
			String mark = r.status == Status.PASS ? "  PASS " : r.status == Status.SKIP ? "  SKIP " : r.status == Status.FAIL ? "  FAIL " : "  ERROR";
			StringBuilder b = new StringBuilder(mark).append(' ').append(r.name);
			if (r.status != Status.SKIP) b.append(" (").append(r.millis).append(" ms)");
			else if (!r.message.isEmpty()) b.append(": ").append(r.message);
			out.println(b);
			if (r.status == Status.FAIL || r.status == Status.ERROR) {
				out.println("        " + indent(r.message, "        "));
				if (!r.detail.isEmpty()) out.println("        " + indent(r.detail, "        "));
				else if (!r.where.isEmpty()) out.println("        at " + r.where);
				if (r.failLine > 0 && r.failLine <= r.file.lines.size()) out.println("          " + r.failLine + " | " + r.file.lines.get(r.failLine - 1).trim());
				if (!r.output.isEmpty()) out.println("        message box: " + indent(String.join("\n", r.output), "                     "));
				if (!r.dialogs.isEmpty()) out.println("        dialogs: " + indent(String.join("\n", r.dialogs), "                 "));
				if (github) {
					String title = r.file.shownPath + " " + r.name;
					String loc = "file=" + r.file.shownPath + (r.failLine > 0 ? ",line=" + r.failLine : ",line=" + r.line);
					out.println("::error " + loc + ",title=" + escapeProperty(title) + "::" + escapeData(r.message));
				}
			}
		}

		static String indent(String text, String by) { return text.replace("\r\n", "\n").replace("\n", "\n" + by); }

		void tapLine(TestResult r) {
			tapNumber++;
			String id = r.file.shownPath + " " + r.name;
			if (r.status == Status.SKIP) { out.println("ok " + tapNumber + " - " + id + " # SKIP " + r.message); return; }
			if (r.status == Status.PASS) { out.println("ok " + tapNumber + " - " + id); return; }
			out.println("not ok " + tapNumber + " - " + id);
			out.println("  ---");
			out.println("  message: " + yaml(r.message));
			out.println("  severity: " + (r.status == Status.FAIL ? "fail" : "error"));
			if (!r.where.isEmpty()) out.println("  at: " + yaml(r.where));
			if (!r.output.isEmpty()) out.println("  messageBox: " + yaml(String.join("\n", r.output)));
			out.println("  ...");
		}

		static String yaml(String s) { return HzCli.JsonOut.object("x", s).toString().replaceFirst("^\\{\"x\":", "").replaceFirst("}$", ""); }

		void summary() {
			int pass = 0, fail = 0, error = 0, skip = 0;
			for (TestResult r : results) switch (r.status) { case PASS: pass++; break; case FAIL: fail++; break; case ERROR: error++; break; default: skip++; }
			double seconds = (System.nanoTime() - started) / 1e9;
			String line = String.format(Locale.ROOT, "%d passed, %d failed, %d errors, %d skipped (%.2f s)", pass, fail, error, skip, seconds);
			if (tap) out.println("# " + line);
			else { out.println(); out.println(fail + error == 0 ? "OK: " + line : "FAILED: " + line); }
		}

		void writeJunit() {
			if (junit == null) return;
			StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
			java.util.LinkedHashMap<TestFile, List<TestResult>> byFile = new java.util.LinkedHashMap<>();
			for (TestResult r : results) byFile.computeIfAbsent(r.file, k -> new ArrayList<>()).add(r);
			int tests = 0, failures = 0, errors = 0, skipped = 0; long ms = 0;
			for (TestResult r : results) { tests++; ms += r.millis; if (r.status == Status.FAIL) failures++; else if (r.status == Status.ERROR) errors++; else if (r.status == Status.SKIP) skipped++; }
			x.append("<testsuites name=\"hz test\" tests=\"").append(tests).append("\" failures=\"").append(failures).append("\" errors=\"").append(errors)
				.append("\" skipped=\"").append(skipped).append("\" time=\"").append(secs(ms)).append("\">\n");
			for (java.util.Map.Entry<TestFile, List<TestResult>> e : byFile.entrySet()) {
				int f = 0, er = 0, sk = 0; long t = 0;
				for (TestResult r : e.getValue()) { t += r.millis; if (r.status == Status.FAIL) f++; else if (r.status == Status.ERROR) er++; else if (r.status == Status.SKIP) sk++; }
				x.append("  <testsuite name=\"").append(xml(e.getKey().shownPath)).append("\" tests=\"").append(e.getValue().size())
					.append("\" failures=\"").append(f).append("\" errors=\"").append(er).append("\" skipped=\"").append(sk)
					.append("\" time=\"").append(secs(t)).append("\" file=\"").append(xml(e.getKey().shownPath)).append("\">\n");
				for (TestResult r : e.getValue()) {
					x.append("    <testcase name=\"").append(xml(r.name)).append("\" classname=\"").append(xml(e.getKey().shownPath.replaceFirst("(?i)\\.test\\.hts$", "")))
						.append("\" time=\"").append(secs(r.millis)).append("\" file=\"").append(xml(e.getKey().shownPath)).append("\" line=\"")
						.append(r.failLine > 0 ? r.failLine : r.line).append("\"");
					String body = "";
					if (r.status == Status.FAIL || r.status == Status.ERROR) {
						String tag = r.status == Status.FAIL ? "failure" : "error";
						String text = r.message + (!r.detail.isEmpty() ? "\n" + r.detail : r.where.isEmpty() ? "" : "\nat " + r.where);
						body += "      <" + tag + " message=\"" + attr(r.message) + "\" type=\"" + (r.status == Status.FAIL ? "AssertionFailure" : "ScriptError") + "\">" + xml(text) + "</" + tag + ">\n";
					} else if (r.status == Status.SKIP) body += "      <skipped message=\"" + attr(r.message) + "\"/>\n";
					if (!r.output.isEmpty() || !r.dialogs.isEmpty()) {
						String o = String.join("\n", r.output) + (r.dialogs.isEmpty() ? "" : (r.output.isEmpty() ? "" : "\n") + String.join("\n", r.dialogs));
						body += "      <system-out>" + xml(o) + "</system-out>\n";
					}
					if (body.isEmpty()) x.append("/>\n"); else x.append(">\n").append(body).append("    </testcase>\n");
				}
				x.append("  </testsuite>\n");
			}
			x.append("</testsuites>\n");
			try {
				File f = new File(junit);
				if (f.getAbsoluteFile().getParentFile() != null) f.getAbsoluteFile().getParentFile().mkdirs();
				Files.write(f.toPath(), x.toString().getBytes(StandardCharsets.UTF_8));
			} catch (IOException e) {
				s.err.println("hz test: cannot write " + junit + ": " + e.getMessage());
			}
		}

		static String secs(long ms) { return String.format(Locale.ROOT, "%.3f", ms / 1000.0); }
		static String xml(String s) {
			StringBuilder b = new StringBuilder();
			for (int i = 0; i < s.length(); i++) {
				char c = s.charAt(i);
				switch (c) {
					case '<': b.append("&lt;"); break;
					case '>': b.append("&gt;"); break;
					case '&': b.append("&amp;"); break;
					case '"': b.append("&quot;"); break;
					case '\r': b.append("&#13;"); break;
					default: if (c < 0x20 && c != '\n' && c != '\t') b.append('?'); else b.append(c);
				}
			}
			return b.toString();
		}
		/** An attribute's value: its line breaks kept (a parser makes spaces of plain ones) */
		static String attr(String s) { return xml(s).replace("\n", "&#10;").replace("\t", "&#9;"); }
		static String escapeData(String s) { return s.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A"); }
		static String escapeProperty(String s) { return escapeData(s).replace(":", "%3A").replace(",", "%2C"); }
	}

	/** A message taken, with its value */
	static Result value(String v) { Result r = new Result(); r.ret = 0; r.theResult = v; return r; }
}
