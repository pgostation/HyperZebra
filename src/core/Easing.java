import java.util.Locale;

/**
 * How a tween goes from its first value to its last (TWEEN-SPEC-ja.md §3.4): the five curves of the timelines
 * ({@link Timeline.Curve}: the same names in HyperZebraTalk's spelling, the same formulas) and two that only tweens have.
 * Those are not in Timeline.Curve, whose names are saved with a timeline: an older HyperZebra could not read them.
 */
enum Easing {
	LINEAR("linear", Timeline.Curve.LINEAR),
	EASE("ease", Timeline.Curve.EASE),
	EASE_IN("easeIn", Timeline.Curve.EASE_IN),
	EASE_OUT("easeOut", Timeline.Curve.EASE_OUT),
	OVERSHOOT("overshoot", Timeline.Curve.OVERSHOOT),
	/** Falls to the end and bounces there three times, lower each time */
	BOUNCE("bounce", null),
	/** Swings past the end and back like a spring, less each time */
	ELASTIC("elastic", null);

	final String word;
	private final Timeline.Curve curve;
	Easing(String word, Timeline.Curve curve) { this.word = word; this.curve = curve; }

	/** The names as a script writes them, for an error that lists them */
	static String words() {
		StringBuilder b = new StringBuilder();
		for (Easing e : values()) { if (b.length() > 0) b.append(", "); b.append(e.word); }
		return b.toString();
	}

	/** The curve of that name (the case does not matter), or null */
	static Easing named(String name) {
		String k = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
		for (Easing e : values()) if (e.word.toLowerCase(Locale.ROOT).equals(k)) return e;
		return null;
	}

	/** The part of the way covered at this part (0 to 1) of the time: 0 at 0 and 1 at 1 exactly; overshoot and elastic go past
	 *  1 on the way */
	double apply(double t) {
		if (t <= 0) return 0;
		if (t >= 1) return 1;
		if (curve != null) return curve.apply(t);
		return this == BOUNCE ? bounce(t) : elastic(t);
	}

	/** Four parabolas: the fall, then rebounds to 1/4, 1/16 and 1/64 of the height (each touches 1 where the next begins) */
	private static double bounce(double t) {
		double a = 7.5625, d = 2.75;
		if (t < 1 / d) return a * t * t;
		if (t < 2 / d) { t -= 1.5 / d; return a * t * t + 0.75; }
		if (t < 2.5 / d) { t -= 2.25 / d; return a * t * t + 0.9375; }
		t -= 2.625 / d;
		return a * t * t + 0.984375;
	}
	/** A swing that dies away: 2^(-10 t), a full turn in 0.3 of the time */
	private static double elastic(double t) {
		return Math.pow(2, -10 * t) * Math.sin((t - 0.075) * (2 * Math.PI) / 0.3) + 1;
	}
}
