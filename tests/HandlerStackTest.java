import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Deep handler calls where the script engine's stack is small (HandlerStack, the browser): each few levels run on a new stack
 * (a stand-in host here), and what the scripts do stays the same as without a host: results, messages sent, do, parameters,
 * closures, an error caught some stacks above, "Too much handler recursion" at the limit, exit to HyperCard; a host
 * that cannot renew the stack and has no room left stops the script with that error instead.
 * -Dhandlerstack.web=<folder>: the stack exported for tools/wasm-core/recursion-browser.cjs, with what each case gives.
 */
public class HandlerStackTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static final String SCRIPT = String.join("\n",
		"function down n",
		"  if n = 0 then",
		"    wait 1 tick",
		"    return 0",
		"  end if",
		"  repeat 1",
		"    if n > 0 then",
		"      put (max(1, length(down(n - 1) & \"x\")) + abs(n)) into k",
		"    end if",
		"  end repeat",
		"  return k",
		"end down",
		"on hard n",
		"  global gCount",
		"  if n > 0 then",
		"    add 1 to gCount",
		"    repeat 1",
		"      if true then",
		"        if n mod 2 = 0 then",
		"          do \"hard \" & (n - 1)",
		"        else",
		"          send \"hard \" & (n - 1) to me",
		"        end if",
		"      end if",
		"    end repeat",
		"  end if",
		"end hard",
		"on fill n, v",
		"  global gLog",
		"  put n & \",\" after v",
		"  if n > 1 then fill n - 1, v",
		"  else put v & paramCount() & param(0) into gLog",
		"end fill",
		"on viaClosure n",
		"  global gCount",
		"  create closure x into c",
		"    return x + 1",
		"  end closure",
		"  invoke closure c with gCount into gCount",
		"  if n > 0 then viaClosure n - 1",
		"end viaClosure",
		"on fail n",
		"  if n = 0 then throw \"bottom\"",
		"  fail n - 1",
		"end fail",
		"on leave n",
		"  if n = 0 then exit to HyperCard",
		"  leave n - 1",
		"end leave");
	/** What is run, and what gLog has then (null: as on the desktop) */
	static final String[][] CASES = {
		{"nested", "put down(120) into gLog", null},
		{"do and send", "put 0 into gCount\nhard 100\nput gCount into gLog", "100"},
		{"parameters", "fill 30, empty", null},
		{"closures", "put 0 into gCount\nviaClosure 40\nput gCount into gLog", "41"},
		{"an error caught above", "try\n  fail 50\ncatch e\n  put \"caught\" && e into gLog\nend try", null},
		{"and calls go on", "put down(60) into gLog", null},
		{"too deep", "put \"before\" into gLog\nget down(500)\nput \"not stopped\" into gLog", "before"},
		{"calls after it", "put down(100) into gLog", null},
		{"exit to HyperCard", "put \"left\" into gLog\nleave 50\nput \"not left\" into gLog", "left"},
		{"calls after that", "put down(90) into gLog", null},
	};

	static void setUp(PlayerSim sim, Path dir, String name) throws Exception {
		ClosureTest.setUp(sim, dir, name);
		StringBuilder s = new StringBuilder(SCRIPT);
		for (int i = 0; i < CASES.length; i++) s.append("\non case").append(i + 1).append("\n  global gLog, gCount\n  put empty into gLog\n  ")
			.append(CASES[i][1].replace("\n", "\n  ")).append("\nend case").append(i + 1);
		ClosureTest.button(ClosureTest.first, "Deep", 320, s.toString());
	}

	static List<String> run() throws Exception {
		List<String> all = new ArrayList<>();
		for (int i = 0; i < CASES.length; i++) {
			ClosureTest.sim.dialogs.clear();
			ClosureTest.msg("send \"case" + (i + 1) + "\" to cd btn \"Deep\"");
			TTalk.stop = false;
			String got = ClosureTest.log();
			if (CASES[i][2] != null) check(got.equals(CASES[i][2]), CASES[i][0] + ": " + got + " " + ClosureTest.sim.dialogs);
			boolean told = ClosureTest.sim.dialogs.toString().contains("recursion");
			check(told == CASES[i][0].equals("too deep"), CASES[i][0] + ", the dialogs: " + ClosureTest.sim.dialogs);
			check(ScriptDebugger.frameDepth() == 0, CASES[i][0] + ": frames left");
			all.add(got);
		}
		return all;
	}

	static void web(String folder, List<String> expected) throws Exception {
		ClosureTest.stack.saveXML = XMLwrite.withoutAutosave(ClosureTest.stack);
		check(ClosureTest.stack.saveXML.saveStackNow(), "save the Web fixture");
		WebExport.export(ClosureTest.stack, new java.io.File("build/wasm-core/web-player"), new java.io.File(folder));
		StringBuilder tsv = new StringBuilder();
		for (int i = 0; i < CASES.length; i++) tsv.append(CASES[i][0]).append('\t').append(expected.get(i).replaceFirst("\\.0$", "")).append('\n');
		Files.writeString(Path.of(folder + "-expected.tsv"), tsv.toString());
		System.out.println("HandlerStackTest: exported to " + folder);
	}

	static int renewed, most;

	static void test() throws Exception {
		Path dir = Files.createTempDirectory("handlerstack");
		setUp(new PlayerSim(), dir, "Deep.hzb");
		check(HandlerStack.host == null, "no host on the JVM");
		List<String> plain = run();
		check(plain.get(2).startsWith("30,29,") && plain.get(4).startsWith("caught bottom"), "the desktop's own: " + plain);
		String folder = System.getProperty("handlerstack.web");
		if (folder != null) { web(folder, plain); return; }

		HandlerStack.host = new HandlerStack.Host() {
			int below; // (the frames under the stack in use)
			@Override public boolean renews() { return true; }
			@Override public boolean room(int depth) { throw new AssertionError("not asked"); }
			@Override public void fresh(Runnable work) {
				int was = below;
				most = Math.max(most, ScriptDebugger.frameDepth() - below);
				below = ScriptDebugger.frameDepth();
				renewed++;
				work.run();
				below = was;
			}
		};
		List<String> deep = run();
		check(deep.equals(plain), "with new stacks:\n" + deep + "\nwithout:\n" + plain);
		check(renewed > 100 && most == HandlerStack.LEVELS, "a new stack each " + HandlerStack.LEVELS + " levels: " + renewed + " stacks, " + most + " levels");

		// a host whose stack holds 20 levels, and no new ones
		HandlerStack.host = new HandlerStack.Host() {
			@Override public boolean renews() { return false; }
			@Override public boolean room(int depth) { return depth < 20; }
			@Override public void fresh(Runnable work) { throw new AssertionError("no new stacks"); }
		};
		ClosureTest.sim.dialogs.clear();
		ClosureTest.msg("send \"case7\" to cd btn \"Deep\"");
		TTalk.stop = false;
		check(ClosureTest.log().equals("before") && ClosureTest.sim.dialogs.toString().contains("recursion"), "no room: " + ClosureTest.log() + ClosureTest.sim.dialogs);
		HandlerStack.host = null;
		System.out.println("HandlerStackTest: " + CASES.length + " cases the same on new stacks (" + renewed + " of them)");
	}

	public static void main(String[] args) throws Exception {
		// (PlayerSim runs the scripts on this thread: as much stack as the desktop's script thread)
		Thread t = new Thread(null, () -> {
			try { test(); } catch (Throwable e) { e.printStackTrace(); System.exit(1); }
			System.exit(0);
		}, "test", 256L << 20);
		t.start();
		t.join();
	}
}
