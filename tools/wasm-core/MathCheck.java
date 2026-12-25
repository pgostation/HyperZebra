import java.util.Random;

/**
 * P1 S10: HzMath (the core's rint, round, ulp, fmod, IEEEremainder, scalb, nextAfter, toRadians, toDegrees, and hypot within 1 ulp) against the JDK's Math, bit for bit: the edge cases (halves,
 * zeros, the infinities, NaN, subnormals, the largest doubles) and a few million random doubles of every exponent.
 *   java -cp <classes> MathCheck        (exit 1 on a difference)
 */
public class MathCheck {
	static int bad;
	static void same(String what, double got, double want) {
		if (Double.doubleToLongBits(got) != Double.doubleToLongBits(want)) {
			if (bad++ < 20) System.out.println("DIFF " + what + ": " + got + " (JDK " + want + ")");
		}
	}
	static void one(double x, double y) {
		same("rint(" + x + ")", HzMath.rint(x), Math.rint(x));
		same("round(" + x + ")", HzMath.round(x), Math.round(x));
		same("round(" + (float) x + "f)", HzMath.round((float) x), Math.round((float) x));
		same("ulp(" + x + ")", HzMath.ulp(x), Math.ulp(x));
		same("fmod(" + x + "," + y + ")", HzMath.fmod(x, y), x % y);
		same("IEEEremainder(" + x + "," + y + ")", HzMath.IEEEremainder(x, y), Math.IEEEremainder(x, y));
		int n = (int) y; float f = (float) x;
		same("scalb(" + x + "," + n + ")", HzMath.scalb(x, n), Math.scalb(x, n));
		same("scalb(" + f + "f," + n + ")", HzMath.scalb(f, n), Math.scalb(f, n));
		same("nextAfter(" + x + "," + y + ")", HzMath.nextAfter(x, y), Math.nextAfter(x, y));
		same("nextAfter(" + f + "f," + y + ")", HzMath.nextAfter(f, y), Math.nextAfter(f, y));
		same("toRadians(" + x + ")", HzMath.toRadians(x), Math.toRadians(x));
		same("toDegrees(" + x + ")", HzMath.toDegrees(x), Math.toDegrees(x));
		double h = HzMath.hypot(x, y), want = Math.hypot(x, y);
		if (!(Math.abs(h - want) <= Math.ulp(want))) same("hypot(" + x + "," + y + ")", h, want);
	}
	public static void main(String[] a) {
		double[] edge = {0, -0.0, 0.5, -0.5, 1.5, -1.5, 2.5, -2.5, 3.5, 0.49999999999999994, 4503599627370495.5, 4503599627370496.0,
			1e20, -1e20, 7, -7, 7.5, -2, 2, 0.1, 0.3, 1e-310, -1e-310, Double.MIN_VALUE, Double.MIN_NORMAL, Double.MAX_VALUE,
			-Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN, 1e308, 3e-320,
			-0.49999999999999994, -0.5000000000000001, 1, -1, 3, 9007199254740991.0, 9007199254740992.0, -9007199254740991.0, 9007199254740990.0,
			0x1p62, -0x1p62, 0x1p63, -0x1p63, 0x1.fffffffffffffp62, 0x1p31, -0x1p31, 2147483647.5, -2147483648.5, 8388607.5, -8388607.5};
		for (double x : edge) for (double y : edge) one(x, y);
		Random r = new Random(20261109);
		int n = a.length > 0 ? Integer.parseInt(a[0]) : 2_000_000;
		for (int i = 0; i < n; i++) {
			double x = Double.longBitsToDouble(r.nextLong()), y = Double.longBitsToDouble(r.nextLong());
			if (i % 30 == 0) { x = (double) (r.nextLong() >> 10 + r.nextInt(30)); y = r.nextLong() >> 11 + r.nextInt(50); } // whole ones, to 2^53
			else if (i % 3 == 0) { x = (r.nextInt(2000) - 1000) / 4.0; y = (r.nextInt(40) - 20) / 4.0; } // small values and halves
			else if (i % 3 == 1) { x = r.nextDouble() * Math.pow(10, r.nextInt(40) - 10) * (r.nextBoolean() ? 1 : -1); y = r.nextDouble() * Math.pow(10, r.nextInt(12) - 4); }
			one(x, y);
			if (i % 4 == 0) one(x, r.nextInt(4600) - 2300); // (scalb over the whole range of exponents)
		}
		System.out.println("MathCheck: " + (bad == 0 ? "no differences" : bad + " differences") + " (" + n + " random pairs)");
		if (bad > 0) System.exit(1);
	}
}
