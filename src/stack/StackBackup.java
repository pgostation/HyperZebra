import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.stream.Stream;

/**
 * The stack file as it was before StackMigration brought it to the current format, copied before the stack is first
 * written (FORMAT-VERSIONING-SPEC-ja.md 2.5): HyperZebra's state folder / Stack Backups / "<name> (<steps>) <date time>" /
 * the .hzb file, the stack folder or the text-form folder as it was on disk. Written once per opened stack; when the copy
 * cannot be made the stack is not written either (XMLwrite keeps its changes for the next try).
 */
final class StackBackup {
	private StackBackup() {}

	static final String FOLDER = "Stack Backups";

	/** In an assistant's copy: the path of the stack it is of (KeptFiles moves old ones of a stack to the Trash; a copy without it stays) */
	static final String FROM = "from.txt";

	static File folder() { return new File(UiHost.get().appPathsStateDirectory(), FOLDER); }

	/** Copies the stack's file as it is on disk (not yet written since it was converted); null when done, else why not. */
	static String beforeFirstSave(OStack stack) {
		if (stack.migrated == null || stack.migrationBackup != null) return null;
		File source = sourceOf(stack);
		if (source == null || !source.exists()) return "the stack's file was not found to keep a copy of it before it is converted";
		File dest;
		try { dest = keep(source, stack.migrated); }
		catch (IOException | RuntimeException e) { return "could not keep a copy of the stack before it is converted (" + e.getMessage() + ")"; }
		stack.migrationBackup = dest;
		System.err.println("[stack] " + source.getPath() + " was brought to the current format (" + String.join(", ", stack.migrated) + "); the file as it was is kept in " + dest.getPath());
		return null;
	}

	/** Copies {@code source} (a stack file or folder) into a new folder of Stack Backups named after it and the steps; the copy. */
	static File keep(File source, java.util.List<String> steps) throws IOException {
		String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss"));
		String base = safe(stripHzb(source.getName())) + " (" + String.join(", ", steps) + ") " + stamp;
		File dir = new File(folder(), base);
		for (int n = 2; dir.exists(); n++) dir = new File(folder(), base + " " + n);
		File dest = new File(dir, source.getName());
		Files.createDirectories(dir.toPath());
		copy(source.toPath(), dest.toPath());
		return dest;
	}

	/** {@link #keep} before an AI assistant changes the stack, which happens again and again: noted, so old ones can go */
	static File keepForAssistant(File source, String requester) throws IOException {
		File dest = keep(source, java.util.List.of(requester));
		try { Files.write(new File(dest.getParentFile(), FROM).toPath(), source.getAbsolutePath().getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
		catch (IOException e) { } // (the copy is what matters; without the note it stays)
		return dest;
	}

	/** The file the user has: the .hzb (a stack file, or a text-form folder), else the stack's folder. */
	static File sourceOf(OStack stack) {
		if (stack.file == null) return null;
		File packed = StackBundle.packedOf(stack.file);
		if (packed != null) return packed;
		File f = stack.file.getAbsoluteFile();
		return f.isDirectory() ? f : f.getParentFile();
	}

	private static void copy(Path from, Path to) throws IOException {
		if (!Files.isDirectory(from)) { Files.copy(from, to, StandardCopyOption.COPY_ATTRIBUTES); return; }
		try (Stream<Path> all = Files.walk(from)) {
			for (Path p : (Iterable<Path>) all::iterator) {
				Path t = to.resolve(from.relativize(p).toString());
				if (Files.isDirectory(p)) Files.createDirectories(t);
				else Files.copy(p, t, StandardCopyOption.COPY_ATTRIBUTES);
			}
		}
	}

	private static String stripHzb(String n) { return n.toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") ? n.substring(0, n.length() - 4) : n; }

	private static String safe(String n) { return n.replaceAll("[/\\\\:]", "_"); }
}
