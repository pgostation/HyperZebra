import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * HyperTalk's speak, the voices and the speech in the web player: the browser's own speech engine says the text (PlayerHost.speak),
 * as the desktop gives it to the computer's (Speech). The text goes in the language it is written in, and the voices of the
 * classic Speech Manager the browser does not have get its default voice of their language.
 */
final class PlayerSpeech {
	private PlayerSpeech() {}

	/** MacinTalk's commands in the text ([[rate 150]], [[inpt PHON]]…): a browser's engine would read them aloud */
	private static final Pattern COMMANDS = Pattern.compile("\\[\\[.*?\\]\\]", Pattern.DOTALL);
	/** Classic Japanese voices (HyperCard J 2.3's speak … with voice "まさこ") and the browsers' Japanese voices of that sex */
	private static final String[][] JAPANESE = {
		{"まさこ", "Kyoko", "O-Ren", "Microsoft Haruka", "Microsoft Ayumi", "Microsoft Nanami", "Google 日本語"},
		{"ひろし", "Otoya", "Hattori", "Microsoft Ichiro", "Microsoft Keita"}};
	private static final String[] MALE = {"Fred", "Ralph", "Albert", "Daniel", "Alex", "Microsoft David", "Microsoft Mark", "Microsoft Guy", "Google UK English Male"};
	private static final String[] FEMALE = {"Victoria", "Kathy", "Samantha", "Karen", "Microsoft Zira", "Microsoft Aria", "Google UK English Female", "Google US English"};

	/** "name" + tab + "language" each, as the browser lists them; asked once (the list does not change while a page is open) */
	private static List<String[]> list;
	private static PlayerHost listed;
	private static List<String[]> list(PlayerHost host) {
		if (list == null || listed != host) {
			List<String[]> v = new ArrayList<>();
			for (String line : host.voices().split("\n")) if (!line.isEmpty()) { String[] f = line.split("\t", 2); v.add(new String[] {f[0], f.length > 1 ? f[1] : ""}); }
			if (v.isEmpty()) return v; // (asked again next time: browsers fill their list late)
			list = v; listed = host;
		}
		return list;
	}
	/** the voices: a name a line; まさこ and ひろし too where the browser has Japanese ones, as the desktop lists them */
	static String voices(PlayerHost host) {
		StringBuilder b = new StringBuilder();
		boolean japanese = false;
		for (String[] v : list(host)) { if (b.length() > 0) b.append('\n'); b.append(v[0]); japanese |= v[1].toLowerCase(Locale.ROOT).startsWith("ja"); }
		if (japanese) b.append("\nまさこ\nひろし");
		return b.toString();
	}
	/** speak text [with voice] */
	static void speak(PlayerHost host, String text, String voice) { speak(host, text, voice, 1, 1); }
	/** rate and pitch: 1 as the voice speaks by itself */
	static void speak(PlayerHost host, String text, String voice, double rate, double pitch) {
		String t = COMMANDS.matcher(text).replaceAll(" ").replace('\r', '\n').trim();
		if (t.isEmpty()) return;
		String v = voice == null ? "" : voice.trim(), language = language(t);
		if (v.equalsIgnoreCase("Masako")) v = "まさこ"; else if (v.equalsIgnoreCase("Hiroshi")) v = "ひろし";
		for (String[] j : JAPANESE) if (j[0].equals(v)) { v = installed(host, java.util.Arrays.copyOfRange(j, 1, j.length)); language = "ja-JP"; break; }
		if (!v.isEmpty()) v = installed(host, v); // (one it does not have: the default voice)
		host.speak(t, v, language, rate, pitch);
	}
	/** speak … with male|female|neuter|robotic voice: the first of that kind the browser has, "" for its default */
	static String voiceForGender(PlayerHost host, String gender) {
		switch (gender.toLowerCase(Locale.ROOT)) {
			case "male": return installed(host, MALE);
			case "female": return installed(host, FEMALE);
			case "robotic": return installed(host, "Zarvox", "Trinoids");
			default: return installed(host, "Whisper");
		}
	}
	/** The first of the names a voice has ("Microsoft David" is "Microsoft David - English (United States)" too), or "" */
	private static String installed(PlayerHost host, String... names) {
		for (String n : names) for (String[] v : list(host)) {
			String name = v[0];
			if (name.equalsIgnoreCase(n) || name.length() > n.length() && name.regionMatches(true, 0, n, 0, n.length()) && !Character.isLetterOrDigit(name.charAt(n.length()))) return name;
		}
		return "";
	}
	/** The language a text is written in, where its letters tell: kana and kanji, hangul; "en" for plain ASCII (the page reads it
	 *  so where its own language has other letters), "" for the page's own */
	static String language(String text) {
		boolean kana = false, han = false, hangul = false, other = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c >= 0x3040 && c <= 0x30FF || c >= 0xFF66 && c <= 0xFF9F) kana = true;
			else if (c >= 0x4E00 && c <= 0x9FFF) han = true;
			else if (c >= 0xAC00 && c <= 0xD7A3) hangul = true;
			else if (c > 0x7F && Character.isLetter(c)) other = true;
		}
		return kana ? "ja-JP" : hangul ? "ko-KR" : han ? "han" : other ? "" : "en";
	}
}
