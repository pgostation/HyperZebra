import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;

/**
 * File > Save Data… (SAVE-INSPECT-SPEC-ja.md §3.3): the open stack's save slots, kept apart from the stack (SaveData) - each
 * slot's name, when it was written, its version and size. Export… writes a slot to a .json file, Import… reads one into a slot
 * (the slot in use is read again), Delete takes one away, Show in Finder opens the folder they are in. For the player as much
 * as the author: the stack's scripts are not asked.
 */
final class SaveDataWindow {
	private SaveDataWindow(){}

	private static JDialog window;
	private static DefaultTableModel rows;
	private static JTable table;
	private static JLabel title;
	private static String id;

	private static String t(String s){ return International.t(s); }

	static void openWindow(java.awt.Window owner){
		if(PCARD.pc == null || PCARD.pc.stack == null){ java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		if(window == null || window.getOwner() != owner) build(owner);
		refresh();
		window.setVisible(true);
		window.toFront();
	}

	private static void build(java.awt.Window owner){
		if(window != null) window.dispose();
		window = new JDialog(owner, t("Save Data"), java.awt.Dialog.ModalityType.MODELESS);
		window.setLayout(new BorderLayout(8, 8));
		title = new JLabel(" ");
		title.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 12, 0, 12));
		window.add(title, BorderLayout.NORTH);
		rows = new DefaultTableModel(new Object[]{t("Slot"), t("Last Saved"), t("Version"), t("Size")}, 0){
			@Override public boolean isCellEditable(int r, int c){ return false; }
		};
		table = new JTable(rows);
		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		window.add(new JScrollPane(table), BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		buttons.add(button("Export…", SaveDataWindow::exportSlot));
		buttons.add(button("Import…", SaveDataWindow::importSlot));
		buttons.add(button("Delete", SaveDataWindow::deleteSlot));
		buttons.add(button("Show in Finder", SaveDataWindow::showFolder));
		buttons.add(button("Close", () -> window.setVisible(false)));
		window.add(buttons, BorderLayout.SOUTH);
		window.setSize(560, 320);
		window.setLocationRelativeTo(owner);
	}
	private static JButton button(String label, Runnable r){ JButton b = new JButton(t(label)); b.addActionListener(e -> r.run()); return b; }

	/** The catalogs' texts (tools/i18n finds International.t calls): never called */
	@SuppressWarnings("unused")
	private static void labelsForCatalogs(){
		International.t("Save Data"); International.t("Slot"); International.t("Last Saved"); International.t("Version"); International.t("Size");
		International.t("Export…"); International.t("Import…"); International.t("Delete"); International.t("Show in Finder"); International.t("Close");
		International.t("This is not a save slot"); International.t("The save slot is larger than 1 MB"); International.t("Into the slot:"); International.t("none yet");
	}

	static void refresh(){
		if(window == null) return;
		id = SaveData.currentSaveId();
		rows.setRowCount(0);
		if(id == null){ title.setText(" "); return; }
		List<String[]> slots = SaveData.slotsOf(id);
		title.setText(International.t("Save data of “{0}” ({1})", PCARD.pc.stack.name, id) + (slots.isEmpty() ? " — " + t("none yet") : ""));
		java.text.DateFormat f = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
		for(String[] s : slots){
			long secs = Long.parseLong(s[1]);
			rows.addRow(new Object[]{s[0], secs == 0 ? "" : f.format(new java.util.Date(secs * 1000)), s[2], bytes(Integer.parseInt(s[3]))});
		}
		if(rows.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
	}
	private static String bytes(int n){ return n < 1024 ? n + " B" : n < 1024 * 1024 ? (n + 1023) / 1024 + " KB" : String.format("%.1f MB", n / 1048576.0); }

	private static String chosen(){
		int r = table.getSelectedRow();
		return r < 0 ? null : (String) rows.getValueAt(r, 0);
	}

	private static void exportSlot(){
		String slot = chosen();
		if(slot == null || id == null) return;
		String json = SaveData.exportSlot(id, slot);
		if(json == null) return;
		JFileChooser c = new JFileChooser();
		c.setSelectedFile(new File(PCARD.pc.stack.name + " - " + slot + ".json"));
		if(c.showSaveDialog(window) != JFileChooser.APPROVE_OPTION) return;
		try { Files.write(c.getSelectedFile().toPath(), json.getBytes(StandardCharsets.UTF_8)); }
		catch(Exception e){ JOptionPane.showMessageDialog(window, t("The save slot could not be written") + "\n" + e.getMessage()); }
	}

	private static void importSlot(){
		if(id == null) return;
		JFileChooser c = new JFileChooser();
		if(c.showOpenDialog(window) != JFileChooser.APPROVE_OPTION) return;
		File f = c.getSelectedFile();
		String json;
		try { json = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }
		catch(Exception e){ JOptionPane.showMessageDialog(window, e.getMessage()); return; }
		String guess = f.getName().replaceAll("(?i)\\.json$", "");
		int dash = guess.lastIndexOf(" - ");
		if(dash >= 0) guess = guess.substring(dash + 3);
		Object name = JOptionPane.showInputDialog(window, t("Into the slot:"), t("Import…"), JOptionPane.QUESTION_MESSAGE, null, null, guess.isEmpty() ? "1" : guess);
		if(name == null) return;
		String problem = SaveData.importSlot(id, name.toString().trim(), json);
		if(!problem.isEmpty()) JOptionPane.showMessageDialog(window, t(problem));
		refresh();
	}

	private static void deleteSlot(){
		String slot = chosen();
		if(slot == null || id == null) return;
		int answer = JOptionPane.showConfirmDialog(window, International.t("Delete the save slot “{0}”? It cannot be undone.", slot), t("Delete"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
		if(answer != JOptionPane.OK_OPTION) return;
		SaveData.deleteOutside(id, slot);
		refresh();
	}

	private static void showFolder(){
		if(id == null) return;
		File dir = new File(SaveData.Files.root(), id);
		try { if(!dir.isDirectory()) dir.mkdirs(); java.awt.Desktop.getDesktop().open(dir); } catch(Exception e){ java.awt.Toolkit.getDefaultToolkit().beep(); }
	}
}
