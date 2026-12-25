import java.io.File;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

/**
 * カード移動・別スタックへの go / go home / push / pop / lock messages / find / select の回帰テスト。
 * テスト用スタックを一時フォルダへ2つ(Main/Other)コピーしてPCARD.mainで開き、
 * スクリプトを直接実行して確認する(画面が必要)。
 */
public class NavigationTest {
	static int failures = 0;

	static void assertEquals(String expected, String actual, String name) {
		if(!expected.equals(actual)){
			failures++;
			System.out.println("FAIL: "+name+": expected ["+expected+"] got ["+actual+"]");
		}
	}
	static void assertTrue(boolean cond, String name) {
		if(!cond){ failures++; System.out.println("FAIL: "+name); }
	}

	static MemoryData memory() {
		MemoryData m = new MemoryData();
		m.treeset = new TreeSet<String>(); m.nameList = new ArrayList<String>(); m.valueList = new ArrayList<String>();
		return m;
	}

	/** The interpreter the test's scripts run in. The script thread's own (TTalk.talk) keeps the message path's state
	 *  (messageSendCard) for the message it handles: a message handled there while a script ran here - the closeField that
	 *  select empty queues, an idle (Pidle sends them while the card window is active) - put back the card it had saved over
	 *  the one the script's message was sent on, and a keyDown passed to the stack went on to the current card's handler
	 *  again ("abcabc", arrowKey "ArightAright"). Scripts of the application itself all run on the script thread */
	static final TTalk testTalk = new TTalk();

