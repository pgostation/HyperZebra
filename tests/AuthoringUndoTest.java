import java.util.ArrayList;
import java.util.Arrays;
import javax.swing.SwingUtilities;

/** Multi-step authoring, including mixed part order and non-shared background content. */
public class AuthoringUndoTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    static OCard setup(OStack stack) {
        OCard card = new OCard(stack);
        card.id = 1;
        card.bg = new OBackground(stack);
        card.bg.id = card.bgid = 10;
        stack.bgCacheList.add(card.bg);
        stack.curCard = card;
        stack.authoringUndo.context(card);
        return card;
    }
    static void add(OCardBase owner, OObject part) {
        owner.partsList.add(part);
        if (part instanceof OButton) owner.btnList.add((OButton) part);
        else owner.fldList.add((OField) part);
    }
    static void edit(AuthoringUndo h, Runnable change) {
        AuthoringUndo.Snapshot before = h.snapshot();
        change.run();
        h.record(before);
    }
    static void testModel() {
        OStack stack = new OStack(null);
        OCard card = setup(stack);
        AuthoringUndo h = stack.authoringUndo;
        OButton b = new OButton(card, 1);
        OField f = new OField(card, 2);
        add(card, b); add(card, f);
        b.left = 10; f.width = 100;
        edit(h, () -> b.left = 30);
        edit(h, () -> f.width = 160);
        edit(h, () -> { b.name = "Changed"; b.style = 5; });
        for (int repeat = 0; repeat < 3; repeat++) {
            check(h.restore(false) && b.name.equals("") && b.style == 0, "undo properties");
            check(h.restore(false) && f.width == 100, "undo field size");
            check(h.restore(false) && b.left == 10, "undo button move");
            check(!h.restore(false), "empty undo is safe");
            check(h.restore(true) && b.left == 30, "redo move");
            check(h.restore(true) && f.width == 160, "redo size");
            check(h.restore(true) && b.name.equals("Changed") && b.style == 5, "redo properties");
            check(!h.restore(true), "empty redo is safe");
        }
        h.restore(false);
        edit(h, () -> {});
        check(h.canRedo(), "no-op preserves redo");
        edit(h, () -> b.top = 9);
        // walk2D's ground (PATHFINDING-2D-SPEC-ja.md §4.1): obstacle of any part, walkable of a shape
        OShape floor = OShape.create(card, 77, "ellipse");
        card.shapeList.add(floor);
        edit(h, () -> { b.obstacle = f.obstacle = floor.obstacle = true; floor.walkable = true; });
        check(h.restore(false) && !b.obstacle && !f.obstacle && !floor.obstacle && !floor.walkable, "undo obstacle and walkable");
        check(h.restore(true) && b.obstacle && f.obstacle && floor.obstacle && floor.walkable, "redo obstacle and walkable");
        check(h.restore(false), "taken back again");
        edit(h, () -> b.top = 10);
        check(!h.canRedo(), "new edit clears redo");
        edit(h, () -> java.util.Collections.swap(card.partsList, 0, 1));
        check(h.restore(false) && card.partsList.get(0) == b, "undo mixed order");
        check(h.restore(true) && card.partsList.get(0) == f, "redo mixed order");
        OButton created = new OButton(card, 3);
        edit(h, () -> add(card, created));
        edit(h, () -> created.name = "Created");
        check(h.restore(false) && created.name.equals(""), "undo new part edit");
        check(h.restore(false) && !card.partsList.contains(created) && !card.btnList.contains(created), "undo creation updates both lists");
        check(h.restore(true) && card.partsList.contains(created), "redo creation");
        check(h.restore(true) && created.name.equals("Created"), "redo new part edit keeps identity");
        f.styleList = new ArrayList<>(Arrays.asList(new styleClass(0, 4)));
        edit(h, () -> f.styleList.get(0).styleId = 9);
        h.restore(false);
        check(f.styleList.get(0).styleId == 4, "style runs copied deeply");
        f.styleList.get(0).styleId = 20;
        h.restore(true);
        check(f.styleList.get(0).styleId == 9, "restored lists do not alias snapshots");
        check(card.changed, "edits and undo mark owner dirty");

        OField bgf = new OField(card.bg, 7);
        OButton bgb = new OButton(card.bg, 8);
        add(card.bg, bgf); add(card.bg, bgb);
        OCard second = new OCard(stack); second.bgid = card.bgid;
        for (OCard cd : Arrays.asList(card, second)) {
            OBgFieldData data = new OBgFieldData(cd, 7);
            data.text = cd == card ? "first" : "second";
            data.styleList = new ArrayList<>(Arrays.asList(new styleClass(0, 2)));
            cd.bgfldList.add(data);
            OBgButtonData hilite = new OBgButtonData(cd, 8);
            hilite.check_hilite = cd == card;
            cd.bgbtnList.add(hilite);
        }
        edit(h, () -> {
            card.bg.partsList.clear(); card.bg.fldList.clear(); card.bg.btnList.clear();
            card.bgfldList.clear(); second.bgfldList.clear();
            card.bgbtnList.clear(); second.bgbtnList.clear();
        });
        for (int repeat = 0; repeat < 3; repeat++) {
            check(h.restore(false) && card.bg.partsList.size() == 2, "restore deleted background parts");
            check(card.bgfldList.get(0).text.equals("first") && second.bgfldList.get(0).text.equals("second"), "restore per-card text");
            check(card.bgbtnList.get(0).check_hilite && !second.bgbtnList.get(0).check_hilite, "restore per-card hilite");
            check(h.restore(true) && second.bgfldList.isEmpty() && card.bg.partsList.isEmpty(), "redo background deletion");
        }
        h.context(second);
        check(!h.canUndo() && !h.canRedo(), "card context does not undo a different card");
        h.context(card);
        for (int i = 0; i < 105; i++) edit(h, () -> b.left++);
        int count = 0;
        while (h.restore(false)) count++;
        check(count == 100, "bounded multi-step history");
    }
    static boolean hasBrowseListeners(OStack stack, OButton b, OField f) {
        javax.swing.AbstractButton c = (javax.swing.AbstractButton) b.getComponent();
        return Arrays.asList(c.getActionListeners()).contains(stack.GUI_btn)
            || Arrays.asList(c.getMouseListeners()).contains(stack.GUI_btn)
            || Arrays.asList(f.fld.getMouseListeners()).contains(stack.GUI_fld);
    }
    static void testUI() throws Exception {
        PCARD frame = new PCARD();
        PCARD.pc = frame;
        frame.intl = new International("English");
        frame.mainPane = new MyPanel(frame);
        frame.stack = new OStack(frame);
        frame.stack.createdByVersion = "2.4";
        frame.stack.file = java.nio.file.Files.createTempDirectory("authoring-undo-test").resolve("_stack.xml").toFile();
        OCard card = setup(frame.stack);
        frame.stack.width = 320; frame.stack.height = 240;
        frame.menu = new GMenu(frame, 0);
        frame.setJMenuBar(new javax.swing.JMenuBar());
        GMenu.menuUpdate(frame.menu.mb);
        OButton b = new OButton(card, 1);
        OField f = new OField(card, 2);
        b.width = 80; b.height = 24; f.width = 100; f.height = 40;
        add(card, b); add(card, f);
        try {
            // Browse -> button tool the way ChangeTool does it (the tool is set first): a click with the button tool
            // selects the button and sends no mouseUp, so the browse listeners must come off; also after a card rebuild
            OCard.reloadCurrentCard();
            check(hasBrowseListeners(frame.stack, b, f), "browse tool parts have browse listeners");
            AuthTool.tool = new ButtonTool();
            GUI.removeAllListener();
            ButtonGUI.gui.addListenerToParts();
            check(!hasBrowseListeners(frame.stack, b, f), "button tool removes the browse listeners");
            OCard.reloadCurrentCard();
            check(!hasBrowseListeners(frame.stack, b, f), "rebuilt parts under the button tool get no browse listeners");
            ButtonGUI.gui.tgtOBtn = b; ButtonGUI.gui.target = b.getComponent();
            GUI.key[3] = 1;
            ButtonGUI.gui.keyDown(); ButtonGUI.gui.keyDown(); ButtonGUI.gui.keyDown();
            GUI.key[3] = 0;
            check(b.left == 3, "three keyboard moves");
            check(GMenu.searchMenuItem(frame.menu.mb, "Edit", "Undo").isEnabled(), "model menu enabled");
            GMenuBrowse.doMenu("Undo", "Edit");
            GMenuBrowse.doMenu("Undo", "Edit");
            check(b.left == 1 && ButtonGUI.gui.target == b.getComponent(), "menu undo and live selection");
            GMenuBrowse.doMenu("Redo", "Edit");
            GMenuBrowse.doMenu("Redo", "Edit");
            check(b.left == 3, "menu redo twice");
            // Inspector changes must be separate undo steps even when a reload replaces widgets.
            AuthDialog.object = b;
            javax.swing.JCheckBox show = new javax.swing.JCheckBox();
            show.setSelected(false);
            new AuthDialog.AuthButtonListener().actionPerformed(new java.awt.event.ActionEvent(show, 0, "Show Name"));
            javax.swing.JComboBox<String> style = new javax.swing.JComboBox<>(new String[]{"Standard", "Transparent", "Opaque", "Rectangle"});
            style.setName("style"); style.setSelectedIndex(3);
            new AuthDialog.AuthButtonListener().actionPerformed(new java.awt.event.ActionEvent(style, 0, "comboBoxChanged"));
            GMenuBrowse.doMenu("Undo"); GMenuBrowse.doMenu("Undo");
            check(b.showName && b.style == 0, "inspector undo twice");
            GMenuBrowse.doMenu("Redo"); GMenuBrowse.doMenu("Redo");
            check(!b.showName && b.style == 3, "inspector redo twice");
            GMenuBrowse.doMenu("Delete Button");
            check(card.btnList.isEmpty(), "menu deletion");
            GMenuBrowse.doMenu("Undo");
            check(card.btnList.get(0) == b && b.getComponent() != null, "deleted button rebuilt");
            GMenuBrowse.doMenu("Redo");
            check(card.btnList.isEmpty(), "redo deletion");
            AuthTool.tool = new FieldTool();
            OCard.reloadCurrentCard();
            FieldGUI.gui.tgtOFld = f; FieldGUI.gui.target = f.getComponent();
            GUI.key[14] = 1; GUI.key[3] = 1;
            FieldGUI.gui.keyDown(); FieldGUI.gui.keyDown();
            GUI.key[14] = GUI.key[3] = 0;
            check(f.width == 102, "field keyboard resize");
            GMenuBrowse.doMenu("Undo"); GMenuBrowse.doMenu("Undo");
            check(f.width == 100 && FieldGUI.gui.target == f.getComponent(), "field resize undo twice");
            GMenuBrowse.doMenu("Redo"); GMenuBrowse.doMenu("Redo");
            check(f.width == 102, "field resize redo twice");
            FieldGUI.gui.dragBefore = AuthoringUndo.capture();
            FieldGUI.gui.target.setBounds(10, 20, 120, 50);
            FieldGUI.gui.target.setBounds(30, 40, 140, 60);
            FieldGUI.gui.mouseReleased(new java.awt.event.MouseEvent(FieldGUI.gui.target,
                java.awt.event.MouseEvent.MOUSE_RELEASED, 0, 0, 1, 1, 1, false));
            check(f.left == 30 && f.width == 140, "drag commits final geometry");
            GMenuBrowse.doMenu("Undo");
            check(f.left == 0 && f.width == 102, "whole drag undone in one step");
            GMenuBrowse.doMenu("Redo");
            check(f.left == 30 && f.width == 140, "drag redo");
            OField background = new OField(card.bg, 7);
            background.width = 100; background.height = 40;
            add(card.bg, background);
            OBgFieldData data = new OBgFieldData(card, 7);
            data.text = "Card-specific text";
            card.bgfldList.add(data);
            HZ.editBackground = true;
            OCard.reloadCurrentCard();
            FieldGUI.gui.tgtOFld = background;
            FieldGUI.gui.target = background.getComponent();
            GUI.key[20] = 1;
            FieldGUI.gui.keyDown();
            GUI.key[20] = 0;
            check(card.bg.fldList.isEmpty() && card.bgfldList.isEmpty(), "keyboard deletion cleans background data");
            for (int repeat = 0; repeat < 3; repeat++) {
                GMenuBrowse.doMenu("Undo");
                check(card.bg.fldList.get(0) == background && background.getText().equals("Card-specific text"), "background text survives UI rebuild");
                check(FieldGUI.gui.target == background.getComponent(), "undo deletion restores selection");
                GMenuBrowse.doMenu("Redo");
                check(card.bg.fldList.isEmpty() && card.bgfldList.isEmpty(), "background deletion redo");
            }
        } finally {
            Arrays.fill(GUI.key, 0);
            AuthTool.tool = null;
            HZ.editBackground = false;
            frame.dispose();
            PCARD.pc = null;
        }
    }
    /** New Button/New Field from the user's menu go where they hide no part; scripts get HyperCard's centre. */
    /** Typing a name in an info window or the inspector: the keystrokes in a row in one field are one step to undo, also
     *  through an empty name on the way; another field, or the field left, starts a new step. */
    static void testTyping() {
        OStack stack = new OStack(null);
        OCard card = setup(stack);
        AuthoringUndo h = stack.authoringUndo;
        OButton b = new OButton(card, 1);
        add(card, b);
        b.name = "Old";
        Object field = new Object(), other = new Object();
        for (String typed : new String[]{"Ol", "O", "", "N", "Ne", "New"}) {
            AuthoringUndo.Snapshot before = h.snapshot();
            b.name = typed;
            h.record(before, field);
        }
        check(h.restore(false) && b.name.equals("Old"), "one undo brings the name from before the typing back: " + b.name);
        check(!h.restore(false), "the typing was one step");
        check(h.restore(true) && b.name.equals("New"), "redo gives the typed name");
        AuthoringUndo.Snapshot before = h.snapshot();
        b.name = "New2";
        h.record(before, field);
        check(h.restore(false) && b.name.equals("New"), "typing after an undo/redo is a step of its own");
        h.restore(true);
        before = h.snapshot();
        b.style = 3;
        h.record(before, other);
        before = h.snapshot();
        b.name = "New23";
        h.record(before, field);
        check(h.restore(false) && b.name.equals("New2") && b.style == 3, "another field in between starts a new step");
        before = h.snapshot();
        b.name = "New2x";
        h.record(before, field);
        before = h.snapshot();
        b.name = "New2";
        h.record(before, field);
        check(h.restore(false) && b.style == 0, "typed back to what it was: no step of its own");
    }

    static void testNewPartPlace() {
        OStack stack = new OStack(null);
        stack.width = 512; stack.height = 342;
        OCard card = setup(stack);
        OButton old = new OButton(card, 1);
        old.left = 192; old.top = 155; old.width = 128; old.height = 32; // where a new button goes in HyperCard
        add(card, old);
        OField bgField = new OField(card.bg, 2);
        bgField.left = 100; bgField.top = 100; bgField.width = 40; bgField.height = 140;
        add(card.bg, bgField);
        OButton fresh = new OButton(card, 3);
        add(card, fresh);
        TTalk.newPartApart = false;
        java.awt.Point centre = TTalk.newPartPlace(stack, fresh, 128, 32);
        check(centre.x == 192 && centre.y == 155, "a script's create button is centred as in HyperCard");
        TTalk.newPartApart = true;
        try {
            java.awt.Point p = TTalk.newPartPlace(stack, fresh, 128, 32);
            java.awt.Rectangle r = new java.awt.Rectangle(p.x, p.y, 128, 32);
            check(!r.intersects(new java.awt.Rectangle(old.left, old.top, old.width, old.height)), "the new button does not cover the old one: " + r);
            check(!r.intersects(new java.awt.Rectangle(bgField.left, bgField.top, bgField.width, bgField.height)), "nor a background part: " + r);
            check(r.x >= 0 && r.y >= 0 && r.getMaxX() <= 512 && r.getMaxY() <= 342, "inside the card: " + r);
            check(Math.abs(p.x - 192) <= 64 && Math.abs(p.y - 155) <= 64, "near the centre: " + r);
            old.setVisible(false);
            java.awt.Point hidden = TTalk.newPartPlace(stack, fresh, 128, 32);
            check(hidden.x == 192 && hidden.y == 155, "a hidden part does not take the centre");
        } finally { TTalk.newPartApart = false; }
    }

    /** The card's 3D space: a node added and an emitter's settings (PARTICLE-3D-SPEC-ja.md) are undone and redone */
    static void testScene3D() throws Exception {
        OStack stack = new OStack(null);
        OCard card = setup(stack);
        AuthoringUndo h = stack.authoringUndo;
        Scene3DPart world = Scene3DWorld.of(card, true);
        ONode3D fire = world.addNode(ONode3D.EMITTER, "Fire");
        edit(h, () -> { try { fire.setProperty("emitrate", "99"); fire.setProperty("wind", "1,0,0"); } catch (xTalkException e) { throw new RuntimeException(e); } });
        edit(h, () -> world.addNode(ONode3D.MODEL, "Box"));
        check(Scene3DWorld.of(card, false).find(ONode3D.MODEL, "Box", false) != null, "the box is there");
        check(h.restore(false) && Scene3DWorld.of(card, false).find(ONode3D.MODEL, "Box", false) == null, "undo the added box");
        ONode3D back = Scene3DWorld.of(card, false).find(ONode3D.EMITTER, "Fire", false);
        check(back != null && back.emitter.emitRate == 99, "the emitter as it was after its settings");
        check(h.restore(false), "undo the settings");
        back = Scene3DWorld.of(card, false).find(ONode3D.EMITTER, "Fire", false);
        check(back != null && back.emitter.emitRate == 20 && back.emitter.wind == null, "the settings undone: " + back.emitter.emitRate);
        check(Scene3DWorld.of(card, false).world, "still the card's own 3D space");
        check(h.restore(true), "redo");
        back = Scene3DWorld.of(card, false).find(ONode3D.EMITTER, "Fire", false);
        check(back.emitter.emitRate == 99 && back.emitter.property("wind").equals("1,0,0"), "the settings redone");
    }

    public static void main(String[] args) throws Exception {
        try {
            testModel();
            testScene3D();
            testTyping();
            testNewPartPlace();
            if (!java.awt.GraphicsEnvironment.isHeadless()) SwingUtilities.invokeAndWait(() -> {
                try { testUI(); } catch (Exception e) { throw new RuntimeException(e); }
            });
            System.out.println("Authoring undo regression tests passed.");
            System.exit(0);
        } catch (Throwable t) { t.printStackTrace(); System.exit(1); }
    }
}
