import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * Stack Info's "Space Display…" (REALITYKIT-SPEC-ja.md §3): the styles the stack may be shown in on Apple devices
 * (spaceStyles3D), the one it starts in (defaultSpaceStyle3D) and the size of its volume (volumeSize3D). Changes apply at once,
 * as in the other info windows; Close closes it. The browser follows them too: full and progressive are its VR, mixed its AR.
 */
final class SpaceStyleDialog extends JDialog {
	/** the styles in the order shown, with their names on the screen */
	private static final String[] STYLES = SpaceStyle3D.NAMES;
	private static final String[] SHOWN = {"Window (the card)", "Volume (3D in a box)", "Mixed (in the room, AR)", "Progressive (part of the surroundings)", "Full (all round, VR)"};

	private final OStack stack;
	private final JCheckBox[] boxes = new JCheckBox[STYLES.length];
	private final JComboBox<String> first = new JComboBox<>();
	private final JTextField volume = new JTextField(10);
	private boolean filling;

	static void open(Component owner, OStack stack) {
		if (stack == null || stack.cantModify || StackProtection.effectiveUserLevel() < 4) return;
		Window window = owner instanceof Window w ? w : SwingUtilities.getWindowAncestor(owner);
		new SpaceStyleDialog(window, stack).setVisible(true);
	}

	private SpaceStyleDialog(Window owner, OStack stack) {
		super(owner, International.t("Space Display"), ModalityType.APPLICATION_MODAL);
		this.stack = stack;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		JPanel root = new JPanel(new BorderLayout(10, 10));
		root.setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));
		JPanel list = new JPanel(new GridLayout(0, 1, 0, 2));
		list.add(new JLabel(International.t("Shown on Apple devices as:")));
		List<String> allowed = SpaceStyle3D.allowed(stack);
		for (int i = 0; i < STYLES.length; i++) {
			boxes[i] = new JCheckBox(International.t(SHOWN[i]), allowed.contains(STYLES[i]));
			boxes[i].setName("spaceStyle-" + STYLES[i]);
			boxes[i].addActionListener(e -> apply());
			list.add(boxes[i]);
		}
		root.add(list, BorderLayout.NORTH);
		JPanel form = new JPanel(new GridLayout(0, 2, 6, 6));
		form.add(new JLabel(International.t("Starts as:")));
		first.setName("defaultSpaceStyle");
		first.addActionListener(e -> apply());
		form.add(first);
		form.add(new JLabel(International.t("Volume size (m, w,h,d):")));
		volume.setName("volumeSize");
		volume.setText(stack.volumeSize3D == null ? "" : stack.volumeSize3D);
		volume.setToolTipText(International.t("Width, height and depth in metres; empty: 1,1,1"));
		volume.addActionListener(e -> apply());
		volume.addFocusListener(new java.awt.event.FocusAdapter() { @Override public void focusLost(java.awt.event.FocusEvent e) { apply(); } });
		form.add(volume);
		root.add(form, BorderLayout.CENTER);
		JLabel note = new JLabel("<html><body style='width:300px'>" + International.t("In a browser, full and progressive are its VR button and mixed its AR button.") + "</body></html>");
		JButton close = new JButton(International.t("Close"));
		close.addActionListener(e -> { apply(); dispose(); });
		JPanel bottom = new JPanel(new BorderLayout(0, 8));
		bottom.add(note, BorderLayout.NORTH);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
		buttons.add(close);
		bottom.add(buttons, BorderLayout.SOUTH);
		root.add(bottom, BorderLayout.SOUTH);
		getRootPane().setDefaultButton(close);
		setContentPane(root);
		fillFirst();
		pack();
		setResizable(false);
		setLocationRelativeTo(owner);
	}

	/** the start style's choices: the ticked styles (window when none is) */
	private void fillFirst() {
		filling = true;
		try {
			first.removeAllItems();
			String chosen = SpaceStyle3D.first(stack);
			for (int i = 0; i < STYLES.length; i++) if (boxes[i].isSelected()) first.addItem(International.t(SHOWN[i]));
			if (first.getItemCount() == 0) first.addItem(International.t(SHOWN[0]));
			for (int i = 0; i < STYLES.length; i++) if (STYLES[i].equals(chosen)) first.setSelectedItem(International.t(SHOWN[i]));
		} finally {
			filling = false;
		}
	}

	/** One change is one step of Undo, as in the other info windows */
	private void apply() {
		if (filling) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try { applyNow(); }
		finally { AuthoringUndo.commit(before); }
	}

	private void applyNow() {
		List<String> on = new ArrayList<>();
		for (int i = 0; i < STYLES.length; i++) if (boxes[i].isSelected()) on.add(STYLES[i]);
		// (only window ticked is the same as none set: the stack stays as it was written before the styles were there)
		String styles = on.isEmpty() || on.equals(List.of("window")) ? "" : String.join(",", on);
		String start = "";
		Object sel = first.getSelectedItem();
		for (int i = 0; i < STYLES.length; i++) if (International.t(SHOWN[i]).equals(sel)) start = STYLES[i];
		String vol = SpaceStyle3D.volumeValue(volume.getText());
		if (vol == null) { vol = stack.volumeSize3D == null ? "" : stack.volumeSize3D; volume.setText(vol); }
		boolean changed = !styles.equals(nz(stack.spaceStyles3D)) || !vol.equals(nz(stack.volumeSize3D));
		stack.spaceStyles3D = styles;
		stack.volumeSize3D = vol;
		if (!on.isEmpty() && !on.contains(start)) start = on.get(0);
		String def = styles.isEmpty() || start.equals(on.isEmpty() ? "window" : on.get(0)) ? "" : start;
		if (!def.equals(nz(stack.defaultSpaceStyle3D))) { stack.defaultSpaceStyle3D = def; changed = true; }
		if (changed) stack.changed = true;
		fillFirst();
	}
	private static String nz(String s) { return s == null ? "" : s; }
}
