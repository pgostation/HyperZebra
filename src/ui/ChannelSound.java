import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The desktop's sounds of the sound channels with a name and of 3D nodes (SoundChannels): voices of the mixer, each on its
 * channel's bus. The queues of the numbered channels are {@link TSound}'s, on the buses of their numbers.
 */
final class ChannelSound implements SoundChannels.Output {
	static final ChannelSound OUT = new ChannelSound();
	private ChannelSound() {}

	/** The channels by OSoundChannel.key */
	private static final ConcurrentHashMap<Integer, SoundMixer68k.Bus> BUSES = new ConcurrentHashMap<>();
	static SoundMixer68k.Bus bus(int key) { return BUSES.computeIfAbsent(key, k -> new SoundMixer68k.Bus()); }

	/** finds and decodes the sounds (its queue is not used) */
	private final TSound files = new TSound();

	@Override public SoundChannels.Sound find(OStack stack, String name) { return files.find(stack, name); }
	@Override public String error() { return files.lastError; }

	@Override public Object start(SoundChannels.Cue q) {
		SoundMixer68k.Voice base = (SoundMixer68k.Voice) q.sound().samples(), v;
		SoundChannels.Note first = q.notes().get(0);
		float gain = 1;
		if (q.notes().size() == 1 && !first.rest() && !first.cut() && first.pitch() == 1) {
			v = new SoundMixer68k.Voice(base.left, base.right, base.sourceRate, 1);
			gain = (float) first.gain();
		}
		else v = new SoundMixer68k.Voice(new short[NotesSource.FRAMES], new short[NotesSource.FRAMES], SoundMixer68k.RATE, 1, new NotesSource(base, q.notes()));
		v.loop = q.looping();
		v.gainLeft = (float) q.left() * gain;
		v.gainRight = (float) q.right() * gain;
		v.fadeIn = (int) Math.min(Integer.MAX_VALUE, q.fade() * SoundMixer68k.RATE);
		v.replayOwner = q.stack();
		v.bus = bus(q.channel().key);
		SoundMixer68k.get().start(v);
		return v;
	}
	@Override public void gains(Object voice, float left, float right) { SoundMixer68k.Voice v = (SoundMixer68k.Voice) voice; v.gainLeft = left; v.gainRight = right; }
	@Override public void stop(Object voice, double seconds) { TSound.out((SoundMixer68k.Voice) voice, seconds); }
	@Override public void release(Object voice) { SoundMixer68k.get().release((SoundMixer68k.Voice) voice); }
	@Override public boolean playing(Object voice) { return ((SoundMixer68k.Voice) voice).playing(); }
	@Override public void changed(OSoundChannel c) { SoundMixer68k.Bus b = bus(c.key); b.effects(c.muffle, c.reverb, c.reverbSize); b.level(c.level()); }
	@Override public void closed(OSoundChannel c) { bus(c.key).release(); }
	@Override public double loudest(OSoundChannel c) { return bus(c.key).loudest() / 32768.0; }
	@Override public List<String> queued(int number) { return SoundsUI.sound(number).playing(); }
	@Override public long nanoTime() { return Platform.get().nanoTime(); }

	/** The notes of one play, one after another, worked out as the mixer asks for them */
	private static final class NotesSource implements SoundMixer68k.Source {
		static final int FRAMES = 1024;
		private final SoundMixer68k.Voice base;
		private final List<SoundChannels.Note> notes;
		private int note;
		/** Output frames of the note now: done, in all, those of its fade at the end; where it reads the sound */
		private int done, frames, fade;
		private double position;
		NotesSource(SoundMixer68k.Voice base, List<SoundChannels.Note> notes) { this.base = base; this.notes = notes; begin(); }
		private void begin() {
			done = 0; position = 0;
			if (note >= notes.size()) return;
			SoundChannels.Note n = notes.get(note);
			frames = (int) (Math.round((n.at() + n.seconds()) * SoundMixer68k.RATE) - Math.round(n.at() * SoundMixer68k.RATE));
			fade = n.cut() ? Math.max(1, Math.min(frames, (int) (TSound.FADE_SECONDS * SoundMixer68k.RATE))) : 0;
		}
		@Override public int fill(short[] left, short[] right) {
			int k = 0;
			while (k < left.length && note < notes.size()) {
				if (done >= frames) { note++; begin(); continue; }
				SoundChannels.Note n = notes.get(note);
				double step = base.sourceRate * n.pitch() / SoundMixer68k.RATE;
				int length = base.frameLength();
				for (; k < left.length && done < frames; k++, done++, position += step) {
					if (n.loopEnd() > 0 && position >= n.loopEnd()) position = n.loopStart() + (position - n.loopStart()) % (n.loopEnd() - n.loopStart());
					if (n.rest() || position >= length) { left[k] = right[k] = 0; continue; }
					int p = (int) position, p1 = p + 1 < length ? p + 1 : p;
					if (n.loopEnd() > 0 && p1 >= n.loopEnd()) p1 = n.loopStart();
					double f = position - p, g = n.gain();
					if (fade > 0 && frames - done <= fade) g *= (double) (frames - done - 1) / fade;
					left[k] = (short) ((base.left[p] + (base.left[p1] - base.left[p]) * f) * g);
					right[k] = (short) ((base.right[p] + (base.right[p1] - base.right[p]) * f) * g);
				}
			}
			return k;
		}
	}
}
