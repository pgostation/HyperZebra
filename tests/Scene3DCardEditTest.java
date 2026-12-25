import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javax.swing.*;

/**
 * Editing the card's 3D space in the card window (3D-BASIC-SPEC-ja.md §10, 0.5): Objects ▸ New Model 3D puts a model on the
 * card itself (no scene3D part) in front of the card's camera and starts editing over the card with it chosen; the card
 * window draws it over the background's picture; its handle drags it; Esc ends; New Camera 3D / New Light 3D; a glTF file
 * dropped where there is no scene3D part goes into the card's space standing on the floor. The button tool stops the 3D
 * (GameClock) and its press on a model chooses it in the editor.
 * <p>
 * The editing's own Undo: each drag, arrow run, paste, delete and inspector field is one step, and the editing goes on after
 * Undo and Redo with the thing chosen; Edit ▸ Cut, Copy, Paste, Delete and the Delete key and arrows act on the chosen node;
 * the new model stands on the ground seen whole; F and the wheel work at once (the editor's camera starts where the card's is);
 * Objects ▸ View Through Card Camera goes back to what the card shows. A new camera goes where the view is looked from (the first
 * becomes the card's: no jump) and the part tree says which is the card's; size handles go along the model's own axes; a click
 * chooses the outermost model, again one further in.
 */
public class Scene3DCardEditTest {
	static int checks;
	static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

	static int[] at(Scene3DEditView v, float[] w) {
		v.camera();
		float[] p = v.screen(w[0], w[1], w[2]);
		check(p != null, "in view: " + java.util.Arrays.toString(w));
		return new int[]{Math.round(p[0]), Math.round(p[1])};
	}

	/** A key pressed in the view (its listeners: the test has no keyboard focus to go by) */
	static void key(Scene3DEditView v, int code, int modifiers) {
		java.awt.event.KeyEvent e = new java.awt.event.KeyEvent(v, java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(), modifiers, code,
			code == java.awt.event.KeyEvent.VK_BACK_SPACE ? '\b' : java.awt.event.KeyEvent.CHAR_UNDEFINED);
		for (java.awt.event.KeyListener l : v.getKeyListeners()) l.keyPressed(e);
	}
	static boolean near(float[] p, float x, float y, float z) {
		return Math.abs(p[0] - x) < 1e-3 && Math.abs(p[1] - y) < 1e-3 && Math.abs(p[2] - z) < 1e-3;
	}
	static java.util.List<JSpinner> spinners(Container c, java.util.List<JSpinner> into) {
		for (Component k : c.getComponents()) {
			if (k instanceof JSpinner s) into.add(s);
			if (k instanceof Container cc) spinners(cc, into);
		}
		return into;
	}

