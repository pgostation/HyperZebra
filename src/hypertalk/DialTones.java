/**
 * dial without a modem: the touch-tones of a phone number, as HyperCard plays them into the receiver held to the speaker
 * (phone books' Dial buttons). Two sines a key, 0.1 s, with 0.06 s between them; the characters a phone has no key for
 * (hyphens, spaces, parentheses) make no tone.
 */
final class DialTones {
	private DialTones() {}

	static final int RATE = 22050;
	private static final double TONE = 0.1, GAP = 0.06;
	private static final String KEYS = "123A456B789C*0#D";
	private static final int[] ROWS = {697, 770, 852, 941}, COLUMNS = {1209, 1336, 1477, 1633};

	/** The keys of a number that have a tone */
	static String keys(String number) {
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < number.length() && b.length() < 64; i++) if ("0123456789*#".indexOf(number.charAt(i)) >= 0) b.append(number.charAt(i));
		return b.toString();
	}
	/** The tones one after another, mono at RATE; empty for no key */
	static short[] samples(String number) {
		String keys = keys(number);
		int tone = (int) (RATE * TONE), gap = (int) (RATE * GAP), fade = RATE / 250;
		short[] out = new short[keys.length() * (tone + gap)];
		for (int k = 0; k < keys.length(); k++) {
			int at = KEYS.indexOf(keys.charAt(k)), from = k * (tone + gap);
			double row = 2 * Math.PI * ROWS[at / 4] / RATE, column = 2 * Math.PI * COLUMNS[at % 4] / RATE;
			for (int i = 0; i < tone; i++) {
				double edge = Math.min(1, Math.min(i, tone - 1 - i) / (double) fade); // (no clicks at its ends)
				out[from + i] = (short) Math.round(13000 * edge * (Math.sin(row * i) + Math.sin(column * i)));
			}
		}
		return out;
	}
}
