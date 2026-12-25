import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HyperZebra's official extensions: optional parts that a stack declares it uses, so that what a stack does not use is not
 * carried. Two kinds:
 * <ul>
 * <li>a module (Box2D): its code is a WebAssembly module, the same bytes on the desktop (WasmVm runs them) and in the browser
 *     (the worker compiles the file the page downloaded). Export for Web copies the module only for a stack that declares it.
 * <li>built in (Timelines, Pixel Editing, Calls & Network Play): HyperZebra's own Java code, reached only through the extension's hooks
 *     (Timelines.runtime, Pixels.runtime, Rtc.runtime) that its installer sets. The desktop installs them all; the web player has the ones
 *     its build installed (WebExtensionSet): Export for Web builds the player for the stack (WebAotBuild) with only the ones
 *     the stack declares, so TeaVM leaves the others' code out of the page's player.wasm.
 * </ul>
 * The declaration: the stack's &lt;extensions&gt; element ("box2d/1,timeline/1", comma between). On the desktop, a stack that
 * uses an extension it does not declare gets the declaration then (it is changed and saved): its script calls one of the
 * words (a call built at run time with do too), or the stack is given its data (a timeline made, a pixel effect saved). The web
 * player has only what the export declared, and says so when a stack calls another.
 */
final class Extensions {
	private Extensions() {}

	/**
	 * An official extension: its id, the name shown, its API version (what its HyperTalk words, its data and, for a module,
	 * the module's C boundary are; a stack declares the version it was made with), the prefix of its words (null: listed in
	 * words), its module's file (extensions/&lt;module&gt;; null: built in), a built-in one's installer class (its static
	 * install(): what a web player's build calls, WebAotBuild), its HyperTalk words (commands, functions, properties,
	 * messages; lower case), and what in a stack file is its data (null: none).
	 */
	record Info(String id, String name, int api, String prefix, String module, String installer, Set<String> words, Pattern data) {
		String declaration() { return id + "/" + api; }
		boolean builtIn() { return module == null; }
		/** The name in the language of HyperZebra's menus */
		String shownName() {
			return switch (id) {
				case "timeline" -> International.t("Animation & Timelines");
				case "pixels" -> International.t("Pixel Editing");
				case "rtc" -> International.t("Calls & Network Play");
				default -> name;
			};
		}
	}
	/** 2D physics (Physics2D, BOX2D-ja.md): Box2D in box2d.wasm; a part's physics… properties and the …2D words */
	static final Info BOX2D = new Info("box2d", "Box2D", 1, null, "box2d.wasm", null, Physics2D.WORDS, null);
	/** Card animations (a card's timelines of parts), timelines of cards and of the stack, the animation command and the
	 *  animation… properties: Timelines.java */
	static final Info TIMELINE = new Info("timeline", "Animation & Timelines", 1, null, null, "TimelineExtension",
		Set.of("animation", "animationloc", "animationopacity", "animationduration", "animationreset", "animationmarker",
			"animationbeat", "audiolevel", "audiobands", "audioonset"),
		Pattern.compile("<(timelines|shows)>"));
	/** Images as arrays of pixels (imageToArray, import overlay/paint from an array), whole-image functions, the screen
	 *  effects, and the stack's pixel effects (pixel filters of parts and cards, pixel transitions): Pixels.java */
	static final Info PIXELS = new Info("pixels", "Pixel Editing", 1, null, null, "PixelExtension",
		Set.of("imagetoarray", "arraytoimage", "imagefilter", "imagecombine", "imagecreate", "imagesize", "screenfilter", "screenoverlay"),
		Pattern.compile("<pixelEffects>"));
	/** Rooms of people connected directly (WebRTC): calls, network games, shared values: Rtc.java */
	static final Info RTC = new Info("rtc", "Calls & Network Play", 1, null, null, "RtcExtension", Rtc.WORDS, null);
	static final List<Info> ALL = List.of(BOX2D, TIMELINE, PIXELS, RTC);

	/** A module instance: its exported functions called with numbers (Wasm i32 and f64 parameters), its memory read */
	interface Module {
		/** an exported function's index, -1 if none */
		int function(String name);
		/** the result as a number (NaN when the function has none) */
		double call(int function, double... args);
		int i32(int address);
		void readFloats(int address, float[] to, int count);
		void readInts(int address, int[] to, int count);
		/** Writes bytes into the module's memory (a third-party module's moduleText) */
		default void write(int address, byte[] bytes) { throw new UnsupportedOperationException("write"); }
		/** Reads bytes of the module's memory */
		default byte[] read(int address, int length) { throw new UnsupportedOperationException("read"); }
	}
	/** Makes a module instance of an extension; null when this copy of HyperZebra (this page) does not have its module */
	interface Loader { Module load(Info info) throws IOException; }
	/** Makes a module instance of a third-party extension's WebAssembly (no imports: pure computation; StackExtensions) */
	interface BytesLoader { Module load(String key, byte[] wasm) throws IOException; }
	static volatile BytesLoader bytesLoader;
	/** The desktop's (WasmVm from the jar) or the web player's (WebExtensions); none in tests without either */
	static volatile Loader loader;
	/** The desktop (and any JVM run: tests): a use adds the declaration to a stack that lacks it. The web player
	 *  (WebExtensions): an error instead. */
	static volatile boolean declareOnUse = true;

