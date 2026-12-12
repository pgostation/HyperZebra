import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.util.ArrayList;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;

/**
 * The left side of the info window: the card shown and its background, each with its buttons, fields and shapes in their
 * stacking order (front first), hidden ones too (grey). Choosing a row shows that part (or the card, the background) on the
 * right; with a part tool chosen the part is selected on the card as well, so its selection frame shows where it is.
 * The list can be folded away (PCARD.infoPartList) for the usual one-pane info window.
 */
final class PartNavigator {
	private PartNavigator() {}

	static final int WIDTH = 220;
	/** The list shown now (null while folded), repainted when a part's name or visibility changes on the right. */
	private static JList<Row> current;

	static void refreshLabels() { if (current != null) current.repaint(); }

	/** One row: a part, or the card / background heading its parts. */
	record Row(OObject object, boolean heading) {}

	/** The rows for the card shown: the card and its parts (front to back), then the background and its parts. */
	static ArrayList<Row> rows() {
		ArrayList<Row> rows = new ArrayList<Row>();
		OStack st = PCARD.pc != null ? PCARD.pc.stack : null;
		if (st == null || st.curCard == null) return rows;
		for (OCardBase layer : new OCardBase[] {st.curCard, st.curCard.bg}) {
			if (layer == null) continue;
			rows.add(new Row(layer, true));
			ArrayList<OObject> order = layer.stacking();
			for (int i = order.size() - 1; i >= 0; i--) rows.add(new Row(order.get(i), false));
			// its sprites (SPRITE-GAMELOOP-SPEC-ja.md §6), front to back: a row opens the Sprites window on it
			for (int i = layer.sprites.size() - 1; i >= 0; i--) rows.add(new Row(layer.sprites.get(i), false));
			// its particle emitters (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.4): a row opens the particle window on it
			for (int i = layer.emitters.size() - 1; i >= 0; i--) rows.add(new Row(layer.emitters.get(i), false));
			// its 3D space (3D-BASIC-SPEC-ja.md §10, 0.5): a heading, then its models, cameras and lights as a tree
			Scene3DPart world = Scene3DWorld.of(layer, false);
			if (world != null && !world.nodes.isEmpty()) {
				rows.add(new Row(world.shape, true));
				for (ONode3D n : world.nodes) if (n.parentNode() == null) addTree(rows, n, 0);
			}
		}
		return rows;
	}
	private static void addTree(ArrayList<Row> rows, ONode3D n, int depth) {
		if (depth > 32) return;
		rows.add(new Row(n, false));
		for (ONode3D c : n.children()) addTree(rows, c, depth + 1);
	}
	/** How deep a node is in its tree (its parent nodes) */
	private static int depth(OObject o) {
		int d = 0;
		if (o instanceof ONode3D n) for (ONode3D p = n.parentNode(); p != null && d < 32; p = p.parentNode()) d++;
		return d;
	}

	/** A part's line: its kind, name (or id) and, for a hidden one, that it is hidden. */
	static String label(Row row) {
		OObject o = row.object();
		if (row.heading() && o instanceof OShape) return International.t("3D space"); // (a card's or background's 3D space)
		if (o instanceof OSprite sp) {
			String name = sp.name == null ? "" : sp.name.trim();
			String text = International.t("Sprite") + (name.isEmpty() ? "  id " + sp.id : "  “" + name + "”");
			if (sp.spawned) text += "  (" + International.t("spawned") + ")";
			if (!sp.getVisible()) text += "  " + International.t("(hidden)");
			return text;
		}
		if (o instanceof OEmitter em) {
			String name = em.name == null ? "" : em.name.trim();
			String text = International.t("Emitter") + (name.isEmpty() ? "  id " + em.id : "  “" + name + "”");
			if (em.spawned) text += "  (" + International.t("spawned") + ")";
			if (!em.getVisible()) text += "  " + International.t("(hidden)");
			return text;
		}
		if (o instanceof ONode3D n) {
			String name = n.name == null ? "" : n.name.trim();
			String text = ONode3D.KIND_WORDS[n.kind] + (name.isEmpty() ? "  id " + n.id : "  “" + name + "”");
			if (!n.isShown()) text += "  " + International.t("(hidden)");
			return text;
		}
		if (row.heading()) {
			String scope = o instanceof OCard ? International.tc("shape", "Card") : International.tc("shape", "Background");
			String name = o.name == null ? "" : o.name.trim();
			return name.isEmpty() ? scope + "  id " + o.id : scope + "  “" + name + "”";
		}
		String kind = o instanceof OShape s ? ShapeInfoPanel.kindName(s.kind)
			: PCARD.pc.intl.getText(o instanceof OField ? "Field" : "Button");
		String name = o.name == null ? "" : o.name.replace('\r', ' ').replace('\n', ' ').trim();
		String text = name.isEmpty() ? kind + "  id " + o.id : kind + "  “" + name + "”";
		if (o.place3d != null) text += "  " + International.t("(in 3D)");
		if (!o.isShown()) text += "  " + International.t("(hidden)");
		return text;
	}