	static String run(String script) throws Exception {
		//"the result" is one for all handlers (TTalk.lastResult): an idle or any other message the script thread takes while this
		//thread runs the script overwrites it ("go first marked card" read an empty result about one run in ten). A script
		//that reads it runs as a handler on the script thread, as in HyperZebra itself: such messages wait until it ends.
		//(keep: an error that ended the handlers before must not throw it away with the other pending messages)
		if(script.toLowerCase(java.util.Locale.ROOT).contains("the result") && Thread.currentThread()!=TTalk.talk){
			String[] out = new String[1];
			Exception[] failed = new Exception[1];
			java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
			TTalk.runOnScriptThread(() -> {
				try{ out[0] = runHere(script); }
				catch(Exception e){ failed[0] = e; }
				finally{ done.countDown(); }
			}, true);
			if(!done.await(30, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("the script thread did not run the script: "+script);
			if(failed[0]!=null) throw failed[0];
			return out[0];
		}
		return runHere(script);
	}

	private static String runHere(String script) throws Exception {
		TTalk.stop = false;
		OCard card = PCARD.pc.stack.curCard;
		Method ex = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class,
			MemoryData.class, String[].class, int.class);
		ex.setAccessible(true);
		try{
			if(System.getProperty("nav.debug")!=null){ OField lf=null; for(OField f: card.fldList) if(f.name.equals("Log")) lf=f; System.err.println("[nav] Log="+(lf==null?"-":Integer.toString(lf.getText().length()))+" card="+card.name+" :: "+script.replace('\n','|').substring(0,Math.min(60,script.length()))); }
			Object r = ex.invoke(testTalk, card, card, "test", script, memory(), new String[0], 1);
			Field f = r.getClass().getDeclaredField("theResult"); f.setAccessible(true);
			return (String)f.get(r);
		}catch(InvocationTargetException e){
			return "ERROR: "+e.getCause().getMessage();
		}
	}

	static byte[] bytes(int... words) {
		byte[] b = new byte[words.length*2];
		for(int i=0; i<words.length; i++){ b[i*2] = (byte)(words[i]>>8); b[i*2+1] = (byte)words[i]; }
		return b;
	}

	static void waitIdle() throws Exception {
		long t0 = System.currentTimeMillis();
		for(int quiet=0; quiet<5 && System.currentTimeMillis()-t0<10000; ){ //the event queue can start a script, the script can queue events
			Thread.sleep(5);
			javax.swing.SwingUtilities.invokeAndWait(() -> { });
			quiet = TTalk.idle && TTalk.messageList.isEmpty() ? quiet+1 : 0;
		}
	}

	//組み込みメニュー動作(go)はスクリプトスレッドのキューで実行されるので、カードが変わるまで待つ
	static String waitForCard(String name) throws Exception {
		long t0 = System.currentTimeMillis();
		while(System.currentTimeMillis()-t0<8000){
			OCard cd = PCARD.pc.stack.curCard;
			if(cd!=null && name.equals(cd.name) && TTalk.messageList.isEmpty()) break;
			Thread.sleep(100);
		}
		waitIdle();
		return PCARD.pc.stack.curCard==null ? "" : PCARD.pc.stack.curCard.name;
	}

	//フィールドの見えている枠の左上起点(論理座標)でクリックする。スクロールフィールドでは
	//MyTextAreaがビューポートのviewなので、view座標に直してから配る
	static void clickField(OField f, int vx, int vy) throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			int scale = (int)PCARD.scale();
			java.awt.Point viewPos = f.scrollPane!=null ? f.scrollPane.getViewport().getViewPosition() : new java.awt.Point(0,0);
			int x = vx*scale + viewPos.x, y = vy*scale + viewPos.y;
			long t = System.currentTimeMillis();
			java.awt.event.MouseEvent p = new java.awt.event.MouseEvent(f.fld, java.awt.event.MouseEvent.MOUSE_PRESSED, t, 0, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1);
			java.awt.event.MouseEvent r = new java.awt.event.MouseEvent(f.fld, java.awt.event.MouseEvent.MOUSE_RELEASED, t, 0, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1);
			java.awt.event.MouseEvent c = new java.awt.event.MouseEvent(f.fld, java.awt.event.MouseEvent.MOUSE_CLICKED, t, 0, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1);
			for(java.awt.event.MouseListener l : f.fld.getMouseListeners()) l.mousePressed(p);
			for(java.awt.event.MouseListener l : f.fld.getMouseListeners()) l.mouseReleased(r);
			for(java.awt.event.MouseListener l : f.fld.getMouseListeners()) l.mouseClicked(c);
		});
		waitIdle();
	}

	//ハンドラの実行中(TTalk.idle=false)のクリック。release=false なら押したまま(busyRelease で離す)
	static void busyClick(OField f, int vx, int vy, boolean release) throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			int scale = (int)PCARD.scale();
			long t = System.currentTimeMillis();
			java.awt.event.MouseEvent p = new java.awt.event.MouseEvent(f.fld, java.awt.event.MouseEvent.MOUSE_PRESSED, t, 0, vx*scale, vy*scale, 1, false, java.awt.event.MouseEvent.BUTTON1);
			GUI.mousePresses++; GUI.mouseDown = true; if(!TTalk.idle) GUI.handlerPress = GUI.mousePresses; //Toolkit の全体リスナー(GUI.installGlobalMouseWatcher)の分
			for(java.awt.event.MouseListener l : f.fld.getMouseListeners()) l.mousePressed(p);
		});
		if(release) busyRelease(f, vx, vy);
	}
	static void busyRelease(OField f, int vx, int vy) throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			int scale = (int)PCARD.scale();
			long t = System.currentTimeMillis();
			java.awt.event.MouseEvent r = new java.awt.event.MouseEvent(f.fld, java.awt.event.MouseEvent.MOUSE_RELEASED, t, 0, vx*scale, vy*scale, 1, false, java.awt.event.MouseEvent.BUTTON1);
			java.awt.event.MouseEvent c = new java.awt.event.MouseEvent(f.fld, java.awt.event.MouseEvent.MOUSE_CLICKED, t, 0, vx*scale, vy*scale, 1, false, java.awt.event.MouseEvent.BUTTON1);
			GUI.mouseDown = false;
			for(java.awt.event.MouseListener l : f.fld.getMouseListeners()) l.mouseReleased(r);
			for(java.awt.event.MouseListener l : f.fld.getMouseListeners()) l.mouseClicked(c);
		});
	}

	static String global(String name) {
		int i = TTalk.globalData.nameList.indexOf(name.toLowerCase());
		return i<0 ? "" : TTalk.globalData.valueList.get(i);
	}

	static void copyDir(Path from, Path to) throws Exception {
		Files.walk(from).forEach(p -> {
			try{
				Path q = to.resolve(from.relativize(p).toString());
				if(Files.isDirectory(p)) Files.createDirectories(q);
				else Files.copy(p, q, StandardCopyOption.REPLACE_EXISTING);
			}catch(Exception e){ throw new RuntimeException(e); }
		});
	}

	/** A stack that can't be modified (cantModify) has no New Card, Delete Card, Cut Card, Paste Card or New Background, as
	 *  HyperCard 2.4 and J-2.3 in the VM (Dec 12 2026, userModify true or false): a script's doMenu stops with "Can't modify
	 *  this stack.", New Background does nothing and the handler goes on, Copy Card is allowed; the menu bar on show has the
	 *  items off (⌘N does nothing); unlocked, New Card works again. */
	static void testLockedStackCardCommands() throws Exception {
		run("go first\nchoose browse tool");
		waitIdle();
		String cards = run("return the number of cards"), bgs = run("return the number of bkgnds");
		String refused = "ERROR: "+International.t("Can't modify this stack.");
		run("set the cantModify of this stack to true");
		waitIdle();
		javax.swing.SwingUtilities.invokeAndWait(() -> {});
		try{
			for(String item : new String[]{"New Card", "Delete Card", "Cut Card", "Paste Card"})
				assertEquals(refused, run("doMenu \""+item+"\"\nreturn \"went on\""), "locked: doMenu \""+item+"\" stops with HyperCard's error");
			assertEquals(refused, run("set the userModify to true\ndoMenu \"New Card\"\nreturn \"went on\""), "locked: also with the userModify true");
			waitIdle();
			assertEquals(cards, run("return the number of cards"), "locked: no card was added or removed");
			assertEquals("went on|"+bgs+"|"+cards, run("doMenu \"New Background\"\nreturn \"went on|\" & the number of bkgnds & \"|\" & the number of cards"),
				"locked: New Background does nothing and the handler goes on");
			assertEquals("went on", run("doMenu \"Copy Card\"\nreturn \"went on\""), "locked: Copy Card is allowed");
			javax.swing.JMenuItem[] items = new javax.swing.JMenuItem[3];
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				GMenu.updateAuthoringMenus();
				javax.swing.JMenuBar bar = PCARD.pc.getJMenuBar();
				items[0] = GMenu.searchMenuItem(bar, "Edit", "New Card");
				items[1] = GMenu.searchMenuItem(bar, "Edit", "Delete Card");
				items[2] = GMenu.searchMenuItem(bar, "Objects", "New Background");
			});
			for(javax.swing.JMenuItem it : items) assertTrue(it!=null && !it.isEnabled(), "locked: the menu item is off: "+(it==null ? null : it.getText()));
		}finally{
			run("set the cantModify of this stack to false\nset the userModify to false");
			waitIdle();
		}
		javax.swing.SwingUtilities.invokeAndWait(() -> {});
		javax.swing.JMenuItem newCard = GMenu.searchMenuItem(PCARD.pc.getJMenuBar(), "Edit", "New Card");
		assertTrue(newCard!=null && newCard.isEnabled(), "unlocked: New Card is on again");
		run("go first\ndoMenu \"New Card\"");
		String more = Integer.toString(Integer.parseInt(cards)+1);
		for(int i=0; i<50 && !more.equals(run("return the number of cards")); i++) Thread.sleep(100);
		assertEquals(more, run("return the number of cards"), "unlocked: New Card adds a card");
		run("doMenu \"Delete Card\"");
		for(int i=0; i<50 && !cards.equals(run("return the number of cards")); i++) Thread.sleep(100);
		waitIdle();
		assertEquals(cards, run("return the number of cards"), "the test's card is gone");
	}

	/** A HyperCard stack that can't be modified: what a script changes on a card (put into a field, the card's name, New
	 *  Button, a hilite) is discarded when the card is left, as HyperCard 2.4 and J-2.3 do (VM, Dec 12 2026, userModify false);
	 *  a stack a script unlocked before leaving keeps it, and so does a HyperZebra stack (cantModify only keeps it unwritten). */
	static void testLockedStackRevert() throws Exception {
		run("go first\nchoose browse tool\ndoMenu \"New Card\"");
		waitIdle();
		run("set the name of this card to \"LockedVisit\"\ncreate field\nset the name of last cd fld to \"LV\"\n"+
			"create button\nset the name of last cd btn to \"LVB\"\nchoose browse tool\nput \"orig\" into cd fld \"LV\"");
		waitIdle();
		String id = run("return the short id of this card");
		String shown = "return cd fld \"LV\" & \"|\" & the short name of this card & \"|\" & the number of cd btns & \"|\" & the hilite of cd btn \"LVB\"";
		String before = run(shown);
		String compat = PCARD.pc.stack.compatText;
		PCARD.pc.stack.compatText = "hc2";
		try{
			run("set the cantModify of this stack to true");
			run("put \"changed\" into cd fld \"LV\"\nset the hilite of cd btn \"LVB\" to true\nset the name of this card to \"Renamed\"\ndoMenu \"New Button\"\nchoose browse tool");
			waitIdle();
			assertEquals("changed|Renamed|"+(Integer.parseInt(before.split("\\|")[2])+1)+"|true", run(shown), "locked: the changes are made");
			run("go first\ngo cd id "+id);
			waitIdle();
			assertEquals(before, run(shown), "locked HyperCard stack: the card is as it was when it opened again");
			run("put \"kept\" into cd fld \"LV\"\nset the cantModify of this stack to false\ngo first\ngo cd id "+id);
			waitIdle();
			assertEquals("kept", run("return cd fld \"LV\""), "unlocked before leaving: the change stays");
			PCARD.pc.stack.compatText = "hz1";
			run("set the cantModify of this stack to true\nput \"hz\" into cd fld \"LV\"\ngo first\ngo cd id "+id);
			waitIdle();
			assertEquals("hz", run("return cd fld \"LV\""), "a locked HyperZebra stack keeps the change while open");
		}finally{
			PCARD.pc.stack.compatText = compat;
			run("set the cantModify of this stack to false");
			waitIdle();
		}
		run("go cd id "+id+"\ndoMenu \"Delete Card\"");
		waitIdle();
	}

	/** The textStyle, textSize and textFont of a field chunk whose runs differ: "mixed" in a HyperZebra stack, the first
	 *  character's in a HyperCard stack (HC J-2.3, probe A Chunk Mixed Props: plain, 14, Geneva - never "mixed"). */
	static void testMixedChunkStyle() throws Exception {
		run("go first\nchoose browse tool\ndoMenu \"New Card\"");
		waitIdle();
		run("create field\nset the name of last cd fld to \"MX\"\nchoose browse tool\nput \"abc def\" into cd fld \"MX\"\n"+
			"set the textStyle of char 5 to 7 of cd fld \"MX\" to italic\nset the textSize of char 1 to 3 of cd fld \"MX\" to 14");
		waitIdle();
		String id = run("return the short id of this card");
		String ask = "return the textStyle of char 1 to 7 of cd fld \"MX\" & \"|\" & the textSize of char 3 to 5 of cd fld \"MX\" & \"|\" & the textStyle of char 6 to 7 of cd fld \"MX\"";
		assertEquals("mixed|mixed|italic", run(ask), "a HyperZebra stack: mixed");
		String compat = PCARD.pc.stack.compatText;
		PCARD.pc.stack.compatText = "hc2";
		try{ assertEquals("plain|14|italic", run(ask), "a HyperCard stack: the first character's"); }
		finally{ PCARD.pc.stack.compatText = compat; }
		run("go cd id "+id+"\ndoMenu \"Delete Card\"");
		waitIdle();
	}

	/** A command a bkgnd handler sends starts at the bkgnd (me), not at the target: a handler only the card script has is not
	 *  found, whether the bkgnd handler was reached from the card's script or from a card button (HC J-2.3, probe group
	 *  F Err Bg Calls Card: “probeCardOnlyX”がわかりません。 at the first call; うにょ！2's makaesi calls jitori). */
	static void testBgHandlerPath() throws Exception {
		run("go first\nchoose browse tool\ndoMenu \"New Card\"");
		waitIdle();
		String id = run("return the short id of this card");
		OBackground bg = PCARD.pc.stack.curCard.bg;
		String bgScript = bg.scriptList==null ? "" : String.join("\n", bg.scriptList);
		try{
			bg.setScript("on nvBgCallsCard\n  global gNv\n  put \"bg\" into gNv\n  nvCardOnly\nend nvBgCallsCard\n"+bgScript);
			run("set the script of this card to \"on nvCardOnly\" & return & \"global gNv\" & return & \"put \" & quote & \"card\" & quote & \" into gNv\" & return & \"end nvCardOnly\" & return & "+
				"\"on nvCardCallsBg\" & return & \"nvBgCallsCard\" & return & \"end nvCardCallsBg\"\n"+
				"create button\nset the name of last cd btn to \"NV\"\nset the script of cd btn \"NV\" to \"on nvBtn\" & return & \"nvBgCallsCard\" & return & \"end nvBtn\"\nchoose browse tool");
			waitIdle();
			run("global gNv\nput empty into gNv\nnvCardCallsBg");
			waitIdle();
			assertEquals("bg", run("global gNv\nreturn gNv"), "card handler -> bg handler -> a handler only the card has: not found");
			run("global gNv\nput empty into gNv\nsend \"nvBtn\" to cd btn \"NV\"");
			waitIdle();
			assertEquals("bg", run("global gNv\nreturn gNv"), "card button -> bg handler -> a handler only the card has: not found");
			run("global gNv\nput empty into gNv\nnvCardOnly");
			assertEquals("card", run("global gNv\nreturn gNv"), "the card's handler itself is there");
		}finally{
			bg.setScript(bgScript);
		}
		run("go cd id "+id+"\ndoMenu \"Delete Card\"");
		waitIdle();
	}

	/** What running every card of HyperPiece++ next to HyperCard J-2.3 in the 68K VM turned up (Nov 2026). */
	/** HyperPiece++'s analog clock, all in an idle handler: lock screen, choose brush tool, if there is a card pict then
	 *  type "SX" with commandKey, drag the hands, choose browse tool. Measured on HC J-2.3 in the VM. */
	static void testPaintMenuSelect() throws Exception {
		run("go first\nchoose browse tool\ndoMenu \"New Card\"");
		waitIdle();
		// there is a card pict: a picture that is hidden counts, one erased or cut away does not; no "of"
		assertEquals("false|true|true", run("return (there is a card pict) & \"|\" & (there is no cd picture) & \"|\" & (there is not a card pict)"), "a new card has no picture");
		run("choose brush tool\nset the brush to 8\nset the pattern to 12\ndrag from 100,100 to 150,100\nchoose pencil tool\ndrag from 200,200 to 250,200\nchoose browse tool");
		assertEquals("true|false", run("return (there is a card pict) & \"|\" & (there is no card pict)"), "after drawing");
		assertEquals("true", run("hide card picture\nget there is a card pict\nshow card picture\nreturn it"), "a hidden picture is there");
		// Select with nothing selected: the lasso goes round all of the picture; the tool comes back when the selection ends
		assertEquals("lasso tool", run("choose brush tool\ntype \"S\" with commandKey\nreturn the tool"), "command-S chooses the lasso");
		assertTrue(PaintTool.floating()!=null && PaintTool.floating().contains(120, 100) && PaintTool.floating().contains(220, 200), "both shapes are in it");
		assertTrue(!PaintTool.floating().contains(5, 5), "the white round them is not");
		assertEquals("brush tool|true", run("click at 300,20\nreturn the tool & \"|\" & (there is a card pict)"), "a click off it");
		assertEquals("brush tool|false", run("type \"SX\" with commandKey\nreturn the tool & \"|\" & (there is a card pict)"), "Select, then Cut Picture clears the picture and the brush comes back");
		assertEquals("select tool", run("choose pencil tool\ndoMenu \"Select\"\nreturn the tool"), "nothing to close in on");
		assertEquals("select tool|pencil tool", run("choose pencil tool\ndrag from 100,100 to 150,100\ntype \"A\" with commandKey\nget the tool\ntype \"X\" with commandKey\nreturn it & \"|\" & the tool"), "Select All");
		// HC J-2.3 (probe A Six Paint Diag Dec 14 2026): with a paint tool the Edit menu has Cut, Copy and Clear while nothing is
		// selected, Cut Picture, Copy Picture and Clear Picture while a selection is up; a script's drag from the corner of the
		// square Select took moves it (no transform handles), the next one off it ends the selection and draws nothing
		String items = "put empty into r\nrepeat with i = 1 to 4\nif there is a menuItem (item i of \"Cut Picture,Copy Picture,Copy,Clear\") in menu \"Edit\" "
			+"then put 1 after r\nelse put 0 after r\nend repeat\n";
		String band = run("choose rectangle tool\n"+items+"put r into s\ndrag from 100,100 to 130,130\ndoMenu \"Select\"\n"+items+"put \"|\" & r after s\n"
			+"drag from 100,100 to 160,160\nput \"|\" & the tool after s\ndoMenu \"Select\"\ndrag from 100,100 to 190,190\nreturn s & \"|\" & the tool");
		java.awt.image.BufferedImage drawn = PCARD.pc.getSurface();
		assertEquals("0011|1100|lasso tool|rectangle tool|moved", band+"|"+(drawn!=null && (drawn.getRGB(160,160)>>>24)!=0 && (drawn.getRGB(100,100)>>>24)==0 ? "moved" : "not moved"),
			"the paint Edit items and a script's drag of the selection");
		run("choose pencil tool\ntype \"A\" with commandKey\ntype \"X\" with commandKey");
		run("choose pencil tool\ndoMenu \"Select\", \""+PCARD.pc.intl.getText("Tool")+"\"");
		waitIdle();
		assertEquals("select tool", run("return the tool"), "the Tools menu's Select is the tool");
		run("choose browse tool");
		waitIdle();
		// choose tool under a lock: the screen kept is the card as it was, with its parts, not the paint view. The script thread
		// is held meanwhile, as for go inside lock screen above: its return to idle unlocks the screen, and a message it ran
		// after the last run() ending between the lock and the tool's change failed the check now and then
		{
			java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1), release = new java.util.concurrent.CountDownLatch(1);
			TTalk.runOnScriptThread(() -> { holding.countDown(); try{ release.await(); }catch(InterruptedException e){ Thread.currentThread().interrupt(); } });
			if(!holding.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("the script thread does not run queued actions");
			try{
				VEffect.lockLazily();
				TBButtonListener.ChangeTool("Brush", null);
				assertTrue(VEffect.oldoff!=null, "the locked screen is taken before the paint view comes");
				TBButtonListener.ChangeTool("Browse", null);
				VEffect.visualEffect(0, 0, 3);
			}finally{ release.countDown(); }
		}
		// the screen unlocks at the end of an idle handler, also with the next idle queued already
		run("set the script of this card to \"on idle\" & return & \"global gLocks\" & return & \"put the lockScreen & space after gLocks\" & return & \"lock screen\" & return & \"end idle\"");
		TTalk.idleMessagesSuppressed = false;
		TTalk.CallMessage("wait 20 ticks", "", PCARD.pc.stack.curCard, false, true);
		Thread.sleep(50);
		OCard card = PCARD.pc.stack.curCard;
		TTalk.CallMessage("idle", "", card, true, false);
		TTalk.CallMessage("idle", "", card, true, false);
		waitIdle();
		assertEquals("false false", run("global gLocks\nreturn word 1 to 2 of gLocks"), "each idle starts unlocked");
		run("set the script of this card to empty\ndoMenu \"Delete Card\"");
		waitIdle();
	}

	// Where a button's 32x32 icon goes, measured on HyperCard J-2.3 in the VM (a stack of every style at sizes 23..55): half
	// the difference rounded down on the whole rectangle, the shadow style too; a shown name lifts the icon 6 pixels. The
	// desktop's shadow buttons centred it inside their shadow border (a pixel up and left: Living Labyrinth's editor blocks)
	static void testIconPlacement() throws Exception {
		run("go first\nchoose browse tool\ndoMenu \"New Card\"");
		waitIdle();
		run("doMenu \"New Button\"");
		waitIdle();
		run("choose browse tool");
		waitIdle();
		OButton b = PCARD.pc.stack.curCard.btnList.get(PCARD.pc.stack.curCard.btnList.size()-1);
		String ref = "cd btn id "+b.id;
		// {style, width, height, showName, expected x, expected y}
		String[] styles = {"", "transparent", "opaque", "rectangle", "shadow"};
		int[][] cases = {{4, 23, 23, 0, -5, -5}, {4, 33, 33, 0, 0, 0}, {4, 47, 29, 0, 7, -2}, {4, 40, 40, 1, 4, -2}, {4, 31, 31, 1, -1, -7},
			{1, 23, 23, 0, -5, -5}, {3, 31, 31, 1, -1, -7}, {2, 40, 40, 1, 4, -2}};
		for(int[] c : cases){
			run("set the style of "+ref+" to "+styles[c[0]]+"\nset the rect of "+ref+" to 100,100,"+(100+c[1])+","+(100+c[2])+"\n"
				+"set the icon of "+ref+" to "+ProbeIconId+"\nset the showName of "+ref+" to "+(c[3]==1)+"\nset the name of "+ref+" to \"Ab\"");
			waitIdle();
			assertEquals(styles[c[0]], run("return the style of "+ref), "the style set");
			// the card's views made again from the buttons, as a stack opens (a showName set to true on a button already shown
			// did not bring its name back: a separate matter)
			run("go prev"); waitIdle(); run("go next"); waitIdle();
			java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(c[1], c[2], java.awt.image.BufferedImage.TYPE_INT_ARGB);
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				java.awt.Graphics2D g = img.createGraphics();
				g.setColor(java.awt.Color.WHITE); g.fillRect(0, 0, c[1], c[2]);
				b.btn.paint(g);
				g.dispose();
			});
			int wrong = 0;
			for(int y=3; y<c[2]-4; y++) for(int x=3; x<c[1]-4; x++){
				if(c[3]==1 && (y>=c[5]+32 || y>=c[2]-14)) continue; // (the name under the icon, or at the bottom of a button smaller than it)
				int ix = x-c[4], iy = y-c[5];
				boolean want = ix>=0 && iy>=0 && ix<32 && iy<32 && probeIconPixel(ix, iy);
				int p = img.getRGB(x, y);
				boolean black = (p>>>24)>=0x80 && ((p>>16&255)+(p>>8&255)+(p&255))<384;
				if(want!=black) wrong++;
			}
			assertEquals("0", String.valueOf(wrong), styles[c[0]]+" "+c[1]+"x"+c[2]+(c[3]==1 ? " named" : "")+": the icon at "+c[4]+","+c[5]);
		}
		run("doMenu \"Delete Card\"");
		waitIdle();
	}
	static final int ProbeIconId = 30001;
	/** The Probe stack's ICON 30001 (ProbeStackBuilder): a ring with a stroke through it */
	static boolean probeIconPixel(int px, int py){
		double d = Math.hypot(px-15.5, py-15.5);
		return (d>=9 && d<=14) || (Math.abs(px-py)<2 && d<9);
	}

	// HyperPiece 2's clock (card 時計) measured on HyperCard J-2.3 in the VM: brush tool, Revert, the hands dragged, browse tool;
	// a minute later brush tool and Revert again
	static void testClockRevertAndBrushDrag() throws Exception {
		run("go first\nchoose browse tool\ndoMenu \"New Card\"");
		waitIdle();
		// the clock's face: on disk once the card has been left
		run("choose brush tool\nset the brush to 32\nset the pattern to 12\nclick at 20,20\nchoose browse tool\ngo prev\ngo next");
		waitIdle();
		assertTrue(cardPixelBlack(20, 20), "the dot is on the picture");
		// Revert goes back to the picture on disk: choosing the browse tool on the card does not make the hands part of it
		run("choose brush tool\ndoMenu \"Revert\"\nset the brush to 32\ndrag from 90,100 to 130,104\nchoose browse tool");
		assertTrue(cardPixelBlack(110, 102), "the hand is drawn");
		run("choose brush tool\ndoMenu \"Revert\"\nchoose browse tool");
		assertTrue(!cardPixelBlack(110, 102) && cardPixelBlack(20, 20), "Revert after the browse tool: the hand is gone, the face stays");
		// a drag is one brush stroke, the shape at every pixel of the line: a 16.16 slope cut towards zero plus a half
		run("choose brush tool\nset the brush to 32\ndrag from 90,100 to 130,104\nset the brush to 4\ndrag from 200,30 to 212,50\nchoose browse tool");
		assertTrue(!cardPixelBlack(94, 101), "at a half the line stays on the start's row (4/40 at step 5)");
		assertTrue(cardPixelBlack(200, 35), "no stop on the way rounds the stairs on its own (12x20 with the 4x4 brush)");
		assertEquals("0", String.valueOf(BrushTool.lineStep(4, 5, 40)), "lineStep 4/40 * 5");
		assertEquals("3", String.valueOf(BrushTool.lineStep(12, 5, 20)), "lineStep 12/20 * 5");
		assertEquals("0", String.valueOf(BrushTool.lineStep(-4, 5, 40)), "lineStep -4/40 * 5");
		// Revert after the card was left and opened again: back to what was on disk then
		run("go prev\ngo next\nchoose brush tool\ndoMenu \"Revert\"\nchoose browse tool");
		assertTrue(cardPixelBlack(94, 100), "the strokes saved on leaving stay");
		// an icon taller than its button by an odd number starts the extra pixel above (the second hand: 32 in 31)
		assertEquals("-1", String.valueOf(MyButton.iconOffset(31, 32, 31)), "icon 32 in 31");
		assertEquals("-2", String.valueOf(MyButton.iconOffset(62, 64, 31)), "zoomed twice");
		assertEquals("-1", String.valueOf(MyButton.iconOffset(30, 32, 30)), "even difference");
		run("doMenu \"Delete Card\"");
		waitIdle();
	}
	static boolean cardPixelBlack(int x, int y){
		java.awt.image.BufferedImage p = PCARD.pc.stack.curCard.pict;
		if(p==null) return false;
		int c = p.getRGB(x, y);
		return (c>>>24)>=0x80 && (c&0xFFFFFF)==0;
	}

	static void testHyperPiecePlusCards() throws Exception {
		run("go first\nchoose browse tool");
		waitIdle();
		// the ordinals are numbers a script can write: -1 all of it, -2 the last, -3 the middle, -4 any, below that nothing
		assertEquals("abc", run("return char -1 of \"abc\""), "char -1 is the whole text");
		assertEquals("c", run("return char -2 of \"abc\""), "char -2 is the last char");
		assertEquals("b", run("return char -3 of \"abc\""), "char -3 is the middle char");
		assertEquals("", run("return char -5 of \"abc\""), "char -5 is none");
		assertEquals("three", run("return word -2 of \"one two three\""), "word -2 is the last word");
		assertEquals("b", run("return item -3 of \"a,b\""), "item -3 of two items is the second, as middle");
		assertEquals("c", run("return line -2 of (\"a\" & return & \"b\" & return & \"c\")"), "line -2 is the last line");
		assertEquals("", run("return char -2 to 2 of \"abc\""), "no range from an ordinal");
		assertEquals("abX", run("put \"abc\" into v\nput \"X\" into char -2 of v\nreturn v"), "put into char -2");
		assertEquals("X", run("put \"abc\" into v\nput \"X\" into char -1 of v\nreturn v"), "put into char -1 replaces it all");
		assertEquals("aXbc", run("put \"abc\" into v\nput \"X\" before char -3 of v\nreturn v"), "put before the middle");
		assertEquals("ab", run("put \"abc\" into v\ndelete char -2 of v\nreturn v"), "delete the last char");
		assertEquals("Xabc", run("put \"abc\" into v\nput \"X\" into char -5 of v\nreturn v"), "as char 0: at the start");
		run("put \"hello\" into cd fld \"Scratch\"");
		assertEquals("char 5 to 5 of card field 2", run("select char -2 of cd fld \"Scratch\"\nreturn the selectedChunk"), "select char -2");
		assertEquals("char 1 to 5 of card field 2", run("select char -1 of cd fld \"Scratch\"\nreturn the selectedChunk"), "select char -1");
		assertEquals("char 3 to 3 of card field 2", run("select char -3 of cd fld \"Scratch\"\nreturn the selectedChunk"), "select char -3");
		assertEquals("char 1 to 0 of card field 2", run("select char -6 of cd fld \"Scratch\"\nreturn the selectedChunk"), "select char -6 as char 0");
		run("select empty\nput empty into cd fld \"Scratch\"");
		String cards = run("return the number of cards");
		assertEquals(cards, run("return the number of card -2"), "card -2 is the last card");
		assertEquals(cards, run("put the number of this card into n\ngo card -2\nget the number of this card\ngo card n\nreturn it"), "go card -2");
		assertTrue(run("return the number of card -1").startsWith("ERROR"), "card -1 is no card");
		assertEquals(run("return the short id of last cd fld"), run("return the short id of cd fld -2"), "cd fld -2 is the last field");
		// the message box holds one line, a put leaves it for type to replace; the letters of a type go nowhere when it is hidden
		assertEquals("a", run("put \"a\" & return & \"b\" into msg\nget msg\nreturn it"), "only the first line of a put");
		assertEquals("ac", run("put \"c\" & return & \"d\" after msg\nreturn msg"), "and of a put after");
		assertEquals("34|char 3 to 2 of message box", run("put \"12\" into msg\ntype \"34\"\nreturn msg & \"|\" & the selectedChunk"), "type over a put");
		// the box gaining focus between them (it came late from the card; the Mac look's caret then selected all) keeps the insertion point
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			try{
				Method focus = GMsg.area.getClass().getDeclaredMethod("processFocusEvent", java.awt.event.FocusEvent.class);
				focus.setAccessible(true);
				focus.invoke(GMsg.area, new java.awt.event.FocusEvent(GMsg.area, java.awt.event.FocusEvent.FOCUS_GAINED));
			}catch(ReflectiveOperationException e){ throw new RuntimeException(e); }
		});
		assertEquals("345", run("type \"5\"\nreturn msg"), "and after it");
		assertEquals("|", run("hide msg\nput empty into msg\nhide msg\ntype \"ab\"\nreturn msg & \"|\" & the selectedChunk"), "nothing takes it");
		// a card field has no sharedText, and setting it is no error
		assertEquals("", run("return the sharedText of cd fld \"Scratch\""), "the sharedText of a card field");
		assertEquals("", run("set the sharedText of cd fld \"Scratch\" to true\nreturn the sharedText of cd fld \"Scratch\""), "set: nothing");
		// menus a script made: a title with a space is another title
		assertEquals("ok", run("create menu \"dup \"\ncreate menu \"dup\"\nreturn \"ok\""), "dup and dup+space");
		assertTrue(run("create menu \"dup\"").startsWith("ERROR"), "the same title twice");
		run("delete menu \"dup\"\ndelete menu \"dup \"");
		waitIdle();
		// the selectedLine of several lines is the first; in a list field the global selection forms see nothing
		run("put \"a\" & return & \"b\" & return & \"c\" into cd fld \"Scratch\"");
		assertEquals("line 2 of card field 2", run("select line 2 to 3 of cd fld \"Scratch\"\nreturn the selectedLine"), "first line of a selection");
		run("select empty");
		// put … before a line of the target: "the target" is the field there, not its name
		OField scratch = null;
		for(OField f : PCARD.pc.stack.curCard.fldList) if(f.name.equals("Scratch")) scratch = f;
		TTalk.CallMessage("put \"x\" & return before line 2 of cd fld \"Scratch\"", "", PCARD.pc.stack.curCard, false, true);
		waitIdle();
		assertEquals("a\nx\nb\nc", scratch.getText(), "put before a line");
		scratch.setText("a\nb\nc");
		String was = run("return the script of cd fld \"Scratch\"");
		run("set the lockText of cd fld \"Scratch\" to true\nset the script of cd fld \"Scratch\" to \"on mouseUp\" & return & \"put \" & quote & \"x\" & quote & \" & return before line 2 of the target\" & return & \"end mouseUp\"");
		TTalk.CallMessage("mouseUp", scratch);
		waitIdle();
		assertEquals("a\nx\nb\nc", scratch.getText(), "put before a line of the target keeps that line");
		// exit to HyperCard out of a click's mouseDown: no mouseUp comes
		run("set the script of cd fld \"Scratch\" to \"on mouseDown\" & return & \"exit to HyperCard\" & return & \"end mouseDown\" & return & \"on mouseUp\" & return & \"put \" & quote & \"up\" & quote & \" into cd fld \" & quote & \"Log\" & quote & return & \"end mouseUp\"");
		run("put empty into cd fld \"Log\"");
		GUI.mousePresses++;
		TTalk.CallMessage("mouseDown", scratch);
		waitIdle();
		TTalk.CallMessage("mouseUp", scratch);
		waitIdle();
		assertEquals("", run("return cd fld \"Log\""), "no mouseUp after exit to HyperCard");
		GUI.mousePresses++;
		TTalk.CallMessage("mouseUp", scratch);
		waitIdle();
		assertEquals("up", run("return cd fld \"Log\""), "the next press has its mouseUp");
		run("put empty into cd fld \"Log\"\nset the lockText of cd fld \"Scratch\" to false\nset the script of cd fld \"Scratch\" to " + quoted(was));
		// a click below the text fills the lines down to it, a press in the lower half of a line counting as the next
		int line = scratch.lineHeight();
		scratch.setText("");
		String rectWas = run("return the rect of cd fld \"Scratch\"");
		run("set the rect of cd fld \"Scratch\" to 200,100,400,300");
		waitIdle();
		run("click at 220,"+(100+1+line*2));
		waitIdle();
		assertEquals("\n", scratch.getText(), "a click two lines below the empty text: one return, the lower half of a line is the next");
		run("select empty\nchoose browse tool");
		scratch.setText("");
		run("click at 220,"+(100+1+line*2-1));
		waitIdle();
		assertEquals("\n", scratch.getText(), "and a pixel higher");
		// click at a field puts the insertion point after a character in its right half; a second click within 30 ticks at most
		// one character away takes the word, also with the card clicked between (TextEdit; HC J-2.3 probe A Small9 Diag,
		// FM: typed then card click)
		run("select empty\nchoose browse tool");
		scratch.setText("abc def");
		waitIdle();
		String[] l0 = run("select before char 1 of cd fld \"Scratch\"\nreturn the selectedLoc").split(",");
		String[] l1 = run("select after char 1 of cd fld \"Scratch\"\nreturn the selectedLoc").split(",");
		run("select empty\nwait 40 ticks");
		int x0 = Integer.parseInt(l0[0].trim()), x1 = Integer.parseInt(l1[0].trim()), cy = Integer.parseInt(l0[1].trim())-3;
		int half = x0+(x1-x0)/2;
		String after = run("click at "+half+","+cy+"\nput the selectedChunk into r\nselect empty\nreturn r");
		String before = run("wait 40 ticks\nclick at "+(half-1)+","+cy+"\nput the selectedChunk into r\nselect empty\nreturn r");
		assertEquals("char 2 to 1|char 1 to 0", after.replaceAll(" of .*", "")+"|"+before.replaceAll(" of .*", ""), "a click in the right half of a character is after it");
		run("wait 40 ticks\nclick at "+half+","+cy+"\nclick at 10,10\nclick at "+half+","+cy+"\ntype \"z\"\nselect empty");
		waitIdle();
		String twice = scratch.getText();
		scratch.setText("abc def");
		waitIdle();
		run("wait 40 ticks\nclick at "+half+","+cy+"\nwait 40 ticks\nclick at "+half+","+cy+"\ntype \"z\"\nselect empty");
		waitIdle();
		assertEquals("z def|azbc def", twice+"|"+scratch.getText(), "two quick clicks at a place take the word, slow ones do not");
		// a put that leaves another field's text as it was keeps a selected range; a change ends it (HC J-2.3 probe A Small9
		// Diag Dec 14 2026, FM c: put into another field)
		scratch.setText("abc def");
		waitIdle();
		String kept = run("select char 1 to 3 of cd fld \"Scratch\"\nput char 1 to 3 of cd fld \"Log\" into char 1 to 3 of cd fld \"Log\"\n"+
			"put the selectedChunk into r\nselect empty\nreturn r");
		String gone = run("select char 1 to 3 of cd fld \"Scratch\"\nput \"Q\" before cd fld \"Log\"\nput the selectedChunk into r\n"+
			"delete char 1 of cd fld \"Log\"\nselect empty\nreturn r");
		assertEquals("char 1 to 3|", kept.replaceAll(" of .*", "")+"|"+gone, "the same text into another field keeps the selected range");
		scratch.setText("");
		run("select empty\nchoose browse tool\nset the rect of cd fld \"Scratch\" to "+rectWas);
		scratch.setText("");
		waitIdle();
		// Copy Card, rename the background, Paste Card: a copy of the background
		String bgs = run("return the number of bgs");
		String bgId = run("return the short id of this bg");
		String oldName = run("return the short name of this bg");
		TTalk.CallMessage("doMenu \"Copy Card\"\nset the name of this bg to \"renamed\"\ndoMenu \"Paste Card\"", "", PCARD.pc.stack.curCard, false, true);
		waitIdle();
		assertEquals(Integer.toString(Integer.parseInt(bgs)+1), run("return the number of bgs"), "Paste Card made a background");
		assertTrue(!bgId.equals(run("return the short id of this bg")), "the new card is on it");
		TTalk.CallMessage("doMenu \"Delete Card\"", "", PCARD.pc.stack.curCard, false, true);
		waitIdle();
		assertEquals(bgs, run("return the number of bgs"), "its last card took it along");
		run("set the name of this bg to " + quoted(oldName.equals("bkgnd id "+bgId) ? "" : oldName));
		// a card pasted with the background as it was stays on it
		TTalk.CallMessage("doMenu \"Copy Card\"\ndoMenu \"Paste Card\"", "", PCARD.pc.stack.curCard, false, true);
		waitIdle();
		assertEquals(bgs, run("return the number of bgs"), "same background");
		TTalk.CallMessage("doMenu \"Delete Card\"", "", PCARD.pc.stack.curCard, false, true);
		waitIdle();
		run("go first");
		waitIdle();
		// moveWindow when a script moves the card window
		run("put empty into cd fld \"Log\"\nset the script of this card to \"on moveWindow\" & return & \"put \" & quote & \"moved\" & quote & \" into cd fld \" & quote & \"Log\" & quote & return & \"end moveWindow\"");
		String rect = run("return the rect of card window");
		String[] r = rect.split(",");
		TTalk.CallMessage("set the topLeft of card window to "+(Integer.parseInt(r[0].trim())+16)+","+r[1].trim(), "", PCARD.pc.stack.curCard, false, true);
		waitIdle();
		assertEquals("moved", run("return cd fld \"Log\""), "moveWindow");
		TTalk.CallMessage("set the topLeft of card window to "+r[0].trim()+","+r[1].trim(), "", PCARD.pc.stack.curCard, false, true);
		waitIdle();
		// an arrow key: keyDown with the arrow's character, then arrowKey, unless a handler keeps the keyDown; a script's keyDown is only that
		run("put empty into cd fld \"Log\"\nset the script of this card to \"on keyDown k\" & return & \"put charToNum(k) & \" & quote & \",\" & quote & \" after cd fld \" & quote & \"Log\" & quote & return & \"pass keyDown\" & return & \"end keyDown\" & return & \"on arrowKey d\" & return & \"put d & \" & quote & \",\" & quote & \" after cd fld \" & quote & \"Log\" & quote & return & \"end arrowKey\"");
		pressKey(java.awt.event.KeyEvent.VK_LEFT);
		pressKey(java.awt.event.KeyEvent.VK_RIGHT);
		pressKey(java.awt.event.KeyEvent.VK_UP);
		pressKey(java.awt.event.KeyEvent.VK_DOWN);
		assertEquals("28,left,29,right,30,up,31,down,", run("return cd fld \"Log\""), "keyDown and arrowKey of the four arrows");
		run("put empty into cd fld \"Log\"");
		pressKey(java.awt.event.KeyEvent.VK_BACK_SPACE);
		pressKey(java.awt.event.KeyEvent.VK_DELETE);
		assertEquals("8,127,", run("return cd fld \"Log\""), "keyDown of Delete and Forward Delete");
		// Return and Enter on the card: keyDown with return / numToChar(3) first, then returnKey/enterKey (HC J-2.3, Hyper-Wordle)
		run("put empty into cd fld \"Log\"\nset the script of this card to \"on keyDown k\" & return & \"put charToNum(k) & \" & quote & \",\" & quote & \" after cd fld \" & quote & \"Log\" & quote & return & \"pass keyDown\" & return & \"end keyDown\" & return & \"on returnKey\" & return & \"put \" & quote & \"returnKey,\" & quote & \" after cd fld \" & quote & \"Log\" & quote & return & \"end returnKey\" & return & \"on enterKey\" & return & \"put \" & quote & \"enterKey,\" & quote & \" after cd fld \" & quote & \"Log\" & quote & return & \"end enterKey\"");
		pressKey(java.awt.event.KeyEvent.VK_ENTER);
		pressKey(java.awt.event.KeyEvent.VK_ENTER, java.awt.event.KeyEvent.KEY_LOCATION_NUMPAD);
		assertEquals("13,returnKey,3,enterKey,", run("return cd fld \"Log\""), "keyDown before returnKey and enterKey");
		run("put empty into cd fld \"Log\"");
		TTalk.CallMessage("keyDown numToChar(29)", "", PCARD.pc.stack.curCard, false, true);
		waitIdle();
		assertEquals("29,", run("return cd fld \"Log\""), "a script's keyDown of an arrow sends no arrowKey");
		run("put empty into cd fld \"Log\"\nset the script of this card to \"on keyDown k\" & return & \"put charToNum(k) into cd fld \" & quote & \"Log\" & quote & return & \"end keyDown\" & return & \"on arrowKey d\" & return & \"put d after cd fld \" & quote & \"Log\" & quote & return & \"end arrowKey\"");
		pressKey(java.awt.event.KeyEvent.VK_LEFT);
		assertEquals("28", run("return cd fld \"Log\""), "a kept keyDown stops arrowKey");
		// Esc goes back, unless a handler keeps its keyDown; a script's keyDown of it does not
		String here = run("return the short id of this card");
		pressKey(java.awt.event.KeyEvent.VK_ESCAPE);
		assertEquals(here, run("return the short id of this card"), "a kept keyDown of Esc stays");
		assertEquals("27", run("return cd fld \"Log\""), "Esc's keyDown");
		assertEquals("0", TXcmd.kStealKeyX("^es"), "Esc is no longer held after key release");
		run("set the script of this card to empty\ngo next\ngo prev");
		waitIdle();
		String recent = run("return the short id of recent card");
		TTalk.CallMessage("keyDown numToChar(27)", "", PCARD.pc.stack.curCard, false, true);
		waitIdle();
		assertEquals(here, run("return the short id of this card"), "a script's keyDown of Esc stays");
		pressKey(java.awt.event.KeyEvent.VK_ESCAPE);
		assertEquals(recent, run("return the short id of this card"), "Esc goes back");
		run("go first");
		waitIdle();
		run("set the script of this card to empty\nput empty into cd fld \"Log\"\nput empty into cd fld \"Scratch\"\nselect empty");
		waitIdle();
	}

	private static void pressKey(int key) throws Exception { pressKey(key, java.awt.event.KeyEvent.KEY_LOCATION_STANDARD); }

	private static void pressKey(int key, int location) throws Exception {
		long now = System.currentTimeMillis();
		java.awt.EventQueue.invokeAndWait(() -> {
			GUI.gui.keyPressed(new java.awt.event.KeyEvent(PCARD.pc, java.awt.event.KeyEvent.KEY_PRESSED, now, 0, key, java.awt.event.KeyEvent.CHAR_UNDEFINED, location));
			GUI.gui.keyReleased(new java.awt.event.KeyEvent(PCARD.pc, java.awt.event.KeyEvent.KEY_RELEASED, now+20, 0, key, java.awt.event.KeyEvent.CHAR_UNDEFINED, location));
		});
		waitIdle();
		waitIdle();
	}

	/** A key pressed in the open field's text component, through the key dispatcher as typing does (GUI.fieldKey) */
	private static void fieldKey(OField f, int key, int location) throws Exception {
		long now = System.currentTimeMillis();
		java.awt.EventQueue.invokeAndWait(() -> {
			java.awt.Component c = (java.awt.Component) f.fld;
			java.awt.event.KeyEvent press = new java.awt.event.KeyEvent(c, java.awt.event.KeyEvent.KEY_PRESSED, now, 0, key, java.awt.event.KeyEvent.CHAR_UNDEFINED, location);
			if(!GUI.dispatchForTest(press)) c.dispatchEvent(press);
		});
		waitIdle();
		waitIdle();
	}

	private static String quoted(String text) {
		return "\"" + text.replace("\"", "\" & quote & \"").replace("\n", "\" & return & \"") + "\"";
	}

	/** What running every card of HyperPiece 2 next to HyperCard J-2.3 in the 68K VM turned up (Nov 2026). */
	static void testHyperPiece2Cards() throws Exception {
		run("go first\nchoose browse tool");
		waitIdle();
		// selectedText() as a function (スクリプト書き換え: "  visual effect " & selectedtext() & " to inverse"), the form with parentheses
		assertEquals("alpha", run("put \"alpha beta\" into cd fld \"Scratch\"\nselect word 1 of cd fld \"Scratch\"\nreturn selectedText()"), "selectedText() with parentheses");
		// a selected range ends with any change of a field's text or style, at unlock screen and on leaving the card; an insertion point stays
		assertEquals("|", run("select word 1 of cd fld \"Scratch\"\nput \"x\" into cd fld \"Log\"\nreturn the selectedText & \"|\" & the selectedChunk"), "put into another field ends the selection");
		assertEquals("|", run("select word 1 of cd fld \"Scratch\"\nset the textStyle of line 1 of cd fld \"Log\" to bold\nreturn the selectedText & \"|\" & the selectedChunk"), "set textStyle ends the selection");
		assertEquals("|", run("select word 1 of cd fld \"Scratch\"\nlock screen\nunlock screen\nreturn the selectedText & \"|\" & the selectedChunk"), "unlock screen ends the selection");
		assertEquals("char 11 to 10 of card field 2", run("select after text of cd fld \"Scratch\"\nput \"x\" into cd fld \"Log\"\nreturn the selectedChunk"), "an insertion point stays");
		run("select empty\nput empty into cd fld \"Log\"");
		// the found box stays on its card and goes with a click
		assertEquals("char 7 to 10 of card field 2", run("put \"alpha beta\" into cd fld \"Scratch\"\nfind \"beta\"\nreturn the foundChunk"), "find marks the text");
		assertEquals("", run("go next\nget the foundChunk\ngo prev\nreturn it"), "the foundChunk is empty on another card");
		assertEquals("", run("return the foundChunk"), "and the box does not come back with the card");
		run("find \"beta\"");
		TTalk.CallMessage("mouseDown", PCARD.pc.stack.curCard);
		waitIdle();
		assertEquals("", run("return the foundChunk"), "a click ends the found box");
		// put Which && "window" into w, then the height of w (モニターのまん中)
		assertEquals(run("return the height of msg window"), run("put \"msg\" && \"window\" into w\nreturn the height of w"), "msg window in a variable");
		assertTrue(run("put \"message window\" into w\nreturn the width of w").matches("[0-9]+"), "message window in a variable");
		// with a paint tool the menus are Paint, Options and Patterns in the place of Objects, Font and Style
		String menus = run("return the menus");
		String paintMenus = run("choose brush tool\nget the menus\nchoose browse tool\nreturn it");
		assertTrue(menus.contains("ｵﾌﾞｼﾞｪｸﾄ") || menus.contains("Objects"), "the browse tool's menus: "+menus);
		assertTrue(paintMenus.contains("ﾍﾟｲﾝﾄ") || paintMenus.contains("Paint"), "a paint tool's menus: "+paintMenus);
		assertTrue(!paintMenus.contains("ｵﾌﾞｼﾞｪｸﾄ") && !paintMenus.contains("Objects"), "no Objects with a paint tool: "+paintMenus);
		waitIdle();
		// the select tool dragged with the option key is the lasso
		assertEquals("select tool|lasso tool", run("choose select tool\ndrag from 10,10 to 40,40\nput the tool into a\ndrag from 10,10 to 40,40 with optionKey\nput the tool into b\nchoose browse tool\nreturn a & \"|\" & b"), "lasso after an option drag");
		waitIdle();
		// Edit's text commands and their keys in a script
		assertEquals("|1234", run("put \"1234\" into cd fld \"Scratch\"\nselect text of cd fld \"Scratch\"\ndoMenu \"Cut Text\"\nget cd fld \"Scratch\"\nselect after text of cd fld \"Scratch\"\ndoMenu \"Paste Text\"\nreturn it & \"|\" & cd fld \"Scratch\""), "Cut Text, Paste Text");
		assertEquals("12341234", run("put \"1234\" into cd fld \"Scratch\"\nselect text of cd fld \"Scratch\"\ntype \"c\" with commandKey\nselect after text of cd fld \"Scratch\"\ntype \"v\" with commandKey\nreturn cd fld \"Scratch\""), "type with the command key copies and pastes");
		assertEquals("abcd|char 1 to 4 of message box", run("show msg\nput \"abcd\"\nselect text of msg\nreturn the selectedText & \"|\" & the selectedChunk"), "the message box's selection");
		assertEquals("efg", run("put \"efg\" into msg\nselect message\nreturn the selectedText"), "select message: all its text (SpectreSmart)");
		assertEquals("", run("type \"x\" with commandKey\nget msg\nhide msg\nreturn it"), "type x with the command key cuts it");
		run("put empty into cd fld \"Scratch\"\nselect empty");
		// keys in the open field are commands that start at the field
		OField scratch = null;
		for(OField f : PCARD.pc.stack.curCard.fldList) if(f.name.equals("Scratch")) scratch = f;
		final OField field = scratch;
		run("set the script of cd fld \"Scratch\" to \"on returnInField\" & return & \"global gKey\" & return & \"put 1 into gKey\" & return & \"end returnInField\" & return & \"on keyDown k\" & return & \"global gDown\" & return & \"put k after gDown\" & return & \"end keyDown\"");
		run("global gKey,gDown\nput empty into gKey\nput empty into gDown\nselect after text of cd fld \"Scratch\"");
		HZ.clickField = field;
		TTalk.fieldKeyCommand("returnInField", field);
		TTalk.fieldKeyCommand("keyDown \"z\"", field);
		waitIdle();
		assertEquals("1|z|", run("global gKey,gDown\nreturn gKey & \"|\" & gDown & \"|\" & cd fld \"Scratch\""), "Return and a character in a field reach its handlers, and they keep them from the text");
		assertTrue(TTalk.handlerInPath(field, "returninfield") && !TTalk.handlerInPath(field, "nosuchhandler"), "handlerInPath");
		run("set the script of cd fld \"Scratch\" to empty\nselect empty");
		// Return, Enter, Tab, Delete, Forward Delete and the arrows in the open field: keyDown first, their own action only when
		// it is passed (HC J-2.3, the Keyboard stack's card keyDown kept them: the text, the insertion point and the field stayed)
		String cardScript = run("return the script of this card");
		run("set the script of this card to \"on keyDown k\" & return & \"global gDown\" & return & \"put charToNum(k) & comma after gDown\" & return & \"end keyDown\"");
		run("global gDown\nput empty into gDown\nput \"ab\" into cd fld \"Scratch\"\nselect after char 1 of cd fld \"Scratch\"");
		HZ.clickField = field;
		int[][] fieldKeys = {{java.awt.event.KeyEvent.VK_ENTER, java.awt.event.KeyEvent.KEY_LOCATION_STANDARD}, {java.awt.event.KeyEvent.VK_ENTER, java.awt.event.KeyEvent.KEY_LOCATION_NUMPAD},
			{java.awt.event.KeyEvent.VK_TAB, 0}, {java.awt.event.KeyEvent.VK_BACK_SPACE, 0}, {java.awt.event.KeyEvent.VK_DELETE, 0}, {java.awt.event.KeyEvent.VK_LEFT, 0}};
		for(int[] k : fieldKeys) fieldKey(field, k[0], k[1] == 0 ? java.awt.event.KeyEvent.KEY_LOCATION_STANDARD : k[1]);
		assertEquals("13,3,9,8,127,28,|ab|card field "+run("return the number of cd fld \"Scratch\""), run("global gDown\nreturn gDown & \"|\" & cd fld \"Scratch\" & \"|\" & the selectedField"), "keys kept by a keyDown in the field");
		run("set the script of this card to \"on keyDown k\" & return & \"pass keyDown\" & return & \"end keyDown\"");
		fieldKey(field, java.awt.event.KeyEvent.VK_DELETE, java.awt.event.KeyEvent.KEY_LOCATION_STANDARD);
		fieldKey(field, java.awt.event.KeyEvent.VK_ENTER, java.awt.event.KeyEvent.KEY_LOCATION_STANDARD);
		assertEquals("a\n", run("return cd fld \"Scratch\""), "passed: Forward Delete deletes, Return types a return");
		run("set the script of this card to " + quoted(cardScript) + "\nput empty into cd fld \"Scratch\"\nselect empty");
		// mouseEnter and mouseLeave that fall into a handler come when it has ended
		OButton a = null, b = null;
		for(OButton x : PCARD.pc.stack.curCard.btnList){ if(a==null) a = x; else if(b==null) b = x; }
		run("set the script of cd btn 1 to \"on mouseLeave\" & return & \"global gPtr\" & return & \"put 1 after gPtr\" & return & \"end mouseLeave\"");
		run("set the script of cd btn 2 to \"on mouseEnter\" & return & \"global gPtr\" & return & \"put 2 after gPtr\" & return & \"end mouseEnter\"");
		run("global gPtr\nput empty into gPtr");
		TTalk.idle = false;
		GUI.pointerLeft(a);
		GUI.pointerEntered(b);
		TTalk.idle = true;
		GUI.flushPointerMessages();
		waitIdle();
		assertEquals("12", run("global gPtr\nreturn gPtr"), "the next button still gets its mouseEnter");
		run("set the script of cd btn 1 to empty\nset the script of cd btn 2 to empty");
		// a mouseDown handler rebuilt the card: the release still sends mouseUp (フィールド属性変更: set style of a field in mouseDown)
		OButton press = PCARD.pc.stack.curCard.btnList.get(0);
		run("set the script of cd btn 1 to \"on mouseUp\" & return & \"global gUp\" & return & \"put 1 into gUp\" & return & \"end mouseUp\"");
		run("global gUp\nput empty into gUp");
		final java.awt.Component gone = new javax.swing.JPanel();
		GUI.notePressedPart(press, gone);
		final OButton pressed = press;
		java.awt.EventQueue.invokeAndWait(() -> {
			java.awt.Point p = PCARD.pc.mainPane.getLocationOnScreen();
			int x = p.x+PCARD.toPhysical(pressed.left+pressed.width/2), y = p.y+PCARD.toPhysical(pressed.top+pressed.height/2);
			java.awt.Point local = new java.awt.Point(x-p.x, y-p.y);
			PCARD.pc.mainPane.dispatchEvent(new java.awt.event.MouseEvent(PCARD.pc.mainPane, java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, local.x, local.y, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1));
		});
		waitIdle();
		assertEquals("1", run("global gUp\nreturn gUp"), "the release of a rebuilt part sends mouseUp");
		run("set the script of cd btn 1 to empty");
		// find looks through the background's fields before the card's
		run("go first\ndoMenu \"New Background\"");
		for(int i=0; i<50 && !"true".equals(run("return the editBkgnd")); i++) Thread.sleep(100);
		waitIdle();
		run("doMenu \"New Field\"");
		waitIdle();
		run("set the editBkgnd to false");
		waitIdle();
		run("doMenu \"New Field\"");
		waitIdle();
		run("choose browse tool");
		waitIdle();
		assertEquals("char 1 to 6 of bkgnd field 1", run("put \"needle\" into cd fld 1\nput \"needle\" into bg fld 1\nfind \"needle\"\nreturn the foundChunk"), "find: background fields first");
	}

	public static void main(String[] args) throws Exception {
		Path source = TestData.file("HyperTalk Probe.hzb").toPath();
		Path dir = Files.createTempDirectory("hznav");
		Path main = dir.resolve("Main.hzb"), other = dir.resolve("Other.hzb");
		copyDir(source, main);
		copyDir(source, other);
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
			// Home スタック(./home)のリソース(HyperCard 標準のアイコン)は開いたスタックから見える(2026-09-21: ランチャー導入後
			// HZ.home が空のプレースホルダを指し、ICON 1011 等が出なくなっていた)
			assertTrue(HZ.home!=null && HZ.home.rsrc!=null && HZ.home.rsrc.rsrcIdMap.get("ICON1011")!=null, "HZ.home is the loaded Home stack");
			assertTrue(PCARD.pc.stack.rsrc.getFilePathAll(1011, "ICON")!=null, "a stack resolves HyperCard's standard icons through the Home stack");
			String log = "global gNav\nput empty into gNav\n";
			PCARD.pc.stack.setScript(String.join("\n",
				"on closeCard", "global gNav", "put \"closeCard,\" after gNav", "pass closeCard", "end closeCard",
				"on closeBackground", "global gNav", "put \"closeBg,\" after gNav", "end closeBackground",
				"on closeStack", "global gNav", "put \"closeStack,\" after gNav", "end closeStack",
				"on openCard", "global gNav", "put \"openCard,\" after gNav", "end openCard",
				"function cardNameProbe", "return \"<card name>\"", "end cardNameProbe"));
			PCARD.pc.stack.curCard.setScript("on closeCard\nglobal gNav\nput \"card:\" after gNav\npass closeCard\nend closeCard");

			// go の序数・相対指定
			assertEquals("Reference", run("go next\nreturn the short name of this card"), "go next");
			assertEquals("Probe", run("go first\nreturn the short name of this card"), "go first");
			assertEquals("Reference", run("go second\nreturn the short name of this card"), "go second");
			assertEquals("Reference", run("go middle\nreturn the short name of this card"), "go middle (HyperCard: middle of 2 = 2nd)");
			assertEquals("Reference", run("go this\nreturn the short name of this card"), "go this");
			run("go first");
			assertEquals("Reference", run("go 2\nreturn the short name of this card"), "go 2");
			assertEquals("Probe", run("go recent card\nreturn the short name of this card"), "go recent card");
			assertEquals("Reference", run("go last card\nreturn the short name of this card"), "go last card");
			assertEquals("Probe", run("go first cd of this stack\nreturn the short name of this card"), "go first cd of this stack (カウントクロス closeStack)");
			assertEquals("Reference", run("go last card of this stack\nreturn the short name of this card"), "go last card of this stack");
			assertEquals("Probe", run("go this stack\nreturn the short name of this card"), "go this stack = first card");
			// go (v) / go to (v): 括弧の式の値のカード参照へ(HyperCard J-2.3、probe group_h_paren_go)
			assertEquals("Reference", run("go first\nput \"card \" & quote & \"Reference\" & quote into v\ngo (v)\nreturn the short name of this card"), "go (descriptor var)");
			assertEquals("Reference", run("go first\nput \"card \" & quote & \"Reference\" & quote into v\ngo to (v)\nreturn the short name of this card"), "go to (descriptor var)");
			// システムメッセージはカレントカードから始まり、スタックでpassされても二度届かない
			assertEquals("card:closeCard,openCard,", run("go first\n"+log+"go next\nreturn gNav"), "closeCard reaches card then stack once, then openCard");
			assertEquals("|false", run(log+"lock messages\ngo next\nunlock messages\nreturn gNav & \"|\" & the lockMessages"), "lock messages suppresses open/close");
			// push / pop
			assertEquals("Reference", run("go first\npush card 2\ngo card 1\npop card\nreturn the short name of this card"), "push card 2 pushes card 2");
			assertEquals("Reference", run("go first\npush next card\npop card\nreturn the short name of this card"), "push next card");
			assertEquals("Reference", run("go first\npush last card\npop card\nreturn the short name of this card"), "push last card");
			assertEquals("Probe", run("go first\npush this card\ngo next\npop card\nreturn the short name of this card"), "push this card");
			assertEquals("Probe", run("go first\npush background\ngo next\npop card\nreturn the short name of this card"), "push background pushes its first card");
			String popped = run("go first\npush card\npop card into x\nreturn x & \"|\" & the short name of this card");
			//the stack as in its long name, a colon path without .hzb (HC J-2.3 probe A Push Var2: card id N of stack "HD:…:Name")
			assertTrue(popped.startsWith("card id 3001 of stack \"") && popped.endsWith(":Main\"|Probe") && !popped.contains("/"), "pop card into x stores the identifier without moving: "+popped);
			assertEquals("Probe", run("go first\npush card\ngo next\npop card into x\ngo x\nreturn the short name of this card"), "go to a popped identifier");
			String after = run("go first\npush last card\nput \"L:\" into x\npop card after x\nreturn x");
			assertTrue(after.startsWith("L:card id 3002 of stack "), "pop card after x: "+after);
			assertEquals("", run("repeat 25\npush card\nend repeat\nreturn empty"), "more than 20 pushes are accepted");
			assertEquals("20", Integer.toString(TTalk.pushCardList.size()), "the push stack keeps the last 20");
			TTalk.pushCardList.clear();
			// 別スタック
			assertEquals("card:closeCard,closeBg,closeStack,AFTER", run(log+"go stack \"Other\"\nput \"AFTER\" after gNav\nreturn gNav"),
				"go stack sends closeCard/closeBackground/closeStack from the card and the handler continues");
			assertEquals("Other", run("return the short name of this stack"), "now in Other");
			assertEquals("Main|Reference", run("go card 2 of stack \"Main\" without dialog\nreturn the short name of this stack & \"|\" & the short name of this card"), "go card 2 of stack");
			assertEquals("Main|Reference", run("push card\ngo stack \"Other\"\npop card\nreturn the short name of this stack & \"|\" & the short name of this card"), "cross-stack push/pop");
			assertEquals("Other|Reference|Main|Reference", run("go card 2 of stack \"Other\"\nput the short name of this stack & \"|\" & the short name of this card into r\ngo back\nreturn r & \"|\" & the short name of this stack & \"|\" & the short name of this card"),
				"go back after go card N of stack returns to the stack left, not that stack's first card (Dark Dungeon 出発)");
			assertEquals("No such stack.", run("go stack \"Nope\"\nreturn the result"), "go to a missing stack sets the result");
			assertEquals("Other", run("go \"Other\"\nreturn the short name of this stack"), "go \"StackName\"");
			// a handler of the stack that was left calls its own function (HyperCard Help's goExtrasStackInContext)
			waitIdle(); //the open messages of the stack just reached are taken on the script thread
			run("set the script of this stack to \"on goMainProbe\" & return & \"go stack \" & quote & \"Main\" & quote & return & \"return helperProbe()\" & return & \"end goMainProbe\" & return & \"function helperProbe\" & return & \"return \" & quote & \"helper:\" & quote & \" & the short name of this stack\" & return & \"end helperProbe\"");
			assertEquals("helper:Main", run("send \"goMainProbe\" to this stack\nreturn the result"), "the left stack's handler reaches its own function");
			assertEquals("Other", run("go stack \"Other\"\nset the script of this stack to empty\nreturn the short name of this stack"), "back in Other");
			assertEquals("AFTER|home", run(log+"go home\nput \"AFTER\" after gNav\nreturn gNav & \"|\" & the short name of this stack"), "go home goes to the Home stack and the handler continues");
			assertEquals("home", run("pop card\nreturn the short name of this stack"), "pop with nothing pushed goes home");
			assertEquals("Main", run("go stack \""+mainPath+"\"\nreturn the short name of this stack"), "go stack by path");
			// a stack in the text form for git (hzstack.txt, StackText): go stack opens it through a working folder (StackBundle);
			// a script set and saved reaches its .hts file, and no _stack.xml lands in the folder
			Path textForm = dir.resolve("Text.hzb");
			for(java.util.Map.Entry<String, byte[]> e : StackText.split(StackText.withMergeSafeIds(Files.readAllBytes(other.resolve("_stack.xml")))).entrySet()){
				Path f = textForm.resolve(e.getKey());
				Files.createDirectories(f.getParent());
				Files.write(f, e.getValue());
			}
			try(java.util.stream.Stream<Path> s = Files.list(other)){
				for(Path p : (Iterable<Path>) s::iterator) if(Files.isRegularFile(p) && !p.getFileName().toString().equals("_stack.xml")) Files.copy(p, textForm.resolve(p.getFileName()));
			}
			assertEquals("Text", run("go stack \""+textForm+"\"\nreturn the short name of this stack"), "go stack opens a text-form folder");
			run("set the script of this stack to \"on textFormProbe\" & return & \"return 1 < 2 & quote\" & return & \"end textFormProbe\"");
			assertTrue(PCARD.pc.stack.saveXML.saveStackNow(), "a text-form stack is saved");
			assertEquals("on textFormProbe\nreturn 1 < 2 & quote\nend textFormProbe\n", new String(Files.readAllBytes(textForm.resolve("stack.hts")), java.nio.charset.StandardCharsets.UTF_8),
				"the saved script is the folder's stack.hts");
			assertTrue(!Files.exists(textForm.resolve("_stack.xml")), "no _stack.xml in the text-form folder");
			assertEquals("Main", run("go stack \""+mainPath+"\"\nreturn the short name of this stack"), "back to Main from the text-form stack");
			// go card X of <expression> with no "stack" word: the expression names the stack (MJG1on1 0.6.1's go cd "Game" of
			// pathOfMJG(), a full path made from the destination; HyperCard J-2.3 probe I Go Of …)
			assertEquals("Other|Reference|", run("put the long name of this stack into p\ndelete char 1 to 7 of p\ndelete last char of p\n"+
				"set the itemDelimiter to \":\"\nput \"Other\" into last item of p\nset the itemDelimiter to \",\"\ngo cd \"Reference\" of p\n"+
				"return the short name of this stack & \"|\" & the short name of this card & \"|\" & the result"), "go cd name of <stack path var>");
			assertEquals("Other|Probe", run("go cd 1 of (the short name of this stack)\nreturn the short name of this stack & \"|\" & the short name of this card"),
				"go cd N of (this stack's short name)");
			assertEquals("Main|Reference", run("put \"Main\" into s\ngo to card 2 of s\nreturn the short name of this stack & \"|\" & the short name of this card"),
				"go to card N of <stack name var>");
			assertEquals("No such card|Main|Reference", run("go cd 1 of bg \"Nope\"\nreturn the result & \"|\" & the short name of this stack & \"|\" & the short name of this card"),
				"a missing background after of is still no such card");
			// Info-Mac VI (HyperCard J-2.3): an unquoted word that names no card is a stack (Teka PIM: go TCHome); a stack found
			// on a case-insensitive disk keeps its own spelling; a partial path starts at the current stack's folder (Pictoids:
			// there is a stack ":Support Files:Pictoid XCMD")
			assertEquals("Other", run("go Other\nreturn the short name of this stack"), "go <unquoted stack name>");
			if(new File(dir.toFile(), "other.hzb").exists())
				assertEquals("Other", run("go stack \""+mainPath+"\"\ngo stack \"other\"\nreturn the short name of this stack"), "the stack's own spelling");
			copyDir(source, dir.resolve("Sub").resolve("Lib.hzb"));
			assertEquals("true|false", run("go stack \""+mainPath+"\"\nreturn (there is a stack \":Sub:Lib\") & \"|\" & (there is a stack \":Nope:Lib\")"), "partial stack path");
			// an openStack handler that goes to another stack: openBackground/openCard go to the card current then (HyperCard J-2.3:
			// SA.openStack, SB's open messages, SB.openBg, SB.openCard)
			run("lock messages\ngo stack \"Other\"\nset the script of this stack to \"on openStack\" & return & \"global gNav\" & return & \"put \" & quote & \"O.openStack,\" & quote & \" after gNav\" & return & "+
				"\"go stack \" & quote & \""+mainPath+"\" & quote & return & \"put \" & quote & \"O.after,\" & quote & \" after gNav\" & return & \"end openStack\"\n"+
				"set the script of this card to \"on openCard\" & return & \"global gNav\" & return & \"put \" & quote & \"O.openCard,\" & quote & \" after gNav\" & return & \"end openCard\"\n"+
				"go stack \""+mainPath+"\"\nunlock messages");
			//run on the script thread like a real handler (the open messages a stack queues when it is read are taken there)
			PCARD.pc.stack.setScript(String.join("\n", PCARD.pc.stack.scriptList)+"\non navOpenProbe\nglobal gNav\nput empty into gNav\ngo stack \"Other\"\nend navOpenProbe");
			TTalk.CallMessage("navOpenProbe", PCARD.pc.stack.curCard);
			waitIdle();
			assertEquals("card:closeCard,closeBg,closeStack,O.openStack,openCard,O.after,openCard,|Main", global("gNav")+"|"+PCARD.pc.stack.name,
				"open messages after an openStack that went elsewhere go to the current card");
			// an openStack handler that locks messages: no openBackground/openCard after it (HyperCard J-2.3 probe My2 LockMsg Open:
			// S, not SBC; HyperStripPoker's background openCard read globals its closeCard had not saved yet)
			// (on the script thread: Other's openStack now goes to Main, and the open messages a stack queues while it is read
			// are taken back by the go that read it only on that thread; a go from this one let the idle script thread run that
			// openStack meanwhile, a second stack change under this one: "no such object first card", the old script kept)
			TTalk.CallMessage("lock messages\ngo stack \"Other\"\nset the script of this stack to \"on openStack\" & return & \"global gNav\" & return & \"put \" & quote & \"O.openStack,\" & quote & \" after gNav\" & return & "+
				"\"lock messages\" & return & \"end openStack\"\ngo stack \""+mainPath+"\"\nunlock messages", "", PCARD.pc.stack.curCard, false, true);
			waitIdle(); //what going back to the stack queued may empty the queue
			assertEquals("Main", PCARD.pc.stack.name, "back in Main before the probe");
			TTalk.CallMessage("navOpenProbe", PCARD.pc.stack.curCard);
			waitIdle();
			assertEquals("card:closeCard,closeBg,closeStack,O.openStack,|Other", global("gNav")+"|"+PCARD.pc.stack.name,
				"an openStack that locks messages keeps openBackground/openCard from being sent");
			run("unlock messages\ngo stack \""+mainPath+"\"");
			run("lock messages\ngo stack \"Other\"\nset the script of this stack to empty\nset the script of this card to empty\ngo stack \""+mainPath+"\"\nunlock messages");

			// find / select
			run("go first\nput \"alpha xxx beta\" & return & \"Eddings catalog cat\" into cd fld \"Scratch\"\nput \"other Reference text\" into cd fld \"Log\"");
			assertEquals("|alpha|char 1 to 5 of card field 2|line 1 of card field 2|card field 2",
				run("find \"alpha beta\"\nreturn the result & \"|\" & the foundText & \"|\" & the foundChunk & \"|\" & the foundLine & \"|\" & the foundField"),
				"find with two words matches each word separately");
			assertEquals("|Eddings|line 2 of card field 2||", run("find \"Edd\"\nreturn the result & \"|\" & the foundText & \"|\" & the foundLine & \"|\" & the selectedText & \"|\" & the selectedChunk"),
				"find boxes the whole word and does not select it");
			assertEquals("catalog", run("find \"cat\"\nreturn the foundText"), "find is a word-prefix match");
			assertEquals("cat", run("find chars \"cat\"\nreturn the foundText"), "find chars boxes the characters");
			assertEquals("cat|char 32 to 34 of card field 2", run("find word \"cat\"\nreturn the foundText & \"|\" & the foundChunk"), "find word needs a whole word");
			assertEquals("Not found", run("find word \"cata\"\nreturn the result"), "find word rejects partial words");
			assertEquals("catalog cat", run("find whole \"catalog cat\"\nreturn the foundText"), "find whole");
			assertEquals("Not found", run("find whole \"log cat\"\nreturn the result"), "find whole starts at a word");
			assertEquals("log cat", run("find string \"log cat\"\nreturn the foundText"), "find string");
			assertEquals("Not found|||", run("find \"ZQXJW\"\nreturn the result & \"|\" & the foundText & \"|\" & the foundChunk & \"|\" & the foundField"), "failed find clears the found state");
			assertEquals("Not found", run("find \"Edd\" in cd fld \"Log\"\nreturn the result"), "find in a field");
			//the field of find … in is looked up on each card (HyperCard J-2.3 probe H Expr FindOtherBgHit): card 2's "Manual"
			//from card 1, which has no such field; by a variable; card field 2 is Scratch here and Manual there
			assertEquals("|Reference|MESSAGE", run("go first\nfind \"MESSAGE BOX\" in cd fld \"Manual\"\nreturn the result & \"|\" & the short name of this card & \"|\" & the foundText"),
				"find in a card field the current card lacks");
			assertEquals("|Reference", run("go first\nput \"Manual\" into f\nfind \"MESSAGE BOX\" in card field f\nreturn the result & \"|\" & the short name of this card"),
				"find in a field named by a variable");
			assertEquals("|Reference", run("go first\nfind \"MESSAGE BOX\" in cd fld 2\nreturn the result & \"|\" & the short name of this card"),
				"find in card field 2 of each card");
			assertEquals("Not found|Probe", run("go first\nfind \"MESSAGE BOX\" in cd fld \"Nope\"\nreturn the result & \"|\" & the short name of this card"),
				"find in a field no card has: not found, no error");
			//find empty: the result is "Not found" (HC J-2.3 probe Jhug Find Empty; JHUG HYPER雀)
			assertEquals("Not found", run("go first\nfind empty\nreturn the result"), "find empty");
			assertEquals("Not found", run("set the dontSearch of cd fld \"Scratch\" to true\nfind \"Edd\"\nput the result into r\nset the dontSearch of cd fld \"Scratch\" to false\nreturn r"), "dontSearch field is skipped");
			assertEquals("Eddings", run("find international \"\u00e9dd\"\nreturn the foundText"), "find international ignores diacriticals");
			assertEquals("Eddings|char 16 to 22 of card field 2", run("find \"Edd\"\nselect the foundChunk\nreturn the selectedText & \"|\" & the selectedChunk"), "select the foundChunk");
			assertEquals("char 1 to 34 of card field 2", run("select text of cd fld \"Scratch\"\nreturn the selectedChunk"), "select text of field");
			assertEquals("xxx", run("select word 2 of cd fld \"Scratch\"\nreturn the selectedText"), "select word");
			assertEquals("lpha", run("select char 2 to 5 of cd fld \"Scratch\"\nreturn the selectedText"), "select char range");
			assertEquals("line 1 of card field 2", run("select line 1 to 2 of cd fld \"Scratch\"\nreturn the selectedLine"), "select line range: the first line (HC J-2.3)");
			assertEquals("x|char 8 to 8 of card field 2", run("select char 2 of word 2 of cd fld \"Scratch\"\nreturn the selectedText & \"|\" & the selectedChunk"), "nested chunk select");
			assertEquals("char 4 to 3 of card field 2|", run("select after char 3 of cd fld \"Scratch\"\nreturn the selectedChunk & \"|\" & the selectedText"), "select after");
			assertEquals("|", run("select word 2 of cd fld \"Scratch\"\nselect empty\nreturn the selectedText & \"|\" & the selectedChunk"), "select empty");

			// 第13〜15弾: partNumber / owner / click with modifiers / mouseStillDown / type / create menu / create stack
			run("go stack \""+mainPath+"\"\ngo first");
			//the handlers put unquoted literals (D, S, U): they keep the case they are written in (HC J-2.3 probe Umich Put After Literal)
			run("set the script of cd btn 1 to \"on mouseDown\" & return & \"global gClick\" & return & \"put the shiftKey & D after gClick\" & return & \"end mouseDown\" & return & \"on mouseStillDown\" & return & \"global gClick\" & return & \"put S after gClick\" & return & \"end mouseStillDown\" & return & \"on mouseUp\" & return & \"global gClick\" & return & \"put U after gClick\" & return & \"end mouseUp\"");
			assertEquals("upDSU", run("global gClick\nput empty into gClick\nclick at the loc of cd btn 1\nreturn gClick"), "click at sends mouseDown, mouseStillDown, mouseUp");
			assertEquals("downDSU|up", run("global gClick\nput empty into gClick\nclick at the loc of cd btn 1 with shiftKey\nreturn gClick & \"|\" & the shiftKey"), "click at with shiftKey holds the key during the click only");
			assertEquals("downDSU|up", run("global gClick\nput empty into gClick\nput \"shiftKey\" into k\nclick at the loc of cd btn 1 with k\nreturn gClick & \"|\" & the shiftKey"), "click at with the key in a variable (HyperCard J-2.3 probe H Expr ClickWithVar)");
			assertEquals("upDSU", run("global gClick\nput empty into gClick\nclick at (the left of cd btn 1 + 2 & \",\" & the top of cd btn 1 + 2)\nreturn gClick"), "click at a parenthesised expression with a quoted comma (Blah Blob)");
			assertEquals("downDSU", run("global gClick\nput empty into gClick\nclick at the left of cd btn 1 + 2, the top of cd btn 1 + 2 with shiftKey\nreturn gClick"), "click at x, y with expressions on each side of the comma");
			// a quoted point of names/expressions: HyperCard J-2.3 evaluates each item (Chronicle of Ekan's click at "CharX,CharY")
			assertEquals("upDSU|505,338|504,335", run("global gClick,gEkX,gEkY\nput empty into gClick\nput the left of cd btn 1 + 2 into gEkX\n"+
				"put the top of cd btn 1 + 2 into gEkY\nclick at \"gEkX,gEkY\"\nput gClick into r\nput 505 into gEkX\nput 338 into gEkY\n"+
				"click at \"gEkX,gEkY\"\nput \"|\" & the clickLoc after r\nput 500 into ekx\nclick at \"ekx+4,330+5\"\nreturn r & \"|\" & the clickLoc"),
				"click at a quoted point of variable names and sums");
			// a part shown under lock screen takes the click at its loc (BIKKY流's pseudo menu bar shows a hidden popup and clicks at it)
			assertEquals("upDSU", run("global gClick\nput empty into gClick\nhide cd btn 1\nlock screen\nshow cd btn 1\nclick at the loc of cd btn 1\nunlock screen\nreturn gClick"),
				"click at a part shown under lock screen");
			assertEquals("char 6 to 5 of card field 2", run("put \"hello\" into cd fld \"Scratch\"\nset the lockText of cd fld \"Scratch\" to false\nselect after text of cd fld \"Scratch\"\nreturn the selectedChunk"), "insertion point chunk");
			assertEquals("helloaBc", run("select after text of cd fld \"Scratch\"\ntype \"aBc\"\nreturn cd fld \"Scratch\""), "type keeps case");
			assertEquals("helloaBcXY12", run("put \"XY\" into x\nselect after text of cd fld \"Scratch\"\ntype x\ntype (\"1\" & \"2\")\nreturn cd fld \"Scratch\""), "type evaluates expressions");
			assertEquals("3|1", run("set the partNumber of cd btn 1 to 3\nreturn the partNumber of cd btn \"Run All\" & \"|\" & the number of cd btn \"Run All\""), "set the partNumber");
			assertEquals("1", run("set the partNumber of cd btn \"Run All\" to 1\nreturn the partNumber of cd btn \"Run All\""), "partNumber back to 1");
			{
				//set the partNumber keeps the parts' components in the window (a mouseDown handler that brings its button forward
				//still gets mouseUp: Rescue George UR) and puts them in the new order (part 1 farthest back = highest z index)
				OCard cd = PCARD.pc.stack.curCard;
				OButton runAll = null;
				for(OButton b : cd.btnList) if(b.name.equals("Run All")) runAll = b;
				javax.swing.JComponent before = runAll.getComponent();
				run("set the partNumber of cd btn \"Run All\" to 3");
				assertTrue(runAll.getComponent()==before && before.getParent()==PCARD.pc.mainPane, "set the partNumber keeps the button's component");
				boolean ordered = true;
				int lastZ = Integer.MAX_VALUE;
				for(OObject part : cd.partsList){
					java.awt.Component c = part instanceof OButton ? ((OButton)part).getComponent() : ((OField)part).getComponent();
					if(c==null || c.getParent()!=PCARD.pc.mainPane) continue;
					int z = PCARD.pc.mainPane.getComponentZOrder(c);
					if(z>=lastZ) ordered = false;
					lastZ = z;
				}
				assertTrue(ordered, "set the partNumber restacks the components");
				run("set the partNumber of cd btn \"Run All\" to 1");
			}
			//a built-in command name sent after go reaches the current card by the dynamic path (Rescue George UR: openStack
			//goes to its board card and sends reset, which the card's on reset catches)
			run("set the script of card 2 to \"on reset\" & return & \"global gDynReset\" & return & \"put 1 into gDynReset\" & return & \"end reset\"");
			assertEquals("1", run("global gDynReset\nput empty into gDynReset\ngo card 2\nreset\ngo first\nreturn gDynReset"), "built-in command name by the dynamic path");
			run("set the script of card 2 to empty");
			assertEquals("1|bkgnd id 2001", run("return the number of this background & \"|\" & the owner of this card"), "background number and card owner");
			assertTrue(run("return the owner of cd btn 1").startsWith("ERROR"), "owner is only for cards and windows");
			assertTrue(run("set the style of cd fld 1 to standard").startsWith("ERROR"), "field style standard is refused");
			assertTrue(run("set the sharedHilite of cd btn 1 to true").startsWith("ERROR"), "sharedHilite only on bkgnd buttons");
			assertTrue(run("create menu \"Dup\"\ncreate menu \"Dup\"").startsWith("ERROR"), "creating an existing menu is an error");
			assertEquals("Dyn", run("put \"Dyn\" into x\ncreate menu x\nreturn the name of last menu"), "create menu evaluates its argument");
			run("delete menu \"Dup\"\ndelete menu \"Dyn\"");
			String created = run("create stack \"Created\"\nput the result into r\nreturn r & \"|\" & the short name of this stack & \"|\" & the number of cards");
			assertEquals("|Created|1", created, "create stack makes a one-card stack and goes there");
			assertEquals("Couldn't create stack.", run("create stack \"Created\"\nreturn the result"), "create stack over an existing one fails with the result");
			assertEquals("|Created2", run("go stack \""+mainPath+"\"\ncreate stack \"Created2\" with background 1\nreturn the result & \"|\" & the short name of this stack"), "create stack with background");
			// 1ファイル形式のスタック(.hzb の ZIP、StackBundle): 新しいスタックはファイル。開く、名前、隣のスタック、変更の書き戻し
			assertTrue(StackBundle.isPacked(dir.resolve("Created.hzb").toFile()), "a created stack is a stack file");
			StackBundle.packFolder(other.toFile(), dir.resolve("Packed.hzb").toFile());
			assertEquals("Packed|2", run("go stack \"Packed\"\nreturn the short name of this stack & \"|\" & the number of cards"), "a stack file opens by its name");
			String packedName = run("return the long name of this stack");
			assertTrue(packedName.endsWith(":Packed\"") && !packedName.contains("Open Stacks"), "a stack file's long name is the file's: "+packedName);
			assertEquals("Main", run("go stack \"Main\"\nreturn the short name of this stack"), "a stack beside the stack file is found by name");
			run("go stack \"Packed\"\nset the name of card 1 to \"Zipped\"\ngo stack \""+mainPath+"\"");
			assertTrue(new String(StackSavingTest.entry(dir.resolve("Packed.hzb").toFile(), "_stack.xml"), java.nio.charset.StandardCharsets.UTF_8).contains("Zipped"),
				"leaving a stack file writes its changes into the file");
			assertEquals("Zipped", run("go stack \"Packed\"\nreturn the short name of card 1"), "the change is there when it is opened again");

			// 第17弾: save … as(コピー)、open stack <式>、open <application>、userModify のリセット
			run("go stack \""+mainPath+"\"");
			assertEquals("|Main", run("save this stack as \"Copy1\"\nput the result into r\nreturn r & \"|\" & the short name of this stack"), "save this stack as makes a copy and stays on the current stack");
			assertTrue(StackBundle.isPacked(dir.resolve("Copy1.hzb").toFile()), "the copy exists, a stack file");
			assertTrue(run("save this stack as \"Copy1\"\nreturn the result").startsWith("Couldn't save stack"), "save as over an existing file sets the result");
			assertEquals("", run("put \"Other\" into s\nput \"Copy2\" into d\nsave stack s as d\nreturn the result"), "save stack <expr> as <expr>");
			assertEquals("Copy1|2", run("go stack \"Copy1\"\nreturn the short name of this stack & \"|\" & the number of cards"), "the copy is a complete stack");
			// File > Save a Copy…: doMenu from a script (three dots or the ellipsis), the file dialog replaced by a hook
			run("go stack \""+mainPath+"\"");
			StackSaving.copyChooser = st -> dir.resolve("MenuCopy").toFile();
			assertEquals("|Main", run("doMenu \"Save a Copy...\"\nput the result into r\nreturn r & \"|\" & the short name of this stack"), "doMenu Save a Copy... copies and stays on the stack");
			assertTrue(StackBundle.isPacked(dir.resolve("MenuCopy.hzb").toFile()), "the menu's copy exists");
			StackSaving.copyChooser = st -> dir.resolve("MenuCopy2").toFile();
			assertEquals("", run("set the userLevel to 1\ndoMenu \"Save a Copy\u2026\"\nput the result into r\nset the userLevel to 5\nreturn r"), "doMenu Save a Copy… at the Browsing level");
			assertTrue(StackBundle.isPacked(dir.resolve("MenuCopy2.hzb").toFile()), "the second copy exists");
			StackSaving.copyChooser = null;
			final boolean[] enabled = new boolean[2];
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				GMenu.updateAuthoringMenus();
				javax.swing.JMenuItem shown = GMenu.searchMenuItem(PCARD.pc.getJMenuBar(), "File", "Save a Copy…");
				javax.swing.JMenuItem model = GMenu.searchMenuItem(PCARD.pc.menu.mb, "File", "Save a Copy…");
				enabled[0] = shown!=null && shown.isEnabled(); enabled[1] = model!=null && model.isEnabled();
			});
			assertEquals("true|true", enabled[0]+"|"+enabled[1], "Save a Copy… is enabled for a folder stack");
			assertEquals("|Main", run("put \"Main\" into p\nopen stack p\nreturn the result & \"|\" & the short name of this stack"), "open stack evaluates its argument and the result is empty");
			assertEquals("No such stack.", run("open stack \"Nope\"\nreturn the result"), "open stack of a missing stack");
			assertEquals("true|false", run("set the userModify to true\nput the userModify into u\ngo stack \"Other\"\nreturn u & \"|\" & the userModify"), "userModify resets when the stack changes");
			assertTrue(run("open \"NoSuchApp12345\"\nreturn the result").startsWith("Couldn't open application"), "open of a missing application sets the result");

			// 第18弾: visual effect のキュー/構文、show all|marked|N cards、lockMessages 維持、menuBar/titleBar
			run("go stack \""+mainPath+"\"\ngo first");
			assertEquals("2", run("visual effect shrink to top to grey\nvisual effect stretch from top to card\nreturn the number of items of (\"a,b\")"), "two visual effects queue without error");
			assertEquals("2", Integer.toString(TTalk.pendingVisuals.size()), "both effects are pending until go");
			assertEquals("Reference", run("go next card\nreturn the short name of this card"), "go plays the queued effects");
			assertEquals("0", Integer.toString(TTalk.pendingVisuals.size()), "the queue is consumed by go");
			assertEquals("ok", run("visual effect dissolve slow to black\nvisual dissolve slowly to black\nvisual effect dissolve very slowly to black\nvisual effect dissolve to black slow\nvisual effect stretch from top to card\nvisual effect zoom open very fast to black\ngo next\nreturn \"ok\""), "speed/to image in either order, slowly, to card");
			assertTrue(run("visual effect dissolve banana").startsWith("ERROR"), "a stray token after a visual effect is an error");
			// HyperZebra の追加効果(fade/mosaic/blur/block dissolve/radial wipe/circle/cross zoom/page turn)
			String[][] extra = {{"fade","28"},{"cross dissolve","28"},{"crossfade","28"},{"mosaic","29"},{"pixelate","29"},{"blur","30"},
				{"block dissolve","31"},{"radial wipe","32"},{"clock wipe","32"},{"circle open","33"},{"circle close","34"},
				{"cross zoom","35"},{"page turn","36"},{"page turn left","36"},{"page curl right","37"}};
			for(String[] e : extra){
				int mode = TUtil.getVisualMode(new java.util.ArrayList<String>(java.util.Arrays.asList((e[0]+" very slowly to black").split(" "))), 0, 99);
				assertEquals(e[1]+"|1|5", (mode&0xFF)+"|"+(mode>>8&0xFF)+"|"+(mode>>16&0xFF), "visual effect "+e[0]+" very slowly to black");
			}
			//視覚効果の確認ウインドウ(ボタン情報の「視覚効果…」)が示す行は、その効果・速さ・画面のとおりに解釈される
			for(int effect=0; effect<GVisualEffectWindow.EFFECTS.length; effect++) for(int speed=1; speed<=5; speed++) for(int to=0; to<=4; to++){
				String shown = GVisualEffectWindow.scriptLine(effect, speed, to);
				java.util.ArrayList<String> words = new java.util.ArrayList<String>(java.util.Arrays.asList(shown.split(" ")));
				int mode = TUtil.getVisualMode(words, 2, words.size()-1);
				assertEquals(effect+"|"+to+"|"+speed, (mode&0xFF)+"|"+(mode>>8&0xFF)+"|"+(mode>>16&0xFF), shown);
			}
			assertEquals("ok", run("visual effect page turn right fast\nvisual fade to white\nvisual effect mosaic slowly\ngo next\nput \"blur\" into e\nvisual effect e\ngo prev\nreturn \"ok\""), "the extra effects play with go (also from a variable)");
			assertTrue(run("visual effect page fold").startsWith("ERROR"), "an unknown extra effect is an error");
			//既存のスタックの変数名が追加の効果名と同じでも、変数の値が効果になる(HyperCard と同じ)
			for(String name : new String[]{"fade","page","blur","circle","block","clock","cross","mosaic","turn"}){
				TTalk.pendingVisuals.clear();
				run("put \"iris open\" into "+name+"\nvisual effect "+name);
				assertEquals("6", TTalk.pendingVisuals.isEmpty() ? "none" : Integer.toString(TTalk.pendingVisuals.get(0).effect()), "a variable named "+name+" holding an effect");
				TTalk.pendingVisuals.clear();
			}
			TTalk.pendingVisuals.clear();
			run("visual effect page turn right slowly\nvisual effect cross zoom\nvisual fade to black");
			StringBuilder modes = new StringBuilder();
			for(CardVisualEffect v : TTalk.pendingVisuals) modes.append(v.effect()).append(',').append(v.target()).append(',').append(v.speed()).append(' ');
			assertEquals("37,0,4 35,0,3 28,1,3 ", modes.toString(), "the extra effect names in a script, with no variables of those names");
			TTalk.pendingVisuals.clear();
			run("put \"wipe\" into page\nvisual effect page left");
			assertEquals("12", TTalk.pendingVisuals.isEmpty() ? "none" : Integer.toString(TTalk.pendingVisuals.get(0).effect()), "a variable named page followed by a direction");
			TTalk.pendingVisuals.clear();
			{
				int w = 40, h = 30; int[] o = new int[w*h], n = new int[w*h], f = new int[w*h];
				for(int i=0; i<o.length; i++){ o[i] = 0x102030 + (i%7); n[i] = 0xF0E0D0 - (i%5); }
				VEffect.pageTurn(o, n, f, w, h, 0, true);
				assertTrue(java.util.Arrays.equals(o, f), "page turn starts with the old card");
				VEffect.pageTurn(o, n, f, w, h, 1, false);
				assertTrue(java.util.Arrays.equals(n, f), "page turn ends with the new card");
				VEffect.pageTurn(o, n, f, w, h, 0.5, true);
				assertTrue(!java.util.Arrays.equals(o, f) && !java.util.Arrays.equals(n, f), "page turn midway shows the curl");
				int[] g = new int[1];
				VEffect.mix(new int[]{0x000000}, new int[]{0xFFFFFF}, g, 0.5);
				assertEquals("7f7f7f", Integer.toHexString(g[0]), "fade mixes each colour");
				int[] p = {0x000000, 0xFFFFFF, 0x000000, 0xFFFFFF}, q = new int[4];
				VEffect.pixelate(p, q, 2, 2, 2);
				assertEquals("7f7f7f", Integer.toHexString(q[3]), "mosaic averages a block");
			}
			assertEquals("1", run("lock screen\nunlock screen with dissolve slowly to inverse\nreturn 1"), "unlock screen with an effect");
			assertEquals("Reference", run("go card 2\nshow all cards\nreturn the short name of this card"), "show all cards cycles and returns to the starting card");
			assertEquals("Reference", run("go card 1\nshow 1 cards\nreturn the short name of this card"), "show N cards ends N cards ahead");
			assertEquals("Probe", run("put 1 into n\nshow n cards\nreturn the short name of this card"), "show <expr> cards");
			assertEquals("Probe", run("unmark all cards\nmark card 2\ngo card 1\nshow marked cards\nreturn the short name of this card"), "show marked cards");
			assertEquals("true", run("lock messages\nshow all cards\nreturn the lockMessages"), "show all cards keeps lockMessages true");
			assertEquals("false", run("unlock messages\nshow all cards\nreturn the lockMessages"), "show all cards keeps lockMessages false");
			assertEquals("false|true", run("hide menuBar\nlock screen\nshow menuBar\nput the visible of menuBar into v\nunlock screen\nreturn v & \"|\" & the visible of menuBar"), "show menuBar waits for unlock screen");
			assertEquals("100,100", run("show cd fld \"Scratch\" at 100,100\nreturn the loc of cd fld \"Scratch\""), "show <object with quoted name> at point");

			// 第20弾: キーボードコマンドはメッセージ(同名ハンドラが捕まえる)、捕まえられなければ組み込み動作。Robotは使わない
			run("go stack \""+mainPath+"\"\ngo first");
			run("set the script of this card to \"on keyDown k\" & return & \"global gKey\" & return & \"put k after gKey\" & return & \"pass keyDown\" & return & \"end keyDown\" & return & \"on controlKey n\" & return & \"global gKey\" & return & \"put C & n after gKey\" & return & \"end controlKey\" & return & \"on returnKey\" & return & \"global gKey\" & return & \"put RK after gKey\" & return & \"end returnKey\" & return & \"on arrowKey d\" & return & \"global gKey\" & return & \"put A & d after gKey\" & return & \"pass arrowKey\" & return & \"end arrowKey\" & return & \"on functionKey n\" & return & \"global gKey\" & return & \"put F & n after gKey\" & return & \"end functionKey\"");
			assertEquals("aA|xyaA", run("global gKey\nput empty into gKey\nput \"xy\" into cd fld \"Scratch\"\nselect after text of cd fld \"Scratch\"\nkeyDown \"a\"\nkeyDown \"A\"\nreturn gKey & \"|\" & cd fld \"Scratch\""), "keyDown reaches the handler with the exact character and, when passed, types it");
			assertEquals("abc", run("global gKey\nput empty into gKey\nselect empty\nkeyDown \"abc\"\nreturn gKey"), "keyDown takes a string (HyperCard J-2.3 types all of it)");
			assertTrue(run("keyDown empty").startsWith("ERROR"), "keyDown needs a character");
			assertEquals("C3", run("global gKey\nput empty into gKey\ncontrolKey 3\nreturn gKey"), "controlKey N is a message to the card (no OS key press)");
			assertEquals("RK", run("global gKey\nput empty into gKey\nreturnKey\nreturn gKey"), "returnKey is trapped by the card handler and runs once");
			assertEquals("F15", run("global gKey\nput empty into gKey\nfunctionKey 15\nreturn gKey"), "functionKey");
			//末尾のreturnは行数に数えない(HyperCard)ので、文字数で確かめる
			assertEquals("3", run("put \"L1\" into cd fld \"Scratch\"\nselect after text of cd fld \"Scratch\"\nreturnInField\nreturn the number of chars of cd fld \"Scratch\""), "returnInField inserts a return (not Enter on the OS)");
			assertEquals("card field 1", run("select after text of cd fld \"Scratch\"\ntabKey\nreturn the selectedField"), "tabKey moves to the next field");
			assertEquals("char 2 to 1 of card field 2|Probe", run("set the textArrows to true\nput \"abc\" into cd fld \"Scratch\"\nselect before text of cd fld \"Scratch\"\narrowKey right\nreturn the selectedChunk & \"|\" & the short name of this card"), "textArrows true moves the insertion point instead of the card");
			assertEquals("Aright", run("global gKey\nput empty into gKey\nset the textArrows to false\nselect empty\narrowKey right\nreturn gKey"), "arrowKey reaches the handler; passed → navigation");
			assertEquals("Reference", waitForCard("Reference"), "the passed arrowKey moved to the next card (queued go)");
			run("go first");
			run("put \"right\" into k\narrowKey k");
			assertEquals("Reference", waitForCard("Reference"), "arrowKey with the direction in a variable (HyperCard J-2.3)");
			run("go first");
			run("set the script of this card to \"on tabKey\" & return & \"global gKey\" & return & \"put 1 after gKey\" & return & \"end tabKey\"");
			// the selectedField names the field of an insertion point too (HyperCard J-2.3 / 2.4): it stays in Scratch (card field 2)
			assertEquals("1|card field 2", run("global gKey\nput empty into gKey\nselect after text of cd fld \"Scratch\"\ntabKey\nreturn gKey & \"|\" & the selectedField"), "a trapped tabKey does not move the focus");
			run("set the script of this card to empty");
			assertTrue(run("functionKey 16").startsWith("ERROR"), "functionKey range is 1..15");

			// 第21弾: doMenu の2引数/without dialog/with、カスタムメニューの doMenu → menuMessage、copy template/request/reply/send to program、do … as
			run("go stack \""+mainPath+"\"\ngo first");
			run("create menu \"Test\"\nput \"Foo,Bar\" into menu \"Test\" with menuMsg \"put F after gMenu,put B after gMenu\"");
			run("global gMenu\nput empty into gMenu\ndoMenu \"Foo\"\ndoMenu \"Bar\", \"Test\"");
			waitIdle();
			assertEquals("FB", global("gMenu"), "doMenu runs a custom item's menuMessage (1- and 2-argument forms)");
			assertTrue(run("doMenu \"Nope\", \"Test\"").startsWith("ERROR"), "doMenu of a missing item is an error");
			assertTrue(run("doMenu \"Foo\", \"NoMenu\"").startsWith("ERROR"), "doMenu of a missing menu is an error");
			run("doMenu \"Next\", \"Go\" without dialog");
			assertEquals("Reference", waitForCard("Reference"), "doMenu item,menu with an English menu name and without dialog");
			run("doMenu \"Prev\" with shiftKey");
			assertEquals("Probe", waitForCard("Probe"), "doMenu with modifier keys");
			// カスタムメニューの選択はまず doMenu メッセージ: on doMenu で捕まえれば menuMessage は実行されない
			run("set the script of this card to \"on doMenu i,m\" & return & \"global gMenu\" & return & \"put T & i & m after gMenu\" & return & \"end doMenu\"");
			run("global gMenu\nput empty into gMenu");
			TTalk.CallMessage("doMenu", new String[]{"Foo","Test"}, PCARD.pc.stack.curCard); //ユーザーの選択と同じ経路
			waitIdle();
			assertEquals("TFooTest", global("gMenu"), "a doMenu handler overrides the menuMessage");
			run("set the script of this card to empty\nglobal gMenu\nput empty into gMenu");
			TTalk.CallMessage("doMenu", new String[]{"Foo","Test"}, PCARD.pc.stack.curCard);
			waitIdle();
			assertEquals("F", global("gMenu"), "without a handler the menuMessage runs");
			run("delete menu \"Test\"");
			assertEquals("Can't copy template.", run("copy template \"X\" to stack \"Y\"\nreturn the result"), "copy template sets the result");
			assertEquals("2|", run("request \"1+1\" from program \"HyperCard\"\nreturn it & \"|\" & the result"), "request from this program evaluates locally into it");
			assertEquals("|No such program", run("request \"1+1\" from program \"Finder\"\nreturn it & \"|\" & the result"), "request from another program");
			assertEquals("|No current Apple event", run("request appleEvent data\nreturn it & \"|\" & the result"), "request appleEvent");
			assertEquals("No current Apple event", run("reply \"x\"\nreturn the result"), "reply outside an Apple event");
			assertEquals("Reference", run("go first\nsend \"go next\" to this program\nreturn the short name of this card"), "send to this program goes to the current card");
			assertEquals("No such program", run("send \"beep\" to program \"Finder\" without reply\nreturn the result"), "send to another program");
			assertEquals("5", run("do \"put 5 into zz\" as HyperTalk\nreturn zz"), "do … as HyperTalk");
			assertTrue(run("do \"x\" as Frobnicate").startsWith("ERROR"), "unknown scripting language");
			if(System.getProperty("os.name","").toLowerCase().contains("mac"))
				assertEquals("2", run("do \"return 1+1\" as AppleScript\nreturn the result"), "do … as AppleScript");

			// 第22弾: print / open printing / close printing / print properties(印刷は dryRun で紙には出さない)
			Printing.dryRun = true;
			run("go stack \""+mainPath+"\"\ngo first");
			assertEquals("0,0,0,0|10", run("return the printMargins & \"|\" & the printTextSize"), "print property defaults");
			assertEquals("18|10,10,10,10|center", run("set the printTextSize to 18\nset the printMargins to 10,10,10,10\nset the printTextAlign to center\nreturn the printTextSize & \"|\" & the printMargins & \"|\" & the printTextAlign"), "print properties are validated and stored");
			assertTrue(run("set the printTextSize to \"banana\"").startsWith("ERROR"), "printTextSize needs a positive integer");
			assertTrue(run("set the printMargins to \"banana\"").startsWith("ERROR"), "printMargins needs four integers");
			assertTrue(run("set the printTextAlign to banana").startsWith("ERROR"), "printTextAlign needs left/center/right");
			assertEquals("|Probe", run("print card\nreturn the result & \"|\" & the short name of this card"), "print card");
			assertEquals("1", Integer.toString(Printing.lastJob.size()), "print card makes one page");
			{ // the card is drawn at the print resolution (printDpi / 72 pixels per point) and laid on the paper at its 72 dpi size
				int savedDpi = PrintSettings.printDpi;
				try{
					PrintSettings.printDpi = 72; run("print card");
					Printing.ImagePage low = (Printing.ImagePage)Printing.lastJob.get(0);
					PrintSettings.printDpi = 288; run("print card");
					Printing.ImagePage high = (Printing.ImagePage)Printing.lastJob.get(0);
					assertEquals(Integer.toString(Printing.pixelsPerPoint()), Integer.toString(high.pixelsPerPoint), "288 dpi = 4 pixels per point");
					assertEquals(Integer.toString(low.image.getWidth()*high.pixelsPerPoint/low.pixelsPerPoint), Integer.toString(high.image.getWidth()), "the high-resolution capture is proportionally larger");
					assertEquals(Double.toString(low.pointWidth()), Double.toString(high.pointWidth()), "the same size on paper");
					run("print card from 0,0 to 100,50");
					Printing.ImagePage part = (Printing.ImagePage)Printing.lastJob.get(0);
					assertEquals("100.0x50.0", part.pointWidth()+"x"+part.pointHeight(), "print card from/to takes the part in card coordinates");
				}finally{ PrintSettings.printDpi = savedDpi; }
			}
			assertEquals("", run("print card from 0,0 to 100,100\nreturn the result"), "print card from/to");
			assertEquals("|Probe", run("print last card\nreturn the result & \"|\" & the short name of this card"), "print another card returns to the current card");
			assertEquals("No such card.", run("print card 99\nreturn the result"), "print of a missing card sets the result");
			assertEquals("", run("open printing\nprint card 1\nprint card 2\nclose printing\nreturn the result"), "open/close printing");
			assertEquals("2", Integer.toString(Printing.lastJob.size()), "open printing collects pages into one job");
			assertEquals("", run("print all cards\nreturn the result"), "print all cards");
			assertEquals("2", Integer.toString(Printing.lastJob.size()), "print all cards prints every card");
			assertEquals("", run("unmark all cards\nmark card 2\nprint marked cards\nreturn the result"), "print marked cards");
			assertEquals("1", Integer.toString(Printing.lastJob.size()), "print marked cards prints only marked cards");
			assertEquals("", run("print 67 mod 13 cards\nreturn the result"), "print <expr> cards");
			assertEquals("", run("put \"hello\" into cd fld \"Scratch\"\nprint cd fld \"Scratch\"\nreturn the result"), "print field");
			assertTrue(Printing.lastJob.get(0) instanceof Printing.TextPage, "print field makes a text page");
			assertEquals("", run("print cd fld \"Scratch\" & return & \"more\"\nreturn the result"), "print expression");
			assertEquals("Couldn't open that application.", run("print \"Nope.txt\" with \"NoSuchApp999\"\nreturn the result"), "print with a missing application");
			assertEquals("Can't print report.", run("open report printing\nreturn the result"), "open report printing is reported via the result");

			// 第23弾: selectedLoc/selectedField/selectedText|Line of, selectedButton, value の文脈, charToNum, memory functions
			assertEquals("card field 2|ello|line 1 of card field 2", run("put \"hello world\" into cd fld \"Scratch\"\nselect char 2 to 5 of cd fld \"Scratch\"\nreturn the selectedField & \"|\" & the selectedText of cd fld \"Scratch\" & \"|\" & the selectedLine of cd fld \"Scratch\""), "selectedField/selectedText of/selectedLine of");
			String loc = run("select char 2 to 5 of cd fld \"Scratch\"\nreturn the selectedLoc");
			assertTrue(loc.matches("\\d+,\\d+"), "selectedLoc is a point: "+loc);
			String caretLoc = run("select after char 3 of cd fld \"Scratch\"\nreturn the selectedLoc");
			assertTrue(caretLoc.matches("\\d+,\\d+") && !caretLoc.equals(loc), "selectedLoc of an insertion point is its left,bottom: "+caretLoc);
			assertEquals("5|3+2|5", run("return value(\"3+2\") & \"|\" & (the value of \"3\" & \"+2\") & \"|\" & the value of (\"3\" & \"+2\")"), "value precedence");
			run("set the script of cd btn 1 to \"on probeVal\" & return & \"return value(\" & quote & \"the id of me\" & quote & \") & comma & value(\" & quote & \"the id of the target\" & quote & \")\" & return & \"end probeVal\"");
			String ids = run("send \"probeVal\" to cd btn 1\nreturn the result");
            assertEquals(run("return the id of cd btn 1 & comma & the id of cd btn 1"), ids, "value() keeps me and the target");
			run("set the script of cd btn 1 to empty");
			assertEquals("65", run("return charToNum(\"A\")"), "charToNum");
			assertEquals("65", run("return charToNum(\"ABC\")"), "charToNum uses the first character (real HyperCard behaviour)");
			assertEquals("[card button 1]", "["+run("set the family of cd btn 1 to 1\nset the hilite of cd btn 1 to true\nreturn the selectedButton of family 1")+"]", "selectedButton of family");
			run("set the hilite of cd btn 1 to false\nset the family of cd btn 1 to 0");
			assertEquals("true|true|true", run("return (the stackSpace > 0) & \"|\" & (the heapSpace > 0) & \"|\" & (the diskSpace > 0)"), "memory/disk functions are positive");
			assertTrue(run("return the windows").contains("Main"), "the windows lists the stack window");
			assertTrue(run("return the programs").startsWith(HZ.AppName), "the programs starts with this program");

			// 第24弾: 保護/実行環境プロパティを実際の動作に接続
			run("go stack \""+mainPath+"\"\ngo first");
			assertEquals("", run("return the stacksInUse"), "stacksInUse is empty with no using stacks (Home excluded)");
			TTalk.CallMessage("start using stack \""+other+"\"", "", null, false, true);
			waitIdle();
			assertEquals(java.text.Normalizer.normalize(TTalk.macStackPath(other.toFile().getCanonicalPath()), java.text.Normalizer.Form.NFC), run("return the stacksInUse"),
				"stacksInUse lists the using stack's path, a Mac path as the stacks gives");
			// ハンドラは Home より前に、使用中のスタックで受け取られる(以前は一覧の先頭の Home で探索が止まり届かなかった)
			OStack lib = null;
			for(OStack u : PCARD.pc.stack.usingStacks) if(u!=null && u!=HZ.home && u.path!=null && u.path.contains("Other")) lib = u;
			assertTrue(lib!=null, "the using stack is in the list");
			if(lib!=null){
				assertTrue(PCARD.pc.stack.usingStacks.indexOf(lib) < PCARD.pc.stack.usingStacks.indexOf(HZ.home) || !PCARD.pc.stack.usingStacks.contains(HZ.home),
					"a stack in use comes before Home in the message path");
				lib.setScript("on libPing\nreturn \"pong\"\nend libPing\nfunction libTwice x\nreturn x*2\nend libTwice");
				assertEquals("pong", run("libPing\nreturn the result"), "a message handler of a stack in use is reached");
				assertEquals("14", run("return libTwice(7)"), "a function handler of a stack in use is reached");
			}
			TTalk.CallMessage("stop using stack \""+other+"\"", "", null, false, true);
			waitIdle();
			assertEquals("", run("return the stacksInUse"), "stop using removes it");
			// the rect of the card window: グローバル座標のカード表示部分(以前は常に 0,0,0,0 で、Slot Machine はそれで窓を潰していた)
			String cwRect = run("return the rect of the card window");
			String[] cw = cwRect.split(",");
			assertTrue(cw.length==4 && Integer.parseInt(cw[2])>Integer.parseInt(cw[0]) && Integer.parseInt(cw[3])>Integer.parseInt(cw[1]), "the rect of the card window is a real rectangle: "+cwRect);
			assertEquals(cw[0]+","+cw[1], run("return the loc of card window"), "the loc of a window is its top-left corner");
			assertEquals(Integer.toString(Integer.parseInt(cw[2])-Integer.parseInt(cw[0])), run("return the width of the card window"), "the width of the card window");
			int cwLeft = Integer.parseInt(cw[0])+10, cwTop = Integer.parseInt(cw[1])+6;
			run("set the rect of the card window to "+cwLeft+","+cwTop+","+(cwLeft+300)+","+(cwTop+200));
			Thread.sleep(300);
			//the width is a multiple of 16 in HyperCard 2.4 (300 -> 304)
			assertEquals(cwLeft+","+cwTop+","+(cwLeft+304)+","+(cwTop+200), run("return the rect of the card window"), "set the rect of the card window moves and sizes the shown part");
			run("set the rect of the card window to "+cwRect);
			Thread.sleep(300);
			assertEquals(cwRect, run("return the rect of the card window"), "the card window is back");
			// 位置・大きさ以外のプロパティは従来どおり(値を数値として読まない: LUTIA / CarChaser の set zoomed of cd window to true)
			String zoomed = run("set zoomed of cd window to true\nset the zoomed of the card window to false\nreturn \"ok\"");
			assertEquals("ok", zoomed, "set the zoomed of the card window is not a geometry property");
			// show/hide the message box ("the" 付き。DispPICT Stack)
			assertEquals("true", run("show the message box\nreturn the visible of msg"), "show the message box");
			assertEquals("false", run("hide the message box\nreturn the visible of the message box"), "hide the message box");
			//HyperCard J-2.3 brings an integer into 1..5 (0 → 1, 6 → 5) and refuses what is no integer
			assertEquals("1|5", run("set the userLevel to 0\nput the userLevel into r\nset the userLevel to 6\nreturn r & \"|\" & the userLevel"), "userLevel is brought into 1..5");
			assertTrue(run("set the userLevel to \"abc\"").startsWith("ERROR") && run("set the userLevel to 2.7").startsWith("ERROR"), "userLevel must be an integer");
			run("set the userLevel to 5");
			assertTrue(run("set the userLevel to 2\nset the editBkgnd to true").startsWith("ERROR"), "editBkgnd needs userLevel 3");
			run("set the userLevel to 5\nset the editBkgnd to false");
			assertTrue(run("set the userModify to \"banana\"").startsWith("ERROR"), "userModify is boolean");
			assertEquals("true|true", run("set the userModify of this stack to true\nreturn the userModify & \"|\" & the userModify of this stack"), "userModify of this stack");
			assertTrue(run("set the powerKeys to banana").startsWith("ERROR"), "powerKeys is boolean");
			assertTrue(run("set the cantPeek of this stack to true\nedit script of cd btn 1").startsWith("ERROR"), "cantPeek blocks edit script");
			run("set the cantPeek of this stack to false");
			// cantAbort: Command-. の入口が無視する
			run("set the cantAbort of this stack to true");
			TTalk.stop = false; TTalk.requestUserAbort();
			assertEquals("false", Boolean.toString(TTalk.stop), "cantAbort ignores the abort request");
			run("set the cantAbort of this stack to false");
			TTalk.requestUserAbort();
			assertEquals("true", Boolean.toString(TTalk.stop), "abort works when cantAbort is false");
			TTalk.stop = false;
			// lockErrorDialogs → errorDialog メッセージ
			run("set the script of this card to \"on errorDialog what\" & return & \"global gErr\" & return & \"put what into gErr\" & return & \"end errorDialog\" & return & \"on probeErr\" & return & \"set lockErrorDialogs to true\" & return & \"put 5 into cd fld \" & quote & \"NoSuchField\" & quote & return & \"end probeErr\"");
			run("global gErr\nput empty into gErr\nsend probeErr to this card");
			TTalk.stop = false;
			assertTrue(global("gErr").contains("NoSuchField"), "lockErrorDialogs sends errorDialog with the error text: "+global("gErr"));
			run("set the script of this card to empty");
			TTalk.lockErrorDialogs = true; //テストではダイアログを出さない
			// lockRecent: 履歴に記録しない
			int recentBefore = PCARD.pc.stack.recentCardId();
			run("lock recent\ngo next\ngo prev\nunlock recent");
			assertEquals(Integer.toString(recentBefore), Integer.toString(PCARD.pc.stack.recentCardId()), "lock recent keeps the recent history unchanged");
			// 68K XCMD が thePort(カードウインドウ)に描いた絵はカードの上に見える(UxFlash の InvertRect)
			run("go first");
			byte[] invert = {(byte)0x48,(byte)0x7a,0x00,0x06,(byte)0xa8,(byte)0xa4,0x4e,0x75, 0,10,0,10,0,50,0,50}; // pea rect(pc); _InvertRect; rts; rect 10,10,50,50
			CardWindow68k.cardRedrawn();
			Xcmd68k.execute(invert, new String[0], StackTextEncoding.ROMAN, PCARD.pc.stack);
			java.awt.image.BufferedImage drawn = CardWindow68k.overlay;
			assertTrue(drawn!=null && (drawn.getRGB(20,20)>>>24)==0xff && (drawn.getRGB(20,20)&0xffffff)==0x000000, "InvertRect from an XCMD shows the inverted (black) card pixels over the card");
			assertTrue(drawn!=null && (drawn.getRGB(60,60)>>>24)==0, "pixels the XCMD did not touch stay transparent");
			run("go next");
			assertTrue(CardWindow68k.overlay==null, "going to another card drops what the external drew");
			// スタックを閉じたときも消える(G'S LAIR を最初のカードで閉じると ColorizeHC のタイトル絵が次に開いたスタックに残った)
			Xcmd68k.execute(invert, new String[0], StackTextEncoding.ROMAN, PCARD.pc.stack);
			assertTrue(CardWindow68k.overlay!=null, "the XCMD drew over this card again");
			CardWindow68k.stackClosing(new OStack(PCARD.pc));
			assertTrue(CardWindow68k.overlay!=null, "closing another stack keeps what this stack's external drew");
			CardWindow68k.stackClosing(PCARD.pc.stack);
			assertTrue(CardWindow68k.overlay==null, "closing the stack drops what its external drew over the card");
			// autoHilite=falseのラジオボタン/チェックボックスはクリックしてもハイライトが変わらない。
			// mouseUpの先頭で点いているボタンを調べるスクリプトでも、autoHilite=trueのときだけ反転する。
			run("go first\ncreate button\nset the name of last cd btn to \"RadioA\"\nset the style of cd btn \"RadioA\" to radio\nset the autoHilite of cd btn \"RadioA\" to false\nset the hilite of cd btn \"RadioA\" to true\n"
				+"create button\nset the name of last cd btn to \"RadioB\"\nset the style of cd btn \"RadioB\" to radio\nset the autoHilite of cd btn \"RadioB\" to false\nset the rect of cd btn \"RadioB\" to 10,10,100,30\n"
				+"set the script of cd btn \"RadioB\" to \"on mouseUp\" & return & \"global gWas\" & return & \"put empty into gWas\" & return & \"repeat with i = 1 to the number of cd btns\" & return & \"if the hilite of cd btn i then put i after gWas\" & return & \"end repeat\" & return & \"set the hilite of me to true\" & return & \"end mouseUp\"\n"
				+"create button\nset the name of last cd btn to \"CheckC\"\nset the style of cd btn \"CheckC\" to checkbox\nset the rect of cd btn \"CheckC\" to 10,40,100,60");
			waitIdle();
			OButton radioA = PCARD.pc.stack.curCard.GetBtn("RadioA"), radioB = PCARD.pc.stack.curCard.GetBtn("RadioB"), checkC = PCARD.pc.stack.curCard.GetBtn("CheckC");
			String litBefore = run("put empty into x\nrepeat with i = 1 to the number of cd btns\nif the hilite of cd btn i then put i after x\nend repeat\nreturn x");
			javax.swing.SwingUtilities.invokeAndWait(() -> radioB.radio.doClick());
			waitIdle();
			assertEquals(litBefore, global("gWas"), "mouseUp of an autoHilite=false radio sees the hilites as they were before the click");
			assertEquals("true|true", radioA.getHilite()+"|"+radioB.getHilite(), "the script alone changes the hilite (family 0 leaves the other radio on)");
			javax.swing.SwingUtilities.invokeAndWait(() -> radioA.radio.doClick());
			waitIdle();
			assertEquals("true", Boolean.toString(radioA.getHilite()), "clicking an autoHilite=false radio does not toggle it off");
			javax.swing.SwingUtilities.invokeAndWait(() -> checkC.chkbox.doClick());
			waitIdle();
			assertEquals("true", Boolean.toString(checkC.getHilite()), "an autoHilite=true checkbox toggles on click");
			javax.swing.SwingUtilities.invokeAndWait(() -> checkC.chkbox.doClick());
			waitIdle();
			assertEquals("false", Boolean.toString(checkC.getHilite()), "and toggles back");
			// 押している間は動かさなくても mouseStillDown が続けて届く(HyperCard)。ラジオボタン/チェックボックスも同じ
			// (UFO の石は on mouseStillDown で投げるラジオボタン、家計簿のスクロール矢印は押したままの透明ボタン)
			run("create button\nset the name of last cd btn to \"HoldD\"\nset the style of cd btn \"HoldD\" to transparent\nset the rect of cd btn \"HoldD\" to 10,70,100,90\n"
				+"global gHold\nput empty into gHold\nrepeat with b = 1 to 3\nset the script of cd btn (item b of \"RadioB,CheckC,HoldD\") to \"on mouseStillDown\" & return & \"global gHold\" & return & \"add 1 to item \" & b & \" of gHold\" & return & \"end mouseStillDown\"\nend repeat");
			waitIdle();
			OButton holdD = PCARD.pc.stack.curCard.GetBtn("HoldD");
			for(java.awt.Component c : new java.awt.Component[]{radioB.radio, checkC.chkbox, holdD.getComponent()}){
				javax.swing.SwingUtilities.invokeAndWait(() -> c.dispatchEvent(new java.awt.event.MouseEvent(c, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1)));
				Thread.sleep(400); //held still: no drag events
				javax.swing.SwingUtilities.invokeAndWait(() -> c.dispatchEvent(new java.awt.event.MouseEvent(c, java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1)));
				waitIdle();
			}
			String[] holdCounts = global("gHold").split(",", -1);
			assertTrue(holdCounts.length==3, "every held button got mouseStillDown: "+global("gHold"));
			for(String n : holdCounts) assertTrue(!n.isEmpty() && Integer.parseInt(n)>1, "a button held still gets mouseStillDown over and over: "+global("gHold"));
			String holdAfter = global("gHold");
			Thread.sleep(300);
			assertEquals(holdAfter, global("gHold"), "no mouseStillDown after the release");
			run("delete cd btn \"HoldD\"");
			// フィールドはロックしたもの(lockText)だけが押している間 mouseStillDown を受ける。ロックしていないフィールドは編集中で何も受けない
			run("create field\nset the name of last cd fld to \"HoldL\"\nset the rect of cd fld \"HoldL\" to 120,10,220,60\nset the lockText of cd fld \"HoldL\" to true\n"
				+"create field\nset the name of last cd fld to \"HoldU\"\nset the rect of cd fld \"HoldU\" to 120,70,220,120\nset the lockText of cd fld \"HoldU\" to false\n"
				+"global gHoldF\nput \"0,0\" into gHoldF\nrepeat with b = 1 to 2\nset the script of cd fld (item b of \"HoldL,HoldU\") to \"on mouseStillDown\" & return & \"global gHoldF\" & return & \"add 1 to item \" & b & \" of gHoldF\" & return & \"end mouseStillDown\"\nend repeat");
			waitIdle();
			for(String name : new String[]{"HoldL", "HoldU"}){
				java.awt.Component c = PCARD.pc.stack.curCard.GetFld(name).fld;
				javax.swing.SwingUtilities.invokeAndWait(() -> c.dispatchEvent(new java.awt.event.MouseEvent(c, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1)));
				Thread.sleep(400); //held still
				javax.swing.SwingUtilities.invokeAndWait(() -> c.dispatchEvent(new java.awt.event.MouseEvent(c, java.awt.event.MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 9, 9, 0, false, java.awt.event.MouseEvent.BUTTON1)));
				Thread.sleep(100);
				javax.swing.SwingUtilities.invokeAndWait(() -> c.dispatchEvent(new java.awt.event.MouseEvent(c, java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 9, 9, 1, false, java.awt.event.MouseEvent.BUTTON1)));
				waitIdle();
			}
			String[] fieldHolds = global("gHoldF").split(",", -1);
			assertTrue(Integer.parseInt(fieldHolds[0])>1, "a locked field held still gets mouseStillDown over and over: "+global("gHoldF"));
			assertEquals("0", fieldHolds[1], "an unlocked field gets no mouseStillDown, held or dragged");
			run("delete cd fld \"HoldL\"\ndelete cd fld \"HoldU\"");
			// ロックしていないフィールドのクリック・ダブルクリックは編集で、mouseDown/mouseUp/mouseDoubleClick も届かない
			// (HyperCard J-2.3 を 68K VM で実測。Command クリックでも同じ)
			run("create field\nset the name of last cd fld to \"ClickU\"\nset the rect of cd fld \"ClickU\" to 120,70,220,120\nset the lockText of cd fld \"ClickU\" to false\n"
				+"global gClickU\nput empty into gClickU\nput empty into s\nrepeat with m = 1 to 3\nput \"on \" & item m of \"mouseDown,mouseUp,mouseDoubleClick\" & return & \"global gClickU\" & return & \"put \" & quote & item m of \"D,U,W\" & quote & \" after gClickU\" & return & \"end \" & item m of \"mouseDown,mouseUp,mouseDoubleClick\" & return after s\nend repeat\n"
				+"set the script of cd fld \"ClickU\" to s");
			waitIdle();
			java.awt.Component clickU = PCARD.pc.stack.curCard.GetFld("ClickU").fld;
			for(int count = 1; count<=2; count++){
				final int n = count;
				for(int id : new int[]{java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED, java.awt.event.MouseEvent.MOUSE_CLICKED})
					javax.swing.SwingUtilities.invokeAndWait(() -> clickU.dispatchEvent(new java.awt.event.MouseEvent(clickU, id, System.currentTimeMillis(), id==java.awt.event.MouseEvent.MOUSE_PRESSED ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK : 0, 5, 5, n, false, java.awt.event.MouseEvent.BUTTON1)));
				waitIdle();
			}
			assertEquals("", global("gClickU"), "an unlocked field's click and double-click send no mouseDown/mouseUp/mouseDoubleClick");
			assertEquals("ClickU", run("return the short name of the selectedField"), "the click put the insertion point in the unlocked field");
			run("delete cd fld \"ClickU\"");
			// ダブルクリックの2回目は mouseDoubleClick だけ(mouseDown/mouseStillDown/mouseUp は来ない)。ボタン・チェックボックス・
			// ロックしたフィールド・カードで同じ(HyperCard J-2.3 を 68K VM で実測: D S… U W)。以前はボタンには
			// mouseDoubleClick が届かず、2回目のクリックも mouseDown/mouseUp になっていた
			run("create button\nset the name of last cd btn to \"DblB\"\nset the rect of cd btn \"DblB\" to 10,70,100,90\n"
				+"create field\nset the name of last cd fld to \"DblF\"\nset the rect of cd fld \"DblF\" to 120,10,220,60\nset the lockText of cd fld \"DblF\" to true\n"
				+"global gDbl\nput empty into gDbl\nput empty into s\nrepeat with m = 1 to 3\nput \"on \" & item m of \"mouseDown,mouseUp,mouseDoubleClick\" & return & \"global gDbl\" & return & \"put \" & quote & item m of \"D,U,W\" & quote & \" after gDbl\" & return & \"end \" & item m of \"mouseDown,mouseUp,mouseDoubleClick\" & return after s\nend repeat\n"
				+"set the script of cd btn \"DblB\" to s\nset the script of cd fld \"DblF\" to s\nset the script of cd btn \"CheckC\" to s");
			waitIdle();
			for(java.awt.Component c : new java.awt.Component[]{PCARD.pc.stack.curCard.GetBtn("DblB").getComponent(), checkC.chkbox, PCARD.pc.stack.curCard.GetFld("DblF").fld}){
				run("global gDbl\nput empty into gDbl");
				for(int count = 1; count<=3; count++){
					final int n = count;
					for(int id : new int[]{java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED, java.awt.event.MouseEvent.MOUSE_CLICKED})
						javax.swing.SwingUtilities.invokeAndWait(() -> c.dispatchEvent(new java.awt.event.MouseEvent(c, id, System.currentTimeMillis(), id==java.awt.event.MouseEvent.MOUSE_PRESSED ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK : 0, 5, 5, n, false, java.awt.event.MouseEvent.BUTTON1)));
					waitIdle(); Thread.sleep(300); //the mouseUp of a single click comes when the double-click time is over
				}
				assertEquals("DUWDU", global("gDbl"), "a double-click then a third click: mouseDown, mouseUp, mouseDoubleClick, then a click again ("+c.getClass().getSimpleName()+")");
			}
			run("delete cd btn \"DblB\"\ndelete cd fld \"DblF\"\nset the script of cd btn \"CheckC\" to empty");
			// a check box or radio button released while its own mouseDown handler still runs (a quick click, a busy script
			// thread): its hilite and then mouseUp come after that handler, as for a button (GCheckBox.clicked). Before, such a
			// click was only the mouseClick and the mouseUp was lost (the check above, under load: DUWD for DUWDU)
			run("put \"on mouseDown\" & return & \"global gSlow\" & return & \"wait 20 ticks\" & return & \"put \" & quote & \"D\" & quote & \" after gSlow\" & return & \"end mouseDown\" & return"
				+" & \"on mouseUp\" & return & \"global gSlow\" & return & \"put \" & quote & \"U\" & quote & \" & the hilite of me after gSlow\" & return & \"end mouseUp\" into s\n"
				+"set the script of cd btn \"CheckC\" to s\nset the script of cd btn \"RadioB\" to s\nset the hilite of cd btn \"CheckC\" to false\nset the hilite of cd btn \"RadioB\" to true");
			waitIdle();
			for(java.awt.Component c : new java.awt.Component[]{checkC.chkbox, radioB.radio}){
				run("global gSlow\nput empty into gSlow");
				javax.swing.SwingUtilities.invokeAndWait(() -> c.dispatchEvent(new java.awt.event.MouseEvent(c, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1)));
				long pressedAt = System.currentTimeMillis();
				while(TTalk.idle && System.currentTimeMillis()-pressedAt<3000) Thread.sleep(2); //the mouseDown handler has started
				for(int id : new int[]{java.awt.event.MouseEvent.MOUSE_RELEASED, java.awt.event.MouseEvent.MOUSE_CLICKED})
					javax.swing.SwingUtilities.invokeAndWait(() -> c.dispatchEvent(new java.awt.event.MouseEvent(c, id, System.currentTimeMillis(), 0, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1)));
				waitIdle();
				//the check box (autoHilite) turns on; the radio button (autoHilite false) keeps its hilite
				assertEquals("DUtrue", global("gSlow"), "a release while the mouseDown handler runs: mouseUp after it, with the new hilite ("+c.getClass().getSimpleName()+")");
			}
			assertEquals("true", Boolean.toString(checkC.getHilite()), "the check box released while its mouseDown handler ran is on");
			run("set the script of cd btn \"CheckC\" to empty\nset the script of cd btn \"RadioB\" to empty");
			// カードも押している間 mouseStillDown を受け、ダブルクリックの2回目は mouseDoubleClick (HyperCard J-2.3 実測)
			run("global gOldScript, gCardHold, gCardDbl\nput the script of this card into gOldScript\nput 0 into gCardHold\nput empty into gCardDbl\n"
				+"set the script of this card to \"on mouseStillDown\" & return & \"global gCardHold\" & return & \"add 1 to gCardHold\" & return & \"end mouseStillDown\" & return"
				+" & \"on mouseDown\" & return & \"global gCardDbl\" & return & \"put 1 after gCardDbl\" & return & \"end mouseDown\" & return"
				+" & \"on mouseUp\" & return & \"global gCardDbl\" & return & \"put 2 after gCardDbl\" & return & \"end mouseUp\" & return"
				+" & \"on mouseDoubleClick\" & return & \"global gCardDbl\" & return & \"put 3 after gCardDbl\" & return & \"end mouseDoubleClick\"");
			try{
				int scale = (int)PCARD.scale();
				java.util.function.BiConsumer<Integer,Integer> cardEvent = (id, n) -> {
					try{
						javax.swing.SwingUtilities.invokeAndWait(() -> {
							java.awt.event.MouseEvent ev = new java.awt.event.MouseEvent(PCARD.pc, id, System.currentTimeMillis(), 0, 400*scale, 250*scale, n, false, java.awt.event.MouseEvent.BUTTON1);
							if(id==java.awt.event.MouseEvent.MOUSE_PRESSED){ GUI.mousePresses++; GUI.mouseDown = true; } //Toolkit の全体リスナーの分
							for(java.awt.event.MouseListener l : PCARD.pc.getMouseListeners()){
								if(id==java.awt.event.MouseEvent.MOUSE_PRESSED) l.mousePressed(ev);
								else if(id==java.awt.event.MouseEvent.MOUSE_RELEASED) l.mouseReleased(ev);
								else l.mouseClicked(ev);
							}
						});
					}catch(Exception ex){ throw new RuntimeException(ex); }
				};
				cardEvent.accept(java.awt.event.MouseEvent.MOUSE_PRESSED, 1);
				Thread.sleep(400); //held still
				cardEvent.accept(java.awt.event.MouseEvent.MOUSE_RELEASED, 1);
				cardEvent.accept(java.awt.event.MouseEvent.MOUSE_CLICKED, 1);
				waitIdle();
				assertTrue(Integer.parseInt(run("global gCardHold\nreturn gCardHold"))>1, "the card held still gets mouseStillDown over and over: "+run("global gCardHold\nreturn gCardHold"));
				run("global gCardDbl\nput empty into gCardDbl");
				for(int n = 1; n<=2; n++){
					cardEvent.accept(java.awt.event.MouseEvent.MOUSE_PRESSED, n);
					cardEvent.accept(java.awt.event.MouseEvent.MOUSE_RELEASED, n);
					cardEvent.accept(java.awt.event.MouseEvent.MOUSE_CLICKED, n);
					waitIdle();
				}
				assertEquals("123", run("global gCardDbl\nreturn gCardDbl"), "a double-click on the card: mouseDown, mouseUp, mouseDoubleClick");
			}finally{
				run("global gOldScript\nset the script of this card to gOldScript");
				waitIdle();
			}
			run("delete cd btn \"RadioA\"\ndelete cd btn \"RadioB\"\ndelete cd btn \"CheckC\"");

			// スクロールしたリストフィールドのクリック: clickLine/selectedLine はスクロール量を二重に数えない、
			// clickText/clickChunk と一致する、見えている行をクリックしてもリストはスクロールしない
			run("go first\ncreate field\nset the name of last cd fld to \"ScrollList\"\nset the style of cd fld \"ScrollList\" to scrolling\nset the rect of cd fld \"ScrollList\" to 20,20,220,120\nset the textHeight of cd fld \"ScrollList\" to 16\nset the textSize of cd fld \"ScrollList\" to 12\nset the autoSelect of cd fld \"ScrollList\" to true\nset the dontWrap of cd fld \"ScrollList\" to true\nset the lockText of cd fld \"ScrollList\" to true\nput empty into cd fld \"ScrollList\"\nrepeat with i = 1 to 40\nput \"row\" & i & return after cd fld \"ScrollList\"\nend repeat\ndelete last char of cd fld \"ScrollList\"");
			waitIdle();
			OField list = null; for(OField f : PCARD.pc.stack.curCard.fldList) if(f.name.equals("ScrollList")) list = f;
			assertTrue(list!=null && list.scrollPane!=null, "ScrollList is a scrolling field");
			if(list!=null && list.scrollPane!=null){
				String num = run("return the number of cd fld \"ScrollList\"");
				for(int scroll : new int[]{0, 16, 80}){
					run("set the scroll of cd fld \"ScrollList\" to "+scroll);
					waitIdle();
					for(int vy : new int[]{8, 40, 90}){
						clickField(list, 20, vy);
						int expect = scroll/16 + (vy-1)/16 + 1;
						assertEquals("line "+expect+" of card field "+num, run("return the clickLine"), "clickLine at scroll "+scroll+" y="+vy);
						assertEquals("row"+expect, run("return the clickText"), "clickText at scroll "+scroll+" y="+vy);
						assertEquals("line "+expect+" to "+expect+" of card field "+num, run("return the selectedLine of cd fld \"ScrollList\""), "selectedLine at scroll "+scroll+" y="+vy);
						assertEquals("row"+expect, run("return the selectedText of cd fld \"ScrollList\""), "selectedText at scroll "+scroll+" y="+vy);
						assertEquals(Integer.toString(scroll), run("return the scroll of cd fld \"ScrollList\""), "clicking a visible line keeps the scroll at "+scroll+" (y="+vy+")");
					}
				}
				// テキストより下の空白部分のクリックは最後の行(前回の値が残らない)
				run("set the scroll of cd fld \"ScrollList\" to 0\nput \"one\" & return & \"two\" & return & \"three\" into cd fld \"ScrollList\"");
				waitIdle();
				clickField(list, 20, 8);
				clickField(list, 20, 90);
				assertEquals("line 3 of card field "+num, run("return the clickLine"), "clickLine below the text of a list is the last line");
				assertEquals("line 3 to 3 of card field "+num, run("return the selectedLine of cd fld \"ScrollList\""), "selectedLine below the text is the last line");
				// select empty は他のフィールドの選択を消すが、リストフィールドの選択行は残す(HyperCard J-2.3 / 2.4)
				assertEquals("line 3 to 3 of card field "+num, run("select empty\nreturn the selectedLine of cd fld \"ScrollList\""), "select empty keeps the list selection");
				assertEquals("three", run("return the clickText"), "clickText below the text");
				// a script's click at right after the handler made it a scrolling list and set its scroll: the line that scroll
				// shows, not the one above (probe A List Click: HC J-2.3 row4; the pane's view reached the scroll only later)
				run("set the style of cd fld \"ScrollList\" to rectangle");
				waitIdle();
				assertEquals("row4|line 4 to 4 of card field "+num, run("put empty into r\nrepeat with i = 1 to 12\nput \"row\" & i & return after r\nend repeat\n"+
					"put r into cd fld \"ScrollList\"\nset the style of cd fld \"ScrollList\" to scrolling\nset the scroll of cd fld \"ScrollList\" to 32\n"+
					"click at 40, 41\nreturn the clickText & \"|\" & the selectedLine of cd fld \"ScrollList\""), "click at in a list scrolled just before");
			}
			run("delete cd fld \"ScrollList\"");

			// リストフィールドは mouseDown の後で行を選び、そのとき表示される: mouseDown が hide me だけでも見えたまま
			// (HyperCard J-2.3、自動選択フィールドの怪)
			run("go first\ncreate field\nset the name of last cd fld to \"HideList\"\nset the rect of cd fld \"HideList\" to 20,20,220,120\nset the textHeight of cd fld \"HideList\" to 16\nset the textSize of cd fld \"HideList\" to 12\nset the autoSelect of cd fld \"HideList\" to true\nset the dontWrap of cd fld \"HideList\" to true\nset the lockText of cd fld \"HideList\" to true\nput \"one\" & return & \"two\" & return & \"three\" into cd fld \"HideList\"\nset the script of cd fld \"HideList\" to \"on mouseDown\" & return & \"hide me\" & return & \"end mouseDown\"");
			waitIdle();
			OField hideList = null; for(OField f : PCARD.pc.stack.curCard.fldList) if(f.name.equals("HideList")) hideList = f;
			assertTrue(hideList!=null, "HideList exists");
			if(hideList!=null){
				clickField(hideList, 20, 20);
				waitIdle();
				assertEquals("true", run("return the visible of cd fld \"HideList\""), "a list field whose mouseDown hides it is shown again when its line is selected");
				assertEquals("two", run("return the selectedText of cd fld \"HideList\""), "the clicked line is selected");
			}
			run("select empty\ndelete cd fld \"HideList\"");

			// ハンドラの実行中のクリック(HyperCard J-2.3 / 2.4 で測った動き)。勇者の石の［Ｘ］［○］は wait until the mouseClick の後の
			// the clickChunk で選ぶ: 以前は実行中のクリックを記録せず空のままで先へ進めなかった
			run("go first\ncreate field\nset the name of last cd fld to \"AskMess\"\nset the rect of cd fld \"AskMess\" to 20,20,300,60\nset the textSize of cd fld \"AskMess\" to 12\nset the textHeight of cd fld \"AskMess\" to 16\nset the lockText of cd fld \"AskMess\" to true\nput \"yes no\" & return & \"maybe\" into cd fld \"AskMess\"\n"
				+"create field\nset the name of last cd fld to \"AskEdit\"\nset the rect of cd fld \"AskEdit\" to 20,80,300,100\nset the textSize of cd fld \"AskEdit\" to 12\nset the textHeight of cd fld \"AskEdit\" to 16\nset the lockText of cd fld \"AskEdit\" to false\nput \"xx yy\" into cd fld \"AskEdit\"");
			waitIdle();
			OField ask = null, askEdit = null;
			for(OField f : PCARD.pc.stack.curCard.fldList){ if(f.name.equals("AskMess")) ask = f; if(f.name.equals("AskEdit")) askEdit = f; }
			assertTrue(ask!=null && askEdit!=null, "AskMess and AskEdit exist");
			if(ask!=null && askEdit!=null){
				String num = run("return the number of cd fld \"AskMess\"");
				String editNum = run("return the number of cd fld \"AskEdit\"");
				//スクリプトスレッドで本当にハンドラを走らせておく(TTalk.idle を直接 false にしても、空いたスクリプトスレッドが
				//すぐ true に戻すので、クリックが idle 扱いで mouseUp になることがあった)
				TTalk.CallMessage("global gBusy\nput 1 into gBusy\nrepeat until gBusy is empty\nwait 1\nend repeat", "", null, false, true);
				for(int i=0; i<100 && TTalk.idle; i++) Thread.sleep(20);
				assertEquals("false", Boolean.toString(TTalk.idle), "a handler runs on the script thread");
				try{
					run("get the mouseClick");
					busyClick(ask, 6, 8, true);
					assertEquals("true|false", run("return the mouseClick & \"|\" & the mouseClick"), "a click while a handler runs is one mouseClick");
					assertEquals("char 1 to 3 of card field "+num, run("return the clickChunk"), "clickChunk of a click while a handler runs (number form)");
					assertEquals("yes|yes|line 1 of card field "+num, run("return the value of the clickChunk & \"|\" & the clickText & \"|\" & the clickLine"), "value of the clickChunk, clickText, clickLine");
					assertEquals("||", run("return the selectedChunk & \"|\" & the selectedField & \"|\" & the selectedText"), "a click in a locked field selects nothing");
					busyClick(ask, 270, 8, true);
					assertEquals("char 7 to 7 of card field "+num+"||line 1 of card field "+num, run("return the clickChunk & \"|\" & the clickText & \"|\" & the clickLine"),
						"a click to the right of a line is its return, without text");
					busyClick(ask, 270, 40, true);
					assertEquals("char 13 to 13 of card field "+num+"||line 3 of card field "+num, run("return the clickChunk & \"|\" & the clickText & \"|\" & the clickLine"),
						"below the text: after the last character, lines counted on");
					// 空白のクリックはその1文字(clickText は空)、Groupスタイルの空白はグループ全体(HC J-2.3、probe F Click Space)。
					// 京大カード1.7.0 の mouseDown: get the textStyle of chunkClicked が空の clickChunk でエラーになっていた
					int spaceX = -1, scale = (int)PCARD.scale();
					for(int x=0; x<120 && spaceX<0; x++){ int[] h = OField.hitTestClick(ask, x*scale, 8*scale); if(h[0]==3 && h[1]==0) spaceX = x; }
					assertTrue(spaceX>=0, "a pixel over the space of \"yes no\"");
					busyClick(ask, spaceX, 8, true);
					assertEquals("char 4 to 4 of card field "+num+"||plain", run("put the clickChunk into c\nreturn c & \"|\" & the clickText & \"|\" & the textStyle of c"),
						"a click on a space is that space, without text");
					run("set the textStyle of char 1 to 6 of cd fld \"AskMess\" to group");
					busyClick(ask, spaceX, 8, true);
					assertEquals("char 1 to 6 of card field "+num+"|yes no|group", run("put the clickChunk into c\nreturn c & \"|\" & the clickText & \"|\" & the textStyle of c"),
						"a click on a Group-styled space is the whole group");
					run("set the textStyle of char 1 to 6 of cd fld \"AskMess\" to plain");
					busyClick(askEdit, 30, 8, true);
					assertEquals("char 4 to 5 of card field "+editNum+"|yy|true|false", run("return the clickChunk & \"|\" & the clickText & \"|\" & the mouseClick & \"|\" & the mouseClick"),
						"an unlocked field records the click too, and it is one mouseClick (was two)");
					// the mouse takes a click made while the handler ran: "down" once, then no mouseClick
					busyClick(ask, 6, 8, true);
					assertEquals("down|up|false", run("return the mouse & \"|\" & the mouse & \"|\" & the mouseClick"), "the mouse takes a pending click");
					// a press the mouse saw is no mouseClick when it is released (wait until the mouse is down, then wait until the mouseClick)
					busyClick(ask, 6, 8, false);
					assertEquals("down", run("return the mouse"), "the mouse while the button is held");
					busyRelease(ask, 6, 8);
					assertEquals("false", run("return the mouseClick"), "the release of a press the mouse saw is no mouseClick");
					// a press made while the handler runs is the mouseClick while still held: HyperCard J-2.3 waits for the release and
					// answers true, the mouse is up afterwards (はいぱあれもん Vol.3's title loop reads mouse() right after the mouseClick)
					busyClick(ask, 6, 8, false);
					final OField held = ask;
					new Thread(() -> { try{ Thread.sleep(300); busyRelease(held, 6, 8); }catch(Exception e){ e.printStackTrace(); } }).start();
					long heldStart = System.currentTimeMillis();
					assertEquals("true|up|false", run("return the mouseClick & \"|\" & the mouse & \"|\" & the mouseClick"), "the mouseClick of a press still held");
					assertTrue(System.currentTimeMillis()-heldStart >= 250, "the mouseClick waits for the release");
					// a script's click at is no pending click for the mouse (HyperPiece 2: repeat until the mouse is up / click at the mouseLoc)
					assertEquals("up", run("click at 30,30\nreturn the mouse"), "click at does not make the mouse down");
				}finally{
					run("global gBusy\nput empty into gBusy");
					waitIdle();
				}
			}
			run("delete cd fld \"AskMess\"\ndelete cd fld \"AskEdit\"");

			// the mouseClick in an idle handler takes a click made meanwhile (queued as mouseDown/mouseUp, idle stays true while idle
			// is handled): HyperBird 0.32's title card loops "repeat until the mouseClick" in its idle handler and never ended
			run("global gOldScript, gIdleClick, gIdleUps\nput the script of this card into gOldScript\nput empty into gIdleClick\nput empty into gIdleUps\n"
				+"set the script of this card to \"on idle\" & return & \"global gIdleClick\" & return & \"if gIdleClick is not empty then exit idle\" & return"
				+" & \"put 1 into gIdleClick\" & return & \"repeat until the mouseClick\" & return & \"wait 1\" & return & \"end repeat\" & return"
				+" & \"put 2 into gIdleClick\" & return & \"end idle\" & return & \"on mouseDown\" & return & \"global gIdleUps\" & return"
				+" & \"put 3 after gIdleUps\" & return & \"end mouseDown\" & return & \"on mouseUp\" & return & \"global gIdleUps\" & return"
				+" & \"put 4 after gIdleUps\" & return & \"end mouseUp\"");
			try{
				TTalk.CallMessage("idle", "", PCARD.pc.stack.curCard, true, false); //as Pidle sends it (it does not while the card window is inactive)
				for(int i=0; i<150 && !"1".equals(run("global gIdleClick\nreturn gIdleClick")); i++) Thread.sleep(20);
				assertEquals("1", run("global gIdleClick\nreturn gIdleClick"), "the idle handler loops on the mouseClick");
				javax.swing.SwingUtilities.invokeAndWait(() -> {
					int scale = (int)PCARD.scale();
					long t = System.currentTimeMillis();
					java.awt.event.MouseEvent p = new java.awt.event.MouseEvent(PCARD.pc, java.awt.event.MouseEvent.MOUSE_PRESSED, t, 0, 400*scale, 250*scale, 1, false, java.awt.event.MouseEvent.BUTTON1);
					java.awt.event.MouseEvent r = new java.awt.event.MouseEvent(PCARD.pc, java.awt.event.MouseEvent.MOUSE_RELEASED, t, 0, 400*scale, 250*scale, 1, false, java.awt.event.MouseEvent.BUTTON1);
					java.awt.event.MouseEvent c = new java.awt.event.MouseEvent(PCARD.pc, java.awt.event.MouseEvent.MOUSE_CLICKED, t, 0, 400*scale, 250*scale, 1, false, java.awt.event.MouseEvent.BUTTON1);
					GUI.mousePresses++; GUI.mouseDown = true; //Toolkit の全体リスナー(GUI.installGlobalMouseWatcher)の分
					for(java.awt.event.MouseListener l : PCARD.pc.getMouseListeners()) l.mousePressed(p);
					GUI.mouseDown = false;
					for(java.awt.event.MouseListener l : PCARD.pc.getMouseListeners()) l.mouseReleased(r);
					for(java.awt.event.MouseListener l : PCARD.pc.getMouseListeners()) l.mouseClicked(c);
				});
				for(int i=0; i<150 && !"2".equals(run("global gIdleClick\nreturn gIdleClick")); i++) Thread.sleep(20);
				waitIdle();
				assertEquals("2|", run("global gIdleClick, gIdleUps\nreturn gIdleClick & \"|\" & gIdleUps"),
					"the idle handler's mouseClick takes the click: no mouseDown/mouseUp follows");
			}finally{
				run("global gOldScript, gIdleClick\nput 9 into gIdleClick\nset the script of this card to gOldScript");
				waitIdle();
			}

			// a card click whose pointer moved a pixel between press and release gets no MOUSE_CLICKED from AWT: the card
			// still gets its mouseUp, once (ワイパーカード0.1's card mouseUp starts the wiper and nothing happened on a trackpad);
			// an ordinary click (release + clicked) sends one mouseUp too
			run("global gOldScript, gCardUps\nput the script of this card into gOldScript\nput empty into gCardUps\n"
				+"set the script of this card to \"on mouseUp\" & return & \"global gCardUps\" & return & \"put 1 after gCardUps\" & return & \"end mouseUp\"");
			try{
				for(boolean jitter : new boolean[]{true, false}){
					javax.swing.SwingUtilities.invokeAndWait(() -> {
						int scale = (int)PCARD.scale();
						long t = System.currentTimeMillis();
						java.awt.event.MouseEvent p = new java.awt.event.MouseEvent(PCARD.pc, java.awt.event.MouseEvent.MOUSE_PRESSED, t, 0, 400*scale, 250*scale, 1, false, java.awt.event.MouseEvent.BUTTON1);
						java.awt.event.MouseEvent r = new java.awt.event.MouseEvent(PCARD.pc, java.awt.event.MouseEvent.MOUSE_RELEASED, t, 0, 402*scale, 251*scale, 1, false, java.awt.event.MouseEvent.BUTTON1);
						java.awt.event.MouseEvent c = new java.awt.event.MouseEvent(PCARD.pc, java.awt.event.MouseEvent.MOUSE_CLICKED, t, 0, 400*scale, 250*scale, 1, false, java.awt.event.MouseEvent.BUTTON1);
						for(java.awt.event.MouseListener l : PCARD.pc.getMouseListeners()) l.mousePressed(p);
						for(java.awt.event.MouseListener l : PCARD.pc.getMouseListeners()) l.mouseReleased(r);
						if(!jitter) for(java.awt.event.MouseListener l : PCARD.pc.getMouseListeners()) l.mouseClicked(c);
					});
					waitIdle();
				}
				assertEquals("11", run("global gCardUps\nreturn gCardUps"), "a jittered card click and a still one send one mouseUp each");
			}finally{
				run("global gOldScript\nset the script of this card to gOldScript");
				waitIdle();
			}

			// 特集2「HyperCard Forever」のスタックの取り込み・操作・終了の確認(2026-09-29)で直した互換性
			run("go first");
			String wins = run("return the windows");
			List<String> winList = Arrays.asList(wins.split("\n"));
			assertTrue(winList.contains("Main") && !winList.contains("cd") && !wins.contains("stack \""), "the windows names the card window after its stack: "+wins.replace('\n','|'));
			assertEquals("true|true|true|false", run("return (there is a window \"Main\") & \"|\" & (there is a window \"Main.hzb\") & \"|\" & (there is a stack \"Oth\" & \"er\") & \"|\" & (there is a stack \"No\" & \"pe\")"),
				"window \"<stack name>\" is the card window; there is a stack <a concatenation> (UDI's companion stacks)");
			String stacks = run("return the stacks");
			assertTrue(stacks.endsWith(":Main\n") && !stacks.contains("/") && !stacks.contains("_stack.xml"), "the stacks is the colon path of the open stack, a line with its return: "+stacks);
			assertEquals("No such card|Probe", run("unmark all cards\ngo first\ngo first marked card\nreturn the result & \"|\" & the short name of this card"), "go first marked card without marked cards sets the result");
			assertEquals("Reference", run("mark card 2\ngo first marked card\nput the short name of this card into r\nunmark card 2\ngo first\nreturn r"), "go first marked card");
			assertEquals("Reference|Reference", run("put the short name of next card of this bg into a\ngo next card of this bg\nreturn a & \"|\" & the short name of this card"), "next card of this bg (ばな３)");
			run("go first");
			assertEquals("true", run("put the long name of cd btn \"Icon Target\" into tg\nset the hilite of tg to not false\nput the hilite of cd btn \"Icon Target\" into h\nset the hilite of cd btn \"Icon Target\" to false\nreturn h"), "set a property of the object named in a variable (NiftyID Picker)");
			assertEquals("rectangle", run("set the style of cd btn \"Icon Target\" to rect\nreturn the style of cd btn \"Icon Target\""), "button style rect (ハノイの塔)");
			assertEquals("12", run("set the textSize of cd btn short name of cd btn \"Icon Target\" to 12\nreturn the textSize of cd btn \"Icon Target\""), "cd btn short name of X: a property without the (リトル・パラル・２)");
			assertEquals("3|4", run("put \"a\" & return & \"b\" & return & \"c\" into v\nreturn number(lines of v) & \"|\" & number( chars of \"abcd\" )"), "number(lines of x) (えもらの豆単)");
			assertEquals("q,q", run("put \"q,q,q\" into z\ndelete any item of z\nreturn z"), "delete any item of x (MARJANG)");
			assertTrue(run("return the secs").matches("[0-9]{9,}"), "the secs is the seconds (Mono Eye)");
			assertEquals("", run("wait 0 secs\nstop sound\ndelete menu \"Tools\"\nreturn empty"), "wait N secs, stop sound, delete menu \"Tools\" run");
			assertEquals("", run("put empty into cd fld \"Scratch\"\nselect line 0 of cd fld \"Scratch\"\nselect after last char of cd fld \"Scratch\"\nreturn empty"), "select out of range is an insertion point (HyperExtend, BN Chat)");
			assertEquals("", run("play \"harpsichord\" tempo 600 cw5\nplay \"harpsichord\" tempo 600 72 w\nreturn empty"), "play accepts cw5 and a bare duration (RecentEpisode, 00777)");
			if(GMsg.msg!=null) assertEquals("100", run("set the top of msg to 100\nreturn the top of msg"), "the top of the message box (TEXTURE TIME)");
			//the quoted list as written without its first quote, as HyperCard J-2.3 takes it: x "C#" and y" (probe B Err MenuMsg Quotes)
			assertEquals("Snd flute|x \"C#\",y\"", run(
				"create menu \"HZMenu\"\nget \"flute\"\nput it after menu \"HZMenu\" with menuMessage (\"Snd \" & it)\n"
				+"put \"a,b\" after menu \"HZMenu\" with menuMsg \"x \"C#\",y\"\n"
				+"put the menuMessage of menuItem \"flute\" of menu \"HZMenu\" into r\nput r & \"|\" & the menuMessage of menuItem \"a\" of menu \"HZMenu\" & \",\" & the menuMessage of menuItem \"b\" of menu \"HZMenu\" into r\ndelete menu \"HZMenu\"\nreturn r"),
				"menuMessage (expr) (Parara2.0); quotes inside a quoted menuMsg are text as written (Mono Eye)");
			assertEquals("", run("speak \"hello\" with voice \"Whisper\"\nreturn empty"), "speak runs (silently)");
			assertEquals("Main|Probe", run("go home\ngo back\nreturn the short name of this stack & \"|\" & the short name of this card"), "go back after go home returns to the stack (AnimationMaker's AMLoad)");
			assertEquals("xbaは死んだ。", run("put \"a\" into cd fld \"Scratch\" of cd \"Probe\"\nput \"b\" before cd fld \"Scratch\" of cd \"Probe\"\nput \"x\" before cd fld \"Scratch\" of cd (\"Pro\" & \"be\")\n"
				+"put \"は死\" & \"んだ。\" after cd fld \"Scratch\" of cd \"Probe\"\nreturn cd fld \"Scratch\" of cd \"Probe\""),
				"put … after/before a field of a named card: the value's & is not part of the card's name (Dark Dungeon game over)");
			// HyperCard 2.4 "More Stacks" (Power Tools, Readymade Buttons/Fields) against real HyperCard 2.4 (Oct 7 2026)
			run("go first");
			assertEquals("Probe", run("put the long id of this cd into w\ngo next\ngo w\nreturn the short name of this card"), "go <variable holding the long id> (Super Grouper)");
			assertEquals("Reference|No such card", run("go first\ngo to last card of this background\nput the short name of this card into r\ngo first\ngo to card cardNameProbe()\nreturn r & \"|\" & the result"),
				"go to last card of this background; go to card <function> of a missing name sets the result");
			run("go first");
			assertEquals("lph|char 2 to 5 of card field 2|Gamma", run("put \"Alpha\" & return & \"Beta\" & return & \"Gamma\" into cd fld \"Scratch\"\nput \"char 2 to 4 of card field 2\" into sc\nselect sc\nput the selectedText into r\n"+
				"put the selectedChunk into c\nput (word 2 of c + 3) into word 4 of c\nput \"card field \" & quote & \"Scratch\" & quote into fname\nfind whole \"Gamma\" in fname\n"+
				"put the foundChunk into fc\nset the textStyle of fc to bold\nreturn r & \"|\" & c & \"|\" & the foundText"), "select/find/set textStyle through variables (Readymade Fields)");
			assertEquals("bold|Beta", run("put the textStyle of char 12 of cd fld \"Scratch\" into r\nset the textStyle of cd fld \"Scratch\" to plain\nput \"whole\" into theType\nfind theType \"Beta\" in cd fld \"Scratch\"\nreturn r & \"|\" & the foundText"),
				"set textStyle of the foundChunk in a variable; find with the form in a variable");
			assertEquals("hello W|char 8 to 7 of card field 2", run("put \"hello world\" into cd fld \"Scratch\"\nselect word 2 of cd fld \"Scratch\"\nput \"W\" into the selection\nreturn cd fld \"Scratch\" & \"|\" & the selectedChunk"),
				"put into the selection; \"the\" is no variable afterwards");
			assertEquals("Reference|Reference|Reference", run("go first\nput \"Reference\" & return & \"x\" into cd fld \"Scratch\"\nselect line 1 of cd fld \"Scratch\"\nput selection into r\n"+
				"go cd selection\nput \"|\" & the short name of this card after r\ngo first\nselect line 1 of cd fld \"Scratch\"\ngo to card selection\nreturn r & \"|\" & the short name of this card"),
				"selection without \"the\" is the selected text (TantanTarot: select the clickLine / go cd selection)");
			run("go first");
			// HyperCard J-2.3 (probe groups Syntax CardAmp*): the card that owns a part takes the whole operator expression as its name
			assertEquals("x|x|x", run("put \"x\" into cd fld \"Scratch\"\nput \"robe\" into X\nget cd fld \"Scratch\" of cd \"P\"&X\nput cd fld \"Scratch\" of cd \"Prob\"&(\"e\") into z\n"+
				"put 1 into n\nreturn it & \"|\" & z & \"|\" & cd fld \"Scratch\" of cd n+0"), "fld of cd \"_\"&X (TantanTarot), of cd \"Prob\"&(\"e\") into, of cd n+0");
			assertTrue(run("put cd fld \"Scratch\" of cd \"Probe\" & \"zz\" into v\nreturn v").startsWith("ERROR:"), "of cd \"Probe\" & \"zz\" is card \"Probezz\": no such card");
			assertEquals("4,2|6|1.5", run("put \"3,4\" into cd fld \"Scratch\"\nput \"Probe\" into SNAMEA\nadd 1 to item 1 of line 1 of cd fld \"Scratch\" of cd SNAMEA\n"+
				"subtract 2 from item 2 of cd fld \"Scratch\" of cd SNAMEA\nput cd fld \"Scratch\" into r\nput 3 into cd fld \"Scratch\"\nmultiply cd fld \"Scratch\" of cd SNAMEA by 2\n"+
				"put \"|\" & cd fld \"Scratch\" after r\nput 6 into cd fld \"Scratch\"\ndivide cd fld \"Scratch\" of cd SNAMEA by 4\nreturn r & \"|\" & cd fld \"Scratch\""),
				"add/subtract/multiply/divide on a field of cd <variable> (K-0Fighters2001: add 1 to item 1 of line 1 of bg fld \"勝率\" of cd SNAMEA)");
			run("go first\nput empty into cd fld \"Scratch\"");
			assertEquals("Message|HyperCard|browse tool", run("choose the browse tool\nreturn the name of window 1 & \"|\" & the owner of window 1 & \"|\" & the tool"), "window N, the owner of a window, choose the browse tool");
			assertTrue(run("return the windows").startsWith("Message\n") && run("return the windows").endsWith("\n"), "the windows lists the message box first and ends with return");
			run("put empty into cd fld \"Scratch\"\nselect empty");
			assertEquals("a1b|select tool|false|Reference", run("put \"a1\" into msg box\nput \"b\" after the message box\nput msg into r\nchoose \"Select Tool\"\nput \"|\" & the tool after r\nchoose browse tool\n"+
				"put \"visual effect iris open\" into visEffect\nlock screen\nunlock screen with visEffect\nput \"|\" & the lockScreen after r\ngo first\ngo to card (\"Ref\" & \"erence\") of this bkgnd\nreturn r & \"|\" & the short name of this card"),
				"put into msg box; choose <expression>; unlock screen with a variable holding \"visual effect …\"; go to card (expr) of this bkgnd (Phone Dialer, Graph Maker, Stack Templates)");
			run("go first\nhide msg");
			assertEquals("|No such card", run("go first\nglobal gNav\nput empty into gNav\ngo to this card\ngo to card 1\nput gNav into r\ngo cd 1 of bg \"Nope\"\nreturn r & \"|\" & the result"),
				"going to the card already shown sends no close/open messages (QuickTime Tools setTab); a missing background is the result");
			assertEquals("No such card", run("go first cd of bg \"Nope\"\nreturn the result"),
				"go first cd of a missing bg sets the result too (HyperCard 2.x Home's goHomeCards: go first cd of bg \"Home Cards\")");
			// HyperCard 2.x Home's mw / vw
			assertEquals("true|false", run("show variable watcher\nput the variableWatcher into r\nhide variable watcher\nreturn r & \"|\" & the variableWatcher"),
				"show/hide variable watcher");
			assertEquals("true|false|false", run("hide msg\nshow message watcher\nput the messageWatcher into r\nput \"|\" & the visible of msg after r\n"+
				"hide message watcher\nreturn r & \"|\" & the messageWatcher"), "show message watcher shows the watcher, not the message box");
			// HyperCard 2.x Home's b: doMenu "Bkgnd Info..." from a script waits for the (modal in HyperCard) info dialog, so the
			// choose browse tool after it no longer closes it at once
			final boolean[] infoStayedOpen = {false};
			Thread closer = new Thread(() -> {
				try{
					long infoStart = System.currentTimeMillis();
					while(System.currentTimeMillis()-infoStart<10000){
						final AuthDialog d = AuthDialog.authDialog;
						if(d!=null && d.isVisible()){
							Thread.sleep(300);
							infoStayedOpen[0] = d.isVisible() && AuthDialog.object instanceof OBackground;
							javax.swing.SwingUtilities.invokeAndWait(() -> d.dispatchEvent(new java.awt.event.WindowEvent(d, java.awt.event.WindowEvent.WINDOW_CLOSING)));
							return;
						}
						Thread.sleep(50);
					}
				}catch(Exception e){ e.printStackTrace(); }
			});
			closer.start();
			assertEquals("browse tool", run("doMenu \"Bkgnd Info...\"\nchoose browse tool\nreturn the tool"), "doMenu \"Bkgnd Info...\" is Background Info…");
			closer.join();
			assertTrue(infoStayedOpen[0], "the background info dialog stays open until the user closes it");
			// 68K externals of a stack share the heap: B runs in the VM A left state in, so it reads A's code image
			File shareA = File.createTempFile("hz-xcmd-a", ".data"), shareB = File.createTempFile("hz-xcmd-b", ".data");
			shareA.deleteOnExit(); shareB.deleteOnExit();
			byte[] codeA = Arrays.copyOf(bytes(0x4e56,0x0000,0x246e,0x0008, 0x7004,0xa122,0x7004,0xa122,0x7004,0xa122, 0x256a,0x0002,0x0042, 0x4e5e,0x4e75), 0x44); // NewHandles kept: state left
			byte[] codeB = Arrays.copyOf(bytes(0x4e56,0x0000,0x246e,0x0008, 0x226a,0x0002,0x2251, 0x12b9,0x0001,0x0041, 0x256a,0x0002,0x0042, 0x4e5e,0x4e75), 0x44); // param 1 = byte at $10041
			codeA[0x41] = 'A'; codeB[0x41] = 'B';
			Files.write(shareA.toPath(), codeA); Files.write(shareB.toPath(), codeB);
			try{
				assertEquals("B", Xcmd68k.execute(shareB, new String[]{"x"}, StackTextEncoding.ROMAN, PCARD.pc.stack), "an external alone runs in its own VM");
				assertEquals("x", Xcmd68k.execute(shareA, new String[]{"x"}, StackTextEncoding.ROMAN, PCARD.pc.stack), "external A leaves a Handle behind");
				assertEquals("A", Xcmd68k.execute(shareB, new String[]{"x"}, StackTextEncoding.ROMAN, PCARD.pc.stack), "external B then runs in A's kept VM (AMLoad/AMPlay pass Handles)");
			}finally{ Xcmd68k.stackClosing(PCARD.pc.stack); }
			assertTrue(Xcmd68k.sessions().isEmpty(), "closing the stack ends the shared VM");

			// 特集2「HyperCard Forever」/2 のスタックの確認(2026-10-09)。値は VM 上の HyperCard J-2.3 で確かめたもの
			run("go first");
			assertEquals("92,75|20,20,70,50", run("put the rect of cd btn \"Icon Target\" into old\nput 100 into x\nput 80 into y\n"
				+"set the loc of cd btn \"Icon Target\" to \"x-8,y-5\"\nput the loc of cd btn \"Icon Target\" into r\nput 20 into x\n"
				+"set the rect of cd btn \"Icon Target\" to \"x,x,x+50,x+30\"\nput r & \"|\" & the rect of cd btn \"Icon Target\" into r\n"
				+"set the rect of cd btn \"Icon Target\" to old\nreturn r"), "quoted coordinates are evaluated item by item (Mr.Macとひまつぶし)");
			assertEquals("0,0", run("put 0 into y\nset the scroll of card window to \"0,y\"\nreturn the scroll of card window"), "set the scroll of the card window to \"0,y\"");
			assertEquals("1|5|5", run("set the userLevel to empty\nput the userLevel into r\nset the userLevel to 9\nput r & \"|\" & the userLevel into r\n"
				+"set the userLevel to 5\nreturn r & \"|\" & the userLevel"), "userLevel is brought into 1..5; empty gives 1 (TK HTML Edit)");
			// (the menuMsg goes to the script thread from this one, as doScriptforMenu sends it: read after the queue is empty)
			run("create menu \"HZM3\"\nput \"Do It\u2026,b,c,\" into menu \"HZM3\" with menuMsg \"set the userLevel to 4,,,\"\ndoMenu \"Do It...\",\"HZM3\"");
			waitIdle();
			assertEquals("4|3", run("put the userLevel & \"|\" & the number of menuItems of menu \"HZM3\" into r\nset the userLevel to 5\ndelete menu \"HZM3\"\nreturn r"),
				"doMenu with three periods finds the ellipsis item (Better Home); a trailing comma adds no item (HC BookMaker)");
			File pic = File.createTempFile("hz-dither", ".png");
			pic.deleteOnExit();
			javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", pic);
			assertEquals("true", run("picture \""+pic.getPath()+"\",file,rect,true\nset the dithering of window \""+pic.getName()+"\" to true\n"
				+"put the dithering of window \""+pic.getName()+"\" into r\nclose window \""+pic.getName()+"\"\nreturn r"), "the dithering of a picture window (らんぱぶ, TK HTML Edit)");

			// 特集2「HyperCard Forever」/3 のスタックの確認(2026-10-09)。値は VM 上の HyperCard J-2.3 で確かめたもの
			run("go first");
			assertEquals("true|true|Reference", run("return (there is a card \"Reference\" in bg 1) & \"|\" & (there is not a card \"Nope\" in bg 1) & \"|\" & the short name of card 2 in bg 1"),
				"card X in bg Y is card X of bg Y (お助けジューラ)");
			assertEquals("zzAB\nC", run("put \"zz\" into cd fld \"Scratch\"\nselect after text of cd fld \"Scratch\"\nkeyDown \"AB\" & return & \"C\"\n"
				+"put cd fld \"Scratch\" into r\nput empty into cd fld \"Scratch\"\nselect empty\nreturn r"), "keyDown with a string types all of it (失踪)");
			assertEquals("true|false|true", run("put the menus into m\nput (m contains \"Font\" or m contains \"\uFF8C\uFF6B\uFF9D\uFF84\") into r\ndelete menu \"\uFF8C\uFF6B\uFF9D\uFF84\"\n"
				+"put the menus into m\nput \"|\" & (m contains \"Font\" or m contains \"\uFF8C\uFF6B\uFF9D\uFF84\") after r\nreset menuBar\nput the menus into m\n"
				+"return r & \"|\" & (m contains \"Font\" or m contains \"\uFF8C\uFF6B\uFF9D\uFF84\")"), "the menus lists HyperCard's Font menu until it is deleted (Memo It 1.8)");
			assertEquals("No such application", run("close \"NoSuchAppQ\"\nreturn the result"), "close <application> is not an error");
			assertEquals("8,8", run("picture \""+pic.getPath()+"\",file,rect,false\nset the rect of window \""+pic.getName()+"\" to 0,0,4,4\n"
				+"put the pictureWidth of window \""+pic.getName()+"\" & \",\" & the pictureHeight of window \""+pic.getName()+"\" into r\nclose window \""+pic.getName()+"\"\nreturn r"),
				"pictureWidth/pictureHeight are the picture's size (G-zone !)");
			{
				// go … in a new window keeps the stack open "in its window": suspendStack/resumeStack, not closeStack/openStack (Memo It 1.8).
				// Run as a message on the script thread: the open messages queued while a stack loads must not be taken by it meanwhile
				String mainScript = PCARD.pc.stack.scriptList==null ? "" : String.join("\n", PCARD.pc.stack.scriptList);
				PCARD.pc.stack.setScript(mainScript+"\non suspendStack\nglobal gNav\nput \"suspend,\" after gNav\nend suspendStack\n"
					+"on resumeStack\nglobal gNav\nput \"resume,\" after gNav\nend resumeStack\non openStack\nglobal gNav\nput \"open,\" after gNav\nend openStack\n"
					+"on newWindowProbe\nglobal gNav, gNav2\nput empty into gNav\ngo stack \"Other\" in a new window\n"
					+"put \"|\" & (the windows contains \"Other\") & (the windows contains \"Main\") after gNav\ngo back\nput \"|\" & the short name of this stack after gNav\n"
					+"go stack \"Other\"\nput the short name of this stack into gNav2\nclose card window\nput \"|\" & the short name of this stack after gNav2\nend newWindowProbe");
				TTalk.CallMessage("newWindowProbe", new String[0], PCARD.pc.stack.curCard);
				Thread.sleep(300);
				waitIdle();
				//then go stack "Other" (its window comes back: Main suspended) and close card window (Other closes, Main resumed)
				assertEquals("suspend,|truetrueresume,|Mainsuspend,resume,", run("global gNav\nreturn gNav"), "go in a new window, then back: suspendStack and resumeStack only");
				assertEquals("Other|Main|0", run("global gNav2\nreturn gNav2")+"|"+TTalk.windowStacks.size(), "closing the card window brings back the stack of the other window");
				assertEquals("0", ""+GStackWindow.count(), "no stack window left once the other stack closed");
				PCARD.pc.stack.setScript(mainScript);
			}
			{
				// several stacks open at once (the launcher, the Finder, Open Stack's "Open stack in new window"): the stack left
				// keeps a window of its own showing its card; a click on it switches back; Close Stack brings the other window back
				String mainKey = TTalk.windowStackKey(PCARD.pc.stack.path);
				TTalk.CallMessage("open stack "+TTalk.quoteLiteral(other.toString())+" in a new window", "", null, false, true);
				waitIdle();
				assertEquals("Other|1|1|2", run("return the short name of this stack")+"|"+TTalk.windowStacks.size()+"|"+GStackWindow.count()
					+"|"+run("return the number of lines of the stacks"), "open stack … in a new window: Main stays open in its own window");
				assertTrue(run("return line 2 of the stacks").endsWith(":Main"), "the stacks lists the stack of the other window");
				TTalk.resumeWindowStack(mainKey); // a click on Main's window
				waitIdle();
				assertEquals("Main|1|1", run("return the short name of this stack")+"|"+TTalk.windowStacks.size()+"|"+GStackWindow.count(),
					"a click on the other window brings its stack back; the stack left takes a window");
				assertTrue(PCARD.pc.isShowing(), "the card window is on show");
				TTalk.resumeWindowStack(TTalk.windowStackKey(other.toString()));
				waitIdle();
				assertEquals("Other", run("return the short name of this stack"), "and back to Other");
				run("hide titleBar"); // 秘密結社ゲーム's openStack: the title bar belongs to Other's window, not to Main's
				waitIdle();
				assertTrue(PCARD.pc.isUndecorated(), "hide titleBar");
				PCARD.closeCurrentStack(); // Close Stack: Other closes, Main comes back from its window
				waitIdle();
				assertEquals("Main|0|0", run("return the short name of this stack")+"|"+TTalk.windowStacks.size()+"|"+GStackWindow.count(),
					"Close Stack with another window open brings that stack back");
				assertTrue(PCARD.pc.isShowing(), "the card window stays on show");
				assertTrue(!PCARD.pc.isUndecorated(), "the window brought back has its title bar as it was left (戦えホスゴンども！)");
				TTalk.CallMessage("open stack "+TTalk.quoteLiteral(other.toString())+" in a new window", "", null, false, true);
				waitIdle();
				GStackWindow.closeStack(mainKey); // Main's close box
				assertEquals("Other|0|0|1", run("return the short name of this stack")+"|"+TTalk.windowStacks.size()+"|"+GStackWindow.count()
					+"|"+run("return the number of lines of the stacks"), "the close box of the other window closes its stack");
				run("go stack \""+mainPath+"\"");
				waitIdle();
				assertEquals("Main|0", run("return the short name of this stack")+"|"+GStackWindow.count(), "back in Main, one window");

				// each stack's script editor: a stack left for a window of its own keeps its tabs and unsaved scripts without a
				// question (HyperCard 2.x keeps a stack's script windows when another window comes to the front); they come back
				// with the stack. Closed from its window with unsaved scripts, it comes back first and its close asks about them
				OCard card = PCARD.pc.stack.curCard;
				String cardScript = String.join("\n", card.scriptList);
				ScriptEditor.openScriptEditor(PCARD.pc, card);
				Thread.sleep(800);
				javax.swing.SwingUtilities.invokeAndWait(() -> { ScriptArea a = ScriptEditor.areaFor(card); a.setCaretPosition(0); a.replaceSelection("-- editor probe\n"); a.syncSavedState(); });
				java.util.function.LongSupplier editors = () -> java.util.Arrays.stream(java.awt.Frame.getFrames()).filter(f -> f instanceof ScriptEditor && f.isDisplayable()).count();
				int[] asked = {0};
				ScriptEditor.leaveAlertForTest = () -> { asked[0]++; return 2; };
				TTalk.CallMessage("open stack "+TTalk.quoteLiteral(other.toString())+" in a new window", "", null, false, true);
				waitIdle();
				Thread.sleep(300);
				assertEquals("Other|1|0|0", run("return the short name of this stack")+"|"+GStackWindow.count()+"|"+editors.getAsLong()+"|"+asked[0],
					"a stack left for a window of its own takes its editor along, nothing asked");
				TTalk.resumeWindowStack(mainKey);
				waitIdle();
				Thread.sleep(600);
				javax.swing.SwingUtilities.invokeAndWait(() -> {});
				OCard back = PCARD.pc.stack.curCard;
				ScriptArea[] again = new ScriptArea[1];
				javax.swing.SwingUtilities.invokeAndWait(() -> again[0] = ScriptEditor.areaFor(back));
				assertTrue(again[0]!=null && again[0].getText().startsWith("-- editor probe\n") && !again[0].saved,
					"back in Main: its tab is open again with the unsaved script: "+(again[0]==null ? null : again[0].getText().split("\n")[0]));
				assertTrue(!String.join("\n", back.scriptList).startsWith("-- editor probe"), "and the script is not in the stack until it is saved");
				TTalk.CallMessage("open stack "+TTalk.quoteLiteral(other.toString())+" in a new window", "", null, false, true);
				waitIdle();
				Thread.sleep(300);
				ScriptEditor.leaveAlertForTest = () -> { asked[0]++; return 0; };
				GStackWindow.closeStack(mainKey); // Main's close box, with its unsaved script set aside
				waitIdle();
				Thread.sleep(300);
				assertEquals("Other|0|1", run("return the short name of this stack")+"|"+GStackWindow.count()+"|"+asked[0],
					"closed from its window, Main came back, was asked about (Save) and closed");
				run("go stack \""+mainPath+"\"");
				waitIdle();
				assertEquals("Main|-- editor probe", run("return the short name of this stack")+"|"+PCARD.pc.stack.curCard.scriptList.get(0), "the script saved on closing is in the stack");
				PCARD.pc.stack.curCard.setScript(cardScript);
				ScriptEditor.leaveAlertForTest = null;
				TTalk.CallMessage("open stack "+TTalk.quoteLiteral(other.toString())+" in a new window", "", null, false, true);
				waitIdle();
				TTalk.resumeWindowStack(mainKey);
				waitIdle();
				GStackWindow.closeStack(TTalk.windowStackKey(other.toString()));
				waitIdle();

				// a card with spawned things left for another window (2D Camera & Input Lab's contents, sprite "Hero"): the stack is
				// read again on its return and what spawn made is not saved, so the card is opened again to make it (openCard after
				// resumeStack); a card with none comes back with resumeStack only, as in HyperCard
				//(in front of the stack's script: its own openCard, from the start of this test, would take the message first)
				String navScript = PCARD.pc.stack.scriptList==null ? "" : String.join("\n", PCARD.pc.stack.scriptList);
				PCARD.pc.stack.setScript("on resumeStack\nglobal gNav3\nput \"resume,\" after gNav3\nend resumeStack\n"
					+"on openCard\nglobal gNav3, gSpawnAgain\nput \"card,\" after gNav3\nif gSpawnAgain is true then spawn shape \"Spark\" at 20,20\nend openCard\n"+navScript);
				assertEquals("true", run("global gNav3, gSpawnAgain\nput empty into gNav3\nput true into gSpawnAgain\nspawn shape \"Spark\" at 20,20\n"
					+"return there is a shape \"Spark\""), "spawned on Main's card");
				TTalk.CallMessage("open stack "+TTalk.quoteLiteral(other.toString())+" in a new window", "", null, false, true);
				waitIdle();
				TTalk.resumeWindowStack(mainKey);
				waitIdle();
				assertEquals("Main|resume,card,|true", run("return the short name of this stack")+"|"+run("global gNav3\nreturn gNav3")+"|"
					+run("return there is a shape \"Spark\""), "back with its spawned things gone: resumeStack, then openCard makes them again");
				run("global gNav3, gSpawnAgain\nput empty into gNav3\nput false into gSpawnAgain\ndelete spawned");
				TTalk.CallMessage("open stack "+TTalk.quoteLiteral(other.toString())+" in a new window", "", null, false, true);
				waitIdle();
				TTalk.resumeWindowStack(mainKey);
				waitIdle();
				assertEquals("Main|resume,", run("return the short name of this stack")+"|"+run("global gNav3\nreturn gNav3"), "nothing spawned: resumeStack only");
				PCARD.pc.stack.setScript(navScript);
				GStackWindow.closeStack(TTalk.windowStackKey(other.toString()));
				waitIdle();
			}

			// 特集2「HyperCard Forever」/3 の再確認(2026-10-18)。値は VM 上の HyperCard J-2.3 で確かめたもの
			{
				// "in" for "of" after a chunk (probes G In 01-16); 全国主要市外局番2.3's find line REG in bg fld "DATA" finds the line's text
				assertEquals("3|bb,cc|aa Z|dd", run("put \"aa bb,cc\" & return & \"dd ee\" & return & \"gg\" into v\nput the number of lines in v & \"|\" & word 2 in line 1 of v into r\n"
					+"put \"Z\" into word 2 in line 1 in v\nput \"|\" & line 1 of v & \"|\" & word 1 of line 2 in v after r\nreturn r"), "a chunk's in is of");
				String scratchNumber = run("return the number of cd fld \"Scratch\"");
				assertEquals("char 6 to 9 of card field "+scratchNumber+"|true", run("put \"qqya\" & return & \"qqzz\" & return & \"qqxx\" into cd fld \"Scratch\"\nput 2 into REG\n"
					+"find line REG in cd fld \"Scratch\"\nput the foundChunk into r\nput empty into cd fld \"Scratch\"\nput \"|\" & (\"a\" is in line 1 in \"a\" & return & \"b\") after r\nreturn r"),
					"find line REG in fld finds that line's text; is in stays an operator");
				// …and a handler sending itself from an if stops with "Too much recursion" on the script thread, which lives on
				// (the Java stack overflowed first at 239 levels and the thread died)
				Thread scriptThread = TTalk.talk;
				long errorsBefore = TTalk.lastErrorTime;
				String firstScript = PCARD.pc.stack.curCard.scriptList==null ? "" : String.join("\n", PCARD.pc.stack.curCard.scriptList);
				PCARD.pc.stack.curCard.setScript(firstScript+"\non deepSendProbe n\nif n > 0 then\nsend \"deepSendProbe\" && n-1 to me\nend if\nend deepSendProbe");
				TTalk.CallMessage("deepSendProbe 400", "", PCARD.pc.stack.curCard, false, true);
				waitIdle();
				assertTrue(TTalk.talk==scriptThread && scriptThread.isAlive(), "the script thread outlives a deep recursion");
				assertTrue(TTalk.lastErrorTime!=errorsBefore, "too much recursion is a script error");
				PCARD.pc.stack.curCard.setScript(firstScript);
				TTalk.stop = false;
				// set loc of line i of v (v holding buttons' names: ﾊｲﾊﾟｰｼｭｰﾃｨﾝｸﾞ v1.2.3): HyperCard J-2.3 stops, HyperZebra is lenient
				assertEquals("300,200", run("put the loc of cd btn \"Check\" into old\nput \"x\" & return & the name of cd btn \"Check\" into v\nset loc of line 2 of v to 300,200\n"
					+"put the loc of cd btn \"Check\" into r\nset the loc of cd btn \"Check\" to old\nreturn r"), "set a property of a line holding a button's name");
				// go … in new window, without "a" (ShowObjects: go to stack (bg fld "stackname") in new window)
				String mainKey = TTalk.windowStackKey(PCARD.pc.stack.path);
				run("go stack \""+other+"\" in new window");
				waitIdle();
				assertEquals("Other|1", run("return the short name of this stack")+"|"+TTalk.windowStacks.size(), "go … in new window keeps the stack left in its window");
				TTalk.resumeWindowStack(mainKey);
				waitIdle();
				GStackWindow.closeStack(TTalk.windowStackKey(other.toString()));
				waitIdle();
				assertEquals("Main|0", run("return the short name of this stack")+"|"+GStackWindow.count(), "back in Main");
			}

			// paint scripting (らくがきカレンダー's stamps): on a card of its own, removed afterwards
			String cardsBefore = run("return the number of cards");
			run("go first\ndoMenu \"New Card\"");
			for(int i=0; i<50 && !"2".equals(run("return the number of this card")); i++) Thread.sleep(100); //the menu's new card comes through the script queue
			waitIdle();
			String stampCard = run("return the id of this card");
			run("choose brush tool\ndrag from 30,250 to 70,290\nchoose select tool\ndrag from 20,240 to 100,300\ndoMenu \"Select\"");
			FloatingSelection stamp = PaintTool.floating();
			assertTrue(stamp!=null && stamp.bounds().x>=24 && stamp.bounds().x+stamp.bounds().width<=80,
				"a scripted drag with the select tool selects at once; doMenu \"Select\" tightens it to the picture: "+(stamp==null ? null : stamp.bounds()));
			java.awt.Rectangle copied = stamp==null ? new java.awt.Rectangle() : stamp.bounds();
			run("doMenu \"Copy Picture\"\ndoMenu \"Paste Picture\"");
			FloatingSelection pastedStamp = PaintTool.floating();
			assertTrue(pastedStamp!=null && pastedStamp.bounds().getLocation().equals(copied.getLocation()), "Paste Picture puts HyperZebra's own copy where it was copied: "+(pastedStamp==null ? null : pastedStamp.bounds()));
			//背景用ﾊﾟﾀｰﾝｼﾞｪﾈﾚｰﾀｰ: choose item n of toolList tool - the words before tool are an expression
			assertEquals("regular polygon tool", run("put \"rect,oval,round Rect,regular poly\" into txTool\nput 4 into NoTool\nchoose item NoTool of txTool tool\nreturn the tool"),
				"choose <expression> tool");
			run("choose browse tool");

			// お絵かきのスクリプト: drag は一度に描かれ(途中の位置は省かれる)、絵の保存は別スレッドで変わった絵だけ
			String cardsBeforePaint = run("return the number of cards");
			run("go first\ndoMenu \"New Card\"");
			for(int i=0; i<50 && !"2".equals(run("return the number of this card")); i++) Thread.sleep(100); //the menu's new card comes through the script queue
			waitIdle();
			run("choose line tool\ndrag from 30,40 to 200,40\ndrag from 30,60 to 200,60\ndoMenu \"Undo Paint\"");
			assertTrue(PCARD.pc.mainImg.getRGB(100, 40)==0xFF000000, "the first line stays after Undo Paint");
			assertTrue(PCARD.pc.mainImg.getRGB(100, 60)>>>24==0, "the second line is undone");
			run("doMenu \"Redo Paint\"\ndrag from 30,80 to 200,80\ndrag from 30,100 to 200,100\ndoMenu \"Undo Paint\"\ndoMenu \"Undo Paint\"\ndoMenu \"Redo Paint\"");
			assertTrue(PCARD.pc.mainImg.getRGB(100, 60)==0xFF000000 && PCARD.pc.mainImg.getRGB(100, 80)==0xFF000000 && PCARD.pc.mainImg.getRGB(100, 100)>>>24==0, "Undo and Redo walk the lines drawn in a row");
			//HyperCard's own item name: doMenu "Undo" with a paint tool takes back the drag, paced (dragSpeed) or at once
			//(HyperPiece 2 card 72: set dragSpeed to 100 / drag … / domenu "Undo")
			run("set dragSpeed to 2000\ndrag from 30,20 to 200,20\nset dragSpeed to 0\ndoMenu \"Undo\"");
			assertTrue(PCARD.pc.mainImg.getRGB(100, 20)>>>24==0, "doMenu \"Undo\" takes back a paced drag");
			run("drag from 30,25 to 200,25\ndoMenu \"undo\"");
			assertTrue(PCARD.pc.mainImg.getRGB(100, 25)>>>24==0 && PCARD.pc.mainImg.getRGB(100, 80)==0xFF000000, "and a drag at once, nothing before it");
			run("doMenu \"Redo\"");
			assertTrue(PCARD.pc.mainImg.getRGB(100, 25)==0xFF000000, "doMenu \"Redo\" brings it back");
			run("choose rectangle tool\nset the multiple to true\nset the multiSpace to 20\ndrag from 30,120 to 200,200\nset the multiple to false");
			assertTrue(PCARD.pc.mainImg.getRGB(30+60, 120)==0xFF000000, "Draw Multiple keeps the shapes along the drag: the top edge");
			assertTrue(PCARD.pc.mainImg.getRGB(140, 160)>>>24!=0 || PCARD.pc.mainImg.getRGB(120, 150)>>>24!=0 || PCARD.pc.mainImg.getRGB(100, 148)>>>24!=0, "and the corners between");
			run("set the multiple to false\nchoose oval tool\ndrag from 250,120 to 340,200\nchoose line tool\ndrag from 250,220 to 340,220");
			assertTrue(PCARD.pc.mainImg.getRGB(295, 120)==0xFF000000 && PCARD.pc.mainImg.getRGB(295, 220)==0xFF000000 && PCARD.pc.mainImg.getRGB(295, 160)>>>24==0, "a shape does not carry the one before it");
			run("choose browse tool");
			OCard painted = PCARD.pc.stack.curCard;
			java.io.File paintedFile = new java.io.File(PCARD.pc.stack.file.getParentFile(), painted.bitmapName);
			PictureSaver.flush();
			assertTrue(javax.imageio.ImageIO.read(paintedFile).getRGB(100, 40)==0xFF000000, "the card's picture is in its file");
			long saved = paintedFile.lastModified();
			byte[] savedBytes = Files.readAllBytes(paintedFile.toPath());
			Thread.sleep(20);
			run("choose oval tool\nchoose browse tool");
			assertTrue(PictureSaver.pending(paintedFile)==null, "a picture left as it was is not saved");
			PictureSaver.flush();
			assertTrue(paintedFile.lastModified()==saved && Arrays.equals(savedBytes, Files.readAllBytes(paintedFile.toPath())), "nor rewritten");
			run("choose line tool\ndrag from 30,300 to 200,300\nchoose browse tool");
			assertTrue(PictureSaver.pending(paintedFile)!=null, "a changed picture waits for its thread");
			run("go prev\ngo next");
			assertTrue(PCARD.pc.stack.curCard.pict.getRGB(100, 300)==0xFF000000, "coming back shows the picture before it reaches the file");
			PictureSaver.flush();
			assertTrue(javax.imageio.ImageIO.read(paintedFile).getRGB(100, 300)==0xFF000000, "and it reaches the file");
			run("go prev\ngo next");
			java.awt.image.BufferedImage shownPicture = PCARD.pc.stack.curCard.pict;
			run("go prev\ngo next");
			assertTrue(PCARD.pc.stack.curCard.pict==shownPicture, "a card shows the same image each time: it stays on the graphics card");
			run("choose line tool\ndrag from 30,320 to 200,320\nchoose browse tool");
			assertTrue(shownPicture.getRGB(100, 320)>>>24==0, "painting does not reach the shared image");
			assertTrue(PCARD.pc.stack.curCard.pict.getRGB(100, 320)==0xFF000000, "the card shows the new picture");
			PictureSaver.flush();

			// 再描画: 移動の前後の2か所は1回の描画にまとまり、lock screen の前に出た要求はロック中に描かれる(これがロック前のコマ)
			class CountingManager extends CardRepaintManager {
				volatile int paints;
				@Override public void paintDirtyRegions(){ paints++; super.paintDirtyRegions(); }
			}
			CountingManager counting = new CountingManager();
			javax.swing.RepaintManager cardManager = javax.swing.RepaintManager.currentManager(PCARD.pc.mainPane);
			javax.swing.SwingUtilities.invokeAndWait(() -> javax.swing.RepaintManager.setCurrentManager(counting));
			try{
				Thread.sleep(30);
				int[] before = {counting.paints};
				boolean[] held = new boolean[1];
				javax.swing.SwingUtilities.invokeAndWait(() -> {
					PCARD.pc.mainPane.repaint(0, 0, 10, 10);
					PCARD.pc.mainPane.repaint(100, 100, 10, 10);
					held[0] = counting.hasPendingFrame();
				});
				javax.swing.SwingUtilities.invokeAndWait(() -> {});
				Thread.sleep(30);
				assertTrue(!held[0] && counting.paints==before[0]+1, "the old and the new place of a move are one paint: "+(counting.paints-before[0]));
				javax.swing.SwingUtilities.invokeAndWait(() -> {
					PCARD.pc.mainPane.repaint(0, 0, 10, 10);
					PCARD.pc.mainPane.repaint(100, 100, 10, 10);
				});
				javax.swing.SwingUtilities.invokeAndWait(() -> PCARD.pc.mainPane.repaint(50, 50, 10, 10)); //the next frame: held back
				boolean waited = counting.hasPendingFrame();
				int beforeLock = counting.paints;
				VEffect.lockLazily();
				for(int i=0; i<100 && counting.hasPendingFrame(); i++) Thread.sleep(5);
				javax.swing.SwingUtilities.invokeAndWait(() -> {});
				Thread.sleep(20);
				assertTrue(!waited || counting.paints>beforeLock, "the frame before lock screen is still painted");
			}finally{
				VEffect.lazyLock = false;
				HZ.lockedScreen = false;
				javax.swing.SwingUtilities.invokeAndWait(() -> javax.swing.RepaintManager.setCurrentManager(cardManager));
				PCARD.pc.mainPane.repaint();
			}
			TTalk.CallMessage("doMenu \"Delete Card\"", "", null, false, true);
			waitIdle();
			assertEquals(cardsBeforePaint, run("return the number of cards"), "the paint test's card is gone");
			TTalk.CallMessage("type \"B\" with commandKey", "", null, false, true);
			waitIdle();
			boolean bgAfterOne = HZ.editBackground;
			TTalk.CallMessage("type \"B\" with commandKey", "", null, false, true);
			waitIdle();
			assertTrue(bgAfterOne && !HZ.editBackground, "type \"B\" with commandKey toggles background editing from a script, browse tool too");
			{
				// type Q with cmdkey is File > Quit HyperCard (M.J.DASH's 筋肉終了): the doMenu goes along the message path (caught here, not passed)
				String mainScript = PCARD.pc.stack.scriptList==null ? "" : String.join("\n", PCARD.pc.stack.scriptList);
				PCARD.pc.stack.setScript(mainScript+"\non doMenu what\nglobal gQuitMenu\nif what is \"Quit HyperCard\" then put what into gQuitMenu\nelse pass doMenu\nend doMenu");
				TTalk.CallMessage("type Q with cmdkey", "", null, false, true);
				waitIdle();
				assertEquals("Quit HyperCard", run("global gQuitMenu\nreturn gQuitMenu"), "type Q with cmdkey chooses Quit HyperCard");
				PCARD.pc.stack.setScript(mainScript);
			}
			TTalk.CallMessage("go card id "+stampCard, "", null, false, true);
			waitIdle();
			TTalk.CallMessage("doMenu \"Delete Card\"", "", null, false, true);
			waitIdle();
			for(int i=0; i<50 && !cardsBefore.equals(run("return the number of cards")); i++) Thread.sleep(100);
			waitIdle();
			assertEquals(cardsBefore, run("go first\nreturn the number of cards"), "the stamp card is gone again");
			// doMenu "Delete Card" in a handler shows the card after the deleted one at once, card 1 after the last card (HC J-2.3
			// measured; newStack's `doMenu "Delete Card"` then `put … into cd fld archTest` stopped on the deleted card)
			//(on the script thread, as a handler runs it: the menu commands re-queue themselves from any other thread)
			TTalk.CallMessage("global gDelCard\ngo first\ndoMenu \"New Card\"\nset the name of this card to \"zzKeep\"\ngo first\ndoMenu \"New Card\"\n"
				+"put the number of this card into n\ndoMenu \"Delete Card\"\nput n & \"|\" & the number of this card & \"|\" & (the short name of this card is \"zzKeep\") into gDelCard\n"
				+"go last\ndoMenu \"New Card\"\ndoMenu \"Delete Card\"\nput \"|\" & the number of this card after gDelCard", "", null, false, true);
			waitIdle();
			assertEquals("2|2|true|1", run("global gDelCard\nreturn gDelCard"), "Delete Card goes to the next card at once");
			TTalk.CallMessage("go card \"zzKeep\"\ndoMenu \"Delete Card\"", "", null, false, true);
			waitIdle();
			for(int i=0; i<50 && !cardsBefore.equals(run("return the number of cards")); i++) Thread.sleep(100);
			waitIdle();
			assertEquals(cardsBefore, run("go first\nreturn the number of cards"), "the Delete Card test's cards are gone");
			// doMenu "Cut Card" (HyperCard's Edit menu, not HyperZebra's) is Copy Card and Delete Card; Paste Card puts the card back
			// after the current one (Developer's Library "Neue erste Karte": New Card, Cut Card, Paste Card)
			TTalk.CallMessage("global gCutCard\ngo first\ndoMenu \"New Card\"\nset the name of this card to \"zzCutA\"\ndoMenu \"New Card\"\n"
				+"set the name of this card to \"zzCutB\"\ngo card \"zzCutA\"\ndoMenu \"Cut Card\"\n"
				+"put the number of cards & \"|\" & the short name of this card into gCutCard\ndoMenu \"Paste Card\"\n"
				+"put \"|\" & the number of card \"zzCutB\" & \"|\" & the number of card \"zzCutA\" & \"|\" & the short name of this card after gCutCard", "", null, false, true);
			waitIdle();
			assertEquals((Integer.parseInt(cardsBefore)+1)+"|zzCutB|2|3|zzCutA", run("global gCutCard\nreturn gCutCard"), "Cut Card, then Paste Card after the card shown");
			TTalk.CallMessage("go card \"zzCutA\"\ndoMenu \"Delete Card\"\ngo card \"zzCutB\"\ndoMenu \"Delete Card\"", "", null, false, true);
			waitIdle();
			for(int i=0; i<50 && !cardsBefore.equals(run("return the number of cards")); i++) Thread.sleep(100);
			waitIdle();
			assertEquals(cardsBefore, run("go first\nreturn the number of cards"), "the Cut Card test's cards are gone");

			// New Background puts the new background right after the current card's in the list, and go next|prev bkgnd go to the
			// nearest card on another background (HyperCard J-2.3, measured in the 68K VM): cards Probe(1) A1(NewA) Reference(1) C1(NewC)
			run("go first\ndoMenu \"New Background\"");
			for(int i=0; i<50 && !"2".equals(run("return the number of this card")); i++) Thread.sleep(100);
			waitIdle();
			// and leaves the new background open for editing (HC J-2.3: the editBkgnd is true, New Field makes a bg field;
			// itch.io Desert of the Real names "background field 1" right after doMenu new field)
			assertEquals("true", run("return the editBkgnd"), "New Background turns background editing on");
			run("set the editBkgnd to false");
			run("set the name of this bg to \"NewA\"");
			run("go card \"Reference\"\ndoMenu \"New Background\"");
			for(int i=0; i<50 && !"4".equals(run("return the number of this card")); i++) Thread.sleep(100);
			waitIdle();
			run("set the editBkgnd to false");
			run("set the name of this bg to \"NewC\"");
			assertEquals("2|NewC|NewA|3", run("return the number of this bg & \"|\" & the short name of bg 2 & \"|\" & the short name of bg 3 & \"|\" & the number of bgs"),
				"New Background: the new background follows the current card's (bg 1 -> bg 2), not the end of the list");
			assertEquals("NewC|NewA", run("go card \"Reference\"\nreturn the short name of next bg & \"|\" & the short name of prev bg"),
				"next/prev bg are the backgrounds of the nearest cards on another one");
			assertEquals("2|Reference", run("go first\ngo next bkgnd\nput the number of this card into a\ngo next bkgnd\n"+
				"return a & \"|\" & the short name of this card"),
				"go next bkgnd goes to the nearest next card on another background, not that background's first card");
			assertEquals("4", run("go card \"Reference\"\ngo next bkgnd\nreturn the number of this card"), "go next bkgnd from Reference");
			TTalk.CallMessage("go card 4", "", null, false, true);
			waitIdle();
			TTalk.CallMessage("doMenu \"Delete Card\"", "", null, false, true);
			waitIdle();
			TTalk.CallMessage("go card 2", "", null, false, true);
			waitIdle();
			TTalk.CallMessage("doMenu \"Delete Card\"", "", null, false, true);
			waitIdle();
			for(int i=0; i<50 && !cardsBefore.equals(run("return the number of cards")); i++) Thread.sleep(100);
			waitIdle();
			assertEquals(cardsBefore+"|1", run("go first\nreturn the number of cards & \"|\" & the number of bgs"), "the new backgrounds are gone with their cards");

			// 表示の更新: カードの再描画は CardRepaintManager がフレームにまとめ、lock screen 中は描かない。
			// 効果なしの go は画面の絵を取らずに止め(VEffect.freezeScreen)、移動後は必ずロックが解ける
			run("go first");
			waitIdle();
			assertTrue(javax.swing.RepaintManager.currentManager(PCARD.pc.mainPane) instanceof CardRepaintManager, "the card's repaint manager is installed");
			OButton target = null;
			for(OButton b : PCARD.pc.stack.curCard.btnList) if("Icon Target".equals(b.name)) target = b;
			if(target!=null){
				java.awt.Point home = new java.awt.Point(target.left, target.top);
				run("repeat with x = 1 to 30\nset the topLeft of cd btn \"Icon Target\" to x, 40\nend repeat");
				javax.swing.SwingUtilities.invokeAndWait(() -> {});
				final OButton moved = target;
				int scale = (int)PCARD.scale();
				java.awt.Rectangle[] bounds = new java.awt.Rectangle[1];
				javax.swing.SwingUtilities.invokeAndWait(() -> bounds[0] = moved.getComponent().getBounds());
				assertEquals((30*scale)+","+(40*scale), bounds[0].x+","+bounds[0].y, "the button's component follows a loop of moves");
				//ロックの確認の間はアプリのスクリプトスレッドを止めておく(空いたときの returnToIdle がロックを解除するので)
				java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1), release = new java.util.concurrent.CountDownLatch(1);
				TTalk.runOnScriptThread(() -> { holding.countDown(); try{ release.await(); }catch(InterruptedException e){ Thread.currentThread().interrupt(); } });
				if(!holding.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("the script thread does not run queued actions");
				try{
				run("lock screen\nset the topLeft of cd btn \"Icon Target\" to 55,60");
				assertTrue(HZ.lockedScreen, "lock screen locks the screen");
				assertEquals("55,60", run("return the topLeft of cd btn \"Icon Target\""), "the script sees the move at once while the screen is locked");
				javax.swing.SwingUtilities.invokeAndWait(() -> bounds[0] = moved.getComponent().getBounds());
				//ロック中の画面は開始時のまま: 絵を取っているか、部品(Swing)がまだ動いていないか
				assertTrue(VEffect.oldoff!=null || bounds[0].x==30*scale, "the locked screen keeps showing the card as it was: "+bounds[0]);
				run("unlock screen");
				assertTrue(!HZ.lockedScreen && VEffect.oldoff==null, "unlock screen ends the lock");
				javax.swing.SwingUtilities.invokeAndWait(() -> bounds[0] = moved.getComponent().getBounds());
				assertEquals((55*scale)+","+(60*scale), bounds[0].x+","+bounds[0].y, "the move made under lock screen reaches the part at the unlock");
				//ほかの変更(EDT で行う変更: PCARD.runOnEDT)がロック中に入る直前には、ロック開始時の画面を絵にしておく
				run("lock screen\nset the topLeft of cd btn \"Icon Target\" to 70,60");
				PCARD.runOnEDT(() -> {});
				assertTrue(HZ.lockedScreen && VEffect.oldoff!=null, "a change outside the deferred part updates takes the picture of the locked screen first");
				run("unlock screen");
				}finally{ release.countDown(); }
				run("set the topLeft of cd btn \"Icon Target\" to "+home.x+","+home.y);
			}
			run("go next");
			assertTrue(!HZ.lockedScreen && VEffect.oldoff==null, "go without a visual effect leaves no lock and no picture behind");
			assertEquals("Reference", run("return the short name of this card"), "go next after the display checks");
			run("visual effect dissolve very fast\ngo first");
			assertTrue(!HZ.lockedScreen && VEffect.oldoff==null, "go with a visual effect leaves no lock behind");
			{
				//アプリのスクリプトスレッドが空いたときの returnToIdle がロックを解除しないよう、その間は止めておく
				java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1), release = new java.util.concurrent.CountDownLatch(1);
				TTalk.runOnScriptThread(() -> { holding.countDown(); try{ release.await(); }catch(InterruptedException e){ Thread.currentThread().interrupt(); } });
				if(!holding.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("the script thread does not run queued actions");
				try{
					assertEquals("true,true", run("lock screen\nput the lockScreen into a\ngo next\nput \",\" & the lockScreen after a\nunlock screen\nreturn a"),
						"go inside lock screen keeps the lock until unlock screen");
				}finally{ release.countDown(); }
			}
			assertTrue(!HZ.lockedScreen, "unlocked after go inside lock screen");
			PCARD.pc.stack.refreshRecentThumbnail();
			OStack.RecentCardEntry current = null;
			for(OStack.RecentCardEntry e : PCARD.pc.stack.recentCards) if(e.cardId==PCARD.pc.stack.curCard.id) current = e;
			assertTrue(current!=null && current.thumbnail!=null && current.thumbnail.getWidth()==64, "the current card's recent thumbnail is drawn when the Recent window opens");
			// The card window smaller than the card and its scroll, as HyperCard 2.4 does them (measured in the 68K VM, 2026-10-08;
			// SampleHyperCardStacks3: RDS experiments scroll a 192x160 window over a 1280-wide card, Year Calendar resizes its card)
			run("go first");
			String fullRect = run("return the rect of cd window");
			assertEquals("0,0", run("return the scroll of card window"), "the scroll of a full-size card window");
			assertEquals("0,0", run("set the scroll of card window to 100,50\nreturn the scroll of card window"), "a full-size window cannot scroll");
			assertEquals("208,150", run("put the rect of cd window into r\nset the rect of cd window to item 1 of r, item 2 of r, item 1 of r + 200, item 2 of r + 150\n"+
				"put the rect of cd window into r\nreturn (item 3 of r - item 1 of r) & \",\" & (item 4 of r - item 2 of r)"), "the card window's width is a multiple of 16");
			assertEquals("0,0", run("return the scroll of card window"), "a scroll set on the full window is not kept");
			String smallRect = run("return the rect of cd window");
			assertEquals("96,50", run("set the scroll of card window to 100,50\nreturn the scroll of card window"), "the scroll is kept within the card, h a multiple of 16");
			assertEquals(smallRect, run("return the rect of cd window"), "scrolling does not move the window");
			java.awt.Rectangle[] paneBounds = new java.awt.Rectangle[1];
			javax.swing.SwingUtilities.invokeAndWait(() -> paneBounds[0] = PCARD.pc.mainPane.getBounds());
			int scale = (int)Math.round(PCARD.scale());
			assertEquals((-96*scale)+","+(-50*scale), paneBounds[0].x+","+paneBounds[0].y, "the card pane is moved by the scroll");
			assertEquals("304,192", run("set the scroll of card window to 5000,5000\nreturn the scroll of card window"), "the scroll stops at the card's edge");
			assertEquals("0,0", run("set the scroll of card window to 0,0\nset the rect of cd window to "+fullRect+"\nreturn the scroll of card window"), "back to the full window");
			assertEquals(fullRect, run("return the rect of cd window"), "the full window is back");
			// set the rect of this card: the window becomes the whole card, centred where it was (HC J-2.3/2.4, 2026-10-08:
			// 64,69,576,411 -> 48,64,592,416 for 544x352; 勇者の石 grows its window from 120x72 to 480x290 this way)
			assertEquals("0,0,544,352|544,352|-16,-5", run("put the rect of this card into cr\nput the rect of cd window into w\n"+
				"set the rect of this card to 0,0,item 3 of cr + 20, item 4 of cr + 10\nput the rect of cd window into w2\n"+
				"put the rect of this card & \"|\" & (item 3 of w2 - item 1 of w2) & \",\" & (item 4 of w2 - item 2 of w2) & \"|\" & "+
				"(item 1 of w2 - item 1 of w) & \",\" & (item 2 of w2 - item 2 of w) into r\nset the rect of this card to cr\nreturn r"),
				"a card's width is a multiple of 32, and the window grows to the bigger card around its centre");
			assertEquals("0,0,512,342", run("return the rect of this card"), "the card size is back");
			assertEquals(fullRect, run("return the rect of cd window"), "the window is back at the card's size and place");
			assertEquals("128,72", run("put the rect of cd window into w\nset the rect of cd window to item 1 of w, item 2 of w, item 1 of w + 200, item 2 of w + 150\n"+
				"set the rect of this card to 0,0,120,72\nput the rect of cd window into w\nset the rect of this card to 0,0,512,342\n"+
				"return (item 3 of w - item 1 of w) & \",\" & (item 4 of w - item 2 of w)"), "a smaller card makes the window that card");
			assertEquals("512,342", run("put the rect of cd window into w\nreturn (item 3 of w - item 1 of w) & \",\" & (item 4 of w - item 2 of w)"),
				"a bigger card makes a window that was made smaller the whole card again");
			testHyperPiece2Cards();
			testHyperPiecePlusCards();
			testPaintMenuSelect();
			testClockRevertAndBrushDrag();
			testIconPlacement();
			testLockedStackCardCommands();
			testLockedStackRevert();
			testMixedChunkStyle();
			testBgHandlerPath();
			// close window "<stack name>" with no other stack window leaves the stack open (HyperCard J-2.3 and 2.4.1, probe groups
			// B17 Close Window Stack / B17 ZZ Close Window Other: the result is empty and the window stays, also after the handler;
			// sentMsg's stack "sentMsg" closes window "sentMsg" before its XCMD opens a window of that name)
			assertEquals("", run("close window \"Main\"\nreturn the result"), "close window \"<stack name>\": no result");
			waitIdle();
			assertTrue(PCARD.pc.stack.curCard!=null, "close window \"<stack name>\" leaves the only stack open");
		}catch(Throwable t){
			//途中で例外が出たときに残りを飛ばして「passed」と出さない
			failures++;
			System.out.println("FAIL: uncaught "+t);
			t.printStackTrace();
		}finally{
			System.out.println(failures==0 ? "NavigationTest passed." : "NavigationTest: "+failures+" failure(s)");
			System.exit(failures==0 ? 0 : 1);
		}
	}
}
