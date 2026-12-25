import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * What HyperZebra keeps for the user in its state folder does not pile up for good. At start-up, in the background, these go
 * to the computer's Trash (never deleted here: the user can still take them out, and empties the Trash):
 * <ul>
 * <li>a day of Deleted Files ({@link DeletedFiles}) older than {@link #DELETED_DAYS};
 * <li>a copy of a stack made before an AI assistant changed it ({@link StackBackup#keepForAssistant}) older than
 *     {@link #BACKUP_DAYS}, but never the newest {@link #BACKUPS_KEPT} of a stack.
 * </ul>
 * The copies of stacks as they were before their conversion to a newer format stay: each is the only one of its kind. So
 * does anything not named or noted as HyperZebra does it. Where the computer has no Trash, all of it stays.
 */
final class KeptFiles {
	private KeptFiles() {}

	static final int DELETED_DAYS = 60, BACKUP_DAYS = 30, BACKUPS_KEPT = 10;

	static void sweepLater() {
		Thread t = new Thread(() -> {
			try { sweep(DeletedFiles.folder(), StackBackup.folder(), System.currentTimeMillis(), KeptFiles::toTrash); }
			catch (RuntimeException e) { System.err.println("[kept files] " + e); }
		}, "HyperZebra kept files");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		t.start();
	}

	/** Gives what is old enough to {@code trash} (true: it is gone from here); how many went. */
	static int sweep(File deleted, File backups, long now, Predicate<File> trash) {
		int gone = 0;
		for (File f : old(deleted, backups, now)) if (trash.test(f)) gone++;
		return gone;
	}

	private static List<File> old(File deleted, File backups, long now) {
		List<File> old = new ArrayList<>();
		LocalDate last = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate().minusDays(DELETED_DAYS);
		for (File day : folders(deleted)) {
			try { if (LocalDate.parse(day.getName()).isBefore(last)) old.add(day); }
			catch (DateTimeParseException notADay) { }
		}
		Map<String, List<File>> byStack = new TreeMap<>();
		for (File copy : folders(backups)) {
			File note = new File(copy, StackBackup.FROM);
			if (!note.isFile()) continue;
			try { byStack.computeIfAbsent(new String(Files.readAllBytes(note.toPath()), StandardCharsets.UTF_8).trim(), k -> new ArrayList<>()).add(copy); }
			catch (IOException e) { } // (not read: it stays)
		}
		for (List<File> copies : byStack.values()) {
			copies.sort(Comparator.comparingLong(KeptFiles::made).reversed());
			for (File copy : copies.subList(Math.min(BACKUPS_KEPT, copies.size()), copies.size()))
				if (now - made(copy) > BACKUP_DAYS * 86_400_000L) old.add(copy);
		}
		return old;
	}

	/** When a copy was made: its note is written then (the stack's own file in it has the date the stack had) */
	private static long made(File copy) { return new File(copy, StackBackup.FROM).lastModified(); }

	private static File[] folders(File dir) {
		File[] all = dir.listFiles(f -> f.isDirectory() && !Files.isSymbolicLink(f.toPath()));
		return all == null ? new File[0] : all;
	}

	private static boolean toTrash(File f) {
		try {
			if (!java.awt.Desktop.isDesktopSupported()) return false;
			java.awt.Desktop desktop = java.awt.Desktop.getDesktop();
			if (!desktop.isSupported(java.awt.Desktop.Action.MOVE_TO_TRASH) || !desktop.moveToTrash(f)) return false;
			System.err.println("[kept files] " + f + " -> Trash");
			return true;
		} catch (RuntimeException e) { return false; }
	}
}
