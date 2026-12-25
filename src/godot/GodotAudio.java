import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The audio buses of a Godot project (its Audio panel, default_bus_layout.tres) as sound channels (SOUND-MIXER-SPEC-ja.md §8):
 * a bus's volume and mute with those of the buses it sends to, its low-pass filter as the channel's muffle, its reverb as the
 * channel's reverb and reverbSize, an amplifier with its volume. The other effects have no counterpart: they are named in a
 * comment beside the lines.
 */
final class GodotAudio {
	private GodotAudio() {}

	static final class Bus {
		final String name, send;
		final double db;
		final boolean mute;
		/** Its amplifiers' volume (dB); what its own effects make of the sound, 0 to 100 */
		double amplify, muffle, reverb, size = 50;
		/** Its effects HyperZebra has nothing for */
		final List<String> others = new ArrayList<>();
		Bus(String name, String send, double db, boolean mute) { this.name = name; this.send = send; this.db = db; this.mute = mute; }
	}

	/** The project's buses in order, Master first; also when it has no layout (Master alone) */
	static List<Bus> buses(File folder, String layout) {
		List<Bus> out = new ArrayList<>();
		Map<String, Object> props = Map.of();
		Map<String, GodotText.Section> subs = new LinkedHashMap<>();
		File f = layout == null ? null : new File(folder, layout);
		if (f != null && f.isFile()) {
			try {
				for (GodotText.Section s : GodotText.parse(Files.readString(f.toPath(), StandardCharsets.UTF_8))) {
					if (s.tag.equals("sub_resource")) subs.put(s.attr("id"), s);
					else if (s.tag.equals("resource")) props = s.props;
				}
			} catch (IOException | RuntimeException e) { props = Map.of(); }
		}
		int count = 1;
		for (String k : props.keySet()) if (k.matches("bus/\\d{1,3}/.*")) count = Math.max(count, Integer.parseInt(k.split("/")[1]) + 1);
		for (int i = 0; i < count; i++) {
			String at = "bus/" + i + "/";
			String name = i == 0 ? "Master" : text(props.get(at + "name"), "Bus " + i);
			Bus b = new Bus(name, i == 0 ? "" : text(props.get(at + "send"), "Master"), number(props.get(at + "volume_db"), 0), Boolean.TRUE.equals(props.get(at + "mute")));
			out.add(b);
			if (Boolean.TRUE.equals(props.get(at + "bypass_fx"))) continue;
			for (int k = 0; props.containsKey(at + "effect/" + k + "/effect"); k++) {
				if (Boolean.FALSE.equals(props.get(at + "effect/" + k + "/enabled"))) continue;
				GodotText.Section fx = props.get(at + "effect/" + k + "/effect") instanceof GodotText.Call c && c.name.equals("SubResource") ? subs.get(c.first()) : null;
				if (fx != null) effect(b, fx);
			}
		}
		return out;
	}

	private static void effect(Bus b, GodotText.Section fx) {
		String type = fx.attr("type") == null ? "" : fx.attr("type");
		switch (type) {
			case "AudioEffectAmplify": b.amplify += number(fx.props.get("volume_db"), 0); break;
			case "AudioEffectLowPassFilter": b.muffle = Math.max(b.muffle, muffle(number(fx.props.get("cutoff_hz"), 2000))); break;
			case "AudioEffectReverb": {
				double room = number(fx.props.get("room_size"), 0.8), damping = number(fx.props.get("damping"), 0.5);
				double r = reverb(number(fx.props.get("wet"), 0.5), number(fx.props.get("dry"), 1), room, damping);
				if (r > b.reverb) { b.reverb = r; b.size = size(room, damping); }
				break;
			}
			// (they change nothing that is heard)
			case "AudioEffectSpectrumAnalyzer": case "AudioEffectCapture": case "AudioEffectRecord": break;
			default: if (!b.others.contains(type)) b.others.add(type);
		}
	}

	private static double number(Object v, double none) { return v instanceof Double d ? d : none; }
	private static String text(Object v, String none) { return v == null || v.toString().isBlank() ? none : v.toString(); }

	// ------------------------------------------------------------------------------------------------ Godot's values as HyperZebra's

	/** SoundFx.muffleHz the other way: 20 kHz nothing, 200 Hz 100 */
	static double muffle(double hz) { return hz >= 20000 ? 0 : Math.min(100, 100 * Math.log(20000 / Math.max(1, hz)) / Math.log(100)); }

	/** Godot's reverb, measured (2026-12-20): for its damping 0, 0.25, 0.5, 0.75 and 1 and its room_size 0, 0.2 … 1, how loud the
	 *  reverberation is against the sound itself at wet 1, and how long its middle sounds (500 Hz) ring, in seconds */
	private static final double[] ROOMS = {0, 0.2, 0.4, 0.6, 0.8, 0.9, 1};
	private static final double[][] GAIN = {{1.251, 1.425, 1.642, 1.933, 2.389, 2.776, 3.554}, {1.400, 1.606, 1.867, 2.227, 2.810, 3.324, 4.388},
		{1.497, 1.726, 2.021, 2.437, 3.133, 3.766, 5.126}, {1.562, 1.809, 2.130, 2.589, 3.380, 4.122, 5.767}, {1.609, 1.868, 2.208, 2.702, 3.571, 4.406, 6.312}};
	private static final double[][] LENGTH = {{0.55, 0.64, 0.88, 1.26, 2.02, 2.88, 5.57}, {0.57, 0.70, 0.95, 1.33, 2.32, 3.45, 7.33},
		{0.59, 0.72, 0.98, 1.39, 2.40, 3.86, 8.59}, {0.59, 0.75, 1.00, 1.42, 2.53, 4.02, 9.23}, {0.60, 0.76, 1.01, 1.44, 2.63, 4.21, 9.56}};

