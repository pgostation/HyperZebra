import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.EventQueue;
import java.awt.FlowLayout;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;

/**
 * A Godot project's folder opened in HyperZebra: File > Open Stack, or dropped on the card window or the launcher
 * (GODOT-INTEROP-SPEC-ja.md §11.1). One HyperZebra exported (hz/hzgodot.json) comes back: into the stack it was exported
 * from (what was changed in Godot; what was changed on both sides is chosen one by one, §9.1) or as a new stack. One made
 * in Godot becomes a new stack (GodotProjectImport, in a process of its own: it makes the stack as the core's stack) or its
 * pictures, sounds and models go into the open stack (AssetBrowser).
 */
final class GodotOpen {
	private GodotOpen() {}

	/** Whether a file is a Godot project's folder */
	static boolean isProject(File f) {
		return f != null && f.isDirectory() && new File(f, "project.godot").isFile();
	}

	/** Dropped on the card window: a Godot project's folder alone opens here (else false: the drop goes on) */
	static boolean dropped(List<File> files) {
		if (files.size() != 1 || !isProject(files.get(0))) return false;
		File f = files.get(0);
		EventQueue.invokeLater(() -> open(f));
		return true;
	}

	/** The folder of a Godot project opened (EDT) */
	static void open(File folder) {
		if (PCARD.pc == null) return;
		File f = folder.getAbsoluteFile();
		if (new File(f, GodotExport.RECORD).isFile()) back(f);
		else made(f);
	}

	// ------------------------------------------------------------------------------------------------ exported by HyperZebra

	private static void back(File folder) {
		String name = recordedName(folder);
		File stack = null;
		try { if (LauncherStore.enabled) stack = LauncherStore.get().stackExportedTo(folder); } catch (RuntimeException e) { /* none known */ }
		if (stack != null && !stack.exists()) stack = null;
		String into = International.t("Into the Stack"), asNew = International.t("As a New Stack…");
		GDialog.clicked = "";
		new GDialog(PCARD.pc, International.t("“{0}” is a Godot project made from the stack “{1}”. Bring what was changed in Godot back:", folder.getName(), name)
			+ (stack != null ? "\r" + stack.getPath() : ""), null, International.t("Cancel"), asNew, into);
		if (asNew.equals(GDialog.clicked)) asNewStack(folder, name);
		else if (into.equals(GDialog.clicked)) intoStack(folder, stack);
	}

	/** The stack's name the project's record keeps */
	private static String recordedName(File folder) {
		try {
			String json = Files.readString(new File(folder, GodotExport.RECORD).toPath(), StandardCharsets.UTF_8);
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"stack\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
			if (m.find()) return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
		} catch (IOException e) { /* the folder's name */ }
		return folder.getName();
	}

	private static void asNewStack(File folder, String name) {
		File target = chooseNew(folder.getParentFile(), safe(name) + ".hzb");
		if (target == null) return;
		GodotReturn.Result r;
		PCARD.pc.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		try {
			r = GodotReturn.read(folder);
			GodotReturn.write(r, target, false);
		} catch (IOException | XmlException | RuntimeException e) {
			failed(International.t("Could not bring the project back."), e);
			return;
		} finally {
			PCARD.pc.setCursor(Cursor.getDefaultCursor());
		}
		List<String> lines = new ArrayList<>();
		sinceExport(lines, r);
		for (GodotExport.Issue i : r.issues) lines.add(i.toString());
		done(International.t("The project is a new stack.") + "\r" + target.getPath()
			+ "\r" + International.t("{0} change(s) made in Godot.", r.edits.size()), lines, target);
	}

