import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * A Godot project HyperZebra wrote (GodotExport) read back into a stack (GODOT-INTEROP-SPEC-ja.md §9-§10, G1). The text
 * form is put together again from the scenes' metadata/hz, the .hts files beside them, hz/text/ and stack/files/; what
 * was changed in Godot (a part's or shape's place and size, shown or hidden, its name, a field's text, a button's
 * highlight, a card's or background's name) is written into it. An unchanged project gives the stack it was made from.
 */
final class GodotReturn {
	private GodotReturn(){}

	static final class Result {
		/** The text form's files (StackText) and the stack's other files */
		final TreeMap<String, byte[]> text = new TreeMap<>(), others = new TreeMap<>();
		final List<GodotExport.Issue> issues = new ArrayList<>();
		final List<String> edits = new ArrayList<>();
		/** A scene's folder (cards/3001/) → its layer's own text-form file */
		final HashMap<String, String> layerFiles = new HashMap<>();
		/** Scripts of the project on the nodes of its objects that HyperZebra did not write: GodotKept entries (path, object, node path) */
		final List<GodotKept.Entry> attached = new ArrayList<>();
		/** The author's files kept (GodotKept): project path → bytes (also in others as godot/…) */
		final TreeMap<String, byte[]> kept = new TreeMap<>();
		/** The generated scripts (.hz.gd, project paths) changed by hand in Godot: not taken (§9.1) */
		final List<String> handEdited = new ArrayList<>();
		String stackName;
		byte[] xml;
	}

	/** One part of a background scene, for the cards that show it */
	static final class BgPart {
		final String type; final int id; final boolean shared;
		final String text; final boolean hilite;
		BgPart(String type, int id, boolean shared, String text, boolean hilite) { this.type = type; this.id = id; this.shared = shared; this.text = text; this.hilite = hilite; }
	}

	/** Where a return puts a copy of each generated script changed by hand (Godot does not look in hz/) */
	static final String CONFLICTS = "hz/conflicts/";

	/** Reads the project in folder (one GodotExport wrote: hz/hzgodot.json) */
	static Result read(File folder) throws IOException, XmlException {
		File dir = folder.getAbsoluteFile();
		File record = new File(dir, GodotExport.RECORD);
		if (!record.isFile()) throw new IOException(dir + " is not a Godot project HyperZebra wrote (it has no " + GodotExport.RECORD + ")");
		String json = Files.readString(record.toPath(), StandardCharsets.UTF_8);
		Map<String, String> written = GodotExport.writtenIn(json);
		Result r = new Result();
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"stack\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
		r.stackName = m.find() ? m.group(1).replace("\\\"", "\"").replace("\\\\", "\\") : dir.getName();
		java.util.regex.Matcher f = java.util.regex.Pattern.compile("\"format\"\\s*:\\s*(\\d+)").matcher(json);
		if (f.find() && Integer.parseInt(f.group(1)) > GodotExport.FORMAT)
			throw new IOException("The project was written by a newer HyperZebra (hzgodot format " + f.group(1) + ")");

		TreeMap<String, Path> all = new TreeMap<>();
		Path root = dir.toPath();
		try (java.util.stream.Stream<Path> w = Files.walk(root)) {
			for (Path p : (Iterable<Path>) w::iterator) {
				if (!Files.isRegularFile(p)) continue;
				String rel = root.relativize(p).toString().replace(File.separatorChar, '/');
				if (rel.startsWith(".godot/")) continue;
				all.put(rel, p);
			}
		}
		// what has no place in Godot
		for (Map.Entry<String, Path> e : all.entrySet()) {
			String rel = e.getKey();
			if (rel.startsWith(GodotExport.TEXT)) r.text.put(rel.substring(GodotExport.TEXT.length()), Files.readAllBytes(e.getValue()));
		}
		// the stack's files (not Godot's own beside them: .import, .uid)
		for (Map.Entry<String, Path> e : all.entrySet()) {
			String rel = e.getKey();
			if (!rel.startsWith(GodotExport.FILES)) continue;
			if ((rel.endsWith(".import") || rel.endsWith(".uid")) && !written.containsKey(rel)) continue;
			if (GodotExport.isModelImport(rel)) continue; // (the export's: a model's file kept as it is)
			r.others.put(rel.substring(GodotExport.FILES.length()), Files.readAllBytes(e.getValue()));
		}
		// scripts
		for (Map.Entry<String, Path> e : all.entrySet()) {
			String rel = e.getKey();
			if (rel.startsWith(GodotExport.STACK) && !rel.startsWith(GodotExport.FILES) && rel.endsWith(".hts"))
				r.text.put(rel.substring(GodotExport.STACK.length()), Files.readAllBytes(e.getValue()));
		}
		handEdited(r, dir, written, all);
		// backgrounds, then cards
		HashMap<Integer, Map<String, BgPart>> bgParts = new HashMap<>();
		for (Map.Entry<String, Path> e : all.entrySet()) {
			String rel = e.getKey();
			if (rel.startsWith(GodotExport.STACK + "backgrounds/") && rel.endsWith("/background.tscn"))
				scene(r, rel, Files.readString(e.getValue(), StandardCharsets.UTF_8), true, bgParts);
		}
		for (Map.Entry<String, Path> e : all.entrySet()) {
			String rel = e.getKey();
			if (rel.startsWith(GodotExport.STACK + "cards/") && rel.endsWith("/card.tscn"))
				scene(r, rel, Files.readString(e.getValue(), StandardCharsets.UTF_8), false, bgParts);
		}
		// the cards as stack.tres lists them: added in Godot, in a new order
		Path tres = all.get(GodotExport.STACK + "stack.tres");
		if (tres != null) cards(r, Files.readString(tres, StandardCharsets.UTF_8));
		// the stack scene's root: a script of the author's on it
		Path stackScene = all.get(GodotExport.STACK + "stack.tscn");
		if (stackScene != null) stackScript(r, Files.readString(stackScene, StandardCharsets.UTF_8));
		inlineScripts(r);
		keep(r, all, written, GodotExport.keptIn(json));
		r.xml = StackText.assemble(p -> r.text.get(p));
		return r;
	}