	static void run() throws Exception {
		PCARD frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
		File folder = Files.createTempDirectory("scene3d-card-edit-test").toFile();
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
		card = frame.stack.curCard;

		// ---- Objects ▸ New Model 3D
		for (String name : new String[]{"New Model 3D", "New Camera 3D", "New Light 3D", "Edit 3D Space"})
			check(GMenu.searchMenuItem(frame.menu.mb, "Objects", name) != null, "Objects has " + name);
		GMenuBrowse.doMenu("New Model 3D");
		Scene3DPart world = Scene3DWorld.of(card, false);
		check(world != null && world.nodes.size() == 1 && world.nodes.get(0).name.equals("Model"), "a model on the card itself");
		check(card.shapeList.isEmpty(), "no scene3D part was made");
		ONode3D model = world.nodes.get(0);
		check(Scene3DCardEdit.active() && Scene3DCardEdit.view().ed.chosen == model, "editing over the card, the new model chosen");
		Scene3DEditView v = Scene3DCardEdit.view();
		check(v.getParent() == frame.mainPane && frame.mainPane.getComponentZOrder(v) == 0, "the edit view is over everything on the card");
		check(v.ed.throughCamera, "it sees through the card's camera");
		check(world.shape.view != null && world.shape.view.getParent() == frame.mainPane, "the card window has the 3D space's view");
		check(frame.mainPane.getComponentZOrder(world.shape.view) < frame.mainPane.getComponentZOrder(card.bg.label), "in front of the background's picture");

		// a handle drag moves it (the X arrow)
		v.setSize(480, 320);
		float[] start = model.position.clone();
		float len = v.handleLength();
		int[] o = at(v, start), e = at(v, new float[]{start[0] + len * 0.85f, start[1], start[2]});
		check(v.handleAt(e[0], e[1]) == 0, "the X arrow is there");
		double dx = e[0] - o[0], dy = e[1] - o[1], l = Math.hypot(dx, dy);
		v.press(e[0], e[1], false, false);
		v.drag((int) Math.round(e[0] + dx / l * 60), (int) Math.round(e[1] + dy / l * 60), false);
		v.release();
		check(model.position[0] > start[0] + 0.1f && Math.abs(model.position[2] - start[2]) < 1e-4, "dragged along X: " + java.util.Arrays.toString(model.position));
		check(card.changed, "the card is changed");
		float[] moved = model.position.clone();

		// Undo while editing: the drag is a step of its own (not the model's making as well), the editing goes on with the
		// model, made again, still chosen; the next Undo takes the model away; Redo twice puts both back
		GMenuBrowse.doMenu("Undo");
		check(Scene3DCardEdit.active(), "Undo: the editing goes on");
		world = Scene3DWorld.of(card, false);
		check(world.nodes.size() == 1, "Undo takes back the drag only: " + world.nodes.size());
		model = world.nodes.get(0);
		check(java.util.Arrays.equals(model.position, start), "back where it was made: " + java.util.Arrays.toString(model.position));
		check(Scene3DCardEdit.view().ed.chosen == model && Scene3DCardEdit.view().ed.part == world, "the model of the space as it is now chosen");
		check(Scene3DCardEdit.view().ed.throughCamera, "still through the card's camera");
		GMenuBrowse.doMenu("Undo");
		world = Scene3DWorld.of(card, false);
		check(world == null || world.nodes.isEmpty(), "the next Undo: no model");
		check(Scene3DCardEdit.active() && Scene3DCardEdit.chosen() == null, "editing, nothing chosen");
		GMenuBrowse.doMenu("Redo"); GMenuBrowse.doMenu("Redo");
		world = Scene3DWorld.of(card, false);
		model = world.nodes.get(0);
		check(java.util.Arrays.equals(model.position, moved) && Scene3DCardEdit.chosen() == model, "Redo twice: made and dragged again");
		v = Scene3DCardEdit.view();
		v.setSize(480, 320);

		// the new model stands on the ground, seen whole by the card's camera
		float[] b = Scene3DPresets.worldBounds(model);
		check(Math.abs(b[1]) < 1e-3, "on the ground: " + b[1]);
		Render3DScene.Camera cardCam = world.scene().camera;
		for (int k = 0; k < 8; k++) {
			float[] p = Pick3D.project(cardCam, (k & 1) == 0 ? b[0] : b[3], (k & 2) == 0 ? b[1] : b[4], (k & 4) == 0 ? b[2] : b[5], 480, 320);
			check(p != null && p[0] >= 0 && p[0] <= 480 && p[1] >= 0 && p[1] <= 320, "a corner in the card's view: " + (p == null ? "behind" : p[0] + "," + p[1]));
		}

		// the arrows: 10 cm across the view (the card's camera looks along -z: across is x), Option-↑ up; the arrows in a row
		// are one step to undo
		float[] at = model.position.clone();
		key(v, java.awt.event.KeyEvent.VK_LEFT, 0);
		key(v, java.awt.event.KeyEvent.VK_LEFT, 0);
		key(v, java.awt.event.KeyEvent.VK_UP, java.awt.event.InputEvent.ALT_DOWN_MASK);
		check(near(model.position, at[0] - 0.2f, at[1] + 0.1f, at[2]), "← ← Option-↑: " + java.util.Arrays.toString(model.position));
		key(v, java.awt.event.KeyEvent.VK_RIGHT, java.awt.event.InputEvent.SHIFT_DOWN_MASK);
		check(near(model.position, at[0] + 0.8f, at[1] + 0.1f, at[2]), "Shift-→: 1 m");
		key(v, java.awt.event.KeyEvent.VK_UP, 0);
		check(model.position[2] < at[2] - 0.05f, "↑: into the view (-z)");
		GMenuBrowse.doMenu("Undo");
		model = Scene3DWorld.of(card, false).nodes.get(0);
		check(java.util.Arrays.equals(model.position, at), "one Undo takes back the arrows in a row: " + java.util.Arrays.toString(model.position));
		GMenuBrowse.doMenu("Redo");
		model = Scene3DWorld.of(card, false).nodes.get(0);
		v = Scene3DCardEdit.view(); v.setSize(480, 320);

		// Edit ▸ Copy, Paste: a copy beside it, chosen; Edit ▸ Delete and the Delete key delete; each is one step
		GMenuBrowse.doMenu("Copy");
		GMenuBrowse.doMenu("Paste");
		world = Scene3DWorld.of(card, false);
		check(world.nodes.size() == 2, "Paste: a second model");
		ONode3D copy = Scene3DCardEdit.chosen();
		check(copy != null && copy != model && copy.name.equals("Model 2"), "the copy chosen, named Model 2: " + (copy == null ? null : copy.name));
		check(Math.abs(copy.position[0] - model.position[0] - 0.5f) < 1e-4 && copy.position[2] == model.position[2], "beside it");
		GMenuBrowse.doMenu("Delete");
		check(world.nodes.size() == 1 && Scene3DCardEdit.chosen() == null, "Edit ▸ Delete deletes the copy");
		GMenuBrowse.doMenu("Undo");
		world = Scene3DWorld.of(card, false);
		check(world.nodes.size() == 2 && Scene3DCardEdit.chosen() != null && Scene3DCardEdit.chosen().name.equals("Model 2"), "Undo: the copy back, chosen");
		GMenuBrowse.doMenu("Undo");
		world = Scene3DWorld.of(card, false);
		check(world.nodes.size() == 1, "Undo: no paste");
		model = world.nodes.get(0);
		Scene3DCardEdit.choose(model);
		GMenuBrowse.doMenu("Cut");
		check(Scene3DWorld.of(card, false).nodes.isEmpty(), "Cut takes it away");
		GMenuBrowse.doMenu("Paste");
		world = Scene3DWorld.of(card, false);
		check(world.nodes.size() == 1 && world.nodes.get(0).name.equals("Model") && java.util.Arrays.equals(world.nodes.get(0).position, model.position),
			"Paste after Cut: where it was, its name");
		model = world.nodes.get(0);
		v = Scene3DCardEdit.view(); v.setSize(480, 320);
		key(v, java.awt.event.KeyEvent.VK_BACK_SPACE, 0);
		check(Scene3DWorld.of(card, false).nodes.isEmpty(), "Backspace deletes it");
		GMenuBrowse.doMenu("Undo");
		world = Scene3DWorld.of(card, false);
		model = world.nodes.get(0);
		check(Scene3DCardEdit.chosen() == model, "Undo: back, chosen");
		v = Scene3DCardEdit.view(); v.setSize(480, 320);

		// the inspector: a field's changes in a row are one step, another field's another
		JComponent inspector = Scene3DInfoPanel.inspector(world.shape, model, Scene3DCardEdit::changedBeside);
		JSpinner posX = null, sx = null;
		for (JSpinner s : spinners(inspector, new java.util.ArrayList<>())) {
			if ("position x".equals(s.getAccessibleContext().getAccessibleName())) posX = s;
			if ("scale x".equals(s.getAccessibleContext().getAccessibleName())) sx = s;
		}
		check(posX != null && sx != null, "the inspector's position and scale");
		float x0 = model.position[0];
		posX.setValue(2.0); posX.setValue(3.0);
		sx.setValue(2.0);
		check(model.position[0] == 3f && model.scale[0] == 2f, "the inspector sets them");
		GMenuBrowse.doMenu("Undo");
		model = Scene3DWorld.of(card, false).nodes.get(0);
		check(model.scale[0] == 1f && model.position[0] == 3f, "Undo: the scale only");
		GMenuBrowse.doMenu("Undo");
		model = Scene3DWorld.of(card, false).nodes.get(0);
		check(model.position[0] == x0, "Undo: the position's changes together");
		v = Scene3DCardEdit.view(); v.setSize(480, 320);

		// F and the wheel at once: the editor's camera starts where the card's is (no jump), then moves; the card's stays
		check(v.ed.throughCamera, "through the card's camera");
		float[] seen = v.camera().position.clone(), seenRot = v.camera().rotation.clone();
		v.ed.wheel(-3);
		check(!v.ed.throughCamera, "the wheel: the editor's camera");
		float[] closer = v.camera().position;
		float[] f = Math3D.rotate(seenRot, new float[]{0, 0, -1});
		double d = (closer[0] - seen[0]) * f[0] + (closer[1] - seen[1]) * f[1] + (closer[2] - seen[2]) * f[2];
		check(d > 0.1, "the wheel moves it in along the card camera's view: " + d);
		check(java.util.Arrays.equals(Scene3DWorld.of(card, false).scene().camera.position, seen), "the card's camera stays");
		// Objects ▸ View Through Card Camera: back to what the card shows (checked while it shows that)
		GMenu.updateAuthoringMenus();
		JMenuItem through = GMenu.searchMenuItem(frame.menu.mb, "Objects", "View Through Card Camera");
		check(through instanceof JCheckBoxMenuItem && through.isEnabled() && !through.isSelected(), "View Through Card Camera: on, not checked after the wheel");
		OShape space = Scene3DWorld.of(card, false).shape;
		check(space.view != null && !space.view.isVisible(), "the card's own 3D hidden under the editor's camera (not everything twice)");
		GMenuBrowse.doMenu("View Through Card Camera");
		check(v.ed.throughCamera && java.util.Arrays.equals(v.camera().position, seen), "back to the card's camera");
		check(space.view.isVisible(), "the card's own 3D shown again");
		GMenu.updateAuthoringMenus();
		check(through.isSelected(), "checked");
		v.ed.wheel(-3);
		check(!v.ed.throughCamera && v.camera().position[2] < seen[2] - 0.1f, "the wheel again: from the card's camera again");
		Scene3DCardEdit.stop();
		check(space.view.isVisible(), "the editing ended under the editor's camera: the card's own 3D shown again");
		Scene3DCardEdit.start(model);
		v = Scene3DCardEdit.view(); v.setSize(480, 320);
		check(v.ed.throughCamera, "started again: through the card's camera");
		Scene3DCardEdit.stop(); Scene3DCardEdit.start(model);
		v = Scene3DCardEdit.view(); v.setSize(480, 320);
		v.frameChosen();
		check(!v.ed.throughCamera && !java.util.Arrays.equals(v.camera().position, seen), "F frames it at once");
		Scene3DCardEdit.stop(); Scene3DCardEdit.start(model);
		v = Scene3DCardEdit.view(); v.setSize(480, 320);
		float[] e0 = v.camera().position.clone();
		v.ed.leaveCameraView();
		float[] e1 = v.camera().position;
		check(Math.abs(e0[0] - e1[0]) + Math.abs(e0[1] - e1[1]) + Math.abs(e0[2] - e1[2]) < 1e-3, "the editor's camera starts where the card's is: "
			+ java.util.Arrays.toString(e0) + " " + java.util.Arrays.toString(e1));
		Scene3DCardEdit.stop(); Scene3DCardEdit.start(model);
		v = Scene3DCardEdit.view(); v.setSize(480, 320);
		world = Scene3DWorld.of(card, false); // (the space as the Undo steps above made it again)

		// Esc ends it; the card window still draws the model
		v.ed.onClose.run();
		check(!Scene3DCardEdit.active() && v.getParent() == null, "Esc ends the editing");
		GMenu.updateAuthoringMenus();
		check(!GMenu.searchMenuItem(frame.menu.mb, "Objects", "View Through Card Camera").isEnabled(), "View Through Card Camera: off when not editing");
		frame.mainPane.setSize(frame.mainPane.getPreferredSize());
		BufferedImage img = new BufferedImage(frame.mainPane.getWidth(), frame.mainPane.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics(); frame.mainPane.printAll(g); g.dispose();
		float[] sp = Pick3D.project(world.scene().camera, model.position[0], model.position[1], model.position[2], 480, 320);
		check(sp != null, "the model is in the card's view");
		int px = img.getRGB((int) (sp[0] * PCARD.scale()), (int) (sp[1] * PCARD.scale())) & 0xffffff;
		if (Scene3DPart.renderer() != null) check(px != 0xffffff, "drawn in the card window: " + Integer.toHexString(px));

		// the button tool: the 3D clock stands still (HyperCard runs nothing while a part tool is chosen); a press on the model
		// chooses it in the 3D editor (PartToolSwitch.choose3D), which keeps it still too; Esc lets it run again
		check(!GameClock.editing(), "browsing: the 3D runs");
		TBButtonListener.ChangeTool("Button", null);
		check(GameClock.editing(), "the button tool: the 3D stands still");
		java.awt.event.MouseEvent press = new java.awt.event.MouseEvent(frame.mainPane, java.awt.event.MouseEvent.MOUSE_PRESSED, 0,
			java.awt.event.InputEvent.BUTTON1_DOWN_MASK, (int) (sp[0] * PCARD.scale()), (int) (sp[1] * PCARD.scale()), 1, false, java.awt.event.MouseEvent.BUTTON1);
		check(PartToolSwitch.redirect(press), "the button tool's press on the model is the 3D space's");
		check(Scene3DCardEdit.active() && Scene3DCardEdit.view().ed.chosen == model, "the model chosen in the 3D editor");
		check(AuthTool.tool == null, "the 3D editor took over from the button tool");
		check(GameClock.editing(), "editing the 3D space: still");
		Scene3DCardEdit.view().ed.onClose.run();
		check(!GameClock.editing(), "Esc: the 3D runs again");

		// a camera: where the card's camera is, which it becomes (the card's view does not jump: it went 3 m ahead), and the
		// part tree says which camera the card looks through
		check(world.camera() == null, "no camera yet: the card's own view");
		float[] cardAt = world.scene().camera.position.clone();
		GMenuBrowse.doMenu("New Camera 3D");
		ONode3D cam1 = world.find(ONode3D.CAMERA, "Camera", false);
		check(cam1 != null && world.camera() == cam1, "New Camera 3D: the card's camera");
		check(near(cam1.position, cardAt[0], cardAt[1], cardAt[2]), "where the card's view was: " + java.util.Arrays.toString(cam1.position) + " " + java.util.Arrays.toString(cardAt));
		check(near(world.scene().camera.position, cardAt[0], cardAt[1], cardAt[2]), "the card's view stays");
		java.lang.reflect.Method label3D = GIde.class.getDeclaredMethod("label3D", Object.class); label3D.setAccessible(true);
		check(((String) label3D.invoke(null, cam1)).endsWith("· the card's camera"), "the part tree says it is the card's camera: " + label3D.invoke(null, cam1));
		// another while the editor looks from its own camera: from there; the editing goes on, its view as it was
		Scene3DEditView cv = Scene3DCardEdit.view(); cv.setSize(480, 320);
		cv.ed.wheel(-3);
		float[] eye = cv.camera().position.clone();
		GMenuBrowse.doMenu("New Camera 3D");
		ONode3D cam2 = world.find(ONode3D.CAMERA, "Camera 2", false);
		check(cam2 != null && near(cam2.position, eye[0], eye[1], eye[2]), "a second camera where the editor looks from");
		check(Scene3DCardEdit.view() == cv && !cv.ed.throughCamera && cv.ed.chosen == cam2, "the editing goes on, its view kept, the new camera chosen");
		check(world.camera() == cam1 && !((String) label3D.invoke(null, cam2)).contains("card's camera"), "the card's camera is still the first");
		GMenuBrowse.doMenu("New Light 3D");
		check(Scene3DCardEdit.view() == cv && cv.ed.chosen.kind == ONode3D.LIGHT, "the light chosen");

		// sizing a turned model: the handles along its own axes, as its scale is: turned 90° about Y, its red handle points
		// along the world's Z, and pulling it makes the model wider, not deeper
		Scene3DCardEdit.choose(model);
		model.setProperty("rotation", "0,90,0");
		cv.ed.key('r', false);
		cv.ed.target = model.worldPosition(); cv.ed.distance = 5; cv.ed.yaw = 35; cv.ed.pitch = 25;
		float[] wp = model.worldPosition(), ax = Math3D.rotate(model.worldRotation(), new float[]{1, 0, 0});
		check(Math.abs(ax[2]) > 0.99f, "turned: its X along the world's Z");
		float hl = cv.handleLength() * 0.85f;
		int[] so = at(cv, wp), se = at(cv, new float[]{wp[0] + ax[0] * hl, wp[1] + ax[1] * hl, wp[2] + ax[2] * hl});
		check(cv.handleAt(se[0], se[1]) == 0, "the red size handle along the model's own X");
		int[] sw = at(cv, new float[]{wp[0] + hl, wp[1], wp[2]});
		check(cv.handleAt(sw[0], sw[1]) != 0, "not along the world's X");
		float[] s0 = model.scale.clone();
		double hx = se[0] - so[0], hy = se[1] - so[1], hn = Math.hypot(hx, hy);
		cv.press(se[0], se[1], false, false);
		cv.drag((int) Math.round(se[0] + hx / hn * 40), (int) Math.round(se[1] + hy / hn * 40), false);
		cv.release();
		check(model.scale[0] > s0[0] * 1.1f && model.scale[2] == s0[2] && model.scale[1] == s0[1], "wider, not deeper: " + java.util.Arrays.toString(model.scale));
		model.setProperty("scale", "1,1,1"); model.setProperty("rotation", "0,0,0");
		cv.ed.key('w', false);

		// a click on a model inside others chooses the outermost (the whole house, not a wall of its 2nd floor, which moved off
		// on its own); a click again one further in; with one inside chosen, a click on another beside it that one
		ONode3D house = Scene3DWorld.newNode(card, ONode3D.MODEL), floor1 = Scene3DWorld.newNode(card, ONode3D.MODEL);
		ONode3D floor2 = Scene3DWorld.newNode(card, ONode3D.MODEL), wall = Scene3DWorld.newNode(card, ONode3D.MODEL);
		house.name = "House"; floor1.name = "Floor 1"; floor2.name = "Floor 2"; wall.name = "Wall";
		float[] hp = {20, 0.25f, 0}; // (away from the rest)
		house.setWorldPosition(hp);
		floor1.setWorldPosition(new float[]{hp[0] - 1, hp[1], hp[2]});
		floor2.setWorldPosition(new float[]{hp[0], hp[1] + 1, hp[2]});
		wall.setWorldPosition(new float[]{hp[0] + 0.9f, hp[1] + 1.75f, hp[2]}); // (off the floor's handles)
		floor1.setParentNode(house); floor2.setParentNode(house); wall.setParentNode(floor2);
		cv.ed.target = new float[]{hp[0], hp[1] + 0.8f, hp[2]}; cv.ed.distance = 7; cv.ed.yaw = 0; cv.ed.pitch = 10;
		Scene3DCardEdit.choose(null);
		int[] onWall = at(cv, wall.worldPosition()), onFloor1 = at(cv, floor1.worldPosition());
		cv.press(onWall[0], onWall[1], false, false); cv.release();
		check(cv.ed.chosen == house, "a click on the wall chooses the whole house: " + (cv.ed.chosen == null ? null : cv.ed.chosen.name));
		cv.press(onWall[0], onWall[1], false, false); cv.release();
		check(cv.ed.chosen == floor2, "again: the floor the wall is on: " + cv.ed.chosen.name);
		cv.press(onWall[0], onWall[1], false, false); cv.release();
		check(cv.ed.chosen == wall, "again: the wall: " + cv.ed.chosen.name);
		Scene3DCardEdit.choose(floor2);
		cv.press(onFloor1[0], onFloor1[1], false, false); cv.release();
		check(cv.ed.chosen == floor1, "with a floor chosen, a click on the other floor: that one: " + cv.ed.chosen.name);
		Scene3DCardEdit.choose(house);
		Scene3DCardEdit.deleteChosen();
		check(world.find(ONode3D.MODEL, "Wall", false) == null && world.find(ONode3D.MODEL, "Floor 1", false) == null, "Delete: the house goes with all in it");
		check(world.find(ONode3D.CAMERA, "Camera", false) != null && world.find(ONode3D.LIGHT, "Light", false) != null, "New Camera 3D, New Light 3D");
		GMenuBrowse.doMenu("Edit 3D Space");
		check(!Scene3DCardEdit.active(), "the menu item again ends it");

		// the info window's part list: the card's 3D space after its parts, its nodes as a tree
		ONode3D lamp = world.find(ONode3D.LIGHT, "Light", false);
		lamp.setParentNode(model);
		java.util.List<PartNavigator.Row> rows = PartNavigator.rows();
		int head = -1, m = -1, lt = -1;
		for (int i = 0; i < rows.size(); i++) {
			PartNavigator.Row r = rows.get(i);
			if (r.object() == world.shape && r.heading()) head = i;
			if (r.object() == model) m = i;
			if (r.object() == lamp) lt = i;
		}
		check(head >= 0 && m > head && lt == m + 1, "the 3D space's heading, then the model with its light under it: " + head + " " + m + " " + lt);
		check(PartNavigator.label(rows.get(head)).equals("3D space"), "the heading: " + PartNavigator.label(rows.get(head)));
		check(PartNavigator.label(rows.get(m)).equals("model3D  “Model”"), "a node's line: " + PartNavigator.label(rows.get(m)));
		OButton sign = new OButton(card, 9); sign.name = "Sign"; sign.place3d = new Part3DPlace();
		check(PartNavigator.label(new PartNavigator.Row(sign, false)).contains("(in 3D)"), "a part put in the space says so");

		// a model file dropped where there is no scene3D part: into the card's space
		File glb = new File(folder, "Tri.glb");
		GltfTest.Made made = GltfTest.model(null, null);
		Files.write(glb.toPath(), GltfTest.glb(made.json, made.bin));
		boolean took = Scene3DInfoPanel.dropModels(java.util.List.of(glb), new Point((int) (240 * PCARD.scale()), (int) (260 * PCARD.scale())));
		check(took && world.find(ONode3D.MODEL, "Tri", false) != null, "the dropped file is a model of the card's space");
		check(Math.abs(world.find(ONode3D.MODEL, "Tri", false).position[1]) < 1.5f, "standing near the floor");
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
			System.out.println("Scene3DCardEditTest ok (" + checks + " checks)");
		} catch (Throwable e) {
			e.printStackTrace();
			System.exit(1);
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
		}
		System.exit(0);
	}
}
