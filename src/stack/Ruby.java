import java.util.ArrayList;
import java.util.List;

/**
 * A reading over characters of a field's text (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.1): the base starts at character
 * {@code start} (a Java index, as the style runs count) and is {@code length} characters long. A field keeps them apart from
 * its style runs, in start order, none overlapping (OField.rubyList; a background field's text on each card has its own:
 * OBgFieldData.rubyList).
 * <p>
 * Also the words' forms: the Aozora notation of rubyText ({@code |東京《とうきょう》}), the HTML of htmlText
 * ({@code <ruby>東京<rt>とうきょう</rt></ruby>}).
 */
final class Ruby {
	final int start, length;
	final String reading;

	Ruby(int start, int length, String reading) { this.start = start; this.length = length; this.reading = reading; }
	int end() { return start + length; }

	@Override public boolean equals(Object o) { return o instanceof Ruby r && r.start == start && r.length == length && r.reading.equals(reading); }
	@Override public int hashCode() { return (start * 31 + length) * 31 + reading.hashCode(); }
	@Override public String toString() { return start + "+" + length + ":" + reading; }

	/** The ruby whose base has character pos in it, or null */
	static Ruby at(List<Ruby> rubies, int pos) {
		if (rubies != null) for (Ruby r : rubies) if (pos >= r.start && pos < r.end()) return r;
		return null;
	}

	/** Whether any ruby is left (null or empty: none) */
	static boolean any(List<Ruby> rubies) { return rubies != null && !rubies.isEmpty(); }

	/** The rubies that fit the text (a base past its end or across a line break is dropped: an older reader changed the text) */
	static ArrayList<Ruby> fitted(List<Ruby> rubies, String text) {
		ArrayList<Ruby> out = new ArrayList<>();
		if (rubies == null) return out;
		int n = text == null ? 0 : text.length(), last = -1;
		for (Ruby r : sorted(rubies)) {
			if (r.length <= 0 || r.start < 0 || r.end() > n || r.start < last || r.reading.isEmpty()) continue;
			if (text.substring(r.start, r.end()).indexOf('\n') >= 0 || text.substring(r.start, r.end()).indexOf('\r') >= 0) continue;
			out.add(r);
			last = r.end();
		}
		return out;
	}

	static ArrayList<Ruby> sorted(List<Ruby> rubies) {
		ArrayList<Ruby> s = new ArrayList<>(rubies);
		s.sort((a, b) -> Integer.compare(a.start, b.start));
		return s;
	}

	/**
	 * The rubies once characters [start, oldEnd) became insLen new ones (§6.1): a ruby after the change moves with it, one
	 * before stays, one whose base the change touches inside is gone (its base changed, so would its reading). Characters
	 * typed right after a base are not in it, nor ones typed right before it.
	 */
	static ArrayList<Ruby> spliced(List<Ruby> rubies, int start, int oldEnd, int insLen) {
		ArrayList<Ruby> out = new ArrayList<>();
		if (rubies == null) return out;
		int delta = insLen - (oldEnd - start);
		for (Ruby r : rubies) {
			if (oldEnd <= r.start && !(oldEnd == r.start && start < r.start)) out.add(new Ruby(r.start + delta, r.length, r.reading));
			else if (start >= r.end()) out.add(r);
			// (else the change reaches into the base, or covers it: the ruby goes)
		}
		return out;
	}

	/** Sets the reading of characters [start, end) (empty: takes the rubies there off): the rubies it overlaps go */
	static ArrayList<Ruby> set(List<Ruby> rubies, int start, int end, String reading) {
		ArrayList<Ruby> out = new ArrayList<>();
		if (rubies != null) for (Ruby r : rubies) if (r.end() <= start || r.start >= end) out.add(r);
		if (reading != null && !reading.isEmpty() && end > start) out.add(new Ruby(start, end - start, reading));
		return sorted(out);
	}

	/** The reading of characters [start, end): one ruby's reading when exactly one covers them all, "" when none is there,
	 *  "mixed" when they lie under different rubies or partly under none */
	static String over(List<Ruby> rubies, int start, int end) {
		if (end <= start) end = start + 1;
		Ruby first = at(rubies, start);
		for (int p = start; p < end; p++) if (at(rubies, p) != first) return "mixed";
		return first == null ? "" : first.reading;
	}

