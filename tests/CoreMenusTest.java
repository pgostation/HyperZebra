import java.lang.reflect.Method;
import java.nio.file.*;

/**
 * P1 S6: the headless core's menus (PlainMenus, built from StandardMenuTable) answer HyperTalk as the desktop's real menus
 * do. One script of menu commands, functions and properties runs twice in this JVM: on the card window's Swing menus
 * (SwingMenus), then with the core's own (MenuNodes/UiHost switched to the headless ones); the answers must be the same.
 * Also: the table is the desktop's menu bar of now (tools/wasm-core/menus.sh writes it).
 */
public class CoreMenusTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static final String SCRIPT = String.join("\n",
		"global gM",
		"put empty into gM",
		"reset menuBar",
		"put the menus into r",
		"put return & \"count:\" & the number of menus after r",
		"repeat with i = 1 to the number of menus",
		"  put return & the name of menu i & \":\" & the number of menuItems of menu i after r",
		"end repeat",
		"put return & \"edit:\" & menu 3 after r",
		"put return & \"go1:\" & the enabled of menuItem 1 of menu 4 & \",\" & the commandChar of menuItem 3 of menu 4 & \",\" & the checkMark of menuItem 1 of menu 4 after r",
		"create menu \"Probe\"",
		"put \"Alpha,Beta,-,Gamma\" into menu \"Probe\" with menuMessages \"put 1 into gM,put 2 into gM,,put 3 into gM\"",
		"put return & the menus after r",
		"set the enabled of menuItem \"Beta\" of menu \"Probe\" to false",
		"put return & the enabled of menuItem 2 of menu \"Probe\" & \",\" & the enabled of menuItem 1 of menu \"Probe\" after r",
		"set the checkMark of menuItem \"Alpha\" of menu \"Probe\" to true",
		"put return & the checkMark of menuItem 1 of menu \"Probe\" & \",\" & (the markChar of menuItem 1 of menu \"Probe\" is numToChar(18)) after r",
		"set the commandChar of menuItem \"Gamma\" of menu \"Probe\" to \"k\"",
		"put return & the commandChar of menuItem 4 of menu \"Probe\" after r",
		"set the textStyle of menuItem \"Gamma\" of menu \"Probe\" to bold",
		"put return & the textStyle of menuItem 4 of menu \"Probe\" after r",
		"set the name of menuItem 1 of menu \"Probe\" to \"Alef\"",
		"put return & menu \"Probe\" after r",
		"put \"Delta\" after menuItem \"Beta\" of menu \"Probe\"",
		"put return & menu \"Probe\" & \"|\" & the menuMessage of menuItem 5 of menu \"Probe\" after r",
		"doMenu \"Gamma\"",
		// (the menu message runs on the script thread: this script runs on the test's own thread)
		"repeat 120 times",
		"  if gM is not empty then exit repeat",
		"  wait 1 tick",
		"end repeat",
		"put return & \"gM:\" & gM after r",
		"put return & the number of menuItems of menu \"Probe\" & \",\" & the name of last menuItem of menu \"Probe\" after r",
		"delete menuItem \"Alef\" of menu \"Probe\"",
		"put return & menu \"Probe\" after r",
		"delete menu \"Probe\"",
		"put return & the menus after r",
		"put return & (there is a menu \"Probe\") & \",\" & (there is a menu \"File\") after r",
		"reset menuBar",
		"put return & the menus after r",
		"return r");

	static String run(OCard card) throws Exception {
		Method doScript = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class,
			MemoryData.class, String[].class, int.class);
		doScript.setAccessible(true);
		Object r = doScript.invoke(new TTalk(), card, card, "test", SCRIPT, NavigationTest.memory(), new String[0], 1);
		java.lang.reflect.Field f = r.getClass().getDeclaredField("theResult"); f.setAccessible(true);
		return (String) f.get(r);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzmenus");
		Path stack = dir.resolve("Menus.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		new Thread(() -> { try { PCARD.main(new String[]{stack.toString()}); } catch (Exception e) { e.printStackTrace(); } }).start();
		long t0 = System.currentTimeMillis();
		while (PCARD.pc == null || PCARD.pc.stack == null || PCARD.pc.stack.curCard == null || !TTalk.idle) {
			Thread.sleep(200);
			check(System.currentTimeMillis() - t0 < 60000, "boot timeout");
		}
		Thread.sleep(1000);
		TTalk.errorDialogForTest = () -> 0;
		TTalk.lockErrorDialogs = true;
		OCard card = PCARD.pc.stack.curCard;

		String desktop = run(card);
		// the same with the core's own menus (and what the core does instead of the desktop's dialogs and GMenu)
		MenuNodes.set(new PlainMenus());
		UiHost.set(new UiHost());
		String core;
		try { core = run(card); }
		finally { MenuNodes.set(null); UiHost.set(null); }

		String[] a = desktop.split("\n", -1), b = core.split("\n", -1);
		StringBuilder diff = new StringBuilder();
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			String x = i < a.length ? a[i] : "(none)", y = i < b.length ? b[i] : "(none)";
			// the Font menu lists the computer's font families on the desktop, HyperCard's classic ones only in the core
			if (x.matches("(Font|ﾌｫﾝﾄ|フォント):\\d+") && y.matches("(Font|ﾌｫﾝﾄ|フォント):\\d+") && x.split(":")[0].equals(y.split(":")[0])) continue;
			if (!x.equals(y)) diff.append("\n  line ").append(i + 1).append(": desktop [").append(x).append("] core [").append(y).append("]");
		}
		check(diff.length() == 0, "the core's menus answer otherwise:" + diff);
		check(desktop.contains("Probe") && desktop.contains("gM:3"), "the script ran: " + desktop.replace('\n', '|'));
		System.out.println("CoreMenusTest OK (" + a.length + " lines alike)");
		System.exit(0);
	}
}