	// ---- built-in extensions ----

	/** The built-in extensions whose code this program has (their installers add them) */
	private static final Set<String> installed = java.util.Collections.synchronizedSet(new LinkedHashSet<>());
	/** The program chose which built-in ones it has (the web player: its build's WebExtensionSet); otherwise a JVM run that did
	 *  not install them (a test) gets them all at the first question (BuiltInExtensions, by its name, so that nothing of the
	 *  core reaches their code in TeaVM's eyes) */
	static volatile boolean builtInsChosen;
	/** The program installs the built-in extensions it has itself (the web player's WebExtensionSet) */
	static void chooseBuiltIns() { builtInsChosen = true; }
	/** Called by an extension's installer, once its hook is set */
	static void installed(Info info) { installed.add(info.id); }
	/** Whether this program has the extension's code: a built-in one installed, a module one with a loader */
	static boolean has(Info info) {
		if (!info.builtIn()) return loader != null;
		if (!installed.contains(info.id) && !builtInsChosen) installAllBuiltIns();
		return installed.contains(info.id);
	}
	private static void installAllBuiltIns() {
		synchronized (installed) {
			if (builtInsChosen) return;
			builtInsChosen = true;
			try {
				String name = String.join("", "BuiltIn", "Extensions");
				((Runnable) Class.forName(name).getDeclaredConstructor().newInstance()).run();
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				System.err.println("The built-in extensions cannot be installed: " + e);
			}
		}
	}

	static Info byId(String id) {
		for (Info i : ALL) if (i.id.equalsIgnoreCase(id)) return i;
		return null;
	}
	/** The extension a HyperTalk word belongs to (rayCastBody2D: Box2D, imageToArray: Pixel Editing), or null */
	static Info forWord(String word) {
		if (word == null) return null;
		for (Info i : ALL) {
			if (i.prefix != null && word.length() > i.prefix.length() && word.regionMatches(true, 0, i.prefix, 0, i.prefix.length())) return i;
			if (!i.words.isEmpty() && i.words.contains(word.toLowerCase(Locale.ROOT))) return i;
		}
		return null;
	}

	/** The declarations of a stack ("box2d/1"…), as read from and written to its file */
	static List<String> parse(String text) {
		List<String> out = new ArrayList<>();
		if (text == null) return out;
		for (String part : text.split(",")) {
			String p = part.trim().toLowerCase(Locale.ROOT);
			if (p.isEmpty() || out.contains(p)) continue;
			if (p.matches("[a-z0-9]+(/[0-9]+)?")) out.add(p);
			// a third-party extension: id@range (StackExtensions)
			else if (StackExtensions.isThirdParty(p) && StackExtensions.parseDeclared(p) != null) out.add(StackExtensions.parseDeclared(p).text());
		}
		return out;
	}
	static String format(List<String> declarations) { return String.join(",", declarations); }

	/** The API version a stack declares for this extension, 0 when it does not */
	static int declaredVersion(OStack stack, Info info) {
		if (stack == null) return 0;
		for (String d : stack.extensions) {
			int slash = d.indexOf('/');
			String id = slash < 0 ? d : d.substring(0, slash);
			if (!id.equals(info.id)) continue;
			if (slash < 0) return info.api;
			try { return Integer.parseInt(d.substring(slash + 1)); } catch (NumberFormatException e) { return info.api; }
		}
		return 0;
	}
	static boolean declares(OStack stack, Info info) { return declaredVersion(stack, info) > 0; }
	/** Adds or removes the declaration (the stack is changed, to be saved) */
	static void declare(OStack stack, Info info, boolean on) {
		List<String> next = new ArrayList<>();
		for (String d : stack.extensions) if (!(d.equals(info.id) || d.startsWith(info.id + "/"))) next.add(d);
		if (on) next.add(info.declaration());
		if (next.equals(stack.extensions)) return;
		stack.extensions = List.copyOf(next);
		stack.changed = true;
	}
	/** The stack is being given the extension's data (an editor saved a timeline, a pixel effect): the desktop declares it */
	static void used(OStack stack, Info info) {
		if (stack != null && declareOnUse && declaredVersion(stack, info) == 0) declare(stack, info, true);
	}

	/**
	 * Whether the extension works for this stack, without an error: for what its data does by itself (a timeline that starts
	 * at openCard, a part's pixel filter). This program has its code and the stack declares a version it speaks; the desktop
	 * takes a stack that does not declare it (and declares it only when the stack is changed: used, require).
	 */
	static boolean enabled(OStack stack, Info info) {
		if (!has(info)) return false;
		int declared = declaredVersion(stack, info);
		if (declared > info.api) return false;
		return declared > 0 || declareOnUse || stack == null;
	}

