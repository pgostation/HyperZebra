import java.awt.EventQueue;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

/**
 * Warnings while scripts run (TalkWarnings): a global used without global, a misspelt variable, a chunk past the end of its
 * text (not when it is compared with empty), delete of a chunk that is not there, go to a card that is not there (not when
 * the next lines read the result). The script runs as before; the warning is kept for the line it came from, counted, the
 * Script Editor marks the line, and an edit at or before it forgets it. A long loop compiled by the JIT gives the same count
 * and the same values. Off: nothing is kept. hz run --warnings prints them, --json lists them.
 * A copy of the HyperTalk Probe stack opens in the card window (needs a screen).
 */
public class TalkWarningsTest {
	static int failures = 0;
	static void check(boolean ok, String name) { if(!ok){ failures++; System.out.println("FAIL: "+name); } }
	static void assertEquals(Object expected, Object actual, String name) {
		if(!Objects.equals(expected, actual)){ failures++; System.out.println("FAIL: "+name+": expected ["+expected+"] got ["+actual+"]"); }
	}

	static final TTalk testTalk = new TTalk();
	static MemoryData memory() {
		MemoryData m = new MemoryData();
		m.treeset = new TreeSet<String>(); m.nameList = new ArrayList<String>(); m.valueList = new ArrayList<String>();
		return m;
	}
	static String run(String script) throws Exception {
		TTalk.stop = false;
		Method ex = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class,
			MemoryData.class, String[].class, int.class);
		ex.setAccessible(true);
		try{
			Object r = ex.invoke(testTalk, card, card, "test", script, memory(), new String[0], 1);
			Field f = r.getClass().getDeclaredField("theResult"); f.setAccessible(true);
			return (String)f.get(r);
		}catch(InvocationTargetException e){
			return "ERROR: "+e.getCause().getMessage();
		}
	}
	static void flush() throws Exception {
		for(int i=0; i<3; i++){ EventQueue.invokeAndWait(() -> { }); Thread.sleep(5); }
	}
	/** The message sent to the card on the script thread, as a click sends it, and waited for: the script thread's return to
	 *  idle empties the debugger's handler frames (where a warning finds its line), so a long run of the test's own thread
	 *  (run) may lose some of its warnings' lines to it */
	static void send(String message) throws Exception {
		TTalk.CallMessage(message, card);
		long t0 = System.currentTimeMillis();
		for(int quiet=0; quiet<5 && System.currentTimeMillis()-t0<20000; ){
			Thread.sleep(5);
			EventQueue.invokeAndWait(() -> { });
			quiet = TTalk.idle && TTalk.messageList.isEmpty() ? quiet+1 : 0;
		}
		flush();
	}
	/** Waits until s holds, at most 30 s: the script editor's window and its marks took over 10 s once while the other tests
	 *  of a full run loaded the machine (test.sh runs them side by side); a wait that is met returns at once. */
	static boolean waitFor(java.util.function.BooleanSupplier s, String what) throws Exception {
		long t0 = System.currentTimeMillis();
		while(!s.getAsBoolean()){
			if(System.currentTimeMillis()-t0>30000){ failures++; System.out.println("FAIL: timed out waiting for "+what); return false; }
			Thread.sleep(10);
		}
		flush();
		return true;
	}
	static <T> T onEdt(java.util.function.Supplier<T> s) throws Exception {
		Object[] r = new Object[1];
		EventQueue.invokeAndWait(() -> r[0] = s.get());
		@SuppressWarnings("unchecked") T t = (T)r[0];
		return t;
	}

	static OCard card;

	static final String SCRIPT = String.join("\n",
		"on wSetup",
		"  global gScore",
		"  put 10 into gScore",
		"end wSetup",
		"",
		"on wGlobal",
		"  put gScore into x -- forgot global",
		"  return x",
		"end wGlobal",
		"",
		"on wSpelling",
		"  put 3 into total",
		"  put totla into y -- misspelt",
		"  return y",
		"end wSpelling",
		"",
		"on wChunks",
		"  put \"a,b\" into t",
		"  put item 5 of t into a -- past the end",
		"  if item 6 of t is empty then put 1 into b",
		"  if item 7 of t is not empty then put 2 into b",
		"  if empty = item 8 of t then put 3 into b",
		"  if the third item of t = \"\" then put 4 after b",
		"  put the fourth item of t into c -- ordinal past the end",
		"  return a & b & c",
		"end wChunks",
		"",
		"on wLoop",
		"  put \"a,b\" into t",
		"  repeat with i = 1 to 100",
		"    put item 3 of t & i after s -- in a long loop",
		"    put the fifth item of t after s -- an ordinal in a long loop",
		"  end repeat",
		"  return the number of chars of s",
		"end wLoop",
		"",
		"on wDelete",
		"  put \"a\" & return & \"b\" into t",
		"  delete line 7 of t -- nothing there",
		"  return t",
		"end wDelete",
		"",
		"on wGo",
		"  go card \"nowhere at all\" -- no such card",
		"end wGo",
		"",
		"on wGoChecked",
		"  go card \"nowhere at all\"",
		"  if the result is not empty then return \"checked\"",
		"end wGoChecked",
		"",
		"on wQuiet",
		"  put plain into style -- an unquoted literal, as HyperCard has it",
		"  put line 2 of (\"a\" & return & \"b\") into l",
		"  delete item 1 of l",
		"  return style & l",
		"end wQuiet");

	/** The 0-based line of the script that holds text */
	static int lineOf(String text){
		String[] lines = SCRIPT.split("\n", -1);
		for(int i=0; i<lines.length; i++) if(lines[i].contains(text)) return i;
		throw new AssertionError("no line with "+text);
	}

	static List<String> warnings(){
		List<String> out = new ArrayList<>();
		for(TalkWarnings.Warning w : TalkWarnings.of(card)) out.add((w.line+1)+" "+w.kind+" x"+w.count+": "+w.english());
		return out;
	}

	static TalkWarnings.Warning at(int line){
		for(TalkWarnings.Warning w : TalkWarnings.of(card)) if(w.line==line) return w;
		return null;
	}

	static void runtime() throws Exception {
		TalkWarnings.enabled = true;
		card.setScript(SCRIPT);
		assertEquals("gScore", run("wSetup\nwGlobal\nreturn the result"), "a global used without global is its own name, as in HyperCard");
		run("wSetup\nwGlobal");
		TalkWarnings.Warning g = at(lineOf("forgot global"));
		check(g!=null && g.kind.equals(TalkWarnings.GLOBAL) && g.english().contains("write global gScore in the handler"), "a forgotten global: "+warnings());
		run("wSpelling");
		TalkWarnings.Warning sp = at(lineOf("misspelt"));
		check(sp!=null && sp.kind.equals(TalkWarnings.SPELLING) && sp.english().contains("Did you mean total?"), "a misspelt variable: "+warnings());
		assertEquals("34", run("wChunks\nreturn the result"), "the chunks read as HyperCard reads them");
		TalkWarnings.Warning c = at(lineOf("past the end"));
		check(c!=null && c.kind.equals(TalkWarnings.CHUNK) && c.english().equals("There is no item 5: the text has only 2, so it reads as empty"),
			"a chunk past the end: "+warnings());
		check(at(lineOf("item 6 of t is empty"))==null && at(lineOf("item 7 of t is not empty"))==null && at(lineOf("empty = item 8"))==null
			&& at(lineOf("the third item of t = \"\""))==null, "no warning for a chunk compared with empty: "+warnings());
		TalkWarnings.Warning o = at(lineOf("ordinal past the end"));
		check(o!=null && o.english().startsWith("There is no item 4: the text has only 2"), "an ordinal chunk past the end: "+warnings());

		//a long loop: the JIT compiles it after a few rounds, and hands the statement back for each warning
		int compiledBefore = TalkJit.compiled;
		send("wLoop");
		TalkWarnings.Warning loop = at(lineOf("in a long loop"));
		check(loop!=null && loop.count==100, "one warning for the loop's line, counted 100 times: "+warnings());
		TalkWarnings.Warning ordinal = at(lineOf("an ordinal in a long loop"));
		check(ordinal!=null && ordinal.count==100 && ordinal.english().startsWith("There is no item 5:"), "the ordinal's warning, 100 times: "+warnings());
		String withWarnings = run("wLoop\nreturn the result");
		TalkWarnings.enabled = false;
		String without = run("wLoop\nreturn the result");
		TalkWarnings.enabled = true;
		assertEquals(without, withWarnings, "the loop's value is the same with warnings and without");
		assertEquals("192", withWarnings, "the loop's value");
		System.out.println("  JIT blocks compiled meanwhile: "+(TalkJit.compiled-compiledBefore)+" (JIT "+(TalkJit.enabled ? "on" : "off")+")");

		assertEquals("a"+"\n"+"b", run("wDelete\nreturn the result"), "delete of a line that is not there changes nothing");
		TalkWarnings.Warning d = at(lineOf("nothing there"));
		check(d!=null && d.kind.equals(TalkWarnings.DELETE) && d.english().contains("so delete takes nothing out"), "delete of nothing: "+warnings());
		OCard before = PCARD.pc.stack.curCard;
		run("wGo\nwGoChecked");
		check(PCARD.pc.stack.curCard==before, "go to no card stays on the card");
		TalkWarnings.Warning go = at(lineOf("no such card"));
		check(go!=null && go.kind.equals(TalkWarnings.RESULT) && go.english().contains("(the result is “No such card”)"), "go to no card: "+warnings());
		int checkedLine = lineOf("if the result is not empty")-1;
		check(at(checkedLine)==null, "no warning when the next line reads the result: "+warnings());
		run("wQuiet");
		for(String q : new String[]{"put plain into style", "put line 2 of", "delete item 1 of l"})
			check(at(lineOf(q))==null, "no warning for HyperCard's usual ways: "+q+": "+warnings());
		int count = at(lineOf("forgot global")).count;
		run("wGlobal");
		assertEquals(count+1, at(lineOf("forgot global")).count, "the same warning again is counted, not added");
	}

	static void editor() throws Exception {
		ScriptEditor.openScriptEditor(PCARD.pc, card);
		waitFor(() -> { try{ ScriptArea a = onEdt(() -> ScriptEditor.areaFor(card)); return a!=null && a.isShowing(); }catch(Exception e){ return false; } }, "the script editor");
		ScriptArea area = onEdt(() -> ScriptEditor.areaFor(card));
		int goLine = lineOf("no such card"), globalLine = lineOf("forgot global");
		waitFor(() -> { try{ return onEdt(() -> running(area, goLine)!=null); }catch(Exception e){ return false; } }, "the editor's run warnings");
		ScriptArea.ScriptDiagnostic d = onEdt(() -> running(area, globalLine));
		check(d!=null && d.warning, "the editor marks the line of a warning as a warning");
		String message = onEdt(() -> d==null ? "" : d.message());
		int times = at(globalLine).count;
		check(message.contains("gScore") && (message.contains("("+times+" times)") || message.contains(times+" 回")), "the editor's text says how many times: "+message);
		//a line given while the editor is open is marked at once
		run("wSpelling");
		run("wSpelling");
		waitFor(() -> { try{ return onEdt(() -> { ScriptArea.ScriptDiagnostic s = running(area, lineOf("misspelt")); return s!=null && s.running.count>=3; }); }catch(Exception e){ return false; } }, "a new warning's count in the open editor");
		//an edit above a warning forgets it (its lines may have moved); those above the edit stay
		int insertAt = lineOf("on wDelete");
		EventQueue.invokeAndWait(() -> {
			try{
				int offset = area.getDocument().getDefaultRootElement().getElement(insertAt).getStartOffset();
				area.getDocument().insertString(offset, "-- a note\n", null);
			}catch(Exception e){ throw new RuntimeException(e); }
		});
		flush();
		check(at(goLine)==null && at(lineOf("nothing there"))==null, "warnings below an edit are forgotten: "+warnings());
		check(at(globalLine)!=null, "warnings above an edit stay: "+warnings());
		check(onEdt(() -> running(area, goLine))==null && onEdt(() -> running(area, globalLine))!=null, "the editor's marks follow");
		//a new script has none
		card.setScript(SCRIPT);
		EventQueue.invokeAndWait(area::refreshRunWarnings);
		check(TalkWarnings.of(card).isEmpty() && onEdt(() -> running(area, globalLine))==null, "a new script forgets the warnings");
		//off: nothing is kept
		TalkWarnings.enabled = false;
		run("wSetup\nwGlobal\nwChunks\nwDelete\nwGo");
		check(TalkWarnings.of(card).isEmpty(), "off: no warnings: "+warnings());
		TalkWarnings.enabled = true;
	}

	static ScriptArea.ScriptDiagnostic running(ScriptArea area, int line){
		for(ScriptArea.ScriptDiagnostic d : area.diagnostics) if(d.running!=null && d.line==line) return d;
		return null;
	}

	/** hz run --warnings prints them on stderr; --json lists them; without --warnings nothing is said */
	static void commandLine() throws Exception {
		Path work = Files.createTempDirectory("hzwarn");
		Path stack = Paths.get("tests/data/stacktext/Sample.hzb").toAbsolutePath();
		String set = "set the script of this card to " + hzQuote(SCRIPT);
		HzCliTest.Run r = HzCliTest.hz(work, "run", stack.toString(), "--no-startup", "--warnings", "-e", set, "--handler", "wSetup", "--handler", "wGlobal", "--handler", "wChunks");
		check(r.code==0 && r.err.contains("warning: card ") && r.err.contains(", line "+(lineOf("forgot global")+1)+": gScore is the text")
			&& r.err.contains("There is no item 5: the text has only 2"), "hz run --warnings: "+r.out+r.err);
		r = HzCliTest.hz(work, "run", stack.toString(), "--no-startup", "--warnings", "--json", "-e", set, "--handler", "wDelete");
		check(r.code==0 && r.out.contains("\"warnings\":[{\"message\":\"There is no line 7") && r.out.contains("\"kind\":\"delete\""), "hz run --warnings --json: "+r.out+r.err);
		r = HzCliTest.hz(work, "run", stack.toString(), "--no-startup", "--json", "-e", set, "--handler", "wDelete");
		check(r.code==0 && !r.out.contains("\"warnings\"") && !r.err.contains("warning:"), "no --warnings, no warnings: "+r.out+r.err);
	}

	/** A text as a HyperZebraTalk expression: its lines joined with return, quotes as quote */
	static String hzQuote(String s){
		StringBuilder b = new StringBuilder();
		String[] lines = s.split("\n", -1);
		for(int i=0; i<lines.length; i++){
			if(i>0) b.append(" & return & ");
			b.append('"').append(lines[i].replace("\"", "\" & quote & \"")).append('"');
		}
		return b.toString();
	}

	public static void main(String[] args) throws Exception {
		Path source = TestData.file("HyperTalk Probe.hzb").toPath();
		Path dir = Files.createTempDirectory("hzwarnings");
		Path main = dir.resolve("Warnings.hzb");
		NavigationTest.copyDir(source, main);
		final String mainPath = main.toString();
		new Thread(() -> { try{ PCARD.main(new String[]{mainPath}); }catch(Exception e){ e.printStackTrace(); } }).start();
		long t0 = System.currentTimeMillis();
		while(PCARD.pc==null || PCARD.pc.stack==null || PCARD.pc.stack.curCard==null || !TTalk.idle){
			Thread.sleep(200);
			if(System.currentTimeMillis()-t0>60000){ System.out.println("FAIL: boot timeout"); System.exit(1); }
		}
		Thread.sleep(1000);
		TTalk.errorDialogForTest = () -> 0;
		TTalk.lockErrorDialogs = true;
		try{
			run("choose browse tool\ngo first\ndoMenu \"New Card\"");
			flush();
			card = PCARD.pc.stack.curCard;
			runtime();
			editor();
			commandLine();
		}catch(Throwable e){
			e.printStackTrace();
			failures++;
		}
		System.out.println(failures==0 ? "TalkWarningsTest: all passed" : "TalkWarningsTest: "+failures+" failure(s)");
		System.exit(failures==0 ? 0 : 1);
	}
}
