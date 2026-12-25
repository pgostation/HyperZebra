import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * start task function (TaskFunction, specs/hypertalk-extension/04-background-computation.md): the spec's example from a click,
 * the same function called the usual way, empty, fractional, negative and large inputs, bad inputs and functions refused at the
 * start with their line, the input and the function changed after the start, computationError with the function's name and
 * line, the step budget, a long computation cancelled while the card is used. Run three ways - the desktop's thread with the
 * module (TalkWasmJvm), the desktop's thread with the interpreter, the browser player's protocol with the page's Worker -
 * whose messages must be the same; and the module's speed against the interpreter's.
 */
public class ScriptTaskFunctionTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
	static void msg(String line) { ScriptTasksTest.msg(line); }
	static String log() { return ScriptTasksTest.log(); }

	static final String SUM =
		"on mouseUp\n global gLog, gReq, gInput\n put gInput into scores\n start task function sumSquares with scores notifying me for this card\n" +
		" put it into gReq\n put \"started\" & return after gLog\nend mouseUp\n" +
		"function sumSquares values\n  put 0 into total\n  repeat with i = 1 to the number of elements of values\n" +
		"    add values[i] * values[i] to total\n  end repeat\n  return total\nend sumSquares\n" +
		"on syncSum\n global gLog, gInput\n put \"sync|\" & sumSquares(gInput) & return after gLog\nend syncSum\n" +
		"on changeAfterStart\n global gLog, gReq\n put [1, 2] into scores\n start task function sumSquares with scores\n put it into gReq\n" +
		" put [100, 100] into scores\n get the script of me\n replace \"return total\" with \"return total + 1000\" in it\n set the script of me to it\nend changeAfterStart\n";

	static final String LONG =
		"on mouseUp\n global gLog, gReq\n start task function spin with [2] notifying me\n put it into gReq\nend mouseUp\n" +
		"function spin v\n  put 0 into x\n  repeat with i = 1 to 2000000000\n    put x + v[1] into x\n  end repeat\n  return x\nend spin\n" +
		"function boom v\n  put v[1] into x\n  repeat with i = 1 to 2000\n    put x * x into x\n  end repeat\n  return x\nend boom\n" +
		"function pick v\n  return v[the number of elements of v + 1]\nend pick\n" +
		"function noReturn v\n  if v[1] > 0 then\n    return 1\n  end if\nend noReturn\n" +
		"function choose v\n  put 0 into n\n  repeat with i = 1 to the number of elements of v\n    if v[i] > 2 and not (v[i] = 5) or v[i] < -1 then\n" +
		"      add 1 to n\n    else if v[i] = 0 then\n      subtract 10 from n\n    else\n      put n * 2 into n\n    end if\n  end repeat\n  return n\nend choose\n" +
		"function down v\n  put 0 into t\n  repeat with i = the number of elements of v down to 1\n    put t * 10 + v[i] into t\n  end repeat\n  return t\nend down\n" +
		"function stats v\n  put 0 into s\n  put 0 into q\n  repeat with i = 1 to the number of elements of v\n    add v[i] to s\n    add v[i] * v[i] to q\n  end repeat\n" +
		"  return q * (the number of elements of v) - s * s\nend stats\n" +
		"function bad1 v\n  put the ticks into x\n  return x\nend bad1\n" +
		"function bad2 v\n  global gNever\n  return 1\nend bad2\n" +
		"function bad3 v\n  return other(v)\nend bad3\n" +
		"function bad4 v\n  put v[1] into x\n  return x / 2\nend bad4\n" +
		"function bad5 v\n  repeat while 1 < 2\n  end repeat\n  return 1\nend bad5\n" +
		"function bad6 v\n  return field 1\nend bad6\n" +
		"on taskCompleted taskID, taskName, taskValue\n global gLog, gReq\n put \"completed|\" & the short name of me & \"|\" & (taskID is gReq) & \"|\" & taskName & \"|\" & taskValue & return after gLog\nend taskCompleted\n" +
		"on taskFailed taskID, taskName, errorCode, errorText\n global gLog, gReq\n put \"failed|\" & (taskID is gReq) & \"|\" & taskName & \"|\" & errorCode & \"|\" & errorText & return after gLog\nend taskFailed\n" +
		"on taskCancelled taskID, taskName\n global gLog, gReq\n put \"cancelled|\" & (taskID is gReq) & \"|\" & taskName & return after gLog\nend taskCancelled\n";

	/** startOne f, n1, n2 …: start task function f with [n1, n2 …] (the message box can pass no list) */
	static final String START_ONE = "on startOne f, a, b, c, d\n global gReq\n put empty into v\n put 0 into n\n repeat with k = 2 to the paramCount\n" +
		"  add 1 to n\n  put param(k) into v[n]\n end repeat\n do \"start task function \" & f & \" with v\"\n put it into gReq\nend startOne\n";
	/** a shared behavior that starts the task: its own function is used, not the one of the same name in the object's script */
	static final String BEHAVIOR =
		"on mouseUp\n global gReq\n start task function doubled with [1, 2, 3] notifying me\n put it into gReq\nend mouseUp\n" +
		"function doubled values\n  put 0 into t\n  repeat with i = 1 to the number of elements of values\n    add values[i] * 2 to t\n  end repeat\n  return t\nend doubled\n" +
		"on taskCompleted taskID, taskName, taskValue\n global gLog, gReq\n put \"behavior|\" & the short name of me & \"|\" & (taskID is gReq) & \"|\" & taskName & \"|\" & taskValue & return after gLog\nend taskCompleted\n";
	static final String DECOY = "function doubled values\n  return 1000\nend doubled\n";
	static OButton sum, spin, shared;
	/** the line (1-based) of LONG that holds the text */
	static int lineOf(String text) {
		String[] lines = LONG.split("\n", -1);
		for (int i = 0; i < lines.length; i++) if (lines[i].contains(text)) return i + 1;
		throw new AssertionError("no line " + text);
	}

	static void setUp(PlayerSim s, Path dir, String name) throws Exception {
		ScriptTasksTest.setUp(s, dir, name);
		OCard card = HZ.stack().curCard;
		sum = ScriptTasksTest.button(card, "Sum", 20, 80, SUM + ScriptTasksTest.RECORDER);
		spin = ScriptTasksTest.button(card, "Spin", 120, 80, LONG);
		shared = ScriptTasksTest.button(card, "Shared", 220, 80, DECOY);
		OBehavior.assign(shared, OBehavior.create(HZ.stack(), "Doubler", BEHAVIOR));
		msg("global gLog, gReq, gInput, gError");
	}

	static void click(OButton b) { ScriptTasksTest.sim.click(b.left + 10, b.top + 10); }
	static void waitFor(String text) throws InterruptedException { ScriptTasksTest.waitFor(text, 20000); }

	/** start task function f with the list, from the Spin button's script; the message it brings */
	static String run(String function, String list) throws InterruptedException {
		ScriptTasksTest.clearLog();
		msg("send \"startOne " + function + "," + list.replace("\"", "").replace("[", "").replace("]", "") + "\" to cd btn \"Spin\"");
		waitFor("|");
		return log();
	}

	static List<String> scenarios() throws Exception {
		List<String> all = new ArrayList<>();
		// the spec's example, from a click: 514, after the handler; the same function called the usual way gives the same
		ScriptTasksTest.clearLog();
		msg("put [3, 8, 21] into gInput");
		click(sum);
		waitFor("completed");
		check(log().equals("started\ncompleted|Sum|true|sumSquares|514\n"), "514: " + log());
		msg("send syncSum to cd btn \"Sum\"");
		check(log().endsWith("sync|514\n"), "sync call: " + log());
		all.add(log());
		// empty, fractions, negatives, large numbers: as the usual call computes them
		for (String input : new String[] {"[]", "[0.5, -1.25]", "[-3, -4]", "[123456789, 987654321]", "[0.1, 0.2]", "[1000000, 1000000, 1000000]"}) {
			ScriptTasksTest.clearLog();
			msg("put " + input + " into gInput");
			click(sum);
			waitFor("completed");
			msg("send syncSum to cd btn \"Sum\"");
			String got = log();
			String task = got.substring(got.indexOf("sumSquares|") + 11, got.indexOf('\n', got.indexOf("sumSquares|")));
			String sync = got.substring(got.indexOf("sync|") + 5, got.length() - 1);
			check(task.equals(sync), input + ": task " + task + " vs the usual call " + sync);
			all.add(input + "=" + task);
		}
		// bad inputs: script errors at the start
		for (String input : new String[] {"[1, \"x\"]", "\"1,2,3\"", "[1, 1e3]"}) {
			ScriptTasksTest.sim.dialogs.clear(); ScriptTasksTest.sim.posts.clear();
			msg("put " + input + " into gInput");
			click(sum);
			check(!ScriptTasksTest.sim.dialogs.isEmpty() || ScriptTasksTest.sim.posts.stream().anyMatch(p -> p.contains("rror")), "a script error for " + input);
		}
		// the input changed and the function edited after the start: that task keeps what it started with, the next uses the new
		ScriptTasksTest.clearLog();
		msg("send changeAfterStart to cd btn \"Sum\"");
		waitFor("completed");
		check(log().endsWith("completed|Sum|true|sumSquares|5\n"), "the start's input and function: " + log());
		ScriptTasksTest.clearLog();
		msg("put [1, 2] into gInput");
		click(sum);
		waitFor("completed");
		check(log().endsWith("completed|Sum|true|sumSquares|1005\n"), "the next task uses the new function: " + log());
		sum.setScript(SUM + ScriptTasksTest.RECORDER);
		// started from a shared behavior: the behavior's function, not the object's own of the same name
		ScriptTasksTest.clearLog();
		click(shared);
		waitFor("behavior|");
		check(log().equals("behavior|Shared|true|doubled|12\n"), "from a behavior: " + log());
		all.add(log());
		// computationError with the name and line, the other numbers
		spin.setScript(LONG + START_ONE);
		String[][] cases = {
			{"boom", "[3]", "failed|true|boom|computationError|boom, line " + lineOf("put x * x into x") + ": the result is not a finite number"},
			{"pick", "[1, 2]", "failed|true|pick|computationError|pick, line " + lineOf("return v[the number") + ": the list has no element 3"},
			{"noReturn", "[-1]", "failed|true|noReturn|computationError|noReturn, line " + lineOf("end noReturn") + ": the function ended without returning a number"},
			{"choose", "[3, 5, 0, -2, 1, 9]", "completed|Spin|true|choose|-13"},
			{"down", "[1, 2, 3]", "completed|Spin|true|down|321"},
			{"stats", "[2, 4, 4, 4, 5, 5, 7, 9]", "completed|Spin|true|stats|256"},
		};
		for (String[] c : cases) {
			String got = run(c[0], c[1]);
			check(got.equals(c[2] + "\n"), c[0] + ": " + got);
			all.add(got);
		}
		// functions refused at the start, with their line
		String[][] refused = {{"bad1", "line " + lineOf("put the ticks")}, {"bad2", "line " + lineOf("gNever")}, {"bad3", "line " + lineOf("other(v)")},
			{"bad4", "line " + lineOf("x / 2")}, {"bad5", "line " + lineOf("repeat while")}, {"bad6", "line " + lineOf("field 1")}};
		for (String[] r : refused) {
			ScriptTasksTest.sim.dialogs.clear(); ScriptTasksTest.sim.posts.clear();
			msg("send \"startOne " + r[0] + ",1\" to cd btn \"Spin\"");
			String shown = String.join(" ", ScriptTasksTest.sim.dialogs) + String.join(" ", ScriptTasksTest.sim.posts);
			check(shown.contains(r[1]) && shown.contains(r[0]), r[0] + " refused at its " + r[1] + ": " + shown);
		}
		// the step budget
		System.setProperty("hz.task.computeSteps", "100000");
		String budget = run("spin", "[2]");
		System.clearProperty("hz.task.computeSteps");
		check(budget.equals("failed|true|spin|computationError|spin: the computation took more than 100000 steps\n"), "budget: " + budget);
		all.add(budget);
		// a long computation: the card is used meanwhile, cancel task ends it once, no completed comes
		ScriptTasksTest.clearLog();
		click(spin);
		msg("put \"typed\" & return after gLog");
		ScriptTasksTest.sim.click(ScriptTasksTest.otherBtn.left + 10, ScriptTasksTest.otherBtn.top + 10);
		Thread.sleep(150);
		check(!ScriptTasks.ids().isEmpty(), "still computing");
		msg("cancel task gReq");
		msg("put \"it=\" & it & return after gLog");
		ScriptTasksTest.settle(500);
		check(log().equals("typed\nother\ncancelled|true|spin\nit=true\n"), "cancel while computing: " + log());
		check(ScriptTasks.ids().isEmpty(), "the computation ended");
		all.add(log());
		return all;
	}

	/** The module against the interpreter on one numeric loop: the same value, the time to get ready and to compute */
	static void speed() throws Exception {
		ArrayList<String> items = new ArrayList<>();
		for (int i = 0; i < 200000; i++) items.add((i % 97) + "." + (i % 7));
		String encoded = TalkCollection.encodeArray(items);
		MemoryData g = TTalk.globalData;
		synchronized (g) { int i = g.nameList.indexOf("ginput"); g.valueList.set(i, encoded); }
		String[] value = new String[2];
		long[][] t = new long[2][];
		String[] modes = {"interpreter", "auto"};
		for (int m = 0; m < 2; m++) {
			System.setProperty("hz.task.compute", modes[m]);
			long prepare = Long.MAX_VALUE, compute = Long.MAX_VALUE, total = Long.MAX_VALUE, start = Long.MAX_VALUE;
			for (int round = 0; round < 6; round++) { // (the first rounds warm the JVM up)
				ScriptTasksTest.clearLog();
				long t0 = System.nanoTime();
				click(sum);
				long ts = System.nanoTime(); // (the click's handler ran: the start statement checked the function, read the list)
				check(log().startsWith("started"), "the handler ran in the click: " + log());
				waitFor("completed");
				long t1 = System.nanoTime();
				if (round >= 2) { prepare = Math.min(prepare, TaskFunction.lastPrepareNanos); compute = Math.min(compute, TaskFunction.lastComputeNanos); total = Math.min(total, t1 - t0); start = Math.min(start, ts - t0); }
				value[m] = log().substring(log().lastIndexOf('|') + 1).trim();
			}
			check(TaskFunction.lastPath.equals(m == 0 ? "interpreter" : "wasm"), "path " + TaskFunction.lastPath);
			t[m] = new long[] {prepare, compute, total, start};
		}
		// the card's answer to a click (a handler that writes a line): idle, then while a long computation runs on its thread
		long[] answer = new long[2];
		for (int busy = 0; busy < 2; busy++) {
			if (busy == 1) { ScriptTasksTest.clearLog(); click(spin); Thread.sleep(50); check(!ScriptTasks.ids().isEmpty(), "computing"); }
			long best = Long.MAX_VALUE, worst = 0;
			for (int k = 0; k < 10; k++) {
				msg("put empty into gLog");
				long t0 = System.nanoTime();
				ScriptTasksTest.sim.click(ScriptTasksTest.otherBtn.left + 10, ScriptTasksTest.otherBtn.top + 10);
				waitFor("other");
				long d = System.nanoTime() - t0;
				best = Math.min(best, d); worst = Math.max(worst, d);
			}
			answer[busy] = worst;
			if (busy == 1) { check(!ScriptTasks.ids().isEmpty(), "still computing"); msg("cancel task gReq"); ScriptTasksTest.settle(300); check(ScriptTasks.ids().isEmpty(), "cancelled"); }
			System.out.printf("  a click on the card %s: %.2f to %.2f ms%n", busy == 0 ? "idle" : "while computing", best / 1e6, worst / 1e6);
		}
		check(answer[1] < 1_000_000_000L, "the card answers while computing");
		System.clearProperty("hz.task.compute");
		check(value[0].equals(value[1]), "the same value: " + value[0] + " / " + value[1]);
		System.out.printf("speed, 200000 elements, sumSquares = %s%n  interpreter: start statement %.2f ms, prepare %.2f ms, compute %.2f ms, click to message %.1f ms%n" +
			"  module:      start statement %.2f ms, prepare %.2f ms, compute %.2f ms, click to message %.1f ms (compute %.1fx faster)%n",
			value[0], t[0][3] / 1e6, t[0][0] / 1e6, t[0][1] / 1e6, t[0][2] / 1e6, t[1][3] / 1e6, t[1][0] / 1e6, t[1][1] / 1e6, t[1][2] / 1e6, (double) t[0][1] / t[1][1]);
		check(t[1][1] < t[0][1], "the module computes faster than the interpreter");
	}

	public static void main(String[] args) throws Exception {
		try { run(); }
		catch (Throwable e) { e.printStackTrace(); System.exit(1); }
		System.exit(0);
	}

	/** A list given as a dictionary with keys 1 to n (as put … into v[i] makes it): read in key order, gaps refused */
	static void dictionaryLists() throws Exception {
		java.util.LinkedHashMap<String, String> m = new java.util.LinkedHashMap<>();
		m.put("3", "30"); m.put("1", "10"); m.put("2", "2.5");
		check(java.util.Arrays.equals(TaskFunction.numbers(TalkCollection.encodeDictionary(m)), new double[] {10, 2.5, 30}), "dictionary in key order");
		for (String bad : new String[] {"4", "0", "01", "x"}) {
			java.util.LinkedHashMap<String, String> g = new java.util.LinkedHashMap<>(m);
			g.remove("3"); g.put(bad, "1");
			try { TaskFunction.numbers(TalkCollection.encodeDictionary(g)); check(false, "a gap with key " + bad); }
			catch (xTalkException e) { check(e.getMessage() != null, "gap message"); }
		}
		java.util.LinkedHashMap<String, String> big = new java.util.LinkedHashMap<>();
		for (int i = 200000; i >= 1; i--) big.put(Integer.toString(i), Integer.toString(i % 97));
		long t = System.nanoTime();
		double[] d = TaskFunction.numbers(TalkCollection.encodeDictionary(big));
		check(d.length == 200000 && d[0] == 1 && d[96] == 0, "200,000 dictionary elements");
		System.out.println("dictionary list of 200,000: " + (System.nanoTime() - t) / 1_000_000 + " ms");
	}

	static void run() throws Exception {
		dictionaryLists();
		ScriptTasksTest.serve();
		Path dir = Files.createTempDirectory("task-functions");
		TalkWasm.backend = TalkWasmJvm.testBackend();
		TalkWasm.loopsOnly = true; // (as the desktop: the usual calls stay the interpreter's)
		ScriptTasks.backendForTest = ScriptWeb.TASKS;
		setUp(new PlayerSim(), dir, "Module.hzb");
		List<String> module = scenarios();
		check(TaskFunction.lastPath.equals("wasm"), "the desktop ran the module: " + TaskFunction.lastPath);
		speed();

		System.setProperty("hz.task.compute", "interpreter");
		List<String> interpreter = scenarios();
		check(TaskFunction.lastPath.equals("interpreter"), "the interpreter ran: " + TaskFunction.lastPath);
		System.clearProperty("hz.task.compute");

		ScriptTasks.backendForTest = null;
		ScriptTasks.endAll();
		setUp(new ScriptTasksTest.Page(), dir, "Web.hzb");
		List<String> web = scenarios();

		check(module.size() == interpreter.size() && module.size() == web.size(), "as many scenarios");
		for (int i = 0; i < module.size(); i++) {
			check(module.get(i).equals(interpreter.get(i)), "module vs interpreter, scenario " + i + ":\n" + module.get(i) + "---\n" + interpreter.get(i));
			check(module.get(i).equals(web.get(i)), "desktop vs browser, scenario " + i + ":\n" + module.get(i) + "---\n" + web.get(i));
		}
		System.out.println("ScriptTaskFunctionTest passed (" + module.size() + " scenarios, module = interpreter = browser)");
	}
}