	private static void intoStack(File folder, File stack) {
		if (stack == null) {
			JFileChooser c = new JFileChooser(folder.getParentFile());
			c.setDialogTitle(International.t("Choose the stack the project was made from"));
			c.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
			if (PCARD.showFileChooser(c, PCARD.pc, false, false) != JFileChooser.APPROVE_OPTION || c.getSelectedFile() == null) return;
			stack = c.getSelectedFile();
		}
		final File target = stack.getName().equals("_stack.xml") ? stack.getParentFile() : stack;
		boolean open = isOpen(target);
		GodotReturn.Result r;
		GodotReturn.Merge m;
		PCARD.pc.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		try {
			if (open) save(PCARD.pc.stack);
			r = GodotReturn.read(folder);
			m = GodotReturn.merge(r, folder, target, p -> null);
		} catch (IOException | XmlException | StackFiles.NotAStack | RuntimeException e) {
			failed(International.t("Could not bring the project back."), e);
			return;
		} finally {
			PCARD.pc.setCursor(Cursor.getDefaultCursor());
		}
		if (!m.conflicts.isEmpty()) {
			Map<String, String> take = chooseConflicts(m.conflicts);
			if (take == null) return;
			try { m = GodotReturn.merge(r, folder, target, take::get); }
			catch (IOException | XmlException | StackFiles.NotAStack | RuntimeException e) { failed(International.t("Could not bring the project back."), e); return; }
			if (!m.conflicts.isEmpty()) { failed(International.t("Could not bring the project back."), new IOException(String.join("\n", m.conflicts))); return; }
		}
		if (m.fromGodot.isEmpty() && m.decided.isEmpty()) {
			// (what is not taken, as a generated script changed by hand, is still said, and kept in hz/conflicts/ as the
			// command line's return keeps it)
			if (!r.handEdited.isEmpty()) {
				try { GodotReturn.taken(r, folder); }
				catch (IOException | RuntimeException e) { failed(International.t("Could not bring the project back."), e); return; }
			}
			List<String> lines = new ArrayList<>();
			for (GodotExport.Issue i : r.issues) lines.add(i.toString());
			done(International.t("Nothing new was changed in Godot."), lines, null);
			return;
		}
		final GodotReturn.Result read = r;
		final GodotReturn.Merge merged = m;
		if (!open) {
			if (write(folder, read, merged)) report(read, merged, target);
			return;
		}
		// the stack on show: closed, the changes put in, opened again
		String go = International.t("Continue");
		GDialog.clicked = "";
		new GDialog(PCARD.pc, International.t("The stack is closed while the changes are put in, and opened again."), null, International.t("Cancel"), null, go);
		if (!go.equals(GDialog.clicked)) return;
		PCARD.closeCurrentStack();
		Thread t = new Thread(() -> {
			long until = System.currentTimeMillis() + 20000;
			while (System.currentTimeMillis() < until && isOpen(target)) {
				try { Thread.sleep(100); } catch (InterruptedException e) { return; }
			}
			EventQueue.invokeLater(() -> {
				if (isOpen(target)) { failed(International.t("Could not bring the project back."), new IOException(International.t("The stack did not close."))); return; }
				if (!write(folder, read, merged)) return;
				openStack(target);
				report(read, merged, null);
			});
		}, "Godot project back");
		t.setDaemon(true);
		t.start();
	}

	private static boolean write(File folder, GodotReturn.Result r, GodotReturn.Merge m) {
		try {
			GodotReturn.writeInto(m, r.stackName);
			GodotReturn.taken(r, folder);
			return true;
		} catch (IOException | XmlException | RuntimeException e) {
			failed(International.t("Could not bring the project back."), e);
			return false;
		}
	}

	private static void report(GodotReturn.Result r, GodotReturn.Merge m, File openable) {
		List<String> lines = new ArrayList<>();
		for (String p : m.fromGodot) lines.add("godot\t" + p);
		for (String p : m.decided) lines.add("decided\t" + p);
		// the stack's own changes kept, so that the count in the message can be found in the list (2026-12-08)
		for (String p : m.fromStack) lines.add("stack\t" + p);
		sinceExport(lines, r);
		for (GodotExport.Issue i : r.issues) lines.add(i.toString());
		for (GodotExport.Issue i : m.issues) lines.add(i.toString());
		// (a conflict decided for the stack is one of the stack's changes kept, not one from Godot)
		long forStack = m.decided.stream().filter(d -> d.endsWith("\tstack")).count();
		done(International.t("What was changed in Godot is in the stack.") + "\r"
			+ International.t("{0} from Godot, {1} changed in the stack kept.", m.fromGodot.size() + m.decided.size() - forStack, m.fromStack.size() + forStack), lines, openable);
	}

	/**
	 * What was changed in Godot, as measured from the export (the scenes keep what was exported): after a return that took
	 * some of it, those are listed again, so they are said to be since the export (what this return took is the godot and
	 * decided lines)
	 */
	private static void sinceExport(List<String> lines, GodotReturn.Result r) {
		if (r.edits.isEmpty()) return;
		lines.add("changed in Godot since the export:");
		for (String e : r.edits) lines.add("  " + e);
	}

