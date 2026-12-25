import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The shape presets at version 2 (3D-MODELER-SPEC-ja.md §19) for Godot. The runtime makes version 1's shapes itself; the
 * sculpted ones (Sculpt3D and its makers) are made here at the export and put in the project ready to draw: one file a recipe,
 * stack/3d/presets/&lt;the recipe's hash&gt;.json, which HZPresets3D.made reads when it is asked for that recipe.
 * <p>
 * Of a recipe a script puts together while the game runs ("seed" &amp;&amp; i &amp; ", height" &amp;&amp; h) the export knows what is written and
 * which parameters are not (Loose). It bakes each choice and some seeds and steps of numbers of those (expand), and index.json
 * says how the runtime brings a baked shape to any other size (SCALE: exactly) and colour (tints), so it takes the nearest
 * one. Only what is too far from all of them is version 1's shape.
 * <p>
 * A file is {"recipe": its canonical text, "size": bytes, "data": Base64 of the gzipped bytes}, the bytes one Godot
 * Dictionary as var_to_bytes writes it (bytes_to_var reads the packed arrays at once; JSON, so the export presets of projects
 * written before take it along).
 */
final class GodotPresets3D {
	private GodotPresets3D() {}

	static final String FOLDER = GodotExport.THREE_D + "presets/";

	/** Where a recipe's file is */
	static String path(Recipe3D r) {
		return FOLDER + GodotTextWriter.hex(GodotTextWriter.sha256(r.canonical().getBytes(StandardCharsets.UTF_8)), 8) + ".json";
	}

	/** Whether the runtime needs a recipe's shape made at the export */
	static boolean baked(Recipe3D r) { return r.version >= 2; }

	/** A recipe's file */
	static String file(Recipe3D r) {
		byte[] raw = bytes(dict(Presets3D.made(r), larger(r)));
		ByteArrayOutputStream z = new ByteArrayOutputStream();
		try (java.util.zip.GZIPOutputStream g = new java.util.zip.GZIPOutputStream(z)) { g.write(raw); }
		catch (IOException e) { throw new IllegalStateException(e); }
		return "{\"recipe\": " + GodotExport.Json.quote(r.canonical()) + ", \"size\": " + raw.length + ", \"data\": \""
			+ Base64.getEncoder().encodeToString(z.toByteArray()) + "\"}\n";
	}

	/** The same thing of another size (SCALE), or null when the preset has none: which texture places are in metres (metres) */
	private static Presets3D.Made larger(Recipe3D r) {
		String n = SCALE.get(r.kind.id);
		if (n == null) return null;
		float now = r.number(n);
		return Presets3D.made(r.with(Map.of(n, Recipe3D.num(now * 1.25f <= r.kind.param(n).max ? now * 1.25f : now * 0.8f)), null));
	}

	/** The runs of vertices [from, to, …] whose texture places go with the size, by the same mesh of another size */
	private static int[] metres(Render3DScene.Mesh m, Render3DScene.Mesh o) {
		if (o == null || o.uvs.length != m.uvs.length) return new int[0];
		float a = 0, b = 0;
		for (int i = 0; i < m.positions.length; i++) { a = Math.max(a, Math.abs(m.positions[i])); b = Math.max(b, Math.abs(o.positions[i])); }
		float by = a == 0 ? 1 : b / a;
		List<Integer> runs = new ArrayList<>();
		int from = -1, n = m.uvs.length / 2;
		for (int v = 0; v <= n; v++) {
			boolean grows = false;
			if (v < n) {
				float x = m.uvs[v * 2], y = m.uvs[v * 2 + 1];
				grows = Math.abs(x * by - o.uvs[v * 2]) + Math.abs(y * by - o.uvs[v * 2 + 1]) < 0.02f * (Math.abs(x) + Math.abs(y));
			}
			if (grows && from < 0) from = v;
			if (!grows && from >= 0) { runs.add(from); runs.add(v); from = -1; }
		}
		return runs.stream().mapToInt(Integer::intValue).toArray();
	}

	// ------------------------------------------------------------------------------------------------ the recipes a stack uses

