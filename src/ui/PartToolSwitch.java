import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import javax.swing.SwingUtilities;

/**
 * Part tools that follow the click (a setting, on at first: PCARD.autoPartTool). While the button, field or shape tool is
 * chosen, a plain press on a part of another kind chooses that part's tool and selects the part with the same press; the tool
 * palette shows the new tool. The part taken is the front one of those that can be selected there (card over background,
 * then the stacking the buttons, fields and shapes share); a part behind it is chosen from the info window's part list.
 * Command/Control (make a part) and Option (drag a copy) presses stay with the chosen tool, and the browse and paint tools
 * never switch: their clicks use the card and paint.
 * <p>
 * A press with a part tool where no part is but the card's 3D space shows a node chooses that node to edit (the 3D editor,
 * Objects ▸ Edit 3D Space, starts with it chosen: 3D-BASIC-SPEC-ja.md §10), as HyperCard's tools take what is clicked; a part
 * put in the 3D space is selected with its own tool. This follows the click whatever the setting.
 */
final class PartToolSwitch {
	private PartToolSwitch() {}

	/** "button", "field" or "shape": the part tool chosen, or null. */
	static String toolKind() {
		if (AuthTool.tool instanceof ButtonTool) return "button";
		if (AuthTool.tool instanceof FieldTool) return "field";
		if (AuthTool.tool instanceof ShapeTool) return "shape";
		return null;
	}

	/** The tool name ChangeTool takes for a part's kind. */
	static String toolName(OObject part) {
		return part instanceof OButton ? "Button" : part instanceof OField ? "Field" : part instanceof OShape ? "Shape" : null;
	}

	/** The layers whose parts can be selected now: the card's (not while the background is edited) over the background's. */
	static ArrayList<OCardBase> layers() {
		ArrayList<OCardBase> layers = new ArrayList<OCardBase>();
		OStack st = PCARD.pc != null ? PCARD.pc.stack : null;
		if (st == null || st.curCard == null) return layers;
		if (!HZ.editBackground) layers.add(st.curCard);
		if (st.curCard.bg != null) layers.add(st.curCard.bg);
		return layers;
	}

	/**
	 * The front part that can be selected at a card point (logical coordinates): a shown button or field whose rectangle holds
	 * the point, or a shape where it paints (as a browse click finds it); a shape shown only while shapes are edited does not count.
	 */
	static OObject frontmostAt(int x, int y) {
		for (OCardBase layer : layers()) {
			ArrayList<OObject> order = layer.stacking();
			for (int i = order.size() - 1; i >= 0; i--) {
				OObject p = order.get(i);
				if (p instanceof OShape s) { if (s.hitsCard(x, y)) return s; continue; }
				if (!(p instanceof OButton) && !(p instanceof OField)) continue;
				if (p.isShown() && x >= p.left && y >= p.top && x < p.left + p.width && y < p.top + p.height) return p;
			}
		}
		return null;
	}

	/**
	 * A press with a part tool: when the setting is on and the front part there is of another kind, its tool is chosen and
	 * the part selected, and true is returned (the caller drops the press). A button or field takes the press as if it had
	 * been clicked with its own tool, so a drag goes on moving it; a shape is selected.
	 */
	static boolean redirect(MouseEvent e) {
		if (e.getID() != MouseEvent.MOUSE_PRESSED || !SwingUtilities.isLeftMouseButton(e)) return false;
		int mods = e.getModifiersEx();
		if ((mods & (InputEvent.META_DOWN_MASK | InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK)) != 0) return false;
		String kind = toolKind();
		if (kind == null || PCARD.pc.mainPane == null || !(e.getSource() instanceof Component source)) return false;
		Point at = SwingUtilities.convertPoint(source, e.getPoint(), PCARD.pc.mainPane);
		int x = PCARD.toLogical(at.x), y = PCARD.toLogical(at.y);
		OObject part = frontmostAt(x, y);
		if (part == null) return choose3D(x, y, kind);
		if (!PCARD.autoPartTool || part.objectType.equals(kind)) return false;
		if (!TBButtonListener.ChangeTool(toolName(part), null)) return false;
		if (part instanceof OShape shape) {
			ShapeTool.select(shape);
			AuthDialog.followSelection(shape);
			return true;
		}
		Component view = view(part);
		if (view == null || view.getParent() == null) { select(part); return true; }
		// the same press, given to the part's tool as if the part had been clicked with it (straight to the tool: the field
		// tool disables the field components it shows, and a disabled component may not get the events)
		MouseEvent press = SwingUtilities.convertMouseEvent(source, e, view);
		if (part instanceof OButton) ButtonGUI.gui.mousePressed(press); else FieldGUI.gui.mousePressed(press);
		endWithRelease(part, view);
		return true;
	}

