import java.awt.Window;
import java.io.File;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * This copy of HyperZebra's engine as the others see it ({@link StackSpaces}): made once in the main space and once in
 * every extra one. Public with a public {@link #start} because the other side loads it by reflection from another class loader.
 */
public final class StackSpace implements StackSpaces.Space {
	/** This is an extra space: a stack beside the first one, without the launcher and the process's own handlers (quit, Finder's documents). */
	static final boolean EXTRA = StackSpaces.isExtra(StackSpace.class.getClassLoader());
	static final StackSpace here = new StackSpace();

	private StackSpace() {}

	/** An extra space: its engine starts (StackSpaces.make, by reflection). */
	public static StackSpace start() {
		PCARD.startExtraSpace();
		watchOthers();
		return here;
	}

	// ------------------------------------------------------------------ what is open

	/** The stack being opened here ({@link TTalk#windowStackKey}): from the user's choice until its open messages were sent. */
	private volatile String opening;

	@Override public boolean free() {
		PCARD pc = PCARD.pc;
		return opening==null && (pc==null || pc.stack==null || pc.stack.curCard==null) && !TTalk.hasWindowStacks();
	}
	@Override public List<File> openStacks() { return GLauncher.openStacksHere(); }
	@Override public boolean isOnShow(File stack) { return GLauncher.isStackOnShowHere(stack); }
	@Override public String key(String path) { return TTalk.windowStackKey(path); }
	@Override public boolean holds(String key) {
		if(key==null) return false;
		if(key.equals(opening)) return true;
		if(key.equals(shownKey())) return true;
		synchronized(TTalk.windowStacks){ return TTalk.windowStacks.containsKey(key); }
	}
	private static String shownKey() {
		PCARD pc = PCARD.pc;
		OStack s = pc==null ? null : pc.stack;
		return s==null || s.curCard==null || s.path==null ? null : TTalk.windowStackKey(s.path);
	}

	// ------------------------------------------------------------------ open, front, close

	@Override public void open(File stack) { open(stack, true); }
	/** {@code newWindow}: a stack on show keeps a window of its own (as open stack … in a new window). */
	void open(File stack, boolean newWindow) {
		String key = TTalk.windowStackKey(stack.getPath());
		opening = key;
		Runnable r = () -> {
			try{
				if(PCARD.pc.stack==null) HZ.setStack(new OStack(PCARD.pc));
				if(newWindow) GIde.beforeUserOpen(); //a stack the user opens starts in browse, in the classic window
				PCARD.pc.stack.openStackFile(stack.getPath(), false, newWindow);
			}finally{
				//after the open messages queued just now (keep: an error in them drops the queue)
				TTalk.runOnScriptThread(() -> { if(key==null || key.equals(opening)) opening = null; }, true);
			}
		};
		if(!newWindow || SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r); //(at start-up on the main thread)
	}

	@Override public void bringToFront(File stack) {
		String key = TTalk.windowStackKey(stack.getPath());
		if(key.equals(opening)) return; //(its window comes up by itself)
		if(key.equals(shownKey())) GLauncher.bringCardWindowToFront();
		else TTalk.resumeWindowStack(key);
	}

	@Override public void close(File stack) {
		if(stack==null || isOnShow(stack)) PCARD.closeCurrentStack();
		else GStackWindow.closeStack(TTalk.windowStackKey(stack.getPath()));
	}
	@Override public void forceQuit() { PCARD.forceQuitStack(); }

	@Override public boolean release(String key, long millis) {
		long until = System.currentTimeMillis()+millis;
		boolean asked = false;
		while(holds(key)){
			if(!asked && !key.equals(opening)){
				asked = true;
				if(key.equals(shownKey())) PCARD.closeStackFromCloseBox(); //(its running handlers end, its close messages are sent, it is saved)
				else GStackWindow.closeStack(key);
			}
			if(System.currentTimeMillis()>until) return false;
			try{ Thread.sleep(20); }catch(InterruptedException e){ Thread.currentThread().interrupt(); return false; }
		}
		return true;
	}

	@Override public String quit() {
		PCARD.exiting = true;
		String why = QuitSequence.closeSpace();
		if(why!=null) PCARD.exiting = false;
		return why;
	}
	@Override public void quitStopped() { PCARD.exiting = false; }

	// ------------------------------------------------------------------ the stack on show

	@Override public boolean cardWindowShown() { return PCARD.pc!=null && PCARD.pc.isVisible(); }
	@Override public Window cardWindow() { return PCARD.pc; }
	@Override public boolean scriptIdle() { return TTalk.idle; }
	@Override public Thread scriptThread() { return TTalk.talk; }
	@Override public String[] onShow() {
		OStack s = PCARD.pc==null ? null : PCARD.pc.stack;
		OCard card = s==null ? null : s.curCard;
		return card==null ? null : new String[]{ s.width+"×"+s.height, card.getShortName() };
	}
	@Override public void fileCommand(String command) { GMenu.chooseFileCommand(command); }

	@Override public boolean commandQ(Window active) {
		if(MacAppHost.forwardCommandQ(active)) return true;
		if(!PCARD.isStackWindow(active)) return false;
		PCARD.closeCurrentStack();
		return true;
	}

	@Override public void serveLiveLink(java.net.Socket socket) { LiveLink.serve(socket); }

	// ------------------------------------------------------------------ settings

	@Override public void stackSettingsChanged(File stack) { StackSettings.changed(stack); }
	@Override public void translationChanged() { StackTranslation.settingsChanged(); }

	/** The settings of the launcher's pages are kept in statics: a change made in another space is read here as it is stored.
	 *  And whether the stack's game goes on (pauseWhenInactive), which hangs on every space's windows. */
	static void watchOthers() {
		try{ PCARD.preferences().addPreferenceChangeListener(e -> SwingUtilities.invokeLater(() -> PCARD.preferenceChanged(e.getKey()))); }
		catch(RuntimeException ignored){}
		//HyperZebra as a whole goes to the back or comes forward while another stack's window is the active one: this card window hears nothing of it
		java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("activeWindow", e -> {
			if(!StackSpaces.several() || PCARD.pc==null) return;
			Window w = (Window)e.getNewValue();
			GameLoop.hostActive(w!=null && (w==PCARD.pc || GToolBar.keepsPalettes(w) || Pidle.behindAnotherStack(w)));
		});
	}

	// ------------------------------------------------------------------ for this space's code

	/** The other spaces' stacks with this one's settings changed. */
	static void othersStackSettingsChanged(File stack) { for(StackSpaces.Space s : StackSpaces.all()) if(s!=here) s.stackSettingsChanged(stack); }
	static void othersTranslationChanged() { for(StackSpaces.Space s : StackSpaces.all()) if(s!=here) s.translationChanged(); }

	/** How long a stack going to one open in another space waits for that one to close. */
	private static final long RELEASE_MS = 8000;
	/**
	 * A script goes to a stack that runs in another space: it closes there first (its messages, its save), so one stack is
	 * never open - and written - twice. An error when it stays open there (its question whether to save was cancelled).
	 */
	static void claim(String path) throws xTalkException {
		if(!StackSpaces.several()) return;
		String key = TTalk.windowStackKey(path);
		StackSpaces.Space other = StackSpaces.heldElsewhere(here, key);
		if(other!=null && !other.release(key, RELEASE_MS))
			throw new xTalkException("The stack \""+StackFiles.displayName(new File(path))+"\" is open in another window and did not close");
	}

	/** A file the user opened that is a stack (or a ZIP, which may hold one), not a picture or a file of resources. */
	static boolean isStack(File f) {
		String p = f.getPath();
		if(f.isDirectory()) return p.toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") || new File(f, "_stack.xml").isFile() || new File(f, "toc.xml").isFile() || StackBundle.opensAsBundle(f);
		return p.toLowerCase(java.util.Locale.ROOT).endsWith(".xml") || StackBundle.opensAsBundle(f) || OStack.looksLikeHyperCardStack(p) || OStack.stackFileType(p) || ZipExpander.isZip(f);
	}

	/** A stack the user opens: it runs beside those already open (StackSpaces), or, without spaces, takes the card window. */
	static void openByUser(File f) {
		if(StackSpaces.enabled() && isStack(f)){
			//the usual case as before, at once: nothing open here (nor this stack elsewhere)
			if(!EXTRA && here.free() && StackSpaces.holding(f.getPath())==null) here.open(f);
			else StackSpaces.open(f);
			return;
		}
		here.open(f, true);
	}
}
