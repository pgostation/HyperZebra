import java.awt.Dimension;
import java.awt.FlowLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

/**
 * The info windows' state row (STATE-MACHINE-SPEC-ja.md §8): the state an object is in (and saved in), chosen from its
 * states or written, and its states, a name a line, in a small editor; Graph… opens its state graph (StateGraphWindow). A change made here sends no exitState or
 * enterState (an editor is not a script) and can be taken back with Edit ▸ Undo. Only in HyperZebraTalk stacks.
 */
final class StateRow {
	private StateRow() {}

	/** Whether the object's info shows the row: a stack in HyperZebraTalk, an object that can have a state */
	static boolean shown(OObject o) {
		OStack st = HZ.stack();
		if (st == null || o == null || !TUtil.stateful(o)) return false;
		StackCompat c = st.compat();
		return !c.hyperCard() && c != StackCompat.OXT;
	}

	/** The row of AuthDialog's form, w wide: "State:", the state, States…, Graph…; what does not fit w goes on a line under it. */
	static JPanel row(OObject o, int w) {
		JPanel p = new JPanel(new WrapLayout(FlowLayout.LEFT, 4, 2));
		p.setName("stateRow");
		p.add(new JLabel(International.t("State:")));
		for (JComponent f : fields(o)) {
			Dimension d = f.getPreferredSize();
			if (d.width > w - 8) f.setPreferredSize(new Dimension(w - 8, d.height));
			p.add(f);
		}
		p.setSize(w, 1); // the width its lines are counted at
		p.setPreferredSize(new Dimension(w, p.getPreferredSize().height));
		return p;
	}

	/** The state (a pop-up of its states that takes any name) and the buttons for its states and their graph: one by one, for the form to wrap */
	static JComponent[] fields(OObject o) {
		JComboBox<String> box = new JComboBox<>();
		box.setEditable(true);
		box.setPrototypeDisplayValue("MMMMMMMMMMMM");
		box.setToolTipText(International.t("The state it is in when the stack opens (the state of …): no enterState is sent from here"));
		boolean[] filling = {false};
		Runnable fill = () -> {
			filling[0] = true;
			box.removeAllItems();
			box.addItem("");
			String names = States.get(o, "states");
			if (!names.isEmpty()) for (String n : names.split("\n")) box.addItem(n);
			box.setSelectedItem(States.get(o, "state"));
			filling[0] = false;
		};
		fill.run();
		box.addActionListener(e -> {
			if (filling[0]) return;
			Object v = box.getSelectedItem();
			String to = v == null ? "" : v.toString().trim();
			if (to.equals(States.get(o, "state"))) return;
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try { States.set(o, "state", to); }
			catch (xTalkException ex) { java.awt.Toolkit.getDefaultToolkit().beep(); fill.run(); }
			finally { AuthoringUndo.commit(before); }
		});
		JButton names = new JButton(International.t("States…"));
		names.setToolTipText(International.t("The names of the states it may take, a line each (none: any name)"));
		names.addActionListener(e -> {
			JTextArea text = new JTextArea(States.get(o, "states"), 8, 18);
			int answer = JOptionPane.showConfirmDialog(names, new Object[] {new JLabel(International.t("The states it may take, a name a line:")), new JScrollPane(text)},
				International.t("States"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
			if (answer != JOptionPane.OK_OPTION) return;
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try { States.set(o, "states", text.getText()); }
			catch (xTalkException ex) { java.awt.Toolkit.getDefaultToolkit().beep(); }
			finally { AuthoringUndo.commit(before); }
			fill.run();
		});
		JButton graph = new JButton(International.t("Graph…"));
		graph.setToolTipText(International.t("Its states and the script lines that change them, as a graph"));
		graph.addActionListener(e -> StateGraphWindow.open(graph, o));
		return new JComponent[] {box, names, graph};
	}
}