	/**
	 * The author's files in the project (預かり物, GODOT-INTEROP-SPEC-ja.md §9.3): every file HyperZebra did not write (nor
	 * Godot's own: .godot/, a .import or .uid beside a file HyperZebra wrote) kept as it is in the stack's godot/, the ones the
	 * export put back again among them (the record's kept); the scripts on the nodes of objects (attached) and the entries
	 * that keep only a name go into the stack's godotKept
	 */
	static void keep(Result r, Map<String, Path> all, Map<String, String> written, Map<String, String> keptBefore) throws IOException, XmlException {
		java.util.HashSet<String> ours = new java.util.HashSet<>();
		for (String p : written.keySet()) if (!keptBefore.containsKey(p)) ours.add(p);
		for (Map.Entry<String, Path> e : all.entrySet()) {
			String p = e.getKey();
			if (GodotKept.never(p) || ours.contains(p) || p.startsWith(GodotExport.FILES) || !StackFiles.safe(p)) continue;
			String base = p.endsWith(".import") ? p.substring(0, p.length() - 7) : p.endsWith(".uid") ? p.substring(0, p.length() - 4) : null;
			if (base != null && ours.contains(base)) continue;
			byte[] b = Files.readAllBytes(e.getValue());
			r.kept.put(p, b);
			r.others.put(GodotKept.FOLDER + p, b);
		}
		byte[] rootFile = r.text.get(StackText.ROOT_FILE);
		if (rootFile == null) return;
		// the entries of before that still hold, as they were: the names of someone else's code (still only names), a file
		// on no node still in the project, a script still on its node, a file that was never in the project (nothing in
		// Godot could change it); then the scripts now on nodes that were not
		StackText.Node top = one(new String(rootFile, StandardCharsets.UTF_8), StackText.ROOT_FILE);
		java.util.LinkedHashMap<String, GodotKept.Entry> now = new java.util.LinkedHashMap<>();
		for (GodotKept.Entry e : r.attached) if (r.kept.containsKey(e.path)) now.putIfAbsent(e.key(), e);
		// (the author's autoloads in the project: kept files of the stack, by their names)
		Path pg = all.get("project.godot");
		java.util.LinkedHashMap<String, String> autoloads = pg == null ? null : GodotKept.autoloads(Files.readString(pg, StandardCharsets.UTF_8));
		if (autoloads != null) for (Map.Entry<String, String> a : autoloads.entrySet()) {
			if (!r.kept.containsKey(a.getValue())) continue;
			GodotKept.Entry e = new GodotKept.Entry(a.getValue(), "", "", true);
			e.autoload = a.getKey();
			now.putIfAbsent(e.key(), e);
		}
		List<GodotKept.Entry> entries = new ArrayList<>();
		java.util.HashSet<String> taken = new java.util.HashSet<>();
		for (GodotKept.Entry e : GodotKept.read(top.child("stack"))) {
			boolean holds = !e.own || !keptBefore.containsKey(e.path) && !r.kept.containsKey(e.path)
				|| (!e.autoload.isEmpty() && autoloads != null ? now.containsKey(e.key())
				: e.node.isEmpty() ? r.kept.containsKey(e.path) : now.containsKey(e.key()));
			if (holds && taken.add(e.key())) entries.add(e);
		}
		for (GodotKept.Entry e : now.values()) if (taken.add(e.key())) entries.add(e);
		byte[] after = GodotKept.into(rootFile, entries);
		if (after != rootFile) {
			r.text.put(StackText.ROOT_FILE, after);
			r.edits.add("stack: the author's Godot files kept: " + r.kept.size() + ", on nodes: " + entries.size());
		}
	}

	/** The author's script on the stack scene's root (stack/stack.tscn) */
	static void stackScript(Result r, String text) throws XmlException {
		List<GodotText.Section> sections;
		try { sections = GodotText.parse(text); }
		catch (IllegalArgumentException e) { throw new XmlException("stack/stack.tscn: " + e.getMessage()); }
		Map<String, String> ext = extPaths(sections);
		for (GodotText.Section s : sections)
			if (s.tag.equals("node") && !s.attrs.containsKey("parent")) authorScript(r, s, ext, "stack", ".");
	}

	/**
	 * The cards as stack.tres lists them (GODOT-INTEROP-SPEC-ja.md §9.1): their includes in stack.xml put in that order, a card
	 * added in Godot (its scene read by scene) included where it is listed. A card the list no longer has stays (cards are
	 * deleted in HyperZebra) and is reported. stack.xml is left as it was when nothing changed.
	 */
	static void cards(Result r, String tres) throws XmlException {
		byte[] sx = r.text.get("stack.xml");
		if (sx == null) return;
		Map<String, Object> res = null;
		try { for (GodotText.Section s : GodotText.parse(tres)) if (s.tag.equals("resource")) res = s.props; }
		catch (IllegalArgumentException e) { r.issues.add(new GodotExport.Issue("kept", "stack.tres", 0, "cannot be read (" + e.getMessage() + "): the cards stay as they were")); return; }
		if (res == null || !(res.get("card_ids") instanceof GodotText.Call ids)) return;
		List<String> names = new ArrayList<>();
		if (res.get("card_names") instanceof GodotText.Call n) for (Object o : n.args) names.add(String.valueOf(o));
		StackText.Node root = one(new String(sx, StandardCharsets.UTF_8), "stack.xml");
		java.util.regex.Pattern card = java.util.regex.Pattern.compile("cards/(\\d+)/card\\.xml");
		List<Integer> slots = new ArrayList<>();
		LinkedHashMap<Integer, StackText.Node> includes = new LinkedHashMap<>();
		for (int i = 0; i < root.kids.size(); i++) {
			if (!(root.kids.get(i) instanceof StackText.Node k) || !k.tag.equals(StackText.INCLUDE)) continue;
			java.util.regex.Matcher m = card.matcher(String.valueOf(k.attr("file")));
			if (m.matches()) { slots.add(i); includes.put(Integer.parseInt(m.group(1)), k); }
		}
		List<StackText.Node> order = new ArrayList<>();
		Set<Integer> seen = new HashSet<>();
		boolean added = false;
		double[] list = ids.numbers();
		for (int i = 0; i < list.length; i++) {
			int id = (int) list[i];
			if (Double.isNaN(list[i]) || !seen.add(id)) continue;
			StackText.Node k = includes.get(id);
			if (k == null) {
				if (!r.text.containsKey("cards/" + id + "/card.xml")) {
					r.issues.add(new GodotExport.Issue("kept", "stack.tres", 0, "card " + id + " is listed but has no scene HyperZebra can read (cards/" + id + "/card.tscn): left out"));
					continue;
				}
				k = new StackText.Node(StackText.INCLUDE);
				k.empty = true;
				k.attrs.add(new String[] {"file", "cards/" + id + "/card.xml"});
				String name = i < names.size() ? names.get(i) : "";
				if (!name.isEmpty()) k.attrs.add(new String[] {"name", escapeAttr(name)});
				added = true;
			}
			order.add(k);
		}
		for (Map.Entry<Integer, StackText.Node> e : includes.entrySet()) {
			if (seen.contains(e.getKey())) continue;
			order.add(e.getValue());
			r.issues.add(new GodotExport.Issue("kept", "stack.tres", 0, "card " + e.getKey() + " is not in stack.tres: kept (a card is deleted in HyperZebra)"));
		}
		if (!added && order.equals(new ArrayList<>(includes.values()))) return;
		if (!added) r.edits.add("stack.tres: the cards in a new order");
		int at = slots.isEmpty() ? root.kids.size() : slots.get(0);
		for (int i = slots.size() - 1; i >= 0; i--) root.kids.remove((int) slots.get(i));
		root.kids.addAll(at, order);
		root.touched = true;
		r.text.put("stack.xml", out(root));
	}

