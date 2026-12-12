import java.awt.Cursor;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import javax.swing.JFileChooser;

/**
 * File > Export > "Export for Godot…" (GODOT-INTEROP-SPEC-ja.md §11.1): the stack, its unsaved changes saved first, as a
 * Godot 4 project in a folder (GodotExport, the same as hz godot export). Exporting into the same folder again writes only
 * what changed; files changed in Godot since are written over only when the author says so.
 */
final class GodotExportMenu {
	private GodotExportMenu() {}

	/** The folder each stack (by its file) was last exported to, this session: the next export offers it */
	private static final Map<String, File> lastFolder = new HashMap<>();

	static void exportFromMenu() {
		OStack stack = PCARD.pc == null ? null : PCARD.pc.stack;
		if (stack == null || stack.file == null) return;
		International intl = PCARD.pc.intl;
		if (PCARD.pc.tool != null) PaintTool.saveCdPictures();
		String key = stack.file.getAbsolutePath();
		String name = stack.name == null || stack.name.isEmpty() ? "Untitled" : stack.name.replace('/', '_').replace(':', '_');
		JFileChooser chooser = new JFileChooser();
		File was = lastFolder.get(key);
		if (was == null) was = storedFolder(stack);
		if (was != null && was.getParentFile() != null) {
			chooser.setCurrentDirectory(was.getParentFile());
			chooser.setSelectedFile(was);
		} else {
			File dir = GMenuBrowse.stackChooserDirectory(stack.file);
			if (dir != null) chooser.setCurrentDirectory(dir);
			chooser.setSelectedFile(new File(name + " Godot"));
		}
		chooser.setDialogTitle(intl.getDialogText("Save the Godot project as"));
		chooser.setDialogType(JFileChooser.SAVE_DIALOG);
		chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
		if (PCARD.showFileChooser(chooser, PCARD.pc, true, false) != JFileChooser.APPROVE_OPTION) return;
		File out = chooser.getSelectedFile();
		if (out == null) return;
		if (out.isFile()) {
			new GDialog(PCARD.pc, intl.getDialogText("A file or folder with that name already exists. Choose another name.") + "\r" + out.getPath(), null, "OK", null, null);
			return;
		}
		PCARD.pc.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		GodotExport.Result built;
		GodotExport.Written w;
		try {
			built = build(stack);
			w = GodotExport.write(built, out, false);
			if (!w.changedInGodot.isEmpty()) {
				PCARD.pc.setCursor(Cursor.getDefaultCursor());
				StringBuilder m = new StringBuilder(International.t("{0} file(s) of the project were changed since the last export (in Godot). Write over them?", w.changedInGodot.size()));
				int shown = 0;
				for (String p : w.changedInGodot) { if (shown++ == 8) { m.append("\r…"); break; } m.append("\r• ").append(p); }
				m.append('\r').append(intl.getDialogText("To keep them, bring the project back into a stack first (hz godot import)."));
				String over = intl.getDialogText("Write Over");
				GDialog.clicked = "";
				new GDialog(PCARD.pc, m.toString(), null, intl.getDialogText("Cancel"), over, null);
				if (!over.equals(GDialog.clicked)) return;
				PCARD.pc.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
				w = GodotExport.write(built, out, true);
			}
		} catch (IOException | XmlException | StackFiles.NotAStack | IllegalStateException e) {
			PCARD.pc.setCursor(Cursor.getDefaultCursor());
			new GDialog(PCARD.pc, intl.getDialogText("Could not export the stack for Godot.") + "\r" + e.getMessage(), null, "OK", null, null);
			return;
		} finally {
			PCARD.pc.setCursor(Cursor.getDefaultCursor());
		}
		lastFolder.put(key, out.getAbsoluteFile());
		remember(stack, out.getAbsoluteFile());
		report(intl, out, w);
	}

	/** The folder the stack was last exported to (its settings: LauncherStore's godotFolder), or null */
	private static File storedFolder(OStack stack) {
		AppSettings s = StackSettings.of(StackTranslation.fileOf(stack));
		return s == null || s.godotFolder == null ? null : new File(s.godotFolder);
	}

