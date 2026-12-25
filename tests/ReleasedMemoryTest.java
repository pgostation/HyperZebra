import java.awt.Window;
import java.awt.event.WindowEvent;
import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;

/**
 * What is over with is let go (the memory audit of 2026-12-24): a closed stack, though its translator, the names in its
 * scripts, its extensions and its functions compiled in place were kept for it; a PowerPC program that quit, with its memory;
 * a dialog closed with its close box. The static WeakHashMaps they were in held them, their values referring to their keys.
 */
public class ReleasedMemoryTest {
	private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("ok: " + what); }

	public static void main(String[] args) throws Exception {
		File dir = Files.createTempDirectory("hz-released").toFile();
		System.setProperty("hz.state.dir", new File(dir, "state").getPath());
		System.setProperty("hz.translate.helper", App68kTranslationTest.fakeHelper(dir).getPath());
		System.setProperty("hz.translate.stack", "ja");

		SwingUtilities.invokeAndWait(() -> {
			try { PCARD.pc = new PCARD(); HZ.setIntl(new International("English")); }
			catch (Exception e) { throw new RuntimeException(e); }
		});

		for (String what : new String[] { "nothing", "its translator", "its fields' translations", "its scripts' names", "its extensions", "its functions compiled in place", "the last messages sent to it", "its lines read into words" })
			released(used(dir, what), "a stack with " + what + " kept for it");

		settingsAndForget(dir);

		// the last program that quit is kept (MacApp68k.activeApplication); the one before it is not
		List<WeakReference<PpcRuntime>> programs = new ArrayList<>();
		for (int i = 0; i < 3; i++) PpcCarbonHarness.run("Released" + i, h -> programs.add(new WeakReference<>(h.rt)));
		released(programs.get(0), "the first PowerPC program");
		released(programs.get(1), "the second PowerPC program");

		dialogs();
		System.out.println("ReleasedMemoryTest: all passed");
		System.exit(0);
	}

	private static void waitFor(BooleanSupplier done, String what) throws Exception {
		for (int i = 0; i < 100 && !done.getAsBoolean(); i++) { System.gc(); Thread.sleep(50); }
		check(done.getAsBoolean(), what);
	}
	private static void released(WeakReference<?> ref, String what) throws Exception { waitFor(() -> ref.get() == null, what + " is let go"); }

	private static OStack stack(File dir) {
		OStack st = new OStack(null);
		st.name = "Kept";
		st.file = new File(dir, "Kept.hzb/_stack.xml"); st.path = st.file.getPath();
		st.rsrc = new Rsrc(st);
		st.setScript("on mouseUp\n  put twice(2)\nend mouseUp\nfunction twice n\n  return n * 2\nend twice");
		OCard card = new OCard(st);
		card.id = 1; card.bg = new OBackground(st); card.bg.id = card.bgid = 10;
		card.parent = card.bg; card.bg.parent = st;
		card.setScript(""); card.bg.setScript("");
		st.bgCacheList.add(card.bg);
		OField f = new OField(card, 5); f.setText("Hello world");
		card.partsList.add(f); card.fldList.add(f);
		st.cdCacheList.add(card);
		return st;
	}

	/** A stack that was used in one way, no longer referred to from here */
	private static WeakReference<OStack> used(File dir, String what) throws Exception {
		OStack st = stack(dir);
		switch (what) {
			case "its translator": {
				StackTranslation.State s = StackTranslation.state(st);
				check(s.translator != null && s == StackTranslation.state(st), "the stack has its translator, one");
				waitForLanguage(s);
				break;
			}
			case "its fields' translations": {
				StackTranslation.State s = StackTranslation.state(st);
				waitForLanguage(s);
				OField f = st.cdCacheList.get(0).fldList.get(0);
				StackTranslation.Shown shown = null;
				for (int i = 0; i < 200 && shown == null; i++) { shown = StackTranslation.field(f, f.getText()); Thread.sleep(25); }
				check(shown != null && shown == StackTranslation.field(f, f.getText()), "a field's translation, worked out once: " + (shown == null ? null : shown.text));
				break;
			}
			case "its scripts' names": {
				ScriptLint.Names n = ScriptLint.namesFor(st.cdCacheList.get(0));
				check(n != null && n.functions.contains("twice"), "the names in its scripts");
				break;
			}
			case "its extensions": {
				extension(st);
				List<StackExtensions.Loaded> l = StackExtensions.loaded(st);
				check(l.size() == 1 && l.get(0).owner == st && l.get(0) == StackExtensions.loaded(st).get(0), "its extension, loaded once: " + StackExtensions.problems(st));
				break;
			}
			case "its functions compiled in place": {
				OCard card = st.cdCacheList.get(0);
				Object fn = inline(card, "twice");
				check(fn != null && fn == inline(card, "twice"), "the function, read once");
				HZ.scriptEpoch++;
				check(inline(card, "twice") != fn, "read again when a script changed");
				break;
			}
			case "the last messages sent to it": {
				talk();
				OStack next = stack(dir);
				OField f = st.cdCacheList.get(0).fldList.get(0);
				TTalk.talk.objectRingArray[0] = st; TTalk.talk.objectRingArray[1] = f; TTalk.talk.objectRingArray[2] = next;
				TTalk.talk.messageRingArray[0] = "openStack"; TTalk.talk.messageRingArray[1] = "mouseUp"; TTalk.talk.messageRingArray[2] = "openStack";
				String[][] before = MessageWatcher.snapshot(TTalk.talk.messageRingArray, TTalk.talk.objectRingArray, 3);
				MessagePathTrace.clear();
				MessagePathTrace.handlerRan(1, "openCard", st, f, false, 0);
				MessagePathTrace.handlerRan(2, "mouseUp", f, st.cdCacheList.get(0), false, 0);
				MessagePathTrace.handlerRan(3, "openStack", next, next, false, 0);
				PCARD.pc.stack = next;
				st.curCard = st.cdCacheList.get(0);
				st.clean();
				check(MessagePathTrace.recent().size() == 1 && MessagePathTrace.recent().get(0).target == next, "the script editor's message paths: the open stack's stay");
				check(java.util.Arrays.deepEquals(before, MessageWatcher.snapshot(TTalk.talk.messageRingArray, TTalk.talk.objectRingArray, 3)), "the Message Watcher still names its objects");
				check(TTalk.talk.objectRingArray[2] == next, "another stack's stay as they are");
				break;
			}
			case "its lines read into words": {
				talk();
				PCARD.pc.stack = st;
				TTalk.fullresolution("put 1 + 2 into x", new ArrayList<>(), new ArrayList<>(), new java.util.TreeSet<>(), true);
				PCARD.pc.stack = stack(dir);
				break;
			}
			default:
		}
		return new WeakReference<>(st);
	}
	private static void waitForLanguage(StackTranslation.State s) throws Exception {
		for (int i = 0; i < 400 && s.translator.from() == null; i++) Thread.sleep(25);
		check(s.translator.from() != null, "its language was found");
	}
	private static void talk() throws Exception {
		if (TTalk.talk == null) { // (the word lists)
			Method init = TTalk.class.getDeclaredMethod("init");
			init.setAccessible(true);
			TTalk.talk = new TTalk();
			init.invoke(TTalk.talk);
		}
	}
	private static Object inline(OObject start, String name) throws Exception {
		talk();
		Method of = Class.forName("TalkJit$Inline").getDeclaredMethod("of", OObject.class, String.class);
		of.setAccessible(true);
		return of.invoke(null, start, name);
	}
	private static void extension(OStack st) {
		StackExtensions.resolver = (s, d, lock) -> ThirdPartyExtension.read(new java.util.TreeMap<>(Map.of(
			"hzext.json", "{\"id\":\"acme.kept\",\"name\":\"Kept\",\"version\":\"1.0.0\",\"words\":[\"shout\"],\"permissions\":[]}".getBytes(StandardCharsets.UTF_8),
			"script.hts", "function shout x\n  return x\nend shout\n".getBytes(StandardCharsets.UTF_8))));
		st.extensions = List.of("acme.kept@^1.0");
	}

	/** The stacks still open are found for a change of the settings or of the extensions */
	private static void settingsAndForget(File dir) throws Exception {
		OStack a = stack(dir), b = stack(dir);
		StackTranslation.State sa = StackTranslation.state(a), sb = StackTranslation.state(b);
		StackTranslation.settingsChanged();
		check(sa.translator.closed && sb.translator.closed && StackTranslation.state(a) != sa, "changed settings reach each open stack");
		extension(a); extension(b);
		StackExtensions.Loaded la = StackExtensions.loaded(a).get(0), lb = StackExtensions.loaded(b).get(0);
		StackExtensions.forget(a);
		check(StackExtensions.loaded(a).get(0) != la && StackExtensions.loaded(b).get(0) == lb, "one stack's extensions loaded again");
		StackExtensions.forgetAll();
		check(StackExtensions.loaded(b).get(0) != lb, "every stack's extensions loaded again");
	}

	private static void dialogs() throws Exception {
		OStack st = stack(new File("."));
		SwingUtilities.invokeAndWait(() -> {
			PCARD pc = PCARD.pc;
			pc.stack = st; st.curCard = st.cdCacheList.get(0);
			pc.mainPane = new MyPanel(pc); pc.mainPane.setLayout(null); pc.mainPane.setPreferredSize(new java.awt.Dimension(400, 280));
			pc.toolbar = new GToolBar(pc);
			pc.add(pc.mainPane); pc.pack(); pc.setVisible(true);
		});
		closed(GDialog.class, () -> new GDialog(PCARD.pc, "Message", null, "OK", null, null));
		closed(GDialog.class, () -> new GDialog(PCARD.pc, null, "Name?", "Ann", "Cancel", "OK", false));
		closed(GFontDialog.class, () -> new GFontDialog(PCARD.pc, "Helvetica", 12, 0, 0));
		closed(AuthDialog.class, () -> AuthDialog.openAuthDialog(PCARD.pc, "card", st.curCard));
		check(AuthDialog.authDialog == null, "the info window is closed for the menus too");
	}
	/** Opens a dialog, closes it as its close box does */
	private static void closed(Class<? extends Window> kind, Runnable open) throws Exception {
		SwingUtilities.invokeLater(open);
		Window[] found = new Window[1];
		for (int i = 0; i < 200 && found[0] == null; i++) {
			Thread.sleep(25);
			SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) if (kind.isInstance(w) && w.isShowing()) found[0] = w; });
		}
		check(found[0] != null, kind.getSimpleName() + " came up");
		Thread.sleep(150);
		SwingUtilities.invokeLater(() -> found[0].dispatchEvent(new WindowEvent(found[0], WindowEvent.WINDOW_CLOSING)));
		for (int i = 0; i < 100 && found[0].isDisplayable(); i++) Thread.sleep(25);
		check(!found[0].isDisplayable(), kind.getSimpleName() + " closed with its close box is disposed of");
	}
}
