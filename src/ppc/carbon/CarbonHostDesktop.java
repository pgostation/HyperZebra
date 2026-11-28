import java.text.BreakIterator;
import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;

/** CarbonHost on the desktop: the JDK's BreakIterator, Collator, DOM and SimpleTimeZone, as CarbonLib's managers used them before. */
final class CarbonHostDesktop extends CarbonHost {
	CarbonHostDesktop() {}
	@Override Breaks breaks(int kind, Locale locale, String text) {
		BreakIterator bi = kind == CHARACTER ? (locale == null ? BreakIterator.getCharacterInstance() : BreakIterator.getCharacterInstance(locale))
			: kind == WORD ? (locale == null ? BreakIterator.getWordInstance() : BreakIterator.getWordInstance(locale))
			: (locale == null ? BreakIterator.getLineInstance() : BreakIterator.getLineInstance(locale));
		bi.setText(text);
		return new Breaks() {
			@Override public int following(int offset) { return bi.following(offset); }
			@Override public int preceding(int offset) { return bi.preceding(offset); }
			@Override public boolean isBoundary(int offset) { return bi.isBoundary(offset); }
			@Override public int next() { return bi.next(); }
		};
	}
	private static Collator jdkCollator(Locale locale, int strength, boolean decompose) {
		Collator c = locale == null ? Collator.getInstance() : Collator.getInstance(locale);
		c.setStrength(strength == SECONDARY ? Collator.SECONDARY : Collator.TERTIARY);
		if (decompose) c.setDecomposition(Collator.CANONICAL_DECOMPOSITION);
		return c;
	}
	@Override Comparator<String> collator(Locale locale, int strength, boolean decompose) { Collator c = jdkCollator(locale, strength, decompose); return c::compare; }
	@Override byte[] collationKey(Locale locale, String text) { return jdkCollator(locale, TERTIARY, true).getCollationKey(text).toByteArray(); }
	@Override PpcXml parseXml(byte[] data, boolean expandEntities) throws Exception {
		javax.xml.parsers.DocumentBuilderFactory f = XmlSafe.dom();
		f.setValidating(false); f.setNamespaceAware(false); f.setExpandEntityReferences(expandEntities); f.setCoalescing(false);
		return of(f.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(data)));
	}
	@Override PpcXml parseXml(String text) throws Exception {
		javax.xml.parsers.DocumentBuilderFactory f = XmlSafe.dom();
		f.setValidating(false); f.setNamespaceAware(false); f.setExpandEntityReferences(false);
		return of(f.newDocumentBuilder().parse(new org.xml.sax.InputSource(new java.io.StringReader(text))));
	}
	/** A DOM node and what is under it as a PpcXml tree (the DOM's node types and names) */
	private static PpcXml of(org.w3c.dom.Node n) {
		java.util.LinkedHashMap<String, String> attrs = null;
		if (n.getNodeType() == org.w3c.dom.Node.ELEMENT_NODE) {
			attrs = new java.util.LinkedHashMap<>();
			org.w3c.dom.NamedNodeMap m = n.getAttributes();
			for (int i = 0; i < m.getLength(); i++) attrs.put(m.item(i).getNodeName(), m.item(i).getNodeValue());
		}
		PpcXml x = new PpcXml(n.getNodeType(), n.getNodeName(), n.getNodeValue(), attrs);
		for (org.w3c.dom.Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) x.children.add(of(c));
		return x;
	}
	@Override byte[] randomUuid() {
		java.util.UUID u = java.util.UUID.randomUUID();
		java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(16); b.putLong(u.getMostSignificantBits()); b.putLong(u.getLeastSignificantBits());
		return b.array();
	}
	@Override byte directionality(int c) { return Character.getDirectionality(c); }
	@Override java.awt.Shape glyphOutline(java.awt.font.GlyphVector g, int index) { return g.getGlyphOutline(index); }
	@Override java.util.TimeZone fixedZone(int offsetMillis, String id) { return new java.util.SimpleTimeZone(offsetMillis, id); }
}
