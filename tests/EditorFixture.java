import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JList;
import javax.swing.SwingUtilities;

/**
 * What the tests of the editing windows share: IdeTest's card window (card "Cover", buttons "Go" and "Secret"), the keyboard
 * focus as the test puts it - the machine's own, which another test's window can take, plays no part - and the clicks and keys
 * as a user makes them (a click presses before the field typed in loses the focus).
 */
final class EditorFixture {
	private EditorFixture() {}

	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static void equal(Object found, Object wanted, String message) {
		check(java.util.Objects.equals(found, wanted), message + ": " + found + " instead of " + wanted);
	}

	interface Work { void run() throws Exception; }
	static void edt(Work work) throws Exception {
		Throwable[] failure = {null};
		SwingUtilities.invokeAndWait(() -> { try { work.run(); } catch (Throwable e) { failure[0] = e; } });
		if (failure[0] instanceof Error e) throw e;
		if (failure[0] != null) throw (Exception) failure[0];
	}
	/** Waits for it to become true on the event thread; 20 s at most. */
	static void until(java.util.concurrent.Callable<Boolean> done, String what) throws Exception {
		boolean[] ok = {false};
		for (long end = System.currentTimeMillis() + 20000; ; Thread.sleep(20)) {
			edt(() -> ok[0] = done.call());
			if (ok[0]) return;
			check(System.currentTimeMillis() < end, "waited in vain: " + what);
		}
	}

	/** Where the keyboard is, and the active window with it: only what the test says. */
	static final class Focus extends DefaultKeyboardFocusManager {
		volatile Component owner;
		@Override public Component getFocusOwner() { return owner; }
		@Override public Component getPermanentFocusOwner() { return owner; }
		@Override public Window getFocusedWindow() { return owner == null ? null : SwingUtilities.getWindowAncestor(owner); }
		@Override public Window getActiveWindow() { return getFocusedWindow(); }
		@Override protected void enqueueKeyEvents(long after, Component until) {} // (no request of the focus is ever answered)
		@Override public boolean dispatchEvent(AWTEvent e) {
			return e instanceof FocusEvent
				|| e instanceof WindowEvent && e.getID() >= WindowEvent.WINDOW_ACTIVATED && e.getID() <= WindowEvent.WINDOW_LOST_FOCUS
				|| super.dispatchEvent(e);
		}
	}
	private static final Focus FOCUS = new Focus();

	/** The card window, with the IDE to be entered by the first editing tool chosen or without it. */
	static PCARD start(boolean ide, String language) throws Exception {
		System.setProperty("language", language);
		GIde.enabled = ide;
		GIde.usePrefs = false;
		CompactColorChooserPanel.usePrefs = false;
		ScriptWorkspace.usePrefs = false;
		PCARD.autoPartTool = false;
		var init = TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk = new TTalk();
		init.invoke(TTalk.talk);
		edt(() -> {
			KeyboardFocusManager.setCurrentKeyboardFocusManager(FOCUS);
			IdeTest.setUp();
		});
		return IdeTest.frame;
	}

	/** The keyboard goes to it (event thread): what had it hears so. */
	static void focus(Component to) {
		Component from = FOCUS.owner;
		FOCUS.owner = to;
		if (from != null && from != to) for (var l : from.getFocusListeners()) l.focusLost(new FocusEvent(from, FocusEvent.FOCUS_LOST, false, to));
		if (to != null && from != to) for (var l : to.getFocusListeners()) l.focusGained(new FocusEvent(to, FocusEvent.FOCUS_GAINED, false, from));
	}
	static void press(Component c, int x, int y, int modifiers) {
		c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK | modifiers, x, y, 1, false, MouseEvent.BUTTON1));
	}
	static void release(Component c, int x, int y, int modifiers) {
		c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), modifiers, x, y, 1, false, MouseEvent.BUTTON1));
	}
	/** A click that takes the keyboard: the press comes first, the field typed in loses the focus after it. */
	static void click(Component c, int x, int y) {
		press(c, x, y, 0);
		focus(c);
		release(c, x, y, 0);
	}
	static void clickRow(JList<?> list, int row) {
		Rectangle r = list.getCellBounds(row, row);
		click(list, r.x + Math.min(40, r.width / 2), r.y + r.height / 2);
	}
	/** A key pressed where the keyboard is. */
	static void key(int code, char typed) {
		Component c = FOCUS.owner;
		c.dispatchEvent(new KeyEvent(c, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code, typed));
		c.dispatchEvent(new KeyEvent(c, KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, KeyEvent.VK_UNDEFINED, typed));
		c.dispatchEvent(new KeyEvent(c, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, code, typed));
	}

	static <T> List<T> all(Container in, Class<T> type) {
		List<T> list = new ArrayList<>();
		for (Component c : in.getComponents()) {
			if (type.isInstance(c)) list.add(type.cast(c));
			if (c instanceof Container k) list.addAll(all(k, type));
		}
		return list;
	}
	static <T extends Component> T named(Container in, Class<T> type, String name) {
		for (T c : all(in, type)) if (name.equals(c.getName())) return c;
		throw new AssertionError("no " + type.getSimpleName() + " " + name);
	}
	static AbstractButton button(Container in, String text) {
		for (AbstractButton b : all(in, AbstractButton.class)) if (text.equals(b.getText())) return b;
		throw new AssertionError("no button " + text);
	}
	/** The window of that class on show, or null. */
	static <T extends Window> T window(Class<T> type) {
		for (Window w : Window.getWindows()) if (type.isInstance(w) && w.isShowing()) return type.cast(w);
		return null;
	}

	/** A field of the object, or of a class (static), declared there or above. */
	@SuppressWarnings("unchecked")
	static <T> T get(Object of, String field) throws Exception {
		for (Class<?> c = of instanceof Class<?> k ? k : of.getClass(); c != null; c = c.getSuperclass()) try {
			var f = c.getDeclaredField(field);
			f.setAccessible(true);
			return (T) f.get(of instanceof Class<?> ? null : of);
		} catch (NoSuchFieldException e) { /* above */ }
		throw new AssertionError("no field " + field);
	}

	/** The part as it is saved. */
	static String xml(OObject part) throws Exception {
		StringWriter text = new StringWriter();
		XmlOut out = Platform.get().xmlOut(text);
		out.writeStartElement("x");
		if (part instanceof OButton b) b.writeXML(out);
		else if (part instanceof OField f) f.writeXML(out);
		else ((OShape) part).writeXML(out);
		out.writeEndElement();
		out.close();
		return text.toString();
	}
	/** One step of Undo or Redo; false when there was none. */
	static boolean undo() {
		if (!PCARD.pc.stack.authoringUndo.canUndo()) return false;
		AuthoringUndoView.perform(false);
		return true;
	}
	static boolean redo() {
		if (!PCARD.pc.stack.authoringUndo.canRedo()) return false;
		AuthoringUndoView.perform(true);
		return true;
	}
}