	/** The parameter that only makes a preset larger: every length of what it makes goes with it (GodotInteropTest.sculpted checks) */
	static final Map<String, String> SCALE = new LinkedHashMap<>();
	static {
		for (String id : "plate coin".split(" ")) SCALE.put("prop/" + id, "radius");
		SCALE.put("prop/sword", "length");
		SCALE.put("prop/flowerpot", "size");
		for (String id : "tree flower mushroom".split(" ")) SCALE.put("nature/" + id, "height");
		for (String id : "bush cloud".split(" ")) SCALE.put("nature/" + id, "size");
		SCALE.put("vehicle/bicycle", "size");
		SCALE.put("vehicle/rocket", "height");
		for (String id : "car boat plane helicopter".split(" ")) SCALE.put("vehicle/" + id, "length");
		SCALE.put("figure/human", "height");
		SCALE.put("figure/fish", "length");
		for (String id : "quadruped dog cat horse cow deer sheep pig rabbit bear bird".split(" ")) SCALE.put("figure/" + id, "size");
	}

	/** Whether a parameter's value is not in the made shape: the node's own (an outline), or the preset's material (a vehicle's paint) */
	static boolean apart(Recipe3D.Kind k, Recipe3D.Param p) {
		return p.name.equals("outline") || p.name.equals("color") && k.id.startsWith("vehicle/") && !k.id.equals("vehicle/train");
	}

	/** A recipe a script puts together: what is written of it, and the names of the parameters it sets as it runs ("seed" too) */
	record Loose(Recipe3D written, Set<String> open) {}

	/** The version-2 recipes of a stack, by canonical text, and the presets whose recipes are put together at run time */
	static final class Used {
		final Map<String, Recipe3D> recipes = new LinkedHashMap<>();
		/** the presets of which a value at run time may be shown by a shape that is only near it */
		final Set<String> atRunTime = new LinkedHashSet<>();
		/** the files, by path (index.json too) */
		final Map<String, String> files = new LinkedHashMap<>();
		private final List<Loose> loose = new ArrayList<>();
		/** the stack's scripts and texts, what they have in quotes, and every word of them in lower case */
		final List<String> texts = new ArrayList<>();
		final Set<String> literals = new LinkedHashSet<>(), words = new java.util.HashSet<>();
		private final Set<String> openIds = new LinkedHashSet<>();
		private boolean seedSet;

		private boolean add(String text) {
			if (Presets3D.info(Recipe3D.idOf(text)) == null) return false;
			List<String> problems = new ArrayList<>();
			Recipe3D r = Presets3D.recipe(text, problems);
			if (r != null && baked(r)) recipes.putIfAbsent(r.canonical(), r);
			return problems.isEmpty();
		}
	}

	/** The shapes a stack needs, each with its file, and the index the runtime finds the nearest in */
	static Used used(StackText.Node root) {
		Used u = new Used();
		List<String> texts = u.texts;
		gather(root, u, texts);
		for (String t : texts) {
			Matcher m = LITERAL.matcher(t);
			while (m.find()) u.literals.add(m.group(1).trim());
			for (String w : t.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) u.words.add(w);
			u.seedSet |= SEED_SET.matcher(t).find();
		}
		for (String t : texts) literals(t, u);
		if (u.seedSet) for (Recipe3D r : List.copyOf(u.recipes.values())) u.loose.add(new Loose(r, Set.of("seed")));
		for (Recipe3D r : u.recipes.values()) u.files.put(path(r), file(r));
		Map<String, Integer> bytes = new java.util.HashMap<>();
		for (Loose l : u.loose) expand(l, u, bytes);
		if (!u.recipes.isEmpty()) u.files.put(FOLDER + "index.json", index(u));
		return u;
	}

	private static final Pattern LITERAL = Pattern.compile("\"([^\"\\n]*)\""), WITH = Pattern.compile("(?i)\\G\\s*with\\b\\s*"),
		JOINED = Pattern.compile("\\G\\s*&"), SEED_SET = Pattern.compile("(?i)\\bset\\s+(the\\s+)?seed\\s+of\\b"),
		ENDS = Pattern.compile("(?i)\\G(at|into|in|on|under|before|after|then|count)\\b");

	/** What a stack's nodes, scripts and texts name: a node's saved recipe now, the scripts and texts to read */
	private static void gather(StackText.Node n, Used into, List<String> texts) {
		for (String[] a : n.attrs) into.add(StackText.unescape(a[1]));
		for (StackText.Node k : n.elements()) {
			if (!k.hasElements() && (k.tag.equals("script") || k.tag.equals("text"))) texts.add(StackText.unescape(k.leaf()));
			gather(k, into, texts);
		}
	}

