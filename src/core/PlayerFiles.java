import java.io.File;
import java.util.function.Predicate;

/**
 * The file dialogs of the web player (ask file, answer file, a 68K external's Standard File): the player's own files - the
 * stack's folder in the page, kept by the browser - to choose from, a file the user brings in from the computer (Upload…),
 * and a name to save as. "Save to Computer…" also hands the file to the browser as a download once the script has written it.
 */
final class PlayerFiles {
	private PlayerFiles() {}

	/** the largest file Upload… takes (the player keeps it in memory) */
	static final int UPLOAD_LIMIT = 32 << 20;

	/** The folder scripts' files go in: the stack's (open file "x" finds x there) */
	static File documentsFolder() {
		File f = new File(TTalk.resolveFilePath("x")).getAbsoluteFile().getParentFile();
		return f != null ? f : new File("/stacks");
	}
	/** A name typed for a file: no folders in it (":" and "/" become "-"), at most 31 characters as on HFS */
	static String fileName(String typed) {
		String n = typed == null ? "" : typed.trim().replace(':', '-').replace('/', '-');
		while (n.startsWith(".")) n = n.substring(1);
		return n.length() > 31 ? n.substring(0, 31) : n;
	}

	/** The name to save as, in the folder (a dialog with a name field); a name that is there already is replaced only when the
	 *  user says so. Null for Cancel */
	static File save(PlayerHost host, File folder, String prompt, String name) {
		String[] reply = new String[1];
		name = fileName(name);
		while (true) {
			int n = host.dialog("askFile", prompt, new String[] {International.t("Cancel"), International.t("Save"), International.t("Save to Computer…")}, name, reply);
			if (n != 2 && n != 3) return null;
			name = fileName(reply[0]);
			if (name.isEmpty()) continue;
			File f = new File(folder, name);
			if (f.isDirectory()) continue;
			if (f.exists() && host.dialog("answer", International.t("Replace existing “{0}”?", name),
					new String[] {International.t("Cancel"), International.t("Replace")}, null, new String[1]) != 2) continue;
			String path = pathOf(f);
			if (n == 3) toComputer.add(path); else toComputer.remove(path);
			return f;
		}
	}

	/** New Stack…: the name of a stack that is not there yet, as the file it is to be; null for Cancel */
	static File newStack(PlayerHost host, File folder) {
		String name = "";
		while (true) {
			String[] reply = new String[1];
			if (host.dialog("ask", International.t("New stack name:"), new String[] {International.t("Cancel"), "OK"}, name, reply) != 2) return null;
			name = fileName(reply[0]);
			if (name.isEmpty()) continue;
			File f = new File(folder, name.toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") ? name : name + ".hzb");
			if (!f.exists()) return f;
			host.dialog("answer", International.t("A file with that name already exists. Choose another name."), new String[] {"OK"}, null, new String[1]);
		}
	}

	/** One of the player's files under the folder the predicate takes, or one the user brings in from the computer (Upload…),
	 *  which is kept beside them; null for Cancel */
	static File choose(PlayerHost host, File folder, String prompt, Predicate<File> accept) {
		java.util.List<String> names = new java.util.ArrayList<>();
		list(folder, "", accept, names, 0);
		java.util.Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
		String[] reply = new String[1];
		int n = host.dialog("answerFile", prompt, new String[] {International.t("Cancel"), International.t("Open"), International.t("Upload…")}, String.join("\n", names), reply);
		if (n == 2 && reply[0] != null && names.contains(reply[0])) return new File(folder, reply[0]);
		if (n != 3 || reply[0] == null) return null;
		// a file from the computer: its name and size, then its bytes from the page
		String[] f = reply[0].split("\n", 2);
		String name = fileName(f[0]);
		int size = -1;
		try { size = f.length > 1 ? Integer.parseInt(f[1].trim()) : -1; } catch (NumberFormatException e) {}
		if (size > UPLOAD_LIMIT) { host.dialog("answer", International.t("The file is too large to open here."), new String[] {"OK"}, null, new String[1]); return null; }
		byte[] bytes = !name.isEmpty() && size >= 0 ? host.upload(size) : null;
		if (bytes == null) return null;
		File into = new File(folder, name);
		try (java.io.FileOutputStream o = new java.io.FileOutputStream(into)) { o.write(bytes); }
		catch (java.io.IOException e) { return null; }
		host.keepFile(pathOf(into), bytes);
		return into;
	}
	/** The files under folder (its folders a few levels down), by their paths from it: the ones the predicate takes (a stack's
	 *  .hzb, packed or a folder, is a file here). The player's own folders (lang, _unpacked, a stack's working folder) are left out */
	private static void list(File folder, String prefix, Predicate<File> accept, java.util.List<String> out, int depth) {
		File[] list = folder.listFiles();
		if (list == null) return;
		for (File f : list) {
			String name = f.getName();
			if (name.startsWith(".") || name.startsWith("_") || name.equals("lang")) continue;
			if (f.isDirectory() && !isStack(f)) { if (depth < 3) list(f, prefix + name + "/", accept, out, depth + 1); continue; }
			if (accept.test(f)) out.add(prefix + name);
		}
	}
	static boolean isStack(File f) { return f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb"); }
	static String pathOf(File f) { return f.getAbsolutePath().replace('\\', '/'); }

	// ---- "Save to Computer…": the file goes to the browser's downloads once the script or external is done writing it

	private static final java.util.Set<String> toComputer = new java.util.HashSet<>();
	private static final java.util.Set<String> written = new java.util.LinkedHashSet<>();
	/** A script or a 68K external closed a file it wrote (UiHost.scriptFileWritten) */
	static void written(File f) { String p = pathOf(f); if (toComputer.contains(p)) written.add(p); }
	/** No handler runs: the files written since go to the computer (one written in several goes, once) */
	static void idle(PlayerHost host) {
		if (written.isEmpty()) return;
		for (String p : written) {
			File f = new File(p);
			try { if (f.isFile()) host.download(f.getName(), Platform.get().readAllBytes(f)); } catch (java.io.IOException e) { System.out.println("Could not read " + p + ": " + e.getMessage()); }
		}
		written.clear();
	}
	/** Another page's player starts (tests) */
	static void clear() { toComputer.clear(); written.clear(); }
}
