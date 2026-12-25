package hzawt;

import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Faster stand-ins for String methods that are slow in the browser (TeaVM's class library), each with the JDK's result
 * exactly. WasmRewrite points the core's calls of them here when the wasm is built; nothing calls this on the JVM.
 * <ul>
 * <li>matches, split, replaceAll, replaceFirst compiled their regular expression on every call (the JDK's documented
 *     equivalents with Pattern.compile): here a Pattern is compiled once per expression text. In Chrome a
 *     {@code w.matches("char|word|item")} was ~0.9 us, most of it compiling; the interpreter calls such tests per word.
 * <li>equalsIgnoreCase, toLowerCase, toUpperCase: ASCII text is compared or changed here (a string with nothing to change
 *     is returned as it is, as the JDK does); any other text goes to the JDK's method.
 * </ul>
 * One thread only (the player's): the cache is a plain map.
 */
public final class HzFast {
	private HzFast() {}

	private static final int MAX_PATTERNS = 512;
	private static final HashMap<String, Pattern> PATTERNS = new HashMap<>();

	private static Pattern pattern(String regex) {
		Pattern p = PATTERNS.get(regex);
		if (p == null) {
			p = Pattern.compile(regex); // a bad expression throws as String.matches would, and is not kept
			if (PATTERNS.size() >= MAX_PATTERNS) PATTERNS.clear(); // texts made at run time: never grows without end
			PATTERNS.put(regex, p);
		}
		return p;
	}

	public static boolean matches(String s, String regex) {
		if (s == null) throw new NullPointerException();
		return pattern(regex).matcher(s).matches();
	}

	public static String[] split(String s, String regex) { return split(s, regex, 0); }

	public static String[] split(String s, String regex, int limit) {
		if (s == null) throw new NullPointerException();
		return pattern(regex).split(s, limit);
	}

	public static String replaceAll(String s, String regex, String replacement) {
		if (s == null) throw new NullPointerException();
		return pattern(regex).matcher(s).replaceAll(replacement);
	}

	public static String replaceFirst(String s, String regex, String replacement) {
		if (s == null) throw new NullPointerException();
		return pattern(regex).matcher(s).replaceFirst(replacement);
	}

	/** TeaVM's String.compareToIgnoreCase exactly (each char by Character.toLowerCase, then the lengths), as a static call: the
	 *  virtual one trapped on an empty vtable slot in a player built with TalkJit's ahead-of-time code */
	public static int compareToIgnoreCase(String a, String b) {
		if (a == null) throw new NullPointerException();
		if (a == b) return 0;
		int n = Math.min(a.length(), b.length());
		for (int i = 0; i < n; i++) {
			char x = Character.toLowerCase(a.charAt(i)), y = Character.toLowerCase(b.charAt(i));
			if (x - y != 0) return x - y;
		}
		return a.length() - b.length();
	}

	/** s.intern() (WasmRewrite): TeaVM's native intern() result has no class in its analysis; the phi with s gives it String,
	 *  so the String methods called on interned strings are filled into the vtable. Always the interned string. */
	public static String intern(String s) {
		String t = s.intern();
		return t != null ? t : s;
	}

	public static boolean equalsIgnoreCase(String a, String b) {
		if (a == null) throw new NullPointerException();
		if (a == b) return true;
		if (b == null) return false;
		int n = a.length();
		if (n != b.length()) return false;
		for (int i = 0; i < n; i++) {
			char x = a.charAt(i), y = b.charAt(i);
			if (x == y) continue;
			if ((x | y) >= 0x80) return a.equalsIgnoreCase(b); // the rest as the JDK compares it
			if (x >= 'A' && x <= 'Z') x += 32;
			if (y >= 'A' && y <= 'Z') y += 32;
			if (x != y) return false;
		}
		return true;
	}

	/** -1: ASCII with nothing to change, the index of the first upper case letter, or -2: not ASCII */
	private static int firstUpper(String s) {
		int at = -1;
		for (int i = 0, n = s.length(); i < n; i++) {
			char c = s.charAt(i);
			if (c >= 0x80) return -2;
			if (at < 0 && c >= 'A' && c <= 'Z') at = i;
		}
		return at;
	}

	private static int firstLower(String s) {
		int at = -1;
		for (int i = 0, n = s.length(); i < n; i++) {
			char c = s.charAt(i);
			if (c >= 0x80) return -2;
			if (at < 0 && c >= 'a' && c <= 'z') at = i;
		}
		return at;
	}

	public static String toLowerCase(String s) {
		if (!plainCaseLocale(Locale.getDefault())) return s.toLowerCase();
		int at = firstUpper(s);
		if (at == -1) return s;
		if (at == -2) return s.toLowerCase();
		char[] c = s.toCharArray();
		for (int i = at; i < c.length; i++) if (c[i] >= 'A' && c[i] <= 'Z') c[i] += 32;
		return new String(c);
	}

	/** Locale rules (Turkish dotless i, Lithuanian) touch only letters that ASCII text has with them: those go to the JDK. */
	public static String toLowerCase(String s, Locale locale) {
		if (!plainCaseLocale(locale)) return s.toLowerCase(locale);
		int at = firstUpper(s);
		if (at == -1) return s;
		if (at == -2) return s.toLowerCase(locale);
		char[] c = s.toCharArray();
		for (int i = at; i < c.length; i++) if (c[i] >= 'A' && c[i] <= 'Z') c[i] += 32;
		return new String(c);
	}

	public static String toUpperCase(String s) {
		if (!plainCaseLocale(Locale.getDefault())) return s.toUpperCase();
		int at = firstLower(s);
		if (at == -1) return s;
		if (at == -2) return s.toUpperCase();
		char[] c = s.toCharArray();
		for (int i = at; i < c.length; i++) if (c[i] >= 'a' && c[i] <= 'z') c[i] -= 32;
		return new String(c);
	}

	public static String toUpperCase(String s, Locale locale) {
		if (!plainCaseLocale(locale)) return s.toUpperCase(locale);
		int at = firstLower(s);
		if (at == -1) return s;
		if (at == -2) return s.toUpperCase(locale);
		char[] c = s.toCharArray();
		for (int i = at; i < c.length; i++) if (c[i] >= 'a' && c[i] <= 'z') c[i] -= 32;
		return new String(c);
	}

	private static boolean plainCaseLocale(Locale locale) {
		String l = locale.getLanguage();
		return !(l.equals("tr") || l.equals("az") || l.equals("lt"));
	}
}
