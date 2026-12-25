import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * hz migrate (FORMAT-VERSIONING-SPEC-ja.md, stage 3): stacks of an earlier format brought to the current one in place, many
 * at a time - the stacks given, and the stacks in the folders given (not inside a stack). Each is opened as HyperZebra opens
 * it (StackMigration); one that needed a step is first copied to Stack Backups as it was, then written in the current form,
 * as a stack file, a stack folder or a text-form folder as it was. A stack of this format is left as it is (not even
 * rewritten); one saved by a newer HyperZebra is never written (StackFormat). --dry-run only says what it would do.
 * One line a stack on standard output (--json: one JSON object for all of them, for hz mcp's migrate_stacks); exit 1 when a
 * stack could not be read or written.
 */
final class HzMigrate {
	private HzMigrate() {}

	static int main(String[] args) throws Exception {
		boolean dry = false, json = false;
		List<File> given = new ArrayList<>();
		for (String a : args) {
			if (a.equals("--dry-run") || a.equals("-n")) dry = true;
			else if (a.equals("--json")) json = true;
			else if (a.startsWith("-")) { System.err.println("hz migrate: unknown option " + a); return usage(); }
			else given.add(new File(a));
		}
		if (given.isEmpty()) return usage();
		List<File> stacks = new ArrayList<>();
		for (File f : given) {
			if (!f.exists()) { System.err.println("hz migrate: no such file or folder: " + f.getPath()); return HzCli.USAGE; }
			collect(f.getAbsoluteFile(), stacks, true);
		}
		// (the session sends the interpreter's own prints aside: the report goes to the real standard output)
		PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
		List<Object> report = new ArrayList<>();
		if (stacks.isEmpty() && !json) { out.println("no stacks found"); return HzCli.OK; }
		CliSession session = new CliSession(false);
		session.setUp("en", false);
		int converted = 0, current = 0, tooNew = 0, failed = 0;
		for (File f : stacks) {
			Outcome o;
			try {
				o = one(session, f, dry);
				switch (o.kind) { case CONVERTED: converted++; break; case CURRENT: current++; break; case TOO_NEW: tooNew++; break; default: failed++; }
			} catch (Exception | LinkageError e) {
				failed++;
				String why = e.getMessage() == null ? e.toString() : e.getMessage();
				o = new Outcome(Kind.FAILED, "failed: " + f.getPath() + ": " + why);
				o.error = why;
			}
			if (json) {
				Map<String, Object> m = LspJson.obj("path", f.getPath(), "outcome", o.kind == Kind.CONVERTED && dry ? "would convert" : o.kind.word);
				if (o.steps != null) m.put("steps", o.steps);
				if (o.format != null) m.put("format", o.format);
				if (o.backup != null) m.put("asItWas", o.backup);
				if (o.error != null) m.put("error", o.error);
				report.add(m);
			} else out.println(o.line);
		}
		if (json) {
			Map<String, Object> m = LspJson.obj("stacks", report, "dryRun", dry, "converted", converted, "upToDate", current, "tooNew", tooNew, "failed", failed);
			if (converted > 0 && !dry) m.put("backups", StackBackup.folder().getPath());
			out.println(LspJson.write(m));
		} else out.println((dry ? "would convert " : "converted ") + converted + ", up to date " + current + ", too new " + tooNew + ", failed " + failed
			+ (converted > 0 && !dry ? " (the files as they were: " + StackBackup.folder().getPath() + ")" : ""));
		return failed > 0 ? HzCli.FAILED : HzCli.OK;
	}

	enum Kind {
		CONVERTED("converted"), CURRENT("up to date"), TOO_NEW("too new"), FAILED("failed");
		final String word;
		Kind(String word) { this.word = word; }
	}

	static final class Outcome {
		final Kind kind; final String line;
		/** The steps done (or due), the stack's format line (too new), the copy as it was, why it failed */
		String steps, format, backup, error;
		Outcome(Kind kind, String line) { this.kind = kind; this.line = line; }
		Outcome with(String steps, String format, String backup) { this.steps = steps; this.format = format; this.backup = backup; return this; }
	}

	/** One stack: opened from a copy; converted and written back when a step was due. */
	static Outcome one(CliSession session, File original, boolean dry) throws Exception {
		// a stack file (ZIP) is opened as the folder of its files, so that the save writes there and it is packed again here
		File copy = original.isFile() ? unzipped(original) : session.copyOf(original, true);
		CliSession.clearGlobals();
		OStack st = session.open(copy, false);
		String path = original.getPath();
		if (st.tooNew != null) return new Outcome(Kind.TOO_NEW, "too new: " + path + " (" + StackFormat.describe(st) + "): left as it is").with(null, StackFormat.describe(st), null);
		if (st.migrated == null) return new Outcome(Kind.CURRENT, "up to date: " + path + " (format " + st.fileFormat + ")").with(null, "format " + st.fileFormat, null);
		String steps = String.join(", ", st.migrated);
		if (dry) return new Outcome(Kind.CONVERTED, "would convert: " + path + " (" + steps + ")").with(steps, null, null);
		// the working copy written first (the user's file untouched if that fails), then the user's file copied as it was,
		// then the copy put in its place
		st.migrationBackup = copy; // (XMLwrite's own copy of the working copy is not wanted: the user's file is kept below)
		st.changed = true;
		st.userEdited = true;
		XMLwrite w = XMLwrite.withoutAutosave(st);
		if (!w.saveStackNow()) {
			Outcome o = new Outcome(Kind.FAILED, "failed: " + path + ": " + (w.lastError == null ? "could not be written" : w.lastError)).with(steps, null, null);
			o.error = w.lastError == null ? "could not be written" : w.lastError;
			return o;
		}
		File kept = StackBackup.keep(original, st.migrated);
		st.migrationBackup = kept;
		File folder = st.file.getAbsoluteFile().getParentFile();
		if (StackBundle.isTextForm(original)) StackBundle.writeTextForm(folder, original);
		else if (original.isDirectory()) CliSession.copyTree(folder.toPath(), original.toPath());
		else StackBundle.packFolder(folder, original);
		return new Outcome(Kind.CONVERTED, "converted: " + path + " (" + steps + "); as it was: " + kept.getPath()).with(steps, null, kept.getPath());
	}

	/** A stack file's files in a new temporary folder named as the file (X.hzb/_stack.xml …): that folder. */
	static File unzipped(File hzb) throws java.io.IOException {
		java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("hz-migrate-").resolve(hzb.getName());
		java.nio.file.Files.createDirectories(dir);
		try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.FileInputStream(hzb))) {
			for (java.util.zip.ZipEntry e; (e = in.getNextEntry()) != null; ) {
				java.nio.file.Path to = dir.resolve(e.getName()).normalize();
				if (!to.startsWith(dir)) throw new java.io.IOException("an entry outside the stack: " + e.getName());
				if (e.isDirectory()) { java.nio.file.Files.createDirectories(to); continue; }
				java.nio.file.Files.createDirectories(to.getParent());
				java.nio.file.Files.copy(in, to);
			}
		}
		return dir.toFile();
	}

	/** The stacks at {@code f}: itself when it is one, else (a folder) the stacks in it, not looking inside a stack. */
	static void collect(File f, List<File> into, boolean named) {
		if (StackBundle.inWorkBase(f)) { // (HyperZebra's working copies of open stacks: the app writes them, and a stack's own file is what to convert)
			if (named) System.err.println("hz migrate: a working copy in HyperZebra's Open Stacks folder, not converted: " + f.getPath());
			return;
		}
		if (isStack(f)) { into.add(f); return; }
		if (!f.isDirectory()) {
			if (named) System.err.println("hz migrate: not a HyperZebra stack: " + f.getPath());
			return;
		}
		File[] kids = f.listFiles();
		if (kids == null) return;
		Arrays.sort(kids);
		for (File k : kids) if (!k.getName().startsWith(".")) collect(k, into, false);
	}

	/** A stack file (.hzb ZIP), a stack folder (with _stack.xml) or a text-form folder (with hzstack.txt). */
	static boolean isStack(File f) {
		if (f.isFile()) return f.getName().toLowerCase(Locale.ROOT).endsWith(".hzb") && StackBundle.isPacked(f);
		return f.isDirectory() && (StackBundle.isTextForm(f) || new File(f, "_stack.xml").isFile());
	}

	static int usage() {
		System.err.println("usage: hz migrate [--dry-run] [--json] <stack or folder>…");
		return HzCli.USAGE;
	}
}
