import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The stack's timelines (Show) and card animations (Timeline.Clip) for the Godot runtime's HZTimelines
 * (GODOT-INTEROP-SPEC-ja.md §5.6): read from the text form as HyperZebra reads them (Show.read, Timeline.read: what it drops
 * is dropped), written as JSON. What the runtime would have to work out as HyperZebra does from things it does not have is
 * worked out here: the motion paths (MotionPath's lookup of each guide shape a PATH track follows, on each card it plays on),
 * the cues in HyperZebra's order (card switches, beats, markers), the files of the sounds, and, when the scripts ask for
 * them (audioLevel, audioBands, audioOnset), the sound's analysis every 10 ms (ShowMix.signal and AudioAnalysis).
 */
final class GodotTimelines {
	private GodotTimelines() {}

	/** The form of the JSON (HZTimelines reads this one) */
	static final int FORMAT = 1;

	/** What a timeline moves that the Godot runtime does not show yet, in the report's words */
	private static String missing(Timeline.Track t) {
		if (t.target().type().equals("sprite")) return "sprites";
		return null;
	}

	/**
	 * The JSON, or "" when the stack has no timeline and no card animation. root: the stack's XML (stackfile), others: its
	 * files by name, media: its resources.xml entries, analysis: the analyses the scripts can ask for (usesAnalysis).
	 */
	static String json(StackText.Node root, Map<String, byte[]> others, List<StackText.Node> media, int analysis, List<GodotExport.Issue> issues,
			java.util.function.Function<String, String> sound) {
		StackText.Node stack = root.child("stack");
		Map<Integer, StackText.Node> cards = new LinkedHashMap<>(), backgrounds = new LinkedHashMap<>();
		for (StackText.Node k : root.elements()) {
			if (k.tag.equals("card")) cards.put(GodotExport.integer(k, "id", 0), k);
			else if (k.tag.equals("background")) backgrounds.put(GodotExport.integer(k, "id", 0), k);
		}
		List<Show.Def> stackShows = shows(stack == null ? null : stack.child("shows"));
		Map<Integer, List<Show.Def>> cardShows = new TreeMap<>();
		Map<Integer, List<Timeline.Clip>> cardClips = new TreeMap<>();
		for (Map.Entry<Integer, StackText.Node> e : cards.entrySet()) {
			List<Show.Def> s = shows(e.getValue().child("shows"));
			List<Timeline.Clip> c = clips(e.getValue().child("timelines"));
			if (!s.isEmpty()) cardShows.put(e.getKey(), s);
			if (!c.isEmpty()) cardClips.put(e.getKey(), c);
		}
		if (stackShows.isEmpty() && cardShows.isEmpty() && cardClips.isEmpty()) return "";
		Writer w = new Writer(cards, backgrounds, others, media, issues, sound);
		StringBuilder b = new StringBuilder("{\"format\": ").append(FORMAT).append(",\n\"stack\": [");
		for (int i = 0; i < stackShows.size(); i++) w.show(b.append(i == 0 ? "\n" : ",\n"), stackShows.get(i), 0, analysis);
		b.append("],\n\"cards\": {");
		Set<Integer> ids = new java.util.TreeSet<>(cardShows.keySet());
		ids.addAll(cardClips.keySet());
		boolean first = true;
		for (int id : ids) {
			b.append(first ? "\n" : ",\n").append('"').append(id).append("\": {\"shows\": [");
			first = false;
			List<Show.Def> s = cardShows.getOrDefault(id, List.of());
			for (int i = 0; i < s.size(); i++) w.show(b.append(i == 0 ? "\n" : ",\n"), s.get(i), id, analysis);
			b.append("], \"clips\": [");
			List<Timeline.Clip> c = cardClips.getOrDefault(id, List.of());
			for (int i = 0; i < c.size(); i++) w.clip(b.append(i == 0 ? "\n" : ",\n"), c.get(i), id);
			b.append("]}");
		}
		b.append("},\n\"paths\": {");
		first = true;
		for (Map.Entry<String, double[][]> e : w.paths.entrySet()) {
			if (e.getValue() == null) continue;
			b.append(first ? "\n" : ",\n").append(GodotExport.Json.quote(e.getKey())).append(": [");
			first = false;
			for (int k = 0; k < 3; k++) numbers(b.append(k == 0 ? "" : ", "), e.getValue()[k]);
			b.append(']');
		}
		return b.append("}\n}\n").toString();
	}

	/** The timelines under a {@code <shows>} element as HyperZebra reads them */
	static List<Show.Def> shows(StackText.Node n) {
		if (n == null) return List.of();
		try {
			XmlIn in = reader(n);
			return in == null ? List.of() : Show.read(in);
		} catch (XmlException | RuntimeException e) { return List.of(); }
	}

	/** The card animations under a {@code <timelines>} element as HyperZebra reads them */
	static List<Timeline.Clip> clips(StackText.Node n) {
		if (n == null) return List.of();
		try {
			XmlIn in = reader(n);
			return in == null ? List.of() : Timeline.read(in);
		} catch (XmlException | RuntimeException e) { return List.of(); }
	}

	/** A reader at the element's start */
	private static XmlIn reader(StackText.Node n) throws XmlException {
		XmlIn in = Platform.get().xmlIn(new StringReader(StackText.text(n)));
		while (in.hasNext()) if (in.next() == XmlIn.START_ELEMENT) return in;
		return null;
	}

	private static final class Writer {
		final Map<Integer, StackText.Node> cards, backgrounds;
		final Map<String, byte[]> others;
		final Map<String, String> files = new TreeMap<>();
		final List<GodotExport.Issue> issues;
		/** stack file → the res:// path Godot plays it from, null: none (GodotExport.Builder.sound: a 'snd ' made WAV) */
		final java.util.function.Function<String, String> sound;
		/** The motion paths by guide ("c<card>:<id>" for a card's shape, "b<background>:<id>" for a background's): null when none */
		final Map<String, double[][]> paths = new TreeMap<>();
		/** The sounds decoded for the analysis */
		final ShowMix.Sources sources;

		Writer(Map<Integer, StackText.Node> cards, Map<Integer, StackText.Node> backgrounds, Map<String, byte[]> others,
				List<StackText.Node> media, List<GodotExport.Issue> issues, java.util.function.Function<String, String> sound) {
			this.cards = cards;
			this.sound = sound;
			this.backgrounds = backgrounds;
			this.others = others;
			this.issues = issues;
			for (StackText.Node md : media) {
				String type = GodotExport.mediaType(md), f = GodotExport.leaf(md, "file", "").trim();
				if (f.isEmpty() || !others.containsKey(f)) continue;
				String key = (type.equals("snd ") ? Show.SND : type) + ":" + GodotExport.integer(md, "id", 0);
				files.putIfAbsent(key, f);
			}
			sources = new ShowMix.Sources(s -> decode(s.type(), s.resource()));
		}

		/** A sound's samples from its file (a WAV made for timelines, or a 'snd ': HzSound reads its forms and Ogg Vorbis) */
		HzSound decode(String type, int id) {
			String f = files.get(type + ":" + id);
			byte[] bytes = f == null ? null : others.get(f);
			if (bytes == null) return null;
			try {
				return type.equals(Show.WAV) ? ShowMix.samples(TimelineAudio.parse(bytes)) : HzSound.decode(bytes);
			} catch (IOException | RuntimeException e) { return null; }
		}

		String path(String type, int id) {
			String f = files.get(type + ":" + id), p = f == null ? null : sound.apply(f);
			return p == null ? "" : p;
		}

		void show(StringBuilder b, Show.Def d, int card, int analysis) {
			String where = card == 0 ? "stack" : "card " + card;
			b.append("{\"name\": ").append(GodotExport.Json.quote(d.name())).append(", \"stack\": ").append(d.stack())
				.append(", \"start\": \"").append(d.start().name()).append("\", \"source\": ");
			target(b, d.source());
			b.append(", \"loop\": ").append(d.loop()).append(", \"end\": ").append(d.end()).append(", \"duration\": ").append(d.duration());
			b.append(",\n \"tempo\": [");
			for (int i = 0; i < d.tempo().size(); i++) {
				Show.Tempo t = d.tempo().get(i);
				b.append(i == 0 ? "" : ", ").append('[').append(t.ms()).append(", ").append(num(t.bpm())).append(", ").append(t.beats()).append(']');
			}
			b.append("],\n \"sounds\": [");
			List<Show.Sound> sounds = d.allSounds();
			boolean panned = false;
			for (int i = 0; i < sounds.size(); i++) {
				Show.Sound s = sounds.get(i);
				panned |= s.pan() != 0;
				String p = path(s.type(), s.resource());
				if (p.isEmpty()) issues.add(new GodotExport.Issue("kept", where, 0, "timeline \"" + d.name() + "\": the sound " + s.type() + " " + s.resource() + " is not among the stack's files or not one HyperZebra reads: it is silent in Godot"));
				b.append(i == 0 ? "\n  " : ",\n  ").append("{\"type\": \"").append(s.type()).append("\", \"res\": ").append(s.resource())
					.append(", \"at\": ").append(s.at()).append(", \"duration\": ").append(s.duration()).append(", \"name\": ").append(GodotExport.Json.quote(s.name()))
					.append(", \"volume\": ").append(s.volume()).append(", \"pan\": ").append(s.pan()).append(", \"fadeIn\": ").append(s.fadeIn())
					.append(", \"fadeOut\": ").append(s.fadeOut()).append(", \"path\": ").append(GodotExport.Json.quote(p)).append('}');
			}
			if (panned) issues.add(new GodotExport.Issue("approximated", where, 0, "timeline \"" + d.name() + "\": a panned sound is panned by Godot's panner (it moves the sound to the other side rather than only lowering one side)"));
			b.append("],\n \"tracks\": [");
			List<String> names = d.trackNames();
			for (int i = 0; i < names.size(); i++) b.append(i == 0 ? "" : ", ").append(GodotExport.Json.quote(names.get(i)));
			b.append("],\n \"cues\": [");
			cues(b, d);
			b.append("],\n \"motions\": [");
			Set<String> notShown = new LinkedHashSet<>();
			for (int i = 0; i < d.motions().size(); i++) {
				Show.Motion m = d.motions().get(i);
				String miss = missing(m.track());
				if (miss != null) notShown.add(miss);
				b.append(i == 0 ? "\n  " : ",\n  ").append("{\"card\": ").append(m.card()).append(", ");
				track(b, m.track(), card == 0 ? m.card() : card);
				b.append('}');
			}
			b.append(']');
			if (!notShown.isEmpty()) issues.add(new GodotExport.Issue("approximated", where, 0, "timeline \"" + d.name() + "\": what it does to " + String.join(", ", notShown) + " is not shown in Godot yet"));
			if (analysis != 0 && d.hasSound()) analysis(b, d, where, analysis);
			b.append('}');
		}

		/** The card switches, beats and markers in the order HyperZebra handles them (ShowPlayer.Run): by time, switches,
		 *  then beats, then markers as edited */
		void cues(StringBuilder b, Show.Def d) {
			record Cue(int ms, int kind, String text) {}
			List<Cue> cues = new ArrayList<>();
			for (Show.Cut c : d.cuts())
				cues.add(new Cue(c.ms(), 0, c.card() + ", " + GodotExport.Json.quote(c.command())));
			for (Timeline.Marker m : d.markers()) cues.add(new Cue(m.ms(), 2, GodotExport.Json.quote(m.name())));
			for (double[] beat : d.beats(0, d.duration(), 1))
				cues.add(new Cue((int) Math.round(beat[0]), 1, (int) beat[1] + ", " + (int) beat[2]));
			cues.sort((x, y) -> x.ms != y.ms ? Integer.compare(x.ms, y.ms) : Integer.compare(x.kind, y.kind));
			for (int i = 0; i < cues.size(); i++) {
				Cue c = cues.get(i);
				b.append(i % 8 == 0 ? (i == 0 ? "\n  " : ",\n  ") : ", ").append('[').append(c.ms).append(", ").append(c.kind).append(", ").append(c.text).append(']');
			}
		}

		void clip(StringBuilder b, Timeline.Clip c, int card) {
			b.append("{\"name\": ").append(GodotExport.Json.quote(c.name())).append(", \"duration\": ").append(c.duration())
				.append(", \"delay\": ").append(c.delay()).append(", \"repeat\": ").append(c.repeat()).append(", \"trigger\": \"").append(c.trigger().name())
				.append("\", \"source\": ");
			target(b, c.source());
			b.append(", \"audio\": ");
			if (c.audio() == null) b.append("null");
			else {
				String p = path(Show.WAV, c.audio().resource());
				if (p.isEmpty()) issues.add(new GodotExport.Issue("kept", "card " + card, 0, "animation \"" + c.name() + "\": its sound " + c.audio().resource() + " is not among the stack's files or not one HyperZebra reads: it is silent in Godot"));
				b.append("{\"res\": ").append(c.audio().resource()).append(", \"duration\": ").append(c.audio().duration()).append(", \"start\": ").append(c.audio().start())
					.append(", \"compensation\": ").append(c.audio().compensation()).append(", \"path\": ").append(GodotExport.Json.quote(p)).append('}');
			}
			b.append(", \"markers\": [");
			for (int i = 0; i < c.markers().size(); i++)
				b.append(i == 0 ? "" : ", ").append('[').append(c.markers().get(i).ms()).append(", ").append(GodotExport.Json.quote(c.markers().get(i).name())).append(']');
			b.append("],\n \"tracks\": [");
			Set<String> notShown = new LinkedHashSet<>();
			for (int i = 0; i < c.tracks().size(); i++) {
				Timeline.Track t = c.tracks().get(i);
				String miss = missing(t);
				if (miss != null) notShown.add(miss);
				b.append(i == 0 ? "\n  " : ",\n  ").append('{');
				track(b, t, card);
				b.append('}');
			}
			b.append("]}");
			if (!notShown.isEmpty()) issues.add(new GodotExport.Issue("approximated", "card " + card, 0, "animation \"" + c.name() + "\": what it does to " + String.join(", ", notShown) + " is not shown in Godot yet"));
		}

		/** A track's fields (card: the card it plays on, for its motion path's guide) */
		void track(StringBuilder b, Timeline.Track t, int card) {
			b.append("\"target\": ");
			target(b, t.target());
			b.append(", \"property\": \"").append(t.property().name()).append('"');
			if (t.channel() != null) b.append(", \"channel\": ").append(GodotExport.Json.quote(t.channel()));
			if (t.path() != null) {
				Timeline.PathBinding p = t.path();
				String guide = guide(card, p.source());
				b.append(", \"path\": {\"guide\": ").append(GodotExport.Json.quote(guide)).append(", \"constantSpeed\": ").append(p.constantSpeed())
					.append(", \"tangent\": ").append(p.tangent()).append(", \"x\": ").append(num(p.x())).append(", \"y\": ").append(num(p.y())).append('}');
			}
			b.append(", \"keys\": [");
			for (int i = 0; i < t.keys().size(); i++) {
				Timeline.Key k = t.keys().get(i);
				b.append(i == 0 ? "" : ", ").append('[').append(k.ms()).append(", ").append(num(k.x())).append(", ").append(num(k.y())).append(", ")
					.append(num(k.z())).append(", ").append(k.curve().ordinal()).append(']');
			}
			b.append(']');
		}

		/** The key of a guide shape on a card ("" when the card has none), its path worked out once */
		String guide(int card, Timeline.Target source) {
			StackText.Node owner;
			String key;
			if (source.background() == 0) { owner = cards.get(card); key = "c" + card + ":" + source.id(); }
			else {
				StackText.Node cd = cards.get(card);
				// (Target.find: the card's background, when it is the one named)
				if (cd == null || GodotExport.integer(cd, "background", 0) != source.background()) return "";
				owner = backgrounds.get(source.background());
				key = "b" + source.background() + ":" + source.id();
			}
			if (owner == null) return "";
			if (!paths.containsKey(key)) paths.put(key, pathOf(owner, source.id()));
			return paths.get(key) == null ? "" : key;
		}

		/** MotionPath's lookup of a shape of the card or background (null: none, a text shape, no segments) */
		static double[][] pathOf(StackText.Node owner, int id) {
			for (StackText.Node s : owner.elements()) {
				if (!s.tag.equals("shape") || (int) GodotExport.number(s, "id", -1) != id) continue;
				try {
					XmlIn in = reader(s);
					if (in == null) return null;
					OShape shape = OShape.readXML(in, null);
					if (shape.kind.equals("text")) return null;
					MotionPath path = MotionPath.from(shape);
					return path == null ? null : path.table();
				} catch (XmlException | RuntimeException e) { return null; }
			}
			return null;
		}

		/** What audioLevel, audioBands and audioOnset give every 10 ms: the whole sound, each named track, and the whole
		 *  sound without each named track (a track silenced: set the volume of track … to 0), as AudioAnalysis works it out */
		void analysis(StringBuilder b, Show.Def d, String where, int uses) {
			StringBuilder a = new StringBuilder();
			try {
				int[] hops = new int[1];
				a.append(", \"analysis\": {\"all\": ").append(analysed(d, null, Map.of(), hops));
				a.append(", \"tracks\": {");
				List<String> names = d.trackNames();
				for (int i = 0; (uses & ANALYSIS_TRACKS) != 0 && i < names.size(); i++)
					a.append(i == 0 ? "" : ", ").append(GodotExport.Json.quote(ShowMix.key(names.get(i)))).append(": ").append(analysed(d, names.get(i), Map.of(), null));
				a.append("}, \"without\": {");
				for (int i = 0; (uses & ANALYSIS_WITHOUT) != 0 && i < names.size(); i++)
					a.append(i == 0 ? "" : ", ").append(GodotExport.Json.quote(ShowMix.key(names.get(i)))).append(": ")
						.append(analysed(d, null, Map.of(ShowMix.key(names.get(i)), new ShowMix.Level(0, 0)), null));
				a.append("}, \"hops\": ").append(hops[0]).append('}');
			} catch (IOException | RuntimeException e) {
				issues.add(new GodotExport.Issue("kept", where, 0, "timeline \"" + d.name() + "\": its sound cannot be analysed (" + e.getMessage() + "): audioLevel, audioBands and audioOnset give 0 in Godot"));
				return;
			}
			b.append(a);
		}

		/** One analysis: every hop's level, then every hop's onset, then every hop's 32 bands, deflated, in Base64 */
		String analysed(Show.Def d, String track, Map<String, ShowMix.Level> levels, int[] hops) throws IOException {
			AudioAnalysis an = new AudioAnalysis(ShowMix.signal(null, d, track, levels, sources, AudioAnalysis.RATE));
			int n = an.hops();
			if (hops != null) hops[0] = n;
			byte[] raw = new byte[n * (2 + AudioAnalysis.BANDS)];
			for (int h = 0; h < n; h++) {
				raw[h] = (byte) an.level(h);
				raw[n + h] = (byte) an.onset(h);
				int[] bands = an.bands(h, AudioAnalysis.BANDS);
				for (int k = 0; k < AudioAnalysis.BANDS; k++) raw[2 * n + h * AudioAnalysis.BANDS + k] = (byte) bands[k];
			}
			java.util.zip.Deflater z = new java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION);
			z.setInput(raw);
			z.finish();
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buf = new byte[65536];
			while (!z.finished()) out.write(buf, 0, z.deflate(buf));
			z.end();
			return "{\"size\": " + raw.length + ", \"data\": \"" + Base64.getEncoder().encodeToString(out.toByteArray()) + "\"}";
		}
	}

	static void target(StringBuilder b, Timeline.Target t) {
		if (t == null) { b.append("null"); return; }
		b.append('[').append(t.background()).append(", ").append(GodotExport.Json.quote(t.type())).append(", ").append(t.id()).append(']');
	}

	/** A number as JSON: whole numbers without a point, the rest as Java writes them (read back exactly) */
	static String num(double v) {
		return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v) : Double.toString(v);
	}

	private static void numbers(StringBuilder b, double[] v) {
		b.append('[');
		for (int i = 0; i < v.length; i++) b.append(i == 0 ? "" : ", ").append(num(v[i]));
		b.append(']');
	}

	/** The analyses the scripts can ask for: the whole sound */
	static final int ANALYSIS = 1;
	/** one track's (audioLevel("歌"), audioBands(8, "歌")) */
	static final int ANALYSIS_TRACKS = 2;
	/** the whole sound with a track silenced (the scripts set the volume of a track) */
	static final int ANALYSIS_WITHOUT = 4;
	private static final java.util.regex.Pattern TRACK_ASKED = java.util.regex.Pattern.compile(
		"audio(?:level|onset)\\s*\\(\\s*[^)\\s]|audiobands\\s*\\([^,)]*,");

	/** The analyses the stack's scripts (its .hts files) can ask for (ANALYSIS…), 0 for none */
	static int usesAnalysis(Map<String, byte[]> text) {
		int uses = 0;
		boolean levels = false;
		for (Map.Entry<String, byte[]> e : text.entrySet()) {
			if (!e.getKey().endsWith(".hts")) continue;
			String s = new String(e.getValue(), java.nio.charset.StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
			if (s.contains("audiolevel") || s.contains("audiobands") || s.contains("audioonset")) uses |= ANALYSIS;
			if (TRACK_ASKED.matcher(s).find()) uses |= ANALYSIS_TRACKS;
			levels |= s.contains("of track");
		}
		return uses == 0 ? 0 : uses | (levels ? ANALYSIS_WITHOUT : 0);
	}
}
