import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stack files of an earlier format brought to the current one before the stack readers see them
 * (FORMAT-VERSIONING-SPEC-ja.md 2.5): the readers only know the current form. Each step works on the XML (StackText's tree,
 * which keeps every text as it was written) and is a plain function of it, tested with files kept as they are
 * (tests/data/formats). A step is never removed: a file of any age goes through all the steps after it, in order.
 *
 * A step is chosen by the file's format (a step from format N to N+1) or, inside format 11 - written by every HyperZebra
 * before formats were read - by what the file has in it (the panels of before October 2026). The stack remembers the
 * steps it went through ({@link OStack#migrated}); before its first save the file as it was is copied (StackBackup).
 */
final class StackMigration {
	private StackMigration() {}

	/** A step: whether the file needs it (the file's text and format), and the change to its tree. */
	interface Step {
		String name();
		boolean needed(String xml, int format);
		/** Changes the tree; false when there was nothing to change after all. */
		boolean apply(StackText.Node stackfile) throws XmlException;
	}

	/** The steps, oldest first. */
	static final List<Step> STEPS = List.of(new LegacyPanels());

	/** A file brought up to date: its XML and the names of the steps it went through. */
	static final class Result {
		final byte[] xml;
		final List<String> steps;
		Result(byte[] xml, List<String> steps) { this.xml = xml; this.steps = steps; }
	}

	/** The file's {@code <format>} (from its first part; 11 when it has none). */
	static int formatOf(String xml) {
		int at = xml.indexOf("<format>");
		if (at < 0 || at > 8192) return StackFormat.FORMAT;
		int end = xml.indexOf("</format>", at);
		try { return Integer.parseInt(xml.substring(at + 8, end).trim()); }
		catch (RuntimeException e) { return Integer.MAX_VALUE; }
	}

	/** The XML of a stack file brought to the current form, or null when it needs nothing (most files: no copy is made). */
	static Result migrate(byte[] bytes) throws XmlException {
		// (the steps' tests look for plain ASCII marks: a file without them is not decoded twice)
		if (!mayNeedSomething(bytes)) return null;
		String xml = new String(bytes, StandardCharsets.UTF_8);
		int format = formatOf(xml);
		if (format > StackFormat.FORMAT) return null; // too new: read as it is, read-only (StackFormat)
		List<Step> due = new ArrayList<>();
		for (Step s : STEPS) if (s.needed(xml, format)) due.add(s);
		if (due.isEmpty()) return null;
		List<StackText.Node> top = StackText.parse(xml);
		StackText.Node root = null;
		for (StackText.Node n : top) if (n.tag.equals("stackfile") || n.tag.equals(HZ.AppName + "stack")) root = n;
		if (root == null) return null;
		List<String> done = new ArrayList<>();
		for (Step s : due) if (s.apply(root)) done.add(s.name());
		if (done.isEmpty()) return null;
		StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n");
		StackText.write(b, root, 0, false);
		b.append('\n');
		return new Result(b.toString().getBytes(StandardCharsets.UTF_8), List.copyOf(done));
	}

	/** Whether any step could be due: the ASCII marks its test looks for are in the file. */
	private static boolean mayNeedSomething(byte[] b) {
		return indexOf(b, "<panelData".getBytes(StandardCharsets.US_ASCII)) >= 0
			|| LegacyPanels.namedPanelElement(b) || LegacyPanels.namedPanelAttribute(b);
	}

	static int indexOf(byte[] b, byte[] what) {
		outer:
		for (int i = 0; i + what.length <= b.length; i++) {
			for (int j = 0; j < what.length; j++) if (b[i + j] != what[j]) continue outer;
			return i;
		}
		return -1;
	}

	// ------------------------------------------------------------------------------------------------ the steps

	/**
	 * The panels of before October 2026 (fa684254): a part said which panel it was in by the panel's name
	 * ({@code <panel>Player</panel>}, a shape {@code panel="Player"}), and a panel's text, script and values were in a
	 * {@code <panelData name="Player">} of the card or background. Now a panel is an element of its own with an id
	 * ({@code <panel id="1" name="Player">}) and the parts name it by that id. Each card and background: its panel names in
	 * the order they first come, ids after the panels it already has, panelData made into panel elements, a panel made for
	 * a name that had no data. Before this step those stacks lost their groups and data.
	 */
	static final class LegacyPanels implements Step {
		@Override public String name() { return "legacy-panels"; }

		@Override public boolean needed(String xml, int format) {
			return format <= 11 && (xml.contains("<panelData") || namedPanelElement(xml.getBytes(StandardCharsets.UTF_8))
				|| namedPanelAttribute(xml.getBytes(StandardCharsets.UTF_8)));
		}

		/** A {@code <panel>} element whose text is not a number (a name). */
		static boolean namedPanelElement(byte[] b) {
			byte[] mark = "<panel>".getBytes(StandardCharsets.US_ASCII);
			for (int i = indexFrom(b, mark, 0); i >= 0; i = indexFrom(b, mark, i + 1)) {
				int k = i + mark.length;
				while (k < b.length && (b[k] == ' ' || b[k] == '\t')) k++;
				if (k < b.length && b[k] != '<' && !(b[k] >= '0' && b[k] <= '9')) return true;
			}
			return false;
		}

		/** A {@code panel="…"} attribute that is not empty and not a number. */
		static boolean namedPanelAttribute(byte[] b) {
			byte[] mark = " panel=\"".getBytes(StandardCharsets.US_ASCII);
			for (int i = indexFrom(b, mark, 0); i >= 0; i = indexFrom(b, mark, i + 1)) {
				int k = i + mark.length;
				if (k < b.length && b[k] != '"' && !(b[k] >= '0' && b[k] <= '9')) return true;
			}
			return false;
		}

		private static int indexFrom(byte[] b, byte[] what, int from) {
			outer:
			for (int i = from; i + what.length <= b.length; i++) {
				for (int j = 0; j < what.length; j++) if (b[i + j] != what[j]) continue outer;
				return i;
			}
			return -1;
		}

		@Override public boolean apply(StackText.Node root) {
			boolean changed = false;
			for (StackText.Node layer : root.elements())
				if (layer.tag.equals("card") || layer.tag.equals("background")) changed |= layer(layer);
			return changed;
		}

		private static boolean isId(String s) {
			s = s.trim();
			if (s.isEmpty()) return false;
			for (int i = 0; i < s.length(); i++) if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
			return true;
		}

		/** One card or background; true when it changed. */
		private static boolean layer(StackText.Node layer) {
			// the ids the layer already has (a stack half converted by hand), the names in order, the data
			int next = 1;
			for (StackText.Node k : layer.elements())
				if (k.tag.equals("panel") && k.attr("id") != null && isId(k.attr("id"))) next = Math.max(next, Integer.parseInt(k.attr("id").trim()) + 1);
			LinkedHashMap<String, String> ids = new LinkedHashMap<>(); // name (as written) -> id
			LinkedHashMap<String, StackText.Node> data = new LinkedHashMap<>();
			for (StackText.Node k : layer.elements()) {
				String name = null;
				if (k.tag.equals("part")) {
					StackText.Node p = k.child("panel");
					if (p != null && !p.hasElements() && !p.leaf().trim().isEmpty() && !isId(p.leaf())) name = p.leaf().trim();
				} else if (k.tag.equals("shape")) {
					String a = k.attr("panel");
					if (a != null && !a.trim().isEmpty() && !isId(a)) name = a.trim();
				} else if (k.tag.equals("panelData")) {
					String a = k.attr("name");
					if (a != null && !a.trim().isEmpty()) { name = a.trim(); data.putIfAbsent(name, k); }
				}
				if (name != null && !ids.containsKey(name)) ids.put(name, Integer.toString(next++));
			}
			if (ids.isEmpty()) return false;
			// the parts and shapes name their panel's id
			int lastMember = -1;
			for (int i = 0; i < layer.kids.size(); i++) {
				if (!(layer.kids.get(i) instanceof StackText.Node)) continue;
				StackText.Node k = (StackText.Node) layer.kids.get(i);
				if (k.tag.equals("part")) {
					StackText.Node p = k.child("panel");
					if (p != null && !p.hasElements() && ids.containsKey(p.leaf().trim())) {
						String id = ids.get(p.leaf().trim());
						p.kids.clear();
						p.kids.add(id);
					}
					lastMember = i;
				} else if (k.tag.equals("shape")) {
					String a = k.attr("panel");
					if (a != null && ids.containsKey(a.trim())) k.setAttr("panel", ids.get(a.trim()));
					lastMember = i;
				} else if (k.tag.equals("panel")) {
					lastMember = i;
				}
			}
			// panelData -> panel, where it was; a panel for each name without data, after the last member
			for (int i = 0; i < layer.kids.size(); i++) {
				if (!(layer.kids.get(i) instanceof StackText.Node)) continue;
				StackText.Node k = (StackText.Node) layer.kids.get(i);
				if (!k.tag.equals("panelData")) continue;
				String name = k.attr("name") == null ? "" : k.attr("name").trim();
				if (data.get(name) != k) { layer.kids.remove(i--); continue; } // a second panelData of one name: the first wins
				layer.kids.set(i, panel(ids.get(name), k.attr("name"), k));
				if (i > lastMember) lastMember = i;
			}
			int at = lastMember + 1;
			for (Map.Entry<String, String> e : ids.entrySet()) {
				if (data.containsKey(e.getKey())) continue;
				layer.kids.add(Math.min(at, layer.kids.size()), panel(e.getValue(), StackText.escape(e.getKey()).replace("\"", "&quot;"), null));
				at++;
			}
			layer.touch();
			return true;
		}

		/** A panel element: id, the name as written, and the old panelData's children (text, script, value) if any. */
		private static StackText.Node panel(String id, String rawName, StackText.Node old) {
			StackText.Node p = new StackText.Node("panel");
			p.attrs.add(new String[] {"id", id});
			p.attrs.add(new String[] {"name", rawName == null ? "" : rawName.trim()});
			if (old == null || old.empty || old.kids.isEmpty()) { p.empty = true; return p; }
			p.kids.addAll(old.kids);
			p.contentRaw = old.contentRaw;
			return p;
		}
	}
}
