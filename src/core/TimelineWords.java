import java.util.ArrayList;

/**
 * The words of a timeline's tracks, tempo and sound (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2, §4.3), read before the commands
 * and properties they share words with: set [the] volume|pan of track <name> of animation <name> of this stack|card to
 * <value>, the volume|pan of track … (a track's level while the timeline plays: 100 and 0 to start with, the sounds keep
 * their own), the beat of this stack|card, and the functions audioLevel([track]), audioBands(n [, track]), audioOnset([track]).
 */
final class TimelineWords {
	private TimelineWords(){}

	private static boolean is(ArrayList<String> w, TTalk.wordType[] t, int i, String word) {
		return i >= 0 && i < w.size() && t[i] != TTalk.wordType.STRING && w.get(i).equalsIgnoreCase(word);
	}
	/** The first "of" after from (outside brackets) that is followed by these words, or -1 */
	private static int ofBefore(ArrayList<String> w, TTalk.wordType[] t, int from, int end, String... next) {
		int depth = 0;
		for (int i = from; i <= end; i++) {
			if (t[i] == TTalk.wordType.LBRACKET || t[i] == TTalk.wordType.LFUNC) depth++;
			else if ((t[i] == TTalk.wordType.RBRACKET || t[i] == TTalk.wordType.RFUNC) && depth > 0) depth--;
			if (depth > 0 || !is(w, t, i, "of")) continue;
			boolean all = true;
			for (int k = 0; k < next.length && all; k++) all = next[k] == null ? i + 1 + k <= end : is(w, t, i + 1 + k, next[k]);
			if (all) return i;
		}
		return -1;
	}

	/** A track named in words: from "track" up to its "of this stack|card" (last: that word's index) */
	record TrackRef(String track, String animation, boolean stack, int last) {}

	/** track <name> of animation <name> of this stack|card from index at (null when the words are not that) */
	static TrackRef trackRef(ArrayList<String> w, TTalk.wordType[] t, int at, int end, MemoryData mem, OObject object, OObject target) throws xTalkException {
		if (!is(w, t, at, "track")) return null;
		int ofAnimation = ofBefore(w, t, at + 1, end, "animation");
		if (ofAnimation < 0) return null;
		int scope = -1;
		for (int i = ofAnimation + 2; i + 2 <= end; i++)
			if (is(w, t, i, "of") && is(w, t, i + 1, "this") && (is(w, t, i + 2, "stack") || is(w, t, i + 2, "card"))) { scope = i; break; }
		if (scope < 0) throw new xTalkException("Use track <name> of animation <name> of this stack or of this card");
		if (ofAnimation - 1 < at + 1 || scope - 1 < ofAnimation + 2) throw new xTalkException("Use track <name> of animation <name> of this stack or of this card");
		String track = TTalk.Evalution(new ArrayList<String>(w), t.clone(), at + 1, ofAnimation - 1, mem, object, target);
		String animation = TTalk.Evalution(new ArrayList<String>(w), t.clone(), ofAnimation + 2, scope - 1, mem, object, target);
		return new TrackRef(track, animation, is(w, t, scope + 2, "stack"), scope + 2);
	}

