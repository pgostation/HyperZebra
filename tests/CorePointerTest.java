import java.lang.reflect.Method;
import java.nio.file.*;

/**
 * P1 S5: the headless core's click at (HeadlessPointer: the part under the point found on the model) sends what the desktop's
 * does (the part found among the card window's Swing views). One script runs twice in this JVM, on the desktop, then with
 * UiHost switched to the headless one: the messages the parts and the card get (mouseDown/StillDown/Up, open/close/exitField,
 * in order), the hilites, the clickLoc must be the same.
 */
public class CorePointerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static final String HANDLERS = String.join("\n",
		"on mouseDown", "global gClicks", "put \"D:\" & the short name of the target & \",\" after gClicks", "pass mouseDown", "end mouseDown",
		"on mouseStillDown", "global gClicks", "put \"S:\" & the short name of the target & \",\" after gClicks", "pass mouseStillDown", "end mouseStillDown",
		"on mouseUp", "global gClicks", "put \"U:\" & the short name of the target & \",\" after gClicks", "pass mouseUp", "end mouseUp",
		"on openField", "global gClicks", "put \"O:\" & the short name of the target & \",\" after gClicks", "pass openField", "end openField",
		"on closeField", "global gClicks", "put \"C:\" & the short name of the target & \",\" after gClicks", "pass closeField", "end closeField",
		"on exitField", "global gClicks", "put \"X:\" & the short name of the target & \",\" after gClicks", "pass exitField", "end exitField");

	/** A handler of the stack: run on the script thread, as a real handler (the field messages it causes come in order). */
	static final String SCRIPT = String.join("\n",
		"on pointerProbe",
		"global gClicks, gPointerResult",
		"set the hilite of cd btn \"Check\" to false",
		"set the hilite of cd btn \"Radio\" to false",
		"click at 2,2",
		"put empty into r",
		"repeat with p = 1 to 10",
		"  put empty into gClicks",
		"  if p = 1 then put the loc of cd btn \"Check\" into pt",
		"  if p = 2 then put the loc of cd btn \"Radio\" into pt",
		"  if p = 3 then put the loc of cd btn \"Icon Target\" into pt",
		"  if p = 4 then put the loc of cd fld \"Scratch\" into pt",
		"  if p = 5 then put the loc of cd fld \"Hint\" into pt",
		"  if p = 6 then put the loc of cd fld \"Log\" into pt",
		"  if p = 7 then put \"2,2\" into pt",
		"  if p = 8 then put \"-5,-5\" into pt",
		"  if p = 9 then put the loc of cd btn \"Check\" into pt",
		"  if p = 10 then put (the right of cd btn \"Check\" - 1) & \",\" & (the bottom of cd btn \"Check\" - 1) into pt",
		"  click at pt",
		"  put return & p & \" \" & gClicks & \" hilites \" & the hilite of cd btn \"Check\" & \",\" & the hilite of cd btn \"Radio\" & \" clickLoc \" & the clickLoc after r",
		"end repeat",
		"click at 2,2",
		"put r into gPointerResult",
		"end pointerProbe");

	static String run(OCard card) throws Exception {
		TTalk.CallMessage("pointerProbe", card);
		NavigationTest.waitIdle();
		Thread.sleep(300);
		NavigationTest.waitIdle();
		MemoryData g = TTalk.globalData;
		for (int i = 0; i < g.nameList.size(); i++) if (g.nameList.get(i).equalsIgnoreCase("gpointerresult")) return g.valueList.get(i);
		return "";
	}
	static String run(OCard card, String script) throws Exception {
		Method doScript = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class,
			MemoryData.class, String[].class, int.class);
		doScript.setAccessible(true);
		Object r = doScript.invoke(new TTalk(), card, card, "test", script, NavigationTest.memory(), new String[0], 1);
		java.lang.reflect.Field f = r.getClass().getDeclaredField("theResult"); f.setAccessible(true);
		return (String) f.get(r);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzpointer");
		Path stack = dir.resolve("Pointer.hzb");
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
		// (this run's own copy of the stack: the parts clicked and the card handle nothing themselves, the stack records)
		PCARD.pc.stack.setScript(HANDLERS + "\n" + SCRIPT);
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");
		for (OButton b : card.btnList) if (!b.name.startsWith("T:")) b.setScript("");
		for (OField f : card.fldList) f.setScript("");

		String desktop = run(card);
		// the same with the core's own menus (and what the core does instead of the desktop's dialogs and GMenu)
		UiHost.set(new UiHost());
		String core;
		try { core = run(card); }
		finally { UiHost.set(null); }

		String[] a = desktop.split("\n", -1), b = core.split("\n", -1);
		StringBuilder diff = new StringBuilder();
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			String x = i < a.length ? a[i] : "(none)", y = i < b.length ? b[i] : "(none)";
			if (!x.equals(y)) diff.append("\n  line ").append(i + 1).append(": desktop [").append(x).append("] core [").append(y).append("]");
		}
		check(diff.length() == 0, "the core's click at answers otherwise:" + diff);
		check(desktop.contains("U:Check"), "the script ran: " + desktop.replace('\n', '|'));
		System.out.println(desktop);
		System.out.println("CorePointerTest OK (" + a.length + " lines alike)");
		System.exit(0);
	}
}