	/** What was changed both in Godot and in the stack: which to keep, one by one (null: cancelled) */
	private static Map<String, String> chooseConflicts(List<String> conflicts) {
		String godot = International.t("Godot's change"), stack = International.t("The stack's change");
		DefaultTableModel model = new DefaultTableModel(new Object[] {International.t("Changed in Both"), International.t("Which to keep")}, 0) {
			@Override public boolean isCellEditable(int row, int column) { return column == 1; }
		};
		for (String c : conflicts) {
			int tab = c.indexOf('\t');
			model.addRow(new Object[] {tab < 0 ? c : c.substring(0, tab) + " — " + c.substring(tab + 1), godot});
		}
		JTable table = new JTable(model);
		table.setRowHeight(Math.max(table.getRowHeight(), 22));
		JComboBox<String> which = new JComboBox<>(new String[] {godot, stack});
		table.getColumnModel().getColumn(1).setCellEditor(new javax.swing.DefaultCellEditor(which));
		table.getColumnModel().getColumn(0).setPreferredWidth(480);
		table.getColumnModel().getColumn(1).setPreferredWidth(120);
		JDialog d = new JDialog(PCARD.pc, International.t("Changed in Both"), true);
		d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
		JPanel p = new JPanel(new BorderLayout(0, 8));
		p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		p.add(new JLabel(International.t("These were changed both in Godot and in the stack since the export. Choose which to keep:")), BorderLayout.NORTH);
		JScrollPane sp = new JScrollPane(table);
		sp.setPreferredSize(new java.awt.Dimension(620, Math.min(360, 40 + 22 * conflicts.size())));
		p.add(sp, BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		JButton cancel = new JButton(International.t("Cancel")), ok = new JButton(International.t("Put In"));
		boolean[] chosen = {false};
		cancel.addActionListener(e -> d.dispose());
		ok.addActionListener(e -> { if (table.isEditing()) table.getCellEditor().stopCellEditing(); chosen[0] = true; d.dispose(); });
		buttons.add(cancel);
		buttons.add(ok);
		p.add(buttons, BorderLayout.SOUTH);
		d.setContentPane(p);
		d.getRootPane().setDefaultButton(ok);
		d.pack();
		d.setLocationRelativeTo(PCARD.pc);
		d.setVisible(true);
		if (!chosen[0]) return null;
		Map<String, String> take = new HashMap<>();
		for (int i = 0; i < conflicts.size(); i++) {
			String c = conflicts.get(i);
			int tab = c.indexOf('\t');
			take.put(tab < 0 ? c : c.substring(0, tab), stack.equals(model.getValueAt(i, 1)) ? "stack" : "godot");
		}
		return take;
	}

	// ------------------------------------------------------------------------------------------------ made in Godot

	private static void made(File folder) {
		boolean canTake = PCARD.pc.stack != null && PCARD.pc.stack.curCard != null && !PCARD.pc.stack.cantModify && GLauncher.openStack() != null;
		String make = International.t("Make a Stack…"), take = International.t("Take Assets…");
		GDialog.clicked = "";
		new GDialog(PCARD.pc, canTake
			? International.t("“{0}” is a Godot project. Make it into a stack, or take its pictures, sounds and models into this stack?", folder.getName())
			: International.t("“{0}” is a Godot project. Make it into a stack?", folder.getName()),
			null, International.t("Cancel"), canTake ? take : null, make);
		if (take.equals(GDialog.clicked)) AssetBrowser.open(folder);
		else if (make.equals(GDialog.clicked)) makeStack(folder);
	}

	private static void makeStack(File folder) {
		GodotProjectImport.Plan plan;
		String guess;
		try {
			plan = GodotProjectImport.plan(folder);
			guess = GodotProjectImport.guessedLicense(folder);
		} catch (IOException | RuntimeException e) {
			failed(International.t("Could not make a stack from the Godot project."), e);
			return;
		}
		// the scenes that become cards, and whose the project is
		JDialog d = new JDialog(PCARD.pc, International.t("Make a Stack from a Godot Project"), true);
		d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
		p.add(left(new JLabel(plan.name + " — " + plan.width + "×" + plan.height)));
		p.add(javax.swing.Box.createVerticalStrut(8));
		p.add(left(new JLabel(International.t("Each scene checked becomes a card:"))));
		List<JCheckBox> boxes = new ArrayList<>();
		JPanel scenes = new JPanel();
		scenes.setLayout(new BoxLayout(scenes, BoxLayout.Y_AXIS));
		for (GodotProjectImport.Scene s : plan.scenes) {
			JCheckBox b = new JCheckBox(s.name + " — res://" + s.path, s.chosen);
			b.setToolTipText(s.why);
			boxes.add(b);
			scenes.add(b);
		}
		JScrollPane sp = new JScrollPane(scenes);
		sp.setPreferredSize(new java.awt.Dimension(520, Math.min(260, 30 + 26 * plan.scenes.size())));
		sp.setAlignmentX(0);
		p.add(sp);
		if (plan.madeByScripts) {
			p.add(javax.swing.Box.createVerticalStrut(6));
			p.add(left(new JLabel(International.t("Its scenes are made by its scripts: the cards have what the scene files hold."))));
		}
		p.add(javax.swing.Box.createVerticalStrut(10));
		JPanel whose = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		whose.add(new JLabel(International.t("Whose is it:") + " "));
		JComboBox<String> licence = new JComboBox<>();
		for (String[] c : AssetLicenses.CHOICES) if (!c[1].equals(AssetLicenses.UNKNOWN)) licence.addItem(c[0]);
		licence.setEditable(true);
		licence.setSelectedItem(guess != null ? guess : "");
		whose.add(licence);
		p.add(left(whose));
		p.add(left(new JLabel(International.t("Own work: its scripts are kept in the stack, with drafts in HyperZebraTalk. Otherwise only their names are kept."))));
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		JButton cancel = new JButton(International.t("Cancel")), ok = new JButton(International.t("Make…"));
		boolean[] chosen = {false};
		cancel.addActionListener(e -> d.dispose());
		ok.addActionListener(e -> {
			String l = String.valueOf(licence.getSelectedItem()).trim();
			if (l.isEmpty() || AssetLicenses.classOf(l).equals(AssetLicenses.UNKNOWN)) {
				new GDialog(PCARD.pc, International.t("Choose whose the project is (Own work when it is yours)."), null, "OK", null, null);
				return;
			}
			chosen[0] = true;
			d.dispose();
		});
		buttons.add(cancel);
		buttons.add(ok);
		buttons.setAlignmentX(0);
		p.add(buttons);
		d.setContentPane(p);
		d.getRootPane().setDefaultButton(ok);
		d.pack();
		d.setLocationRelativeTo(PCARD.pc);
		d.setVisible(true);
		if (!chosen[0]) return;
		File target = chooseNew(folder.getParentFile(), safe(plan.name) + ".hzb");
		if (target == null) return;
		// hz godot import in a process of its own (this Java and class path)
		List<String> command = new ArrayList<>();
		command.add(java.nio.file.Path.of(System.getProperty("java.home"), "bin", File.separatorChar == '\\' ? "java.exe" : "java").toString());
		command.add("-Djava.awt.headless=true");
		command.add("-cp");
		command.add(System.getProperty("java.class.path"));
		command.add("HzCli");
		command.add("godot");
		command.add("import");
		command.add(folder.getPath());
		command.add(target.getPath());
		command.add("--license");
		command.add(String.valueOf(licence.getSelectedItem()).trim());
		for (int i = 0; i < plan.scenes.size(); i++) {
			GodotProjectImport.Scene s = plan.scenes.get(i);
			if (boxes.get(i).isSelected() != s.chosen) { command.add(boxes.get(i).isSelected() ? "--scene" : "--not-scene"); command.add("res://" + s.path); }
		}
		PCARD.pc.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		Thread t = new Thread(() -> {
			StringBuilder all = new StringBuilder();
			int code;
			try {
				Process pr = new ProcessBuilder(command).redirectErrorStream(true).start();
				try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(pr.getInputStream(), StandardCharsets.UTF_8))) {
					for (String line; (line = r.readLine()) != null; ) {
						all.append(line).append('\n');
					}
				}
				code = pr.waitFor();
			} catch (IOException | InterruptedException e) {
				all.append(e.getMessage());
				code = -1;
			}
			final String text = all.toString();
			final int exit = code;
			EventQueue.invokeLater(() -> {
				PCARD.pc.setCursor(Cursor.getDefaultCursor());
				if (exit != 0 || !target.exists()) { failed(International.t("Could not make a stack from the Godot project."), new IOException(text.strip())); return; }
				List<String> lines = new ArrayList<>();
				int taken = 0, changed = 0, left = 0;
				for (String l : text.split("\n")) {
					if (l.startsWith("taken\t")) taken++;
					else if (l.startsWith("changed\t")) changed++;
					else if (l.startsWith("left\t")) left++;
					else continue;
					lines.add(l);
				}
				done(International.t("The stack was made from the Godot project.") + "\r" + target.getPath() + "\r"
					+ International.t("{0} made, {1} changed on the way, {2} not made.", taken, changed, left), lines, target);
			});
		}, "Godot project to stack");
		t.setDaemon(true);
		t.start();
	}

	// ------------------------------------------------------------------------------------------------ the rest

	private static javax.swing.JComponent left(javax.swing.JComponent c) {
		c.setAlignmentX(0);
		return c;
	}

	private static String safe(String name) {
		String n = name == null || name.isBlank() ? "Untitled" : name.replace('/', '_').replace(':', '_');
		return n.endsWith(".hzb") ? n.substring(0, n.length() - 4) : n;
	}

	/** A new stack file's place (null: cancelled); a name taken already is said, and the place asked again */
	private static File chooseNew(File dir, String name) {
		File proposed = new File(dir, name);
		while (true) {
			JFileChooser c = new JFileChooser(proposed.getParentFile());
			c.setDialogTitle(International.t("Save the stack as"));
			c.setDialogType(JFileChooser.SAVE_DIALOG);
			c.setSelectedFile(proposed);
			if (PCARD.showFileChooser(c, PCARD.pc, true, false) != JFileChooser.APPROVE_OPTION || c.getSelectedFile() == null) return null;
			File f = c.getSelectedFile();
			if (!f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb")) f = new File(f.getPath() + ".hzb");
			if (!f.exists()) return f;
			new GDialog(PCARD.pc, PCARD.pc.intl.getDialogText("A file or folder with that name already exists. Choose another name.") + "\r" + f.getPath(), null, "OK", null, null);
			proposed = f;
		}
	}

	/** Whether the stack (its file or folder) is the one on show */
	private static boolean isOpen(File stack) {
		File open = GLauncher.openStack();
		return open != null && LauncherStore.identity(open).equals(LauncherStore.identity(stack));
	}

	/** The stack on show saved, so that what is merged is what the author sees */
	private static void save(OStack stack) throws IOException {
		if (PCARD.pc.tool != null) PaintTool.saveCdPictures();
		XMLwrite writer = stack.saveXML;
		if (writer == null) return;
		synchronized (writer) {
			if (!writer.saveIfNeeded()) throw new IOException(writer.lastError != null ? writer.lastError : International.t("The stack could not be saved."));
		}
	}

	private static void failed(String what, Exception e) {
		PCARD.pc.setCursor(Cursor.getDefaultCursor());
		new GDialog(PCARD.pc, what + "\r" + (e instanceof IllegalArgumentException ? ModelError.text(e) : String.valueOf(e.getMessage())), null, "OK", null, null);
	}

	/** The end: what was done, its list (a text window) and the stack to open */
	private static void done(String message, List<String> lines, File openable) {
		String list = International.t("List…"), open = International.t("Open");
		GDialog.clicked = "";
		new GDialog(PCARD.pc, message, null, lines.isEmpty() ? null : list, openable != null ? open : null, "OK");
		if (list.equals(GDialog.clicked)) {
			// the list, with the stack still to open from it (the message's Open is gone with the message)
			javax.swing.JTextArea area = new javax.swing.JTextArea(String.join("\n", lines), 20, 90);
			area.setEditable(false);
			area.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12));
			area.setCaretPosition(0);
			JDialog d = new JDialog(PCARD.pc, "Godot", false);
			d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
			JPanel p = new JPanel(new BorderLayout(0, 8));
			p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
			p.add(new JLabel("<html>" + message.replace("&", "&amp;").replace("<", "&lt;").replace("\r", "<br>") + "</html>"), BorderLayout.NORTH);
			p.add(new JScrollPane(area), BorderLayout.CENTER);
			JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
			JButton close = new JButton(International.t("Close"));
			close.addActionListener(e -> d.dispose());
			if (openable != null) {
				JButton o = new JButton(open);
				o.addActionListener(e -> { d.dispose(); openStack(openable); });
				buttons.add(o);
			}
			buttons.add(close);
			p.add(buttons, BorderLayout.SOUTH);
			d.setContentPane(p);
			d.getRootPane().setDefaultButton(close);
			d.pack();
			d.setLocationRelativeTo(PCARD.pc);
			d.setVisible(true);
		} else if (open.equals(GDialog.clicked) && openable != null) {
			openStack(openable);
		}
	}

	/** The stack opened as one the user opens (a drop): not as a script's open stack, which the sandbox asks about */
	private static void openStack(File stack) {
		PCARD.openFiles(java.util.Collections.singletonList(stack), false);
	}
}
