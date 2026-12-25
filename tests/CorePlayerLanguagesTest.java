import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The browser player in HyperZebra's language (the page's --lang, its lang/<tag>.po): the systemLang; the menus shown by
 * their names in it and still chosen by their own (doMenu); a stack's own translations (Languages/ja.po inside its .hzb, read
 * as it is: StackLanguages through HeadlessStacks' source) drawn for button names and field lines and shown in answer, while
 * scripts find a button by its own name, a field keeps its own text and answer gives the button's own name.
 */
public class CorePlayerLanguagesTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerlang");
		Path folder = dir.resolve("src").resolve("Lang.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		Files.createDirectories(folder.resolve("Languages"));
		Files.write(folder.resolve("Languages").resolve("ja.po"), String.join("\n",
			"msgid \"\"", "msgstr \"Content-Type: text/plain; charset=UTF-8\\n\"", "",
			"msgid \"Run All\"", "msgstr \"すべて実行\"", "",
			"msgid \"First line\"", "msgstr \"一行目\"", "",
			"msgid \"Hello there\"", "msgstr \"こんにちは\"", "",
			"msgid \"Yes\"", "msgstr \"はい\"", "").getBytes(StandardCharsets.UTF_8));
		// the stack as the page gives it: one .hzb ZIP, Languages/ja.po inside
		Path hzb = dir.resolve("Lang.hzb");
		try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(hzb)); java.util.stream.Stream<Path> w = Files.walk(folder)) {
			for (Path p : (Iterable<Path>) w::iterator) {
				if (Files.isDirectory(p)) continue;
				z.putNextEntry(new java.util.zip.ZipEntry(folder.relativize(p).toString().replace('\\', '/')));
				z.write(Files.readAllBytes(p)); z.closeEntry();
			}
		}
		PlayerSim sim = PlayerSim.open(hzb.toString(), "ja");
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		check(HeadlessStacks.sourceOf(st) != null, "read from the .hzb as it is");
		st.setScript("on probe e\nglobal gResult\nput value(e) into gResult\nend probe\n"
			+ "on askHello\nglobal gResult\nanswer \"Hello there\" with \"No\" or \"Yes\"\nput it into gResult\nend askHello");
		st.curCard.setScript("");
		CorePlayerTest.msg(sim, "probe \"the systemLang\"");
		check(CorePlayerTest.global("gResult").equals("Japanese"), "the systemLang: " + CorePlayerTest.global("gResult"));

		// the menus: shown in Japanese, chosen by their names
		String menus = CorePlayerTest.lastPost(sim, "menus: ");
		check(menus != null && menus.contains("M\tGo\tゴー\n") && menus.contains("I\tNext\t1\t0\t3\t次のカード\n"), "the menus' labels: " + menus);
		int cards = st.cardIdList.size(), first = st.curCard.id;
		sim.typed = "Go\nNext";
		sim.events.add(new int[]{PlayerHost.MENU, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(10);
		check(st.curCard.id == st.cardIdList.get(1 % cards), "Go > Next by its name");
		CorePlayerTest.msg(sim, "go to card id " + first);

		// a button: its name drawn translated, its own name for the scripts
		OButton run = null;
		for (OButton b : st.curCard.btnList) if ("Run All".equals(b.name)) run = b;
		check(run != null, "the Probe card has Run All");
		check(StackShown.name(run, run.name).equals("すべて実行"), "Run All is shown in Japanese");
		CorePlayerTest.msg(sim, "probe \"the short name of cd btn \" & quote & \"Run All\" & quote");
		check(CorePlayerTest.global("gResult").equals("Run All"), "the scripts find it by its own name: " + CorePlayerTest.global("gResult"));
		// a field: its lines drawn translated, its own text kept
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField f = st.curCard.fldList.get(st.curCard.fldList.size() - 1);
		CorePlayerTest.msg(sim, "put \"First line\" & return & \"Second\" into cd fld id " + f.id);
		CorePlayerTest.msg(sim, "set the rect of cd fld id " + f.id + " to 20,120,300,200");
		List<String> drawn = new ArrayList<>();
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(st.width, st.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		CardRenderer.screen(new Java2DGfx(img) { @Override public void drawText(String s, int x, int y) { drawn.add(s); super.drawText(s, x, y); } }, st);
		check(drawn.stream().anyMatch(s -> s.contains("すべて実行")) && drawn.stream().noneMatch(s -> s.equals("Run All")), "the button's name drawn translated: " + drawn);
				String all = String.join("", drawn);
		check(all.contains("一行目") && all.contains("Second") && !all.contains("First line"), "the field's first line drawn translated (a glyph at a time), the second as it is");
		check(f.getText().equals("First line\nSecond") || f.getText().equals("First line\rSecond"), "the field keeps its own text: " + f.getText());
		CorePlayerTest.msg(sim, "probe \"line 1 of cd fld id " + f.id + "\"");
		check(CorePlayerTest.global("gResult").equals("First line"), "the scripts read its own text");
		int hit = CardRenderer.hitText(new Java2DGfx(img), f, st, 280, 4);
		check(hit >= 0 && hit <= "First line".length(), "a click on the translated line is a place in its own line: " + hit);

		// the page's accessibility layer: the button's name and the field's lines as they are drawn
		String access = PartAccess.cardText(st);
		check(access.contains("\tすべて実行\t") && !access.contains("\tRun All\t"), "the button's accessible name translated: " + access);
		check(access.contains("一行目\u001fSecond") && !access.contains("First line"), "the field's accessible text translated: " + access);

		// answer: the prompt and the button shown translated, it the button's own name
		int before = sim.dialogs.size();
		CorePlayerTest.msg(sim, "askHello");
		check(sim.dialogs.size() == before + 1 && sim.dialogs.get(before).equals("answer: こんにちは No/はい"), "answer in Japanese: " + sim.dialogs.subList(before, sim.dialogs.size()));
		check(CorePlayerTest.global("gResult").equals("Yes"), "it is the button's own name: " + CorePlayerTest.global("gResult"));

		// localizedText(): the stack's catalog
		CorePlayerTest.msg(sim, "probe \"localizedText(\" & quote & \"Hello there\" & quote & \")\"");
		check(CorePlayerTest.global("gResult").equals("こんにちは"), "localizedText: " + CorePlayerTest.global("gResult"));
		System.out.println("CorePlayerLanguagesTest OK");
		System.exit(0);
	}
}
