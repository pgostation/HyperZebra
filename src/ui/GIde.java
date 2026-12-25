import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.prefs.Preferences;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuBar;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

/**
 * The single-window IDE (SINGLE-WINDOW-IDE-SPEC-ja.md). A stack opens in the classic card window with the browse tool; when
 * the user chooses another tool (tool palette, Tool menu, Cmd-Tab), the same window - PCARD.pc itself, so the card keeps its
 * keyboard, menus, dialogs and focus rules - is laid out as the IDE: the stack's cards and parts on the left, the card (and
 * the script and resource editors as tabs) in the middle, the inspector or the paint colours and layers on the right and the
 * message box below. "Browse" at the top plays the stack in the IDE (the browse tool, the layout kept); "Edit Mode" (Tool
 * menu) switches between the IDE and the classic card window alone (the browse tool chosen), bringing the IDE back as it
 * was left.
 *
 * Only the user's own choices switch: a script's choose … tool, a card change that chooses the tool again and doMenu from a
 * script change the tool on the card and leave the layout alone. Scripts see the card window as it is in browse: its rect,
 * its origin and the bounds a script sets go to the classic window's place ({@link #redirectBounds}), not to the IDE's frame.
 */
final class GIde {
	private GIde() {}

	/** The card window is laid out as the IDE now. */
	static volatile boolean active;
	/** Set while a user's menu choice (Tool menu) runs its choose … tool on the script thread: that change is the user's. */
	static volatile boolean userToolRequest;
	/** The user's choice of an editing tool shows the IDE. -Dhz.ide=false keeps the classic floating windows (the tests of the
	 *  classic info window, palettes and tool palette run that way: test.sh). */
	static boolean enabled = !"false".equals(System.getProperty("hz.ide"));
	/** Tests: the IDE's place and pane sizes are not read from or written to the user's preferences. */
	static boolean usePrefs = true;

	static Preferences prefs() {
		return usePrefs ? Preferences.userRoot().node("HyperZebra/IDE") : null;
	}

	/**
	 * A stack New Stack just made, being opened: once it is the stack shown and no handler runs (its openStack and openCard
	 * have run), the IDE opens on it, as Edit Mode would. It opened in the classic window, an empty card with no tools.
	 * Given up after a few seconds (the stack did not open, or the user went on to another).
	 */
	static void editWhenOpened(java.io.File stackFile) {
		if(!enabled || stackFile==null) return;
		java.io.File wanted = stackFile.getAbsoluteFile();
		long until = System.currentTimeMillis()+8000;
		Runnable start = () -> {
			Timer wait = new Timer(100, null);
			wait.addActionListener(e -> {
				if(System.currentTimeMillis()>until){ wait.stop(); return; }
				OStack st = PCARD.pc!=null ? PCARD.pc.stack : null;
				if(st==null || st.file==null || st.curCard==null || !TTalk.idle) return;
				if(!StackBundle.host(st.file).getAbsoluteFile().equals(wanted)) return; //the stack before, still: not opened yet
				wait.stop();
				returnToEditing();
			});
			wait.start();
		};
		if(SwingUtilities.isEventDispatchThread()) start.run(); else SwingUtilities.invokeLater(start);
	}

	// ------------------------------------------------------------------ the classic window as it was left

	private static Container classicContent;
	private static Rectangle classicBounds;
	/** Where the card was in the classic window, relative to the frame, and the frame's size beyond the card. */
	private static int cardDx, cardDy, chromeW, chromeH;
	/** The tool to choose again with Return to Editing (the last editing tool the IDE had). */
	private static String lastEditTool;
	private static boolean settingOwnBounds;

	/** The classic window's frame bounds while the IDE is shown (what a script reads and sets); else the frame's own. */
	static Rectangle scriptFrameBounds(java.awt.Window frame) {
		if(active && frame==PCARD.pc && classicBounds!=null) return new Rectangle(classicBounds);
		return frame.getBounds();
	}

	/** The card window's rect as scripts see it while the IDE is shown (the classic window's card area), else null. */
	static Rectangle classicCardRect() {
		if(!active || classicBounds==null) return null;
		return new Rectangle(classicBounds.x+cardDx, classicBounds.y+cardDy,
			Math.max(1, classicBounds.width-chromeW), Math.max(1, classicBounds.height-chromeH));
	}

	/** The classic window's content origin (windowOrigin) while the IDE is shown, else null. */
	static java.awt.Point classicOrigin() {
		if(!active || classicBounds==null) return null;
		Insets in = PCARD.pc.getInsets();
		return new java.awt.Point(classicBounds.x+in.left, classicBounds.y+PCARD.pc.chromeTop());
	}

	/** The classic window's resizable (the stack's): the IDE's window can always be resized, the classic one gets it back. */
	private static boolean classicResizable;
	private static Dimension classicMinimum;

	/** PCARD.setResizable: while the IDE is shown, a script's or the stack's choice is the classic window's (true: taken). */
	static boolean redirectResizable(java.awt.Window frame, boolean resizable) {
		if(!active || settingOwnBounds || frame!=PCARD.pc) return false;
		classicResizable = resizable;
		return true;
	}

	/** PCARDFrame.setBounds: while the IDE is shown, a script's or the stack's move of the card window moves the classic
	 *  window it comes back to (true: taken). The IDE's own layout passes. */
	/** The classic window's bounds when a move or resize of {@code frame} would be redirected to it now, else null. */
	static Rectangle redirectedBounds(java.awt.Window frame) {
		if(!active || settingOwnBounds || frame!=PCARD.pc || classicBounds==null) return null;
		return new Rectangle(classicBounds);
	}

	static boolean redirectBounds(java.awt.Window frame, int x, int y, int w, int h) {
		if(!active || settingOwnBounds || frame!=PCARD.pc || classicBounds==null) return false;
		classicBounds = new Rectangle(x, y, w, h);
		return true;
	}

	// ------------------------------------------------------------------ switching

	/**
	 * The end of every tool change (TBButtonListener.ChangeTool, on the event thread). {@code user}: the user chose it (the
	 * tool palette, the Tool menu, a shortcut, the IDE's own strip); a script's choose and a card change pass false.
	 */
	static void toolChanged(String tool, boolean user) {
		PCARD pc = PCARD.pc;
		if(pc==null) return;
		boolean browse = TBButtonListener.isBrowseTool(tool);
		if(!browse && tool3D){ tool3D = false; if(Scene3DCardEdit.active()) Scene3DCardEdit.stop(); } //another tool after 3D
		if(!browse && toolTile){ toolTile = false; if(TileCardEdit.active()) TileCardEdit.stop(); showRightPane(); } //another tool after Tile
		if(!browse && !"DummyPaint".equals(tool) && (pc.tool!=null || AuthTool.tool!=null)) lastEditTool = currentToolName();
		if(user && !browse && !active && enabled && pc.stack!=null && pc.stack.curCard!=null && pc.isVisible() && !GraphicsEnvironment.isHeadless()) enter();
		//(the 3D editing chooses the browse tool itself: the IDE stays, with its 3D tool)
		else if(user && browse && active && !Scene3DCardEdit.starting && !TileCardEdit.starting && !playing) leaveLayout();
		else if(active){ if(playing && !browse) stopPlaying(); refreshMode(); }
	}

	// ------------------------------------------------------------------ playing in the IDE (SAVE-INSPECT-SPEC-ja.md §5.1)

	/** The stack is played in the IDE's card pane: the browse tool, the layout kept, Running Objects on the right. */
	static volatile boolean playing;

	/** Play in the IDE (the IDE's button, Go > Play in the IDE): the browse tool without leaving the layout. */
	static void play() {
		Runnable r = () -> {
			PCARD pc = PCARD.pc;
			if(pc==null || pc.stack==null || pc.stack.curCard==null || !enabled || GraphicsEnvironment.isHeadless()) return;
			if(!active) enter();
			if(!active) return;
			if(tool3D || Scene3DCardEdit.active()){ tool3D = false; Scene3DCardEdit.stop(); }
			if(toolTile || TileCardEdit.active()){ toolTile = false; TileCardEdit.stop(); }
			if(tabs.getSelectedIndex()!=0) tabs.setSelectedIndex(0);
			playing = true;
			if(pc.tool!=null || AuthTool.tool!=null) TBButtonListener.ChangeTool(pc.intl.getToolText("Browse"), null);
			if(!playing) return; //(the browse tool was refused)
			clearInspector();
			RunningObjectsPane.shown(true);
			showRightPane();
			refreshMode();
			pc.mainPane.requestFocusInWindow();
		};
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
	}

	/** Playing ends (another tool, Browse, the IDE left): the inspector or the paint pane again. */
	private static void stopPlaying() {
		if(!playing) return;
		playing = false;
		RunningObjectsPane.shown(false);
		showRightPane();
	}

	private static void showRightPane() {
		if(rightPane==null) return;
		((CardLayout)rightPane.getLayout()).show(rightPane, playing ? "running" : paintShown ? "paint" : toolTile ? "tiles" : "inspector");
		rightPane.revalidate();
		rightPane.repaint();
	}

	private static volatile long userToolUntil;

	/**
	 * A user's choice of a tool that goes through a script (the Tool menu's doMenu, Cmd-Tab: choose … tool runs on the
	 * script thread, where it looks like a script's): the next tool change within a few seconds is the user's.
	 */
	static void expectUserTool() { userToolUntil = System.currentTimeMillis()+3000; }

	/** Whether the tool change ending now is the user's ({@code direct}: chosen on the event thread by the user). */
	static boolean takeUserTool(boolean direct) {
		boolean expected = userToolRequest || System.currentTimeMillis()<userToolUntil;
		userToolUntil = 0;
		return direct || expected;
	}

	/** Something a script does needs the classic window (the title bar made again): the IDE's layout goes, the tool stays. */
	static void leaveForScript() {
		if(active && SwingUtilities.isEventDispatchThread()) leaveLayout();
	}

	/** The Message menu item while the IDE is shown: the message line below opens or closes. */
	static boolean toggleMessage() {
		if(!active) return false;
		Runnable r = () -> showMessage(!messageShown);
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
		return true;
	}

	/** The English name of the tool in use ("Brush", "Button"…), or "Browse". */
	static String currentToolName() {
		PCARD pc = PCARD.pc;
		if(tool3D && AuthTool.tool==null && (pc==null || pc.tool==null)) return "3D";
		if(toolTile && AuthTool.tool==null && (pc==null || pc.tool==null)) return "Tile";
		if(AuthTool.tool instanceof ButtonTool) return "Button";
		if(AuthTool.tool instanceof FieldTool) return "Field";
		if(AuthTool.tool instanceof ShapeTool) return "Shape";
		if(pc!=null && pc.tool!=null){
			String n = pc.tool.getClass().getSimpleName();
			switch(n){
				case "SelectTool": return "Select";
				case "LassoTool": return "Lasso";
				case "SmartSelectTool": return "MagicWand";
				case "PencilTool": return "Pencil";
				case "BrushTool": return "Brush";
				case "EraserTool": return "Eraser";
				case "LineTool": return "Line";
				case "SprayTool": return "SprayCan";
				case "RectTool": return "Rect";
				case "RoundRectTool": return "RoundRect";
				case "PaintBucketTool": return "PaintBucket";
				case "OvalTool": return "Oval";
				case "CurveTool": return "Curve";
				case "TypeTool": return "Type";
				case "RegPolyTool": return "RegPoly";
				case "PolyTool": return "Poly";
				case "SmudgeTool": return "Smudge";
				case "StampTool": return "Stamp";
				case "EyedropperTool": return "Eyedropper";
				default: return "Pencil";
			}
		}
		return "Browse";
	}

	static boolean paintMode() {
		return PCARD.pc!=null && PCARD.pc.tool!=null && AuthTool.tool==null;
	}

