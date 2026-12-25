import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.swing.*;

/**
 * import paint on the desktop (EditorsUI) as an animation uses it (needs a screen): on a new card without a picture, each
 * frame imported from an array of pixels (import paint from px) and from arrayToImage's PNG data shows in the card window
 * (the card is built again with a picture label the first time; before, the picture was there and nothing showed it), and the
 * PNG data reads back as the same pixels.
 */
public class DesktopImportPaintTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static void edt(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }
	static void settle() throws Exception {
		for (int i = 0; i < 400 && (!TTalk.idle || !TTalk.messageList.isEmpty()); i++) Thread.sleep(5);
		edt(() -> { });
		Thread.sleep(50);
		edt(() -> { });
	}
	static void run(String message, String... params) throws Exception { TTalk.CallMessage(message, params, HZ.stack().curCard); settle(); }
	/** the card window as Swing paints it, at card pixel x, y (RGB) */
	static int shown(int x, int y) throws Exception {
		int[] out = new int[1];
		edt(() -> {
			JComponent p = PCARD.pc.mainPane;
			BufferedImage img = new BufferedImage(p.getWidth(), p.getHeight(), BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = img.createGraphics(); p.paint(g); g.dispose();
			out[0] = img.getRGB(Host.get().toPhysical(x), Host.get().toPhysical(y)) & 0xFFFFFF;
		});
		return out[0];
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzimportpaint");
		Path stack = dir.resolve("Import.hzb");
		PaintDriveTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		new Thread(() -> { try { PCARD.main(new String[]{stack.toString()}); } catch (Throwable t) { t.printStackTrace(); } }).start();
		for (int i = 0; i < 600 && (PCARD.pc == null || HZ.stack() == null || HZ.stack().curCard == null || PCARD.pc.mainPane == null); i++) Thread.sleep(50);
		settle();
		TTalk.lockErrorDialogs = true;
		TTalk.errorDialogForTest = () -> 0;
		HZ.stack().setScript("");
		edt(() -> { try { GMenuBrowse.doMenu("New Card"); } catch (Exception e) { throw new RuntimeException(e); } });
		settle();
		OCard card = HZ.stack().curCard;
		check(card.bitmapName == null || card.bitmapName.isEmpty(), "a new card without a picture");
		card.setScript(String.join("\n",
			"on frame f, how",
			"  put [] into px",
			"  repeat with y = 1 to 30",
			"    put [] into row",
			"    repeat with x = 1 to 40",
			"      put (x * 5 + f) mod 256 & \",\" & y * 8 & \",\" & f & \",255\" into row[x]",
			"    end repeat",
			"    put row into px[y]",
			"  end repeat",
			"  repeat with y = 1 to 30",
			"    repeat with x = 1 to 40",
			"      put (x * 5 + f) mod 256 & \",\" & y * 8 & \",\" & f & \",255\" into px[y][x]",
			"    end repeat",
			"  end repeat",
			"  lock screen",
			"  if how is \"png\" then import paint from arrayToImage(px)",
			"  else import paint from px",
			"  unlock screen",
			"  global gPng",
			"  put arrayToImage(px) into gPng",
			"end frame",
			""));
		// x = 3, y = 2 (card pixel 2,1) is (15 + f, 16, f)
		run("frame", "7", "px");
		check(card == HZ.stack().curCard, "the same card");
		check(card.pict != null && (card.pict.getRGB(2, 1) & 0xFFFFFF) == (22 << 16 | 16 << 8 | 7), "the card's picture holds the frame");
		check(shown(2, 1) == (22 << 16 | 16 << 8 | 7), "the card window shows the first frame: " + Integer.toHexString(shown(2, 1)));
		run("frame", "9", "px");
		check(shown(2, 1) == (24 << 16 | 16 << 8 | 9), "the next frame shows: " + Integer.toHexString(shown(2, 1)));
		run("frame", "11", "png");
		check(shown(2, 1) == (26 << 16 | 16 << 8 | 11), "a frame from arrayToImage's data shows: " + Integer.toHexString(shown(2, 1)));
		String png = null;
		for (int i = 0; i < TTalk.globalData.nameList.size(); i++) if (TTalk.globalData.nameList.get(i).equalsIgnoreCase("gPng")) png = TTalk.globalData.valueList.get(i);
		BufferedImage back = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(TalkBinary.bytes(png)));
		check(back != null && back.getWidth() == 40 && back.getHeight() == 30 && (back.getRGB(2, 1) & 0xFFFFFF) == (26 << 16 | 16 << 8 | 11), "arrayToImage's PNG reads back (ImageIO)");
		System.out.println("DesktopImportPaintTest OK");
		Runtime.getRuntime().halt(0);
	}
}
