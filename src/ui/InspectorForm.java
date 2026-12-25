import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.SwingConstants;

/**
 * The settings of a button, a field or a shape, laid out alike (the IDE's right pane and the info window): one column of
 * labels on the left, right-aligned, and the values beside them, in sections in the same order for every kind of part —
 * what the part is, its name, style, place and size, then Color, Options, Panel &amp; Behavior, and the buttons that open
 * the part's other editors. Rows are collected first and laid out by {@link #finish()}, so that the label column is as wide
 * as the widest label (labels too long for the room wrap onto a second line instead of being cut off).
 */
final class InspectorForm {
	/** Width of the whole form, as the info window's other rows. */
	private final int width;
	private final List<Object[]> rows = new ArrayList<>();
	private final List<JButton> actions = new ArrayList<>();
	private final JPanel panel = new JPanel(new GridBagLayout());

	private static final int MARGIN = 8, GAP = 8, ROW = 2, SECTION = 8;

	InspectorForm(int width, String name) {
		this.width = width;
		panel.setName(name);
	}

	private static int px(int n) { return IdeScale.isBuilding() ? IdeScale.px(n) : n; }

	/** A label of the left column from a dialog text: without its colon ("Name:" → "Name"), as every label here. */
	static String label(String text) {
		String s = text.trim();
		while (s.endsWith(":") || s.endsWith("：")) s = s.substring(0, s.length() - 1).trim();
		return s;
	}

	/** Grey text a size smaller: captions under values, the part's number. */
	static JLabel small(String text) {
		JLabel l = new JLabel(text);
		l.setFont(l.getFont().deriveFont(l.getFont().getSize2D() - 2f));
		l.setForeground(new Color(0x6E6E6E));
		return l;
	}

	/** Something across the whole width (what the part is, a list). */
	void full(Component c) { rows.add(new Object[]{"full", c}); }

	/** A labelled row; {@code label} null leaves the left column empty (check boxes line up with the values). */
	void row(String label, Component value) { rows.add(new Object[]{"row", label, value}); }

