import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;

/**
 * The keys of the HyperCard User's Guide (1988), chapter 7, in HyperZebra's card window: the menu items' Command keys
 * (table 7-1), the browsing keys (7-3), the text keys (7-4), the Power Keys with Shift (7-5) and the other keys (7-7), with
 * the paint Option keys of chapter 6. A copy of the HyperTalk Probe stack opens in the card window (needs a screen); the keys
 * go to the card window's listener as the keyboard sends them while the window itself has the focus.
 */
public class HcShortcutKeysTest {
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
	static void waitIdle() throws Exception {
		long t0 = System.currentTimeMillis();
		for(int quiet=0; quiet<5 && System.currentTimeMillis()-t0<10000; ){
			Thread.sleep(5);
			javax.swing.SwingUtilities.invokeAndWait(() -> { });
			quiet = TTalk.idle && TTalk.messageList.isEmpty() ? quiet+1 : 0;
		}
	}
	static String card() throws Exception { waitIdle(); return PCARD.pc.stack.curCard==null ? "" : PCARD.pc.stack.curCard.name; }

	static final int COMMAND = GMenu.isMacOSX() ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;

	/** A key pressed and released at the card window, as its own listener hears it */
	static void press(int key, char ch, int modifiers) throws Exception {
		long now = System.currentTimeMillis();
		java.awt.EventQueue.invokeAndWait(() -> {
			GUI.gui.keyPressed(new KeyEvent(PCARD.pc, KeyEvent.KEY_PRESSED, now, modifiers, key, ch));
			GUI.gui.keyReleased(new KeyEvent(PCARD.pc, KeyEvent.KEY_RELEASED, now+20, modifiers, key, ch));
		});
		waitIdle();
		waitIdle();
	}
	static KeyEvent event(int key, char ch, int modifiers) {
		return new KeyEvent(PCARD.pc, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), modifiers, key, ch);
	}
	static boolean onEdt(java.util.function.BooleanSupplier s) throws Exception {
		boolean[] r = new boolean[1];
		java.awt.EventQueue.invokeAndWait(() -> r[0] = s.getAsBoolean());
		return r[0];
	}

	static JMenuItem item(javax.swing.JMenuBar bar, String menu, String item) {
		return GMenu.searchMenuItem(bar, PCARD.pc.intl.getText(menu), PCARD.pc.intl.getText(item));
	}
	static String key(JMenuItem mi) {
		if(mi==null) return "no item";
		KeyStroke k = mi.getAccelerator();
		if(k==null) return "none";
		return ((k.getModifiers()&InputEvent.SHIFT_DOWN_MASK)!=0 ? "Shift-" : "")+KeyEvent.getKeyText(k.getKeyCode());
	}

	// ------------------------------------------------------------------ table 7-1: the menu items' Command keys

	static void menuKeys() {
		javax.swing.JMenuBar browse = PCARD.pc.menu.mb, paint = PCARD.pc.paintMenu.mb;
		assertEquals("P", key(item(browse, "File", "Print Card")), "File > Print Card is Command-P");
		assertTrue(item(browse, "File", "Print Card").isEnabled(), "Print Card is on");
		assertEquals("T", key(item(browse, "Edit", "Text Style…")), "Edit > Text Style… is Command-T");
		assertEquals("T", key(item(paint, "Edit", "Text Style…")), "Text Style… with a paint tool too");
		assertEquals("R", key(item(browse, "Go", "Recent")), "Go > Recent is Command-R");
		assertEquals(KeyEvent.VK_SLASH, item(browse, "Go", "Help").getAccelerator().getKeyCode(), "Go > Help is Command-? (no Shift needed)");
		assertEquals("L", key(item(browse, "Go", "Next Window")), "Go > Next Window is Command-L");
		assertTrue(item(browse, "Go", "Next Window").isEnabled(), "and it is on");
		assertEquals("K", key(item(paint, "Paint", "Keep")), "Paint > Keep is Command-K");
		assertEquals("Shift-T", key(item(browse, "Tool", "Show ToolBar")), "Show ToolBar leaves Command-T to Text Style…");
		// in HyperCard's order: Text Style… right before Background
		javax.swing.JMenu edit = GMenu.searchMenu(browse, PCARD.pc.intl.getText("Edit"));
		int ts = -1, bg = -1;
		for(int i=0; i<edit.getItemCount(); i++){
			JMenuItem mi = edit.getItem(i);
			if(mi==null) continue;
			if(mi.getText().equals(PCARD.pc.intl.getText("Text Style…"))) ts = i;
			if(mi.getText().equals(PCARD.pc.intl.getText("Background"))) bg = i;
		}
		assertTrue(ts>=0 && bg==ts+1, "Text Style… comes right before Background: "+ts+" "+bg);
		// the keys no item holds are the root pane's too (a component of the window with the focus)
		javax.swing.InputMap map = PCARD.pc.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
		assertEquals("hz.hcKey.96", map.get(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_QUOTE, COMMAND)), "Command-` is bound");
		assertEquals("hz.hcKey.96", map.get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, COMMAND)), "Command-Esc is bound");
		assertEquals("hz.hcKey.61", map.get(KeyStroke.getKeyStroke(KeyEvent.VK_SEMICOLON, COMMAND)), "Command-; (JIS +) is bound");
		assertEquals("hz.hcKey.30", map.get(KeyStroke.getKeyStroke(KeyEvent.VK_UP, COMMAND)), "Command-Up is bound");
		assertEquals("hz.hcKey.28", map.get(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, COMMAND)), "Command-Left is bound");
	}

	// ------------------------------------------------------------------ table 7-3: browsing

	static void browsingKeys() throws Exception {
		run("choose browse tool\ngo first");
		String first = card(), last = run("return the short name of last card");
		run("go next");
		String second = card();
		assertTrue(!first.equals(second), "the stack has two cards or more");
		press(KeyEvent.VK_BACK_QUOTE, '`', COMMAND);
		assertEquals(first, card(), "Command-~ (Command-`) goes back");
		run("go next");
		press(KeyEvent.VK_BACK_QUOTE, '`', 0);
		assertEquals(first, card(), "Tilde goes back");
		run("go next");
		press(KeyEvent.VK_ESCAPE, (char)27, COMMAND);
		assertEquals(first, card(), "Command-Esc goes back");
		press(KeyEvent.VK_RIGHT, KeyEvent.CHAR_UNDEFINED, COMMAND);
		assertEquals(last, card(), "Command-Right: the last card");
		press(KeyEvent.VK_LEFT, KeyEvent.CHAR_UNDEFINED, COMMAND);
		assertEquals(first, card(), "Command-Left: the first card");
		press(KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED, COMMAND);
		run("go next");
		assertEquals(second, card(), "moved on after Command-Down");
		press(KeyEvent.VK_UP, KeyEvent.CHAR_UNDEFINED, COMMAND);
		assertEquals(first, card(), "Command-Down pushes the card, Command-Up pops it");
		// a key whose key code is no character (@ on a JIS keyboard) is the card's keyDown
		run("set the script of this card to \"on keyDown k\" & return & \"global gKey\" & return & \"put k into gKey\" & return & \"end keyDown\"");
		run("global gKey\nput empty into gKey");
		press(KeyEvent.VK_AT, '@', 0);
		assertEquals("@", run("global gKey\nreturn gKey"), "keyDown @ from a JIS keyboard's @ key");
		run("set the script of this card to empty");
		// Command-Delete: Delete Card
		run("doMenu \"New Card\"");
		waitIdle();
		int cards = PCARD.pc.stack.cardIdList.size();
		String added = card();
		press(KeyEvent.VK_BACK_SPACE, (char)8, COMMAND);
		assertEquals(cards-1, PCARD.pc.stack.cardIdList.size(), "Command-Delete deletes the card");
		assertTrue(!added.equals(card()) || PCARD.pc.stack.curCard.id!=0, "another card is shown");
		// the button tool with no button chosen: the general tools' keys
		run("go first");
		run("go next");
		run("choose button tool");
		waitIdle();
		java.awt.EventQueue.invokeAndWait(() -> { if(ButtonGUI.gui!=null) ButtonGUI.gui.tgtOBtn = null; });
		press(KeyEvent.VK_ESCAPE, (char)27, 0);
		assertEquals(first, card(), "Esc goes back with the button tool and no button chosen");
		press(KeyEvent.VK_RIGHT, KeyEvent.CHAR_UNDEFINED, COMMAND);
		assertEquals(last, card(), "Command-Right with the button tool");
		run("choose browse tool\ngo first");
		waitIdle();
	}

	// ------------------------------------------------------------------ a game reading the arrows and Esc

	/** While the game loop runs the card and its script reads the arrows and Esc as actions, Command-arrows and Command-Esc move
	 *  to no card either, as the keys alone (INPUT-TOUCH-PWA-SPEC-ja.md §3.7; Starwell's Command-Right went to its ending);
	 *  with the loop stopped they are HyperCard's again */
	static void gameKeys() throws Exception {
		run("choose browse tool\ngo first");
		int first = cardId(), last = Integer.parseInt(run("return the short id of last card"));
		run("doMenu \"New Card\""); // (after the first: neither the first card nor the last)
		int game = cardId();
		assertTrue(game!=first && game!=last, "a card between the first and the last: "+first+" "+game+" "+last);
		java.awt.EventQueue.invokeAndWait(() -> PCARD.pc.stack.curCard.setScript(String.join("\n", "on stepFrame",
			"  global gVec, gCancel", "  put actionVector(\"move\") into gVec", "  if actionPressed(\"cancel\") then put \"C\" after gCancel",
			"end stepFrame")));
		// (the game goes on with the window in the back: macOS may leave the test's window inactive, another program in front,
		// and pauseWhenInactive would stop the clock there, no stepFrame coming)
		run("set the pauseWhenInactive of this stack to false");
		run("set the stepRate of this card to 60");
		assertTrue(stepped(), "the game loop runs the card's stepFrame");
		assertEquals(game, cardIdNow(), "the game card");
		assertTrue(onEdt(() -> InputActions.gameKey(PCARD.pc.stack, PCARD.pc.stack.curCard, "right")), "the game reads the arrows");
		pressInGame(KeyEvent.VK_RIGHT, KeyEvent.CHAR_UNDEFINED, COMMAND);
		assertEquals(game, cardIdNow(), "Command-Right stays on the game card");
		pressInGame(KeyEvent.VK_LEFT, KeyEvent.CHAR_UNDEFINED, COMMAND);
		assertEquals(game, cardIdNow(), "Command-Left too");
		pressInGame(KeyEvent.VK_ESCAPE, (char)27, COMMAND);
		assertEquals(game, cardIdNow(), "Command-Esc does not go back from it (to the first card, where New Card came from)");
		assertTrue(onEdt(() -> PCARD.pc.getRootPane().getActionMap().get("hz.hcKey.29")!=null), "the root pane's Command-Right");
		java.awt.EventQueue.invokeAndWait(() -> HcKeys.commandKey("\u001d")); // (a component of the window with the focus)
		Thread.sleep(600);
		assertEquals(game, cardIdNow(), "nor the root pane's Command-Right");
		run("set the stepRate of this card to 0");
		Thread.sleep(200);
		press(KeyEvent.VK_RIGHT, KeyEvent.CHAR_UNDEFINED, COMMAND);
		assertEquals(last, cardId(), "the loop stopped: Command-Right goes to the last card again");
		run("go card id "+game);
		press(KeyEvent.VK_LEFT, KeyEvent.CHAR_UNDEFINED, COMMAND);
		assertEquals(first, cardId(), "and Command-Left to the first");
		run("go card id "+game);
		waitIdle();
		run("doMenu \"Delete Card\"");
		run("set the pauseWhenInactive of this stack to true");
		run("choose browse tool\ngo first");
		waitIdle();
	}
	/** Waits for the game loop's next stepFrame on the card (gameKeys' script puts the move vector into gVec) */
	static boolean stepped() throws Exception {
		run("global gVec\nput empty into gVec");
		long t0 = System.currentTimeMillis();
		while(System.currentTimeMillis()-t0<10000){
			if(!run("global gVec\nreturn gVec").isEmpty()) return true;
			Thread.sleep(20);
		}
		return false;
	}
	/** A key at the card window while the game loop runs: its stepFrames keep the scripts busy, so waitIdle would wait out its
	 *  10 s each time; HyperCard's action for a key (a go) comes well within the wait here */
	static void pressInGame(int key, char ch, int modifiers) throws Exception {
		long now = System.currentTimeMillis();
		java.awt.EventQueue.invokeAndWait(() -> {
			GUI.gui.keyPressed(new KeyEvent(PCARD.pc, KeyEvent.KEY_PRESSED, now, modifiers, key, ch));
			GUI.gui.keyReleased(new KeyEvent(PCARD.pc, KeyEvent.KEY_RELEASED, now+20, modifiers, key, ch));
		});
		Thread.sleep(600);
	}
	static int cardIdNow() { return PCARD.pc.stack.curCard==null ? -1 : PCARD.pc.stack.curCard.id; }
	static int cardId() throws Exception { waitIdle(); return PCARD.pc.stack.curCard==null ? -1 : PCARD.pc.stack.curCard.id; }

	// ------------------------------------------------------------------ table 7-4: the text keys

	static void textKeys() throws Exception {
		assertEquals(14, HcKeys.nextSize(12, 1), "12 up is 14");
		assertEquals(10, HcKeys.nextSize(12, -1), "12 down is 10");
		assertEquals(9, HcKeys.nextSize(10, -1), "10 down is 9");
		assertEquals(8, HcKeys.nextSize(9, -1), "9 down is 8");
		assertEquals(73, HcKeys.nextSize(72, 1), "72 up is 73");
		assertEquals(14, HcKeys.nextSize(13, 1), "13 up is 14");
		List<String> fonts = Arrays.asList("Courier", "Geneva", "Monaco", "Times");
		assertEquals("Monaco", HcKeys.nextFont(fonts, "Geneva", 1), "next font");
		assertEquals("Courier", HcKeys.nextFont(fonts, "Geneva", -1), "previous font");
		assertEquals("Courier", HcKeys.nextFont(fonts, "Times", 1), "round the end");
		assertEquals("Monaco", HcKeys.nextFont(fonts, "Helvetica", 1), "a font not listed: from its place");
		assertEquals("Geneva", HcKeys.nextFont(fonts, "Helvetica", -1), "and back");

		// the field tool's chosen field: the whole field
		run("go first\ndoMenu \"New Card\"");
		waitIdle();
		run("doMenu \"New Field\"");
		waitIdle();
		OField f = PCARD.pc.stack.curCard.fldList.get(PCARD.pc.stack.curCard.fldList.size()-1);
		run("put \"Hello World\" into cd fld id "+f.id+"\nset the textFont of cd fld id "+f.id+" to \"Geneva\"\nset the textSize of cd fld id "+f.id+" to 12");
		waitIdle();
		java.awt.EventQueue.invokeAndWait(() -> FieldGUI.gui.tgtOFld = f);
		assertTrue(AuthTool.tool instanceof FieldTool, "New Field leaves the field tool chosen");
		assertTrue(onEdt(() -> HcKeys.textKey(event(KeyEvent.VK_PERIOD, '.', COMMAND))), "Command-> is a text key with a field chosen");
		assertEquals(14, f.textSize, "Command-> makes the field's text larger");
		assertTrue(onEdt(() -> HcKeys.textKey(event(KeyEvent.VK_COMMA, ',', COMMAND))), "Command-<");
		assertEquals(12, f.textSize, "Command-< smaller");
		int height = f.textHeight;
		onEdt(() -> HcKeys.textKey(event(KeyEvent.VK_PERIOD, '.', COMMAND|InputEvent.ALT_DOWN_MASK)));
		assertEquals(height+1, f.textHeight, "Command-Option-> more line space");
		onEdt(() -> HcKeys.textKey(event(KeyEvent.VK_COMMA, ',', COMMAND|InputEvent.ALT_DOWN_MASK)));
		assertEquals(height, f.textHeight, "Command-Option-< less");
		String expected = HcKeys.nextFont(HcKeys.fonts(), "Geneva", 1);
		onEdt(() -> HcKeys.textKey(event(KeyEvent.VK_PERIOD, '>', COMMAND|InputEvent.SHIFT_DOWN_MASK)));
		assertEquals(expected, f.textFont, "Command-Shift-> the next font");
		onEdt(() -> HcKeys.textKey(event(KeyEvent.VK_COMMA, '<', COMMAND|InputEvent.SHIFT_DOWN_MASK)));
		assertEquals("Geneva", f.textFont, "Command-Shift-< the previous one");
		// a running script keeps Command-Period for its abort
		TTalk.idle = false;
		try{ assertTrue(!onEdt(() -> HcKeys.textKey(event(KeyEvent.VK_PERIOD, '.', COMMAND))), "Command-Period while a script runs is not a text key"); }
		finally{ TTalk.idle = true; }
		// nothing chosen: Command-Period stays the abort key
		java.awt.EventQueue.invokeAndWait(() -> FieldGUI.gui.tgtOFld = null);
		assertTrue(!onEdt(() -> HcKeys.textKey(event(KeyEvent.VK_PERIOD, '.', COMMAND))), "no field chosen: not a text key");

		// the selected characters of the field being typed into
		run("choose browse tool");
		waitIdle();
		HcKeys.Target t = new HcKeys.Target();
		t.field = f; t.area = f.fld; t.start = 0; t.end = 5;
		java.awt.EventQueue.invokeAndWait(() -> HcKeys.stepSize(t, 1));
		assertEquals(14, f.textStyleAt(0).size, "the selection grows");
		assertEquals(12, f.textStyleAt(7).size, "the rest stays");
		assertEquals(12, f.textSize, "the field keeps its own size");

		// the Paint text
		run("choose pencil tool");
		waitIdle();
		PCARD.pc.textSize = 12;
		assertTrue(onEdt(() -> HcKeys.textKey(event(KeyEvent.VK_PERIOD, '.', COMMAND))), "Command-> with a paint tool");
		assertEquals(14, PCARD.pc.textSize, "the Paint text's size");
		run("choose browse tool");
		waitIdle();
		run("doMenu \"Delete Card\"");
		waitIdle();
	}

	// ------------------------------------------------------------------ the paint keys (tables 7-5, 7-7, chapter 6)

	/** The card picture being painted is black there */
	static boolean black(int x, int y) throws Exception {
		boolean[] r = new boolean[1];
		java.awt.EventQueue.invokeAndWait(() -> {
			java.awt.image.BufferedImage img = PCARD.pc.getSurface();
			r[0] = img!=null && x<img.getWidth() && y<img.getHeight() && img.getRGB(x, y)==0xFF000000;
		});
		return r[0];
	}

	static void paintKeys() throws Exception {
		run("go first\ndoMenu \"New Card\"");
		waitIdle();
		run("choose pencil tool\ndrag from 100,100 to 150,100");
		waitIdle();
		assertTrue(black(125, 100), "something painted");
		String before = card();
		press(KeyEvent.VK_ESCAPE, (char)27, 0);
		assertTrue(!black(125, 100), "Esc undoes the painting");
		assertEquals(before, card(), "and does not go back");
		run("drag from 100,120 to 150,120");
		waitIdle();
		assertTrue(black(125, 120), "painted again");
		press(KeyEvent.VK_BACK_QUOTE, '`', 0);
		assertTrue(!black(125, 120), "Tilde undoes it too");
		assertEquals(before, card(), "still the same card");
		// Option-F: FatBits in and out
		press(KeyEvent.VK_F, 'ƒ', InputEvent.ALT_DOWN_MASK);
		assertTrue(PCARD.pc.bit>1, "Option-F: FatBits");
		press(KeyEvent.VK_F, 'ƒ', InputEvent.ALT_DOWN_MASK);
		assertTrue(PCARD.pc.bit<=1, "Option-F again: out of FatBits");
		// Option-1 to 8: the spacing of Draw Multiple
		press(KeyEvent.VK_3, '£', InputEvent.ALT_DOWN_MASK);
		assertEquals(3, PaintTool.multiSpace, "Option-3: the spacing 3");
		press(KeyEvent.VK_7, '¶', InputEvent.ALT_DOWN_MASK);
		assertEquals(7, PaintTool.multiSpace, "Option-7");
		// Tab: the Patterns
		assertTrue(onEdt(() -> GUI.tabShortcut(event(KeyEvent.VK_TAB, '\t', 0))), "Tab with a paint tool is the Patterns'");
		onEdt(() -> GUI.tabShortcut(event(KeyEvent.VK_TAB, '\t', 0)));
		// the Power Keys with Shift: { is [, ! is 1
		assertEquals('[', PaintTool.unshifted(KeyEvent.VK_OPEN_BRACKET, '{'), "Shift-[");
		assertEquals(']', PaintTool.unshifted(KeyEvent.VK_CLOSE_BRACKET, '}'), "Shift-]");
		assertEquals('1', PaintTool.unshifted(KeyEvent.VK_1, '!'), "Shift-1");
		run("choose browse tool");
		waitIdle();
		assertTrue(!onEdt(() -> GUI.tabShortcut(event(KeyEvent.VK_TAB, '\t', 0))), "Tab with the browse tool is the next field's");
		run("doMenu \"Delete Card\"");
		waitIdle();
	}

	// ------------------------------------------------------------------ a key with Shift and one without

	static void shiftedItems() throws Exception {
		run("hide tool window");
		waitIdle();
		GUI.key[11] = 2;
		try{ java.awt.EventQueue.invokeAndWait(() -> ProgramsUI.commandKeyShortcut("T")); }
		finally{ GUI.key[11] = 0; }
		waitIdle();
		assertTrue(PCARD.pc.toolbar.tb.isVisible(), "Command-Shift-T shows the tools (not Text Style…)");
		run("hide tool window");
		waitIdle();
		// Text Style… with nothing to change: no dialog, a beep
		java.awt.EventQueue.invokeAndWait(HcKeys::textStyle);
	}

	public static void main(String[] args) throws Exception {
		Path source = TestData.file("HyperTalk Probe.hzb").toPath();
		Path dir = Files.createTempDirectory("hzkeys");
		Path main = dir.resolve("Keys.hzb");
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
			menuKeys();
			browsingKeys();
			gameKeys();
			textKeys();
			paintKeys();
			shiftedItems();
		}catch(Throwable e){
			e.printStackTrace();
			failures++;
		}
		System.out.println(failures==0 ? "HcShortcutKeysTest: all passed" : "HcShortcutKeysTest: "+failures+" failure(s)");
		System.exit(failures==0 ? 0 : 1);
	}
}
