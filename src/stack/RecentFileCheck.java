/**
 * How long a display cache (Rsrc's decoded icons, PictureCache's card pictures) may trust its last look at a file while a
 * script runs. Each `set icon` and each `go` used to read the file's attributes again: a few µs on macOS, far more on
 * Windows (HCspdmetor0.1 card move 2149 on a Ryzen 5 vs 19905 on an M4 Pro). On the script thread (TTalk) a check younger than
 * {@link #REUSE_NANOS} is reused; anywhere else (the EDT: editors, the resource editor, paints; tests that change a file and
 * look at once) every look checks the file, as before. TTalk.idle cannot tell: a go returns it to true while the handler runs.
 * What HyperZebra writes itself invalidates the caches directly; a file changed behind its back shows within 250 ms.
 */
final class RecentFileCheck {
	static final long REUSE_NANOS = 250_000_000L;

	private RecentFileCheck() {}

	private static final java.util.concurrent.ConcurrentHashMap<String, long[]> directories = new java.util.concurrent.ConcurrentHashMap<>();

	/** Whether {@code dir} is a folder, the answer reused as above (an entry: {checked nanos, 1 = folder}). */
	static boolean directoryExists(java.io.File dir) {
		String key = dir.getPath();
		long[] seen = directories.get(key);
		if(seen!=null && fresh(seen[0])) return seen[1]==1;
		long start = System.nanoTime();
		boolean exists = dir.isDirectory();
		UiHost.get().edtTraceFileCheck(Math.max(1, System.nanoTime()-start));
		if(directories.size()>256) directories.clear();
		directories.put(key, new long[]{System.nanoTime(), exists ? 1 : 0});
		return exists;
	}

	/** Whether a check made at {@code checkedNanos} (System.nanoTime) still holds. */
	static boolean fresh(long checkedNanos) {
		if(!(Thread.currentThread() instanceof TTalk)) return false;
		boolean fresh = System.nanoTime()-checkedNanos < REUSE_NANOS;
		if(fresh) UiHost.get().edtTraceFileCheck(-1);
		return fresh;
	}
}
