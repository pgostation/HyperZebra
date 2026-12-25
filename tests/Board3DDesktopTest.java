import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import javax.swing.*;
import javax.swing.text.JTextComponent;

/**
 * The desktop's input for parts put in the card's 3D space (3D-BASIC-SPEC-ja.md §4.6, 0.5): their views lie behind the
 * background's picture (showing, so a field can take the focus and typing); a press on a button's board in the 3D space's
 * view is the button's own press (its model pressed, then not); a press on a field's board puts its insertion point where the
 * ray hit; the parts' old rects are covered by the 3D space's view (a click there is not theirs).
 */
public class Board3DDesktopTest {
	static int checks;
	static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

	static int[] screen(Scene3DPart world, float[] p) {
		float[] s = Pick3D.project(world.scene().camera, p[0], p[1], p[2], world.shape.width, world.shape.height);
		check(s != null, "in view");
		return new int[]{Math.round(s[0]), Math.round(s[1])};
	}
	static void mouse(Component c, int id, int cardX, int cardY) {
		double k = PCARD.scale();
		int pad = ((OShape.ShapeView) c).shape.padding(); cardX += pad; cardY += pad; // (the view's padding round the card)
		c.dispatchEvent(new MouseEvent(c, id, System.currentTimeMillis(), id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK,
			(int) Math.round((cardX + 0.5) * k), (int) Math.round((cardY + 0.5) * k), 1, false, MouseEvent.BUTTON1));
	}

