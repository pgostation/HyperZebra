import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;

/**
 * What CarbonLib's managers ask of the Java around them that the browser's class library does not have: text breaks
 * (java.text.BreakIterator), collation (java.text.Collator), XML trees (the JDK's DOM). On the desktop CarbonHostDesktop
 * (found by name) answers with those JDK classes, as the managers did before; here (the browser's classic player) with
 * plain code: grapheme clusters, word and line breaks by character classes, a three-level order (letters, accents, case),
 * and the core's own XML parser (HzPullParser).
 */
class CarbonHost {
	static final CarbonHost IMPL = find();
	private static CarbonHost find() {
		// -Dhz.portable68k=true: the browser player's parts on a JVM too (tests of the player's path)
		if (Boolean.getBoolean("hz.portable68k")) return new CarbonHost();
		try { return (CarbonHost) Class.forName("CarbonHostDesktop").getDeclaredConstructor().newInstance(); }
		catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return new CarbonHost(); }
	}

	/** BreakIterator.DONE */
	static final int DONE = -1;
	static final int CHARACTER = 0, WORD = 1, LINE = 2;
	/** Collator strengths */
	static final int SECONDARY = 1, TERTIARY = 2;

	/** The breaks of one text (a BreakIterator over it) */
	interface Breaks {
		/** The first break after offset, or DONE */
		int following(int offset);
		/** The last break before offset, or DONE */
		int preceding(int offset);
		boolean isBoundary(int offset);
		/** The breaks in order from the start (after 0), DONE at the end */
		int next();
	}

	/** The breaks of kind (CHARACTER, WORD, LINE) in text; locale null: the default one */
	Breaks breaks(int kind, Locale locale, String text) { return new Found(text, kind == CHARACTER ? characters(text) : kind == WORD ? words(text) : lines(text)); }

	/** A collator's order; locale null: the default; decompose: canonical decomposition first */
	Comparator<String> collator(Locale locale, int strength, boolean decompose) {
		return (a, b) -> compareKeys(key(a, strength), key(b, strength));
	}
	/** A tertiary collation key's bytes (the order of the keys is the collator's) */
	byte[] collationKey(Locale locale, String text) {
		String k = key(text, TERTIARY);
		byte[] b = new byte[k.length() * 2];
		for (int i = 0; i < k.length(); i++) { b[2 * i] = (byte) (k.charAt(i) >> 8); b[2 * i + 1] = (byte) k.charAt(i); }
		return b;
	}

	/** XML as a tree (no validation, no external DTD); expandEntities: entity references become their text (DOM's setting) */
	PpcXml parseXml(byte[] data, boolean expandEntities) throws Exception { return PpcXml.parse(HzPullParser.decode(data)); }
	PpcXml parseXml(String text) throws Exception { return PpcXml.parse(text); }

	/** A time zone a fixed offset from GMT named id (SimpleTimeZone on the desktop) */
	java.util.TimeZone fixedZone(int offsetMillis, String id) {
		int m = Math.abs(offsetMillis) / 60000;
		return java.util.TimeZone.getTimeZone("GMT" + (offsetMillis < 0 ? "-" : "+") + (m / 60 < 10 ? "0" : "") + m / 60 + ":" + (m % 60 < 10 ? "0" : "") + m % 60);
	}

	/** ByteArrayOutputStream.writeBytes (the browser's class library has only write(b, off, len)) */
	static void write(java.io.ByteArrayOutputStream out, byte[] b) { out.write(b, 0, b.length); }
	/** A random (version 4) UUID's 16 bytes */
	byte[] randomUuid() {
		byte[] u = new byte[16];
		new java.util.Random().nextBytes(u);
		u[6] = (byte) (u[6] & 0x0f | 0x40); u[8] = (byte) (u[8] & 0x3f | 0x80);
		return u;
	}
	/** Character.getDirectionality: the classes TextCommon's categories need, by ranges */
	byte directionality(int c) {
		if (c == '\n' || c == '\r' || c == 0x1c || c == 0x1d || c == 0x1e || c == 0x85 || c == 0x2029) return Character.DIRECTIONALITY_PARAGRAPH_SEPARATOR;
		if (c == '\t' || c == 0x0b || c == 0x1f) return Character.DIRECTIONALITY_SEGMENT_SEPARATOR;
		if (c == ' ' || c == 0x0c || c == 0x2028 || c == 0x3000 || c >= 0x2000 && c <= 0x200a) return Character.DIRECTIONALITY_WHITESPACE;
		if (c >= '0' && c <= '9' || c == 0xb2 || c == 0xb3 || c == 0xb9 || c >= 0xff10 && c <= 0xff19) return Character.DIRECTIONALITY_EUROPEAN_NUMBER;
		if (c == '+' || c == '-') return Character.DIRECTIONALITY_EUROPEAN_NUMBER_SEPARATOR;
		if ("#$%\u00a2\u00a3\u00a4\u00a5\u00b0\u00b1\u2030\u20ac".indexOf(c) >= 0) return Character.DIRECTIONALITY_EUROPEAN_NUMBER_TERMINATOR;
		if (c >= 0x0660 && c <= 0x0669 || c >= 0x06f0 && c <= 0x06f9) return Character.DIRECTIONALITY_ARABIC_NUMBER;
		if (c == ',' || c == '.' || c == ':' || c == '/' || c == 0xa0) return Character.DIRECTIONALITY_COMMON_NUMBER_SEPARATOR;
		int t = Character.getType(c);
		if (t == Character.NON_SPACING_MARK || t == Character.ENCLOSING_MARK) return Character.DIRECTIONALITY_NONSPACING_MARK;
		if (c >= 0x0590 && c <= 0x05ff || c >= 0x07c0 && c <= 0x085f || c >= 0xfb1d && c <= 0xfb4f) return Character.DIRECTIONALITY_RIGHT_TO_LEFT;
		if (c >= 0x0600 && c <= 0x07bf || c >= 0x0860 && c <= 0x08ff || c >= 0xfb50 && c <= 0xfdff || c >= 0xfe70 && c <= 0xfeff) return Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC;
		if (c < 0x20 || c == 0x7f || t == Character.FORMAT) return Character.DIRECTIONALITY_BOUNDARY_NEUTRAL;
		if (Character.isLetter(c) || t == Character.COMBINING_SPACING_MARK || c >= 0x2160 && c <= 0x2188) return Character.DIRECTIONALITY_LEFT_TO_RIGHT;
		return Character.DIRECTIONALITY_OTHER_NEUTRALS;
	}
	/** A glyph's outline (GlyphVector.getGlyphOutline): none here (the browser's fonts give no outlines) */
	java.awt.Shape glyphOutline(java.awt.font.GlyphVector g, int index) { return new java.awt.geom.Path2D.Double(); }

	// ---- the plain versions

	private static final class Found implements Breaks {
		final int[] at; int cursor;
		Found(String text, int[] at) { this.at = at; }
		@Override public int following(int offset) { for (int b : at) if (b > offset) return b; return DONE; }
		@Override public int preceding(int offset) { int r = DONE; for (int b : at) { if (b >= offset) break; r = b; } return r; }
		@Override public boolean isBoundary(int offset) { for (int b : at) if (b == offset) return true; return false; }
		@Override public int next() { while (cursor < at.length && at[cursor] == 0) cursor++; return cursor < at.length ? at[cursor++] : DONE; }
	}

	/** Whether code point c joins the cluster before it (marks, variation selectors, joiners, Hangul vowels and tails) */
	private static boolean extending(int c) {
		int t = Character.getType(c);
		return t == Character.NON_SPACING_MARK || t == Character.ENCLOSING_MARK || t == Character.COMBINING_SPACING_MARK
			|| c == 0x200d || c >= 0xfe00 && c <= 0xfe0f || c >= 0xe0100 && c <= 0xe01ef || c >= 0x1f3fb && c <= 0x1f3ff
			|| c >= 0x1160 && c <= 0x11ff || c == 0xff9e || c == 0xff9f;
	}
	static int[] characters(String s) {
		ArrayList<Integer> b = new ArrayList<>();
		b.add(0);
		int i = 0, n = s.length();
		while (i < n) {
			int c = s.codePointAt(i); i += Character.charCount(c);
			if (c == '\r' && i < n && s.charAt(i) == '\n') i++;
			else while (i < n) {
				int d = s.codePointAt(i);
				if (!extending(d)) break;
				i += Character.charCount(d);
				if (d == 0x200d && i < n) i += Character.charCount(s.codePointAt(i)); // a joined emoji
			}
			b.add(i);
		}
		return ints(b);
	}
	/** The class of a character for words: 1 letters and digits, 2 Hiragana, 3 Katakana, 4 ideographs, 5 white space, 0 other (alone) */
	private static int wordClass(int c) {
		if (Character.isWhitespace(c)) return 5;
		if (c >= 0x3040 && c <= 0x309f) return 2;
		if (c >= 0x30a0 && c <= 0x30ff || c >= 0xff66 && c <= 0xff9f) return 3;
		if (ideographic(c)) return 4;
		if (Character.isLetterOrDigit(c) || c == '_') return 1;
		return 0;
	}
	/** Character.isIdeographic: the CJK ideographs, the iteration marks and the compatibility ideographs */
	private static boolean ideographic(int c) {
		return c >= 0x3005 && c <= 0x3007 || c >= 0x3021 && c <= 0x3029 || c >= 0x3038 && c <= 0x303a || c >= 0x3400 && c <= 0x4dbf
			|| c >= 0x4e00 && c <= 0x9fff || c >= 0xf900 && c <= 0xfaff || c >= 0x20000 && c <= 0x3ffff;
	}
	static int[] words(String s) {
		int[] chars = characters(s);
		ArrayList<Integer> b = new ArrayList<>();
		b.add(0);
		int last = -1;
		for (int k = 0; k + 1 < chars.length; k++) {
			int at = chars[k], c = s.codePointAt(at), w = wordClass(c);
			// an apostrophe or a full stop between letters stays inside the word (don't, 3.14)
			if (w == 0 && last == 1 && (c == '\'' || c == '.' || c == 0x2019) && k + 2 < chars.length && wordClass(s.codePointAt(chars[k + 1])) == 1) w = 1;
			if (c == 0x30fc && (last == 2 || last == 3)) w = last; // the long vowel mark
			if (k > 0 && (w != last || w == 0)) b.add(at);
			last = w;
		}
		if (s.length() > 0) b.add(s.length());
		return ints(b);
	}
	/** Characters a line does not start with (closing punctuation, small kana, the long vowel mark) */
	private static boolean noStart(int c) {
		return ")]}>、。，．,.!?！？：；:;」』）】〕〉》ー・ぁぃぅぇぉっゃゅょァィゥェォッャュョ々".indexOf(c) >= 0 || c == 0xff9e || c == 0xff9f;
	}
	/** Characters a line does not end with (opening punctuation) */
	private static boolean noEnd(int c) { return "([{<「『（【〔〈《".indexOf(c) >= 0; }
	static int[] lines(String s) {
		int[] chars = characters(s);
		ArrayList<Integer> b = new ArrayList<>();
		b.add(0);
		for (int k = 1; k + 1 < chars.length; k++) {
			int at = chars[k], prev = s.codePointBefore(at), c = s.codePointAt(at);
			boolean brk;
			if (Character.isWhitespace(c)) brk = false;                                // white space hangs on the line before it
			else if (prev == '\n' || prev == '\r' || prev == 0x2028 || prev == 0x2029) brk = true;
			else if (Character.isWhitespace(prev)) brk = true;                         // after a run of white space
			else if (noStart(c) || noEnd(prev)) brk = false;
			else if (wide(prev) || wide(c)) brk = true;                                // between Japanese characters
			else brk = prev == '-' && Character.isLetter(c) && k > 1 && Character.isLetter(s.codePointBefore(chars[k - 1]));
			if (brk) b.add(at);
		}
		if (s.length() > 0) b.add(s.length());
		return ints(b);
	}
	private static boolean wide(int c) { int w = wordClass(c); return w == 2 || w == 3 || w == 4 || c >= 0x3000 && c <= 0x303f || c >= 0xff01 && c <= 0xff60; }
	private static int[] ints(ArrayList<Integer> l) { int[] r = new int[l.size()]; for (int i = 0; i < r.length; i++) r[i] = l.get(i); return r; }

	/** A collation key as text: the letters without accents and case, then the accents, then the case (each level after a 0) */
	static String key(String s, int strength) {
		String d = UnicodeNorm.normalize(s, UnicodeNorm.Form.NFD);
		StringBuilder base = new StringBuilder(), accents = new StringBuilder(), cases = new StringBuilder();
		for (int i = 0; i < d.length(); i++) {
			char c = d.charAt(i);
			int t = Character.getType(c);
			if (t == Character.NON_SPACING_MARK || t == Character.ENCLOSING_MARK || t == Character.COMBINING_SPACING_MARK) { accents.append(c); continue; }
			char lower = Character.toLowerCase(c);
			base.append(lower);
			accents.append('\u0001');
			cases.append(c == lower ? '\u0001' : '\u0002');
		}
		StringBuilder k = new StringBuilder(base).append('\u0000').append(accents);
		if (strength >= TERTIARY) k.append('\u0000').append(cases);
		return k.toString();
	}
	private static int compareKeys(String a, String b) { return a.compareTo(b); }

	// ---- dates without java.time (plists, the Data Browser)

	/** Days since 1970-01-01 of a date (proleptic Gregorian) */
	static long days(long y, int m, int d) {
		y -= m <= 2 ? 1 : 0;
		long era = Math.floorDiv(y, 400), yoe = y - era * 400, doy = (153L * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1, doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
		return era * 146097 + doe - 719468;
	}
	/** {year, month, day} of days since 1970-01-01 */
	static int[] date(long days) {
		long z = days + 719468, era = Math.floorDiv(z, 146097), doe = z - era * 146097, yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
		long doy = doe - (365 * yoe + yoe / 4 - yoe / 100), mp = (5 * doy + 2) / 153, d = doy - (153 * mp + 2) / 5 + 1, m = mp < 10 ? mp + 3 : mp - 9;
		return new int[]{(int) (yoe + era * 400 + (m <= 2 ? 1 : 0)), (int) m, (int) d};
	}
	/** Seconds since 1970 of an ISO 8601 date and time (Instant.parse: Z or an offset; fractions of a second) */
	static double parseInstant(String t) {
		t = t.trim();
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("([+-]?\\d{4,})-(\\d\\d)-(\\d\\d)T(\\d\\d):(\\d\\d)(?::(\\d\\d)(\\.\\d+)?)?(Z|[+-]\\d\\d:?\\d\\d)").matcher(t);
		if (!m.matches()) throw new IllegalArgumentException(t);
		long s = days(Long.parseLong(m.group(1).replace("+", "")), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))) * 86400L
			+ Integer.parseInt(m.group(4)) * 3600L + Integer.parseInt(m.group(5)) * 60L + (m.group(6) == null ? 0 : Integer.parseInt(m.group(6)));
		double f = m.group(7) == null ? 0 : Double.parseDouble("0" + m.group(7));
		String z = m.group(8);
		if (!z.equals("Z")) { String hm = z.substring(1).replace(":", ""); int off = Integer.parseInt(hm.substring(0, 2)) * 3600 + Integer.parseInt(hm.substring(2)) * 60; s -= z.charAt(0) == '-' ? -off : off; }
		return s + f;
	}
	/** An instant (milliseconds since 1970) as Instant.toString writes it without the fraction: 2001-01-01T00:00:00Z */
	static String instantText(long millis) {
		long s = Math.floorDiv(millis, 1000L), day = Math.floorDiv(s, 86400L), sec = s - day * 86400L;
		int[] d = date(day);
		return String.format("%04d-%02d-%02dT%02d:%02d:%02dZ", d[0], d[1], d[2], sec / 3600, sec / 60 % 60, sec % 60);
	}

	/** java.time.ZoneId.SHORT_IDS */
	static final java.util.Map<String, String> SHORT_IDS = new java.util.HashMap<>();
	static {
		String[] p = {"ACT", "Australia/Darwin", "AET", "Australia/Sydney", "AGT", "America/Argentina/Buenos_Aires", "ART", "Africa/Cairo",
			"AST", "America/Anchorage", "BET", "America/Sao_Paulo", "BST", "Asia/Dhaka", "CAT", "Africa/Harare", "CNT", "America/St_Johns",
			"CST", "America/Chicago", "CTT", "Asia/Shanghai", "EAT", "Africa/Addis_Ababa", "ECT", "Europe/Paris", "IET", "America/Indiana/Indianapolis",
			"IST", "Asia/Kolkata", "JST", "Asia/Tokyo", "MIT", "Pacific/Apia", "NET", "Asia/Yerevan", "NST", "Pacific/Auckland", "PLT", "Asia/Karachi",
			"PNT", "America/Phoenix", "PRT", "America/Puerto_Rico", "PST", "America/Los_Angeles", "SST", "Pacific/Guadalcanal", "VST", "Asia/Ho_Chi_Minh",
			"EST", "-05:00", "MST", "-07:00", "HST", "-10:00"};
		for (int i = 0; i < p.length; i += 2) SHORT_IDS.put(p[i], p[i + 1]);
	}
}
