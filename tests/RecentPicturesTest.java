import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The player keeps the decoded pictures of the cards shown lately only (RecentPictures): the ones shown longest ago go once
 * there are more pixels than its budget, what is in use stays, and a card whose picture went is decoded again and looks the
 * same. (Squirt's 800 cards filled 600 MB.) Run by test.sh.
 */
public class RecentPicturesTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		RecentPictures<String> few = new RecentPictures<>(250, 0);
		few.put("a", new HzImage(10, 10)); few.put("b", new HzImage(10, 10)); few.put("none", new HzImage(0, 0));
		check(few.get("a") != null, "kept within the budget"); // (and used later than b now)
		Thread.sleep(2);
		few.put("c", new HzImage(10, 10));
		check(few.get("b") == null && few.get("a") != null && few.get("c") != null && few.pixels() == 200, "the one used longest ago went: " + few.pixels());
		Thread.sleep(2);
		few.put("big", new HzImage(100, 100));
		check(few.get("big") != null && few.get("a") == null && few.pixels() == 10000, "a picture larger than the budget stays by itself: " + few.pixels());
		few.put("big", new HzImage(5, 5));
		check(few.pixels() == 25, "put again: " + few.pixels());
		few.removeIf(k -> k.startsWith("b")); few.remove("not there");
		check(few.pixels() == 0 && few.get("none") != null, "let go by name: " + few.pixels());
		RecentPictures<Integer> now = new RecentPictures<>(250, 60_000_000_000L);
		for (int i = 0; i < 10; i++) now.put(i, new HzImage(10, 10));
		check(now.get(0) != null && now.pixels() == 1000, "what was shown just now stays, however much it is: " + now.pixels());

		// a stack of 160 cards with a picture each (640 x 480): gone through, no more than the budget is kept, and back on the
		// first card its picture is the one it was
		Path dir = Files.createTempDirectory("hzpictures"), stack = dir.resolve("Many.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerLoop.setUp(new PlayerSim(), "en");
		OStack st = new OStack(null);
		st.rsrc = new Rsrc(st);
		HZ.setStack(st);
		check(HeadlessStacks.open(st, stack.toString(), false), "the stack opened");
		for (int i = 0; i < 160; i++) {
			java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(640, 480, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			b.setRGB(i, 7, 0xFF000000 | i);
			javax.imageio.ImageIO.write(b, "png", stack.resolve("BMAP_" + (9000 + i) + ".png").toFile());
		}
		RecentPictures<String> kept = pictures();
		long before = kept.pixels();
		HzImage first = HzImages.file(st, "BMAP_9000.png");
		check(first != null && first.get(0, 7) == 0xFF000000 && first == HzImages.file(st, "BMAP_9000.png"), "a picture is decoded once while it shows");
		for (int i = 0; i < 160; i++) { check(HzImages.file(st, "BMAP_" + (9000 + i) + ".png").get(i, 7) == (0xFF000000 | i), "picture " + i); if (i == 100) Thread.sleep(500); }
		check(kept.pixels() <= RecentPictures.PIXELS && kept.pixels() > before + 59 * 640 * 480, "no more than the budget: " + kept.pixels());
		HzImage again = HzImages.file(st, "BMAP_9000.png");
		check(again != null && again != first && java.util.Arrays.equals(again.argb, first.argb), "the first card's again, decoded anew");
		HzImages.forget(st);
		System.out.println("RecentPicturesTest passed");
		System.exit(0);
	}
	@SuppressWarnings("unchecked") static RecentPictures<String> pictures() throws Exception {
		java.lang.reflect.Field f = HzImages.class.getDeclaredField("cache");
		f.setAccessible(true);
		return (RecentPictures<String>) f.get(null);
	}
}