	// ---------------------------------------------------------------- the Aozora notation (rubyText)

	/** 漢字 for the notation without |: a CJK ideograph, 々 〆 ヶ ヵ 〇 */
	static boolean kanji(char c) {
		return c >= 0x4E00 && c <= 0x9FFF || c >= 0x3400 && c <= 0x4DBF || c >= 0xF900 && c <= 0xFAFF || c == '々' || c == '〆' || c == 'ヶ' || c == 'ヵ' || c == '〇';
	}

	/** The text with its rubies in the Aozora notation: |base《reading》 (the | left out when the base is the kanji just
	 *  before 《); a 《 of the text itself written |《 */
	static String toNotation(String text, List<Ruby> rubies) {
		if (text == null) text = "";
		StringBuilder b = new StringBuilder();
		int at = 0;
		for (Ruby r : fitted(rubies, text)) {
			appendPlain(b, text, at, r.start);
			String base = text.substring(r.start, r.end());
			boolean allKanji = true;
			for (int k = 0; k < base.length(); k++) if (!kanji(base.charAt(k))) allKanji = false;
			// (without the bar the base would take the kanji before it too)
			boolean bare = allKanji && (r.start == 0 || !kanji(text.charAt(r.start - 1)) || b.length() > 0 && b.charAt(b.length() - 1) == '》');
			if (!bare) b.append('|');
			b.append(base).append('《').append(r.reading).append('》');
			at = r.end();
		}
		appendPlain(b, text, at, text.length());
		return b.toString();
	}
	private static void appendPlain(StringBuilder b, String text, int from, int to) {
		for (int k = from; k < to; k++) {
			char c = text.charAt(k);
			if (c == '《' || c == '|' || c == '｜') b.append('|');
			b.append(c);
		}
	}

	/** The text and its rubies from the Aozora notation: {text, ArrayList<Ruby>} */
	static Object[] fromNotation(String notation) {
		StringBuilder text = new StringBuilder();
		ArrayList<Ruby> rubies = new ArrayList<>();
		int barAt = -1; // where the base after a | starts in text
		String s = notation == null ? "" : notation;
		for (int k = 0; k < s.length(); k++) {
			char c = s.charAt(k);
			if ((c == '|' || c == '｜') && k + 1 < s.length()) {
				char next = s.charAt(k + 1);
				if (next == '《' || next == '|' || next == '｜') { text.append(next); k++; continue; } // |《 is a 《 of the text
				barAt = text.length();
				continue;
			}
			if (c == '《') {
				int close = s.indexOf('》', k + 1);
				if (close > k) {
					String reading = s.substring(k + 1, close);
					int from = barAt;
					if (from < 0) {
						from = text.length();
						while (from > 0 && kanji(text.charAt(from - 1))) from--;
					}
					if (from < text.length() && !reading.isEmpty()) {
						// (one ruby per base: a ruby right after another's base does not take it)
						int last = rubies.isEmpty() ? 0 : rubies.get(rubies.size() - 1).end();
						from = Math.max(from, last);
						if (from < text.length()) rubies.add(new Ruby(from, text.length() - from, reading));
					}
					barAt = -1;
					k = close;
					continue;
				}
			}
			if (c == '\n' || c == '\r') barAt = -1;
			text.append(c);
		}
		return new Object[] {text.toString(), fitted(rubies, text.toString())};
	}

	// ---------------------------------------------------------------- HTML (htmlText)

