import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.swing.SwingUtilities;

/**
 * A card without a picture of its own but with a paint layer, as the desktop saves one (a card whose base stayed empty while
 * only a layer was painted: <bitmap></bitmap>, read back as an empty name, not null): opened again, the card window still
 * shows the layer (PartViews.buildOCard made no label for it, so the layer was gone after reopening the stack).
 */
public class PictureLessLayerTest {
	static int failures = 0;
	static void check(boolean ok, String name){ if(!ok){ failures++; System.out.println("FAIL: "+name); } }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzlayernopict");
		Path stack = dir.resolve("Layer.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		// a magenta layer over the whole of the first card, which has no picture
		Path xml = stack.resolve("_stack.xml");
		String s = new String(Files.readAllBytes(xml), java.nio.charset.StandardCharsets.UTF_8);
		String card = "\t\t<id>3001</id>\n\t\t<bitmap></bitmap>\n";
		check(s.contains(card), "the first card has no picture");
		s = s.replace(card, card + "\t\t<paintLayer name=\"Layer 1\" file=\"BMAP_3001_L1.png\" visible=\"true\" opacity=\"100\" blend=\"Normal\" alphaLock=\"false\" clip=\"false\"/>\n");
		Files.write(xml, s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		BufferedImage layer = new BufferedImage(512, 342, BufferedImage.TYPE_INT_ARGB);
		for(int y=0; y<342; y++) for(int x=0; x<512; x++) layer.setRGB(x, y, 0xFFFF00FF);
		javax.imageio.ImageIO.write(layer, "png", stack.resolve("BMAP_3001_L1.png").toFile());

		new Thread(() -> { try{ PCARD.main(new String[]{stack.toString()}); }catch(Exception e){ e.printStackTrace(); } }).start();
		long t0 = System.currentTimeMillis();
		while(PCARD.pc==null || PCARD.pc.stack==null || PCARD.pc.stack.curCard==null || !TTalk.idle){
			Thread.sleep(200);
			if(System.currentTimeMillis()-t0>60000){ System.out.println("FAIL: boot timeout"); System.exit(1); }
		}
		Thread.sleep(1000);
		OCard cd = PCARD.pc.stack.curCard;
		check(cd.bitmapName != null && cd.bitmapName.isEmpty(), "the saved card reads back with an empty picture name: [" + cd.bitmapName + "]");
		check(cd.hasLayers(), "the card has its layer");
		check(cd.label != null, "the card has a label to show its layers");
		// the card window: between the buttons on the left and the Log field no part covers the card
		BufferedImage shot = new BufferedImage(Math.max(1, PCARD.pc.mainPane.getWidth()), Math.max(1, PCARD.pc.mainPane.getHeight()), BufferedImage.TYPE_INT_ARGB);
		SwingUtilities.invokeAndWait(() -> { java.awt.Graphics2D g = shot.createGraphics(); PCARD.pc.mainPane.printAll(g); g.dispose(); });
		double scale = PCARD.scale();
		int px = shot.getRGB((int)(132*scale), (int)(170*scale));
		check((px & 0xFFFFFF) == 0xFF00FF, "the layer shows on the card: " + Integer.toHexString(px));
		System.out.println(failures==0 ? "OK: PictureLessLayerTest" : "FAILED: PictureLessLayerTest ("+failures+")");
		System.exit(failures==0 ? 0 : 1);
	}
}
