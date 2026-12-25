import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Decoded pictures by key, up to a number of pixels: over it the ones shown longest ago are let go (they are decoded again from
 * the stack's file when they show again). A HyperCard stack can have hundreds of cards with a picture each: the player kept
 * every one it had shown, 800 cards of Squirt were 600 MB and as much again in the browser's canvases. A picture used in the
 * last 0.4 s always stays, so a card of many large pictures is not decoded again for every frame.
 */
final class RecentPictures<K> {
	/** 24 million pixels: 96 MB as ints (a hundred cards of 640 x 480 with their backgrounds), as much in the page's copies */
	static final long PIXELS = 24L << 20;
	static final long IN_USE = 400_000_000L;

	private static final class Entry { final HzImage image; long used; Entry(HzImage image) { this.image = image; } }
	private final LinkedHashMap<K, Entry> map = new LinkedHashMap<>(64, 0.75f, true); // (the one used longest ago first)
	private final long budget, inUse;
	private long pixels;

	RecentPictures() { this(PIXELS, IN_USE); }
	RecentPictures(long budget, long inUseNanos) { this.budget = budget; this.inUse = inUseNanos; }

	synchronized HzImage get(K key) {
		Entry e = map.get(key);
		if (e == null) return null;
		e.used = System.nanoTime();
		return e.image;
	}

	synchronized void put(K key, HzImage image) {
		remove(key);
		Entry e = new Entry(image);
		e.used = System.nanoTime();
		map.put(key, e);
		pixels += size(image);
		if (pixels <= budget) return;
		for (Iterator<Entry> i = map.values().iterator(); i.hasNext() && pixels > budget; ) {
			Entry old = i.next();
			if (old == e || e.used - old.used < inUse) break; // (the others were used later still)
			if (size(old.image) == 0) continue;
			pixels -= size(old.image);
			i.remove();
		}
	}

	synchronized void remove(K key) { Entry e = map.remove(key); if (e != null) pixels -= size(e.image); }
	synchronized void removeIf(Predicate<K> which) {
		for (Iterator<Map.Entry<K, Entry>> i = map.entrySet().iterator(); i.hasNext(); ) {
			Map.Entry<K, Entry> e = i.next();
			if (which.test(e.getKey())) { pixels -= size(e.getValue().image); i.remove(); }
		}
	}
	synchronized long pixels() { return pixels; }
	private static long size(HzImage i) { return (long) i.width * i.height; }
}
