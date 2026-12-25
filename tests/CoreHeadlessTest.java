import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * P1 S10: the headless core (tools/wasm-core/CoreMain: PortablePlatform, HeadlessHost, UiHost, PlainMenus; what the
 * browser build runs) opens the HyperTalk Probe stack and runs all its groups, in a JVM of its own each time:
 *   - from the .hzb folder with the core's own platform, and with the JDK's (JdkPlatform): the same log;
 *   - from the .hzb as one ZIP file (how the browser gets it): the same log as from the folder.
 * The clock line and random() differ from run to run and are left out. The browser's log is compared by hand
 * (tools/wasm-core/README.md): only TeaVM's class library can differ there.
 */
public class CoreHeadlessTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static List<String> run(Path work, String stack, String... extra) throws Exception {
		Path out = work.resolve("log-" + System.nanoTime() + ".txt");
		List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
			"-Djava.awt.headless=true", "-Duser.home=" + work.resolve("home"), "-Xss16m",
			"-cp", absoluteClassPath(), "CoreMain", stack));
		cmd.addAll(List.of(extra));
		cmd.addAll(List.of("--probe", out.toString()));
		Process p = new ProcessBuilder(cmd).directory(work.toFile()).redirectErrorStream(true).redirectOutput(work.resolve("run.txt").toFile()).start();
		check(p.waitFor(180, java.util.concurrent.TimeUnit.SECONDS), "the core finished within 180 s");
		check(p.exitValue() == 0, "the core exited normally (" + p.exitValue() + "): " + tail(work.resolve("run.txt")));
		List<String> log = Files.readAllLines(out);
		List<String> kept = new ArrayList<>();
		for (String l : log) if (!l.startsWith("run at:") && !l.startsWith("random(")) kept.add(l);
		return kept;
	}

	/** This JVM's class path with absolute entries (the core runs in the work folder). */
	static String absoluteClassPath() {
		StringBuilder b = new StringBuilder();
		for (String e : System.getProperty("java.class.path").split(File.pathSeparator)) {
			if (b.length() > 0) b.append(File.pathSeparator);
			b.append(Path.of(e).toAbsolutePath());
		}
		return b.toString();
	}

	static String tail(Path f) throws IOException {
		String s = Files.exists(f) ? Files.readString(f) : "";
		return s.length() > 2000 ? s.substring(s.length() - 2000) : s;
	}

	static void zip(Path folder, Path zip) throws IOException {
		try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(zip)); var w = Files.walk(folder)) {
			for (Path f : (Iterable<Path>) w.filter(Files::isRegularFile)::iterator) {
				z.putNextEntry(new ZipEntry(folder.getFileName() + "/" + folder.relativize(f).toString().replace(File.separatorChar, '/')));
				Files.copy(f, z);
				z.closeEntry();
			}
		}
	}

	static void copyDir(Path from, Path to) throws IOException {
		try (var w = Files.walk(from)) {
			for (Path f : (Iterable<Path>) w::iterator) {
				Path t = to.resolve(from.relativize(f).toString());
				if (Files.isDirectory(f)) Files.createDirectories(t); else Files.copy(f, t, StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("core-headless");
		Files.createDirectories(work.resolve("home"));
		String name = "HyperTalk Probe.hzb";
		Path folder = work.resolve(name);
		copyDir(Path.of("tests/data", name), folder);

		List<String> portable = run(work, name);
		check(portable.size() > 100 && portable.get(portable.size() - 1).startsWith("== done:"), "the Probe ran to its end: " + portable.get(portable.size() - 1));
		List<String> jdk = run(work, name, "--jdk");
		check(portable.equals(jdk), "the core's own platform gives the JDK's log: first difference " + firstDifference(portable, jdk));

		// the same stack as one file (the browser's way): its entries as the folder's files
		Path zip = work.resolve("packed.zip");
		zip(folder, zip);
		try (var w = Files.walk(folder)) { w.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete()); }
		Files.move(zip, folder);
		List<String> packed = run(work, name);
		check(portable.equals(packed), "a packed .hzb gives the folder's log: first difference " + firstDifference(portable, packed));
		System.out.println("CoreHeadlessTest: " + portable.size() + " log lines, the same with both platforms and from the packed file");
	}

	static String firstDifference(List<String> x, List<String> y) {
		for (int i = 0; i < Math.max(x.size(), y.size()); i++) {
			String p = i < x.size() ? x.get(i) : "(end)", q = i < y.size() ? y.get(i) : "(end)";
			if (!p.equals(q)) return "line " + (i + 1) + ": [" + p + "] / [" + q + "]";
		}
		return "none";
	}
}
