import com.sun.net.httpserver.HttpServer;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * create closure / invoke closure (TalkClosure, specs/hypertalk-extension/05-closures.md).
 *
 * <ul>
 * <li>The language: values, captured values as they were made, each call from those values again, closures passed and
 * returned, and the diagnostics (with their lines) - the same in the interpreter, the run-time JIT (threshold 1) and,
 * with -Dclosuretest.aot=true, the code Export for Web compiles ahead of time ({@link #CASES}).</li>
 * <li>The same cases in the browser player's core (PlayerSim), and the fetch example of the specification there, with the
 * desktop's task threads and with the page's protocol: other clicks while it waits, only the answer whose id is the one
 * started last changes the field, a closure whose script was set again or whose object was deleted has expired, a closed
 * stack's closures are gone and a new one is made when it is opened again.</li>
 * <li>A closure no variable holds is let go.</li>
 * </ul>
 */
public class ClosureTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

	static final String MAKER = String.join("\n",
		"local kept",
		"function makeLabeler prefix",
		"  create closure textValue capturing prefix into renderLabel",
		"    return prefix & \": \" & textValue",
		"  end closure",
		"  return renderLabel",
		"end makeLabeler",
		"function userFn x",
		"  return x",
		"end userFn");

	/** name, the lines of runCase (and more handlers after it), what it gives: its value, or "error: <message>" at the line
	 *  marked "-- here" */
	static final String[][] CASES = {
		{"two prefixes after the maker returned", String.join("\n",
			"put makeLabeler(\"Downloaded\") into a",
			"put makeLabeler(\"Failed\") into b",
			"invoke closure a with \"x.txt\" into r1",
			"invoke closure b with \"y.txt\"",
			"return r1 & \"|\" & it"),
			"Downloaded: x.txt|Failed: y.txt"},
		{"values as they were made, each call from them again", String.join("\n",
			"put \"red\" into colour",
			"put {name: \"Taro\", age: 20} into person",
			"create closure n capturing colour, person into c",
			"  put person[\"age\"] + n into person[\"age\"]",
			"  put colour & \"!\" after colour",
			"  return colour & \",\" & person[\"name\"] & \",\" & person[\"age\"]",
			"end closure",
			"put \"blue\" into colour",
			"put 99 into person[\"age\"]",
			"invoke closure c with 1 into r1",
			"invoke closure c with 2 into r2",
			"return r1 & \"|\" & r2 & \"|\" & colour & \",\" & person[\"age\"]"),
			"redred!,Taro,21|redred!,Taro,22|blue,99"},
		{"if, repeat, locals, it of its own, no return", String.join("\n",
			"get \"outer\"",
			"create closure n into sumEven",
			"  put 0 into total",
			"  repeat with i = 1 to n",
			"    if i mod 2 = 0 then add i to total",
			"  end repeat",
			"  get total * 1",
			"  return it",
			"end closure",
			"create closure into nothing",
			"  put 1 into x",
			"end closure",
			"invoke closure sumEven with 10 into s",
			"invoke closure nothing into z",
			"return s & \"|\" & z & \"|\" & it & \"|\" & (z is empty)"),
			"30||outer|true"},
		{"passed, returned, kept in a script local", String.join("\n",
			"setUpKept",
			"invoke closure kept with 5 into r",
			"return r & \"|\" & apply(kept, 6) & \"|\" & apply(makeLabeler(\"A\"), \"b\")",
			"end runCase",
			"on setUpKept",
			"  put 3 into k",
			"  create closure x capturing k into kept",
			"    return x * k",
			"  end closure",
			"end setUpKept",
			"function apply f, v",
			"  invoke closure f with v",
			"  return it",
			"end apply"),
			"15|18|A: b"},
		{"a closure that invokes the closure it captured", String.join("\n",
			"put makeLabeler(\"A\") into inner",
			"create closure v capturing inner into outer",
			"  invoke closure inner with v & v into w",
			"  if w contains \"bb\" then",
			"    return \"[\" & w & \"]\"",
			"  else",
			"    return \"no\"",
			"  end if",
			"end closure",
			"put \"other\" into inner",
			"invoke closure outer with \"b\"",
			"return it"),
			"[A: bb]"},
		{"a closure made in a loop is no element of an array", String.join("\n",
			"repeat with i = 1 to 3",
			"  create closure capturing i into c",
			"    return i * 10",
			"  end closure",
			"  put c into list[i] -- here",
			"end repeat",
			"return 1"),
			"error: A closure cannot be stored in list [ i ]"},
		{"closures made in a loop, each its own value", String.join("\n",
			"put empty into results",
			"repeat with i = 1 to 3",
			"  create closure n capturing i into c",
			"    return i * n",
			"  end closure",
			"  invoke closure c with 10",
			"  put it & \",\" after results",
			"end repeat",
			"return results"),
			"10,20,30,"},
		{"arguments in order, a computed number", String.join("\n",
			"create closure a, b into pair",
			"  return a & \"-\" & b",
			"end closure",
			"invoke closure pair with 1/3, (2 + 3) & \"x\" into r",
			"return r"),
			"0.333333-5x"},
		// ---- the diagnostics
		{"too many arguments", String.join("\n",
			"put makeLabeler(\"A\") into a",
			"invoke closure a with 1, 2 into r -- here",
			"return r"),
			"error: The closure takes 1 arguments, not 2"},
		{"too few arguments", String.join("\n",
			"put makeLabeler(\"A\") into a",
			"invoke closure a -- here",
			"return it"),
			"error: The closure takes 1 arguments, not 0"},
		{"a captured name the handler does not have", String.join("\n",
			"create closure capturing nosuch into c -- here",
			"  return nosuch",
			"end closure",
			"return 1"),
			"error: create closure capturing nosuch: the handler has no variable nosuch"},
		{"a local of the handler not captured", String.join("\n",
			"put 5 into secret",
			"create closure into c",
			"  put 1 into mine",
			"  return mine + secret -- here",
			"end closure",
			"return 1"),
			"error: The closure cannot read secret: it is not a parameter, a captured name or a local set above"},
		{"me", String.join("\n",
			"create closure into c",
			"  return the short name of me -- here",
			"end closure",
			"return 1"),
			"error: The closure cannot use me"},
		{"a field", String.join("\n",
			"create closure t into c",
			"  put t into field \"Status\" -- here",
			"end closure",
			"return 1"),
			"error: The closure cannot use field"},
		{"the target", String.join("\n",
			"create closure into c",
			"  get the target -- here",
			"end closure",
			"return 1"),
			"error: The closure cannot use the target"},
		{"a command on cards", String.join("\n",
			"create closure into c",
			"  go next card -- here",
			"end closure",
			"return 1"),
			"error: The closure cannot run go"},
		{"a handler of the script", String.join("\n",
			"create closure v into c",
			"  return userFn(v) -- here",
			"end closure",
			"return 1"),
			"error: The closure cannot use userFn()"},
		{"a name twice", String.join("\n",
			"put 1 into a",
			"create closure a capturing a into c -- here",
			"  return a",
			"end closure",
			"return 1"),
			"error: create closure: a is named twice"},
		{"no end closure", String.join("\n",
			"create closure into c -- here",
			"  return 1"),
			"error: create closure needs end closure"},
		{"not a closure", String.join("\n",
			"put \"hello\" into t",
			"invoke closure t with 1 -- here",
			"return it"),
			"error: t does not hold a closure"},
		{"into a global", String.join("\n",
			"global gKept",
			"put makeLabeler(\"A\") into gKept -- here",
			"return 1"),
			"error: A closure cannot be stored in the global variable gkept"},
		{"into an array", String.join("\n",
			"put makeLabeler(\"A\") into c",
			"put [1, c] into list -- here",
			"return 1"),
			"error: A closure cannot be stored in an array or a dictionary"},
		{"into an element", String.join("\n",
			"put makeLabeler(\"A\") into c",
			"put [1] into list",
			"put c into list[2] -- here",
			"return 1"),
			"error: A closure cannot be stored in list [ 2 ]"},
		{"as text", String.join("\n",
			"put makeLabeler(\"A\") into c",
			"put \"label: \" & c into t -- here",
			"return t"),
			"error: A closure cannot be used as text"},
		{"after a text", String.join("\n",
			"put makeLabeler(\"A\") into c",
			"put \"x\" into t",
			"put c after t -- here",
			"return t"),
			"error: A closure cannot be used as text"},
		{"to a built-in function", String.join("\n",
			"put makeLabeler(\"A\") into c",
			"return length(c) -- here"),
			"error: A closure cannot be used as text"},
		{"into the message box", String.join("\n",
			"put makeLabeler(\"A\") into c",
			"put c -- here",
			"return 1"),
			"error: A closure cannot be stored in the message box"},
		{"a custom property", String.join("\n",
			"put makeLabeler(\"A\") into c",
			"set the uKept of me to c -- here",
			"return 1"),
			"error: A closure cannot be stored in the ukept of me"},
	};
	static String script(String[] c) { return MAKER + "\nfunction runCase\n" + c[1] + "\nend runCase"; }

	/** The line ("-- here") an error is expected at, 0-based in the whole script */
	static int markedLine(String script) {
		String[] lines = script.split("\n", -1);
		for (int i = 0; i < lines.length; i++) if (lines[i].contains("-- here")) return i;
		return -1;
	}

	// ---------------------------------------------------------------- part 1: interpreter, JIT, ahead of time

	static Method execute;

	static String runDesktop(OCard card, OStack stack, String script, boolean aot) throws Exception {
		card.setScript(script);
		if (aot) TalkJitTest.installAot(card, card.bg, stack);
		String out = null;
		for (int pass = 0; pass < 3; pass++) {
			TTalk.stop = false;
			TTalk.exitingToHyperCard = false;
			card.lastErrorLine = -1;
			card.lastErrorMessage = null;
			MemoryData memory = new MemoryData();
			memory.treeset = new TreeSet<String>();
			memory.nameList = new ArrayList<String>();
			memory.valueList = new ValueList();
			String value;
			try { value = ((Result) execute.invoke(TTalk.talk, card, card, "test", "return runCase()", memory, new String[0], 1)).theResult; }
			catch (java.lang.reflect.InvocationTargetException e) { value = null; }
			String got = card.lastErrorMessage != null ? "error: " + card.lastErrorMessage + " @" + card.lastErrorLine : value;
			if (out != null && !out.equals(got)) throw new AssertionError("pass " + pass + " differs: " + out + " / " + got + "\n" + script);
			out = got;
		}
		return out;
	}

	static String expected(String[] c) {
		String s = script(c);
		return c[2].startsWith("error: ") ? c[2] + " @" + markedLine(s) : c[2];
	}

	static void desktop(boolean aot) throws Exception {
		System.setProperty("hz.talk.jitthreshold", "1");
		if (aot) TalkJit.useCompiler(null);
		PCARD.pc = new PCARD();
		PCARD.language = "en";
		HZ.setIntl(new International("English"));
		OStack stack = new OStack(PCARD.pc);
		HZ.setStack(stack);
		OCard card = AuthoringUndoTest.setup(stack);
		stack.cardIdList.add(card.id);
		card.parent = card.bg;
		card.bg.parent = stack;
		card.bg.setScript("");
		stack.setScript("");
		Method init = TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk = new TTalk();
		init.invoke(TTalk.talk);
		execute = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
		execute.setAccessible(true);
		TTalk.errorDialogForTest = () -> 0;
		TTalk.lockErrorDialogs = false;
		PrintStream out = System.out, err = System.err;
		PrintStream quiet = new PrintStream(new ByteArrayOutputStream() { @Override public void write(byte[] b, int o, int n) { reset(); } });
		int n = 0;
		try {
			System.setOut(quiet); System.setErr(quiet);
			for (String[] c : CASES) {
				String s = script(c), want = expected(c);
				String[] modes = aot ? new String[] {"ahead of time"} : new String[] {"interpreter", "JIT"};
				for (String mode : modes) {
					TalkJit.setEnabled(!mode.equals("interpreter"));
					String got = runDesktop(card, stack, s, aot);
					if (!want.equals(got)) { System.setOut(out); throw new AssertionError(c[0] + " (" + mode + "): " + got + "\n   expected " + want); }
					n++;
				}
			}
			// a closure no variable holds is let go (its captured values with it)
			TalkJit.setEnabled(true);
			int before = TalkClosure.live();
			String churn = MAKER + "\nfunction runCase\nrepeat 300 times\nget makeLabeler(\"x\")\nend repeat\nreturn \"ok\"\nend runCase";
			check("ok".equals(runDesktop(card, stack, churn, aot)), "made 900 closures");
			int after = before;
			for (int i = 0; i < 20 && after > before + 20; i++) { System.gc(); Thread.sleep(20); after = TalkClosure.live(); }
			after = TalkClosure.live();
			for (int i = 0; i < 20 && after > before + 20; i++) { System.gc(); Thread.sleep(20); after = TalkClosure.live(); }
			if (after > before + 20) { System.setOut(out); throw new AssertionError("closures no variable holds are kept: " + before + " -> " + after); }
			if (aot) check(TalkJit.aotAttached > 0 && TalkJit.compiled == 0, "the ahead-of-time code ran (and only it): " + TalkJit.aotAttached + " / " + TalkJit.compiled);
			else check(TalkJit.compiled > 0, "the JIT compiled blocks of these scripts");
		} finally { System.setOut(out); System.setErr(err); }
		System.out.println("ClosureTest " + (aot ? "(ahead of time)" : "(interpreter and JIT)") + ": " + n + " runs as expected, unheld closures let go");
		if (!aot) lint();
	}

	/** The Script Editor's Lint: what the closure is checked for when it is made is an error at the same line with the same
	 *  text; errors that only a run can see are not reported; the specification's example has nothing to report */
	static void lint() {
		int n = 0;
		for (String[] c : CASES) {
			String s = script(c);
			ArrayList<String> lines = new ArrayList<>(List.of(s.split("\n", -1)));
			TTalk.joinContinuationLines(lines);
			List<String> reports = new ArrayList<>();
			ScriptLint.check(lines, null, (line, warning, message, args) -> {
				if (!warning) reports.add(International.format(message, args) + " @" + line);
			});
			String want = expected(c);
			boolean madeCheck = want.startsWith("error: The closure cannot") || want.startsWith("error: create closure") && !want.contains("the handler has no variable");
			if (madeCheck) check(reports.contains(want.substring(7)), "lint: " + c[0] + ": " + reports + "\n   expected " + want);
			else check(reports.stream().noneMatch(r -> r.contains("closure")), "lint: " + c[0] + " reports " + reports);
			n++;
		}
		ArrayList<String> example = new ArrayList<>(List.of(FETCH.split("\n", -1)));
		List<String> reports = new ArrayList<>();
		ScriptLint.check(example, null, (line, warning, message, args) -> reports.add(International.format(message, args) + " @" + line));
		check(reports.isEmpty(), "lint of the example: " + reports);
		ArrayList<String> bad = new ArrayList<>(List.of("on mouseUp", "  invoke closure", "  invoke closure c with", "  invoke closure c into", "  invoke closure c with 1 into r", "end mouseUp"));
		List<String> badReports = new ArrayList<>();
		ScriptLint.check(bad, null, (line, warning, message, args) -> badReports.add(line + ""));
		check(badReports.equals(List.of("1", "2", "3")), "lint of invoke forms: " + badReports);
		// the layout HyperCard gives a script read back (formatScript): the body one level in
		String laid = TTalk.formatScript(List.of("function f p", "create closure capturing p into c", "return p", "end closure", "return c", "end f"));
		check(laid.equals("function f p\n  create closure capturing p into c\n    return p\n  end closure\n  return c\nend f"), "layout: " + laid);
		System.out.println("ClosureTest (Lint): " + (n + 2) + " scripts as expected");
	}

	// ---------------------------------------------------------------- part 2: the browser player's core

	static PlayerSim sim;
	static OStack stack;
	static OCard first;
	static OButton fetchBtn, otherBtn, keepBtn;
	static OField status;
	static final Map<String, CountDownLatch> holds = new ConcurrentHashMap<>();
	static String base;

	static void serve() throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "test server"); t.setDaemon(true); return t; }));
		server.createContext("/", exchange -> {
			String query = exchange.getRequestURI().getQuery();
			CountDownLatch l = holds.get(query == null ? "" : query);
			try { if (l != null) l.await(20, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
			byte[] body = ("data " + query).getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=UTF-8");
			try {
				exchange.sendResponseHeaders(200, body.length);
				try (var o = exchange.getResponseBody()) { o.write(body); }
			} catch (java.io.IOException gone) { }
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort() + "/data.txt";
	}

	static CountDownLatch hold(String name) { CountDownLatch l = new CountDownLatch(1); holds.put(name, l); return l; }
	static String global(String name) { return ScriptTasksTest.global(name); }
	static void msg(String line) { CorePlayerTest.msg(sim, line); }
	static String log() { return global("gLog"); }
	static void waitFor(String text, int millis) throws InterruptedException {
		long end = System.currentTimeMillis() + millis;
		while (System.currentTimeMillis() < end) { sim.turns(1); if (log().contains(text)) return; Thread.sleep(3); }
	}
	static void settle(int millis) throws InterruptedException {
		long end = System.currentTimeMillis() + millis;
		while (System.currentTimeMillis() < end) { sim.turns(1); Thread.sleep(3); }
	}

	/** The example of the specification, with the URL in a global (each click its own address) and a log line per answer */
	static final String FETCH = String.join("\n",
		"local labeler",
		"local requestID",
		"",
		"on mouseUp",
		"  global gURL, gPrefix",
		"  put makeLabeler(gPrefix) into labeler",
		"  start task \"fetchURL\" with gURL notifying me for this card",
		"  put it into requestID",
		"end mouseUp",
		"",
		"function makeLabeler prefix",
		"  create closure textValue capturing prefix into renderLabel",
		"    return prefix & \": \" & textValue",
		"  end closure",
		"  return renderLabel",
		"end makeLabeler",
		"",
		"on taskCompleted taskID, taskName, taskValue",
		"  global gLog",
		"  put \"answer \" & taskValue & \"|\" & (taskID is requestID) & return after gLog",
		"  if taskID is requestID then",
		"    invoke closure labeler with taskValue into statusLine",
		"    put statusLine into field \"Status\"",
		"  end if",
		"end taskCompleted");

	/** The card: a closure made by a function of the card, one made by a button that is then deleted, both kept here */
	static final String CARD = String.join("\n",
		"local held",
		"function mk p",
		"  create closure v capturing p into c",
		"    return p & \": \" & v",
		"  end closure",
		"  return c",
		"end mk",
		"on takeIt c",
		"  put c into held",
		"end takeIt",
		"on useHeld",
		"  global gLog",
		"  invoke closure held with \"v\" into r",
		"  put \"held \" & r & return after gLog",
		"end useHeld",
		"on errorDialog m",
		"  global gLog",
		"  put \"error \" & m & return after gLog",
		"end errorDialog");

	static final String KEEP = String.join("\n",
		"local kept",
		"on keepIt",
		"  put mk(\"K\") into kept",
		"end keepIt",
		"on useIt",
		"  global gLog",
		"  invoke closure kept with \"v\" into r",
		"  put \"kept \" & r & return after gLog",
		"end useIt");

	static final String TEMP = String.join("\n",
		"on makeIt",
		"  put \"T\" into t",
		"  create closure v capturing t into c",
		"    return t & v",
		"  end closure",
		"  takeIt c",
		"end makeIt");

	static OButton button(OCardBase owner, String name, int left, String script) {
		OButton b = new OButton(owner, owner.newPartId());
		b.name = name; b.style = 2; b.showName = true;
		b.left = left; b.top = 40; b.width = 80; b.height = 24; b.bgColor = Color.WHITE;
		owner.btnList.add(b); owner.partsList.add(b); owner.changed = true;
		b.setScript(script);
		return b;
	}

	static void setUp(PlayerSim s, Path dir, String name) throws Exception {
		Path folder = dir.resolve(name);
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		sim = PlayerSim.open(s, folder.toString(), "en");
		stack = HZ.stack();
		first = stack.curCard;
		first.btnList.clear(); first.fldList.clear(); first.partsList.clear();
		stack.setScript("");
		if (first.bg != null) first.bg.setScript("");
		first.setScript(CARD);
		fetchBtn = button(first, "Fetch", 20, FETCH);
		otherBtn = button(first, "Other", 120, "on mouseUp\n global gLog\n put \"other\" & return after gLog\nend mouseUp");
		keepBtn = button(first, "Keep", 220, KEEP);
		status = new OField(first, first.newPartId());
		status.name = "Status"; status.left = 20; status.top = 100; status.width = 300; status.height = 30;
		first.fldList.add(status); first.partsList.add(status);
		msg("global gLog, gURL, gPrefix");
		msg("put empty into gLog");
	}

	/** The script error dialog says the closure in that variable has expired, at the invoke line */
	static boolean expired(String variable) {
		return sim.dialogs.stream().anyMatch(d -> d.contains("The closure in " + variable + " has expired") && d.contains("invoke closure " + variable));
	}

	static void click(OButton b) { sim.click(b.left + 10, b.top + 10); }
	static void fetch(String key, String prefix) {
		msg("put \"" + base + "?" + key + "\" into gURL");
		msg("put \"" + prefix + "\" into gPrefix");
		click(fetchBtn);
	}
	static String statusText() { return ((OField) ScriptTasksTest.partOf(HZ.stack().curCard, status.id)).getText(); }

	/** The fetch example and the lifetimes; what they logged, for the two players to be compared */
	static List<String> scenarios(Path dir) throws Exception {
		List<String> all = new ArrayList<>();
		// 1. the answer comes after other clicks; the closure made at the click labels it
		CountDownLatch one = hold("one");
		fetch("one", "Downloaded");
		click(otherBtn);
		click(otherBtn);
		check(log().equals("other\nother\n") && statusText().isEmpty(), "clicks while the fetch waits: " + log() + " / " + statusText());
		one.countDown();
		waitFor("answer", 5000);
		check(statusText().equals("Downloaded: data one"), "the closure labels the answer: " + statusText() + " / " + log());
		all.add(log() + statusText());

		// 2. two fetches: only the answer to the one started last changes the field (its closure, its prefix)
		msg("put empty into gLog");
		CountDownLatch a = hold("a"), b = hold("b");
		fetch("a", "First");
		fetch("b", "Second");
		a.countDown();
		waitFor("answer", 5000);
		check(log().equals("answer data a|false\n") && statusText().equals("Downloaded: data one"), "an older answer changes nothing: " + log() + statusText());
		b.countDown();
		waitFor("data b", 5000);
		check(statusText().equals("Second: data b"), "the answer started last: " + statusText());
		all.add(log() + statusText());

		// 3. a closure kept by another object; the script that made it set again: expired; a new one works
		msg("put empty into gLog");
		msg("send \"keepIt\" to cd btn \"Keep\"");
		msg("send \"useIt\" to cd btn \"Keep\"");
		check(log().equals("kept K: v\n"), "kept by the button, made by the card: " + log());
		msg("set the script of this card to the script of this card");
		sim.dialogs.clear();
		msg("send \"useIt\" to cd btn \"Keep\"");
		TTalk.stop = false;
		check(log().equals("kept K: v\n") && expired("kept"), "the card's script set again: " + log() + sim.dialogs);
		msg("put \"expired\" & return after gLog");
		msg("send \"keepIt\" to cd btn \"Keep\"");
		msg("send \"useIt\" to cd btn \"Keep\"");
		check(log().endsWith("kept K: v\n"), "a new closure: " + log());
		all.add(log());

		// 4. made by a button that is then deleted: expired
		msg("put empty into gLog");
		OButton temp = button(first, "Temp", 320, TEMP);
		msg("send \"makeIt\" to cd btn \"Temp\"");
		msg("send \"useHeld\" to this card");
		check(log().equals("held Tv\n"), "made by Temp: " + log());
		first.btnList.remove(temp); first.partsList.remove(temp);
		sim.dialogs.clear();
		msg("send \"useHeld\" to this card");
		TTalk.stop = false;
		check(log().equals("held Tv\n") && expired("held"), "its button deleted: " + log() + sim.dialogs);
		all.add(log());

		// 5. made by a behavior's script: expired when the behavior is taken off, and when its script is set again
		msg("put empty into gLog");
		OBehavior maker = OBehavior.create(stack, "Maker", TEMP.replace("\"T\"", "\"B\""));
		button(first, "Shared", 320, "");
		msg("set the behavior of cd btn \"Shared\" to \"Maker\"");
		msg("send \"makeIt\" to cd btn \"Shared\"");
		msg("send \"useHeld\" to this card");
		check(log().equals("held Bv\n"), "made by the behavior: " + log());
		msg("set the behavior of cd btn \"Shared\" to empty");
		sim.dialogs.clear();
		msg("send \"useHeld\" to this card");
		TTalk.stop = false;
		check(log().equals("held Bv\n") && expired("held"), "the behavior taken off: " + log() + sim.dialogs);
		msg("set the behavior of cd btn \"Shared\" to \"Maker\"");
		msg("send \"makeIt\" to cd btn \"Shared\"");
		msg("send \"useHeld\" to this card");
		maker.setScript(String.join("\n", maker.scriptList));
		sim.dialogs.clear();
		msg("send \"useHeld\" to this card");
		TTalk.stop = false;
		check(log().equals("held Bv\nheld Bv\n") && expired("held"), "the behavior's script set again: " + log() + sim.dialogs);
		all.add(log());

		// 6. the stack closed: its closures are let go; opened again, a new closure is made and works
		msg("put empty into gLog");
		msg("send \"keepIt\" to cd btn \"Keep\"");
		OStack closing = stack;
		check(TalkClosure.live(closing) > 0, "closures alive");
		String path = stack.path;
		Path other = dir.resolve("Other" + System.nanoTime() + ".hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), other);
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		check(stack.saveXML.saveStackNow(), "saved");
		msg("go stack \"" + other + "\"");
		check(HZ.stack() != stack, "another stack");
		check(TalkClosure.live(closing) == 0, "the closed stack's closures are gone: " + TalkClosure.live(closing));
		msg("go stack \"" + path + "\"");
		stack = HZ.stack();
		first = stack.curCard;
		keepBtn = (OButton) ScriptTasksTest.partOf(first, keepBtn.id);
		fetchBtn = (OButton) ScriptTasksTest.partOf(first, fetchBtn.id);
		otherBtn = (OButton) ScriptTasksTest.partOf(first, otherBtn.id);
		msg("global gLog");
		msg("put empty into gLog");
		msg("send \"keepIt\" to cd btn \"Keep\"");
		msg("send \"useIt\" to cd btn \"Keep\"");
		check(log().equals("kept K: v\n"), "a closure made again in the stack opened again: " + log());
		all.add(log());
		return all;
	}

	/** The cases of part 1 in the player: the value through a global, the error from the dialog and the card's error line */
	static void playerCases() throws Exception {
		int n = 0;
		for (String[] c : CASES) {
			String s = script(c), want = expected(c);
			OCard card = HZ.stack().curCard;
			card.setScript(s + "\non doCase\n  global gOut\n  put runCase() into gOut\nend doCase");
			card.lastErrorLine = -1; card.lastErrorMessage = null;
			sim.dialogs.clear(); sim.posts.clear();
			TTalk.stop = false;
			msg("put empty into gOut");
			msg("send \"doCase\" to this card");
			TTalk.stop = false;
			String got = card.lastErrorMessage != null ? "error: " + card.lastErrorMessage + " @" + card.lastErrorLine : global("gOut");
			check(want.equals(got), "player: " + c[0] + ": " + got + "\n   expected " + want + "\n   " + sim.dialogs + sim.posts);
			if (want.startsWith("error: ")) {
				String text = want.substring(7, want.lastIndexOf(" @"));
				check(sim.dialogs.stream().anyMatch(d -> d.contains(text)) || sim.posts.stream().anyMatch(p -> p.contains(text)), "player: the dialog shows " + text + ": " + sim.dialogs + sim.posts);
			}
			n++;
		}
		System.out.println("ClosureTest (browser player's core): " + n + " cases as expected");
	}

	static void player() throws Exception {
		serve();
		Path dir = Files.createTempDirectory("closures");
		Sandbox.enabled = true;
		Sandbox.decider = r -> Sandbox.Answer.ALLOW_ONCE;
		ScriptTasks.backendForTest = ScriptWeb.TASKS;
		setUp(new PlayerSim(), dir, "Desktop.hzb");
		List<String> desktop = scenarios(dir);
		ScriptTasks.backendForTest = null;
		ScriptTasks.endAll();
		ScriptTasksTest.Page page = new ScriptTasksTest.Page();
		setUp(page, dir, "Web.hzb");
		check(UiHost.get().scriptTaskBackend() instanceof PlayerNet, "the page's backend");
		List<String> web = scenarios(dir);
		for (int i = 0; i < desktop.size(); i++) check(desktop.get(i).equals(web.get(i)), "scenario " + (i + 1) + " desktop vs browser:\n" + desktop.get(i) + "---\n" + web.get(i));
		System.out.println("ClosureTest (fetch example): " + desktop.size() + " scenarios the same with the desktop's tasks and the page's");
		playerCases();
	}

	/** -Dclosuretest.web=<folder>: the stack exported for the web twice, <folder>/plain and <folder>/compiled (scripts compiled
	 *  ahead of time), with a hidden button per case and expected.tsv; tools/wasm-core/closures-browser.cjs drives them in Chrome */
	static void web(String folder) throws Exception {
		Path dir = Files.createTempDirectory("closures-web");
		setUp(new PlayerSim(), dir, "Closures.hzb");
		StringBuilder tsv = new StringBuilder();
		for (int i = 0; i < CASES.length; i++) {
			String[] c = CASES[i];
			String s = script(c);
			OButton b = button(first, "case " + (i + 1), 400, s + "\non doCase\n  global gOut\n  put runCase() into gOut\nend doCase");
			b.setVisible(false);
			boolean error = c[2].startsWith("error: ");
			tsv.append(i + 1).append('\t').append(c[0]).append('\t').append(error ? "error" : "value").append('\t')
				.append(error ? c[2].substring(7) : c[2]).append('\t').append(error ? markedLine(s) + 1 : 0).append('\n');
		}
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		check(stack.saveXML.saveStackNow(), "save the Web fixture");
		Files.createDirectories(Path.of(folder));
		java.io.File player = new java.io.File("build/wasm-core/web-player");
		WebExport.export(stack, player, new java.io.File(folder, "plain"));
		WebExport.Options options = new WebExport.Options();
		options.compileScripts = true;
		WebExport.export(stack, player, new java.io.File(folder, "compiled"), options);
		check(options.compiled != null && options.compiled.failure == null, "compiled ahead of time: " + (options.compiled == null ? "no compiler" : options.compiled.failure));
		Files.writeString(Path.of(folder, "expected.tsv"), tsv.toString());
		System.out.println("ClosureTest: exported to " + folder + " (" + options.compiled.summary + ")");
	}

	public static void main(String[] args) throws Exception {
		try {
			if (System.getProperty("closuretest.web") != null) { web(System.getProperty("closuretest.web")); System.exit(0); }
			if (Boolean.getBoolean("closuretest.aot")) desktop(true);
			else if (Boolean.getBoolean("closuretest.player")) player();
			else desktop(false);
		} catch (Throwable t) { t.printStackTrace(); System.exit(1); }
		System.exit(0);
	}
}
