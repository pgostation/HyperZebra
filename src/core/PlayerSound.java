import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * play in the browser player, as TSound plays it on the desktop: the sound named (a 'snd ' of the stack or a stack in use,
 * decoded once by HzSound and sent to the host), each note at its pitch against the sound's base note and its length at
 * the tempo, one after the other without a gap; play stop; the sound (the playing sound's name, "done" when the queue is
 * empty). A queue for each numbered soundChannel; the sounds of the channels with a name and those placed in 3D are voices
 * beside them (SoundChannels). The host plays the samples (PlayerHost.soundData, playNote, voice, stopSound: WebAudio in the
 * page).
 */
final class PlayerSound implements SoundChannels.Output {
	private final PlayerHost host;
	/** The sounds the host has, by id, the one played longest ago first: only what notes need to know of them, not their samples
	 *  (the host's: twice the memory of a tune), with the key (a name, or sound data's text) they are found by. Long ones that
	 *  do not play go when there are too many (HzSound.makeRoom), and are decoded again when they are played again. */
	private record Given(String key, SoundChannels.Sound sound, int samples) {}
	private final Map<Integer, Given> sounds = new java.util.LinkedHashMap<>(16, 0.75f, true);
	private final Map<String, Integer> ids = new HashMap<>();
	/** sound data kept (made by scripts, each tone another): the last ones */
	private static final int DATA_KEPT = 64;
	private int nextId = 1;
	/** A numbered channel's notes queued: when each ends (host nanoTime) and its sound's name; the voice of the sound playing
	 *  over and over beside them (0: none) and its name */
	private static final class Queue {
		/** (its end, its sound's id: 0 a rest) */
		final List<long[]> ends = new ArrayList<>();
		final List<String> names = new ArrayList<>();
		long end;
		/** the note going out after play stop with fade (its end, its sound's id); null: none */
		long[] out;
		int looping;
		String loopingName = "";
	}
	private final Map<Integer, Queue> queues = new java.util.TreeMap<>();
	private Queue queue(int channel) { return queues.computeIfAbsent(channel, k -> new Queue()); }
	String lastError = "";

	/** Sounds waiting at most (TSound.MAX_QUEUED: a script playing in a loop until a click queued millions) */
	static final int MAX_QUEUED = 500;
	static final double FADE_SECONDS = SoundChannels.CUT_SECONDS;

	PlayerSound(PlayerHost host) { this.host = host; }

	/** One play on a numbered channel: a note of a sound (neiro as TTalk's play gives it: SoundChannels.Written), coming in over
	 *  fade seconds; false when the sound cannot be found (the result) */
	boolean play(OStack stack, String name, String[] neiro, int tempo, int volume, int channel, double fade) {
		lastError = "";
		SoundChannels.Sound s = find(stack, name);
		if (s == null) return false;
		if (HzSound.isData(name)) name = HzSound.DATA_NAME;
		Queue q = queue(channel);
		purge(q);
		if (q.ends.size() >= MAX_QUEUED) return true;
		SoundChannels.Note n = SoundChannels.note(s, new SoundChannels.Written(neiro, tempo, volume), 0);
		q.end = Math.max(q.end, host.nanoTime()) + (long) (n.seconds() * 1e9);
		q.ends.add(new long[]{q.end, n.rest() ? 0 : (Integer) s.samples()});
		q.names.add(name);
		host.playNote(channel, n.rest() ? 0 : (Integer) s.samples(), n.pitch(), n.seconds(), n.loopStart(), n.loopEnd(), n.gain(), Math.max(0, fade));
		return true;
	}

	/** dial's touch-tones: played once beside the queue of notes (the last ones' samples are given again: a number is dialled
	 *  now and then; the host lets go of them after) */
	void playTones(short[] samples, double rate, double gain) {
		int id = nextId++;
		host.soundData(id, samples, null, rate);
		host.playNote(id, 1, samples.length / rate, 0, 0, gain);
		host.soundDrop(id);
	}

	/** the voices beside the queues (numbers from 1), each with when it ends (host nanos; looping: never) and its sound */
	private final Map<Integer, Long> voiceEnds = new HashMap<>();
	private final Map<Integer, Integer> voiceSounds = new HashMap<>();
	private void begins(int voice, int sound, long end) { voiceEnds.put(voice, end); voiceSounds.put(voice, sound); }
	private void over(int voice) { voiceEnds.remove(voice); voiceSounds.remove(voice); }
	private int nextVoice = 1;

