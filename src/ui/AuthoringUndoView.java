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
            || (AuthTool.tool instanceof ShapeTool tool && tool.dragging())) return;
        if (h.restore(forward)) {
            if (h.lastWasStep) { PCARD.pc.mainPane.repaint(); updateMenus(); return; } // (cells: drawn again where they changed)
            // Rebuild widgets and reconnect selection to the surviving model objects.
            OButton button = h.restoredSelection instanceof OButton ? (OButton) h.restoredSelection : ButtonGUI.gui.tgtOBtn;
            OField field = h.restoredSelection instanceof OField ? (OField) h.restoredSelection : FieldGUI.gui.tgtOFld;
            OCard.reloadCurrentCard();
            ButtonGUI.gui.tgtOBtn = AuthoringUndo.attached(button) ? button : null;
            ButtonGUI.gui.target = AuthoringUndo.attached(button) ? button.getComponent() : null;
            FieldGUI.gui.tgtOFld = AuthoringUndo.attached(field) ? field : null;
            FieldGUI.gui.target = AuthoringUndo.attached(field) ? field.getComponent() : null;
			if(h.restoredSelection instanceof OShape && AuthoringUndo.attached(h.restoredSelection))ShapeEditor.selected=(OShape)h.restoredSelection;
			else if(!AuthoringUndo.attached(ShapeEditor.selected))ShapeEditor.selected=null;
			ShapeTool.refresh();
            if (AuthDialog.authDialog != null) {
                OObject object = AuthDialog.object;
                if (AuthoringUndo.attached(object)) AuthDialog.openAuthDialog(PCARD.pc, object.objectType, object);
                else { AuthDialog.authDialog.dispose(); AuthDialog.authDialog = null; }
            }
            PCARD.pc.mainPane.repaint();
        }
        updateMenus();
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
