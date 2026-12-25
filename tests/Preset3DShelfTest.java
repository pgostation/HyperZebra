import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javax.swing.*;

/**
 * The 3D modeler in the desktop app's windows (3D-MODELER-SPEC-ja.md §9): Objects ▸ 3D Presets… opens the shelf; its tabs
 * and pictures; a sky button sets the card's sky; a preset button puts a model in the card's 3D space and starts editing it;
 * the info window's fields for a preset (a number changes the recipe), Variations… (six takes, a click takes one), and Draw on
 * the Ground (a path drawn by clicks in the card window). -Dhz.render3d.out=folder writes pictures of the windows.
 */
public class Preset3DShelfTest {
	static int checks;
	static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

	static java.util.List<Component> all(Container c) {
		java.util.List<Component> out = new java.util.ArrayList<>();
		for (Component x : c.getComponents()) { out.add(x); if (x instanceof Container k) out.addAll(all(k)); }
		return out;
	}
	static JButton button(Container c, String text) {
		for (Component x : all(c)) if (x instanceof JButton b && text.equals(b.getText())) return b;
		throw new AssertionError("no button " + text);
	}
	static JSpinner spinner(Container c, String name) {
		for (Component x : all(c)) if (x instanceof JSpinner s && name.equals(s.getAccessibleContext().getAccessibleName())) return s;
		throw new AssertionError("no spinner " + name);
	}
	static void picture(Component c, String name) throws Exception {
		String dir = System.getProperty("hz.render3d.out");
		if (dir == null) return;
		if (c.getWidth() <= 0) { c.setSize(c.getPreferredSize()); }
		c.doLayout();
		for (Component x : all((Container) c)) x.doLayout();
		BufferedImage img = new BufferedImage(Math.max(1, c.getWidth()), Math.max(1, c.getHeight()), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics(); c.printAll(g); g.dispose();
		javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
	}
	/** Lets the Swing work queued so far (the shelf's pictures) finish */
	static void settle(int ms) throws Exception {
		long end = System.currentTimeMillis() + ms;
		while (System.currentTimeMillis() < end) {
			SwingUtilities.invokeAndWait(() -> {});
			Thread.sleep(50);
		}
	}

	static PCARD frame;

	static void setUp() throws Exception {
		frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
		File folder = Files.createTempDirectory("preset3d-shelf-test").toFile();
		frame.stack.file = new File(folder, "_stack.xml");
		frame.stack.width = 480; frame.stack.height = 320;
		OCard card = AuthoringUndoTest.setup(frame.stack);
		frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		frame.mainPane.setPreferredSize(new Dimension(480 * (int) PCARD.scale(), 320 * (int) PCARD.scale()));
		frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		OCard.reloadCurrentCard();
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { setUp(); } catch (Exception e) { throw new RuntimeException(e); } });
			OCard card = frame.stack.curCard;

