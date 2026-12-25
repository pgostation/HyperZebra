import java.awt.Dialog;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import javax.swing.JComponent;
import javax.swing.JMenu;

/**
 * Several stacks running at once (MULTI-STACK-ja.md). HyperZebra's engine - the script thread, the card window, the
 * globals, the menus - keeps its state in statics, one stack on show. A second stack the user opens gets a <em>space</em>:
 * the same classes loaded again by a class loader of its own ({@link Loader}), so with its own statics, its own script
 * thread and its own card window, in the same process.
 *
 * <p>The main space is the usual one: the launcher, the Mac programs, the first stack. This class, the launcher's store
 * (LauncherStore, AppSettings), what was copied (SharedClipboard) and the stack files' working folders (StackBundle) are the only ones all spaces share
 * ({@link #SHARED}). What crosses between spaces is made of the JDK's types and these: package-private access does not
 * work between class loaders, so everything another space uses is public.
 */
public final class StackSpaces {
	private StackSpaces() {}

	/** What one space does for the others (StackSpace, made in each). */
	public interface Space {
		/** Nothing open and nothing being opened: a stack can be opened here without another one leaving the card window. */
		boolean free();
		/** Its open stacks as the launcher lists them, the one on show first. */
		List<File> openStacks();
		boolean isOnShow(File stack);
		/** Whether this stack (TTalk.windowStackKey) is open here, Home included, or being opened. */
		boolean holds(String key);
		String key(String path);
		/** Opens a stack the user chose (any thread). */
		void open(File stack);
		void bringToFront(File stack);
		/** Close Stack; null: the stack on show. */
		void close(File stack);
		void forceQuit();
		/** Closes the stack for another space that goes to it; false when it is still open after {@code millis} or was kept. */
		boolean release(String key, long millis);
		/** HyperZebra quits: closes everything open here; null when closed, else why the quit stops. */
		String quit();
		void quitStopped();
		boolean cardWindowShown();
		Window cardWindow();
		boolean scriptIdle();
		Thread scriptThread();
		/** {the card's size, the card's name} of the stack on show (null: nothing). */
		String[] onShow();
		/** A File menu command of the stack on show (the launcher's export). */
		void fileCommand(String command);
		/** Cmd-Q with this window of the space in front: the program or the stack it belongs to closes; false: HyperZebra quits. */
		boolean commandQ(Window active);
		/** A stack's own settings (Individual Stack Settings), or the translation settings, changed in another space. */
		void stackSettingsChanged(File stack);
		void translationChanged();
		/** An AI assistant's connection (LiveLink) is served here. */
		void serveLiveLink(java.net.Socket socket);
	}

	/** What the main space's launcher does for the stacks of the others (GLauncher). */
	public interface Launcher {
		Window window();
		Rectangle dialogArea(Window owner);
		void show(boolean front);
		void showIfNothingOpen();
		void showFailure(String path, String reason);
		void showStatus(String message);
		JMenu dockMenu();
		void openFiles(List<File> files, boolean askStacks);
		void quit();
		/** The menu item Allow AI Assistant Connections (LiveLink.setAllowed). */
		String allowLiveLink(boolean on);
	}

	/** The repaint requests of a space's card (CardRepaintManager): Swing has one RepaintManager for the whole process. */
	public interface CardPaints {
		/** True when the component is in this space's card window: the request was taken. */
		boolean dirty(JComponent c, int x, int y, int w, int h);
		void painting();
		Rectangle waiting(JComponent c);
		void clean(JComponent c);
	}
	/** Swing's own addDirtyRegion, below the main space's manager. */
	public interface DirtySink { void add(JComponent c, int x, int y, int w, int h); }

	// ------------------------------------------------------------------ the list

	private static volatile Space main;
	private static final List<Space> extras = new CopyOnWriteArrayList<Space>();
	private static volatile Space last;
	public static volatile Launcher launcher;
	/** -Dhz.spaces=false: a stack opened over another one gets a window of its own as with "in a new window" (one runs). */
	private static final boolean ENABLED = !"false".equals(System.getProperty("hz.spaces"));

	/** The main space, once the launcher is there. Without it (tests, a portable program) everything stays as with one stack. */
	public static void install(Space space, Launcher l) { main = space; launcher = l; }
	public static boolean enabled() { return ENABLED && main!=null; }
	public static Space main() { return main; }
	/** More than one space exists: windows, events and repaints have to be told apart. */
	public static boolean several() { return !extras.isEmpty(); }
	/** The main space first. */
	public static List<Space> all() {
		List<Space> r = new ArrayList<Space>();
		if(main!=null) r.add(main);
		r.addAll(extras);
		return r;
	}
	public static List<Space> extras() { return new ArrayList<Space>(extras); }
	/** The space whose window was in front last (an AI assistant's "the open stack"). */
	public static Space last() { Space s = last; return s!=null && !s.free() ? s : firstInUse(); }
	private static Space firstInUse() { for(Space s : all()) if(!s.free()) return s; return main; }
	public static void active(Space space) { last = space; }