	/** set [the] volume|pan of track … to <value>: false when the line is not that */
	static boolean set(ArrayList<String> w, TTalk.wordType[] t, MemoryData mem, OObject object, OObject target) throws xTalkException {
		int at = is(w, t, 1, "the") ? 2 : 1;
		if (!(is(w, t, at, "volume") || is(w, t, at, "pan")) || !is(w, t, at + 1, "of") || !is(w, t, at + 2, "track")) return false;
		int to = -1;
		for (int i = w.size() - 2; i > at + 2; i--) if (is(w, t, i, "to")) { to = i; break; }
		if (to < 0) throw new xTalkException("Use set the {0} of track <name> of animation <name> of this stack to <value>", w.get(at));
		TrackRef ref = trackRef(w, t, at + 2, to - 1, mem, object, target);
		if (ref == null || ref.last != to - 1) throw new xTalkException("Use set the {0} of track <name> of animation <name> of this stack to <value>", w.get(at));
		Extensions.check(HZ.stack(), Extensions.TIMELINE);
		String value = TTalk.Evalution(new ArrayList<String>(w), t.clone(), to + 1, w.size() - 1, mem, object, target);
		String property = w.get(at).toLowerCase(java.util.Locale.ROOT);
		int v;
		try { v = (int) Math.round(Double.parseDouble(value.trim())); }
		catch (NumberFormatException e) { throw new xTalkException("Expected a number: {0}", value); }
		if (property.equals("volume") ? v < 0 || v > 100 : v < -100 || v > 100)
			throw new xTalkException(property.equals("volume") ? "The volume of a track is 0 to 100" : "The pan of a track is -100 (left) to 100 (right)");
		OStack stack = HZ.stack();
		if (stack == null || stack.curCard == null) throw new xTalkException("Animation requires a card");
		stack.animations.showTrack(stack.curCard, ref.animation, ref.stack, ref.track, property, v);
		return true;
	}

	/** the volume|pan of track … from index at (the word after "of"): its value, used[0] the last word taken; null when not that */
	static String property(String property, ArrayList<String> w, TTalk.wordType[] t, int at, int end, int[] used,
			MemoryData mem, OObject object, OObject target) throws xTalkException {
		if (!property.equalsIgnoreCase("volume") && !property.equalsIgnoreCase("pan")) return null;
		TrackRef ref = trackRef(w, t, at, end, mem, object, target);
		if (ref == null) return null;
		Extensions.check(HZ.stack(), Extensions.TIMELINE);
		OStack stack = HZ.stack();
		if (stack == null || stack.curCard == null) throw new xTalkException("Animation requires a card");
		used[0] = ref.last;
		return stack.animations.showTrack(stack.curCard, ref.animation, ref.stack, ref.track, property.toLowerCase(java.util.Locale.ROOT), null);
	}

	/** the beat of this stack (obj the stack) or of this card */
	static String beat(OObject obj) throws xTalkException {
		OStack stack = HZ.stack();
		if (stack == null || stack.curCard == null) return "";
		if (obj instanceof OStack) return stack.animations.showBeat(stack.curCard, true);
		if (obj instanceof OCard cd) return stack.animations.showBeat(cd, false);
		throw new xTalkException("Use the beat of this stack or the beat of this card");
	}

	/** audioLevel([track]), audioOnset([track]), audioBands(n [, track]): null when the name is not one of these */
	static String function(String name, String[] p) throws xTalkException {
		boolean bands = name.equals("audiobands");
		if (!bands && !name.equals("audiolevel") && !name.equals("audioonset")) return null;
		Extensions.check(HZ.stack(), Extensions.TIMELINE);
		int n = 0;
		String track = null;
		int trackAt = bands ? 1 : 0;
		if (bands) {
			if (p == null || p.length < 1 || p[0].trim().isEmpty()) throw new xTalkException("Use audioBands(<count> [, <track>])");
			try { n = (int) Math.round(Double.parseDouble(p[0].trim())); }
			catch (NumberFormatException e) { throw new xTalkException("Expected a number: {0}", p[0]); }
			if (n < 1 || n > AUDIO_BANDS) throw new xTalkException("audioBands gives 1 to {0} bands", AUDIO_BANDS);
		}
		if (p != null && p.length > trackAt + 1) throw new xTalkException("Too many parameters for {0}", name);
		if (p != null && p.length > trackAt && !p[trackAt].trim().isEmpty()) track = p[trackAt];
		OStack stack = HZ.stack();
		String kind = bands ? "bands" : name.equals("audiolevel") ? "level" : "onset";
		if (stack == null) return Timelines.silence(kind, n);
		return stack.animations.audio(kind, track, n);
	}
	/** The bands audioBands can give at most (AudioAnalysis.BANDS) */
	static final int AUDIO_BANDS = 32;
}
