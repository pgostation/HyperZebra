import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Editing the card's 3D space in the browser player (3D-BASIC-SPEC-ja.md §10, 0.5, HzEdit3D): Objects ▸ New Model 3D puts a
 * model in front of the card's camera and starts editing with it chosen (the orange frame over the card); dragging its X
 * arrow moves it along X; while editing a click sends no messages; Option-drag orbits the editor's own camera (the card's
 * camera stays), the card's own drawing of the space left out meanwhile, Objects ▸ View Through Card Camera goes back; R is the
 * size mode; Esc ends it, and clicks reach the card again.
 */
public class Scene3DBrowserEditTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static String script(String... lines) { return "\"" + String.join("\" & return & \"", lines) + "\""; }
	private static void menu(PlayerSim sim, String item) {
		String text = "Objects\n" + item;
		sim.typed = text;
		sim.events.add(new int[]{PlayerHost.MENU, 0, 0, 0, 0, 0, text.length()});
		sim.turns(10);
	}
	private static void drag(PlayerSim sim, int[] a, int[] b, int mods) {
		sim.mods = mods;
		sim.mouseX = a[0]; sim.mouseY = a[1]; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, a[0], a[1], mods, 0, 0, 1});
		sim.turns(2);
		for (int i = 1; i <= 5; i++) {
			int x = a[0] + (b[0] - a[0]) * i / 5, y = a[1] + (b[1] - a[1]) * i / 5;
			sim.mouseX = x; sim.mouseY = y;
			sim.events.add(new int[]{PlayerHost.MOVE, x, y, mods, 0, 0, 0});
			sim.turns(1);
		}
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, b[0], b[1], mods, 0, 0, 1});
		sim.turns(3);
		sim.mods = 0;
	}

	/** The card as CardRenderer draws it, without what goes over it (the editor's picture and handles) */
	private static java.awt.image.BufferedImage cardPicture(OStack st) {
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(st.width, st.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		CardRenderer.draw(new Java2DGfx(img), st);
		return img;
	}
	private static boolean same(java.awt.image.BufferedImage a, java.awt.image.BufferedImage b) {
		for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) if (a.getRGB(x, y) != b.getRGB(x, y)) return false;
		return true;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-browser-edit3d");
		Path folder = dir.resolve("Edit.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "set the script of this card to " + script("on mouseUp", "set the uHit of this card to card1", "end mouseUp"));
		CorePlayerTest.msg(sim, "set the uHit of this card to none");

		menu(sim, "New Model 3D");
		Scene3DEditor ed = HzEdit3D.editor();
		check(ed != null, "editing started");
		ONode3D model = ed.chosen;
		check(model != null && model.name.equals("Model") && model.inWorld(), "a model on the card, chosen: " + (model == null ? null : model.name));
		sim.turns(3);
		int frame = sim.image.getRGB(2, 2);
		check((frame >> 16 & 255) > 180 && (frame >> 8 & 255) > 100 && (frame & 255) < 120, "the orange frame over the card: " + Integer.toHexString(frame));

		// the X arrow dragged along itself
		float[] start = model.position.clone();
		ed.camera();
		float len = ed.handleLength();
		float[] o = ed.screen(start[0], start[1], start[2]), e = ed.screen(start[0] + len * 0.85f, start[1], start[2]);
		check(ed.handleAt(Math.round(e[0]), Math.round(e[1])) == 0, "the X arrow is there");
		double dx = e[0] - o[0], dy = e[1] - o[1], l = Math.hypot(dx, dy);
		int[] a = {Math.round(e[0]), Math.round(e[1])}, b = {(int) Math.round(e[0] + dx / l * 60), (int) Math.round(e[1] + dy / l * 60)};
		drag(sim, a, b, 0);
		check(model.position[0] > start[0] + 0.1f && Math.abs(model.position[2] - start[2]) < 1e-4, "moved along X: " + java.util.Arrays.toString(model.position));
		check(fn(sim, "the uHit of this card").equals("none"), "the press sent no message");

		// orbiting: the editor's camera only
		Render3DScene.Camera card = Scene3DWorld.of(HZ.stack().curCard, false).scene().camera;
		float[] cardCam = card.position.clone();
		float yaw = ed.yaw;
		drag(sim, new int[]{100, 200}, new int[]{160, 200}, PlayerHost.OPTION);
		check(!ed.throughCamera && ed.yaw != yaw, "Option-drag orbits the editor's camera");
		check(java.util.Arrays.equals(cardCam, Scene3DWorld.of(HZ.stack().curCard, false).scene().camera.position), "the card's camera stays");
		// the card's own drawing of the space is left out while the editor looks from a camera of its own: the editor's picture
		// over the card is the space (the card's, from the card's camera, showed under it: everything twice)
		OStack st = HZ.stack();
		check(!CardRenderer.composable(st), "not composed by the page while orbiting");
		java.awt.image.BufferedImage orbiting = cardPicture(st);
		// Objects ▸ View Through Card Camera: back to what the card shows
		menu(sim, "View Through Card Camera");
		check(ed.throughCamera, "View Through Card Camera: back to the card's camera");
		java.awt.image.BufferedImage through = cardPicture(st);
		model.setProperty("visible", "false");
		java.awt.image.BufferedImage without = cardPicture(st);
		model.setProperty("visible", "true");
		check(same(orbiting, without), "orbiting: the card drawn without its 3D (no second model under the editor's picture)");
		check(Scene3DPart.renderer() != null && !same(through, without), "through the card's camera: the card draws its 3D again");

		// New Camera 3D: where the card's camera is, which it becomes: the card shows the same (it went 3 m ahead); the
		// editing goes on with it chosen
		java.awt.image.BufferedImage beforeCamera = cardPicture(st);
		menu(sim, "New Camera 3D");
		check(HzEdit3D.editor() == ed && ed.chosen != null && ed.chosen.kind == ONode3D.CAMERA, "New Camera 3D: chosen, the editing goes on");
		check(same(beforeCamera, cardPicture(st)), "the card's view did not jump");

		// keys
		sim.key('R', 'r');
		check(ed.mode == Scene3DEditor.SIZE, "R: size");
		sim.key(27, 27);
		check(HzEdit3D.editor() == null, "Esc ends it");
		sim.click(20, 300);
		check(fn(sim, "the uHit of this card").equals("card1"), "clicks reach the card again");

		// Edit 3D Space starts it again; another card ends it
		menu(sim, "Edit 3D Space");
		check(HzEdit3D.editor() != null, "Edit 3D Space starts it");
		CorePlayerTest.msg(sim, "go prev");
		check(HzEdit3D.editor() == null, "another card ends it");
		System.out.println("Scene3DBrowserEditTest ok");
	}
}
