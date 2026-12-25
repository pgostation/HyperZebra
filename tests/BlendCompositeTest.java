import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * A blendingMode drawn by Java2D (BlendComposite): a picture drawn over a premultiplied one (as Swing's back buffer is) and over
 * a plain ARGB one gives, pixel for pixel, what the plain way gives: each pixel taken out of its alpha, mixed by BlendModes.mix,
 * and put back. The un- and re-premultiplying is read from tables now (the divisions were most of a blended sprite's drawing).
 */
public class BlendCompositeTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) {
		Random rnd = new Random(5);
		int w = 67, h = 41, cases = 0;
		for (int type : new int[]{BufferedImage.TYPE_INT_ARGB_PRE, BufferedImage.TYPE_INT_ARGB, BufferedImage.TYPE_INT_RGB})
			for (int mode = BlendModes.BLEND; mode <= BlendModes.DIFFERENCE; mode++)
				for (float level : new float[]{1f, 0.6f, 0.13f}) {
					int[] under = new int[w * h], over = new int[w * h];
					for (int i = 0; i < under.length; i++) {
						int a = i % 7 == 0 ? 0 : i % 5 == 0 ? 255 : rnd.nextInt(256);
						under[i] = a << 24 | rnd.nextInt(0x1000000);
						int b = i % 3 == 0 ? 0 : rnd.nextInt(256);
						over[i] = b << 24 | rnd.nextInt(0x1000000);
					}
					BufferedImage dst = new BufferedImage(w, h, type), src = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
					dst.getRaster().setDataElements(0, 0, w, h, under); // (raw values as the surface holds them)
					src.setRGB(0, 0, w, h, over, 0, w);
					int[] want = expected(under, over, type, mode, level);
					Graphics2D g = dst.createGraphics();
					g.setComposite(new BlendComposite(mode, level));
					g.drawImage(src, 0, 0, null);
					g.dispose();
					int[] got = (int[]) dst.getRaster().getDataElements(0, 0, w, h, null);
					for (int i = 0; i < got.length; i++)
						check(got[i] == want[i], "type " + type + " mode " + mode + " level " + level + ": pixel " + i + " is "
							+ Integer.toHexString(got[i]) + ", not " + Integer.toHexString(want[i]));
					cases++;
				}
		System.out.println("BlendCompositeTest: OK (" + cases + " pictures)");
	}

	/** The plain way: the surface's pixel without its alpha (divisions), mixed, and back (divisions), as the raw value */
	static int[] expected(int[] under, int[] over, int type, int mode, float level) {
		boolean pre = type == BufferedImage.TYPE_INT_ARGB_PRE, alpha = type != BufferedImage.TYPE_INT_RGB;
		int a = Math.round(Math.max(0, Math.min(1, level)) * 255);
		int[] out = new int[under.length];
		for (int i = 0; i < under.length; i++) {
			int d = under[i];
			if (!alpha) d |= 0xff000000;
			else if (pre) { int da = d >>> 24; d = da == 0 ? 0 : da << 24 | Math.min(255, ((d >>> 16) & 255) * 255 / da) << 16 | Math.min(255, ((d >>> 8) & 255) * 255 / da) << 8 | Math.min(255, (d & 255) * 255 / da); }
			int c = BlendModes.mix(mode, over[i], d, a);
			if (pre) { int ca = c >>> 24; c = ca << 24 | (((c >>> 16) & 255) * ca + 127) / 255 << 16 | (((c >>> 8) & 255) * ca + 127) / 255 << 8 | ((c & 255) * ca + 127) / 255; }
			out[i] = alpha ? c : c & 0xffffff;
		}
		return out;
	}
}
