import java.io.File;

/**
 * What a classic program changed on its disks in the player (the Web export of an application, step 3): the player's files
 * live in the browser's memory, so the page keeps the changed ones (IndexedDB) and gives them back on its next visit. This
 * looks over the disks' folders now and then (a stat of each file: cheap in memory) and tells the sink of each file that is
 * new or changed (its bytes: a document, its "._name" resource fork, a preferences file) and each that went away (deleted,
 * renamed: the old name goes, the new one comes). Folders are told too, as their path with a "/" at the end, so a folder
 * the program made comes back empty.
 *
 * A file that changed is sent once it has stood still for one look (a save in several writes is not sent half done), or
 * after SETTLE_NANOS at the latest (a log written all the time). The same bytes again are not sent (a CRC of what was).
 *
 *   ClassicFiles files = new ClassicFiles(roots, sink);
 *   files.start();         // what is there now (the application's files as the page gave them): nothing sent
 *   files.check(false);    // now and then
 *   files.check(true);     // at the end: everything changed is sent now
 */
final class ClassicFiles {
	/** Where the changes go (WebHost: messages to the page) */
	interface Sink {
		void keep(String path, byte[] bytes);
		void drop(String path);
	}
	/** The largest file kept (the page would keep it in memory as well) */
	static final long LIMIT = 32L << 20;
	/** A file changing all the time is sent this long after its first change at the latest */
	static final long SETTLE_NANOS = 3_000_000_000L;

	private static final class Seen {
		long length, modified, crc = -1;
		/** a change not sent yet: the stamp it had the look before, when it was first seen (nanos) */
		long pendingLength = -1, pendingModified, pendingSince;
		boolean folder;
	}

	final java.util.List<File> roots;
	final Sink sink;
	private final java.util.Map<String, Seen> known = new java.util.HashMap<>();
	/** Files and folders sent and dropped, bytes sent (the page's figures) */
	int kept, dropped;
	long keptBytes;
	/** Files left out (over LIMIT): their paths, told once */
	final java.util.Set<String> tooLarge = new java.util.HashSet<>();
	/** nanoTime (the player's clock) */
	java.util.function.LongSupplier clock = System::nanoTime;

	ClassicFiles(java.util.List<File> roots, Sink sink) { this.roots = roots; this.sink = sink; }

	/** What is there now, nothing sent */
	void start() {
		known.clear();
		for (File r : roots) walk(r, (path, f, folder) -> {
			Seen s = new Seen();
			s.folder = folder;
			if (!folder) { s.length = f.length(); s.modified = f.lastModified(); }
			known.put(path, s);
		});
	}

	private interface Visit { void at(String path, File f, boolean folder); }
	private static void walk(File dir, Visit v) {
		File[] list = dir.listFiles();
		if (list == null) return;
		for (File f : list) {
			String p = path(f);
			if (f.isDirectory()) { v.at(p + "/", f, true); walk(f, v); }
			else if (f.isFile()) v.at(p, f, false);
		}
	}
	static String path(File f) { return f.getAbsolutePath().replace('\\', '/'); }

	/** Looks once: sends what changed and stood still (all that changed when now), drops what went; how many it told */
	int check(boolean now) {
		long t = clock.getAsLong();
		java.util.Set<String> seen = new java.util.HashSet<>();
		int[] told = {0};
		for (File r : roots) walk(r, (path, f, folder) -> {
			seen.add(path);
			Seen s = known.get(path);
			if (folder) {
				if (s == null) { s = new Seen(); s.folder = true; known.put(path, s); sink.keep(path, new byte[0]); kept++; told[0]++; }
				return;
			}
			long length = f.length(), modified = f.lastModified();
			if (s != null && !s.folder && s.length == length && s.modified == modified && s.pendingLength < 0) return; // as it was
			if (s == null || s.folder) { s = new Seen(); s.length = -1; known.put(path, s); }
			boolean still = s.pendingLength == length && s.pendingModified == modified;
			if (s.pendingLength < 0) s.pendingSince = t;
			if (!now && !still && t - s.pendingSince < SETTLE_NANOS) { s.pendingLength = length; s.pendingModified = modified; return; }
			s.pendingLength = -1;
			s.length = length; s.modified = modified;
			if (length > LIMIT) { tooLarge.add(path); return; }
			byte[] bytes;
			try { bytes = Files68k.read(f); } catch (java.io.IOException e) { return; }
			java.util.zip.CRC32 c = new java.util.zip.CRC32();
			c.update(bytes, 0, bytes.length);
			long crc = c.getValue() ^ ((long) bytes.length << 32);
			if (crc == s.crc) return; // the same bytes again
			s.crc = crc;
			sink.keep(path, bytes);
			kept++; keptBytes += bytes.length; told[0]++;
		});
		for (java.util.Iterator<java.util.Map.Entry<String, Seen>> i = known.entrySet().iterator(); i.hasNext(); ) {
			java.util.Map.Entry<String, Seen> e = i.next();
			if (seen.contains(e.getKey())) continue;
			i.remove();
			sink.drop(e.getKey());
			dropped++; told[0]++;
		}
		return told[0];
	}
}
