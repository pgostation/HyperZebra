import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;

/**
 * QuickTime music in the browser player (MidiSynth68k, MovieSoundMixer68k): a Sequence like QTMusicConverter's is played at
 * its notes' times through the tempo events (a tempo of 60 here, so a quarter note is a second), at its pitch (A4 = 440 Hz),
 * panned as its controllers say, the drums on channel 10; a seek starts there with no earlier note sounding; the movie's
 * voice in the mixer's driven mode streams the same music at the mixer's rate.
 */
public class MidiSynth68kTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static final int RATE = MidiSynth68k.RATE;

	static Sequence sequence() throws Exception {
		Sequence s = new Sequence(Sequence.PPQ, 480);
		Track t = s.createTrack();
		byte[] tempo = {0x0f, 0x42, 0x40}; // 1,000,000 microseconds a quarter note
		t.add(new MidiEvent(new MetaMessage(0x51, tempo, 3), 0));
		t.add(new MidiEvent(new ShortMessage(ShortMessage.PROGRAM_CHANGE, 0, 0, 0), 0));
		t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 0, 69, 100), 0)); // A4, 0 - 0.25 s
		t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 0, 69, 0), 120));
		t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 9, 38, 110), 480)); // a snare at 1 s
		t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 9, 38, 0), 500));
		t.add(new MidiEvent(new ShortMessage(ShortMessage.CONTROL_CHANGE, 1, 10, 0), 600)); // channel 2 hard left
		t.add(new MidiEvent(new ShortMessage(ShortMessage.PROGRAM_CHANGE, 1, 19, 0), 600)); // an organ: it holds
		t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 1, 57, 100), 720)); // A3 at 1.5 s
		t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 1, 57, 0), 840));
		t.add(new MidiEvent(new ShortMessage(ShortMessage.CONTROL_CHANGE, 2, 7, 100), 960)); // the end: 2 s
		return s;
	}

	static double rms(short[] a, double from, double to) {
		int f = (int) (from * RATE), e = Math.min(a.length, (int) (to * RATE));
		double sum = 0;
		for (int i = f; i < e; i++) sum += (double) a[i] * a[i];
		return e > f ? Math.sqrt(sum / (e - f)) : 0;
	}
	/** The strongest period between 1/1000 and 1/100 s (autocorrelation), as a frequency */
	static double pitch(short[] a, double from, double to) {
		int f = (int) (from * RATE), e = (int) (to * RATE), best = 0;
		double bestScore = 0;
		for (int lag = RATE / 1000; lag <= RATE / 100; lag++) {
			double c = 0;
			for (int i = f; i + lag < e; i++) c += (double) a[i] * a[i + lag];
			if (c > bestScore * 1.01) { bestScore = c; best = lag; }
		}
		return best == 0 ? 0 : (double) RATE / best;
	}

	static short[][] render(MidiSynth68k synth, int frames) {
		short[] left = new short[frames], right = new short[frames];
		short[] l = new short[1024], r = new short[1024];
		for (int at = 0; at < frames; ) {
			int n = synth.fill(l, r);
			if (n == 0) break;
			n = Math.min(n, frames - at);
			System.arraycopy(l, 0, left, at, n); System.arraycopy(r, 0, right, at, n);
			at += n;
		}
		return new short[][] {left, right};
	}

	public static void main(String[] args) throws Exception {
		Sequence seq = sequence();
		MidiSynth68k synth = new MidiSynth68k(seq);
		check(Math.abs(synth.frames() - 2 * RATE) <= 1, "2 s at a tempo of 60: " + synth.frames());

		short[][] out = render(synth, 3 * RATE);
		short[] left = out[0], right = out[1];
		double note = rms(left, 0.02, 0.2), quiet = rms(left, 0.75, 0.95), drum = rms(left, 1.0, 1.1), before = rms(left, 0.95, 0.999);
		check(note > 500, "the first note sounds: " + note);
		check(quiet < note / 50, "and has died away well before the drum: " + quiet + " / " + note);
		check(drum > 300 && before < drum / 20, "the snare starts at 1 s: " + before + " then " + drum);
		double hz = pitch(left, 0.03, 0.2);
		check(Math.abs(hz - 440) < 6, "A4 at 440 Hz: " + hz);
		double organL = rms(left, 1.55, 1.7), organR = rms(right, 1.55, 1.7);
		check(organL > 300 && organL > organR * 1.8, "channel 2 panned left: " + organL + " / " + organR);
		check(Math.abs(pitch(left, 1.55, 1.7) - 220) < 4, "A3 at 220 Hz: " + pitch(left, 1.55, 1.7));
		short[] l = new short[1024], r = new short[1024];
		int last = -1;
		for (int i = 0; i < 1000 && last != 0; i++) last = synth.fill(l, r);
		check(last == 0, "the music ends once its last notes die away");

		// a seek: the channels as the events left them (the pan, the organ), no earlier note sounding
		synth.seek((long) (0.1 * RATE));
		short[][] after = render(synth, RATE);
		check(rms(after[0], 0, 0.5) < 5, "no note from before the position sounds: " + rms(after[0], 0, 0.5));
		check(rms(after[0], 0.9, 1.0) > 300, "the snare comes 0.9 s on: " + rms(after[0], 0.9, 1.0));
		synth.seek((long) (1.5 * RATE));
		after = render(synth, RATE / 4);
		check(rms(after[0], 0.05, 0.2) > rms(after[1], 0.05, 0.2) * 1.8, "the pan is the one set before the position");

		// the movie's voice in the driven mixer (the browser player): the music at the mixer's rate, from the position
		SoundMixer68k.driven = true;
		MovieData movie = new MovieData();
		movie.musicSequence = seq;
		MovieSound68k sound = MovieSoundMixer68k.of(movie);
		check(sound != null && Math.abs(sound.lengthMicros() - 2_000_000) < 100, "a music movie has a sound, 2 s long: " + (sound == null ? "none" : sound.lengthMicros()));
		check(MovieSoundMixer68k.of(new MovieData()) == null, "a movie with no sound or music has none");
		sound.position(900_000);
		sound.start();
		short[] mix = new short[RATE / 2 * 2];
		check(SoundMixer68k.get().render(mix, RATE / 2), "the mixer plays the movie");
		short[] mixLeft = new short[RATE / 2];
		for (int i = 0; i < mixLeft.length; i++) mixLeft[i] = mix[i * 2];
		double early = rms(mixLeft, 0, 0.09), snare = rms(mixLeft, 0.11, 0.2);
		check(early < snare / 20 && snare > 200, "the snare 0.1 s after the position: " + early + " then " + snare);
		sound.level(0);
		SoundMixer68k.get().render(mix, RATE / 10);
		double muted = 0;
		for (int i = 0; i < RATE / 10 * 2; i++) muted = Math.max(muted, Math.abs(mix[i]));
		check(muted == 0, "level 0 is silent: " + muted);
		sound.stop();
		check(!SoundMixer68k.get().render(mix, 1024), "stopped: nothing playing");
		System.out.println("MidiSynth68kTest OK");
		System.exit(0);
	}
}
