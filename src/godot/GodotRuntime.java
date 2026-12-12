import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.TreeMap;

/**
 * The runtime GodotExport puts in every project (addons/hyperzebra, GODOT-INTEROP-SPEC-ja.md §8): its files come from the
 * jar (build.sh copies godot/addon/hyperzebra there as godot/hyperzebra/ with index.txt, the list of its files), or from
 * the source folder when HyperZebra runs from build/classes without them. Each .gd gets a .gd.uid with a uid made from
 * its path, so Godot does not make one of its own (and the project stays the same from one export to the next).
 */
final class GodotRuntime {
	private GodotRuntime(){}

	static final String RESOURCE = "/godot/hyperzebra/";

	/** The uid of a runtime file (its path in the addon: runtime/hz.gd) */
	static String uid(String rel) {
		return GodotTextWriter.uid("hz-runtime/" + rel);
	}

	private static Map<String, byte[]> cached;

	/** The runtime's files by their path in the addon, the .gd.uid files with them */
	static synchronized Map<String, byte[]> files() {
		if (cached != null) return cached;
		TreeMap<String, byte[]> out = new TreeMap<>();
		try {
			byte[] index = resource("index.txt");
			if (index != null) {
				for (String line : new String(index, StandardCharsets.UTF_8).split("\n")) {
					String rel = line.trim();
					if (rel.isEmpty() || rel.equals("index.txt")) continue;
					byte[] b = resource(rel);
					if (b == null) throw new IOException("The runtime's " + rel + " is missing from the program");
					out.put(rel, b);
				}
			} else {
				File dir = sourceFolder();
				if (dir == null) throw new IOException("The Godot runtime (godot/addon/hyperzebra) is not in the program");
				java.nio.file.Path root = dir.toPath();
				try (java.util.stream.Stream<java.nio.file.Path> w = Files.walk(root)) {
					for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) w::iterator) {
						if (!Files.isRegularFile(p)) continue;
						String rel = root.relativize(p).toString().replace(File.separatorChar, '/');
						if (rel.equals("index.txt") || rel.startsWith(".") || rel.contains("/.")) continue;
						out.put(rel, Files.readAllBytes(p));
					}
				}
			}
		} catch (IOException e) {
			throw new IllegalStateException(e.getMessage(), e);
		}
		for (String rel : new java.util.ArrayList<>(out.keySet()))
			if (rel.endsWith(".gd")) out.put(rel + ".uid", (uid(rel) + "\n").getBytes(StandardCharsets.UTF_8));
		cached = java.util.Collections.unmodifiableMap(out);
		return cached;
	}

	private static byte[] resource(String rel) throws IOException {
		try (InputStream in = GodotRuntime.class.getResourceAsStream(RESOURCE + rel)) {
			return in == null ? null : in.readAllBytes();
		}
	}

	/**
	 * Godot's program (the executable), or null: HZ_GODOT; then where it is usually put (macOS /Applications and ~/Applications,
	 * also beside the HyperZebra folder or the working folder; elsewhere godot on the PATH); then, on macOS, wherever Spotlight
	 * knows the app (its bundle id).
	 */
	static File godotProgram() {
		String env = System.getenv("HZ_GODOT");
		if (env != null && !env.isEmpty()) {
			File f = new File(env);
			if (f.isDirectory() && f.getName().endsWith(".app")) f = new File(f, "Contents/MacOS/Godot");
			if (f.canExecute()) return f;
		}
		boolean mac = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
		java.util.List<File> places = new java.util.ArrayList<>();
		if (mac) {
			for (String n : new String[] {"Godot.app", "Godot_mono.app"}) {
				places.add(new File("/Applications", n));
				places.add(new File(System.getProperty("user.home"), "Applications/" + n));
				File src = sourceFolder();
				if (src != null) {
					File project = src.getAbsoluteFile().getParentFile().getParentFile().getParentFile(); // godot/addon/hyperzebra → the project
					if (project != null) { places.add(new File(project, n)); if (project.getParentFile() != null) places.add(new File(project.getParentFile(), n)); }
				}
				File cwd = new File(System.getProperty("user.dir")).getAbsoluteFile();
				places.add(new File(cwd, n));
				if (cwd.getParentFile() != null) places.add(new File(cwd.getParentFile(), n));
			}
			for (File app : places) {
				File exe = new File(app, "Contents/MacOS/Godot");
				if (exe.canExecute()) return exe;
			}
			try {
				Process p = new ProcessBuilder("mdfind", "kMDItemCFBundleIdentifier == 'org.godotengine.godot'").redirectErrorStream(true).start();
				String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
				if (p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS))
					for (String line : out.split("\n")) {
						File exe = new File(line.trim(), "Contents/MacOS/Godot");
						if (!line.isBlank() && exe.canExecute()) return exe;
					}
			} catch (IOException | InterruptedException e) { /* (no Spotlight) */ }
			return null;
		}
		String path = System.getenv("PATH");
		if (path != null)
			for (String d : path.split(File.pathSeparator))
				for (String n : new String[] {"godot", "godot4", "Godot.exe", "godot.exe"}) {
					File f = new File(d, n);
					if (f.isFile() && f.canExecute()) return f;
				}
		return null;
	}

	/** godot/addon/hyperzebra beside build/classes (running from the build) or in the working folder */
	static File sourceFolder() {
		try {
			java.net.URL u = GodotRuntime.class.getProtectionDomain().getCodeSource().getLocation();
			File classes = new File(u.toURI());
			for (File d = classes; d != null; d = d.getParentFile()) {
				File f = new File(d, "godot/addon/hyperzebra");
				if (new File(f, "plugin.cfg").isFile()) return f;
			}
		} catch (Exception e) { /* not from a folder */ }
		File f = new File("godot/addon/hyperzebra");
		return new File(f, "plugin.cfg").isFile() ? f : null;
	}
}
