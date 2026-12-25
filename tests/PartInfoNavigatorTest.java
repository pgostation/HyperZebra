import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JMenuBar;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;

/**
 * The info window's part list (left) and common part settings (right), the list and the card following each other, and the
 * setting that lets a part tool click on another kind of part choose that part's tool.
 */
public class PartInfoNavigatorTest {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static <T extends Component> T find(Class<T> type, String name) {
        return ShapeToolTest.find(AuthDialog.authDialog.getContentPane(), type, name);
    }
    @SuppressWarnings("unchecked")
    static JList<PartNavigator.Row> list() { return find(JList.class, "partList"); }
    static int rowOf(OObject o) {
        JList<PartNavigator.Row> l = list();
        for (int i = 0; i < l.getModel().getSize(); i++) if (l.getModel().getElementAt(i).object() == o) return i;
        return -1;
    }
    /** Chooses a row as a click would. */
    static void choose(OObject o) {
        list().setSelectedIndex(rowOf(o));
    }
    static void press(Component c, int x, int y, int mods) {
        java.awt.Point p = SwingUtilities.convertPoint(PCARD.pc.mainPane, x * (int)PCARD.scale(), y * (int)PCARD.scale(), c);
        c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), mods | InputEvent.BUTTON1_DOWN_MASK, p.x, p.y, 1, false, MouseEvent.BUTTON1));
    }
    static void release(Component c, int x, int y) {
        java.awt.Point p = SwingUtilities.convertPoint(PCARD.pc.mainPane, x * (int)PCARD.scale(), y * (int)PCARD.scale(), c);
        c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, p.x, p.y, 1, false, MouseEvent.BUTTON1));
    }

    /** One tick of the button tool's drag timer. */
    static void tick() {
        for (java.awt.event.ActionListener l : ButtonGUI.gui.dragTimer.getActionListeners()) l.actionPerformed(null);
    }
    static void run() throws Exception {
        PCARD frame = new PCARD(); PCARD.pc = frame;
        frame.intl = new International(System.getProperty("language", "English"));
        PCARD.zoomChoice = DisplayZoom.ONE;
        check(PCARD.autoPartTool, "part tools follow the click from the first start");
        PCARD.infoPartList = true; PCARD.autoPartTool = false; // the list and selection checks below without the switch
        frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null);
        frame.mainPane.setBackground(Color.WHITE);
        frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
        frame.stack.file = Files.createTempDirectory("part-info-test").resolve("_stack.xml").toFile();
        frame.stack.width = 400; frame.stack.height = 280;
        OCard card = AuthoringUndoTest.setup(frame.stack);
        card.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
        card.bg.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
        frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
        frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
        frame.toolbar = new GToolBar(frame);
        frame.toolbar.tb.setSize(GToolBar.WINDOW_WIDTH, GToolBar.WINDOW_HEIGHT);
        frame.toolbar.tb.setVisible(true); frame.toolbar.tb.validate();
        frame.mainPane.setPreferredSize(new Dimension(400, 280));
        frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);

        OButton btn = new OButton(card, 1); btn.name = "Go"; btn.left = 20; btn.top = 20; btn.width = 100; btn.height = 30;
        OField fld = new OField(card, 2); fld.enabled = false; fld.name = "Notes"; fld.left = 200; fld.top = 20; fld.width = 120; fld.height = 60;
        OButton hidden = new OButton(card, 3); hidden.name = "Secret"; hidden.left = 20; hidden.top = 200; hidden.width = 60; hidden.height = 20;
        OButton shared = new OButton(card.bg, 4); shared.name = "Home"; shared.left = 300; shared.top = 220; shared.width = 80; shared.height = 30;
        AuthoringUndoTest.add(card, btn); AuthoringUndoTest.add(card, fld); AuthoringUndoTest.add(card, hidden);
        AuthoringUndoTest.add(card.bg, shared);
        hidden.setVisible(false);
        OCard.reloadCurrentCard();
        OShape shape = ShapeEditor.add("rectangle", 60, 25, 40, 20); // over the right part of the button, in front of everything
        shape.fillColor = Color.ORANGE; shape.repaintView();

        ShapeToolTest.button("Button").doClick();
        AuthDialog.openAuthDialog(frame, "button", btn);
        // Left: the card's parts front to back (the shape was made last: in front), hidden ones too; then the background's.
        JList<PartNavigator.Row> l = list();
        check(l != null && l.getModel().getElementAt(0).object() == card && l.getModel().getElementAt(0).heading(), "the card heads the list");
        check(rowOf(shape) == 1 && rowOf(hidden) == 2 && rowOf(fld) == 3 && rowOf(btn) == 4, "front to back: shape, hidden button, field, button");
        check(rowOf(card.bg) == 5 && rowOf(shared) == 6, "then the background and its parts");
        check(PartNavigator.label(l.getModel().getElementAt(rowOf(hidden))).contains(International.t("(hidden)")), "a hidden part says so");
        check(l.getSelectedIndex() == rowOf(btn), "the part shown is chosen in the list");
        // Right: the common rows; a card part is not marked shared.
        check(find(Component.class, "partHeader") != null && find(JLabel.class, "sharedPart") == null, "card button: common rows, not shared");
        JSpinner left = find(JSpinner.class, "left");
        left.setValue(30);
        check(btn.left == 30 && btn.getComponent().getX() == 30, "the position goes to the card at once");
        GMenuBrowse.doMenu("Undo");
        check(btn.left == 20, "Undo takes it back");
        JPanel colors = find(JPanel.class, "colorRows");
        check(colors != null && colors.getY() < find(JPanel.class, "colorRows").getParent().getHeight() / 2, "the button's colours near the top");
        ShapeToolTest.shot(AuthDialog.authDialog.getContentPane(), "info-button");

        // The background part: marked shared; the button tool stays and selects it on the card.
        choose(shared);
        check(AuthDialog.object == shared && find(JLabel.class, "sharedPart") != null, "background part: Background shared part");
        check(AuthTool.tool instanceof ButtonTool && ButtonGUI.gui.target == shared.getComponent(), "selected on the card with the button tool");
        ShapeToolTest.shot(AuthDialog.authDialog.getContentPane(), "info-shared");
        // The field: the field tool comes, the field is selected (its frame), the info shows it.
        choose(fld);
        check(AuthTool.tool instanceof FieldTool && FieldGUI.gui.target == fld.getComponent() && AuthDialog.object == fld, "a field from the list: field tool, selected");
        check(ShapeToolTest.button("Field").isSelected(), "the palette follows");
        // The shape: the shape tool, selected, the info window stays and shows it.
        choose(shape);
        check(ShapeTool.active() && ShapeEditor.selected == shape && AuthDialog.authDialog != null && AuthDialog.object == shape, "a shape from the list: shape tool, selected, shown");
        check(find(JButton.class, "shapeInfo") != null, "the shape's own settings open from the right side");
        // fill and stroke right on the right side
        ShapeColorButton fillSwatch = find(ShapeColorButton.class, "shapeFill");
        check(fillSwatch != null && find(ShapeColorButton.class, "shapeStroke") != null, "fill and stroke swatches");
        fillSwatch.makeIcon(new Color(0xCC3300));
        check(new Color(0xCC3300).equals(shape.fillColor) && shape.gradientStart == null, "the fill colour is set at once: " + shape.fillColor);
        find(JCheckBox.class, "shapeNoFill").doClick();
        check(shape.fillColor == null, "None: no fill");
        GMenuBrowse.doMenu("Undo");
        check(new Color(0xCC3300).equals(shape.fillColor), "Undo: the colour again");
        find(JSpinner.class, "shapeStrokeWidth").setValue(6.0);
        check(shape.strokeWidth == 6f, "the line width: " + shape.strokeWidth);
        find(ShapeColorButton.class, "shapeStroke").makeIcon(new Color(0x0044AA));
        check(new Color(0x0044AA).equals(shape.strokeColor), "the stroke colour");
        find(JCheckBox.class, "shapeNoStroke").doClick();
        check(shape.strokeColor == null, "None: no line");
        ShapeToolTest.shot(AuthDialog.authDialog.getContentPane(), "info-shape");
        JSpinner width = find(JSpinner.class, "width");
        width.setValue(50);
        check(shape.width == 50, "shape size from the common rows");
        // Visible from the common rows; the hidden button is selected without a frame.
        choose(hidden);
        check(AuthTool.tool instanceof ButtonTool && ButtonGUI.gui.tgtOBtn == hidden && ButtonGUI.gui.target == null, "hidden part: chosen, no frame");
        find(JCheckBox.class, "visible").doClick();
        check(hidden.getVisible(), "Visible from the common rows");
        GMenuBrowse.doMenu("Undo");
        check(!hidden.getVisible(), "Undo hides it again");
        // The card row opens Card Info.
        choose(card);
        check(AuthDialog.object == card, "the card row shows Card Info");

        // Folding the list away and back.
        find(JButton.class, "hidePartList").doClick();
        check(!PCARD.infoPartList && list() == null && find(JButton.class, "showPartList") != null, "the list folds");
        find(JButton.class, "showPartList").doClick();
        check(PCARD.infoPartList && list() != null, "and unfolds");

        // A choice on the card moves the list: field tool, a click on the field.
        AuthDialog.openAuthDialog(frame, "button", btn);
        ShapeToolTest.button("Field").doClick();
        Component f = fld.getComponent();
        press(f, 250, 40, 0); release(f, 250, 40);
        check(AuthDialog.object == fld && list().getSelectedIndex() == rowOf(fld), "the list follows a selection on the card");
        AuthDialog.authDialog.dispose(); AuthDialog.authDialog = null;

        // Clicks while editing parts: with the setting turned off, the click stays with the tool chosen.
        ShapeToolTest.button("Button").doClick();
        f = fld.getComponent();
        press(f, 250, 40, 0); release(f, 250, 40);
        check(AuthTool.tool instanceof ButtonTool, "setting off: the button tool stays");
    }

    /**
     * Clicks with the setting on, one step per EDT task: a release the new tool did not get itself is ended for it with
     * invokeLater, which runs between the steps.
     */
    static java.util.List<Runnable> autoSwitch() {
        OCard card = PCARD.pc.stack.curCard;
        OButton btn = (OButton) card.partsList.get(0);
        OField fld = (OField) card.partsList.get(1);
        OButton shared = (OButton) card.bg.partsList.get(0);
        OShape shape = card.shapeList.get(0);
        return java.util.List.of(
            () -> { PCARD.autoPartTool = true; ShapeToolTest.button("Button").doClick();
                // a field clicked with the button tool, the release on the field itself
                press(fld.getComponent(), 250, 40, 0); release(fld.getComponent(), 250, 40); },
            () -> {
                check(AuthTool.tool instanceof FieldTool && FieldGUI.gui.target == fld.getComponent(), "field clicked with the button tool: field tool, selected");
                check(ShapeToolTest.button("Field").isSelected(), "the palette shows the field tool");
                check(!FieldGUI.gui.isMouseDown, "the release ended the press");
                // the bug: a tap whose release does not reach the field (it reached another component) went on dragging
                ShapeToolTest.button("Button").doClick();
                press(fld.getComponent(), 250, 40, 0);
                check(AuthTool.tool instanceof FieldTool && FieldGUI.gui.isMouseDown, "the field tool holds the press");
                release(PCARD.pc.getRootPane(), 250, 40); },
            () -> {
                check(!FieldGUI.gui.isMouseDown, "a release elsewhere still ends the press: a tap is not a drag");
                check(fld.left == 200 && fld.top == 20, "the tapped field stayed where it was");
                // Command (make a part) and Option (copy) stay with the tool chosen
                ShapeToolTest.button("Button").doClick();
                Component f = fld.getComponent();
                java.awt.Point p = SwingUtilities.convertPoint(PCARD.pc.mainPane, 250, 40, f);
                for (int mods : new int[]{InputEvent.META_DOWN_MASK, InputEvent.CTRL_DOWN_MASK, InputEvent.ALT_DOWN_MASK})
                    check(!PartToolSwitch.redirect(new MouseEvent(f, MouseEvent.MOUSE_PRESSED, 0, mods | InputEvent.BUTTON1_DOWN_MASK, p.x, p.y, 1, false, MouseEvent.BUTTON1)),
                        "a making or copying press is the tool's own");
                // the shape in front of the button: a click there takes the shape tool and the shape
                Component b = btn.getComponent();
                press(b, 80, 35, 0); release(b, 80, 35); },
            () -> {
                check(ShapeTool.active() && ShapeEditor.selected == shape, "shape in front of the button: shape tool, shape selected");
                // the button's own part (no shape there) from the shape tool: the button tool and the button
                ShapeTool tool = (ShapeTool) AuthTool.tool;
                press(tool.canvas, 30, 35, 0); release(tool.canvas, 30, 35); },
            () -> {
                check(AuthTool.tool instanceof ButtonTool && ButtonGUI.gui.target == btn.getComponent(), "button clicked with the shape tool: button tool, selected");
                check(!ButtonGUI.gui.isMouseDown, "the release reached the button tool");
                check(btn.left == 20 && btn.top == 20, "the tapped button stayed where it was");
                // the bug: the release of that press lost altogether (the canvas pressed is gone): the next plain move,
                // which comes only with no button down, ends the press, so the button does not follow the pointer
                ShapeToolTest.button("Shape").doClick();
                ShapeTool.select(shape);
                ShapeTool tool = (ShapeTool) AuthTool.tool;
                press(tool.canvas, 30, 35, 0);
                check(AuthTool.tool instanceof ButtonTool && ButtonGUI.gui.isMouseDown, "the button tool holds the press");
                // the drag timer ticks before the move comes: the real pointer is elsewhere, but no drag took it there
                java.awt.Rectangle held = btn.getComponent().getBounds();
                tick();
                check(btn.getComponent().getBounds().equals(held), "a tick with no drag leaves the button: " + btn.getComponent().getBounds());
                Component pane = PCARD.pc.mainPane;
                pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, 120, 120, 0, false, MouseEvent.NOBUTTON)); },
            () -> {
                check(!ButtonGUI.gui.isMouseDown, "a move with no button down ended the held press");
                check(btn.left == 20 && btn.top == 20, "the button did not follow the pointer");
                // a real drag still moves it: press on the button, drag 10 px right, release
                Component b = btn.getComponent();
                press(b, 30, 35, 0);
                // the press measured the real pointer (MouseInfo): the drag goes 10 px right of it
                java.awt.Point from = java.awt.MouseInfo.getPointerInfo().getLocation();
                SwingUtilities.convertPointFromScreen(from, b);
                b.dispatchEvent(new MouseEvent(b, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, from.x + PCARD.toPhysical(10), from.y, 1, false, MouseEvent.BUTTON1));
                tick();
                release(b, 40, 35);
                check(!ButtonGUI.gui.isMouseDown && btn.top == 20, "the drag ended");
                // the real pointer may be off the button (then the press takes a corner and resizes): its right edge went 10 px
                check(btn.left + btn.width == 130, "the drag took the button with the pointer: " + btn.left + "+" + btn.width);
                btn.left = 20; btn.width = 100; btn.getComponent().setBounds(20, 20, 100, btn.height);
                // the background button: under the card layer it is still the front part there
                check(PartToolSwitch.frontmostAt(330, 230) == shared && PartToolSwitch.frontmostAt(30, 210) == null, "a background part counts; a hidden one does not");
                // browse clicks never switch
                ShapeToolTest.button("Browse").doClick();
                check(PartToolSwitch.toolKind() == null, "browse is not a part tool");
                PCARD.autoPartTool = false; });
    }

    public static void main(String[] args) throws Exception {
        java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
        TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
        try {
            SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
            for (Runnable step : autoSwitch()) SwingUtilities.invokeAndWait(step);
            System.out.println("Part info navigator tests passed.");
        } finally {
            SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
        }
        System.exit(0);
    }
}