	/** A scene's ext_resources: id → path (without res://) */
	static Map<String, String> extPaths(List<GodotText.Section> sections) {
		HashMap<String, String> ext = new HashMap<>();
		for (GodotText.Section s : sections) {
			if (!s.tag.equals("ext_resource")) continue;
			String p = s.attr("path");
			if (p != null && p.startsWith("res://")) ext.put(s.attr("id"), p.substring(6));
		}
		return ext;
	}

	/** Whether a node has HyperZebra's values (hz_name, text, hilite…): its script is HyperZebra's, or one that extends it */
	static boolean hzProps(GodotText.Section s, Map<String, String> ext) {
		if (s.props.containsKey("hz_id")) return true;
		Object v = s.props.get("script");
		String p = v instanceof GodotText.Call c && c.name.equals("ExtResource") ? ext.get(c.first()) : null;
		return p != null && (p.startsWith(GodotExport.ADDON) || (p.startsWith(GodotExport.STACK) && p.endsWith(".hz.gd")));
	}

	/** A node's script when it is not one HyperZebra writes (its runtime's, a .hz.gd of the stack's): an attachment for the object ref */
	static void authorScript(Result r, GodotText.Section s, Map<String, String> ext, String ref, String nodePath) {
		Object v = s.props.get("script");
		String p = v instanceof GodotText.Call c && c.name.equals("ExtResource") ? ext.get(c.first()) : null;
		if (p != null && !p.startsWith(GodotExport.ADDON) && !(p.startsWith(GodotExport.STACK) && p.endsWith(".hz.gd"))) {
			r.attached.add(new GodotKept.Entry(p, ref, nodePath, true));
			return;
		}
		// (one the export could not put on the node, named there)
		String named = str(s.props, "metadata/godot_script", "");
		if (named.startsWith("res://")) r.attached.add(new GodotKept.Entry(named.substring(6), ref, nodePath, true));
	}

	/**
	 * The generated scripts changed by hand in Godot since the export (§9.1): a .hz.gd that is neither what was written nor
	 * what its .hts makes now (the editor plugin makes it again when the .hts is saved). Not taken: the .hts is the script.
	 * A return into the stack keeps a copy in hz/conflicts/ and the record's digest of it, so that exporting again does not
	 * write over it without --force.
	 */
	static void handEdited(Result r, File dir, Map<String, String> written, Map<String, Path> all) throws IOException {
		File stackDir = new File(dir, GodotExport.STACK);
		for (Map.Entry<String, String> e : written.entrySet()) {
			String rel = e.getKey();
			if (!rel.startsWith(GodotExport.STACK) || rel.startsWith(GodotExport.FILES) || !rel.endsWith(".hz.gd")) continue;
			Path p = all.get(rel);
			if (p == null) continue;
			byte[] now = Files.readAllBytes(p);
			if (GodotExport.digest(now).equals(e.getValue())) continue;
			String hts = rel.substring(GodotExport.STACK.length(), rel.length() - ".hz.gd".length()) + ".hts";
			if (new File(stackDir, hts).isFile()
				&& java.util.Arrays.equals(GodotExport.madeFromHts(stackDir, hts, null, null).gdscript.getBytes(StandardCharsets.UTF_8), now)) continue;
			r.handEdited.add(rel);
			r.issues.add(new GodotExport.Issue("kept", rel, 0, "changed by hand in Godot: not taken (the script is " + GodotExport.STACK + hts
				+ "); exporting again does not write over it without --force, and a return into the stack keeps a copy in " + CONFLICTS + rel));
		}
	}

	static final java.util.regex.Pattern SPRITE_HTS = java.util.regex.Pattern.compile("(.*/)sprite-(\\d+)\\.hts"),
		NODE_HTS = java.util.regex.Pattern.compile("(.*/)world3d/node-(\\d+)\\.hts"), BEHAVIOR_HTS = java.util.regex.Pattern.compile("behaviors/behavior-(\\d+)\\.hts");

	/**
	 * The .hts files the export made from scripts kept inside an element (a sprite's, a node3D's the text form left inline,
	 * a template2D's): not files of the text form, so taken out of it; one changed in Godot goes into its element's script
	 */
	static void inlineScripts(Result r) throws IOException, XmlException {
		java.util.HashSet<String> own = new java.util.HashSet<>(StackText.paths(p -> r.text.get(p)));
		for (String p : new ArrayList<>(r.text.keySet())) {
			if (!p.endsWith(".hts") || own.contains(p)) continue;
			byte[] b = r.text.remove(p);
			String source = new String(b, StandardCharsets.UTF_8);
			if (source.endsWith("\n")) source = source.substring(0, source.length() - 1);
			java.util.regex.Matcher m;
			String file = null, tag = null, holder = null;
			int id = 0;
			if ((m = NODE_HTS.matcher(p)).matches()) { file = r.layerFiles.get(m.group(1)); tag = "node3d"; id = Integer.parseInt(m.group(2)); }
			else if ((m = SPRITE_HTS.matcher(p)).matches()) { file = r.layerFiles.get(m.group(1)); tag = "sprite"; id = Integer.parseInt(m.group(2)); }
			else if ((m = BEHAVIOR_HTS.matcher(p)).matches()) { file = StackText.ROOT_FILE; tag = "behavior"; holder = "behaviors"; id = Integer.parseInt(m.group(1)); }
			byte[] fb = file == null ? null : r.text.get(file);
			if (fb == null) { r.issues.add(new GodotExport.Issue("kept", p, 0, "not taken: the script is not one the export made")); continue; }
			StackText.Node top = one(new String(fb, StandardCharsets.UTF_8), file);
			StackText.Node k = find(top, tag, id, holder);
			if (k == null) { r.issues.add(new GodotExport.Issue("kept", p, 0, "not taken: its " + tag + " is not in the stack")); continue; }
			StackText.Node sc = k.child("script");
			String was = sc == null ? "" : StackText.unescape(sc.leaf());
			if (was.equals(source)) continue;
			if (sc == null) { sc = one("<script></script>", p); k.kids.add(sc); }
			sc.kids.clear();
			sc.kids.add(StackText.escape(source));
			sc.empty = false;
			sc.startRaw = null;
			relayout(k);
			r.text.put(file, out(top));
			r.edits.add(p + ": script of " + tag + " " + id);
		}
	}

	/** The element of a tag and id (its id attribute) in a file's tree, under an element named holder (any when null) */
	static StackText.Node find(StackText.Node n, String tag, int id, String holder) {
		for (StackText.Node k : n.elements()) {
			if (k.tag.equals(tag) && (holder == null || n.tag.equals(holder)) && k.attr("id") != null && parseInt(k.attr("id")) == id) return k;
			StackText.Node in = find(k, tag, id, holder);
			if (in != null) return in;
		}
		return null;
	}

