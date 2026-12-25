import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeSet;

/** What KeptFiles gives to the Trash: old days of Deleted Files and an assistant's old copies of a stack beyond the newest ten; nothing else. */
public class KeptFilesTest {
	static int failures;
	static void check(boolean ok, String what) { System.out.println((ok ? "ok: " : "FAIL: ") + what); if (!ok) failures++; }

	static File copyOf(File backups, String name, String from, long made) throws Exception {
		File dir = new File(backups, name);
		Files.createDirectories(dir.toPath());
		Files.writeString(new File(dir, "S.hzb").toPath(), "stack");
		if (from != null) {
			File note = new File(dir, StackBackup.FROM);
			Files.writeString(note.toPath(), from);
			note.setLastModified(made);
		}
		dir.setLastModified(made);
		return dir;
	}

	public static void main(String[] args) throws Exception {
		File root = Files.createTempDirectory("hz-kept").toFile(), deleted = new File(root, "Deleted Files"), backups = new File(root, "Stack Backups");
		long day = 86_400_000L, now = System.currentTimeMillis();
		LocalDate today = LocalDate.now();
		TreeSet<String> expected = new TreeSet<>();
		for (int age : new int[] {0, 59, 60, 61, 400}) {
			File d = new File(deleted, today.minusDays(age).toString());
			Files.createDirectories(d.toPath());
			Files.writeString(new File(d, "Report").toPath(), "x");
			if (age > 60) expected.add(d.getName());
		}
		Files.createDirectories(new File(deleted, "Repairing").toPath());
		Files.createDirectories(new File(deleted, "2020-01-01 mine").toPath());
		Files.writeString(new File(deleted, "2020-01-02").toPath(), "a file");
		for (int i = 0; i < 13; i++) { // A: 13 old copies, B: 3 old ones, C: 13 new ones
			String name = String.format("A %02d", i);
			copyOf(backups, name, "/stacks/A.hzb", now - (100 + i) * day);
			if (i >= 10) expected.add(name);
			if (i < 3) copyOf(backups, "B " + i, "/stacks/B.hzb", now - 500 * day);
			copyOf(backups, "C " + i, "/stacks/C.hzb", now - (i + 1) * day);
			copyOf(backups, "D (legacy-panels) " + i, null, now - (500 + i) * day);
		}
		TreeSet<String> given = new TreeSet<>();
		int gone = KeptFiles.sweep(deleted, backups, now, f -> given.add(f.getName()));
		check(given.equals(expected), "to the Trash: " + given + ", expected " + expected);
		check(gone == expected.size(), "all counted: " + gone);
		check(KeptFiles.sweep(deleted, backups, now, f -> false) == 0 && new File(backups, "A 12").isDirectory(), "without a Trash everything stays");
		check(KeptFiles.sweep(new File(root, "none"), new File(root, "none2"), now, f -> true) == 0, "no folders: nothing to do");

		// the copies themselves: an assistant's has the note, a conversion's has not
		File stack = new File(root, "My Stack.hzb");
		Files.writeString(stack.toPath(), "the stack");
		File assistant = StackBackup.keepForAssistant(stack, "hz mcp"), conversion = StackBackup.keep(stack, List.of("legacy-panels"));
		try {
			File note = new File(assistant.getParentFile(), StackBackup.FROM);
			check(note.isFile() && Files.readString(note.toPath()).trim().equals(stack.getAbsolutePath()), "an assistant's copy names its stack");
			check(Files.readString(assistant.toPath()).equals("the stack"), "and is the stack's file");
			check(!new File(conversion.getParentFile(), StackBackup.FROM).exists(), "a conversion's copy has no note: it stays");
		} finally {
			for (File f : List.of(assistant.getParentFile(), conversion.getParentFile(), root)) TempFiles.deleteTree(f.toPath());
		}
		System.out.println("KeptFilesTest: " + (failures == 0 ? "all passed" : failures + " failure(s)"));
		if (failures > 0) System.exit(1);
	}
}
