import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A HyperZebraTalk script made into GDScript for the runtime in addons/hyperzebra (GODOT-INTEROP-SPEC-ja.md §7, G1: handlers,
 * variables, if, repeat, put, get, set, go, visual effect, answer, ask, play, send, pass and the like). What it cannot
 * make becomes a call of HZ.unsupported (an error when it runs) and a problem in the report; nothing is left out silently.
 * <p>
 * The GDScript keeps the script's shape, a line a line, each with the .hts line it comes from ("# hts:12"). Values stay
 * Variant; arithmetic, comparing, chunks and the like go through the runtime, which does them as HyperZebra does.
 * Every handler is a coroutine (they may wait: answer, go with a visual effect, a long repeat), so it is called with await.
 */
final class GodotScriptCompiler {
	private GodotScriptCompiler(){}

	static final class Problem {
		final String kind, what; final int line;
		Problem(String kind, int line, String what) { this.kind = kind; this.line = line; this.what = what; }
		@Override public String toString() { return kind + " " + line + ": " + what; }
	}

	static final class Output {
		String gdscript;
		int lines, compiled;
		final List<Problem> problems = new ArrayList<>();
	}

	/** A script made into GDScript: base is the runtime's class it extends (HZButton…), file the .hts it comes from */
	static Output compile(String source, String base, String file) {
		return compile(source, base, file, Set.of());
	}

	/** caught: the built-in commands some script of the stack has a handler for (handlersOfBuiltins) */
	static Output compile(String source, String base, String file, Set<String> caught) {
		return compile(source, base, file, caught, false);
	}

	/** oxt: the stack was made from an OpenXTalk one (OStack.oxtOrigin), whose and/or stop once the answer is known */
	static Output compile(String source, String base, String file, Set<String> caught, boolean oxt) {
		Compiler c = new Compiler(source, base, file);
		c.caught = caught;
		c.lazyLogic = oxt;
		c.run();
		return c.out;
	}

	/** Built-in commands HyperZebra sends as messages first (BuiltinCommandMessage.NAMES): a handler of the same name in
	 *  the message path takes them, with the params HyperZebra gives them (HZ.caught) */
	static final Set<String> MESSAGE_COMMANDS = Set.of("answer", "ask", "find", "domenu", "close", "open", "get", "play",
		"print", "type", "speak", "reply", "go", "visual", "show", "hide", "lock", "unlock", "push", "pop", "wait", "add",
		"subtract", "multiply", "divide", "sort", "select", "click", "drag", "choose", "create", "delete", "copy", "edit",
		"enable", "disable", "export", "import", "mark", "unmark", "read", "write", "reset", "request", "save", "start", "stop",
		"convert", "arrowkey", "set", "beep", "flash", "dial", "debug", "functionkey", "controlkey", "commandkeydown", "tabkey",
		"returnkey", "enterkey", "help");

	/** The built-in commands that some script has a handler for (on go, on answer…): those statements check for it */
	static Set<String> handlersOfBuiltins(Iterable<String> scripts) {
		java.util.TreeSet<String> out = new java.util.TreeSet<>();
		for (String src : scripts) {
			for (String line : src.split("\r\n|\r|\n")) {
				String[] w = line.trim().split("[ \t]+");
				int at = w.length >= 3 && w[0].equalsIgnoreCase("private") ? 1 : 0; // (OpenXTalk: private on, command name)
				if (w.length >= at + 2 && (w[at].equalsIgnoreCase("on") || w[at].equalsIgnoreCase("command"))) {
					String name = w[at + 1].toLowerCase(Locale.ROOT);
					if (MESSAGE_COMMANDS.contains(name)) out.add(name);
				}
			}
		}
		return out;
	}

	// ------------------------------------------------------------------------------------------------ words

	static final class Tok {
		final String text, lower; final char kind; // w word, s string, n number, o operator
		/** Where the token starts in its line (-1: made elsewhere) */
		int pos = -1;
		Tok(String text, char kind) { this.text = text; this.kind = kind; this.lower = text.toLowerCase(Locale.ROOT); }
		Tok at(int i) { pos = i; return this; }
		boolean is(String w) { return kind != 's' && lower.equals(w); }
		@Override public String toString() { return kind == 's' ? "\"" + text + "\"" : text; }
	}

	/** One line of the script, continuation lines joined (¬), comments left out */
	static final class Line {
		final int number; final String text; final List<Tok> toks;
		Line(int number, String text, List<Tok> toks) { this.number = number; this.text = text; this.toks = toks; }
		String first() { return toks.isEmpty() ? "" : toks.get(0).lower; }
	}

	static boolean opChar(char c) {
		return "+-*/^&=<>≠≤≥(),[]{}:;".indexOf(c) >= 0;
	}

	/** Words a number may be glued to (they end it) */
	static final Set<String> GLUED_WORDS = Set.of("into", "then", "to", "and", "or", "before", "after", "else", "of", "mod", "div",
		"is", "contains", "from", "by", "with", "in");

	static List<Tok> tokens(String s) {
		List<Tok> out = new ArrayList<>();
		int i = 0, n = s.length();
		while (i < n) {
			char c = s.charAt(i);
			if (Character.isWhitespace(c) || c == '\u00a0') { i++; continue; } // (a full-width space too)
			if (c == '-' && i + 1 < n && s.charAt(i + 1) == '-') break; // a comment
			if (c == '"' || c == '“' || c == '”') {
				int e = i + 1;
				while (e < n && s.charAt(e) != '"' && s.charAt(e) != '”' && s.charAt(e) != '“') e++;
				out.add(new Tok(s.substring(i + 1, Math.min(e, n)), 's').at(i));
				i = Math.min(n, e + 1);
				continue;
			}
			if (Character.isDigit(c) || c == '.' && i + 1 < n && Character.isDigit(s.charAt(i + 1))) {
				int e = i;
				while (e < n && (Character.isDigit(s.charAt(e)) || s.charAt(e) == '.')) e++;
				if (e + 1 < n && (s.charAt(e) == 'e' || s.charAt(e) == 'E')) {
					int f = e + 1;
					if (f < n && (s.charAt(f) == '+' || s.charAt(f) == '-')) f++;
					if (f < n && Character.isDigit(s.charAt(f))) { e = f; while (e < n && Character.isDigit(s.charAt(e))) e++; }
				}
				// 3d is a word (a name), not a number; a number glued to a keyword is the number and the keyword (1then, 7mod 4,
				// 1.5into y: HyperCard J-2.3)
				String glued = "";
				if (e < n && (Character.isLetter(s.charAt(e)) || s.charAt(e) == '_')) {
					int f = e;
					while (f < n && !Character.isWhitespace(s.charAt(f)) && !opChar(s.charAt(f)) && s.charAt(f) != '"') f++;
					glued = s.substring(e, f).toLowerCase(Locale.ROOT);
				}
				if (!glued.isEmpty() && !GLUED_WORDS.contains(glued)) {
					while (e < n && !Character.isWhitespace(s.charAt(e)) && !opChar(s.charAt(e)) && s.charAt(e) != '"') e++;
					out.add(new Tok(s.substring(i, e), 'w').at(i));
				} else out.add(new Tok(s.substring(i, e), 'n').at(i));
				i = e;
				continue;
			}
			if (opChar(c)) {
				String two = i + 1 < n ? s.substring(i, i + 2) : "";
				if (two.equals("<=") || two.equals(">=") || two.equals("<>") || two.equals("&&")) { out.add(new Tok(two, 'o').at(i)); i += 2; continue; }
				out.add(new Tok(String.valueOf(c), 'o').at(i));
				i++;
				continue;
			}
			int e = i;
			while (e < n && !Character.isWhitespace(s.charAt(e)) && !opChar(s.charAt(e)) && s.charAt(e) != '"' && s.charAt(e) != '“' && s.charAt(e) != '”' && s.charAt(e) != '\u00a0') e++;
			out.add(new Tok(s.substring(i, e), 'w').at(i));
			i = e;
		}
		return out;
	}

	/** The script's lines: ¬ at the end of a line joins the next one to it */
	static List<Line> lines(String source) {
		String[] raw = source.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
		List<Line> out = new ArrayList<>();
		for (int i = 0; i < raw.length; i++) {
			int first = i + 1;
			StringBuilder b = new StringBuilder(raw[i]);
			while (continued(b) && i + 1 < raw.length) {
				int at = lastCode(b);
				b.setCharAt(at, ' ');
				b.append(' ').append(raw[++i]);
			}
			String text = b.toString().trim();
			List<Tok> t = tokens(text);
			// end repeat else: the end of the loop, then the else of the if around it on the next line (HyperCard J-2.3);
			// with a statement after else the line is only the end of the loop (HyperZebra's TTalk.findBlockEnd reads no else
			// there: probe Arc28 End Repeat Else2)
			if (t.size() > 2 && t.get(0).is("end") && t.get(2).is("else") && t.get(2).pos > 0) {
				out.add(new Line(first, text.substring(0, t.get(2).pos).trim(), new ArrayList<>(t.subList(0, 2))));
				if (t.size() == 3) out.add(new Line(first, "else", tokens("else")));
				continue;
			}
			// OpenXTalk's handler heads as HyperZebra reads them (TTalk.handlerKeywords): "private" before on, command or
			// function is dropped, and "command name" is "on name"
			if (t.size() >= 3 && t.get(0).is("private") && (t.get(1).is("on") || t.get(1).is("command") || t.get(1).is("function"))) t = new ArrayList<>(t.subList(1, t.size()));
			if (t.size() >= 2 && t.get(0).is("command")) { t = new ArrayList<>(t); t.set(0, new Tok("on", 'w').at(t.get(0).pos)); }
			if (!t.isEmpty()) out.add(new Line(first, text, t));
		}
		return out;
	}

