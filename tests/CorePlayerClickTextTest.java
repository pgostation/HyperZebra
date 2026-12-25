import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Clicks in fields in the browser player (PlayerLoop.noteClick through PlayerSim): the clickLine, clickChunk and clickText
 * name the clicked line and word of a locked field (a click past a line's end: its return, an empty clickText), select the
 * clickLine then gives the selectedText and selectedLine (HyperPiece 2's index: select clickline() / go card the
 * selectedText moved no card in the browser), a click on a locked list field hilites its line, a click on the card empties
 * the clickChunk and clickText.
 */
public class CorePlayerClickTextTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static void press(PlayerSim sim, int x, int y, int clicks) {
		sim.mouseX = x; sim.mouseY = y; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, x, y, sim.mods, 0, 0, clicks});
		sim.turns(3);
	}
	static void release(PlayerSim sim, int x, int y) {
		sim.mouseX = x; sim.mouseY = y; sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, x, y, sim.mods, 0, 0, 1});
		sim.turns(5);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerclick");
		Path stack = dir.resolve("Clicks.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		OCard card = st.curCard;
		st.setScript("");
		card.setScript("on mouseUp\nglobal gClick\nput \"card|\" & the clickChunk & \"|\" & the clickText into gClick\nend mouseUp");
		if (card.bg != null) card.bg.setScript("");
		for (OField f : new java.util.ArrayList<>(card.fldList)) f.setVisible(false);
		for (OButton b : new java.util.ArrayList<>(card.btnList)) b.setVisible(false);
		if (card.bg != null) {
			for (OField f : new java.util.ArrayList<>(card.bg.fldList)) f.setVisible(false);
			for (OButton b : new java.util.ArrayList<>(card.bg.btnList)) b.setVisible(false);
		}
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool"); // (New Field leaves the field tool, whose clicks select fields)
		OField f = card.fldList.get(card.fldList.size() - 1);
		int n = card.fldList.size();
		String ref = "card field " + n;
		CorePlayerTest.msg(sim, "set the rect of " + ref + " to 10,10,210,110");
		CorePlayerTest.msg(sim, "set the style of " + ref + " to transparent");
		CorePlayerTest.msg(sim, "set the textFont of " + ref + " to Geneva");
		CorePlayerTest.msg(sim, "set the textSize of " + ref + " to 12");
		CorePlayerTest.msg(sim, "set the textHeight of " + ref + " to 16");
		CorePlayerTest.msg(sim, "set the fixedLineHeight of " + ref + " to true");
		CorePlayerTest.msg(sim, "set the lockText of " + ref + " to true");
		CorePlayerTest.msg(sim, "put \"alpha beta\" & return & \"gamma delta\" & return & \"epsilon\" into " + ref);
		f.setScript("on mouseUp\nglobal gClick, gSel\nput the clickLine & \"|\" & the clickChunk & \"|\" & the clickText into gClick\n"
			+ "select the clickLine\nput the selectedText & \"|\" & the selectedLine into gSel\nend mouseUp");
		sim.turns(5);

		// line 1 (the field's top 10, its text 1 below, 16 a line): on "alpha"
		sim.click(14, 15);
		sim.turns(5);
		check(CorePlayerTest.global("gClick").equals("line 1 of " + ref + "|char 1 to 5 of " + ref + "|alpha"), "a click on alpha: " + CorePlayerTest.global("gClick"));
		check(CorePlayerTest.global("gSel").equals("alpha beta|line 1 of " + ref), "select the clickLine: " + CorePlayerTest.global("gSel"));
		CorePlayerTest.msg(sim, "select line 2 of " + ref);
		CorePlayerTest.msg(sim, "put the selectedLoc into gSel");
		check(CorePlayerTest.global("gSel").equals("13,43"), "the selectedLoc: the start's left and its line's bottom " + CorePlayerTest.global("gSel"));
		// line 2, on its second word
		int x = 13 + 2 + 60;
		sim.click(x, 10 + 1 + 16 + 6);
		sim.turns(5);
		String c = CorePlayerTest.global("gClick");
		check(c.startsWith("line 2 of " + ref + "|"), "line 2: " + c);
		check(c.equals("line 2 of " + ref + "|char 18 to 22 of " + ref + "|delta") || c.equals("line 2 of " + ref + "|char 12 to 16 of " + ref + "|gamma"), "a word of line 2: " + c);
		check(CorePlayerTest.global("gSel").equals("gamma delta|line 2 of " + ref), "its line selected: " + CorePlayerTest.global("gSel"));
		// past the end of line 3: its end, no word
		sim.click(200, 10 + 1 + 32 + 6);
		sim.turns(5);
		check(CorePlayerTest.global("gClick").equals("line 3 of " + ref + "|char 31 to 31 of " + ref + "|"), "past the end of line 3: " + CorePlayerTest.global("gClick"));

		// find: a grey box over the found text (the desktop's FieldsUI.showFoundBox), gone on another card
		int plain = sim.image.getRGB(14 + 70, 10 + 1 + 16 + 2);
		CorePlayerTest.msg(sim, "find \"delta\"");
		sim.turns(3);
		check(CardRenderer.foundField == f && CardRenderer.foundStart == 17 && CardRenderer.foundEnd == 22, "find's box: " + (CardRenderer.foundField == f) + " " + CardRenderer.foundStart + "-" + CardRenderer.foundEnd);
		int boxed = sim.image.getRGB(14 + 70, 10 + 1 + 16 + 2);
		check((boxed & 0xFF) < (plain & 0xFF), "the found text is shaded: " + Integer.toHexString(plain) + " -> " + Integer.toHexString(boxed));
		CorePlayerTest.msg(sim, "go next card");
		CorePlayerTest.msg(sim, "go prev card");
		sim.turns(3);
		check(CardRenderer.foundField == null, "find's box gone after going to another card");
		// an answer dialog ends the box too (HyperPiece 2 card 30 in HC J-2.3: find, then answer - the card under it has no box)
		CorePlayerTest.msg(sim, "find \"delta\"");
		sim.turns(3);
		check(CardRenderer.foundField == f, "find's box again");
		sim.dialogReplies.add(1);
		CorePlayerTest.msg(sim, "answer \"Found\"");
		sim.turns(3);
		check(CardRenderer.foundField == null, "find's box gone after an answer dialog");

		// the card: no clickChunk, no clickText
		sim.click(300, 200);
		sim.turns(5);
		check(CorePlayerTest.global("gClick").equals("card||"), "a click on the card: " + CorePlayerTest.global("gClick"));

		// a locked list field hilites the clicked line
		f.setScript("");
		CorePlayerTest.msg(sim, "set the dontWrap of " + ref + " to true");
		CorePlayerTest.msg(sim, "set the autoSelect of " + ref + " to true");
		sim.click(20, 10 + 1 + 16 + 6);
		sim.turns(5);
		check(f.getSelectedLine() == 2, "the list's line 2 hilited: " + f.getSelectedLine());
		CorePlayerTest.msg(sim, "global gR");
		CorePlayerTest.msg(sim, "put the selectedText of " + ref + " into gR");
		check(CorePlayerTest.global("gR").equals("gamma delta"), "the selectedText of the list: " + CorePlayerTest.global("gR"));

		// an unlocked field: a drag selects from the press to the pointer, a double click the word, Shift extends
		CorePlayerTest.msg(sim, "set the autoSelect of " + ref + " to false");
		CorePlayerTest.msg(sim, "set the dontWrap of " + ref + " to false");
		CorePlayerTest.msg(sim, "set the lockText of " + ref + " to false");
		sim.turns(5);
		press(sim, 13, 15, 1);
		sim.mouseX = 200; sim.mouseY = 10 + 1 + 16 + 6; // the end of line 2
		sim.turns(4);
		release(sim, 200, 10 + 1 + 16 + 6);
		check(TTalk.openField == f, "the field is open");
		check(f.view().getSelectionStart() == 0 && f.view().getSelectionEnd() == 22, "a drag over line 1 and 2: " + f.view().getSelectionStart() + "-" + f.view().getSelectionEnd());
		press(sim, 14 + 6 * 7, 15, 2); // on "beta", a double click
		release(sim, 14 + 6 * 7, 15);
		check(f.view().getSelectionStart() == 6 && f.view().getSelectionEnd() == 10, "a double click: the word " + f.view().getSelectionStart() + "-" + f.view().getSelectionEnd());
		sim.mods = PlayerHost.SHIFT;
		press(sim, 200, 10 + 1 + 32 + 6, 1); // Shift: on to the end of line 3
		release(sim, 200, 10 + 1 + 32 + 6);
		sim.mods = 0;
		check(f.view().getSelectionStart() == 6 && f.view().getSelectionEnd() == 30, "Shift-click extends: " + f.view().getSelectionStart() + "-" + f.view().getSelectionEnd());
		// Tab on the card (no field open): the tabKey command, HyperCard opens the next unlocked field with its text selected
		sim.click(300, 200);
		sim.turns(3);
		check(TTalk.openField != f, "a click on the card closes the field");
		sim.key(9, 9);
		sim.turns(3);
		check(TTalk.openField == f && f.view().getSelectionStart() == 0 && f.view().getSelectionEnd() == f.getText().length(), "Tab opens the unlocked field: " + (TTalk.openField == f) + " " + f.view().getSelectionStart() + "-" + f.view().getSelectionEnd());
		// a click that opens the field: openField's select text of me stays, through the press held (and moved) and the
		// release, and typing replaces the text (Living Labyrinth's Slow down field: "8" + typed 4 became 84)
		String saved = String.join("\n", f.getScript());
		f.setScript("on openField\nselect text of me\nend openField");
		sim.click(300, 200);
		sim.turns(3);
		check(TTalk.openField != f, "the field closed again");
		press(sim, 14 + 6 * 7, 15, 1);
		sim.mouseX = 14 + 6 * 9; sim.turns(4);
		release(sim, 14 + 6 * 9, 15);
		check(TTalk.openField == f && f.view().getSelectionStart() == 0 && f.view().getSelectionEnd() == f.getText().length(), "openField's select text of me after the click: " + f.view().getSelectionStart() + "-" + f.view().getSelectionEnd());
		sim.key(0, '4');
		sim.turns(3);
		check("4".equals(f.getText()), "typing replaced the selected text: " + f.getText());
		f.setScript(saved);
		sim.click(300, 200);
		sim.turns(3);
		CorePlayerTest.msg(sim, "put \"alpha beta\" & return & \"gamma delta\" & return & \"epsilon\" into " + ref);
		CorePlayerTest.msg(sim, "set the lockText of " + ref + " to true");

		// a scrolling field's scroll bar: the thumb dragged, a click below it pages down, the wheel
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField s = card.fldList.get(card.fldList.size() - 1);
		String sref = "card field " + card.fldList.size();
		CorePlayerTest.msg(sim, "set the rect of " + sref + " to 220,10,400,110");
		CorePlayerTest.msg(sim, "set the style of " + sref + " to scrolling");
		CorePlayerTest.msg(sim, "set the lockText of " + sref + " to true");
		CorePlayerTest.msg(sim, "set the textHeight of " + sref + " to 16");
		CorePlayerTest.msg(sim, "set the fixedLineHeight of " + sref + " to true");
		StringBuilder lines = new StringBuilder();
		for (int i = 1; i <= 30; i++) lines.append(i == 1 ? "" : "\n").append("line ").append(i);
		s.setText(lines.toString());
		sim.loop.markDirty();
		sim.turns(5);
		int[] t = CardRenderer.scrollThumb(s);
		check(t != null && t[0] == CardRenderer.SCROLL_TRACK_TOP, "the scroll bar has a thumb at the top: " + java.util.Arrays.toString(t));
		int bx = s.left + s.width - 8;
		press(sim, bx, s.top + t[0] + 3, 1);
		sim.mouseY = s.top + t[0] + 3 + 20;
		sim.turns(4);
		release(sim, bx, s.top + t[0] + 3 + 20);
		int expected = (int) Math.round(20.0 * t[3] / (t[2] - t[1]));
		check(s.scroll == expected, "the thumb dragged 20 down: scroll " + s.scroll + ", expected " + expected);
		check(s.view().getSelectionStart() == s.view().getSelectionEnd() && TTalk.openField != s, "the scroll bar is no text");
		int before = s.scroll;
		t = CardRenderer.scrollThumb(s);
		press(sim, bx, s.top + t[0] + t[1] + 4, 1); // below the thumb
		release(sim, bx, s.top + t[0] + t[1] + 4);
		check(s.scroll == before + CardRenderer.scrollVisible(s) - 16, "a click below the thumb: a page down " + before + " -> " + s.scroll);
		before = s.scroll;
		sim.events.add(new int[]{PlayerHost.WHEEL, s.left + 20, s.top + 20, 0, 0, 0, 30});
		sim.turns(3);
		check(s.scroll == before + 30, "the wheel: 30 down " + before + " -> " + s.scroll);
		sim.events.add(new int[]{PlayerHost.WHEEL, s.left + 20, s.top + 20, 0, 0, 0, -100000});
		sim.turns(3);
		check(s.scroll == 0, "the wheel up past the top: " + s.scroll);
		// Cut from a field, then select text of msg and Paste: into the message box (HyperPiece 2 card 75's ショートカット)
		CorePlayerTest.msg(sim, "set the lockText of " + ref + " to false");
		CorePlayerTest.msg(sim, "put \"cut me\" into " + ref);
		card.setScript("on cutPaste\nput \"1111\"\nselect text of " + ref + "\ntype \"x\" with commandKey\nselect text of msg\ntype \"v\" with commandKey\nend cutPaste");
		CorePlayerTest.msg(sim, "cutPaste");
		sim.turns(5);
		String lastMsg = "";
		for (String p : sim.posts) if (p.startsWith("msg: ")) lastMsg = p.substring(5);
		check(f.getText().isEmpty(), "the field's text was cut: [" + f.getText() + "]");
		check(lastMsg.equals("cut me"), "and pasted over the message box's: [" + lastMsg + "]");
		System.out.println("CorePlayerClickTextTest OK");
		System.exit(0);
	}
}
