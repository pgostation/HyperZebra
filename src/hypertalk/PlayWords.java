import java.util.ArrayList;
import java.util.Locale;

/**
 * The words of a play line besides its sound and notes (SOUND-MIXER-SPEC-ja.md §3), in any order after the sound:
 * <pre>
 * play sound [tempo …] [notes] [at a 3D node] [on soundChannel name] [looping] [with fade time seconds|ticks|milliseconds]
 * play stop [at a 3D node] [on soundChannel name] [looping] [with fade time …]
 * </pre>
 * They are taken out before the notes are read: HyperCard's play reads nearly any word as notes. "on soundChannel" and "with
 * fade" are words only in a stack of level hz1 or later; a HyperCard stack's line is read as it always was. The words in
 * quotes and in parentheses are not looked at.
 */
final class PlayWords {
	/** The line without those words: play, the sound, its tempo and notes */
	ArrayList<String> list;
	TTalk.wordType[] types;
	/** The channel named, or the soundChannel */
	OSoundChannel channel;
	boolean looping;
	/** Seconds, or SoundChannels.NO_FADE */
	double fade = SoundChannels.NO_FADE;
	/** The 3D node of "at", or null */
	OObject node;

	private static xTalkException usage() { return new xTalkException("Use play <sound> on soundChannel <name> [looping] [with fade <time> seconds]"); }

	static PlayWords read(ArrayList<String> list, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) throws xTalkException {
		PlayWords p = new PlayWords();
		TweenWords.Words w = new TweenWords.Words(list, types, mem, object, target);
		int n = w.size(), at = TTalk.sound3DAt(list, types);
		boolean channels = TTalk.spritesOn(), loop = at > 0 || TTalk.getVariable(mem, "looping") == null;
		int[] depth = w.depths();
		int on = -1, fade = -1, looping = -1, first = n;
		for (int k = n - 1; k >= 1; k--) {
			if (depth[k] != 0) continue;
			String s = w.at(k);
			boolean starts;
			if (k == at) starts = true;
			else if (channels && s.equals("on") && w.at(k + 1).equals("soundchannel")) { if (on >= 0) throw usage(); on = k; starts = true; }
			else if (channels && s.equals("with") && w.at(k + 1).equals("fade")) { if (fade >= 0) throw usage(); fade = k; starts = true; }
			else if (loop && k > 1 && looping < 0 && s.equals("looping") && (k == n - 1 || k + 1 == first)) { looping = k; starts = true; }
			else starts = false;
			if (starts) first = k;
		}
		p.looping = looping > 0;
		if (first == n) { p.list = list; p.types = types; p.channel = SoundChannels.current(); return p; }
		if (first < 2) throw usage();
		java.util.TreeSet<Integer> starts = new java.util.TreeSet<>();
		for (int k : new int[]{at, on, fade, looping}) if (k > 0) starts.add(k);
		starts.add(n);
		if (on > 0) {
			int end = starts.higher(on) - 1;
			if (end < on + 2) throw usage();
			p.channel = SoundChannels.of(w.value(on + 2, end));
		}
		else p.channel = SoundChannels.current();
		if (fade > 0) {
			int end = starts.higher(fade) - 1;
			double unit = end < fade + 3 ? 0 : TweenWords.unit(w.at(end));
			if (unit == 0) throw new xTalkException("with fade needs a unit for its time: with fade 2 seconds, with fade 30 ticks");
			double time;
			try { time = Double.parseDouble(w.value(fade + 2, end - 1).trim()); }
			catch (NumberFormatException e) { throw new xTalkException("{0} needs a number", "with fade"); }
			if (!Double.isFinite(time) || time < 0) throw new xTalkException("{0} needs a number", "with fade");
			p.fade = time * unit;
		}
		if (at > 0) {
			p.node = TTalk.getObject(new ArrayList<>(list), types.clone(), at + 1, starts.higher(at) - 1, mem, object, target);
			if (!(p.node instanceof ONode3D)) throw new xTalkException("play … at plays a sound from a model3D, camera3D or light3D");
		}
		p.list = new ArrayList<>(list.subList(0, first));
		p.types = java.util.Arrays.copyOf(types, first);
		return p;
	}

	/** play stop … */
	boolean stop() { return list.size() > 1 && types[1] != TTalk.wordType.STRING && list.get(1).toLowerCase(Locale.ROOT).equals("stop"); }
}
