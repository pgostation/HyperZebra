import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The sound channels (SOUND-MIXER-SPEC-ja.md): which sound starts, which one stops and how loud each channel is, the same
 * rules on the desktop, in the browser and in an exported movie. What plays the sounds is the host's {@link Output}.
 * <p>
 * A channel with a name ({@code play "Coin" on soundChannel "Effects"}, {@code set the soundChannel to "Effects"}) plays its
 * sounds at once, over each other, and has one looping sound that another replaces. HyperCard's numbered ones keep their
 * queues, which are the hosts' own (TSound, PlayerSound); here they only have their level and the sounds placed in 3D.
 */
final class SoundChannels {
	private SoundChannels() {}

	/** Sounds at once on a channel: one more ends the oldest that does not loop */
	static final int MAX_SOUNDS = 16;
	/** The same sound again within this time is not played: twenty coins in one frame are not twenty times as loud */
	private static final long SAME_NANOS = 30_000_000L;
	/** A sound cut short fades over this, a changed level glides over this: neither clicks */
	static final double CUT_SECONDS = 0.005, GLIDE_SECONDS = 0.020;
	/** No fade was asked for */
	static final double NO_FADE = -1;

	// ================================================================== what plays them

	/** A sound as a host has it decoded: what the host plays it by, its length and the note it was recorded at */
	record Sound(Object samples, int frames, double rate, int baseNote, int loopStart, int loopEnd) {
		double seconds() { return rate > 0 ? frames / rate : 0; }
	}
	/** A part of a play: the sound (or a rest) from so many seconds after the start, at this pitch, for so long. cut: it ends
	 *  inside the sound; a loop (0, 0: none) holds a note longer than the sound */
	record Note(double at, boolean rest, double pitch, double seconds, boolean cut, int loopStart, int loopEnd, double gain) {}
	/** One sound to start: text its notes as written ("": the whole sound), seconds in all, fade how long it comes in over */
	record Cue(OStack stack, OSoundChannel channel, String name, String text, Sound sound, List<Note> notes, double seconds, boolean looping,
			boolean in3D, double left, double right, double fade) {}

	/** What plays the sounds of the channels: the desktop's mixer, the page or a movie's mix (PlayerSound), nothing at all */
	interface Output {
		/** The sound play finds by this name (or sound data), decoded; null when there is none */
		Sound find(OStack stack, String name);
		/** Starts it: the voice to tune and stop, or null when it cannot (error says why) */
		Object start(Cue q);
		/** A voice placed in 3D: how loud in each ear now */
		default void gains(Object voice, float left, float right) {}
		/** Where a 3D voice's node is in its scene, its soundVolume (0-100) and soundRange (m): a host that places sounds
		 *  itself (the Apple app's spatial audio, REALITYKIT-SPEC-ja.md §5) plays it from there */
		default void place(Object voice, float x, float y, float z, float volume, float range) {}
		/** The voice goes out over so many seconds (CUT_SECONDS or more) and is over */
		void stop(Object voice, double seconds);
		/** The stack closed: it may go on for a moment before it fades */
		default void release(Object voice) { stop(voice, CUT_SECONDS); }
		/** Whether it still sounds (a looping one until it was stopped and has gone) */
		boolean playing(Object voice);
		/** A channel's level (OSoundChannel.level), muffle, reverb or reverbSize changed: the sounds on it glide there */
		default void changed(OSoundChannel c) {}
		/** The stack closed: what still rings on the channel (its reverb) may go on for a moment before it fades */
		default void closed(OSoundChannel c) {}
		/** The sounds of a numbered channel's queue and its looping one, the oldest first */
		default List<String> queued(int number) { return List.of(); }
		/** The channel's highest sample since it was asked last (1: as high as a sound goes), as the Game Monitor shows it while
		 *  it is open; below 0: not known here */
		default double loudest(OSoundChannel c) { return -1; }
		/** Why the last one could not be played ("Couldn't load sound", "Sound is off") */
		default String error() { return "Couldn't load sound"; }
		/** What was started (sound null: there is none of that name) and stopped (hz run's list of what was heard) */
		default void started(Cue q) {}
		default void stopped(OSoundChannel c, boolean loopingOnly, double fade) {}
		long nanoTime();
	}

