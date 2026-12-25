import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The made textures ("noise …", NoiseTexture) for Godot: pictures made at the export (3D-MODELER-SPEC-ja.md §7, §19.6), read by
 * HZTextures3D through stack/3d/noise.json. Those the stack names have their four maps each (colour, normal, occlusion,
 * roughness). Of a text a script puts together while the game runs ("noise rock scale 2, seed" &amp;&amp; n) the export knows what is
 * written and which parameters are not (GodotPresets3D.loosen, as for the shapes): it makes some seeds, the choices and steps
 * of the numbers of those, and the runtime takes the nearest. A colour set at run time comes out as in HyperZebra: every
 * picture is a mix of its colours, so what is kept is how much of each (weights) and what is no colour of it (rest).
 */
final class GodotNoise {
	private GodotNoise() {}

	static final String FOLDER = GodotExport.THREE_D + "noise/", TABLE = GodotExport.THREE_D + "noise.json";
	static final String[] MAPS = {"colour", "normal", "occlusion", "roughness"};

	/** The most pictures of one text before its seeds, the most seeds, and the bytes the pictures of one text and of all may take */
	private static final int COMBINATIONS = 12, SEEDS = 16, TEXT_BYTES = 4_000_000, ALL_BYTES = 40_000_000;

	private final Map<String, byte[]> files = new LinkedHashMap<>();
	/** {canonical text|map: picture}, and the pictures that take any colours: {canonical text: [weights, rest or ""]} */
	private final TreeMap<String, String> maps = new TreeMap<>();
	private final Map<String, String[]> tinted = new LinkedHashMap<>();
	/** the presets of which a text at run time may be shown by a picture that is only near it */
	final Set<String> atRunTime = new LinkedHashSet<>();
	private long bytes;

	/** The pictures and the table of a stack's made textures, texts: {text as written: its texture value} of those it names */
	static GodotNoise of(TreeMap<String, String> texts, GodotPresets3D.Used shapes) {
		GodotNoise n = new GodotNoise();
		for (String c : new TreeSet<>(texts.values())) {
			Recipe3D r = NoiseTexture.recipe(c.substring(6), null);
			if (r != null) for (int m = 0; m < MAPS.length; m++) n.map(r, m);
		}
		for (GodotPresets3D.Loose l : n.loose(shapes)) n.expand(l, shapes);
		if (n.maps.isEmpty() && n.tinted.isEmpty()) return n;
		StringBuilder b = new StringBuilder("{\n  \"texts\": {");
		entries(b, texts);
		b.append("\n  },\n  \"maps\": {");
		entries(b, n.maps);
		b.append("\n  },\n  \"tinted\": {");
		String c = "\n    ";
		for (Map.Entry<String, String[]> e : n.tinted.entrySet()) {
			b.append(c).append(GodotExport.Json.quote(e.getKey())).append(": [").append(GodotExport.Json.quote(e.getValue()[0])).append(", ")
				.append(GodotExport.Json.quote(e.getValue()[1])).append(']');
			c = ",\n    ";
		}
		b.append("\n  },\n  \"kinds\": {");
		c = "\n    ";
		for (String id : NoiseTexture.presets()) {
			b.append(c).append(GodotExport.Json.quote(id)).append(": ").append(GodotPresets3D.params(NoiseTexture.kind(id)));
			c = ",\n    ";
		}
		n.files.put(TABLE, b.append("\n  }\n}\n").toString().getBytes(StandardCharsets.UTF_8));
		return n;
	}

	Map<String, byte[]> files() { return files; }

	private static void entries(StringBuilder b, Map<String, String> of) {
		String c = "\n    ";
		for (Map.Entry<String, String> e : of.entrySet()) {
			b.append(c).append(GodotExport.Json.quote(e.getKey())).append(": ").append(GodotExport.Json.quote(e.getValue()));
			c = ",\n    ";
		}
	}

	// ------------------------------------------------------------------------------------------------ the pictures

	/** One map of a recipe (its colours are only in the colour map: the others are one picture for all of them) */
	private void map(Recipe3D r, int m) {
		String key = "noise " + r.canonical() + "|" + MAPS[m];
		if (!maps.containsKey(key)) maps.put(key, picture(m == NoiseTexture.COLOUR ? r : colours(r, null), m, MAPS[m]));
	}

