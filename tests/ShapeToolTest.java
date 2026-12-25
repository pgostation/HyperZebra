import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.Transferable;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;

/** User-level authoring sequence: palette, drag, resize, Edit menu, undo and tool switching. */
public class ShapeToolTest {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static TBButton button(String name) {
        for (Component c : PCARD.pc.toolbar.tb.getContentPane().getComponents())
            if (c instanceof TBButton b && name.equals(b.getName())) return b;
        throw new AssertionError("Missing tool " + name);
    }
    static JMenuItem item(String menu, String name) { return GMenu.searchMenuItem(PCARD.pc.getJMenuBar(), menu, name); }
    static void event(int id, int x, int y, int mods) {
        ShapeTool tool = (ShapeTool) AuthTool.tool;
        tool.canvas.dispatchEvent(new MouseEvent(tool.canvas, id, System.currentTimeMillis(), mods,
            x * (int)PCARD.scale(), y * (int)PCARD.scale(), 1, false, MouseEvent.BUTTON1));
    }
    static void drag(int x, int y, int tx, int ty, int mods) {
        event(MouseEvent.MOUSE_PRESSED, x, y, mods);
        event(MouseEvent.MOUSE_DRAGGED, tx, ty, mods | InputEvent.BUTTON1_DOWN_MASK);
        event(MouseEvent.MOUSE_RELEASED, tx, ty, mods);
    }
    static void shot(Component c, String name) throws Exception {
        if (System.getProperty("out") == null) return;
        Path out = Path.of(System.getProperty("out")); Files.createDirectories(out);
        BufferedImage image = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics(); c.paint(g); g.dispose();
        ImageIO.write(image, "png", out.resolve(name + ".png").toFile());
    }
    static String script(String text) throws Exception {
        MemoryData memory=new MemoryData();memory.treeset=new java.util.TreeSet<>();memory.nameList=new java.util.ArrayList<>();memory.valueList=new java.util.ArrayList<>();
        var method=TTalk.class.getDeclaredMethod("doScript",OObject.class,OObject.class,String.class,String.class,MemoryData.class,String[].class,int.class);
        method.setAccessible(true);TTalk.stop=false;
        OCard card=PCARD.pc.stack.curCard;
        return ((Result)method.invoke(TTalk.talk,card,card,"test",text,memory,new String[0],1)).theResult;
    }
    static void run() throws Exception {
        PCARD frame = new PCARD(); PCARD.pc = frame;
        frame.intl = new International(System.getProperty("language", "English"));
        PCARD.zoomChoice = Boolean.parseBoolean(System.getProperty("zoom", "false")) ? DisplayZoom.ONE_OR_TWO : DisplayZoom.ONE;
        frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null);
        frame.mainPane.setBackground(Color.WHITE);
        frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
        frame.stack.file = Files.createTempDirectory("shape-tool-test").resolve("_stack.xml").toFile();
        frame.stack.width = 400; frame.stack.height = 280;
        OCard card = AuthoringUndoTest.setup(frame.stack);
        card.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
        card.bg.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
        frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
        frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
        frame.toolbar = new GToolBar(frame);
        frame.toolbar.tb.setSize(GToolBar.WINDOW_WIDTH, GToolBar.WINDOW_HEIGHT);
        frame.toolbar.tb.setVisible(true);frame.toolbar.tb.validate();
        frame.mainPane.setPreferredSize(new Dimension(400 * (int)PCARD.scale(), 280 * (int)PCARD.scale()));
        frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
        OButton btn = new OButton(card, 1); btn.left = 280; btn.top = 30; btn.width = 90; btn.height = 24;
        OField fld = new OField(card, 2); fld.enabled=false; fld.left = 260; fld.top = 180; fld.width = 110; fld.height = 45;
        AuthoringUndoTest.add(card, btn); AuthoringUndoTest.add(card, fld);
        OCard.reloadCurrentCard();
        check(button("Shape").getY() == button("Field").getY(), "shape joins authoring row");
        check(button("Shape").getX() > button("Field").getX(), "shape follows field");
        check(item("Objects", "Edit Shapes") == null, "no independent editing toggle");
        check(item("Objects", "Delete Shape") == null && item("Objects", "Import SVG…") == null, "objects menu contains authoring actions");
        check(item("File", "Import SVG…") != null && item("File", "Export Card Image…") != null, "file import/export location");
        check(!item("Objects", "Shape Info…").isEnabled(), "no shape info in browse mode");
        button("Shape").doClick();
        check(ShapeTool.active() && frame.tool == null && button("Shape").isSelected(), "palette selects shape mode in either language");
        check(!fld.fld.isEditable(), "shape tool prevents field editing");
        check(item("Edit", "Delete Shape") != null, "edit labels follow shape tool");
        check(!item("Edit", "Delete Shape").isEnabled(), "delete disabled without selection");
        ShapeEditor.currentKind = "rectangle";
        drag(40, 45, 150, 120, InputEvent.META_DOWN_MASK);
        OShape s = ShapeEditor.selected;
        check(card.shapeList.size() == 1 && s.left == 40 && s.top == 45 && s.width == 110 && s.height == 75, "command drag creates sized shape");
        check(item("Objects", "Shape Info…").isEnabled(), "selected shape has info");
        check(SwingUtilities.getDeepestComponentAt(frame.mainPane, 65 * (int)PCARD.scale(), 70 * (int)PCARD.scale()) instanceof ShapeTool.Canvas, "authoring overlay receives real hit tests");
        drag(70, 75, 90, 85, 0);
        check(s.left == 60 && s.top == 55, "drag moves selected shape");
        GMenuBrowse.doMenu("Undo"); check(s.left == 40 && ShapeEditor.selected == s, "undo drag retains selection");
        GMenuBrowse.doMenu("Redo"); check(s.left == 60, "redo drag");
        drag(170, 130, 205, 155, 0);
        check(s.width == 145 && s.height == 100, "corner resizes shape");
        GMenuBrowse.doMenu("Undo"); check(s.width == 110 && s.height == 75, "undo resize");
        GMenuBrowse.doMenu("Redo");
        ((ShapeTool) AuthTool.tool).keyDown(new KeyEvent(frame, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_RIGHT, KeyEvent.CHAR_UNDEFINED));
        check(s.left == 61, "arrow key nudges");
        s.panelId = card.newPanel("Original panel").id;
        GMenuBrowse.doMenu("Copy Shape"); GMenuBrowse.doMenu("Paste Shape");
        OShape copy = ShapeEditor.selected;
        check(card.shapeList.size() == 2 && copy != s && copy.id != s.id && copy.panelId == 0, "paste clones editable shape without linking originals");
        check(copy.width == s.width && copy.left == s.left + 12, "paste preserves geometry");
        GMenuBrowse.doMenu("Send Farther"); check(card.shapeList.get(0) == copy, "shape ordering");
        GMenuBrowse.doMenu("Undo"); check(card.shapeList.get(1) == copy, "undo ordering");
        GMenuBrowse.doMenu("Delete Shape"); check(card.shapeList.size() == 1 && ShapeEditor.selected == null, "edit delete");
        GMenuBrowse.doMenu("Undo"); check(card.shapeList.size() == 2 && ShapeEditor.selected == copy, "undo deletion restores selected shape");
        ShapeEditor.currentKind = "bezier";
        GMenuBrowse.doMenu("New Shape");
        OShape curve = ShapeEditor.selected;
        double oldWidth = curve.geometry().getBounds2D().getWidth();
        curve.setSize(curve.width * 2, curve.height * 2);
        check(Math.abs(curve.geometry().getBounds2D().getWidth() - oldWidth * 2) < 0.01, "resizing also scales path geometry");
        GMenuBrowse.doMenu("Background");
        check(ShapeEditor.selected == null && s.view.getParent() == null, "background mode hides card shapes and selection");
        ShapeEditor.currentKind = "ellipse"; GMenuBrowse.doMenu("New Shape");
        OShape bgShape = ShapeEditor.selected;
        check(bgShape.parent == card.bg && card.bg.shapeList.size() == 1, "new shape belongs to edited background");
        GMenuBrowse.doMenu("Background");
        check(s.view.getParent() == frame.mainPane, "card shapes return when leaving background editing");
        rotateAndGradient(card);
        panelGroup(card);
        ShapeTool.select(s);
        shot(frame.mainPane, "shape-selection"); shot(frame.toolbar.tb.getContentPane(), "tools");
        JMenu objects = GMenu.searchMenu(frame.getJMenuBar(), "Objects");
        if(System.getProperty("out")!=null){objects.getPopupMenu().show(frame.mainPane,20,20);
            shot(objects.getPopupMenu(), "objects-menu");objects.getPopupMenu().setVisible(false);}
        button("Button").doClick();
        check(AuthTool.tool instanceof ButtonTool && ShapeEditor.selected == null, "button tool exits shape editing");
        check(item("Edit", "Delete Button") != null && !item("Objects", "Shape Info…").isEnabled(), "button menus replace shape menus");
        button("Field").doClick(); check(item("Edit", "Delete Field") != null, "field menus replace button menus");
        button("Browse").doClick();
        check(AuthTool.tool == null && fld.fld.isEditable(), "browse restores field editing");
        check(item("Edit", "Delete") != null && s.view.contains(20, 20), "browse has normal edit commands and shapes that take clicks (their scripts)");
        button("Shape").doClick(); button("Pencil").doClick();
        check(AuthTool.tool == null && frame.tool instanceof PencilTool, "paint exits shape tool");
        check(!s.view.contains(20, 20), "painting passes through shapes");
        button("Shape").doClick(); check(ShapeTool.active() && frame.tool == null, "shape exits paint mode");
        check(TTalk.normalizeToolName("shape").equals("Shape") && TTalk.isImplementedTool("Shape"), "script tool name supported");
        check(TTalk.toolNameForNumber(4).equals("Select"), "classic numeric tool mapping unchanged");
        button("Browse").doClick();
        check(script("choose shape tool\nreturn the tool").equals("shape tool")&&ShapeTool.active(),"HyperTalk chooses and reports shape tool");
        script("select shape id "+s.id);
        check(ShapeEditor.selected==s,"HyperTalk selects shape for authoring");
        OCard second=new OCard(frame.stack);second.id=2;second.bgid=card.bgid;
        frame.stack.AddNewCard(card.id);frame.stack.AddNewCard(second.id);
        script("go card id 2");
        check(frame.stack.curCard==second&&ShapeTool.active()&&ShapeEditor.selected==null,"navigation retains tool and clears old selection");
        check(((ShapeTool)AuthTool.tool).canvas.getParent()==frame.mainPane,"navigation reattaches authoring overlay");
        script("go card id 1");
        check(frame.stack.curCard==card&&ShapeTool.active(),"shape tool returns to original card");
        button("Browse").doClick();
    }
    static boolean near(double a, double b) { return Math.abs(a - b) < 1.01; }
    /** Rotation handle, corner handles on a rotated shape, gradient handles, undo, and the HyperTalk property. */
    static void rotateAndGradient(OCard card) throws Exception {
        ShapeEditor.currentKind = "rectangle";
        drag(100, 150, 200, 210, InputEvent.META_DOWN_MASK);
        OShape r = ShapeEditor.selected;
        check(r.left == 100 && r.top == 150 && r.width == 100 && r.height == 60, "rectangle for rotation");
        int knobY = 150 - 24 / (int)PCARD.scale();
        drag(150, knobY, 230, 180, 0);
        check(near(r.rotation, 90), "the round handle rotates: " + r.rotation);
        check(r.hitsCard(150, 225) && !r.hitsCard(195, 160), "rotated shape takes clicks where it is drawn");
        check(ShapeTool.hit(new Point(150, 225)) == r, "the shape tool finds the rotated shape");
        GMenuBrowse.doMenu("Undo"); check(r.rotation == 0, "undo rotation");
        GMenuBrowse.doMenu("Redo"); check(near(r.rotation, 90), "redo rotation");
        // At 90° the knob is right of the shape (the top edge faces right): 180+24,180. Shift snaps to 15°.
        drag(180 + 24 / (int)PCARD.scale(), 180, 190, 139, InputEvent.SHIFT_DOWN_MASK);
        check(ShapeEditor.selected == r && r.rotation == 45, "Shift snaps to 15°: " + r.rotation);
        r.rotation = 90; r.repaintView();
        // Bottom-right corner of the rotated shape is at 120,230; its opposite corner (180,130) stays put.
        drag(120, 230, 110, 250, 0);
        check(r.width == 120 && r.height == 70, "rotated resize follows the shape's axes: " + r.width + "x" + r.height);
        java.awt.geom.Point2D fixed = ShapeTool.handles(r)[0];
        check(near(fixed.getX(), 180) && near(fixed.getY(), 130), "the opposite corner stays: " + fixed);
        r.rotation = 0; r.left = 100; r.top = 150; r.setSize(100, 60);
        // A linear gradient: drag its end point to the top middle.
        r.gradientStart = Color.RED; r.gradientEnd = Color.BLUE; r.radialGradient = false;
        r.gradientX1 = 0; r.gradientY1 = 0.5f; r.gradientX2 = 1; r.gradientY2 = 0.5f; r.repaintView();
        check(ShapeTool.handles(r)[ShapeTool.GRADIENT_END] != null, "gradient handles appear");
        drag(200, 180, 150, 150, 0);
        check(near(r.gradientX2 * 100, 50) && near(r.gradientY2 * 100, 0) && r.left == 100, "the end handle sets the direction: " + r.gradientX2 + "," + r.gradientY2);
        drag(100, 180, 120, 170, 0);
        check(near(r.gradientX1 * 100, 20) && near(r.gradientY1 * 60, 20), "the start handle moves: " + r.gradientX1 + "," + r.gradientY1);
        GMenuBrowse.doMenu("Undo"); check(r.gradientX1 == 0, "undo gradient drag");
        // A radial gradient: centre and edge.
        r.radialGradient = true; r.gradientX1 = 0.5f; r.gradientY1 = 0.5f; r.gradientX2 = 0.5f; r.repaintView();
        drag(200, 180, 180, 180, 0);
        check(near(r.gradientX2 * 100, 30), "the edge handle sets the size: " + r.gradientX2);
        drag(150, 180, 125, 165, 0);
        check(near(r.gradientX1 * 100, 25) && near(r.gradientY1 * 60, 15), "the centre handle moves: " + r.gradientX1 + "," + r.gradientY1);
        script("set the rotation of shape id " + r.id + " to 405");
        check(near(r.rotation, 45) && script("return the rotation of shape id " + r.id).equals("45"), "HyperTalk rotation");
        script("set the opacity of shape id " + r.id + " to 50");
        check(Math.abs(r.opacity - 0.5f) < 1e-4 && script("return the opacity of shape id " + r.id).equals("50"), "HyperTalk opacity");
        java.io.StringWriter xml = new java.io.StringWriter(); var w = StaxXml.out(xml); r.writeXML(w); w.close();
        var rd = StaxXml.in(new java.io.StringReader(xml.toString())); rd.nextTag();
        check(near(OShape.readXML(rd, card).rotation, 45), "rotation is saved");
        shot(PCARD.pc.mainPane, "shape-rotated");
        ShapeTool.select(null);
    }
    static <T extends Component> T find(java.awt.Container c, Class<T> type, String name) {
        for (Component child : c.getComponents()) {
            if (type.isInstance(child) && (name == null || name.equals(child.getName()) || child instanceof javax.swing.AbstractButton b && name.equals(b.getText()))) return type.cast(child);
            if (child instanceof java.awt.Container inner) { T found = find(inner, type, name); if (found != null) return found; }
        }
        return null;
    }
    /** A shape in a panel (as Import SVG makes them): the panel's frame and tag, double-click = Panel Info with its members. */
    static void panelGroup(OCard card) throws Exception {
        ShapeEditor.currentKind = "ellipse";
        OShape a = ShapeEditor.add("ellipse", 20, 160, 40, 30), b = ShapeEditor.add("rectangle", 70, 170, 30, 30);
        OPanel group = card.newPanel("Logo");
        a.panelId = group.id; b.panelId = group.id;
        ShapeTool.select(a);
        check(PanelChooser.panelLabel(group).contains("Logo") && PanelChooser.panelLabel(group).contains("2"), "the tag names the panel and its parts");
        shot(PCARD.pc.mainPane, "shape-panel");
        ShapeTool tool = (ShapeTool) AuthTool.tool;
        // A drag moves the whole panel, a corner sizes the one shape; with Select Parts in Panels a drag moves the one shape.
        drag(40, 175, 50, 180, 0);
        check(a.left == 30 && a.top == 165 && b.left == 80 && b.top == 175, "a drag moves the panel: " + b.left + "," + b.top);
        drag(30, 165, 25, 161, 0);
        check(a.left == 25 && a.width == 45 && b.left == 80 && b.top == 175, "sizing from a corner leaves the others: " + b.left + "," + b.top);
        a.setSize(40, 30); a.setTopLeft(30, 165);
        JMenuItem each = item("Objects", "Select Parts in Panels");
        check(each instanceof javax.swing.JCheckBoxMenuItem && !HZ.selectPanelParts, "Select Parts in Panels is there");
        HZ.selectPanelParts = true;
        drag(50, 180, 40, 175, 0);
        check(a.left == 20 && a.top == 160 && b.left == 80 && b.top == 175, "Select Parts in Panels: the shape alone: " + b.left + "," + b.top);
        HZ.selectPanelParts = false;
        b.setTopLeft(70, 170);
        tool.canvas.dispatchEvent(new MouseEvent(tool.canvas, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
            30 * (int)PCARD.scale(), 170 * (int)PCARD.scale(), 2, false, MouseEvent.BUTTON1));
        check(AuthDialog.authDialog != null && AuthDialog.object == group, "double-clicking a shape in a panel opens Panel Info");
        @SuppressWarnings("unchecked") javax.swing.JList<OObject> list = find(AuthDialog.authDialog.getContentPane(), javax.swing.JList.class, "members");
        check(list != null && list.getModel().getSize() == 2 && list.getModel().getElementAt(1) == b, "Panel Info lists the shapes in the panel");
        shot(AuthDialog.authDialog.getContentPane(), "panel-info");
        list.setSelectedIndex(1);
        check(ShapeEditor.selected == b, "selecting a member selects the shape on the card");
        find(AuthDialog.authDialog.getContentPane(), javax.swing.JButton.class, International.t("Remove from Panel")).doClick();
        check(b.panelId == 0 && group.members().size() == 1 && b.parent == card && card.shapeList.contains(b), "Remove from Panel takes it out and leaves it on the card");
        @SuppressWarnings("unchecked") javax.swing.JList<OObject> after = find(AuthDialog.authDialog.getContentPane(), javax.swing.JList.class, "members");
        check(after.getModel().getSize() == 1, "the list follows");
        GMenuBrowse.doMenu("Undo");
        check(b.panelId == group.id, "undo puts it back");
        // A button member: its Button Info replaces Panel Info, and Panel Info… beside the Panel pop-up comes back.
        OButton btn = (OButton) card.partsList.get(0);
        btn.panelId = group.id;
        AuthDialog.openMemberInfo(group, btn);
        check(AuthDialog.object == btn, "a member's Info opens its Button Info");
        shot(AuthDialog.authDialog.getContentPane(), "button-info-panel");
        find(AuthDialog.authDialog.getContentPane(), javax.swing.JButton.class, International.t("Panel Info…")).doClick();
        check(AuthDialog.object == group, "Panel Info… goes back to the panel");
        btn.panelId = 0;
        AuthDialog.authDialog.dispose(); AuthDialog.authDialog = null;
        card.shapeList.remove(a); card.shapeList.remove(b); card.deletePanel(group); OCard.reloadCurrentCard();
        ShapeTool.select(null);
    }
    public static void main(String[] args) throws Exception {
        // The classic floating windows, as test.sh's -Dhz.ide=false gives: with the IDE on (the default), choosing the Shape
        // tool shows the IDE and Panel Info's form goes to its inspector, so the info window itself has no list of members.
        GIde.enabled = false;
        java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
        TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
        Transferable clipboard = Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
        try {
            SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
            // Actual menu messages are dispatched by the interpreter, outside the EDT.
            GMenuBrowse.doMenu("New Shape");
            SwingUtilities.invokeAndWait(()->{
                check(ShapeTool.active()&&ShapeEditor.selected!=null,"interpreter-thread menu creates and selects shape");
                button("Browse").doClick();
            });
            System.out.println("Shape tool authoring tests passed.");
        } finally {
            if (clipboard != null) Toolkit.getDefaultToolkit().getSystemClipboard().setContents(clipboard, null);
            SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
        }
        System.exit(0);
    }
}
