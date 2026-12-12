/**
 * An XmlOut that starts every child element on a line of its own (a line feed before it, and before the end tag of an element
 * that has element children). The 3D scenes are written through it (a scene3D shape, a card's or background's 3D space), so
 * the git text form can lay their nodes out one per line and keep them as JSON (StackText, 3D-BASIC-SPEC-ja.md §6.1). The
 * readers skip the whitespace; the other parts keep their usual one-line form.
 */
final class LinedXmlOut extends XmlOut {
	private final XmlOut out;
	/** Per open element (from the first one written here): whether it has element children */
	private final java.util.ArrayList<Boolean> open = new java.util.ArrayList<>();

	LinedXmlOut(XmlOut out) { this.out = out; }

	private void child() throws XmlException {
		if (open.isEmpty()) return;
		open.set(open.size() - 1, Boolean.TRUE);
		out.writeCharacters("\n");
	}

	@Override void writeStartDocument(String encoding, String version) throws XmlException { out.writeStartDocument(encoding, version); }
	@Override void writeEndDocument() throws XmlException { out.writeEndDocument(); }
	@Override void writeStartElement(String name) throws XmlException { child(); open.add(Boolean.FALSE); out.writeStartElement(name); }
	@Override void writeEmptyElement(String name) throws XmlException { child(); out.writeEmptyElement(name); }
	@Override void writeEndElement() throws XmlException {
		if (!open.isEmpty() && open.remove(open.size() - 1)) out.writeCharacters("\n");
		out.writeEndElement();
	}
	@Override void writeAttribute(String name, String value) throws XmlException { out.writeAttribute(name, value); }
	@Override void writeCharacters(String text) throws XmlException { out.writeCharacters(text); }
	@Override void flush() throws XmlException { out.flush(); }
	@Override void close() throws XmlException { out.close(); }
}