	private static double between(double[][] table, double room, double damping) {
		double d = Math.max(0, Math.min(1, damping)) * 4, r = Math.max(0, Math.min(1, room));
		int y = Math.min(3, (int) d), x = 0;
		while (x < ROOMS.length - 2 && r > ROOMS[x + 1]) x++;
		double t = (r - ROOMS[x]) / (ROOMS[x + 1] - ROOMS[x]), u = d - y;
		return (table[y][x] * (1 - t) + table[y][x + 1] * t) * (1 - u) + (table[y + 1][x] * (1 - t) + table[y + 1][x + 1] * t) * u;
	}

	/** How much reverb has as much of the room against the sound itself (SoundFx: wet 0.8·r, dry √(1 − wet²)) */
	static double reverb(double wet, double dry, double room, double damping) {
		double w = Math.max(0, wet) * between(GAIN, room, damping);
		if (w <= 0) return 0;
		return Math.min(100, 100 * (w / Math.hypot(w, Math.max(0, dry))) / 0.8);
	}
	/** The reverbSize that rings as long (SoundFx.seconds the other way) */
	static double size(double room, double damping) {
		double x = (3.84770 - Math.sqrt(Math.max(0, 3.84770 * 3.84770 - 4 * 1.25744 * (Math.log(between(LENGTH, room, damping)) + 1.20397)))) / (2 * 1.25744);
		return Math.max(0, Math.min(100, 100 * x));
	}

	// ------------------------------------------------------------------------------------------------ as a script

	/** The bus and those it sends to, as far as Master */
	private static List<Bus> way(List<Bus> all, Bus b) {
		List<Bus> out = new ArrayList<>(List.of(b));
		for (Bus at = b; at != all.get(0) && out.size() <= all.size(); ) {
			String to = at.send;
			Bus next = all.stream().filter(x -> x.name.equals(to)).findFirst().orElse(all.get(0));
			if (out.contains(next)) break;
			out.add(next);
			at = next;
		}
		return out;
	}
	private static String num(double v) {
		String s = String.format(Locale.ROOT, "%.1f", v);
		return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
	}

	/** What the stack does as it opens, so that the channels are as the buses were: none for a project as Godot makes it */
	static List<String> opening(List<Bus> all) {
		List<String> out = new ArrayList<>();
		for (Bus b : all) {
			double gain = 1, muffle = 0, reverb = 0, size = 50;
			boolean mute = false;
			for (Bus w : way(all, b)) {
				gain *= Math.pow(10, (w.db + w.amplify) / 20);
				mute |= w.mute;
				muffle = Math.max(muffle, w.muffle);
				if (w.reverb > reverb) { reverb = w.reverb; size = w.size; }
			}
			String of = " of soundChannel " + GodotDraft.quote(b.name) + " to ";
			String volume = num(Math.min(100, 100 * gain));
			if (!volume.equals("100")) out.add("set the volume" + of + volume);
			if (mute) out.add("set the muted" + of + "true");
			if (!num(muffle).equals("0")) out.add("set the muffle" + of + num(muffle));
			if (!num(reverb).equals("0")) { out.add("set the reverbSize" + of + num(size)); out.add("set the reverb" + of + num(reverb)); }
			if (!b.others.isEmpty()) out.add("-- (the bus " + GodotDraft.quote(b.name) + " also had " + String.join(", ", b.others) + ": not in HyperZebra)");
		}
		if (!out.isEmpty()) out.add(0, "-- The buses of Godot's Audio panel (default_bus_layout.tres) as sound channels");
		return out;
	}
	/** Whether a sound on the bus sounds different from one played as it is */
	static boolean plain(List<Bus> all, String name) { return opening(all).stream().noneMatch(l -> l.startsWith("set ") && l.contains(" of soundChannel " + GodotDraft.quote(name) + " ")); }

	/** The script with the lines done first as the stack opens */
	static String opens(String script, List<String> lines) {
		if (lines.isEmpty()) return script;
		StringBuilder b = new StringBuilder();
		for (String l : lines) b.append("  ").append(l).append('\n');
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?mi)^on openStack[ \\t]*\\n").matcher(script);
		if (m.find()) return script.substring(0, m.end()) + b + script.substring(m.end());
		return (script.isBlank() ? "" : script.stripTrailing() + "\n\n") + "on openStack\n" + b + "  pass openStack\nend openStack";
	}

	/** The buses for the game's scripts (gdBusLoad): a line each, its name, volume, amplifiers, mute and the bus it sends to */
	static String property(List<Bus> all) {
		List<String> out = new ArrayList<>();
		for (Bus b : all) out.add(String.join("\t", b.name.replace('\t', ' '), GodotText.num(b.db), GodotText.num(b.amplify), Boolean.toString(b.mute), b.send.replace('\t', ' ')));
		return String.join("\n", out);
	}
}
