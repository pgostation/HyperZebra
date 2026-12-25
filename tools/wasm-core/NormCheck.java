import java.io.*;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;

/**
 * P1 S8 check: the core's own Unicode normalization (UnicodeNorm) against the JDK's java.text.Normalizer, in all four forms:
 * every code point alone, random strings of the characters that need care (bases, combining marks in any order, Hangul
 * jamo, half-width kana and their sound marks, compatibility characters), and the texts of real stacks (_stack.xml of
 * .hzb folders or ZIPs listed in a file). Also UScript against Character.UnicodeScript for every code point.
 *
 *   java -cp build/classes:<this> NormCheck [list.txt]
 */
public class NormCheck {
	static int checked, differ;
	static final Normalizer.Form[] JDK = {Normalizer.Form.NFC, Normalizer.Form.NFD, Normalizer.Form.NFKC, Normalizer.Form.NFKD};
	static final UnicodeNorm.Form[] OWN = {UnicodeNorm.Form.NFC, UnicodeNorm.Form.NFD, UnicodeNorm.Form.NFKC, UnicodeNorm.Form.NFKD};

	static void check(String s, String what) {
		for (int f = 0; f < 4; f++) {
			String a = Normalizer.normalize(s, JDK[f]), b = UnicodeNorm.normalize(s, OWN[f]);
			checked++;
			if (!a.equals(b)) {
				differ++;
				if (differ <= 15) System.out.println("DIFF " + JDK[f] + " " + what + ": " + hex(s) + " jdk " + hex(a) + " own " + hex(b));
			}
		}
	}
	static String hex(String s) {
		StringBuilder b = new StringBuilder();
		s.codePoints().limit(24).forEach(c -> b.append(String.format("%04X ", c)));
		return b.toString().trim();
	}

	public static void main(String[] a) throws Exception {
		for (int cp = 0; cp <= 0x10FFFF; cp++) {
			if (cp >= 0xD800 && cp <= 0xDFFF) continue;
			if (!Character.isDefined(cp) && cp % 97 != 0) continue;
			check(new String(Character.toChars(cp)), "U+" + Integer.toHexString(cp));
		}
		int single = checked;
		// the scripts the core tells apart (UScript) against Character.UnicodeScript
		int scriptDiffer = 0;
		for (int cp = 0; cp <= 0x10FFFF; cp++) {
			Character.UnicodeScript j = Character.UnicodeScript.of(cp);
			UScript o = UScript.of(cp);
			String want = java.util.Arrays.stream(UScript.values()).anyMatch(s -> s.name().equals(j.name())) ? j.name() : "OTHER";
			if (!o.name().equals(want)) { scriptDiffer++; if (scriptDiffer <= 5) System.out.println("SCRIPT DIFF U+" + Integer.toHexString(cp) + " jdk " + j + " own " + o); }
		}
		System.out.println("scripts: " + scriptDiffer + " code points differ");
		// the digests (Digests) against MessageDigest
		int digestDiffer = 0;
		Random dr = new Random(5);
		for (int n = 0; n < 300; n++) {
			byte[] data = new byte[n < 200 ? n : dr.nextInt(5000)];
			dr.nextBytes(data);
			for (String alg : new String[]{"MD5", "SHA-1", "SHA-224", "SHA-256", "SHA-384", "SHA-512"})
				if (!java.util.Arrays.equals(java.security.MessageDigest.getInstance(alg).digest(data), Digests.digest(alg, data))) { digestDiffer++; if (digestDiffer <= 5) System.out.println("DIGEST DIFF " + alg + " length " + data.length); }
		}
		System.out.println("digests: " + digestDiffer + " differ");
		differ += digestDiffer;
		differ += scriptDiffer;
		// random strings: what normalization reorders and composes
		List<Integer> pool = new ArrayList<>();
		for (int cp : new int[]{'a', 'e', 'o', 'u', 'A', 'O', 'n', 's', 'c', 0x3B1, 0x3C9, 0x438, 0x627, 0x928, 0x1100, 0x1161, 0x11A8, 0xAC00, 0xAC01,
				0xFF76, 0xFF9E, 0xFF9F, 0xFF8A, 0x30AB, 0x3099, 0x309A, 0x304B, 0xFB01, 0x2460, 0x3300, 0x1E63, 0x212B, 0x2126, 0xE9, 0xFC, 0x1EA0, 0x0F71, 0x0F72, 0x0F80})
			pool.add(cp);
		for (int cp = 0x300; cp < 0x370; cp++) pool.add(cp);
		for (int cp : new int[]{0x323, 0x328, 0x345, 0x5B0, 0x5B8, 0x5C1, 0x5C2, 0x64B, 0x650, 0x93C, 0x94D, 0x1DC0, 0x20D0, 0x302A, 0x302E}) pool.add(cp);
		Random r = new Random(3);
		for (int round = 0; round < 300000; round++) {
			StringBuilder b = new StringBuilder();
			for (int i = 0, n = 1 + r.nextInt(8); i < n; i++) b.appendCodePoint(pool.get(r.nextInt(pool.size())));
			check(b.toString(), "random");
		}
		int random = checked - single;
		// the texts of real stacks
		int texts = 0;
		if (a.length > 0) {
			for (String path : Files.readAllLines(Path.of(a[0]))) {
				byte[] xml = XmlCheck.stackXml(new File(path));
				if (xml == null) continue;
				String text = new String(xml, java.nio.charset.StandardCharsets.UTF_8);
				for (String line : text.split("\n")) { check(line, path); texts++; }
			}
		}
		System.out.println("checked " + checked + " (single code points " + single + ", random " + random + ", stack lines " + texts + "), differ " + differ);
		if (differ > 0) System.exit(1);
	}
}
