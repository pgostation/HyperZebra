import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Year Calendar 2.1 (SampleHyperCardStacks3) in the browser player (Nov 11 2026). Clicking a day runs
 * "select word (number of words in char 1 to (word 2 of the clickChunk) of bg field f) of bg field f" on its locked
 * calendar field and puts "the selection" into item 3 of the date: the player has no Swing text area, so getSelectedText
 * read the stale selectedStart/End and the answer was "2024,2,,0,0,0,0". Its Home button runs "go home", and the export has
 * no Home (the stack calls none of Home's handlers): the player closed the stack - a blank card and a dead message box.
 */
public class YearCalendarPlayerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String run(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put empty into gOut");
		CorePlayerTest.msg(sim, "put " + expr + " into gOut");
		return CorePlayerTest.global("gOut");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzyearcal");
		Path stack = dir.resolve("YearCal.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString(), "en");
		TTalk.lockErrorDialogs = true;
		OCard card = HZ.stack().curCard;
		HZ.stack().setScript("");
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");
		OField log = null;
		for (OField f : card.fldList) if ("Log".equals(f.name)) log = f;
		check(log != null, "the Probe card has its Log field");

		// select a word of a locked field by script: the selection and the selectedText are that word
		CorePlayerTest.msg(sim, "set lockText of cd fld \"Log\" to true");
		CorePlayerTest.msg(sim, "put \"15 16 17 18\" & return & \"22 23 24 25\" into cd fld \"Log\"");
		CorePlayerTest.msg(sim, "select word 6 of cd fld \"Log\"");
		String sel = run(sim, "the selection & \"|\" & the selectedText");
		check(sel.equals("23|23"), "the selection after select word 6 of a locked field: " + sel);
		CorePlayerTest.msg(sim, "select empty");

		// a click on a day: the stack's returnTheDay
		log.setScript("on mouseUp\nglobal gOut\n"
			+ "select word (number of words in char 1 to (word 2 of the clickChunk) of me) of me\n"
			+ "put the selection into gOut\nselect empty\nend mouseUp");
		CorePlayerTest.msg(sim, "put empty into gOut");
		int x = log.left + 6, y = log.top + 2 + log.lineHeight() / 2 + 1;
		sim.mouseX = x; sim.mouseY = y; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, x, y, 0, 0, 0, 1});
		sim.turns(3);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, x, y, 0, 0, 0, 1});
		sim.turns(20);
		check(CorePlayerTest.global("gOut").equals("15"), "the clicked day: [" + CorePlayerTest.global("gOut") + "]");
		log.setScript("");

		// go home with no Home stack: the player stays on the stack (it closed it)
		java.lang.reflect.Field home = HomeStack.class.getDeclaredField("folder");
		home.setAccessible(true);
		home.set(null, new File(dir.toFile(), "no home"));
		HZ.home = null;
		String name = HZ.stack().name;
		CorePlayerTest.msg(sim, "go home");
		check(HZ.stack() != null && name.equals(HZ.stack().name) && HZ.stack().curCard != null, "go home without Home keeps the stack: "
			+ (HZ.stack() == null ? "none" : HZ.stack().name + " " + HZ.stack().curCard));
		check(run(sim, "1+1").equals("2"), "the message box still runs after go home");
		System.out.println("YearCalendarPlayerTest OK");
		System.exit(0);
	}
}
