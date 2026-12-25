import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.KeyboardFocusManager;
import java.awt.KeyEventDispatcher;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EventListener;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The windows of this space ({@link StackSpaces}) among all of the process's. AWT has one list of windows, one active
 * window and one stream of events for every stack that runs: code that looks at "all windows" or listens to "every key"
 * goes through here, so that a stack sees its own. While there is one space this is AWT's own answer.
 */
final class OwnWindows {
	private OwnWindows() {}

	private static final ClassLoader HERE = OwnWindows.class.getClassLoader();
	/** Whose class loader's code a window belongs to, once found. */
	private static final Map<Window, ClassLoader> known = Collections.synchronizedMap(new WeakHashMap<Window, ClassLoader>());

	/** The event source's window (or the window itself) is this space's. What nothing tells is the main space's. */
	static boolean ours(Object source) {
		if(!StackSpaces.several()) return true;
		Window w = source instanceof Window ? (Window)source : source instanceof Component ? javax.swing.SwingUtilities.getWindowAncestor((Component)source) : null;
		ClassLoader l = w==null ? null : loaderOf(w);
		return l==HERE || l==null && !StackSpace.EXTRA;
	}

	/** The space a window belongs to, or null for no window. */
	static StackSpaces.Space spaceOf(Window w) { return w==null ? null : StackSpaces.of(loaderOf(w)); }

	/** HyperZebra's code behind a window: its class, its owners', its contents', its listeners'; null when none of them tells. */
	private static ClassLoader loaderOf(Window w) {
		ClassLoader l = known.get(w);
		if(l!=null) return l;
		for(Window o = w; o!=null && l==null; o = o.getOwner()) l = codeOf(o.getClass());
		if(l==null) l = inside(w, 0);
		if(l==null) l = ofListeners(w);
		if(l!=null) known.put(w, l);
		return l;
	}
	private static ClassLoader codeOf(Class<?> c) {
		ClassLoader l = c.getClassLoader();
		return l==HERE || StackSpaces.isExtra(l) || l!=null && l==StackSpaces.class.getClassLoader() ? l : null;
	}
	private static ClassLoader inside(Container c, int depth) {
		if(depth>8) return null;
		for(Component child : c.getComponents()){
			ClassLoader l = codeOf(child.getClass());
			if(l==null) l = ofListeners(child);
			if(l==null && child instanceof Container) l = inside((Container)child, depth+1);
			if(l!=null) return l;
		}
		return null;
	}
	private static ClassLoader ofListeners(Component c) {
		List<EventListener> all = new ArrayList<EventListener>();
		Collections.addAll(all, c.getMouseListeners());
		Collections.addAll(all, c.getKeyListeners());
		Collections.addAll(all, c.getComponentListeners());
		if(c instanceof Window) Collections.addAll(all, ((Window)c).getWindowListeners());
		if(c instanceof javax.swing.AbstractButton) Collections.addAll(all, ((javax.swing.AbstractButton)c).getActionListeners());
		for(EventListener e : all){ ClassLoader l = codeOf(e.getClass()); if(l!=null) return l; }
		return null;
	}

	/** The active window when it is this space's, else null. */
	static Window active() {
		Window w = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		return w==null || ours(w) ? w : null;
	}
	/** This space's windows. */
	static Window[] all() {
		Window[] all = Window.getWindows();
		if(!StackSpaces.several()) return all;
		List<Window> mine = new ArrayList<Window>();
		for(Window w : all) if(ours(w)) mine.add(w);
		return mine.toArray(new Window[0]);
	}

	/** Toolkit.addAWTEventListener for the events of this space's windows; the listener to remove. */
	static AWTEventListener listen(AWTEventListener listener, long mask) {
		AWTEventListener own = (AWTEvent e) -> { if(ours(e.getSource())) listener.eventDispatched(e); };
		Toolkit.getDefaultToolkit().addAWTEventListener(own, mask);
		return own;
	}
	/** KeyboardFocusManager.addKeyEventDispatcher for the keys of this space's windows; the dispatcher to remove. */
	static KeyEventDispatcher keys(KeyEventDispatcher dispatcher) {
		KeyEventDispatcher own = e -> ours(e.getComponent()) && dispatcher.dispatchKeyEvent(e);
		KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(own);
		return own;
	}

	// ------------------------------------------------------------------ dialogs

	/**
	 * Before a modal dialog of a stack shows (answer, ask, HyperZebra's messages, the file choosers): it keeps this space's
	 * windows waiting, not the other stacks'. Java's application-modal dialogs block every window of the process but those
	 * excluded beforehand.
	 */
	static void modalShowing(Dialog d) {
		if(!StackSpaces.several()) return;
		known.put(d, HERE);
		StackSpaces.ownDialogs.remove(d);
		StackSpaces.ownDialogs.add(d);
		exclude();
	}
	/** The dialog is about to hide (the windows it blocked are judged again as it does), or has. */
	static void modalHiding(Dialog d) { if(StackSpaces.ownDialogs.remove(d)) exclude(); }

	/** Every window as the dialogs on show want it. */
	private static void exclude() { for(Window w : Window.getWindows()) exclude(w); }
	/** A window about to show while another space's dialog is up. */
	static void showing(Window w) { if(StackSpaces.several()) exclude(w); }
	private static void exclude(Window w) {
		ClassLoader space = mainForNull(loaderOf(w));
		boolean own = false, others = false;
		for(Dialog d : StackSpaces.ownDialogs) if(mainForNull(loaderOf(d))==space) own = true; else others = true;
		Dialog.ModalExclusionType type = others && (!own || StackSpaces.ownDialogs.contains(w)) ? Dialog.ModalExclusionType.APPLICATION_EXCLUDE : Dialog.ModalExclusionType.NO_EXCLUDE;
		if(w.getModalExclusionType()!=type) w.setModalExclusionType(type);
	}
	private static ClassLoader mainForNull(ClassLoader l) { return l!=null ? l : StackSpaces.class.getClassLoader(); }
}