	/** A panel's node (GodotExport.panel): its name and own visibility changed in Godot, into its element in the layer */
	static boolean panelBack(Result r, StackText.Node layer, String where, GodotText.Section s, Map<String, String> ext, String nodeName) {
		int id = integer(s.props, "metadata/hz_panel", 0);
		StackText.Node k = find(layer, "panel", id, layer.tag);
		if (k == null) { r.issues.add(new GodotExport.Issue("kept", where, 0, "node \"" + nodeName + "\" is panel " + id + ", which is not in the stack")); return false; }
		authorScript(r, s, ext, (layer.tag.equals("background") ? "background " : "card ") + parseInt(leafOf(layer, "id")) + " panel " + id, nodeName);
		if (!hzProps(s, ext)) return false;
		Map<String, Object> base = dict(s.props, "metadata/hz_base");
		boolean changed = false;
		String name = str(s.props, "hz_name", "");
		if (!name.equals(str(base, "name", ""))) {
			k.setAttr("name", escapeAttr(name));
			changed = true;
			r.edits.add(where + ": panel " + id + " name \"" + name + "\"");
		}
		boolean visible = bool(s.props, "visible", true);
		if (visible != bool(base, "visible", true)) {
			if (visible) k.removeAttr("visible");
			else k.setAttr("visible", "false");
			changed = true;
			r.edits.add(where + ": panel " + id + " visible " + visible);
		}
		return changed;
	}

	/** An element whose children are written as they were read (not one a line): laid out again from its children */
	static void relayout(StackText.Node k) {
		if (StackText.isContainer(k)) return;
		StringBuilder raw = new StringBuilder();
		for (Object o : k.kids) {
			if (o instanceof StackText.Node) StackText.write(raw, (StackText.Node) o, 0, false);
			else raw.append((String) o);
		}
		k.contentRaw = raw.toString();
		k.empty = false;
	}

	// ------------------------------------------------------------------------------------------------ one scene

	static String str(Map<String, Object> props, String key, String def) {
		Object v = props.get(key);
		return v instanceof String ? (String) v : def;
	}

	static boolean bool(Map<String, Object> props, String key, boolean def) {
		Object v = props.get(key);
		return v instanceof Boolean ? (Boolean) v : def;
	}

	static double real(Map<String, Object> props, String key, double def) {
		Object v = props.get(key);
		return v instanceof Double ? (Double) v : def;
	}

	@SuppressWarnings("unchecked")
	static Map<String, Object> dict(Map<String, Object> props, String key) {
		Object v = props.get(key);
		return v instanceof Map ? (Map<String, Object>) v : new LinkedHashMap<>();
	}

	static double[] rect(Object v) {
		if (!(v instanceof List)) return null;
		List<?> l = (List<?>) v;
		if (l.size() != 4) return null;
		double[] d = new double[4];
		for (int i = 0; i < 4; i++) { if (!(l.get(i) instanceof Double)) return null; d[i] = (Double) l.get(i); }
		return d;
	}

	static int integer(Map<String, Object> props, String key, int def) {
		Object v = props.get(key);
		return v instanceof Double ? (int) Math.round((Double) v) : def;
	}

