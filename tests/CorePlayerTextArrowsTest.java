import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Sedit3.1 in the browser player (Nov 13 2026): its openStack sets textArrows to true, but the arrow keys in its text field
 * went to the card (go next) - the player's field has no Swing view, which TUtil's arrowKey and TTalk.keyboardCommand
 * looked for - so the insertion point never moved and the selection was lost. PlayerUiHost.moveCaretInView: left/right a
 * character (a Japanese one whole), up/down a line at the same x, a selection collapses to its start (left) or end (right),
 * Shift grows or shrinks the selection from the end that moves; the first line's up stays. textArrows false still goes to
 * the next card. Also from Sedit3.1: a one-line if from the message box or a palette button runs.
 */
public class CorePlayerTextArrowsTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static void arrow(PlayerSim sim, int code, boolean shift) {
		sim.mods = shift ? PlayerHost.SHIFT : 0;
		sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, sim.mods, code, 0, 0});
		sim.turns(4);
		sim.events.add(new int[] {PlayerHost.KEY_UP, 0, 0, sim.mods, code, 0, 0});
		sim.turns(2);
		sim.mods = 0;
	}

	static String sel(PlayerSim sim) {
		CorePlayerTest.msg(sim, "put the selectedChunk & \"|\" & the selectedText into gSel");
		return CorePlayerTest.global("gSel");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerarrows");
		Path stack = dir.resolve("Arrows.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard card = st.curCard;
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "set the rect of last card field to 10,10,400,200");
		CorePlayerTest.msg(sim, "set the textFont of last card field to \"Osaka\"");
		CorePlayerTest.msg(sim, "put \"日本語の文章ABC\" & return & \"二行目：HyperCard\" & return & \"line3 全角\" into last card field");
		CorePlayerTest.msg(sim, "set the textArrows to true");

		// left and right: a character at a time, Japanese ones whole
		CorePlayerTest.msg(sim, "select after char 2 of line 2 of card field 1");
		arrow(sim, 39, false);
		arrow(sim, 39, false);
		check(sel(sim).equals("char 15 to 14 of card field 1|"), "right twice: " + sel(sim));
		check(st.curCard == card, "the arrows stay on the card");
		// Shift: the selection grows from the end that moves, and shrinks back
		arrow(sim, 39, true);
		arrow(sim, 39, true);
		arrow(sim, 39, true);
		check(sel(sim).equals("char 15 to 17 of card field 1|Hyp"), "shift-right 3: " + sel(sim));
		arrow(sim, 37, true);
		check(sel(sim).equals("char 15 to 16 of card field 1|Hy"), "shift-left: " + sel(sim));
		// a selection collapses to its start with left, its end with right
		arrow(sim, 37, false);
		check(sel(sim).equals("char 15 to 14 of card field 1|"), "left collapses to the start: " + sel(sim));
		CorePlayerTest.msg(sim, "select char 3 to 5 of line 1 of card field 1");
		arrow(sim, 39, false);
		check(sel(sim).equals("char 6 to 5 of card field 1|"), "right collapses to the end: " + sel(sim));
		// up and down: the line above/below at the same x; the first line's up stays
		CorePlayerTest.msg(sim, "select after char 2 of line 1 of card field 1");
		arrow(sim, 40, false);
		check(sel(sim).equals("char 13 to 12 of card field 1|"), "down from after 日本: after 二行: " + sel(sim));
		arrow(sim, 38, false);
		check(sel(sim).equals("char 3 to 2 of card field 1|"), "up again: " + sel(sim));
		arrow(sim, 38, false);
		check(sel(sim).equals("char 3 to 2 of card field 1|"), "up on the first line stays: " + sel(sim));
		arrow(sim, 40, true);
		check(sel(sim).equals("char 3 to 12 of card field 1|語の文章ABC\n二行"), "shift-down selects to the line below: " + sel(sim));
		// typing over a Shift selection replaces it
		CorePlayerTest.msg(sim, "select after char 4 of line 1 of card field 1");
		arrow(sim, 39, true);
		arrow(sim, 39, true);
		sim.typed = "X";
		sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 0, 'X', 0});
		sim.turns(4);
		check(card.fldList.get(card.fldList.size() - 1).getText().startsWith("日本語のXABC"), "typed over the selection: " + card.fldList.get(card.fldList.size() - 1).getText());

		// textArrows false: the arrows go through the cards again
		CorePlayerTest.msg(sim, "set the textArrows to false");
		CorePlayerTest.msg(sim, "select after char 2 of line 1 of card field 1");
		arrow(sim, 37, false);
		check(st.curCard != card, "textArrows false: left goes to the previous card");

		// a one-line if from the message box (and a palette button's message, Sedit3.1's Compact Stack) runs: it was
		// "Cannot interpret then" (desktop too: TTalk.doScriptforMenuResult ran it as one statement)
		int dialogs = sim.dialogs.size();
		CorePlayerTest.msg(sim, "if 1 < 2 then put \"yes\" into gIf");
		CorePlayerTest.msg(sim, "if (1 > 2) and (3 > 2) then put \"no\" into gElse else put \"else\" into gElse");
		check(sim.dialogs.size() == dialogs, "no script error: " + sim.dialogs);
		check(CorePlayerTest.global("gIf").equals("yes") && CorePlayerTest.global("gElse").equals("else"), "one-line if: " + CorePlayerTest.global("gIf") + " " + CorePlayerTest.global("gElse"));
		System.out.println("CorePlayerTextArrowsTest OK");
		System.exit(0);
	}
}
