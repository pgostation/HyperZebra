import hzawt.HzFast;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

/**
 * hzawt.HzFast (the wasm build's stand-ins for String methods, WasmRewrite) against the JDK's methods on the JVM: random
 * texts of ASCII, Latin-1, Greek (final sigma), Turkish i's, Japanese; a few locales; regular expressions with bad ones.
 *   javac -d <dir> tools/wasm-core/classlib/hzawt/HzFast.java tools/wasm-core/FastCheck.java && java -cp <dir> FastCheck [n]
 */
public class FastCheck {
	static final String CHARS = "aAzZmM09 _-.,:İıIiΣσςéÉßﬀ日本ｱİ\n\t";
	static final String[] REGEXES = {"char|character|word|item|line", "[0-9]{8}", ",", "\\s+", "(a)(b)?", "", "x*", "[", "(?i)i", "\\.", "a|"};
	static final Locale[] LOCALES = {Locale.ROOT, Locale.ENGLISH, Locale.JAPANESE, Locale.forLanguageTag("tr"), Locale.forLanguageTag("lt"), Locale.forLanguageTag("az")};
	static int failures;

	static String text(Random r) {
		int n = r.nextInt(8);
		StringBuilder b = new StringBuilder();
		boolean ascii = r.nextInt(3) > 0;
		for (int i = 0; i < n; i++) {
			char c = CHARS.charAt(r.nextInt(CHARS.length()));
			if (ascii && c >= 0x80) c = (char) ('A' + r.nextInt(58));
			b.append(c);
		}
		return b.toString();
	}

	interface Op { Object run() throws Exception; }
	static Object result(Op op) {
		try { Object o = op.run(); return o instanceof String[] ? Arrays.asList((String[]) o) : o; }
		catch (Exception e) { return e.getClass().getName(); }
	}
	static void same(String what, Op jdk, Op fast) {
		Object a = result(jdk), b = result(fast);
		if (!a.equals(b) && failures++ < 20) System.out.println("DIFF " + what + ": jdk " + a + " fast " + b);
	}

	public static void main(String[] args) {
		int n = args.length > 0 ? Integer.parseInt(args[0]) : 200000;
		Random r = new Random(1);
		Locale saved = Locale.getDefault();
		for (int i = 0; i < n; i++) {
			String s = text(r), t = r.nextInt(3) == 0 ? s.toUpperCase(Locale.ROOT) : text(r);
			if (r.nextInt(50) == 0) s = null;
			if (r.nextInt(50) == 0) t = null;
			final String a = s, b = t;
			Locale loc = LOCALES[r.nextInt(LOCALES.length)];
			if (i % 1000 == 0) Locale.setDefault(LOCALES[r.nextInt(LOCALES.length)]);
			String q = "<" + a + "|" + b + "|" + loc + "|" + Locale.getDefault() + ">";
			same("equalsIgnoreCase" + q, () -> a.equalsIgnoreCase(b), () -> HzFast.equalsIgnoreCase(a, b));
			// TeaVM's own compareToIgnoreCase folds with toLowerCase only: the JDK's gives the same for ASCII (and for nulls)
			if ((a == null || a.chars().allMatch(c -> c < 0x80)) && (b == null || b.chars().allMatch(c -> c < 0x80)))
				same("compareToIgnoreCase" + q, () -> a.compareToIgnoreCase(b), () -> HzFast.compareToIgnoreCase(a, b));
			same("toLowerCase" + q, () -> a.toLowerCase(), () -> HzFast.toLowerCase(a));
			same("toUpperCase" + q, () -> a.toUpperCase(), () -> HzFast.toUpperCase(a));
			same("toLowerCase(l)" + q, () -> a.toLowerCase(loc), () -> HzFast.toLowerCase(a, loc));
			same("toUpperCase(l)" + q, () -> a.toUpperCase(loc), () -> HzFast.toUpperCase(a, loc));
			same("toLowerCase(null)" + q, () -> a.toLowerCase(null), () -> HzFast.toLowerCase(a, null));
			// identity: a string with nothing to change comes back as it is in both
			if (a != null && a.toLowerCase(Locale.ROOT) == a && HzFast.toLowerCase(a, Locale.ROOT) != a && failures++ < 20) System.out.println("DIFF identity " + q);
			String re = REGEXES[r.nextInt(REGEXES.length)], rep = r.nextBoolean() ? "<$0>" : "z";
			int lim = r.nextInt(4) - 1;
			same("matches" + q + re, () -> a.matches(re), () -> HzFast.matches(a, re));
			same("split" + q + re, () -> a.split(re), () -> HzFast.split(a, re));
			same("split lim" + q + re, () -> a.split(re, lim), () -> HzFast.split(a, re, lim));
			same("replaceAll" + q + re, () -> a.replaceAll(re, rep), () -> HzFast.replaceAll(a, re, rep));
			same("replaceFirst" + q + re, () -> a.replaceFirst(re, rep), () -> HzFast.replaceFirst(a, re, rep));
		}
		Locale.setDefault(saved);
		System.out.println("FastCheck: " + n + " cases, " + failures + " differences");
		if (failures > 0) System.exit(1);
	}
}