	/** No sound (hz run, a test): how long each would last is kept, so that a script waiting for its end goes on then */
	static class Silent implements Output {
		private static final class Voice { long end; }
		@Override public Sound find(OStack stack, String name) {
			double[] seconds = {0};
			return PlayerSound.whereIs(stack != null ? stack : HZ.stack(), name, seconds) == null ? null : new Sound(name, (int) Math.round(seconds[0] * 44100), 44100, 60, 0, 0);
		}
		@Override public Object start(Cue q) {
			Voice v = new Voice();
			v.end = q.looping ? Long.MAX_VALUE : nanoTime() + (long) (q.seconds * 1e9);
			return v;
		}
		@Override public void stop(Object voice, double seconds) { Voice v = (Voice) voice; v.end = Math.min(v.end, nanoTime() + (long) (seconds * 1e9)); }
		@Override public boolean playing(Object voice) { return nanoTime() < ((Voice) voice).end; }
		@Override public long nanoTime() { return Platform.get().nanoTime(); }
	}

	private static Output out() { return UiHost.get().soundOutput(); }

	// ================================================================== the channels

	private static final Map<String, OSoundChannel> NAMED = new LinkedHashMap<>();
	private static final Map<Integer, OSoundChannel> NUMBERED = new java.util.TreeMap<>();

	private static boolean number(String s) { return s.matches("[-+]?[0-9]+(\\.[0-9]*)?"); }

