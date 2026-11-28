import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Box2D extension's sound effects (Box2Dxt Kit's Sound module): named sounds loaded from WAV files or synthesized
 * (b2kToneMake: square or sine notes with a linear decay), played one at a time (a new one cuts the one playing) through the
 * timelines' sound output (UiHost.openTimelineWave: the desktop's, the page's). Sounds outlive b2kTeardown; a failure is
 * silence, never an error (b2kSoundStatus() says why).
 */
final class Box2DSound {
	static final Set<String> COMMANDS = Set.of("b2ksoundload", "b2ktonemake", "b2ksound", "b2ksoundloop", "b2ksoundstop", "b2ksoundmute",
		"b2ksoundvolume", "b2ksoundswipe");
	static final Set<String> FUNCTIONS = Set.of("b2ksoundmuted", "b2ksoundisloaded", "b2ksoundstatus", "b2ksoundclip", "b2ktonebytes",
		"b2kwavwrap", "b2kle16", "b2kle32");
	private static final int RATE = 22050;

	private final Physics2D p;
	Box2DSound(Physics2D p) { this.p = p; }

	private final Map<String,byte[]> sounds = new HashMap<>(); // name → 16-bit mono WAV
	private TimelineAudio playing;
	private boolean looping, muted;
	private int volume = 100;
	private String status = "";

	String word(String w, Physics2D.Args a) {
		switch (w) {
			case "b2ksoundload" -> {
				String name = key(a.text(0));
				try {
					byte[] bytes = Box2DSprites.readFile(p.stack, a.text(1));
					byte[] wav = bytes == null ? null : as16Bit(bytes);
					if (wav == null) status = "cannot read " + a.text(1) + " (a WAV file of 8 or 16-bit PCM)";
					else sounds.put(name, wav);
				} catch (java.io.IOException | RuntimeException e) { status = String.valueOf(e.getMessage()); }
			}
			case "b2ktonemake" -> {
				ByteArrayOutputStream pcm = new ByteArrayOutputStream();
				double ms = a.number(2, 100);
				for (String f : a.text(1).split(",")) {
					try { put(pcm, tone(Double.parseDouble(f.trim()), ms, a.number(3, 60), a.text(4), true)); } catch (NumberFormatException e) { /* left out */ }
				}
				sounds.put(key(a.text(0)), wav(pcm.toByteArray(), 16));
			}
			case "b2ksound" -> play(key(a.text(0)), false);
			case "b2ksoundloop" -> play(key(a.text(0)), true);
			case "b2ksoundstop" -> stop();
			case "b2ksoundmute" -> { muted = a.bool(0); if (muted) stop(); }
			case "b2ksoundvolume" -> volume = (int) Physics2D.clamp(a.number(0, 100), 0, 100);
			case "b2ksoundswipe" -> { stop(); sounds.clear(); status = ""; }
			case "b2ksoundmuted" -> { return Physics2D.bool(muted); }
			case "b2ksoundisloaded" -> { return Physics2D.bool(sounds.containsKey(key(a.text(0)))); }
			case "b2ksoundstatus" -> { return status; }
			case "b2ksoundclip" -> { return sounds.containsKey(key(a.text(0))) ? "b2ksnd_" + key(a.text(0)) : ""; }
			case "b2ktonebytes" -> { return chars(tone(a.number(0, 440), a.number(1, 100), a.number(2, 60), a.text(3), false)); }
			case "b2kwavwrap" -> { return chars(wav(bytes(a.text(0)), 8)); }
			case "b2kle16" -> { long v = (long) a.number(0, 0); return chars(new byte[]{(byte) v, (byte) (v >> 8)}); }
			case "b2kle32" -> { long v = (long) a.number(0, 0); return chars(new byte[]{(byte) v, (byte) (v >> 8), (byte) (v >> 16), (byte) (v >> 24)}); }
			default -> { return null; }
		}
		return "";
	}
	private static String key(String name) { return name.trim().toLowerCase(Locale.ROOT); }

	private void play(String name, boolean loop) {
		stop();
		byte[] wav = sounds.get(name);
		if (muted || wav == null) return;
		try {
			byte[] scaled = volume >= 100 ? wav : scale(wav, volume / 100.0);
			playing = UiHost.get().openTimelineWave(p.stack, TimelineAudio.parse(scaled));
			looping = loop;
			playing.loop(loop);
			playing.play(0);
		} catch (java.io.IOException | RuntimeException e) { status = String.valueOf(e.getMessage()); playing = null; }
	}
	void stop() {
		if (playing != null) { try { playing.close(); } catch (RuntimeException ignored) {} }
		playing = null; looping = false;
	}
	/** Once a frame: a looping sound whose output cannot loop by itself starts again */
	void tick() {
		if (playing != null && looping && "ended".equals(playing.state())) playing.play(0);
	}