	/** The space this stack is open in, or null. */
	public static Space holding(String path) {
		for(Space s : all()) if(s.holds(s.key(path))) return s;
		return null;
	}
	/** The same but not {@code own}. */
	public static Space heldElsewhere(Space own, String key) {
		for(Space s : all()) if(s!=own && s.holds(key)) return s;
		return null;
	}

	// ------------------------------------------------------------------ opening

	private static final Object opening = new Object();

	/**
	 * A stack the user opens runs beside the ones already open: it comes to the front where it is open, else a free space
	 * takes it, else a new one is made. Returns at once (a new space takes a moment to load).
	 */
	public static void open(final File stack) {
		Thread t = new Thread(() -> {
			synchronized(opening){ // (two files dropped together: the second sees the first one's space taken)
				Space s = holding(stack.getPath());
				if(s!=null){ s.bringToFront(stack); return; }
				s = freeSpace();
				if(s==null) try{ s = make(); }
				catch(Throwable e){
					e.printStackTrace();
					s = main; // as before: it takes the card window, the stack on show keeps a window of its own
				}
				s.open(stack);
			}
		}, "Open stack");
		t.setDaemon(true);
		t.start();
	}
	private static Space freeSpace() {
		for(Space s : all()) if(s.free()) return s;
		return null;
	}

	// ------------------------------------------------------------------ a new space

	/** The classes every space shares with the main one (their nested classes too); all else is loaded again. */
	public static final List<String> SHARED = List.of("StackSpaces", "LauncherStore", "AppSettings", "StackBundle", "SharedClipboard");

	static boolean shared(String name) {
		int dollar = name.indexOf('$');
		return SHARED.contains(dollar<0 ? name : name.substring(0, dollar));
	}

	/** HyperZebra's classes (all in the unnamed package) from the same files, not the application's own copies. */
	private static final class Loader extends URLClassLoader {
		static { registerAsParallelCapable(); }
		Loader(URL[] urls, ClassLoader parent) { super("HyperZebra stack", urls, parent); }
		@Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			if(name.indexOf('.')>=0 || shared(name)) return super.loadClass(name, resolve);
			synchronized(getClassLoadingLock(name)){
				Class<?> c = findLoadedClass(name);
				if(c==null) c = findClass(name);
				if(resolve) resolveClass(c);
				return c;
			}
		}
		// resources (lang/, godot/, extensions/) are the application's
		@Override public URL getResource(String name) { return getParent().getResource(name); }
	}

	/** The space whose classes this loader loaded (the main one for any other loader). */
	public static Space of(ClassLoader l) {
		if(l instanceof Loader) for(Space s : extras) if(s.getClass().getClassLoader()==l) return s;
		return main;
	}
	/** Whether a class loader is a space's (OwnWindows). */
	public static boolean isExtra(ClassLoader l) { return l instanceof Loader; }

	private static Space make() throws Exception {
		List<URL> urls = new ArrayList<URL>();
		for(String p : System.getProperty("java.class.path", "").split(File.pathSeparator)) if(!p.isEmpty()) try{ urls.add(new File(p).toURI().toURL()); }catch(MalformedURLException ignored){}
		Loader loader = new Loader(urls.toArray(new URL[0]), StackSpaces.class.getClassLoader());
		long start = System.nanoTime();
		Space s = (Space)Class.forName("StackSpace", true, loader).getMethod("start").invoke(null);
		extras.add(s);
		if(Boolean.getBoolean("hz.spaces.trace")) System.err.println("[spaces] "+extras.size()+" beside the main one, made in "+(System.nanoTime()-start)/1_000_000+" ms");
		return s;
	}

	// ------------------------------------------------------------------ AI assistants (LiveLink: the main space listens)

	/** The token of this run while the live link is on, else null. */
	public static volatile String liveLinkToken;
	public static final List<java.net.Socket> liveLinkSockets = new CopyOnWriteArrayList<java.net.Socket>();

	// ------------------------------------------------------------------ what Swing has only one of

	public static final List<CardPaints> cardPaints = new CopyOnWriteArrayList<CardPaints>();
	public static volatile DirtySink dirtySink;
	/** TimelineMouse's remapping of clicks, one of each space that needs it, in one pushed event queue. */
	public static final List<Predicate<MouseEvent>> mouseRemaps = new CopyOnWriteArrayList<Predicate<MouseEvent>>();
	/** The modal dialogs on show that keep only their own space waiting (OwnWindows.modalShown). */
	public static final List<Dialog> ownDialogs = new CopyOnWriteArrayList<Dialog>();
}