	/** A scene's nodes back into the text form (bg: a background scene) */
	static void scene(Result r, String path, String text, boolean bg, Map<Integer, Map<String, BgPart>> bgParts) throws XmlException {
		List<GodotText.Section> sections;
		try { sections = GodotText.parse(text); }
		catch (IllegalArgumentException e) { throw new XmlException(path + ": " + e.getMessage()); }
		String where = path.substring(GodotExport.STACK.length());
		String dir = where.substring(0, where.lastIndexOf('/') + 1);
		// the root first: its own file is the layer the parts' texts are kept in
		StackText.Node layer = null;
		String layerFile = null;
		boolean layerChanged = false;
		int bgId = 0;
		LinkedHashMap<String, BgPart> mine = new LinkedHashMap<>();
		List<GodotText.Section> nodes = new ArrayList<>();
		for (GodotText.Section s : sections) if (s.tag.equals("node")) nodes.add(s);
		Map<String, String> ext = extPaths(sections);
		for (GodotText.Section s : nodes) {
			if (s.attrs.containsKey("parent")) continue;
			layerFile = str(s.props, "metadata/hz_file", null);
			String own = str(s.props, "metadata/hz", null);
			if (layerFile == null || own == null) {
				// a card added in Godot (the editor plugin's Add Card: an HZCard with its hz_id and a Background from a background's scene)
				int id = integer(s.props, "hz_id", 0), b = 0;
				if (bg || id <= 0 || !dir.equals("cards/" + id + "/")) throw new XmlException(path + ": the scene's root has no metadata/hz (written by HyperZebra?)");
				for (GodotText.Section k : nodes) {
					if (!".".equals(k.attr("parent")) || !"Background".equals(k.attr("name")) || !(k.attrs.get("instance") instanceof GodotText.Call c)) continue;
					java.util.regex.Matcher bm = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(GodotExport.STACK) + "backgrounds/(\\d+)/background\\.tscn")
						.matcher(String.valueOf(ext.get(c.first())));
					if (bm.matches()) b = Integer.parseInt(bm.group(1));
				}
				if (b == 0) throw new XmlException(path + ": a card added in Godot needs its Background node (an instance of a background's scene)");
				layerFile = "cards/" + id + "/card.xml";
				own = "<card>\n\t<id>" + id + "</id>\n\t<bitmap></bitmap>\n\t<background>" + b + "</background>\n</card>";
				layerChanged = true;
				r.edits.add(where + ": a card added in Godot");
			}
			r.layerFiles.put(dir, layerFile);
			authorScript(r, s, ext, (bg ? "background " : "card ") + parseInt(leafOf(one(own, layerFile), "id")), ".");
			layer = one(own, layerFile);
			String name = str(s.props, "hz_name", "");
			if (hzProps(s, ext) && !name.equals(str(dict(s.props, "metadata/hz_base"), "name", ""))) {
				setLeaf(layer, "name", name);
				layerChanged = true;
				r.edits.add(where + ": name \"" + name + "\"");
			}
			if (!bg) {
				StackText.Node b = layer.child("background");
				if (b != null) try { bgId = Integer.parseInt(StackText.unescape(b.leaf()).trim()); } catch (NumberFormatException e) { /* none */ }
			}
		}
		if (layer == null) throw new XmlException(path + ": the scene has no root node");
		Map<String, BgPart> bgOf = bgParts.getOrDefault(bgId, Map.of());
		for (GodotText.Section s : nodes) {
			String parent = s.attr("parent");
			if (parent == null) continue;
			String nodeName = s.attr("name");
			if (parent.startsWith("Sprites/") && "TileMapLayer".equals(s.attr("type"))) {
				// a tile layer's cells as drawn in Godot's editor
				layerChanged |= tiles(r, layer, where, nodes, parent.substring("Sprites/".length()), s);
				continue;
			}
			if (parent.equals("Sprites") && s.props.containsKey("hz_id") && layer.child("sprites") != null) {
				// a sprite's node with the author's script
				StackText.Node k = find(layer.child("sprites"), "sprite", integer(s.props, "hz_id", 0), null);
				if (k != null) authorScript(r, s, ext, (bg ? "background " : "card ") + parseInt(leafOf(layer, "id")) + " sprite " + integer(s.props, "hz_id", 0), parent + "/" + nodeName);
				continue;
			}
			if (!parent.equals(".")) {
				// a value of a background's part on this card
				if (bg || !parent.equals("Background")) continue;
				BgPart p = bgOf.get(nodeName);
				if (p == null) continue;
				if (p.type.equals("field") && !p.shared && s.props.containsKey("text"))
					layerChanged |= cardText(r, layer, dir, where, "background", p.id, str(s.props, "text", ""));
				else if (p.type.equals("button") && s.props.containsKey("hilite"))
					layerChanged |= cardHilite(r, layer, where, p.id, bool(s.props, "hilite", false), p.hilite);
				continue;
			}
			if (s.attrs.containsKey("instance")) continue;
			if (s.props.containsKey("metadata/hz_panel")) {
				// a panel: its element stays in the layer's own text; its name and visibility as changed in Godot go there
				layerChanged |= panelBack(r, layer, where, s, ext, nodeName);
				continue;
			}
			String file = str(s.props, "metadata/hz_file", null), own = str(s.props, "metadata/hz", null);
			if (file == null || own == null) {
				if (str(s.props, "hz_name", null) != null || s.props.containsKey("hz_id"))
					r.issues.add(new GodotExport.Issue("kept", where, 0, "node \"" + nodeName + "\" was added in Godot: parts made in Godot come back in a later version"));
				continue;
			}
			StackText.Node x = one(own, file);
			String layerRef = (bg ? "background " : "card ") + parseInt(leafOf(layer, "id"));
			authorScript(r, s, ext, x.tag.equals("shape") ? layerRef + " shape " + parseInt(x.attr("id") == null ? "" : x.attr("id"))
				: layerRef + " " + StackText.unescape(leafOf(x, "type")).trim() + " " + parseInt(leafOf(x, "id")), nodeName);
			Map<String, Object> base = dict(s.props, "metadata/hz_base");
			boolean changed = false;
			// (a node whose script the author replaced with one of their own that is not HyperZebra's has none of its values)
			boolean hzOwn = hzProps(s, ext);
			String name = hzOwn ? str(s.props, "hz_name", "") : str(base, "name", "");
			if (!name.equals(str(base, "name", ""))) { changed = true; r.edits.add(file + ": name \"" + name + "\""); }
			boolean visible = bool(s.props, "visible", true);
			if (visible != bool(base, "visible", true)) { changed = true; r.edits.add(file + ": visible " + visible); }
			double[] was = rect(base.get("rect"));
			double[] now = {real(s.props, "offset_left", 0), real(s.props, "offset_top", 0), real(s.props, "offset_right", 0), real(s.props, "offset_bottom", 0)};
			boolean moved = was != null && !java.util.Arrays.equals(was, now);
			if (moved) { changed = true; r.edits.add(file + ": rect " + num(now[0]) + "," + num(now[1]) + "," + num(now[2]) + "," + num(now[3])); }
			if (x.tag.equals("shape")) {
				if (changed) {
					if (!name.equals(str(base, "name", ""))) x.setAttr("name", escapeAttr(name));
					if (visible != bool(base, "visible", true)) x.setAttr("visible", Boolean.toString(visible));
					if (moved) {
						x.setAttr("x", shapeNumber(now[0])); x.setAttr("y", shapeNumber(now[1]));
						x.setAttr("width", shapeNumber(now[2] - now[0])); x.setAttr("height", shapeNumber(now[3] - now[1]));
					}
				}
			} else {
				String type = StackText.unescape(leafOf(x, "type")).trim();
				int id = parseInt(leafOf(x, "id"));
				if (changed) {
					if (!name.equals(str(base, "name", ""))) setLeaf(x, "name", name);
					if (visible != bool(base, "visible", true)) setBool(x, "visible", visible);
					if (moved) {
						StackText.Node rc = x.child("rect");
						if (rc == null) { rc = one("<rect><left>0</left><top>0</top><right>0</right><bottom>0</bottom></rect>", file); insert(x, rc); }
						setLeaf(rc, "left", Long.toString(Math.round(now[0]))); setLeaf(rc, "top", Long.toString(Math.round(now[1])));
						setLeaf(rc, "right", Long.toString(Math.round(now[2]))); setLeaf(rc, "bottom", Long.toString(Math.round(now[3])));
					}
				}
				if (!hzOwn) {
					// (its own values not known: as they were)
				} else if (type.equals("button")) {
					boolean hilite = bool(s.props, "hilite", false);
					if (hilite != bool(base, "hilite", false)) { setBool(x, "highlight", hilite); changed = true; r.edits.add(file + ": hilite " + hilite); }
					if (bg) mine.put(nodeName, new BgPart("button", id, false, "", hilite));
				} else if (type.equals("field")) {
					boolean shared = bool(s.props, "shared_text", false);
					String t = str(s.props, "text", "");
					if (bg) mine.put(nodeName, new BgPart("field", id, shared, t, false));
					if (!bg || shared) layerChanged |= cardText(r, layer, dir, where, bg ? "background" : "card", id, t);
				}
			}
			if (changed) r.text.put(file, out(x));
			else r.text.put(file, own.getBytes(StandardCharsets.UTF_8));
		}
		if (bg) {
			try { bgParts.put(Integer.parseInt(StackText.unescape(leafOf(layer, "id")).trim()), mine); } catch (NumberFormatException e) { /* no id */ }
		}
		// the layer's own file last: the texts may have changed it
		r.text.put(layerFile, layerChanged ? out(layer) : str(rootProps(nodes), "metadata/hz", "").getBytes(StandardCharsets.UTF_8));
	}

	static Map<String, Object> rootProps(List<GodotText.Section> nodes) {
		for (GodotText.Section s : nodes) if (!s.attrs.containsKey("parent")) return s.props;
		return Map.of();
	}

	/**
	 * A field's text on a card or background (layerName: the layer the field is on). In its .txt file when the text form
	 * has one, else in the content element of the layer's own file. True when that file changed.
	 */
	static boolean cardText(Result r, StackText.Node layer, String dir, String where, String layerName, int id, String t) throws XmlException {
		StackText.Node c = content(layer, layerName, id);
		StackText.Node te = c == null ? null : c.child("text");
		String file = te == null ? null : te.attr(StackText.FILE_ATTR);
		if (file != null) {
			String path = dir + StackText.unescape(file);
			byte[] b = (t + "\n").getBytes(StandardCharsets.UTF_8);
			byte[] old = r.text.get(path);
			if (old == null || !java.util.Arrays.equals(old, b)) r.text.put(path, b);
			return false;
		}
		String was = te == null ? "" : StackText.unescape(te.leaf());
		if (was.equals(t)) return false;
		r.edits.add(where + ": text of " + layerName + " field " + id);
		if (c == null) {
			c = one("<content>\n<layer>" + layerName + "</layer>\n<id>" + id + "</id>\n<text></text>\n</content>", where);
			insert(layer, c);
			te = c.child("text");
		} else if (te == null) {
			te = one("<text></text>", where);
			c.kids.add(te);
			c.touched = true;
		}
		te.kids.clear();
		te.kids.add(StackText.escape(t));
		te.empty = false;
		te.startRaw = null;
		return true;
	}

	/**
	 * The cells of a tile layer (its HZTileLayer node owner in the scene's Sprites) from its TileMapLayer child as Godot's
	 * editor left it, into the tilelayer element of the layer's own file (as OTileLayer.writeXML writes them). A cell right of
	 * or below the layer makes it larger; one left of or above it is left out (reported). True when the cells changed.
	 */
	static boolean tiles(Result r, StackText.Node layer, String where, List<GodotText.Section> nodes, String owner, GodotText.Section map) throws XmlException {
		GodotText.Section l = null;
		for (GodotText.Section s : nodes) if ("Sprites".equals(s.attr("parent")) && owner.equals(s.attr("name"))) l = s;
		if (l == null) return false;
		int id = integer(l.props, "hz_id", 0), columns = integer(l.props, "atlas_columns", 0);
		if (columns <= 0) return false;
		StackText.Node sprites = layer.child("sprites"), k = null;
		if (sprites != null) for (StackText.Node e : sprites.elements())
			if (e.tag.equals("tilelayer") && parseInt(e.attr("id") == null ? "" : e.attr("id")) == id) k = e;
		if (k == null) {
			r.issues.add(new GodotExport.Issue("kept", where, 0, "the tiles of node \"" + owner + "\" are not taken: the stack has no tileLayer2D id " + id + " there"));
			return false;
		}
		String[] sz = StackText.unescape(k.attr("size") == null ? "0,0" : k.attr("size")).split(",");
		int c = 0, rw = 0;
		try { c = Math.max(0, Integer.parseInt(sz[0].trim())); rw = Math.max(0, Integer.parseInt(sz[sz.length - 1].trim())); } catch (NumberFormatException e) { }
		if ((long) c * rw > (1 << 24)) return false;
		int[] was = GodotExport.cellsOf(k, c, rw);
		List<int[]> got = mapCells(map.props.get("tile_map_data"), columns);
		int nc = c, nr = rw, outside = 0;
		for (int[] g : got) {
			if (g[0] < 0 || g[1] < 0) { outside++; continue; }
			nc = Math.max(nc, g[0] + 1);
			nr = Math.max(nr, g[1] + 1);
		}
		if (outside > 0) r.issues.add(new GodotExport.Issue("kept", where, 0, outside + " tile(s) of tileLayer2D id " + id + " drawn left of or above the layer are left out"));
		if ((long) nc * nr > (1 << 24)) {
			r.issues.add(new GodotExport.Issue("kept", where, 0, "the tiles of tileLayer2D id " + id + " drawn in Godot are not taken: the layer would have more than 16777216 cells"));
			return false;
		}
		int[] now = new int[nc * nr];
		for (int[] g : got) if (g[0] >= 0 && g[1] >= 0) now[g[1] * nc + g[0]] = g[2];
		if (nc == c && nr == rw && java.util.Arrays.equals(was, now)) return false;
		StringBuilder t = new StringBuilder("\n");
		for (int y = 0; y < nr; y++) {
			for (int x = 0; x < nc; x++) { if (x > 0) t.append(','); t.append(Integer.toUnsignedString(now[y * nc + x])); }
			t.append('\n');
		}
		if (nc != c || nr != rw) k.setAttr("size", nc + "," + nr);
		StackText.Node ce = k.child("cells");
		if (ce == null) { ce = one("<cells></cells>", where); k.kids.add(0, ce); }
		ce.kids.clear();
		ce.kids.add(StackText.escape(t.toString()));
		ce.empty = false;
		ce.startRaw = null;
		relayout(k);
		r.edits.add(where + ": tiles of tileLayer2D id " + id + (nc != c || nr != rw ? " (now " + nc + "," + nr + ")" : ""));
		return true;
	}

	/**
	 * A TileMapLayer's tile_map_data (Godot 4.3: format 0, then 12 bytes a cell, little endian; written as numbers or as
	 * Base64) as {column, row, tile value}: tile n at atlas ((n-1) % columns, (n-1) / columns), FLIP_H/FLIP_V/TRANSPOSE as
	 * Tiled's flips (OTileLayer's top bits)
	 */
	static List<int[]> mapCells(Object data, int columns) {
		List<int[]> out = new ArrayList<>();
		if (!(data instanceof GodotText.Call call) || call.args.isEmpty()) return out;
		byte[] b;
		Object a = call.args.get(0);
		if (a instanceof String str) b = java.util.Base64.getMimeDecoder().decode(str);
		else { double[] v = call.numbers(); b = new byte[v.length]; for (int i = 0; i < v.length; i++) b[i] = (byte) v[i]; }
		if (b.length < 2 || (b[0] | b[1]) != 0) return out;
		for (int at = 2; at + 12 <= b.length; at += 12) {
			int x = (short) (b[at] & 0xff | (b[at + 1] & 0xff) << 8), y = (short) (b[at + 2] & 0xff | (b[at + 3] & 0xff) << 8);
			int src = u16(b, at + 4), ax = u16(b, at + 6), ay = u16(b, at + 8), alt = u16(b, at + 10);
			if (src == 0xffff) continue;
			int v = ay * columns + ax + 1;
			if ((alt & (1 << 12)) != 0) v |= 0x80000000;
			if ((alt & (1 << 13)) != 0) v |= 0x40000000;
			if ((alt & (1 << 14)) != 0) v |= 0x20000000;
			out.add(new int[] {x, y, v});
		}
		return out;
	}

	static int u16(byte[] b, int at) { return b[at] & 0xff | (b[at + 1] & 0xff) << 8; }

	/** A background button's highlight on a card (its content element) */
	static boolean cardHilite(Result r, StackText.Node layer, String where, int id, boolean hilite, boolean bgHilite) throws XmlException {
		StackText.Node c = content(layer, "background", id);
		StackText.Node h = c == null ? null : c.child("highlight");
		boolean was = h == null ? bgHilite : isTrue(h);
		if (was == hilite) return false;
		r.edits.add(where + ": hilite of background button " + id);
		if (c == null) {
			c = one("<content>\n<layer>background</layer>\n<id>" + id + "</id>\n</content>", where);
			insert(layer, c);
		}
		setBool(c, "highlight", hilite);
		return true;
	}

	/** The content element of a layer's own file for a part (its layer: card or background) */
	static StackText.Node content(StackText.Node layer, String layerName, int id) {
		String def = layer.tag.equals("background") ? "background" : "card";
		for (StackText.Node c : layer.elements()) {
			if (!c.tag.equals("content")) continue;
			StackText.Node l = c.child("layer");
			String ln = l == null ? def : StackText.unescape(l.leaf()).trim();
			if (ln.equals(layerName) && parseInt(leafOf(c, "id")) == id) return c;
		}
		return null;
	}

	// ------------------------------------------------------------------------------------------------ the XML of one file

	static StackText.Node one(String xml, String where) throws XmlException {
		List<StackText.Node> l = StackText.parse(xml);
		if (l.size() != 1) throw new XmlException(where + ": not one element");
		return l.get(0);
	}

	static byte[] out(StackText.Node n) {
		StringBuilder b = new StringBuilder();
		StackText.write(b, n, 0, true);
		return b.append('\n').toString().getBytes(StandardCharsets.UTF_8);
	}

	static String leafOf(StackText.Node n, String tag) {
		StackText.Node c = n.child(tag);
		return c == null ? "" : c.leaf();
	}

	static int parseInt(String s) {
		try { return Integer.parseInt(StackText.unescape(s).trim()); } catch (NumberFormatException e) { return Integer.MIN_VALUE; }
	}

	static boolean isTrue(StackText.Node n) {
		for (StackText.Node k : n.elements()) { if (k.tag.equals("true")) return true; if (k.tag.equals("false")) return false; }
		return n.leaf().trim().equalsIgnoreCase("true");
	}

	/** The order HyperZebra writes these elements in (OButton/OField/OCard/OBackground.writeXML), where a new one goes */
	static final List<String> PART_ORDER = List.of("id", "type", "visible", "enabled", "dontWrap", "dontSearch", "sharedText",
		"fixedLineHeight", "autoTab", "lockText", "rect", "style", "autoSelect", "showLines", "wideMargins", "multipleLines",
		"showName", "label", "highlight", "autoHighlight", "sharedHighlight", "family", "name", "panel", "behavior", "script");
	static final List<String> LAYER_ORDER = List.of("id", "bitmap", "cantDelete", "showPict", "dontSearch", "marked", "background",
		"touchControls", "content", "name", "script");
	static final List<String> CONTENT_ORDER = List.of("id", "layer", "text", "stylerun", "highlight");

	/** A new child goes where HyperZebra writes it: before the first one written after it (else before the script, or at the end) */
	static void insert(StackText.Node parent, StackText.Node child) {
		List<String> order = parent.tag.equals("part") ? PART_ORDER : parent.tag.equals("content") ? CONTENT_ORDER
			: parent.tag.equals("card") || parent.tag.equals("background") ? LAYER_ORDER : List.of("script");
		int rank = order.indexOf(child.tag);
		if (rank < 0) rank = order.indexOf("script");
		int at = parent.kids.size();
		for (int i = 0; i < parent.kids.size(); i++) {
			Object k = parent.kids.get(i);
			if (!(k instanceof StackText.Node)) continue;
			int r = order.indexOf(((StackText.Node) k).tag);
			if (rank >= 0 && r > rank) { at = i; break; }
		}
		parent.kids.add(at, child);
		parent.touched = true;
	}

	static void setLeaf(StackText.Node parent, String tag, String value) throws XmlException {
		StackText.Node c = parent.child(tag);
		if (c == null) { insert(parent, one("<" + tag + ">" + StackText.escape(value) + "</" + tag + ">", tag)); return; }
		c.kids.clear();
		c.kids.add(StackText.escape(value));
		c.empty = false;
	}

	static void setBool(StackText.Node parent, String tag, boolean value) throws XmlException {
		StackText.Node b = one("<" + tag + "> <" + value + " /> </" + tag + ">", tag);
		for (int i = 0; i < parent.kids.size(); i++) {
			Object k = parent.kids.get(i);
			if (k instanceof StackText.Node && ((StackText.Node) k).tag.equals(tag)) { parent.kids.set(i, b); return; }
		}
		insert(parent, b);
	}

	static String escapeAttr(String s) { return StackText.escape(s).replace("\"", "&quot;"); }

	static String num(double d) { return GodotTextWriter.num(d); }

	/** A shape's coordinate as HyperZebra writes it (a whole number without .0) */
	static String shapeNumber(double d) { return GodotTextWriter.num(d); }

	// ------------------------------------------------------------------------------------------------ into the stack it came from

	/** The project put into the stack it was exported from (merge) */
	static final class Merge {
		/** The merged text form's files and the stack's other files (empty while there are conflicts) */
		final TreeMap<String, byte[]> text = new TreeMap<>(), others = new TreeMap<>();
		/** Text-form paths (other files as files/…): changed in Godot only, in the stack only, in both (and how each was decided) */
		final List<String> fromGodot = new ArrayList<>(), fromStack = new ArrayList<>(), conflicts = new ArrayList<>(), decided = new ArrayList<>();
		final List<GodotExport.Issue> issues = new ArrayList<>();
		/** The record has no objects (exported before G5): what changed where is not known, every difference is a conflict */
		boolean older;
		byte[] xml;
		StackFiles.Source stack;
	}

	/**
	 * The project's changes put into the stack it was exported from as the stack is now (GODOT-INTEROP-SPEC-ja.md §9.1 2).
	 * Every object (a text-form file: the stack, a card, a part, a script, a text…) and every other file of the stack is
	 * seen three ways: as it was exported (the record's digests), as Godot has it now (read), as the stack has it now.
	 * Changed on one side only: that side's. Changed on both sides, not the same: a conflict, which take decides (path →
	 * "godot" or "stack"; null: not decided). While a conflict is not decided nothing is put together (xml stays null).
	 */
	static Merge merge(Result g, File folder, File stackFile, java.util.function.Function<String, String> take) throws IOException, XmlException, StackFiles.NotAStack {
		String json = Files.readString(new File(folder.getAbsoluteFile(), GodotExport.RECORD).toPath(), StandardCharsets.UTF_8);
		Map<String, String> objects = GodotExport.objectsIn(json), written = GodotExport.writtenIn(json);
		Merge m = new Merge();
		m.older = objects.isEmpty();
		if (m.older) m.issues.add(new GodotExport.Issue("conflict", "stack", 0, "The project was exported by an older HyperZebra: what was changed where is not known, every difference is a conflict (export the stack again before changing it in Godot)"));
		StackFiles.Source src = new StackFiles.Source(stackFile);
		m.stack = src;
		byte[] xml = GodotExport.current(StackFiles.openable(src.xml()));
		LinkedHashMap<String, byte[]> st = StackText.split(xml);
		LinkedHashMap<String, byte[]> so = src.otherFiles();
		HashMap<String, String> baseFiles = new HashMap<>();
		for (Map.Entry<String, String> e : written.entrySet())
			if (e.getKey().startsWith(GodotExport.FILES)) baseFiles.put(e.getKey().substring(GodotExport.FILES.length()), e.getValue());
		// (the author's files the export put back: in the stack's godot/)
		for (Map.Entry<String, String> e : GodotExport.keptIn(json).entrySet()) baseFiles.put(GodotKept.FOLDER + e.getKey(), written.getOrDefault(e.getKey(), e.getValue()));
		three(g.text, st, objects, "", m.text, m, take);
		three(g.others, so, baseFiles, "files/", m.others, m, take);
		if (!m.conflicts.isEmpty()) { m.text.clear(); m.others.clear(); return m; }
		java.util.LinkedHashSet<String> used = new java.util.LinkedHashSet<>();
		m.xml = StackText.assemble(p -> m.text.get(p), StackText.table(), used);
		for (String p : m.text.keySet())
			if (!used.contains(p) && !p.equals(StackText.MARKER)) m.issues.add(new GodotExport.Issue("kept", p, 0, "left out: what held it is gone on the other side"));
		return m;
	}

	/** One set of files merged (see merge): godot, stack, base digests → into */
	static void three(Map<String, byte[]> godot, Map<String, byte[]> stack, Map<String, String> base, String prefix, TreeMap<String, byte[]> into, Merge m,
			java.util.function.Function<String, String> take) {
		java.util.TreeSet<String> all = new java.util.TreeSet<>(godot.keySet());
		all.addAll(stack.keySet());
		all.addAll(base.keySet());
		for (String p : all) {
			byte[] gv = godot.get(p), sv = stack.get(p);
			String gd = gv == null ? null : GodotExport.digest(gv), sd = sv == null ? null : GodotExport.digest(sv), b = base.get(p);
			if (java.util.Objects.equals(gd, sd)) { if (gv != null) into.put(p, gv); continue; }
			if (!m.older && java.util.Objects.equals(gd, b)) { if (sv != null) into.put(p, sv); m.fromStack.add(prefix + p); continue; }
			if (!m.older && java.util.Objects.equals(sd, b)) { if (gv != null) into.put(p, gv); m.fromGodot.add(prefix + p); continue; }
			String how = take == null ? null : take.apply(prefix + p);
			if ("godot".equals(how)) { if (gv != null) into.put(p, gv); m.decided.add(prefix + p + "\tgodot"); }
			else if ("stack".equals(how)) { if (sv != null) into.put(p, sv); m.decided.add(prefix + p + "\tstack"); }
			else m.conflicts.add(prefix + p + (gv == null ? "\tremoved in Godot, changed in the stack" : sv == null ? "\tchanged in Godot, removed in the stack" : "\tchanged in Godot and in the stack"));
		}
	}

	/**
	 * A merge written into the stack it was made with (merge), in its own form: a stack file replaced at once (written
	 * beside it, then moved over it), a text-form folder's changed files written and its gone ones removed, an older .hzb
	 * folder's _stack.xml and files
	 */
	static void writeInto(Merge m, String stackName) throws IOException, XmlException {
		if (m.xml == null) throw new IOException("the merge has conflicts: nothing written");
		StackFiles.Source src = m.stack;
		File t = src.path;
		if (src.zip) {
			Result r = new Result();
			r.stackName = stackName;
			r.others.putAll(m.others);
			r.xml = m.xml;
			write(r, t, true);
			return;
		}
		HashSet<String> keep = new HashSet<>();
		if (src.textForm) {
			LinkedHashMap<String, byte[]> files = StackText.split(m.xml);
			List<String> before = StackText.paths(src::read);
			for (Map.Entry<String, byte[]> e : files.entrySet()) {
				keep.add(e.getKey());
				if (e.getKey().equals(StackText.MARKER)) continue;
				byte[] old = src.read(e.getKey());
				if (old == null || !java.util.Arrays.equals(old, e.getValue())) StackFiles.write(t, e.getKey(), e.getValue());
			}
			for (String p : before) if (!keep.contains(p)) Files.deleteIfExists(new File(t, p.replace('/', File.separatorChar)).toPath());
		} else {
			keep.add("_stack.xml");
			Files.write(new File(t, "_stack.xml").toPath(), m.xml);
		}
		LinkedHashMap<String, byte[]> otherBefore = src.otherFiles();
		for (Map.Entry<String, byte[]> e : m.others.entrySet()) {
			byte[] old = otherBefore.get(e.getKey());
			if (old == null || !java.util.Arrays.equals(old, e.getValue())) StackFiles.write(t, e.getKey(), e.getValue());
		}
		for (String p : otherBefore.keySet()) if (!m.others.containsKey(p)) Files.deleteIfExists(new File(t, p.replace('/', File.separatorChar)).toPath());
	}

	/**
	 * After a merge went into the stack: the project's record moved on to what Godot has now, so that the next merge sees
	 * only what Godot changes from here (each object's digest as Godot has it, every recorded file as it is now) and the
	 * next export writes over the scenes Godot saved without calling them changed in Godot. What the merge took from the
	 * stack is still the stack's: the next export brings it into the project.
	 */
	static void taken(Result g, File folder) throws IOException {
		File dir = folder.getAbsoluteFile();
		File record = new File(dir, GodotExport.RECORD);
		String json = Files.readString(record.toPath(), StandardCharsets.UTF_8);
		TreeMap<String, String> written = new TreeMap<>(), objects = new TreeMap<>();
		Map<String, String> before = GodotExport.writtenIn(json);
		for (String p : before.keySet()) {
			File f = new File(dir, p);
			if (!f.isFile() || p.equals(GodotExport.RECORD)) continue;
			if (g.handEdited.contains(p)) {
				// (a generated script changed by hand: still changed in Godot for the next export, and a copy kept)
				written.put(p, before.get(p));
				File copy = new File(dir, CONFLICTS + p);
				Files.createDirectories(copy.getParentFile().toPath());
				Files.copy(f.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				continue;
			}
			written.put(p, GodotExport.digest(Files.readAllBytes(f.toPath())));
		}
		for (Map.Entry<String, byte[]> e : g.text.entrySet()) objects.put(e.getKey(), GodotExport.digest(e.getValue()));
		TreeMap<String, String> kept = new TreeMap<>();
		for (String p : GodotExport.keptIn(json).keySet()) if (written.containsKey(p)) kept.put(p, written.get(p));
		byte[] b = GodotExport.recordWith(json, written, objects, kept).getBytes(StandardCharsets.UTF_8);
		File tmp = new File(record.getParentFile(), record.getName() + ".hz-tmp");
		Files.write(tmp.toPath(), b);
		Files.move(tmp.toPath(), record.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
	}

	// ------------------------------------------------------------------------------------------------ writing the stack

	/** The stack as a stack file (.hzb ZIP); an existing one replaced only when replace */
	static void write(Result r, File target, boolean replace) throws IOException {
		File t = target.getAbsoluteFile();
		if (t.exists() && !replace) throw new IOException(t + " exists already");
		if (t.isDirectory()) throw new IOException(t + " is a folder");
		if (t.getParentFile() != null) t.getParentFile().mkdirs();
		Path staging = Files.createTempDirectory(t.getParentFile().toPath(), ".hz-godot-");
		try {
			File folder = staging.resolve((r.stackName == null || r.stackName.isEmpty() ? "Stack" : r.stackName.replace('/', '_')) + ".hzb").toFile();
			folder.mkdirs();
			for (Map.Entry<String, byte[]> e : r.others.entrySet()) StackFiles.write(folder, e.getKey(), e.getValue());
			Files.write(new File(folder, "_stack.xml").toPath(), r.xml);
			StackBundle.packFolder(folder, t);
		} finally {
			CliSession.deleteTree(staging);
		}
	}
}
