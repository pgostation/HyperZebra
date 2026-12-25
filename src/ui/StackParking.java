import java.util.HashMap;

/**
 * What is being edited in a stack left for a window of its own (GStackWindow: another stack opened in a new window, one
 * chosen from the IDE's stack list, a click on another stack's window). HyperCard 2.x keeps a stack's script windows open
 * when another stack's window comes to the front; HyperZebra runs only the frontmost stack and reads a stack again when it
 * comes back, so its edits are set aside here instead of being asked about: the script tabs and their unsaved text
 * (ScriptEditor.park, drafts of the stack's script history, on disk too), the resource working copy (ResSession.park)
 * and what the IDE had (GIde.park: provisional icons, the part selected, the resource list). They are the stack's again
 * when it comes back ({@link #unpark}). A stack closed from its window with unsaved edits comes back first, so that the
 * usual close question asks about them; quitting does the same for each of them.
 */
final class StackParking {
	private StackParking() {}

	private static final class Parked {
		ScriptEditor.Parked scripts;
		ResSession resources;
		GIde.Parked ide;
		boolean isEmpty() { return scripts==null && resources==null && ide==null; }
	}

	/** By window stack key (TTalk.windowStackKey). */
	private static final HashMap<String, Parked> parked = new HashMap<String, Parked>();

	private static String key(OStack stack) {
		return stack==null || stack.path==null ? null : TTalk.windowStackKey(stack.path);
	}

	/** The stack on show is left for a window of its own (TTalk.goToStack2, before it is written and dropped). */
	static void park(OStack stack) {
		String key = key(stack);
		if(key==null) return;
		Parked p = new Parked();
		p.scripts = ScriptEditor.park(stack);
		p.resources = ResSession.park(stack);
		p.ide = GIde.park(stack);
		synchronized(parked){
			if(p.isEmpty()) parked.remove(key);
			else parked.put(key, p);
		}
	}

	/** The stack left stayed on show (the other one could not be opened): what was set aside is its again. */
	static void cancel(OStack stack) {
		Parked p;
		synchronized(parked){ p = parked.remove(key(stack)); }
		if(p==null) return;
		if(p.resources!=null) p.resources.cancelPark(stack);
		ScriptEditor.cancelPark(stack, p.scripts); //its editor is still open: the drafts are its unsaved scripts again
		GIde.unpark(stack, p.ide);
	}

	/** A stack left for a window of its own is on show again ({@code stack}: it, read again). */
	static void unpark(OStack stack) {
		Parked p;
		synchronized(parked){ p = parked.remove(key(stack)); }
		if(p==null) return;
		if(p.resources!=null) p.resources.unpark(stack);
		GIde.unpark(stack, p.ide);
		ScriptEditor.unpark(stack, p.scripts);
	}

	/** Whether the stack of this window stack key has unsaved edits set aside (scripts, resources, provisional icons). */
	static boolean hasUnsaved(String key) {
		Parked p;
		synchronized(parked){ p = parked.get(key); }
		if(p==null) return false;
		return ScriptEditor.unsavedCount(p.scripts)>0 || p.resources!=null && p.resources.hasUnsaved() || p.ide!=null && !p.ide.icons.isEmpty();
	}

	/** The first window stack key with unsaved edits set aside, or null. */
	static String firstUnsaved() {
		java.util.List<String> keys;
		synchronized(parked){ keys = new java.util.ArrayList<String>(parked.keySet()); }
		for(String k : keys) if(hasUnsaved(k)) return k;
		return null;
	}

	/** The stack of this key is gone without coming back (closed from its window with nothing unsaved, the card window
	 *  closed). Script drafts that are still there stay on disk: they come back when the stack is opened again. */
	static void forget(String key) {
		Parked p;
		synchronized(parked){ p = parked.remove(key); }
		if(p==null) return;
		if(p.resources!=null) p.resources.dropParked();
	}

	/** Every stack in a window of its own is gone (the last card window closed). */
	static void forgetAll() {
		java.util.List<String> keys;
		synchronized(parked){ keys = new java.util.ArrayList<String>(parked.keySet()); }
		for(String k : keys) forget(k);
	}
}