	// ---- SoundChannels.Output
	@Override public SoundChannels.Sound find(OStack stack, String name) {
		int id = idOf(stack, name);
		if (id <= 0) { lastError = "Couldn't load sound"; return null; }
		return sounds.get(id).sound;
	}
	@Override public Object start(SoundChannels.Cue q) {
		int v = nextVoice++, id = (Integer) q.sound().samples(), channel = q.channel().key;
		begins(v, id, q.looping() ? Long.MAX_VALUE : host.nanoTime() + (long) (q.seconds() * 1e9));
		if (q.in3D()) host.voice3D(v, channel, id, q.looping(), q.left(), q.right(), q.fade());
		else for (SoundChannels.Note n : q.notes()) if (!n.rest())
			host.voice(v, channel, id, n.at(), n.pitch(), n.cut() ? n.seconds() : 0, n.loopStart(), n.loopEnd(), q.looping(), n.gain(), q.fade());
		return v;
	}
	@Override public void gains(Object voice, float left, float right) { int v = (Integer) voice; if (voiceEnds.containsKey(v)) host.voice3DGains(v, left, right); }
	@Override public void place(Object voice, float x, float y, float z, float volume, float range) { host.voice3DPlace((Integer) voice, x, y, z, volume, range); }
	@Override public void stop(Object voice, double seconds) {
		int v = (Integer) voice;
		Long end = voiceEnds.get(v);
		if (end == null) return;
		if (seconds <= SoundChannels.CUT_SECONDS) over(v);
		else voiceEnds.put(v, Math.min(end, host.nanoTime() + (long) (seconds * 1e9)));
		host.voiceStop(v, seconds);
	}
	@Override public boolean playing(Object voice) {
		int v = (Integer) voice;
		Long end = voiceEnds.get(v);
		if (end == null) return false;
		if (host.nanoTime() >= end) { over(v); return false; }
		return true;
	}
	@Override public void changed(OSoundChannel c) {
		int rate = c.reverb > 0 ? host.roomRate() : 0, size = SoundFx.size(c.reverbSize);
		if (rate > 0 && !Integer.valueOf(size).equals(channelRooms.put(c.key, size))) {
			float[][] room = rooms.computeIfAbsent(size, k -> SoundFx.impulse(k, rate));
			host.channelRoom(c.key, room[0], room[1]);
		}
		host.channel(c.key, c.level(), c.muffle, c.reverb, c.reverbSize);
	}
	/** The reverbSize each channel of the host has, and the last rooms made (a size gone back to) */
	private final Map<Integer, Integer> channelRooms = new HashMap<>();
	private final Map<Integer, float[][]> rooms = new java.util.LinkedHashMap<>(8, 0.75f, true) {
		@Override protected boolean removeEldestEntry(Map.Entry<Integer, float[][]> e) { return size() > 4; }
	};
	@Override public List<String> queued(int number) {
		Queue q = queues.get(number);
		if (q == null) return List.of();
		purge(q);
		List<String> names = new ArrayList<>(q.names);
		if (q.looping > 0) names.add(q.loopingName);
		return names;
	}
	@Override public String error() { return lastError; }
	@Override public long nanoTime() { return host.nanoTime(); }

	/** play <sound> looping on a numbered channel: round after round beside its queue, in place of the one looping before (as
	 *  TSound.playLooping) */
	boolean playLooping(OStack stack, String name, int channel, double fade) {
		Queue q = queue(channel);
		if (fade < 0) stopLooping(channel, fade);
		lastError = "";
		SoundChannels.Sound s = find(stack, name);
		if (s == null) return false;
		if (fade >= 0) stopLooping(channel, fade);
		int v = nextVoice++;
		begins(v, (Integer) s.samples(), Long.MAX_VALUE);
		host.voice3D(v, channel, (Integer) s.samples(), true, 0, 0, Math.max(0, fade));
		gains(v, HzSound.playLoudness / 100f, HzSound.playLoudness / 100f);
		q.looping = v;
		q.loopingName = HzSound.isData(name) ? HzSound.DATA_NAME : name;
		return true;
	}
	/** play stop looping */
	void stopLooping(int channel, double fade) {
		Queue q = queues.get(channel);
		if (q == null) return;
		if (q.looping > 0) stop(q.looping, Math.max(SoundChannels.CUT_SECONDS, fade));
		q.looping = 0;
	}

