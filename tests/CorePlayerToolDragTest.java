import java.nio.file.Files;
import java.nio.file.Path;

/**
 * drag with the button or field tool in the browser player (PlayerUiHost.authToolDrag, WindowUI's on the desktop): with
 * commandKey a new transparent part over the rectangle (the end point's pixel in it) and newButton/newField to it, a plain
 * drag moves the part at the start; with the browse tool drag still drags the mouse. HyperPiece 2's card 20 makes rows of
 * buttons so and then sets their style.
 */
public class CorePlayerToolDragTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static String eval(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put " + expr + " into gResult");
		return CorePlayerTest.global("gResult");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayertool");
		Path stack = dir.resolve("Tools.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		OCard card = st.curCard;
		st.setScript("on newButton\nglobal gLog\nput \"newButton \" & the short id of the target & \";\" after gLog\nend newButton\n"
			+ "on newField\nglobal gLog\nput \"newField;\" after gLog\nend newField");
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");
		CorePlayerTest.msg(sim, "global gLog, gResult");
		int buttons = card.btnList.size(), fields = card.fldList.size();

		CorePlayerTest.msg(sim, "choose button tool");
		CorePlayerTest.msg(sim, "drag from 300,200 to 330,230 with commandKey");
		check(card.btnList.size() == buttons + 1, "a new button: " + card.btnList.size());
		int n = buttons + 1;
		check(eval(sim, "the rect of cd btn " + n).equals("300,200,331,231"), "its rect takes the end point's pixel: " + eval(sim, "the rect of cd btn " + n));
		check(eval(sim, "the style of cd btn " + n).equals("transparent"), "transparent: " + eval(sim, "the style of cd btn " + n));
		check(CorePlayerTest.global("gLog").startsWith("newButton "), "newButton to it: " + CorePlayerTest.global("gLog"));
		CorePlayerTest.msg(sim, "set the style of cd btn " + n + " to roundrect");
		check(eval(sim, "the style of cd btn " + n).equalsIgnoreCase("roundrect"), "and its style set: " + eval(sim, "the style of cd btn " + n));
		CorePlayerTest.msg(sim, "drag from 305,205 to 315,215");
		check(eval(sim, "the rect of cd btn " + n).equals("310,210,341,241"), "a plain drag moves it: " + eval(sim, "the rect of cd btn " + n));

		// Copy Button / Paste Button: a copy where it was, with an id of its own
		CorePlayerTest.msg(sim, "set the name of cd btn " + n + " to \"Original\"");
		CorePlayerTest.msg(sim, "select cd btn " + n);
		CorePlayerTest.msg(sim, "doMenu \"Copy Button\"");
		CorePlayerTest.msg(sim, "doMenu \"Paste Button\"");
		check(card.btnList.size() == buttons + 2, "pasted: " + card.btnList.size());
		OButton pasted = card.btnList.get(card.btnList.size() - 1);
		check(pasted.getName().equals("Original") && pasted.id != card.btnList.get(n - 1).id && eval(sim, "the rect of cd btn " + (n + 1)).equals("310,210,341,241"),
			"the copy: " + pasted.getName() + " " + eval(sim, "the rect of cd btn " + (n + 1)));
		CorePlayerTest.msg(sim, "select cd btn " + (n + 1));
		CorePlayerTest.msg(sim, "doMenu \"Cut Button\"");
		check(card.btnList.size() == buttons + 1, "Cut Button removes it");

		CorePlayerTest.msg(sim, "choose field tool");
		CorePlayerTest.msg(sim, "drag from 20,20 to 80,40 with commandKey");
		check(card.fldList.size() == fields + 1, "a new field: " + card.fldList.size());
		check(eval(sim, "the rect of cd fld " + (fields + 1)).equals("20,20,81,41") && CorePlayerTest.global("gLog").endsWith("newField;"), "its rect, newField: " + eval(sim, "the rect of cd fld " + (fields + 1)));
		check(eval(sim, "the lockText of cd fld " + (fields + 1)).equals("false"), "an unlocked field");
		CorePlayerTest.msg(sim, "put \"copied text\" into cd fld " + (fields + 1));
		CorePlayerTest.msg(sim, "select cd fld " + (fields + 1));
		CorePlayerTest.msg(sim, "doMenu \"Copy Field\"");
		CorePlayerTest.msg(sim, "doMenu \"Paste Field\"");
		check(card.fldList.size() == fields + 2 && eval(sim, "cd fld " + (fields + 2)).equals("copied text"), "Paste Field: with its text");
		CorePlayerTest.msg(sim, "select cd fld " + (fields + 2));
		CorePlayerTest.msg(sim, "doMenu \"Clear Field\"");
		check(card.fldList.size() == fields + 1, "and cleared again");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "drag from 20,20 to 60,60 with commandKey");
		check(card.fldList.size() == fields + 1 && card.btnList.size() == buttons + 1, "the browse tool makes nothing");
		// type into the open field at its insertion point (HyperPiece 2 card 75: select line 0 of … / type "…"), a backspace,
		// shiftKey; with no field open the message box on show takes it
		String f = "cd fld " + (fields + 1);
		CorePlayerTest.msg(sim, "put \"line one\" into " + f);
		CorePlayerTest.msg(sim, "select line 0 of " + f);
		CorePlayerTest.msg(sim, "type \"abc\"");
		check(eval(sim, f).equals("abcline one"), "typed at the insertion point: " + eval(sim, f));
		CorePlayerTest.msg(sim, "type numToChar(8)");
		CorePlayerTest.msg(sim, "type \"x\" with shiftKey");
		check(eval(sim, f).equals("abXline one"), "a backspace, then a capital: " + eval(sim, f));
		CorePlayerTest.msg(sim, "select empty");
		CorePlayerTest.msg(sim, "show msg");
		card.setScript("on typeIntoMsg\nput \"12\"\ntype \"34\"\nend typeIntoMsg");
		CorePlayerTest.msg(sim, "typeIntoMsg");
		check(UiHost.get().msgText().equals("1234"), "into the message box: " + UiHost.get().msgText());
		System.out.println("CorePlayerToolDragTest OK");
		System.exit(0);
	}
}
