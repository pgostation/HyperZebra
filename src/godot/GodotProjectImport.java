import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A Godot project HyperZebra did not write (no hz/hzgodot.json) made into a stack (GODOT-INTEROP-SPEC-ja.md §9.2-§9.4).
 * Its screens become cards: the first scene (run/main_scene) and the scenes its scripts go to (change_scene_to_file,
 * change_scene_to_packed); the author can choose others its scripts name ({@link #plan}, then {@link #run}). On a card the
 * Controls become buttons, fields and shapes where they are on the screen (containers worked out roughly), a Sprite2D a
 * sprite, a TextureRect a button showing its picture (also one over the whole screen: no card or background picture is
 * made; the clear colour is a rectangle on the background), a TileMapLayer tile layers and the 3D nodes the card's 3D
 * space (both as "take in assets" makes them: EngineAssetImport.GodotScene). The card size is the project's screen size,
 * the [input] actions the stack's actions.
 * <p>
 * The scripts are not made to run (§9.2): which signal of which node called what is written at the top of the object's
 * script ("-- Godot: pressed → _on_start_pressed (res://ui/title.gd)"); for the author's own project (licence "Own work")
 * a commented draft in HyperZebraTalk follows (GodotDraft, §9.4) and the project's code, shaders, add-ons and the scenes
 * that are not cards are kept in the stack (godot/, GodotKept, §9.3): exporting for Godot again puts them back where they
 * were and a script back on its node when it can be. Someone else's project: only the names of its scripts are kept.
 */
final class GodotProjectImport {
	private GodotProjectImport() {}

	/** Godot's screen when project.godot does not say (Godot 4) */
	static final int DEFAULT_WIDTH = 1152, DEFAULT_HEIGHT = 648;

	/** A scene of the project that can be a card */
	static final class Scene {
		/** Its path in the project (no res://) */
		final String path;
		/** Why it is listed: "main scene", "change_scene_to_file in ui/title.gd", "named in game/x.gd" */
		final String why;
		/** Made a card */
		boolean chosen;
		/** The card's name (its root node's) */
		String name = "";
		Scene(String path, String why, boolean chosen) { this.path = path; this.why = why; this.chosen = chosen; }
		@Override public String toString() { return path + "\t" + (chosen ? "card" : "not a card") + "\t" + why; }
	}

	/** What a project would be made into: change it (which scenes, the licence) before run */
	static final class Plan {
		final File folder;
		String name = "";
		/** The licence of the project's files: "Own work" keeps the author's code; it and the licences that let others change
		 *  and share code (AssetLicenses.convertible) have the GDScript made into HyperZebraTalk (§9.6) */
		String license = "Own work";
		int width = DEFAULT_WIDTH, height = DEFAULT_HEIGHT;
		final List<Scene> scenes = new ArrayList<>();
		/** project.godot's [autoload]: name → path */
		final LinkedHashMap<String, String> autoloads = new LinkedHashMap<>();
		/** The stack's actions made from project.godot's [input] */
		String actions = "";
		/** The actions with their mouse buttons, for the converted scripts (actions) */
		String scriptActions = "";
		/** uid://… → path, for the scenes and scripts named by uid */
		final Map<String, String> uids = new HashMap<>();
		final List<String> notes = new ArrayList<>();
		/** How the project reads textures past their edges (GodotPolygons.CLAMP, REPEAT, MIRROR) and whether smooth */
		int textureRepeat = GodotPolygons.CLAMP; boolean smoothTextures = true;
		/** Have Godot (when it is found) draw the pictures only it makes (GodotBake: a NoiseTexture2D's noise) */
		boolean bakeInGodot = true;
		/** Its audio buses, Master first (GodotAudio) */
		List<GodotAudio.Bus> buses = List.of();
		/** What Godot shows where nothing is drawn (its default_clear_color, Godot's grey when it does not say), ARGB */
		int clearColour = 0xff4d4d4d;
		/** The chosen scenes hold little more than a root node and its script: their screens are made when the game runs */
		boolean madeByScripts;
		/** Calls of an autoload's own way to change scenes (global.goto_scene("res://b.tscn")): the scene path is group 1 */
		final List<Pattern> changers = new ArrayList<>();
		Plan(File folder) { this.folder = folder; }
		boolean own() { return license != null && license.trim().equalsIgnoreCase("Own work"); }
		/** Whether the game's GDScript is made into HyperZebraTalk in the stack (§9.6; user, 2026-12-11: scenes laid out too, and
		 *  code under MIT and other licences that allow it, with its notice) */
		boolean convertsScripts() { return own() || AssetLicenses.convertible(license); }
		Scene scene(String path) { for (Scene s : scenes) if (s.path.equals(path)) return s; return null; }
	}

	// ================================================================================================ the plan

	private static final Pattern CHANGE = Pattern.compile("change_scene_to_file\\(\\s*\"((?:res|uid)://[^\"]+)\"");
	private static final Pattern PACKED = Pattern.compile("change_scene_to_packed\\(\\s*(?:pre)?load\\(\\s*\"((?:res|uid)://[^\"]+)\"\\s*\\)");
	private static final Pattern HELD = Pattern.compile("(?:const|var)\\s+(\\w+)\\s*(?::\\s*\\w+)?\\s*:?=\\s*(?:pre)?load\\(\\s*\"((?:res|uid)://[^\"]+)\"\\s*\\)");
	private static final Pattern NAMED = Pattern.compile("\"((?:res|uid)://[^\"]+\\.tscn)\"");

	/** How many folders above a project its licence file is looked for (a repository of several projects keeps one at its top) */
	private static final int LICENSE_LEVELS_UP = 4;

	/**
	 * The licence the project's documents name, or null when none says: a LICENSE or COPYING file at its top, else one in the
	 * folders above it (up to the repository's top, the one with .git, and never the home folder or above), else a licence
	 * file of something it brings (LICENSE.Noto.txt), else its README. The project's licence files come first because a
	 * README or LICENSE.<name> often names only the licences of the pictures, sounds or fonts it brings (godot-demo-projects:
	 * MIT at the top, "CC-BY 3.0" for one sound in a demo's README, a font's OFL in LICENSE.Noto.txt).
	 */
	static String guessedLicense(File folder) throws IOException {
		File dir = folder.getAbsoluteFile();
		File home = new File(System.getProperty("user.home", "/")).getAbsoluteFile();
		for (int up = 0; dir != null && up <= LICENSE_LEVELS_UP; up++, dir = dir.getParentFile()) {
			if (up > 0 && (dir.equals(home) || dir.getParentFile() == null || home.toPath().startsWith(dir.toPath()))) break;
			String g = guessedFrom(dir, "(LICEN[CS]E|COPYING)(\\.(MD|TXT|RST))?");
			if (g != null) return g;
			if (new File(dir, ".git").exists()) break;
		}
		String g = guessedFrom(folder, "(LICEN[CS]E|COPYING)[._-].*");
		return g != null ? g : guessedFrom(folder, "README(\\..*)?");
	}

	/** The document guessedLicense found the licence in (its text kept with the converted scripts), or null */
	static File licenseDocument(File folder) throws IOException {
		File dir = folder.getAbsoluteFile();
		File home = new File(System.getProperty("user.home", "/")).getAbsoluteFile();
		for (int up = 0; dir != null && up <= LICENSE_LEVELS_UP; up++, dir = dir.getParentFile()) {
			if (up > 0 && (dir.equals(home) || dir.getParentFile() == null || home.toPath().startsWith(dir.toPath()))) break;
			File f = documentFrom(dir, "(LICEN[CS]E|COPYING)(\\.(MD|TXT|RST))?");
			if (f != null) return f;
			if (new File(dir, ".git").exists()) break;
		}
		File f = documentFrom(folder, "(LICEN[CS]E|COPYING)[._-].*");
		return f != null ? f : documentFrom(folder, "README(\\..*)?");
	}
	private static File documentFrom(File folder, String names) throws IOException {
		File[] docs = folder.listFiles((d, n) -> n.toUpperCase(Locale.ROOT).matches(names) && new File(d, n).isFile());
		if (docs == null) return null;
		java.util.Arrays.sort(docs);
		for (File f : docs) if (AssetLicenses.guess(Files.readString(f.toPath(), StandardCharsets.ISO_8859_1)).known()) return f;
		return null;
	}

	/** The licence the first of a folder's documents named like that (upper case) names, or null */
	private static String guessedFrom(File folder, String names) throws IOException {
		File[] docs = folder.listFiles((d, n) -> n.toUpperCase(Locale.ROOT).matches(names) && new File(d, n).isFile());
		if (docs == null) return null;
		java.util.Arrays.sort(docs);
		for (File f : docs) {
			AssetLicenses.Guess g = AssetLicenses.guess(Files.readString(f.toPath(), StandardCharsets.ISO_8859_1));
			if (g.known()) return g.license;
		}
		return null;
	}

	/** Whether a folder is a Godot project HyperZebra did not export */
	static boolean isMadeInGodot(File folder) {
		return new File(folder, "project.godot").isFile() && !new File(folder, GodotExport.RECORD).isFile();
	}

	/** The plan for a project folder: its name, screen size, actions and the scenes that become cards */
	static Plan plan(File folder) throws IOException {
		File pg = new File(folder, "project.godot");
		if (!pg.isFile()) throw new IOException(folder + " is not a Godot project (no project.godot)");
		Plan p = new Plan(folder.getAbsoluteFile());
		String text = Files.readString(pg.toPath(), StandardCharsets.UTF_8);
		Map<String, String> set = settings(text);
		p.name = unquote(set.getOrDefault("application/config/name", ""));
		if (p.name.isBlank()) p.name = folder.getAbsoluteFile().getName();
		p.width = (int) number(set.get("display/window/size/viewport_width"), number(set.get("display/window/size/width"), DEFAULT_WIDTH));
		p.height = (int) number(set.get("display/window/size/viewport_height"), number(set.get("display/window/size/height"), DEFAULT_HEIGHT));
		p.width = Math.max(32, Math.min(p.width, 4096)); p.height = Math.max(32, Math.min(p.height, 4096));
		p.autoloads.putAll(GodotKept.autoloads(text));
		if (set.containsKey("gui/theme/custom")) p.notes.add("the project's theme " + unquote(set.get("gui/theme/custom")) + " is not read: the text colours are those of Godot's own theme");
		p.actions = actions(set, false);
		p.scriptActions = actions(set, true);
		p.textureRepeat = (int) number(set.get("rendering/textures/canvas_textures/default_texture_repeat"), 0);
		int filter = (int) number(set.get("rendering/textures/canvas_textures/default_texture_filter"), 1);
		p.smoothTextures = filter == 1 || filter == 3;
		String clear = set.get("rendering/environment/defaults/default_clear_color");
		if (clear != null) { Matcher m = Pattern.compile("Color\\(([^)]*)\\)").matcher(clear); if (m.find()) { List<Object> n = new ArrayList<>(); for (String x : m.group(1).split(",")) n.add(number(x, 0)); p.clearColour = EngineMaps2D.colour(new GodotText.Call("Color", n), p.clearColour); } }
		// the uids the scenes and scripts have (a main scene is often named by its uid)
		for (String f : files(p.folder)) {
			String low = f.toLowerCase(Locale.ROOT);
			try {
				if (low.endsWith(".uid")) {
					String u = Files.readString(new File(p.folder, f).toPath(), StandardCharsets.UTF_8).strip();
					if (u.startsWith("uid://")) p.uids.put(u, f.substring(0, f.length() - 4));
				} else if (low.endsWith(".tscn") || low.endsWith(".tres")) {
					String head = firstLine(new File(p.folder, f));
					Matcher m = Pattern.compile("uid=\"(uid://[^\"]+)\"").matcher(head);
					if (m.find()) p.uids.put(m.group(1), f);
				}
			} catch (IOException e) { /* (a file that cannot be read has no uid here) */ }
		}
		String layout = resolve(p, unquote(set.getOrDefault("audio/buses/default_bus_layout", "res://default_bus_layout.tres")));
		p.buses = GodotAudio.buses(p.folder, layout);
		String main = resolve(p, unquote(set.getOrDefault("application/run/main_scene", "")));
		ArrayDeque<String> queue = new ArrayDeque<>();
		if (main != null && new File(p.folder, main).isFile()) { p.scenes.add(new Scene(main, "main scene", true)); queue.add(main); }
		else p.notes.add("project.godot names no main scene that is there");
		// (the autoloads may go to scenes too)
		List<String> early = new ArrayList<>();
		for (String a : p.autoloads.values()) if (a.endsWith(".gd")) early.add(a);
		changers(p);
		for (String s : early) destinations(p, s, queue);
		Set<String> seen = new HashSet<>();
		while (!queue.isEmpty()) {
			String sc = queue.poll();
			if (!seen.add(sc)) continue;
			List<String> scripts = scriptsOf(p, sc, new HashSet<>());
			for (String s : scripts) destinations(p, s, queue);
			exported(p, sc, scripts, queue);
		}
		// scenes that are made by their scripts (a root and a script, little else): the cards have what the scenes hold
		// (GODOT-NODES-SPEC-ja.md: the scripts are to make them in HyperZebra)
		int chosen = 0, small = 0;
		for (Scene s : p.scenes) {
			if (!s.chosen) continue;
			chosen++;
			int[] shape = shape(p, s.path);
			if (shape[0] <= 3 && shape[1] > 0) small++;
		}
		p.madeByScripts = chosen > 0 && small == chosen;
		// card names: the scenes' root nodes, each once
		Set<String> names = new HashSet<>();
		for (Scene s : p.scenes) {
			String n = rootName(p, s.path);
			if (n.isEmpty()) n = stem(s.path);
			String b = n;
			for (int k = 2; !names.add(n.toLowerCase(Locale.ROOT)); k++) n = b + " " + k;
			s.name = n;
		}
		return p;
	}

	/** The scenes a script goes to (cards) and names (listed, not chosen) */
	private static void destinations(Plan p, String script, ArrayDeque<String> queue) {
		String gd;
		try { gd = Files.readString(new File(p.folder, script).toPath(), StandardCharsets.UTF_8); }
		catch (IOException e) { return; }
		Map<String, String> held = new HashMap<>();
		Matcher m = HELD.matcher(gd);
		while (m.find()) held.put(m.group(1), m.group(2));
		List<String[]> found = new ArrayList<>();
		for (Pattern pt : new Pattern[] {CHANGE, PACKED}) {
			m = pt.matcher(gd);
			while (m.find()) found.add(new String[] {m.group(1), (pt == CHANGE ? "change_scene_to_file" : "change_scene_to_packed") + " in " + script, "card"});
		}
		m = Pattern.compile("change_scene_to_packed\\(\\s*(\\w+)\\s*\\)").matcher(gd);
		while (m.find()) if (held.containsKey(m.group(1))) found.add(new String[] {held.get(m.group(1)), "change_scene_to_packed in " + script, "card"});
		for (Pattern ch : p.changers) {
			m = ch.matcher(gd);
			while (m.find()) found.add(new String[] {m.group(1), "an autoload's scene change in " + script, "card"});
		}
		m = NAMED.matcher(gd);
		while (m.find()) found.add(new String[] {m.group(1), "named in " + script, ""});
		for (String[] f : found) goes(p, queue, f[0], f[1], !f[2].isEmpty());
	}

	/**
	 * An autoload that changes scenes itself (it sets the tree's current_scene, or changes it with a path it is given), as the
	 * loading/autoload demo's global.goto_scene(path) does: its functions called with a scene's path go to that scene
	 */
	private static void changers(Plan p) {
		for (Map.Entry<String, String> a : p.autoloads.entrySet()) {
			if (!a.getValue().endsWith(".gd")) continue;
			String gd;
			try { gd = Files.readString(new File(p.folder, a.getValue()).toPath(), StandardCharsets.UTF_8); }
			catch (IOException e) { continue; }
			if (!Pattern.compile("current_scene\\s*=[^=]|change_scene_to_(?:file|packed)\\(\\s*[A-Za-z_]").matcher(gd).find()) continue;
			Matcher f = Pattern.compile("(?m)^(?:static\\s+)?func\\s+(\\w+)\\s*\\(\\s*\\w+").matcher(gd);
			while (f.find())
				p.changers.add(Pattern.compile("\\b" + Pattern.quote(a.getKey()) + "\\s*\\.\\s*" + Pattern.quote(f.group(1)) + "\\(\\s*\"((?:res|uid)://[^\"]+)\""));
		}
	}

	/**
	 * Scenes a scene's nodes give their scripts to go to: an exported variable that the script changes scenes with
	 * (@export_file var scene_to_change_to … change_scene_to_file(scene_to_change_to)), set on a node of the scene to a
	 * scene's path (the 3d/ik demo's buttons)
	 */
	private static void exported(Plan p, String scene, List<String> scripts, ArrayDeque<String> queue) {
		String text = null;
		for (String script : scripts) {
			String gd;
			try { gd = Files.readString(new File(p.folder, script).toPath(), StandardCharsets.UTF_8); }
			catch (IOException e) { continue; }
			Matcher m = Pattern.compile("change_scene_to_(?:file\\(|packed\\(\\s*(?:pre)?load\\()\\s*(\\w+)\\s*\\)").matcher(gd);
			while (m.find()) {
				String v = m.group(1);
				if (!Pattern.compile("@export\\w*(?:\\([^)]*\\))?\\s+var\\s+" + Pattern.quote(v) + "\\b").matcher(gd).find()) continue;
				if (text == null) {
					try { text = Files.readString(new File(p.folder, scene).toPath(), StandardCharsets.UTF_8); }
					catch (IOException e) { return; }
				}
				Matcher set = Pattern.compile("(?m)^" + Pattern.quote(v) + "\\s*=\\s*\"((?:res|uid)://[^\"]+)\"").matcher(text);
				while (set.find()) goes(p, queue, set.group(1), "change_scene_to_file in " + script + " (its " + v + " in " + scene + ")", true);
			}
		}
	}

	/** A scene a script goes to (chosen: a card) or names */
	private static void goes(Plan p, ArrayDeque<String> queue, String to, String why, boolean card) {
		String path = resolve(p, to);
		if (path == null || !path.toLowerCase(Locale.ROOT).endsWith(".tscn") || !new File(p.folder, path).isFile()) return;
		Scene s = p.scene(path);
		if (s == null) { p.scenes.add(new Scene(path, why, card)); if (card) queue.add(path); }
		else if (!s.chosen && card) { p.scenes.set(p.scenes.indexOf(s), withChosen(s, why)); queue.add(path); }
	}

	private static Scene withChosen(Scene s, String why) { Scene n = new Scene(s.path, why, true); n.name = s.name; return n; }

	/** The scripts on a scene's nodes and on the scenes it instances */
	private static List<String> scriptsOf(Plan p, String scene, Set<String> open) {
		List<String> out = new ArrayList<>();
		if (!open.add(scene) || open.size() > 16) return out;
		List<GodotText.Section> secs;
		try { secs = GodotText.parse(Files.readString(new File(p.folder, scene).toPath(), StandardCharsets.UTF_8)); }
		catch (IOException | RuntimeException e) { return out; }
		for (GodotText.Section s : secs) {
			if (!s.tag.equals("ext_resource")) continue;
			String path = resolve(p, s.attr("path") != null ? s.attr("path") : s.attr("uid"));
			if (path == null) continue;
			if (path.endsWith(".gd")) out.add(path);
			else if (path.endsWith(".tscn")) out.addAll(scriptsOf(p, path, open));
		}
		return out;
	}

	/** A scene file's nodes and the scripts on them */
	/**
	 * A scene's nodes and scripts: {nodes, scripts}. The nodes of the scenes it instances count (a main scene of a level and a
	 * player instanced is not made by its scripts), and a node with a text of its own (a Label, a Button) counts as many: a
	 * screen laid out in the scene is read, not played (a demo's panel with a label and a button and its script).
	 */
	private static int[] shape(Plan p, String scene) { return shape(p, scene, 0); }

	private static int[] shape(Plan p, String scene, int depth) {
		int nodes = 0, scripts = 0;
		try {
			List<GodotText.Section> secs = GodotText.parse(Files.readString(new File(p.folder, scene).toPath(), StandardCharsets.UTF_8));
			Map<String, String> ext = new HashMap<>();
			for (GodotText.Section s : secs) if (s.tag.equals("ext_resource") && s.attr("id") != null) ext.put(s.attr("id"), s.attr("path"));
			for (GodotText.Section s : secs) {
				if (!s.tag.equals("node")) continue;
				nodes++;
				if (s.props.containsKey("script")) scripts++;
				if (s.props.get("text") instanceof String t && !t.isBlank()) nodes += 3;
				String inst = s.attrs.get("instance") instanceof GodotText.Call c && c.name.equals("ExtResource") ? resolve(p, ext.get(c.first())) : null;
				if (inst != null && inst.endsWith(".tscn") && depth < 4) {
					int[] in = shape(p, inst, depth + 1);
					nodes += Math.max(0, in[0] - 1); // (the instance's root is this node)
					scripts += in[1];
				}
			}
		} catch (IOException | RuntimeException e) { return new int[] {99, 0}; }
		return new int[] {nodes, scripts};
	}

	private static String rootName(Plan p, String scene) {
		try {
			for (GodotText.Section s : GodotText.parse(Files.readString(new File(p.folder, scene).toPath(), StandardCharsets.UTF_8)))
				if (s.tag.equals("node") && s.attr("parent") == null) return s.attr("name") == null ? "" : s.attr("name");
		} catch (IOException | RuntimeException e) { /* (none) */ }
		return "";
	}

	/** A res:// or uid:// path as a path in the project (no res://), or null */
	static String resolve(Plan p, String v) {
		if (v == null || v.isEmpty()) return null;
		if (v.startsWith("uid://")) return p.uids.get(v);
		if (v.startsWith("res://")) return v.substring(6);
		return null;
	}

	/** project.godot as "section/key" → its value as written (a value over lines joined) */
	static Map<String, String> settings(String text) {
		Map<String, String> out = new LinkedHashMap<>();
		String section = "";
		String[] lines = text.replace("\r\n", "\n").split("\n");
		for (int i = 0; i < lines.length; i++) {
			String t = lines[i].strip();
			if (t.isEmpty() || t.startsWith(";")) continue;
			if (t.startsWith("[") && t.endsWith("]")) { section = t.substring(1, t.length() - 1).strip(); continue; }
			int eq = t.indexOf('=');
			if (eq <= 0) continue;
			StringBuilder v = new StringBuilder(t.substring(eq + 1).strip());
			while (open(v) && i + 1 < lines.length) v.append('\n').append(lines[++i]);
			out.put((section.isEmpty() ? "" : section + "/") + t.substring(0, eq).strip(), v.toString());
		}
		return out;
	}

	private static boolean open(CharSequence s) {
		int d = 0; boolean q = false;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (q) { if (c == '\\') i++; else if (c == '"') q = false; continue; }
			if (c == '"') q = true;
			else if (c == '{' || c == '[' || c == '(') d++;
			else if (c == '}' || c == ']' || c == ')') d--;
		}
		return d > 0 || q;
	}

	/**
	 * The [input] actions as the stack's actions lines (keys, controller buttons; Godot's own ui_ ones left out); mouse: as the
	 * converted scripts ask for them, "mouse" the left button and "mouse2" the right one too (a stack's actions have no mouse)
	 */
	static String actions(Map<String, String> set, boolean mouse) {
		StringBuilder b = new StringBuilder();
		for (Map.Entry<String, String> e : set.entrySet()) {
			if (!e.getKey().startsWith("input/")) continue;
			String name = e.getKey().substring(6);
			if (name.startsWith("ui_") || !name.matches("[A-Za-z][\\w ]*")) continue;
			List<String> binds = new ArrayList<>();
			Matcher m = Pattern.compile("Object\\((InputEvent\\w+)((?:[^()]|\\([^()]*\\))*)\\)").matcher(e.getValue());
			while (m.find()) {
				String kind = m.group(1), body = m.group(2);
				if (kind.equals("InputEventKey")) {
					long code = field(body, "physical_keycode");
					if (code == 0) code = field(body, "keycode");
					String k = keyName(code);
					if (k != null && !binds.contains(k)) binds.add(k);
				} else if (kind.equals("InputEventJoypadButton")) {
					long n = field(body, "button_index");
					if (n >= 0 && n < 32 && !binds.contains("pad " + (n + 1))) binds.add("pad " + (n + 1));
				} else if (kind.equals("InputEventMouseButton")) {
					long n = field(body, "button_index");
					String k = n == 2 ? "mouse2" : "mouse";
					if (mouse && (n == 1 || n == 2 || n == -1) && !binds.contains(k)) binds.add(k);
				}
			}
			// (only what the stack's actions know: one binding they cannot read, Tab, would lose the whole table)
			binds.removeIf(k -> {
				if (k.startsWith("mouse")) return false;
				try { InputActions.parse("a: " + k); return false; } catch (xTalkException x) { return true; }
			});
			if (!binds.isEmpty()) b.append(name).append(": ").append(String.join(", ", binds)).append('\n');
		}
		return b.toString().strip();
	}

	private static long field(String body, String key) {
		Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*(-?\\d+)").matcher(body);
		return m.find() ? Long.parseLong(m.group(1)) : -1;
	}

	/** A Godot key code as keyHeld names the key, or null */
	static String keyName(long code) {
		if (code >= 'A' && code <= 'Z') return String.valueOf((char) (code - 'A' + 'a'));
		if (code >= '0' && code <= '9') return String.valueOf((char) code);
		if (code == 32) return "space";
		switch ((int) code) {
			case 4194305: return "escape";
			case 4194306: return "tab";
			case 4194308: return "backspace";
			case 4194309: case 4194310: return "return";
			case 4194319: return "left";
			case 4194320: return "up";
			case 4194321: return "right";
			case 4194322: return "down";
			case 4194325: return "shift";
			case 4194326: return "control";
			case 4194328: return "option";
			default: return null;
		}
	}

	// ================================================================================================ the stack

	/** The nodes of a card's scene (instanced scenes in their places) */
	static final class N {
		final String path, name, type;
		final Map<String, Object> props = new LinkedHashMap<>();
		final N parent;
		final List<N> kids = new ArrayList<>();
		/** The scene file it was written in, and that file's resources */
		String file;
		Map<String, String> ext; Map<String, GodotText.Section> sub;
		/** Resources its properties name (resolved in the file that set them): property → path */
		final Map<String, String> res = new HashMap<>();
		/** Where it is on the card: a Control's rectangle, a Node2D's place (w, h 0) */
		double x, y, w, h;
		/** A Node2D's turn and scale on the card, its parents' with its own: its x axis (a, b) and y axis (c, d) */
		double[] basis = {1, 0, 0, 1};
		boolean shown = true, placed;
		/** What it became: a script's name for it (button "Start"), its kind, the object's reference (card 3001 button 1) */
		String part, kind = "", ref;
		N(String path, String name, String type, N parent) { this.path = path; this.name = name; this.type = type == null ? "" : type; this.parent = parent; }
		Object get(String k) { return props.get(k); }
	}

	/** What one run works with */
	private static final class Run {
		final Plan plan; final OStack st; final EngineAssetImport.Report rep; final File stackFolder;
		EnginePackage pkg;
		/** The asset import of the last card's tiles and 3D nodes: the next card's uses its textures and tilesets again */
		EngineAssetImport.Run assets;
		/**
		 * Where Godot draws the scene's nodes (drawOrder, sprites): a node's depth in the sprite layer; a TileMapLayer's
		 * pieces {cuts, depths} and a TileMap's depth by the node's path; the shapes drawn among the sprite layer's pictures
		 * (made sprites, drawn as their shapes are)
		 */
		final Map<N, Double> depths = new HashMap<>();
		final Map<String, double[][]> tilePieces = new HashMap<>();
		final Map<String, Double> tileDepths = new HashMap<>();
		/** The card's 3D objects the import made of its scene's nodes (their paths in it), and the stack's models of the model files
		 *  (package path → asset), with the choice of the last scene that had 3D: the game's nodes of them as it plays (§9.6.1) */
		Map<String, Integer> ids3D = new HashMap<>();
		/** The cameras of the scene that follow (EngineAssetImport.GodotScene.followLinks) */
		List<String[]> follows3D = new ArrayList<>();
		final Map<String, String> modelAssets = new HashMap<>();
		EngineAssetImport.Choice modelChoice;
		final Set<N> asSprites = new HashSet<>();
		/** The scene's lights (CanvasModulate, Light2D, occluders), drawn into what comes in on its own canvas; null: none */
		GodotLights lights;
		/** Pictures and sounds of the project kept once: path → icon id / sound name */
		final Map<String, Integer> icons = new HashMap<>();
		final Map<String, String> sounds = new HashMap<>();
		/** The stack sounds Godot's import of them makes loop (edit/loop_mode Forward, Ping-Pong or Backward in the .import file) */
		final Set<String> loopingSounds = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		/** Pictures Godot drew (GodotBake) by their resource's text; null for one it did not */
		final Map<String, BufferedImage> baked = new HashMap<>();
		/** A SpriteFrames' animations made into animation resources (its file or sub resource, and the tint): name → id */
		final Map<String, Map<String, String>> animations = new HashMap<>();
		/** Fonts of the project kept as the stack's (path → family) */
		final Map<String, String> fonts = new HashMap<>();
		/** Files of the project the stack now has otherwise (the cards' scenes, their pictures…): not kept again */
		final Set<String> used = new HashSet<>();
		final List<GodotKept.Entry> kept = new ArrayList<>();
		final TreeMap<String, Integer> notMade = new TreeMap<>();
		int drafts, lines, done;
		/** The GDScript autoloads (their names) as the drafts see them */
		final Map<String, GodotDraft.Autoload> autoloadScripts = new HashMap<>();
		/** The game's scripts made into HyperZebraTalk (the author's own: GODOT-INTEROP-SPEC-ja.md §9.6), or null */
		GodotLogic.Result logic;
		/** The node path the scripts name the root of the scene a card is being made from by ("/root/Main") */
		String top = "";
		/** The buttons that call the game's functions, the nodes bound to the cards' parts */
		int called, bound;
		/** The scene (res://…tscn) of the card being made */
		String scene;
		Run(Plan plan, OStack st, EngineAssetImport.Report rep, File stackFolder) { this.plan = plan; this.st = st; this.rep = rep; this.stackFolder = stackFolder; }
	}

	/**
	 * Makes the stack of a plan as target (a .hzb that is not there yet). The report: what was made (taken), what changed on
	 * the way (notes), what was not (left).
	 */
	static EngineAssetImport.Report run(Plan plan, File target) throws IOException {
		File t = target.getAbsoluteFile();
		if (t.exists()) throw new IOException(t + " exists already");
		List<Scene> cards = new ArrayList<>();
		for (Scene s : plan.scenes) if (s.chosen) cards.add(s);
		if (cards.isEmpty()) throw new IOException("No scene of the project is chosen to be a card");
		if (!AssetLicenses.classOf(plan.license).equals(AssetLicenses.FREE) && !AssetLicenses.classOf(plan.license).equals(AssetLicenses.CREDIT)
				&& !AssetLicenses.classOf(plan.license).equals(AssetLicenses.SPREADS) && !AssetLicenses.classOf(plan.license).equals(AssetLicenses.NONCOMMERCIAL))
			throw new IOException("The project's files cannot be taken into a stack under that licence: " + plan.license);
		if (t.getParentFile() != null) t.getParentFile().mkdirs();
		Path staging = Files.createTempDirectory(t.getParentFile().toPath(), ".hz-godot-");
		OStack before = HZ.stack();
		EngineAssetImport.Report rep = new EngineAssetImport.Report();
		try {
			File folder = staging.resolve(stem(t.getName()) + ".hzb").toFile();
			folder.mkdirs();
			OStack st = newStack(folder, plan);
			Run run = new Run(plan, st, rep, folder);
			rep.notes.addAll(plan.notes);
			try (EnginePackage pkg = EnginePackage.open(plan.folder)) {
				run.pkg = pkg;
				if (plan.own())
					for (Map.Entry<String, String> a : plan.autoloads.entrySet()) {
						if (!a.getValue().endsWith(".gd")) continue;
						try { run.autoloadScripts.put(a.getKey(), GodotDraft.autoload(Files.readString(new File(plan.folder, a.getValue()).toPath(), StandardCharsets.UTF_8))); }
						catch (IOException x) { /* (its draft says so) */ }
					}
				OBackground bg = st.bgCacheList.get(0);
				ground(run, bg);
				int nextId = 3001;
				// (the game's scripts run as HyperZebraTalk: the author's own, or under a licence that lets them be changed, §9.6)
				if (plan.convertsScripts()) run.logic = logic(run, cards);
				// (a game whose scripts make its 3D: the clear colour is the card's 3D space's, a rectangle over the background would
				// hide it, §13; a scene laid out with 3D has its ground from the scene: own3D)
				if (run.logic != null && run.logic.three && plan.madeByScripts) threeGround(run, bg, st.cdCacheList.get(0));
				if (run.logic != null) pictures(run, run.logic, st.cdCacheList.get(0));
				if (run.logic != null) fonts(run, run.logic);
				// (the project's data files the scripts read: their text in the stack's properties)
				if (run.logic != null)
					for (Map.Entry<String, String> e : run.logic.dataFiles.entrySet()) {
						String rel = e.getKey().substring("res://".length());
						try {
							run.st.setUserProp(e.getValue(), Files.readString(new File(run.plan.folder, rel).toPath(), StandardCharsets.UTF_8));
							run.used.add(rel);
						} catch (IOException | RuntimeException x) { run.rep.notes.add(e.getKey() + ": cannot be read"); }
					}
				if (run.logic != null) scriptSounds(run, run.logic);
				for (int i = 0; i < cards.size(); i++) {
					OCard cd;
					if (i == 0) cd = st.cdCacheList.get(0);
					else {
						while (st.cardIdList.contains(nextId)) nextId++;
						cd = new OCard(st);
						cd.id = nextId; cd.bgid = bg.id; cd.bg = bg; cd.parent = bg; cd.bitmapName = "";
						st.AddNewCard(cd.id);
						cd.changed = true;
					}
					nextId = cd.id + 1;
					cd.name = cards.get(i).name;
					st.curCard = cd;
					card(run, cards.get(i), cd);
				}
				st.curCard = st.cdCacheList.get(0);
				own3D(run, bg);
				autoloads(run);
				logicNotes(run);
				channels(run);
				keep(run);
			}
			if (!plan.actions.isEmpty()) st.actions = plan.actions;
			if (!run.kept.isEmpty()) st.keptXml = XmlKeep.add(st.keptXml, keptElement(run.kept));
			if (!run.notMade.isEmpty()) {
				List<String> l = new ArrayList<>();
				for (Map.Entry<String, Integer> e : run.notMade.entrySet()) l.add(e.getKey() + (e.getValue() > 1 ? " ×" + e.getValue() : ""));
				rep.left.add("nodes not made into anything yet: " + String.join(", ", l));
			}
			if (run.drafts > 0) rep.notes.add("drafts in HyperZebraTalk (comments) from " + run.drafts + " scripts: " + run.done + " of " + run.lines + " lines made");
			st.changed = true;
			XMLwrite w = XMLwrite.withoutAutosave(st);
			if (!w.saveStackNow()) throw new IOException("The stack could not be written" + (w.lastError == null ? "" : ": " + w.lastError));
			StackBundle.packFolder(folder, t);
		} finally {
			HZ.setStack(before);
			CliSession.deleteTree(staging);
		}
		return rep;
	}

	/** A new stack of one background and one card (3001) the project's size, in a folder */
	private static OStack newStack(File folder, Plan plan) throws IOException {
		OStack stack = new OStack();
		stack.file = new File(folder, "_stack.xml");
		stack.name = plan.name;
		stack.rsrc = new Rsrc(stack);
		stack.scriptList = new ArrayList<String>();
		stack.width = plan.width;
		stack.height = plan.height;
		stack.userLevel = 5;
		stack.createdByVersion = HZ.longVersion;
		stack.lastCompactedVersion = HZ.longVersion;
		stack.firstEditedVersion = HZ.longVersion;
		for (int i = 0; i < stack.Pattern.length; i++) stack.Pattern[i] = "";
		HZ.setStack(stack);
		OBackground bg = new OBackground(stack);
		bg.id = 2305;
		bg.bitmapName = "";
		stack.AddNewBg(bg);
		stack.firstBg = bg.id;
		OCard card = new OCard(stack);
		card.id = 3001;
		card.bgid = bg.id;
		card.bg = bg;
		card.parent = bg;
		card.bitmapName = "";
		stack.AddNewCard(card.id);
		stack.firstCard = card.id;
		stack.curCard = card;
		return stack;
	}

	// ------------------------------------------------------------------------------------------------ one card

	private static final Set<String> CONTAINERS = Set.of("VBoxContainer", "HBoxContainer", "BoxContainer", "CenterContainer", "MarginContainer",
		"PanelContainer", "GridContainer", "ScrollContainer", "AspectRatioContainer", "SplitContainer", "HSplitContainer", "VSplitContainer",
		"FlowContainer", "HFlowContainer", "VFlowContainer", "TabContainer", "SubViewportContainer");
	private static final Set<String> CONTROLS = Set.of("Control", "Button", "CheckBox", "CheckButton", "OptionButton", "MenuButton", "LinkButton",
		"TextureButton", "Label", "RichTextLabel", "LineEdit", "TextEdit", "CodeEdit", "ItemList", "Tree", "TextureRect", "NinePatchRect",
		"ColorRect", "Panel", "ProgressBar", "HSlider", "VSlider", "SpinBox", "HSeparator", "VSeparator", "ReferenceRect", "VideoStreamPlayer",
		"GraphEdit", "TabBar", "HScrollBar", "VScrollBar");
	private static final Set<String> NODES_2D = Set.of("Node2D", "Sprite2D", "AnimatedSprite2D", "Polygon2D", "Line2D", "Marker2D", "Camera2D",
		"Area2D", "CollisionShape2D", "CollisionPolygon2D", "StaticBody2D", "RigidBody2D", "CharacterBody2D", "AnimatableBody2D",
		"GPUParticles2D", "CPUParticles2D", "Parallax2D", "ParallaxBackground", "ParallaxLayer", "TileMapLayer", "TileMap", "AudioStreamPlayer2D",
		"PointLight2D", "DirectionalLight2D", "LightOccluder2D", "Path2D", "PathFollow2D", "RemoteTransform2D", "VisibleOnScreenNotifier2D", "BackBufferCopy",
		"CanvasGroup", "MeshInstance2D", "MultiMeshInstance2D", "Skeleton2D", "Bone2D", "NavigationRegion2D", "NavigationAgent2D", "RayCast2D", "ShapeCast2D");

	static boolean is3D(String type) {
		return type.endsWith("3D") || type.equals("WorldEnvironment") || type.startsWith("CSG") || type.equals("GridMap") || type.equals("VehicleWheel3D");
	}

	private static void card(Run run, Scene sc, OCard cd) throws IOException {
		run.used.add(sc.path);
		run.ids3D = new HashMap<>();
		run.follows3D = new ArrayList<>();
		N root;
		Map<String, N> byPath = new LinkedHashMap<>();
		List<GodotDraft.Signal> signals = new ArrayList<>();
		try { root = read(run, sc.path, null, "", null, byPath, signals, 0); }
		catch (RuntimeException e) { throw new IOException(sc.path + ": " + e.getMessage()); }
		if (root == null) { run.rep.left.add(sc.path + " — no nodes"); return; }
		run.top = "/root/" + root.name;
		// where everything is, then what it becomes
		boolean[] rough = {false};
		place(run, root, rough);
		baked(run, sc, byPath.values());
		run.lights = lights(run, sc, byPath.values());
		boolean needs3D = false, tiles = false;
		for (N n : byPath.values()) {
			if (is3D(n.type)) needs3D = true;
			if (n.type.equals("TileMapLayer") || n.type.equals("TileMap")) tiles = true;
		}
		int before = cd.partsList.size() + cd.shapeList.size() + cd.sprites.size();
		// made in Godot's drawing order (canvas layers, z_index, the tree and its y-sorted parts); the sprite layer (sprites,
		// tile layers, repeated parallax layers) where Godot draws the first of them: over the parts made before it (a
		// background ColorRect over the whole screen hid them all), under those after
		List<Turn> turns = drawOrder(root);
		int first = sprites(run, sc, turns);
		for (int i = 0; i < turns.size(); i++) {
			Turn tn = turns.get(i);
			if (i == first) cd.spriteLayer = cd.partsList.size() + cd.shapeList.size();
			if (tn.piece < 0) make(run, cd, tn.n); // (a tile layer's pieces: drawn with its map)
		}
		if (rough[0]) run.rep.notes.add(sc.path + ": the places of the nodes in containers are worked out roughly");
		// tiles and the 3D nodes: as taking in assets makes them
		if (needs3D || tiles) space(run, sc, cd);
		int made = cd.partsList.size() + cd.shapeList.size() + cd.sprites.size() - before;
		run.rep.taken.add(sc.path + " → " + "card \"" + cd.name + "\" (" + made + (made == 1 ? " object" : " objects") + (cd.world3d != null ? ", a 3D space" : "") + ")");
		run.scene = "res://" + sc.path;
		scripts(run, cd, root, byPath, signals);
		states(run, sc, cd, byPath.values());
	}

	/**
	 * The scene's state machines (GodotStateCharts, STATE-MACHINE-SPEC-ja.md §7): a StateChart's atomic states the states of
	 * the object it is on, the one it starts in its state; its transitions, LimboAI's and the AnimationTrees' state machines
	 * in the report
	 */
	private static void states(Run run, Scene sc, OCard cd, java.util.Collection<N> nodes) {
		for (GodotStateCharts.Chart c : GodotStateCharts.charts(nodes)) {
			OObject o = owner(run, cd, c.on());
			String who = o.getShortName();
			if (c.states().isEmpty()) continue;
			if (o.stateRec != null && !o.stateRec.states.isEmpty()) {
				run.rep.notes.add(International.t("{0}: the StateChart {1} is not taken in: {2} has the states of another (its states: {3})",
					sc.path, c.chart().path, who, String.join(", ", c.states())));
			} else {
				States.read(o, "states", String.join("\n", c.states()));
				if (!c.start().isEmpty()) States.read(o, "state", c.start());
				run.rep.taken.add(International.t("{0}: the StateChart {1} → the states of {2}: {3}; it starts in {4}",
					sc.path, c.chart().path, who, String.join(", ", c.states()), c.start().isEmpty() ? "-" : c.start()));
				if (!c.timed().isEmpty()) {
					timed(o, c.timed());
					// (the state it starts in comes with no enterState: its timeout is saved with it)
					String first = c.timed().get(c.start());
					if (first != null) States.read(o, "stateTimeout", first);
					List<String> said = new ArrayList<>();
					for (Map.Entry<String, String> e : c.timed().entrySet()) {
						String[] v = e.getValue().split(",", 2);
						said.add(International.t("{0} → {1} after {2} s", e.getKey(), v[1], v[0]));
					}
					run.rep.taken.add(International.t("{0}: the transitions after a time of the StateChart {1} → stateTimeouts set in the enterState of {2}: {3}",
						sc.path, c.chart().path, who, String.join("; ", said)));
				}
			}
			if (c.parallel()) run.rep.notes.add(International.t("{0}: the StateChart {1} has parallel states: here they are one list, one state at a time", sc.path, c.chart().path));
			if (!c.moves().isEmpty())
				run.rep.notes.add(International.t("{0}: the transitions of the StateChart {1} are not taken in (a script sets the state): {2}", sc.path, c.chart().path, String.join("; ", c.moves())));
		}
		run.rep.notes.addAll(GodotStateCharts.others(nodes));
	}

	/**
	 * A StateChart's transitions after a time as lines of the object's enterState (its own: what passes from another object's
	 * is not its): set the stateTimeout of me to "0.5,Idle" as each state comes (STATE-MACHINE-SPEC-ja.md §15)
	 */
	private static void timed(OObject o, Map<String, String> timed) {
		List<String> lines = new ArrayList<>();
		lines.add("  -- (the StateChart's transitions after a time: STATE-MACHINE-SPEC-ja.md §15)");
		lines.add("  if the long name of the target is the long name of me then");
		for (Map.Entry<String, String> e : timed.entrySet())
			lines.add("    if param(1) is " + quoted(e.getKey()) + " then set the stateTimeout of me to " + quoted(e.getValue()));
		lines.add("  end if");
		List<String> script = o.scriptList == null ? new ArrayList<>() : new ArrayList<>(o.scriptList);
		int at = -1;
		for (int i = 0; i < script.size(); i++) if (script.get(i).strip().toLowerCase(java.util.Locale.ROOT).matches("on enterstate\\b.*")) { at = i; break; }
		if (at >= 0) script.addAll(at + 1, lines);
		else {
			if (!script.isEmpty() && !script.get(script.size() - 1).isBlank()) script.add("");
			script.add("on enterState");
			script.addAll(lines);
			script.add("  pass enterState");
			script.add("end enterState");
		}
		o.setScript(String.join("\n", script));
	}
	private static String quoted(String s) { return "\"" + s.replace("\"", "\" & quote & \"") + "\""; }

	/** The object a node's StateChart is on: what the node became, else the one object made of its children, else the nearest made above it, else the card */
	private static OObject owner(Run run, OCard cd, N n) {
		for (N at = n; at != null; at = at.parent) {
			OObject o = objectOf(run, cd, at);
			if (o != null) return o;
			if (at == n) {
				OObject one = null;
				int count = 0;
				for (N k : at.kids) { OObject x = objectOf(run, cd, k); if (x != null) { one = x; count++; } }
				if (count == 1) return one;
			}
		}
		return cd;
	}

	/** What a node became: a part, a sprite, a 3D node (by its path in the scene), or null */
	private static OObject objectOf(Run run, OCard cd, N n) {
		if (n.ref != null) { OObject o = object(cd, n.ref); if (o != null) return o; }
		Integer id = run.ids3D == null ? null : run.ids3D.get(n.path);
		if (id != null && cd.world3d != null && cd.world3d.scene3d != null)
			for (ONode3D x : cd.world3d.scene3d.shownNodes()) if (x.id == id) return x;
		return null;
	}

	/**
	 * The pictures of a scene's nodes only Godot makes (a NoiseTexture2D: a sub resource, or a .tres file of its own), drawn
	 * by Godot in one run (GodotBake) and put as the nodes' pictures (property#image); a run draws each once
	 */
	private static void baked(Run run, Scene sc, java.util.Collection<N> nodes) {
		Map<N, Map<String, String>> wanted = new LinkedHashMap<>();
		Map<String, String> jobs = new LinkedHashMap<>();
		for (N n : nodes) {
			for (Map.Entry<String, Object> e : n.props.entrySet())
				if (e.getKey().endsWith("#bake") && e.getValue() instanceof String tres) wanted.computeIfAbsent(n, k -> new LinkedHashMap<>()).put(e.getKey().substring(0, e.getKey().length() - 5), tres);
			for (Map.Entry<String, String> e : n.res.entrySet()) {
				if (!e.getValue().endsWith(".tres")) continue;
				String tres;
				try { tres = Files.readString(new File(run.plan.folder, e.getValue()).toPath(), StandardCharsets.UTF_8); } catch (IOException x) { continue; }
				Matcher m = Pattern.compile("\\[gd_resource[^\\]]*type=\"([A-Za-z0-9_]+)\"").matcher(tres);
				if (!m.find() || !GodotBake.makes(m.group(1)) || tres.contains("[ext_resource")) continue;
				wanted.computeIfAbsent(n, k -> new LinkedHashMap<>()).put(e.getKey(), tres);
				n.props.put(e.getKey() + "#type", m.group(1));
				run.used.add(e.getValue());
			}
		}
		for (Map<String, String> w : wanted.values()) for (String tres : w.values()) if (!run.baked.containsKey(tres)) jobs.put(tres, tres);
		if (!jobs.isEmpty()) {
			List<String> why = new ArrayList<>();
			Map<String, BufferedImage> made = run.plan.bakeInGodot ? GodotBake.bake(jobs, why) : Map.of();
			for (String tres : jobs.keySet()) run.baked.put(tres, made.get(tres));
			if (!run.plan.bakeInGodot) why.add("drawing them in Godot is turned off");
			int drawn = made.size();
			if (drawn > 0) run.rep.notes.add(sc.path + ": " + drawn + (drawn == 1 ? " noise picture (NoiseTexture2D) drawn by Godot" : " noise pictures (NoiseTexture2D) drawn by Godot"));
			if (drawn < jobs.size()) run.rep.notes.add(sc.path + ": " + (jobs.size() - drawn) + " noise picture(s) (NoiseTexture2D) not drawn: " + String.join("; ", why));
		}
		for (Map.Entry<N, Map<String, String>> e : wanted.entrySet())
			for (Map.Entry<String, String> w : e.getValue().entrySet()) {
				BufferedImage img = run.baked.get(w.getValue());
				if (img != null) e.getKey().props.put(w.getKey() + "#image", img);
			}
	}

	/**
	 * The nodes of a scene file under parent (an instance's: its root named as the instance, its properties over the
	 * root's), into byPath; the root
	 */
	private static N read(Run run, String file, N parent, String at, Map<String, Object> over, Map<String, N> byPath, List<GodotDraft.Signal> signals, int depth) throws IOException {
		if (depth > 8) throw new IOException("scenes instance each other too deep: " + file);
		List<GodotText.Section> secs = GodotText.parse(Files.readString(new File(run.plan.folder, file).toPath(), StandardCharsets.UTF_8));
		Map<String, String> ext = new HashMap<>();
		Map<String, GodotText.Section> sub = new HashMap<>();
		for (GodotText.Section s : secs) {
			if (s.tag.equals("ext_resource")) {
				String p = resolve(run.plan, s.attr("path"));
				if (p == null) p = resolve(run.plan, s.attr("uid"));
				if (p != null) ext.put(s.attr("id"), p);
			} else if (s.tag.equals("sub_resource")) sub.put(s.attr("id"), s);
		}
		N root = null;
		for (GodotText.Section s : secs) {
			if (s.tag.equals("connection")) {
				String from = s.attr("from"), to = s.attr("to");
				if (from != null && to != null && s.attr("signal") != null && s.attr("method") != null)
					signals.add(new GodotDraft.Signal(join(at, from), s.attr("signal"), join(at, to), s.attr("method")));
				continue;
			}
			if (!s.tag.equals("node") || s.attr("name") == null) continue;
			String name = s.attr("name"), par = s.attr("parent");
			String local = par == null ? "." : par.equals(".") ? name : par + "/" + name;
			String path = par == null ? (at.isEmpty() ? "." : at) : join(at, local);
			Map<String, Object> props = new LinkedHashMap<>(s.props);
			if (par == null && over != null) props.putAll(over);
			Object inst = s.attrs.get("instance");
			N up = par == null ? parent : byPath.get(join(at, par));
			if (inst instanceof GodotText.Call c && c.name.equals("ExtResource") && ext.get(c.first()) != null && ext.get(c.first()).endsWith(".tscn")) {
				String sceneFile = ext.get(c.first());
				run.used.add(sceneFile);
				// (the instance's own properties resolved here, then laid over its root's)
				N made = read(run, sceneFile, up, path, props, byPath, signals, depth + 1);
				if (made != null) { resources(run, made, props, ext, sub); if (par == null) root = made; }
				continue;
			}
			N n = byPath.get(path);
			if (n != null && s.attr("type") == null) { n.props.putAll(props); resources(run, n, props, ext, sub); continue; } // (an instance's child changed here)
			n = new N(path, par == null && !at.isEmpty() ? lastName(at) : name, s.attr("type"), up);
			n.props.putAll(props);
			n.file = file; n.ext = ext; n.sub = sub;
			resources(run, n, props, ext, sub);
			if (up != null) up.kids.add(n);
			byPath.put(path, n);
			if (par == null) root = n;
		}
		return root;
	}

	private static String lastName(String path) { int k = path.lastIndexOf('/'); return k < 0 ? path : path.substring(k + 1); }

	private static String join(String at, String local) {
		if (local == null || local.equals(".") || local.isEmpty()) return at.isEmpty() ? "." : at;
		return at.isEmpty() || at.equals(".") ? local : at + "/" + local;
	}

	/** The resources a node's properties name, as paths of the project (sub resources: their pictures) */
	private static void resources(Run run, N n, Map<String, Object> props, Map<String, String> ext, Map<String, GodotText.Section> sub) {
		for (Map.Entry<String, Object> e : props.entrySet()) {
			Object v = e.getValue();
			if (v instanceof GodotText.Call c && c.name.equals("ExtResource") && ext.get(c.first()) != null) n.res.put(e.getKey(), ext.get(c.first()));
			else if (v instanceof GodotText.Call c && c.name.equals("SubResource") && sub.get(c.first()) != null) {
				GodotText.Section s = sub.get(c.first());
				// an AtlasTexture: its atlas and region; a SpriteFrames: the first frame's picture
				Object atlas = s.props.get("atlas");
				if (atlas instanceof GodotText.Call a && a.name.equals("ExtResource") && ext.get(a.first()) != null) {
					n.res.put(e.getKey(), ext.get(a.first()));
					if (s.props.get("region") instanceof GodotText.Call r) n.props.put(e.getKey() + "#region", r);
				}
				if ("CanvasTexture".equals(s.attr("type"))) {
					// a CanvasTexture: its diffuse picture shown; its normal and specular maps for the lights
					Object[] d = picture(s.props.get("diffuse_texture"), ext, sub, 0);
					if (d != null) { n.res.put(e.getKey(), (String) d[0]); if (d[1] != null) n.props.put(e.getKey() + "#region", d[1]); }
					Object[] nm = picture(s.props.get("normal_texture"), ext, sub, 0);
					if (nm != null && nm[1] == null) n.props.put(e.getKey() + "#normal", nm[0]);
					Object[] sp = picture(s.props.get("specular_texture"), ext, sub, 0);
					if (sp != null && sp[1] == null) n.props.put(e.getKey() + "#specular", sp[0]);
				}
				Object anims = s.props.get("animations");
				if (anims != null) n.props.put(e.getKey() + "#frames", new Object[] {s, ext, sub, "sub@" + System.identityHashCode(s)});
				if (anims != null) {
					// the frame the node shows (its animation, its frame), else the first: a file, or an AtlasTexture's atlas and region
					Object shown = shownFrame(anims, props.get("animation"), props.get("frame"));
					Object[] pic = picture(shown, ext, sub, 0);
					if (pic == null) pic = picture(anims, ext, sub, 0);
					if (pic != null) {
						n.res.put(e.getKey(), (String) pic[0]);
						if (pic[1] != null) n.props.put(e.getKey() + "#region", pic[1]);
					}
				}
				if (s.attr("type") != null) n.props.put(e.getKey() + "#type", s.attr("type"));
				n.props.put(e.getKey() + "#section", s); // (a Curve's or Gradient's own values)
				// a Label's LabelSettings: its font size, text colour and outline stand for the theme's overrides (Godot reads them in
				// place of the theme's; their own defaults: 16, white, no outline, a white one)
				if (e.getKey().equals("label_settings") && "LabelSettings".equals(s.attr("type"))) {
					java.util.List<Object> white = java.util.List.of(1.0, 1.0, 1.0, 1.0);
					n.props.put("theme_override_font_sizes/font_size", s.props.get("font_size") instanceof Double d ? d : 16.0);
					n.props.put("theme_override_colors/font_color", s.props.get("font_color") instanceof GodotText.Call fc ? fc : new GodotText.Call("Color", white));
					n.props.put("theme_override_constants/outline_size", s.props.get("outline_size") instanceof Double d ? d : 0.0);
					n.props.put("theme_override_colors/font_outline_color", s.props.get("outline_color") instanceof GodotText.Call oc ? oc : new GodotText.Call("Color", white));
				}
				if (GodotBake.makes(s.attr("type"))) { String tres = GodotBake.tres(s, sub); if (tres != null) n.props.put(e.getKey() + "#bake", tres); }
				// (a texture Godot makes from a Gradient: its picture)
				BufferedImage made = GodotPolygons.gradient(s, sub);
				if (made != null) n.props.put(e.getKey() + "#image", made);
			}
		}
	}

	/** A SpriteFrames' frame a node shows: the texture of its animation's frame, or null (the first is taken then) */
	private static Object shownFrame(Object anims, Object animation, Object frame) {
		if (!(anims instanceof List<?> list) || animation == null) return null;
		for (Object a : list) {
			if (!(a instanceof Map<?, ?> m) || !String.valueOf(animation).equals(String.valueOf(m.get("name")))) continue;
			if (!(m.get("frames") instanceof List<?> frames) || frames.isEmpty()) return null;
			int i = frame instanceof Double d && d >= 0 && d < frames.size() ? (int) (double) d : 0;
			return frames.get(i) instanceof Map<?, ?> f ? f.get("texture") : null;
		}
		return null;
	}

	/** The first picture a value names: {file, region or null} for an ExtResource or an AtlasTexture sub resource; or null */
	private static Object[] picture(Object v, Map<String, String> ext, Map<String, GodotText.Section> sub, int depth) {
		if (v == null || depth > 8) return null;
		if (v instanceof GodotText.Call c) {
			if (c.name.equals("ExtResource")) return ext.get(c.first()) == null ? null : new Object[] {ext.get(c.first()), null};
			if (c.name.equals("SubResource")) {
				GodotText.Section s = sub.get(c.first());
				if (s == null) return null;
				if (s.props.get("atlas") instanceof GodotText.Call a && a.name.equals("ExtResource") && ext.get(a.first()) != null)
					return new Object[] {ext.get(a.first()), s.props.get("region") instanceof GodotText.Call r ? r : null};
				if ("CanvasTexture".equals(s.attr("type"))) return picture(s.props.get("diffuse_texture"), ext, sub, depth + 1);
				return null;
			}
			for (Object a : c.args) { Object[] r = picture(a, ext, sub, depth + 1); if (r != null) return r; }
		} else if (v instanceof List<?> l) { for (Object a : l) { Object[] r = picture(a, ext, sub, depth + 1); if (r != null) return r; } }
		else if (v instanceof Map<?, ?> m) { for (Object a : m.values()) { Object[] r = picture(a, ext, sub, depth + 1); if (r != null) return r; } }
		return null;
	}

	// ------------------------------------------------------------------------------------------------ places

	private static boolean control(N n) { return CONTROLS.contains(n.type) || CONTAINERS.contains(n.type) || n.props.containsKey("anchor_right") || n.props.containsKey("offset_right"); }

	/** Where each node is: a Control's rectangle on the card (anchors and offsets on its parent's), a Node2D's place */
	private static void place(Run run, N n, boolean[] rough) {
		N p = n.parent;
		if (!Boolean.FALSE.equals(n.get("visible")) && (p == null || p.shown)) n.shown = true; else n.shown = false;
		if (control(n)) {
			if (!n.placed) {
				double px, py, pw, ph;
				if (p != null && control(p)) { px = p.x; py = p.y; pw = p.w; ph = p.h; }
				else { px = p == null ? 0 : p.x; py = p == null ? 0 : p.y; pw = run.plan.width; ph = run.plan.height; }
				double l = px + num(n, "anchor_left", 0) * pw + off(n, "left"), r = px + num(n, "anchor_right", 0) * pw + off(n, "right");
				double t = py + num(n, "anchor_top", 0) * ph + off(n, "top"), b = py + num(n, "anchor_bottom", 0) * ph + off(n, "bottom");
				if (!n.props.containsKey("offset_right") && !n.props.containsKey("margin_right") && n.get("size") instanceof GodotText.Call sz) {
					double[] v = sz.numbers();
					double[] pos = n.get("position") instanceof GodotText.Call pc ? pc.numbers() : new double[] {0, 0};
					l = px + pos[0]; t = py + pos[1]; r = l + v[0]; b = t + v[1];
				}
				double[] min = minSize(n);
				n.x = l; n.y = t; n.w = Math.max(r - l, min[0]); n.h = Math.max(b - t, min[1]);
				if (p != null && !control(p) && p.basis != null) {
					// (a Control on a Node2D: placed, turned and scaled as the node is, its own rotation and scale after;
					// its rectangle the box round that, as a part's is upright)
					double[] pb = p.basis;
					double[] sc = n.get("scale") instanceof GodotText.Call c ? c.numbers() : new double[] {1, 1};
					double[] pv = n.get("pivot_offset") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 0};
					double ro = num(n, "rotation", 0), cos = Math.cos(ro), sin = Math.sin(ro);
					double la = cos * sc[0], lb = sin * sc[0], lc = -sin * sc[1], ld = cos * sc[1];
					double[] tb = {pb[0] * la + pb[2] * lb, pb[1] * la + pb[3] * lb, pb[0] * lc + pb[2] * ld, pb[1] * lc + pb[3] * ld};
					if (tb[0] != 1 || tb[1] != 0 || tb[2] != 0 || tb[3] != 1 || pb[0] != 1 || pb[1] != 0 || pb[2] != 0 || pb[3] != 1) {
						double lx = l - px + pv[0], ly = t - py + pv[1];
						double ox = px + pb[0] * lx + pb[2] * ly, oy = py + pb[1] * lx + pb[3] * ly;
						double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
						for (double[] k : new double[][] {{0, 0}, {n.w, 0}, {0, n.h}, {n.w, n.h}}) {
							double kx = k[0] - pv[0], ky = k[1] - pv[1];
							double x = ox + tb[0] * kx + tb[2] * ky, y = oy + tb[1] * kx + tb[3] * ky;
							x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y);
						}
						n.x = x0; n.y = y0; n.w = x1 - x0; n.h = y1 - y0;
					}
				}
				n.placed = true;
			}
			if (CONTAINERS.contains(n.type)) { lay(n); if (!n.kids.isEmpty()) rough[0] = true; }
		} else if (canvas(n)) {
			// (a canvas layer of its own: its offset, rotation and scale, not its parent's)
			double[] o = n.get("offset") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 0};
			n.x = o[0]; n.y = o[1];
			double[] sc = n.get("scale") instanceof GodotText.Call c ? c.numbers() : new double[] {1, 1};
			double r = num(n, "rotation", 0), cos = Math.cos(r), sin = Math.sin(r);
			n.basis = new double[] {cos * sc[0], sin * sc[0], -sin * sc[1], cos * sc[1]};
		} else {
			// (its position turned and scaled as its parent is; its own rotation and scale after its parent's)
			double[] pos = n.get("position") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 0};
			double px = pos.length > 0 && !Double.isNaN(pos[0]) ? pos[0] : 0, py = pos.length > 1 && !Double.isNaN(pos[1]) ? pos[1] : 0;
			double[] b = p == null || control(p) ? new double[] {1, 0, 0, 1} : p.basis;
			n.x = (p == null ? 0 : p.x) + b[0] * px + b[2] * py;
			n.y = (p == null ? 0 : p.y) + b[1] * px + b[3] * py;
			double[] sc = n.get("scale") instanceof GodotText.Call c ? c.numbers() : new double[] {1, 1};
			double r = num(n, "rotation", 0), cos = Math.cos(r), sin = Math.sin(r);
			double la = cos * sc[0], lb = sin * sc[0], lc = -sin * sc[1], ld = cos * sc[1];
			n.basis = new double[] {b[0] * la + b[2] * lb, b[1] * la + b[3] * lb, b[0] * lc + b[2] * ld, b[1] * lc + b[3] * ld};
		}
		for (N k : n.kids) place(run, k, rough);
	}

	private static double off(N n, String side) {
		Object v = n.get("offset_" + side);
		if (v == null) v = n.get("margin_" + side);
		return v instanceof Double d ? d : 0;
	}

	private static double num(N n, String key, double def) { return n.get(key) instanceof Double d ? d : def; }

	/**
	 * Godot's ground where nothing is drawn, the project's clear colour: a rectangle over the whole background, under
	 * everything (none when white). No picture: the import makes no card or background picture
	 */
	private static void ground(Run run, OBackground bg) {
		int c = run.plan.clearColour | 0xff000000;
		if (c == 0xffffffff) return;
		groundShape(bg, shapeId(bg), new Color(c), run.st.width, run.st.height);
		bg.changed = true;
	}

	/** The project's clear colour as the card's 3D space's sky (GODOT-NODES-SPEC-ja.md §13): the rectangle ground() made goes */
	private static void threeGround(Run run, OBackground bg, OCard cd) {
		bg.shapeList.removeIf(s -> "Clear Color".equals(s.name) && s.left == 0 && s.top == 0);
		int c = run.plan.clearColour;
		try { Scene3DWorld.of(cd, true).setSetting("skycolor", ((c >> 16) & 255) + "," + ((c >> 8) & 255) + "," + (c & 255)); }
		catch (xTalkException e) { run.rep.notes.add("the clear colour could not be the 3D space's: " + e.getMessage()); }
		cd.changed = true;
	}

	/**
	 * The 3D space of a card is drawn over its background's picture and under the background's parts: the clear colour's
	 * rectangle there hid the 3D of every scene laid out with 3D nodes (the 140 Godot demos' 3D ones showed only their 2D). With
	 * a card in 3D the rectangle goes to the cards without 3D, under their parts and sprites; the 3D cards have Godot's ground
	 * in their space (space: the clear colour, the environment's colour or sky)
	 */
	private static void own3D(Run run, OBackground bg) {
		boolean any = false;
		for (OCard cd : run.st.cdCacheList) if (cd.world3d != null) any = true;
		if (!any) return;
		OShape ground = null;
		for (OShape s : bg.shapeList) if ("Clear Color".equals(s.name) && s.left == 0 && s.top == 0) ground = s;
		if (ground == null) return;
		bg.shapeList.remove(ground);
		bg.changed = true;
		for (OCard cd : run.st.cdCacheList) {
			if (cd.world3d != null) continue;
			groundShape(cd, shapeId(cd), ground.fillColor, run.st.width, run.st.height);
			cd.spriteLayer++; // (the sprites stay over it)
			cd.changed = true;
		}
	}

	/** A rectangle of one colour over the whole card or background, under its parts, named "Clear Color" */
	private static OShape groundShape(OCardBase owner, int id, Color c, int w, int h) {
		OShape s = OShape.create(owner, id, "rectangle");
		s.left = 0; s.top = 0; s.width = Math.max(1, w); s.height = Math.max(1, h);
		s.fillColor = c; s.strokeColor = null;
		s.name = "Clear Color";
		s.layer = 0;
		owner.shapeList.add(0, s);
		return s;
	}

	// ------------------------------------------------------------------------------------------------ lights

	/**
	 * The lights of a scene's own canvas (GodotLights): its CanvasModulate, its PointLight2D and DirectionalLight2D shown and
	 * enabled, its LightOccluder2D's outlines; null when it has none
	 */
	private static GodotLights lights(Run run, Scene sc, java.util.Collection<N> nodes) {
		GodotLights g = new GodotLights();
		g.smooth = run.plan.smoothTextures;
		int count = 0;
		for (N n : nodes) {
			if (canvasLayer(n) != 0 || !n.shown) continue;
			switch (n.type) {
				case "CanvasModulate": {
					Color c = colour(n.get("color") instanceof GodotText.Call cc ? cc : null, Color.WHITE);
					g.ambient = new double[] {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
					break;
				}
				case "PointLight2D": case "DirectionalLight2D": {
					if (Boolean.FALSE.equals(n.get("enabled"))) continue;
					GodotLights.Light l;
					if (n.type.equals("PointLight2D")) {
						BufferedImage tex = picture(run, n, "texture");
						if (tex == null) { run.rep.notes.add(n.path + ": a light without a texture HyperZebra reads: left out"); continue; }
						double[] of = n.get("offset") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 0};
						l = g.point(tex, new java.awt.geom.AffineTransform(n.basis[0], n.basis[1], n.basis[2], n.basis[3], n.x, n.y), of, num(n, "texture_scale", 1));
						if (l == null) continue;
						l.height = num(n, "height", 0);
					} else {
						l = g.everywhere();
						l.height = Math.max(0, Math.min(1, num(n, "height", 0)));
						// (it shines down the stage turned as its node is)
						double len = Math.hypot(n.basis[2], n.basis[3]);
						if (len > 0) { l.dx = n.basis[2] / len; l.dy = n.basis[3] / len; }
					}
					double[] c = n.get("color") instanceof GodotText.Call cc ? cc.numbers() : new double[] {1, 1, 1, 1};
					double e = num(n, "energy", 1);
					l.r = c[0] * e; l.g = c[1] * e; l.b = c[2] * e; l.a = c.length > 3 ? c[3] : 1;
					l.mode = (int) num(n, "blend_mode", 0);
					l.itemMask = (int) num(n, "range_item_cull_mask", 1);
					l.shadowMask = (int) num(n, "shadow_item_cull_mask", 1);
					l.shadows = Boolean.TRUE.equals(n.get("shadow_enabled"));
					if (num(n, "shadow_filter", 0) > 0) l.softness = num(n, "shadow_filter_smooth", 0) + 1.5; // (PCF: about a pixel and a half besides)
					if (n.get("shadow_color") instanceof GodotText.Call sc2) { double[] v = sc2.numbers(); if (v.length >= 4) l.shadowColour = v; }
					count++;
					break;
				}
				case "LightOccluder2D": {
					GodotText.Section o = section(run, n, "occluder");
					if (o == null || !(o.props.get("polygon") instanceof GodotText.Call pc)) continue;
					double[] v = pc.numbers();
					GodotLights.Occluder oc = new GodotLights.Occluder();
					oc.pts = new double[v.length - v.length % 2];
					for (int i = 0; i + 1 < v.length; i += 2) {
						oc.pts[i] = n.x + n.basis[0] * v[i] + n.basis[2] * v[i + 1];
						oc.pts[i + 1] = n.y + n.basis[1] * v[i] + n.basis[3] * v[i + 1];
					}
					oc.closed = !Boolean.FALSE.equals(o.props.get("closed"));
					oc.mask = (int) num(n, "occluder_light_mask", 1);
					g.occluders.add(oc);
					break;
				}
				default: break;
			}
		}
		if (!g.lights()) return null;
		run.rep.notes.add(sc.path + ": " + (count == 0 ? "its CanvasModulate" : count == 1 ? "its light" : "its " + count + " lights") + " drawn into the pictures as they are when the scene opens (they do not move with the sprites)");
		return g;
	}

	/** Whether the scene's lights reach a node: on its own canvas, its material (or its parent's, when it uses that) not unshaded */
	private static boolean lit(Run run, N n) {
		if (run.lights == null || canvasLayer(n) != 0) return false;
		for (N up = n; up != null; up = up.parent) {
			if (up.get("material#section") instanceof GodotText.Section m) return !(m.props.get("light_mode") instanceof Double d && d == 1);
			if (!Boolean.TRUE.equals(up.get("use_parent_material"))) break;
		}
		return true;
	}

	private static int lightMask(N n) { return (int) num(n, "light_mask", 1); }

	/**
	 * How a node goes over what is under it (BlendModes): its CanvasItemMaterial's blend_mode, or its parent's when it uses
	 * that (use_parent_material): 1 add, 3 multiply; mix and premultiplied alpha copy. Subtract (2) is drawn as mix, noted: no
	 * HyperZebra mode takes away (the page's canvas has none).
	 */
	private static int blend(Run run, N n) {
		for (N up = n; up != null; up = up.parent) {
			GodotText.Section m = section(run, up, "material");
			if (m != null) {
				int b = m.props.get("blend_mode") instanceof Double d ? (int) (double) d : 0;
				if (b == 2) run.rep.notes.add(n.path + ": its material's subtract blend drawn as mix (HyperZebra has no subtract)");
				return b == 1 ? BlendModes.ADD : b == 3 ? BlendModes.MULTIPLY : BlendModes.COPY;
			}
			if (!Boolean.TRUE.equals(up.get("use_parent_material"))) break;
		}
		return BlendModes.COPY;
	}

	/** A CanvasTexture's normal and specular maps (and its specular colour and shininess) for a node's picture; null without a normal map */
	private static GodotLights.Surface surface(Run run, N n, String key, BufferedImage img) {
		if (!(n.get(key + "#normal") instanceof String f)) return null;
		// (a part of the picture shown, a region or a frame of a sheet: its normal map is the whole file's, left out)
		if (n.props.containsKey(key + "#region") || Boolean.TRUE.equals(n.get("region_enabled")) || num(n, "hframes", 1) > 1 || num(n, "vframes", 1) > 1) return null;
		File file = new File(run.plan.folder, f);
		GodotLights.Surface s = new GodotLights.Surface();
		try { s.normal = file.isFile() ? MediaFiles.readPicture(file) : null; } catch (IOException | RuntimeException e) { s.normal = null; }
		if (s.normal == null) { run.rep.notes.add(n.path + ": its normal map " + f + " is not read: lit without it"); return null; }
		run.used.add(f);
		if (n.get(key + "#specular") instanceof String sf) {
			try { s.specular = MediaFiles.readPicture(new File(run.plan.folder, sf)); } catch (IOException | RuntimeException e) { s.specular = null; }
			if (s.specular != null) run.used.add(sf);
		}
		if (n.get(key + "#section") instanceof GodotText.Section ct) {
			if (ct.props.get("specular_color") instanceof GodotText.Call c) { double[] v = c.numbers(); if (v.length >= 3) s.specularColour = new double[] {v[0], v[1], v[2]}; }
			if (ct.props.get("specular_shininess") instanceof Double d) s.shininess = d;
		}
		return s;
	}

	/** A picture drawn by a transform (its pixels to the stage) into the stage rectangle keep, at the stage's pixels */
	private static BufferedImage onStage(BufferedImage img, java.awt.geom.AffineTransform at, java.awt.Rectangle keep, boolean smooth) {
		BufferedImage out = new BufferedImage(Math.max(1, keep.width), Math.max(1, keep.height), BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = out.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, smooth ? java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR : java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
		g.translate(-keep.x, -keep.y);
		g.drawImage(img, at, null);
		g.dispose();
		return out;
	}

	/** A transform for a map of another size drawn over the same place as the picture img */
	private static java.awt.geom.AffineTransform sized(java.awt.geom.AffineTransform at, BufferedImage map, BufferedImage img) {
		java.awt.geom.AffineTransform t = new java.awt.geom.AffineTransform(at);
		t.scale(img.getWidth() / (double) map.getWidth(), img.getHeight() / (double) map.getHeight());
		return t;
	}

	/** A shape the scene's lights reach: its picture lit made its texture (drawn within its outline) */
	private static void litShape(Run run, N n, OShape s) throws IOException {
		if (!lit(run, n) || (long) s.width * s.height > 1 << 24) return;
		BufferedImage img = new BufferedImage(s.width, s.height, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = img.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		try { s.render(g); } catch (RuntimeException e) { return; } finally { g.dispose(); }
		img = run.lights.bake(img, java.awt.geom.AffineTransform.getTranslateInstance(s.left, s.top), lightMask(n));
		java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
		javax.imageio.ImageIO.write(img, "png", png);
		s.texturePng = png.toByteArray();
		s.stretchTexture = true;
		if (s.fillColor == null) s.fillColor = Color.WHITE;
	}

	// ------------------------------------------------------------------------------------------------ drawing order

	/** One turn of Godot's drawing: a node's own drawing (piece -1), or a piece of a TileMapLayer's tiles (y-sorted: the rows between two nodes) */
	private static final class Turn {
		final N n; final int piece; final double canvas, z;
		Turn(N n, int piece, double z) { this.n = n; this.piece = piece; this.canvas = canvasLayer(n); this.z = z; }
	}

	/** A node of a y-sorted group (ySortGroup): its z without its own z_index, its y, its place in the tree */
	private record Member(N n, double zParent, double y, int index, boolean flat) {}

	private static boolean ySorted(N n) { return Boolean.TRUE.equals(n.get("y_sort_enabled")); }
	private static boolean tileLayer(N n) { return n.type.equals("TileMapLayer"); }

	/** A node's z on its canvas: its z_index, and its parent's when z_as_relative (Godot's default) */
	private static double z(N n, double zParent) {
		return (Boolean.FALSE.equals(n.get("z_as_relative")) ? 0 : zParent) + num(n, "z_index", 0);
	}

	/** The z a node's children are relative to: its own, a CanvasItem's (a Node or a CanvasLayer is none: they start again at 0) */
	private static double zOfChildren(N n, double z) { return n.type.equals("Node") || canvas(n) ? 0 : z; }

	/**
	 * Godot's drawing order of a scene's nodes: by canvas layer, then z (z_index), then as the tree draws them (a node, then
	 * its children; a y-sorted node's children, with the children of those y-sorted too, by their y and then the tree; a
	 * y-sorted TileMapLayer's rows among them, in pieces). Every node is in it once; a TileMapLayer also has its pieces.
	 */
	private static List<Turn> drawOrder(N root) {
		List<Turn> out = new ArrayList<>();
		walk(root, 0, out, null);
		out.sort(java.util.Comparator.comparingDouble((Turn t) -> t.canvas).thenComparingDouble(t -> t.z)); // (stable: the tree's order kept)
		return out;
	}

	/** The turns of a node and its children; pieces gets each TileMapLayer's cuts (null: not kept) */
	private static void walk(N n, double zParent, List<Turn> out, Map<N, double[]> pieces) {
		double z = z(n, zParent);
		out.add(new Turn(n, -1, z));
		if (!ySorted(n)) {
			if (tileLayer(n)) out.add(new Turn(n, 0, z));
			for (N k : n.kids) walk(k, zOfChildren(n, z), out, pieces);
			return;
		}
		// a y-sorted node: its children and theirs sorted together by y; its TileMapLayers' rows (its own too) in pieces among them
		List<Member> group = new ArrayList<>();
		gather(n, zOfChildren(n, z), group);
		List<Member> rows = new ArrayList<>(), others = new ArrayList<>();
		if (tileLayer(n)) rows.add(new Member(n, zParent, n.y, -1, true));
		for (Member m : group) (tileLayer(m.n) && m.flat ? rows : others).add(m);
		others.sort((a, b) -> a.y != b.y ? Double.compare(a.y, b.y) : Integer.compare(a.index, b.index));
		for (Member r : rows) {
			// (a row of tiles comes after a node above it, and after one at its y that is before the layer in the tree)
			double[] cuts = new double[others.size()];
			for (int i = 0; i < cuts.length; i++) { Member o = others.get(i); cuts[i] = o.y + (o.index < r.index ? -1e-6 : 1e-6); }
			r.n.props.put("#cuts", cuts);
			if (r.n != n) out.add(new Turn(r.n, -1, z(r.n, r.zParent)));
		}
		for (int i = 0; i <= others.size(); i++) {
			for (Member r : rows) out.add(new Turn(r.n, i, r.n == n ? z : z(r.n, r.zParent)));
			if (i == others.size()) break;
			Member o = others.get(i);
			if (o.flat) out.add(new Turn(o.n, -1, z(o.n, o.zParent)));
			else walk(o.n, o.zParent, out, pieces);
		}
	}

	/** A y-sorted node's children into group, with the children of those that are y-sorted themselves (flat: drawn as their own turn) */
	private static void gather(N parent, double zParent, List<Member> group) {
		for (N k : parent.kids) {
			boolean flat = ySorted(k);
			group.add(new Member(k, zParent, k.y, group.size(), flat));
			if (flat) gather(k, zOfChildren(k, z(k, zParent)), group);
		}
	}

	/** The 2D nodes HyperZebra draws in the card's sprite layer as Godot does: sprites, tile layers, a parallax layer repeated */
	private static boolean inSpriteLayer(Turn t) {
		if (t.piece >= 0) return true;
		String type = t.n.type;
		return type.equals("Sprite2D") || type.equals("AnimatedSprite2D") || type.equals("TileMap") || mirrored(t.n)
			|| type.equals("CPUParticles2D") || type.equals("GPUParticles2D");
	}

	/**
	 * The depths of what the sprite layer draws (SpriteLayer: by depth), from the first turn it draws to the last: by
	 * canvas layer, z and turn (the canvas layer ten thousand apart, the turns a ten thousandth); the polygons and lines
	 * Godot draws among them are drawn in it too (made sprites). The first turn the sprite layer draws (-1: none).
	 */
	private static int sprites(Run run, Scene sc, List<Turn> turns) {
		run.depths.clear(); run.tilePieces.clear(); run.tileDepths.clear(); run.asSprites.clear();
		int first = -1, last = -1;
		for (int i = 0; i < turns.size(); i++) if (inSpriteLayer(turns.get(i))) { if (first < 0) first = i; last = i; }
		if (first < 0) return -1;
		int rank = 0, over = 0;
		for (int i = first; i <= last; i++) {
			Turn t = turns.get(i);
			boolean shape = t.piece < 0 && (t.n.type.equals("Polygon2D") || t.n.type.equals("Line2D"));
			if (!inSpriteLayer(t) && !shape) {
				if (t.n.shown && (t.n.type.equals("ColorRect") || t.n.type.equals("TextureRect") || t.n.type.equals("Label") || BUTTON_TYPES.contains(t.n.type))) over++;
				continue;
			}
			double d = t.canvas * 10000 + t.z + Math.min(9999, ++rank) / 10000.0;
			if (t.piece >= 0) {
				double[][] p = run.tilePieces.computeIfAbsent(t.n.path, k -> {
					double[] cuts = t.n.get("#cuts") instanceof double[] c ? c : new double[0];
					return new double[][] {cuts, new double[cuts.length + 1]};
				});
				if (t.piece < p[1].length) p[1][t.piece] = d;
			} else if (t.n.type.equals("TileMap")) run.tileDepths.put(t.n.path, d);
			else run.depths.put(t.n, d);
			if (shape) run.asSprites.add(t.n);
		}
		if (over > 0) run.rep.notes.add(sc.path + ": " + over + (over == 1 ? " control Godot draws among the sprites and tiles is" : " controls Godot draws among the sprites and tiles are") + " over them all here (HyperZebra draws parts over or under the sprite layer)");
		return first;
	}

	/** A sprite's depth in the sprite layer (sprites): where Godot draws it, else its z_index */
	private static double spriteDepth(Run run, N n) {
		Double d = run.depths.get(n);
		return d != null ? d : num(n, "z_index", 0);
	}

	/** The modulate Godot draws a node with (ARGB): its self_modulate times its own and its parents' modulate (to its CanvasLayer) */
	private static int modulate(N n) {
		int m = EngineMaps2D.colour(n.get("self_modulate"), 0xffffffff);
		for (N at = n; at != null && !canvas(at); at = at.parent) m = EngineMaps2D.times(m, EngineMaps2D.colour(at.get("modulate"), 0xffffffff));
		return m;
	}
	/** {@link #modulate} as fractions, not rounded to bytes (a particle's opacity: 0.5 is 50, not 50.196): r, g, b, a */
	private static double[] modulateExact(N n) {
		double[] m = {1, 1, 1, 1};
		java.util.function.Consumer<Object> times = v -> {
			if (!(v instanceof GodotText.Call c) || !c.name.equals("Color")) return;
			double[] k = c.numbers();
			if (k.length < 3) return;
			for (int i = 0; i < 4; i++) m[i] *= Math.max(0, Math.min(1, i < k.length ? k[i] : 1));
		};
		times.accept(n.get("self_modulate"));
		for (N at = n; at != null && !canvas(at); at = at.parent) times.accept(at.get("modulate"));
		return m;
	}
	/** A picture with a colour multiplied into it */
	private static BufferedImage tinted(BufferedImage img, int tint) {
		int w = img.getWidth(), h = img.getHeight();
		int[] px = img.getRGB(0, 0, w, h, null, 0, w);
		for (int i = 0; i < px.length; i++) px[i] = EngineMaps2D.times(px[i], tint);
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		out.setRGB(0, 0, w, h, px, 0, w);
		return out;
	}

	/** A path through n points (x, y, x, y…) less (x0, y0), closed; backwards when asked */
	private static void path(StringBuilder d, double[] p, int n, double x0, double y0, boolean back) {
		for (int k = 0; k < n; k++) {
			int i = back ? n - 1 - k : k;
			d.append(k == 0 ? "M " : " L ").append(fmt(p[i * 2] - x0)).append(',').append(fmt(p[i * 2 + 1] - y0));
		}
		d.append(" Z");
	}
	/** Twice the signed area of n points (x, y, x, y…) */
	private static double area(double[] p, int n) {
		double a = 0;
		for (int i = 0; i < n; i++) { int j = (i + 1) % n; a += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1]; }
		return a;
	}
	/** A Polygon2D's polygons (lists of its points' numbers) */
	private static List<int[]> indexLists(Object v) {
		List<int[]> out = new ArrayList<>();
		if (v instanceof List<?> l) for (Object o : l) if (o instanceof GodotText.Call c) {
			double[] n = c.numbers();
			int[] list = new int[n.length];
			for (int i = 0; i < n.length; i++) list[i] = (int) n[i];
			if (list.length >= 3) out.add(list);
		}
		return out;
	}

	/**
	 * A Polygon2D's texture on its shape (GodotPolygons): the picture Godot shows in the shape's rectangle, stretched to it.
	 * Its uv (one for each point) or else its points, through texture_offset, _rotation and _scale, say which texture pixel
	 * each point shows; texture_repeat and texture_filter (the node's, its parents', the project's) how it is read.
	 */
	private static void texture(Run run, N n, OShape s, double[] local, double[] at, int count, double[] outerLocal, double[] outer, List<int[]> polys) throws IOException {
		boolean has = n.res.containsKey("texture") || n.get("texture#image") != null;
		if (!has) {
			if (n.get("texture#type") instanceof String type) run.rep.notes.add(n.path + ": its texture (" + type + ") is not drawn here: the polygon shows its colour");
			return;
		}
		BufferedImage tex = picture(run, n, "texture");
		if (tex == null) return;
		if ((long) s.width * s.height > 1 << 24) { run.rep.notes.add(n.path + ": the polygon is too large to draw its texture: it shows its colour"); return; }
		double[] ofs = n.get("texture_offset") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 0};
		double[] scale = n.get("texture_scale") instanceof GodotText.Call c ? c.numbers() : new double[] {1, 1};
		double tr = num(n, "texture_rotation", 0), tc = Math.cos(tr), ts = Math.sin(tr);
		double[] uvIn = n.get("uv") instanceof GodotText.Call c ? c.numbers() : new double[0];
		boolean own = outer == null && uvIn.length / 2 == count;
		int all = count + (outer == null ? 0 : 4);
		double[] pts = new double[all * 2], uv = new double[all * 2];
		for (int i = 0; i < all; i++) {
			boolean corner = i >= count;
			double bx = corner ? outerLocal[(i - count) * 2] : own ? uvIn[i * 2] : local[i * 2];
			double by = corner ? outerLocal[(i - count) * 2 + 1] : own ? uvIn[i * 2 + 1] : local[i * 2 + 1];
			uv[i * 2] = scale[0] * (tc * bx - ts * by + ofs[0]);
			uv[i * 2 + 1] = scale[1] * (ts * bx + tc * by + ofs[1]);
			pts[i * 2] = corner ? outer[(i - count) * 2] : at[i * 2];
			pts[i * 2 + 1] = corner ? outer[(i - count) * 2 + 1] : at[i * 2 + 1];
		}
		int repeat = run.plan.textureRepeat; boolean smooth = run.plan.smoothTextures;
		for (N up = n; up != null; up = up.parent) { int r = (int) num(up, "texture_repeat", 0); if (r > 0) { repeat = r == 2 ? GodotPolygons.REPEAT : r == 3 ? GodotPolygons.MIRROR : GodotPolygons.CLAMP; break; } }
		for (N up = n; up != null; up = up.parent) { int f = (int) num(up, "texture_filter", 0); if (f > 0) { smooth = f == 2 || f == 4 || f == 6; break; } }
		Color c = s.fillColor == null ? Color.WHITE : s.fillColor;
		BufferedImage img = GodotPolygons.draw(pts, uv, outer == null && !polys.isEmpty() ? polys : null, tex, repeat, smooth, c.getRGB(),
			s.left - n.x, s.top - n.y, s.width, s.height);
		java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
		javax.imageio.ImageIO.write(img, "png", png);
		s.texturePng = png.toByteArray();
		s.stretchTexture = true;
	}

	/**
	 * A Line2D: a shape the size of what Godot draws for it, its picture that (GodotLines: the strip along its points, its
	 * joints, ends, width curve, gradient and texture), turned and scaled as the node and its parents are
	 */
	private static void line(Run run, OCard cd, N n, double[] v, int count) throws IOException {
		GodotLines.Line l = new GodotLines.Line();
		l.points = java.util.Arrays.copyOf(v, count * 2);
		l.closed = Boolean.TRUE.equals(n.get("closed"));
		l.width = num(n, "width", 10);
		l.sharpLimit = num(n, "sharp_limit", 2);
		l.roundPrecision = Math.max(1, (int) num(n, "round_precision", 8));
		l.joint = (int) num(n, "joint_mode", 0);
		l.beginCap = (int) num(n, "begin_cap_mode", 0);
		l.endCap = (int) num(n, "end_cap_mode", 0);
		l.colour = colour(n.get("default_color") instanceof GodotText.Call c ? c : null, new Color(0.4f, 0.5f, 1f)).getRGB();
		l.widthCurve = GodotLines.Curve.of(section(run, n, "width_curve"));
		l.gradient = GodotLines.Gradient.of(section(run, n, "gradient"));
		BufferedImage tex = null;
		int mode = (int) num(n, "texture_mode", 0);
		if (mode != GodotLines.TEXTURE_NONE && (n.res.containsKey("texture") || n.get("texture#image") != null)) {
			tex = picture(run, n, "texture");
			if (tex != null) { l.textureMode = mode; l.tileAspect = tex.getWidth() / (double) tex.getHeight(); }
		} else if (n.get("texture#type") instanceof String type && mode != GodotLines.TEXTURE_NONE)
			run.rep.notes.add(n.path + ": its texture (" + type + ") is not drawn here: the line shows its colour");
		GodotLines.Mesh m = GodotLines.build(l);
		if (m.corners == 0) { run.notMade.merge("Line2D (no length)", 1, Integer::sum); return; }
		double[] bs = n.basis; // (its rotation and scale, and its parents')
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (int i = 0; i < m.points; i++) {
			double x = m.pts[i * 2], y = m.pts[i * 2 + 1];
			m.pts[i * 2] = n.x + bs[0] * x + bs[2] * y; m.pts[i * 2 + 1] = n.y + bs[1] * x + bs[3] * y;
			minX = Math.min(minX, m.pts[i * 2]); maxX = Math.max(maxX, m.pts[i * 2]); minY = Math.min(minY, m.pts[i * 2 + 1]); maxY = Math.max(maxY, m.pts[i * 2 + 1]);
		}
		int left = (int) Math.floor(minX), top = (int) Math.floor(minY), w = Math.max(1, (int) Math.ceil(maxX) - left), h = Math.max(1, (int) Math.ceil(maxY) - top);
		if ((long) w * h > 1 << 24) { run.notMade.merge("Line2D (too large)", 1, Integer::sum); return; }
		int repeat = run.plan.textureRepeat; boolean smooth = run.plan.smoothTextures;
		for (N up = n; up != null; up = up.parent) { int r = (int) num(up, "texture_repeat", 0); if (r > 0) { repeat = r == 2 ? GodotPolygons.REPEAT : r == 3 ? GodotPolygons.MIRROR : GodotPolygons.CLAMP; break; } }
		for (N up = n; up != null; up = up.parent) { int f = (int) num(up, "texture_filter", 0); if (f > 0) { smooth = f == 2 || f == 4 || f == 6; break; } }
		BufferedImage img = GodotLines.draw(m, tex, repeat, smooth, modulate(n), left, top, w, h);
		OShape s = OShape.create(cd, shapeId(cd), "polygon");
		s.pathData = "M 0,0 L " + w + ",0 L " + w + "," + h + " L 0," + h + " Z";
		s.left = left; s.top = top; s.width = w; s.height = h;
		s.fillColor = Color.WHITE; s.strokeColor = null;
		java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
		javax.imageio.ImageIO.write(img, "png", png);
		s.texturePng = png.toByteArray();
		s.stretchTexture = true;
		s.name = n.name;
		s.blendMode = blend(run, n);
		s.layer = cd.partsList.size();
		cd.shapeList.add(s);
		done(cd, n, s, "shape", s.name, cd.shapeList.stream().filter(x -> x != s && x.name.equalsIgnoreCase(s.name)).count() == 0);
		litShape(run, n, s);
		if (run.asSprites.contains(n)) asSprite(run, cd, n, s);
	}

	/**
	 * A shape Godot draws among the sprite layer's pictures (a shadow polygon between the floor and the walls) made a
	 * sprite of its picture, at its depth there: the sprite layer draws it in its turn
	 */
	private static void asSprite(Run run, OCard cd, N n, OShape s) throws IOException {
		if ((long) s.width * s.height > 1 << 24) return;
		BufferedImage img = new BufferedImage(s.width, s.height, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = img.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		try { s.render(g); } catch (RuntimeException e) { return; } finally { g.dispose(); } // (left a shape over the sprites)
		cd.shapeList.remove(s);
		int icon = iconOf(run, n.file + "#" + n.path + "#shape@" + System.identityHashCode(n), n.name, img);
		OSprite sp = SpriteLayer.create(cd, n.name);
		sp.icon = Integer.toString(icon);
		sp.x = s.left + s.width / 2.0; sp.y = s.top + s.height / 2.0;
		sp.depth = spriteDepth(run, n);
		sp.blendMode = s.blendMode;
		done(cd, n, sp, "sprite", sp.name, cd.sprites.stream().filter(x -> x != sp && x.name.equalsIgnoreCase(sp.name)).count() == 0);
		if (!n.shown) sp.setVisibleInternal(false);
	}

	/** How far apart a parallax layer's copies are (ParallaxLayer motion_mirroring, Parallax2D repeat_size; 0: not repeated that way) */
	private static double[] repeatSize(N n) {
		String key = n.type.equals("ParallaxLayer") ? "motion_mirroring" : n.type.equals("Parallax2D") ? "repeat_size" : null;
		double[] v = key != null && n.get(key) instanceof GodotText.Call c ? c.numbers() : new double[0];
		return v.length >= 2 && !Double.isNaN(v[0]) && !Double.isNaN(v[1]) ? new double[] {Math.max(0, v[0]), Math.max(0, v[1])} : new double[] {0, 0};
	}

	private static boolean mirrored(N n) { double[] r = repeatSize(n); return r[0] > 0 || r[1] > 0; }

	/**
	 * A parallax layer Godot repeats (motion_mirroring, repeat_size) made a picture layer repeated as it is: one period of
	 * what its sprites show (the copies that reach into it drawn too) its picture, moving by its motion_scale times its
	 * ParallaxBackground's scroll_base_scale (a Parallax2D: its scroll_scale, flowing by its autoscroll)
	 */
	private static void repeated(Run run, OCard cd, N n) throws IOException {
		double[] rep = repeatSize(n);
		List<N> kids = new ArrayList<>();
		ArrayDeque<N> todo = new ArrayDeque<>(n.kids);
		while (!todo.isEmpty()) {
			N k = todo.poll();
			if (k.type.equals("Sprite2D") || k.type.equals("AnimatedSprite2D")) kids.add(k);
			todo.addAll(k.kids);
		}
		List<BufferedImage> imgs = new ArrayList<>(); List<java.awt.geom.AffineTransform> places = new ArrayList<>();
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (N k : kids) {
			if (!k.shown) continue;
			BufferedImage img = shownPicture(run, k);
			if (img == null) continue;
			double[] of = k.get("offset") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 0};
			boolean centered = !Boolean.FALSE.equals(k.get("centered"));
			java.awt.geom.AffineTransform at = new java.awt.geom.AffineTransform(k.basis[0], k.basis[1], k.basis[2], k.basis[3], k.x - n.x, k.y - n.y);
			at.translate(of[0] - (centered ? img.getWidth() / 2.0 : 0), of[1] - (centered ? img.getHeight() / 2.0 : 0));
			if (Boolean.TRUE.equals(k.get("flip_h"))) { at.translate(img.getWidth(), 0); at.scale(-1, 1); }
			if (Boolean.TRUE.equals(k.get("flip_v"))) { at.translate(0, img.getHeight()); at.scale(1, -1); }
			java.awt.geom.Rectangle2D b = at.createTransformedShape(new java.awt.Rectangle(img.getWidth(), img.getHeight())).getBounds2D();
			minX = Math.min(minX, b.getMinX()); minY = Math.min(minY, b.getMinY()); maxX = Math.max(maxX, b.getMaxX()); maxY = Math.max(maxY, b.getMaxY());
			imgs.add(img); places.add(at);
			k.props.put("#inPicture", true);
			k.kind = "picture";
		}
		if (imgs.isEmpty()) return;
		double x0 = rep[0] > 0 ? 0 : Math.floor(minX), y0 = rep[1] > 0 ? 0 : Math.floor(minY);
		int w = (int) Math.ceil(rep[0] > 0 ? rep[0] : maxX - x0), h = (int) Math.ceil(rep[1] > 0 ? rep[1] : maxY - y0);
		if (w <= 0 || h <= 0 || (long) w * h > 1 << 24) { run.rep.notes.add(n.path + ": its repeated picture is too large: its sprites are drawn once"); for (N k : kids) { k.props.remove("#inPicture"); k.kind = ""; } return; }
		BufferedImage tile = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = tile.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, run.plan.smoothTextures ? java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR : java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
		// (the copies that reach into the period: content wider than it overlaps itself, as Godot draws it)
		int kx0 = rep[0] > 0 ? (int) Math.floor(-maxX / rep[0]) : 0, kx1 = rep[0] > 0 ? (int) Math.ceil((w - minX) / rep[0]) : 0;
		int ky0 = rep[1] > 0 ? (int) Math.floor(-maxY / rep[1]) : 0, ky1 = rep[1] > 0 ? (int) Math.ceil((h - minY) / rep[1]) : 0;
		if ((long) (kx1 - kx0 + 1) * (ky1 - ky0 + 1) > 4096) { kx0 = Math.max(kx0, -32); kx1 = Math.min(kx1, 32); ky0 = Math.max(ky0, -32); ky1 = Math.min(ky1, 32); }
		for (int i = 0; i < imgs.size(); i++)
			for (int ky = ky0; ky <= ky1; ky++) for (int kx = kx0; kx <= kx1; kx++) {
				java.awt.geom.AffineTransform at = java.awt.geom.AffineTransform.getTranslateInstance(kx * rep[0] - x0, ky * rep[1] - y0);
				at.concatenate(places.get(i));
				g.drawImage(imgs.get(i), at, null);
			}
		g.dispose();
		int icon = iconOf(run, n.file + "#" + n.path + "#repeated@" + System.identityHashCode(n), n.name, tile);
		OPictureLayer l = PictureLayers.create(cd, n.name, Integer.toString(icon));
		l.originX = n.x + x0; l.originY = n.y + y0;
		l.repeat = rep[0] > 0 && rep[1] > 0 ? "xy" : rep[0] > 0 ? "x" : "y";
		l.depth = spriteDepth(run, n);
		double[] scale = {1, 1};
		if (n.type.equals("Parallax2D")) {
			if (n.get("scroll_scale") instanceof GodotText.Call c && c.numbers().length >= 2) scale = c.numbers();
			if (n.get("autoscroll") instanceof GodotText.Call c && c.numbers().length >= 2) { l.scrollSpeedX = c.numbers()[0]; l.scrollSpeedY = c.numbers()[1]; }
		} else {
			double[] ms = n.get("motion_scale") instanceof GodotText.Call c && c.numbers().length >= 2 ? c.numbers() : new double[] {1, 1};
			double[] base = n.parent != null && n.parent.get("scroll_base_scale") instanceof GodotText.Call c && c.numbers().length >= 2 ? c.numbers() : new double[] {1, 1};
			scale = new double[] {ms[0] * base[0], ms[1] * base[1]};
		}
		l.parallaxX = scale[0]; l.parallaxY = scale[1];
		if (!n.shown) l.setVisibleInternal(false);
		n.kind = "picture layer";
		n.part = "pictureLayer2D " + GodotDraft.quote(n.name);
		run.rep.taken.add(n.path + " → a picture layer repeated " + (l.repeat.equals("xy") ? "across and down" : l.repeat.equals("x") ? "across" : "down") + " (" + imgs.size() + (imgs.size() == 1 ? " sprite drawn in it)" : " sprites drawn in it)"));
	}

	/** The picture a Sprite2D or AnimatedSprite2D shows: its frame of the sheet, its region, its modulate multiplied in; or null */
	private static BufferedImage shownPicture(Run run, N n) {
		String key = n.type.equals("Sprite2D") ? "texture" : "sprite_frames";
		BufferedImage img = picture(run, n, key);
		if (img == null) return null;
		int hf = Math.max(1, (int) num(n, "hframes", 1)), vf = Math.max(1, (int) num(n, "vframes", 1));
		if (hf > 1 || vf > 1) {
			int fr = (int) num(n, "frame", 0), fw = img.getWidth() / hf, fh = img.getHeight() / vf;
			img = img.getSubimage((fr % hf) * fw, Math.min(vf - 1, fr / hf) * fh, fw, fh);
		}
		int tint = modulate(n);
		return tint == 0xffffffff ? img : tinted(img, tint);
	}

	/** The values of a resource a node's property names: a sub resource of its scene, or a .tres file's own */
	private static GodotText.Section section(Run run, N n, String key) {
		if (n.get(key + "#section") instanceof GodotText.Section s) return s;
		String f = n.res.get(key);
		if (f == null || !f.endsWith(".tres")) return null;
		try {
			for (GodotText.Section x : GodotText.parse(Files.readString(new File(run.plan.folder, f).toPath(), StandardCharsets.UTF_8)))
				if (x.tag.equals("resource")) { run.used.add(f); return x; }
		} catch (IOException | RuntimeException e) { return null; }
		return null;
	}

	/** Whether a node is a canvas layer of its own (a CanvasLayer; a ParallaxBackground is one, at layer -100) */
	private static boolean canvas(N n) { return n.type.equals("CanvasLayer") || n.type.equals("ParallaxBackground"); }

	/** Whether a node's parents turn or scale it (its place on the card is not its own position and rotation alone) */
	private static boolean turnedByParents(N n) {
		N p = n.parent;
		if (p == null || control(p)) return false;
		double[] b = p.basis;
		return Math.abs(b[0] - 1) > 1e-9 || Math.abs(b[1]) > 1e-9 || Math.abs(b[2]) > 1e-9 || Math.abs(b[3] - 1) > 1e-9;
	}

	/** The layer of the CanvasLayer a node is drawn in (its nearest; 0 when none: the scene's own canvas) */
	private static double canvasLayer(N n) {
		for (N at = n.parent; at != null; at = at.parent) if (canvas(at)) return num(at, "layer", at.type.equals("ParallaxBackground") ? -100 : 1);
		return 0;
	}

	private static int fontSize(N n) { return (int) Math.round(num(n, "theme_override_font_sizes/font_size", 16)); }

	/** The smallest a Control is: its custom_minimum_size, else what its text needs in Godot's own theme */
	private static double[] minSize(N n) {
		double[] m = n.get("custom_minimum_size") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 0};
		double w = m.length > 0 && !Double.isNaN(m[0]) ? m[0] : 0, h = m.length > 1 && !Double.isNaN(m[1]) ? m[1] : 0;
		String text = n.get("text") instanceof String s ? s : "";
		// (an OptionButton is as wide as its longest item: fit_to_longest_item)
		if (n.type.equals("OptionButton") && !Boolean.FALSE.equals(n.get("fit_to_longest_item"))) text = items(n, "popup/item_");
		int fs = fontSize(n);
		double longest = 0;
		String[] lines = text.split("\n", -1);
		for (String l : lines) longest = Math.max(longest, EngineAssetImport.godotTextWidth(l, fs));
		switch (n.type) {
			// (Godot's theme: a button's text 8 pixels in from each side, an OptionButton's arrow in 21 more; a check box's box)
			case "Button": case "MenuButton": case "LinkButton":
				w = Math.max(w, longest + 16); h = Math.max(h, fs + 15); break;
			case "OptionButton":
				w = Math.max(w, longest + 40); h = Math.max(h, fs + 15); break;
			case "CheckBox": case "CheckButton":
				w = Math.max(w, longest + 32); h = Math.max(h, fs + 15); break;
			case "Label":
				w = Math.max(w, longest); h = Math.max(h, lines.length * EngineAssetImport.godotLineHeight(fs)); break;
			case "LineEdit": case "SpinBox":
				w = Math.max(w, 64); h = Math.max(h, fs + 15); break;
			default:
		}
		return new double[] {w, h};
	}

	/** A Control's size_flags_vertical or _horizontal: fill (1), expand (2), shrink centre (4), shrink end (8); a Label's own is centre down */
	private static int sizeFlags(N k, boolean vertical) {
		return (int) num(k, vertical ? "size_flags_vertical" : "size_flags_horizontal", vertical && k.type.equals("Label") ? 4 : 1);
	}

	/** A container's children where it puts them (Godot's rules, sizes from minSize: rough) */
	private static void lay(N c) {
		List<N> kids = new ArrayList<>();
		for (N k : c.kids) if (control(k) && !Boolean.FALSE.equals(k.get("visible")) && !Boolean.TRUE.equals(k.get("top_level"))) kids.add(k);
		if (kids.isEmpty()) return;
		double sep = num(c, "theme_override_constants/separation", 4);
		boolean vertical = c.type.equals("VBoxContainer") || (c.type.equals("BoxContainer") && Boolean.TRUE.equals(c.get("vertical")))
			|| c.type.equals("VFlowContainer") || c.type.equals("VSplitContainer");
		if (c.type.equals("VBoxContainer") || c.type.equals("HBoxContainer") || c.type.equals("BoxContainer") || c.type.endsWith("FlowContainer") || c.type.endsWith("SplitContainer")) {
			double total = 0; int expand = 0;
			for (N k : kids) { double[] m = minSize(k); total += vertical ? m[1] : m[0]; if ((sizeFlags(k, vertical) & 2) != 0) expand++; }
			total += sep * (kids.size() - 1);
			double room = (vertical ? c.h : c.w) - total;
			double at = 0;
			int align = (int) num(c, "alignment", 0);
			if (expand == 0 && room > 0) at = align == 1 ? room / 2 : align == 2 ? room : 0;
			for (N k : kids) {
				double[] m = minSize(k);
				double along = vertical ? m[1] : m[0];
				if (expand > 0 && room > 0 && (sizeFlags(k, vertical) & 2) != 0) along += room / expand;
				int across = sizeFlags(k, !vertical);
				double full = vertical ? c.w : c.h, mine = vertical ? m[0] : m[1];
				double size = (across & 1) != 0 ? full : Math.min(full, mine);
				double from = (across & 1) != 0 ? 0 : (across & 4) != 0 ? (full - size) / 2 : (across & 8) != 0 ? full - size : 0;
				if (vertical) { k.x = c.x + from; k.y = c.y + at; k.w = size; k.h = along; }
				else { k.x = c.x + at; k.y = c.y + from; k.w = along; k.h = size; }
				k.placed = true;
				at += along + sep;
			}
			return;
		}
		if (c.type.equals("GridContainer")) {
			int cols = Math.max(1, (int) num(c, "columns", 1));
			double hs = num(c, "theme_override_constants/h_separation", 4), vs = num(c, "theme_override_constants/v_separation", 4);
			int rows = (kids.size() + cols - 1) / cols;
			double[] cw = new double[cols], rh = new double[rows];
			for (int i = 0; i < kids.size(); i++) { double[] m = minSize(kids.get(i)); cw[i % cols] = Math.max(cw[i % cols], m[0]); rh[i / cols] = Math.max(rh[i / cols], m[1]); }
			for (int i = 0; i < kids.size(); i++) {
				N k = kids.get(i);
				double x = c.x, y = c.y;
				for (int j = 0; j < i % cols; j++) x += cw[j] + hs;
				for (int j = 0; j < i / cols; j++) y += rh[j] + vs;
				k.x = x; k.y = y; k.w = cw[i % cols]; k.h = rh[i / cols]; k.placed = true;
			}
			return;
		}
		double l = 0, t = 0, r = 0, b = 0;
		if (c.type.equals("MarginContainer")) {
			l = num(c, "theme_override_constants/margin_left", 0); t = num(c, "theme_override_constants/margin_top", 0);
			r = num(c, "theme_override_constants/margin_right", 0); b = num(c, "theme_override_constants/margin_bottom", 0);
		}
		for (N k : kids) {
			if (c.type.equals("CenterContainer")) {
				double[] m = minSize(k);
				k.w = m[0]; k.h = m[1]; k.x = c.x + (c.w - k.w) / 2; k.y = c.y + (c.h - k.h) / 2;
			} else { k.x = c.x + l; k.y = c.y + t; k.w = Math.max(0, c.w - l - r); k.h = Math.max(0, c.h - t - b); }
			k.placed = true;
		}
	}

	// ------------------------------------------------------------------------------------------------ objects

	/** What a node becomes on the card (a button, a field, a shape, a sprite, the card picture, a sound), or nothing */
	private static void make(Run run, OCard cd, N n) throws IOException {
		String t = n.type;
		if (t.isEmpty() || is3D(t) || t.equals("TileMapLayer") || t.equals("TileMap")) return;
		int l = (int) Math.round(n.x), tp = (int) Math.round(n.y), r = (int) Math.round(n.x + n.w), b = (int) Math.round(n.y + n.h);
		String text = n.get("text") instanceof String s ? s : "";
		switch (t) {
			case "Button": case "LinkButton": case "MenuButton": case "CheckBox": case "CheckButton": case "OptionButton": case "TextureButton": {
				OButton btn = new OButton(cd, cd.newPartId());
				cd.partsList.add(btn); cd.btnList.add(btn);
				btn.setRect(l, tp, Math.max(l + 1, r), Math.max(tp + 1, b));
				btn.textSize = fontSize(n);
				if (t.equals("CheckBox") || t.equals("CheckButton")) { btn.style = 9; btn.textAlign = 0; }
				else if (t.equals("OptionButton")) {
					btn.style = 8; btn.setText(items(n, "popup/item_"));
					int chosen = (int) num(n, "selected", -1); // (-1: none chosen)
					if (chosen >= 0) btn.selectedLine = chosen + 1;
				}
				else if (t.equals("TextureButton")) btn.style = 1;
				else btn.style = 5;
				Integer icon = t.equals("TextureButton") ? icon(run, n, "texture_normal") : null;
				if (icon != null) { btn.icon = icon; btn.scaleIcon = true; }
				btn.showName = !t.equals("TextureButton") && !(text.isEmpty() && t.equals("Button") && n.res.containsKey("icon"));
				btn.setName(text.isEmpty() ? n.name : text);
				if (Boolean.TRUE.equals(n.get("button_pressed"))) btn.setHilite(true);
				// (a disabled button stays enabled: HyperZebra would grey it over the picture, which shows it as Godot did)
				if (n.get("theme_override_colors/font_color") instanceof GodotText.Call c) btn.color = colour(c, Color.BLACK);
				else if (btn.style == 9) btn.color = GODOT_CONTROL_TEXT; // a check box's text is on the card: Godot's own theme's
				done(cd, n, btn, "button", btn.name, cd.btnList.stream().filter(x -> x != btn && x.name.equalsIgnoreCase(btn.name)).count() == 0);
				break;
			}
			case "Label": case "RichTextLabel": case "LineEdit": case "TextEdit": case "CodeEdit": case "ItemList": {
				OField f = new OField(cd, cd.newPartId());
				cd.partsList.add(f); cd.fldList.add(f);
				f.setRect(l, tp, Math.max(l + 1, r), Math.max(tp + 1, b));
				boolean edit = t.equals("LineEdit") || t.equals("TextEdit") || t.equals("CodeEdit");
				f.style = t.equals("LineEdit") ? 3 : edit || t.equals("ItemList") ? 5 : 1;
				f.enabled = !edit || Boolean.FALSE.equals(n.get("editable")); // (lockText)
				f.textSize = fontSize(n);
				f.textAlign = (int) num(n, "horizontal_alignment", 0) % 3;
				if (t.equals("Label")) f.dontWrap = num(n, "autowrap_mode", 0) == 0;
				if (t.equals("Label") && f.dontWrap) {
					// (its lines where Godot draws them: the field's text is 3 pixels in from its left and 1 down, its line Godot's)
					int lh = EngineAssetImport.godotLineHeight(fontSize(n)), block = lh * Math.max(1, text.split("\n", -1).length), va = (int) num(n, "vertical_alignment", 0);
					int top = va == 1 ? tp + (b - tp - block) / 2 : va == 2 ? b - block : tp;
					f.setRect(l - 3, top - 1, Math.max(l + 1, r) + 4, top + block + 3);
					f.fixedLineHeight = true;
					f.textHeight = lh;
				}
				if (n.get("theme_override_colors/font_color") instanceof GodotText.Call c) f.color = colour(c, Color.BLACK);
				else if (t.equals("Label") || t.equals("RichTextLabel")) f.color = Color.WHITE; // Godot's own theme: white labels
				// the outline round the letters (outline_size: Godot's whole stroke, none in its own theme; black): the field's,
				// half that past them
				double outline = Math.min(200, num(n, "theme_override_constants/outline_size", 0)) / 2;
				Color outlineColour = n.get("theme_override_colors/font_outline_color") instanceof GodotText.Call oc ? colour(oc, Color.BLACK) : Color.BLACK;
				if (outline > 0 && outlineColour.getAlpha() > 0) { f.textOutlineWidth = (float) outline; f.textOutlineColor = outlineColour; }
				if (lit(run, n) && f.color != null) {
					float[] lc = run.lights.at(n.x + n.w / 2, n.y + n.h / 2, lightMask(n));
					f.color = new Color(GodotLights.times(f.color.getRGB(), lc[0], lc[1], lc[2]), true);
				}
				f.setName(n.name);
				String s = t.equals("ItemList") ? items(n, "item_") : t.equals("RichTextLabel") ? text.replaceAll("\\[/?[a-zA-Z_]+(=[^\\]]*)?\\]", "") : text;
				if (t.equals("ItemList")) { f.autoSelect = true; f.dontWrap = true; f.enabled = true; }
				if (!s.isEmpty()) f.setText(s);
				if (t.equals("RichTextLabel") && !s.equals(text)) run.rep.notes.add(n.path + ": the BBCode of its text left out");
				done(cd, n, f, "field", f.name, cd.fldList.stream().filter(x -> x != f && x.name.equalsIgnoreCase(f.name)).count() == 0);
				break;
			}
			case "TextureRect": case "NinePatchRect": {
				BufferedImage img = picture(run, n, "texture");
				if (img == null) { run.notMade.merge(t + " (no picture)", 1, Integer::sum); return; }
				// (the scene's backdrop: a picture over the whole card under everything, no script on it and none naming it,
				// stretched or covering: the card's picture, GODOT-NODES-SPEC-ja.md §7.6)
				if (backdrop(run, cd, n, l, tp, r, b)) {
					int mode = (int) num(n, "stretch_mode", 0), w = run.st.width, h = run.st.height;
					BufferedImage pic = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
					java.awt.Graphics2D g = pic.createGraphics();
					g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
					if (mode == 6) {
						double k = Math.max((double) (r - l) / img.getWidth(), (double) (b - tp) / img.getHeight());
						int dw = (int) Math.round(img.getWidth() * k), dh = (int) Math.round(img.getHeight() * k);
						g.drawImage(img, l + (r - l - dw) / 2, tp + (b - tp - dh) / 2, dw, dh, null);
					} else g.drawImage(img, l, tp, r - l, b - tp, null);
					g.dispose();
					String name = "BMAP_" + cd.id + ".png";
					javax.imageio.ImageIO.write(pic, "png", new File(run.stackFolder, name));
					cd.bitmapName = name;
					n.kind = "picture";
					run.rep.notes.add(n.path + ": the picture over the whole card made the card's picture");
					break;
				}
				// a button that shows it (also over the whole card: the import makes no card picture)
				Integer icon = icon(run, n, "texture");
				OButton btn = new OButton(cd, cd.newPartId());
				cd.partsList.add(btn); cd.btnList.add(btn);
				btn.setRect(l, tp, Math.max(l + 1, r), Math.max(tp + 1, b));
				btn.style = 1; btn.showName = false; btn.scaleIcon = true;
				if (icon != null) btn.icon = icon;
				btn.setName(n.name);
				int bm = blend(run, n);
				if (bm != BlendModes.COPY) { btn.blendMode = bm; btn.blendLevel = 100; }
				done(cd, n, btn, "button", btn.name, cd.btnList.stream().filter(x -> x != btn && x.name.equalsIgnoreCase(btn.name)).count() == 0);
				break;
			}
			case "ColorRect": case "Panel": case "PanelContainer": case "ReferenceRect": {
				OShape s = OShape.create(cd, shapeId(cd), "rectangle");
				s.left = l; s.top = tp; s.width = Math.max(1, r - l); s.height = Math.max(1, b - tp);
				s.fillColor = t.equals("ColorRect") && n.get("color") instanceof GodotText.Call c ? colour(c, Color.WHITE) : t.equals("ReferenceRect") ? null : new Color(0x26, 0x2b, 0x33);
				s.strokeColor = t.equals("ReferenceRect") ? colour(n.get("border_color") instanceof GodotText.Call c2 ? c2 : null, Color.RED) : null;
				s.name = n.name;
				s.blendMode = blend(run, n);
				s.layer = cd.partsList.size(); // (over the parts made before it, under those after: Godot's order)
				cd.shapeList.add(s);
				if (!t.equals("ColorRect")) run.rep.notes.add(n.path + ": a " + t + " drawn as a plain rectangle");
				done(cd, n, s, "shape", s.name, cd.shapeList.stream().filter(x -> x != s && x.name.equalsIgnoreCase(s.name)).count() == 0);
				if (s.fillColor != null) litShape(run, n, s);
				break;
			}
			case "Polygon2D": case "Line2D": {
				boolean poly = t.equals("Polygon2D");
				Object pts = n.get(poly ? "polygon" : "points");
				double[] v = pts instanceof GodotText.Call c ? c.numbers() : new double[0];
				List<int[]> polys = poly ? indexLists(n.get("polygons")) : List.of();
				boolean invert = poly && Boolean.TRUE.equals(n.get("invert_enabled"));
				int count = v.length / 2, internal = (int) num(n, "internal_vertex_count", 0);
				if ((invert || polys.isEmpty()) && internal > 0) count = Math.max(0, count - internal); // (a skinned polygon's inner points)
				if (count < (poly ? 3 : 2)) { run.notMade.merge(t + " (no points)", 1, Integer::sum); return; }
				if (!poly) { line(run, cd, n, v, count); break; }
				// the points as the node shows them: its offset added, then scaled and turned as the node is
				double[] off = poly && n.get("offset") instanceof GodotText.Call oc ? oc.numbers() : new double[] {0, 0};
				double[] bs = n.basis; // (its rotation and scale, and its parents')
				double[] local = new double[count * 2], at = new double[count * 2];
				for (int i = 0; i < count; i++) {
					local[i * 2] = v[i * 2] + off[0]; local[i * 2 + 1] = v[i * 2 + 1] + off[1];
					at[i * 2] = bs[0] * local[i * 2] + bs[2] * local[i * 2 + 1]; at[i * 2 + 1] = bs[1] * local[i * 2] + bs[3] * local[i * 2 + 1];
				}
				// an inverted polygon: the rectangle round it (invert_border wider) with the polygon cut out of it
				double[] outerLocal = null, outer = null;
				if (invert) {
					double bx0 = Double.MAX_VALUE, by0 = Double.MAX_VALUE, bx1 = -Double.MAX_VALUE, by1 = -Double.MAX_VALUE, grow = num(n, "invert_border", 100);
					for (int i = 0; i < count; i++) { bx0 = Math.min(bx0, local[i * 2]); bx1 = Math.max(bx1, local[i * 2]); by0 = Math.min(by0, local[i * 2 + 1]); by1 = Math.max(by1, local[i * 2 + 1]); }
					outerLocal = new double[] {bx0 - grow, by0 - grow, bx1 + grow, by0 - grow, bx1 + grow, by1 + grow, bx0 - grow, by1 + grow};
					outer = new double[8];
					for (int i = 0; i < 4; i++) { double x = outerLocal[i * 2], y = outerLocal[i * 2 + 1]; outer[i * 2] = bs[0] * x + bs[2] * y; outer[i * 2 + 1] = bs[1] * x + bs[3] * y; }
				}
				double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
				for (double[] set : outer == null ? new double[][] {at} : new double[][] {at, outer})
					for (int i = 0; i + 1 < set.length; i += 2) { minX = Math.min(minX, set[i]); maxX = Math.max(maxX, set[i]); minY = Math.min(minY, set[i + 1]); maxY = Math.max(maxY, set[i + 1]); }
				StringBuilder d = new StringBuilder();
				if (outer != null) {
					path(d, outer, 4, minX, minY, false);
					d.append(' ');
					path(d, at, count, minX, minY, Math.signum(area(outer, 4)) == Math.signum(area(at, count))); // (the other way round: a hole)
				} else if (poly && !polys.isEmpty() && (n.res.containsKey("texture") || n.get("texture#image") != null)) {
					// (a skinned polygon's parts, filled one by one: the shape is their rectangle, its picture their outline)
					d.append("M 0,0 L ").append(fmt(maxX - minX)).append(",0 L ").append(fmt(maxX - minX)).append(',').append(fmt(maxY - minY)).append(" L 0,").append(fmt(maxY - minY)).append(" Z");
				} else if (poly && !polys.isEmpty()) {
					// (untextured: each part a closed path, all the same way round so that they fill together)
					for (int[] list : polys) {
						double[] part = new double[list.length * 2];
						int k = 0;
						for (int i : list) if (i >= 0 && i < count) { part[k * 2] = at[i * 2]; part[k * 2 + 1] = at[i * 2 + 1]; k++; }
						if (k < 3) continue;
						if (d.length() > 0) d.append(' ');
						path(d, part, k, minX, minY, area(part, k) < 0);
					}
				} else path(d, at, count, minX, minY, false);
				OShape s = OShape.create(cd, shapeId(cd), "polygon");
				s.pathData = d.toString();
				s.left = (int) Math.round(n.x + minX); s.top = (int) Math.round(n.y + minY);
				s.width = Math.max(1, (int) Math.round(maxX - minX)); s.height = Math.max(1, (int) Math.round(maxY - minY));
				// (the colour times the node's modulate and its parents')
				Color own = colour(n.get("color") instanceof GodotText.Call c ? c : null, Color.WHITE);
				s.fillColor = new Color(EngineMaps2D.times(own.getRGB(), modulate(n)), true); s.strokeColor = null;
				texture(run, n, s, local, at, count, outerLocal, outer, polys);
				s.name = n.name;
				s.blendMode = blend(run, n); // (added: a glow, paw prints on the floor)
				s.layer = cd.partsList.size(); // (over the parts made before it, under those after: Godot's order)
				cd.shapeList.add(s);
				done(cd, n, s, "shape", s.name, cd.shapeList.stream().filter(x -> x != s && x.name.equalsIgnoreCase(s.name)).count() == 0);
				litShape(run, n, s);
				if (run.asSprites.contains(n)) asSprite(run, cd, n, s);
				break;
			}
			case "CPUParticles2D": case "GPUParticles2D":
				particles(run, cd, n);
				return;
			case "Sprite2D": case "AnimatedSprite2D": {
				if (n.props.containsKey("#inPicture")) return; // (drawn into its repeated parallax layer's picture)
				String key = t.equals("Sprite2D") ? "texture" : "sprite_frames";
				BufferedImage img = picture(run, n, key);
				if (img == null) { run.notMade.merge(t + " (no picture)", 1, Integer::sum); return; }
				int hf = Math.max(1, (int) num(n, "hframes", 1)), vf = Math.max(1, (int) num(n, "vframes", 1));
				if (hf > 1 || vf > 1) {
					int fr = (int) num(n, "frame", 0), fw = img.getWidth() / hf, fh = img.getHeight() / vf;
					img = img.getSubimage((fr % hf) * fw, Math.min(vf - 1, fr / hf) * fh, fw, fh);
				}
				// (one icon a picture of the file: its region, its frame of the sheet)
				String part = (n.props.containsKey(key + "#region") ? "#" + n.get(key + "#region") : "")
					+ (Boolean.TRUE.equals(n.get("region_enabled")) && n.get("region_rect") != null ? "#" + n.get("region_rect") : "")
					+ (hf > 1 || vf > 1 ? "#" + (int) num(n, "frame", 0) + "/" + hf + "x" + vf : "");
				// (its modulate, the parents' with it: the colour multiplied into the picture, the alpha its opacity)
				int tint = modulate(n);
				if ((tint | 0xff000000) != 0xffffffff) { img = tinted(img, tint | 0xff000000); part += "#" + Integer.toHexString(tint | 0xff000000); }
				// (a texture Godot makes, as a GradientTexture2D: no file; the node's)
				String from = n.res.get(key) != null ? n.res.get(key) : n.file + "#" + n.path + "/" + key;
				OSprite sp = SpriteLayer.create(cd, n.name);
				sp.blendMode = blend(run, n); // (its material's: added, multiplied)
				double[] sc = n.get("scale") instanceof GodotText.Call c ? c.numbers() : new double[] {1, 1};
				double[] of = n.get("offset") instanceof GodotText.Call c ? c.numbers() : new double[] {0, 0};
				boolean centered = !Boolean.FALSE.equals(n.get("centered"));
				sp.scaleX = sc[0]; sp.scaleY = sc[1];
				sp.x = n.x + (of[0] + (centered ? 0 : img.getWidth() / 2.0)) * sc[0];
				sp.y = n.y + (of[1] + (centered ? 0 : img.getHeight() / 2.0)) * sc[1];
				sp.flipH = Boolean.TRUE.equals(n.get("flip_h")); sp.flipV = Boolean.TRUE.equals(n.get("flip_v"));
				sp.rotation = Math.toDegrees(num(n, "rotation", 0));
				if (turnedByParents(n)) {
					// (a parent turns or scales it: its rotation and scale on the card, its offset turned with it)
					double[] g = n.basis;
					double ox = of[0] + (centered ? 0 : img.getWidth() / 2.0), oy = of[1] + (centered ? 0 : img.getHeight() / 2.0);
					sp.x = n.x + g[0] * ox + g[2] * oy; sp.y = n.y + g[1] * ox + g[3] * oy;
					double det = g[0] * g[3] - g[1] * g[2];
					sp.scaleX = Math.hypot(g[0], g[1]); sp.scaleY = Math.hypot(g[2], g[3]) * (det < 0 ? -1 : 1);
					sp.rotation = Math.toDegrees(Math.atan2(g[1], g[0]));
				}
				if (lit(run, n) && t.equals("Sprite2D")) {
					// (the scene's lights where it is drawn: its picture lit, its own icon)
					java.awt.geom.AffineTransform at = java.awt.geom.AffineTransform.getTranslateInstance(sp.x, sp.y);
					at.rotate(Math.toRadians(sp.rotation));
					at.scale(sp.scaleX * (sp.flipH ? -1 : 1), sp.scaleY * (sp.flipV ? -1 : 1));
					at.translate(-img.getWidth() / 2.0, -img.getHeight() / 2.0);
					GodotLights.Surface surface = surface(run, n, key, img);
					if (Math.max(Math.abs(sp.scaleX), Math.abs(sp.scaleY)) > 1.5) {
						// (drawn larger than its picture: lit at the card's pixels, else the light would be as coarse as the
						// picture; a picture too large for that is kept where the lights and the card are)
						java.awt.Rectangle drawn = at.createTransformedShape(new java.awt.Rectangle(img.getWidth(), img.getHeight())).getBounds();
						java.awt.Rectangle keep = drawn;
						if ((long) drawn.width * drawn.height > 1 << 22) {
							java.awt.Rectangle seen = new java.awt.Rectangle(-run.plan.width / 4, -run.plan.height / 4, run.plan.width * 3 / 2, run.plan.height * 3 / 2);
							java.awt.Rectangle lit = new java.awt.Rectangle(seen);
							for (GodotLights.Light lt : run.lights.lights) if (lt.bounds != null) lit.add(new java.awt.geom.Rectangle2D.Double(lt.bounds[0], lt.bounds[1], lt.bounds[2] - lt.bounds[0], lt.bounds[3] - lt.bounds[1]).getBounds());
							keep = drawn.intersection(lit);
							if ((long) keep.width * keep.height > 1 << 24) keep = drawn.intersection(seen);
						}
						if (keep.isEmpty()) keep = new java.awt.Rectangle(drawn.x, drawn.y, 1, 1);
						if (!keep.equals(drawn)) run.rep.notes.add(n.path + ": drawn " + drawn.width + "×" + drawn.height + " and lit: only the part where the lights and the card are (" + keep.width + "×" + keep.height + ") is kept");
						if (surface != null) {
							if (surface.normal != null) surface.normal = onStage(surface.normal, sized(at, surface.normal, img), keep, run.plan.smoothTextures);
							if (surface.specular != null) surface.specular = onStage(surface.specular, sized(at, surface.specular, img), keep, run.plan.smoothTextures);
						}
						img = onStage(img, at, keep, run.plan.smoothTextures);
						at = java.awt.geom.AffineTransform.getTranslateInstance(keep.x, keep.y);
						sp.x = keep.x + keep.width / 2.0; sp.y = keep.y + keep.height / 2.0;
						sp.scaleX = 1; sp.scaleY = 1; sp.rotation = 0; sp.flipH = false; sp.flipV = false;
					}
					img = run.lights.bake(img, at, lightMask(n), surface);
					part += "#lit@" + n.path;
				}
				Integer icon = iconOf(run, from + part, n.res.get(key) != null ? stem(from) : n.name, img);
				sp.icon = Integer.toString(icon);
				sp.depth = spriteDepth(run, n);
				if ((tint >>> 24) != 255) sp.opacity = (tint >>> 24) * 100.0 / 255;
				if (t.equals("AnimatedSprite2D")) {
					// (its SpriteFrames' animations as animation resources: the one it shows, playing when Godot plays it at the start)
					String auto = n.get("autoplay") instanceof String a ? a : "";
					String[] anim = animations(run, n, tint | 0xff000000, lit(run, n) ? run.lights.at(sp.x, sp.y, lightMask(n)) : null, auto.isEmpty() ? null : auto);
					if (anim == null) run.rep.notes.add(n.path + ": an AnimatedSprite2D as a sprite of its first picture");
					else {
						sp.animation = anim[0];
						sp.frame = auto.isEmpty() ? (int) num(n, "frame", 0) + 1 : 0;
						double scale = num(n, "speed_scale", 1), speed = Double.parseDouble(anim[1]);
						if (scale != 1 && speed > 0) sp.animationRate = speed * scale;
					}
				}
				done(cd, n, sp, "sprite", sp.name, cd.sprites.stream().filter(x -> x != sp && x.name.equalsIgnoreCase(sp.name)).count() == 0);
				if (!n.shown) sp.setVisibleInternal(false);
				return;
			}
			case "AudioStreamPlayer": case "AudioStreamPlayer2D": {
				String f = n.res.get("stream");
				if (f == null || !new File(run.plan.folder, f).isFile()) { run.notMade.merge(t + " (no sound)", 1, Integer::sum); return; }
				String name = sound(run, f);
				n.kind = "sound"; n.part = name;
				if (Boolean.TRUE.equals(n.get("autoplay"))) run.rep.notes.add(n.path + ": it played when the scene opened: put play \"" + name + "\"" + onChannel(run, n) + " in the card's openCard to do the same");
				return;
			}
			case "NavigationRegion2D": walkable(run, cd, n); return;
			case "ParallaxLayer": case "Parallax2D":
				if (mirrored(n)) repeated(run, cd, n);
				return;
			case "Control": case "Node2D": case "Node": case "CanvasLayer": case "Marker2D": case "Timer": case "CollisionShape2D":
			case "CanvasModulate": case "PointLight2D": case "DirectionalLight2D": case "LightOccluder2D": // (lights: drawn into the pictures)
				return;
			default:
				if (CONTAINERS.contains(t)) return;
				// (a node the converted scripts make as the card opens: the game's while it plays, §9.6.1)
				if (run.logic != null && run.logic.live.contains(GodotLogic.nodeKey(run.top, n.path))) return;
				run.notMade.merge(t, 1, Integer::sum);
				return;
		}
		if (!n.shown && n.ref != null) for (OObject o : objects(cd, n)) o.setVisible(false);
	}

	/**
	 * A NavigationRegion2D: the ground of its NavigationPolygon (the node's own, a .tres or a binary .res) a hidden walkable shape,
	 * which walk2D and the converted scripts' agents go by (PATHFINDING-2D-SPEC-ja.md §4.1, §8)
	 */
	private static void walkable(Run run, OCard cd, N n) {
		GodotText.Section s = n.get("navigation_polygon#section") instanceof GodotText.Section own ? own : null;
		String f = n.res.get("navigation_polygon"), why = "no polygon";
		if (s == null && f != null) try {
			byte[] d = Files.readAllBytes(new File(run.plan.folder, f).toPath());
			if (GodotResource.is(d)) s = GodotResource.read(d).main;
			else for (GodotText.Section x : GodotText.parse(new String(d, StandardCharsets.UTF_8))) if (x.tag.equals("resource")) s = x;
			run.used.add(f);
		} catch (IOException | RuntimeException e) { why = f + ": " + e.getMessage(); }
		List<double[]> lines = s == null ? List.of() : GodotNavigation.ground(s);
		if (Boolean.FALSE.equals(n.get("enabled"))) why = "turned off";
		if (lines.isEmpty() || Boolean.FALSE.equals(n.get("enabled"))) { run.notMade.merge("NavigationRegion2D (" + why + ")", 1, Integer::sum); return; }
		// (where the node is, turned and scaled as it is)
		double[] b = n.basis;
		double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
		List<double[]> at = new ArrayList<>();
		for (double[] l : lines) {
			double[] d = new double[l.length];
			for (int i = 0; i + 1 < l.length; i += 2) {
				d[i] = n.x + b[0] * l[i] + b[2] * l[i + 1]; d[i + 1] = n.y + b[1] * l[i] + b[3] * l[i + 1];
				x0 = Math.min(x0, d[i]); x1 = Math.max(x1, d[i]); y0 = Math.min(y0, d[i + 1]); y1 = Math.max(y1, d[i + 1]);
			}
			at.add(d);
		}
		x0 = Math.floor(x0); y0 = Math.floor(y0);
		StringBuilder path = new StringBuilder();
		for (double[] d : at) { if (path.length() > 0) path.append(' '); path(path, d, d.length / 2, x0, y0, false); }
		OShape p = OShape.create(cd, shapeId(cd), "polygon");
		p.pathData = path.toString();
		p.left = (int) x0; p.top = (int) y0;
		p.width = Math.max(1, (int) Math.ceil(x1 - x0)); p.height = Math.max(1, (int) Math.ceil(y1 - y0));
		p.fillColor = new Color(0x40, 0xa0, 0xff, 0x60); p.strokeColor = null;
		p.name = n.name;
		p.walkable = true;
		p.setVisible(false);
		cd.shapeList.add(p);
		done(cd, n, p, "shape", p.name, cd.shapeList.stream().filter(x -> x != p && x.name.equalsIgnoreCase(p.name)).count() == 0);
		int cell = GodotNavigation.cell(at);
		if (cell < 8) cd.walkCell = cd.walkCell > 0 ? Math.min(cd.walkCell, cell) : cell;
		run.rep.taken.add(n.file + " → walkable shape \"" + n.name + "\" (hidden: where walk2D" + (run.logic == null ? "" : " and the game's agents") + " may go)");
	}

	private static List<OObject> objects(OCard cd, N n) {
		List<OObject> out = new ArrayList<>();
		for (OObject o : cd.partsList) if (n.ref.equals("card " + cd.id + " " + (o instanceof OButton ? "button" : "field") + " " + o.id)) out.add(o);
		for (OShape o : cd.shapeList) if (n.ref.equals("card " + cd.id + " shape " + o.id)) out.add(o);
		return out;
	}

	/** A resource a value names, with the resources it names in turn: a sub resource of the node's file, or a .tres file's own */
	private record Res(GodotText.Section s, String type, Map<String, String> ext, Map<String, GodotText.Section> sub) {}
	private static Res res(Run run, Object v, Map<String, String> ext, Map<String, GodotText.Section> sub) {
		if (!(v instanceof GodotText.Call c)) return null;
		if (c.name.equals("SubResource")) {
			GodotText.Section s = sub == null ? null : sub.get(c.first());
			return s == null ? null : new Res(s, s.attr("type"), ext, sub);
		}
		if (!c.name.equals("ExtResource")) return null;
		String f = ext == null ? null : ext.get(c.first());
		if (f == null || !f.endsWith(".tres") || !new File(run.plan.folder, f).isFile()) return null;
		try {
			Map<String, String> e2 = new HashMap<>();
			Map<String, GodotText.Section> s2 = new HashMap<>();
			GodotText.Section top = null;
			String type = null;
			for (GodotText.Section x : GodotText.parse(Files.readString(new File(run.plan.folder, f).toPath(), StandardCharsets.UTF_8))) {
				if (x.tag.equals("gd_resource")) type = x.attr("type");
				else if (x.tag.equals("ext_resource")) { String q = resolve(run.plan, x.attr("path")); if (q == null) q = resolve(run.plan, x.attr("uid")); if (q != null) e2.put(x.attr("id"), q); }
				else if (x.tag.equals("sub_resource")) s2.put(x.attr("id"), x);
				else if (x.tag.equals("resource")) top = x;
			}
			if (top == null) return null;
			run.used.add(f);
			return new Res(top, type, e2, s2);
		} catch (IOException | RuntimeException e) { return null; }
	}
	/** The resource one of a resource's values names */
	private static Res res(Run run, Res r, String key) { return r == null ? null : res(run, r.s.props.get(key), r.ext, r.sub); }

	private static double num(Map<String, Object> v, String key, double def) { return v.get(key) instanceof Double d ? d : def; }
	private static double[] vec(Map<String, Object> v, String key, double... def) {
		return v.get(key) instanceof GodotText.Call c && c.numbers().length >= def.length ? c.numbers() : def;
	}

	/**
	 * A CPUParticles2D, or a GPUParticles2D and its ParticleProcessMaterial, as an emitter2D (GODOT-INTEROP-SPEC-ja.md
	 * §9.2): as many out as Godot keeps (amount a lifetime; a one-shot's all in its time, bursts each lifetime with a cycle),
	 * warmed up for its preprocess, their emission shape, direction, spread, speed, gravity, damping, turn and spin as the
	 * node turns and scales them; their size, colour and opacity over
	 * their life (the scale curve, colour ramp and alpha curve read evenly, with the node's modulate and the scene's lights);
	 * its texture the particle picture (the first frame of a sheet, coloured as Godot colours it), added when its material
	 * adds. What emitter2D has not (accelerations, orbits, hue, frames that change, trails, collisions…) is noted.
	 */
	private static void particles(Run run, OCard cd, N n) throws IOException {
		boolean gpu = n.type.equals("GPUParticles2D");
		Res pm = gpu ? res(run, n.get("process_material"), n.ext, n.sub) : null;
		if (gpu && (pm == null || !"ParticleProcessMaterial".equals(pm.type))) {
			run.notMade.merge("GPUParticles2D (" + (pm == null ? "no process material" : "a particle shader") + ")", 1, Integer::sum);
			return;
		}
		// (the particles' own values: a CPUParticles2D's, a GPUParticles2D's process material's; Godot's defaults where not written)
		Map<String, Object> v = gpu ? pm.s.props : n.props;
		List<String> left = new ArrayList<>();
		double amount = Math.max(1, num(n, "amount", 8)), life = Math.max(0.01, num(n, "lifetime", 1)), ss = num(n, "speed_scale", 1);
		if (ss <= 0) ss = 1;
		double explosive = Math.max(0, Math.min(1, num(n, "explosiveness", 0))), lifeRandom = Math.max(0, Math.min(1, num(v, "lifetime_randomness", num(n, "lifetime_randomness", 0))));
		boolean oneShot = Boolean.TRUE.equals(n.get("one_shot"));
		// (the node's turn and scale on the card: the emission shape, the direction and the speed turned and scaled with it)
		double[] g = n.basis;
		double sx = Math.hypot(g[0], g[1]), sy = Math.hypot(g[2], g[3]), turn = Math.toDegrees(Math.atan2(g[1], g[0])), u = (sx + sy) / 2;
		life /= ss;
		OEmitter e;
		try { e = Emitters.create(cd, n.name, null); }
		catch (xTalkException x) { run.notMade.merge(n.type, 1, Integer::sum); return; }
		java.util.function.BiConsumer<String, String> set = (k, val) -> {
			try { e.setPropertyQuietly(k.toLowerCase(Locale.ROOT), val); }
			catch (xTalkException x) { run.rep.notes.add(n.path + ": its " + k + " " + val + " is not an emitter2D's (" + x.getMessage() + ")"); }
		};
		e.x = n.x; e.y = n.y;
		e.depth = spriteDepth(run, n);
		// how many come out and for how long: a one-shot's all in the first (1 − explosiveness) of its lifetime; else as many
		// each lifetime, all in that part of it (a cycle the length of the lifetime: bursts), or all through it (explosiveness 0)
		boolean cycles = !oneShot && explosive > 0.001;
		if (oneShot || cycles) {
			double t = Math.max(0.001, life * (1 - explosive));
			set.accept("emitRate", GodotParticles.text(new double[] {amount / t}));
			set.accept("duration", GodotParticles.text(new double[] {t}));
			if (cycles) set.accept("cycle", GodotParticles.text(new double[] {life}));
		} else set.accept("emitRate", GodotParticles.text(new double[] {amount / life}));
		// (room for twice as many with a cycle: the last burst's may outlive it by a step)
		set.accept("maxParticles", Integer.toString((int) Math.min(50000, cycles ? 2 * amount : amount)));
		// (preprocess: Godot runs it at its speed scale, as it does the lifetime: the same seconds here)
		double pre = num(n, "preprocess", 0);
		if (pre > 0) {
			set.accept("warmUp", GodotParticles.text(new double[] {Math.min(60, pre)}));
			if (pre > 60) left.add("its preprocess past 60 seconds (60 here)");
		}
		set.accept("lifetime", GodotParticles.text(lifeRandom > 0 ? new double[] {life * (1 - lifeRandom), life} : new double[] {life}));
		if (Boolean.FALSE.equals(n.get("emitting"))) e.emitting = false;
		if (Boolean.TRUE.equals(n.get("local_coords"))) set.accept("space", "local");
		// where they come out
		int shape = (int) num(v, "emission_shape", 0);
		switch (shape) {
			case 1, 2 -> {
				set.accept("emitShape", "circle " + GodotParticles.text(new double[] {num(v, "emission_sphere_radius", 1) * u}));
				if (shape == 2) left.add("emission on its circle's edge (from within it here)");
			}
			case 3 -> {
				double[] ex = gpu ? vec(v, "emission_box_extents", 1, 1, 1) : vec(v, "emission_rect_extents", 1, 1);
				set.accept("emitShape", "rect " + GodotParticles.text(new double[] {2 * ex[0] * sx, 2 * ex[1] * sy}));
			}
			case 6 -> {
				set.accept("emitShape", "circle " + GodotParticles.text(new double[] {num(v, "emission_ring_radius", 1) * u}));
				left.add("ring emission (from within the circle here)");
			}
			case 4, 5 -> left.add("emission points (from its centre here)");
			default -> { }
		}
		// how they move
		double[] dir = gpu ? vec(v, "direction", 1, 0, 0) : vec(v, "direction", 1, 0);
		set.accept("direction", GodotParticles.text(new double[] {GodotParticles.degrees(Math.toDegrees(Math.atan2(dir[1], dir[0])) + turn)}));
		set.accept("spread", GodotParticles.text(new double[] {Math.min(360, 2 * num(v, "spread", 45))}));
		double v0 = num(v, "initial_velocity_min", 0) * u * ss, v1 = num(v, "initial_velocity_max", 0) * u * ss;
		set.accept("speed", GodotParticles.text(v0 == v1 ? new double[] {v0} : new double[] {v0, v1}));
		double[] grav = gpu ? vec(v, "gravity", 0, -9.8, 0) : vec(v, "gravity", 0, 980);
		set.accept("gravity", GodotParticles.text(new double[] {grav[0] * ss * ss, grav[1] * ss * ss}));
		double damping = (num(v, "damping_min", 0) + num(v, "damping_max", 0)) / 2 * ss * ss;
		if (damping > 0) set.accept("drag", GodotParticles.text(new double[] {GodotParticles.drag(damping, (v0 + v1) / 2)}));
		double w0 = num(v, "angular_velocity_min", 0) * ss, w1 = num(v, "angular_velocity_max", 0) * ss;
		set.accept("spin", GodotParticles.text(w0 == w1 ? new double[] {w0} : new double[] {w0, w1}));
		double a0 = num(v, "angle_min", 0) + turn, a1 = num(v, "angle_max", 0) + turn;
		set.accept("angle", GodotParticles.text(a0 == a1 ? new double[] {a0} : new double[] {a0, a1}));
		// their picture: the texture (its first frame when a sheet), else Godot's one-pixel square
		BufferedImage img = picture(run, n, "texture");
		String key = n.res.get("texture") != null ? n.res.get("texture") : n.file + "#" + n.path + "/texture";
		if (img != null && n.get("texture#region") != null) key += "#" + n.get("texture#region");
		GodotText.Section mat = null;
		for (N up = n; up != null && mat == null; up = up.parent) {
			mat = section(run, up, "material");
			if (!Boolean.TRUE.equals(up.get("use_parent_material"))) break;
		}
		if (img != null && mat != null && Boolean.TRUE.equals(mat.props.get("particles_animation"))) {
			int hf = Math.max(1, (int) num(mat.props, "particles_anim_h_frames", 1)), vf = Math.max(1, (int) num(mat.props, "particles_anim_v_frames", 1));
			if (hf > 1 || vf > 1) {
				img = img.getSubimage(0, 0, Math.max(1, img.getWidth() / hf), Math.max(1, img.getHeight() / vf));
				key += "#0/" + hf + "x" + vf;
				if (num(v, "anim_speed_max", 0) != 0 || num(v, "anim_offset_max", 0) != 0) left.add("its sheet's frames (the first shown)");
			}
		}
		int bl = blend(run, n);
		if (img != null && bl == BlendModes.ADD) { img = GodotParticles.added(img); key += "#add"; } // (its black not drawn: Godot adds it)
		double base = 1;
		if (img != null) {
			// (scaled more one way than the other: that in the picture, its width the particle's size)
			double m = Math.max(sx, sy);
			if (Math.abs(sx - sy) > 1e-3 * m && m > 0) {
				int w = Math.max(1, (int) Math.round(img.getWidth() * sx / m)), h = Math.max(1, (int) Math.round(img.getHeight() * sy / m));
				BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
				java.awt.Graphics2D gr = out.createGraphics();
				gr.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
				gr.drawImage(img, 0, 0, w, h, null);
				gr.dispose();
				img = out;
				key += "#" + w + "x" + h;
				base = w * m;
			} else base = img.getWidth() * u;
			int icon = iconOf(run, key, n.res.get("texture") != null ? stem(n.res.get("texture")) : n.name, img);
			set.accept("particle", Integer.toString(icon));
		} else {
			base = u;
			set.accept("particle", "square");
		}
		// their size, colour and opacity over their life
		double scale = gpu ? (num(v, "scale_min", 1) + num(v, "scale_max", 1)) / 2 : (num(v, "scale_amount_min", 1) + num(v, "scale_amount_max", 1)) / 2;
		Res sCurve = gpu ? res(run, pm, "scale_curve") : res(run, v.get("scale_amount_curve"), n.ext, n.sub);
		if (sCurve != null && !"Curve".equals(sCurve.type)) sCurve = res(run, sCurve, sCurve.s.props.containsKey("curve") ? "curve" : "curve_x"); // (a CurveTexture's, a CurveXYZTexture's x)
		Res ramp = gpu ? res(run, pm, "color_ramp") : res(run, v.get("color_ramp"), n.ext, n.sub);
		if (ramp != null && !"Gradient".equals(ramp.type)) ramp = res(run, ramp, "gradient"); // (a GradientTexture1D's)
		Res alphaCurve = gpu ? res(run, pm, "alpha_curve") : null;
		if (alphaCurve != null && !"Curve".equals(alphaCurve.type)) alphaCurve = res(run, alphaCurve, "curve");
		double[] colour = v.get("color") instanceof GodotText.Call c && c.numbers().length >= 4 ? c.numbers() : new double[] {1, 1, 1, 1};
		// (the node's modulate and the scene's lights over the particles' own colour)
		double[] over = modulateExact(n);
		if (lit(run, n)) { float[] lc = run.lights.at(n.x, n.y, lightMask(n)); for (int i = 0; i < 3; i++) over[i] *= lc[i]; }
		// (their hue turned as Godot turns it: by the mean of its hue variation, all of them alike)
		double hueTurn = (num(v, "hue_variation_min", 0) + num(v, "hue_variation_max", 0)) / 2 * Math.PI * 2;
		int k = GodotParticles.STOPS;
		double[] size = new double[k], r = new double[k], gr = new double[k], b = new double[k], al = new double[k];
		for (int i = 0; i < k; i++) {
			double t = i / (k - 1.0);
			size[i] = Math.max(0, base * scale * (sCurve == null ? 1 : GodotParticles.curveAt(sCurve.s, t)));
			double[] c = ramp == null ? new double[] {1, 1, 1, 1} : GodotParticles.gradientAt(ramp.s, t);
			for (int j = 0; j < 4; j++) c[j] *= colour[j];
			c = GodotParticles.hue(c, hueTurn);
			r[i] = Math.max(0, Math.min(255, c[0] * over[0] * 255)); gr[i] = Math.max(0, Math.min(255, c[1] * over[1] * 255)); b[i] = Math.max(0, Math.min(255, c[2] * over[2] * 255));
			al[i] = Math.max(0, Math.min(100, c[3] * over[3] * 100 * (alphaCurve == null ? 1 : GodotParticles.curveAt(alphaCurve.s, t))));
		}
		double most = 0;
		for (double d : size) most = Math.max(most, d);
		set.accept("size", GodotParticles.text(GodotParticles.fewest(size, Math.max(0.05, most * 0.01))));
		set.accept("opacity", GodotParticles.text(GodotParticles.fewest(al, 0.6)));
		int stops = Math.max(GodotParticles.fewest(r, 1.5).length, Math.max(GodotParticles.fewest(gr, 1.5).length, GodotParticles.fewest(b, 1.5).length));
		StringBuilder cs = new StringBuilder();
		boolean white = true;
		for (int i = 0; i < stops; i++) {
			int at = stops == 1 ? 0 : stops == 2 ? i * (k - 1) : i;
			if (cs.length() > 0) cs.append(',');
			cs.append(Math.round(r[at])).append(',').append(Math.round(gr[at])).append(',').append(Math.round(b[at]));
			if (r[at] < 254.5 || gr[at] < 254.5 || b[at] < 254.5) white = false;
		}
		set.accept("color", cs.toString());
		if (img != null && !white) set.accept("tint", "true");
		if (bl == BlendModes.ADD) set.accept("blend", "add");
		else if (bl != BlendModes.COPY) left.add("its material's " + BlendModes.name(bl) + " blend (drawn normal: an emitter2D adds or not)");
		// what emitter2D has not
		for (String[] q : new String[][] {{"orbit_velocity", "orbits"}, {"linear_accel", "linear acceleration"}, {"radial_accel", "radial acceleration"},
			{"tangential_accel", "tangential acceleration"}, {"hue_variation", "each particle's own hue (their mean hue)"}})
			if (num(v, q[0] + "_min", 0) != 0 || num(v, q[0] + "_max", 0) != 0) left.add(q[1]);
		if (v.get("color_initial_ramp") != null) left.add("its initial colour ramp");
		if (Boolean.TRUE.equals(v.get("particle_flag_align_y"))) left.add("turning with their motion");
		if (Boolean.TRUE.equals(v.get("turbulence_enabled"))) left.add("turbulence");
		if (num(v, "collision_mode", 0) != 0) left.add("collisions");
		if (num(v, "sub_emitter_mode", 0) != 0) left.add("sub-emitters");
		if (Boolean.TRUE.equals(n.get("trail_enabled"))) left.add("trails");
		if (scale > 0 && Math.abs((gpu ? num(v, "scale_max", 1) - num(v, "scale_min", 1) : num(v, "scale_amount_max", 1) - num(v, "scale_amount_min", 1))) > scale * 0.2)
			left.add("each particle's own scale (the mean for all)");
		if (!left.isEmpty()) run.rep.notes.add(n.path + ": an emitter2D without " + String.join(", ", left));
		if (!n.shown) e.setVisibleInternal(false);
		done(cd, n, e, "emitter2D", e.name, cd.emitters.stream().filter(x -> x != e && x.name.equalsIgnoreCase(e.name)).count() == 0);
	}

	/** What a node became: how scripts name it and its object */
	/** A TextureRect the card's picture can be: over the whole card, the first thing drawn, shown plainly, stretched or
	 *  covering, no script on it and none of the game's scripts naming it */
	private static boolean backdrop(Run run, OCard cd, N n, int l, int tp, int r, int b) {
		if (!n.type.equals("TextureRect") || !n.shown || n.res.containsKey("script") || n.get("modulate") != null || n.get("self_modulate") != null) return false;
		if (l > 0 || tp > 0 || r < run.st.width || b < run.st.height) return false;
		if (!cd.partsList.isEmpty() || !cd.shapeList.isEmpty() || !cd.sprites.isEmpty() || cd.bitmapName != null && !cd.bitmapName.isEmpty()) return false;
		int mode = (int) num(n, "stretch_mode", 0);
		if (mode != 0 && mode != 6 || blend(run, n) != BlendModes.COPY) return false;
		if (run.logic != null) for (String k : run.logic.keys) if (k.endsWith("/" + n.name) || k.equals("unique:" + n.name)) return false;
		return true;
	}

	private static void done(OCard cd, N n, OObject o, String kind, String name, boolean unique) {
		n.kind = kind;
		n.ref = "card " + cd.id + " " + kind + " " + o.id;
		n.part = unique && !name.isEmpty() ? kind + " " + GodotDraft.quote(name) : kind + " id " + o.id;
	}

	private static int shapeId(OCardBase cd) {
		int id = cd.newPartId();
		for (boolean taken = true; taken; ) { taken = false; for (OShape s : cd.shapeList) if (s.id == id) { id++; taken = true; } }
		return id;
	}

	private static String items(N n, String prefix) {
		TreeMap<Integer, String> items = new TreeMap<>();
		for (Map.Entry<String, Object> e : n.props.entrySet()) {
			Matcher m = Pattern.compile(Pattern.quote(prefix) + "(\\d+)/text").matcher(e.getKey());
			if (m.matches() && e.getValue() instanceof String s) items.put(Integer.parseInt(m.group(1)), s);
		}
		return String.join("\n", items.values());
	}

	/**
	 * The text of a check box in Godot's own theme: light grey on what is behind it (a label's is white). A button with a
	 * face keeps HyperZebra's black on its face.
	 */
	static final Color GODOT_CONTROL_TEXT = new Color(0.875f, 0.875f, 0.875f);

	private static Color colour(GodotText.Call c, Color def) {
		if (c == null) return def;
		double[] v = c.numbers();
		if (v.length < 3) return def;
		float a = v.length > 3 && !Double.isNaN(v[3]) ? (float) v[3] : 1f;
		return new Color(clamp(v[0]), clamp(v[1]), clamp(v[2]), Math.max(0f, Math.min(1f, a)));
	}

	private static float clamp(double d) { return Double.isNaN(d) ? 0f : (float) Math.max(0, Math.min(1, d)); }

	private static String fmt(double d) { return d == Math.rint(d) ? Long.toString((long) d) : Double.toString(Math.round(d * 100) / 100.0); }

	/** A node's picture (a PNG, JPEG, BMP, GIF or WebP of the project; an AtlasTexture's region), or null */
	/**
	 * The animations of an AnimatedSprite2D's SpriteFrames (a sub resource or a .tres file) made animation resources, once a
	 * run: an animation's frames centred on its largest, each frame its duration over the animation's speed, looping or
	 * played once, tinted. {the id of the one the node shows (want, else its animation, else "default"), that animation's
	 * frames a second when its frames are all as long, else 0}; null when it has no pictures
	 */
	@SuppressWarnings("unchecked")
	private static String[] animations(Run run, N n, int tint, float[] light, String want) throws IOException {
		GodotText.Section res = null; Map<String, String> ext = null; Map<String, GodotText.Section> sub = null;
		String key, name;
		if (n.get("sprite_frames#frames") instanceof Object[] o) {
			res = (GodotText.Section) o[0]; ext = (Map<String, String>) o[1]; sub = (Map<String, GodotText.Section>) o[2];
			key = n.file + "#" + o[3]; name = n.name;
		} else {
			String f = n.res.get("sprite_frames");
			if (f == null || !f.endsWith(".tres") || !new File(run.plan.folder, f).isFile()) return null;
			ext = new HashMap<>(); sub = new HashMap<>();
			for (GodotText.Section x : GodotText.parse(Files.readString(new File(run.plan.folder, f).toPath(), StandardCharsets.UTF_8))) {
				if (x.tag.equals("ext_resource")) { String q = resolve(run.plan, x.attr("path")); if (q == null) q = resolve(run.plan, x.attr("uid")); if (q != null) ext.put(x.attr("id"), q); }
				else if (x.tag.equals("sub_resource")) sub.put(x.attr("id"), x);
				else if (x.tag.equals("resource")) res = x;
			}
			if (res == null) return null;
			run.used.add(f);
			key = f; name = stem(f);
		}
		key += "#" + Integer.toHexString(tint) + (light == null ? "" : "#" + light[0] + "," + light[1] + "," + light[2]);
		Map<String, String> made = run.animations.get(key);
		if (made == null) {
			made = new LinkedHashMap<>();
			run.animations.put(key, made);
			Map<String, BufferedImage> pictures = new HashMap<>();
			if (res.props.get("animations") instanceof List<?> list) for (Object ao : list) {
				if (!(ao instanceof Map<?, ?> a)) continue;
				String an = String.valueOf(a.get("name") == null ? "default" : a.get("name"));
				double speed = a.get("speed") instanceof Double sp && sp > 0 ? sp : 5;
				boolean loop = !Boolean.FALSE.equals(a.get("loop"));
				List<BufferedImage> imgs = new ArrayList<>(); List<Double> lengths = new ArrayList<>();
				String file = null;
				if (a.get("frames") instanceof List<?> fl) for (Object fo : fl) {
					if (!(fo instanceof Map<?, ?> fm)) continue;
					Object[] pic = picture(fm.get("texture"), ext, sub, 0);
					if (pic == null) continue;
					String path = (String) pic[0];
					if (!pictures.containsKey(path)) {
						File pf = new File(run.plan.folder, path);
						BufferedImage pi = null;
						try { pi = pf.isFile() ? MediaFiles.readPicture(pf) : null; } catch (IOException | RuntimeException x) { pi = null; }
						pictures.put(path, pi);
						if (pi != null) run.used.add(path);
					}
					BufferedImage img = pictures.get(path);
					if (img == null) continue;
					if (pic[1] instanceof GodotText.Call r) {
						double[] v = r.numbers();
						if (v.length == 4 && v[0] >= 0 && v[1] >= 0 && v[2] > 0 && v[3] > 0 && v[0] + v[2] <= img.getWidth() && v[1] + v[3] <= img.getHeight())
							img = img.getSubimage((int) v[0], (int) v[1], (int) v[2], (int) v[3]);
					}
					if ((tint | 0xff000000) != 0xffffffff) img = tinted(img, tint | 0xff000000);
					if (light != null) img = GodotLights.times(img, light);
					imgs.add(img);
					lengths.add(fm.get("duration") instanceof Double dd ? dd : 1.0);
					if (file == null) file = path;
				}
				if (imgs.isEmpty()) continue;
				int w = 0, h = 0;
				for (BufferedImage img : imgs) { w = Math.max(w, img.getWidth()); h = Math.max(h, img.getHeight()); }
				List<int[]> frames = new ArrayList<>(); List<Integer> delays = new ArrayList<>();
				boolean even = true;
				for (int i = 0; i < imgs.size(); i++) {
					BufferedImage img = imgs.get(i), full = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
					java.awt.Graphics2D g = full.createGraphics();
					g.drawImage(img, (w - img.getWidth()) / 2, (h - img.getHeight()) / 2, null);
					g.dispose();
					frames.add(full.getRGB(0, 0, w, h, null, 0, w));
					delays.add((int) Math.round(lengths.get(i) / speed * 1000));
					if (lengths.get(i) != 1.0) even = false;
				}
				int id = MediaImport.addAnimation(run.st.rsrc, name + " " + an, GifImport.fromFrames(frames, w, h, delays, loop ? 0 : 1), 1000);
				ledger(run, AssetLedger.refResource("ANIM", id), file);
				run.rep.taken.add(file + " → animation " + id + " \"" + name + " " + an + "\" (" + frames.size() + (frames.size() == 1 ? " frame)" : " frames)"));
				made.put(an, id + "\t" + (even ? speed : 0));
			}
		}
		String shown = want != null ? want : n.get("animation") != null ? String.valueOf(n.get("animation")) : "default";
		String got = made.get(shown);
		return got == null ? null : got.split("\t");
	}

	private static BufferedImage picture(Run run, N n, String key) {
		if (n.get(key + "#image") instanceof BufferedImage made) return made;
		String f = n.res.get(key);
		if (f == null) return null;
		File file = new File(run.plan.folder, f);
		if (!file.isFile()) { run.rep.notes.add(n.path + ": " + f + " is missing"); return null; }
		BufferedImage img;
		// (WebP, the pictures of most Godot projects, and Photoshop files as the asset import reads them)
		try { img = MediaFiles.readPicture(file); } catch (IOException | RuntimeException e) { img = null; }
		if (img == null) { run.rep.notes.add(n.path + ": " + f + " is a picture HyperZebra does not read here (PNG, JPEG, BMP, GIF, WebP)"); return null; }
		run.used.add(f);
		if (n.get(key + "#region") instanceof GodotText.Call r) {
			double[] v = r.numbers();
			if (v.length == 4) {
				int x = (int) v[0], y = (int) v[1], w = (int) v[2], h = (int) v[3];
				if (x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= img.getWidth() && y + h <= img.getHeight()) img = img.getSubimage(x, y, w, h);
			}
		}
		if (Boolean.TRUE.equals(n.get("region_enabled")) && n.get("region_rect") instanceof GodotText.Call r) {
			double[] v = r.numbers();
			int x = (int) v[0], y = (int) v[1], w = (int) v[2], h = (int) v[3];
			if (x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= img.getWidth() && y + h <= img.getHeight()) img = img.getSubimage(x, y, w, h);
		}
		return img;
	}

	private static Integer icon(Run run, N n, String key) throws IOException {
		BufferedImage img = picture(run, n, key);
		return img == null ? null : iconOf(run, n.res.get(key) + (n.props.containsKey(key + "#region") ? "#" + n.get(key + "#region") : ""), stem(n.res.get(key)), img);
	}

	private static int iconOf(Run run, String key, String name, BufferedImage img) throws IOException {
		Integer id = run.icons.get(key);
		if (id != null) return id;
		id = MediaImport.addIcon(run.st.rsrc, name, img, 1000);
		run.icons.put(key, id);
		String file = key.contains("#") ? key.substring(0, key.indexOf('#')) : key;
		ledger(run, AssetLedger.refResource("ICON", id), file);
		run.rep.taken.add(file + " → icon " + id + " \"" + name + "\"");
		return id;
	}

	/** The ledger row of a stack's asset made from a file of the project (its licence the plan's) */
	private static void ledger(Run run, String ref, String path) {
		AssetLedger l = AssetLedger.of(run.st, true);
		AssetLedger.Row r = new AssetLedger.Row();
		r.ref = ref;
		r.source = run.plan.name + ":" + path;
		r.origin = "";
		r.author = "";
		r.license = run.plan.license;
		r.klass = AssetLicenses.classOf(run.plan.license);
		r.credit = AssetLicenses.credit(stem(path), "", run.plan.license);
		l.put(r, null);
	}

	/** The scene's tiles and 3D nodes on the card (EngineAssetImport.GodotScene: the 2D nodes are made here, not there) */
	private static void space(Run run, Scene sc, OCard cd) {
		EnginePackage.Entry e = run.pkg.entry(sc.path);
		if (e == null) { run.rep.left.add(sc.path + " — its tiles and 3D nodes: not found in the project"); return; }
		boolean had = cd.world3d != null;
		EngineAssetImport.Run r = new EngineAssetImport.Run(run.pkg, run.st, cd, run.rep, run.assets);
		run.assets = r;
		EngineAssetImport.Choice c = new EngineAssetImport.Choice(e);
		c.license = run.plan.license;
		c.author = "";
		EngineAssetImport.GodotScene g = new EngineAssetImport.GodotScene(r, c);
		g.only3D = true;
		g.depthOf = run.tileDepths;
		g.piecesOf = run.tilePieces;
		g.lights = run.lights;
		g.clearColour = run.plan.clearColour | 0xff000000;
		int nodes = run.rep.nodes.size();
		try { g.read(); }
		catch (IOException | xTalkException | RuntimeException x) { run.rep.left.add(sc.path + " — " + (x instanceof IllegalArgumentException ? ModelError.text(x) : String.valueOf(x.getMessage()))); }
		run.ids3D = g.idsByPath;
		run.follows3D = g.followLinks;
		run.modelAssets.putAll(g.modelAssets);
		run.modelChoice = c;
		if (!had && run.rep.nodes.size() == nodes && g.boards == 0 && cd.world3d != null) cd.world3d = null; // (only tiles: no 3D space)
		// (no WorldEnvironment: Godot's clear colour behind the 3D, as a 2D card's rectangle - which over the background would hide it: own3D)
		if (cd.world3d != null && !g.groundSaid) {
			int k = g.clearColour;
			try { Scene3DWorld.of(cd, true).setSetting("skycolor", ((k >> 16) & 255) + "," + ((k >> 8) & 255) + "," + (k & 255)); }
			catch (xTalkException x) { run.rep.notes.add(sc.path + ": the clear colour could not be the 3D space's: " + x.getMessage()); }
		}
		run.used.addAll(r.usedByScenes);
	}

	private static final Set<String> BUTTON_TYPES = Set.of("Button", "CheckBox", "CheckButton", "OptionButton", "MenuButton", "LinkButton", "TextureButton");

	// ------------------------------------------------------------------------------------------------ the game's scripts in HyperZebraTalk (§9.6)

	/**
	 * The author's scripts made into HyperZebraTalk (GodotLogic): the autoloads, and the scripts on the nodes of the cards'
	 * scenes (the main scene's first), each known by where its first node is in the game's tree (/root/Main/UI); null when
	 * nothing was made
	 */
	private static GodotLogic.Result logic(Run run, List<Scene> cards) {
		Map<String, String> autoloads = new LinkedHashMap<>();
		for (Map.Entry<String, String> e : run.plan.autoloads.entrySet()) autoloads.put(e.getKey(), "res://" + e.getValue());
		List<String> seen = new ArrayList<>();
		Map<String, String> paths = new HashMap<>();
		List<String> cardScenes = new ArrayList<>();
		Map<String, String> cardNames = new LinkedHashMap<>();
		for (Scene sc : cards) { sceneScripts(run.plan, sc.path, null, seen, paths, 0); cardScenes.add("res://" + sc.path); cardNames.put("res://" + sc.path, sc.name); }
		GodotLogic.Result r = GodotLogic.convert(run.plan.folder, autoloads, seen, paths, run.plan.scriptActions, cardScenes, cardNames);
		return r.script.isEmpty() ? null : r;
	}

	/** A sound file of the project as a stack sound, made once: its name is the file's without the extension */
	private static String sound(Run run, String f) throws IOException {
		String name = run.sounds.get(f);
		if (name == null) {
			name = stem(f);
			int id = MediaImport.addFile(run.st.rsrc, new File(run.plan.folder, f), "SND", name, 1000);
			ledger(run, AssetLedger.refResource("SND", id), f);
			run.sounds.put(f, name);
			run.used.add(f);
			run.rep.taken.add(f + " → sound \"" + name + "\"");
			File imp = new File(run.plan.folder, f + ".import");
			if (imp.isFile() && Pattern.compile("(?m)^edit/loop_mode=[234]\\s*$").matcher(Files.readString(imp.toPath(), StandardCharsets.UTF_8)).find())
				run.loopingSounds.add(name);
		}
		return name;
	}

	/**
	 * The sounds the converted scripts load (GODOT-NODES-SPEC-ja.md §2.3): each file a stack sound play takes by its name, and
	 * every sound file in a folder the scripts load from by a path they make as they run.
	 */
	private static void scriptSounds(Run run, GodotLogic.Result r) throws IOException {
		java.util.Set<String> files = new java.util.LinkedHashSet<>();
		for (String p : r.sounds) files.add(p.substring("res://".length()));
		for (String folder : r.soundFolders) {
			File dir = new File(run.plan.folder, folder.substring("res://".length()));
			if (!dir.isDirectory()) continue;
			try (java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(dir.toPath())) {
				walk.filter(x -> x.getFileName().toString().matches("(?i)[^.].*\\.(wav|ogg|mp3)")).sorted()
					.forEach(x -> files.add(run.plan.folder.toPath().relativize(x).toString().replace(File.separatorChar, '/')));
			}
		}
		for (String f : files) {
			if (!new File(run.plan.folder, f).isFile()) { run.rep.notes.add("res://" + f + " is missing"); continue; }
			try { sound(run, f); }
			catch (IOException | RuntimeException e) { run.rep.notes.add("res://" + f + ": not a sound HyperZebra plays (" + e.getMessage() + ")"); }
		}
		// (the ones Godot's import makes loop: the scripts' sounds of them loop, gdAudioFile reads this)
		if (!r.sounds.isEmpty() || !r.soundFolders.isEmpty()) run.st.setUserProp("gdSoundLoops", String.join("\n", run.loopingSounds));
	}

	/**
	 * The pictures the converted scripts load (preload("res://…"), GODOT-NODES-SPEC-ja.md §6): each in the stack's property the
	 * script reads it from, as Base64 PNG, with its "width,height" (Godot's size of it) in the property + "Size". An SVG is
	 * read as shapes and drawn at twice its size.
	 */
	/** The fonts the scripts' themes name (GODOT-NODES-SPEC-ja.md §7.4): the stack's own fonts, which its texts are drawn with */
	private static void fonts(Run run, GodotLogic.Result r) {
		for (Map.Entry<String, String> e : r.fonts.entrySet()) {
			String rel = e.getKey().substring("res://".length());
			File f = new File(run.plan.folder, rel);
			try {
				byte[] sfnt = FontFiles.sfnt(Files.readAllBytes(f.toPath()));
				boolean otf = FontFiles.be32(sfnt, 0) == 0x4F54544F;
				File tmp = File.createTempFile("hzfont", otf ? ".otf" : ".ttf");
				try {
					Files.write(tmp.toPath(), sfnt);
					MediaImport.addFile(run.st.rsrc, tmp, "sfnt", e.getValue(), 1000);
				} finally { tmp.delete(); }
				run.used.add(rel);
				run.rep.taken.add(rel + " → font \"" + e.getValue() + "\"");
			} catch (IOException | RuntimeException x) { run.rep.notes.add(e.getKey() + ": the font cannot be read"); }
		}
		if (!r.fonts.isEmpty()) UiHost.get().stackStrikeFontForget(run.st.rsrc);
	}

	private static void pictures(Run run, GodotLogic.Result r, OCard owner) {
		for (Map.Entry<String, String> e : r.pictures.entrySet()) {
			String rel = e.getKey().substring("res://".length());
			File f = new File(run.plan.folder, rel);
			if (!f.isFile()) { run.rep.notes.add(e.getKey() + " is missing"); continue; }
			BufferedImage img = null, one = null;
			int w = 0, h = 0, spriteIcon = -1;
			try {
				if (rel.toLowerCase(Locale.ROOT).endsWith(".svg")) {
					List<OShape> shapes = ShapeSvg.read(f, owner);
					String head = Files.readString(f.toPath(), StandardCharsets.UTF_8);
					Matcher m = Pattern.compile("<svg\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(head);
					String tag = m.find() ? m.group() : "";
					w = svgLength(tag, "width");
					h = svgLength(tag, "height");
					Matcher vb = Pattern.compile("viewBox\\s*=\\s*\"[-\\d.]+[\\s,]+[-\\d.]+[\\s,]+([\\d.]+)[\\s,]+([\\d.]+)\"").matcher(tag);
					if ((w <= 0 || h <= 0) && vb.find()) { w = (int) Math.round(Double.parseDouble(vb.group(1))); h = (int) Math.round(Double.parseDouble(vb.group(2))); }
					if (w <= 0 || h <= 0) { w = 128; h = 128; }
					img = svgImage(shapes, w, h, 2);
					// (the tile layers draw the picture's own pixels: at its own size too, GODOT-NODES-SPEC-ja.md §9.5)
					if (r.tiles) one = svgImage(shapes, w, h, 1);
				} else {
					img = MediaFiles.readPicture(f);
					if (img != null) { w = img.getWidth(); h = img.getHeight(); }
				}
			} catch (Exception x) { img = null; }
			if (img == null) { run.rep.notes.add(e.getKey() + ": a picture HyperZebra does not read here (PNG, JPEG, BMP, GIF, WebP, SVG)"); continue; }
			java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
			try { javax.imageio.ImageIO.write(img, "png", png); } catch (IOException x) { continue; }
			run.st.setUserProp(e.getValue(), java.util.Base64.getEncoder().encodeToString(png.toByteArray()));
			run.st.setUserProp(e.getValue() + "Size", w + "," + h);
			// (the scripts make sprites: the picture a stack icon too, its id and its pixels per texture pixel, GODOT-NODES-SPEC-ja.md §9.2)
			if (r.sprites) {
				try {
					int id = iconOf(run, rel + "#script", e.getValue(), img);
					spriteIcon = id;
					run.st.setUserProp(e.getValue() + "Icon", id + "," + (img.getWidth() == w ? "1" : Double.toString(img.getWidth() / (double) w)));
				} catch (IOException x) { run.rep.notes.add(e.getKey() + ": not made an icon (" + x.getMessage() + ")"); }
				// (the scripts' shaders take a sprite sheet's background out: its colours, for the sprites' keyColor, §11)
				String key = r.keyed ? backgroundKey(img) : null;
				if (key != null) run.st.setUserProp(e.getValue() + "Key", key);
			}
			if (r.tiles) {
				try {
					int id = one == null && spriteIcon >= 0 ? spriteIcon : iconOf(run, rel + "#tile", e.getValue() + "Tile", one != null ? one : img);
					run.st.setUserProp(e.getValue() + "TileIcon", Integer.toString(id));
				} catch (IOException | RuntimeException x) { run.rep.notes.add(e.getKey() + ": not made a tile icon (" + x.getMessage() + ")"); }
			}
			// (the parts of it draw_texture_rect_region draws: cut into cells of their sizes, §12)
			if (!r.cells.isEmpty() && img.getWidth() == w) {
				for (String wh : r.cells) {
					String cells = cells(img, wh);
					if (cells != null) run.st.setUserProp(e.getValue() + "Cells" + wh, cells);
				}
			}
			run.used.add(rel);
		}
	}

	/**
	 * A picture cut into cells of a size ("16x16"), row by row: each cell's Base64 PNG a line, its pixels made as many times
	 * bigger as keep a small cell sharp when it is drawn bigger (up to 4 times, 64 pixels); null when the picture is not made of
	 * such cells or of too many (GODOT-NODES-SPEC-ja.md §12)
	 */
	static String cells(BufferedImage img, String wh) {
		int cw = Integer.parseInt(wh.substring(0, wh.indexOf('x'))), ch = Integer.parseInt(wh.substring(wh.indexOf('x') + 1));
		int w = img.getWidth(), h = img.getHeight();
		if (w % cw != 0 || h % ch != 0 || (w / cw) * (h / ch) > 1024) return null;
		int k = Math.max(1, Math.min(4, 64 / Math.max(cw, ch)));
		StringBuilder out = new StringBuilder();
		for (int y = 0; y < h; y += ch) for (int x = 0; x < w; x += cw) {
			BufferedImage c = new BufferedImage(cw * k, ch * k, BufferedImage.TYPE_INT_ARGB);
			for (int j = 0; j < ch * k; j++) for (int i = 0; i < cw * k; i++) c.setRGB(i, j, img.getRGB(x + i / k, y + j / k));
			java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
			try { javax.imageio.ImageIO.write(c, "png", png); } catch (IOException e) { return null; }
			if (out.length() > 0) out.append('\n');
			out.append(java.util.Base64.getEncoder().encodeToString(png.toByteArray()));
		}
		return out.toString();
	}

	/**
	 * The colours of a picture's background when it fills the picture's edges, as a sprite sheet drawn on a plain colour or a
	 * light checked one: up to 3 colours (each the mean of the edge pixels near the commonest one left), how near to one a pixel
	 * goes (tolerance: as near as 95 in 100 of the edge pixels are, and a little more) and over how much more it comes back
	 * (feather), as gdPictureKey gives them: "r,g,b;r,g,b\ntolerance\nfeather"; null when its edges are clear or of many
	 * colours (GODOT-NODES-SPEC-ja.md §11)
	 */
	static String backgroundKey(BufferedImage img) {
		int w = img.getWidth(), h = img.getHeight();
		if (w < 8 || h < 8) return null;
		List<Integer> edge = new ArrayList<>();
		int clear = 0, all = 0;
		for (int d = 0; d < 2; d++) {
			for (int x = 0; x < w; x++) for (int y : new int[] {d, h - 1 - d}) { int p = img.getRGB(x, y); all++; if ((p >>> 24) < 250) clear++; else edge.add(p & 0xFFFFFF); }
			for (int y = 2; y < h - 2; y++) for (int x : new int[] {d, w - 1 - d}) { int p = img.getRGB(x, y); all++; if ((p >>> 24) < 250) clear++; else edge.add(p & 0xFFFFFF); }
		}
		if (clear * 10 > all) return null;
		List<int[]> keys = new ArrayList<>();
		List<Integer> left = new ArrayList<>(edge);
		while (keys.size() < 3 && left.size() * 20 > all) {
			Map<Integer, Integer> buckets = new HashMap<>();
			for (int p : left) buckets.merge((p >> 20 & 15) << 8 | (p >> 12 & 15) << 4 | (p >> 4 & 15), 1, Integer::sum);
			int b = java.util.Collections.max(buckets.entrySet(), Map.Entry.comparingByValue()).getKey();
			long sr = 0, sg = 0, sb = 0; int n = 0;
			for (int p : left) if (((p >> 20 & 15) << 8 | (p >> 12 & 15) << 4 | (p >> 4 & 15)) == b) { sr += p >> 16 & 255; sg += p >> 8 & 255; sb += p & 255; n++; }
			int[] c = {(int) (sr / n), (int) (sg / n), (int) (sb / n)};
			// (the pixels near it, and their mean)
			List<Integer> near = new ArrayList<>(), rest = new ArrayList<>();
			for (int p : left) (rms(p, c) <= 24 ? near : rest).add(p);
			if (near.size() * 20 < all) break;
			sr = sg = sb = 0;
			for (int p : near) { sr += p >> 16 & 255; sg += p >> 8 & 255; sb += p & 255; }
			keys.add(new int[] {(int) Math.round(sr / (double) near.size()), (int) Math.round(sg / (double) near.size()), (int) Math.round(sb / (double) near.size())});
			left = rest;
		}
		if (keys.isEmpty() || left.size() * 10 > all) return null;
		double[] ds = new double[edge.size()];
		for (int i = 0; i < ds.length; i++) {
			double best = Double.MAX_VALUE;
			for (int[] k : keys) best = Math.min(best, rms(edge.get(i), k));
			ds[i] = best;
		}
		java.util.Arrays.sort(ds);
		int tolerance = (int) Math.max(6, Math.min(48, Math.ceil(ds[(int) (ds.length * 0.95)]) + 2));
		int feather = Math.max(4, Math.min(24, tolerance / 2));
		StringBuilder out = new StringBuilder();
		for (int[] k : keys) out.append(out.length() == 0 ? "" : ";").append(k[0]).append(',').append(k[1]).append(',').append(k[2]);
		return out.append('\n').append(tolerance).append('\n').append(feather).toString();
	}
	private static double rms(int p, int[] c) {
		int dr = (p >> 16 & 255) - c[0], dg = (p >> 8 & 255) - c[1], db = (p & 255) - c[2];
		return Math.sqrt((dr * dr + dg * dg + db * db) / 3.0);
	}

	/** An SVG picture's shapes drawn at a scale */
	private static BufferedImage svgImage(List<OShape> shapes, int w, int h, int scale) {
		BufferedImage img = new BufferedImage(w * scale, h * scale, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = img.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.scale(scale, scale);
		for (OShape sh : shapes) {
			java.awt.Graphics2D gs = (java.awt.Graphics2D) g.create();
			gs.translate(sh.left, sh.top);
			sh.render(gs);
			gs.dispose();
		}
		g.dispose();
		return img;
	}

	private static int svgLength(String tag, String attr) {
		Matcher m = Pattern.compile("\\b" + attr + "\\s*=\\s*\"\\s*([\\d.]+)(px)?\\s*\"").matcher(tag);
		return m.find() ? (int) Math.round(Double.parseDouble(m.group(1))) : 0;
	}

	/** The scripts on a scene's nodes and on the scenes it instances (res://…), with their nodes' paths; top: where its root is (null: /root/<its name>) */
	private static void sceneScripts(Plan p, String file, String top, List<String> seen, Map<String, String> paths, int depth) {
		if (depth > 8) return;
		List<GodotText.Section> secs;
		try { secs = GodotText.parse(Files.readString(new File(p.folder, file).toPath(), StandardCharsets.UTF_8)); }
		catch (IOException | RuntimeException e) { return; }
		Map<String, String> ext = new HashMap<>();
		for (GodotText.Section s : secs) {
			if (!s.tag.equals("ext_resource")) continue;
			String r = resolve(p, s.attr("path"));
			if (r == null) r = resolve(p, s.attr("uid"));
			if (r != null) ext.put(s.attr("id"), r);
		}
		String root = top;
		for (GodotText.Section s : secs) {
			if (!s.tag.equals("node") || s.attr("name") == null) continue;
			String name = s.attr("name"), par = s.attr("parent");
			if (par == null && root == null) root = "/root/" + name;
			if (root == null) continue;
			String at = par == null ? root : root + "/" + (par.equals(".") ? name : par + "/" + name);
			if (s.attrs.get("instance") instanceof GodotText.Call c && c.name.equals("ExtResource") && ext.get(c.first()) != null && ext.get(c.first()).endsWith(".tscn"))
				sceneScripts(p, ext.get(c.first()), at, seen, paths, depth + 1);
			if (s.props.get("script") instanceof GodotText.Call c && c.name.equals("ExtResource") && ext.get(c.first()) != null && ext.get(c.first()).endsWith(".gd")) {
				String sc = "res://" + ext.get(c.first());
				if (!seen.contains(sc)) seen.add(sc);
				paths.putIfAbsent(sc, at);
			}
		}
	}

	/**
	 * gd3Asset with the stack's model of each model file the scenes' nodes are (§9.6.1): those the cards' 3D spaces have, the
	 * others (a scene the scripts instance) kept now as theirs would be
	 */
	private static String models(Run run, GodotLogic.Result lg) {
		StringBuilder b = new StringBuilder("function gd3Asset p\n");
		for (String res : lg.models) {
			String file = res.startsWith("res://") ? res.substring("res://".length()) : res;
			String asset = run.modelAssets.get(file);
			if (asset == null && run.pkg != null && run.pkg.entry(file) != null) {
				EngineAssetImport.Choice c = run.modelChoice;
				if (c == null) {
					c = new EngineAssetImport.Choice(run.pkg.entry(file));
					c.license = run.plan.license;
					c.author = "";
				}
				asset = EngineAssetImport.modelAsset(run.pkg, run.st, run.rep, c, file);
				if (asset != null) run.modelAssets.put(file, asset);
			}
			if (asset != null) b.append("  if p is ").append(GodotDraft.quote(res)).append(" then return ").append(GodotDraft.quote(asset)).append('\n');
		}
		return b.append("  return empty\nend gd3Asset").toString();
	}

	/** The project's audio buses as sound channels: set as the stack opens, and what the scripts know of them (GodotAudio) */
	private static void channels(Run run) {
		String script = run.st.scriptList == null ? "" : String.join("\n", run.st.scriptList);
		if (run.logic != null && script.contains("gdBus")) run.st.setUserProp("gdBuses", GodotAudio.property(run.plan.buses));
		List<String> lines = GodotAudio.opening(run.plan.buses);
		if (lines.isEmpty()) return;
		run.st.setScript(GodotAudio.opens(script, lines));
		run.st.changed = true;
		for (GodotAudio.Bus b : run.plan.buses)
			if (!b.others.isEmpty()) run.rep.notes.add("the audio bus \"" + b.name + "\": its " + String.join(", ", b.others) + " not in HyperZebra (a sound channel has a volume, muffle and reverb)");
	}
	/** The sound channel of a sound player's bus, written after play "…"; "" for one on Master as it is */
	private static String onChannel(Run run, N n) {
		String bus = n.get("bus") == null ? "Master" : n.get("bus").toString();
		if (run.plan.buses.stream().noneMatch(b -> b.name.equals(bus))) return "";
		return bus.equals("Master") && GodotAudio.plain(run.plan.buses, bus) ? "" : " on soundChannel " + GodotDraft.quote(bus);
	}

	/** The converted scripts into the stack's script, and what the report says of them */
	private static void logicNotes(Run run) {
		GodotLogic.Result lg = run.logic;
		if (lg == null) return;
		String was = run.st.scriptList == null ? "" : String.join("\n", run.st.scriptList).strip();
		String made = notice(run) + lg.script.replace(GodotLogic.GD3_ASSET, models(run, lg));
		run.st.setScript(was.isEmpty() ? made : was + "\n\n" + made);
		run.st.changed = true;
		run.rep.notes.add("the game's scripts made into HyperZebraTalk in the stack's script: " + lg.scripts + (lg.scripts == 1 ? " script, " : " scripts, ")
			+ lg.made + " of " + lg.statements + " lines run (" + (lg.statements == 0 ? 0 : lg.made * 100 / lg.statements) + " %); " + run.called
			+ (run.called == 1 ? " button calls" : " buttons call") + " the game's functions, " + run.bound + " parts are bound to their nodes"
			+ (lg.live.isEmpty() ? "" : ", " + lg.live.size() + (lg.live.size() == 1 ? " node is" : " nodes are") + " made the game's as the card opens (the parts made of them hidden while it plays)"));
		if (lg.made < lg.statements)
			run.rep.left.add("some of what the game's scripts make (3D nodes, shaders, await in a loop…) is not made yet: \"-- [Godot] …\" lines (GODOT-NODES-SPEC-ja.md)");
		for (String n : lg.notes) run.rep.notes.add(n);
	}

	/**
	 * Someone else's code made into the stack's script (a licence that allows it: MIT, Apache, BSD, CC0, CC-BY…): its notice
	 * at the top of what was made (the project, its copyright lines, its licence) and a row of the stack's asset ledger with
	 * the licence's text, as the licence asks. The author's own code has none.
	 */
	private static String notice(Run run) {
		if (run.plan.own()) return "";
		String text = "";
		File doc = null;
		try { doc = licenseDocument(run.plan.folder); if (doc != null) text = Files.readString(doc.toPath(), StandardCharsets.UTF_8); }
		catch (IOException | RuntimeException e) { text = ""; }
		List<String> copyright = new ArrayList<>();
		for (String l : text.replace("\r\n", "\n").replace('\r', '\n').split("\n")) if (l.strip().toLowerCase(Locale.ROOT).startsWith("copyright") && copyright.size() < 4) copyright.add(l.strip());
		StringBuilder b = new StringBuilder();
		b.append("-- Made from the GDScript of \"").append(run.plan.name).append("\" (").append(run.plan.license).append(").\n");
		for (String c : copyright) b.append("-- ").append(c).append('\n');
		b.append("-- The licence's text is kept in the stack's asset ledger (Credits).\n\n");
		AssetLedger l = AssetLedger.of(run.st, true);
		AssetLedger.Row r = new AssetLedger.Row();
		r.ref = "script:stack";
		r.source = run.plan.name + ":*.gd";
		r.origin = doc == null ? "" : doc.getName();
		r.author = copyright.isEmpty() ? AssetLicenses.author(text) : copyright.get(0).replaceFirst("(?i)^copyright\\s*(\\(c\\)|©)?\\s*", "");
		r.license = run.plan.license;
		r.klass = AssetLicenses.classOf(run.plan.license);
		r.credit = AssetLicenses.credit(run.plan.name + " scripts", r.author, run.plan.license);
		l.put(r, text.isEmpty() ? null : text);
		return b.toString();
	}

	// ------------------------------------------------------------------------------------------------ scripts

	/** Every node's script: kept (the author's own) or named, its signals noted and its draft made into the objects' scripts */
	private static void scripts(Run run, OCard cd, N root, Map<String, N> byPath, List<GodotDraft.Signal> signals) throws IOException {
		Map<String, String> cardsByScene = new HashMap<>();
		for (Scene s : run.plan.scenes) if (s.chosen) cardsByScene.put(s.path, s.name);
		GodotDraft.Names names = new GodotDraft.Names() {
			@Override public String part(String p) { N n = find(byPath, p); return n == null ? null : n.part; }
			@Override public String kind(String p) { N n = find(byPath, p); return n == null ? "" : n.kind; }
			@Override public String channel(String p) { N n = find(byPath, p); return n == null ? "" : onChannel(run, n); }
			@Override public String card(String scene) { return cardsByScene.get(scene); }
			@Override public GodotDraft.Autoload autoload(String name) { return run.autoloadScripts.get(name); }
		};
		// what goes into each object's script: signal lines first, then drafts
		LinkedHashMap<String, List<String>> heads = new LinkedHashMap<>(), bodies = new LinkedHashMap<>();
		Map<String, String> scriptOf = new HashMap<>();
		for (N n : byPath.values()) { String s = n.res.get("script"); if (s != null && s.endsWith(".gd")) scriptOf.put(n.path, s); }
		List<GodotDraft.Signal> all = new ArrayList<>(signals);
		Map<String, GodotDraft.Draft> drafts = new LinkedHashMap<>();
		for (N n : byPath.values()) {
			String s = scriptOf.get(n.path);
			if (s == null) {
				if (n.res.containsKey("script")) run.rep.notes.add(n.path + ": its script " + n.res.get("script") + " is not GDScript: " + (run.plan.own() ? "kept, no draft" : "no draft"));
				if (n.res.containsKey("script")) keptOn(run, cd, n, n.res.get("script"));
				continue;
			}
			keptOn(run, cd, n, s);
			if (!run.plan.own() || run.logic != null) continue; // (made into the stack's script: §9.6)
			String gd;
			try { gd = Files.readString(new File(run.plan.folder, s).toPath(), StandardCharsets.UTF_8); }
			catch (IOException e) { run.rep.notes.add(s + ": cannot be read: " + e.getMessage()); continue; }
			GodotDraft.Draft d = GodotDraft.make(gd, n.path, names, signals);
			drafts.put(n.path, d);
			all.addAll(d.connects);
			run.drafts++; run.lines += d.lines; run.done += d.done;
		}
		// the signals: a line at the top of the script of the object that sends it
		for (GodotDraft.Signal sg : all) {
			N from = find(byPath, sg.from());
			String target = from == null || from.ref == null ? "card " + cd.id : from.ref;
			String to = scriptOf.get(GodotDraft.same(sg.to(), ".") ? "." : sg.to());
			if (to == null) { N tn = find(byPath, sg.to()); to = tn == null ? null : scriptOf.get(tn.path); }
			heads.computeIfAbsent(target, k -> new ArrayList<>()).add("Godot: " + sg.signal() + " → " + sg.method() + (to == null ? "" : " (res://" + to + ")")
				+ (from == null || from.ref == null ? " of " + sg.from() : ""));
		}
		for (Map.Entry<String, GodotDraft.Draft> e : drafts.entrySet()) {
			N self = byPath.get(e.getKey());
			String file = scriptOf.get(e.getKey());
			for (Map.Entry<String, List<String>> h : e.getValue().handlers.entrySet()) {
				N at = h.getKey().isEmpty() ? self : find(byPath, h.getKey());
				String target = at == null || at.ref == null ? "card " + cd.id : at.ref;
				List<String> body = bodies.computeIfAbsent(target, k -> new ArrayList<>());
				if (!body.isEmpty()) body.add("");
				body.add(International.t("A draft made from {0} in Godot: check it, then take the comment marks off", "res://" + file));
				if (h.getKey().isEmpty()) for (String top : e.getValue().top) body.add("[Godot] " + top);
				body.addAll(h.getValue());
			}
		}
		Map<String, String> code = run.logic == null ? Map.of() : started(run, cd, root, byPath, signals, scriptOf);
		Set<String> targets = new java.util.LinkedHashSet<>(heads.keySet());
		targets.addAll(bodies.keySet());
		targets.addAll(code.keySet());
		for (String target : targets) {
			List<String> lines = new ArrayList<>(heads.getOrDefault(target, List.of()));
			List<String> body = bodies.getOrDefault(target, List.of());
			if (!lines.isEmpty() && !body.isEmpty()) lines.add("");
			lines.addAll(body);
			OObject o = object(cd, target);
			if (o == null) continue;
			String c = code.getOrDefault(target, "");
			o.setScript((GodotDraft.commented(lines) + (lines.isEmpty() || c.isEmpty() ? "" : "\n") + c).stripTrailing());
		}
	}

	/**
	 * What starts the game's scripts made into HyperZebraTalk (§9.6) on a card: its openCard (gdEnter, the nodes the
	 * scripts name bound to the parts made of them, gdShown), its stepFrame (gdFrame) and its clicks; a button whose
	 * pressed (toggled, button_up) the scene connects calls the function. The object's reference → its handlers.
	 */
	private static Map<String, String> started(Run run, OCard cd, N root, Map<String, N> byPath, List<GodotDraft.Signal> signals, Map<String, String> scriptOf) {
		GodotLogic.Result lg = run.logic;
		Map<String, String> out = new LinkedHashMap<>();
		// the nodes the scripts know (their paths, unique names, the members that hold them) bound to their parts
		String top = "/root/" + root.name;
		List<String> binds = new ArrayList<>(), hide = new ArrayList<>();
		String maker = lg.cardMakers.get(run.scene);
		for (N n : byPath.values()) {
			if (n.type.equals("NavigationRegion2D")) continue; // (its walkable shape: never shown, the agents go by it)
			String[] w = n.ref == null ? new String[0] : n.ref.split(" ");
			// (a tile layer the game's while it plays: the import's layers of it hidden, they have its name)
			if (n.type.equals("TileMapLayer") && lg.live.contains(GodotLogic.nodeKey(top, n.path)))
				for (OTileLayer l : cd.tileLayers) if (l.name.equals(n.name) || l.name.startsWith(n.name + " ")) hide.add("\"tileLayer2D " + l.id + "\"");
			// (a node the card makes the game's as it opens: the part made of it hidden then, §9.6)
			if (w.length == 4 && lg.live.contains(GodotLogic.nodeKey(top, n.path))) {
				if (Set.of("button", "field", "shape", "sprite", "emitter2D").contains(w[2])) hide.add("\"" + w[2] + " " + w[3] + "\"");
				continue;
			}
			if (w.length != 4 || !(w[2].equals("button") || w[2].equals("field") || w[2].equals("shape"))) continue;
			List<String> keys = new ArrayList<>(List.of(GodotLogic.nodeKey(top, n.path)));
			if (Boolean.TRUE.equals(n.get("unique_name_in_owner"))) keys.add("unique:" + n.name);
			for (Map.Entry<String, String> m : lg.memberNodes.entrySet()) if (keys.contains(m.getValue())) keys.add(m.getKey());
			for (String k : keys) if (lg.keys.contains(k)) binds.add("gdBind " + GodotDraft.quote(k) + ", \"" + w[2] + " " + w[3] + "\"");
		}
		// (the import's 3D objects of the nodes the game's while it plays: hidden then; the card's camera kept and given back, §9.6.1)
		boolean three = false;
		for (Map.Entry<String, Integer> e : run.ids3D.entrySet()) {
			if (!lg.live.contains(GodotLogic.nodeKey(top, e.getKey()))) continue;
			hide.add("\"node3D " + e.getValue() + "\"");
			three = true;
		}
		// (a camera of the import that follows a node the game's while it plays: the 3D object made of that; the SpringArm3D it is
		// on, when the scripts know the arm or what it is on: its turn and length its follow… properties, FOLLOW-CAMERA-3D-SPEC-ja.md §8)
		List<String> follows = new ArrayList<>();
		for (String[] f : run.follows3D) {
			String tk = f[1] == null ? null : GodotLogic.nodeKey(top, f[1]);
			if (tk != null && lg.live.contains(tk)) follows.add("gd3FollowOn " + GodotDraft.quote(tk) + ", " + f[0]);
			if (f[2] == null || f[3] == null) continue;
			String ak = GodotLogic.nodeKey(top, f[2]), pk = GodotLogic.nodeKey(top, f[3]);
			if (!lg.keys.contains(ak) && !lg.live.contains(pk)) continue;
			List<String> also = new ArrayList<>();
			for (Map.Entry<String, String> m : lg.memberNodes.entrySet()) if (m.getValue().equals(ak)) also.add(m.getKey());
			follows.add("gd3Arm " + GodotDraft.quote(ak) + ", " + f[0] + ", " + GodotDraft.quote(pk) + ", \"" + f[4] + "\", " + f[5] + ", " + f[6]
				+ ", " + GodotDraft.quote(String.join(",", also)));
		}
		if (!follows.isEmpty()) three = true;
		// (a key on several parts is a script on several nodes: its one set of members cannot say which is meant, so none is bound)
		Map<String, Integer> many = new HashMap<>();
		for (String l : binds) many.merge(l.substring(0, l.lastIndexOf(", \"")), 1, Integer::sum);
		binds.removeIf(l -> many.get(l.substring(0, l.lastIndexOf(", \""))) > 1);
		run.bound += binds.size();
		StringBuilder card = new StringBuilder("on openCard\n");
		if (lg.frame) card.append("  set the stepRate of this card to 60\n");
		card.append("  gdEnter\n");
		for (String l : binds) card.append("  ").append(l).append('\n');
		for (String l : hide) card.append("  gdPartShow ").append(l).append(", false\n");
		if (three) card.append("  gd3CamKeep\n");
		if (maker != null) card.append("  ").append(maker).append('\n');
		// (after the card's nodes are made: the maker starts the nodes afresh)
		for (String l : follows) card.append("  ").append(l).append('\n');
		card.append("  gdShown\n");
		// (the nodes the scripts made: their parts made again on the card, GODOT-NODES-SPEC-ja.md §7)
		// (particles of the scene: the look the import worked out for them, their sheet's frame, size curve and blend)
		for (N n : byPath.values()) {
			String[] w = n.ref == null ? new String[0] : n.ref.split(" ");
			if (n.type.equals("CPUParticles2D") && w.length == 4 && w[2].equals("emitter2D") && lg.live.contains(GodotLogic.nodeKey(top, n.path)))
				card.append("  gdPartLook ").append(GodotDraft.quote(GodotLogic.nodeKey(top, n.path))).append(", ").append(w[3]).append('\n');
		}
		if (lg.ui) card.append("  gdUiShown\n");
		card.append("end openCard\n");
		// (the scene's nodes freed as the card closes, as Godot frees a scene it changes; the parts shown again: the stack keeps them
		// as the import made them)
		if (!hide.isEmpty() || maker != null) {
			card.append("\non closeCard\n");
			if (maker != null) card.append("  gdCardClear \"").append(GodotLogic.nodeKey(top, ".")).append("\"\n");
			for (String l : hide) card.append("  gdPartShow ").append(l).append(", true\n");
			if (three) card.append("  gd3CamBack\n");
			card.append("  pass closeCard\nend closeCard\n");
		}
		if (lg.frame) card.append("\non stepFrame dt\n  gdFrame dt\nend stepFrame\n");
		boolean mouse = lg.mouse && lg.frame && lg.script.contains("on gdMouse down"); // (none without an _input function)
		if (mouse || lg.ui) {
			card.append("\non mouseDown\n");
			if (lg.ui) card.append("  gdUiMouse true\n");
			if (mouse) card.append("  gdMouse true\n");
			card.append("end mouseDown\n\non mouseUp\n");
			if (lg.ui) card.append("  gdUiMouse false\n");
			if (mouse) card.append("  gdMouse false\n");
			card.append("end mouseUp\n");
		}
		out.put("card " + cd.id, card.toString());
		// the buttons' signals the scene connects: the functions they call
		Map<String, List<String>> calls = new LinkedHashMap<>();
		for (GodotDraft.Signal sg : signals) {
			if (!sg.signal().equals("pressed") && !sg.signal().equals("toggled") && !sg.signal().equals("button_up")) continue;
			N from = find(byPath, sg.from());
			if (from == null || from.ref == null || !from.ref.contains(" button ")) continue;
			// (a button the card makes the game's: its scene connection is the game's node's, §9.6)
			if (lg.live.contains(GodotLogic.nodeKey(top, from.path))) continue;
			N to = find(byPath, sg.to());
			String file = to == null ? null : scriptOf.get(to.path);
			if (file == null) continue;
			String key = "res://" + file + ":" + sg.method();
			String h = lg.handlers.get(key);
			if (h == null) continue;
			List<String> as = new ArrayList<>();
			if (sg.signal().equals("toggled")) as.add("the hilite of me");
			Integer np = lg.params.get(key);
			while (np != null && as.size() > np) as.remove(as.size() - 1);
			String line = lg.functions.contains(h) ? "get " + h + "(" + String.join(", ", as) + ")" : h + (as.isEmpty() ? "" : " " + String.join(", ", as));
			List<String> l = calls.computeIfAbsent(from.ref, k -> new ArrayList<>());
			if (!l.contains(line)) l.add(line);
		}
		for (Map.Entry<String, List<String>> e : calls.entrySet()) {
			StringBuilder b = new StringBuilder("on mouseUp\n");
			for (String c : e.getValue()) {
				String h = c.replaceFirst("^get ", "").replaceFirst("[ (].*", "");
				b.append("  try\n    ").append(c).append("\n  catch gdErr\n    gdFailed ").append(GodotDraft.quote(h)).append(", gdErr\n  end try\n");
			}
			out.put(e.getKey(), b.append("end mouseUp\n").toString());
			run.called++;
		}
		return out;
	}

	private static N find(Map<String, N> byPath, String p) {
		if (p == null) return null;
		if (p.startsWith("%")) {
			for (N n : byPath.values()) if (n.name.equals(p.substring(1)) && Boolean.TRUE.equals(n.get("unique_name_in_owner"))) return n;
			return null;
		}
		return byPath.get(p.isEmpty() || p.equals("./") ? "." : p);
	}

	private static OObject object(OCard cd, String ref) {
		if (ref.equals("card " + cd.id)) return cd;
		for (OObject o : cd.partsList) if (ref.equals("card " + cd.id + " " + (o instanceof OButton ? "button" : "field") + " " + o.id)) return o;
		for (OShape o : cd.shapeList) if (ref.equals("card " + cd.id + " shape " + o.id)) return o;
		for (OSprite o : cd.sprites) if (ref.equals("card " + cd.id + " sprite " + o.id)) return o;
		return null;
	}

	/** A script on a node: kept with the object it is on (the nearest one made above it, else the card) */
	private static void keptOn(Run run, OCard cd, N n, String script) {
		N at = n;
		while (at != null && at.ref == null) at = at.parent;
		String ref = at == null ? "card " + cd.id : at.ref;
		GodotKept.Entry e = new GodotKept.Entry(script, ref, n.path, run.plan.own());
		for (GodotKept.Entry k : run.kept) if (k.key().equals(e.key())) return;
		run.kept.add(e);
	}

	/** The autoloads: kept by their names; a GDScript one's draft in the stack's script */
	private static void autoloads(Run run) throws IOException {
		List<String> lines = new ArrayList<>();
		GodotDraft.Names none = new GodotDraft.Names() {
			@Override public String part(String p) { return null; }
			@Override public String kind(String p) { return ""; }
			@Override public String card(String scene) { for (Scene s : run.plan.scenes) if (s.chosen && s.path.equals(scene)) return s.name; return null; }
			@Override public GodotDraft.Autoload autoload(String name) { return run.autoloadScripts.get(name); }
		};
		for (Map.Entry<String, String> a : run.plan.autoloads.entrySet()) {
			GodotKept.Entry e = new GodotKept.Entry(a.getValue(), "", "", run.plan.own());
			e.autoload = a.getKey();
			run.kept.add(e);
			if (!run.plan.own() || !a.getValue().endsWith(".gd") || run.logic != null) continue; // (made into the stack's script: §9.6)
			String gd;
			try { gd = Files.readString(new File(run.plan.folder, a.getValue()).toPath(), StandardCharsets.UTF_8); }
			catch (IOException x) { continue; }
			GodotDraft.Draft d = GodotDraft.make(gd, ".", none, List.of(), "openStack");
			run.drafts++; run.lines += d.lines; run.done += d.done;
			if (!lines.isEmpty()) lines.add("");
			lines.add(International.t("A draft made from {0} in Godot: check it, then take the comment marks off", "res://" + a.getValue()) + " (autoload " + a.getKey() + ")");
			for (String top : d.top) lines.add("[Godot] " + top);
			for (List<String> h : d.handlers.values()) lines.addAll(h);
		}
		if (!lines.isEmpty()) run.st.setScript(GodotDraft.commented(lines).stripTrailing());
	}

	/** The author's files the stack keeps (§9.3): code, shaders, add-ons, the scenes and resources that are not cards */
	private static void keep(Run run) throws IOException {
		Set<String> named = new HashSet<>();
		for (GodotKept.Entry e : run.kept) named.add(e.path);
		int keptFiles = 0, other = 0;
		for (String f : files(run.plan.folder)) {
			if (GodotKept.never(f) || !StackFiles.safe(f)) continue;
			String low = f.toLowerCase(Locale.ROOT);
			if (low.endsWith(".import") || low.endsWith(".uid")) continue;
			boolean code = low.endsWith(".gd") || low.endsWith(".cs") || low.endsWith(".gdshader") || low.endsWith(".gdshaderinc") || low.endsWith(".csproj") || low.endsWith(".sln");
			boolean resource = (low.endsWith(".tscn") || low.endsWith(".tres") || low.endsWith(".scn") || low.endsWith(".res")) && !run.used.contains(f);
			boolean addon = low.startsWith("addons/");
			if (!(code || resource || addon || named.contains(f))) {
				if (!run.used.contains(f) && !low.endsWith(".tscn") && !low.endsWith(".tres")) other++;
				continue;
			}
			if (!run.plan.own()) continue;
			File to = new File(run.stackFolder, GodotKept.FOLDER + f);
			to.getParentFile().mkdirs();
			Files.copy(new File(run.plan.folder, f).toPath(), to.toPath());
			File uid = new File(run.plan.folder, f + ".uid");
			if (uid.isFile()) Files.copy(uid.toPath(), new File(run.stackFolder, GodotKept.FOLDER + f + ".uid").toPath());
			keptFiles++;
		}
		if (run.plan.own()) run.rep.taken.add("the author's Godot files kept in the stack (godot/): " + keptFiles);
		else if (!named.isEmpty()) run.rep.notes.add("only the names of the project's scripts are kept (" + named.size() + "): not the author's own (" + run.plan.license + ")");
		if (other > 0) run.rep.left.add(other + " other files the scenes do not use (pictures, sounds, models…): take them in as assets if they are wanted");
	}

	/** The godotKept element of the entries */
	private static XmlKeep.Node keptElement(List<GodotKept.Entry> entries) {
		List<Object> kids = new ArrayList<>();
		for (GodotKept.Entry e : entries) {
			List<String[]> attrs = new ArrayList<>();
			attrs.add(new String[] {"path", e.path});
			if (!e.node.isEmpty()) attrs.add(new String[] {"node", e.node});
			if (!e.nodePath.isEmpty()) attrs.add(new String[] {"nodePath", e.nodePath});
			if (!e.own) attrs.add(new String[] {"own", "false"});
			if (!e.autoload.isEmpty()) attrs.add(new String[] {"autoload", e.autoload});
			kids.add("\n\t\t\t");
			kids.add(new XmlKeep.Node("file", attrs, List.of()));
		}
		kids.add("\n\t\t");
		return new XmlKeep.Node(GodotKept.ELEMENT, List.of(), kids);
	}

	// ------------------------------------------------------------------------------------------------ files

	/** The project's files (paths from its folder), not .godot/ and not hidden ones */
	static List<String> files(File folder) throws IOException {
		List<String> out = new ArrayList<>();
		Path base = folder.toPath();
		try (java.util.stream.Stream<Path> w = Files.walk(base)) {
			w.filter(Files::isRegularFile).forEach(p -> {
				String r = base.relativize(p).toString().replace(File.separatorChar, '/');
				if (!r.startsWith(".") && !r.contains("/.")) out.add(r);
			});
		}
		java.util.Collections.sort(out);
		return out;
	}

	private static String firstLine(File f) throws IOException {
		try (java.io.BufferedReader r = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) { String l = r.readLine(); return l == null ? "" : l; }
	}

	static String unquote(String v) {
		v = v.strip();
		if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) return v.substring(1, v.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
		return v;
	}

	private static double number(String v, double def) {
		if (v == null) return def;
		try { return Double.parseDouble(v.strip()); } catch (NumberFormatException e) { return def; }
	}

	static String stem(String path) {
		if (path == null) return "";
		String n = path.substring(path.lastIndexOf('/') + 1);
		int d = n.lastIndexOf('.');
		return d > 0 ? n.substring(0, d) : n;
	}
}
