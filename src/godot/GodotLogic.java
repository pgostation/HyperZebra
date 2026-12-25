import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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
 * The GDScript of a game played and captured in Godot (§9.5) made into HyperZebraTalk that runs on the captured cards
 * (GODOT-INTEROP-SPEC-ja.md §9.6): the members of the autoloads and the scenes' scripts are globals, their functions
 * handlers of the stack's script, Godot's values HyperZebraTalk's (arrays, "x,y" vectors, objects of the game's own classes
 * in gdObjects), a label's text set through the key of the member that holds it ({@code gdSetText}), which the cards bind to
 * their fields. What draws, makes nodes, moves or saves is not made: its lines stay as "-- [Godot] …" comments and the lines
 * around them run. {@link #convert} gives the stack's script and what the import needs to call it.
 */
final class GodotLogic {
	private GodotLogic() {}

	/** What the conversion gives */
	static final class Result {
		/** The stack's script: gdStart, gdFrame and the input, the game's handlers, the helpers they use */
		String script = "";
		/** Whether the game's scripts make 3D nodes (a class extends one): shown in the card's 3D space (GODOT-NODES-SPEC-ja.md §13) */
		boolean three;
		/** "res://…gd:method" (a lambda: "res://…gd:__hz_lambda_3") → the handler, and its number of parameters */
		final Map<String, String> handlers = new HashMap<>();
		final Map<String, Integer> params = new HashMap<>();
		/** The node keys the handlers use ("main_clock_label", "main_tool_buttons[" for an array's, "node:/root/Main/Score") */
		final Set<String> keys = new TreeSet<>();
		/** Scripts made, their statements and those made into HyperZebraTalk */
		int scripts, statements, made;
		/** Whether the input handlers look at mouse buttons (the cards send them their clicks) */
		boolean mouse;
		/** Whether there is a gdFrame worth calling (a _process, input handlers) */
		boolean frame;
		final List<String> notes = new ArrayList<>();
		/** "res://…gd:member" → the key of the node the member holds */
		final Map<String, String> memberKeys = new HashMap<>();
		/** A member's key → the key of the node its first value names ($UI/Score: "node:/root/Main/UI/Score", %Score: "unique:Score") */
		final Map<String, String> memberNodes = new HashMap<>();
		/** The handlers that give a value (called with get) */
		final Set<String> functions = new HashSet<>();
		/** Why statements were not made: the reason → how many */
		final Map<String, Integer> why = new java.util.TreeMap<>();
		/** The pictures the scripts load (preload("res://…png|svg…")) → the stack's property that holds the picture as Base64 PNG
		 *  (and, with "Size" after it, its "width,height"): the import puts them there (GODOT-NODES-SPEC-ja.md §6) */
		final Map<String, String> pictures = new LinkedHashMap<>();
		/** The sound files the scripts load (load("res://…wav|ogg|mp3")): the import makes each a stack sound named as its
		 *  file without the extension, which play takes (GODOT-NODES-SPEC-ja.md §2.3) */
		final Set<String> sounds = new LinkedHashSet<>();
		/** The folders the scripts load sounds from by a path they make ("res://assets/audio/" + name + ".wav"): every sound
		 *  file in them becomes a stack sound */
		final Set<String> soundFolders = new LinkedHashSet<>();
		/** Whether the scripts draw (_draw: spawned shapes and fields, GODOT-NODES-SPEC-ja.md §2.2) */
		boolean draws;
		/** The sizes ("16x16") of the parts of pictures draw_texture_rect_region draws (Rect2(x, y, 16, 16)): the import cuts each
		 *  picture into such cells, the stack's property "<name>Cells16x16" (GODOT-NODES-SPEC-ja.md §12) */
		final Set<String> cells = new TreeSet<>();
		/** The scripts connect nodes' draw signals: gdDrawAll sends them (each node drawing into its own pool) */
		boolean drawSigs;
		/** Whether the scripts make nodes drawn as spawned parts (Label.new(), GODOT-NODES-SPEC-ja.md §7): the card's clicks go to gdUiMouse */
		boolean ui;
		/** Whether the scripts make Sprite2D or AnimatedSprite2D nodes: the pictures they load are stack icons too (spawned sprites, §9.2) */
		boolean sprites;
		/** The scripts make TileMapLayer nodes (their textures stack icons at their own size too), move bodies (§9.5) */
		boolean tiles, bodies;
		/** The scripts turn on a shader parameter named …key… of a ShaderMaterial (a shader that takes a sprite sheet's
		 *  background out): the import finds each picture's background colours, the sprites' keyColor (§11) */
		boolean keyed;
		/** The scripts make a Camera2D: the view moved each frame (gdCamStep) */
		boolean camera;
		/** The scripts make tweens: gdTweenStep runs them each frame */
		boolean tweens;
		/** The scripts make timers or wait: gdTimerStep runs them each frame */
		boolean timers;
		/** The scripts make AnimationPlayers: gdAnimStep plays them each frame (§12) */
		boolean anims;
		/** The scripts make CPUParticles2D: gdPartStep ends their one-shot emissions and tells finished */
		boolean particles;
		/** The project's data files the scripts read (res://data/songs.json, "…/%s.json" % id): path → the stack's property that holds
		 *  the text (the import puts it there; gdFileText reads it, gdJsonParse makes JSON Godot's values) */
		final Map<String, String> dataFiles = new LinkedHashMap<>();
		/** The nodes of the cards' scenes made the game's nodes as the card opens (§9.6: the parts made of them hidden then), by key */
		final Set<String> live = new LinkedHashSet<>();
		/** The model files (res://…glb) the scenes' nodes are, made as the game plays: the import keeps each as a model of the stack
		 *  and fills in gd3Asset (§9.6.1) */
		final Set<String> models = new LinkedHashSet<>();
		/** A card's scene (res://…tscn) → the handler that makes its nodes the game's as the card opens, connects their signals, calls _ready */
		final Map<String, String> cardMakers = new LinkedHashMap<>();
		/** The scripts move rigid bodies, tell areas' entered and exited, notifiers' screen_entered and exited: gdPhys2DStep each frame */
		boolean phys;
		/** 3D areas: what enters and leaves them told (gd3AreaStep each frame, §9.6.1) */
		boolean areas3D;
		/** The fonts the themes the scripts load name: their res:// path → the family the stack's font has (the import puts them in) */
		final Map<String, String> fonts = new LinkedHashMap<>();
	}

	/** The key a member's node has ("main_clock_label"), or null when the member is not one the conversion knows */
	static String memberKey(Result r, String script, String member) {
		return r.memberKeys.get(script + ":" + member);
	}

	/** The key of a node by its path from the node at base (/root/Main): "node:/root/Main/UI/Score" */
	static String nodeKey(String base, String p) {
		String full = p.startsWith("/") ? p : base + "/" + p;
		List<String> parts = new ArrayList<>();
		for (String s : full.split("/")) {
			if (s.isEmpty() || s.equals(".")) continue;
			if (s.equals("..")) { if (!parts.isEmpty()) parts.remove(parts.size() - 1); continue; }
			parts.add(s);
		}
		return "node:/" + String.join("/", parts);
	}

	/** The key of the node a member's first value names ($UI/Score, get_node("UI/Score"), %Score), or null */
	private String memberNode(Ci ci, GdParse.E init) {
		if (init == null) return null;
		if (init.k.equals("unique")) return "unique:" + init.s;
		String p = init.k.equals("node") ? init.s
			: init.k.equals("call") && init.a.is("name", "get_node") && init.l.size() == 1 && init.l.get(0).k.equals("str") ? init.l.get(0).s : null;
		String base = ci.nodePath != null ? ci.nodePath : top(ci).nodePath;
		return p == null || base == null ? null : nodeKey(base, p);
	}

	// ================================================================================================ the program

	static final class No extends RuntimeException {
		No(String m) { super(m, null, false, false); }
	}

	/** A class of the game (a script, or a class inside one) */
	private static final class Ci {
		GdParse.Cls c; String key, prefix, autoload, newHandler; boolean data; Ci parent; String nodePath;
		/** A node class made with new() (not a scene's script, not an autoload): each node made has its own members (§9.1) */
		boolean inst;
		final Map<String, Mi> members = new LinkedHashMap<>();
		final Map<String, Fi> fns = new LinkedHashMap<>();
		final Map<String, Ci> inner = new LinkedHashMap<>();
		List<String> src;
	}

	private static final class Mi {
		String name, global, ty, inline; boolean isConst, isStatic, node; GdParse.Member m; Ci owner;
		/** The script of one of its kind whose node the member is given (hud = HudView.new()): its globals and functions */
		Ci made;
		/** The game's script the member holds (actor_script = load("res://unit_actor.gd")): its new() makes that class */
		Ci script;
	}

	private static final class Fi {
		GdParse.Fn f; String handler; boolean returns, method; Ci owner;
		/** The parameters (0, 1, …) holding arrays or dictionaries the function changes: Godot's caller sees the change */
		final List<Integer> refs = new ArrayList<>();
		/** Of refs, those the function only appends to (x.append(…), x.push_back(…), nothing else): a caller's variable is not
		 *  given to it, what it appended is appended to the variable after the call (appendOnly) */
		final Set<Integer> appendOnly = new HashSet<>();
	}

	/** Locals of a function: name → how the code names it and its type */
	private static final class Local {
		final String hz, ty; final boolean alias;
		Local(String hz, String ty, boolean alias) { this.hz = hz; this.ty = ty; this.alias = alias; }
	}

	/** An expression made: its code, its type, how tightly it binds (9 a word or call … 1 or), whether it calls the game's handlers */
	private record X(String c, String ty, int p, boolean calls) {
		X(String c, String ty, int p) { this(c, ty, p, false); }
	}

	private final Map<String, Ci> classes = new LinkedHashMap<>();
	/** class_name, autoload names → class */
	private final Map<String, Ci> named = new HashMap<>();
	private final Set<String> usedNames = new HashSet<>();
	private final Result r = new Result();
	private File folder;
	/** The game's stack actions (name → keys) and the actions Godot has of itself */
	private final Map<String, List<String>> actionKeys = new LinkedHashMap<>();
	private final Set<String> stackActions = new HashSet<>();
	/** An action of the game is on the right mouse button: a click with the Control key down (a stack has one button) */
	private boolean mouse2;
	/** Signals: "prefix|signal" → handlers connected to it (their parameter counts) */
	private final Map<String, List<String[]>> connections = new LinkedHashMap<>();
	/** The signals of an autoload's (or a scene node's) script connected to what is known only when it runs (a method of a
	 *  node made here, a lambda): those connections are kept on its node (gdNConnect), and its emit calls them too */
	private final Set<String> liveSigs = new HashSet<>();
	/** sig|handler: the connections made on the signal's node (with flags) rather than at the import */
	private final Set<String> liveTargets = new HashSet<>();
	/** The functions an await f() waits for (by name), the handlers of the functions' rests after an await (gdResume calls them) */
	private final Set<String> waited = new HashSet<>();
	private final List<String> resumes = new ArrayList<>();
	/** Handlers of the game called as values (callables): for gdCall */
	private final Set<String> callables = new TreeSet<>();
	/** The callables that are methods (an instance's: gdBindSelf gives the object as their first value) */
	private final Set<String> methodCallables = new HashSet<>();
	/** The card each scene became (res://…tscn → its name): change_scene_to_file goes there */
	private final Map<String, String> cardNames = new LinkedHashMap<>();
	/** Methods called on objects whose class is not known: name → the handlers of the classes that have one */
	private final Map<String, Set<String>> dispatch = new TreeMap2();
	/** Keys the input handlers look at: keyPressed's name → Godot's code */
	private final Map<String, Long> inputKeys = new LinkedHashMap<>();

	private static final Set<String> KEY_NAMES = Set.of("left", "up", "right", "down", "return", "escape", "backspace", "delete", "shift",
		"control", "option", "command", "space");

	/** Whether keyHeld and keyPressed know a key's name */
	static boolean keyKnown(String k) { return k != null && (KEY_NAMES.contains(k) || k.matches("[a-z0-9]")); }

	/** Whether the scripts make actions as they run (InputMap.add_action, action_add_event): their keys are all the KEY_ ones named */
	private Boolean inputMap;
	private boolean usesInputMap() {
		if (inputMap != null) return inputMap;
		boolean[] u = {false};
		for (Ci k : classes.values()) for (GdParse.Fn f : k.c.fns.values()) walk(f.body, e -> { if (e.k.equals("name") && e.s.equals("InputMap")) u[0] = true; });
		return inputMap = u[0];
	}

	/** The KEY_ constants the scripts name: their Godot codes and the card's key names */
	private Map<Long, String> keysNamed() {
		Map<Long, String> m = new TreeMap<>();
		for (Ci k : classes.values()) for (GdParse.Fn f : k.c.fns.values()) walk(f.body, e -> {
			if (!e.k.equals("name") || !e.s.startsWith("KEY_") || GodotLogicHelpers.constant(e.s) == null) return;
			long code = Long.parseLong(GodotLogicHelpers.constant(e.s));
			String n = GodotProjectImport.keyName(code);
			if (n != null && keyKnown(n)) m.put(code, n);
		});
		return m;
	}

	private void inputKey(String k) {
		if (!keyKnown(k) || inputKeys.containsKey(k)) return;
		long code = switch (k) { case "left" -> 4194319; case "up" -> 4194320; case "right" -> 4194321; case "down" -> 4194322; case "return" -> 4194309;
			case "escape" -> 4194305; case "backspace" -> 4194308; case "delete" -> 4194312; case "shift" -> 4194325; case "control" -> 4194326;
			case "option" -> 4194328; case "command" -> 4194327; case "space" -> 32; default -> Character.toUpperCase(k.charAt(0)); };
		inputKeys.put(k, code);
	}
	private final List<String> out = new ArrayList<>();

	/** -Dhz.godot.why: the reason after each line that could not be made (to see what the conversion lacks) */
	private static final boolean WHY = Boolean.getBoolean("hz.godot.why");

	private static final class TreeMap2 extends java.util.TreeMap<String, Set<String>> {}

	/**
	 * Makes the scripts of a game into HyperZebraTalk. folder: the project; autoloads: name → res:// path of its script, in the
	 * project's order; seen: the scripts on the cards' scenes' nodes (res://…), the main scene's first; nodePaths: a seen
	 * script → the path of its node; actions: the stack's actions ("name: key, key" lines).
	 */
	static Result convert(File folder, Map<String, String> autoloads, List<String> seen, Map<String, String> nodePaths, String actions) {
		return convert(folder, autoloads, seen, nodePaths, actions, List.of());
	}

	/** cardScenes: the scenes (res://…tscn) the import makes cards, whose nodes the scripts know as the cards open (§9.6) */
	static Result convert(File folder, Map<String, String> autoloads, List<String> seen, Map<String, String> nodePaths, String actions, List<String> cardScenes) {
		return convert(folder, autoloads, seen, nodePaths, actions, cardScenes, Map.of());
	}

	/** cardNames: the card each scene (res://…tscn) became, for change_scene_to_file (§9.6.1) */
	static Result convert(File folder, Map<String, String> autoloads, List<String> seen, Map<String, String> nodePaths, String actions, List<String> cardScenes,
			Map<String, String> cardNames) {
		GodotLogic g = new GodotLogic();
		g.folder = folder;
		g.cardScenes.addAll(cardScenes);
		g.cardNames.putAll(cardNames);
		g.actions(actions);
		try {
			g.load(autoloads, seen, nodePaths);
			g.make(autoloads, seen);
		} catch (RuntimeException x) {
			if (Boolean.getBoolean("hz.godot.trace")) x.printStackTrace();
			g.r.notes.add("the game's scripts could not be made: " + x);
			g.r.script = "";
		}
		return g.r;
	}

	private void actions(String text) {
		for (String l : (text == null ? "" : text).split("\n")) {
			int k = l.indexOf(':');
			if (k <= 0) continue;
			List<String> keys = new ArrayList<>();
			for (String s : l.substring(k + 1).split(",")) if (!s.isBlank()) keys.add(s.strip());
			actionKeys.put(l.substring(0, k).strip(), keys);
			// (one with a mouse button: asked for by its keys, a stack's actions have no mouse)
			if (keys.contains("mouse") || keys.contains("mouse2")) mouse2 |= keys.contains("mouse2");
			else stackActions.add(l.substring(0, k).strip());
		}
		actionKeys.putIfAbsent("ui_accept", List.of("return", "space"));
		actionKeys.putIfAbsent("ui_select", List.of("space"));
		actionKeys.putIfAbsent("ui_cancel", List.of("escape"));
		for (String d : new String[] {"left", "right", "up", "down"}) actionKeys.putIfAbsent("ui_" + d, List.of(d));
	}

	// ------------------------------------------------------------------------------------------------ reading the scripts

	private void load(Map<String, String> autoloads, List<String> seen, Map<String, String> nodePaths) {
		// the class_names of the project's scripts (a script names another by its class_name)
		Map<String, String> classNames = new HashMap<>();
		try (java.util.stream.Stream<java.nio.file.Path> w = Files.walk(folder.toPath())) {
			for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) w::iterator) {
				String rel = folder.toPath().relativize(p).toString().replace(File.separatorChar, '/');
				if (!rel.endsWith(".gd") || skipped(rel)) continue;
				Matcher m = Pattern.compile("(?m)^class_name\\s+(\\w+)").matcher(read(p.toFile()));
				if (m.find()) classNames.put(m.group(1), "res://" + rel);
			}
		} catch (IOException x) { /* (no class names) */ }
		List<String> queue = new ArrayList<>();
		for (String p : autoloads.values()) if (p.endsWith(".gd")) queue.add(p);
		queue.addAll(seen);
		// (the cards' scenes: their nodes, what instances they are, the scenes their properties name, §9.6)
		for (String cs : cardScenes) readCard(cs, queue, nodePaths);
		Set<String> done = new HashSet<>();
		for (int i = 0; i < queue.size(); i++) {
			String path = queue.get(i);
			if (!done.add(path) || !path.startsWith("res://") || skipped(path.substring(6))) continue;
			File f = new File(folder, path.substring(6));
			if (!f.isFile()) continue;
			String src = read(f);
			GdParse.Cls c = GdParse.read(src, path);
			Ci ci = register(c, path, null);
			ci.src = List.of(src.split("\n", -1));
			ci.nodePath = nodePaths.get(path);
			r.scripts++;
			// the scripts it names
			Matcher m = Pattern.compile("(?:pre)?load\\(\\s*\"(res://[^\"]+\\.gd)\"\\s*\\)|extends\\s+\"(res://[^\"]+\\.gd)\"").matcher(src);
			while (m.find()) queue.add(m.group(1) != null ? m.group(1) : m.group(2));
			// (the scenes it names: read now, their nodes' scripts too, §13.2)
			Matcher ms = Pattern.compile("\"(res://[^\"]+\\.tscn)\"").matcher(src);
			while (ms.find()) sceneRef(ms.group(1), queue, nodePaths, 0);
			for (Map.Entry<String, String> e : classNames.entrySet()) if (Pattern.compile("\\b" + e.getKey() + "\\b").matcher(src).find()) queue.add(e.getValue());
		}
		for (Map.Entry<String, String> a : autoloads.entrySet()) {
			Ci ci = classes.get(a.getValue());
			if (ci == null) continue;
			ci.autoload = a.getKey();
			named.put(a.getKey(), ci);
		}
		for (Ci ci : new ArrayList<>(classes.values())) if (ci.c.name != null && ci.c.outer == null) named.putIfAbsent(ci.c.name, ci);
		// what each class is: its parent, data (objects) or one of its kind (globals), its names
		for (Ci ci : classes.values()) ci.parent = parentOf(ci);
		for (Ci ci : classes.values()) ci.data = ci.autoload == null && (ci.c.outer != null || dataBase(ci));
		// (the node classes made with new(): each node made has its own members, GODOT-NODES-SPEC-ja.md §9.1)
		for (Ci ci : classes.values()) {
			Visit v = e -> { Ci k = newOfRaw(e, ci); if (k != null && nodeBase(k) != null && attachedPath(k) == null && k.autoload == null) k.inst = true; };
			for (GdParse.Fn f : ci.c.fns.values()) walk(f.body, v);
			for (GdParse.Fn f : ci.c.lambdas.values()) walk(f.body, v);
			for (GdParse.Member m : ci.c.members.values()) walkE(m.init, v);
		}
		// (the scripts of the scenes the scripts instance: each node made has its own members, §13.2)
		for (String sp : sceneScripts) {
			Ci k = classes.get(sp);
			if (k != null && nodeBase(k) != null && attachedPath(k) == null && k.autoload == null) k.inst = true;
		}
		// (the scripts such a class extends are made with it: theirs too, unless one is a scene's or an autoload's)
		for (boolean again = true; again; ) {
			again = false;
			for (Ci ci : classes.values()) {
				if (!ci.inst || ci.parent == null || ci.parent.inst) continue;
				Ci up = ci.parent;
				if (nodeBase(up) != null && attachedPath(up) == null && up.autoload == null) up.inst = true;
				else ci.inst = false;
				again = true;
			}
		}
		List<Ci> order = new ArrayList<>(classes.values());
		order.sort((a, b) -> (a.autoload == null ? 1 : 0) - (b.autoload == null ? 1 : 0));
		for (Ci ci : order) {
			String base = ci.autoload != null ? ci.autoload : ci.c.outer != null ? prefixOf(ci.c.outer) + "_" + ci.c.name
				: ci.key.replaceFirst(".*/", "").replaceFirst("\\.gd$", "");
			ci.prefix = unique(clean(base));
		}
		for (Ci ci : order) names(ci);
		// (the members holding a node of the cards' scenes name it too)
		for (Map.Entry<String, String> e : r.memberNodes.entrySet()) { SNode n = sceneKeys.get(e.getValue()); if (n != null) sceneKeys.putIfAbsent(e.getKey(), n); }
		for (Ci ci : classes.values()) made(ci);
		// (again: a member given a parameter, whose callers pass members known by the first time round)
		for (Ci ci : classes.values()) made(ci);
		// (the project's data files the scripts name: a literal path, or one formatted with % or joined with +)
		for (Ci ci : classes.values()) {
			Visit v = e -> {
				if (e.k.equals("str")) dataFiles(e.s);
				else if (e.k.equals("bin") && e.s.equals("%") && e.a.k.equals("str")) dataFiles(e.a.s.replaceAll("%[-+ 0#]*\\d*(\\.\\d+)?[sdif]", "*"));
			};
			for (GdParse.Fn f : ci.c.fns.values()) walk(f.body, v);
			for (GdParse.Fn f : ci.c.lambdas.values()) walk(f.body, v);
			for (GdParse.Member m : ci.c.members.values()) walkE(m.init, v);
		}
		// (the classes made as nodes: their _ready runs when they are added)
		for (Ci ci : classes.values()) {
			Visit v = e -> { Ci k = newOf(e, ci); if (k != null && nodeBase(k) != null && attachedPath(k) == null && k.autoload == null) madeNodes.add(k); };
			for (GdParse.Fn f : ci.c.fns.values()) walk(f.body, v);
			for (GdParse.Fn f : ci.c.lambdas.values()) walk(f.body, v);
			for (GdParse.Member m : ci.c.members.values()) walkE(m.init, v);
		}
		// (what a script has from the scripts it extends: a node's member or a button's function named by the node's own script)
		for (Ci ci : classes.values())
			for (Ci p = ci.parent; p != null; p = p.parent) {
				for (Mi m : p.members.values()) if (m.node && m.global != null) r.memberKeys.putIfAbsent(ci.key + ":" + m.name, m.global);
				for (Fi f : p.fns.values()) {
					if (f.method) continue;
					r.handlers.putIfAbsent(ci.key + ":" + f.f.name, f.handler);
					r.params.putIfAbsent(ci.key + ":" + f.f.name, f.f.params.size());
				}
			}
	}

	private String prefixOf(GdParse.Cls c) { Ci ci = classes.get(c.path + (c.outer == null ? "" : "." + c.name)); return ci == null || ci.prefix == null ? clean(c.path.replaceFirst(".*/", "").replaceFirst("\\.gd$", "")) : ci.prefix; }

	private static boolean skipped(String rel) {
		return rel.startsWith("addons/") || rel.startsWith(".") || rel.contains("/.") || rel.matches("(?:.*/)?(?:dev|test|tests|tools)/.*") ;
	}

	private static String read(File f) {
		try { return Files.readString(f.toPath(), StandardCharsets.UTF_8); } catch (IOException x) { return ""; }
	}

	private Ci register(GdParse.Cls c, String path, Ci outer) {
		Ci ci = new Ci();
		ci.c = c;
		ci.key = outer == null ? path : outer.key + "." + c.name;
		classes.put(ci.key, ci);
		for (GdParse.Cls in : c.inner.values()) {
			Ci i = register(in, path, ci);
			ci.inner.put(in.name, i);
			i.src = null;
		}
		return ci;
	}

	private Ci parentOf(Ci ci) {
		String e = ci.c.extendsName;
		if (e == null) return null;
		if (e.startsWith("res://")) return classes.get(e);
		Ci n = named.get(e);
		if (n != null) return n;
		if (ci.c.outer != null) { Ci o = classes.get(ci.key.substring(0, ci.key.lastIndexOf('.'))); if (o != null && o.inner.containsKey(e)) return o.inner.get(e); }
		return null;
	}

	/** Members typed as a node (or not typed) that are given a node made from one script of its kind: var hud: CanvasLayer
	 *  … hud = HudView.new() (the node is not made here; what is called on it is that script's) */
	private void made(Ci ci) {
		for (Mi mi : ci.members.values()) {
			if (mi.isConst || mi.ty.startsWith("Array") || !(mi.ty.equals("Node") || mi.ty.equals("?"))) continue;
			Set<Ci> found = new HashSet<>();
			boolean[] other = {false};
			List<GdParse.Fn> fs = new ArrayList<>(ci.c.fns.values());
			if (mi.m.init != null) { Ci k = newOf(mi.m.init, ci); if (k != null) found.add(k); else if (!mi.m.init.k.equals("null")) other[0] = true; }
			for (GdParse.Fn f : fs) walkSt(f.body, st -> {
				if (!st.k.equals("assign") || !"=".equals(st.op) || st.t == null) return;
				boolean me = st.t.k.equals("name") && st.t.s.equals(mi.name) || st.t.k.equals("attr") && st.t.a.k.equals("self") && st.t.s.equals(mi.name);
				if (!me) return;
				Ci k = newOf(st.e, ci);
				// (a parameter: what each caller passes, configure(state) called as enemies.configure(model))
				if (k == null && st.e.k.equals("name")) k = paramClass(ci, f, st.e.s);
				if (k != null) found.add(k); else if (!st.e.k.equals("null")) other[0] = true;
			});
			if (found.size() == 1 && !other[0]) {
				Ci k = found.iterator().next();
				if (!k.data && nodeBase(k) != null && attachedPath(k) == null && k.autoload == null) mi.ty = "One:" + k.key;
				else if (!k.data) mi.made = k;
			}
		}
	}

	/** The game's class a function's parameter is given by every caller of the function (on a node of the class), or null */
	private Ci paramClass(Ci ci, GdParse.Fn f, String param) {
		int at = -1;
		for (int i = 0; i < f.params.size(); i++) if (f.params.get(i).name.equals(param)) at = i;
		if (at < 0) return null;
		boolean shared = false;
		for (Ci k : classes.values()) if (k != ci && k.c.fns.containsKey(f.name)) shared = true;
		final int ix = at;
		final boolean others = shared;
		Set<Ci> found = new HashSet<>();
		boolean[] unknown = {false};
		int[] calls = {0};
		for (Ci caller : classes.values())
			for (GdParse.Fn g : caller.c.fns.values())
				walk(g.body, e -> {
					if (!e.k.equals("call") || e.a == null) return;
					Ci rk;
					if (e.a.k.equals("attr") && e.a.s.equals(f.name)) rk = classOfValue(e.a.a, caller);
					else if (e.a.k.equals("name") && e.a.s.equals(f.name) && caller == ci) rk = ci;
					else return;
					if (rk == null ? others : rk != ci) return;
					calls[0]++;
					if (e.l == null || e.l.size() <= ix) { unknown[0] = true; return; }
					Ci k = classOfValue(e.l.get(ix), caller);
					if (k == null) unknown[0] = true; else found.add(k);
				});
		return calls[0] > 0 && !unknown[0] && found.size() == 1 ? found.iterator().next() : null;
	}

	/** The game's class a value is a node of: one made or found by its path, a member known to hold one, self */
	private Ci classOfValue(GdParse.E e, Ci at) {
		if (e == null) return null;
		if (e.k.equals("self")) return at.data ? null : at;
		Ci k = newOf(e, at);
		if (k != null) return k;
		if (e.k.equals("name")) {
			Mi m = memberOf(at, e.s);
			if (m == null) { Ci n = classNamed(e.s, at); return n != null && n.autoload != null ? n : null; }
			if (m.made != null) return m.made;
			if (m.ty.startsWith("One:")) return classes.get(m.ty.substring(4));
		}
		return null;
	}

	/** newOf before the members have their names: a constant is found among the parsed members */
	private Ci newOfRaw(GdParse.E e, Ci at) {
		if (e == null || !e.k.equals("call") || !e.a.k.equals("attr") || !e.a.s.equals("new")) return null;
		GdParse.E c = e.a.a;
		if (!c.k.equals("name")) return preloaded(c);
		Ci k = classNamed(c.s, at);
		if (k != null) return k;
		for (Ci s = at; s != null; s = s.parent) {
			GdParse.Member m = s.c.members.get(c.s);
			if (m != null && m.isConst && m.init != null) return preloaded(m.init);
		}
		for (Ci s = at; s != null && s.c.outer != null; ) {
			s = classes.get(s.key.substring(0, s.key.lastIndexOf('.')));
			if (s == null) break;
			GdParse.Member m = s.c.members.get(c.s);
			if (m != null && m.isConst && m.init != null) return preloaded(m.init);
		}
		return null;
	}

	/**
	 * The path a node's value names when it is the tree's root's child (an autoload): $"/root/Run", get_node("/root/Run"),
	 * get_node_or_null("/root/Run"), get_tree().root.get_node("Run"), get_tree().get_root().get_node_or_null("Run"); else the
	 * path of $X, get_node("X"); null for others
	 */
	static String nodePathOf(GdParse.E e) {
		if (e == null) return null;
		if (e.k.equals("node")) return e.s;
		if (!e.k.equals("call") || e.l.size() != 1 || !e.l.get(0).k.equals("str")) return null;
		String p = e.l.get(0).s;
		if (e.a.k.equals("name") && (e.a.s.equals("get_node") || e.a.s.equals("get_node_or_null"))) return p;
		if (e.a.k.equals("attr") && (e.a.s.equals("get_node") || e.a.s.equals("get_node_or_null")) && treeRoot(e.a.a))
			return p.startsWith("/") ? p : "/root/" + p;
		return null;
	}

	/** get_tree().root, get_tree().get_root() */
	static boolean treeRoot(GdParse.E e) {
		GdParse.E t = e.k.equals("attr") && "root".equals(e.s) ? e.a
			: e.k.equals("call") && e.l.isEmpty() && e.a != null && e.a.k.equals("attr") && "get_root".equals(e.a.s) ? e.a.a : null;
		return t != null && t.k.equals("call") && t.l.isEmpty() && t.a != null && t.a.is("name", "get_tree");
	}

	/** The class X.new() / preload("x.gd").new() makes, or null */
	private Ci newOf(GdParse.E e, Ci at) {
		if (e == null) return null;
		// (an autoload by its path: get_node("/root/Expedition"), $"/root/Expedition", get_tree().root.get_node("Expedition"))
		String path = nodePathOf(e);
		if (path != null && path.matches("/root/\\w+")) {
			Ci k = classNamed(path.substring(6), at);
			return k != null && k.autoload != null ? k : null;
		}
		if (!e.k.equals("call") || !e.a.k.equals("attr") || !e.a.s.equals("new")) return null;
		GdParse.E c = e.a.a;
		if (c.k.equals("name")) {
			Ci k = classNamed(c.s, at);
			if (k != null) return k;
			Mi m = memberOf(at, c.s);
			if (m != null && m.isConst && m.m.init != null) return preloaded(m.m.init);
			return null;
		}
		return preloaded(c);
	}

	private interface StVisit { void at(GdParse.St s); }

	private static void walkSt(List<GdParse.St> b, StVisit v) {
		if (b == null) return;
		for (GdParse.St s : b) {
			v.at(s);
			walkSt(s.body, v); walkSt(s.els, v);
			if (s.blocks != null) for (List<GdParse.St> x : s.blocks) walkSt(x, v);
			if (s.branches != null) for (GdParse.Branch x : s.branches) walkSt(x.body, v);
		}
	}

	/** Whether a class's objects are values made with new() (RefCounted, Resource, Object, no extends) */
	private boolean dataBase(Ci ci) {
		for (Ci c = ci; c != null; c = c.parent) {
			String e = c.c.extendsName;
			if (c.parent != null) continue;
			return e == null || e.equals("RefCounted") || e.equals("Resource") || e.equals("Object") || e.equals("Reference");
		}
		return false;
	}

	private void names(Ci ci) {
		if (ci.data || ci.inst) ci.newHandler = unique("gdNew_" + ci.prefix);
		for (GdParse.Member m : ci.c.members.values()) {
			Mi mi = new Mi();
			mi.name = m.name; mi.m = m; mi.owner = ci; mi.isConst = m.isConst; mi.isStatic = m.isStatic;
			mi.ty = m.type != null ? ty(m.type, ci) : m.init != null ? guess(m.init, ci) : "?";
			// (a constant array written out: its elements' type when they all have one, arrays in it too, so that an element
			// of an element is read where it is)
			if (m.isConst && m.type == null && m.init != null && m.init.k.equals("arr")) mi.ty = constArray(m.init, ci);
			// (a member given a node of the scene: its key; another typed as a node holds a node's value, GODOT-NODES-SPEC-ja.md §7.1)
			mi.node = m.init != null && (scenePath(m.init) || mi.ty.equals("Array<Node>") && m.init.k.equals("arr") && !m.init.l.isEmpty()
				&& m.init.l.stream().allMatch(GodotLogic::scenePath));
			if (mi.node && !mi.ty.startsWith("Array")) mi.ty = "Node";
			if (!ci.data && !ci.inst || m.isStatic || m.isConst) mi.global = unique(ci.prefix + "_" + clean(m.name));
			ci.members.put(m.name, mi);
			if (mi.node && mi.global != null) {
				r.memberKeys.put(ci.key + ":" + m.name, mi.global);
				String at = mi.ty.equals("Node") ? memberNode(ci, m.init) : null;
				if (at != null) r.memberNodes.put(mi.global, at);
			}
		}
		for (GdParse.Fn f : ci.c.fns.values()) {
			Fi fi = new Fi();
			fi.f = f; fi.owner = ci;
			fi.handler = unique(ci.prefix + "_" + clean(f.name));
			fi.method = (ci.data || ci.inst) && !f.isStatic;
			fi.returns = returns(f);
			Set<String> changed = mutated(f.body), again = reassigned(f.body);
			for (int i = 0; i < f.params.size(); i++) {
				GdParse.Param p = f.params.get(i);
				String t = p.type != null ? ty(p.type, ci) : p.def != null ? guess(p.def, ci) : "?";
				if (changed.contains(p.name) && !again.contains(p.name) && (t.equals("?") || t.startsWith("Array"))) {
					fi.refs.add(i);
					if (appendOnly(f, p.name)) fi.appendOnly.add(i);
				}
			}
			if (fi.returns) functions.add(fi.handler);
			paramsOf.put(fi.handler, f.params.size());
			ci.fns.put(f.name, fi);
			if (!fi.method) {
				r.handlers.put(ci.key + ":" + f.name, fi.handler);
				r.params.put(ci.key + ":" + f.name, f.params.size());
				if (fi.returns) r.functions.add(fi.handler);
			}
			if (fi.method) dispatch.computeIfAbsent(f.name, k -> new TreeSet<>()).add(fi.handler);
		}
		if (ci.c.outer == null)
			for (GdParse.Fn f : ci.c.lambdas.values()) {
				String h = unique(ci.prefix + "_lambda" + f.lambda);
				r.handlers.put(ci.key + ":__hz_lambda_" + f.lambda, h);
				r.params.put(ci.key + ":__hz_lambda_" + f.lambda, f.params.size());
				lambdaHandlers.put(f, h);
				if (returns(f)) { functions.add(h); r.functions.add(h); }
				paramsOf.put(h, f.params.size());
			}
	}

	private final Map<GdParse.Fn, String> lambdaHandlers = new HashMap<>();
	/** The locals of the function around a lambda it uses (name, type): given to its handler after its own parameters */
	private final Map<GdParse.Fn, List<String[]>> captures = new HashMap<>();
	/** The classes of the game made as nodes with new() (their _ready runs when they are added, not at the start) */
	private final Set<Ci> madeNodes = new HashSet<>();

	private static boolean scenePath(GdParse.E e) {
		return e.k.equals("node") || e.k.equals("unique") || e.k.equals("call") && e.a.is("name", "get_node");
	}

	/** The classes a script makes with new() as nodes drawn with parts (GODOT-NODES-SPEC-ja.md §7) */
	private static final Set<String> UI_NEW = Set.of("Control", "Label", "RichTextLabel", "Button", "TextureButton", "CheckBox", "CheckButton",
		"LinkButton", "Panel", "PanelContainer", "ColorRect", "TextureRect", "NinePatchRect", "ProgressBar", "LineEdit", "HBoxContainer",
		"VBoxContainer", "BoxContainer", "GridContainer", "MarginContainer", "CenterContainer", "ScrollContainer", "Line2D", "Node", "Node2D",
		"CanvasLayer", "HSeparator", "VSeparator", "ReferenceRect", "Sprite2D", "AnimatedSprite2D", "Polygon2D", "Camera2D", "Timer", "CPUParticles2D",
		"AnimationPlayer", "Area2D", "TileMapLayer", "TileSet", "TileSetAtlasSource", "CollisionShape2D", "RectangleShape2D", "CircleShape2D", "CapsuleShape2D",
		"StaticBody2D", "CharacterBody2D", "AnimatableBody2D", "NavigationAgent2D");

	/** A SurfaceTool's methods: a value whose class is not known with one of them is taken as a SurfaceTool (§13.2) */
	private static final Set<String> SURFACE_TOOL = Set.of("add_vertex", "add_index", "set_normal", "set_uv", "generate_normals", "commit", "begin");

	/** Godot's 3D classes a script makes with new(): nodes and resources, their values in gdObjects shown in the card's 3D space (§13.2) */
	private static final Set<String> THREE_RESOURCES = Set.of("BoxMesh", "SphereMesh", "CylinderMesh", "CapsuleMesh", "PrismMesh", "TorusMesh",
		"PlaneMesh", "QuadMesh", "ArrayMesh", "SurfaceTool", "MultiMesh", "Environment", "Sky", "ProceduralSkyMaterial", "PhysicalSkyMaterial");
	static boolean is3dClass(String g) {
		return g != null && (g.endsWith("3D") || g.equals("WorldEnvironment") || THREE_RESOURCES.contains(g));
	}

	/** The Godot class a script's class is a node of (Control, Node2D…), or null (data, an autoload's script is one too) */
	private String nodeBase(Ci k) {
		if (k == null || k.data) return null;
		Ci top = k;
		while (top.parent != null) top = top.parent;
		String e = top.c.extendsName;
		if (e == null || e.startsWith("res://") || e.equals("Tween")) return null;
		return NODES.contains(e) || e.endsWith("2D") || e.endsWith("3D") || e.endsWith("Container") || e.endsWith("Button") || e.endsWith("Label") ? e : null;
	}

	/** The scene path of the node a class's script is on (or a script extending it is on), or null */
	private String attachedPath(Ci k) {
		if (k.nodePath != null) return k.nodePath;
		for (Ci x : classes.values()) if (x.nodePath != null) for (Ci p = x.parent; p != null; p = p.parent) if (p == k) return x.nodePath;
		return null;
	}

	/**
	 * The members of the autoloads' scripts and of the scripts on the scene's nodes (globals), read and set through a node's value
	 * whose class is not known here (var state: Node given the autoload): gdOneHas, gdOneGet and gdOneSet by the node's key
	 */
	private List<String> oneMembers() {
		Map<String, List<Mi>> keyed = new LinkedHashMap<>();
		for (Ci k : classes.values()) {
			if (k.data || k.inst) continue;
			String at = attachedPath(k);
			String key = k.autoload != null ? "node:/root/" + k.autoload : at != null ? nodeKey(at, ".") : null;
			if (key == null || keyed.containsKey(key)) continue;
			List<Mi> ms = new ArrayList<>();
			Set<String> seen = new HashSet<>();
			for (Ci x = k; x != null; x = x.parent)
				for (Mi mi : x.members.values()) if (mi.global != null && mi.inline == null && seen.add(mi.name)) ms.add(mi);
			if (!ms.isEmpty()) keyed.put(key, ms);
		}
		List<String> out = new ArrayList<>(), gs = new ArrayList<>();
		for (List<Mi> ms : keyed.values()) for (Mi mi : ms) gs.add(mi.global);
		String global = gs.isEmpty() ? null : "  global " + String.join(", ", new TreeSet<>(gs));
		out.add("");
		out.add("-- The members of the autoloads and of the scripts on the scene's nodes, through a node's value (GODOT-NODES-SPEC-ja.md §9.1)");
		out.add("function gdOneHas n, p");
		for (Map.Entry<String, List<Mi>> e : keyed.entrySet()) {
			List<String> names = new ArrayList<>();
			for (Mi mi : e.getValue()) names.add(mi.name);
			out.add("  if n is " + GodotDraft.quote(e.getKey()) + " then return " + GodotDraft.quote("," + String.join(",", names) + ",") + " contains (\",\" & p & \",\")");
		}
		out.add("  return false");
		out.add("end gdOneHas");
		out.add("");
		out.add("function gdOneGet n, p");
		if (global != null) out.add(global);
		for (Map.Entry<String, List<Mi>> e : keyed.entrySet()) {
			out.add("  if n is " + GodotDraft.quote(e.getKey()) + " then");
			for (Mi mi : e.getValue()) out.add("    if p is " + GodotDraft.quote(mi.name) + " then return " + mi.global);
			out.add("  end if");
		}
		out.add("  return empty");
		out.add("end gdOneGet");
		out.add("");
		out.add("on gdOneSet n, p, v");
		if (global != null) out.add(global);
		for (Map.Entry<String, List<Mi>> e : keyed.entrySet()) {
			out.add("  if n is " + GodotDraft.quote(e.getKey()) + " then");
			for (Mi mi : e.getValue()) if (!mi.isConst) out.add("    if p is " + GodotDraft.quote(mi.name) + " then put v into " + mi.global);
			out.add("  end if");
		}
		out.add("end gdOneSet");
		return out;
	}

	/** The texts the calls of a function by its name give it at a place of its parameters (the calls of all the scripts: a
	 *  text, a local or a constant given a text, one of two), or null when one is not known */
	private List<String> pathsGiven(String fn, int at) {
		List<String> out = new ArrayList<>();
		boolean[] unknown = {false};
		for (Ci k : classes.values()) {
			for (GdParse.Fn f : k.c.fns.values()) {
				Map<String, GdParse.E> vars = new HashMap<>();
				varsOf(f.body, vars);
				walk(f.body, e -> {
					if (!e.k.equals("call") || e.l.size() <= at) return;
					boolean named = e.a.k.equals("name") && e.a.s.equals(fn) || e.a.k.equals("attr") && e.a.s.equals(fn);
					if (named && !textsOf(e.l.get(at), k, vars, out, 0)) unknown[0] = true;
				});
			}
		}
		return unknown[0] ? null : out;
	}

	private boolean textsOf(GdParse.E e, Ci k, Map<String, GdParse.E> vars, List<String> out, int depth) {
		if (e == null || depth > 6) return false;
		switch (e.k) {
			case "str": out.add(e.s); return true;
			case "tern": return textsOf(e.a, k, vars, out, depth + 1) && textsOf(e.c, k, vars, out, depth + 1);
			case "name": {
				if (vars.containsKey(e.s)) return textsOf(vars.get(e.s), k, vars, out, depth + 1);
				Mi mi = memberOf(k, e.s);
				return mi != null && mi.isConst && mi.m != null && textsOf(mi.m.init, k, vars, out, depth + 1);
			}
			default: return false;
		}
	}

	/** The locals a function's statements make with var and their first values */
	private static void varsOf(List<GdParse.St> b, Map<String, GdParse.E> out) {
		if (b == null) return;
		for (GdParse.St s : b) {
			if (s.k.equals("var") && s.name != null && s.e != null) out.put(s.name, s.e);
			varsOf(s.body, out); varsOf(s.els, out);
			if (s.blocks != null) for (List<GdParse.St> x : s.blocks) varsOf(x, out);
			if (s.branches != null) for (GdParse.Branch x : s.branches) varsOf(x.body, out);
		}
	}

	/** A value's type is a node's: a node, or one of the game's classes made as a node */
	private boolean nodeish(String ty) {
		return ty.equals("Node") || ty.startsWith("One:") && nodeBase(classes.get(ty.substring(4))) != null;
	}

	/** The type of a node's property (as the conversion treats it): "?" for one it does not know */
	private static String nodeProp(String p) {
		switch (p) {
			case "position": case "size": case "global_position": case "scale": case "pivot_offset": case "custom_minimum_size": return "Vector2";
			case "modulate": case "self_modulate": case "color": case "default_color": return "Color";
			case "text": case "name": case "tooltip_text": case "placeholder_text": return "String";
			case "visible": case "disabled": case "button_pressed": case "toggle_mode": case "flat": case "editable": case "show_percentage":
			case "clip_text": case "expand_icon": case "clip_contents": case "top_level": return "bool";
			case "z_index": case "mouse_filter": case "focus_mode": case "horizontal_alignment": case "vertical_alignment": case "autowrap_mode":
			case "stretch_mode": case "expand_mode": case "columns": case "alignment": case "max_length": case "process_mode":
			case "mouse_default_cursor_shape": case "texture_filter": case "horizontal_scroll_mode": case "vertical_scroll_mode": return "int";
			case "value": case "min_value": case "max_value": case "rotation": case "rotation_degrees": case "width": case "step": case "ratio": return "float";
			case "theme": return "Theme";
			case "texture": case "icon": case "texture_normal": return "Tex";
			case "points": case "polygon": return "Array<Vector2>";
			case "closed": return "bool";
			// (Sprite2D, AnimatedSprite2D)
			case "sprite_frames": return "Frames";
			case "animation": return "String";
			case "frame": case "hframes": case "vframes": return "int";
			case "frame_progress": case "speed_scale": return "float";
			case "centered": case "flip_h": case "flip_v": case "region_enabled": case "show_behind_parent": return "bool";
			case "offset": return "Vector2";
			case "region_rect": return "Rect2";
			// (Camera2D, CanvasLayer)
			case "zoom": return "Vector2";
			case "limit_left": case "limit_top": case "limit_right": case "limit_bottom": case "anchor_mode": case "layer": return "int";
			case "enabled": case "ignore_rotation": case "follow_viewport_enabled": return "bool";
			// (Timer)
			case "wait_time": case "time_left": return "float";
			case "one_shot": case "autostart": case "paused": return "bool";
			// (CPUParticles2D)
			case "amount": return "int";
			case "lifetime": case "explosiveness": case "randomness": case "lifetime_randomness": case "spread": case "initial_velocity_min":
			case "initial_velocity_max": case "scale_amount_min": case "scale_amount_max": case "damping_min": case "damping_max":
			case "angular_velocity_min": case "angular_velocity_max": case "angle_min": case "angle_max": case "emission_sphere_radius": return "float";
			case "direction": case "gravity": case "emission_rect_extents": return "Vector2";
			case "emitting": case "local_coords": return "bool";
			case "material": return "Mat";
			// (tiles and bodies, §9.5)
			case "velocity": case "tile_size": case "texture_region_size": return "Vector2";
			case "collision_layer": case "collision_mask": return "int";
			case "radius": case "height": return "float";
			case "shape": case "tile_set": return "Node";
			default: return "?";
		}
	}

	/** The type of a 3D node's or a 3D resource's property (GODOT-NODES-SPEC-ja.md §13.2), or null: a 2D node's */
	private static String nodeProp3(String p) {
		switch (p) {
			case "position": case "global_position": case "scale": case "rotation": case "rotation_degrees": case "global_rotation":
			case "global_rotation_degrees": case "velocity": case "direction": case "gravity": case "size": case "emission_box_extents":
			case "linear_velocity": case "angular_velocity": case "up_direction": case "target_position": return "Vector3";
			case "transform": case "global_transform": return "Xf3";
			case "basis": case "global_basis": return "Bas3";
			case "albedo_color": case "light_color": case "emission": case "outline_modulate": case "background_color": case "ambient_light_color":
			case "fog_light_color": case "sky_top_color": case "sky_horizon_color": case "ground_bottom_color": case "ground_horizon_color": return "Color";
			case "fov": case "near": case "far": case "light_energy": case "omni_range": case "spot_range": case "spot_angle": case "top_radius":
			case "bottom_radius": case "inner_radius": case "outer_radius": case "pixel_size": case "metallic": case "roughness":
			case "emission_energy_multiplier": case "ambient_light_energy": case "fog_density": case "left_to_right": case "floor_max_angle":
			case "radius": case "height": case "lifetime": case "explosiveness": case "spread": case "initial_velocity_min": case "initial_velocity_max":
			case "scale_amount_min": case "scale_amount_max": case "emission_sphere_radius": case "light_specular": case "shadow_opacity":
			case "floor_snap_length": case "safe_margin": case "wall_min_slide_angle": return "float";
			case "font_size": case "outline_size": case "billboard": case "radial_segments": case "rings": case "ring_segments": case "subdivide_width":
			case "subdivide_depth": case "subdivide_height": case "shading_mode": case "transparency": case "cull_mode": case "background_mode":
			case "instance_count": case "amount": case "emission_shape": case "orientation": case "cast_shadow": case "texture_filter": return "int";
			case "current": case "shadow_enabled": case "emission_enabled": case "fog_enabled": case "one_shot": case "emitting": case "no_depth_test":
			case "double_sided": case "fixed_size": case "vertex_color_use_as_albedo": case "top_level": case "visible": case "flip_faces":
			case "use_colors": return "bool";
			case "mesh": case "material_override": case "environment": case "sky": case "sky_material": case "multimesh": case "shape":
			case "material_overlay": case "albedo_texture": case "font": return "Node";
			case "text": case "name": return "String";
			default: return null;
		}
	}

	/** 3 for a 3D node's class, 2 for a 2D node's (Control, Node2D…), 0 not known (Node, a resource) */
	private static int dimOfClass(String g) {
		if (g == null || g.equals("Node")) return 0;
		if (g.endsWith("3D") || g.equals("WorldEnvironment")) return 3;
		return NODES.contains(g) || g.endsWith("2D") || g.endsWith("Container") || g.endsWith("Button") || g.endsWith("Label") ? 2 : 0;
	}

	/** A StyleBoxFlat's property's type */
	private static String styleProp(String p) {
		if (p.endsWith("_color")) return "Color";
		if (p.equals("draw_center") || p.equals("anti_aliasing")) return "bool";
		if (p.equals("shadow_offset")) return "Vector2";
		return "int";
	}

	/** An AnimatedSprite2D's methods (GodotLogic.Fx.sprite) */
	/** An AnimationPlayer's methods no other node has (its node's class not known: one by these is one) */
	private static final Set<String> PLAYER_METHODS = Set.of("advance", "seek", "has_animation_library", "add_animation_library",
		"remove_animation_library", "get_animation_library", "get_current_animation", "get_assigned_animation");

	private static final Set<String> SPRITE_METHODS = Set.of("play", "play_backwards", "stop", "pause", "is_playing", "set_frame_and_progress", "set_frame",
		"get_frame", "get_frame_progress", "get_animation", "set_animation", "set_sprite_frames", "set_flip_h", "set_flip_v", "set_speed_scale", "set_offset",
		"set_centered");

	/** Methods only a node has: called on a value whose type is not known, it is taken for a node */
	private static final Set<String> NODE_ONLY = Set.of("add_child", "remove_child", "queue_free", "get_children", "get_child_count", "move_child",
		"grab_focus", "set_anchors_and_offsets_preset", "set_anchors_preset", "create_tween", "has_meta", "set_meta", "get_meta", "is_ancestor_of",
		"add_theme_color_override", "add_theme_font_size_override", "add_theme_constant_override", "add_theme_stylebox_override",
		"add_theme_font_override", "add_theme_icon_override");

	/** The themes and styles the scripts load (.tres): path → the function that makes them, its lines */
	private final Map<String, String> resources = new LinkedHashMap<>();
	private final List<String> resourceCode = new ArrayList<>();
	private final Map<String, String> resourceTypes = new HashMap<>();

	/**
	 * A Theme or a StyleBoxFlat a script loads from a .tres file: a function of the stack's script that makes it once (its
	 * styles, colours, sizes and font, GODOT-NODES-SPEC-ja.md §7.4); null when the file is not one of them.
	 */
	private String resource(String path) {
		String h = resources.get(path);
		if (h != null) return h;
		if (folder == null) return null;
		File f = new File(folder, path.substring("res://".length()));
		if (!f.isFile() || f.length() > 1 << 20) return null;
		List<GodotText.Section> ss;
		try { ss = GodotText.parse(Files.readString(f.toPath(), StandardCharsets.UTF_8)); }
		catch (IOException | RuntimeException e) { return null; }
		if (ss.isEmpty() || !ss.get(0).tag.equals("gd_resource")) return null;
		String type = ss.get(0).attr("type");
		if (!"Theme".equals(type) && !"StyleBoxFlat".equals(type) && !"SpriteFrames".equals(type) && !"TileSet".equals(type)) return null;
		Map<String, GodotText.Section> sources = new HashMap<>();
		h = unique("gdRes_" + clean(f.getName().replaceFirst("\\.[^.]*$", "")));
		Map<String, String> ext = new HashMap<>(), subs = new HashMap<>();
		List<String> body = new ArrayList<>();
		for (GodotText.Section sec : ss) {
			if (sec.tag.equals("ext_resource")) {
				String t = sec.attr("type"), p = sec.attr("path"), id = sec.attr("id");
				if (p == null || id == null) continue;
				if (t != null && t.contains("Font")) { String fam = fontFamily(p); if (fam != null) ext.put(id, GodotDraft.quote(fam)); }
				else if (p.matches("(?i)res://.*\\.(png|jpe?g|webp|svg|bmp|tga)")) {
					r.pictures.computeIfAbsent(p, q -> "gdPicture" + (r.pictures.size() + 1));
					ext.put(id, GodotDraft.quote(p));
				}
			} else if (sec.tag.equals("sub_resource") && "AtlasTexture".equals(sec.attr("type"))) {
				// (a frame of a SpriteFrames: a part of a picture, GODOT-NODES-SPEC-ja.md §12)
				String pic = resValue(sec.props.get("atlas"), ext, subs), rg = resValue(sec.props.get("region"), ext, subs);
				if (pic == null) continue;
				String v = "gdS" + (subs.size() + 1);
				subs.put(sec.attr("id"), v);
				body.add("put gdAtlasMake(" + pic + ", " + (rg == null ? "empty" : rg) + ") into " + v);
			} else if (sec.tag.equals("sub_resource") && String.valueOf(sec.attr("type")).startsWith("StyleBox")) {
				String v = "gdS" + (subs.size() + 1);
				subs.put(sec.attr("id"), v);
				body.add("put " + ("StyleBoxFlat".equals(sec.attr("type")) ? "gdStyleNew()" : "gdStyleEmpty()") + " into " + v);
				for (Map.Entry<String, Object> e : sec.props.entrySet()) {
					String val = resValue(e.getValue(), ext, subs);
					if (val != null) body.add("put " + val + " into " + v + "[" + GodotDraft.quote(e.getKey()) + "]");
				}
			} else if (sec.tag.equals("sub_resource") && "TileSet".equals(type)) {
				if (sec.attr("id") != null) sources.put(sec.attr("id"), sec);
			} else if (sec.tag.equals("resource") && "TileSet".equals(type)) {
				if (!tileSet(sec, sources, x -> resValue(x, ext, subs), "gdR", "gdS", body)) return null;
			} else if (sec.tag.equals("resource") && "SpriteFrames".equals(type)) {
				// (its animations, their frames, speeds and loops; no "default" unless the file has one)
				body.add("put gdFramesNew() into gdR");
				boolean dflt = false;
				if (sec.props.get("animations") instanceof List<?> anims) for (Object ao : anims) {
					if (!(ao instanceof Map<?, ?> an)) continue;
					String nm = String.valueOf(an.get("name"));
					dflt |= nm.equals("default");
					String q = GodotDraft.quote(nm);
					body.add("gdFrAdd gdR, " + q);
					if (an.get("speed") instanceof Double sp) body.add("put " + GodotText.num(sp) + " into gdObjects[gdR][\"fps/\" & " + q + "]");
					if (an.get("loop") instanceof Boolean lp) body.add("put " + lp + " into gdObjects[gdR][\"loop/\" & " + q + "]");
					if (an.get("frames") instanceof List<?> fs) for (Object fo : fs) {
						if (!(fo instanceof Map<?, ?> fm)) continue;
						String t = resValue(fm.get("texture"), ext, subs);
						if (t == null) continue;
						body.add("gdFrFrame gdR, " + q + ", " + t + ", " + (fm.get("duration") instanceof Double d ? GodotText.num(d) : "1") + ", -1");
					}
				}
				if (!dflt) body.add("gdFrRemove gdR, \"default\"");
			} else if (sec.tag.equals("resource")) {
				boolean theme = "Theme".equals(type);
				body.add("put " + (theme ? "gdThemeNew()" : "gdStyleNew()") + " into gdR");
				for (Map.Entry<String, Object> e : sec.props.entrySet()) {
					if (e.getKey().equals("script") || e.getKey().startsWith("resource_")) continue;
					String val = resValue(e.getValue(), ext, subs);
					if (val == null) continue;
					body.add("put " + val + " into " + (theme ? "gdObjects[gdR]" : "gdR") + "[" + GodotDraft.quote(e.getKey()) + "]");
				}
			}
		}
		resources.put(path, h);
		resourceTypes.put(path, "Theme".equals(type) ? "Theme" : "SpriteFrames".equals(type) ? "Frames" : "TileSet".equals(type) ? "Node" : "Style");
		resourceCode.add("");
		resourceCode.add("-- " + path + " (" + type + ")");
		resourceCode.add("function " + h);
		resourceCode.add("  global gdObjects, gdResMade");
		resourceCode.add("  if gdResMade[" + GodotDraft.quote(path) + "] is not empty then return gdResMade[" + GodotDraft.quote(path) + "]");
		for (String l : body) resourceCode.add("  " + l);
		resourceCode.add("  put gdR into gdResMade[" + GodotDraft.quote(path) + "]");
		resourceCode.add("  return gdR");
		resourceCode.add("end " + h);
		functions.add(h);
		return h;
	}

	/**
	 * A tile set of the project as the game's own (gdTsAddSource…): the lines that make it in v, its sources in the variable s;
	 * false when a tile of it is more than a square part of a picture's plain grid (the import's tile layers show such a map)
	 */
	private boolean tileSet(GodotText.Section set, Map<String, GodotText.Section> subs, java.util.function.Function<Object, String> value, String v, String s, List<String> out) {
		String size = tileSetSize(set, subs);
		if (size == null) return false;
		out.add("put gdUiNew(\"TileSet\") into " + v);
		out.add("put " + GodotDraft.quote(size) + " into gdObjects[" + v + "][\"tile_size\"]");
		if (set.props.get("physics_layer_0/collision_layer") instanceof Double d) out.add("put " + GodotText.num(d) + " into gdObjects[" + v + "][\"@physLayer\"]");
		for (Map.Entry<String, Object> e : set.props.entrySet()) {
			if (!e.getKey().matches("sources/\\d+") || !(e.getValue() instanceof GodotText.Call c)) continue;
			GodotText.Section src = subs.get(c.first());
			String pic = value.apply(src.props.get("texture"));
			if (pic == null) return false;
			out.add("put gdUiNew(\"TileSetAtlasSource\") into " + s);
			out.add("put " + pic + " into gdObjects[" + s + "][\"texture\"]");
			out.add("put " + GodotDraft.quote(size) + " into gdObjects[" + s + "][\"texture_region_size\"]");
			for (String k : src.props.keySet()) {
				Matcher m = Pattern.compile("(\\d+):(\\d+)/0/physics_layer_0/polygon_0/points").matcher(k);
				if (m.matches()) out.add("put true into gdObjects[gdTsTileData(" + s + ", \"" + m.group(1) + "," + m.group(2) + "\")][\"@solid\"]");
			}
			out.add("get gdTsAddSource(" + v + ", " + s + ", " + e.getKey().substring(8) + ")");
		}
		return true;
	}

	/** The tiles' size ("64,64") of a tile set the runtime can make again (square tiles, each source a picture's plain grid of them), or null */
	private static String tileSetSize(GodotText.Section set, Map<String, GodotText.Section> subs) {
		double[] size = set.props.get("tile_size") instanceof GodotText.Call c ? c.numbers() : new double[] {16, 16};
		if (size.length != 2 || set.props.get("tile_shape") instanceof Double d && d != 0) return null;
		boolean any = false;
		for (Map.Entry<String, Object> e : set.props.entrySet()) {
			if (!e.getKey().matches("sources/\\d+")) continue;
			GodotText.Section src = e.getValue() instanceof GodotText.Call c ? subs.get(c.first()) : null;
			if (src == null || !"TileSetAtlasSource".equals(src.attr("type"))) return null;
			double[] one = src.props.get("texture_region_size") instanceof GodotText.Call c ? c.numbers() : new double[] {16, 16};
			if (one.length != 2 || one[0] != size[0] || one[1] != size[1]) return null;
			for (String k : new String[] {"margins", "separation"})
				if (src.props.get(k) instanceof GodotText.Call c) for (double n : c.numbers()) if (n != 0) return null;
			any = true;
		}
		return any ? GodotText.num(size[0]) + "," + GodotText.num(size[1]) : null;
	}

	/** A TileMapLayer of a card's scene the runtime can make again with its cells (its tile set, no turned or other tiles, not sorted by y) */
	private boolean tileLayer(SNode n) {
		if (n.tiles) return true;
		if (Boolean.TRUE.equals(n.props.get("y_sort_enabled")) || !(n.props.get("tile_set") instanceof GodotText.Call c)) return false;
		SFile sf = n.from.get("tile_set");
		if (sf == null) return false;
		if (c.name.equals("SubResource")) {
			GodotText.Section set = sf.subs.get(c.first());
			if (set == null || tileSetSize(set, sf.subs) == null) return false;
		} else {
			String p = sf.ext.get(c.first());
			if (p == null || !p.endsWith(".tres") || resource(p) == null) return false;
		}
		int many = 0;
		for (int[] cl : EngineMaps2D.cellsOfData(n.props.get("tile_map_data"))) if (cl[5] != 0 || ++many > 20000) return false;
		return true;
	}

	/** A text as HyperZebraTalk writes it: its lines joined with return */
	static String text(String t) {
		String[] ls = t.replace("\r\n", "\n").split("\n", -1);
		List<String> q = new ArrayList<>();
		for (String l : ls) q.add(GodotDraft.quote(l));
		return String.join(" & return & ", q).replace("\"\" & return & ", "return & ").replace(" & return & \"\"", " & return");
	}

	/** A .tres file's value as HyperZebraTalk writes it (null: one not used here) */
	private static String resValue(Object v, Map<String, String> ext, Map<String, String> subs) {
		if (v instanceof Double d) return GodotText.num(d);
		if (v instanceof Boolean b) return b.toString();
		if (v instanceof String t) return text(t);
		if (v instanceof GodotText.Call c) {
			double[] n = c.numbers();
			switch (c.name) {
				case "Color":
					if (n.length == 3) return GodotDraft.quote(GodotText.num(n[0]) + "," + GodotText.num(n[1]) + "," + GodotText.num(n[2]) + ",1");
					if (n.length == 4) return GodotDraft.quote(GodotText.num(n[0]) + "," + GodotText.num(n[1]) + "," + GodotText.num(n[2]) + "," + GodotText.num(n[3]));
					return null;
				case "Vector2": case "Vector2i": return n.length == 2 ? GodotDraft.quote(GodotText.num(n[0]) + "," + GodotText.num(n[1])) : null;
				case "Rect2": case "Rect2i": return n.length == 4 ? GodotDraft.quote(GodotText.num(n[0]) + "," + GodotText.num(n[1]) + "," + GodotText.num(n[2]) + "," + GodotText.num(n[3])) : null;
				case "ExtResource": return ext.get(c.first());
				case "SubResource": return subs.get(c.first());
				default: return null;
			}
		}
		return null;
	}

	// ------------------------------------------------------------------------------------------------ the scenes the scripts instance

	// ------------------------------------------------------------------------------------------------ the scenes laid out on the cards

	/** The scenes the import makes cards (res://…tscn) */
	private final List<String> cardScenes = new ArrayList<>();

	/** A scene file read for a card (the card's own, or one a node of it instances): its resources and connections, its root's path */
	private static final class SFile {
		final String path; String root;
		final Map<String, String> ext = new HashMap<>(), extType = new HashMap<>();
		final Map<String, GodotText.Section> subs = new LinkedHashMap<>();
		final List<GodotText.Section> conns = new ArrayList<>();
		SFile(String path) { this.path = path; }
	}

	/** A node of a scene laid out on a card (§9.6): its key, its class, its script and its properties (each with the file that set it) */
	private static final class SNode {
		final String key, name; String type, script; SNode parent; boolean unique, live;
		/** The model file (res://…glb) the node instances, or a MeshInstance3D's mesh is: null for none */
		String model;
		/** A TileMapLayer whose cells the scripts ask for or change: made the game's as the card opens (tileLayer) */
		boolean tiles;
		final List<SNode> kids = new ArrayList<>();
		final Map<String, Object> props = new LinkedHashMap<>();
		final Map<String, SFile> from = new HashMap<>();
		final List<String> groups = new ArrayList<>();
		SNode(String key, String name) { this.key = key; this.name = name; }
		String path() { return key.substring("node:".length()); }
	}

	/** A card's scene: its root, its files, its nodes by key */
	private static final class CardScene {
		final String path; SNode root;
		final List<SFile> files = new ArrayList<>();
		final Map<String, SNode> nodes = new LinkedHashMap<>();
		CardScene(String path) { this.path = path; }
	}

	private final Map<String, CardScene> cards = new LinkedHashMap<>();
	/** The keys of the cards' scenes the scripts may name (nodes, unique names, the members holding nodes) → the node */
	private final Map<String, SNode> sceneKeys = new HashMap<>();
	/** The scripts on the cards' scenes' nodes: their _enter_tree and _ready are called as the card opens, not as the stack does */
	private final Set<String> cardScripts = new HashSet<>();

	private void readCard(String path, List<String> queue, Map<String, String> nodePaths) {
		CardScene cs = new CardScene(path);
		cs.root = readScene(cs, path, null, null, queue, nodePaths, 0);
		if (cs.root == null) return;
		cards.put(path, cs);
		for (SNode n : cs.nodes.values()) {
			sceneKeys.putIfAbsent(n.key, n);
			if (n.unique) sceneKeys.putIfAbsent("unique:" + n.name, n);
			if (n.script != null) cardScripts.add(n.script);
		}
	}

	/** A scene file's nodes under at (its root: at, the node that instances it; null: the card's root, /root/<its name>) */
	private SNode readScene(CardScene cs, String path, String top, SNode at, List<String> queue, Map<String, String> nodePaths, int depth) {
		if (folder == null || depth > 8 || !path.startsWith("res://")) return null;
		File f = new File(folder, path.substring("res://".length()));
		if (!f.isFile() || f.length() > 4 << 20) return null;
		List<GodotText.Section> ss;
		try { ss = GodotText.parse(Files.readString(f.toPath(), StandardCharsets.UTF_8)); }
		catch (IOException | RuntimeException e) { return null; }
		if (ss.isEmpty() || !ss.get(0).tag.equals("gd_scene")) return null;
		SFile sf = new SFile(path);
		for (GodotText.Section sec : ss) {
			if (sec.tag.equals("ext_resource") && sec.attr("id") != null && sec.attr("path") != null) {
				sf.ext.put(sec.attr("id"), sec.attr("path"));
				if (sec.attr("type") != null) sf.extType.put(sec.attr("id"), sec.attr("type"));
			}
			else if (sec.tag.equals("sub_resource") && sec.attr("id") != null) sf.subs.put(sec.attr("id"), sec);
			else if (sec.tag.equals("connection")) sf.conns.add(sec);
		}
		SNode root = null;
		String rootPath = top;
		for (GodotText.Section sec : ss) {
			if (!sec.tag.equals("node")) continue;
			String name = sec.attr("name"), par = sec.attr("parent"), type = sec.attr("type");
			if (name == null) continue;
			SNode n;
			boolean fresh;
			if (par == null) {
				if (root != null) continue;
				if (rootPath == null) rootPath = "/root/" + name;
				n = at != null ? at : new SNode(nodeKey(rootPath, "."), name);
				fresh = at == null;
				root = n;
				sf.root = rootPath;
				cs.files.add(sf);
			} else {
				if (root == null) continue;
				String key = nodeKey(rootPath, par.equals(".") ? name : par + "/" + name);
				n = cs.nodes.get(key);
				fresh = n == null;
				if (n == null) {
					SNode p = cs.nodes.get(nodeKey(rootPath, par));
					if (p == null) continue;
					n = new SNode(key, name);
					n.parent = p;
					p.kids.add(n);
				}
			}
			cs.nodes.putIfAbsent(n.key, n);
			if (type != null && n.type == null) n.type = type;
			// (the instancing node's own values win over the scene's it instances: they were read first)
			boolean under = at != null && n == at;
			for (Map.Entry<String, Object> e : sec.props.entrySet()) {
				String k = e.getKey();
				if (k.equals("script")) {
					String sp = extOf(e.getValue(), sf.ext);
					if (sp != null && sp.endsWith(".gd") && (n.script == null || !under)) n.script = sp;
					continue;
				}
				if (k.equals("unique_name_in_owner")) { n.unique |= Boolean.TRUE.equals(e.getValue()); continue; }
				if (under && n.props.containsKey(k)) continue;
				n.props.put(k, e.getValue());
				n.from.put(k, sf);
				// (a scene a property names, as a PackedScene the scripts instance: read now, its makers made if they do)
				String sp = extOf(e.getValue(), sf.ext);
				if (sp != null && sp.endsWith(".tscn")) sceneRef(sp, queue, nodePaths, 0);
			}
			// (a model file's AnimationPlayer given libraries in the scene: its class is the model's, not written there)
			if (n.type == null && type == null && sec.attrs.get("instance") == null)
				for (String k : sec.props.keySet()) if (k.startsWith("libraries") || k.startsWith("anims/")) { n.type = "AnimationPlayer"; break; }
			if (sec.attrs.get("groups") instanceof List<?> gs) for (Object g : gs) if (g != null && !n.groups.contains(String.valueOf(g))) n.groups.add(String.valueOf(g));
			String in = extOf(sec.attrs.get("instance"), sf.ext);
			if (in != null && in.endsWith(".tscn") && fresh) readScene(cs, in, n.path(), n, queue, nodePaths, depth + 1);
			if (in != null && fresh && modelFile(in)) { n.model = in; if (n.type == null) n.type = "Node3D"; }
			if (n.model == null && "MeshInstance3D".equals(n.type) && modelFile(extOf(n.props.get("mesh"), n.from.containsKey("mesh") ? n.from.get("mesh").ext : sf.ext))) n.model = extOf(n.props.get("mesh"), n.from.get("mesh").ext);
		}
		return root;
	}

	/** Godot's class of the node a key names in the cards' scenes (null: not one of theirs) */
	private String sceneClass(String key) {
		SNode n = key == null ? null : sceneKeys.get(key);
		return n == null ? null : n.type;
	}

	/** The one script class on a node of the cards' scenes (not on other nodes too), or null */
	private Ci sceneScriptClass(String key) {
		SNode n = key == null ? null : sceneKeys.get(key);
		if (n == null || n.script == null) return null;
		Ci k = classes.get(n.script);
		if (k == null || k.data || k.inst || k.autoload != null || k.nodePath == null || !nodeKey(k.nodePath, ".").equals(n.key)) return null;
		return k;
	}

	/** The converter's type of a node of the cards' scenes: its script's class, a player of sounds, else a node */
	private String sceneType(String key, String dflt) {
		Ci k = sceneScriptClass(key);
		if (k != null) return "One:" + k.key;
		String c = sceneClass(key);
		if (c != null && c.startsWith("AudioStreamPlayer")) return "Plr";
		return dflt;
	}

	/** The 3D classes the game's nodes on a card may be (the runtime makes them, §13.2): the others stay as the import made them */
	private static final Set<String> LIVE_3D = Set.of("Node3D", "MeshInstance3D", "Camera3D", "DirectionalLight3D", "OmniLight3D", "SpotLight3D",
		"StaticBody3D", "RigidBody3D", "CharacterBody3D", "AnimatableBody3D", "Area3D", "CollisionShape3D", "Marker3D", "VisibleOnScreenNotifier3D",
		"RayCast3D", "Label3D", "Sprite3D", "AnimatedSprite3D", "CPUParticles3D", "GPUParticles3D", "Path3D", "PathFollow3D", "RemoteTransform3D",
		"AudioStreamPlayer3D", "AudioListener3D");
	private static final Set<String> PRIMITIVE_MESHES = Set.of("BoxMesh", "SphereMesh", "CylinderMesh", "CapsuleMesh", "PrismMesh", "TorusMesh", "PlaneMesh", "QuadMesh");

	static boolean modelFile(String p) {
		return p != null && p.matches("(?i).*\\.(glb|gltf|obj|fbx|vox|stl|ply|vrm)");
	}

	/** Whether a node is a 3D one (its class, or a model it instances) */
	private static boolean is3D(SNode n) {
		return n.model != null || n.type != null && n.type.endsWith("3D");
	}

	/** Whether a node or one under it is a physics body or an area: the game's bodies meet them only when they are the game's too */
	private static boolean hasBody(SNode n) {
		if (n.type != null && (n.type.endsWith("Body3D") || n.type.equals("Area3D"))) return true;
		for (SNode k : n.kids) if (hasBody(k)) return true;
		return false;
	}

	/** The classes whose nodes stay as the import made them (the card's 3D space, tiles, lights, parallax): never the game's nodes on a card */
	/** gd3Asset as the converter writes it: the import puts in the stack's model of each file */
	static final String GD3_ASSET = "function gd3Asset p\n  return empty\nend gd3Asset";

	private static boolean stays(SNode n) {
		String t = n.type == null ? "Node" : n.type;
		if (n.model != null) return false;
		// (the 3D the runtime makes: not a mesh of another kind than its primitives, ArrayMesh's surfaces or a mesh file)
		if (t.endsWith("3D") && !LIVE_3D.contains(t)) return true;
		if (t.equals("MeshInstance3D")) {
			Object m = n.props.get("mesh");
			SFile sf = n.from.get("mesh");
			if (!(m instanceof GodotText.Call c && c.name.equals("SubResource") && sf != null && sf.subs.get(c.first()) != null
				&& PRIMITIVE_MESHES.contains(String.valueOf(sf.subs.get(c.first()).attr("type"))))) return true;
		}
		return t.equals("WorldEnvironment") || t.startsWith("CSG") || t.equals("GridMap") || t.equals("TileMap") || t.equals("TileMapLayer") && !n.tiles
			|| t.startsWith("Parallax") || t.equals("CanvasModulate") || t.endsWith("Light2D") || t.equals("LightOccluder2D") || t.startsWith("SubViewport")
			|| t.equals("VideoStreamPlayer") || t.equals("BackBufferCopy");
	}

	private static boolean touches(SNode n, Set<SNode> touched) {
		if (touched.contains(n)) return true;
		for (SNode k : n.kids) if (touches(k, touched)) return true;
		return false;
	}

	/**
	 * The AnimationPlayers of a card's scene made the game's: one that plays an animation as it is ready, and one made anyway (with
	 * the touched nodes of its part of the scene: the root's child it is in, in 2D one after the first touched); the nodes their
	 * animations' tracks move are touched with them, so they are made too.
	 */
	private void animPlayers(CardScene cs, Set<SNode> touched) {
		for (int round = 0; round < 4; round++) {
			boolean more = false;
			int first = -1;
			for (int i = 0; i < cs.root.kids.size() && first < 0; i++) if (!is3D(cs.root.kids.get(i)) && touches(cs.root.kids.get(i), touched)) first = i;
			for (SNode n : cs.nodes.values()) {
				if (!"AnimationPlayer".equals(n.type) || n == cs.root) continue;
				boolean plays = n.props.get("autoplay") instanceof String a && !a.isEmpty();
				SNode top = n;
				while (top.parent != null && top.parent != cs.root) top = top.parent;
				int at = cs.root.kids.indexOf(top);
				boolean made = touched.contains(n) || at >= 0 && (is3D(top) ? touches(top, touched) : first >= 0 && at >= first);
				if (!plays && !made) continue;
				more |= touched.add(n);
				for (SNode t : animTargets(n)) more |= touched.add(t);
			}
			if (!more) break;
		}
	}

	/** The nodes an AnimationPlayer's animations of the scene move (their tracks' paths from its root_node) */
	private static Set<SNode> animTargets(SNode player) {
		Set<SNode> out = new LinkedHashSet<>();
		String rn = player.props.get("root_node") instanceof GodotText.Call c && c.first() != null ? c.first() : "..";
		SNode root = nodeAtPath(player, rn);
		if (root == null) return out;
		for (Map.Entry<String, Object> e : player.props.entrySet()) {
			String k = e.getKey();
			SFile sf = player.from.get(k);
			if (sf == null) continue;
			List<GodotText.Section> anims = new ArrayList<>();
			if (k.startsWith("anims/")) { GodotText.Section a = subOf(sf, e.getValue()); if (a != null) anims.add(a); }
			else if (k.equals("libraries") || k.startsWith("libraries/")) {
				List<Object> libs = new ArrayList<>();
				if (e.getValue() instanceof Map<?, ?> m) libs.addAll(m.values()); else libs.add(e.getValue());
				for (Object l : libs) {
					GodotText.Section ls = subOf(sf, l);
					if (ls != null && ls.props.get("_data") instanceof Map<?, ?> dm) for (Object a : dm.values()) { GodotText.Section as = subOf(sf, a); if (as != null) anims.add(as); }
				}
			}
			for (GodotText.Section a : anims) for (int i = 0; i < 4096; i++) {
				Object tp = a.props.get("tracks/" + i + "/path");
				if (tp == null && !a.props.containsKey("tracks/" + i + "/type")) break;
				if (!(tp instanceof GodotText.Call pc) || pc.first() == null) continue;
				String np = pc.first().replaceFirst(":.*", "");
				SNode t = nodeAtPath(root, np);
				if (t != null) out.add(t);
			}
		}
		return out;
	}

	/** The section of a SubResource("id") of the file, or null */
	private static GodotText.Section subOf(SFile sf, Object v) {
		return v instanceof GodotText.Call c && c.name.equals("SubResource") && c.first() != null ? sf.subs.get(c.first()) : null;
	}

	/** The node a relative NodePath names from a node ("..", ".", child names), or null */
	private static SNode nodeAtPath(SNode from, String path) {
		if (path.startsWith("/") || path.contains("%")) return null;
		SNode n = from;
		for (String part : path.split("/")) {
			if (part.isEmpty() || part.equals(".")) continue;
			if (part.equals("..")) { n = n.parent; if (n == null) return null; continue; }
			SNode next = null;
			for (SNode k : n.kids) if (k.name.equals(part)) { next = k; break; }
			if (next == null) return null;
			n = next;
		}
		return n;
	}

	private static void markLive(SNode n) {
		if (stays(n)) return;
		n.live = true;
		for (SNode k : n.kids) markLive(k);
	}

	/** Godot's Control classes (laid out by anchors and offsets, or by the container they are in) */
	private static boolean control(String t) {
		return t != null && (t.equals("Control") || t.endsWith("Container") || t.endsWith("Button") || t.equals("CheckBox") || t.equals("Label") || t.equals("RichTextLabel")
			|| t.equals("LineEdit") || t.equals("TextEdit") || t.equals("CodeEdit") || t.equals("ItemList") || t.equals("Tree") || t.endsWith("Rect") || t.equals("Panel")
			|| t.equals("ProgressBar") || t.endsWith("Slider") || t.equals("SpinBox") || t.endsWith("Separator") || t.endsWith("ScrollBar") || t.equals("TabBar")
			|| t.equals("NinePatchRect") || t.equals("ReferenceRect") || t.equals("GraphEdit"));
	}

	/**
	 * The handler that makes the nodes of a card's scene the scripts touch the game's nodes as the card opens (§9.6): the root's
	 * children from the first the scripts touch on (what is under them too, but the 3D, the tiles, the lights: the import's stay);
	 * their resources, the values the scene gives the scripts' members, the scene's connections, then the scripts' _enter_tree
	 * and _ready as Godot calls them. The nodes' keys name them (gdNodes); the import hides the parts it made of them.
	 */
	private void cardMaker(CardScene cs) {
		Set<SNode> touched = new HashSet<>();
		for (String k : r.keys) { SNode n = sceneKeys.get(k); if (n != null) touched.add(n); }
		for (SNode n : cs.nodes.values()) if (n.script != null) touched.add(n);
		for (SFile sf : cs.files) for (GodotText.Section cn : sf.conns) {
			SNode n = cn.attr("from") == null ? null : cs.nodes.get(nodeKey(sf.root, cn.attr("from")));
			if (n != null) touched.add(n);
		}
		// (an AnimationPlayer that plays as it is ready, or that is made with the nodes round it, and the nodes its animations move)
		animPlayers(cs, touched);
		// (2D: the root's children from the first touched on, drawn over what the import made; 3D: those the scripts touch, and the
		// bodies and areas the game's bodies meet then, the import's 3D objects of them hidden while it plays, §9.6.1)
		boolean on = false, any3D = false;
		for (SNode k : cs.root.kids) if (is3D(k) && touches(k, touched)) any3D = true;
		for (SNode k : cs.root.kids) {
			boolean t = touches(k, touched);
			if (!on && t) on = true;
			if (is3D(k)) { if (t || any3D && hasBody(k)) { markLive(k); live3D |= k.live; } }
			else if (on) markLive(k);
		}
		// (the camera shown: Godot's current one, else the first; the game's while it plays)
		SNode cam = null;
		for (SNode n : cs.nodes.values()) if ("Camera3D".equals(n.type) && (cam == null || Boolean.TRUE.equals(n.props.get("current")) && !Boolean.TRUE.equals(cam.props.get("current")))) cam = n;
		String h = unique("gdCard_" + clean(cs.path.replaceFirst(".*/", "").replaceFirst("\\.tscn$", "")));
		r.cardMakers.put(cs.path, h);
		List<String> res = new ArrayList<>(), body = new ArrayList<>(), after = new ArrayList<>();
		Set<String> gl = new TreeSet<>(List.of("gdObjects", "gdNodes"));
		Map<String, String> vars = new HashMap<>(), subVars = new HashMap<>();
		String root = cs.root.key, rq = GodotDraft.quote(root);
		// the nodes, parents first
		List<SNode> order = new ArrayList<>();
		walkNodes(cs.root, order);
		for (SNode n : order) {
			if (!n.live) continue;
			r.live.add(n.key);
			String v = "gdN" + (vars.size() + 1), t = n.type == null ? "Node" : n.type;
			vars.put(n.key, v);
			Ci k = sceneScriptClass(n.key);
			boolean audio = t.startsWith("AudioStreamPlayer");
			// (a model file: a node whose 3D object is the stack's model of it)
			if (n.model != null) t = "Node3D";
			if (audio) body.add("put gdAudioNew(\"AudioStreamPlayer\") into " + v);
			else body.add("put gdUiNew(" + GodotDraft.quote(t.equals("GPUParticles2D") ? "CPUParticles2D" : t) + (k == null ? "" : ", " + GodotDraft.quote(k.prefix)) + ") into " + v);
			body.add("put " + GodotDraft.quote(n.key) + " into gdObjects[" + v + "][\"@key\"]");
			body.add("put " + GodotDraft.quote(n.name) + " into gdObjects[" + v + "][\"name\"]");
			if (n.model != null) { r.models.add(n.model); body.add("put " + GodotDraft.quote(n.model) + " into gdObjects[" + v + "][\"@model\"]"); }
			Map<String, Object> props = n.props;
			if (n.model != null && props.containsKey("mesh")) { props = new LinkedHashMap<>(props); props.remove("mesh"); }
			nodeProps(v, t, k, n.path(), props, n.from, null, n.parent != null && n.parent.type != null && n.parent.type.endsWith("Container"), body, after, gl, res, subVars, Map.of());
			if (n == cam && !Boolean.TRUE.equals(n.props.get("current"))) body.add("gdNSet " + v + ", \"current\", true");
			for (String g : n.groups) body.add("gdNGroupAdd " + v + ", " + GodotDraft.quote(g));
			String pv = n.parent == null ? null : n.parent == cs.root ? rq : vars.get(n.parent.key);
			if (pv != null) body.add("gdNAddChild " + pv + ", " + v);
			body.add("put " + v + " into gdNodes[" + GodotDraft.quote(n.key) + "]");
		}
		// (the members the scripts of the other nodes, the root's too, export: the scene's values for them)
		for (SNode n : order) {
			Ci k = n.live ? null : sceneScriptClass(n.key);
			if (k == null) continue;
			Map<String, Object> ex = new LinkedHashMap<>();
			for (Map.Entry<String, Object> e : n.props.entrySet()) {
				Mi mi = memberOf(k, e.getKey());
				if (mi != null && !mi.isConst && mi.global != null && mi.inline == null) ex.put(e.getKey(), e.getValue());
			}
			if (!ex.isEmpty()) nodeProps(rq, "Node", k, n.path(), ex, n.from, null, false, body, after, gl, res, subVars, Map.of());
		}
		// the keys of the nodes the import's parts stay for (and the root): themselves; the other names of the nodes
		List<String> keys = new ArrayList<>();
		keys.add("put " + rq + " into gdNodes[" + rq + "]");
		for (String k : r.keys) {
			SNode n = sceneKeys.get(k);
			if (n == null || !cs.nodes.containsValue(n) || n == cs.root && k.equals(root)) continue;
			if (!k.equals(n.key)) keys.add("put gdNodes[" + GodotDraft.quote(n.key) + "] into gdNodes[" + GodotDraft.quote(k) + "]");
			else if (!n.live) keys.add("put " + GodotDraft.quote(k) + " into gdNodes[" + GodotDraft.quote(k) + "]");
		}
		// (the thin keys first, the other names after: a member's key names the node's)
		keys.sort((a, b) -> (a.startsWith("put gdNodes[") ? 1 : 0) - (b.startsWith("put gdNodes[") ? 1 : 0));
		// the scene's connections (their scripts' functions; the root's signals and those of the nodes the import's parts stay for, by key)
		List<String> conns = new ArrayList<>();
		for (SFile sf : cs.files) for (GodotText.Section cn : sf.conns) {
			String from = cn.attr("from"), to = cn.attr("to"), sg = cn.attr("signal"), m = cn.attr("method");
			if (from == null || to == null || sg == null || m == null || sf.root == null) continue;
			if (cn.attrs.get("binds") instanceof List<?> bs && !bs.isEmpty()) continue;
			String fk = nodeKey(sf.root, from), tk = nodeKey(sf.root, to);
			if (!cs.nodes.containsKey(fk)) continue;
			Ci tc = sceneScriptClass(tk);
			Fi fi = tc == null ? null : fnOf(tc, m);
			if (fi == null || fi.method) continue;
			callables.add(fi.handler);
			paramsOf.put(fi.handler, fi.f.params.size());
			if (fi.returns) functions.add(fi.handler);
			callUsed = true;
			String flags = cn.attr("flags");
			conns.add("gdNConnect gdNodes[" + GodotDraft.quote(fk) + "], " + GodotDraft.quote(sg) + ", " + GodotDraft.quote(fi.handler) + (flags != null && flags.matches("\\d+") ? ", " + flags : ""));
		}
		// _enter_tree (parents first) and _ready (children first) of the scripts on the scene's nodes, each once
		List<String> enter = new ArrayList<>(), ready = new ArrayList<>();
		Set<String> once = new HashSet<>(), once2 = new HashSet<>();
		for (SNode n : order) {
			Ci k = sceneScriptClass(n.key);
			Fi fi = k == null ? null : fnOf(k, "_enter_tree");
			if (fi != null && !fi.method && fi.f.params.isEmpty() && once.add(fi.handler)) enter.addAll(guarded(fi.handler, "", false, fi.returns));
		}
		List<SNode> post = new ArrayList<>();
		postOrder(cs.root, post);
		for (SNode n : post) {
			Ci k = sceneScriptClass(n.key);
			Fi fi = k == null ? null : fnOf(k, "_ready");
			if (fi != null && !fi.method && fi.f.params.isEmpty() && once2.add(fi.handler)) ready.addAll(guarded(fi.handler, "", false, fi.returns));
		}
		gl.add("gdStopped");
		sceneCode.add("");
		sceneCode.add("-- " + cs.path + " laid out on its card: the nodes the scripts touch made the game's as the card opens (GODOT-INTEROP-SPEC-ja.md §9.6)");
		sceneCode.add("on " + h);
		sceneCode.add("  global " + String.join(", ", gl));
		sceneCode.add("  -- (what the card had the last time it opened, and what the scripts added under its root, freed)");
		sceneCode.add("  gdCardClear " + rq);
		sceneCode.add("  put empty into gdNodes");
		for (String l : res) sceneCode.add("  " + l);
		for (String l : body) sceneCode.add("  " + l);
		for (String l : keys) sceneCode.add("  " + l);
		for (String l : conns) sceneCode.add("  " + l);
		for (String l : after) if (!l.startsWith("gdAudioPlay ")) sceneCode.add("  " + l);
		for (String l : enter) sceneCode.add("  " + l);
		for (String l : ready) sceneCode.add("  " + l);
		for (String l : after) if (l.startsWith("gdAudioPlay ")) sceneCode.add("  " + l);
		sceneCode.add("end " + h);
	}

	/**
	 * A node's values as its scene gives them (§9.6, §13.2): its properties, the theme values it changes, a LabelSettings, its
	 * anchors and offsets (a control no container places); the members its script exports (k one of its kind) and autoplay after.
	 */
	private void nodeProps(String v, String t, Ci k, Map<String, Object> props, Map<String, SFile> from, SFile dflt, boolean inContainer, List<String> body,
			List<String> after, Set<String> gl, List<String> res, Map<String, String> subVars, Map<String, String> subs3d) {
		nodeProps(v, t, k, null, props, from, dflt, inContainer, body, after, gl, res, subVars, subs3d);
	}

	private void nodeProps(String v, String t, Ci k, String self, Map<String, Object> props, Map<String, SFile> from, SFile dflt, boolean inContainer, List<String> body,
			List<String> after, Set<String> gl, List<String> res, Map<String, String> subVars, Map<String, String> subs3d) {
		boolean audio = t.startsWith("AudioStreamPlayer");
		// (a control placed by its anchors and offsets, unless a container places it)
		boolean anchored = control(t) && !inContainer;
		double[] an = new double[4], of = new double[4];
		boolean hasPlace = false;
		for (Map.Entry<String, Object> e : props.entrySet()) {
			String p = e.getKey();
			Object val = e.getValue();
			SFile sf = from.getOrDefault(p, dflt);
			if (p.startsWith("metadata/") || p.equals("layout_mode") || p.equals("anchors_preset") || p.startsWith("grow_") || p.startsWith("editor_") || p.equals("__meta__")) continue;
			int side = p.matches("(anchor|offset|margin)_(left|top|right|bottom)") ? List.of("left", "top", "right", "bottom").indexOf(p.substring(p.indexOf('_') + 1)) : -1;
			if (side >= 0) {
				if (val instanceof Double d) { if (p.startsWith("anchor")) an[side] = d; else of[side] = d; hasPlace = true; }
				continue;
			}
			// (a member the script exports: the scene's value for it, before _ready)
			Mi mi = k == null ? null : memberOf(k, p);
			if (mi != null && !mi.isConst && mi.global != null && mi.inline == null) {
				String c = val instanceof GodotText.Call sc && sc.name.equals("SubResource") && subs3d.containsKey(sc.first()) ? subs3d.get(sc.first()) : nodeValue(val, sf, res, subVars);
				// (a node the member names by its path from this node: the node as the card made it, else its key)
				if (self != null && val instanceof GodotText.Call np && np.name.equals("NodePath") && np.first() != null) {
					String tk = nodeKey(self, np.first());
					SNode tn = sceneKeys.get(tk);
					c = tn != null && tn.live ? "gdNodes[" + GodotDraft.quote(tk) + "]" : GodotDraft.quote(tk);
					gl.add("gdNodes");
				}
				if (c != null) { gl.add(mi.global); after.add("put " + c + " into " + mi.global); }
				continue;
			}
			// (an AnimationPlayer's libraries of the scene's animations, the one it plays as it is ready: gdAnimStep plays it, §9.6.1)
			if (t.equals("AnimationPlayer") && animPlayerProp(v, p, val, sf, body, after, res, subVars)) continue;
			if (audio) {
				if (p.equals("autoplay") && Boolean.TRUE.equals(val)) { after.add("gdAudioPlay " + v); continue; }
				String c = val instanceof GodotText.Call sc && sc.name.equals("SubResource") && subs3d.containsKey(sc.first()) ? subs3d.get(sc.first()) : nodeValue(val, sf, res, subVars);
				if (c != null) body.add("put " + c + " into gdObjects[" + v + "][" + GodotDraft.quote(p) + "]");
				continue;
			}
			// (the theme's values the node changes: Godot 4's theme_override_…, Godot 3's custom_…)
			String ov = p.startsWith("theme_override_") ? p.substring("theme_override_".length()) : p.startsWith("custom_") && p.contains("/") ? p.substring("custom_".length()) : null;
			if (ov != null) {
				String c = val instanceof GodotText.Call sc && sc.name.equals("SubResource") && subs3d.containsKey(sc.first()) ? subs3d.get(sc.first()) : nodeValue(val, sf, res, subVars);
				if (c != null) body.add("put " + c + " into gdObjects[" + v + "][" + GodotDraft.quote("@" + ov) + "]");
				continue;
			}
			if (t.equals("TileMapLayer") && p.equals("tile_map_data")) {
				StringBuilder cells = new StringBuilder();
				int many = 0;
				for (int[] cl : EngineMaps2D.cellsOfData(val)) {
					cells.append(cells.length() > 0 ? " " : "").append(cl[0]).append(',').append(cl[1]).append(',').append(cl[2]).append(',').append(cl[3]).append(',').append(cl[4]);
					if (++many % 64 == 0) { body.add("gdTlFill " + v + ", \"" + cells + "\""); cells.setLength(0); }
				}
				if (cells.length() > 0) body.add("gdTlFill " + v + ", \"" + cells + "\"");
				continue;
			}
			if (p.equals("label_settings") && val instanceof GodotText.Call lc && lc.name.equals("SubResource") && sf != null && sf.subs.get(lc.first()) != null) {
				labelSettings(sf.subs.get(lc.first()), sf, v, body, res, subVars);
				continue;
			}
			if (p.equals("rotation_degrees") && val instanceof Double d) { body.add("gdNSet " + v + ", \"rotation\", " + GodotText.num(Math.toRadians(d))); continue; }
			// (a mesh's surface's material: set_surface_override_material)
			if (p.matches("surface_material_override/\\d+")) {
				String c = val instanceof GodotText.Call sc && sc.name.equals("SubResource") && subs3d.containsKey(sc.first()) ? subs3d.get(sc.first()) : nodeValue(val, sf, res, subVars);
				if (c != null) body.add("gd3SurfOverride " + v + ", " + p.substring(p.indexOf('/') + 1) + ", " + c);
				continue;
			}
			if (p.equals("process_material") && t.equals("GPUParticles2D")) {
				if (val instanceof GodotText.Call mc && mc.name.equals("SubResource") && sf != null && sf.subs.get(mc.first()) != null) processMaterial(sf.subs.get(mc.first()), sf, v, body, res, subVars);
				continue;
			}
			String c = val instanceof GodotText.Call sc && sc.name.equals("SubResource") && subs3d.containsKey(sc.first()) ? subs3d.get(sc.first()) : nodeValue(val, sf, res, subVars);
			if (c != null) body.add("gdNSet " + v + ", " + GodotDraft.quote(p) + ", " + c);
		}
		if (anchored && hasPlace) {
			body.add("put " + GodotDraft.quote(GodotText.num(an[0]) + "," + GodotText.num(an[1]) + "," + GodotText.num(an[2]) + "," + GodotText.num(an[3])) + " into gdObjects[" + v + "][\"@anchors\"]");
			body.add("put " + GodotDraft.quote(GodotText.num(of[0]) + "," + GodotText.num(of[1]) + "," + GodotText.num(of[2]) + "," + GodotText.num(of[3])) + " into gdObjects[" + v + "][\"@offsets\"]");
			// (which way it grows when its text needs more than its anchors give: Godot's grow_horizontal and grow_vertical, the end
			// when they say none)
			long gh = props.get("grow_horizontal") instanceof Double d ? Math.round(d) : 1, gv = props.get("grow_vertical") instanceof Double d ? Math.round(d) : 1;
			if (gh != 1 || gv != 1) body.add("put \"" + gh + "," + gv + "\" into gdObjects[" + v + "][\"@grow\"]");
		}
	}

	/** An AnimationPlayer's value of the scene (libraries/…, Godot 4.0's libraries, Godot 3's anims/…, autoplay, root_node): true when it is one */
	private boolean animPlayerProp(String v, String p, Object val, SFile sf, List<String> body, List<String> after, List<String> res, Map<String, String> subVars) {
		if (p.equals("autoplay") || p.equals("current_animation")) {
			if (val instanceof String a && !a.isEmpty()) after.add("gdAnimPlay " + v + ", " + GodotDraft.quote(a));
			return true;
		}
		if (p.equals("root_node")) {
			if (val instanceof GodotText.Call np && np.name.equals("NodePath") && np.first() != null) body.add("put " + GodotDraft.quote(np.first()) + " into gdObjects[" + v + "][\"root_node\"]");
			return true;
		}
		if (p.startsWith("libraries/") || p.equals("libraries")) {
			Map<String, Object> libs = new LinkedHashMap<>();
			if (p.equals("libraries")) { if (val instanceof Map<?, ?> m) for (Map.Entry<?, ?> e : m.entrySet()) libs.put(String.valueOf(e.getKey()), e.getValue()); }
			else libs.put(p.substring("libraries/".length()), val);
			for (Map.Entry<String, Object> e : libs.entrySet()) {
				String l = e.getValue() instanceof GodotText.Call c && c.name.equals("SubResource") && sf != null ? subResource(sf, c.first(), res, subVars, 0) : nodeValue(e.getValue(), sf, res, subVars);
				if (l != null) body.add("gdAnimLibPut " + v + ", " + GodotDraft.quote(e.getKey()) + ", " + l);
			}
			return true;
		}
		if (p.startsWith("anims/")) {
			String a = val instanceof GodotText.Call c && c.name.equals("SubResource") && sf != null ? subResource(sf, c.first(), res, subVars, 0) : null;
			if (a != null) {
				body.add("if gdObjects[" + v + "][\"@lib/\"] is empty then gdAnimLibPut " + v + ", empty, gdAnimLibNew()");
				body.add("gdAnimLibAdd gdObjects[" + v + "][\"@lib/\"], " + GodotDraft.quote(p.substring("anims/".length())) + ", " + a);
			}
			return true;
		}
		return false;
	}

	/** The most keys of one animation made (an animation with more keeps its first tracks) */
	private static final int MAX_ANIM_KEYS = 4000;

	/**
	 * An Animation of a scene as gdAnimNew's: its value tracks (a node's property by its path, "Node:position"), its 3D tracks
	 * (position_3d, rotation_3d as Godot's YXZ angles, scale_3d: of a node, not of a bone) and its bezier tracks (their values,
	 * straight between them): each key's time and value, a key's transition (Godot's ease) when not 1, no interpolation for a
	 * discrete track or values that are not numbers. Method tracks (a node's method called with the key's arguments) and audio
	 * tracks (a sound played on an audio player) as the player passes their keys.
	 */
	private void animation(GodotText.Section sec, SFile sf, String v, List<String> out, List<String> res, Map<String, String> subVars) {
		out.add("put gdAnimNew() into " + v);
		double len = sec.props.get("length") instanceof Double d ? d : 1;
		out.add("put " + GodotText.num(len) + " into gdObjects[" + v + "][\"length\"]");
		long lm = sec.props.get("loop_mode") instanceof Double d ? Math.round(d) : Boolean.TRUE.equals(sec.props.get("loop")) ? 1 : 0;
		if (lm != 0) out.add("put " + lm + " into gdObjects[" + v + "][\"loop_mode\"]");
		if (sec.props.get("step") instanceof Double d) out.add("put " + GodotText.num(d) + " into gdObjects[" + v + "][\"step\"]");
		int n = 0, keys = 0;
		boolean calls = false;
		for (int i = 0; i < 4096; i++) {
			String pre = "tracks/" + i + "/";
			if (!sec.props.containsKey(pre + "type")) break;
			if (Boolean.FALSE.equals(sec.props.get(pre + "enabled"))) continue;
			String type = String.valueOf(sec.props.get(pre + "type"));
			String path = sec.props.get(pre + "path") instanceof GodotText.Call pc && pc.first() != null ? pc.first() : null;
			if (path == null) continue;
			long interp = sec.props.get(pre + "interp") instanceof Double d ? Math.round(d) : 1;
			Object ko = sec.props.get(pre + "keys");
			double[] times;
			List<String> vals = new ArrayList<>();
			double[] trans = null;
			boolean step = interp == 0;
			switch (type) {
				case "value": {
					if (!(ko instanceof Map<?, ?> km) || !(km.get("times") instanceof GodotText.Call tc) || !(km.get("values") instanceof List<?> vl)) continue;
					if (!path.contains(":")) continue;
					times = tc.numbers();
					if (km.get("transitions") instanceof GodotText.Call trc) trans = trc.numbers();
					if (km.get("update") instanceof Double u && Math.round(u) == 1) step = true;
					boolean ok = vl.size() == times.length;
					for (Object o : vl) {
						if (!(o instanceof Double) && !(o instanceof GodotText.Call c && c.numbers().length > 0 && !c.name.equals("ExtResource") && !c.name.equals("SubResource"))) step = true;
						String c = nodeValue(o, sf, res, subVars);
						if (c == null) { ok = false; break; }
						vals.add(c);
					}
					if (!ok) continue;
					break;
				}
				case "bezier": {
					if (!(ko instanceof Map<?, ?> km) || !(km.get("times") instanceof GodotText.Call tc) || !(km.get("points") instanceof GodotText.Call pc2)) continue;
					if (!path.contains(":")) continue;
					times = tc.numbers();
					double[] pts = pc2.numbers();
					if (pts.length < 5 * times.length) continue;
					for (int k = 0; k < times.length; k++) vals.add(GodotText.num(pts[5 * k]));
					break;
				}
				case "method": case "audio": {
					// (a node's method called, a sound played on an audio player, as the player passes the key: gdAnimKeys)
					if (!(ko instanceof Map<?, ?> km) || !(km.get("times") instanceof GodotText.Call tc)) continue;
					times = tc.numbers();
					List<?> vl = km.get(type.equals("method") ? "values" : "clips") instanceof List<?> l ? l : null;
					if (vl == null || vl.size() != times.length) continue;
					List<String> lines = new ArrayList<>();
					boolean ok = true;
					for (int k = 0; k < vl.size() && ok; k++) {
						if (!(vl.get(k) instanceof Map<?, ?> key)) { ok = false; break; }
						String at = "/" + n + "/" + (k + 1) + "\"]";
						if (type.equals("method")) {
							if (!(key.get("method") instanceof String m) || m.isEmpty()) { ok = false; break; }
							animMethods.add(m);
							lines.add("put " + GodotDraft.quote(m) + " into gdObjects[" + v + "][\"m" + at);
							List<?> args = key.get("args") instanceof List<?> al ? al : List.of();
							if (args.size() > 4) { ok = false; break; }
							for (int j = 0; j < args.size(); j++) {
								String c = nodeValue(args.get(j), sf, res, subVars);
								if (c == null) { ok = false; break; }
								lines.add("put " + c + " into gdObjects[" + v + "][\"a/" + n + "/" + (k + 1) + "/" + (j + 1) + "\"]");
							}
						} else {
							String c = nodeValue(key.get("stream"), sf, res, subVars);
							if (c == null) { ok = false; break; }
							lines.add("put " + c + " into gdObjects[" + v + "][\"v" + at);
						}
					}
					if (!ok || times.length == 0 || keys + times.length > MAX_ANIM_KEYS) continue;
					keys += times.length;
					StringBuilder kt = new StringBuilder();
					for (double t : times) { if (kt.length() > 0) kt.append(','); kt.append(GodotText.num(t)); }
					out.add("put " + GodotDraft.quote(path) + " into gdObjects[" + v + "][\"path/" + n + "\"]");
					out.add("put " + GodotDraft.quote(kt.toString()) + " into gdObjects[" + v + "][\"kt/" + n + "\"]");
					out.add("put " + GodotDraft.quote(type) + " into gdObjects[" + v + "][\"kind/" + n + "\"]");
					out.addAll(lines);
					calls = true;
					n++;
					continue;
				}
				case "position_3d": case "scale_3d": case "rotation_3d": {
					// (a bone's track, "Skeleton3D:bone", is not kept)
					if (path.contains(":") || !(ko instanceof GodotText.Call kc)) continue;
					double[] f = kc.numbers();
					int w = type.equals("rotation_3d") ? 6 : 5;
					int count = f.length / w;
					times = new double[count];
					trans = new double[count];
					for (int k = 0; k < count; k++) {
						times[k] = f[w * k];
						trans[k] = f[w * k + 1];
						if (w == 6) {
							double[] e = quatEuler(f[w * k + 2], f[w * k + 3], f[w * k + 4], f[w * k + 5]);
							// (to a millionth: the keys are 32-bit numbers)
							vals.add(GodotDraft.quote(GodotText.num(Math.round(e[0] * 1e6) / 1e6) + "," + GodotText.num(Math.round(e[1] * 1e6) / 1e6) + "," + GodotText.num(Math.round(e[2] * 1e6) / 1e6)));
						} else vals.add(GodotDraft.quote(GodotText.num(f[w * k + 2]) + "," + GodotText.num(f[w * k + 3]) + "," + GodotText.num(f[w * k + 4])));
					}
					path = path + ":" + (type.equals("position_3d") ? "position" : type.equals("scale_3d") ? "scale" : "rotation");
					break;
				}
				default: continue;
			}
			if (times.length == 0 || vals.size() != times.length) continue;
			if (keys + times.length > MAX_ANIM_KEYS) break;
			keys += times.length;
			StringBuilder kt = new StringBuilder();
			for (double t : times) { if (kt.length() > 0) kt.append(','); kt.append(GodotText.num(t)); }
			out.add("put " + GodotDraft.quote(path) + " into gdObjects[" + v + "][\"path/" + n + "\"]");
			out.add("put " + GodotDraft.quote(kt.toString()) + " into gdObjects[" + v + "][\"kt/" + n + "\"]");
			for (int k = 0; k < vals.size(); k++) out.add("put " + vals.get(k) + " into gdObjects[" + v + "][\"v/" + n + "/" + (k + 1) + "\"]");
			out.add("put " + (step ? 0 : 1) + " into gdObjects[" + v + "][\"in/" + n + "\"]");
			if (Boolean.FALSE.equals(sec.props.get(pre + "loop_wrap"))) out.add("put false into gdObjects[" + v + "][\"wrap/" + n + "\"]");
			boolean eased = false;
			if (trans != null) for (double tr : trans) eased |= Math.abs(tr - 1) > 1e-6;
			if (eased) {
				StringBuilder tb = new StringBuilder();
				for (double tr : trans) { if (tb.length() > 0) tb.append(','); tb.append(GodotText.num(tr)); }
				out.add("put " + GodotDraft.quote(tb.toString()) + " into gdObjects[" + v + "][\"tr/" + n + "\"]");
			}
			n++;
		}
		out.add("put " + n + " into gdObjects[" + v + "][\"@n\"]");
		if (calls) out.add("put true into gdObjects[" + v + "][\"@calls\"]");
	}

	/** The methods the scenes' animations call on their nodes (method tracks): gdAnimCall sends each to the node's script */
	private final Set<String> animMethods = new TreeSet<>();

	/** A quaternion's turn as Godot's YXZ angles (radians: Basis.get_euler) */
	static double[] quatEuler(double x, double y, double z, double w) {
		double m00 = 1 - 2 * (y * y + z * z), m01 = 2 * (x * y - w * z), m02 = 2 * (x * z + w * y);
		double m10 = 2 * (x * y + w * z), m11 = 1 - 2 * (x * x + z * z), m12 = 2 * (y * z - w * x);
		double m20 = 2 * (x * z - w * y), m22 = 1 - 2 * (x * x + y * y);
		double eps = 1e-7;
		if (m12 < 1 - eps) {
			if (m12 > -(1 - eps)) {
				if (m10 == 0 && m01 == 0 && m02 == 0 && m20 == 0 && m00 == 1) return new double[] {Math.atan2(-m12, m11), 0, 0};
				return new double[] {Math.asin(-m12), Math.atan2(m02, m22), Math.atan2(m10, m11)};
			}
			return new double[] {Math.PI / 2, Math.atan2(m01, m00), 0};
		}
		return new double[] {-Math.PI / 2, -Math.atan2(m01, m00), 0};
	}

	/**
	 * A GPUParticles2D's ParticleProcessMaterial as the values of the CPUParticles2D made for it (Godot's own conversion):
	 * Vector3s as their x and y, scale_min/max as scale_amount_min/max, the box as the rect, a GradientTexture1D's gradient as the
	 * colour ramp; its gravity Godot's (0, -9.8) when it names none. Curves (scale_curve…) are not kept.
	 */
	private void processMaterial(GodotText.Section mat, SFile sf, String v, List<String> body, List<String> res, Map<String, String> subVars) {
		if (!"ParticleProcessMaterial".equals(mat.attr("type"))) return;
		body.add("gdNSet " + v + ", \"gravity\", \"0,-9.8\"");
		body.add("gdNSet " + v + ", \"spread\", 45");
		for (Map.Entry<String, Object> e : mat.props.entrySet()) {
			String p = e.getKey();
			Object val = e.getValue();
			String to = switch (p) {
				case "scale_min" -> "scale_amount_min";
				case "scale_max" -> "scale_amount_max";
				case "emission_box_extents" -> "emission_rect_extents";
				case "direction", "gravity", "spread", "initial_velocity_min", "initial_velocity_max", "angular_velocity_min", "angular_velocity_max",
					"damping_min", "damping_max", "color", "color_ramp", "emission_shape", "emission_sphere_radius", "lifetime_randomness" -> p;
				default -> null;
			};
			if (to == null) continue;
			String c;
			if (val instanceof GodotText.Call vc && vc.name.equals("Vector3") && vc.numbers().length == 3)
				c = GodotDraft.quote(GodotText.num(vc.numbers()[0]) + "," + GodotText.num(vc.numbers()[1]));
			else c = nodeValue(val, sf, res, subVars);
			if (c != null) body.add("gdNSet " + v + ", " + GodotDraft.quote(to) + ", " + c);
		}
	}

	private static void walkNodes(SNode n, List<SNode> out) { out.add(n); for (SNode k : n.kids) walkNodes(k, out); }
	private static void postOrder(SNode n, List<SNode> out) { for (SNode k : n.kids) postOrder(k, out); out.add(n); }

	/** A LabelSettings a Label of the scene has: its font, size and colour as the label's own theme values */
	private void labelSettings(GodotText.Section ls, SFile sf, String v, List<String> body, List<String> res, Map<String, String> subVars) {
		for (String[] m : new String[][] {{"font", "@fonts/font"}, {"font_size", "@font_sizes/font_size"}, {"font_color", "@colors/font_color"},
				{"outline_size", "@constants/outline_size"}, {"outline_color", "@colors/font_outline_color"}, {"shadow_color", "@colors/font_shadow_color"}}) {
			if (!ls.props.containsKey(m[0])) continue;
			String c = nodeValue(ls.props.get(m[0]), sf, res, subVars);
			if (c != null) body.add("put " + c + " into gdObjects[" + v + "][" + GodotDraft.quote(m[1]) + "]");
		}
	}

	/** A value a card's scene gives a node (resolved in the file that wrote it), as HyperZebraTalk writes it; null when not one made here */
	private String nodeValue(Object v, SFile sf, List<String> res, Map<String, String> subVars) {
		if (v instanceof GodotText.Call c && c.name.equals("ExtResource")) {
			String p = sf == null ? null : sf.ext.get(c.first());
			if (p == null) return null;
			String t = sf.extType.getOrDefault(c.first(), "");
			if (p.matches("(?i)res://.*\\.(png|jpe?g|webp|svg|bmp|tga)")) { r.pictures.computeIfAbsent(p, q -> "gdPicture" + (r.pictures.size() + 1)); return GodotDraft.quote(p); }
			if (t.contains("Font") || p.matches("(?i).*\\.(ttf|otf|woff2?)")) { String fam = fontFamily(p); return fam == null ? null : GodotDraft.quote(fam); }
			if (p.matches("(?i)res://.*\\.(wav|ogg|mp3)")) { r.sounds.add(p); return "gdAudioFile(" + GodotDraft.quote(p) + ")"; }
			if (p.endsWith(".tscn")) return GodotDraft.quote(p);
			if (p.matches("(?i)res://.*\\.(tres|res)")) { String rh = resource(p); return rh == null ? null : rh + "()"; }
			return null;
		}
		if (v instanceof GodotText.Call c && c.name.equals("SubResource")) return sf == null ? null : subResource(sf, c.first(), res, subVars, 0);
		return sceneValue(v, Map.of(), Map.of());
	}

	/** A sub resource of a scene file made once as the card opens (shapes, sprite frames, parts of pictures, styles, curves): its variable, or null */
	private String subResource(SFile sf, String id, List<String> res, Map<String, String> subVars, int depth) {
		String key = sf.path + "#" + sf.root + "#" + id;
		if (subVars.containsKey(key)) return subVars.get(key);
		GodotText.Section sec = sf.subs.get(id);
		if (sec == null || depth > 4) return null;
		String t = String.valueOf(sec.attr("type")), v = "gdR" + (subVars.size() + 1);
		// (its name taken now: the resources in it, made first, take the next ones; one not made stays not made)
		subVars.put(key, v);
		List<String> out = new ArrayList<>();
		switch (t) {
			case "RectangleShape2D": case "CircleShape2D": case "CapsuleShape2D": case "SegmentShape2D": case "WorldBoundaryShape2D": case "SeparationRayShape2D": {
				out.add("put gdUiNew(" + GodotDraft.quote(t) + ") into " + v);
				for (Map.Entry<String, Object> e : sec.props.entrySet()) {
					String c = sceneValue(e.getValue(), Map.of(), Map.of());
					if (c == null) continue;
					// (Godot 3's extents: half the size)
					if (e.getKey().equals("extents") && e.getValue() instanceof GodotText.Call ec && ec.numbers().length == 2)
						out.add("put " + GodotDraft.quote(GodotText.num(2 * ec.numbers()[0]) + "," + GodotText.num(2 * ec.numbers()[1])) + " into gdObjects[" + v + "][\"size\"]");
					else out.add("put " + c + " into gdObjects[" + v + "][" + GodotDraft.quote(e.getKey()) + "]");
				}
				break;
			}
			case "TileSet": {
				if (!tileSet(sec, sf.subs, x -> nodeValue(x, sf, res, subVars), v, v + "s", out)) { subVars.put(key, null); return null; }
				break;
			}
			case "Gradient": {
				// (its stops: offsets and colours, Godot's black to white when it names none)
				double[] os = sec.props.get("offsets") instanceof GodotText.Call oc ? oc.numbers() : new double[] {0, 1};
				double[] cs = sec.props.get("colors") instanceof GodotText.Call cc ? cc.numbers() : new double[] {0, 0, 0, 1, 1, 1, 1, 1};
				out.add("put gdUiNew(\"Gradient\") into " + v);
				for (int i = 0; i < os.length && 4 * i + 3 < cs.length; i++) {
					out.add("put " + GodotText.num(os[i]) + " into gdObjects[" + v + "][\"offsets\"][" + i + "]");
					out.add("put " + GodotDraft.quote(GodotText.num(cs[4 * i]) + "," + GodotText.num(cs[4 * i + 1]) + "," + GodotText.num(cs[4 * i + 2]) + "," + GodotText.num(cs[4 * i + 3])) + " into gdObjects[" + v + "][\"colors\"][" + i + "]");
				}
				break;
			}
			case "GradientTexture1D": {
				String g = sec.props.get("gradient") instanceof GodotText.Call gc && gc.name.equals("SubResource") ? subResource(sf, gc.first(), res, subVars, depth + 1) : null;
				if (g == null) { subVars.put(key, null); return null; }
				subVars.put(key, g);
				return g;
			}
			case "AtlasTexture": {
				String pic = nodeValue(sec.props.get("atlas"), sf, res, subVars), rg = sceneValue(sec.props.get("region"), Map.of(), Map.of());
				if (pic == null) { subVars.put(key, null); return null; }
				out.add("put gdAtlasMake(" + pic + ", " + (rg == null ? "empty" : rg) + ") into " + v);
				break;
			}
			case "SpriteFrames": {
				out.add("put gdFramesNew() into " + v);
				boolean dflt = false;
				if (sec.props.get("animations") instanceof List<?> anims) for (Object ao : anims) {
					if (!(ao instanceof Map<?, ?> an)) continue;
					String nm = String.valueOf(an.get("name"));
					dflt |= nm.equals("default");
					String q = GodotDraft.quote(nm);
					out.add("gdFrAdd " + v + ", " + q);
					if (an.get("speed") instanceof Double sp) out.add("put " + GodotText.num(sp) + " into gdObjects[" + v + "][\"fps/\" & " + q + "]");
					if (an.get("loop") instanceof Boolean lp) out.add("put " + lp + " into gdObjects[" + v + "][\"loop/\" & " + q + "]");
					if (an.get("frames") instanceof List<?> fs) for (Object fo : fs) {
						if (!(fo instanceof Map<?, ?> fm)) continue;
						String tx = fm.get("texture") instanceof GodotText.Call tc && tc.name.equals("SubResource") ? subResource(sf, tc.first(), res, subVars, depth + 1) : nodeValue(fm.get("texture"), sf, res, subVars);
						if (tx == null) continue;
						out.add("gdFrFrame " + v + ", " + q + ", " + tx + ", " + (fm.get("duration") instanceof Double d ? GodotText.num(d) : "1") + ", -1");
					}
				}
				// (Godot 3's frames: one list each, no durations)
				if (sec.props.get("animations") instanceof List<?> anims3 && !anims3.isEmpty() && anims3.get(0) instanceof Map<?, ?> a0 && a0.get("frames") instanceof List<?> f0 && !f0.isEmpty() && !(f0.get(0) instanceof Map)) {
					out.clear();
					out.add("put gdFramesNew() into " + v);
					dflt = false;
					for (Object ao : anims3) {
						if (!(ao instanceof Map<?, ?> an)) continue;
						String nm = String.valueOf(an.get("name"));
						dflt |= nm.equals("default");
						String q = GodotDraft.quote(nm);
						out.add("gdFrAdd " + v + ", " + q);
						if (an.get("speed") instanceof Double sp) out.add("put " + GodotText.num(sp) + " into gdObjects[" + v + "][\"fps/\" & " + q + "]");
						if (an.get("loop") instanceof Boolean lp) out.add("put " + lp + " into gdObjects[" + v + "][\"loop/\" & " + q + "]");
						if (an.get("frames") instanceof List<?> fs) for (Object fo : fs) {
							String tx = fo instanceof GodotText.Call tc && tc.name.equals("SubResource") ? subResource(sf, tc.first(), res, subVars, depth + 1) : nodeValue(fo, sf, res, subVars);
							if (tx != null) out.add("gdFrFrame " + v + ", " + q + ", " + tx + ", 1, -1");
						}
					}
				}
				if (!dflt) out.add("gdFrRemove " + v + ", \"default\"");
				break;
			}
			case "Curve2D": {
				// (its points: each point's position, the curve between them in eight steps where it bends)
				Object data = sec.props.get("_data");
				double[] pts = data instanceof Map<?, ?> dm && dm.get("points") instanceof GodotText.Call pc ? pc.numbers() : new double[0];
				List<String> line = new ArrayList<>();
				for (int i = 0; i + 5 < pts.length; i += 6) {
					double x = pts[i + 4], y = pts[i + 5];
					if (i >= 6) {
						double px = pts[i - 2], py = pts[i - 1], ox = pts[i - 4], oy = pts[i - 3], ix = pts[i], iy = pts[i + 1];
						if (ox != 0 || oy != 0 || ix != 0 || iy != 0)
							for (int s = 1; s < 8; s++) {
								double u = s / 8.0, a = (1 - u) * (1 - u) * (1 - u), b = 3 * (1 - u) * (1 - u) * u, cc = 3 * (1 - u) * u * u, d = u * u * u;
								line.add(GodotText.num(a * px + b * (px + ox) + cc * (x + ix) + d * x) + "," + GodotText.num(a * py + b * (py + oy) + cc * (y + iy) + d * y));
							}
					}
					line.add(GodotText.num(x) + "," + GodotText.num(y));
				}
				out.add("put gdUiNew(\"Curve2D\") into " + v);
				out.add("put " + GodotDraft.quote(String.join("|", line)) + " into gdObjects[" + v + "][\"@pts\"]");
				break;
			}
			case "Animation":
				animation(sec, sf, v, out, res, subVars);
				break;
			case "AnimationLibrary": {
				out.add("put gdAnimLibNew() into " + v);
				if (sec.props.get("_data") instanceof Map<?, ?> dm) for (Map.Entry<?, ?> e : dm.entrySet()) {
					String a = e.getValue() instanceof GodotText.Call c && c.name.equals("SubResource") ? subResource(sf, c.first(), res, subVars, depth + 1) : null;
					if (a != null) out.add("gdAnimLibAdd " + v + ", " + GodotDraft.quote(String.valueOf(e.getKey())) + ", " + a);
				}
				break;
			}
			case "Curve3D": {
				// (as a Curve2D's: each point's position (its in, out and position, nine numbers), the curve between them in
				// eight steps where it bends; tilts not kept)
				Object data = sec.props.get("_data");
				double[] pts = data instanceof Map<?, ?> dm && dm.get("points") instanceof GodotText.Call pc ? pc.numbers() : new double[0];
				List<String> line = new ArrayList<>();
				for (int i = 0; i + 8 < pts.length; i += 9) {
					double[] q = {pts[i + 6], pts[i + 7], pts[i + 8]};
					if (i >= 9) {
						double[] pp = {pts[i - 3], pts[i - 2], pts[i - 1]}, o = {pts[i - 6], pts[i - 5], pts[i - 4]}, in = {pts[i], pts[i + 1], pts[i + 2]};
						if (o[0] != 0 || o[1] != 0 || o[2] != 0 || in[0] != 0 || in[1] != 0 || in[2] != 0)
							for (int st = 1; st < 8; st++) {
								double u = st / 8.0, a = (1 - u) * (1 - u) * (1 - u), b = 3 * (1 - u) * (1 - u) * u, cc = 3 * (1 - u) * u * u, d = u * u * u;
								StringBuilder at = new StringBuilder();
								for (int k = 0; k < 3; k++) {
									if (k > 0) at.append(',');
									at.append(GodotText.num(a * pp[k] + b * (pp[k] + o[k]) + cc * (q[k] + in[k]) + d * q[k]));
								}
								line.add(at.toString());
							}
					}
					line.add(GodotText.num(q[0]) + "," + GodotText.num(q[1]) + "," + GodotText.num(q[2]));
				}
				out.add("put gdUiNew(\"Curve3D\") into " + v);
				out.add("put " + GodotDraft.quote(String.join("|", line)) + " into gdObjects[" + v + "][\"@pts\"]");
				break;
			}
			default:
				if (is3dClass(t) || t.endsWith("Mesh") || t.equals("StandardMaterial3D") || t.equals("ORMMaterial3D")) {
					// (a 3D resource: a mesh, its material, a shape, an environment… as the scripts' values, §13.2)
					out.add("put gdUiNew(" + GodotDraft.quote(t) + ") into " + v);
					for (Map.Entry<String, Object> e : sec.props.entrySet()) {
						String k = e.getKey();
						if (k.equals("script") || k.startsWith("resource_") || k.startsWith("metadata/")) continue;
						String c = e.getValue() instanceof GodotText.Call sc && sc.name.equals("SubResource") ? subResource(sf, sc.first(), res, subVars, depth + 1) : nodeValue(e.getValue(), sf, res, subVars);
						if (c == null) continue;
						if (k.startsWith("shader_parameter/")) out.add("put " + c + " into gdObjects[" + v + "][" + GodotDraft.quote("p:" + k.substring("shader_parameter/".length())) + "]");
						else out.add("gdNSet " + v + ", " + GodotDraft.quote(k) + ", " + c);
					}
					break;
				}
				if (!t.startsWith("StyleBox")) { subVars.put(key, null); return null; }
				out.add("put " + (t.equals("StyleBoxFlat") ? "gdStyleNew()" : "gdStyleEmpty()") + " into " + v);
				for (Map.Entry<String, Object> e : sec.props.entrySet()) {
					String c = nodeValue(e.getValue(), sf, res, subVars);
					if (c != null) out.add("put " + c + " into " + v + "[" + GodotDraft.quote(e.getKey()) + "]");
				}
		}
		subVars.put(key, v);
		res.addAll(out);
		return v;
	}

	/** The scenes the scripts instance (GODOT-NODES-SPEC-ja.md §13.2): read at import, a function of the stack's script makes their nodes */
	private final Map<String, List<GodotText.Section>> instScenes = new LinkedHashMap<>();
	private final Set<String> sceneScripts = new LinkedHashSet<>();
	private final Map<String, String> sceneFns = new LinkedHashMap<>();
	private final List<String> sceneCode = new ArrayList<>();
	private boolean sceneMake;
	/** The scripts ask for the step's time (get_physics_process_delta_time()) */
	private boolean stepTime;

	/** A scene a script names: read, the scripts of its nodes read too (a scene the import makes a card is not one of these) */
	private void sceneRef(String path, List<String> queue, Map<String, String> nodePaths, int depth) {
		if (folder == null || depth > 8 || instScenes.containsKey(path) || !path.startsWith("res://") || instScenes.size() >= 200) return;
		File f = new File(folder, path.substring("res://".length()));
		if (!f.isFile() || f.length() > 4 << 20) return;
		List<GodotText.Section> ss;
		try { ss = GodotText.parse(Files.readString(f.toPath(), StandardCharsets.UTF_8)); }
		catch (IOException | RuntimeException e) { return; }
		if (ss.isEmpty() || !ss.get(0).tag.equals("gd_scene")) return;
		Map<String, String> ext = new HashMap<>();
		for (GodotText.Section sec : ss) if (sec.tag.equals("ext_resource") && sec.attr("id") != null && sec.attr("path") != null) ext.put(sec.attr("id"), sec.attr("path"));
		List<String> scripts = new ArrayList<>(), subs = new ArrayList<>();
		boolean root = true;
		for (GodotText.Section sec : ss) {
			if (!sec.tag.equals("node")) continue;
			String sp = extOf(sec.props.get("script"), ext);
			if (root && sp != null && nodePaths.containsKey(sp)) return;
			root = false;
			if (sp != null && sp.endsWith(".gd")) scripts.add(sp);
			String in = extOf(sec.attrs.get("instance"), ext);
			if (in != null && in.endsWith(".tscn")) subs.add(in);
		}
		instScenes.put(path, ss);
		sceneScripts.addAll(scripts);
		queue.addAll(scripts);
		for (String sub : subs) sceneRef(sub, queue, nodePaths, depth + 1);
	}

	private static String extOf(Object v, Map<String, String> ext) {
		return v instanceof GodotText.Call c && c.name.equals("ExtResource") ? ext.get(c.first()) : null;
	}

	/** The class of a scene's root's script, when its nodes are made with their own members; else null */
	private Ci sceneRoot(String path) {
		List<GodotText.Section> ss = instScenes.get(path);
		if (ss == null) return null;
		Map<String, String> ext = new HashMap<>();
		for (GodotText.Section sec : ss) if (sec.tag.equals("ext_resource") && sec.attr("id") != null && sec.attr("path") != null) ext.put(sec.attr("id"), sec.attr("path"));
		for (GodotText.Section sec : ss) {
			if (!sec.tag.equals("node")) continue;
			String sp = extOf(sec.props.get("script"), ext);
			Ci k = sp == null ? null : classes.get(sp);
			if (k == null) {
				String in = extOf(sec.attrs.get("instance"), ext);
				return in == null ? null : sceneRoot(in);
			}
			return k.inst ? k : null;
		}
		return null;
	}

	/** The function of the stack's script that makes a scene's nodes (its resources made once, shared as Godot's): its name, or null */
	private String scene(String path) {
		String h = sceneFns.get(path);
		if (h != null) return h;
		List<GodotText.Section> ss = instScenes.get(path);
		if (ss == null) return null;
		h = unique("gdScene_" + clean(path.replaceFirst(".*/", "").replaceFirst("\\.tscn$", "")));
		sceneFns.put(path, h);
		Map<String, String> ext = new HashMap<>(), extPath = new HashMap<>(), subs = new HashMap<>(), nodes = new HashMap<>(), types = new HashMap<>(), subVars = new HashMap<>();
		List<String> res = new ArrayList<>(), body = new ArrayList<>(), after = new ArrayList<>(), res2 = new ArrayList<>();
		Map<String, Ci> scriptOf = new HashMap<>();
		Set<String> sgl = new TreeSet<>(List.of("gdObjects", "gdResMade"));
		// (the file as a card's scene's file is read: its 2D resources made with the nodes that name them, §9.6)
		SFile sf = new SFile(path);
		for (GodotText.Section sec : ss) {
			if (sec.tag.equals("ext_resource") && sec.attr("id") != null && sec.attr("path") != null) {
				sf.ext.put(sec.attr("id"), sec.attr("path"));
				if (sec.attr("type") != null) sf.extType.put(sec.attr("id"), sec.attr("type"));
			} else if (sec.tag.equals("sub_resource") && sec.attr("id") != null) sf.subs.put(sec.attr("id"), sec);
			else if (sec.tag.equals("connection")) sf.conns.add(sec);
		}
		for (GodotText.Section sec : ss) {
			if (sec.tag.equals("ext_resource")) {
				String t = sec.attr("type"), p = sec.attr("path"), id = sec.attr("id");
				if (p == null || id == null) continue;
				extPath.put(id, p);
				if (p.matches("(?i)res://.*\\.(png|jpe?g|webp|svg|bmp|tga)")) {
					r.pictures.computeIfAbsent(p, q -> "gdPicture" + (r.pictures.size() + 1));
					ext.put(id, GodotDraft.quote(p));
				} else if (t != null && t.contains("Font")) {
					String fam = fontFamily(p);
					if (fam != null) ext.put(id, GodotDraft.quote(fam));
				} else if (p.matches("(?i)res://.*\\.(tres|res)")) {
					String rh = resource(p);
					if (rh != null) ext.put(id, rh + "()");
				}
			} else if (sec.tag.equals("sub_resource")) {
				String t = String.valueOf(sec.attr("type"));
				if (!(is3dClass(t) || t.endsWith("Material") || t.endsWith("Mesh"))) continue;
				String v = "gdS" + (subs.size() + 1);
				subs.put(sec.attr("id"), v);
				res.add("put gdUiNew(" + GodotDraft.quote(t) + ") into " + v);
				for (Map.Entry<String, Object> e : sec.props.entrySet()) {
					String k = e.getKey();
					if (k.equals("script") || k.startsWith("resource_") || k.startsWith("metadata/")) continue;
					String val = sceneValue(e.getValue(), ext, subs);
					if (val == null) continue;
					if (k.startsWith("shader_parameter/")) res.add("put " + val + " into gdObjects[" + v + "][" + GodotDraft.quote("p:" + k.substring("shader_parameter/".length())) + "]");
					else res.add("gdNSet " + v + ", " + GodotDraft.quote(k) + ", " + val);
				}
			} else if (sec.tag.equals("node")) {
				String name = sec.attr("name"), parent = sec.attr("parent"), type = sec.attr("type");
				if (name == null) continue;
				String pv = parent == null ? null : nodes.get(parent);
				if (parent != null && pv == null) continue;
				String sp = extOf(sec.props.get("script"), extPath), in = extOf(sec.attrs.get("instance"), extPath);
				Ci k = sp == null ? null : classes.get(sp);
				String v = "gdN" + (nodes.size() + 1), t = type == null ? "Node" : type;
				String model = in != null && modelFile(in) ? in : "MeshInstance3D".equals(type) && modelFile(extOf(sec.props.get("mesh"), extPath)) ? extOf(sec.props.get("mesh"), extPath) : null;
				if (model != null) {
					// (a model file: a node whose 3D object is the stack's model of it, §9.6.1)
					r.models.add(model);
					body.add("put gdUiNew(\"Node3D\", " + (k == null ? "empty" : GodotDraft.quote(k.prefix)) + ") into " + v);
					body.add("put " + GodotDraft.quote(model) + " into gdObjects[" + v + "][\"@model\"]");
					t = "Node3D";
				} else if (in != null) {
					String sh = in.endsWith(".tscn") ? scene(in) : null;
					if (sh == null) continue;
					body.add("put " + sh + "() into " + v);
				} else if (k != null && k.inst) body.add("put " + k.newHandler + "() into " + v);
				else if (t.startsWith("AudioStreamPlayer")) body.add("put gdAudioNew(\"AudioStreamPlayer\") into " + v);
				else body.add("put gdUiNew(" + GodotDraft.quote(t.equals("GPUParticles2D") ? "CPUParticles2D" : t) + ", " + (k == null ? "empty" : GodotDraft.quote(k.prefix)) + ") into " + v);
				String rel = parent == null ? "." : parent.equals(".") ? name : parent + "/" + name;
				nodes.put(rel, v);
				types.put(rel, t);
				if (k != null) scriptOf.put(rel, k);
				body.add("gdNSet " + v + ", \"name\", " + GodotDraft.quote(name));
				Map<String, Object> props = new LinkedHashMap<>();
				for (Map.Entry<String, Object> e : sec.props.entrySet()) if (!e.getKey().equals("script") && !e.getKey().equals("unique_name_in_owner")) props.put(e.getKey(), e.getValue());
				if (model != null) props.remove("mesh");
				String pt = parent == null ? null : types.get(parent.equals(".") ? "." : parent);
				nodeProps(v, in != null && model == null ? "Node" : t, k, props, Map.of(), sf, pt != null && pt.endsWith("Container"), body, after, sgl, res2, subVars, subs);
				if (sec.attrs.get("groups") instanceof List<?> gs) for (Object g : gs) body.add("gdNGroupAdd " + v + ", " + GodotDraft.quote(String.valueOf(g)));
				if (pv != null) body.add("gdNAddChild " + pv + ", " + v);
			}
		}
		// (the scene's connections: the functions of the scripts on its nodes, an object's with it, §9.6)
		for (GodotText.Section cn : sf.conns) {
			String from = cn.attr("from"), to = cn.attr("to"), sg = cn.attr("signal"), m = cn.attr("method");
			if (from == null || to == null || sg == null || m == null) continue;
			if (cn.attrs.get("binds") instanceof List<?> bs && !bs.isEmpty()) continue;
			String fv = nodes.get(from.isEmpty() ? "." : from), tv = nodes.get(to.isEmpty() ? "." : to);
			Ci tc = scriptOf.get(to.isEmpty() ? "." : to);
			Fi fi = tc == null ? null : fnOf(tc, m);
			if (fv == null || tv == null || fi == null) continue;
			callables.add(fi.handler);
			paramsOf.put(fi.handler, fi.f.params.size());
			if (fi.returns) functions.add(fi.handler);
			callUsed = true;
			String cb = GodotDraft.quote(fi.handler);
			if (fi.method) { methodCallables.add(fi.handler); bindUsed = true; cb = "gdBindSelf(" + cb + ", " + tv + ")"; }
			String flags = cn.attr("flags");
			after.add(0, "gdNConnect " + fv + ", " + GodotDraft.quote(sg) + ", " + cb + (flags != null && flags.matches("\\d+") ? ", " + flags : ""));
		}
		String q = GodotDraft.quote(path);
		sceneCode.add("");
		sceneCode.add("-- " + path + ": a scene the scripts instance, its nodes as the import read them (GODOT-NODES-SPEC-ja.md §13.2)");
		sceneCode.add("function " + h);
		sceneCode.add("  global " + String.join(", ", sgl));
		if (!res.isEmpty() || !res2.isEmpty()) {
			sceneCode.add("  if gdResMade[" + q + "] is empty then");
			for (String l : res) sceneCode.add("    " + l);
			for (String l : res2) sceneCode.add("    " + l);
			List<String> vs = new ArrayList<>();
			for (int i = 1; i <= subs.size(); i++) vs.add("gdS" + i);
			vs.addAll(subVars.values().stream().filter(java.util.Objects::nonNull).distinct().sorted(java.util.Comparator.comparingInt(x -> Integer.parseInt(x.substring(3)))).toList());
			sceneCode.add("    put " + String.join(" & \",\" & ", vs) + " into gdResMade[" + q + "]");
			sceneCode.add("  end if");
			for (int i = 1; i <= vs.size(); i++) sceneCode.add("  put item " + i + " of gdResMade[" + q + "] into " + vs.get(i - 1));
		}
		for (String l : body) sceneCode.add("  " + l);
		for (String l : after) sceneCode.add("  " + l);
		sceneCode.add("  return gdN1");
		sceneCode.add("end " + h);
		return h;
	}

	/** A value of a scene's node or resource as the scripts' values: a Transform3D's and a Basis's axes as columns (the file's are rows) */
	private static String sceneValue(Object v, Map<String, String> ext, Map<String, String> subs) {
		if (v instanceof GodotText.Call c) {
			double[] n = c.numbers();
			for (double d : n) if (Double.isNaN(d) && !c.name.endsWith("Resource") && !c.name.equals("NodePath")) return null;
			switch (c.name) {
				case "Vector3": case "Vector3i":
					return n.length == 3 ? GodotDraft.quote(GodotText.num(n[0]) + "," + GodotText.num(n[1]) + "," + GodotText.num(n[2])) : null;
				case "Transform3D": case "Basis": {
					if (n.length != (c.name.equals("Basis") ? 9 : 12)) return null;
					StringBuilder b = new StringBuilder();
					for (int col = 0; col < 3; col++) for (int row = 0; row < 3; row++) b.append(b.length() > 0 ? "," : "").append(GodotText.num(n[row * 3 + col]));
					for (int i = 9; i < n.length; i++) b.append(',').append(GodotText.num(n[i]));
					return GodotDraft.quote(b.toString());
				}
				case "NodePath": return GodotDraft.quote(c.first());
				default:
			}
		}
		return resValue(v, ext, subs);
	}

	/** The family of a font file of the project (the import puts the font in the stack), or null */
	private String fontFamily(String path) {
		if (r.fonts.containsKey(path)) return r.fonts.get(path);
		File f = new File(folder, path.substring("res://".length()));
		if (!f.isFile() || f.length() > FontFiles.MAX_BYTES) return null;
		try {
			String fam = FontFiles.family(FontFiles.sfnt(Files.readAllBytes(f.toPath())));
			if (fam == null || fam.isEmpty()) return null;
			r.fonts.put(path, fam);
			return fam;
		} catch (IOException | RuntimeException e) { return null; }
	}

	/**
	 * The pictures a path made as the script runs may name ("res://assets/art/" + name + ".png", "…/%s.svg" % id, a local
	 * given such a path): the files of that folder it matches, each a picture of the stack; false when it is not such a path.
	 */
	private boolean pictureFiles(String glob) {
		if (folder == null || glob == null || !glob.startsWith("res://") || !glob.matches("(?is).*\\.(png|jpe?g|webp|svg|bmp|tga)")) return false;
		int slash = glob.lastIndexOf('/');
		if (glob.substring(0, slash).contains("*")) return false;
		File dir = new File(folder, glob.substring("res://".length(), slash));
		String[] names = dir.list();
		if (names == null) return false;
		String re = java.util.regex.Pattern.quote(glob.substring(slash + 1)).replace("*", "\\E[^/]*\\Q");
		java.util.Arrays.sort(names);
		int n = 0;
		for (String name : names) {
			if (!name.matches("(?i)" + re) || !new File(dir, name).isFile()) continue;
			String p = glob.substring(0, slash + 1) + name;
			r.pictures.computeIfAbsent(p, q -> "gdPicture" + (r.pictures.size() + 1));
			if (++n >= 400) break;
		}
		return n > 0;
	}

	/** The data files of the project a path names (a "*" in it: the files of its folder it matches): the stack keeps their text */
	private void dataFiles(String glob) {
		if (folder == null || glob == null || !glob.startsWith("res://") || !glob.matches("(?is).*\\.(json|txt|csv)")) return;
		int slash = glob.lastIndexOf('/');
		if (glob.substring(0, slash).contains("*")) return;
		File dir = new File(folder, glob.substring("res://".length(), slash));
		String[] names = dir.list();
		if (names == null) return;
		String re = java.util.regex.Pattern.quote(glob.substring(slash + 1)).replace("*", "\\E[^/]*\\Q");
		java.util.Arrays.sort(names);
		for (String name : names) {
			File f = new File(dir, name);
			if (!name.matches("(?i)" + re) || !f.isFile() || f.length() > 1 << 20 || r.dataFiles.size() >= 200) continue;
			r.dataFiles.computeIfAbsent(glob.substring(0, slash + 1) + name, q -> "gdData" + (r.dataFiles.size() + 1));
		}
	}

	/** A tweener's settings: what the tween does is done at once in stage 2 (GODOT-NODES-SPEC-ja.md §7.6) */

	private static boolean returns(GdParse.Fn f) {
		if (f.ret != null && !f.ret.equals("void")) return true;
		return returnsIn(f.body);
	}

	private static boolean returnsIn(List<GdParse.St> b) {
		if (b == null) return false;
		for (GdParse.St s : b) {
			if (s.k.equals("return") && s.e != null) return true;
			if (returnsIn(s.body) || returnsIn(s.els)) return true;
			if (s.blocks != null) for (List<GdParse.St> x : s.blocks) if (returnsIn(x)) return true;
			if (s.branches != null) for (GdParse.Branch x : s.branches) if (returnsIn(x.body)) return true;
		}
		return false;
	}

	/** A name the stack's script does not have yet (case does not count in HyperZebraTalk) */
	private String unique(String n) {
		String b = n.isEmpty() ? "gdName" : n;
		if (!Character.isLetter(b.charAt(0))) b = "gd" + b;
		String s = b;
		for (int i = 2; usedNames.contains(s.toLowerCase(Locale.ROOT)) || reserved(s); i++) s = b + "_" + i;
		usedNames.add(s.toLowerCase(Locale.ROOT));
		return s;
	}

	private static String clean(String n) {
		String s = n.replaceFirst("^_+", "").replaceAll("[^\\p{L}\\p{N}_]", "_");
		return s.isEmpty() ? "x" : s;
	}

	// ------------------------------------------------------------------------------------------------ types

	private static final Set<String> NODES = Set.of("Node", "Node2D", "Node3D", "Control", "Label", "RichTextLabel", "Button", "BaseButton",
		"TextureButton", "CheckBox", "CheckButton", "OptionButton", "LineEdit", "TextEdit", "Panel", "PanelContainer", "ColorRect", "TextureRect",
		"NinePatchRect", "ProgressBar", "TextureProgressBar", "HSlider", "VSlider", "Range", "Container", "HBoxContainer", "VBoxContainer",
		"GridContainer", "MarginContainer", "CenterContainer", "ScrollContainer", "BoxContainer", "FlowContainer", "CanvasLayer", "CanvasItem",
		"Sprite2D", "AnimatedSprite2D", "AnimationPlayer", "AudioStreamPlayer", "AudioStreamPlayer2D", "AudioStreamPlayer3D", "Timer", "Camera2D",
		"Area2D", "CharacterBody2D", "RigidBody2D", "StaticBody2D", "CollisionShape2D", "Line2D", "Polygon2D", "GPUParticles2D", "CPUParticles2D",
		"TileMap", "TileMapLayer", "Path2D", "PathFollow2D", "Marker2D", "SubViewport", "SubViewportContainer", "Window", "ItemList", "Tree",
		"TabContainer", "HSeparator", "VSeparator", "ReferenceRect", "SpinBox", "MenuButton", "LinkButton", "Viewport", "MeshInstance3D", "Camera3D",
		"Tween", "HFlowContainer", "VFlowContainer", "AspectRatioContainer", "GraphNode", "ParallaxBackground", "ParallaxLayer", "WorldEnvironment");

	/** A Godot type as the conversion treats it */
	private String ty(String t, Ci at) {
		if (t == null) return "?";
		switch (t) {
			case "int": return "int";
			case "float": return "float";
			case "String": case "StringName": case "NodePath": return "String";
			case "bool": return "bool";
			case "Array": case "PackedByteArray": case "PackedInt32Array": case "PackedInt64Array": case "PackedFloat32Array": case "PackedFloat64Array":
				return t.equals("Array") ? "Array" : "Array<" + (t.contains("Float") ? "float" : "int") + ">";
			case "PackedStringArray": return "Array<String>";
			case "PackedVector2Array": return "Array<Vector2>";
			case "PackedColorArray": return "Array<Color>";
			case "Dictionary": return "Dict";
			case "Vector2": case "Vector2i": return "Vector2";
			case "Vector4": case "Vector4i": return "Vector4";
			case "Vector3": case "Vector3i": return "Vector3";
			case "Rect2": case "Rect2i": return "Rect2";
			// (an AABB: its position and size, "x,y,z,w,h,d")
			case "AABB": return "Aabb";
			// (a Transform2D: its x axis, y axis and origin, "a,b,c,d,ox,oy", as the card's transforms)
			case "Transform2D": return "Xf";
			// (a Transform3D: its basis's x, y and z axes and its origin; a Basis: the axes, §13.2)
			case "Transform3D": return "Xf3";
			case "Basis": return "Bas3";
			case "PackedVector3Array": return "Array<Vector3>";
			// (a scene a script instances: its path, a function of the stack's script makes its nodes, §13.2)
			case "PackedScene": return "Scene";
			case "Color": return "Color";
			case "Callable": return "Callable";
			case "RandomNumberGenerator": return "RNG";
			case "ConfigFile": return "Cfg";
			// (a file: its path; one written keeps its text in the save data, §12)
			case "FileAccess": return "File";
			case "JSON": return "Json";
			// (a player of sounds and a sound: their values in gdObjects, played with play, GODOT-NODES-SPEC-ja.md §2.3)
			case "AudioStreamPlayer": case "AudioStreamPlayer2D": case "AudioStreamPlayer3D": return "Plr";
			case "AudioStream": case "AudioStreamWAV": case "AudioStreamOggVorbis": case "AudioStreamMP3": return "Wav";
			case "Error": return "int";
			case "SystemFont": case "Font": case "FontFile": case "FontVariation": return "Font";
			case "Texture2D": case "Texture": case "CompressedTexture2D": case "ImageTexture": return "Tex";
			// (a StyleBoxFlat: an array of its properties; a Theme: its value in gdObjects; a tween: done at once, §7.6)
			case "StyleBox": case "StyleBoxFlat": case "StyleBoxEmpty": case "StyleBoxTexture": case "StyleBoxLine": return "Style";
			case "Theme": return "Theme";
			// (a material and a shader: a material's values in gdObjects; a ColorRect with a shader is not drawn, GODOT-NODES-SPEC-ja.md §9.3)
			case "Material": case "ShaderMaterial": case "CanvasItemMaterial": return three && !t.equals("CanvasItemMaterial") ? "Node" : "Mat";
			case "Mesh": case "PrimitiveMesh": case "BaseMaterial3D": case "Shape3D": return "Node";
			case "Shader": return "Shader";
			// (a sprite's frames and a part of a picture: their values in gdObjects, GODOT-NODES-SPEC-ja.md §9.2)
			case "SpriteFrames": return "Frames";
			case "AtlasTexture": return "Atlas";
			// (an animation made in code and its library: their values in gdObjects, played by an AnimationPlayer node, §12)
			case "Animation": return "Anim";
			case "AnimationLibrary": return "AnimLib";
			case "Tween": return "Tween";
			case "Gradient": return "Node";
			// (tiles and bodies: their values in gdObjects as nodes', GODOT-NODES-SPEC-ja.md §9.5; a slide's collision its own)
			case "TileMapLayer": case "TileSet": case "TileSetAtlasSource": case "TileData": return "Node";
			case "KinematicCollision2D": case "KinematicCollision3D": return "Hit";
			// (the 3D world's physics, asked for what is on a line: §13.4)
			case "World3D": return "W3D";
			case "PhysicsDirectSpaceState3D": return "S3D";
			case "Tweener": case "PropertyTweener": case "MethodTweener": case "CallbackTweener": case "IntervalTweener": return "Tweener";
			case "Variant": return "?";
			default:
		}
		if (t.startsWith("Array[")) { String e = ty(t.substring(6, t.length() - 1), at); return e.equals("?") ? "Array" : "Array<" + e + ">"; }
		if (t.startsWith("Dictionary[")) return "Dict";
		if (t.startsWith("InputEvent")) return "Event";
		// (an enum of the game's classes: its values are numbers)
		if (isEnum(t, at)) return "int";
		Ci c = classNamed(t, at);
		if (c != null) return c.data ? "Obj:" + c.key : "One:" + c.key;
		if (NODES.contains(t) || t.endsWith("2D") || is3dClass(t) || t.endsWith("Container") || t.endsWith("Button") || t.endsWith("Label")) return "Node";
		// (a noise: its settings kept like a node's, gdNoise reads them)
		if (t.equals("FastNoiseLite")) return "Node";
		// (another of Godot's classes, Environment, Tween, Vector3…: its object is not made here, nothing is read from it)
		if (t.matches("[A-Z][A-Za-z0-9]*") && !LOOSE_TYPES.contains(t)) return "GObj";
		return "?";
	}

	/** Whether a type is an enum of the game's classes: Mode (the class's, its outer's, its parents'), GameState.Mode */
	private boolean isEnum(String t, Ci at) {
		int d = t.lastIndexOf('.');
		if (d > 0) { Ci k = classNamed(t.substring(0, d), at); return k != null && hasEnum(k, t.substring(d + 1)); }
		for (Ci s = at; s != null; s = s.c.outer == null ? null : classes.get(s.key.substring(0, s.key.lastIndexOf('.')))) if (hasEnum(s, t)) return true;
		return false;
	}

	private static boolean hasEnum(Ci k, String n) {
		for (Ci x = k; x != null; x = x.parent) if (x.c.enums.containsKey(n)) return true;
		return false;
	}

	/** Godot's types that may hold the game's own objects (their members are looked up by name) */
	private static final Set<String> LOOSE_TYPES = Set.of("Resource", "RefCounted", "Object", "Reference", "Variant");

	/** A node's draw_… methods (into the drawing of the node being drawn) */
	private static final Set<String> DRAWS = Set.of("draw_rect", "draw_circle", "draw_line", "draw_dashed_line", "draw_polyline", "draw_multiline",
		"draw_colored_polygon", "draw_polygon", "draw_arc", "draw_string", "draw_texture", "draw_texture_rect", "draw_texture_rect_region",
		"draw_style_box", "draw_string_outline");

	/** A class a script names (its class_name, an inner class, a const preload, an autoload), or null */
	private Ci classNamed(String n, Ci at) {
		if (n == null) return null;
		String[] parts = n.split("\\.");
		Ci c = null;
		for (Ci s = at; s != null && c == null; s = s.c.outer == null ? null : classes.get(s.key.substring(0, s.key.lastIndexOf('.')))) {
			if (s.inner.containsKey(parts[0])) c = s.inner.get(parts[0]);
			Mi m = s.members.get(parts[0]);
			if (c == null && m != null && m.isConst && m.m.init != null) c = preloaded(m.m.init);
		}
		if (c == null) c = named.get(parts[0]);
		for (int i = 1; c != null && i < parts.length; i++) c = c.inner.get(parts[i]);
		return c;
	}

	private Ci preloaded(GdParse.E e) {
		if (e.k.equals("call") && e.a.k.equals("name") && (e.a.s.equals("preload") || e.a.s.equals("load")) && e.l.size() == 1 && e.l.get(0).k.equals("str"))
			return classes.get(e.l.get(0).s);
		return null;
	}

	/** The type of a member's value from its first value */
	/** The type of a constant array written out: Array<T> when every element is a T (an array of them in turn), else Array */
	private String constArray(GdParse.E e, Ci at) {
		if (!e.k.equals("arr")) return guess(e, at);
		String et = null;
		for (GdParse.E x : e.l) {
			String t = constArray(x, at);
			et = et == null ? t : et.equals(t) ? et : "?";
		}
		return et == null || et.equals("?") || et.equals("Node") || et.equals("Scene") ? "Array" : "Array<" + et + ">";
	}

	private String guess(GdParse.E e, Ci at) {
		switch (e.k) {
			case "num": return e.s.contains(".") || e.s.contains("e") ? "float" : "int";
			case "str": return "String";
			case "bool": return "bool";
			case "arr": return "Array";
			case "dict": return "Dict";
			case "node": case "unique": return "Node";
			case "call":
				if (e.a.k.equals("name") && (e.a.s.equals("preload") || e.a.s.equals("load")) && e.l.size() == 1 && e.l.get(0).k.equals("str")
					&& instScenes.containsKey(e.l.get(0).s)) return "Scene";
				if (e.a.k.equals("name")) {
					switch (e.a.s) {
						case "Vector2": case "Vector2i": return "Vector2";
						case "Vector4": case "Vector4i": return "Vector4";
						case "Vector3": case "Vector3i": return "Vector3";
						case "Rect2": case "Rect2i": return "Rect2";
						case "AABB": return "Aabb";
						case "Transform2D": return "Xf";
						case "Transform3D": return "Xf3";
						case "Basis": return "Bas3";
						case "Color": return "Color";
						case "str": return "String";
						case "int": return "int";
						case "float": return "float";
						case "get_node": return "Node";
						case "PackedByteArray": case "PackedInt32Array": case "PackedInt64Array": case "PackedFloat32Array": case "PackedFloat64Array":
						case "PackedStringArray": case "PackedVector2Array": case "PackedColorArray": return ty(e.a.s, at);
						default:
					}
				}
				if (e.a.k.equals("attr") && e.a.s.equals("new") && e.a.a.k.equals("name")) {
					Ci c = classNamed(e.a.a.s, at);
					if (c != null) return c.data ? "Obj:" + c.key : "One:" + c.key;
					return ty(e.a.a.s, at);
				}
				if (e.a.k.equals("attr") && e.a.s.equals("new") && e.a.a.k.equals("call")) {
					Ci c = preloaded(e.a.a);
					if (c != null) return c.data ? "Obj:" + c.key : "One:" + c.key;
				}
				return "?";
			case "attr":
				if (e.a.k.equals("name") && (e.a.s.equals("Vector2") || e.a.s.equals("Vector2i"))) return "Vector2";
				if (e.a.k.equals("name") && e.a.s.equals("Color")) return "Color";
				return "?";
			default: return "?";
		}
	}

	private static boolean num(String t) { return t.equals("int") || t.equals("float"); }

	private static String elem(String t) {
		if (t.startsWith("Array<")) return t.substring(6, t.length() - 1);
		return "?";
	}

	// ================================================================================================ making

	/** Whether the game has 3D nodes (a script extends one): a vector whose type is not known may have three numbers there */
	private boolean three;

	private void make(Map<String, String> autoloads, List<String> seen) {
		for (Ci k : classes.values()) {
			Ci top = k;
			while (top.parent != null) top = top.parent;
			if (top.c.extendsName != null && top.c.extendsName.endsWith("3D")) three = true;
		}
		r.three = three;
		connect();
		scriptMembers();
		List<String> code = new ArrayList<>();
		// gdStart: the constants, the members' first values, _init and _ready of each class of its kind (autoloads first)
		List<String> start = new ArrayList<>();
		Set<String> startGlobals = new TreeSet<>();
		List<Ci> ones = new ArrayList<>();
		for (String p : autoloads.values()) { Ci c = classes.get(p); if (c != null && !ones.contains(c)) ones.add(c); }
		for (String p : seen) { Ci c = classes.get(p); if (c != null && !c.data && !ones.contains(c)) ones.add(c); }
		for (Ci c : classes.values()) if (!c.data && !ones.contains(c)) ones.add(c);
		for (Ci c : classes.values()) constants(c, start, startGlobals);
		for (Ci c : ones) {
			Fx fx = new Fx(c, null, "gdStart", false);
			for (Mi m : c.members.values()) {
				if (m.isConst || m.node || m.global == null) continue;
				memberInit(fx, m, m.global);
			}
			if (!fx.lines.isEmpty()) {
				start.add("-- " + c.key + (c.autoload != null ? " (autoload " + c.autoload + ")" : ""));
				start.add("try");
				for (String l : fx.lines) start.add("  " + l);
				start.add("catch gdErr");
				start.add("  gdFailed " + GodotDraft.quote(c.prefix + " members") + ", gdErr");
				start.add("end try");
				startGlobals.addAll(fx.globals);
			}
		}
		for (Ci c : ones) for (String f : new String[] {"_init", "_enter_tree", "_ready"}) {
			// (a class whose objects are made (class_name Test, its scenes extending it): each object's own, gdReadyOf)
			if (madeNodes.contains(c) || c.inst) continue;
			// (a script on a node of a card's scene: when the card opens, its nodes made, §9.6)
			if (!f.equals("_init") && cardScripts.contains(c.key) && c.nodePath != null && cards.values().stream().anyMatch(cs -> cs.nodes.containsKey(nodeKey(c.nodePath, ".")))) continue;
			Fi fi = c.fns.get(f);
			if (fi != null && fi.f.params.isEmpty()) start.addAll(guarded(fi.handler, "", false, fi.returns));
		}
		code.add("on openStack");
		code.add("  gdStart");
		code.add("  pass openStack");
		code.add("end openStack");
		code.add("");
		code.add("-- The game's members and what its _ready does (Godot: when the game starts)");
		code.add("on gdStart");
		if (!startGlobals.isEmpty()) code.add("  global " + String.join(", ", startGlobals));
		for (String l : start) code.add("  " + l);
		code.add("end gdStart");
		// the classes' functions
		for (Ci c : classes.values()) {
			List<String> body = new ArrayList<>();
			if (c.data || c.inst) body.addAll(constructor(c));
			for (Fi fi : c.fns.values()) {
				body.add("");
				body.addAll(function(c, fi.f, fi.handler, fi.method, fi.returns));
			}
			if (c.c.outer == null)
				for (GdParse.Fn f : c.c.lambdas.values()) {
					body.add("");
					body.addAll(function(c, f, lambdaHandlers.get(f), false, returns(f)));
				}
			for (int[] t : c.c.badTop) {
				r.statements++;
				if (c.src != null) for (int l = t[0]; l <= t[1] && l <= c.src.size(); l++) body.add("-- [Godot] " + c.src.get(l - 1).strip());
			}
			if (body.isEmpty()) continue;
			code.add("");
			code.add("-- ============ " + c.key + (c.autoload != null ? " (autoload " + c.autoload + ")" : "") + (c.data ? " (objects)" : ""));
			code.addAll(body);
		}
		code.addAll(signals());
		// (the cards' scenes: their nodes the game's as the cards open, §9.6)
		for (CardScene cs : cards.values()) cardMaker(cs);
		if (sceneMake) {
			for (String sp : new ArrayList<>(instScenes.keySet())) scene(sp);
			sceneCode.add("");
			sceneCode.add("-- A scene's nodes by its path: PackedScene.instantiate() (GODOT-NODES-SPEC-ja.md §13.2)");
			sceneCode.add("function gdSceneMake p");
			for (Map.Entry<String, String> e : sceneFns.entrySet()) sceneCode.add("  if p is " + GodotDraft.quote(e.getKey()) + " then return " + e.getValue() + "()");
			sceneCode.add("  return empty");
			sceneCode.add("end gdSceneMake");
		}
		if (!r.models.isEmpty()) {
			// (the import puts the stack's models of the files in: GodotProjectImport.logicNotes)
			sceneCode.add("");
			sceneCode.add("-- A model file's model in the stack (its asset): the nodes that are the file are made of it");
			sceneCode.add(GD3_ASSET);
		}
		code.addAll(sceneCode);
		code.addAll(resourceCode);
		code.addAll(dispatchers());
		String made = String.join("\n", code);
		r.ui = made.contains("gdUiNew(") || made.contains("gdUiOne(") || made.contains("gdNConnect ");
		// (sprites, and particles whose textures are stack icons too)
		r.sprites = news(made, "Sprite2D") || news(made, "AnimatedSprite2D") || news(made, "CPUParticles2D");
		r.camera = news(made, "Camera2D");
		r.tweens = made.contains("gdTweenNew(");
		r.anims = news(made, "AnimationPlayer");
		r.timers = made.contains("gdTimerNew(") || made.contains("gdAwaitTime ") || news(made, "Timer");
		r.particles = news(made, "CPUParticles2D");
		r.tiles = news(made, "TileMapLayer");
		// (rigid bodies, areas telling what enters them, notifiers of the screen: §9.6)
		r.phys = news(made, "RigidBody2D") || news(made, "Area2D") || news(made, "VisibleOnScreenNotifier2D") || news(made, "VisibilityNotifier2D")
			|| news(made, "VisibleOnScreenEnabler2D") || news(made, "VisibilityEnabler2D");
		r.areas3D = news(made, "Area3D");
		r.bodies = made.contains("gdBodyMove ");
		r.keyed = r.sprites && java.util.regex.Pattern.compile("put true into [^\n]*\\[\"p:\" & \"\\w*key\\w*\"\\]", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(made).find();
		r.drawSigs = java.util.regex.Pattern.compile("gdNConnect [^\n]*, \"draw\", ").matcher(made).find();
		code.addAll(frame(ones));
		// (a stack that quits or hears the close request: the stack opened again can quit again)
		int opened = code.indexOf("on openStack");
		if (opened >= 0 && String.join("\n", code).contains("global gdQuitting")) {
			code.add(opened + 1, "  put empty into gdQuitting");
			code.add(opened + 1, "  global gdQuitting");
		}
		// (the channels are as the project's buses again as the stack opens: so is what the scripts know of them)
		if (opened >= 0 && (String.join("\n", code).contains("gdBus") || String.join("\n", code).contains("gdAudio"))) {
			code.add(opened + 1, "  put empty into gdBusCount");
			code.add(opened + 1, "  global gdBusCount");
		}
		// the helpers the code uses
		String all = String.join("\n", code);
		// (what the card's script calls: the nodes' parts made again, the clicks on them)
		if (r.ui) all += "\n-- gdUiShown gdUiMouse gdUiFrame";
		// (the import's parts of the nodes the game's while it plays hidden, the card's camera kept and given back, §9.6.1)
		if (!r.live.isEmpty()) all += "\n-- gdPartShow";
		if (live3D) all += "\n-- gd3CamKeep gd3CamBack gd3FollowOn gd3Arm";
		// (a SpringArm3D the scripts know: its camera's follow… properties, FOLLOW-CAMERA-3D-SPEC-ja.md §8)
		for (String k : r.keys) { SNode n = sceneKeys.get(k); if (n != null && "SpringArm3D".equals(n.type)) { all += "\n-- gd3CamKeep gd3CamBack gd3Arm"; break; } }
		code.add("");
		code.add("-- ============ Helpers (Godot's values in HyperZebraTalk)");
		code.addAll(GodotLogicHelpers.used(all));
		if (String.join("\n", code).contains("gdFileText(")) {
			code.add("");
			code.add("-- The project's data files the scripts read: their text in the stack's properties (the import put them there)");
			code.add("function gdFileText p");
			// (a file the game wrote: in the save data, §12)
			code.add("  if char 1 to 7 of p is \"user://\" then return the savedValue of p");
			for (Map.Entry<String, String> e : r.dataFiles.entrySet()) code.add("  if p is " + GodotDraft.quote(e.getKey()) + " then return the " + e.getValue() + " of this stack");
			code.add("  return empty");
			code.add("end gdFileText");
		} else r.dataFiles.clear();
		if (r.pictures.isEmpty() && String.join("\n", code).contains("gdPicture")) {
			// (the helpers name the pictures, the scripts load none)
			code.add("");
			code.add("function gdPictureData p");
			code.add("  return empty");
			code.add("end gdPictureData");
			code.add("");
			code.add("function gdPictureSize p");
			code.add("  return \"0,0\"");
			code.add("end gdPictureSize");
			code.add("");
			code.add("function gdPictureIcon p");
			code.add("  return empty");
			code.add("end gdPictureIcon");
			code.add("");
			code.add("function gdPictureKey p");
			code.add("  return empty");
			code.add("end gdPictureKey");
			code.add("");
			code.add("function gdPictureCells p, wh");
			code.add("  return empty");
			code.add("end gdPictureCells");
		}
		if (!r.pictures.isEmpty()) {
			code.add("");
			code.add("-- The pictures the scripts load: Base64 PNG in the stack's properties (the import put them there)");
			code.add("function gdPictureData p");
			for (Map.Entry<String, String> e : r.pictures.entrySet()) code.add("  if p is " + GodotDraft.quote(e.getKey()) + " then return the " + e.getValue() + " of this stack");
			code.add("  return empty");
			code.add("end gdPictureData");
			code.add("");
			code.add("function gdPictureSize p");
			for (Map.Entry<String, String> e : r.pictures.entrySet()) code.add("  if p is " + GodotDraft.quote(e.getKey()) + " then return the " + e.getValue() + "Size of this stack");
			code.add("  return \"0,0\"");
			code.add("end gdPictureSize");
			if (r.sprites) {
				// (a picture's stack icon for the sprites: its id, its pixels per texture pixel; SVG pictures are drawn twice as big)
				code.add("");
				code.add("function gdPictureIcon p");
				for (Map.Entry<String, String> e : r.pictures.entrySet()) code.add("  if p is " + GodotDraft.quote(e.getKey()) + " then return the " + e.getValue() + "Icon of this stack");
				code.add("  return empty");
				code.add("end gdPictureIcon");
				// (the colours of a picture's background, when the scripts' shaders take it out: colours a line 1, tolerance,
				// feather; empty: none, GODOT-NODES-SPEC-ja.md §11)
				code.add("");
				code.add("function gdPictureKey p");
				if (r.keyed) for (Map.Entry<String, String> e : r.pictures.entrySet()) code.add("  if p is " + GodotDraft.quote(e.getKey()) + " then return the " + e.getValue() + "Key of this stack");
				code.add("  return empty");
				code.add("end gdPictureKey");
			}
			// (a picture cut into cells of the sizes draw_texture_rect_region draws: their Base64 PNG a line, row by row, §12)
			code.add("");
			code.add("function gdPictureCells p, wh");
			for (String wh : r.cells) for (Map.Entry<String, String> e : r.pictures.entrySet())
				code.add("  if p is " + GodotDraft.quote(e.getKey()) + " and wh is \"" + wh + "\" then return the " + e.getValue() + "Cells" + wh + " of this stack");
			code.add("  return empty");
			code.add("end gdPictureCells");
		}
		if (r.tiles) {
			// (a picture's stack icon at its own size for the tile layers: GODOT-NODES-SPEC-ja.md §9.5)
			code.add("");
			code.add("function gdPictureTileIcon p");
			for (Map.Entry<String, String> e : r.pictures.entrySet()) code.add("  if p is " + GodotDraft.quote(e.getKey()) + " then return the " + e.getValue() + "TileIcon of this stack");
			code.add("  return empty");
			code.add("end gdPictureTileIcon");
		}
		if (String.join("\n", code).contains("gdActionKeys(")) {
			code.add("");
			code.add("-- The keys of the game's actions (Godot's [input]; made as it runs: InputMap)");
			code.add("function gdActionKeys a");
			if (usesInputMap()) {
				code.add("  global gdImSet, gdImKeys");
				code.add("  if gdImSet[a] is true then return gdImKeys[a]");
			}
			for (Map.Entry<String, List<String>> e : actionKeys.entrySet()) {
				List<String> ks = new ArrayList<>();
				for (String k : e.getValue()) if (k.equals("mouse") || k.equals("mouse2") || keyKnown(k)) ks.add(k);
				if (!ks.isEmpty()) code.add("  if a is " + GodotDraft.quote(e.getKey()) + " then return " + GodotDraft.quote(String.join(",", ks)));
			}
			code.add("  return empty");
			code.add("end gdActionKeys");
		}
		if (String.join("\n", code).contains("gdMouseButton(")) {
			code.add("");
			code.add(mouse2 ? "-- The mouse's button: Godot's right one (2) is a click with the Control key down" : "-- The mouse's button, as Godot numbers it: the left one");
			code.add("function gdMouseButton");
			if (mouse2) code.add("  if the controlKey is down then return 2");
			code.add("  return 1");
			code.add("end gdMouseButton");
		}
		if (String.join("\n", code).contains("gdKeyName(") || usesInputMap()) {
			code.add("");
			code.add("-- A key by Godot's code (the KEY_ ones the scripts name), as the card names it");
			code.add("function gdKeyName code");
			for (Map.Entry<Long, String> e : keysNamed().entrySet()) code.add("  if code is " + e.getKey() + " then return " + GodotDraft.quote(e.getValue()));
			code.add("  return empty");
			code.add("end gdKeyName");
		}
		String sofar = String.join("\n", code);
		if (sofar.contains("function gdNGet") || sofar.contains("on gdNSet")) code.addAll(oneMembers());
		if (String.join("\n", code).contains("gdNAddChild")) {
			code.add("");
			code.add("-- A node made from a class made with new() entered the tree: its _enter_tree and _ready (GODOT-NODES-SPEC-ja.md §9.1)");
			code.add("on gdReadyOf o");
			code.add("  global gdObjects, gdStopped");
			code.add("  put gdObjects[o][\"@script\"] into gdC");
			for (String f : new String[] {"_enter_tree", "_ready"}) {
				Map<String, List<String>> by = new LinkedHashMap<>();
				for (Ci k : classes.values()) {
					if (!k.inst) continue;
					Fi fi = fnOf(k, f);
					if (fi != null && fi.method && fi.f.params.isEmpty()) by.computeIfAbsent(fi.handler, x -> new ArrayList<>()).add(k.prefix);
				}
				for (Map.Entry<String, List<String>> e : by.entrySet()) {
					code.add("  if " + isAny("gdC", e.getValue()) + " then");
					for (String l : guarded(e.getKey(), "o", false)) code.add("    " + l);
					code.add("  end if");
				}
			}
			code.add("end gdReadyOf");
		}
		StringBuilder b = new StringBuilder();
		b.append("-- The game's scripts made into HyperZebraTalk from Godot (GODOT-INTEROP-SPEC-ja.md §9.6).\n");
		b.append("-- \"-- [Godot] …\" lines could not be made (drawing, nodes, motion, files): the lines around them run.\n");
		b.append("-- gdErrors keeps the errors the game's handlers met, gdLog what they printed.\n\n");
		for (String l : code) b.append(l).append('\n');
		r.script = b.toString().stripTrailing();
	}

	private List<String> guarded(String handler, String args, boolean stop) { return guarded(handler, args, stop, functions.contains(handler)); }

	/** A handler called in a try: an error goes to gdErrors (stop: the handler is not called again) */
	private List<String> guarded(String handler, String args, boolean stop, boolean function) {
		List<String> l = new ArrayList<>();
		if (stop) l.add("if gdStopped[" + GodotDraft.quote(handler) + "] is empty then");
		String p = stop ? "  " : "";
		l.add(p + "try");
		l.add(p + "  " + (function ? "get " + handler + "(" + args + ")" : handler + (args.isEmpty() ? "" : " " + args)));
		l.add(p + "catch gdErr");
		if (stop) l.add(p + "  put true into gdStopped[" + GodotDraft.quote(handler) + "]");
		l.add(p + "  gdFailed " + GodotDraft.quote(handler) + ", gdErr");
		l.add(p + "end try");
		if (stop) l.add("end if");
		return l;
	}

	/** Constants that are not plain values: globals made in gdStart; plain ones are written where they are used */
	private void constants(Ci c, List<String> start, Set<String> globals) {
		for (Mi m : c.members.values()) {
			if (!m.isConst && !(m.isStatic && c.data)) continue;
			if (m.m.init == null) continue;
			if (preloaded(m.m.init) != null) { m.inline = ""; continue; }
			Fx fx = new Fx(c, null, "gdStart", false);
			try {
				X x = fx.ex(m.m.init);
				if (m.ty.equals("?")) m.ty = x.ty;
				if (m.isConst && plain(x.c)) { m.inline = x.c; r.statements++; r.made++; continue; }
			} catch (No n) { /* (made below, as a comment) */ }
			memberInit(fx, m, m.global);
			start.addAll(fx.lines);
			globals.addAll(fx.globals);
		}
	}

	/** A colour Godot writes as text (Color("68e1c1"), "#rgb", "#rrggbbaa", a name) as "r,g,b,a" from 0 to 1, or null */
	static String colorOf(String s) {
		String h = s.startsWith("#") ? s.substring(1) : s;
		int[] v;
		if (h.matches("[0-9a-fA-F]{3,4}")) {
			v = new int[4];
			for (int i = 0; i < 4; i++) v[i] = i < h.length() ? Integer.parseInt("" + h.charAt(i) + h.charAt(i), 16) : 255;
		} else if (h.matches("[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")) {
			v = new int[4];
			for (int i = 0; i < 4; i++) v[i] = 2 * i < h.length() ? Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16) : 255;
		} else {
			java.awt.Color named = switch (s.toLowerCase(Locale.ROOT)) {
				case "white" -> java.awt.Color.WHITE; case "black" -> java.awt.Color.BLACK; case "red" -> java.awt.Color.RED;
				case "green" -> java.awt.Color.GREEN; case "blue" -> java.awt.Color.BLUE; case "yellow" -> java.awt.Color.YELLOW;
				case "transparent" -> new java.awt.Color(255, 255, 255, 0);
				default -> null;
			};
			if (named == null) return null;
			v = new int[] {named.getRed(), named.getGreen(), named.getBlue(), named.getAlpha()};
		}
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < 4; i++) {
			if (i > 0) b.append(',');
			double f = Math.round(v[i] / 255.0 * 10000) / 10000.0;
			b.append(f == Math.rint(f) ? String.valueOf((long) f) : String.valueOf(f));
		}
		return b.toString();
	}

	private static boolean plain(String c) { return c.matches("-?\\d+(\\.\\d+)?|\"[^\"]*\"|true|false|empty|pi|\\(2 \\* pi\\)"); }

	private void memberInit(Fx fx, Mi m, String into) {
		r.statements++;
		if (m.m.init == null) { fx.lines.add("put " + zero(m.ty) + " into " + into); if (!into.contains("[")) fx.globals.add(into); r.made++; return; }
		try {
			fx.pre = new ArrayList<>();
			X x = fx.ex(m.m.init);
			if (m.ty.equals("?")) m.ty = x.ty;
			fx.lines.addAll(fx.pre);
			fx.lines.add("put " + val(x) + " into " + into);
			if (!into.contains("[")) fx.globals.add(into);
			r.made++;
		} catch (No n) {
			comment(fx.lines, top(m.owner), m.m.line, m.m.endLine, "");
		}
	}

	/** A value as it is put into a variable: empty for one only its type stands for (get_viewport(), a signal) */
	static String val(X x) { return x.c.isEmpty() ? "empty" : x.c; }

	private static String zero(String ty) {
		switch (ty) {
			case "int": case "float": return "0";
			case "bool": return "false";
			case "Vector2": return "\"0,0\"";
			case "Rect2": return "\"0,0,0,0\"";
			case "Aabb": return "\"0,0,0,0,0,0\"";
			case "Xf": return "\"1,0,0,1,0,0\"";
			case "Vector3": return "\"0,0,0\"";
			case "Bas3": return "\"1,0,0,0,1,0,0,0,1\"";
			case "Xf3": return "\"1,0,0,0,1,0,0,0,1,0,0,0\"";
			case "Dict": return "gdDict()";
			default: return "empty";
		}
	}

	private void comment(List<String> to, Ci c, int from, int until, String indent) {
		if (c == null || c.src == null) { to.add(indent + "-- [Godot] (line " + from + ")"); return; }
		for (int l = from; l <= until && l <= c.src.size(); l++) {
			String t = c.src.get(l - 1).strip();
			if (!t.isEmpty() && !t.startsWith("#")) to.add(indent + "-- [Godot] " + t);
		}
	}

	private static int count(List<GdParse.St> b) {
		int n = 0;
		if (b == null) return 0;
		for (GdParse.St s : b) {
			n++;
			n += count(s.body) + count(s.els);
			if (s.blocks != null) for (List<GdParse.St> x : s.blocks) n += count(x);
			if (s.branches != null) for (GdParse.Branch x : s.branches) n += count(x.body);
		}
		return n;
	}

	/** gdNew_X: a new object of a class, its members' first values, its _init */
	private List<String> constructor(Ci c) {
		Fi init = c.fns.get("_init");
		List<String> ps = new ArrayList<>();
		if (init != null) for (GdParse.Param p : init.f.params) ps.add(local(p.name));
		String h = c.newHandler;
		Fx fx = new Fx(c, null, h, true);
		if (c.inst) {
			// (a node made from the class: its value, kept among the ones stepped and drawn when the class has _process or _draw)
			fx.lines.add("put gdUiNew(" + GodotDraft.quote(nodeBase(c)) + ", " + GodotDraft.quote(c.prefix) + ") into gdSelf");
			if (fnOf(c, "_process") != null || fnOf(c, "_physics_process") != null || fnOf(c, "_draw") != null
				|| fnOf(c, "_input") != null || fnOf(c, "_unhandled_input") != null) fx.lines.add("gdLiveAdd gdSelf");
		} else fx.lines.add("put gdNew(" + GodotDraft.quote(c.prefix) + ") into gdSelf");
		fx.globals.add("gdObjects");
		List<Ci> chain = new ArrayList<>();
		for (Ci k = c; k != null; k = k.parent) chain.add(0, k);
		for (Ci k : chain)
			for (Mi m : k.members.values()) {
				if (m.isConst || m.isStatic) continue;
				memberInit(fx, m, "gdObjects[gdSelf][" + GodotDraft.quote(m.name) + "]");
			}
		if (init != null) fx.lines.add(init.handler + " gdSelf" + (ps.isEmpty() ? "" : ", " + String.join(", ", ps)));
		fx.lines.add("return gdSelf");
		List<String> out = new ArrayList<>();
		out.add("");
		out.add("function " + h + (ps.isEmpty() ? "" : " " + String.join(", ", ps)));
		if (!fx.globals.isEmpty()) out.add("  global " + String.join(", ", fx.globals));
		for (String l : fx.lines) out.add("  " + l);
		out.add("end " + h);
		return out;
	}

	private List<String> function(Ci c, GdParse.Fn f, String h, boolean method, boolean fn) {
		boolean selfCap = !method && captures.getOrDefault(f, List.of()).stream().anyMatch(k -> k[0].equals("gdSelf"));
		Fx fx = new Fx(c, f, h, method || selfCap);
		fx.function = fn;
		List<String> ps = new ArrayList<>();
		if (method) ps.add("gdSelf");
		for (GdParse.Param p : f.params) {
			String ty = p.type != null ? ty(p.type, c) : p.def != null ? guess(p.def, c) : "?";
			if (f.name.matches("_(unhandled_)?(key_)?input") && ty.equals("?")) ty = "Event";
			String n = fx.declare(p.name, ty);
			// (a parameter declared a Godot class: which node it is, its mesh's methods and the like, §13.2)
			if (p.type != null && p.type.matches("[A-Z][A-Za-z0-9]*") && classNamed(p.type, c) == null) fx.localTypes.put(p.name, p.type);
			ps.add(n);
		}
		for (String[] cap : captures.getOrDefault(f, List.of())) ps.add(cap[0].equals("gdSelf") ? "gdSelf" : fx.declare(cap[0], cap[1]));
		for (int i = 0; i < f.params.size(); i++) {
			GdParse.Param p = f.params.get(i);
			if (p.def == null) continue;
			try {
				fx.pre = new ArrayList<>();
				X d = fx.ex(p.def);
				fx.lines.addAll(fx.pre);
				fx.lines.add("if the paramCount < " + (i + 1 + (method ? 1 : 0)) + " then put " + d.c + " into " + ps.get(i + (method ? 1 : 0)));
			} catch (No n) { /* (no default) */ }
		}
		// (a Vector2i parameter has whole numbers in Godot: Rect2i.get_center() and the like are kept as Rect2's here)
		for (int i = 0; i < f.params.size(); i++)
			if ("Vector2i".equals(f.params.get(i).type)) {
				String n = ps.get(i + (method ? 1 : 0));
				fx.lines.add("put gdVInt(" + n + ") into " + n);
			}
		fx.mutated = mutated(f.body);
		fx.reassigned = reassigned(f.body);
		// (a function an await f() waits for: the handler to go on with when it ends, from gdAwaitK)
		fx.co = waited.contains(f.name) && awaits(f.body);
		if (fx.co) {
			fx.globals.add("gdAwaitK");
			fx.lines.add(0, "put empty into gdAwaitK");
			fx.lines.add(0, "put gdAwaitK into gdKc");
		}
		Fi me = null;
		for (Ci k : classes.values()) for (Fi x : k.fns.values()) if (x.f == f) me = x;
		if (me != null)
			for (int i : me.refs) {
				fx.copyBack.add("put " + ps.get(i + (method ? 1 : 0)) + " into gdRef" + (i + 1));
				fx.globals.add("gdRef" + (i + 1));
			}
		fx.block(f.body, 0);
		fx.lines = surfacePoints(fx.lines);
		fx.lines.addAll(fx.copyBack);
		if (fx.co) fx.lines.add("gdAwaitDone gdKc");
		List<String> out = new ArrayList<>();
		String head = (fn ? "function " : "on ") + h + (ps.isEmpty() ? "" : " " + String.join(", ", ps));
		out.add(head);
		Set<String> g = new TreeSet<>(fx.globals);
		if (!g.isEmpty()) out.add("  global " + String.join(", ", g));
		for (String l : fx.lines) out.add("  " + l);
		// (a function whose return line could not be made gives its type's empty value: an if must have true or false)
		if (fn) {
			String rt = f.ret == null ? "?" : ty(f.ret, c);
			out.add("  return " + (rt.equals("bool") ? "false" : num(rt) ? "0" : "empty"));
		}
		out.add("end " + h);
		// (the handlers of its rest after each await: gdResume calls them)
		for (Map.Entry<String, List<String>> k : fx.conts) {
			out.add("");
			out.add("on " + k.getKey() + " gdKv");
			if (!g.isEmpty()) out.add("  global " + String.join(", ", new TreeSet<>(fx.globals)));
			for (String l : k.getValue()) out.add("  " + l);
			out.add("end " + k.getKey());
		}
		return out;
	}

	/** Whether statements have an await (not in a lambda) */
	private static boolean awaits(List<GdParse.St> b) {
		boolean[] f = {false};
		walk(b, e -> { if (e.k.equals("await")) f[0] = true; });
		return f[0];
	}

	/** The locals a function changes through (x.y = …, x[k] = …, x.append(…)): they stay names of what they were taken from */
	private static Set<String> mutated(List<GdParse.St> b) {
		Set<String> s = new HashSet<>();
		mutated(b, s);
		return s;
	}

	/** The names a function puts a new value into (x = …, x += …) */
	private static Set<String> reassigned(List<GdParse.St> b) {
		Set<String> s = new HashSet<>();
		reassigned(b, s);
		return s;
	}

	/** The values a function's return statements give */
	private static void returns(List<GdParse.St> b, List<GdParse.E> out) {
		if (b == null) return;
		for (GdParse.St st : b) {
			if (st.k.equals("return")) out.add(st.e);
			returns(st.body, out); returns(st.els, out);
			if (st.blocks != null) for (List<GdParse.St> x : st.blocks) returns(x, out);
			if (st.branches != null) for (GdParse.Branch x : st.branches) returns(x.body, out);
		}
	}

	private static void reassigned(List<GdParse.St> b, Set<String> s) {
		if (b == null) return;
		for (GdParse.St st : b) {
			if (st.k.equals("assign") && st.t.k.equals("name")) s.add(st.t.s);
			reassigned(st.body, s); reassigned(st.els, s);
			if (st.blocks != null) for (List<GdParse.St> x : st.blocks) reassigned(x, s);
			if (st.branches != null) for (GdParse.Branch x : st.branches) reassigned(x.body, s);
		}
	}

	/**
	 * Whether a function only appends to its parameter: every use of the name is name.append(v) or name.push_back(v) as a
	 * statement, v without the name; no local or loop variable of that name, no lambda, no await. (Its value is then nothing
	 * the function sees: the caller can give it an empty one and append what comes back.)
	 */
	private static boolean appendOnly(GdParse.Fn f, String name) {
		int[] uses = {0, 0};
		boolean[] bad = {false};
		walk(f.body, e -> {
			if (e.k.equals("name") && name.equals(e.s)) uses[0]++;
			if (e.k.equals("lambda") || e.k.equals("await")) bad[0] = true;
		});
		appendStatements(f.body, name, uses, bad);
		return !bad[0] && uses[1] > 0 && uses[0] == uses[1];
	}

	private static void appendStatements(List<GdParse.St> b, String name, int[] uses, boolean[] bad) {
		if (b == null) return;
		for (GdParse.St st : b) {
			if (name.equals(st.name)) bad[0] = true;
			GdParse.E e = st.e;
			if (st.k.equals("expr") && e != null && e.k.equals("call") && e.a != null && e.a.k.equals("attr")
				&& (e.a.s.equals("append") || e.a.s.equals("push_back")) && e.a.a != null && e.a.a.k.equals("name") && name.equals(e.a.a.s)
				&& e.l != null && e.l.size() == 1) uses[1]++;
			appendStatements(st.body, name, uses, bad); appendStatements(st.els, name, uses, bad);
			if (st.blocks != null) for (List<GdParse.St> x : st.blocks) appendStatements(x, name, uses, bad);
			if (st.branches != null) for (GdParse.Branch x : st.branches) appendStatements(x.body, name, uses, bad);
		}
	}

	/** An array of numbers written out (gdArr(0, 7, 10)): its items ("0,7,10"); null for any other value */
	static String numberItems(String code) {
		java.util.regex.Matcher m = NUMBER_ARRAY.matcher(code);
		return m.matches() ? m.group(1).replace(" ", "") : null;
	}
	private static final java.util.regex.Pattern NUMBER_ARRAY = java.util.regex.Pattern.compile("gdArr\\((-?\\d+(?:\\.\\d+)?(?:, -?\\d+(?:\\.\\d+)?)*)\\)");

	private static final java.util.regex.Pattern ST_SET = java.util.regex.Pattern.compile("( *)gdStSet (\\w+), \"@c(n|uv|c)\", (.+)");
	private static final java.util.regex.Pattern ST_VERTEX = java.util.regex.Pattern.compile("( *)gdStVertex (\\w+), (.+)");

	/**
	 * A SurfaceTool's point and what is set just before it (set_normal, set_uv, set_color, add_vertex one after another, the
	 * same tool) made one call, gdStPoint: one line added to the tool's points instead of four lists and four calls. What is
	 * not set there is the tool's own. The values keep their order (normal, uv, colour, point).
	 */
	static List<String> surfacePoints(List<String> lines) {
		List<String> out = new ArrayList<>(lines.size());
		for (int i = 0; i < lines.size(); i++) {
			int j = i;
			String ind = null, st = null;
			Map<String, String> set = new HashMap<>();
			java.util.regex.Matcher m;
			while (j < lines.size() && (m = ST_SET.matcher(lines.get(j))).matches()) {
				if (ind == null) { ind = m.group(1); st = m.group(2); }
				else if (!ind.equals(m.group(1)) || !st.equals(m.group(2))) break;
				// (the same one set twice: its value keeps its place in the order only when it is set once)
				if (set.containsKey(m.group(3))) break;
				set.put(m.group(3), m.group(4));
				j++;
			}
			if (ind != null && j < lines.size() && (m = ST_VERTEX.matcher(lines.get(j))).matches() && m.group(1).equals(ind) && m.group(2).equals(st)
					&& inOrder(lines, i, j)) {
				String own = "gdObjects[" + st + "][\"@c";
				out.add(ind + "gdStPoint " + st + ", " + set.getOrDefault("n", own + "n\"]") + ", " + set.getOrDefault("uv", own + "uv\"]") + ", "
					+ set.getOrDefault("c", own + "c\"]") + ", " + m.group(3));
				i = j;
				continue;
			}
			out.add(lines.get(i));
		}
		return out;
	}
	/** The sets from..to-1 are normal, uv, colour in that order (any left out): their values are computed in the same order */
	private static boolean inOrder(List<String> lines, int from, int to) {
		int last = -1;
		for (int k = from; k < to; k++) {
			java.util.regex.Matcher m = ST_SET.matcher(lines.get(k));
			if (!m.matches()) return false;
			int at = List.of("n", "uv", "c").indexOf(m.group(3));
			if (at <= last) return false;
			last = at;
		}
		return true;
	}

	private static final Set<String> MUTATORS = Set.of("assign", "append", "push_back", "push_front", "append_array", "erase", "remove_at", "insert", "clear",
		"pop_back", "pop_front", "sort", "shuffle", "reverse", "resize", "fill", "merge");

	private static void mutated(List<GdParse.St> b, Set<String> s) {
		if (b == null) return;
		for (GdParse.St st : b) {
			if (st.k.equals("assign")) { GdParse.E t = st.t; if (t.k.equals("attr") || t.k.equals("index")) { GdParse.E r = root(t); if (r != null) s.add(r.s); } }
			if (st.e != null) mutatedIn(st.e, s);
			mutated(st.body, s); mutated(st.els, s);
			if (st.blocks != null) for (List<GdParse.St> x : st.blocks) mutated(x, s);
			if (st.branches != null) for (GdParse.Branch x : st.branches) mutated(x.body, s);
		}
	}

	private static void mutatedIn(GdParse.E e, Set<String> s) {
		if (e == null) return;
		if (e.k.equals("call") && e.a.k.equals("attr") && MUTATORS.contains(e.a.s)) { GdParse.E r = root(e.a.a); if (r != null) s.add(r.s); }
		mutatedIn(e.a, s); mutatedIn(e.b, s); mutatedIn(e.c, s);
		if (e.l != null) for (GdParse.E x : e.l) mutatedIn(x, s);
	}

	private static GdParse.E root(GdParse.E e) {
		while (e.k.equals("attr") || e.k.equals("index")) e = e.a;
		return e.k.equals("name") ? e : null;
	}

	// ------------------------------------------------------------------------------------------------ signals

	/** The connections the scripts make (x.signal.connect(f)): an emit calls them */
	private void connect() {
		for (Ci c : classes.values()) {
			List<GdParse.Fn> fs = new ArrayList<>(c.c.fns.values());
			if (c.c.outer == null) fs.addAll(c.c.lambdas.values());
			for (GdParse.Fn f : fs) walk(f.body, e -> {
				// (await f(): f's handler goes on with the waiter's at its end; await signal: the signal kept on its node)
				if (e.k.equals("await") && e.a != null) {
					if (e.a.k.equals("call") && e.a.a != null && (e.a.a.k.equals("name") || e.a.a.k.equals("attr"))) waited.add(e.a.a.s);
					else if (e.a.k.equals("name") || e.a.k.equals("attr")) {
						String sig = signalOf(c, e.a);
						if (sig != null && sigNode(sig) != null) liveSigs.add(sig);
					}
					return;
				}
				if (!e.k.equals("call") || !e.a.k.equals("attr") || !e.a.s.equals("connect") || e.l.isEmpty()) return;
				String sig = signalOf(c, e.a.a);
				if (sig == null) return;
				String[] target = targetOf(c, e.l.get(0));
				if (target == null) { if (sigNode(sig) != null) liveSigs.add(sig); return; }
				// (connected with flags, CONNECT_ONE_SHOT: on its node, where gdNConnect lets it go after the next emit)
				if (e.l.size() > 1 && sigNode(sig) != null) { liveSigs.add(sig); liveTargets.add(sig + "|" + target[0]); return; }
				List<String[]> l = connections.computeIfAbsent(sig, k -> new ArrayList<>());
				for (String[] t : l) if (t[0].equals(target[0])) return;
				l.add(target);
			});
		}
		// (the signals of the scripts on the cards' scenes' nodes their scenes connect: emitted on the node, where the card connects them, §9.6)
		for (CardScene cs : cards.values()) for (SFile sf : cs.files) for (GodotText.Section cn : sf.conns) {
			String from = cn.attr("from"), sg = cn.attr("signal");
			if (from == null || sg == null || sf.root == null) continue;
			Ci k = sceneScriptClass(nodeKey(sf.root, from));
			for (Ci p = k; p != null; p = p.parent) if (p.c.signals.containsKey(sg)) { if (sigNode(p.prefix + "|" + sg) != null) liveSigs.add(p.prefix + "|" + sg); break; }
		}
	}

	/** The members given one of the game's scripts (actor_script = load("res://unit_actor.gd")), nothing else: they keep that class */
	private void scriptMembers() {
		Map<Mi, Ci> given = new HashMap<>();
		Set<Mi> other = new HashSet<>();
		for (Ci c : classes.values()) {
			for (Mi m : c.members.values()) {
				if (m.m == null || m.m.init == null) continue;
				Ci k = preloaded(m.m.init);
				if (k != null) given.put(m, k); else other.add(m);
			}
			for (GdParse.Fn f : c.c.fns.values()) walkSt(f.body, st -> {
				if (!st.k.equals("assign") || st.t == null || st.e == null) return;
				GdParse.E t = st.t;
				String name = t.k.equals("name") ? t.s : t.k.equals("attr") && t.a.k.equals("self") ? t.s : null;
				if (name == null) return;
				Mi m = memberOf(c, name);
				if (m == null) return;
				Ci k = st.op.equals("=") ? preloaded(st.e) : null;
				if (k != null && (given.get(m) == null || given.get(m) == k)) given.put(m, k); else other.add(m);
			});
		}
		for (Map.Entry<Mi, Ci> e : given.entrySet()) if (!other.contains(e.getKey()) && e.getKey().inline == null) e.getKey().script = e.getValue();
	}

	/** The key of the one node a signal's class is on (an autoload's, a scene node's script), or null */
	private String sigNode(String sig) {
		Ci k = classByPrefix(sig.split("\\|")[0]);
		if (k == null || k.inst) return null;
		if (k.autoload != null) return "node:/root/" + k.autoload;
		String at = attachedPath(k);
		return at != null ? nodeKey(at, ".") : null;
	}

	private interface Visit { void at(GdParse.E e); }

	private static void walk(List<GdParse.St> b, Visit v) {
		if (b == null) return;
		for (GdParse.St s : b) {
			walkE(s.e, v); walkE(s.t, v);
			if (s.conds != null) for (GdParse.E x : s.conds) walkE(x, v);
			walk(s.body, v); walk(s.els, v);
			if (s.blocks != null) for (List<GdParse.St> x : s.blocks) walk(x, v);
			if (s.branches != null)
				for (GdParse.Branch x : s.branches) {
					for (GdParse.E p : x.pats) walkE(p, v);
					walkE(x.guard, v);
					walk(x.body, v);
				}
		}
	}

	private static void walkE(GdParse.E e, Visit v) {
		if (e == null) return;
		v.at(e);
		walkE(e.a, v); walkE(e.b, v); walkE(e.c, v);
		if (e.l != null) for (GdParse.E x : e.l) walkE(x, v);
	}

	/** "prefix|signal" of a signal an expression names (changed, Session.changed, self.changed, member.changed), or null */
	private Ci classByPrefix(String prefix) {
		for (Ci k : classes.values()) if (prefix.equals(k.prefix)) return k;
		return null;
	}

	private String signalOf(Ci at, GdParse.E e) {
		String name;
		Ci owner = null;
		if (e.k.equals("name")) { name = e.s; owner = at; }
		else if (e.k.equals("attr")) {
			name = e.s;
			GdParse.E o = e.a;
			if (o.k.equals("self")) owner = at;
			else if (o.k.equals("name")) {
				owner = classNamed(o.s, at);
				if (owner == null) {
					Mi m = memberOf(at, o.s);
					if (m != null && m.made != null) owner = m.made;
					else if (m != null && m.ty.matches("(Obj|One):.*")) owner = classes.get(m.ty.substring(4));
				}
			}
		} else return null;
		for (Ci k = owner; k != null; k = k.parent) if (k.c.signals.containsKey(name)) return k.prefix + "|" + name;
		// (an object whose class is not known: the one class that has such a signal)
		String found = null;
		for (Ci k : classes.values()) if (k.c.signals.containsKey(name)) { if (found != null) return null; found = k.prefix + "|" + name; }
		return found;
	}

	private Mi memberOf(Ci c, String name) {
		for (Ci k = c; k != null; k = k.parent) if (k.members.containsKey(name)) return k.members.get(name);
		return null;
	}

	private Fi fnOf(Ci c, String name) {
		for (Ci k = c; k != null; k = k.parent) if (k.fns.containsKey(name)) return k.fns.get(name);
		return null;
	}

	/** {handler, parameters} of what a connect calls: a function of the class or of an autoload, a lambda; null for others */
	private String[] targetOf(Ci at, GdParse.E e) {
		if (e.k.equals("call") && e.a.k.equals("attr") && e.a.s.equals("bind")) e = e.a.a;
		if (e.k.equals("name")) { Fi f = fnOf(at, e.s); if (f != null && !f.method) return new String[] {f.handler, String.valueOf(f.f.params.size())}; }
		if (e.k.equals("attr") && e.a.k.equals("self")) { Fi f = fnOf(at, e.s); if (f != null && !f.method) return new String[] {f.handler, String.valueOf(f.f.params.size())}; }
		if (e.k.equals("attr") && e.a.k.equals("name")) {
			Ci c = classNamed(e.a.s, at);
			if (c == null) { Mi m = memberOf(at, e.a.s); if (m != null && m.ty.startsWith("One:")) c = classes.get(m.ty.substring(4)); }
			Fi f = c == null ? null : fnOf(c, e.s);
			if (f != null && !f.method) return new String[] {f.handler, String.valueOf(f.f.params.size())};
		}
		if (e.k.equals("lambda") && lambdaHandlers.containsKey(e.lam)) return new String[] {lambdaHandlers.get(e.lam), String.valueOf(e.lam.params.size())};
		return null;
	}

	private List<String> signals() {
		List<String> out = new ArrayList<>();
		for (Map.Entry<String, List<String[]>> e : connections.entrySet()) {
			String[] k = e.getKey().split("\\|");
			String h = signalHandler(k[0], k[1]);
			out.add("");
			out.add("-- Godot: the signal " + k[1] + " of " + k[0] + " (what the scripts connected to it)");
			out.add("on " + h + " a1, a2, a3, a4");
			for (String[] t : e.getValue()) {
				int n = Integer.parseInt(t[1]);
				List<String> as = new ArrayList<>();
				for (int i = 1; i <= Math.min(4, n); i++) as.add("a" + i);
				for (String l : guarded(t[0], String.join(", ", as), false)) out.add("  " + l);
			}
			out.add("end " + h);
		}
		return out;
	}

	private final Map<String, String> signalHandlers = new HashMap<>();

	private String signalHandler(String prefix, String sig) {
		return signalHandlers.computeIfAbsent(prefix + "|" + sig, k -> unique("gdSignal_" + prefix + "_" + clean(sig)));
	}

	/** gdM_x: a method called on an object whose class was not known, sent to its class's handler; gdCall: a callable called */
	private List<String> dispatchers() {
		List<String> out = new ArrayList<>();
		if (!animMethods.isEmpty()) {
			out.add("");
			out.add("-- An animation's method track: its node's method by its name (the node's script's, or a node's own: queue_free, hide, show)");
			out.add("on gdAnimCall n, m, a1, a2, a3, a4");
			out.add("  global gdObjects, gdNodes, gdOnes");
			out.add("  put gdClassOf(n) into gdC");
			for (String m : animMethods) {
				List<String> body = new ArrayList<>();
				for (Ci k : classes.values()) {
					Fi fi = fnOf(k, m);
					if (fi == null || k.prefix == null) continue;
					List<String> as = new ArrayList<>();
					if (fi.method) as.add("n");
					for (int i = 1; i <= Math.min(4, fi.f.params.size()); i++) as.add("a" + i);
					// (a script made one object (its functions on its own node): only that node's animation calls them)
					String own = null;
					if (!fi.method) {
						String at = attachedPath(k);
						if (at != null) own = "gdNodes[" + GodotDraft.quote(GodotLogic.nodeKey(at, ".")) + "]";
						else if (nodeBase(k) != null && k.autoload == null) own = "gdOnes[" + GodotDraft.quote(k.prefix) + "]";
					}
					String call = fi.returns ? "get " + fi.handler + "(" + String.join(", ", as) + ")" : fi.handler + (as.isEmpty() ? "" : " " + String.join(", ", as));
					body.add("    if gdC is " + GodotDraft.quote(k.prefix) + " then");
					body.add(own == null ? "      " + call : "      if n is " + own + " then " + call);
					body.add("      exit gdAnimCall");
					body.add("    end if");
				}
				String own = switch (m) {
					case "queue_free", "free" -> "gdNFree n";
					case "hide" -> "gdNSet n, \"visible\", false";
					case "show" -> "gdNSet n, \"visible\", true";
					default -> null;
				};
				if (body.isEmpty() && own == null) continue;
				out.add("  if m is " + GodotDraft.quote(m) + " then");
				out.addAll(body);
				if (own != null) out.add("    " + own);
				out.add("    exit gdAnimCall");
				out.add("  end if");
			}
			out.add("end gdAnimCall");
		}
		for (Map.Entry<String, String> e : dispatchUsed.entrySet()) {
			out.add("");
			out.add("function " + e.getValue() + " gdSelf, a1, a2, a3, a4");
			out.add("  put gdClassOf(gdSelf) into gdC");
			for (Ci k : classes.values()) {
				if (!k.data && !k.inst) continue;
				Fi fi = fnOf(k, e.getKey());
				if (fi == null || !fi.method) continue;
				List<String> as = new ArrayList<>(List.of("gdSelf"));
				for (int i = 1; i <= Math.min(4, fi.f.params.size()); i++) as.add("a" + i);
				if (fi.returns) out.add("  if gdC is " + GodotDraft.quote(k.prefix) + " then return " + fi.handler + "(" + String.join(", ", as) + ")");
				else {
					out.add("  if gdC is " + GodotDraft.quote(k.prefix) + " then");
					out.add("    " + fi.handler + " " + String.join(", ", as));
					out.add("    return empty");
					out.add("  end if");
				}
			}
			out.add("  return empty");
			out.add("end " + e.getValue());
		}
		for (Map.Entry<String, String> e : staticUsed.entrySet()) {
			out.add("");
			out.add("function " + e.getValue() + " gdS, a1, a2, a3, a4");
			for (Ci k : classes.values()) {
				Fi fi = k.fns.get(e.getKey());
				if (fi == null || fi.method) continue;
				List<String> as = new ArrayList<>();
				for (int i = 1; i <= Math.min(4, fi.f.params.size()); i++) as.add("a" + i);
				if (fi.returns) out.add("  if gdS is " + GodotDraft.quote(k.key) + " then return " + fi.handler + "(" + String.join(", ", as) + ")");
				else {
					out.add("  if gdS is " + GodotDraft.quote(k.key) + " then");
					out.add("    " + fi.handler + (as.isEmpty() ? "" : " " + String.join(", ", as)));
					out.add("    return empty");
					out.add("  end if");
				}
			}
			out.add("  return empty");
			out.add("end " + e.getValue());
		}
		if (!resumes.isEmpty()) {
			out.add("");
			out.add("-- A function's rest after an await: its handler with the locals it had (none when its object is freed)");
			out.add("on gdResume k");
			out.add("  if k is not an array then exit gdResume");
			out.add("  if k[\"o\"] is not empty then");
			out.add("    if not gdNValid(k[\"o\"]) then exit gdResume");
			out.add("  end if");
			out.add("  put k[\"h\"] into h");
			for (String h : resumes) {
				out.add("  if h is " + GodotDraft.quote(h) + " then");
				out.add("    " + h + " k");
				out.add("    exit gdResume");
				out.add("  end if");
			}
			out.add("end gdResume");
		}
		if (callUsed && !callables.isEmpty()) {
			out.add("");
			out.add("-- A callable (a handler's name) called: Godot's call()");
			out.add("function gdCall c, a1, a2, a3, a4");
			if (bindUsed) out.add("  if c is an array then return gdCallBound(c, the paramCount - 1, a1, a2, a3, a4)");
			for (String h : callables) {
				Integer n = paramsOf.get(h);
				if (methodCallables.contains(h)) n = (n == null ? 0 : n) + 1;
				List<String> as = new ArrayList<>();
				for (int i = 1; i <= Math.min(4, n == null ? 0 : n); i++) as.add("a" + i);
				if (functions.contains(h)) out.add("  if c is " + GodotDraft.quote(h) + " then return " + h + "(" + String.join(", ", as) + ")");
				else {
					out.add("  if c is " + GodotDraft.quote(h) + " then");
					out.add("    " + h + (as.isEmpty() ? "" : " " + String.join(", ", as)));
					out.add("    return empty");
					out.add("  end if");
				}
			}
			out.add("  return empty");
			out.add("end gdCall");
		}
		return out;
	}

	private boolean callUsed, bindUsed, quitUsed, goUsed, live3D;

	/** Whether the code makes a node of the class (gdUiNew("Timer"), gdUiNew("Area2D", "player")) */
	private static boolean news(String code, String cls) { return code.contains("gdUiNew(\"" + cls + "\")") || code.contains("gdUiNew(\"" + cls + "\", "); }

	/** "v is "a" or v is "b"" */
	private static String isAny(String v, List<String> xs) {
		List<String> l = new ArrayList<>();
		for (String x : xs) l.add(v + " is " + GodotDraft.quote(x));
		return String.join(" or ", l);
	}

	private final Map<String, String> dispatchUsed = new java.util.TreeMap<>();
	/** gdS_x: a script's function called on a script kept in a table, by the function's name */
	private final Map<String, String> staticUsed = new java.util.TreeMap<>();
	private final Map<String, Integer> paramsOf = new HashMap<>();
	private final Set<String> functions = new HashSet<>();

	/** gdFrame (each step of a card): the keys pressed to the input handlers, then _process and _physics_process */
	private List<String> frame(List<Ci> all) {
		List<String> out = new ArrayList<>();
		// (the classes made with new() step and draw each node made: gdLiveStep, gdLiveDraw, GODOT-NODES-SPEC-ja.md §9.1)
		List<Ci> ones = new ArrayList<>();
		for (Ci c : all) if (!c.inst) ones.add(c);
		Map<String, List<String>> liveSteps = new LinkedHashMap<>(), liveDraws = new LinkedHashMap<>();
		boolean live = false;
		for (Ci k : classes.values()) {
			if (!k.inst) continue;
			for (String f : new String[] {"_physics_process", "_process"}) {
				Fi fi = fnOf(k, f);
				if (fi != null && fi.method && fi.f.params.size() == 1) liveSteps.computeIfAbsent(fi.handler, x -> new ArrayList<>()).add(k.prefix);
			}
			Fi d = fnOf(k, "_draw");
			if (d != null && d.method && d.f.params.isEmpty()) liveDraws.computeIfAbsent(d.handler, x -> new ArrayList<>()).add(k.prefix);
			if (fnOf(k, "_process") != null || fnOf(k, "_physics_process") != null || d != null || fnOf(k, "_input") != null || fnOf(k, "_unhandled_input") != null) live = true;
		}
		List<String> input = new ArrayList<>(), steps = new ArrayList<>();
		for (Ci c : ones)
			for (String f : new String[] {"_input", "_unhandled_input", "_unhandled_key_input"}) {
				Fi fi = c.fns.get(f);
				if (fi != null && fi.f.params.size() == 1) input.add(fi.handler);
			}
		for (Ci c : ones)
			for (String f : new String[] {"_process", "_physics_process"}) {
				Fi fi = c.fns.get(f);
				if (fi != null) steps.add(fi.handler);
			}
		// what the nodes draw (_draw), in their order: drawn again after a step that asked for it (queue_redraw)
		List<String> draws = new ArrayList<>();
		// (each node's drawing in its own pool: the node that draws, or "-" for a class not a node)
		Map<String, String> drawOwner = new LinkedHashMap<>();
		for (Ci c : ones) {
			Fi fi = c.fns.get("_draw");
			if (fi == null || !fi.f.params.isEmpty()) continue;
			draws.add(fi.handler);
			String at = attachedPath(c);
			drawOwner.put(fi.handler, at != null ? GodotDraft.quote(GodotLogic.nodeKey(at, ".")) : nodeBase(c) != null && c.autoload == null ? "gdOnes[" + GodotDraft.quote(c.prefix) + "]" : "\"-\"");
		}
		r.draws = !draws.isEmpty() || !liveDraws.isEmpty() || r.drawSigs;
		// what the nodes are told (_notification): HyperZebra going to the back or coming back (the suspended)
		List<String> notes = new ArrayList<>();
		for (Ci c : ones) { Fi fi = c.fns.get("_notification"); if (fi != null && fi.f.params.size() == 1) notes.add(fi.handler); }
		if (input.isEmpty() && steps.isEmpty() && draws.isEmpty() && notes.isEmpty() && !r.ui && !live && !r.phys && !r.areas3D && !r.timers && !goUsed) return out;
		r.frame = true;
		// the keys the input handlers look at: KEY_… and the keys of the actions they name
		for (Ci c : ones)
			for (String f : new String[] {"_input", "_unhandled_input", "_unhandled_key_input"}) {
				Fi fi = c.fns.get(f);
				if (fi == null) continue;
				walk(fi.f.body, e -> {
					if (e.k.equals("name") && e.s.startsWith("KEY_") && GodotLogicHelpers.constant(e.s) != null) inputKey(GodotProjectImport.keyName(Long.parseLong(GodotLogicHelpers.constant(e.s))));
					if (e.k.equals("call") && e.a.k.equals("attr") && e.a.s.startsWith("is_action") && !e.l.isEmpty() && e.l.get(0).k.equals("str"))
						for (String k : actionKeys.getOrDefault(e.l.get(0).s, List.of())) { if (k.startsWith("mouse")) r.mouse = true; else inputKey(k); }
					if (e.k.equals("name") && e.s.equals("InputEventMouseButton")) r.mouse = true;
				});
			}
		// (actions made as the game runs: any of the keys the scripts name may be one's)
		if (!input.isEmpty() && usesInputMap()) for (String k : keysNamed().values()) inputKey(k);
		out.add("");
		out.add("-- ============ Each step of a card (stepFrame): the keys pressed, _process, _physics_process");
		out.add("on gdFrame dt");
		out.add("  global gdStopped" + (!r.draws ? "" : ", gdDrawWanted"));
		// (a scene changed in the last step: its card now)
		if (goUsed) out.add("  gdGoNow");
		// (the step's time: move_and_slide moves by it)
		if (r.bodies || stepTime) { out.add("  global gdDt"); out.add("  put dt into gdDt"); }
		if (!notes.isEmpty()) out.add("  gdFocus");
		if (!input.isEmpty() && !inputKeys.isEmpty()) out.add("  gdKeys");
		for (String s : steps) for (String l : guarded(s, "dt", true)) out.add("  " + l);
		if (live) out.add("  gdLiveStep dt");
		// (the bodies moved, then what entered the areas and left the screen told, as Godot's physics step: §9.6)
		if (r.phys) out.add("  gdPhys2DStep dt");
		if (r.areas3D) out.add("  gd3AreaStep");
		// (the timers, then the tweens after the steps, as Godot's: GODOT-NODES-SPEC-ja.md §9.4)
		if (r.timers) out.add("  gdTimerStep dt");
		if (r.tweens) out.add("  gdTweenStep dt");
		if (r.anims) out.add("  gdAnimStep dt");
		if (r.particles) out.add("  gdPartStep dt");
		// (the camera's view first: what is drawn, the parts and the sprites placed by it in this frame)
		if (r.camera) out.add("  gdCamStep");
		if (r.draws) out.add("  if gdDrawWanted is true then gdDrawAll");
		// (the nodes the scripts made: the pointer over the buttons, Return, the changes drawn, GODOT-NODES-SPEC-ja.md §7)
		// (the AnimatedSprite2D nodes playing go on through their frames, GODOT-NODES-SPEC-ja.md §9.2)
		if (r.sprites) out.add("  gdSpriteStep dt");
		if (r.ui) out.add("  gdUiFrame");
		out.add("end gdFrame");
		if (!notes.isEmpty()) {
			out.add("");
			out.add("-- Godot's NOTIFICATION_APPLICATION_FOCUS_OUT and _IN to _notification when HyperZebra goes to the back or comes back");
			out.add("on gdFocus");
			out.add("  global gdWasSuspended");
			out.add("  put the suspended into s");
			out.add("  if s is gdWasSuspended then exit gdFocus");
			out.add("  put s into gdWasSuspended");
			out.add("  if s then gdNotify 2017 else gdNotify 2016");
			out.add("end gdFocus");
			out.add("");
			out.add("on gdNotify what");
			out.add("  global gdStopped");
			for (String h : notes) for (String l : guarded(h, "what", false)) out.add("  " + l);
			out.add("end gdNotify");
			out.add("");
			out.add("-- The stack closed: Godot's NOTIFICATION_WM_CLOSE_REQUEST to _notification (not again when the game itself quit)");
			out.add("on closeStack");
			out.add("  global gdQuitting");
			out.add("  if gdQuitting is not true then");
			out.add("    put true into gdQuitting");
			out.add("    gdNotify 1006");
			out.add("  end if");
			out.add("  pass closeStack");
			out.add("end closeStack");
		}
		if (goUsed) {
			out.add("");
			out.add("-- get_tree().change_scene_to_file(), change_scene_to_packed(): the scene's card, gone to as the next step begins;");
			out.add("-- reload_current_scene() (\".\"): the card closed and opened again then");
			out.add("on gdGoScene p");
			out.add("  global gdGoTo");
			out.add("  if p is \".\" then put p into c");
			out.add("  else put gdSceneCard(p) into c");
			out.add("  if c is not empty then put c into gdGoTo");
			out.add("end gdGoScene");
			out.add("");
			out.add("function gdSceneCard p");
			for (Map.Entry<String, String> e : cardNames.entrySet()) out.add("  if p is " + GodotDraft.quote(e.getKey()) + " then return " + GodotDraft.quote(e.getValue()));
			out.add("  return empty");
			out.add("end gdSceneCard");
			out.add("");
			out.add("on gdGoNow");
			out.add("  global gdGoTo");
			out.add("  if gdGoTo is empty then exit gdGoNow");
			out.add("  put gdGoTo into c");
			out.add("  put empty into gdGoTo");
			out.add("  if c is \".\" then");
			out.add("    -- (the card stays: the parts made of the nodes go now, as they would with the card left)");
			if (r.ui) out.add("    gdUiDropAll");
			out.add("    send \"closeCard\" to this card");
			out.add("    send \"openCard\" to this card");
			out.add("  else");
			out.add("    go card c");
			out.add("  end if");
			out.add("end gdGoNow");
		}
		if (quitUsed) {
			out.add("");
			out.add("-- get_tree().quit(): the stack's Quit (HyperZebra goes back to the launcher, as for HyperCard's Quit from a stack)");
			out.add("on gdQuit");
			out.add("  global gdQuitting");
			out.add("  if gdQuitting is true then exit gdQuit");
			out.add("  put true into gdQuitting");
			out.add("  doMenu \"Quit HyperCard\"");
			out.add("  exit to top");
			out.add("end gdQuit");
		}
		if (r.draws) {
			out.add("");
			out.add("-- What the nodes draw (_draw): the card's spawned shapes and fields, used again at each drawing");
			out.add("-- (a drawing waits as long as the last one took: the steps keep at least half the time)");
			out.add("on gdDrawAll");
			out.add("  global gdStopped, gdDrawWanted, gdDrawNext, gdOnes");
			out.add("  if the milliseconds < gdDrawNext then exit gdDrawAll");
			out.add("  put the milliseconds into t");
			out.add("  put false into gdDrawWanted");
			for (String d : draws) {
				out.add("  gdDrawUse " + drawOwner.get(d));
				for (String l : guarded(d, "", true)) out.add("  " + l);
				out.add("  gdDrawEnd");
			}
			if (!liveDraws.isEmpty()) out.add("  gdLiveDraw");
			if (r.drawSigs) out.add("  gdDrawSignals");
			out.add("  put 2 * the milliseconds - t into gdDrawNext");
			out.add("end gdDrawAll");
			out.add("");
			out.add("-- One node's drawing (its parts made again in the drawing order: GODOT-NODES-SPEC-ja.md §7.2)");
			out.add("on gdDrawCall o");
			out.add("  global gdStopped, gdOnes");
			for (String d : draws) {
				out.add("  if o is " + drawOwner.get(d) + " then");
				for (String l : guarded(d, "", true)) out.add("    " + l);
				out.add("  end if");
			}
			if (!liveDraws.isEmpty()) {
				out.add("  global gdObjects");
				out.add("  if char 1 of o is \"@\" then");
				out.add("    put gdObjects[o][\"@script\"] into gdC");
				for (Map.Entry<String, List<String>> e : liveDraws.entrySet())
					out.add("    if " + isAny("gdC", e.getValue()) + " then " + e.getKey() + " o");
				out.add("  end if");
			}
			if (r.drawSigs) {
				out.add("  global gdDrawSigs");
				out.add("  if (return & gdDrawSigs) contains (return & o & return) then gdNEmit o, \"draw\"");
			}
			out.add("end gdDrawCall");
		}
		if (live) {
			out.add("");
			out.add("-- The nodes made from the classes made with new(): each in the tree steps (_physics_process, _process)");
			out.add("on gdLiveStep dt");
			out.add("  global gdLive, gdLiveNew, gdObjects, gdStopped");
			out.add("  put gdLive & gdLiveNew into list");
			out.add("  put empty into gdLiveNew");
			out.add("  put empty into keep");
			out.add("  repeat for each line o in list");
			out.add("    if gdObjects[o][\"@class\"] is empty then next repeat");
			out.add("    put o & return after keep");
			if (!liveSteps.isEmpty()) {
				out.add("    if gdObjects[o][\"@noprocess\"] is true then next repeat");
				out.add("    if not gdNInTree(o) then next repeat");
				out.add("    put gdObjects[o][\"@script\"] into gdC");
				for (Map.Entry<String, List<String>> e : liveSteps.entrySet()) {
					out.add("    if " + isAny("gdC", e.getValue()) + " then");
					for (String l : guarded(e.getKey(), "o, dt", true)) out.add("      " + l);
					out.add("    end if");
				}
			}
			out.add("  end repeat");
			out.add("  put keep & gdLiveNew into gdLive");
			out.add("  put empty into gdLiveNew");
			out.add("end gdLiveStep");
		}
		if (!liveDraws.isEmpty()) {
			out.add("");
			out.add("-- What each node made from a class made with new() draws (its own pool, where the node is)");
			out.add("on gdLiveDraw");
			out.add("  global gdLive, gdLiveNew, gdObjects, gdStopped");
			out.add("  put gdLive & gdLiveNew into list");
			out.add("  repeat for each line o in list");
			out.add("    if gdObjects[o][\"@class\"] is empty then next repeat");
			out.add("    put gdObjects[o][\"@script\"] into gdC");
			for (Map.Entry<String, List<String>> e : liveDraws.entrySet()) {
				out.add("    if " + isAny("gdC", e.getValue()) + " then");
				out.add("      gdDrawUse o");
				out.add("      if gdNInTree(o) and gdNVisibleInTree(o) then");
				for (String l : guarded(e.getKey(), "o", true)) out.add("        " + l);
				out.add("      end if");
				out.add("      gdDrawEnd");
				out.add("    end if");
			}
			out.add("  end repeat");
			out.add("end gdLiveDraw");
		}
		if (!input.isEmpty()) {
			if (!inputKeys.isEmpty()) {
				out.add("");
				out.add("on gdKeys");
				for (Map.Entry<String, Long> k : inputKeys.entrySet())
					out.add("  if keyPressed(" + GodotDraft.quote(k.getKey()) + ") then gdKey " + k.getValue() + ", " + GodotDraft.quote(k.getKey()));
				out.add("end gdKeys");
				out.add("");
				out.add("-- A key pressed, as Godot's InputEventKey");
				out.add("on gdKey code, k");
				out.add("  put \"key\" into e[\"kind\"]");
				out.add("  put code into e[\"keycode\"]");
				out.add("  put code into e[\"physical_keycode\"]");
				out.add("  put code into e[\"key_label\"]");
				out.add("  put true into e[\"pressed\"]");
				out.add("  put false into e[\"echo\"]");
				out.add("  put k into e[\"key\"]");
				out.add("  gdInput e");
				out.add("end gdKey");
			}
			if (r.mouse) {
			out.add("");
			out.add("-- A click on the card, as Godot's InputEventMouseButton");
			out.add("on gdMouse down");
			out.add("  put \"mousebutton\" into e[\"kind\"]");
			out.add("  global gdMouseNow");
			out.add("  if down then put gdMouseButton() into gdMouseNow");
			out.add("  put gdMouseNow into e[\"button_index\"]");
			out.add("  put down into e[\"pressed\"]");
			out.add("  put false into e[\"echo\"]");
			out.add("  put the clickLoc into e[\"position\"]");
			out.add("  put the clickLoc into e[\"global_position\"]");
			out.add("  gdInput e");
			out.add("end gdMouse");
			}
			out.add("");
			out.add("on gdInput e");
			for (String h : input) for (String l : guarded(h, "e", false)) out.add("  " + l);
			out.add("end gdInput");
		}
		return out;
	}

	// ================================================================================================ a function's lines

	/** What one function is made with */
	private final class Fx {
		final Ci c; final GdParse.Fn f; final boolean self;
		/** The handler being made: the function's (base), or a handler of its rest after an await */
		String handler;
		final String base;
		boolean function;
		List<String> lines = new ArrayList<>();
		/** await (GODOT-NODES-SPEC-ja.md §9.4): the handlers the function's rest runs in after each await {name, lines}; the line that
		 *  ends the block being made (its after-handler called, null: the function's end); the loops around (an await in one is not cut);
		 *  whether an await f() waits for this function (its waiter in gdKc, called at its end) */
		final List<Map.Entry<String, List<String>>> conts = new ArrayList<>();
		String after;
		int loops, kn;
		boolean co;
		final Set<String> globals = new TreeSet<>();
		final List<Map<String, Local>> scopes = new ArrayList<>();
		final Set<String> localNames = new HashSet<>();
		/** The locals whose declarations are not made (left as comments); the statements not made so far */
		final Set<String> unmade = new HashSet<>();
		int unmadeLines;
		List<String> pre = new ArrayList<>();
		/** The last place container() made in a value not known indexed by a number: {when the first place is the one, as
		 *  an array's element, as a dictionary's}; or a value not known's x or y: {…, a vector's item, an object's member}
		 *  (the assignment puts it in the one the value is when it runs) */
		String[] either;
		Set<String> mutated = Set.of(), reassigned = Set.of();
		/** Lines that give the changed array parameters back to the caller (before each exit) */
		final List<String> copyBack = new ArrayList<>();
		int temps, depth;

		Fx(Ci c, GdParse.Fn f, String handler, boolean self) {
			this.c = c; this.f = f; this.handler = handler; this.base = handler; this.self = self;
			scopes.add(new HashMap<>());
			if (self) localNames.add("gdself");
			localNames.add("gdkv");
			localNames.add("gdkc");
		}

		String declare(String name, String ty) { return declare(name, ty, null); }

		/** A local of the function (alias: the container it stands for) */
		String declare(String name, String ty, String alias) {
			if (alias != null) { scopes.get(scopes.size() - 1).put(name, new Local(alias, ty, true)); return alias; }
			for (Map<String, Local> s : scopes) { Local l = s.get(name); if (l != null && !l.alias) { scopes.get(scopes.size() - 1).put(name, new Local(l.hz, ty, false)); return l.hz; } }
			String b = local(name), n = b;
			for (int i = 2; localNames.contains(n.toLowerCase(Locale.ROOT)) || usedNames.contains(n.toLowerCase(Locale.ROOT)); i++) n = b + "_" + i;
			localNames.add(n.toLowerCase(Locale.ROOT));
			scopes.get(scopes.size() - 1).put(name, new Local(n, ty, false));
			return n;
		}

		Local find(String name) {
			for (int i = scopes.size() - 1; i >= 0; i--) { Local l = scopes.get(i).get(name); if (l != null) return l; }
			return null;
		}

		String temp() {
			String t;
			do t = "gdT" + (++temps); while (localNames.contains(t.toLowerCase(Locale.ROOT)));
			localNames.add(t.toLowerCase(Locale.ROOT));
			return t;
		}

		void emit(int ind, String l) { lines.add("  ".repeat(ind) + l); }

		// -------------------------------------------------------------------------------------------- statements

		void block(List<GdParse.St> b, int ind) {
			scopes.add(new HashMap<>());
			stmts(b, 0, ind);
			scopes.remove(scopes.size() - 1);
		}

		/** Statements from the from'th: an await (or an if or match with one in it) cuts them, and the rest goes to a handler of its own */
		void stmts(List<GdParse.St> b, int from, int ind) {
			for (int i = from; i < b.size(); i++) {
				GdParse.St s = b.get(i);
				if (loops == 0 && copyBack.isEmpty() && splits(s) && split(b, i, ind)) return;
				statement(s, ind);
			}
		}

		/** Whether a statement waits: an await of a timer, a frame, a signal or a function that waits; an if or match with one */
		boolean splits(GdParse.St s) {
			if (s.k.equals("expr") && s.e != null && s.e.k.equals("await") && s.e.a != null) {
				GdParse.E a = s.e.a;
				if (a.k.equals("call")) return a.a != null && (a.a.k.equals("name") || a.a.k.equals("attr")) && waited.contains(a.a.s);
				return a.k.equals("attr") || a.k.equals("name");
			}
			if (s.k.equals("if")) {
				for (List<GdParse.St> x : s.blocks) if (anySplit(x)) return true;
				return anySplit(s.els);
			}
			if (s.k.equals("match")) for (GdParse.Branch x : s.branches) if (anySplit(x.body)) return true;
			return false;
		}

		boolean anySplit(List<GdParse.St> b) {
			if (b == null) return false;
			for (GdParse.St s : b) if (splits(s)) return true;
			return false;
		}

		/** The line that ends the function's rest: the after-handler of the if it is in, else the waiter of an await f() told */
		String endCall() { return after != null ? after : co ? "gdAwaitDone gdKc" : null; }

		String exitLine() { return function ? "return empty" : "exit " + handler; }

		/** The locals the rest is given (their values now) */
		List<String> live() {
			Set<String> v = new LinkedHashSet<>();
			if (self) v.add("gdSelf");
			for (Map<String, Local> m : scopes) for (Local l : m.values()) if (!l.alias) v.add(l.hz);
			if (co) v.add("gdKc");
			return new ArrayList<>(v);
		}

		String kMake(String h, List<String> vs) {
			return "gdKMake(" + GodotDraft.quote(h) + ", " + (self ? "gdSelf" : "empty") + (vs.isEmpty() ? "" : ", " + String.join(", ", vs)) + ")";
		}

		/** The statements from b's i'th cut at it (an await, or an if or match with one): false when it cannot be */
		boolean split(List<GdParse.St> b, int i, int ind) {
			GdParse.St s = b.get(i);
			List<GdParse.St> rest = b.subList(i + 1, b.size());
			String name = base + "_await" + (++kn);
			if (s.k.equals("expr")) {
				pre = new ArrayList<>();
				int was = temps;
				String wait;
				try { wait = awaitOn(s.e.a); }
				catch (No n) { pre = new ArrayList<>(); temps = was; return false; }
				r.statements++; r.made++;
				List<String> vs = live();
				String k = kMake(name, vs);
				flush(ind);
				if (wait.startsWith("call:")) {
					// (a function that waits: told by gdAwaitK which handler goes on when it ends; at once if it did not wait)
					globals.add("gdAwaitK");
					emit(ind, "put " + k + " into gdAwaitK");
					emit(ind, wait.substring(5));
					emit(ind, "gdAwaitCalled");
				} else emit(ind, wait + k);
				emit(ind, exitLine());
				contHandler(name, vs, rest, endCall());
				return true;
			}
			// (an if or a match with an await: its branches end by calling the handler of the rest after it)
			List<String> vs = live();
			String call = rest.isEmpty() ? endCall() : name + " " + kMake(name, vs);
			String outer = after;
			after = call;
			statement(s, ind);
			after = outer;
			if (call != null) { emit(ind, call); emit(ind, exitLine()); }
			if (!rest.isEmpty()) contHandler(name, vs, rest, endCall());
			return true;
		}

		/** A handler the rest of the function runs in: its locals from gdKv, then the rest, then end (when it is not null) */
		void contHandler(String name, List<String> vs, List<GdParse.St> rest, String end) {
			List<String> keepLines = lines;
			String keepH = handler, keepAfter = after;
			boolean keepF = function;
			lines = new ArrayList<>();
			handler = name;
			function = false;
			after = end;
			for (int j = 0; j < vs.size(); j++) emit(0, "put gdKv[" + (j + 1) + "] into " + vs.get(j));
			stmts(rest, 0, 0);
			if (end != null) emit(0, end);
			conts.add(Map.entry(name, lines));
			lines = keepLines;
			handler = keepH;
			after = keepAfter;
			function = keepF;
			resumes.add(name);
		}

		/** What an await waits on: "gdAwaitTime t, " or "gdAwaitSig node, signal, " (the rest's handler after it), or "call:" and
		 *  the call of a function that waits */
		String awaitOn(GdParse.E e) {
			if (e.k.equals("call")) {
				String cmd = command(e);
				if (cmd.isEmpty()) throw new No("await of a call not made");
				return "call:" + cmd;
			}
			// get_tree().create_timer(t).timeout
			if (e.k.equals("attr") && e.s.equals("timeout") && e.a.k.equals("call") && e.a.a.k.equals("attr") && e.a.a.s.equals("create_timer") && !e.a.l.isEmpty())
				return "gdAwaitTime " + ex(e.a.l.get(0)).c + ", ";
			// the next frame
			if (e.k.equals("attr") && (e.s.equals("process_frame") || e.s.equals("physics_frame")) && e.a.k.equals("call") && e.a.a.is("name", "get_tree"))
				return "gdAwaitTime 0, ";
			if (e.k.equals("attr") && (e.s.equals("frame_post_draw") || e.s.equals("frame_pre_draw")) && e.a.is("name", "RenderingServer"))
				return "gdAwaitTime 0, ";
			// a signal of the scripts: kept on its node (an object's made with new(), the node an autoload's or a scene's script is on)
			String sig = signalOf(c, e);
			if (sig != null) {
				String[] sp = sig.split("\\|");
				Ci sk = classByPrefix(sp[0]);
				if (sk != null && sk.inst) {
					X on = e.k.equals("attr") && !e.a.k.equals("self") ? ex(e.a) : selfNode();
					return "gdAwaitSig " + on.c + ", " + GodotDraft.quote(sp[1]) + ", ";
				}
				if (liveSigs.contains(sig) && sigNode(sig) != null) return "gdAwaitSig " + keyRef(sigNode(sig), "Node").c + ", " + GodotDraft.quote(sp[1]) + ", ";
				throw new No("await of a signal");
			}
			// a tween's finished, a timer's timeout
			if (e.k.equals("attr")) {
				X ox = ex(e.a);
				boolean ok = ox.ty.equals("Tween") && (e.s.equals("finished") || e.s.equals("loop_finished") || e.s.equals("step_finished"))
					|| ox.ty.equals("SceneTreeTimer") && e.s.equals("timeout")
					|| nodeish(ox.ty) && e.s.equals("timeout") && "Timer".equals(godotClass(e.a, 0));
				if (ok) return "gdAwaitSig " + ox.c + ", " + GodotDraft.quote(e.s) + ", ";
				throw new No("await of " + e.s);
			}
			throw new No("await");
		}

		void statement(GdParse.St s, int ind) {
			r.statements++;
			int mark = lines.size(), madeMark = r.made;
			int was = temps;
			pre = new ArrayList<>();
			try {
				switch (s.k) {
					case "bad": throw new No(s.op);
					case "pass": break;
					case "seq": r.statements--; for (GdParse.St x : s.body) statement(x, ind); break;
					case "break": emit(ind, "exit repeat"); break;
					case "continue": emit(ind, "next repeat"); break;
					case "return": {
						if (s.e == null) {
							for (String l : copyBack) emit(ind, l);
							if (co) emit(ind, "gdAwaitDone gdKc");
							emit(ind, function ? "return empty" : "exit " + handler);
							break;
						}
						X x = ex(s.e);
						flush(ind);
						for (String l : copyBack) emit(ind, l);
						if (co) emit(ind, "gdAwaitDone gdKc");
						emit(ind, function ? "return " + x.c : x.calls ? "get " + x.c : "exit " + handler);
						if (!function && x.calls) emit(ind, "exit " + handler);
						break;
					}
					case "var": case "const": var(s, ind); break;
					case "assign": assign(s, ind); break;
					case "expr": expr(s.e, ind); break;
					case "if": ifs(s, ind); break;
					case "for": loops++; try { fors(s, ind); } finally { loops--; } break;
					case "while": loops++; try { whiles(s, ind); } finally { loops--; } break;
					case "match": match(s, ind); break;
					default: throw new No("statement " + s.k);
				}
				if (!s.k.equals("seq")) r.made++;
			} catch (No n) {
				r.why.merge(String.valueOf(n.getMessage()), 1, Integer::sum);
				unmadeLines++;
				r.made = madeMark; // (the lines made in it are comments too)
				if ((s.k.equals("var") || s.k.equals("const")) && s.name != null && find(s.name) == null) unmade.add(s.name);
				while (lines.size() > mark) lines.remove(lines.size() - 1);
				temps = was;
				comment(lines, c.src != null ? c : top(c), s.line, s.endLine, "  ".repeat(ind));
				if (WHY && lines.size() > mark) lines.set(mark, lines.get(mark) + "   ⟨" + n.getMessage() + "⟩");
			}
		}

		void flush(int ind) { for (String l : pre) emit(ind, l); pre = new ArrayList<>(); }

		/** One of the game's scripts as a value kept (load("res://unit_actor.gd")): its class's key, so it is not empty */
		X scriptValue(X x) {
			if (x.c.isEmpty() && (x.ty.startsWith("One:") || x.ty.startsWith("Cls:"))) return new X(GodotDraft.quote(x.ty.substring(4)), x.ty, 9);
			return x;
		}

		void var(GdParse.St s, int ind) {
			String ty = s.type != null ? ty(s.type, c) : "?";
			if (s.e == null) { String n = declare(s.name, ty); emit(ind, "put " + zero(ty) + " into " + n); return; }
			// (a local taken from a container and changed through: it stays the container's element, as in Godot)
			if (mutated.contains(s.name) && !reassigned.contains(s.name) && (s.e.k.equals("index") || s.e.k.equals("attr") || s.e.k.equals("name"))) {
				try {
					if (!steady(s.e)) throw new No("an index that changes");
					String cont = container(s.e);
					X x = ex(s.e);
					if (!pre.isEmpty()) throw new No("hoisted");
					declare(s.name, ty.equals("?") ? x.ty : ty, cont);
					return;
				} catch (No n) { pre = new ArrayList<>(); }
			}
			localInit.put(s.name, s.e);
			if (s.type != null) localTypes.put(s.name, s.type);
			X x = scriptValue(ex(s.e));
			flush(ind);
			String n = declare(s.name, ty.equals("?") || x.ty.startsWith("One:") || x.ty.startsWith("Cls:") ? x.ty : ty);
			emit(ind, "put " + val(x) + " into " + n);
		}

		void assign(GdParse.St s, int ind) {
			GdParse.E t = s.t;
			String op = s.op;
			// (a property with set: its function called with the value, but in its get: and set:)
			Mi sm = t.k.equals("name") && find(t.s) == null ? memberOf(c, t.s) : t.k.equals("attr") && t.a.k.equals("self") ? memberOf(c, t.s) : null;
			if (sm != null && sm.m != null && sm.m.setter != null && (f == null || !f.name.equals(sm.m.setter) && !f.name.equals(sm.m.getter))) {
				GdParse.E val = s.e;
				if (!op.equals("=")) {
					val = new GdParse.E("bin", op.substring(0, op.length() - 1), s.line);
					val.a = t;
					val.b = s.e;
				}
				GdParse.E call = new GdParse.E("call", null, s.line);
				call.a = new GdParse.E("name", sm.m.setter, s.line);
				call.l = new ArrayList<>(List.of(val));
				expr(call, ind);
				return;
			}
			// (the tree's own settings: quit on the close box, on Android's back button: the stack's closeStack calls _notification, §12)
			if (t.k.equals("attr") && t.a.k.equals("call") && t.a.a != null && t.a.a.k.equals("name") && t.a.a.s.equals("get_tree") && t.a.l.isEmpty()
				&& t.s.matches("auto_accept_quit|quit_on_go_back")) return;
			// (Engine.time_scale: the game's clock is not slowed here, a slow motion plays at its speed)
			if (t.k.equals("attr") && t.a.is("name", "Engine") && t.s.equals("time_scale")) return;
			// (its own process_mode: the game is not paused here, so it changes nothing)
			if (t.k.equals("name") && t.s.equals("process_mode") && find(t.s) == null && memberOf(c, t.s) == null) return;
			// a node's property (GODOT-NODES-SPEC-ja.md §7.1); a node of the scene by its key: its part's text and visibility
			if (nodeAssign(t, op, s.e, ind)) return;
			if (t.k.equals("attr") && typeOnly(t.a).equals("Node")) {
				X recv = ex(t.a);
				if (!nodeKey(recv)) throw new No("a node made here");
				X v = ex(s.e);
				switch (t.s) {
					case "text": {
						String val = op.equals("=") ? v.c : op.equals("+=") ? "gdGetText(" + recv.c + ") & " + paren(v, 4) : null;
						if (val == null) throw new No("text " + op);
						flush(ind);
						emit(ind, (recv.c.startsWith("gdNodes[") ? "gdNSet " + recv.c + ", \"text\", " : "gdSetText " + recv.c + ", ") + val);
						return;
					}
					case "visible": {
						if (!op.equals("=")) throw new No("visible " + op);
						flush(ind);
						emit(ind, (recv.c.startsWith("gdNodes[") ? "gdNSet " + recv.c + ", \"visible\", " : "gdSetVisible " + recv.c + ", ") + bool(v).c);
						return;
					}
					default: throw new No("a node's " + t.s);
				}
			}
			if (mi(t) != null && mi(t).node) throw new No("a node kept in a member");
			// (a font's names: the first the host has)
			if (t.k.equals("attr") && typeOnly(t.a).equals("Font")) {
				if (!t.s.equals("font_names") || !op.equals("=")) throw new No("a font's " + t.s);
				String into = container(t.a);
				X v = ex(s.e);
				flush(ind);
				emit(ind, "put gdFontName(" + v.c + ") into " + into);
				return;
			}
			// (a random number generator's seed: HyperZebraTalk's random numbers take it)
			if (t.k.equals("attr") && typeOnly(t.a).equals("RNG")) {
				if (!t.s.equals("seed") || !op.equals("=")) throw new No("a generator's " + t.s);
				X v = ex(s.e);
				flush(ind);
				emit(ind, "set the randomSeed to " + v.c);
				return;
			}
			either = null;
			String target = container(t);
			String[] two = either != null && either[1].equals(target) ? either : null;
			X tt = new X(target, typeOnly(t), 9);
			if (tt.ty.equals("Node") && target.startsWith("\"")) throw new No("a node kept");
			X v = scriptValue(ex(s.e));
			// (a sound's bytes: kept as the text of them, a player's loudness: a looping sound goes silent or comes back)
			String audio = t.k.equals("attr") && !t.a.k.equals("self") ? typeOnly(t.a) : "";
			if (audio.equals("Wav") && t.s.equals("data") && op.equals("=")) v = new X("gdBytes(" + v.c + ")", "String", 9, v.calls);
			String loud = audio.equals("Plr") && t.s.equals("volume_db") && target.endsWith("][\"volume_db\"]")
				? target.substring("gdObjects[".length(), target.length() - "][\"volume_db\"]".length()) : null;
			String into;
			switch (op) {
				case "=": into = "put " + val(v) + " into " + target; break;
				case "+=":
					if (tt.ty.equals("String") || v.ty.equals("String")) into = "put " + paren(v, 4) + " after " + target;
					else if (tt.ty.equals("Vector3") || v.ty.equals("Vector3")) into = "put gdV3Add(" + target + ", " + v.c + ") into " + target;
					else if (tt.ty.equals("Vector2") || v.ty.equals("Vector2")) into = "put gdVAdd(" + target + ", " + v.c + ") into " + target;
					else if (tt.ty.startsWith("Array")) into = "put gdConcat(" + target + ", " + v.c + ") into " + target;
					else if (loose(tt, v, false)) into = "put gdAdd(" + target + ", " + v.c + ") into " + target;
					else into = "add " + v.c + " to " + target;
					break;
				case "-=":
					into = tt.ty.equals("Vector3") || v.ty.equals("Vector3") ? "put gdV3Sub(" + target + ", " + v.c + ") into " + target
						: tt.ty.equals("Vector2") || v.ty.equals("Vector2") ? "put gdVSub(" + target + ", " + v.c + ") into " + target
						: loose(tt, v, false) ? "put gdSub(" + target + ", " + v.c + ") into " + target : "subtract " + v.c + " from " + target;
					break;
				case "*=":
					into = tt.ty.equals("Vector3") || v.ty.equals("Vector3") ? "put gdV3Mul(" + target + ", " + v.c + ") into " + target
						: tt.ty.equals("Vector2") || v.ty.equals("Vector2") ? "put gdVMul(" + target + ", " + v.c + ") into " + target
						: loose(tt, v, true) ? "put gdMul(" + target + ", " + v.c + ") into " + target : "multiply " + target + " by " + v.c;
					break;
				case "/=":
					if (tt.ty.equals("Vector3")) into = "put gdV3Div(" + target + ", " + v.c + ") into " + target;
					else if (tt.ty.equals("Vector2")) into = "put gdVDiv(" + target + ", " + v.c + ") into " + target;
					else if (tt.ty.equals("?")) into = "put gdDiv(" + target + ", " + v.c + ") into " + target;
					else if (tt.ty.equals("int") && v.ty.equals("int")) into = "put " + target + " div " + paren(v, 7) + " into " + target;
					else into = "divide " + target + " by " + v.c;
					break;
				case "%=": into = "put " + target + " mod " + paren(v, 7) + " into " + target; break;
				case "**=": into = "put " + target + " ^ " + paren(v, 8) + " into " + target; break;
				default: throw new No("assignment " + op);
			}
			flush(ind);
			if (two != null) {
				emit(ind, "if " + two[0] + " then");
				emit(ind + 1, into);
				emit(ind, "else");
				emit(ind + 1, into.replace(target, two[2]));
				emit(ind, "end if");
				return;
			}
			emit(ind, into);
			if (loud != null) emit(ind, "gdAudioVolume " + loud);
		}

		/**
		 * A node's property set (GODOT-NODES-SPEC-ja.md §7.1): gdNSet, a part of a vector or a colour and +=… through a
		 * temporary; a node of the scene by its key keeps its part's text and visibility. False when t is not a node's property.
		 */
		boolean nodeAssign(GdParse.E t, String op, GdParse.E e, int ind) {
			GdParse.E on = null; String prop, part = null; boolean me = false;
			if (t.k.equals("attr") && nodeTarget(t.a, t.s)) { on = t.a; prop = t.s; }
			else if (t.k.equals("attr") && t.a.k.equals("attr") && nodeTarget(t.a.a, t.a.s) && itemOf(np(t.a.s, dimOf(t.a.a)), t.s) > 0) { on = t.a.a; prop = t.a.s; part = t.s; }
			else if (selfProp(t)) { me = true; prop = t.k.equals("name") ? t.s : t.s; }
			else if (t.k.equals("attr") && selfProp(t.a) && itemOf(np(t.a.s, selfDim()), t.s) > 0) { me = true; prop = t.a.s; part = t.s; }
			else return false;
			// (a member of the classes made with new(): the node's own, actor.kind = "x")
			if (!me && part == null && instMember(prop)) {
				X n = ex(on);
				String target = "gdObjects[" + at(n) + "][" + GodotDraft.quote(prop) + "]";
				globals.add("gdObjects");
				X v = ex(e);
				String into = op.equals("=") ? "put " + val(v) + " into " + target : opInto(target, new X(target, typeOfDataMember(prop), 9), v, op);
				if (into == null) throw new No("assignment " + op);
				flush(ind);
				emit(ind, into);
				return true;
			}
			// (not a node's property: the member of the one node script that has it, game.boss_hp = 0)
			Mi gm = me || part != null ? null : nodeMember(prop);
			if (gm != null) {
				globals.add(gm.global);
				X v = ex(e);
				String into = op.equals("=") ? "put " + val(v) + " into " + gm.global : opInto(gm.global, new X(gm.global, gm.ty, 9), v, op);
				if (into == null) throw new No("assignment " + op);
				flush(ind);
				emit(ind, into);
				return true;
			}
			X n = me ? selfNode() : ex(on);
			if (n.c.startsWith("\"") && (prop.equals("text") || prop.equals("visible")) && part == null) return false;
			String nc = n.c.matches("[\\w\"\\[\\]:/.@ -]+") ? n.c : at(n);
			X v = ex(e);
			String ty = np(prop, me ? selfDim() : dimOf(on));
			String val;
			if (op.equals("=") && part == null) val = ty.equals("bool") ? bool(v).c : v.c;
			else {
				String tmp = temp();
				pre.add("put gdNGet(" + nc + ", " + GodotDraft.quote(prop) + ") into " + tmp);
				String target = part == null ? tmp : "item " + itemOf(ty, part) + " of " + tmp;
				String into = opInto(target, new X(target, part == null ? ty : "float", 9), v, op);
				if (into == null) throw new No("assignment " + op);
				pre.add(into);
				val = tmp;
			}
			flush(ind);
			// (an agent's target: a new way, the same place again too)
			if (prop.equals("target_position")) emit(ind, "gdNavTarget " + nc + ", " + val);
			else emit(ind, "gdNSet " + nc + ", " + GodotDraft.quote(prop) + ", " + val);
			return true;
		}

		/** Not a node's property: the member p of the one node script that has it (its global), or null */
		/** Whether p is a member of the classes made with new() and no other node script's (a node's value has it) */
		boolean instMember(String p) { return instMember(p, false); }

		/** (shadow: a property only some nodes have is the game's member by that name, §12) */
		boolean instMember(String p, boolean shadow) {
			if (!shadow && !nodeProp(p).equals("?")) return false;
			boolean inst = false;
			for (Ci k : classes.values()) {
				if (nodeBase(k) == null || k.autoload != null) continue;
				Mi m = k.members.get(p);
				if (m == null || m.isConst || m.isStatic) continue;
				if (!k.inst || m.m != null && (m.m.getter != null || m.m.setter != null)) return false;
				inst = true;
			}
			return inst;
		}

		/** A method of an instance as a value: its handler with the instance (gdCall gives it first) */
		X methodValue(Fi fi, String obj) {
			callables.add(fi.handler);
			methodCallables.add(fi.handler);
			paramsOf.put(fi.handler, fi.f.params.size());
			if (fi.returns) functions.add(fi.handler);
			callUsed = true; bindUsed = true;
			return new X("gdBindSelf(" + GodotDraft.quote(fi.handler) + ", " + obj + ")", "Callable", 9);
		}

		/** Whether a value is a node of the scenes by its key ("node:…" or gdNodes["node:…"]) that has no script */
		boolean scriptlessNode(String c) {
			java.util.regex.Matcher m = java.util.regex.Pattern.compile(Platform.get().regex("(?:gdNodes\\[)?\"(node:[^\"]*)\"\\]?")).matcher(c);
			if (!m.matches()) return false;
			SNode n = sceneKeys.get(m.group(1));
			return n != null && n.script == null;
		}

		Mi nodeMember(String p) { return nodeMember(p, false); }

		Mi nodeMember(String p, boolean shadow) {
			if (!shadow && !nodeProp(p).equals("?")) return null;
			Mi only = null; int found = 0;
			for (Ci k : classes.values()) {
				if (nodeBase(k) == null || k.autoload != null) continue;
				Mi m = k.members.get(p);
				if (m != null && m.global != null && (m.m == null || m.m.getter == null && m.m.setter == null)) { only = m; found++; }
			}
			return found == 1 ? only : null;
		}

		/** Whether an expression is a node whose property p is set (not a member of the game's class it is made from) */
		boolean nodeTarget(GdParse.E on, String p) {
			if (on.k.equals("self")) return false;
			String ty;
			try { ty = typeOnly(on); } catch (No n) { return false; }
			if (ty.equals("Node")) return true;
			if (!ty.startsWith("One:") || !nodeish(ty)) return false;
			Ci k = classes.get(ty.substring(4));
			return memberOf(k, p) == null;
		}

		/** A node's property's type by what the node is (dimOf): in a 3D game a vector of a node not known is not known (§13.2) */
		String np(String p, int dim) {
			String t3 = nodeProp3(p);
			if (dim == 3 && t3 != null) return t3;
			if (dim == 0 && three && t3 != null) { String t2 = nodeProp(p); return t2.equals(t3) ? t2 : "?"; }
			return nodeProp(p);
		}

		/** Whether p is a node's property (a 3D one's too, in a 3D game) */
		boolean isNodeProp(String p) { return !nodeProp(p).equals("?") || three && nodeProp3(p) != null; }

		/** Whether the node an expression gives is 3D (3), 2D (2) or not known (0): its declared or made class, the script's own */
		int dimOf(GdParse.E e) {
			if (e == null) return 0;
			if (e.k.equals("self")) return selfDim();
			String g = godotClass(e, 0);
			if (g == null) return 0;
			Ci k = classNamed(g, c);
			return k != null ? dimOfClass(nodeBase(k)) : dimOfClass(g);
		}

		int selfDim() { return dimOfClass(nodeBase(c)); }

		/** The item of a vector's or a colour's part (a vector not known in a 3D game: x, y or z) */
		int itemOf(String ty, String part) {
			int i = item(ty, part);
			if (i == 0 && three && ty.equals("?") && part.matches("[xyz]")) i = "xyz".indexOf(part) + 1;
			return i;
		}

		/** Whether t names a property of the node the script is on (size, self.modulate) */
		boolean selfProp(GdParse.E t) {
			if (nodeBase(c) == null || c.autoload != null) return false;
			String n = t.k.equals("name") ? t.s : t.k.equals("attr") && t.a.k.equals("self") ? t.s : null;
			if (n == null || !(selfDim() == 3 ? nodeProp3(n) != null || !nodeProp(n).equals("?") : !nodeProp(n).equals("?"))) return false;
			if (t.k.equals("name") && find(n) != null) return false;
			if (t.k.equals("name") && unmade.contains(n)) throw new No("a name: " + n);
			return memberOf(c, n) == null;
		}

		/** The line an assignment's operation makes (null: not one made) */
		String opInto(String target, X tt, X v, String op) {
			switch (op) {
				case "=": return "put " + val(v) + " into " + target;
				case "+=":
					if (tt.ty.equals("String") || v.ty.equals("String")) return "put " + paren(v, 4) + " after " + target;
					if (tt.ty.equals("Vector3") || v.ty.equals("Vector3")) return "put gdV3Add(" + target + ", " + v.c + ") into " + target;
					if (tt.ty.equals("Vector2") || v.ty.equals("Vector2")) return "put gdVAdd(" + target + ", " + v.c + ") into " + target;
					if (loose(tt, v, false)) return "put gdAdd(" + target + ", " + v.c + ") into " + target;
					return "add " + v.c + " to " + target;
				case "-=":
					if (tt.ty.equals("Vector3") || v.ty.equals("Vector3")) return "put gdV3Sub(" + target + ", " + v.c + ") into " + target;
					if (tt.ty.equals("Vector2") || v.ty.equals("Vector2")) return "put gdVSub(" + target + ", " + v.c + ") into " + target;
					return loose(tt, v, false) ? "put gdSub(" + target + ", " + v.c + ") into " + target : "subtract " + v.c + " from " + target;
				case "*=":
					if (tt.ty.equals("Vector3") || v.ty.equals("Vector3")) return "put gdV3Mul(" + target + ", " + v.c + ") into " + target;
					if (tt.ty.equals("Vector2") || v.ty.equals("Vector2")) return "put gdVMul(" + target + ", " + v.c + ") into " + target;
					return loose(tt, v, true) ? "put gdMul(" + target + ", " + v.c + ") into " + target : "multiply " + target + " by " + v.c;
				case "/=":
					if (tt.ty.equals("Vector3")) return "put gdV3Div(" + target + ", " + v.c + ") into " + target;
					if (tt.ty.equals("Vector2")) return "put gdVDiv(" + target + ", " + v.c + ") into " + target;
					if (tt.ty.equals("?")) return "put gdDiv(" + target + ", " + v.c + ") into " + target;
					return "divide " + target + " by " + v.c;
				default: return null;
			}
		}

		/** The node this script is on: its scene key, or the node made from its class (gdOnes) */
		X selfNode() {
			if (c.inst) { if (!self) throw new No("self as a node"); return new X("gdSelf", "Node", 9); }
			String at = attachedPath(c);
			if (at != null) { String k = GodotLogic.nodeKey(at, "."); r.keys.add(k); return keyRef(k, "Node"); }
			if (nodeBase(c) == null || c.autoload != null) throw new No("self as a node");
			globals.add("gdOnes");
			return new X("gdOnes[" + GodotDraft.quote(c.prefix) + "]", "Node", 9);
		}

		/** Whether the names an element's indexes use keep their values in the function (an alias of it stays the same element) */
		boolean steady(GdParse.E e) {
			boolean[] ok = {true};
			walkE(e, x -> { if (x.k.equals("name") && reassigned.contains(x.s)) ok[0] = false; if (x.k.equals("call")) ok[0] = false; });
			if (e.k.equals("name")) { String t = typeOnly(e); return t.startsWith("Array") || t.equals("Dict"); }
			return ok[0];
		}

		/** An expression's type, nothing of its making kept */
		String typeOnly(GdParse.E e) {
			List<String> keep = pre;
			pre = new ArrayList<>();
			try { return ex(e).ty; } finally { pre = keep; }
		}

		Mi mi(GdParse.E t) {
			if (t.k.equals("name") && find(t.s) == null) return memberOf(c, t.s);
			if (t.k.equals("attr") && t.a.k.equals("self")) return memberOf(c, t.s);
			return null;
		}

		/** Where a value can be put: a local, a global, an element, an object's member, a vector's item */
		String container(GdParse.E t) {
			switch (t.k) {
				case "name": {
					Local l = find(t.s);
					if (l != null) return l.hz;
					if (unmade.contains(t.s)) throw new No("a name: " + t.s);
					Mi m = memberOf(c, t.s);
					if (m == null || m.isConst) throw new No("not a variable: " + t.s);
					return member(m);
				}
				case "index": {
					String rt = typeOnly(t.a);
					if (rt.equals("String")) throw new No("a character put");
					X i = ex(t.b);
					// (a vector's or a colour's part by its number: v[axis] = …, the item it is)
					if (rt.equals("Vector2") || rt.equals("Vector3") || rt.equals("Color") || rt.equals("Rect2"))
						return "item " + (i.c.matches("\\d+") ? String.valueOf(Integer.parseInt(i.c) + 1) : paren(i, 5) + " + 1") + " of " + container(t.a);
					// (a dictionary: the one its number names; a value not known indexed by a text: the same)
					if (rt.equals("Dict") || rt.equals("?") && i.ty.equals("String")) {
						globals.add("gdObjects");
						return "gdObjects[" + at(ex(t.a)) + "][" + i.c + "]";
					}
					String cont = container(t.a);
					String place = cont + "[" + index(i, cont) + "]";
					// (a value not known indexed by a number: an array, or a dictionary when it runs — the assignment asks)
					if (rt.equals("?")) { globals.add("gdObjects"); either = new String[] {cont + " is an array or " + cont + " is empty", place, "gdObjects[" + cont + "][" + i.c + "]"}; }
					return place;
				}
				case "attr": {
					if (t.a.k.equals("self")) { Mi m = memberOf(c, t.s); if (m == null || m.isConst) throw new No("self." + t.s); return member(m); }
					X recv = ex(t.a);
					String ty = recv.ty;
					if (ty.equals("G:Input") && t.s.equals("mouse_mode")) { globals.add("gdMouseMode"); return "gdMouseMode"; }
					if (ty.startsWith("One:") || ty.startsWith("Cls:")) {
						Ci k = classes.get(ty.substring(4));
						Mi m = k == null ? null : memberOf(k, t.s);
						if (m != null && m.global == null && !m.isConst && k.inst && !recv.c.isEmpty() && !recv.c.equals("\"\"")) {
							globals.add("gdObjects");
							return "gdObjects[" + at(recv) + "][" + GodotDraft.quote(t.s) + "]";
						}
						if (m == null || m.global == null || m.isConst) throw new No("a member " + t.s);
						globals.add(m.global);
						return m.global;
					}
					if (ty.startsWith("Obj:")) {
						Ci k = classes.get(ty.substring(4));
						Mi m = k == null ? null : memberOf(k, t.s);
						if (m != null && m.isStatic) { globals.add(m.global); return m.global; }
						globals.add("gdObjects");
						return "gdObjects[" + recv.c + "][" + GodotDraft.quote(t.s) + "]";
					}
					// (a rectangle's position.x, size.y…: its items)
					if (ty.equals("Vector2") && t.a.k.equals("attr") && (t.a.s.equals("position") || t.a.s.equals("size")) && (t.s.equals("x") || t.s.equals("y"))
						&& typeOnly(t.a.a).equals("Rect2"))
						return "item " + ((t.a.s.equals("size") ? 2 : 0) + (t.s.equals("x") ? 1 : 2)) + " of " + container(t.a.a);
					if (ty.equals("Vector2") || ty.equals("Color") || ty.equals("Rect2") || ty.equals("Vector4") || ty.equals("Vector3")) {
						int item = item(ty, t.s);
						if (item == 0) throw new No("a part of a " + ty);
						return "item " + item + " of " + container(t.a);
					}
					if (ty.equals("Xf3") || ty.equals("Bas3")) {
						String rg = ty.equals("Xf3") ? (t.s.equals("origin") ? "10 to 12" : t.s.equals("basis") ? "1 to 9" : null)
							: t.s.equals("x") ? "1 to 3" : t.s.equals("y") ? "4 to 6" : t.s.equals("z") ? "7 to 9" : null;
						if (rg == null) throw new No("a part of a " + ty);
						return "item " + rg + " of " + container(t.a);
					}
					if (ty.equals("Style")) return container(t.a) + "[" + GodotDraft.quote(t.s) + "]";
					if (ty.equals("Theme")) { globals.add("gdObjects"); return "gdObjects[" + at(recv) + "][" + GodotDraft.quote(t.s) + "]"; }
					if (ty.equals("Dict") || ty.equals("?") || ty.equals("Plr") || ty.equals("Wav") || ty.equals("Mat") || ty.equals("Atlas") || ty.equals("Anim") || ty.equals("Shader") && t.s.equals("code")) {
						// (a dictionary, or an object of a class not known here: the one its number names; a sound player, a sound)
						globals.add("gdObjects");
						String obj = "gdObjects[" + at(recv) + "][" + GodotDraft.quote(t.s) + "]";
						// (a value not known's x or y: a vector's item, or an object's member — enemy.position.y += …)
						if (ty.equals("?") && (t.s.equals("x") || t.s.equals("y"))) {
							String rc;
							try { rc = container(t.a); } catch (No n) { return obj; }
							String item = "item " + (t.s.equals("x") ? 1 : 2) + " of " + rc;
							either = new String[] {"not (" + rc + " is an array or char 1 of " + rc + " is \"@\")", item, obj};
							return item;
						}
						return obj;
					}
					throw new No("a property " + t.s + " of " + ty);
				}
				default: throw new No("not a container");
			}
		}

		String member(Mi m) {
			if (m.node) throw new No("a node member");
			if (m.global != null) { globals.add(m.global); return m.global; }
			if (!self) throw new No("a member without its object");
			globals.add("gdObjects");
			return "gdObjects[gdSelf][" + GodotDraft.quote(m.name) + "]";
		}

		void expr(GdParse.E e, int ind) {
			if (e.k.equals("await")) { await(e.a, ind); return; }
			if (e.k.equals("call")) {
				String cmd = command(e);
				flush(ind);
				if (!cmd.isEmpty()) emit(ind, cmd);
				return;
			}
			if (e.k.equals("name") || e.k.equals("attr")) return; // (a value alone: nothing)
			throw new No("an expression alone");
		}

		void await(GdParse.E e, int ind) {
			// await get_tree().create_timer(t).timeout → wait t seconds
			if (e.k.equals("attr") && e.s.equals("timeout") && e.a.k.equals("call") && e.a.a.k.equals("attr") && e.a.a.s.equals("create_timer") && !e.a.l.isEmpty()) {
				X t = ex(e.a.l.get(0));
				flush(ind);
				emit(ind, "wait " + paren(t, 6) + " seconds");
				return;
			}
			// (the next frame, in a loop: a tick)
			if (e.k.equals("attr") && (e.s.equals("process_frame") || e.s.equals("physics_frame")) && e.a.k.equals("call") && e.a.a.is("name", "get_tree")) {
				flush(ind);
				emit(ind, "wait 1 tick");
				return;
			}
			if (e.k.equals("call")) { expr(e, ind); return; }
			throw new No("await");
		}

		void ifs(GdParse.St s, int ind) {
			X c0 = bool(ex(s.conds.get(0)));
			flush(ind);
			emit(ind, "if " + c0.c + " then");
			block(s.blocks.get(0), ind + 1);
			int closes = 1;
			for (int i = 1; i < s.conds.size(); i++) {
				pre = new ArrayList<>();
				X ci = bool(ex(s.conds.get(i)));
				if (pre.isEmpty()) emit(ind, "else if " + ci.c + " then");
				else {
					emit(ind, "else");
					ind++;
					closes++;
					flush(ind);
					emit(ind, "if " + ci.c + " then");
				}
				block(s.blocks.get(i), ind + 1);
			}
			if (s.els != null && !s.els.isEmpty()) { emit(ind, "else"); block(s.els, ind + 1); }
			for (int i = 0; i < closes; i++) emit(ind - i, "end if");
		}

		void fors(GdParse.St s, int ind) {
			GdParse.E it = s.e;
			String ty = s.type != null ? ty(s.type, c) : "?";
			// for i in range(…) / for i in n
			if (it.k.equals("call") && it.a.is("name", "range") && !it.l.isEmpty() && it.l.size() <= 3) {
				X a = it.l.size() >= 2 ? ex(it.l.get(0)) : new X("0", "int", 9), b = ex(it.l.get(it.l.size() >= 2 ? 1 : 0));
				X st = it.l.size() == 3 ? ex(it.l.get(2)) : new X("1", "int", 9);
				flush(ind);
				scopes.add(new HashMap<>());
				String v = declare(s.name, "int");
				if (st.c.equals("1")) emit(ind, "repeat with " + v + " = " + a.c + " to " + minus1(b));
				else if (st.c.equals("-1")) emit(ind, "repeat with " + v + " = " + a.c + " down to " + plus1(b));
				else {
					String end = temp(), step = temp();
					emit(ind, "put " + b.c + " into " + end);
					emit(ind, "put " + st.c + " into " + step);
					emit(ind, "put " + paren(a, 5) + " - " + step + " into " + v);
					emit(ind, "repeat while (" + step + " > 0 and " + v + " + " + step + " < " + end + ") or (" + step + " < 0 and " + v + " + " + step + " > " + end + ")");
					emit(ind + 1, "add " + step + " to " + v);
				}
				block(s.body, ind + 1);
				scopes.remove(scopes.size() - 1);
				emit(ind, "end repeat");
				return;
			}
			X col = ex(it);
			if (col.ty.equals("Array<Node>") && col.c.startsWith("\"")) throw new No("a for over nodes");
			if (col.ty.equals("int")) {
				flush(ind);
				scopes.add(new HashMap<>());
				String v = declare(s.name, "int");
				emit(ind, "repeat with " + v + " = 0 to " + minus1(col));
				block(s.body, ind + 1);
				scopes.remove(scopes.size() - 1);
				emit(ind, "end repeat");
				return;
			}
			if (col.ty.equals("String")) {
				flush(ind);
				scopes.add(new HashMap<>());
				String v = declare(s.name, "String");
				emit(ind, "repeat for each char " + v + " in " + col.c);
				block(s.body, ind + 1);
				scopes.remove(scopes.size() - 1);
				emit(ind, "end repeat");
				return;
			}
			if (col.ty.equals("Dict")) {
				flush(ind);
				scopes.add(new HashMap<>());
				String v = declare(s.name, ty);
				String keys = temp();
				emit(ind, "put gdDictKeys(" + col.c + ") into " + keys);
				String i = temp();
				emit(ind, "repeat with " + i + " = 0 to gdLen(" + keys + ") - 1");
				emit(ind + 1, "put " + keys + "[" + i + "] into " + v);
				block(s.body, ind + 1);
				scopes.remove(scopes.size() - 1);
				emit(ind, "end repeat");
				return;
			}
			// an array (or a value not known: its elements, a dictionary's keys)
			String cont;
			boolean alias;
			try { cont = container(it); alias = true; } catch (No n) { cont = null; alias = false; }
			if (!col.ty.startsWith("Array")) { cont = null; alias = false; }
			// (a list of numbers written out: its items, no array made each time)
			String nums = alias ? null : numberItems(col.c);
			if (nums != null) {
				flush(ind);
				scopes.add(new HashMap<>());
				String v = declare(s.name, ty.equals("?") ? elem(col.ty) : ty);
				emit(ind, "repeat for each item " + v + " in \"" + nums + "\"");
				block(s.body, ind + 1);
				scopes.remove(scopes.size() - 1);
				emit(ind, "end repeat");
				return;
			}
			String from = alias ? cont : temp();
			flush(ind);
			if (!alias) emit(ind, "put " + (col.ty.startsWith("Array") ? col.c : "gdItems(" + col.c + ")") + " into " + from);
			scopes.add(new HashMap<>());
			String i = temp();
			String ety = ty.equals("?") ? elem(col.ty) : ty;
			emit(ind, "repeat with " + i + " = 0 to gdLen(" + from + ") - 1");
			if (mutated.contains(s.name) && alias) declare(s.name, ety, from + "[" + i + "]");
			else { String v = declare(s.name, ety); emit(ind + 1, "put " + from + "[" + i + "] into " + v); }
			block(s.body, ind + 1);
			scopes.remove(scopes.size() - 1);
			emit(ind, "end repeat");
		}

		void whiles(GdParse.St s, int ind) {
			X cond = bool(ex(s.e));
			int start = lines.size();
			if (pre.isEmpty()) {
				if (cond.c.equals("true")) emit(ind, "repeat forever");
				else emit(ind, "repeat while " + cond.c);
			} else {
				emit(ind, "repeat forever");
				flush(ind + 1);
				emit(ind + 1, "if not " + paren(cond, 8) + " then exit repeat");
			}
			int head = lines.size();
			int failed = unmadeLines;
			block(s.body, ind + 1);
			// (a loop with lines not made: what ends it may be one of them, it would turn on and on doing the rest)
			if (unmadeLines != failed) throw new No("a loop with lines not made");
			// (a loop may never end here when what ends it in Godot is not made or changes a shared value, a
			// Dictionary changed through another variable: it stops after so many turns, and gdErrors says so)
			boolean waits = false;
			for (int i = head; i < lines.size(); i++) waits |= lines.get(i).strip().startsWith("wait ");
			int most = waits ? 60 : 100000;
			String n = temp();
			lines.add(head, "  ".repeat(ind + 2) + "exit repeat");
			lines.add(head, "  ".repeat(ind + 2) + "gdFailed " + GodotDraft.quote(handler) + ", \"a loop stopped after " + most + " turns\"");
			lines.add(head, "  ".repeat(ind + 1) + "if " + n + " > " + most + " then");
			lines.add(head + 3, "  ".repeat(ind + 1) + "end if");
			lines.add(head, "  ".repeat(ind + 1) + "add 1 to " + n);
			lines.add(start, "  ".repeat(ind) + "put 0 into " + n);
			emit(ind, "end repeat");
		}

		void match(GdParse.St s, int ind) {
			X subj = ex(s.e);
			flush(ind);
			String m = temp();
			emit(ind, "put " + subj.c + " into " + m);
			boolean first = true, any = false;
			int closes = 0;
			for (GdParse.Branch b : s.branches) {
				if (b.bad) throw new No("a match pattern");
				List<String> tests = new ArrayList<>();
				boolean wild = false;
				for (GdParse.E p : b.pats) {
					if (p.is("name", "_")) { wild = true; break; }
					pre = new ArrayList<>();
					X px = ex(p);
					if (!pre.isEmpty()) throw new No("a match pattern");
					tests.add(m + " = " + paren(px, 4));
				}
				String cond = wild ? null : String.join(" or ", tests);
				if (b.guard != null) {
					pre = new ArrayList<>();
					X g = bool(ex(b.guard));
					if (!pre.isEmpty()) throw new No("a match guard");
					cond = cond == null ? g.c : "(" + cond + ") and " + paren(g, 3);
				}
				if (cond == null) {
					if (first) { emit(ind, "if true then"); closes++; }
					else emit(ind, "else");
					block(b.body, ind + 1);
					any = true;
					break;
				}
				if (first) { emit(ind, "if " + cond + " then"); closes++; }
				else emit(ind, "else if " + cond + " then");
				first = false;
				block(b.body, ind + 1);
			}
			if (closes > 0) emit(ind, "end if");
		}

		// -------------------------------------------------------------------------------------------- expressions

		X ex(GdParse.E e) {
			switch (e.k) {
				case "num": {
					String n = e.s;
					boolean real = n.contains(".") || n.contains("e") || n.contains("E");
					if (n.contains("e") || n.contains("E")) n = new java.math.BigDecimal(n).toPlainString();
					return new X(n, real ? "float" : "int", n.startsWith("-") ? 8 : 9);
				}
				case "str": return new X(hzText(e.s), "String", 9);
				case "bool": return new X(e.s, "bool", 9);
				case "null": return new X("empty", "?", 9);
				case "self":
					if (self) return new X("gdSelf", (c.inst ? "One:" : "Obj:") + c.key, 9);
					if (nodeBase(c) != null && c.autoload == null) return new X(selfNode().c, "One:" + c.key, 9);
					if (c.autoload != null) return new X(GodotDraft.quote("node:/root/" + c.autoload), "One:" + c.key, 9);
					return new X("\"\"", "One:" + c.key, 9);
				case "name": return name(e);
				case "attr": return attr(e);
				case "index": return index(e);
				case "call": return call(e, false);
				case "un": {
					X a = ex(e.a);
					// (an object's member: "is not true", as HyperZebraTalk's not is worked out before an and that guards it — `o != null
					// and not o.done` — and an object that is not there has an empty member, Godot's not null true)
					if (e.s.equals("not") && a.ty.equals("bool") && memberRead(a.c)) return new X("(" + a.c + " is not true)", "bool", 9, a.calls);
					if (e.s.equals("not")) return new X("not " + paren(bool(a), 8), "bool", 8, a.calls);
					if (e.s.equals("-")) {
						if (a.ty.equals("Vector2")) return new X("gdVNeg(" + a.c + ")", "Vector2", 9, a.calls);
						// (a value not known, a vector's or a colour's: each of its items)
						if (a.ty.equals("?") || a.ty.equals("Vector3") || a.ty.equals("Vector4")) return new X("gdNeg(" + a.c + ")", a.ty, 9, a.calls);
						return new X("-" + paren(a, 9), a.ty, 8, a.calls);
					}
					throw new No("~");
				}
				case "bin": return bin(e);
				case "tern": {
					X c0 = bool(ex(e.b));
					List<String> keep = pre;
					pre = new ArrayList<>();
					X a = ex(e.a);
					List<String> pa = pre;
					pre = new ArrayList<>();
					X b = ex(e.c);
					List<String> pb = pre;
					pre = keep;
					String ty = a.ty.equals(b.ty) ? a.ty : a.ty.equals("?") ? b.ty : b.ty.equals("?") ? a.ty : num(a.ty) && num(b.ty) ? "float" : "?";
					if (pa.isEmpty() && pb.isEmpty() && !a.calls && !b.calls) return new X("gdIf(" + c0.c + ", " + a.c + ", " + b.c + ")", ty, 9, c0.calls);
					String t = temp();
					pre.add("if " + c0.c + " then");
					for (String l : pa) pre.add("  " + l);
					pre.add("  put " + a.c + " into " + t);
					pre.add("else");
					for (String l : pb) pre.add("  " + l);
					pre.add("  put " + b.c + " into " + t);
					pre.add("end if");
					return new X(t, ty, 9, true);
				}
				case "arr": {
					if (e.l.isEmpty()) return new X("empty", "Array", 9);
					List<String> xs = new ArrayList<>();
					String et = null;
					boolean calls = false;
					for (GdParse.E x : e.l) { X v = scriptValue(ex(x)); xs.add(v.c); calls |= v.calls; et = et == null ? v.ty : et.equals(v.ty) ? et : "?"; }
					return new X("gdArr(" + String.join(", ", xs) + ")", et == null || et.equals("?") ? "Array" : "Array<" + et + ">", 9, calls);
				}
				case "dict": {
					if (e.l.isEmpty()) return new X("gdDict()", "Dict", 9);
					List<String> xs = new ArrayList<>();
					boolean calls = false;
					for (GdParse.E x : e.l) { X v = scriptValue(ex(x)); xs.add(v.c); calls |= v.calls; }
					return new X("gdDict(" + String.join(", ", xs) + ")", "Dict", 9, calls);
				}
				case "lambda": {
					String h = lambdaHandlers.get(e.lam);
					if (h == null) throw new No("a lambda");
					callables.add(h);
					if (returns(e.lam)) functions.add(h);
					// (the function's locals it uses: their values when it is made, as in Godot)
					Set<String> own = new HashSet<>();
					for (GdParse.Param q : e.lam.params) own.add(q.name);
					walkSt(e.lam.body, st -> { if (st.k.equals("var") || st.k.equals("for")) own.add(st.name); });
					Map<String, String[]> used = new LinkedHashMap<>();
					walk(e.lam.body, x -> { if (x.k.equals("name") && !own.contains(x.s) && find(x.s) != null) used.putIfAbsent(x.s, new String[] {x.s, find(x.s).ty}); });
					List<String[]> cap = new ArrayList<>(used.values());
					// (made in a method: its object goes with it, for self and the members)
					if (self) cap.add(new String[] {"gdSelf", (c.inst ? "One:" : "Obj:") + c.key});
					captures.put(e.lam, cap);
					paramsOf.put(h, e.lam.params.size() + cap.size());
					if (cap.isEmpty()) return new X(GodotDraft.quote(h), "Callable", 9);
					List<String> vs = new ArrayList<>();
					for (String[] k : cap) vs.add(k[0].equals("gdSelf") ? "gdSelf" : find(k[0]).hz);
					callUsed = true; bindUsed = true;
					return new X("gdBindArgs(" + GodotDraft.quote(h) + ", " + String.join(", ", vs) + ")", "Callable", 9);
				}
				case "node": return nodePath(e.s);
				case "unique": { String k = "unique:" + e.s; r.keys.add(k); return keyRef(k, sceneType(k, "Node")); }
				case "as": { X a = ex(e.a); String t = ty(e.s, c); return new X(a.c, t.equals("?") ? a.ty : t, a.p, a.calls); }
				case "is": return is(e);
				case "await": throw new No("await in an expression");
				default: throw new No(e.k);
			}
		}

		X nodePath(String p) {
			// (an autoload by its path: its members and functions, as by its name)
			if (p.matches("/root/\\w+")) {
				Ci k = classNamed(p.substring(6), c);
				// (its value: its node's key, so that state == null is false: an autoload is always there)
				if (k != null && k.autoload != null) return new X(GodotDraft.quote("node:/root/" + k.autoload), (k.data ? "Cls:" : "One:") + k.key, 9);
			}
			String base = c.nodePath != null ? c.nodePath : top(c).nodePath;
			// (a node under a node made from a scene the scripts instance: found from it as the script runs, §13.2)
			if (base == null && c.inst && self && !p.startsWith("/")) {
				String t = instChildClass(c, p);
				return new X("gdNFind(gdSelf, " + GodotDraft.quote(p) + ")", t != null && t.startsWith("AudioStreamPlayer") ? "Plr" : "Node", 9, true);
			}
			if (base == null) throw new No("a node path of a script not seen");
			String k = GodotLogic.nodeKey(base, p);
			r.keys.add(k);
			return keyRef(k, sceneType(k, "Node"));
		}

		X name(GdParse.E e) {
			String n = e.s;
			Local l = find(n);
			if (l != null) return new X(l.hz, l.ty, 9);
			// (a local whose declaration is not made: not a member or a node's property by that name)
			if (unmade.contains(n)) throw new No("a name: " + n);
			Mi m = memberOf(c, n);
			if (m != null) return memberValue(m, self ? "gdSelf" : null);
			for (Ci k = c; k != null; k = k.parent) if (k.c.loose.containsKey(n)) return new X(String.valueOf(k.c.loose.get(n)), "int", 9);
			Fi fi = fnOf(c, n);
			if (fi != null) {
				if (fi.method && self) return methodValue(fi, "gdSelf");
				if (fi.method) throw new No("a method as a value");
				callables.add(fi.handler);
				paramsOf.put(fi.handler, fi.f.params.size());
				if (fi.returns) functions.add(fi.handler);
				return new X(GodotDraft.quote(fi.handler), "Callable:" + fi.handler, 9);
			}
			for (Ci k = c; k != null; k = k.parent) if (k.c.signals.containsKey(n)) return new X("", "Signal:" + k.prefix + "|" + n, 9);
			Ci cls = classNamed(n, c);
			if (cls != null) return new X("", (cls.data ? "Cls:" : "One:") + cls.key, 9);
			for (Ci k = c; k != null; k = k.parent) if (k.c.enums.containsKey(n)) return new X("", "Enum:" + k.key + "|" + n, 9);
			String g = GodotLogicHelpers.constant(n);
			if (g != null) return new X(g, n.startsWith("KEY_") || n.startsWith("MOUSE_") ? "int" : n.equals("PI") || n.equals("TAU") || n.equals("INF") ? "float" : "?", g.startsWith("(") || g.matches("-?[\\d.]+|\\w+|\"[^\"]*\"") ? 9 : 5);
			if (GODOT_SINGLETONS.contains(n)) return new X("", "G:" + n, 9);
			if (n.equals("RandomNumberGenerator") || n.equals("SystemFont") || n.equals("FontVariation") || n.equals("FontFile") || n.equals("ConfigFile")
				|| n.startsWith("AudioStreamPlayer") || n.equals("AudioStreamWAV") || n.equals("ShaderMaterial") || n.equals("CanvasItemMaterial")
				|| n.equals("SpriteFrames") || n.equals("AtlasTexture") || n.equals("Animation") || n.equals("AnimationLibrary") || n.equals("Shader")) return new X("", "G:" + n, 9);
			// (the nodes a script makes, their styles and themes; the classes of Godot's constants: Control.PRESET_FULL_RECT)
			if (UI_NEW.contains(n) || is3dClass(n) || n.startsWith("StyleBox") || n.equals("Theme") || n.equals("Gradient") || n.equals("Geometry2D") || n.equals("Transform2D") || GodotLogicHelpers.hasConstants(n)) return new X("", "G:" + n, 9);
			// (a property of the node the script is on: size, theme, modulate…)
			if (nodeBase(c) != null && c.autoload == null && (selfDim() == 3 ? nodeProp3(n) != null || !nodeProp(n).equals("?") : !nodeProp(n).equals("?"))) {
				X me = selfNode();
				return new X("gdNGet(" + me.c + ", " + GodotDraft.quote(n) + ")", np(n, selfDim()), 9);
			}
			throw new No("a name: " + n);
		}

		X memberValue(Mi m, String obj) {
			X x = memberValue0(m, obj);
			// (a member holding one of the game's scripts: its value, the class's key; new() on it makes the class)
			if (m.script != null && !x.c.isEmpty()) return new X(x.c, (m.script.data ? "Cls:" : "One:") + m.script.key, x.p, x.calls);
			return x;
		}

		X memberValue0(Mi m, String obj) {
			// (a property with get: its function, but in the function itself)
			if (m.m != null && m.m.getter != null && (f == null || !f.name.equals(m.m.getter) && !f.name.equals(m.m.setter))) {
				if (obj != null && !obj.equals("gdSelf")) throw new No("an object's property with get:");
				GdParse.E call = new GdParse.E("call", null, f == null ? 0 : f.line);
				call.a = new GdParse.E("name", m.m.getter, call.line);
				call.l = new ArrayList<>();
				return ex(call);
			}
			if (m.made != null) return new X(m.made.autoload != null ? GodotDraft.quote("node:/root/" + m.made.autoload) : "\"\"", "One:" + m.made.key, 9);
			if (m.node) {
				if (m.global == null) throw new No("a node member of an object");
				r.keys.add(m.global);
				if (m.ty.startsWith("Array")) return new X(GodotDraft.quote(m.global), "Array<Node>", 9);
				return keyRef(m.global, sceneType(r.memberNodes.get(m.global), "Node"));
			}
			if (m.inline != null) {
				if (m.inline.isEmpty()) { Ci cls = preloaded(m.m.init); return new X("", (cls.data ? "Cls:" : "One:") + cls.key, 9); }
				return new X(m.inline, m.ty, plain(m.inline) && !m.inline.startsWith("-") ? 9 : 8);
			}
			if (m.global != null) { globals.add(m.global); return new X(m.global, m.ty, 9); }
			if (obj == null) throw new No("a member without its object");
			globals.add("gdObjects");
			return new X("gdObjects[" + obj + "][" + GodotDraft.quote(m.name) + "]", m.ty, 9);
		}

		X attr(GdParse.E e) {
			GdParse.E o = e.a;
			if (o.k.equals("self")) {
				Mi m = memberOf(c, e.s);
				if (m != null) return memberValue(m, self ? "gdSelf" : null);
				return name(new GdParse.E("name", e.s, e.line));
			}
			X recv = ex(o);
			String t = recv.ty;
			if (t.startsWith("Cls:") || t.startsWith("One:")) {
				Ci k = classes.get(t.substring(4));
				if (k == null) throw new No("a class");
				Mi m = memberOf(k, e.s);
				boolean real = !recv.c.isEmpty() && !recv.c.equals("\"\"");
				if (m != null) {
					if (!m.isConst && !m.isStatic && k.inst && real) return memberValue(m, at(recv));
					if (!m.isConst && !m.isStatic && (k.data || k.inst)) throw new No("an object's member without the object");
					return memberValue(m, null);
				}
				// (a function of the script as a value: a callable, state.show_select; an instance's: with it)
				Fi fv = fnOf(k, e.s);
				if (fv != null && fv.method && k.inst && real) return methodValue(fv, at(recv));
				if (fv != null && !fv.method) {
					callables.add(fv.handler);
					paramsOf.put(fv.handler, fv.f.params.size());
					if (fv.returns) functions.add(fv.handler);
					return new X(GodotDraft.quote(fv.handler), "Callable:" + fv.handler, 9);
				}
				for (Ci p = k; p != null; p = p.parent) if (p.c.loose.containsKey(e.s)) return new X(String.valueOf(p.c.loose.get(e.s)), "int", 9);
				for (Ci p = k; p != null; p = p.parent) if (p.c.enums.containsKey(e.s)) return new X("", "Enum:" + p.key + "|" + e.s, 9);
				if (k.inner.containsKey(e.s)) return new X("", "Cls:" + k.inner.get(e.s).key, 9);
				for (Ci p = k; p != null; p = p.parent) if (p.c.signals.containsKey(e.s)) return new X("", "Signal:" + p.prefix + "|" + e.s, 9);
				// (a node made from the class: its node's properties)
				if (t.startsWith("One:") && nodeBase(k) != null && !recv.c.isEmpty() && !recv.c.equals("\"\""))
					return new X("gdNGet(" + recv.c + ", " + GodotDraft.quote(e.s) + ")", np(e.s, dimOfClass(nodeBase(k))), 9, recv.calls);
				throw new No("a member " + e.s);
			}
			if (t.startsWith("Enum:")) {
				String[] k = t.substring(5).split("\\|");
				Map<String, Long> vals = classes.get(k[0]).c.enums.get(k[1]);
				if (vals.containsKey(e.s)) return new X(String.valueOf(vals.get(e.s)), "int", 9);
				throw new No("an enum's " + e.s);
			}
			if (t.startsWith("Obj:")) {
				Ci k = classes.get(t.substring(4));
				Mi m = k == null ? null : memberOf(k, e.s);
				if (m != null) return memberValue(m, recv.c);
				for (Ci p = k; p != null; p = p.parent) if (p.c.signals.containsKey(e.s)) return new X("", "Signal:" + p.prefix + "|" + e.s, 9);
				throw new No("a member " + e.s);
			}
			if (t.equals("G:Transform2D")) {
				switch (e.s) {
					case "IDENTITY": return new X("\"1,0,0,1,0,0\"", "Xf", 9);
					case "FLIP_X": return new X("\"-1,0,0,1,0,0\"", "Xf", 9);
					case "FLIP_Y": return new X("\"1,0,0,-1,0,0\"", "Xf", 9);
					default: throw new No("Transform2D." + e.s);
				}
			}
			// (the mouse's mode: kept, the card's pointer is not caught)
			if (t.equals("G:AudioServer") && e.s.equals("bus_count")) return new X("gdBusCounted()", "int", 9, true);
			if (t.equals("G:Input") && e.s.equals("mouse_mode")) { globals.add("gdMouseMode"); return new X("(0 + gdMouseMode)", "int", 9); }
			if (t.startsWith("G:")) {
				String g = GodotLogicHelpers.constant(t.substring(2) + "." + e.s);
				if (g != null) return new X(g, t.equals("G:Vector2") || t.equals("G:Vector2i") ? "Vector2" : t.equals("G:Vector3") || t.equals("G:Vector3i") ? "Vector3"
					: t.equals("G:Color") ? "Color" : t.equals("G:Basis") ? "Bas3" : t.equals("G:Transform3D") ? "Xf3" : "?", 9);
				throw new No(t.substring(2) + "." + e.s);
			}
			switch (t) {
				case "Vector2": case "Color": case "Rect2": case "Vector4": case "Vector3": {
					int it = item(t, e.s);
					if (it > 0) return new X("(item " + it + " of " + recv.c + ")", t.equals("Rect2") ? "float" : "float", 9, recv.calls);
					if (t.equals("Rect2") && e.s.equals("position")) return new X("gdRectPos(" + recv.c + ")", "Vector2", 9, recv.calls);
					if (t.equals("Rect2") && e.s.equals("size")) return new X("gdRectSize(" + recv.c + ")", "Vector2", 9, recv.calls);
					if (t.equals("Rect2") && e.s.equals("end")) return new X("gdRectEnd(" + recv.c + ")", "Vector2", 9, recv.calls);
					throw new No("a " + t + "'s " + e.s);
				}
				case "Dict": globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][" + GodotDraft.quote(e.s) + "]", "?", 9, recv.calls);
				case "Aabb":
					switch (e.s) {
						case "position": return new X("(item 1 to 3 of " + recv.c + ")", "Vector3", 9, recv.calls);
						case "size": return new X("(item 4 to 6 of " + recv.c + ")", "Vector3", 9, recv.calls);
						case "end": return new X("gdV3Add(item 1 to 3 of " + recv.c + ", item 4 to 6 of " + recv.c + ")", "Vector3", 9, recv.calls);
						default: throw new No("an AABB's " + e.s);
					}
				case "W2D":
					if (e.s.equals("navigation_map")) return new X("\"navmap\"", "RID", 9);
					throw new No("a World2D's " + e.s);
				case "W3D":
					if (e.s.equals("direct_space_state")) return new X("\"space3d\"", "S3D", 9);
					throw new No("a World3D's " + e.s);
				case "Xf3":
					switch (e.s) {
						case "origin": return new X("(item 10 to 12 of " + recv.c + ")", "Vector3", 9, recv.calls);
						case "basis": return new X("(item 1 to 9 of " + recv.c + ")", "Bas3", 9, recv.calls);
						default: throw new No("a Transform3D's " + e.s);
					}
				case "Bas3":
					switch (e.s) {
						case "x": return new X("(item 1 to 3 of " + recv.c + ")", "Vector3", 9, recv.calls);
						case "y": return new X("(item 4 to 6 of " + recv.c + ")", "Vector3", 9, recv.calls);
						case "z": return new X("(item 7 to 9 of " + recv.c + ")", "Vector3", 9, recv.calls);
						default: throw new No("a Basis's " + e.s);
					}
				case "Xf":
					switch (e.s) {
						case "x": return new X("(item 1 to 2 of " + recv.c + ")", "Vector2", 9, recv.calls);
						case "y": return new X("(item 3 to 4 of " + recv.c + ")", "Vector2", 9, recv.calls);
						case "origin": return new X("(item 5 to 6 of " + recv.c + ")", "Vector2", 9, recv.calls);
						default: throw new No("a Transform2D's " + e.s);
					}
				case "Mat": globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][" + GodotDraft.quote(e.s) + "]", e.s.equals("shader") ? "Shader" : "?", 9, recv.calls);
				case "Anim":
					if (!e.s.equals("length") && !e.s.equals("loop_mode") && !e.s.equals("step")) throw new No("an animation's " + e.s);
					globals.add("gdObjects");
					return new X("gdObjects[" + at(recv) + "][" + GodotDraft.quote(e.s) + "]", e.s.equals("loop_mode") ? "int" : "float", 9, recv.calls);
				case "Atlas": {
					globals.add("gdObjects");
					String ft = e.s.equals("atlas") ? "Tex" : e.s.equals("region") || e.s.equals("margin") ? "Rect2" : e.s.equals("filter_clip") ? "bool" : "?";
					return new X("gdObjects[" + at(recv) + "][" + GodotDraft.quote(e.s) + "]", ft, 9, recv.calls);
				}
				case "Plr": case "Wav": {
					if (e.s.equals("playing")) return new X("gdAudioPlaying(" + recv.c + ")", "bool", 9, true);
					globals.add("gdObjects");
					String ft = e.s.equals("stream") ? "Wav" : e.s.equals("volume_db") || e.s.equals("mix_rate") ? "float" : "?";
					return new X("gdObjects[" + at(recv) + "][" + GodotDraft.quote(e.s) + "]", ft, 9, recv.calls);
				}
				case "Event": {
					String ft = switch (e.s) { case "pressed", "echo", "double_click", "shift_pressed", "ctrl_pressed", "alt_pressed", "meta_pressed" -> "bool";
						case "position", "global_position", "relative" -> "Vector2"; default -> "int"; };
					return new X(at(recv) + "[" + GodotDraft.quote(e.s) + "]", ft, 9, recv.calls);
				}
				case "Node":
					// (a node of the scene by its key: its part's text and visibility; another: its value, GODOT-NODES-SPEC-ja.md §7.1)
					if (recv.c.startsWith("\"") && e.s.equals("text")) return new X("gdGetText(" + recv.c + ")", "String", 9, recv.calls);
					if (recv.c.startsWith("\"") && e.s.equals("visible")) return new X("gdGetVisible(" + recv.c + ")", "bool", 9, recv.calls);
					// (a member of the classes made with new(): the node's own, actor.kind)
					// (a property only an AnimatedSprite2D has, of another node: the game's member by that name, actor.animation)
					boolean shadow = e.s.equals("animation") && !"AnimatedSprite2D".equals(godotClass(e.a, 0));
					if (instMember(e.s, shadow)) { globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][" + GodotDraft.quote(e.s) + "]", typeOfDataMember(e.s), 9, recv.calls); }
					// (not a node's property: the member of the one node script that has it, game.boss_hp)
					// (a node of the scenes with no script, $WorldEnvironment.environment: its own property, not a script's member)
					Mi gm = scriptlessNode(recv.c) ? null : nodeMember(e.s, shadow);
					if (gm != null) return memberValue(gm, null);
					return new X("gdNGet(" + recv.c + ", " + GodotDraft.quote(e.s) + ")", np(e.s, dimOf(e.a)), 9, recv.calls);
				case "Style": return new X(at(recv) + "[" + GodotDraft.quote(e.s) + "]", styleProp(e.s), 9, recv.calls);
				case "Json": if (e.s.equals("data")) return new X(recv.c, "?", 9, recv.calls); throw new No("a JSON's " + e.s);
				case "Theme": globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][" + GodotDraft.quote(e.s) + "]", e.s.equals("default_font_size") ? "int" : "?", 9, recv.calls);
				case "?":
					if (memberOfSomeData(e.s) || e.s.matches(three ? "[xyz]" : "[xy]")) return new X("gdProp(" + recv.c + ", " + GodotDraft.quote(e.s) + ")", typeOfDataMember(e.s), 9, recv.calls);
					if (signalNamed(e.s) != null) return new X("", "Signal:" + signalNamed(e.s), 9);
					if (recv.c.isEmpty()) throw new No("a member of what is not known");
					// (a dictionary or an object of the game: their numbers; an array, an input event: its key)
					return new X("gdProp(" + recv.c + ", " + GodotDraft.quote(e.s) + ")", "?", 9, recv.calls);
				default:
					throw new No("a " + t + "'s " + e.s);
			}
		}

		/** An expression something can be indexed in (a variable or an element: else a temporary) */
		String at(X x) {
			if (x.c.matches(Platform.get().regex("[\\p{L}_][\\p{L}\\p{N}_]*(\\[[^\\[\\]]*(\\[[^\\[\\]]*\\][^\\[\\]]*)*\\])*"))) return x.c;
			String t = temp();
			pre.add("put " + x.c + " into " + t);
			return t;
		}

		X index(GdParse.E e) {
			X recv = ex(e.a);
			X i = ex(e.b);
			// (a node of an array of nodes: its key)
			if (recv.ty.equals("Array<Node>") && recv.c.startsWith("\"")) {
				if (!recv.c.matches("\"[^\"]*\"")) throw new No("an array of nodes");
				String base = recv.c.substring(0, recv.c.length() - 1);
				if (i.c.matches("\\d+")) return new X(base + "[" + i.c + "]\"", "Node", 9);
				return new X(base + "[\" & " + paren(i, 5) + " & \"]\"", "Node", 4, i.calls);
			}
			if (recv.ty.equals("String")) return new X("(char " + paren(i, 5) + " + 1 of " + recv.c + ")", "String", 9, recv.calls || i.calls);
			if (recv.ty.equals("Vector2") || recv.ty.equals("Vector3") || recv.ty.equals("Color") || recv.ty.equals("Rect2")) return new X("(item " + paren(i, 5) + " + 1 of " + recv.c + ")", "float", 9);
			if (recv.c.isEmpty()) {
				// (an enum, or a class's const dictionary)
				throw new No("an index of " + recv.ty);
			}
			String a = at(recv);
			if (recv.ty.equals("Dict")) { globals.add("gdObjects"); return new X("gdObjects[" + a + "][" + i.c + "]", "?", 9, recv.calls || i.calls); }
			// (a value whose type is not known: an array, a dictionary or a text, seen when it runs)
			if (recv.ty.equals("?")) return new X("gdAt(" + a + ", " + index(i, a) + ")", "?", 9, recv.calls || i.calls);
			return new X(a + "[" + index(i, a) + "]", elem(recv.ty), 9, recv.calls || i.calls);
		}

		/** An index: a negative number counts from the end */
		String index(X i, String of) {
			if (i.c.matches("-\\d+")) return "gdLen(" + of + ") - " + i.c.substring(1);
			return i.c;
		}

		X is(GdParse.E e) {
			X a = ex(e.a);
			String t = e.s;
			String kind = switch (t) {
				case "InputEventKey" -> "key"; case "InputEventMouseButton" -> "mousebutton"; case "InputEventMouseMotion" -> "mousemotion";
				case "InputEventAction" -> "action"; case "InputEventScreenTouch" -> "touch"; case "InputEventJoypadButton" -> "joybutton";
				case "InputEventScreenDrag" -> "drag"; case "InputEventJoypadMotion" -> "joymotion"; default -> null; };
			if (kind != null) { if (kind.equals("mousebutton")) r.mouse = true; return new X("(" + at(a) + "[\"kind\"] is " + GodotDraft.quote(kind) + ")", "bool", 9, a.calls); }
			switch (t) {
				case "int": case "float": return new X("(" + a.c + " is a number)", "bool", 9, a.calls);
				case "String": case "StringName": return new X("(" + a.c + " is not an array)", "bool", 9, a.calls);
				case "Array": return new X("(" + a.c + " is an array)", "bool", 9, a.calls);
				case "Dictionary": return new X("gdIsA(" + a.c + ", \"Dict\")", "bool", 9, a.calls);
				case "bool": return new X("(" + a.c + " is among the items of \"true,false\")", "bool", 9, a.calls);
				// (a vector, a colour, a rectangle: so many numbers)
				case "Vector2": case "Vector2i": return new X("gdIsNums(" + a.c + ", 2)", "bool", 9, a.calls);
				case "Vector3": case "Vector3i": return new X("gdIsNums(" + a.c + ", 3)", "bool", 9, a.calls);
				case "Color": return new X("(gdIsNums(" + a.c + ", 4) or gdIsNums(" + a.c + ", 3))", "bool", 9, a.calls);
				case "Rect2": case "Rect2i": return new X("gdIsNums(" + a.c + ", 4)", "bool", 9, a.calls);
				default:
			}
			Ci k = classNamed(t, c);
			if (k != null && k.data) return new X("gdIsA(" + a.c + ", " + GodotDraft.quote(k.prefix) + ")", "bool", 9, a.calls);
			if (k != null && nodeBase(k) != null) return new X("gdNIs(" + a.c + ", " + GodotDraft.quote(k.prefix) + ")", "bool", 9, a.calls);
			if (ty(t, c).equals("Node") && !a.c.startsWith("\"")) return new X("gdNIs(" + a.c + ", " + GodotDraft.quote(t) + ")", "bool", 9, a.calls);
			if (ty(t, c).equals("Node") || t.equals("InputEvent")) return new X("(" + a.c + " is not empty)", "bool", 9, a.calls);
			throw new No("is " + t);
		}

		X bin(GdParse.E e) {
			String op = e.s;
			// (a node or a script as a value: whether it is there yet, == null, is not known here)
			for (GdParse.E side : new GdParse.E[]{e.a, e.b})
				if (side != null && (side.k.equals("name") || side.k.equals("attr")) && typeOnly(side).matches("(One|Cls|G):.*|GObj") && !nodeish(typeOnly(side))) throw new No("a node or a script compared");
			if (op.equals("and") || op.equals("or")) {
				X a = bool(ex(e.a));
				List<String> keep = pre;
				pre = new ArrayList<>();
				X b = bool(ex(e.b));
				List<String> pb = pre;
				pre = keep;
				if (pb.isEmpty() && !b.calls) return new X(paren(a, op.equals("and") ? 2 : 1) + " " + op + " " + paren(b, op.equals("and") ? 3 : 2), "bool", op.equals("and") ? 2 : 1, a.calls);
				// (HyperZebraTalk works out both sides: a right side that calls the game's handlers goes in an if)
				String t = temp();
				pre.add("put " + a.c + " into " + t);
				pre.add(op.equals("and") ? "if " + t + " then" : "if not " + t + " then");
				for (String l : pb) pre.add("  " + l);
				pre.add("  put " + b.c + " into " + t);
				pre.add("end if");
				return new X(t, "bool", 9, true);
			}
			X a = ex(e.a), b = ex(e.b);
			boolean calls = a.calls || b.calls;
			// (three and four numbers are kept and read, not worked out)
			if ("+-*/%".contains(op) && op.length() == 1)
				for (X v : new X[] {a, b}) if (v.ty.equals("Vector4") || v.ty.equals("Vector3") && op.equals("%")) throw new No("a " + v.ty + " worked out");
			// (three numbers: GODOT-NODES-SPEC-ja.md §13.2)
			if (op.equals("*") && a.ty.equals("Bas3") && b.ty.equals("Bas3")) return new X("gdBasMul(" + a.c + ", " + b.c + ")", "Bas3", 9, calls);
			if (op.equals("*") && a.ty.equals("Xf3") && b.ty.equals("Xf3")) return new X("gdXf3Mul(" + a.c + ", " + b.c + ")", "Xf3", 9, calls);
			if ("+-*/".contains(op) && op.length() == 1 && (a.ty.equals("Vector3") || b.ty.equals("Vector3")) && !a.ty.equals("String") && !b.ty.equals("String")) {
				if (a.ty.equals("Bas3") && op.equals("*")) return new X("gdBasXf(" + a.c + ", " + b.c + ")", "Vector3", 9, calls);
				if (a.ty.equals("Xf3") && op.equals("*")) return new X("gdXf3Point(" + a.c + ", " + b.c + ")", "Vector3", 9, calls);
				String fn = switch (op) { case "+" -> "gdV3Add"; case "-" -> "gdV3Sub"; case "*" -> "gdV3Mul"; default -> "gdV3Div"; };
				return new X(fn + "(" + a.c + ", " + b.c + ")", "Vector3", 9, calls);
			}
			switch (op) {
				case "+":
					if (a.ty.equals("String") || b.ty.equals("String")) return new X(paren(a, 4) + " & " + paren(b, 5), "String", 4, calls);
					if (a.ty.equals("Vector2") || b.ty.equals("Vector2")) return new X("gdVAdd(" + a.c + ", " + b.c + ")", "Vector2", 9, calls);
					if (a.ty.startsWith("Array") || b.ty.startsWith("Array")) return new X("gdConcat(" + a.c + ", " + b.c + ")", a.ty.startsWith("Array") ? a.ty : b.ty, 9, calls);
					// (values whose type is not known, a dictionary's: numbers, vectors, arrays or texts, seen when it runs)
					if (loose(a, b, false)) return new X("gdAdd(" + a.c + ", " + b.c + ")", "?", 9, calls);
					return new X(paren(a, 5) + " + " + paren(b, 6), sum(a, b), 5, calls);
				case "-":
					if (a.ty.equals("Vector2") || b.ty.equals("Vector2")) return new X("gdVSub(" + a.c + ", " + b.c + ")", "Vector2", 9, calls);
					if (loose(a, b, false)) return new X("gdSub(" + a.c + ", " + b.c + ")", "?", 9, calls);
					return new X(paren(a, 5) + " - " + paren(b, 6), sum(a, b), 5, calls);
				case "*":
					// (a Transform2D times a point, the points of an array, another transform)
					if (a.ty.equals("Xf")) {
						if (b.ty.equals("Xf")) return new X("gdXfMul(" + a.c + ", " + b.c + ")", "Xf", 9, calls);
						if (b.ty.startsWith("Array")) return new X("gdXfPoints(" + a.c + ", " + b.c + ")", b.ty, 9, calls);
						return new X("gdXfPoint(" + a.c + ", " + b.c + ")", "Vector2", 9, calls);
					}
					if (a.ty.equals("Vector2") || b.ty.equals("Vector2")) return new X("gdVMul(" + a.c + ", " + b.c + ")", "Vector2", 9, calls);
					// (two colours: each of their four values, Color.WHITE * Color(1, 1, 1, 0.5))
					if ((a.ty.equals("Color") || a.ty.equals("Vector4")) && b.ty.equals(a.ty)) return new X("gdV4Mul(" + a.c + ", " + b.c + ")", a.ty, 9, calls);
					if (a.ty.equals("String") && b.ty.equals("int")) return new X("gdRepeat(" + a.c + ", " + b.c + ")", "String", 9, calls);
					if (loose(a, b, true)) return new X("gdMul(" + a.c + ", " + b.c + ")", "?", 9, calls);
					return new X(paren(a, 6) + " * " + paren(b, 7), sum(a, b), 6, calls);
				case "/":
					if (a.ty.equals("Vector2")) return new X("gdVDiv(" + a.c + ", " + b.c + ")", "Vector2", 9, calls);
					if (a.ty.equals("?")) return new X("gdDiv(" + a.c + ", " + b.c + ")", "?", 9, calls);
					if (a.ty.equals("int") && b.ty.equals("int")) return new X(paren(a, 6) + " div " + paren(b, 7), "int", 6, calls);
					return new X(paren(a, 6) + " / " + paren(b, 7), "float", 6, calls);
				case "%":
					if (a.ty.equals("String")) return format(e.a, a, e.b);
					// (a value whose type is not known: a text is formatted, a number's remainder)
					if (a.ty.equals("?")) return new X("gdPercent(" + a.c + ", " + b.c + ")", "?", 9, calls);
					return new X(paren(a, 6) + " mod " + paren(b, 7), sum(a, b), 6, calls);
				case "**": return new X(paren(a, 7) + " ^ " + paren(b, 8), "float", 7, calls);
				case "==": case "!=": {
					String o = op.equals("==") ? "=" : "<>";
					if (a.ty.startsWith("Array") || a.ty.equals("Dict") || b.ty.startsWith("Array") || b.ty.equals("Dict"))
						return new X((op.equals("!=") ? "not " : "") + "gdSame(" + a.c + ", " + b.c + ")", "bool", op.equals("!=") ? 8 : 9, calls);
					return new X(paren(a, 4) + " " + o + " " + paren(b, 4), "bool", 3, calls);
				}
				case "<": case ">": case "<=": case ">=":
					return new X(paren(a, 4) + " " + op + " " + paren(b, 4), "bool", 3, calls);
				case "in":
					if (b.ty.equals("String")) return new X("(" + paren(b, 4) + " contains " + paren(a, 4) + ")", "bool", 9, calls);
					if (b.ty.equals("Dict")) return new X("gdHas(" + b.c + ", " + a.c + ")", "bool", 9, calls);
					// (in a list of numbers written out: the numbers themselves, no array made each time)
					String nums = numberItems(b.c);
					if (nums != null) return new X("gdInNums(" + a.c + ", \"" + nums + "\")", "bool", 9, calls);
					return new X("gdIn(" + a.c + ", " + b.c + ")", "bool", 9, calls);
				// (the bits of two whole numbers, §12)
				case "&": return new X("gdBits(" + a.c + ", " + b.c + ", 1)", "int", 9, calls);
				case "|": return new X("gdBits(" + a.c + ", " + b.c + ", 2)", "int", 9, calls);
				case "^": return new X("gdBits(" + a.c + ", " + b.c + ", 3)", "int", 9, calls);
				case "<<": return new X("(" + paren(a, 6) + " * 2 ^ " + paren(b, 8) + ")", "int", 9, calls);
				case ">>": return new X("(" + paren(a, 6) + " div 2 ^ " + paren(b, 8) + ")", "int", 9, calls);
				default: throw new No("the operator " + op);
			}
		}

		/** Whether an operator works on a value whose type is not known (a vector there is seen when it runs): + and - with a
		 *  number on one side are of numbers (GDScript adds no number to a vector), * may scale a vector by one */
		boolean loose(X a, X b, boolean scales) {
			if (!a.ty.equals("?") && !b.ty.equals("?")) return false;
			if (a.ty.equals("String") || b.ty.equals("String")) return false;
			if (num(a.ty) && num(b.ty)) return false;
			return scales || !(num(a.ty) || num(b.ty));
		}

		/** "fmt" % args: the format's pieces joined (a format not written in the script: gdFormat) */
		X format(GdParse.E fe, X f, GdParse.E argsE) {
			List<X> args = new ArrayList<>();
			if (argsE.k.equals("arr")) for (GdParse.E x : argsE.l) args.add(ex(x));
			else args.add(ex(argsE));
			if (!fe.k.equals("str")) {
				List<String> xs = new ArrayList<>();
				for (X x : args) xs.add(x.c);
				return new X("gdFormat(" + f.c + ", " + String.join(", ", xs) + ")", "String", 9);
			}
			String fmt = fe.s;
			List<String> parts = new ArrayList<>();
			StringBuilder lit = new StringBuilder();
			int ai = 0;
			Matcher m = Pattern.compile("%([-+0 ]*)(\\d+|\\*)?(?:\\.(\\d+|\\*))?([sdifxXocv%])").matcher(fmt);
			int last = 0;
			while (m.find()) {
				lit.append(fmt, last, m.start());
				last = m.end();
				String type = m.group(4);
				if (type.equals("%")) { lit.append('%'); continue; }
				if ("*".equals(m.group(2)) || "*".equals(m.group(3))) throw new No("a format with *");
				if (ai >= args.size()) throw new No("a format with too few values");
				X a = args.get(ai++);
				if (lit.length() > 0) { parts.add(hzText(lit.toString())); lit.setLength(0); }
				String flags = m.group(1), width = m.group(2) == null ? "" : m.group(2), prec = m.group(3);
				boolean plainSpec = flags.isEmpty() && width.isEmpty() && prec == null;
				switch (type) {
					case "s": case "v":
						parts.add(plainSpec ? (a.ty.equals("String") || num(a.ty) ? paren(a, 5) : "gdStr(" + a.c + ")")
							: "format(" + GodotDraft.quote("%" + flags + width + (prec == null ? "" : "." + prec) + "s") + ", gdStr(" + a.c + "))");
						break;
					case "d": case "i":
						parts.add(plainSpec ? (a.ty.equals("int") ? paren(a, 5) : "trunc(" + a.c + ")")
							: "format(" + GodotDraft.quote("%" + flags + width + "d") + ", trunc(" + a.c + "))");
						break;
					case "f":
						parts.add("format(" + GodotDraft.quote("%" + flags + width + "." + (prec == null ? "6" : prec) + "f") + ", " + a.c + ")");
						break;
					case "x": case "X": case "o":
						parts.add("format(" + GodotDraft.quote("%" + flags + width + type) + ", trunc(" + a.c + "))");
						break;
					case "c":
						parts.add("numToChar(" + a.c + ")");
						break;
					default: throw new No("a format %" + type);
				}
			}
			lit.append(fmt.substring(last));
			if (lit.length() > 0) parts.add(hzText(lit.toString()));
			if (ai != args.size()) throw new No("a format with too many values");
			if (parts.isEmpty()) return new X("\"\"", "String", 9);
			return new X(String.join(" & ", parts), "String", parts.size() == 1 ? 9 : 4);
		}

		/** A value as true or false (Godot: 0, "", [] and null are false) */
		X bool(X x) {
			// (a node's value read at run time: empty when nothing set it, Godot's false)
			if (x.ty.equals("bool") && x.c.startsWith("gdNGet(") && oneCall(x.c)) return new X("(" + x.c + " is true)", "bool", 9, x.calls);
			if (x.ty.equals("bool")) return x;
			// (whether a Godot object or a node made by a script is there: not known here)
			if (x.ty.equals("GObj") || x.ty.matches("(One|Cls):.*")) throw new No("whether an object is there");
			return new X("gdTrue(" + x.c + ")", "bool", 9, x.calls);
		}

		/** Whether c is only an object's member, gdObjects[…][…] (quotes skipped) */
		boolean memberRead(String c) {
			if (!c.startsWith("gdObjects[")) return false;
			int depth = 0;
			boolean q = false;
			for (int i = "gdObjects".length(); i < c.length(); i++) {
				char ch = c.charAt(i);
				if (ch == '"') q = !q;
				else if (q) continue;
				else if (ch == '[') depth++;
				else if (ch == ']') depth--;
				else if (depth == 0) return false;
			}
			return depth == 0 && !q;
		}

		/** Whether c is one call: its first bracket closes at its end (quotes skipped) */
		boolean oneCall(String c) {
			int depth = 0, open = c.indexOf('(');
			boolean q = false;
			if (open < 0 || !c.endsWith(")")) return false;
			for (int i = open; i < c.length(); i++) {
				char ch = c.charAt(i);
				if (ch == '"') q = !q;
				else if (!q && ch == '(') depth++;
				else if (!q && ch == ')' && --depth == 0) return i == c.length() - 1;
			}
			return false;
		}

		boolean nodeKey(X x) { return x.c.startsWith("\"") || x.c.matches(Platform.get().regex("[\\p{L}_][\\p{L}\\p{N}_]*")) || x.c.startsWith("gdObjects[") || x.c.startsWith("gdNodes["); }

		/** The class of a node under the root of a scene the scripts instance whose root's script is k (its path from the root), or null */
		String instChildClass(Ci k, String p) {
			for (Map.Entry<String, List<GodotText.Section>> e : instScenes.entrySet()) {
				Map<String, String> ext = new HashMap<>();
				for (GodotText.Section sec : e.getValue()) if (sec.tag.equals("ext_resource") && sec.attr("id") != null && sec.attr("path") != null) ext.put(sec.attr("id"), sec.attr("path"));
				boolean mine = false;
				for (GodotText.Section sec : e.getValue()) {
					if (!sec.tag.equals("node")) continue;
					String par = sec.attr("parent"), name = sec.attr("name");
					if (par == null) { mine = k.key.equals(extOf(sec.props.get("script"), ext)); if (!mine) break; continue; }
					if ((par.equals(".") ? name : par + "/" + name).equals(p)) return sec.attr("type");
				}
			}
			return null;
		}

		/** A key the scripts name a node by: the node the card's scene made of it as the card opened (gdNodes), when the scene has it (§9.6) */
		X keyRef(String k, String ty) {
			if (k == null || !sceneKeys.containsKey(k)) return new X(GodotDraft.quote(k), ty, 9);
			globals.add("gdNodes");
			return new X("gdNodes[" + GodotDraft.quote(k) + "]", ty, 9);
		}

		// -------------------------------------------------------------------------------------------- calls

		/** A call as a statement: the command, "" for one that does nothing here */
		String command(GdParse.E e) {
			X x = call(e, true);
			if (x.ty.equals("cmd")) return x.c;
			if (x.c.isEmpty()) return "";
			if (x.ty.equals("void")) return x.c;
			return x.calls ? "get " + x.c : "";
		}

		/** A call; in a statement (stmt) a handler without a value comes back as a command (type "cmd") */
		X call(GdParse.E e, boolean stmt) {
			GdParse.E f = e.a;
			List<GdParse.E> as = e.l;
			if (f.k.equals("name")) return callName(e, f.s, as, stmt);
			if (f.k.equals("attr")) return callAttr(e, f, as, stmt);
			throw new No("a call of " + f.k);
		}

		List<X> args(List<GdParse.E> as) {
			List<X> out = new ArrayList<>();
			for (GdParse.E a : as) out.add(ex(a));
			return out;
		}

		String join(List<X> xs) {
			List<String> s = new ArrayList<>();
			for (X x : xs) s.add(x.c);
			return String.join(", ", s);
		}

		boolean calls(List<X> xs) { for (X x : xs) if (x.calls) return true; return false; }

		/** A handler of the game called with the script's arguments: arrays it changes are put back where they came from */
		X handlerCall(Fi fi, String self, List<GdParse.E> as, boolean stmt) {
			List<X> xs = args(as);
			List<String> back = new ArrayList<>();
			for (int i : fi.refs) {
				if (i >= as.size()) continue;
				try {
					List<String> keep = pre;
					pre = new ArrayList<>();
					String cont = container(as.get(i));
					boolean clean = pre.isEmpty();
					pre = keep;
					if (!clean) continue;
					globals.add("gdRef" + (i + 1));
					// (a function that only appends to it, given a variable of this function: given nothing, what it appended
					// appended here; giving the array and taking it back went through all of it on every call)
					if (fi.appendOnly.contains(i) && cont.matches("[A-Za-z]\\w*") && as.get(i).k.equals("name") && once(as, as.get(i).s)) {
						xs.set(i, new X("empty", "Array", 9));
						String k = temp();
						back.add("repeat with " + k + " = 0 to gdLen(gdRef" + (i + 1) + ") - 1");
						back.add("  if " + cont + "[0] is empty then");
						back.add("    put gdRef" + (i + 1) + "[" + k + "] into " + cont + "[gdLen(" + cont + ")]");
						back.add("  else");
						back.add("    put gdRef" + (i + 1) + "[" + k + "] into " + cont + "[the number of elements of " + cont + "]");
						back.add("  end if");
						back.add("end repeat");
						continue;
					}
					back.add("put gdRef" + (i + 1) + " into " + cont);
				} catch (No n) { /* (a value made here: nothing to put back) */ }
			}
			if (back.isEmpty()) return handlerCallX(fi, self, xs, stmt);
			List<String> ps = new ArrayList<>();
			if (fi.method) { if (self == null) throw new No("a method without its object"); ps.add(self); }
			for (X x : xs) ps.add(x.c);
			String a = String.join(", ", ps);
			if (fi.returns) {
				String t = temp();
				pre.add("put " + fi.handler + "(" + a + ") into " + t);
				pre.addAll(back);
				return stmt ? new X("", "cmd", 9, true) : new X(t, fi.f.ret != null ? ty(fi.f.ret, fi.owner) : "?", 9, true);
			}
			pre.add(fi.handler + (a.isEmpty() ? "" : " " + a));
			pre.addAll(back);
			return stmt ? new X("", "cmd", 9, true) : new X("empty", "?", 9, true);
		}

		/** The name given once among a call's arguments */
		boolean once(List<GdParse.E> as, String name) {
			int n = 0;
			for (GdParse.E a : as) if (a.k.equals("name") && name.equals(a.s)) n++;
			return n == 1;
		}

		/** A handler of the game called */
		X handlerCallX(Fi fi, String self, List<X> xs, boolean stmt) {
			List<String> ps = new ArrayList<>();
			if (fi.method) { if (self == null) throw new No("a method without its object"); ps.add(self); }
			for (X x : xs) ps.add(x.c);
			String a = String.join(", ", ps);
			if (fi.returns) {
				String rt = fi.f.ret != null ? ty(fi.f.ret, fi.owner) : "?";
				return new X(fi.handler + "(" + a + ")", rt, 9, true);
			}
			if (stmt) return new X(fi.handler + (a.isEmpty() ? "" : " " + a), "cmd", 9, true);
			// (a handler without a value in an expression: called first, its value empty)
			pre.add(fi.handler + (a.isEmpty() ? "" : " " + a));
			return new X("empty", "?", 9, true);
		}

		X callName(GdParse.E e, String n, List<GdParse.E> as, boolean stmt) {
			if (find(n) != null) throw new No("a local called");
			Fi fi = fnOf(c, n);
			if (fi != null) return handlerCall(fi, fi.method ? (self ? "gdSelf" : null) : null, as, stmt);
			switch (n) {
				case "preload": case "load": {
					// (a constant's path: as if written there)
					if (as.size() == 1 && as.get(0).k.equals("name")) {
						String g = glob(as.get(0), 0);
						if (g != null && g.startsWith("res://") && !g.contains("*")) as = List.of(new GdParse.E("str", g, as.get(0).line));
					}
					// (a sound: one of the stack's sounds, the import makes them; a path made as it runs: the folder's sounds)
					if (as.size() == 1 && as.get(0).k.equals("str") && as.get(0).s.matches("(?i)res://.*\\.(wav|ogg|mp3)")) {
						r.sounds.add(as.get(0).s);
						return new X("gdAudioFile(" + GodotDraft.quote(as.get(0).s) + ")", "Wav", 9, true);
					}
					if (as.size() == 1 && !as.get(0).k.equals("str")) {
						String folder = soundFolder(as.get(0));
						if (folder != null) {
							X p = ex(as.get(0));
							r.soundFolders.add(folder);
							return new X("gdAudioFile(" + p.c + ")", "Wav", 9, true);
						}
						// (a picture's path made as the script runs: the pictures of the folder it can name)
						// (and one of two: load(A if c else B), each a picture)
						List<String> gs = globs(as.get(0), 0);
						boolean pics = gs != null && !gs.isEmpty();
						if (pics) for (String g : gs) pics &= pictureFiles(g);
						if (pics) return new X(ex(as.get(0)).c, "Tex", 9);
					}
					if (as.size() == 1 && as.get(0).k.equals("str")) {
						Ci k = classes.get(as.get(0).s);
						if (k != null) return new X("", (k.data ? "Cls:" : "One:") + k.key, 9);
						// (a picture: its path, the stack's property that holds it written by the import)
						if (as.get(0).s.matches("(?i)res://.*\\.(png|jpe?g|webp|svg|bmp|tga)")) {
							r.pictures.computeIfAbsent(as.get(0).s, p -> "gdPicture" + (r.pictures.size() + 1));
							return new X(GodotDraft.quote(as.get(0).s), "Tex", 9);
						}
						// (a font file: its family, the stack's own font the import puts in)
						if (as.get(0).s.matches("(?i)res://.*\\.(ttf|otf|woff2?)")) {
							String fam = fontFamily(as.get(0).s);
							if (fam != null) return new X(GodotDraft.quote(fam), "Font", 9);
						}
						// (a shader: its path, a material keeps it; the picture it draws is not made, GODOT-NODES-SPEC-ja.md §9.3)
						if (as.get(0).s.matches("(?i)res://.*\\.gdshader")) return new X(GodotDraft.quote(as.get(0).s), "Shader", 9);
						// (a theme or a style of a .tres file: made by a function of the stack's script, GODOT-NODES-SPEC-ja.md §7.4)
						if (as.get(0).s.matches("(?i)res://.*\\.(tres|res)")) {
							String h = resource(as.get(0).s);
							if (h != null) return new X(h + "()", resourceTypes.get(as.get(0).s), 9);
						}
						// (a scene the scripts instance: its path, §13.2)
						if (instScenes.containsKey(as.get(0).s)) return new X(GodotDraft.quote(as.get(0).s), "Scene", 9);
						throw new No("a resource loaded"); // (a sound, a scene: Godot's objects)
					}
					throw new No("load");
				}
				case "add_child":
					// (a sound player made here is not a part: it plays with play)
					if (as.size() >= 1 && typeOnly(as.get(0)).equals("Plr")) return new X("", "cmd", 9);
					if (nodeBase(c) != null && c.autoload == null) { X s = node(selfNode(), n, args(as), stmt); if (s != null) return s; }
					throw new No("add_child");
				case "get_node": case "get_node_or_null": {
					if (as.size() == 1 && as.get(0).k.equals("str")) return nodePath(as.get(0).s);
					throw new No(n);
				}
				case "emit_signal": {
					if (as.isEmpty() || !as.get(0).k.equals("str")) throw new No("emit_signal");
					String sig = null;
					for (Ci k = c; k != null && sig == null; k = k.parent) if (k.c.signals.containsKey(as.get(0).s)) sig = k.prefix + "|" + as.get(0).s;
					if (sig == null) throw new No("a signal");
					if (c.inst) return nodeSignal(selfNode(), as.get(0).s, "emit", as.subList(1, as.size()), stmt);
					return emit(sig, args(as.subList(1, as.size())), stmt);
				}
				case "print": case "prints": case "printt": case "print_debug": case "push_error": case "push_warning": case "printerr": case "print_rich": {
					List<X> xs = args(as);
					List<String> s = new ArrayList<>();
					for (X x : xs) s.add(x.ty.equals("String") ? paren(x, 5) : "gdStr(" + x.c + ")");
					String sep = n.equals("prints") ? " && " : n.equals("printt") ? " & tab & " : " & ";
					return new X("gdPrint " + (s.isEmpty() ? "empty" : String.join(sep, s)), "cmd", 9);
				}
				case "get_global_mouse_position": case "get_local_mouse_position": return new X("the mouseLoc", "Vector2", 9);
				case "get_viewport": return new X("", "Viewport", 9);
				case "is_node_ready": case "is_inside_tree": case "is_visible_in_tree": return new X("true", "bool", 9);
				case "error_string": { X x = args(as).get(0); return new X("(\"error \" & " + paren(x, 5) + ")", "String", 9, x.calls); }
				case "queue_redraw": case "update":
					if (stmt) return new X("gdRedraw", "cmd", 9);
					throw new No(n);
				case "draw_set_transform": {
					if (!stmt) throw new No(n);
					List<X> xs = args(as);
					return new X("gdDrawSetXf " + join(xs), "cmd", 9, calls(xs));
				}
				case "draw_rect": case "draw_circle": case "draw_line": case "draw_dashed_line": case "draw_polyline": case "draw_multiline":
				case "draw_colored_polygon": case "draw_polygon": case "draw_arc": case "draw_string": case "draw_texture": case "draw_texture_rect":
				case "draw_texture_rect_region": case "draw_style_box": case "draw_string_outline": {
					if (!stmt) throw new No(n);
					if (n.equals("draw_texture_rect_region") && as.size() >= 3) cellSize(as.get(2));
					return draw(n, args(as));
				}
				// (the step's time: gdFrame keeps it)
				case "get_process_delta_time": case "get_physics_process_delta_time":
					stepTime = true;
					globals.add("gdDt");
					return new X("gdDt", "float", 9);
				case "get_world_2d": if (as.isEmpty()) return new X("\"world2d\"", "W2D", 9); throw new No(n);
				case "set_process": case "set_physics_process": case "set_process_input": case "set_process_unhandled_input":
				case "randomize": case "seed": case "accept_event": case "reset_physics_interpolation":
					if (stmt) return new X("", "cmd", 9);
					throw new No(n);
				case "hide": case "show": {
					if (attachedPath(c) == null && nodeBase(c) != null && c.autoload == null) return node(selfNode(), n, args(as), stmt);
					X me = nodePath(".");
					if (stmt && me.c.startsWith("gdNodes[")) return new X("gdNSet " + me.c + ", \"visible\", " + n.equals("show"), "cmd", 9);
					if (stmt) return new X("gdSetVisible " + me.c + ", " + n.equals("show"), "cmd", 9);
					throw new No(n);
				}
				case "is_instance_valid": {
					X a = ex(as.get(0));
					if (a.ty.equals("Tween")) return new X("gdTwValid(" + a.c + ")", "bool", 9, a.calls);
					if (nodeish(a.ty) && !a.c.startsWith("\"")) return new X("gdNValid(" + a.c + ")", "bool", 9, a.calls);
					// (an autoload: always there; a value that holds one, its node's path)
					if (a.ty.startsWith("One:") && classes.get(a.ty.substring(4)) != null && classes.get(a.ty.substring(4)).autoload != null)
						return a.c.isEmpty() || a.c.equals("\"\"") ? new X("true", "bool", 9) : new X("gdNValid(" + a.c + ")", "bool", 9, a.calls);
					if (a.ty.equals("GObj") || a.ty.matches("(One|Cls):.*")) throw new No("whether an object is there");
					return new X("(" + a.c + " is not empty)", "bool", 9, a.calls);
				}
				case "Callable": if (as.isEmpty()) return new X("empty", "Callable", 9); throw new No("Callable(…)");
				case "range": { List<X> xs = args(as); return new X("gdRange(" + join(xs) + ")", "Array<int>", 9, calls(xs)); }
				case "super": throw new No("super()");
				default:
			}
			if (GODOT_TYPES.contains(n)) return construct(n, args(as));
			X b = builtin(n, args(as));
			if (b != null) return b;
			// (a method of the node the script is on: add_child, create_tween, get_children…; an AnimatedSprite2D's, a Timer's, an AnimationPlayer's)
			if (nodeBase(c) != null && c.autoload == null) {
				String base = nodeBase(c);
				if (base.equals("AnimatedSprite2D") && SPRITE_METHODS.contains(n)) { X sp = sprite(selfNode(), n, args(as), stmt); if (sp != null) return sp; }
				if (base.equals("Timer")) { X tm = timer(selfNode(), n, args(as), stmt); if (tm != null) return tm; }
				if (base.equals("TileMapLayer")) { X tl = tiles(selfNode(), base, n, args(as), stmt); if (tl != null) return tl; }
				if (base.equals("NavigationAgent2D")) { X ag = agent(selfNode(), n, args(as), stmt); if (ag != null) return ag; }
				if (base.equals("AnimationPlayer")) { X ap = animPlayer(selfNode(), n, args(as), stmt); if (ap != null) return ap; }
				// (a 3D node's own: look_at, rotate_y, get_world_3d…, §13)
				if (three) { X t3 = space(selfNode(), base, n, args(as), stmt); if (t3 != null) return t3; }
				X s = node(selfNode(), n, args(as), stmt);
				if (s != null) return s;
			}
			throw new No("a function " + n);
		}

		/** The part of a picture draw_texture_rect_region draws, Rect2(x, y, 16, 16): its size, the cells the import cuts (§12) */
		void cellSize(GdParse.E src) {
			if (!src.k.equals("call") || !src.a.is("name", "Rect2") && !src.a.is("name", "Rect2i") || src.l.size() != 4) return;
			GdParse.E w = src.l.get(2), h = src.l.get(3);
			if (!w.k.equals("num") || !h.k.equals("num")) return;
			try {
				int iw = (int) Double.parseDouble(w.s), ih = (int) Double.parseDouble(h.s);
				if (iw >= 1 && ih >= 1 && iw == Double.parseDouble(w.s) && ih == Double.parseDouble(h.s)) r.cells.add(iw + "x" + ih);
			} catch (NumberFormatException x) { /* (not a size) */ }
		}

		/** A draw_… call of _draw (or a function it calls): the helper that makes it a spawned shape or field (§2.2) */
		X draw(String n, List<X> xs) {
			String h = switch (n) {
				case "draw_rect" -> "gdDrawRect";
				case "draw_circle" -> "gdDrawCircle";
				case "draw_line", "draw_dashed_line" -> "gdDrawLine";
				case "draw_polyline" -> "gdDrawPolyline";
				case "draw_multiline" -> "gdDrawMultiline";
				case "draw_colored_polygon" -> "gdDrawPoly";
				case "draw_polygon" -> "gdDrawPolygon";
				case "draw_arc" -> "gdDrawArc";
				case "draw_string" -> "gdDrawString";
				case "draw_texture" -> "gdDrawTexture";
				case "draw_texture_rect_region" -> "gdDrawTextureRegion";
				case "draw_style_box" -> "gdDrawStyleBox";
				case "draw_string_outline" -> "gdDrawStringOutline";
				default -> "gdDrawTextureRect";
			};
			// (the arguments Godot has and the helper takes: draw_dashed_line's dash, the antialiasing… are left out)
			int keep = switch (n) {
				case "draw_rect", "draw_circle" -> n.equals("draw_rect") ? 4 : 5;
				case "draw_line", "draw_dashed_line" -> 4;
				case "draw_polyline", "draw_multiline" -> 3;
				case "draw_colored_polygon", "draw_polygon" -> 2;
				case "draw_arc" -> 7;
				case "draw_string" -> 7;
				case "draw_texture" -> 3;
				case "draw_style_box" -> 2;
				case "draw_string_outline" -> 8;
				default -> 4;
			};
			List<X> used = xs.size() > keep ? xs.subList(0, keep) : xs;
			return new X(h + (used.isEmpty() ? "" : " " + join(used)), "cmd", 9, calls(used));
		}

		X emit(String sig, List<X> xs, boolean stmt) {
			String h = connections.containsKey(sig) ? signalHandler(sig.split("\\|")[0], sig.split("\\|")[1]) : null;
			boolean live = liveSigs.contains(sig) && xs.size() <= 3;
			if (h == null && !live) return new X("", "cmd", 9); // (nothing connected to it in the scripts)
			if (!stmt) throw new No("an emit in an expression");
			if (!live) return new X(h + (xs.isEmpty() ? "" : " " + join(xs)), "cmd", 9, true);
			// (and the connections on its node, made when it ran: the values worked out once)
			List<String> vs = new ArrayList<>();
			for (X x : xs) {
				if (!x.calls) { vs.add(x.c); continue; }
				String t = temp();
				pre.add("put " + x.c + " into " + t);
				vs.add(t);
			}
			if (h != null) pre.add(h + (vs.isEmpty() ? "" : " " + String.join(", ", vs)));
			callUsed = true;
			List<String> es = new ArrayList<>(List.of(keyRef(sigNode(sig), "Node").c, GodotDraft.quote(sig.split("\\|")[1])));
			es.addAll(vs);
			return new X("gdNEmit " + String.join(", ", es), "cmd", 9, true);
		}

		X construct(String n, List<X> xs) {
			boolean calls = calls(xs);
			switch (n) {
				case "Vector2": case "Vector2i": {
					if (xs.isEmpty()) return new X("\"0,0\"", "Vector2", 9);
					if (xs.size() == 1) return new X(n.equals("Vector2i") ? "gdVInt(" + xs.get(0).c + ")" : xs.get(0).c, "Vector2", 9, calls);
					X x = xs.get(0), y = xs.get(1);
					if (n.equals("Vector2i")) { x = new X("trunc(" + x.c + ")", "int", 9); y = new X("trunc(" + y.c + ")", "int", 9); }
					if (x.c.matches("-?\\d+(\\.\\d+)?") && y.c.matches("-?\\d+(\\.\\d+)?")) return new X(GodotDraft.quote(x.c + "," + y.c), "Vector2", 9);
					return new X(paren(x, 5) + " & \",\" & " + paren(y, 5), "Vector2", 4, calls);
				}
				case "AABB": {
					if (xs.isEmpty()) return new X("\"0,0,0,0,0,0\"", "Aabb", 9);
					if (xs.size() == 2) return new X(paren(xs.get(0), 5) + " & \",\" & " + paren(xs.get(1), 5), "Aabb", 4, calls);
					if (xs.size() == 1) return new X(xs.get(0).c, "Aabb", xs.get(0).p, calls);
					throw new No("AABB");
				}
				case "Vector4": case "Vector4i": case "Vector3": case "Vector3i": {
					// (four numbers, x y z w; three, x y z: kept and read, not worked out)
					int k = n.startsWith("Vector4") ? 4 : 3;
					String ty = "Vector" + k;
					if (xs.isEmpty()) return new X(GodotDraft.quote(k == 4 ? "0,0,0,0" : "0,0,0"), ty, 9);
					// (another vector: the same numbers, whole numbers for a Vector3i: Vector3(cell), Vector3i(point.floor()))
					if (xs.size() == 1 && k == 3) return n.endsWith("i") ? new X("gdV3Map(" + xs.get(0).c + ", \"trunc\")", ty, 9, calls) : new X(xs.get(0).c, ty, xs.get(0).p, calls);
					if (xs.size() != k) throw new No(ty);
					List<String> ps = new ArrayList<>();
					boolean lit = true;
					for (X x : xs) {
						String c = n.endsWith("i") && !x.c.matches("-?\\d+") ? "trunc(" + x.c + ")" : x.c;
						if (!c.matches("-?\\d+(\\.\\d+)?")) lit = false;
						ps.add(c.equals(x.c) ? paren(x, 5) : c);
					}
					if (lit) return new X(GodotDraft.quote(String.join(",", ps)), ty, 9);
					return new X(String.join(" & \",\" & ", ps), ty, 4, calls);
				}
				// (a Basis: its x, y and z axes; a Transform3D: a basis and an origin, §13.2)
				case "Basis": {
					if (xs.isEmpty()) return new X("\"1,0,0,0,1,0,0,0,1\"", "Bas3", 9);
					if (xs.size() == 3) return new X(paren(xs.get(0), 5) + " & \",\" & " + paren(xs.get(1), 5) + " & \",\" & " + paren(xs.get(2), 5), "Bas3", 4, calls);
					if (xs.size() == 2) return new X("gdBasAxis(gdV3Norm(" + xs.get(0).c + "), " + xs.get(1).c + ")", "Bas3", 9, calls);
					throw new No("Basis");
				}
				case "Transform3D": {
					if (xs.isEmpty()) return new X("\"1,0,0,0,1,0,0,0,1,0,0,0\"", "Xf3", 9);
					if (xs.size() == 2 || xs.size() == 4) return new X(String.join(" & \",\" & ", xs.stream().map(x -> paren(x, 5)).toList()), "Xf3", 4, calls);
					throw new No("Transform3D");
				}
				case "Transform2D": {
					if (xs.isEmpty()) return new X("\"1,0,0,1,0,0\"", "Xf", 9);
					if (xs.size() == 2 && !xs.get(0).ty.equals("Vector2")) return new X("gdXfRot(" + join(xs) + ")", "Xf", 9, calls);
					if (xs.size() == 3) return new X(paren(xs.get(0), 5) + " & \",\" & " + paren(xs.get(1), 5) + " & \",\" & " + paren(xs.get(2), 5), "Xf", 4, calls);
					throw new No("Transform2D");
				}
				case "Rect2": case "Rect2i": {
					if (xs.isEmpty()) return new X("\"0,0,0,0\"", "Rect2", 9);
					if (xs.size() == 2) return new X(paren(xs.get(0), 5) + " & \",\" & " + paren(xs.get(1), 5), "Rect2", 4, calls);
					if (xs.size() == 4) {
						boolean lit = true;
						for (X x : xs) lit &= x.c.matches("-?\\d+(\\.\\d+)?");
						if (lit) return new X(GodotDraft.quote(xs.get(0).c + "," + xs.get(1).c + "," + xs.get(2).c + "," + xs.get(3).c), "Rect2", 9);
						return new X("gdRect(" + join(xs) + ")", "Rect2", 9, calls);
					}
					throw new No("Rect2");
				}
				case "Color": {
					if (xs.size() == 1 && xs.get(0).ty.equals("String")) {
						String lit = xs.get(0).c.matches("\"[^\"]*\"") ? colorOf(xs.get(0).c.substring(1, xs.get(0).c.length() - 1)) : null;
						return lit != null ? new X(GodotDraft.quote(lit), "Color", 9) : new X("gdColorHex(" + xs.get(0).c + ")", "Color", 9, calls);
					}
					if (xs.size() == 1 && xs.get(0).ty.equals("Color")) return xs.get(0);
					if (xs.size() == 3 || xs.size() == 4) {
						boolean lit = true;
						for (X x : xs) lit &= x.c.matches("-?\\d+(\\.\\d+)?");
						if (lit) return new X(GodotDraft.quote(join(xs).replace(" ", "")), "Color", 9);
						return new X("gdArrItems(" + join(xs) + ")", "Color", 9, calls);
					}
					if (xs.size() == 2) return new X("gdColorA(" + join(xs) + ")", "Color", 9, calls);
					throw new No("Color");
				}
				case "Array": return new X(xs.isEmpty() ? "empty" : xs.get(0).c, "Array", 9, calls);
				case "Dictionary": return new X(xs.isEmpty() ? "gdDict()" : "gdCopy(" + xs.get(0).c + ", false)", "Dict", 9, calls);
				case "String": return new X(xs.isEmpty() ? "\"\"" : "gdStr(" + xs.get(0).c + ")", "String", 9, calls);
				case "StringName": case "NodePath": return new X(xs.isEmpty() ? "\"\"" : xs.get(0).c, "String", 9, calls);
				case "PackedStringArray": case "PackedInt32Array": case "PackedFloat32Array": case "PackedVector2Array": case "PackedColorArray": case "PackedVector3Array":
				case "PackedInt64Array": case "PackedFloat64Array": case "PackedByteArray":
					return new X(xs.isEmpty() ? "empty" : xs.get(0).c, ty(n, c), 9, calls);
				default: throw new No(n);
			}
		}

		/** Godot's functions of its own */
		X builtin(String n, List<X> xs) {
			boolean calls = calls(xs);
			int k = xs.size();
			String a = k > 0 ? xs.get(0).c : null;
			switch (n) {
				case "str": {
					if (k == 0) return new X("\"\"", "String", 9);
					List<String> s = new ArrayList<>();
					for (X x : xs) s.add(x.ty.equals("String") || num(x.ty) ? paren(x, 5) : "gdStr(" + x.c + ")");
					return new X(String.join(" & ", s), "String", s.size() == 1 ? (xs.get(0).ty.equals("String") || num(xs.get(0).ty) ? xs.get(0).p : 9) : 4, calls);
				}
				case "int": return new X(num(xs.get(0).ty) ? "trunc(" + a + ")" : "gdInt(" + a + ")", "int", 9, calls);
				case "float": return new X(num(xs.get(0).ty) ? xs.get(0).c : "gdNum(" + a + ")", "float", num(xs.get(0).ty) ? xs.get(0).p : 9, calls);
				case "bool": return bool(xs.get(0));
				case "len": return new X(xs.get(0).ty.equals("String") ? "length(" + a + ")" : "gdLen(" + a + ")", "int", 9, calls);
				case "abs": case "absi": case "absf": return new X("abs(" + a + ")", k > 0 && xs.get(0).ty.equals("int") ? "int" : "float", 9, calls);
				case "sign": case "signi": case "signf": return new X("gdSign(" + a + ")", "int", 9, calls);
				case "min": case "mini": case "minf": case "max": case "maxi": case "maxf":
					return new X(n.substring(0, 3) + "(" + join(xs) + ")", n.endsWith("i") || allInt(xs) ? "int" : "float", 9, calls);
				case "clamp": case "clampi": case "clampf": return new X("gdClamp(" + join(xs) + ")", n.endsWith("i") || allInt(xs) ? "int" : "float", 9, calls);
				case "floor": case "floori": case "floorf":
					if (xs.size() == 1 && xs.get(0).ty.startsWith("Vector")) return new X("gdV3Map(" + a + ", \"floor\")", xs.get(0).ty, 9, calls);
					return new X("gdFloor(" + a + ")", n.equals("floorf") ? "float" : "int", 9, calls);
				case "ceil": case "ceili": case "ceilf": return new X("gdCeil(" + a + ")", n.equals("ceilf") ? "float" : "int", 9, calls);
				case "round": case "roundi": case "roundf": return new X("gdRound(" + a + ")", n.equals("roundf") ? "float" : "int", 9, calls);
				case "snapped": case "snappedf": case "snappedi": return new X("gdSnapped(" + join(xs) + ")", "float", 9, calls);
				case "sqrt": case "sin": case "cos": case "tan": case "atan": case "exp": case "asin": case "acos":
					return new X(n + "(" + a + ")", "float", 9, calls);
				case "atan2": return new X("gdAtan2(" + join(xs) + ")", "float", 9, calls);
				case "log": return new X("ln(" + a + ")", "float", 9, calls);
				case "pow": return new X(paren(xs.get(0), 7) + " ^ " + paren(xs.get(1), 8), "float", 7, calls);
				case "fmod": case "fposmod": case "posmod":
					return new X(n.equals("fmod") ? paren(xs.get(0), 6) + " mod " + paren(xs.get(1), 7) : "gdPosmod(" + join(xs) + ")", n.equals("posmod") ? "int" : "float", n.equals("fmod") ? 6 : 9, calls);
				case "wrap": case "wrapi": case "wrapf": return new X("gdWrap(" + join(xs) + ")", n.equals("wrapi") ? "int" : "float", 9, calls);
				case "lerp": case "lerpf":
					if (xs.get(0).ty.equals("Vector2")) return new X("gdVLerp(" + join(xs) + ")", "Vector2", 9, calls);
					return new X("(" + paren(xs.get(0), 5) + " + (" + xs.get(1).c + " - " + paren(xs.get(0), 6) + ") * " + paren(xs.get(2), 7) + ")", "float", 9, calls);
				case "inverse_lerp": return new X("((" + xs.get(2).c + " - " + paren(xs.get(0), 6) + ") / (" + xs.get(1).c + " - " + paren(xs.get(0), 6) + "))", "float", 9, calls);
				case "move_toward": return new X("gdMoveToward(" + join(xs) + ")", "float", 9, calls);
				case "db_to_linear": return new X("(10 ^ (" + xs.get(0).c + " / 20))", "float", 9, calls);
				case "linear_to_db": return new X("(20 * ln(" + xs.get(0).c + ") / ln(10))", "float", 9, calls);
				case "deg_to_rad": return new X("(" + paren(xs.get(0), 6) + " * pi / 180)", "float", 9, calls);
				case "rad_to_deg": return new X("(" + paren(xs.get(0), 6) + " * 180 / pi)", "float", 9, calls);
				case "randi": return new X("(random(2147483647) - 1)", "int", 9);
				case "randf": return new X("gdRandf()", "float", 9);
				case "randi_range": return new X("gdRandi(" + join(xs) + ")", "int", 9, calls);
				case "randf_range": return new X("gdRandf(" + join(xs) + ")", "float", 9, calls);
				case "is_zero_approx": return new X("(abs(" + a + ") < 0.00001)", "bool", 9, calls);
				case "is_equal_approx": return new X("(abs(" + xs.get(0).c + " - " + paren(xs.get(1), 6) + ") < 0.00001)", "bool", 9, calls);
				case "char": return new X("numToChar(" + a + ")", "String", 9, calls);
				case "smoothstep": return new X("gdSmooth(" + join(xs) + ")", "float", 9, calls);
				case "ease": if (k != 2) return null; return new X("gdAnimEase(" + join(xs) + ")", "float", 9, calls);
				case "is_finite": return new X("(" + a + " is a number)", "bool", 9, calls);
				case "is_nan": case "is_inf": return new X("false", "bool", 9, calls);
				case "typeof": throw new No("typeof");
				default: return null;
			}
		}

		X callAttr(GdParse.E e, GdParse.E f, List<GdParse.E> as, boolean stmt) {
			String m = f.s;
			GdParse.E o = f.a;
			// fn.call_deferred(), fn.call(): the handler called
			if ((m.equals("call_deferred") || m.equals("call")) && o.k.equals("name") && find(o.s) == null && fnOf(c, o.s) != null)
				return handlerCall(fnOf(c, o.s), self ? "gdSelf" : null, as, stmt);
			if (m.equals("call_deferred") && o.k.equals("attr") && o.a.k.equals("self") && fnOf(c, o.s) != null)
				return handlerCall(fnOf(c, o.s), self ? "gdSelf" : null, as, stmt);
			if (o.k.equals("self")) return callName(e, m, as, stmt);
			// (an object's method by its name: node.call_deferred("grab_focus") as node.grab_focus(), now, §12)
			if ((m.equals("call_deferred") || m.equals("call")) && !as.isEmpty() && as.get(0).k.equals("str") && as.get(0).s.matches("[A-Za-z_]\\w*")
				&& !typeOnly(o).startsWith("Callable")) {
				GdParse.E f2 = new GdParse.E("attr", as.get(0).s, f.line);
				f2.a = o;
				return callAttr(e, f2, as.subList(1, as.size()), stmt);
			}
			// (a tween's step with its settings: done at once, GODOT-NODES-SPEC-ja.md §7.6)
			// super.f()
			if (o.is("name", "super")) {
				Fi fi = c.parent == null ? null : fnOf(c.parent, m);
				if (fi == null) throw new No("super." + m);
				return handlerCall(fi, self ? "gdSelf" : null, as, stmt);
			}
			// the signals: emit, connect
			if (m.equals("emit") || m.equals("connect") || m.equals("disconnect") || m.equals("is_connected")) {
				String sig = signalOf(c, o);
				// (a signal of a class made with new(): each node's own, GODOT-NODES-SPEC-ja.md §9.1)
				Ci sk = sig == null ? null : classByPrefix(sig.split("\\|")[0]);
				if (sk != null && sk.inst) {
					X on = o.k.equals("attr") && !o.a.k.equals("self") ? ex(o.a) : selfNode();
					return nodeSignal(on, sig.split("\\|")[1], m, as, stmt);
				}
				if (sig == null && o.k.equals("attr")) {
					X ox = null;
					try { ox = ex(o.a); } catch (No n) { /* (not known) */ }
					if (ox != null && (ox.ty.startsWith("Obj:") || ox.ty.startsWith("One:") || ox.ty.startsWith("Cls:"))) {
						for (Ci k = classes.get(ox.ty.substring(4)); k != null && sig == null; k = k.parent) if (k.c.signals.containsKey(o.s)) sig = k.prefix + "|" + o.s;
					}
					if (sig == null && ox != null && nodeish(ox.ty)) return nodeSignal(ox, o.s, m, as, stmt);
					// (a tween's finished, step_finished, loop_finished, a timer's timeout: kept on it like a node's)
					if (sig == null && ox != null && (ox.ty.equals("Tween") || ox.ty.equals("SceneTreeTimer"))) return nodeSignal(ox, o.s, m, as, stmt);
				}
				// (a signal of the node the script is on: mouse_entered.connect(…))
				if (sig == null && o.k.equals("name") && find(o.s) == null && memberOf(c, o.s) == null && nodeBase(c) != null && c.autoload == null)
					return nodeSignal(selfNode(), o.s, m, as, stmt);
				// (an autoload's signal connected to what is known when it runs: on its node)
				String[] liveTo = sig != null && !as.isEmpty() ? targetOf(c, as.get(0)) : null;
				if (sig != null && !m.equals("emit") && liveSigs.contains(sig) && !as.isEmpty()
					&& (as.size() == 1 && liveTo == null || liveTo != null && liveTargets.contains(sig + "|" + liveTo[0])))
					return nodeSignal(keyRef(sigNode(sig), "Node"), sig.split("\\|")[1], m, as, stmt);
				if (m.equals("connect") || m.equals("disconnect")) { if (stmt) return new X("", "cmd", 9); throw new No(m); }
				// (a class's signal: its connections are made at the import, from the connects in the scripts)
				if (m.equals("is_connected") && sig != null && as.size() == 1) {
					String[] target = targetOf(c, as.get(0));
					if (target == null) throw new No(m);
					boolean on = false;
					for (String[] t : connections.getOrDefault(sig, List.of())) if (t[0].equals(target[0])) on = true;
					return new X(Boolean.toString(on), "bool", 9);
				}
				if (m.equals("is_connected")) throw new No(m);
				if (sig == null) throw new No("a signal not known");
				return emit(sig, args(as), stmt);
			}
			// (get_tree().root.get_node("Run"): an autoload by its name, as $"/root/Run")
			if ((m.equals("get_node") || m.equals("get_node_or_null")) && treeRoot(o) && as.size() == 1 && as.get(0).k.equals("str")) {
				String p = as.get(0).s;
				return nodePath(p.startsWith("/") ? p : "/root/" + p);
			}
			// (get_tree(): the tree's create_timer, create_tween)
			X recv = o.k.equals("call") && o.a.is("name", "get_tree") && o.l.isEmpty() ? new X("\"\"", "Tree", 9) : ex(o);
			String t = recv.ty;
			if (t.equals("Array<Node>") && recv.c.startsWith("\"")) throw new No("an array of nodes");
			// (an object's number: what it is kept by in gdObjects)
			if (m.equals("get_instance_id") && as.isEmpty() && (t.equals("Node") || t.equals("?") || t.equals("GObj") || t.startsWith("One:") || t.startsWith("Obj:")))
				return new X("gdInstId(" + recv.c + ")", "int", 9, recv.calls);
			// (a FastNoiseLite's values: HyperZebra's own gradient noise of its settings)
			if (m.matches("get_noise_(1d|2d|3d|2dv|3dv)") && (t.equals("Node") || t.equals("?")) && (godotClass(o, 0) == null || "FastNoiseLite".equals(godotClass(o, 0)))) {
				List<X> xs = args(as);
				String d = m.substring(10, 12);
				String x = null, y = "0", z = "0";
				if (m.endsWith("v") && xs.size() == 1) { String v = xs.get(0).c; x = "item 1 of " + v; y = "item 2 of " + v; if (d.equals("3d")) z = "item 3 of " + v; }
				else if (xs.size() >= Integer.parseInt(d.substring(0, 1))) { x = xs.get(0).c; if (xs.size() > 1) y = xs.get(1).c; if (xs.size() > 2) z = xs.get(2).c; }
				if (x != null) return new X("gdNoise(" + recv.c + ", " + x + ", " + y + ", " + z + ", " + d.charAt(0) + ")", "float", 9, true);
			}
			if (t.startsWith("Cls:") || t.startsWith("One:")) {
				Ci k = classes.get(t.substring(4));
				if (m.equals("new")) {
					List<X> xs = args(as);
					// (a node class made with new(): its own members, GODOT-NODES-SPEC-ja.md §9.1)
					if (k.inst) return new X(k.newHandler + "(" + join(xs) + ")", "One:" + k.key, 9, true);
					// (one of the game's classes made as a node: its value, the node its functions' self names; _init now, _ready when added)
					if (madeNodes.contains(k)) {
						List<String> ps = new ArrayList<>();
						for (Ci p = k; p != null; p = p.parent) ps.add(p.prefix);
						String v = "gdUiOne(" + GodotDraft.quote(nodeBase(k)) + ", " + GodotDraft.quote(String.join(",", ps)) + ")";
						Fi init = fnOf(k, "_init");
						if (init == null) return new X(v, "One:" + k.key, 9);
						String tmp = temp();
						pre.add("put " + v + " into " + tmp);
						X call = handlerCallX(init, null, xs.size() > init.f.params.size() ? xs.subList(0, init.f.params.size()) : xs, true);
						pre.add(init.returns ? "get " + call.c : call.c);
						return new X(tmp, "One:" + k.key, 9);
					}
					if (!k.data) {
						if (stmt) return new X("", "cmd", 9);
						return new X("\"\"", "One:" + k.key, 9);
					}
					return new X(k.newHandler + "(" + join(xs) + ")", "Obj:" + k.key, 9, true);
				}
				Fi fi = fnOf(k, m);
				if (fi == null && t.startsWith("One:") && nodeBase(k) != null && !recv.c.isEmpty() && !recv.c.equals("\"\"")) {
					X s = node(recv, m, args(as), stmt);
					if (s != null) return s;
				}
				if (fi == null) throw new No(k.prefix + "." + m);
				if (fi.method && k.inst && !recv.c.isEmpty() && !recv.c.equals("\"\"")) {
					if (overridden(k, m)) return dynamicCall(m, recv, args(as), stmt);
					return handlerCall(fi, at(recv), as, stmt);
				}
				return handlerCall(fi, null, as, stmt);
			}
			if (t.startsWith("Obj:")) {
				Ci k = classes.get(t.substring(4));
				Fi fi = k == null ? null : fnOf(k, m);
				if (fi != null) {
					if (fi.method && overridden(k, m)) return dynamicCall(m, recv, args(as), stmt);
					return handlerCall(fi, at(recv), as, stmt);
				}
				throw new No("a method " + m);
			}
			if (t.startsWith("Signal:")) {
				String sig = t.substring(7);
				if (m.equals("emit")) return emit(sig, args(as), stmt);
				if (stmt && (m.equals("connect") || m.equals("disconnect"))) return new X("", "cmd", 9);
				throw new No("a signal's " + m);
			}
			if (t.startsWith("G:")) return godot(t.substring(2), m, as, stmt);
			if (t.equals("Tree")) {
				if (m.equals("create_timer")) {
					if (as.isEmpty()) throw new No("create_timer");
					X tt = ex(as.get(0));
					return new X("gdTimerNew(" + tt.c + ")", "SceneTreeTimer", 9, true);
				}
				if (m.equals("create_tween")) return new X("gdTweenNew(\"\")", "Tween", 9, true);
				// (the nodes of a group, §12)
				if (m.equals("get_nodes_in_group") && as.size() == 1) return new X("gdNGroup(" + ex(as.get(0)).c + ")", "Array<Node>", 9, true);
				if (m.equals("get_first_node_in_group") && as.size() == 1) return new X("gdNGroupFirst(" + ex(as.get(0)).c + ")", "Node", 9, true);
				if (m.equals("has_group") && as.size() == 1) return new X("(gdNGroupFirst(" + ex(as.get(0)).c + ") is not empty)", "bool", 9, true);
				// (call_group(group, method, …): the method of each node of the group, §9.6)
				if (m.equals("call_group") && stmt && as.size() >= 2 && as.get(1).k.equals("str")) {
					String meth = as.get(1).s, g = ex(as.get(0)).c, list = temp(), i = temp(), n = temp();
					List<X> xs = args(as.subList(2, as.size()));
					String call;
					switch (meth) {
						case "queue_free": case "free": call = "gdNFree " + n; break;
						case "hide": case "show": call = "gdNSet " + n + ", \"visible\", " + meth.equals("show"); break;
						default: {
							X s = node(new X(n, "Node", 9), meth, xs, true);
							if (s == null) {
								boolean any = false;
								for (Ci k : classes.values()) any |= k.fns.containsKey(meth);
								if (!any) throw new No("call_group " + meth);
								s = dynamicCall(meth, new X(n, "?", 9), xs, true);
							}
							call = s.c;
						}
					}
					pre.add("put gdNGroup(" + g + ") into " + list);
					pre.add("repeat with " + i + " = 0 to gdLen(" + list + ") - 1");
					pre.add("  put " + list + "[" + i + "] into " + n);
					for (String l : call.split("\n")) pre.add("  " + l);
					pre.add("end repeat");
					return new X("", "cmd", 9);
				}
				// (quit: the stack closed as a stack's Quit does, back to the launcher, §12)
				if (m.equals("quit") && stmt) { quitUsed = true; return new X("gdQuit", "cmd", 9, true); }
				// (another scene: its card, gone to as the next step begins, as Godot changes scenes at the frame's end, §9.6.1)
				if ((m.equals("change_scene_to_file") || m.equals("change_scene_to_packed")) && stmt && as.size() == 1 && !cardNames.isEmpty()) {
					X a = ex(as.get(0));
					goUsed = true;
					return new X("gdGoScene " + a.c, "cmd", 9, true);
				}
				// (the scene made again: its card closed and opened again as the next step begins)
				if (m.equals("reload_current_scene") && stmt && as.isEmpty() && !cardNames.isEmpty()) {
					goUsed = true;
					return new X("gdGoScene \".\"", "cmd", 9, true);
				}
				throw new No("get_tree()." + m);
			}
			if (t.startsWith("Callable")) {
				if (m.equals("call") || m.equals("call_deferred") || m.equals("callv")) {
					List<X> xs = args(as);
					if (t.startsWith("Callable:")) {
						String h = t.substring(9);
						for (Ci k : classes.values()) for (Fi fi : k.fns.values()) if (fi.handler.equals(h)) return handlerCallX(fi, null, xs, stmt);
					}
					callUsed = true;
					String call = "gdCall(" + recv.c + (xs.isEmpty() ? "" : ", " + join(xs)) + ")";
					return stmt ? new X("get " + call, "cmd", 9, true) : new X(call, "?", 9, true);
				}
				if (m.equals("is_valid")) return new X("(" + recv.c + " is not empty)", "bool", 9);
				// (f.bind(a, b): the handler with the values given after the caller's, gdCall gives them)
				if (m.equals("bind") && !as.isEmpty()) {
					List<X> xs = args(as);
					callUsed = true; bindUsed = true;
					return new X("gdBindArgs(" + recv.c + ", " + join(xs) + ")", "Callable", 9, calls(xs));
				}
				if (m.equals("bind") || m.equals("unbind")) return recv;
				throw new No("a callable's " + m);
			}
			switch (t) {
				case "String": { X s = string(recv, m, args(as)); if (s != null) return s; break; }
				case "Font": {
					List<X> xs = args(as);
					String size = xs.size() > 3 ? xs.get(3).c : "16";
					if (m.equals("get_string_size") && !xs.isEmpty()) return new X("gdStringSize(" + recv.c + ", " + xs.get(0).c + ", " + size + ")", "Vector2", 9, calls(xs));
					if (m.equals("get_height")) return new X("gdFontHeight(" + (xs.isEmpty() ? "16" : xs.get(0).c) + ")", "float", 9, calls(xs));
					if (m.equals("get_ascent")) return new X("gdFontAscent(" + (xs.isEmpty() ? "16" : xs.get(0).c) + ")", "float", 9, calls(xs));
					break;
				}
				case "Color": {
					List<X> xs = args(as);
					switch (m) {
						case "darkened": return new X("gdDarken(" + recv.c + ", " + xs.get(0).c + ")", "Color", 9, recv.calls || calls(xs));
						case "lightened": return new X("gdLighten(" + recv.c + ", " + xs.get(0).c + ")", "Color", 9, recv.calls || calls(xs));
						case "lerp": return new X("gdCLerp(" + recv.c + ", " + join(xs) + ")", "Color", 9, recv.calls || calls(xs));
						case "inverted": return new X("gdCInvert(" + recv.c + ")", "Color", 9, recv.calls);
						case "to_html": return new X("gdColorHtml(" + recv.c + ", " + (xs.isEmpty() ? "true" : xs.get(0).c) + ")", "String", 9, recv.calls || calls(xs));
						default:
					}
					break;
				}
				case "Dict": { X s = dict(o, recv, m, as, stmt); if (s != null) return s; break; }
				case "Vector2": { X s = vector(recv, m, args(as)); if (s != null) return s; break; }
				case "Vector3": { X s = vector3(recv, m, args(as)); if (s != null) return s; break; }
				case "Aabb": {
					List<X> xs = args(as);
					String a = xs.isEmpty() ? null : xs.get(0).c;
					switch (m) {
						case "intersects": if (a != null) return new X("gdAabbMeets(" + recv.c + ", " + a + ")", "bool", 9, true); break;
						case "has_point": if (a != null) return new X("gdAabbHas(" + recv.c + ", " + a + ")", "bool", 9, true); break;
						case "get_center": return new X("gdV3Add(item 1 to 3 of " + recv.c + ", gdV3Mul(item 4 to 6 of " + recv.c + ", 0.5))", "Vector3", 9, true);
						case "grow": if (a != null) return new X("gdAabbGrow(" + recv.c + ", " + a + ")", "Aabb", 9, true); break;
						case "intersects_segment": if (xs.size() == 2) return new X("gdAabbSeg(" + recv.c + ", " + join(xs) + ")", "?", 9, true); break;
						case "get_end": return new X("gdV3Add(item 1 to 3 of " + recv.c + ", item 4 to 6 of " + recv.c + ")", "Vector3", 9, true);
						default:
					}
					break;
				}
				case "Rect2": {
					// (a Rect2i's centre: whole numbers, as Godot's division of its size)
					if (m.equals("get_center") && rectInt(o, 0)) return new X("gdRectCenterI(" + recv.c + ")", "Vector2", 9, recv.calls);
					X s = rect(recv, m, args(as)); if (s != null) return s; break;
				}
				case "Xf": { X s = xform(recv, m, args(as)); if (s != null) return s; break; }
				case "Xf3": case "Bas3": { X s = xform3(recv, m, args(as)); if (s != null) return s; break; }
				case "Scene": {
					if (m.equals("instantiate")) return instantiate(recv);
					if (m.equals("can_instantiate")) return new X("(" + recv.c + " is not empty)", "bool", 9, recv.calls);
					break;
				}
				case "Hit": {
					// (a KinematicCollision2D or 3D: the slide's normal, the node it met, where)
					String vt = three ? "Vector3" : "Vector2";
					switch (m) {
						case "get_normal": globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][\"normal\"]", vt, 9, recv.calls);
						case "get_collider": case "get_collider_id": globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][\"collider\"]", "Node", 9, recv.calls);
						case "get_position": globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][\"position\"]", vt, 9, recv.calls);
						case "get_remainder": case "get_travel": return new X(three ? "\"0,0,0\"" : "\"0,0\"", vt, 9);
						default:
					}
					break;
				}
				case "W2D":
					if (m.equals("get_navigation_map") && as.isEmpty()) return new X("\"navmap\"", "RID", 9);
					break;
				case "S3D":
					// (what is on a line: HyperZebra's rayCastBody3D through the bodies' colliders, §13.4)
					if (m.equals("intersect_ray") && as.size() == 1) return new X("gd3Ray(" + args(as).get(0).c + ")", "Dict", 9, true);
					break;
				case "RNG": { X s = rng(m, args(as), stmt); if (s != null) return s; break; }
				case "Cfg": { X s = cfg(recv, m, args(as), stmt); if (s != null) return s; break; }
				case "Plr": { X s = player(recv, m, args(as), stmt); if (s != null) return s; break; }
				case "Wav":
					if (m.equals("get_length")) return new X("gdAudioLength(" + recv.c + ")", "float", 9, true);
					// (a copy whose loop and rate can change apart from the sound's, §12)
					if (m.equals("duplicate")) return new X("gdObjCopy(" + recv.c + ")", "Wav", 9, true);
					break;
				case "Frames": { X s = frames(recv, m, args(as), stmt); if (s != null) return s; break; }
				case "Anim": { X s = anim(recv, m, args(as), stmt); if (s != null) return s; break; }
				case "AnimLib": { X s = animLib(recv, m, args(as), stmt); if (s != null) return s; break; }
				case "Tex": case "Atlas":
					// (a texture's size: an AtlasTexture's its region's)
					switch (m) {
						case "get_width": return new X("item 1 of gdTexSize(" + recv.c + ")", "float", 9, true);
						case "get_height": return new X("item 2 of gdTexSize(" + recv.c + ")", "float", 9, true);
						case "get_size": return new X("gdTexSize(" + recv.c + ")", "Vector2", 9, true);
						default:
					}
					break;
				case "Mat": {
					// (a shader's parameters kept with the material: "p:" and the name)
					List<X> xs = args(as);
					globals.add("gdObjects");
					if (m.equals("set_shader_parameter") && xs.size() == 2 && stmt)
						return new X("put " + xs.get(1).c + " into gdObjects[" + at(recv) + "][\"p:\" & " + xs.get(0).c + "]", "cmd", 9, recv.calls || calls(xs));
					if (m.equals("get_shader_parameter") && xs.size() == 1)
						return new X("gdObjects[" + at(recv) + "][\"p:\" & " + xs.get(0).c + "]", "?", 9, recv.calls || calls(xs));
					break;
				}
				case "Viewport":
					switch (m) {
						case "set_input_as_handled": if (stmt) return new X("", "cmd", 9); break;
						case "gui_get_focus_owner": globals.add("gdUiFocus"); return new X("gdUiFocus", "Node", 9);
						case "get_visible_rect": return new X("\"0,0,\" & the width of this card & \",\" & the height of this card", "Rect2", 4);
						case "gui_release_focus": if (stmt) return new X("gdNFocus empty", "cmd", 9, true); break;
						default:
					}
					break;
				case "File": {
					if (m.equals("get_as_text")) return new X("gdFileText(" + recv.c + ")", "String", 9, true);
					if (m.equals("get_length")) return new X("length(gdFileText(" + recv.c + "))", "int", 9, true);
					if (m.equals("get_error")) return new X("0", "int", 9);
					if (m.equals("close") || m.equals("flush")) return stmt ? new X("gdFileFlush " + recv.c, "cmd", 9, true) : new X("0", "int", 9);
					List<X> xs = args(as);
					if ((m.equals("store_string") || m.equals("store_line")) && xs.size() == 1) {
						String v = m.equals("store_line") ? xs.get(0).c + " & linefeed" : xs.get(0).c;
						return stmt ? new X("gdFileStore " + recv.c + ", " + v, "cmd", 9, true) : new X("gdFileStored(" + recv.c + ", " + v + ")", "bool", 9, true);
					}
					break;
				}
				case "Json":
					if (m.equals("parse") && as.size() >= 1) {
						X t0 = ex(as.get(0));
						String into = container(o);
						pre.add("put gdJsonParse(" + t0.c + ") into " + into);
						if (stmt) return new X("", "cmd", 9);
						return new X("0", "int", 9);
					}
					if (m.equals("get_data")) return new X(recv.c, "?", 9);
					if (m.equals("get_error_message")) return new X("empty", "String", 9);
					if (m.equals("get_error_line")) return new X("0", "int", 9);
					break;
				case "Event": { X s = event(recv, m, args(as)); if (s != null) return s; break; }
				case "Node": {
					// (another node's draw_line…: in the handler of its draw signal, into its drawing, §2.2)
					if (stmt && DRAWS.contains(m)) {
						if (m.equals("draw_texture_rect_region") && as.size() >= 3) cellSize(as.get(2));
						return draw(m, args(as));
					}
					// (a Timer's start(), stop(), is_stopped(): GODOT-NODES-SPEC-ja.md §9.4)
					String gc = godotClass(o, 0);
					if ("Timer".equals(gc)) { X tm = timer(recv, m, args(as), stmt); if (tm != null) return tm; }
					// (a Gradient's points, a CPUParticles2D's restart(): §9.3)
					if ("Gradient".equals(gc)) { X gr = gradient(recv, m, args(as), stmt); if (gr != null) return gr; }
					if ("CPUParticles2D".equals(gc) && m.equals("restart") && stmt) return new X("gdPartRestart " + recv.c, "cmd", 9, true);
					// (an AnimationPlayer's play(), seek(), its libraries: gdAnimStep plays it each frame, §12)
					if ("AnimationPlayer".equals(gc) || gc == null && PLAYER_METHODS.contains(m)) { X ap = animPlayer(recv, m, args(as), stmt); if (ap != null) return ap; }
					// (a TileMapLayer's cells, a TileSet's sources, a source's tiles and their collision: §9.5)
					if (gc != null && gc.matches("TileMapLayer|TileSet|TileSetAtlasSource|TileData")) { X tl = tiles(recv, gc, m, args(as), stmt); if (tl != null) return tl; }
					// (an AStarGrid2D's cells and ways, a NavigationAgent2D's way: PATHFINDING-2D-SPEC-ja.md §8)
					if ("AStarGrid2D".equals(gc) || gc == null && GRID_METHODS.contains(m) && !gameHas(m)) { X ag = grid(recv, m, args(as), stmt); if (ag != null) return ag; }
					if ("NavigationAgent2D".equals(gc) || gc == null && AGENT_METHODS.contains(m) && !gameHas(m)) { X ag = agent(recv, m, args(as), stmt); if (ag != null) return ag; }
					// (an AnimatedSprite2D's play(), stop()…: when it is declared one, or no class of the game has the method)
					if (SPRITE_METHODS.contains(m)) {
						boolean game = false;
						for (Ci k : classes.values()) game |= k.fns.containsKey(m);
						if (!game || "AnimatedSprite2D".equals(godotClass(o, 0))) { X sp = sprite(recv, m, args(as), stmt); if (sp != null) return sp; }
					}
					if (three) { X t3 = space(recv, gc, m, args(as), stmt); if (t3 != null) return t3; }
					X s = node(recv, m, args(as), stmt);
					if (s != null) return s;
					// (a node made from a class made with new(): its method, sent by its script when more than one class has it)
					Fi im = null; int ims = 0;
					for (Ci k : classes.values()) if (k.inst && k.fns.containsKey(m) && k.fns.get(m).method) { im = k.fns.get(m); ims++; }
					if (ims == 1 && !overridden(im.owner, m)) return handlerCall(im, at(recv), as, stmt);
					if (ims > 0) return dynamicCall(m, recv, args(as), stmt);
					// (a node made from one of the game's classes: its function by that name, when one class has it)
					Fi only = null; int found = 0;
					for (Ci k : classes.values()) if (nodeBase(k) != null && k.fns.containsKey(m) && !k.fns.get(m).method) { only = k.fns.get(m); found++; }
					if (found == 1) return handlerCall(only, null, as, stmt);
					break;
				}
				case "Style": { X s = style(o, recv, m, args(as), stmt); if (s != null) return s; break; }
				case "Theme": { X s = theme(recv, m, args(as), stmt); if (s != null) return s; break; }
				case "Tween": { X s = tween(recv, m, as, stmt); if (s != null) return s; break; }
				case "Tweener": { X s = tweener(recv, m, as, stmt); if (s != null) return s; break; }
				default:
					if (t.startsWith("Array")) { X s = array(o, recv, m, as, stmt); if (s != null) return s; }
			}
			if (t.equals("?") || t.equals("Node")) {
				// (a value whose type is not known: a method of the game's classes by its name, else an array's or a string's)
				// (only a method of the game's own objects: a function of a node's script by the same name as Godot's
				// play(), show()… would be called for a Godot node)
				Fi one = t.equals("?") ? uniqueFn(m) : null;
				if (one != null && one.method) return handlerCall(one, at(recv), as, stmt);
				if (t.equals("?") && NODE_ONLY.contains(m) && !recv.c.isEmpty()) { X s = node(recv, m, args(as), stmt); if (s != null) return s; }
				if (t.equals("?") && dispatch.containsKey(m)) return dynamicCall(m, recv, args(as), stmt);
				if (t.equals("?") && scriptTable(o)) return staticCall(m, recv, args(as), stmt);
				// (a value not known's lerp: numbers, vectors or colours, item by item)
				if (t.equals("?") && m.equals("lerp") && as.size() == 2) { List<X> xs = args(as); return new X("gdTwLerp(" + recv.c + ", " + join(xs) + ")", "?", 9, true); }
				if (t.equals("?")) {
					X s = DICT_FIRST.contains(m) ? dict(o, recv, m, as, stmt) : STRING_ONLY.contains(m) ? string(recv, m, args(as))
						: VECTOR_ONLY.contains(m) || three && VECTOR3_ONLY.contains(m) ? (three ? vector3(recv, m, args(as)) : vector(recv, m, args(as))) : array(o, recv, m, as, stmt);
					if (s != null) return s;
				}
			}
			throw new No("a method " + m + " of " + t);
		}

		boolean overridden(Ci k, String m) {
			for (Ci x : classes.values()) if (x != k && x.fns.containsKey(m) && x.data) for (Ci p = x.parent; p != null; p = p.parent) if (p == k) return true;
			return false;
		}

		/** Whether an expression is an item of a constant array or dictionary of scripts (MODELS[kind]) */
		boolean scriptTable(GdParse.E o) {
			if (o == null || !o.k.equals("index") || o.a == null || !o.a.k.equals("name")) return false;
			Mi mi = memberOf(c, o.a.s);
			if (mi == null || !mi.isConst || mi.m == null || mi.m.init == null) return false;
			GdParse.E init = mi.m.init;
			List<GdParse.E> vals = new ArrayList<>();
			if (init.k.equals("dict")) { for (int i = 1; i < init.l.size(); i += 2) vals.add(init.l.get(i)); }
			else if (init.k.equals("arr")) vals.addAll(init.l);
			else return false;
			for (GdParse.E v : vals)
				if (!(v.k.equals("call") && v.a.k.equals("name") && (v.a.s.equals("preload") || v.a.s.equals("load")) && v.l.size() == 1 && v.l.get(0).k.equals("str")
					&& classes.containsKey(v.l.get(0).s))) return false;
			return !vals.isEmpty();
		}

		/** A script's own function called on a script kept in a table: gdS_x sends it to the function of the script it is */
		X staticCall(String m, X recv, List<X> xs, boolean stmt) {
			String h = staticUsed.computeIfAbsent(m, k -> unique("gdS_" + clean(k)));
			String call = h + "(" + recv.c + (xs.isEmpty() ? "" : ", " + join(xs)) + ")";
			return stmt ? new X("get " + call, "cmd", 9, true) : new X(call, "?", 9, true);
		}

		X dynamicCall(String m, X recv, List<X> xs, boolean stmt) {
			String h = dispatchUsed.computeIfAbsent(m, k -> unique("gdM_" + clean(k)));
			String call = h + "(" + at(recv) + (xs.isEmpty() ? "" : ", " + join(xs)) + ")";
			return stmt ? new X("get " + call, "cmd", 9, true) : new X(call, "?", 9, true);
		}

		Fi uniqueFn(String m) {
			Fi found = null;
			for (Ci k : classes.values()) {
				Fi fi = k.fns.get(m);
				if (fi == null || m.startsWith("_")) continue;
				if (found != null) return null;
				found = fi;
			}
			return found;
		}

		X godot(String g, String m, List<GdParse.E> as, boolean stmt) {
			// (FileAccess.open(path, FileAccess.WRITE): the mode read here, not made a value)
			if (g.equals("FileAccess") && m.equals("open") && as.size() == 2 && as.get(1).k.equals("attr") && as.get(1).a.is("name", "FileAccess")) {
				X p = ex(as.get(0));
				if (as.get(1).s.equals("READ")) return new X(p.c, "File", 9, p.calls);
				// (a file written: its text kept in the save data under its path, written when it is flushed or closed, §12)
				if (as.get(1).s.matches("WRITE|WRITE_READ|READ_WRITE")) return new X("gdFileOpenW(" + p.c + ")", "File", 9, true);
				throw new No("a file opened so");
			}
			List<X> xs = args(as);
			switch (g + "." + m) {
				// (actions made as the game runs: their keys kept by gdImEvent, read by gdActionKeys)
				case "InputMap.has_action": if (xs.size() == 1) return new X("gdImHas(" + xs.get(0).c + ")", "bool", 9, true); break;
				case "InputMap.add_action": if (stmt && !xs.isEmpty()) return new X("gdImAdd " + xs.get(0).c, "cmd", 9, true); break;
				case "InputMap.action_erase_events": case "InputMap.erase_action": if (stmt && xs.size() == 1) return new X("gdImErase " + xs.get(0).c, "cmd", 9, true); break;
				case "InputMap.action_add_event": if (stmt && xs.size() == 2) return new X("gdImEvent " + join(xs), "cmd", 9, true); break;
				case "InputMap.load_from_project_settings": if (stmt) return new X("", "cmd", 9); break;
				case "InputEventKey.new": case "InputEventMouseButton.new": case "InputEventJoypadButton.new": case "InputEventJoypadMotion.new":
					return new X("gdMatNew(" + GodotDraft.quote(g) + ")", "Node", 9, true);
				case "Input.is_action_pressed": return action("actionHeld", "gdActHeld", xs);
				case "Input.is_action_just_pressed": return action("actionPressed", "gdActPressed", xs);
				case "Input.is_action_just_released": return action("actionReleased", "gdActReleased", xs);
				case "Input.is_key_pressed": case "Input.is_physical_key_pressed": {
					String key = keyName(xs.get(0).c);
					if (key == null) throw new No("a key");
					return new X("keyHeld(" + GodotDraft.quote(key) + ")", "bool", 9);
				}
				case "Input.get_axis": return new X("gdAxis(" + join(xs) + ")", "float", 9);
				case "Geometry2D.get_closest_point_to_segment": if (xs.size() != 3) throw new No(m); return new X("gdClosestOnSegment(" + join(xs) + ")", "Vector2", 9);
				case "Input.get_vector": return new X("gdAxes(" + join(xs) + ")", "Vector2", 9);
				case "Input.is_mouse_button_pressed": return new X("(the mouse is down)", "bool", 9);
				case "Input.get_mouse_position": return new X("the mouseLoc", "Vector2", 9);
				case "Time.get_ticks_msec": return new X("the milliseconds", "int", 9);
				// (the project's data files: their text kept in the stack; JSON made Godot's values)
				case "FileAccess.file_exists": return new X("(gdFileText(" + xs.get(0).c + ") is not empty)", "bool", 9, true);
				// (a resource of the project: whether its file is there, known at the import; a picture kept for the load after it)
				case "ResourceLoader.exists": {
					List<String> gs = as.size() == 1 ? globs(as.get(0), 0) : null;
					if (gs == null || gs.size() != 1 || gs.get(0).contains("*") || !gs.get(0).startsWith("res://") || folder == null) throw new No("ResourceLoader.exists");
					boolean there = new File(folder, gs.get(0).substring("res://".length())).isFile();
					if (there && gs.get(0).matches("(?i).*\\.(png|jpe?g|webp|svg|bmp|tga)")) pictureFiles(gs.get(0));
					return new X(Boolean.toString(there), "bool", 9);
				}
				case "FileAccess.get_file_as_string": return new X("gdFileText(" + xs.get(0).c + ")", "String", 9, true);
				case "FileAccess.open":
					if (xs.size() == 2 && as.get(1).k.equals("attr") && as.get(1).s.equals("READ")) return new X(xs.get(0).c, "File", 9, true);
					// (a file written: its text kept in the save data under its path, written when it is flushed or closed, §12)
					if (xs.size() == 2 && as.get(1).k.equals("attr") && as.get(1).s.matches("WRITE|WRITE_READ|READ_WRITE")) return new X("gdFileOpenW(" + xs.get(0).c + ")", "File", 9, true);
					throw new No("a file opened so");
				case "DirAccess.remove_absolute": if (xs.size() != 1) throw new No(m); return new X("gdFileRemove(" + xs.get(0).c + ")", "int", 9, true);
				case "DirAccess.rename_absolute": if (xs.size() != 2) throw new No(m); return new X("gdFileRename(" + join(xs) + ")", "int", 9, true);
				case "DirAccess.make_dir_recursive_absolute": case "DirAccess.make_dir_absolute": return new X("0", "int", 9);
				case "JSON.stringify": if (xs.isEmpty()) throw new No(m); return new X("gdJsonText(" + xs.get(0).c + ")", "String", 9, true);
				case "JSON.parse_string": return new X("gdJsonParse(" + xs.get(0).c + ")", "?", 9, true);
				case "JSON.new": return new X("empty", "Json", 9);
				// (the program it runs in, §12: not Godot's headless one, no window modes, no debug build, no movie writer, no arguments)
				case "DisplayServer.get_name": return new X("\"HyperZebra\"", "String", 9);
				case "DisplayServer.window_get_mode": return new X("0", "int", 9);
				case "DisplayServer.window_set_mode": case "DisplayServer.window_set_title": case "DisplayServer.window_set_size": case "DisplayServer.window_set_position":
					if (stmt) return new X("", "cmd", 9);
					throw new No(g + "." + m);
				case "OS.is_debug_build": return new X("false", "bool", 9);
				case "OS.get_environment": return new X("\"\"", "String", 9);
				case "OS.get_cmdline_user_args": case "OS.get_cmdline_args": return new X("empty", "Array<String>", 9);
				case "Engine.get_write_movie_path": return new X("\"\"", "String", 9);
				case "OS.has_feature": {
					// (web: in the browser, the platform HyperZebra's web player gives; the others by where it runs)
					if (xs.size() != 1 || !as.get(0).k.equals("str")) throw new No(m);
					switch (as.get(0).s) {
						case "web": return new X("(the platform is \"HTML5\")", "bool", 9);
						case "macos": return new X("(the platform is \"MacOS\")", "bool", 9);
						case "windows": return new X("(the platform is \"Win32\")", "bool", 9);
						case "linux": return new X("(the platform is \"Linux\")", "bool", 9);
						case "pc": case "release": case "template": return new X("true", "bool", 9);
						case "mobile": case "android": case "ios": case "editor": case "debug": case "movie": case "dedicated_server": return new X("false", "bool", 9);
						default: throw new No(m + "(\"" + as.get(0).s + "\")");
					}
				}
				case "OS.delay_msec": if (!stmt || xs.size() != 1) throw new No(m); return new X("wait " + paren(xs.get(0), 5) + " milliseconds", "cmd", 9, true);
				case "OS.delay_usec": if (!stmt || xs.size() != 1) throw new No(m); return new X("wait " + paren(xs.get(0), 5) + " div 1000 milliseconds", "cmd", 9, true);
				case "RandomNumberGenerator.new": return new X("\"\"", "RNG", 9);
				// (a ConfigFile: an array of "section/key" values, loaded from and saved to the savedValue named by its path)
				case "ConfigFile.new": return new X("empty", "Cfg", 9);
				case "AudioStreamPlayer.new": case "AudioStreamPlayer2D.new": case "AudioStreamPlayer3D.new": return new X("gdAudioNew(\"AudioStreamPlayer\")", "Plr", 9, true);
				case "AudioStreamWAV.new": return new X("gdAudioNew(\"AudioStreamWAV\")", "Wav", 9, true);
				// (a font: the name of the font it shows; font_names picks it)
				case "SystemFont.new": case "FontVariation.new": case "FontFile.new": return new X("\"\"", "Font", 9);
				// (a StyleBoxFlat: an array of its properties; a Theme: its value in gdObjects, GODOT-NODES-SPEC-ja.md §7.4)
				case "StyleBoxFlat.new": return new X("gdStyleNew()", "Style", 9);
				case "StyleBoxEmpty.new": case "StyleBoxLine.new": case "StyleBoxTexture.new": return new X("gdStyleEmpty()", "Style", 9);
				case "Theme.new": return new X("gdThemeNew()", "Theme", 9);
				case "ShaderMaterial.new": if (three) break; return new X("gdMatNew(\"ShaderMaterial\")", "Mat", 9, true);
				case "CanvasItemMaterial.new": return new X("gdMatNew(\"CanvasItemMaterial\")", "Mat", 9, true);
				case "SpriteFrames.new": return new X("gdFramesNew()", "Frames", 9, true);
				case "Animation.new": return new X("gdAnimNew()", "Anim", 9, true);
				// (a shader made in code: its code kept, not run; a ColorRect with it is not drawn, §9.3)
				case "Shader.new": return new X("gdMatNew(\"Shader\")", "Shader", 9, true);
				case "AnimationLibrary.new": return new X("gdAnimLibNew()", "AnimLib", 9, true);
				// (a grid of cells and the ways on it; the navigation map the agents go by: PATHFINDING-2D-SPEC-ja.md §8)
				case "AStarGrid2D.new": return new X("gdAgNew()", "Node", 9, true);
				case "NavigationServer2D.map_get_iteration_id": return new X("1", "int", 9);
				case "NavigationServer2D.map_force_update": if (stmt) return new X("", "cmd", 9); throw new No(m);
				case "NavigationServer2D.map_get_path":
					if (xs.size() < 3) throw new No(m);
					return new X("gdNavPath(" + xs.get(1).c + ", " + xs.get(2).c + ")", "Array<Vector2>", 9, true);
				case "NavigationServer2D.map_get_closest_point":
					if (xs.size() != 2) throw new No(m);
					return new X("gdNavNear(" + xs.get(1).c + ")", "Vector2", 9, true);
				case "AtlasTexture.new": return new X("gdMatNew(\"AtlasTexture\")", "Atlas", 9, true);
				case "Time.get_ticks_usec": return new X("(the milliseconds * 1000)", "int", 9);
				case "Time.get_unix_time_from_system": return new X("the seconds", "float", 9);
				case "Engine.get_frames_drawn": case "Engine.get_process_frames": return new X("the frameCount", "int", 9);
				default:
			}
			// (a noise: its settings kept like a node's, read by gdNoise)
			if (m.equals("new") && g.equals("FastNoiseLite")) return new X("gdMatNew(\"FastNoiseLite\")", "Node", 9, true);
			// (a node the script makes: its value in gdObjects, drawn as spawned parts, GODOT-NODES-SPEC-ja.md §7)
			if (m.equals("new") && UI_NEW.contains(g)) return new X("gdUiNew(" + GodotDraft.quote(g) + ")", "Node", 9);
			// (a 3D node or resource: its value in gdObjects, shown in the card's 3D space at the end of the step, §13.2)
			if (m.equals("new") && (is3dClass(g) || three && g.equals("ShaderMaterial"))) return new X("gdUiNew(" + GodotDraft.quote(g) + ")", "Node", 9, true);
			// (a Basis, a Transform3D: §13.2)
			if (g.equals("Basis") || g.equals("Transform3D")) { X b = basisStatic(g, m, xs); if (b != null) return b; }
			// (a ray's query: §13.4)
			if (g.equals("PhysicsRayQueryParameters3D") && m.equals("create") && xs.size() >= 2)
				return new X("gd3RayQuery(" + xs.get(0).c + ", " + xs.get(1).c + ", " + (xs.size() > 2 ? xs.get(2).c : "empty") + ")", "Node", 9, true);
			// (a Gradient: its colours and offsets kept like a node's, for a CPUParticles2D's color_ramp)
			if (m.equals("new") && g.equals("Gradient")) return new X("gdGradNew()", "Node", 9, true);
			if (g.equals("Vector2") || g.equals("Vector2i")) {
				if (m.equals("from_angle")) return new X("(cos(" + xs.get(0).c + ") & \",\" & sin(" + xs.get(0).c + "))", "Vector2", 9);
			}
			if (g.equals("AudioServer")) { X b = bus(m, xs, stmt); if (b != null) return b; }
			// (the mix's delay: none here; the driver: not Godot's "Dummy")
			if (g.equals("AudioServer") && (m.equals("get_time_since_last_mix") || m.equals("get_output_latency"))) return new X("0", "float", 9);
			if (g.equals("AudioServer") && m.equals("get_driver_name")) return new X("\"HyperZebra\"", "String", 9);
			if (stmt && (g.equals("DisplayServer") || g.equals("AudioServer") || g.equals("Engine") || g.equals("Input") && m.startsWith("set_")))
				throw new No(g + "." + m);
			throw new No(g + "." + m);
		}

		X action(String hz, String helper, List<X> xs) {
			String a = xs.get(0).c;
			if (a.matches("\"[^\"]*\"") && stackActions.contains(a.substring(1, a.length() - 1))) return new X(hz + "(" + a + ")", "bool", 9);
			return new X(helper + "(" + a + ")", "bool", 9);
		}

		String keyName(String code) {
			if (!code.matches("\\d+")) return null;
			return GodotProjectImport.keyName(Long.parseLong(code));
		}

		X string(X s, String m, List<X> xs) {
			String a = xs.isEmpty() ? null : xs.get(0).c;
			switch (m) {
				case "length": return new X("length(" + s.c + ")", "int", 9);
				case "is_empty": return new X("(" + s.c + " is empty)", "bool", 9);
				case "to_upper": return new X("toUpper(" + s.c + ")", "String", 9);
				case "to_lower": return new X("toLower(" + s.c + ")", "String", 9);
				case "trim_prefix": return new X("gdTrimEnds(" + s.c + ", " + a + ", empty)", "String", 9);
				case "trim_suffix": return new X("gdTrimEnds(" + s.c + ", empty, " + a + ")", "String", 9);
				case "begins_with": return new X("(" + paren(s, 4) + " begins with " + paren(xs.get(0), 4) + ")", "bool", 9);
				case "ends_with": return new X("(" + paren(s, 4) + " ends with " + paren(xs.get(0), 4) + ")", "bool", 9);
				case "contains": return new X("(" + paren(s, 4) + " contains " + paren(xs.get(0), 4) + ")", "bool", 9);
				case "find": return new X("(offset(" + a + ", " + s.c + ") - 1)", "int", 9);
				case "substr": return new X("gdSubstr(" + s.c + ", " + join(xs) + ")", "String", 9);
				case "left": return new X("gdSubstr(" + s.c + ", 0, " + a + ")", "String", 9);
				case "right": return new X("gdRight(" + s.c + ", " + a + ")", "String", 9);
				case "replace": return new X("gdReplace(" + s.c + ", " + join(xs) + ")", "String", 9);
				case "split": return new X("gdSplit(" + s.c + (xs.isEmpty() ? ", \" \"" : ", " + xs.get(0).c) + ")", "Array<String>", 9);
				// (the i-th piece between the delimiters, from 0; get_slice_count: how many)
				case "get_slice": if (xs.size() != 2) throw new No("get_slice"); return new X("gdGetSlice(" + s.c + ", " + xs.get(0).c + ", " + xs.get(1).c + ")", "String", 9, true);
				case "get_slice_count": if (xs.size() != 1) throw new No("get_slice_count"); return new X("gdLen(gdSplit(" + s.c + ", " + xs.get(0).c + "))", "int", 9, true);
				case "strip_edges": return new X("gdStrip(" + s.c + ")", "String", 9);
				case "to_int": return new X("gdInt(" + s.c + ")", "int", 9);
				case "to_float": return new X("gdNum(" + s.c + ")", "float", 9);
				case "is_valid_int": case "is_valid_float": return new X("(" + s.c + " is a number)", "bool", 9);
				case "pad_zeros": return new X("gdPadZeros(" + s.c + ", " + a + ")", "String", 9);
				case "lpad": return new X("gdPad(" + s.c + ", " + join(xs) + ", true)", "String", 9);
				case "rpad": return new X("gdPad(" + s.c + ", " + join(xs) + ", false)", "String", 9);
				case "repeat": return new X("gdRepeat(" + s.c + ", " + a + ")", "String", 9);
				case "join": return new X("gdJoin(" + a + ", " + s.c + ")", "String", 9);
				case "count": return new X("gdCountText(" + s.c + ", " + a + ")", "int", 9);
				case "capitalize": return new X("gdCapitalize(" + s.c + ")", "String", 9);
				case "unicode_at": return new X("charToNum(char " + paren(xs.get(0), 5) + " + 1 of " + s.c + ")", "int", 9);
				default: return null;
			}
		}

		X array(GdParse.E o, X arr, String m, List<GdParse.E> as, boolean stmt) {
			String et = elem(arr.ty);
			switch (m) {
				case "size": return new X("gdLen(" + arr.c + ")", "int", 9, arr.calls);
				case "is_empty": return new X("(gdLen(" + arr.c + ") = 0)", "bool", 9, arr.calls);
				case "has": { X v = ex(as.get(0)); return new X("gdIn(" + v.c + ", " + arr.c + ")", "bool", 9, arr.calls || v.calls); }
				case "find": { List<X> xs = args(as); return new X("gdFind(" + arr.c + ", " + join(xs) + ")", "int", 9, arr.calls); }
				case "count": { X v = ex(as.get(0)); return new X("gdCount(" + arr.c + ", " + v.c + ")", "int", 9, arr.calls); }
				case "front": return new X(at(arr) + "[0]", et, 9, arr.calls);
				case "back": return new X("gdBack(" + arr.c + ")", et, 9, arr.calls);
				case "pick_random": return new X("gdPick(" + arr.c + ")", et, 9, arr.calls);
				case "duplicate": {
					// (an array is a value: a copy; its dictionaries are copied too with true, and a value not known may be one)
					List<X> xs = args(as);
					boolean deep = !xs.isEmpty() && !xs.get(0).c.equals("false");
					if (deep || arr.ty.equals("?")) return new X("gdCopy(" + arr.c + ", " + (xs.isEmpty() ? "false" : xs.get(0).c) + ")", arr.ty, 9, arr.calls);
					return new X(arr.c, arr.ty, arr.p, arr.calls);
				}
				case "slice": { List<X> xs = args(as); return new X("gdSlice(" + arr.c + ", " + join(xs) + ")", arr.ty, 9, arr.calls); }
				case "max": return new X("gdArrMax(" + arr.c + ")", et, 9, arr.calls);
				case "min": return new X("gdArrMin(" + arr.c + ")", et, 9, arr.calls);
				case "hash": throw new No("hash");
				default:
			}
			// the ones with a lambda: filter, map, any, all
			if ((m.equals("filter") || m.equals("map") || m.equals("any") || m.equals("all")) && as.size() == 1 && as.get(0).k.equals("lambda")) return withLambda(arr, m, as.get(0).lam);
			// the ones that change the array: it must be a container
			String cont;
			try { cont = container(o); } catch (No n) { throw new No("a change to an array that is not in a variable"); }
			List<X> xs = args(as);
			String a = xs.isEmpty() ? null : xs.get(0).c;
			String cmd;
			switch (m) {
				case "append": case "push_back":
					// (an array in a variable: its count read where it is, not the whole array given to gdLen each time; an
					// empty variable, or one whose first element is empty, through gdLen)
					if (cont.matches("[A-Za-z]\\w*")) {
						pre.add("if " + cont + "[0] is empty then");
						pre.add("  put " + a + " into " + cont + "[gdLen(" + cont + ")]");
						pre.add("else");
						pre.add("  put " + a + " into " + cont + "[the number of elements of " + cont + "]");
						cmd = "end if";
					} else cmd = "put " + a + " into " + cont + "[gdLen(" + cont + ")]";
					break;
				case "push_front": cmd = "put gdInsert(" + cont + ", 0, " + a + ") into " + cont; break;
				case "append_array": cmd = "put gdConcat(" + cont + ", " + a + ") into " + cont; break;
				case "assign": cmd = "put " + a + " into " + cont; break;
				case "insert": cmd = "put gdInsert(" + cont + ", " + join(xs) + ") into " + cont; break;
				// (with a function that says which goes first: its handler called for each pair, §12)
				case "sort_custom": if (a == null) return null; callUsed = true; cmd = "put gdSortCustom(" + cont + ", " + a + ") into " + cont; break;
				case "remove_at": cmd = "put gdRemoveAt(" + cont + ", " + a + ") into " + cont; break;
				case "erase": cmd = "put gdErase(" + cont + ", " + a + ") into " + cont; break;
				case "clear": cmd = arr.ty.equals("?") ? "put gdClear(" + cont + ") into " + cont : "put empty into " + cont; break;
				case "shuffle": cmd = "put gdShuffle(" + cont + ") into " + cont; break;
				case "sort": cmd = "put gdSort(" + cont + ") into " + cont; break;
				case "reverse": cmd = "put gdReverse(" + cont + ") into " + cont; break;
				case "resize": cmd = "put gdResize(" + cont + ", " + a + ") into " + cont; break;
				// (a PackedByteArray's bytes, 0-255; two of them the low one first as Godot puts them)
				case "encode_u8": case "encode_s8": case "encode_u16": case "encode_s16": {
					String off = xs.get(0).c, v = xs.get(1).c;
					if (!off.matches("[\\w.]+")) { String t = temp(); pre.add("put " + off + " into " + t); off = t; }
					if (!v.matches("[\\w.]+")) { String t = temp(); pre.add("put " + v + " into " + t); v = t; }
					String low = "put (" + v + " mod 256 + 256) mod 256 into " + cont + "[" + off + "]";
					if (m.endsWith("8")) { cmd = low; break; }
					pre.add(low);
					cmd = "put ((" + v + " - " + cont + "[" + off + "]) / 256 mod 256 + 256) mod 256 into " + cont + "[" + off + " + 1]";
					break;
				}
				case "fill": cmd = "put gdFill(" + cont + ", " + a + ") into " + cont; break;
				case "pop_at": {
					String t = temp();
					pre.add("put " + cont + "[" + index(xs.get(0), cont) + "] into " + t);
					pre.add("put gdRemoveAt(" + cont + ", " + a + ") into " + cont);
					return stmt ? new X("", "cmd", 9) : new X(t, et, 9, true);
				}
				case "pop_back": case "pop_front": {
					String v = m.equals("pop_back") ? "gdBack(" + cont + ")" : cont + "[0]";
					String rm = "put gdRemoveAt(" + cont + ", " + (m.equals("pop_back") ? "-1" : "0") + ") into " + cont;
					if (stmt) return new X(rm, "cmd", 9);
					String t = temp();
					pre.add("put " + v + " into " + t);
					pre.add(rm);
					return new X(t, et, 9, true);
				}
				default: return null;
			}
			if (!stmt) throw new No(m + " in an expression");
			return new X(cmd, "cmd", 9);
		}

		/** filter / map / any / all with a lambda of one value: a loop before the line */
		X withLambda(X arr, String m, GdParse.Fn lam) {
			if (lam.params.size() != 1 || lam.body.size() != 1) throw new No(m + " with a long lambda");
			GdParse.St s = lam.body.get(0);
			GdParse.E body = s.k.equals("return") ? s.e : s.k.equals("expr") ? s.e : null;
			if (body == null) throw new No(m + " with a lambda");
			String from = at(arr), t = temp(), i = temp();
			scopes.add(new HashMap<>());
			String p = declare(lam.params.get(0).name, lam.params.get(0).type != null ? ty(lam.params.get(0).type, c) : elem(arr.ty));
			List<String> keep = pre;
			pre = new ArrayList<>();
			X v = ex(body);
			if (!m.equals("map")) v = bool(v);
			List<String> inner = pre;
			pre = keep;
			scopes.remove(scopes.size() - 1);
			pre.add("put " + (m.equals("any") ? "false" : m.equals("all") ? "true" : "empty") + " into " + t);
			pre.add("repeat with " + i + " = 0 to gdLen(" + from + ") - 1");
			pre.add("  put " + from + "[" + i + "] into " + p);
			for (String l : inner) pre.add("  " + l);
			switch (m) {
				case "filter": pre.add("  if " + v.c + " then put " + p + " into " + t + "[gdLen(" + t + ")]"); break;
				case "map": pre.add("  put " + v.c + " into " + t + "[" + i + "]"); break;
				case "any": pre.add("  if " + v.c + " then"); pre.add("    put true into " + t); pre.add("    exit repeat"); pre.add("  end if"); break;
				default: pre.add("  if not " + paren(v, 8) + " then"); pre.add("    put false into " + t); pre.add("    exit repeat"); pre.add("  end if");
			}
			pre.add("end repeat");
			return new X(t, m.equals("filter") ? arr.ty : m.equals("map") ? "Array" : "bool", 9, true);
		}

		X dict(GdParse.E o, X d, String m, List<GdParse.E> as, boolean stmt) {
			List<X> xs;
			switch (m) {
				case "get": xs = args(as); return new X((d.ty.equals("Dict") ? "gdDGet(" : "gdGet(") + d.c + ", " + join(xs) + (xs.size() == 1 ? ", empty" : "") + ")", "?", 9, d.calls);
				case "has": xs = args(as); return new X("gdHas(" + d.c + ", " + xs.get(0).c + ")", "bool", 9, d.calls);
				case "has_all": xs = args(as); return new X("gdHasAll(" + d.c + ", " + xs.get(0).c + ")", "bool", 9, d.calls);
				case "keys": return new X("gdDictKeys(" + d.c + ")", "Array", 9, d.calls);
				case "values": return new X("gdValues(" + d.c + ")", "Array", 9, d.calls);
				case "size": return new X("gdLen(" + d.c + ")", "int", 9, d.calls);
				case "is_empty": return new X("(gdLen(" + d.c + ") = 0)", "bool", 9, d.calls);
				case "duplicate": xs = args(as); return new X("gdCopy(" + d.c + ", " + (xs.isEmpty() ? "false" : xs.get(0).c) + ")", d.ty, 9, d.calls);
				case "find_key": throw new No("find_key");
				default:
			}
			xs = args(as);
			if (d.ty.equals("Dict")) {
				// (a dictionary is changed where it is: its number stays in every variable that has it)
				String id = at(d);
				switch (m) {
					case "erase": return stmt ? new X("get gdDictErase(" + id + ", " + xs.get(0).c + ")", "cmd", 9) : new X("gdHas(" + id + ", " + xs.get(0).c + ")", "bool", 9);
					case "clear": return new X("get gdClear(" + id + ")", "cmd", 9);
					case "merge": return new X("get gdMerge(" + id + ", " + join(xs) + ")", "cmd", 9);
					default: return null;
				}
			}
			String cont = container(o);
			switch (m) {
				case "erase": if (stmt) return new X("put gdDictErase(" + cont + ", " + xs.get(0).c + ") into " + cont, "cmd", 9); throw new No("erase's value");
				case "clear": return new X("put gdClear(" + cont + ") into " + cont, "cmd", 9);
				case "merge": return new X("put gdMerge(" + cont + ", " + join(xs) + ") into " + cont, "cmd", 9);
				default: return null;
			}
		}

		/** A Transform2D's methods (Godot's: scaled, rotated and translated are the global ones, *_local the local ones) */
		/** Basis's and Transform3D's own functions: Basis.from_euler(), Basis.looking_at()… (§13.2) */
		X basisStatic(String g, String m, List<X> xs) {
			boolean calls = calls(xs);
			String a = xs.isEmpty() ? null : xs.get(0).c, b = xs.size() < 2 ? "\"0,1,0\"" : xs.get(1).c;
			switch (g + "." + m) {
				case "Basis.from_euler": return a == null ? null : new X("gdBasMake(" + a + ", \"1,1,1\")", "Bas3", 9, calls);
				case "Basis.from_scale": return a == null ? null : new X("gdBasMake(\"0,0,0\", " + a + ")", "Bas3", 9, calls);
				case "Basis.looking_at": return a == null ? null : new X("gdBasLook(" + a + ", " + b + ")", "Bas3", 9, calls);
				default: return null;
			}
		}

		/** A Transform3D's and a Basis's methods (§13.2) */
		X xform3(X t, String m, List<X> xs) {
			boolean calls = t.calls || calls(xs), xf = t.ty.equals("Xf3");
			String a = xs.isEmpty() ? null : xs.get(0).c, b = xs.size() < 2 ? null : xs.get(1).c;
			String bas = xf ? "(item 1 to 9 of " + t.c + ")" : t.c, org = xf ? "(item 10 to 12 of " + t.c + ")" : null;
			String withOrg = xf ? " & \",\" & " + org : "";
			switch (m) {
				case "inverse": case "affine_inverse": return new X(xf ? "gdXf3Inv(" + t.c + ")" : "gdBasInv(" + t.c + ")", t.ty, 9, calls);
				case "orthonormalized": return new X("gdBasOrtho(" + bas + ")" + withOrg, t.ty, xf ? 4 : 9, calls);
				case "get_euler": return xf ? null : new X("gdBasEuler(" + t.c + ")", "Vector3", 9, calls);
				case "get_scale": return xf ? null : new X("gdBasScale(" + t.c + ")", "Vector3", 9, calls);
				case "transposed": return xf ? null : new X("gdBasT(" + t.c + ")", "Bas3", 9, calls);
				case "rotated": return b == null ? null : xf ? new X("gdXf3Mul(gdBasAxis(gdV3Norm(" + a + "), " + b + ") & \",0,0,0\", " + t.c + ")", "Xf3", 9, calls)
					: new X("gdBasMul(gdBasAxis(gdV3Norm(" + a + "), " + b + "), " + t.c + ")", "Bas3", 9, calls);
				case "rotated_local": return b == null ? null : xf ? new X("gdXf3Mul(" + t.c + ", gdBasAxis(gdV3Norm(" + a + "), " + b + ") & \",0,0,0\")", "Xf3", 9, calls)
					: new X("gdBasMul(" + t.c + ", gdBasAxis(gdV3Norm(" + a + "), " + b + "))", "Bas3", 9, calls);
				case "scaled": return a == null ? null : xf ? new X("gdXf3Mul(gdBasMake(\"0,0,0\", " + a + ") & \",0,0,0\", " + t.c + ")", "Xf3", 9, calls)
					: new X("gdBasMul(gdBasMake(\"0,0,0\", " + a + "), " + t.c + ")", "Bas3", 9, calls);
				case "translated": return a == null || !xf ? null : new X(bas + " & \",\" & gdV3Add(" + org + ", " + a + ")", "Xf3", 4, calls);
				case "translated_local": return a == null || !xf ? null : new X(bas + " & \",\" & gdV3Add(" + org + ", gdBasXf(" + bas + ", " + a + "))", "Xf3", 4, calls);
				case "looking_at": {
					if (a == null) return null;
					String up = b == null ? "\"0,1,0\"" : b;
					return xf ? new X("gdBasLook(gdV3Sub(" + a + ", " + org + "), " + up + ") & \",\" & " + org, "Xf3", 4, calls)
						: new X("gdBasLook(" + a + ", " + up + ")", "Bas3", 9, calls);
				}
				case "xform": return a == null ? null : new X(xf ? "gdXf3Point(" + t.c + ", " + a + ")" : "gdBasXf(" + t.c + ", " + a + ")", "Vector3", 9, calls);
				case "xform_inv": return a == null ? null : new X(xf ? "gdXf3Point(gdXf3Inv(" + t.c + "), " + a + ")" : "gdBasXf(gdBasInv(" + t.c + "), " + a + ")", "Vector3", 9, calls);
				case "interpolate_with": case "slerp":
					return a == null || b == null ? null : new X("gdXf3Lerp(" + t.c + ", " + a + ", " + b + ")", t.ty, 9, calls);
				default: return null;
			}
		}

		/** A scene's instantiate(): a function of the stack's script makes its nodes, the import read them (§13.2) */
		X instantiate(X sc) {
			if (sc.c.matches("\"res://[^\"]+\\.tscn\"")) {
				String path = sc.c.substring(1, sc.c.length() - 1), h = scene(path);
				if (h == null) throw new No("a scene not read: " + path);
				Ci k = sceneRoot(path);
				return new X(h + "()", k != null ? "One:" + k.key : "Node", 9, true);
			}
			sceneMake = true;
			return new X("gdSceneMake(" + sc.c + ")", "Node", 9, true);
		}

		/** A 3D node's or a 3D resource's methods (GODOT-NODES-SPEC-ja.md §13.2), or null */
		X space(X n, String gc, String m, List<X> xs, boolean stmt) {
			globals.add("gdObjects");
			boolean calls = n.calls || calls(xs);
			String nc = n.c, a0 = xs.isEmpty() ? null : xs.get(0).c, a1 = xs.size() < 2 ? null : xs.get(1).c;
			String c = gc == null ? "" : gc;
			boolean st = c.equals("SurfaceTool") || gc == null && SURFACE_TOOL.contains(m);
			String cmd = null;
			X val = null;
			switch (m) {
				case "look_at": if (a0 == null) return null; cmd = "gd3LookAt " + nc + ", " + a0 + ", " + (a1 == null ? "empty" : a1); break;
				case "look_at_from_position": if (a1 == null) return null; cmd = "gd3LookFrom " + nc + ", " + a0 + ", " + a1 + ", " + (xs.size() > 2 ? xs.get(2).c : "empty"); break;
				case "rotate_x": case "rotate_y": case "rotate_z": if (a0 == null) return null; cmd = "gd3Rotate " + nc + ", \"" + m.charAt(7) + "\", " + a0 + ", false"; break;
				case "rotate": if (a1 == null || c.endsWith("2D")) return null; cmd = "gd3Rotate " + nc + ", " + a0 + ", " + a1 + ", false"; break;
				case "rotate_object_local": if (a1 == null) return null; cmd = "gd3Rotate " + nc + ", " + a0 + ", " + a1 + ", true"; break;
				case "translate": case "translate_object_local": if (a0 == null || c.endsWith("2D")) return null; cmd = "gd3Translate " + nc + ", " + a0 + ", true"; break;
				case "global_translate": if (a0 == null) return null; cmd = "gd3Translate " + nc + ", " + a0 + ", false"; break;
				case "to_global": if (a0 == null || c.endsWith("2D")) return null; val = new X("gdXf3Point(gdNGet(" + nc + ", \"global_transform\"), " + a0 + ")", "Vector3", 9, true); break;
				case "to_local": if (a0 == null || c.endsWith("2D")) return null; val = new X("gdXf3Point(gdXf3Inv(gdNGet(" + nc + ", \"global_transform\")), " + a0 + ")", "Vector3", 9, true); break;
				case "get_global_transform": case "get_transform": case "get_global_basis": case "get_basis":
					val = new X("gdNGet(" + nc + ", " + GodotDraft.quote(m.substring(4)) + ")", m.endsWith("basis") ? "Bas3" : "Xf3", 9, true); break;
				case "set_global_transform": case "set_transform": case "set_basis": case "set_global_basis": case "set_rotation_degrees":
					if (a0 == null) return null; cmd = "gdNSet " + nc + ", " + GodotDraft.quote(m.substring(4)) + ", " + a0; break;
				case "get_rotation_degrees": val = new X("gdNGet(" + nc + ", \"rotation_degrees\")", "Vector3", 9, true); break;
				// (a body's shapes' triangles and points, the world it is in: §13.4)
				case "set_faces": case "set_points": if (a0 == null) return null; cmd = "gdNSet " + nc + ", " + GodotDraft.quote(m.substring(4)) + ", " + a0; break;
				case "get_faces": case "get_points": val = new X("gdNGet(" + nc + ", " + GodotDraft.quote(m.substring(4)) + ")", "Array<Vector3>", 9, true); break;
				case "get_world_3d": val = new X("\"world3d\"", "W3D", 9); break;
				case "make_current": cmd = "gdNSet " + nc + ", \"current\", true"; break;
				case "clear_current": cmd = "gdNSet " + nc + ", \"current\", false"; break;
				case "is_current": val = new X("(gdNGet(" + nc + ", \"current\") is true)", "bool", 9, true); break;
				case "unproject_position": if (a0 == null) return null; val = new X("gd3Unproject(" + nc + ", " + a0 + ")", "Vector2", 9, true); break;
				case "is_position_behind": if (a0 == null) return null; val = new X("gd3Behind(" + nc + ", " + a0 + ")", "bool", 9, true); break;
				case "project_ray_origin": if (a0 == null) return null; val = new X("gd3RayFrom(" + nc + ", " + a0 + ")", "Vector3", 9, true); break;
				case "project_ray_normal": if (a0 == null) return null; val = new X("gd3RayDir(" + nc + ", " + a0 + ")", "Vector3", 9, true); break;
				case "project_position": if (a1 == null) return null; val = new X("gdV3Add(gd3RayFrom(" + nc + ", " + a0 + "), gdV3Mul(gd3RayDir(" + nc + ", " + a0 + "), " + a1 + "))", "Vector3", 9, true); break;
				case "set_surface_override_material": if (a1 == null) return null; cmd = "gd3SurfOverride " + nc + ", " + a0 + ", " + a1; break;
				case "get_surface_override_material": if (a0 == null) return null; val = new X("gdObjects[" + nc + "][\"@sov\" & " + a0 + "]", "Node", 9, calls); break;
				case "get_active_material": val = new X("gd3MatOf(" + nc + ")", "Node", 9, true); break;
				case "set_shader_parameter": if (a1 == null) return null; cmd = "gd3Param " + nc + ", " + a0 + ", " + a1; break;
				case "get_shader_parameter": if (a0 == null) return null; val = new X("gdObjects[" + nc + "][\"p:\" & " + a0 + "]", "?", 9, calls); break;
				case "restart": if (!c.contains("Particles3D")) return null; cmd = "gd3Restart " + nc; break;
				// (a SurfaceTool: the points it is given, a surface of a mesh when committed)
				case "begin": case "clear": if (!st) return null; cmd = "gdStBegin " + nc; break;
				case "set_color": case "set_normal": case "set_uv":
					if (!c.equals("SurfaceTool") || a0 == null) return null;
					cmd = "gdStSet " + nc + ", \"@c" + (m.equals("set_color") ? "c" : m.equals("set_normal") ? "n" : "uv") + "\", " + a0; break;
				case "set_material": if (!st || a0 == null) return null; cmd = "put " + a0 + " into gdObjects[" + nc + "][\"@mat\"]"; break;
				case "add_vertex": if (!st || a0 == null) return null; cmd = "gdStVertex " + nc + ", " + a0; break;
				case "add_index": if (!st || a0 == null) return null; cmd = "gdStIndex " + nc + ", " + a0; break;
				case "generate_normals": case "generate_tangents": case "index": case "deindex": case "optimize_indices_for_cache": case "set_smooth_group":
					if (!st) return null; cmd = ""; break;
				case "commit": if (!st) return null; val = new X("gdStCommit(" + nc + ", " + (a0 == null ? "empty" : a0) + ")", "Node", 9, true); break;
				// (an ArrayMesh's surfaces, a mesh's materials)
				case "add_surface_from_arrays": if (a1 == null) return null; cmd = "gdAmAdd " + nc + ", " + a1; break;
				case "surface_set_material": if (a1 == null) return null; cmd = "gdAmMaterial " + nc + ", " + a0 + ", " + a1; break;
				case "surface_get_material": if (a0 == null) return null; val = new X("line (" + a0 + ") + 1 of gdObjects[" + nc + "][\"@mats\"]", "Node", 4, calls); break;
				case "clear_surfaces": cmd = "gdAmClear " + nc; break;
				case "get_surface_count": val = new X("gd3SurfCount(" + nc + ")", "int", 9, true); break;
				case "surface_get_arrays": if (a0 == null) return null; val = new X("gd3SurfArrays(" + nc + ", " + a0 + ")", "Array", 9, true); break;
				case "surface_get_primitive_type": val = new X("3", "int", 9); break;
				// (a MultiMesh's instances)
				case "set_instance_transform": if (a1 == null) return null; cmd = "gdMmSet " + nc + ", \"@xf\", " + a0 + ", " + a1; break;
				case "set_instance_color": if (a1 == null) return null; cmd = "gdMmSet " + nc + ", \"@col\", " + a0 + ", " + a1; break;
				case "get_instance_transform": if (a0 == null) return null; val = new X("gdObjects[" + nc + "][\"@xf\"][" + a0 + "]", "Xf3", 9, calls); break;
				default: return null;
			}
			if (cmd != null) {
				if (!stmt) return null;
				return new X(cmd, "cmd", 9, true);
			}
			if (stmt && val.c.startsWith("gdStCommit(")) return new X("get " + val.c, "cmd", 9, true);
			return val;
		}

		X xform(X t, String m, List<X> xs) {
			boolean calls = t.calls || calls(xs);
			String a = xs.isEmpty() ? null : xs.get(0).c;
			switch (m) {
				case "scaled": return a == null ? null : new X("gdXfMul(gdXfScale(" + a + "), " + t.c + ")", "Xf", 9, calls);
				case "scaled_local": return a == null ? null : new X("gdXfMul(" + t.c + ", gdXfScale(" + a + "))", "Xf", 9, calls);
				case "rotated": return a == null ? null : new X("gdXfMul(gdXfRot(" + a + ", \"0,0\"), " + t.c + ")", "Xf", 9, calls);
				case "rotated_local": return a == null ? null : new X("gdXfMul(" + t.c + ", gdXfRot(" + a + ", \"0,0\"))", "Xf", 9, calls);
				case "translated": return a == null ? null : new X("gdXfMul(gdXfRot(0, " + a + "), " + t.c + ")", "Xf", 9, calls);
				case "translated_local": return a == null ? null : new X("gdXfMul(" + t.c + ", gdXfRot(0, " + a + "))", "Xf", 9, calls);
				case "affine_inverse": case "inverse": return new X("gdXfInvert(" + t.c + ")", "Xf", 9, calls);
				case "basis_xform": return a == null ? null : new X("gdXfPoint(gdXfBasis(" + t.c + "), " + a + ")", "Vector2", 9, calls);
				case "basis_xform_inv": return a == null ? null : new X("gdXfPoint(gdXfInvert(gdXfBasis(" + t.c + ")), " + a + ")", "Vector2", 9, calls);
				case "get_origin": return new X("(item 5 to 6 of " + t.c + ")", "Vector2", 9, calls);
				case "get_rotation": return new X("atan2(item 2 of " + t.c + ", item 1 of " + t.c + ")", "float", 9, calls);
				case "get_scale": return new X("gdXfScaleOf(" + t.c + ")", "Vector2", 9, calls);
				case "interpolate_with": return xs.size() < 2 ? null : new X("gdXfLerp(" + t.c + ", " + join(xs) + ")", "Xf", 9, calls);
				default: return null;
			}
		}

		X vector(X v, String m, List<X> xs) {
			String a = xs.isEmpty() ? null : xs.get(0).c;
			switch (m) {
				case "length": return new X("gdVLen(" + v.c + ")", "float", 9);
				case "length_squared": return new X("(gdVLen(" + v.c + ") ^ 2)", "float", 9);
				case "normalized": return new X("gdVNorm(" + v.c + ")", "Vector2", 9);
				case "distance_to": return new X("gdVLen(gdVSub(" + v.c + ", " + a + "))", "float", 9);
				case "distance_squared_to": return new X("(gdVLen(gdVSub(" + v.c + ", " + a + ")) ^ 2)", "float", 9);
				case "direction_to": return new X("gdVNorm(gdVSub(" + a + ", " + v.c + "))", "Vector2", 9);
				case "dot": return new X("gdVDot(" + v.c + ", " + a + ")", "float", 9);
				case "abs": return new X("gdVMap(" + v.c + ", \"abs\")", "Vector2", 9);
				case "floor": return new X("gdVMap(" + v.c + ", \"floor\")", "Vector2", 9);
				case "ceil": return new X("gdVMap(" + v.c + ", \"ceil\")", "Vector2", 9);
				case "round": return new X("gdVMap(" + v.c + ", \"round\")", "Vector2", 9);
				case "lerp": return new X("gdVLerp(" + v.c + ", " + join(xs) + ")", "Vector2", 9);
				case "angle": return new X("gdAtan2(item 2 of " + v.c + ", item 1 of " + v.c + ")", "float", 9);
				case "is_zero_approx": return new X("(gdVLen(" + v.c + ") < 0.00001)", "bool", 9);
				case "clamp": return new X("gdVClamp(" + v.c + ", " + join(xs) + ")", "Vector2", 9);
				case "rotated": return new X("gdVRot(" + v.c + ", " + a + ")", "Vector2", 9);
				case "orthogonal": return new X("gdVRot(" + v.c + ", pi / 2)", "Vector2", 9);
				case "sign": return new X("gdVMap(" + v.c + ", \"sign\")", "Vector2", 9);
				case "limit_length": return new X("gdVLimit(" + v.c + ", " + (a == null ? "1" : a) + ")", "Vector2", 9);
				case "move_toward": if (xs.size() != 2) return null; return new X("gdVToward(" + v.c + ", " + join(xs) + ")", "Vector2", 9);
				default: return null;
			}
		}

		/** A Vector3's methods (GODOT-NODES-SPEC-ja.md §13.2); in a 3D game a vector whose type is not known too (the helpers see
		 *  two or three numbers when they run) */
		X vector3(X v, String m, List<X> xs) {
			String a = xs.isEmpty() ? null : xs.get(0).c;
			boolean three3 = v.ty.equals("Vector3");
			String vt = three3 ? "Vector3" : "?";
			switch (m) {
				case "length": return new X("gdV3Len(" + v.c + ")", "float", 9);
				case "length_squared": return new X("(gdV3Len(" + v.c + ") ^ 2)", "float", 9);
				case "normalized": return new X("gdV3Norm(" + v.c + ")", vt, 9);
				case "distance_to": return a == null ? null : new X("gdV3Len(gdV3Sub(" + v.c + ", " + a + "))", "float", 9);
				case "distance_squared_to": return a == null ? null : new X("(gdV3Len(gdV3Sub(" + v.c + ", " + a + ")) ^ 2)", "float", 9);
				case "direction_to": return a == null ? null : new X("gdV3Norm(gdV3Sub(" + a + ", " + v.c + "))", vt, 9);
				case "dot": return a == null ? null : new X("gdV3Dot(" + v.c + ", " + a + ")", "float", 9);
				case "cross": return a == null ? null : new X("gdV3Cross(" + v.c + ", " + a + ")", "Vector3", 9);
				case "abs": case "floor": case "ceil": case "round": case "sign": return new X("gdV3Map(" + v.c + ", \"" + m + "\")", vt, 9);
				case "lerp": case "slerp": return xs.size() != 2 ? null : new X("gdV3Lerp(" + v.c + ", " + join(xs) + ")", vt, 9);
				case "is_zero_approx": return new X("(gdV3Len(" + v.c + ") < 0.00001)", "bool", 9);
				case "is_equal_approx": return a == null ? null : new X("(gdV3Len(gdV3Sub(" + v.c + ", " + a + ")) < 0.00001)", "bool", 9);
				case "limit_length": return new X("gdV3Limit(" + v.c + ", " + (a == null ? "1" : a) + ")", vt, 9);
				case "move_toward": return xs.size() != 2 ? null : new X("gdV3Toward(" + v.c + ", " + join(xs) + ")", vt, 9);
				case "clamp": return xs.size() != 2 ? null : new X("gdV3Clamp(" + v.c + ", " + join(xs) + ")", vt, 9);
				case "rotated": return xs.size() != 2 ? null : new X("gdV3Rot(" + v.c + ", " + join(xs) + ")", vt, 9);
				case "angle_to": return a == null ? null : new X("gdV3Angle(" + v.c + ", " + a + ")", "float", 9);
				case "signed_angle_to": return xs.size() != 2 ? null : new X("gdV3SAngle(" + v.c + ", " + join(xs) + ")", "float", 9);
				case "project": return a == null ? null : new X("gdV3Mul(" + a + ", gdV3Dot(" + v.c + ", " + a + ") / gdV3Dot(" + a + ", " + a + "))", vt, 9);
				case "slide": return a == null ? null : new X("gdV3Sub(" + v.c + ", gdV3Mul(" + a + ", gdV3Dot(" + v.c + ", " + a + ")))", vt, 9);
				case "bounce": return a == null ? null : new X("gdV3Sub(" + v.c + ", gdV3Mul(" + a + ", 2 * gdV3Dot(" + v.c + ", " + a + ")))", vt, 9);
				case "reflect": return a == null ? null : new X("gdV3Sub(gdV3Mul(" + a + ", 2 * gdV3Dot(" + v.c + ", " + a + ")), " + v.c + ")", vt, 9);
				case "snapped": return a == null ? null : new X("gdV3Snap(" + v.c + ", " + a + ")", vt, 9);
				case "inverse": return new X("gdV3Div(\"1,1,1\", " + v.c + ")", vt, 9);
				case "max_axis_index": return new X("gdV3Axis(" + v.c + ", 1)", "int", 9);
				case "is_finite": return new X("gdIsNums(" + v.c + ", 3)", "bool", 9);
				case "min_axis_index": return new X("gdV3Axis(" + v.c + ", -1)", "int", 9);
				default:
					// (a vector of two numbers in a 3D game: the 2D one's)
					if (!three3) return vector(v, m, xs);
					return null;
			}
		}

		X rect(X r0, String m, List<X> xs) {
			switch (m) {
				case "has_point": return new X("gdHasPoint(" + r0.c + ", " + xs.get(0).c + ")", "bool", 9);
				case "get_center": return new X("gdRectCenter(" + r0.c + ")", "Vector2", 9);
				case "grow": return new X("gdRectGrow(" + r0.c + ", " + xs.get(0).c + ")", "Rect2", 9);
				case "grow_individual": if (xs.size() != 4) return null; return new X("gdRectGrowSides(" + r0.c + ", " + join(xs) + ")", "Rect2", 9);
				case "intersects": return new X("gdRectMeets(" + r0.c + ", " + xs.get(0).c + ")", "bool", 9);
				case "has_area": return new X("(item 3 of " + r0.c + " > 0 and item 4 of " + r0.c + " > 0)", "bool", 4);
				default: return null;
			}
		}

		X rng(String m, List<X> xs, boolean stmt) {
			switch (m) {
				case "randi_range": return new X("gdRandi(" + join(xs) + ")", "int", 9);
				case "randf_range": return new X("gdRandf(" + join(xs) + ")", "float", 9);
				case "randf": return new X("gdRandf()", "float", 9);
				case "randi": return new X("(random(2147483647) - 1)", "int", 9);
				case "randomize": if (stmt) return new X("", "cmd", 9); return null;
				default: return null;
			}
		}

		/** A ConfigFile's methods: its values are kept in the save data (SAVE-INSPECT-SPEC-ja.md §3), one savedValue per file
		 *  path holding the "section/key" values; load and save answer OK (save: ERR_FILE_NOT_FOUND from load when none) */
		/** The folder a path made as the script runs loads a sound from ("res://a/" + n + ".wav", "res://a/%s.ogg" % n), or null */
		/** A path an expression makes, what is not known as "*" ("res://assets/art/*.png"), or null */
		String glob(GdParse.E e, int depth) {
			if (e == null || depth > 8) return null;
			switch (e.k) {
				case "str": return e.s;
				case "bin":
					if (e.s.equals("+")) { String a = glob(e.a, depth + 1), b = glob(e.b, depth + 1); return a == null || b == null ? null : a + b; }
					if (e.s.equals("%") && e.a.k.equals("str")) return e.a.s.replaceAll("%[-+ 0#]*\\d*(\\.\\d+)?[sdif]", "*");
					return null;
				case "name": {
					GdParse.E init = localInit.get(e.s);
					if (init != null && !reassigned.contains(e.s)) { String g = glob(init, depth + 1); if (g != null) return g; }
					// (a constant of the class: its value)
					if (find(e.s) == null) {
						Mi mi = memberOf(c, e.s);
						if (mi != null && mi.isConst && mi.m != null && mi.m.init != null) { String g = glob(mi.m.init, depth + 1); if (g != null) return g; }
					}
					return "*";
				}
				default: return "*";
			}
		}

		/** The paths an expression may be (each branch of an if-else its own; a parameter of the function: what its callers
		 *  give it), or null */
		List<String> globs(GdParse.E e, int depth) {
			if (e == null || depth > 8) return null;
			if (e.k.equals("name") && find(e.s) != null && !localInit.containsKey(e.s) && !reassigned.contains(e.s)) {
				int at = -1;
				for (int i = 0; i < f.params.size(); i++) if (f.params.get(i).name.equals(e.s)) at = i;
				if (at >= 0) { List<String> out = pathsGiven(f.name, at); return out == null || out.isEmpty() ? null : out; }
			}
			// (a local given one of some paths: var path = A if c else B)
			if (e.k.equals("name") && localInit.containsKey(e.s) && !reassigned.contains(e.s) && localInit.get(e.s).k.equals("tern")) return globs(localInit.get(e.s), depth + 1);
			if (e.k.equals("tern")) {
				List<String> a = globs(e.a, depth + 1), b = globs(e.c, depth + 1);
				if (a == null || b == null) return null;
				a.addAll(b);
				return a;
			}
			// (a function of the class that gives one of some paths: load(_sheet_path(kind)); an empty one is not loaded)
			if (e.k.equals("call") && e.a.k.equals("name") && find(e.a.s) == null) {
				Fi fi = null;
				for (Ci k = c; k != null && fi == null; k = k.parent) fi = k.fns.get(e.a.s);
				if (fi == null) return null;
				List<GdParse.E> rs = new ArrayList<>();
				returns(fi.f.body, rs);
				List<String> out = new ArrayList<>();
				for (GdParse.E x : rs) {
					if (x == null) return null;
					if (x.k.equals("str") && x.s.isEmpty()) continue;
					String g = glob(x, depth + 1);
					if (g == null || g.equals("*")) return null;
					out.add(g);
				}
				return out.isEmpty() ? null : out;
			}
			String g = glob(e, depth);
			return g == null ? null : new ArrayList<>(List.of(g));
		}

		/** The first values of the function's locals (a path kept in a local and loaded) */
		final Map<String, GdParse.E> localInit = new HashMap<>();

		String soundFolder(GdParse.E e) {
			GdParse.E first = e, last = e;
			while (first.k.equals("bin") && (first.s.equals("+") || first.s.equals("%"))) first = first.a;
			while (last.k.equals("bin") && last.s.equals("+")) last = last.b;
			if (!first.k.equals("str") || !first.s.startsWith("res://") || first.s.lastIndexOf('/') < "res://".length()) return null;
			String end = e.k.equals("bin") && e.s.equals("%") ? first.s : last.k.equals("str") ? last.s : "";
			if (!end.matches("(?is).*\\.(wav|ogg|mp3)")) return null;
			return first.s.substring(0, first.s.lastIndexOf('/') + 1);
		}

		/** The AudioServer's buses (SOUND-MIXER-SPEC-ja.md §8): each a sound channel, its volume and mute the channel's (gdBusSet) */
		X bus(String m, List<X> xs, boolean stmt) {
			String i = xs.isEmpty() ? null : xs.get(0).c;
			if (xs.size() == 2 && stmt) {
				String k = switch (m) { case "set_bus_volume_db" -> "db"; case "set_bus_volume_linear" -> "linear"; case "set_bus_mute" -> "mute"; case "set_bus_send" -> "send"; default -> null; };
				if (k != null) return new X("gdBusSet " + i + ", \"" + k + "\", " + (k.equals("mute") ? bool(xs.get(1)).c : xs.get(1).c), "cmd", 9, true);
			}
			if (xs.isEmpty() && m.equals("get_bus_count")) return new X("gdBusCounted()", "int", 9, true);
			if (xs.size() != 1) return null;
			switch (m) {
				case "get_bus_index": return new X("gdBusIndex(" + i + ")", "int", 9, true);
				case "get_bus_name": return new X("gdBusGet(" + i + ", \"name\")", "String", 9, true);
				case "get_bus_send": return new X("gdBusGet(" + i + ", \"send\")", "String", 9, true);
				case "get_bus_volume_db": return new X("gdBusGet(" + i + ", \"db\")", "float", 9, true);
				case "get_bus_volume_linear": return new X("gdBusGet(" + i + ", \"linear\")", "float", 9, true);
				case "is_bus_mute": return new X("gdBusGet(" + i + ", \"mute\")", "bool", 9, true);
				default: return null;
			}
		}

		/** A sound player's methods: play starts its sound with HyperZebraTalk's play (a looping one with play … looping) */
		X player(X recv, String m, List<X> xs, boolean stmt) {
			String cmd;
			switch (m) {
				case "play": cmd = "gdAudioPlay " + recv.c; break;
				case "stop": cmd = "gdAudioStop " + recv.c; break;
				case "is_playing": return new X("gdAudioPlaying(" + recv.c + ")", "bool", 9, true);
				// (the seconds since it started, by the clock: the music a rhythm game keeps time with, §12)
				case "get_playback_position": return new X("gdAudioPos(" + recv.c + ")", "float", 9, true);
				default: return null;
			}
			if (stmt) return new X(cmd, "cmd", 9, true);
			pre.add(cmd);
			return new X("empty", "?", 9);
		}

		/** A SpriteFrames' methods: its animations (their frames' textures, speeds and loops) in gdObjects, GODOT-NODES-SPEC-ja.md §9.2 */
		X frames(X recv, String m, List<X> xs, boolean stmt) {
			String f = recv.c, a0 = xs.isEmpty() ? null : xs.get(0).c, a1 = xs.size() < 2 ? null : xs.get(1).c;
			String cmd;
			switch (m) {
				case "add_animation": if (a0 == null) return null; cmd = "gdFrAdd " + f + ", " + a0; break;
				case "remove_animation": if (a0 == null) return null; cmd = "gdFrRemove " + f + ", " + a0; break;
				case "clear": if (a0 == null) return null; cmd = "gdFrClear " + f + ", " + a0; break;
				case "add_frame":
					if (a1 == null) return null;
					cmd = "gdFrFrame " + f + ", " + a0 + ", " + a1 + ", " + (xs.size() > 2 ? xs.get(2).c : "1") + ", " + (xs.size() > 3 ? xs.get(3).c : "-1"); break;
				case "set_animation_speed": if (a1 == null) return null; globals.add("gdObjects"); cmd = "put " + a1 + " into gdObjects[" + at(recv) + "][\"fps/\" & " + a0 + "]"; break;
				case "set_animation_loop": if (a1 == null) return null; globals.add("gdObjects"); cmd = "put " + bool(xs.get(1)).c + " into gdObjects[" + at(recv) + "][\"loop/\" & " + a0 + "]"; break;
				case "get_animation_speed": if (a0 == null) return null; globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][\"fps/\" & " + a0 + "]", "float", 9, true);
				case "get_animation_loop": if (a0 == null) return null; globals.add("gdObjects"); return new X("(gdObjects[" + at(recv) + "][\"loop/\" & " + a0 + "] is true)", "bool", 9, true);
				case "get_frame_count": if (a0 == null) return null; return new X("gdFrCount(" + f + ", " + a0 + ")", "int", 9, true);
				case "get_frame_texture": if (a1 == null) return null; globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][\"t/\" & " + a0 + " & \"/\" & " + a1 + "]", "Tex", 9, true);
				case "get_frame_duration": if (a1 == null) return null; globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][\"d/\" & " + a0 + " & \"/\" & " + a1 + "]", "float", 9, true);
				case "has_animation": if (a0 == null) return null; return new X("gdFrHas(" + f + ", " + a0 + ")", "bool", 9, true);
				case "get_animation_names": return new X("gdFrNames(" + f + ")", "Array<String>", 9, true);
				default: return null;
			}
			if (stmt) return new X(cmd, "cmd", 9, true);
			pre.add(cmd);
			return new X("empty", "?", 9);
		}

		/** An Animation's methods (§12): its value tracks, each a node's property by its path and keys of times and values */
		X anim(X recv, String m, List<X> xs, boolean stmt) {
			String a = recv.c, a0 = xs.isEmpty() ? null : xs.get(0).c, a1 = xs.size() < 2 ? null : xs.get(1).c, a2 = xs.size() < 3 ? null : xs.get(2).c;
			String cmd;
			switch (m) {
				case "add_track": return new X("gdAnimAddTrack(" + a + (a0 == null ? "" : ", " + a0) + ")", "int", 9, true);
				case "find_track": if (a0 == null) return null; return new X("gdAnimFind(" + a + ", " + a0 + ")", "int", 9, true);
				case "get_track_count": globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][\"@n\"]", "int", 9, true);
				case "track_get_path": if (a0 == null) return null; globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][\"path/\" & " + paren(xs.get(0), 4) + "]", "String", 9, true);
				case "track_get_key_count": if (a0 == null) return null; return new X("gdAnimKeyCount(" + a + ", " + a0 + ")", "int", 9, true);
				case "track_set_path": if (a1 == null) return null; cmd = "gdAnimTrackPath " + a + ", " + a0 + ", " + a1; break;
				case "track_insert_key": if (a2 == null) return null; cmd = "gdAnimKey " + a + ", " + a0 + ", " + a1 + ", " + a2; break;
				case "track_set_key_value": if (a2 == null) return null; cmd = "gdAnimKeyValue " + a + ", " + a0 + ", " + a1 + ", " + a2; break;
				case "track_set_interpolation_type": if (a1 == null) return null; globals.add("gdObjects"); cmd = "put " + a1 + " into gdObjects[" + at(recv) + "][\"in/\" & " + paren(xs.get(0), 4) + "]"; break;
				case "remove_track": if (a0 == null) return null; cmd = "gdAnimRemoveTrack " + a + ", " + a0; break;
				case "clear": cmd = "gdAnimClear " + a; break;
				// (how a value track is updated, whether it wraps at the loop: as Godot's defaults)
				case "value_track_set_update_mode": case "track_set_interpolation_loop_wrap": case "track_set_enabled": cmd = ""; break;
				default: return null;
			}
			if (stmt) return new X(cmd, "cmd", 9, true);
			if (!cmd.isEmpty()) pre.add(cmd);
			return new X(m.equals("track_insert_key") ? "0" : "empty", "?", 9);
		}

		/** An AnimationLibrary's methods (§12): its animations by their names */
		X animLib(X recv, String m, List<X> xs, boolean stmt) {
			String l = recv.c, a0 = xs.isEmpty() ? null : xs.get(0).c, a1 = xs.size() < 2 ? null : xs.get(1).c;
			switch (m) {
				case "add_animation":
					if (a1 == null) return null;
					if (stmt) return new X("gdAnimLibAdd " + l + ", " + a0 + ", " + a1, "cmd", 9, true);
					pre.add("gdAnimLibAdd " + l + ", " + a0 + ", " + a1);
					return new X("0", "int", 9);
				case "remove_animation": if (a0 == null || !stmt) return null; return new X("gdAnimLibAdd " + l + ", " + a0 + ", empty", "cmd", 9, true);
				case "get_animation": if (a0 == null) return null; globals.add("gdObjects"); return new X("gdObjects[" + at(recv) + "][\"a/\" & " + paren(xs.get(0), 4) + "]", "Anim", 9, true);
				case "has_animation": if (a0 == null) return null; globals.add("gdObjects"); return new X("(gdObjects[" + at(recv) + "][\"a/\" & " + paren(xs.get(0), 4) + "] is not empty)", "bool", 9, true);
				case "get_animation_list": return new X("gdAnimLibNames(" + l + ")", "Array<String>", 9, true);
				default: return null;
			}
		}

		/** An AnimationPlayer's methods (§12): its libraries, the animation played; gdAnimStep moves it each frame */
		X animPlayer(X n, String m, List<X> xs, boolean stmt) {
			String p = n.c, a0 = xs.isEmpty() ? null : xs.get(0).c, a1 = xs.size() < 2 ? null : xs.get(1).c;
			String cmd;
			switch (m) {
				case "has_animation_library": if (a0 == null) return null; return new X("(gdAnimLibOf(" + p + ", " + a0 + ") is not empty)", "bool", 9, true);
				case "get_animation_library": if (a0 == null) return null; return new X("gdAnimLibOf(" + p + ", " + a0 + ")", "AnimLib", 9, true);
				case "has_animation": if (a0 == null) return null; return new X("(gdAnimOf(" + p + ", " + a0 + ") is not empty)", "bool", 9, true);
				case "get_animation": if (a0 == null) return null; return new X("gdAnimOf(" + p + ", " + a0 + ")", "Anim", 9, true);
				case "get_animation_list": return new X("gdAnimNames(" + p + ")", "Array<String>", 9, true);
				case "is_playing": return new X("(gdNGet(" + p + ", \"@play\") is true)", "bool", 9, true);
				case "get_current_animation": return new X("gdNGet(" + p + ", \"current_animation\")", "String", 9, true);
				case "get_assigned_animation": return new X("gdNGet(" + p + ", \"assigned_animation\")", "String", 9, true);
				case "get_current_animation_position": return new X("gdNGet(" + p + ", \"current_animation_position\")", "float", 9, true);
				case "get_current_animation_length": return new X("gdAnimLength(" + p + ")", "float", 9, true);
				case "add_animation_library": if (a1 == null) return null; cmd = "gdAnimLibPut " + p + ", " + a0 + ", " + a1; break;
				case "remove_animation_library": if (a0 == null) return null; cmd = "gdAnimLibPut " + p + ", " + a0 + ", empty"; break;
				// (play(name, blend, speed, from_end): the blend not done, the speed kept)
				case "play": cmd = "gdAnimPlay " + p + ", " + (a0 == null ? "empty" : a0) + (xs.size() > 2 ? ", " + xs.get(2).c : ""); break;
				case "play_backwards": cmd = "gdAnimPlay " + p + ", " + (a0 == null ? "empty" : a0) + ", -1"; break;
				case "stop": cmd = "gdAnimStop " + p + (a0 == null ? "" : ", " + a0); break;
				case "pause": cmd = "gdAnimPause " + p; break;
				case "seek": if (a0 == null) return null; cmd = "gdAnimSeek " + p + ", " + a0 + (a1 == null ? "" : ", " + a1); break;
				case "advance": if (a0 == null) return null; cmd = "gdAnimAdvance " + p + ", " + a0; break;
				case "queue": if (a0 == null) return null; cmd = "gdAnimQueue " + p + ", " + a0; break;
				case "clear_queue": cmd = "gdAnimQueue " + p + ", empty"; break;
				default: return null;
			}
			if (stmt) return new X(cmd, "cmd", 9, true);
			pre.add(cmd);
			return new X("empty", "?", 9);
		}

		/** The methods of an AnimatedSprite2D (play, stop, set_frame_and_progress…): its frames advanced each step by gdSpriteStep
		 *  (GODOT-NODES-SPEC-ja.md §9.2); null when m is not one of them */
		X sprite(X n, String m, List<X> xs, boolean stmt) {
			String nc = n.c;
			String a0 = xs.isEmpty() ? null : xs.get(0).c, a1 = xs.size() < 2 ? null : xs.get(1).c;
			String cmd = null;
			X val = null;
			switch (m) {
				case "play": case "play_backwards":
					cmd = "gdNPlay " + nc + ", " + (a0 == null ? "empty" : a0) + ", " + (m.equals("play_backwards") ? "-1" : a1 == null ? "1" : a1) + ", "
						+ (m.equals("play_backwards") ? "true" : xs.size() > 2 ? bool(xs.get(2)).c : "false"); break;
				case "stop": cmd = "gdNStop " + nc + ", true"; break;
				case "pause": cmd = "gdNStop " + nc + ", false"; break;
				case "is_playing": val = new X("gdNPlaying(" + nc + ")", "bool", 9, true); break;
				case "set_frame_and_progress": if (a1 == null) return null; cmd = "gdNFrame " + nc + ", " + a0 + ", " + a1; break;
				case "set_frame": if (a0 == null) return null; cmd = "gdNFrame " + nc + ", " + a0 + ", 0"; break;
				case "get_frame": val = new X("gdNGet(" + nc + ", \"frame\")", "int", 9, n.calls); break;
				case "get_frame_progress": val = new X("gdNGet(" + nc + ", \"frame_progress\")", "float", 9, n.calls); break;
				case "get_animation": val = new X("gdNGet(" + nc + ", \"animation\")", "String", 9, n.calls); break;
				case "set_animation": case "set_sprite_frames": case "set_flip_h": case "set_flip_v": case "set_speed_scale": case "set_offset": case "set_centered":
					if (a0 == null) return null; cmd = "gdNSet " + nc + ", " + GodotDraft.quote(m.substring(4)) + ", " + a0; break;
				default: return null;
			}
			if (val != null) return val;
			if (stmt) return new X(cmd, "cmd", 9, true);
			pre.add(cmd);
			return new X("empty", "?", 9);
		}

		/** The Godot class an expression is declared as or made from (a local's or a member's type, X.new(), as X), or null */
		String godotClass(GdParse.E e, int depth) {
			if (e == null || depth > 8) return null;
			switch (e.k) {
				case "as": return e.s;
				// (a node of the card's scene: its class there, §9.6)
				case "node": {
					String base = c.nodePath != null ? c.nodePath : top(c).nodePath;
					if (base == null && c.inst) return instChildClass(c, e.s);
					return base == null ? null : sceneClass(GodotLogic.nodeKey(base, e.s));
				}
				case "unique": return sceneClass("unique:" + e.s);
				case "call": {
					if (e.a != null && e.a.k.equals("attr") && e.a.s.equals("new") && e.a.a.k.equals("name")) return e.a.a.s;
					if (e.a != null && e.a.is("name", "get_node") && e.l.size() == 1 && e.l.get(0).k.equals("str")) {
						String base = c.nodePath != null ? c.nodePath : top(c).nodePath;
						return base == null ? null : sceneClass(GodotLogic.nodeKey(base, e.l.get(0).s));
					}
					// (what Godot's methods give: a tile's data, a source, a slide's collision)
					if (e.a != null && e.a.k.equals("attr")) switch (e.a.s) {
						case "get_tile_data": return "TileData";
						case "get_source": return "TileSetAtlasSource";
						case "get_slide_collision": case "get_last_slide_collision": return "KinematicCollision2D";
						default:
					}
					return null;
				}
				case "name": {
					if (find(e.s) != null) {
						if (localTypes.containsKey(e.s)) return localTypes.get(e.s);
						GdParse.E in = localInit.get(e.s);
						return in == null || in == e ? null : godotClass(in, depth + 1);
					}
					Mi mi = memberOf(c, e.s);
					if (mi == null || mi.m == null) return null;
					return mi.m.type != null ? mi.m.type : godotClass(mi.m.init, depth + 1);
				}
				case "attr": {
					Ci on = c;
					if (!e.a.k.equals("self")) {
						// (another script's member: player.camera, declared there as a Camera3D)
						String rt;
						try { rt = typeOnly(e.a); } catch (No n) { return null; }
						if (!rt.startsWith("One:") && !rt.startsWith("Obj:")) return null;
						on = classes.get(rt.substring(4));
						if (on == null) return null;
						Mi mi = memberOf(on, e.s);
						return mi == null || mi.m == null || mi.m.type == null ? null : mi.m.type;
					}
					Mi mi = memberOf(on, e.s);
					if (mi == null || mi.m == null) return null;
					return mi.m.type != null ? mi.m.type : godotClass(mi.m.init, depth + 1);
				}
				default: return null;
			}
		}

		/** Whether a rectangle is declared a Rect2i (made so, a variable or member so, an item of an Array[Rect2i]) */
		boolean rectInt(GdParse.E e, int depth) {
			if (e == null || depth > 8) return false;
			if (e.k.equals("call") && e.a != null && e.a.is("name", "Rect2i")) return true;
			if (e.k.equals("index")) {
				String t = godotClass(e.a, depth + 1);
				return t != null && t.replace(" ", "").equals("Array[Rect2i]");
			}
			return "Rect2i".equals(godotClass(e, depth + 1));
		}

		/** The declared Godot classes of the function's locals */
		final Map<String, String> localTypes = new HashMap<>();

		X cfg(X recv, String m, List<X> xs, boolean stmt) {
			String c = at(recv);
			switch (m) {
				case "load": case "load_encrypted_pass": case "load_encrypted":
					pre.add("put gdCfgLoad(" + xs.get(0).c + ") into " + c);
					return stmt ? new X("", "cmd", 9) : new X("gdCfgErr(" + c + ")", "int", 9, true);
				case "save": case "save_encrypted_pass": case "save_encrypted":
					if (stmt) return new X("gdCfgSave " + xs.get(0).c + ", " + c, "cmd", 9);
					pre.add("gdCfgSave " + xs.get(0).c + ", " + c);
					return new X("0", "int", 9, true);
				case "get_value":
					return new X("gdCfgGet(" + c + ", " + xs.get(0).c + ", " + xs.get(1).c + (xs.size() > 2 ? ", " + xs.get(2).c : ", empty") + ")", "?", 9, calls(xs));
				case "set_value":
					if (!stmt) return null;
					return new X("put " + xs.get(2).c + " into " + c + "[" + paren(xs.get(0), 4) + " & \"/\" & " + paren(xs.get(1), 5) + "]", "cmd", 9);
				case "has_section_key":
					return new X("gdHas(" + c + ", " + paren(xs.get(0), 4) + " & \"/\" & " + paren(xs.get(1), 5) + ")", "bool", 9, calls(xs));
				case "clear":
					if (!stmt) return null;
					return new X("put empty into " + c, "cmd", 9);
				default: return null;
			}
		}

		X event(X ev, String m, List<X> xs) {
			String e = at(ev);
			switch (m) {
				case "is_action_pressed": case "is_action": return new X("gdEventAction(" + e + ", " + xs.get(0).c + ", true)", "bool", 9);
				case "is_action_released": return new X("gdEventAction(" + e + ", " + xs.get(0).c + ", false)", "bool", 9);
				case "is_pressed": return new X(e + "[\"pressed\"]", "bool", 9);
				case "is_released": return new X("(not " + e + "[\"pressed\"])", "bool", 9);
				case "is_echo": return new X(e + "[\"echo\"]", "bool", 9);
				default: return null;
			}
		}

		X node(X n, String m, List<X> xs, boolean stmt) {
			// (a node of the scene by its key: its part's text and visibility, as in stage 1)
			if (n.c.startsWith("\"")) switch (m) {
				case "set_text": if (stmt) return new X("gdSetText " + n.c + ", " + xs.get(0).c, "cmd", 9); return null;
				case "get_text": return new X("gdGetText(" + n.c + ")", "String", 9);
				case "show": case "hide": if (stmt) return new X("gdSetVisible " + n.c + ", " + m.equals("show"), "cmd", 9); return null;
				case "set_visible": if (stmt) return new X("gdSetVisible " + n.c + ", " + bool(xs.get(0)).c, "cmd", 9); return null;
				case "is_visible": case "is_visible_in_tree": return new X("gdGetVisible(" + n.c + ")", "bool", 9);
				default:
			}
			String nc = n.c;
			String a0 = xs.isEmpty() ? null : xs.get(0).c, a1 = xs.size() < 2 ? null : xs.get(1).c;
			String cmd = null;
			X val = null;
			switch (m) {
				// (the properties' setters and getters)
				case "set_text": case "set_position": case "set_size": case "set_global_position": case "set_modulate": case "set_self_modulate":
				case "set_custom_minimum_size": case "set_value": case "set_texture": case "set_disabled": case "set_mouse_filter": case "set_scale":
				case "set_pivot_offset": case "set_z_index": case "set_rotation": case "set_color": case "set_theme": case "set_min": case "set_max":
					if (a0 == null) return null;
					String pr = m.equals("set_min") ? "min_value" : m.equals("set_max") ? "max_value" : m.substring(4);
					cmd = "gdNSet " + nc + ", " + GodotDraft.quote(pr) + ", " + a0; break;
				case "set_pressed": case "set_pressed_no_signal": if (a0 == null) return null; cmd = "gdNSet " + nc + ", \"button_pressed\", " + a0; break;
				case "set_visible": if (a0 == null) return null; cmd = "gdNSet " + nc + ", \"visible\", " + bool(xs.get(0)).c; break;
				case "show": case "hide": cmd = "gdNSet " + nc + ", \"visible\", " + m.equals("show"); break;
				case "get_text": case "get_position": case "get_size": case "get_global_position": case "get_modulate": case "get_value": case "get_scale":
				case "get_z_index": case "get_name": case "get_texture": case "get_custom_minimum_size": case "get_color":
					val = new X("gdNGet(" + nc + ", " + GodotDraft.quote(m.substring(4)) + ")", nodeProp(m.substring(4)), 9, n.calls); break;
				// (a CharacterBody2D's slide by its velocity, what it met: GODOT-NODES-SPEC-ja.md §9.5)
				case "move_and_slide":
					if (stmt) { cmd = "gdBodyMove " + nc; break; }
					val = new X("gdBodyMoved(" + nc + ")", "bool", 9, true); break;
				case "is_on_floor": case "is_on_wall": case "is_on_ceiling":
					val = new X("(gdNGet(" + nc + ", \"@" + m.substring(6) + "\") is true)", "bool", 9, true); break;
				case "is_on_floor_only": val = new X("(gdNGet(" + nc + ", \"@floor\") is true and gdNGet(" + nc + ", \"@wall\") is not true and gdNGet(" + nc + ", \"@ceiling\") is not true)", "bool", 9, true); break;
				case "is_on_wall_only": val = new X("(gdNGet(" + nc + ", \"@wall\") is true and gdNGet(" + nc + ", \"@floor\") is not true)", "bool", 9, true); break;
				case "get_slide_collision_count": val = new X("the number of lines of gdNGet(" + nc + ", \"@hits\")", "int", 9, true); break;
				case "get_slide_collision": if (a0 == null) return null; val = new X("line (" + a0 + ") + 1 of gdNGet(" + nc + ", \"@hits\")", "Hit", 4, true); break;
				case "get_last_slide_collision": val = new X("gdBodyLastHit(" + nc + ")", "Hit", 9, true); break;
				case "get_floor_normal": val = three ? new X("\"0,1,0\"", "Vector3", 9) : new X("\"0,-1\"", "Vector2", 9); break;
				case "get_wall_normal": val = new X("gdNGet(" + nc + ", \"@wallNormal\")", three ? "Vector3" : "Vector2", 9, true); break;
				case "get_real_velocity": val = new X("gdNGet(" + nc + ", \"velocity\")", three ? "Vector3" : "Vector2", 9, true); break;
				case "has_method": {
					// (the classes with that function: whether the node's script is one of them)
					if (xs.isEmpty() || !xs.get(0).c.matches("\"[A-Za-z_][A-Za-z0-9_]*\"")) return null;
					String fn = xs.get(0).c.substring(1, xs.get(0).c.length() - 1);
					List<String> has = new ArrayList<>();
					for (Ci k : classes.values()) for (Ci x = k; x != null; x = x.parent) if (x.fns.containsKey(fn)) { has.add(k.prefix); break; }
					val = new X("gdNScriptIn(" + nc + ", " + GodotDraft.quote(String.join(",", has)) + ")", "bool", 9, true); break;
				}
				case "is_pressed": val = new X("gdNGet(" + nc + ", \"button_pressed\")", "bool", 9, n.calls); break;
				case "is_disabled": val = new X("gdNGet(" + nc + ", \"disabled\")", "bool", 9, n.calls); break;
				case "is_visible": val = new X("gdNGet(" + nc + ", \"visible\")", "bool", 9, n.calls); break;
				case "is_visible_in_tree": val = new X("gdNVisibleInTree(" + nc + ")", "bool", 9, n.calls); break;
				case "get_rect": val = new X("gdNGet(" + nc + ", \"position\") & \",\" & gdNGet(" + nc + ", \"size\")", "Rect2", 4, n.calls); break;
				case "get_global_rect": val = new X("gdNGlobal(" + nc + ") & \",\" & gdNGet(" + nc + ", \"size\")", "Rect2", 4, n.calls); break;
				case "get_minimum_size": case "get_combined_minimum_size": val = new X("gdUiMin(" + nc + ")", "Vector2", 9, n.calls); break;
				// (the tree)
				case "add_child": {
					if (a0 == null) return null;
					cmd = "gdNAddChild " + nc + ", " + a0;
					// (a node made from one of the game's classes: its _ready now)
					String ct = xs.get(0).ty;
					Ci k = ct.startsWith("One:") ? classes.get(ct.substring(4)) : null;
					Fi ready = k != null && madeNodes.contains(k) && !k.inst ? fnOf(k, "_ready") : null;
					if (ready != null && ready.f.params.isEmpty()) {
						pre.add(cmd);
						cmd = (ready.returns ? "get " + ready.handler + "()" : ready.handler);
					}
					break;
				}
				case "remove_child": if (a0 == null) return null; cmd = "gdNRemoveChild " + nc + ", " + a0; break;
				// (to another parent, where it is on the screen kept unless told not to)
				case "reparent": if (a0 == null) return null; cmd = "gdNReparent " + nc + ", " + a0 + (a1 != null ? ", " + a1 : ""); break;
				case "queue_free": case "free": cmd = "gdNFree " + nc; break;
				case "get_children": val = new X("gdNKids(" + nc + ")", "Array<Node>", 9, n.calls); break;
				case "get_child": if (a0 == null) return null; val = new X("gdNKid(" + nc + ", " + a0 + ")", "Node", 9, n.calls); break;
				case "get_child_count": val = new X("gdNKidCount(" + nc + ")", "int", 9, n.calls); break;
				case "get_parent": val = new X("gdNGet(" + nc + ", \"@parent\")", "Node", 9, n.calls); break;
				case "get_node": case "get_node_or_null": case "find_child":
					if (a0 == null) return null;
					val = new X("gdNFind(" + nc + ", " + a0 + ")", "Node", 9, n.calls); break;
				case "has_node": if (a0 == null) return null; val = new X("(gdNFind(" + nc + ", " + a0 + ") is not empty)", "bool", 9, n.calls); break;
				case "move_child": if (a1 == null) return null; cmd = "gdNMoveChild " + nc + ", " + a0 + ", " + a1; break;
				case "move_to_front": cmd = "gdNToFront " + nc; break;
				// (its descendants by a name with * and ?, a class; the groups it is in, §12)
				case "find_children": if (a0 == null) return null;
					val = new X("gdNFindKids(" + nc + ", " + a0 + ", " + (a1 == null ? "empty" : a1) + ", " + (xs.size() > 2 ? xs.get(2).c : "true") + ")", "Array<Node>", 9, true); break;
				case "add_to_group": if (a0 == null) return null; cmd = "gdNGroupAdd " + nc + ", " + a0; break;
				case "remove_from_group": if (a0 == null) return null; cmd = "gdNGroupRemove " + nc + ", " + a0; break;
				case "is_in_group": if (a0 == null) return null; val = new X("gdNInGroup(" + nc + ", " + a0 + ")", "bool", 9, true); break;
				case "get_index": val = new X("gdNIndex(" + nc + ")", "int", 9, n.calls); break;
				case "is_ancestor_of": if (a0 == null) return null; val = new X("gdNAncestorOf(" + nc + ", " + a0 + ")", "bool", 9, n.calls); break;
				case "is_inside_tree": case "is_node_ready": val = new X("gdNValid(" + nc + ")", "bool", 9, n.calls); break;
				// (the place)
				case "set_anchors_preset": case "set_anchors_and_offsets_preset": if (a0 == null) return null; cmd = "gdNSet " + nc + ", \"@preset\", " + a0; break;
				case "set": case "set_deferred": if (a1 == null) return null; cmd = "gdNSet " + nc + ", " + a0 + ", " + a1; break;
				case "get": if (a0 == null) return null; val = new X("gdNGet(" + nc + ", " + a0 + ")", "?", 9, n.calls); break;
				// (the focus)
				case "grab_focus": cmd = "gdNFocus " + nc; break;
				case "release_focus": cmd = "gdNFocus empty"; break;
				case "has_focus": globals.add("gdUiFocus"); val = new X("(gdUiFocus is " + nc + ")", "bool", 9, n.calls); break;
				// (what a script keeps on a node)
				case "set_meta": if (a1 == null) return null; globals.add("gdObjects"); cmd = "put " + a1 + " into gdObjects[" + nc + "][\"@meta/\" & " + a0 + "]"; break;
				case "get_meta":
					if (a0 == null) return null;
					globals.add("gdObjects");
					val = new X("gdObjects[" + nc + "][\"@meta/\" & " + a0 + "]", xs.size() > 1 ? xs.get(1).ty : "?", 9, n.calls); break;
				case "has_meta": if (a0 == null) return null; globals.add("gdObjects"); val = new X("(gdObjects[" + nc + "][\"@meta/\" & " + a0 + "] is not empty)", "bool", 9, n.calls); break;
				case "remove_meta": if (a0 == null) return null; globals.add("gdObjects"); cmd = "put empty into gdObjects[" + nc + "][\"@meta/\" & " + a0 + "]"; break;
				// (signals by their names)
				case "connect": if (a1 == null) return null; callUsed = true; cmd = "gdNConnect " + nc + ", " + a0 + ", " + a1 + (xs.size() > 2 ? ", " + xs.get(2).c : ""); break;
				case "disconnect": if (a1 == null) return null; cmd = "gdNDisconnect " + nc + ", " + a0 + ", " + a1; break;
				case "emit_signal": {
					if (a0 == null) return null;
					callUsed = true;
					List<String> es = new ArrayList<>(List.of(nc));
					for (X x : xs.subList(0, Math.min(3, xs.size()))) es.add(x.c);
					cmd = "gdNEmit " + String.join(", ", es); break;
				}
				// (a tween: run by gdTweenStep each frame, bound to the node, GODOT-NODES-SPEC-ja.md §9.4)
				case "create_tween": val = new X("gdTweenNew(" + nc + ")", "Tween", 9, true); break;
				// (an Area2D's overlaps: the areas and bodies whose shapes' rectangles meet its, on a layer its mask sees, §12)
				case "get_overlapping_areas": val = new X("gdAreaOverlaps(" + nc + ", \"areas\")", "Array<Node>", 9, true); break;
				case "get_overlapping_bodies": val = new X("gdAreaOverlaps(" + nc + ", \"bodies\")", "Array<Node>", 9, true); break;
				case "has_overlapping_areas": val = new X("(gdLen(gdAreaOverlaps(" + nc + ", \"areas\")) > 0)", "bool", 9, true); break;
				case "has_overlapping_bodies": val = new X("(gdLen(gdAreaOverlaps(" + nc + ", \"bodies\")) > 0)", "bool", 9, true); break;
				case "overlaps_area": case "overlaps_body": if (a0 == null) return null; val = new X("gdAreaMeets(" + nc + ", " + a0 + ")", "bool", 9, true); break;
				// (Line2D's points)
				case "add_point": if (a0 == null) return null; cmd = "gdNAddPoint " + nc + ", " + a0 + ", " + (a1 == null ? "-1" : a1); break;
				case "set_point_position": if (a1 == null) return null; cmd = "gdNSetPoint " + nc + ", " + a0 + ", " + a1; break;
				case "remove_point": if (a0 == null) return null; cmd = "gdNRemovePoint " + nc + ", " + a0; break;
				case "clear_points": cmd = "gdNSet " + nc + ", \"points\", empty"; break;
				case "get_point_count": val = new X("gdLen(gdNGet(" + nc + ", \"points\"))", "int", 9, true); break;
				case "get_point_position": if (a0 == null) return null; val = new X("gdArrAt(gdNGet(" + nc + ", \"points\"), " + a0 + ")", "Vector2", 9, true); break;
				case "get_viewport_rect": val = new X("\"0,0,\" & the width of this card & \",\" & the height of this card", "Rect2", 4); break;
				case "get_theme_default_font": val = new X("\"\"", "Font", 9); break;
				case "get_theme_default_font_size": val = new X("16", "int", 9); break;
				case "set_process": case "set_physics_process": case "set_process_input": case "set_process_unhandled_input":
				case "accept_event": case "reset_size": case "set_focus_mode": case "set_mouse_default_cursor_shape": case "update_minimum_size":
					cmd = ""; break;
				// (a node drawn by its draw signal: drawn again)
				case "queue_redraw": cmd = "gdRedraw"; break;
				case "is_queued_for_deletion": val = new X("(not gdNValid(" + nc + "))", "bool", 9, true); break;
				default:
			}
			// (the theme's items: the node's own overrides, GODOT-NODES-SPEC-ja.md §7.4)
			java.util.regex.Matcher th = java.util.regex.Pattern.compile("(add|remove|has)_theme_(color|font_size|constant|stylebox|font|icon)_override|get_theme_(color|font_size|constant|stylebox|font|icon)").matcher(m);
			if (cmd == null && val == null && th.matches() && a0 != null) {
				String kind = switch (th.group(2) != null ? th.group(2) : th.group(3)) {
					case "color" -> "colors"; case "font_size" -> "font_sizes"; case "constant" -> "constants"; case "stylebox" -> "styles";
					case "font" -> "fonts"; default -> "icons"; };
				String key = a0.matches("\"[^\"]*\"") ? "\"@" + kind + "/" + a0.substring(1) : "\"@" + kind + "/\" & " + a0;
				if (th.group(1) == null) {
					String ty = a1 != null ? a1 : "gdNGet(" + nc + ", \"@class\")";
					String rt = kind.equals("colors") ? "Color" : kind.equals("styles") ? "Style" : kind.equals("fonts") ? "Font" : "int";
					val = new X("gdUiTheme(" + nc + ", " + GodotDraft.quote(kind) + ", " + a0 + ", " + ty + ")", rt, 9, n.calls);
				} else if (th.group(1).equals("add")) { if (a1 == null) return null; cmd = "gdNSet " + nc + ", " + key + ", " + a1; }
				else if (th.group(1).equals("remove")) cmd = "gdNSet " + nc + ", " + key + ", empty";
				else val = new X("(gdNGet(" + nc + ", " + key + ") is not empty)", "bool", 9, n.calls);
			}
			if (val != null) return val;
			if (cmd == null) return null;
			if (stmt) return new X(cmd, "cmd", 9, true);
			if (!cmd.isEmpty()) pre.add(cmd);
			return new X("empty", "?", 9);
		}

		/** A node's signal connected, disconnected or sent (GODOT-NODES-SPEC-ja.md §7.5): what is connected is called by gdNEmit */
		X nodeSignal(X n, String sig, String m, List<GdParse.E> as, boolean stmt) {
			// (a node's queue_free as the callable: gdNFree bound to it)
			boolean free = !as.isEmpty() && as.get(0).k.equals("attr") && (as.get(0).s.equals("queue_free") || as.get(0).s.equals("free"));
			List<X> xs = free ? new ArrayList<>(List.of(new X(callable(as.get(0)), "Callable", 9, true))) : args(as);
			String q = GodotDraft.quote(sig);
			switch (m) {
				case "connect":
					if (xs.isEmpty()) throw new No("connect");
					callUsed = true;
					// (its flags: CONNECT_ONE_SHOT called once)
					String fl = xs.size() > 1 ? ", " + xs.get(1).c : "";
					if (!stmt) { pre.add("gdNConnect " + n.c + ", " + q + ", " + xs.get(0).c + fl); return new X("0", "int", 9); }
					return new X("gdNConnect " + n.c + ", " + q + ", " + xs.get(0).c + fl, "cmd", 9, true);
				case "is_connected":
					if (xs.isEmpty()) throw new No("is_connected");
					return new X("gdNConnected(" + n.c + ", " + q + ", " + xs.get(0).c + ")", "bool", 9, true);
				case "disconnect":
					if (xs.isEmpty() || !stmt) throw new No("disconnect");
					return new X("gdNDisconnect " + n.c + ", " + q + ", " + xs.get(0).c, "cmd", 9, true);
				case "emit": {
					if (!stmt) throw new No("an emit in an expression");
					callUsed = true;
					List<String> es = new ArrayList<>(List.of(n.c, q));
					for (X x : xs.subList(0, Math.min(2, xs.size()))) es.add(x.c);
					return new X("gdNEmit " + String.join(", ", es), "cmd", 9, true);
				}
				default: throw new No("a node's signal's " + m);
			}
		}

		/** A callable called with values: the game's handler when it is known, else gdCall */
		X callValue(X f, List<X> xs, boolean stmt) {
			if (f.ty.startsWith("Callable:")) {
				String h = f.ty.substring(9);
				for (Ci k : classes.values()) for (Fi fi : k.fns.values()) if (fi.handler.equals(h) && !fi.method) {
					X x = handlerCallX(fi, null, xs.size() > fi.f.params.size() ? xs.subList(0, fi.f.params.size()) : xs, stmt);
					return stmt && fi.returns ? new X("get " + x.c, "cmd", 9, true) : x;
				}
			}
			callUsed = true;
			String call = "gdCall(" + f.c + (xs.isEmpty() ? "" : ", " + join(xs)) + ")";
			return stmt ? new X("get " + call, "cmd", 9, true) : new X(call, "?", 9, true);
		}

		/** A StyleBoxFlat's methods: its sides and corners set at once (the style is an array, set in its place) */
		X style(GdParse.E o, X recv, String m, List<X> xs, boolean stmt) {
			String sides = switch (m) {
				case "set_border_width_all" -> "border_width_left,border_width_top,border_width_right,border_width_bottom";
				case "set_corner_radius_all" -> "corner_radius_top_left,corner_radius_top_right,corner_radius_bottom_right,corner_radius_bottom_left";
				case "set_content_margin_all" -> "content_margin_left,content_margin_top,content_margin_right,content_margin_bottom";
				case "set_expand_margin_all" -> "expand_margin_left,expand_margin_top,expand_margin_right,expand_margin_bottom";
				default -> null; };
			if (m.equals("duplicate")) return recv;
			if (m.matches("get_(border_width|corner_radius|content_margin|expand_margin)") && xs.size() == 1) {
				String base = m.substring(4);
				String names = base.equals("corner_radius") ? "top_left,top_right,bottom_right,bottom_left" : "left,top,right,bottom";
				return new X(at(recv) + "[\"" + base + "_\" & item " + paren(xs.get(0), 5) + " + 1 of \"" + names + "\"]", "int", 9);
			}
			if (!stmt) return null;
			String cont = container(o);
			if (sides != null && xs.size() == 1) return new X("put gdStyleSides(" + cont + ", " + GodotDraft.quote(sides) + ", " + xs.get(0).c + ") into " + cont, "cmd", 9);
			String base = switch (m) {
				case "set_border_width" -> "border_width"; case "set_corner_radius" -> "corner_radius"; case "set_content_margin" -> "content_margin";
				case "set_expand_margin" -> "expand_margin"; default -> null; };
			if (base != null && xs.size() == 2) return new X("put gdStyleSide(" + cont + ", " + GodotDraft.quote(base) + ", " + xs.get(0).c + ", " + xs.get(1).c + ") into " + cont, "cmd", 9);
			if (m.equals("set_bg_color") && xs.size() == 1) return new X("put " + xs.get(0).c + " into " + cont + "[\"bg_color\"]", "cmd", 9);
			if (m.equals("set_border_color") && xs.size() == 1) return new X("put " + xs.get(0).c + " into " + cont + "[\"border_color\"]", "cmd", 9);
			return null;
		}

		/** A Theme's methods: its items by kind, name and the class they are for */
		X theme(X recv, String m, List<X> xs, boolean stmt) {
			java.util.regex.Matcher th = java.util.regex.Pattern.compile("(set|get|has)_(color|font_size|constant|stylebox|font|icon)").matcher(m);
			if (th.matches()) {
				String kind = switch (th.group(2)) {
					case "color" -> "colors"; case "font_size" -> "font_sizes"; case "constant" -> "constants"; case "stylebox" -> "styles";
					case "font" -> "fonts"; default -> "icons"; };
				if (th.group(1).equals("set") && xs.size() == 3 && stmt)
					return new X("gdThemeSet " + recv.c + ", " + GodotDraft.quote(kind) + ", " + xs.get(0).c + ", " + xs.get(1).c + ", " + xs.get(2).c, "cmd", 9);
				if (th.group(1).equals("get") && xs.size() == 2)
					return new X("gdThemeGet(" + recv.c + ", " + GodotDraft.quote(kind) + ", " + xs.get(0).c + ", " + xs.get(1).c + ")", kind.equals("colors") ? "Color" : kind.equals("styles") ? "Style" : "?", 9);
				if (th.group(1).equals("has") && xs.size() == 2)
					return new X("(gdThemeGet(" + recv.c + ", " + GodotDraft.quote(kind) + ", " + xs.get(0).c + ", " + xs.get(1).c + ") is not empty)", "bool", 9);
			}
			if ((m.equals("set_default_font_size") || m.equals("set_default_font")) && xs.size() == 1 && stmt) {
				globals.add("gdObjects");
				return new X("put " + xs.get(0).c + " into gdObjects[" + at(recv) + "][" + GodotDraft.quote(m.substring(4)) + "]", "cmd", 9);
			}
			return null;
		}

		/** A Gradient's methods: its points (offset, colour), kept sorted by offset */
		X gradient(X g, String m, List<X> xs, boolean stmt) {
			String a0 = xs.isEmpty() ? null : xs.get(0).c, a1 = xs.size() < 2 ? null : xs.get(1).c;
			switch (m) {
				case "set_color": if (!stmt || a1 == null) return null; return new X("gdGradSet " + g.c + ", \"colors\", " + a0 + ", " + a1, "cmd", 9, true);
				case "set_offset": if (!stmt || a1 == null) return null; return new X("gdGradSet " + g.c + ", \"offsets\", " + a0 + ", " + a1, "cmd", 9, true);
				case "add_point": if (!stmt || a1 == null) return null; return new X("gdGradAdd " + g.c + ", " + a0 + ", " + a1, "cmd", 9, true);
				case "remove_point": if (!stmt || a0 == null) return null; return new X("gdGradRemove " + g.c + ", " + a0, "cmd", 9, true);
				case "get_color": if (a0 == null) return null; return new X("gdGradGet(" + g.c + ", \"colors\", " + a0 + ")", "Color", 9, true);
				case "get_offset": if (a0 == null) return null; return new X("gdGradGet(" + g.c + ", \"offsets\", " + a0 + ")", "float", 9, true);
				case "get_point_count": return new X("gdLen(gdNGet(" + g.c + ", \"offsets\"))", "int", 9, true);
				case "sample": if (a0 == null) return null; return new X("gdGradSample(" + g.c + ", " + a0 + ")", "Color", 9, true);
				default: return null;
			}
		}

		/** Whether a class of the game has a function by that name */
		boolean gameHas(String m) { for (Ci k : classes.values()) if (k.fns.containsKey(m)) return true; return false; }

		/** An AStarGrid2D's methods (PATHFINDING-2D-SPEC-ja.md §8): its cells in gdObjects, the ways by cellPath or gdAgSearch */
		X grid(X n, String m, List<X> xs, boolean stmt) {
			String a0 = xs.isEmpty() ? null : xs.get(0).c, a1 = xs.size() < 2 ? null : xs.get(1).c;
			String cmd = null;
			switch (m) {
				case "update": cmd = "gdAgUpdate " + n.c; break;
				case "clear": cmd = "gdAgClear " + n.c; break;
				case "set_point_solid": if (a0 == null) return null; cmd = "gdAgSolid " + n.c + ", " + a0 + ", " + (a1 == null ? "true" : bool(xs.get(1)).c); break;
				case "set_point_weight_scale": if (a1 == null) return null; cmd = "gdAgWeight " + n.c + ", " + a0 + ", " + a1; break;
				case "fill_solid_region": if (a0 == null) return null; cmd = "gdAgFill " + n.c + ", " + a0 + ", " + (a1 == null ? "true" : bool(xs.get(1)).c) + ", \"solid\""; break;
				case "fill_weight_scale_region": if (a1 == null) return null; cmd = "gdAgFill " + n.c + ", " + a0 + ", " + a1 + ", \"weight\""; break;
				case "is_in_boundsv": return a0 == null ? null : new X("gdAgIn(" + n.c + ", " + a0 + ")", "bool", 9, true);
				case "is_in_bounds": return a1 == null ? null : new X("gdAgIn(" + n.c + ", " + paren(xs.get(0), 5) + " & \",\" & " + paren(xs.get(1), 5) + ")", "bool", 9, true);
				case "is_point_solid": return a0 == null ? null : new X("gdAgIsSolid(" + n.c + ", " + a0 + ")", "bool", 9, true);
				case "get_point_weight_scale": return a0 == null ? null : new X("gdAgWeightOf(" + n.c + ", " + a0 + ")", "float", 9, true);
				case "get_point_position": return a0 == null ? null : new X("gdAgPos(" + n.c + ", " + a0 + ")", "Vector2", 9, true);
				case "is_dirty": globals.add("gdObjects"); return new X("(gdAgKey(" + n.c + ") is not gdObjects[" + at(n) + "][\"@for\"])", "bool", 9, true);
				case "get_id_path": case "get_point_path":
					if (a1 == null) return null;
					return new X((m.equals("get_id_path") ? "gdAgIds(" : "gdAgPoints(") + n.c + ", " + a0 + ", " + a1 + ", " + (xs.size() > 2 ? bool(xs.get(2)).c : "false") + ")", "Array<Vector2>", 9, true);
				default: return null;
			}
			return stmt ? new X(cmd, "cmd", 9, true) : null;
		}

		/** A NavigationAgent2D's methods (PATHFINDING-2D-SPEC-ja.md §8): its way by walkPath2D, where it is on it (gdNavStep) */
		X agent(X n, String m, List<X> xs, boolean stmt) {
			String a0 = xs.isEmpty() ? null : xs.get(0).c;
			globals.add("gdObjects");
			switch (m) {
				case "set_target_position": if (!stmt || a0 == null) return null; return new X("gdNavTarget " + n.c + ", " + a0, "cmd", 9, true);
				case "is_navigation_finished": return new X("gdNavDone(" + n.c + ")", "bool", 9, true);
				case "get_next_path_position": return new X("gdNavNext(" + n.c + ")", "Vector2", 9, true);
				case "get_final_position": return new X("gdNavFinal(" + n.c + ")", "Vector2", 9, true);
				case "is_target_reached": return new X("(gdNGet(" + n.c + ", \"@navThere\") is true)", "bool", 9, true);
				case "is_target_reachable":
					return new X("(gdVLen(gdVSub(gdNavFinal(" + n.c + "), gdNGet(" + n.c + ", \"target_position\"))) <= gdNGet(" + n.c + ", \"target_desired_distance\"))", "bool", 9, true);
				case "distance_to_target": return new X("gdVLen(gdVSub(gdNGlobal(gdNGet(" + n.c + ", \"@parent\")), gdNGet(" + n.c + ", \"target_position\")))", "float", 9, true);
				case "get_path_length": return new X("gdNavLength(" + n.c + ")", "float", 9, true);
				case "get_current_navigation_path": return new X("gdNGet(" + n.c + ", \"@navPath\")", "Array<Vector2>", 9, true);
				case "get_current_navigation_path_index": return new X("(0 + gdNGet(" + n.c + ", \"@navI\"))", "int", 9, true);
				case "get_navigation_map": return new X("\"navmap\"", "RID", 9);
				// (agents do not keep out of each other's way here: the velocity asked for is the safe one)
				case "set_velocity": case "set_velocity_forced":
					if (!stmt || a0 == null) return null;
					callUsed = true;
					return new X("gdNEmit " + n.c + ", \"velocity_computed\", " + a0, "cmd", 9, true);
				case "set_navigation_map": case "set_navigation_layer_value": case "set_avoidance_layer_value": case "set_avoidance_mask_value":
					return stmt ? new X("", "cmd", 9) : null;
				default:
			}
			if (xs.size() == 1 && stmt && AGENT_VALUES.contains(m.replaceFirst("^set_", "")) && m.startsWith("set_")) return new X("gdNSet " + n.c + ", " + GodotDraft.quote(m.substring(4)) + ", " + a0, "cmd", 9, true);
			if (xs.isEmpty() && AGENT_VALUES.contains(m.replaceFirst("^get_", "")) && m.startsWith("get_")) return new X("gdNGet(" + n.c + ", " + GodotDraft.quote(m.substring(4)) + ")", m.equals("get_avoidance_enabled") ? "bool" : m.equals("get_target_position") ? "Vector2" : "float", 9, true);
			return null;
		}

		/** The node of a card's scene a value names (gdNodes["…"]), or null */
		SNode sceneNode(String c) {
			Matcher m = Pattern.compile("gdNodes\\[\"([^\"]+)\"\\]").matcher(c);
			if (!m.matches()) return null;
			SNode n = sceneKeys.get(m.group(1));
			return n != null ? n : sceneKeys.get(r.memberNodes.get(m.group(1)));
		}

		/** A Timer node's methods: gdTimerStep counts its time down each frame */
		/** A TileMapLayer's, TileSet's, TileSetAtlasSource's and TileData's methods (GODOT-NODES-SPEC-ja.md §9.5) */
		X tiles(X n, String gc, String m, List<X> xs, boolean stmt) {
			// (a layer of the card's scene: made the game's as the card opens when the runtime can, §9.6.1)
			SNode on = gc.equals("TileMapLayer") ? sceneNode(n.c) : null;
			if (on != null && TILE_METHODS.contains(m)) {
				if (!tileLayer(on)) throw new No("a tile layer the runtime does not make");
				on.tiles = true;
			}
			globals.add("gdObjects");
			boolean calls = n.calls || calls(xs);
			String a0 = xs.isEmpty() ? null : xs.get(0).c;
			switch (gc + "." + m) {
				case "TileMapLayer.set_cell":
					if (!stmt || a0 == null) return null;
					return new X("gdTlSet " + n.c + ", " + a0 + ", " + (xs.size() > 1 ? xs.get(1).c : "-1") + ", " + (xs.size() > 2 ? xs.get(2).c : "\"-1,-1\""), "cmd", 9, true);
				case "TileMapLayer.erase_cell": if (!stmt || a0 == null) return null; return new X("gdTlSet " + n.c + ", " + a0 + ", -1, empty", "cmd", 9, true);
				case "TileMapLayer.clear": if (!stmt) return null; return new X("gdTlClear " + n.c, "cmd", 9, true);
				case "TileMapLayer.get_cell_source_id": return a0 == null ? null : new X("gdTlSource(" + n.c + ", " + a0 + ")", "int", 9, true);
				case "TileMapLayer.get_cell_atlas_coords": return a0 == null ? null : new X("gdTlAtlas(" + n.c + ", " + a0 + ")", "Vector2", 9, true);
				case "TileMapLayer.local_to_map": return a0 == null ? null : new X("gdTlToMap(" + n.c + ", " + a0 + ")", "Vector2", 9, true);
				case "TileMapLayer.map_to_local": return a0 == null ? null : new X("gdTlToLocal(" + n.c + ", " + a0 + ")", "Vector2", 9, true);
				case "TileMapLayer.get_used_cells": return new X("gdTlUsed(" + n.c + ")", "Array<Vector2>", 9, true);
				case "TileMapLayer.get_used_rect": return new X("gdTlUsedRect(" + n.c + ")", "Rect2", 9, true);
				case "TileSet.add_source": {
					if (a0 == null) return null;
					String id = xs.size() > 1 ? xs.get(1).c : "-1";
					if (stmt) return new X("get gdTsAddSource(" + n.c + ", " + a0 + ", " + id + ")", "cmd", 9, true);
					return new X("gdTsAddSource(" + n.c + ", " + a0 + ", " + id + ")", "int", 9, true);
				}
				case "TileSet.get_source": return a0 == null ? null : new X("gdObjects[" + n.c + "][\"@src\"][" + a0 + "]", "Node", 9, calls);
				case "TileSet.has_source": return a0 == null ? null : new X("(gdObjects[" + n.c + "][\"@src\"][" + a0 + "] is not empty)", "bool", 9, calls);
				case "TileSet.set_physics_layer_collision_layer": case "TileSet.set_physics_layer_collision_mask": {
					if (!stmt || xs.size() < 2) return null;
					String k = m.endsWith("layer") ? "@physLayer" : "@physMask";
					return new X("put " + xs.get(1).c + " into gdObjects[" + n.c + "][\"" + k + "\"]", "cmd", 9, calls);
				}
				case "TileSet.add_physics_layer": case "TileSet.add_terrain_set": case "TileSet.add_custom_data_layer":
				case "TileSetAtlasSource.create_tile": case "TileSetAtlasSource.remove_tile":
					if (stmt) return new X("", "cmd", 9);
					return null;
				case "TileSetAtlasSource.get_tile_data": return a0 == null ? null : new X("gdTsTileData(" + n.c + ", " + a0 + ")", "Node", 9, true);
				case "TileData.add_collision_polygon": case "TileData.set_collision_polygon_points":
					if (!stmt) return null;
					return new X("put true into gdObjects[" + n.c + "][\"@solid\"]", "cmd", 9, calls);
				default: return null;
			}
		}

		X timer(X n, String m, List<X> xs, boolean stmt) {
			switch (m) {
				case "start": if (!stmt) return null; return new X("gdTimerStart " + n.c + ", " + (xs.isEmpty() ? "-1" : xs.get(0).c), "cmd", 9, true);
				case "stop": if (!stmt) return null; return new X("gdTimerStop " + n.c, "cmd", 9, true);
				case "is_stopped": return new X("(gdNGet(" + n.c + ", \"@run\") is not true)", "bool", 9, true);
				case "get_time_left": return new X("gdNGet(" + n.c + ", \"time_left\")", "float", 9, true);
				default: return null;
			}
		}

		/** A tween's methods (GODOT-NODES-SPEC-ja.md §9.4): its steps made (gdTweenStep runs them), its settings */
		X tween(X recv, String m, List<GdParse.E> as, boolean stmt) {
			String f;
			String ty = "Tween";
			switch (m) {
				case "tween_property": {
					if (as.size() < 4) return null;
					X on = ex(as.get(0)), p = ex(as.get(1)), v = ex(as.get(2)), d = ex(as.get(3));
					if (on.c.equals("\"\"")) throw new No("a tween of " + on.ty);
					f = "gdTwProp(" + recv.c + ", " + on.c + ", " + p.c + ", " + v.c + ", " + d.c + ")";
					ty = "Tweener";
					break;
				}
				case "tween_interval": if (as.size() != 1) return null; f = "gdTwInterval(" + recv.c + ", " + ex(as.get(0)).c + ")"; ty = "Tweener"; break;
				case "tween_callback": if (as.size() != 1) return null; f = "gdTwCallback(" + recv.c + ", " + callable(as.get(0)) + ")"; ty = "Tweener"; break;
				case "tween_method": {
					if (as.size() != 4) return null;
					String c = callable(as.get(0));
					f = "gdTwMethod(" + recv.c + ", " + c + ", " + ex(as.get(1)).c + ", " + ex(as.get(2)).c + ", " + ex(as.get(3)).c + ")";
					ty = "Tweener";
					break;
				}
				case "set_parallel": f = "gdTwOpt(" + recv.c + ", \"@par\", " + (as.isEmpty() ? "true" : ex(as.get(0)).c) + ")"; break;
				case "parallel": f = "gdTwOpt(" + recv.c + ", \"@next\", \"par\")"; break;
				case "chain": f = "gdTwOpt(" + recv.c + ", \"@next\", \"chain\")"; break;
				case "set_loops": f = "gdTwOpt(" + recv.c + ", \"@loops\", " + (as.isEmpty() ? "0" : ex(as.get(0)).c) + ")"; break;
				case "set_trans": if (as.size() != 1) return null; f = "gdTwOpt(" + recv.c + ", \"@trans\", " + ex(as.get(0)).c + ")"; break;
				case "set_ease": if (as.size() != 1) return null; f = "gdTwOpt(" + recv.c + ", \"@ease\", " + ex(as.get(0)).c + ")"; break;
				case "set_speed_scale": if (as.size() != 1) return null; f = "gdTwOpt(" + recv.c + ", \"@speed\", " + ex(as.get(0)).c + ")"; break;
				case "bind_node": if (as.size() != 1) return null; f = "gdTwOpt(" + recv.c + ", \"@owner\", " + ex(as.get(0)).c + ")"; break;
				case "set_process_mode": case "set_pause_mode": case "set_ignore_time_scale":
					if (stmt) return new X("", "cmd", 9);
					return recv;
				case "kill": case "stop": case "pause": case "play":
					if (!stmt) return null;
					return new X("gdTw" + Character.toUpperCase(m.charAt(0)) + m.substring(1) + " " + recv.c, "cmd", 9, true);
				case "custom_step": if (!stmt || as.size() != 1) return null; return new X("gdTwAdvance " + recv.c + ", " + ex(as.get(0)).c, "cmd", 9, true);
				case "is_running": return new X("gdTwRunning(" + recv.c + ")", "bool", 9, recv.calls);
				case "is_valid": return new X("gdTwValid(" + recv.c + ")", "bool", 9, recv.calls);
				default: return null;
			}
			if (stmt) return new X("get " + f, "cmd", 9, true);
			return new X(f, ty, 9, true);
		}

		/** A tweener's settings (a tween_property's, tween_method's, tween_callback's): the same tweener again */
		X tweener(X recv, String m, List<GdParse.E> as, boolean stmt) {
			String k;
			String v = as.isEmpty() ? null : ex(as.get(0)).c;
			switch (m) {
				case "set_trans": k = "tr"; break;
				case "set_ease": k = "e"; break;
				case "set_delay": k = "dl"; break;
				case "from": k = "f"; break;
				case "as_relative": k = "r"; v = "true"; break;
				case "from_current": case "set_custom_interpolator":
					if (stmt) return new X("get " + recv.c, "cmd", 9, true);
					return recv;
				default: return null;
			}
			if (v == null) return null;
			String f = "gdTwSet(" + recv.c + ", \"" + k + "\", " + v + ")";
			if (stmt) return new X("get " + f, "cmd", 9, true);
			return new X(f, "Tweener", 9, true);
		}

		/** A callable given to a tween: a function or a lambda (gdCall calls it), a node's queue_free */
		String callable(GdParse.E f) {
			callUsed = true;
			if (f.k.equals("attr") && (f.s.equals("queue_free") || f.s.equals("free"))) {
				bindUsed = true;
				X on = f.a.k.equals("self") ? selfNode() : ex(f.a);
				return "gdBindArgs(\"gdNFree\", " + on.c + ")";
			}
			if (f.k.equals("name") && (f.s.equals("queue_free") || f.s.equals("free"))) {
				bindUsed = true;
				return "gdBindArgs(\"gdNFree\", " + selfNode().c + ")";
			}
			X x = ex(f);
			if (!x.ty.startsWith("Callable") && !x.ty.equals("?")) throw new No("a tween's callable " + x.ty);
			return x.c;
		}

		boolean allInt(List<X> xs) { for (X x : xs) if (!x.ty.equals("int")) return false; return true; }

		String sum(X a, X b) { return a.ty.equals("int") && b.ty.equals("int") ? "int" : num(a.ty) || num(b.ty) ? "float" : "?"; }

		String minus1(X x) {
			if (x.c.matches("\\d+")) return Long.toString(Long.parseLong(x.c) - 1);
			return paren(x, 5) + " - 1";
		}

		String plus1(X x) {
			if (x.c.matches("-?\\d+")) return Long.toString(Long.parseLong(x.c) + 1);
			return paren(x, 5) + " + 1";
		}
	}

	/** The methods only a TileMapLayer, an AStarGrid2D, a NavigationAgent2D have here; an agent's values */
	private static final Set<String> TILE_METHODS = Set.of("set_cell", "erase_cell", "clear", "get_cell_source_id", "get_cell_atlas_coords", "local_to_map",
		"map_to_local", "get_used_cells", "get_used_rect");
	private static final Set<String> GRID_METHODS = Set.of("get_id_path", "get_point_path", "set_point_solid", "is_point_solid", "set_point_weight_scale",
		"get_point_weight_scale", "fill_solid_region", "fill_weight_scale_region", "is_in_boundsv", "is_in_bounds");
	private static final Set<String> AGENT_METHODS = Set.of("is_navigation_finished", "get_next_path_position", "set_target_position", "get_target_position",
		"is_target_reached", "is_target_reachable", "get_final_position", "distance_to_target", "get_current_navigation_path");
	private static final Set<String> AGENT_VALUES = Set.of("target_position", "path_desired_distance", "target_desired_distance", "path_max_distance",
		"max_speed", "radius", "avoidance_enabled", "neighbor_distance", "max_neighbors", "avoidance_priority", "navigation_layers", "debug_enabled");

	/** Methods of a value whose type is not known: a dictionary's, a text's (others: an array's) */
	private static final Set<String> DICT_FIRST = Set.of("get", "has_all", "keys", "values", "merge", "find_key");
	private static final Set<String> STRING_ONLY = Set.of("length", "to_upper", "to_lower", "begins_with", "ends_with", "contains", "substr", "left",
		"right", "replace", "split", "strip_edges", "to_int", "to_float", "is_valid_int", "is_valid_float", "pad_zeros", "lpad", "rpad", "repeat", "join",
		"capitalize", "unicode_at");

	/** Methods only a Vector3 has (a value whose type is not known with one of these, in a 3D game: a vector) */
	private static final Set<String> VECTOR3_ONLY = Set.of("cross", "slide", "bounce", "reflect", "signed_angle_to", "angle_to", "project",
		"max_axis_index", "min_axis_index", "move_toward", "slerp", "is_equal_approx", "snapped");

	private static final Set<String> VECTOR_ONLY = Set.of("distance_to", "distance_squared_to", "direction_to", "normalized", "dot", "angle",
		"rotated", "orthogonal", "is_zero_approx", "length_squared", "limit_length");

	private static final Set<String> GODOT_SINGLETONS = Set.of("Input", "Time", "OS", "Engine", "DisplayServer", "AudioServer", "ProjectSettings",
		"ResourceLoader", "Vector2", "Vector2i", "Color", "Rect2", "Vector3", "Vector3i", "Basis", "Transform3D", "JSON", "FileAccess", "DirAccess", "ClassDB", "Performance", "TranslationServer",
		"InputMap", "NavigationServer2D", "InputEventKey", "InputEventMouseButton", "InputEventJoypadButton", "InputEventJoypadMotion");

	private static final Set<String> GODOT_TYPES = Set.of("AABB", "Vector2", "Vector2i", "Vector3", "Vector3i", "Vector4", "Vector4i", "Rect2", "Rect2i", "Transform2D", "Color", "Array", "Dictionary", "String", "StringName",
		"NodePath", "PackedStringArray", "PackedInt32Array", "PackedFloat32Array", "PackedVector2Array", "PackedColorArray", "PackedInt64Array",
		"PackedFloat64Array", "PackedByteArray", "PackedVector3Array");

	/** A vector's x/y, a colour's r/g/b/a as items (0: none) */
	private static int item(String ty, String p) {
		if (ty.equals("Vector2")) return p.equals("x") ? 1 : p.equals("y") ? 2 : 0;
		if (ty.equals("Color")) return switch (p) { case "r" -> 1; case "g" -> 2; case "b" -> 3; case "a" -> 4; default -> 0; };
		if (ty.equals("Vector4")) return switch (p) { case "x" -> 1; case "y" -> 2; case "z" -> 3; case "w" -> 4; default -> 0; };
		if (ty.equals("Vector3")) return switch (p) { case "x" -> 1; case "y" -> 2; case "z" -> 3; default -> 0; };
		return 0;
	}

	private boolean memberOfSomeData(String m) {
		for (Ci k : classes.values()) if ((k.data || k.inst) && k.members.containsKey(m) && !k.members.get(m).isConst) return true;
		return false;
	}

	private String typeOfDataMember(String m) {
		String t = null;
		for (Ci k : classes.values()) if ((k.data || k.inst) && k.members.containsKey(m)) { String x = k.members.get(m).ty; t = t == null ? x : t.equals(x) ? t : "?"; }
		return t == null ? "?" : t;
	}

	private String signalNamed(String s) {
		String found = null;
		for (Ci k : classes.values()) if (k.c.signals.containsKey(s)) { if (found != null) return null; found = k.prefix + "|" + s; }
		return found;
	}

	private Ci top(Ci c) {
		Ci k = c;
		while (k.c.outer != null) k = classes.get(k.key.substring(0, k.key.lastIndexOf('.')));
		return k;
	}

	// ------------------------------------------------------------------------------------------------ words

	/** A GDScript text as HyperZebraTalk writes it ("a" & quote & "b" & return & …) */
	static String hzText(String s) {
		if (s.isEmpty()) return "\"\"";
		List<String> parts = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		for (int i = 0; i < s.length(); i++) {
			char ch = s.charAt(i);
			String w = ch == '"' ? "quote" : ch == '\n' ? "return" : ch == '\t' ? "tab" : ch == '\r' ? "numToChar(13)" : null;
			if (w == null) { cur.append(ch); continue; }
			if (cur.length() > 0) { parts.add("\"" + cur + "\""); cur.setLength(0); }
			parts.add(w);
		}
		if (cur.length() > 0) parts.add("\"" + cur + "\"");
		return String.join(" & ", parts);
	}

	/** x, in brackets when it binds more loosely than p */
	private static String paren(X x, int p) { return x.p < p ? "(" + x.c + ")" : x.c; }

	/** A local's name: no leading underscores, not a word of HyperZebraTalk */
	private static String local(String n) {
		String s = clean(n);
		if (!Character.isLetter(s.charAt(0))) s = "my" + s;
		if (reserved(s)) s = "my" + Character.toUpperCase(s.charAt(0)) + s.substring(1);
		return s;
	}

	private static final Set<String> RESERVED = new HashSet<>(List.of("on", "end", "if", "then", "else", "repeat", "exit", "next", "pass", "return",
		"global", "local", "function", "it", "me", "the", "of", "in", "into", "to", "put", "get", "set", "is", "not", "and", "or", "div", "mod",
		"card", "cd", "field", "fld", "button", "btn", "stack", "background", "bg", "msg", "result", "target", "answer", "ask", "go", "with",
		"while", "until", "for", "each", "down", "send", "do", "empty", "quote", "space", "tab", "true", "false", "up", "sprite", "shape",
		"panel", "panels", "timeline", "timelines", "shapes", "sprites", "spawn", "image", "movie", "emitter", "particles", "tile", "tiles",
		"char", "chars", "character", "characters", "word", "words", "item", "items", "line", "lines", "element", "elements", "key", "keys",
		"number", "first", "last", "middle", "any", "value", "length", "offset", "sum", "average", "name", "id", "text", "visible", "loc", "rect",
		"style", "script", "contents", "size", "width", "height", "left", "top", "right", "bottom", "hilite", "enabled", "location", "position",
		"params", "param", "paramcount", "selection", "sound", "time", "date", "ticks", "seconds", "mouse", "mouseloc", "clickloc", "point",
		"forever", "times", "step", "try", "catch", "throw", "after", "before", "by", "from", "at", "window", "menu", "picture", "part", "parts",
		"node", "nodes", "self", "this", "prev", "previous", "recent", "back", "home", "help", "random", "abs", "min", "max", "round", "trunc",
		"sqrt", "sin", "cos", "tan", "atan", "exp", "ln", "log2", "exp2", "annuity", "compound", "pi", "zero", "one", "two", "three", "four",
		"five", "six", "seven", "eight", "nine", "ten", "comma", "colon", "cr", "lf", "linefeed", "formfeed", "space", "short", "long", "abbr",
		"abbrev", "abbreviated", "english", "screen", "cursor", "version", "array", "arrays", "keyheld", "keypressed", "actionheld", "actionpressed",
		"format", "file", "url", "folder", "type", "message", "messages", "count", "color", "colour", "tool",
		// (words HyperZebraTalk's compiler of repeats (TalkJit) never takes for a variable: a loop using one runs word by word,
		// 20 times as slow — data is Panel Data's; HyperCard's properties named without "the")
		"data", "shaderparam", "box", "titlebar", "menubar", "hypercard", "there", "contains", "within", "mid", "second", "third", "fourth",
		"fifth", "sixth", "seventh", "eighth", "ninth", "tenth", "menuitem", "bkgnd", "part", "clipboard", "foundline", "foundchunk",
		"foundtext", "foundfield", "selectedline", "selectedlines", "selectedchunk", "selectedfield", "selectedtext",
		"userlevel", "lockscreen", "lockmessages", "lockrecent", "lockerrordialogs", "numberformat", "itemdelimiter", "defaultstack",
		"dragspeed", "textfont", "textsize", "textstyle", "textalign", "textheight", "usermodify", "blindtyping", "editbkgnd", "language",
		"powerkeys", "tracedelay", "scripttextfont", "scripttextsize", "stacksinuse", "suspended", "filled", "centered", "grid", "linesize",
		"multiple", "multispace", "pattern", "polysides", "brush", "textarrows", "longwindowtitles", "messagewatcher", "variablewatcher",
		"printmargins", "printtextalign", "printtextfont", "printtextheight", "printtextsize", "printtextstyle", "dialingtime",
		"dialingvolume", "soundchannel"));

	private static boolean reserved(String s) {
		String l = s.toLowerCase(Locale.ROOT);
		return RESERVED.contains(l) || GodotScriptCompiler.BUILTIN_COMMANDS.contains(l) || GodotScriptCompiler.GAME_FUNCTIONS.contains(l)
			|| GodotScriptCompiler.CONSTANTS.contains(l) || l.matches("gd[a-z].*") && !l.contains("_");
	}
}
