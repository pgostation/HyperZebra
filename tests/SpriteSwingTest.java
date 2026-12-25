import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.ArrayList;
import javax.swing.JMenuBar;
import javax.swing.SwingUtilities;

/**
 * The desktop's sprite layer (SPRITE-GAMELOOP-SPEC-ja.md §3.3, SpriteView): one view among the card's part views; it draws
 * the sprites (a filled one, turned), takes the mouse only on a sprite (elsewhere the card and the parts get it), stays
 * behind a button over the layer at spriteLayer 0 and comes in front of it at spriteLayer 1; a click sends the sprite
 * mouseDown and mouseUp; a sprite made after the card was built gets the view in.
 */
public class SpriteSwingTest {
	static int checks;
	static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }
	static void flushEvents() {
		java.awt.SecondaryLoop loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
		SwingUtilities.invokeLater(loop::exit); loop.enter();
	}
	static java.awt.Component at(int x, int y) {
		int s = (int) PCARD.scale();
		return SwingUtilities.getDeepestComponentAt(PCARD.pc.mainPane, x * s, y * s);
	}
	static int pixel(int x, int y) {
		int s = (int) PCARD.scale();
		BufferedImage img = new BufferedImage(PCARD.pc.mainPane.getWidth(), PCARD.pc.mainPane.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		PCARD.pc.mainPane.paint(g);
		g.dispose();
		return img.getRGB(x * s + s / 2, y * s + s / 2) & 0xFFFFFF;
	}
	static ArrayList<String> queued() {
		ArrayList<String> names = new ArrayList<>();
		synchronized (TTalk.messageList) { for (Message m : TTalk.messageList) names.add(m.message + ":" + (m.object == null ? "" : m.object.getShortName())); }
		return names;
	}
	static void windowMouse(int id, int x, int y) {
		java.awt.Point p = SwingUtilities.convertPoint(PCARD.pc.mainPane, x * (int) PCARD.scale(), y * (int) PCARD.scale(), PCARD.pc);
		int mods = id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0;
		TTalk engine = TTalk.talk; TTalk.talk = null;
		try { PCARD.pc.dispatchEvent(new MouseEvent(PCARD.pc, id, System.currentTimeMillis(), mods, p.x, p.y, 1, false, MouseEvent.BUTTON1)); }
		finally { TTalk.talk = engine; }
	}

	static void run() throws Exception {
		PCARD frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "3.0.4";
		frame.stack.file = Files.createTempDirectory("sprite-swing-test").resolve("_stack.xml").toFile();
		frame.stack.width = 400; frame.stack.height = 280;
		OCard card = AuthoringUndoTest.setup(frame.stack);
		card.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
		card.bg.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
		frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		frame.mainPane.setPreferredSize(new Dimension(400 * (int) PCARD.scale(), 280 * (int) PCARD.scale()));
		frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		check(frame.stack.compat() == StackCompat.HZ1, "an hz1 stack");

		OButton over = new OButton(card, 1); over.name = "Over"; over.left = 195; over.top = 190; over.width = 40; over.height = 40;
		AuthoringUndoTest.add(card, over);
		OSprite box = SpriteLayer.create(card, "Box");
		box.x = 200; box.y = 200; box.w = 20; box.h = 10; box.fill = 0xFFFF0000;
		card.bg.viewCard = card;
		OCard.reloadCurrentCard();
		flushEvents();
		card = frame.stack.curCard;
		check(at(300, 100) == frame.mainPane || !(at(300, 100) instanceof SpriteView), "elsewhere not the sprite view: " + at(300, 100));
		check(at(200, 200) == over.getComponent() || SwingUtilities.isDescendingFrom(at(200, 200), over.getComponent()), "the button over the layer takes the mouse: " + at(200, 200));
		check(at(192, 200) instanceof SpriteView, "outside the button the sprite's view: " + at(192, 200));

		check(pixel(192, 200) == 0xFF0000, "drawn: " + Integer.toHexString(pixel(192, 200)));
		check(pixel(200, 208) != 0xFF0000, "not below its height");
		box.rotation = 90; box.changed();
		flushEvents();
		check(pixel(197, 192) == 0xFF0000 && pixel(192, 200) != 0xFF0000, "turned a quarter");
		box.rotation = 0; box.changed();

		TTalk.messageList.clear();
		windowMouse(MouseEvent.MOUSE_PRESSED, 192, 200);
		windowMouse(MouseEvent.MOUSE_RELEASED, 192, 200);
		flushEvents();
		check(queued().contains("mouseDown:card sprite \"Box\"") && queued().contains("mouseUp:card sprite \"Box\""), "a click on the sprite: " + queued());
		TTalk.messageList.clear();

		// the pointer over the sprite and off it: mouseEnter, mouseLeave
		windowMouse(MouseEvent.MOUSE_MOVED, 300, 100);
		flushEvents();
		TTalk.messageList.clear();
		windowMouse(MouseEvent.MOUSE_MOVED, 192, 200);
		flushEvents();
		check(queued().contains("mouseEnter:card sprite \"Box\""), "mouseEnter: " + queued());
		TTalk.messageList.clear();
		windowMouse(MouseEvent.MOUSE_MOVED, 300, 100);
		flushEvents();
		check(queued().contains("mouseLeave:card sprite \"Box\""), "mouseLeave: " + queued());
		TTalk.messageList.clear();

		card.spriteLayer = 1;
		SpriteView.install(card);
		flushEvents();
		check(at(200, 200) instanceof SpriteView, "spriteLayer 1: over the button: " + at(200, 200));

		OSprite dot = SpriteLayer.create(card, "Dot");
		dot.x = 50; dot.y = 50; dot.w = 6; dot.h = 6; dot.fill = 0xFF0000FF; dot.changed();
		flushEvents();
		check(pixel(50, 50) == 0x0000FF, "a sprite made later is drawn: " + Integer.toHexString(pixel(50, 50)));
		check(at(50, 50) instanceof SpriteView, "and takes the mouse");
		SpriteLayer.delete(dot);
		flushEvents();
		check(pixel(50, 50) != 0x0000FF, "a deleted sprite goes");

		// Objects > Sprites…: the window lists the card's sprites; a field changed applies at once
		SpriteWindow.openWindow(frame);
		flushEvents();
		SpriteWindow.select(box);
		javax.swing.JTextField loc = field("loc");
		loc.setText("120,130");
		loc.postActionEvent();
		check(box.x == 120 && box.y == 130, "the window's Location applied: " + box.x + "," + box.y);
		javax.swing.JTextField group = field("group");
		group.setText("hero");
		group.postActionEvent();
		check(box.inGroup("hero"), "Group applied");

		// Move on Card: a drag moves the sprite whatever the tool
		SpriteWindow.moving = true;
		card.spriteLayer = 0; SpriteView.install(card); flushEvents();
		windowMouse(MouseEvent.MOUSE_PRESSED, 120, 130);
		java.awt.Point to = SwingUtilities.convertPoint(frame.mainPane, 160 * (int) PCARD.scale(), 150 * (int) PCARD.scale(), frame);
		TTalk engine = TTalk.talk; TTalk.talk = null;
		try { frame.dispatchEvent(new MouseEvent(frame, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, to.x, to.y, 1, false, MouseEvent.BUTTON1)); }
		finally { TTalk.talk = engine; }
		windowMouse(MouseEvent.MOUSE_RELEASED, 160, 150);
		flushEvents();
		check(box.x == 160 && box.y == 150, "dragged on the card: " + box.x + "," + box.y);
		check(queued().isEmpty(), "no mouse messages while moving: " + queued());
		SpriteWindow.moving = false;

		// Make Sprite (a shape) and Make Part (back to a part)
		OShape green = OShape.create(card, 7, "rectangle"); green.name = "Green"; green.left = 300; green.top = 30; green.width = 40; green.height = 20;
		green.fillColor = new Color(0, 200, 0); green.setScript("on mouseUp\n  beep\nend mouseUp");
		card.shapeList.add(green);
		SpriteWindow.makeSprite(green);
		flushEvents();
		card = frame.stack.curCard;
		OSprite made = SpriteLayer.find(card, "Green", false);
		check(made != null && made.x == 320 && made.y == 40 && made.fill == 0xFF00C800 && String.join("\n", made.scriptList).contains("beep"), "Make Sprite: place, colour, script");
		check(card.shapeList.stream().noneMatch(x -> x.name.equals("Green")), "the shape went");
		SpriteWindow.select(made);
		SpriteWindow.makePart();
		flushEvents();
		card = frame.stack.curCard;
		check(SpriteLayer.find(card, "Green", false) == null && card.shapeList.stream().anyMatch(x -> x.name.equals("Green") && x.left == 300 && x.width == 40), "Make Part: a shape again");
	}
	/** The part list (PartNavigator) has the sprites; a picture dropped on the card while the Sprites window is open is a sprite */
	static void listAndDrop() throws Exception {
		OCard card = PCARD.pc.stack.curCard;
		boolean listed = false;
		for (PartNavigator.Row r : PartNavigator.rows()) if (r.object() instanceof OSprite) listed = true;
		check(listed, "the part list shows the sprites");
		if (PCARD.pc.stack.rsrc == null) PCARD.pc.stack.rsrc = new Rsrc(PCARD.pc.stack);
		java.io.File png = java.io.File.createTempFile("drop", ".png");
		BufferedImage img = new BufferedImage(10, 6, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 6; y++) for (int x = 0; x < 10; x++) img.setRGB(x, y, 0xFF00FF00);
		javax.imageio.ImageIO.write(img, "png", png);
		java.awt.Point at = SwingUtilities.convertPoint(PCARD.pc.mainPane, 60 * (int) PCARD.scale(), 220 * (int) PCARD.scale(), PCARD.pc);
		check(SpriteWindow.dropPictures(java.util.List.of(png), at), "a dropped picture taken");
		OSprite dropped = null;
		for (OSprite sp : card.sprites) if (sp.name.equals(png.getName().replace(".png", ""))) dropped = sp;
		check(dropped != null && dropped.x == 60 && dropped.y == 220 && SpriteLayer.picture(dropped) != null && SpriteLayer.picture(dropped).width == 10, "a sprite of the picture where it was dropped");
	}
	/** The Shape tool picks a sprite where no shape is and drags it (the dashed box shows it) */
	static void shapeTool() throws Exception {
		OCard card = PCARD.pc.stack.curCard;
		OSprite s = SpriteLayer.create(card, "Picked");
		s.x = 350; s.y = 240; s.w = 20; s.h = 20; s.fill = 0xFF8000FF; s.pickable = false; s.changed();
		ShapeTool tool = new ShapeTool(); AuthTool.tool = tool; tool.install();
		int sc = (int) PCARD.scale();
		for (int[] ev : new int[][]{{MouseEvent.MOUSE_PRESSED, 350, 240, 0}, {MouseEvent.MOUSE_DRAGGED, 370, 250, InputEvent.BUTTON1_DOWN_MASK}, {MouseEvent.MOUSE_RELEASED, 370, 250, 0}})
			tool.canvas.dispatchEvent(new MouseEvent(tool.canvas, ev[0], System.currentTimeMillis(), ev[3], ev[1] * sc, ev[2] * sc, 1, false, MouseEvent.BUTTON1));
		check(s.x == 370 && s.y == 250, "the Shape tool dragged the sprite (not pickable in play): " + s.x + "," + s.y);
		check(ShapeTool.selectedSprite == s, "and chose it");
		tool.end(); AuthTool.tool = null;
		check(ShapeTool.selectedSprite == null, "the tool's end lets it go");
	}
	/**
	 * A sprite's and a shape's blendingMode drawn by the desktop's own views (SpriteView, the shape's view: BlendComposite, as
	 * the core and the page do it): difference over the white card is the colour turned round
	 */
	static void blended() throws Exception {
		OCard card = PCARD.pc.stack.curCard;
		OSprite s = SpriteLayer.create(card, "Turned");
		s.x = 60; s.y = 40; s.w = 10; s.h = 10; s.fill = 0xFF204060; s.changed();
		flushEvents();
		check(pixel(60, 40) == 0x204060, "copy: its own colour: " + Integer.toHexString(pixel(60, 40)));
		SpriteWindow.select(s);
		javax.swing.JTextField mode = field("blendingMode");
		check(mode.getText().equals("copy"), "the Sprites window shows copy: " + mode.getText());
		mode.setText("difference");
		mode.postActionEvent();
		check(s.blendMode == BlendModes.DIFFERENCE, "the window's Blending Mode applied: " + s.blendMode);
		flushEvents();
		check(pixel(60, 40) == 0xDFBF9F, "difference over the white card: " + Integer.toHexString(pixel(60, 40)));
		mode.setText("blend");
		mode.postActionEvent();
		check(s.blendMode == BlendModes.DIFFERENCE, "blend is not a sprite's mode: " + s.blendMode);
		SpriteLayer.delete(s);
		// a shape: its view paints it into a picture and puts that over the card in its mode
		OShape r = OShape.create(card, card.newPartId(), "rectangle");
		r.name = "Turned"; r.left = 100; r.top = 30; r.width = 20; r.height = 20;
		r.fillColor = new Color(0x204060); r.strokeColor = null;
		card.shapeList.add(r);
		OCard.reloadCurrentCard(); flushEvents();
		check(pixel(110, 40) == 0x204060, "a shape in its own colour: " + Integer.toHexString(pixel(110, 40)));
		r.blendMode = BlendModes.DIFFERENCE; r.repaintView(); flushEvents();
		check(pixel(110, 40) == 0xDFBF9F, "the shape's difference over the card: " + Integer.toHexString(pixel(110, 40)));
		check(pixel(98, 28) == 0xFFFFFF, "round it the card: " + Integer.toHexString(pixel(98, 28)));
	}
	private static javax.swing.JTextField field(String property) throws Exception {
		java.lang.reflect.Field f = SpriteWindow.class.getDeclaredField("inputs"); f.setAccessible(true);
		java.lang.reflect.Field names = SpriteWindow.class.getDeclaredField("FIELDS"); names.setAccessible(true);
		String[][] fields = (String[][]) names.get(null);
		for (int i = 0; i < fields.length; i++) if (fields[i][0].equals(property)) return ((javax.swing.JTextField[]) f.get(null))[i];
		throw new AssertionError("no field " + property);
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { run(); listAndDrop(); shapeTool(); blended(); } catch (Exception e) { throw new RuntimeException(e); } });
			System.out.println("Sprite Swing tests passed (" + checks + " checks).");
		} catch (Throwable e) {
			e.printStackTrace();
			System.exit(1);
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
		}
		System.exit(0);
	}
}