	/** A recipe with its colours set: the i-th to all[i], black beyond; null: each its default */
	private static Recipe3D colours(Recipe3D r, String[] all) {
		Map<String, String> v = new LinkedHashMap<>();
		int i = 0;
		for (Recipe3D.Param p : r.kind.params) if (p.kind == Recipe3D.COLOUR) {
			v.put(p.name, all == null ? p.defaultText() : i < all.length ? all[i] : "0,0,0");
			i++;
		}
		return r.with(v, null);
	}

	private String picture(Recipe3D r, int m, String what) {
		String path = FOLDER + GodotTextWriter.hex(GodotTextWriter.sha256(("noise " + r.canonical()).getBytes(StandardCharsets.UTF_8)), 8) + "-" + what + ".png";
		if (!files.containsKey(path)) {
			int size = NoiseTexture.picture(r).size;
			java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			img.setRGB(0, 0, size, size, NoiseTexture.pixels(r, m), 0, size);
			java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
			try { javax.imageio.ImageIO.write(img, "png", png); } catch (IOException e) { throw new IllegalStateException(e); }
			files.put(path, png.toByteArray());
			bytes += png.size();
		}
		return "res://" + path;
	}

	/**
	 * A recipe's picture for any colours: weights, of which red, green and blue are how much of its first, second and third
	 * colour a pixel has (a fourth: what is left), and rest, what it has besides (no picture when it has nothing)
	 */
	private void tint(Recipe3D r) {
		String key = "noise " + colours(r, null).canonical();
		if (tinted.containsKey(key)) return;
		Recipe3D none = colours(r, new String[0]);
		boolean rest = false;
		for (int p : NoiseTexture.pixels(none, NoiseTexture.COLOUR)) if ((p & 0xffffff) != 0) { rest = true; break; }
		// (with something besides, the weights are measured without it: a constant colour is the same whatever the others are)
		tinted.put(key, new String[] {rest ? apart(r, none) : picture(colours(r, PRIMARY), NoiseTexture.COLOUR, "weights"), rest ? picture(none, NoiseTexture.COLOUR, "rest") : ""});
	}
	private static final String[] PRIMARY = {"255,0,0", "0,255,0", "0,0,255"};

