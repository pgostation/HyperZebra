import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

/**
 * The layer check (src/layers.txt): reads the compiled classes, puts each one in a layer by the source file it came from,
 * and lists every reference from a class to a class of a layer its own layer may not use. The references that were there
 * when the baseline was saved are a work list; a new one stops the build.
 *
 *   java tools/layers/LayerCheck.java <classes> [--save-baseline]
 *
 * Paths are taken from the working folder (the project folder): src/, src/layers.txt, tools/layers/baseline.txt.
 * Writes build/layers/edges.txt (every reference against the order, with its layers) and prints one summary line.
 *
 * Why the class files and not the sources: every file stays in the default package, so javac cannot be told which folder
 * may see which (src/README.md); the class files name each class they use (constant pool, descriptors, signatures) and the
 * source file they came from (SourceFile), which is all a layer needs.
 */
public class LayerCheck {
	public static void main(String[] args) throws IOException {
		if (args.length < 1) { System.err.println("usage: LayerCheck <classes> [--save-baseline]"); System.exit(2); }
		Path classes = Path.of(args[0]);
		boolean save = Arrays.asList(args).contains("--save-baseline");
		Path src = Path.of("src"), layersFile = Path.of("src/layers.txt"), baselineFile = Path.of("tools/layers/baseline.txt");
		Layers layers = Layers.read(layersFile, src);

		// every class: its source file and the classes it names
		Map<String, ClassInfo> infos = new TreeMap<>();
		try (Stream<Path> s = Files.walk(classes)) {
			for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class"))::iterator) {
				if (!classes.relativize(p).toString().equals(p.getFileName().toString())) continue;   // resources' folders (lang/, godot/…)
				ClassInfo ci = ClassInfo.read(p);
				infos.put(ci.name, ci);
			}
		}
		TreeSet<String> edges = new TreeSet<>();
		Map<String, Integer> pairs = new TreeMap<>();
		for (ClassInfo ci : infos.values()) {
			String from = normal(ci.name), fromLayer = layers.layerOf(ci.name, ci.sourceFile);
			for (String dep : ci.uses) {
				ClassInfo di = infos.get(dep);
				if (di == null) continue;   // the JDK's own
				String to = normal(dep), toLayer = layers.layerOf(dep, di.sourceFile);
				if (from.equals(to) || layers.mayUse(fromLayer, toLayer)) continue;
				if (edges.add(fromLayer + ">" + toLayer + "\t" + from + " -> " + to)) pairs.merge(fromLayer + ">" + toLayer, 1, Integer::sum);
			}
		}
		Files.createDirectories(Path.of("build/layers"));
		Files.write(Path.of("build/layers/edges.txt"), edges);
		String byPair = pairs.entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).collect(Collectors.joining(", "));
		if (save) {
			List<String> out = new ArrayList<>();
			out.add("# The references against the layer order (src/layers.txt) that were already there: a work list, never a place");
			out.add("# to add a new one. Fix a reference by moving the code to the right layer or by going through a host interface;");
			out.add("# then shrink this file with  java tools/layers/LayerCheck.java build/classes --save-baseline");
			out.addAll(edges);
			Files.write(baselineFile, out);
			System.out.println("layers: baseline saved, " + edges.size() + " references against the order (" + byPair + ")");
			return;
		}
		Set<String> baseline = new TreeSet<>();
		if (Files.exists(baselineFile)) for (String l : Files.readAllLines(baselineFile)) if (!l.isBlank() && !l.startsWith("#")) baseline.add(l);
		List<String> added = edges.stream().filter(e -> !baseline.contains(e)).collect(Collectors.toList());
		long gone = baseline.stream().filter(e -> !edges.contains(e)).count();
		System.out.println("layers: " + edges.size() + " references against the order, baseline " + baseline.size()
			+ (gone > 0 ? " (" + gone + " gone: shrink tools/layers/baseline.txt with --save-baseline)" : "")
			+ (byPair.isEmpty() ? "" : "  [" + byPair + "]"));
		if (!added.isEmpty()) {
			System.out.println("layers: " + added.size() + " new references against the layer order (src/layers.txt):");
			for (String e : added.subList(0, Math.min(40, added.size()))) System.out.println("  " + e.replace('\t', ' '));
			if (added.size() > 40) System.out.println("  … (all of them: build/layers/edges.txt)");
			System.out.println("layers: a lower layer may not use a higher one. Move the code to the layer it belongs to, or reach the");
			System.out.println("        higher layer through a host interface (UiHost, Host, Platform). Do not add it to the baseline");
			System.out.println("        (only a class renamed or split, which moves references already listed, saves it again).");
			System.exit(1);
		}
	}

	/** OStack$1 and OStack$1Local are OStack's own code; named nested classes keep their name (a class: rule may name them). */
	static String normal(String name) {
		String[] parts = name.split("\\$");
		StringBuilder b = new StringBuilder(parts[0]);
		for (int i = 1; i < parts.length; i++) {
			if (parts[i].isEmpty() || Character.isDigit(parts[i].charAt(0))) break;
			b.append('$').append(parts[i]);
		}
		return b.toString();
	}

	/** src/layers.txt: the layers, what each may use, and which source folders, files and classes are in which. */
	static class Layers {
		final Map<String, Set<String>> uses = new LinkedHashMap<>();
		String fallback;
		final Map<String, String> folders = new LinkedHashMap<>(), files = new HashMap<>(), classRules = new HashMap<>();
		final Map<String, String> folderOfFile = new HashMap<>();   // OStack.java -> stack

		static Layers read(Path file, Path src) throws IOException {
			Layers l = new Layers();
			try (Stream<Path> s = Files.walk(src)) {
				s.filter(p -> p.toString().endsWith(".java")).forEach(p -> {
					Path dir = src.relativize(p).getParent();
					l.folderOfFile.put(p.getFileName().toString(), dir == null ? "" : dir.toString().replace('\\', '/'));
				});
			}
			for (String raw : Files.readAllLines(file)) {
				String line = raw.replaceAll("#.*", "").trim();
				if (line.isEmpty()) continue;
				String[] w = line.split("\\s+");
				if (w[0].equals("layer")) {
					String name = w[1].replace(":", "");
					l.uses.put(name, new HashSet<>(Arrays.asList(w).subList(2, w.length)));
					if (l.fallback == null) l.fallback = name;
				} else {
					String layer = w[0];
					if (!l.uses.containsKey(layer)) throw new IOException(file + ": unknown layer " + layer);
					for (int i = 1; i < w.length; i++) l.rule(layer, w[i], file.getParent());
				}
			}
			return l;
		}

		void rule(String layer, String rule, Path base) throws IOException {
			int c = rule.indexOf(':');
			String kind = rule.substring(0, c), value = rule.substring(c + 1);
			switch (kind) {
				case "folder" -> folders.putIfAbsent(value, layer);
				case "file" -> files.putIfAbsent(value, layer);
				case "class" -> classRules.putIfAbsent(value, layer);
				// the wasm core's rule file (tools/wasm-core/desktop.txt): its folder/file/class entries are this layer,
				// its allow: entries are the first (core) layer
				case "include" -> {
					for (String raw : Files.readAllLines(Path.of(value))) {
						String line = raw.replaceAll("#.*", "").trim();
						if (line.isEmpty()) continue;
						if (line.startsWith("allow:")) classRules.putIfAbsent(line.substring(6), fallback);
						else rule(layer, line, base);
					}
				}
				default -> throw new IOException("unknown rule " + rule);
			}
		}

		/** Most specific first: the class (or a class it is nested in), its source file, the deepest folder named. */
		String layerOf(String className, String sourceFile) {
			for (String n = className; ; ) {
				String r = classRules.get(n);
				if (r != null) return r;
				int d = n.lastIndexOf('$');
				if (d < 0) break;
				n = n.substring(0, d);
			}
			String r = files.get(sourceFile);
			if (r != null) return r;
			String folder = folderOfFile.get(sourceFile);
			for (String f = folder; f != null && !f.isEmpty(); f = f.contains("/") ? f.substring(0, f.lastIndexOf('/')) : null) {
				r = folders.get(f);
				if (r != null) return r;
			}
			return fallback;
		}

		boolean mayUse(String from, String to) { return from.equals(to) || uses.get(from).contains(to); }
	}

	/** One class file: its name, its source file, the classes of the default package it names. */
	static class ClassInfo {
		String name, sourceFile;
		final Set<String> uses = new HashSet<>();
		/** LOStack; in a descriptor or signature; not the List of Ljava/util/List; (a class of a package) */
		static final Pattern DESCRIPTOR_CLASS = Pattern.compile("(?<![A-Za-z0-9_$/])L([A-Za-z_$][A-Za-z0-9_$]*)[;<]");

		static ClassInfo read(Path p) throws IOException {
			ClassInfo ci = new ClassInfo();
			try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(p)))) {
				if (in.readInt() != 0xCAFEBABE) throw new IOException(p + ": not a class file");
				in.readUnsignedShort(); in.readUnsignedShort();
				int n = in.readUnsignedShort();
				String[] utf = new String[n];
				int[] tag = new int[n], ref = new int[n];
				for (int i = 1; i < n; i++) {
					tag[i] = in.readUnsignedByte();
					switch (tag[i]) {
						case 1 -> utf[i] = in.readUTF();
						case 3, 4 -> in.readInt();
						case 5, 6 -> { in.readLong(); i++; }
						case 7, 8, 16, 19, 20 -> ref[i] = in.readUnsignedShort();
						case 9, 10, 11, 12, 17, 18 -> { ref[i] = in.readUnsignedShort(); in.readUnsignedShort(); }
						case 15 -> { in.readUnsignedByte(); in.readUnsignedShort(); }
						default -> throw new IOException(p + ": constant tag " + tag[i]);
					}
				}
				in.readUnsignedShort();
				ci.name = utf[ref[in.readUnsignedShort()]];
				// the text of string constants is data, not a class reference
				boolean[] literal = new boolean[n];
				for (int i = 1; i < n; i++) if (tag[i] == 8) literal[ref[i]] = true;
				for (int i = 1; i < n; i++) {
					if (tag[i] == 7) {
						String c = utf[ref[i]];
						if (c.startsWith("[")) addDescriptor(ci.uses, c); else if (c.indexOf('/') < 0) ci.uses.add(c);
					} else if (tag[i] == 1 && !literal[i] && utf[i].indexOf(';') >= 0) addDescriptor(ci.uses, utf[i]);
				}
				in.readUnsignedShort();                                    // super class: a Class constant, read above
				for (int k = in.readUnsignedShort(); k > 0; k--) in.readUnsignedShort();   // interfaces: the same
				for (int pass = 0; pass < 2; pass++)                       // fields, methods: their descriptors are Utf8 constants
					for (int k = in.readUnsignedShort(); k > 0; k--) { in.readUnsignedShort(); in.readUnsignedShort(); in.readUnsignedShort(); skipAttributes(in); }
				for (int k = in.readUnsignedShort(); k > 0; k--) {
					String attr = utf[in.readUnsignedShort()];
					int len = in.readInt();
					if (attr.equals("SourceFile")) ci.sourceFile = utf[in.readUnsignedShort()];
					else in.skipNBytes(len);
				}
			}
			if (ci.sourceFile == null) ci.sourceFile = normal(ci.name).split("\\$")[0] + ".java";
			ci.uses.remove(ci.name);
			return ci;
		}

		static void addDescriptor(Set<String> uses, String d) {
			Matcher m = DESCRIPTOR_CLASS.matcher(d);
			while (m.find()) uses.add(m.group(1));
		}

		static void skipAttributes(DataInputStream in) throws IOException {
			for (int k = in.readUnsignedShort(); k > 0; k--) { in.readUnsignedShort(); in.skipNBytes(in.readInt()); }
		}
	}
}
