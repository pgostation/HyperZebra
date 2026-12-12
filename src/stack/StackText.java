import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The text form of a stack for git (GIT-TEXT-FORMAT-SPEC-ja.md): its _stack.xml split into small text files that merge
 * line by line, and put together again. It works on the XML text itself, not on the stack's objects: what StackXml writes
 * is split, and what is put together is XML the usual reader (XMLRead) reads.
 *
 * <ul>
 * <li>{@code stack.xml}: the stack element, and in the stack's order one {@code <hz-include file="…"/>} per background and
 *     card ({@code backgrounds/<id>/background.xml}, {@code cards/<id>/card.xml}), the fonts and styles
 *     ({@code fonts.xml}) and the resources ({@code resources.xml}).</li>
 * <li>A card or background file includes its buttons, fields and shapes ({@code button-3.xml}, {@code shape-1.xml}) where
 *     they stand, so the order of the parts is the order of those lines.</li>
 * <li>Scripts are {@code .hts} files and field texts {@code .txt} files: the text itself, no XML escapes, one line feed
 *     added at the end ({@code <script hz-file="card.hts"/>} in the XML).</li>
 * <li>An element the table of defaults ({@link StackTextDefaults}) has a value for is left out when it has that value;
 *     one that was not there at all is written as {@code <name hz-absent=""/>}. The counts of the stack
 *     ({@code cardCount}, {@code backgroundCount}, {@code firstBackgroundID}) are worked out again, and {@code modifyVersion}
 *     is this version's (what any save writes).</li>
 * <li>An element of more than four attributes has one attribute per line.</li>
 * </ul>
 *
 * What is put together equals {@link #canonical} of what was split (the same XML with only the whitespace between
 * elements laid out again): {@link #split} checks this itself and fails rather than give files that would not.
 */
final class StackText {
	private StackText() {}

	/** The file that tells a text-form stack folder (beside it: stack.xml) from the old one (_stack.xml) */
	static final String MARKER = "hzstack.txt";
	static final String MARKER_LINE = "hyperzebra-stack-text 1";
	static final String ROOT_FILE = "stack.xml";
	static final String INCLUDE = "hz-include";
	static final String FILE_ATTR = "hz-file";
	static final String ABSENT = "hz-absent";
	static final String ABSENT_ATTRS = "hz-absent-attributes";
	/** A 3D scene (scene3d element) kept as JSON: {@code <scene3d hz-json="world3d.json"/>} (3D-BASIC-SPEC-ja.md §6.1) */
	static final String JSON_ATTR = "hz-json";
	private static final String PROLOG = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n";
	/** an element with this many attributes or more has one attribute per line */
	private static final int ATTRS_PER_LINE = 5;
	/** the elements of the stack element worked out from the rest */
	private static final String[] DERIVED = {"backgroundCount", "firstBackgroundID", "cardCount", "modifyVersion"};

	/** The files of a text-form stack, by '/'-separated path inside it (null: no such file). */
	interface Files { byte[] read(String path) throws IOException; }

	// ------------------------------------------------------------------------------------------------ the tree

	/** An element: its attributes as written (values still escaped), its children (Node, or a String of raw text). */
	static final class Node {
		final String tag;
		final ArrayList<String[]> attrs = new ArrayList<>();
		final ArrayList<Object> kids = new ArrayList<>();
		/** the start tag as it was in the text (null: made or changed here) */
		String startRaw;
		/** what was between the start and end tag (null: an empty element) */
		String contentRaw;
		boolean empty;
		/** the children were changed: laid out one per line */
		boolean touched;
		/** the length of the element's text where it was read */
		int span;
		/** (split) the name shown beside its include, the layer of a content element */
		String hintName, hintLayer;

		Node(String tag) { this.tag = tag; }

		String attr(String name) {
			for (String[] a : attrs) if (a[0].equals(name)) return a[1];
			return null;
		}
		void removeAttr(String name) {
			if (attrs.removeIf(a -> a[0].equals(name))) startRaw = null;
		}
		void setAttr(String name, String value) {
			for (String[] a : attrs) if (a[0].equals(name)) { a[1] = value; startRaw = null; return; }
			attrs.add(new String[] {name, value});
			startRaw = null;
		}
		boolean hasElements() {
			for (Object k : kids) if (k instanceof Node) return true;
			return false;
		}
		Node child(String name) {
			for (Object k : kids) if (k instanceof Node && ((Node) k).tag.equals(name)) return (Node) k;
			return null;
		}
		/** the raw text of an element without child elements */
		String leaf() {
			StringBuilder b = new StringBuilder();
			for (Object k : kids) if (k instanceof String) b.append((String) k);
			return b.toString();
		}
		List<Node> elements() {
			ArrayList<Node> out = new ArrayList<>();
			for (Object k : kids) if (k instanceof Node) out.add((Node) k);
			return out;
		}
		void touch() {
			touched = true;
			kids.removeIf(k -> k instanceof String);
		}
	}

	/** The elements of an XML text (a document or a run of elements), whitespace, the prolog and comments outside them left out. */
	static List<Node> parse(String s) throws XmlException {
		return new Parser(s).fragment();
	}

	private static final class Parser {
		final String s;
		final int n;
		int i;
		Parser(String s) { this.s = s; this.n = s.length(); }

		XmlException error(String what) {
			int line = 1;
			for (int j = 0; j < Math.min(i, n); j++) if (s.charAt(j) == '\n') line++;
			return new XmlException(what + " (line " + line + ")");
		}
		boolean ws(char c) { return c == ' ' || c == '\t' || c == '\n' || c == '\r'; }
		void skipWs() { while (i < n && ws(s.charAt(i))) i++; }
		int find(String what) throws XmlException {
			int at = s.indexOf(what, i);
			if (at < 0) throw error("no " + what);
			return at;
		}

		List<Node> fragment() throws XmlException {
			ArrayList<Node> out = new ArrayList<>();
			while (true) {
				skipWs();
				if (i >= n) return out;
				if (s.startsWith("<?", i)) { i = find("?>") + 2; continue; }
				if (s.startsWith("<!--", i)) { i = find("-->") + 3; continue; }
				if (s.startsWith("<!", i)) { i = find(">") + 1; continue; }
				if (s.charAt(i) != '<') throw error("text outside the elements");
				out.add(element());
			}
		}

		Node element() throws XmlException {
			int start = i;
			i++;
			int nameStart = i;
			while (i < n && !ws(s.charAt(i)) && s.charAt(i) != '/' && s.charAt(i) != '>') i++;
			if (i == nameStart) throw error("an element without a name");
			Node e = new Node(s.substring(nameStart, i));
			while (true) {
				skipWs();
				if (i >= n) throw error("the start tag of " + e.tag + " does not end");
				char c = s.charAt(i);
				if (c == '/') {
					if (!s.startsWith("/>", i)) throw error("a stray / in " + e.tag);
					i += 2;
					e.empty = true;
					break;
				}
				if (c == '>') { i++; break; }
				int an = i;
				while (i < n && s.charAt(i) != '=' && !ws(s.charAt(i))) i++;
				String name = s.substring(an, i);
				skipWs();
				if (i >= n || s.charAt(i) != '=') throw error("an attribute without a value in " + e.tag);
				i++;
				skipWs();
				char q = i < n ? s.charAt(i) : 0;
				if (q != '"' && q != '\'') throw error("an unquoted attribute in " + e.tag);
				int end = s.indexOf(q, i + 1);
				if (end < 0) throw error("an attribute value does not end");
				e.attrs.add(new String[] {name, s.substring(i + 1, end)});
				i = end + 1;
			}
			e.startRaw = s.substring(start, i);
			if (e.empty) { e.span = i - start; return e; }
			int contentStart = i;
			while (true) {
				int lt = s.indexOf('<', i);
				if (lt < 0) throw error(e.tag + " does not end");
				if (lt > i) e.kids.add(s.substring(i, lt));
				i = lt;
				if (s.startsWith("</", i)) {
					e.contentRaw = s.substring(contentStart, i);
					int gt = find(">");
					String name = s.substring(i + 2, gt).trim();
					if (!name.equals(e.tag)) throw error("</" + name + "> ends " + e.tag);
					i = gt + 1;
					e.span = i - start;
					return e;
				}
				int end;
				if (s.startsWith("<!--", i)) end = find("-->") + 3;
				else if (s.startsWith("<![CDATA[", i)) end = find("]]>") + 3;
				else if (s.startsWith("<?", i)) end = find("?>") + 2;
				else { e.kids.add(element()); continue; }
				e.kids.add(s.substring(i, end)); // kept as raw text: the element is then written as it was
				i = end;
			}
		}
	}

	// ------------------------------------------------------------------------------------------------ writing the tree

	private static boolean blank(String t) {
		for (int i = 0; i < t.length(); i++) {
			char c = t.charAt(i);
			if (c != ' ' && c != '\t' && c != '\n' && c != '\r') return false;
		}
		return true;
	}

	/** Children one per line: only whitespace between them, on more than one line (or changed here). */
	static boolean isContainer(Node n) {
		if (n.empty) return false;
		if (n.touched) return true;
		if (!n.hasElements()) return false;
		boolean lines = false;
		for (Object k : n.kids) {
			if (!(k instanceof String)) continue;
			String t = (String) k;
			if (!blank(t)) return false;
			if (t.indexOf('\n') >= 0) lines = true;
		}
		return lines;
	}

	/** Whether a node read from a file stands for an element whose children were laid out one per line (maybe none left). */
	private static boolean containerForm(Node n) {
		if (isContainer(n)) return true;
		if (n.empty || n.hasElements()) return false;
		String t = n.leaf();
		return blank(t) && t.indexOf('\n') >= 0;
	}

	private static void tabs(StringBuilder b, int depth) { for (int i = 0; i < depth; i++) b.append('\t'); }

	private static String joined(Node n) {
		StringBuilder b = new StringBuilder("<").append(n.tag);
		for (String[] a : n.attrs) b.append(' ').append(a[0]).append("=\"").append(a[1]).append('"');
		return b.append(n.empty ? "/>" : ">").toString();
	}

	private static String startTag(Node n, int depth, boolean textForm) {
		String joined = joined(n);
		boolean split = textForm && n.attrs.size() >= ATTRS_PER_LINE;
		if (n.startRaw != null && n.startRaw.indexOf('\n') < 0) {
			if (split && n.startRaw.equals(joined)) return lines(n, depth);
			return n.startRaw;
		}
		return split ? lines(n, depth) : joined;
	}

	private static String lines(Node n, int depth) {
		StringBuilder b = new StringBuilder("<").append(n.tag);
		for (String[] a : n.attrs) {
			b.append('\n');
			tabs(b, depth + 1);
			b.append(a[0]).append("=\"").append(a[1]).append('"');
		}
		return b.append(n.empty ? "/>" : ">").toString();
	}

	/** textForm: as in a text-form file (one attribute per line, an emptied container on two lines) */
	static void write(StringBuilder b, Node n, int depth, boolean textForm) {
		b.append(startTag(n, depth, textForm));
		if (n.empty) return;
		if (isContainer(n)) {
			for (Object k : n.kids) {
				if (!(k instanceof Node)) continue;
				b.append('\n');
				tabs(b, depth + 1);
				write(b, (Node) k, depth + 1, textForm);
			}
			if (n.hasElements() || textForm) { b.append('\n'); tabs(b, depth); }
		} else if (!n.hasElements()) {
			b.append(n.leaf());
		} else {
			b.append(n.contentRaw); // children on one line, or text between them: as it was
		}
		b.append("</").append(n.tag).append('>');
	}

	static String text(Node n) {
		StringBuilder b = new StringBuilder();
		write(b, n, 0, false);
		return b.toString();
	}

	/** A stack's XML with the whitespace between elements laid out as {@link #assemble} lays it out. */
	static String canonical(byte[] xml) throws XmlException {
		List<Node> top = parse(new String(xml, StandardCharsets.UTF_8));
		if (top.size() != 1) throw new XmlException("not one stackfile element");
		return document(top.get(0));
	}

	private static String document(Node root) {
		StringBuilder b = new StringBuilder(PROLOG);
		write(b, root, 0, false);
		return b.append('\n').toString();
	}

	// ------------------------------------------------------------------------------------------------ escapes

	static String unescape(String raw) {
		if (raw.indexOf('&') < 0) return raw;
		return raw.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
	}

	static String escape(String text) {
		StringBuilder b = null;
		int from = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			String rep = c == '<' ? "&lt;" : c == '>' ? "&gt;" : c == '&' ? "&amp;" : null;
			if (rep == null) continue;
			if (b == null) b = new StringBuilder(text.length() + 16);
			b.append(text, from, i).append(rep);
			from = i + 1;
		}
		if (b == null) return text;
		return b.append(text, from, text.length()).toString();
	}

	private static String escapeAttr(String text) { return escape(text).replace("\"", "&quot;"); }

	// ------------------------------------------------------------------------------------------------ the table of defaults

	/** The children of one kind of element in the writer's order, with the values left out when an element has them.
	 *  Children that come in either order (a card's parts, shapes and panels) share one place (index). */
	static final class Template {
		int places, attrPlaces;
		final ArrayList<String> order = new ArrayList<>();
		final HashMap<String, Integer> index = new HashMap<>();
		final HashMap<String, String> value = new HashMap<>();
		final ArrayList<String> attrOrder = new ArrayList<>();
		final HashMap<String, Integer> attrIndex = new HashMap<>();
		final HashMap<String, String> attrValue = new HashMap<>();
	}

	private static Map<String, Template> table;

	static synchronized Map<String, Template> table() {
		if (table == null) table = readTable(StackTextDefaults.LINES);
		return table;
	}

	/** "@key" starts a kind; "e name" (a child) or "a name" (an attribute) starts a place, "E name"/"A name" shares the one
	 *  before; a tab and the default value may follow (\\n \\t \\r \\\\ escaped). */
	static Map<String, Template> readTable(String[] lines) {
		HashMap<String, Template> t = new HashMap<>();
		Template cur = null;
		for (String line : lines) {
			if (line.isEmpty()) continue;
			if (line.startsWith("@")) { cur = new Template(); t.put(line.substring(1), cur); continue; }
			if (cur == null || line.length() < 3) continue;
			int tab = line.indexOf('\t');
			String name = tab < 0 ? line.substring(2) : line.substring(2, tab);
			String value = tab < 0 ? null : unslash(line.substring(tab + 1));
			char c = line.charAt(0);
			if (c == 'e' || c == 'E') {
				if (c == 'e' || cur.order.isEmpty()) cur.places++;
				cur.index.put(name, cur.places);
				cur.order.add(name);
				if (value != null) cur.value.put(name, value);
			} else if (c == 'a' || c == 'A') {
				if (c == 'a' || cur.attrOrder.isEmpty()) cur.attrPlaces++;
				cur.attrIndex.put(name, cur.attrPlaces);
				cur.attrOrder.add(name);
				if (value != null) cur.attrValue.put(name, value);
			}
		}
		return t;
	}

	static String slash(String v) {
		StringBuilder b = new StringBuilder(v.length() + 8);
		for (int i = 0; i < v.length(); i++) {
			char c = v.charAt(i);
			if (c == '\\') b.append("\\\\");
			else if (c == '\n') b.append("\\n");
			else if (c == '\t') b.append("\\t");
			else if (c == '\r') b.append("\\r");
			else b.append(c);
		}
		return b.toString();
	}

	static String unslash(String v) {
		if (v.indexOf('\\') < 0) return v;
		StringBuilder b = new StringBuilder(v.length());
		for (int i = 0; i < v.length(); i++) {
			char c = v.charAt(i);
			if (c != '\\' || i + 1 >= v.length()) { b.append(c); continue; }
			char d = v.charAt(++i);
			b.append(d == 'n' ? '\n' : d == 't' ? '\t' : d == 'r' ? '\r' : d);
		}
		return b.toString();
	}

	/** The kind of an element: its path below the stackfile element, a part with its type ("card/part[button]"). */
	static String key(String parentKey, Node n) {
		String k = parentKey.isEmpty() ? n.tag : parentKey + "/" + n.tag;
		if (n.tag.equals("part")) {
			Node type = n.child("type");
			k += "[" + (type == null ? "" : type.leaf().trim()) + "]";
		}
		return k;
	}

	/** What the stack's counts are, worked out from its backgrounds and cards. */
	private static final class Counts {
		int cards, backgrounds;
		String firstBackground;
		Counts(Node root) {
			for (Node k : root.elements()) {
				if (k.tag.equals("card")) cards++;
				else if (k.tag.equals("background")) {
					if (backgrounds++ == 0) { Node id = k.child("id"); firstBackground = id == null ? null : id.leaf(); }
				}
			}
		}
		String value(String tag) {
			switch (tag) {
				case "backgroundCount": return "<backgroundCount>" + backgrounds + "</backgroundCount>";
				case "cardCount": return "<cardCount>" + cards + "</cardCount>";
				case "firstBackgroundID": return firstBackground == null ? null : "<firstBackgroundID>" + firstBackground + "</firstBackgroundID>";
				case "modifyVersion": return "<modifyVersion>" + HZ.longVersion + "</modifyVersion>";
				default: return null;
			}
		}
	}

	private static String derived(String key, String tag, Counts counts) {
		if (!key.equals("stack")) return null;
		for (String d : DERIVED) if (d.equals(tag)) return counts.value(tag);
		return null;
	}

	/** Leaves out the children and attributes that have their default values (the tree below n too). */
	/**
	 * Keeps (takes out of drop) the defaults restoreDefaults would not put back where they were: it puts each before the first
	 * element left whose place in the table is after its own, so one written out of the table's order (a panel moved up by
	 * hand or by an older version) must stay.
	 */
	private static void keepInPlace(List<Node> elements, HashSet<Node> drop, Template t) {
		while (!drop.isEmpty()) {
			ArrayList<Node> back = new ArrayList<>();
			HashMap<String, Node> dropped = new HashMap<>();
			for (Node k : drop) dropped.put(k.tag, k);
			int p = 0;
			for (Node k : elements) {
				if (drop.contains(k)) continue;
				Integer place = t.index.get(k.tag);
				if (place != null) for (; p < t.order.size() && t.index.get(t.order.get(p)) < place; p++) {
					Node d = dropped.get(t.order.get(p));
					if (d != null) back.add(d);
				}
				back.add(k);
			}
			for (; p < t.order.size(); p++) { Node d = dropped.get(t.order.get(p)); if (d != null) back.add(d); }
			int j = 0;
			while (j < elements.size() && j < back.size() && elements.get(j) == back.get(j)) j++;
			if (j == elements.size() && j == back.size()) return;
			if (j < elements.size() && drop.remove(elements.get(j))) continue;
			if (j < back.size() && drop.remove(back.get(j))) continue;
			drop.clear(); // (cannot happen: one of the two differing is a dropped one)
		}
	}

	private static void dropDefaults(Node n, String key, Counts counts, Map<String, Template> tables) {
		Template t = tables.get(key);
		if (t != null) {
			if (isContainer(n)) {
				HashMap<String, Integer> count = new HashMap<>();
				for (Node k : n.elements()) count.merge(k.tag, 1, Integer::sum);
				ArrayList<Node> absent = new ArrayList<>();
				boolean changed = false;
				for (String tag : t.order) {
					String def = defaultOf(t, key, tag, counts);
					if (def == null) continue;
					if (!count.containsKey(tag)) {
						Node marker = new Node(tag);
						marker.empty = true;
						marker.attrs.add(new String[] {ABSENT, ""});
						absent.add(marker);
					}
				}
				// a default just before a child the table does not know (written by a later version) stays: put back, it would
				// go after that child
				HashSet<Node> keep = new HashSet<>();
				List<Node> elements = n.elements();
				for (int i = 0; i + 1 < elements.size(); i++) if (!t.index.containsKey(elements.get(i + 1).tag)) keep.add(elements.get(i));
				HashSet<Node> drop = new HashSet<>();
				for (Node k : elements) {
					if (count.get(k.tag) != 1 || keep.contains(k)) continue;
					String def = defaultOf(t, key, k.tag, counts);
					if (def == null || k.span > def.length() * 2 + 64) continue;
					if (text(k).equals(def)) drop.add(k);
				}
				keepInPlace(elements, drop, t);
				if (!drop.isEmpty()) { n.kids.removeIf(drop::contains); changed = true; }
				if (changed || !absent.isEmpty()) {
					n.touch();
					n.kids.addAll(absent);
				}
			}
			if (!t.attrValue.isEmpty()) {
				StringBuilder absent = new StringBuilder();
				boolean changed = false;
				for (String name : t.attrOrder) {
					String def = t.attrValue.get(name);
					if (def == null) continue;
					String v = n.attr(name);
					if (v == null) { if (absent.length() > 0) absent.append(' '); absent.append(name); }
					else if (v.equals(def)) { n.removeAttr(name); changed = true; }
				}
				if (absent.length() > 0) n.setAttr(ABSENT_ATTRS, absent.toString());
				else if (changed) n.startRaw = null;
			}
		}
		for (Node k : n.elements()) {
			if (k.attr(ABSENT) != null && k.empty) continue;
			dropDefaults(k, key(key, k), counts, tables);
		}
	}

	private static String defaultOf(Template t, String key, String tag, Counts counts) {
		String d = derived(key, tag, counts);
		if (d != null) return d;
		for (String x : DERIVED) if (key.equals("stack") && x.equals(tag)) return null;
		return t.value.get(tag);
	}

	/** Puts back the children and attributes left out (the tree below n too, but not the defaults put back). */
	private static void restoreDefaults(Node n, String key, Counts counts, Map<String, Template> tables) throws XmlException {
		Template t = tables.get(key);
		ArrayList<Node> present = new ArrayList<>(n.elements());
		if (t != null && containerForm(n)) {
			HashSet<String> absent = new HashSet<>();
			HashSet<String> tags = new HashSet<>();
			ArrayList<Node> kids = new ArrayList<>();
			for (Node k : present) {
				if (k.empty && k.attr(ABSENT) != null) absent.add(k.tag);
				else { kids.add(k); tags.add(k.tag); }
			}
			ArrayList<Object> out = new ArrayList<>();
			int p = 0;
			for (Node k : kids) {
				Integer place = t.index.get(k.tag);
				if (place != null) for (; p < t.order.size() && t.index.get(t.order.get(p)) < place; p++) putDefault(out, t, key, p, tags, absent, counts);
				out.add(k);
			}
			for (; p < t.order.size(); p++) putDefault(out, t, key, p, tags, absent, counts);
			n.kids.clear();
			n.kids.addAll(out);
			n.touched = true;
			present = kids;
		}
		if (t != null && (!t.attrValue.isEmpty() || n.attr(ABSENT_ATTRS) != null)) {
			String absentList = n.attr(ABSENT_ATTRS);
			HashSet<String> absent = new HashSet<>();
			if (absentList != null) for (String a : absentList.split(" ")) if (!a.isEmpty()) absent.add(a);
			n.removeAttr(ABSENT_ATTRS);
			ArrayList<String[]> out = new ArrayList<>();
			int p = 0;
			HashSet<String> names = new HashSet<>();
			for (String[] a : n.attrs) names.add(a[0]);
			boolean changed = false;
			for (String[] a : n.attrs) {
				Integer place = t.attrIndex.get(a[0]);
				if (place != null) for (; p < t.attrOrder.size() && t.attrIndex.get(t.attrOrder.get(p)) < place; p++) changed |= putAttr(out, t, p, names, absent);
				out.add(a);
			}
			for (; p < t.attrOrder.size(); p++) changed |= putAttr(out, t, p, names, absent);
			if (changed) { n.attrs.clear(); n.attrs.addAll(out); n.startRaw = null; }
		}
		for (Node k : present) restoreDefaults(k, key(key, k), counts, tables);
	}

	private static void putDefault(List<Object> out, Template t, String key, int p, HashSet<String> tags, HashSet<String> absent, Counts counts) throws XmlException {
		String tag = t.order.get(p);
		if (tags.contains(tag) || absent.contains(tag)) return;
		String def = defaultOf(t, key, tag, counts);
		if (def == null) return;
		List<Node> nodes = parse(def);
		if (nodes.size() != 1) throw new XmlException("a bad default for " + key + "/" + tag);
		out.add(nodes.get(0));
	}

	private static boolean putAttr(List<String[]> out, Template t, int p, HashSet<String> names, HashSet<String> absent) {
		String name = t.attrOrder.get(p);
		String def = t.attrValue.get(name);
		if (def == null || names.contains(name) || absent.contains(name)) return false;
		out.add(new String[] {name, def});
		return true;
	}

	/** The stack's XML with mergeSafeIds on (OStack.mergeSafeIds), where the writer puts it: after resourceOrder. */
	static byte[] withMergeSafeIds(byte[] xml) throws XmlException {
		List<Node> top = parse(new String(xml, StandardCharsets.UTF_8));
		if (top.size() != 1 || !top.get(0).tag.equals("stackfile")) throw new XmlException("not a stack's XML");
		Node root = top.get(0);
		Node stack = root.child("stack");
		if (stack == null || !isContainer(stack)) throw new XmlException("the stack element is not laid out one element per line");
		if (stack.child("mergeSafeIds") != null) return xml;
		Node flag = parse("<mergeSafeIds> <true /> </mergeSafeIds>").get(0);
		List<Node> kids = stack.elements();
		int at = kids.size();
		for (int i = 0; i < kids.size(); i++) {
			String t = kids.get(i).tag;
			if (t.equals("resourceOrder")) { at = i + 1; break; }
			if (t.equals("standaloneApplication") || t.equals("windowSize") || t.equals("patterns") || t.equals("script")) { at = i; break; }
		}
		stack.touch();
		stack.kids.add(at, flag);
		return document(root).getBytes(StandardCharsets.UTF_8);
	}

	// ------------------------------------------------------------------------------------------------ split

	/** The text form of a stack's _stack.xml: file path → contents (hzstack.txt, stack.xml and the rest). */
	static LinkedHashMap<String, byte[]> split(byte[] xml) throws XmlException {
		return split(xml, table());
	}

	static LinkedHashMap<String, byte[]> split(byte[] xml, Map<String, Template> tables) throws XmlException {
		List<Node> top = parse(new String(xml, StandardCharsets.UTF_8));
		if (top.size() != 1 || !top.get(0).tag.equals("stackfile")) throw new XmlException("not a stack's XML");
		String expected = document(top.get(0));
		Node root = top.get(0);
		if (!isContainer(root)) throw new XmlException("the stackfile element is not laid out one element per line");
		hints(root);
		Counts counts = new Counts(root);
		for (Node k : root.elements()) dropDefaults(k, key("", k), counts, tables);
		LinkedHashMap<String, String> files = new Layout().lay(root);
		LinkedHashMap<String, byte[]> out = new LinkedHashMap<>();
		for (Map.Entry<String, String> e : files.entrySet()) out.put(e.getKey(), e.getValue().getBytes(StandardCharsets.UTF_8));
		// what is put together again must be what was split
		String again;
		try {
			again = new String(assemble(out::get, tables), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new XmlException("the text form cannot be put together: " + e.getMessage());
		}
		if (!again.equals(expected) && !sameElements(expected, again)) throw new XmlException("the text form does not give the same stack: " + firstDifference(expected, again));
		return out;
	}

	/** Whether two stack XML texts hold the same elements, attributes and text, how start tags are spaced, the order of
	 *  attributes and the white space between child elements aside: a stack another program wrote (the OpenXTalk converter
	 *  writes attributes in its own order and "&lt;x a="1" /&gt;") comes back from the text form laid out as HyperZebra writes it */
	static boolean sameElements(String a, String b) {
		try { return canonical(parse(a)).equals(canonical(parse(b))); }
		catch (XmlException e) { return false; }
	}

	private static String canonical(List<Node> nodes) {
		StringBuilder sb = new StringBuilder();
		for (Node n : nodes) canonical(n, sb);
		return sb.toString();
	}

	private static void canonical(Node n, StringBuilder sb) {
		sb.append('<').append(n.tag);
		java.util.TreeMap<String, String> attrs = new java.util.TreeMap<>();
		for (String[] a : n.attrs) attrs.put(a[0], a[1]);
		for (Map.Entry<String, String> e : attrs.entrySet()) sb.append(' ').append(e.getKey()).append("=\"").append(e.getValue()).append('"');
		sb.append('>');
		boolean elements = n.hasElements();
		for (Object k : n.kids) {
			if (k instanceof Node) canonical((Node) k, sb);
			else if (!elements || !((String) k).isBlank()) sb.append((String) k);
		}
		sb.append("</").append(n.tag).append('>');
	}

	static String firstDifference(String a, String b) {
		int i = 0, line = 1;
		while (i < a.length() && i < b.length() && a.charAt(i) == b.charAt(i)) { if (a.charAt(i) == '\n') line++; i++; }
		int from = Math.max(0, i - 40);
		return "line " + line + ": \"" + slash(a.substring(from, Math.min(a.length(), i + 40))) + "\" / \"" + slash(b.substring(from, Math.min(b.length(), i + 40))) + "\"";
	}

	/** Names and layers read before any default is left out (the files are named after them). */
	private static void hints(Node root) {
		for (Node layer : root.elements()) {
			if (!layer.tag.equals("card") && !layer.tag.equals("background")) continue;
			layer.hintName = nameOf(layer);
			for (Node k : layer.elements()) {
				if (k.tag.equals("part")) k.hintName = nameOf(k);
				else if (k.tag.equals("shape")) { String n = k.attr("name"); k.hintName = n == null ? null : firstLine(unescape(n)); }
				else if (k.tag.equals("content")) { Node l = k.child("layer"); k.hintLayer = l == null ? null : l.leaf().trim(); }
			}
		}
	}

	private static String nameOf(Node n) {
		Node name = n.child("name");
		if (name == null || name.hasElements()) return null;
		return firstLine(unescape(name.leaf()));
	}

	private static String firstLine(String s) {
		int nl = s.indexOf('\n');
		String t = (nl < 0 ? s : s.substring(0, nl)).trim();
		return t.isEmpty() ? null : t;
	}

	private static boolean idLike(String id) {
		if (id == null || id.isEmpty() || id.length() > 12) return false;
		for (int i = 0; i < id.length(); i++) {
			char c = id.charAt(i);
			if (!(c >= '0' && c <= '9') && !(c == '-' && i == 0)) return false;
		}
		return true;
	}

	private static final class Layout {
		final LinkedHashMap<String, String> files = new LinkedHashMap<>();
		final HashSet<String> used = new HashSet<>();

		boolean claim(String path) {
			return used.add(path.toLowerCase(java.util.Locale.ROOT)); // (a file system that ignores case)
		}

		LinkedHashMap<String, String> lay(Node root) {
			claim(MARKER);
			claim(ROOT_FILE);
			files.put(MARKER, MARKER_LINE + "\n");
			files.put(ROOT_FILE, "");
			ArrayList<Object> kids = new ArrayList<>();
			ArrayList<Node> run = new ArrayList<>();
			String runKind = null;
			HashMap<String, Integer> runs = new HashMap<>();
			for (Node k : root.elements()) {
				String kind = k.tag.equals("font") || k.tag.equals("nextStyleID") || k.tag.equals("styleentry") ? "fonts"
					: k.tag.equals("stack") || k.tag.equals("card") || k.tag.equals("background") ? null : "resources";
				if (kind != null && kind.equals(runKind)) { run.add(k); continue; }
				if (runKind != null) kids.add(flush(runKind, run, runs));
				run = new ArrayList<>();
				runKind = kind;
				if (kind != null) { run.add(k); continue; }
				if (k.tag.equals("stack")) {
					text(k, "script", "", "stack.hts");
					Node behaviors = k.child("behaviors");
					if (behaviors != null && isContainer(behaviors)) {
						for (Node b : behaviors.elements()) {
							String id = b.attr("id");
							if (b.tag.equals("behavior") && idLike(id)) text(b, "script", "", "behaviors/behavior-" + id + ".hts");
						}
					}
					// the stack's own 3D shaders (SHADER-SPEC-ja.md §6): shaders3d/<name>.hzshader, the graph beside it as .json
					Node shaders = k.child("shaders3d");
					if (shaders != null && isContainer(shaders)) {
						for (Node sh : shaders.elements()) {
							String name = sh.attr("name");
							if (!sh.tag.equals("shader3d") || name == null) continue;
							String file = shaderFile(unescape(name));
							text(sh, "text", "", "shaders3d/" + file + ".hzshader");
							text(sh, "graph", "", "shaders3d/" + file + ".json");
						}
					}
					kids.add(k);
					continue;
				}
				boolean bg = k.tag.equals("background");
				Node idNode = k.child("id");
				String id = idNode == null || idNode.hasElements() ? null : idNode.leaf().trim();
				String dir = (bg ? "backgrounds/" : "cards/") + id + "/";
				String file = dir + (bg ? "background.xml" : "card.xml");
				if (!idLike(id) || !isContainer(k) || !claim(file)) { kids.add(k); continue; }
				layer(k, dir, bg);
				files.put(file, out(k));
				kids.add(include(file, k.hintName));
			}
			if (runKind != null) kids.add(flush(runKind, run, runs));
			root.kids.clear();
			root.kids.addAll(kids);
			root.touched = true;
			files.put(ROOT_FILE, out(root));
			return files;
		}

		Node flush(String kind, List<Node> run, HashMap<String, Integer> runs) {
			int n = runs.merge(kind, 1, Integer::sum);
			String file = kind + (n > 1 ? "-" + n : "") + ".xml";
			while (!claim(file)) file = kind + "-" + (++n) + ".xml";
			StringBuilder b = new StringBuilder();
			for (Node k : run) { write(b, k, 0, true); b.append('\n'); }
			files.put(file, b.toString());
			return include(file, null);
		}

		/** A card's or background's parts, shapes, texts and scripts in files of their own (dir: its folder). */
		void layer(Node layer, String dir, boolean bg) {
			text(layer, "script", dir, bg ? "background.hts" : "card.hts");
			for (int i = 0; i < layer.kids.size(); i++) {
				if (!(layer.kids.get(i) instanceof Node)) continue;
				Node k = (Node) layer.kids.get(i);
				if (k.tag.equals("part")) {
					Node type = k.child("type"), id = k.child("id");
					String t = type == null ? "" : type.leaf().trim(), pid = id == null || id.hasElements() ? null : id.leaf().trim();
					if (!(t.equals("button") || t.equals("field")) || !idLike(pid) || !isContainer(k)) continue;
					String name = t + "-" + pid;
					if (!claim(dir + name + ".xml")) continue;
					text(k, "script", dir, name + ".hts");
					files.put(dir + name + ".xml", out(k));
					layer.kids.set(i, include(name + ".xml", k.hintName));
				} else if (k.tag.equals("shape")) {
					String sid = k.attr("id");
					if (!idLike(sid)) continue;
					String name = "shape-" + sid;
					if (!claim(dir + name + ".xml")) continue;
					if (isContainer(k)) text(k, "script", dir, name + ".hts");
					if (isContainer(k) && k.child("scene3d") != null) scene3d(k, dir, name); // a 3D scene part: its nodes as JSON
					files.put(dir + name + ".xml", out(k));
					layer.kids.set(i, include(name + ".xml", k.hintName));
				} else if (k.tag.equals("content") && isContainer(k)) {
					Node id = k.child("id");
					String fid = id == null || id.hasElements() ? null : id.leaf().trim();
					if (!idLike(fid)) continue;
					boolean other = k.hintLayer != null && !k.hintLayer.equals(bg ? "background" : "card");
					text(k, "text", dir, (other ? "bg-field-" : "field-") + fid + ".txt");
				} else if (k.tag.equals("panel") && isContainer(k)) {
					String pid = k.attr("id");
					if (idLike(pid)) text(k, "script", dir, "panel-" + pid + ".hts");
				} else if (k.tag.equals("world3d") && isContainer(k) && k.child("scene3d") != null) {
					scene3d(k, dir, "world3d"); // the card's or background's 3D space: its nodes as JSON
				} else if (k.tag.equals("timelines")) {
					if (!claim(dir + "timelines.xml")) continue;
					files.put(dir + "timelines.xml", out(k));
					layer.kids.set(i, include("timelines.xml", null));
				}
			}
		}

		/**
		 * The scene3d child of holder in a JSON file of its own (dir + base + ".json": one block a node, the attributes in their
		 * order; a node's script a .hts file in base/), when the JSON gives the same element back; else it stays XML.
		 */
		void scene3d(Node holder, String dir, String base) {
			Node sc = holder.child("scene3d");
			if (sc == null || sc.empty || sc.hasElements() && !isContainer(sc)) return;
			for (Node n : sc.elements()) {
				String id = n.attr("id");
				if (n.tag.equals("node3d") && idLike(id) && isContainer(n)) text(n, "script", dir, base + "/node-" + id + ".hts");
			}
			String json = Scene3DJson.write(sc);
			if (json == null) return;
			try {
				if (!StackText.text(Scene3DJson.read(json)).equals(StackText.text(sc))) return;
			} catch (XmlException e) { return; }
			String file = base + (holder.tag.equals("shape") ? ".scene3d.json" : ".json"); // (shape-1.scene3d.json beside shape-1.xml)
			String path = dir + file;
			if (!claim(path)) return;
			files.put(path, json);
			Node marker = new Node("scene3d");
			marker.empty = true;
			marker.attrs.add(new String[] {JSON_ATTR, file});
			int at = holder.kids.indexOf(sc);
			holder.kids.set(at, marker);
		}

		/** A file name for a shader's name: letters and digits as they are (any script), the rest '_' */
		String shaderFile(String name) {
			StringBuilder b = new StringBuilder();
			for (int i = 0; i < name.length() && b.length() < 60; i++) {
				char c = name.charAt(i);
				b.append(Character.isLetterOrDigit(c) || c == '-' ? c : '_');
			}
			return b.length() == 0 ? "shader" : b.toString();
		}

		/** The text of the child element tag of n in a file of its own (path below dir), when it can be one. */
		void text(Node n, String tag, String dir, String path) {
			if (!isContainer(n)) return;
			Node c = n.child(tag);
			if (c == null || c.empty || c.hasElements() || !c.attrs.isEmpty()) return;
			String raw = c.leaf();
			if (raw.isEmpty() || raw.indexOf('\r') >= 0) return;
			for (Object k : c.kids) if (((String) k).startsWith("<")) return; // a comment, CDATA
			String plain = unescape(raw);
			if (!escape(plain).equals(raw)) return; // written some other way: stays in the XML
			if (!claim(dir + path)) return;
			files.put(dir + path, plain + "\n");
			c.kids.clear();
			c.empty = true;
			c.attrs.add(new String[] {FILE_ATTR, path});
			c.startRaw = null;
		}

		Node include(String file, String name) {
			Node inc = new Node(INCLUDE);
			inc.empty = true;
			inc.attrs.add(new String[] {"file", file});
			if (name != null) inc.attrs.add(new String[] {"name", escapeAttr(name)});
			return inc;
		}

		String out(Node n) {
			StringBuilder b = new StringBuilder();
			write(b, n, 0, true);
			return b.append('\n').toString();
		}
	}

	// ------------------------------------------------------------------------------------------------ assemble

	/** The _stack.xml of a text-form stack. */
	static byte[] assemble(Files files) throws IOException, XmlException {
		return assemble(files, table());
	}

	static byte[] assemble(Files files, Map<String, Template> tables) throws IOException, XmlException {
		return assemble(files, tables, null);
	}

	/** used: gets the paths of the files read, in the order they were read (stack.xml first) */
	static byte[] assemble(Files files, Map<String, Template> tables, java.util.Collection<String> used) throws IOException, XmlException {
		List<Node> top = parseFile(files, ROOT_FILE, used);
		if (top.size() != 1 || !top.get(0).tag.equals("stackfile")) throw new XmlException(ROOT_FILE + " has no stackfile element");
		Node root = top.get(0);
		resolve(root, "", files, 0, used);
		Counts counts = new Counts(root);
		for (Node k : root.elements()) restoreDefaults(k, key("", k), counts, tables);
		return document(root).getBytes(StandardCharsets.UTF_8);
	}

	/** The paths of the text form's own files (stack.xml, the files it includes and their scripts and texts), in reading order. */
	static List<String> paths(Files files) throws IOException, XmlException {
		ArrayList<String> used = new ArrayList<>();
		assemble(files, table(), used);
		return used;
	}

	private static List<Node> parseFile(Files files, String path, java.util.Collection<String> used) throws IOException, XmlException {
		String text = read(files, path);
		if (used != null) used.add(path);
		try { return parse(text); }
		catch (XmlException e) { throw new XmlException(path + ": " + e.getMessage()); }
	}

	private static String read(Files files, String path) throws IOException {
		byte[] b = files.read(path);
		if (b == null) throw new IOException("The stack has no " + path);
		String s = new String(b, StandardCharsets.UTF_8);
		if (s.startsWith("﻿")) s = s.substring(1);
		return s.indexOf('\r') >= 0 ? s.replace("\r\n", "\n") : s;
	}

	/** The includes and text files of n's tree put in (dir: the folder of the file n is in). */
	private static void resolve(Node n, String dir, Files files, int depth, java.util.Collection<String> used) throws IOException, XmlException {
		if (depth > 8) throw new XmlException("includes nested too deep");
		for (int i = 0; i < n.kids.size(); i++) {
			if (!(n.kids.get(i) instanceof Node)) continue;
			Node k = (Node) n.kids.get(i);
			if (k.tag.equals(INCLUDE)) {
				String path = within(dir, k.attr("file"));
				String fileDir = path.lastIndexOf('/') < 0 ? "" : path.substring(0, path.lastIndexOf('/') + 1);
				List<Node> nodes = parseFile(files, path, used);
				for (Node m : nodes) resolve(m, fileDir, files, depth + 1, used);
				n.kids.remove(i);
				n.kids.addAll(i, nodes);
				i += nodes.size() - 1;
				n.touched = true;
				continue;
			}
			String json = k.attr(JSON_ATTR);
			if (json != null && k.tag.equals("scene3d")) {
				String path = within(dir, json);
				Node scene = Scene3DJson.read(read(files, path));
				if (used != null) used.add(path);
				resolve(scene, dir, files, depth, used); // (its nodes' scripts)
				n.kids.set(i, scene);
				n.touched = true;
				continue;
			}
			String file = k.attr(FILE_ATTR);
			if (file != null) {
				String path = within(dir, file);
				String text = read(files, path);
				if (used != null) used.add(path);
				if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
				k.removeAttr(FILE_ATTR);
				k.empty = false;
				k.kids.clear();
				k.kids.add(escape(text));
				k.startRaw = null;
				continue;
			}
			resolve(k, dir, files, depth, used);
		}
	}

	/** A path inside the stack (no .., no absolute paths). */
	private static String within(String dir, String file) throws XmlException {
		if (file == null || file.isEmpty()) throw new XmlException("an include without a file");
		String path = dir + file;
		if (path.startsWith("/") || path.contains("\\") || path.contains(":")) throw new XmlException("not a path inside the stack: " + file);
		for (String part : path.split("/")) if (part.equals("..") || part.equals(".")) throw new XmlException("not a path inside the stack: " + file);
		return path;
	}

	// ------------------------------------------------------------------------------------------------ 3D scenes as JSON

	/**
	 * A scene3d element as JSON and back: {"scene3d": {its attributes}, "nodes": [one block a node3d: {"node3d": {attributes},
	 * "elements": [its child elements as XML text]}]}. Attribute values are plain text (no XML escapes), in their order. Any
	 * other child of the scene is {"xml": its text}. null when the element cannot be told this way (text between elements).
	 */
	static final class Scene3DJson {
		private Scene3DJson() {}

		static String write(Node sc) {
			StringBuilder b = new StringBuilder("{\n\t\"scene3d\": ");
			attrs(b, sc);
			b.append(",\n\t\"nodes\": [");
			boolean first = true;
			for (Object k : sc.kids) {
				if (k instanceof String) { if (!blank((String) k)) return null; continue; }
				Node n = (Node) k;
				b.append(first ? "\n" : ",\n");
				first = false;
				if (!n.tag.equals("node3d")) { b.append("\t\t{\"xml\": "); string(b, text(n)); b.append('}'); continue; }
				if (!n.empty && !n.hasElements() && !n.leaf().isEmpty()) return null; // (text in a node)
				b.append("\t\t{\n\t\t\t\"node3d\": ");
				attrs(b, n);
				if (n.empty) b.append(",\n\t\t\t\"empty\": true");
				if (n.hasElements()) {
					if (!isContainer(n)) return null;
					b.append(",\n\t\t\t\"elements\": [");
					boolean f2 = true;
					for (Node c : n.elements()) {
						b.append(f2 ? "\n" : ",\n");
						f2 = false;
						b.append("\t\t\t\t");
						string(b, text(c));
					}
					b.append("\n\t\t\t]");
				}
				b.append("\n\t\t}");
			}
			b.append(first ? "]" : "\n\t]").append("\n}\n");
			return b.toString();
		}

		private static void attrs(StringBuilder b, Node n) {
			b.append('{');
			boolean first = true;
			for (String[] a : n.attrs) {
				if (!first) b.append(", ");
				first = false;
				string(b, a[0]);
				b.append(": ");
				string(b, unescape(a[1]));
			}
			b.append('}');
		}

		private static void string(StringBuilder b, String s) {
			b.append('"');
			for (int i = 0; i < s.length(); i++) {
				char c = s.charAt(i);
				switch (c) {
					case '"': b.append("\\\""); break;
					case '\\': b.append("\\\\"); break;
					case '\n': b.append("\\n"); break;
					case '\r': b.append("\\r"); break;
					case '\t': b.append("\\t"); break;
					default:
						if (c < 0x20) { String h = Integer.toHexString(c); b.append("\\u"); for (int k = h.length(); k < 4; k++) b.append('0'); b.append(h); }
						else b.append(c);
				}
			}
			b.append('"');
		}

		/** The scene3d element of a JSON text */
		static Node read(String json) throws XmlException {
			Reader r = new Reader(json);
			Object top = r.value();
			r.space();
			if (r.at < json.length()) throw new XmlException("text after the JSON");
			if (!(top instanceof Map)) throw new XmlException("the 3D scene's JSON is not an object");
			Map<?, ?> m = (Map<?, ?>) top;
			Node sc = node("scene3d", m.get("scene3d"));
			sc.touched = true;
			Object nodes = m.get("nodes");
			if (nodes != null && !(nodes instanceof List)) throw new XmlException("nodes is not a list");
			if (nodes != null) for (Object o : (List<?>) nodes) {
				if (!(o instanceof Map)) throw new XmlException("a node is not an object");
				Map<?, ?> nm = (Map<?, ?>) o;
				if (nm.get("xml") instanceof String) { sc.kids.addAll(parse((String) nm.get("xml"))); continue; }
				Node n = node("node3d", nm.get("node3d"));
				if (Boolean.TRUE.equals(nm.get("empty"))) n.empty = true;
				Object els = nm.get("elements");
				if (els instanceof List && !((List<?>) els).isEmpty()) {
					for (Object e : (List<?>) els) {
						if (!(e instanceof String)) throw new XmlException("an element of a node is not text");
						n.kids.addAll(parse((String) e));
					}
					n.touched = true;
				}
				sc.kids.add(n);
			}
			return sc;
		}

		private static Node node(String tag, Object attrs) throws XmlException {
			Node n = new Node(tag);
			if (attrs == null) return n;
			if (!(attrs instanceof Map)) throw new XmlException(tag + "'s attributes are not an object");
			for (Map.Entry<?, ?> e : ((Map<?, ?>) attrs).entrySet()) {
				if (!(e.getValue() instanceof String)) throw new XmlException("an attribute of " + tag + " is not text");
				n.attrs.add(new String[] {(String) e.getKey(), escapeAttr((String) e.getValue())});
			}
			return n;
		}

		/** Objects (in their order), lists, strings, true/false/null and numbers (as text) */
		private static final class Reader {
			final String s;
			int at;
			Reader(String s) { this.s = s; }
			void space() { while (at < s.length() && " \t\n\r".indexOf(s.charAt(at)) >= 0) at++; }
			XmlException error(String what) { return new XmlException("JSON: " + what + " at " + at); }
			Object value() throws XmlException {
				space();
				if (at >= s.length()) throw error("a value is missing");
				char c = s.charAt(at);
				if (c == '{') {
					at++;
					LinkedHashMap<String, Object> m = new LinkedHashMap<>();
					space();
					if (at < s.length() && s.charAt(at) == '}') { at++; return m; }
					while (true) {
						space();
						if (at >= s.length() || s.charAt(at) != '"') throw error("a key is missing");
						String key = text();
						space();
						if (at >= s.length() || s.charAt(at) != ':') throw error("':' is missing");
						at++;
						m.put(key, value());
						space();
						if (at < s.length() && s.charAt(at) == ',') { at++; continue; }
						if (at < s.length() && s.charAt(at) == '}') { at++; return m; }
						throw error("',' or '}' is missing");
					}
				}
				if (c == '[') {
					at++;
					ArrayList<Object> l = new ArrayList<>();
					space();
					if (at < s.length() && s.charAt(at) == ']') { at++; return l; }
					while (true) {
						l.add(value());
						space();
						if (at < s.length() && s.charAt(at) == ',') { at++; continue; }
						if (at < s.length() && s.charAt(at) == ']') { at++; return l; }
						throw error("',' or ']' is missing");
					}
				}
				if (c == '"') return text();
				if (s.startsWith("true", at)) { at += 4; return Boolean.TRUE; }
				if (s.startsWith("false", at)) { at += 5; return Boolean.FALSE; }
				if (s.startsWith("null", at)) { at += 4; return null; }
				int from = at;
				while (at < s.length() && "+-0123456789.eE".indexOf(s.charAt(at)) >= 0) at++;
				if (at == from) throw error("not a value");
				return s.substring(from, at);
			}
			String text() throws XmlException {
				at++; // the quote
				StringBuilder b = new StringBuilder();
				while (at < s.length()) {
					char c = s.charAt(at++);
					if (c == '"') return b.toString();
					if (c != '\\') { b.append(c); continue; }
					if (at >= s.length()) break;
					char e = s.charAt(at++);
					switch (e) {
						case 'n': b.append('\n'); break;
						case 'r': b.append('\r'); break;
						case 't': b.append('\t'); break;
						case 'b': b.append('\b'); break;
						case 'f': b.append('\f'); break;
						case 'u':
							if (at + 4 > s.length()) throw error("a short \\u");
							try { b.append((char) Integer.parseInt(s.substring(at, at + 4), 16)); } catch (NumberFormatException x) { throw error("a bad \\u"); }
							at += 4;
							break;
						default: b.append(e);
					}
				}
				throw error("a string does not end");
			}
		}
	}
}
