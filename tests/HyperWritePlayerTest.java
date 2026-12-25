import java.nio.file.Files;
import java.nio.file.Path;

/**
 * HyperWrite (Hyped 2.0.1, SampleHyperCardStacks3) in the browser player (Nov 11 2026). Its menus are fields: choosing an
 * item runs "select peekGlobal()" (a handler's function that returns the selectedChunk saved at mouseDown), then
 * send "domenu copy text" to hypercard; its Style menu runs send "domenu Bold". The player stopped at
 * "select supports only buttons, fields, shapes and text", knew no "Copy Text" item and did nothing for doMenu "Bold".
 */
public class HyperWritePlayerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String run(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put empty into gOut");
		CorePlayerTest.msg(sim, "put " + expr + " into gOut");
		return CorePlayerTest.global("gOut");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzhyperwrite");
		Path stack = dir.resolve("HyperWrite.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString(), "en");
		TTalk.lockErrorDialogs = true;
		OCard card = HZ.stack().curCard;
		HZ.stack().setScript("function peekGlobal\nglobal gSaved\nreturn gSaved\nend peekGlobal\n"
			+ "on errorDialog e\nglobal gErr\nput e into gErr\nend errorDialog\n"
			+ "on idle\nglobal gIdle\nadd 1 to gIdle\nend idle\n"
			+ "on controlKey n\nglobal gCtl\nput n & \" \" after gCtl\nend controlKey");
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");
		OField log = null;
		for (OField f : card.fldList) if ("Log".equals(f.name)) log = f;
		check(log != null, "the Probe card has its Log field");
		CorePlayerTest.msg(sim, "set lockText of cd fld \"Log\" to false");
		CorePlayerTest.msg(sim, "put \"The quick brown fox\" & return & \"jumps over the dog\" & return & \"end\" into cd fld \"Log\"");

		// select <function call>: the chunk it returns
		CorePlayerTest.msg(sim, "put \"char 5 to 25 of cd fld \" & quote & \"Log\" & quote into gSaved");
		CorePlayerTest.msg(sim, "select peekGlobal()");
		check(CorePlayerTest.global("gErr").isEmpty(), "select peekGlobal(): " + CorePlayerTest.global("gErr"));
		String sel = run(sim, "the selectedText");
		check(sel.equals("quick brown fox\njumps"), "the selection after select peekGlobal(): [" + sel + "]");

		// doMenu "Bold" on the selection: bold; again: plain; the selection stays
		CorePlayerTest.msg(sim, "doMenu \"Bold\"");
		check(run(sim, "the textStyle of char 5 to 25 of cd fld \"Log\"").equals("bold"), "doMenu Bold: " + run(sim, "the textStyle of char 5 to 25 of cd fld \"Log\""));
		check(run(sim, "the textStyle of char 1 to 4 of cd fld \"Log\"").equals("plain"), "doMenu Bold leaves the rest");
		check(run(sim, "the selectedChunk").startsWith("char 5 to 25 of "), "the selection after doMenu Bold: " + run(sim, "the selectedChunk"));
		CorePlayerTest.msg(sim, "doMenu \"Italic\"");
		check(run(sim, "the textStyle of char 5 to 25 of cd fld \"Log\"").equals("bold,italic"), "Italic is added: " + run(sim, "the textStyle of char 5 to 25 of cd fld \"Log\""));
		CorePlayerTest.msg(sim, "send \"domenu Bold\" to hypercard");
		check(run(sim, "the textStyle of char 5 to 25 of cd fld \"Log\"").equals("italic"), "Bold again comes off: " + run(sim, "the textStyle of char 5 to 25 of cd fld \"Log\""));
		CorePlayerTest.msg(sim, "doMenu \"Plain\"");
		check(run(sim, "the textStyle of char 5 to 25 of cd fld \"Log\"").equals("plain"), "Plain");

		// domenu "copy text" / "paste text" (HyperCard's Edit menu items while text is selected)
		CorePlayerTest.msg(sim, "select peekGlobal()");
		CorePlayerTest.msg(sim, "send \"domenu copy text\" to hypercard");
		CorePlayerTest.msg(sim, "select after char 3 of line 3 of cd fld \"Log\"");
		CorePlayerTest.msg(sim, "send \"domenu paste text\" to hypercard");
		String text = run(sim, "line 3 to 4 of cd fld \"Log\"");
		check(text.equals("endquick brown fox\njumps"), "copy text, paste text: [" + text + "]");
		// the page's clipboard: what is copied here goes to it, and its own comes just before a Command-V
		check(sim.posts.contains("copy: " + run(sim, "the clipboard")) && !run(sim, "the clipboard").isEmpty(), "copied to the page's clipboard: " + run(sim, "the clipboard"));
		sim.typed = "mail\r\ntext";
		sim.events.add(new int[]{PlayerHost.CLIPBOARD, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(5);
		check(run(sim, "the clipboard").equals("mail\ntext"), "the page's clipboard: " + run(sim, "the clipboard"));
		CorePlayerTest.msg(sim, "select line 3 to 4 of cd fld \"Log\"");
		CorePlayerTest.msg(sim, "send \"domenu paste text\" to hypercard");
		check(run(sim, "line 3 to 4 of cd fld \"Log\"").equals("mail\ntext"), "pasted from outside: [" + run(sim, "line 3 to 4 of cd fld \"Log\"") + "]");
		CorePlayerTest.msg(sim, "put \"from a script\" into the clipboard");
		check(sim.posts.contains("copy: from a script"), "a script's put into the clipboard");

		// a pop-up button (its Size and Font pop-ups): the press sends mouseDown and the page shows its menu; the release alone
		// sends nothing (it sent mouseUp with no line chosen: "textSize requires an integer"); the line chosen sets the
		// selectedLine, then mouseUp
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton pop = card.btnList.get(card.btnList.size() - 1);
		CorePlayerTest.msg(sim, "set the style of last cd btn to popup");
		CorePlayerTest.msg(sim, "set the rect of last cd btn to 300,40,360,60");
		CorePlayerTest.msg(sim, "put \"9\" & return & \"10\" & return & \"12\" & return & \"14\" into last cd btn");
		CorePlayerTest.msg(sim, "set the script of last cd btn to \"on mouseDown\" & return & \"global gDown\" & return & \"add 1 to gDown\" & return & \"end mouseDown\" & return & \"on mouseUp\" & return & \"global gUp\" & return & \"put value(the selectedLine of me) into gUp\" & return & \"end mouseUp\"");
		pop.setSelectedLine(2);
		check(pop.style == 8 && pop.getText().startsWith("9\n10"), "the pop-up button: style " + pop.style + " [" + pop.getText() + "]");
		sim.posts.clear();
		sim.mouseX = 320; sim.mouseY = 50; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, 320, 50, 0, 0, 0, 1});
		sim.turns(5);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, 320, 50, 0, 0, 0, 1});
		sim.turns(10);
		String menu = null;
		for (String m : sim.posts) if (m.startsWith("popup: ")) menu = m.substring(7);
		check(menu != null && menu.equals("300,40,360,60\n2\n\t12\t0\n9\n10\n12\n14") || menu != null && menu.startsWith("300,40,360,60\n2\n") && menu.endsWith("\n9\n10\n12\n14"),
			"the menu posted: [" + menu + "]");
		check(CorePlayerTest.global("gDown").equals("1"), "mouseDown: " + CorePlayerTest.global("gDown"));
		check(CorePlayerTest.global("gUp").isEmpty(), "no mouseUp before a line is chosen: " + CorePlayerTest.global("gUp"));
		// no idle while the menu is open (HyperWrite's idle handler empties the selection its mouseDown kept)
		String idles = CorePlayerTest.global("gIdle");
		for (int i = 0; i < 6; i++) { Thread.sleep(60); sim.turns(2); }
		check(CorePlayerTest.global("gIdle").equals(idles), "idle while the menu is open: " + idles + " -> " + CorePlayerTest.global("gIdle"));
		sim.typed = "3";
		sim.events.add(new int[]{PlayerHost.POPUP, 0, 0, 0, 0, 0, 1});
		sim.turns(10);
		check(CorePlayerTest.global("gUp").equals("12"), "mouseUp with line 3 chosen: [" + CorePlayerTest.global("gUp") + "]");
		check(pop.getSelectedLine() == 3, "the selectedLine: " + pop.getSelectedLine());
		for (int i = 0; i < 6; i++) { Thread.sleep(60); sim.turns(2); }
		check(!CorePlayerTest.global("gIdle").equals(idles), "idle again after the menu: " + CorePlayerTest.global("gIdle"));
		// closed without a line: no mouseUp
		CorePlayerTest.msg(sim, "put empty into gUp");
		sim.events.add(new int[]{PlayerHost.DOWN, 320, 50, 0, 0, 0, 1});
		sim.events.add(new int[]{PlayerHost.UP, 320, 50, 0, 0, 0, 1});
		sim.turns(5);
		sim.typed = "0";
		sim.events.add(new int[]{PlayerHost.POPUP, 0, 0, 0, 0, 0, 1});
		sim.turns(10);
		check(CorePlayerTest.global("gUp").isEmpty() && pop.getSelectedLine() == 3, "closed without a line: " + CorePlayerTest.global("gUp") + " " + pop.getSelectedLine());

		// sort the selection (its Sort Ascending / Descending): the selected lines sorted in place; put into the selection
		CorePlayerTest.msg(sim, "put \"pear\" & return & \"apple\" & return & \"fig\" & return & \"end\" into cd fld \"Log\"");
		CorePlayerTest.msg(sim, "select line 1 to 3 of cd fld \"Log\"");
		CorePlayerTest.msg(sim, "sort the selection");
		check(run(sim, "cd fld \"Log\"").equals("apple\nfig\npear\nend"), "sort the selection: [" + run(sim, "cd fld \"Log\"") + "]");
		CorePlayerTest.msg(sim, "select line 1 to 3 of cd fld \"Log\"");
		CorePlayerTest.msg(sim, "sort lines of the selection descending");
		check(run(sim, "cd fld \"Log\"").equals("pear\nfig\napple\nend"), "sort lines of the selection descending: [" + run(sim, "cd fld \"Log\"") + "]");
		CorePlayerTest.msg(sim, "put empty into gErr");
		CorePlayerTest.msg(sim, "select word 1 of line 2 of cd fld \"Log\"");
		CorePlayerTest.msg(sim, "put \"kiwi\" into the selection");
		check(CorePlayerTest.global("gErr").isEmpty() && run(sim, "line 2 of cd fld \"Log\"").equals("kiwi"), "put into the selection: " + CorePlayerTest.global("gErr") + " [" + run(sim, "cd fld \"Log\"") + "]");

		// Control and a key on a Mac: controlKey with the control code (HyperWrite: Control-B is item 2 of its list, Bold);
		// off the Mac (extra 8) Control is Command
		sim.events.add(new int[]{PlayerHost.KEY_DOWN, 0, 0, PlayerHost.CONTROL, 66, 'b', 0});
		sim.events.add(new int[]{PlayerHost.KEY_DOWN, 0, 0, PlayerHost.CONTROL | PlayerHost.SHIFT, 90, 'Z', 0});
		sim.events.add(new int[]{PlayerHost.KEY_DOWN, 0, 0, PlayerHost.CONTROL, 56, '8', 0});
		sim.turns(10);
		check(CorePlayerTest.global("gCtl").equals("2 26 56 "), "controlKey numbers: [" + CorePlayerTest.global("gCtl") + "]");
		System.out.println("HyperWritePlayerTest OK");
		System.exit(0);
	}
}
