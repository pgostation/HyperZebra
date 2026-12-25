import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;

/**
 * What HyperCard stacks do at their end and on paper, in the web player (the sim's PlayerLoop): print card (all of it, a
 * rectangle, many cards as one job), print field and an expression go to the page as pages (PlayerPrinting, PlayerHost
 * .printPicture/printText/printEnd), the card drawn finer than the screen and as large as HyperCard prints it; open printing
 * … close printing is one job; the menu's Print Card; doMenu "Quit HyperCard" sends the close messages and quit, ends the
 * running handler and the loop, and the page is told (PlayerHost.quit).
 */
public class PlayerPrintTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static final String SCRIPT = String.join("\n",
		"on note x", "global gLog", "put x & \",\" after gLog", "end note",
		"on closeCard", "note \"closeCard\"", "end closeCard",
		"on closeBackground", "note \"closeBackground\"", "end closeBackground",
		"on closeStack", "note \"closeStack\"", "doMenu \"Quit HyperCard\"", "end closeStack",
		"on quit", "note \"quit\"", "end quit",
		"on idle", "note \"idle\"", "end idle",
		"on leave", "global gLog", "put empty into gLog", "doMenu \"Quit HyperCard\"", "note \"after\"", "end leave",
		"on report", "open printing", "print card", "print \"Total 12\"", "print cd fld \"Notes\"", "close printing", "end report");

	public static void main(String[] args) throws Exception {
		Path folder = Files.createTempDirectory("hz-print").resolve("Printing.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack st = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "set the editBkgnd to false");
		st.setScript(SCRIPT);
		CorePlayerTest.msg(sim, "choose field tool"); CorePlayerTest.msg(sim, "create field \"Notes\""); CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "put \"One\" & return & \"Two\" into cd fld \"Notes\"");
		CorePlayerTest.msg(sim, "set the rect of cd fld \"Notes\" to 20,20,120,80");
		CorePlayerTest.msg(sim, "set the textSize of cd fld \"Notes\" to 14");

		CorePlayerTest.msg(sim, "print card");
		check(sim.printed.size() == 1 && sim.printed.get(0).size() == 1, "print card is a job of one page: " + sim.printed);
		BufferedImage page = (BufferedImage) sim.printed.get(0).get(0);
		check(page.getWidth() == st.width * 2 && page.getHeight() == st.height * 2, "the card is drawn twice as fine: " + page.getWidth() + "x" + page.getHeight());
		check(sim.printedSizes.get(0)[0] == st.width && sim.printedSizes.get(0)[1] == st.height, "and is a point a pixel large on the paper");
		check(dark(page, 40, 40, 240, 160) > 20 && dark(page, 400, 300, 600, 500) == 0, "with the field's frame and text where they are");

		CorePlayerTest.msg(sim, "print card from 20,20 to 120,80");
		page = (BufferedImage) sim.printed.get(1).get(0);
		check(page.getWidth() == 200 && page.getHeight() == 120 && sim.printedSizes.get(1)[0] == 100, "a rectangle of the card: " + page.getWidth() + "x" + page.getHeight());

		CorePlayerTest.msg(sim, "report");
		check(sim.printed.size() == 3, "open printing … close printing is one job: " + sim.printed.size());
		List<Object> job = sim.printed.get(2);
		check(job.size() == 3 && job.get(0) instanceof BufferedImage, "of a card and two texts: " + job.size());
		Object[] text = (Object[]) job.get(1), field = (Object[]) job.get(2);
		check(text[0].equals("Total 12"), "an expression's text: " + text[0]);
		check(field[0].toString().replace('\r', '\n').equals("One\nTwo") && field[1].toString().contains("14px"), "a field's text in its font: " + field[0] + " " + field[1]);

		int here = st.curCard.id;
		CorePlayerTest.msg(sim, "print all cards");
		check(st.curCard.id == here, "and the card on show is the same after");
		check(sim.printed.size() == 4 && sim.printed.get(3).size() == st.cardIdList.size(), "print all cards: one job of " + st.cardIdList.size() + " pages: " + sim.printed.get(sim.printed.size() - 1).size());
		CorePlayerTest.msg(sim, "doMenu \"Print Card\"");
		check(sim.printed.size() == 5 && sim.printed.get(4).size() == 1, "the File menu's Print Card");
		CorePlayerTest.msg(sim, "doMenu \"Page Setup…\"");
		check(sim.printed.size() == 5, "Page Setup… does nothing");

		check(sim.quitName == null, "not quit yet");
		CorePlayerTest.msg(sim, "leave");
		check(CorePlayerTest.global("gLog").equals("closeCard,closeBackground,closeStack,quit,"), "Quit HyperCard: the close messages and quit, then nothing more: " + CorePlayerTest.global("gLog"));
		check(sim.loop.quit, "the loop ends");
		sim.loop.run();
		check(sim.quitName != null && !sim.quitName.isEmpty(), "and the page is told: " + sim.quitName);
		System.out.println("PlayerPrintTest passed");
	}

	private static int dark(BufferedImage b, int x0, int y0, int x1, int y1) {
		int n = 0;
		for (int y = y0; y < Math.min(y1, b.getHeight()); y++) for (int x = x0; x < Math.min(x1, b.getWidth()); x++) if ((b.getRGB(x, y) & 0xFF) < 128) n++;
		return n;
	}
}
