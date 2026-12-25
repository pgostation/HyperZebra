import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * The launcher's Force Quit… of a HyperZebra stack, as for a program in the 68K VM: (1) a handler looping forever with
 * cantAbort set ends, the stack closes without its closeStack handler and the launcher comes back; (2) a script thread
 * stuck outside the scripts (a host call that never returns, ignoring interrupts) is left behind after three seconds and
 * a new script thread closes the stack and runs the scripts from then on; (3) the Running Programs window lists the stack
 * on show with its script thread's CPU, and its Force Quit… does the same. Runs a copy of the test stack; needs a screen.
 */
public class StackForceQuitTest {
	static int failures = 0;
	static void check(boolean ok, String name){ if(!ok){ failures++; System.out.println("FAIL: "+name); } else System.out.println("ok: "+name); }

	static String global(String name){
		int i = TTalk.globalData.indexOfName(name.toLowerCase());
		return i>=0 ? TTalk.globalData.valueList.get(i) : null;
	}
	static void doScript(String script){ TTalk.CallMessage(script, "", null, false, true); }
	static boolean waitFor(java.util.function.BooleanSupplier condition, long ms) throws InterruptedException {
		long end = System.currentTimeMillis()+ms;
		while(!condition.getAsBoolean()){ if(System.currentTimeMillis()>end) return false; Thread.sleep(50); }
		return true;
	}
	static boolean stackOpen(){ return PCARD.pc!=null && PCARD.pc.stack!=null && PCARD.pc.stack.curCard!=null; }
	static List<String> texts(JPopupMenu menu){
		List<String> r = new ArrayList<String>();
		if(menu!=null) for(java.awt.Component c: menu.getComponents()) if(c instanceof JMenuItem) r.add(((JMenuItem)c).getText());
		return r;
	}
	static boolean forceQuit(File stack) throws Exception {
		boolean[] forced = new boolean[1];
		SwingUtilities.invokeAndWait(() -> forced[0] = GLauncher.instance.confirmForceQuitStack(stack));
		return forced[0];
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzforcequit");
		System.setProperty("hz.state.dir", dir.resolve("state").toString());
		System.setProperty("hz.language", "en"); // the menus are compared in English; macOS Java Preferences hold the user's language whatever user.home is
		File stack = dir.resolve("Force.hzb").toFile();
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack.toPath());
		new Thread(() -> { try{ PCARD.main(new String[]{stack.getPath()}); }catch(Exception e){ e.printStackTrace(); } }).start();
		if(!waitFor(() -> stackOpen() && TTalk.idle && GLauncher.instance!=null, 60000)){ System.out.println("FAIL: boot timeout"); System.exit(1); }
		Thread.sleep(1000);
		GLauncher.forceQuitAnswerForTest = 0;

		// (1) a handler that never ends, with cantAbort: Command-period would not stop it
		doScript("set the script of this stack to \"on closeStack\" & return & \"global gClosed\" & return & \"put 1 into gClosed\" & return & \"end closeStack\" & return & \"on spin\" & return & \"global gSpin\" & return & \"repeat forever\" & return & \"add 1 to gSpin\" & return & \"end repeat\" & return & \"end spin\"");
		doScript("set the cantAbort of this stack to true");
		doScript("spin");
		check(waitFor(() -> global("gSpin")!=null && !TTalk.idle, 5000), "the handler is looping");
		TTalk.requestUserAbort();
		Thread.sleep(300);
		check(!TTalk.idle && !TTalk.stop, "Command-period does not stop it (cantAbort)");
		File open = GLauncher.openStack();
		check(open!=null, "the launcher sees the stack open: "+open);
		LauncherStore.get().recordOpened(open, LauncherStore.KIND_STACK);
		SwingUtilities.invokeAndWait(() -> GLauncher.instance.refresh());
		Thread.sleep(300);
		List<String> dockMenu = new ArrayList<String>();
		SwingUtilities.invokeAndWait(() -> dockMenu.addAll(texts(GLauncher.instance.dockMenuFor(open))));
		check(dockMenu.contains("Close Stack") && dockMenu.contains("Force Quit…"), "the dock menu offers Force Quit…: "+dockMenu);
		List<String> historyMenu = new ArrayList<String>();
		SwingUtilities.invokeAndWait(() -> historyMenu.addAll(texts(GLauncher.instance.historyMenuFor(open))));
		check(historyMenu.contains("Bring to Front") && historyMenu.contains("Close Stack") && historyMenu.contains("Force Quit…"), "the history menu too: "+historyMenu);
		Thread scriptThread = TTalk.talk;
		long start = System.currentTimeMillis();
		check(forceQuit(open), "force quit confirmed");
		check(waitFor(() -> GLauncher.openStack()==null && TTalk.idle, 5000), "the stack is closed");
		check(System.currentTimeMillis()-start<2000, "at once, by the same script thread: "+(System.currentTimeMillis()-start)+" ms");
		check(TTalk.talk==scriptThread, "the script thread was not replaced");
		check(global("gClosed")==null, "its closeStack handler did not run");
		check(waitFor(() -> GLauncher.instance.isShowing(), 3000), "the launcher is back");
		check(!forceQuit(open), "no force quit for a stack that is not open");

