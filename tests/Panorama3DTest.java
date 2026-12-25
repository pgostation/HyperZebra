import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 360° pictures (Panorama3D, Scene3DPanorama; VR-SPEC-ja.md §2): a box of its own colour
 * ahead, behind, left, right, above and below the camera lands in the middle, at the edges, at a quarter and three quarters
 * across, along the top and along the bottom of the equirectangular picture; turned, the middle follows the camera's heading;
 * the scripts' export panorama3D writes a PNG of that size.
 */
public class Panorama3DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static final int AHEAD = 0xffff0000, BEHIND = 0xff00ff00, LEFT = 0xff0000ff, RIGHT = 0xffffff00, UP = 0xffff00ff, DOWN = 0xff00ffff;

	static Render3DScene scene() {
		Render3DScene s = new Render3DScene();
		s.background = 0xff000000;
		box(s, 0, 0, -5, AHEAD); box(s, 0, 0, 5, BEHIND); box(s, -5, 0, 0, LEFT); box(s, 5, 0, 0, RIGHT); box(s, 0, 5, 0, UP); box(s, 0, -5, 0, DOWN);
		s.camera.position = new float[]{0, 0, 0};
		s.camera.rotation = Math3D.quatIdentity();
		return s;
	}
	private static void box(Render3DScene s, float x, float y, float z, int colour) {
		Render3DScene.Node n = new Render3DScene.Node();
		n.mesh = Primitives3D.box(0.5f, 0.5f, 0.5f);
		Render3DScene.Material m = new Render3DScene.Material();
		m.unlit = true;
		m.baseColor = new float[]{((colour >> 16) & 255) / 255f, ((colour >> 8) & 255) / 255f, (colour & 255) / 255f, 1};
		n.mesh.slots.add(m);
		n.world = Math3D.trs(new float[]{x, y, z}, Math3D.quatIdentity(), new float[]{1, 1, 1});
		s.nodes.add(n);
	}
	private static boolean near(int a, int b) {
		for (int k = 0; k < 24; k += 8) if (Math.abs(((a >> k) & 255) - ((b >> k) & 255)) > 40) return false;
		return true;
	}

	public static void main(String[] args) throws Exception {
		Renderer3D r = Renderer3D.software();
		int[] p = Panorama3D.render(r, scene(), 256);
		int w = 256, h = 128;
		check(p.length == w * h, "twice as wide as high");
		check(near(p[(h / 2) * w + w / 2], AHEAD), "ahead in the middle: " + Integer.toHexString(p[(h / 2) * w + w / 2]));
		check(near(p[(h / 2) * w + 3 * w / 4], RIGHT), "right at three quarters: " + Integer.toHexString(p[(h / 2) * w + 3 * w / 4]));
		check(near(p[(h / 2) * w + w / 4], LEFT), "left at a quarter: " + Integer.toHexString(p[(h / 2) * w + w / 4]));
		check(near(p[(h / 2) * w + 1], BEHIND) && near(p[(h / 2) * w + w - 2], BEHIND), "behind at both edges");
		check(near(p[2 * w + w / 2], UP) && near(p[2 * w + 10], UP), "above along the top");
		check(near(p[(h - 3) * w + w / 2], DOWN) && near(p[(h - 3) * w + w - 10], DOWN), "below along the bottom");
		check(near(p[(h / 2 - 16) * w + w / 2 + 16], 0xff000000), "nothing between them: the background");
		// the camera turned to its right (and tipped up): the middle is its heading, the horizon level
		Render3DScene s = scene();
		s.camera.rotation = Math3D.quatMul(Math3D.quatAxisAngle(0, 1, 0, -90), Math3D.quatAxisAngle(1, 0, 0, 20));
		p = Panorama3D.render(r, s, 256);
		check(near(p[(h / 2) * w + w / 2], RIGHT) && near(p[(h / 2) * w + 3 * w / 4], BEHIND) && near(p[2 * w + 40], UP), "turned right: the right box in the middle, level");
		check(Math.abs(Panorama3D.yawOf(s.camera.rotation) + 90) < 0.01, "its heading: " + Panorama3D.yawOf(s.camera.rotation));
		check(near(scene().background, 0xff000000) && s.camera.fieldOfView == 50, "the scene's camera is as it was");

		stereo();
		script();
		System.out.println("Panorama3DTest ok");
	}

	/** where a colour's pixels are across a row band (their middle x), or -1 */
	static double middleX(int[] p, int w, int y0, int y1, int colour) {
		long sum = 0; int n = 0;
		for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) if (near(p[y * w + x], colour)) { sum += x; n++; }
		return n == 0 ? -1 : (double) sum / n;
	}
	static void stereo() {
		// a near box (1.2 m ahead) and the far ones: the left eye (top half) sees the near one further right than the right eye
		Render3DScene s = scene();
		Render3DScene.Node nearBox = new Render3DScene.Node();
		nearBox.mesh = Primitives3D.box(0.1f, 0.1f, 0.1f);
		Render3DScene.Material m = new Render3DScene.Material();
		m.unlit = true; m.baseColor = new float[]{1, 1, 1, 1};
		nearBox.mesh.slots.add(m);
		nearBox.world = Math3D.trs(new float[]{0, 0, -1.2f}, Math3D.quatIdentity(), new float[]{1, 1, 1});
		s.nodes.add(nearBox);
		int w = 512, h = 256;
		int[] p = Panorama3D.renderStereo(Renderer3D.software(), s, w, 0.064);
		check(p.length == w * w, "left eye above right eye: width x width");
		double left = middleX(p, w, h / 2 - 4, h / 2 + 4, 0xffffffff), right = middleX(p, w, h + h / 2 - 4, h + h / 2 + 4, 0xffffffff);
		check(left > 0 && right > 0 && left - right > 2, "the near box: further right for the left eye: " + left + " vs " + right);
		double farL = middleX(p, w, h / 2 - 30, h / 2 - 20, RIGHT), farR = middleX(p, w, h + h / 2 - 30, h + h / 2 - 20, RIGHT);
		check(Math.abs(farL - farR) < 1.5, "a far one: in the same place for both eyes: " + farL + " vs " + farR);
		check(near(p[2 * w + w / 2], UP) && near(p[(h + 2) * w + w / 2], UP) && p[2 * w + 100] == p[(h + 2) * w + 100], "above: the same for both eyes");
		check(near(p[(h / 2) * w + 3 * w / 4], RIGHT) && near(p[(h + h / 2) * w + 3 * w / 4], RIGHT), "each eye all round: right at three quarters");
	}

	static void script() throws Exception {
		Path dir = Files.createTempDirectory("hz-pano");
		Path folder = dir.resolve("Pano.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "create model3D \"Ahead\"");
		CorePlayerTest.msg(sim, "set the position of model3D \"Ahead\" to 0,1.6,-5"); // (the card's camera stands at 1.6 m)
		CorePlayerTest.msg(sim, "set the color of model3D \"Ahead\" to \"#FF0000\"");
		CorePlayerTest.msg(sim, "set the unlit of model3D \"Ahead\" to true");
		HzImage both = PngDecoder.decode(Scene3DPanorama.png(Scene3DPanorama.shown(), 128, true));
		check(both.width == 128 && both.height == 128, "a stereo PNG: as high as wide: " + both.width + "x" + both.height);
		byte[] png = Scene3DPanorama.png(Scene3DPanorama.shown(), 300);
		HzImage img = PngDecoder.decode(png);
		check(img.width == 300 && img.height == 150, "the PNG: width (to a multiple of 4) by half: " + img.width + "x" + img.height);
		int mid = img.argb[75 * 300 + 150];
		check(((mid >> 16) & 255) > 200 && ((mid >> 8) & 255) < 60, "the red box in its middle: " + Integer.toHexString(mid));
	}
}