	/** Recipes in quotes, presets "with" parameters, lists of presets, and those joined to a value (Loose) */
	private static void literals(String text, Used into) {
		Matcher m = LITERAL.matcher(text);
		int at = 0;
		while (m.find(at)) {
			at = m.end();
			String s = m.group(1);
			for (String one : s.split(",")) // ("figure/bear,prop/chest,figure/rabbit": a list to take one of)
				if (one.contains("/") && Presets3D.info(one.trim()) != null && s.contains(",")) into.add(one);
			Presets3D.Info i = Presets3D.info(Recipe3D.idOf(s));
			boolean joined = JOINED.matcher(text).find(at);
			if (i == null && s.endsWith("/") && joined) { // ("figure/" & tKind: those whose names the stack has)
				boolean any = false, known = false;
				for (Presets3D.Info k : Presets3D.list()) if (k.kind.version >= 2 && k.id.startsWith(s.trim().toLowerCase(Locale.ROOT))) {
					any = true;
					if (into.words.contains(k.id.substring(k.id.indexOf('/') + 1))) { into.add(k.id); known = true; }
				}
				if (any && !known) into.atRunTime.add(s + "…");
			}
			if (i == null || i.kind.version < 2) continue;
			Matcher w = WITH.matcher(text);
			boolean with = !joined && w.find(at);
			if (!with && !joined) { into.add(s); continue; }
			// create model3D … from preset "figure/human" with "height" && h & ", hat cap"
			int[] end = {0};
			String t = joined ? template(text, m.start(), end) : s.trim() + " " + template(text, w.end(), end);
			if (t.indexOf(OPEN) < 0) into.add(t);
			else loosen(i, t.strip().substring(Recipe3D.idOf(t).length()), into); // (not trim: it takes OPEN too)
			at = Math.max(at, end[0]);
		}
	}

	static final char OPEN = '\1';

	/** An expression's text with OPEN where a value of the running script goes, up to where the expression ends */
	static String template(String t, int from, int[] end) {
		StringBuilder b = new StringBuilder();
		int depth = 0, i = from;
		for (; i < t.length(); i++) {
			char c = t.charAt(i);
			if (c == '"') {
				int e = t.indexOf('"', i + 1);
				if (e < 0) break;
				b.append(t, i + 1, e);
				i = e;
			} else if (c == '&') { if (i + 1 < t.length() && t.charAt(i + 1) == '&') { b.append(' '); i++; } }
			else if (c == '(') depth++;
			else if (c == ')') { if (--depth < 0) break; }
			else if (c == '\n' || c == ',' && depth == 0) break;
			else if (c == '-' && t.startsWith("--", i)) break;
			else if (c == '\u00ac' || c == '\\') { int e = t.indexOf('\n', i); if (e < 0) break; i = e; }
			else if (!Character.isWhitespace(c)) {
				if (depth == 0 && ENDS.matcher(t).find(i)) break;
				if (b.length() == 0 || b.charAt(b.length() - 1) != OPEN) b.append(OPEN);
				while (i + 1 < t.length() && (Character.isLetterOrDigit(t.charAt(i + 1)) || t.charAt(i + 1) == '_' || t.charAt(i + 1) == '.')) i++;
			}
		}
		end[0] = i;
		return b.toString();
	}

	/** A shape recipe's parameters with some OPEN (version 1's shapes are the runtime's own) */
	private static void loosen(Presets3D.Info i, String rest, Used into) {
		int version = i.kind.version;
		Matcher v = Pattern.compile("^@(\\d+)").matcher(rest);
		if (v.find()) {
			if (v.group(1).equals("1")) return;
			rest = rest.substring(v.end());
		}
		if (loosen(i.kind, version, rest, Presets3D::recipe, into.literals, into.loose)) into.atRunTime.add(i.id);
	}

