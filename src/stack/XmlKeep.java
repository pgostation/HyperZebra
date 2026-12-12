import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * XML that a reader did not know - elements and attributes written by a later HyperZebra - kept as it was read and
 * written back unchanged when the stack is saved (FORMAT-VERSIONING-SPEC-ja.md 2.3), so an older HyperZebra never drops a
 * newer one's data. Nothing in it is understood: a kept element goes back at the end of the object it was read in.
 *
 * Lists of kept elements are never changed in place (a copy is made to add to one): parts copied with clone() share them.
 */
final class XmlKeep {
	private XmlKeep() {}

	/** A kept element: its name, its attributes in the order read, and its children (Node or String text) as read. */
	static final class Node {
		final String name;
		final List<String[]> attrs;
		final List<Object> kids;
		Node(String name, List<String[]> attrs, List<Object> kids) { this.name = name; this.attrs = attrs; this.kids = kids; }
		@Override public String toString() {
			StringBuilder b = new StringBuilder("<").append(name);
			for (String[] a : attrs) b.append(' ').append(a[0]).append("=\"").append(a[1]).append('"');
			b.append('>');
			for (Object k : kids) b.append(k);
			return b.append("</").append(name).append('>').toString();
		}
	}

	/** At a start element: reads it to its end element (where it leaves the reader). */
	static Node read(XmlIn r) throws XmlException {
		String name = r.getLocalName();
		List<String[]> attrs = new ArrayList<>();
		for (int i = 0; i < r.getAttributeCount(); i++) attrs.add(new String[] {r.getAttributeLocalName(i), r.getAttributeValue(i)});
		List<Object> kids = new ArrayList<>();
		StringBuilder text = null;
		while (r.hasNext()) {
			int e = r.next();
			if (e == XmlIn.START_ELEMENT) {
				if (text != null) { kids.add(text.toString()); text = null; }
				kids.add(read(r));
			} else if (e == XmlIn.END_ELEMENT) {
				break;
			} else if (e == XmlIn.CHARACTERS || e == XmlIn.CDATA || e == XmlIn.SPACE) {
				if (text == null) text = new StringBuilder();
				text.append(r.getText());
			}
		}
		if (text != null) kids.add(text.toString());
		return new Node(name, Collections.unmodifiableList(attrs), Collections.unmodifiableList(kids));
	}

	/** An element with only text (to put back the children a reader had already taken before it saw it did not know the rest). */
	static Node leaf(String name, String text) { return new Node(name, List.of(), List.of(text)); }

	/** Inside element {@code name} whose first children were already read ({@code first}): the element with the rest of
	 *  its children, read up to its end element (where it leaves the reader). */
	static Node readRest(XmlIn r, String name, Node... first) throws XmlException {
		List<Object> kids = new ArrayList<>(List.of((Object[]) first));
		StringBuilder text = null;
		while (r.hasNext()) {
			int e = r.next();
			if (e == XmlIn.START_ELEMENT) {
				if (text != null) { kids.add(text.toString()); text = null; }
				kids.add(read(r));
			} else if (e == XmlIn.END_ELEMENT) {
				break;
			} else if (e == XmlIn.CHARACTERS || e == XmlIn.CDATA || e == XmlIn.SPACE) {
				if (text == null) text = new StringBuilder();
				text.append(r.getText());
			}
		}
		if (text != null) kids.add(text.toString());
		return new Node(name, List.of(), Collections.unmodifiableList(kids));
	}

	/** At a start element nobody knows: {@code kept} with that element added (a new list; {@code kept} may be null). */
	static List<Node> add(List<Node> kept, XmlIn r) throws XmlException {
		return add(kept, read(r));
	}
	static List<Node> add(List<Node> kept, Node n) {
		List<Node> out = new ArrayList<>(kept == null ? List.of() : kept);
		out.add(n);
		return Collections.unmodifiableList(out);
	}

	/** Writes the kept elements, each after {@code before} (the white space the object's writer puts between its children). */
	static void write(XmlOut w, List<Node> kept, String before) throws XmlException {
		if (kept == null) return;
		for (Node n : kept) {
			write(w, n);
			if (before != null) w.writeCharacters(before);
		}
	}

	static void write(XmlOut w, Node n) throws XmlException {
		if (n.kids.isEmpty()) { // <x/> stays <x/>
			w.writeEmptyElement(n.name);
			for (String[] a : n.attrs) w.writeAttribute(a[0], a[1]);
			return;
		}
		w.writeStartElement(n.name);
		for (String[] a : n.attrs) w.writeAttribute(a[0], a[1]);
		for (Object k : n.kids) {
			if (k instanceof Node) write(w, (Node) k);
			else w.writeCharacters((String) k);
		}
		w.writeEndElement();
	}

	/** At a start element: its attributes not in {@code known}, in the order read (null when there are none). */
	static List<String[]> unknownAttributes(XmlIn r, Set<String> known) {
		List<String[]> out = null;
		for (int i = 0; i < r.getAttributeCount(); i++) {
			String name = r.getAttributeLocalName(i);
			if (known.contains(name)) continue;
			if (out == null) out = new ArrayList<>();
			out.add(new String[] {name, r.getAttributeValue(i)});
		}
		return out == null ? null : Collections.unmodifiableList(out);
	}

	/** Kept attributes less the one named (null when none are left): a later HyperZebra's value that this one now sets */
	static List<String[]> without(List<String[]> kept, String name) {
		if (kept == null) return null;
		List<String[]> out = new ArrayList<>();
		for (String[] a : kept) if (!a[0].equals(name)) out.add(a);
		return out.isEmpty() ? null : Collections.unmodifiableList(out);
	}

	/** Writes kept attributes (right after the object's own, before any child). */
	static void writeAttributes(XmlOut w, List<String[]> kept) throws XmlException {
		if (kept == null) return;
		for (String[] a : kept) w.writeAttribute(a[0], a[1]);
	}

	/** How many elements and attributes are kept (hz check). */
	static int count(List<Node> kept) { return kept == null ? 0 : kept.size(); }
}
