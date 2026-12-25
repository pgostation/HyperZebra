import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 家計簿 (SampleHyperCardStacks22MyStack) in the browser player, against HyperCard J-2.3 measured in the 68K VM (Nov 11 2026):
 * its + / - buttons step the date a day with "convert it to dateItems / add 1 to item 3 of it / convert it to date" and
 * "wait 5" in mouseStillDown; its Enter button scrolls the columns "to 32000"; its entry fields are autoTab shadow fields.
 * Runs in the player's loop (PlayerSim) in Japanese, on the Probe stack's fields made to look like the stack's.
 */
public class KakeiboPlayerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** an expression's value, through the message box (its variables are globals) */
	static String run(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put empty into gOut");
		CorePlayerTest.msg(sim, "put " + expr + " into gOut");
		return CorePlayerTest.global("gOut");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzkakeibo");
		Path stack = dir.resolve("Kakeibo.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString(), "ja");
		TTalk.lockErrorDialogs = true;
		OCard card = HZ.stack().curCard;
		HZ.stack().setScript("");
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");

		// the Japanese short date has no leading zeros on the month and the day; the abbreviated date cuts the weekday to two
		// kanji; a day the month does not have is no date; empty converts as 0 seconds (all HyperCard J-2.3)
		check(run(sim, "the date").matches("\\d\\d\\.[1-9]\\d?\\.[1-9]\\d?"), "the date is yy.m.d: " + run(sim, "the date"));
		String step = "function kStep d, n\nget d\nconvert it to dateItems\nadd n to item 3 of it\nconvert it to date\nreturn it & \"|\" & the result\nend kStep";
		HZ.stack().setScript(step);
		check(run(sim, "kStep(\"26.11.30\", 1)").equals("26.12.1|"), "26.11.30 + 1 day: " + run(sim, "kStep(\"26.11.30\", 1)"));
		check(run(sim, "kStep(\"26.12.31\", 1)").equals("27.1.1|"), "over the year end: " + run(sim, "kStep(\"26.12.31\", 1)"));
		check(run(sim, "kStep(\"28.3.1\", -1)").equals("28.2.29|"), "a leap day back: " + run(sim, "kStep(\"28.3.1\", -1)"));
		check(run(sim, "kStep(\"26.11.31\", 1)").equals("26.11.31,,1|Invalid date"), "no 31 November: " + run(sim, "kStep(\"26.11.31\", 1)"));
		check(run(sim, "kStep(empty, 1)").equals("04.1.2|"), "empty is 0 seconds: " + run(sim, "kStep(empty, 1)"));
		CorePlayerTest.msg(sim, "put \"2026,11,31,0,0,0,1\" into gOut");
		CorePlayerTest.msg(sim, "convert gOut to abbr date");
		check(CorePlayerTest.global("gOut").equals("2026年 12月 1日 火曜"), "abbr date: " + CorePlayerTest.global("gOut"));

		// held, a button with "on mouseStillDown … wait 5" steps once at the press and then every 5 ticks (HyperCard J-2.3:
		// 0.7 s +9, 1.2 s +15); wait N ticks ends at a tick boundary of the ticks
		OButton plus = null;
		for (OButton b : card.btnList) if ("Check".equals(b.name)) plus = b;
		check(plus != null, "the Probe card has its Check button");
		plus.setScript("on mouseStillDown\nglobal gSteps\nadd 1 to gSteps\nwait 5\nend mouseStillDown");
		for (int[] hold : new int[][] {{700, 9}, {1200, 15}}) {
			CorePlayerTest.msg(sim, "put 0 into gSteps");
			int x = plus.left + plus.width / 2, y = plus.top + plus.height / 2;
			sim.mouseX = x; sim.mouseY = y; sim.down = true;
			sim.events.add(new int[]{PlayerHost.DOWN, x, y, 0, 0, 0, 1});
			long t0 = sim.now;
			while (sim.now - t0 < hold[0] * 1_000_000L) sim.turns(1);
			sim.down = false;
			sim.events.add(new int[]{PlayerHost.UP, x, y, 0, 0, 0, 1});
			sim.turns(20);
			int steps = Integer.parseInt(CorePlayerTest.global("gSteps"));
			check(Math.abs(steps - hold[1]) <= 1, "mouseStillDown held " + hold[0] + " ms: " + steps + " steps, HyperCard " + hold[1]);
		}
		plus.setScript("");

		// set scroll of a scrolling field "to 32000": no further than its text (HyperCard gives 527 for 家計簿's columns); the
		// last line shows at the bottom instead of a blank column
		CorePlayerTest.msg(sim, "set style of cd fld \"Log\" to scrolling");
		CorePlayerTest.msg(sim, "put empty into gOut");
		for (int i = 1; i <= 60; i++) CorePlayerTest.msg(sim, "put " + i + " & return after gOut");
		CorePlayerTest.msg(sim, "put gOut into cd fld \"Log\"");
		CorePlayerTest.msg(sim, "set scroll of cd fld \"Log\" to 32000");
		int scroll = Integer.parseInt(run(sim, "the scroll of cd fld \"Log\""));
		OField log = null;
		for (OField f : card.fldList) if ("Log".equals(f.name)) log = f;
		int max = CardRenderer.maxScroll(sim.loop.gfx(), log, HZ.stack());
		check(scroll == max && max > 0 && max < 32000, "the scroll stops at the text's end: " + scroll + ", the largest " + max);
		CorePlayerTest.msg(sim, "set scroll of cd fld \"Log\" to -10");
		check(run(sim, "the scroll of cd fld \"Log\"").equals("0"), "and not above its top");

		// Return in an autoTab field: a return in a line that is not the last it shows, the next field only from the last
		// (HyperCard J-2.3: 家計簿's amount field, 21 high with lines of 16, took "450" & return and kept the insertion point)
		OField amount = null;
		for (OField f : card.fldList) if ("Scratch".equals(f.name)) amount = f;
		check(amount != null, "the Probe card has its Scratch field");
		for (String set : new String[] {"style of cd fld \"Scratch\" to shadow", "autoTab of cd fld \"Scratch\" to true",
				"lockText of cd fld \"Scratch\" to false", "fixedLineHeight of cd fld \"Scratch\" to true",
				"textHeight of cd fld \"Scratch\" to 16", "rect of cd fld \"Scratch\" to 281,314,356,335"})
			CorePlayerTest.msg(sim, "set " + set);
		CorePlayerTest.msg(sim, "put empty into cd fld \"Scratch\"");
		CorePlayerTest.msg(sim, "hide cd fld \"Hint\""); // (over the place on the Probe card)
		int ax = amount.left + 20, ay = amount.top + amount.height / 2;
		sim.turns(30);
		Object at = HeadlessPointer.partAt(ax, ay, new boolean[1]);
		sim.click(ax, ay);
		check(TTalk.openField == amount, "the click opened the field: rect " + amount.left + "," + amount.top + "," + amount.width + "," + amount.height +
			" locked " + amount.enabled + " part is it " + (at == amount) + " " + (at instanceof OField ? ((OField) at).name : at) + " idle " + TTalk.idle + " open " + TTalk.openField);
		for (char c : "450".toCharArray()) sim.key(0, c);
		sim.key(13, 0);
		check("450\n".equals(amount.getText()) && TTalk.openField == amount, "Return on the first line puts a return: [" + amount.getText() + "] open " + TTalk.openField);
		sim.key(13, 0);
		check("450\n".equals(amount.getText()) && TTalk.openField != amount, "Return on the last line it shows goes to the next field: [" + amount.getText() + "]");
		System.out.println("KakeiboPlayerTest OK");
		System.exit(0);
	}
}
