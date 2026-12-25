import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * The exports' ZIP and gzip written on all cores (ParallelDeflater): what Java's own readers unpack is what went in - nothing,
 * one byte, sizes about the parts' borders, data that does not compress, many small files in one ZIP, written in uneven
 * pieces - and it is not larger than the JDK's single-threaded Deflater makes it (2 % and the parts' ends allowed).
 */
public class ParallelDeflaterTest {
	public static void main(String[] args) throws Exception {
		Random random = new Random(11);
		Map<String, byte[]> files = new LinkedHashMap<>();
		int part = 512 * 1024;
		for (int size : new int[]{0, 1, 2, 100, 32767, 32768, 32769, part - 1, part, part + 1, 2 * part, 3 * part + 17, 9 * part + 5})
			for (int kind = 0; kind < 3; kind++) files.put("f" + size + "-" + kind, data(random, size, kind));
		for (int i = 0; i < 3000; i++) files.put("small/" + i, data(random, random.nextInt(3000), random.nextInt(3)));

		// gzip
		for (Map.Entry<String, byte[]> e : files.entrySet()) {
			if (e.getKey().startsWith("small/") && random.nextInt(50) != 0) continue;
			ByteArrayOutputStream to = new ByteArrayOutputStream();
			try (OutputStream out = ParallelDeflater.gzip(to)) { write(out, e.getValue(), random); }
			byte[] back = new GZIPInputStream(new ByteArrayInputStream(to.toByteArray())).readAllBytes();
			if (!Arrays.equals(back, e.getValue())) throw new AssertionError("gzip " + e.getKey());
		}

		// one ZIP with all of them, beside the JDK's
		File mine = File.createTempFile("parallel", ".zip"), jdk = File.createTempFile("jdk", ".zip");
		try {
			try (ZipOutputStream out = ParallelDeflater.zip(new FileOutputStream(mine))) { put(out, files, random); }
			try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(jdk))) { put(out, files, random); }
			try (ZipFile zip = new ZipFile(mine)) {
				if (zip.size() != files.size()) throw new AssertionError(zip.size() + " entries of " + files.size());
				for (Map.Entry<String, byte[]> e : files.entrySet())
					if (!Arrays.equals(zip.getInputStream(new ZipEntry(zip.getEntry(e.getKey()))).readAllBytes(), e.getValue())) throw new AssertionError("zip " + e.getKey());
			}
			System.out.println(files.size() + " files: " + mine.length() + " bytes, the JDK's ZIP " + jdk.length());
			if (mine.length() > jdk.length() * 1.02 + 4096) throw new AssertionError("larger than the JDK's: " + mine.length() + " / " + jdk.length());
		} finally { mine.delete(); jdk.delete(); }
		System.out.println("ParallelDeflaterTest passed");
		System.exit(0);
	}

	private static void put(ZipOutputStream out, Map<String, byte[]> files, Random random) throws Exception {
		for (Map.Entry<String, byte[]> e : files.entrySet()) { out.putNextEntry(new ZipEntry(e.getKey())); write(out, e.getValue(), random); out.closeEntry(); }
	}

	/** In pieces of uneven sizes */
	private static void write(OutputStream out, byte[] data, Random random) throws Exception {
		for (int at = 0; at < data.length; ) {
			int n = Math.min(data.length - at, random.nextInt(4) == 0 ? 1 + random.nextInt(20) : 1 + random.nextInt(700000));
			out.write(data, at, n); at += n;
		}
	}

	/** kind 0: text that repeats, 1: noise, 2: words of a small set (matches that reach over the parts' borders) */
	private static byte[] data(Random random, int size, int kind) {
		byte[] b = new byte[size];
		if (kind == 1) { random.nextBytes(b); return b; }
		for (int i = 0; i < size; i++) b[i] = (byte) (kind == 0 ? "The quick brown fox jumps over the lazy dog. ".charAt(i % 45) : i % 16 < 12 ? i / 16 * 7 >> 3 : random.nextInt(4));
		return b;
	}
}
