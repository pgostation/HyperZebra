/**
 * The editor's side of the authoring Undo (AuthoringUndo, the history): Undo and Redo from the Edit menu, the widgets built
 * again and the selection taken back after a step, the menu items, the part a snapshot keeps as selected.
 */
final class AuthoringUndoView {
    private AuthoringUndoView() {}

    static void perform(boolean forward) {
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
            try { javax.swing.SwingUtilities.invokeAndWait(() -> perform(forward)); }
            catch (Exception e) { throw new IllegalStateException(e); }
            return;
        }
        AuthoringUndo h = AuthoringUndo.current();
        if (h == null || ButtonGUI.gui.isMouseDown || FieldGUI.gui.isMouseDown
            || (AuthTool.tool instanceof ShapeTool tool && tool.dragging()) || Scene3DCardEdit.dragging()) return;
        // the card's 3D editing goes on over the space as the step makes it again (its nodes are new objects then)
        Scene3DCardEdit.Paused editing3D = Scene3DCardEdit.pauseForUndo();
        try { restore(h, forward); }
        finally { Scene3DCardEdit.resumeAfterUndo(editing3D); }
        updateMenus();
    }

    private static void restore(AuthoringUndo h, boolean forward) {
        OStack stack = PCARD.pc.stack;
        Object look = stack == null ? null : stack.look3D;
        String name = stack == null ? null : stack.name;
        int width = stack == null ? 0 : stack.width, height = stack == null ? 0 : stack.height;
        if (h.restore(forward)) {
            // the stack's 3D look (Objects ▸ 3D Look…): the card's 3D drawn with it, the window showing it
            if (stack != null && stack.look3D != look) { Scene3DLook.redraw(stack); Look3DWindow.lookRestored(); }
            // the stack's size (Stack Info ▸ Size…): the window shows the whole card at the size taken back
            if (stack != null && (stack.width != width || stack.height != height)) { stack.windowNominal = null; PCARD.pc.setNewBounds(); }
            // the stack's name (Stack Info): its file has it too
            if (stack != null && !java.util.Objects.equals(stack.name, name)) StackRename.follow(stack, name);
            if (h.lastWasStep) { PCARD.pc.mainPane.repaint(); return; } // (cells: drawn again where they changed)
            refresh(h.restoredSelection);
            SpriteWindow.refresh();
        }
    }

    /**
     * The card's widgets built again after its parts changed (an Undo step; an AI assistant's change over the live link,
     * LiveLinkTools): the selection kept where its part is still there ({@code selected} first: the part to select), the info
     * window made again for its object (its values, its list of parts) or closed when that went.
     */
    static void refresh(OObject selected) {
        OButton button = selected instanceof OButton ? (OButton) selected : ButtonGUI.gui.tgtOBtn;
        OField field = selected instanceof OField ? (OField) selected : FieldGUI.gui.tgtOFld;
        OCard.reloadCurrentCard();
        ButtonGUI.gui.tgtOBtn = AuthoringUndo.attached(button) ? button : null;
        ButtonGUI.gui.target = AuthoringUndo.attached(button) ? button.getComponent() : null;
        FieldGUI.gui.tgtOFld = AuthoringUndo.attached(field) ? field : null;
        FieldGUI.gui.target = AuthoringUndo.attached(field) ? field.getComponent() : null;
		if(selected instanceof OShape && AuthoringUndo.attached(selected))ShapeEditor.selected=(OShape)selected;
		else if(!AuthoringUndo.attached(ShapeEditor.selected))ShapeEditor.selected=null;
		ShapeTool.refresh();
        if (AuthDialog.authDialog != null) {
            OObject object = AuthDialog.object;
            if (AuthoringUndo.attached(object) || object != null && object == PCARD.pc.stack || object instanceof OCardBase && stillThere((OCardBase) object))
                AuthDialog.openAuthDialog(PCARD.pc, object.objectType, object);
            else { AuthDialog.authDialog.dispose(); AuthDialog.authDialog = null; }
        }
        PCARD.pc.mainPane.repaint();
    }

    /** A card or background (an info window's object) is still in the stack shown, or the stack itself */
    private static boolean stillThere(OCardBase o) {
        OStack st = PCARD.pc.stack;
        if (st == null) return false;
        if (o instanceof OCard) return o.stack == st && st.cardIdList.contains(o.id);
        if (o instanceof OBackground) { for (OBackground b : st.bgCacheList) if (b == o) return true; return false; }
        return false;
    }

    static void updateMenus() {
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) { javax.swing.SwingUtilities.invokeLater(AuthoringUndoView::updateMenus); return; } //(a script's edit)
        AuthoringUndo h = AuthoringUndo.current();
        if (PCARD.pc == null || PCARD.pc.getJMenuBar() == null) return;
        GMenu.changeEnabled("Edit", "Undo", h != null && h.canUndo());
        GMenu.changeEnabled("Edit", "Redo", h != null && h.canRedo());
        if (PCARD.pc.menu != null) {
            javax.swing.JMenuItem undoItem = GMenu.searchMenuItem(PCARD.pc.menu.mb, "Edit", "Undo");
            javax.swing.JMenuItem redoItem = GMenu.searchMenuItem(PCARD.pc.menu.mb, "Edit", "Redo");
            if (undoItem != null) undoItem.setEnabled(h != null && h.canUndo());
            if (redoItem != null) redoItem.setEnabled(h != null && h.canRedo());
        }
    }

    /** An arrow, Delete or Command-+/- key is down in the editor (an edit by keys, one step) */
    static boolean editKeyDown() {
        return GUI.key[20] > 0 || GUI.key[21] > 0 || GUI.key[0] > 0 || GUI.key[1] > 0
            || GUI.key[2] > 0 || GUI.key[3] > 0
            || (GUI.key[14] > 0 && (GUI.key['+'] > 0 || GUI.key['-'] > 0));
    }

    /** The part selected in the editor now (the shape, button or field tool's) */
    static OObject selection() {
        return ShapeTool.active() ? ShapeEditor.selected : AuthTool.tool instanceof ButtonTool ? ButtonGUI.gui.tgtOBtn
            : AuthTool.tool instanceof FieldTool ? FieldGUI.gui.tgtOFld : null;
    }
}