	/** play stop on a numbered channel: the playing note fades, the queued ones are dropped, the looping sound stops */
	void stopQueue(int channel, double fade) {
		stopLooping(channel, fade);
		Queue q = queue(channel);
		purge(q);
		if (fade > SoundChannels.CUT_SECONDS && !q.ends.isEmpty()) q.out = new long[]{Math.min(q.ends.get(0)[0], host.nanoTime() + (long) (fade * 1e9)), q.ends.get(0)[1]};
		q.ends.clear(); q.names.clear(); q.end = 0;
		host.stopSound(channel, Math.max(SoundChannels.CUT_SECONDS, fade));
	}
	/** Everything stops (the stack quits) */
	void stopAll() {
		queue(1);
		for (int channel : new ArrayList<>(queues.keySet())) stopQueue(channel, SoundChannels.NO_FADE);
		SoundChannels.close();
	}

	/** the sound: the name of the sound playing now on a numbered channel, "done" when nothing plays */
	String current(int channel) {
		Queue q = queue(channel);
		purge(q);
		return q.names.isEmpty() ? "done" : q.names.get(0);
	}

	private void purge(Queue q) {
		long now = host.nanoTime();
		while (!q.ends.isEmpty() && q.ends.get(0)[0] <= now) { q.ends.remove(0); q.names.remove(0); }
	}

	/** The id the host knows the sound by (its samples sent the first time); 0 when the stack has no sound of that name */
	private int idOf(OStack stack, String name) {
		if (HzSound.isData(name)) {
			// sound data: by its bytes (the same tone made again is sent once); the last ones made are kept
			Integer known = ids.get(name);
			if (known != null) return known;
			HzSound s = HzSound.decode(HzSound.dataOf(name));
			return s == null ? 0 : give(name, s);
		}
		if (stack == null || name == null || name.isEmpty()) return 0;
		String key = name.toLowerCase();
		Integer known = ids.get(key);
		if (known != null) return known;
		HzSound s = null;
		List<OStack> places = new ArrayList<>();
		places.add(stack);
		if (stack.usingStacks != null) places.addAll(stack.usingStacks);
		// by name, as GetNamedResource (TSound.soundPath); a number as an ID. Read from the stack that has it
		Rsrc.rsrcClass r = stack.rsrc == null ? null : stack.rsrc.findByNameAll(name, "SND");
		if (r == null && key.matches("-?[0-9]+")) for (OStack st : places) if (st != null && st.rsrc != null && (r = st.rsrc.rsrcIdMap.get("SND" + key)) != null) break;
		if (r != null) for (OStack st : places) {
			if (st == null || st.rsrc == null || st.rsrc.rsrcIdMap.get("SND" + r.id) != r) continue;
			s = HzSound.decode(HzImages.bytes(st, r.filename));
			break;
		}
		if (s == null) return 0;
		s.builtInNote(name);
		return give(key, s);
	}

