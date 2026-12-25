import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;

/**
 * The picture files of the browser's 68K parts (Toolbox68kParts), which have no ImageIO, against the JDK's: JpegEncoder's
 * files read by ImageIO and by JpegDecoder (sizes that are no multiples of 16, the quality in size and error), GifDecoder on
 * ImageIO's GIFs (interlaced, transparent, a small palette, cut off), PNG written and read back.
 */
public class BrowserPictureCodecsTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

	/** Gradients, a hard-edged circle and text: smooth areas and edges */
	static BufferedImage picture(int w, int h, int type) {
		BufferedImage b = new BufferedImage(w, h, type);
		Graphics2D g = b.createGraphics();
		g.setPaint(new java.awt.GradientPaint(0, 0, new Color(250, 240, 200), w, h, new Color(40, 90, 160))); g.fillRect(0, 0, w, h);
		g.setColor(new Color(200, 30, 40)); g.fillOval(w / 4, h / 4, w / 2, h / 2);
		g.setColor(Color.BLACK); g.drawLine(0, h - 1, w - 1, 0);
		g.dispose();
		return b;
	}
	/** The mean error a channel between two pictures */
	static double error(BufferedImage a, BufferedImage b) {
		check(a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight(), "size " + b.getWidth() + " x " + b.getHeight());
		long sum = 0;
		for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
			int p = a.getRGB(x, y), q = b.getRGB(x, y);
			for (int s = 0; s <= 16; s += 8) sum += Math.abs((p >> s & 255) - (q >> s & 255));
		}
		return sum / 3.0 / a.getWidth() / a.getHeight();
	}
	static byte[] gif(BufferedImage b, boolean interlaced) throws Exception {
		ImageWriter w = ImageIO.getImageWritersByFormatName("gif").next();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (javax.imageio.stream.ImageOutputStream s = ImageIO.createImageOutputStream(out)) {
			w.setOutput(s);
			ImageWriteParam p = w.getDefaultWriteParam();
			p.setProgressiveMode(interlaced ? ImageWriteParam.MODE_DEFAULT : ImageWriteParam.MODE_DISABLED);
			w.write(null, new IIOImage(b, null, null), p);
		}
		w.dispose();
		return out.toByteArray();
	}

	public static void main(String[] args) throws Exception {
		Toolbox68kParts parts = new Toolbox68kParts(), desktop = new Toolbox68kDesktopParts();
		for (int[] size : new int[][] {{64, 48}, {161, 97}, {1, 1}, {7, 33}}) {
			BufferedImage b = picture(size[0], size[1], BufferedImage.TYPE_INT_RGB);
			byte[] good = parts.jpeg(b, 0.9f), poor = parts.jpeg(b, 0.2f), jdk = desktop.jpeg(b, 0.9f);
			BufferedImage read = ImageIO.read(new ByteArrayInputStream(good)), own = parts.readImage(good);
			double theirs = error(b, ImageIO.read(new ByteArrayInputStream(jdk))), mine = error(b, read);
			System.out.printf("JPEG %d x %d: %d bytes (the JDK's %d), error %.2f (%.2f), quality 0.2: %d bytes%n", size[0], size[1], good.length, jdk.length, mine, theirs, poor.length);
			check(mine < theirs + 1, "the JPEG's error is " + mine + ", the JDK's " + theirs);
			check(Math.min(size[0], size[1]) < 16 || error(read, own) < 4, "JpegDecoder and ImageIO read it differently: " + error(read, own)); // (they widen the halved colour differently at hard edges)
			check(size[0] * size[1] < 1000 || poor.length < good.length * 0.6, "a low quality is no smaller");
			ByteArrayOutputStream png = new ByteArrayOutputStream();
			check(parts.writePng(b, png) && error(b, ImageIO.read(new ByteArrayInputStream(png.toByteArray()))) == 0 && error(b, parts.readImage(png.toByteArray())) == 0, "the PNG is another picture");
		}
		// GIF: what ImageIO wrote and reads, on 256 and on 4 colours, interlaced or not
		for (int colours : new int[] {256, 4}) for (boolean interlaced : new boolean[] {true, false}) {
			BufferedImage from = picture(150, 83, BufferedImage.TYPE_INT_RGB), b;
			if (colours == 256) b = new BufferedImage(150, 83, BufferedImage.TYPE_BYTE_INDEXED);
			else b = new BufferedImage(150, 83, BufferedImage.TYPE_BYTE_BINARY, new java.awt.image.IndexColorModel(2, 4, new byte[] {0, -1, 80, -56}, new byte[] {0, -1, 120, 30}, new byte[] {0, -1, -80, 40}));
			b.createGraphics().drawImage(from, 0, 0, null);
			byte[] file = gif(b, interlaced);
			BufferedImage read = parts.readImage(file);
			check(read != null && error(ImageIO.read(new ByteArrayInputStream(file)), read) == 0, "GIF, " + colours + " colours" + (interlaced ? ", interlaced" : "") + ": another picture");
			check(parts.readImage(java.util.Arrays.copyOf(file, file.length / 2)) != null, "a GIF cut off in its picture shows what came");
			check(parts.readImage(java.util.Arrays.copyOf(file, 10)) == null, "a GIF's beginning is no picture");
		}
		BufferedImage clear = new BufferedImage(20, 10, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = clear.createGraphics(); g.setColor(Color.RED); g.fillRect(5, 2, 10, 6); g.dispose();
		BufferedImage read = parts.readImage(gif(clear, false));
		check(read.getRGB(0, 0) >>> 24 == 0 && read.getRGB(8, 4) == 0xFFFF0000, "the transparent colour: " + Integer.toHexString(read.getRGB(0, 0)) + " " + Integer.toHexString(read.getRGB(8, 4)));
		System.out.println("BrowserPictureCodecsTest passed");
	}
}
