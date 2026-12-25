import java.nio.file.Files;
import java.nio.file.Path;

/**
 * KStealKeyX in the browser player (HzKStealKeyX through PlayerSim), as the Mosslight RPG Engine sample reads its keys: a
 * KStealKeyX with no code (platform "java") answers one 1 or 0 per key named - arrows, letters in either case, modifiers,
 * keypad digits - from the keys the page holds down.
 */
public class CorePlayerKeysTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String eval(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "probe " + TTalk.quoteLiteral(expr));
		return CorePlayerTest.global("gResult");
	}
	static void down(PlayerSim sim, int code, int location) { sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, code, 0, location}); sim.turns(3); }
	static void up(PlayerSim sim, int code) { sim.events.add(new int[] {PlayerHost.KEY_UP, 0, 0, 0, code, 0, 0}); sim.turns(3); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerkeys");
		Path stack = dir.resolve("Keys.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		st.setScript(String.join("\n", "on probe e", "global gResult", "put value(e) into gResult", "end probe"));
		st.curCard.setScript("");
		if (st.curCard.bg != null) st.curCard.bg.setScript("");
		st.rsrc.addXcmd(new Rsrc.xcmdClass("350", "function", "KStealKeyX", "", "java", "0"));
		String mosslight = "KStealKeyX(\"^al^ar^au^adADWS\")";

		check(eval(sim, mosslight).equals("00000000"), "no key held: " + eval(sim, mosslight));
		down(sim, 37, 0); // left arrow
		down(sim, 'W', 0);
		check(eval(sim, mosslight).equals("10000010"), "left arrow and W: " + eval(sim, mosslight));
		check(eval(sim, "KStealKeyX(\"w\")").equals("1"), "a lower-case letter is its key");
		up(sim, 37);
		check(eval(sim, mosslight).equals("00000010"), "left arrow let go: " + eval(sim, mosslight));
		up(sim, 'W');
		down(sim, 16, 0); // Shift
		down(sim, 99, 1); // keypad 3
		down(sim, 189, 0); // -
		check(eval(sim, "KStealKeyX(\"^sh^t3^t4-^xx\")").equals("1101"), "shift, keypad 3, not 4, minus; ^xx answers nothing: " + eval(sim, "KStealKeyX(\"^sh^t3^t4-^xx\")"));
		sim.events.add(new int[] {PlayerHost.KEY_UP, 0, 0, 0, -1, 0, 0}); sim.turns(3); // the page lost the keyboard
		check(eval(sim, "KStealKeyX(\"^sh^t3-\")").equals("000"), "every key let go");

		// keys on the card (no open field), as HyperCard J-2.3 sends them (Hyper-Wordle's card keyDown reads 13, 3 and 8):
		// keyDown first for Return, Enter, Delete and Forward Delete too; returnKey/enterKey only after a passed keyDown
		st.curCard.setScript(String.join("\n", "on keyDown k", "global gLog", "put charToNum(k) & \",\" after gLog",
			"if charToNum(k) is not 32 then pass keyDown", "end keyDown",
			"on returnKey", "global gLog", "put \"returnKey,\" after gLog", "end returnKey",
			"on enterKey", "global gLog", "put \"enterKey,\" after gLog", "end enterKey"));
		CorePlayerTest.msg(sim, "put empty into gLog");
		int[][] keys = {{13, 13, 0}, {13, 13, 1}, {8, 0, 0}, {46, 0, 0}, {65, 'a', 0}, {32, ' ', 0}};
		for (int[] k : keys) { sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, k[0], k[1], k[2]}); sim.turns(4); up(sim, k[0]); }
		String log = CorePlayerTest.global("gLog");
		check(log.equals("13,returnKey,3,enterKey,8,127,97,32,"), "card keys: " + log);
		CorePlayerTest.msg(sim, "put empty into gLog");
		st.curCard.setScript(String.join("\n", "on keyDown k", "global gLog", "put charToNum(k) & \",\" after gLog", "end keyDown",
			"on returnKey", "global gLog", "put \"returnKey,\" after gLog", "end returnKey"));
		sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 13, 13, 0}); sim.turns(4); up(sim, 13);
		check(CorePlayerTest.global("gLog").equals("13,"), "a kept keyDown stops returnKey: " + CorePlayerTest.global("gLog"));

		// Tab, and keys in the open field, also go as keyDown first (HC J-2.3, the Keyboard stack, Nov 13: its card keyDown plays
		// a note and never passes; Tab opened no field, Return/Enter/Tab/Forward Delete in a clicked field left text and focus)
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		int nf = st.curCard.fldList.size();
		OField f1 = st.curCard.fldList.get(nf - 2), f2 = st.curCard.fldList.get(nf - 1);
		CorePlayerTest.msg(sim, "set the rect of card field " + (nf - 1) + " to 10,10,200,60");
		CorePlayerTest.msg(sim, "set the rect of card field " + nf + " to 10,70,200,120");
		CorePlayerTest.msg(sim, "put \"abc\" into card field " + (nf - 1));
		CorePlayerTest.msg(sim, "put \"xyz\" into card field " + nf);
		CorePlayerTest.msg(sim, "put empty into gLog");
		sim.key(9, 0);
		check(CorePlayerTest.global("gLog").equals("9,") && TTalk.openField == null, "a kept Tab on the card: " + CorePlayerTest.global("gLog") + " open " + TTalk.openField);
		CorePlayerTest.msg(sim, "select after char 1 of card field " + (nf - 1));
		check(TTalk.openField == f1, "the first field is open: " + TTalk.openField);
		CorePlayerTest.msg(sim, "put empty into gLog");
		sim.key(13, 13);
		sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 13, 13, 1}); sim.turns(5);
		sim.key(9, 0);
		sim.key(46, 0);
		sim.key(8, 0);
		check(CorePlayerTest.global("gLog").equals("13,3,9,127,8,"), "keys in the field: " + CorePlayerTest.global("gLog"));
		check(f1.getText().equals("abc") && TTalk.openField == f1, "kept keys leave the field: [" + f1.getText() + "] open " + TTalk.openField);
		// passed: Forward Delete deletes after the insertion point, Return types a return, Tab goes on to the next field
		st.curCard.setScript(String.join("\n", "on keyDown k", "global gLog", "put charToNum(k) & \",\" after gLog", "pass keyDown", "end keyDown"));
		sim.key(46, 0);
		check(f1.getText().equals("ac"), "Forward Delete passed: [" + f1.getText() + "]");
		sim.key(13, 13);
		check(f1.getText().equals("a\nc"), "Return passed: [" + f1.getText().replace("\n", "|") + "]");
		sim.key(9, 0);
		check(TTalk.openField == f2, "Tab passed opens the next field: " + TTalk.openField);
		System.out.println("CorePlayerKeysTest OK");
		System.exit(0);
	}
}
