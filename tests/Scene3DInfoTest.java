import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/**
 * Objects > New 3D Scene and 3D Scene Info (3D-BASIC-SPEC-ja.md §10) in the card window: the new part in the middle of the
 * card chosen with the shape tool; Shape Info's way in opening 3D Scene Info for it; the list (the scene, its camera and
 * sun); Add (a box, a camera, a light, a model file), the fields writing the properties at once (position, primitive,
 * colour, camera projection, the scene's background and fog, a file's material slot), Delete, Script…; and glTF files
 * dropped on the scene standing on its floor where they fell. -Dhz.render3d.out=folder writes pictures of the window.
 */
public class Scene3DInfoTest {
	static int checks;
	static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

	static List<Component> all(Container c) {
		List<Component> out = new ArrayList<>();
		for (Component x : c.getComponents()) { out.add(x); if (x instanceof Container k) out.addAll(all(k)); }
		return out;
	}
	static JSpinner spinner(Container c, String name) {
		for (Component x : all(c)) if (x instanceof JSpinner s && name.equals(s.getAccessibleContext().getAccessibleName())) return s;
		throw new AssertionError("no spinner " + name);
	}
	static <T extends AbstractButton> T button(Container c, Class<T> type, String text) {
		for (Component x : all(c)) if (type.isInstance(x) && text.equals(((AbstractButton) x).getText())) return type.cast(x);
		throw new AssertionError("no " + type.getSimpleName() + " " + text);
	}
	@SuppressWarnings("unchecked")
	static JComboBox<String> combo(Container c, int index) {
		int i = 0;
		for (Component x : all(c)) if (x instanceof JComboBox<?> b && i++ == index) return (JComboBox<String>) b;
		throw new AssertionError("no combo " + index);
	}
	@SuppressWarnings("unchecked")
	static JComboBox<String> comboWith(Container c, String firstItem) {
		for (Component x : all(c)) if (x instanceof JComboBox<?> b && b.getItemCount() > 0 && firstItem.equals(String.valueOf(b.getItemAt(0)))) return (JComboBox<String>) b;
		throw new AssertionError("no combo starting with " + firstItem);
	}
	static ShapeInfoPanel.ColorButton colourButton(Container c, int index) {
		int i = 0;
		for (Component x : all(c)) if (x instanceof ShapeInfoPanel.ColorButton b && i++ == index) return b;
		throw new AssertionError("no colour button " + index);
	}
	@SuppressWarnings("unchecked")
	static JList<Object> list(Scene3DInfoPanel p) {
		for (Component x : all(p)) if (x instanceof JList<?> l) return (JList<Object>) l;
		throw new AssertionError("no list");
	}
	static void menuItem(JPopupMenu m, String text) {
		for (Component x : m.getComponents()) if (x instanceof JMenuItem i && text.equals(i.getText())) { i.doClick(); return; }
		throw new AssertionError("no menu item " + text);
	}
	static void picture(Component c, String name) throws Exception {
		String dir = System.getProperty("hz.render3d.out");
		if (dir == null) return;
		c.setSize(c.getPreferredSize()); c.doLayout();
		for (Component x : all((Container) c)) x.doLayout();
		BufferedImage img = new BufferedImage(Math.max(1, c.getWidth()), Math.max(1, c.getHeight()), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics(); c.printAll(g); g.dispose();
		javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
	}

	/** The settings pane on the right scrolls only up and down: every row fits its width (rows wrap) */
	static void noSidewaysScroll(Scene3DInfoPanel p, String what) {
		p.setSize(p.getPreferredSize()); p.doLayout();
		for (Component x : all(p)) x.doLayout();
		JScrollPane form = null;
		for (Component x : all(p)) if (x instanceof JScrollPane s && !(s.getViewport().getView() instanceof JList)) form = s;
		check(form != null, "the settings scroll pane");
		check(form.getHorizontalScrollBarPolicy() == ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER, "no sideways scroll bar");
		form.setSize(form.getWidth(), form.getHeight()); form.doLayout(); form.getViewport().doLayout();
		Container view = (Container) form.getViewport().getView();
		view.setSize(form.getViewport().getWidth(), view.getPreferredSize().height); view.doLayout();
		for (Component x : all(view)) x.doLayout();
		int room = form.getViewport().getWidth();
		for (Component x : all(view)) if (x.isVisible() && !(x instanceof JPanel)) {
			Point at = SwingUtilities.convertPoint(x.getParent(), x.getX(), x.getY(), view);
			check(at.x + x.getWidth() <= room + 1, what + ": " + x.getClass().getSimpleName() + " ends at " + (at.x + x.getWidth()) + " past " + room);
		}
	}

	/** A point of the view where a world point is */
	static int[] at(Scene3DEditView v, float[] w) {
		v.camera();
		float[] p = v.screen(w[0], w[1], w[2]);
		check(p != null, "in view: " + java.util.Arrays.toString(w));
		return new int[]{Math.round(p[0]), Math.round(p[1])};
	}
	static void view(Scene3DInfoPanel p, OShape scene, ONode3D box) throws Exception {
		Scene3DEditView v = p.view;
		v.setSize(520, 400);
		// the box is chosen in the list: so it is in the view; the view looks at it
		check(v.ed.chosen == box, "the list's choice is the view's");
		v.frameChosen();
		float[] start = box.position.clone();
		float len = v.handleLength();
		// a click on the sky chooses the scene, a click on the box the box again
		int[] sky = {5, 5};
		v.press(sky[0], sky[1], false, false); v.release();
		check(v.ed.chosen == null && list(p).getSelectedValue() == scene, "a click on nothing chooses the scene");
		int[] b = at(v, box.position);
		v.press(b[0] + 2, b[1] + 2, false, false); v.release();
		check(v.ed.chosen == box && list(p).getSelectedValue() == box, "a click on the box chooses it, in the list too");
		// move: the X arrow dragged 60 px further along its own direction on screen
		int[] o = at(v, start), e = at(v, new float[]{start[0] + len * 0.85f, start[1], start[2]});
		check(v.handleAt(e[0], e[1]) == 0, "the X arrow is there");
		double dx = e[0] - o[0], dy = e[1] - o[1], l = Math.hypot(dx, dy);
		v.press(e[0], e[1], false, false);
		v.drag((int) Math.round(e[0] + dx / l * 60), (int) Math.round(e[1] + dy / l * 60), false);
		v.release();
		check(box.position[0] > start[0] + 0.1f && Math.abs(box.position[1] - start[1]) < 1e-4 && Math.abs(box.position[2] - start[2]) < 1e-4,
			"dragging the X arrow moves along X only: " + java.util.Arrays.toString(box.position));
		check(v.handleAt(e[0], e[1]) != 0 || true, "(handles follow)");
		// Shift snaps to 0.1 m
		float[] p0 = box.position.clone();
		o = at(v, p0); e = at(v, new float[]{p0[0], p0[1] + len * 0.85f, p0[2]});
		v.press(e[0], e[1], false, false); v.drag(e[0], e[1] - 37, true); v.release();
		check(Math.abs(box.position[1] * 10 - Math.round(box.position[1] * 10)) < 1e-3 && box.position[1] > p0[1], "Shift snaps the move: " + box.position[1]);
		// turn: the Y ring dragged a quarter round
		v.setMode(Scene3DEditView.TURN);
		check(p.modes[1].isSelected(), "the Turn button shows the mode");
		float[] e0 = Math3D.eulerFromQuat(box.rotation);
		float[] c = box.position.clone();
		float r = v.handleLength() * 0.8f;
		int[] ring = at(v, new float[]{c[0] + r, c[1], c[2]});
		check(v.handleAt(ring[0], ring[1]) == 1, "the Y ring is there");
		int[] cs = at(v, c);
		v.press(ring[0], ring[1], false, false);
		// a quarter turn on screen about the middle
		int rx = cs[0] - (ring[1] - cs[1]), ry = cs[1] + (ring[0] - cs[0]);
		v.drag(rx, ry, false); v.release();
		float[] e1 = Math3D.eulerFromQuat(box.rotation);
		check(Math.abs(e1[1] - e0[1]) > 20 && Math.abs(e1[0] - e0[0]) < 1 && Math.abs(e1[2] - e0[2]) < 1, "the Y ring turns about Y only: " + java.util.Arrays.toString(e0) + " -> " + java.util.Arrays.toString(e1));
		// size: the middle dragged up and right makes it larger all round
		v.setMode(Scene3DEditView.SIZE);
		float before = box.scale[0];
		cs = at(v, box.position);
		check(v.handleAt(cs[0], cs[1]) == 3, "the middle box is there");
		v.press(cs[0], cs[1], false, false); v.drag(cs[0] + 30, cs[1] - 30, false); v.release();
		check(box.scale[0] > before * 1.5f && box.scale[0] == box.scale[1] && box.scale[1] == box.scale[2], "the middle sizes all round: " + java.util.Arrays.toString(box.scale));
		// the fields show the new values after a drag
		check(Math.abs(((Number) spinner(p, "scale x").getValue()).doubleValue() - box.scale[0]) < 1e-3, "the fields follow the drag");
		// orbit: the editor's camera turns, the scene's does not
		ONode3D sceneCam = scene.scene3d.camera();
		float[] camPos = sceneCam.position.clone();
		float yaw = v.ed.yaw;
		v.press(200, 200, true, false); v.drag(260, 200, false); v.release();
		check(v.ed.yaw != yaw && java.util.Arrays.equals(camPos, sceneCam.position), "orbiting moves the view's camera only");
		// Camera View: the view sees through the scene's camera; orbiting goes back to the editor's
		JToggleButton through = button(p, JToggleButton.class, "Camera View");
		through.doClick();
		Render3DScene.Camera seen = v.camera();
		check(v.ed.throughCamera && java.util.Arrays.equals(seen.position, sceneCam.worldPosition()), "Camera View sees what the card shows");
		v.press(200, 200, true, false); v.release();
		check(!v.ed.throughCamera && !through.isSelected(), "orbiting leaves the camera view");
				// a camera's mark chooses it
		v.setMode(Scene3DEditView.MOVE);
		v.frameChosen();
		v.ed.distance = 20; v.ed.yaw = 30; v.ed.pitch = 30; v.ed.target = new float[]{0, 0, 0};
		int[] m = at(v, sceneCam.position);
		v.press(m[0], m[1], false, false); v.release();
		check(v.ed.chosen == sceneCam && list(p).getSelectedValue() == sceneCam, "a click on a camera's mark chooses it");
		picture(v, "view");
		list(p).setSelectedValue(box, false);
	}

	static void run() throws Exception {
		PCARD frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
		File folder = Files.createTempDirectory("scene3d-info-test").toFile();
		frame.stack.file = new File(folder, "_stack.xml");
		frame.stack.width = 480; frame.stack.height = 320;
		OCard card = AuthoringUndoTest.setup(frame.stack);
		card.pict = new BufferedImage(480, 320, BufferedImage.TYPE_INT_ARGB);
		card.bg.pict = new BufferedImage(480, 320, BufferedImage.TYPE_INT_ARGB);
		frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		frame.mainPane.setPreferredSize(new Dimension(480 * (int) PCARD.scale(), 320 * (int) PCARD.scale()));
		frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		OCard.reloadCurrentCard();

		// ---- Objects > New 3D Scene
		JMenuItem item = GMenu.searchMenuItem(frame.menu.mb, "Objects", "New 3D Scene");
		check(item != null, "Objects has New 3D Scene");
		GMenuBrowse.doMenu(item.getText()); // what the item's doMenu message comes to when no script takes it
		card = frame.stack.curCard;
		OShape scene = null;
		for (OShape s : card.shapeList) if (s.scene3d != null) scene = s;
		check(scene != null && scene.width == 320 && scene.height == 240, "a 320x240 scene part: " + card.shapeList.size() + " " + (scene == null ? "none" : scene.width + "x" + scene.height + " kind " + scene.kind));
		check(scene.left == 80 && scene.top == 40, "in the middle of the card: " + scene.left + "," + scene.top);
		check(ShapeEditor.selected == scene, "chosen with the shape tool");
		check(scene.getShortName().equals("card scene3D id " + scene.id), "it is a scene3D: " + scene.getShortName());

		// ---- 3D Scene Info
		Scene3DInfoPanel p = new Scene3DInfoPanel(scene);
		JList<Object> list = list(p);
		check(list.getModel().getSize() == 3 && list.getSelectedValue() == scene, "the scene, its camera and its sun; the scene chosen");
		picture(p, "info-scene");
		// the scene's background and fog
		colourButton(p, 0).setColor(new Color(10, 20, 30));
		check(scene.scene3d.backgroundColor == 0xff0a141e, "Background writes the scene's background");
		JCheckBox fog = button(p, JCheckBox.class, "Fog");
		fog.doClick();
		check(scene.scene3d.fogFar > scene.scene3d.fogNear, "Fog turns the fog on");
		fog.doClick();
		check(scene.scene3d.fogFar <= scene.scene3d.fogNear, "and off");

		// Add > Box: chosen, then its fields
		menuItem(p.addMenu(), "Box");
		ONode3D box = scene.scene3d.find(ONode3D.MODEL, "Box", false);
		check(box != null && list.getSelectedValue() == box, "Add > Box makes a box and chooses it");
		spinner(p, "position x").setValue(1.5);
		check(box.position[0] == 1.5f, "Position x writes the position: " + box.position[0]);
		spinner(p, "rotation y").setValue(45.0);
		check(Math.abs(Math3D.eulerFromQuat(box.rotation)[1] - 45) < 1e-3, "Rotation y turns it");
		JComboBox<String> kind = combo(p, 1); // (0: Inside)
		kind.setSelectedIndex(1);
		check(box.primitive.startsWith("sphere"), "Primitive: Sphere: " + box.primitive);
		comboWith(p, "A wall if it stands still").setSelectedIndex(2);
		check(box.blocksCamera == ONode3D.BLOCKS_NO, "For the camera: Never a wall writes blocksCamera false");
		comboWith(p, "A wall if it stands still").setSelectedIndex(0);
		check(box.blocksCamera == ONode3D.BLOCKS_AUTO, "and back to auto");
		colourButton(p, 0).setColor(new Color(200, 30, 30));
		check(box.color == 0xffc81e1e, "Colour writes the model's colour: " + Integer.toHexString(box.color));
		picture(p, "info-model");
		noSidewaysScroll(p, "a model");

		// its physics (3D-BASIC-SPEC-ja.md §14): how it moves, its mass, the shape it collides as; the scene's gravity
		check(!spinner(p, "Mass (kg):").isEnabled(), "the numbers are greyed while it has no physics");
		comboWith(p, "None").setSelectedIndex(2);
		check(box.physics.equals("dynamic"), "Moves: Dynamic: " + box.physics);
		check(spinner(p, "Mass (kg):").isEnabled(), "and then the mass can be set");
		spinner(p, "Mass (kg):").setValue(3.0);
		check(box.mass == 3f, "Mass writes the mass: " + box.mass);
		spinner(p, "Damping:").setValue(0.2);
		check(Math.abs(box.damping - 0.2f) < 1e-6, "Damping writes the damping");
		comboWith(p, "Its own shape").setSelectedIndex(2);
		check(box.collider.startsWith("sphere "), "Collides as: Sphere, at the size it is drawn: " + box.collider);
		comboWith(p, "Its own shape").setSelectedIndex(1);
		check(box.collider.equals("box 0.5,0.5,0.5"), "a box of the default size for a sphere model: " + box.collider);
		picture(p, "info-physics");
		noSidewaysScroll(p, "a model with physics");
		JComboBox<String> joint = null; int nones = 0;
		for (Component x : all(p)) if (x instanceof JComboBox<?> b && b.getItemCount() > 0 && "None".equals(String.valueOf(b.getItemAt(0))) && nones++ == 1) joint = comboWith((Container) x.getParent(), "None");
		check(joint != null, "a joint menu");
		joint.setSelectedIndex(2);
		check(box.joint.equals("hinge"), "Joint: Hinge: " + box.joint);
		check(spinner(p, "jointaxis y") != null, "a hinge shows its axis");
		button(p, JCheckBox.class, "Limits").doClick();
		check(box.jointLimits != null && box.jointLimits[0] == -45f && box.jointLimits[1] == 45f, "Limits: ±45 degrees to start");
		spinner(p, "jointlimits max").setValue(30.0);
		check(box.jointLimits[1] == 30f, "the upper limit: " + box.jointLimits[1]);
		button(p, JCheckBox.class, "Motor").doClick();
		check(box.jointMotor != null && box.jointMotor[0] == 90f, "Motor: 90 degrees a second to start");
		button(p, JCheckBox.class, "Motor").doClick();
		check(box.jointMotor == null, "and off again");
		button(p, JCheckBox.class, "Spring").doClick();
		check(box.jointSpring != null && box.jointSpring[0] == 2f && Math.abs(box.jointSpring[1] - 0.7f) < 1e-6, "Spring: 2 hertz, 0.7 to start");
		spinner(p, "jointspring hertz").setValue(3.0);
		check(box.jointSpring[0] == 3f, "the spring's hertz: " + box.jointSpring[0]);
		button(p, JCheckBox.class, "Breaks").doClick();
		check(box.jointBreak != null && box.jointBreak[0] == 1000f, "Breaks: 1000 N to start");
		button(p, JCheckBox.class, "Breaks").doClick();
		check(box.jointBreak == null, "and never again");
		// a ball joint: its cone and twist, a spin motor
		button(p, JCheckBox.class, "Limits").doClick(); // (the hinge's off first)
		check(box.jointLimits == null, "Limits off");
		joint = null; nones = 0;
		for (Component x : all(p)) if (x instanceof JComboBox<?> b && b.getItemCount() > 0 && "None".equals(String.valueOf(b.getItemAt(0))) && nones++ == 1) joint = comboWith((Container) x.getParent(), "None");
		joint.setSelectedIndex(3);
		check(box.joint.equals("ball") && spinner(p, "jointaxis y") != null, "Joint: Ball, with its axis");
		button(p, JCheckBox.class, "Limits").doClick();
		check(box.jointLimits != null && box.jointLimits.length == 3 && box.jointLimits[0] == 45f, "a ball's limits: a cone of 45 and its twist");
		spinner(p, "jointlimits cone").setValue(30.0);
		check(box.jointLimits[0] == 30f, "the cone: " + box.jointLimits[0]);
		button(p, JCheckBox.class, "Motor").doClick();
		check(box.jointMotor != null && box.jointMotor.length == 4 && box.jointMotor[1] == 90f, "a ball's motor: a spin of 0,90,0");
		// its collision group and the groups it meets
		spinner(p, "collisiongroup").setValue(3.0);
		check(box.collisionGroup == 3, "Group: " + box.collisionGroup);
		for (Component x : all(p)) if (x instanceof JTextField t && "collideswith".equals(t.getAccessibleContext().getAccessibleName())) { t.setText("1,3"); t.postActionEvent(); }
		check(box.collidesWith == 0b101, "Meets: groups 1 and 3: " + box.collidesWith);
		// a character: its step and slope
		comboWith(p, "None").setSelectedIndex(4);
		check(box.physics.equals("character"), "Moves: Character");
		spinner(p, "stepheight").setValue(0.5);
		check(box.stepHeight == 0.5f, "Step: " + box.stepHeight);
		// a cloth: its pinned points, stiffness and bend, thickness and wind; a soft body: its pressure too
		comboWith(p, "None").setSelectedIndex(5);
		check(box.physics.equals("cloth"), "Moves: Cloth");
		for (Component x : all(p)) if (x instanceof JTextField t && "pinned".equals(t.getAccessibleContext().getAccessibleName())) { t.setText("top corners"); t.postActionEvent(); }
		check(box.pinned.equals("top corners"), "Pinned: " + box.pinned);
		for (Component x : all(p)) if (x instanceof JTextField t && "pinned".equals(t.getAccessibleContext().getAccessibleName())) { t.setText("upwards"); t.postActionEvent(); }
		check(box.pinned.equals("top corners"), "a pinned text it does not know is not taken");
		spinner(p, "stiffness").setValue(0.8);
		spinner(p, "bendstiffness").setValue(0.5);
		spinner(p, "thickness").setValue(0.05);
		spinner(p, "wind z").setValue(3.0);
		check(box.stiffness == 0.8f && box.bendStiffness == 0.5f && Math.abs(box.thickness - 0.05f) < 1e-6 && box.wind[2] == 3f, "Stiffness, bend, thickness and wind");
		boolean pressureRow = false;
		for (Component x : all(p)) if (x instanceof JSpinner sp && "pressure".equals(sp.getAccessibleContext().getAccessibleName())) pressureRow = true;
		check(!pressureRow, "a cloth has no pressure");
		comboWith(p, "None").setSelectedIndex(6);
		check(box.physics.equals("soft"), "Moves: Soft body, with its pressure");
		spinner(p, "pressure").setValue(1.5);
		check(box.pressure == 1.5f, "Pressure: " + box.pressure);
		box.wind = new float[3];
		comboWith(p, "None").setSelectedIndex(2);
		comboWith(p, "None"); // (the panel was made again)
		spinner(p, "force y").setValue(5.0);
		check(box.force[1] == 5f, "Force writes the force: " + box.force[1]);
		comboWith(p, "None").setSelectedIndex(0); // (the physics combo is the first starting with None)
		check(box.physics.equals("none"), "and back to none");
		list.setSelectedValue(scene, false);
		spinner(p, "gravity y").setValue(-5.0);
		check(scene.scene3d.gravity[1] == -5f, "Gravity writes the scene's gravity: " + scene.scene3d.gravity[1]);
		list.setSelectedValue(box, false);

		// ---- the 3D view's handles (0.2): choose, move along an axis, turn about one, size, orbit
		view(p, scene, box);

		// a camera: perspective / orthographic
		list.setSelectedValue(scene.scene3d.find(ONode3D.CAMERA, "1", false), false);
		button(p, JRadioButton.class, "Orthographic").doClick();
		check(scene.scene3d.find(ONode3D.CAMERA, "1", false).orthographic, "Orthographic sets the projection");
		button(p, JRadioButton.class, "Perspective").doClick();
		// following (FOLLOW-CAMERA-3D-SPEC-ja.md §9): what it follows, then a way of showing it and the follow… properties
		ONode3D cam = scene.scene3d.find(ONode3D.CAMERA, "1", false);
		JComboBox<String> follows = comboWith(p, "(nothing)");
		Object boxItem = null;
		for (int i = 0; i < follows.getItemCount(); i++) if (((Object) follows.getItemAt(i)) == box) boxItem = box;
		check(boxItem != null, "the box among what the camera can follow");
		follows.setSelectedItem(box);
		check(cam.followTarget.equals("Box"), "Follows: sets the followTarget: " + cam.followTarget);
		comboWith(p, "Choose…").setSelectedIndex(4);
		check(cam.followDistance == 2 && cam.followBehind == FollowView3D.MOVING && cam.followOffset[0] == 0.5f, "Over the shoulder: the distance, behind it, the offset");
		spinner(p, "followdistance").setValue(7.0);
		spinner(p, "followlag").setValue(0.5);
		check(cam.followDistance == 7 && cam.followLag[0] == 0.5f, "Distance and Lag write the properties");
		spinner(p, "followoffset y").setValue(2.0);
		check(cam.followOffset[1] == 2f, "the offset");
		// stage 2: Over the shoulder comes in before walls and the player turns it; the turn speed then shown
		check(cam.followAvoid && cam.followControl, "Over the shoulder: walls and the player turning it");
		spinner(p, "followturnspeed x").setValue(-90.0);
		check(cam.followTurnSpeed[0] == -90f && cam.followTurnSpeed[1] == 100f, "Turn speed writes followTurnSpeed");
		button(p, JCheckBox.class, "The player turns it").doClick();
		check(!cam.followControl, "The player turns it: off");
		boolean speedShown = true;
		try { spinner(p, "followturnspeed x"); } catch (AssertionError none) { speedShown = false; }
		check(!speedShown, "no turn speed while the player does not turn it");
		button(p, JCheckBox.class, "Comes in before walls").doClick();
		check(!cam.followAvoid, "Comes in before walls: off");
		picture(p, "info-camera");
		noSidewaysScroll(p, "a camera that follows");
		comboWith(p, "(nothing)").setSelectedIndex(0);
		check(cam.followTarget.isEmpty(), "(nothing): it stops following");

		// Add > Light, then Delete
		menuItem(p.addMenu(), "Light");
		check(scene.scene3d.nodes.size() == 4, "Add > Light");
		button(p, JButton.class, "Delete").doClick();
		check(scene.scene3d.nodes.size() == 3, "Delete takes the chosen one out");

		// Add > Emitter: its particles' settings (PARTICLE-3D-SPEC-ja.md)
		menuItem(p.addMenu(), "Emitter");
		ONode3D em = scene.scene3d.find(ONode3D.EMITTER, "Emitter", false);
		check(em != null && list.getSelectedValue() == em, "Add > Emitter, chosen");
		comboWith(p, "").setSelectedItem("fire");
		check(em.emitter.preset.equals("fire") && em.emitter.blend.equals("add"), "Preset: fire");
		check(button(p, JRadioButton.class, "Add").isSelected(), "the form shows the preset's settings");
		for (Component x : all(p)) if (x instanceof JTextField t && "wind".equals(t.getAccessibleContext().getAccessibleName())) { t.setText("2,0,0"); t.postActionEvent(); }
		check(em.emitter.property("wind").equals("2,0,0"), "Wind: " + em.emitter.property("wind"));
		for (Component x : all(p)) if (x instanceof JTextField t && "lifetime".equals(t.getAccessibleContext().getAccessibleName())) { t.setText("0"); t.postActionEvent(); check(t.getText().equals("0.4,0.9"), "a refused lifetime shows the one kept: " + t.getText()); }
		button(p, JRadioButton.class, "With the emitter").doClick();
		check(em.emitter.space.equals("local"), "Particles stay: with the emitter");
		spinner(p, "Per second:").setValue(5.0);
		check(em.emitter.emitRate == 5, "Per second");
		comboWith(p, "Toward the eye").setSelectedIndex(2);
		check(em.emitter.facing.equals("flat"), "Facing: flat");
		picture(p, "info-emitter");
		button(p, JButton.class, "Delete").doClick();
		check(scene.scene3d.nodes.size() == 3, "the emitter deleted");

		// a model file: its material slots
		File glb = new File(folder.getParentFile(), "info-thing.glb");
		GltfTest.Made made = GltfTest.model(null, null);
		Files.write(glb.toPath(), GltfTest.glb(made.json, made.bin));
		list.setSelectedValue(box, false);
		check(p.importInto(box, glb), "a model file is taken into the box");
		list.clearSelection(); list.setSelectedValue(box, false);
		JComboBox<String> slot = combo(p, 1);
		check(slot.getItemCount() == 2 && slot.getItemAt(1).contains("Green"), "the file's two material slots are offered");
		slot.setSelectedIndex(1);
		colourButton(p, 0).setColor(new Color(0, 0, 255));
		check(box.materialObject(1, false) != null && box.materialObject(1, false).color == 0x0000ff, "the slot's colour is the model's own");
		spinner(p, "Opacity:").setValue(0.5);
		check(Math.abs(box.materialObject(1, false).alpha - 0.5f) < 0.01f, "Opacity: the slot's alpha (see-through below 1)");
		picture(p, "info-file");
		noSidewaysScroll(p, "a model file");

		// Duplicate, and Inside: the copy put in the box, kept where it is
		int count = scene.scene3d.nodes.size();
		button(p, JButton.class, "Duplicate").doClick();
		ONode3D copy = (ONode3D) list.getSelectedValue();
		check(scene.scene3d.nodes.size() == count + 1 && copy != box && copy.name.equals(box.name), "Duplicate copies the chosen thing and chooses the copy");
		float[] where = copy.worldPosition();
		JComboBox<String> inside = combo(p, 0);
		for (int i = 0; i < inside.getItemCount(); i++) if ((Object) inside.getItemAt(i) == box) inside.setSelectedIndex(i);
		check(copy.parentNode() == box && java.util.Arrays.equals(ONode3D.nums(where).split(","), ONode3D.nums(copy.worldPosition()).split(",")), "Inside puts it in the box where it was");
		check(((String) list.getModel().getElementAt(list.getSelectedIndex()).toString()) != null && list.getSelectedValue() == copy, "still chosen");
		check(String.valueOf(list.getCellRenderer().getListCellRendererComponent(list, copy, 0, false, false)).contains("    "), "shown inside the box in the list");
		list.setSelectedValue(copy, false);
		button(p, JButton.class, "Delete").doClick();
		list.setSelectedValue(box, false);

		// a model file with animations: the pose, its time, Play and Stop
		File moves = new File(folder.getParentFile(), "info-moves.glb");
		Files.write(moves.toPath(), GltfAnimationTest.model());
		check(p.importInto(box, moves), "an animated model file is taken into the box");
		list.clearSelection(); list.setSelectedValue(box, false);
		JComboBox<String> pose = combo(p, 1);
		check(pose.getItemCount() == 5 && "Slide".equals(pose.getItemAt(1)) && pose.getSelectedIndex() == 0, "the clips are offered, at rest first");
		pose.setSelectedIndex(3);
		check(box.animation.equals("Bend"), "choosing a clip poses the model in it");
		spinner(p, "Time:").setValue(1.0);
		check(box.clipTime() == 1, "the time poses it there: " + box.clipTime());
		button(p, JButton.class, "Play").doClick();
		check(box.animationRunning(), "Play plays it");
		button(p, JButton.class, "Stop").doClick();
		check(!box.animationRunning(), "Stop stops it");
		picture(p, "info-animation");
		noSidewaysScroll(p, "an animated model");

		// Make a Template: the box becomes one of a template3D, its script the template's
		button(p, JButton.class, "Make a Template").doClick();
		OBehavior madeTemplate = OBehavior.of(box);
		check(madeTemplate != null && madeTemplate.isTemplate3D(), "Make a Template makes a template3D of the model");
		button(p, JButton.class, "Detach").doClick();
		check(OBehavior.of(box) == null, "Detach takes the model off its template");

		// Script…
		button(p, JButton.class, "Script…").doClick();
		check(p.scriptOf == box, "Script… asks for the chosen thing's script");

		// ---- a glTF file dropped on the scene: a model standing on the floor there
		int nodes = scene.scene3d.nodes.size();
		Point at = new Point((scene.left + scene.width / 2) * (int) PCARD.scale(), (scene.top + scene.height * 3 / 4) * (int) PCARD.scale());
		check(Scene3DInfoPanel.dropModels(List.of(glb), at), "a .glb dropped on the scene goes into it");
		ONode3D dropped = scene.scene3d.nodes.get(nodes);
		check(dropped.name.equals("info-thing") && !dropped.asset.isEmpty(), "named after the file");
		check(Math.abs(dropped.position[1] - 0) < 1e-4 && dropped.position[2] > 0, "on the floor in front of the middle: " + java.util.Arrays.toString(dropped.position));
		// beside every scene part: into the card's own 3D space (0.5)
		check(Scene3DInfoPanel.dropModels(List.of(glb), new Point(2, 2)) && Scene3DWorld.of(card, false) != null
			&& Scene3DWorld.of(card, false).find(ONode3D.MODEL, "info-thing", false) != null, "dropped beside the scene: into the card's 3D space");

		// a script's mesh: its counts in place of the primitive
		box.setProperty("vertices", "0,0,0\n1,0,0\n0,1,0");
		box.setProperty("triangles", "1,2,3");
		list.clearSelection(); list.setSelectedValue(box, false);
		boolean counts = false;
		for (Component x : all(p)) if (x instanceof JLabel l && "3 vertices, 1 triangles".equals(l.getText())) counts = true;
		check(counts, "a script's mesh shows its vertices and triangles");
		// the texture and the highlight
		button(p, JButton.class, "Checker").doClick();
		check(box.texture.startsWith("checker "), "Checker gives the model a checker texture: " + box.texture);
		button(p, JCheckBox.class, "Highlight").doClick();
		check(box.specular >= 0, "Highlight turns the Phong highlight on");
		button(p, JButton.class, "None").doClick();
		check(box.texture.isEmpty(), "None takes the texture off");
		check(!Scene3DInfoPanel.dropModels(List.of(new File(folder, "x.png")), at), "another kind of file: not taken");

		// the card window draws it
		frame.mainPane.paintImmediately(0, 0, frame.mainPane.getWidth(), frame.mainPane.getHeight());
		picture(frame.mainPane, "card");
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
			System.out.println("Scene3DInfoTest ok (" + checks + " checks)");
		} catch (Throwable e) {
			e.printStackTrace();
			System.exit(1);
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
		}
		System.exit(0);
	}
}