	/** The folder kept in the stack's settings: the next export offers it, and from now on the Script Editor marks the
	 *  lines of the stack's scripts that do not run in Godot (marksLines) */
	private static void remember(OStack stack, File out) {
		File f = StackTranslation.fileOf(stack);
		if (f == null || !LauncherStore.enabled) return;
		try {
			LauncherStore store = LauncherStore.get();
			AppSettings was = store.settingsFor(f);
			boolean first = was == null || was.godotFolder == null;
			AppSettings s = was == null ? new AppSettings() : was.copy();
			s.godotFolder = out.getPath();
			store.putSettings(f, s);
			if (first) ScriptEditor.recheckAll();
		} catch (RuntimeException e) {
			e.printStackTrace();
		}
	}

	/** Whether the Script Editor marks the lines of this stack's scripts that do not run in Godot: it was exported for Godot here */
	static boolean marksLines(OStack stack) {
		if (stack == null) return false;
		try { return storedFolder(stack) != null; } catch (RuntimeException e) { return false; }
	}

	/** The project of the open stack, its unsaved changes saved first (nothing written) */
	static GodotExport.Result build(OStack stack) throws IOException, XmlException, StackFiles.NotAStack {
		XMLwrite writer = stack.saveXML;
		Object lock = writer != null ? writer : stack;
		synchronized (lock) { // the autosave does not write while the stack is read
			if (writer != null && !writer.saveIfNeeded()) throw new IOException(writer.lastError != null ? writer.lastError : International.t("The stack could not be saved."));
			File host = StackBundle.host(stack.file); // …/X.hzb/_stack.xml for a single-file stack: its name, not the working folder's
			return GodotExport.build(stack.file, GodotExport.nameOf(host != null ? host : stack.file));
		}
	}

	/** What was written, and what of the stack does not run in Godot */
	private static void report(International intl, File out, GodotExport.Written w) {
		GodotExport.Result r = w.result;
		StringBuilder m = new StringBuilder(intl.getDialogText("The stack was exported as a Godot project."));
		m.append('\r').append(out.getPath());
		m.append('\r').append(International.t("{0} file(s) written, {1} unchanged.", w.written, w.unchanged));
		if (r.lines > 0) m.append('\r').append(International.t("{0} of {1} script lines run in Godot. A handler stops at a line that does not, and says so.", r.compiled, r.lines));
		m.append('\r').append(intl.getDialogText("Open the folder in Godot 4.4 or later (Import in its Project Manager)."));
		File godot = godotApp();
		String open = intl.getDialogText(godot != null ? "Open in Godot" : "Show the Folder");
		String list = intl.getDialogText("List…");
		GDialog.clicked = "";
		new GDialog(PCARD.pc, m.toString(), null, r.issues.isEmpty() ? null : list, open, "OK");
		if (list.equals(GDialog.clicked)) showIssues(intl, out, r);
		else if (open.equals(GDialog.clicked)) open(out, godot);
	}

	/** The list of what was approximated, kept or not made into GDScript, in a text window (it can be copied) */
	private static void showIssues(International intl, File out, GodotExport.Result r) {
		StringBuilder b = new StringBuilder();
		b.append(r.stackName).append(": ").append(r.summary()).append("\n\n");
		for (GodotExport.Issue i : r.issues) b.append(i).append('\n');
		javax.swing.JTextArea area = new javax.swing.JTextArea(b.toString(), 24, 90);
		area.setEditable(false);
		area.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12));
		area.setCaretPosition(0);
		javax.swing.JDialog d = new javax.swing.JDialog(PCARD.pc, intl.getDialogText("Export for Godot"), false);
		d.add(new javax.swing.JScrollPane(area));
		d.pack();
		d.setLocationRelativeTo(PCARD.pc);
		d.setVisible(true);
	}

	/** Godot's editor on the project, or the folder in the Finder / Explorer */
	private static void open(File out, File godot) {
		try {
			if (godot != null) new ProcessBuilder(godot.getPath(), "--editor", "--path", out.getAbsolutePath()).start();
			else if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().open(out);
		} catch (IOException | RuntimeException e) {
			/* (the folder stays for later) */
		}
	}

	/** Godot's program (GodotRuntime.godotProgram: HZ_GODOT, the usual places, Spotlight), or null */
	static File godotApp() {
		return GodotRuntime.godotProgram();
	}
}
