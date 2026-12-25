import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Muffle and reverb of the sound channels (SOUND-MIXER-SPEC-ja.md, stage 2). The calculations alone: what muffle takes away
 * at each pitch, how long a room rings, that it is as loud as the sound itself, that a ConvolverNode with the room's answer
 * to a click (the browser) does the same as the chain (the desktop, a movie), no click as anything changes, the tail's end.
 * The properties in the player's loop and what the page is told. Then the samples: the desktop's mixer and an exported
 * movie's mix alike, other sounds untouched, muted and a closed stack silence the tail too, and how fast it is.
 */
public class SoundFxTest {
	private static void check(boolean ok, String message) { SoundChannelTest.check(ok, message); }
	private static void is(String got, String want, String what) { SoundChannelTest.is(got, want, what); }
	private static double db(double ratio) { return 20 * Math.log10(ratio); }

	public static void main(String[] args) throws Exception {
		muffle();
		rooms();
		convolved();
		changes();
		tail();
		Path dir = Files.createTempDirectory("hz-soundfx");
		Path folder = dir.resolve("Cave.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		SoundChannelTest.sound(9001, "Coin", 1);
		values(sim);
		page(sim);
		SoundChannelTest.byHand();
		samples();
		speed();
		System.out.println("SoundFxTest: OK");
		System.exit(0);
	}

	// ================================================================== the calculations

	private static float[] sine(double hz, double rate, int n, double size) { float[] s = new float[n]; for (int i = 0; i < n; i++) s[i] = (float) (size * Math.sin(2 * Math.PI * hz * i / rate)); return s; }
	private static float[] noise(int n, int seed) { Random r = new Random(seed); float[] s = new float[n]; for (int i = 0; i < n; i++) s[i] = (float) (0.1 * r.nextGaussian()); return s; }
	/** A noise of mostly low sounds, as music is */
	private static float[] lowNoise(int n, int seed) { float[] s = noise(n, seed); for (int i = 1; i < n; i++) s[i] += s[i - 1] * 0.85f; return s; }

	/** §7.2: above the cut-off 12 dB less an octave, below it as it was, no peak; 0 changes nothing */
	private static void muffle() {
		for (double[] want : new double[][]{{50, 2000}, {100, 200}, {25, 6325}})
			check(Math.abs(SoundFx.muffleHz(want[0]) - want[1]) < 1, "muffle " + want[0] + " cuts at " + SoundFx.muffleHz(want[0]));
		for (double rate : new double[]{44100, 48000}) for (double m : new double[]{30, 50, 80, 100}) {
			double hz = SoundFx.muffleHz(m);
			for (double[] at : new double[][]{{0.25, 0, 0.1}, {0.5, -0.26, 0.15}, {1, -3.01, 0.1}, {2, -12.3, 0.8}}) {
				float[] l = sine(hz * at[0], rate, (int) rate, 0.5), r = l.clone(), was = l.clone();
				SoundFx.Chain c = new SoundFx.Chain(rate);
				c.set(m, 0, 50, true);
				c.run(l, r, 0, l.length, true);
				double got = db(SoundChannelTest.rms(l, l.length / 2, l.length) / SoundChannelTest.rms(was, l.length / 2, l.length));
				check(Math.abs(got - at[1]) < (at[0] > 1 && m < 50 ? 3 : at[2]) /* (near half the rate it falls faster) */, "muffle " + m + " at " + at[0] + " times the cut-off, " + rate + " Hz: " + got + " dB (want " + at[1] + ")");
				check(java.util.Arrays.equals(l, r), "both sides alike");
			}
		}
		float[] l = noise(5000, 1), r = noise(5000, 2), a = l.clone(), b = r.clone();
		SoundFx.Chain c = new SoundFx.Chain(44100);
		check(c.idle(), "nothing to do at first");
		c.set(0, 0, 80, false);
		check(c.idle(), "nor with 0, whatever the size");
		c.run(l, r, 0, 5000, true);
		check(java.util.Arrays.equals(l, a) && java.util.Arrays.equals(r, b), "muffle 0 and reverb 0 change no sample");
	}

	/** A band an octave wide */
	private static double[] band(float[] x, double hz, double rate) {
		double w = 2 * Math.PI * hz / rate, al = Math.sin(w) / 2.8, a0 = 1 + al, x1 = 0, x2 = 0, y1 = 0, y2 = 0;
		double[] y = new double[x.length];
		for (int i = 0; i < x.length; i++) {
			double v = (al * x[i] - al * x2 + 2 * Math.cos(w) * y1 - (1 - al) * y2) / a0;
			x2 = x1; x1 = x[i]; y2 = y1; y1 = v; y[i] = v;
		}
		return y;
	}
	/** The seconds until it is 60 dB quieter, from how it falls between 5 and 35 dB (what is left of it after each moment) */
	private static double rings(double[] h, double rate) {
		double[] left = new double[h.length + 1];
		for (int i = h.length - 1; i >= 0; i--) left[i] = left[i + 1] + h[i] * h[i];
		int a = 0, b;
		while (10 * Math.log10(left[a] / left[0]) > -5) a++;
		for (b = a; b < h.length - 1 && 10 * Math.log10(left[b] / left[0]) > -35; ) b++;
		return (b - a) / rate * 2;
	}
	private static void rooms() {
		check(Math.abs(SoundFx.seconds(0) - 0.3) < 0.005 && Math.abs(SoundFx.seconds(50) - 1.5) < 0.01 && Math.abs(SoundFx.seconds(100) - 4) < 0.02,
			"0.3, 1.5 and 4 seconds: " + SoundFx.seconds(0) + " " + SoundFx.seconds(50) + " " + SoundFx.seconds(100));
		for (int i = 1; i <= 100; i++) check(SoundFx.seconds(i) > SoundFx.seconds(i - 1), "a larger room rings longer: " + i);
		for (double rate : new double[]{44100, 48000}) for (int size : new int[]{0, 25, 50, 75, 100}) {
			float[][] h = SoundFx.impulse(size, rate);
			String what = "size " + size + " at " + rate + " Hz: ";
			double want = SoundFx.seconds(size), mid = rings(band(h[0], 500, rate), rate), high = rings(band(h[0], 8000, rate), rate);
			check(Math.abs(mid / want - 1) < 0.12, what + "rings " + mid + " s (want " + want + ")");
			check(high < mid * 0.75, what + "the high sounds go first: " + high + " s of " + mid);
			double l = 0, r = 0, both = 0, peak = 0;
			for (int i = 0; i < h[0].length; i++) { l += h[0][i] * h[0][i]; r += h[1][i] * h[1][i]; both += h[0][i] * h[1][i]; peak = Math.max(peak, Math.abs(h[0][i])); }
			check(l + r > 0.8 && l + r < 2 && Math.abs(l - r) < 0.1, what + "each ear as loud: " + l + " " + r);
			check(Math.abs(both) < 0.15, what + "the ears hear it differently: " + both);
			check(peak < 0.25, what + "no single echo stands out: " + peak);
		}
		// as loud with any amount of it
		for (double reverb : new double[]{10, 40, 70, 100}) {
			float[] l = lowNoise(44100 * 6, 3), r = l.clone();
			double was = SoundChannelTest.rms(l, 44100 * 3, l.length);
			SoundFx.Chain c = new SoundFx.Chain(44100);
			c.set(0, reverb, 50, true);
			c.run(l, r, 0, l.length, true);
			double got = db(SoundChannelTest.rms(l, 44100 * 3, l.length) / was);
			check(Math.abs(got) < 0.5, "reverb " + reverb + " is as loud: " + got + " dB");
		}
	}

	/** The browser's way (a ConvolverNode with the impulse, from both sides together) is the chain's, to what the impulse leaves out (60 dB) */
	private static void convolved() {
		float[][] h = SoundFx.impulse(20, 48000);
		float[] l = new float[40000], r = new float[40000];
		System.arraycopy(noise(9000, 4), 0, l, 100, 9000);
		System.arraycopy(noise(7000, 5), 0, r, 900, 7000);
		double[] want = new double[l.length];
		double dry = Math.sqrt(1 - 0.48 * 0.48), wet = 0.48;
		for (int i = 0; i < 12000; i++) { double x = (l[i] + r[i]) / 2; if (x != 0) for (int k = 0; k < h[0].length && i + k < want.length; k++) want[i + k] += x * h[0][k] * wet; }
		for (int i = 0; i < l.length; i++) want[i] += l[i] * dry;
		SoundFx.Chain c = new SoundFx.Chain(48000);
		c.set(0, 60, 20, true);
		c.run(l, r, 0, l.length, true);
		double off = 0, all = 0;
		for (int i = 0; i < l.length; i++) { off += (l[i] - want[i]) * (l[i] - want[i]); all += want[i] * want[i]; }
		check(10 * Math.log10(off / all) < -50, "a convolution with the impulse is the same: " + 10 * Math.log10(off / all) + " dB");
	}

	/** Nothing clicks as a value changes, at any time of the sound */
	private static void changes() {
		int n = 44100 * 4;
		float[] l = sine(441, 44100, n, 0.4), r = l.clone();
		SoundFx.Chain c = new SoundFx.Chain(44100);
		Random q = new Random(9);
		double[][] sets = {{0, 100, 50}, {90, 100, 50}, {0, 100, 10}, {0, 100, 100}, {0, 0, 100}, {40, 0, 100}, {40, 60, 30}, {0, 60, 30}, {100, 100, 0}, {0, 0, 50}, {1, 1, 50}, {0, 0, 0}};
		int at = 0;
		for (double[] s : sets) { int k = 12000 + q.nextInt(2500); c.run(l, r, at, k, true); at += k; c.set(s[0], s[1], s[2], false); }
		c.run(l, r, at, n - at, true);
		double step = 0.4 * 2 * Math.PI / 100, most = Math.max(SoundChannelTest.jump(l), SoundChannelTest.jump(r));
		check(most < step * 3.2, "no click: the greatest step " + most + " (the sine's own " + step + ")");
		// (how bent it is from one sample to the next: a click is far more)
		double bend = 0;
		for (int i = 2; i < n; i++) bend = Math.max(bend, Math.abs(l[i] - 2 * l[i - 1] + l[i - 2]));
		check(bend < step * 0.2, "no corner either: " + bend);
		check(c.idle(), "back to nothing to do");
	}

	/** It rings on without a sound, ends, and can be told to go out */
	private static void tail() {
		float[] l = new float[512], r = new float[512];
		SoundFx.Chain c = new SoundFx.Chain(44100);
		c.set(0, 50, 50, true);
		check(!c.ringing(), "nothing has sounded");
		l[0] = r[0] = 1;
		c.run(l, r, 0, 512, true);
		int chunks = 0;
		double last = 1;
		for (; c.ringing() && chunks < 1000; chunks++) {
			java.util.Arrays.fill(l, 0); java.util.Arrays.fill(r, 0);
			c.run(l, r, 0, 512, false);
			last = SoundChannelTest.rms(l, 0, 512);
		}
		double seconds = chunks * 512 / 44100.0;
		check(Math.abs(seconds - 1.5 * 1.6) < 0.1, "it ends after " + seconds + " s");
		check(last > 0 && last < 1e-5, "quiet by then: " + last);
		check(!c.idle(), "and the next sound has it again");
		// closed: on for a moment, then out
		float[] a = noise(44100 * 3, 6), b = a.clone();
		c.run(a, b, 0, 44100, true);
		java.util.Arrays.fill(a, 44100, a.length, 0); java.util.Arrays.fill(b, 44100, b.length, 0);
		c.release(22050, 11025);
		c.run(a, b, 44100, 88200, false);
		check(SoundChannelTest.rms(a, 44100 + 20000, 44100 + 22050) > 1e-3, "it rings on for a moment");
		check(SoundChannelTest.rms(a, 44100 + 33100, 44100 + 40000) == 0, "and is out after the fade");
		check(!c.ringing(), "nothing rings");
	}

	// ================================================================== the properties

	private static String fn(PlayerSim sim, String e) { return SoundChannelTest.fn(sim, e); }
	private static void msg(PlayerSim sim, String line) { SoundChannelTest.msg(sim, line); }
	private static void fails(PlayerSim sim, String line, String why) { String e = SoundChannelTest.error(sim, line); check(e.contains(why), line + " → " + e); }
	private static final String CAVE = "soundChannel \"Cave\"";

	private static void values(PlayerSim sim) throws Exception {
		is(fn(sim, "the muffle of " + CAVE + " && the reverb of " + CAVE + " && the reverbSize of " + CAVE), "0 0 50", "as it is at first");
		msg(sim, "set the muffle of " + CAVE + " to 70");
		msg(sim, "set the reverb of " + CAVE + " to 45.5");
		msg(sim, "set the reverbSize of " + CAVE + " to 80");
		is(fn(sim, "the muffle of " + CAVE + " && the reverb of " + CAVE + " && the reverbSize of " + CAVE), "70 45.5 80", "as set");
		is(sim.effects.get(SoundChannels.of("Cave").key), "muffle 70.0 reverb 45.5 size 80.0", "the page is told");
		msg(sim, "set the muffle of " + CAVE + " to 300");
		msg(sim, "set the reverb of " + CAVE + " to -5");
		is(fn(sim, "the muffle of " + CAVE + " && the reverb of " + CAVE), "100 0", "0 to 100");
		for (String p : new String[]{"muffle", "reverb", "reverbSize"}) fails(sim, "set the " + p + " of " + CAVE + " to \"deep\"", "Specify a number for " + p);
		msg(sim, "set the muffle of " + CAVE + " to 0");
		msg(sim, "tween the muffle of " + CAVE + " to 80 in 0.5 seconds with easing \"linear\"");
		msg(sim, "tween the reverb of " + CAVE + " to 60 in 0.5 seconds");
		SoundChannelTest.run(sim, 250);
		double half = Double.parseDouble(fn(sim, "the muffle of " + CAVE));
		check(half > 30 && half < 70, "half way: " + half);
		SoundChannelTest.run(sim, 500);
		is(fn(sim, "the muffle of " + CAVE + " && the reverb of " + CAVE), "80 60", "the end of the tweens");
		fails(sim, "tween the reverbSize of " + CAVE + " to 10 in 1 second", "tween can't move the reverbsize");
		// a numbered channel has them too; a channel only has those
		msg(sim, "set the reverb of soundChannel 2 to 30");
		is(sim.effects.get(2), "muffle 0.0 reverb 30.0 size 50.0", "a numbered channel");
		msg(sim, "set the reverb of soundChannel 2 to 0");
		fails(sim, "set the echo of " + CAVE + " to 10", "echo");
		// closed: as at first, told with the next sound
		SoundChannels.close();
		is(fn(sim, "the muffle of " + CAVE + " && the reverb of " + CAVE + " && the reverbSize of " + CAVE), "0 0 50", "a closed stack's channel");
		msg(sim, "play \"Coin\" on " + CAVE);
		is(sim.effects.get(SoundChannels.of("Cave").key), "muffle 0.0 reverb 0.0 size 50.0", "the next sound has none");
		msg(sim, "play stop on " + CAVE);
	}

	/** The page has to be given the room's answer to a click, before the values that need it and once for each size */
	private static void page(PlayerSim sim) throws Exception {
		check(sim.rooms.isEmpty(), "a host that works it out itself is given none: " + sim.rooms);
		sim.roomRate = 48000;
		msg(sim, "set the reverbSize of " + CAVE + " to 10");
		check(sim.rooms.isEmpty(), "none without reverb");
		msg(sim, "set the reverb of " + CAVE + " to 20");
		int frames = (int) (SoundFx.seconds(10) * 48000), key = SoundChannels.of("Cave").key;
		is(sim.rooms.toString(), "[" + key + ": " + frames + " " + frames + "]", "a room");
		msg(sim, "set the reverb of " + CAVE + " to 50");
		msg(sim, "set the muffle of " + CAVE + " to 50");
		msg(sim, "set the reverbSize of " + CAVE + " to 10.2");
		check(sim.rooms.size() == 1, "the same size is not sent again: " + sim.rooms);
		msg(sim, "set the reverbSize of " + CAVE + " to 60");
		check(sim.rooms.size() == 2, "another size is");
		msg(sim, "set the reverb of " + CAVE + " to 0");
		msg(sim, "set the reverb of " + CAVE + " to 20");
		check(sim.rooms.size() == 2, "off and on again: the page has it");
		sim.roomRate = 0;
		SoundChannels.close();
	}

	// ================================================================== the samples

	private static void set(OSoundChannel c, double muffle, double reverb, double size) throws xTalkException {
		c.setProperty("reverbsize", "" + size); c.setProperty("muffle", "" + muffle); c.setProperty("reverb", "" + reverb);
	}
	private static float[][] both(SoundChannelTest.Scene s, int chunks) {
		float[] d = SoundChannelTest.desktop(s, chunks), dr = SoundChannelTest.right, m = SoundChannelTest.movie(s, chunks);
		return new float[][]{d, dr, m, SoundChannelTest.right};
	}
	private static void samples() throws Exception {
		Random random = new Random(7);
		double[] low = new double[1]; // (a noise of mostly low sounds: the movie's other rate leaves it as loud)
		String noise = SoundChannelTest.wav(60000, i -> low[0] = low[0] * 0.85 + 1800 * random.nextGaussian()), tone = SoundChannelTest.wav(44100, i -> 9000 * Math.sin(2 * Math.PI * i / 100));
		String blip = SoundChannelTest.wav(8820, i -> low[0] = low[0] * 0.85 + 2500 * random.nextGaussian());
		OSoundChannel cave = SoundChannels.of("Cave"), plain = SoundChannels.of("Effects"), two = SoundChannels.numbered(2);
		double none = SoundChannels.NO_FADE;

		// the two outputs alike in every half second: loudness, and how much of it is high
		SoundChannelTest.Scene scene = new SoundChannelTest.Scene();
		scene.at(0, () -> SoundChannels.loop(null, cave, noise, none));
		scene.at(90, () -> cave.setProperty("muffle", "60"));
		scene.at(180, () -> cave.setProperty("reverb", "80"));
		scene.at(270, () -> cave.setProperty("muffle", "0"));
		scene.at(360, () -> cave.setProperty("reverbsize", "90"));
		scene.at(450, () -> cave.setProperty("volume", "40"));
		scene.at(540, () -> SoundChannels.stop(cave, none));
		scene.at(630, () -> cave.setProperty("muted", "true"));
		float[][] s = both(scene, 720);
		double[] d = SoundChannelTest.loudness(s[0], 16), m = SoundChannelTest.loudness(s[2], 16);
		StringBuilder all = new StringBuilder();
		for (int i = 0; i < 14; i++) all.append(String.format(java.util.Locale.ROOT, " %.0f/%.0f", d[i], m[i]));
		for (int i = 0; i < 14; i++) check(Math.abs(db(d[i] / m[i])) < 1.2, "the mixer and the movie alike:" + all);
		check(Math.abs(db(d[3] / d[1]) + 2.7) < 0.8, "muffle 60 takes the high part of a noise: " + db(d[3] / d[1]) + all);
		check(Math.abs(db(d[5] / d[3])) < 2 && Math.abs(db(d[7] / d[1])) < 1 && Math.abs(db(d[9] / d[1])) < 1.2, "reverb leaves it as loud:" + all);
		check(Math.abs(db(d[11] / d[9]) - db(0.4)) < 1, "the volume after it:" + all);
		check(d[12] > 100 && d[13] > 30 && d[13] < d[12], "it rings on after play stop:" + all);
		for (float[] x : new float[][]{s[0], s[2]}) check(SoundChannelTest.rms(x, (int) (x.length * 633L / 720), x.length) == 0, "muted silences what rings too, in 20 ms");

		// no click: a sine through a room, stopped at any moment; the sound begins with the first sample as before
		SoundChannelTest.Scene calm = new SoundChannelTest.Scene();
		calm.at(0, () -> set(cave, 0, 70, 20));
		calm.at(2, () -> SoundChannels.loop(null, cave, tone, 0.2));
		for (int k = 0; k < 12; k++) { int v = k % 3 * 50; calm.at(60 + k * 9, () -> set(cave, v, 100 - v, v)); }
		calm.at(200, () -> cave.setProperty("volume", "10"));
		calm.at(210, () -> cave.setProperty("volume", "100"));
		calm.at(250, () -> SoundChannels.stop(cave, none));
		double step = 9000 * 2 * Math.PI / 100;
		for (float[] x : both(calm, 420)) check(SoundChannelTest.jump(x) < step * 3, "no click: " + SoundChannelTest.jump(x) + " (a sine's own " + step + ")" + SoundChannelTest.where(x, 420));

		// each ear its own echoes, from one sound in the middle
		SoundChannelTest.Scene wide = new SoundChannelTest.Scene();
		wide.at(0, () -> set(cave, 0, 100, 60));
		wide.at(2, () -> SoundChannels.play(null, cave, blip, SoundChannelTest.notes(""), none));
		s = both(wide, 250);
		for (int k = 0; k < 4; k += 2) {
			int from = s[k].length / 5; // (after the blip itself)
			double lr = 0, ll = 0, rr = 0;
			for (int i = from; i < s[k].length; i++) { lr += s[k][i] * s[k + 1][i]; ll += s[k][i] * s[k][i]; rr += s[k + 1][i] * s[k + 1][i]; }
			check(Math.abs(lr / Math.sqrt(ll * rr)) < 0.2 && Math.abs(10 * Math.log10(ll / rr)) < 1.5, "wide: " + lr / Math.sqrt(ll * rr) + ", " + 10 * Math.log10(ll / rr) + " dB");
		}

		// the sounds elsewhere have the very samples they had; values set and taken back leave nothing
		SoundChannelTest.Scene alone = new SoundChannelTest.Scene(), beside = new SoundChannelTest.Scene();
		for (SoundChannelTest.Scene x : List.of(alone, beside)) {
			x.at(3, () -> SoundChannels.loop(null, plain, noise, 0.5));
			x.at(20, () -> SoundChannels.play(null, two, tone, SoundChannelTest.notes("c4q", "e4q"), none));
		}
		beside.at(1, () -> { set(plain, 50, 50, 10); set(plain, 0, 0, 90); set(two, 100, 100, 10); set(two, 0, 0, 10); set(cave, 80, 80, 80); cave.setProperty("muted", "true"); });
		beside.at(2, () -> SoundChannels.loop(null, cave, noise, none));
		s = both(alone, 120);
		float[][] t = both(beside, 120);
		for (int k = 0; k < 4; k++) {
			double off = 0;
			for (int i = 0; i < s[k].length; i++) off = Math.max(off, Math.abs(s[k][i] - t[k][i]));
			check(off <= (k < 2 ? 0 : 1), "sounds without effects are as they were (" + k + "): " + off); // (the movie's: added up in another order)
		}

		// a numbered channel's queue goes through them too
		SoundChannelTest.Scene queue = new SoundChannelTest.Scene();
		queue.at(0, () -> set(two, 0, 60, 50));
		queue.at(1, () -> SoundChannels.play(null, two, blip, SoundChannelTest.notes("c4q"), none));
		s = both(queue, 200);
		for (int k = 0; k < 4; k++) { double later = SoundChannelTest.rms(s[k], s[k].length * 3 / 10, s[k].length * 4 / 10); check(later > 40, "channel 2 rings (" + k + "): " + later); }

		// closed: what rings is gone within a second, and the next stack's sound has no room
		UiHost.set(new UiHost() { @Override SoundChannels.Output soundOutput() { return ChannelSound.OUT; } });
		short[] out = new short[1024];
		set(cave, 0, 100, 100);
		SoundChannels.play(null, cave, blip, SoundChannelTest.notes(""), none);
		for (int i = 0; i < 40; i++) SoundMixer68k.get().render(out, 512);
		check(SoundMixer68k.get().voiceCount() == 0 && SoundMixer68k.get().render(out, 512), "the sound is over, the room rings");
		SoundChannels.close();
		int chunks = 0;
		while (SoundMixer68k.get().render(out, 512) && chunks < 500) chunks++;
		check(chunks > 60 && chunks < 95, "the room is quiet a second after the close: " + chunks * SoundChannelTest.CHUNK + " s");
		SoundChannels.play(null, cave, blip, SoundChannelTest.notes(""), none);
		for (chunks = 0; SoundMixer68k.get().render(out, 512) && chunks < 500; chunks++) ;
		check(chunks < 25, "and the next sound has none: " + chunks);
	}

	/** Eight channels of 16 sounds, all with muffle and reverb */
	private static void speed() throws Exception {
		String hum = SoundChannelTest.wav(44100 * 11, i -> 300 * Math.sin(i * 0.1));
		short[] out = new short[1024];
		List<OSoundChannel> all = new ArrayList<>();
		for (int c = 0; c < 8; c++) all.add(SoundChannels.of("Speed " + c));
		for (int k = 0; k < 16; k++) {
			for (OSoundChannel c : all) SoundChannels.play(null, c, hum, SoundChannelTest.notes(""), SoundChannels.NO_FADE);
			SoundChannelTest.clock += 50_000_000L; // (the same sound at the same time is played once)
		}
		double[] took = new double[2];
		for (int pass = 0; pass < 2; pass++) {
			if (pass == 1) for (OSoundChannel c : all) set(c, 50, 50, 50);
			for (int i = 0; i < 100; i++) SoundMixer68k.get().render(out, 512);
			long t = System.nanoTime();
			for (int i = 0; i < 344; i++) SoundMixer68k.get().render(out, 512);
			took[pass] = (System.nanoTime() - t) / 1e6;
		}
		int voices = SoundMixer68k.get().voiceCount();
		System.out.printf("four seconds of %d sounds on 8 channels: %.0f ms, with muffle and reverb on each %.0f ms%n", voices, took[0], took[1]);
		check(voices == 128, "all of them play: " + voices);
		check(took[1] < 1500, "fast enough to go on beside a game: " + took[1] + " ms for four seconds");
		SoundChannels.close();
		while (SoundMixer68k.get().render(out, 512)) ;
	}
}