	/** The weights of a picture with something besides its colours: that taken away */
	private String apart(Recipe3D r, Recipe3D none) {
		Recipe3D of = colours(r, PRIMARY);
		String path = FOLDER + GodotTextWriter.hex(GodotTextWriter.sha256(("noise " + of.canonical()).getBytes(StandardCharsets.UTF_8)), 8) + "-weights.png";
		if (files.containsKey(path)) return "res://" + path;
		int[] a = NoiseTexture.pixels(of, NoiseTexture.COLOUR), z = NoiseTexture.pixels(none, NoiseTexture.COLOUR), w = new int[a.length];
		for (int i = 0; i < a.length; i++) {
			int v = 0xff;
			for (int s = 16; s >= 0; s -= 8) v = v << 8 | Math.max(0, (a[i] >> s & 255) - (z[i] >> s & 255));
			w[i] = v;
		}
		int size = NoiseTexture.picture(of).size;
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, size, size, w, 0, size);
		java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
		try { javax.imageio.ImageIO.write(img, "png", png); } catch (IOException e) { throw new IllegalStateException(e); }
		files.put(path, png.toByteArray());
		bytes += png.size();
		return "res://" + path;
	}

	// ------------------------------------------------------------------------------------------------ texts put together at run time

	private static final Pattern NOISE = Pattern.compile("(?i)\"\\s*noise(?:\\s[^\"\\n]*)?\"\\s*&");

	/** The texts the scripts put together: "noise rock scale 2, seed" && n, "noise" && kind && "scale 3" */
	private List<GodotPresets3D.Loose> loose(GodotPresets3D.Used u) {
		List<GodotPresets3D.Loose> out = new ArrayList<>();
		for (String text : u.texts) {
			Matcher m = NOISE.matcher(text);
			int at = 0;
			while (m.find(at)) {
				int[] end = {0};
				String t = GodotPresets3D.template(text, m.start(), end).strip().substring(5);
				at = Math.max(m.end(), end[0]);
				if (t.isBlank() || !Character.isWhitespace(t.charAt(0))) continue;
				t = t.strip();
				if (t.charAt(0) != GodotPresets3D.OPEN) { one(t, u, out); continue; }
				// (the preset too is a value: those the stack has in quotes, alone, in a list or with their parameters)
				Set<String> named = new LinkedHashSet<>();
				for (String l : u.literals) {
					List<String> problems = new ArrayList<>();
					if (NoiseTexture.recipe(l, problems) != null && problems.isEmpty()) named.add(l.trim());
					else for (String w : l.split(",")) if (NoiseTexture.kind(w.trim().toLowerCase(Locale.ROOT)) != null) named.add(w.trim());
				}
				if (named.isEmpty()) atRunTime.add("…");
				String rest = t.substring(1);
				for (String n : named) one(n + (rest.isBlank() ? "" : (n.contains(" ") && !rest.strip().startsWith(",") ? ", " : " ") + rest.strip()), u, out);
			}
		}
		return out;
	}

	private void one(String t, GodotPresets3D.Used u, List<GodotPresets3D.Loose> out) {
		String id = Recipe3D.idOf(t.replace(GodotPresets3D.OPEN, ' '));
		Recipe3D.Kind k = NoiseTexture.kind(id);
		if (k == null) return;
		String rest = t.substring(id.length()).replaceFirst("^@\\d+", "");
		if (rest.isBlank()) { out.add(new GodotPresets3D.Loose(Recipe3D.defaults(k), Set.of())); return; }
		if (GodotPresets3D.loosen(k, k.version, rest, NoiseTexture::recipe, u.literals, out)) atRunTime.add(id);
	}

	/** The pictures of one text: every choice of its open choices, steps of its open numbers, some seeds where they matter */
	private void expand(GodotPresets3D.Loose l, GodotPresets3D.Used u) {
		Recipe3D.Kind k = l.written().kind;
		// (the maps the stack's scripts speak of; the colours are always needed)
		List<Integer> kinds = new ArrayList<>(List.of(NoiseTexture.COLOUR));
		if (u.words.contains("normaltexture")) kinds.add(NoiseTexture.NORMAL);
		if (u.words.contains("occlusiontexture")) kinds.add(NoiseTexture.OCCLUSION);
		if (u.words.contains("roughnesstexture")) kinds.add(NoiseTexture.ROUGHNESS);
		boolean tints = false;
		List<Recipe3D> pictures = new ArrayList<>(List.of(l.written())), single = new ArrayList<>(pictures);
		for (Recipe3D.Param p : k.params) {
			if (!l.open().contains(p.name)) continue;
			if (p.kind == Recipe3D.COLOUR) { tints = true; continue; }
			if (p.name.equals("size")) continue; // (the same picture, finer)
			if (p.name.equals("bump") && kinds.size() == 1) continue;
			Set<String> values = new LinkedHashSet<>();
			if (p.kind == Recipe3D.CHOICE) values.addAll(List.of(p.choices));
			else {
				atRunTime.add(k.id);
				for (float v : new float[] {p.def, p.min, p.max, (p.min + p.def) / 2, (p.def + p.max) / 2}) values.add(p.fit(Recipe3D.num(v)));
			}
			List<Recipe3D> next = new ArrayList<>();
			for (Recipe3D r : pictures) for (String v : values) next.add(r.with(Map.of(p.name, v), null));
			pictures = next;
			for (String v : values) single.add(l.written().with(Map.of(p.name, v), null));
		}
		if (pictures.size() > COMBINATIONS) { pictures = single; atRunTime.add(k.id); } // (too many together: each on its own)
		boolean seeds = l.open().contains("seed") && seeded(l.written());
		if (seeds) atRunTime.add(k.id);
		long from = bytes;
		for (int s = 1; s <= (seeds ? SEEDS : 1); s++) for (Recipe3D r : pictures) {
			if (bytes - from > TEXT_BYTES || bytes > ALL_BYTES) { atRunTime.add(k.id); return; }
			Recipe3D q = l.open().contains("seed") ? r.with(null, (long) s) : r;
			for (int m : kinds) if (m != NoiseTexture.COLOUR || !tints) map(q, m);
			if (tints) tint(q);
		}
	}

	/** Whether a recipe's seed changes its picture (stripes, squares and dots have none) */
	private static boolean seeded(Recipe3D r) {
		return !java.util.Arrays.equals(NoiseTexture.pixels(r, NoiseTexture.COLOUR), NoiseTexture.pixels(r.with(null, r.seed + 1), NoiseTexture.COLOUR));
	}
}