	/**
	 * A recipe's parameters with some OPEN: what is written of it, and with each list of parameters the stack has (literals) for a
	 * piece all open, added to out. True when a piece is all open and the stack has no list for it
	 */
	static boolean loosen(Recipe3D.Kind kind, int version, String rest, java.util.function.BiFunction<String, List<String>, Recipe3D> read, Set<String> literals, List<Loose> out) {
		Set<String> open = new LinkedHashSet<>();
		StringBuilder written = new StringBuilder();
		boolean whole = false;
		// (the pieces: a name and its value, up to the next name; "fur 1,2,3, second" && c)
		Matcher m = Pattern.compile("(?i)(?:^|[\\s,]|" + OPEN + ")(" + names(kind) + ")(?=[\\s," + OPEN + "]|$)").matcher(rest);
		int from = 0;
		String name = null;
		while (true) {
			boolean more = m.find();
			String value = rest.substring(from, more ? m.start(1) : rest.length()).replaceAll("^[\\s,]+|[\\s,]+$", "");
			if (value.indexOf(OPEN) >= 0) {
				String bare = value.replaceAll("[\\s," + OPEN + "]", "");
				if (name != null) {
					// ("style toon," && look: the value is written, and a list follows)
					Matcher list = Pattern.compile("^([^" + OPEN + "]*[^\\s," + OPEN + "])\\s*,\\s*" + OPEN + "$").matcher(value);
					Recipe3D.Param p = kind.param(name);
					if (list.find() && p != null && p.kind != Recipe3D.COLOUR) { written.append(", ").append(name).append(' ').append(list.group(1)); whole = true; }
					else open.add(name);
				} else if (bare.isEmpty()) whole = true;
			} else if (name != null) written.append(name.equals("seed") ? " " : ", ").append(name).append(' ').append(value);
			if (!more) break;
			name = m.group(1).toLowerCase(Locale.ROOT);
			from = m.end(1);
		}
		String all = kind.id + "@" + version + " ", w = written.toString().replaceAll("^[\\s,]+", "");
		Matcher seed = Pattern.compile(" seed -?\\d+").matcher(w); // (the seed is read at the end)
		String tail = seed.find() ? seed.group() : "";
		w = w.replace(tail, "");
		List<String> lists = new ArrayList<>();
		lists.add("");
		if (whole) for (String l : literals) {
			String first = l.split("[\\s,]", 2)[0];
			if (first.isEmpty() || !first.equalsIgnoreCase("seed") && kind.param(first) == null) continue;
			List<String> problems = new ArrayList<>();
			if (read.apply(all + l, problems) != null && problems.isEmpty() && l.contains(" ")) lists.add(l);
		}
		for (String l : lists) {
			Recipe3D r = read.apply(all + w + (l.isEmpty() || w.isEmpty() ? "" : ", ") + l + tail, null);
			Set<String> o = new LinkedHashSet<>(open);
			Recipe3D d = Recipe3D.defaults(kind);
			// (a list's colours are put on at run time: one shape for them all)
			java.util.HashMap<String, String> back = new java.util.HashMap<>();
			if (!l.isEmpty()) for (Recipe3D.Param p : kind.params)
				if (p.kind == Recipe3D.COLOUR && !r.text(p.name).equals(d.text(p.name))) { o.add(p.name); back.put(p.name, d.text(p.name)); }
			out.add(new Loose(r.with(back, null), o));
		}
		return whole && lists.size() == 1;
	}

	/** A kind's parameters as the runtime's tables have them (HZPresets3D.params_of) */
	static String params(Recipe3D.Kind k) {
		StringBuilder b = new StringBuilder("[");
		for (Recipe3D.Param p : k.params) {
			b.append(b.length() == 1 ? "" : ", ").append("{\"name\": ").append(GodotExport.Json.quote(p.name)).append(", \"kind\": ").append(p.kind)
				.append(", \"min\": ").append(GodotShading3D.num(p.min)).append(", \"max\": ").append(GodotShading3D.num(p.max))
				.append(", \"def\": ").append(GodotShading3D.num(p.def));
			if (p.choices != null) {
				b.append(", \"choices\": [");
				for (int c = 0; c < p.choices.length; c++) b.append(c == 0 ? "" : ", ").append(GodotExport.Json.quote(p.choices[c]));
				b.append(']');
			}
			if (p.kind == Recipe3D.COLOUR) b.append(", \"colour\": ").append(p.defColour);
			if (p.defaultValue != null) b.append(", \"default\": ").append(GodotExport.Json.quote(p.defaultValue));
			b.append('}');
		}
		return b.append(']').toString();
	}

	private static String names(Recipe3D.Kind k) {
		StringBuilder b = new StringBuilder("seed");
		for (Recipe3D.Param p : k.params) b.append('|').append(Pattern.quote(p.name));
		return b.toString();
	}

	/** The most shapes of one loose recipe before its seeds, the most seeds, and the bytes a preset's seeds and its shapes in all may take */
	private static final int COMBINATIONS = 48, SEEDS = 16, SEED_BYTES = 1_500_000, SHAPE_BYTES = 8_000_000;