	/** The user chooses a tool (the IDE's strip, Return to Editing): as from the tool palette. */
	private static void chooseTool(String english, ActionEvent ae) {
		if(PCARD.pc==null || PCARD.pc.stack==null) return;
		//an image tab is chosen: a paint tool is that editor's (its own tool buttons), a part tool goes back to the card
		Hosted image = shownImage();
		if(image!=null){
			TBButton own = findToolButton(image.content, english);
			if(own!=null){ own.doClick(); ((IdeHostable)image.frame).hostedShown(); return; }
			tabs.setSelectedIndex(0);
		}
		if(english.equals("3D")){ start3D(); return; }
		if(english.equals("Tile")){ startTile(); return; }
		if(!TTalk.idle) return; //a handler is running: as the menus
		int level = StackProtection.effectiveUserLevel();
		if(level < StackProtection.levelForTool(english.toLowerCase(java.util.Locale.ROOT))) { java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		TBButtonListener.ChangeTool(PCARD.pc.intl.getToolText(english), ae);
	}

	/** Tool > Edit Mode: the IDE and the card window alone, one for the other. */
	static void toggleEditMode() {
		Runnable r = () -> { if(active) browse(); else returnToEditing(); };
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
	}

	/** Edit Mode into the IDE (and a script's doMenu "Return to Editing"): the IDE as it was left, with the tool it had. */
	static void returnToEditing() {
		Runnable r = () -> {
			if(active) { PCARD.pc.toFront(); return; }
			returning = true;
			try{
				if("3D".equals(lastEditTool)){ chooseTool(before3D!=null ? before3D : "Button", null); if(active) start3D(); }
				else if("Tile".equals(lastEditTool)){ chooseTool(beforeTile!=null ? beforeTile : "Button", null); if(active) startTile(); }
				else chooseTool(lastEditTool!=null ? lastEditTool : "Button", null);
			}
			finally{ returning = false; }
		};
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
	}

	/** Return to Editing is entering the IDE: the tab that was in front when it was left comes to the front again
	 *  (choosing a tool shows the card: the user chose it to work on the card). */
	private static boolean returning;

	/** Whether Return to Editing has an IDE to come back to (the menu item is always there; it starts with the button tool). */
	static boolean canReturn() { return lastEditTool!=null; }

	/** Edit Mode out of the IDE: the browse tool, and the classic window. */
	private static void browse() {
		if(!active) return;
		if(PCARD.pc.tool!=null || AuthTool.tool!=null) TBButtonListener.ChangeTool(PCARD.pc.intl.getToolText("Browse"), null);
		if(active) leaveLayout(); //the browse tool was chosen already (a script's choose): the layout still changes
	}

	/** A stack the user opens (launcher, Finder, drop) starts in browse: the IDE is left first. */
	static void beforeUserOpen() {
		if(active && SwingUtilities.isEventDispatchThread()) browse();
	}

	/** The last stack closed (TBButtonListener.resetForNoStack): the classic layout comes back without being shown. */
	static void stackClosed() {
		if(active) leaveLayout();
		dropResources();
		pendingIcons.keySet().removeIf(b -> !(b.parent instanceof OCardBase) || ((OCardBase)b.parent).stack==null || ((OCardBase)b.parent).stack.curCard==null);
	}

	// ------------------------------------------------------------------ the IDE's components

	private static JPanel root;
	private static javax.swing.JComboBox<String> stackBox;
	/** The keys of the stacks in stackBox after the one on show (TTalk.windowStacks), in its order. */
	private static final ArrayList<String> stackKeys = new ArrayList<String>();
	private static String shownStackList;
	private static OStack shownStack;
	private static JLabel stackLabel, statusLabel;
	private static JPanel toolStrip;
	private static final ArrayList<AbstractButton> toolButtons = new ArrayList<AbstractButton>();
	private static JSplitPane outerSplit, innerSplit, leftSplit, centerSplit;
	/** The strip below the tabs where a window that can be docked (the timeline) sits short, the card still in view. */
	private static JPanel dock;
	private static Hosted docked;
	/** Where each kind of window was last put: in the strip (true) or a tab; it opens there again (its dockFirst() until moved). */
	private static final HashMap<Class<?>, Boolean> preferDocked = new HashMap<Class<?>, Boolean>();
	private static boolean prefersDock(java.awt.Window f) { return preferDocked.getOrDefault(f.getClass(), ((IdeHostable)f).dockFirst()); }
	private static JTabbedPane tabs;
	private static JPanel cardTab, canvasHost, canvasBars, rightPane, inspectorHolder, paintPane, layerHolder;
	private static IdePaintSwatches paintSwatches;
	private static JScrollPane canvasScroll;
	private static JLabel cardLabel, targetLabel;
	private static JToggleButton bgToggle, paintBgToggle;
	/** The message line below is shown (the Message menu item, Cmd-M, opens and closes it). */
	private static boolean messageShown;
	private static JButton toolOptions;
	private static JList<Integer> cardList;
	private static DefaultListModel<Integer> cardModel;
	private static JTree partTree;
	private static DefaultTreeModel partModel;
	private static JPanel messagePanel;
	private static JTextField messageField;
	private static JLabel messageOut;
	private static Timer watcher;
	private static boolean adjusting;
	private static boolean paintShown;
	private static boolean paintLeftFolded;

	private static String menu(String english){ return PCARD.pc.intl.getText(english); }

	private static void build() {
		root = new JPanel(new BorderLayout());
		root.setName("ideRoot");

		// top: the stack, Browse, the tools, Save
		JPanel top = new JPanel(new BorderLayout(8, 0));
		top.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(0xC8C8C8)),
			BorderFactory.createEmptyBorder(3, 8, 3, 8)));
		stackLabel = new JLabel();
		stackLabel.setFont(stackLabel.getFont().deriveFont(Font.BOLD));
		stackBox = new javax.swing.JComboBox<String>();
		stackBox.setName("ideStacks");
		stackBox.setFocusable(false);
		stackBox.setToolTipText(International.t("The stacks that are open: choose one to edit it here"));
		stackBox.addActionListener(e -> switchStack());
		JPanel west = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		west.add(stackLabel);
		west.add(stackBox);
		top.add(west, BorderLayout.WEST);
		JPanel middle = new JPanel();
		middle.setLayout(new javax.swing.BoxLayout(middle, javax.swing.BoxLayout.X_AXIS));
		//Browse plays the stack here, the IDE kept (Running Objects on the right); Tool > Edit Mode leaves for the card window
		JButton browse = new JButton(International.t("Browse"));
		browse.setName("ideBrowse");
		browse.setIcon(ClassicToolArt.icon("Browse", false)); //the browse tool's hand, as on the tool palette
		browse.setToolTipText(International.t("Play the stack in the IDE: Running Objects shows what the game is doing"));
		browse.setFocusable(false);
		browse.addActionListener(e -> play());
		middle.add(browse);
		middle.add(javax.swing.Box.createHorizontalStrut(6));
		middle.add(separator());
		toolStrip = new JPanel();
		toolStrip.setName("ideToolStrip");
		toolStrip.setLayout(new javax.swing.BoxLayout(toolStrip, javax.swing.BoxLayout.X_AXIS));
		ButtonGroup group = new ButtonGroup();
		TBButtonListener listener = new TBButtonListener(){
			@Override public void actionPerformed(ActionEvent ae){
				String name = ((JComponent)ae.getSource()).getName();
				chooseTool(name, ae);
			}
		};
		//six tools: Browse (above), Button, Field, Shape, 3D and Paint; the chosen one's sub-tools follow them
		for(String tool : new String[]{"Button","Field","Shape"}) toolStrip.add(toolButton(tool, group, listener));
		//3D: the card's 3D space edited in the card (its models, cameras and lights chosen, moved, turned and sized)
		tool3DButton = new JToggleButton(new IdeSubToolIcon("cube", false));
		tool3DButton.setSelectedIcon(new IdeSubToolIcon("cube", true));
		tool3DButton.setRolloverEnabled(true);
		tool3DButton.setContentAreaFilled(false);
		tool3DButton.setBorderPainted(false);
		tool3DButton.setName("3D");
		tool3DButton.setToolTipText(International.t("3D: choose, move, turn and size the models, cameras and lights of the card's 3D space"));
		tool3DButton.setFocusable(false);
		tool3DButton.setMargin(new java.awt.Insets(0, 0, 0, 0));
		Dimension size3D = new Dimension(GToolBar.BUTTON_SIZE, GToolBar.BUTTON_SIZE);
		tool3DButton.setPreferredSize(size3D); tool3DButton.setMinimumSize(size3D); tool3DButton.setMaximumSize(size3D);
		tool3DButton.addActionListener(e -> chooseTool("3D", null));
		group.add(tool3DButton);
		toolButtons.add(tool3DButton);
		toolStrip.add(tool3DButton);
		//Tile: the tile layers of the card painted in the card (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.5)
		toolTileButton = new JToggleButton(new IdeSubToolIcon("tiles", false));
		toolTileButton.setSelectedIcon(new IdeSubToolIcon("tiles", true));
		toolTileButton.setRolloverEnabled(true);
		toolTileButton.setContentAreaFilled(false);
		toolTileButton.setBorderPainted(false);
		toolTileButton.setName("Tile");
		toolTileButton.setToolTipText(International.t("Tile: paint the tile layers of the card with the tiles of a tileset"));
		toolTileButton.getAccessibleContext().setAccessibleName(International.t("Tile: paint the tile layers of the card with the tiles of a tileset"));
		toolTileButton.setFocusable(false);
		toolTileButton.setMargin(new java.awt.Insets(0, 0, 0, 0));
		toolTileButton.setPreferredSize(size3D); toolTileButton.setMinimumSize(size3D); toolTileButton.setMaximumSize(size3D);
		toolTileButton.addActionListener(e -> chooseTool("Tile", null));
		group.add(toolTileButton);
		toolButtons.add(toolTileButton);
		toolStrip.add(toolTileButton);
		paintButton = new JToggleButton(ClassicToolArt.icon("Brush", false));
		paintButton.setSelectedIcon(ClassicToolArt.icon("Brush", true));
		paintButton.setRolloverEnabled(true);
		paintButton.setContentAreaFilled(false);
		paintButton.setBorderPainted(false);
		paintButton.setName("Paint");
		paintButton.setToolTipText(PCARD.pc.intl.getToolText("Paint"));
		paintButton.setFocusable(false);
		paintButton.setMargin(new java.awt.Insets(0, 0, 0, 0));
		Dimension size = new Dimension(GToolBar.BUTTON_SIZE, GToolBar.BUTTON_SIZE);
		paintButton.setPreferredSize(size); paintButton.setMinimumSize(size); paintButton.setMaximumSize(size);
		paintButton.addActionListener(e -> chooseTool(lastPaintTool, null));
		group.add(paintButton);
		toolStrip.add(paintButton);
		toolStrip.add(separator());
		subTools = new JPanel(new CardLayout());
		subTools.setName("ideSubTools");
		JPanel paintTools = subStrip();
		ButtonGroup paintGroup = new ButtonGroup();
		for(String tool : new String[]{"Select","Lasso","MagicWand","Pencil","Brush","Eraser","Line","SprayCan",
			"Rect","RoundRect","PaintBucket","Oval","Curve","Type","RegPoly","Poly","Smudge","Stamp","Eyedropper"})
			paintTools.add(toolButton(tool, paintGroup, listener));
		subTools.add(paintTools, "Paint");
		//the parts' sub-tools: the arrow (pick, move, resize) and the kinds a drag on the card draws
		subTools.add(partSubTools("Button", new int[]{0,1,2,3,4,5,6,7,8,9,10},
			new String[]{"Standard","Transparent","Opaque","Rectangle","Shadow","RoundRect","Default","Oval","Popup","CheckBox","Radio"}), "Button");
		subTools.add(partSubTools("Field", new int[]{1,2,3,4,5,6,7},
			new String[]{"Transparent","Opaque","Rectangle","Shadow","Scroll","Table","Outline view"}), "Field");
		String[] kinds = ShapeEditor.kinds();
		int[] kindIndex = new int[kinds.length];
		for(int i=0; i<kinds.length; i++) kindIndex[i] = i;
		subTools.add(partSubTools("Shape", kindIndex, kinds), "Shape");
		subTools.add(subTools3D(), "3D");
		subTools.add(subToolsTile(), "Tile");
		toolStrip.add(subTools);
		middle.add(toolStrip);
		middle.add(javax.swing.Box.createHorizontalGlue());
		top.add(middle, BorderLayout.CENTER);
		JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
		statusLabel = new JLabel();
		statusLabel.setForeground(new Color(0x2E7D32));
		right.add(statusLabel);
		JButton save = new JButton(International.t("Save Stack"));
		save.setName("ideSave");
		save.setToolTipText(International.t("Write the stack, its scripts and its resources to disk"));
		save.setFocusable(false);
		save.addActionListener(e -> saveStack(false));
		right.add(save);
		top.add(right, BorderLayout.EAST);
		root.add(top, BorderLayout.NORTH);

		// left: cards, and the parts of the card shown
		cardModel = new DefaultListModel<Integer>();
		cardList = new JList<Integer>(cardModel){
			private static final long serialVersionUID = 1L;
			@Override protected void paintComponent(java.awt.Graphics g){
				super.paintComponent(g);
				paintNewCardHint(this, g);
			}
			//JList chooses by what its values begin with: here the card ids, which no row shows
			@Override public int getNextMatch(String prefix, int from, javax.swing.text.Position.Bias bias){ return -1; }
			//digits choose by the card's number, the one in the row
			@Override protected void processKeyEvent(KeyEvent e){
				int digit = e.getID()==KeyEvent.KEY_TYPED && !e.isAltDown() && !e.isControlDown() && !e.isMetaDown() ? Character.digit(e.getKeyChar(), 10) : -1;
				if(digit<0){ super.processKeyEvent(e); return; }
				e.consume();
				int at = typedCard(digit, e.getWhen(), getModel().getSize())-1;
				if(at>=0){ setSelectedIndex(at); ensureIndexIsVisible(at); }
			}
		};
		cardList.setName("ideCards");
		//right-click: the card menu (New Card…), on the card under the pointer (it is gone to first, as a click does)
		cardList.addMouseListener(new MouseAdapter(){
			@Override public void mousePressed(MouseEvent e){ if(e.isPopupTrigger()) showCardMenu(e); }
			@Override public void mouseReleased(MouseEvent e){ if(e.isPopupTrigger()) showCardMenu(e); }
		});
		cardList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		cardList.setCellRenderer(new DefaultListCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus){
				String text = cardText(index, (Integer)value);
				//a card with no name: its number, and in grey that it has none ("1  id 5494" was a number that meant nothing)
				String noName = (index+1)+"  "+International.t("(no name)");
				if(text.startsWith(noName) && !sel) text = "<html>"+(index+1)+"&nbsp;&nbsp;<span style='color:#8c8c8c'>"
					+International.t("(no name)").replace("&", "&amp;").replace("<", "&lt;")+"</span>"+escapeHtml(text.substring(noName.length())).replace("  ", "&nbsp;&nbsp;")+"</html>";
				super.getListCellRendererComponent(l, text, index, sel, focus);
				return this;
			}
		});
		cardList.addListSelectionListener(e -> {
			if(adjusting || e.getValueIsAdjusting()) return;
			Integer id = cardList.getSelectedValue();
			OStack st = PCARD.pc.stack;
			if(id==null || st==null || st.curCard==null || st.curCard.id==id) return;
			try{ TTalk.doScriptforMenu("go to card id "+id); }catch(xTalkException ex){}
		});
		partModel = new DefaultTreeModel(new DefaultMutableTreeNode());
		partTree = new JTree(partModel);
		partTree.setName("ideParts");
		partTree.setRootVisible(false);
		partTree.setShowsRootHandles(true);
		partTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
		partTree.setCellRenderer(new DefaultTreeCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel, boolean expanded, boolean leaf, int row, boolean focus){
				Object u = value instanceof DefaultMutableTreeNode ? ((DefaultMutableTreeNode)value).getUserObject() : null;
				String text = u instanceof ONode3D || u instanceof OShape && Scene3DWorld.is((OShape)u) ? label3D(u)
					: u instanceof OObject ? PartNavigator.label(new PartNavigator.Row((OObject)u, !(u instanceof OButton || u instanceof OField || u instanceof OShape)))
					: String.valueOf(u);
				OPanel panel = u instanceof OObject && !(u instanceof OCardBase) ? ((OObject)u).panel() : null;
				if(panel!=null) text += "   ["+International.t("panel {0}", panel.name==null || panel.name.isEmpty() ? "id "+panel.id : "“"+panel.name+"”")+"]";
				super.getTreeCellRendererComponent(tree, text, sel, expanded, leaf, row, focus);
				setIcon(null);
				if(u instanceof OObject && !sel && !((OObject)u).isShown() && (u instanceof OButton || u instanceof OField || u instanceof OShape) && !(u instanceof OShape && Scene3DWorld.is((OShape)u))) setForeground(Color.GRAY);
				if(u instanceof ONode3D && !sel && !((ONode3D)u).getVisible()) setForeground(Color.GRAY);
				if(u instanceof OCardBase) setFont(tree.getFont().deriveFont(Font.BOLD)); else setFont(tree.getFont());
				return this;
			}
		});
		partTree.addTreeSelectionListener(e -> {
			if(adjusting) return;
			Object u = selectedTreeObject();
			if(u instanceof OObject) pickFromTree((OObject)u);
		});
		partTree.addMouseListener(new MouseAdapter(){
			@Override public void mouseClicked(MouseEvent e){
				if(e.getClickCount()!=2) return;
				Object u = selectedTreeObject();
				if(u instanceof OShape && Scene3DWorld.is((OShape)u)) return; //(a 3D space has no script of its own)
				if(u instanceof OObject && StackProtection.effectiveUserLevel()>=5) ScriptEditor.openScriptEditor(PCARD.pc, (OObject)u);
			}
		});
		JScrollPane cardsPane = new JScrollPane(cardList);
		cardsPane.setBorder(null);
		JScrollPane partsPane = new JScrollPane(partTree);
		partsPane.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0xD8D8D8)));
		leftSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, cardsPane, partsPane);
		leftSplit.setResizeWeight(0.35);
		leftSplit.setBorder(null);

		// centre: the card (and the editors' tabs)
		canvasHost = new JPanel(new CanvasLayout());
		canvasHost.setName("ideCanvas");
		canvasHost.setBackground(new Color(0x9A9A9A));
		canvasHost.putClientProperty(IdeTheme.DARK_BACKGROUND, new Color(0x16, 0x17, 0x1A)); //round the card in dark mode
		canvasScroll = new JScrollPane(canvasHost);
		canvasScroll.setBorder(null);
		canvasScroll.getVerticalScrollBar().setUnitIncrement(16);
		canvasScroll.getHorizontalScrollBar().setUnitIncrement(16);
		canvasScroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter(){
			@Override public void componentResized(java.awt.event.ComponentEvent e){ refit(); }
		});
		canvasBars = new JPanel(new CardLayout());
		canvasBars.add(cardBar(), "card");
		canvasBars.add(paintBar(), "paint");
		cardTab = new JPanel(new BorderLayout());
		cardTab.add(canvasBars, BorderLayout.NORTH);
		cardTab.add(canvasScroll, BorderLayout.CENTER);
		tabs = new JTabbedPane();
		tabs.setName("ideTabs");
		tabs.addTab(International.t("Card"), new IdeTabIcon(false), cardTab, International.t("Back to the card from a script: this tab, or {0}", backToCardKey()));
		tabs.addChangeListener(e -> tabSelected());
		//with the card alone there is no tab strip: it comes when a script, an image or the resources open
		tabs.addContainerListener(new java.awt.event.ContainerAdapter(){
			@Override public void componentAdded(java.awt.event.ContainerEvent e){ SwingUtilities.invokeLater(GIde::updateTabStrip); }
			@Override public void componentRemoved(java.awt.event.ContainerEvent e){ SwingUtilities.invokeLater(GIde::updateTabStrip); }
		});
		updateTabStrip();

		// right: the inspector, or the paint colours and layers
		inspectorHolder = new JPanel(new BorderLayout());
		inspectorHolder.setName("ideInspector");
		JScrollPane inspectorScroll = new JScrollPane(inspectorHolder);
		inspectorScroll.setBorder(null);
		inspectorScroll.getVerticalScrollBar().setUnitIncrement(16);
		inspectorScroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		layerHolder = new JPanel(new BorderLayout());
		paintPane = new PaintPane();
		//the colours, pattern, fill and transparency as tabs with the chosen one's palette open, above the layers:
		//they are what painting picks from most (the tool palette's five buttons open them only as pop-ups)
		JPanel paintTop = new JPanel(new BorderLayout());
		paintSwatches = new IdePaintSwatches();
		paintSwatches.setName("idePaintSwatches");
		paintTop.add(paintSwatches, BorderLayout.CENTER);
		paintPane.add(paintTop, BorderLayout.NORTH);
		paintPane.add(layerHolder, BorderLayout.CENTER);
		rightPane = new JPanel(new CardLayout());
		rightPane.add(inspectorScroll, "inspector");
		//a short window: the pane scrolls (the layers keep room of their own) instead of the layers going under the palettes
		JScrollPane paintScroll = new JScrollPane(paintPane, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		paintScroll.setBorder(null);
		paintScroll.getVerticalScrollBar().setUnitIncrement(16);
		rightPane.add(paintScroll, "paint");
		rightPane.add(RunningObjectsPane.pane(), "running");
		rightPane.add(TilePane.pane(), "tiles");
		rightPane.setMinimumSize(new Dimension(0, 0));

		dock = new JPanel(new BorderLayout());
		dock.setName("ideDock");
		dock.setMinimumSize(new Dimension(0, 0));
		dock.setVisible(false);
		centerSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tabs, dock);
		centerSplit.setBorder(null);
		centerSplit.setResizeWeight(1);
		innerSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, centerSplit, rightPane);
		innerSplit.setResizeWeight(1);
		innerSplit.setName("ideInnerSplit");
		innerSplit.setBorder(null);
		innerSplit.setOneTouchExpandable(true);
		outerSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftSplit, innerSplit);
		outerSplit.setBorder(null);
		outerSplit.setOneTouchExpandable(true);
		leftSplit.setMinimumSize(new Dimension(0, 0));
		root.add(outerSplit, BorderLayout.CENTER);

		// bottom: the message line, only while it is shown (Message in the menus)
		JPanel bottom = new JPanel(new BorderLayout());
		messagePanel = new JPanel(new BorderLayout(6, 0));
		messagePanel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0xC8C8C8)),
			BorderFactory.createEmptyBorder(3, 8, 4, 8)));
		messageField = new JTextField();
		messageField.setName("ideMessage");
		messageField.addActionListener(e -> runMessage());
		messageOut = new JLabel(" ");
		messageOut.setForeground(new Color(0x555555));
		messageOut.setPreferredSize(new Dimension(260, messageOut.getPreferredSize().height));
		messagePanel.add(new JLabel(PCARD.pc.intl.getText("Message")+":"), BorderLayout.WEST);
		messagePanel.add(messageField, BorderLayout.CENTER);
		messagePanel.add(messageOut, BorderLayout.EAST);
		messagePanel.setVisible(false);
		bottom.add(messagePanel, BorderLayout.CENTER);
		root.add(bottom, BorderLayout.SOUTH);
		if(GMsg.area!=null) GMsg.area.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
			public void insertUpdate(javax.swing.event.DocumentEvent e){ mirrorMessage(); }
			public void removeUpdate(javax.swing.event.DocumentEvent e){ mirrorMessage(); }
			public void changedUpdate(javax.swing.event.DocumentEvent e){}
		});

		watcher = new Timer(300, e -> tick());
		//another window size: the panes share it again (folded or narrowed in a small window, they come back in a larger one)
		root.addComponentListener(new java.awt.event.ComponentAdapter(){
			@Override public void componentResized(java.awt.event.ComponentEvent e){ if(active) applyDividers(); }
		});
		//the inspector's form is as wide as its pane: made again once the pane has another width
		inspectorScroll.addComponentListener(new java.awt.event.ComponentAdapter(){
			@Override public void componentResized(java.awt.event.ComponentEvent e){
				if(!inspectorShows() || inspectorBuiltFor==inspectorWidth()) return;
				if(inspectorTimer==null){ inspectorTimer = new Timer(100, x -> { if(inspectorBuiltFor!=inspectorWidth()) rebuildInspector(); }); inspectorTimer.setRepeats(false); }
				inspectorTimer.restart();
			}
		});
	}

	private static boolean stripHidden;

	private static void updateTabStrip() {
		boolean hide = tabs.getTabCount()<=1;
		if(hide==stripHidden) return;
		stripHidden = hide;
		if(hide) tabs.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI(){
			@Override protected int calculateTabAreaHeight(int placement, int runCount, int maxTabHeight){ return 0; }
			@Override protected void paintTabArea(java.awt.Graphics g, int placement, int selected){}
			@Override protected Insets getContentBorderInsets(int placement){ return new Insets(0, 0, 0, 0); }
			@Override protected void paintContentBorder(java.awt.Graphics g, int placement, int selected){}
		});
		else tabs.updateUI();
		for(int i=0; i<tabs.getTabCount(); i++){ Component h = tabs.getTabComponentAt(i); if(h!=null) h.setVisible(!hide); }
		tabs.revalidate();
		tabs.repaint();
	}

	private static TBButton toolButton(String tool, ButtonGroup group, TBButtonListener listener) {
		TBButton b = new TBButton(PCARD.pc.intl.getToolText(tool), 0, 0);
		Dimension size = new Dimension(GToolBar.BUTTON_SIZE, GToolBar.BUTTON_SIZE);
		b.setPreferredSize(size); b.setMinimumSize(size); b.setMaximumSize(size);
		group.add(b);
		b.addActionListener(listener);
		b.addMouseListener(listener); //double-click / right-click: the tool's options, as on the palette
		toolButtons.add(b);
		return b;
	}

	private static JPanel subStrip() {
		JPanel p = new JPanel();
		p.setLayout(new javax.swing.BoxLayout(p, javax.swing.BoxLayout.X_AXIS));
		return p;
	}

	/** The paint tool the Paint tool goes back to (the last one used). */
	private static String lastPaintTool = "Pencil";
	/** The paint tool Paint chooses (the IDE's and the browse-time palette's). */
	static String lastPaintTool() { return lastPaintTool; }
	private static JToggleButton paintButton;
	private static JPanel subTools;
	/** Each part tool's sub-tool buttons: index 0 is the arrow, then one per kind (its client property "kind"). */
	private static final HashMap<String,ArrayList<JToggleButton>> partKinds = new HashMap<String,ArrayList<JToggleButton>>();

	/**
	 * A part tool's sub-tools: the arrow (choose, move and resize parts, as the tool always did) and one button per kind.
	 * With a kind chosen, a drag on the card draws a new part of that kind, a click puts one of the usual size there
	 * ({@link #clickedPartPlace}); the arrow comes back after.
	 */
	private static JPanel partSubTools(String tool, int[] kinds, String[] names) {
		JPanel p = subStrip();
		ButtonGroup group = new ButtonGroup();
		ArrayList<JToggleButton> list = new ArrayList<JToggleButton>();
		for(int i=-1; i<kinds.length; i++){
			final int kind = i<0 ? -1 : kinds[i];
			String key = i<0 ? "select" : tool.equals("Shape") ? names[i] : tool+kind;
			JToggleButton b = new JToggleButton(new IdeSubToolIcon(key, false));
			b.setSelectedIcon(new IdeSubToolIcon(key, true));
			b.setRolloverEnabled(true);
			b.setContentAreaFilled(false);
			b.setBorderPainted(false);
			b.setName(tool+":"+(i<0 ? "select" : tool.equals("Shape") ? names[i] : String.valueOf(kind)));
			b.putClientProperty("kind", kind);
			String tip;
			//(how: "Draw: Standard" did not say that a drag on the card draws it, or a click puts one of the usual size)
			if(i<0) tip = International.t("Choose, move and resize parts");
			else if(tool.equals("Shape")) tip = International.t("{0}: drag on the card (a click: the usual size)", ShapeEditor.kindName(names[i]));
			else tip = International.t("{0}: drag on the card (a click: the usual size)", PCARD.pc.intl.getDialogText(names[i]));
			b.setToolTipText(tip);
			b.setFocusable(false);
			b.setMargin(new java.awt.Insets(0, 0, 0, 0));
			Dimension size = new Dimension(GToolBar.BUTTON_SIZE, GToolBar.BUTTON_SIZE);
			b.setPreferredSize(size); b.setMinimumSize(size); b.setMaximumSize(size);
			final String shapeKind = tool.equals("Shape") && i>=0 ? names[i] : null;
			b.addActionListener(e -> chooseSubTool(tool, kind, shapeKind));
			group.add(b);
			list.add(b);
			p.add(b);
		}
		partKinds.put(tool, list);
		return p;
	}

	// ------------------------------------------------------------------ the tile tool (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.5)

	/** The tile tool is chosen: the card's tile layers are painted in the card (TileCardEdit), the browse tool under it. */
	static boolean toolTile;
	/** The tool before the tile tool (Esc in the tile editing goes back to it). */
	private static String beforeTile;
	private static JToggleButton toolTileButton, tileGrid, tileHits;
	/** Pen, Rectangle, Fill, Eraser, Eyedropper, Select (TileCardEdit.PEN…SELECT). */
	private static final ArrayList<JToggleButton> tileTools = new ArrayList<JToggleButton>();

	/** The tile tool's sub-tools: what a drag does, then the grid and the hits shown. */
	private static JPanel subToolsTile() {
		JPanel p = subStrip();
		ButtonGroup group = new ButtonGroup();
		String[] tips = {International.t("Pen: put the chosen tiles (B)"), International.t("Rectangle: fill a rectangle with them (U)"),
			International.t("Fill: the joined cells of the same tile (F)"), International.t("Eraser (E)"),
			International.t("Eyedropper: take the tile under the pointer (I, or the right button)"),
			International.t("Select: drag to choose cells, drag inside to move them; X / Y mirror, Z turns (S)")};
		for(int i=0; i<TileCardEdit.TOOL_KEYS.length; i++){
			final int tool = i;
			JToggleButton b = (JToggleButton)subButton3D(TileCardEdit.TOOL_KEYS[i], tips[i], true);
			b.setName("Tile:"+TileCardEdit.TOOL_KEYS[i]);
			b.addActionListener(e -> { startTile(); TileCardEdit.setTool(tool); });
			group.add(b);
			tileTools.add(b);
			p.add(b);
		}
		tileTools.get(0).setSelected(true);
		p.add(separator());
		tileGrid = (JToggleButton)subButton3D("tilegrid", International.t("Show the grid (G)"), true);
		tileGrid.setName("Tile:tilegrid");
		tileGrid.setSelected(TileCardEdit.grid);
		tileGrid.addActionListener(e -> { TileCardEdit.grid = tileGrid.isSelected(); TileCardEdit.changed(); });
		p.add(tileGrid);
		tileHits = (JToggleButton)subButton3D("tilehits", International.t("Show the hits: solid red, platform blue, walkCost as a number (H)"), true);
		tileHits.setName("Tile:tilehits");
		tileHits.setSelected(TileCardEdit.hits);
		tileHits.addActionListener(e -> { TileCardEdit.hits = tileHits.isSelected(); TileCardEdit.changed(); });
		p.add(tileHits);
		return p;
	}

	/** The tile tool chosen: the card's tile layers are painted (already: nothing changes). */
	private static void startTile() {
		if(TileCardEdit.active()){ if(!toolTile) tileStarted(); return; }
		if(!can3D()) return;
		if(tool3D || Scene3DCardEdit.active()){ tool3D = false; Scene3DCardEdit.stop(); }
		if(tabs!=null && tabs.getSelectedIndex()!=0) tabs.setSelectedIndex(0);
		TileCardEdit.start();
	}

	/** TileCardEdit started: the IDE shows the tile tool, its sub-tools and the tile pane. */
	static void tileStarted() {
		if(!active) return;
		if(!toolTile) beforeTile = lastEditTool!=null && !lastEditTool.equals("Tile") && !lastEditTool.equals("3D") ? lastEditTool : "Button";
		toolTile = true;
		lastEditTool = "Tile";
		showRightPane();
		refreshMode();
		TilePane.refresh(true);
	}

	/** Esc in the tile editing: the tool before Tile comes back (the IDE stays). */
	static void tileClosed() {
		if(!active || !toolTile) return;
		toolTile = false;
		TileCardEdit.stop();
		showRightPane();
		String back = beforeTile!=null ? beforeTile : "Button";
		SwingUtilities.invokeLater(() -> {
			if(active && !TileCardEdit.active() && AuthTool.tool==null && PCARD.pc.tool==null) chooseTool(back, null);
		});
	}

	/** Something chosen in the tile editing changed: the sub-tools and the tile pane follow. */
	static void tileChanged() {
		if(!active) return;
		refreshSubTools();
		TilePane.refresh(false);
	}

	// ------------------------------------------------------------------ the 3D tool

	/** The 3D tool is chosen: the card's 3D space is edited in the card (Scene3DCardEdit), the browse tool under it. */
	static boolean tool3D;
	/** The tool before the 3D tool (Esc in the 3D editing goes back to it). */
	private static String before3D;
	private static JToggleButton tool3DButton;
	/** Move, Turn, Size (Scene3DEditor.MOVE, TURN, SIZE). */
	private static final ArrayList<JToggleButton> modes3D = new ArrayList<JToggleButton>();
	/** The node chosen the last time, chosen again when the editing starts again (another card, the background). */
	private static ONode3D last3D;

	/** The 3D tool's sub-tools: Move, Turn, Size and Frame for what is chosen, then new models, cameras and lights. */
	private static JPanel subTools3D() {
		JPanel p = subStrip();
		ButtonGroup group = new ButtonGroup();
		String[] keys = {"move3d", "turn3d", "size3d"};
		String[] tips = {International.t("Drag the arrows to move (W)"), International.t("Drag the rings to turn (E)"), International.t("Drag the boxes to size (R)")};
		for(int i=0; i<3; i++){
			final int mode = i;
			JToggleButton b = (JToggleButton)subButton3D(keys[i], tips[i], true);
			b.addActionListener(e -> { start3D(); Scene3DEditView v = Scene3DCardEdit.view(); if(v!=null) v.setMode(mode); });
			group.add(b);
			modes3D.add(b);
			p.add(b);
		}
		modes3D.get(0).setSelected(true);
		AbstractButton frame = subButton3D("frame3d", International.t("Look at the chosen thing (F)"), false);
		frame.addActionListener(e -> { start3D(); Scene3DEditView v = Scene3DCardEdit.view(); if(v!=null){ v.frameChosen(); v.requestFocusInWindow(); } });
		p.add(frame);
		p.add(separator());
		String[][] news = {{"model3d", "New Model 3D"}, {"camera3d", "New Camera 3D"}, {"light3d", "New Light 3D"}};
		int[] kinds = {ONode3D.MODEL, ONode3D.CAMERA, ONode3D.LIGHT};
		for(int i=0; i<news.length; i++){
			final int kind = kinds[i];
			AbstractButton b = subButton3D(news[i][0], menu(news[i][1]), false);
			b.addActionListener(e -> { if(can3D()) Scene3DCardEdit.newNode(kind); });
			p.add(b);
		}
		AbstractButton presets = subButton3D("presets3d", International.t("3D Presets"), false);
		presets.addActionListener(e -> { if(can3D()) Preset3DShelf.open(); });
		p.add(presets);
		return p;
	}

	private static AbstractButton subButton3D(String key, String tip, boolean toggle) {
		AbstractButton b = toggle ? new JToggleButton(new IdeSubToolIcon(key, false)) : new JButton(new IdeSubToolIcon(key, false));
		b.setSelectedIcon(new IdeSubToolIcon(key, true));
		b.setPressedIcon(new IdeSubToolIcon(key, true));
		b.setRolloverEnabled(true);
		b.setContentAreaFilled(false);
		b.setBorderPainted(false);
		b.setName("3D:"+key);
		b.setToolTipText(tip);
		b.getAccessibleContext().setAccessibleName(tip);
		b.setFocusable(false);
		b.setMargin(new java.awt.Insets(0, 0, 0, 0));
		Dimension size = new Dimension(GToolBar.BUTTON_SIZE, GToolBar.BUTTON_SIZE);
		b.setPreferredSize(size); b.setMinimumSize(size); b.setMaximumSize(size);
		return b;
	}

	/** Whether the 3D space can be edited now (no handler running, the user level of the part tools). */
	private static boolean can3D() {
		PCARD pc = PCARD.pc;
		if(pc==null || pc.stack==null || pc.stack.curCard==null || !TTalk.idle) return false;
		if(StackProtection.effectiveUserLevel() < StackProtection.levelForTool("shape")) { java.awt.Toolkit.getDefaultToolkit().beep(); return false; }
		return true;
	}

	/** The 3D tool chosen: the card's 3D space is edited (already edited: nothing changes). */
	private static void start3D() {
		if(Scene3DCardEdit.active()){ if(!tool3D) scene3DStarted(); return; }
		if(!can3D()) return;
		if(tabs!=null && tabs.getSelectedIndex()!=0) tabs.setSelectedIndex(0);
		Scene3DCardEdit.start(chosenAgain());
	}

	/** The node chosen last, when it is still in the space the editing would edit (the card's or the background's). */
	private static ONode3D chosenAgain() {
		ONode3D n = last3D;
		OCardBase owner = Scene3DCardEdit.owner();
		if(n==null || owner==null) return null;
		Scene3DPart in = n.part();
		if(in==null || !in.nodes.contains(n)) return null;
		OCard cd = PCARD.pc.stack.curCard;
		return in.shape.parent==cd || in.shape.parent==cd.bg ? n : null;
	}

	/** Scene3DCardEdit started (the 3D tool, a node clicked with a part tool, a new node): the IDE shows the 3D tool. */
	static void scene3DStarted() {
		if(!active) return;
		if(toolTile){ toolTile = false; TileCardEdit.stop(); showRightPane(); }
		if(!tool3D) before3D = lastEditTool!=null && !lastEditTool.equals("3D") && !lastEditTool.equals("Tile") ? lastEditTool : "Button";
		tool3D = true;
		lastEditTool = "3D";
		refreshMode();
		scene3DChanged();
	}

	/** Esc in the 3D editing: the tool before 3D comes back (the IDE stays). */
	static void scene3DClosed() {
		if(!active || !tool3D) return;
		tool3D = false;
		String back = before3D!=null ? before3D : "Button";
		SwingUtilities.invokeLater(() -> {
			if(active && !Scene3DCardEdit.active() && AuthTool.tool==null && PCARD.pc.tool==null) chooseTool(back, null);
		});
	}

	/** Something else is chosen in the 3D editing, or the chosen thing was moved: the inspector and the part list follow. */
	static void scene3DChanged() {
		if(!active || !tool3D) return;
		ONode3D n = Scene3DCardEdit.chosen();
		if(n!=null) last3D = n;
		lastInspected = null; //(made again: its numbers are the node's now)
		refreshSubTools();
		if(!paintShown){
			OObject o = inspectorTarget();
			if(o!=null && StackProtection.effectiveUserLevel()>=4){ lastInspected = o; inspect(o); }
		}
		if(partTree!=null) selectInTree(inspectorTarget());
	}

	/** The 3D editing's mode changed (W/E/R): the sub-tools show it. */
	static void scene3DMode() {
		if(active) refreshSubTools();
	}

	/** Shows a part, card, background, 3D node or 3D space in the inspector. */
	private static void inspect(OObject o) {
		if(o instanceof ONode3D n){
			Scene3DPart in = n.part();
			if(in!=null){ showInspector(Scene3DInfoPanel.inspector(in.shape, n, GIde::changedBeside3D)); inspectorAgain = () -> inspect(o); }
			return;
		}
		if(o instanceof OShape s && Scene3DWorld.is(s)){ showInspector(Scene3DInfoPanel.inspector(s, null, GIde::changedBeside3D)); inspectorAgain = () -> inspect(o); return; }
		AuthDialog.openAuthDialog(PCARD.pc, o.objectType, o);
	}

	/** A setting changed in the inspector: the 3D editing draws again, the part list shows a new name. */
	private static void changedBeside3D() {
		Scene3DCardEdit.changedBeside();
		Scene3DPart shown = PCARD.pc.stack!=null ? Scene3DWorld.of(PCARD.pc.stack.curCard, false) : null;
		if(shown!=null) shown.repaint();
	}

	/** The 3D space's row and its nodes' rows of a layer's part tree (none when it has no nodes). */
	private static void add3DRows(DefaultMutableTreeNode layerNode, OCardBase layer) {
		Scene3DPart w = Scene3DWorld.of(layer, false);
		if(w==null || w.nodes.isEmpty()) return;
		DefaultMutableTreeNode space = new DefaultMutableTreeNode(w.shape);
		for(ONode3D n : w.nodes) if(n.parentNode()==null) add3DNode(space, n, 0);
		layerNode.add(space);
	}

	private static void add3DNode(DefaultMutableTreeNode into, ONode3D n, int depth) {
		DefaultMutableTreeNode row = new DefaultMutableTreeNode(n);
		if(depth<32) for(ONode3D c : n.children()) add3DNode(row, c, depth+1);
		into.add(row);
	}

	/** The text of a 3D row of the part tree. */
	private static String label3D(Object u) {
		if(u instanceof ONode3D n){
			String kind = switch(n.kind){ case ONode3D.CAMERA -> International.t("Camera"); case ONode3D.LIGHT -> International.t("Light"); case ONode3D.EMITTER -> International.t("Emitter"); default -> International.t("Model"); };
			String text = kind+"  "+(n.name.isEmpty() ? "id "+n.id : "“"+n.name+"”");
			// (which camera the card looks through: the first, or the one its space names)
			Scene3DPart seen = n.kind==ONode3D.CAMERA && n.part()!=null ? Scene3DPart.seenIn(n.part()) : null;
			return seen!=null && seen.camera()==n ? text+"  · "+International.t("the card's camera") : text;
		}
		return International.t("3D Space");
	}

	/** A 3D row of the part tree chosen: the 3D tool with that node chosen (the space's row: nothing chosen). */
	private static void pick3D(OObject o) {
		ONode3D n = o instanceof ONode3D ? (ONode3D)o : null;
		OShape space = n!=null ? (n.part()!=null ? n.part().shape : null) : (OShape)o;
		if(space==null) return;
		//while the background is edited, only its own space (the card's is not in the one being edited)
		if(HZ.editBackground && !(space.parent instanceof OBackground)){ java.awt.Toolkit.getDefaultToolkit().beep(); selectInTree(inspectorTarget()); return; }
		if(!can3D()) return;
		if(n!=null) last3D = n;
		if(Scene3DCardEdit.active()){ if(!tool3D) scene3DStarted(); Scene3DCardEdit.choose(n); }
		else{
			if(tabs!=null && tabs.getSelectedIndex()!=0) tabs.setSelectedIndex(0);
			Scene3DCardEdit.start(n);
		}
	}

	private static void chooseSubTool(String tool, int kind, String shapeKind) {
		if(!tool.equals(currentToolName())) chooseTool(tool, null);
		if(!tool.equals(currentToolName())) { refreshSubTools(); return; } //(not allowed at this user level, a handler running)
		ButtonGUI.drawStyle = tool.equals("Button") ? kind : -1;
		FieldGUI.drawStyle = tool.equals("Field") ? kind : -1;
		ShapeEditor.drawing = tool.equals("Shape") && kind>=0;
		if(shapeKind!=null) ShapeEditor.currentKind = shapeKind;
		refreshSubTools();
	}

	/**
	 * A click (no drag) on the card with a part kind chosen: the top left of a new part of the usual size (w × h, as the
	 * Objects menu makes one), at the clicked point and moved in as far as it needs to be all on the card. Card coordinates.
	 * (A click used to draw nothing: beginners clicked the card, saw nothing and did not know a drag was needed.)
	 */
	static java.awt.Point clickedPartPlace(int x, int y, int w, int h) {
		OStack st = PCARD.pc!=null ? PCARD.pc.stack : null;
		int cw = st!=null ? st.width : x+w, ch = st!=null ? st.height : y+h;
		return new java.awt.Point(Math.max(0, Math.min(x, cw-w)), Math.max(0, Math.min(y, ch-h)));
	}

	/** A part was drawn with a sub-tool: the arrow is chosen again (ButtonGUI, FieldGUI, ShapeTool call it). */
	static void subToolUsed() {
		if(active) refreshSubTools();
	}

	/** The tool changed: a kind chosen for another tool is let go (a drag with the new tool picks and moves again). */
	private static void resetDrawing(String tool) {
		if(!tool.equals("Button")) ButtonGUI.drawStyle = -1;
		if(!tool.equals("Field")) FieldGUI.drawStyle = -1;
		if(!tool.equals("Shape")) ShapeEditor.drawing = false;
	}

	private static String shownTool;

	private static void refreshSubTools() {
		if(subTools==null) return;
		String now = currentToolName();
		if(!now.equals(shownTool)){ resetDrawing(now); shownTool = now; }
		boolean paint = paintMode();
		if(paint) lastPaintTool = now;
		if(paintButton.isSelected()!=paint) paintButton.setSelected(paint);
		String card = paint ? "Paint" : now.equals("3D") ? "3D" : now.equals("Tile") ? "Tile" : partKinds.containsKey(now) ? now : null;
		if(now.equals("Tile")){
			for(int i=0; i<tileTools.size(); i++){ boolean on = i==TileCardEdit.tool; if(tileTools.get(i).isSelected()!=on) tileTools.get(i).setSelected(on); }
			if(tileGrid.isSelected()!=TileCardEdit.grid) tileGrid.setSelected(TileCardEdit.grid);
			if(tileHits.isSelected()!=TileCardEdit.hits) tileHits.setSelected(TileCardEdit.hits);
		}
		Scene3DEditView view3D = Scene3DCardEdit.view();
		if(now.equals("3D") && view3D!=null && view3D.ed.mode>=0 && view3D.ed.mode<modes3D.size()){
			JToggleButton m = modes3D.get(view3D.ed.mode);
			if(!m.isSelected()) m.setSelected(true);
		}
		subTools.setVisible(card!=null);
		if(card!=null) ((CardLayout)subTools.getLayout()).show(subTools, card);
		ArrayList<JToggleButton> list = partKinds.get(now);
		if(list!=null){
			int kind = now.equals("Button") ? ButtonGUI.drawStyle : now.equals("Field") ? FieldGUI.drawStyle : -1;
			for(JToggleButton b : list){
				boolean on;
				if(now.equals("Shape")){
					String name = b.getName().substring("Shape:".length());
					on = ShapeEditor.drawing ? name.equals(ShapeEditor.currentKind) : name.equals("select");
				}
				else on = ((Integer)b.getClientProperty("kind"))==kind;
				if(b.isSelected()!=on) b.setSelected(on);
			}
		}
	}

	/** The paint pane: as tall as the view when there is room, its palettes and at least LAYERS_MIN of layers when not (it scrolls). */
	private static final class PaintPane extends JPanel implements javax.swing.Scrollable {
		private static final long serialVersionUID = 1L;
		static final int LAYERS_MIN = 260;
		PaintPane() { super(new BorderLayout()); }
		@Override public Dimension getPreferredSize() {
			Dimension d = super.getPreferredSize();
			Component top = ((BorderLayout)getLayout()).getLayoutComponent(BorderLayout.NORTH);
			if(top!=null) d.height = Math.max(d.height, top.getPreferredSize().height + LAYERS_MIN);
			return d;
		}
		@Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
		@Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
		@Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return Math.max(16, r.height-32); }
		@Override public boolean getScrollableTracksViewportWidth() { return true; }
		@Override public boolean getScrollableTracksViewportHeight() {
			return getParent() instanceof javax.swing.JViewport && getParent().getHeight() >= getPreferredSize().height;
		}
	}

	private static JComponent separator() {
		JSeparator s = new JSeparator(SwingConstants.VERTICAL);
		Dimension d = new Dimension(9, GToolBar.BUTTON_SIZE);
		s.setPreferredSize(d); s.setMaximumSize(d);
		return s;
	}


	private static JButton smallButton(String text, String menuCommand) {
		JButton b = new JButton(text);
		b.setMargin(new Insets(1, 4, 1, 4));
		b.setFocusable(false);
		b.addActionListener(e -> doMenu(menuCommand));
		return b;
	}

	/** A menu command as the user's choice from the menu bar (the stack's doMenu handler gets it first). */
	private static void doMenu(String english) {
		if(!TTalk.idle || PCARD.pc.stack==null || PCARD.pc.stack.curCard==null) return;
		TTalk.CallMessage("doMenu", new String[]{menu(english), ""}, PCARD.pc.stack.curCard);
	}

	/** A two-way setting of the bars above the card (a check box: its state shows, unlike an Aqua toggle button). */
	private static JCheckBox barCheck(String text) {
		JCheckBox b = new JCheckBox(text);
		b.setFocusable(false);
		b.setOpaque(false);
		return b;
	}

	/**
	 * Prev and Next as one small pair: Aqua's push buttons were 75 px each for an arrow, and the card's number and name after
	 * them had 40 px left of a 440 px tab ("カー…").
	 */
	private static JPanel prevNext() {
		JPanel pair = new JPanel(new java.awt.GridLayout(1, 2, 0, 0));
		pair.setOpaque(false);
		String[][] both = {{"Prev", "Prev", "go prev", "first"}, {"Next", "Next", "go next", "last"}};
		for(String[] b : both){
			boolean left = b[3].equals("first");
			//(a drawn triangle, not the text ◀: Aqua's padding left no room for text in a narrow button, it showed "…")
			JButton button = new JButton(new javax.swing.Icon(){
				@Override public int getIconWidth(){ return IdeScale.px(8); }
				@Override public int getIconHeight(){ return IdeScale.px(9); }
				@Override public void paintIcon(Component c, java.awt.Graphics g, int x, int y){
					java.awt.Graphics2D g2 = (java.awt.Graphics2D)g.create();
					g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
					g2.setColor(c.isEnabled() ? c.getForeground() : Color.GRAY);
					int w = getIconWidth(), h = getIconHeight();
					java.awt.Polygon tri = left ? new java.awt.Polygon(new int[]{x+w, x, x+w}, new int[]{y, y+h/2, y+h}, 3)
						: new java.awt.Polygon(new int[]{x, x+w, x}, new int[]{y, y+h/2, y+h}, 3);
					g2.fill(tri);
					g2.dispose();
				}
			});
			button.getAccessibleContext().setAccessibleName(PCARD.pc.intl.getText(b[1]));
			button.setToolTipText(PCARD.pc.intl.getText(b[1]));
			button.setFocusable(false);
			button.putClientProperty("JButton.buttonType", "segmented"); //(macOS: joined, as wide as the arrow; elsewhere ignored)
			button.putClientProperty("JButton.segmentPosition", b[3]);
			button.setMargin(new Insets(1, 2, 1, 2));
			button.setPreferredSize(new Dimension(IdeScale.px(28), button.getPreferredSize().height));
			String go = b[2];
			button.addActionListener(e -> go(go));
			pair.add(button);
		}
		return pair;
	}

	private static JPanel cardBar() {
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		bar.add(prevNext());
		bar.add(separator());
		bgToggle = barCheck(PCARD.pc.intl.getText("Background"));
		bgToggle.setName("ideBackground");
		bgToggle.setToolTipText(International.t("Edit the shared background (every card of the background shows the change)"));
		bgToggle.addActionListener(e -> { bgToggle.setSelected(HZ.editBackground); doMenu("Background"); });
		bar.add(bgToggle);
		bar.add(fitToggle("ideFit"));
		bar.add(separator());
		pendingLabel = new JLabel();
		pendingLabel.setName("idePendingIcons");
		pendingLabel.setForeground(new Color(0xB26A00));
		pendingLabel.setVisible(false);
		bar.add(pendingLabel);
		//the card's number and name after the buttons: a long name does not move them
		cardLabel = new JLabel();
		cardLabel.setName("ideCardLabel");
		return withLabel(bar, cardLabel);
	}

	/** The buttons at their size, the label in the room that is left (shortened with … when the tab is narrow, the whole
	 *  text as its tooltip): a FlowLayout put a label that did not fit on a second row the bar never shows. */
	private static JPanel withLabel(JPanel buttons, JLabel label) {
		JPanel bar = new JPanel(new BorderLayout(4, 0));
		bar.add(buttons, BorderLayout.WEST);
		bar.add(label, BorderLayout.CENTER);
		label.setMinimumSize(new Dimension(0, 0));
		label.addPropertyChangeListener("text", e -> label.setToolTipText(label.getText()==null || label.getText().isEmpty() ? null : label.getText()));
		return bar;
	}

	private static JPanel paintBar() {
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		bar.add(prevNext());
		bar.add(separator());
		paintBgToggle = barCheck(PCARD.pc.intl.getText("Background"));
		JToggleButton bg = paintBgToggle;
		bg.setToolTipText(International.t("Edit the shared background (every card of the background shows the change)"));
		bg.addActionListener(e -> { bg.setSelected(HZ.editBackground); doMenu("Background"); });
		bar.add(bg);
		toolOptions = new JButton(International.t("Tool Options…"));
		toolOptions.setName("ideToolOptions");
		toolOptions.setFocusable(false);
		toolOptions.addActionListener(e -> {
			String tool = currentToolName();
			if(GToolOptions.hasOptions(tool)) GToolOptions.show(toolOptions, tool);
		});
		bar.add(toolOptions);
		bar.add(fitToggle("ideFitPaint"));
		//the zoom as a pop-up (25%…3200%, a percent can be typed too): FatBits alone only knew 100% and 800%
		zoomBox = new javax.swing.JComboBox<String>(ZOOM_CHOICES);
		zoomBox.setName("ideZoom");
		zoomBox.setEditable(true);
		zoomBox.setFocusable(false);
		zoomBox.setToolTipText(PCARD.pc.intl.getText("Zoom"));
		zoomBox.setPrototypeDisplayValue("3200%  ");
		zoomBox.addActionListener(e -> {
			if(zoomBoxSetting) return;
			Object v = zoomBox.getSelectedItem();
			if(v==null) return;
			try{
				int pct = Math.round(Float.parseFloat(v.toString().trim().replace("%", "").trim()));
				if(pct>0) GMenuPaint.doMenu("Zoom "+pct+"%");
			}catch(NumberFormatException ex){}
			refreshPaintBar();
		});
		bar.add(zoomBox);
		bar.add(separator());
		targetLabel = new JLabel();
		targetLabel.setName("idePaintTarget");
		return withLabel(bar, targetLabel);
	}

	// ------------------------------------------------------------------ Fit: the whole card in the card tab

	/** Whole Card: on at first (a card bigger than the tab at the usual zoom is shown whole), the user's choice is kept. */
	private static boolean fit = true;
	private static final ArrayList<JToggleButton> fitToggles = new ArrayList<JToggleButton>();
	private static Timer fitTimer;

	private static JToggleButton fitToggle(String name) {
		JToggleButton b = barCheck(International.t("Whole Card"));
		b.setName(name);
		b.setSelected(fit);
		b.setToolTipText(International.t("Show the whole card in the tab (only while editing; Browse shows it at its size)"));
		b.addActionListener(e -> setFit(b.isSelected()));
		fitToggles.add(b);
		return b;
	}

	static void setFit(boolean on) {
		fit = on;
		Preferences p = prefs();
		if(p!=null) p.putBoolean("fit", on);
		for(JToggleButton b : fitToggles) b.setSelected(on);
		applyFit();
	}

	/**
	 * The percent the card is shown at (0: the usual zoom). A whole magnification, so that a card pixel is always the same
	 * number of screen pixels: the usual zoom without its fraction, and with Whole Card the largest one that fits the tab.
	 * Only a card larger than the tab at 100% is made smaller, and only with Whole Card: to half its size on a Retina display
	 * (a card pixel is a screen pixel there) when that fits, else in 5% steps, at least 25%.
	 */
	private static int cardPercent() {
		OStack st = PCARD.pc.stack;
		if(st==null || st.width<=0 || st.height<=0) return 0;
		int natural = PCARD.usualScalePercent();
		//(the tab's whole room: a card that fits has no scroll bars, those of the size before do not count)
		int w = canvasScroll.getWidth(), h = canvasScroll.getHeight();
		double room = fit && w>0 && h>0 ? Math.min(w*100.0/st.width, h*100.0/st.height) : Double.MAX_VALUE;
		java.awt.GraphicsConfiguration screen = PCARD.pc.getGraphicsConfiguration();
		int p = wholePercent(natural, room, screen!=null ? screen.getDefaultTransform().getScaleX() : 1);
		return p==natural ? 0 : p;
	}

	/** {@link #cardPercent} from the usual zoom, the percent that would just fill the room, and the display's own scale. */
	static int wholePercent(int natural, double room, double device) {
		if(room>=100) return Math.max(100, (int)Math.min(natural, room)/100*100);
		if(room>=50 && device==2) return 50;
		return Math.max(25, (int)Math.floor(room/5)*5);
	}

	/** The usual zoom was chosen anew (Settings, the stack's own): shown from it, then at the IDE's magnification again. */
	static void usualZoomChanged() {
		if(!active) return;
		PCARD.ideScalePercent = 0;
		refit();
	}

	/** Shows the card at {@link #cardPercent}: the card's views are made again at the new size. */
	private static void applyFit() {
		if(!active) return;
		int want = cardPercent();
		if(want==PCARD.ideScalePercent) return;
		setScale(want);
	}

	private static void setScale(int percent) {
		PCARD pc = PCARD.pc;
		OObject selected = inspectorTarget();
		PCARD.ideScalePercent = percent;
		if(pc.stack!=null && pc.stack.curCard!=null) OCard.reloadCurrentCard();
		//the selection frame goes with the rebuilt views: select the part again
		if((selected instanceof OButton || selected instanceof OField) && selected.objectType.equals(PartToolSwitch.toolKind())){
			OObject again = findAgain(selected);
			if(again!=null) PartToolSwitch.select(again);
		}
		canvasHost.revalidate();
		pc.validate(); //laid out at once: the card's size is the new one right after
		canvasHost.repaint();
		pc.mainPane.repaint();
	}

	/** The part with the same id on the rebuilt card. */
	private static OObject findAgain(OObject o) {
		OStack st = PCARD.pc.stack;
		if(st==null || st.curCard==null) return null;
		for(OCardBase layer : new OCardBase[]{st.curCard, st.curCard.bg}){
			if(layer==null) continue;
			for(OObject p : layer.stacking()) if(p.id==o.id && p.objectType.equals(o.objectType) && (o.parent instanceof OCard)==(layer instanceof OCard)) return p;
		}
		return null;
	}

	/** The tab changed size (a pane opened or closed, the window resized): the card's size is judged again, a moment later. */
	private static void refit() {
		if(!active) return;
		if(fitTimer==null){ fitTimer = new Timer(200, e -> applyFit()); fitTimer.setRepeats(false); }
		fitTimer.restart();
	}

	/** The list of open stacks: the one edited first, then the stacks in windows of their own (front to back). */
	private static void refreshStacks() {
		OStack st = PCARD.pc.stack;
		java.util.List<String[]> others = TTalk.windowStackEntries();
		StringBuilder sig = new StringBuilder(st==null ? "" : st.getTitleName());
		for(String[] o : others) sig.append('\u0001').append(o[0]).append('\u0002').append(o[1]);
		if(sig.toString().equals(shownStackList)) return;
		shownStackList = sig.toString();
		adjusting = true;
		try{
			stackBox.removeAllItems();
			stackKeys.clear();
			stackBox.addItem(st==null ? "" : st.getTitleName());
			for(String[] o : others){ stackKeys.add(o[0]); stackBox.addItem(o[1]); }
			stackBox.setSelectedIndex(0);
			stackBox.setVisible(!others.isEmpty());
		}finally{ adjusting = false; }
	}

	/** Another open stack chosen: it comes into this window (as a click on its window would) and the IDE edits it. */
	private static void switchStack() {
		if(adjusting) return;
		int i = stackBox.getSelectedIndex();
		if(i<=0 || i-1>=stackKeys.size()) return;
		String key = stackKeys.get(i-1);
		String tool = lastEditTool;
		adjusting = true;
		try{ stackBox.setSelectedIndex(0); }finally{ adjusting = false; }
		TTalk.resumeWindowStack(key);
		//once it is there: the editing tool again (opening a stack chooses the browse tool)
		TTalk.runOnScriptThread(() -> SwingUtilities.invokeLater(() -> {
			if(active && PCARD.pc.tool==null && AuthTool.tool==null && tool!=null) chooseTool(tool, null);
		}));
	}

	/** The stack on show changed (another one chosen, a script's go to stack): what belonged to the old one goes. */
	private static void stackChanged() {
		OStack st = PCARD.pc.stack;
		if(st==shownStack) return;
		shownStack = st;
		if(resources!=null && resources.stack()!=st) dropResources();
		for(Hosted h : new ArrayList<Hosted>(hosted)) if(!((IdeHostable)h.frame).belongsTo(st)){ giveBack(h); hosted.remove(h); remembered.add(h); }
		for(Hosted r : new ArrayList<Hosted>(remembered)) if(((IdeHostable)r.frame).belongsTo(st) && find(r.frame)==null){ remembered.remove(r); host(r.frame); }
		lastInspected = null;
		refit();
	}

	// ------------------------------------------------------------------ a stack left for a window of its own

	/** What the IDE had of a stack left for a window of its own (StackParking): it is its again when it comes back. */
	static final class Parked {
		OStack stack;
		final java.util.LinkedHashMap<String,Integer> icons = new java.util.LinkedHashMap<String,Integer>();
		String selectedPart;
		boolean resources, resourcesInFront;
	}

	/** The resource tab to open again for the stack that came back (stackChanged), and the part to select again (tick). */
	private static Parked reopenResources;
	private static OObject reselect;

	/** The stack on show is left for a window of its own: its provisional icons, the part selected and whether its resource
	 *  list was open are noted (by key: the stack is read again when it comes back). Any thread. */
	static Parked park(OStack st) {
		Parked p = new Parked();
		Runnable r = () -> {
			for(java.util.Iterator<java.util.Map.Entry<OButton,Integer>> it = pendingIcons.entrySet().iterator(); it.hasNext();){
				java.util.Map.Entry<OButton,Integer> e = it.next();
				OButton b = e.getKey();
				if(b.parent instanceof OCardBase && ((OCardBase)b.parent).stack==st){ p.icons.put(ScriptHistory.keyOf(b), e.getValue()); it.remove(); }
			}
			if(active && PCARD.pc.stack==st){
				OObject sel = inspectorTarget();
				if(sel instanceof OButton || sel instanceof OField) p.selectedPart = ScriptHistory.keyOf(sel);
			}
			if(resources!=null && resources.stack()==st){
				p.resources = true;
				p.resourcesInFront = tabs.getSelectedComponent()==resources;
			}
			if(root!=null) updatePending();
		};
		if(SwingUtilities.isEventDispatchThread()) r.run();
		else try{ SwingUtilities.invokeAndWait(r); }catch(Exception e){ e.printStackTrace(); }
		return p.icons.isEmpty() && p.selectedPart==null && !p.resources ? null : p;
	}

	/** The parked stack is back on show ({@code st}, read again): what the IDE had of it is its again. */
	static void unpark(OStack st, Parked p) {
		if(p==null || st==null) return;
		Runnable r = () -> {
			for(java.util.Map.Entry<String,Integer> e : p.icons.entrySet()){
				OObject b = ScriptHistory.find(st, e.getKey());
				if(b instanceof OButton) pendingIcons.put((OButton)b, e.getValue());
			}
			if(!p.icons.isEmpty()){
				if(root!=null) updatePending();
				if(active && st.curCard!=null) OCard.reloadCurrentCard(); //the provisional icons show again
			}
			reselect = p.selectedPart==null ? null : ScriptHistory.find(st, p.selectedPart);
			if(p.resources){ p.stack = st; reopenResources = p; }
		};
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
	}

	/** The part selected when its stack was left, selected again once its tool is back (the stack list chooses it after). */
	private static void reselectPart() {
		Parked res = reopenResources;
		if(res!=null){
			reopenResources = null;
			if(res.stack==PCARD.pc.stack && (resources==null || resources.stack()!=res.stack)){
				Component front = tabs.getSelectedComponent();
				showResources(null);
				if(!res.resourcesInFront && front!=null && tabs.indexOfComponent(front)>=0) tabs.setSelectedComponent(front);
			}
		}
		OObject part = reselect;
		if(part==null) return;
		OStack st = PCARD.pc.stack;
		if(!(part.parent instanceof OCardBase) || ((OCardBase)part.parent).stack!=st){ reselect = null; return; }
		if(!(AuthTool.tool instanceof ButtonTool) && !(AuthTool.tool instanceof FieldTool)) return;
		reselect = null;
		if(!part.objectType.equals(PartToolSwitch.toolKind())) return;
		if(part.parent!=st.curCard && part.parent!=st.curCard.bg) return;
		PartToolSwitch.select(part);
	}

	// ------------------------------------------------------------------ closing with unsaved work

	/** For the tests: the answer to the close question (0 Save, 1 Don't Save, 2 Cancel); null asks. */
	static volatile java.util.function.IntSupplier closeAnswerForTest;

	/**
	 * The stack is closing (Close Stack, the window's close box) while the IDE edits it: what is not saved yet - script
	 * drafts, image editors, resource changes, provisional icons - is listed in one question, Save / Don't Save / Cancel.
	 * Save writes them into the stack (the stack itself is then written by the close), Don't Save drops them (so the
	 * editors do not ask again), Cancel keeps the stack open. Any thread; true when the close goes on.
	 */
	static boolean confirmStackClose() {
		if(!active || GraphicsEnvironment.isHeadless() && closeAnswerForTest==null) return true;
		final boolean[] go = { true };
		Runnable ask = () -> {
			ArrayList<String> items = unsavedItems();
			if(items.isEmpty()) return;
			int answer;
			if(closeAnswerForTest!=null) answer = closeAnswerForTest.getAsInt();
			else{
				StringBuilder m = new StringBuilder(International.t("These changes in the stack are not saved yet:"));
				for(String item : items) m.append("\n  • ").append(item);
				String save = International.t("Save"), dont = International.t("Don't Save"), cancel = International.t("Cancel");
				answer = javax.swing.JOptionPane.showOptionDialog(PCARD.pc, m.toString(), International.t("Close Stack"),
					javax.swing.JOptionPane.DEFAULT_OPTION, javax.swing.JOptionPane.WARNING_MESSAGE, null, new Object[]{save, dont, cancel}, save);
			}
			if(answer==0) go[0] = saveDrafts();
			else if(answer==1) discardDrafts();
			else go[0] = false;
		};
		if(SwingUtilities.isEventDispatchThread()) ask.run();
		else try{ SwingUtilities.invokeAndWait(ask); }catch(Exception e){ e.printStackTrace(); }
		return go[0];
	}

	/** What is not saved yet, one line each. */
	static ArrayList<String> unsavedItems() {
		ArrayList<String> items = new ArrayList<String>();
		OStack st = PCARD.pc.stack;
		if(st==null) return items;
		ScriptEditor editor = st.scriptEditor;
		if(editor!=null){
			int n = editor.unsavedCount();
			if(n>0) items.add(International.t("Scripts: {0}", n));
		}
		int images = 0;
		for(Hosted h : allHosted()) if(h.frame instanceof IconEditor && ((IconEditor)h.frame).belongsTo(st) && ((IconEditor)h.frame).hasDraft()) images++;
		if(images>0) items.add(International.t("Pictures being edited: {0}", images));
		for(UnappliedEdits e : unappliedElsewhere(st)) items.add(e.unapplied());
		ResSession session = ResSession.find(st);
		if(session!=null && session.isDirty()) items.add(International.t("Resources"));
		int icons = 0;
		for(OButton b : pendingIcons.keySet()) if(b.parent instanceof OCardBase && ((OCardBase)b.parent).stack==st) icons++;
		if(icons>0) items.add(International.t("{0} icon(s) assigned when the stack is saved", icons));
		return items;
	}

	/** The other editors with edits not applied (a timeline, a card animation, a shader, a sound): the pictures are counted together. */
	private static ArrayList<UnappliedEdits> unappliedElsewhere(OStack st) {
		ArrayList<UnappliedEdits> list = new ArrayList<UnappliedEdits>();
		for(UnappliedEdits e : UnappliedQuestion.of(st, false)) if(!(e instanceof IconEditor && isEditorTab((IconEditor)e))) list.add(e);
		return list;
	}
	private static boolean isEditorTab(java.awt.Window f) {
		for(Hosted h : allHosted()) if(h.frame==f) return true;
		return false;
	}

	private static ArrayList<Hosted> allHosted() {
		ArrayList<Hosted> all = new ArrayList<Hosted>(hosted);
		all.addAll(remembered);
		return all;
	}

	/** What the editors of this stack are drawing goes where a save takes it from; another stack's (parked) stay its. */
	private static void saveDraftsOf(OStack st) {
		for(Hosted h : allHosted()) if(((IdeHostable)h.frame).belongsTo(st)) ((IdeHostable)h.frame).applyDraft();
	}

	/** Save in the close question: drafts into the stack; false when something could not be saved (the close stops). */
	private static boolean saveDrafts() {
		PCARD pc = PCARD.pc;
		OStack st = pc.stack;
		saveDraftsOf(st);
		PaintTool.owner = pc;
		if(!UnappliedQuestion.applyAll(unappliedElsewhere(st))) return false;
		ScriptEditor editor = st.scriptEditor;
		if(editor!=null && editor.hasUnsaved()) editor.saveAll();
		if(editor!=null && editor.hasUnsaved()) return false;
		ResSession session = ResSession.find(st);
		if(session!=null && session.isDirty() && !session.save()) return false;
		applyPendingIcons(st);
		return true;
	}

	/** Don't Save in the close question: the drafts are dropped and the editors will not ask about them again. */
	private static void discardDrafts() {
		OStack st = PCARD.pc.stack;
		ScriptEditor editor = st.scriptEditor;
		if(editor!=null) editor.dropUnsaved();
		for(Hosted h : allHosted()) if(h.frame instanceof IconEditor && ((IconEditor)h.frame).belongsTo(st)) ((IconEditor)h.frame).dropDraft();
		for(UnappliedEdits e : unappliedElsewhere(st)) e.dropEdits();
		ResSession session = ResSession.find(st);
		if(session!=null) session.discard();
		pendingIcons.keySet().removeIf(b -> b.parent instanceof OCardBase && ((OCardBase)b.parent).stack==st);
		updatePending();
	}

	private static void go(String script) {
		if(!TTalk.idle) return;
		try{ TTalk.doScriptforMenu(script); }catch(xTalkException ex){}
	}

	/** The card pane in the middle of the card tab at its size (scrolled when bigger than the tab). The margin round it gives
	 *  way before the card does: a card that just fits the tab is shown whole at its size, without scroll bars. */
	private static final class CanvasLayout implements LayoutManager {
		static final int MARGIN = 16;
		private static int margin(int card, int room) { return card<=room ? Math.min(MARGIN, (room-card)/2) : MARGIN; }
		private Dimension cardSize() {
			PCARD pc = PCARD.pc;
			if(pc!=null && pc.stack!=null && pc.stack.width>0) return new Dimension(PCARD.toPhysical(pc.stack.width), PCARD.toPhysical(pc.stack.height));
			return pc!=null && pc.mainPane!=null ? pc.mainPane.getSize() : new Dimension(512, 342);
		}
		public void addLayoutComponent(String name, Component comp){}
		public void removeLayoutComponent(Component comp){}
		public Dimension preferredLayoutSize(Container parent){ 
			Dimension d = cardSize();
			//both ways or neither: a card scrolled one way has a bar in the other way's room
			boolean whole = d.width<=canvasScroll.getWidth() && d.height<=canvasScroll.getHeight();
			return new Dimension(d.width+2*(whole ? margin(d.width, canvasScroll.getWidth()) : MARGIN),
				d.height+2*(whole ? margin(d.height, canvasScroll.getHeight()) : MARGIN));
		}
		public Dimension minimumLayoutSize(Container parent){ return preferredLayoutSize(parent); }
		public void layoutContainer(Container parent){
			Dimension d = cardSize();
			Dimension all = preferredLayoutSize(parent);
			int x = Math.max((all.width-d.width)/2, (parent.getWidth()-d.width)/2), y = Math.max((all.height-d.height)/2, (parent.getHeight()-d.height)/2);
			for(Component c : parent.getComponents()) c.setBounds(x, y, d.width, d.height);
		}
	}

	// ------------------------------------------------------------------ entering and leaving

	private static void enter() {
		PCARD pc = PCARD.pc;
		if(active || pc.mainPane==null) return;
		if(root==null) build();
		java.awt.Rectangle card = WindowUI.cardWindowRect();
		classicBounds = pc.getBounds();
		cardDx = card.x-classicBounds.x; cardDy = card.y-classicBounds.y;
		chromeW = classicBounds.width-card.width; chromeH = classicBounds.height-card.height;
		classicContent = pc.getContentPane();
		classicContent.remove(pc.mainPane);
		canvasHost.add(pc.mainPane);
		pc.setContentPane(root);
		active = true;
		IdeTheme.attach(pc.getRootPane(), root); //dark when the system is
		IdeScale.attach(root); //the IDE's text at the size chosen in Tool > IDE Size
		if(pc.toolbar!=null) pc.toolbar.holdForIde();
		GLayerPalette.deactivate();
		if(GMsg.msg!=null && GMsg.msg.isVisible()){ GMsg.msg.setVisible(false); showMessage(true); }
		hideStackPalettes();
		settingOwnBounds = true;
		try{
			//the IDE's window is resized as the user likes (a stack's card window is often fixed in size)
			classicResizable = pc.isResizable();
			classicMinimum = pc.isMinimumSizeSet() ? pc.getMinimumSize() : null;
			pc.setResizable(true);
			pc.setMinimumSize(new Dimension(640, 420));
			pc.setBounds(ideBounds());
		}finally{ settingOwnBounds = false; }
		//the right pane matches the tool before the pane widths are applied: Return to Editing straight into painting must
		//not make refreshMode take the paint widths (part tree folded) for the card editing ones
		showPaintPane(paintMode());
		restoreDividers();
		pc.validate();
		hostOpenEditors();
		refreshAll();
		SwingUtilities.invokeLater(GIde::measureToolStrip); //the floating palette comes there next time
		SwingUtilities.invokeLater(GIde::applyFit);
		if(!pendingIcons.isEmpty() && pc.stack.curCard!=null) OCard.reloadCurrentCard(); //the provisional icons show again
		java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(dividerWatch, java.awt.AWTEvent.MOUSE_EVENT_MASK);
		watcher.start();
		pc.mainPane.repaint();
		pc.toFront();
		pc.requestFocusInWindow();
	}

	/** The classic layout back (the tool is left as it is: Browse put it to browse first). */
	private static void leaveLayout() {
		PCARD pc = PCARD.pc;
		if(!active) return;
		watcher.stop();
		java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(dividerWatch);
		stopPlaying();
		if(tool3D || Scene3DCardEdit.active()){ tool3D = false; Scene3DCardEdit.stop(); } //(Browse: the stack is tried as it is)
		if(toolTile || TileCardEdit.active()){ toolTile = false; TileCardEdit.stop(); }
		IdeTheme.detach(pc.getRootPane()); //the editors go back to their windows light, the classic window is light
		IdeScale.detach(); //and at their own sizes
		saveLayout();
		showPaintPane(false);
		rememberShownTab();
		if(tabs.getSelectedIndex()!=0) tabs.setSelectedIndex(0);
		pc.showMenuBar(null);
		unhostAll();
		clearInspector();
		if(AuthDialog.authDialog!=null){ AuthDialog.authDialog.dispose(); AuthDialog.authDialog = null; }
		//the classic window shows the card at its usual zoom and with the icons the stack has (no provisional ones)
		boolean rebuild = PCARD.ideScalePercent!=0 || !pendingIcons.isEmpty();
		PCARD.ideScalePercent = 0;
		active = false;
		if(rebuild && pc.stack!=null && pc.stack.curCard!=null) OCard.reloadCurrentCard();
		active = true;
		canvasHost.remove(pc.mainPane);
		classicContent.add(pc.mainPane, BorderLayout.CENTER);
		pc.setContentPane(classicContent);
		active = false;
		pc.setMinimumSize(classicMinimum);
		pc.setResizable(classicResizable);
		pc.setBounds(classicBounds);
		pc.validate();
		pc.mainPane.revalidate();
		pc.mainPane.repaint();
		if(messageShown && GMsg.msg!=null && pc.stack!=null && pc.stack.curCard!=null) GMsg.msg.setVisible(true);
		showStackPalettes();
		if(pc.toolbar!=null) pc.toolbar.releaseFromIde();
		GMenu.updateAuthoringMenus();
	}

	/** The stack's palettes (palette command windows) that were shown when the IDE came: they are for browsing, and they
	 *  would float over the IDE's panes. They show again when the IDE is left. */
	private static final ArrayList<java.awt.Window> hiddenPalettes = new ArrayList<java.awt.Window>();

	private static void hideStackPalettes() {
		hiddenPalettes.clear();
		for(java.awt.Window w : java.awt.Window.getWindows()){
			if(w instanceof GPictWindow && w.isVisible() && ((GPictWindow)w).isPaletteWindow()){ hiddenPalettes.add(w); w.setVisible(false); }
		}
	}

	private static void showStackPalettes() {
		for(java.awt.Window w : hiddenPalettes) if(w.isDisplayable() && !w.isVisible()) w.setVisible(true);
		hiddenPalettes.clear();
	}

	private static Rectangle ideBounds() {
		Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		Preferences p = prefs();
		Rectangle stored = p==null ? null : storedBounds(p.get("bounds", null), usableAreas());
		if(stored!=null) return stored;
		int w = Math.min(usable.width, Math.max(1000, PCARD.toPhysical(PCARD.pc.stack.width)+560));
		int h = Math.min(usable.height, Math.max(700, PCARD.toPhysical(PCARD.pc.stack.height)+240));
		return new Rectangle(usable.x+(usable.width-w)/2, usable.y+(usable.height-h)/2, w, h);
	}

	/** The displays' areas for windows (without menu bar and Dock), the main display's first. */
	private static ArrayList<Rectangle> usableAreas() {
		GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
		ArrayList<Rectangle> areas = new ArrayList<Rectangle>();
		areas.add(ge.getMaximumWindowBounds());
		for(java.awt.GraphicsDevice d : ge.getScreenDevices()){
			if(d==ge.getDefaultScreenDevice()) continue;
			java.awt.GraphicsConfiguration gc = d.getDefaultConfiguration();
			Rectangle b = gc.getBounds();
			Insets in = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc);
			areas.add(new Rectangle(b.x+in.left, b.y+in.top, b.width-in.left-in.right, b.height-in.top-in.bottom));
		}
		return areas;
	}

	/** The area that has the most of r, null when r is outside all of them. */
	private static Rectangle areaOf(Rectangle r, java.util.List<Rectangle> areas) {
		Rectangle best = null;
		long most = 0;
		for(Rectangle a : areas){
			Rectangle part = r.intersection(a);
			long size = part.isEmpty() ? 0 : (long)part.width*part.height;
			if(size>most){ most = size; best = a; }
		}
		return best;
	}

	/** The IDE's place as it was left ("x,y,width,height"), on the display it was on; null: none, or that display is gone. */
	static Rectangle storedBounds(String s, java.util.List<Rectangle> areas) {
		if(s==null) return null;
		try{
			String[] v = s.split(",");
			Rectangle r = new Rectangle(Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2]), Integer.parseInt(v[3]));
			if(r.width<400 || r.height<300) return null;
			Rectangle area = areaOf(r, areas);
			return area==null ? null : r.intersection(area);
		}catch(RuntimeException e){ return null; }
	}

	/** Where the IDE's Button tool was in its window (frame coordinates), measured when the IDE was last shown. */
	private static Point toolStripAt;

	private static void measureToolStrip() {
		if(toolButtons.isEmpty() || !toolButtons.get(0).isShowing()) return;
		toolStripAt = SwingUtilities.convertPoint(toolButtons.get(0), 0, 0, PCARD.pc);
		Preferences p = prefs();
		if(p!=null) p.put("toolStrip", toolStripAt.x+","+toolStripAt.y);
	}

	/**
	 * Where the floating tool palette goes when it is shown: its Button tool where the IDE's Button tool would be, so that
	 * choosing an editing tool brings the IDE's strip in at about the same place. Kept off the card window when there is
	 * room above it, and on the screen.
	 */
	static Point toolPaletteTopLeft(int width, int height) {
		PCARD pc = PCARD.pc;
		Point at = toolStripAt;
		if(at==null){
			Preferences p = prefs();
			String s = p!=null ? p.get("toolStrip", null) : null;
			if(s!=null){
				try{ String[] v = s.split(","); at = new Point(Integer.parseInt(v[0]), Integer.parseInt(v[1])); }catch(RuntimeException ignored){}
			}
		}
		if(at==null) at = new Point(330, 32); //about where it comes: the stack's name, the stack list and Browse before it
		Rectangle ide = pc.stack!=null ? ideBounds() : pc.getBounds();
		ArrayList<Rectangle> areas = usableAreas();
		Rectangle usable = areaOf(ide, areas);
		if(usable==null) usable = areas.get(0);
		int x = ide.x+at.x-GToolBar.BUTTON_TOOL_X, y = ide.y+at.y-GToolBar.BUTTONS_Y;
		Rectangle card = pc.getBounds();
		if(card.intersects(new Rectangle(x, y, width, height)) && card.y-height-4>=usable.y) y = card.y-height-4;
		x = Math.max(usable.x, Math.min(x, usable.x+usable.width-width));
		y = Math.max(usable.y, Math.min(y, usable.y+usable.height-height));
		return new Point(x, y);
	}

	private static int leftWidth = 240, rightWidth = 300, paintLeftWidth = 170, paintRightWidth = 250;

	private static void restoreDividers() {
		Preferences p = prefs();
		if(p!=null){
			leftWidth = storedWidth(p, "left", leftWidth); rightWidth = storedWidth(p, "inspector", rightWidth);
			paintLeftWidth = storedWidth(p, "paintLeft", paintLeftWidth); paintRightWidth = storedWidth(p, "paintRight", paintRightWidth);
			if(fit!=p.getBoolean("fit", fit)){ fit = !fit; for(JToggleButton b : fitToggles) b.setSelected(fit); }
			showMessage(messageShown || p.getBoolean("message", false));
		}
		applyDividers();
	}

	/** A pane's stored width. A pane the user folded is stored as -1: a 0 is from before, when a small window's folding was
	 *  stored too and the pane never came back. */
	private static int storedWidth(Preferences p, String key, int usual) {
		int w = p.getInt(key, usual);
		return w==0 ? usual : Math.max(0, w);
	}
	private static void storeWidth(Preferences p, String key, int w) { p.putInt(key, w>0 ? w : -1); }

	private static void applyDividers() {
		if(!sidePanesShown) return;
		boolean paint = paintMode();
		Insets in = PCARD.pc.getInsets();
		int w = PCARD.pc.getWidth()-in.left-in.right-outerSplit.getDividerSize()*2;
		int left = paint ? paintLeftWidth : leftWidth, right = paint ? paintRightWidth : rightWidth;
		// a narrow window: the panes give up what they have over their least widths while that makes room for the card at 100%
		// (it is not made smaller for them); still too narrow for the card, the left one folds. The right one stays, with every
		// setting in it. The widths chosen come back with a wider window.
		int card = PCARD.pc.stack!=null ? PCARD.pc.stack.width : 512;
		int leastRight = right>0 ? leastRight() : 0, leastLeft = Math.min(left, IdeScale.px(150));
		int wantRight = right>0 ? Math.max(leastRight, right) : 0;
		int need = card<=w-leastLeft-leastRight ? Math.min(card+2*CanvasLayout.MARGIN, w-leastLeft-leastRight) : Math.min(card, 480);
		right = Math.max(leastRight, Math.min(wantRight, w-left-need));
		left = Math.max(leastLeft, Math.min(left, w-right-need));
		if(w-left-right < Math.min(card, 480)){
			left = 0;
			right = Math.max(leastRight, Math.min(wantRight, w-Math.min(card+2*CanvasLayout.MARGIN, 480)));
		}
		outerSplit.setDividerLocation(left);
		//the inner split gets its width first: it gives every change of its width to its left part (resize weight 1), so
		//a location set while it still had the whole width (side panes shown again after a script tab) moved the divider
		//left by the left pane's width once laid out, and the inspector came back twice as wide
		if(outerSplit.getWidth()>0) outerSplit.validate();
		innerSplit.setDividerLocation(Math.max(0, w-left-right));
	}

	/** The card's panes (cards and parts on the left, the inspector or the paint colours on the right) are shown only with
	 *  the card tab: a script, an image or the resources get the whole width. */
	private static boolean sidePanesShown = true;
	private static int dividerSize = -1;

	private static void setSidePanes(boolean show) {
		if(show==sidePanesShown) return;
		if(dividerSize<0) dividerSize = outerSplit.getDividerSize();
		if(!show){
			sidePanesShown = false;
			leftSplit.setVisible(false);
			rightPane.setVisible(false);
			outerSplit.setDividerSize(0);
			innerSplit.setDividerSize(0);
		}
		else{
			sidePanesShown = true;
			leftSplit.setVisible(true);
			rightPane.setVisible(true);
			outerSplit.setDividerSize(dividerSize);
			innerSplit.setDividerSize(dividerSize);
			applyDividers();
		}
		root.revalidate();
		root.repaint();
	}

	/**
	 * The user let go of a divider (or of one of its fold buttons): that pane's width is the one to keep. Only here: the
	 * widths a narrow window leaves the panes are not the user's (they were remembered as if they were, so the right pane
	 * stayed away, or cut off, when the window was wide again and in the next session).
	 */
	private static void dividerMoved(JSplitPane split) {
		if(!active || !sidePanesShown) return;
		if(split==outerSplit){
			int left = outerSplit.getDividerLocation();
			if(paintShown) paintLeftWidth = left; else leftWidth = left;
			return;
		}
		int right = innerSplit.getWidth()-innerSplit.getDividerLocation()-innerSplit.getDividerSize(), least = leastRight();
		int keep = right<least/2 ? 0 : Math.max(least, right); //narrower than its contents: the least width, or folded
		if(paintShown) paintRightWidth = keep; else rightWidth = keep;
		if(keep!=right) innerSplit.setDividerLocation(innerSplit.getWidth()-keep-innerSplit.getDividerSize());
	}

	/** Follows the mouse on the two dividers, whichever look (light, dark) made them. */
	private static final java.awt.event.AWTEventListener dividerWatch = e -> {
		if(e.getID()!=MouseEvent.MOUSE_RELEASED || !(e.getSource() instanceof Component)) return;
		for(Component c = (Component)e.getSource(); c!=null; c = c.getParent())
			if(c instanceof javax.swing.plaf.basic.BasicSplitPaneDivider){
				Container split = c.getParent();
				if(split==outerSplit || split==innerSplit) SwingUtilities.invokeLater(() -> dividerMoved((JSplitPane)split)); //once the divider is there
				return;
			}
	};

	/** The least width of the right pane: every setting's row and every paint button is whole in it. */
	private static int leastRight() { return IdeScale.px(LEAST_RIGHT); }
	private static final int LEAST_RIGHT = 240;

	/** Tool > IDE Size changed from {@code old} to {@code now} percent: the side panes grow with the text, the inspector's
	 *  form is built again at the new size. */
	static void sizeChanged(int old, int now) {
		double r = now/(double)old;
		leftWidth = (int)Math.round(leftWidth*r); rightWidth = (int)Math.round(rightWidth*r);
		paintLeftWidth = (int)Math.round(paintLeftWidth*r); paintRightWidth = (int)Math.round(paintRightWidth*r);
		if(!active) return;
		applyDividers();
		root.validate(); //the pane has its new width: the form is made for it
		if(paintShown) clearInspector(); else rebuildInspector();
		root.revalidate();
		root.repaint();
	}

	private static void saveLayout() {
		measureToolStrip();
		Preferences p = prefs();
		if(p==null) return;
		Rectangle b = PCARD.pc.getBounds();
		p.put("bounds", b.x+","+b.y+","+b.width+","+b.height);
		storeWidth(p, "left", leftWidth); storeWidth(p, "inspector", rightWidth);
		storeWidth(p, "paintLeft", paintLeftWidth); storeWidth(p, "paintRight", paintRightWidth);
		p.putBoolean("message", messageShown);
	}

	// ------------------------------------------------------------------ keeping it up to date

	private static void refreshAll() {
		if(resources!=null && resources.stack()!=PCARD.pc.stack) dropResources();
		refreshMode();
		refreshCards(true);
		refreshParts(true);
	}

	/** The tool or the edited layer changed: the strip, the bar above the card and the right pane follow. */
	private static void refreshMode() {
		if(!active) return;
		PCARD pc = PCARD.pc;
		String now = currentToolName();
		for(AbstractButton b : toolButtons){
			boolean on = b.getName().equalsIgnoreCase(now);
			if(b.isSelected()==on) continue;
			//a button group keeps its button chosen until another is: with Browse (playing in the IDE) none is
			ButtonGroup group = !on && b.getModel() instanceof javax.swing.DefaultButtonModel ? ((javax.swing.DefaultButtonModel)b.getModel()).getGroup() : null;
			if(group!=null) group.clearSelection(); else b.setSelected(on);
		}
		refreshSubTools();
		boolean paint = paintMode();
		if(paint!=paintShown){
			showPaintPane(paint);
			if(paint && !paintLeftFolded){ paintLeftFolded = true; } //the first paint view starts with the part tree folded
			applyDividers();
		}
		((CardLayout)canvasBars.getLayout()).show(canvasBars, paint ? "paint" : "card");
		if(paint) refreshPaintBar();
		stackLabel.setText(pc.stack!=null ? pc.stack.getTitleName() : "");
		bgToggle.setSelected(HZ.editBackground);
		paintBgToggle.setSelected(HZ.editBackground);
		updatePending();
		updateCardLabel();
	}

	private static void showPaintPane(boolean paint) {
		PCARD pc = PCARD.pc;
		if(paint==paintShown) return;
		paintShown = paint;
		if(paint){
			paintSwatches.build(); //(the fill and transparency pages read the choices as they are now)
			JComponent layers = GLayerPalette.hostInIde();
			if(layers!=null){ layerHolder.removeAll(); layerHolder.add(layers, BorderLayout.CENTER); }
		}
		else{
			layerHolder.removeAll();
			GLayerPalette.unhostFromIde();
		}
		showRightPane();
	}
	/** Shows one of the paint pane's tabs (IdePaintSwatches.FORE…TRANSPARENCY) when the IDE paints; false when it does not. */
	static boolean showPaintTab(int tab) {
		if(!active || !paintShown || paintSwatches==null) return false;
		paintSwatches.showTab(tab);
		return true;
	}

	private static void refreshPaintBar() {
		PCARD pc = PCARD.pc;
		OStack st = pc.stack;
		if(st==null || st.curCard==null) return;
		boolean bg = HZ.editBackground;
		OCardBase group = bg ? st.curCard.bg : st.curCard;
		String name = group.name==null || group.name.trim().isEmpty() ? "id "+group.id : "“"+group.name.trim()+"”";
		String scope = bg ? International.t("Shared background {0}", name) : International.t("Card {0}", name);
		//the base pictures' names are the Paint menu's ("Card Paint"): translated as there; a layer's own name stays as it is
		String layer = pc.mainImg==null ? (bg ? "Background Paint" : "Card Paint") : PaintLayers.nameOf(pc, pc.activeLayer());
		if(layer.equals("Card Paint") || layer.equals("Background Paint")) layer = pc.intl.getText(layer);
		targetLabel.setText(scope+"  ›  "+layer);
		targetLabel.setToolTipText(bg ? International.t("Every card of this background shares what is painted here") : targetLabel.getText());
		toolOptions.setEnabled(GToolOptions.hasOptions(currentToolName()));
		showZoom();
	}

	private static final String[] ZOOM_CHOICES = {"25%", "50%", "100%", "200%", "300%", "400%", "800%", "1600%", "3200%"};
	private static javax.swing.JComboBox<String> zoomBox;
	private static boolean zoomBoxSetting;

	/** The paint zoom changed (menu, keys, pencil, the zoom): the pop-up shows the percent now in use. */
	public static void zoomChanged() {
		if(active && zoomBox!=null) showZoom();
	}

	private static void showZoom() {
		if(zoomBox==null) return;
		String now = Math.round(PCARD.pc.bit*100)+"%";
		if(now.equals(zoomBox.getSelectedItem())) return;
		zoomBoxSetting = true;
		try{ zoomBox.setSelectedItem(now); } finally { zoomBoxSetting = false; }
	}

	private static void updateCardLabel() {
		OStack st = PCARD.pc.stack;
		if(st==null || st.curCard==null || cardLabel==null) return;
		int index = st.cardIdList.indexOf(st.curCard.id);
		String name = st.curCard.name==null || st.curCard.name.trim().isEmpty() ? "" : "  “"+st.curCard.name.trim()+"”";
		cardLabel.setText(International.t("Card {0} of {1}", index+1, st.cardIdList.size())+name+(HZ.editBackground ? "  ("+PCARD.pc.intl.getText("Background")+")" : ""));
	}

	private static Object shownCards; private static int shownCardId;
	/** The card ids in the list, in its order, and the rows in view as they read */
	private static Object[] shownCardIds = {};
	private static String shownCardRows = "";
	private static final HashMap<Integer,OCard> cardsById = new HashMap<Integer,OCard>();

	private static void refreshCards(boolean force) {
		OStack st = PCARD.pc.stack;
		if(st==null || st.curCard==null) return;
		//(the order too: sort, and a card moved, keep their number)
		Object[] now = st.cardIdList.toArray();
		if(force || shownCards!=st || !java.util.Arrays.equals(now, shownCardIds)){
			shownCards = st; shownCardIds = now;
			force = true; //(the card shown may be in another row)
			cardsById.clear();
			for(OCard c : new ArrayList<OCard>(st.cdCacheList)) if(c.stack==st) cardsById.put(c.id, c);
			adjusting = true;
			try{
				cardModel.clear();
				for(Object id : now) cardModel.addElement((Integer)id);
			}finally{ adjusting = false; }
		}
		if(force || shownCardId!=st.curCard.id){
			shownCardId = st.curCard.id;
			int at = java.util.Arrays.asList(now).indexOf(st.curCard.id);
			adjusting = true;
			try{ if(at>=0){ cardList.setSelectedIndex(at); cardList.ensureIndexIsVisible(at); } }finally{ adjusting = false; }
			updateCardLabel();
		}
		//a card or background renamed: the rows in view read differently
		StringBuilder rows = new StringBuilder();
		int first = cardList.getFirstVisibleIndex(), last = Math.min(cardList.getLastVisibleIndex(), cardModel.size()-1);
		for(int i=Math.max(0, first); first>=0 && i<=last; i++) rows.append(cardText(i, cardModel.get(i))).append('\n');
		if(!shownCardRows.contentEquals(rows)){ shownCardRows = rows.toString(); cardList.repaint(); }
	}

	private static int typedNumber; private static long typedAt;

	/** The card number typed in the list: a digit within a second of the one before goes on with its number (1, 2: card 12)
	 *  as long as there is such a card, else it begins a new one. 0: no card has it. */
	private static int typedCard(int digit, long when, int cards) {
		long number = when-typedAt<1000 ? typedNumber*10L+digit : digit;
		if(number>cards) number = digit;
		typedNumber = number>cards ? 0 : (int)number;
		typedAt = when;
		return typedNumber;
	}

	private static String cardText(int index, Integer id) {
		OCard c = cardsById.get(id);
		String name = c==null || c.name==null ? "" : c.name.trim();
		String bg = c!=null && c.bg!=null && c.bg.name!=null && !c.bg.name.trim().isEmpty() ? "  ["+c.bg.name.trim()+"]" : "";
		return (index+1)+"  "+(name.isEmpty() ? International.t("(no name)") : name)+bg;
	}
	private static String escapeHtml(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

	/** How New Card's key reads in this OS (the card list's hint). */
	static String newCardKey() {
		boolean mac = System.getProperty("os.name").toLowerCase().startsWith("mac os x");
		return mac ? "⌘N" : "Ctrl+N";
	}

	/**
	 * The card list of a stack with one card: below the card, in grey, how to add one (New Card's key or the list's menu).
	 * Beginners looked for a way to add a card by the list and found none (it was only Edit > New Card). Gone at two cards.
	 */
	private static void paintNewCardHint(JList<Integer> list, java.awt.Graphics g) {
		if(list.getModel().getSize()!=1) return;
		Rectangle row = list.getCellBounds(0, 0);
		if(row==null) return;
		java.awt.Graphics2D g2 = (java.awt.Graphics2D)g.create();
		try{
			g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			Font f = list.getFont();
			g2.setFont(f.deriveFont(Math.max(9f, f.getSize2D()-1f)));
			g2.setColor(IdeTheme.adapt(list, new Color(140, 140, 140)));
			java.awt.FontMetrics fm = g2.getFontMetrics();
			int y = row.y+row.height+fm.getHeight()/2+fm.getAscent();
			for(String line : International.t("New card: {0}\nor right-click here", newCardKey()).split("\n")){
				g2.drawString(line, row.x+8, y);
				y += fm.getHeight();
			}
		}finally{ g2.dispose(); }
	}

	private static void showCardMenu(MouseEvent e) {
		OStack st = PCARD.pc.stack;
		if(st==null || st.curCard==null) return;
		int at = cardList.locationToIndex(e.getPoint());
		Rectangle row = at>=0 ? cardList.getCellBounds(at, at) : null;
		Integer id = row!=null && row.contains(e.getPoint()) ? cardModel.get(at) : Integer.valueOf(st.curCard.id);
		if(at>=0 && row!=null && row.contains(e.getPoint()) && at!=cardList.getSelectedIndex()) cardList.setSelectedIndex(at); //goes there
		cardMenu(st, id).show(cardList, e.getX(), e.getY());
	}

	/**
	 * The card list's menu, for the card {@code id} (the current one once the list has gone there): the Edit and Objects
	 * menus' card items, chosen as from the menu bar (doMenu goes to the card first, so the stack sees them), and the card's
	 * script. No item of its own: what it does, the menu bar does too.
	 */
	static javax.swing.JPopupMenu cardMenu(OStack st, int id) {
		javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
		m.setName("ideCardMenu");
		String edit = PCARD.pc.intl.getText("Edit"), objects = PCARD.pc.intl.getText("Objects");
		m.add(menuChoice("New Card", edit, true));
		m.add(menuChoice("Copy Card", edit, true));
		m.add(menuChoice("Paste Card", edit, CardClipboard.hasCard()));
		m.add(menuChoice("Delete Card", edit, st.cardIdList.size()>1));
		m.addSeparator();
		m.add(menuChoice("Card Info…", objects, true));
		javax.swing.JMenuItem script = new javax.swing.JMenuItem(PCARD.pc.intl.getDialogText("Script…"));
		script.setName("Card Script");
		script.setEnabled(StackProtection.effectiveUserLevel()>=5);
		script.addActionListener(ev -> {
			OCard cd = st.GetCardbyId(id);
			if(cd!=null) ScriptEditor.openScriptEditor(PCARD.pc, cd);
		});
		m.add(script);
		return m;
	}

	private static javax.swing.JMenuItem menuChoice(String item, String menu, boolean enabled) {
		String shown = PCARD.pc.intl.getText(item);
		javax.swing.JMenuItem mi = new javax.swing.JMenuItem(shown);
		mi.setName(item);
		mi.setEnabled(enabled);
		mi.addActionListener(ev -> GMenuBrowse.chosenByUser(shown, menu));
		return mi;
	}

	private static long shownParts = Long.MIN_VALUE;

	/** A cheap fingerprint of the parts shown: the tree is made again only when it changes. */
	private static long partsSignature() {
		OStack st = PCARD.pc.stack;
		if(st==null || st.curCard==null) return 0;
		long h = System.identityHashCode(st)*31L+st.curCard.id;
		for(OCardBase layer : new OCardBase[]{st.curCard, st.curCard.bg}){
			if(layer==null) continue;
			h = h*31+layer.id;
			for(OObject o : layer.stacking()){
				h = h*31+o.id;
				h = h*31+(o.name==null ? 0 : o.name.hashCode());
				h = h*31+(o.isShown() ? 1 : 2);
				h = h*31+o.panelId;
			}
			Scene3DPart w = Scene3DWorld.of(layer, false);
			if(w!=null) for(ONode3D n : w.nodes){
				h = h*31+n.id;
				h = h*31+(n.name==null ? 0 : n.name.hashCode());
				h = h*31+(n.getVisible() ? 1 : 2);
				h = h*31+n.parentId;
			}
		}
		return h;
	}

	private static void refreshParts(boolean force) {
		OStack st = PCARD.pc.stack;
		if(st==null || st.curCard==null) return;
		long sig = partsSignature();
		if(force || sig!=shownParts){
			shownParts = sig;
			DefaultMutableTreeNode top = new DefaultMutableTreeNode();
			for(OCardBase layer : new OCardBase[]{st.curCard, st.curCard.bg}){
				if(layer==null) continue;
				DefaultMutableTreeNode node = new DefaultMutableTreeNode(layer);
				ArrayList<OObject> order = layer.stacking();
				for(int i=order.size()-1; i>=0; i--) node.add(new DefaultMutableTreeNode(order.get(i)));
				add3DRows(node, layer);
				top.add(node);
			}
			adjusting = true;
			try{
				partModel.setRoot(top);
				for(int i=0; i<partTree.getRowCount(); i++) partTree.expandRow(i);
			}finally{ adjusting = false; }
		}
		selectInTree(inspectorTarget());
	}

	private static void selectInTree(OObject o) {
		Object now = selectedTreeObject();
		if(now==o) return;
		DefaultMutableTreeNode top = (DefaultMutableTreeNode)partModel.getRoot();
		java.util.Enumeration<javax.swing.tree.TreeNode> e = top.depthFirstEnumeration();
		adjusting = true;
		try{
			partTree.clearSelection();
			while(e.hasMoreElements()){
				DefaultMutableTreeNode n = (DefaultMutableTreeNode)e.nextElement();
				if(n.getUserObject()==o && o!=null){
					TreePath path = new TreePath(n.getPath());
					partTree.setSelectionPath(path);
					partTree.scrollPathToVisible(path);
					break;
				}
			}
		}finally{ adjusting = false; }
	}

	private static Object selectedTreeObject() {
		TreePath p = partTree.getSelectionPath();
		return p==null ? null : ((DefaultMutableTreeNode)p.getLastPathComponent()).getUserObject();
	}

	/** A row of the part tree chosen: the part is selected with its tool (a hidden or covered part too), the card or the
	 *  background shows in the inspector. */
	/** A part chosen from a list (the Info windows' Button List…): selected as from the part tree when the IDE shows; false without it. */
	static boolean pickPart(OObject o) {
		if(!active || o==null) return false;
		pickFromTree(o);
		return true;
	}

	private static void pickFromTree(OObject o) {
		PCARD pc = PCARD.pc;
		OStack st = pc.stack;
		if(st==null || st.curCard==null) return;
		if(o instanceof ONode3D || o instanceof OShape && Scene3DWorld.is((OShape)o)){ pick3D(o); return; }
		boolean part = o instanceof OButton || o instanceof OField || o instanceof OShape;
		if(part){
			if(o.parent==st.curCard.bg && !HZ.editBackground && !(o instanceof OShape)) { /* background parts can be selected from the card as the tools allow */ }
			String kind = PartToolSwitch.toolKind();
			if(kind==null || !kind.equals(o.objectType)) chooseTool(PartToolSwitch.toolName(o), null);
			if(o instanceof OShape) ShapeTool.select((OShape)o); else PartToolSwitch.select(o);
			pc.mainPane.repaint();
		}
		lastInspected = o;
		if(!paintShown) inspect(o);
	}

	private static OObject lastInspected;

	/** What the inspector shows: the part selected on the card, else the card (or the background being edited). */
	private static OObject inspectorTarget() {
		PCARD pc = PCARD.pc;
		OStack st = pc.stack;
		if(st==null || st.curCard==null) return null;
		if(tool3D && Scene3DCardEdit.active()){
			ONode3D n = Scene3DCardEdit.chosen();
			if(n!=null) return n;
			Scene3DPart w = Scene3DCardEdit.world();
			if(w!=null) return w.shape;
		}
		OObject sel = null;
		if(AuthTool.tool instanceof ButtonTool) sel = ButtonGUI.gui.tgtOBtn;
		else if(AuthTool.tool instanceof FieldTool) sel = FieldGUI.gui.tgtOFld;
		else if(AuthTool.tool instanceof ShapeTool) sel = ShapeEditor.selected;
		if(sel!=null && (sel.parent==st.curCard || sel.parent==st.curCard.bg)) return sel;
		return HZ.editBackground ? st.curCard.bg : st.curCard;
	}

	private static void tick() {
		if(!active) return;
		PCARD pc = PCARD.pc;
		if(pc.stack==null || pc.stack.curCard==null) return;
		stackChanged();
		reselectPart();
		refreshStacks();
		refreshCards(false);
		refreshParts(false);
		refreshMode();
		if(paintShown && paintSwatches!=null) paintSwatches.refreshIfChanged();
		java.awt.Dimension want = new CanvasLayout().cardSize();
		if(!pc.mainPane.getSize().equals(want) || pc.mainPane.getParent()!=canvasHost){
			if(pc.mainPane.getParent()!=canvasHost) canvasHost.add(pc.mainPane);
			canvasHost.revalidate();
		}
		//the 3D tool on another card, or the background edited: the editing starts again there
		if(tool3D && !GUI.mouseDown && AuthTool.tool==null && pc.tool==null && TTalk.idle){
			boolean on = Scene3DCardEdit.active();
			if(!on || Scene3DCardEdit.world()!=Scene3DWorld.of(Scene3DCardEdit.owner(), false)) Scene3DCardEdit.start(chosenAgain());
		}
		//the tile tool on another card, or the background edited, or the card built again (an undo): the editing starts again there
		if(toolTile && !GUI.mouseDown && AuthTool.tool==null && pc.tool==null && TTalk.idle){
			TileEditView v = TileCardEdit.view();
			if(!TileCardEdit.active() || v.card!=pc.stack.curCard || TileCardEdit.startedFor!=TileCardEdit.owner()) TileCardEdit.start();
			TilePane.refresh(false);
		}
		if(!paintShown && !toolTile && !GUI.mouseDown){
			OObject o = inspectorTarget();
			if(o!=null && o!=lastInspected && StackProtection.effectiveUserLevel()>=4){
				lastInspected = o;
				inspect(o);
			}
		}
	}

	// ------------------------------------------------------------------ the inspector (the info windows' settings)

	/** The info window builds its settings into the inspector instead of its own window while the IDE edits parts. */
	/** The card tab is in front (not a hosted editor's tab): the card's own keys are the card window's. */
	static boolean cardTabShown() { return active && tabs!=null && cardTab!=null && tabs.getSelectedComponent()==cardTab; }
	/** The part tree or the card tab (not a text component in it) has the focus: Delete there is for the part the button,
	 *  field or shape tool has chosen (GUI.idePartKey). The inspector, the card list and the message line keep their keys. */
	static boolean partKeysFrom(Component c) {
		if(!cardTabShown() || c==null) return false;
		if(c==partTree) return true;
		return SwingUtilities.isDescendingFrom(c, cardTab) && !(c instanceof javax.swing.text.JTextComponent);
	}
	static boolean hostsInspector() { return active && !paintShown; }
	static boolean inspectorShows() { return active && inspectorHolder!=null && inspectorHolder.getComponentCount()>0; }

	/** The width the inspector's form is built at: the right pane's, less a scroll bar (room is kept for it, so that a form
	 *  growing past the pane's height does not change its width) and the form's edges. A fixed width was cut off in a
	 *  narrower pane and stood between empty margins in a wider one. */
	static int inspectorWidth() {
		int pane = rightPane!=null && rightPane.getWidth()>0 ? rightPane.getWidth() : rightWidth;
		if(scrollBarWidth==0) scrollBarWidth = new javax.swing.JScrollBar().getPreferredSize().width;
		return Math.max(leastRight(), pane)-scrollBarWidth-10;
	}
	private static int scrollBarWidth;
	/** The width the form shown was built at, and what builds it again. */
	private static int inspectorBuiltFor;
	private static Runnable inspectorAgain;
	private static Timer inspectorTimer;

	/** The inspector's form made again for the pane's width or the text's size now, scrolled to where it was. */
	private static void rebuildInspector() {
		if(!active || paintShown || !inspectorShows() || inspectorAgain==null) return;
		javax.swing.JViewport view = (javax.swing.JViewport)inspectorHolder.getParent();
		Point at = view.getViewPosition();
		inspectorAgain.run();
		view.validate();
		view.setViewPosition(new Point(0, Math.max(0, Math.min(at.y, view.getViewSize().height-view.getExtentSize().height))));
	}

	static void showInspector(JComponent body) {
		//the form was built with the fonts at the IDE's size (AuthDialog.openAuthDialog): kept as they are, put back at 100%
		if(IdeScale.isBuilding()) IdeScale.adopt(body); else IdeScale.apply(body);
		narrow(body);
		inspectorBuiltFor = inspectorWidth();
		inspectorAgain = AuthDialog::refreshIfShowing; //(inspect puts the 3D space's own after this)
		inspectorHolder.removeAll();
		JPanel wrap = new JPanel(new BorderLayout());
		wrap.add(body, BorderLayout.NORTH);
		inspectorHolder.add(wrap, BorderLayout.CENTER);
		inspectorHolder.revalidate();
		inspectorHolder.repaint();
	}

	/** The info window's rows of check boxes two to a row become one to a row, and the form's height follows. */
	private static void narrow(JComponent body) {
		int total = 0;
		java.awt.FlowLayout flow = body.getLayout() instanceof java.awt.FlowLayout ? (java.awt.FlowLayout)body.getLayout() : null;
		int vgap = flow!=null ? flow.getVgap() : 5;
		for(Component c : body.getComponents()){
			if(c instanceof JPanel && ((JPanel)c).getLayout() instanceof java.awt.GridLayout){
				JPanel p = (JPanel)c;
				java.awt.GridLayout g = (java.awt.GridLayout)p.getLayout();
				boolean checks = p.getComponentCount()>0;
				for(Component k : p.getComponents()) if(!(k instanceof javax.swing.JCheckBox) && !(k instanceof JLabel && ((JLabel)k).getText().isEmpty())) checks = false;
				if(checks && g.getColumns()==2){
					g.setColumns(1);
					g.setRows(0);
					int h = 0, shown = 0;
					for(Component k : p.getComponents()) if(!(k instanceof JLabel)){ h += k.getPreferredSize().height+g.getVgap(); shown++; }
					for(Component k : p.getComponents()) if(k instanceof JLabel) p.remove(k); //the filler of an odd count
					p.setPreferredSize(new Dimension(inspectorWidth(), Math.max(h, 1)));
				}
			}
			total += c.getPreferredSize().height+vgap;
		}
		body.setPreferredSize(new Dimension(inspectorWidth()+2*(flow!=null ? flow.getHgap() : 5), total+vgap));
	}

	static void clearInspector() {
		if(inspectorHolder==null) return;
		inspectorHolder.removeAll();
		inspectorHolder.revalidate();
		inspectorHolder.repaint();
		lastInspected = null;
	}

	// ------------------------------------------------------------------ the message box below

	private static void showMessage(boolean on) { showMessage(on, true); }

	private static void showMessage(boolean on, boolean focus) {
		messageShown = on;
		messagePanel.setVisible(on);
		messagePanel.getParent().revalidate();
		if(on && focus) SwingUtilities.invokeLater(() -> messageField.requestFocusInWindow());
	}

	/** GMsg is about to be shown (put into msg, show msg, the user's Message): while the IDE is shown its message line
	 *  opens instead of the floating window (true: taken). {@code focus}: the user asked, typing goes there. */
	static boolean showMessageLine(boolean focus) {
		if(!active || messagePanel==null) return false;
		Runnable r = () -> { if(active && !messageShown) showMessage(true, focus); };
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
		return true;
	}

	/** Go > Find… while the IDE is shown: {@code text} in the message line with the insertion point at {@code caret}. */
	static boolean showFindLine(String text, int caret) {
		if(!active || messagePanel==null) return false;
		Runnable r = () -> {
			if(!active) return;
			showMessage(true, false);
			messageField.setText(text);
			messageField.requestFocusInWindow();
			messageField.setCaretPosition(Math.max(0, Math.min(caret, text.length())));
		};
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
		return true;
	}

	private static void runMessage() {
		String line = messageField.getText();
		if(line.trim().isEmpty()) return;
		if(GMsg.msg!=null) GMsg.msg.setText(line);
		try{ TTalk.messageBoxLine(line, null); }catch(xTalkException e){ messageOut.setText(e.getMessage()); }
		messageField.selectAll();
	}

	private static void mirrorMessage() {
		if(!active || messageOut==null || GMsg.msg==null) return;
		SwingUtilities.invokeLater(() -> {
			String s = GMsg.msg.getText();
			if(s.equals(messageField.getText())) return;
			messageOut.setText(s.isEmpty() ? " " : "→ "+s.replace('\r', ' ').replace('\n', ' '));
			messageOut.setToolTipText(s);
		});
	}

	// ------------------------------------------------------------------ editors hosted as tabs

	/** A window of HyperZebra's own (the script editor, the resource editor's windows) shown as a tab of the IDE: its
	 *  content and menu bar are lent to the tab and come back to the window when the IDE is left. */
	private static final class Hosted {
		final java.awt.Window frame;
		Container content;
		JMenuBar bar;
		JComponent tab;
		java.beans.PropertyChangeListener titleListener;
		/** A window with tabs of its own (the script editor: one per object): each of them is a tab of the IDE, and the
		 *  window's content moves to the one chosen. Its own tab strip is hidden meanwhile. */
		JTabbedPane inner;
		final ArrayList<JPanel> proxies = new ArrayList<JPanel>();
		javax.swing.event.ChangeListener innerChange;
		java.awt.event.ContainerListener innerContainer;
		java.beans.PropertyChangeListener innerTitles;
		/** The window was asked to show while its tab for the object is not made yet: the tab is chosen when it comes. */
		boolean bringForward;
		Hosted(java.awt.Window frame){ this.frame = frame; }
		boolean owns(Component c){ return c!=null && (c==tab || proxies.contains(c)); }
	}
	private static final ArrayList<Hosted> hosted = new ArrayList<Hosted>();
	/** Hosted windows the IDE gave back when it was left: they become tabs again with Return to Editing. */
	private static final ArrayList<Hosted> remembered = new ArrayList<Hosted>();

	private static Hosted find(java.awt.Window f) {
		for(Hosted h : hosted) if(h.frame==f) return h;
		return null;
	}

	static boolean isHosted(java.awt.Window f) { return find(f)!=null; }

	/** The tab (or the strip) that holds the window's content, null when the IDE does not hold it: what its small windows go over */
	static JComponent hostedTab(java.awt.Window f) {
		Hosted h = f==null ? null : find(f);
		return h==null ? null : h.tab;
	}

	/** A window that was a tab when the IDE was left for browsing (it becomes a tab again with Return to Editing). */
	static boolean isRemembered(java.awt.Window f) {
		for(Hosted r : remembered) if(r.frame==f) return true;
		return false;
	}

	/**
	 * A hostable window is being shown (its setVisible(true) or toFront): while the IDE is up it becomes (or stays) a tab and
	 * that tab is chosen; true when it was taken. Outside the IDE the window shows as before.
	 */
	static boolean showHosted(java.awt.Window f) {
		if(!active || f==null || GraphicsEnvironment.isHeadless()) return false;
		if(!SwingUtilities.isEventDispatchThread()){
			SwingUtilities.invokeLater(() -> { if(!showHosted(f)) f.setVisible(true); });
			return true;
		}
		Hosted h = find(f);
		if(h==null) h = host(f);
		if(h==null) return false;
		selectHosted(h);
		((IdeHostable)f).hostedShown();
		return true;
	}

	private static void selectHosted(Hosted h) {
		if(docked==h) return; //in the strip: already in view
		if(h.inner!=null){
			//the editor's tab for the object may be new: the IDE's tabs follow it first (else the card tab stays in front)
			h.bringForward = true;
			syncProxies(h);
			int i = h.inner.getSelectedIndex();
			if(i>=0 && i<h.proxies.size()){ tabs.setSelectedComponent(h.proxies.get(i)); h.bringForward = false; }
			return;
		}
		tabs.setSelectedComponent(h.tab);
	}

	private static Hosted host(java.awt.Window f) {
		if(!(f instanceof javax.swing.RootPaneContainer) || ((javax.swing.RootPaneContainer)f).getContentPane()==null) return null;
		javax.swing.RootPaneContainer rpc = (javax.swing.RootPaneContainer)f;
		Hosted h = new Hosted(f);
		h.content = rpc.getContentPane();
		rpc.setContentPane(new JPanel());
		h.bar = rpc.getRootPane().getJMenuBar(); //the window keeps it as its bar (code looks its items up there); the IDE only shows it
		JPanel tab = new JPanel(new BorderLayout());
		tab.add(h.content, BorderLayout.CENTER);
		//the window's own keys (Return opens, Delete clears… on its root pane) work in the tab
		javax.swing.JRootPane rp = rpc.getRootPane();
		for(int cond : new int[]{JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, JComponent.WHEN_IN_FOCUSED_WINDOW}){
			javax.swing.InputMap im = rp.getInputMap(cond);
			javax.swing.KeyStroke[] keys = im==null ? null : im.allKeys();
			if(keys!=null) for(javax.swing.KeyStroke k : keys) tab.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(k, im.get(k));
		}
		tab.getActionMap().setParent(rp.getActionMap());
		//a window that lays its content out from its own size (the icon editor) gets the tab's size
		tab.addComponentListener(new java.awt.event.ComponentAdapter(){
			@Override public void componentResized(java.awt.event.ComponentEvent e){
				if(tab.isShowing() && tab.getWidth()>0 && tab.getHeight()>0 && f instanceof PCARDFrame) f.setSize(tab.getWidth(), tab.getHeight());
			}
		});
		h.tab = tab;
		hosted.add(h);
		remembered.remove(h);
		forgetRemembered(f);
		hideFrame(f);
		JTabbedPane inner = ((IdeHostable)f).innerTabs();
		if(inner!=null){
			h.inner = inner;
			inner.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI(){
				@Override protected int calculateTabAreaHeight(int placement, int runCount, int maxTabHeight){ return 0; }
				@Override protected void paintTabArea(java.awt.Graphics g, int placement, int selected){}
				@Override protected Insets getContentBorderInsets(int placement){ return new Insets(0, 0, 0, 0); }
			});
			h.innerChange = e -> SwingUtilities.invokeLater(() -> syncProxies(h));
			h.innerContainer = new java.awt.event.ContainerAdapter(){
				@Override public void componentAdded(java.awt.event.ContainerEvent e){ SwingUtilities.invokeLater(() -> syncProxies(h)); }
				@Override public void componentRemoved(java.awt.event.ContainerEvent e){ SwingUtilities.invokeLater(() -> syncProxies(h)); }
			};
			h.innerTitles = e -> SwingUtilities.invokeLater(() -> syncProxies(h));
			inner.addChangeListener(h.innerChange);
			inner.addContainerListener(h.innerContainer);
			inner.addPropertyChangeListener("indexForTitle", h.innerTitles);
			syncProxies(h);
		}
		else if(((IdeHostable)f).dockable() && prefersDock(f)){
			dockIt(h);
		}
		else{
			tabs.addTab(tabTitle(f), tab);
			int at = tabs.indexOfComponent(tab);
			tabs.setTabComponentAt(at, closableTab(h));
			h.titleListener = e -> { int i = tabs.indexOfComponent(h.tab); if(i>=0){ tabs.setTitleAt(i, tabTitle(f)); tabs.setTabComponentAt(i, closableTab(h)); } };
			f.addPropertyChangeListener("title", h.titleListener);
		}
		tabs.revalidate();
		return h;
	}

	private static boolean syncing;

	/** One IDE tab per tab of the window (same titles, same order), the window's content in the one its own selection is. */
	private static void syncProxies(Hosted h) {
		if(syncing || h.inner==null || !hosted.contains(h)) return;
		syncing = true;
		try{
			int n = h.inner.getTabCount();
			int anchor = -1;
			if(!h.proxies.isEmpty()) anchor = tabs.indexOfComponent(h.proxies.get(0));
			while(h.proxies.size()>n){
				JPanel gone = h.proxies.remove(h.proxies.size()-1);
				int i = tabs.indexOfComponent(gone);
				if(i>=0) tabs.removeTabAt(i);
			}
			while(h.proxies.size()<n){
				JPanel proxy = new JPanel(new BorderLayout());
				int at = anchor<0 ? tabs.getTabCount() : anchor+h.proxies.size();
				h.proxies.add(proxy);
				tabs.insertTab("", null, proxy, null, Math.min(at, tabs.getTabCount()));
			}
			for(int i=0; i<n; i++){
				Component header = h.inner.getTabComponentAt(i);
				if(header!=null && header.isVisible()) header.setVisible(false); //its own tab strip is hidden: so are the headers
				JPanel proxy = h.proxies.get(i);
				int at = tabs.indexOfComponent(proxy);
				String title = h.inner.getTitleAt(i);
				if(!title.equals(tabs.getTitleAt(at)) || tabs.getTabComponentAt(at)==null){
					tabs.setTitleAt(at, title);
					tabs.setTabComponentAt(at, proxyTab(h, proxy, title));
				}
			}
			int sel = h.inner.getSelectedIndex();
			if(sel>=0 && sel<n){
				JPanel proxy = h.proxies.get(sel);
				if(h.tab.getParent()!=proxy){ proxy.add(h.tab, BorderLayout.CENTER); proxy.revalidate(); proxy.repaint(); }
				Component now = tabs.getSelectedComponent();
				if((h.owns(now) || h.bringForward) && now!=proxy) tabs.setSelectedComponent(proxy);
				h.bringForward = false;
			}
		}finally{ syncing = false; }
	}

	private static JComponent proxyTab(Hosted h, JPanel proxy, String title) {
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		p.setOpaque(false);
		p.add(new JLabel(title.length()>40 ? title.substring(0, 39)+"…" : title, new IdeTabIcon(true), JLabel.LEFT));
		JButton close = new JButton("×");
		close.setMargin(new Insets(0, 3, 0, 3));
		close.setBorderPainted(false);
		close.setContentAreaFilled(false);
		close.setFocusable(false);
		close.setToolTipText(PCARD.pc.intl.getText("Close"));
		close.addActionListener(e -> {
			int i = h.proxies.indexOf(proxy);
			if(i>=0 && i<h.inner.getTabCount()) ((IdeHostable)h.frame).closeInnerTab(h.inner.getComponentAt(i));
		});
		p.add(close);
		p.addMouseListener(new MouseAdapter(){
			@Override public void mousePressed(MouseEvent e){ int i = tabs.indexOfComponent(proxy); if(i>=0) tabs.setSelectedIndex(i); }
		});
		return p;
	}

	/**
	 * Back to Card (the script editor's Navigate menu, ⌘Return): the card tab in front. False outside the IDE
	 * (the editor is a window of its own: the caller brings the card window forward).
	 */
	static boolean showCard() {
		if(!active || tabs==null || cardTab==null) return false;
		tabs.setSelectedComponent(cardTab);
		PCARD.pc.mainPane.requestFocusInWindow();
		return true;
	}

	/** How Back to Card's key reads in this OS (for the card tab's tooltip). */
	static String backToCardKey() {
		boolean mac = System.getProperty("os.name").toLowerCase().startsWith("mac os x");
		return mac ? "⌘↩" : "Ctrl+Enter";
	}

	private static void forgetRemembered(java.awt.Window f) {
		remembered.removeIf(r -> r.frame==f);
	}

	private static void hideFrame(java.awt.Window f) {
		if(f instanceof IdeHostable) ((IdeHostable)f).superSetVisible(false);
		else f.setVisible(false);
	}

	private static String tabTitle(java.awt.Window f) {
		String own = f instanceof IdeHostable ? ((IdeHostable)f).tabTitle() : null;
		String t = own!=null ? own : f instanceof java.awt.Frame ? ((java.awt.Frame)f).getTitle() : f instanceof java.awt.Dialog ? ((java.awt.Dialog)f).getTitle() : null;
		String title = t==null ? "" : t;
		return title.length()>40 ? title.substring(0, 39)+"…" : title;
	}

	private static JComponent closableTab(Hosted h) {
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		p.setOpaque(false);
		p.add(new JLabel(tabTitle(h.frame)));
		JButton close = new JButton("×");
		close.setMargin(new Insets(0, 3, 0, 3));
		close.setBorderPainted(false);
		close.setContentAreaFilled(false);
		close.setFocusable(false);
		close.setToolTipText(PCARD.pc.intl.getText("Close"));
		close.addActionListener(e -> closeTab(h));
		if(((IdeHostable)h.frame).dockable()){
			JButton down = new JButton("⤓");
			down.setName("ideDockIt");
			down.setMargin(new Insets(0, 3, 0, 3));
			down.setBorderPainted(false);
			down.setContentAreaFilled(false);
			down.setFocusable(false);
			down.setToolTipText(International.t("Put it in the strip below the card"));
			down.addActionListener(e -> { preferDocked.put(h.frame.getClass(), true); dockIt(h); });
			p.add(down);
		}
		p.add(close);
		p.addMouseListener(new MouseAdapter(){
			@Override public void mousePressed(MouseEvent e){ int i = tabs.indexOfComponent(h.tab); if(i>=0) tabs.setSelectedIndex(i); }
		});
		return p;
	}

	/** The window goes from its tab into the strip below the tabs (short; the card tab stays in view above it). */
	private static void dockIt(Hosted h) {
		if(docked!=null && docked!=h) undockIt(docked, false); //(a tab behind the card's: the card stays in view)
		int i = tabs.indexOfComponent(h.tab);
		if(i>=0){ if(tabs.getSelectedIndex()==i) tabs.setSelectedIndex(0); tabs.removeTabAt(i); }
		if(h.titleListener!=null){ h.frame.removePropertyChangeListener("title", h.titleListener); h.titleListener = null; }
		docked = h;
		dock.removeAll();
		JPanel head = new JPanel(new BorderLayout());
		head.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, new Color(0xC8C8C8)),
			BorderFactory.createEmptyBorder(1, 8, 1, 4)));
		head.add(new JLabel(tabTitle(h.frame)), BorderLayout.WEST);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
		JButton up = new JButton("⤒");
		up.setName("ideUndock");
		up.setMargin(new Insets(0, 4, 0, 4));
		up.setFocusable(false);
		up.setToolTipText(International.t("Make it a tab with the whole width and height"));
		up.addActionListener(e -> { preferDocked.put(h.frame.getClass(), false); undockIt(h, true); });
		JButton close = new JButton("×");
		close.setMargin(new Insets(0, 4, 0, 4));
		close.setFocusable(false);
		close.setToolTipText(PCARD.pc.intl.getText("Close"));
		close.addActionListener(e -> closeTab(h));
		buttons.add(up);
		buttons.add(close);
		head.add(buttons, BorderLayout.EAST);
		dock.add(head, BorderLayout.NORTH);
		dock.add(h.tab, BorderLayout.CENTER);
		dock.setVisible(true);
		centerSplit.setDividerLocation(Math.max(120, centerSplit.getHeight()-IdeScale.px(((IdeHostable)h.frame).dockHeight())));
		dock.revalidate();
		dock.repaint();
	}

	/** Out of the strip, back into a tab of its own (chosen). */
	private static void undockIt(Hosted h, boolean front) {
		if(docked!=h) return;
		docked = null;
		dock.remove(h.tab);
		dock.removeAll();
		dock.setVisible(false);
		tabs.addTab(tabTitle(h.frame), h.tab);
		int at = tabs.indexOfComponent(h.tab);
		tabs.setTabComponentAt(at, closableTab(h));
		h.titleListener = e -> { int i = tabs.indexOfComponent(h.tab); if(i>=0){ tabs.setTitleAt(i, tabTitle(h.frame)); tabs.setTabComponentAt(i, closableTab(h)); } };
		h.frame.addPropertyChangeListener("title", h.titleListener);
		if(front) tabs.setSelectedComponent(h.tab);
		centerSplit.revalidate();
	}

	/** The tab's close box: the window's own close (its Save / Don't Save / Cancel). */
	private static void closeTab(Hosted h) {
		h.frame.dispatchEvent(new WindowEvent(h.frame, WindowEvent.WINDOW_CLOSING));
	}

	/** The window is closed or disposed: its tab goes, and the content goes back to it. */
	static void unhost(java.awt.Window f) {
		Hosted h = find(f);
		forgetRemembered(f);
		if(h==null) return;
		giveBack(h);
		hosted.remove(h);
	}

	private static void giveBack(Hosted h) {
		IdeTheme.givenBack(h.frame, h.content); //its window shows it light again, or dark when it follows the appearance too
		IdeScale.release(h.content);
		if(docked==h){ docked = null; dock.removeAll(); dock.setVisible(false); centerSplit.revalidate(); }
		if(h.owns(tabs.getSelectedComponent())) tabs.setSelectedIndex(0);
		int i = tabs.indexOfComponent(h.tab);
		if(i>=0) tabs.removeTabAt(i);
		for(JPanel proxy : h.proxies){ int at = tabs.indexOfComponent(proxy); if(at>=0) tabs.removeTabAt(at); }
		h.proxies.clear();
		if(h.inner!=null){
			h.inner.removeChangeListener(h.innerChange);
			h.inner.removeContainerListener(h.innerContainer);
			h.inner.removePropertyChangeListener("indexForTitle", h.innerTitles);
			for(int k=0; k<h.inner.getTabCount(); k++){ Component header = h.inner.getTabComponentAt(k); if(header!=null) header.setVisible(true); }
			h.inner.updateUI(); //its own tab strip again
			h.inner = null;
		}
		if(h.tab.getParent()!=null) h.tab.getParent().remove(h.tab);
		h.tab.remove(h.content);
		if(h.titleListener!=null) h.frame.removePropertyChangeListener("title", h.titleListener);
		if(PCARD.pc!=null && PCARD.pc.lentMenuBar()==h.bar) PCARD.pc.showMenuBar(null);
		javax.swing.RootPaneContainer rpc = (javax.swing.RootPaneContainer)h.frame;
		rpc.setContentPane(h.content);
		if(h.bar!=null) rpc.getRootPane().setJMenuBar(h.bar);
	}

	private static void unhostAll() {
		for(Hosted h : new ArrayList<Hosted>(hosted)){
			giveBack(h);
			remembered.add(h);
		}
		hosted.clear();
	}

	/** Entering: the stack's script editor and resource windows that are open (or were tabs when the IDE was left) become tabs. */
	private static void hostOpenEditors() {
		OStack st = PCARD.pc.stack;
		ArrayList<java.awt.Window> frames = new ArrayList<java.awt.Window>();
		for(Hosted r : remembered) frames.add(r.frame); //a closed or disposed one left the list (unhost)
		for(java.awt.Window f : java.awt.Window.getWindows()) if(f instanceof IdeHostable && f.isVisible() && !frames.contains(f) && ((IdeHostable)f).belongsTo(st)) frames.add(f);
		//another stack's (left for a window of its own) stay remembered: they are its tabs again when it comes back
		remembered.removeIf(r -> ((IdeHostable)r.frame).belongsTo(st));
		for(java.awt.Window f : frames) if(((IdeHostable)f).belongsTo(st)) host(f);
		if(tabs.getSelectedIndex()!=0) tabs.setSelectedIndex(0);
		//Return to Editing: the tab that was in front when the IDE was left (a script, an image, the resources) is again
		java.awt.Window front = shownTabFrame; boolean res = shownTabResources;
		shownTabFrame = null; shownTabResources = false;
		if(!returning) return; //a tool chosen (the strip, the palette, the Tool menu, Cmd-Tab): the card tab
		Hosted h = front==null ? null : find(front);
		if(h!=null) selectHosted(h);
		else if(res && resources!=null && tabs.indexOfComponent(resources)>=0) tabs.setSelectedComponent(resources);
	}

	/** The window whose tab was in front when the IDE was left (null: the card tab), or the resources were. */
	private static java.awt.Window shownTabFrame;
	private static boolean shownTabResources;

	private static void rememberShownTab() {
		Component c = tabs.getSelectedComponent();
		shownTabFrame = null;
		shownTabResources = c!=null && c==resources;
		for(Hosted h : hosted) if(h.owns(c) && h!=docked) shownTabFrame = h.frame;
	}

	private static void tabSelected() {
		if(!active) return;
		Component c = tabs.getSelectedComponent();
		setSidePanes(c==cardTab);
		if(c!=null && c==resources) resources.refresh();
		Hosted shown = null;
		for(Hosted h : hosted) if(h.owns(c)) shown = h;
		if(shown!=null && shown.inner!=null && !syncing){
			//an object's tab of the script editor: the editor shows that object
			int i = shown.proxies.indexOf(c);
			if(i>=0 && i<shown.inner.getTabCount() && shown.inner.getSelectedIndex()!=i) shown.inner.setSelectedIndex(i);
			if(i>=0 && shown.tab.getParent()!=c){ ((JPanel)c).add(shown.tab, BorderLayout.CENTER); ((JPanel)c).revalidate(); }
		}
		PCARD.pc.showMenuBar(shown!=null ? shown.bar : null);
		//an editor with its own tool palette: the strip's tools would be a second set (showing the card's tool, not its own)
		toolStrip.setVisible(shown==null || !((IdeHostable)shown.frame).ownTools());
		//the paint target is the tab's: an icon editor's picture, or the card (never by a window's activation)
		if(shown!=null) ((IdeHostable)shown.frame).hostedShown();
		else PaintTool.owner = PCARD.pc;
	}

	/** The room an editor made while the IDE is shown gets (its tab's size), or null outside the IDE. */
	static Dimension tabRoom() {
		if(!active || tabs==null || !tabs.isShowing()) return null;
		Rectangle r = tabs.getBounds();
		Insets in = tabs.getInsets();
		return new Dimension(r.width-in.left-in.right, r.height-in.top-in.bottom-30); //less a tab strip (it comes with the tab)
	}

	/** The hosted image editor whose tab is chosen, or null. */
	private static Hosted shownImage() {
		if(!active || tabs==null) return null;
		Component c = tabs.getSelectedComponent();
		for(Hosted h : hosted) if(h.owns(c) && h.frame instanceof PCARDFrame) return h;
		return null;
	}

	private static TBButton findToolButton(Container c, String english) {
		for(Component k : c.getComponents()){
			if(k instanceof TBButton && english.equalsIgnoreCase(k.getName())) return (TBButton)k;
			if(k instanceof Container){ TBButton b = findToolButton((Container)k, english); if(b!=null) return b; }
		}
		return null;
	}

	// ------------------------------------------------------------------ the resource list tab

	private static GIdeResources resources;

	/**
	 * Resource…, Icon… and Sound… while the IDE is shown: the IDE's resource list (all types, or {@code type}) in a tab of
	 * its own; false when it is not shown (the IDE is not up, or the user level keeps the resources closed).
	 */
	static boolean showResources(String type) {
		if(!active || PCARD.pc.stack==null) return false;
		if(!SwingUtilities.isEventDispatchThread()){ SwingUtilities.invokeLater(() -> showResources(type)); return true; }
		if(StackProtection.effectiveUserLevel()<4) return false;
		if(resources!=null && resources.stack()!=PCARD.pc.stack) dropResources();
		if(resources==null){
			resources = new GIdeResources(PCARD.pc.stack);
			tabs.addTab(International.t("Resources"), resources);
			JPanel tab = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
			tab.setOpaque(false);
			tab.add(new JLabel(International.t("Resources")));
			JButton close = new JButton("×");
			close.setMargin(new Insets(0, 3, 0, 3));
			close.setBorderPainted(false);
			close.setContentAreaFilled(false);
			close.setFocusable(false);
			close.addActionListener(e -> dropResources());
			tab.add(close);
			tab.addMouseListener(new MouseAdapter(){
				@Override public void mousePressed(MouseEvent e){ if(resources!=null) tabs.setSelectedComponent(resources); }
			});
			tabs.setTabComponentAt(tabs.indexOfComponent(resources), tab);
		}
		resources.showType(type);
		tabs.setSelectedComponent(resources);
		return true;
	}

	private static void dropResources() {
		if(resources==null) return;
		int i = tabs.indexOfComponent(resources);
		if(i>=0) tabs.removeTabAt(i);
		resources.release();
		resources = null;
	}

	// ------------------------------------------------------------------ provisional icons

	/** Icons chosen for buttons that the stack does not have yet (made or changed in the resources' working copy): they
	 *  become the buttons' icons when Save Stack has written the resources. */
	private static final java.util.LinkedHashMap<OButton,Integer> pendingIcons = new java.util.LinkedHashMap<OButton,Integer>();
	private static JLabel pendingLabel;

	/** The picture of a button's provisional icon while the IDE is shown (from the resources' working copy), else null. */
	static java.awt.image.BufferedImage provisionalImage(OButton button) {
		if(!active || pendingIcons.isEmpty()) return null;
		Integer id = pendingIcons.get(button);
		if(id==null || !(button.parent instanceof OCardBase)) return null;
		ResSession session = ResSession.find(((OCardBase)button.parent).stack);
		if(session==null) return null;
		try{ return session.work.getImage(id, "ICON"); }catch(RuntimeException e){ return null; }
	}

	static void provisionalIcon(OButton button, int id) {
		pendingIcons.put(button, id);
		if(button.btn!=null) UiHost.get().iconOnView(button, button.icon, false); //the IDE's card shows it at once
		updatePending();
		status(International.t("The icon is assigned when the stack is saved"));
	}

	/** The provisional icon of a button, or null. */
	static Integer provisionalIconOf(OButton button) { return pendingIcons.get(button); }

	private static void updatePending() {
		if(pendingLabel==null) return;
		OStack st = PCARD.pc.stack;
		int n = 0;
		for(OButton b : pendingIcons.keySet()) if(b.parent instanceof OCardBase && ((OCardBase)b.parent).stack==st) n++;
		pendingLabel.setText(n==0 ? "" : International.t("{0} icon(s) assigned when the stack is saved", n));
		pendingLabel.setVisible(n>0);
	}

	/** After the resources are saved: the provisional icons become the buttons' (a deleted button's is dropped). */
	private static void applyPendingIcons(OStack st) {
		if(pendingIcons.isEmpty()) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			for(java.util.Iterator<java.util.Map.Entry<OButton,Integer>> it = pendingIcons.entrySet().iterator(); it.hasNext(); ){
				java.util.Map.Entry<OButton,Integer> e = it.next();
				OButton b = e.getKey();
				if(!(b.parent instanceof OCardBase) || ((OCardBase)b.parent).stack!=st) continue;
				it.remove();
				OCardBase owner = (OCardBase)b.parent;
				if(owner.btnList!=null && !owner.btnList.contains(b)) continue;
				if(st.rsrc.getResource1(e.getValue(), "ICON")==null) continue;
				b.setIcon(e.getValue());
			}
		}finally{ AuthoringUndo.commit(before); }
		updatePending();
	}

	// ------------------------------------------------------------------ Save

	/** Save Stack (and Save and Browse): the paint pictures, the script drafts and the resource changes, then the stack. */
	private static void saveStack(boolean thenBrowse) {
		PCARD pc = PCARD.pc;
		OStack st = pc.stack;
		if(st==null) return;
		if(pc.tool!=null && pc.mainImg!=null){ PaintTool.toCdPict(); PaintTool.saveCdPicturesLater(); }
		saveDraftsOf(st);
		PaintTool.owner = pc;
		ScriptEditor editor = st.scriptEditor;
		if(editor!=null && editor.hasUnsaved()) editor.saveAll();
		if(editor!=null && editor.hasUnsaved()){ status(International.t("Some scripts were not saved")); return; }
		ResSession session = ResSession.find(st);
		if(session!=null && session.isDirty() && !session.save()){ status(International.t("The resources were not saved")); return; }
		applyPendingIcons(st);
		st.changed = true;
		OStack.userEdit();
		if(!StackSaving.ensureSaved(st, StackSaving.Purpose.SAVE)){ status(International.t("Not Saved")); return; }
		status(International.t("Saved"));
		if(thenBrowse) browse();
	}

	private static Timer statusTimer;
	private static void status(String text) {
		statusLabel.setText(text);
		if(statusTimer!=null) statusTimer.stop();
		statusTimer = new Timer(4000, e -> statusLabel.setText(""));
		statusTimer.setRepeats(false);
		statusTimer.start();
	}
}

