import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The browser player keeps a field's lines (CardRenderer.fittedLayout) while nothing they are made of changes: a still card's
 * frames measured every field's text again. Laid out again when the text, the field's font, size or style, its style runs,
 * the stack's styles or the width change, and after LAYOUT_KEEP_NANOS; the card drawn follows each change.
 */
public class CorePlayerLayoutKeepTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("  ok  " + what); }

	static java.util.List<CardRenderer.Line> lines(Gfx g, OField f, int width) {
		return CardRenderer.fittedLayout(g, f, HZ.stack(), f.getText(), width, 1, f.height);
	}
	static String shown(java.util.List<CardRenderer.Line> lines) {
		StringBuilder b = new StringBuilder();
		for (CardRenderer.Line l : lines) { for (CardRenderer.Run r : l.runs) b.append(r.text).append('/').append(r.size).append('/').append(r.style).append(' '); b.append('|'); }
		return b.toString();
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzlayoutkeep");
		Path folder = dir.resolve("Keep.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "go to card 1");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "set the name of last cd fld to \"K\"");
		CorePlayerTest.msg(sim, "set the rect of cd fld \"K\" to 10,10,200,120");
		CorePlayerTest.msg(sim, "set the textFont of cd fld \"K\" to \"Geneva\"");
		CorePlayerTest.msg(sim, "set the textSize of cd fld \"K\" to 12");
		CorePlayerTest.msg(sim, "put \"one two three four five six seven eight nine ten\" into cd fld \"K\"");
		sim.turns(5);
		OField f = null;
		for (OField o : HZ.stack().curCard.fldList) if ("K".equals(o.getName())) f = o;
		check(f != null, "a field K");
		Gfx g = sim.offscreen(10, 10);

		java.util.List<CardRenderer.Line> a = lines(g, f, 120), b = lines(g, f, 120);
		check(a == b, "the same lines again while nothing changed (kept)");
		check(shown(a).equals(shown(CardRenderer.layout(g, f, HZ.stack(), f.getText(), 120))), "kept lines are the lines laid out: " + shown(a));

		java.util.List<CardRenderer.Line> w = lines(g, f, 60);
		check(w != a && w.size() > a.size(), "another width: laid out again (" + a.size() + " -> " + w.size() + " lines)");

		CorePlayerTest.msg(sim, "put \"one two\" into cd fld \"K\"");
		java.util.List<CardRenderer.Line> t = lines(g, f, 120);
		check(t != a && shown(t).startsWith("one two/12/0"), "new text: laid out again: " + shown(t));

		CorePlayerTest.msg(sim, "set the textSize of cd fld \"K\" to 18");
		java.util.List<CardRenderer.Line> s = lines(g, f, 120);
		check(shown(s).contains("/18/"), "a new text size: laid out again: " + shown(s));

		CorePlayerTest.msg(sim, "set the textStyle of word 2 of cd fld \"K\" to bold");
		java.util.List<CardRenderer.Line> r = lines(g, f, 120);
		check(shown(r).contains("two/18/1"), "a style run: laid out again: " + shown(r));

		CorePlayerTest.msg(sim, "set the textStyle of cd fld \"K\" to italic");
		java.util.List<CardRenderer.Line> i = lines(g, f, 120);
		check(shown(i).contains("one /18/2"), "the field's own style: laid out again: " + shown(i));

		// the card drawn follows: the text's ink moves when the text changes on a still card
		sim.turns(5);
		int[] before = sim.image.getRGB(10, 10, 190, 110, null, 0, 190);
		CorePlayerTest.msg(sim, "put \"WWWWWWWW\" into cd fld \"K\"");
		sim.turns(5);
		int[] after = sim.image.getRGB(10, 10, 190, 110, null, 0, 190);
		check(!java.util.Arrays.equals(before, after), "the card shows the new text");

		// kept no longer than LAYOUT_KEEP_NANOS
		java.util.List<CardRenderer.Line> k1 = lines(g, f, 120);
		Thread.sleep(CardRenderer.LAYOUT_KEEP_NANOS / 1_000_000 + 50);
		check(lines(g, f, 120) != k1, "laid out again after a second (a font the page loads later)");
		System.exit(0);
	}
}
