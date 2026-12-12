import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The author's Godot files a stack keeps for them (預かり物, GODOT-INTEROP-SPEC-ja.md §9.3, §12): GDScript, C#, shaders,
 * autoloads, add-ons and other files of a Godot project HyperZebra does not use. Their bytes are in the stack's folder
 * godot/ as they were (only the author's own: someone else's code is named, not kept, ENGINE-ASSETS-SPEC-ja.md §7.5);
 * which file it is and which object's node it was on is the stack's {@code <godotKept>} element:
 * <pre>
 *   &lt;godotKept&gt;
 *     &lt;file path="ui/title.gd" node="card 3001" nodePath="."/&gt;
 *     &lt;file path="game/global.gd" autoload="Global"/&gt;
 *     &lt;file path="addons/other/plugin.gd" own="false"/&gt;
 *   &lt;/godotKept&gt;
 * </pre>
 * An addition an older HyperZebra keeps without knowing it (XmlKeep; its files are files of the stack it does not know).
 * HyperZebra does not run any of it. Exporting for Godot again puts each file back where it was and puts a script back on
 * the node made for its object when that is still a node it can be on (one that extends the script HyperZebra makes for
 * the object); else the node names it (metadata/godot_script) and the report says so.
 */
final class GodotKept {
	private GodotKept() {}

	/** The stack's folder the kept files are in */
	static final String FOLDER = "godot/";
	static final String ELEMENT = "godotKept";

	/** One kept file, or one node a kept script was on (a script on two nodes: two entries of one path) */
	static final class Entry {
		/** Where it is in the Godot project (no res://) */
		final String path;
		/** The object whose node it was on (stack, card 3001, background 2000, card 3001 button 1, card 3001 sprite 2…); "" none */
		final String node;
		/** That node's path in its scene as it was ("." the scene's root); "" none */
		final String nodePath;
		/** Its bytes are kept (the author's own); false: only its name */
		final boolean own;
		/** The name it was an autoload by in the project (project.godot's [autoload]); "" not one */
		String autoload = "";
		/** The element it was read from (written back as it was, with what a later HyperZebra put on it); null: a new one */
		StackText.Node from;
		Entry(String path, String node, String nodePath, boolean own) { this.path = path; this.node = node == null ? "" : node; this.nodePath = nodePath == null ? "" : nodePath; this.own = own; }
		/** Which file on which node: two entries of one key are the same */
		String key() { return path + "\t" + node + "\t" + nodePath + "\t" + own + "\t" + autoload; }
		@Override public String toString() { return path + (node.isEmpty() ? "" : " on " + node) + (own ? "" : " (name only)"); }
	}

	/** Files of a project that are never kept: HyperZebra's own, Godot's caches, the export draft it writes itself */
	static boolean never(String path) {
		String p = path.toLowerCase(Locale.ROOT);
		return p.startsWith(".godot/") || p.startsWith("hz/") || p.startsWith(GodotExport.ADDON) || p.startsWith(GodotExport.STACK)
			|| p.equals("project.godot") || p.equals("export_presets.cfg") || p.startsWith(".") || p.contains("/.") || p.endsWith(".tmp");
	}

	/** The entries of a stack element (null: none) */
	static List<Entry> read(StackText.Node stack) {
		List<Entry> out = new ArrayList<>();
		StackText.Node k = stack == null ? null : stack.child(ELEMENT);
		if (k == null) return out;
		for (StackText.Node f : k.elements()) {
			if (!f.tag.equals("file")) continue;
			String path = attr(f, "path");
			if (path.isEmpty() || !StackFiles.safe(path) || never(path)) continue;
			Entry e = new Entry(path, attr(f, "node"), attr(f, "nodePath"), !"false".equals(attr(f, "own")));
			e.autoload = attr(f, "autoload");
			e.from = f;
			out.add(e);
		}
		return out;
	}

	static String attr(StackText.Node n, String name) {
		String v = n.attr(name);
		return v == null ? "" : StackText.unescape(v);
	}

	/** The element for entries (in the order given) */
	static String xml(List<Entry> entries) {
		StringBuilder b = new StringBuilder("<" + ELEMENT + ">\n");
		for (Entry e : entries) {
			b.append("<file path=\"").append(GodotReturn.escapeAttr(e.path)).append('"');
			if (!e.node.isEmpty()) b.append(" node=\"").append(GodotReturn.escapeAttr(e.node)).append('"');
			if (!e.nodePath.isEmpty()) b.append(" nodePath=\"").append(GodotReturn.escapeAttr(e.nodePath)).append('"');
			if (!e.own) b.append(" own=\"false\"");
			if (!e.autoload.isEmpty()) b.append(" autoload=\"").append(GodotReturn.escapeAttr(e.autoload)).append('"');
			b.append("></file>\n");
		}
		return b.append("</" + ELEMENT + ">").toString();
	}

