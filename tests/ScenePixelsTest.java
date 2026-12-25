import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A 3D scene's shape picture in the player (HzShapes.scenePixels): the scene's picture copied in as it is gives the same
 * pixels as drawing the shape into a BufferedImage and reading them back (renderOpaque, getRGB), for an opaque sky and a
 * see-through one, at scale 1 and 2; at a scale where the picture is not drawn 1:1 (1.5) the usual way is taken. (A pixel
 * partly see-through may be a little off in a channel: Java2D rounds it drawing it over nothing, keeping colours times alpha;
 * the copy keeps the renderer's.)
 */
public class ScenePixelsTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}

	/** The pixels the usual way: the shape drawn into a picture of its size and padding at that scale, read back */
	private static int[] drawn(OShape s, double scale) {
		int pad = s.padding();
		int iw = (int) Math.ceil((s.width + 2 * pad) * scale), ih = (int) Math.ceil((s.height + 2 * pad) * scale);
		java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(iw, ih, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g2 = bi.createGraphics();
		g2.scale(scale, scale);
		g2.translate(pad, pad);
		s.renderOpaque(g2);
		g2.dispose();
		return bi.getRGB(0, 0, iw, ih, null, 0, iw);
	}
	/** The same pixel: exactly when opaque or empty, else the same alpha and each channel within Java2D's rounding of it
	 *  (it keeps colours times alpha: steps of 255 / alpha) */
	private static boolean alike(int x, int y) {
		if (x == y) return true;
		int a = x >>> 24;
		if (a == 0 || a == 255 || a != y >>> 24) return false;
		int tolerance = (255 + a - 1) / a;
		for (int s = 0; s < 24; s += 8) if (Math.abs((x >> s & 255) - (y >> s & 255)) > tolerance) return false;
		return true;
	}
	private static int[] kept(OShape s, double scale) throws Exception {
		java.lang.reflect.Method m = HzShapes.class.getDeclaredMethod("picture", OShape.class, double.class);
		m.setAccessible(true);
		Object k = m.invoke(null, s, scale);
		java.lang.reflect.Field f = k.getClass().getDeclaredField("image");
		f.setAccessible(true);
		return ((HzImage) f.get(k)).argb.clone();
	}
	private static void same(OShape s, double scale, String what) throws Exception {
		HzShapes.clear();
		int[] a = kept(s, scale), b = drawn(s, scale);
		check(a.length == b.length, what + ": the same size");
		int off = 0;
		for (int i = 0; i < a.length; i++) if (!alike(a[i], b[i])) off++;
		check(off == 0, what + ": " + off + " pixels differ");
		// drawn again into the kept picture (the buffer used for frames after the first)
		s.scene3d.revision++;
		int[] c = kept(s, scale);
		off = 0;
		for (int i = 0; i < c.length; i++) if (!alike(c[i], b[i])) off++;
		check(off == 0, what + " (the next frame, into the kept picture): " + off + " pixels differ");
	}

	public static void main(String[] args) throws Exception {
		Path root = Files.createTempDirectory("hz-scenepx"), folder = root.resolve("Px.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "set the rect of scene3D \"Stage\" to 10,10,250,190");
		msg(sim, "set the position of camera3D \"Camera\" to 0,1,5");
		msg(sim, "lookAt camera3D \"Camera\" toward 0,0,0");
		msg(sim, "create model3D \"Box\"");
		msg(sim, "set the primitive of model3D \"Box\" to \"box 0.6,0.4,0.5\"");
		msg(sim, "set the rotation of model3D \"Box\" to 20,35,0");
		msg(sim, "set the color of model3D \"Box\" to 200,90,40");
		msg(sim, "create model3D \"Ball\"");
		msg(sim, "set the primitive of model3D \"Ball\" to \"sphere 0.4,24,12\"");
		msg(sim, "set the position of model3D \"Ball\" to 1.2,0.2,0");
		msg(sim, "set the antialias of scene3D \"Stage\" to 2");
		OShape stage = null;
		for (OShape s : HZ.stack().curCard.shapeList) if (s.scene3d != null) stage = s;
		check(stage != null, "a scene");
		same(stage, 1, "opaque sky, scale 1");
		same(stage, 2, "opaque sky, scale 2");
		msg(sim, "set the transparent of scene3D \"Stage\" to true");
		same(stage, 1, "see-through, scale 1");
		same(stage, 2, "see-through, scale 2");
		same(stage, 1.5, "scale 1.5 (the usual way)");
		System.out.println("ScenePixelsTest ok");
		System.exit(0);
	}
}
