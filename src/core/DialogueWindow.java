import java.awt.Color;
import java.util.ArrayList;

/**
 * The window a dialogue is shown in, made ready (Objects &gt; New Dialogue Window, create dialogue window; DIALOGUE-SPEC-ja.md
 * §3.4): a panel named Dialogue with a white box at the bottom of the card, the fields Text and Name, the mark Next, four
 * choice buttons over it and, beside them on the box's left end, the button Face, which shows the icon named as the speaker
 * (none: nothing). It is the author's from then on: moved, coloured, its parts taken out or (Choice 5 … 8) copied.
 */
final class DialogueWindow {
	private DialogueWindow() {}

	static final int CHOICES = 4;

	/** A panel of that name (null: Dialogue) on a card or background, sized for the card */
	static OPanel make(OCardBase owner, String name) throws xTalkException {
		OStack st = owner.stack;
		if (st.cantModify || owner instanceof OCard c && c.cantModify || owner instanceof OBackground b && b.cantModify) throw new xTalkException("Can't modify this stack.");
		String panelName = name == null || name.isBlank() ? Dialogues.PANEL : name.strip();
		if (owner.panelNamed(panelName) != null) throw new xTalkException("There is already a panel named {0} on {1}", panelName, owner.getShortName());
		OPanel panel = owner.newPanel(panelName);
		int w = st.width, h = st.height, margin = Math.max(6, Math.min(w, h) / 40);
		// the text's size goes with the card: 14 on HyperCard's 512 x 342, 20 on 640 x 480, at most 32
		int size = Math.max(12, Math.min(32, h / 24)), line = size * 3 / 2;
		int boxH = Math.min(h / 2, line * 3 + size * 2), top = h - margin - boxH, inner = Math.max(6, size * 2 / 3), nameH = line;

		OShape box = OShape.create(owner, freeShapeId(owner), "rectangle");
		box.name = "Window";
		box.left = margin; box.top = top; box.width = w - 2 * margin; box.height = boxH;
		box.roundRadius = size / 2f;
		box.fillColor = Color.WHITE;
		box.strokeColor = new Color(0x40, 0x44, 0x50);
		box.strokeWidth = 2;
		box.panelId = panel.id;
		// (under the fields and buttons made next, over what the card has)
		owner.addShapeOnTop(box);

		field(owner, panel, "Name", margin + inner, top + inner / 2, w / 2, nameH, size, true);
		OField text = field(owner, panel, "Text", margin + inner, top + inner / 2 + nameH, w - 2 * margin - 2 * inner, boxH - inner - nameH, size, false);
		text.textHeight = 0; // (as tall as the line needs: a line with ruby is taller)
		text.fixedLineHeight = false;
		OField next = field(owner, panel, "Next", w - margin - inner - size * 2, h - margin - line - 2, size * 2, line, size, false);
		next.setText("▼");
		next.textAlign = 1;
		int bw = Math.min(w - 4 * margin, Math.max(200, w / 2)), bh = line + 6, gap = 6, y = Math.max(margin, top - margin - CHOICES * (bh + gap));
		for (int i = 1; i <= CHOICES; i++) {
			OButton b = new OButton(owner, owner.newPartId());
			owner.partsList.add(b);
			owner.btnList.add(b);
			b.setRect((w - bw) / 2, y, (w + bw) / 2, y + bh);
			y += bh + gap;
			b.style = 5; // round rect
			b.setName("Choice " + i);
			b.showName = true;
			b.autoHilite = false; // (the dialogue shows which one is pointed at)
			b.textSize = size;
			b.panelId = panel.id;
		}
		// (in the room the choices leave at their side)
		int look = Math.min((w - bw) / 2 - margin - gap, top - 2 * margin);
		if (look >= 16) {
			OButton b = new OButton(owner, owner.newPartId());
			owner.partsList.add(b);
			owner.btnList.add(b);
			b.setRect(margin, top - look, margin + look, top);
			b.style = 1; // transparent
			b.setName("Face");
			b.showName = false;
			b.autoHilite = false;
			b.scaleIcon = true;
			b.panelId = panel.id;
		}
		owner.changed = true;
		st.changed = true;
		HZ.scriptEpoch++;
		return panel;
	}

	private static OField field(OCardBase owner, OPanel panel, String name, int left, int top, int width, int height, int size, boolean bold) {
		OField f = new OField(owner, owner.newPartId());
		owner.partsList.add(f);
		owner.fldList.add(f);
		f.setRect(left, top, left + width, top + height);
		f.style = 1; // transparent
		f.enabled = true; // (a field's enabled is its lockText)
		f.setName(name);
		f.textFont = "SansSerif";
		f.textSize = size;
		f.textHeight = size * 3 / 2;
		f.textStyle = bold ? java.awt.Font.BOLD : 0;
		f.panelId = panel.id;
		return f;
	}
	private static int freeShapeId(OCardBase owner) {
		int id = owner.newPartId();
		for (OShape s : new ArrayList<>(owner.shapeList)) id = Math.max(id, s.id + 1);
		return id;
	}
}
