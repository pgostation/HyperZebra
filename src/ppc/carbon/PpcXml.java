import java.util.ArrayList;
import java.util.LinkedHashMap;

/**
 * An XML document as a tree, for Core Foundation's property lists and CFXMLParser (CarbonHost.parseXml): what the DOM gave
 * them before, with the DOM's node type numbers and names (an element's name with its prefix, "#text", "#cdata-section",
 * "#comment", a processing instruction's target, a DOCTYPE's root name). parse() builds it with the core's own parser
 * (HzPullParser: the browser); the desktop builds it from the JDK's DOM.
 */
final class PpcXml {
	static final int ELEMENT = 1, TEXT = 3, CDATA = 4, PROCESSING_INSTRUCTION = 7, COMMENT = 8, DOCUMENT = 9, DOCUMENT_TYPE = 10;
	final int type;
	final String name, value;
	/** An element's attributes in document order (else null) */
	final LinkedHashMap<String, String> attributes;
	final ArrayList<PpcXml> children = new ArrayList<>();

	PpcXml(int type, String name, String value, LinkedHashMap<String, String> attributes) {
		this.type = type; this.name = name; this.value = value; this.attributes = attributes;
	}

	/** The document's element (else null) */
	PpcXml root() { for (PpcXml c : children) if (c.type == ELEMENT) return c; return null; }
	/** DOM's getTextContent: the text and CDATA under it (not comments or processing instructions) */
	String text() {
		if (type == TEXT || type == CDATA || type == COMMENT || type == PROCESSING_INSTRUCTION) return value;
		StringBuilder b = new StringBuilder();
		append(b);
		return b.toString();
	}
	private void append(StringBuilder b) {
		for (PpcXml c : children) {
			if (c.type == TEXT || c.type == CDATA) b.append(c.value);
			else if (c.type == ELEMENT) c.append(b);
		}
	}

	/** The tree of a document's text (HzPullParser: DOCTYPE declares nothing, the predefined entities and character references) */
	static PpcXml parse(String text) throws XmlException {
		HzPullParser p = new HzPullParser(text);
		PpcXml doc = new PpcXml(DOCUMENT, "#document", null, null);
		ArrayList<PpcXml> open = new ArrayList<>();
		open.add(doc);
		StringBuilder pending = null; // adjacent text events are one text node
		while (p.hasNext()) {
			int e = p.next();
			PpcXml top = open.get(open.size() - 1);
			if (e == XmlIn.CHARACTERS || e == XmlIn.SPACE) {
				if (open.size() == 1) continue;
				if (pending == null) pending = new StringBuilder();
				pending.append(p.getText());
				continue;
			}
			if (pending != null) { top.children.add(new PpcXml(TEXT, "#text", pending.toString(), null)); pending = null; }
			switch (e) {
				case XmlIn.START_ELEMENT: {
					LinkedHashMap<String, String> a = new LinkedHashMap<>();
					for (int i = 0; i < p.getAttributeCount(); i++) a.put(p.attributeName(i), p.getAttributeValue(i));
					PpcXml x = new PpcXml(ELEMENT, p.qualifiedName(), null, a);
					top.children.add(x);
					open.add(x);
					break;
				}
				case XmlIn.END_ELEMENT: if (open.size() > 1) open.remove(open.size() - 1); break;
				case XmlIn.CDATA: top.children.add(new PpcXml(CDATA, "#cdata-section", p.getText(), null)); break;
				case XmlIn.COMMENT: top.children.add(new PpcXml(COMMENT, "#comment", p.getText(), null)); break;
				case XmlIn.PROCESSING_INSTRUCTION: {
					String t = p.processingInstruction();
					int sp = 0;
					while (sp < t.length() && !Character.isWhitespace(t.charAt(sp))) sp++;
					int d = sp;
					while (d < t.length() && Character.isWhitespace(t.charAt(d))) d++;
					top.children.add(new PpcXml(PROCESSING_INSTRUCTION, t.substring(0, sp), t.substring(d), null));
					break;
				}
				case XmlIn.DTD: {
					String t = p.getText(); // <!DOCTYPE name ...>
					int i = t.startsWith("<!DOCTYPE") ? 9 : 0;
					while (i < t.length() && Character.isWhitespace(t.charAt(i))) i++;
					int j = i;
					while (j < t.length() && !Character.isWhitespace(t.charAt(j)) && t.charAt(j) != '>' && t.charAt(j) != '[') j++;
					top.children.add(new PpcXml(DOCUMENT_TYPE, t.substring(i, j), null, null));
					break;
				}
				default: break;
			}
		}
		if (doc.root() == null) throw new XmlException("Premature end of file.", true, null);
		return doc;
	}
}
