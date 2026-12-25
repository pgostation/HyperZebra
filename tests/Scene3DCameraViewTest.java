import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Cameras with a rect and a layer in the card's 3D space (3D-BASIC-SPEC-ja.md §4.2, 0.5): the card's camera draws the card (or
 * its own rect); another shown camera with a rect draws there too, over it by layer (a minimap); a click in that rect is a ray
 * from that camera; outside every rect nothing of 3D is drawn or hit; screenLoc3D follows the card camera's rect; saved.
 */
public class Scene3DCameraViewTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static int[] point(String loc) {
		String[] p = loc.split(",");
		return new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())};
	}
	private static int pixel(PlayerSim sim, int x, int y) { sim.turns(3); return sim.image.getRGB(x, y) & 0xffffff; }
	private static boolean red(int c) { return (c >> 16 & 255) > 120 && (c >> 8 & 255) < 90 && (c & 255) < 90; }
	private static boolean blue(int c) { return (c & 255) > 200 && (c >> 16 & 255) < 40 && (c >> 8 & 255) < 40; }
	private static String script(String... lines) { return "\"" + String.join("\" & return & \"", lines) + "\""; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-camera-view");
		Path folder = dir.resolve("Views.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		int cw = HZ.stack().width, ch = HZ.stack().height;

		msg(sim, "create model3D \"Box\"");
		msg(sim, "set the color of model3D \"Box\" to 220,30,30");
		msg(sim, "set the position of model3D \"Box\" to 0,0.5,0");
		msg(sim, "set the script of model3D \"Box\" to " + script("on mouseUp", "set the uHit of this card to box", "end mouseUp"));
		msg(sim, "set the script of this card to " + script("on mouseUp", "set the uHit of this card to card1", "end mouseUp"));
		msg(sim, "set the skyColor of this card to 0,0,255");
		msg(sim, "create camera3D \"Main\"");
		msg(sim, "set the position of camera3D \"Main\" to 0,1.6,5");
		msg(sim, "lookAt camera3D \"Main\" toward model3D \"Box\"");
		msg(sim, "set the camera of this card to \"Main\"");
		// a minimap: looking down at the box from far above, in the top right corner
		msg(sim, "create camera3D \"Mini\"");
		msg(sim, "set the position of camera3D \"Mini\" to 0,12,0.01");
		msg(sim, "lookAt camera3D \"Mini\" toward model3D \"Box\"");
		int l = cw - 130, t = 10, r = cw - 10, b = 110;
		msg(sim, "set the rect of camera3D \"Mini\" to " + l + "," + t + "," + r + "," + b);
		msg(sim, "set the layer of camera3D \"Mini\" to 1");
		check(fn(sim, "the rect of camera3D \"Mini\"").equals(l + "," + t + "," + r + "," + b) && fn(sim, "the layer of camera3D \"Mini\"").equals("1"), "rect and layer read back");

		int mx = (l + r) / 2, my = (t + b) / 2;
		check(red(pixel(sim, mx, my)), "the minimap shows the box from above in its rect: " + Integer.toHexString(pixel(sim, mx, my)));
		check(blue(pixel(sim, l + 3, t + 3)), "its sky fills the rect");
		int[] box = point(fn(sim, "screenLoc3D(0,0.5,0)"));
		check(red(pixel(sim, box[0], box[1])), "the card's camera still shows the box");
		sim.click(mx, my);
		check(fn(sim, "the uHit of this card").equals("box"), "a click in the minimap is a ray from its camera: " + fn(sim, "the uHit of this card"));
		sim.click(l + 3, t + 3);
		check(fn(sim, "the uHit of this card").equals("card1"), "beside the box in the minimap: the card");

		// the card's camera in the left half only: the rest shows the card (no 3D there)
		int half = cw / 2;
		msg(sim, "set the rect of camera3D \"Main\" to 0,0," + half + "," + ch);
		int[] box2 = point(fn(sim, "screenLoc3D(0,0.5,0)"));
		check(box2[0] < half, "screenLoc3D follows the card camera's rect: " + box2[0]);
		check(red(pixel(sim, box2[0], box2[1])), "drawn in its rect");
		int ox = half + (l - half) / 2;
		check(!blue(pixel(sim, ox, ch - 20)), "outside every rect no sky: " + Integer.toHexString(pixel(sim, ox, ch - 20)));
		sim.click(ox, ch - 20);
		check(fn(sim, "the uHit of this card").equals("card1"), "and a click there is the card's");

		// saved
		OStack st = HZ.stack();
		st.changed = true;
		check(st.saveXML != null ? st.saveXML.saveStackNow() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "the rect of camera3D \"Mini\"").equals(l + "," + t + "," + r + "," + b) && fn(sim, "the layer of camera3D \"Mini\"").equals("1"), "kept after opening again");
		check(red(pixel(sim, mx, my)), "the minimap after opening again");
		msg(sim, "set the rect of camera3D \"Main\" to empty");
		check(fn(sim, "the rect of camera3D \"Main\"").isEmpty(), "empty: the whole card again");
		System.out.println("Scene3DCameraViewTest ok");
	}
}
