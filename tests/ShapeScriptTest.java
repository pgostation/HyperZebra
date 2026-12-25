import java.awt.Color;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.TreeSet;
import javax.swing.JMenuBar;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Shape scripts: the script property, saving, Shape Info's Script… button, and the browse tool's mouse messages (hit testing on the
 * painted geometry, the message path to the card and background, busy clicks, click at).
 */
public class ShapeScriptTest {
    static int checks;
    static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }
    static String script(String source) throws Exception {
        MemoryData memory = new MemoryData(); memory.treeset = new TreeSet<>(); memory.nameList = new ArrayList<>(); memory.valueList = new ArrayList<>();
        var method = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
        method.setAccessible(true); TTalk.stop = false;
        OCard card = PCARD.pc.stack.curCard;
        Result result = (Result) method.invoke(TTalk.talk, card, card, "test", source, memory, new String[0], 1);
        return result == null ? "" : result.theResult;
    }
    static String log() throws Exception { return script("global gLog\nreturn gLog"); }
    static void clearLog() throws Exception { script("global gLog\nput empty into gLog"); }
    static ArrayList<String> queued() {
        ArrayList<String> names = new ArrayList<>();
        synchronized (TTalk.messageList) { for (Message m : TTalk.messageList) names.add(m.message + ":" + m.object.getShortName()); }
        return names;
    }
    static void drain() throws Exception { TTalk.processPendingMessagesForTest(); }
    /** A mouse event on the shape's view at a card point, as the browse tool delivers it. */
    static void mouse(OShape shape, int id, int x, int y, int clicks) {
        int scale = (int)PCARD.scale();
        // A click starts the interpreter thread when it is not running (GUI.mouseClicked); here the test runs the queue itself.
        TTalk engine = TTalk.talk; TTalk.talk = null;
        try { shape.view.dispatchEvent(new MouseEvent(shape.view, id, System.currentTimeMillis(), id == MouseEvent.MOUSE_DRAGGED ? InputEvent.BUTTON1_DOWN_MASK : 0,
            x * scale - shape.view.getX(), y * scale - shape.view.getY(), clicks, false, MouseEvent.BUTTON1)); }
        finally { TTalk.talk = engine; }
    }
    static void click(OShape shape, int x, int y, int clicks) {
        mouse(shape, MouseEvent.MOUSE_PRESSED, x, y, clicks);
        mouse(shape, MouseEvent.MOUSE_RELEASED, x, y, clicks);
    }
    /** A mouse event posted to the card window at a card point, which Swing's lightweight dispatcher routes to a part. */
    static void windowMouse(int id, int x, int y) { windowMouse(id, x, y, 0); }
    /** Runs the events posted so far (the test itself runs on the event dispatch thread). */
    static void flushEvents() {
        java.awt.SecondaryLoop loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        SwingUtilities.invokeLater(loop::exit); loop.enter();
    }
    /** Runs the events, timers among them, for a while */
    static void flushEvents(int ms) {
        java.awt.SecondaryLoop loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        javax.swing.Timer t = new javax.swing.Timer(ms, e -> loop.exit()); t.setRepeats(false); t.start(); loop.enter();
    }
    /** Command-Option held (the peek) */
    static final int PEEK = InputEvent.ALT_DOWN_MASK | (GMenu.isMacOSX() ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK);
    static void windowMouse(int id, int x, int y, int keys) {
        java.awt.Point p = SwingUtilities.convertPoint(PCARD.pc.mainPane, x * (int)PCARD.scale(), y * (int)PCARD.scale(), PCARD.pc);
        int mods = (id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0) | keys;
        TTalk engine = TTalk.talk; TTalk.talk = null;
        try { PCARD.pc.dispatchEvent(new MouseEvent(PCARD.pc, id, System.currentTimeMillis(), mods, p.x, p.y, id == MouseEvent.MOUSE_MOVED ? 0 : 1, false,
            id == MouseEvent.MOUSE_MOVED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1)); }
        finally { TTalk.talk = engine; }
    }
    /** Whether the browse tool would deliver a click at this card point to the shape (a real Swing hit test). */
    static boolean takes(OShape shape, int x, int y) {
        int scale = (int)PCARD.scale();
        return SwingUtilities.getDeepestComponentAt(PCARD.pc.mainPane, x * scale, y * scale) == shape.view;
    }

    static void run() throws Exception {
        PCARD frame = new PCARD(); PCARD.pc = frame;
        frame.intl = new International("English");
        frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
        frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
        frame.stack.file = Files.createTempDirectory("shape-script-test").resolve("_stack.xml").toFile();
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

        OButton under = new OButton(card, 1); under.name = "Under"; under.left = 200; under.top = 150; under.width = 120; under.height = 60;
        AuthoringUndoTest.add(card, under);
        OShape oval = OShape.create(card, 1, "ellipse"); oval.name = "Oval"; oval.left = 20; oval.top = 20; oval.width = 120; oval.height = 80;
        OShape line = OShape.create(card, 2, "line"); line.name = "Line"; line.left = 200; line.top = 20; line.width = 100; line.height = 100;
        OShape frameOnly = OShape.create(card, 3, "rectangle"); frameOnly.name = "Frame"; frameOnly.left = 180; frameOnly.top = 140;
        frameOnly.width = 160; frameOnly.height = 80; frameOnly.fillColor = null;
        OShape label = OShape.create(card, 4, "text"); label.name = "Label"; label.left = 20; label.top = 180; label.width = 120; label.height = 40;
        card.shapeList.add(oval); card.shapeList.add(line); card.shapeList.add(frameOnly); card.shapeList.add(label);
        OShape bgShape = OShape.create(card.bg, 1, "rectangle"); bgShape.name = "Back"; bgShape.left = 20; bgShape.top = 120; bgShape.width = 60; bgShape.height = 40;
        card.bg.shapeList.add(bgShape);
        card.bg.viewCard = card;
        OCard.reloadCurrentCard();
        card = frame.stack.curCard;
        check(card.shapeList.get(0) == oval && oval.view != null && oval.view.getParent() == frame.mainPane, "reloaded card keeps its shapes");

        // The script property, the handler and saving.
        script("put \"on mouseUp\" & return & \"  beep\" & return & \"end mouseUp\" into s\nset the script of card shape \"Oval\" to s");
        check(oval.scriptList.size() == 3 && oval.scriptList.get(0).equals("on mouseUp"), "set the script of a shape");
        check(script("return line 1 of the script of shape \"Oval\"").equals("on mouseUp"), "the script of a shape");
        oval.setScript("on mouseDown\n  global gLog\n  put gLog & \"down;\" into gLog\nend mouseDown\n"
            + "on mouseUp\n  global gLog\n  put gLog & \"up \" & the short name of me & \" \" & the clickLoc & \";\" into gLog\nend mouseUp\n"
            + "on mouseDoubleClick\n  global gLog\n  put gLog & \"double;\" into gLog\nend mouseDoubleClick\n"
            + "on mouseEnter\n  global gLog\n  put gLog & \"enter;\" into gLog\nend mouseEnter\n");
        check(card.changed, "a script edit marks the card changed");
        StringWriter xml = new StringWriter(); var writer = StaxXml.out(xml);
        oval.writeXML(writer); writer.close();
        var reader = StaxXml.in(new StringReader(xml.toString())); reader.nextTag();
        OShape loaded = OShape.readXML(reader, card); reader.close();
        check(loaded.scriptList.equals(oval.scriptList) && loaded.width == oval.width, "the script is saved with the shape");
        StringWriter bare = new StringWriter(); writer = StaxXml.out(bare);
        line.writeXML(writer); writer.close();
        check(!bare.toString().contains("<script"), "a shape without a script writes no script element");

        // Hit testing: the browse tool takes clicks on what a shape paints, and nothing else.
        check(takes(oval, 80, 60), "an oval takes clicks inside it");
        check(!takes(oval, 22, 22), "an oval's bounding-box corner lets clicks through");
        check(takes(line, 250, 70) && takes(line, 252, 69), "a line takes clicks on it and near it");
        check(!takes(line, 290, 30), "a line lets clicks away from it through");
        check(takes(frameOnly, 181, 180), "an unfilled rectangle takes clicks on its edge");
        check(SwingUtilities.getDeepestComponentAt(frame.mainPane, 260 * (int)PCARD.scale(), 180 * (int)PCARD.scale()) == under.getComponent(),
            "inside an unfilled rectangle the button beneath gets the click");
        check(takes(label, 25, 215), "a text shape takes its whole rectangle");
        check(takes(bgShape, 30, 130), "a background shape takes clicks");
        oval.fillColor = new Color(0, 0, 0, 0);
        check(takes(oval, 80, 60), "a transparent fill still takes clicks (a hot spot)");
        oval.fillColor = Color.WHITE;
        oval.setVisible(false); check(!takes(oval, 80, 60), "a hidden shape takes no clicks"); oval.setVisible(true);

        // A window-level event (as the system delivers it) is routed by Swing to the shape, or through it to the button beneath.
        clearLog(); drain(); TTalk.idle = true;
        windowMouse(MouseEvent.MOUSE_MOVED, 5, 5); windowMouse(MouseEvent.MOUSE_MOVED, 80, 60);
        windowMouse(MouseEvent.MOUSE_PRESSED, 80, 60); windowMouse(MouseEvent.MOUSE_RELEASED, 80, 60);
        check(queued().equals(java.util.List.of("mouseEnter:card shape \"Oval\"", "mouseDown:card shape \"Oval\"", "mouseUp:card shape \"Oval\"")),
            "window events reach the shape: " + queued());
        drain();
        windowMouse(MouseEvent.MOUSE_MOVED, 5, 5); drain();
        windowMouse(MouseEvent.MOUSE_PRESSED, 260, 180); windowMouse(MouseEvent.MOUSE_RELEASED, 260, 180);
        check(queued().contains("mouseDown:card button \"Under\"") && queued().stream().noneMatch(m -> m.contains("shape")),
            "window events inside an unfilled shape reach the button: " + queued());
        drain();

        // Browse clicks: mouseDown and mouseUp go to the shape, and mouseDoubleClick after the second.
        clearLog(); drain();
        TTalk.idle = true;
        click(oval, 80, 60, 1);
        check(queued().equals(java.util.List.of("mouseDown:card shape \"Oval\"", "mouseUp:card shape \"Oval\"")), "a click queues mouseDown and mouseUp: " + queued());
        drain();
        check(log().equals("down;up Oval 80,60;"), "the shape's handlers run with the click location: " + log());
        clearLog();
        // The second click of a double-click is only mouseDoubleClick, as on a button (HyperCard J-2.3, GUI.doublePress)
        click(oval, 80, 60, 2); drain();
        check(log().equals("double;"), "double click: " + log());
        // Releasing off the shape sends no mouseUp.
        clearLog();
        mouse(oval, MouseEvent.MOUSE_PRESSED, 80, 60, 1); mouse(oval, MouseEvent.MOUSE_RELEASED, 22, 22, 1); drain();
        check(log().equals("down;"), "release outside: " + log());
        // Holding the press sends mouseStillDown, dragged or not (GUI.startStillDown's timer, once the mouseDown is handled).
        mouse(oval, MouseEvent.MOUSE_PRESSED, 80, 60, 1); mouse(oval, MouseEvent.MOUSE_DRAGGED, 82, 61, 1);
        drain(); flushEvents(100);
        check(queued().contains("mouseStillDown:card shape \"Oval\""), "a held press queues mouseStillDown: " + queued());
        mouse(oval, MouseEvent.MOUSE_RELEASED, 82, 61, 1); drain();
        // A click while a handler runs is only the mouseClick.
        TTalk.idle = false; GUI.mouseClicked = false;
        click(oval, 90, 50, 1);
        check(queued().isEmpty() && GUI.mouseClicked && GUI.clickH == 90 && GUI.clickV == 50, "busy click is the mouseClick: " + queued());
        TTalk.idle = true;
        // but while the running handler is the game loop's stepFrame, it is a click, for after the tick (a 3D game lost every one that fell in a tick)
        TTalk.idle = false; GameLoop.inTick = true;
        try { mouse(oval, MouseEvent.MOUSE_PRESSED, 80, 60, 1); } finally { GameLoop.inTick = false; }
        mouse(oval, MouseEvent.MOUSE_RELEASED, 81, 60, 1);
        check(queued().equals(java.util.List.of("mouseDown:card shape \"Oval\"", "mouseUp:card shape \"Oval\"")), "a click in a game tick is kept: " + queued());
        TTalk.idle = true; drain(); clearLog();
        // mouseEnter
        clearLog(); mouse(oval, MouseEvent.MOUSE_ENTERED, 80, 60, 0); drain();
        check(log().equals("enter;"), "mouseEnter: " + log());

        // click at reaches the shape on top, and parts beneath where the shape paints nothing.
        clearLog(); script("click at 80,60"); check(log().equals("down;up Oval 80,60;"), "click at a shape: " + log());
        under.setScript("on mouseUp\n  global gLog\n  put gLog & \"button;\" into gLog\nend mouseUp");
        clearLog(); script("click at 260,180"); check(log().equals("button;"), "click at inside an unfilled shape reaches the button: " + log());

        // The message path: shape → card → background → stack, with the shape as the target.
        card.setScript("on mouseUp\n  global gLog\n  put gLog & \"card got \" & the short name of the target & \";\" into gLog\nend mouseUp");
        card.bg.setScript("on mouseDown\n  global gLog\n  put gLog & \"bg got \" & the name of the target & \";\" into gLog\nend mouseDown");
        clearLog(); click(line, 250, 70, 1); drain();
        check(log().equals("bg got card shape \"Line\";card got Line;"), "unhandled messages pass to the card and background: " + log());
        clearLog(); click(bgShape, 30, 130, 1); drain();
        check(log().equals("bg got bkgnd shape \"Back\";card got Back;"), "a background shape passes through the card: " + log());
        bgShape.setScript("on mouseUp\n  global gLog\n  put gLog & \"back;\" into gLog\n  pass mouseUp\nend mouseUp");
        clearLog(); click(bgShape, 30, 130, 1); drain();
        check(log().equals("bg got bkgnd shape \"Back\";back;card got Back;"), "pass mouseUp from a shape: " + log());
        clearLog(); script("send \"mouseUp\" to shape \"Oval\""); check(log().startsWith("up Oval"), "send to a shape: " + log());

        // Other tools: shapes are passive, as before.
        TBButtonListener.ChangeTool("button", null);
        check(!oval.view.contains(80 - oval.view.getX(), 60 - oval.view.getY()) && !takes(oval, 80, 60), "button tool: shapes take no clicks");
        TBButtonListener.ChangeTool("Shape", null);
        check(!takes(oval, 80, 60), "shape tool: its overlay takes the clicks");
        TBButtonListener.ChangeTool("browse", null);
        check(takes(oval, 80, 60), "browse again");

        // Command-Option (the button outlines): a click opens the shape's script; with Shift (field outlines) shapes let clicks through.
        GUI.removeAllListener(); HZ.editMode = 1; GUI.stroke_frag = 2;
        check(!takes(oval, 80, 60), "field outlines: shapes let clicks through");
        GUI.stroke_frag = 1;
        check(takes(oval, 80, 60), "button outlines: shapes take clicks");
        windowMouse(MouseEvent.MOUSE_PRESSED, 80, 60); windowMouse(MouseEvent.MOUSE_RELEASED, 80, 60);
        check(queued().isEmpty(), "a peek click sends no messages: " + queued());
        HZ.editMode = 0; GUI.stroke_frag = 0;

        // A peek click is a click with Command-Option held: it opens the script and ends the peek. The keys are then released over the
        // script editor, so key[] must not keep them: a plain click on the shape after closing the editor used to open the script again.
        GUI.addAllListener();
        GUI.removeAllListener(); HZ.editMode = 1; GUI.stroke_frag = 1; GUI.key[12] = 2; GUI.key[14] = 2;
        windowMouse(MouseEvent.MOUSE_PRESSED, 80, 60, PEEK); windowMouse(MouseEvent.MOUSE_RELEASED, 80, 60, PEEK);
        flushEvents();
        check(HZ.editMode == 0 && GUI.stroke_frag == 0 && GUI.key[12] == 0 && GUI.key[14] == 0, "a peek click ends the peek and forgets Command-Option");
        check(frame.stack.scriptEditor != null && frame.stack.scriptEditor.isVisible(), "a peek click opens the shape's script");
        frame.stack.scriptEditor.setVisible(false);
        GUI.removeAllListener(); HZ.editMode = 1; GUI.stroke_frag = 1; GUI.key[12] = 2; GUI.key[14] = 2; // left behind by the editor
        windowMouse(MouseEvent.MOUSE_PRESSED, 80, 60); windowMouse(MouseEvent.MOUSE_RELEASED, 80, 60);
        flushEvents();
        check(!frame.stack.scriptEditor.isVisible(), "a plain click with a stale peek does not open the script");
        check(HZ.editMode == 0 && GUI.stroke_frag == 0 && GUI.key[12] == 0 && GUI.key[14] == 0, "a plain click ends a stale peek");
        drain(); clearLog();
        // A key released in another window (the script editor) still counts.
        GUI.key[14] = 2;
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(new java.awt.event.KeyEvent(frame.stack.scriptEditor,
            java.awt.event.KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_META, java.awt.event.KeyEvent.CHAR_UNDEFINED));
        check(GUI.key[14] == 0, "Command released in the script editor is released for the card");
        GUI.key[12] = 2; GUI.key['C'] = 2; GUI.cardDeactivated();
        check(GUI.key[12] == 0 && GUI.key['C'] == 0, "keys held when the card window is deactivated are released");

        // Shape Info's Script… button closes the dialog (its changes are already on the card) and asks for the script.
        ShapeInfoPanel info = new ShapeInfoPanel(oval);
        JOptionPane pane = new JOptionPane(info, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION);
        info.script.doClick();
        check(info.scriptRequested && Integer.valueOf(JOptionPane.CLOSED_OPTION).equals(pane.getValue()), "Script… closes Shape Info");

        // Find in Stack searches shape scripts.
        var found = ScriptEditor.findInStack(frame.stack, "mouseDoubleClick", false);
        check(!found.isEmpty() && found.get(0).object == oval, "find in stack covers shape scripts");
    }

    public static void main(String[] args) throws Exception {
        java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
        TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
        try {
            // Mouse events are dispatched on the EDT, where the queued messages are then run as the interpreter thread would.
            SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
            // The script editor opens on a later EDT turn (ScriptEditor.openScriptEditor).
            flushEvents();
            SwingUtilities.invokeAndWait(() -> {
                OShape oval = PCARD.pc.stack.curCard.shapeList.get(0);
                ScriptArea area = ScriptEditor.areaFor(oval);
                check(area != null && area.getText().startsWith("on mouseDown"), "Command-Option-click opens the shape's script");
            });
            System.out.println("Shape script tests passed (" + checks + " checks).");
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        } finally {
            SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
        }
        System.exit(0);
    }
}