	/** Where the line's last character outside a string and comment is, or -1 */
	static int lastCode(CharSequence s) {
		boolean q = false; int last = -1;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '"') q = !q;
			if (!q && c == '-' && i + 1 < s.length() && s.charAt(i + 1) == '-') break;
			if (!Character.isWhitespace(c)) last = i;
		}
		return last;
	}

	static boolean continued(CharSequence s) {
		int at = lastCode(s);
		return at >= 0 && (s.charAt(at) == '¬' || s.charAt(at) == 'ﾂ');
	}

	// ------------------------------------------------------------------------------------------------ what is known

	static final Set<String> RESERVED = Set.of("and", "as", "assert", "await", "break", "breakpoint", "class", "class_name", "const",
		"continue", "elif", "else", "enum", "extends", "for", "func", "if", "in", "is", "match", "namespace", "not", "or", "pass",
		"preload", "return", "self", "signal", "static", "super", "trait", "var", "void", "when", "while", "yield", "true", "false",
		"null", "PI", "TAU", "INF", "NAN", "m", "it", "HZ", "HZMessage", "int", "float", "bool", "String", "StringName", "Array",
		"Dictionary", "Object", "Variant", "Vector2", "Color", "Node", "Callable", "Signal", "print", "str", "range", "len", "load",
		"name", "text", "visible", "size", "position", "rotation", "scale", "owner", "script", "data", "hilite", "abs", "max", "min",
		"round", "floor", "ceil", "sqrt", "pow", "sign", "hz_id", "hz_name", "hz_style", "kind");

	/** The commands of HyperCard and HyperZebra that G1 does not make: they become HZ.unsupported */
	static final Set<String> BUILTIN_COMMANDS = Set.of("choose", "click", "close", "convert", "create", "debug", "delete", "dial",
		"drag", "edit", "export", "find", "flash", "import", "mark", "open", "palette", "picture", "pop", "print", "push", "read",
		"request", "reply", "reset", "save", "select", "sort", "start", "stop", "type", "unmark", "write", "speak", "launch",
		"local", "constant", "call", "insert", "remove", "spawn", "move", "rotate", "set3d", "stepframe", "copy", "paste", "undo",
		"cut", "clear", "doscript", "load", "post", "go3d", "lock", "unlock", "show", "hide", "enable", "disable", "subtract", "multiply",
		"shake", "emit", "pause", "duplicate", "reveal", "walk2d",
		"divide", "add", "put", "get", "set", "go", "visual", "answer", "ask", "play", "send", "dispatch", "wait", "beep", "do",
		"global", "pass", "exit", "return", "if", "repeat", "end", "else", "then", "next");

	/**
	 * HyperZebra's words the Godot runtime does not have yet (GODOT-INTEROP-SPEC-ja.md §17 G3), and what they belong to: a
	 * line with one of them is reported, so the author knows before the game runs. The words of a feature that are commands
	 * or functions count anywhere; its properties only after "the" or "set" (a variable may have such a name).
	 */
	static final Map<String, String> NOT_IN_GODOT_YET = Map.ofEntries(
		Map.entry("push2d", "the 2D physics"), Map.entry("grab2d", "the 2D physics"), Map.entry("release2d", "the 2D physics"),
		Map.entry("blast2d", "the 2D physics"), Map.entry("raycastbody2d", "the 2D physics"), Map.entry("bodiesnear2d", "the 2D physics"),
		Map.entry("bodiesin2d", "the 2D physics"), Map.entry("bodies2d", "the 2D physics"));
	static final Map<String, String> PROPS_NOT_IN_GODOT_YET = Map.ofEntries(
		Map.entry("gravity2d", "the 2D physics"), Map.entry("walls2d", "the 2D physics"), Map.entry("physics", "the 2D physics"),
		Map.entry("mass", "the 2D physics"), Map.entry("friction", "the 2D physics"), Map.entry("bounce", "the 2D physics"),
		Map.entry("damping", "the 2D physics"), Map.entry("collider", "the 2D physics"), Map.entry("collisiongroup", "the 2D physics"),
		Map.entry("collideswith", "the 2D physics"), Map.entry("grounded", "the 2D physics"), Map.entry("keepupright", "the 2D physics"),
		Map.entry("joint", "the 2D physics"), Map.entry("jointto", "the 2D physics"), Map.entry("jointpoint", "the 2D physics"),
		Map.entry("jointaxis", "the 2D physics"), Map.entry("jointlimits", "the 2D physics"), Map.entry("jointmotor", "the 2D physics"),
		Map.entry("jointspring", "the 2D physics"), Map.entry("jointvalue", "the 2D physics"));

	/** Commands that go along the message path (a script may handle them), with HyperCard's own behaviour at its end */
	static final Set<String> PATH_COMMANDS = Set.of("arrowkey", "tabkey", "returnkey", "enterkey", "domenu", "functionkey",
		"returninfield", "enterinfield", "commandkeydown", "controlkey", "help");

	/** Why a line of the timelines' words (animation …, the volume of track …) goes to the interpreter */
	static final String TIMELINE_WORDS = "the timelines' words are read by the interpreter";

	/** Functions the runtime has (HZ.fn) and how many arguments they take (-1: any) */
	static final Map<String, Integer> FUNCTIONS = new HashMap<>();
	static {
		for (String f : new String[] {"ticks", "seconds", "secs", "date", "time", "mouse", "mouseh", "mousev", "mouseloc", "mouseclick",
			"clickh", "clickv", "clickloc", "shiftkey", "optionkey", "commandkey", "cmdkey", "controlkey", "result", "paramcount",
			"params", "random", "milliseconds", "millisecs", "screenrect", "screenloc", "screenrects", "workingscreenrects", "workingscreenrect", "version", "systemversion", "environment", "platform", "interpreter", "xionname", "xionversion", "foundtext", "selection",
			"sound", "tool", "menus", "stacks", "windows", "diskspace", "heapspace", "stackspace", "longdate", "shortdate", "abbrdate",
			"longtime", "shorttime", "key", "keys", "capslockkey", "keysdown", "selectedtext", "selectedchunk", "selectedline", "selectedfield",
			"foundchunk", "foundline", "foundfield", "clicktext", "clickchunk", "clickline", "suspended", "freesize", "abbrevdate",
			"abbreviateddate", "abbrtime", "abbrevtime", "englishdate", "englishtime"})
			FUNCTIONS.put(f, 0);
		for (String f : new String[] {"length", "abs", "round", "trunc", "sqrt", "chartonum", "numtochar", "sin", "cos", "tan", "atan",
			"acos", "asin", "exp", "exp1", "exp2", "ln", "ln1", "log2", "log10", "toupper", "tolower", "upper", "lower", "param", "random", "value",
			"number", "trim", "space", "urlencode", "urldecode", "base64encode", "base64decode", "md5digest", "sha1digest", "len",
			"isnumber", "bytetonum", "numtobyte", "keys", "specialfolderpath"})
			FUNCTIONS.merge(f, 1, (a, b) -> -1);
		for (String f : new String[] {"max", "min", "sum", "average", "avg", "offset", "replacetext", "matchtext", "matchchunk",
			"itemoffset", "lineoffset", "wordoffset", "format", "merge", "annuity", "compound", "atan2", "replace", "char", "jsonvalue",
			"textencode", "textdecode",
			"localizedtext", "audiolevel", "audiobands", "audioonset"})
			FUNCTIONS.put(f, -1);
		FUNCTIONS.put("value", -1);
		FUNCTIONS.put("random", -1);
	}

	/** The runtime's calls that change nothing on the screen and read no input or clock (HZ.…) */
	private static final Set<String> QUIET_CALLS = Set.of("add", "sub", "mul", "div", "idiv", "mod", "power", "neg", "cat", "place",
			"join_items", "eq", "ne", "lt", "gt", "le", "ge", "both", "either", "contains", "begins_with", "is_empty", "is_a", "truth",
			"chunk", "chunk1", "chunks", "put_chunk", "delete_chunk", "past_end", "number_of_chunks", "number", "to_num", "integer",
			"str_of", "global", "set_global", "set_or_empty", "part", "part_id", "card", "card_at", "card_id", "background",
			"background_of", "background_card", "value_of", "text_of", "tick", "fn");

	/** The functions HZ.fn works out from their values alone */
	private static final Set<String> QUIET_FUNCTIONS = Set.of("abs", "annuity", "atan", "atan2", "acos", "asin", "average", "avg",
			"base64decode", "base64encode", "bytetonum", "chartonum", "compound", "cos", "exp", "exp1", "exp2", "format", "isnumber",
			"itemoffset", "jsonvalue", "len", "length", "lineoffset", "ln", "ln1", "log10", "log2", "lower", "max", "md5digest", "min",
			"number", "numtobyte", "numtochar", "offset", "param", "paramcount", "params", "random", "replace", "replacetext",
			"result", "round", "sha1digest", "sin", "sqrt", "sum", "tan", "textdecode", "textencode", "tolower", "toupper", "trim",
			"trunc", "upper", "urldecode", "urlencode", "wordoffset");

	private static final Pattern QUIET_NOT_CODE = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*\"|#[^\n]*");
	private static final Pattern QUIET_CALL = Pattern.compile("([A-Za-z_][A-Za-z0-9_.]*)\\s*\\(");
	private static final Pattern QUIET_AWAIT = Pattern.compile("\\bawait\\b(?! HZ\\.tick\\()");
	private static final Pattern QUIET_FN = Pattern.compile("HZ\\.fn\\(m, &\"([a-z0-9_]*)\"");

	/** A repeat's GDScript calls nothing but QUIET_CALLS and waits for nothing: however many of its rounds run between two
	 *  frames, the screen looks the same. Anything not known here (a command, a function of the stack, a property set, a
	 *  line for the interpreter) says no */
	static boolean onlyComputes(String code) {
		for (Matcher f = QUIET_FN.matcher(code); f.find(); )
			if (!QUIET_FUNCTIONS.contains(f.group(1))) return false;
		String bare = QUIET_NOT_CODE.matcher(code).replaceAll(" ");
		if (QUIET_AWAIT.matcher(bare).find()) return false;
		for (Matcher c = QUIET_CALL.matcher(bare); c.find(); ) {
			String name = c.group(1);
			if (name.startsWith("HZ.f_")) continue; // (the number functions, DIRECT_FUNCTIONS)
			if (name.startsWith("HZ.") ? !QUIET_CALLS.contains(name.substring(3))
					: !(name.equals("not") || name.equals("and") || name.equals("or") || name.equals("if") || name.equals("elif")
							|| name.equals("while") || name.equals("return") || name.equals("in") || name.equals("range") || name.equals("m.arg")))
				return false;
		}
		return true;
	}

	private static volatile Set<String> hzFunctions;

	/** Functions the runtime has a method of its own for (HZ.f_…), by how many values it takes; with another count, HZ.fn */
	static final Map<String, Integer> DIRECT_FUNCTIONS = Map.ofEntries(Map.entry("abs", 1), Map.entry("atan", 1),
			Map.entry("atan2", 2), Map.entry("cos", 1), Map.entry("exp", 1), Map.entry("exp1", 1), Map.entry("exp2", 1),
			Map.entry("len", 1), Map.entry("length", 1), Map.entry("ln", 1), Map.entry("ln1", 1), Map.entry("log10", 1),
			Map.entry("log2", 1), Map.entry("random", 1), Map.entry("round", 1), Map.entry("sin", 1), Map.entry("sqrt", 1),
			Map.entry("tan", 1), Map.entry("trunc", 1));

	/** HyperZebra's own function names (ScriptLint's list) */
	static Set<String> hzFunctions() {
		Set<String> s = hzFunctions;
		if (s == null) hzFunctions = s = Set.copyOf(ScriptLint.functionNames());
		return s;
	}

	/** The game's functions the runtime has (HZGame.FUNCTIONS): after the stack's own handlers (HZ.call_function), as
	 *  HyperZebra's SpriteWords; "the frameCount", "the savedValue of n" read them too (HZ.fn) */
	static final Set<String> GAME_FUNCTIONS = Set.of("keyheld", "keypressed", "keyreleased", "mouseheld", "mousepressed",
		"mousereleased", "framemouseloc", "padheld", "padpressed", "padreleased", "padaxis", "gamepaused", "framecount", "gametime",
		"touches", "touchloc", "actionheld", "actionpressed", "actionreleased", "actionaxis", "actionvector", "actiondevice",
		"spritesat", "spritesin", "spritesof", "nearestsprite", "spritehits", "spritestouch", "clicksprite", "tileat", "tiletypeat",
		"solidat", "cellat", "cellrect", "tilemapfromtext", "stageloc", "cardloc", "savedvalue", "savedata", "saveslot", "saveslots", "tweens",
		"soundchannels", "currentdialogue", "walkpath2d", "walkpoint2d", "cellpath", "cellreach"); // (PATHFINDING-2D-SPEC-ja.md §3.4)

	/** The functions for data the runtime has (HZData.FUNCTIONS), after the stack's own handlers too */
	static final Set<String> DATA_FUNCTIONS = Set.of("jsontoarray", "arraytojson", "binaryencode", "binarydecode", "byteoffset",
		"messagedigest", "compress", "decompress", "codepointtonum", "numtocodepoint", "baseconvert", "imagesize", "imagecreate",
		"imagecombine", "imagetoarray", "arraytoimage");

	/** The functions that put into the variables they are given after their first two values */
	static final Set<String> INTO_VARIABLES = Set.of("matchtext", "matchchunk", "binarydecode");

	/** The properties of 3D objects the runtime has (HZNode3D's, an emitter3D's, the card's 3D settings, a part put in the 3D
	 *  space: HZPlace3D.PROPERTIES): a set of one of them on an object is not told as doing nothing */
	static final Set<String> NODE3D_PROPS = Set.of(
		"alpha", "ambientcolor", "ambientintensity", "angularvelocity", "animation", "animationblend", "animationduration",
		"animationlooping", "animationplaying", "animations", "animationspeed", "animationtime", "antialias", "asset", "attachbone",
		"awake", "bakedfrom", "bendstiffness", "billboard", "blend", "blockscamera", "bounce", "camera", "castsshadow", "children", "collide",
		"collidebounce", "collidelife", "collider", "collideswith", "collisiongroup", "color", "colour", "cutout", "damping",
		"deletewhendone", "direction", "directional", "doublesided", "drag", "duration", "emissive", "emissivetexture", "emitrate",
		"emitshape", "emitting", "expression", "facing", "far", "fieldofview", "file", "flat", "fog", "followavoid",
		"followbehind", "followbounds", "followcontrol", "followdistance", "following", "followlag", "followoffset", "followpitch",
		"followtarget", "followyaw", "force", "friction", "gaze",
		"gravity", "grounded", "handpose", "height", "idleanimation", "innerconeangle", "intensity", "joint", "jointaxis", "jointbreak",
		"jointlimits", "jointmotor", "jointpoint", "jointspring", "jointto", "layer", "lifetime", "lighttype", "lit", "lit3d",
		"loc3d", "mapping", "mappingsize", "mass", "materialpreset", "materials", "maxparticles", "maxslope", "metallic", "name",
		"near", "nearfade", "nodetype", "normals", "normaltexture", "obstacle", "occlusiontexture", "occupants", "opacity", "open",
		"orphanscripts", "outerconeangle", "outline", "parent", "particle", "particlecount", "particleframerandom", "particleframes",
		"path3d", "pathfrom3d", "physics", "pickable", "pinned", "pixelspermeter", "point", "position", "position3d", "preset",
		"presetpart", "pressure", "prewarm", "primitive", "projection", "properties", "quaternion", "range", "recipe", "rect",
		"rectangle", "rotation", "rotation3d", "roughness", "roughnesstexture", "scale", "scale3d", "seed", "shader", "shadercolor",
		"shadercolour", "shaderparams", "shadows", "sharedproperties", "size", "sky3d", "skycolor", "sound3d", "soundrange",
		"soundvolume", "space", "space3d", "specular", "speed", "spin", "spot", "spread", "stepheight", "steprate", "stiffness",
		"stretch", "subemitcount", "subemitter", "sunlight3d", "texture", "textureflow", "texturerepeat", "texturesmooth",
		"thickness", "tint", "toonsteps", "torque", "transform", "triangles", "trigger", "turbulence", "turnspeed", "turntowalk", "unlit", "uvs",
		"velocity", "vertices", "view", "viewoffset", "visible", "walk", "walkable", "walkanimation", "walking", "walkradius", "walkspeed", "walkstride",
		"wind", "worldposition", "worldrotation");

	/** The 3D functions the runtime has (HZWords3D.FUNCTIONS): after the stack's own handlers (HZ.call_function), as
	 *  HyperZebra's Scene3DWords */
	/** The words of 3D nodes and what goes with them in object references (card model3D 2, bg light3D "Lamp") */
	static final Set<String> NODE3D_WORDS = Set.of("model3d", "camera3d", "light3d", "emitter3d", "node3d", "template3d", "scene3d",
		"material3d");

	static final Set<String> WORDS3D_FUNCTIONS = Set.of("clicknode3d", "clickpoint3d", "clicknormal3d", "screenloc3d", "ray3d",
		"raycast3d", "texturefromimagedata3d", "raycastbody3d", "spherecastbody3d", "bodiesnear3d", "bodiesin3d", "presets3d",
		"height3d", "bounds3d", "rooms3d", "walkpoint3d", "walkpath3d", "distance3d", "nodesnear3d", "shaders3d", "cameravector3d");

	/** G1 runs the value function only on a fixed text; the rest waits for the small interpreter (G2) */
	static final Set<String> LATER_FUNCTIONS = Set.of("value", "merge");

	/** HyperZebra's constants (TTalk.constantSet): lf, crlf, eof and null are variables there (put the long name of x into lf) */
	static final Set<String> CONSTANTS = Set.of("empty", "true", "false", "space", "tab", "quote", "comma", "return", "cr",
		"linefeed", "colon", "semicolon", "formfeed", "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
		"ten", "pi", "up", "down", "backslash", "slash");

	static final List<String> ORDINALS = List.of("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth");

	static final Set<String> CHUNKS = Set.of("char", "character", "chars", "characters", "word", "words", "item", "items", "line",
		"lines", "byte", "bytes", "token", "tokens", "sentence", "paragraph", "codepoint", "codeunit");

	/** Properties G1 sets and reads on parts, cards and backgrounds */
	/** The state machine's words (hz_states.gd): a set of them is awaited */
	static final Set<String> STATE_PROPS = Set.of("state", "statetime", "previousstate", "states", "statespeed", "statetimeout");

	static final Set<String> PART_PROPS = Set.of("name", "visible", "rect", "rectangle", "loc", "location", "left", "top", "right",
		"bottom", "width", "height", "topleft", "bottomright", "hilite", "highlight", "hilight", "enabled", "textfont", "textsize",
		"textstyle", "textalign", "locktext", "showname", "autohilite", "autohighlight", "icon", "style", "textheight", "dontwrap",
		"id", "number", "text", "showlines", "widemargins", "family", "sharedtext", "sharedhilite", "blendlevel", "opacity",
		"forecolor", "backcolor", "textcolor", "fillcolor", "rotation", "kind", "script", "cantdelete", "dontsearch", "marked",
		"showpict", "owner", "mouseh", "mousev", "shownchars", "revealing", "revealspeed", "revealpause", "revealsound", "label",
		"blendingmode", "blendinglevel", "cooldown", "cooldownleft", "foregroundcolor", "backgroundcolor", "effects", "effectstrength",
		"pictureeffects", "pictureeffectstrength", "contents", "hilitedbutton", "hilitedbuttonname", "hilitedbuttonid", "behavior",
		"partnumber", "botright", "cantmodify", "autotab", "autoselect", "multiplelines", "fixedlineheight", "scroll", "htmltext", "rubytext",
		"textruby", "textoutlinewidth", "textoutlinecolor", "selectedline", "selectedlines", "selectedtext", "checkmark", "commandchar",
		"cmdchar", "markchar", "menumessage", "menumsg", "animationloc", "animationopacity", "animationreset");

	/** A shape's own properties the runtime has (G4: HZ._shape_prop / _set_shape_prop, OShape.scriptProperty's) */
	static final Set<String> SHAPE_PROPS = Set.of("fill", "stroke", "strokewidth", "path", "points", "sides", "polysides", "roundradius",
		"gradientstart", "gradientend", "gradienttype", "gradientpoints", "gradientangle", "outlines", "outlinewidth", "outlinecolor",
		"shadows", "shadowoffset", "shadowwidth", "shadowblur", "shadowcolor");

	/** The stack's settings of its game the runtime has (HZ.STACK_SETTINGS) */
	static final Set<String> STACK_PROPS = Set.of("spawnlimit", "pausewheninactive", "showstats");

	/** The game's properties the runtime has (G3): a sprite's (HZSprite.PROPERTIES) and a card's or background's sprite layer
	 *  and loop (HZGame.LAYER_PROPS) */
	/** The stack's look of its 3D (HZLook3D: look3D and its parts, each a word ending in 3D) */
	static final Set<String> LOOK3D_PROPS = Set.of("look3d", "exposure3d", "tonemap3d", "contrast3d", "saturation3d", "warmth3d",
		"tint3d", "vignette3d", "skylight3d", "groundlight3d", "defaultshader3d", "defaultshaderparams3d", "defaultshadercolor3d",
		"dither3d", "dithersize3d", "ditherink3d", "ditherpaper3d", "bloom3d", "paper3d");
	static final Set<String> GAME_PROPS = Set.of("loc", "location", "width", "height", "rect", "rectangle", "rotation", "scale",
		"fliph", "flipv", "opacity", "visible", "depth", "icon", "animation", "frame", "animationrate", "looping", "fill", "region", "tint", "keytolerance", "keyfeather", "velocity",
		"group", "hitbox", "hittest", "hitshape", "pickable", "smooth", "number", "spawned", "template", "left", "top", "right",
		"bottom", "topleft", "bottomright", "offscreen", "offscreenmargin", "tilecollide", "tilecontacts", "spritelayer",
		"spritescroll", "hitgroups", "spritezoom", "spritefollow", "camerashake", "spritefollowlag", "spritedeadzone",
		"spritelookahead", "spritepixelsnap", "spritebounds", "spritefollowrect", "steprate",
		// (walking by itself: PATHFINDING-2D-SPEC-ja.md §3.2)
		"walkspeed", "walkways", "walking", "walkdirection", "walkanimation", "idleanimation", "obstacle", "walkable", "walkcell", "walkcost",
		// (an emitter2D's: OEmitter.PROPERTIES, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.2)
		"emitrate", "duration", "deletewhendone", "emitshape", "lifetime", "speed", "direction", "spread", "gravity", "drag", "size",
		"color", "colour", "spin", "particle", "blend", "attachto", "offset", "space", "maxparticles", "seed", "emitting", "preset",
		"particlecount", "properties",
		// (a pictureLayer2D's: OPictureLayer.PROPERTIES, §5.3)
		"picture", "repeat", "origin", "parallax", "scrollspeed",
		// (a tileLayer2D's, a tileset2D's, a cell's and a tile's: OTileLayer, OTileset, OTileCell, OTile; §3)
		"tileset", "cells", "cellsize", "tilecount", "locked", "tilesize", "spacing", "margin", "columns", "terrains", "tile", "type",
		"solid", "platform", "frames", "rate");

	/** Properties of HyperCard itself G1 knows (the rest are kept with a warning: G2) */
	static final Set<String> GLOBAL_PROPS = Set.of("lockscreen", "lockmessages", "lockrecent", "itemdelimiter", "numberformat", "lockerrordialogs",
		"cursor", "userlevel", "blindtyping", "powerkeys", "textarrows", "dragspeed", "editbkgnd", "language", "messagewatcher",
		"variablewatcher", "usermodify", "randomseed", "dialogueauto", "dialogueskip", "dialoguelog", "scripttextfont", "scripttextsize", "longwindowtitles", "printmargins",
		"soundchannel", "playloudness", "linedelimiter", "casesensitive", "displaylanguage", "defaultfolder", "multiple", "multispace",
		"centered", "filled", "grid", "linesize", "pattern", "polysides", "brush", "textfont", "textsize", "textstyle", "textalign",
		"textheight", "dialingtime", "dialingvolume", "traceDelay", "tracedelay", "address", "hidemenubar", "stacksinuse",
		"clicknode3d", "clickpoint3d", "clicknormal3d", "presets3d", "shaders3d");

	// ------------------------------------------------------------------------------------------------ the compiler

	/** An expression made: its code and what it is (b: a bool, n: a number, s: a string, v: anything, o: an object) */
	static final class Ex {
		final String code; final char type;
		/** a number literal: how it is written as a number (null: not a literal) */
		final String number;
		Ex(String code, char type) { this(code, type, null); }
		Ex(String code, char type, String number) { this.code = code; this.type = type; this.number = number; }
	}

	/** What a line not made into GDScript has: what was not supported, or (a line ending early, a word missing) that it was not read */
	static String why(Exception e) {
		return e instanceof Unsupported ? e.getMessage() : "cannot read this line";
	}

	static final class Unsupported extends Exception {
		private static final long serialVersionUID = 1L;
		Unsupported(String what) { super(what, null, false, false); }
	}

	/** One handler's names: its variables, its globals */
	static final class Scope {
		final LinkedHashMap<String, String> locals = new LinkedHashMap<>(); // lower name → GDScript name
		final LinkedHashMap<String, String> spelled = new LinkedHashMap<>(); // lower name → as first written
		final HashMap<String, Integer> declaredAt = new HashMap<>(); // lower name → line (HyperCard: a variable from its line on)
		final HashSet<String> globals = new HashSet<>();
		final HashSet<String> used = new HashSet<>();
		/** The script's own variables and constants the handler sees (lower name): members of the object, not declared in it */
		final HashSet<String> members = new HashSet<>();
		boolean usesIt, isFunction, interprets;
		/** From this line on a text made while the handler runs may have put into a variable no line names (textsFrom) */
		int textsFrom = Integer.MAX_VALUE;
		String name;
		int loops;
	}

	static final class Compiler {
		final String source, base, file;
		final Output out = new Output();
		/** The script's lines, those of its dialogues left out; while a dialogue is made, its lines (dialogue) */
		List<Line> lines;
		final StringBuilder gd = new StringBuilder();
		final HashSet<String> scriptGlobals = new HashSet<>();
		/** OpenXTalk's local and constant outside the handlers (TTalk.scriptState): lower name → {member name, as written}; a
		 *  constant's value in scriptConstantValues */
		final LinkedHashMap<String, String[]> scriptMembers = new LinkedHashMap<>();
		final LinkedHashMap<String, String> scriptConstantValues = new LinkedHashMap<>();
		final HashSet<String> handlerNames = new HashSet<>();
		Scope scope;
		int li, currentLine;
		List<Tok> t;
		int p;
		boolean lineFailed;

		/** The function handlers of this script (lower case): a call of one goes to it, even when HyperZebra has a function of that name */
		final HashSet<String> ownFunctions = new HashSet<>();

		/** The built-in commands a handler of the stack may take (compile's caught) */
		Set<String> caught = Set.of();
		/** and/or from the left, stopping once the answer is known: a stack from OpenXTalk (TTalk.lazyLogic) */
		boolean lazyLogic;

		Compiler(String source, String base, String file) {
			this.source = source; this.base = base; this.file = file;
			this.lines = lines(withoutDialogues(source, dialogues));
			for (Line l : lines) if (l.first().equals("function") && l.toks.size() >= 2) ownFunctions.add(l.toks.get(1).lower);
			for (Line l : lines) if (l.first().equals("on") && l.toks.size() >= 2) ownHandlers.add(l.toks.get(1).lower);
		}

		/** The script's dialogues (DIALOGUE-SPEC-ja.md §9): each a function of its own (dialogue) */
		final List<DialogueScript> dialogues = new ArrayList<>();
		private static String withoutDialogues(String source, List<DialogueScript> found) {
			List<String> raw = new ArrayList<>(List.of(source.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)));
			if (!DialogueScript.any(raw)) return source;
			found.addAll(DialogueScript.of(raw));
			for (DialogueScript d : found) for (int i = d.first; i <= d.last; i++) raw.set(i, "");
			return String.join("\n", raw);
		}

		void problem(String kind, int line, String what) {
			for (Problem q : out.problems) if (q.line == line && q.kind.equals(kind) && q.what.equals(what)) return;
			out.problems.add(new Problem(kind, line, what));
		}

		void run() {
			String hts = file.substring(file.lastIndexOf('/') + 1);
			gd.append("# Made by HyperZebra from ").append(hts).append(": change the .hts and export again, not this file.\n");
			gd.append("# \"hts:12\" at the end of a line: the line of the .hts it comes from.\n");
			gd.append("@tool\n");
			gd.append("extends ").append(base).append("\n");
			scriptDeclarations();
			if (!scriptMembers.isEmpty()) {
				gd.append("\n# The script's own variables (local outside its handlers) and constants: kept by the object\n");
				for (Map.Entry<String, String[]> e : scriptMembers.entrySet()) {
					String value = scriptConstantValues.get(e.getKey());
					gd.append("var ").append(e.getValue()[0]).append(": Variant = ").append(value != null ? value : "\"\"").append('\n');
				}
				// (the lines the interpreter runs read and change them there, not in a copy: a handler they call changes them too)
				gd.append("const _HZ_MEMBERS := {");
				boolean first = true;
				for (Map.Entry<String, String[]> e : scriptMembers.entrySet()) {
					if (!first) gd.append(", ");
					first = false;
					gd.append(quote(e.getKey())).append(": &\"").append(e.getValue()[0]).append('"');
				}
				gd.append("}\n");
			}
			// (a global outside the handlers is declared in all of them, and in the dialogues, wherever it stands: TTalk.ScriptState)
			String within = null;
			for (Line l : lines) {
				String f = l.first();
				boolean named = l.toks.size() >= 2;
				if (within != null) { if (f.equals("end") && named && l.toks.get(1).lower.equals(within)) within = null; }
				else if ((f.equals("on") || f.equals("function") || f.equals("getprop") || f.equals("setprop")) && named) within = l.toks.get(1).lower;
				else if (f.equals("global")) for (Tok k : l.toks.subList(1, l.toks.size())) if (k.kind == 'w') scriptGlobals.add(k.lower);
			}
			int talked = dialogues();
			while (li < lines.size()) {
				Line l = lines.get(li);
				String f = l.first();
				if ((f.equals("on") || f.equals("function") || f.equals("getprop") || f.equals("setprop")) && l.toks.size() >= 2) { handler(l); continue; }
				// (global, local and constant outside handlers: the script's own, taken in above)
				if (f.equals("global") || f.equals("local") || f.equals("constant")) { li++; continue; }
				// a line outside handlers that does something: HyperCard does not run it either
				problem("unsupported", l.number, "a line outside a handler: " + l.text);
				li++;
			}
			out.gdscript = gd.toString();
			// each line once: converted unless a problem made it HZ.unsupported
			HashSet<Integer> bad = new HashSet<>();
			for (Problem q : out.problems) if (q.kind.equals("unsupported")) bad.add(q.line);
			out.lines = lines.size() + talked;
			out.compiled = out.lines - bad.size();
		}

		/** The local and constant lines outside the handlers, wherever they are in the script (TTalk.scriptState): local s1, s2
		 *  are the script's own variables, empty at first; constant k = 5 is a value no handler of the script puts into */
		void scriptDeclarations() {
			String closing = null;
			for (Line l : lines) {
				String f = l.first();
				if (closing != null) {
					if (f.equals("end") && l.toks.size() >= 2 && l.toks.get(1).lower.equals(closing)) closing = null;
					continue;
				}
				if ((f.equals("on") || f.equals("function") || f.equals("getprop") || f.equals("setprop")) && l.toks.size() >= 2) {
					closing = l.toks.get(1).lower;
					continue;
				}
				if (!f.equals("local") && !f.equals("constant")) continue;
				for (List<Tok> part : declarationParts(l.toks, 1)) {
					Tok name = part.get(0);
					if (name.kind != 'w' || !Character.isLetter(name.text.charAt(0))) continue;
					if (scriptMembers.containsKey(name.lower)) continue;
					String id = memberName(name.text);
					scriptMembers.put(name.lower, new String[]{id, name.text});
					if (f.equals("constant") && part.size() >= 3 && part.get(1).text.equals("="))
						scriptConstantValues.put(name.lower, constantValue(part.subList(2, part.size())));
					else if (f.equals("constant")) scriptConstantValues.put(name.lower, "\"\"");
				}
			}
		}

		/** The parts of "local a, b = 1, c" from toks[from…]: split at the commas outside brackets */
		static List<List<Tok>> declarationParts(List<Tok> toks, int from) {
			List<List<Tok>> parts = new ArrayList<>();
			List<Tok> cur = new ArrayList<>();
			int depth = 0;
			for (int i = from; i < toks.size(); i++) {
				Tok k = toks.get(i);
				if (k.kind == 'o' && (k.text.equals("(") || k.text.equals("["))) depth++;
				else if (k.kind == 'o' && (k.text.equals(")") || k.text.equals("]"))) depth--;
				if (depth == 0 && k.kind == 'o' && k.text.equals(",")) { if (!cur.isEmpty()) parts.add(cur); cur = new ArrayList<>(); continue; }
				cur.add(k);
			}
			if (!cur.isEmpty()) parts.add(cur);
			return parts;
		}

		/** A script variable's member name: s_ and the name as written (letters, digits and _), once per script */
		String memberName(String name) {
			String id = "s_" + name.replaceAll("[^\\p{L}\\p{N}_]", "_");
			String base = id;
			for (int k = 2; containsMember(id); k++) id = base + "_" + k;
			return id;
		}

		boolean containsMember(String id) {
			for (String[] v : scriptMembers.values()) if (v[0].equals(id)) return true;
			return false;
		}

		/** A constant's value as GDScript: a number, a quoted text, or the words as text (HyperZebra keeps a value it cannot
		 *  work out as the text it is) */
		static String constantValue(List<Tok> value) {
			if (value.size() == 1 && value.get(0).kind == 's') return quote(value.get(0).text);
			if (value.size() == 1 && value.get(0).kind == 'n' && value.get(0).text.matches("[0-9]{1,9}")) return value.get(0).text;
			if (value.size() == 2 && value.get(0).text.equals("-") && value.get(1).kind == 'n' && value.get(1).text.matches("[0-9]{1,9}"))
				return "-" + value.get(1).text;
			if (value.size() == 1 && value.get(0).kind == 'n') return quote(value.get(0).text);
			if (value.size() == 2 && value.get(0).text.equals("-") && value.get(1).kind == 'n') return quote("-" + value.get(1).text);
			StringBuilder s = new StringBuilder();
			for (Tok k : value) { if (s.length() > 0) s.append(' '); s.append(k.kind == 's' ? k.text : k.text); }
			if (value.size() == 1 && value.get(0).kind == 'w') {
				String w = value.get(0).lower;
				if (w.equals("true") || w.equals("false")) return w;
				if (w.equals("empty")) return "\"\"";
			}
			return quote(s.toString());
		}

		// ------------------------------------------------------------------------ a handler

		void handler(Line head) {
			String kind = head.first();
			Tok nameTok = head.toks.get(1);
			String name = nameTok.lower;
			int start = li;
			// its end
			int end = -1;
			for (int k = li + 1; k < lines.size(); k++) {
				Line l = lines.get(k);
				if (l.first().equals("end") && l.toks.size() >= 2 && l.toks.get(1).lower.equals(name)) { end = k; break; }
				if ((l.first().equals("on") || l.first().equals("function")) && l.toks.size() >= 2) break;
			}
			if (end < 0) {
				problem("unsupported", head.number, "\"" + kind + " " + nameTok.text + "\" has no \"end " + nameTok.text + "\"");
				li++;
				return;
			}
			String prefix = kind.equals("function") ? "fn_" : kind.equals("getprop") ? "getprop_" : kind.equals("setprop") ? "setprop_" : "on_";
			String fname = prefix + name;
			if (!identifier(name)) {
				problem("unsupported", head.number, "the handler name " + nameTok.text + " cannot be a GDScript name");
				li = end + 1;
				return;
			}
			if (!handlerNames.add(fname)) {
				problem("approximated", head.number, "a second handler " + nameTok.text + ": HyperZebra runs the first one only, so this one is left out");
				li = end + 1;
				return;
			}
			scope = new Scope();
			scope.name = name;
			scope.isFunction = kind.equals("function");
			scope.globals.addAll(scriptGlobals);
			// the parameters
			List<String> params = new ArrayList<>();
			for (Tok k : head.toks.subList(2, head.toks.size())) if (k.kind == 'w' && !k.text.equals(",")) params.add(k.text);
			StringBuilder body = new StringBuilder();
			declareNames(params, head.number, start + 1, end);
			li = start + 1;
			block(body, 1, end, Set.of());
			li = end + 1;
			function(fname, "HZMessage", head.number, params, body);
		}

		/** The names a handler or a dialogue has: its parameters, the script's own, those its lines put into */
		void declareNames(List<String> params, int head, int from, int to) {
			for (String q : params) declare(q, head);
			// the script's own variables and constants: the object's members, unless a parameter or a global has the name
			for (Map.Entry<String, String[]> e : scriptMembers.entrySet()) {
				String low = e.getKey();
				if (scope.locals.containsKey(low) || scope.globals.contains(low)) continue;
				scope.locals.put(low, e.getValue()[0]);
				scope.spelled.put(low, e.getValue()[1]);
				scope.declaredAt.put(low, 0);
				scope.members.add(low);
			}
			// the variables, as HyperCard finds them: from the line that puts into them on (§ variables by line)
			for (int k = from; k < to; k++) findDeclarations(lines.get(k));
			textsFrom(from, to);
		}

		/**
		 * do "put" && p && "into q" gives q its value in the interpreter alone, and no line of the handler puts into q: from such
		 * a line on (from the start of the outermost repeat it is in) a word that is no variable is what the interpreter's
		 * variables hold by that name, itself when they hold none. The same after a send of such a text, or of a built-in
		 * command's (send "put 7 into n" to …: it runs with the handler's variables when no handler takes it).
		 */
		void textsFrom(int from, int to) {
			int depth = 0, outer = 0;
			for (int k = from; k < to; k++) {
				Line l = lines.get(k);
				if (l.first().equals("repeat") && depth++ == 0) outer = l.number;
				if (l.first().equals("end") && l.toks.size() >= 2 && l.toks.get(1).is("repeat") && depth > 0) depth--;
				for (int i = 0; i + 1 < l.toks.size(); i++) {
					Tok w = l.toks.get(i);
					if (!w.is("do") && !w.is("send") || i > 0 && !l.toks.get(i - 1).is("then") && !l.toks.get(i - 1).is("else")) continue;
					Tok a = l.toks.get(i + 1);
					boolean fixed = a.kind == 's' && (i + 2 == l.toks.size() || l.toks.get(i + 2).is(w.is("do") ? "else" : "to"));
					if (fixed && w.is("do")) continue;
					if (fixed) {
						List<Tok> said = tokens(a.text);
						if (said.isEmpty() || !Set.of("put", "get", "add", "subtract", "multiply", "divide", "do", "read", "convert").contains(said.get(0).lower)) continue;
					}
					scope.textsFrom = depth > 0 ? outer : l.number;
					return;
				}
			}
		}

		/** Whether the interpreter's variables may hold more than the handler's own here (textsFrom) */
		boolean afterTexts() { return currentLine >= scope.textsFrom; }

		/** The variables a value or condition the interpreter reads sees: the handler's, and those only texts put into */
		String evalDict() {
			if (!afterTexts()) return localsDict();
			scope.interprets = true;
			return "_L.merged(" + localsDict() + ", true)";
		}

		/** Writes a handler's or a dialogue's function: its parameters, its variables, its lines */
		void function(String fname, String message, int head, List<String> params, StringBuilder body) {
			gd.append("\n\nfunc ").append(fname).append("(m: ").append(message).append(") -> Variant:  # hts:").append(head).append('\n');
			int pi = 0;
			for (String q : params) {
				gd.append("\tvar ").append(scope.locals.get(q.toLowerCase(Locale.ROOT))).append(": Variant = m.arg(").append(pi++).append(")\n");
			}
			// (it, never put into, is its name: HyperCard)
			if (scope.usesIt) gd.append("\tvar it: Variant = &\"it\"\n");
			// (the handler's variables for the lines the interpreter runs; merged before each, so a variable only such lines know
			// stays: do "put … into tV" and then do "set … to tV", as TTalk's one set of locals)
			if (scope.interprets) gd.append("\tvar _L: Dictionary = {}\n");
			for (Map.Entry<String, String> e : scope.locals.entrySet()) {
				if (params.stream().anyMatch(q -> q.equalsIgnoreCase(e.getKey()))) continue;
				if (scope.members.contains(e.getKey())) continue;
				// a variable not yet put into is its name, as in HyperCard; a StringName, so that put after/before starts it from
				// empty (HZ.place)
				gd.append("\tvar ").append(e.getValue()).append(": Variant = &").append(quote(scope.spelled.get(e.getKey()))).append('\n');
			}
			gd.append(body);
			gd.append("\treturn null\n");
			scope = null;
		}

		// ------------------------------------------------------------------------ dialogues (DIALOGUE-SPEC-ja.md §9)

		/** The dialogue being made: null in a handler */
		DialogueScript talk;
		/** The rows of the lines of it that are no HyperZebraTalk, by their Line; a line of talk's and a choose's step */
		final java.util.IdentityHashMap<Line, DialogueScript.Row> rowOf = new java.util.IdentityHashMap<>();
		int chooses = 0;
		/** How the first words of those lines are written here (no word of a script) */
		private static final String TALK = "\u0001";
		private static boolean isTalk(Line l) { return l.first().startsWith(TALK); }

		/** Each dialogue as a function that waits in its lines (hz_dialogue.gd), and the table of their names; how many lines they have */
		int dialogues() {
			int count = 0;
			LinkedHashMap<String, String> names = new LinkedHashMap<>();
			for (DialogueScript d : dialogues) {
				for (DialogueScript.Row r : d.rows) if (r.kind != DialogueScript.Kind.BLANK && r.kind != DialogueScript.Kind.COMMENT && r.kind != DialogueScript.Kind.RUN_MORE) count++;
				if (d.name.isEmpty()) { problem("unsupported", d.first + 1, "a dialogue without a name"); continue; }
				if (names.keySet().stream().anyMatch(n -> n.equalsIgnoreCase(d.name))) {
					problem("approximated", d.first + 1, "a second dialogue \"" + d.name + "\": HyperZebra plays the first one only, so this one is left out");
					continue;
				}
				String id = "dialogue_" + d.name.replaceAll("[^\\p{L}\\p{N}_]+", "_"), base = id;
				for (int k = 2; names.containsValue(id); k++) id = base + "_" + k;
				names.put(d.name, id);
			}
			if (names.isEmpty()) return count;
			gd.append("\n# Its dialogues and the functions that play them (HZDialogue)\nconst _HZ_DIALOGUES := {");
			boolean first = true;
			for (Map.Entry<String, String> e : names.entrySet()) {
				gd.append(first ? "" : ", ").append(quote(e.getKey())).append(": &\"").append(e.getValue()).append('"');
				first = false;
			}
			gd.append("}\n");
			for (DialogueScript d : dialogues) if (names.containsKey(d.name)) dialogue(d, names.remove(d.name));
			return count;
		}

		void dialogue(DialogueScript d, String fname) {
			List<DialogueScript.Step> steps = d.steps();
			scope = new Scope();
			scope.name = "dialogue";
			scope.globals.addAll(scriptGlobals);
			List<String> params = List.of(d.parameters);
			StringBuilder body = new StringBuilder();
			List<Line> outside = lines;
			talk = d;
			try {
				if (!d.problems.isEmpty()) {
					// (HyperZebra starts none of it either)
					DialogueScript.Problem q = d.problems.get(0);
					problem("unsupported", q.line() + 1, q.error().getMessage());
					tabs(body, 1).append("HZ.unsupported(m, ").append(quote("dialogue \"" + d.name + "\"")).append(", ").append(q.line() + 1).append(")\n");
					tabs(body, 1).append("m.stopped = true\n");
					function(fname, "HZDialogue.Talk", d.first + 1, List.of(), body);
					return;
				}
				lines = new ArrayList<>();
				for (DialogueScript.Row r : d.rows) {
					switch (r.kind) {
						case BLANK: case COMMENT: case RUN_MORE: case MORE: break;
						case RUN:
							for (Line l : lines(r.code)) lines.add(new Line(r.line + 1, l.text, l.toks));
							break;
						default: {
							Line l = new Line(r.line + 1, "", List.of(new Tok(TALK + r.kind, 'o')));
							lines.add(l);
							rowOf.put(l, r);
						}
					}
				}
				declareNames(params, d.first + 1, 0, lines.size());
				int at = li;
				li = 0;
				block(body, 1, lines.size(), Set.of());
				li = at;
				function(fname, "HZDialogue.Talk", d.first + 1, params, body);
			} finally { talk = null; lines = outside; rowOf.clear(); }
		}

		/** A line of a dialogue that is no HyperZebraTalk */
		void talkLine(StringBuilder b, int indent, int end) {
			Line l = lines.get(li++);
			DialogueScript.Row r = rowOf.get(l);
			currentLine = l.number;
			switch (r.kind) {
				case SAY: say(b, indent, r); break;
				case CHOOSE: choose(b, indent, end, r); break;
				case JUMP: {
					List<String> with = List.of();
					if (!r.with.isEmpty()) try { t = tokens(r.with); p = 0; with = arguments(); end(); }
					catch (Unsupported | RuntimeException e) { unsupported(b, indent, new Line(l.number, "=> " + r.code + " with " + r.with, l.toks), why(e)); return; }
					emit(b, indent, "return m.jump(" + quote(r.code) + (with.isEmpty() ? "" : ", [" + String.join(", ", with) + "]") + ")");
					break;
				}
				default: break;
			}
		}

		/** A line of talk: say, or when its choices come as it is out, ask; with a voice, its parts one after another */
		void say(StringBuilder b, int indent, DialogueScript.Row r) {
			List<DialogueScript.Step> steps = talk.steps();
			int k = 0;
			while (k < steps.size() && !(steps.get(k).op == DialogueScript.Op.SAY && steps.get(k).row == r)) k++;
			if (k == steps.size()) return;
			DialogueScript.Words words = steps.get(k++).words;
			for (int guard = steps.size(); guard > 0 && k < steps.size() && steps.get(k).op == DialogueScript.Op.GO; guard--) k = steps.get(k).to;
			boolean asks = k < steps.size() && steps.get(k).op == DialogueScript.Op.CHOOSE;
			indent = onlyWhen(b, indent, r);
			String who = "\"\"";
			if (r.name != null) who = r.name.expressions.isEmpty() ? quote(text(r.name)) : "[" + quote(text(r.name)) + ", " + values(r.name) + "]";
			String said = "(" + who + ", " + quote(r.face) + ", " + quote(text(words)) + (words.expressions.isEmpty() ? "" : ", [" + values(words) + "]") + ")";
			if (r.voice == null) emit(b, indent, "await m." + (asks ? "ask" : "say") + said);
			else {
				emit(b, indent, "await m.show" + said);
				emit(b, indent, "if m.speaks():");
				emit(b, indent + 1, "m.voice(" + talkValue(r.voice) + ")");
				emit(b, indent, "await m." + (asks ? "out()" : "read()"));
			}
			checkStop(b, indent);
		}

		/** if <its [if …]> and not had yet ([once]): the indent of what comes then */
		int onlyWhen(StringBuilder b, int indent, DialogueScript.Row r) {
			String c = r.condition == null ? "" : talkCondition(r.condition);
			if (r.once) c += (c.isEmpty() ? "" : " and ") + "m.once(\"" + DialogueScript.print(talk.mark(r)) + "\")";
			if (c.isEmpty()) return indent;
			emit(b, indent, "if " + c + ":");
			return indent + 1;
		}

		/** choose … end choose: the choices that come, the one taken (its number here), and what each one does */
		void choose(StringBuilder b, int indent, int end, DialogueScript.Row r) {
			DialogueScript.Step s = null;
			for (DialogueScript.Step x : talk.steps()) if (x.op == DialogueScript.Op.CHOOSE && x.line == r.line) s = x;
			String taken = "_choice" + (++chooses);
			// (when each has its condition there may be none: then they are looked at again as the player goes on from the line)
			boolean again = s.choices.stream().allMatch(c -> c.row.condition != null || c.row.once);
			if (again) emit(b, indent, "var " + taken + " := -1");
			int in = indent;
			if (again) emit(b, in++, "while " + taken + " < 0:");
			emit(b, in, "m.choices()");
			int number = 0;
			for (DialogueScript.Choice c : s.choices) {
				DialogueScript.Row o = c.row;
				currentLine = o.line + 1;
				int at = onlyWhen(b, in, o);
				String more = "";
				if (o.cancel) more = ", true";
				if (o.cancel || !o.text.expressions.isEmpty()) more = ", [" + values(o.text) + "]" + more;
				if (o.enabled != null || !more.isEmpty()) more = ", " + (o.enabled == null ? "true" : talkCondition(o.enabled)) + more;
				emit(b, at, "m.option(" + (++number) + ", " + quote(text(o.text)) + more + ")");
			}
			currentLine = r.line + 1;
			emit(b, in, (again ? "" : "var ") + taken + (again ? "" : ": int") + " = await m.choose()");
			checkStop(b, indent);
			number = 0;
			Set<String> stops = Set.of(TALK + "option", TALK + "end_choose");
			while (li < end) {
				Line l = lines.get(li++);
				if (!l.first().equals(TALK + "option")) break; // (end choose)
				currentLine = l.number;
				emit(b, indent, (number == 0 ? "if " : "elif ") + taken + " == " + (++number) + ":");
				int before = b.length();
				block(b, indent + 1, end, stops);
				if (b.length() == before) tabs(b, indent + 1).append("pass\n");
			}
		}

		/** A text of a dialogue as the runtime reads it (HZDialogue.pieces): {1}, {2} … for its values, {{ for a { */
		static String text(DialogueScript.Words w) {
			StringBuilder b = new StringBuilder(w.pieces.get(0).replace("{", "{{"));
			for (int i = 1; i < w.pieces.size(); i++) b.append('{').append(i).append('}').append(w.pieces.get(i).replace("{", "{{"));
			return b.toString();
		}

		String values(DialogueScript.Words w) {
			List<String> all = new ArrayList<>();
			for (String e : w.expressions) all.add(talkValue(e));
			return String.join(", ", all);
		}

		/** A value written in a dialogue's talk */
		String talkValue(String src) {
			List<Tok> toks = tokens(src);
			Line l = new Line(currentLine, src, toks);
			notInGodotYet(l, toks, 0);
			int pre = pendingPre.size();
			try {
				t = toks; p = 0;
				Ex e = expression();
				if (p < t.size()) throw new Unsupported("cannot read the value: " + src);
				return e.code;
			} catch (Unsupported | RuntimeException e) {
				pendingPre.subList(pre, pendingPre.size()).clear();
				if (!toldUnsupported(currentLine)) problem("interpreted", currentLine, "a value the interpreter reads");
				scope.usesIt = true;
				return "await HZ.eval(m, " + quote(src) + ", " + evalDict() + globalsArg() + ")";
			}
		}

		String talkCondition(String src) {
			List<Tok> toks = tokens(src);
			notInGodotYet(new Line(currentLine, src, toks), toks, 0);
			int pre = pendingPre.size();
			try {
				t = toks; p = 0;
				Ex e = expression();
				if (p < t.size()) throw new Unsupported("cannot read the condition: " + src);
				return truth(e);
			} catch (Unsupported | RuntimeException e) {
				pendingPre.subList(pre, pendingPre.size()).clear();
				return interpretedCondition(toks, 0, toks.size(), currentLine);
			}
		}

		/** start dialogue name [with values] [in panel name], advance dialogue [with choice …], stop dialogue (p: after "dialogue") */
		void dialogueCommand(StringBuilder b, int indent, String what) throws Unsupported {
			if (what.equals("stop")) { end(); emit(b, indent, "HZ.dialogue.stop()"); return; }
			if (what.equals("advance")) {
				String choice = "";
				if (p < t.size()) { expect("with"); expect("choice"); choice = ", " + expression().code; }
				end();
				emit(b, indent, "await HZ.dialogue.advance(m" + choice + ")");
				checkStop(b, indent);
				return;
			}
			int in = -1, with = -1, depth = 0;
			for (int k = p; k < t.size(); k++) {
				Tok x = t.get(k);
				if (x.kind == 'o' && x.text.equals("(")) depth++;
				else if (x.kind == 'o' && x.text.equals(")")) depth--;
				else if (depth != 0) continue;
				else if (x.is("with") && with < 0 && in < 0) with = k;
				else if (x.is("in") && k + 2 < t.size() && t.get(k + 1).is("panel")) in = k;
				else if (x.is("in") && k + 2 < t.size() && (t.get(k + 1).is("field") || t.get(k + 1).is("fld") || t.get(k + 2).is("field") || t.get(k + 2).is("fld")))
					throw new Unsupported("a dialogue in a field");
			}
			List<Tok> all = t;
			int to = in >= 0 ? in : all.size();
			t = all.subList(0, with >= 0 ? with : to);
			String code = expression().code;
			end();
			List<String> values = List.of();
			if (with >= 0) { t = all.subList(0, to); p = with + 1; values = arguments(); end(); if (values.isEmpty()) throw new Unsupported("start dialogue with no values"); }
			t = all;
			String panel = "";
			if (in >= 0) { p = in + 2; panel = ", " + expression().code; end(); }
			p = all.size();
			String with_ = values.isEmpty() && panel.isEmpty() ? "" : ", [" + String.join(", ", values) + "]";
			// (in a dialogue: the one that follows, in the same window)
			if (talk != null) { emit(b, indent, "return m.jump(" + code + with_ + panel + ")"); return; }
			emit(b, indent, "HZ.dialogue.start(m, " + code + with_ + panel + ")");
			checkStop(b, indent);
		}

		/** The names a line puts into (put into, get, repeat with, add to…), declared from that line on */
		void findDeclarations(Line l) {
			List<Tok> k = l.toks;
			if ((l.first().equals("local") || l.first().equals("constant")) && k.size() >= 2) {
				// (local a, b = 1 in a handler: its own variables from here on, also when the script has one of the name)
				for (List<Tok> part : declarationParts(k, 1)) {
					Tok v = part.get(0);
					if (v.kind != 'w') continue;
					String low = v.lower;
					if (scope.members.remove(low)) { scope.locals.remove(low); scope.spelled.remove(low); scope.declaredAt.remove(low); }
					scope.globals.remove(low);
					declare(v.text, l.number);
				}
				return;
			}
			for (int i = 0; i < k.size(); i++) {
				Tok w = k.get(i);
				if (w.kind != 'w') continue;
				String lw = w.lower;
				if ((lw.equals("into") || lw.equals("after") || lw.equals("before") || lw.equals("to") || lw.equals("from")) && i + 1 < k.size()) {
					// put … into x / add … to x / subtract … from x (not "to" of go/set/send)
					if (lw.equals("to") && !lineHas(k, "add")) continue;
					if (lw.equals("from") && !lineHas(k, "subtract")) continue;
					if ((lw.equals("into") || lw.equals("after") || lw.equals("before")) && !lineHas(k, "put")) continue;
					// put … into line 2 of x: x is put into
					int j = i + 1;
					while (j < k.size() && (CHUNKS.contains(k.get(j).lower) || ORDINALS.contains(k.get(j).lower) || k.get(j).is("the") || k.get(j).is("last") || k.get(j).is("middle") || k.get(j).is("any"))) {
						int of = find(k, j, "of");
						if (of < 0) { j = k.size(); break; }
						j = of + 1;
					}
					if (j >= k.size()) continue;
					Tok v = k.get(j);
					if (v.kind == 'w' && simpleName(v, k, j)) declare(v.text, l.number);
				} else if ((lw.equals("multiply") || lw.equals("divide")) && i + 1 < k.size()) {
					Tok v = k.get(i + 1);
					if (v.kind == 'w' && simpleName(v, k, i + 1)) declare(v.text, l.number);
				} else if (lw.equals("with") && i > 0 && k.get(i - 1).is("repeat") && i + 1 < k.size()) {
					declare(k.get(i + 1).text, l.number);
				} else if (lw.equals("each") && i + 2 < k.size() && i > 0 && k.get(i - 1).is("for")) {
					declare(k.get(i + 2).text, l.number);
				} else if (lw.equals("global")) {
					for (int j = i + 1; j < k.size(); j++) if (k.get(j).kind == 'w') scope.globals.add(k.get(j).lower);
					break;
				}
			}
		}

		boolean lineHas(List<Tok> k, String w) { for (Tok x : k) if (x.is(w)) return true; return false; }

		/** v (at i) is a variable's name: not an object, chunk or the message box, not followed by "of" */
		boolean simpleName(Tok v, List<Tok> k, int i) {
			if (CHUNKS.contains(v.lower) || ORDINALS.contains(v.lower) || isObjectWord(v.lower) || v.is("it") || v.is("the")
				|| v.is("msg") || v.is("message") || v.is("me") || v.is("last") || v.is("middle") || v.is("any")) return false;
			if (i + 1 < k.size() && (k.get(i + 1).is("of") || k.get(i + 1).text.equals("["))) return false;
			return true;
		}

		void declare(String name, int line) {
			String low = name.toLowerCase(Locale.ROOT);
			if (scope.globals.contains(low) || scope.locals.containsKey(low)) return;
			String id = gdName(name);
			scope.locals.put(low, id);
			scope.spelled.put(low, name);
			scope.declaredAt.put(low, line);
		}

		String gdName(String name) {
			String id = identifier(name) && !RESERVED.contains(name) && !name.startsWith("_") ? name : "v_" + name.replaceAll("[^\\p{L}\\p{N}_]", "_");
			String base = id;
			for (int k = 2; scope.locals.containsValue(id) || id.equals("it") || id.equals("m"); k++) id = base + "_" + k;
			return id;
		}

		/** Is a variable at this line (HyperCard: declared on this line or above, or a global) */
		String variable(String lower) {
			if (scope.globals.contains(lower)) return null;
			String id = scope.locals.get(lower);
			if (id == null) return null;
			Integer at = scope.declaredAt.get(lower);
			return at != null && at <= currentLine ? id : null;
		}

		// ------------------------------------------------------------------------ statements

		/** Lines from li up to (not with) the line end or a line starting with one of stops */
		void block(StringBuilder b, int indent, int end, Set<String> stops) {
			while (li < end) {
				Line l = lines.get(li);
				if (stops.contains(l.first()) || l.first().equals("end") && l.toks.size() >= 2 && stops.contains("end " + l.toks.get(1).lower)) return;
				int last = l.toks.size() - 1;
				if (stops.contains("else") && last > 0 && l.toks.get(last).is("else") && !l.first().equals("if") && !l.first().equals("else")
						&& !l.first().equals("repeat")) {
					// a statement with else at its end (umich RefStack: put 220 into vertpos else): the else begins after it
					li++;
					simple(b, indent, l, l.toks.subList(0, last), 0);
					pendingElse = true;
					return;
				}
				statementLine(b, indent, end);
			}
		}

		/** block stopped at a statement that ended with else: the else part is the lines after it */
		boolean pendingElse = false;

		/** The statement at li (an if or repeat takes the lines it holds) */
		void statementLine(StringBuilder b, int indent, int end) {
			Line l = lines.get(li);
			String f = l.first();
			if (isTalk(l)) { talkLine(b, indent, end); return; }
			// (the condition of an if or repeat: its words not in Godot yet, as a statement's)
			if (f.equals("if") || f.equals("repeat")) notInGodotYet(l, l.toks, 1);
			if (f.equals("if")) { ifStatement(b, indent, end); return; }
			if (f.equals("repeat")) { repeatStatement(b, indent, end); return; }
			if (f.equals("switch") || f.equals("try") && l.toks.size() == 1) { structureToInterpreter(b, indent, end, f); return; }
			li++;
			simple(b, indent, l, l.toks, 0);
		}

		/** OpenXTalk's switch … end switch and try … end try: the whole of it goes to the interpreter (§7.6), which runs a case
		 *  on into the next one up to break, and a try's catch and finally parts */
		void structureToInterpreter(StringBuilder b, int indent, int end, String kind) {
			Line l = lines.get(li);
			StringBuilder src = new StringBuilder();
			int depth = 0, k = li;
			boolean closed = false;
			for (; k < end; k++) {
				Line x = lines.get(k);
				src.append(x.text).append('\n');
				if (k > li && x.first().equals(kind) && (!kind.equals("try") || x.toks.size() == 1)) depth++;
				if (x.first().equals("end") && x.toks.size() > 1 && x.toks.get(1).is(kind)) {
					if (depth == 0) { closed = true; break; }
					depth--;
				}
			}
			if (!closed) {
				problem("unsupported", l.number, kind + " without end " + kind);
				li++;
				return;
			}
			li = k + 1;
			currentLine = l.number;
			interpretedBlock(b, indent, l, src.toString(), kind.equals("switch") ? "a switch (the interpreter runs it)" : "a try (the interpreter runs it)",
				lines.get(k).number);
		}

		/** One statement of toks[from…] (a line, or the part after then/else) */
		void simple(StringBuilder b, int indent, Line l, List<Tok> toks, int from) {
			currentLine = l.number;
			missingFunction = null;
			notInGodotYet(l, toks, from);
			StringBuilder s = new StringBuilder();
			try {
				t = toks; p = from;
				command(s, indent, l);
				Tok c = from < toks.size() ? toks.get(from) : null;
				if (c != null && c.kind == 'w' && caught.contains(c.lower) && s.length() > 0 && !s.toString().trim().startsWith("await HZ.command(")) {
					// (a handler of the stack may take this command first: on go, on answer… HZ.caught sends it up the path)
					StringBuilder src = new StringBuilder();
					for (int i = from; i < toks.size(); i++) { if (src.length() > 0) src.append(' '); src.append(toks.get(i)); }
					if (toks == l.toks && c.pos >= 0 && c.pos < l.text.length() && !l.text.contains("\n"))
						src = new StringBuilder(l.text.substring(c.pos).trim());
					emit(b, indent, "if not HZ.catches(m, &\"" + c.lower + "\") or not await HZ.caught(m, " + quote(src.toString()) + ", "
						+ evalDict() + globalsArg() + "):");
					for (String line : s.toString().split("\n", -1)) {
						if (line.isEmpty()) continue;
						b.append('\t').append(line).append('\n');
					}
					emit(b, indent + 1, "HZ.end_replay()");
					checkStop(b, indent);
					return;
				}
				b.append(s);
			} catch (Unsupported | RuntimeException e) {
				interpreted(b, indent, l, toks, from, why(e));
			}
		}

		/** Commands the runtime's interpreter reads but does not do yet (hz_talk.gd BUILTIN_WORDS that reach
		 *  hz.builtin_command): a handler stops there in Godot ("Not in Godot yet") */
		/** What the runtime's create makes (besides a menu) */
		static final Set<String> CREATED_IN_GODOT = Set.of("emitter2d", "model3d", "camera3d", "light3d", "emitter3d", "node3d",
			"template3d", "scene3d", "button", "btn", "field", "fld", "shape", "graphic", "folder", "directory",
			"sprite", "template2d", "tileset2d", "tilelayer2d", "picturelayer2d");

		static final Set<String> RUNTIME_REFUSES = Set.of("dial", "print", "open", "save", "edit", "help", "import", "export",
			"speak", "debug", "picture", "palette", "move");

		/** A function the statement calls that the runtime does not have (§7.7 未対応), as written; null: none */
		String missingFunction;

		/** The commands the script's own handlers are for (on/command names, lower case) */
		final Set<String> ownHandlers = new HashSet<>();

		/**
		 * Why the runtime refuses the statement at {@code from} (§7.7 未対応), or null when it does it or may: open (but open
		 * file), print, picture, palette, read (but read from file), close (but close window, close file), post … to URL, start/stop (but
		 * using stack, emitter2D, emitter3D, dialogue, stop walk3D, stop animation, stop tween, stop shaking), create (but CREATED_IN_GODOT),
		 * reset (but menubar, printing, paint). A command HyperZebra sends as a message first, that the stack has a handler
		 * for, is the handler's (HZ.caught).
		 */
		String refusedByRuntime(List<Tok> toks, int from) {
			Tok c = toks.get(from);
			if (c.kind != 'w') return null;
			String w = c.lower, next = from + 1 < toks.size() ? toks.get(from + 1).lower : "";
			// (only the commands HyperZebra sends as messages first reach a handler: BuiltinCommandMessage.NAMES)
			if (MESSAGE_COMMANDS.contains(w) && (caught.contains(w) || ownHandlers.contains(w))) return null;
			boolean refused;
			switch (w) {
				case "close": refused = !next.equals("window") && !next.equals("file") && !((next.equals("card") || next.equals("cd")) && from + 2 < toks.size() && toks.get(from + 2).is("window")); break;
				case "open": refused = !next.equals("file"); break;
				case "read": refused = !next.equals("from"); break;
				// (post … to URL …; another post is a handler's of the stack)
				case "post":
					refused = false;
					for (int k = from + 1; k + 1 < toks.size(); k++) if (toks.get(k).is("to") && toks.get(k + 1).is("url")) refused = true;
					break;
				// (start using stack; start emitter2D "Rain", stop card emitter2D 2: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.2)
				// (start/stop emitter3D "Fire", stop walk3D model3D …, stop animation of model3D …: the runtime's 3D)
				case "start": case "stop": {
					String after = Set.of("card", "cd", "background", "bkgnd", "bg").contains(next) && from + 2 < toks.size() ? toks.get(from + 2).lower : next;
					refused = !next.equals("using") && !next.equals("dialogue") && !after.equals("emitter2d") && !after.equals("emitter3d")
						&& !(w.equals("stop") && (next.equals("walk3d") || next.equals("animation") || next.equals("tween") || next.equals("tweens") || next.equals("walk2d") || next.equals("shaking")));
					break;
				}
				// (create menu; create [card | bkgnd] sprite, template2D, tileset2D, tileLayer2D, pictureLayer2D, emitter2D …, model3D, camera3D, light3D, emitter3D, node3D, template3D, scene3D; button, field; OpenXTalk's shape | graphic)
				case "create": {
					String after = Set.of("card", "cd", "background", "bkgnd", "bg").contains(next) && from + 2 < toks.size() ? toks.get(from + 2).lower : next;
					refused = !next.equals("menu") && !CREATED_IN_GODOT.contains(after);
					break;
				}
				case "reset": refused = !Set.of("menubar", "printing", "paint").contains(next); break;
				// (save game; save [this] stack: the runtime writes the player's changes, HZChanges; save stack as … is a copy)
				case "save": {
					int k = from + 1 + (next.equals("this") ? 1 : 0);
					refused = !(k < toks.size() && (toks.get(k).is("stack") || k == from + 1 && toks.get(k).is("game")) && k + 1 == toks.size());
					break;
				}
				default: refused = RUNTIME_REFUSES.contains(w);
			}
			return refused ? c.text + (next.isEmpty() ? "" : " " + toks.get(from + 1)) + " does not run in Godot yet" : null;
		}

		/** HyperZebra's own tween (TWEEN-SPEC-ja.md §3): tween the … of …, tween <name> from … in … - not a handler of that
		 *  name the stack has, with its values apart by commas (tween is in no list of words here for that) */
		static boolean tweenWords(List<Tok> toks, int from) {
			if (from + 1 >= toks.size()) return false;
			if (toks.get(from + 1).is("the")) return true;
			boolean start = false;
			for (int k = from + 2; k < toks.size(); k++) {
				if (toks.get(k).text.equals(",") && !start) return false;
				if (toks.get(k).is("from")) start = true;
				else if (start && toks.get(k).is("in")) return true;
			}
			return false;
		}

		boolean toldUnsupported(int line) {
			for (Problem q : out.problems) if (q.line == line && q.kind.equals("unsupported")) return true;
			return false;
		}

		/** Reports the words of the statement the Godot runtime does not have yet (NOT_IN_GODOT_YET): the line still goes on
		 *  as it is made (the runtime's error tells the player too) */
		void notInGodotYet(Line l, List<Tok> toks, int from) {
			for (int i = from; i < toks.size(); i++) {
				Tok w = toks.get(i);
				if (w.kind != 'w') continue;
				String feature = NOT_IN_GODOT_YET.get(w.lower);
				if (feature == null && i > from && (toks.get(i - 1).is("the") || toks.get(i - 1).is("set"))) {
					feature = PROPS_NOT_IN_GODOT_YET.get(w.lower);
					// (the physics of a 3D node is in the runtime (HZPhysics3D): told only of an object that is no 3D node, "me"
					// and no object at all in a script that is no 3D node's; one in a variable the runtime tells when it is a sprite)
					if ("the 2D physics".equals(feature) && NODE3D_PROPS.contains(w.lower) && !physics2DObject(toks, i + 1, !"HZNode3D".equals(base)))
						feature = null;
				}
				if (feature != null) problem("unsupported", l.number, w.text + ": " + feature + " is not in the Godot runtime yet");
			}
		}

		/** Whether "of …" after a property names an object of the 2D physics: a sprite or a part, not a 3D node or a variable;
		 *  "me" or no "of" (the object whose script it is) when meIs2D */
		static boolean physics2DObject(List<Tok> toks, int at, boolean meIs2D) {
			if (at >= toks.size() || !toks.get(at).is("of")) return meIs2D;
			for (int k = at + 1; k < toks.size(); k++) {
				Tok t = toks.get(k);
				if (t.kind != 'w') continue;
				if (t.is("to") || t.is("into") || t.is("then") || t.is("is") || t.is("and") || t.is("or")) break;
				if (NODE3D_WORDS.contains(t.lower)) return false;
				if (Set.of("sprite", "sprites", "template2d", "button", "btn", "field", "fld", "part", "shape").contains(t.lower)) return true;
				if (t.is("me")) return meIs2D;
			}
			return false;
		}

		/** Lines that are not statements of their own: the interpreter does not take them (if, repeat, handlers) */
		static final Set<String> NOT_INTERPRETED = Set.of("if", "else", "end", "then", "repeat", "on", "function", "getprop",
			"setprop", "exit", "pass", "next", "return");

		/**
		 * A statement HyperZebra did not make into GDScript, run by the runtime's interpreter (§7.6): the handler's variables
		 * go to it in a Dictionary by their lower-case names and are taken back after it.
		 */
		void interpreted(StringBuilder b, int indent, Line l, List<Tok> toks, int from, String why) {
			pendingPre.clear();
			if (from >= toks.size() || NOT_INTERPRETED.contains(toks.get(from).lower)) { unsupported(b, indent, l, why); return; }
			String refused = refusedByRuntime(toks, from);
			// (a function of a feature not in Godot yet is told with its feature, as notInGodotYet tells it)
			String feature = missingFunction == null ? null : NOT_IN_GODOT_YET.get(missingFunction.toLowerCase(Locale.ROOT));
			if (feature != null) problem("unsupported", l.number, missingFunction + ": " + feature + " is not in the Godot runtime yet");
			else if (refused == null && missingFunction != null) refused = "the function " + missingFunction + " is not in Godot yet";
			// (still run by the interpreter: a handler of the stack may take the command first, and the error is the runtime's;
			// a line told as not running is not told as interpreted too)
			if (refused != null) problem("unsupported", l.number, refused);
			else if (!toldUnsupported(l.number)) problem("interpreted", l.number, why);
			scope.usesIt = true;
			scope.interprets = true;
			// (sort v, sort lines of v: the variable is one of the handler's from here on, empty when it was never put into)
			if (toks.get(from).is("sort")) {
				int i = from + 1;
				while (i < toks.size() && (chunkName(toks.get(i).lower) != null || toks.get(i).is("of") || toks.get(i).is("the")
						|| Set.of("lines", "items", "words", "chars", "characters").contains(toks.get(i).lower))) i++;
				if (i < toks.size() && toks.get(i).kind == 'w' && !isObjectWord(toks.get(i).lower) && !toks.get(i).is("it")
						&& !toks.get(i).is("msg") && !toks.get(i).is("cards") && !toks.get(i).is("card") && !toks.get(i).is("this")
						&& (i + 1 == toks.size() || Set.of("by", "ascending", "descending", "text", "numeric", "international",
							"datetime").contains(toks.get(i + 1).lower)))
					declare(toks.get(i).text, l.number);
			}
			// (matchText(t, p, v1, …): its variables too)
			for (Tok v : regexVariables(toks, from, toks.size())) declare(v.text, l.number);
			// (a variable the line puts into is one of the handler's from here on: pop card into pc, read … into v)
			for (int i = from; i + 1 < toks.size(); i++) {
				Tok w = toks.get(i), v = toks.get(i + 1);
				// (put x into card field, with no name: the variable "field")
				if (w.kind == 'w' && (w.is("into") || w.is("after") || w.is("before")) && i + 3 == toks.size()
						&& (v.is("card") || v.is("cd") || v.is("background") || v.is("bkgnd") || v.is("bg"))
						&& (toks.get(i + 2).is("field") || toks.get(i + 2).is("fld") || toks.get(i + 2).is("button") || toks.get(i + 2).is("btn"))) {
					declare(toks.get(i + 2).text, l.number);
					continue;
				}
				if (w.kind != 'w' || !(w.is("into") || w.is("after") || w.is("before")) || v.kind != 'w') continue;
				// (put 2 into card, into cd, into button: a variable by that name, HyperCard J-2.3)
				if (i + 2 == toks.size() && (BARE_LITERALS.contains(v.lower) || BARE_PART_WORDS.contains(v.lower) || chunkName(v.lower) != null)) { declare(v.text, l.number); continue; }
				if (i + 2 < toks.size() && !toks.get(i + 2).is("with")) continue;
				if (v.is("it") || v.is("msg") || v.is("message") || v.is("me") || isObjectWord(v.lower) || chunkName(v.lower) != null
					|| v.is("the") || v.is("selection") || v.is("empty") || v.is("menu") || v.is("menuitem")) continue;
				declare(v.text, l.number);
			}
			StringBuilder src = new StringBuilder();
			for (int i = from; i < toks.size(); i++) { if (src.length() > 0) src.append(' '); src.append(toks.get(i)); }
			// (the line as written when its tokens are the line's own: with menuMsg takes some of it as it is)
			if (toks == l.toks && toks.get(from).pos >= 0 && toks.get(from).pos < l.text.length() && !l.text.contains("\n"))
				src = new StringBuilder(l.text.substring(toks.get(from).pos).trim());
			emit(b, indent, "_L.merge(" + localsDict() + ", true)");
			emit(b, indent, "await HZ.run(m, " + quote(src.toString()) + ", _L" + globalsArg() + ")");
			for (Map.Entry<String, String> e : writtenBack(toks.get(from).is("do")).entrySet())
				tabs(b, indent).append(e.getValue()).append(" = _L.get(").append(quote(e.getKey())).append(", ").append(e.getValue()).append(")\n");
			tabs(b, indent).append("it = _L.get(\"it\", it)\n");
			checkStop(b, indent);
		}

		/** The variables a line can see (declared on it or above), lower-case name → GDScript name */
		LinkedHashMap<String, String> visibleLocals() {
			LinkedHashMap<String, String> out = new LinkedHashMap<>();
			for (Map.Entry<String, String> e : scope.locals.entrySet()) {
				if (scope.members.contains(e.getKey())) continue; // (the script's own: the interpreter reaches them on the object)
				Integer at = scope.declaredAt.get(e.getKey());
				if (at == null || at <= currentLine) out.put(e.getKey(), e.getValue());
			}
			return out;
		}

		/**
		 * The variables an interpreted line gives back to the handler: those it can see (visibleLocals); after a do, or a
		 * message sent as text (a built-in command no handler takes runs with the handler's variables), any of the handler's,
		 * as the text may put into one the handler names only further down (do "put the x of this stack into v": v from here on)
		 */
		LinkedHashMap<String, String> writtenBack(boolean any) {
			if (!any) return visibleLocals();
			LinkedHashMap<String, String> out = new LinkedHashMap<>();
			for (Map.Entry<String, String> e : scope.locals.entrySet())
				if (!scope.members.contains(e.getKey())) out.put(e.getKey(), e.getValue());
			return out;
		}

		String localsDict() {
			StringBuilder d = new StringBuilder("{");
			for (Map.Entry<String, String> e : visibleLocals().entrySet()) {
				if (d.length() > 1) d.append(", ");
				d.append(quote(e.getKey())).append(": ").append(e.getValue());
			}
			if (scope.usesIt) { if (d.length() > 1) d.append(", "); d.append("\"it\": it"); }
			if (!scope.members.isEmpty()) { if (d.length() > 1) d.append(", "); d.append("\"@me\": self, \"@members\": _HZ_MEMBERS"); }
			return d.append('}').toString();
		}

		String globalsArg() {
			if (scope.globals.isEmpty()) return "";
			List<String> g = new ArrayList<>(scope.globals);
			Collections.sort(g);
			StringBuilder a = new StringBuilder(", [");
			for (int i = 0; i < g.size(); i++) { if (i > 0) a.append(", "); a.append(quote(g.get(i))); }
			return a.append(']').toString();
		}

		/** A condition HyperZebra did not make into GDScript: the interpreter's value of it */
		String interpretedCondition(List<Tok> toks, int from, int to, int line) {
			problem("interpreted", line, "a condition the interpreter reads");
			scope.usesIt = true;
			StringBuilder src = new StringBuilder();
			for (int i = from; i < to; i++) { if (src.length() > 0) src.append(' '); src.append(toks.get(i)); }
			List<Tok> into = regexVariables(toks, from, to);
			if (!into.isEmpty()) {
				// if matchText(x, p, v) then: the interpreter's answer and the variables it put into, before the if (pendingPre)
				for (Tok v : into) declare(v.text, line);
				String c = "_c" + (++conditions);
				pendingPre.add("_L.merge(" + localsDict() + ", true)");
				pendingPre.add("var " + c + ": bool = HZ.truth(m, await HZ.eval(m, " + quote(src.toString()) + ", _L" + globalsArg() + "))");
				for (Map.Entry<String, String> e : visibleLocals().entrySet())
					pendingPre.add(e.getValue() + " = _L.get(" + quote(e.getKey()) + ", " + e.getValue() + ")");
				pendingPre.add("it = _L.get(\"it\", it)");
				pendingPre.add("if m.stopped: return HZ.STOP");
				scope.interprets = true;
				return c;
			}
			return "HZ.truth(m, await HZ.eval(m, " + quote(src.toString()) + ", " + evalDict() + globalsArg() + "))";
		}

		/** Conditions worked out before their if (interpretedCondition): their names */
		int conditions = 0;

		/**
		 * The variables matchText / matchChunk / binaryDecode calls between from and to put into (their arguments after the second that are
		 * one name: HyperZebra's TTalk.regexCall), unless the script has a function of that name
		 */
		List<Tok> regexVariables(List<Tok> toks, int from, int to) {
			List<Tok> out = new ArrayList<>();
			for (int i = from; i + 1 < to; i++) {
				Tok k = toks.get(i);
				if (k.kind != 'w' || !INTO_VARIABLES.contains(k.lower) || ownFunctions.contains(k.lower) || !toks.get(i + 1).text.equals("(")) continue;
				int depth = 0, arg = 0, argStart = i + 2;
				for (int j = i + 1; j < to; j++) {
					Tok x = toks.get(j);
					boolean open = x.kind == 'o' && x.text.equals("("), close = x.kind == 'o' && x.text.equals(")");
					boolean comma = x.kind == 'o' && x.text.equals(",") && depth == 1;
					if (open) { depth++; continue; }
					if ((close && depth == 1) || comma) {
						if (arg >= 2 && j == argStart + 1) {
							Tok v = toks.get(argStart);
							if (v.kind == 'w' && identifier(v.lower) && !v.is("it") && !isObjectWord(v.lower)) out.add(v);
						}
						arg++;
						argStart = j + 1;
						if (close) break;
						continue;
					}
					if (close) depth--;
				}
			}
			return out;
		}

		void unsupported(StringBuilder b, int indent, Line l, String why) {
			problem("unsupported", l.number, why);
			tabs(b, indent).append("HZ.unsupported(m, ").append(quote(l.text)).append(", ").append(l.number).append(")  # hts:").append(l.number).append('\n');
			tabs(b, indent).append("return HZ.STOP\n");
		}

		static StringBuilder tabs(StringBuilder b, int n) { for (int i = 0; i < n; i++) b.append('\t'); return b; }

		void emit(StringBuilder b, int indent, String code) {
			// (lines a statement's parts need first: the number of a chunk worked out once)
			if (!pendingPre.isEmpty()) {
				List<String> pre = new ArrayList<>(pendingPre);
				pendingPre.clear();
				for (String line : pre) tabs(b, indent).append(line).append("  # hts:").append(currentLine).append('\n');
			}
			tabs(b, indent).append(code).append("  # hts:").append(currentLine).append('\n');
		}

		/** Lines the next emitted line needs before it (emit writes them first) */
		final List<String> pendingPre = new ArrayList<>();

		/** After a call that may wait or stop: stop too when it stopped */
		void checkStop(StringBuilder b, int indent) {
			tabs(b, indent).append("if m.stopped: return HZ.STOP\n");
		}

		// if ------------------------------------------------------------------

		void ifStatement(StringBuilder b, int indent, int end) {
			Line l = lines.get(li);
			currentLine = l.number;
			List<Tok> toks = l.toks;
			int then = find(toks, 1, "then");
			if (then < 0 && li + 1 < end && lines.get(li + 1).first().equals("then")) {
				// if c / then …: one line
				Line n = lines.get(li + 1);
				List<Tok> joined = new ArrayList<>(toks);
				joined.addAll(n.toks);
				l = new Line(l.number, l.text + " " + n.text, joined);
				toks = joined;
				then = find(toks, 1, "then");
				li++;
			}
			li++;
			if (then < 0) { unsupported(b, indent, l, "if without then"); skipIf(end); return; }
			String cond;
			try {
				t = toks.subList(0, then); p = 1;
				Ex c = expression();
				if (p < t.size()) throw new Unsupported("cannot read the condition: " + l.text);
				cond = truth(c);
			} catch (Unsupported | RuntimeException e) {
				cond = interpretedCondition(toks, 1, then, l.number);
			}
			emit(b, indent, "if " + cond + ":");
			ifRest(b, indent, end, l, toks, then);
		}

		/** What follows "then" (at index then of toks): one statement on the line, or lines up to else / end if */
		void ifRest(StringBuilder b, int indent, int end, Line l, List<Tok> toks, int then) {
			if (then + 1 < toks.size()) {
				// if c then statement [else statement]
				List<Tok> rest = toks.subList(then + 1, toks.size());
				if (rest.get(0).is("if") && find(rest, 1, "then") < 0 && li < end && lines.get(li).first().equals("then")) {
					// if a then if b / then …: the inner if's then on the next line
					List<Tok> joined = new ArrayList<>(rest);
					joined.addAll(lines.get(li++).toks);
					rest = joined;
				}
				int innerThen = rest.get(0).is("if") ? find(rest, 1, "then") : -1;
				if (innerThen == rest.size() - 1) {
					// if a then if b then / lines / [else …] / end if: the block is the inner if's
					String cond;
					try {
						t = rest.subList(0, innerThen); p = 1;
						Ex c = expression();
						if (p < t.size()) throw new Unsupported("cannot read the condition: " + l.text);
						cond = truth(c);
					} catch (Unsupported | RuntimeException e) { cond = interpretedCondition(rest, 1, innerThen, l.number); }
					emit(b, indent + 1, "if " + cond + ":");
					ifRest(b, indent + 1, end, l, rest, innerThen);
					return;
				}
				int el = rest.get(0).is("if") ? -1 : find(rest, 0, "else");
				List<Tok> thenPart = el < 0 ? rest : rest.subList(0, el);
				int before = b.length();
				oneLineEnd = end;
				oneLine(b, indent + 1, l, thenPart);
				if (b.length() == before) tabs(b, indent + 1).append("pass\n");
				if (el >= 0) {
					tabs(b, indent).append("else:\n");
					List<Tok> elsePart = rest.subList(el + 1, rest.size());
					elsePart(b, indent, end, l, elsePart);
					return;
				}
				// else on the next line
				if (li < end && lines.get(li).first().equals("else")) {
					Line e = lines.get(li++);
					tabs(b, indent).append("else:\n");
					elsePart(b, indent, end, e, e.toks.subList(1, e.toks.size()));
				}
				return;
			}
			// if c then / lines / [else …] / end if
			int before = b.length();
			block(b, indent + 1, end, Set.of("else", "end if"));
			if (b.length() == before) tabs(b, indent + 1).append("pass\n");
			if (pendingElse) {
				pendingElse = false;
				tabs(b, indent).append("else:\n");
				elsePart(b, indent, end, l, List.of());
				return;
			}
			if (li >= end) { problem("unsupported", l.number, "if without end if"); return; }
			Line n = lines.get(li);
			if (n.first().equals("end")) { li++; return; }
			// else
			li++;
			tabs(b, indent).append("else:\n");
			elsePart(b, indent, end, n, n.toks.subList(1, n.toks.size()));
		}

		/** After else (b has "else:" at indent): else if …, else statement, or else / lines / end if */
		void elsePart(StringBuilder b, int indent, int end, Line l, List<Tok> rest) {
			if (rest.isEmpty()) {
				int before = b.length();
				block(b, indent + 1, end, Set.of("end if"));
				if (b.length() == before) tabs(b, indent + 1).append("pass\n");
				if (li < end) { li++; }
				else problem("unsupported", l.number, "else without end if");
				return;
			}
			if (rest.get(0).is("if")) {
				// else if c then … (the rest of the chain is this if's)
				int then = find(rest, 1, "then");
				if (then < 0 && li < end && lines.get(li).first().equals("then")) {
					// else if c / then …
					List<Tok> joined = new ArrayList<>(rest);
					joined.addAll(lines.get(li).toks);
					l = new Line(l.number, l.text + " " + lines.get(li).text, joined);
					li++;
					rest = joined;
					then = find(rest, 1, "then");
				}
				currentLine = l.number;
				if (then < 0) { unsupported(b, indent + 1, l, "else if without then"); return; }
				String cond;
				try {
					t = rest.subList(0, then); p = 1;
					Ex c = expression();
					if (p < t.size()) throw new Unsupported("cannot read the condition: " + l.text);
					cond = truth(c);
				} catch (Unsupported | RuntimeException e) {
					cond = interpretedCondition(rest, 1, then, l.number);
				}
				if (!pendingPre.isEmpty()) {
					// (the condition's lines go first: else: / if …)
					emit(b, indent + 1, "if " + cond + ":");
					ifRest(b, indent + 1, end, l, rest, then);
					return;
				}
				// "else:" then "if" → elif
				int cut = b.lastIndexOf("else:\n");
				b.setLength(cut);
				tabs(b, 0);
				b.append("elif ").append(cond).append(":  # hts:").append(l.number).append('\n');
				ifRest(b, indent, end, l, rest, then);
				return;
			}
			int before = b.length();
			oneLineEnd = end;
			oneLine(b, indent + 1, l, rest);
			if (b.length() == before) tabs(b, indent + 1).append("pass\n");
		}

		/** One statement written on a line after then or else (it may be an if itself) */
		void oneLine(StringBuilder b, int indent, Line l, List<Tok> toks) {
			if (!toks.isEmpty() && toks.get(0).is("if")) {
				int then = find(toks, 1, "then");
				currentLine = l.number;
				if (then < 0) { unsupported(b, indent, l, "if without then"); return; }
				String cond;
				try {
					t = toks.subList(0, then); p = 1;
					Ex c = expression();
					if (p < t.size()) throw new Unsupported("cannot read the condition: " + l.text);
					cond = truth(c);
				} catch (Unsupported | RuntimeException e) { cond = interpretedCondition(toks, 1, then, l.number); }
				emit(b, indent, "if " + cond + ":");
				List<Tok> rest = toks.subList(then + 1, toks.size());
				int el = find(rest, 0, "else");
				oneLine(b, indent + 1, l, el < 0 ? rest : rest.subList(0, el));
				if (el >= 0) { tabs(b, indent).append("else:\n"); oneLine(b, indent + 1, l, rest.subList(el + 1, rest.size())); }
				return;
			}
			if (toks.isEmpty()) return;
			if (toks.get(0).is("repeat")) {
				// if c then repeat … / else repeat …: the repeat's lines follow
				repeatFrom(b, indent, oneLineEnd, l, toks);
				return;
			}
			simple(b, indent, l, toks, 0);
		}

		/** The end of the lines a repeat written after then/else may take (oneLine's caller's) */
		int oneLineEnd = 0;

		void skipIf(int end) {
			int depth = 0;
			while (li < end) {
				Line l = lines.get(li);
				if (l.first().equals("if") && find(l.toks, 1, "then") == l.toks.size() - 1) depth++;
				if (l.first().equals("end") && l.toks.size() > 1 && l.toks.get(1).is("if")) {
					if (depth == 0) { li++; return; }
					depth--;
				}
				li++;
			}
		}

		int find(List<Tok> toks, int from, String word) {
			int depth = 0;
			for (int i = from; i < toks.size(); i++) {
				Tok k = toks.get(i);
				if (k.text.equals("(") && k.kind == 'o') depth++;
				else if (k.text.equals(")") && k.kind == 'o') depth--;
				else if (depth == 0 && k.is(word)) return i;
			}
			return -1;
		}

		// repeat --------------------------------------------------------------

		void repeatStatement(StringBuilder b, int indent, int end) {
			Line l = lines.get(li++);
			repeatFrom(b, indent, end, l, l.toks);
		}

		/** A repeat whose line is toks (a line of its own, or what follows then/else): its lines are those from li on */
		void repeatFrom(StringBuilder b, int indent, int end, Line l, List<Tok> toks) {
			currentLine = l.number;
			int n = ++scope.loops;
			String head;
			List<String> pre = new ArrayList<>(), first = new ArrayList<>();
			try {
				t = toks; p = 1;
				if (p >= t.size() || peek("forever")) { head = "while true:"; if (p < t.size()) p++; }
				else if (peek("while") || peek("until")) {
					boolean until = peek("until");
					p++;
					int at = p;
					String c;
					try { c = truth(expression()); if (p < t.size()) throw new Unsupported("the condition"); }
					catch (Unsupported | RuntimeException e) {
						if (!regexVariables(t, at, t.size()).isEmpty()) throw new Unsupported("a condition that puts into variables");
						c = interpretedCondition(t, at, t.size(), l.number); p = t.size();
					}
					head = until ? "while not (" + c + "):" : "while " + c + ":";
				}
				else if (peek("with")) {
					p++;
					if (p >= t.size()) throw new Unsupported("repeat with without a variable");
					String v = t.get(p++).text;
					if (!(p < t.size() && t.get(p).text.equals("="))) throw new Unsupported("repeat with without =");
					p++;
					Ex from = expressionUntil("to", "down");
					boolean down = false;
					if (peek("down")) { down = true; p++; }
					expect("to");
					Ex to = expressionUntil("step");
					String step = down ? "-1" : "1";
					if (peek("step")) { p++; Ex s = expression(); step = (down ? "-" : "") + (s.number != null ? s.number : "HZ.to_num(m, " + s.code + ")"); }
					String var = scope.locals.get(v.toLowerCase(Locale.ROOT));
					String counter = "_n" + n, last = "_to" + n;
					pre.add("var " + counter + ": float = " + (from.number != null ? from.number : "HZ.to_num(m, " + from.code + ")") + " - (" + step + ")");
					pre.add("var " + last + ": float = " + (to.number != null ? to.number : "HZ.to_num(m, " + to.code + ")"));
					head = "while true:";
					first.add(counter + " += " + step);
					first.add("if " + counter + (down ? " < " : " > ") + last + ": break");
					first.add(var != null ? var + " = HZ.number(" + counter + ")" : "HZ.set_global(&\"" + v.toLowerCase(Locale.ROOT) + "\", HZ.number(" + counter + "))");
				} else if (peek("for") && p + 1 < t.size() && t.get(p + 1).is("each")) {
					p += 2;
					String chunk = chunkName(t.get(p++).lower);
					if (chunk == null) throw new Unsupported("repeat for each of this kind");
					String v = t.get(p++).text;
					expect("in");
					Ex in = expression();
					String var = scope.locals.get(v.toLowerCase(Locale.ROOT));
					if (var == null) throw new Unsupported("repeat for each with a global");
					// GDScript's for makes a variable of its own (one of the same name as a local is refused): the local gets each one
					head = "for _e" + n + " in HZ.chunks(m, " + in.code + ", &\"" + chunk + "\"):";
					first.add(var + " = _e" + n);
				} else {
					if (peek("for")) p++;
					Ex times = expressionUntil("times", "time");
					if (peek("times") || peek("time")) p++;
					head = "for _i" + n + " in range(HZ.integer(m, " + times.code + ")):";
				}
				if (p < t.size()) throw new Unsupported("cannot read the rest of the repeat line: " + l.text);
			} catch (Unsupported | RuntimeException e) {
				// the whole repeat goes to the interpreter (§7.6)
				StringBuilder src = new StringBuilder(joined(toks, 0)).append('\n');
				int depth = 0;
				boolean talks = false;
				while (li < end) {
					Line k = lines.get(li++);
					talks |= talk != null && (isTalk(k) || k.first().equals("wait"));
					src.append(k.text).append('\n');
					if (k.first().equals("repeat")) depth++;
					if (k.first().equals("end") && k.toks.size() > 1 && k.toks.get(1).is("repeat")) { if (depth == 0) break; depth--; }
				}
				// (the interpreter runs no lines of talk)
				if (talks) { unsupported(b, indent, l, "a repeat round talk: " + why(e)); return; }
				interpretedBlock(b, indent, l, src.toString(), why(e), lines.get(li - 1).number);
				return;
			}
			for (String s : pre) emit(b, indent, s);
			int top = b.length();
			emit(b, indent, head);
			for (String s : first) emit(b, indent + 1, s);
			int tick = b.length();
			loopDepth++;
			block(b, indent + 1, end, Set.of("end repeat"));
			loopDepth--;
			// (written once the loop's lines are known: one that only computes draws less often, HZ.tick)
			b.insert(tick, tabs(new StringBuilder(), indent + 1).append("if await HZ.tick(m").append(onlyComputes(b.substring(top)) ? ", true" : "")
					.append("): return HZ.STOP\n"));
			if (li < end) { li++; }
			else problem("unsupported", l.number, "repeat without end repeat");
		}

		/** How many compiled repeats hold the line being made (an interpreted block's exit repeat breaks the innermost) */
		int loopDepth = 0;

		static String joined(List<Tok> toks, int from) {
			StringBuilder s = new StringBuilder();
			for (int i = from; i < toks.size(); i++) { if (s.length() > 0) s.append(' '); s.append(toks.get(i)); }
			return s.toString();
		}

		/** Lines with a block in them the interpreter runs (§7.6): the handler's variables go to it and come back, and how the
		 *  lines ended (exit repeat, return, pass…) ends the handler or its repeat here */
		void interpretedBlock(StringBuilder b, int indent, Line l, String src, String why, int lastLine) {
			problem("interpreted", l.number, why);
			scope.usesIt = true;
			scope.interprets = true;
			// (a variable first put into or declared inside the lines goes to them and comes back: one of the handler's from
			// their first line)
			for (Map.Entry<String, Integer> e : scope.declaredAt.entrySet())
				if (e.getValue() > l.number && e.getValue() <= lastLine) e.setValue(l.number);
			for (Line k : lines) {
				if (k.number < l.number) continue;
				for (int i = 0; i + 1 < k.toks.size(); i++) {
					Tok w = k.toks.get(i), v = k.toks.get(i + 1);
					if (w.kind != 'w' || !(w.is("into") || w.is("after") || w.is("before")) || v.kind != 'w') continue;
					if (i + 2 < k.toks.size() && !k.toks.get(i + 2).is("with")) continue;
					if (v.is("it") || v.is("msg") || v.is("message") || v.is("me") || isObjectWord(v.lower) || chunkName(v.lower) != null
						|| v.is("the") || v.is("selection") || v.is("empty") || v.is("menu") || v.is("menuitem")) continue;
					if (src.contains(k.text)) declare(v.text, l.number);
				}
			}
			String f = "_f" + (++scope.loops);
			emit(b, indent, "_L.merge(" + localsDict() + ", true)");
			emit(b, indent, "var " + f + " = await HZ.run_block(m, " + quote(src) + ", _L" + globalsArg() + ")");
			for (Map.Entry<String, String> e : visibleLocals().entrySet())
				tabs(b, indent).append(e.getValue()).append(" = _L.get(").append(quote(e.getKey())).append(", ").append(e.getValue()).append(")\n");
			tabs(b, indent).append("it = _L.get(\"it\", it)\n");
			checkStop(b, indent);
			tabs(b, indent).append("if ").append(f).append(" != null:\n");
			if (loopDepth > 0) {
				tabs(b, indent + 1).append("if ").append(f).append(".flow == \"exitrepeat\": break\n");
				tabs(b, indent + 1).append("if ").append(f).append(".flow == \"nextrepeat\": continue\n");
			}
			tabs(b, indent + 1).append("return HZ.flow_result(m, ").append(f).append(")\n");
		}

		void skipRepeat(int end) {
			int depth = 0;
			while (li < end) {
				Line l = lines.get(li++);
				if (l.first().equals("repeat")) depth++;
				if (l.first().equals("end") && l.toks.size() > 1 && l.toks.get(1).is("repeat")) { if (depth == 0) return; depth--; }
			}
		}

		// commands ------------------------------------------------------------

		boolean peek(String w) { return p < t.size() && t.get(p).is(w); }
		boolean peekAt(int k, String w) { return p + k < t.size() && t.get(p + k).is(w); }

		void expect(String w) throws Unsupported {
			if (!peek(w)) throw new Unsupported("\"" + w + "\" expected" + (p < t.size() ? " at " + t.get(p) : ""));
			p++;
		}

		void end() throws Unsupported {
			if (p < t.size()) throw new Unsupported("cannot read the line from " + t.get(p) + " on");
		}

		void command(StringBuilder b, int indent, Line l) throws Unsupported {
			pendingPre.clear();
			if (p >= t.size()) return;
			Tok c = t.get(p++);
			if (c.kind != 'w') throw new Unsupported("not a command: " + c);
			switch (c.lower) {
				// (put and get leave the result empty, as every command: HyperZebra, probe A Handler Results)
				case "put": put(b, indent); emit(b, indent, "HZ.result = \"\""); return;
				case "get": {
					// get takes HyperCard's property with no "the" (get userLevel; HC J-2.3); elsewhere such a word is itself
					if (p + 1 == t.size() && t.get(p).kind == 'w' && variable(t.get(p).lower) == null && !scope.globals.contains(t.get(p).lower)) {
						String w = t.get(p).lower;
						if (w.equals("version") || GLOBAL_PROPS.contains(w) && !w.equals("cursor") && !w.equals("address") && !w.equals("playloudness")) {
							p++;
							scope.usesIt = true;
							emit(b, indent, "it = " + (w.equals("version") ? "HZ.fn(m, &\"version\", [])" : "HZ.get_global_prop(m, &\"" + w + "\")"));
							emit(b, indent, "HZ.result = \"\"");
							return;
						}
					}
					Ex e = expression(); end(); scope.usesIt = true; emit(b, indent, "it = " + e.code); emit(b, indent, "HZ.result = \"\""); return;
				}
				case "set": set(b, indent); return;
				// (animation play "Intro" of this stack, a card animation or a timeline: the interpreter reads its words, as
				// HyperZebra does, GODOT-INTEROP-SPEC-ja.md §5.6)
				case "animation": throw new Unsupported(TIMELINE_WORDS);
				case "go": go(b, indent); return;
				case "visual": visual(b, indent); return;
				case "answer": answer(b, indent); return;
				case "ask": ask(b, indent); return;
				case "play": play(b, indent); return;
				case "send": case "dispatch": send(b, indent, c.lower); return;
				case "pass": { if (p < t.size()) p++; end(); emit(b, indent, "return HZ.PASS"); return; }
				case "exit": exit(b, indent); return;
				case "next": { expect("repeat"); end(); emit(b, indent, "continue"); return; }
				case "return": {
					String v;
					int at = p;
					try {
						v = p < t.size() ? expression().code : "\"\"";
						end();
					} catch (Unsupported | RuntimeException e) {
						problem("interpreted", currentLine, why(e));
						scope.usesIt = true;
						StringBuilder src = new StringBuilder();
						for (int i = at; i < t.size(); i++) { if (src.length() > 0) src.append(' '); src.append(t.get(i)); }
						v = "await HZ.eval(m, " + quote(src.toString()) + ", " + evalDict() + globalsArg() + ")";
					}
					emit(b, indent, "return " + v);
					return;
				}
				case "global": {
					while (p < t.size()) { Tok k = t.get(p++); if (k.kind == 'w') scope.globals.add(k.lower); }
					return;
				}
				case "local": case "constant": {
					// local a, b = 1 / constant k = 5 in a handler: empty unless given a value (TTalk.declareHandlerVariables)
					List<List<Tok>> parts = declarationParts(t, p);
					if (parts.isEmpty()) throw new Unsupported("Missing variable name");
					List<String> sets = new ArrayList<>();
					for (List<Tok> part : parts) {
						Tok v = part.get(0);
						String id = v.kind == 'w' ? variable(v.lower) : null;
						if (id == null) throw new Unsupported("cannot declare " + v);
						if (part.size() == 1) { sets.add(id + " = \"\""); continue; }
						if (part.size() < 3 || !part.get(1).text.equals("=")) throw new Unsupported("Cannot understand the declaration of " + v.text);
						List<Tok> saved = t; int savedP = p;
						t = part; p = 2;
						try {
							Ex e = expression();
							end();
							sets.add(id + " = " + e.code);
						} finally { t = saved; p = savedP; }
					}
					p = t.size();
					for (String x : sets) emit(b, indent, x);
					return;
				}
				case "add": case "subtract": case "multiply": case "divide": arithmetic(b, indent, c.lower); return;
				case "show": case "hide": showHide(b, indent, c.lower.equals("show")); return;
				case "enable": case "disable": {
					Ex o = object();
					end();
					emit(b, indent, "HZ.set_prop(m, " + o.code + ", &\"enabled\", " + c.lower.equals("enable") + ")");
					return;
				}
				case "wait": wait(b, indent); return;
				case "cancel": {
					// cancel <id>: the message a send … in a time put off (its id the result of that send); cancel all: every one
					if (p >= t.size() || peek("task")) throw new Unsupported("cancel task (the interpreter runs it)");
					Ex id = expression();
					end();
					emit(b, indent, "HZ.cancel_later(HZ.str_of(" + id.code + "))");
					return;
				}
				case "pause": {
					// pause game: the card's game loop stops (SPRITE-GAMELOOP-SPEC-ja.md §5.3); gamePaused to the card
					if (!(peek("game") && p + 1 == t.size())) throw new Unsupported("pause " + (p < t.size() ? t.get(p).text : ""));
					p++;
					emit(b, indent, "await HZ.game.set_paused(true)");
					checkStop(b, indent);
					return;
				}
				case "beep": {
					String n = p < t.size() ? expression().code : "1";
					end();
					emit(b, indent, "HZ.beep(m, " + n + ")");
					return;
				}
				case "lock": {
					expect("screen"); end();
					emit(b, indent, "HZ.lock_screen(m)");
					return;
				}
				case "unlock": {
					expect("screen");
					String effect = "";
					if (peek("with")) {
						p++;
						if (peek("visual")) p++;
						if (peek("effect")) p++;
						effect = effectArgs();
					}
					end();
					emit(b, indent, "await HZ.unlock_screen(m" + (effect.isEmpty() ? "" : ", " + effect) + ")");
					checkStop(b, indent);
					return;
				}
				case "do": {
					// (after a text made while running, a fixed one may name what only the interpreter's variables have: do "add 1 to q")
					if (p < t.size() && t.get(p).kind == 's' && p + 1 == t.size() && !afterTexts()) {
						// a fixed text: made like a line of the script
						String text = t.get(p).text;
						List<Tok> inner = tokens(text);
						if (inner.isEmpty()) return;
						String f = inner.get(0).lower;
						if (f.equals("if") || f.equals("repeat") || f.equals("on") || f.equals("function")) throw new Unsupported("do with an if or repeat in its text (G2)");
						List<Tok> saved = t; int savedP = p;
						t = inner; p = 0;
						command(b, indent, l);
						t = saved; p = savedP + 1;
						return;
					}
					throw new Unsupported("do with a text made while running: the small interpreter comes in G2");
				}
				default:
					if (PATH_COMMANDS.contains(c.lower)) { call(b, indent, c); return; }
					if ((c.lower.equals("start") || c.lower.equals("stop") || c.lower.equals("advance")) && peek("dialogue")) {
						p++;
						dialogueCommand(b, indent, c.lower);
						return;
					}
					if (BUILTIN_COMMANDS.contains(c.lower) || c.lower.equals("tween") && tweenWords(t, p - 1)) throw new Unsupported("\"" + c.text + "\" is not made for Godot yet");
					call(b, indent, c);
			}
		}

		/** A command of the script's own (or one along the message path): sent with its values */
		void call(StringBuilder b, int indent, Tok c) throws Unsupported {
			if (!identifier(c.lower)) throw new Unsupported("not a command: " + c.text);
			List<String> args = arguments();
			end();
			// (the name as written: the params give it so)
			emit(b, indent, "await HZ.command(m, &\"" + c.text + "\", [" + String.join(", ", args) + "])");
			checkStop(b, indent);
		}

		List<String> arguments() throws Unsupported {
			List<String> args = new ArrayList<>();
			if (p >= t.size()) return args;
			while (true) {
				args.add(expression().code);
				if (p < t.size() && t.get(p).text.equals(",")) { p++; continue; }
				break;
			}
			return args;
		}

		void put(StringBuilder b, int indent) throws Unsupported {
			Ex v = expressionUntil("into", "after", "before");
			if (p >= t.size()) { emit(b, indent, "HZ.put_message(m, " + v.code + ")"); return; }
			String prep = t.get(p++).lower;
			if (!prep.equals("into") && !prep.equals("after") && !prep.equals("before")) throw new Unsupported("put … " + prep);
			store(b, indent, prep, v.code);
			end();
		}

		/** A value put into, after or before a container (the tokens at p) */
		void store(StringBuilder b, int indent, String prep, String value) throws Unsupported {
			Container c = container();
			if (!prep.equals("into") && value.contains("await ")) {
				// put f() after g: the value first, then the container as f left it (HyperZebra: probe Umich Put After Order)
				String held = "_put" + (++putValues);
				emit(b, indent, "var " + held + ": Variant = " + value);
				value = held;
			}
			c.put(b, indent, prep, value);
		}

		/** The values put after or before a container held first (put f() after g), numbered in the script */
		int putValues;

		/** Something to put into: a variable, it, a field or button, the message box, or a chunk of one */
		abstract class Container {
			String read;
			/** For a line or item of a text: is that chunk past the end of the text (then a chunk put into it goes there as it is) */
			String padCheck;
			abstract void write(StringBuilder b, int indent, String value);
			/** The value after a change of a part of it (a chunk put into, something before or after it): a field's styles stay */
			void writePart(StringBuilder b, int indent, String value) { write(b, indent, value); }
			/** put value into, after or before it */
			void put(StringBuilder b, int indent, String prep, String value) {
				if (prep.equals("into")) write(b, indent, value);
				else writePart(b, indent, "HZ.place(" + read + ", &\"" + prep + "\", " + value + ")");
			}
		}

		/** x[k1][k2] of a variable (base: its value, assign: the statement that puts a new value into it): HZ.put_element, as
		 *  the interpreter's store (a failed put leaves the variable as it was) */
		Container elementOf(String base, java.util.function.Function<String, String> assign) throws Unsupported {
			List<String> keys = new ArrayList<>();
			String at = base;
			while (p < t.size() && t.get(p).kind == 'o' && t.get(p).text.equals("[")) {
				p++;
				Ex key = expression();
				if (!(p < t.size() && t.get(p).kind == 'o' && t.get(p).text.equals("]"))) throw new Unsupported("] is missing");
				p++;
				// (a key that calls a handler: the interpreter's, which works out the value put first)
				if (key.code.contains("await ")) throw new Unsupported("an element whose key calls a handler");
				keys.add(key.code);
				at = "HZ.element(m, " + at + ", " + key.code + ")";
			}
			Container c = new Container() {
				@Override void write(StringBuilder b, int indent, String value) { put(b, indent, "into", value); }
				@Override void put(StringBuilder b, int indent, String prep, String value) {
					if (value.contains("await ")) {
						// (the value first, then the variable as the handler called left it: the interpreter's order)
						String held = "_put" + (++putValues);
						emit(b, indent, "var " + held + ": Variant = " + value);
						value = held;
					}
					String now = "_el" + (++putValues);
					emit(b, indent, "var " + now + ": Variant = HZ.put_element(m, " + base + ", [" + String.join(", ", keys) + "], " + value + ", \"" + prep + "\")");
					emit(b, indent, "if " + now + " != null: " + assign.apply(now));
				}
			};
			c.read = at;
			return c;
		}

		boolean atElement() { return p < t.size() && t.get(p).kind == 'o' && t.get(p).text.equals("["); }

		Container container() throws Unsupported {
			if (p >= t.size()) throw new Unsupported("put into what?");
			Tok k = t.get(p);
			// a chunk of a container
			String chunk = chunkName(k.lower);
			if (k.kind == 'w' && (chunk != null || ORDINALS.contains(k.lower) || k.is("last") || k.is("middle") || k.is("mid") || k.is("any") || k.is("the") && p + 1 < t.size() && (ORDINALS.contains(t.get(p + 1).lower) || t.get(p + 1).is("last")))) {
				String[] range = chunkRange();
				expect("of");
				// (add 1 to item f() of x: the chunk's number worked out once, HyperZebra: probe Sim add fn dest)
				for (int r = 1; r <= 2; r++) {
					if (!range[r].contains("await ")) continue;
					String held = "_chunkAt" + (putValues++);
					String code = range[r];
					pendingPre.add("var " + held + ": Variant = " + code);
					for (int q = r; q <= 2; q++) if (range[q].equals(code)) range[q] = held;
				}
				Container inner = container();
				Container outer = new Container() {
					@Override void write(StringBuilder b, int indent, String value) {
						String put = "HZ.put_chunk(m, " + inner.read + ", &\"" + range[0] + "\", " + range[1] + ", " + range[2] + ", &\"into\", " + value + ")";
						// past the end of the line or item around it, the value goes into that new line/item as it is
						// (put "R" into item 2 of line 3 of "a,b"&return&"c" → …&return&"R": HyperZebra's padsOuterOnly)
						inner.writePart(b, indent, inner.padCheck == null ? put : "(" + value + " if " + inner.padCheck + " else " + put + ")");
					}
				};
				outer.read = "HZ.chunk(m, " + inner.read + ", &\"" + range[0] + "\", " + range[1] + ", " + range[2] + ")";
				if (range[0].equals("line") || range[0].equals("item"))
					outer.padCheck = "HZ.past_end(m, " + inner.read + ", &\"" + range[0] + "\", " + range[1] + ")";
				return outer;
			}
			if (k.is("it")) {
				p++;
				scope.usesIt = true;
				if (atElement()) return elementOf("it", v -> "it = " + v);
				Container c = new Container() { @Override void write(StringBuilder b, int indent, String value) { emit(b, indent, "it = " + value); } };
				c.read = "it";
				return c;
			}
			if ((k.is("msg") || k.is("message")) && !(scope.locals.containsKey(k.lower) && !peekAt(1, "box") && !peekAt(1, "window"))) {
				p++;
				if (peek("box") || peek("window")) p++;
				Container c = new Container() { @Override void write(StringBuilder b, int indent, String value) { emit(b, indent, "HZ.put_message(m, " + value + ")"); } };
				c.read = "HZ.message_text()";
				return c;
			}
			// (put 2 into card, into cd: a variable by that name, HyperCard J-2.3: probes Aol Var Card, MYS Cd Variable)
			boolean bareWord = k.kind == 'w' && (BARE_LITERALS.contains(k.lower) && bareEnd(p + 1) || BARE_PART_WORDS.contains(k.lower) && partBareEnd(p + 1));
			if (k.kind == 'w' && !bareWord && (isObjectWord(k.lower) || k.is("me") || k.is("the") && p + 1 < t.size() && t.get(p + 1).is("target"))) {
				Ex o = object();
				Container c = new Container() {
					@Override void write(StringBuilder b, int indent, String value) { emit(b, indent, "HZ.set_text(m, " + o.code + ", " + value + ")"); }
					@Override void writePart(StringBuilder b, int indent, String value) { emit(b, indent, "HZ.set_text(m, " + o.code + ", " + value + ", true)"); }
				};
				c.read = "HZ.text_of(m, " + o.code + ")";
				return c;
			}
			if (k.kind != 'w') throw new Unsupported("cannot put into " + k);
			p++;
			String low = k.lower;
			if (scope.globals.contains(low)) {
				if (atElement()) return elementOf("HZ.global(&\"" + low + "\")", v -> "HZ.set_global(&\"" + low + "\", " + v + ")");
				Container c = new Container() { @Override void write(StringBuilder b, int indent, String value) { emit(b, indent, "HZ.set_global(&\"" + low + "\", " + value + ")"); } };
				c.read = "HZ.global(&\"" + low + "\")";
				return c;
			}
			String var = scope.locals.get(low);
			if (var == null) { declare(k.text, currentLine); var = scope.locals.get(low); }
			String v = var;
			if (atElement()) return elementOf(v, x -> v + " = " + x);
			Container c = new Container() { @Override void write(StringBuilder b, int indent, String value) { emit(b, indent, v + " = " + value); } };
			c.read = v;
			return c;
		}

		void arithmetic(StringBuilder b, int indent, String op) throws Unsupported {
			String fn = op.equals("add") ? "add" : op.equals("subtract") ? "sub" : op.equals("multiply") ? "mul" : "div";
			if (op.equals("add") || op.equals("subtract")) {
				Ex v = expressionUntil(op.equals("add") ? "to" : "from");
				expect(op.equals("add") ? "to" : "from");
				Container c = container();
				end();
				c.write(b, indent, "HZ." + fn + "(m, " + c.read + ", " + v.code + ")");
			} else {
				Container c = container();
				expect("by");
				Ex v = expression();
				end();
				c.write(b, indent, "HZ." + fn + "(m, " + c.read + ", " + v.code + ")");
			}
		}

		void set(StringBuilder b, int indent) throws Unsupported {
			if (peek("the")) p++;
			if (p >= t.size()) throw new Unsupported("set what?");
			// set the volume|pan of track … of animation … of this stack to v (TimelineWords)
			if ((peek("volume") || peek("pan")) && peekAt(1, "of") && peekAt(2, "track")) throw new Unsupported(TIMELINE_WORDS);
			// set the data "score" of panel "P" to 100: one of a panel's named values (TTalk.panelDataSetCommand)
			if (peek("data") && panelData(p)) throw new Unsupported(PANEL_DATA);
			// (set the saveSlot|saveData to …: the game's save slots, HZGame.set_save_slot, not a property kept: the interpreter's)
			if ((peek("saveslot") || peek("savedata")) && peekAt(1, "to")) throw new Unsupported("the save slots are set by the interpreter");
			String prop = t.get(p++).lower;
			if (prop.equals("short") || prop.equals("long") || prop.equals("abbr") || prop.equals("abbrev") || prop.equals("abbreviated")) throw new Unsupported("set the " + prop + " name");
			String obj = null;
			if (peek("of")) { p++; obj = object().code; }
			expect("to");
			List<String> vals = arguments();
			end();
			if (GEOMETRY_PROPS.contains(prop) && vals.size() == 1 && !numberList(vals.get(0))) vals = List.of(listValues(vals.get(0)));
			String v = vals.size() == 1 ? vals.get(0) : "HZ.join_items([" + String.join(", ", vals) + "])";
			if (obj == null) {
				if (!GLOBAL_PROPS.contains(prop) && !PROPS_NOT_IN_GODOT_YET.containsKey(prop) && !NOT_IN_GODOT_YET.containsKey(prop)) problem("approximated", currentLine, "the " + prop + " is kept but does nothing in Godot yet");
				emit(b, indent, "HZ.set_global_prop(m, &\"" + prop + "\", " + v + ")");
			} else if (STATE_PROPS.contains(prop)) {
				// (a state set sends exitState and enterState before the next line: hz_states.gd, STATE-MACHINE-SPEC-ja.md §7)
				emit(b, indent, "await HZ.set_prop_async(m, " + obj + ", &\"" + prop + "\", " + v + ")");
			} else {
				if (!obj.startsWith("HZ.find_object(m, \"soundchannel\"") && !PART_PROPS.contains(prop) && !GAME_PROPS.contains(prop) && !NODE3D_PROPS.contains(prop) && !LOOK3D_PROPS.contains(prop)
						&& !SHAPE_PROPS.contains(prop) && !STACK_PROPS.contains(prop) && !PROPS_NOT_IN_GODOT_YET.containsKey(prop))
					problem("approximated", currentLine, "the " + prop + " of an object is kept but does nothing in Godot yet");
				emit(b, indent, "HZ.set_prop(m, " + obj + ", &\"" + prop + "\", " + v + ")");
			}
		}

		/** A list given as one value (a variable, a text): its items read as values in the handler's variables when it runs
		 *  ("a,b", "r1,r2,r1+80,r2+20": HyperCard J-2.3) */
		String listValues(String code) {
			return "(await HZ.items_values(m, " + code + ", " + evalDict() + globalsArg() + "))";
		}

		/** A GDScript literal that is a number or a text of numbers and commas ("10,20"): no names to read */
		static boolean numberList(String code) {
			if (code.matches("-?[0-9.]+")) return true;
			return code.startsWith("\"") && code.endsWith("\"") && code.substring(1, code.length() - 1).matches("[-0-9., ]*");
		}

		static final Set<String> GEOMETRY_PROPS = Set.of("rect", "rectangle", "loc", "location", "topleft", "bottomright", "botright");

		void showHide(StringBuilder b, int indent, boolean show) throws Unsupported {
			// hide bg pict, show card picture, hide picture of this card: the showPict of the card or background
			boolean layerWord = peek("card") || peek("cd") || peek("background") || peek("bkgnd") || peek("bg");
			if (layerWord && (peekAt(1, "pict") || peekAt(1, "picture")) && p + 2 == t.size()) {
				boolean card = peek("card") || peek("cd");
				p = t.size();
				emit(b, indent, "HZ.set_prop(m, " + (card ? "HZ.card_at(m, &\"this\")" : "HZ.background_of(m)") + ", &\"showpict\", " + show + ")");
				return;
			}
			if ((peek("picture") || peek("pict")) && peekAt(1, "of")) {
				p += 2;
				Ex o = object();
				end();
				emit(b, indent, "HZ.set_prop(m, " + o.code + ", &\"showpict\", " + show + ")");
				return;
			}
			if (peek("the") && (peekAt(1, "msg") || peekAt(1, "message"))) p++;
			if (peek("menubar") || peek("menu") || peek("titlebar") || peek("groups") || peek("picture") || peek("pict") || peek("cards")) {
				problem("approximated", currentLine, (show ? "show " : "hide ") + t.get(p).text + " does nothing in Godot");
				p = t.size();
				emit(b, indent, "pass  # " + (show ? "show" : "hide") + " " + t.get(t.size() - 1).text);
				return;
			}
			if (peek("msg") || peek("message")) {
				p++;
				if (peek("box") || peek("window")) p++;
				end();
				emit(b, indent, "HZ.show_message(m, " + show + ")");
				return;
			}
			Ex o = object();
			if (peek("at")) {
				p++;
				List<String> at = arguments();
				if (at.size() == 1 && !numberList(at.get(0))) at = List.of(listValues(at.get(0)));
				end();
				emit(b, indent, "HZ.set_prop(m, " + o.code + ", &\"loc\", " + (at.size() == 1 ? at.get(0) : "HZ.join_items([" + String.join(", ", at) + "])") + ")");
			}
			end();
			emit(b, indent, "HZ.set_prop(m, " + o.code + ", &\"visible\", " + show + ")");
		}

		void go(StringBuilder b, int indent) throws Unsupported {
			if (peek("to")) p++;
			String dest = card();
			String effect = "";
			if (peek("with")) {
				p++;
				if (peek("visual")) p++;
				if (peek("effect")) p++;
				effect = effectArgs();
			}
			end();
			// (HZ.going first: a card that is not there sets the result, as HyperCard, and is no script error)
			emit(b, indent, "await HZ.go(m, (" + dest + ") if HZ.going(m) else null" + (effect.isEmpty() ? "" : ", " + effect) + ")");
			checkStop(b, indent);
		}

		/** A card as go names it */
		String card() throws Unsupported {
			if (p >= t.size()) throw new Unsupported("go where?");
			Tok k = t.get(p);
			if (k.is("back") || k.is("forth")) { p++; return "HZ.card_at(m, &\"back\")"; }
			if (k.is("home")) throw new Unsupported("go home: there is no Home stack in Godot");
			if (k.is("stack")) throw new Unsupported("go to another stack (G1 makes one stack)");
			if (k.is("the")) { p++; k = t.get(p); }
			String rel = relative(k.lower);
			if (rel != null) {
				p++;
				if (peek("card") || peek("cd") || peek("marked")) { if (peek("marked")) throw new Unsupported("marked cards"); p++; }
				if (peek("of")) throw new Unsupported("a card of another background");
				return "HZ.card_at(m, &\"" + rel + "\")";
			}
			if (k.is("card") || k.is("cd")) {
				p++;
				if (peek("id")) { p++; return "HZ.card_id(m, " + factor().code + ")"; }
				boolean quoted = p < t.size() && t.get(p).kind == 's';
				String key = factor().code;
				if (peek("of")) throw new Unsupported("a card of a background or stack (G1 makes one stack)");
				return "HZ.card(m, " + key + (quoted ? ", true" : "") + ")";
			}
			if (k.is("background") || k.is("bkgnd") || k.is("bg")) {
				p++;
				if (peek("id")) { p++; return "HZ.background_card(m, &\"id\", " + factor().code + ")"; }
				return "HZ.background_card(m, &\"\", " + factor().code + ")";
			}
			// go "name": a card's name or number, else the card the value names (go to d with d "card 4" or "next card")
			return "HZ.card(m, " + factor().code + ", false, true)";
		}

		String relative(String w) {
			switch (w) {
				case "next": return "next";
				case "prev": case "previous": return "prev";
				case "first": return "first";
				case "last": return "last";
				case "this": return "this";
				case "any": return "any";
				case "middle": case "mid": return "middle";
				case "recent": return "back";
				default:
					int o = ORDINALS.indexOf(w);
					return o >= 0 ? Integer.toString(o + 1) : null;
			}
		}

		void visual(StringBuilder b, int indent) throws Unsupported {
			if (peek("effect")) p++;
			String args = effectArgs();
			end();
			emit(b, indent, "HZ.visual(m, " + args + ")");
		}

		static final Set<String> SPEEDS = Set.of("very", "slow", "slowly", "fast", "normal", "quickly");
		static final Set<String> TO = Set.of("black", "white", "gray", "grey", "card", "inverse");

		/** A visual effect's words: "name", "speed", "to" */
		String effectArgs() throws Unsupported {
			StringBuilder name = new StringBuilder(), speed = new StringBuilder();
			String to = "";
			while (p < t.size()) {
				Tok k = t.get(p);
				if (k.is("to")) { p++; if (p < t.size()) to = t.get(p++).lower; continue; }
				if (k.kind == 'w' && SPEEDS.contains(k.lower)) { if (speed.length() > 0) speed.append(' '); speed.append(k.lower); p++; continue; }
				if (k.kind == 'w' || k.kind == 's') { if (name.length() > 0) name.append(' '); name.append(k.lower); p++; continue; }
				break;
			}
			if (name.length() == 0) throw new Unsupported("a visual effect without its name");
			return quote(name.toString()) + ", " + quote(speed.toString()) + ", " + quote(to);
		}

		void answer(StringBuilder b, int indent) throws Unsupported {
			if (peek("file") || peek("folder") || peek("program") || peek("color") || peek("effect") || peek("printer") || peek("record"))
				throw new Unsupported("answer " + t.get(p).text + " (later)");
			Ex q = expressionUntil("with");
			List<String> buttons = new ArrayList<>();
			if (peek("with")) {
				p++;
				while (true) {
					buttons.add(expressionUntil("or").code);
					if (peek("or")) { p++; continue; }
					break;
				}
			}
			end();
			scope.usesIt = true;
			emit(b, indent, "it = await HZ.answer(m, " + q.code + (buttons.isEmpty() ? "" : ", [" + String.join(", ", buttons) + "]") + ")");
			checkStop(b, indent);
		}

		void ask(StringBuilder b, int indent) throws Unsupported {
			if (peek("password")) throw new Unsupported("ask password: HyperCard's encrypting is not made for Godot");
			if (peek("file") || peek("folder")) throw new Unsupported("ask " + t.get(p).text + " (later)");
			Ex q = expressionUntil("with");
			String def = "\"\"";
			if (peek("with")) { p++; def = expression().code; }
			end();
			scope.usesIt = true;
			emit(b, indent, "it = await HZ.ask(m, " + q.code + ", " + def + ")");
			checkStop(b, indent);
		}

		/**
		 * The words of a play line besides its sound and notes (SOUND-MIXER-SPEC-ja.md §3): on soundChannel "Music", with fade 2
		 * seconds, in any order after the sound (PlayWords). The line goes on without them; what HZ.play and the others take for
		 * them, "" when the line has neither.
		 */
		String channelAndFade() throws Unsupported {
			java.util.TreeSet<Integer> starts = new java.util.TreeSet<>();
			int n = t.size(), on = -1, fade = -1, depth = 0;
			for (int k = p; k < n; k++) {
				Tok w = t.get(k);
				if (w.kind == 'o') { if (w.text.equals("(") || w.text.equals("[")) depth++; else if (w.text.equals(")") || w.text.equals("]")) depth--; }
				if (depth != 0 || w.kind != 'w' || k == p) continue;
				if (w.is("on") && k + 1 < n && t.get(k + 1).is("soundchannel")) { if (on >= 0) throw new Unsupported("two channels"); on = k; starts.add(k); }
				else if (w.is("with") && k + 1 < n && t.get(k + 1).is("fade")) { if (fade >= 0) throw new Unsupported("two fades"); fade = k; starts.add(k); }
				else if (w.is("at")) starts.add(k);
			}
			if (on < 0 && fade < 0) return "";
			for (int k = p + 1; k < n; k++) if (t.get(k).is("looping") && (k == n - 1 || starts.contains(k + 1))) starts.add(k);
			starts.add(n);
			List<Tok> line = t;
			String channel = "null", time = "";
			List<Tok> rest = new ArrayList<>(line);
			int first = p;
			try {
				if (on >= 0) { t = line.subList(0, starts.higher(on)); p = on + 2; channel = expression().code; end(); }
				if (fade >= 0) {
					int end = starts.higher(fade);
					String unit = end < fade + 4 ? null : switch (line.get(end - 1).lower) {
						case "seconds", "second", "secs", "sec" -> "1.0";
						case "ticks", "tick" -> "1.0 / 60";
						case "milliseconds", "millisecond", "millisecs", "millisec", "ms" -> "0.001";
						default -> null;
					};
					if (unit == null) throw new Unsupported("with fade without a unit"); // (the interpreter tells the player)
					t = line.subList(0, end - 1); p = fade + 2;
					Ex e = expression();
					end();
					time = ", HZ.fade_seconds(m, " + e.code + ", " + unit + ")";
				}
			} finally { t = line; p = first; }
			for (int k = n - 1; k >= 0; k--)
				if (on >= 0 && k >= on && k < starts.higher(on) || fade >= 0 && k >= fade && k < starts.higher(fade)) rest.remove(k);
			t = rest;
			return ", " + channel + time;
		}

		void play(StringBuilder b, int indent) throws Unsupported {
			List<Tok> whole = t;
			String how = channelAndFade();
			try { playLine(b, indent, how); } finally { if (p >= t.size()) p = whole.size(); t = whole; }
		}

		/** how: the channel and the fade as HZ.play takes them after the rest (", "Music", HZ.fade_seconds(…)"), or "" */
		void playLine(StringBuilder b, int indent, String how) throws Unsupported {
			int last = t.size() - 1;
			if (p > last) throw new Unsupported("play without a sound");
			if (last > p && t.get(last).is("looping")) { playLooping(b, indent, last, how); return; }
			if (peek("stop")) { p++; end(); emit(b, indent, "HZ.play_stop(m" + how + ")"); return; }
			Ex sound = null;
			// play theSound (globalNote & "w"): a variable holding the sound, then the notes in brackets, not a function call
			// (HyperZebra's TTalk play; HyperGames' Composer)
			if (p + 1 < t.size() && t.get(p).kind == 'w' && t.get(p + 1).kind == 'o' && t.get(p + 1).text.equals("(")) {
				String w = t.get(p).lower, var = variable(w);
				if (var != null) { p++; scope.used.add(w); sound = new Ex(var, 'v'); }
				else if (scope.globals.contains(w)) { p++; sound = new Ex("HZ.global(&\"" + w + "\")", 'v'); }
			}
			if (sound == null) sound = factor();
			String tempo = "0", notes = "\"\"";
			if (peek("tempo")) { p++; tempo = factor().code; }
			if (p < t.size()) notes = expression().code;
			end();
			emit(b, indent, "HZ.play(m, " + sound.code + ", " + notes + ", " + tempo + how + ")");
		}

		/** play <sound> looping, play stop looping ("looping" the line's last word): the sound is all between, with no notes (TTalk's
		 *  play). Where the handler has a variable by that name it is the notes once it was put into: the interpreter looks */
		void playLooping(StringBuilder b, int indent, int last, String how) throws Unsupported {
			if (scope.globals.contains("looping") || variable("looping") != null) throw new Unsupported("looping is a variable here too: the interpreter decides");
			if (peek("stop") && last == p + 1) { p = t.size(); emit(b, indent, "HZ.play_stop_looping(m" + how + ")"); return; }
			List<Tok> line = t;
			Ex sound;
			t = line.subList(0, last);
			try { sound = expression(); end(); } finally { t = line; }
			p = t.size();
			emit(b, indent, "HZ.play_looping(m, " + sound.code + how + ")");
		}

		void send(StringBuilder b, int indent, String how) throws Unsupported {
			Ex msg = messageUntilTo();
			String to = "m.me";
			boolean toHyperCard = false;
			if (peek("to")) {
				p++;
				if (peek("hypercard") || peek("hyperzebra")) { p++; toHyperCard = true; }
				else if (peek("program")) throw new Unsupported("send to another program");
				else to = object().code;
			}
			String with = "";
			if (how.equals("dispatch") && peek("with")) { p++; with = ", [" + String.join(", ", arguments()) + "]"; }
			end();
			if (!with.isEmpty()) {
				emit(b, indent, "await HZ.send(m, " + to + ", " + msg.code + with + ")");
				checkStop(b, indent);
				return;
			}
			// (the values in the message's text are read with the handler's variables: send "double n" to cd 2; a built-in
			// command no handler takes runs as this handler, with its variables: send "put 7 into n" to cd btn 1)
			scope.usesIt = true;
			scope.interprets = true;
			emit(b, indent, "_L.merge(" + localsDict() + ", true)");
			if (toHyperCard) emit(b, indent, "await HZ.send_to_hypercard(m, " + msg.code + ", _L" + globalsArg() + ")");
			else emit(b, indent, "await HZ.send(m, " + to + ", " + msg.code + ", null, _L" + globalsArg() + ")");
			for (Map.Entry<String, String> e : writtenBack(true).entrySet())
				tabs(b, indent).append(e.getValue()).append(" = _L.get(").append(quote(e.getKey())).append(", ").append(e.getValue()).append(")\n");
			tabs(b, indent).append("it = _L.get(\"it\", it)\n");
			checkStop(b, indent);
		}

		void exit(StringBuilder b, int indent) throws Unsupported {
			if (peek("repeat")) { p++; end(); emit(b, indent, "break"); return; }
			if (peek("to")) { p = t.size(); emit(b, indent, "return HZ.stop(m)"); return; }
			if (p < t.size()) p++;
			end();
			emit(b, indent, scope.isFunction ? "return \"\"" : "return null");
		}

		void wait(StringBuilder b, int indent) throws Unsupported {
			if (peek("until") || peek("while")) {
				boolean until = t.get(p++).is("until");
				String cond;
				if (talk != null) { List<Tok> saved = t; cond = talkCondition(joined(t, p)); t = saved; }
				else { Ex c = expression(); end(); cond = truth(c); asksForDialogue(b, indent); }
				emit(b, indent, (until ? "while not (" + cond + ")" : "while " + cond) + ":");
				if (talk != null) { emit(b, indent + 1, "await m.wait_look()"); checkStop(b, indent + 1); }
				else tabs(b, indent + 1).append("if await HZ.next_frame(m): return HZ.STOP\n");
				return;
			}
			if (peek("for")) p++;
			String[] units = {"ticks", "tick", "seconds", "second", "secs", "sec", "milliseconds", "millisecond", "millisecs", "ms"};
			String n;
			if (talk != null) {
				// (a value the interpreter works out: the wait is the dialogue's all the same)
				List<Tok> saved = t;
				int at = p;
				while (at < t.size() && !Set.of(units).contains(t.get(at).lower)) at++;
				if (at == p) throw new Unsupported("a value is missing");
				n = talkValue(joined(t.subList(0, at), p));
				t = saved;
				p = at;
			} else n = expressionUntil(units).code;
			String unit = "ticks";
			if (p < t.size()) {
				String u = t.get(p++).lower;
				unit = u.startsWith("sec") ? "seconds" : u.startsWith("milli") || u.equals("ms") ? "milliseconds" : "ticks";
			}
			end();
			if (talk == null) asksForDialogue(b, indent);
			emit(b, indent, "await " + (talk != null ? "m.wait(" : "HZ.wait(m, ") + n + ", &\"" + unit + "\")");
			checkStop(b, indent);
		}

		/** A wait for a dialogue is refused in a handler: it goes on only after the handler (TTalk's wait) */
		void asksForDialogue(StringBuilder b, int indent) {
			for (Tok k : t) if (k.is("currentdialogue")) { emit(b, indent, "if HZ.dialogue.refuses_wait(m): return HZ.STOP"); return; }
		}

		// ------------------------------------------------------------------------ expressions

		/** An expression up to (not with) one of the words given, at this level */
		Ex expressionUntil(String... stops) throws Unsupported {
			int depth = 0, at = t.size();
			for (int i = p; i < t.size(); i++) {
				Tok k = t.get(i);
				if (k.kind == 'o' && k.text.equals("(")) depth++;
				else if (k.kind == 'o' && k.text.equals(")")) depth--;
				else if (depth == 0) for (String s : stops) if (k.is(s)) { at = Math.min(at, i); break; }
				if (at < t.size()) break;
			}
			List<Tok> saved = t;
			t = t.subList(0, at);
			try {
				Ex e = expression();
				if (p < t.size()) throw new Unsupported("cannot read the line from " + t.get(p) + " on");
				return e;
			} finally { t = saved; }
		}

		/** send's message: up to the last "to" that leaves a whole value before it (send "x" && item 2 to 3 of v to me) */
		Ex messageUntilTo() throws Unsupported {
			int start = p, depth = 0;
			List<Integer> tos = new ArrayList<>();
			for (int i = p; i < t.size(); i++) {
				Tok k = t.get(i);
				if (k.kind == 'o' && k.text.equals("(")) depth++;
				else if (k.kind == 'o' && k.text.equals(")")) depth--;
				else if (depth == 0 && k.is("to")) tos.add(i);
			}
			Unsupported first = null;
			for (int j = tos.size() - 1; j >= 0; j--) {
				int at = tos.get(j);
				List<Tok> saved = t;
				t = t.subList(0, at);
				p = start;
				try {
					Ex e = expression();
					if (p == t.size()) { t = saved; return e; }
				} catch (Unsupported | RuntimeException e) {
					if (first == null && e instanceof Unsupported u) first = u;
				} finally { t = saved; }
			}
			p = start;
			if (!tos.isEmpty() && first != null) throw first;
			return expressionUntil("to");
		}

		Ex expression() throws Unsupported {
			if (p >= t.size()) throw new Unsupported("a value is missing");
			return or();
		}

		Ex or() throws Unsupported {
			Ex a = and();
			// (both sides are worked out, as in HyperCard J-2.3: true or f() calls f; in a stack from OpenXTalk the right side
			// only when the left does not decide, as TTalk.lazyLogic: "x is a number and the visible of shape x")
			while (peek("or")) {
				p++;
				Ex b = and();
				a = new Ex(lazyLogic ? "(" + truth(a) + " or " + truth(b) + ")" : "HZ.either(" + truth(a) + ", " + truth(b) + ")", 'b');
			}
			return a;
		}

		Ex and() throws Unsupported {
			Ex a = equality();
			while (peek("and")) {
				p++;
				Ex b = equality();
				a = new Ex(lazyLogic ? "(" + truth(a) + " and " + truth(b) + ")" : "HZ.both(" + truth(a) + ", " + truth(b) + ")", 'b');
			}
			return a;
		}

		static final Set<String> IS_A_TYPES = Set.of("number", "integer", "point", "rect", "rectangle", "date", "logical", "boolean",
			"color", "array");

		boolean relationIs() {
			// "is in", "is not in", "is a", "is an", "is not a", "is within": the next level's
			if (!peek("is")) return false;
			int k = 1;
			if (peekAt(k, "not")) k++;
			// (is no integer = is not an integer, HyperZebra: probe B17 Is No Integer)
			if (k == 1 && peekAt(1, "no") && p + 2 < t.size() && IS_A_TYPES.contains(t.get(p + 2).lower)) return true;
			return peekAt(k, "in") || peekAt(k, "a") || peekAt(k, "an") || peekAt(k, "within");
		}

		Ex equality() throws Unsupported {
			Ex a = relation();
			while (p < t.size()) {
				Tok k = t.get(p);
				if (k.text.equals("=") && k.kind == 'o') { p++; a = cmp("eq", a, relation()); continue; }
				if ((k.text.equals("<>") || k.text.equals("≠")) && k.kind == 'o') { p++; a = cmp("ne", a, relation()); continue; }
				if (k.is("is") && !relationIs()) {
					p++;
					boolean not = false;
					if (peek("not")) { p++; not = true; }
					a = cmp(not ? "ne" : "eq", a, relation());
					continue;
				}
				break;
			}
			return a;
		}

		Ex cmp(String op, Ex a, Ex b) {
			if (b.code.equals("\"\"") && (op.equals("eq") || op.equals("ne")))
				return new Ex((op.equals("ne") ? "not " : "") + "HZ.is_empty(" + a.code + ")", 'b');
			return new Ex("HZ." + op + "(" + value(a) + ", " + value(b) + ")", 'b');
		}

		Ex relation() throws Unsupported {
			Ex a = concat();
			while (p < t.size()) {
				Tok k = t.get(p);
				if (k.kind == 'o' && (k.text.equals("<") || k.text.equals(">") || k.text.equals("<=") || k.text.equals(">=") || k.text.equals("≤") || k.text.equals("≥"))) {
					p++;
					String op = k.text.equals("<") ? "lt" : k.text.equals(">") ? "gt" : k.text.equals("<=") || k.text.equals("≤") ? "le" : "ge";
					a = cmp(op, a, concat());
					continue;
				}
				if (k.is("contains")) { p++; a = new Ex("HZ.contains(" + a.code + ", " + concat().code + ")", 'b'); continue; }
				// (x begins with y, x ends with y: OpenXTalk's, ignoring case as contains)
				if ((k.is("begins") || k.is("ends")) && p + 1 < t.size() && t.get(p + 1).is("with")) {
					p += 2;
					a = new Ex("HZ.begins_with(" + a.code + ", " + concat().code + ", " + k.is("ends") + ")", 'b');
					continue;
				}
				if (relationIs()) {
					p++;
					boolean not = false;
					if (peek("not") || peek("no")) { not = true; if (peek("not")) p++; }
					if (peek("in")) { p++; Ex b = concat(); a = new Ex((not ? "not " : "") + "HZ.contains(" + b.code + ", " + a.code + ")", 'b'); continue; }
					if (peek("within")) throw new Unsupported("is within (G2)");
					p++; // a, an
					if (p >= t.size()) throw new Unsupported("is a what?");
					String type = t.get(p++).lower;
					if (!IS_A_TYPES.contains(type))
						throw new Unsupported("is a " + type);
					a = new Ex((not ? "not " : "") + "HZ.is_a(" + a.code + ", &\"" + type + "\")", 'b');
					continue;
				}
				break;
			}
			return a;
		}

		Ex concat() throws Unsupported {
			Ex a = additive();
			while (p < t.size() && t.get(p).kind == 'o' && (t.get(p).text.equals("&") || t.get(p).text.equals("&&"))) {
				boolean space = t.get(p++).text.equals("&&");
				Ex b = additive();
				a = new Ex("HZ.cat(" + value(a) + ", " + value(b) + (space ? ", true" : "") + ")", 's');
			}
			return a;
		}

		Ex additive() throws Unsupported {
			Ex a = multiplicative();
			while (p < t.size() && t.get(p).kind == 'o' && (t.get(p).text.equals("+") || t.get(p).text.equals("-"))) {
				boolean plus = t.get(p++).text.equals("+");
				Ex b = multiplicative();
				a = arith(plus ? "+" : "-", plus ? "add" : "sub", a, b);
			}
			return a;
		}

		Ex arith(String op, String fn, Ex a, Ex b) {
			return new Ex("HZ." + fn + "(m, " + num(a) + ", " + num(b) + ")", 'n');
		}

		static boolean isNumber(Ex e) { return e.type == 'n' || e.number != null; }

		Ex multiplicative() throws Unsupported {
			Ex a = power();
			while (p < t.size()) {
				Tok k = t.get(p);
				if (k.kind == 'o' && k.text.equals("*")) { p++; a = arith("*", "mul", a, power()); continue; }
				if (k.kind == 'o' && k.text.equals("/")) { p++; a = arith("/", "div", a, power()); continue; }
				if (k.is("div")) { p++; a = new Ex("HZ.idiv(m, " + num(a) + ", " + num(power()) + ")", 'n'); continue; }
				if (k.is("mod")) { p++; a = new Ex("HZ.mod(m, " + num(a) + ", " + num(power()) + ")", 'n'); continue; }
				break;
			}
			return a;
		}

		/** ^ from right to left, as HyperZebra (2^3^2 = 512) */
		Ex power() throws Unsupported {
			Ex a = unary();
			if (p < t.size() && t.get(p).kind == 'o' && t.get(p).text.equals("^")) { p++; return new Ex("HZ.power(m, " + num(a) + ", " + num(power()) + ")", 'n'); }
			return a;
		}

		Ex unary() throws Unsupported {
			if (peek("not")) { p++; return new Ex("not " + paren(truth(unary())), 'b'); }
			if (p < t.size() && t.get(p).kind == 'o' && t.get(p).text.equals("-")) {
				p++;
				Ex a = unary();
				// (-0.25 is worked out, so the numberFormat writes it: -.25, HyperZebra; a whole number stays one)
				if (a.number != null && a.type == 'n') return new Ex("-" + a.number, 'n', "-" + a.number);
				return new Ex("HZ.neg(m, " + num(a) + ")", 'n');
			}
			if (peek("there")) {
				Ex there = thereIsNode3D();
				if (there != null) return there;
				throw new Unsupported("there is a … (G2)");
			}
			return factor();
		}

		/** there is [not] a model3D …, there is no light3D …: whether the runtime finds the 3D node (null: another kind) */
		Ex thereIsNode3D() throws Unsupported {
			int at = p;
			if (!peekAt(1, "is")) return null;
			p += 2;
			boolean neg = false;
			if (peek("not")) { neg = true; p++; }
			if (peek("no")) { neg = true; p++; }
			else if (peek("a") || peek("an")) p++;
			if (!startsNode3D()) { p = at; return null; }
			return new Ex("(" + node3D(true) + (neg ? " == null)" : " != null)"), 'b');
		}

		/** The 3D nodes a script names (model3D "Boy", bg light3D 2, camera3D id 7): those the runtime finds as HyperZebra does */
		static final Set<String> NODE3D_NODES = Set.of("model3d", "camera3d", "light3d", "emitter3d", "node3d");

		/** Is a 3D node at p (its word, after card or background), with something after the word */
		boolean startsNode3D() {
			int k = p;
			if (k < t.size() && (t.get(k).is("card") || t.get(k).is("cd") || t.get(k).is("background") || t.get(k).is("bkgnd") || t.get(k).is("bg"))) k++;
			return k + 1 < t.size() && NODE3D_NODES.contains(t.get(k).lower);
		}

		/** A 3D node at p as HZ.find_object finds it (quiet: none is no error, for there is a); one in another object (of …,
		 *  in …) is the interpreter's */
		String node3D(boolean quiet) throws Unsupported {
			String layer = "";
			if (peek("card") || peek("cd")) { layer = "card"; p++; }
			else if (peek("background") || peek("bkgnd") || peek("bg")) { layer = "background"; p++; }
			String kind = t.get(p++).lower;
			String by = "key";
			if (peek("id")) { p++; by = "id"; }
			if (p >= t.size()) throw new Unsupported(kind + " without a name");
			Ex key = unary();
			if (peek("of") || peek("in")) throw new Unsupported("a 3D node in another object (the interpreter finds it)");
			return "HZ.find_object(m, \"" + kind + "\", \"" + layer + "\", \"" + by + "\", " + key.code + ", null, " + quiet + ")";
		}

		static String paren(String s) { return s.matches("[\\w.&\"()]+") ? s : "(" + s + ")"; }

		static final Set<String> KEYWORD_CALLS = Set.of("stack", "window", "menu", "of", "to", "with", "in", "within", "a", "for");

		Ex factor() throws Unsupported {
			if (p >= t.size()) throw new Unsupported("a value is missing");
			Tok k = t.get(p);
			if (k.kind == 's') { p++; return elements(new Ex(quote(k.text), 's')); }
			if (k.kind == 'n') { p++; return elements(numberLiteral(k.text)); }
			if (k.kind == 'o') {
				if (k.text.equals("(")) {
					p++;
					Ex e = expression();
					if (!(p < t.size() && t.get(p).text.equals(")"))) throw new Unsupported(") is missing");
					p++;
					return e.type == 'b' ? new Ex("(" + e.code + ")", 'b') : e;
				}
				throw new Unsupported("cannot read " + k.text + " here");
			}
			String w = k.lower;
			// card(7), char(7), number(cards of bg 2): a function of the script's or the word's meaning, as the runtime decides
			// (char (i mod 26 + 1) of x, item (n) to (n + 2) of y: a chunk, whatever function there is, as the interpreter reads it)
			if (p + 1 < t.size() && t.get(p + 1).text.equals("(") && t.get(p + 1).kind == 'o'
					&& (chunkName(w) != null || isObjectWord(w) || KEYWORD_CALLS.contains(w) || w.equals("number"))
					&& !(chunkName(w) != null && chunkAfterParen(p + 1)))
				throw new Unsupported(w + "(…): the interpreter decides");
			if (w.equals("the")) { p++; return the(); }
			if (w.equals("it")) { p++; scope.usesIt = true; return elements(new Ex("it", 'v')); }
			if (w.equals("me")) { p++; return new Ex("HZ.value_of(m, m.me)", 'v'); }
			// target without the: a field's text, else the target's name (HyperCard)
			if (w.equals("target") && variable(w) == null) { p++; return new Ex("HZ.target_value(m)", 'v'); }
			if (w.equals("number") && peekAt(1, "of")) { p++; return numberOf(); }
			// (a parameter or local named msg is that variable: on errorDialog msg)
			if ((w.equals("msg") || w.equals("message") && (peekAt(1, "box") || peekAt(1, "window")))
					&& !(scope.locals.containsKey(w) && !peekAt(1, "box") && !peekAt(1, "window"))) {
				p++;
				if (peek("box") || peek("window")) p++;
				return new Ex("HZ.message_text()", 's');
			}
			// a variable named like a chunk: character = "Rogue" (HyperZebra: probes IT Char Param, Pan Variable Line)
			if (chunkName(w) != null && variable(w) != null && chunkVarEnd(p + 1)) {
				p++;
				scope.used.add(w);
				return new Ex(variable(w), 'v');
			}
			if (chunkName(w) != null || (ORDINALS.contains(w) || w.equals("last") || w.equals("middle") || w.equals("mid") || w.equals("any")) && p + 1 < t.size() && chunkName(t.get(p + 1).lower) != null)
				return chunkExpression();
			// stack, card, bkgnd, window, menu with nothing after them: an unquoted word (HyperCard J-2.3; HyperZebra's
			// BARE_LITERAL_OBJECT_WORDS), a variable by that name first
			if (BARE_LITERALS.contains(w) && bareEnd(p + 1)) {
				p++;
				String held = variable(w);
				if (held != null) { scope.used.add(w); return new Ex(held, 'v'); }
				return new Ex(quote(k.text), 's');
			}
			if (BARE_PART_WORDS.contains(w) && partBareEnd(p + 1)) {
				p++;
				String held = variable(w);
				if (held != null) { scope.used.add(w); return new Ex("HZ.set_or_empty(" + held + ")", 's'); }
				return new Ex("\"\"", 's');
			}
			if (isObjectWord(w) || startsChannel() || (ORDINALS.contains(w) || w.equals("last") || w.equals("next") || w.equals("prev") || w.equals("this")) && p + 1 < t.size() && isObjectWord(t.get(p + 1).lower)) {
				Ex o = object();
				return new Ex("HZ.value_of(m, " + o.code + ")", 'v');
			}
			// a function: name(…) or name of …
			if (p + 1 < t.size() && t.get(p + 1).kind == 'o' && t.get(p + 1).text.equals("(")) return call(k);
			String var = variable(w);
			if (var != null) { p++; scope.used.add(w); return elements(new Ex(var, 'v')); }
			if (scope.globals.contains(w)) { p++; return elements(new Ex("HZ.global(&\"" + w + "\")", 'v')); }
			if (FUNCTIONS.containsKey(w) && FUNCTIONS.get(w) != 0 && peekAt(1, "of")) { p += 2; return function(w, List.of(factorOrChunk().code)); }
			if (CONSTANTS.contains(w)) { p++; return constant(w); }
			// the selection with no "the" is the container (put selection into x)
			if (w.equals("selection")) { p++; return new Ex("HZ.fn(m, &\"selection\", [])", 'v'); }
			// a word that is not a variable is itself, as in HyperCard; after a do of a text made while running, the variable
			// that text may have put into (textsFrom), named further down or nowhere
			p++;
			if (afterTexts() && !scope.members.contains(w)) {
				String held = scope.locals.get(w);
				if (held != null) { scope.used.add(w); return elements(new Ex(held, 'v')); }
				scope.interprets = true;
				return elements(new Ex("_L.get(" + quote(w) + ", " + quote(k.text) + ")", 'v'));
			}
			return elements(new Ex(quote(k.text), 's'));
		}

		/** v[k], d["a"]["b"]: the elements of an array or a dictionary after a value (HZ.element, the interpreter's) */
		Ex elements(Ex base) throws Unsupported {
			while (p < t.size() && t.get(p).kind == 'o' && t.get(p).text.equals("[")) {
				p++;
				Ex key = expression();
				if (!(p < t.size() && t.get(p).kind == 'o' && t.get(p).text.equals("]"))) throw new Unsupported("] is missing");
				p++;
				base = new Ex("HZ.element(m, " + base.code + ", " + key.code + ")", 'v');
			}
			return base;
		}

		/** The ( at i closes before "of" or "to": char (n) of x is a chunk, not a call of char */
		boolean chunkAfterParen(int i) {
			int depth = 0;
			for (int k = i; k < t.size(); k++) {
				Tok c = t.get(k);
				if (c.kind == 'o' && c.text.equals("(")) depth++;
				else if (c.kind == 'o' && c.text.equals(")") && --depth == 0)
					return k + 1 < t.size() && (t.get(k + 1).is("of") || t.get(k + 1).is("to"));
			}
			return false;
		}

		Ex factorOrChunk() throws Unsupported { return unary(); }

		/** A whole number written in the script is a number (HyperZebra: 007 is 7, formatted by the numberFormat); one with a
		 *  point keeps its text (3.0, 12.50) and is a number in arithmetic */
		Ex numberLiteral(String text) {
			String n = text;
			if (n.startsWith(".")) n = "0" + n;
			if (n.endsWith(".")) n = n + "0";
			if (text.matches("[0-9]{1,10}")) {
				long v = Long.parseLong(text);
				if (v <= Integer.MAX_VALUE) return new Ex(Long.toString(v), 'n', Long.toString(v));
			}
			// (1E3: the word as HyperZebra reads it, lower case)
			return new Ex(quote(text.toLowerCase(Locale.ROOT)), 's', n.matches("[0-9]+") ? n + ".0" : n.toLowerCase(Locale.ROOT));
		}

		Ex constant(String w) {
			switch (w) {
				case "empty": return new Ex("\"\"", 's');
				case "true": return new Ex("true", 'b');
				case "false": return new Ex("false", 'b');
				case "space": return new Ex("\" \"", 's');
				case "tab": return new Ex("\"\\t\"", 's');
				case "quote": return new Ex("\"\\\"\"", 's');
				case "comma": return new Ex("\",\"", 's');
				case "return": case "cr": return new Ex("\"\\n\"", 's');
				// (a line feed is not HyperCard's return: "\r" in Godot's text, charToNum 10)
				case "linefeed": return new Ex("\"\\r\"", 's');
				case "colon": return new Ex("\":\"", 's');
				case "semicolon": return new Ex("\";\"", 's');
				case "formfeed": return new Ex("\"\\f\"", 's');
				case "backslash": return new Ex("\"\\\\\"", 's');
				case "slash": return new Ex("\"/\"", 's');
				// (a text, as written; in arithmetic the number, not read from its letters each time)
				case "pi": return new Ex("\"3.14159265358979323846\"", 's', "3.14159265358979323846");
				case "up": case "down": return new Ex(quote(w), 's');
				default: {
					int i = List.of("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten").indexOf(w);
					return new Ex(Integer.toString(i), 'n', Integer.toString(i));
				}
			}
		}

		/** After "the" */
		/** Why a line naming one of a panel's named values (the data "k" of panel …) is the interpreter's */
		static final String PANEL_DATA = "a panel's named value (the interpreter reads it)";

		/** Is the word data at k a Panel Data key's (data "k" of …, data["k"] of …): a key before an "of" (not the data of …) */
		boolean panelData(int k) {
			if (k + 3 >= t.size() || !t.get(k).is("data") || t.get(k + 1).is("of") || t.get(k + 1).is("to")) return false;
			for (int i = k + 2; i + 1 < t.size(); i++) if (t.get(i).is("of")) return true;
			return false;
		}

		Ex the() throws Unsupported {
			if (p >= t.size()) throw new Unsupported("the what?");
			Tok k = t.get(p);
			String w = k.lower;
			if (w.equals("target")) { p++; return new Ex("HZ.target_name(m)", 's'); }
			// the msg, the message box: its text
			if ((w.equals("msg") || w.equals("message")) && !peekAt(1, "of")) {
				p++;
				if (peek("box") || peek("window")) p++;
				return new Ex("HZ.message_text()", 's');
			}
			if (w.equals("number") && peekAt(1, "of")) { p++; return numberOf(); }
			// the data "score" of panel "P", of me: one of a panel's named values (TTalk.reducePanelData), the interpreter's
			if (w.equals("data") && panelData(p)) throw new Unsupported(PANEL_DATA);
			if (ORDINALS.contains(w) || w.equals("last") || w.equals("middle") || w.equals("mid") || w.equals("any")) {
				if (p + 1 < t.size() && chunkName(t.get(p + 1).lower) != null) return chunkExpression();
				Ex o = object();
				return new Ex("HZ.value_of(m, " + o.code + ")", 'v');
			}
			// the [minified|prettified] JSON of v: ArrayToJSON(v)
			if ((w.equals("json") && peekAt(1, "of")) || ((w.equals("minified") || w.equals("prettified")) && peekAt(1, "json"))) {
				p += w.equals("json") ? 1 : 2;
				expect("of");
				return new Ex("HZ.fn(m, &\"arraytojson\", [" + unary().code + ", \"\", " + w.equals("prettified") + "])", 's');
			}
			String adj = "";
			if ((w.equals("short") || w.equals("long") || w.equals("abbr") || w.equals("abbrev") || w.equals("abbreviated") || w.equals("english")) && p + 1 < t.size()) {
				String nx = t.get(p + 1).lower;
				if (nx.equals("name") || nx.equals("id") || nx.equals("number") || nx.equals("date") || nx.equals("time")) {
					adj = w.startsWith("abbr") ? "abbr" : w;
					p++;
					k = t.get(p);
					w = k.lower;
				}
			}
			// OpenXTalk's the effective filename of a stack: its file (HyperZebra's TUtil reads it as the filename)
			if (w.equals("effective") && p + 1 < t.size() && t.get(p + 1).lower.equals("filename")) {
				p++;
				k = t.get(p);
				w = k.lower;
			}
			// OpenXTalk's the working screenRect[s]: the screens without the menu bar and dock (TalkWords joins the words)
			if (w.equals("working") && p + 1 < t.size() && (t.get(p + 1).lower.equals("screenrect") || t.get(p + 1).lower.equals("screenrects"))) {
				p += 2;
				return function("working" + t.get(p - 1).lower, List.of());
			}
			// the name|version of the interpreter: what runs the script (TTalk.interpreterWord)
			if (w.equals("version") && peekAt(1, "of") && peekAt(2, "the") && peekAt(3, "interpreter")) { p += 4; return function(adj.equals("long") ? "longversion" : "xionversion", List.of()); }
			if (w.equals("name") && peekAt(1, "of") && peekAt(2, "the") && peekAt(3, "interpreter")) { p += 4; return function("xionname", List.of()); }
			p++;
			// the userLevel of HyperCard: HyperCard's own property, as with no "of" (HyperCard J-2.3)
			if (peek("of") && (peekAt(1, "hypercard") || peekAt(1, "hyperzebra")) && (p + 2 >= t.size() || t.get(p + 2).kind == 'o' || t.get(p + 2).kind == 'w')) p += 2;
			if (adj.isEmpty() && GAME_FUNCTIONS.contains(w)) {
				// the frameCount, the savedValue of "best": the game's function (HZ.fn gives them)
				if (peek("of")) { p++; return new Ex("HZ.fn(m, &\"" + w + "\", [" + unary().code + "])", 'v'); }
				return new Ex("HZ.fn(m, &\"" + w + "\", [])", 'v');
			}
			// the volume|pan of track … of animation … of this stack (TimelineWords)
			if ((w.equals("volume") || w.equals("pan")) && peek("of") && peekAt(1, "track")) throw new Unsupported(TIMELINE_WORDS);
			if (peek("of") && !(FUNCTIONS.containsKey(w) && FUNCTIONS.get(w) != 0 && !PART_PROPS.contains(w))) {
				// the prop of an object
				p++;
				Ex o = object();
				return new Ex("HZ.get_prop(m, " + o.code + ", &\"" + w + "\"" + (adj.isEmpty() ? "" : ", &\"" + adj + "\"") + ")", 'v');
			}
			if (peek("of") && FUNCTIONS.containsKey(w)) { p++; return function(w, List.of(unary().code)); }
			if (FUNCTIONS.containsKey(w)) return function(adj.isEmpty() ? w : adj + w, List.of());
			if (w.equals("result")) return function("result", List.of());
			if (!GLOBAL_PROPS.contains(w) && !PROPS_NOT_IN_GODOT_YET.containsKey(w) && !NOT_IN_GODOT_YET.containsKey(w)) problem("approximated", currentLine, "the " + k.text + " gives empty in Godot for now");
			return new Ex("HZ.get_global_prop(m, &\"" + w + "\")", 'v');
		}

		Ex call(Tok k) throws Unsupported {
			String w = k.lower;
			// URL ("file:" & f): the URL value, not a function call (the interpreter reads URLs)
			if (w.equals("url") && !ownFunctions.contains(w)) throw new Unsupported("URL " + "values are read by the interpreter");
			// exists(button "OK"), exists(tObj): the interpreter finds the object (in a stack from OpenXTalk the brackets hold an
			// object, before the stack's own handlers: TTalk.evalExistsCalls)
			if (w.equals("exists") && (lazyLogic || !ownFunctions.contains(w))) throw new Unsupported("exists (the interpreter finds the object)");
			p += 2; // name (
			List<String> args = new ArrayList<>();
			if (!(p < t.size() && t.get(p).text.equals(")"))) {
				while (true) {
					args.add(expression().code);
					if (p < t.size() && t.get(p).text.equals(",")) { p++; continue; }
					break;
				}
			}
			if (!(p < t.size() && t.get(p).text.equals(")"))) throw new Unsupported(") is missing after the arguments of " + k.text);
			p++;
			// max("a,b"), max(v): HyperCard reads names in the list as expressions, in the handler's variables
			if ((w.equals("max") || w.equals("min") || w.equals("average") || w.equals("avg") || w.equals("sum")) && args.size() == 1
					&& !numberList(args.get(0)))
				args = List.of(listValues(args.get(0)));
			// matchText(t, p, v1, …): the groups go into the variables, which GDScript cannot do in an expression (the interpreter's)
			if (INTO_VARIABLES.contains(w) && args.size() > 2 && !ownFunctions.contains(w))
				throw new Unsupported(k.text + " with variables to put into");
			if (FUNCTIONS.containsKey(w)) return function(w, args);
			if (!identifier(w)) throw new Unsupported("not a function name: " + k.text);
			// one of HyperZebra's own functions the runtime does not have (unless this script has a function handler of that name)
			if (hzFunctions().contains(w) && !ownFunctions.contains(w) && !GAME_FUNCTIONS.contains(w) && !WORDS3D_FUNCTIONS.contains(w) && !DATA_FUNCTIONS.contains(w)) {
				missingFunction = k.text;
				throw new Unsupported("the function " + k.text + " is not in Godot yet");
			}
			return new Ex("(await HZ.call_function(m, &\"" + k.text + "\", [" + String.join(", ", args) + "]))", 'v');
		}

		Ex function(String w, List<String> args) throws Unsupported {
			if (LATER_FUNCTIONS.contains(w)) {
				if (w.equals("value") && args.size() == 1 && args.get(0).startsWith("\"")) {
					// value of a fixed text: made here
					String text = unquote(args.get(0));
					List<Tok> saved = t; int sp = p;
					t = tokens(text); p = 0;
					try {
						Ex e = expression();
						if (p < t.size()) throw new Unsupported("value(\"" + text + "\")");
						return e;
					} finally { t = saved; p = sp; }
				}
				if (w.equals("value")) throw new Unsupported("value of a text made while running (the small interpreter)");
				// (the runtime has no merge yet: §7.7)
				missingFunction = w;
				throw new Unsupported("the function " + w + " is not in Godot yet");
			}
			// the number functions, with the values they take: HZ.f_sin(m, x), straight to them
			Integer direct = DIRECT_FUNCTIONS.get(w);
			if (direct != null && direct == args.size())
				return new Ex("HZ.f_" + (w.equals("len") ? "length" : w) + "(m, " + String.join(", ", args) + ")", 'v');
			return new Ex("HZ.fn(m, &\"" + w + "\", [" + String.join(", ", args) + "])", 'v');
		}

		/** number of … (after "number") */
		Ex numberOf() throws Unsupported {
			expect("of");
			if (p >= t.size()) throw new Unsupported("the number of what?");
			Tok k = t.get(p);
			String chunk = chunkName(k.lower);
			if (chunk != null && (peekAt(1, "in") || peekAt(1, "of"))) {
				p += 2;
				Ex in = unary();
				return new Ex("HZ.number_of_chunks(m, " + in.code + ", &\"" + chunk + "\")", 'n');
			}
			StringBuilder what = new StringBuilder();
			while (p < t.size() && t.get(p).kind == 'w' && !t.get(p).is("in") && !t.get(p).is("of") && !t.get(p).is("then") && !t.get(p).is("and") && !t.get(p).is("or") && !t.get(p).is("into") && !t.get(p).is("to")) {
				if (what.length() > 0) what.append(' ');
				what.append(t.get(p++).lower);
			}
			String kind = what.toString().replace("cds", "cards").replace("cd ", "card ").replace("bkgnds", "backgrounds").replace("bgs", "backgrounds").replace("bkgnd ", "background ").replace("bg ", "background ").replace("btns", "buttons").replace("flds", "fields");
			if (!Set.of("cards", "backgrounds", "buttons", "fields", "card buttons", "card fields", "background buttons", "background fields", "parts", "card parts", "background parts", "marked cards", "sprites", "card sprites", "background sprites").contains(kind))
				throw new Unsupported("the number of " + what);
			if (peek("of") || peek("in")) throw new Unsupported("the number of " + what + " of another card (G1 counts this one's)");
			return new Ex("HZ.number_of(m, &\"" + kind + "\")", 'n');
		}

		static String chunkName(String w) {
			switch (w) {
				// (byte: LiveCode's chunk of binary data, one character a byte, which HyperZebra's TalkWords.byteChunks makes char)
				case "char": case "character": case "chars": case "characters": case "byte": case "bytes": return "char";
				case "word": case "words": return "word";
				case "item": case "items": return "item";
				case "line": case "lines": return "line";
				default: return null;
			}
		}

		/** char 2 to 3 of x, the last word of x, any item of x */
		Ex chunkExpression() throws Unsupported {
			String[] range = chunkRange();
			expect("of");
			Ex of = unary();
			// (one number that calls a handler: worked out once, char nextRandom(n) of x takes one random number)
			if (range[1] == range[2] && range[1].contains("await "))
				return new Ex("HZ.chunk1(m, " + value(of) + ", &\"" + range[0] + "\", " + range[1] + ")", 's');
			return new Ex("HZ.chunk(m, " + value(of) + ", &\"" + range[0] + "\", " + range[1] + ", " + range[2] + ")", 's');
		}

		/** {kind, from, to}: from and to as GDScript (numbers, or &"last", &"middle", &"any") */
		String[] chunkRange() throws Unsupported {
			if (peek("the")) p++;
			Tok k = t.get(p);
			String special = null;
			int ord = ORDINALS.indexOf(k.lower);
			if (ord >= 0) special = Integer.toString(ord + 1);
			else if (k.is("last")) special = "&\"last\"";
			else if (k.is("middle") || k.is("mid")) special = "&\"middle\"";
			else if (k.is("any")) special = "&\"any\"";
			if (special != null) {
				p++;
				String c = chunkName(t.get(p).lower);
				if (c == null) throw new Unsupported("not a chunk: " + t.get(p).text);
				p++;
				return new String[] {c, special, special};
			}
			String c = chunkName(k.lower);
			if (c == null) throw new Unsupported("not a chunk: " + k.text);
			p++;
			String from = num(chunkIndex());
			String to = from;
			if (peek("to")) { p++; to = num(chunkIndex()); }
			return new String[] {c, from, to};
		}

		Ex chunkIndex() throws Unsupported {
			// a chunk's number is a factor (char x+1 of y means (char x of y)+1? No: HyperCard reads char (x+1)): read to "of"/"to"
			return expressionUntil("of", "to");
		}

		static final Set<String> BARE_LITERALS = Set.of("stack", "card", "cd", "background", "bkgnd", "bg", "window", "menu");
		/** field, button with nothing after them: a variable, empty until put into (HyperZebra: probes Aol Var Button, Arc29 Put Field) */
		static final Set<String> BARE_PART_WORDS = Set.of("field", "fld", "button", "btn");

		/** Does the expression end at token i (the end, an operator, or a word that ends a value: into, then, and…) */
		boolean bareEnd(int i) {
			if (i >= t.size()) return true;
			Tok n = t.get(i);
			if (n.kind == 'o') return !n.text.equals("(");
			return n.kind == 'w' && Set.of("into", "before", "after", "then", "else", "and", "or", "is", "contains", "mod", "div",
				"to").contains(n.lower);
		}

		/** After a chunk word: nothing that could be its number (the end, an operator but ( - +, a word that ends a value) */
		boolean chunkVarEnd(int i) {
			if (i >= t.size()) return true;
			Tok n = t.get(i);
			// (byte with an operator after it is the variable: HyperZebra's byte chunk has "of" after its number)
			if (n.kind == 'o' && i > 0 && (t.get(i - 1).is("byte") || t.get(i - 1).is("bytes"))) return !n.text.equals("(");
			if (n.kind == 'o') return !(n.text.equals("(") || n.text.equals("-") || n.text.equals("+"));
			return n.kind == 'w' && Set.of("into", "before", "after", "then", "else", "and", "or", "is", "contains", "mod", "div").contains(n.lower);
		}

		/** bareEnd for field/button alone: field TO is the field named TO (HyperZebra; probe D Field Named TO) */
		boolean partBareEnd(int i) {
			return bareEnd(i) && !(i < t.size() && t.get(i).is("to"));
		}

		/**
		 * cell c,r of tileLayer2D …, cells c1,r1 to c2,r2 of …, tile n of tileset2D … (TTalk.tileCellObject; TILE-PARTICLE-CAMERA-
		 * RUBY-SPEC-ja.md §3.4): null (nothing read) unless "of" and a tile layer (a tileset for a tile) follow at this level. The
		 * words before "of" (and "to") are values apart by commas, joined with commas when the line runs
		 */
		Ex tileCell(Tok k) throws Unsupported {
			boolean tile = k.is("tile");
			int ofAt = -1, depth = 0;
			for (int i = p + 1; i + 1 < t.size(); i++) {
				Tok x = t.get(i);
				if (x.kind == 's') continue;
				if (x.kind == 'o' && (x.text.equals("(") || x.text.equals("["))) depth++;
				else if (x.kind == 'o' && (x.text.equals(")") || x.text.equals("]"))) depth--;
				else if (depth == 0 && x.is("of") && t.get(i + 1).kind != 's') {
					String n1 = t.get(i + 1).lower, n2 = i + 2 < t.size() && t.get(i + 2).kind != 's' ? t.get(i + 2).lower : "";
					boolean layerWord = n1.equals("tilelayer2d") || Set.of("card", "cd", "background", "bkgnd", "bg").contains(n1) && n2.equals("tilelayer2d");
					if (tile ? n1.equals("tileset2d") : layerWord) { ofAt = i; break; }
				}
			}
			if (ofAt <= p + 1) return null;
			int toAt = -1;
			depth = 0;
			if (k.is("cells")) for (int i = p + 1; i < ofAt; i++) {
				Tok x = t.get(i);
				if (x.kind == 's') continue;
				if (x.kind == 'o' && (x.text.equals("(") || x.text.equals("["))) depth++;
				else if (x.kind == 'o' && (x.text.equals(")") || x.text.equals("]"))) depth--;
				else if (depth == 0 && x.is("to")) { toAt = i; break; }
			}
			String a = valuesJoined(p + 1, toAt > 0 ? toAt : ofAt);
			String b = toAt > 0 ? valuesJoined(toAt + 1, ofAt) : null;
			p = ofAt + 1;
			Ex owner = object();
			return new Ex("HZ.find_object(m, \"" + (tile ? "tile" : "cell") + "\", \"\", \"key\", [" + a + (b != null ? ", " + b : "") + "], "
				+ owner.code + ", false)", 'o');
		}

		/** The values from token s up to (not with) token e, apart by commas, as GDScript joining them with commas */
		String valuesJoined(int s, int e) throws Unsupported {
			if (e <= s) throw new Unsupported("a cell is missing");
			List<Tok> saved = t;
			t = t.subList(0, e);
			p = s;
			try {
				List<String> parts = new ArrayList<>();
				while (true) {
					parts.add("HZ.str_of(" + expression().code + ")");
					if (p < t.size() && t.get(p).kind == 'o' && t.get(p).text.equals(",")) { p++; continue; }
					break;
				}
				if (p < t.size()) throw new Unsupported("cannot read the cell from " + t.get(p) + " on");
				return String.join(" + \",\" + ", parts);
			} finally { t = saved; }
		}

		static boolean isObjectWord(String w) {
			switch (w) {
				case "button": case "btn": case "field": case "fld": case "card": case "cd": case "background": case "bkgnd": case "bg":
				case "part": case "shape": case "stack": case "buttons": case "fields": return true;
				default: return false;
			}
		}

		/** soundChannel "Music", soundChannel 1, soundChannel (x) at p (SOUND-MIXER-SPEC-ja.md §3.3): not the soundChannel, the
		 *  property, nor a variable of that name with an operator after it */
		boolean startsChannel() {
			if (p + 1 >= t.size() || !t.get(p).is("soundchannel") || p > 0 && t.get(p - 1).is("the")) return false;
			Tok n = t.get(p + 1);
			return n.kind == 'o' ? n.text.equals("(") : n.kind != 'w' || !KEYWORD_CALLS.contains(n.lower) && !CHANNEL_ENDS.contains(n.lower);
		}
		static final Set<String> CHANNEL_ENDS = Set.of("into", "after", "before", "then", "else", "and", "or", "is", "contains", "mod", "div", "from", "by", "at");

		/** An object reference as GDScript (an HZ object, or null when there is none) */
		Ex object() throws Unsupported {
			if (p >= t.size()) throw new Unsupported("which object?");
			if (peek("the")) p++;
			Tok k = t.get(p);
			if (k.is("me")) { p++; return new Ex("m.me", 'o'); }
			if (k.is("target")) { p++; return new Ex("m.target", 'o'); }
			if (startsChannel()) { p++; return new Ex("HZ.find_object(m, \"soundchannel\", \"\", \"key\", " + factor().code + ", null, false)", 'o'); }
			String layer = "";
			String ordinal = null;
			int ord = ORDINALS.indexOf(k.lower);
			if (ord >= 0 || k.is("last") || k.is("middle") || k.is("any") || k.is("next") || k.is("prev") || k.is("previous") || k.is("this")) {
				ordinal = ord >= 0 ? Integer.toString(ord + 1) : relative(k.lower);
				p++;
				k = t.get(p);
			}
			if (k.is("stack")) {
				p++;
				if (p < t.size() && !peek("of") && !peek("to") && !peek("then") && !peek("into") && t.get(p).kind != 'o'
					&& !peek("is") && !peek("and") && !peek("or") && !peek("contains") && !peek("with") && !peek("else")) {
					// (stack "2048 Script Viewer": this stack only by its name; another is not there, as the interpreter says)
					Ex name = factor();
					return new Ex("HZ.find_object(m, \"stack\", \"\", \"name\", " + name.code + ", null, false)", 'o');
				}
				return new Ex("HZ.stack_of(m)", 'o');
			}
			if (ordinal == null && (k.is("cell") || k.is("cells") || k.is("tile"))) {
				Ex cell = tileCell(k);
				if (cell != null) return cell;
			}
			// model3D "Boy", card light3D 2, bg model3D (item 1 of w): a 3D node (HZ.find_object, as the interpreter's object)
			if (ordinal == null && startsNode3D()) return new Ex(node3D(false), 'o');
			// (bg template3D 1, card scene3D "View": the interpreter finds them)
			if ((k.is("card") || k.is("cd") || k.is("background") || k.is("bkgnd") || k.is("bg")) && p + 1 < t.size()
				&& NODE3D_WORDS.contains(t.get(p + 1).lower))
				throw new Unsupported("a 3D node (the interpreter finds it)");
			// (panel "Menu", bkgnd panel id 2: a panel, which the interpreter finds)
			if (ordinal == null && (k.is("panel") || (k.is("card") || k.is("cd") || k.is("background") || k.is("bkgnd") || k.is("bg"))
				&& p + 1 < t.size() && t.get(p + 1).is("panel")))
				throw new Unsupported("a panel (the interpreter finds it)");
			if ((k.is("card") || k.is("cd") || k.is("background") || k.is("bkgnd") || k.is("bg")) && p + 1 < t.size()
				&& (t.get(p + 1).is("button") || t.get(p + 1).is("btn") || t.get(p + 1).is("field") || t.get(p + 1).is("fld") || t.get(p + 1).is("part")
					|| t.get(p + 1).is("shape") || t.get(p + 1).is("sprite") || t.get(p + 1).is("emitter2d") || t.get(p + 1).is("picturelayer2d") || t.get(p + 1).is("tilelayer2d"))) {
				layer = k.is("card") || k.is("cd") ? "card" : "background";
				p++;
				k = t.get(p);
			}
			if (k.is("sprite") || k.is("emitter2d") || k.is("picturelayer2d") || k.is("tilelayer2d") || k.is("tileset2d") && layer.isEmpty()) {
				// sprite "Player", card sprite 2, sprite id 1000003, the last sprite (SPRITE-GAMELOOP-SPEC-ja.md §3.4): the card's
				// own, then its background's (HZ.find_object reports one that is not there); emitter2D "Fire" alike
				// (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.2)
				String kind = k.lower;
				p++;
				String by, key;
				if (ordinal != null) {
					if (ordinal.equals("next") || ordinal.equals("prev") || ordinal.equals("this")) throw new Unsupported(ordinal + " " + kind);
					by = "ord";
					key = "\"" + (ordinal.matches("\\d+") ? ORDINALS.get(Integer.parseInt(ordinal) - 1) : ordinal) + "\"";
				} else if (peek("id")) {
					p++;
					by = "id";
					key = factor().code;
				} else {
					by = "key";
					key = factor().code;
				}
				// (of this card, of card id 3001: the card shown's sprites are the ones a script reaches)
				if (peek("of") && p + 1 < t.size() && (t.get(p + 1).is("this") || t.get(p + 1).is("card") || t.get(p + 1).is("cd")
						|| t.get(p + 1).is("background") || t.get(p + 1).is("bkgnd") || t.get(p + 1).is("bg"))) {
					p++;
					object();
				}
				return new Ex("HZ.find_object(m, \"" + kind + "\", \"" + layer + "\", \"" + by + "\", " + key + ", null, false)", 'o');
			}
			if (k.is("button") || k.is("btn") || k.is("field") || k.is("fld") || k.is("part") || k.is("shape")) {
				String type = k.is("button") || k.is("btn") ? "button" : k.is("field") || k.is("fld") ? "field" : k.lower;
				p++;
				String code;
				if (ordinal != null) {
					if (ordinal.equals("next") || ordinal.equals("prev") || ordinal.equals("this")) throw new Unsupported(ordinal + " " + type);
					code = "HZ.part(m, &\"" + type + "\", &\"" + layer + "\", " + (ordinal.matches("\\d+") ? ordinal : "&\"" + ordinal + "\"") + ")";
				} else if (peek("id")) {
					p++;
					code = "HZ.part_id(m, &\"" + type + "\", &\"" + layer + "\", " + factor().code + ")";
				} else {
					// (a quoted number is a name: field "1" is the field named 1, field 1 the first)
					boolean quoted = p < t.size() && t.get(p).kind == 's';
					String key = factor().code;
					code = "HZ.part(m, &\"" + type + "\", &\"" + layer + "\", " + key + (quoted ? ", true" : "") + ")";
				}
				owner();
				return new Ex(code, 'o');
			}
			if (k.is("card") || k.is("cd")) {
				p++;
				if (peek("window")) throw new Unsupported("the card window (the interpreter has the windows)");
				if (ordinal != null) return new Ex("HZ.card_at(m, &\"" + ordinal + "\")", 'o');
				if (peek("id")) { p++; return new Ex("HZ.card_id(m, " + factor().code + ")", 'o'); }
				if (atValueEnd()) return new Ex("HZ.card_at(m, &\"this\")", 'o');
				// (the short name of card k & 1, of card i + 1: HyperCard J-2.3 reads the whole expression as the card's name or
				// number; the interpreter reads it so)
				if (ownerNameJoins()) throw new Unsupported("a card's name joined of values");
				boolean quoted = p < t.size() && t.get(p).kind == 's';
				Ex key = factor();
				owner();
				return new Ex("HZ.card(m, " + key.code + (quoted ? ", true" : "") + ")", 'o');
			}
			if (k.is("background") || k.is("bkgnd") || k.is("bg")) {
				p++;
				if (ordinal != null) {
					if (!ordinal.equals("this")) throw new Unsupported(ordinal + " background");
					return new Ex("HZ.background_of(m)", 'o');
				}
				if (atValueEnd()) return new Ex("HZ.background_of(m)", 'o');
				if (peek("id")) { p++; return new Ex("HZ.background(m, &\"id\", " + factor().code + ")", 'o'); }
				return new Ex("HZ.background(m, &\"\", " + factor().code + ")", 'o');
			}
			if (ordinal != null && ordinal.equals("this")) throw new Unsupported("this " + k.text);
			throw new Unsupported("not an object: " + k.text);
		}

		/** Words that end a card name joined of values (HyperZebra's TTalk.NAME_EXPRESSION_END_WORDS) */
		static final Set<String> NAME_END_WORDS = Set.of("of", "in", "then", "else", "into", "after", "before", "to", "and", "or", "is",
			"contains", "with", "from", "by", "for", "at");
		static final Set<String> JOIN_OPERATORS = Set.of("&", "&&", "+", "-", "*", "/", "^", "div", "mod");
		static final Set<String> NAME_END_OPERATORS = Set.of(",", ")", "=", "<", ">", "<=", ">=", "<>", "≠", "≤", "≥");

		/** Are the tokens from p values joined by operators (k & 1, "_" & X, n + 2, "P" & (X - 1)) up to the end of a name? */
		boolean ownerNameJoins() {
			int k = p, operands = 0;
			while (true) {
				if (k >= t.size()) return false;
				Tok a = t.get(k);
				if (a.kind == 'o' && a.text.equals("(")) {
					int depth = 0;
					for (; k < t.size(); k++) {
						Tok c = t.get(k);
						if (c.kind == 'o' && c.text.equals("(")) depth++;
						else if (c.kind == 'o' && c.text.equals(")") && --depth == 0) break;
					}
					if (k >= t.size()) return false;
				} else if (a.kind == 'o' || a.kind == 'w' && (NAME_END_WORDS.contains(a.lower) || a.is("the") || a.is("id") || a.is("marked"))) return false;
				k++;
				operands++;
				String op = k < t.size() && (t.get(k).kind == 'o' || t.get(k).is("div") || t.get(k).is("mod")) ? t.get(k).lower : "";
				if (!JOIN_OPERATORS.contains(op)) break;
				k++;
			}
			if (operands < 2) return false;
			if (k >= t.size()) return true;
			Tok e = t.get(k);
			return e.kind == 'o' ? NAME_END_OPERATORS.contains(e.text) : e.kind == 'w' && NAME_END_WORDS.contains(e.lower);
		}

		boolean atValueEnd() {
			if (p >= t.size()) return true;
			Tok k = t.get(p);
			return k.kind == 'o' && !k.text.equals("(") || k.is("then") || k.is("to") || k.is("into") || k.is("and") || k.is("or") || k.is("is") || k.is("with") || k.is("else");
		}

		/** "of this card" is fine; another card's parts are G2 */
		void owner() throws Unsupported {
			if (!peek("of")) return;
			if (peekAt(1, "this") && (peekAt(2, "card") || peekAt(2, "cd") || peekAt(2, "background") || peekAt(2, "bkgnd") || peekAt(2, "bg"))) { p += 3; return; }
			if (peekAt(1, "me")) throw new Unsupported("a part of a part");
			throw new Unsupported("a part of another card (G1 reaches the parts of the card shown)");
		}

		// ------------------------------------------------------------------------ values

		String truth(Ex e) { return e.type == 'b' ? e.code : "HZ.truth(m, " + e.code + ")"; }

		/** A value for comparing and joining: a number literal as written */
		String value(Ex e) { return e.code; }

		/** A value for arithmetic */
		String num(Ex e) { return e.number != null ? e.number : e.code; }
	}

	// ------------------------------------------------------------------------------------------------ helpers

	static boolean identifier(String s) {
		if (s == null || s.isEmpty()) return false;
		if (!(Character.isLetter(s.charAt(0)) || s.charAt(0) == '_')) return false;
		for (int i = 1; i < s.length(); i++) { char c = s.charAt(i); if (!(Character.isLetterOrDigit(c) || c == '_')) return false; }
		return true;
	}

	/** A GDScript string literal */
	static String quote(String s) {
		StringBuilder b = new StringBuilder("\"");
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
				case '"': b.append("\\\""); break;
				case '\\': b.append("\\\\"); break;
				case '\n': b.append("\\n"); break;
				case '\r': b.append("\\r"); break;
				case '\t': b.append("\\t"); break;
				default: if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
			}
		}
		return b.append('"').toString();
	}

	static String unquote(String q) {
		String s = q.substring(1, q.length() - 1);
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '\\' && i + 1 < s.length()) {
				char e = s.charAt(++i);
				b.append(e == 'n' ? '\n' : e == 't' ? '\t' : e == 'r' ? '\r' : e);
			} else b.append(c);
		}
		return b.toString();
	}
}