	private static final Map<String,Module> instances = new HashMap<>();
	/** One instance per extension for the whole run (the module keeps its state: Box2D's one world) */
	static synchronized Module module(Info info) throws IOException {
		Module m = instances.get(info.id);
		if (m != null) return m;
		Loader l = loader;
		if (l == null) return null;
		m = l.load(info);
		if (m == null) return null;
		int version = m.function("hz_version");
		int has = version < 0 ? 0 : (int) m.call(version);
		if (has != info.api) throw new IOException(info.name + " module is version " + has + ", HyperZebra speaks version " + info.api);
		instances.put(info.id, m);
		return m;
	}

	/**
	 * Before a script's use of one of the extension's words in this stack: the desktop declares it if the stack does not; the
	 * web player refuses a stack that does not declare it or whose player does not have it (a module the export did not carry,
	 * built-in code its build left out); a stack made with a newer version is refused on both.
	 */
	static void check(OStack stack, Info info) throws xTalkException {
		int declared = declaredVersion(stack, info);
		if (declared > info.api)
			throw new xTalkException("This stack needs version {0} of the {1} extension; this HyperZebra has version {2}.", declared, info.shownName(), info.api);
		if (declared == 0) {
			if (!declareOnUse) throw new xTalkException("The {0} extension is not part of this stack (Export for Web leaves it out).", info.shownName());
			if (stack != null) declare(stack, info, true); // (no stack: a script run by itself, nothing to declare in)
		}
		if (info.builtIn() && !has(info)) throw new xTalkException("The {0} extension is missing from this copy of HyperZebra.", info.shownName());
	}
	/** check, then the extension's module instance */
	static Module require(OStack stack, Info info) throws xTalkException {
		check(stack, info);
		try {
			Module m = module(info);
			if (m == null) throw new xTalkException("The {0} extension is missing from this copy of HyperZebra.", info.name);
			return m;
		} catch (IOException e) {
			throw new xTalkException("The {0} extension cannot be started: {1}", info.name, e.getMessage());
		}
	}

	private static final Pattern DECLARED = Pattern.compile("<extensions>([^<]*)</extensions>");
	/** The extensions a stack file (_stack.xml's text) declares */
	static Set<Info> declaredIn(String stackXml) {
		Set<Info> out = new LinkedHashSet<>();
		if (stackXml == null) return out;
		Matcher m = DECLARED.matcher(stackXml);
		if (m.find()) for (String d : parse(m.group(1))) {
			Info i = byId(d.contains("/") ? d.substring(0, d.indexOf('/')) : d);
			if (i != null) out.add(i);
		}
		return out;
	}
	/** The extensions whose words a text (scripts) mentions: only a hint (Export for Web warns about a stack that uses words of
	 *  an extension it does not declare); a word that merely looks like one counts too */
	static Set<Info> mentionedIn(String text) {
		Set<Info> out = new LinkedHashSet<>();
		if (text == null) return out;
		for (Info i : ALL) if (wordPattern(i).matcher(text).find()) out.add(i);
		// import overlay from px / import paint from px: Pixel Editing (import paint from file is HyperCard's own)
		if (IMPORT_PIXELS.matcher(text).find()) out.add(PIXELS);
		return out;
	}
	private static final Pattern IMPORT_PIXELS = Pattern.compile("(?i)(?<![A-Za-z0-9_])import\\s+(overlay\\s+from|paint\\s+from\\s+(?!file\\b|\"))");
	private static final Map<String,Pattern> wordPatterns = new HashMap<>();
	private static synchronized Pattern wordPattern(Info i) {
		return wordPatterns.computeIfAbsent(i.id, k -> {
			if (i.prefix != null) return Pattern.compile("(?i)(?<![A-Za-z0-9_])" + Pattern.quote(i.prefix) + "[A-Z][A-Za-z]*");
			List<String> words = new ArrayList<>(i.words);
			// (the animation command by its actions: "animation" alone is a common word)
			if (words.remove("animation")) words.add("animation\\s+(play|pause|stop|seek|status|time|error|reset)");
			// (its audioLevel is a function; the audioLevel of window is HyperCard's Movie XCMD's, in many HyperCard stacks)
			if (words.remove("audiolevel")) words.add("audiolevel(?=\\s*\\()");
			// (2D physics by its main property too: the physics of a part, not of a model3D)
			if (i.id.equals("box2d")) words.add("physics\\s+of\\s+(?!model3d|node3d)(the\\s+)?(card\\s+|cd\\s+|bg\\s+|background\\s+)?(shape|button|btn|field|fld|sprite|me)");
			java.util.Collections.sort(words);
			return Pattern.compile("(?i)(?<![A-Za-z0-9_])(" + String.join("|", words) + ")(?![A-Za-z0-9_])");
		});
	}
	/** The extensions whose data a stack file (_stack.xml, or a card's file) holds: a timeline, a pixel effect… */
	static Set<Info> dataIn(String xml) {
		Set<Info> out = new LinkedHashSet<>();
		if (xml == null) return out;
		for (Info i : ALL) if (i.data != null && i.data.matcher(xml).find()) out.add(i);
		return out;
	}
}
