import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Objects > Actions… (INPUT-TOUCH-PWA-SPEC-ja.md §3.6): the stack's action names, the standard ones and its own, and what each
 * is bound to. The name, the bindings and the label of the one chosen are edited in place (Return or leaving the field sets
 * them: one undo step, an error shown under the form); "Add a Key or Button" puts the next key pressed or controller control
 * into its bindings; the actions held now are shown in bold (a live test). New makes an action of the stack's own; Delete
 * takes one away (a standard one changed goes back to the standard).
 * <p>
 * For the player (Individual Stack Settings > Game Controls…, §3.5) the same window changes only what each action is bound
 * to, kept in the stack's settings outside the stack (InputActions.setPlayerText): the name and the label are the author's,
 * Delete goes back to the author's bindings.
 */
final class ActionWindow {
	private ActionWindow(){}

	private static JDialog window;
	private static final DefaultListModel<String> names = new DefaultListModel<>();
	private static JList<String> list;
	private static JTextField nameField, bindingsField, labelField;
	private static JLabel problem, held;
	private static JToggleButton capture;
	private static Timer live;
	private static KeyEventDispatcher keyCapture;
	private static GamepadHost.ControlListener padCapture;

	private static String t(String s){ return International.t(s); }
	static boolean isOpen(){ return window!=null && window.isShowing(); }

	/** The window edits the player's own bindings (true) or the stack's actions (false) */
	private static boolean player;
	private static JButton addButton, deleteButton;

	/** For the player: the open stack's actions, their bindings changed in its settings (§3.5) */
	static void openForPlayer(java.awt.Window owner){
		if(window!=null && !player){ window.dispose(); window = null; }
		player = true;
		if(window==null) build(owner);
		refresh(null);
		window.setVisible(true);
		window.toFront();
		live.start();
	}

	static void openWindow(PCARD owner){
		if(window!=null && player){ window.dispose(); window = null; }
		player = false;
		if(window==null) build(owner);
		refresh(null);
		window.setVisible(true);
		window.toFront();
		live.start();
	}

	private static OStack stack(){ return PCARD.pc==null ? null : PCARD.pc.stack; }

