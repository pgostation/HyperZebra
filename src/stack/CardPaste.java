import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Paste Card into another stack, for the desktop (CardClipboard) and the headless and browser players (HeadlessMenus): the
 * card brings its background, as in HyperCard, once for all the cards of it that are pasted; and the font and style numbers
 * in the copied XML, which are places in the source stack's tables, become the ones of the stack it goes to.
 */
final class CardPaste {
	private CardPaste() {}

	private static final Pattern FONT = Pattern.compile("(<textFontID>)(\\d+)(</textFontID>)");
	private static final Pattern RUN = Pattern.compile("(<stylerun>\\s*<offset>-?\\d+</offset>\\s*<id>)(\\d+)(</id>)");

	/** A stack's font table: number → name. Taken after the XML is written, which adds the fonts its parts use */
	static Map<Integer, String> fonts(OStack st) {
		Map<Integer, String> out = new HashMap<>();
		if (st != null && st.fontList != null) for (OStack.fontClass f : st.fontList) out.put(f.id, f.name);
		return out;
	}
	/** A stack's style table: {number, style, font, size, colour} each */
	static List<int[]> styles(OStack st) {
		List<int[]> out = new ArrayList<>();
		if (st != null && st.styleList != null) for (OStack.styleClass s : st.styleList) out.add(new int[] {s.id, s.style, s.font, s.size, s.color});
		return out;
	}

	/** The copied XML with the font and style numbers of {@code to}, whose tables get what they do not have yet */
	static String renumbered(String xml, OStack to, Map<Integer, String> fonts, List<int[]> styles) {
		if (xml == null) return null;
		Map<Integer, Integer> made = new HashMap<>();
		return numbers(RUN, numbers(FONT, xml, id -> font(id, to, fonts)), id -> {
			Integer now = made.get(id);
			if (now == null) {
				now = id;
				for (int[] s : styles) if (s[0] == id) { now = to.addRawTextStyle(s[1], s[2] < 0 ? s[2] : font(s[2], to, fonts), s[3], s[4]); break; }
				made.put(id, now);
			}
			return now;
		});
	}
	/** The number in each match (its group 2) changed; a loop, as the browser's Matcher has no replaceAll with a function */
	private static String numbers(Pattern pattern, String xml, java.util.function.IntUnaryOperator change) {
		StringBuilder out = new StringBuilder(xml.length());
		Matcher m = pattern.matcher(xml);
		int at = 0;
		while (m.find()) {
			out.append(xml, at, m.start(2)).append(change.applyAsInt(Integer.parseInt(m.group(2))));
			at = m.end(2);
		}
		return out.append(xml, at, xml.length()).toString();
	}
	private static int font(int id, OStack to, Map<Integer, String> fonts) {
		String name = fonts.get(id);
		return name == null ? id : to.partFontId(name);
	}

	/** What tells a background from another with the same number: its name and its parts and their places (not the texts,
	 *  which are the card's on show) */
	static String signature(OBackground bg) {
		StringBuilder s = new StringBuilder(String.valueOf(bg.name));
		for (Object o : bg.partsList.toArray())
			if (o instanceof OObject p && !p.spawned) s.append('\n').append(p.objectType).append(' ').append(p.id).append(' ').append(p.name)
				.append(' ').append(p.left).append(',').append(p.top).append(',').append(p.width).append(',').append(p.height);
		return s.toString();
	}

	/** Per stack: the backgrounds pasted into it, by where each came from */
	private static final Map<OStack, Map<String, Integer>> PASTED = new WeakHashMap<>();

	/** The background another stack's card belongs on when it is here: the stacks are copies of each other, or a card of that
	 *  background was pasted before. Null: not here */
	static OBackground known(OStack to, String origin, int id, String signature) {
		Integer pasted;
		synchronized (PASTED) { pasted = PASTED.getOrDefault(to, Map.of()).get(origin(origin, id, signature)); }
		for (OBackground bg : to.bgCacheList)
			if (pasted != null && bg.id == pasted || bg.id == id && signature(bg).equals(signature)) return bg;
		return null;
	}
	static void remember(OStack to, String origin, int id, String signature, OBackground bg) {
		synchronized (PASTED) { PASTED.computeIfAbsent(to, k -> new HashMap<>()).put(origin(origin, id, signature), bg.id); }
	}
	private static String origin(String origin, int id, String signature) { return origin + "\n" + id + "\n" + signature; }

	/** The copied background under a new id, after the one of that id (its pictures are the caller's to put) */
	static OBackground background(OStack st, String xml, String name, int after) throws Exception {
		OBackground bg = new OBackground(st);
		XmlIn reader = XmlText.decodingReader(Platform.get().xmlIn(new StringReader(xml)));
		while (reader.hasNext()) if (reader.next() == XmlIn.START_ELEMENT && reader.getLocalName().equals("background")) break;
		bg.readXML(reader);
		bg.id = st.newCardOrBgId();
		bg.name = name;
		bg.changed = true;
		st.AddNewBgAfter(bg, after);
		return bg;
	}
}
