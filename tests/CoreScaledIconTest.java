import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A button's "scale icon" (scaleIcon, with "keep aspect ratio": iconAspect) in the browser player's CardRenderer, as the
 * desktop draws it (OButton.paintScaledIcon): the icon fills the button, fitted into it and centred when the aspect is kept,
 * stretched when not. Mosslight RPG Engine's 144-pixel object pictures in tile-sized buttons showed only their middles.
 */
public class CoreScaledIconTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzscaledicon");
		Path stack = dir.resolve("Scaled.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		// a 64 x 32 icon: red left half, blue right half
		java.awt.image.BufferedImage pic = new java.awt.image.BufferedImage(64, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) pic.setRGB(x, y, x < 32 ? 0xFFFF0000 : 0xFF0000FF);
		javax.imageio.ImageIO.write(pic, "png", new java.io.File(st.file.getParentFile(), "wide.png"));
		st.rsrc.addResource(9400, "cicn", "wide", "wide.png", "0", "0");
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton b = st.curCard.btnList.get(st.curCard.btnList.size() - 1);
		CorePlayerTest.msg(sim, "set the style of cd btn id " + b.id + " to transparent");
		CorePlayerTest.msg(sim, "set the showName of cd btn id " + b.id + " to false");
		CorePlayerTest.msg(sim, "set the icon of cd btn id " + b.id + " to 9400");
		CorePlayerTest.msg(sim, "set the rect of cd btn id " + b.id + " to 100,100,140,140");
		b.scaleIcon = true;
		b.setIconAspect(true);
		java.awt.image.BufferedImage img = render(st);
		check(img.getRGB(105, 120) == 0xFFFF0000 && img.getRGB(135, 120) == 0xFF0000FF, "the icon fitted across the button: " + hex(img.getRGB(105, 120)) + " " + hex(img.getRGB(135, 120)));
		check(img.getRGB(120, 104) != 0xFFFF0000 && img.getRGB(120, 104) != 0xFF0000FF, "kept aspect: 40 x 20 in the middle, nothing above: " + hex(img.getRGB(120, 104)));
		b.setIconAspect(false);
		img = render(st);
		check(img.getRGB(105, 103) == 0xFFFF0000 && img.getRGB(135, 137) == 0xFF0000FF, "not kept: stretched over the whole button");
		b.scaleIcon = false;
		img = render(st);
		// at its own size, centred: x from 88 (cut at the button's 100), y from 104 to 135
		check(img.getRGB(101, 120) == 0xFFFF0000 && img.getRGB(125, 120) == 0xFF0000FF && img.getRGB(120, 102) != 0xFFFF0000 && img.getRGB(120, 102) != 0xFF0000FF,
			"not scaled: the icon at its own size, centred and cut by the button");

		// where a 32x32 icon goes (HyperCard J-2.3 in the VM, every style at sizes 23..55): half the difference rounded down,
		// on the whole rectangle (the shadow style too); a shown name lifts it 6 pixels. Dividing towards 0 put it a pixel
		// right/down in buttons smaller than the icon (Living Labyrinth's 23x23 editor blocks)
		String[] styles = {"", "transparent", "opaque", "rectangle", "shadow", "roundRect"};
		int[][] cases = {{4, 23, 23, 0, -5, -5}, {4, 33, 33, 0, 0, 0}, {4, 47, 29, 0, 7, -2}, {4, 40, 40, 1, 4, -2}, {4, 31, 31, 1, -1, -7},
			{1, 23, 23, 0, -5, -5}, {3, 31, 31, 1, -1, -7}, {2, 40, 40, 1, 4, -2}, {5, 24, 24, 0, -4, -4}};
		// on a card of its own (a transparent button shows the Probe card's parts under it)
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		b = st.curCard.btnList.get(st.curCard.btnList.size() - 1);
		for (int[] c : cases) {
			CorePlayerTest.msg(sim, "set the style of cd btn id " + b.id + " to " + styles[c[0]]);
			CorePlayerTest.msg(sim, "set the rect of cd btn id " + b.id + " to 100,100," + (100 + c[1]) + "," + (100 + c[2]));
			CorePlayerTest.msg(sim, "set the icon of cd btn id " + b.id + " to 30001");
			CorePlayerTest.msg(sim, "set the name of cd btn id " + b.id + " to \"Ab\"");
			CorePlayerTest.msg(sim, "set the showName of cd btn id " + b.id + " to " + (c[3] == 1));
			img = render(st);
			int wrong = 0;
			for (int y = 3; y < c[2] - 4; y++) for (int x = 3; x < c[1] - 4; x++) {
				if (c[3] == 1 && y >= c[5] + 32) continue; // (the name under the icon)
				int ix = x - c[4], iy = y - c[5];
				double d = Math.hypot(ix - 15.5, iy - 15.5); // the Probe stack's ICON 30001: a ring with a stroke through it
				boolean want = ix >= 0 && iy >= 0 && ix < 32 && iy < 32 && ((d >= 9 && d <= 14) || (Math.abs(ix - iy) < 2 && d < 9));
				int p = img.getRGB(100 + x, 100 + y);
				boolean black = (p >>> 24) >= 0x80 && ((p >> 16 & 255) + (p >> 8 & 255) + (p & 255)) < 384;
				if (want != black) wrong++;
			}
			check(wrong == 0, styles[c[0]] + " " + c[1] + "x" + c[2] + (c[3] == 1 ? " named" : "") + ": the icon at " + c[4] + "," + c[5] + " (" + wrong + " pixels differ)");
		}
		System.out.println("CoreScaledIconTest OK");
		System.exit(0);
	}

	static java.awt.image.BufferedImage render(OStack st) {
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(st.width, st.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		CardRenderer.screen(new Java2DGfx(img), st);
		return img;
	}
	static String hex(int v) { return Integer.toHexString(v); }
}
