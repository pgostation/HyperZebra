import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * A stack written out as a Godot 4 project (GODOT-INTEROP-SPEC-ja.md §4-§5, G1). The stack is first split into its text form
 * (StackText): every file of that form goes into the project, so the stack comes back exactly (§10).
 * <ul>
 * <li>A card's or background's own file (card.xml), and each part's and shape's (button-1.xml…), become the metadata
 *     ({@code metadata/hz}) of the node that shows it; scripts are .hts files beside the scene, with the GDScript made from
 *     them (.hz.gd, GodotScriptCompiler); field texts are the fields' {@code text}.</li>
 * <li>The rest of the text form (stack.xml, fonts.xml, resources.xml, 3D, timelines…) goes into hz/text/, which Godot does
 *     not look at (hz/.gdignore).</li>
 * <li>The stack's other files (pictures, sounds, icons, Languages/…) are copied as they are into stack/files/; a picture
 *     or sound Godot cannot import as it is (an imported stack's ICON, cicn and 'snd ' data, PICT, AIFF) is shown or played
 *     from a PNG or WAV made of it in stack/media/.</li>
 * <li>What each node showed when written (its rect, name, text…) is in {@code metadata/hz_base}: GodotReturn compares the
 *     node with it to see what was changed in Godot.</li>
 * </ul>
 * The same stack always gives the same bytes (G10).
 */
final class GodotExport {
	private GodotExport(){}

	/** The form of hz/hzgodot.json */
	static final int FORMAT = 1;
	/** The runtime's version the GDScript is made for (addons/hyperzebra/plugin.cfg) */
	static final String RUNTIME = "1";
	/** A script that sets what a sound channel does to its sounds (SOUND-MIXER-SPEC-ja.md §3.3) */
	private static final java.util.regex.Pattern DIALOGUE_SKIP = java.util.regex.Pattern.compile("(?i)\\bdialogueskip\\b");
	private static final java.util.regex.Pattern SOUND_EFFECTS = java.util.regex.Pattern.compile("(?i)\\b(muffle|reverb)\\b");
	static final String STACK = "stack/", FILES = "stack/files/", TEXT = "hz/text/", RECORD = "hz/hzgodot.json", ADDON = "addons/hyperzebra/";

	/** The runtime class a script of the project extends, by where it is in stack/ (stack.hts, cards/3001/button-2.hts…) */
	static String scriptClass(String path) {
		String n = path.substring(path.lastIndexOf('/') + 1);
		if (path.equals("stack.hts")) return "HZStack";
		if (n.equals("background.hts")) return "HZBackground";
		if (n.equals("card.hts")) return "HZCard";
		if (n.startsWith("field-")) return "HZField";
		if (n.startsWith("shape-")) return "HZShape";
		if (n.startsWith("panel-")) return "HZPanel";
		if (n.startsWith("sprite-")) return "HZSprite";
		if (n.startsWith("node-") && (path.contains("world3d/") || path.contains("shape-"))) return "HZNode3D"; // (a scene3D window's: shape-N/)
		if (path.startsWith("behaviors/")) return "HZTemplate";
		return "HZButton";
	}

	/**
	 * The GDScript the export makes from a script's .hts in an exported project's stack/ folder (rel: its path there; src:
	 * its text, null: the file's; cls: its class, null: as its place says), the project's .hts files deciding which built-in
	 * commands a handler takes: what hz godot compile --write (the Godot editor plugin) writes beside it, and what a return
	 * compares a .hz.gd with. stackDir null: a script on its own (rel its name)
	 */
	static GodotScriptCompiler.Output madeFromHts(File stackDir, String rel, String src, String cls) throws IOException {
		File hts = stackDir == null ? null : new File(stackDir, rel);
		if (src == null) src = Files.readString(hts.toPath(), StandardCharsets.UTF_8);
		List<String> scripts = new ArrayList<>();
		if (stackDir != null && stackDir.isDirectory()) {
			try (java.util.stream.Stream<java.nio.file.Path> w = Files.walk(stackDir.toPath())) {
				for (java.nio.file.Path q : (Iterable<java.nio.file.Path>) w::iterator)
					if (Files.isRegularFile(q) && q.getFileName().toString().endsWith(".hts"))
						scripts.add(q.equals(hts.toPath()) ? src : Files.readString(q, StandardCharsets.UTF_8));
			}
		}
		if (hts == null || !hts.isFile()) scripts.add(src);
		// (the .hts as the export wrote it ends in a newline the script does not have)
		String source = src.endsWith("\n") ? src.substring(0, src.length() - 1) : src;
		// (a stack from OpenXTalk: its stack.tres says so, and its and/or stop once the answer is known)
		File data = stackDir == null ? null : new File(stackDir, "stack.tres");
		boolean oxt = data != null && data.isFile() && Files.readString(data.toPath(), StandardCharsets.UTF_8).contains("oxt_origin = true");
		return GodotScriptCompiler.compile(source, cls != null ? cls : scriptClass(rel), rel, GodotScriptCompiler.handlersOfBuiltins(scripts), oxt);
	}
	static final String RT = "res://" + ADDON + "runtime/";
	/** The 3D's tables and made pictures (G4) */
	static final String THREE_D = STACK + "3d/";
	/**
	 * The pictures and sounds Godot cannot import as the stack keeps them, made PNG and WAV (§5.4): HyperCard's ICON, cicn
	 * and 'snd ' data (.data: an imported stack keeps its resources as their bytes), PICT, GIF, AIFF… The stack's own file
	 * stays in stack/files/.
	 */
	static final String MEDIA = STACK + "media/";
	/** The pictures Godot's editor imports as they are */
	static final java.util.regex.Pattern GODOT_PICTURE = java.util.regex.Pattern.compile("(?i).*\\.(png|jpe?g|webp|svg|bmp|tga)");
	/** The sounds Godot's editor imports as they are */
	static final java.util.regex.Pattern GODOT_SOUND = java.util.regex.Pattern.compile("(?i).*\\.(wav|ogg|mp3)");
	/** The .import file of a model's file, and of a JPEG Godot's importer refuses (badProfile): Godot keeps it as it is (not imported; exported as a file, read by the runtime) */
	static final String KEEP_IMPORT = "[remap]\n\nimporter=\"keep\"\n";

	/** A model's file of the stack (assets/3d/….glb, a path among the stack's files) */
	static boolean isModelFile(String rel) {
		String l = rel.toLowerCase(Locale.ROOT);
		return l.startsWith("assets/3d/") && l.endsWith(".glb");
	}

	/** A 3D picture of the stack (assets/3d/….jpg) whose colour profile's parts are numbered wrongly: Godot refuses the whole
	 *  picture. Kept as it is, the runtime reads it without the profile (HZTextures3D.plain_jpeg) */
	static boolean badProfile(String rel, byte[] b) {
		if (!isJpeg3D(rel) || b.length < 4 || (b[0] & 0xFF) != 0xFF || (b[1] & 0xFF) != 0xD8) return false;
		for (int p = 2; p + 18 <= b.length && (b[p] & 0xFF) == 0xFF && (b[p + 1] & 0xFF) != 0xDA; ) {
			int length = (b[p + 2] & 0xFF) << 8 | b[p + 3] & 0xFF;
			if ((b[p + 1] & 0xFF) == 0xE2 && length >= 16 && new String(b, p + 4, 12, StandardCharsets.ISO_8859_1).equals("ICC_PROFILE\0")) {
				int part = b[p + 16] & 0xFF, parts = b[p + 17] & 0xFF;
				if (part == 0 || part > parts) return true;
			}
			p += 2 + Math.max(2, length);
		}
		return false;
	}

	private static boolean isJpeg3D(String rel) {
		String l = rel.toLowerCase(Locale.ROOT);
		return l.startsWith("assets/3d/") && (l.endsWith(".jpg") || l.endsWith(".jpeg"));
	}

	/** The export's .import file of a model's file or a 3D JPEG (a project path): not one of the stack's files */
	static boolean isModelImport(String rel) {
		if (!rel.startsWith(FILES) || !rel.endsWith(".import")) return false;
		String of = rel.substring(FILES.length(), rel.length() - ".import".length());
		return isModelFile(of) || isJpeg3D(of);
	}

	// ------------------------------------------------------------------------------------------------ the result

	/** Something to tell the author: kind (unsupported, approximated, kept, refused), where, line (0: none), what */
	static final class Issue {
		final String kind, where, what; final int line;
		Issue(String kind, String where, int line, String what) { this.kind = kind; this.where = where; this.line = line; this.what = what; }
		@Override public String toString() { return kind + "\t" + where + (line > 0 ? ":" + line : "") + "\t" + what; }
	}

	static final class Result {
		final TreeMap<String, byte[]> files = new TreeMap<>();
		/** Drafts the author makes their own in Godot (export_presets.cfg): written when there is none, never recorded or replaced */
		final TreeMap<String, byte[]> drafts = new TreeMap<>();
		final List<Issue> issues = new ArrayList<>();
		int cards, backgrounds, parts, scripts, lines, compiled;
		String stackName;

		void put(String path, String text) { files.put(path, text.getBytes(StandardCharsets.UTF_8)); }
		void put(String path, byte[] b) { files.put(path, b); }

		String summary() {
			return cards + " card(s), " + backgrounds + " background(s), " + parts + " part(s), " + scripts + " script(s): "
				+ compiled + " of " + lines + " line(s) converted, " + count("unsupported") + " not converted";
		}
		int count(String kind) { int n = 0; for (Issue i : issues) if (i.kind.equals(kind)) n++; return n; }

		/** The report as TSV (kind, where, line, what) */
		String tsv() {
			StringBuilder b = new StringBuilder("kind\twhere\tline\twhat\n");
			for (Issue i : issues) b.append(i.kind).append('\t').append(i.where).append('\t').append(i.line > 0 ? i.line : "").append('\t').append(i.what.replace('\t', ' ').replace('\n', ' ')).append('\n');
			return b.toString();
		}

		/** The report as JSON ({"summary": …, "warnings": [...]}), the fields of the OXT converter's report */
		String json() {
			StringBuilder b = new StringBuilder("{\n  \"stack\": ").append(Json.quote(stackName)).append(",\n  \"summary\": ").append(Json.quote(summary()))
				.append(",\n  \"cards\": ").append(cards).append(",\n  \"scripts\": ").append(scripts).append(",\n  \"lines\": ").append(lines)
				.append(",\n  \"converted\": ").append(compiled).append(",\n  \"warnings\": [");
			for (int k = 0; k < issues.size(); k++) {
				Issue i = issues.get(k);
				b.append(k == 0 ? "\n" : ",\n").append("    {\"kind\": ").append(Json.quote(i.kind)).append(", \"where\": ").append(Json.quote(i.where))
					.append(", \"line\": ").append(i.line).append(", \"what\": ").append(Json.quote(i.what)).append('}');
			}
			return b.append(issues.isEmpty() ? "]\n}\n" : "\n  ]\n}\n").toString();
		}
	}

	/** Small JSON helpers (the record and the report) */
	static final class Json {
		static String quote(String s) {
			if (s == null) return "null";
			StringBuilder b = new StringBuilder("\"");
			for (int i = 0; i < s.length(); i++) {
				char c = s.charAt(i);
				switch (c) {
					case '"': b.append("\\\""); break;
					case '\\': b.append("\\\\"); break;
					case '\n': b.append("\\n"); break;
					case '\r': b.append("\\r"); break;
					case '\t': b.append("\\t"); break;
					default: if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
				}
			}
			return b.append('"').toString();
		}
	}

	// ------------------------------------------------------------------------------------------------ reading the stack's XML

	/** The text of a child element (XML escapes undone), or null */
	static String leaf(StackText.Node n, String tag) {
		StackText.Node c = n == null ? null : n.child(tag);
		if (c == null || c.hasElements()) return null;
		return StackText.unescape(c.leaf());
	}

	static String leaf(StackText.Node n, String tag, String def) { String v = leaf(n, tag); return v == null ? def : v; }

	/** A media element's resource type as HyperZebra reads it: the old names it once wrote (picture, icon, sound, pat#,
	 *  cursor) as the types they are (Rsrc.legacyToCurrentType); a stack's sound of type "sound" was left silent in Godot */
	static String mediaType(StackText.Node md) { return Rsrc.legacyToCurrentType(leaf(md, "type", "").trim()); }

	/**
	 * A text of the stack file with its control characters back: the file keeps them as U+E000+code (XmlText), the runtime
	 * reads them as they are (a collection's text starts with U+001F, HZCollection.PREFIX); U+E000 itself stays, the
	 * runtime's NUL
	 */
	static String controlChars(String s) {
		StringBuilder b = null;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			boolean coded = c > '\uE000' && c < '\uE020';
			if (coded && b == null) b = new StringBuilder(s.length()).append(s, 0, i);
			if (b != null) b.append(coded ? (char) (c - '\uE000') : c);
		}
		return b == null ? s : b.toString();
	}

	static int integer(StackText.Node n, String tag, int def) {
		String v = leaf(n, tag);
		if (v == null) return def;
		try { return Integer.parseInt(v.trim()); } catch (NumberFormatException e) { return def; }
	}

	/** {@code <tag> <true /> </tag>} */
	static boolean bool(StackText.Node n, String tag, boolean def) {
		StackText.Node c = n == null ? null : n.child(tag);
		if (c == null) return def;
		for (StackText.Node k : c.elements()) { if (k.tag.equals("true")) return true; if (k.tag.equals("false")) return false; }
		String t = c.leaf().trim();
		return t.isEmpty() ? def : t.equalsIgnoreCase("true");
	}

	/** A 16-bit colour element as 0-255 parts, or null */
	static int[] color(StackText.Node n, String tag) {
		StackText.Node c = n == null ? null : n.child(tag);
		if (c == null) return null;
		return new int[] {integer(c, "red", 0) >> 8, integer(c, "green", 0) >> 8, integer(c, "blue", 0) >> 8};
	}

	static String attr(StackText.Node n, String name, String def) {
		String v = n.attr(name);
		return v == null ? def : StackText.unescape(v);
	}

	static double number(StackText.Node n, String name, double def) {
		String v = n.attr(name);
		if (v == null) return def;
		try { return Double.parseDouble(v.trim()); } catch (NumberFormatException e) { return def; }
	}

	/** #AARRGGBB (or none) as 0-255 parts r, g, b, a; null for none */
	static int[] argb(String v) {
		if (v == null || !v.startsWith("#") || v.length() != 9) return null;
		try {
			long x = Long.parseLong(v.substring(1), 16);
			return new int[] {(int) (x >> 16) & 255, (int) (x >> 8) & 255, (int) x & 255, (int) (x >> 24) & 255};
		} catch (NumberFormatException e) { return null; }
	}

	// ------------------------------------------------------------------------------------------------ names

	/** A node name Godot takes: no . : @ / " %, one line, not empty */
	static String nodeName(String name, String fallback) {
		if (name == null) return fallback;
		int nl = name.indexOf('\n');
		String s = (nl < 0 ? name : name.substring(0, nl)).trim();
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < s.length() && b.length() < 48; i++) {
			char c = s.charAt(i);
			b.append(c == '.' || c == ':' || c == '@' || c == '/' || c == '"' || c == '%' || c < 0x20 || (c >= 0xE000 && c < 0xE020) ? '_' : c);
		}
		return b.length() == 0 ? fallback : b.toString();
	}

	/** Names of one parent's children kept apart */
	static final class Names {
		final HashSet<String> used = new HashSet<>();
		String take(String name, String suffix) {
			String n = name;
			if (!used.add(n.toLowerCase(Locale.ROOT))) {
				n = name + "_" + suffix;
				for (int k = 2; !used.add(n.toLowerCase(Locale.ROOT)); k++) n = name + "_" + suffix + "_" + k;
			}
			return n;
		}
	}

	// ------------------------------------------------------------------------------------------------ building

	/** The project's files for a stack (nothing written) */
	static Result build(File stackFile) throws IOException, XmlException, StackFiles.NotAStack {
		return build(stackFile, nameOf(stackFile));
	}

	/** A stack's name from its file: X.hzb, X (a folder), the folder of its _stack.xml or hzstack.txt */
	static String nameOf(File stackFile) {
		File f = stackFile.getAbsoluteFile();
		String n = f.getName();
		if ((n.equals("_stack.xml") || n.equals(StackText.MARKER) || n.equals(StackText.ROOT_FILE)) && f.getParentFile() != null) n = f.getParentFile().getName();
		if (n.toLowerCase(Locale.ROOT).endsWith(".hzb")) n = n.substring(0, n.length() - 4);
		return n;
	}

	/** The project's files for a stack read from stackFile, named name (the stack open in HyperZebra: its working copy) */
	static Result build(File stackFile, String name) throws IOException, XmlException, StackFiles.NotAStack {
		StackFiles.Source src = new StackFiles.Source(stackFile);
		byte[] read = StackFiles.openable(src.xml());
		byte[] xml = current(read);
		LinkedHashMap<String, byte[]> text = StackText.split(xml);
		LinkedHashMap<String, byte[]> others = src.otherFiles();
		Result r = new Builder(name, xml, text, others).build();
		if (xml != read) r.issues.add(0, new Issue("updated", "stack", 0, "The stack is in an older form (" + String.join(", ", StackMigration.migrate(read).steps)
			+ "): the project is made from it brought up to date, as HyperZebra opens it, and goes back as that"));
		return r;
	}

	/** A stack's XML in the current form (StackMigration, as HyperZebra brings it up to date when it opens it): the XML itself when it is */
	static byte[] current(byte[] xml) throws XmlException {
		StackMigration.Result m = StackMigration.migrate(xml);
		return m == null ? xml : m.xml;
	}

	static final class Builder {
		final String stackName;
		final StackText.Node root;
		final LinkedHashMap<String, byte[]> text;
		final LinkedHashMap<String, byte[]> others;
		final Result r = new Result();
		final HashSet<String> textUsed = new HashSet<>();
		final HashMap<Integer, String> fonts = new HashMap<>();
		/** The stack's style table, of its fields' styled characters: id → styleentry */
		final HashMap<Integer, StackText.Node> styles = new HashMap<>();
		final List<StackText.Node> media = new ArrayList<>();
		final HashMap<Integer, StackText.Node> backgrounds = new HashMap<>();
		final HashMap<Integer, String> bgScene = new HashMap<>();
		final HashMap<Integer, Map<Integer, String>> bgFieldNode = new HashMap<>(); // background id → field id → node name
		final HashMap<Integer, Map<Integer, String>> bgButtonNode = new HashMap<>();
		final String stackKey;
		int width = 512, height = 342;

		Builder(String stackName, byte[] xml, LinkedHashMap<String, byte[]> text, LinkedHashMap<String, byte[]> others) throws XmlException {
			this.stackName = stackName;
			List<StackText.Node> top = StackText.parse(new String(xml, StandardCharsets.UTF_8));
			if (top.size() != 1 || !top.get(0).tag.equals("stackfile")) throw new XmlException("not a stack's XML");
			this.root = top.get(0);
			this.text = text;
			this.others = others;
			StackText.Node stack = root.child("stack");
			String id = leaf(stack, "stackID", "");
			String saveId = leaf(stack, "saveId");
			this.stackKey = "hz:" + (saveId != null && !saveId.isEmpty() ? saveId : stackName + "/" + id) + "/";
			r.stackName = stackName;
			kept = GodotKept.read(stack);
			keptOn = GodotKept.byNode(kept);
			// (the built-in commands a handler of the stack takes: on go, on answer… those statements go up the path first)
			List<String> scripts = new ArrayList<>();
			for (Map.Entry<String, byte[]> e : text.entrySet())
				if (e.getKey().endsWith(".hts")) scripts.add(new String(e.getValue(), StandardCharsets.UTF_8));
			this.caught = GodotScriptCompiler.handlersOfBuiltins(scripts);
			this.oxt = "OXT".equals(attr(root, "origin", "")) || stack != null && StackCompat.runAs(leaf(stack, "compat", "hz1")) == StackCompat.OXT;
		}

		/** The built-in commands some script has a handler for (GodotScriptCompiler.handlersOfBuiltins) */
		final java.util.Set<String> caught;
		/** Made from an OpenXTalk stack (OStack.oxtOrigin): its scripts' and/or stop once the answer is known */
		final boolean oxt;
		/** The author's Godot files the stack keeps (GodotKept) and the objects they were on */
		final List<GodotKept.Entry> kept;
		final Map<String, List<GodotKept.Entry>> keptOn;

		/**
		 * The author's script kept for an object (ref: card 3001, card 3001 button 1…) back on the node made for it (n, whose
		 * script HyperZebra made: hzScript) when it extends that script; else the node names it (metadata/godot_script)
		 */
		void attach(GodotTextWriter.Doc doc, GodotTextWriter.Node n, String ref, String hzScript, String where) {
			List<GodotKept.Entry> l = keptOn.get(ref);
			if (l == null) return;
			GodotKept.Entry first = null;
			for (GodotKept.Entry e : l) {
				byte[] b = others.get(GodotKept.FOLDER + e.path);
				if (b == null || !e.path.endsWith(".gd")) continue;
				if (first == null) first = e;
				if (GodotKept.fits(b, hzScript)) {
					byte[] u = others.get(GodotKept.FOLDER + e.path + ".uid");
					String uid = u == null ? null : new String(u, StandardCharsets.UTF_8).strip();
					n.set("script", GodotTextWriter.extResource(doc.ext("Script", "res://" + e.path, uid != null && uid.startsWith("uid://") ? uid : null)));
					return;
				}
			}
			if (first == null) return;
			n.set("metadata/godot_script", GodotTextWriter.str("res://" + first.path));
			String ext = GodotKept.extendsOf(others.get(GodotKept.FOLDER + first.path));
			r.issues.add(new Issue("kept", where, 0, "the author's script " + first.path + " is back in its place but not on the node (it extends "
				+ (ext.isEmpty() ? "nothing" : ext) + "; the node is HyperZebra's): metadata/godot_script names it"));
		}

		String uid(String key) { return GodotTextWriter.uid(stackKey + key); }

		String textOf(String path) {
			byte[] b = text.get(path);
			if (b == null) return null;
			textUsed.add(path);
			return new String(b, StandardCharsets.UTF_8);
		}

		/** A text-form file without its last line feed (the text it stands for) */
		String plainOf(String path) {
			String t = textOf(path);
			if (t == null) return null;
			return t.endsWith("\n") ? t.substring(0, t.length() - 1) : t;
		}

		Result build() throws XmlException {
			StackText.Node stack = root.child("stack");
			StackText.Node size = stack == null ? null : stack.child("cardSize");
			if (size != null) { width = integer(size, "width", 512); height = integer(size, "height", 342); }
			for (StackText.Node k : root.elements()) {
				if (k.tag.equals("font")) fonts.put(integer(k, "id", 0), leaf(k, "name", ""));
				else if (k.tag.equals("styleentry")) styles.put(integer(k, "id", 0), k);
				else if (k.tag.equals("media")) media.add(k);
				else if (k.tag.equals("background")) backgrounds.put(integer(k, "id", 0), k);
			}
			// the stack's files, as they are (a model's file is not imported by Godot: the runtime reads it as it is); the
			// author's Godot files it keeps (godot/) back where they were
			for (Map.Entry<String, byte[]> e : others.entrySet()) {
				if (e.getKey().startsWith(GodotKept.FOLDER)) {
					String path = e.getKey().substring(GodotKept.FOLDER.length());
					if (GodotKept.never(path) || !StackFiles.safe(path)) r.issues.add(new Issue("kept", "stack", 0, "the kept Godot file " + path + " is not put back: HyperZebra writes that place"));
					else r.put(path, e.getValue());
					continue;
				}
				r.put(FILES + e.getKey(), e.getValue());
			}
			for (Map.Entry<String, byte[]> e : others.entrySet())
				if ((isModelFile(e.getKey()) || badProfile(e.getKey(), e.getValue())) && !e.getKey().startsWith(GodotKept.FOLDER))
					r.put(FILES + e.getKey() + ".import", KEEP_IMPORT);
			for (GodotKept.Entry e : kept)
				if (!e.own) r.issues.add(new Issue("kept", e.node.isEmpty() ? "stack" : e.node, 0, "only the name of " + e.path + " is kept (someone else's code is not in the stack): it is not in the project"));
				else if (!others.containsKey(GodotKept.FOLDER + e.path)) r.issues.add(new Issue("kept", e.node.isEmpty() ? "stack" : e.node, 0, "the kept Godot file " + e.path + " is not in the stack's folder " + GodotKept.FOLDER + ": it is not in the project"));
			uses3D = uses3D();
			tileSets();
			// backgrounds first: the cards put them in
			for (StackText.Node k : root.elements()) if (k.tag.equals("background")) background(k);
			List<Integer> cardIds = new ArrayList<>();
			List<String> cardScenes = new ArrayList<>(), cardNames = new ArrayList<>();
			List<Integer> cardBgs = new ArrayList<>();
			for (StackText.Node k : root.elements()) {
				if (!k.tag.equals("card")) continue;
				int id = integer(k, "id", 0);
				cardIds.add(id);
				cardScenes.add("res://" + STACK + "cards/" + id + "/card.tscn");
				cardNames.add(leaf(k, "name", ""));
				cardBgs.add(integer(k, "background", 0));
				card(k);
			}
			stackScene(cardIds, cardScenes, cardNames, cardBgs);
			if (uses3D) threeD();
			project();
			// what has no place in Godot: hz/text/ as the text form has it; the fields' texts too (a field's node has its text,
			// but not once the author puts a script of their own on it that is not HyperZebra's: GodotReturn takes it from here then)
			for (Map.Entry<String, byte[]> e : text.entrySet())
				if (!textUsed.contains(e.getKey()) || e.getKey().endsWith(".txt")) r.put(TEXT + e.getKey(), e.getValue());
			r.put("hz/.gdignore", "");
			credits();
			record();
			return r;
		}

		// ---------------------------------------------------------------------------------------- stack

		/** The card window's standard menus (StandardMenuTable, the desktop's at the start) as JSON for the runtime:
		 *  [{"en": "Edit", "ja": "編集", "items": [{"en": "Copy", "ja": "コピー", "key": "C", "on": true, "check": false,
		 *  "checked": false, "sep": false}, …]}, …]; depth-2 submenu items are left out. */
		static String standardMenusJson() {
			International ja = null;
			try { ja = new International("ja"); } catch (Exception e) { ja = null; }
			StringBuilder b = new StringBuilder("[");
			boolean in = false, firstMenu = true, firstItem = true;
			for (String line : StandardMenuTable.TABLE.split("\n")) {
				if (line.startsWith("#bar")) { in = line.equals("#bar card"); continue; }
				if (!in || line.isEmpty()) continue;
				int depth = 0;
				while (depth < line.length() && line.charAt(depth) == '\t') depth++;
				if (depth > 1) continue;
				String rest = line.substring(depth), flags = "";
				int tab = rest.indexOf('\t');
				if (tab >= 0) { flags = rest.substring(tab + 1); rest = rest.substring(0, tab); }
				char kind = rest.charAt(0);
				String text = rest.length() > 2 ? rest.substring(2) : "";
				boolean checked = kind == 'C' && text.startsWith("+");
				if (checked) text = text.substring(1);
				String jt = ja == null || text.isEmpty() ? text : ja.getText(text);
				if (depth == 0) {
					if (!firstMenu) b.append("]},");
					firstMenu = false;
					firstItem = true;
					b.append("{\"en\":").append(json(text)).append(",\"ja\":").append(json(jt)).append(",\"items\":[");
					continue;
				}
				String key = "";
				int k = flags.indexOf('k');
				if (k >= 0) {
					int e = k + 1;
					while (e < flags.length() && Character.isDigit(flags.charAt(e))) e++;
					int code = Integer.parseInt(flags.substring(k + 1, e));
					if ((code >= 'A' && code <= 'Z') || (code >= '0' && code <= '9')) key = String.valueOf((char) code);
				}
				if (!firstItem) b.append(',');
				firstItem = false;
				b.append("{\"en\":").append(json(text)).append(",\"ja\":").append(json(jt)).append(",\"key\":").append(json(key))
					.append(",\"on\":").append(flags.indexOf('d') < 0).append(",\"check\":").append(kind == 'C')
					.append(",\"checked\":").append(checked).append(",\"sep\":").append(kind == 'S').append('}');
			}
			if (!firstMenu) b.append("]}");
			return b.append(']').toString();
		}

		/**
		 * The stack's tilesets (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.1) as HZStackData.tilesets_json, read as OTileset.readAll
		 * reads them: [{id, name, picture, tileSize, spacing, margin, tiles: {"n": {property: value}}, terrains}]; "" none
		 */
		static String tilesetsJson(StackText.Node st) {
			StackText.Node all = st == null ? null : st.child("tilesets2d");
			if (all == null) return "";
			StringBuilder b = new StringBuilder("[");
			boolean first = true;
			for (StackText.Node ts : all.elements()) {
				if (!ts.tag.equals("tileset2d")) continue;
				int id = 0;
				try { id = Integer.parseInt(attr(ts, "id", "0").trim()); } catch (NumberFormatException e) { }
				if (id <= 0) continue;
				int tw = 16, th = 16, spacing = 0, margin = 0;
				String[] size = attr(ts, "tileSize", "16,16").split(",");
				try { tw = Math.max(1, Integer.parseInt(size[0].trim())); th = Math.max(1, Integer.parseInt(size[size.length - 1].trim())); } catch (NumberFormatException e) { }
				try { spacing = Math.max(0, Integer.parseInt(attr(ts, "spacing", "0").trim())); } catch (NumberFormatException e) { }
				try { margin = Math.max(0, Integer.parseInt(attr(ts, "margin", "0").trim())); } catch (NumberFormatException e) { }
				if (!first) b.append(',');
				first = false;
				b.append("{\"id\":").append(id).append(",\"name\":").append(json(attr(ts, "name", ""))).append(",\"picture\":").append(json(attr(ts, "picture", "")))
					.append(",\"tileSize\":[").append(tw).append(',').append(th).append("],\"spacing\":").append(spacing).append(",\"margin\":").append(margin)
					.append(",\"tiles\":{");
				boolean firstTile = true;
				StringBuilder terrains = new StringBuilder();
				for (StackText.Node tl : ts.elements()) {
					if (tl.tag.equals("tile")) {
						int n = 0;
						try { n = Integer.parseInt(attr(tl, "n", "0").trim()); } catch (NumberFormatException e) { }
						if (n <= 0) continue;
						StringBuilder props = new StringBuilder();
						for (String[] a : tl.attrs) {
							if (a[0].equals("n")) continue;
							if (props.length() > 0) props.append(',');
							props.append(json(a[0].toLowerCase(Locale.ROOT))).append(':').append(json(StackText.unescape(a[1])));
						}
						if (props.length() == 0) continue;
						if (!firstTile) b.append(',');
						firstTile = false;
						b.append(json(Integer.toString(n))).append(":{").append(props).append('}');
					} else if (tl.tag.equals("terrain")) {
						String[] ns = attr(tl, "tiles", "").split(",");
						int kind = 0;
						try { kind = Integer.parseInt(attr(tl, "kind", "0").trim()); } catch (NumberFormatException e) { }
						if ((kind != 16 && kind != 47) || ns.length != kind) continue;
						StringBuilder list = new StringBuilder();
						try { for (String x : ns) { if (list.length() > 0) list.append(','); list.append(Integer.parseInt(x.trim())); } }
						catch (NumberFormatException e) { continue; }
						if (terrains.length() > 0) terrains.append(',');
						terrains.append('[').append(json(attr(tl, "name", ""))).append(',').append(kind).append(",[").append(list).append("]]");
					}
				}
				b.append("},\"terrains\":[").append(terrains).append("]}");
			}
			return first ? "" : b.append(']').toString();
		}

		static String json(String s) {
			StringBuilder b = new StringBuilder("\"");
			for (char c : s.toCharArray()) {
				if (c == '"' || c == '\\') b.append('\\').append(c);
				else if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
				else b.append(c);
			}
			return b.append('"').toString();
		}

		void stackScene(List<Integer> ids, List<String> scenes, List<String> names, List<Integer> bgs) throws XmlException {
			GodotTextWriter.Doc data = GodotTextWriter.Doc.resource("Resource", "HZStackData", uid("stack.tres"));
			String script = data.ext("Script", RT + "hz_stack_data.gd", GodotRuntime.uid("runtime/hz_stack_data.gd"));
			data.resource.put("script", GodotTextWriter.extResource(script));
			data.resource.put("stack_name", GodotTextWriter.str(stackName));
			data.resource.put("card_size", GodotTextWriter.vector2i(width, height));
			data.resource.put("card_ids", GodotTextWriter.packedInts(ids));
			data.resource.put("card_scenes", GodotTextWriter.packedStrings(scenes));
			data.resource.put("card_names", GodotTextWriter.packedStrings(names));
			data.resource.put("card_backgrounds", GodotTextWriter.packedInts(bgs));
			// how the scripts cut words, find and count bytes: the stack's text encoding and whether HyperCard made it
			StackText.Node st = root.child("stack");
			String enc = st == null ? "JAPANESE" : leaf(st, "legacyTextEncoding", "JAPANESE").trim();
			data.resource.put("text_encoding", GodotTextWriter.str(enc.toLowerCase(Locale.ROOT)));
			boolean byHc = st != null && StackCompat.runAs(leaf(st, "compat", "hz1")).hyperCard();
			data.resource.put("made_by_hypercard", GodotTextWriter.bool(byHc));
			// made from an OpenXTalk stack (origin="OXT", compat oxt: OStack.oxtOrigin): its conditions read anything but true as false
			if (oxt) data.resource.put("oxt_origin", GodotTextWriter.bool(true));
			// what the runtime keeps of the player's changes (HZChanges): for this export, and none of a locked stack
			data.resource.put("fingerprint", GodotTextWriter.str(fingerprint(r.files)));
			if (bool(st, "cantModify", false)) data.resource.put("cant_modify", GodotTextWriter.bool(true));
			// HyperZebra's standard menus as scripts see them (menu "Edit", the menus), in English and Japanese
			data.resource.put("menus_json", GodotTextWriter.str(standardMenusJson()));
			// the version and the long version the scripts see: the HyperZebra that exported them
			data.resource.put("hz_version", GodotTextWriter.str(HZ.version));
			data.resource.put("hz_long_version", GodotTextWriter.str(HZ.hcVersionCode(HZ.longVersion)));
			// the version of this stack: the versions that made, compacted and changed it (HyperCard's codes; the date the
			// game adds when it is read)
			String cur = HZ.hcVersionCode(HZ.longVersion);
			String created = st == null || leaf(st, "createdByVersion", "").isBlank() ? cur : HZ.hcVersionCode(leaf(st, "createdByVersion", "").trim());
			String compacted = st == null || leaf(st, "lastCompactedVersion", "").isBlank() ? created : HZ.hcVersionCode(leaf(st, "lastCompactedVersion", "").trim());
			String first = st == null || leaf(st, "firstEditedVersion", "").isBlank() ? compacted : HZ.hcVersionCode(leaf(st, "firstEditedVersion", "").trim());
			String last = st == null || leaf(st, "lastEditedVersion", "").isBlank() ? cur : HZ.hcVersionCode(leaf(st, "lastEditedVersion", "").trim());
			data.resource.put("stack_versions", GodotTextWriter.str(created + "," + compacted + "," + first + "," + last));
			// the stack's look of its 3D (Look3D's text)
			String look = st == null ? "" : leaf(st, "look3d", "");
			if (!look.isBlank()) data.resource.put("look3d", GodotTextWriter.str(look));
			List<Integer> bgIds = new ArrayList<>();
			List<String> bgNames = new ArrayList<>();
			for (StackText.Node k : root.elements()) if (k.tag.equals("background")) { bgIds.add(integer(k, "id", 0)); bgNames.add(leaf(k, "name", "")); }
			data.resource.put("background_ids", GodotTextWriter.packedInts(bgIds));
			data.resource.put("background_names", GodotTextWriter.packedStrings(bgNames));
			java.util.TreeMap<String, String> sounds = new java.util.TreeMap<>(), icons = new java.util.TreeMap<>(), pictures = new java.util.TreeMap<>();
			// (a sound's base note, when not middle C: the note play's notes are played against, by the name or id it is played as)
			java.util.TreeMap<String, String> notes = new java.util.TreeMap<>();
			// (a colour icon before the ICON of its ID or name, as HyperZebra shows a button's icon: Rsrc.getDisplayImage)
			for (boolean colourIcons : new boolean[] {true, false}) for (StackText.Node md : media) {
				String type = mediaType(md), f = leaf(md, "file", "").trim(), nm = leaf(md, "name", "").trim().toLowerCase(Locale.ROOT);
				if (f.isEmpty() || !others.containsKey(f) || type.equals("cicn") != colourIcons) continue;
				String id = Integer.toString(integer(md, "id", 0));
				java.util.TreeMap<String, String> into = type.equals("SND") || type.equals("snd ") || type.equals("TAUD") ? sounds : type.equals("ICON") || type.equals("cicn") ? icons
					: type.equals("PICT") ? pictures : null;
				if (into == null || into.containsKey(id) && (nm.isEmpty() || into.containsKey(nm))) continue;
				String res = into == sounds ? sound(f) : texture(f);
				if (res == null) {
					r.issues.add(new Issue("approximated", "stack", 0, type + " " + id + " (" + f + ") is not a " + (into == sounds ? "sound" : "picture")
						+ " HyperZebra can read: it is " + (into == sounds ? "silent" : "not shown") + " in Godot"));
					continue;
				}
				if (into == sounds) for (String k : nm.isEmpty() ? new String[] {id} : new String[] {id, nm}) {
					int note = baseNote(f, k);
					if (!into.containsKey(k) && note != 60) notes.put(k, Integer.toString(note));
				}
				into.putIfAbsent(id, res);
				if (!nm.isEmpty()) into.putIfAbsent(nm, res);
			}
			data.resource.put("sounds", GodotTextWriter.dict(sounds));
			if (!notes.isEmpty()) data.resource.put("sound_notes", GodotTextWriter.dict(notes));
			// (a muffle or a reverb somewhere: a browser's sounds are mixed by Godot then, HZChannels)
			if (text.entrySet().stream().anyMatch(e -> e.getKey().endsWith(".hts") && SOUND_EFFECTS.matcher(new String(e.getValue(), StandardCharsets.UTF_8)).find())) data.resource.put("sound_effects", "true");
			// (dialogueSkip somewhere: the lines of dialogues read are kept, HZGame.read_line)
			if (text.entrySet().stream().anyMatch(e -> e.getKey().endsWith(".hts") && DIALOGUE_SKIP.matcher(new String(e.getValue(), StandardCharsets.UTF_8)).find())) data.resource.put("dialogue_skip", "true");
			data.resource.put("icons", GodotTextWriter.dict(icons));
			if (!pictures.isEmpty()) data.resource.put("pictures", GodotTextWriter.dict(pictures));
			// (what sprites show for their animation, walkAnimation and idleAnimation: the runtime reads the files, HZAnimation)
			java.util.TreeMap<String, String> animations = new java.util.TreeMap<>();
			for (StackText.Node md : media) {
				String f = leaf(md, "file", "").trim(), nm = leaf(md, "name", "").trim().toLowerCase(Locale.ROOT);
				if (!mediaType(md).equals("ANIM") || !others.containsKey(f)) continue;
				animations.putIfAbsent(Integer.toString(integer(md, "id", 0)), "res://" + FILES + f);
				if (!nm.isEmpty()) animations.putIfAbsent(nm, "res://" + FILES + f);
			}
			if (!animations.isEmpty()) data.resource.put("animations", GodotTextWriter.dict(animations));
			String tilesets = tilesetsJson(st);
			if (!tilesets.isEmpty()) data.resource.put("tilesets_json", GodotTextWriter.str(tilesets));
			// the timelines and card animations (GODOT-INTEROP-SPEC-ja.md §5.6: HZTimelines plays them)
			String timelines = GodotTimelines.json(root, others, media, GodotTimelines.usesAnalysis(text), r.issues, this::sound);
			if (!timelines.isEmpty()) data.resource.put("timelines_json", GodotTextWriter.str(timelines));
			data.resource.put("runtime", GodotTextWriter.str(RUNTIME));
			if (!caught.isEmpty()) data.resource.put("caught_commands", GodotTextWriter.packedStrings(new ArrayList<>(caught)));
			// the game's: template2Ds, actions, save data, how many things spawn may make (G3)
			templates(data);
			String actions = st == null ? "" : leaf(st, "actions", "").replace("\r\n", "\n").replace('\r', '\n').strip();
			if (!actions.isEmpty()) data.resource.put("actions", GodotTextWriter.str(actions));
			String saveId = st == null ? "" : leaf(st, "saveId", "").trim();
			if (!saveId.isEmpty()) data.resource.put("save_id", GodotTextWriter.str(saveId));
			int saveVersion = st == null ? 0 : integer(st, "saveVersion", 0);
			if (saveVersion > 0) data.resource.put("save_version", Integer.toString(saveVersion));
			int spawnLimit = st == null ? 0 : integer(st, "spawnLimit", 0);
			if (spawnLimit > 0) data.resource.put("spawn_limit", Integer.toString(Math.min(1_000_000, spawnLimit)));
			if (st != null && leaf(st, "pauseWhenInactive", "").trim().equalsIgnoreCase("false")) data.resource.put("pause_when_inactive", "false");
			if (st != null && leaf(st, "showStats", "").trim().equalsIgnoreCase("true")) data.resource.put("show_stats", "true");
			// the touch controls (INPUT-TOUCH-PWA-SPEC-ja.md §4.2; a card's own are in its metadata/hz)
			String touchControls = st == null ? "" : leaf(st, "touchControls", "").trim();
			if (!touchControls.isEmpty()) data.resource.put("touch_controls", GodotTextWriter.str(touchControls));
			if (st != null && leaf(st, "touchFeedback", "").trim().equalsIgnoreCase("false")) data.resource.put("touch_feedback", "false");
			r.put(STACK + "stack.tres", data.text());

			GodotTextWriter.Doc scene = GodotTextWriter.Doc.scene(uid("stack.tscn"));
			String dataId = scene.ext("Resource", "res://" + STACK + "stack.tres", uid("stack.tres"));
			String scriptPath = script("stack.hts", "stack", "HZStack", "hz_stack.gd");
			String sid = scene.ext("Script", scriptPath, scriptUid(scriptPath));
			GodotTextWriter.Node n = scene.root(nodeName(stackName, "Stack"), "Control");
			n.set("offset_right", GodotTextWriter.real(width)).set("offset_bottom", GodotTextWriter.real(height));
			n.set("script", GodotTextWriter.extResource(sid));
			attach(scene, n, "stack", scriptPath, "stack");
			n.set("data", GodotTextWriter.extResource(dataId));
			if (st != null) userProps(n, st);
			effects(n, st, "effects", "effects", "effect_strength", "stack");
			r.put(STACK + "stack.tscn", scene.text());
		}

		/** The GDScript for a text-form script (scriptPath), or the runtime's class when there is none: its res:// path */
		String script(String scriptPath, String where, String baseClass, String runtimeFile) {
			return script(scriptPath, where, baseClass, runtimeFile, null);
		}

		/** The same, with the element whose script it is: a script the text form left in its element (an element written on
		 *  one line, as a panel of Panel UI Lab, is not split into a .hts file) is taken from there */
		String script(String scriptPath, String where, String baseClass, String runtimeFile, StackText.Node holder) {
			String source = plainOf(scriptPath);
			if (source == null && holder != null) {
				String inline = leaf(holder, "script", "");
				if (!inline.isBlank()) return scriptFrom(inline, scriptPath, where, baseClass);
			}
			if (source == null) return RT + runtimeFile;
			String hts = STACK + scriptPath;
			String gd = STACK + scriptPath.substring(0, scriptPath.length() - 4) + ".hz.gd";
			r.put(hts, source + "\n");
			GodotScriptCompiler.Output out = GodotScriptCompiler.compile(source, baseClass, scriptPath, caught, oxt);
			r.put(gd, out.gdscript);
			r.put(gd + ".uid", GodotTextWriter.uid(stackKey + gd) + "\n");
			r.scripts++;
			r.lines += out.lines;
			r.compiled += out.compiled;
			for (GodotScriptCompiler.Problem p : out.problems) r.issues.add(new Issue(p.kind, where + " (" + scriptPath + ")", p.line, p.what));
			return "res://" + gd;
		}

		String scriptUid(String resPath) {
			if (resPath.startsWith(RT)) return GodotRuntime.uid(resPath.substring(("res://" + ADDON).length()));
			return GodotTextWriter.uid(stackKey + resPath.substring("res://".length()));
		}

		void project() {
			GodotTextWriter.Project p = new GodotTextWriter.Project();
			p.set("application", "config/name", GodotTextWriter.str(stackName));
			p.set("application", "run/main_scene", GodotTextWriter.str("res://" + STACK + "stack.tscn"));
			p.set("application", "config/features", "PackedStringArray(\"4.4\", \"GL Compatibility\")");
			p.set("application", "config/icon", GodotTextWriter.str("res://" + (others.containsKey("icon.png") ? FILES : "") + "icon.png"));
			p.set("autoload", "HZ", GodotTextWriter.str("*" + RT + "hz.gd"));
			// the author's autoloads the stack keeps (§9.3): back after HyperZebra's, in their order
			for (GodotKept.Entry e : kept) {
				if (e.autoload.isEmpty() || !e.own || !others.containsKey(GodotKept.FOLDER + e.path)) continue;
				if (!e.autoload.matches("[A-Za-z_][A-Za-z0-9_]*") || e.autoload.equals("HZ")) {
					r.issues.add(new Issue("kept", "stack", 0, "the author's autoload " + e.autoload + " (" + e.path + ") is not put back: HyperZebra's has that name"));
					continue;
				}
				p.set("autoload", e.autoload, GodotTextWriter.str("*res://" + e.path));
			}
			p.set("display", "window/size/viewport_width", Integer.toString(width));
			p.set("display", "window/size/viewport_height", Integer.toString(height));
			p.set("display", "window/stretch/mode", GodotTextWriter.str("canvas_items"));
			p.set("display", "window/stretch/aspect", GodotTextWriter.str("keep"));
			// the runtime's editor plugin (GODOT-INTEROP-SPEC-ja.md §11.3): the HyperZebra dock, .hts made into .hz.gd on save
			p.set("editor_plugins", "enabled", "PackedStringArray(\"res://" + ADDON + "plugin.cfg\")");
			// a card is white where nothing is drawn (as in HyperZebra), not Godot's grey
			p.set("rendering", "environment/defaults/default_clear_color", "Color(1, 1, 1, 1)");
			p.set("rendering", "renderer/rendering_method", GodotTextWriter.str("gl_compatibility"));
			p.set("rendering", "renderer/rendering_method.mobile", GodotTextWriter.str("gl_compatibility"));
			p.set("rendering", "textures/canvas_textures/default_texture_filter", "0");
			// the 3D physics: Jolt (HZPhysics3D's bodies, cloths and joints; GODOT-INTEROP-SPEC-ja.md §6.1)
			if (uses3D) p.set("physics", "3d/physics_engine", GodotTextWriter.str("Jolt Physics"));
			// the 3D frame the shading reads (HZView3D fills it)
			if (uses3D) {
				p.set("shader_globals", "hz_frame3d", "{\n\"type\": \"sampler2D\",\n\"value\": \"\"\n}");
				for (int i = 0; i < GodotShading3D.MAX_GODOT_SHADOW_VIEWS; i++)
					p.set("shader_globals", "hz_shadow" + i, "{\n\"type\": \"sampler2D\",\n\"value\": \"\"\n}");
			}
			r.put("project.godot", p.text());
			r.put(".gitignore", "# Godot 4+ specific ignores\n.godot/\n/android/\n/export/\n");
			icons();
			for (Map.Entry<String, byte[]> e : GodotRuntime.files().entrySet()) r.put(ADDON + e.getKey(), e.getValue());
		}

		/**
		 * The project's icon and the draft of Godot's export presets (GODOT-INTEROP-SPEC-ja.md §5.5, INPUT-TOUCH-PWA-SPEC-ja.md §5):
		 * icon.png made as the web export's (PwaExport: the stack's icon.png, else its first card's or background's picture,
		 * else its name's first letter) when the stack has no icon.png of its own; export_presets.cfg with Web (an app for
		 * phones: the stack's webDisplay and orientation, the icon's edge colour behind it), macOS, Windows and Linux, built
		 * into export/ (which Godot does not read), with the files the runtime reads as they are (the scripts' text, the
		 * stack's other files). The presets are a draft: written when the project has none, then the author's.
		 */
		void icons() {
			java.awt.image.BufferedImage art = null;
			List<String> pictures = new ArrayList<>(List.of("icon.png"));
			for (StackText.Node k : root.elements()) {
				if (!k.tag.equals("card")) continue;
				pictures.add(leaf(k, "bitmap", "").trim());
				StackText.Node bg = backgrounds.get(integer(k, "background", 0));
				if (bg != null) pictures.add(leaf(bg, "bitmap", "").trim());
				break;
			}
			for (String name : pictures) {
				byte[] b = name.isEmpty() ? null : others.get(name);
				if (b == null) continue;
				try { art = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(b)); } catch (IOException | RuntimeException e) { art = null; }
				if (art != null) break;
			}
			if (art == null) art = StackIcon.letter(stackName);
			java.awt.Color back = StackIcon.edgeColour(art);
			if (!others.containsKey("icon.png")) {
				try {
					java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
					javax.imageio.ImageIO.write(StackIcon.icon(art, 512, false, back), "png", png);
					r.put("icon.png", png.toByteArray());
				} catch (IOException e) { r.issues.add(new Issue("approximated", "icon.png", 0, "the icon could not be made: " + e.getMessage())); }
			}
			r.put("export/.gdignore", "");
			StackText.Node st = root.child("stack");
			String display = st == null ? "" : leaf(st, "webDisplay", "").trim().toLowerCase(Locale.ROOT);
			String orientation = st == null ? "" : leaf(st, "orientation", "").trim().toLowerCase(Locale.ROOT);
			String file = stackName.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
			if (file.isEmpty()) file = "Game";
			String include = "*.hts, " + FILES + "*" + (uses3D ? ", " + THREE_D + "*.json" : "");
			StringBuilder b = new StringBuilder();
			preset(b, 0, "Web", "Web", "export/web/index.html", include, String.join("\n",
				"progressive_web_app/enabled=true",
				"progressive_web_app/display=" + switch (display) { case "standalone" -> 1; case "minimal-ui" -> 2; case "browser" -> 3; default -> 0; },
				"progressive_web_app/orientation=" + switch (orientation) { case "landscape" -> 1; case "portrait" -> 2; default -> 0; },
				String.format(Locale.ROOT, "progressive_web_app/background_color=Color(%.4f, %.4f, %.4f, 1)", back.getRed() / 255.0, back.getGreen() / 255.0, back.getBlue() / 255.0),
				"html/canvas_resize_policy=2", "html/focus_canvas_on_start=true", "variant/thread_support=false"));
			preset(b, 1, "macOS", "macOS", "export/macos/" + file + ".zip", include, "");
			preset(b, 2, "Windows Desktop", "Windows Desktop", "export/windows/" + file + ".exe", include, "");
			preset(b, 3, "Linux", "Linux", "export/linux/" + file + ".x86_64", include, "");
			r.drafts.put("export_presets.cfg", b.toString().getBytes(StandardCharsets.UTF_8));
		}

		static void preset(StringBuilder b, int n, String name, String platform, String path, String include, String options) {
			b.append(n == 0 ? "" : "\n").append("[preset.").append(n).append("]\n\n")
				.append("name=").append(GodotTextWriter.str(name)).append('\n')
				.append("platform=").append(GodotTextWriter.str(platform)).append('\n')
				.append("runnable=true\nadvanced_options=false\ndedicated_server=false\ncustom_features=\"\"\n")
				.append("export_filter=\"all_resources\"\n")
				.append("include_filter=").append(GodotTextWriter.str(include)).append('\n')
				.append("exclude_filter=\"\"\n")
				.append("export_path=").append(GodotTextWriter.str(path)).append('\n')
				.append("patches=PackedStringArray()\nencryption_include_filters=\"\"\nencryption_exclude_filters=\"\"\nseed=0\n")
				.append("encrypt_pck=false\nencrypt_directory=false\nscript_export_mode=2\n\n")
				.append("[preset.").append(n).append(".options]\n\n")
				.append("custom_template/debug=\"\"\ncustom_template/release=\"\"\n"); // (a section with no keys is not read)
			if (!options.isEmpty()) b.append(options).append('\n');
		}

		void credits() {
			String xml = new String(text.getOrDefault("stack.xml", new byte[0]), StandardCharsets.UTF_8);
			StringBuilder b = new StringBuilder();
			b.append(stackName).append('\n').append("=".repeat(Math.max(3, Math.min(60, stackName.length())))).append("\n\n");
			b.append("This Godot project was written by HyperZebra ").append(HZ.longVersion).append(" from the stack \"").append(stackName).append("\".\n\n");
			b.append("addons/hyperzebra (the HyperZebra runtime) is under the MIT licence (addons/hyperzebra/LICENSE.txt).\n");
			b.append("Godot Engine is under the MIT licence: a game made with it must show Godot's licence notice\n");
			b.append("(Engine.get_license_text()) and its third-party notices, as Godot's documentation asks.\n");
			try {
				AssetLedger l = AssetCredits.ledgerIn(xml.isEmpty() ? new String(text.get("stack.xml"), StandardCharsets.UTF_8) : xml);
				if (l != null && !l.rows.isEmpty()) {
					java.nio.file.Path tmp = Files.createTempDirectory("hz-godot-credits");
					try {
						AssetCredits.write(l, stackName, tmp);
						b.append('\n').append(Files.readString(tmp.resolve(AssetCredits.FILE), StandardCharsets.UTF_8));
						java.nio.file.Path lic = tmp.resolve(AssetCredits.FOLDER);
						if (Files.isDirectory(lic)) try (java.util.stream.Stream<java.nio.file.Path> s = Files.list(lic)) {
							for (java.nio.file.Path f : (Iterable<java.nio.file.Path>) s.sorted()::iterator) r.put(AssetCredits.FOLDER + "/" + f.getFileName(), Files.readAllBytes(f));
						}
					} finally { CliSession.deleteTree(tmp); }
				}
			} catch (IOException | RuntimeException e) {
				r.issues.add(new Issue("approximated", "stack", 0, "The asset credits could not be written: " + e.getMessage()));
			}
			r.put("CREDITS.txt", b.toString());
		}

		/** hz/hzgodot.json: the form, the versions, where the stack's files went, and a digest of every file written */
		void record() {
			StringBuilder b = new StringBuilder("{\n");
			b.append("  \"format\": ").append(FORMAT).append(",\n");
			b.append("  \"hyperzebra\": ").append(Json.quote(HZ.longVersion)).append(",\n");
			b.append("  \"runtime\": ").append(Json.quote(RUNTIME)).append(",\n");
			b.append("  \"stack\": ").append(Json.quote(stackName)).append(",\n");
			b.append("  \"files\": ").append(Json.quote(FILES)).append(",\n");
			b.append("  \"text\": ").append(Json.quote(TEXT)).append(",\n");
			TreeMap<String, String> written = new TreeMap<>(), objects = new TreeMap<>(), keptFiles = new TreeMap<>();
			for (Map.Entry<String, byte[]> e : r.files.entrySet()) written.put(e.getKey(), digest(e.getValue()));
			// (the author's files put back: written, but theirs, GodotReturn keeps them again)
			for (String k : others.keySet())
				if (k.startsWith(GodotKept.FOLDER) && r.files.containsKey(k.substring(GodotKept.FOLDER.length())))
					keptFiles.put(k.substring(GodotKept.FOLDER.length()), written.get(k.substring(GodotKept.FOLDER.length())));
			// (each object of the stack as it was exported: its text-form file's digest, to tell later what Godot and what
			// the stack changed since, GodotReturn.merge)
			for (Map.Entry<String, byte[]> e : text.entrySet()) objects.put(e.getKey(), digest(e.getValue()));
			digests(b, written, objects, keptFiles);
			r.put(RECORD, b.toString());
		}

		// ---------------------------------------------------------------------------------------- cards and backgrounds

		void background(StackText.Node bg) throws XmlException {
			int id = integer(bg, "id", 0);
			String dir = "backgrounds/" + id + "/";
			String scene = STACK + dir + "background.tscn";
			bgScene.put(id, scene);
			backgrounds.put(id, bg);
			GodotTextWriter.Doc doc = GodotTextWriter.Doc.scene(uid(dir + "background.tscn"));
			String scriptPath = script(dir + "background.hts", "background " + id, "HZBackground", "hz_background.gd", bg);
			GodotTextWriter.Node n = doc.root(nodeName(leaf(bg, "name"), "Background " + id), "Control");
			layerRoot(doc, n, bg, dir + "background.xml", scriptPath, id);
			n.set("mouse_filter", "2"); // clicks on its empty places go to the card
			pictures(doc, bg, dir);
			HashMap<Integer, String> fieldNodes = new HashMap<>(), buttonNodes = new HashMap<>();
			bgFieldNode.put(id, fieldNodes);
			bgButtonNode.put(id, buttonNodes);
			Map<Integer, StackText.Node> contents = contents(bg, "background");
			parts(doc, bg, dir, "background " + id, contents, fieldNodes, buttonNodes, true);
			world3d(doc, bg, dir, "background " + id);
			sprites(doc, n, bg, dir, "background " + id);
			r.put(scene, doc.text());
			r.backgrounds++;
		}

		void card(StackText.Node cd) throws XmlException {
			int id = integer(cd, "id", 0);
			String dir = "cards/" + id + "/";
			GodotTextWriter.Doc doc = GodotTextWriter.Doc.scene(uid(dir + "card.tscn"));
			String scriptPath = script(dir + "card.hts", "card " + id, "HZCard", "hz_card.gd", cd);
			String cardName = leaf(cd, "name");
			GodotTextWriter.Node n = doc.root(nodeName(cardName, "Card " + id), "Control");
			layerRoot(doc, n, cd, dir + "card.xml", scriptPath, id);
			int bgId = integer(cd, "background", 0);
			String bgPath = bgScene.get(bgId);
			if (bgPath != null) {
				String ext = doc.ext("PackedScene", "res://" + bgPath, uid("backgrounds/" + bgId + "/background.tscn"));
				doc.instance("Background", ".", ext);
				// this card's texts of the background's fields, and its highlights of the background's buttons
				Map<Integer, StackText.Node> bgContents = contents(cd, "background");
				boolean anyOverride = false;
				for (Map.Entry<Integer, StackText.Node> e : bgContents.entrySet()) {
					String fieldNode = bgFieldNode.get(bgId).get(e.getKey());
					String buttonNode = bgButtonNode.get(bgId).get(e.getKey());
					StackText.Node c = e.getValue();
					if (fieldNode != null && c.child("text") != null) {
						String file = dir + "bg-field-" + e.getKey() + ".txt";
						String t = text.containsKey(file) ? plainOf(file) : leaf(c, "text", "");
						GodotTextWriter.Node o = doc.override(fieldNode, "Background");
						o.set("text", GodotTextWriter.str(t));
						textLook(o, c, t);
						if (text.containsKey(file)) {
							o.set("metadata/hz_card_text", GodotTextWriter.str(file));
							o.set("metadata/hz_card_text_base", GodotTextWriter.str(digest(t)));
						}
						anyOverride = true;
					} else if (buttonNode != null && c.child("highlight") != null) {
						GodotTextWriter.Node o = doc.override(buttonNode, "Background");
						o.set("hilite", GodotTextWriter.bool(bool(c, "highlight", false)));
						anyOverride = true;
					}
				}
				if (anyOverride) doc.editable.add("Background");
			} else {
				r.issues.add(new Issue("approximated", "card " + id, 0, "The card's background " + bgId + " is not in the stack"));
			}
			pictures(doc, cd, dir);
			Map<Integer, StackText.Node> contents = contents(cd, "card");
			parts(doc, cd, dir, "card " + id, contents, new HashMap<>(), new HashMap<>(), false);
			world3d(doc, cd, dir, "card " + id);
			sprites(doc, n, cd, dir, "card " + id);
			r.put(STACK + dir + "card.tscn", doc.text());
			r.cards++;
		}

		// ---------------------------------------------------------------------------------------- 3D (G4)

		/** Whether the stack shows or makes 3D: a card's or background's space, its own shaders, a script's 3D words */
		boolean uses3D;
		static final java.util.regex.Pattern THREE_D_WORDS = java.util.regex.Pattern.compile("(?i)\\b(?:model3d|camera3d|light3d|emitter3d|node3d|material3d"
			+ "|template3d|sky3d|look3d|sunlight3d|build3d|place3d|scatter3d|nodes3d|clicknode3d|scene3d|world3d|shader3d|shaders3d)\\b");

		boolean uses3D() {
			for (StackText.Node k : root.elements()) {
				if ((k.tag.equals("card") || k.tag.equals("background")) && k.child("world3d") != null) return true;
				if (k.tag.equals("card") || k.tag.equals("background"))
					for (StackText.Node sh : k.elements())
						if (sh.tag.equals("shape") && sh.child("scene3d") != null) return true; // (a scene3D window)
			}
			StackText.Node st = root.child("stack");
			if (st != null && st.child("shaders3d") != null) return true;
			for (Map.Entry<String, byte[]> e : text.entrySet())
				if (e.getKey().endsWith(".hts") && THREE_D_WORDS.matcher(new String(e.getValue(), StandardCharsets.UTF_8)).find()) return true;
			return false;
		}

		/**
		 * What the runtime's 3D reads (GODOT-INTEROP-SPEC-ja.md §6.2-6.3): HyperZebra's shading with the stack's own shaders
		 * (GodotShading3D: the include and the table of the shaders), the material presets' table, and the pictures of the made
		 * textures the stack's 3D and scripts name (Godot has no NoiseTexture of HyperZebra's: they are made here)
		 */
		void threeD() {
			List<ShaderGraph3D> own = new ArrayList<>();
			HashSet<String> seen = new HashSet<>();
			StackText.Node st = root.child("stack");
			StackText.Node shaders = st == null ? null : st.child("shaders3d");
			if (shaders != null) for (StackText.Node k : shaders.elements()) {
				if (!k.tag.equals("shader3d")) continue;
				String name = attr(k, "name", "").trim();
				if (name.isEmpty() || !seen.add(name.toLowerCase(Locale.ROOT))) continue;
				ShaderGraph3D g = GodotShading3D.stackGraph(name, leaf(k, "text"), leaf(k, "graph"));
				if (g == null) {
					r.issues.add(new Issue("approximated", "shader3D " + name, 0, "The shader makes no graph: what chose it draws as with no shader, as in HyperZebra"));
					continue;
				}
				own.add(g);
			}
			ShaderGraph3D[] graphs = GodotShading3D.graphs(own);
			r.put(GodotShading3D.INCLUDE, GodotShading3D.include(graphs));
			r.put(GodotShading3D.TABLE, GodotShading3D.table(graphs));
			materialPresets();
			shapePresets();
			GodotPresets3D.Used shapes = bakedShapes();
			noiseTextures(shapes);
			skies();
		}

		/**
		 * The shape presets' table as HZPresets3D reads it (stack/3d/presets3d.json): each preset's id, layer, look, material,
		 * version and parameters (name, kind, range, default, choices, colour, a points parameter's default), so a recipe reads
		 * and is written back in Godot as in HyperZebra. The makers themselves are the runtime's (hz_presets3d.gd and the files
		 * it calls), but for the shapes of version 2 (bakedShapes).
		 */
		void shapePresets() {
			StringBuilder b = new StringBuilder("[");
			boolean first = true;
			for (Presets3D.Info i : Presets3D.list()) {
				b.append(first ? "\n  " : ",\n  ");
				first = false;
				b.append("{\"id\": ").append(Json.quote(i.id)).append(", \"layer\": ").append(Json.quote(i.layer))
					.append(", \"look\": ").append(Json.quote(i.look)).append(", \"material\": ").append(Json.quote(i.material))
					.append(", \"version\": ").append(i.kind.version).append(", \"params\": ").append(GodotPresets3D.params(i.kind)).append('}');
			}
			r.put(THREE_D + "presets3d.json", b.append("\n]\n").toString());
		}

		/**
		 * The version-2 shapes the stack names (3D-MODELER-SPEC-ja.md §19), made here for the runtime to read (GodotPresets3D): its
		 * nodes' recipes, those its scripts have in quotes, and shapes near those its scripts put together
		 */
		GodotPresets3D.Used bakedShapes() {
			GodotPresets3D.Used used = GodotPresets3D.used(root);
			for (Map.Entry<String, String> f : used.files.entrySet()) r.put(f.getKey(), f.getValue());
			for (String id : used.atRunTime)
				r.issues.add(new Issue("approximated", "preset " + id, 0, "A script puts this preset's recipe together while it runs: a value not in the stack "
					+ "as written shows the nearest of the shapes made at the export in Godot (sizes and colours are exact)"));
			return used;
		}

		/**
		 * The material presets a shape preset gives its model and its other slots (its parts' too): its own material, then
		 * what the default recipe makes, then each choice of its choice parameters (a flower's colour, a tree's kind). The
		 * recipes are version 1's, the shapes the runtime makes; a version-2 shape's looks are its own (bakedShapes).
		 */
		static java.util.Set<String> presetLooks(Presets3D.Info i) {
			java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
			if (!i.material.isEmpty()) out.add(i.material);
			List<Recipe3D> rs = new ArrayList<>();
			Recipe3D d = Presets3D.recipe(i.id + "@1", null);
			rs.add(d);
			for (Recipe3D.Param p : i.kind.params)
				if (p.kind == Recipe3D.CHOICE) for (String c : p.choices) rs.add(d.with(Map.of(p.name, c), null));
			for (Recipe3D rc : rs) {
				try { GodotPresets3D.looks(rc, out); } catch (RuntimeException e) { continue; }
			}
			out.remove("");
			return out;
		}

		/** The material presets as HZMaterialPresets3D reads them: their values, a made texture as its texture value */
		void materialPresets() {
			StringBuilder b = new StringBuilder("[");
			List<String[]> ids = new ArrayList<>();
			for (String id : MaterialPresets3D.ids()) ids.add(new String[] {id, ""});
			for (String id : new String[] {"figure/eye", "figure/pupil", "figure/mouth", "figure/nose", "toon/outline"}) ids.add(new String[] {id, "made"});
			boolean first = true;
			for (String[] e : ids) {
				MaterialPresets3D.Look l = MaterialPresets3D.look(e[0]);
				if (l == null) continue;
				b.append(first ? "\n  " : ",\n  ");
				first = false;
				b.append("{\"id\": ").append(Json.quote(e[0])).append(", \"color\": ").append(l.color & 0xffffff)
					.append(", \"metallic\": ").append(GodotShading3D.num(l.metallic)).append(", \"roughness\": ").append(GodotShading3D.num(l.roughness))
					.append(", \"alpha\": ").append(GodotShading3D.num(l.alpha)).append(", \"emissive\": ").append(l.emissive & 0xffffff)
					.append(", \"texture\": ").append(Json.quote(l.textureValue())).append(", \"bumps\": ").append(l.bumps)
					.append(", \"doubleSided\": ").append(l.doubleSided).append(", \"cutout\": ").append(l.cutout).append(", \"unlit\": ").append(l.unlit);
				if (!e[1].isEmpty()) b.append(", \"made\": true");
				b.append('}');
			}
			r.put(THREE_D + "materials3d.json", b.append("\n]\n").toString());
		}

		static final java.util.regex.Pattern QUOTED = java.util.regex.Pattern.compile("\"([^\"\\n]{1,400})\"");

		/**
		 * The made textures ("noise …", NoiseTexture) the stack's 3D and scripts name, themselves or by a material preset, and
		 * some of those its scripts put together: pictures and stack/3d/noise.json (GodotNoise)
		 */
		void noiseTextures(GodotPresets3D.Used shapes) {
			TreeMap<String, String> texts = new TreeMap<>();
			java.util.TreeSet<String> words = new java.util.TreeSet<>();
			wordsOf(root, words);
			java.util.TreeSet<String> baked = new java.util.TreeSet<>();
			for (Recipe3D rc : shapes.recipes.values()) GodotPresets3D.looks(rc, baked);
			words.addAll(baked);
			for (String w : words) {
				String t = w.trim();
				if (t.regionMatches(true, 0, "noise", 0, 5) && (t.length() == 5 || Character.isWhitespace(t.charAt(5)))) {
					Recipe3D rc = NoiseTexture.recipe(t.substring(5), null);
					if (rc == null) continue;
					String c = "noise " + rc.canonical();
					texts.put(t, c);
					texts.put(c, c);
				} else if (t.length() < 80) {
					MaterialPresets3D.Look l = MaterialPresets3D.look(t);
					String c = l == null ? "" : l.textureValue();
					if (!c.isEmpty()) texts.put(c, c);
					// a shape preset named ("nature/flower"): the textures of the material presets its models take
					Presets3D.Info pi = l == null ? Presets3D.info(Recipe3D.idOf(t)) : null;
					if (pi != null) for (String look : presetLooks(pi)) {
						MaterialPresets3D.Look pl = MaterialPresets3D.look(look);
						String pc = pl == null ? "" : pl.textureValue();
						if (!pc.isEmpty()) texts.put(pc, pc);
					}
				}
			}
			GodotNoise made = GodotNoise.of(texts, shapes);
			for (Map.Entry<String, byte[]> f : made.files().entrySet()) r.put(f.getKey(), f.getValue());
			for (String id : made.atRunTime)
				r.issues.add(new Issue("approximated", "texture noise " + id, 0, "A script puts this made texture's text together while it runs: a value not in the "
					+ "stack as written shows the nearest of the pictures made at the export in Godot (colours are exact)"));
		}

		/**
		 * The skies (sky3D: Sky3D's day, night, space, color and gradient) the stack's 3D and scripts name: each one's picture
		 * (stack/3d/skies/, as wide as twice its height, as the sky sphere's texture coordinates run) and what it tells the
		 * lights, in stack/3d/skies.json: {"texts": {text as written: its canonical value}, "skies": {canonical value:
		 * {"picture", "sun": the way to it or null, "sunColor": linear, "sunIntensity", "ambient", "fog": 0xRRGGBB}}}. One a
		 * script makes of pieces is not among them: the runtime says so when it is set.
		 */
		void skies() {
			TreeMap<String, String> texts = new TreeMap<>();
			java.util.TreeSet<String> words = new java.util.TreeSet<>();
			wordsOf(root, words);
			List<String> kinds = Sky3D.kinds();
			for (String w : words) {
				String t = w.trim();
				if (t.isEmpty() || t.length() > 400) continue;
				String id = Recipe3D.idOf(t);
				if (id.equals("image") || !kinds.contains(id)) continue;
				Recipe3D rc = Sky3D.recipe(t, null);
				if (rc == null) continue;
				String c = rc.canonical();
				texts.put(t, c);
				texts.put(c, c);
			}
			if (texts.isEmpty()) return;
			StringBuilder skies = new StringBuilder();
			boolean first = true;
			for (String c : new java.util.TreeSet<>(texts.values())) {
				Recipe3D rc = Sky3D.recipe(c, null);
				if (rc == null) continue;
				Sky3D.Made m = Sky3D.made(rc);
				java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(m.width, m.height, java.awt.image.BufferedImage.TYPE_INT_RGB);
				img.setRGB(0, 0, m.width, m.height, m.argb, 0, m.width);
				java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
				try { javax.imageio.ImageIO.write(img, "png", png); } catch (IOException e) { continue; }
				String path = THREE_D + "skies/" + GodotTextWriter.hex(GodotTextWriter.sha256(c.getBytes(StandardCharsets.UTF_8)), 8) + ".png";
				r.put(path, png.toByteArray());
				skies.append(first ? "\n    " : ",\n    ").append(Json.quote(c)).append(": {\"picture\": ").append(Json.quote("res://" + path))
					.append(", \"sun\": ").append(m.sunToward == null ? "null" : nums(m.sunToward))
					.append(", \"sunColor\": ").append(m.sunColor == null ? "null" : nums(m.sunColor))
					.append(", \"sunIntensity\": ").append(GodotShading3D.num(m.sunIntensity))
					.append(", \"ambient\": ").append(m.ambient & 0xffffff).append(", \"fog\": ").append(m.fog & 0xffffff).append('}');
				first = false;
			}
			StringBuilder b = new StringBuilder("{\n  \"texts\": {");
			first = true;
			for (Map.Entry<String, String> e : texts.entrySet()) {
				b.append(first ? "\n    " : ",\n    ").append(Json.quote(e.getKey())).append(": ").append(Json.quote(e.getValue()));
				first = false;
			}
			b.append("\n  },\n  \"skies\": {").append(skies);
			r.put(THREE_D + "skies.json", b.append("\n  }\n}\n").toString());
		}

		static String nums(float[] v) {
			StringBuilder b = new StringBuilder("[");
			for (int i = 0; i < v.length; i++) b.append(i == 0 ? "" : ", ").append(GodotShading3D.num(v[i]));
			return b.append(']').toString();
		}

		/** The attribute values of the stack's XML and the quoted texts of its scripts */
		static void wordsOf(StackText.Node n, java.util.Set<String> into) {
			for (String[] a : n.attrs) into.add(StackText.unescape(a[1]));
			for (StackText.Node k : n.elements()) {
				if (!k.hasElements() && (k.tag.equals("script") || k.tag.equals("text"))) {
					java.util.regex.Matcher m = QUOTED.matcher(StackText.unescape(k.leaf()));
					while (m.find()) into.add(m.group(1));
				}
				wordsOf(k, into);
			}
		}

		/**
		 * The 3D space of a card or background (GODOT-INTEROP-SPEC-ja.md §6.1): a "World3D" node (HZWorld3D; the scene3d element's
		 * attributes in its hz) and a node a node3d (HZNode3D, or its own script's class), in the node it is in: its kind, id,
		 * name, the node it is in, place, turn and size as HyperZebra saved them, its other attributes in hz, its material3d and
		 * emitter elements. Written parents first; when that is not HyperZebra's order, each node's place in it is its
		 * metadata/hz_order. The text form's world3d.json stays in hz/text/: the space goes back to HyperZebra as it was.
		 */
		void world3d(GodotTextWriter.Doc doc, StackText.Node layer, String dir, String where) {
			StackText.Node w = layer.child("world3d");
			StackText.Node sc = w == null ? null : w.child("scene3d");
			if (sc == null) return;
			scene3d(doc, sc, ".", dir + "world3d/", where);
		}

		/**
		 * A scene3d element (a 3D space's or a scene3D window's) as a World3D node in the node at (its nodes' scripts in
		 * scriptDir: world3d/ or shape-N/, as StackText splits them)
		 */
		void scene3d(GodotTextWriter.Doc doc, StackText.Node sc, String at, String scriptDir, String where) {
			String worldPath = at.equals(".") ? "World3D" : at + "/World3D";
			GodotTextWriter.Node wn = doc.child("World3D", "Node3D", at);
			wn.set("script", GodotTextWriter.extResource(doc.ext("Script", RT + "hz_world3d.gd", GodotRuntime.uid("runtime/hz_world3d.gd"))));
			LinkedHashMap<String, String> wa = new LinkedHashMap<>();
			for (String[] a : sc.attrs) wa.put(a[0], StackText.unescape(a[1]));
			if (!wa.isEmpty()) wn.set("hz", GodotTextWriter.dict(wa));
			List<StackText.Node> nodes = new ArrayList<>();
			for (StackText.Node k : sc.elements()) {
				if (k.tag.equals("node3d")) nodes.add(k);
				else r.issues.add(new Issue("kept", where, 0, "<" + k.tag + "> of the 3D space is kept for HyperZebra and not shown in Godot yet"));
			}
			HashMap<Integer, StackText.Node> byId = new HashMap<>();
			for (StackText.Node k : nodes) byId.putIfAbsent((int) number(k, "id", 0), k);
			// the node each is in (none: in a node not there, or in itself round about)
			java.util.IdentityHashMap<StackText.Node, Integer> up = new java.util.IdentityHashMap<>();
			for (StackText.Node k : nodes) {
				int p = (int) number(k, "parent", 0);
				HashSet<Integer> seen = new HashSet<>();
				seen.add((int) number(k, "id", 0));
				int q = p;
				boolean ok = p != 0 && byId.containsKey(p);
				while (ok && q != 0) {
					if (!seen.add(q)) { ok = false; break; }
					StackText.Node pn = byId.get(q);
					if (pn == null) break;
					q = (int) number(pn, "parent", 0);
				}
				up.put(k, ok ? p : 0);
			}
			java.util.LinkedHashMap<Integer, List<StackText.Node>> kids = new java.util.LinkedHashMap<>();
			for (StackText.Node k : nodes) kids.computeIfAbsent(up.get(k), x -> new ArrayList<>()).add(k);
			List<StackText.Node> order = new ArrayList<>();
			java.util.ArrayDeque<StackText.Node> todo = new java.util.ArrayDeque<>();
			List<StackText.Node> roots = kids.getOrDefault(0, List.of());
			for (int i = roots.size() - 1; i >= 0; i--) todo.push(roots.get(i));
			while (!todo.isEmpty()) {
				StackText.Node k = todo.pop();
				order.add(k);
				int id = (int) number(k, "id", 0);
				if (byId.get(id) != k) continue; // (a node of the same id as one before: none is in it)
				List<StackText.Node> in = kids.getOrDefault(id, List.of());
				for (int i = in.size() - 1; i >= 0; i--) todo.push(in.get(i));
			}
			boolean same = true;
			for (int i = 0; i < nodes.size() && same; i++) same = i < order.size() && order.get(i) == nodes.get(i);
			java.util.IdentityHashMap<StackText.Node, Integer> index = new java.util.IdentityHashMap<>();
			for (int i = 0; i < nodes.size(); i++) index.put(nodes.get(i), i);
			HashMap<Integer, String> pathOf = new HashMap<>();
			HashMap<String, Names> namesIn = new HashMap<>();
			for (StackText.Node k : order) {
				int id = (int) number(k, "id", 0);
				int p = up.get(k);
				String parent = p == 0 ? worldPath : pathOf.get(p);
				String kind = attr(k, "kind", "model");
				String nm = attr(k, "name", "");
				String fallback = switch (kind) { case "camera" -> "Camera"; case "light" -> "Light"; case "emitter" -> "Emitter"; default -> "Model"; } + " " + id;
				String nn = namesIn.computeIfAbsent(parent, x -> new Names()).take(nodeName(nm, fallback), "n" + id);
				if (byId.get(id) == k) pathOf.put(id, parent + "/" + nn);
				GodotTextWriter.Node g = doc.child(nn, "Node3D", parent);
				String source = leaf(k, "script", "");
				String htsPath = scriptDir + "node-" + id + ".hts";
				String scriptPath = source.isBlank() ? RT + "hz_node3d.gd" : text.containsKey(htsPath)
					? script(htsPath, where + " node3D " + id, "HZNode3D", "hz_node3d.gd") : scriptFrom(source, htsPath, where + " node3D " + id, "HZNode3D");
				g.set("script", GodotTextWriter.extResource(doc.ext("Script", scriptPath, scriptUid(scriptPath))));
				g.set("hz_kind", GodotTextWriter.str(kind));
				g.set("hz_id", Integer.toString(id));
				if (!nm.isEmpty()) g.set("hz_name", GodotTextWriter.str(nm));
				int parentAttr = (int) number(k, "parent", 0);
				if (parentAttr != 0) g.set("hz_parent", Integer.toString(parentAttr));
				float[] pos = floats(attr(k, "position", ""), 3, new float[] {0, 0, 0});
				float[] rot = floats(attr(k, "rotation", ""), 4, new float[] {0, 0, 0, 1});
				float[] scl = floats(attr(k, "scale", ""), 3, new float[] {1, 1, 1});
				if (pos[0] != 0 || pos[1] != 0 || pos[2] != 0) g.set("hz_position", "Vector3(" + f(pos[0]) + ", " + f(pos[1]) + ", " + f(pos[2]) + ")");
				if (rot[0] != 0 || rot[1] != 0 || rot[2] != 0 || rot[3] != 1)
					g.set("hz_rotation", "Quaternion(" + f(rot[0]) + ", " + f(rot[1]) + ", " + f(rot[2]) + ", " + f(rot[3]) + ")");
				if (scl[0] != 1 || scl[1] != 1 || scl[2] != 1) g.set("hz_scale", "Vector3(" + f(scl[0]) + ", " + f(scl[1]) + ", " + f(scl[2]) + ")");
				LinkedHashMap<String, String> a = new LinkedHashMap<>();
				for (String[] x : k.attrs)
					if (!java.util.Set.of("kind", "id", "name", "parent", "position", "rotation", "scale", "visible").contains(x[0])) a.put(x[0], StackText.unescape(x[1]));
				if (!a.isEmpty()) g.set("hz", GodotTextWriter.dict(a));
				// (kept and read back in Godot, not yet drawn: GODOT-INTEROP-SPEC-ja.md §6.1)
				if (!a.getOrDefault("gaze", "").isBlank())
					r.issues.add(new Issue("approximated", where + " node3D " + id, 0, "its gaze is kept, but the head and eyes do not turn to it in Godot yet"));
				List<String> mats = new ArrayList<>();
				for (StackText.Node e : k.elements()) {
					if (e.tag.equals("script")) continue;
					LinkedHashMap<String, String> ea = new LinkedHashMap<>();
					for (String[] x : e.attrs) ea.put(x[0], StackText.unescape(x[1]));
					if (e.tag.equals("material3d")) mats.add(GodotTextWriter.dict(ea));
					else if (e.tag.equals("emitter")) g.set("hz_emitter", GodotTextWriter.dict(ea));
					else if (e.tag.equals("userProps")) {
						states(g, e);
						if (ownProps(k))
							r.issues.add(new Issue("kept", where + " node3D " + id, 0, "A node's own properties are kept for HyperZebra and not in Godot yet"));
					}
					else r.issues.add(new Issue("kept", where + " node3D " + id, 0, "<" + e.tag + "> of a node is kept for HyperZebra and not shown in Godot yet"));
				}
				if (!mats.isEmpty()) g.set("hz_materials", "[" + String.join(", ", mats) + "]");
				if ("false".equals(attr(k, "visible", ""))) g.set("visible", "false");
				if (!same) g.set("metadata/hz_order", Integer.toString(index.get(k)));
			}
		}

		/** n floats of a "x,y,z" attribute (HyperZebra reads them as floats), else def */
		static float[] floats(String text, int n, float[] def) {
			String[] it = text.split(",");
			if (it.length != n) return def;
			float[] out = new float[n];
			try { for (int i = 0; i < n; i++) out[i] = Float.parseFloat(it[i].trim()); } catch (NumberFormatException e) { return def; }
			for (float v : out) if (!Float.isFinite(v)) return def;
			return out;
		}

		/** A float as Godot reads it back as the same float */
		static String f(float v) { return GodotTextWriter.num(Double.parseDouble(Float.toString(v))); }

		/** The root node of a card or background scene: its size, script, id, name and own file */
		void layerRoot(GodotTextWriter.Doc doc, GodotTextWriter.Node n, StackText.Node layer, String xmlPath, String scriptPath, int id) {
			n.set("offset_right", GodotTextWriter.real(width)).set("offset_bottom", GodotTextWriter.real(height));
			String sid = doc.ext("Script", scriptPath, scriptUid(scriptPath));
			n.set("script", GodotTextWriter.extResource(sid));
			attach(doc, n, layer.tag + " " + id, scriptPath, layer.tag + " " + id);
			n.set("hz_id", Integer.toString(id));
			String name = leaf(layer, "name", "");
			if (!name.isEmpty()) n.set("hz_name", GodotTextWriter.str(name));
			String own = textOf(xmlPath);
			if (own != null) {
				n.set("metadata/hz", GodotTextWriter.str(own));
				n.set("metadata/hz_file", GodotTextWriter.str(xmlPath));
			}
			n.set("metadata/hz_base", base(new String[] {"name", GodotTextWriter.str(name)}));
			effects(n, layer, "effects", "effects", "effect_strength", layer.tag + " " + id);
			effects(n, layer, "pictureEffects", "picture_effects", "picture_effect_strength", layer.tag + " " + id + " picture");
			userProps(n, layer);
		}

		/** metadata/hz_base: what a node showed when written */
		String base(String[]... kv) {
			StringBuilder b = new StringBuilder("{\n");
			for (int i = 0; i < kv.length; i++) b.append(GodotTextWriter.str(kv[i][0])).append(": ").append(kv[i][1]).append(i + 1 < kv.length ? ",\n" : "\n");
			return b.append('}').toString();
		}

		/**
		 * The sprite layer of a card or background (SPRITE-GAMELOOP-SPEC-ja.md §7.1, GODOT-INTEROP-SPEC-ja.md §5.5): its settings on
		 * the root (HZLayer's), its sprites as HZSprite nodes under a "Sprites" node in their order (the runtime hides it and
		 * draws them in its sprite layer); a sprite's own script extends HZSprite
		 */
		void sprites(GodotTextWriter.Doc doc, GodotTextWriter.Node root, StackText.Node layer, String dir, String where) {
			StackText.Node sps = layer.child("sprites");
			if (sps == null) return;
			int sl = (int) number(sps, "layer", 0);
			if (sl > 0) root.set("sprite_layer", Integer.toString(sl));
			double[] sc = numbers(attr(sps, "scroll", ""), 2);
			if (sc != null) { root.set("sprite_scroll_x", GodotTextWriter.real(sc[0])); root.set("sprite_scroll_y", GodotTextWriter.real(sc[1])); }
			double z = number(sps, "zoom", 1);
			if (z != 1 && z >= 0.1 && z <= 10) root.set("sprite_zoom", GodotTextWriter.real(z));
			String follow = attr(sps, "follow", "");
			if (!follow.isEmpty()) root.set("sprite_follow", GodotTextWriter.str(follow));
			double[] bounds = numbers(attr(sps, "bounds", ""), 4);
			if (bounds != null) root.set("sprite_bounds", packedFloats(bounds));
			String hit = attr(sps, "hitGroups", "");
			if (!hit.isEmpty()) root.set("hit_groups", GodotTextWriter.str(hit));
			double lag = number(sps, "followLag", 0);
			if (lag > 0 && lag <= 0.99) root.set("follow_lag", GodotTextWriter.real(lag));
			double[] dz = numbers(attr(sps, "deadzone", ""), 2);
			if (dz != null && dz[0] >= 0 && dz[1] >= 0) { root.set("deadzone_w", GodotTextWriter.real(dz[0])); root.set("deadzone_h", GodotTextWriter.real(dz[1])); }
			double[] la = numbers(attr(sps, "lookAhead", ""), 2);
			if (la != null) { root.set("look_ahead_x", GodotTextWriter.real(la[0])); root.set("look_ahead_y", GodotTextWriter.real(la[1])); }
			if ("false".equals(attr(sps, "pixelSnap", "true"))) root.set("sprite_pixel_snap", "false");
			double[] fr = numbers(attr(sps, "followRect", ""), 4);
			if (fr != null && fr[2] > fr[0] && fr[3] > fr[1]) root.set("follow_rect", packedFloats(fr));
			int last = (int) number(sps, "lastId", 0);
			if (last > 0) root.set("last_sprite_id", Integer.toString(last));
			double wc = number(sps, "walkCell", 0);
			if (wc >= 2 && wc <= 1000) root.set("walk_cell", GodotTextWriter.real(wc));
			boolean holder = false;
			Names names = new Names();
			for (StackText.Node k : sps.elements()) {
				if (k.tag.equals("emitter")) {
					if (!holder) { doc.child("Sprites", "Node2D", "."); holder = true; }
					emitter(doc, k, names, where);
					continue;
				}
				if (k.tag.equals("picturelayer")) {
					if (!holder) { doc.child("Sprites", "Node2D", "."); holder = true; }
					pictureLayer(doc, k, names, where);
					continue;
				}
				if (k.tag.equals("tilelayer")) {
					if (!holder) { doc.child("Sprites", "Node2D", "."); holder = true; }
					tileLayer(doc, k, names, where);
					continue;
				}
				if (!k.tag.equals("sprite")) {
					r.issues.add(new Issue("kept", where, 0, "<" + k.tag + "> of the sprite layer is kept for HyperZebra and not shown in Godot yet"));
					continue;
				}
				if (!holder) { doc.child("Sprites", "Node2D", "."); holder = true; }
				int id = (int) number(k, "id", 0);
				String nm = attr(k, "name", "");
				String nn = names.take(nodeName(nm, "Sprite " + id), "sprite" + id);
				GodotTextWriter.Node s = doc.child(nn, "Node2D", "Sprites");
				String source = leaf(k, "script", "");
				String scriptPath = source.isBlank() ? RT + "hz_sprite.gd"
					: scriptFrom(source, dir + "sprite-" + id + ".hts", where + " sprite " + id, "HZSprite");
				s.set("script", GodotTextWriter.extResource(doc.ext("Script", scriptPath, scriptUid(scriptPath))));
				attach(doc, s, where + " sprite " + id, scriptPath, where + " sprite " + id);
				s.set("hz_id", Integer.toString(id));
				if (!nm.isEmpty()) s.set("hz_name", GodotTextWriter.str(nm));
				spriteProperties(s, k, where);
			}
		}

		/** OEmitter.ATTRIBUTE_NAMES: an emitter's settings in the order HyperZebra reads them */
		static final String[] EMITTER_SETTINGS = {"loc", "depth", "emitRate", "duration", "cycle", "warmUp", "deleteWhenDone", "emitShape", "lifetime", "speed",
			"direction", "spread", "gravity", "drag", "size", "color", "opacity", "spin", "angle", "particle", "tint", "blend", "attachTo", "offset",
			"space", "maxParticles", "seed", "preset"};

		/**
		 * A particle emitter (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4) as an HZEmitter2D node among the sprites: its settings kept
		 * as HyperZebra writes them (a line each, "name: value", in the order OEmitter.readXML reads them), its id, name, depth,
		 * visible and emitting as the node's own
		 */
		void emitter(GodotTextWriter.Doc doc, StackText.Node k, Names names, String where) {
			int id = (int) number(k, "id", 0);
			String nm = attr(k, "name", "");
			GodotTextWriter.Node e = doc.child(names.take(nodeName(nm, "Emitter " + id), "emitter" + id), "Node2D", "Sprites");
			String path = RT + "hz_emitter_2d.gd";
			e.set("script", GodotTextWriter.extResource(doc.ext("Script", path, scriptUid(path))));
			e.set("hz_id", Integer.toString(id));
			if (!nm.isEmpty()) e.set("hz_name", GodotTextWriter.str(nm));
			double depth = number(k, "depth", 0);
			if (depth != 0) e.set("depth", GodotTextWriter.real(depth));
			double[] loc = numbers(attr(k, "loc", ""), 2);
			if (loc != null) e.set("position", GodotTextWriter.vector2(loc[0], loc[1]));
			StringBuilder b = new StringBuilder();
			for (String a : EMITTER_SETTINGS) {
				String v = k.attr(a);
				if (v == null) continue;
				if (b.length() > 0) b.append('\n');
				b.append(a).append(": ").append(StackText.unescape(v).replace('\n', ' ').replace('\r', ' '));
			}
			if (b.length() > 0) e.set("settings", GodotTextWriter.str(b.toString()));
			if ("false".equals(attr(k, "visible", ""))) e.set("visible", "false");
			if ("false".equals(attr(k, "emitting", ""))) e.set("emitting", "false");
			if (k.child("userProps") != null || k.child("properties") != null)
				r.issues.add(new Issue("kept", where, 0, "An emitter2D's own properties are kept for HyperZebra and not in Godot yet"));
		}

		/**
		 * A picture layer (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3) as an HZPictureLayer2D node among the sprites, its attributes
		 * read as OPictureLayer.readXML reads them
		 */
		void pictureLayer(GodotTextWriter.Doc doc, StackText.Node k, Names names, String where) {
			int id = (int) number(k, "id", 0);
			String nm = attr(k, "name", "");
			GodotTextWriter.Node l = doc.child(names.take(nodeName(nm, "Picture Layer " + id), "picturelayer" + id), "Node2D", "Sprites");
			String path = RT + "hz_picture_layer_2d.gd";
			l.set("script", GodotTextWriter.extResource(doc.ext("Script", path, scriptUid(path))));
			l.set("hz_id", Integer.toString(id));
			if (!nm.isEmpty()) l.set("hz_name", GodotTextWriter.str(nm));
			String pic = attr(k, "picture", "");
			if (!pic.isEmpty()) l.set("picture", GodotTextWriter.str(pic));
			String rep = attr(k, "repeat", "none");
			if (!rep.equals("none") && Set.of("x", "y", "xy").contains(rep)) l.set("repeat", GodotTextWriter.str(rep));
			String[] o = attr(k, "origin", "0,0").split(",");
			try {
				double ox = Double.parseDouble(o[0].trim()), oy = Double.parseDouble(o[o.length - 1].trim());
				if (ox != 0) l.set("origin_x", GodotTextWriter.real(ox));
				if (oy != 0) l.set("origin_y", GodotTextWriter.real(oy));
				l.set("position", GodotTextWriter.vector2(ox, oy));
			} catch (NumberFormatException e) { }
			double depth = number(k, "depth", 0);
			if (depth != 0) l.set("depth", GodotTextWriter.real(depth));
			double op = Math.max(0, Math.min(100, number(k, "opacity", 100)));
			if (op != 100) l.set("opacity", GodotTextWriter.real(op));
			if ("false".equals(attr(k, "visible", ""))) l.set("visible", "false");
			String[] px = attr(k, "parallax", "1").trim().split(",");
			try {
				double x = Double.parseDouble(px[0].trim()), y = px.length == 2 ? Double.parseDouble(px[1].trim()) : x;
				if (px.length <= 2 && Math.abs(x) <= 10 && Math.abs(y) <= 10) {
					if (x != 1) l.set("parallax_x", GodotTextWriter.real(x));
					if (y != 1) l.set("parallax_y", GodotTextWriter.real(y));
				}
			} catch (NumberFormatException e) { }
			String[] sp = attr(k, "scrollSpeed", "0,0").split(",");
			try {
				double sx = Double.parseDouble(sp[0].trim()), sy = Double.parseDouble(sp[sp.length - 1].trim());
				if (sx != 0) l.set("scroll_speed_x", GodotTextWriter.real(sx));
				if (sy != 0) l.set("scroll_speed_y", GodotTextWriter.real(sy));
			} catch (NumberFormatException e) { }
			if (k.child("userProps") != null || k.child("properties") != null)
				r.issues.add(new Issue("kept", where, 0, "A pictureLayer2D's own properties are kept for HyperZebra and not in Godot yet"));
		}

		/** A tileset written as a Godot TileSet (tileSets): its resource, uid and atlas grid */
		static final class TileSetOut {
			final String path, uid; final int columns, rows;
			TileSetOut(String path, String uid, int columns, int rows) { this.path = path; this.uid = uid; this.columns = columns; this.rows = rows; }
		}
		final HashMap<Integer, TileSetOut> tileSets = new HashMap<>();

		/**
		 * The stack's tilesets as Godot TileSets (stack/tilesets/tileset-<id>.tres, GODOT-INTEROP-SPEC-ja.md §9.1, G5), for the
		 * author to draw the tile layers with in Godot's editor: one atlas source of the tileset's picture with a tile for each
		 * of HyperZebra's (numbered 1, 2, 3… from the top left, OTileset: tile n at atlas ((n-1) % columns, (n-1) / columns)).
		 * The runtime still draws with HyperZebra's computation (HZTileLayer); the TileSet is for the editor and the way back.
		 */
		void tileSets() {
			StackText.Node st = root.child("stack");
			StackText.Node all = st == null ? null : st.child("tilesets2d");
			if (all == null) return;
			for (StackText.Node ts : all.elements()) {
				if (!ts.tag.equals("tileset2d")) continue;
				int id = 0;
				try { id = Integer.parseInt(attr(ts, "id", "0").trim()); } catch (NumberFormatException e) { }
				if (id <= 0) continue;
				int tw = 16, th = 16, spacing = 0, margin = 0;
				String[] size = attr(ts, "tileSize", "16,16").split(",");
				try { tw = Math.max(1, Integer.parseInt(size[0].trim())); th = Math.max(1, Integer.parseInt(size[size.length - 1].trim())); } catch (NumberFormatException e) { }
				try { spacing = Math.max(0, Integer.parseInt(attr(ts, "spacing", "0").trim())); } catch (NumberFormatException e) { }
				try { margin = Math.max(0, Integer.parseInt(attr(ts, "margin", "0").trim())); } catch (NumberFormatException e) { }
				String file = pictureFile(attr(ts, "picture", ""));
				String picture = file == null ? null : texture(file);
				int[] px = picture == null ? null : pictureSize(picture.startsWith("res://" + MEDIA) ? r.files.get(picture.substring(6)) : others.get(file));
				int cols = px == null ? 0 : Math.max(0, (px[0] - 2 * margin + spacing) / (tw + spacing));
				int rows = px == null ? 0 : Math.max(0, (px[1] - 2 * margin + spacing) / (th + spacing));
				if (cols == 0 || rows == 0 || cols > 0xFFFF || rows > 0xFFFF || (long) cols * rows > 65536) {
					r.issues.add(new Issue("approximated", "stack", 0, "tileset2D id " + id + ": its picture is not one Godot's editor can cut into tiles; its tile layers are shown but not drawable in Godot's editor"));
					continue;
				}
				String uid = uid("tileset/" + id);
				GodotTextWriter.Doc d = GodotTextWriter.Doc.resource("TileSet", null, uid);
				String tex = d.ext("Texture2D", picture, null);
				GodotTextWriter.Sub a = d.sub("TileSetAtlasSource");
				a.set("texture", GodotTextWriter.extResource(tex));
				if (margin != 0) a.set("margins", GodotTextWriter.vector2i(margin, margin));
				if (spacing != 0) a.set("separation", GodotTextWriter.vector2i(spacing, spacing));
				a.set("texture_region_size", GodotTextWriter.vector2i(tw, th));
				for (int y = 0; y < rows; y++) for (int x = 0; x < cols; x++) a.set(x + ":" + y + "/0", "0");
				d.resource.put("tile_size", GodotTextWriter.vector2i(tw, th));
				d.resource.put("sources/0", GodotTextWriter.subResource(a.id));
				String path = STACK + "tilesets/tileset-" + id + ".tres";
				r.put(path, d.text());
				tileSets.put(id, new TileSetOut("res://" + path, uid, cols, rows));
			}
		}

		/** The stack's file a tileset's picture is (an icon, colour icon or picture resource by id or name, or a file), as the runtime's picture_texture finds it; null none */
		String pictureFile(String ref) {
			String k = ref.trim(), low = k.toLowerCase(Locale.ROOT);
			if (k.isEmpty()) return null;
			for (int pass = 0; pass < 2; pass++) {
				for (StackText.Node md : media) {
					String type = mediaType(md), f = leaf(md, "file", "").trim();
					boolean icon = type.equals("ICON") || type.equals("cicn");
					if (pass == 0 ? !icon : !type.equals("PICT")) continue;
					if (f.isEmpty() || !others.containsKey(f)) continue;
					if (Integer.toString(integer(md, "id", 0)).equals(k) || leaf(md, "name", "").trim().toLowerCase(Locale.ROOT).equals(low)) return f;
				}
			}
			return others.containsKey(k) ? k : null;
		}

		/**
		 * A tile layer (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.2) as an HZTileLayer node among the sprites, read as
		 * OTileLayer.readXML reads it: its cells a PackedInt32Array, a row after another (a flipped tile's top bits kept).
		 * When its tileset is a Godot TileSet (tileSets) and every cell is one of its tiles, the cells are instead a
		 * TileMapLayer child "Tiles" the author draws on in Godot's editor (the runtime reads it, GodotReturn brings it back).
		 */
		void tileLayer(GodotTextWriter.Doc doc, StackText.Node k, Names names, String where) {
			int id = (int) number(k, "id", 0);
			String nm = attr(k, "name", "");
			String nodeName = names.take(nodeName(nm, "Tile Layer " + id), "tilelayer" + id);
			GodotTextWriter.Node l = doc.child(nodeName, "Node2D", "Sprites");
			String path = RT + "hz_tile_layer.gd";
			l.set("script", GodotTextWriter.extResource(doc.ext("Script", path, scriptUid(path))));
			l.set("hz_id", Integer.toString(id));
			if (!nm.isEmpty()) l.set("hz_name", GodotTextWriter.str(nm));
			int ts = 0;
			try { ts = Integer.parseInt(attr(k, "tileset", "0").trim()); } catch (NumberFormatException e) { }
			if (ts != 0) l.set("tileset_id", Integer.toString(ts));
			String[] sz = attr(k, "size", "0,0").split(",");
			int c = 0, rw = 0;
			try { c = Math.max(0, Integer.parseInt(sz[0].trim())); rw = Math.max(0, Integer.parseInt(sz[sz.length - 1].trim())); } catch (NumberFormatException e) { }
			if ((long) c * rw > (1 << 24)) { c = 0; rw = 0; }
			String[] o = attr(k, "origin", "0,0").split(",");
			try {
				double ox = Double.parseDouble(o[0].trim()), oy = Double.parseDouble(o[o.length - 1].trim());
				if (ox != 0) l.set("origin_x", GodotTextWriter.real(ox));
				if (oy != 0) l.set("origin_y", GodotTextWriter.real(oy));
				l.set("position", GodotTextWriter.vector2(ox, oy));
			} catch (NumberFormatException e) { }
			double depth = number(k, "depth", 0);
			if (depth != 0) l.set("depth", GodotTextWriter.real(depth));
			double op = Math.max(0, Math.min(100, number(k, "opacity", 100)));
			if (op != 100) l.set("opacity", GodotTextWriter.real(op));
			if ("false".equals(attr(k, "visible", ""))) l.set("visible", "false");
			if ("true".equals(attr(k, "locked", ""))) l.set("locked", "true");
			String[] px = attr(k, "parallax", "1").trim().split(",");
			try {
				double x = Double.parseDouble(px[0].trim()), y = px.length == 2 ? Double.parseDouble(px[1].trim()) : x;
				if (px.length <= 2 && Math.abs(x) <= 10 && Math.abs(y) <= 10) {
					if (x != 1) l.set("parallax_x", GodotTextWriter.real(x));
					if (y != 1) l.set("parallax_y", GodotTextWriter.real(y));
				}
			} catch (NumberFormatException e) { }
			int[] cells = cellsOf(k, c, rw);
			l.set("cols", Integer.toString(c));
			l.set("rows", Integer.toString(rw));
			TileSetOut tso = tileSets.get(ts);
			byte[] map = tso == null ? null : tileMapData(cells, c, tso);
			if (map != null) {
				l.set("atlas_columns", Integer.toString(tso.columns));
				GodotTextWriter.Node t = doc.child("Tiles", "TileMapLayer", "Sprites/" + nodeName);
				t.set("tile_map_data", GodotTextWriter.packedBytes(map));
				t.set("tile_set", GodotTextWriter.extResource(doc.ext("TileSet", tso.path, tso.uid)));
			} else {
				List<Integer> list = new ArrayList<>(cells.length);
				for (int v : cells) list.add(v);
				l.set("cells", GodotTextWriter.packedInts(list));
			}
			if (k.child("userProps") != null || k.child("properties") != null)
				r.issues.add(new Issue("kept", where, 0, "A tileLayer2D's own properties are kept for HyperZebra and not in Godot yet"));
		}

		/**
		 * Cells (c a row) as a TileMapLayer's tile_map_data (Godot 4.3: a 16-bit format 0, then 12 bytes a used cell, little
		 * endian: x, y, source, atlas x, atlas y, alternative with the transform flags: Tiled's flips are Godot's FLIP_H,
		 * FLIP_V and TRANSPOSE); null when a cell is not one of the TileSet's tiles
		 */
		static byte[] tileMapData(int[] cells, int c, TileSetOut ts) {
			java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
			out.write(0); out.write(0);
			for (int i = 0; i < cells.length; i++) {
				int v = cells[i];
				if (v == 0) continue;
				if ((v & 0x10000000) != 0) return null;
				int n = v & 0x0FFFFFFF;
				if (n == 0 || n > ts.columns * ts.rows) return null;
				int x = i % c, y = i / c;
				if (x > 0x7FFF || y > 0x7FFF) return null;
				int alt = ((v & 0x80000000) != 0 ? 1 << 12 : 0) | ((v & 0x40000000) != 0 ? 1 << 13 : 0) | ((v & 0x20000000) != 0 ? 1 << 14 : 0);
				for (int w : new int[] {x, y, 0, (n - 1) % ts.columns, (n - 1) / ts.columns, alt}) { out.write(w & 0xff); out.write((w >> 8) & 0xff); }
			}
			return out.toByteArray();
		}

		/**
		 * A sprite's or a shape's blendingMode (HZSprite and HZShape blending_mode): add and multiply drawn so (HZDraw
		 * blend_material), the others drawn as copy (noted)
		 */
		void blendingMode(GodotTextWriter.Node n, String mode, String where) {
			String m = mode.trim().toLowerCase(java.util.Locale.ROOT);
			if (m.isEmpty() || m.equals("copy") || !java.util.Set.of("add", "multiply", "screen", "darken", "lighten", "difference").contains(m)) return;
			n.set("blending_mode", GodotTextWriter.str(m));
			if (!m.equals("add") && !m.equals("multiply")) r.issues.add(new Issue("approximated", where, 0, "blending mode " + m + " is drawn as copy"));
		}

		/** A sprite element's attributes as HZSprite's properties (OSprite.readXML) */
		void spriteProperties(GodotTextWriter.Node s, StackText.Node k, String where) {
			double[] loc = numbers(attr(k, "loc", "0,0"), 2);
			if (loc != null) {
				if (loc[0] != 0) s.set("x", GodotTextWriter.real(loc[0]));
				if (loc[1] != 0) s.set("y", GodotTextWriter.real(loc[1]));
				s.set("position", GodotTextWriter.vector2(loc[0], loc[1]));
			}
			double w = number(k, "width", -1), h = number(k, "height", -1);
			if (w >= 0) s.set("w", GodotTextWriter.real(w));
			if (h >= 0) s.set("h", GodotTextWriter.real(h));
			double rot = number(k, "rotation", 0);
			if (rot != 0) s.set("turn", GodotTextWriter.real(rot));
			String sc = attr(k, "scale", "1");
			double[] sc2 = numbers(sc, 2);
			double sx = 1, sy = 1;
			if (sc2 != null) { sx = sc2[0]; sy = sc2[1]; }
			else try { sx = sy = Double.parseDouble(sc.trim()); } catch (NumberFormatException e) { sx = sy = 1; }
			if (sx != 1) s.set("scale_x", GodotTextWriter.real(sx));
			if (sy != 1) s.set("scale_y", GodotTextWriter.real(sy));
			if ("true".equals(attr(k, "flipH", ""))) s.set("flip_h", "true");
			if ("true".equals(attr(k, "flipV", ""))) s.set("flip_v", "true");
			double op = Math.max(0, Math.min(100, number(k, "opacity", 100)));
			if (op != 100) s.set("opacity", GodotTextWriter.real(op));
			blendingMode(s, attr(k, "blendingMode", "copy"), where);
			if ("false".equals(attr(k, "visible", ""))) s.set("visible", "false");
			double depth = number(k, "depth", 0);
			if (depth != 0) s.set("depth", GodotTextWriter.real(depth));
			String icon = attr(k, "icon", "");
			if (!icon.isEmpty()) s.set("icon", GodotTextWriter.str(icon));
			String anim = attr(k, "animation", "");
			if (!anim.isEmpty()) s.set("animation", GodotTextWriter.str(anim));
			int frame = (int) Math.max(0, number(k, "frame", 0));
			if (frame > 0) s.set("frame", Integer.toString(frame));
			double ar = Math.max(0, number(k, "animationRate", 0));
			if (ar > 0) s.set("animation_rate", GodotTextWriter.real(ar));
			if ("false".equals(attr(k, "looping", ""))) s.set("looping", "false");
			String fill = attr(k, "fill", "");
			int[] rgba = fill.isEmpty() ? null : spriteColour(fill);
			if (rgba != null) s.set("fill", GodotTextWriter.color(rgba[0], rgba[1], rgba[2], rgba[3]));
			double[] region = numbers(attr(k, "region", ""), 4); // (the part of the picture drawn, its tint: GODOT-NODES-SPEC-ja.md §9.6)
			if (region != null && region[2] > region[0] && region[3] > region[1]) s.set("region", packedFloats(region));
			String tint = attr(k, "tint", "");
			int[] tc = tint.isEmpty() ? null : spriteColour(tint);
			if (tc != null) s.set("tint", GodotTextWriter.color(tc[0], tc[1], tc[2], tc[3]));
			String key = attr(k, "keyColor", ""); // (the colours taken out of its picture: GODOT-NODES-SPEC-ja.md §11)
			if (!key.isBlank()) {
				List<String> ks = new ArrayList<>();
				for (String one : key.split(";")) { int[] kc = spriteColour(one.trim()); if (kc != null) ks.add(kc[0] + "," + kc[1] + "," + kc[2]); }
				if (!ks.isEmpty()) s.set("key_colors", GodotTextWriter.packedStrings(ks));
				int kt = (int) Math.max(0, Math.min(255, number(k, "keyTolerance", 0))), kf = (int) Math.max(0, Math.min(255, number(k, "keyFeather", 0)));
				if (kt != 0) s.set("key_tolerance", Integer.toString(kt));
				if (kf != 0) s.set("key_feather", Integer.toString(kf));
			}
			double[] v = numbers(attr(k, "velocity", ""), 2);
			if (v != null) {
				if (v[0] != 0) s.set("vx", GodotTextWriter.real(v[0]));
				if (v[1] != 0) s.set("vy", GodotTextWriter.real(v[1]));
			}
			String g = attr(k, "group", "");
			if (!g.isBlank()) {
				List<String> gs = new ArrayList<>();
				for (String one : g.split(",")) { String t = one.trim().toLowerCase(Locale.ROOT); if (!t.isEmpty() && !gs.contains(t)) gs.add(t); }
				s.set("groups", GodotTextWriter.packedStrings(gs));
			}
			double[] hb = numbers(attr(k, "hitBox", ""), 4);
			if (hb != null) s.set("hit_box", packedFloats(hb));
			if ("pixels".equals(attr(k, "hitTest", ""))) s.set("hit_pixels", "true");
			if ("circle".equals(attr(k, "hitShape", ""))) s.set("hit_circle", "true");
			if ("false".equals(attr(k, "pickable", ""))) s.set("pickable", "false");
			if ("true".equals(attr(k, "smooth", ""))) s.set("smooth", "true");
			if ("delete".equals(attr(k, "offscreen", ""))) s.set("offscreen_delete", "true");
			if ("solid".equals(attr(k, "tileCollide", ""))) s.set("tile_collide", "true");
			// (walking by itself: PATHFINDING-2D-SPEC-ja.md §3.2)
			double ws = number(k, "walkSpeed", 100);
			if (ws > 0 && ws != 100) s.set("walk_speed", GodotTextWriter.real(ws));
			String ww = attr(k, "walkWays", "").trim();
			if (ww.equals("8") || ww.equals("4")) s.set("walk_ways", ww);
			if ("true".equals(attr(k, "obstacle", ""))) s.set("obstacle", "true");
			String wa = attr(k, "walkAnimation", ""), ia = attr(k, "idleAnimation", "");
			if (!wa.isEmpty()) s.set("walk_animation", GodotTextWriter.str(wa));
			if (!ia.isEmpty()) s.set("idle_animation", GodotTextWriter.str(ia));
			double om = Math.max(0, number(k, "offscreenMargin", 64));
			if (om != 64) s.set("offscreen_margin", GodotTextWriter.real(om));
			int t = (int) Math.max(0, number(k, "template", 0));
			if (t != 0) s.set("template_id", Integer.toString(t));
			states(s, k.child("userProps"));
			if (ownProps(k))
				r.issues.add(new Issue("kept", where, 0, "A sprite's own properties are kept for HyperZebra and not in Godot yet"));
		}

		/** Whether a sprite or a node has custom properties of its own (not only a state: those go over, states) */
		static boolean ownProps(StackText.Node k) {
			if (k.child("properties") != null) return true;
			StackText.Node u = k.child("userProps");
			if (u == null) return false;
			for (StackText.Node e : u.elements()) if (e.tag.equals("p")) return true;
			return false;
		}

		/** A sprite's fill as written (r,g,b[,a], #RGB, #RRGGBB, #AARRGGBB, a name): r, g, b, a; null when not one */
		static int[] spriteColour(String text) {
			String t = text.trim();
			String[] it = t.split(",");
			try {
				if (it.length == 3 || it.length == 4) {
					int[] c = new int[4];
					for (int i = 0; i < 3; i++) c[i] = (int) Math.max(0, Math.min(255, Math.round(Double.parseDouble(it[i].trim()))));
					c[3] = it.length == 4 ? (int) Math.max(0, Math.min(255, Math.round(Double.parseDouble(it[3].trim())))) : 255;
					return c;
				}
				if (t.startsWith("#")) {
					String h = t.substring(1);
					if (h.length() == 3) h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
					if (h.length() == 6) h = "FF" + h;
					if (h.length() != 8) return null;
					long v = Long.parseLong(h, 16);
					return new int[] {(int) (v >> 16) & 255, (int) (v >> 8) & 255, (int) v & 255, (int) (v >> 24) & 255};
				}
			} catch (NumberFormatException e) { return null; }
			return null;
		}

		static double[] numbers(String text, int n) {
			if (text == null || text.isBlank()) return null;
			String[] it = text.split(",");
			if (it.length != n) return null;
			double[] out = new double[n];
			try { for (int i = 0; i < n; i++) out[i] = Double.parseDouble(it[i].trim()); } catch (NumberFormatException e) { return null; }
			return out;
		}

		static String packedFloats(double[] v) {
			StringBuilder b = new StringBuilder("PackedFloat64Array(");
			for (int i = 0; i < v.length; i++) b.append(i > 0 ? ", " : "").append(GodotTextWriter.num(v[i]));
			return b.append(')').toString();
		}

		/** The GDScript of a script kept in an element (a sprite's): written beside its .hts as the text-form ones are */
		String scriptFrom(String source, String scriptPath, String where, String baseClass) {
			String hts = STACK + scriptPath;
			String gd = STACK + scriptPath.substring(0, scriptPath.length() - 4) + ".hz.gd";
			r.put(hts, source + "\n");
			GodotScriptCompiler.Output out = GodotScriptCompiler.compile(source, baseClass, scriptPath, caught, oxt);
			r.put(gd, out.gdscript);
			r.put(gd + ".uid", GodotTextWriter.uid(stackKey + gd) + "\n");
			r.scripts++;
			r.lines += out.lines;
			r.compiled += out.compiled;
			for (GodotScriptCompiler.Problem p : out.problems) r.issues.add(new Issue(p.kind, where + " (" + scriptPath + ")", p.line, p.what));
			return "res://" + gd;
		}

		/**
		 * The template2Ds (SPRITE-GAMELOOP-SPEC-ja.md §4.3): each one's sprite as a scene (templates/<id>.tscn, a root HZSprite)
		 * and its script (behaviors/behavior-<id>.hz.gd, extending HZTemplate), into the stack's data; the plain behaviors
		 * (OBehavior) their scripts the same way, as behavior_ids/names/scripts
		 */
		void templates(GodotTextWriter.Doc data) {
			StackText.Node st = root.child("stack");
			StackText.Node bs = st == null ? null : st.child("behaviors");
			if (bs == null) return;
			// (the last id given, when the last ones are gone: create template2D counts on from it, OBehavior.create)
			int last = (int) number(bs, "next", 0);
			List<Integer> ids = new ArrayList<>(), plainIds = new ArrayList<>();
			List<String> names = new ArrayList<>(), scenes = new ArrayList<>(), scripts = new ArrayList<>();
			List<String> plainNames = new ArrayList<>(), plainScripts = new ArrayList<>();
			for (StackText.Node b : bs.elements()) {
				if (!b.tag.equals("behavior")) continue;
				String proto = leaf(b, "prototype2d");
				int id = (int) number(b, "id", 0);
				String nm = attr(b, "name", "");
				if ((proto == null || proto.isBlank()) && leaf(b, "prototype3d") == null) {
					// a plain behavior (OBehavior): its script (behaviors/behavior-<id>.hz.gd, extending HZTemplate) runs for each
					// button, field, shape and panel that has it (their behavior_id), after the object's own (HZGame.behavior_of)
					String scriptPath = script("behaviors/behavior-" + id + ".hts", "behavior " + nm, "HZTemplate", "hz_template.gd", b);
					plainIds.add(id);
					plainNames.add(nm);
					plainScripts.add(scriptPath.startsWith(RT) ? "" : scriptPath);
					continue;
				}
				if (proto == null || proto.isBlank()) {
					// (a template3D a script makes is made in Godot too; one saved in the stack is not brought over yet)
					r.issues.add(new Issue("kept", "stack", 0, "The template3D \"" + nm + "\" saved in the stack is kept for HyperZebra and not made in Godot yet"));
					continue;
				}
				StackText.Node sp = null;
				try {
					for (StackText.Node k : StackText.parse(proto)) if (k.tag.equals("sprite")) { sp = k; break; }
				} catch (RuntimeException | XmlException e) { sp = null; }
				if (sp == null) { r.issues.add(new Issue("approximated", "stack", 0, "The template2D \"" + nm + "\" cannot be read")); continue; }
				String scriptPath = script("behaviors/behavior-" + id + ".hts", "template2D " + nm, "HZTemplate", "hz_template.gd");
				// (a script the text form left in stack.xml: from there)
				String inline = leaf(b, "script", "");
				if (scriptPath.startsWith(RT) && !inline.isBlank())
					scriptPath = scriptFrom(inline, "behaviors/behavior-" + id + ".hts", "template2D " + nm, "HZTemplate");
				String scene = STACK + "templates/" + id + ".tscn";
				GodotTextWriter.Doc doc = GodotTextWriter.Doc.scene(uid("templates/" + id + ".tscn"));
				GodotTextWriter.Node n = doc.root(nodeName(nm, "Template " + id), "Node2D");
				String sid = doc.ext("Script", RT + "hz_sprite.gd", GodotRuntime.uid("runtime/hz_sprite.gd"));
				n.set("script", GodotTextWriter.extResource(sid));
				spriteProperties(n, sp, "template2D " + nm);
				n.set("template_id", Integer.toString(id));
				r.put(scene, doc.text());
				ids.add(id);
				names.add(nm);
				scenes.add("res://" + scene);
				scripts.add(scriptPath.startsWith(RT) ? "" : scriptPath);
			}
			for (List<Integer> l : List.of(ids, plainIds)) if (!l.isEmpty() && Collections.max(l) >= last) last = 0;
			if (last > 0) data.resource.put("last_behavior_id", Integer.toString(last));
			if (!plainIds.isEmpty()) {
				data.resource.put("behavior_ids", GodotTextWriter.packedInts(plainIds));
				data.resource.put("behavior_names", GodotTextWriter.packedStrings(plainNames));
				data.resource.put("behavior_scripts", GodotTextWriter.packedStrings(plainScripts));
			}
			if (ids.isEmpty()) return;
			data.resource.put("template_ids", GodotTextWriter.packedInts(ids));
			data.resource.put("template_names", GodotTextWriter.packedStrings(names));
			data.resource.put("template_scenes", GodotTextWriter.packedStrings(scenes));
			data.resource.put("template_scripts", GodotTextWriter.packedStrings(scripts));
		}


		/** The picture and the paint layers of a card or background */
		void pictures(GodotTextWriter.Doc doc, StackText.Node layer, String dir) {
			String bitmap = leaf(layer, "bitmap", "").trim();
			boolean show = bool(layer, "showPict", true);
			if (!bitmap.isEmpty() && others.containsKey(bitmap)) {
				GodotTextWriter.Node p = picture(doc, "Picture", bitmap);
				if (!show) p.set("visible", "false");
			}
			int k = 0;
			for (StackText.Node l : layer.elements()) {
				if (!l.tag.equals("paintLayer")) continue;
				k++;
				String file = attr(l, "file", "");
				if (file.isEmpty() || !others.containsKey(file)) continue;
				GodotTextWriter.Node p = picture(doc, nodeName("Layer " + attr(l, "name", Integer.toString(k)), "Layer " + k), file);
				boolean visible = Boolean.parseBoolean(attr(l, "visible", "true"));
				if (!visible || !show) p.set("visible", "false");
				double opacity = number(l, "opacity", 100) / 100.0;
				if (opacity < 1) p.set("modulate", "Color(1, 1, 1, " + GodotTextWriter.num(opacity) + ")");
				String blend = attr(l, "blend", "Normal");
				if (!blend.equalsIgnoreCase("Normal") && !blend.equalsIgnoreCase("Copy"))
					r.issues.add(new Issue("approximated", dir, 0, "Paint layer \"" + attr(l, "name", "") + "\" is drawn with its colours as they are (blend " + blend + " comes later)"));
			}
		}

		GodotTextWriter.Node picture(GodotTextWriter.Doc doc, String name, String file) {
			String made = texture(file);
			String tex = doc.ext("Texture2D", made != null ? made : "res://" + FILES + file, null);
			GodotTextWriter.Node p = doc.child(name, "TextureRect", ".");
			p.set("offset_right", GodotTextWriter.real(width)).set("offset_bottom", GodotTextWriter.real(height));
			p.set("mouse_filter", "2");
			p.set("texture", GodotTextWriter.extResource(tex));
			p.set("expand_mode", "1");
			return p;
		}

		/** The content elements of a layer for one layer name (card or background), by field or button id */
		Map<Integer, StackText.Node> contents(StackText.Node layer, String which) {
			LinkedHashMap<Integer, StackText.Node> out = new LinkedHashMap<>();
			boolean isBg = layer.tag.equals("background");
			for (StackText.Node c : layer.elements()) {
				if (!c.tag.equals("content")) continue;
				String l = leaf(c, "layer", isBg ? "background" : "card").trim();
				if (!l.equals(which)) continue;
				out.put(integer(c, "id", 0), c);
			}
			return out;
		}

		/** The parts and shapes of a card or background, back to front, as nodes */
		void parts(GodotTextWriter.Doc doc, StackText.Node layer, String dir, String where, Map<Integer, StackText.Node> contents,
				Map<Integer, String> fieldNodes, Map<Integer, String> buttonNodes, boolean bg) {
			List<StackText.Node> partList = new ArrayList<>(), shapes = new ArrayList<>(), panels = new ArrayList<>();
			for (StackText.Node k : layer.elements()) {
				if (k.tag.equals("part")) partList.add(k);
				else if (k.tag.equals("shape")) shapes.add(k);
				else if (k.tag.equals("panel")) panels.add(k);
				else if (k.tag.equals("tilelayer"))
					r.issues.add(new Issue("kept", where, 0, "<" + k.tag + "> is kept for HyperZebra and not shown in Godot yet"));
			}
			// shapes go between the parts by their layer (OCardBase.stacking)
			int n = partList.size();
			List<List<StackText.Node>> at = new ArrayList<>();
			for (int i = 0; i <= n; i++) at.add(new ArrayList<>());
			for (StackText.Node s : shapes) {
				int l = (int) number(s, "layer", n);
				at.get(Math.max(0, Math.min(n, l))).add(s);
			}
			Names names = new Names();
			names.used.add("picture");
			names.used.add("background");
			names.used.add("sprites");
			names.used.add("spriteview");
			names.used.add("world3d");
			names.used.add("view3d");
			for (int slot = 0; slot <= n; slot++) {
				for (StackText.Node s : at.get(slot)) shape(doc, s, dir, where, names);
				if (slot < n) part(doc, partList.get(slot), dir, where, contents, fieldNodes, buttonNodes, names, bg);
			}
			// the panels after them (GODOT-INTEROP-SPEC-ja.md §5.3): HZPanel nodes beside their parts, which name them by panel_id
			for (StackText.Node k : panels) panel(doc, k, dir, where, names);
		}

		/**
		 * A panel (OPanel) as an HZPanel node: its id, name, own visibility, contents, values and effects; its place and size
		 * are its parts' (the runtime works them out). The element itself stays in the card's or background's metadata/hz
		 * (the text form keeps it there), so it comes back from that; GodotReturn takes its name and visibility from the node.
		 */
		void panel(GodotTextWriter.Doc doc, StackText.Node k, String dir, String where, Names names) {
			String sid = attr(k, "id", "0").trim();
			int pid;
			try { pid = Integer.parseInt(sid); } catch (NumberFormatException e) { r.issues.add(new Issue("kept", where, 0, "a panel with id \"" + sid + "\" is kept for HyperZebra")); return; }
			String hzName = attr(k, "name", "");
			String nn = names.take(nodeName(hzName, "panel" + pid), "panel" + pid);
			String scriptPath = script(dir + "panel-" + pid + ".hts", where + " panel " + pid, "HZPanel", "hz_panel.gd", k);
			GodotTextWriter.Node n = doc.child(nn, "Node", ".");
			n.set("script", GodotTextWriter.extResource(doc.ext("Script", scriptPath, scriptUid(scriptPath))));
			attach(doc, n, where + " panel " + pid, scriptPath, where + " panel " + pid);
			n.set("hz_id", Integer.toString(pid));
			if (!hzName.isEmpty()) n.set("hz_name", GodotTextWriter.str(hzName));
			boolean visible = !"false".equals(attr(k, "visible", "true").trim());
			if (!visible) n.set("visible", "false");
			String contents = leaf(k, "text", "");
			if (!contents.isEmpty()) n.set("contents", GodotTextWriter.str(contents));
			LinkedHashMap<String, String> values = new LinkedHashMap<>();
			for (StackText.Node v : k.elements()) {
				if (!v.tag.equals("value") || v.hasElements()) continue;
				String key = attr(v, "key", null), value = controlChars(StackText.unescape(v.leaf()));
				if (key != null && !value.isEmpty()) values.put(key, value);
			}
			if (!values.isEmpty()) n.set("values", GodotTextWriter.dict(values));
			effects(n, k, "effects", "effects", "effect_strength", where + " panel " + pid);
			int behavior = (int) number(k, "behavior", 0);
			if (behavior != 0) n.set("behavior_id", Integer.toString(behavior));
			n.set("metadata/hz_panel", Integer.toString(pid));
			n.set("metadata/hz_base", base(new String[] {"name", GodotTextWriter.str(hzName)}, new String[] {"visible", GodotTextWriter.bool(visible)}));
		}

		/**
		 * Display effects (VisualEffects: {@code <effects strength="…">text</effects>}) as the runtime's exports; SVG filters
		 * and pixel filters are kept as text and not drawn in Godot
		 */
		void effects(GodotTextWriter.Node n, StackText.Node holder, String tag, String textProp, String strengthProp, String where) {
			StackText.Node e = holder == null ? null : holder.child(tag);
			if (e == null || e.hasElements()) return;
			String text = StackText.unescape(e.leaf()).trim();
			double strength = 100;
			try { strength = Double.parseDouble(attr(e, "strength", "100").trim()); } catch (NumberFormatException bad) { /* 100 */ }
			if (!(strength >= 0 && strength <= 100)) strength = 100;
			if (!text.isEmpty()) n.set(textProp, GodotTextWriter.str(text));
			if (strength != 100) n.set(strengthProp, GodotTextWriter.real(strength));
			String lower = text.toLowerCase(Locale.ROOT);
			if (text.startsWith("<") || lower.startsWith("pixel "))
				r.issues.add(new Issue("approximated", where, 0, (text.startsWith("<") ? "an SVG filter" : "a pixel filter") + " is kept but not drawn in Godot"));
		}

		/**
		 * The styles of a field's characters and the readings over them (HZField's runs and rubies): a stylerun goes on to the
		 * next, and says only what is not the field's own; the places are Godot's, a letter outside the BMP one of them
		 */
		void textLook(GodotTextWriter.Node n, StackText.Node content, String t) {
			TreeMap<Integer, StackText.Node> at = new TreeMap<>();
			List<String> rubies = new ArrayList<>();
			for (StackText.Node k : content.elements()) {
				if (k.tag.equals("stylerun")) at.put(Math.max(0, integer(k, "offset", 0)), styles.get(integer(k, "id", -1)));
				if (!k.tag.equals("ruby")) continue;
				try {
					int start = Integer.parseInt(attr(k, "start", "-1")), end = start + Integer.parseInt(attr(k, "length", "0"));
					if (start < 0 || end <= start || end > t.length()) continue;
					rubies.add("[" + t.codePointCount(0, start) + ", " + t.codePointCount(start, end) + ", " + GodotTextWriter.str(StackText.unescape(k.leaf())) + "]");
				} catch (NumberFormatException e) { /* (not a reading) */ }
			}
			List<String> runs = new ArrayList<>();
			for (Map.Entry<Integer, StackText.Node> e : at.entrySet()) {
				Integer next = at.higherKey(e.getKey());
				int from = e.getKey(), to = next == null ? t.length() : Math.min(next, t.length());
				StackText.Node st = e.getValue();
				if (st == null || to <= from) continue;
				StringBuilder b = new StringBuilder("{\"from\": " + t.codePointCount(0, from) + ", \"to\": " + t.codePointCount(0, to));
				int plain = b.length();
				String style = styles(st), font = fonts.getOrDefault(integer(st, "font", -1), ""), color = leaf(st, "color", "").trim();
				int size = integer(st, "size", -1);
				if (!style.isEmpty()) b.append(", \"style\": ").append(GodotTextWriter.str(style));
				if (!font.isEmpty()) b.append(", \"font\": ").append(GodotTextWriter.str(font));
				if (size >= 0) b.append(", \"size\": ").append(size == 0 ? 12 : size); // (0: QuickDraw's system size)
				if (!color.isEmpty()) b.append(", \"color\": ").append(GodotTextWriter.str(color));
				if (b.length() > plain) runs.add(b.append("}").toString());
			}
			if (!runs.isEmpty()) n.set("runs", "[" + String.join(", ", runs) + "]");
			if (!rubies.isEmpty()) n.set("rubies", "[" + String.join(", ", rubies) + "]");
		}

		String font(StackText.Node p) {
			// (0 is a font too: the stack's font list names it, Chicago in HyperCard's stacks)
			int id = integer(p, "textFontID", -1);
			return id < 0 ? "" : fonts.getOrDefault(id, "");
		}

		String styles(StackText.Node p) {
			List<String> s = new ArrayList<>();
			for (StackText.Node k : p.elements()) if (k.tag.equals("textStyle")) { String v = StackText.unescape(k.leaf()).trim(); if (!v.isEmpty()) s.add(v); }
			return String.join(",", s);
		}

		void part(GodotTextWriter.Doc doc, StackText.Node p, String dir, String where, Map<Integer, StackText.Node> contents,
				Map<Integer, String> fieldNodes, Map<Integer, String> buttonNodes, Names names, boolean bg) {
			String type = leaf(p, "type", "").trim();
			int id = integer(p, "id", 0);
			boolean button = type.equals("button");
			if (!button && !type.equals("field")) { r.issues.add(new Issue("kept", where, 0, "a part of type " + type + " is kept for HyperZebra")); return; }
			String hzName = leaf(p, "name", "");
			String nn = names.take(nodeName(hzName, type + id), type + id);
			String file = dir + type + "-" + id + ".xml";
			String scriptPath = script(dir + type + "-" + id + ".hts", where + " " + type + " " + id, button ? "HZButton" : "HZField", button ? "hz_button.gd" : "hz_field.gd", p);
			GodotTextWriter.Node n = doc.child(nn, "Control", ".");
			StackText.Node rect = p.child("rect");
			int left = signed(integer(rect, "left", 0)), top = signed(integer(rect, "top", 0)), right = signed(integer(rect, "right", 0)), bottom = signed(integer(rect, "bottom", 0));
			if (left != 0) n.set("offset_left", GodotTextWriter.real(left));
			if (top != 0) n.set("offset_top", GodotTextWriter.real(top));
			if (right != 0) n.set("offset_right", GodotTextWriter.real(right));
			if (bottom != 0) n.set("offset_bottom", GodotTextWriter.real(bottom));
			boolean visible = bool(p, "visible", true);
			if (!visible) n.set("visible", "false");
			String sid = doc.ext("Script", scriptPath, scriptUid(scriptPath));
			n.set("script", GodotTextWriter.extResource(sid));
			attach(doc, n, where + " " + type + " " + id, scriptPath, where + " " + type + " " + id);
			n.set("hz_id", Integer.toString(id));
			if (bool(p, "obstacle", false)) n.set("obstacle", "true");
			int panelId = integer(p, "panel", 0);
			if (panelId != 0) n.set("panel_id", Integer.toString(panelId));
			int behavior = integer(p, "behavior", 0);
			if (behavior != 0) n.set("behavior_id", Integer.toString(behavior));
			effects(n, p, "effects", "effects", "effect_strength", where + " " + type + " " + id);
			userProps(n, p);
			if (!hzName.isEmpty()) n.set("hz_name", GodotTextWriter.str(hzName));
			String style = leaf(p, "style", "").trim();
			if (!style.isEmpty()) n.set("hz_style", GodotTextWriter.str(style));
			String font = font(p);
			if (!font.isEmpty()) n.set("text_font", GodotTextWriter.str(font));
			int size = integer(p, "textSize", 12);
			if (size != 12) n.set("text_size", Integer.toString(size));
			String st = styles(p);
			if (!st.isEmpty() && !st.equals("plain")) n.set("text_style", GodotTextWriter.str(st));
			String align = leaf(p, "textAlign", button ? "center" : "left").trim();
			if (!align.equals(button ? "center" : "left")) n.set("text_align", GodotTextWriter.str(align));
			int[] fc = color(p, "color"), bc = color(p, "bgColor");
			if (fc != null && (fc[0] | fc[1] | fc[2]) != 0) n.set("fore_color", GodotTextWriter.color(fc[0], fc[1], fc[2], 255));
			if (bc != null && !(bc[0] == 255 && bc[1] == 255 && bc[2] == 255)) n.set("back_color", GodotTextWriter.color(bc[0], bc[1], bc[2], 255));
			List<String[]> base = new ArrayList<>();
			base.add(new String[] {"rect", "[" + left + ", " + top + ", " + right + ", " + bottom + "]"});
			base.add(new String[] {"visible", GodotTextWriter.bool(visible)});
			base.add(new String[] {"name", GodotTextWriter.str(hzName)});
			if (button) {
				buttonNodes.put(id, nn);
				boolean hilite = bool(p, "highlight", false);
				StackText.Node c = contents.get(id);
				if (c != null && c.child("highlight") != null) hilite = bool(c, "highlight", hilite);
				if (hilite) n.set("hilite", "true");
				if (bool(p, "autoHighlight", false)) n.set("auto_hilite", "true");
				if (!bool(p, "showName", true)) n.set("show_name", "false");
				if (!bool(p, "enabled", true)) n.set("enabled", "false");
				int family = integer(p, "family", 0);
				if (family != 0) n.set("family", Integer.toString(family));
				if (bg && !bool(p, "sharedHighlight", true)) n.set("shared_hilite", "false");
				// (a blend: see-through by its blendingLevel, as HyperZebra draws it, CardRenderer.part; a blend over the card is
				// faded the same and drawn as a blend)
				String mode = leaf(p, "blendingMode", "copy").trim().toLowerCase(java.util.Locale.ROOT);
				boolean drawnMode = java.util.Set.of("add", "multiply", "screen", "darken", "lighten", "difference").contains(mode);
				if (mode.equals("blend") || drawnMode) {
					n.set("blend_mode", GodotTextWriter.str(mode));
					int level = Math.max(0, Math.min(100, integer(p, "blendingLevel", 100)));
					if (level < 100) n.set("blend_level", Integer.toString(level));
					if (drawnMode) r.issues.add(new Issue("approximated", where + " button " + id, 0, "blending mode " + mode + " is drawn as blend"));
				}
				// (OpenXTalk's label: the text shown in place of the name)
				String label = leaf(p, "label", "");
				if (!label.isEmpty()) n.set("label", GodotTextWriter.str(label));
				// (a wait after each press: Cooldowns, 3D-RPG-SAMPLE-SPEC-ja.md §4.5)
				try {
					double cool = Double.parseDouble(leaf(p, "cooldown", "0").trim());
					if (cool > 0) n.set("cooldown", GodotTextWriter.real(cool));
				} catch (NumberFormatException e) { /* (none) */ }
				int icon = integer(p, "icon", 0);
				if (icon != 0) {
					n.set("icon_id", Integer.toString(icon));
					String f = iconFile(icon), tex = f == null ? null : texture(f);
					if (tex != null) n.set("icon", GodotTextWriter.extResource(doc.ext("Texture2D", tex, null)));
					else r.issues.add(new Issue("approximated", where + " button " + id, 0, "icon " + icon + " is not in the stack as a picture"));
				}
				base.add(new String[] {"hilite", GodotTextWriter.bool(hilite)});
			} else {
				fieldNodes.put(id, nn);
				if (bool(p, "lockText", false)) n.set("lock_text", "true");
				if (bool(p, "dontWrap", false)) n.set("dont_wrap", "true");
				if (bool(p, "showLines", false)) n.set("show_lines", "true");
				if (bool(p, "wideMargins", false)) n.set("wide_margins", "true");
				if (bool(p, "fixedLineHeight", false)) n.set("fixed_line_height", "true");
				if (bool(p, "autoTab", false)) n.set("auto_tab", "true");
				// (list fields: the runtime reads these as the field's metadata)
				if (bool(p, "autoSelect", false)) n.set("metadata/hz_autoselect", "true");
				if (bool(p, "multipleLines", false)) n.set("metadata/hz_multiplelines", "true");
				boolean shared = bool(p, "sharedText", false);
				if (bg && shared) n.set("shared_text", "true");
				int th = integer(p, "textHeight", 0);
				if (th != 0) n.set("text_height", Integer.toString(th));
				// (the typewriter: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4)
				String speed = leaf(p, "revealSpeed", "").trim();
				try { if (!speed.isEmpty()) n.set("reveal_speed", GodotTextWriter.real(Double.parseDouble(speed))); } catch (NumberFormatException e) { /* (30) */ }
				String pause = leaf(p, "revealPause");
				if (pause != null) n.set("reveal_pause", GodotTextWriter.str(pause));
				String sound = leaf(p, "revealSound", "").trim();
				if (!sound.isEmpty()) n.set("reveal_sound", GodotTextWriter.str(sound));
				// (the outline round the letters: Godot's font outline, HZField._outline)
				try {
					double ow = Double.parseDouble(leaf(p, "textOutlineWidth", "0").trim());
					if (ow > 0) n.set("text_outline_width", GodotTextWriter.real(ow));
				} catch (NumberFormatException e) { /* (none) */ }
				java.awt.Color oc = OShape.color(leaf(p, "textOutlineColor", "").trim());
				if (oc != null && !oc.equals(java.awt.Color.BLACK)) n.set("text_outline_color", GodotTextWriter.color(oc.getRed(), oc.getGreen(), oc.getBlue(), oc.getAlpha()));
				if (bool(p, "tableStyle", false) || bool(p, "outlineStyle", false))
					r.issues.add(new Issue("approximated", where + " field " + id, 0, "a table or outline field is shown as plain text"));
				// the field's text on this card or background (a background field's own text only when shared)
				StackText.Node c = contents.get(id);
				if (c != null && (!bg || shared)) {
					String tf = dir + "field-" + id + ".txt";
					String t = text.containsKey(tf) ? plainOf(tf) : leaf(c, "text", "");
					if (!t.isEmpty()) n.set("text", GodotTextWriter.str(t));
					if (text.containsKey(tf)) n.set("metadata/hz_text", GodotTextWriter.str(tf));
					base.add(new String[] {"text", GodotTextWriter.str(digest(t))});
					textLook(n, c, t);
					if ((c.child("stylerun") != null || c.child("ruby") != null) && !bool(p, "lockText", false))
						r.issues.add(new Issue("approximated", where + " field " + id, 0, "a field typed into shows its text in one style, without readings"));
				}
			}
			String own = textOf(file);
			if (own != null) {
				n.set("metadata/hz", GodotTextWriter.str(own));
				n.set("metadata/hz_file", GodotTextWriter.str(file));
			}
			n.set("metadata/hz_base", base(base.toArray(new String[0][])));
			r.parts++;
		}

		/** The file of an icon resource: a colour icon of that ID first, then the ICON, as HyperZebra shows it (Rsrc.getDisplayImage) */
		String iconFile(int id) {
			for (String want : new String[] {"cicn", "ICON", "icon"}) {
				for (StackText.Node m : media) {
					if (integer(m, "id", Integer.MIN_VALUE) != id || !mediaType(m).equals(want)) continue;
					String f = leaf(m, "file", "").trim();
					if (!f.isEmpty() && others.containsKey(f)) return f;
				}
			}
			return null;
		}

		/** stack file → the res:// path Godot reads it from as a Texture2D ("": none), made once (texture) */
		final HashMap<String, String> textures = new HashMap<>();

		/**
		 * A stack file as Godot's Texture2D: res://stack/files/… when Godot imports the file as it is (PNG, JPEG…), else a PNG
		 * made of it in stack/media/ as HyperZebra draws it (decodePicture); null when it is no picture HyperZebra reads.
		 */
		String texture(String file) {
			String done = textures.get(file);
			if (done != null) return done.isEmpty() ? null : done;
			byte[] b = others.get(file);
			String res = null;
			if (b != null && GODOT_PICTURE.matcher(file).matches()) res = "res://" + FILES + file;
			else if (b != null) {
				java.awt.image.BufferedImage img = decodePicture(file, typeOf(file), b);
				java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
				try {
					if (img != null && javax.imageio.ImageIO.write(img, "png", png)) {
						String path = MEDIA + madeName(file, ".png");
						r.put(path, png.toByteArray());
						res = "res://" + path;
					}
				} catch (IOException e) { /* (none) */ }
			}
			textures.put(file, res == null ? "" : res);
			return res;
		}

		/** stack file → the res:// path Godot plays it from ("": none), made once (sound) */
		final HashMap<String, String> soundFiles = new HashMap<>();
		/** stack file → the sound HyperZebra reads in it, for the ones made into WAV (its base note) */
		final HashMap<String, HzSound> madeSounds = new HashMap<>();

		/**
		 * A stack file as a sound Godot plays: res://stack/files/… when Godot imports the file as it is (WAV, Ogg Vorbis,
		 * MP3), else a 16-bit WAV made of it in stack/media/ as HyperZebra reads it (HzSound: 'snd ' in its forms, MACE and
		 * IMA 4:1 included, AIFF and AIFF-C); null when it is no sound HyperZebra reads. (The WAV keeps no loop: a sound
		 * played whole is not looped; the base note goes into stack.tres, baseNote.)
		 */
		String sound(String file) {
			String done = soundFiles.get(file);
			if (done != null) return done.isEmpty() ? null : done;
			byte[] b = others.get(file);
			String res = null;
			if (b != null && GODOT_SOUND.matcher(file).matches()) res = "res://" + FILES + file;
			else if (b != null) {
				HzSound s = HzSound.decode(b);
				byte[] wav = s == null ? null : wav(s);
				if (wav != null) {
					String path = MEDIA + madeName(file, ".wav");
					r.put(path, wav);
					madeSounds.put(file, s);
					res = "res://" + path;
				}
			}
			soundFiles.put(file, res == null ? "" : res);
			return res;
		}

		/**
		 * The note a sound plays notes against when played by that name or id (PlayerSound: its 'snd ' header's or AIFF's
		 * base note, else HyperCard's own sounds' by name, HzSound.builtInNote; else middle C, 60). A file Godot reads as it
		 * is (WAV, Ogg, MP3) says no base note to HyperZebra either.
		 */
		int baseNote(String file, String playedAs) {
			HzSound made = madeSounds.get(file), s = new HzSound(new short[0], null, 1);
			if (made != null) { s.baseNote = made.baseNote; s.noteKnown = made.noteKnown; }
			s.builtInNote(playedAs);
			return s.baseNote;
		}

		/** The resource type a stack file is in resources.xml (ICON, cicn, PICT…), or null */
		String typeOf(String file) {
			for (StackText.Node m : media) if (leaf(m, "file", "").trim().equals(file)) return mediaType(m);
			return null;
		}

		/**
		 * The name a picture or sound made from a stack file has in stack/media/: its name with .png or .wav in place of its
		 * extension (ICON_2000.data → ICON_2000.png), or after it when another file Godot cannot import has the same name
		 * before its extension (the same name whatever order they are made in)
		 */
		String madeName(String file, String ext) {
			String stem = stemOf(file);
			for (String o : others.keySet())
				if (!o.equals(file) && !o.startsWith(GodotKept.FOLDER) && !GODOT_PICTURE.matcher(o).matches() && !GODOT_SOUND.matcher(o).matches()
					&& stemOf(o).equals(stem)) return file + ext;
			return stem + ext;
		}

		/** A sound as a 16-bit PCM WAV (mono when both channels are one), its rate rounded to a whole number; null when it has none */
		static byte[] wav(HzSound s) {
			int channels = s.stereo() ? 2 : 1, frames = s.frames(), rate = (int) Math.round(s.rate);
			if (rate <= 0 || (long) frames * channels * 2 > Integer.MAX_VALUE - 44) return null;
			int data = frames * channels * 2;
			java.nio.ByteBuffer w = java.nio.ByteBuffer.allocate(44 + data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
			w.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + data).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16)
				.putShort((short) 1).putShort((short) channels).putInt(rate).putInt(rate * channels * 2).putShort((short) (channels * 2)).putShort((short) 16)
				.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(data);
			for (int i = 0; i < frames; i++) {
				w.putShort(s.left[i]);
				if (channels == 2) w.putShort(s.right[i]);
			}
			return w.array();
		}

		static String stemOf(String file) {
			int dot = file.lastIndexOf('.');
			return dot > file.lastIndexOf('/') ? file.substring(0, dot) : file;
		}

		/**
		 * A picture of the stack Godot cannot read as it is, as HyperZebra draws it (CardUI.loadImage): HyperCard's ICON data
		 * (32×32, the white round it clear: HCResource.decodeICON), cicn (its mask clear), ColorizeHC's Pdat and PICT files
		 * (PictureFile), else what ImageIO reads (GIF's first frame…); null when it is none of these
		 */
		static java.awt.image.BufferedImage decodePicture(String file, String type, byte[] b) {
			String base = file.substring(file.lastIndexOf('/') + 1), low = base.toLowerCase(Locale.ROOT);
			try {
				if (low.endsWith(".data")) {
					String t = type != null && !type.isEmpty() ? type : base.startsWith("ICON") ? "ICON" : base.startsWith("cicn") ? "cicn" : base.startsWith("Pdat") ? "Pdat" : "";
					java.awt.image.BufferedImage img = switch (t) {
						case "ICON", "icon" -> HCResource.decodeICON(b);
						case "cicn" -> HCResource.decodeCicn(b);
						case "Pdat" -> PictureFile.loadPICT(b);
						default -> null;
					};
					if (img != null) return img;
				}
				if (low.endsWith(".pict") || low.endsWith(".pct") || "PICT".equals(type))
					return b.length > 512 ? PictureFile.loadPICT(java.util.Arrays.copyOfRange(b, 512, b.length)) : null;
				return javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(b));
			} catch (IOException | RuntimeException e) {
				return null;
			}
		}

		/** The words the runtime keeps of its own in a node's metadata (hz_…): a custom property of that name is not written */
		static final Set<String> OWN_METADATA = Set.of("", "base", "file", "order", "rect_as_set", "card_text", "card_text_base", "has_texture",
			"state_saved", "states_saved", "statetimeout_saved");

		/**
		 * A part's, card's, background's or the stack's custom properties (userProps: {@code <p n="cnote">64</p>}, OpenXTalk's
		 * cNote) as metadata/hz_cnote, where the runtime keeps one a script sets: the cNote of the target reads it (Web Audio
		 * Piano's keys; Box2Dxt Platformer's uPfMediaV of this stack)
		 */
		static void userProps(GodotTextWriter.Node n, StackText.Node p) {
			StackText.Node u = p.child("userProps");
			if (u == null) return;
			states(n, u);
			for (StackText.Node k : u.elements()) {
				if (!k.tag.equals("p")) continue;
				String name = attr(k, "n", "").toLowerCase(java.util.Locale.ROOT);
				if (!name.matches("[a-z_][a-z0-9_]*") || OWN_METADATA.contains(name)) continue;
				n.set("metadata/hz_" + name, GodotTextWriter.str(StackText.unescape(k.leaf())));
			}
		}

		/**
		 * The state, the states and the stateTimeout an object was saved with (<state>, <states>, <stateTimeout> after the custom
		 * properties: States.write) as metadata/hz_state_saved, hz_states_saved and hz_statetimeout_saved, where hz_states.gd
		 * starts its record (STATE-MACHINE-SPEC-ja.md §7, §15)
		 */
		static void states(GodotTextWriter.Node n, StackText.Node userProps) {
			if (userProps == null) return;
			for (StackText.Node k : userProps.elements()) {
				if (k.hasElements()) continue;
				String v = StackText.unescape(k.leaf());
				if (k.tag.equals("state") && !v.isBlank()) n.set("metadata/hz_state_saved", GodotTextWriter.str(v.replaceAll("[\r\n]+", " ")));
				else if (k.tag.equals("states") && !v.isBlank()) n.set("metadata/hz_states_saved", GodotTextWriter.str(States.names(v)));
				else if (k.tag.equals("stateTimeout") && v.indexOf(',') > 0) n.set("metadata/hz_statetimeout_saved", GodotTextWriter.str(v.replaceAll("[\r\n]+", " ")));
			}
		}

		void shape(GodotTextWriter.Doc doc, StackText.Node s, String dir, String where, Names names) {
			String sid = attr(s, "id", "0");
			String kind = attr(s, "kind", "line");
			String hzName = attr(s, "name", "");
			String nn = names.take(nodeName(hzName, "shape" + sid), "shape" + sid);
			String file = dir + "shape-" + sid + ".xml";
			String scriptPath = script(dir + "shape-" + sid + ".hts", where + " shape " + sid, "HZShape", "hz_shape.gd", s);
			GodotTextWriter.Node n = doc.child(nn, "Control", ".");
			double x = number(s, "x", 0), y = number(s, "y", 0), w = number(s, "width", 0), h = number(s, "height", 0);
			if (x != 0) n.set("offset_left", GodotTextWriter.real(x));
			if (y != 0) n.set("offset_top", GodotTextWriter.real(y));
			if (x + w != 0) n.set("offset_right", GodotTextWriter.real(x + w));
			if (y + h != 0) n.set("offset_bottom", GodotTextWriter.real(y + h));
			boolean visible = Boolean.parseBoolean(attr(s, "visible", "true"));
			if (!visible) n.set("visible", "false");
			n.set("script", GodotTextWriter.extResource(doc.ext("Script", scriptPath, scriptUid(scriptPath))));
			attach(doc, n, where + " shape " + sid.trim(), scriptPath, where + " shape " + sid.trim());
			try { n.set("hz_id", Integer.toString(Integer.parseInt(sid.trim()))); } catch (NumberFormatException e) { /* not an id */ }
			if (!hzName.isEmpty()) n.set("hz_name", GodotTextWriter.str(hzName));
			if (!kind.equals("line")) n.set("kind", GodotTextWriter.str(kind));
			userProps(n, s);
			int panelId = (int) number(s, "panel", 0);
			if (panelId != 0) n.set("panel_id", Integer.toString(panelId));
			int behavior = (int) number(s, "behavior", 0);
			if (behavior != 0) n.set("behavior_id", Integer.toString(behavior));
			effects(n, s, "effects", "effects", "effect_strength", where + " shape " + sid.trim());
			double radius = number(s, "radius", 0);
			if (radius != 0) n.set("radius", GodotTextWriter.real(radius));
			int[] fill = argb(attr(s, "fill", null)), stroke = argb(attr(s, "stroke", null));
			if (fill != null) n.set("fill", GodotTextWriter.color(fill[0], fill[1], fill[2], fill[3]));
			else n.set("fill", "Color(0, 0, 0, 0)");
			if (stroke != null) n.set("stroke", GodotTextWriter.color(stroke[0], stroke[1], stroke[2], stroke[3]));
			else n.set("stroke", "Color(0, 0, 0, 0)");
			double sw = number(s, "strokeWidth", 1);
			if (sw != 1) n.set("stroke_width", GodotTextWriter.real(sw));
			double opacity = number(s, "opacity", 1);
			if (opacity != 1) n.set("shape_opacity", GodotTextWriter.real(opacity));
			blendingMode(n, attr(s, "blendingMode", "copy"), where + " shape " + sid);
			double rot = number(s, "rotation", 0);
			if (rot != 0) n.set("rotation_degrees_hz", GodotTextWriter.real(rot));
			String path = attr(s, "path", "");
			if (!path.isEmpty()) n.set("path", GodotTextWriter.str(path));
			// (a timeline's motion path shown only while editing shapes: not drawn, takes no clicks)
			if (Boolean.parseBoolean(attr(s, "pathGuide", "false"))) n.set("path_guide", "true");
			if ("true".equals(attr(s, "walkable", ""))) n.set("walkable", "true");
			if ("true".equals(attr(s, "obstacle", ""))) n.set("obstacle", "true");
			int sides = (int) number(s, "sides", 5);
			if (sides != 5) n.set("sides", Integer.toString(sides));
			String t = attr(s, "text", "");
			if (kind.equals("text")) {
				if (!t.isEmpty()) n.set("shape_text", GodotTextWriter.str(t));
				String font = attr(s, "font", "SansSerif");
				if (!font.equals("SansSerif")) n.set("text_font", GodotTextWriter.str(font));
				n.set("text_size", Integer.toString((int) number(s, "fontSize", 64)));
				if (Boolean.parseBoolean(attr(s, "bold", "true"))) n.set("text_style", GodotTextWriter.str("bold"));
			}
			// (the gradient, outlines and shadows as HZShape draws them: OShape.renderOpaque)
			int[] g1 = argb(attr(s, "gradientStart", null)), g2 = argb(attr(s, "gradientEnd", null));
			if (g1 != null && g2 != null) {
				n.set("gradient", "true");
				n.set("gradient_start", GodotTextWriter.color(g1[0], g1[1], g1[2], g1[3]));
				n.set("gradient_end", GodotTextWriter.color(g2[0], g2[1], g2[2], g2[3]));
				if (Boolean.parseBoolean(attr(s, "gradientRadial", "false"))) n.set("gradient_radial", "true");
				n.set("gradient_from", GodotTextWriter.vector2(number(s, "gradientX1", 0), number(s, "gradientY1", 0)));
				n.set("gradient_to", GodotTextWriter.vector2(number(s, "gradientX2", 1), number(s, "gradientY2", 0)));
			}
			StringBuilder ow = new StringBuilder(), oc = new StringBuilder(), sh = new StringBuilder(), sc = new StringBuilder();
			for (StackText.Node k : s.elements()) {
				int[] c = argb(attr(k, "color", null));
				if (k.tag.equals("outline")) {
					if (c == null) c = new int[] {0, 0, 0, 0};
					ow.append(ow.length() > 0 ? ", " : "").append(GodotTextWriter.num(Math.max(0, number(k, "width", 2))));
					oc.append(oc.length() > 0 ? ", " : "").append(packedColor(c));
				} else if (k.tag.equals("shadow")) {
					if (c == null) c = new int[] {0, 0, 0, 0};
					sh.append(sh.length() > 0 ? ", " : "").append(GodotTextWriter.num(number(k, "dx", 2))).append(", ").append(GodotTextWriter.num(number(k, "dy", 2)))
						.append(", ").append(GodotTextWriter.num(Math.max(0, number(k, "blur", 0)))).append(", ").append(GodotTextWriter.num(Math.max(0, number(k, "spread", 0))));
					sc.append(sc.length() > 0 ? ", " : "").append(packedColor(c));
				} else if (k.tag.equals("texture")) {
					// (a shape with a picture: OpenXTalk's image, as OObject.typeName names it)
					n.set("metadata/hz_has_texture", "true");
					r.issues.add(new Issue("approximated", where + " shape " + sid, 0, "the shape's texture is kept but not drawn in Godot yet (its fill colour is)"));
				} else if (k.tag.equals("svgFilter")) {
					r.issues.add(new Issue("approximated", where + " shape " + sid, 0, "the shape's filter is kept but not drawn in Godot yet"));
				}
			}
			if (ow.length() > 0) {
				n.set("outline_widths", "PackedFloat32Array(" + ow + ")");
				n.set("outline_colors", "PackedColorArray(" + oc + ")");
			}
			if (sh.length() > 0) {
				n.set("shadows", "PackedFloat32Array(" + sh + ")");
				n.set("shadow_colors", "PackedColorArray(" + sc + ")");
			}
			String own = textOf(file);
			if (own != null) {
				n.set("metadata/hz", GodotTextWriter.str(own));
				n.set("metadata/hz_file", GodotTextWriter.str(file));
			}
			n.set("metadata/hz_base", base(new String[] {"rect", "[" + GodotTextWriter.num(x) + ", " + GodotTextWriter.num(y) + ", " + GodotTextWriter.num(x + w) + ", " + GodotTextWriter.num(y + h) + "]"},
				new String[] {"visible", GodotTextWriter.bool(visible)}, new String[] {"name", GodotTextWriter.str(hzName)}));
			// (a 3D scene window, 3D-BASIC-SPEC-ja.md §4.1.1: its own small world in the rect, a World3D in the shape that
			// HZShape draws through a view of its own: GODOT-INTEROP-SPEC-ja.md §6.1)
			StackText.Node sc3 = kind.equalsIgnoreCase("scene3d") ? s.child("scene3d") : null;
			if (sc3 != null) scene3d(doc, sc3, nn, dir + "shape-" + sid.trim() + "/", where + " shape " + sid.trim());
			r.parts++;
		}
	}

	/** A colour inside a PackedColorArray, as Godot writes one there: its four parts, 0-1 */
	static String packedColor(int[] c) {
		return GodotTextWriter.num(c[0] / 255.0) + ", " + GodotTextWriter.num(c[1] / 255.0) + ", " + GodotTextWriter.num(c[2] / 255.0) + ", " + GodotTextWriter.num(c[3] / 255.0);
	}

	/** A rect value of 32768 or more is negative, as in HyperCard */
	static int signed(int v) { return v >= 32768 ? v - 65536 : v; }

	/** The stack as exported, a short text: its cards', backgrounds', scripts' and files' as written so far (the same stack
	 *  gives the same, read back from Godot too). The runtime keeps the player's changes for this export only (HZChanges). */
	static String fingerprint(TreeMap<String, byte[]> files) {
		java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
		for (Map.Entry<String, byte[]> e : files.entrySet()) {
			all.writeBytes(e.getKey().getBytes(StandardCharsets.UTF_8));
			all.write(0);
			all.writeBytes(e.getValue());
			all.write(0);
		}
		return GodotTextWriter.hex(GodotTextWriter.sha256(all.toByteArray()), 12);
	}

	/** A tilelayer element's cells (c a row, rw rows) as OTileLayer.readXML reads them: a line a row, the tiles apart by commas */
	static int[] cellsOf(StackText.Node k, int c, int rw) {
		int[] cells = new int[c * rw];
		StackText.Node ce = k.child("cells");
		String text = ce == null ? "" : StackText.unescape(ce.leaf()).trim();
		String[] lines = text.isEmpty() ? new String[0] : text.split("\r\n|\r|\n");
		for (int y = 0; y < Math.min(lines.length, rw); y++) {
			String[] it = lines[y].trim().split(",");
			for (int x = 0; x < Math.min(it.length, c); x++) {
				String v = it[x].trim();
				if (v.isEmpty()) continue;
				try {
					long n = v.contains(".") ? Math.round(Double.parseDouble(v)) : Long.parseLong(v);
					if (n >= 0 && n <= 0xFFFFFFFFL) cells[y * c + x] = (int) n;
				} catch (NumberFormatException e) { }
			}
		}
		return cells;
	}

	/** A picture file's width and height from its header (PNG, GIF, JPEG, BMP); null when not one of those */
	static int[] pictureSize(byte[] b) {
		if (b == null || b.length < 26) return null;
		if ((b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G')
			return new int[] {be32(b, 16), be32(b, 20)};
		if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return new int[] {(b[6] & 0xff) | (b[7] & 0xff) << 8, (b[8] & 0xff) | (b[9] & 0xff) << 8};
		if (b[0] == 'B' && b[1] == 'M') {
			int w = (b[18] & 0xff) | (b[19] & 0xff) << 8 | (b[20] & 0xff) << 16 | b[21] << 24, h = (b[22] & 0xff) | (b[23] & 0xff) << 8 | (b[24] & 0xff) << 16 | b[25] << 24;
			return new int[] {Math.abs(w), Math.abs(h)};
		}
		if ((b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8) {
			int i = 2;
			while (i + 9 < b.length) {
				if ((b[i] & 0xff) != 0xFF) { i++; continue; }
				int m = b[i + 1] & 0xff;
				if (m == 0xD8 || m == 0x01 || (m >= 0xD0 && m <= 0xD7) || m == 0xFF) { i += m == 0xFF ? 1 : 2; continue; }
				int len = (b[i + 2] & 0xff) << 8 | (b[i + 3] & 0xff);
				if (m >= 0xC0 && m <= 0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC)
					return new int[] {(b[i + 7] & 0xff) << 8 | (b[i + 8] & 0xff), (b[i + 5] & 0xff) << 8 | (b[i + 6] & 0xff)};
				i += 2 + len;
			}
		}
		return null;
	}

	private static int be32(byte[] b, int i) { return (b[i] & 0xff) << 24 | (b[i + 1] & 0xff) << 16 | (b[i + 2] & 0xff) << 8 | (b[i + 3] & 0xff); }

	/** A short digest of a text (what hz_base keeps for field texts) */
	static String digest(String s) { return digest(s.getBytes(StandardCharsets.UTF_8)); }
	static String digest(byte[] b) { return GodotTextWriter.hex(GodotTextWriter.sha256(b), 8); }

	// ------------------------------------------------------------------------------------------------ writing

	static final class Written {
		final Result result;
		int written, unchanged, removed;
		final List<String> changedInGodot = new ArrayList<>();
		Written(Result r) { result = r; }
	}

	/**
	 * Writes the project into folder. The folder must be empty or hold an earlier export of a stack (hz/hzgodot.json). Only
	 * files whose contents change are written; files of the earlier export no longer made are removed. A file of the earlier
	 * export that was changed since (in Godot) is not overwritten unless force: the result lists it and nothing is written.
	 */
	static Written export(File stackFile, File folder, boolean force) throws IOException, XmlException, StackFiles.NotAStack {
		return write(build(stackFile), folder, force);
	}

	/** The project of a build written into the folder (see export) */
	static Written write(Result res, File folder, boolean force) throws IOException {
		Written w = new Written(res);
		File dir = folder.getAbsoluteFile();
		Map<String, String> before = new HashMap<>();
		File record = new File(dir, RECORD);
		if (dir.isFile()) throw new IOException(dir + " is a file, not a folder");
		if (record.isFile()) {
			before = writtenIn(Files.readString(record.toPath(), StandardCharsets.UTF_8));
		} else if (dir.isDirectory()) {
			String[] there = dir.list();
			if (there != null) for (String n : there) if (!n.startsWith(".")) throw new IOException(dir + " is not empty and not a project HyperZebra wrote: nothing written");
		}
		// the earlier export's files changed since it was written (in Godot)
		for (Map.Entry<String, String> e : before.entrySet()) {
			File f = new File(dir, e.getKey());
			if (e.getKey().equals(RECORD) || !f.isFile()) continue;
			if (!digest(Files.readAllBytes(f.toPath())).equals(e.getValue())) w.changedInGodot.add(e.getKey());
		}
		if (!w.changedInGodot.isEmpty() && !force) return w;
		for (Map.Entry<String, byte[]> e : res.files.entrySet()) {
			File f = new File(dir, e.getKey());
			if (f.isFile() && java.util.Arrays.equals(Files.readAllBytes(f.toPath()), e.getValue())) { w.unchanged++; continue; }
			f.getParentFile().mkdirs();
			File tmp = new File(f.getParentFile(), f.getName() + ".hz-tmp");
			Files.write(tmp.toPath(), e.getValue());
			Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
			w.written++;
		}
		// (a draft the author makes their own in Godot: only when the project has none)
		for (Map.Entry<String, byte[]> e : res.drafts.entrySet()) {
			File f = new File(dir, e.getKey());
			if (f.exists()) continue;
			f.getParentFile().mkdirs();
			Files.write(f.toPath(), e.getValue());
			w.written++;
		}
		for (String p : before.keySet()) {
			if (res.files.containsKey(p)) continue;
			File f = new File(dir, p);
			if (f.isFile() && (force || !w.changedInGodot.contains(p))) { Files.delete(f.toPath()); w.removed++; }
		}
		return w;
	}

	/** A record's two maps, its end: "written" (path in the project → digest) and "objects" (text-form path → digest) */
	static void digests(StringBuilder b, Map<String, String> written, Map<String, String> objects, Map<String, String> kept) {
		map(b, "written", written);
		b.append(",\n");
		map(b, "objects", objects);
		if (!kept.isEmpty()) { b.append(",\n"); map(b, "kept", kept); }
		b.append("\n}\n");
	}

	private static void map(StringBuilder b, String key, Map<String, String> m) {
		b.append("  ").append(Json.quote(key)).append(": {");
		boolean first = true;
		for (Map.Entry<String, String> e : new TreeMap<>(m).entrySet()) {
			b.append(first ? "\n" : ",\n").append("    ").append(Json.quote(e.getKey())).append(": ").append(Json.quote(e.getValue()));
			first = false;
		}
		b.append(first ? "}" : "\n  }");
	}

	/** A record (its versions and stack kept) with new maps (GodotReturn.taken) */
	static String recordWith(String json, Map<String, String> written, Map<String, String> objects, Map<String, String> kept) {
		int at = json.indexOf("  \"written\"");
		StringBuilder b = new StringBuilder(at < 0 ? "{\n" : json.substring(0, at));
		digests(b, written, objects, kept);
		return b.toString();
	}

	/** The "kept" map of a record: the author's files the export put back (path → digest) */
	static Map<String, String> keptIn(String json) { return digestsIn(json, "kept"); }

	/** The "written" map of a record: path → digest */
	static Map<String, String> writtenIn(String json) { return digestsIn(json, "written"); }

	/** The "objects" map of a record (G5 on; empty before): text-form path → digest */
	static Map<String, String> objectsIn(String json) { return digestsIn(json, "objects"); }

	static Map<String, String> digestsIn(String json, String key) {
		LinkedHashMap<String, String> out = new LinkedHashMap<>();
		int a = json.indexOf("\"" + key + "\"");
		if (a < 0) return out;
		int open = json.indexOf('{', a), close = json.indexOf('}', open);
		if (open < 0 || close < 0) return out;
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"([0-9a-f]+)\"").matcher(json.substring(open, close));
		while (m.find()) out.put(m.group(1).replace("\\\"", "\"").replace("\\\\", "\\"), m.group(2));
		return out;
	}
}
