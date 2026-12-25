import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A stack that can't be modified (cantModify) in the browser player's core (PlayerSim as the page): no New Card, Delete Card,
 * Cut Card, Paste Card or New Background, as HyperCard 2.4 and J-2.3 in the 68K VM (Dec 12 2026, userModify true or false).
 * A script's doMenu stops with "Can't modify this stack.", New Background does nothing and the handler goes on, Copy Card
 * and changes to a card's parts are allowed; the page's menus have the items off and ⌘N adds no card; unlocked, New Card
 * works again. (A page Export for Web made of a locked game let ⌘N add a card, where the game's idle handler then failed on
 * every tick.)
 */
public class LockedStackPlayerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static PlayerSim sim;

	/** The lines run in a handler of the card on show: "error: <message>" when it stopped with an error, else the global gOut */
	static String run(String lines) {
		OCard card = HZ.stack().curCard;
		card.setScript("on doCase\n  global gOut\n" + lines + "\nend doCase");
		card.lastErrorMessage = null;
		sim.dialogs.clear();
		TTalk.stop = false;
		CorePlayerTest.msg(sim, "put empty into gOut");
		CorePlayerTest.msg(sim, "send \"doCase\" to this card");
		TTalk.stop = false;
		return card.lastErrorMessage != null ? "error: " + card.lastErrorMessage : ScriptTasksTest.global("gOut");
	}

	static void commandN() { sim.mods = PlayerHost.COMMAND; sim.key('N', 'n'); sim.mods = 0; sim.turns(10); }

	/** the item's line of the page's menus ("I<tab>New Card<tab>1/0…"), whether it can be chosen */
	static boolean menuOn(String item) {
		for (String line : PlayerLoop.menuText().split("\n")) {
			String[] f = line.split("\t", -1);
			if (f.length > 2 && f[0].equals("I") && f[1].equals(item)) return f[2].equals("1");
		}
		throw new AssertionError("no menu item " + item + " in\n" + PlayerLoop.menuText());
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzlockedplayer");
		Path folder = dir.resolve("Locked.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		TTalk.errorDialogForTest = () -> 0;
		sim = PlayerSim.open(folder.toString());
		OStack st = HZ.stack();
		st.setScript("");
		if (st.curCard.bg != null) st.curCard.bg.setScript("");
		String cards = run("  put the number of cards into gOut");
		String bgs = run("  put the number of bkgnds into gOut");
		int startId = st.curCard.id;
		check(menuOn("New Card") && menuOn("Delete Card") && menuOn("New Background"), "unlocked: the card commands are on");

		check(run("  set the cantModify of this stack to true\n  put the cantModify of this stack into gOut").equals("true"), "locked");
		for (String item : new String[] {"New Card", "Delete Card", "Cut Card", "Paste Card"}) {
			String got = run("  doMenu \"" + item + "\"\n  put \"went on\" into gOut");
			check(got.equals("error: Can't modify this stack."), "locked: doMenu \"" + item + "\" stops with HyperCard's error: " + got);
		}
		String got = run("  set the userModify to true\n  doMenu \"New Card\"\n  put \"went on\" into gOut");
		check(got.equals("error: Can't modify this stack."), "locked: also with the userModify true: " + got);
		check(run("  put the number of cards into gOut").equals(cards), "locked: no card was added or removed");
		got = run("  doMenu \"New Background\"\n  put \"went on|\" & the number of bkgnds & \"|\" & the number of cards into gOut");
		check(got.equals("went on|" + bgs + "|" + cards), "locked: New Background does nothing and the handler goes on: " + got);
		check(run("  doMenu \"Copy Card\"\n  put \"went on\" into gOut").equals("went on"), "locked: Copy Card is allowed");
		check(run("  put \"part changed\" into cd fld 1\n  put cd fld 1 into gOut").equals("part changed"), "locked: a part can still change");

		// the page: the items are off, ⌘N adds nothing and shows no error
		check(!menuOn("New Card") && !menuOn("Delete Card") && !menuOn("New Background"), "locked: the page's card commands are off");
		check(menuOn("Copy Card"), "locked: Copy Card stays on");
		commandN();
		check(run("  put the number of cards into gOut").equals(cards) && HZ.stack().curCard.id == startId, "locked: ⌘N adds no card");
		check(sim.dialogs.isEmpty(), "locked: ⌘N shows no error: " + sim.dialogs);

		// unlocked: New Card again
		run("  set the userModify to false\n  set the cantModify of this stack to false");
		check(menuOn("New Card") && menuOn("Delete Card") && menuOn("New Background"), "unlocked again: the card commands are on");
		commandN();
		String more = Integer.toString(Integer.parseInt(cards) + 1);
		check(run("  put the number of cards into gOut").equals(more), "unlocked: ⌘N adds a card");
		run("  doMenu \"Delete Card\"");
		check(run("  put the number of cards into gOut").equals(cards), "unlocked: Delete Card takes it away");

		System.out.println("LockedStackPlayerTest passed.");
		System.exit(0);
	}
}
