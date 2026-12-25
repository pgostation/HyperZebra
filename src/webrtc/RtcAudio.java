import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/**
 * The sound of a room on the desktop: the microphone taken in 20 ms pieces at 16 kHz and coded once for everyone (G.722), and
 * the others' voices, each from its own jitter buffer, mixed for the loudspeaker. Inside everything is 16 kHz, mono.
 *
 * What is heard from the loudspeaker comes back through the microphone. There is no echo canceller here (the browser has one);
 * instead the microphone is turned down while the others are louder than what it takes in. With headphones it stays open.
 */
final class RtcAudio {
	static final int RATE = 16000, FRAME = 320;

	/** The microphone and the loudspeaker (tests have their own) */
	interface Devices {
		/** @throws LineUnavailableException there is none, or it is not allowed */
		Input microphone() throws Exception;
		Output speaker() throws Exception;
	}
	interface Input { int rate(); /** waits for n samples; false: it ended */ boolean read(float[] to, int n); void close(); }
	interface Output { int rate(); /** waits while enough is waiting to be played */ void write(float[] from, int n); void close(); }
	static volatile Devices devices = new JavaSound();

	/** What the microphone took: a frame for each codec, its time (20 ms steps) */
	interface Taken { void frame(byte[] g722, byte[] muLaw, long frame); }
	interface Told { void microphone(String state, String text); }

	private final Taken taken;
	private final Told told;
	private volatile boolean closed;

	RtcAudio(Taken taken, Told told) { this.taken = taken; this.told = told; }

	void close() {
		closed = true;
		synchronized (this) { mode = "off"; }
	}

	// ---------------------------------------------------------------- the microphone

	private volatile String mode = "off";
	private volatile boolean headphones;
	private Thread capture;
	private volatile float micLevel, heard;

	/** "on", "mute", "off" (told when it is so) */
	synchronized void microphone(String mode, boolean headphones) {
		if (closed) return;
		this.headphones = headphones;
		boolean was = !this.mode.equals("off");
		this.mode = mode;
		if (mode.equals("off")) { micLevel = 0; told.microphone("off", ""); return; }
		if (was && capture != null && capture.isAlive()) { told.microphone(mode, ""); return; }
		capture = new Thread(this::capture, "hz-rtc-microphone");
		capture.setDaemon(true);
		capture.start();
	}
	private void capture() {
		Input in;
		try { in = devices.microphone(); }
		catch (Exception | LinkageError e) {
			synchronized (this) { if (Thread.currentThread() == capture) mode = "off"; }
			told.microphone("failed", e.getMessage() == null ? e.toString() : e.getMessage());
			return;
		}
		try {
			told.microphone(mode, "");
			int n = in.rate() / 50;
			float[] raw = new float[n], out = new float[FRAME * 4];
			float[] held = new float[FRAME * 8];
			int holds = 0;
			Resampler down = new Resampler(in.rate(), RATE);
			RtcG722 coder = new RtcG722();
			float gain = 1, low = 0;
			for (long frame = 0; !closed && Thread.currentThread() == capture && !mode.equals("off"); ) {
				if (!in.read(raw, n)) { told.microphone("failed", "The microphone stopped"); synchronized (this) { if (Thread.currentThread() == capture) mode = "off"; } return; }
				int made = down.run(raw, n, out);
				System.arraycopy(out, 0, held, holds, made);
				holds += made;
				while (holds >= FRAME) {
					double sum = 0;
					for (int i = 0; i < FRAME; i++) {
						low += (held[i] - low) * 0.02f; // (a steady offset of the input, and rumble)
						held[i] -= low;
						sum += held[i] * held[i];
					}
					float loud = (float) Math.sqrt(sum / FRAME);
					boolean mute = mode.equals("mute");
					// the others are heard louder than this: it is their echo
					float want = !headphones && heard > 0.01f && loud < heard * 1.2f ? 0.05f : 1;
					micLevel = mute ? 0 : loud * want;
					short[] pcm = new short[FRAME];
					byte[] mu = new byte[FRAME / 2];
					for (int i = 0; i < FRAME; i++) {
						gain += (want - gain) * (want < gain ? 0.01f : 0.002f);
						pcm[i] = (short) Math.max(-32768, Math.min(32767, Math.round(held[i] * gain * 32767)));
					}
					for (int i = 0; i < mu.length; i++) mu[i] = RtcG722.muLaw((pcm[2 * i] + pcm[2 * i + 1]) / 2);
					byte[] wide = coder.encode(pcm, 0, FRAME);
					if (!mute) taken.frame(wide, mu, frame);
					frame++;
					holds -= FRAME;
					System.arraycopy(held, FRAME, held, 0, holds);
				}
			}
		} finally { micLevel = 0; in.close(); }
	}