	/** Bakes a loose recipe's shapes: every choice of its open choices, steps of its open numbers, some seeds where they matter */
	private static void expand(Loose l, Used u, Map<String, Integer> bytes) {
		Recipe3D.Kind k = l.written.kind;
		u.openIds.add(k.id);
		List<List<Map<String, String>>> ways = new ArrayList<>();
		long product = 1;
		for (String n : l.open) {
			Recipe3D.Param p = k.param(n);
			if (p == null || p.kind == Recipe3D.COLOUR || apart(k, p) || p.name.equals(SCALE.get(k.id))) continue;
			List<Map<String, String>> way = new ArrayList<>();
			Set<String> values = new LinkedHashSet<>();
			if (p.kind == Recipe3D.CHOICE) {
				for (String c : p.choices) if (!(p.name.equals("style") && c.equals("toon"))) values.add(c); // (toon is smooth's shape)
			} else if (p.kind == Recipe3D.BOOLEAN) values.addAll(List.of("true", "false"));
			else {
				u.atRunTime.add(k.id);
				for (float v : new float[] {p.def, p.min, p.max, (p.min + p.def) / 2, (p.def + p.max) / 2}) values.add(p.fit(Recipe3D.num(v)));
			}
			for (String v : values) way.add(Map.of(p.name, v));
			ways.add(way);
			product *= way.size();
		}
		List<Recipe3D> shapes = new ArrayList<>(List.of(l.written));
		if (product <= COMBINATIONS) {
			for (List<Map<String, String>> way : ways) {
				List<Recipe3D> next = new ArrayList<>();
				for (Recipe3D r : shapes) for (Map<String, String> v : way) next.add(r.with(v, null));
				shapes = next;
			}
		} else { // (too many together: each on its own)
			u.atRunTime.add(k.id);
			for (List<Map<String, String>> way : ways) for (Map<String, String> v : way) shapes.add(l.written.with(v, null));
		}
		boolean seeds = false;
		if (l.open.contains("seed")) for (Recipe3D r : shapes) seeds |= seeded(r);
		if (seeds) u.atRunTime.add(k.id);
		for (int s = 1; s <= (seeds ? SEEDS : 1); s++) {
			if (s > 1 && bytes.getOrDefault(k.id, 0) * (s / (double) (s - 1)) > SEED_BYTES) break;
			for (Recipe3D r : shapes) {
				Recipe3D q = l.open.contains("seed") ? r.with(null, (long) s) : r;
				if (u.recipes.containsKey(q.canonical())) continue;
				if (bytes.getOrDefault(k.id, 0) > SHAPE_BYTES) { u.atRunTime.add(k.id); return; }
				String f = file(q);
				u.recipes.put(q.canonical(), q);
				u.files.put(path(q), f);
				bytes.merge(k.id, f.length(), Integer::sum);
			}
		}
	}

	/** Whether a recipe's seed changes its shape */
	static boolean seeded(Recipe3D r) {
		Presets3D.Made a = Presets3D.made(r), b = Presets3D.made(r.with(null, r.seed + 1));
		if (!same(a.mesh, b.mesh) || a.parts.size() != b.parts.size() || !a.slotLooks.equals(b.slotLooks)) return true;
		for (int i = 0; i < a.parts.size(); i++) if (!same(a.parts.get(i).mesh, b.parts.get(i).mesh)) return true;
		return false;
	}
	private static boolean same(Render3DScene.Mesh a, Render3DScene.Mesh b) {
		if (a == null || b == null) return a == b;
		return java.util.Arrays.equals(a.positions, b.positions) && java.util.Arrays.equals(a.indices, b.indices) && java.util.Arrays.equals(a.triangleSlots, b.triangleSlots);
	}

	/**
	 * What the runtime finds the nearest shape in: {preset: {"scale": its size's name or "", "apart": [names not in the shape],
	 * "shapes": [{"recipe": canonical text, "seeded": whether its seed matters, "tints": [[slot (-1 the model's own look),
	 * {colour parameter: [r, g, b]}], …]}]}}, a tint how much of a parameter's red, green and blue is in the slot's colour
	 */
	private static String index(Used u) {
		Map<String, List<Recipe3D>> by = new LinkedHashMap<>();
		for (Recipe3D r : u.recipes.values()) by.computeIfAbsent(r.kind.id, x -> new ArrayList<>()).add(r);
		StringBuilder b = new StringBuilder("{");
		String sep = "\n";
		for (Map.Entry<String, List<Recipe3D>> e : by.entrySet()) {
			Recipe3D.Kind k = e.getValue().get(0).kind;
			b.append(sep).append("  ").append(GodotExport.Json.quote(e.getKey())).append(": {\"scale\": ").append(GodotExport.Json.quote(SCALE.getOrDefault(k.id, "")))
				.append(", \"apart\": [");
			String c = "";
			for (Recipe3D.Param p : k.params) if (apart(k, p)) { b.append(c).append(GodotExport.Json.quote(p.name)); c = ", "; }
			b.append("], \"shapes\": [");
			c = "\n";
			for (Recipe3D r : e.getValue()) {
				b.append(c).append("    {\"recipe\": ").append(GodotExport.Json.quote(r.canonical())).append(", \"seeded\": ").append(seeded(r))
					.append(", \"tints\": ").append(u.openIds.contains(k.id) ? tints(r) : "[]").append('}');
				c = ",\n";
			}
			b.append("]}");
			sep = ",\n";
		}
		return b.append("\n}\n").toString();
	}

