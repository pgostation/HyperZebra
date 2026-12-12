import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;

/**
 * File > Extensions…: third-party extensions on the desktop (EXTENSIONS-ja.md). Three tabs: the open stack's declarations
 * (add, remove, carry in the stack, update the lock, install what is missing), what is installed in HyperZebra HD (install
 * from a file, remove, approve the permissions), and the registries (search, install, the list of registries). Also the
 * dialog that asks the user to approve an extension's permissions the first time a stack uses it ({@link #approve}).
 */
final class ExtensionsWindow {
	private ExtensionsWindow() {}

	private static JDialog window;

	/** The desktop's approver (StackExtensions.approver): approved before, else asked (a no is kept for the session) */
	private static final java.util.Set<String> refused = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
	static boolean approve(OStack st, ThirdPartyExtension x) {
		if (ExtensionStore.approved(x)) return true;
		if (Sandbox.allowsEverything()) return true;
		if (x.digest == null || refused.contains(x.digest) || java.awt.GraphicsEnvironment.isHeadless()) return false;
		boolean[] yes = {false};
		Runnable ask = () -> yes[0] = askApproval(st, x);
		if (SwingUtilities.isEventDispatchThread()) ask.run();
		else try { SwingUtilities.invokeAndWait(ask); } catch (Exception e) { e.printStackTrace(); }
		try {
			if (yes[0]) ExtensionStore.setApproved(x, true);
			else refused.add(x.digest);
		} catch (IOException e) { System.err.println("[extensions] " + e.getMessage()); }
		return yes[0];
	}
	private static boolean askApproval(OStack st, ThirdPartyExtension x) {
		StringBuilder b = new StringBuilder();
		b.append(International.t("The stack “{0}” uses the extension “{1}” {2}, which asks for:", st == null ? "" : st.name, x.name, x.version)).append("\n\n");
		for (String p : x.permissions) b.append("  • ").append(ExtensionStore.describe(p)).append('\n');
		b.append('\n').append(International.t("Publisher: {0}", x.publisher.isEmpty() ? "—" : x.publisher)).append('\n');
		b.append(ExtensionStore.trustText(x)).append('\n').append('\n');
		b.append(International.t("Each file, host or program is still asked for when it uses one. Without these permissions it runs, but everything outside the stack is refused."));
		String allow = International.t("Allow"), deny = International.t("Don't Allow");
		int a = JOptionPane.showOptionDialog(PCARD.pc, b.toString(), International.t("Extension Permissions"), JOptionPane.DEFAULT_OPTION,
			JOptionPane.WARNING_MESSAGE, null, new Object[] {deny, allow}, deny);
		return a == 1;
	}

	static void openWindow(Frame owner) {
		if (window != null) window.dispose();
		JDialog d = new JDialog(owner, International.t("Extensions"), false);
		window = d;
		JTabbedPane tabs = new JTabbedPane();
		OStack stack = PCARD.pc == null ? null : PCARD.pc.stack;
		Runnable[] reloadAll = new Runnable[1];
		List<Runnable> reloads = new ArrayList<>();
		reloadAll[0] = () -> { for (Runnable r : reloads) r.run(); };
		if (stack != null) tabs.addTab(International.t("This Stack"), stackTab(d, stack, reloads, reloadAll));
		tabs.addTab(International.t("Installed"), installedTab(d, reloads, reloadAll));
		tabs.addTab(International.t("Registries"), registryTab(d, stack, reloadAll));
		d.getContentPane().add(tabs);
		d.setSize(new Dimension(640, 420));
		d.setLocationRelativeTo(owner);
		d.setVisible(true);
	}

