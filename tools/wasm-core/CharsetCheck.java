import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/**
 * P1 S8 check: the core's charsets (TableCharset) against the JDK's: random bytes decoded and random text encoded, with
 * errors reported (where and of what kind) and replaced, for every charset TableCharset has.
 *   java -cp build/classes:<this> CharsetCheck
 */
public class CharsetCheck {
	static int checks, differ;

	static String decodeReport(Charset cs, byte[] b) {
		try { return "ok " + cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)); }
		catch (MalformedInputException e) { return "malformed " + e.getInputLength(); }
		catch (UnmappableCharacterException e) { return "unmappable " + e.getInputLength(); }
		catch (CharacterCodingException e) { return "error"; }
	}
	static String decodeReplace(Charset cs, byte[] b) {
		try { return cs.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE).decode(ByteBuffer.wrap(b)).toString(); }
		catch (CharacterCodingException e) { return "error"; }
	}
	static String encodeReport(Charset cs, String s) {
		try { ByteBuffer o = cs.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(s)); return "ok " + Arrays.toString(Arrays.copyOf(o.array(), o.limit())); }
		catch (MalformedInputException e) { return "malformed " + e.getInputLength(); }
		catch (UnmappableCharacterException e) { return "unmappable " + e.getInputLength(); }
		catch (CharacterCodingException e) { return "error"; }
	}
	static String encodeReplace(Charset cs, String s) {
		try { ByteBuffer o = cs.newEncoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE).replaceWith(new byte[]{'?'}).encode(CharBuffer.wrap(s)); return Arrays.toString(Arrays.copyOf(o.array(), o.limit())); }
		catch (CharacterCodingException e) { return "error"; }
	}
	static void same(String what, String a, String b) {
		checks++;
		if (!a.equals(b)) { differ++; if (differ <= 12) System.out.println("DIFF " + what + "\n  jdk " + a + "\n  own " + b); }
	}

	public static void main(String[] args) {
		List<String> names = new ArrayList<>(List.of("Shift_JIS"));
		for (int i = 0; i < CharsetData.SINGLE_BYTE.length; i += 2) names.add(CharsetData.SINGLE_BYTE[i]);
		Random r = new Random(7);
		for (String name : names) {
			Charset jdk = Charset.forName(name), own = TableCharset.named(name);
			boolean dbcs = name.equals("Shift_JIS");
			// every single byte and every byte pair
			for (int b = 0; b < 256; b++) same(name + " byte " + b, decodeReport(jdk, new byte[]{(byte) b}), decodeReport(own, new byte[]{(byte) b}));
			if (dbcs) for (int b = 0; b < 65536; b++) {
				byte[] pair = {(byte) (b >> 8), (byte) b};
				same(name + " pair " + Integer.toHexString(b), decodeReport(jdk, pair), decodeReport(own, pair));
			}
			for (int c = 0; c < 65536; c++) same(name + " char " + Integer.toHexString(c), encodeReport(jdk, String.valueOf((char) c)), encodeReport(own, String.valueOf((char) c)));
			// random runs
			for (int round = 0; round < 40000; round++) {
				byte[] b = new byte[1 + r.nextInt(12)];
				for (int i = 0; i < b.length; i++) b[i] = (byte) (r.nextInt(4) == 0 ? 0x20 + r.nextInt(0x5f) : r.nextInt(256));
				same(name + " decode " + Arrays.toString(b), decodeReport(jdk, b), decodeReport(own, b));
				same(name + " decode/replace " + Arrays.toString(b), decodeReplace(jdk, b), decodeReplace(own, b));
				StringBuilder s = new StringBuilder();
				for (int i = 0, n = 1 + r.nextInt(8); i < n; i++) {
					int k = r.nextInt(10);
					s.append(k < 3 ? (char) (0x20 + r.nextInt(0x5f)) : k < 5 ? (char) (0x80 + r.nextInt(0x180)) : k < 7 ? (char) (0x3000 + r.nextInt(0x6000))
						: k == 7 ? (char) (0xD800 + r.nextInt(0x800)) : k == 8 ? (char) (0xFF00 + r.nextInt(0x100)) : (char) r.nextInt(0x10000));
				}
				same(name + " encode " + s.chars().mapToObj(Integer::toHexString).toList(), encodeReport(jdk, s.toString()), encodeReport(own, s.toString()));
				same(name + " encode/replace " + s.chars().mapToObj(Integer::toHexString).toList(), encodeReplace(jdk, s.toString()), encodeReplace(own, s.toString()));
			}
		}
		System.out.println(names.size() + " charsets: " + checks + " checks, " + differ + " differ");
		if (differ > 0) System.exit(1);
	}
}
