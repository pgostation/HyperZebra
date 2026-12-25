import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Earth 〜魔法の水晶〜 in the browser player (Nov 11):
 * (1) a key typed while a handler runs goes, when its turn comes, to the card shown by then, as HyperCard takes it from its
 *     event queue: an arrow key typed ahead while a step met a monster reached the map card's bkgnd after the go to the
 *     battle card ("send mouseStillDown to bg btn Right": no such button). TTalk retargets a queued key message whose card
 *     (or field) is no longer the one shown; shared with the desktop.
 * (3) a line typed into the message box that is an expression shows its value there ("1 + 2", "the version", a chunk
 *     such as char 1 of "abc"): its value
 *     was dropped, and a first word no handler takes was "Can't understand"; TTalk.messageBoxValue, desktop GMsg too.
 * (2) the press that opens a pop-up button's menu is no mouseClick for the mouseUp handler the chosen line sends: the item
 *     menu's "otalk" (repeat … if the mouseClick then exit repeat) let its first line go after one blink. PlayerUiHost
 *     forgets clicks when a handler starts from idle, as the desktop's GUI.forgetClicks.
 * (9) typing in the player's field (PlainFieldView) styles the new text as TextEdit: the character before at an insertion
 *     point, a replaced selection's first character, the null scrap after a deletion (HyperCard RTF, Nov 13).
 */
public class CorePlayerTypeAheadTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** a point of the card with no part on it */
	static int[] emptySpot(OStack st) {
		for (int y = st.height - 3; y > 2; y -= 7) for (int x = st.width - 3; x > 2; x -= 7)
			if (HeadlessPointer.partAt(x, y, new boolean[1]) == null) return new int[] {x, y};
		throw new AssertionError("no empty spot on the card");
	}

	/** (3) A typed expression that calls functions: the card's handler of its first word first, each function called once (a
	 *  line read as a message, then as an expression, called them twice), a script's error told once, statements after it run */
	static void functionCalls(PlayerSim sim, OCard card) {
		String before = String.join("\n", card.scriptList);
		card.setScript(String.join("\n",
			"function bump n", "global gCalls", "add 1 to gCalls", "return n", "end bump",
			"function broken n", "global gCalls", "add 1 to gCalls", "put 1 + \"abc\" into n", "return n", "end broken",
			"function quits n", "global gCalls", "add 1 to gCalls", "exit to HyperCard", "end quits",
			"on max a", "global gMax", "put a into gMax", "end max",
			// such a line in a handler, sent or done by one, stays an error
			"on took", "pi * 2", "end took", "on sends", "send \"pi * 2\" to this card", "end sends", "on does", "do \"pi * 2\"", "end does",
			"on pi", "global gPi", "put \"handler\" into gPi", "end pi",
			"on item a", "global gItem", "put a into gItem", "end item",
			"function sum a, b", "return \"sum:\" & a & \"/\" & b", "end sum"));
		// the line, the message box after it, the calls of the card's function, the dialogs
		Object[][] lines = {
			{"round(bump(3.14159), 2)", "3.14", 1, 0}, {"sqrt(bump(16)) + bump(1)", "5", 2, 0}, {"sqrt(bump(16))", "4", 1, 0},
			{"round(broken(3.14159), 2)", null, 1, 1}, {"sqrt(broken(16))", null, 1, 1}, {"round(quits(3.14159), 2)", null, 1, 0},
			{"round(\"abc\", 2)", null, 0, 1}, {"sqrt(bump(\"abc\"))", null, 1, 1}, {"number(bump(3))", null, 1, 1},
			{"max(3, 9)", null, 0, 0}, {"sqrt(16); put bump(3) into gAfter", null, 1, 0},
			{"sqrt(bump(16))\nput bump(3) into gAfter", null, 2, 0},
			// first words that are no message: read as an expression at once, so in order (gCalls is still 0: "11" before)
			{"(bump(1)) + 1", "2", 1, 0}, {"(gCalls & bump(1))", "01", 1, 0}, {"-bump(2) + 1", "-1", 1, 0}, {"-- bump(2)", null, 0, 0},
			{"char 1 of bump(\"abc\")", "a", 1, 0}, {"word bump(2) of \"one two\"", "two", 1, 0}, {"there is a card bump(1)", "true", 1, 0},
			{"the number of chars of bump(\"abc\")", "3", 1, 0}, {"char 1 of broken(\"abc\")", null, 1, 1}, {"-quits(1)", null, 1, 0},
			{"char 1 of (bump(\"abc\") + 1)", null, 1, 1}, {"(bump(1)) foo", null, 1, 1},
			// the stack's own functions, one named like a built-in too
			{"bump(bump(3))", "3", 2, 0}, {"bump(3) & gCalls & bump(4)", "314", 2, 0}, {"sum(bump(1), 2)", "sum:1/2", 1, 0},
			// a line that may be a message first, then an expression or an error: the functions' results are kept
			{"not bump(true)", "false", 1, 0}, {"foo bump(3)", null, 1, 1}, {"foo(bump(3))", null, 1, 1}, {"12 bump(1)", null, 1, 1},
			{"gCalls bump(1)", null, 1, 1}, {"gCalls + bump(\"abc\")", null, 1, 1}, {"1 + bump(\"abc\")", null, 1, 1}, {"1 + bump(1)", "2", 1, 0},
			{"controlKey(bump(3))", null, 1, 0}, {"item bump(2) of \"a,b\"", "b", 1, 0}, {"item bump(2)", null, 1, 0},
			{"pi", null, 0, 0}, {"two * bump(2)", "4", 1, 0}, {"[bump(1), 2]", "[1, 2]", 1, 0}, {"true bump(1)", null, 1, 1},
			{"if true then put bump(3) into gAfter", null, 1, 0}, {"if true then two * bump(2)", "4", 1, 0},
			{"return", null, 0, 1}, {"two * 3; put bump(3) into gAfter", null, 1, 0},
			{"took", null, 0, 1}, {"sends", null, 0, 1}, {"does", null, 0, 1}, {"me & 3", null, 0, 1},
		};
		for (Object[] t : lines) {
			String line = (String) t[0], shown = t[1] == null ? line : (String) t[1];
			CorePlayerTest.msg(sim, "put 0 into gCalls");
			int dialogs = sim.dialogs.size();
			CorePlayerTest.msg(sim, line);
			check(UiHost.get().msgText().equals(shown), line + " leaves " + shown + " in the message box: " + UiHost.get().msgText());
			check(CorePlayerTest.global("gCalls").equals("" + t[2]), line + " calls the function " + t[2] + " times: " + CorePlayerTest.global("gCalls"));
			check(sim.dialogs.size() - dialogs == (Integer) t[3], line + " shows " + t[3] + " error dialogs: " + sim.dialogs.subList(dialogs, sim.dialogs.size()));
		}
		check(CorePlayerTest.global("gMax").equals("3,9"), "the card's on max takes max(3, 9): " + CorePlayerTest.global("gMax"));
		check(CorePlayerTest.global("gPi").equals("handler"), "the card's on pi takes pi: " + CorePlayerTest.global("gPi"));
		check(CorePlayerTest.global("gItem").equals("2"), "the card's on item takes item bump(2): " + CorePlayerTest.global("gItem"));
		check(CorePlayerTest.global("gAfter").equals("3"), "the statement after the ; ran: " + CorePlayerTest.global("gAfter"));
		card.setScript(before);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayertypeahead");
		Path stack = dir.resolve("TypeAhead.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		sim.nanosPerLook = 1_000_000L; // the handlers' waits go by
		OStack st = HZ.stack();
		OCard first = st.curCard;
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard second = st.curCard;
		check(second != first, "a second card");
		second.setScript(String.join("\n", "on keyDown k", "global gKey", "put \"second:\" & k after gKey", "end keyDown"));
		CorePlayerTest.msg(sim, "go to card id " + first.id);
		check(st.curCard == first, "back on the first card");
		first.setScript(String.join("\n", "on mouseUp", "wait 20 ticks", "go to card id " + second.id, "end mouseUp",
			"on keyDown k", "global gKey", "put \"first:\" & k after gKey", "end keyDown"));
		CorePlayerTest.msg(sim, "put empty into gKey");

		// (1) a click whose handler waits and goes on; a key typed meanwhile
		int[] p = emptySpot(st);
		sim.at(100_000_000L, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 'X', 'x', 0}); // 0.1 s on: in the middle of the wait
		sim.events.add(new int[] {PlayerHost.DOWN, p[0], p[1], 0, 0, 0, 1});
		sim.events.add(new int[] {PlayerHost.UP, p[0], p[1], 0, 0, 0, 1});
		for (int i = 0; i < 4000 && CorePlayerTest.global("gKey").isEmpty(); i++) sim.turns(1);
		check(st.curCard == second, "the handler went to the second card");
		check(CorePlayerTest.global("gKey").equals("second:x"), "the key typed ahead goes to the card shown when it is taken: " + CorePlayerTest.global("gKey"));
		check(TTalk.keyTargetLeft(first, second) && !TTalk.keyTargetLeft(second, second), "keyTargetLeft");

		// (2) a pop-up button: the press opening its menu is not the mouseClick of the mouseUp the chosen line sends
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton b = second.btnList.get(second.btnList.size() - 1);
		CorePlayerTest.msg(sim, "set the style of last button to popup");
		CorePlayerTest.msg(sim, "put \"one\" & return & \"two\" into last button");
		b.setScript(String.join("\n", "on mouseUp", "global gClick", "put the mouseClick & \",\" & the selectedLine of me into gClick", "end mouseUp"));
		check(b.style == 8, "a pop-up button: " + b.style);
		CorePlayerTest.msg(sim, "put empty into gClick");
		int x = b.left + b.width - 4, y = b.top + b.height / 2;
		sim.events.add(new int[] {PlayerHost.DOWN, x, y, 0, 0, 0, 1});
		sim.turns(3);
		sim.events.add(new int[] {PlayerHost.UP, x, y, 0, 0, 0, 1});
		sim.typed = "2";
		sim.events.add(new int[] {PlayerHost.POPUP, 0, 0, 0, 0, 0, 1});
		for (int i = 0; i < 200 && CorePlayerTest.global("gClick").isEmpty(); i++) sim.turns(1);
		String got = CorePlayerTest.global("gClick");
		check(got.startsWith("false,") && got.contains("line 2"), "no mouseClick in the pop-up's mouseUp, line 2 chosen: " + got);

		// (3) an expression typed into the message box: its value goes there (HyperCard); a command or an unknown word does not
		String[][] typed = {
			{"1 + 2", "3"}, {"the version", "3.0"}, {"\"abc\"", "abc"}, {"sqrt(16)", "4"}, {"(2 * 3) & \"x\"", "6x"},
			{"the number of cards > 1", "true"}, {"length(\"hello\")", "5"},
			// a chunk first (Favorite Story: line 1 of bg fld "敵の値" typed while it fought): "Can't understand of", not the value
			{"char 1 of \"abc\"", "a"}, {"item 2 of \"a,b\"", "b"}, {"word 2 of \"one two\" & \"!\"", "two!"}, {"last char of \"xyz\"", "z"},
			{"line 2 of (\"x\" & return & \"y\")", "y"},
			// there is a … (Import/Export Tools check: "Cannot interpret a", HyperCard shows true/false)
			{"there is a card 1", "true"}, {"there is no card 1", "false"},
			// a built-in function's call with a chunk or more than one parameter (Dec 19): sent as the message round, it had one
			// parameter, "5.256,2" ("A number is required here")
			{"round(item 1 of \"5.256,6\", 2)", "5.26"}, {"round(3.14159, 2)", "3.14"}, {"Round (3.14159, 2) & \"x\"", "3.14x"},
			{"max(item 1 of \"3,9\", 4)", "4"}, {"length(word 2 of \"ab cde\")", "3"}, {"sum(1, 2, 3) * 2", "12"},
			{"min(2, 3) + max(1, 2)", "4"}, {"sqrt(16) is 4", "true"}, {"random(1) + 1", "2"}, {"length(\"a;b\")", "3"},
			{"offset(\"b\", \"abc\")", "2"}, {"replaceText(\"abc\", \"b\", \"x\")", "axc"},
			// a constant first (the first word was read as a command's name: an error, its value lost), alone too; an unquoted word
			{"pi", "3.14159265358979323846"}, {"PI * 2", "6.283185"}, {"pi*2 -- twice", "6.283185"}, {"pi - 1", "2.141593"},
			{"true and not false", "true"}, {"three + four", "7"}, {"quote & \"hi\" & quote & comma", "\"hi\","}, {"empty is \"\"", "true"},
			{"up", "up"}, {"empty", ""}, {"foo & 3", "foo3"}, {"return & \"x\" is in (\"a\" & return & \"x\")", "true"}, {"foo is \"foo\"", "true"},
			// a list, a dictionary, a number without its zero
			{"[1,2,3]", "[1, 2, 3]"}, {"{\"a\": 1}", "{a: 1}"}, {".5 + 1", "1.5"}, {".5", ".5"},
			// functions that are not in TTalk.funcSet (TUtil.EXTRA_FUNCTIONS)
			{"base64Encode(\"Hi\")", "SGk="}, {"byteOffset(\"c\", \"abcd\")", "3"}, {"textDecode(textEncode(\"Zebra\", \"UTF-8\"), \"UTF-8\")", "Zebra"},
		};
		for (String[] t : typed) {
			CorePlayerTest.msg(sim, t[0]);
			check(UiHost.get().msgText().equals(t[1]), t[0] + " in the message box shows " + t[1] + ": " + UiHost.get().msgText());
		}
		functionCalls(sim, st.curCard);
		CorePlayerTest.msg(sim, "put 42 into gTyped");
		CorePlayerTest.msg(sim, "gTyped");
		check(UiHost.get().msgText().equals("42"), "a message-box variable shows its value: " + UiHost.get().msgText());
		// a variable first, then an operator (HyperCard shows the value: "gTyped + 1" was "Missing value", the MCP check, Dec 12)
		String[][] withVariable = {
			{"gTyped + 1", "43"}, {"gTyped & \",\" & gTyped", "42,42"}, {"gTyped * 2 - 4", "80"}, {"gTyped > 40", "true"},
			{"gTyped is 42", "true"}, {"gTyped div 5", "8"}, {"gTyped mod 5", "2"}, {"gTyped && \"x\"", "42 x"},
		};
		for (String[] t : withVariable) {
			int before = sim.dialogs.size();
			CorePlayerTest.msg(sim, t[0]);
			check(UiHost.get().msgText().equals(t[1]) && sim.dialogs.size() == before,
				t[0] + " in the message box shows " + t[1] + ": " + UiHost.get().msgText() + " " + sim.dialogs);
		}
		int beforeWord = sim.dialogs.size();
		CorePlayerTest.msg(sim, "gTyped 5");
		check(sim.dialogs.size() == beforeWord + 1 && UiHost.get().msgText().equals("gTyped 5"), "a variable with a word after it is no expression: " + UiHost.get().msgText() + " " + sim.dialogs);
		int dialogs = sim.dialogs.size();
		CorePlayerTest.msg(sim, "go to card id " + first.id);
		check(UiHost.get().msgText().equals("go to card id " + first.id) && st.curCard == first && sim.dialogs.size() == dialogs, "a command keeps its line: " + UiHost.get().msgText());
		CorePlayerTest.msg(sim, "xyzzyNoSuch");
		check(sim.dialogs.size() == dialogs + 1 && UiHost.get().msgText().equals("xyzzyNoSuch"), "an unknown word is still an error: " + sim.dialogs);
		CorePlayerTest.msg(sim, "the nosuchproperty of this card");
		check(sim.dialogs.size() == dialogs + 2, "an expression that fails is an error: " + sim.dialogs);
		CorePlayerTest.msg(sim, "the selectedLine & \"x\"");
		check(sim.dialogs.size() == dialogs + 2 && UiHost.get().msgText().equals("x"), "the selectedLine & x is its value: " + UiHost.get().msgText() + " " + sim.dialogs);

		// (4) put x into the clickLine (Import/Export Tools: the pop-up's choice into the line clicked) writes that line
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField f = st.curCard.fldList.get(st.curCard.fldList.size() - 1);
		CorePlayerTest.msg(sim, "set the lockText of last card field to true");
		CorePlayerTest.msg(sim, "put \"None\" & return & \"None\" & return & \"None\" into last card field");
		f.setScript(String.join("\n", "on mouseDown", "get \"2,Name\"", "put item 2 of it into the clickline", "end mouseDown"));
		int lx = f.left + 10, ly = f.top + f.textHeight / 2 + 3;
		sim.events.add(new int[] {PlayerHost.DOWN, lx, ly, 0, 0, 0, 1});
		sim.events.add(new int[] {PlayerHost.UP, lx, ly, 0, 0, 0, 1});
		sim.turns(20);
		check(f.getText().equals("Name\nNone\nNone"), "put into the clickLine: [" + f.getText().replace("\n", "|") + "]");

		// (5) a card press let go outside the card window sends no mouseUp (desktop GUI.releasedInCard; DancingButton4, Nov 13:
		//     dragged to the screen's edge and let go, its card mouseUp started the dance again); let go on the card it does
		st.curCard.setScript(String.join("\n", "on mouseUp", "global gUp", "put \"up\" after gUp", "end mouseUp"));
		CorePlayerTest.msg(sim, "put empty into gUp");
		int[] e = emptySpot(st);
		sim.events.add(new int[] {PlayerHost.DOWN, e[0], e[1], 0, 0, 0, 1});
		sim.events.add(new int[] {PlayerHost.UP, st.width + 40, st.height + 30, 0, 0, 0, 1});
		sim.turns(20);
		check(CorePlayerTest.global("gUp").isEmpty(), "no card mouseUp let go off the card: " + CorePlayerTest.global("gUp"));
		sim.events.add(new int[] {PlayerHost.DOWN, e[0], e[1], 0, 0, 0, 1});
		sim.events.add(new int[] {PlayerHost.UP, st.width - 1, st.height - 1, 0, 0, 0, 1});
		sim.turns(20);
		check(CorePlayerTest.global("gUp").equals("up"), "card mouseUp let go elsewhere on the card: " + CorePlayerTest.global("gUp"));

		// (6) a list field (locked, autoSelect, dontWrap): the selected line follows the pointer dragged in it, as the desktop
		//     (HC J-2.3); dragged off it, it stays the last line it was on and the release there sends no mouseUp. Drag and
		//     Drop 1.1 (Nov 13) drops the line at the selectedLine its mouseUp reads: in the browser it stayed the pressed line
		CorePlayerTest.msg(sim, "go to card id " + first.id); // ((4)'s mouseUp went on to the first card's: to the second)
		check(first.fldList.contains(f), "the field of (4) is on the first card");
		CorePlayerTest.msg(sim, "set the dontWrap of card field id " + f.id + " to true");
		CorePlayerTest.msg(sim, "set the autoSelect of card field id " + f.id + " to true");
		CorePlayerTest.msg(sim, "put \"a\" & return & \"b\" & return & \"c\" & return & \"d\" & return & \"e\" into card field id " + f.id + "");
		CorePlayerTest.msg(sim, "set the rect of card field id " + f.id + " to 20,20,200,140");
		CorePlayerTest.msg(sim, "put empty into gDrop");
		f.setScript(String.join("\n", "on mouseUp", "global gDrop", "put word 2 of the selectedLine of me after gDrop", "end mouseUp"));
		// (sim.at: the press, moves and release also set the pointer and the button, as the page does)
		int lh = f.lineHeight(), fx = f.left + 12;
		java.util.function.IntUnaryOperator lineY = n -> f.top + 1 + (n - 1) * lh + lh / 2;
		check(f.isListField(), "a list field: " + f.enabled + " " + f.autoSelect + " " + f.dontWrap + " " + sim.dialogs);
		sim.at(0, new int[] {PlayerHost.DOWN, fx, lineY.applyAsInt(2), 0, 0, 0, 1});
		sim.turns(3);
		check(f.getSelectedLine() == 2, "the pressed line is selected: " + f.getSelectedLine());
		sim.at(0, new int[] {PlayerHost.MOVE, fx, lineY.applyAsInt(3), 0, 0, 0, 1});
		sim.turns(3);
		sim.at(0, new int[] {PlayerHost.MOVE, fx, lineY.applyAsInt(5), 0, 0, 0, 1});
		sim.turns(3);
		check(f.getSelectedLine() == 5, "dragged to line 5: " + f.getSelectedLine());
		sim.at(0, new int[] {PlayerHost.UP, fx, lineY.applyAsInt(5), 0, 0, 0, 1});
		sim.turns(20);
		check(CorePlayerTest.global("gDrop").equals("5"), "the mouseUp reads line 5: " + CorePlayerTest.global("gDrop"));
		// off the field: the line stays the last one the pointer was on; no mouseUp
		sim.at(0, new int[] {PlayerHost.DOWN, fx, lineY.applyAsInt(1), 0, 0, 0, 1});
		sim.turns(3);
		sim.at(0, new int[] {PlayerHost.MOVE, fx, lineY.applyAsInt(4), 0, 0, 0, 1});
		sim.turns(3);
		sim.at(0, new int[] {PlayerHost.MOVE, f.left + f.width + 30, lineY.applyAsInt(2), 0, 0, 0, 1});
		sim.turns(3);
		sim.at(0, new int[] {PlayerHost.UP, f.left + f.width + 30, lineY.applyAsInt(2), 0, 0, 0, 1});
		sim.turns(20);
		check(f.getSelectedLine() == 4, "off the field the line stays 4: " + f.getSelectedLine());
		check(CorePlayerTest.global("gDrop").equals("5"), "no mouseUp let go off the field: " + CorePlayerTest.global("gDrop"));
		// (7) a press the page lost (player.js cancelPress: the window lost the focus mid-drag) is a release with -1 where the
		//     pointer was last: no mouseUp even over the field, the button up; the next drag works
		sim.at(0, new int[] {PlayerHost.DOWN, fx, lineY.applyAsInt(1), 0, 0, 0, 1});
		sim.turns(3);
		sim.at(0, new int[] {PlayerHost.MOVE, fx, lineY.applyAsInt(3), 0, 0, 0, 1});
		sim.turns(3);
		sim.at(0, new int[] {PlayerHost.UP, fx, lineY.applyAsInt(3), 0, 0, 0, -1});
		sim.turns(20);
		check(!sim.mouseIsDown() && CorePlayerTest.global("gDrop").equals("5"), "a cancelled release sends no mouseUp: " + CorePlayerTest.global("gDrop"));
		sim.at(0, new int[] {PlayerHost.DOWN, fx, lineY.applyAsInt(2), 0, 0, 0, 1});
		sim.turns(3);
		sim.at(0, new int[] {PlayerHost.UP, fx, lineY.applyAsInt(2), 0, 0, 0, 1});
		sim.turns(20);
		check(CorePlayerTest.global("gDrop").equals("52"), "the next drag after it drops: " + CorePlayerTest.global("gDrop"));

		// (8) a check box held (autoHilite): its box gets a thick frame while the pointer is in it, without the check mark,
		//     as HyperCard's control tracking; dragged out, plain again; let go there, no mouseUp and the hilite unchanged.
		//     Sticky Buttons' Highlight Grouped Text (Nov 13) showed nothing at all while pressed
		CorePlayerTest.msg(sim, "new button");
		OButton cb = st.curCard.btnList.get(st.curCard.btnList.size() - 1);
		CorePlayerTest.msg(sim, "set the style of card button id " + cb.id + " to checkBox");
		CorePlayerTest.msg(sim, "set the rect of card button id " + cb.id + " to 220,200,330,220");
		CorePlayerTest.msg(sim, "set the autoHilite of card button id " + cb.id + " to true");
		CorePlayerTest.msg(sim, "set the hilite of card button id " + cb.id + " to false");
		cb.setScript(String.join("\n", "on mouseUp", "global gCheck", "put \"up\" after gCheck", "end mouseUp"));
		CorePlayerTest.msg(sim, "put empty into gCheck");
		check(cb.style == 9, "a check box: " + cb.style);
		int bx = cb.left + 3, by = cb.top + (cb.height - 12) / 2; // the 12-pixel box (CardRenderer.toggle)
		java.util.function.IntBinaryOperator px = (ix, iy) -> sim.image.getRGB(ix, iy) & 0xFFFFFF;
		sim.turns(5);
		check(px.applyAsInt(bx + 1, by + 6) == 0xFFFFFF, "the box's inside is white before the press");
		sim.at(0, new int[] {PlayerHost.DOWN, cb.left + 6, cb.top + 10, 0, 0, 0, 1});
		sim.turns(5);
		check(px.applyAsInt(bx + 1, by + 6) == 0 && px.applyAsInt(bx + 6, by + 1) == 0, "held: the box's frame is thick");
		check(px.applyAsInt(bx + 6, by + 6) == 0xFFFFFF, "held: no check mark (not hilited)");
		sim.at(0, new int[] {PlayerHost.MOVE, cb.left + 6, cb.top - 40, 0, 0, 0, 1});
		sim.turns(5);
		check(px.applyAsInt(bx + 1, by + 6) == 0xFFFFFF, "dragged out: the box plain again");
		sim.at(0, new int[] {PlayerHost.UP, cb.left + 6, cb.top - 40, 0, 0, 0, 1});
		sim.turns(20);
		check(!cb.getHilite() && CorePlayerTest.global("gCheck").isEmpty(), "let go outside: no mouseUp, not checked: " + CorePlayerTest.global("gCheck"));
		sim.at(0, new int[] {PlayerHost.DOWN, cb.left + 6, cb.top + 10, 0, 0, 0, 1});
		sim.turns(3);
		sim.at(0, new int[] {PlayerHost.UP, cb.left + 6, cb.top + 10, 0, 0, 0, 1});
		sim.turns(20);
		check(cb.getHilite() && CorePlayerTest.global("gCheck").equals("up"), "let go in it: checked, mouseUp: " + CorePlayerTest.global("gCheck"));
		check(px.applyAsInt(bx + 1, by + 6) == 0xFFFFFF && px.applyAsInt(bx + 6, by + 6) == 0, "checked: thin frame, the cross");

		// (9) typing in the player's field view keeps the runs as TextEdit (HyperCard RTF, Nov 13): after a bold-italic word
		//     the typed character is bold-italic (the one before; it took the next character's, as a script's put does), typed
		//     over a selected italic word the text is italic (its first character's), and deleted then typed there too
		CorePlayerTest.msg(sim, "doMenu \"New Field\""); CorePlayerTest.msg(sim, "choose browse tool");
		OField tf = st.curCard.fldList.get(st.curCard.fldList.size() - 1);
		CorePlayerTest.msg(sim, "put \"one two three\" into card field id " + tf.id);
		CorePlayerTest.msg(sim, "set the textStyle of word 2 of card field id " + tf.id + " to bold,italic");
		PlainFieldView tv = new PlainFieldView(tf);
		tv.setCaretPosition(7); tv.replaceSelection("X");
		check("one twoX three".equals(tf.getText()) && tf.textStyleAt(7).style == 3, "typed after the bold-italic word: bold-italic (" + tf.textStyleAt(7).style + ")");
		check(tf.textStyleAt(8).style == 0, "the space after it plain");
		tv.select(4, 8); tv.replaceSelection("2");
		check("one 2 three".equals(tf.getText()) && tf.textStyleAt(4).style == 3 && tf.textStyleAt(3).style == 0, "typed over the selected word: its style (" + tf.textStyleAt(4).style + ")");
		tv.select(4, 5); tv.replaceSelection(""); tv.replaceSelection("w");
		check("one w three".equals(tf.getText()) && tf.textStyleAt(4).style == 3, "deleted, then typed there: the deleted text's style (" + tf.textStyleAt(4).style + ")");
		System.out.println("CorePlayerTypeAheadTest OK");
		System.exit(0);
	}
}