	private static JList<String> list(DefaultListModel<String> model) {
		JList<String> l = new JList<>(model);
		l.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		l.setVisibleRowCount(10);
		return l;
	}
	private static void error(JDialog d, Exception e) {
		JOptionPane.showMessageDialog(d, e.getMessage(), International.t("Extensions"), JOptionPane.ERROR_MESSAGE);
	}
	private static void info(JDialog d, List<String> lines) {
		if (!lines.isEmpty()) JOptionPane.showMessageDialog(d, String.join("\n", lines), International.t("Extensions"), JOptionPane.INFORMATION_MESSAGE);
	}
	private static JPanel buttons(JButton... bs) {
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT));
		for (JButton b : bs) p.add(b);
		return p;
	}

	// ---- the stack's declarations

	private static JPanel stackTab(JDialog d, OStack stack, List<Runnable> reloads, Runnable[] reloadAll) {
		DefaultListModel<String> model = new DefaultListModel<>();
		List<StackExtensions.Declared> rows = new ArrayList<>();
		JList<String> l = list(model);
		JLabel note = new JLabel(" ");
		Runnable reload = () -> {
			model.clear(); rows.clear();
			for (String o : stack.extensions) if (!StackExtensions.isThirdParty(o)) { model.addElement(o + "   " + International.t("(official: Export for Web…)")); rows.add(null); }
			Map<String,StackExtensions.Locked> locks = StackExtensions.locks(stack);
			for (StackExtensions.Declared dc : StackExtensions.declared(stack)) {
				StackExtensions.Locked lock = locks.get(dc.id());
				String where;
				try {
					ThirdPartyExtension x = ExtensionStore.resolve(stack, dc, lock);
					where = x == null ? International.t("not installed")
						: (ExtensionStore.carries(stack, dc.id()) ? International.t("carried by the stack") : International.t("installed")) + " " + x.version
						+ (x.permissions.isEmpty() ? "" : " · " + (ExtensionStore.approved(x) ? International.t("permissions allowed") : International.t("permissions not allowed")));
				} catch (IOException e) { where = International.t("problem: {0}", e.getMessage()); }
				model.addElement(dc.id() + "@" + dc.range() + "   " + International.t("lock: {0}", lock == null ? "—" : lock.version()) + "   " + where);
				rows.add(dc);
			}
			note.setText(stack.changed ? International.t("Save the stack to keep the changes.") : " ");
		};
		reloads.add(reload);
		reload.run();
		JButton add = new JButton(International.t("Add…")), remove = new JButton(International.t("Remove")), update = new JButton(International.t("Update")),
			missing = new JButton(International.t("Install Missing"));
		JCheckBox carry = new JCheckBox(International.t("Carry in the stack (it opens on any computer and in the browser)"));
		Runnable enable = () -> {
			int i = l.getSelectedIndex();
			StackExtensions.Declared dc = i < 0 || i >= rows.size() ? null : rows.get(i);
			remove.setEnabled(dc != null);
			carry.setEnabled(dc != null);
			carry.setSelected(dc != null && ExtensionStore.carries(stack, dc.id()));
		};
		l.addListSelectionListener(e -> enable.run());
		enable.run();
		add.addActionListener(e -> {
			List<ThirdPartyExtension> all = ExtensionStore.installed();
			if (all.isEmpty()) { JOptionPane.showMessageDialog(d, International.t("Nothing is installed: install one in the Installed or Registries tab first."), International.t("Extensions"), JOptionPane.INFORMATION_MESSAGE); return; }
			ThirdPartyExtension pick = (ThirdPartyExtension) JOptionPane.showInputDialog(d, International.t("The extension to use in this stack:"), International.t("Extensions"),
				JOptionPane.PLAIN_MESSAGE, null, all.toArray(), all.get(all.size() - 1));
			if (pick == null) return;
			String range = JOptionPane.showInputDialog(d, International.t("Versions it may use (^1.2: 1.2 and later 1.x; 1.2.3: only that one):"), "^" + pick.version);
			if (range == null) return;
			try { ExtensionStore.addTo(stack, pick, range.trim(), false); }
			catch (IOException ex) { error(d, ex); }
			reloadAll[0].run();
		});
		remove.addActionListener(e -> {
			int i = l.getSelectedIndex();
			if (i < 0 || rows.get(i) == null) return;
			try { ExtensionStore.uncarry(stack, rows.get(i).id()); } catch (IOException ex) { error(d, ex); }
			StackExtensions.undeclare(stack, rows.get(i).id());
			reloadAll[0].run();
		});
		carry.addActionListener(e -> {
			int i = l.getSelectedIndex();
			if (i < 0 || rows.get(i) == null) return;
			StackExtensions.Declared dc = rows.get(i);
			try {
				if (carry.isSelected()) {
					ThirdPartyExtension x = ExtensionStore.resolve(stack, dc, StackExtensions.locks(stack).get(dc.id()));
					if (x == null) throw new IOException(International.t("The extension {0} ({1}) that this stack uses is not installed.", dc.id(), dc.range()));
					ExtensionStore.carry(stack, x);
					StackExtensions.lock(stack, x);
				} else ExtensionStore.uncarry(stack, dc.id());
				stack.changed = true;
			} catch (IOException ex) { error(d, ex); }
			int keep = i;
			reloadAll[0].run();
			if (keep < model.size()) l.setSelectedIndex(keep);
		});
		update.addActionListener(e -> background(d, () -> {
			List<String> failures = new ArrayList<>();
			List<String> changed = ExtensionStore.update(stack, true, failures);
			List<String> lines = new ArrayList<>();
			for (String c : changed) lines.add(International.t("Locked to {0}", c));
			lines.addAll(failures);
			if (lines.isEmpty()) lines.add(International.t("Every extension is at the newest version its range allows."));
			return lines;
		}, reloadAll[0]));
		missing.addActionListener(e -> background(d, () -> {
			List<String> failures = new ArrayList<>();
			List<String> lines = new ArrayList<>();
			for (String g : ExtensionStore.installMissing(stack, failures)) lines.add(International.t("Installed {0}", g));
			lines.addAll(failures);
			if (lines.isEmpty()) lines.add(International.t("Everything the stack uses is here."));
			return lines;
		}, reloadAll[0]));
		JPanel p = new JPanel(new BorderLayout());
		p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		p.add(new JScrollPane(l), BorderLayout.CENTER);
		JPanel south = new JPanel(new BorderLayout());
		south.add(carry, BorderLayout.NORTH);
		south.add(buttons(add, remove, update, missing), BorderLayout.CENTER);
		south.add(note, BorderLayout.SOUTH);
		p.add(south, BorderLayout.SOUTH);
		return p;
	}

	// ---- installed

	private static JPanel installedTab(JDialog d, List<Runnable> reloads, Runnable[] reloadAll) {
		DefaultListModel<String> model = new DefaultListModel<>();
		List<ThirdPartyExtension> rows = new ArrayList<>();
		JList<String> l = list(model);
		JTextArea details = new JTextArea(6, 40);
		details.setEditable(false);
		details.setLineWrap(true);
		details.setWrapStyleWord(true);
		Runnable reload = () -> {
			model.clear(); rows.clear();
			for (ThirdPartyExtension x : ExtensionStore.installed()) {
				model.addElement(x.name + " " + x.version + "   (" + x.id + ")   " + ExtensionStore.trustText(x));
				rows.add(x);
			}
			details.setText("");
		};
		reloads.add(reload);
		reload.run();
		JButton fromFile = new JButton(International.t("Install from File…")), remove = new JButton(International.t("Remove")),
			approve = new JButton(International.t("Allow Permissions")), revoke = new JButton(International.t("Revoke Permissions"));
		Runnable enable = () -> {
			int i = l.getSelectedIndex();
			ThirdPartyExtension x = i < 0 ? null : rows.get(i);
			remove.setEnabled(x != null);
			approve.setEnabled(x != null && !x.permissions.isEmpty() && !ExtensionStore.approved(x));
			revoke.setEnabled(x != null && ExtensionStore.approved(x));
			if (x == null) { details.setText(""); return; }
			StringBuilder b = new StringBuilder();
			if (!x.description.isEmpty()) b.append(x.description).append('\n');
			b.append(International.t("Publisher: {0}", x.publisher.isEmpty() ? "—" : x.publisher));
			if (!x.license.isEmpty()) b.append("   ").append(International.t("License: {0}", x.license));
			b.append('\n').append(International.t("Words: {0}", x.words.isEmpty() ? "—" : String.join(", ", x.wordNames))).append('\n');
			b.append(International.t("Permissions: {0}", x.permissions.isEmpty() ? International.t("none") : "")).append('\n');
			for (String p : x.permissions) b.append("  • ").append(ExtensionStore.describe(p)).append('\n');
			if (x.signedBy != null) b.append(International.t("Publisher key: {0}", ExtensionStore.fingerprint(x.signedBy))).append('\n');
			b.append(x.digest);
			details.setText(b.toString());
			details.setCaretPosition(0);
		};
		l.addListSelectionListener(e -> enable.run());
		enable.run();
		fromFile.addActionListener(e -> {
			JFileChooser c = new JFileChooser();
			c.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
			c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(International.t("HyperZebra extensions (.hzext)"), "hzext"));
			if (c.showOpenDialog(d) != JFileChooser.APPROVE_OPTION) return;
			installFile(d, c.getSelectedFile());
			reloadAll[0].run();
		});
		remove.addActionListener(e -> {
			int i = l.getSelectedIndex();
			if (i < 0) return;
			ThirdPartyExtension x = rows.get(i);
			try { ExtensionStore.remove(x.id, x.version); } catch (IOException ex) { error(d, ex); }
			reloadAll[0].run();
		});
		approve.addActionListener(e -> {
			int i = l.getSelectedIndex();
			if (i < 0) return;
			ThirdPartyExtension x = rows.get(i);
			if (askApproval(null, x)) try { ExtensionStore.setApproved(x, true); } catch (IOException ex) { error(d, ex); }
			enable.run();
		});
		revoke.addActionListener(e -> {
			int i = l.getSelectedIndex();
			if (i < 0) return;
			try { ExtensionStore.setApproved(rows.get(i), false); } catch (IOException ex) { error(d, ex); }
			enable.run();
		});
		JPanel p = new JPanel(new BorderLayout(0, 6));
		p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		p.add(new JScrollPane(l), BorderLayout.CENTER);
		JPanel south = new JPanel(new BorderLayout());
		south.add(new JScrollPane(details), BorderLayout.CENTER);
		south.add(buttons(fromFile, remove, approve, revoke), BorderLayout.SOUTH);
		p.add(south, BorderLayout.SOUTH);
		return p;
	}

	/** An .hzext the user chose or dropped: installed after showing what it is and what it asks for */
	static void installFile(java.awt.Component parent, File f) {
		try {
			ThirdPartyExtension x = ExtensionStore.readFile(f);
			StringBuilder b = new StringBuilder();
			b.append(International.t("Install the extension “{0}” {1} ({2})?", x.name, x.version, x.id)).append("\n\n");
			b.append(International.t("Publisher: {0}", x.publisher.isEmpty() ? "—" : x.publisher)).append('\n').append(ExtensionStore.trustText(x)).append('\n');
			b.append(International.t("Permissions: {0}", x.permissions.isEmpty() ? International.t("none") : "")).append('\n');
			for (String p : x.permissions) b.append("  • ").append(ExtensionStore.describe(p)).append('\n');
			if (JOptionPane.showConfirmDialog(parent, b.toString(), International.t("Extensions"), JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
			ExtensionStore.installFile(f);
		} catch (IOException ex) {
			JOptionPane.showMessageDialog(parent, ex.getMessage(), International.t("Extensions"), JOptionPane.ERROR_MESSAGE);
		}
	}

	// ---- registries

	private static JPanel registryTab(JDialog d, OStack stack, Runnable[] reloadAll) {
		DefaultListModel<String> model = new DefaultListModel<>();
		List<Object[]> rows = new ArrayList<>();
		JList<String> l = list(model);
		JTextField query = new JTextField(20);
		JButton search = new JButton(International.t("Search")), install = new JButton(International.t("Install")), useHere = new JButton(International.t("Install and Use in This Stack")),
			registries = new JButton(International.t("Registries…"));
		useHere.setEnabled(stack != null);
		Runnable run = () -> {
			String q = query.getText();
			search.setEnabled(false);
			new Thread(() -> {
				List<String> failures = new ArrayList<>();
				List<ExtensionStore.Listing> found = ExtensionStore.search(q, failures);
				SwingUtilities.invokeLater(() -> {
					search.setEnabled(true);
					model.clear(); rows.clear();
					for (ExtensionStore.Listing li : found) {
						if (li.releases().isEmpty()) continue;
						ExtensionStore.Release r = li.releases().get(li.releases().size() - 1);
						model.addElement(li.name() + " " + r.version() + "   (" + li.id() + ")" + (li.publisher().isEmpty() ? "" : "   " + li.publisher())
							+ (li.description().isEmpty() ? "" : " — " + li.description()) + (r.permissions().isEmpty() ? "" : "   [" + String.join(", ", r.permissions()) + "]"));
						rows.add(new Object[] {li, r});
					}
					if (ExtensionStore.registries().isEmpty()) model.addElement(International.t("No registries yet: add one with Registries…"));
					for (String f : failures) model.addElement("⚠ " + f);
				});
			}, "extension registry").start();
		};
		search.addActionListener(e -> run.run());
		query.addActionListener(e -> run.run());
		java.util.function.Consumer<Boolean> doInstall = here -> {
			int i = l.getSelectedIndex();
			if (i < 0 || i >= rows.size()) return;
			ExtensionStore.Listing li = (ExtensionStore.Listing) rows.get(i)[0];
			ExtensionStore.Release r = (ExtensionStore.Release) rows.get(i)[1];
			background(d, () -> {
				ThirdPartyExtension x = ExtensionStore.download(li, r);
				List<String> lines = new ArrayList<>();
				lines.add(International.t("Installed {0}", x.key()) + " — " + ExtensionStore.trustText(x));
				if (here && stack != null) { ExtensionStore.addTo(stack, x, null, false); lines.add(International.t("This stack uses it now (save the stack to keep it).")); }
				return lines;
			}, reloadAll[0]);
		};
		install.addActionListener(e -> doInstall.accept(false));
		useHere.addActionListener(e -> doInstall.accept(true));
		registries.addActionListener(e -> {
			JTextArea a = new JTextArea(String.join("\n", ExtensionStore.registries()), 6, 40);
			int ok = JOptionPane.showConfirmDialog(d, new Object[] {International.t("One registry a line: the URL (or folder) of its index.json."), new JScrollPane(a)},
				International.t("Registries"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
			if (ok != JOptionPane.OK_OPTION) return;
			try { ExtensionStore.setRegistries(List.of(a.getText().split("\n"))); } catch (IOException ex) { error(d, ex); }
			run.run();
		});
		JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
		top.add(query); top.add(search); top.add(registries);
		JPanel p = new JPanel(new BorderLayout());
		p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		p.add(top, BorderLayout.NORTH);
		p.add(new JScrollPane(l), BorderLayout.CENTER);
		p.add(buttons(install, useHere), BorderLayout.SOUTH);
		return p;
	}

	interface Work { List<String> run() throws IOException; }
	/** Network work off the event thread; its lines shown at the end */
	private static void background(JDialog d, Work w, Runnable then) {
		new Thread(() -> {
			List<String> lines;
			try { lines = w.run(); } catch (IOException | RuntimeException e) { lines = List.of(String.valueOf(e.getMessage())); }
			List<String> shown = lines;
			SwingUtilities.invokeLater(() -> { if (then != null) then.run(); info(d, shown); });
		}, "extensions").start();
	}
}