	/** One line's characters as HTML: < > & as entities, other non-ASCII as numbers (TUtil.htmlOfText's) */
	private static void appendHtml(StringBuilder b, String s) {
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '<') b.append("&lt;"); else if (c == '>') b.append("&gt;"); else if (c == '&') b.append("&amp;");
			else if (c > 126) b.append("&#").append((int) c).append(';');
			else b.append(c);
		}
	}

	/** The text as OpenXTalk's htmlText (a paragraph a line), its rubies as <ruby>base<rt>reading</rt></ruby> */
	static String toHtml(String text, List<Ruby> rubies) {
		if (text == null || text.isEmpty()) return "";
		List<Ruby> fit = fitted(rubies, text);
		StringBuilder html = new StringBuilder("<p>");
		int ri = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') continue;
			if (c == '\n' || c == '\r') { html.append("</p><p>"); continue; }
			if (ri < fit.size() && fit.get(ri).start == i) {
				Ruby r = fit.get(ri++);
				html.append("<ruby>");
				appendHtml(html, text.substring(r.start, r.end()));
				html.append("<rt>");
				appendHtml(html, r.reading);
				html.append("</rt></ruby>");
				i = r.end() - 1;
				continue;
			}
			appendHtml(html, String.valueOf(c));
		}
		return html.append("</p>").toString();
	}

	/** The text and rubies of HTML: <ruby>base<rt>reading</rt></ruby> read (<rp> dropped), the rest as TUtil.textOfHtml */
	static Object[] fromHtml(String html, java.util.function.UnaryOperator<String> textOfHtml) {
		ArrayList<Ruby> rubies = new ArrayList<>();
		if (html == null) return new Object[] {"", rubies};
		html = html.replaceAll("(?is)<\\s*rp\\b[^>]*>.*?<\\s*/\\s*rp\\s*>", "");
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?is)<\\s*ruby\\b[^>]*>(.*?)<\\s*/\\s*ruby\\s*>").matcher(html);
		StringBuilder text = new StringBuilder();
		int at = 0;
		while (m.find()) {
			text.append(textOfHtml.apply(html.substring(at, m.start()) + "\u0001"));
			text.setLength(text.length() - 1); // (the mark keeps the lines' ends: textOfHtml drops trailing returns)
			String inside = m.group(1);
			java.util.regex.Matcher rt = java.util.regex.Pattern.compile("(?is)<\\s*rt\\b[^>]*>(.*?)(?:<\\s*/\\s*rt\\s*>|$)").matcher(inside);
			StringBuilder base = new StringBuilder(), reading = new StringBuilder();
			int b = 0;
			while (rt.find()) { base.append(inside, b, rt.start()); reading.append(rt.group(1)); b = rt.end(); }
			base.append(inside.substring(b));
			String baseText = textOfHtml.apply(base.toString()), readingText = textOfHtml.apply(reading.toString());
			if (!baseText.isEmpty() && !readingText.isEmpty() && baseText.indexOf('\n') < 0) rubies.add(new Ruby(text.length(), baseText.length(), readingText));
			text.append(baseText);
			at = m.end();
		}
		text.append(textOfHtml.apply(html.substring(at)));
		return new Object[] {text.toString(), fitted(rubies, text.toString())};
	}

	/** The text with each reading in parentheses after its base, 漢字(かんじ): what a screen reader is given, and an export
	 *  that has no ruby */
	static String withReadings(String text, List<Ruby> rubies) {
		if (text == null) return "";
		StringBuilder b = new StringBuilder();
		int at = 0;
		for (Ruby r : fitted(rubies, text)) {
			b.append(text, at, r.end()).append('(').append(r.reading).append(')');
			at = r.end();
		}
		return b.append(text.substring(at)).toString();
	}

	/** The part of a ruby's reading over characters [from, to) of its base: all of it over the whole base, else the same share
	 *  (a base longer than a line, broken: §6.2) */
	static String part(Ruby r, int from, int to) {
		if (from <= r.start && to >= r.end()) return r.reading;
		int n = r.length, len = r.reading.length();
		int a = Math.max(0, Math.min(len, Math.round((float) (from - r.start) * len / n)));
		int b = Math.max(a, Math.min(len, Math.round((float) (to - r.start) * len / n)));
		return r.reading.substring(a, b);
	}
	/** A reading's size: half the base's, at least 6 points (§6.2); scale: the drawing's whole magnification */
	static int size(int textSize, int scale) { return Math.max(6 * Math.max(1, scale), textSize / 2); }
	/** Where character k of a base widened by pad starts, past the width of the characters before it (each character's
	 *  share of the room: §6.2) */
	static int share(int pad, int k, int n) { return pad > 0 && n > 0 ? pad * k / n : 0; }

	/** A list of its own (null stays null): a field's list handed to another holder */
	static ArrayList<Ruby> copy(List<Ruby> rubies) { return rubies == null ? null : new ArrayList<>(rubies); }
}