		// (2) the script thread stuck outside the scripts
		PCARD.openFiles(java.util.Collections.singletonList(stack), false);
		check(waitFor(() -> stackOpen() && TTalk.idle && GLauncher.openStack()!=null, 30000), "the stack opens again");
		Thread.sleep(500);
		final boolean[] release = new boolean[1];
		final Thread[] stuck = new Thread[1];
		TTalk.runOnScriptThread(() -> {
			stuck[0] = Thread.currentThread();
			while(!release[0]) try{ Thread.sleep(20); }catch(InterruptedException e){ /* a host call that does not care */ }
		});
		check(waitFor(() -> stuck[0]!=null, 3000), "the script thread is stuck");
		start = System.currentTimeMillis();
		check(forceQuit(GLauncher.openStack()), "force quit confirmed");
		check(waitFor(() -> GLauncher.openStack()==null, 8000), "the stack is closed");
		long took = System.currentTimeMillis()-start;
		check(took>=2500 && took<6000, "after the three seconds' wait: "+took+" ms");
		check(TTalk.talk!=stuck[0] && TTalk.talk.isAlive(), "a new script thread took over");
		check(stuck[0].isAlive(), "the stuck one is left behind");
		doScript("global gAfter\rput 42 into gAfter");
		check(waitFor(() -> "42".equals(global("gAfter")), 3000), "scripts run on the new thread");
		release[0] = true;
		check(waitFor(() -> !stuck[0].isAlive(), 3000), "the thread left behind ends once it gets back");
		PCARD.openFiles(java.util.Collections.singletonList(stack), false);
		check(waitFor(() -> stackOpen() && TTalk.idle && GLauncher.openStack()!=null, 30000), "the stack opens once more");

		// (3) Running Programs Info…: the stack on show has a row there, and its Force Quit… is the launcher's
		File again = GLauncher.openStack();
		String name = StackFiles.displayName(again);
		SwingUtilities.invokeAndWait(() -> GAppInfoWindow.showWindow(GLauncher.instance));
		List<List<String>> idleRows = new ArrayList<List<String>>();
		SwingUtilities.invokeAndWait(() -> idleRows.addAll(GAppInfoWindow.contentsForTest()));
		List<String> row = idleRows.isEmpty() ? java.util.Collections.<String>emptyList() : idleRows.get(idleRows.size()-1);
		check(row.size()>7 && row.get(0).equals(name) && row.contains("Kind=Stack") && row.contains("File="+again.getPath()), "the stack's row: "+row);
		check(row.size()>4 && row.get(4).matches("\\d+×\\d+"), "its card size in the screen column: "+row);
		List<String> buttons = new ArrayList<String>();
		SwingUtilities.invokeAndWait(() -> buttons.addAll(GAppInfoWindow.selectForTest(name)));
		check(buttons.equals(java.util.Arrays.asList("Bring to Front", "Close Stack", "Force Quit…")), "the buttons for a stack, named as in the launcher's menus: "+buttons);
		doScript("spin");
		check(waitFor(() -> !TTalk.idle, 5000), "the handler loops again");
		Thread.sleep(1200);
		List<List<String>> busyRows = new ArrayList<List<String>>();
		SwingUtilities.invokeAndWait(() -> { GAppInfoWindow.contentsForTest(); });
		Thread.sleep(1000);
		SwingUtilities.invokeAndWait(() -> busyRows.addAll(GAppInfoWindow.contentsForTest()));
		String cpu = busyRows.isEmpty() ? "" : busyRows.get(busyRows.size()-1).get(1);
		check(cpu.endsWith("%") && Double.parseDouble(cpu.substring(0, cpu.length()-1))>=30, "the looping handler shows in its CPU: "+cpu);
		SwingUtilities.invokeAndWait(() -> { GAppInfoWindow.selectForTest(name); GAppInfoWindow.forceQuitSelectedForTest(); });
		check(waitFor(() -> GLauncher.openStack()==null && TTalk.idle, 5000), "the window's Force Quit… closed the stack");
		check(global("gClosed")==null, "without its closeStack handler");
		List<List<String>> after = new ArrayList<List<String>>();
		SwingUtilities.invokeAndWait(() -> after.addAll(GAppInfoWindow.contentsForTest()));
		check(after.stream().noneMatch(r -> r.get(0).equals(name)), "its row is gone: "+after);

		System.out.println(failures==0 ? "StackForceQuitTest: all passed" : "StackForceQuitTest: "+failures+" failure(s)");
		System.exit(failures==0 ? 0 : 1);
	}
}
