import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Ruby and the typewriter drawn by the desktop's field (OField's MyTextArea, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.2, §6.4):
 * the reading's ink above its base, the line lower by the reading's height (no fixed line height), only the characters shown
 * drawn and the reading once its whole base shows, the accessible description with the readings.
 */
public class RubySwingTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	/** The first row (y) with ink in [x0, x1), or -1 */
	static int firstInk(BufferedImage im, int x0, int x1) {
		for (int y = 0; y < im.getHeight(); y++) for (int x = x0; x < x1; x++) if ((im.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF) return y;
		return -1;
	}
	static boolean inkIn(BufferedImage im, int x0, int y0, int x1, int y1) {
		for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if ((im.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF) return true;
		return false;
	}
	static BufferedImage paint(OField f) {
		BufferedImage im = new BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = im.createGraphics();
		g.setColor(Color.WHITE); g.fillRect(0, 0, f.width, f.height);
		f.fld.paint(g);
		g.dispose();
		return im;
	}

	public static void main(String[] args) throws Exception {
		try { run(); } catch (Throwable t) { t.printStackTrace(); System.exit(1); }
		System.out.println("RubySwingTest: OK");
		System.exit(0);
	}

	static void run() throws Exception {
		File dir = java.nio.file.Files.createTempDirectory("hz-ruby-swing").toFile();
		File folder = new File(dir, "Ruby.hzb");
		check(folder.mkdir(), "stack folder made");
		OStack stack = new OStack(null);
		stack.scriptList = new ArrayList<String>();
		stack.file = new File(folder, "_stack.xml"); stack.path = stack.file.getPath();
		OCard card = new OCard(stack);
		card.id = 1;
		card.bg = new OBackground(stack);
		card.bg.id = card.bgid = 10;
		stack.bgCacheList.add(card.bg);
		stack.AddNewCard(card.id);
		PCARD.pc = new PCARD();
		stack.curCard = card; stack.width = 512; stack.height = 342; stack.rsrc = new Rsrc(stack);
		HZ.setStack(stack);
		HZ.setIntl(new International("English"));
		PCARD.pc.mainPane = new MyPanel(PCARD.pc);

		OField f = new OField(card, 5);
		f.style = 1; f.left = 0; f.top = 0; f.width = 300; f.height = 120; f.textFont = "SansSerif"; f.textSize = 24; f.textHeight = 32;
		f.enabled = true;
		card.partsList.add(f); card.fldList.add(f);
		f.setTextInternal("漢字とかな");
		OField.buildOField(f); f.fld.setSize(300, 120);

		BufferedImage plain = paint(f);
		int kanaTop = firstInk(plain, 70, 300);
		check(kanaTop >= 0, "the text drawn");
		check(firstInk(plain, 0, 70) >= kanaTop - 4, "no reading yet");

		f.setRuby(0, 2, "かんじ");
		BufferedImage withRuby = paint(f);
		int kanaTop2 = firstInk(withRuby, 70, 300), baseTop = firstInk(withRuby, 0, 70);
		check(kanaTop2 >= kanaTop + 8, "the line lower by the reading's height: " + kanaTop + " → " + kanaTop2);
		check(baseTop >= 0 && baseTop < kanaTop2 - 6, "the reading's ink above the base: " + baseTop + " vs " + kanaTop2);

		// the typewriter: 1 character shown, the reading not yet; 2, the reading too
		Reveals.setShown(f, 1);
		BufferedImage one = paint(f);
		check(!inkIn(one, 0, 0, 300, kanaTop2 - 4), "1 shown: no reading over a base not all out");
		check(!inkIn(one, 70, kanaTop2, 300, 120), "1 shown: the rest not drawn");
		Reveals.setShown(f, 2);
		BufferedImage two = paint(f);
		check(inkIn(two, 0, 0, 300, kanaTop2 - 4), "2 shown: the reading too");
		check(!inkIn(two, 70, kanaTop2, 300, 120), "2 shown: とかな not drawn");
		Reveals.setShown(f, -1);

		// a widened base: the reading longer than the base spreads the base's characters
		f.setTextInternal("字です");
		f.setRuby(0, 1, "もじもじもじ");
		BufferedImage wide = paint(f);
		List<Integer> cols = new ArrayList<>();
		int lastInk = -1;
		for (int x = 0; x < 300; x++) {
			boolean ink = inkIn(wide, x, kanaTop2, x + 1, 120);
			if (ink) lastInk = x;
			cols.add(ink ? 1 : 0);
		}
		check(firstInk(wide, 0, 300) < kanaTop2 - 6, "the long reading drawn");
		int startOfDesu = -1;
		for (int x = 30; x < 300 && startOfDesu < 0; x++) if (cols.get(x) == 1 && cols.get(x - 1) == 0 && x > 40) startOfDesu = x;
		check(startOfDesu > 24 + 20, "the base as wide as its reading: です starts at " + startOfDesu);

		// the accessible description has the readings
		f.setTextInternal("漢字とかな");
		f.setRuby(0, 2, "かんじ");
		String d = f.fld.getAccessibleContext().getAccessibleDescription();
		check(d != null && d.contains("漢字(かんじ)とかな"), "the readings for a screen reader: " + d);
	}
}
