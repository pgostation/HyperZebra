import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Cameras that follow, for OpenXTalk (FOLLOW-CAMERA-3D-SPEC-ja.md §8), done before a stack goes to OXT-HyperZebra-Converter
 * (tools/oxt-export, PlaceScenes). OpenXTalk draws each card's 3D as it was saved (render3dxt) and nothing follows there: the
 * lines that set what a camera follows and how (followTarget, following, followDistance…, blocksCamera, turnToWalk, view,
 * viewOffset) and the camera blends (tween the camera of …, tween the followDistance of …) become comments, so the scripts
 * still compile and the camera stays where it was saved. What a script asks of them is what it is when nothing follows (the
 * following false, followTarget empty, the others as a new camera has them; the view as its place, turn and field of view).
 * cameraVector3D, a way on the ground as the camera looks, has nothing like it there: those lines are counted, to be ported by
 * hand. HyperCard's export says how many lines there are.
 */
final class FollowExport {
	private FollowExport() {}

	static final String NOTE = "-- (a camera that follows is not carried to OpenXTalk) ";
	/** The properties, and what each is when nothing follows (a new camera's; null: worked out of others) */
	private static final Map<String, String> ASKED = Map.ofEntries(Map.entry("followtarget", "empty"), Map.entry("following", "false"),
		Map.entry("followdistance", "5"), Map.entry("followpitch", "20"), Map.entry("followyaw", "0"), Map.entry("followoffset", "\"0,1,0\""),
		Map.entry("followbehind", "\"none\""), Map.entry("followlag", "0.9"), Map.entry("followturnlag", "0.96"), Map.entry("followlookahead", "0"),
		Map.entry("followdeadzone", "0"), Map.entry("followbounds", "empty"), Map.entry("followavoid", "false"), Map.entry("followcontrol", "false"),
		Map.entry("followturnspeed", "\"150,100\""), Map.entry("blockscamera", "\"auto\""), Map.entry("turntowalk", "false"), Map.entry("viewoffset", "empty"));
	private static final Set<String> FOLLOWS = Set.of("followtarget", "following", "followdistance", "followpitch", "followyaw", "followoffset",
		"followbehind", "followlag", "followturnlag", "followlookahead", "followdeadzone", "followbounds", "followavoid", "followcontrol",
		"followturnspeed", "blockscamera", "turntowalk", "viewoffset", "view");

	/** How many lines were made comments, how many ask what a property is, how many use cameraVector3D (port by hand) */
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

	/** How many lines of these objects' scripts have to do with cameras that follow: what HyperCard's export says */
	static int lines(Iterable<? extends OObject> all) {
		int lines = 0;
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			for (String l : joined(String.join("\n", o.scriptList))) {
				int[] n = new int[3];
				if (!line(l, n).equals(l) || n[2] > 0) lines++;
			}
		}
		return lines;
	}

	static String rewrite(String script, int[] count) {
		List<String> out = joined(script);
		out.replaceAll(l -> line(l, count));
		return String.join("\n", out);
	}

	/** The lines, one that goes on in the next made one where it has to do with following */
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
	private static boolean ours(String line) {
		String l = line.toLowerCase(Locale.ROOT);
		return l.contains("follow") || l.contains("blockscamera") || l.contains("turntowalk") || l.contains("view") || l.contains("cameravector3d") || l.contains("camera of");
	}

	private static String line(String line, int[] count) {
		if (!ours(line) || line.stripLeading().startsWith("--")) return line;
		List<TweenExport.Word> w = TweenExport.words(line);
		String notes = "";
		// the statements: at the start, after then or else
		for (int i = w.size() - 1; i >= 0; i--) {
			boolean starts = i == 0 || w.get(i).depth() == 0 && (TweenExport.at(w, i - 1).equals("then") || TweenExport.at(w, i - 1).equals("else"));
			if (!starts) continue;
			int end = i + 1;
			while (end < w.size() && !(w.get(end).depth() == 0 && TweenExport.at(w, end).equals("else"))) end++;
			if (!sets(w, i, end)) continue;
			count[0]++;
			int from = w.get(i).start(), to = w.get(end - 1).end();
			if (i == 0 && end == w.size()) return line.substring(0, from) + NOTE + line.substring(from);
			notes = " " + NOTE + line.substring(from, to) + notes; // (an if goes on with something that does nothing)
			line = line.substring(0, from) + "get empty" + line.substring(to);
			w = TweenExport.words(line);
		}
		// what is asked of a camera or a model, the last first: the followTarget of camera3D "Eye", the view of camera3D id 4
		boolean asked = false;
		for (int i = w.size() - 1; i >= 0; i--) {
			if (!TweenExport.at(w, i).equals("the") || !TweenExport.at(w, i + 2).equals("of") || !FOLLOWS.contains(TweenExport.at(w, i + 1))) continue;
			int end = reference(w, i + 3);
			if (end < 0) continue;
			String p = TweenExport.at(w, i + 1), ref = line.substring(w.get(i + 3).start(), w.get(end - 1).end());
			String v = p.equals("view") ? "(the position of " + ref + " & \",\" & the rotation of " + ref + " & \",\" & the fieldOfView of " + ref + ")" : ASKED.get(p);
			asked = true;
			line = line.substring(0, w.get(i).start()) + v + line.substring(w.get(end - 1).end());
			w = TweenExport.words(line);
		}
		if (asked) count[1]++;
		for (int k = 0; k + 1 < w.size(); k++) if (TweenExport.at(w, k).equals("cameravector3d") && TweenExport.at(w, k + 1).equals("(")) { count[2]++; break; }
		if (notes.isEmpty()) return line;
		return line.stripTrailing() + notes;
	}

	/** Where a 3D object's reference that starts at k ends (camera3D "Eye", node3D id 4, model3D (n), me); -1: none */
	private static int reference(List<TweenExport.Word> w, int k) {
		String kind = TweenExport.at(w, k);
		if (kind.equals("me")) return k + 1;
		if (!kind.endsWith("3d") || k + 1 >= w.size()) return -1;
		int v = TweenExport.at(w, k + 1).equals("id") ? k + 2 : k + 1;
		if (v >= w.size()) return -1;
		if (TweenExport.at(w, v).equals("("))
			for (int i = v + 1; i < w.size(); i++) if (w.get(i).depth() == w.get(v).depth() && TweenExport.at(w, i).equals(")")) return i + 1;
		return v + 1;
	}

	/** set the followTarget of camera3D …, tween the camera of …, tween the followDistance of … */
	private static boolean sets(List<TweenExport.Word> w, int i, int end) {
		String verb = TweenExport.at(w, i);
		if (!verb.equals("set") && !verb.equals("tween")) return false;
		int p = i + (TweenExport.at(w, i + 1).equals("the") ? 2 : 1);
		if (p + 2 >= end || !TweenExport.at(w, p + 1).equals("of")) return false;
		String prop = TweenExport.at(w, p);
		if (verb.equals("tween") && prop.equals("camera")) return true;
		return FOLLOWS.contains(prop) && reference(w, p + 2) > 0;
	}
}