	/** One note as samples at 22050 Hz with a linear decay: 16-bit little-endian, or 8-bit unsigned (b2kToneBytes) */
	static byte[] tone(double freq, double ms, double volPct, String shape, boolean sixteen) {
		int n = (int) Math.max(0, Math.round(ms * RATE / 1000));
		double amp = Physics2D.clamp(volPct, 0, 100) / 100;
		boolean sine = shape != null && shape.trim().equalsIgnoreCase("sine");
		byte[] out = new byte[sixteen ? 2 * n : n];
		for (int i = 0; i < n; i++) {
			double v = 0;
			if (freq > 0) {
				double phase = (i * freq / RATE) % 1.0;
				v = sine ? Math.sin(2 * Math.PI * phase) : phase < 0.5 ? 1 : -1;
				v *= amp * (1 - (double) i / n);
			}
			if (sixteen) { int s = (int) Math.round(v * 32767 * 0.8); out[2 * i] = (byte) s; out[2 * i + 1] = (byte) (s >> 8); }
			else out[i] = (byte) (128 + (int) Math.round(v * 127));
		}
		return out;
	}
	/** Samples (mono, 22050 Hz) in a RIFF/WAV file */
	static byte[] wav(byte[] samples, int bits) {
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		int block = bits / 8;
		put(o, "RIFF".getBytes()); le(o, 36 + samples.length, 4); put(o, "WAVEfmt ".getBytes()); le(o, 16, 4);
		le(o, 1, 2); le(o, 1, 2); le(o, RATE, 4); le(o, RATE * block, 4); le(o, block, 2); le(o, bits, 2);
		put(o, "data".getBytes()); le(o, samples.length, 4); put(o, samples);
		if ((samples.length & 1) != 0) o.write(0);
		return o.toByteArray();
	}
	private static void put(ByteArrayOutputStream o, byte[] b) { o.write(b, 0, b.length); }
	private static void le(ByteArrayOutputStream o, long v, int n) { for (int i = 0; i < n; i++) o.write((int) (v >> (8 * i)) & 255); }
	/** A WAV file as 16-bit PCM (an 8-bit one widened): what the sound output plays; null when it is not PCM WAV */
	static byte[] as16Bit(byte[] b) {
		if (b.length < 44 || b[0] != 'R' || b[1] != 'I' || b[2] != 'F' || b[3] != 'F') return null;
		try { TimelineAudio.parse(b); return b; } catch (java.io.IOException e) { /* not 16-bit: 8-bit? */ }
		int p = 12, channels = 0, rate = 0, bits = 0, data = -1, size = 0;
		while (p + 8 <= b.length) {
			int len = (b[p + 4] & 255) | (b[p + 5] & 255) << 8 | (b[p + 6] & 255) << 16 | (b[p + 7] & 255) << 24;
			String id = new String(b, p, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
			if (id.equals("fmt ") && p + 24 <= b.length) {
				channels = (b[p + 10] & 255) | (b[p + 11] & 255) << 8;
				rate = (b[p + 12] & 255) | (b[p + 13] & 255) << 8 | (b[p + 14] & 255) << 16;
				bits = (b[p + 22] & 255) | (b[p + 23] & 255) << 8;
			}
			if (id.equals("data")) { data = p + 8; size = Math.min(len, b.length - data); break; }
			if (len < 0) return null;
			p += 8 + len + (len & 1);
		}
		if (bits != 8 || data < 0 || channels < 1 || channels > 2 || rate < 8000 || rate > 48000) return null;
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		int frames = size / channels;
		put(o, "RIFF".getBytes()); le(o, 36 + frames * channels * 2, 4); put(o, "WAVEfmt ".getBytes()); le(o, 16, 4);
		le(o, 1, 2); le(o, channels, 2); le(o, rate, 4); le(o, rate * channels * 2, 4); le(o, channels * 2, 2); le(o, 16, 2);
		put(o, "data".getBytes()); le(o, frames * channels * 2, 4);
		for (int i = 0; i < frames * channels; i++) { int s = ((b[data + i] & 255) - 128) << 8; o.write(s & 255); o.write((s >> 8) & 255); }
		return o.toByteArray();
	}
	private static byte[] scale(byte[] wav, double f) {
		byte[] out = wav.clone();
		try {
			TimelineAudio.Wave w = TimelineAudio.parse(out);
			int end = w.offset() + w.frames() * w.stride();
			for (int i = w.offset(); i + 1 < end; i += 2) {
				int s = (short) ((out[i] & 255) | out[i + 1] << 8);
				s = (int) Math.round(s * f);
				out[i] = (byte) s; out[i + 1] = (byte) (s >> 8);
			}
		} catch (java.io.IOException e) { return wav; }
		return out;
	}
	/** Bytes as HyperTalk text (one character each, 0-255) and back */
	static String chars(byte[] b) { return new String(b, java.nio.charset.StandardCharsets.ISO_8859_1); }
	static byte[] bytes(String s) { return s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1); }
}