	/**
	 * A press with a part tool on no part: the node of the card's 3D space under it chosen in the 3D editor, or a part put in
	 * the space selected with its tool. False when the 3D space has nothing there (the tool takes the press as before).
	 */
	static boolean choose3D(int x, int y, String kind) {
		OStack st = PCARD.pc != null ? PCARD.pc.stack : null;
		if (st == null || st.curCard == null) return false;
		OObject hit = Scene3DWorld.targetAt(st.curCard, x, y);
		if (hit instanceof ONode3D node) {
			// (while the background is edited, only its own nodes: the card's are not in the space being edited)
			Scene3DPart in = node.part();
			if (HZ.editBackground && (in == null || !(in.shape.parent instanceof OBackground))) return false;
			// (the whole model the part hit is in, as the 3D tool's click: Scene3DEditor.clicked)
			Scene3DCardEdit.start(Scene3DEditor.clicked(node, null)); // (it chooses Browse itself: the part tools' frames and clicks are not over it)
			return true;
		}
		if (hit == null || hit.place3d == null || toolName(hit) == null) return false;
		if (HZ.editBackground && !(hit.parent instanceof OBackground)) return false;
		if (!hit.objectType.equals(kind) && !TBButtonListener.ChangeTool(toolName(hit), null)) return false;
		if (hit instanceof OShape shape) { ShapeTool.select(shape); AuthDialog.followSelection(shape); }
		else select(hit);
		return true;
	}

	/** The tool's gui that takes the part's press, and whether it still holds a press (it moves the part until a release). */
	private static boolean held(OObject part) {
		return part instanceof OButton ? ButtonGUI.gui.isMouseDown : FieldGUI.gui.isMouseDown;
	}

	/**
	 * The tool that took the press moves the part with the pointer until it gets a release. The release goes to the
	 * component that was pressed, which may be gone (the shape tool's canvas, a field the field tool replaced) or no longer
	 * take events (a field the field tool disabled): then a tap became a drag. So the first release in the window ends the
	 * press - after it was delivered, only when the tool did not get it itself.
	 */
	private static void endWithRelease(OObject part, Component view) {
		Toolkit toolkit = Toolkit.getDefaultToolkit();
		AWTEventListener[] self = new AWTEventListener[1];
		self[0] = event -> {
			if (event.getID() != MouseEvent.MOUSE_RELEASED || !(event instanceof MouseEvent m)) return;
			toolkit.removeAWTEventListener(self[0]);
			if (!(m.getSource() instanceof Component from)) return;
			MouseEvent release = SwingUtilities.convertMouseEvent(from, m, view);
			SwingUtilities.invokeLater(() -> {
				if (!held(part)) return; // the tool had its release
				if (part instanceof OButton) ButtonGUI.gui.mouseReleased(release); else FieldGUI.gui.mouseReleased(release);
			});
		};
		toolkit.addAWTEventListener(self[0], AWTEvent.MOUSE_EVENT_MASK);
	}

	/** Selects a button or field with its tool, the selection frame round it (no press: a list selection, a hidden part). */
	static void select(OObject part) {
		Component view = view(part);
		if (part instanceof OButton b) {
			ButtonGUI.gui.tgtOBtn = b;
			ButtonGUI.gui.target = view != null && part.isShown() ? view : null;
		} else if (part instanceof OField f) {
			FieldGUI.gui.tgtOFld = f;
			FieldGUI.gui.target = view != null && part.isShown() ? view : null;
		}
		ButtonGUI.drawSelectBorder(view);
	}

	/** The component that shows a button or field on the card, or null. */
	static Component view(OObject part) {
		return part instanceof OButton b ? b.getComponent() : part instanceof OField f ? f.getComponent() : null;
	}

}
