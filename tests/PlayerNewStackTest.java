import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** create stack (with background), New Stack… and Open Stack… in the web player: a stack made there opens, is kept by the page
 *  and opens again; the debugger's windows a script shows and fills, selectedButton of family without "the", the picture of the
 *  previous card. Run by test.sh. */
public class PlayerNewStackTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
	static PlayerSim sim;
	static void run(String line) { CorePlayerTest.msg(sim, line); }
	static String value(String expr) { run("global gOut"); run("put empty into gOut"); run("put " + expr + " into gOut"); return CorePlayerTest.global("gOut"); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hznewstack").toRealPath();
		Path stack = dir.resolve("Maker.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		sim = PlayerSim.open(stack.toString(), "en");
		TTalk.lockErrorDialogs = true;
		OCard card = HZ.stack().curCard;
		HZ.stack().setScript("on errorDialog e\nglobal gErr\nput e into gErr\nend errorDialog\non newStack\nglobal gNew\nput the short name of this stack after gNew\npass newStack\nend newStack");
		card.setScript(""); if (card.bg != null) card.bg.setScript("on bgWord\nglobal gBg\nput \"from the bg\" into gBg\nend bgWord");
		File folder = PlayerUiHost.documentsFolder();
		String width = value("the width of this card"), count = value("the number of bg flds && the number of bg btns");

		// windows the player has none of, a button named by its family, the previous card's picture
		check(value("the visible of window \"Message Watcher\"").equals("false"), "Message Watcher: " + CorePlayerTest.global("gErr"));
		run("show window \"variable watcher\"");
		check(value("the visible of the variable watcher").equals("true"), "Variable Watcher shown");
		run("hide variable watcher");
		check(value("the visible of window \"Variable Watcher\"").equals("false"), "Variable Watcher hidden");
		run("set the nextLine of window \"Message Watcher\" to \"one\" & return"); run("set the nextLine of window \"Message Watcher\" to \"two\"");
		check(value("line 2 of the text of window \"Message Watcher\"").equals("two"), "nextLine: " + CorePlayerTest.global("gOut"));
		run("create card button \"Pick\""); run("set the family of cd btn \"Pick\" to 3"); run("set the hilite of cd btn \"Pick\" to true");
		run("set the script of cd btn \"Pick\" to \"on mouseUp\" & return & \"global gPick\" & return & \"put the short name of me into gPick\" & return & \"end mouseUp\"");
		run("send mouseUp to selectedButton of cd family 3");
		check(CorePlayerTest.global("gPick").equals("Pick"), "selectedButton of cd family 3: " + CorePlayerTest.global("gErr"));
		run("hide picture of prev card");
		check(value("the showPict of prev card").equals("false"), "hide picture of prev card: " + CorePlayerTest.global("gErr"));
		run("show picture of previous card");
		check(value("the showPict of prev card").equals("true"), "show picture of previous card: " + CorePlayerTest.global("gErr"));
		check(CorePlayerTest.global("gErr").isEmpty(), "errors: " + CorePlayerTest.global("gErr"));

		// create stack with this background: opens, with the background's parts, script; kept by the page
		run("create stack \"Made\" with this background");
		check(value("the short name of this stack && the number of cds").equals("Made 1"), "create stack: " + CorePlayerTest.global("gOut") + " " + CorePlayerTest.global("gErr"));
		check(value("the width of this card").equals(width), "its size");
		check(value("the number of bg flds && the number of bg btns").equals(count), "the background's parts: " + CorePlayerTest.global("gOut") + " not " + count);
		run("bgWord");
		check(CorePlayerTest.global("gBg").equals("from the bg"), "the background's script");
		File made = new File(folder, "Made.hzb");
		check(made.isFile() && sim.keptDocs.containsKey(made.getAbsolutePath().replace('\\', '/')), "kept: " + sim.keptDocs.keySet());
		// one that is there already
		run("create stack \"Maker\""); // (the result of a message box line is not the next one's: asked in one)
		check(value("the short name of this stack").equals("Made"), "not made over another: " + CorePlayerTest.global("gOut"));
		// changed, left and opened again: as it was left
		run("create card field \"Note\""); run("put \"kept\" into cd fld \"Note\"");
		run("go stack \"Maker\""); check(value("the short name of this stack").equals("Maker"), "back");
		run("go stack \"Made\""); check(value("cd fld \"Note\"").equals("kept"), "its changes: " + CorePlayerTest.global("gOut"));

		// New Stack…: its name (one there already is asked again), then it opens; Cancel makes none
		sim.dialogReplies.add(2); sim.dialogTexts.add("Made");
		sim.dialogReplies.add(1); sim.dialogTexts.add("");
		sim.dialogReplies.add(2); sim.dialogTexts.add("Second");
		run("doMenu \"New Stack…\"");
		check(value("the short name of this stack").equals("Second") && new File(folder, "Second.hzb").isFile(), "New Stack…: " + CorePlayerTest.global("gOut") + " " + sim.dialogs);
		sim.dialogReplies.add(1); sim.dialogTexts.add("Third");
		run("doMenu \"New Stack...\"");
		check(!new File(folder, "Third.hzb").exists(), "New Stack… cancelled");
		// Open Stack…: the stacks there
		sim.dialogReplies.add(2); sim.dialogTexts.add("Maker.hzb");
		run("doMenu \"Open Stack…\"");
		String list = sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1);
		check(list != null && list.contains("Made.hzb") && list.contains("Maker.hzb") && list.contains("Second.hzb"), "Open Stack…'s list: " + list);
		check(value("the short name of this stack").equals("Maker"), "Open Stack…: " + CorePlayerTest.global("gOut"));
		System.out.println("PlayerNewStackTest passed");
		Runtime.getRuntime().halt(0);
	}
}
