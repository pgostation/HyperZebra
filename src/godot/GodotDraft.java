import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The GDScript of an author's own Godot project as a draft in HyperZebraTalk (GODOT-INTEROP-SPEC-ja.md §9.4): the common
 * forms made into HyperZebraTalk, every line a comment ("-- "), a line it cannot make kept as "-- [Godot] <the line>" in its
 * place, so the author sees what is left. Nothing of it runs until the author reads it and takes the comment marks off; it
 * is not checked. Handlers go where they would be in HyperZebra: a function a button's pressed signal calls becomes that
 * button's mouseUp, _ready the card's openCard, _physics_process(delta) stepFrame delta.
 */
final class GodotDraft {
	private GodotDraft() {}

	/** What the draft knows of the scene the script is in and of the stack made from the project */
	interface Names {
		/** The object a node (its path from the scene's root, "." the root) became, as a script names it (field "Title"), or null */
		String part(String nodePath);
		/** What a node became: "button", "field", "shape", "sprite", "sound" (part gives the sound's name), "" none */
		String kind(String nodePath);
		/** What play and play stop take for a sound player on a bus of its own ( on soundChannel "Music"), "" none */
		default String channel(String nodePath) { return ""; }
		/** The name of the card a scene (path without res://) became, or null */
		String card(String scenePath);
		/** An autoload of the project by its name (Global): its script's members and functions, or null */
		default Autoload autoload(String name) { return null; }
	}

	/**
	 * An autoload's script as the drafts see it: its members are globals of the stack (Global.score → score, global score)
	 * and its functions handlers of the stack's script (Global.add_points(5) → add_points 5); fns: true when it returns a value
	 */
	record Autoload(Set<String> vars, Map<String, Boolean> fns) {}

	/** What an autoload's script has: its members (var/const at the top) and its functions */
	static Autoload autoload(String gd) {
		Set<String> vars = new java.util.LinkedHashSet<>();
		Map<String, Boolean> fns = new LinkedHashMap<>();
		String fn = null;
		for (Line l : logical(gd)) {
			if (l.text.startsWith("#")) continue;
			if (l.indent == 0) {
				fn = null;
				Matcher f = FUNC.matcher(l.text);
				if (f.matches()) { fn = f.group(1); fns.put(fn, f.group(3).strip().matches("return\\s+\\S.*")); continue; }
				Matcher v = VAR.matcher(l.text);
				if (v.matches() && nodeOf(v.group(4) == null ? "" : v.group(4)) == null) vars.add(v.group(3));
			} else if (fn != null && l.text.matches("return\\s+\\S.*")) fns.put(fn, true);
		}
		return new Autoload(vars, fns);
	}

	/** A signal connected in the scene (its [connection]) or in the script (x.pressed.connect(f)): node paths from the root */
	record Signal(String from, String signal, String to, String method) {}

	/** A draft: its handlers by where they go ("" the script's own object, else the node path of the object), and its counts */
	static final class Draft {
		final LinkedHashMap<String, List<String>> handlers = new LinkedHashMap<>();
		/** The script's lines (not blank, not comments) and how many of them the draft made into HyperZebraTalk */
		int lines, done;
		/** The signals the script connects itself */
		final List<Signal> connects = new ArrayList<>();
		/** Lines kept at the top as they were (signal, enum, class…) */
		final List<String> top = new ArrayList<>();
	}

	/** The HyperZebraTalk message a signal of a node sends in HyperZebra, or null */
	static String message(String signal) {
		switch (signal) {
			case "pressed": case "toggled": case "item_selected": return "mouseUp";
			case "button_down": return "mouseDown";
			case "mouse_entered": return "mouseEnter";
			case "mouse_exited": return "mouseLeave";
			case "text_submitted": return "returnInField";
			case "focus_entered": return "openField";
			case "focus_exited": return "closeField";
			default: return null;
		}
	}

	// ------------------------------------------------------------------------------------------------ reading the script

	private static final class Line {
		final int indent; final String text;
		Line(int indent, String text) { this.indent = indent; this.text = text; }
	}

	private static final class Fn {
		String name; final List<String> params = new ArrayList<>(); final List<Line> body = new ArrayList<>(); boolean returns;
	}

	private static final Pattern FUNC = Pattern.compile("(?:static\\s+)?func\\s+(\\w+)\\s*\\(([^)]*)\\)\\s*(?:->\\s*[\\w\\[\\]., ]+)?\\s*:\\s*(.*)");
	private static final Pattern VAR = Pattern.compile("(@export(?:_\\w+)?(?:\\([^)]*\\))?\\s+|@onready\\s+)?(var|const)\\s+(\\w+)\\s*(?::\\s*[\\w\\[\\]., ]*)?\\s*(?::?=\\s*(.*))?");
	private static final Pattern CONNECT = Pattern.compile("(\\$\"[^\"]+\"|\\$[\\w/]+|%\\w+|\\w+|get_node\\(\\s*\"[^\"]+\"\\s*\\))\\.(\\w+)\\.connect\\(\\s*(?:self\\.)?(\\w+)\\s*\\)");

	/**
	 * The draft of a script on the node at selfPath ("." the scene's root) of a scene whose connections are signals (paths
	 * from the root)
	 */
	static Draft make(String gd, String selfPath, Names names, List<Signal> signals) { return make(gd, selfPath, names, signals, "openCard"); }

