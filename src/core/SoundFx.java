import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a sound channel does to its sounds (SOUND-MIXER-SPEC-ja.md §7.2): muffle, as through a wall or under water, and reverb.
 * The desktop's mixer and an exported movie run a {@link Chain}. The browser does the same with its own parts: a
 * BiquadFilterNode has the formula of {@link #lowpass}, a ConvolverNode is given the {@link #impulse} of the {@link Room} -
 * the reverb adds up what goes in, so its answer to one click is all there is to know of it.
 */
final class SoundFx {
	private SoundFx() {}

	/** A changed value glides there over this; a new reverbSize takes the old one's place over ROOM_SECONDS */
	static final double GLIDE_SECONDS = SoundChannels.GLIDE_SECONDS, ROOM_SECONDS = 0.050;

	// ================================================================== the values

	/** The muffle (above 0 to 100) as the frequency the sound is cut off above: even steps are heard as even */
	static double muffleHz(double muffle) { return 20000 * Math.pow(0.01, muffle / 100); }
	/** How much of the reverb (0 to 100) is heard, and how much of the sound itself then: together as loud as before */
	static double wet(double reverb) { return 0.8 * reverb / 100; }
	static double dry(double reverb) { double w = wet(reverb); return Math.sqrt(1 - w * w); }
	/** The reverbSize as the sound takes it: whole steps */
	static int size(double reverbSize) { return (int) Math.round(Math.max(0, Math.min(100, reverbSize))); }
	/** How long a sound rings (until it is 60 dB quieter): 0.3 s in a small room (0), 1.5 s in a hall (50), 4 s in a cathedral (100) */
	static double seconds(int size) { double x = size / 100.0; return Math.exp(-1.20397 + x * (3.84770 - x * 1.25744)); }

	// ================================================================== muffle

	/** The low-pass filter of WebAudio's BiquadFilterNode with its Q at -3.01 dB (no peak): b0 b1 b2 a1 a2, a0 being 1 */
	static void lowpass(double hz, double rate, double[] c) {
		if (hz >= rate / 2) { c[0] = 1; c[1] = c[2] = c[3] = c[4] = 0; return; } // (through as it is, as the browsers' is)
		double w = 2 * Math.PI * hz / rate, cos = Math.cos(w), alpha = Math.sin(w) / Math.sqrt(2), a0 = 1 + alpha;
		c[0] = c[2] = (1 - cos) / 2 / a0;
		c[1] = (1 - cos) / a0;
		c[3] = -2 * cos / a0;
		c[4] = (1 - alpha) / a0;
	}

	// ================================================================== reverb

	/** The echoes of a hall (size 50), in seconds, and what smears them: lengths with no common measure, for each ear its own */
	private static final double[][] ECHOES = {
		{0.02971, 0.03137, 0.03359, 0.03613, 0.03847, 0.04111, 0.04373, 0.04639},
		{0.03029, 0.03203, 0.03407, 0.03559, 0.03911, 0.04057, 0.04441, 0.04583}};
	private static final double[][] SMEARS = {{0.01213, 0.00883, 0.00587, 0.00341}, {0.01171, 0.00919, 0.00563, 0.00367}};
	private static final float SMEAR = 0.55f;
	/** The high sounds (above this) are gone after this part of the time */
	private static final double HIGH_HZ = 5000, HIGH_SHARE = 0.45;
	/** Below this nothing is kept: numbers near 0 are slow to work with */
	private static final float NOTHING = 1e-15f;

	/** A delay that repeats, each time quieter and duller: one wall-to-wall path */
	private static final class Echo {
		final float[] line; final float back, dull;
		int at; float low;
		Echo(double delay, double rate, double ring) {
			line = new float[Math.max(1, (int) Math.round(delay * rate))];
			double d = line.length / rate, all = Math.pow(10, -3 * d / ring), high = Math.pow(10, -3 * d / (ring * HIGH_SHARE));
			back = (float) all;
			// a one-pole low-pass whose loss at HIGH_HZ is what the high sounds lose more
			double q = high / all * (high / all), a = 1 - q, b = 1 - q * Math.cos(2 * Math.PI * HIGH_HZ / rate);
			dull = (float) ((b - Math.sqrt(b * b - a * a)) / a);
		}
		void add(float[] in, float[] out, int n, float sign) {
			float[] line = this.line;
			float low = this.low, dull = this.dull, back = this.back;
			for (int i = 0; i < n; ) { // (a stretch up to the end of the line)
				int to = Math.min(n, i + line.length - at), shift = at - i;
				at += to - i;
				for (; i < to; i++) {
					float x = line[i + shift];
					out[i] += sign * x;
					low = x + (low - x) * dull;
					if (low < NOTHING && low > -NOTHING) low = 0;
					line[i + shift] = in[i] + low * back;
				}
				if (at == line.length) at = 0;
			}
			this.low = low;
		}
	}
	/** A delay that lets every pitch through as loud, but not at one time: an echo becomes a murmur */
	private static final class Smear {
		final float[] line; int at;
		Smear(double delay, double rate) { line = new float[Math.max(1, (int) Math.round(delay * rate))]; }
		void run(float[] x, int n) {
			float[] line = this.line;
			for (int i = 0; i < n; ) {
				int to = Math.min(n, i + line.length - at), shift = at - i;
				at += to - i;
				for (; i < to; i++) {
					float y = line[i + shift] - SMEAR * x[i], keep = x[i] + SMEAR * y;
					line[i + shift] = keep < NOTHING && keep > -NOTHING ? 0 : keep;
					x[i] = y;
				}
				if (at == line.length) at = 0;
			}
		}
	}

	/** The reverb of one size: eight echoes and four smears for each ear, from both sides of the sound together */
	static final class Room {
		final int size;
		/** Frames until it is quiet after the last sound (96 dB) */
		final int ring;
		private final Echo[][] echoes = new Echo[2][8];
		private final Smear[][] smears = new Smear[2][4];
		private final float gain;
		Room(int size, double rate) { this(size, rate, loudness(size, rate)); }
		private Room(int size, double rate, float gain) {
			this.size = size;
			this.gain = gain;
			double ring = seconds(size), scale = size < 50 ? 0.5 + size / 100.0 : 1 + (size - 50) * 0.006;
			this.ring = (int) (ring * RING * rate);
			for (int ear = 0; ear < 2; ear++) {
				for (int k = 0; k < 8; k++) echoes[ear][k] = new Echo(ECHOES[ear][k] * scale, rate, ring);
				for (int k = 0; k < 4; k++) smears[ear][k] = new Smear(SMEARS[ear][k] * scale, rate);
			}
		}
		/** The next n frames of the reverb of a sound */
		void run(float[] in, float[] left, float[] right, int n) {
			for (int ear = 0; ear < 2; ear++) {
				float[] out = ear == 0 ? left : right;
				java.util.Arrays.fill(out, 0, n, 0);
				// (every other one upside down, not the same ones for both ears: no boom, and a wide sound)
				for (int k = 0; k < 8; k++) echoes[ear][k].add(in, out, n, ((ear == 0 ? k : k / 2) & 1) == 0 ? gain : -gain);
				for (Smear s : smears[ear]) s.run(out, n);
			}
		}
	}

	private static final int BLOCK = 512;
	/** A room is done with a sound after this many times its {@link #seconds}: 96 dB quieter */
	static final double RING = 1.6;
	/** A room's answer to a click: the left ear's, the right one's, until it is 60 dB quieter */
	static float[][] impulse(int size, double rate) { return answer(new Room(size, rate), (int) (seconds(size) * rate), 0); }
	/** (to a click, or to one whose high sounds are weaker: each frame dull times the one before) */
	private static float[][] answer(Room room, int frames, double dull) {
		float[][] all = new float[2][frames];
		float[] in = new float[BLOCK], l = new float[BLOCK], r = new float[BLOCK];
		for (int i = 0; i < BLOCK; i++) in[i] = i == 0 ? 1 : (float) (in[i - 1] * dull);
		for (int at = 0; at < frames; at += BLOCK) {
			int n = Math.min(BLOCK, frames - at);
			room.run(in, l, r, n);
			System.arraycopy(l, 0, all[0], at, n); System.arraycopy(r, 0, all[1], at, n);
			if (at == 0) java.util.Arrays.fill(in, 0);
		}
		return all;
	}
	/** What makes the reverb of a size as loud as the sound itself, for music and voices, which have most below 1200 Hz (a
	 *  room keeps the low sounds longer); worked out once (a part of the time tells it) */
	private static final Map<Long, Float> LOUDNESS = new LinkedHashMap<>();
	static float loudness(int size, double rate) {
		Long key = (long) rate << 8 | size;
		synchronized (LOUDNESS) { Float known = LOUDNESS.get(key); if (known != null) return known; }
		double sum = 0, dull = Math.exp(-2 * Math.PI * 1200 / rate);
		for (float[] ear : answer(new Room(size, rate, 1f), (int) (seconds(size) * 0.5 * rate), dull)) for (float x : ear) sum += (double) x * x;
		float gain = (float) Math.sqrt(2 / (1 - dull * dull) / sum);
		synchronized (LOUDNESS) { LOUDNESS.put(key, gain); }
		return gain;
	}

	// ================================================================== the two together, as a channel has them

	/** A value on its way to another, in so many frames */
	private static final class Glide {
		double now, goal, step; int left;
		Glide(double v) { now = goal = v; }
		void to(double v, int frames) {
			if (v == goal && (left > 0 || now == goal)) return;
			goal = v;
			if (frames <= 0) { now = v; left = 0; }
			else { left = frames; step = (v - now) / frames; }
		}
		double next() { if (left > 0) { now += step; if (--left == 0) now = goal; } return now; }
		boolean still() { return left == 0; }
	}

	/** The effects of one channel: stretches of the sum of its sounds go through, in order. One thread's. */
	static final class Chain {
		private final double rate;
		private final int glide, change;
		/** the cut-off, as its logarithm; at half the rate the sound goes through as it is */
		private final double open;
		private final Glide cut, dry = new Glide(1), wet = new Glide(0);
		private final double[] c = new double[5];
		private double cutOf = Double.NaN;
		/** the last two in and out, for each side */
		private final double[][] past = new double[2][4];
		/** A room. The sound comes into it bit by bit (its first echoes would be heard as a click), and when another takes its
		 *  place, or after so many frames (a closed stack's grace), what rings in it goes out */
		private static final class Placed { final Room room; final Glide in, level = new Glide(1); int hold; boolean leaves; Placed(Room r, double in) { room = r; this.in = new Glide(in); } }
		private final List<Placed> rooms = new ArrayList<>();
		/** Frames the reverb still rings without any new sound */
		private int rings;
		private final float[] mono = new float[BLOCK], coming = new float[BLOCK], l = new float[BLOCK], r = new float[BLOCK], wetL = new float[BLOCK], wetR = new float[BLOCK];

		Chain(double rate) {
			this.rate = rate;
			glide = (int) (GLIDE_SECONDS * rate);
			change = (int) (ROOM_SECONDS * rate);
			open = Math.log(rate / 2);
			cut = new Glide(open);
		}

		/** The channel's values from here on. atOnce: nothing sounds on it (and nothing rings) */
		void set(double muffle, double reverb, double reverbSize, boolean atOnce) {
			int frames = atOnce ? 0 : glide, size = size(reverbSize);
			cut.to(muffle > 0 ? Math.log(Math.min(rate / 2, muffleHz(muffle))) : open, frames);
			dry.to(dry(reverb), frames);
			wet.to(wet(reverb), frames);
			if (reverb <= 0) { if (atOnce) rooms.clear(); return; } // (else the room goes once it is not heard any more)
			Placed now = room();
			if (now != null && now.room.size == size) return;
			if (atOnce) rooms.clear();
			for (Placed p : rooms) if (!p.leaves) { p.leaves = true; p.level.to(0, change); }
			Placed next = new Placed(new Room(size, rate), atOnce ? 1 : 0);
			next.in.to(1, change);
			rooms.add(next);
		}
		private Placed room() { for (Placed p : rooms) if (!p.leaves) return p; return null; }
		/** The stack closed: what rings goes on for so many frames, then goes out; a sound from now on has a room of its own */
		void release(int hold, int fade) {
			for (Placed p : rooms) if (!p.leaves) { p.leaves = true; p.hold = hold; p.level.to(0, fade); }
		}

		/** The sounds come through again after a while they did not: what the filter has of the last ones is not theirs */
		void fresh() { for (double[] p : past) java.util.Arrays.fill(p, 0); }
		/** It changes nothing now, and nothing rings: the sounds need not go through */
		boolean idle() { return cut.still() && cut.goal == open && wet.still() && wet.goal == 0 && rooms.isEmpty(); }

		/** What it played before still rings: {@link #run} goes on without a sound */
		boolean ringing() { return rings > 0; }

		/** n frames of the channel's sound in place. sounds: false when nothing is playing on it (what rings is all there is) */
		void run(float[] left, float[] right, int from, int n, boolean sounds) {
			for (int at = 0; at < n; at += BLOCK) block(left, right, from + at, Math.min(BLOCK, n - at), sounds);
		}
		private void block(float[] left, float[] right, int from, int n, boolean sounds) {
			boolean muffles = !cut.still() || cut.goal != open;
			if (muffles) {
				double[] a = past[0], b = past[1];
				for (int i = 0; i < n; i++) {
					double f = cut.next();
					if (f != cutOf) { cutOf = f; lowpass(f == open ? rate : Math.exp(f), rate, c); }
					left[from + i] = (float) through(a, left[from + i]);
					right[from + i] = (float) through(b, right[from + i]);
				}
			}
			// (what went through as it was: the filter that comes in next goes on from it without a step)
			else for (int side = 0; side < 2; side++) {
				float[] x = side == 0 ? left : right;
				double[] p = past[side];
				for (int i = Math.max(0, n - 2); i < n; i++) { p[1] = p[0]; p[0] = x[from + i]; p[3] = p[2]; p[2] = x[from + i]; }
			}
			if (rooms.isEmpty()) { rings = 0; return; }
			for (int i = 0; i < n; i++) mono[i] = (left[from + i] + right[from + i]) * 0.5f;
			java.util.Arrays.fill(wetL, 0, n, 0); java.util.Arrays.fill(wetR, 0, n, 0);
			for (int k = rooms.size() - 1; k >= 0; k--) {
				Placed p = rooms.get(k);
				boolean comes = !p.in.still();
				if (comes) for (int i = 0; i < n; i++) coming[i] = (float) (mono[i] * p.in.next());
				p.room.run(comes ? coming : mono, l, r, n);
				if (p.level.still()) { float g = (float) p.level.now; for (int i = 0; i < n; i++) { wetL[i] += l[i] * g; wetR[i] += r[i] * g; } }
				else for (int i = 0; i < n; i++) {
					double g = p.hold > 0 ? p.level.now : p.level.next();
					if (p.hold > 0) p.hold--;
					wetL[i] += l[i] * g; wetR[i] += r[i] * g;
				}
				if (p.leaves && p.hold <= 0 && p.level.still()) rooms.remove(k);
			}
			if (dry.still() && wet.still()) {
				float d = (float) dry.now, w = (float) wet.now;
				for (int i = 0; i < n; i++) { left[from + i] = left[from + i] * d + wetL[i] * w; right[from + i] = right[from + i] * d + wetR[i] * w; }
			}
			else for (int i = 0; i < n; i++) {
				double d = dry.next(), w = wet.next();
				left[from + i] = (float) (left[from + i] * d + wetL[i] * w);
				right[from + i] = (float) (right[from + i] * d + wetR[i] * w);
			}
			if (sounds) { rings = 0; for (Placed p : rooms) rings = Math.max(rings, p.room.ring); }
			else rings = Math.max(0, rings - n);
			if (wet.still() && wet.goal == 0) { rooms.clear(); rings = 0; }
		}
		private double through(double[] p, double x) {
			double y = c[0] * x + c[1] * p[0] + c[2] * p[1] - c[3] * p[2] - c[4] * p[3];
			if (y < NOTHING && y > -NOTHING) y = 0;
			p[1] = p[0]; p[0] = x; p[3] = p[2]; p[2] = y;
			return y;
		}
	}
}
