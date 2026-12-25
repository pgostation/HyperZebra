import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The player's Tool menu and the button and field tools by the mouse (HeadlessMenus, HzAuthTool; GMenu and AuthGUI on the
 * desktop): a tool chosen from the menu bar is "the tool"; a paint tool shows the paint menu bar (Paint, Options), the browse
 * tool the card's again; the items the player cannot do are off. With the button tool a press selects a button with no
 * messages, a drag moves it, a drag from its corner sizes it, Command-drag makes a transparent one (newButton), Option-drag a
 * copy, Delete removes the selected one; the field tool does the same with fields.
 */
public class CorePlayerToolMenuTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static String eval(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put " + expr + " into gResult");
		return CorePlayerTest.global("gResult");
	}
	static void menu(PlayerSim sim, String title, String item) {
		sim.typed = title + "\n" + item;
		sim.events.add(new int[]{PlayerHost.MENU, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(3);
	}
	static void drag(PlayerSim sim, int x0, int y0, int x1, int y1, int mods) {
		sim.mouseX = x0; sim.mouseY = y0; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, x0, y0, mods, 0, 0, 1});
		sim.turns(2);
		sim.mouseX = (x0 + x1) / 2; sim.mouseY = (y0 + y1) / 2;
		sim.turns(2);
		sim.mouseX = x1; sim.mouseY = y1;
		sim.turns(2);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, x1, y1, mods, 0, 0, 1});
		sim.turns(3);
	}
	static String menuLine(String text, String menu, String item) {
		boolean in = false;
		for (String line : text.split("\n")) {
			if (line.startsWith("M\t")) { in = line.split("\t")[1].equals(menu); continue; }
			if (in && line.startsWith("I\t" + item + "\t")) return line;
		}
		return null;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayertoolmenu");
		Path stack = dir.resolve("Tools.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		OCard card = st.curCard;
		st.setScript("on newButton\nglobal gLog\nput \"newButton;\" after gLog\nend newButton\n"
			+ "on newField\nglobal gLog\nput \"newField;\" after gLog\nend newField\n"
			+ "on mouseDown\nglobal gLog\nput \"mouseDown;\" after gLog\nend mouseDown\n"
			+ "on mouseUp\nglobal gLog\nput \"mouseUp;\" after gLog\nend mouseUp");
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");
		for (OButton b : card.btnList) b.setScript("");
		CorePlayerTest.msg(sim, "global gLog, gResult");
		CorePlayerTest.msg(sim, "put empty into gLog");

		// what the player cannot do is greyed (the desktop's editors and windows), what it does is on
		String bar = PlayerLoop.menuText();
		check(menuLine(bar, "Go", "Show Launcher") == null, "Go has no Show Launcher item");
		for (String[] off : new String[][] {{"File", "Open Stack…"}, {"File", "Print Card"}, {"File", "Export for Web…"}, {"Edit", "Icon…"}, {"Edit", "Text Style…"},
			{"Edit", "Resource…"}, {"Edit", "Sound…"}, {"Edit", "Copy Card"}, {"Go", "Help"}, {"Objects", "Card Info…"},
			{"Objects", "Stack Info…"}, {"Objects", "New Background"}, {"Objects", "New Shape"}, {"File", "Open Recent Stack"}})
			check(menuLine(bar, off[0], off[1]) != null && menuLine(bar, off[0], off[1]).contains("\t0\t"), "greyed: " + off[1] + " " + menuLine(bar, off[0], off[1]));
		for (String[] on : new String[][] {{"File", "Save a Copy…"}, {"Go", "Message"}, {"Go", "Find…"}, {"Go", "Next"}, {"Edit", "New Card"}, {"Objects", "New Button"}})
			check(menuLine(bar, on[0], on[1]).contains("\t1\t"), "on: " + on[1] + " " + menuLine(bar, on[0], on[1]));
		check(menuLine(bar, "Edit", "Copy").contains("\t0\t"), "Copy off with nothing selected");
		CorePlayerTest.msg(sim, "hide msg");
		menu(sim, "Go", "Message");
		check(UiHost.get().msgVisible(), "Go > Message shows the message box");
		menu(sim, "Go", "Message");
		check(!UiHost.get().msgVisible(), "and hides it");
		menu(sim, "Go", "Find…");
		check(UiHost.get().msgVisible() && UiHost.get().msgText().equals("find \"\""), "Go > Find…: " + UiHost.get().msgText());
		CorePlayerTest.msg(sim, "hide msg");
		// Cut / Copy / Paste on an open field's text from the Edit menu
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField tf = card.fldList.get(card.fldList.size() - 1);
		String tref = "card field " + card.fldList.size();
		CorePlayerTest.msg(sim, "put \"hello world\" into " + tref);
		TTalk.openFieldByUser(tf);
		tf.view().select(0, 5);
		check(menuLine(PlayerLoop.menuText(), "Edit", "Copy").contains("\t1\t") && menuLine(PlayerLoop.menuText(), "Edit", "Paste").contains("\t0\t"), "Copy on with text selected, Paste off");
		menu(sim, "Edit", "Copy");
		tf.view().setCaretPosition(11);
		menu(sim, "Edit", "Paste");
		check(tf.getText().equals("hello worldhello"), "Copy, Paste: " + tf.getText());
		tf.view().select(0, 6);
		menu(sim, "Edit", "Cut");
		check(tf.getText().equals("worldhello"), "Cut: " + tf.getText());
		TTalk.closeOpenFieldByUser();
		CorePlayerTest.msg(sim, "delete " + tref);
		if (card.fldList.contains(tf)) { card.fldList.remove(tf); card.partsList.remove(tf); }
		CorePlayerTest.msg(sim, "put empty into gLog");

		// the Tool menu chooses the tool; a paint tool's menu bar
		check(menuLine(bar, "Tool", "Button").contains("\t1\t"), "Button on in the Tool menu: " + menuLine(bar, "Tool", "Button"));
		check(menuLine(bar, "Tool", "Shape").contains("\t0\t") && menuLine(bar, "Tool", "Eyedropper").contains("\t0\t"), "tools the player lacks are off");
		menu(sim, "Tool", "Button");
		check(eval(sim, "the tool").equals("button tool"), "Tool > Button: " + eval(sim, "the tool"));
		menu(sim, "Tool", "Field");
		check(eval(sim, "the tool").equals("field tool"), "Tool > Field: " + eval(sim, "the tool"));
		menu(sim, "Tool", "RoundRect");
		check(eval(sim, "the tool").equals("round rect tool"), "Tool > RoundRect: " + eval(sim, "the tool"));
		menu(sim, "Tool", "PaintBucket");
		check(eval(sim, "the tool").equals("bucket tool"), "Tool > PaintBucket: " + eval(sim, "the tool"));
		bar = PlayerLoop.menuText();
		check(bar.contains("M\tPaint\n") && bar.contains("M\tOptions\n"), "a paint tool shows the paint menus");
		check(menuLine(bar, "Go", "Show Launcher") == null, "the paint menu bar has no Show Launcher item");
		check(menuLine(bar, "Paint", "Invert").contains("\t1\t") && menuLine(bar, "Paint", "Rotate").contains("\t0\t"), "Paint: Invert on, free Rotate off");
		check(menuLine(bar, "Edit", "Undo Paint").contains("\t1\t"), "Undo Paint on");
		menu(sim, "Options", "Draw Filled");
		check(eval(sim, "the filled").equals("true"), "Options > Draw Filled sets the filled: " + eval(sim, "the filled"));
		check(menuLine(PlayerLoop.menuText(), "Options", "Draw Filled").contains("\t1\t1\t"), "and it is checked");
		menu(sim, "Options", "Draw Filled");
		check(eval(sim, "the filled").equals("false"), "and off again");
		menu(sim, "Tool", "Select");
		check(eval(sim, "the tool").equals("select tool"), "Tool > Select with a paint tool: " + eval(sim, "the tool"));
		menu(sim, "Tool", "Browse");
		check(eval(sim, "the tool").equals("browse tool") && !PlayerLoop.menuText().contains("M\tPaint\n"), "Browse: the card's menus");

		// the button tool by the mouse
		CorePlayerTest.msg(sim, "choose button tool");
		CorePlayerTest.msg(sim, "drag from 300,200 to 340,230 with commandKey");
		int n = card.btnList.size();
		OButton b = card.btnList.get(n - 1);
		CorePlayerTest.msg(sim, "set the style of cd btn " + n + " to rectangle");
		CorePlayerTest.msg(sim, "put empty into gLog");
		menu(sim, "Tool", "Browse");
		menu(sim, "Tool", "Button");
		drag(sim, 320, 215, 330, 225, 0);
		check(eval(sim, "the rect of cd btn " + n).equals("310,210,351,241"), "a drag moves the button: " + eval(sim, "the rect of cd btn " + n));
		check(CorePlayerTest.global("gLog").isEmpty(), "no mouse messages with the button tool: " + CorePlayerTest.global("gLog"));
		check(HzAuthTool.selection() == b, "the button is selected");
		drag(sim, 349, 239, 359, 249, 0);
		check(eval(sim, "the rect of cd btn " + n).equals("310,210,361,251"), "a drag from its corner sizes it: " + eval(sim, "the rect of cd btn " + n));
		drag(sim, 330, 230, 340, 250, PlayerHost.SHIFT);
		check(eval(sim, "the rect of cd btn " + n).equals("310,230,361,271"), "Shift: along one axis: " + eval(sim, "the rect of cd btn " + n));
		drag(sim, 100, 290, 60, 260, PlayerHost.COMMAND);
		check(card.btnList.size() == n + 1 && eval(sim, "the rect of cd btn " + (n + 1)).equals("60,260,101,291"), "Command-drag makes one: " + eval(sim, "the rect of cd btn " + (n + 1)));
		check(eval(sim, "the style of cd btn " + (n + 1)).equals("transparent") && CorePlayerTest.global("gLog").equals("newButton;"), "transparent, newButton: " + CorePlayerTest.global("gLog"));
		drag(sim, 320, 240, 400, 240, PlayerHost.OPTION);
		check(card.btnList.size() == n + 2 && eval(sim, "the rect of cd btn " + n).equals("310,230,361,271") && eval(sim, "the rect of cd btn " + (n + 2)).equals("390,230,441,271"),
			"Option-drag drags a copy: " + eval(sim, "the rect of cd btn " + (n + 2)));
		// two buttons in a panel: a drag moves the panel; with Objects > Select Parts in Panels the button alone; a script always that
		CorePlayerTest.msg(sim, "create panel \"Pair\"");
		CorePlayerTest.msg(sim, "set the panel of cd btn " + n + " to \"Pair\"");
		CorePlayerTest.msg(sim, "set the panel of cd btn " + (n + 2) + " to \"Pair\"");
		drag(sim, 330, 250, 335, 253, 0);
		check(eval(sim, "the topLeft of cd btn " + n).equals("315,233") && eval(sim, "the topLeft of cd btn " + (n + 2)).equals("395,233"),
			"a drag moves the whole panel: " + eval(sim, "the topLeft of cd btn " + (n + 2)));
		menu(sim, "Objects", "Select Parts in Panels");
		check(HZ.selectPanelParts, "Select Parts in Panels: on");
		drag(sim, 335, 253, 330, 250, 0);
		check(eval(sim, "the topLeft of cd btn " + n).equals("310,230") && eval(sim, "the topLeft of cd btn " + (n + 2)).equals("395,233"),
			"Select Parts in Panels: the button alone: " + eval(sim, "the topLeft of cd btn " + (n + 2)));
		menu(sim, "Objects", "Select Parts in Panels");
		check(!HZ.selectPanelParts, "and off again");
		CorePlayerTest.msg(sim, "set the topLeft of cd btn " + (n + 2) + " to 390,230");
		check(eval(sim, "the topLeft of cd btn " + n).equals("310,230"), "a script moves the button alone");
		CorePlayerTest.msg(sim, "delete panel \"Pair\"");
		// Button Info: a double click on the button (no move) shows it; a change from the page goes into the button at once
		sim.posts.clear();
		sim.mouseX = 330; sim.mouseY = 250; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, 330, 250, 0, 0, 0, 2});
		sim.turns(2);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, 330, 250, 0, 0, 0, 2});
		sim.turns(3);
		String info = sim.posts.stream().filter(x -> x.startsWith("partInfo: ")).findFirst().orElse("");
		OButton copy = b; // (the original: the copy went to the right)
		check(info.contains("T\tButton Info\n") && info.contains("W\t" + PartInfo.token(copy) + "\n") && info.contains("P\tstyle\tStyle:\trectangle\t")
			&& info.contains("C\tautoHilite\t") && info.contains("B\tClose"), "a double click: Button Info for the button\n" + info);
		check(menuLine(PlayerLoop.menuText(), "Objects", "Button Info…").contains("\t1\t") && menuLine(PlayerLoop.menuText(), "Objects", "Field Info…").contains("\t0\t"),
			"Objects > Button Info… on with a button selected");
		sim.posts.clear();
		sim.typed = PartInfo.token(copy) + "\nname\tPlay \"it\"";
		sim.events.add(new int[]{PlayerHost.PART_INFO, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(3);
		check(copy.name.equals("Play \"it\""), "the name set from Button Info: " + copy.name);
		check(sim.posts.stream().anyMatch(x -> x.startsWith("partInfoUpdate: ") && x.contains("E\tname\tButton Name:\tPlay \"it\"")), "the window told the part as it is now");
		sim.typed = PartInfo.token(copy) + "\nstyle\toval";
		sim.events.add(new int[]{PlayerHost.PART_INFO, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(3);
		check(eval(sim, "the style of cd btn " + n).equals("oval"), "Style: " + eval(sim, "the style of cd btn " + n));
		sim.typed = PartInfo.token(copy) + "\nshowName\tfalse";
		sim.events.add(new int[]{PlayerHost.PART_INFO, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(3);
		check(eval(sim, "the showName of cd btn " + n).equals("false"), "Show Name off");
		sim.posts.clear();
		menu(sim, "Objects", "Button Info…");
		check(sim.posts.stream().anyMatch(x -> x.startsWith("partInfo: ")), "Objects > Button Info… shows it too");
		// Bring Closer / Send Farther move the selected button in the stacking
		int at = card.stacking().indexOf(b);
		menu(sim, "Objects", "Send Farther");
		check(card.stacking().indexOf(b) == at - 1, "Send Farther: " + at + " -> " + card.stacking().indexOf(b));
		menu(sim, "Objects", "Bring Closer");
		check(card.stacking().indexOf(b) == at, "Bring Closer back");
		sim.events.add(new int[]{PlayerHost.KEY_DOWN, 0, 0, 0, 8, 8, 0});
		sim.turns(3);
		check(card.btnList.size() == n + 1, "Delete removes the selected button: " + card.btnList.size());
		drag(sim, 5, 335, 5, 335, 0);
		check(HzAuthTool.selection() == null || !(HzAuthTool.selection() instanceof OButton), "a press on nothing selects nothing");

		// the field tool
		menu(sim, "Tool", "Field");
		int fields = card.fldList.size();
		drag(sim, 20, 20, 80, 40, PlayerHost.COMMAND);
		check(card.fldList.size() == fields + 1 && CorePlayerTest.global("gLog").endsWith("newField;"), "Command-drag with the field tool: a field");
		drag(sim, 50, 30, 60, 50, 0);
		check(eval(sim, "the rect of cd fld " + (fields + 1)).equals("30,40,91,61"), "and a drag moves it: " + eval(sim, "the rect of cd fld " + (fields + 1)));
		OField nf = card.fldList.get(fields);
		sim.posts.clear();
		menu(sim, "Objects", "Field Info…");
		String finfo = sim.posts.stream().filter(x -> x.startsWith("partInfo: ")).findFirst().orElse("");
		check(finfo.contains("T\tField Info\n") && finfo.contains("C\tlockText\tLocked text\t0") && finfo.contains("P\tstyle\tStyle:\ttransparent\t"), "Field Info\n" + finfo);
		sim.typed = PartInfo.token(nf) + "\nlockText\ttrue";
		sim.events.add(new int[]{PlayerHost.PART_INFO, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(3);
		check(eval(sim, "the lockText of cd fld " + (fields + 1)).equals("true"), "Locked text from Field Info");
		menu(sim, "Tool", "Browse");
		check(HzAuthTool.selection() == null, "the browse tool: no selection shown");

		// the user level: no Tools menu below Painting, no Objects menu below Authoring, New Card from Typing (GMenu.applyUserLevel;
		// Royal Game of Ur sets userLevel 2 after its menus and HyperCard shows no Objects menu then)
		CorePlayerTest.msg(sim, "set userLevel to 2");
		sim.turns(2);
		bar = PlayerLoop.menuText();
		check(!bar.contains("M\tObjects\n") && !bar.contains("M\tTool\n"), "userLevel 2: no Objects, no Tools menu\n" + bar);
		check(menuLine(bar, "Edit", "New Card").contains("\t1\t") && menuLine(bar, "Edit", "Background").contains("\t0\t"), "userLevel 2: New Card on, Background off");
		CorePlayerTest.msg(sim, "set userLevel to 1");
		sim.turns(2);
		bar = PlayerLoop.menuText();
		check(menuLine(bar, "Edit", "New Card").contains("\t0\t"), "userLevel 1: New Card off " + menuLine(bar, "Edit", "New Card"));
		int cards = st.cardIdList.size();
		UiHost.get().commandKeyShortcut("N");
		sim.turns(3);
		check(st.cardIdList.size() == cards, "userLevel 1: Command-N makes no card");
		CorePlayerTest.msg(sim, "set userLevel to 5");
		sim.turns(2);
		bar = PlayerLoop.menuText();
		check(bar.contains("M\tObjects\n") && bar.contains("M\tTool\n"), "userLevel 5: Objects and Tools again");
		System.out.println("CorePlayerToolMenuTest OK");
		System.exit(0);
	}
}
