import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The typewriter (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4, stage 5) in the player's loop (PlayerSim): reveal field … at n
 * chars per second shows the characters one after another on the game clock (the shownChars, the revealing), waits after
 * punctuation (revealPause), revealDone when all show, from k, set the shownChars (a number; -1 ends a reveal and sends
 * revealDone), only the characters shown drawn and a reading once its base shows, a changed text ending it, another card
 * ending it, the player's "show text at once", wait until not the revealing, the errors; revealSpeed/Pause/Sound saved
 * only when set, the shownChars not saved.
 */
public class RevealTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	private static int shown(PlayerSim sim, String ref) { return Integer.parseInt(fn(sim, "the shownChars of " + ref)); }
	/** Whether anything but white is drawn in the box */
	private static boolean ink(PlayerSim sim, int x0, int y0, int x1, int y1) {
		sim.turns(3);
		for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if ((sim.image.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF) return true;
		return false;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-reveal");
		Path folder = dir.resolve("Reveal.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		OCard cd = stack.curCard;
		for (OField f : new java.util.ArrayList<>(cd.fldList)) f.setVisible(false);
		for (OButton b : new java.util.ArrayList<>(cd.btnList)) b.setVisible(false);
		if (cd.bg != null) {
			for (OField f : new java.util.ArrayList<>(cd.bg.fldList)) f.setVisible(false);
			for (OButton b : new java.util.ArrayList<>(cd.bg.btnList)) b.setVisible(false);
		}
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField f = cd.fldList.get(cd.fldList.size() - 1);
		String ref = "card field id " + f.id;
		msg(sim, "set the rect of " + ref + " to 20,20,400,200");
		msg(sim, "set the style of " + ref + " to transparent");
		msg(sim, "set the textSize of " + ref + " to 24");
		msg(sim, "set the lockText of " + ref + " to true");
		f.setScript("on revealDone\nglobal gDone\nadd 1 to gDone\nend revealDone");
		msg(sim, "global gDone\nput 0 into gDone");
		// revealDone that no handler takes ends quietly, as the other engine messages (walkEnd3D, cooldownEnd …)
		msg(sim, "send \"revealDone\" to this card");

		// ---- defaults
		check(fn(sim, "the revealSpeed of " + ref).equals("30") && fn(sim, "the revealPause of " + ref).equals(OField.REVEAL_PAUSE)
			&& fn(sim, "the revealSound of " + ref).isEmpty() && fn(sim, "the shownChars of " + ref).equals("-1") && fn(sim, "the revealing of " + ref).equals("false"), "defaults");

		// held before its new text goes in (a dialogue's next line): no picture between the two shows all of it
		msg(sim, "global gDone\nput 0 into gDone");
		Reveals.hold(f);
		f.setText("The next line");
		check(fn(sim, "the shownChars of " + ref).equals("0"), "nothing shown until its reveal: " + fn(sim, "the shownChars of " + ref));
		Reveals.reveal(f, 0, 0);
		sim.turns(300);
		check(fn(sim, "the shownChars of " + ref).equals("-1") && fn(sim, "gDone").equals("1"), "then all of it, told once: " + fn(sim, "the shownChars of " + ref) + " " + fn(sim, "gDone"));
		msg(sim, "global gDone\nput 0 into gDone");

		// ---- a reveal at 10 a second: none of the pause characters
		msg(sim, "put \"abcdefghij\" into " + ref);
		long t0 = sim.nanoTime();
		msg(sim, "reveal " + ref + " at 10 chars per second");
		// (each line run in the player takes its own time on the clock: the count is checked against the time gone by)
		int first = shown(sim, ref);
		long gone = sim.nanoTime() - t0;
		check(first >= 1 && first <= 2 + gone / 100_000_000L && fn(sim, "the revealing of " + ref).equals("true"), "it starts with the first character: " + first + " after " + gone / 1_000_000 + " ms");
		check(!ink(sim, 110, 20, 400, 60), "only the characters shown are drawn");
		run(sim, 300_000_000L);
		int half = shown(sim, ref);
		gone = sim.nanoTime() - t0;
		check(half > first && half <= 1 + gone / 100_000_000L && half >= gone / 100_000_000L - 3,  "one a tenth of a second: " + half + " after " + gone / 1_000_000 + " ms");
		run(sim, 800_000_000L);
		check(shown(sim, ref) == -1 && fn(sim, "the revealing of " + ref).equals("false"), "all shown: " + shown(sim, ref));
		run(sim, 50_000_000L);
		check(CorePlayerTest.global("gDone").equals("1"), "revealDone sent once: " + CorePlayerTest.global("gDone"));
		check(ink(sim, 110, 20, 400, 60), "all drawn");

		// ---- punctuation waits: 。 waits 0.3 s more
		msg(sim, "put \"あ。い\" into " + ref);
		msg(sim, "reveal " + ref + " at 100 chars per second");
		run(sim, 100_000_000L);
		check(shown(sim, ref) == 2, "after the 。 it waits: " + shown(sim, ref));
		run(sim, 350_000_000L);
		check(shown(sim, ref) == -1, "then goes on");
		msg(sim, "set the revealPause of " + ref + " to \"。=0\"");
		check(fn(sim, "the revealPause of " + ref).equals("。=0"), "revealPause set");
		msg(sim, "reveal " + ref + " at 100 chars per second");
		run(sim, 60_000_000L);
		check(shown(sim, ref) == -1, "no wait with 。=0");

		// ---- from k; the revealSpeed when no speed is given
		msg(sim, "set the revealSpeed of " + ref + " to 10");
		msg(sim, "put \"abcdefghijklmnopqrstuvwxyz\" into " + ref);
		msg(sim, "reveal " + ref + " from 6");
		int from = shown(sim, ref);
		check(from >= 7 && from <= 9, "from 6: " + from);
		run(sim, 200_000_000L);
		check(shown(sim, ref) > from, "at the revealSpeed (10): " + shown(sim, ref));
		// set the shownChars -1 ends it and sends revealDone
		msg(sim, "put 0 into gDone");
		msg(sim, "set the shownChars of " + ref + " to -1");
		run(sim, 50_000_000L);
		check(shown(sim, ref) == -1 && CorePlayerTest.global("gDone").equals("1"), "the shownChars -1: all, revealDone");
		msg(sim, "set the shownChars of " + ref + " to 3");
		check(shown(sim, ref) == 3 && fn(sim, "the revealing of " + ref).equals("false"), "a number of characters shown");
		check(!ink(sim, 100, 20, 400, 60), "3 shown: the rest not drawn");

		// ---- a changed text ends it (all shown, no revealDone)
		msg(sim, "put 0 into gDone");
		msg(sim, "reveal " + ref);
		msg(sim, "put \"other text\" into " + ref);
		run(sim, 1_500_000_000L);
		check(shown(sim, ref) == -1 && CorePlayerTest.global("gDone").equals("0"), "the text changed: all, no revealDone");

		// ---- the ruby's reading once its base shows
		msg(sim, "set the revealPause of " + ref + " to empty");
		msg(sim, "set the rubyText of " + ref + " to \"ab漢字《かんじ》cd\"");
		int top = 20;
		msg(sim, "set the shownChars of " + ref + " to 3");
		boolean readingEarly = ink(sim, 40, top, 140, top + 12);
		msg(sim, "set the shownChars of " + ref + " to 4");
		boolean readingLater = ink(sim, 40, top, 140, top + 12);
		check(!readingEarly && readingLater, "the reading shows once its whole base does: " + readingEarly + " " + readingLater);
		msg(sim, "set the shownChars of " + ref + " to -1");

		// ---- wait until not the revealing (the clock goes on while the handler waits)
		msg(sim, "put \"abcdef\" into " + ref);
		cd.setScript("on waitReveal\nglobal gWaited\nreveal card field id " + f.id + " at 20 chars per second\nwait until not the revealing of card field id " + f.id + "\nput the shownChars of card field id " + f.id + " into gWaited\nend waitReveal");
		msg(sim, "global gWaited\nput empty into gWaited");
		CorePlayerTest.msg(sim, "send \"waitReveal\" to this card");
		run(sim, 1_000_000_000L);
		check(CorePlayerTest.global("gWaited").equals("-1"), "wait until not the revealing: " + CorePlayerTest.global("gWaited"));

		// ---- another card ends it
		msg(sim, "reveal " + ref + " at 1 chars per second");
		CorePlayerTest.msg(sim, "go next card");
		CorePlayerTest.msg(sim, "go " + card);
		check(shown(sim, ref) == -1, "leaving the card shows it all");

		// ---- the player's "show text at once"
		Reveals.instant = true;
		msg(sim, "put 0 into gDone");
		msg(sim, "reveal " + ref + " at 1 chars per second");
		run(sim, 50_000_000L);
		check(shown(sim, ref) == -1 && CorePlayerTest.global("gDone").equals("1"), "show text at once: all at once, revealDone still sent");
		Reveals.instant = false;

		// ---- errors
		check(error(sim, "reveal " + ref + " at 0 chars per second").contains("above 0"), "a speed of 0");
		check(error(sim, "set the revealSpeed of " + ref + " to -1").contains("above 0"), "a revealSpeed below 0");
		check(error(sim, "set the revealPause of " + ref + " to \"x\"").contains("revealPause"), "a revealPause it cannot read");
		check(error(sim, "set the revealing of " + ref + " to true").toLowerCase().contains("set"), "the revealing is read only");
		check(error(sim, "reveal").contains("reveal"), "reveal with no field");

		// ---- saved: the settings when set, not the shownChars
		msg(sim, "set the revealSound of " + ref + " to \"Boing\"");
		msg(sim, "set the shownChars of " + ref + " to 2");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(xml.contains("<revealSpeed>10") && xml.contains("<revealSound>Boing</revealSound>") && xml.contains("<revealPause></revealPause>"), "the settings saved");
		check(!xml.contains("<shownChars"), "the shownChars not saved");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "the revealSpeed of " + ref).equals("10") && fn(again, "the revealSound of " + ref).equals("Boing")
			&& fn(again, "the revealPause of " + ref).isEmpty() && fn(again, "the shownChars of " + ref).equals("-1"), "read back");
		// ---- OpenXTalk (§6.4-6.5): reveal → hzReveal, the rest → hzRevealAll, the revealing → hzRevealing(), rubyText → base text
		OStack st2 = HZ.stack();
		OCard c2 = st2.cdCacheList.get(0);
		c2.setScript("on mouseUp\n  if the revealing of field \"Message\" then\n    set the shownChars of field \"Message\" to -1\n    exit mouseUp\n  end if\n"
			+ "  set the rubyText of field \"Message\" to line 2 of field \"Pages\"\n  reveal field \"Message\" at 24 chars per second -- go\n"
			+ "  reveal card field id 7 from 3\n  set the revealSpeed of field 1 to 10\nend mouseUp");
		int changed = SpriteExport.revealsToScripts(st2);
		String s2 = String.join("\n", c2.scriptList);
		check(changed >= 6, "the lines rewritten: " + changed + "\n" + s2);
		check(s2.contains("  if hzRevealing() then") && s2.contains("    hzRevealAll\n") && s2.contains("  set the text of field \"Message\" to hzBaseText(line 2 of field \"Pages\")")
			&& s2.contains("  hzReveal the long id of field \"Message\", 24, 0 -- go") && s2.contains("  hzReveal the long id of card field id 7, 0, 3")
			&& s2.contains("-- (ruby and the typewriter's settings are not carried to OpenXTalk) set the revealSpeed"), "rewritten: " + s2);
		check(s2.contains("on hzReveal pFld, pSpeed, pFrom") && s2.contains("function hzBaseText pText"), "the handlers added to the card script");
		System.out.println("RevealTest: OK");
		System.exit(0);
	}
}
