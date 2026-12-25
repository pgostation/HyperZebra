import java.io.IOException;
import java.util.List;

/**
 * The files of a stack the web page downloads after the stack has started. Export for Web leaves a stack's big pictures,
 * sounds and 3D models that its first card does not use out of its .hzb and puts them beside the page (WebLater); the page
 * fetches them while the stack plays, and one the player reads before it came is fetched at once while the player waits for
 * it (player.js laterChannel, worker.js laterFiles). The browser player gives them here by the stack's storage name (its
 * path under the player's /stacks folder, HeadlessStacks.storageName) and their path in the stack. Elsewhere there are none.
 */
final class LaterFiles {
	private LaterFiles() {}

	/** Where the later files come from (the browser player: WebLaterFiles; a test: the export's folder on the disk) */
	interface Source {
		/** The paths in that stack of its files that come later; empty when none */
		List<String> paths(String store);
		/** The bytes of one of them, waiting for them if they have not come yet; null when they cannot be had */
		byte[] take(String store, String path);
	}

	/** Set by the player when the page has later files; null: none */
	static Source source;

	/** base with the later files of that stack among its files: read when first asked for (and kept: the page gives them once) */
	static StackSource with(StackSource base, String store) {
		final Source src = source;
		if (src == null || base == null) return base;
		List<String> list = src.paths(store);
		if (list == null || list.isEmpty()) return base;
		final java.util.Set<String> later = new java.util.LinkedHashSet<>(list);
		final java.util.Map<String, byte[]> got = new java.util.HashMap<>();
		return new StackSource() {
			@Override String name() { return base.name(); }
			@Override byte[] read(String path) throws IOException {
				byte[] b = base.read(path);
				if (b != null || !later.contains(path)) return b;
				synchronized (got) {
					// (null kept too: a file the page could not get is not asked for again at each read)
					if (!got.containsKey(path)) got.put(path, src.take(store, path));
					return got.get(path);
				}
			}
			@Override boolean comesLater(String path) {
				if (!later.contains(path)) return false;
				synchronized (got) { return !got.containsKey(path); }
			}
			@Override Iterable<String> paths() {
				java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
				for (String p : base.paths()) all.add(p);
				all.addAll(later);
				return all;
			}
		};
	}

	/** Whether that file of that stack comes later (HeadlessStacks.unpacked leaves it out of the folder it writes) */
	static boolean later(String store, String path) {
		Source src = source;
		if (src == null) return false;
		List<String> list = src.paths(store);
		return list != null && list.contains(path);
	}
}