	static OCard card; static OButton b; static OField f; static PCARD frame; static Scene3DPart world; static JTextComponent t; static int rev;
	static void run() throws Exception {
		frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
		File folder = Files.createTempDirectory("board3d-desktop-test").toFile();
		frame.stack.file = new File(folder, "_stack.xml");
		frame.stack.width = 480; frame.stack.height = 320;
		card = AuthoringUndoTest.setup(frame.stack);
		frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
		b = new OButton(card, 1); b.name = "Sign"; b.left = 20; b.top = 20; b.width = 120; b.height = 40; b.style = 1;
		f = new OField(card, 2); f.name = "Note"; f.left = 20; f.top = 100; f.width = 200; f.height = 40;
		AuthoringUndoTest.add(card, b); AuthoringUndoTest.add(card, f);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		frame.mainPane.setPreferredSize(new Dimension(480 * (int) PCARD.scale(), 320 * (int) PCARD.scale()));
		frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		OCard.reloadCurrentCard();
		card = frame.stack.curCard;
		f.setText("hello there");

		// both into the 3D space, side by side in front of the default camera
		Part3DPlace.setProperty(b, "space3d", "world");
		Part3DPlace.setProperty(b, "position3d", "1.2,1.2,0");
		Part3DPlace.setProperty(b, "rotation3d", "0,0,0");
		Part3DPlace.setProperty(f, "space3d", "world");
		Part3DPlace.setProperty(f, "position3d", "-1.2,1.2,0");
		Part3DPlace.setProperty(f, "rotation3d", "0,0,0");
		OCard.reloadCurrentCard();
	}
	static void run2() throws Exception {
		world = Scene3DWorld.of(card, false);
		check(world != null && world.shape.view != null && world.shape.view.getParent() == frame.mainPane, "the card window has the 3D space's view");
		JComponent bv = b.getComponent(), fv = Board3DInput.view(f);
		check(bv != null && bv.isVisible() && fv != null && fv.isShowing(), "the parts' views still show (behind)");
		Component fieldTop = f.getComponent(); while (fieldTop.getParent() != frame.mainPane) fieldTop = fieldTop.getParent();
		int labelZ = frame.mainPane.getComponentZOrder(card.bg.label);
		check(frame.mainPane.getComponentZOrder(bv) > labelZ && frame.mainPane.getComponentZOrder(fieldTop) > labelZ, "behind the background's picture");
		OShape.ShapeView wv = world.shape.view;
		check(wv.contains((int) ((30 + world.shape.padding()) * PCARD.scale()), (int) ((30 + world.shape.padding()) * PCARD.scale())), "the button's old rect is covered by the 3D space's view");

		// a press on the button's board: the button's own press
		int[] sb = screen(world, new float[]{1.2f, 1.2f, 0});
		check(Scene3DWorld.targetAt(card, sb[0], sb[1]) == b, "the ray hits the button's board");
		mouse(wv, MouseEvent.MOUSE_PRESSED, sb[0], sb[1]);
		check(bv instanceof AbstractButton ab && ab.getModel().isPressed() && ab.getModel().isArmed(), "the button is pressed");
		mouse(wv, MouseEvent.MOUSE_RELEASED, sb[0], sb[1]);
		check(!((AbstractButton) bv).getModel().isPressed(), "and let go");

		// a press near the right end of the field's board: the insertion point there
		int[] sf = screen(world, new float[]{-1.2f + 0.95f, 1.2f, 0});
		check(Scene3DWorld.targetAt(card, sf[0], sf[1]) == f, "the ray hits the field's board");
		t = (JTextComponent) fv;
		t.setCaretPosition(0);
		mouse(wv, MouseEvent.MOUSE_PRESSED, sf[0], sf[1]);
		mouse(wv, MouseEvent.MOUSE_RELEASED, sf[0], sf[1]);
		check(t.getCaretPosition() > 5, "the insertion point where the board was pressed: " + t.getCaretPosition());
		// typing into it redraws the board
		rev = world.revision;
		t.replaceSelection("!");
	}
	static void run3() {
		check(t.getText().contains("!") && world.revision != rev, "the typing is in the field and the board is drawn again");
		Board3DInput.boards(card).forEach(o -> check(o.place3d != null, "board"));
		// the field's board turned away at a slant: a drag from near its left end to past its right edge selects to the end
		try { Part3DPlace.setProperty(f, "rotation3d", "0,50,0"); } catch (xTalkException e) { throw new RuntimeException(e); }
		OCard.reloadCurrentCard();
	}
	/** a point of the field's board (its own x and y, metres from its middle) on the screen */
	static int[] onBoard(float x, float y) {
		world.scene();
		float[] p = Math3D.transformPoint(f.place3d.node.world, x, y, 0);
		return screen(world, p);
	}
	static float half() { return f.width / world.settings("pixelspermeter").pixelsPerMeter / 2; }
	static void run4() {
		card = frame.stack.curCard; world = Scene3DWorld.of(card, false);
		OShape.ShapeView wv = world.shape.view;
		t = (JTextComponent) Board3DInput.view(f);
		float hw = half();
		int[] from = onBoard(-0.85f * hw, 0), past = onBoard(1.6f * hw, 0);
		check(Scene3DWorld.targetAt(card, from[0], from[1]) == f, "the ray hits the slanted board near its left end");
		check(Scene3DWorld.targetAt(card, past[0], past[1]) != f, "and past its right edge it does not");
		int[] mid = onBoard(0.3f * hw, 0);
		mouse(wv, MouseEvent.MOUSE_PRESSED, from[0], from[1]);
		int[] pressedAt = Board3DInput.lastPoint();
		check(pressedAt != null && pressedAt[0] < f.left + f.width / 4, "the press is near the field's left end: " + java.util.Arrays.toString(pressedAt));
		mouse(wv, MouseEvent.MOUSE_DRAGGED, mid[0], mid[1]);
		int[] midAt = Board3DInput.lastPoint();
		check(midAt[0] > f.left + f.width / 2 && midAt[0] < f.left + f.width, "dragged on along the slanted board: past its middle: " + java.util.Arrays.toString(midAt));
		mouse(wv, MouseEvent.MOUSE_DRAGGED, past[0], past[1]);
		int[] pastAt = Board3DInput.lastPoint();
		check(pastAt[0] > f.left + f.width && Math.abs(pastAt[1] - midAt[1]) <= 2, "dragged past its edge: the field is given a point past its right end (its selection runs to the end): " + java.util.Arrays.toString(pastAt));
		int[] back = onBoard(0.9f * hw, 0);
		mouse(wv, MouseEvent.MOUSE_DRAGGED, back[0], back[1]);
		mouse(wv, MouseEvent.MOUSE_RELEASED, back[0], back[1]); // (let go over the board: this test's window has no idle thread for one let go beside it)
		// a scrolling field on a board: the wheel over it scrolls it
		try { Part3DPlace.setProperty(f, "rotation3d", "0,0,0"); } catch (xTalkException e) { throw new RuntimeException(e); }
		f.style = 5;
		StringBuilder lines = new StringBuilder();
		for (int i = 1; i <= 40; i++) lines.append("line ").append(i).append('\n');
		f.setText(lines.toString());
		OCard.reloadCurrentCard();
	}
	static void run5() {
		card = frame.stack.curCard; world = Scene3DWorld.of(card, false);
		OShape.ShapeView wv = world.shape.view;
		JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, Board3DInput.view(f));
		check(sp != null, "a scrolling field has its scroll pane");
		int before = sp.getVerticalScrollBar().getValue();
		int[] c = onBoard(0, 0);
		int pad = world.shape.padding();
		double k = PCARD.scale();
		wv.dispatchEvent(new java.awt.event.MouseWheelEvent(wv, java.awt.event.MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0,
			(int) Math.round((c[0] + pad + 0.5) * k), (int) Math.round((c[1] + pad + 0.5) * k), 0, 0, 0, false,
			java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 2, 2.0));
		check(sp.getVerticalScrollBar().getValue() > before, "the wheel over its board scrolls it: " + before + " → " + sp.getVerticalScrollBar().getValue());
	}

	/**
	 * A board's picture is taken with Swing's double buffer off (PartViews.paintOffscreen): painted with it on, the part was
	 * painted into the window's back buffer and that region shown, so an opaque field put in the 3D space appeared on the card
	 * at its old rect, over the background's picture and the parts above it (3D Feature Lab, the memo and name tags)
	 */
	static void offscreenPicture() {
		javax.swing.RepaintManager rm = javax.swing.RepaintManager.currentManager(frame.mainPane);
		check(rm.isDoubleBufferingEnabled(), "Swing's double buffer is on to begin with");
		boolean[] seen = {true};
		JComponent part = new JComponent() {
			@Override protected void paintComponent(Graphics g) { seen[0] = javax.swing.RepaintManager.currentManager(this).isDoubleBufferingEnabled(); }
		};
		part.setOpaque(true);
		part.setBounds(0, 0, 40, 20);
		frame.mainPane.add(part);
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(40, 20, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		PartViews.paintOffscreen(part, g);
		g.dispose();
		frame.mainPane.remove(part);
		check(!seen[0], "the board's picture is painted without the window's double buffer");
		check(rm.isDoubleBufferingEnabled(), "and the double buffer is on again after it");
	}

	/**
	 * click at (a script's click, PointerUI) on the card's 3D space: the board under the point gets it (the button's own
	 * script), not the card; its old rect (its view lies there behind the background's picture) is not the button. Before,
	 * click at went to the 3D view's hidden shape: nodes and boards got nothing on the desktop (3D Mix Bug Hunt)
	 */
	static void scriptClick() throws Exception {
		int[][] at = new int[1][];
		SwingUtilities.invokeAndWait(() -> {
			try {
				world = Scene3DWorld.of(card, false);
				Part3DPlace.setProperty(b, "rotation3d", "0,0,0");
				OCard.reloadCurrentCard();
			} catch (xTalkException e) { throw new RuntimeException(e); }
			b.setScript("on mouseUp\n  set the name of me to \"Pressed\"\nend mouseUp");
			card.setScript("on mouseUp\n  set the name of this card to \"Clicked\"\nend mouseUp");
			at[0] = screen(world, new float[]{1.2f, 1.2f, 0});
			check(Scene3DWorld.targetAt(card, at[0][0], at[0][1]) == b, "the ray hits the button's board");
		});
		// (the statements run on the script thread, as the message box's; the presses above left their messages waiting for it)
		if (!TTalk.talk.isAlive()) TTalk.talk.start();
		Thread.sleep(800);
		b.name = "Sign";
		card.name = "";
		script("click at " + at[0][0] + "," + at[0][1]);
		waitFor(() -> b.name.equals("Pressed"));
		check(b.name.equals("Pressed"), "click at on the button's board runs the button's mouseUp: " + b.name);
		check(card.name.isEmpty(), "and not the card's: " + card.name);
		b.name = "Sign";
		script("click at " + (b.left + 10) + "," + (b.top + 10));
		waitFor(() -> "Clicked".equals(card.name));
		check("Clicked".equals(card.name), "click at on the button's old rect: the card gets it: " + card.name);
		check(b.name.equals("Sign"), "not the button");
	}
	/**
	 * mouseEnter on a node of the card's 3D space while a handler runs (a game loop's stepFrame): kept back and sent when it
	 * ends, as a button's (GUI.pointerEntered). Before, GShape dropped it and the node never had it (Prism Isles' map: hovering
	 * an island showed nothing while the map's stepFrame ran)
	 */
	static void hoverWhileBusy() throws Exception {
		script("create model3D \"Ball\"");
		script("set the primitive of model3D \"Ball\" to \"sphere 0.4\"");
		script("set the position of model3D \"Ball\" to 0,1.2,0");
		settle();
		card.setScript("on mouseEnter\n  if the short name of the target is \"Ball\" then set the name of this card to \"Entered\"\nend mouseEnter\n"
			+ "on busyFor\n  wait 90 ticks\nend busyFor");
		card.name = "";
		int[][] at = new int[1][];
		Component[] view = new Component[1];
		SwingUtilities.invokeAndWait(() -> {
			world = Scene3DWorld.of(card, false);
			at[0] = screen(world, new float[]{0, 1.2f, 0});
			view[0] = world.shape.view;
		});
		check(view[0] instanceof OShape.ShapeView, "the 3D space's view: " + view[0]);
		Thread.sleep(300);
		// a handler runs (as a game loop's stepFrame does): the script thread is in it, so nothing makes it idle meanwhile.
		// (Setting TTalk.idle from here raced with the script thread's own idle loop, which sets it again)
		script("busyFor");
		waitFor(() -> !TTalk.idle);
		check(!TTalk.idle, "the handler runs");
		SwingUtilities.invokeAndWait(() -> {
			Component c = view[0];
			double k = PCARD.scale();
			int pad = world.shape.padding();
			c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0,
				(int) Math.round((at[0][0] + pad + 0.5) * k), (int) Math.round((at[0][1] + pad + 0.5) * k), 0, false));
		});
		Thread.sleep(300);
		check(!TTalk.idle, "the handler still runs");
		check(card.name.isEmpty(), "not sent while the handler runs: " + card.name);
		waitFor(() -> TTalk.idle); // (the handler ended)
		GUI.flushPointerMessages(); // (the idle loop's, PCARD)
		waitFor(() -> "Entered".equals(card.name));
		check("Entered".equals(card.name), "the node's mouseEnter after the handler: " + card.name);
	}
	/**
	 * A drag on the card's 3D space with the desktop's mouse turns a camera that follows with followControl
	 * (FOLLOW-CAMERA-3D-SPEC-ja.md §3.3): the card's width across is 180°, and no mouseUp after it; a click (on the ball it
	 * follows: its mouseUp goes on to the card) still gets one
	 */
	static void lookByDrag() throws Exception {
		script("create camera3D \"Eye\"");
		script("set the followTarget of camera3D \"Eye\" to \"Ball\"");
		script("set the followLag of camera3D \"Eye\" to 0");
		script("set the followControl of camera3D \"Eye\" to true");
		script("set the camera of this card to \"Eye\"");
		settle();
		card.setScript("on mouseUp\n  set the name of this card to \"Up\"\nend mouseUp");
		card.name = "";
		ONode3D eye = Scene3DWords.node("Eye");
		check(eye != null && eye.followControl, "the camera is there and turned by the player");
		SwingUtilities.invokeAndWait(() -> {
			world = Scene3DWorld.of(card, false);
			OShape.ShapeView wv = world.shape.view;
			mouse(wv, MouseEvent.MOUSE_PRESSED, 40, 300);
			for (int x = 50; x <= 140; x += 10) mouse(wv, MouseEvent.MOUSE_DRAGGED, x, 300);
			mouse(wv, MouseEvent.MOUSE_RELEASED, 140, 300);
		});
		check(Math.abs(eye.followYaw + 100 * 180.0 / 480) < 0.01, "a drag 100 pixels across turned it 37.5°: " + eye.followYaw);
		Thread.sleep(400);
		settle();
		check(card.name.isEmpty(), "no mouseUp after the drag: " + card.name);
		float turned = eye.followYaw;
		int[][] ball = new int[1][];
		SwingUtilities.invokeAndWait(() -> { ball[0] = screen(world, Scene3DWords.node("Ball").worldPosition()); mouse(world.shape.view, MouseEvent.MOUSE_PRESSED, ball[0][0], ball[0][1]); });
		settle(); // (its mouseDown handled, as between a real press and its release)
		SwingUtilities.invokeAndWait(() -> mouse(world.shape.view, MouseEvent.MOUSE_RELEASED, ball[0][0], ball[0][1]));
		waitFor(() -> "Up".equals(card.name));
		check("Up".equals(card.name) && eye.followYaw == turned, "a click: its mouseUp, no turn: " + card.name);
	}
	/** Queued for the script thread, as the message box's line: it may run after this returns (settle waits for it) */
	static void script(String s) throws Exception {
		SwingUtilities.invokeAndWait(() -> { try { TTalk.doScriptforMenu(s); } catch (xTalkException e) { throw new RuntimeException(e); } });
	}
	/**
	 * Waits until the script thread ran all that is queued now: the queue goes in order, so what is put at its end runs last.
	 * (TTalk.idle alone does not tell: it is true before the thread takes the first line, and between two of them)
	 */
	static void settle() throws Exception {
		java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
		TTalk.runOnScriptThread(done::countDown);
		check(done.await(60, java.util.concurrent.TimeUnit.SECONDS), "the script thread ran what was queued");
		waitFor(() -> TTalk.idle);
	}
	static void waitFor(java.util.function.BooleanSupplier ok) throws InterruptedException {
		for (int i = 0; i < 100 && !ok.getAsBoolean(); i++) Thread.sleep(50);
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
			for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> {}); // (what the card's building put off)
			SwingUtilities.invokeAndWait(() -> { try { run2(); } catch (Exception e) { throw new RuntimeException(e); } });
			for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> {});
			SwingUtilities.invokeAndWait(Board3DDesktopTest::run3);
			for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> {});
			SwingUtilities.invokeAndWait(Board3DDesktopTest::run4);
			for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> {});
			SwingUtilities.invokeAndWait(Board3DDesktopTest::run5);
			SwingUtilities.invokeAndWait(Board3DDesktopTest::offscreenPicture);
			scriptClick();
			hoverWhileBusy();
			lookByDrag();
			System.out.println("Board3DDesktopTest ok (" + checks + " checks)");
		} catch (Throwable e) {
			e.printStackTrace();
			System.exit(1);
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
		}
		System.exit(0);
	}
}