	/** The channel a script names: a whole number is HyperCard's, anything else a name */
	static OSoundChannel of(String ref) throws xTalkException {
		String r = ref == null ? "" : ref.trim();
		if (r.isEmpty()) throw new xTalkException("soundChannel needs a name or a number");
		if (!number(r)) return named(r);
		int n = (int) Double.parseDouble(r);
		if (n < 1) throw new xTalkException("soundChannel needs a name or a number");
		return numbered(n);
	}
	private static synchronized OSoundChannel named(String name) {
		return NAMED.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> new OSoundChannel(name, 0, -1 - NAMED.size()));
	}
	static synchronized OSoundChannel numbered(int n) {
		return NUMBERED.computeIfAbsent(n, k -> new OSoundChannel(Integer.toString(n), n, n));
	}

	/** The channel play uses now (the soundChannel); a name only in a stack that has them, the first one elsewhere */
	static OSoundChannel current() {
		String v = TUtil.compatibilityProperty("soundChannel").trim();
		if (number(v)) return numbered(Math.max(1, (int) Double.parseDouble(v)));
		return TTalk.spritesOn() && !v.isEmpty() ? named(v) : numbered(1);
	}
	/** set the soundChannel to a name: what the property holds from now on, or null when the value is no name (a number) */
	static String choose(String value) {
		String v = value == null ? "" : value.trim();
		if (v.isEmpty() || number(v) || !TTalk.spritesOn()) return null;
		return use(named(v)).name;
	}
	private static synchronized OSoundChannel use(OSoundChannel c) { c.used = true; return c; }

	/** the soundChannels: the names used so far, a line each */
	static synchronized String list() {
		StringBuilder b = new StringBuilder();
		for (OSoundChannel c : NAMED.values()) if (c.used) { if (b.length() > 0) b.append('\n'); b.append(c.name); }
		return b.toString();
	}

	/** Its volume, muted, muffle, reverb or reverbSize was set */
	static synchronized void changed(OSoundChannel c) {
		c.used = true;
		c.stale = false;
		out().changed(c);
	}
	/** A sound is about to start on it */
	private static void ready(OSoundChannel c) {
		c.used = true;
		if (c.stale) { c.stale = false; out().changed(c); }
	}

	// ================================================================== what sounds

	/** A sound that was started here and may still sound */
	static final class Playing {
		final OSoundChannel channel;
		final String name;
		final boolean looping, in3D;
		private final Object voice, what;
		private final long since;
		/** it goes out (with fade) */
		private boolean stopped;
		Playing(OSoundChannel channel, String name, boolean looping, boolean in3D, Object voice, Object what, long since) {
			this.channel = channel; this.name = name; this.looping = looping; this.in3D = in3D; this.voice = voice; this.what = what; this.since = since;
		}
	}
	/** The oldest first */
	private static final List<Playing> PLAYING = new ArrayList<>();
	private static void drop() {
		if (PLAYING.isEmpty()) return;
		Output o = out();
		PLAYING.removeIf(p -> !o.playing(p.voice));
	}
	private static void end(Playing p, double fade) {
		out().stop(p.voice, Math.max(CUT_SECONDS, fade));
		p.stopped = true;
		if (fade <= CUT_SECONDS) PLAYING.remove(p); // (over for the scripts at once)
	}

	/** The names of the sounds heard on a channel now, the oldest first (playingSounds) */
	static synchronized List<String> sounds(OSoundChannel c) {
		drop();
		List<String> names = new ArrayList<>();
		if (!c.named()) names.addAll(out().queued(c.number));
		for (Playing p : PLAYING) if (p.channel == c) names.add(p.name);
		return names;
	}
	/** the sound on a channel with a name: the newest that does not loop, else done */
	static synchronized String sound(OSoundChannel c) {
		drop();
		for (int i = PLAYING.size() - 1; i >= 0; i--) { Playing p = PLAYING.get(i); if (p.channel == c && !p.looping && !p.stopped) return p.name; }
		return "done";
	}
	/** How many sounds of channels with a name there are now (the checks) */
	static synchronized int count() { drop(); return PLAYING.size(); }


	/** A channel as the Game Monitor lists it: the names of what is heard on it, and Output.loudest */
	record Shown(OSoundChannel channel, List<String> playing, double loudest) {}
	/** The channels used so far, those with a name first */
	static synchronized List<Shown> shown() {
		List<Shown> out = new ArrayList<>();
		for (Map<?, OSoundChannel> all : List.<Map<?, OSoundChannel>>of(NAMED, NUMBERED))
			for (OSoundChannel c : all.values()) if (c.used) out.add(new Shown(c, sounds(c), out().loudest(c)));
		return out;
	}
	/** How many sounds are heard on all of them */
	static synchronized int sounding() {
		int n = count();
		for (OSoundChannel c : NUMBERED.values()) if (c.used) n += out().queued(c.number).size();
		return n;
	}

	// ================================================================== play

	/** A note of a play as TTalk reads it ([1] the letter, [2] # or b, [3] the octave, [4] the duration, [5] dots and triplet),
	 *  the tempo and the volume (0-100) it has */
	record Written(String[] note, int tempo, int volume) {
		String text() { return note[1] + note[2] + note[3] + note[4] + note[5]; }
		boolean plain() { return note[1].isEmpty() && PlayerSound.noteSeconds(note, tempo) == 0; }
	}

	/** A note of this sound: the Sound Manager's, c4 the MIDI note 60 against the sound's base note (as TSound) */
	static Note note(Sound s, Written w, double at) {
		double gain = Math.max(0, w.volume / 100.0) * HzSound.playLoudness / 100.0;
		if (w.plain()) return new Note(at, false, 1, s.seconds(), false, 0, 0, gain);
		String[] n = w.note;
		double length = PlayerSound.noteSeconds(n, w.tempo);
		boolean rest = n[1].equalsIgnoreCase("r");
		int code = switch (n[1].toLowerCase(Locale.ROOT)) { case "d" -> 2; case "e" -> 4; case "f" -> 5; case "g" -> 7; case "a" -> 9; case "b" -> 11; default -> 0; };
		if (n[2].equals("#")) code += 1;
		if (n[2].equals("b")) code -= 1;
		code += n[3].isEmpty() ? 48 : 12 * Integer.parseInt(n[3]);
		double pitch = Math.pow(2.0, (code + 12 - s.baseNote) / 12.0);
		int frames = length != 0.0 || rest ? (int) Math.round(length * s.rate * pitch) : s.frames;
		boolean loop = !rest && s.loopStart >= 0 && s.loopEnd > s.loopStart + 1 && s.loopEnd <= s.frames;
		return new Note(at, rest, pitch, frames / s.rate / pitch, loop || frames < s.frames, loop ? s.loopStart : 0, loop ? s.loopEnd : 0, gain);
	}

	/**
	 * One play on a channel: its notes one after another. On a numbered one they go to its queue; with a name the play sounds
	 * at once, beside the others there. Returns what the result says ("": it plays).
	 */
	static String play(OStack stack, OSoundChannel c, String name, List<Written> notes, double fade) throws xTalkException {
		if (!c.named()) {
			UiHost h = UiHost.get();
			synchronized (SoundChannels.class) { ready(c); }
			boolean failed = false;
			for (Written w : notes) { if (!h.playNotes(stack, name, w.note, w.tempo, w.volume, c.number, fade)) failed = true; fade = NO_FADE; }
			return failed ? h.soundLastError() : "";
		}
		synchronized (SoundChannels.class) {
			Output o = out();
			StringBuilder text = new StringBuilder();
			for (Written w : notes) { if (text.length() > 0) text.append(' '); text.append(w.text()); }
			Sound s = o.find(stack, name);
			String shown = HzSound.isData(name) ? HzSound.DATA_NAME : name;
			if (s == null) return missing(new Cue(stack, c, shown, text.toString(), null, List.of(), 0, false, false, 1, 1, fade));
			List<Note> parts = new ArrayList<>();
			double at = 0;
			for (Written w : notes) { Note n = note(s, w, at); parts.add(n); at += n.seconds; }
			// the same sound, as high and as loud, again in the same moment
			List<Object> what = new ArrayList<>();
			what.add(name.toLowerCase(Locale.ROOT)); what.addAll(parts);
			drop();
			long now = o.nanoTime();
			int count = 0;
			Playing oldest = null;
			for (Playing p : PLAYING) {
				if (p.channel != c || p.stopped) continue;
				if (!p.looping && !p.in3D && now - p.since < SAME_NANOS && what.equals(p.what)) return "";
				count++;
				if (oldest == null && !p.looping) oldest = p;
			}
			if (count >= MAX_SOUNDS && oldest != null) end(oldest, 0);
			ready(c);
			Cue q = new Cue(stack, c, shown, text.toString(), s, parts, at, false, false, 1, 1, Math.max(0, fade));
			Object v = o.start(q);
			if (v == null) return o.error();
			PLAYING.add(new Playing(c, shown, false, false, v, what, now));
			o.started(q);
			return "";
		}
	}
	private static String missing(Cue q) { out().started(q); return out().error(); }

	/**
	 * play <sound> looping: in place of the one looping on the channel, which goes out as the new one comes in. On a channel
	 * with a name the sound looping there already goes on (a line in each card's openCard does not start the tune again).
	 */
	static String loop(OStack stack, OSoundChannel c, String name, double fade) throws xTalkException {
		if (!c.named()) {
			synchronized (SoundChannels.class) { ready(c); }
			return UiHost.get().playLooping(stack, name, c.number, fade) ? "" : UiHost.get().soundLastError();
		}
		synchronized (SoundChannels.class) {
			Output o = out();
			drop();
			String what = name.toLowerCase(Locale.ROOT);
			Playing before = null;
			for (Playing p : PLAYING) if (p.channel == c && p.looping && !p.in3D && !p.stopped) before = p;
			if (before != null && what.equals(before.what)) return "";
			Sound s = o.find(stack, name);
			String shown = HzSound.isData(name) ? HzSound.DATA_NAME : name;
			Cue q = new Cue(stack, c, shown, "", s, s == null ? List.of() : List.of(new Note(0, false, 1, s.seconds(), false, 0, 0, HzSound.playLoudness / 100.0)), s == null ? 0 : s.seconds(),
				true, false, 1, 1, Math.max(0, fade));
			if (s == null) return missing(q); // (the one playing goes on)
			ready(c);
			Object v = o.start(q);
			if (v == null) return o.error();
			if (before != null) end(before, fade);
			PLAYING.add(new Playing(c, shown, true, false, v, what, o.nanoTime()));
			o.started(q);
			return "";
		}
	}

	/** A sound placed in 3D (Scene3DSound), which has its gains later; null when there is no such sound */
	static synchronized Playing play3D(OStack stack, OSoundChannel c, String name, boolean looping, double fade) {
		Output o = out();
		Sound s = o.find(stack, name);
		String shown = HzSound.isData(name) ? HzSound.DATA_NAME : name;
		Cue q = new Cue(stack, c, shown, "", s, s == null ? List.of() : List.of(new Note(0, false, 1, s.seconds(), false, 0, 0, 1)), s == null ? 0 : s.seconds(), looping, true, 0, 0, Math.max(0, fade));
		if (s == null) { missing(q); return null; }
		drop();
		if (c.named()) {
			int count = 0;
			Playing oldest = null;
			for (Playing p : PLAYING) if (p.channel == c && !p.stopped) { count++; if (oldest == null && !p.looping) oldest = p; }
			if (count >= MAX_SOUNDS && oldest != null) end(oldest, 0);
		}
		ready(c);
		Object v = o.start(q);
		if (v == null) return null;
		Playing p = new Playing(c, shown, looping, true, v, name.toLowerCase(Locale.ROOT), o.nanoTime());
		PLAYING.add(p);
		o.started(q);
		return p;
	}
	static void gains(Playing p, float left, float right) { out().gains(p.voice, left, right); }
	static void place(Playing p, float x, float y, float z, float volume, float range) { out().place(p.voice, x, y, z, volume, range); }
	/** Whether it sounds and was not told to stop */
	static synchronized boolean playing(Playing p) { return !p.stopped && out().playing(p.voice); }
	static synchronized void stop(Playing p, double fade) { if (!p.stopped) end(p, fade); }

	// ================================================================== play stop

	/** play stop on a channel: all its sounds (a numbered one's queue, its looping sound and those from its 3D nodes) */
	static void stop(OSoundChannel c, double fade) {
		synchronized (SoundChannels.class) {
			if (c.named()) out().stopped(c, false, fade);
			for (Playing p : new ArrayList<>(PLAYING)) if (p.channel == c && (!p.stopped || fade <= CUT_SECONDS)) end(p, fade);
		}
		if (!c.named()) {
			UiHost.get().playStop(c.number, fade);
			Scene3DSound.stopNumbered(fade); // (as it always has: those of the channels with a name go on)
		}
	}
	/** play stop looping */
	static void stopLooping(OSoundChannel c, double fade) {
		if (!c.named()) { UiHost.get().playStopLooping(c.number, fade); return; }
		synchronized (SoundChannels.class) {
			out().stopped(c, true, fade);
			for (Playing p : new ArrayList<>(PLAYING)) if (p.channel == c && p.looping && !p.in3D && (!p.stopped || fade <= CUT_SECONDS)) end(p, fade);
		}
	}

	/** The stack closed: its sounds end, the channels are as they were at first, the soundChannel is 1 again */
	static synchronized void close() {
		Output o = out();
		for (Playing p : PLAYING) o.release(p.voice);
		PLAYING.clear();
		for (Map<?, OSoundChannel> all : List.<Map<?, OSoundChannel>>of(NAMED, NUMBERED)) for (OSoundChannel c : all.values()) {
			if (c.reverb > 0) o.closed(c);
			if (!c.plain()) c.stale = true; // (told with the next sound: those going out keep theirs)
			c.forget();
		}
		TUtil.resetSoundChannel();
	}
}
