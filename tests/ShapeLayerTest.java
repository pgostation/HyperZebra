import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JMenuBar;
import javax.swing.SwingUtilities;

/** Shapes share the stacking of buttons and fields: order on screen, Bring Closer / Send Farther, deletion, saving, undo. */
public class ShapeLayerTest {
    static int checks;
    static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }
    static String names(List<OObject> order) {
        StringBuilder b = new StringBuilder();
        for (OObject o : order) b.append(b.length() == 0 ? "" : ",").append(o.name);
        return b.toString();
    }
    static Component top(int x, int y) {
        return SwingUtilities.getDeepestComponentAt(PCARD.pc.mainPane, x * (int)PCARD.scale(), y * (int)PCARD.scale());
    }
    /** Back-to-front order of the components on the card window that belong to these parts. */
    static String screenOrder(OCardBase owner) {
        ArrayList<String> out = new ArrayList<>();
        Component[] children = PCARD.pc.mainPane.getComponents();
        for (int i = children.length - 1; i >= 0; i--) {
            for (OObject o : owner.stacking()) {
                Component c = o instanceof OShape s ? s.view : o instanceof OButton b ? b.getComponent() : ((OField) o).getComponent();
                if (c == children[i]) out.add(o.name);
            }
        }
        return String.join(",", out);
    }

    static void run() throws Exception {
        PCARD frame = new PCARD(); PCARD.pc = frame;
        frame.intl = new International("English");
        frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
        frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
        frame.stack.file = Files.createTempDirectory("shape-layer-test").resolve("_stack.xml").toFile();
        frame.stack.width = 400; frame.stack.height = 280;
        OCard card = AuthoringUndoTest.setup(frame.stack);
        card.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
        card.bg.pict = new BufferedImage(400, 280, BufferedImage.TYPE_INT_ARGB);
        frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
        frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
        frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
        frame.toolbar = new GToolBar(frame);
        frame.mainPane.setPreferredSize(new Dimension(400 * (int)PCARD.scale(), 280 * (int)PCARD.scale()));
        frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);

        OButton a = new OButton(card, 1); a.name = "A"; a.left = 40; a.top = 40; a.width = 120; a.height = 60;
        OField f = new OField(card, 2); f.name = "F"; f.left = 220; f.top = 40; f.width = 120; f.height = 60;
        AuthoringUndoTest.add(card, a); AuthoringUndoTest.add(card, f);
        OShape s = OShape.create(card, 1, "rectangle"); s.name = "S"; s.left = 60; s.top = 50; s.width = 250; s.height = 40;
        card.shapeList.add(s);
        OCard.reloadCurrentCard();
        check(names(card.stacking()).equals("A,F,S"), "a new or old shape is above every part: " + names(card.stacking()));
        check(screenOrder(card).equals("A,F,S"), "the window shows that order: " + screenOrder(card));
        check(top(100, 70) == s.view, "the shape covers the button");

        card.stepInStack(s, false); OCard.reloadCurrentCard();
        check(names(card.stacking()).equals("A,S,F") && s.layer == 1, "Send Farther puts the shape under the field: " + names(card.stacking()));
        check(screenOrder(card).equals("A,S,F"), "window order follows: " + screenOrder(card));
        check(top(100, 70) == s.view && top(280, 70) == f.getComponent(), "shape above the button, under the field");
        card.stepInStack(s, false); OCard.reloadCurrentCard();
        check(names(card.stacking()).equals("S,A,F") && top(100, 70) == a.getComponent(), "below every part: the button takes the click");

        // A button steps past a shape in the same way.
        card.stepInStack(a, false); OCard.reloadCurrentCard();
        check(names(card.stacking()).equals("A,S,F") && card.partsList.get(0) == a, "a button steps past a shape: " + names(card.stacking()));
        card.stepInStack(a, true); card.stepInStack(a, true); OCard.reloadCurrentCard();
        check(names(card.stacking()).equals("S,F,A") && card.btnList.get(0) == a && card.partsList.get(1) == a, "a button passes shapes and parts: " + names(card.stacking()));

        // Parts reordered or deleted elsewhere: the shape keeps its place among the parts that remain.
        card.stepInStack(s, true); // F,S? -> S moves above F
        check(names(card.stacking()).equals("F,S,A"), "shape between the parts: " + names(card.stacking()));
        card.partsList.remove(f); card.fldList.remove(f);
        check(names(card.stacking()).equals("S,A") && s.layer == 0, "deleting the part beneath drops the layer: " + names(card.stacking()));
        OButton b = new OButton(card, 3); b.name = "B"; AuthoringUndoTest.add(card, b);
        check(names(card.stacking()).equals("S,A,B"), "a new part is on top: " + names(card.stacking()));

        // Saved with the card.
        card.stepInStack(s, true);
        StringWriter xml = new StringWriter(); var w = StaxXml.out(xml); s.writeXML(w); w.close();
        check(xml.toString().contains("layer=\"1\""), "the layer is saved: " + xml);
        var r = StaxXml.in(new StringReader(xml.toString())); r.nextTag();
        OShape loaded = OShape.readXML(r, card); r.close();
        check(loaded.layer == 1, "the layer is read back");
        var legacy = StaxXml.in(new StringReader("<shape id=\"9\" kind=\"ellipse\"/>")); legacy.nextTag();
        check(OShape.readXML(legacy, card).layer == Integer.MAX_VALUE, "shapes saved before layers stay on top");

        // Undo of a reorder.
        AuthoringUndo.Snapshot before = AuthoringUndo.capture();
        card.stepInStack(s, true);
        AuthoringUndo.commit(before);
        check(names(card.stacking()).equals("A,B,S"), "moved to the top: " + names(card.stacking()));
        AuthoringUndoView.perform(false);
        check(names(card.stacking()).equals("A,S,B"), "undo restores the layer: " + names(card.stacking()));

        // The menu command in the shape tool.
        OCard.reloadCurrentCard();
        TBButtonListener.ChangeTool("Shape", null); ShapeTool.select(s);
        GMenuBrowse.doMenu("Bring Closer");
        check(names(card.stacking()).equals("A,B,S"), "Bring Closer with the shape tool: " + names(card.stacking()));
        TBButtonListener.ChangeTool("browse", null);

        // Shapes and buttons spawned by the script thread while the EDT builds the order for each frame (Box2D Stress Lab):
        // a shape just spawned has no layer yet (Integer.MAX_VALUE). The order was built on the live lists and threw
        // ConcurrentModificationException or an index of -2147483648; now it is made from copies of them
        ArrayList<OShape> shapesBefore = new ArrayList<>(card.shapeList);
        ArrayList<OObject> partsBefore = new ArrayList<>(card.partsList);
        int many = 4000;
        OShape[] spawnedShapes = new OShape[many];
        OButton[] spawnedButtons = new OButton[many / 4];
        for (int i = 0; i < many; i++) { spawnedShapes[i] = OShape.create(card, 100 + i, "rectangle"); spawnedShapes[i].name = "N"; }
        for (int i = 0; i < many / 4; i++) { spawnedButtons[i] = new OButton(card, 100 + i); spawnedButtons[i].name = "NB"; }
        java.util.concurrent.atomic.AtomicBoolean spawning = new java.util.concurrent.atomic.AtomicBoolean(true);
        Thread script = new Thread(() -> {
            try {
                for (int i = 0; i < many; i++) {
                    spawnedShapes[i].layer = Integer.MAX_VALUE; card.shapeList.add(spawnedShapes[i]); // (SpriteLayer.spawnPart)
                    if (i % 4 == 0) card.partsList.add(spawnedButtons[i / 4]);
                    if (i % 8 == 0) Thread.yield();
                }
            } finally { spawning.set(false); }
        });
        RuntimeException thrown = null;
        int frames = 0;
        script.start();
        try { while (spawning.get() || frames == 0) { card.stacking(); frames++; } }
        catch (RuntimeException e) { thrown = e; }
        script.join();
        check(thrown == null, "the order is made while things are spawned (" + frames + " frames): " + thrown);
        check(card.stacking().size() == partsBefore.size() + shapesBefore.size() + many + many / 4, "and has them all after");
        card.shapeList.clear(); card.shapeList.addAll(shapesBefore);
        card.partsList.clear(); card.partsList.addAll(partsBefore);
        check(names(card.stacking()).equals("A,B,S"), "the order as it was: " + names(card.stacking()));

        // A frame painted as the stack is closed: no card (or one cleaned, without its stack) draws the part as it lies
        check(AnimationDesktop.drawingTransform(s, null).isIdentity(), "no card: no pose");
    }

    public static void main(String[] args) throws Exception {
        java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
        TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
        try {
            SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
            System.out.println("Shape layer tests passed (" + checks + " checks).");
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        } finally {
            SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
        }
        System.exit(0);
    }
}