			// ---- Objects ▸ 3D Presets…: the shelf
			SwingUtilities.invokeAndWait(() -> {
				check(GMenu.searchMenuItem(frame.menu.mb, "Objects", "3D Presets…") != null, "Objects has 3D Presets…");
				try { GMenuBrowse.doMenu("3D Presets…"); } catch (xTalkException e) { throw new RuntimeException(e); }
			});
			Preset3DShelf[] shelf = {null};
			SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) if (w instanceof Preset3DShelf s && s.isVisible()) shelf[0] = s; });
			check(shelf[0] != null, "the shelf is open");
			JTabbedPane tabs = null;
			for (Component x : all(shelf[0].getContentPane())) if (x instanceof JTabbedPane t) tabs = t;
			check(tabs != null && tabs.getTabCount() == 3, "three tabs: background, main things, decoration");
			settle(6000); // (the pictures are drawn in the background the first time)
			JTabbedPane tp = tabs;
			for (int t = 0; t < 3; t++) {
				int k = t;
				SwingUtilities.invokeAndWait(() -> tp.setSelectedIndex(k));
				settle(1500);
				picture(shelf[0].getContentPane(), "shelf-" + (t + 1));
			}
			SwingUtilities.invokeAndWait(() -> tp.setSelectedIndex(0));
			// every preset has a button with a picture
			int presets = 0, pictured = 0;
			for (Component x : all(shelf[0].getContentPane())) if (x instanceof JButton b && b.getIcon() != null) {
				presets++;
				javax.swing.ImageIcon ic = (javax.swing.ImageIcon) b.getIcon();
				BufferedImage img = (BufferedImage) ic.getImage();
				boolean any = false;
				for (int y = 0; y < img.getHeight() && !any; y += 4) for (int xx = 0; xx < img.getWidth(); xx += 4) if ((img.getRGB(xx, y) >>> 24) != 0) { any = true; break; }
				if (any) pictured++;
			}
			check(presets == Presets3D.list().size(), "a button for each preset: " + presets + " of " + Presets3D.list().size());
			check(pictured == presets, "each with its picture drawn: " + pictured + " of " + presets);

			// a sky button sets the card's sky
			SwingUtilities.invokeAndWait(() -> button(shelf[0].getContentPane(), "Clear Day").doClick());
			check(Scene3DWorld.property(card, "sky3d").startsWith("day@1 sunheight 45"), "Clear Day sets the sky: " + Scene3DWorld.property(card, "sky3d"));

			// a preset button puts it in the card's 3D space and starts editing it
			SwingUtilities.invokeAndWait(() -> button(shelf[0].getContentPane(), "Room With Door and Windows").doClick());
			Scene3DPart world = Scene3DWorld.of(card, false);
			ONode3D room = null;
			for (ONode3D n : world.nodes) if (n.recipe.startsWith("room/openings")) room = n;
			check(room != null && room.children().size() > 5, "the room with its parts");
			check(Scene3DCardEdit.active() && Scene3DCardEdit.view().ed.chosen == room, "editing it in the card window");
			ONode3D r = room;
			SwingUtilities.invokeAndWait(() -> { try { frame.mainPane.setSize(frame.mainPane.getPreferredSize()); picture(frame.mainPane, "card-room"); } catch (Exception e) { throw new RuntimeException(e); } });
			SwingUtilities.invokeAndWait(() -> Scene3DCardEdit.stop());

			// a main thing stands on the floor, seen whole by the card's camera (it went 3 m ahead at about the camera's height:
			// a metre up in the air, and a car filled the card)
			SwingUtilities.invokeAndWait(() -> button(shelf[0].getContentPane(), "Car").doClick());
			ONode3D car = null;
			for (ONode3D n : world.nodes) if (n.recipe.startsWith("vehicle/car")) car = n;
			check(car != null, "a car");
			float[] cb = Scene3DPresets.worldBounds(car);
			check(Math.abs(cb[1]) < 0.05f, "the car on the floor: " + cb[1]);
			Render3DScene.Camera cc = world.scene().camera;
			int cw = frame.stack.width, ch = frame.stack.height;
			float x1 = cw, x2 = 0;
			for (int k = 0; k < 8; k++) {
				float[] p = Pick3D.project(cc, (k & 1) == 0 ? cb[0] : cb[3], (k & 2) == 0 ? cb[1] : cb[4], (k & 4) == 0 ? cb[2] : cb[5], cw, ch);
				check(p != null && p[0] >= 0 && p[0] <= cw && p[1] >= 0 && p[1] <= ch, "the car's corner in the card's view: " + (p == null ? "behind" : p[0] + "," + p[1]));
				x1 = Math.min(x1, p[0]); x2 = Math.max(x2, p[0]);
			}
			check(x2 - x1 > cw * 0.15f, "big enough to see: " + (x2 - x1));
			ONode3D theCar = car;
			SwingUtilities.invokeAndWait(() -> { Scene3DCardEdit.stop(); world.removeNode(theCar); });

			// ---- the info window: a preset's fields, Variations…
			Scene3DInfoPanel[] info = {null};
			SwingUtilities.invokeAndWait(() -> {
				Scene3DInfoPanel p = new Scene3DInfoPanel(world.shape);
				JList<?> list = null;
				for (Component x : all(p)) if (x instanceof JList<?> l) list = l;
				list.setSelectedValue(r, true);
				info[0] = p;
			});
			SwingUtilities.invokeAndWait(() -> {
				try { info[0].setSize(820, 900); picture(info[0], "info-room"); } catch (Exception e) { throw new RuntimeException(e); }
				JSpinner width = spinner(info[0], "Width:");
				width.setValue(7.0);
				check(r.recipe.contains("width 7,"), "Width writes the recipe: " + r.recipe);
				button(info[0], "Variations…").doClick();
			});
			settle(1500);
			JDialog[] takes = {null};
			SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) if (w instanceof JDialog d && d.isVisible() && "Variations".equals(d.getTitle())) takes[0] = d; });
			check(takes[0] != null, "the Variations window");
			String before = r.recipe;
			SwingUtilities.invokeAndWait(() -> {
				try { picture(takes[0].getContentPane(), "variations"); } catch (Exception e) { throw new RuntimeException(e); }
				int count = 0;
				JButton first = null;
				for (Component x : all(takes[0].getContentPane())) if (x instanceof JButton b && b.getIcon() != null) { count++; if (first == null) first = b; }
				check(count == 6, "six takes: " + count);
				first.doClick();
			});
			check(!r.recipe.equals(before) && r.recipe.endsWith(" seed 2"), "a take is taken: " + r.recipe);

			// ---- Draw on the Ground: a footpath by clicks in the card window
			SwingUtilities.invokeAndWait(() -> button(shelf[0].getContentPane(), "Flat Ground").doClick());
			SwingUtilities.invokeAndWait(() -> Scene3DCardEdit.stop());
			SwingUtilities.invokeAndWait(() -> tp.setSelectedIndex(2));
			settle(300);
			SwingUtilities.invokeAndWait(() -> button(shelf[0].getContentPane(), "Footpath").doClick());
			ONode3D path = null;
			for (ONode3D n : world.nodes) if (n.recipe.startsWith("road/path")) path = n;
			check(path != null, "a footpath");
			ONode3D pn = path;
			String[] drawnBefore = {path.property("path3d")};
			SwingUtilities.invokeAndWait(() -> Scene3DCardEdit.stop());
			SwingUtilities.invokeAndWait(() -> {
				Scene3DInfoPanel p = new Scene3DInfoPanel(world.shape);
				JList<?> list = null;
				for (Component x : all(p)) if (x instanceof JList<?> l) list = l;
				list.setSelectedValue(pn, true);
				button(p, "Draw on the Ground").doClick();
			});
			check(Scene3DCardEdit.active() && Scene3DCardEdit.view().ed.pathOf == path, "drawing the path in the card window");
			Scene3DEditView v = Scene3DCardEdit.view();
			SwingUtilities.invokeAndWait(() -> {
				v.setSize(480, 320);
				v.ed.width = 480; v.ed.height = 320;
				v.camera();
				float[][] pts = {{-3, 0, 2}, {3, 0, 2}, {3, 0, -2}};
				for (float[] q : pts) { float[] s = v.screen(q[0], q[1], q[2]); v.press(Math.round(s[0]), Math.round(s[1]), false, false); v.release(); }
				try { picture(frame.mainPane, "card-path"); } catch (Exception e) { throw new RuntimeException(e); }
				v.ed.key('\n', false);
			});
			check(v.ed.pathOf == null, "Return ends the path");
			String drawn = path.property("path3d");
			check(drawn.split("\n").length >= 3, "the path drawn: " + drawn);
			// the clicks of a path are one step to undo
			SwingUtilities.invokeAndWait(() -> { try { GMenuBrowse.doMenu("Undo"); } catch (Exception e) { throw new RuntimeException(e); } });
			ONode3D undone = null;
			for (ONode3D n : Scene3DWorld.of(card, false).nodes) if (n.recipe.startsWith("road/path")) undone = n;
			check(undone != null && undone.property("path3d").equals(drawnBefore[0]), "one Undo takes the whole path back: " + (undone == null ? null : undone.property("path3d")));
			check(Scene3DCardEdit.active(), "still editing");
			SwingUtilities.invokeAndWait(() -> { try { GMenuBrowse.doMenu("Redo"); } catch (Exception e) { throw new RuntimeException(e); } });
			ONode3D redone = null;
			for (ONode3D n : Scene3DWorld.of(card, false).nodes) if (n.recipe.startsWith("road/path")) redone = n;
			check(redone != null && redone.property("path3d").equals(drawn), "Redo: the path again");
			SwingUtilities.invokeAndWait(() -> Scene3DCardEdit.stop());
			System.out.println("Preset3DShelfTest ok (" + checks + " checks)");
		} catch (Throwable e) {
			e.printStackTrace();
			System.exit(1);
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
		}
		System.exit(0);
	}
}