	/** 0 to 100 as the ear has it: 60 dB below full is 0 */
	static int percent(float loud) { return loud <= 0.001f ? 0 : (int) Math.round(Math.max(0, Math.min(100, (20 * Math.log10(loud) + 60) * 100 / 60))); }
	int microphoneLevel() { return percent(micLevel); }

	// ---------------------------------------------------------------- the others' voices

	/** One other's voice: the packets that came, in order, and the sound made of them as it is played */
	final class Voice {
		private final TreeMap<Long, byte[]> packets = new TreeMap<>();
		private long newest = -1, next = -1;
		private int target = 3, calm, silent;
		private boolean playing, wide;
		private RtcG722 decoder = new RtcG722();
		private final float[] made = new float[FRAME * 16];
		private int madeCount;
		private float[] last = new float[FRAME];
		private float lastGain;
		private volatile float gain = 1, loud;

		void volume(int percent) { gain = percent / 100f; }
		int level() { return percent(loud); }

		/** A packet of the voice: G.722 (wide) or PCMU */
		void receive(int number, boolean wide, byte[] b, int off, int len) {
			if (len <= 0 || len > 1400) return;
			synchronized (this) {
				long at = newest < 0 ? number + 65536L : (newest & ~0xffffL) + number;
				if (newest >= 0) { if (at - newest > 32768) at -= 65536; else if (newest - at > 32768) at += 65536; }
				if (Math.abs(at - newest) > 3000 && newest >= 0) { packets.clear(); playing = false; next = -1; newest = -1; at = number + 65536L; } // (another start)
				if (next >= 0 && at < next) { if (playing) { target = Math.min(12, target + 1); calm = 0; } return; } // (too late: a longer buffer from now on)
				newest = Math.max(newest, at);
				this.wide = wide;
				packets.put(at, java.util.Arrays.copyOfRange(b, off, off + len));
				while (packets.size() > 60) { next = packets.firstKey() + 1; packets.pollFirstEntry(); }
			}
			play();
		}
		/** The next 20 ms, added to the mix; false: nothing from it now */
		private synchronized boolean mix(float[] mix) {
			if (!playing) {
				if (packets.size() < target) { if (packets.isEmpty() || ++silent < 25) { loud = 0; return false; } }
				playing = true; silent = 0;
				next = packets.firstKey();
			}
			while (madeCount < FRAME) {
				byte[] p = packets.remove(next);
				if (p != null) { decode(p); next++; silent = 0; continue; }
				if (packets.isEmpty()) {
					if (++silent > 5) { playing = false; madeCount = 0; target = Math.min(12, target + (silent < 8 ? 1 : 0)); next = -1; newest = -1; silent = 0; loud = 0; return false; } // (it stopped, or the network does not keep up)
				}
				else next++; // (lost: a later one is there)
				conceal();
			}
			// more waits than needed for two seconds: 20 ms of it are left out
			if (packets.size() > target + 1) { if (++calm > 100) { calm = 0; if (packets.size() < target + 3 && target > 2) target--; else { byte[] p = packets.remove(next); if (p != null) { next++; madeCount = 0; decode(p); if (madeCount < FRAME) conceal(); } } } }
			else calm = Math.max(0, calm - 2);
			double sum = 0;
			float g = gain;
			for (int i = 0; i < FRAME; i++) { float v = made[i]; sum += v * v; mix[i] += v * g; }
			loud = (float) Math.sqrt(sum / FRAME);
			madeCount -= FRAME;
			System.arraycopy(made, FRAME, made, 0, madeCount);
			return true;
		}
		private void decode(byte[] p) {
			float[] out = new float[p.length * 2];
			if (wide) { short[] s = decoder.decode(p, 0, p.length); for (int i = 0; i < s.length; i++) out[i] = s[i] / 32768f; }
			else for (int i = 0; i < p.length; i++) { float v = RtcG722.muLaw(p[i]) / 32768f; out[2 * i + 1] = v; out[2 * i] = i == 0 ? v : (v + RtcG722.muLaw(p[i - 1]) / 32768f) / 2; }
			if (lastGain > 0 && lastGain < 1) for (int i = 0; i < 80 && i < out.length; i++) out[i] *= i / 80f; // (after a gap: no click)
			add(out);
			last = out; lastGain = 1;
		}
		/** What was lost sounds as what was there, fading away */
		private void conceal() {
			float[] out = new float[FRAME];
			float from = lastGain, to = Math.max(0, lastGain - 0.35f);
			for (int i = 0; i < FRAME && last.length > 0; i++) out[i] = last[i % last.length] * (from + (to - from) * i / FRAME);
			lastGain = Math.max(0.001f, to);
			add(out);
		}
		private void add(float[] s) { int n = Math.min(s.length, made.length - madeCount); System.arraycopy(s, 0, made, madeCount, n); madeCount += n; }
	}
	private final List<Voice> voices = new ArrayList<>();
	Voice voice() { Voice v = new Voice(); synchronized (voices) { voices.add(v); } return v; }
	void remove(Voice v) { synchronized (voices) { voices.remove(v); } }

