/**
 * Shakes of the card shown (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2): {@code shake camera} moves where the sprite layer is
 * drawn (its tile layers, picture layers and sprites; the card's parts and picture stay), {@code shake card} the whole card.
 * Only the drawing moves: spriteScroll, the hits, clicks and stageLoc answer as without it.
 * <p>
 * A shake starts at its strength (stage pixels for the camera, card pixels for the card) and goes down to 0 over its time
 * (the square of the time left: a soft end). The offsets come from smooth noise seeded by a count of the shakes on the card
 * (x, y and the turn each its own), not from a random number, so a replay, {@code hz movie} and the browser shake alike. A
 * shake that comes while one runs goes on from the larger of the strength left and the new one, for the longer of the time
 * left and the new time. The time is the game clock's (still while the game is paused or the card edited). The player's
 * "don't shake the screen" ({@link #off}) leaves the offsets 0: the shakes and their time run as before.
 */
final class CameraShake {
	private CameraShake(){}

	/** One shake: its strength, time (seconds), how many times a second, turn (degrees), when it started (game clock) and seed */
	private record Shake(double strength, double seconds, double frequency, double rotation, long start, int seed) {}

	private static OCard card;
	private static Shake camera, whole;
	private static int count;
	/** the player's "don't shake the screen" (the desktop's stack settings, the browser's controls) */
	static volatile boolean off;

	private static synchronized void follow(OCard cd) {
		if (cd != card) { card = cd; camera = null; whole = null; count = 0; }
	}

	/** shake camera|card [strength] [for t seconds] [with frequency f] [and rotation r] */
	static synchronized void start(OCard cd, boolean wholeCard, double strength, double seconds, double frequency, double rotation) {
		follow(cd);
		long now = GameClock.now();
		Shake was = wholeCard ? whole : camera;
		if (was != null) {
			double t = (now - was.start) / 1e9;
			if (t < was.seconds) {
				double left = was.seconds - t;
				strength = Math.max(strength, was.strength * decay(t, was.seconds));
				seconds = Math.max(seconds, left);
				rotation = Math.max(rotation, was.rotation * decay(t, was.seconds));
			}
		}
		Shake s = new Shake(Math.max(0, strength), Math.max(0, seconds), frequency > 0 ? frequency : 25, Math.max(0, rotation), now, ++count);
		if (wholeCard) whole = s; else camera = s;
		repaint(cd, wholeCard);
		UiHost.get().shakeStarted();
	}
	static synchronized void stop(OCard cd, boolean wholeCard) {
		follow(cd);
		if (wholeCard ? whole == null : camera == null) return;
		if (wholeCard) whole = null; else camera = null;
		repaint(cd, wholeCard);
	}
	/** Whether a shake of the card runs (the game loop steps it; once more after it ends, to draw the card still) */
	static synchronized boolean active(OCard cd) { return cd != null && cd == card && (camera != null || whole != null); }

	/** At a game step: the shaking card drawn again; a shake that ended goes (after the step that drew it still) */
	static void step(OCard cd) {
		boolean cam, all;
		synchronized (CameraShake.class) {
			if (cd != card) return;
			long now = GameClock.now();
			cam = camera != null; all = whole != null;
			if (camera != null && (now - camera.start) / 1e9 >= camera.seconds) camera = null;
			if (whole != null && (now - whole.start) / 1e9 >= whole.seconds) whole = null;
		}
		if (cam) repaint(cd, false);
		if (all) repaint(cd, true);
	}
	private static void repaint(OCard cd, boolean wholeCard) {
		if (cd == null || cd.stack == null || cd.stack.curCard != cd || !Host.get().hasCardWindow()) return;
		if (wholeCard) UiHost.get().cardShaken(cd);
		else {
			SpriteLayer.repaintAll(cd);
			Scene3DPart w = Scene3DWorld.shown(cd); // (the card's 3D space shakes too: FOLLOW-CAMERA-3D-SPEC-ja.md §3.6)
			if (w != null && !w.shownNodes().isEmpty()) w.repaint();
		}
	}

	/** The offset now: x, y (pixels) and the turn (degrees); null when it does not shake (or the player turned shakes off) */
	static double[] offset(OCard cd, boolean wholeCard) {
		double[] o = raw(cd, wholeCard);
		return o == null || off ? null : o;
	}
	private static synchronized double[] raw(OCard cd, boolean wholeCard) {
		if (cd == null || cd != card) return null;
		Shake s = wholeCard ? whole : camera;
		if (s == null) return null;
		double t = (GameClock.now() - s.start) / 1e9;
		if (t >= s.seconds || t < 0) return null;
		double k = decay(t, s.seconds), u = t * s.frequency;
		return new double[]{s.strength * k * noise(s.seed, 0, u), s.strength * k * noise(s.seed, 1, u), s.rotation * k * noise(s.seed, 2, u)};
	}
	/** the cameraShake of a card: the camera's offset now, x,y (and the turn when it has one); 0,0 when still */
	static String text(OCard cd) {
		double[] o = offset(cd, false);
		if (o == null) return "0,0";
		String xy = OSprite.num(Math.round(o[0] * 100) / 100.0) + "," + OSprite.num(Math.round(o[1] * 100) / 100.0);
		return o[2] == 0 ? xy : xy + "," + OSprite.num(Math.round(o[2] * 100) / 100.0);
	}

	/** A shake's strength and time as it runs now ("" when none): for the tests */
	static synchronized String describe(OCard cd, boolean wholeCard) {
		Shake s = cd == null || cd != card ? null : wholeCard ? whole : camera;
		return s == null ? "" : OSprite.num(s.strength) + "," + OSprite.num(s.seconds);
	}
	/** How much is left at t of a shake of the time given (1 → 0, the square of the time left) */
	static double decay(double t, double seconds) {
		if (seconds <= 0 || t >= seconds) return 0;
		double f = 1 - t / seconds;
		return f * f;
	}
	/** Smooth noise -1..1 at u for a seed and an axis: a value at each whole u, joined by a smoothstep */
	static double noise(int seed, int axis, double u) {
		long i = (long) Math.floor(u);
		double f = u - i, s = f * f * (3 - 2 * f);
		double a = lattice(seed, axis, i), b = lattice(seed, axis, i + 1);
		return a + (b - a) * s;
	}
	private static double lattice(int seed, int axis, long i) {
		long h = seed * 0x9E3779B97F4A7C15L ^ (axis + 1) * 0xC2B2AE3D27D4EB4FL ^ i * 0x165667B19E3779F9L;
		h ^= h >>> 33; h *= 0xFF51AFD7ED558CCDL; h ^= h >>> 33; h *= 0xC4CEB9FE1A85EC53L; h ^= h >>> 33;
		return ((h >>> 11) * 0x1.0p-53) * 2 - 1;
	}
}