	/** ready: the message _ready becomes (openCard; an autoload's: openStack) */
	static Draft make(String gd, String selfPath, Names names, List<Signal> signals, String readyMessage) {
		Draft d = new Draft();
		List<Line> lines = logical(gd);
		LinkedHashMap<String, String> members = new LinkedHashMap<>();
		Map<String, String> aliases = new HashMap<>();
		List<Fn> fns = new ArrayList<>();
		Fn cur = null;
		for (Line l : lines) {
			if (l.text.startsWith("#")) { if (cur != null) cur.body.add(l); continue; }
			d.lines++;
			if (l.indent == 0) {
				cur = null;
				String t = l.text;
				if (t.startsWith("extends") || t.startsWith("class_name") || t.startsWith("@tool") || t.startsWith("@icon")) { d.done++; continue; }
				Matcher f = FUNC.matcher(t);
				if (f.matches()) {
					cur = new Fn();
					cur.name = f.group(1);
					for (String p : f.group(2).split(",")) {
						String n = p.strip();
						int k = n.indexOf(':'); if (k >= 0) n = n.substring(0, k).strip();
						k = n.indexOf('='); if (k >= 0) n = n.substring(0, k).strip();
						if (!n.isEmpty()) cur.params.add(n);
					}
					fns.add(cur);
					d.done++;
					if (!f.group(3).isBlank() && !f.group(3).strip().startsWith("#")) cur.body.add(new Line(1, f.group(3).strip()));
					continue;
				}
				Matcher v = VAR.matcher(t);
				if (v.matches()) {
					String init = v.group(4) == null ? "" : v.group(4).strip();
					String node = nodeOf(init);
					if (node != null) { aliases.put(v.group(3), node); d.done++; continue; }
					members.put(v.group(3), init);
					continue; // (counted when its value is made, in openCard)
				}
				d.top.add(t);
				continue;
			}
			if (cur == null) { d.top.add(l.text); continue; }
			cur.body.add(l);
		}
		Ctx c = new Ctx(selfPath, names, members, aliases, fns);
		// the signals the script connects itself: their lines are done (the handler goes to the node's object)
		for (Fn fn : fns)
			for (java.util.Iterator<Line> it = fn.body.iterator(); it.hasNext(); ) {
				Line l = it.next();
				Matcher m = CONNECT.matcher(l.text);
				if (!m.matches()) continue;
				String from = c.nodePath(m.group(1));
				if (from == null) continue;
				d.connects.add(new Signal(from, m.group(2), selfPath, m.group(3)));
				it.remove();
				d.done++;
			}
		List<Signal> all = new ArrayList<>(signals);
		all.addAll(d.connects);
		// the members' values: made in openCard
		List<String> inits = new ArrayList<>();
		for (Map.Entry<String, String> e : members.entrySet()) {
			if (e.getValue().isEmpty()) { d.done++; continue; }
			if (c.scene(e.getValue()) != null) { d.done++; continue; } // (a scene kept for change_scene_to_packed)
			String x = c.expr(e.getValue());
			if (x != null) { inits.add("put " + x + " into " + name(e.getKey())); d.done++; }
			else inits.add("[Godot] var " + e.getKey() + " = " + e.getValue());
		}
		boolean ready = false;
		for (Fn fn : fns) if (fn.name.equals("_ready")) ready = true;
		if (!inits.isEmpty() && !ready) {
			Fn r = new Fn(); r.name = "_ready"; fns.add(0, r);
		}
		for (Fn fn : fns) {
			List<String> where = new ArrayList<>();
			List<String> msgs = new ArrayList<>();
			for (Signal s : all) {
				if (!s.method.equals(fn.name) || !same(s.to, selfPath)) continue;
				String msg = message(s.signal);
				String k = names.kind(s.from);
				if (msg == null || k == null || k.isEmpty() || k.equals("sound")) continue;
				where.add(s.from); msgs.add(msg);
			}
			for (Line l : fn.body) if (!l.text.startsWith("#") && l.text.matches("return\\s+\\S.*")) fn.returns = true;
			if (where.isEmpty()) {
				String handler, params;
				switch (fn.name) {
					case "_ready": handler = readyMessage; params = ""; break;
					case "_process": handler = "idle"; params = ""; break;
					case "_physics_process": handler = "stepFrame"; params = fn.params.isEmpty() ? "dt" : name(fn.params.get(0)); break;
					default: handler = name(fn.name); params = String.join(", ", fn.params.stream().map(GodotDraft::name).toList());
				}
				List<String> body = c.body(fn, handler, d, fn.name.equals("_ready") ? inits : List.of());
				add(d, "", handler, params, fn.returns, body, c);
			} else {
				// (a handler of a signal: one for each object, the lines made once; the signal's value from the object)
				List<String> body = null;
				for (int i = 0; i < where.size(); i++) {
					if (body == null) {
						List<String> first = new ArrayList<>();
						String sig = "";
						for (Signal s : all) if (s.method.equals(fn.name) && s.from.equals(where.get(i))) sig = s.signal;
						if (!fn.params.isEmpty()) {
							String v = sig.equals("toggled") ? "the hilite of me" : sig.equals("text_submitted") || sig.equals("text_changed") ? "me"
								: sig.equals("item_selected") ? "the selectedLine of me - 1" : null;
							if (v != null) first.add("put " + v + " into " + name(fn.params.get(0)));
						}
						body = c.body(fn, msgs.get(i), d, first);
					}
					add(d, where.get(i), msgs.get(i), "", false, body, c);
				}
			}
		}
		return d;
	}

