import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Ruby on field text (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.1-6.3, stage 5): the ruby list's rules (fitted, set, spliced,
 * over), the Aozora notation and HTML both ways, the words (the textRuby of a chunk, the rubyText, the htmlText with
 * <ruby>), the rubies following the text as it is edited (after a change they move, one the change touches goes, a put into
 * the whole field takes them all), drawn in the player (the reading's ink above the base, the line taller, a base that does
 * not fit going to the next line whole), saved (<rubies> on a card field, <ruby> in a background field's per-card
 * <content>) and read back.
 */
public class RubyTest {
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
	/** The rows (y) of the field's area with anything but white */
	private static List<Integer> inkRows(PlayerSim sim, int x0, int y0, int x1, int y1) {
		sim.turns(3);
		List<Integer> rows = new ArrayList<>();
		for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if ((sim.image.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF) { rows.add(y); break; }
		return rows;
	}

	public static void main(String[] args) throws Exception {
		// ---- the list's rules
		List<Ruby> list = new ArrayList<>(List.of(new Ruby(0, 2, "かんじ"), new Ruby(3, 2, "x")));
		check(Ruby.fitted(list, "漢字ab\ncd").size() == 1, "a ruby across a line break is dropped");
		check(Ruby.fitted(List.of(new Ruby(0, 3, "a"), new Ruby(2, 2, "b")), "abcdef").size() == 1, "overlapping: the first kept");
		check(Ruby.fitted(List.of(new Ruby(0, 2, "")), "ab").isEmpty(), "an empty reading is no ruby");
		ArrayList<Ruby> moved = Ruby.spliced(List.of(new Ruby(4, 2, "かんじ")), 0, 1, 3);
		check(moved.get(0).start == 6, "a ruby after a change moves: " + moved);
		check(Ruby.spliced(List.of(new Ruby(4, 2, "か")), 4, 5, 1).isEmpty(), "one the change touches inside goes");
		check(Ruby.spliced(List.of(new Ruby(0, 2, "か")), 2, 2, 1).size() == 1, "typing right after a base keeps it as it was");
		ArrayList<Ruby> set = Ruby.set(List.of(new Ruby(0, 2, "a"), new Ruby(3, 2, "b")), 1, 4, "c");
		check(set.size() == 1 && set.get(0).start == 1 && set.get(0).length == 3, "set: the ones it overlaps go " + set);
		check(Ruby.over(List.of(new Ruby(0, 2, "かんじ")), 0, 2).equals("かんじ") && Ruby.over(List.of(new Ruby(0, 2, "a"), new Ruby(2, 1, "b")), 0, 3).equals("mixed")
			&& Ruby.over(List.of(new Ruby(0, 2, "a")), 3, 4).isEmpty(), "over");

		// ---- notation and HTML
		List<Ruby> two = List.of(new Ruby(0, 2, "かんじ"), new Ruby(3, 3, "ふりがな"));
		String note = Ruby.toNotation("漢字とふり仮名", two);
		check(note.equals("漢字《かんじ》と|ふり仮《ふりがな》名"), "Aozora notation: " + note);
		Object[] back = Ruby.fromNotation(note);
		check(back[0].equals("漢字とふり仮名") && back[1].equals(two), "notation back: " + back[0] + " " + back[1]);
		Object[] plain = Ruby.fromNotation("a|《b》 c");
		check(plain[0].equals("a《b》 c") && ((List<?>) plain[1]).isEmpty(), "an escaped 《 stays text: " + plain[0]);
		check(Ruby.fromNotation("東京《とうきょう》へ")[1].equals(List.of(new Ruby(0, 2, "とうきょう"))), "the kanji before 《 are the base");
		String html = Ruby.toHtml("漢字\nab", List.of(new Ruby(0, 2, "かんじ")));
		check(html.equals("<p><ruby>&#28450;&#23383;<rt>&#12363;&#12435;&#12376;</rt></ruby></p><p>ab</p>"), "HTML (characters past ASCII as numbers, as the htmlText has them): " + html);
		check(Ruby.withReadings("漢字とふり仮名", two).equals("漢字(かんじ)とふり仮(ふりがな)名"), "with readings: " + Ruby.withReadings("漢字とふり仮名", two));

		// ---- words in the player
		Path dir = Files.createTempDirectory("hz-ruby");
		Path folder = dir.resolve("Ruby.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		OCard cd = stack.curCard;
		for (OField f : new ArrayList<>(cd.fldList)) f.setVisible(false);
		for (OButton b : new ArrayList<>(cd.btnList)) b.setVisible(false);
		if (cd.bg != null) {
			for (OField f : new ArrayList<>(cd.bg.fldList)) f.setVisible(false);
			for (OButton b : new ArrayList<>(cd.bg.btnList)) b.setVisible(false);
		}
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField f = cd.fldList.get(cd.fldList.size() - 1);
		String ref = "card field id " + f.id;
		msg(sim, "set the rect of " + ref + " to 20,20,300,200");
		msg(sim, "set the style of " + ref + " to transparent");
		msg(sim, "set the textSize of " + ref + " to 24");
		msg(sim, "set the lockText of " + ref + " to true");
		msg(sim, "put \"漢字とかな\" into " + ref);
		List<Integer> before = inkRows(sim, 20, 20, 300, 200);
		check(!before.isEmpty(), "the text is drawn");
		msg(sim, "set the textRuby of char 1 to 2 of " + ref + " to \"かんじ\"");
		check(fn(sim, "the textRuby of char 1 to 2 of " + ref).equals("かんじ"), "the textRuby of the chunk");
		check(fn(sim, "the textRuby of char 3 of " + ref).isEmpty(), "none over another character");
		check(fn(sim, "the rubyText of " + ref).equals("漢字《かんじ》とかな"), "the rubyText: " + fn(sim, "the rubyText of " + ref));
		check(fn(sim, "the htmlText of " + ref).contains("<ruby>&#28450;&#23383;<rt>&#12363;&#12435;&#12376;</rt></ruby>"), "the htmlText with <ruby>: " + fn(sim, "the htmlText of " + ref));
		List<Integer> after = inkRows(sim, 20, 20, 300, 200);
		// とかな (right of the base) moved down by the reading's height; over 漢字 the reading's ink starts above them
		List<Integer> kanaAfter = inkRows(sim, 75, 20, 300, 200), overBase = inkRows(sim, 20, 20, 70, 200);
		check(kanaAfter.get(0) >= before.get(0) + 8, "the line taller: the text lower " + before.get(0) + " → " + kanaAfter.get(0));
		check(overBase.get(0) < kanaAfter.get(0) - 6, "the reading's ink above the base: " + overBase.get(0) + " vs " + kanaAfter.get(0));
		// editing: before the base it moves, inside it goes, a put into the whole field takes them all
		msg(sim, "put \"「\" before " + ref);
		check(fn(sim, "the rubyText of " + ref).equals("「漢字《かんじ》とかな"), "moved with the text: " + fn(sim, "the rubyText of " + ref));
		msg(sim, "put \"x\" after char 1 of " + ref);
		check(fn(sim, "the rubyText of " + ref).equals("「x漢字《かんじ》とかな"), "inserted before: moved again");
		msg(sim, "put \"y\" into char 3 of " + ref);
		check(fn(sim, "the rubyText of " + ref).equals("「xy字とかな"), "changed inside: gone " + fn(sim, "the rubyText of " + ref));
		msg(sim, "set the rubyText of " + ref + " to \"|東京《とうきょう》と大阪《おおさか》\"");
		check(fn(sim, ref).equals("東京と大阪") && f.rubyList.size() == 2, "set the rubyText");
		msg(sim, "set the htmlText of " + ref + " to \"<p><ruby>今日<rt>きょう</rt></ruby>は</p>\"");
		check(fn(sim, ref).equals("今日は") && fn(sim, "the textRuby of char 1 to 2 of " + ref).equals("きょう"), "set the htmlText with <ruby>");
		msg(sim, "put \"new\" into " + ref);
		check(!f.hasRubies(), "a put into the whole field takes them all");
		msg(sim, "put \"ab\" & return & \"cd\" into " + ref);
		check(error(sim, "set the textRuby of char 2 to 4 of " + ref + " to \"x\"").contains("line break"), "a ruby cannot go over a line break");

		// a base that does not fit on the line goes to the next one whole
		msg(sim, "set the rect of " + ref + " to 20,20,140,200");
		msg(sim, "put \"ああああ漢字\" into " + ref);
		msg(sim, "set the textRuby of char 5 to 6 of " + ref + " to \"かんじかんじかんじ\"");
		Gfx gi = sim.gfx;
		List<CardRenderer.Line> lines = CardRenderer.layout(gi, f, stack, f.getText(), 113);
		check(lines.size() == 2 && lines.get(1).start == 4, "the base to the next line whole: " + lines.size() + " " + (lines.size() > 1 ? lines.get(1).start : -1));
		CardRenderer.Run base = lines.get(1).runs.get(0);
		check(base.ruby != null && base.rubyPad > 0 && base.text.equals("漢字"), "widened to its reading: pad " + base.rubyPad);

		// ---- saved and read back
		msg(sim, "put \"漢字とかな\" into " + ref);
		msg(sim, "set the textRuby of char 1 to 2 of " + ref + " to \"かんじ\"");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(xml.contains("<rubies>") && xml.contains("かんじ"), "<rubies> saved");
		check(!StackFormat.needsToWrite(stack).contains("ruby"), "a plain addition: no needs");
		byte[] xmlBytes = xml.getBytes(StandardCharsets.UTF_8);
		java.util.LinkedHashMap<String, byte[]> textFiles = StackText.split(xmlBytes);
		check(StackText.canonical(StackText.assemble(textFiles::get)).equals(StackText.canonical(xmlBytes)), "the text form round trip");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "the rubyText of " + ref).equals("漢字《かんじ》とかな"), "read back: " + fn(again, "the rubyText of " + ref));
		System.out.println("RubyTest: OK");
		System.exit(0);
	}
}