/** A HyperZebra window that the IDE can show as one of its tabs (GIde.showHosted). */
interface IdeHostable {
	/** The window's own setVisible, past the IDE's hook. */
	void superSetVisible(boolean visible);
	/** Whether it edits this stack (an editor of another stack stays a window). */
	boolean belongsTo(OStack stack);
	/** Save Stack: what is being edited goes where the save takes it from (an image into the resources' working copy). */
	default void applyDraft() {}
	/** Its tab was chosen. */
	default void hostedShown() {}
	/** The window's own tabs, each shown as a tab of the IDE (null: the window is one tab). */
	default javax.swing.JTabbedPane innerTabs() { return null; }
	/** One of those tabs' close box. */
	default void closeInnerTab(java.awt.Component tab) {}
	/** It can sit in the short strip below the tabs, the card still in view (the timeline). */
	default boolean dockable() { return false; }
	/** It goes in that strip the first time (the 3D presets and look: the card they change stays in view). */
	default boolean dockFirst() { return false; }
	/** How high the strip is for it. */
	default int dockHeight() { return 260; }
	/** The title of its tab (null: the window's title). */
	default String tabTitle() { return null; }
	/** It has a tool palette of its own (the icon editor): the IDE's tool strip is hidden while its tab is in front. */
	default boolean ownTools() { return false; }
}