	private static void add(Draft d, String where, String handler, String params, boolean function, List<String> body, Ctx c) {
		List<String> out = d.handlers.computeIfAbsent(where, k -> new ArrayList<>());
		if (!out.isEmpty()) out.add("");
		out.add((function ? "function " : "on ") + handler + (params.isEmpty() ? "" : " " + params));
		Set<String> used = new java.util.TreeSet<>();
		Set<String> globals = new java.util.LinkedHashSet<>(c.members.keySet());
		globals.addAll(c.autoVars);
		for (String l : body) for (String m : globals) if (Pattern.compile("(?<![\\w\"])" + Pattern.quote(name(m)) + "(?![\\w\"])").matcher(l).find()) used.add(name(m));
		if (!used.isEmpty()) out.add("  global " + String.join(", ", used));
		out.addAll(body);
		out.add("end " + handler);
	}

	/** The script's lines with their indents (tabs, or the step of the first indented line in spaces), a statement continued over lines joined */
	private static List<Line> logical(String gd) {
		List<Line> out = new ArrayList<>();
		String[] raw = gd.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
		int step = 0;
		for (int i = 0; i < raw.length; i++) {
			String s = raw[i];
			if (s.isBlank()) continue;
			int tabs = 0, spaces = 0, k = 0;
			while (k < s.length() && (s.charAt(k) == '\t' || s.charAt(k) == ' ')) { if (s.charAt(k) == '\t') tabs++; else spaces++; k++; }
			if (spaces > 0 && step == 0) step = spaces;
			int indent = tabs + (step == 0 ? 0 : spaces / step);
			StringBuilder t = new StringBuilder(s.strip());
			// (open brackets, or a line ending in a backslash: the statement goes on)
			while (i + 1 < raw.length && (depth(t) > 0 || t.toString().endsWith("\\"))) {
				if (t.toString().endsWith("\\")) t.setLength(t.length() - 1);
				t.append(' ').append(raw[++i].strip());
			}
			String text = t.toString();
			int hash = commentAt(text);
			if (hash > 0) text = text.substring(0, hash).strip();
			out.add(new Line(indent, text));
		}
		return out;
	}