	private Thread player;
	private synchronized void play() {
		if (closed || player != null) return;
		player = new Thread(this::mixing, "hz-rtc-speaker");
		player.setDaemon(true);
		player.start();
	}
	private void mixing() {
		Output out = null;
		try { out = devices.speaker(); } catch (Exception | LinkageError e) { System.err.println("WebRTC: no sound output: " + e.getMessage()); }
		try {
			Resampler up = out == null ? null : new Resampler(RATE, out.rate());
			float[] mix = new float[FRAME], made = new float[out == null ? 0 : out.rate() / 50 * 2 + 16];
			long due = System.nanoTime();
			for (int idle = 0; !closed && idle < 500; idle++) { // (ten seconds without a voice: the loudspeaker is let go)
				java.util.Arrays.fill(mix, 0);
				List<Voice> now;
				synchronized (voices) { now = new ArrayList<>(voices); }
				for (Voice v : now) if (v.mix(mix)) idle = 0;
				double sum = 0;
				for (int i = 0; i < FRAME; i++) {
					float v = mix[i], a = Math.abs(v);
					if (a > 0.7f) v = Math.signum(v) * (0.7f + 0.3f * (float) Math.tanh((a - 0.7f) / 0.3f)); // (many voices at once)
					mix[i] = v;
					sum += v * v;
				}
				float loud = (float) Math.sqrt(sum / FRAME);
				heard = Math.max(loud, heard * 0.92f);
				if (out != null) out.write(made, up.run(mix, FRAME, made));
				else { due += 20_000_000; long wait = due - System.nanoTime(); if (wait > 0) try { Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000)); } catch (InterruptedException e) { return; } }
			}
		} finally {
			heard = 0;
			if (out != null) out.close();
			boolean more = false;
			synchronized (this) { player = null; }
			synchronized (voices) { for (Voice v : voices) synchronized (v) { more |= !v.packets.isEmpty(); } }
			if (more) play();
		}
	}

	// ---------------------------------------------------------------- another rate

	/** From one sample rate to another, band limited (a windowed sinc, a table for each place between two samples) */
	static final class Resampler {
		private final int in, out, taps;
		private final float[][] table;
		private final float[] x;
		private int filled, phase;
		Resampler(int from, int to) {
			int a = from, b = to;
			while (b != 0) { int t = a % b; a = b; b = t; }
			in = from / a; out = to / a;
			double cut = Math.min(1, (double) to / from) * 0.92;
			int half = (int) Math.ceil(10 / cut);
			taps = 2 * half;
			table = new float[out][taps];
			for (int p = 0; p < out; p++) {
				double sum = 0;
				for (int i = 0; i < taps; i++) {
					double t = i - half + 1 - (double) p / out, w = 0.5 + 0.5 * Math.cos(Math.PI * Math.max(-1, Math.min(1, t / half)));
					double v = (Math.abs(t) < 1e-9 ? cut : Math.sin(Math.PI * cut * t) / (Math.PI * t)) * w;
					table[p][i] = (float) v;
					sum += v;
				}
				for (int i = 0; i < taps; i++) table[p][i] /= (float) sum;
			}
			x = new float[taps + 8192];
			filled = taps - 1;
		}
		/** n samples more (8192 at most); how many came out */
		int run(float[] from, int n, float[] to) {
			System.arraycopy(from, 0, x, filled, n);
			filled += n;
			int at = 0, made = 0;
			while (at + taps <= filled) {
				float[] h = table[phase];
				float v = 0;
				for (int i = 0; i < taps; i++) v += x[at + i] * h[i];
				to[made++] = v;
				phase += in;
				at += phase / out;
				phase %= out;
			}
			at = Math.min(at, filled);
			filled -= at;
			System.arraycopy(x, at, x, 0, filled);
			return made;
		}
	}

	// ---------------------------------------------------------------- Java Sound

	private static final class JavaSound implements Devices {
		@Override public Input microphone() throws Exception {
			Exception last = new LineUnavailableException("There is no microphone");
			for (AudioFormat f : new AudioFormat[] {new AudioFormat(48000, 16, 1, true, false), new AudioFormat(48000, 16, 2, true, false), new AudioFormat(44100, 16, 1, true, false), new AudioFormat(16000, 16, 1, true, false)}) {
				try {
					TargetDataLine line = AudioSystem.getTargetDataLine(f);
					int rate = (int) f.getSampleRate(), channels = f.getChannels();
					line.open(f, rate / 5 * 2 * channels);
					line.start();
					return new Input() {
						private byte[] b = new byte[0];
						@Override public int rate() { return rate; }
						@Override public boolean read(float[] to, int n) {
							int size = n * 2 * channels;
							if (b.length < size) b = new byte[size];
							for (int got = 0; got < size; ) { int k = line.read(b, got, size - got); if (k <= 0) return false; got += k; }
							for (int i = 0; i < n; i++) to[i] = (short) (b[i * 2 * channels] & 0xff | b[i * 2 * channels + 1] << 8) / 32768f;
							return true;
						}
						@Override public void close() { line.stop(); line.close(); }
					};
				} catch (LineUnavailableException | IllegalArgumentException | SecurityException e) { last = e; }
			}
			throw last;
		}
		@Override public Output speaker() throws Exception {
			AudioFormat f = new AudioFormat(48000, 16, 2, true, false);
			SourceDataLine line = AudioSystem.getSourceDataLine(f);
			line.open(f, 48000 * 4 * 80 / 1000); // (80 ms)
			line.start();
			return new Output() {
				private byte[] b = new byte[0];
				@Override public int rate() { return 48000; }
				@Override public void write(float[] from, int n) {
					if (b.length < n * 4) b = new byte[n * 4];
					for (int i = 0; i < n; i++) {
						int v = Math.max(-32768, Math.min(32767, Math.round(from[i] * 32767)));
						b[4 * i] = b[4 * i + 2] = (byte) v; b[4 * i + 1] = b[4 * i + 3] = (byte) (v >> 8);
					}
					line.write(b, 0, n * 4);
				}
				@Override public void close() { line.drain(); line.stop(); line.close(); }
			};
		}
	}
}
