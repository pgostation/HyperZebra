import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The typewriter over a stack's own translation (Reveals.shownOver; StackLanguages, Languages/<tag>.po): a field whose line
 * is drawn translated comes out as its own text does - as far through the translation as the reveal is through the field's
 * own characters, all of it once the reveal is done. Before, a translated field showed all its text at once (the Kyoto RPG
 * sample's English talk lines).
 */
public class RevealTranslatedTest {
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
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	/** The rightmost column with ink in the box (-1: none) */
	private static int right(PlayerSim sim, int x0, int y0, int x1, int y1) {
		sim.turns(3);
		for (int x = x1 - 1; x >= x0; x--) for (int y = y0; y < y1; y++) if ((sim.image.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF) return x;
		return -1;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-reveal-translated");
		Path folder = dir.resolve("Reveal.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		String own = "あいうえおかきくけこ", english = "The quick brown fox jumps over the dog";
		Path langs = folder.resolve("Languages");
		Files.createDirectories(langs);
		Files.writeString(langs.resolve("en.po"), "msgid \"\"\nmsgstr \"\"\n\"Content-Type: text/plain; charset=UTF-8\\n\"\n\n"
			+ "msgid \"" + own + "\"\nmsgstr \"" + english + "\"\n");
		PlayerSim sim = PlayerSim.open(folder.toString(), "en");
		TTalk.lockErrorDialogs = true;
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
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
		msg(sim, "set the rect of " + ref + " to 10,20,500,80");
		msg(sim, "set the style of " + ref + " to transparent");
		msg(sim, "set the textSize of " + ref + " to 16");
		msg(sim, "set the dontWrap of " + ref + " to true");
		msg(sim, "set the lockText of " + ref + " to true");
		msg(sim, "set the revealPause of " + ref + " to empty"); // (no waits after punctuation)
		msg(sim, "put \"" + own + "\" into " + ref);
		int whole = right(sim, 10, 20, 500, 80);
		check(whole > 220, "the English line drawn (the translation, longer than the Japanese): right edge " + whole);

		msg(sim, "reveal " + ref + " at 10 chars per second");
		run(sim, 500_000_000L);
		int half = Integer.parseInt(fn(sim, "the shownChars of " + ref));
		check(half >= 3 && half <= 8, "the shownChars counts the field's own characters: " + half);
		int part = right(sim, 10, 20, 500, 80);
		check(part > 10 + (whole - 10) / 5 && part < whole - 20,
			"about half the translation shows halfway through the reveal (not all of it): " + part + " of " + whole);
		run(sim, 800_000_000L);
		check(fn(sim, "the revealing of " + ref).equals("false"), "the reveal is done");
		check(right(sim, 10, 20, 500, 80) == whole, "all the translation shows once it is done");
		System.out.println("RevealTranslatedTest ok");
		System.exit(0);
	}
}