	/** Several values side by side in the right column (a swatch and its None box). */
	void row(String label, Component... values) {
		JPanel p = new JPanel(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.anchor = GridBagConstraints.WEST;
		for (int i = 0; i < values.length; i++) {
			c.gridx = i;
			c.insets = new Insets(0, i == 0 ? 0 : px(8), 0, 0);
			p.add(values[i], c);
		}
		c.gridx = values.length; c.weightx = 1;
		p.add(javax.swing.Box.createHorizontalGlue(), c);
		p.putClientProperty("values", values);
		row(label, (Component) p);
	}

	/** Values side by side that are wider than {@code room}: the first stays, the others go on a line under it (the last was cut off). */
	private static void twoLines(JPanel p, int room) {
		if (!(p.getClientProperty("values") instanceof Component[] values) || values.length < 2 || p.getPreferredSize().width <= room) return;
		GridBagLayout grid = (GridBagLayout) p.getLayout();
		for (int i = 0; i < values.length; i++) {
			GridBagConstraints c = grid.getConstraints(values[i]);
			c.gridx = i == 0 ? 0 : i - 1;
			c.gridy = i == 0 ? 0 : 1;
			c.gridwidth = i == 0 ? values.length : 1;
			c.insets = new Insets(i == 0 ? 0 : px(4), i <= 1 ? 0 : px(8), 0, 0);
			grid.setConstraints(values[i], c);
		}
	}

	/**
	 * Check boxes across the whole width, two to a row where each fits half of it (one to a row otherwise), so a long list
	 * of options (a field has eleven) does not make the pane scroll. Their order is kept, reading left to right.
	 */
	void checks(List<javax.swing.JCheckBox> boxes) { if (!boxes.isEmpty()) rows.add(new Object[]{"checks", new ArrayList<>(boxes)}); }

	/** A section heading with a rule above it: Color, Options… ({@code name} names the heading, for the tests). */
	void heading(String text, String name) {
		JPanel h = new JPanel(new GridBagLayout());
		h.setName(name);
		GridBagConstraints c = new GridBagConstraints();
		c.gridx = 0; c.gridy = 0; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
		c.insets = new Insets(0, 0, px(4), 0);
		JSeparator rule = new JSeparator();
		rule.setMinimumSize(new Dimension(px(20), rule.getPreferredSize().height));
		h.add(rule, c);
		JLabel t = new JLabel(text);
		t.setFont(t.getFont().deriveFont(Font.BOLD, t.getFont().getSize2D() - 1f));
		t.setForeground(new Color(0x555555));
		c.gridy = 1; c.insets = new Insets(0, 0, 0, 0); c.fill = GridBagConstraints.NONE; c.anchor = GridBagConstraints.WEST;
		h.add(t, c);
		rows.add(new Object[]{"heading", h});
	}

	/** One of the buttons that open the part's other editors (Script…, Font…, Timeline…), at the end of the form. */
	void action(JButton b) { actions.add(b); }

	/**
	 * Two numbers side by side with their names under them in small type (Left and Top, Width and Height): the pairs of
	 * every part line up, and nothing is cut off in the narrow pane.
	 */
	static JPanel pair(Component first, String firstName, Component second, String secondName) {
		JPanel p = new JPanel(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.gridy = 0; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
		c.gridx = 0; c.insets = new Insets(0, 0, 0, px(4)); p.add(first, c);
		c.gridx = 1; c.insets = new Insets(0, px(4), 0, 0); p.add(second, c);
		c.gridy = 1; c.fill = GridBagConstraints.NONE; c.anchor = GridBagConstraints.CENTER;
		c.gridx = 0; c.insets = new Insets(0, 0, 0, px(4)); p.add(small(firstName), c);
		c.gridx = 1; c.insets = new Insets(0, px(4), 0, 0); p.add(small(secondName), c);
		return p;
	}

	/** Lays the rows out and gives the form its height at {@link #width}. */
	JPanel finish() {
		int room = width - 2 * px(MARGIN);
		//the label column: the widest label, but never more than two fifths of the room (longer ones wrap)
		int widest = 0;
		for (Object[] r : rows) if (r[0].equals("row") && r[1] != null) widest = Math.max(widest, new JLabel((String) r[1]).getPreferredSize().width);
		int labelWidth = Math.min(widest, room * 2 / 5);
		GridBagConstraints c = new GridBagConstraints();
		c.gridy = 0;
		boolean first = true;
		for (Object[] r : rows) {
			String kind = (String) r[0];
			c.gridx = 0; c.gridwidth = 1; c.weightx = 0; c.fill = GridBagConstraints.NONE;
			if (kind.equals("checks")) {
				@SuppressWarnings("unchecked") List<javax.swing.JCheckBox> boxes = (List<javax.swing.JCheckBox>) r[1];
				c.gridwidth = 2; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.anchor = GridBagConstraints.WEST;
				c.insets = new Insets(px(ROW), 0, px(ROW), 0);
				panel.add(checkGrid(boxes, room), c);
				first = false;
				c.gridy++;
				continue;
			}
			if (kind.equals("full") || kind.equals("heading")) {
				c.gridwidth = 2; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.anchor = GridBagConstraints.WEST;
				c.insets = new Insets(kind.equals("heading") && !first ? px(SECTION) : px(ROW), 0, kind.equals("heading") ? px(2) : px(ROW), 0);
				panel.add((Component) r[1], c);
			} else {
				String text = (String) r[1];
				Component value = (Component) r[2];
				if (text != null) {
					JLabel l = new JLabel(text, SwingConstants.RIGHT);
					if (l.getPreferredSize().width > labelWidth) {
						l = new JLabel("<html><div style='text-align:right;width:" + labelWidth + "px'>" + escape(text) + "</div></html>", SwingConstants.RIGHT);
						l.setToolTipText(text);
					}
					c.anchor = GridBagConstraints.NORTHEAST;
					//the label's first line level with the value's text
					int lift = Math.max(0, (Math.min(value.getPreferredSize().height, px(30)) - new JLabel("X").getPreferredSize().height) / 2);
					c.insets = new Insets(px(ROW) + lift, 0, px(ROW), px(GAP));
					c.ipadx = 0;
					l.setPreferredSize(new Dimension(labelWidth, l.getPreferredSize().height));
					panel.add(l, c);
				} else {
					c.insets = new Insets(0, 0, 0, px(GAP));
					panel.add(javax.swing.Box.createHorizontalStrut(labelWidth), c);
				}
				//a check box too wide for the values' column wraps its text (the listeners still know it by its words)
				int valueRoom = room - labelWidth - px(GAP);
				if (value instanceof javax.swing.JCheckBox box) wrap(box, valueRoom);
				if (value instanceof JPanel p) twoLines(p, valueRoom);
				c.gridx = 1; c.weightx = 1; c.anchor = GridBagConstraints.WEST;
				c.fill = value instanceof javax.swing.JComboBox || value instanceof javax.swing.JTextField || value instanceof JPanel ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
				c.insets = new Insets(px(ROW), 0, px(ROW), 0);
				panel.add(value, c);
			}
			first = false;
			c.gridy++;
		}
		if (!actions.isEmpty()) {
			JPanel grid = actionGrid(actions, room);
			c.gridx = 0; c.gridwidth = 2; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
			c.insets = new Insets(px(SECTION), 0, px(ROW), 0);
			panel.add(grid, c);
		}
		panel.setBorder(BorderFactory.createEmptyBorder(px(4), px(MARGIN), px(6), px(MARGIN)));
		//the height the rows need at this width (wrapped labels know their width)
		panel.setSize(width, Short.MAX_VALUE);
		panel.doLayout();
		panel.setPreferredSize(new Dimension(width, panel.getPreferredSize().height));
		return panel;
	}

	/**
	 * Action buttons two to a row, in order; one too wide for half of {@code room} has a row of its own (no text cut off),
	 * after the others so the pairs stay together. The part forms and the older card, background and stack forms.
	 */
	static JPanel actionGrid(List<JButton> actions, int room) {
		int hgap = px(6), half = (room - hgap) / 2;
		JPanel grid = new JPanel(new GridBagLayout());
		grid.setName("inspectorActions");
		GridBagConstraints g = new GridBagConstraints();
		g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1; g.gridy = 0;
		int col = 0;
		List<JButton> order = new ArrayList<>();
		for (JButton b : actions) if (b.getPreferredSize().width <= half) order.add(b);
		for (JButton b : actions) if (b.getPreferredSize().width > half) order.add(b);
		for (JButton b : order) {
			boolean fits = b.getPreferredSize().width <= half;
			if (!fits && col == 1) { g.gridy++; col = 0; }
			g.gridx = col; g.gridwidth = fits ? 1 : 2;
			g.insets = new Insets(0, col == 1 ? hgap : 0, px(4), 0);
			grid.add(b, g);
			if (!fits || col == 1) { g.gridy++; col = 0; } else col = 1;
		}
		g.gridy++; g.gridwidth = 1; g.weighty = 0; g.insets = new Insets(0, 0, 0, 0);
		g.gridx = 0; grid.add(javax.swing.Box.createHorizontalStrut(half), g);
		g.gridx = 1; g.insets = new Insets(0, hgap, 0, 0); grid.add(javax.swing.Box.createHorizontalStrut(half), g);
		return grid;
	}

	/** A check box wider than {@code room} wraps its text; its action command stays its words (the listeners know it by them). */
	private static void wrap(javax.swing.JCheckBox box, int room) {
		if (box.getPreferredSize().width <= room || box.getText().startsWith("<html>")) return;
		String words = box.getText();
		box.setActionCommand(words);
		int textRoom = Math.max(px(40), room - (box.getPreferredSize().width - box.getFontMetrics(box.getFont()).stringWidth(words)) - px(4));
		box.setText("<html><div style='width:" + textRoom + "px'>" + escape(words) + "</div></html>");
		box.setToolTipText(box.getToolTipText() != null ? box.getToolTipText() : words);
	}

	/** The check boxes in two equal columns: next to each other while both fit half the room, a wide one on a row of its own. */
	private static JPanel checkGrid(List<javax.swing.JCheckBox> boxes, int room) {
		JPanel p = new JPanel(new GridBagLayout());
		p.setName("inspectorChecks");
		int gap = px(GAP), half = (room - gap) / 2;
		GridBagConstraints c = new GridBagConstraints();
		c.anchor = GridBagConstraints.WEST; c.weightx = 1; c.fill = GridBagConstraints.NONE;
		c.gridy = 0;
		int col = 0;
		for (javax.swing.JCheckBox box : boxes) {
			//a label up to two lines long wraps in its half; a longer one takes the whole row
			int extra = box.getPreferredSize().width - box.getFontMetrics(box.getFont()).stringWidth(box.getText());
			boolean fits = box.getPreferredSize().width <= half || box.getFontMetrics(box.getFont()).stringWidth(box.getText()) <= (half - extra - px(4)) * 9 / 5;
			if (fits && box.getPreferredSize().width > half) {
				//words with nowhere to break (katakana, one long word) stay wider than the half: a row of their own
				String words = box.getText();
				wrap(box, half);
				if (box.getPreferredSize().width > half) { box.setText(words); fits = false; }
			}
			if (!fits && col == 1) { c.gridy++; col = 0; }
			c.gridx = col; c.gridwidth = fits ? 1 : 2;
			c.insets = new Insets(0, col == 1 ? gap : 0, px(1), 0);
			if (!fits) wrap(box, room);
			p.add(box, c);
			if (!fits || col == 1) { c.gridy++; col = 0; } else col = 1;
		}
		//equal columns whatever the boxes' widths
		c.gridy++; c.gridwidth = 1; c.insets = new Insets(0, 0, 0, 0);
		c.gridx = 0; p.add(javax.swing.Box.createHorizontalStrut(half), c);
		c.gridx = 1; c.insets = new Insets(0, gap, 0, 0); p.add(javax.swing.Box.createHorizontalStrut(half), c);
		return p;
	}

	private static String escape(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

	/** The part's kind and id in bold, its numbers under it in grey, and the yellow mark of a background part. */
	static JComponent header(OObject part) {
		boolean bg = part.parent instanceof OBackground;
		String scope = part instanceof OButton ? (bg ? "Background Button" : "Card Button")
			: part instanceof OField ? (bg ? "Background Field" : "Card Field") : (bg ? "Background Shape" : "Card Shape");
		JPanel box = new JPanel(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.gridx = 0; c.gridy = 0; c.anchor = GridBagConstraints.WEST; c.weightx = 1;
		JLabel title = new JLabel(International.t(scope) + "   ID " + part.id);
		title.setFont(title.getFont().deriveFont(Font.BOLD));
		box.add(title, c);
		if (part.parent instanceof OCardBase owner && !(part instanceof OShape)) {
			int number = part instanceof OButton b ? owner.GetNumberof(b) : owner.GetNumberof((OField) part);
			c.gridy++;
			c.insets = new Insets(px(1), 0, 0, 0);
			box.add(small(PCARD.pc.intl.getDialogText("Number: ") + number + "    "
				+ PCARD.pc.intl.getDialogText("Part Number: ") + owner.GetNumberofParts(part)), c);
		}
		if (bg) {
			JLabel shared = new JLabel(International.t("Background shared part"));
			shared.setName("sharedPart");
			shared.setToolTipText(International.t("Every card with this background shows this part."));
			shared.setOpaque(true);
			shared.setBackground(new Color(0xFFF1C2));
			shared.setForeground(new Color(0x6B4E00));
			shared.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0xE0C060)),
				BorderFactory.createEmptyBorder(1, 6, 1, 6)));
			c.gridy++;
			c.insets = new Insets(px(4), 0, 0, 0);
			box.add(shared, c);
		}
		return box;
	}
}
