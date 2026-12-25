import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Window Tools 1.6.1 (SampleHyperCardStacks3) in the browser player (PlayerSim): its menu tells items of the same name apart
 * by trailing spaces (a window "X  ", an easy access stack "X   ") and each gets its own menuMsg - choosing the second ran
 * the first's; the stacks and the windows list a stack left with go … in a new window (its "Open stacks" stayed empty);
 * doMenu "Close Stack" brings that one back; hide card window hides the card (the visible of card window stayed true);
 * Home in use, its script set (the installer), keeps it when Home is opened again (go home read the stack as it was when
 * the page started); a stack changed by a handler that goes on to another stack keeps the change.
 */
public class CorePlayerWindowToolsTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String eval(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "probe " + TTalk.quoteLiteral(expr));
		return CorePlayerTest.global("gResult");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerwt");
		Path main = dir.resolve("Main.hzb"), home = dir.resolve("Home.hzb"), other = dir.resolve("Other.hzb");
		for (Path p : new Path[] {main, home, other}) NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), p);
		PlayerSim sim = PlayerSim.open(main.toString());
		TTalk.lockErrorDialogs = false;
		OStack st = HZ.stack();
		String probe = "on probe e\nglobal gResult\nput value(e) into gResult\nend probe\n";
		st.setScript(probe
			+ "on mk\ncreate menu \"WT\"\nput \"Main  \" after menu \"WT\"\nset menuMsg of last menuItem of menu \"WT\" to \"pick 1\"\n"
			+ "put \"Main   \" after menu \"WT\"\nset menuMsg of last menuItem of menu \"WT\" to \"pick 2\"\nend mk\n"
			+ "on pick n\nglobal gPick\nput n into gPick\nend pick\n"
			+ "on changeAndGo\nset the name of cd 1 to \"Changed\"\ngo stack \"Other\"\nend changeAndGo\n");
		st.curCard.setScript("");
		int before = sim.dialogs.size();

		// two items of one name but their trailing spaces: each its own menuMsg, chosen from the page or by doMenu
		CorePlayerTest.msg(sim, "mk");
		CorePlayerToolMenuTest.menu(sim, "WT", "Main   ");
		check(CorePlayerTest.global("gPick").equals("2"), "the item with three spaces: " + CorePlayerTest.global("gPick"));
		CorePlayerToolMenuTest.menu(sim, "WT", "Main  ");
		check(CorePlayerTest.global("gPick").equals("1"), "the item with two: " + CorePlayerTest.global("gPick"));
		CorePlayerTest.msg(sim, "doMenu \"Main   \", \"WT\"");
		check(CorePlayerTest.global("gPick").equals("2"), "doMenu the item with three spaces: " + CorePlayerTest.global("gPick"));
		CorePlayerTest.msg(sim, "doMenu \"Main\", \"WT\"");
		check(CorePlayerTest.global("gPick").equals("1"), "a name without the spaces is the first such item still: " + CorePlayerTest.global("gPick"));
		CorePlayerTest.msg(sim, "delete menu \"WT\"");

		// hide card window: the page hides the card, the visible of card window follows
		CorePlayerTest.msg(sim, "hide card window");
		check(eval(sim, "the visible of card window").equals("false") && sim.posts.contains("cardWindowVisible: false"), "hide card window");
		CorePlayerTest.msg(sim, "show window \"Main\"");
		check(eval(sim, "the visible of card window").equals("true") && sim.posts.contains("cardWindowVisible: true"), "show window by the stack's name");

		// a stack left in a window of its own: the stacks and the windows list it, Close Stack brings it back
		CorePlayerTest.msg(sim, "go stack \"Other\" in a new window");
		check("Other".equals(HZ.stack().name), "Other in the card window: " + HZ.stack().name);
		HZ.stack().setScript(probe);
		String stacks = eval(sim, "the stacks"), windows = eval(sim, "the windows");
		check(stacks.split("\n").length == 2 && stacks.split("\n")[0].endsWith(":Other") && stacks.split("\n")[1].endsWith(":Main") && stacks.endsWith("\n"),
			"the stacks: this one, then the one behind: " + stacks.replace("\n", "|"));
		check(windows.contains("\nOther\nMain\n"), "the windows: the card window's, then the stack behind: " + windows.replace("\n", "|"));
		check(eval(sim, "the visible of window \"Main\"").equals("true"), "the stack behind is on show");
		CorePlayerTest.msg(sim, "doMenu \"Close stack\"");
		check("Main".equals(HZ.stack().name), "Close Stack: the stack behind comes back: " + HZ.stack().name);
		check(eval(sim, "the stacks").split("\n").length == 1, "and the stacks lists it alone: " + CorePlayerTest.global("gResult").replace("\n", "|"));
		CorePlayerTest.msg(sim, "doMenu \"Close Stack\"");
		check("Main".equals(HZ.stack().name) && HZ.stack().curCard != null, "Close Stack with no other stack: it stays");

		// Home in use, its script set by a script of this stack: kept when Home opens again
		CorePlayerTest.msg(sim, "set the script of stack \"Home\" to \"on wtHello\" & return & \"end wtHello\"");
		CorePlayerTest.msg(sim, "go home");
		check("Home".equalsIgnoreCase(HZ.stack().name) && String.join("\n", HZ.stack().scriptList).startsWith("on wtHello"), "Home's new script: " + String.join("\n", HZ.stack().scriptList).split("\n")[0]);
		HZ.stack().setScript(String.join("\n", HZ.stack().scriptList) + "\n" + probe);
		CorePlayerTest.msg(sim, "go stack \"Main\"");
		check("Main".equals(HZ.stack().name), "back in Main");

		// changed and left in one handler: the change is kept
		CorePlayerTest.msg(sim, "changeAndGo");
		check("Other".equals(HZ.stack().name), "went on to Other: " + HZ.stack().name);
		CorePlayerTest.msg(sim, "go stack \"Main\"");
		check("Changed".equals(HZ.stack().curCard.name) || "Changed".equals(OCard.getOCard(HZ.stack(), HZ.stack().cardIdList.get(0), true).name),
			"the change made before the go is kept: " + HZ.stack().curCard.name);
		check(sim.dialogs.size() == before, "no error: " + sim.dialogs.subList(before, sim.dialogs.size()));
		System.out.println("CorePlayerWindowToolsTest OK");
		System.exit(0);
	}
}
