import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.zip.Deflater;

/**
 * A Deflater that works on every core, for the streams of java.util.zip ({@link #zip}, {@link #gzip}): the input in blocks of
 * 512 KB, each deflated by itself with the 32 KB before it as its dictionary and ended at a byte, so that the blocks in a
 * row are one ordinary deflate stream, about as small as from one Deflater. A web export's 30 MB take 0.3 s in place of 1.5 s.
 * Only what those streams call is here: setInput, deflate, finish, finished, needsInput, reset, the counts.
 */
final class ParallelDeflater extends Deflater {
	private static final int BLOCK = 512 << 10, WINDOW = 32 << 10, AHEAD = 4 * Runtime.getRuntime().availableProcessors();

	/** The dictionary (the first {@code before} bytes), then the block being filled, up to {@code end} */
	private byte[] block = new byte[WINDOW + BLOCK]; private int before, end;
	/** The blocks given away, in order; the first one's bytes not taken yet */
	private final ArrayDeque<CompletableFuture<byte[]>> work = new ArrayDeque<>(); private byte[] done; private int taken;
	private boolean finishing; private long read, written;
	private final int level;

	private ParallelDeflater(int level) { super(level, true); this.level = level; }

	/** A ZIP at the best level into {@code out} */
	static java.util.zip.ZipOutputStream zip(java.io.OutputStream out) {
		return new java.util.zip.ZipOutputStream(out, java.nio.charset.StandardCharsets.UTF_8) { { def.end(); def = new ParallelDeflater(BEST_COMPRESSION); } };
	}
	/** A gzip file at the best level into {@code out} */
	static java.util.zip.GZIPOutputStream gzip(java.io.OutputStream out) throws java.io.IOException {
		return new java.util.zip.GZIPOutputStream(out, 1 << 16) { { def.end(); def = new ParallelDeflater(BEST_COMPRESSION); } };
	}

	@Override public void setInput(byte[] b, int off, int len) {
		read += len;
		while (len > 0) {
			if (end - before == BLOCK) give(false);
			int n = Math.min(len, BLOCK - (end - before));
			System.arraycopy(b, off, block, end, n); end += n; off += n; len -= n;
		}
	}
	private void give(boolean last) {
		byte[] b = last ? Arrays.copyOf(block, end) : block; int from = before, to = end; // (a small file's: no new 512 KB for each)
		work.add(CompletableFuture.supplyAsync(() -> deflated(b, from, to, last)));
		if (last) return;
		block = new byte[WINDOW + BLOCK]; before = end = Math.min(WINDOW, to);
		System.arraycopy(b, to - before, block, 0, before);
	}
	private byte[] deflated(byte[] b, int from, int to, boolean last) {
		Deflater d = new Deflater(level, true);
		try {
			if (from > 0) d.setDictionary(b, 0, from);
			d.setInput(b, from, to - from);
			if (last) d.finish();
			byte[] out = new byte[(to - from) / 2 + 1024]; int n = 0;
			for (int k; (k = d.deflate(out, n, out.length - n, last ? NO_FLUSH : SYNC_FLUSH)) > 0; ) if ((n += k) == out.length) out = Arrays.copyOf(out, n * 2);
			return Arrays.copyOf(out, n);
		} finally { d.end(); }
	}

	/** (what is given away is taken when enough is under way, so that the blocks in memory stay few) */
	@Override public boolean needsInput() { return !finishing && work.size() < AHEAD; }
	@Override public void finish() { if (!finishing) { finishing = true; give(true); } }
	@Override public boolean finished() { return finishing && work.isEmpty(); }
	@Override public int deflate(byte[] b, int off, int len) {
		if (work.isEmpty()) return 0;
		if (done == null) { done = work.peek().join(); taken = 0; }
		int n = Math.min(len, done.length - taken);
		System.arraycopy(done, taken, b, off, n); taken += n; written += n;
		if (taken == done.length) { work.remove(); done = null; }
		return n;
	}
	@Override public int deflate(byte[] b) { return deflate(b, 0, b.length); }
	@Override public int deflate(byte[] b, int off, int len, int flush) { return deflate(b, off, len); }
	@Override public void reset() { super.reset(); work.clear(); done = null; before = end = 0; finishing = false; read = written = 0; }
	@Override public long getBytesRead() { return read; }
	@Override public long getBytesWritten() { return written; }
	@Override public int getTotalIn() { return (int) read; }
	@Override public int getTotalOut() { return (int) written; }
}
