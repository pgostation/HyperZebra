import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The sound channels for OpenXTalk (SOUND-MIXER-SPEC-ja.md §8), done before a stack goes to OXT-HyperZebra-Converter
 * (tools/oxt-export, PlaceScenes). OpenXTalk plays one sound at a time, with no channels: a play line loses "on soundChannel …"
 * and "with fade …" and still plays, the lines that set a channel's properties (or make the soundChannel a name) become
 * comments, and what a script asks of a channel becomes what it is there (its volume 100, its playing whether the sound is
 * done). A tween of a channel's property stays: TweenExport lets its time go by and sends tweenDone.
 */
final class SoundExport {
	private SoundExport() {}

	static final String NOTE = "-- (a sound channel is not carried to OpenXTalk) ", DROPPED = "-- (not in OpenXTalk: ";
	/** What a channel's property is where there are no channels */
	private static final Map<String, String> ASKED = Map.of("volume", "100", "muted", "false", "muffle", "0", "reverb", "0", "reverbsize", "50",
		"playing", "(the sound is not \"done\")", "playingsounds", "(the sound)", "tweening", "false");

	/** How many play lines lost their channel or fade, how many lines were made comments, how many lines ask something of a channel */
	static int[] toScripts(OStack st) {
		Set<OObject> all = new java.util.LinkedHashSet<>(); // (a behavior may be found twice)
		all.add(st);
		if (st.bgCacheList != null) for (OBackground bg : st.bgCacheList) { all.add(bg); all.addAll(bg.partsList); }
		if (st.cdCacheList != null) for (OCard cd : st.cdCacheList) { all.add(cd); all.addAll(cd.partsList); }
		if (st.behaviors != null) all.addAll(st.behaviors);
		int[] n = new int[3];
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			String was = String.join("\n", o.scriptList), now = rewrite(was, n);
			if (now.equals(was)) continue;
			o.setScript(now);
			if (o instanceof OCardBase cb) cb.changed = true;
		}
		return n;
	}

	/** How many lines of these objects' scripts use sound channels or fades: what HyperCard's export says */
	static int lines(Iterable<? extends OObject> all) {
		int lines = 0;
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			for (String l : joined(String.join("\n", o.scriptList))) if (!line(l, new int[3]).equals(l) || tweens(TweenExport.words(l))) lines++;
		}
		return lines;
	}

	static String rewrite(String script, int[] count) {
		List<String> out = joined(script);
		out.replaceAll(l -> line(l, count));
		return String.join("\n", out);
	}

	/** The lines, one that goes on in the next made one where it may have to do with a channel */
	private static List<String> joined(String script) {
		String[] lines = script.split("\n", -1);
		List<String> out = new ArrayList<>();
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			int last = i;
			while (last + 1 < lines.length && goesOn(lines[last])) last++;
			if (last > i && !line.stripLeading().startsWith("--")) {
				StringBuilder b = new StringBuilder();
				for (int k = i; k <= last; k++) {
					String part = k == i ? lines[k] : lines[k].strip();
					if (k < last) { part = part.stripTrailing(); part = part.substring(0, part.length() - 1).stripTrailing(); }
					b.append(k == i ? "" : " ").append(part);
				}
				if (ours(b.toString())) { line = b.toString(); i = last; }
			}
			out.add(line);
		}
		return out;
	}
	private static boolean goesOn(String line) { String t = line.stripTrailing(); return t.endsWith("¬") || t.endsWith("\\"); }
	private static boolean ours(String line) { String l = line.toLowerCase(Locale.ROOT); return l.contains("soundchannel") || l.contains("fade"); }

	/** tween the volume of soundChannel … */
	private static boolean tweens(List<TweenExport.Word> w) {
		for (int k = 4; k < w.size(); k++)
			if (TweenExport.at(w, k).equals("soundchannel") && TweenExport.at(w, k - 1).equals("of") && TweenExport.at(w, k - 3).equals("the") && TweenExport.at(w, k - 4).equals("tween")) return true;
		return false;
	}

	private static String line(String line, int[] count) {
		if (!ours(line)) return line;
		List<TweenExport.Word> w = TweenExport.words(line);
		String notes = "";
		boolean asked = false;
		// the statements: at the start, after then or else
		for (int i = w.size() - 1; i >= 0; i--) {
			boolean starts = i == 0 || w.get(i).depth() == 0 && (TweenExport.at(w, i - 1).equals("then") || TweenExport.at(w, i - 1).equals("else"));
			if (!starts) continue;
			int end = i + 1;
			while (end < w.size() && !(w.get(end).depth() == 0 && TweenExport.at(w, end).equals("else"))) end++;
			int from = w.get(i).start(), to = w.get(end - 1).end();
			if (sets(w, i, end)) {
				count[1]++;
				if (i == 0 && end == w.size()) return line.substring(0, from) + NOTE + line.substring(from);
				notes = " " + NOTE + line.substring(from, to) + notes; // (an if goes on with something that does nothing)
				line = line.substring(0, from) + "get empty" + line.substring(to);
				w = TweenExport.words(line);
			} else if (TweenExport.at(w, i).equals("play")) {
				StringBuilder dropped = new StringBuilder();
				String now = play(line, w, i, end, dropped);
				if (dropped.isEmpty()) continue;
				count[0]++;
				notes = " " + DROPPED + dropped + ")" + notes;
				line = line.substring(0, from) + now + line.substring(to);
				w = TweenExport.words(line);
			}
		}
		// what is asked of a channel, the last first: the volume of soundChannel "Music", the soundChannels, there is a soundChannel …
		for (int i = w.size() - 1; i >= 0; i--) {
			String v = null;
			int end = i;
			if (TweenExport.at(w, i).equals("the") && TweenExport.at(w, i + 1).equals("soundchannels")) { v = "empty"; end = i + 2; }
			else if (TweenExport.at(w, i).equals("the") && TweenExport.at(w, i + 2).equals("of") && TweenExport.at(w, i + 3).equals("soundchannel") && i + 4 < w.size()) {
				if (TweenExport.at(w, i - 1).equals("tween")) continue; // (TweenExport's)
				end = reference(w, i + 4);
				String p = TweenExport.at(w, i + 1);
				v = p.equals("name") ? line.substring(w.get(i + 4).start(), w.get(end - 1).end()) : ASKED.get(p);
			}
			else if (TweenExport.at(w, i).equals("there") && TweenExport.at(w, i + 1).equals("is") && TweenExport.at(w, i + 3).equals("soundchannel") && i + 4 < w.size()) {
				end = reference(w, i + 4);
				v = TweenExport.at(w, i + 2).equals("no") ? "false" : "true";
			}
			if (v == null) continue;
			asked = true;
			line = line.substring(0, w.get(i).start()) + v + line.substring(w.get(end - 1).end());
			w = TweenExport.words(line);
		}
		if (asked) count[2]++;
		if (notes.isEmpty()) return line;
		// (before the line's own comment there is one already: its words stay behind)
		return line.stripTrailing() + notes;
	}

	/** Where the channel's name that starts at k ends: a word, a text, or what is in parentheses */
	private static int reference(List<TweenExport.Word> w, int k) {
		if (TweenExport.at(w, k).equals("("))
			for (int i = k + 1; i < w.size(); i++) if (w.get(i).depth() == w.get(k).depth() && TweenExport.at(w, i).equals(")")) return i + 1;
		return k + 1;
	}

	/** set the volume of soundChannel …, set the soundChannel to a name (a number is HyperCard's: OpenXTalk takes it) */
	private static boolean sets(List<TweenExport.Word> w, int i, int end) {
		if (!TweenExport.at(w, i).equals("set")) return false;
		int p = i + (TweenExport.at(w, i + 1).equals("the") ? 2 : 1);
		if (p + 2 < end && TweenExport.at(w, p + 1).equals("of") && TweenExport.at(w, p + 2).equals("soundchannel")) return true;
		return p + 2 < end && TweenExport.at(w, p).equals("soundchannel") && TweenExport.at(w, p + 1).equals("to") && !(p + 3 == end && TweenExport.at(w, p + 2).matches("\\d+"));
	}

	/** The play statement without "on soundChannel …" and "with fade …" (PlayWords' rules: in any order after the sound) */
	private static String play(String line, List<TweenExport.Word> w, int from, int to, StringBuilder dropped) {
		java.util.TreeSet<Integer> starts = new java.util.TreeSet<>();
		List<Integer> ours = new ArrayList<>();
		for (int k = from + 2; k < to; k++) {
			if (w.get(k).depth() != w.get(from).depth()) continue;
			String s = TweenExport.at(w, k), next = TweenExport.at(w, k + 1);
			if (s.equals("on") && next.equals("soundchannel") || s.equals("with") && next.equals("fade")) { starts.add(k); ours.add(k); }
			else if (s.equals("at") && next.endsWith("3d")) starts.add(k);
		}
		for (int k = from + 2; k < to; k++) if (TweenExport.at(w, k).equals("looping") && (k == to - 1 || starts.contains(k + 1))) starts.add(k);
		starts.add(to);
		StringBuilder b = new StringBuilder(line.substring(w.get(from).start(), w.get(to - 1).end()));
		int base = w.get(from).start();
		for (int n = ours.size() - 1; n >= 0; n--) {
			int k = ours.get(n), end = starts.higher(k);
			String words = line.substring(w.get(k).start(), w.get(end - 1).end());
			dropped.insert(0, words + (dropped.isEmpty() ? "" : " "));
			b.delete(w.get(k - 1).end() - base, w.get(end - 1).end() - base);
		}
		return b.toString();
	}
}
