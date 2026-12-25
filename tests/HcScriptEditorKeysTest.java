import java.awt.Component;
import java.awt.EventQueue;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;

/**
 * HyperCard's keys in HyperZebra's script editor and its debugger (HyperCard 2.4's script editor menus, as
 * HyperCardResources68k has them, and its HyperTalk Reference stack): the items' Command keys, the keys running their
 * actions (Find Selection, Use Selection for Find, Find Again, Check Syntax, Enter, Option-Return, Tab), and the debugger
 * taking Command-S, -I, -T, -G and -A while it has a script (Step, Step Into, Trace Into, Go, Abort) and giving them back.
 * A copy of the HyperTalk Probe stack opens in the card window (needs a screen); the keys go to the script as the keyboard
 * sends them.
 */
public class HcScriptEditorKeysTest {
	static int failures = 0;
	static void assertEquals(Object expected, Object actual, String name) {
		if(!Objects.equals(expected, actual)){ failures++; System.out.println("FAIL: "+name+": expected ["+expected+"] got ["+actual+"]"); }
	}
	static void assertTrue(boolean cond, String name) { if(!cond){ failures++; System.out.println("FAIL: "+name); } }

	static final TTalk testTalk = new TTalk();
	static MemoryData memory() {
		MemoryData m = new MemoryData();
		m.treeset = new TreeSet<String>(); m.nameList = new ArrayList<String>(); m.valueList = new ArrayList<String>();
		return m;
	}
	static String run(String script) throws Exception {
		TTalk.stop = false;
		OCard card = PCARD.pc.stack.curCard;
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
	static void waitIdle() throws Exception {
		long t0 = System.currentTimeMillis();
		for(int quiet=0; quiet<5 && System.currentTimeMillis()-t0<10000; ){
			Thread.sleep(5);
			EventQueue.invokeAndWait(() -> { });
			quiet = TTalk.idle && TTalk.messageList.isEmpty() ? quiet+1 : 0;
		}
		flush();
	}
	static boolean waitFor(java.util.function.BooleanSupplier s, String what) throws Exception {
		long t0 = System.currentTimeMillis();
		while(!s.getAsBoolean()){
			if(System.currentTimeMillis()-t0>10000){ failures++; System.out.println("FAIL: timed out waiting for "+what); return false; }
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

	static final int COMMAND = GMenu.isMacOSX() ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;

	/** A key pressed (and typed, for a character) and released at the script, the way the keyboard sends it */
	static void press(Component target, int key, char ch, int modifiers, int location) throws Exception {
		long now = System.currentTimeMillis();
		EventQueue.invokeAndWait(() -> {
			target.dispatchEvent(new KeyEvent(target, KeyEvent.KEY_PRESSED, now, modifiers, key, ch, location));
			if(ch!=KeyEvent.CHAR_UNDEFINED && (modifiers & COMMAND)==0)
				target.dispatchEvent(new KeyEvent(target, KeyEvent.KEY_TYPED, now, modifiers, KeyEvent.VK_UNDEFINED, ch, KeyEvent.KEY_LOCATION_UNKNOWN));
			target.dispatchEvent(new KeyEvent(target, KeyEvent.KEY_RELEASED, now+20, modifiers, key, ch, location));
		});
		flush();
	}
	static void command(int key, char ch) throws Exception { press(area(), key, ch, COMMAND, KeyEvent.KEY_LOCATION_STANDARD); }

	static OCard card;
	static ScriptEditor editor() { return PCARD.pc.stack.scriptEditor; }
	static ScriptArea area() throws Exception { return onEdt(() -> ScriptEditor.areaFor(card)); }

	static void openEditor() throws Exception {
		ScriptEditor.openScriptEditor(PCARD.pc, card);
		waitFor(() -> { try{ ScriptArea a = area(); return a!=null && a.isShowing(); }catch(Exception e){ return false; } }, "the script editor");
	}
	static void setText(String text) throws Exception {
		ScriptArea a = area();
		EventQueue.invokeAndWait(() -> { a.replaceAllText(text); a.setCaretPosition(0); });
		flush();
	}
	static String text() throws Exception { ScriptArea a = area(); return onEdt(a::getText); }

	static JMenuItem item(String menu, String item) {
		JMenuBar bar = editor().getJMenuBar();
		return GMenu.searchMenuItem(bar, PCARD.pc.intl.getText(menu), PCARD.pc.intl.getText(item));
	}
	static String key(JMenuItem mi) {
		if(mi==null) return "no item";
		return key(mi.getAccelerator());
	}
	static String key(KeyStroke k) {
		if(k==null) return "none";
		if((k.getModifiers() & COMMAND)==0) return "no Command: "+k;
		return ((k.getModifiers()&InputEvent.SHIFT_DOWN_MASK)!=0 ? "Shift-" : "")+((k.getModifiers()&InputEvent.ALT_DOWN_MASK)!=0 ? "Option-" : "")
				+KeyEvent.getKeyText(k.getKeyCode());
	}

	// ------------------------------------------------------------------ the items' Command keys

	static void menuKeys() throws Exception {
		assertEquals("W", key(item("File", "Close")), "File > Close Script is Command-W");
		assertEquals("S", key(item("File", "Save")), "File > Save Script is Command-S");
		assertEquals("P", key(item("File", "Print Script…")), "File > Print Script is Command-P");
		assertTrue(item("File", "Print Script…").isEnabled(), "Print Script is on");
		if(!GMenu.isMacOSX()) assertEquals("Q", key(item("File", "Quit")), "File > Quit is Command-Q");
		assertEquals("Z", key(item("Edit", "Undo")), "Edit > Undo is Command-Z");
		assertEquals("A", key(item("Edit", "Select All")), "Edit > Select All is Command-A");
		assertEquals("F", key(item("Edit", "Find")), "Find… is Command-F");
		assertEquals("G", key(item("Edit", "Find Next")), "Find Again is Command-G");
		assertEquals("E", key(item("Edit", "Use Selection for Find")), "Enter 'Find' String is Command-E");
		assertEquals("H", key(item("Edit", "Find Selection")), "Find Selection is Command-H");
		assertEquals("R", key(item("Edit", "Replace")), "Replace… is Command-R");
		assertEquals("T", key(item("Edit", "Replace Next")), "Replace Again is Command-T");
		assertEquals("L", key(item("Script", "Next Window")), "Next Window is Command-L");
		assertEquals(KeyEvent.VK_MINUS, item("Script", "Comment").getAccelerator().getKeyCode(), "Comment is Command-hyphen");
		assertEquals(KeyEvent.VK_EQUALS, item("Script", "Uncomment").getAccelerator().getKeyCode(), "Uncomment is Command-=");
		assertEquals("K", key(item("Script", "Check Syntax")), "Check Syntax is Command-K");
		assertEquals("D", key(item("Script", "Set Checkpoint")), "Set Checkpoint is Command-D");
		assertEquals("Shift-K", key(item("Help", "HyperZebraTalk Reference")), "the Reference leaves Command-K to Check Syntax");
		// the debugger's items have HyperZebra's own keys until it has a script
		assertEquals("7", key(item("Debug", "Step")), "Step: Command-7 outside the debugger");
		assertEquals("8", key(item("Debug", "Step Into")), "Step Into: Command-8");
		assertEquals("9", key(item("Debug", "Step Out")), "Step Out: Command-9");
		assertEquals("none", key(item("Debug", "Trace")), "HyperCard's Trace has no key");
		assertEquals("5", key(item("Debug", "Trace Into")), "Trace Into: Command-5");
		assertEquals("6", key(item("Debug", "Run")), "Go: Command-6");
		assertEquals(KeyEvent.VK_PERIOD, item("Debug", "Abort").getAccelerator().getKeyCode(), "Abort: Command-Period");
		// no Command key on two items
		HashMap<String,String> seen = new HashMap<String,String>();
		JMenuBar bar = editor().getJMenuBar();
		for(int i=0; i<bar.getMenuCount(); i++) for(int j=0; j<bar.getMenu(i).getItemCount(); j++){
			JMenuItem mi = bar.getMenu(i).getItem(j);
			if(mi==null || mi.getAccelerator()==null) continue;
			String other = seen.put(mi.getAccelerator().toString(), mi.getText());
			assertTrue(other==null, "one item per key: "+mi.getAccelerator()+" "+other+" / "+mi.getText());
		}
		assertEquals("b", ScriptEditor.printText("abc", 1, 2), "Print Script prints the selection");
		assertEquals("abc", ScriptEditor.printText("abc", 1, 1), "or the whole script");
	}

	// ------------------------------------------------------------------ the keys run their actions

	static void editorKeys() throws Exception {
		String script = "on mouseUp\n  put \"apple\" into x\n  put x & \"apple\" into y\nend mouseUp";
		setText(script);
		int first = script.indexOf("apple"), second = script.indexOf("apple", first+1);
		ScriptArea a = area();
		EventQueue.invokeAndWait(() -> a.select(first, first+5));
		command(KeyEvent.VK_H, 'h');
		assertEquals("apple", editor().FindStr, "Command-H: the selection is the find string");
		assertEquals(second, (int)onEdt(a::getSelectionStart), "and its next occurrence is found");
		int into = script.indexOf("into"), into2 = script.indexOf("into", into+1);
		EventQueue.invokeAndWait(() -> a.select(into, into+4));
		command(KeyEvent.VK_E, 'e');
		assertEquals("into", editor().FindStr, "Command-E: the selection is the find string");
		assertEquals(into, (int)onEdt(a::getSelectionStart), "without finding");
		command(KeyEvent.VK_G, 'g');
		assertEquals(into2, (int)onEdt(a::getSelectionStart), "Command-G: Find Again");

		// Command-K: the first error's line, at once
		setText("on mouseUp\n  repeat 3\n    beep\nend mouseUp");
		command(KeyEvent.VK_K, 'k');
		assertTrue(a.errorCount()>0, "Command-K finds the open repeat");
		assertEquals(1, (int)onEdt(a::caretLine), "and selects its line");
		setText("on mouseUp\n  beep\nend mouseUp");
		command(KeyEvent.VK_K, 'k');
		assertEquals(0, a.errorCount(), "a good script: no error");

		// Option-Return: the line goes on below with ¬
		setText("on mouseUp\n  put \"a\" & \"b\" into x\nend mouseUp");
		int amp = text().indexOf("& ");
		EventQueue.invokeAndWait(() -> a.setCaretPosition(amp+2));
		press(a, KeyEvent.VK_ENTER, '\n', InputEvent.ALT_DOWN_MASK, KeyEvent.KEY_LOCATION_STANDARD);
		flush();
		String[] lines = text().split("\n", -1);
		assertEquals("  put \"a\" & ¬", lines[1], "Option-Return breaks the line with ¬");
		assertTrue(lines[2].trim().equals("\"b\" into x"), "the statement goes on below: "+lines[2]);
		assertEquals(4, lines.length, "one line more, no blank one");

		// Tab: the script formatted
		setText("on mouseUp\nbeep\nend mouseUp");
		EventQueue.invokeAndWait(() -> a.setCaretPosition(a.getText().indexOf("beep")));
		press(a, KeyEvent.VK_TAB, '\t', 0, KeyEvent.KEY_LOCATION_STANDARD);
		flush();
		assertEquals("on mouseUp\n  beep\nend mouseUp", text(), "Tab formats the script");

		// Enter: saved and closed
		setText("on mouseUp\n  beep 2\nend mouseUp");
		assertTrue(!a.saved, "an unsaved change");
		press(a, KeyEvent.VK_ENTER, '\n', 0, KeyEvent.KEY_LOCATION_NUMPAD);
		flush();
		assertEquals("on mouseUp\n  beep 2\nend mouseUp", String.join("\n", card.scriptList), "Enter saves the script");
		assertTrue(area()==null, "and closes it");
		// Return is still a new line
		openEditor();
		ScriptArea b = area();
		EventQueue.invokeAndWait(() -> b.setCaretPosition(b.getText().indexOf("beep")));
		press(b, KeyEvent.VK_ENTER, '\n', 0, KeyEvent.KEY_LOCATION_STANDARD);
		assertEquals(4, text().split("\n", -1).length, "Return is a new line");
		// Command-S saves outside the debugger
		command(KeyEvent.VK_S, 's');
		assertTrue(b.saved, "Command-S saves the script");
	}

	// ------------------------------------------------------------------ the debugger

	static final String DEBUGGED =
		"on hzDbg\n"+            // 0
		"  global gA\n"+         // 1
		"  put 1 into gA\n"+     // 2 (the checkpoint)
		"  hzSub\n"+             // 3
		"  put 4 into gA\n"+     // 4
		"end hzDbg\n"+           // 5
		"on hzSub\n"+            // 6
		"  put 3 into x\n"+      // 7
		"  put 5 into x\n"+      // 8
		"end hzSub";             // 9
	static final List<Integer> shown = Collections.synchronizedList(new ArrayList<Integer>());

	static boolean pausedAt(int line) { return ScriptDebugger.paused && ScriptDebugger.pausedLine==line; }

	/** hzDbg sent to the card: the debugger stops at the checkpoint */
	static boolean startDebugging() throws Exception {
		waitIdle();
		run("global gA\nput empty into gA");
		shown.clear();
		TTalk.CallMessage("hzDbg", card);
		if(!waitFor(() -> pausedAt(2), "the checkpoint")) return false;
		waitFor(() -> editor().menu.debugging, "the debugger's keys");
		return true;
	}

	static void debuggerKeys() throws Exception {
		openEditor();
		setText(DEBUGGED);
		command(KeyEvent.VK_S, 's');
		assertEquals(DEBUGGED, String.join("\n", card.scriptList), "the script saved");
		card.clearCheckpoints();
		card.toggleCheckpoint(2);
		run("set the traceDelay to 0");
		ScriptDebugger.shownForTest = (o, line) -> { if(o==card) shown.add(line); };
		SEMenu menu = editor().menu;
		try{
			if(!startDebugging()) return;
			assertEquals("S", key(menu.stepItem), "in the debugger Step is Command-S");
			assertEquals("I", key(menu.stepIntoItem), "Step Into is Command-I");
			assertEquals("T", key(menu.traceIntoItem), "Trace Into is Command-T");
			assertEquals("G", key(menu.runItem), "Go is Command-G");
			assertEquals("A", key(menu.abortItem), "Abort is Command-A");
			assertEquals("none", key(menu.saveItem), "Save leaves Command-S to Step");
			assertEquals("none", key(menu.findNextItem), "Find Next leaves Command-G to Go");
			assertEquals("none", key(menu.replaceNextItem), "Replace Next leaves Command-T to Trace Into");
			assertEquals("none", key(menu.selectAllItem), "Select All leaves Command-A to Abort");
			command(KeyEvent.VK_S, 's');
			assertTrue(waitFor(() -> pausedAt(3), "Command-S: Step"), "Command-S steps to the next line");
			command(KeyEvent.VK_I, 'i');
			assertTrue(waitFor(() -> pausedAt(7), "Command-I: Step Into"), "Command-I steps into hzSub");
			command(KeyEvent.VK_G, 'g');
			waitIdle();
			assertEquals("4", run("global gA\nreturn gA"), "Command-G: Go runs the rest");
			assertTrue(!menu.debugging, "the keys are given back");
			assertEquals("S", key(menu.saveItem), "Save is Command-S again");
			assertEquals("7", key(menu.stepItem), "Step Command-7 again");

			// Trace: the called handler is not shown; Trace Into (Command-T) shows it
			if(!startDebugging()) return;
			EventQueue.invokeAndWait(() -> item("Debug", "Trace").doClick(0));
			waitIdle();
			assertEquals("4", run("global gA\nreturn gA"), "Trace runs the rest");
			assertTrue(shown.contains(3) && shown.contains(4), "Trace shows the handler's lines: "+shown);
			assertTrue(!shown.contains(7) && !shown.contains(8), "but not hzSub's: "+shown);
			if(!startDebugging()) return;
			command(KeyEvent.VK_T, 't');
			waitIdle();
			assertTrue(shown.contains(7) && shown.contains(8) && shown.contains(4), "Command-T: Trace Into shows hzSub's lines too: "+shown);

			// Command-A: Abort
			if(!startDebugging()) return;
			ScriptArea a = area();
			EventQueue.invokeAndWait(() -> a.setCaretPosition(0));
			command(KeyEvent.VK_A, 'a');
			waitIdle();
			assertTrue(TTalk.idle && !ScriptDebugger.paused, "Command-A: the script stopped");
			assertEquals(0, (int)onEdt(() -> a.getSelectionEnd()-a.getSelectionStart()), "and the text was not selected (Select All)");
			assertEquals("", run("global gA\nreturn gA"), "Command-A aborts before the line runs");
			assertTrue(!menu.debugging, "and the keys are given back");

			// HyperZebra's own keys work in the debugger too
			if(!startDebugging()) return;
			command(KeyEvent.VK_7, '7');
			assertTrue(waitFor(() -> pausedAt(3), "Command-7: Step"), "Command-7 steps");
			command(KeyEvent.VK_6, '6');
			waitIdle();
			assertEquals("4", run("global gA\nreturn gA"), "Command-6 goes");
		}finally{
			ScriptDebugger.shownForTest = null;
			card.clearCheckpoints();
			if(ScriptDebugger.paused){ ScriptDebugger.abort(); waitIdle(); }
		}
	}

	public static void main(String[] args) throws Exception {
		Path source = TestData.file("HyperTalk Probe.hzb").toPath();
		Path dir = Files.createTempDirectory("hzsekeys");
		Path main = dir.resolve("ScriptKeys.hzb");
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
			waitIdle();
			card = PCARD.pc.stack.curCard;
			openEditor();
			menuKeys();
			editorKeys();
			debuggerKeys();
		}catch(Throwable e){
			e.printStackTrace();
			failures++;
		}
		System.out.println(failures==0 ? "HcScriptEditorKeysTest: all passed" : "HcScriptEditorKeysTest: "+failures+" failure(s)");
		System.exit(failures==0 ? 0 : 1);
	}
}
