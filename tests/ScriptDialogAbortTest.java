import java.awt.Component;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.*;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

/**
 * Command-period while a script's answer or ask (or the built-in UxAnswer) is up, in a real card window with the real script thread and key
 * dispatcher: the dialog closes and the handler ends. Stacks with cantAbort and HyperZebra's own dialogs keep theirs.
 * Also the look and the answers of ask password in the same window.
 */
public class ScriptDialogAbortTest {
	static final String SCRIPT = String.join("\n",
		"on testAnswer", "global gState", "put \"before\" into gState", "answer \"Stop me\"", "put \"after\" && it into gState", "end testAnswer",
		"on testAsk", "global gState", "put \"before\" into gState", "ask \"Stop me\" with \"x\"", "put \"after\" && it into gState", "end testAsk",
		"on testClear", "global gState", "put \"before\" into gState", "ask password clear \"Secret?\" with \"abc\"", "put \"after\" && it && the result into gState", "end testClear",
		"on testHash", "global gState", "put \"before\" into gState", "ask password \"Secret?\" with \"abc\"", "put \"after\" && it into gState", "end testHash");
	static int failures = 0;
	static int errorDialogs = 0;
	static final TTalk reader = new TTalk();

	static void check(boolean ok, String name){ if(!ok){ failures++; System.out.println("FAIL: "+name); } }
	static void checkEquals(String expected, String actual, String name){ check(expected.equals(actual), name+": expected ["+expected+"] got ["+actual+"]"); }

	static String state() throws Exception {
		MemoryData m = new MemoryData();
		m.treeset = new java.util.TreeSet<String>();
		m.nameList = new java.util.ArrayList<String>();
		m.valueList = new java.util.ArrayList<String>();
		OCard card = PCARD.pc.stack.curCard;
		java.lang.reflect.Method ex = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
		ex.setAccessible(true);
		Object o = ex.invoke(reader, card, card, "test", "global gState\rreturn gState", m, new String[0], 1);
		java.lang.reflect.Field f = o.getClass().getDeclaredField("theResult");
		f.setAccessible(true);
		return (String)f.get(o);
	}

	static Window dialog(Predicate<Window> kind) throws Exception {
		for(int i=0; i<200; i++){
			for(Window w : Window.getWindows()) if(kind.test(w) && w.isShowing()) return w;
			Thread.sleep(25);
		}
		return null;
	}
	static boolean closes(Window w) throws Exception {
		for(int i=0; i<200 && w.isShowing(); i++) Thread.sleep(25);
		return !w.isShowing();
	}
	static void commandPeriod(Window w) throws Exception {
		Component typedIn = button(w);
		SwingUtilities.invokeAndWait(() -> typedIn.dispatchEvent(new KeyEvent(typedIn, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
			InputEvent.META_DOWN_MASK, KeyEvent.VK_PERIOD, '.')));
	}
	static JButton button(java.awt.Container c){
		for(Component k : c.getComponents()){
			if(k instanceof JButton) return (JButton)k;
			if(k instanceof java.awt.Container){ JButton b = button((java.awt.Container)k); if(b!=null) return b; }
		}
		return null;
	}
	static void click(Window w) throws Exception { JButton b = button(w); SwingUtilities.invokeAndWait(b::doClick); }
	static <T extends Component> T part(java.awt.Container c, Class<T> kind){
		for(Component k : c.getComponents()){
			if(kind.isInstance(k)) return kind.cast(k);
			if(k instanceof java.awt.Container){ T t = part((java.awt.Container)k, kind); if(t!=null) return t; }
		}
		return null;
	}

	/** ask password is ask's dialog with a hidden entry, as HyperCard J-2.3 in the VM shows it: no icon, the prompt inside. */
	static void askPassword() throws Exception {
		Predicate<Window> password = w -> w instanceof GDialog && part((java.awt.Container)w, JPasswordField.class)!=null;
		TTalk.CallMessage("testClear", PCARD.pc.stack.curCard);
		Window w = dialog(password);
		check(w!=null, "ask password comes up as ask's dialog");
		GDialog d = (GDialog)w;
		check(d.isUndecorated() && d.getTitle().isEmpty(), "ask password has no title bar");
		checkEquals("335x103", d.getWidth()+"x"+d.getHeight(), "ask password's size");
		checkEquals("Secret?", part(d, JTextArea.class).getText(), "ask password's prompt is in the dialog");
		check(part(d, JLabel.class)==null, "ask password has no icon");
		JPasswordField field = part(d, JPasswordField.class);
		checkEquals("abc", new String(field.getPassword()), "ask password's default");
		check(field.echoCharIsSet(), "ask password hides the entry");
		click(w);
		waitForEnd("after abc ");
		checkEquals("after abc ", state(), "ask password clear with its default");

		TTalk.CallMessage("testHash", PCARD.pc.stack.curCard);
		w = dialog(password);
		click(w);
		waitForEnd("after 1759091948");
		checkEquals("after 1759091948", state(), "ask password with its default, as VM HyperCard encrypts it");

		TTalk.CallMessage("testClear", PCARD.pc.stack.curCard);
		w = dialog(password);
		JButton cancel = (JButton)button(w).getParent().getComponent(button(w).getParent().getComponentZOrder(button(w))+1);
		SwingUtilities.invokeAndWait(cancel::doClick);
		waitForEnd("after  Cancel");
		checkEquals("after  Cancel", state(), "ask password cancelled");

		stopped("testClear", password, "ask password");
	}
	static void waitForEnd(String expected) throws Exception {
		for(int i=0; i<200 && !(expected.equals(state()) && !TTalk.stop); i++) Thread.sleep(25);
	}

