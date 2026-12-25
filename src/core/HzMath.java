/**
 * Math functions whose TeaVM versions differ from the JDK's (P1 S10: TeaVM 0.14.1's Math.rint rounds halves away from
 * zero, its IEEEremainder is a truncating remainder, its ulp differs): exact, in plain double arithmetic, so the core gives
 * the JDK's results on the JVM and in the browser alike (tools/wasm-core/MathCheck.java compares them with the JDK's).
 * The web build also puts a copy of this class behind TeaVM's own Math methods of the same names and Java's % on float and
 * double (tools/wasm-core/WasmRewrite.java --tmath), so code that calls Math gets the JDK's results there too.
 */
final class HzMath {
	private HzMath() {}

	private static final double TWO52 = 4503599627370496.0; // 2^52: from there on every double is whole
	private static final double TWO53 = 9007199254740992.0; // 2^53: below it whole doubles are exact, their products too
	private static final double TWO971 = Double.longBitsToDouble((971L + 1023) << 52);

	/** Math.rint: the nearest whole number, halves to the even one (the rounding of a double addition does that). */
	static double rint(double a) {
		double m = Math.abs(a);
		if (!(m < TWO52)) return a; // NaN, the infinities, whole already
		double r = (m + TWO52) - TWO52;
		return Math.copySign(r, a);
	}

	/** Math.round: the nearest whole number, halves up (-2.5 is -2); NaN is 0, what is too large the largest long. */
	static long round(double a) {
		long n = (long) a;
		double d = a - n; // exact: the fraction (beyond +-1 only where the cast stopped at the largest long)
		return d >= 0.5 && d < 1 ? n + 1 : d < -0.5 && d > -1 ? n - 1 : n;
	}

	/** Math.round of a float: the same in an int. */
	static int round(float a) {
		int n = (int) a;
		double d = (double) a - n;
		return d >= 0.5 && d < 1 ? n + 1 : d < -0.5 && d > -1 ? n - 1 : n;
	}

	/** Math.ulp: the distance from |d| to the next larger double. */
	static double ulp(double d) {
		if (Double.isNaN(d)) return d;
		double a = Math.abs(d);
		if (Double.isInfinite(a)) return Double.POSITIVE_INFINITY;
		if (a == Double.MAX_VALUE) return TWO971;
		return Double.longBitsToDouble(Double.doubleToRawLongBits(a) + 1) - a;
	}

	/** C's fmod (Java's % on doubles), exactly: |result| < |y|, the sign of x. Each step subtracts y times a power of two
	 *  no more than twice what is left, which a double subtraction does without rounding (Sterbenz). Whole numbers below 2^53
	 *  need one division: the quotient cannot round up to the next whole number, and its product with y is exact. */
	static double fmod(double x, double y) {
		double ax = Math.abs(x), ay = Math.abs(y);
		if (ax < ay) return x; // (an infinite y too)
		if (ax < TWO53 && (long) ax == ax && (long) ay == ay && ay != 0) return Math.copySign(ax - (long) (ax / ay) * ay, x);
		if (Double.isNaN(x) || Double.isNaN(y) || Double.isInfinite(x) || y == 0) return Double.NaN;
		double t = ay;
		while (t <= ax / 2 && t <= Double.MAX_VALUE / 2) t *= 2;
		while (ax >= ay) {
			while (t > ax) t /= 2;
			ax -= t;
		}
		return Math.copySign(ax, x);
	}

	/** Math.IEEEremainder: x - y*n with n the whole number nearest x/y (halves to even), as fdlibm's remainder. */
	static double IEEEremainder(double x, double y) {
		if (Double.isNaN(x) || Double.isNaN(y) || Double.isInfinite(x) || y == 0) return Double.NaN;
		if (Double.isInfinite(y)) return x;
		double ay = Math.abs(y);
		double r = ay <= Double.MAX_VALUE / 2 ? fmod(x, ay + ay) : x; // now |r| < 2|y|
		if (r == ay || r == -ay) return Math.copySign(0.0, x);
		double ar = Math.abs(r);
		if (ay < 2 * Double.MIN_NORMAL) {
			if (ar + ar > ay) { ar -= ay; if (ar + ar >= ay) ar -= ay; }
		} else {
			double half = 0.5 * ay;
			if (ar > half) { ar -= ay; if (ar >= half) ar -= ay; }
		}
		boolean negative = x < 0 || x == 0 && 1 / x < 0;
		return negative ? -ar : ar;
	}

	/** Math.hypot: no overflow or underflow on the way (within 1 ulp of the JDK's; the one function here that is not bit for bit). */
	static double hypot(double x, double y) {
		double s = x * x + y * y;
		if (s > 1e-280 && s < 1e300) return Math.sqrt(s);
		double ax = Math.abs(x), ay = Math.abs(y);
		if (Double.isInfinite(ax) || Double.isInfinite(ay)) return Double.POSITIVE_INFINITY;
		if (ax == 0 || ay == 0) return ax + ay;
		double up = s < 1 ? 0x1p600 : 0x1p-600;
		ax *= up; ay *= up;
		return Math.sqrt(ax * ax + ay * ay) / up;
	}

	/** Math.scalb: x times 2 to the n, rounded once (2^-969 keeps a number that is not yet lost a normal one). */
	static double scalb(double x, int n) {
		if (n > 1023) {
			x *= 0x1p1023; n -= 1023;
			if (n > 1023) { x *= 0x1p1023; n = Math.min(n - 1023, 1023); }
		} else if (n < -1022) {
			x *= 0x1p-969; n += 969;
			if (n < -1022) { x *= 0x1p-969; n = Math.max(n + 969, -1022); }
		}
		return x * Double.longBitsToDouble(n + 1023L << 52);
	}

	/** Math.scalb of a float: exact in double until the cast. */
	static float scalb(float x, int n) { return (float) scalb((double) x, Math.max(-400, Math.min(400, n))); }

	/** Math.nextAfter (a NaN on either side gives NaN). */
	static double nextAfter(double x, double toward) {
		return toward > x ? Math.nextUp(x) : toward < x ? Math.nextDown(x) : x == toward ? toward : x + toward;
	}
	static float nextAfter(float x, double toward) {
		return toward > x ? Math.nextUp(x) : toward < x ? Math.nextDown(x) : x == toward ? (float) toward : (float) (x + toward);
	}

	/** Math.toRadians and toDegrees: one product, as the JDK's */
	static double toRadians(double degrees) { return degrees * 0.017453292519943295; }
	static double toDegrees(double radians) { return radians * 57.29577951308232; }
}
