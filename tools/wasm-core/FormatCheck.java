import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Random;

/**
 * P1 S10: HzNumbers (the core's portable Double.toString and DecimalFormat rounding) against the JDK's, text for text:
 * the edge cases (halves, powers of two, the smallest and largest doubles) and random doubles of every exponent, with
 * numberFormat patterns HyperTalk uses.
 *   java -cp <classes> MathCheck... FormatCheck [count]     (exit 1 on a difference)
 */
public class FormatCheck {
	static int bad;
	static void same(String what, String got, String want) {
		if (!got.equals(want) && bad++ < 20) System.out.println("DIFF " + what + ": " + got + " (JDK " + want + ")");
	}
	public static void main(String[] a) {
		String[] patterns = {"0.######", "0.###############", "0.0", "0.00", "00.0", "#.##", "0", "0.", "0.0000000000"};
		DecimalFormat[] formats = new DecimalFormat[patterns.length];
		for (int i = 0; i < patterns.length; i++) {
			formats[i] = new DecimalFormat(patterns[i], DecimalFormatSymbols.getInstance(Locale.ROOT));
			formats[i].setDecimalSeparatorAlwaysShown(false);
		}
		java.util.List<Double> values = new java.util.ArrayList<>();
		for (double v : new double[]{0.35, 2.675, 0.125, 0.5, 1.5, 2.5, -0.5, -0.04, 1e-3, 9.999999e-4, 1e7, 9999999.999, 0.1, 0.2, 0.3,
				0.1 + 0.2, 1.0 / 3, 2.0 / 3, Math.pow(2, 64), Math.pow(2, 63), Math.pow(2, -1074), Double.MIN_NORMAL, Double.MAX_VALUE,
				1e23, 9007199254740993.0, 4.35, 1.005, 123456789.125, -0.0, 0.0, 5e-324, 1e-310})
			values.add(v);
		for (int k = -1074; k <= 1023; k++) { values.add(Math.scalb(1.0, k)); values.add(Math.nextDown(Math.scalb(1.0, k))); }
		Random r = new Random(20261109);
		int n = a.length > 0 ? Integer.parseInt(a[0]) : 300_000;
		for (int i = 0; i < n; i++) {
			if (i % 3 == 0) values.add(Double.longBitsToDouble(r.nextLong()));
			else if (i % 3 == 1) values.add((r.nextInt(2_000_000) - 1_000_000) / Math.pow(10, r.nextInt(8))); // short decimals: ties
			else values.add(r.nextGaussian() * Math.pow(10, r.nextInt(30) - 12));
		}
		for (double v : values) {
			if (Double.isNaN(v)) continue;
			same("toString " + v, HzNumbers.doubleToString(v), Double.toString(v));
			if (Math.abs(v) < 1e15) for (int i = 0; i < formats.length; i++)
				same("format " + patterns[i] + " " + v, HzNumbers.format(formats[i], v), formats[i].format(v));
		}
		System.out.println("FormatCheck: " + (bad == 0 ? "no differences" : bad + " differences") + " (" + values.size() + " values)");
		if (bad > 0) System.exit(1);
	}
}