	private static void build(java.awt.Window owner){
		window = new JDialog(owner, t(player ? "Game Controls" : "Actions"), java.awt.Dialog.ModalityType.MODELESS);
		window.setLayout(new BorderLayout());
		list = new JList<>(names);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setCellRenderer((l, key, i, sel, focus) -> {
			OStack st = stack();
			InputActions.Action a = st == null ? null : InputActions.of(st).get(key);
			boolean own = st != null && (player ? playerKeys(st).contains(key) : ownKeys(st).contains(key));
			boolean down = a != null && heldNow(a);
			JLabel label = new JLabel((a == null ? key : a.name) + (own ? "" : "  (" + t(player ? "as the stack has it" : "standard") + ")"));
			label.setOpaque(true);
			label.setFont(label.getFont().deriveFont(down ? Font.BOLD : Font.PLAIN));
			label.setBackground(sel ? l.getSelectionBackground() : down ? new Color(0xD8F0D0) : l.getBackground());
			label.setForeground(sel ? l.getSelectionForeground() : own ? l.getForeground() : Color.GRAY);
			return label;
		});
		list.addListSelectionListener(e -> { if(!e.getValueIsAdjusting() && !refreshing) rowChosen(); });

		JPanel form = new JPanel(new GridBagLayout());
		form.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		GridBagConstraints c = new GridBagConstraints();
		c.insets = new Insets(2, 2, 2, 2); c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL;
		nameField = field(form, c, 0, "Name");
		bindingsField = field(form, c, 1, "Bindings");
		labelField = field(form, c, 2, "Label");
		c.gridx = 1; c.gridy = 3;
		JLabel help = new JLabel("<html><small>" + t("Keys: space, z, left, left right (an axis). Controller: pad 1, pad up, pad x, pad x+. Also mouse, touch.") + "</small></html>");
		help.setForeground(Color.GRAY);
		form.add(help, c);
		capture = new JToggleButton(t("Add a Key or Button"));
		capture.addActionListener(e -> setCapture(capture.isSelected()));
		c.gridy = 4; c.fill = GridBagConstraints.NONE; form.add(capture, c);
		problem = new JLabel(" ");
		problem.setForeground(new Color(0xB00020));
		c.gridy = 5; c.fill = GridBagConstraints.HORIZONTAL; form.add(problem, c);
		held = new JLabel(" ");
		c.gridy = 6; form.add(held, c);
		c.gridy = 7; c.weighty = 1; form.add(new JPanel(), c);

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JButton add = new JButton(t("New")), delete = new JButton(t(player ? "As the Stack Has It" : "Delete"));
		add.addActionListener(e -> newAction());
		delete.addActionListener(e -> deleteAction());
		if(!player) buttons.add(add);
		buttons.add(delete);
		addButton = add; deleteButton = delete;
		JPanel left = new JPanel(new BorderLayout());
		left.add(new JScrollPane(list), BorderLayout.CENTER);
		left.add(buttons, BorderLayout.SOUTH);
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, form);
		split.setDividerLocation(200);
		window.add(split, BorderLayout.CENTER);
		window.setSize(640, 360);
		window.setLocationRelativeTo(owner);
		live = new Timer(80, e -> {
			if(!isOpen()){ live.stop(); setCapture(false); return; }
			showHeld();
		});
		window.addWindowListener(new java.awt.event.WindowAdapter(){
			@Override public void windowClosed(java.awt.event.WindowEvent e){ setCapture(false); live.stop(); }
			@Override public void windowDeactivated(java.awt.event.WindowEvent e){ setCapture(false); }
		});
	}

	private static JTextField field(JPanel form, GridBagConstraints c, int row, String label){
		c.gridx = 0; c.gridy = row; c.weightx = 0;
		form.add(new JLabel(t(label)), c);
		JTextField f = new JTextField(28);
		c.gridx = 1; c.weightx = 1;
		form.add(f, c);
		f.addActionListener(e -> apply());
		f.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ if(!e.isTemporary()) applyLeaving(); } });
		return f;
	}

	/** The catalogs' texts (tools/i18n finds International.t calls): never called */
	@SuppressWarnings("unused")
	private static void labelsForCatalogs(){ International.t("Name"); International.t("Bindings"); International.t("Label"); International.t("Game Controls"); International.t("as the stack has it"); International.t("As the Stack Has It"); }

	private static java.util.Set<String> playerKeys(OStack st){
		try { return InputActions.parse(InputActions.playerText(st)).keySet(); } catch (xTalkException e) { return java.util.Set.of(); }
	}
	/** An action's bindings as written, without its label and touch (what the player may change) */
	private static String bindingsOf(String line){
		StringBuilder b = new StringBuilder();
		for(String part : line.substring(line.indexOf(':') + 1).split(",")){
			String t = part.trim();
			if(t.isEmpty() || t.startsWith("\"") || t.equalsIgnoreCase("touch")) continue;
			b.append(b.length() > 0 ? ", " : "").append(t);
		}
		return b.toString();
	}
	private static java.util.Set<String> ownKeys(OStack st){
		try { return InputActions.parse(st.actions).keySet(); } catch (xTalkException e) { return java.util.Set.of(); }
	}
	private static boolean heldNow(InputActions.Action a){ try { return a.held(false); } catch (RuntimeException e) { return false; } }

	/** The list again (the stack's actions now), the action of {@code select} chosen (null: the one chosen before) */
	static void refresh(String select){
		if(window==null) return;
		OStack st = stack();
		String was = select != null ? select : list.getSelectedValue();
		refreshing = true;
		try {
			names.clear();
			if(st != null) for(String k : InputActions.of(st).keySet()) names.addElement(k);
			if(was != null && names.contains(was)) list.setSelectedValue(was, true);
			else if(!names.isEmpty()) list.setSelectedIndex(0);
		} finally { refreshing = false; }
		showSelected();
	}
	private static boolean refreshing;

	/** Another action is chosen in the list: what was typed for the one shown goes to that one first */
	private static void rowChosen(){
		String key = list.getSelectedValue();
		if(key == null || key.equals(shownKey)) return;
		applyLeaving();
		if(!key.equals(shownKey)) keepProblem(ActionWindow::showSelected);
	}
	/** The form is left (another field, another action): set, and the list keeps the row the user went to */
	private static void applyLeaving(){
		String going = list.getSelectedValue(), was = shownKey;
		if(shownKey == null || formLine().equals(shownLine)) return;
		apply();
		if(going != null && !going.equals(was) && names.contains(going)) keepProblem(() -> refresh(going));
	}
	/** What was refused stays told while another action is shown */
	private static void keepProblem(Runnable show){
		String text = problem.getText();
		show.run();
		if(!text.isBlank()) problem.setText(text);
	}

	private static String shownKey;
	/** The form as it was filled (what differs was typed) */
	private static String shownLine = "";
	private static void showSelected(){
		OStack st = stack();
		String key = list.getSelectedValue();
		InputActions.Action a = st == null || key == null ? null : InputActions.of(st).get(key);
		shownKey = key;
		nameField.setText(a == null ? "" : a.name);
		String line = a == null ? "" : a.line;
		String bindings = line.substring(line.indexOf(':') + 1).trim();
		// the label stands in its own field
		String label = a == null ? "" : a.label;
		if(!label.isEmpty()) bindings = bindings.replace(", \"" + label + "\"", "").replace("\"" + label + "\"", "").trim();
		bindingsField.setText(bindings);
		labelField.setText(label);
		problem.setText(" ");
		boolean on = a != null;
		nameField.setEnabled(on); bindingsField.setEnabled(on); labelField.setEnabled(on);
		if(player && a != null){
			// (the player's own bindings, else the stack's; the name and the label are the author's)
			String mine = null;
			try { InputActions.Action p = InputActions.parse(InputActions.playerText(st)).get(key); if(p != null) mine = bindingsOf(p.line); } catch (xTalkException e) { }
			bindingsField.setText(mine != null ? mine : bindingsOf(a.line));
			nameField.setEnabled(false); labelField.setEnabled(false);
		}
		shownLine = formLine();
	}

	/** The line the form makes */
	private static String formLine(){
		String b = bindingsField.getText().trim();
		String l = labelField.getText().trim().replace("\"", "");
		return nameField.getText().trim() + ": " + b + (l.isEmpty() ? "" : (b.isEmpty() ? "" : ", ") + "\"" + l + "\"");
	}

	/** The form set on the stack: the chosen action's line replaced (its name may have changed), one undo step */
	private static void apply(){
		OStack st = stack();
		if(st == null || shownKey == null) return;
		if(player){ applyPlayer(st); return; }
		InputActions.Action a = InputActions.of(st).get(shownKey);
		if(a == null) return;
		String line = formLine();
		if(line.equals(a.line)){ problem.setText(" "); return; }
		if(nameField.getText().trim().isEmpty()){ problem.setText(t("An action needs a name")); return; }
		java.util.List<String> lines = new java.util.ArrayList<>();
		try {
			String newKey = InputActions.key(nameField.getText());
			// (another action's name: that one would be gone)
			if(!newKey.equals(shownKey) && InputActions.of(st).containsKey(newKey)){ problem.setText(t("That action name is already used.")); return; }
			for(java.util.Map.Entry<String, InputActions.Action> e : InputActions.parse(st.actions).entrySet())
				if(!e.getKey().equals(shownKey) && !e.getKey().equals(newKey)) lines.add(e.getValue().line);
			lines.add(line);
			set(st, String.join("\n", lines), newKey);
		} catch (xTalkException ex) { problem.setText(ex.getMessage()); }
	}

	/** The player's bindings for the chosen action (the same as the stack's: none of the player's) */
	private static void applyPlayer(OStack st){
		InputActions.Action a = InputActions.of(st).get(shownKey);
		if(a == null) return;
		String b = bindingsField.getText().trim();
		java.util.List<String> lines = new java.util.ArrayList<>();
		try {
			for(java.util.Map.Entry<String, InputActions.Action> e : InputActions.parse(InputActions.playerText(st)).entrySet())
				if(!e.getKey().equals(shownKey)) lines.add(e.getValue().line);
			if(!b.equals(bindingsOf(a.line))) lines.add(a.name + ": " + b);
			String text = String.join("\n", lines);
			if(text.equals(InputActions.playerText(st))) return;
			InputActions.setPlayerText(st, text);
			refresh(shownKey);
		} catch (xTalkException ex) { problem.setText(ex.getMessage()); }
	}

	private static void set(OStack st, String text, String select) throws xTalkException {
		String own = InputActions.ownText(text);
		if(own.equals(st.actions)){ refresh(select); return; }
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		st.actions = own; st.changed = true;
		AuthoringUndo.commit(before);
		refresh(select);
	}

	private static void newAction(){
		OStack st = stack();
		if(st == null) return;
		java.util.Map<String, InputActions.Action> all = InputActions.of(st);
		String name = "action"; int n = 1;
		while(all.containsKey(InputActions.key(name))) name = "action " + (++n);
		try { set(st, (st.actions.isEmpty() ? "" : st.actions + "\n") + name + ": touch", InputActions.key(name)); }
		catch (xTalkException ex) { problem.setText(ex.getMessage()); }
		bindingsField.requestFocusInWindow();
	}

	private static void deleteAction(){
		OStack st = stack();
		if(st == null || shownKey == null) return;
		if(player){
			try {
				java.util.List<String> lines = new java.util.ArrayList<>();
				for(java.util.Map.Entry<String, InputActions.Action> e : InputActions.parse(InputActions.playerText(st)).entrySet())
					if(!e.getKey().equals(shownKey)) lines.add(e.getValue().line);
				InputActions.setPlayerText(st, String.join("\n", lines));
				refresh(shownKey);
			} catch (xTalkException ex) { problem.setText(ex.getMessage()); }
			return;
		}
		java.util.List<String> lines = new java.util.ArrayList<>();
		try {
			for(java.util.Map.Entry<String, InputActions.Action> e : InputActions.parse(st.actions).entrySet())
				if(!e.getKey().equals(shownKey)) lines.add(e.getValue().line);
			set(st, String.join("\n", lines), null);
		} catch (xTalkException ex) { problem.setText(ex.getMessage()); }
	}

	private static void showHeld(){
		OStack st = stack();
		if(st == null) return;
		StringBuilder b = new StringBuilder();
		for(InputActions.Action a : InputActions.of(st).values()) if(heldNow(a)) b.append(b.length() > 0 ? ", " : "").append(a.name);
		String text = b.length() == 0 ? " " : t("Held now:") + " " + b;
		if(!text.equals(held.getText())){ held.setText(text); list.repaint(); }
	}

	// ---- the next key or controller control into the bindings

	private static void setCapture(boolean on){
		if(capture != null && capture.isSelected() != on) capture.setSelected(on);
		KeyboardFocusManager kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager();
		GamepadHost pad = GamepadHost.get();
		if(on && keyCapture == null){
			keyCapture = e -> {
				if(e.getID() != KeyEvent.KEY_PRESSED) return e.getID() == KeyEvent.KEY_TYPED || e.getID() == KeyEvent.KEY_RELEASED;
				String k = keyName(e);
				if(k != null) SwingUtilities.invokeLater(() -> add(k));
				return true;
			};
			kfm.addKeyEventDispatcher(keyCapture);
			if(pad != null){
				padCapture = (device, control) -> { String p = padName(control); if(p != null) SwingUtilities.invokeLater(() -> add(p)); };
				pad.engine.addListener(padCapture);
				pad.engine.setCaptureOnly(true);
			}
		}else if(!on && keyCapture != null){
			kfm.removeKeyEventDispatcher(keyCapture);
			keyCapture = null;
			if(pad != null && padCapture != null){ pad.engine.removeListener(padCapture); pad.engine.setCaptureOnly(false); }
			padCapture = null;
		}
	}
	private static void add(String binding){
		String b = bindingsField.getText().trim();
		for(String part : b.split(",")) if(part.trim().equalsIgnoreCase(binding)) { setCapture(false); return; }
		bindingsField.setText(b.isEmpty() ? binding : b + ", " + binding);
		setCapture(false);
		apply();
	}
	/** A key as the actions name it, or null for one they do not read */
	static String keyName(KeyEvent e){
		int k = e.getKeyCode();
		if(k >= KeyEvent.VK_A && k <= KeyEvent.VK_Z) return String.valueOf((char) ('a' + k - KeyEvent.VK_A));
		if(k >= KeyEvent.VK_0 && k <= KeyEvent.VK_9) return String.valueOf((char) ('0' + k - KeyEvent.VK_0));
		switch(k){
			case KeyEvent.VK_UP: return "up"; case KeyEvent.VK_DOWN: return "down"; case KeyEvent.VK_LEFT: return "left"; case KeyEvent.VK_RIGHT: return "right";
			case KeyEvent.VK_SPACE: return "space"; case KeyEvent.VK_ENTER: return "return"; case KeyEvent.VK_ESCAPE: return "escape";
			case KeyEvent.VK_BACK_SPACE: return "backspace"; case KeyEvent.VK_DELETE: return "delete"; case KeyEvent.VK_SHIFT: return "shift";
			case KeyEvent.VK_CONTROL: return "control"; case KeyEvent.VK_ALT: return "option"; case KeyEvent.VK_META: return "command";
		}
		return null;
	}
	/** A controller control (GamepadHost's names: button 3, hat up, x+) as the actions name it */
	static String padName(String control){
		if(control == null) return null;
		String c = control.trim().toLowerCase(java.util.Locale.ROOT);
		if(c.startsWith("button ")) return "pad " + c.substring(7).trim();
		if(c.startsWith("hat ")) return "pad " + c.substring(4).trim();
		if(c.endsWith("+") || c.endsWith("-")) return "pad " + c;
		return null;
	}
}