	/**
	 * The stack element of a text-form root file (stack.xml) with its godotKept made those entries (none: removed); an entry
	 * read from the element is written as it was, and what else a later HyperZebra put in the element stays. The file's new
	 * bytes, or the same array when nothing changed
	 */
	static byte[] into(byte[] rootFile, List<Entry> entries) throws XmlException {
		StackText.Node top = GodotReturn.one(new String(rootFile, StandardCharsets.UTF_8), StackText.ROOT_FILE);
		StackText.Node stack = top.child("stack");
		if (stack == null) throw new XmlException(StackText.ROOT_FILE + " has no stack element");
		StackText.Node old = stack.child(ELEMENT);
		List<StackText.Node> want = new ArrayList<>(), others = new ArrayList<>(), had = new ArrayList<>();
		if (old != null) for (StackText.Node f : old.elements()) (f.tag.equals("file") ? had : others).add(f);
		for (Entry e : entries) {
			StackText.Node f = null;
			if (e.from != null) for (StackText.Node h : had) if (h.tag.equals(e.from.tag) && StackText.text(h).equals(StackText.text(e.from))) { f = h; break; }
			want.add(f != null ? f : GodotReturn.one(xml(List.of(e)), ELEMENT).elements().get(0));
		}
		// (unchanged: every entry the element had, in its order, none new; a file element that is no entry here stays
		// only when it was not one read: one HyperZebra did not take, kept as it was)
		List<StackText.Node> kept = new ArrayList<>();
		for (StackText.Node h : had) if (want.contains(h)) kept.add(h);
		if (old != null && want.equals(kept) && kept.size() == had.size()) return rootFile;
		if (old == null && want.isEmpty()) return rootFile;
		if (want.isEmpty() && others.isEmpty()) {
			stack.kids.remove(old);
			stack.touched = true;
			return GodotReturn.out(top);
		}
		StackText.Node k = old != null ? old : new StackText.Node(ELEMENT);
		k.kids.clear();
		for (StackText.Node o : others) { k.kids.add("\n"); k.kids.add(o); }
		for (StackText.Node f : want) { k.kids.add("\n"); k.kids.add(f); }
		k.kids.add("\n");
		GodotReturn.relayout(k);
		k.touched = true;
		if (old == null) {
			stack.kids.add(GodotReturn.one(StackText.text(k), ELEMENT));
		}
		stack.touched = true;
		return GodotReturn.out(top);
	}

	/** The class a runtime script names itself (hz_tile_layer.gd → HZTileLayer) */
	static String runtimeClass(String file) {
		String n = file.substring(file.lastIndexOf('/') + 1);
		if (n.endsWith(".gd")) n = n.substring(0, n.length() - 3);
		if (!n.startsWith("hz_")) return "";
		StringBuilder b = new StringBuilder("HZ");
		for (String w : n.substring(3).split("_")) if (!w.isEmpty()) b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
		String c = b.toString();
		return c.equals("HZNode3d") ? "HZNode3D" : c.equals("HZWorld3d") ? "HZWorld3D" : c.equals("HZPictureLayer2d") ? "HZPictureLayer2D" : c;
	}

	/** What a GDScript extends (its first extends line): a quoted path without res://, or a class name; "" none */
	static String extendsOf(byte[] gd) {
		for (String line : new String(gd, StandardCharsets.UTF_8).split("\r?\n")) {
			String t = line.strip();
			if (t.isEmpty() || t.startsWith("#") || t.startsWith("@") || t.startsWith("class_name")) continue;
			if (!t.startsWith("extends")) return "";
			String w = t.substring(7).strip();
			int hash = w.indexOf('#');
			if (hash >= 0) w = w.substring(0, hash).strip();
			if (w.startsWith("\"") && w.endsWith("\"") && w.length() > 1) {
				w = w.substring(1, w.length() - 1);
				return w.startsWith("res://") ? w.substring(6) : w;
			}
			return w;
		}
		return "";
	}

	/**
	 * Whether a kept script can be on the node HyperZebra makes with hzScript (res://…): it extends that script (its path),
	 * or the runtime class when the node has the runtime's own script
	 */
	static boolean fits(byte[] gd, String hzScript) {
		String ext = extendsOf(gd), mine = hzScript.startsWith("res://") ? hzScript.substring(6) : hzScript;
		if (ext.isEmpty()) return false;
		if (ext.equals(mine)) return true;
		return mine.startsWith(GodotExport.ADDON) && ext.equals(runtimeClass(mine));
	}

	/**
	 * The autoloads of a project.godot: name → path without res:// (a scene or a script), in their order; HyperZebra's (HZ)
	 * and ones not in res:// left out. "*" (a global name) is not told apart: every one is put back as one.
	 */
	static java.util.LinkedHashMap<String, String> autoloads(String projectGodot) {
		java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<>();
		boolean in = false;
		for (String line : projectGodot.split("\r?\n")) {
			String t = line.strip();
			if (t.startsWith("[")) { in = t.equals("[autoload]"); continue; }
			if (!in || t.isEmpty() || t.startsWith(";")) continue;
			int eq = t.indexOf('=');
			if (eq <= 0) continue;
			String name = t.substring(0, eq).strip(), v = t.substring(eq + 1).strip();
			if (v.length() < 2 || !v.startsWith("\"") || !v.endsWith("\"")) continue;
			v = v.substring(1, v.length() - 1);
			if (v.startsWith("*")) v = v.substring(1);
			if (!v.startsWith("res://") || name.equals("HZ")) continue;
			out.put(name, v.substring(6));
		}
		return out;
	}

	/** The entries by the object they were on */
	static Map<String, List<Entry>> byNode(List<Entry> entries) {
		Map<String, List<Entry>> out = new java.util.HashMap<>();
		for (Entry e : entries) if (!e.node.isEmpty()) out.computeIfAbsent(e.node, k -> new ArrayList<>()).add(e);
		return out;
	}
}