	/** The left pane for the info window showing {@code shown}: the list with its heading, or the folded strip. */
	static JComponent create(OObject shown) {
		current = null;
		if (!PCARD.infoPartList) {
			JPanel strip = new JPanel(new BorderLayout());
			JButton unfold = foldButton("▸", International.t("Show the part list"));
			unfold.setName("showPartList");
			unfold.addActionListener(e -> setShown(true));
			strip.add(unfold, BorderLayout.NORTH);
			strip.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Color.LIGHT_GRAY));
			return strip;
		}
		JPanel pane = new JPanel(new BorderLayout(0, 4));
		pane.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Color.LIGHT_GRAY),
			BorderFactory.createEmptyBorder(8, 8, 8, 8)));
		JPanel top = new JPanel(new BorderLayout(4, 0));
		JLabel title = new JLabel(International.t("Parts on this card"));
		title.setFont(title.getFont().deriveFont(Font.BOLD));
		title.setToolTipText(International.t("Front to back, as they are stacked. Hidden parts are grey."));
		top.add(title, BorderLayout.CENTER);
		JButton fold = foldButton("◂", International.t("Hide the part list"));
		fold.setName("hidePartList");
		fold.addActionListener(e -> setShown(false));
		top.add(fold, BorderLayout.EAST);
		pane.add(top, BorderLayout.NORTH);

		DefaultListModel<Row> model = new DefaultListModel<Row>();
		int selected = -1;
		for (Row row : rows()) {
			if (row.object() == shown) selected = model.size();
			model.addElement(row);
		}
		JList<Row> list = new JList<Row>(model);
		list.setName("partList");
		current = list;
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setCellRenderer(new DefaultListCellRenderer() {
			private static final long serialVersionUID = 1L;
			@Override public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean focus) {
				Row row = (Row) value;
				super.getListCellRendererComponent(l, label(row), index, isSelected, focus);
				setFont(l.getFont().deriveFont(row.heading() ? Font.BOLD : Font.PLAIN));
				setBorder(BorderFactory.createEmptyBorder(row.heading() && index > 0 ? 6 : 1, row.heading() ? 2 : 14 + 12 * depth(row.object()), 1, 2));
				if (!isSelected && !row.heading() && !row.object().isShown()) setForeground(Color.GRAY);
				setToolTipText(row.heading() ? null : label(row));
				return this;
			}
		});
		if (selected >= 0) list.setSelectedIndex(selected);
		list.addListSelectionListener(e -> {
			if (e.getValueIsAdjusting()) return;
			Row row = list.getSelectedValue();
			if (row == null || row.object() == AuthDialog.object) return;
			// a node or the 3D space: its own info (3D Space Info) in place of the part's
			if (row.object() instanceof ONode3D n) { AuthDialog.openNode3D(n.scene(), n); return; }
			if (row.object() instanceof OSprite sp) { SpriteWindow.openWindow(PCARD.pc); SpriteWindow.select(sp); return; }
			if (row.object() instanceof OEmitter em) { ParticleWindow.open(em); return; }
			if (row.object() instanceof OShape ws && Scene3DWorld.is(ws)) { AuthDialog.openNode3D(ws, null); return; }
			AuthDialog.showFromList(row.object()); // the window is built anew round a new list
		});
		JScrollPane scroll = new JScrollPane(list);
		scroll.setPreferredSize(new Dimension(WIDTH, 120));
		pane.add(scroll, BorderLayout.CENTER);
		pane.setPreferredSize(new Dimension(WIDTH, 120));
		if (selected >= 0) {
			final int at = selected;
			SwingUtilities.invokeLater(() -> list.ensureIndexIsVisible(at));
		}
		return pane;
	}

	private static JButton foldButton(String text, String tip) {
		JButton b = new JButton(text);
		b.setToolTipText(tip);
		b.setMargin(new java.awt.Insets(0, 4, 0, 4));
		b.setFocusable(false);
		return b;
	}

	private static void setShown(boolean shown) {
		PCARD.setInfoPartList(shown);
		AuthDialog.rebuild();
	}
}