	private static int depth(CharSequence s) {
		int d = 0; char q = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (q != 0) { if (c == '\\') i++; else if (c == q) q = 0; continue; }
			if (c == '"' || c == '\'') q = c;
			else if (c == '#') break;
			else if (c == '(' || c == '[' || c == '{') d++;
			else if (c == ')' || c == ']' || c == '}') d--;
		}
		return d;
	}

	/** Where a comment starts in a line (not in a string), or -1 */
	private static int commentAt(String s) {
		char q = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (q != 0) { if (c == '\\') i++; else if (c == q) q = 0; continue; }
			if (c == '"' || c == '\'') q = c;
			else if (c == '#') return i;
		}
		return -1;
	}

	/** The node path a value names ($Label, $"A B", %Unique, get_node("x")), or null */
	static String nodeOf(String v) {
		v = v.strip();
		Matcher m = Pattern.compile("\\$\"([^\"]+)\"|\\$([\\w/]+)|%(\\w+)|get_node\\(\\s*\"([^\"]+)\"\\s*\\)").matcher(v);
		if (!m.matches()) return null;
		if (m.group(1) != null) return m.group(1);
		if (m.group(2) != null) return m.group(2);
		if (m.group(3) != null) return "%" + m.group(3);
		return m.group(4);
	}

	/** Words of HyperZebraTalk a GDScript name cannot stay as */
	private static final java.util.Set<String> WORDS = java.util.Set.of("on", "end", "if", "then", "else", "repeat", "exit", "next", "pass", "return",
		"global", "local", "function", "it", "me", "the", "of", "in", "into", "to", "put", "get", "set", "is", "not", "and", "or", "div", "mod",
		"card", "cd", "field", "fld", "button", "btn", "stack", "background", "bg", "msg", "result", "target", "answer", "ask", "go", "with",
		"while", "until", "for", "each", "down", "send", "do", "empty", "quote", "space", "tab", "true", "false", "up", "sprite", "shape");

	/** A GDScript name as a HyperZebraTalk one (no leading underscores; a word of the language: gd before it) */
	static String name(String n) {
		String s = n.replaceFirst("^_+", "");
		if (s.isEmpty()) return "godot";
		return WORDS.contains(s.toLowerCase(Locale.ROOT)) ? "gd" + Character.toUpperCase(s.charAt(0)) + s.substring(1) : s;
	}

	static boolean same(String a, String b) {
		return norm(a).equals(norm(b));
	}

	private static String norm(String p) { return p == null || p.isEmpty() || p.equals(".") ? "." : p.startsWith("./") ? p.substring(2) : p; }

	// ------------------------------------------------------------------------------------------------ making lines

	/** What the lines of one script are made with */
	private static final class Ctx {
		final String self; final Names names; final Map<String, String> members, aliases; final Map<String, Fn> fns = new HashMap<>();
		/** The autoloads' members the script uses (globals in HyperZebra) */
		final Set<String> autoVars = new java.util.TreeSet<>();

		/** An autoload's member (Global.score) as the global it is in HyperZebra, or null */
		String autoVar(String owner, String member) {
			Autoload a = names.autoload(owner);
			if (a == null || !a.vars().contains(member)) return null;
			autoVars.add(member);
			return name(member);
		}
		Ctx(String self, Names names, Map<String, String> members, Map<String, String> aliases, List<Fn> fns) {
			this.self = self; this.names = names; this.members = members; this.aliases = aliases;
			for (Fn f : fns) this.fns.put(f.name, f);
		}

		/** A node reference of the script ($X, alias, %X) as a path from the scene's root, or null */
		String nodePath(String ref) {
			String p = aliases.containsKey(ref) ? aliases.get(ref) : nodeOf(ref);
			if (p == null) return null;
			if (p.startsWith("%")) return p; // (a unique name: the import knows it)
			String base = norm(self);
			List<String> parts = new ArrayList<>();
			if (!base.equals(".") && !p.startsWith("/")) for (String s : base.split("/")) parts.add(s);
			for (String s : p.split("/")) {
				if (s.isEmpty() || s.equals(".")) continue;
				if (s.equals("..")) { if (!parts.isEmpty()) parts.remove(parts.size() - 1); else return null; }
				else parts.add(s);
			}
			return parts.isEmpty() ? "." : String.join("/", parts);
		}

		/** A scene a value names (preload/load("res://….tscn"), "res://….tscn", a member holding one): its path, or null */
		String scene(String v) {
			v = v.strip();
			if (members.containsKey(v)) v = members.get(v).strip();
			Matcher m = Pattern.compile("(?:pre)?load\\(\\s*\"res://([^\"]+\\.tscn)\"\\s*\\)|\"res://([^\"]+\\.tscn)\"").matcher(v);
			if (!m.matches()) return null;
			return m.group(1) != null ? m.group(1) : m.group(2);
		}

		/** The lines of a function's body as the body of the handler */
		List<String> body(Fn fn, String handler, Draft d, List<String> first) {
			List<String> out = new ArrayList<>();
			for (String s : first) out.add("  " + s);
			// open blocks: their indent and what ends them ("if", "repeat", "" nothing: the Godot line was kept)
			List<int[]> open = new ArrayList<>();
			List<String> kinds = new ArrayList<>();
			int base = 1;
			for (Line l : fn.body) {
				int ind = Math.max(0, l.indent - base);
				String t = l.text;
				boolean cont = t.startsWith("elif ") || t.equals("else:") || t.startsWith("else:");
				while (!open.isEmpty()) {
					int top = open.get(open.size() - 1)[0];
					String k = kinds.get(kinds.size() - 1);
					if (ind > top) break;
					if (ind == top && cont && k.equals("if")) break;
					if (ind == top && cont && k.isEmpty()) break;
					open.remove(open.size() - 1); kinds.remove(kinds.size() - 1);
					if (!k.isEmpty()) out.add(pad(top + 1) + "end " + k);
				}
				if (t.startsWith("#")) { out.add(pad(ind + 1) + "-- " + t.substring(1).strip()); continue; }
				String[] r = statement(t, handler, fn);
				if (r != null) {
					d.done++;
					if (r[0].isEmpty()) continue;
					out.add(pad(ind + 1) + r[0]);
					if (r[1] != null) {
						if (cont && !open.isEmpty() && open.get(open.size() - 1)[0] == ind) continue; // (else if / else: the if goes on)
						open.add(new int[] {ind}); kinds.add(r[1]);
					}
				} else {
					out.add(pad(ind + 1) + "[Godot] " + t);
					if (t.endsWith(":") && !(cont && !open.isEmpty() && open.get(open.size() - 1)[0] == ind)) { open.add(new int[] {ind}); kinds.add(""); }
				}
			}
			for (int i = open.size() - 1; i >= 0; i--) if (!kinds.get(i).isEmpty()) out.add(pad(open.get(i)[0] + 1) + "end " + kinds.get(i));
			return out;
		}

		/** A statement made: {line, the block it opens or null} ("" line: nothing to write); null when it cannot be */
		String[] statement(String t, String handler, Fn fn) {
			Matcher m;
			if (t.equals("pass")) return new String[] {"", null};
			if (t.equals("return")) return new String[] {"exit " + handler, null};
			if ((m = Pattern.compile("return\\s+(.+)").matcher(t)).matches()) { String x = expr(m.group(1)); return x == null ? null : new String[] {"return " + x, null}; }
			if (t.equals("break")) return new String[] {"exit repeat", null};
			if (t.equals("continue")) return new String[] {"next repeat", null};
			if ((m = Pattern.compile("print\\((.*)\\)").matcher(t)).matches()) {
				List<String> a = args(m.group(1));
				if (a == null) return null;
				List<String> xs = new ArrayList<>();
				for (String s : a) { String x = expr(s); if (x == null) return null; xs.add(x); }
				return new String[] {"put " + (xs.isEmpty() ? "empty" : String.join(" & ", xs)) + " into msg", null};
			}
			if ((m = Pattern.compile("(if|elif|while)\\s+(.+?):\\s*(.*)").matcher(t)).matches() && depth(m.group(2)) == 0) {
				String c = expr(m.group(2));
				if (c == null) return null;
				String kw = m.group(1).equals("while") ? "repeat while " : m.group(1).equals("elif") ? "else if " : "if ";
				String then = m.group(1).equals("while") ? "" : " then";
				if (!m.group(3).isBlank()) {
					if (m.group(1).equals("while")) return null;
					String[] s = statement(m.group(3).strip(), handler, fn);
					return s == null || s[1] != null || s[0].isEmpty() ? null : new String[] {kw + c + then + " " + s[0], null};
				}
				return new String[] {kw + c + then, m.group(1).equals("while") ? "repeat" : "if"};
			}
			if (t.equals("else:")) return new String[] {"else", "if"};
			if ((m = Pattern.compile("for\\s+(\\w+)\\s+in\\s+range\\((.*)\\)\\s*:").matcher(t)).matches()) {
				List<String> a = args(m.group(2));
				if (a == null || a.isEmpty() || a.size() > 2) return null;
				String from = a.size() == 2 ? expr(a.get(0)) : "0", to = expr(a.get(a.size() - 1));
				if (from == null || to == null) return null;
				return new String[] {"repeat with " + name(m.group(1)) + " = " + from + " to " + minusOne(to), "repeat"};
			}
			if ((m = Pattern.compile("await\\s+get_tree\\(\\)\\.create_timer\\((.+)\\)\\.timeout").matcher(t)).matches()) {
				String x = expr(m.group(1));
				return x == null ? null : new String[] {"wait " + x + " seconds", null};
			}
			if ((m = Pattern.compile("get_tree\\(\\)\\.change_scene_to_(?:file|packed)\\((.+)\\)").matcher(t)).matches()) {
				String sc = scene(m.group(1));
				String card = sc == null ? null : names.card(sc);
				return card == null ? null : new String[] {"go card " + quote(card), null};
			}
			if ((m = Pattern.compile("var\\s+(\\w+)\\s*(?::\\s*[\\w\\[\\]., ]*)?\\s*(?::?=\\s*(.+))?").matcher(t)).matches()) {
				if (m.group(2) == null) return new String[] {"put empty into " + name(m.group(1)), null};
				String x = expr(m.group(2));
				return x == null ? null : new String[] {"put " + x + " into " + name(m.group(1)), null};
			}
			if ((m = Pattern.compile("(.+?)\\.(show|hide)\\(\\)").matcher(t)).matches()) {
				String ref = part(m.group(1));
				return ref == null ? null : new String[] {m.group(2) + " " + ref, null};
			}
			if ((m = Pattern.compile("(.+?)\\.restart\\(\\)").matcher(t)).matches()) {
				// (particles sent out again from the start: an emitter2D's start)
				String p = nodePath(m.group(1));
				return p == null || !"emitter2D".equals(names.kind(p)) ? null : new String[] {"start " + names.part(p), null};
			}
			if ((m = Pattern.compile("(.+?)\\.emitting\\s*=\\s*(true|false)").matcher(t)).matches()) {
				String p = nodePath(m.group(1));
				return p == null || !"emitter2D".equals(names.kind(p)) ? null : new String[] {(m.group(2).equals("true") ? "start " : "stop ") + names.part(p), null};
			}
			if ((m = Pattern.compile("(.+?)\\.(play|stop)\\(\\)").matcher(t)).matches()) {
				String p = nodePath(m.group(1));
				if (p == null || !"sound".equals(names.kind(p))) return null;
				return new String[] {(m.group(2).equals("play") ? "play " + quote(names.part(p)) : "play stop") + names.channel(p), null};
			}
			if ((m = Pattern.compile("(.+?)\\s*([-+*/]?=)\\s*(.+)").matcher(t)).matches() && !m.group(1).contains("(") && !m.group(2).equals("==") && !m.group(3).startsWith("=")) {
				String target = m.group(1).strip(), op = m.group(2);
				String x = expr(m.group(3));
				if (x == null) return null;
				Matcher p = Pattern.compile("(.+)\\.position\\.([xy])").matcher(target);
				if (p.matches()) {
					String path = nodePath(p.group(1));
					String ref = path == null ? null : names.part(path), kind = path == null ? "" : names.kind(path);
					String now = ref == null ? null : position(ref, kind, p.group(2));
					if (now == null) return null;
					String to = switch (op) {
						case "=" -> x;
						case "+=" -> now + " + " + x;
						case "-=" -> now + " - (" + x + ")";
						case "*=" -> now + " * (" + x + ")";
						case "/=" -> now + " / (" + x + ")";
						default -> null;
					};
					if (to == null) return null;
					if (kind.equals("sprite")) {
						String other = position(ref, kind, p.group(2).equals("x") ? "y" : "x");
						return new String[] {"set the loc of " + ref + " to " + (p.group(2).equals("x") ? to + ", " + other : other + ", " + to), null};
					}
					return new String[] {"set the " + (p.group(2).equals("x") ? "left" : "top") + " of " + ref + " to " + to, null};
				}
				p = Pattern.compile("(.+)\\.(text|visible)").matcher(target);
				if (p.matches()) {
					String path = nodePath(p.group(1));
					String ref = path == null ? null : names.part(path), kind = path == null ? "" : names.kind(path);
					if (ref == null) return null;
					if (p.group(2).equals("visible")) {
						if (!op.equals("=")) return null;
						if (x.equals("true")) return new String[] {"show " + ref, null};
						if (x.equals("false")) return new String[] {"hide " + ref, null};
						return new String[] {"set the visible of " + ref + " to " + x, null};
					}
					if (kind.equals("field")) {
						if (op.equals("=")) return new String[] {"put " + x + " into " + ref, null};
						if (op.equals("+=")) return new String[] {"put " + x + " after " + ref, null};
						return null;
					}
					if (kind.equals("button") && op.equals("=")) return new String[] {"set the name of " + ref + " to " + x, null};
					return null;
				}
				String v = target.startsWith("self.") ? target.substring(5) : target;
				Matcher g = Pattern.compile("(\\w+)\\.(\\w+)").matcher(v);
				if (g.matches()) { v = autoVar(g.group(1), g.group(2)); if (v == null) return null; }
				else if (!v.matches("[A-Za-z_]\\w*")) return null;
				else v = name(v);
				switch (op) {
					case "=": return new String[] {"put " + x + " into " + v, null};
					case "+=": return new String[] {"add " + x + " to " + v, null};
					case "-=": return new String[] {"subtract " + x + " from " + v, null};
					case "*=": return new String[] {"multiply " + v + " by " + x, null};
					case "/=": return new String[] {"divide " + v + " by " + x, null};
					default: return null;
				}
			}
			if ((m = Pattern.compile("(\\w+)\\.(\\w+)\\((.*)\\)").matcher(t)).matches() && names.autoload(m.group(1)) != null
				&& names.autoload(m.group(1)).fns().containsKey(m.group(2))) {
				List<String> a = args(m.group(3));
				if (a == null) return null;
				List<String> xs = new ArrayList<>();
				for (String s : a) { String x = expr(s); if (x == null) return null; xs.add(x); }
				String n = name(m.group(2));
				return new String[] {names.autoload(m.group(1)).fns().get(m.group(2)) ? "get " + n + "(" + String.join(", ", xs) + ")"
					: n + (xs.isEmpty() ? "" : " " + String.join(", ", xs)), null};
			}
			if ((m = Pattern.compile("(?:self\\.)?(\\w+)\\((.*)\\)").matcher(t)).matches() && fns.containsKey(m.group(1))) {
				List<String> a = args(m.group(2));
				if (a == null) return null;
				List<String> xs = new ArrayList<>();
				for (String s : a) { String x = expr(s); if (x == null) return null; xs.add(x); }
				Fn f = fns.get(m.group(1));
				boolean returns = false;
				for (Line l : f.body) if (l.text.matches("return\\s+\\S.*")) returns = true;
				String n = name(m.group(1));
				return new String[] {returns ? "get " + n + "(" + String.join(", ", xs) + ")" : n + (xs.isEmpty() ? "" : " " + String.join(", ", xs)), null};
			}
			return null;
		}

		/**
		 * Where a node's object is, x or y, as HyperZebraTalk says it: a sprite's position is its loc (as a centred Sprite2D's),
		 * a Control's its top left; null when it is neither
		 */
		static String position(String ref, String kind, String xy) {
			if (kind.equals("sprite")) return "item " + (xy.equals("x") ? 1 : 2) + " of the loc of " + ref;
			if (kind.equals("button") || kind.equals("field")) return "the " + (xy.equals("x") ? "left" : "top") + " of " + ref;
			return null;
		}

		/** A node's object ($X, alias…) as a script names it, or null */
		String part(String ref) {
			String p = nodePath(ref);
			if (p == null) return null;
			String k = names.kind(p);
			return k == null || k.isEmpty() || k.equals("sound") ? null : names.part(p);
		}

		// -------------------------------------------------------------------------------------------- expressions

		/** An expression made, or null */
		String expr(String e) {
			List<String> toks = lex(e);
			if (toks == null) return null;
			int[] at = {0};
			boolean[] text = {false};
			String x = binary(toks, at, 0, text);
			return x == null || at[0] != toks.size() ? null : x;
		}

		private static final String[][] LEVELS = {{"or", "||"}, {"and", "&&"}, {"==", "!=", "<", ">", "<=", ">="}, {"+", "-"}, {"*", "/", "%"}, {"**"}};

		private String binary(List<String> t, int[] at, int level, boolean[] text) {
			if (level == LEVELS.length) return unary(t, at, text);
			boolean[] lt = {false};
			String left = binary(t, at, level + 1, lt);
			if (left == null) return null;
			while (at[0] < t.size() && java.util.Arrays.asList(LEVELS[level]).contains(t.get(at[0]))) {
				String op = t.get(at[0]++);
				boolean[] rt = {false};
				String right = binary(t, at, level + 1, rt);
				if (right == null) return null;
				String o;
				switch (op) {
					case "||": o = "or"; break;
					case "&&": o = "and"; break;
					case "==": o = "="; break;
					case "!=": o = "<>"; break;
					case "%": o = "mod"; break;
					case "**": o = "^"; break;
					case "+": o = lt[0] || rt[0] ? "&" : "+"; break;
					default: o = op;
				}
				if (o.equals("&")) lt[0] = true;
				left = left + " " + o + " " + right;
			}
			text[0] = lt[0];
			return left;
		}

		private String unary(List<String> t, int[] at, boolean[] text) {
			if (at[0] >= t.size()) return null;
			String s = t.get(at[0]);
			if (s.equals("not") || s.equals("!")) { at[0]++; String x = unary(t, at, new boolean[1]); return x == null ? null : "not " + x; }
			if (s.equals("-")) { at[0]++; String x = unary(t, at, new boolean[1]); return x == null ? null : "-" + x; }
			return primary(t, at, text);
		}

		private String primary(List<String> t, int[] at, boolean[] text) {
			String s = t.get(at[0]++);
			char c = s.charAt(0);
			if (c == '"') { text[0] = true; return s; }
			if (Character.isDigit(c) || c == '.') return s;
			if (s.equals("(")) {
				String x = binary(t, at, 0, text);
				if (x == null || at[0] >= t.size() || !t.get(at[0]).equals(")")) return null;
				at[0]++;
				return "(" + x + ")";
			}
			if (c == '$' || c == '%' || s.equals("get_node") || aliases.containsKey(s)) {
				String ref = s;
				if (s.equals("get_node")) {
					if (at[0] + 2 >= t.size() || !t.get(at[0]).equals("(") || t.get(at[0] + 1).charAt(0) != '"' || !t.get(at[0] + 2).equals(")")) return null;
					ref = "get_node(" + t.get(at[0] + 1) + ")"; at[0] += 3;
				}
				if (at[0] + 1 >= t.size() || !t.get(at[0]).equals(".")) return null;
				String prop = t.get(at[0] + 1);
				at[0] += 2;
				String p = nodePath(ref);
				String r = p == null ? null : names.part(p), k = p == null ? "" : names.kind(p);
				if (r == null) return null;
				if (prop.equals("visible")) return "the visible of " + r;
				if (prop.equals("position") && at[0] + 1 < t.size() && t.get(at[0]).equals(".") && t.get(at[0] + 1).matches("[xy]")) {
					at[0] += 2;
					return position(r, k, t.get(at[0] - 1));
				}
				if (prop.equals("text")) { text[0] = true; return k.equals("field") ? r : k.equals("button") ? "the name of " + r : null; }
				return null;
			}
			if (!Character.isLetter(c) && c != '_') return null;
			// a name: a call, Input's, a member or a local
			if (s.equals("Input") && at[0] + 2 < t.size() && t.get(at[0]).equals(".")) {
				String f = t.get(at[0] + 1);
				at[0] += 2;
				List<String> a = callArgs(t, at);
				if (a == null || a.size() != 1) return null;
				String fn = f.equals("is_action_pressed") ? "actionHeld" : f.equals("is_action_just_pressed") ? "actionPressed"
					: f.equals("is_action_just_released") ? "actionReleased" : f.equals("is_key_pressed") ? "keyHeld" : null;
				if (fn == null) return null;
				String arg = a.get(0).strip();
				if (fn.equals("keyHeld")) { arg = key(arg); if (arg == null) return null; return fn + "(" + quote(arg) + ")"; }
				String x = expr(arg);
				return x == null ? null : fn + "(" + x + ")";
			}
			if (s.equals("self") && at[0] + 1 < t.size() && t.get(at[0]).equals(".")) { at[0]++; return primary(t, at, text); }
			if (names.autoload(s) != null && at[0] + 1 < t.size() && t.get(at[0]).equals(".")) {
				Autoload al = names.autoload(s);
				String mem = t.get(at[0] + 1);
				at[0] += 2;
				if (at[0] < t.size() && t.get(at[0]).equals("(")) {
					if (!Boolean.TRUE.equals(al.fns().get(mem))) return null;
					List<String> a = callArgs(t, at);
					if (a == null) return null;
					List<String> xs = new ArrayList<>();
					for (String x : a) { String y = expr(x); if (y == null) return null; xs.add(y); }
					return name(mem) + "(" + String.join(", ", xs) + ")";
				}
				if (at[0] < t.size() && (t.get(at[0]).equals(".") || t.get(at[0]).equals("["))) return null;
				return autoVar(s, mem);
			}
			if (at[0] < t.size() && t.get(at[0]).equals("(")) {
				List<String> a = callArgs(t, at);
				if (a == null) return null;
				List<String> xs = new ArrayList<>();
				for (String x : a) { String y = expr(x); if (y == null) return null; xs.add(y); }
				switch (s) {
					case "str": text[0] = true; return xs.size() == 1 ? xs.get(0) : null;
					case "float": return xs.size() == 1 ? xs.get(0) : null;
					case "int": return xs.size() == 1 ? "trunc(" + xs.get(0) + ")" : null;
					case "abs": case "round": case "sqrt": case "sin": case "cos": case "tan": case "min": case "max": case "floor": case "ceil":
						return s + "(" + String.join(", ", xs) + ")";
					case "pow": return xs.size() == 2 ? "(" + xs.get(0) + " ^ " + xs.get(1) + ")" : null;
					case "len": return xs.size() == 1 ? "length(" + xs.get(0) + ")" : null;
					case "randi_range": return xs.size() == 2 ? "(random(" + xs.get(1) + " - " + xs.get(0) + " + 1) + " + xs.get(0) + " - 1)" : null;
					case "randf": return xs.isEmpty() ? "(random(10000) / 10000)" : null;
					case "clamp": return xs.size() == 3 ? "max(" + xs.get(1) + ", min(" + xs.get(2) + ", " + xs.get(0) + "))" : null;
					case "lerp": return xs.size() == 3 ? "(" + xs.get(0) + " + (" + xs.get(1) + " - " + xs.get(0) + ") * " + xs.get(2) + ")" : null;
					default:
						if (fns.containsKey(s)) return name(s) + "(" + String.join(", ", xs) + ")";
						return null;
				}
			}
			if (at[0] < t.size() && (t.get(at[0]).equals(".") || t.get(at[0]).equals("["))) return null;
			switch (s) {
				case "true": case "false": return s;
				case "null": return "empty";
				case "PI": return "pi";
				case "TAU": return "(2 * pi)";
				case "and": case "or": case "in": case "is": case "if": case "else": return null;
				default: return name(s);
			}
		}

		/** At "(": the call's arguments as texts, after the ")" */
		private List<String> callArgs(List<String> t, int[] at) {
			if (at[0] >= t.size() || !t.get(at[0]).equals("(")) return null;
			int d = 0;
			StringBuilder cur = new StringBuilder();
			List<String> out = new ArrayList<>();
			for (int i = at[0]; i < t.size(); i++) {
				String s = t.get(i);
				if (s.equals("(") || s.equals("[") || s.equals("{")) { d++; if (d == 1) continue; }
				if (s.equals(")") || s.equals("]") || s.equals("}")) {
					d--;
					if (d == 0) {
						if (cur.length() > 0 || !out.isEmpty()) out.add(cur.toString());
						at[0] = i + 1;
						return out;
					}
				}
				if (d == 1 && s.equals(",")) { out.add(cur.toString()); cur.setLength(0); continue; }
				if (cur.length() > 0) cur.append(' ');
				cur.append(s);
			}
			return null;
		}
	}

	/** The arguments of a call's text (between its brackets), or null */
	static List<String> args(String s) {
		List<String> out = new ArrayList<>();
		if (s.isBlank()) return out;
		int d = 0; char q = 0; int from = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (q != 0) { if (c == '\\') i++; else if (c == q) q = 0; continue; }
			if (c == '"' || c == '\'') q = c;
			else if (c == '(' || c == '[' || c == '{') d++;
			else if (c == ')' || c == ']' || c == '}') d--;
			else if (c == ',' && d == 0) { out.add(s.substring(from, i).strip()); from = i + 1; }
		}
		if (d != 0 || q != 0) return null;
		out.add(s.substring(from).strip());
		return out;
	}

	/** The tokens of an expression (strings made "…"), or null when it has what a draft does not make (a string with a " in it) */
	static List<String> lex(String e) {
		List<String> out = new ArrayList<>();
		int i = 0, n = e.length();
		while (i < n) {
			char c = e.charAt(i);
			if (Character.isWhitespace(c)) { i++; continue; }
			if (c == '"' || c == '\'') {
				StringBuilder b = new StringBuilder();
				int j = i + 1;
				for (; j < n && e.charAt(j) != c; j++) {
					char x = e.charAt(j);
					if (x == '\\') return null; // (escapes: kept as the Godot line)
					b.append(x);
				}
				if (j >= n || b.indexOf("\"") >= 0) return null;
				out.add("\"" + b + "\"");
				i = j + 1;
				continue;
			}
			if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(e.charAt(i + 1)))) {
				int j = i;
				if (c == '0' && i + 1 < n && (e.charAt(i + 1) == 'x' || e.charAt(i + 1) == 'X')) {
					j = i + 2;
					while (j < n && Character.digit(e.charAt(j), 16) >= 0) j++;
					try { out.add(Long.toString(Long.parseLong(e.substring(i + 2, j), 16))); } catch (NumberFormatException x) { return null; }
					i = j; continue;
				}
				while (j < n && (Character.isDigit(e.charAt(j)) || e.charAt(j) == '.' || e.charAt(j) == '_' || e.charAt(j) == 'e')) j++;
				out.add(e.substring(i, j).replace("_", ""));
				i = j; continue;
			}
			if (c == '$') {
				int j = i + 1;
				if (j < n && e.charAt(j) == '"') { int k = e.indexOf('"', j + 1); if (k < 0) return null; out.add(e.substring(i, k + 1)); i = k + 1; continue; }
				while (j < n && (Character.isLetterOrDigit(e.charAt(j)) || e.charAt(j) == '_' || e.charAt(j) == '/')) j++;
				out.add(e.substring(i, j)); i = j; continue;
			}
			if (c == '%' && i + 1 < n && (Character.isLetter(e.charAt(i + 1)) || e.charAt(i + 1) == '_') && (out.isEmpty() || isOperator(out.get(out.size() - 1)))) {
				int j = i + 1;
				while (j < n && (Character.isLetterOrDigit(e.charAt(j)) || e.charAt(j) == '_')) j++;
				out.add(e.substring(i, j)); i = j; continue;
			}
			if (Character.isLetter(c) || c == '_') {
				int j = i;
				while (j < n && (Character.isLetterOrDigit(e.charAt(j)) || e.charAt(j) == '_')) j++;
				out.add(e.substring(i, j)); i = j; continue;
			}
			String two = i + 1 < n ? e.substring(i, i + 2) : "";
			if (two.equals("==") || two.equals("!=") || two.equals("<=") || two.equals(">=") || two.equals("&&") || two.equals("||") || two.equals("**")) { out.add(two); i += 2; continue; }
			if ("+-*/%<>()[]{},.!:".indexOf(c) >= 0) { out.add(String.valueOf(c)); i++; continue; }
			return null;
		}
		return out;
	}

	private static boolean isOperator(String t) {
		return t.length() <= 2 && !Character.isLetterOrDigit(t.charAt(0)) && t.charAt(0) != '"' && !t.equals(")") && !t.equals("]");
	}

	/** A Godot key constant (KEY_SPACE) as keyHeld names the key, or null */
	static String key(String k) {
		if (!k.startsWith("KEY_")) return null;
		String n = k.substring(4).toLowerCase(Locale.ROOT);
		switch (n) {
			case "enter": case "kp_enter": return "return";
			case "escape": case "space": case "left": case "right": case "up": case "down": case "tab": case "backspace": case "shift": return n;
			case "ctrl": return "control";
			case "alt": return "option";
			default: return n.length() == 1 ? n : null;
		}
	}

	private static String minusOne(String x) {
		if (x.matches("\\d+")) return Long.toString(Long.parseLong(x) - 1);
		return x + " - 1";
	}

	static String quote(String s) { return "\"" + s.replace("\"", "\" & quote & \"") + "\""; }

	private static String pad(int level) { return "  ".repeat(Math.max(0, level)); }

	/** Every line of a script a comment: "-- " before each (an empty line stays "--") */
	static String commented(List<String> lines) {
		StringBuilder b = new StringBuilder();
		for (String l : lines) b.append(l.isEmpty() ? "--" : "-- " + l).append('\n');
		return b.toString();
	}

}