	static void stopped(String message, Predicate<Window> kind, String name) throws Exception {
		TTalk.CallMessage(message, PCARD.pc.stack.curCard);
		Window w = dialog(kind);
		check(w!=null, name+" comes up");
		commandPeriod(w);
		check(closes(w), name+" closes with Command-period");
		Thread.sleep(300);
		checkEquals("before", state(), "the handler ended at "+name);
	}
	static void runsOn(String message, Predicate<Window> kind, String expected, String name) throws Exception {
		TTalk.CallMessage(message, PCARD.pc.stack.curCard);
		Window w = dialog(kind);
		check(w!=null, name+" comes up");
		click(w);
		waitForEnd(expected);
		checkEquals(expected, state(), name+" clicked: the handler goes on");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzdialogabort");
		Path stack = dir.resolve("Probe.hzb");
		Path source = TestData.file("HyperTalk Probe.hzb").toPath();
		try(var files = Files.walk(source)){
			for(Path p : (Iterable<Path>)files::iterator){
				Path q = stack.resolve(source.relativize(p).toString());
				if(Files.isDirectory(p)) Files.createDirectories(q); else Files.copy(p, q);
			}
		}
		new Thread(() -> { try{ PCARD.main(new String[]{stack.toString()}); }catch(Exception e){ e.printStackTrace(); } }).start();
		long t0 = System.currentTimeMillis();
		while(PCARD.pc==null || PCARD.pc.stack==null || PCARD.pc.stack.curCard==null || !TTalk.idle){
			Thread.sleep(200);
			if(System.currentTimeMillis()-t0>60000){ System.out.println("FAIL: boot timeout"); System.exit(1); }
		}
		Thread.sleep(1000);
		TTalk.errorDialogForTest = () -> { errorDialogs++; return 0; };
		PCARD.pc.stack.setScript(SCRIPT);
		Predicate<Window> gDialog = w -> w instanceof GDialog;
		try{
			stopped("testAnswer", gDialog, "answer");
			runsOn("testAnswer", gDialog, "after OK", "answer");
			stopped("testAsk", gDialog, "ask");
			askPassword();
			TTalk.CallMessage("testAnswer", PCARD.pc.stack.curCard);
			Window plain = dialog(gDialog);
			check(GDialog.inputArea==null, "ask closed by Command-period leaves no input field for the next answer");
			click(plain);
			waitForEnd("after OK");

			PCARD.pc.stack.cantAbort = true;
			TTalk.CallMessage("testAnswer", PCARD.pc.stack.curCard);
			Window kept = dialog(gDialog);
			commandPeriod(kept);
			Thread.sleep(300);
			check(kept.isShowing(), "cantAbort: answer stays");
			check(!TTalk.stop, "cantAbort: the handler is not stopped");
			click(kept);
			waitForEnd("after OK");
			checkEquals("after OK", state(), "cantAbort: the handler goes on");
			PCARD.pc.stack.cantAbort = false;

			Thread own = new Thread(() -> new GDialog(PCARD.pc, "HyperZebra's own", null, "OK", null, null));
			own.start();
			Window mine = dialog(gDialog);
			commandPeriod(mine);
			Thread.sleep(300);
			check(mine.isShowing(), "HyperZebra's own dialog stays");
			click(mine);
			own.join(5000);
			checkEquals("0", ""+errorDialogs, "no script error dialog for the abort");
		}catch(Throwable t){
			t.printStackTrace();
			failures++;
		}
		for(Window w : Window.getWindows()) if(w instanceof GDialog) w.dispose();
		System.out.println(failures==0 ? "OK: ScriptDialogAbortTest" : "FAILED: ScriptDialogAbortTest ("+failures+")");
		System.exit(failures==0 ? 0 : 1);
	}
}
