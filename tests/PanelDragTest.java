import java.awt.Color;
import java.awt.Component;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javax.swing.SwingUtilities;

/**
 * Dragging a part of a panel with the button and field tools, as a group in LiveCode and OpenXTalk (selectGroupedControls): the
 * whole panel moves; with Objects > Select Parts in Panels that part alone; an Option-drag's copy leaves the panel where it is.
 * -Dout=folder writes a picture of the panel's frame round the selected button.
 */
public class PanelDragTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
	static OButton a, b;
	static OField f;

	/** A drag by dx, dy (card pixels) from the middle of a part, as the tool sees it (it measures from the real pointer). */
	static void drag(OObject part, int dx, int dy, int mods) {
		boolean button = part instanceof OButton;
		Component c = button ? ((OButton) part).getComponent() : ((OField) part).getComponent();
		c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), mods | InputEvent.BUTTON1_DOWN_MASK, c.getWidth() / 2, c.getHeight() / 2, 1, false, MouseEvent.BUTTON1));
		// (the real pointer may be at a corner of the part, where a press sizes it: this one moves)
		javax.swing.Timer timer;
		if (button) { ButtonGUI.gui.sizeChange = false; timer = ButtonGUI.gui.dragTimer; } else { FieldGUI.gui.sizeChange = false; timer = FieldGUI.gui.dragTimer; }
		java.awt.Point to = new java.awt.Point(AuthTool.heldPointerOnCard());
		SwingUtilities.convertPointToScreen(to, PCARD.pc.mainPane);
		to.translate(PCARD.toPhysical(dx), PCARD.toPhysical(dy));
		AuthTool.holdPointer(to);
		for (java.awt.event.ActionListener l : timer.getActionListeners()) l.actionPerformed(null);
		Component held = button ? ButtonGUI.gui.target : FieldGUI.gui.target;
		MouseEvent up = new MouseEvent(held, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 5, 5, 1, false, MouseEvent.BUTTON1);
		if (button) ButtonGUI.gui.mouseReleased(up); else FieldGUI.gui.mouseReleased(up);
	}
	static void at(String what, int ax, int ay, int bx, int by, int fx, int fy) {
		String is = a.left + "," + a.top + " " + b.left + "," + b.top + " " + f.left + "," + f.top;
		check(is.equals(ax + "," + ay + " " + bx + "," + by + " " + fx + "," + fy), what + ": " + is);
	}

	static void run() throws Exception {
		PCARD frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		PCARD.zoomChoice = DisplayZoom.ONE;
		PCARD.autoPartTool = false;
		HZ.selectPanelParts = false; // (not the user's own setting)
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null);
		frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
		frame.stack.file = Files.createTempDirectory("panel-drag-test").resolve("_stack.xml").toFile();
		frame.stack.width = 480; frame.stack.height = 320;
		OCard card = AuthoringUndoTest.setup(frame.stack);
		card.pict = new BufferedImage(480, 320, BufferedImage.TYPE_INT_ARGB);
		card.bg.pict = new BufferedImage(480, 320, BufferedImage.TYPE_INT_ARGB);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new javax.swing.JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		frame.toolbar.tb.setSize(GToolBar.WINDOW_WIDTH, GToolBar.WINDOW_HEIGHT);
		a = new OButton(card, 1); a.setName("A"); a.style = 3;
		b = new OButton(card, 2); b.setName("B"); b.style = 3;
		f = new OField(card, 3); f.setName("F"); f.style = 3;
		for (OObject p : new OObject[] {a, b, f}) card.partsList.add(p);
		card.btnList.add(a); card.btnList.add(b); card.fldList.add(f);
		a.left = 60; a.top = 60; a.width = 100; a.height = 40;
		b.left = 200; b.top = 60; b.width = 100; b.height = 40;
		f.left = 60; f.top = 130; f.width = 240; f.height = 60;
		OPanel panel = card.newPanel("Group");
		for (OObject p : new OObject[] {a, b, f}) p.panelId = panel.id;
		frame.mainPane.setPreferredSize(new java.awt.Dimension(480, 320));
		frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		OCard.reloadCurrentCard();

		TBButtonListener.ChangeTool("Button", null);
		drag(a, 10, 5, 0);
		at("a drag of a button moves the whole panel", 70, 65, 210, 65, 70, 135);
		if (System.getProperty("out") != null) {
			BufferedImage im = new BufferedImage(frame.mainPane.getWidth(), frame.mainPane.getHeight(), BufferedImage.TYPE_INT_RGB);
			frame.mainPane.paint(im.createGraphics());
			javax.imageio.ImageIO.write(im, "png", new File(System.getProperty("out"), "panel-drag.png"));
		}
		HZ.selectPanelParts = true;
		drag(a, -10, -5, 0);
		at("Select Parts in Panels: the button alone", 60, 60, 210, 65, 70, 135);
		TBButtonListener.ChangeTool("Field", null);
		drag(f, 0, 20, 0);
		at("Select Parts in Panels: the field alone", 60, 60, 210, 65, 70, 155);
		HZ.selectPanelParts = false;
		drag(f, -10, -5, 0);
		at("a drag of a field moves the whole panel", 50, 55, 200, 60, 60, 150);

		TBButtonListener.ChangeTool("Button", null);
		int n = card.btnList.size();
		drag(b, 30, 40, InputEvent.ALT_DOWN_MASK);
		check(card.btnList.size() == n + 1, "Option-drag makes a copy");
		OButton copy = card.btnList.get(n);
		check(copy.left == 230 && copy.top == 100, "the copy is where it was dragged: " + copy.left + "," + copy.top);
		at("Option-drag leaves the panel where it is", 50, 55, 200, 60, 60, 150);
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
			System.out.println("Panel drag tests passed.");
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
		}
		System.exit(0);
	}
}