	/** A sound decoded now: the host gets its samples, after it let go of others when there are too many */
	private int give(String key, HzSound s) {
		java.util.Set<Integer> used = used();
		for (int id : used) sounds.get(id); // (heard now: a tune that ends after ten minutes was not played ten minutes ago)
		java.util.function.Predicate<Map.Entry<Integer, Given>> drop = e -> {
			if (used.contains(e.getKey()) || !host.soundDrop(e.getKey())) return false;
			ids.remove(e.getValue().key);
			return true;
		};
		HzSound.makeRoom(sounds, Given::samples, s.samples(), drop);
		if (HzSound.isData(key)) {
			int data = 1;
			for (Given g : sounds.values()) if (HzSound.isData(g.key)) data++;
			for (java.util.Iterator<Map.Entry<Integer, Given>> i = sounds.entrySet().iterator(); data > DATA_KEPT && i.hasNext(); ) {
				Map.Entry<Integer, Given> e = i.next();
				if (HzSound.isData(e.getValue().key) && drop.test(e)) { i.remove(); data--; }
			}
		}
		int id = nextId++;
		sounds.put(id, new Given(key, new SoundChannels.Sound(id, s.frames(), s.rate, s.baseNote, s.loops() ? s.loopStart : 0, s.loops() ? s.loopEnd : 0), s.samples()));
		ids.put(key, id);
		host.soundData(id, s.left, s.stereo() ? s.right : null, s.rate);
		return id;
	}
	/** The sounds heard or queued now, those going out too, and those looping for a page that has had no click yet (it begins
	 *  them then) */
	private java.util.Set<Integer> used() {
		java.util.Set<Integer> used = new java.util.HashSet<>();
		long now = host.nanoTime();
		for (Map.Entry<Integer, Integer> v : voiceSounds.entrySet()) { Long end = voiceEnds.get(v.getKey()); if (end != null && now < end) used.add(v.getValue()); }
		for (Queue q : queues.values()) {
			for (long[] n : q.ends) if (now < n[0]) used.add((int) n[1]);
			if (q.out != null && now < q.out[0]) used.add((int) q.out[1]);
		}
		return used;
	}

	/**
	 * Where play finds a sound (hz mcp lists the sounds a run played): "data" (sound data), "stack" (a 'snd ' of the stack or
	 * a stack it uses, by name or ID), "builtIn" (HyperCard's harpsichord, boing, flute), null when there is none of that
	 * name; seconds[0] its length when it is the stack's (0 when not known). Nothing is kept or played.
	 */
	static String whereIs(OStack stack, String name, double[] seconds) {
		if (name == null || name.isEmpty()) return null;
		if (HzSound.isData(name)) {
			HzSound s = HzSound.decode(HzSound.dataOf(name));
			if (s != null && seconds != null) seconds[0] = s.frames() / s.rate;
			return s == null ? null : "data";
		}
		if (stack != null) {
			List<OStack> places = new ArrayList<>();
			places.add(stack);
			if (stack.usingStacks != null) places.addAll(stack.usingStacks);
			Rsrc.rsrcClass r = stack.rsrc == null ? null : stack.rsrc.findByNameAll(name, "SND");
			String key = name.toLowerCase();
			if (r == null && key.matches("-?[0-9]+")) for (OStack st : places) if (st != null && st.rsrc != null && (r = st.rsrc.rsrcIdMap.get("SND" + key)) != null) break;
			if (r != null) for (OStack st : places) {
				if (st == null || st.rsrc == null || st.rsrc.rsrcIdMap.get("SND" + r.id) != r) continue;
				if (seconds != null) {
					HzSound s = HzSound.decode(HzImages.bytes(st, r.filename));
					if (s != null && s.rate > 0) seconds[0] = s.frames() / s.rate;
				}
				return "stack";
			}
		}
		return switch (name.trim().toLowerCase(java.util.Locale.ROOT)) { case "harpsichord", "boing", "flute" -> "builtIn"; default -> null; };
	}

	/**
	 * A note's length in seconds at {@code tempo} quarter notes a minute (TSound.noteSeconds): the duration letter (a quarter
	 * when only a note name is given, 0 = the whole sound for no note at all), dots x1.5 each, a triplet 2/3.
	 */
	static double noteSeconds(String[] neiro, int tempo) {
		double length = 0.0;
		String d = neiro[4];
		if (d.equalsIgnoreCase("w")) length = 240.0 / tempo;
		else if (d.equalsIgnoreCase("h")) length = 120.0 / tempo;
		else if (d.equalsIgnoreCase("q")) length = 60.0 / tempo;
		else if (d.equalsIgnoreCase("e")) length = 30.0 / tempo;
		else if (d.equalsIgnoreCase("s")) length = 15.0 / tempo;
		else if (d.equalsIgnoreCase("t")) length = 7.5 / tempo;
		else if (d.equalsIgnoreCase("x")) length = 3.75 / tempo;
		else if (!neiro[1].isEmpty()) length = 60.0 / tempo;
		String dots = neiro[5].replace("3", "");
		for (int i = 0; i < dots.length() && i < 4; i++) length *= 1.5;
		if (neiro[5].contains("3")) length *= 2.0 / 3.0;
		return length;
	}
}
