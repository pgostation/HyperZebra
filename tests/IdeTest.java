import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JTabbedPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;

/**
 * The single-window IDE (GIde, SINGLE-WINDOW-IDE-SPEC-ja.md): only the user's choice of an editing tool lays the card window
 * out as the IDE (a script's choose does not), scripts keep seeing and moving the classic card window, the part tree and the
 * inspector follow each other, painting borrows the colours and layers and gives them back, an editor window becomes a tab
 * with its menu bar, and Tool > Edit Mode goes back and forth keeping the tabs. Needs a display.
 */
public class IdeTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static <T extends Component> T find(Container c, Class<T> type, String name) {
		for (Component k : c.getComponents()) {
			if (type.isInstance(k) && name.equals(k.getName())) return type.cast(k);
			if (k instanceof Container) { T t = find((Container) k, type, name); if (t != null) return t; }
		}
		return null;
	}

	/** An editor window of HyperZebra's own, hostable as the script editor and the resource windows are. */
	static class TestEditor extends JFrame implements IdeHostable {
		private static final long serialVersionUID = 1L;
		final OStack stack;
		final JMenuBar bar = new JMenuBar();
		TestEditor(OStack stack) {
			this.stack = stack;
			setTitle("Test Editor");
			bar.add(new JMenu("EditorMenu"));
			setJMenuBar(bar);
			getContentPane().add(new JLabel("editor content"));
			setSize(300, 200);
		}
		@Override public void setVisible(boolean visible) {
			if (visible && GIde.showHosted(this)) return;
			if (!visible && GIde.isHosted(this)) GIde.unhost(this);
			super.setVisible(visible);
		}
		@Override public void dispose() { GIde.unhost(this); super.dispose(); }
		@Override public void superSetVisible(boolean visible) { super.setVisible(visible); }
		@Override public boolean belongsTo(OStack s) { return s == stack; }
	}

	static PCARD frame;
	static OCard card;
	static OButton btn, hidden;
	static Container classicContent;
	static Rectangle classicFrame, classicCard;
	static TestEditor editor;

	static void tool(String name) { TBButtonListener.ChangeTool(PCARD.pc.intl.getToolText(name), null); }

	static void setUp() throws Exception {
		System.setProperty("hz.theme", "light"); //the machine's own appearance does not decide the checks (darkMode turns it dark)
		frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International(System.getProperty("language", "English"));
		PCARD.zoomChoice = DisplayZoom.ONE;
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null);
		frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
		frame.stack.file = Files.createTempDirectory("ide-test").resolve("_stack.xml").toFile();
		frame.stack.width = 400; frame.stack.height = 280;
		card = AuthoringUndoTest.setup(frame.stack);
		frame.stack.cardIdList.add(card.id);
		card.name = "Cover";
		card.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
		card.bg.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		frame.toolbar.tb.setSize(frame.toolbar.windowWidth(), GToolBar.WINDOW_HEIGHT);
		frame.mainPane.setPreferredSize(new Dimension(400, 280));
		frame.add(frame.mainPane); frame.pack(); frame.setLocation(60, 60); frame.setVisible(true);
		btn = new OButton(card, 1); btn.name = "Go"; btn.left = 20; btn.top = 20; btn.width = 100; btn.height = 30;
		hidden = new OButton(card, 3); hidden.name = "Secret"; hidden.left = 20; hidden.top = 200; hidden.width = 60; hidden.height = 20;
		AuthoringUndoTest.add(card, btn); AuthoringUndoTest.add(card, hidden);
		hidden.setVisible(false);
		OCard.reloadCurrentCard();
		classicContent = frame.getContentPane();
		classicFrame = frame.getBounds();
		classicCard = WindowUI.cardWindowRect();
	}

	/** With the IDE, the palette shown while browsing has five tools: Browse, Button, Field, Shape, Paint (no paint tools or swatches). */
	static void compactPalette() {
		Container bar = frame.toolbar.tb.getContentPane();
		java.util.List<String> shown = new java.util.ArrayList<>();
		for (Component c : bar.getComponents())
			if (c.isVisible() && c instanceof javax.swing.AbstractButton) shown.add(c.getName());
		check(shown.equals(java.util.List.of("Browse", "Button", "Field", "Shape", "Paint")), "five tools: " + shown);
		check(!frame.fore.isVisible() && !frame.pat.isVisible(), "no colour or pattern buttons");
		check(frame.toolbar.windowWidth() < GToolBar.WINDOW_WIDTH / 3, "a short palette: " + frame.toolbar.windowWidth());
		if (System.getProperty("out") != null) try {
			frame.toolbar.tb.setSize(frame.toolbar.windowWidth(), GToolBar.WINDOW_HEIGHT);
			BufferedImage image = new BufferedImage(frame.toolbar.windowWidth(), GToolBar.WINDOW_HEIGHT, BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D g = image.createGraphics();
			frame.toolbar.tb.getContentPane().setSize(frame.toolbar.windowWidth(), GToolBar.WINDOW_HEIGHT); frame.toolbar.tb.getContentPane().printAll(g);
			g.dispose();
			Files.createDirectories(java.nio.file.Path.of(System.getProperty("out")));
			javax.imageio.ImageIO.write(image, "png", java.nio.file.Path.of(System.getProperty("out"), "palette.png").toFile());
		} catch (java.io.IOException e) { throw new RuntimeException(e); }
		javax.swing.AbstractButton paint = null;
		for (Component c : bar.getComponents()) if ("Paint".equals(c.getName())) paint = (javax.swing.AbstractButton) c;
		paint.doClick();
		check(GIde.active && GIde.paintMode() && GIde.currentToolName().equals(GIde.lastPaintTool()), "Paint paints with the last paint tool, in the IDE: " + GIde.currentToolName());
		check(paint.isSelected(), "Paint is highlighted for a paint tool");
		TBButtonListener.ChangeTool(PCARD.pc.intl.getToolText("Browse"), null);
		check(!GIde.active && !paint.isSelected(), "Browse: back to the card window, Paint not highlighted");
	}

	/** The floating tool palette shown, an editing tool (the IDE hides it), Browse: the palette is there again. */
	static void paletteAcrossIde() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			java.awt.Point at = GIde.toolPaletteTopLeft(frame.toolbar.windowWidth(), GToolBar.WINDOW_HEIGHT); //as show tool window does
			frame.toolbar.tb.setBounds(at.x, at.y, frame.toolbar.windowWidth(), GToolBar.WINDOW_HEIGHT);
			frame.toolbar.tb.setVisible(true);
		});
		for (int i = 0; i < 5; i++) SwingUtilities.invokeAndWait(() -> {});
		SwingUtilities.invokeAndWait(() -> {
			check(frame.toolbar.tb.isVisible(), "show tool window shows the palette");
			//the message box (or the palette itself) made active: the palette stays, and coming back keeps it
			java.awt.Window other = GMsg.msg != null ? GMsg.msg : frame.toolbar.tb;
			frame.dispatchEvent(new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_DEACTIVATED, other, 0, 0));
			check(frame.toolbar.tb.isVisible(), "the palette stays while the message box is in front");
			frame.dispatchEvent(new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_ACTIVATED, other, 0, 0));
			check(frame.toolbar.tb.isVisible(), "the palette stays when the card window is active again");
			//another program in front: the palette goes, and comes back with the card window
			frame.dispatchEvent(new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_DEACTIVATED));
			check(!frame.toolbar.tb.isVisible(), "the palette goes while another program is in front");
			frame.dispatchEvent(new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_ACTIVATED));
			check(frame.toolbar.tb.isVisible(), "the palette comes back with the card window");
			//macOS: pressing a tool on the palette deactivates the card window for a moment (the palette goes) before the
			//button tool is chosen
			frame.dispatchEvent(new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_DEACTIVATED));
			tool("Button");
			check(GIde.active, "the button tool shows the IDE");
			check(!frame.toolbar.tb.isVisible(), "the IDE hides the floating palette");
			//the card window deactivated while the IDE is shown and again as it is left (focus moving between the panes)
			frame.dispatchEvent(new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_DEACTIVATED));
			GIde.toggleEditMode();
			check(!GIde.active, "Edit Mode leaves the IDE");
			frame.dispatchEvent(new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_DEACTIVATED));
			frame.dispatchEvent(new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_ACTIVATED));
		});
		for (int i = 0; i < 5; i++) SwingUtilities.invokeAndWait(() -> {});
		Thread.sleep(300);
		SwingUtilities.invokeAndWait(() -> {
			check(frame.toolbar.tb.isVisible(), "the palette is shown again after Edit Mode");
			frame.toolbar.tb.setVisible(false);
		});
	}

	/** A script's choose … tool (the script thread: ChangeTool off the event thread) changes the tool, not the layout. */
	static void scriptChoose() throws Exception {
		Thread t = new Thread(() -> TBButtonListener.ChangeTool(PCARD.pc.intl.getToolText("Button"), null));
		t.start(); t.join();
		SwingUtilities.invokeAndWait(() -> {
			check(AuthTool.tool instanceof ButtonTool, "the script chose the button tool");
			check(!GIde.active, "a script's choose does not show the IDE");
			check(frame.getContentPane() == classicContent, "the classic layout stays");
		});
		t = new Thread(() -> TBButtonListener.ChangeTool(PCARD.pc.intl.getToolText("Browse"), null));
		t.start(); t.join();
	}

	static void enter() {
		frame.setResizable(false); //a stack's card window of a fixed size
		tool("Button");
		check(frame.isResizable(), "the IDE's window can be resized");
		frame.setResizable(false);
		check(frame.isResizable(), "a script's resizable is the classic window's, not the IDE's");
		check(find(frame.getContentPane(), JButton.class, "ideBrowse").getIcon() != null, "Browse has the browse tool's hand");
		check(GIde.active, "the user's choice of the button tool shows the IDE");
		check(frame.getContentPane() != classicContent, "the window is laid out as the IDE");
		check(SwingUtilities.isDescendingFrom(frame.mainPane, frame.getContentPane()) && frame.mainPane.getParent().getName().equals("ideCanvas"),
			"the card is in the IDE's card tab");
		check(classicCard.equals(WindowUI.cardWindowRect()), "scripts see the classic card window: " + WindowUI.cardWindowRect());
		check(!frame.toolbar.tb.isVisible(), "the floating tool palette is not shown with the IDE");
		// a script's move of the card window moves the classic window, not the IDE
		Rectangle ide = frame.getBounds();
		frame.setBounds(classicFrame.x + 30, classicFrame.y + 20, classicFrame.width, classicFrame.height);
		check(frame.getBounds().equals(ide), "the IDE's frame stays where it is");
		Rectangle moved = WindowUI.cardWindowRect();
		check(moved.x == classicCard.x + 30 && moved.y == classicCard.y + 20, "the card window's rect follows the script: " + moved);
		check(WindowUI.windowOrigin().x == GIde.classicOrigin().x, "windowOrigin is the classic window's");
		// setLocation/setSize end in setBounds with the IDE's own size/place: the classic window keeps its other half
		// (a stack brought back from the IDE's stack list came back to a classic window of the IDE's size)
		Rectangle classic = GIde.scriptFrameBounds(frame);
		frame.setLocation(classic.x + 5, classic.y + 7);
		check(frame.getBounds().equals(ide), "the IDE's frame stays where it is");
		check(GIde.scriptFrameBounds(frame).equals(new Rectangle(classic.x + 5, classic.y + 7, classic.width, classic.height)),
			"a move keeps the classic window's size: " + GIde.scriptFrameBounds(frame));
		frame.setSize(classic.width + 10, classic.height);
		check(GIde.scriptFrameBounds(frame).equals(new Rectangle(classic.x + 5, classic.y + 7, classic.width + 10, classic.height)),
			"a resize keeps the classic window's place: " + GIde.scriptFrameBounds(frame));
		// the classic window is sized at the stack's zoom, whatever zoom the IDE shows the card at
		int keep = PCARD.ideScalePercent;
		PCARD.ideScalePercent = 50;
		try { frame.stack.setNewBounds(); } finally { PCARD.ideScalePercent = keep; }
		check(GIde.scriptFrameBounds(frame).equals(new Rectangle(classic.x + 5, classic.y + 7, classic.width, classic.height)),
			"the classic window keeps the stack's zoom: " + GIde.scriptFrameBounds(frame));
		frame.setBounds(classic);
	}

	@SuppressWarnings("unchecked")
	static void treeAndInspector() {
		JTree tree = find(frame.getContentPane(), JTree.class, "ideParts");
		check(tree != null, "the part tree");
		DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
		check(root.getChildCount() == 2, "the card and the background: " + root.getChildCount());
		DefaultMutableTreeNode cardNode = (DefaultMutableTreeNode) root.getChildAt(0);
		check(cardNode.getUserObject() == card && cardNode.getChildCount() == 2, "the card with its two parts, the hidden one too");
		int row = -1;
		for (int i = 0; i < tree.getRowCount(); i++) {
			Object u = ((DefaultMutableTreeNode) tree.getPathForRow(i).getLastPathComponent()).getUserObject();
			if (u == hidden) row = i;
		}
		check(row >= 0, "the hidden part is listed");
		tree.setSelectionRow(row);
		check(ButtonGUI.gui.tgtOBtn == hidden, "the hidden part is selected from the tree");
		check(AuthDialog.object == hidden, "the inspector shows it");
		check(AuthDialog.authDialog != null && !AuthDialog.authDialog.isVisible(), "no info window of its own");
		check(GIde.inspectorShows(), "the inspector has the settings");
	}

	/** Delete with a part chosen while the part tree has the focus (the card window's own listener hears nothing then): the
	 *  part goes. In the message line Delete stays the text's. */
	@SuppressWarnings("unchecked")
	static void deleteKey() {
		GUI.installGlobalKeyDispatcher();
		JTree tree = find(frame.getContentPane(), JTree.class, "ideParts");
		OButton gone = new OButton(card, 9); gone.name = "Gone"; gone.left = 200; gone.top = 20; gone.width = 80; gone.height = 24;
		AuthoringUndoTest.add(card, gone);
		OCard.reloadCurrentCard();
		check(GIde.active && AuthTool.tool instanceof ButtonTool, "the button tool in the IDE");
		ButtonGUI.gui.tgtOBtn = gone; ButtonGUI.gui.target = gone.getComponent();
		check(GIde.partKeysFrom(tree), "Delete on the part tree is for the chosen part");
		for (int code : new int[]{java.awt.event.KeyEvent.VK_BACK_SPACE, java.awt.event.KeyEvent.VK_DELETE}) {
			if (code == java.awt.event.KeyEvent.VK_DELETE) {
				gone = new OButton(card, 10); gone.name = "Gone too"; gone.left = 200; gone.top = 60; gone.width = 80; gone.height = 24;
				AuthoringUndoTest.add(card, gone);
				OCard.reloadCurrentCard();
				ButtonGUI.gui.tgtOBtn = gone; ButtonGUI.gui.target = gone.getComponent();
			}
			java.awt.event.KeyEvent down = new java.awt.event.KeyEvent(tree, java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code, java.awt.event.KeyEvent.CHAR_UNDEFINED);
			tree.dispatchEvent(down);
			tree.dispatchEvent(new java.awt.event.KeyEvent(tree, java.awt.event.KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, code, java.awt.event.KeyEvent.CHAR_UNDEFINED));
			check(down.isConsumed(), "the IDE takes Delete for the chosen part: " + code);
			check(!card.partsList.contains(gone) && !card.btnList.contains(gone), "the chosen part is deleted: " + code);
			check(ButtonGUI.gui.tgtOBtn == null, "nothing is chosen after it");
		}
		check(card.btnList.contains(btn) && card.btnList.contains(hidden), "the other parts stay");
		// the message line: Delete edits its text, the chosen part stays
		ButtonGUI.gui.tgtOBtn = btn; ButtonGUI.gui.target = btn.getComponent();
		javax.swing.JTextField line = find(frame.getContentPane(), javax.swing.JTextField.class, "ideMessage");
		check(!GIde.partKeysFrom(line), "the message line keeps its keys");
		java.awt.event.KeyEvent typed = new java.awt.event.KeyEvent(line, java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_BACK_SPACE, java.awt.event.KeyEvent.CHAR_UNDEFINED);
		line.dispatchEvent(typed);
		line.dispatchEvent(new java.awt.event.KeyEvent(line, java.awt.event.KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_BACK_SPACE, java.awt.event.KeyEvent.CHAR_UNDEFINED));
		check(card.btnList.contains(btn), "Delete in the message line leaves the chosen part");
		// the hidden part chosen from the tree again, as the next checks expect
		for (int i = 0; i < tree.getRowCount(); i++)
			if (((DefaultMutableTreeNode) tree.getPathForRow(i).getLastPathComponent()).getUserObject() == hidden) { tree.clearSelection(); tree.setSelectionRow(i); }
		check(ButtonGUI.gui.tgtOBtn == hidden, "the hidden part chosen again");
	}

	static void paint() {
		Rectangle foreBounds = frame.fore.getBounds();
		Container foreParent = frame.fore.getParent();
		tool("Pencil");
		check(GIde.active && GIde.paintMode(), "painting in the IDE");
		// Power Keys while the card pane has the focus (Back to Card gives it the focus): the card window's listener hears them
		GUI.installGlobalKeyDispatcher();
		boolean power = PaintTool.powerKeys, grid = PaintTool.drawingGrid;
		PaintTool.setPowerKeys(true);
		try {
			java.awt.event.KeyEvent g = new java.awt.event.KeyEvent(frame.mainPane, java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_G, 'g');
			frame.mainPane.dispatchEvent(g);
			frame.mainPane.dispatchEvent(new java.awt.event.KeyEvent(frame.mainPane, java.awt.event.KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_G, 'g'));
			check(g.isConsumed() && PaintTool.drawingGrid != grid, "the power key G on the card pane toggles the grid");
		} finally { PaintTool.drawingGrid = grid; PaintTool.setPowerKeys(power); }
		// double-clicks as in HyperCard (table 5-2): the rectangle toggles Draw Filled, the bucket shows the Patterns
		TBButton rect = find(frame.getContentPane(), TBButton.class, "Rect"), bucket = find(frame.getContentPane(), TBButton.class, "PaintBucket");
		check(rect != null && bucket != null, "the IDE's rectangle and bucket tools");
		boolean filled = frame.fill;
		rect.dispatchEvent(new MouseEvent(rect, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 5, 5, 2, false, MouseEvent.BUTTON1));
		check(frame.fill != filled, "a double-click on the rectangle toggles Draw Filled");
		rect.dispatchEvent(new MouseEvent(rect, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 5, 5, 2, false, MouseEvent.BUTTON1));
		check(frame.fill == filled, "and again back");
		rect.dispatchEvent(new MouseEvent(rect, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 5, 5, 1, true, MouseEvent.BUTTON3));
		check(frame.fill == filled, "the right button shows its options, Draw Filled unchanged");
		javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath(); //(the options pop-up closes)
		IdePaintSwatches swatches = find(frame.getContentPane(), IdePaintSwatches.class, "idePaintSwatches");
		swatches.showTab(IdePaintSwatches.FORE);
		bucket.dispatchEvent(new MouseEvent(bucket, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 5, 5, 2, false, MouseEvent.BUTTON1));
		check(IdePaintSwatches.tab == IdePaintSwatches.PATTERN, "a double-click on the bucket shows the Patterns tab: " + IdePaintSwatches.tab);
		swatches.showTab(IdePaintSwatches.FORE);
		tool("Pencil");
		JLabel target = find(frame.getContentPane(), JLabel.class, "idePaintTarget");
		check(target.getText().contains("Cover"), "the paint target names the card: " + target.getText());
		paintSwatches();
		Component c = frame.mainPane;
		int x0 = 100, y = 100;
		c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, x0, y, 1, false, MouseEvent.BUTTON1));
		for (int x = x0 + 1; x <= 140; x++)
			c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));
		c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 140, y, 1, false, MouseEvent.BUTTON1));
		BufferedImage surface = frame.getSurface();
		check((surface.getRGB(120, 100) >>> 24) != 0, "the pencil drew where the pointer was");
		check((surface.getRGB(120, 104) >>> 24) == 0, "and only there");
		//the zoom pop-up: any step, not only actual size and FatBits (user: 2x/4x could not be chosen)
		@SuppressWarnings("unchecked")
		javax.swing.JComboBox<String> zoom = find(frame.getContentPane(), javax.swing.JComboBox.class, "ideZoom");
		check("100%".equals(zoom.getSelectedItem()), "the zoom pop-up shows 100%: " + zoom.getSelectedItem());
		zoom.setSelectedItem("200%");
		check(frame.bit == 2, "200% zooms to 2x: " + frame.bit);
		zoom.setSelectedItem("400%");
		check(frame.bit == 4, "400% zooms to 4x: " + frame.bit);
		GMenuPaint.doMenu("Zoom Out");
		check(frame.bit == 3 && "300%".equals(zoom.getSelectedItem()), "Zoom Out shows in the pop-up: " + zoom.getSelectedItem());
		GMenuPaint.doMenu("FatBits");
		GMenuPaint.doMenu("FatBits");
		zoom.setSelectedItem("100%");
		check(frame.bit == 1, "100% back to actual size: " + frame.bit);
		tool("Button");
		check(frame.fore.getParent() == foreParent && frame.fore.getBounds().equals(foreBounds), "the palette's colour buttons stay where they are");
		check(!GIde.paintMode(), "back to the parts");
	}


	/** The inspector's Position and Size rows show all four values (English labels wrapped Top and Height out of sight). */
	/** The bar above the card: its buttons stay put whatever the card is called (the name comes after them), and the two-way
	 *  settings are check boxes (their state shows). */
	static void cardBar() {
		Component bg = find(frame.getContentPane(), javax.swing.JCheckBox.class, "ideBackground");
		Component fit = find(frame.getContentPane(), javax.swing.JCheckBox.class, "ideFit");
		JLabel label = find(frame.getContentPane(), JLabel.class, "ideCardLabel");
		check(bg != null && fit != null, "Background and Whole Card are check boxes");
		check(label.getX() > fit.getX() && fit.getX() > bg.getX(), "the card's name comes after the buttons: " + bg.getBounds() + " " + fit.getBounds() + " " + label.getBounds() + " in " + label.getParent().getSize());
		// in a 1100 px window the card's tab is 442 px wide: the buttons and the card's number and name fit it (Prev and Next
		// took 150 px, it read "Car…"). (Measured from the sizes they want: resizing the window here upset a later check.)
		Component buttons = ((Container) label.getParent()).getComponent(0);
		int wants = buttons.getPreferredSize().width + 4 + label.getPreferredSize().width;
		check(wants <= 442, "the bar and \"" + label.getText() + "\" fit 442 px: " + wants);
	}

	static boolean darkish(Color c) { return c != null && (c.getRed() + c.getGreen() + c.getBlue()) / 3 < 90; }

	/** Dark mode (the system's appearance; forced here): the IDE's own components go dark, what comes later too, and the
	 *  card stays as the stack has it; light again, everything is as it was. */
	static void darkMode() {
		Container root = frame.getContentPane();
		JButton browse = find(root, JButton.class, "ideBrowse");
		JTree tree = find(root, JTree.class, "ideParts");
		Color treeBefore = tree.getBackground(), cardBefore = frame.mainPane.getBackground(), partBefore = btn.getComponent().getBackground();
		Class<?> browseUI = browse.getUI().getClass();
		System.setProperty("hz.theme", "dark");
		try {
			IdeTheme.setDark(frame.getRootPane(), IdeTheme.wantDark());
			check(IdeTheme.isDark(), "dark mode is on");
			check(darkish(tree.getBackground()) && !darkish(tree.getForeground()), "the part tree is dark with light text: " + tree.getBackground());
			check(darkish(root.getBackground()), "the IDE's panels are dark: " + root.getBackground());
			check(darkish(find(root, javax.swing.JPanel.class, "ideCanvas").getBackground()), "round the card is dark");
			check(browse.getUI() instanceof IdeTheme.DarkButtonUI, "a button Aqua would draw light gets a dark one: " + browse.getUI());
			check(frame.mainPane.getBackground().equals(cardBefore) && btn.getComponent().getBackground().equals(partBefore)
				&& btn.getComponent().getClientProperty(IdeTheme.DARK) == null, "the card and its parts are the stack's, not styled");
			JLabel later = new JLabel("later");
			((Container) find(root, JLabel.class, "ideCardLabel").getParent()).add(later);
			check(!darkish(later.getForeground()), "what is added later is styled too: " + later.getForeground());
			later.getParent().remove(later);
			java.awt.Color red = new Color(170, 25, 25);
			JLabel status = find(root, JLabel.class, "ideCardLabel");
			Color statusBefore = status.getForeground();
			status.setForeground(red);
			IdeTheme.setDark(frame.getRootPane(), false);
			check(status.getForeground().equals(red), "a colour the code set while dark is what it gets back when light: " + status.getForeground());
			status.setForeground(statusBefore);
			check(!IdeTheme.isDark() && tree.getBackground().equals(treeBefore), "light again: the tree as it was");
			check(browse.getUI().getClass() == browseUI, "and the button's own UI back: " + browse.getUI());
			check(frame.mainPane.getBackground().equals(cardBefore), "the card untouched");
		} finally {
			System.setProperty("hz.theme", "light");
			IdeTheme.setDark(frame.getRootPane(), false);
		}
	}

	static void inspectorRowsFit() {
		frame.validate();
		for (String n : new String[]{"left", "top", "width", "height"}) {
			javax.swing.JSpinner sp = find(frame.getContentPane(), javax.swing.JSpinner.class, n);
			check(sp != null && sp.isShowing(), "the inspector has " + n);
			Container header = sp.getParent();
			while (header != null && !"partHeader".equals(header.getName())) header = header.getParent();
			Rectangle r = SwingUtilities.convertRectangle(sp.getParent(), sp.getBounds(), header);
			check(r.y >= 0 && r.y + r.height <= header.getHeight() && r.x >= 0 && r.x + r.width <= header.getWidth(),
				n + " lies inside the inspector: " + r + " in " + header.getSize());
		}
	}

	/** Tool > IDE Size: the IDE's text, rows and inspector grow; the card keeps its size; 100% puts every size back. */
	static void ideSize() {
		Container root = frame.getContentPane();
		JTree tree = find(root, JTree.class, "ideParts");
		JLabel label = find(root, JLabel.class, "ideCardLabel");
		javax.swing.JSpinner left = find(root, javax.swing.JSpinner.class, "left");
		float treeSize = tree.getFont().getSize2D(), labelSize = label.getFont().getSize2D();
		int row = tree.getRowHeight();
		java.awt.Font partFont = btn.getComponent().getFont();
		int leftHeight = left.getPreferredSize().height;
		// File > IDE Size in the bar on the screen (menuUpdate copies the menus): the five sizes, the current one chosen
		GMenu.menuUpdate(frame.menu.mb);
		JMenu sizes = null;
		JMenuBar bar = frame.getJMenuBar();
		for (int i = 0; i < bar.getMenuCount(); i++) {
			JMenu m = bar.getMenu(i);
			if (m == null || !m.getText().equals(frame.intl.getText("File"))) continue;
			for (Component k : m.getMenuComponents()) if (k instanceof JMenu && ((JMenu) k).getText().equals(frame.intl.getText("IDE Size"))) sizes = (JMenu) k;
		}
		check(sizes != null, "File has IDE Size");
		check(sizes.getItemCount() == IdeScale.CHOICES.length, "with the sizes: " + sizes.getItemCount());
		for (javax.swing.event.MenuListener l : sizes.getMenuListeners()) l.menuSelected(new javax.swing.event.MenuEvent(sizes));
		check(sizes.getItem(1).isSelected() && !sizes.getItem(4).isSelected(), "100% is the one chosen");
		sizes.getItem(4).doClick(0);
		try {
			check(IdeScale.percent() == 150, "choosing it sets the size: " + IdeScale.percent());
			check(Math.abs(tree.getFont().getSize2D() - treeSize * 1.5f) < 0.1f, "the part tree's text grows: " + tree.getFont());
			check(Math.abs(label.getFont().getSize2D() - labelSize * 1.5f) < 0.1f, "the card bar's text: " + label.getFont());
			check(row <= 0 || tree.getRowHeight() == Math.round(row * 1.5f), "and the tree's rows: " + tree.getRowHeight());
			check(btn.getComponent().getFont().equals(partFont), "the card's parts keep theirs");
			label.setFont(label.getFont().deriveFont(java.awt.Font.BOLD));
			JLabel later = new JLabel("later");
			java.awt.Font laterBase = later.getFont();
			label.getParent().add(later);
			check(Math.abs(later.getFont().getSize2D() - laterBase.getSize2D() * 1.5f) < 0.1f, "what is added later too: " + later.getFont());
			later.getParent().remove(later);
			javax.swing.JSpinner newLeft = find(root, javax.swing.JSpinner.class, "left");
			check(newLeft != null && newLeft.getPreferredSize().height > leftHeight, "the inspector is built again larger: " + newLeft.getPreferredSize());
			frame.validate();
			inspectorRowsFit();
			shotIde("ide-size-150");
		} finally {
			IdeScale.setPercent(100);
		}
		check(Math.abs(tree.getFont().getSize2D() - treeSize) < 0.01f && tree.getRowHeight() == row, "100%: the tree as it was: " + tree.getFont());
		check(Math.abs(label.getFont().getSize2D() - labelSize) < 0.01f, "the label too (a bold the code set kept its size): " + label.getFont());
		label.setFont(label.getFont().deriveFont(java.awt.Font.PLAIN));
		frame.validate();
		inspectorRowsFit();
	}

	/** Lets the panes' and the card's timers (100 and 200 ms) run. */
	static void settle() throws Exception { Thread.sleep(500); SwingUtilities.invokeAndWait(() -> frame.validate()); }

	/** The user drags the inner divider so that the right pane is {@code width} wide, and lets go of the mouse. */
	static void dragRight(int width) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JSplitPane inner = find(frame.getContentPane(), JSplitPane.class, "ideInnerSplit");
			inner.setDividerLocation(inner.getWidth() - inner.getDividerSize() - width);
			Component divider = null;
			for (Component c : inner.getComponents()) if (c instanceof javax.swing.plaf.basic.BasicSplitPaneDivider) divider = c;
			divider.dispatchEvent(new MouseEvent(divider, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 2, 2, 1, false, MouseEvent.BUTTON1));
		});
		settle();
	}

	static void ideWindow(int width) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try {
				java.lang.reflect.Field own = GIde.class.getDeclaredField("settingOwnBounds"); own.setAccessible(true);
				own.set(null, true);
				frame.setSize(width, frame.getHeight());
				own.set(null, false);
			} catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
		});
		settle();
	}

	/** The inspector's form is as wide as its pane (nothing cut off, no empty margins), and a small window's panes come back. */
	static void paneWidths() throws Exception {
		Rectangle was = frame.getBounds();
		ideWindow(1300);
		for (int w : new int[]{240, 300, 480}) {
			dragRight(w);
			SwingUtilities.invokeAndWait(() -> {
				check(inspectorWidth() == w, "the pane is " + w + " wide: " + inspectorWidth());
				inspectorRowsFit();
				Component form = find(frame.getContentPane(), JPanel.class, "partHeader");
				int spare = w - form.getWidth();
				check(spare >= 0 && spare <= 40, "the form fills a pane of " + w + ": " + form.getWidth());
			});
		}
		String version = frame.stack.createdByVersion;
		frame.stack.createdByVersion = ""; // a HyperZebraTalk stack: its forms have rows more (the state's was cut off)
		OField field = new OField(card, 20);
		field.name = "Notes";
		for (int w : new int[]{240, 270, 300, 480}) {
			dragRight(w);
			for (OObject o : new OObject[]{card, card.bg, frame.stack, btn, field}) {
				SwingUtilities.invokeAndWait(() -> {
					String kind = o == card ? "card" : o == card.bg ? "background" : o == btn ? "button" : o == field ? "field" : "stack";
					AuthDialog.openAuthDialog(frame, kind, o);
					frame.validate();
					JPanel state = find(frame.getContentPane(), JPanel.class, "stateRow");
					check(state != null && state.getComponentCount() == 4, "the " + kind + " has its state row");
					nothingCut(state.getParent(), "the " + kind + "'s form in a pane of " + w);
				});
			}
		}
		frame.stack.createdByVersion = version;
		SwingUtilities.invokeAndWait(() -> AuthDialog.openAuthDialog(frame, "button", btn));
		dragRight(150);
		SwingUtilities.invokeAndWait(() -> check(inspectorWidth() == 240, "never narrower than its contents: " + inspectorWidth()));
		dragRight(320);
		ideWindow(700);
		SwingUtilities.invokeAndWait(() -> check(inspectorWidth() >= 240, "a small window keeps the inspector: " + inspectorWidth()));
		check(PCARD.scalePercent() == 100, "and the card at its size: " + PCARD.scalePercent());
		ideWindow(1300);
		SwingUtilities.invokeAndWait(() -> check(inspectorWidth() == 320, "wide again, the inspector is as it was: " + inspectorWidth()));
		dragRight(300);
		ideWindow(was.width);
	}

	/** Each control in {@code c} lies inside what holds it (2 px over are the clear edge Aqua draws round a control). */
	static void nothingCut(Container c, String where) {
		for (Component k : c.getComponents()) {
			if (!k.isVisible() || k.getWidth() == 0) continue;
			check(k.getX() >= 0 && k.getY() >= 0 && k.getX() + k.getWidth() <= c.getWidth() + 2 && k.getY() + k.getHeight() <= c.getHeight() + 2,
				where + ": " + k.getClass().getSimpleName() + " " + k.getBounds() + " is cut off by " + c.getSize());
			if (k instanceof JPanel p) nothingCut(p, where);
		}
	}

	/** The card in the IDE is shown at a whole magnification whenever one fits. */
	static void wholeMagnification() {
		check(GIde.wholePercent(200, 165, 1) == 100, "2x does not fit: 1x, not 165%");
		check(GIde.wholePercent(200, 260, 1) == 200, "2x fits");
		check(GIde.wholePercent(150, Double.MAX_VALUE, 1) == 100, "a usual zoom of 150%: 1x");
		check(GIde.wholePercent(100, 87, 2) == 50, "a card larger than the tab on Retina: a card pixel is a screen pixel");
		check(GIde.wholePercent(100, 87, 1) == 85 && GIde.wholePercent(100, 10, 2) == 25, "else what shows it whole");
	}

	static void shotIde(String name) {
		if (System.getProperty("out") == null) return;
		try {
			java.nio.file.Path out = java.nio.file.Path.of(System.getProperty("out"));
			Files.createDirectories(out);
			frame.validate(); //(a changed inspector is laid out on a later turn)
			BufferedImage image = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D g = image.createGraphics();
			frame.getRootPane().paint(g);
			g.dispose();
			javax.imageio.ImageIO.write(image, "png", out.resolve(name + ".png").toFile());
		} catch (java.io.IOException e) { throw new RuntimeException(e); }
	}

	/** The paint pane: foreground, background, pattern, fill and transparency as tabs, the chosen one's palette open under them. */
	static void paintSwatches() {
		IdePaintSwatches sw = find(frame.getContentPane(), IdePaintSwatches.class, "idePaintSwatches");
		check(sw != null && sw.isShowing(), "the palettes are in the paint pane");
		Component tabs = sw.getComponent(0);
		java.util.function.IntConsumer tab = i -> {
			press(tabs, tabs.getWidth() * i / 5 + 5, 10, MouseEvent.BUTTON1);
			for (int k = 0; k < 2; k++) { sw.revalidate(); frame.validate(); } //(what the pane's queued relayout does after this step)
			check(IdePaintSwatches.tab == i, "tab " + i + " is chosen");
		};
		tab.accept(IdePaintSwatches.FORE);
		Container page = (Container) ((Container) sw.getComponent(1)).getComponent(0);
		Component grid = ((Container) page.getComponent(1)).getComponent(0); //(under the kind switch)
		check(grid.getWidth() > 150 && grid.getHeight() > 150, "the colour grid fills the pane's width: " + grid.getBounds());
		Color fore = frame.fore.color, back = frame.back.color;
		int cell = grid.getWidth() / IdePaintSwatches.COLOR_COLUMNS;
		press(grid, cell * 3 + cell / 2, cell * 2 + cell / 2, MouseEvent.BUTTON1);
		check(!frame.fore.color.equals(fore) && frame.back.color.equals(back), "the foreground tab picks the foreground colour: " + frame.fore.color);
		shotIde("ide-paint-fore");
		tab.accept(IdePaintSwatches.BACK);
		page = (Container) ((Container) sw.getComponent(1)).getComponent(0);
		grid = ((Container) page.getComponent(1)).getComponent(0);
		press(grid, cell * 5 + cell / 2, cell * 4 + cell / 2, MouseEvent.BUTTON1);
		check(!frame.back.color.equals(back), "the background tab picks the background colour: " + frame.back.color);
		check(CPButton.recentColors.size() >= 2, "both are recent colours");
		// the kind of palette: Oklab and RGB in the pane itself, the one chosen kept
		check(CompactColorChooserPanel.page() == 2, "the Mac colours first");
		for (int kind : new int[]{0, 1}) {
			Component kinds = find(sw, SegmentedSwitch.class);
			int[] x = {0};
			java.awt.FontMetrics fm = kinds.getFontMetrics(kinds.getFont());
			String[] names = {"Oklab", "RGB"};
			for (int k = 0; k < kind; k++) x[0] += fm.stringWidth(names[k]) + 20;
			press(kinds, x[0] + 8, 10, MouseEvent.BUTTON1);
			for (int k = 0; k < 2; k++) { sw.revalidate(); frame.validate(); }
			check(CompactColorChooserPanel.page() == kind, "palette kind " + kind + " chosen");
			javax.swing.JColorChooser chooser = find(sw, javax.swing.JColorChooser.class);
			check(chooser != null && chooser.isShowing(), "its chooser is in the pane");
			check(chooser.getWidth() <= sw.getWidth(), "and fits the pane: " + chooser.getWidth() + " of " + sw.getWidth());
			Color c = kind == 0 ? new Color(0x3366CC) : new Color(0x22AA44);
			chooser.setColor(c);
			check(frame.back.color.getRGB() == c.getRGB(), "the chooser sets the background colour: " + frame.back.color);
			frame.back.makeIcon(new Color(0x884422)); sw.refreshIfChanged();
			Color shown = chooser.getColor();
			check(Math.abs(shown.getRed() - 0x88) <= 2 && Math.abs(shown.getGreen() - 0x44) <= 2 && Math.abs(shown.getBlue() - 0x22) <= 2,
				"and follows a colour set elsewhere (Oklab rounds to its own steps): " + shown);
			check(frame.back.color.getRGB() == new Color(0x884422).getRGB(), "that colour stays as it was set: " + frame.back.color);
			shotIde(kind == 0 ? "ide-paint-oklab" : "ide-paint-rgb");
		}
		tab.accept(IdePaintSwatches.FORE);
		check(find(sw, javax.swing.JColorChooser.class) != null, "the other colour tab opens on the kind chosen");
		CompactColorChooserPanel.setPage(2);
		tab.accept(IdePaintSwatches.PATTERN);
		Component patterns = ((Container) sw.getComponent(1)).getComponent(0);
		int p = patterns.getWidth() / IdePaintSwatches.PATTERN_COLUMNS;
		press(patterns, p * 2 + p / 2, p + p / 2, MouseEvent.BUTTON1);
		check(frame.pat.pattern == 12, "pattern 13 (row 2, column 3 on its side) is chosen: " + frame.pat.pattern);
		shotIde("ide-paint-pattern");
		tab.accept(IdePaintSwatches.FILL);
		check(find(sw, GToolOptions.AngleDial.class) != null, "the fill tab has the gradient options");
		shotIde("ide-paint-fill");
		tab.accept(IdePaintSwatches.TRANSPARENCY);
		javax.swing.JSlider slider = find(sw, javax.swing.JSlider.class);
		check(slider != null, "the transparency tab has the slider");
		slider.setValue(40);
		check(PaintTool.alpha == 60, "the slider sets the transparency: " + PaintTool.alpha);
		PaintTool.alpha = 80; sw.refreshIfChanged();
		check(slider.getValue() == 20, "and follows a change made elsewhere: " + slider.getValue());
		PaintTool.alpha = 100; sw.refreshIfChanged();
		shotIde("ide-paint-transparency");
		tab.accept(IdePaintSwatches.FORE);
		frame.fore.makeIcon(fore); frame.back.makeIcon(back); frame.pat.select(11);
	}

	static <T extends Component> T find(Container c, Class<T> type) {
		for (Component k : c.getComponents()) {
			if (type.isInstance(k)) return type.cast(k);
			if (k instanceof Container) { T t = find((Container) k, type); if (t != null) return t; }
		}
		return null;
	}

	/** Five tools (Browse, Button, Field, Shape, Paint); the chosen one's sub-tools: paint tools, or the arrow and the kinds a drag draws. */
	static void subTools() {
		JPanel subs = find(frame.getContentPane(), JPanel.class, "ideSubTools");
		javax.swing.JToggleButton paint = find(frame.getContentPane(), javax.swing.JToggleButton.class, "Paint");
		check(subs != null && paint != null, "the sub-tool row and the Paint tool");
		tool("Button");
		frame.validate();
		javax.swing.JToggleButton arrow = find(subs, javax.swing.JToggleButton.class, "Button:select");
		javax.swing.JToggleButton check = find(subs, javax.swing.JToggleButton.class, "Button:9");
		check(arrow.isShowing() && check.isShowing() && arrow.isSelected(), "the button tool's kinds show, the arrow chosen");
		check(!find(subs, TBButton.class, "Pencil").isShowing(), "the paint tools are not shown with the button tool");
		check.doClick();
		check(ButtonGUI.drawStyle == 9 && check.isSelected(), "the check box kind is chosen");
		String how = International.t("{0}: drag on the card (a click: the usual size)", "");
		check(check.getToolTipText() != null && check.getToolTipText().contains(how.trim()), "its tip says how to draw one: " + check.getToolTipText());
		// a click (no drag) puts a check box of the usual size there (the press reads the real pointer: where it lands is not
		// known, only that all of it is on the card)
		int before = card.btnList.size();
		Component pane = frame.mainPane;
		pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, 200, 120, 1, false, MouseEvent.BUTTON1));
		pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 200, 120, 1, false, MouseEvent.BUTTON1));
		check(card.btnList.size() == before + 1, "a click put a button");
		OButton clicked = card.btnList.get(card.btnList.size() - 1);
		check(clicked.style == 9 && clicked.width == 128 && clicked.height == 32, "a check box of New Button's size: style " + clicked.style + ", " + clicked.width + "×" + clicked.height);
		check(clicked.left >= 0 && clicked.top >= 0 && clicked.left + 128 <= frame.stack.width && clicked.top + 32 <= frame.stack.height,
			"all of it on the card: " + clicked.left + "," + clicked.top);
		check(ButtonGUI.drawStyle == -1 && arrow.isSelected(), "after a click the arrow is chosen again");
		card.btnList.remove(clicked); card.partsList.remove(clicked);
		OCard.reloadCurrentCard();
		check.doClick();
		// a drag draws a check box (the drag timer reads the real pointer: the new button's size is set as it would)
		pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, 200, 120, 1, false, MouseEvent.BUTTON1));
		ButtonGUI.gui.target.setBounds(200, 120, 110, 24);
		pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 310, 144, 1, false, MouseEvent.BUTTON1));
		check(card.btnList.size() == before + 1, "the drag drew a button");
		OButton drawn = card.btnList.get(card.btnList.size() - 1);
		check(drawn.style == 9 && drawn.width >= 100, "a check box of the dragged size: style " + drawn.style + ", " + drawn.width);
		check(ButtonGUI.drawStyle == -1 && arrow.isSelected(), "the arrow is chosen again");
		shotIde("ide-subtools-button");
		// the field tool: a click puts a scrolling field of New Field's size
		tool("Field");
		frame.validate();
		javax.swing.JToggleButton scrolling = find(subs, javax.swing.JToggleButton.class, "Field:5");
		check(scrolling != null && scrolling.isShowing(), "the field tool's kinds show");
		scrolling.doClick();
		int fields = card.fldList.size();
		pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, 60, 40, 1, false, MouseEvent.BUTTON1));
		pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 60, 40, 1, false, MouseEvent.BUTTON1));
		check(card.fldList.size() == fields + 1, "a click put a field");
		OField clickedField = card.fldList.get(fields);
		check(clickedField.style == 5 && clickedField.width == 128 && clickedField.height == 128, "a scrolling field of New Field's size: style " + clickedField.style + ", " + clickedField.width + "×" + clickedField.height);
		check(clickedField.left >= 0 && clickedField.top >= 0 && clickedField.left + 128 <= frame.stack.width && clickedField.top + 128 <= frame.stack.height,
			"all of it on the card: " + clickedField.left + "," + clickedField.top);
		check(FieldGUI.drawStyle == -1 && find(subs, javax.swing.JToggleButton.class, "Field:select").isSelected(), "the field tool's arrow is chosen again");
		card.fldList.remove(clickedField); card.partsList.remove(clickedField);
		OCard.reloadCurrentCard();
		// the shape tool: a drag on the card draws the chosen kind
		tool("Shape");
		frame.validate();
		javax.swing.JToggleButton oval = find(subs, javax.swing.JToggleButton.class, "Shape:ellipse");
		check(oval.isShowing() && find(subs, javax.swing.JToggleButton.class, "Shape:select").isSelected(), "the shape kinds, the arrow chosen");
		check(ButtonGUI.drawStyle == -1, "another tool lets go of the button kind");
		oval.doClick();
		check(ShapeEditor.drawing && ShapeEditor.currentKind.equals("ellipse"), "the oval kind is chosen");
		int shapes = card.shapeList.size();
		Component canvas = null;
		for (Component k : frame.mainPane.getComponents()) if (k.getClass().getSimpleName().equals("Canvas")) canvas = k;
		check(canvas != null, "the shape tool's canvas");
		// a click puts an oval of New Shape's size (160×100) at the click, moved in to stay on the card
		java.awt.Point clickAt = new java.awt.Point(frame.mainPane.getWidth() - 10, 20);
		canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, clickAt.x, clickAt.y, 1, false, MouseEvent.BUTTON1));
		canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, clickAt.x, clickAt.y, 1, false, MouseEvent.BUTTON1));
		check(card.shapeList.size() == shapes + 1, "a click put a shape");
		OShape clickedShape = card.shapeList.get(shapes);
		check(clickedShape.kind.equals("ellipse") && clickedShape.width == 160 && clickedShape.height == 100,
			"an oval of New Shape's size: " + clickedShape.kind + " " + clickedShape.width + "×" + clickedShape.height);
		check(clickedShape.left == frame.stack.width - 160 && clickedShape.top == PCARD.toLogical(clickAt.y),
			"at the click, moved in from the right edge: " + clickedShape.left + "," + clickedShape.top);
		check(ShapeEditor.selected == clickedShape, "and chosen");
		check(!ShapeEditor.drawing && find(subs, javax.swing.JToggleButton.class, "Shape:select").isSelected(), "after a click the arrow is chosen again");
		card.shapeList.remove(clickedShape); card.partsList.remove(clickedShape);
		OCard.reloadCurrentCard();
		oval.doClick();
		for (Component k : frame.mainPane.getComponents()) if (k.getClass().getSimpleName().equals("Canvas")) canvas = k;
		canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, 220, 160, 1, false, MouseEvent.BUTTON1));
		canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, 300, 220, 1, false, MouseEvent.BUTTON1));
		canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 300, 220, 1, false, MouseEvent.BUTTON1));
		check(card.shapeList.size() == shapes + 1 && card.shapeList.get(shapes).kind.equals("ellipse"), "the drag drew an oval");
		check(!ShapeEditor.drawing && find(subs, javax.swing.JToggleButton.class, "Shape:select").isSelected(), "the arrow is chosen again");
		shotIde("ide-subtools-shape");
		// Paint: the paint tools as sub-tools, and the last one comes back
		paint.doClick();
		frame.validate();
		check(GIde.paintMode() && find(subs, TBButton.class, "Pencil").isShowing(), "Paint shows the paint tools");
		find(subs, TBButton.class, "Oval").doClick();
		tool("Button");
		paint.doClick();
		check(GIde.currentToolName().equals("Oval"), "Paint goes back to the last paint tool: " + GIde.currentToolName());
		shotIde("ide-subtools-paint");
		card.btnList.remove(drawn); card.partsList.remove(drawn);
		OShape oshape = card.shapeList.remove(shapes);
		card.partsList.remove(oshape);
		tool("Button");
		OCard.reloadCurrentCard();
	}

	/**
	 * The 3D tool: it edits the card's 3D space in the card with the IDE's panes kept (a node clicked with a part tool too),
	 * its nodes are in the part tree, the chosen one in the inspector; Esc goes back to the tool before.
	 */
	static ONode3D model3D;
	static void tool3DStart() {
		tool("Button");
		frame.validate();
		javax.swing.JToggleButton t3d = find(frame.getContentPane(), javax.swing.JToggleButton.class, "3D");
		check(t3d != null && t3d.isShowing(), "the 3D tool is in the strip");
		t3d.doClick();
		frame.validate();
		check(GIde.active && Scene3DCardEdit.active(), "the 3D tool edits the 3D space, the IDE stays");
		check(GIde.currentToolName().equals("3D") && t3d.isSelected(), "the strip shows the 3D tool: " + GIde.currentToolName());
		JPanel subs = find(frame.getContentPane(), JPanel.class, "ideSubTools");
		javax.swing.JToggleButton move = find(subs, javax.swing.JToggleButton.class, "3D:move3d");
		javax.swing.JToggleButton turn = find(subs, javax.swing.JToggleButton.class, "3D:turn3d");
		check(move != null && move.isShowing() && move.isSelected(), "the 3D sub-tools show, Move chosen");
		turn.doClick();
		check(Scene3DCardEdit.view().ed.mode == Scene3DEditView.TURN, "Turn chooses the turning handles");
		Scene3DCardEdit.view().ed.key('w', false);
		check(move.isSelected(), "W shows Move chosen again");
		check(GIde.inspectorShows(), "the inspector shows the 3D space's settings");
		find(subs, JButton.class, "3D:model3d").doClick();
		Scene3DPart world = Scene3DWorld.of(card, false);
		check(world != null && world.nodes.size() == 1, "a new model in the card's space");
		model3D = world.nodes.get(0);
		check(GIde.active && Scene3DCardEdit.chosen() == model3D && GIde.currentToolName().equals("3D"), "it is chosen, the 3D tool still in use");
		check(findLabel(frame.getContentPane(), "(id " + model3D.id + ")") != null, "the inspector shows the model");
		Scene3DCardEdit.view().ed.onClose.run(); // Esc
	}

	static JLabel findLabel(Container c, String part) {
		for (Component k : c.getComponents()) {
			if (k instanceof JLabel l && l.getText() != null && l.getText().contains(part)) return l;
			if (k instanceof Container) { JLabel t = findLabel((Container) k, part); if (t != null) return t; }
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	static void tool3DClick() {
		check(!Scene3DCardEdit.active() && GIde.active && GIde.currentToolName().equals("Button"), "Esc goes back to the button tool in the IDE: " + GIde.currentToolName());
		// a press with the button tool on the model: the 3D tool, the model chosen, the panes stay (it went to the classic window)
		Scene3DPart world = Scene3DWorld.of(card, false);
		float[] sp = Pick3D.project(world.scene().camera, model3D.position[0], model3D.position[1], model3D.position[2], 400, 280);
		check(sp != null, "the model is in the card's view");
		check(PartToolSwitch.choose3D(Math.round(sp[0]), Math.round(sp[1]), "button"), "the press chooses the model");
		check(GIde.active && frame.getContentPane() != classicContent, "the IDE's layout stays");
		check(Scene3DCardEdit.chosen() == model3D && GIde.currentToolName().equals("3D"), "the 3D tool with the model chosen");
		check(findLabel(frame.getContentPane(), "(id " + model3D.id + ")") != null, "the inspector shows the model");
		Scene3DCardEdit.choose(null);
		check(findLabel(frame.getContentPane(), "(id " + model3D.id + ")") == null, "nothing chosen: the inspector shows the space");
	}

	@SuppressWarnings("unchecked")
	static void tool3DTree() {
		JTree tree = find(frame.getContentPane(), JTree.class, "ideParts");
		int row = -1;
		for (int i = 0; i < tree.getRowCount(); i++) {
			Object u = ((DefaultMutableTreeNode) tree.getPathForRow(i).getLastPathComponent()).getUserObject();
			if (u == model3D) row = i;
		}
		check(row >= 0, "the model is in the part tree");
		tree.setSelectionRow(row);
		check(Scene3DCardEdit.chosen() == model3D, "choosing its row chooses it in the 3D editing");
		check(findLabel(frame.getContentPane(), "(id " + model3D.id + ")") != null, "the inspector shows the model");
		shotIde("ide-3d-tool");
		// another tool ends the 3D editing
		tool("Button");
		check(!Scene3DCardEdit.active() && GIde.active && !GIde.currentToolName().equals("3D"), "the button tool ends the 3D editing");
		Scene3DWorld.of(card, false).removeNode(model3D);
		OCard.reloadCurrentCard();
	}

	/**
	 * The 3D tools' windows in the IDE: 3D Presets, 3D Look and 3D Shaders in the strip below the card (the card they change
	 * stays in view), one there at a time (the one before a tab behind the card's); a preset put while editing goes on with
	 * the same editing; a Look slider's moves one step to undo; a double-click on the space opens no info window over the IDE.
	 */
	static void tool3DWindows() {
		JPanel subs = find(frame.getContentPane(), JPanel.class, "ideSubTools");
		find(frame.getContentPane(), javax.swing.JToggleButton.class, "3D").doClick();
		find(subs, JButton.class, "3D:model3d").doClick();
		check(Scene3DCardEdit.active() && Scene3DCardEdit.chosen() != null, "a new model chosen in the 3D editing");
		check(Scene3DCardEdit.view().ed.onOpen == null, "in the IDE a double-click opens no info window (the inspector shows it)");
		JTabbedPane ideTabs = find(frame.getContentPane(), JTabbedPane.class, "ideTabs");
		JPanel dock = find(frame.getContentPane(), JPanel.class, "ideDock");
		try { GMenuBrowse.doMenu("3D Presets…"); } catch (xTalkException e) { throw new RuntimeException(e); }
		frame.validate();
		check(dock.isVisible() && find(dock, JButton.class, "ideUndock") != null, "3D Presets sits in the strip below the card");
		check(ideTabs.getSelectedIndex() == 0, "the card stays in front");
		java.util.List<Window> floating = new java.util.ArrayList<>();
		for (Window w : Window.getWindows()) if (w.isVisible() && w != frame && w instanceof java.awt.Dialog) floating.add(w);
		check(floating.isEmpty(), "no floating window: " + floating);
		// a preset put while the space is edited: the same editing goes on, the new thing chosen
		Scene3DEditView view = Scene3DCardEdit.view();
		JButton preset = null;
		for (JTabbedPane tp : all(dock, JTabbedPane.class)) if (tp.getTabCount() == 3)
			for (JButton b : all((Container) tp.getComponentAt(1), JButton.class)) if (b.getIcon() != null && preset == null) preset = b;
		check(preset != null, "the shelf's main things have buttons");
		ONode3D was = Scene3DCardEdit.chosen();
		preset.doClick();
		check(Scene3DCardEdit.view() == view && Scene3DCardEdit.chosen() != was && Scene3DCardEdit.chosen() != null, "the preset is chosen in the same editing");
		// 3D Look: the strip is its; the shelf a tab behind the card's
		OStack st = PCARD.pc.stack;
		String look = Scene3DLook.text(st);
		try { GMenuBrowse.doMenu("3D Look…"); } catch (xTalkException e) { throw new RuntimeException(e); }
		frame.validate();
		check(ideTabs.getSelectedIndex() == 0, "the card still in front");
		check(ideTabs.getTabCount() == 2 && ideTabs.getTitleAt(1).equals(International.t("3D Presets")), "the shelf is a tab now");
		javax.swing.JSlider exposure = null;
		for (javax.swing.JSlider s : all(dock, javax.swing.JSlider.class)) if (International.t("Exposure:").replace(":", "").equals(s.getAccessibleContext().getAccessibleName())) exposure = s;
		check(exposure != null, "the Look's exposure slider is in the strip");
		for (int i = 0; i < 5; i++) exposure.setValue(exposure.getValue() + 2);
		AuthoringUndo.endTyping(exposure);
		check(!Scene3DLook.text(st).equals(look), "the slider changes the look");
		JLabel shown = null;
		for (Component c : exposure.getParent().getComponents()) if (c instanceof JLabel l && l.getText().matches("-?[0-9.]+")) shown = l;
		check(shown != null && shown.getPreferredSize().height > 0, "the slider's value is shown beside it");
		AuthoringUndoView.perform(false);
		check(Scene3DLook.text(st).equals(look), "one Undo takes the whole drag back: " + Scene3DLook.text(st));
		AuthoringUndoView.perform(true);
		check(!Scene3DLook.text(st).equals(look), "Redo makes it again");
		Scene3DLook.restore(st, look);
		// ⤒ makes it a tab of its own, in front
		find(dock, JButton.class, "ideUndock").doClick();
		check(!dock.isVisible() && ideTabs.getSelectedIndex() == ideTabs.getTabCount() - 1, "⤒ makes the Look a tab in front");
		for (Window w : Window.getWindows()) if (w instanceof Look3DWindow || w instanceof Preset3DShelf) w.dispose();
		ideTabs.setSelectedIndex(0);
		check(ideTabs.getTabCount() == 1, "closed, their tabs go");
		tool("Button");
		Scene3DPart world = Scene3DWorld.of(card, false);
		if (world != null) for (ONode3D n : new java.util.ArrayList<>(world.nodes)) if (n.parentId == 0) world.removeNode(n);
		OCard.reloadCurrentCard();
	}
	static <T extends Component> java.util.List<T> all(Container c, Class<T> type) {
		java.util.List<T> out = new java.util.ArrayList<>();
		for (Component x : c.getComponents()) { if (type.isInstance(x)) out.add(type.cast(x)); if (x instanceof Container k) out.addAll(all(k, type)); }
		return out;
	}

	static void press(Component c, int x, int y, int button) {
		int mask = button == MouseEvent.BUTTON3 ? InputEvent.BUTTON3_DOWN_MASK : InputEvent.BUTTON1_DOWN_MASK;
		c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), mask, x, y, 1, button == MouseEvent.BUTTON3, button));
		c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, x, y, 1, false, button));
	}

	/** Paint, Edit Mode out and in (painting again), then a part tool: the cards and parts pane opens again. */
	static void paintRoundTrip() {
		JTree tree = find(frame.getContentPane(), JTree.class, "ideParts");
		Component pane = SwingUtilities.getAncestorOfClass(javax.swing.JSplitPane.class, tree); //the cards above the parts
		frame.validate();
		int before = pane.getWidth();
		check(before > 0, "the part tree is shown with the button tool");
		tool("Pencil");
		GIde.toggleEditMode();
		GIde.toggleEditMode();
		check(GIde.active && GIde.paintMode(), "Edit Mode paints again");
		tool("Button");
		frame.validate();
		check(pane.getWidth() == before, "the cards and parts have their width again: " + pane.getWidth() + " / " + before);
	}

	/** While the IDE is shown the message box is its message line, not the floating window. */
	static void messageLine() {
		check(GIde.showMessageLine(false), "the IDE takes the message box");
		frame.validate();
		check(find(frame.getContentPane(), javax.swing.JTextField.class, "ideMessage").isShowing(), "its message line is shown");
		check(GIde.showFindLine("find \"\"", 6), "and Find");
		check(find(frame.getContentPane(), javax.swing.JTextField.class, "ideMessage").getText().equals("find \"\""), "find goes to the line");
	}

	/** Command-Option-1 on the IDE's card (the focus on the part tree, not on the frame): the card's script opens as a tab. */
	static void cardScriptKey() {
		GUI.installGlobalKeyDispatcher();
		JTabbedPane tabs = find(frame.getContentPane(), JTabbedPane.class, "ideTabs");
		tabs.setSelectedIndex(0);
		int before = tabs.getTabCount();
		JTree tree = find(frame.getContentPane(), JTree.class, "ideParts");
		Component on = tree != null ? tree : frame.mainPane;
		int mods = (GMenu.isMacOSX() ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK) | InputEvent.ALT_DOWN_MASK;
		java.awt.event.KeyEvent ev = new java.awt.event.KeyEvent(on, java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(), mods,
			java.awt.event.KeyEvent.VK_1, java.awt.event.KeyEvent.CHAR_UNDEFINED);
		on.dispatchEvent(ev);
		check(ev.isConsumed(), "the IDE takes Command-Option-1 wherever the focus is");
		tabsBefore = before;
	}
	static int tabsBefore;
	static void cardScriptKeyOpened() {
		JTabbedPane tabs = find(frame.getContentPane(), JTabbedPane.class, "ideTabs");
		int before = tabsBefore;
		check(tabs.getTabCount() == before + 1, "Command-Option-1 opens the card's script as a tab: " + tabs.getTabCount());
		ScriptEditor se = null;
		for (Window w : Window.getWindows()) if (w instanceof ScriptEditor) se = (ScriptEditor) w;
		check(se != null, "a script editor");
		emptyScriptHint(se);
		se.dispose();
		check(tabs.getTabCount() == before, "its tab goes again");
		tabs.setSelectedIndex(0);
	}

	/** Grey pixels (not white, not the current line's blue) in the text part of a script area, below its first line. */
	static int hintPixels(ScriptArea area) {
		area.setSize(Math.max(area.getWidth(), 600), Math.max(area.getHeight(), 240));
		BufferedImage img = new BufferedImage(area.getWidth(), area.getHeight(), BufferedImage.TYPE_INT_RGB);
		java.awt.Graphics2D g = img.createGraphics(); area.paint(g); g.dispose();
		int n = 0;
		for (int y = 0; y < img.getHeight(); y++) for (int x = ScriptArea.MARKER_MARGIN + 4; x < img.getWidth(); x++) {
			Color c = new Color(img.getRGB(x, y));
			if (Math.abs(c.getRed() - c.getGreen()) < 12 && Math.abs(c.getGreen() - c.getBlue()) < 12 && c.getRed() > 60 && c.getRed() < 215) n++;
		}
		return n;
	}

	/**
	 * An empty script shows how to start, in grey: a card's an openCard handler, a button's mouseUp, the stack's openStack,
	 * and Complete's key. It is not text (the script stays empty) and goes with the first character typed.
	 */
	static void emptyScriptHint(ScriptEditor se) {
		ScriptArea area = ScriptEditor.selectedArea();
		check(area != null && area.getDocument().getLength() == 0, "the card's script is empty");
		String[] cardHint = ScriptArea.emptyHint(card);
		check(String.join("\n", cardHint).contains("on openCard\n") && cardHint[cardHint.length - 1].contains(ScriptArea.completeKey()),
			"a card's hint: an openCard handler and Complete's key: " + String.join(" / ", cardHint));
		check(String.join("\n", ScriptArea.emptyHint(btn)).contains("on mouseUp\n"), "a button's: mouseUp");
		check(String.join("\n", ScriptArea.emptyHint(frame.stack)).contains("on openStack\n"), "the stack's: openStack");
		int empty = hintPixels(area);
		check(empty > 200, "the empty script shows the hint: " + empty + " grey pixels");
		check(area.getText().isEmpty(), "the hint is not text");
		try { area.getDocument().insertString(0, "-", null); } catch (javax.swing.text.BadLocationException e) { throw new RuntimeException(e); }
		int typed = hintPixels(area);
		check(typed < empty / 4, "one character typed: the hint goes (" + typed + " grey pixels, " + empty + " before)");
		try { area.getDocument().remove(0, 1); } catch (javax.swing.text.BadLocationException e) { throw new RuntimeException(e); }
		// the handler pop-up: the card's usual messages to write (it was a grey "No Handlers" with nothing to choose)
		se.refreshHandlerPopup();
		ScriptArea.NewHandler open = null;
		for (int i = 0; i < se.handlerPopup.getItemCount(); i++) if (se.handlerPopup.getItemAt(i) instanceof ScriptArea.NewHandler n && n.message.equals("openCard")) open = n;
		check(se.handlerPopup.isEnabled() && open != null, "the empty script's pop-up offers openCard to write");
		se.handlerPopup.setSelectedItem(open);
		check(area.getText().equals("on openCard\n  \nend openCard"), "choosing it writes the handler: " + area.getText().replace("\n", "⏎"));
		check(area.getCaretPosition() == "on openCard\n  ".length(), "the caret on its empty line: " + area.getCaretPosition());
		se.refreshHandlerPopup();
		boolean still = false;
		for (int i = 0; i < se.handlerPopup.getItemCount(); i++) if (se.handlerPopup.getItemAt(i) instanceof ScriptArea.NewHandler n && n.message.equals("openCard")) still = true;
		check(!still && se.handlerPopup.getSelectedItem().toString().equals("on openCard"), "it is in the pop-up as a handler now, chosen");
		try { area.getDocument().remove(0, area.getDocument().getLength()); } catch (javax.swing.text.BadLocationException e) { throw new RuntimeException(e); }
		area.saved = true;
	}

	/** Runs the event queue for a while from the event thread (a Timer's turn comes). */
	static void pumpEvents(int millis) {
		java.awt.SecondaryLoop loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
		new javax.swing.Timer(millis, e -> { ((javax.swing.Timer) e.getSource()).stop(); loop.exit(); }).start();
		loop.enter();
	}

	/** The buttons of the inspector's action rows (the forms' Script…, Content…, Button List…) by their text. */
	static java.util.Map<String, JButton> inspectorActions() {
		frame.validate();
		java.util.Map<String, JButton> found = new java.util.HashMap<>();
		JPanel grid = find(frame.getContentPane(), JPanel.class, "inspectorActions");
		check(grid != null, "the inspector has its action rows");
		for (Component k : grid.getComponents()) if (k instanceof JButton b) found.put(b.getText(), b);
		return found;
	}

	/**
	 * What beginners missed in the inspector and around it: a field's Content… (its text without going to Browse); the card's
	 * buttons not cut off ("フィールドリス…") with Button List… choosing a part; the help's first topic; New Stack's folder and
	 * card sizes; the message path's last stop named HyperZebra.
	 */
	static void beginnerInfo() {
		// a field's Content… edits its text (TextEditor, as a button's Content…)
		OField f = new OField(card, 5); f.name = "Notes"; f.left = 200; f.top = 60; f.width = 120; f.height = 60;
		AuthoringUndoTest.add(card, f);
		f.setText("abc");
		OCard.reloadCurrentCard();
		check(GIde.pickPart(f) && AuthDialog.object == f, "the field is inspected");
		JButton content = find(frame.getContentPane(), JButton.class, "fieldContent");
		check(content != null && content.getText().equals(frame.intl.getDialogText("Content…")), "the field's inspector has Content…");
		content.doClick(0);
		TextEditor te = null;
		for (Window w : Window.getWindows()) if (w instanceof TextEditor t && t.isVisible()) te = t;
		check(te != null && te.area.getText().equals("abc"), "Content… opens the field's text");
		check(te.getTitle().contains(ScriptIndex.label(f)), "its window says what it edits: " + te.getTitle());
		te.area.setText("typed");
		check(f.getText().equals("typed"), "what is typed there is the field's text: " + f.getText());
		te.dispose();
		card.partsList.remove(f); card.fldList.remove(f);
		OCard.reloadCurrentCard();

		// the card's form: every button whole, the empty cell beside Script… gone
		check(GIde.pickPart(card) && AuthDialog.object == card, "the card is inspected");
		java.util.Map<String, JButton> actions = inspectorActions();
		String buttonList = frame.intl.getDialogText("Button List…"), fieldList = frame.intl.getDialogText("Field List…");
		check(actions.containsKey(buttonList) && actions.containsKey(fieldList), "Button List… and Field List…: " + actions.keySet());
		for (JButton b : actions.values())
			check(b.getWidth() >= b.getPreferredSize().width, "\"" + b.getText() + "\" is not cut off: " + b.getWidth() + " < " + b.getPreferredSize().width);

		// Button List… is a list to choose from: the part chosen is selected (it was text only)
		int at = card.btnList.indexOf(btn);
		javax.swing.Timer chooser = new javax.swing.Timer(30, null);
		boolean[] shown = {false};
		chooser.addActionListener(e -> {
			for (Window w : Window.getWindows()) {
				if (!(w instanceof javax.swing.JDialog d) || !"partListDialog".equals(d.getName()) || !d.isShowing()) continue;
				chooser.stop(); shown[0] = true;
				@SuppressWarnings("unchecked")
				javax.swing.JList<String> list = find(d.getContentPane(), javax.swing.JList.class, "partList");
				list.setSelectedIndex(at);
				find(d.getContentPane(), JButton.class, "partListOK").doClick(0);
			}
		});
		chooser.start();
		actions.get(buttonList).doClick(0);
		chooser.stop();
		check(shown[0], "Button List… shows the list");
		check(ButtonGUI.gui.tgtOBtn == btn && AuthDialog.object == btn, "the button chosen there is selected and inspected");
		java.util.List<String> rows = AuthDialog.cardListRows(frame.stack, frame.intl);
		check(rows.size() == frame.stack.cardIdList.size() && rows.get(0).contains("Cover") && rows.get(0).contains(Integer.toString(card.id)),
			"Card List… rows: number, id, name: " + rows);

		// the help starts with making a stack; Go > Help opens it
		check(GHelpWindow.topics().get(0).id.equals(GHelpWindow.TOPIC_FIRST_STACK), "the first help topic is the first stack");
		check(GHelpWindow.topics().get(0).bodyEn.contains("New Stack"), "it tells how to make one");

		// New Stack: Documents first (not the hidden HyperZebra HD), the card size chosen
		java.io.File documents = new java.io.File(System.getProperty("user.home"), "Documents");
		documents.mkdirs();
		check(GMenuBrowse.newStackFolder().equals(documents), "New Stack saves in Documents: " + GMenuBrowse.newStackFolder());
		javax.swing.JComboBox<String> sizes = GMenuBrowse.newStackSizeChoice();
		check(sizes.getItemCount() == GMenuBrowse.NEW_STACK_SIZES.length && sizes.getSelectedIndex() == 0
			&& GMenuBrowse.NEW_STACK_SIZES[0][0] == 512 && GMenuBrowse.NEW_STACK_SIZES[0][1] == 342, "HyperCard's 512×342 first");

		// a stack New Stack made opens in the IDE once it is the one shown (it opened in the classic window, no tools)
		GIde.toggleEditMode();
		check(!GIde.active, "the classic window before");
		GIde.editWhenOpened(new java.io.File("elsewhere.hzb"));
		GIde.editWhenOpened(StackBundle.host(frame.stack.file));
		long until = System.currentTimeMillis() + 3000;
		while (!GIde.active && System.currentTimeMillis() < until) pumpEvents(50);
		check(GIde.active && frame.getContentPane() != classicContent, "the new stack opens in the IDE");

		// the message path ends at HyperZebra
		check(ScriptIndex.label(null).equals("HyperZebra"), "the path's last stop: " + ScriptIndex.label(null));
		GIde.pickPart(card);
	}

	/**
	 * The card list: a one-card stack says in grey how to add a card; a right-click shows the card menu (New Card, Copy, Paste,
	 * Delete, Card Info…, Script…), whose items are the menu bar's (doMenu goes to the card first).
	 */
	static void cardListMenu() {
		@SuppressWarnings("unchecked")
		javax.swing.JList<Integer> list = find(frame.getContentPane(), javax.swing.JList.class, "ideCards");
		check(list != null && list.getModel().getSize() == 1, "the card list has the one card");
		list.setSize(Math.max(list.getWidth(), 180), Math.max(list.getHeight(), 200));
		BufferedImage img = new BufferedImage(list.getWidth(), list.getHeight(), BufferedImage.TYPE_INT_RGB);
		java.awt.Graphics2D g = img.createGraphics(); list.paint(g); g.dispose();
		Rectangle row = list.getCellBounds(0, 0);
		int grey = 0;
		for (int y = row.y + row.height; y < img.getHeight(); y++) for (int x = 0; x < img.getWidth(); x++) {
			Color c = new Color(img.getRGB(x, y));
			if (c.getRed() > 60 && c.getRed() < 215 && Math.abs(c.getRed() - c.getBlue()) < 12) grey++;
		}
		check(grey > 40, "under the one card, the hint how to add one: " + grey + " grey pixels");
		// a card with no name: its number and "(no name)", not its id ("1  id 5494")
		String named = card.name;
		card.name = "";
		@SuppressWarnings("unchecked")
		javax.swing.ListCellRenderer<Object> rowRenderer = (javax.swing.ListCellRenderer<Object>) (javax.swing.ListCellRenderer<?>) list.getCellRenderer();
		@SuppressWarnings("unchecked")
		javax.swing.JList<Object> asObjects = (javax.swing.JList<Object>) (javax.swing.JList<?>) list;
		String row0 = ((JLabel) rowRenderer.getListCellRendererComponent(asObjects, card.id, 0, false, false)).getText();
		card.name = named;
		check(row0.contains(International.t("(no name)")) && !row0.contains("id " + card.id), "an unnamed card's row: " + row0);

		javax.swing.JPopupMenu menu = GIde.cardMenu(frame.stack, card.id);
		java.util.Map<String, javax.swing.JMenuItem> items = new java.util.HashMap<>();
		for (Component k : menu.getComponents()) if (k instanceof javax.swing.JMenuItem mi) items.put(mi.getName(), mi);
		for (String name : new String[]{"New Card", "Copy Card", "Paste Card", "Delete Card", "Card Info…", "Card Script"})
			check(items.containsKey(name), "the card menu has " + name + ": " + items.keySet());
		check(items.get("New Card").getText().equals(frame.intl.getText("New Card")), "named as in the Edit menu");
		check(!items.get("Delete Card").isEnabled(), "Delete Card is off on the only card");
		check(items.get("Paste Card").isEnabled() == CardClipboard.hasCard(), "Paste Card only with a card copied");
		synchronized (TTalk.messageList) { TTalk.messageList.clear(); }
		items.get("New Card").doClick(0);
		synchronized (TTalk.messageList) {
			check(TTalk.messageList.size() == 1, "New Card sends one message: " + TTalk.messageList.size());
			Message m = TTalk.messageList.remove(0);
			check(m.message.equals("doMenu") && m.object == card && m.params.length == 2
				&& m.params[0].equals(frame.intl.getText("New Card")) && m.params[1].equals(frame.intl.getText("Edit")),
				"doMenu \"New Card\", \"Edit\" to the card, as the menu bar sends it: " + m.message + " " + java.util.Arrays.toString(m.params));
		}

		// a right-click on the list shows it
		Rectangle at = list.getCellBounds(0, 0);
		list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), InputEvent.BUTTON3_DOWN_MASK,
			at.x + 10, at.y + at.height / 2, 1, true, MouseEvent.BUTTON3));
		javax.swing.JPopupMenu shown = null;
		for (Window w : Window.getWindows()) {
			javax.swing.JPopupMenu p = w instanceof javax.swing.RootPaneContainer r
				? find(r.getRootPane().getLayeredPane(), javax.swing.JPopupMenu.class, "ideCardMenu") : null;
			if (p != null && p.isVisible()) shown = p;
		}
		check(shown != null, "a right-click on the card list shows the card menu");
		shown.setVisible(false);
	}

	static void hostedEditor() {
		int inspector = inspectorWidth();
		editor = new TestEditor(frame.stack);
		editor.setVisible(true);
		JTabbedPane tabs = find(frame.getContentPane(), JTabbedPane.class, "ideTabs");
		check(tabs.getTabCount() == 2 && tabs.getSelectedIndex() == 1, "the editor is a tab, chosen");
		check(!editor.isVisible(), "its window is not shown");
		check(frame.getRootPane().getJMenuBar() == editor.bar, "its menu bar is shown while its tab is chosen");
		check(frame.getJMenuBar() != editor.bar && frame.getJMenuBar().getMenuCount() > 0, "the card's menus are still changed through getJMenuBar");
		tabs.setSelectedIndex(0);
		check(frame.getRootPane().getJMenuBar() == frame.getJMenuBar(), "the card tab has the card's menu bar");
		// the side panes come back as they were (the inspector came back wider by the left pane's width)
		check(inspectorWidth() == inspector, "the inspector keeps its width: " + inspectorWidth() + " (was " + inspector + ")");
		tabs.setSelectedIndex(1);
		// Back to Card (the script editor's Navigate menu): the card tab, the editor still a tab
		check(tabs.getIconAt(0) != null, "the card tab has the card picture (told apart from a card's script tab)");
		check(GIde.showCard() && tabs.getSelectedIndex() == 0 && tabs.getTabCount() == 2, "Back to Card chooses the card tab and keeps the editor");
		check(frame.getRootPane().getJMenuBar() == frame.getJMenuBar(), "with the card's menus");
		tabs.setSelectedIndex(1);
	}

	/** The inspector's width as laid out (the inner split's right part). */
	static int inspectorWidth() {
		frame.validate();
		JSplitPane inner = find(frame.getContentPane(), JSplitPane.class, "ideInnerSplit");
		return inner.getWidth() - inner.getDividerLocation() - inner.getDividerSize();
	}

	static void browseAndBack() {
		Rectangle classicNow = GIde.scriptFrameBounds(frame);
		GIde.toggleEditMode();
		check(!GIde.active, "Edit Mode leaves the IDE");
		check(AuthTool.tool == null && frame.tool == null, "with the browse tool");
		check(frame.getContentPane() == classicContent && frame.mainPane.getParent() == classicContent, "the classic layout is back");
		check(frame.getBounds().equals(classicNow), "where the script put the card window: " + frame.getBounds());
		check(!frame.isResizable(), "the classic window is fixed in size again, as the stack has it");
		check(frame.getRootPane().getJMenuBar() == frame.getJMenuBar(), "the card's menu bar");
		check(!editor.isVisible() && editor.getContentPane().getComponentCount() == 1, "the editor got its content back and stays hidden");
		GIde.toggleEditMode();
		check(GIde.active && AuthTool.tool instanceof ButtonTool, "Edit Mode: the IDE with the tool it had");
		JTabbedPane tabs = find(frame.getContentPane(), JTabbedPane.class, "ideTabs");
		check(tabs.getTabCount() == 2, "the editor's tab is back");
		check(tabs.getSelectedIndex() == 1, "and in front, as when the IDE was left: " + tabs.getSelectedIndex());
		// browsing from the script tab, then choosing a tool: the card in front (the tool is for the card), the script still a tab
		GIde.toggleEditMode();
		check(!GIde.active, "Edit Mode from the script tab leaves the IDE");
		tool("Button");
		check(GIde.active && tabs.getTabCount() == 2, "a tool chosen: the IDE with the editor's tab");
		check(tabs.getSelectedIndex() == 0, "but the card tab in front: " + tabs.getSelectedIndex());
		check(frame.getRootPane().getJMenuBar() == frame.getJMenuBar(), "with the card's menus");
		editor.dispose();
		check(tabs.getTabCount() == 1, "a disposed editor's tab goes");
	}

	/** Browse (SAVE-INSPECT-SPEC-ja.md §5.1): the browse tool with the IDE kept, Running Objects on the right (the card's
	 *  parts in its tree, a part picked on the card, its property rows, the frame drawn round it, the notice when a script is
	 *  saved); another tool ends playing, and Edit Mode leaves the IDE. */
	/** While it is played in the IDE (PATHFINDING-2D-SPEC-ja.md §9): the way of the chosen sprite as a line over the card, and what
	 *  walk2D can go on (the closed cells red) with the Walkable button */
	static void wayShown() throws Exception {
		OCard card = PCARD.pc.stack.curCard;
		OShape[] rock = new OShape[1];
		String made = frame.stack.createdByVersion;
		frame.stack.createdByVersion = ""; // (a HyperCard stack has no sprites)
		check(TTalk.spritesOn(), "the sprite words");
		SwingUtilities.invokeAndWait(() -> {
			find(frame.getContentPane(), JButton.class, "ideBrowse").doClick();
			check(GIde.playing, "playing");
			rock[0] = OShape.create(card, 951, "rectangle");
			rock[0].setSize(20, 120); rock[0].setTopLeft(190, 60); rock[0].obstacle = true; rock[0].setVisible(true);
			card.shapeList.add(rock[0]);
		});
		onScript("create sprite \"Wanderer\"", "set the rect of sprite \"Wanderer\" to 100,110,112,122", "set the walkSpeed of sprite \"Wanderer\" to 2", "walk2D sprite \"Wanderer\" to 300,116");
		SwingUtilities.invokeAndWait(() -> {
			OSprite s = SpriteLayer.find(card, "Wanderer", false);
			check(s != null && Walk2D.walking(s), "it walks");
			RunningObjectsPane.choose(s, true);
			double[][] way = Walk2D.ahead(s);
			check(way != null && way.length > 2 && way[way.length - 1][0] == 300, "its way round the rock");
			double[] turn = way[1];
			Point at = PCARD.toPhysical((int) Math.round(turn[0]), (int) Math.round(turn[1]), 0, 0).getLocation();
			check(pink(at) > 4, "the line goes through where it turns: " + pink(at));
			Point off = PCARD.toPhysical(200, 250, 0, 0).getLocation();
			check(pink(off) == 0, "and not elsewhere");
			find(frame.getContentPane(), javax.swing.JToggleButton.class, "runningGround").doClick();
		});
		for (int i = 0; i < 100 && RunningObjectsPane.groundNow() == null; i++) { Thread.sleep(20); SwingUtilities.invokeAndWait(() -> {}); }
		SwingUtilities.invokeAndWait(() -> {
			Walk2D.Shown m = RunningObjectsPane.groundNow();
			check(m != null && m.cost()[(int) (100 / m.ch()) * m.cols() + (int) (200 / m.cw())] == 0, "the ground read: the rock's cells closed");
			Point in = PCARD.toPhysical(200, 100, 0, 0).getLocation(), out = PCARD.toPhysical(260, 100, 0, 0).getLocation();
			BufferedImage with = cardNow();
			find(frame.getContentPane(), javax.swing.JToggleButton.class, "runningGround").doClick();
			check(RunningObjectsPane.groundNow() == null, "not shown any more");
			BufferedImage without = cardNow();
			check(with.getRGB(in.x, in.y) != without.getRGB(in.x, in.y) && with.getRGB(out.x, out.y) == without.getRGB(out.x, out.y), "the closed cells are coloured, the others are not");
			if (System.getProperty("out") != null) try { java.nio.file.Files.createDirectories(java.nio.file.Path.of(System.getProperty("out"))); javax.imageio.ImageIO.write(with, "png", new java.io.File(System.getProperty("out"), "ide-way.png")); } catch (java.io.IOException e) { throw new RuntimeException(e); }
		});
		onScript("delete sprite \"Wanderer\"");
		SwingUtilities.invokeAndWait(() -> { card.shapeList.remove(rock[0]); frame.stack.createdByVersion = made; tool("Button"); check(!GIde.playing, "the tool again"); });
	}
	/** While it is played in the IDE (DIALOGUE-SPEC-ja.md §10): the dialogue that goes on in Running Objects, with its variables */
	static void dialogueShown() throws Exception {
		OCard card = PCARD.pc.stack.curCard;
		String made = frame.stack.createdByVersion, had = String.join("\n", card.getScript());
		frame.stack.createdByVersion = ""; // (a HyperCard stack has no dialogues)
		boolean pauses = frame.stack.pauseWhenInactive;
		frame.stack.pauseWhenInactive = false; // (it stands still while another test's window is in front: GameLoop.inactive)
		SwingUtilities.invokeAndWait(() -> {
			card.setScript("dialogue \"asked\"\n  ! put 3 into coins\n  ! wait until the number of chars of coins > 1\n  ! put coins into it\nend dialogue");
			find(frame.getContentPane(), JButton.class, "ideBrowse").doClick();
			check(GIde.playing && runningGroup("Dialogue") == null, "no dialogue in the tree before one starts");
		});
		onScript("start dialogue \"asked\"");
		for (int i = 0; i < 200 && (Dialogues.state().size() < 5 || runningGroup("Dialogue") == null); i++) { Thread.sleep(20); SwingUtilities.invokeAndWait(() -> {}); }
		SwingUtilities.invokeAndWait(() -> {
			javax.swing.JTree tree = find(frame.getContentPane(), javax.swing.JTree.class, "runningTree");
			check(runningGroup("Dialogue") != null, "in the tree once one has");
			tree.setSelectionPath(new javax.swing.tree.TreePath(runningGroup("Dialogue").getPath()));
		});
		for (int i = 0; i < 200 && RunningObjectsPane.rowsNow().size() < 5; i++) { Thread.sleep(20); SwingUtilities.invokeAndWait(() -> {}); }
		SwingUtilities.invokeAndWait(() -> {
			java.util.List<String[]> r = RunningObjectsPane.rowsNow();
			check(r.size() == 5 && r.get(0)[1].equals("asked") && r.get(2)[1].equals("3: ! wait until the number of chars of coins > 1") && r.get(3)[1].equals("waiting") && r.get(4)[0].equals("coins") && r.get(4)[1].equals("3"),
				"its name, its line, what it does and its variable: " + r.stream().map(a -> a[0] + "=" + a[1]).toList());
			javax.swing.JTable table = find(frame.getContentPane(), javax.swing.JTable.class, "runningTable");
			check(!table.isCellEditable(2, 1) && table.isCellEditable(4, 1), "only a variable can be written");
			table.setValueAt("12", 4, 1);
		});
		for (int i = 0; i < 200 && !Dialogues.none(); i++) { Thread.sleep(20); SwingUtilities.invokeAndWait(() -> {}); }
		check(Dialogues.none(), "the dialogue went on with what was written");
		for (int i = 0; i < 200 && RunningObjectsPane.rowsNow().size() > 1; i++) { Thread.sleep(20); SwingUtilities.invokeAndWait(() -> {}); }
		SwingUtilities.invokeAndWait(() -> {
			check(RunningObjectsPane.rowsNow().size() == 1 && RunningObjectsPane.rowsNow().get(0)[1].isEmpty(), "none now");
			card.setScript(had); frame.stack.createdByVersion = made; frame.stack.pauseWhenInactive = pauses; tool("Button"); check(!GIde.playing, "the tool again");
		});
	}
	private static javax.swing.tree.DefaultMutableTreeNode runningGroup(String what) {
		javax.swing.tree.DefaultMutableTreeNode root = (javax.swing.tree.DefaultMutableTreeNode) find(frame.getContentPane(), javax.swing.JTree.class, "runningTree").getModel().getRoot();
		for (int i = 0; i < root.getChildCount(); i++) if (what.equals(((javax.swing.tree.DefaultMutableTreeNode) root.getChildAt(i)).getUserObject())) return (javax.swing.tree.DefaultMutableTreeNode) root.getChildAt(i);
		return null;
	}
	private static void onScript(String... lines) throws Exception {
		if (!TTalk.talk.isAlive()) TTalk.talk.start();
		java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
		Throwable[] failed = new Throwable[1];
		TTalk.runOnScriptThread(() -> {
			try { for (String l : lines) TTalk.doScriptforMenu(l); } catch (Throwable e) { failed[0] = e; } finally { done.countDown(); }
		});
		check(done.await(10, java.util.concurrent.TimeUnit.SECONDS), "run: " + lines[0]);
		if (failed[0] != null) throw new AssertionError(lines[0], failed[0]);
		SwingUtilities.invokeAndWait(() -> {});
	}
	private static BufferedImage cardNow() {
		BufferedImage shot = new BufferedImage(frame.mainPane.getWidth(), frame.mainPane.getHeight(), BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = shot.createGraphics(); frame.mainPane.paint(g); g.dispose();
		return shot;
	}
	private static int pink(Point p) {
		BufferedImage shot = cardNow();
		int n = 0;
		for (int x = p.x - 4; x <= p.x + 4; x++) for (int y = p.y - 4; y <= p.y + 4; y++) if (x >= 0 && y >= 0 && x < shot.getWidth() && y < shot.getHeight() && (shot.getRGB(x, y) & 0xFFFFFF) == 0xFF2D95) n++;
		return n;
	}

	static void playHere() {
		tool("Button");
		check(GIde.active, "the IDE for the button tool");
		find(frame.getContentPane(), JButton.class, "ideBrowse").doClick();
		check(GIde.active && GIde.playing, "Browse: the IDE stays, playing");
		check(AuthTool.tool == null && frame.tool == null, "with the browse tool");
		for (String t : new String[] {"Button", "Field", "Shape", "3D", "Tile"})
			check(!find(frame.getContentPane(), javax.swing.AbstractButton.class, t).isSelected(), "no tool is highlighted while playing: " + t);
		javax.swing.JComponent pane = find(frame.getContentPane(), javax.swing.JComponent.class, "ideRunning");
		check(pane != null && pane.isShowing(), "Running Objects shown on the right");
		check(RunningObjectsPane.isShown(), "and following the game");
		javax.swing.JTree tree = find(pane, javax.swing.JTree.class, "runningTree");
		boolean listed = false;
		javax.swing.tree.TreeModel model = tree.getModel();
		Object root = model.getRoot();
		for (int i = 0; i < model.getChildCount(root); i++) {
			Object group = model.getChild(root, i);
			for (int j = 0; j < model.getChildCount(group); j++)
				if (((javax.swing.tree.DefaultMutableTreeNode) model.getChild(group, j)).getUserObject() == btn) listed = true;
		}
		check(listed, "the card's button in the tree");
		// a pick on the card chooses the button (the game gets no click)
		Rectangle at = PCARD.toPhysical(btn.left + 10, btn.top + 10, 1, 1);
		RunningObjectsPane.pickAt(at.x, at.y);
		check(RunningObjectsPane.chosen() == btn, "picked on the card: " + RunningObjectsPane.chosen());
		java.util.List<String[]> rows = RunningObjectsPane.rowsNow();
		check(rows.size() >= 5 && rows.get(0)[0].equals("name") && rows.get(2)[0].equals("loc"), "its property rows: " + rows.size());
		check(tree.getSelectionPath() != null && ((javax.swing.tree.DefaultMutableTreeNode) tree.getSelectionPath().getLastPathComponent()).getUserObject() == btn, "and chosen in the tree");
		BufferedImage shot = new BufferedImage(frame.mainPane.getWidth(), frame.mainPane.getHeight(), BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = shot.createGraphics(); frame.mainPane.paint(g); g.dispose();
		Rectangle r = PCARD.toPhysical(btn.left, btn.top, btn.width, btn.height);
		int pink = 0;
		for (int x = r.x - 3; x <= r.x + r.width + 3; x++) for (int y = r.y - 3; y <= r.y + 1; y++)
			if (x >= 0 && y >= 0 && x < shot.getWidth() && y < shot.getHeight() && (shot.getRGB(x, y) & 0xFFFFFF) == 0xFF2D95) pink++;
		check(pink > r.width / 2, "the frame round the chosen button: " + pink);
		RunningObjectsPane.scriptSaved(btn);
		boolean notice = false;
		for (JLabel l : labels(pane)) if (l.getText().equals(International.t("Script changed: it runs from the next step"))) notice = true;
		check(notice, "the notice after a script is saved");
		// the Game Monitor as the second tab: counting while it is in front
		JTabbedPane runTabs = firstTabs(pane);
		runTabs.setSelectedIndex(1);
		check(GameStats.on && find(runTabs, javax.swing.JComponent.class, "gameMonitorBody") != null, "the Game Monitor's tab counts");
		runTabs.setSelectedIndex(0);
		check(!GameStats.on, "and stops when the tab is left");
		// another tool: playing ends, the inspector again
		tool("Field");
		check(GIde.active && !GIde.playing && !RunningObjectsPane.isShown(), "another tool ends playing, the IDE stays");
		check(find(frame.getContentPane(), javax.swing.AbstractButton.class, "Field").isSelected() && !find(frame.getContentPane(), javax.swing.AbstractButton.class, "Button").isSelected(), "and is highlighted");
		check(!pane.isShowing(), "the inspector back on the right");
		find(frame.getContentPane(), JButton.class, "ideBrowse").doClick();
		check(GIde.playing, "playing again");
		GIde.toggleEditMode();
		check(!GIde.active && !GIde.playing && !RunningObjectsPane.isShown(), "Edit Mode leaves the IDE and playing");
		tool("Button");
		check(GIde.active && !GIde.playing, "a tool again: the IDE, not playing");
	}
	static JTabbedPane firstTabs(Container c) {
		for (Component k : c.getComponents()) { if (k instanceof JTabbedPane t) return t; if (k instanceof Container k2) { JTabbedPane t = firstTabs(k2); if (t != null) return t; } }
		return null;
	}
	static java.util.List<JLabel> labels(Container c) {
		java.util.List<JLabel> out = new java.util.ArrayList<>();
		for (Component k : c.getComponents()) { if (k instanceof JLabel l) out.add(l); if (k instanceof Container k2) out.addAll(labels(k2)); }
		return out;
	}

	static IconEditor iconEditor;

	/** The resource list tab (the working copy, references) and an icon opened from it as a tab of its own, painted with
	 *  the IDE's tools while the card keeps its tool. */
	@SuppressWarnings("unchecked")
	static void resources() throws Exception {
		ResSession session = ResSession.of(frame.stack);
		BufferedImage dot = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		int id = MediaImport.addIcon(session.work, "dot", dot, 2000);
		session.work.markChanged();
		btn.icon = id;
		check(GIdeResources.iconButtons(frame.stack, id).size() == 1 && GIdeResources.iconUsers(frame.stack).get(id) == 1, "the button using the icon is found");
		check(GIde.showResources("ICON"), "the resource list opens in the IDE");
		javax.swing.JList<GIdeResources.Entry> list = find(frame.getContentPane(), javax.swing.JList.class, "ideResourceList");
		check(list.getModel().getSize() == 1 && list.getModel().getElementAt(0).id() == id, "it lists the imported icon");
		check(frame.stack.rsrc.getResource1(id, "ICON") == null, "nothing reaches the stack before Save");

		// a stack in use (Home) lends its resources: listed with where they come from, copied in to be edited
		OStack home = new OStack(null);
		home.file = Files.createTempDirectory("ide-home").resolve("_stack.xml").toFile();
		home.rsrc = new Rsrc(home);
		javax.imageio.ImageIO.write(dot, "png", home.file.toPath().resolveSibling("ICON_7.png").toFile());
		home.rsrc.addResource(7, "ICON", "shared", "ICON_7.png");
		frame.stack.usingStacks.add(home);
		GIde.showResources("ICON");
		check(list.getModel().getSize() == 2 && list.getModel().getElementAt(1).shared() && list.getModel().getElementAt(1).from() == home,
			"the stack in use's icon is listed as its: " + list.getModel().getSize());
		GIdeResources panel = find(frame.getContentPane(), GIdeResources.class, "ideResources");
		check(panel.copyIn(list.getModel().getElementAt(1)) && session.work.getResource1(7, "ICON") != null, "a shared icon is copied in to be edited");
		check(home.rsrc.getResource1(7, "ICON") != null, "the other stack keeps it");
		frame.stack.usingStacks.remove(home);
		GIde.showResources("ICON");

		// an icon the stack does not have yet is the button's provisionally, until the resources are saved
		hidden.icon = 0;
		GIde.provisionalIcon(hidden, id);
		check(hidden.icon == 0 && GIde.provisionalIconOf(hidden) == id, "a provisional icon is not the button's yet");
		check(find(frame.getContentPane(), JLabel.class, "idePendingIcons").isVisible(), "the card bar says an icon waits for Save");
		check(session.save(), "the resources save");
		java.lang.reflect.Method apply = GIde.class.getDeclaredMethod("applyPendingIcons", OStack.class);
		apply.setAccessible(true);
		apply.invoke(null, frame.stack);
		check(hidden.icon == id && GIde.provisionalIconOf(hidden) == null, "Save Stack makes it the button's");
		GIde.showResources("ICON");
		list.setSelectedIndex(0);
		find(frame.getContentPane(), JButton.class, "ideResourceOpen").doClick();
	}

	static void iconTab() {
		JTabbedPane tabs = find(frame.getContentPane(), JTabbedPane.class, "ideTabs");
		check(PaintTool.owner instanceof IconEditor, "the icon editor's tab paints: " + PaintTool.owner);
		iconEditor = (IconEditor) PaintTool.owner;
		check(GIde.isHosted(iconEditor) && !iconEditor.isVisible(), "the icon is a tab, not a window");
		String title = tabs.getTitleAt(tabs.getSelectedIndex());
		check(title.startsWith("ICON  #") && !title.contains(".data") && !title.contains(".png"), "the tab reads like the resource list: " + title);
		check(!find(frame.getContentPane(), javax.swing.JPanel.class, "ideToolStrip").isVisible(), "the IDE's tool strip makes way for the editor's own tools");
		check(iconEditor.zoom() * 16 <= tabs.getWidth(), "the icon is enlarged to what the tab shows: " + iconEditor.zoom() + "x in " + tabs.getWidth());
		Object cardTool = AuthTool.tool;
		for (Component k : allButtons(frame.getContentPane())) if (k.getParent().getParent() != null && "Pencil".equals(k.getName())) { ((TBButton) k).doClick(); break; }
		check(iconEditor.tool instanceof PencilTool, "the IDE's pencil is the icon editor's");
		check(AuthTool.tool == cardTool && frame.tool == null, "the card keeps its tool");
		tabs.setSelectedIndex(0);
		check(PaintTool.owner == frame, "the card tab paints the card again");
		check(find(frame.getContentPane(), javax.swing.JPanel.class, "ideToolStrip").isVisible(), "the card tab has the tool strip");
		iconEditor.applyDraft();
		check(ResSession.find(frame.stack).save(), "the resources save");
		check(frame.stack.rsrc.getResource1(2000, "ICON") != null && frame.stack.rsrc.getResource1(7, "ICON") != null, "the icons are the stack's after Save");
	}

	static java.util.List<Component> allButtons(Container c) {
		java.util.List<Component> l = new java.util.ArrayList<Component>();
		for (Component k : c.getComponents()) { if (k instanceof TBButton) l.add(k); if (k instanceof Container) l.addAll(allButtons((Container) k)); }
		return l;
	}

	/** Whole Card shows the card smaller only in the IDE (pointer and parts follow the same scale); the classic window
	 *  and the scripts' card window keep the usual size. A provisional icon is drawn from the working copy in the IDE only. */
	static void wholeCardAndProvisional() throws Exception {
		Rectangle scriptsSee = WindowUI.cardWindowRect();
		java.lang.reflect.Method setScale = GIde.class.getDeclaredMethod("setScale", int.class);
		setScale.setAccessible(true);
		setScale.invoke(null, 50);
		check(PCARD.scalePercent() == 50 && frame.mainPane.getWidth() == 200 && frame.mainPane.getHeight() == 140, "the card at half size: " + frame.mainPane.getSize());
		check(PCARD.toLogical(100) == 200, "the pointer converts at the same scale");
		check(WindowUI.cardWindowRect().equals(scriptsSee), "scripts still see the card window's size");
		BufferedImage blue = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		int id = MediaImport.addIcon(ResSession.of(frame.stack).work, "blue", blue, 2100);
		ResSession.of(frame.stack).work.markChanged();
		GIde.provisionalIcon(btn, id);
		check(GIde.provisionalImage(btn) != null && btn.icon != id, "the IDE draws the provisional icon; the button keeps its own");
		GIde.toggleEditMode();
		check(PCARD.scalePercent() == 100 && frame.mainPane.getWidth() == 400, "Edit Mode out shows the card at its size");
		check(GIde.provisionalImage(btn) == null, "and no provisional icon");
		GIde.toggleEditMode();
	}

	/** doMenu as the user's menu choice runs it: on the script thread (a stack's doMenu handler passed it on). */
	static void menuAsUser(String item, boolean fromScript) throws Exception {
		Throwable[] failed = new Throwable[1];
		Thread t = new Thread(() -> {
			TTalk.pumpThread = Thread.currentThread();
			GMenuBrowse.fromScript = fromScript;
			try { GMenuBrowse.doMenu(item); } catch (Throwable e) { failed[0] = e; }
			finally { GMenuBrowse.fromScript = false; TTalk.pumpThread = null; }
		});
		t.start(); t.join();
		if (failed[0] != null) throw new RuntimeException(item, failed[0]);
		SwingUtilities.invokeAndWait(() -> {});
	}

	/**
	 * Objects > New Button / New Field / New Shape from the user's menu choose the part's tool as the Tool menu does: the IDE
	 * shows with the new part (it stayed in the classic window, no inspector). A script's doMenu leaves the classic window.
	 */
	static void newPartMenus() throws Exception {
		int[] had = {card.btnList.size(), card.fldList.size(), card.shapeList.size()};
		String[][] items = {{"New Button", "Button"}, {"New Field", "Field"}, {"New Shape", "Shape"}};
		for (String[] item : items) {
			SwingUtilities.invokeAndWait(() -> { if (GIde.active) GIde.toggleEditMode(); });
			SwingUtilities.invokeAndWait(() -> check(!GIde.active && frame.getContentPane() == classicContent, "the classic window before " + item[0]));
			int parts = card.btnList.size() + card.fldList.size() + card.shapeList.size();
			menuAsUser(item[0], false);
			SwingUtilities.invokeAndWait(() -> {
				check(card.btnList.size() + card.fldList.size() + card.shapeList.size() == parts + 1, item[0] + " made the part");
				check(GIde.currentToolName().equals(item[1]), "with the " + item[1] + " tool: " + GIde.currentToolName());
				check(GIde.active && frame.getContentPane() != classicContent, "the user's Objects > " + item[0] + " shows the IDE");
			});
			// the card is fitted to the IDE while the part is made: its view is made once (a second one stayed behind when the part moved)
			SwingUtilities.invokeAndWait(() -> {});
			SwingUtilities.invokeAndWait(() -> oneViewEach(item[0]));
		}
		SwingUtilities.invokeAndWait(() -> { GIde.toggleEditMode(); TBButtonListener.ChangeTool(PCARD.pc.intl.getToolText("Browse"), null); });
		SwingUtilities.invokeAndWait(() -> check(!GIde.active, "the classic window before a script's doMenu"));
		int buttons = card.btnList.size();
		menuAsUser("New Button", true);
		SwingUtilities.invokeAndWait(() -> {
			check(card.btnList.size() == buttons + 1 && AuthTool.tool instanceof ButtonTool, "a script's doMenu New Button makes one with the button tool");
			check(!GIde.active && frame.getContentPane() == classicContent, "and leaves the classic window");
		});
		// the parts made here go, and the IDE is back as the tests after this one found it
		SwingUtilities.invokeAndWait(() -> {
			while (card.btnList.size() > had[0]) card.partsList.remove(card.btnList.remove(card.btnList.size() - 1));
			while (card.fldList.size() > had[1]) card.partsList.remove(card.fldList.remove(card.fldList.size() - 1));
			while (card.shapeList.size() > had[2]) card.partsList.remove(card.shapeList.remove(card.shapeList.size() - 1));
			OCard.reloadCurrentCard();
			GIde.toggleEditMode();
			check(GIde.active, "the IDE again for the tests after");
		});
	}

	/** Each button, field and shape of the card has one view on the card pane, the one it knows. */
	static void oneViewEach(String when) {
		java.util.Set<Component> known = new java.util.HashSet<>();
		for (OButton b : card.btnList) known.add(b.getComponent());
		for (OField f : card.fldList) known.add(f.getComponent());
		for (OShape s : card.shapeList) known.add(s.view);
		for (Component c : frame.mainPane.getComponents()) {
			boolean part = c instanceof MyButton || c instanceof MyScrollPane || c instanceof MyTextArea || c instanceof OShape.ShapeView;
			check(!part || known.contains(c), when + ": a view no part knows is left on the card: " + c.getClass().getSimpleName() + " " + c.getBounds());
		}
		for (Component c : known) check(c != null && c.getParent() == frame.mainPane, when + ": a part without its view");
	}

	/**
	 * A card's views made again on the event thread just after a new part went into the card's list and before its own view is
	 * made (the moment the IDE's fit may come, at no fixed time): the part still has one view.
	 */
	static void newPartWhileRebuilt() throws Exception {
		int buttons = card.btnList.size(), fields = card.fldList.size(), shapes = card.shapeList.size();
		check(AuthTool.tool != null, "an editing tool is in use");
		OButton b = new OButton(card, card.newPartId());
		b.btn = new MyButton(b, "");
		card.partsList.add(b); card.btnList.add(b);
		b.setRect(10, 10, 90, 40); b.style = 0;
		OField f = new OField(card, card.newPartId());
		card.partsList.add(f); card.fldList.add(f);
		f.setRect(10, 60, 90, 120); f.style = 3;
		OShape s = OShape.create(card, 900, "rectangle");
		card.addShapeOnTop(s);
		SwingUtilities.invokeAndWait(OCard::reloadCurrentCard);
		Throwable[] failed = {null};
		Thread script = new Thread(() -> { try { for (OObject o : new OObject[] {b, f, s}) PartViews.partAdded(o); } catch (Throwable t) { failed[0] = t; } });
		script.start(); script.join();
		if (failed[0] != null) throw new RuntimeException("partAdded", failed[0]);
		SwingUtilities.invokeAndWait(() -> {});
		SwingUtilities.invokeAndWait(() -> {
			oneViewEach("a part added while the card was made again");
			while (card.btnList.size() > buttons) card.partsList.remove(card.btnList.remove(card.btnList.size() - 1));
			while (card.fldList.size() > fields) card.partsList.remove(card.fldList.remove(card.fldList.size() - 1));
			while (card.shapeList.size() > shapes) card.shapeList.remove(card.shapeList.size() - 1);
			OCard.reloadCurrentCard();
		});
	}

	/** Digits typed in the card list: the card with that number, as the rows read, not the one whose id begins with them */
	@SuppressWarnings("unchecked")
	static void cardListDigits() throws Exception {
		javax.swing.JList<Integer> list = find(frame.getContentPane(), javax.swing.JList.class, "ideCards");
		java.util.List<Integer> before = new java.util.ArrayList<>(frame.stack.cardIdList);
		OCard first = frame.stack.curCard;
		java.util.List<OCard> more = new java.util.ArrayList<>();
		SwingUtilities.invokeAndWait(() -> {
			while (frame.stack.cardIdList.size() < 12) {
				OCard c = new OCard(frame.stack);
				c.id = 2000 + 100 * more.size(); c.bg = card.bg; c.bgid = card.bg.id; // (ids that begin with 2 and 3)
				if (!frame.stack.cdCacheList.contains(c)) frame.stack.cdCacheList.add(c);
				frame.stack.cardIdList.add(c.id);
				more.add(c);
			}
		});
		waitFor(() -> list.getModel().getSize() == 12, "twelve cards in the list");
		long[] when = {System.currentTimeMillis()};
		// typed, the milliseconds since the digit before, the row chosen after it
		int[][] typed = {{'3', 5000, 3}, {'2', 5000, 2}, {'1', 5000, 1}, {'2', 200, 12}, {'1', 5000, 1}, {'1', 200, 11}, {'1', 5000, 1}, {'5', 200, 5},
			{'0', 5000, 5}, {'4', 200, 4}, {'1', 5000, 1}, {'2', 1500, 2}, {'\uff17', 5000, 7}};
		SwingUtilities.invokeAndWait(() -> {
			String keys = "";
			for (int[] t : typed) {
				when[0] += t[1]; keys += (t[1] < 1000 ? "" : " ") + (char) t[0];
				list.dispatchEvent(new java.awt.event.KeyEvent(list, java.awt.event.KeyEvent.KEY_TYPED, when[0], 0, java.awt.event.KeyEvent.VK_UNDEFINED, (char) t[0]));
				check(list.getSelectedIndex() == t[2] - 1, "typed" + keys + ": card " + t[2] + ", not " + (list.getSelectedIndex() + 1));
			}
			when[0] += 5000;
			list.dispatchEvent(new java.awt.event.KeyEvent(list, java.awt.event.KeyEvent.KEY_TYPED, when[0], java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_UNDEFINED, '3'));
			check(list.getSelectedIndex() == 6, "with Control it is no card number");
		});
		waitFor(() -> frame.stack.curCard.id == frame.stack.cardIdList.get(6), "the stack at the last card chosen");
		SwingUtilities.invokeAndWait(() -> list.setSelectedIndex(frame.stack.cardIdList.indexOf(first.id)));
		waitFor(() -> frame.stack.curCard == first && TTalk.idle, "back at the first card");
		SwingUtilities.invokeAndWait(() -> {
			frame.stack.cardIdList.clear(); frame.stack.cardIdList.addAll(before);
			for (OCard c : more) frame.stack.cdCacheList.remove(c);
		});
		waitFor(() -> list.getModel().getSize() == before.size(), "the cards gone again");
	}
	/** The card list follows a sort (the same number of cards in another order) and a new name (cards are not counted anew). */
	@SuppressWarnings("unchecked")
	static void cardListFollows() throws Exception {
		javax.swing.JList<Integer> list = find(frame.getContentPane(), javax.swing.JList.class, "ideCards");
		java.util.List<Integer> before = new java.util.ArrayList<>(frame.stack.cardIdList);
		OCard[] more = new OCard[3];
		SwingUtilities.invokeAndWait(() -> {
			for (int i = 0; i < more.length; i++) {
				OCard c = more[i] = new OCard(frame.stack);
				c.id = 7001 + i; c.name = "More " + i; c.bg = card.bg; c.bgid = card.bg.id;
				if (!frame.stack.cdCacheList.contains(c)) frame.stack.cdCacheList.add(c);
				frame.stack.cardIdList.add(c.id);
			}
		});
		waitFor(() -> list.getModel().getSize() == before.size() + 3, "the new cards in the list");
		SwingUtilities.invokeAndWait(() -> java.util.Collections.reverse(frame.stack.cardIdList));
		waitFor(() -> {
			java.util.List<Integer> shown = new java.util.ArrayList<>();
			for (int i = 0; i < list.getModel().getSize(); i++) shown.add(list.getModel().getElementAt(i));
			return shown.equals(frame.stack.cardIdList);
		}, "the list in the cards' new order");
		SwingUtilities.invokeAndWait(() -> check(list.getSelectedValue() == frame.stack.curCard.id, "the card shown is the one highlighted: " + list.getSelectedValue()));
		// a new name: the list is painted again
		int[] painted = {0};
		javax.swing.RepaintManager was = javax.swing.RepaintManager.currentManager(list);
		SwingUtilities.invokeAndWait(() -> javax.swing.RepaintManager.setCurrentManager(new javax.swing.RepaintManager() {
			@Override public void addDirtyRegion(javax.swing.JComponent c, int x, int y, int w, int h) { if (c == list) painted[0]++; super.addDirtyRegion(c, x, y, w, h); }
		}));
		try {
			Thread.sleep(700);
			int[] quiet = {0};
			SwingUtilities.invokeAndWait(() -> { quiet[0] = painted[0]; more[1].name = "Renamed"; });
			waitFor(() -> painted[0] > quiet[0], "the list painted again for a new name");
			Thread.sleep(700);
			SwingUtilities.invokeAndWait(() -> check(painted[0] <= quiet[0] + 2, "once, not at every look: " + (painted[0] - quiet[0])));
		} finally { SwingUtilities.invokeAndWait(() -> javax.swing.RepaintManager.setCurrentManager(was)); }
		SwingUtilities.invokeAndWait(() -> {
			frame.stack.cardIdList.clear(); frame.stack.cardIdList.addAll(before);
			for (OCard c : more) frame.stack.cdCacheList.remove(c);
		});
		waitFor(() -> list.getModel().getSize() == before.size(), "the cards gone again");
	}
	static void waitFor(java.util.function.BooleanSupplier s, String what) throws Exception {
		boolean[] ok = {false};
		for (long end = System.currentTimeMillis() + 8000; !ok[0]; Thread.sleep(30)) {
			check(System.currentTimeMillis() < end, "in time: " + what);
			SwingUtilities.invokeAndWait(() -> ok[0] = s.getAsBoolean());
		}
	}

	/** The IDE's window comes back on the display it was left on. */
	static void storedBounds() {
		java.util.List<Rectangle> two = java.util.List.of(new Rectangle(0, 25, 1440, 800), new Rectangle(1440, 0, 1920, 1080));
		check(new Rectangle(1600, 100, 1200, 800).equals(GIde.storedBounds("1600,100,1200,800", two)), "on the second display");
		check(new Rectangle(100, 100, 1000, 700).equals(GIde.storedBounds("100,100,1000,700", two)), "on the main one");
		check(new Rectangle(1440, 100, 1100, 800).equals(GIde.storedBounds("1340,100,1200,800", two)), "over both: the one with the most of it");
		check(GIde.storedBounds("1600,100,1200,800", two.subList(0, 1)) == null, "the second display is gone: the usual place");
		check(GIde.storedBounds("100,100,200,100", two) == null && GIde.storedBounds("x", two) == null && GIde.storedBounds(null, two) == null, "too small, unreadable, none");
	}

	/** An editor of a stack: how often its draft was taken for a save */
	static final class DraftWindow extends javax.swing.JFrame implements IdeHostable {
		private static final long serialVersionUID = 1L;
		final OStack of; int applied;
		DraftWindow(OStack of) { this.of = of; }
		public void superSetVisible(boolean v) { super.setVisible(v); }
		public boolean belongsTo(OStack s) { return s == of; }
		@Override public void applyDraft() { applied++; }
	}
	/** Save Stack takes the drafts of this stack's editors; those of a stack left in another window stay drafts. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	static void saveOwnDrafts() throws Exception {
		DraftWindow own = new DraftWindow(frame.stack), other = new DraftWindow(new OStack(frame));
		java.lang.reflect.Field remembered = GIde.class.getDeclaredField("remembered"); remembered.setAccessible(true);
		Class<?> hosted = Class.forName("GIde$Hosted");
		java.lang.reflect.Constructor<?> make = hosted.getDeclaredConstructors()[0]; make.setAccessible(true);
		java.util.List list = (java.util.List) remembered.get(null);
		Object a = make.newInstance(own), b = make.newInstance(other);
		list.add(a); list.add(b);
		try {
			java.lang.reflect.Method save = GIde.class.getDeclaredMethod("saveDraftsOf", OStack.class); save.setAccessible(true);
			save.invoke(null, frame.stack);
		} finally { list.remove(a); list.remove(b); }
		check(own.applied == 1 && other.applied == 0, "this stack's draft only: " + own.applied + ", " + other.applied);
	}

	/** Closing with unsaved work asks once: Cancel keeps everything, Don't Save drops the drafts so nothing asks again. */
	static void closeQuestion() throws Exception {
		int id = MediaImport.addIcon(ResSession.of(frame.stack).work, "green", new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), 2200);
		ResSession.of(frame.stack).work.markChanged();
		GIde.provisionalIcon(hidden, id);
		java.util.List<String> items = GIde.unsavedItems();
		check(items.size() == 2 && items.get(0).equals(International.t("Resources")), "resources and the provisional icons are listed: " + items);
		int[] asked = {0};
		GIde.closeAnswerForTest = () -> { asked[0]++; return 2; };
		check(!GIde.confirmStackClose() && asked[0] == 1, "Cancel keeps the stack open");
		check(GIde.provisionalIconOf(hidden) == id && ResSession.find(frame.stack).isDirty(), "and its drafts");
		GIde.closeAnswerForTest = () -> { asked[0]++; return 1; };
		check(GIde.confirmStackClose() && asked[0] == 2, "Don't Save lets the close go on");
		check(GIde.provisionalIconOf(hidden) == null && !ResSession.find(frame.stack).isDirty() && GIde.unsavedItems().isEmpty(), "the drafts are dropped");
		check(GIde.confirmStackClose() && asked[0] == 2, "nothing left to ask about");
		GIde.closeAnswerForTest = null;
	}

	static void stackClosed() {
		TBButtonListener.resetForNoStack();
		check(!GIde.active && frame.getContentPane() == classicContent, "a closed stack leaves the classic layout");
		check(!GIde.showMessageLine(false), "without the IDE the floating message box is shown");
	}

	public static void main(String[] args) throws Exception {
		GIde.enabled = true;
		GIde.usePrefs = false;
		CompactColorChooserPanel.usePrefs = false;
		PCARD.autoPartTool = false;
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { setUp(); } catch (Exception e) { throw new RuntimeException(e); } });
			scriptChoose();
			SwingUtilities.invokeAndWait(IdeTest::compactPalette);
			paletteAcrossIde();
			SwingUtilities.invokeAndWait(IdeTest::enter);
			SwingUtilities.invokeAndWait(IdeTest::treeAndInspector);
			SwingUtilities.invokeAndWait(IdeTest::deleteKey);
			SwingUtilities.invokeAndWait(IdeTest::inspectorRowsFit);
			SwingUtilities.invokeAndWait(IdeTest::ideSize);
			paneWidths();
			SwingUtilities.invokeAndWait(IdeTest::wholeMagnification);
			SwingUtilities.invokeAndWait(IdeTest::cardBar);
			SwingUtilities.invokeAndWait(IdeTest::darkMode);
			SwingUtilities.invokeAndWait(IdeTest::paint);
			SwingUtilities.invokeAndWait(IdeTest::paintRoundTrip);
			SwingUtilities.invokeAndWait(IdeTest::subTools);
			SwingUtilities.invokeAndWait(IdeTest::tool3DStart);
			SwingUtilities.invokeAndWait(() -> {}); // Esc chooses the tool before on a later turn
			SwingUtilities.invokeAndWait(IdeTest::tool3DClick);
			Thread.sleep(800); // the part tree follows on the IDE's watcher
			SwingUtilities.invokeAndWait(IdeTest::tool3DTree);
			SwingUtilities.invokeAndWait(IdeTest::tool3DWindows);
			SwingUtilities.invokeAndWait(IdeTest::messageLine);
			SwingUtilities.invokeAndWait(IdeTest::cardListMenu);
			SwingUtilities.invokeAndWait(IdeTest::beginnerInfo);
			SwingUtilities.invokeAndWait(IdeTest::cardScriptKey);
			SwingUtilities.invokeAndWait(() -> {}); // the editor opens on a later turn of the event queue
			SwingUtilities.invokeAndWait(IdeTest::cardScriptKeyOpened);
			SwingUtilities.invokeAndWait(IdeTest::hostedEditor);
			SwingUtilities.invokeAndWait(IdeTest::browseAndBack);
			SwingUtilities.invokeAndWait(IdeTest::playHere);
			wayShown();
			dialogueShown();
			SwingUtilities.invokeAndWait(() -> { try { resources(); } catch (Exception e) { throw new RuntimeException(e); } });
			SwingUtilities.invokeAndWait(() -> {}); // the icon editor becomes a tab once its constructor has finished
			SwingUtilities.invokeAndWait(IdeTest::iconTab);
			SwingUtilities.invokeAndWait(() -> { try { wholeCardAndProvisional(); } catch (Exception e) { throw new RuntimeException(e); } });
			newPartMenus();
			newPartWhileRebuilt();
			cardListFollows();
			cardListDigits();
			SwingUtilities.invokeAndWait(IdeTest::storedBounds);
			SwingUtilities.invokeAndWait(() -> { try { saveOwnDrafts(); } catch (Exception e) { throw new RuntimeException(e); } });
			SwingUtilities.invokeAndWait(() -> { try { closeQuestion(); } catch (Exception e) { throw new RuntimeException(e); } });
			SwingUtilities.invokeAndWait(IdeTest::stackClosed);
			System.out.println("IDE tests passed.");
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
		}
		System.exit(0);
	}
}