	private static List<String> slots(Recipe3D r) {
		Presets3D.Made m = Presets3D.made(r);
		List<String> l = new ArrayList<>();
		l.add(m.ownLook == null ? "" : m.ownLook);
		l.addAll(m.slotLooks);
		return l;
	}

	/** A look's colour ("fur 160,112,60"), or null for a look with none */
	private static int[] rgb(String look) {
		String[] c = look.substring(look.lastIndexOf(' ') + 1).split(",");
		return look.indexOf(' ') < 0 || c.length != 3 ? null : new int[] {Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2])};
	}

	/** Two colours far apart that no other slot has (slots of one look are one slot) */
	private static final String LOW = "23,29,37", HIGH = "223,229,237";

	/** How each slot's colour goes with the recipe's colour parameters (they are mixed and shaded: so much of each, measured) */
	private static String tints(Recipe3D r) {
		List<String> now = slots(r);
		List<Map<String, float[]>> of = new ArrayList<>();
		for (int i = 0; i < now.size(); i++) of.add(new LinkedHashMap<>());
		for (Recipe3D.Param p : r.kind.params) {
			if (p.kind != Recipe3D.COLOUR) continue;
			List<String> low = slots(r.with(Map.of(p.name, LOW), null)), high = slots(r.with(Map.of(p.name, HIGH), null));
			if (low.size() != now.size() || high.size() != now.size()) continue;
			for (int i = 0; i < now.size(); i++) {
				int[] a = rgb(low.get(i)), z = rgb(high.get(i));
				if (a == null || z == null || java.util.Arrays.equals(a, z)) continue;
				of.get(i).put(p.name, new float[] {(z[0] - a[0]) / 200f, (z[1] - a[1]) / 200f, (z[2] - a[2]) / 200f});
			}
		}
		StringBuilder b = new StringBuilder("[");
		for (int i = 0; i < now.size(); i++) {
			if (of.get(i).isEmpty()) continue;
			b.append(b.length() > 1 ? ", [" : "[").append(i - 1).append(", {");
			String c = "";
			for (Map.Entry<String, float[]> e : of.get(i).entrySet()) {
				b.append(c).append(GodotExport.Json.quote(e.getKey())).append(": [").append(Recipe3D.num(e.getValue()[0])).append(", ")
					.append(Recipe3D.num(e.getValue()[1])).append(", ").append(Recipe3D.num(e.getValue()[2])).append(']');
				c = ", ";
			}
			b.append("}]");
		}
		return b.append(']').toString();
	}

	/** The material presets a made model takes: its own, its other slots', its parts' */
	static void looks(Recipe3D r, Set<String> out) {
		Presets3D.Made m = Presets3D.made(r);
		out.add(Presets3D.materialFor(r));
		out.addAll(m.slotLooks);
		for (Presets3D.Part p : m.parts) { if (p.light <= 0) out.add(p.material); out.addAll(p.slotLooks); }
	}

	// ------------------------------------------------------------------------------------------------ a made model as Godot's values

	/** A Vector3 (three floats), a Quaternion (four), a Transform3D (a column-major matrix) */
	private record Vec(float... v) {}
	/** A PackedVector2Array or PackedVector3Array */
	private record Vecs(int width, float[] v) {}

	private static Map<String, Object> dict(Presets3D.Made m, Presets3D.Made larger) {
		if (m.texture != null || m.heights != null || m.rooms != null) throw new IllegalStateException("a ground or a dungeon is not baked");
		Map<String, Object> d = new LinkedHashMap<>();
		d.put("mesh", mesh(m.mesh, larger == null ? null : larger.mesh));
		d.put("slots", m.slotLooks.toArray(new String[0]));
		d.put("own", m.ownLook);
		d.put("flat", m.flat);
		List<Object> parts = new ArrayList<>();
		for (Presets3D.Part p : m.parts) {
			Map<String, Object> q = new LinkedHashMap<>();
			q.put("key", p.key);
			q.put("name", p.name);
			q.put("number", p.number);
			q.put("under", p.under == null ? "" : p.under);
			q.put("position", new Vec(p.position));
			q.put("rotation", new Vec(p.rotation));
			Presets3D.Part o = larger == null ? null : larger.part(p.key);
			q.put("mesh", mesh(p.mesh, o == null ? null : o.mesh));
			q.put("material", p.material);
			q.put("hinge", p.hinge);
			q.put("hinge_axis", new Vec(p.hingeAxis));
			q.put("hinge_angle", p.hingeAngle);
			q.put("light", p.light);
			q.put("slots", p.slotLooks.toArray(new String[0]));
			q.put("board", p.board == null ? null : new float[] {p.board[0], p.board[1]});
			q.put("spin", p.spinAxis == 0 ? "" : String.valueOf(p.spinAxis));
			parts.add(q);
		}
		d.put("parts", parts);
		if (m.rig != null) d.put("rig", rig(m));
		return d;
	}

	private static Map<String, Object> mesh(Render3DScene.Mesh m, Render3DScene.Mesh larger) {
		if (m == null) return null;
		Map<String, Object> d = new LinkedHashMap<>();
		d.put("p", new Vecs(3, m.positions));
		d.put("n", new Vecs(3, m.normals));
		d.put("uv", new Vecs(2, m.uvs));
		d.put("idx", m.indices);
		boolean any = false;
		if (m.triangleSlots != null) for (int s : m.triangleSlots) any |= s != 0;
		d.put("tslot", any ? m.triangleSlots : new int[0]);
		d.put("metres", metres(m, larger));
		return d;
	}

	/**
	 * A figure's skeleton and what moves on it: the bones' places and turns at rest, the body as it was carved with each bone's
	 * inverse bind (Figure3D.Body.carved: the arms held out), four bones and weights a vertex, where held things go, the morph
	 * targets' moved vertices, and each clip's keys
	 */
	private static Map<String, Object> rig(Presets3D.Made m) {
		GltfAnimation a = m.rig;
		GltfAnimation.Piece piece = a.pieces.get(0);
		GltfAnimation.Skin skin = a.skins.get(0);
		int bones = m.bones.size(), n = piece.count;
		if (a.pieces.size() != 1 || piece.influences != 4) throw new IllegalStateException("a figure is one piece with four bones a vertex");
		Map<String, Object> d = new LinkedHashMap<>();
		int[] parents = new int[bones];
		float[] at = new float[bones * 3];
		List<Object> binds = new ArrayList<>(), rests = new ArrayList<>();
		for (int i = 0; i < bones; i++) {
			parents[i] = m.skeleton.parents.get(i);
			System.arraycopy(m.skeleton.at.get(i), 0, at, i * 3, 3);
			binds.add(new Vec(skin.inverseBind[i]));
			rests.add(new Vec(a.nodes.get(i + 1).r));
		}
		d.put("bones", m.bones.toArray(new String[0]));
		d.put("parents", parents);
		d.put("at", new Vecs(3, at));
		d.put("binds", binds);
		d.put("rests", rests);
		d.put("p", new Vecs(3, piece.pos));
		d.put("n", new Vecs(3, piece.nrm));
		d.put("joints", piece.joints);
		d.put("weights", piece.jointWeights);
		d.put("hands", m.handPoses == null ? new String[0] : m.handPoses.toArray(new String[0]));
		// where a held thing goes at a bone, in the bone's space (attach3D: the grip of a hand, the back of an animal)
		Map<String, Object> sockets = new LinkedHashMap<>();
		if (m.sockets != null) for (Map.Entry<String, float[]> e : m.sockets.entrySet()) sockets.put(e.getKey(), new Vec(e.getValue()));
		d.put("sockets", sockets);
		// how fast a clip's steps carry it (play animation "walk speed 1.4")
		d.put("paces", m.paces == null ? new LinkedHashMap<String, Object>() : new LinkedHashMap<String, Object>(m.paces));
		d.put("morphs", m.morphs.toArray(new String[0]));
		List<Object> moves = new ArrayList<>();
		for (float[] dp : piece.dPos) {
			int c = 0;
			for (int v = 0; v < n; v++) if (dp[v * 3] != 0 || dp[v * 3 + 1] != 0 || dp[v * 3 + 2] != 0) c++;
			int[] which = new int[c];
			float[] by = new float[c * 3];
			c = 0;
			for (int v = 0; v < n; v++) if (dp[v * 3] != 0 || dp[v * 3 + 1] != 0 || dp[v * 3 + 2] != 0) {
				which[c] = v;
				System.arraycopy(dp, v * 3, by, c++ * 3, 3);
			}
			moves.add(List.of(which, new Vecs(3, by)));
		}
		d.put("moves", moves);
		List<Object> clips = new ArrayList<>();
		for (GltfAnimation.Clip c : a.clips) {
			Map<String, Object> q = new LinkedHashMap<>();
			q.put("name", c.name);
			q.put("length", c.duration);
			int[] turned = new int[c.channels.size() - 1];
			List<Object> turns = new ArrayList<>();
			boolean round = true; // (it ends as it begins; a node says itself whether its clip repeats)
			for (GltfAnimation.Channel ch : c.channels) {
				for (int i = 0, e = ch.values.length - ch.width; i < ch.width; i++) round &= ch.values[i] == ch.values[e + i];
				if (ch.path == GltfAnimation.ROTATION) { turned[turns.size()] = ch.node - 1; turns.add(ch.values); }
				else { q.put("times", ch.times); q.put("hips", new Vecs(3, ch.values)); }
			}
			q.put("bones", turned);
			q.put("turns", turns);
			q.put("loop", round);
			clips.add(q);
		}
		d.put("clips", clips);
		return d;
	}

	// ------------------------------------------------------------------------------------------------ Godot's binary values

	private static final int BOOL = 1, INT = 2, FLOAT = 3, STRING = 4, VECTOR3 = 9, QUATERNION = 15, TRANSFORM3D = 18, DICTIONARY = 27, ARRAY = 28,
		INTS = 30, FLOATS = 32, STRINGS = 34, VECTORS2 = 35, VECTORS3 = 36, WIDE = 1 << 16;

	/** A value as Godot's var_to_bytes writes it (its "Binary serialization API"; little-endian, floats of 32 bits in packed arrays) */
	static byte[] bytes(Object v) {
		Out o = new Out();
		o.value(v);
		return o.b.toByteArray();
	}

	private static final class Out {
		final ByteArrayOutputStream b = new ByteArrayOutputStream(1 << 16);

		void i(int v) { b.write(v); b.write(v >> 8); b.write(v >> 16); b.write(v >> 24); }
		void f(float v) { i(Float.floatToIntBits(v)); }
		void all(float[] v) { for (float x : v) f(x); }

		void text(String s) {
			byte[] u = s.getBytes(StandardCharsets.UTF_8);
			i(u.length);
			b.write(u, 0, u.length);
			for (int k = u.length; k % 4 != 0; k++) b.write(0);
		}

		void value(Object v) {
			if (v == null) i(0);
			else if (v instanceof Boolean x) { i(BOOL); i(x ? 1 : 0); }
			else if (v instanceof Integer x) { i(INT); i(x); }
			else if (v instanceof Float x) {
				long d = Double.doubleToLongBits(x);
				i(FLOAT | WIDE); i((int) d); i((int) (d >> 32));
			}
			else if (v instanceof String x) { i(STRING); text(x); }
			else if (v instanceof Vec x) {
				if (x.v.length == 16) {
					i(TRANSFORM3D);
					for (int row = 0; row < 3; row++) for (int col = 0; col < 3; col++) f(x.v[col * 4 + row]);
					for (int row = 0; row < 3; row++) f(x.v[12 + row]);
				} else { i(x.v.length == 3 ? VECTOR3 : QUATERNION); all(x.v); }
			}
			else if (v instanceof Vecs x) { i(x.width == 2 ? VECTORS2 : VECTORS3); i(x.v.length / x.width); all(x.v); }
			else if (v instanceof int[] x) { i(INTS); i(x.length); for (int e : x) i(e); }
			else if (v instanceof float[] x) { i(FLOATS); i(x.length); all(x); }
			else if (v instanceof String[] x) {
				i(STRINGS);
				i(x.length);
				for (String s : x) stringZ(s);
			}
			else if (v instanceof List<?> x) { i(ARRAY); i(x.size()); for (Object e : x) value(e); }
			else if (v instanceof Map<?, ?> x) { i(DICTIONARY); i(x.size()); for (Map.Entry<?, ?> e : x.entrySet()) { value(e.getKey()); value(e.getValue()); } }
			else throw new IllegalArgumentException(v.getClass().getName());
		}

		/** a string of a packed array: with its closing 0, which its length counts */
		void stringZ(String s) {
			byte[] u = s.getBytes(StandardCharsets.UTF_8);
			i(u.length + 1);
			b.write(u, 0, u.length);
			b.write(0);
			for (int k = u.length + 1; k % 4 != 0; k++) b.write(0);
		}
	}
}
