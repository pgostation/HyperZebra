import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Closures that capture values (HyperZebra extension, specs/hypertalk-extension/05-closures.md):
 *
 * <pre>
 * create closure [p1, p2] [capturing c1, c2] into v
 *   …lines…
 * end closure
 * invoke closure v [with a1, a2] [into w]
 * </pre>
 *
 * A closure is a value of its own: a text that starts with {@link #PREFIX} and names an entry of {@link #LIVE}. It goes
 * through variables, script locals, parameters and return values as any text does (put/return pass the same String), and
 * the entry lives as long as some variable holds that String (a weak map keyed by the token). Fields, globals, panel
 * data, collections and text operations refuse it (TTalk, TalkCollection, TalkJit). The entry holds what the create
 * line saw: its lines (the creating script's list), me, the stack, and the captured values as they were then.
 *
 * The body is checked when the closure is created ({@link #checkBody}): local values only, so that it can run anywhere its
 * value is taken. It runs in the interpreter, synchronously, in the calling handler ({@link #invoke}), with a memory of its
 * own (its parameters, the captured values, its locals, its it): each call starts from the captured values again.
 *
 * Expired (an error when invoked): the creating script was set again, the object was deleted, the behavior it ran as was
 * taken off, or the stack was closed ({@link #stackClosed}).
 */
final class TalkClosure {
	private TalkClosure() {}

	/** What a closure value starts with (the rest is its number). A control character no typed text has. */
	static final String PREFIX = "\u001fHZK";

	static boolean isToken(String value) {
		return value!=null && value.length()>PREFIX.length() && value.charAt(0)=='\u001f' && value.startsWith(PREFIX);
	}

	// ---------------------------------------------------------------- the create line

	/** What a create closure line declares, read once per line (kept in the script's controlCache) */
	static final class Template {
		final String text; //the line as it was read (the cache holds while the line is this String)
		final String[] parameters, captures; //lower case
		final String into;
		final int line, endLine;
		/** The first line of the body a closure cannot run, or null */
		final AtLine problem;
		Template(String text, String[] parameters, String[] captures, String into, int line, int endLine, AtLine problem) {
			this.text = text; this.parameters = parameters; this.captures = captures; this.into = into;
			this.line = line; this.endLine = endLine; this.problem = problem;
		}
	}

	/** A script error at a line of its own (the body's), not at the statement running */
	static final class AtLine extends xTalkException {
		private static final long serialVersionUID = 1L;
		final int line;
		AtLine(int line, xTalkException e) { super(e); this.line = line; }
	}

	/** A closure where text is required (thrown through code that cannot throw script errors: TalkCollection) */
	static final class Misuse extends RuntimeException {
		private static final long serialVersionUID = 1L;
		final transient xTalkException error;
		Misuse(xTalkException error) { super(error.getMessage()); this.error = error; }
	}

	/** MemoryData.closureSink of put … before|after: the value becomes part of a text */
	static final String AS_TEXT = new String("(as text)");

	static xTalkException storedIn(String where) { return new xTalkException("A closure cannot be stored in {0}", where); }
	static xTalkException asText() { return new xTalkException("A closure cannot be used as text"); }

	/** The end closure line of the create closure at {@code line}, at most {@code last} */
	static int endLine(List<String> script, int line, int last) throws xTalkException {
		int depth = 0;
		for(int i=line+1; i<=last && i<script.size(); i++){
			List<String> w = words(script.get(i));
			if(w.size()>=2 && w.get(0).equalsIgnoreCase("create") && w.get(1).equalsIgnoreCase("closure")) depth++;
			else if(w.size()>=2 && w.get(0).equalsIgnoreCase("end") && w.get(1).equalsIgnoreCase("closure")){
				if(depth==0) return i;
				depth--;
			}
			else if(w.size()>=2 && (w.get(0).equalsIgnoreCase("on") || w.get(0).equalsIgnoreCase("function"))) break;
		}
		throw new xTalkException("create closure needs end closure");
	}

	private static final int CACHE_KEY = -(1<<24);

	/** The template of the create closure at {@code line} (endLine: its end closure) */
	static Template template(OObject code, List<String> script, int line, int endLine) throws xTalkException {
		String text = script.get(line);
		java.util.concurrent.ConcurrentHashMap<Integer,Object> cache = code==null ? null : code.controlCache;
		Object known = cache==null ? null : cache.get(CACHE_KEY-line);
		if(known instanceof Template t && t.text==text && t.endLine==endLine) return t;
		Template t = read(script, line, endLine);
		if(code!=null){
			if(code.controlCache==null) code.controlCache = new java.util.concurrent.ConcurrentHashMap<Integer,Object>();
			code.controlCache.put(CACHE_KEY-line, t);
		}
		return t;
	}

	/** Reads the create line and checks the body (the body's first problem is kept, not thrown: see {@link Template#problem}) */
	static Template read(List<String> script, int line, int endLine) throws xTalkException {
		String text = script.get(line);
		List<String> w = words(text);
		int k = 2;
		ArrayList<String> params = new ArrayList<String>(), captures = new ArrayList<String>();
		k = names(w, k, params);
		if(k<w.size() && w.get(k).equalsIgnoreCase("capturing")){
			int after = names(w, k+1, captures);
			if(after==k+1) throw form();
			k = after;
		}
		if(k+2!=w.size() || !w.get(k).equalsIgnoreCase("into")) throw form();
		String into = w.get(k+1);
		checkName(into);
		HashSet<String> seen = new HashSet<String>();
		for(String n : params) if(!seen.add(n)) throw new xTalkException("create closure: {0} is named twice", n);
		for(String n : captures) if(!seen.add(n)) throw new xTalkException("create closure: {0} is named twice", n);
		String[] p = params.toArray(new String[0]), c = captures.toArray(new String[0]);
		AtLine problem = null;
		try{ checkBody(script, line, endLine, p, c); }
		catch(AtLine e){ problem = e; }
		return new Template(text, p, c, into.toLowerCase(Locale.ROOT), line, endLine, problem);
	}

	private static xTalkException form() {
		return new xTalkException("create closure needs the form: create closure [<parameters>] [capturing <names>] into <variable>");
	}

	/** Names separated by commas from k (none when w[k] is capturing/into); the index after them */
	private static int names(List<String> w, int k, List<String> out) throws xTalkException {
		if(k>=w.size() || w.get(k).equalsIgnoreCase("capturing") || w.get(k).equalsIgnoreCase("into")) return k;
		while(true){
			if(k>=w.size()) throw form();
			String n = w.get(k);
			checkName(n);
			out.add(n.toLowerCase(Locale.ROOT));
			k++;
			if(k<w.size() && w.get(k).equals(",")){ k++; continue; }
			return k;
		}
	}

	private static final Set<String> NOT_NAMES = Set.of("it", "me", "the", "capturing", "into", "with", "closure", "end", "on", "function",
		"if", "then", "else", "repeat", "return", "exit", "next", "pass", "global", "local", "do", "send", "empty", "true", "false");

	private static void checkName(String n) throws xTalkException {
		boolean ok = !n.isEmpty() && (Character.isLetter(n.charAt(0)) || n.charAt(0)=='_');
		for(int i=1; ok && i<n.length(); i++) ok = Character.isLetterOrDigit(n.charAt(i)) || n.charAt(i)=='_';
		if(!ok || NOT_NAMES.contains(n.toLowerCase(Locale.ROOT)) || n.startsWith("\"")) throw new xTalkException("create closure: {0} cannot be a name of the closure", n);
	}

	// ---------------------------------------------------------------- the body

	/** Words that are no variable: operators, chunk words, constants, the words of statements and expressions */
	private static final Set<String> KEYWORDS = Set.of("the", "of", "in", "is", "not", "and", "or", "contains", "a", "an", "to", "from", "by",
		"with", "down", "into", "after", "before", "then", "else", "among", "there", "mod", "div", "char", "chars", "character", "characters",
		"word", "words", "item", "items", "line", "lines", "element", "elements", "key", "keys", "number", "numbers", "first", "second", "third",
		"fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth", "last", "middle", "mid", "any", "length", "true", "false", "empty",
		"return", "space", "tab", "quote", "comma", "colon", "semicolon", "slash", "backslash", "cr", "lf", "linefeed", "formfeed",
		"carriagereturn", "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "pi", "up", "it", "result",
		"each", "times", "forever", "while", "until", "integer", "point", "rect", "rectangle", "date", "logical", "boolean", "within", "short",
		"long", "abbr", "abbrev", "abbreviated", "english", "time", "seconds", "secs", "ticks", "milliseconds", "millisecs", "numberformat",
		"itemdelimiter", "itemdel", "linedelimiter", "as", "end", "if", "repeat", "next", "exit", "closure", "invoke", "at", "byte", "bytes",
		"segment", "segments", "trueword", "truewords", "codepoint", "codepoints", "array", "string", "text");

	/** What a closure's lines cannot use: the objects, the message's context, the user's interface */
	private static final Set<String> OUTSIDE = Set.of("me", "target", "field", "fld", "fields", "flds", "button", "btn", "buttons", "btns",
		"card", "cd", "cards", "cds", "background", "bkgnd", "bg", "backgrounds", "bkgnds", "bgs", "stack", "stacks", "part", "parts", "window",
		"windows", "menu", "menus", "menuitem", "menuitems", "msg", "message", "selection", "selectedtext", "selectedline", "selectedchunk",
		"selectedfield", "selectedloc", "foundtext", "foundline", "foundchunk", "foundfield", "clicktext", "clickline", "clickchunk", "clickh",
		"clickv", "clickloc", "mouse", "mouseh", "mousev", "mouseloc", "mouseclick", "param", "params", "paramcount", "panel", "panels",
		"shape", "shapes", "graphic", "graphics", "grc", "image", "images", "img", "url", "file", "value", "global", "globals", "this",
		"picture", "icon", "sound", "tool", "screenrect", "commandkey", "cmdkey", "optionkey", "shiftkey", "controlkey", "keysdown",
		"focusedobject", "destination", "owner", "data");

	/** Functions a closure's lines may call when TTalk's table is not there (the Script Editor before the first run) */
	private static final Set<String> FUNCTIONS = Set.of("abs", "average", "avg", "max", "min", "sum", "round", "trunc", "sqrt", "exp", "exp1",
		"exp2", "ln", "ln1", "log2", "log10", "sin", "cos", "tan", "atan", "random", "length", "offset", "chartonum", "numtochar", "toupper",
		"tolower", "replacetext", "matchtext", "matchchunk", "format", "keys", "itemoffset", "lineoffset", "wordoffset", "jsonvalue", "jsontoarray", "arraytojson",
		"base64encode", "base64decode", "urlencode", "urldecode", "md5digest", "sha1digest", "annuity", "compound", "isnumber", "date",
		"time", "seconds", "ticks", "milliseconds");

	/** A built-in function (TTalk.funcSet once TTalk has made it) that reads no object or interface state */
	private static boolean callable(String w) {
		if(OUTSIDE.contains(w)) return false;
		java.util.TreeSet<String> f = TTalk.funcSet;
		return FUNCTIONS.contains(w) || f!=null && f.contains(w);
	}

	/** The closure's names as the body goes: parameters, captured names, it, and the locals set above the line */
	private static final class Scope {
		final HashSet<String> known = new HashSet<String>();
		int line;
		AtLine problem(String template, Object... args) { return new AtLine(line, new xTalkException(template, args)); }
		AtLine cannotRead(String w) { return new AtLine(line, new xTalkException("The closure cannot read {0}: it is not a parameter, a captured name or a local set above", w)); }
		AtLine cannotUse(String w) { return new AtLine(line, new xTalkException("The closure cannot use {0}", w)); }
		AtLine cannotRun(String w) { return new AtLine(line, new xTalkException("The closure cannot run {0}", w)); }
	}

	/** The body's lines (after {@code line} up to {@code endLine}) as a closure can run them; the first that it cannot, as an AtLine */
	static void checkBody(List<String> script, int line, int endLine, String[] parameters, String[] captures) throws AtLine {
		Scope s = new Scope();
		for(String p : parameters) s.known.add(p);
		for(String c : captures) s.known.add(c);
		s.known.add("it");
		for(int i=line+1; i<endLine; i++){
			s.line = i;
			List<String> w = words(script.get(i));
			if(w.isEmpty()) continue;
			statement(s, w, 0, w.size());
		}
	}

	private static String low(List<String> w, int i) { return i<w.size() ? w.get(i).toLowerCase(Locale.ROOT) : ""; }

	/** The first w[k] of from..to that is {@code word}, not inside brackets; -1: none */
	private static int top(List<String> w, int from, int to, String... words) {
		int depth = 0;
		for(int k=from; k<to; k++){
			String t = w.get(k);
			if(t.equals("(") || t.equals("[") || t.equals("{")) depth++;
			else if(t.equals(")") || t.equals("]") || t.equals("}")) depth--;
			else if(depth==0) for(String x : words) if(t.equalsIgnoreCase(x)) return k;
		}
		return -1;
	}

	private static void statement(Scope s, List<String> w, int from, int to) throws AtLine {
		if(from>=to) return;
		String first = low(w, from);
		switch(first){
			case "local": {
				for(int k=from+1; k<to; k++){
					String t = w.get(k);
					if(t.equals(",")) continue;
					if(t.equals("=")){ int next = top(w, k+1, to, ","); expression(s, w, k+1, next<0 ? to : next); k = next<0 ? to : next; continue; }
					if(isName(t)) s.known.add(t.toLowerCase(Locale.ROOT));
				}
				return;
			}
			case "put": {
				int p = top(w, from+1, to, "into", "before", "after");
				if(p<0) throw s.cannotUse(International.t("the message box"));
				expression(s, w, from+1, p);
				destination(s, w, p+1, to);
				return;
			}
			case "get": expression(s, w, from+1, to); s.known.add("it"); return;
			case "add": case "subtract": {
				int p = top(w, from+1, to, first.equals("add") ? "to" : "from");
				if(p<0) throw s.cannotRun(first);
				expression(s, w, from+1, p);
				destination(s, w, p+1, to);
				return;
			}
			case "multiply": case "divide": {
				int p = top(w, from+1, to, "by");
				if(p<0) throw s.cannotRun(first);
				destination(s, w, from+1, p);
				expression(s, w, p+1, to);
				return;
			}
			case "if": {
				int then = top(w, from+1, to, "then");
				expression(s, w, from+1, then<0 ? to : then);
				if(then<0) return;
				int otherwise = top(w, then+1, to, "else");
				statement(s, w, then+1, otherwise<0 ? to : otherwise);
				if(otherwise>=0) statement(s, w, otherwise+1, to);
				return;
			}
			case "else": statement(s, w, from+1, to); return;
			case "then": statement(s, w, from+1, to); return;
			case "end": {
				String what = low(w, from+1);
				if(what.equals("if") || what.equals("repeat")) return;
				throw s.cannotRun("end "+(from+1<to ? w.get(from+1) : ""));
			}
			case "exit": case "next":
				if(low(w, from+1).equals("repeat")) return;
				throw s.cannotRun(first+(from+1<to ? " "+w.get(from+1) : ""));
			case "return": expression(s, w, from+1, to); return;
			case "repeat": repeat(s, w, from, to); return;
			case "invoke": {
				if(!low(w, from+1).equals("closure") || from+2>=to) throw s.cannotRun("invoke");
				String v = low(w, from+2);
				if(!s.known.contains(v)) throw s.cannotRead(w.get(from+2));
				int into = top(w, from+3, to, "into");
				int end = into<0 ? to : into;
				if(from+3<end){
					if(!low(w, from+3).equals("with")) throw s.cannotRun("invoke");
					expression(s, w, from+4, end);
				}
				if(into>=0) destination(s, w, into+1, to);
				else s.known.add("it");
				return;
			}
			default:
				throw s.cannotRun(w.get(from));
		}
	}

	private static void repeat(Scope s, List<String> w, int from, int to) throws AtLine {
		String kind = low(w, from+1);
		if(from+1>=to || kind.equals("forever")) return;
		if(kind.equals("while") || kind.equals("until")){ expression(s, w, from+2, to); return; }
		if(kind.equals("with")){
			int eq = top(w, from+2, to, "=");
			if(eq!=from+3 || !isName(w.get(from+2))) throw s.cannotRun("repeat");
			int down = top(w, eq+1, to, "down"), t = top(w, eq+1, to, "to");
			if(t<0) throw s.cannotRun("repeat");
			expression(s, w, eq+1, down>=0 && down<t ? down : t);
			expression(s, w, t+1, to);
			s.known.add(w.get(from+2).toLowerCase(Locale.ROOT));
			return;
		}
		if(kind.equals("for") && low(w, from+2).equals("each")){
			int in = top(w, from+3, to, "in", "of");
			if(in<0 || in<from+5 || !isName(w.get(in-1))) throw s.cannotRun("repeat");
			expression(s, w, in+1, to);
			s.known.add(w.get(in-1).toLowerCase(Locale.ROOT));
			return;
		}
		int times = top(w, from+1, to, "times");
		expression(s, w, from+1, times<0 ? to : times);
	}

	/** A container a statement puts into: a local (made by it), a chunk of one, an element of one */
	private static void destination(Scope s, List<String> w, int from, int to) throws AtLine {
		if(from>=to) throw s.cannotRun("put");
		int of = -1;
		for(int k=from, depth=0; k<to; k++){
			String t = w.get(k);
			if(t.equals("(") || t.equals("[")) depth++;
			else if(t.equals(")") || t.equals("]")) depth--;
			else if(depth==0 && t.equalsIgnoreCase("of")) of = k;
		}
		int root = of<0 ? from : of+1;
		String name = w.get(root);
		String lower = name.toLowerCase(Locale.ROOT);
		if(OUTSIDE.contains(lower)) throw s.cannotUse(name);
		if(lower.equals("the")) throw s.cannotUse(root+1<to ? "the "+w.get(root+1) : name);
		if(!isName(name) || KEYWORDS.contains(lower) && !lower.equals("it")) throw s.cannotRun("put … into "+name);
		if(of>=0) expression(s, w, from, of);
		expression(s, w, root+1, to); //indexes: [k]
		s.known.add(lower);
	}

	private static boolean isName(String t) {
		if(t.isEmpty() || !(Character.isLetter(t.charAt(0)) || t.charAt(0)=='_')) return false;
		for(int i=1; i<t.length(); i++) if(!(Character.isLetterOrDigit(t.charAt(i)) || t.charAt(i)=='_')) return false;
		return true;
	}

	private static void expression(Scope s, List<String> w, int from, int to) throws AtLine {
		//what lies outside first (the short name of me: me, not name), then calls, then the names
		for(int k=from; k<to; k++){
			String lower = w.get(k).toLowerCase(Locale.ROOT);
			if(!OUTSIDE.contains(lower) || s.known.contains(lower) && !(k>from && w.get(k-1).equalsIgnoreCase("the"))) continue;
			if(k+1<to && w.get(k+1).equals(":")) continue;
			throw s.cannotUse(k>from && w.get(k-1).equalsIgnoreCase("the") ? "the "+w.get(k) : w.get(k));
		}
		int braces = 0;
		for(int k=from; k<to; k++){
			String t = w.get(k);
			if(t.equals("{")){ braces++; continue; }
			if(t.equals("}")){ braces--; continue; }
			if(!isName(t)) continue; //quoted text, numbers, operators
			String lower = t.toLowerCase(Locale.ROOT);
			String next = k+1<to ? w.get(k+1) : "";
			if(braces>0 && next.equals(":")) continue; //a dictionary's key
			boolean afterThe = k>from && w.get(k-1).equalsIgnoreCase("the");
			if(next.equals("(")){
				if(!callable(lower)) throw s.cannotUse(t+"()");
				continue;
			}
			if(afterThe && OUTSIDE.contains(lower)) throw s.cannotUse("the "+t);
			if(s.known.contains(lower) && !afterThe) continue;
			if(OUTSIDE.contains(lower)) throw s.cannotUse(t);
			if(KEYWORDS.contains(lower)) continue;
			if((afterThe || next.equalsIgnoreCase("of")) && callable(lower)) continue;
			if(s.known.contains(lower)) continue;
			throw s.cannotRead(t);
		}
	}

	/** A line as words: names, numbers, quoted texts (with their quotes), operators of one or two characters; no comment */
	static List<String> words(String line) {
		ArrayList<String> out = new ArrayList<String>();
		int n = line.length();
		for(int i=0; i<n; ){
			char c = line.charAt(i);
			if(c==' ' || c=='\t' || c=='　'){ i++; continue; }
			if(c=='-' && i+1<n && line.charAt(i+1)=='-') break;
			if(c=='"'){
				int j = line.indexOf('"', i+1);
				if(j<0) j = n-1;
				out.add(line.substring(i, j+1));
				i = j+1;
				continue;
			}
			if(Character.isLetterOrDigit(c) || c=='_' || c=='.' && i+1<n && Character.isDigit(line.charAt(i+1))){
				int j = i+1;
				while(j<n && (Character.isLetterOrDigit(line.charAt(j)) || line.charAt(j)=='_' || line.charAt(j)=='.' && Character.isDigit(c))) j++;
				out.add(line.substring(i, j));
				i = j;
				continue;
			}
			if(i+1<n){
				String two = line.substring(i, i+2);
				if(two.equals("<=") || two.equals(">=") || two.equals("<>") || two.equals("&&")){ out.add(two); i += 2; continue; }
			}
			out.add(String.valueOf(c));
			i++;
		}
		return out;
	}

	// ---------------------------------------------------------------- the values

	/** A closure: what its create line saw */
	static final class Def {
		final Template template;
		final ArrayList<String> script;
		/** me when it was made (its script or its behavior's holds the lines) */
		final OObject owner;
		/** whose lines: owner, its BehaviorCode, or null (lines of a do or the message box) */
		final OObject code;
		final OStack stack;
		final String[] values;
		final boolean[] raw;
		Def(Template template, ArrayList<String> script, OObject owner, OObject code, OStack stack, String[] values, boolean[] raw) {
			this.template = template; this.script = script; this.owner = owner; this.code = code; this.stack = stack;
			this.values = values; this.raw = raw;
		}
	}

	/** The closures some variable still holds, by their value (the key is the value's own String: kept while it is held) */
	private static final java.util.WeakHashMap<String,Def> LIVE = new java.util.WeakHashMap<String,Def>();
	private static long made;

	private static synchronized String register(Def d) {
		String token = PREFIX+(++made);
		LIVE.put(token, d);
		return token;
	}

	private static synchronized Def lookup(String token) { return LIVE.get(token); }
	private static synchronized void forget(String token) { LIVE.remove(token); }

	/** The closures made in a stack expire when it closes (OStack.clean) */
	static synchronized void stackClosed(OStack stack) {
		LIVE.values().removeIf(d -> d.stack==stack || d.stack==null);
	}

	/** Closures alive just now (tests: after a collection, those no variable holds are gone) */
	static synchronized int live() { return LIVE.size(); }
	static synchronized int live(OStack stack) { int n = 0; for(Def d : LIVE.values()) if(d.stack==stack) n++; return n; }

	/**
	 * create closure … end closure at {@code line}: the value into its variable. object is me, scriptList the lines running
	 * (the object's script, its behavior's, or a do text).
	 */
	static void create(OObject object, ArrayList<String> scriptList, int line, int endLine, MemoryData mem) throws xTalkException {
		OObject code = TTalk.codeOf(object, scriptList);
		Template t = template(code, scriptList, line, endLine);
		if(t.problem!=null) throw t.problem;
		String[] values = new String[t.captures.length];
		boolean[] raw = new boolean[t.captures.length];
		for(int i=0; i<values.length; i++){
			String name = t.captures[i];
			String v = mem.indexOfName(name)>=0 && mem.treeset.contains(name) ? TTalk.getVariable(mem, name) : null;
			if(v==null) throw new xTalkException("create closure capturing {0}: the handler has no variable {0}", name);
			values[i] = v;
			raw[i] = mem.rawNumbers!=null && mem.rawNumbers.contains(name);
		}
		OStack stack = object!=null ? TTalk.stackOf(object) : null;
		if(stack==null) stack = HZ.stack();
		String token = register(new Def(t, scriptList, object, code, stack, values, raw));
		TTalk.setVariable(mem, t.into, token);
	}

	/** Still what it was made in: the same script on the same object, in its stack, which is open */
	private static boolean alive(Def d) {
		OObject o = d.owner;
		if(d.code instanceof TTalk.BehaviorCode){
			TTalk.BehaviorCode b = TTalk.behaviorCode(o);
			if(b==null || b.scriptList!=d.script) return false;
		}
		else if(d.code!=null && (o==null || o.scriptList!=d.script)) return false;
		return o==null || attached(o, d.stack);
	}

	/** The object is still in the stack (not deleted) */
	private static boolean attached(OObject o, OStack stack) {
		for(OObject x=o; x!=null; x=x.parent){
			if(x instanceof OStack) return stack==null || x==stack;
			OObject p = x.parent;
			if(x instanceof OCard c){
				if(c.stack!=null && c.stack.GetCardbyId(c.id)!=c) return false;
			}
			else if(x instanceof OPanel panel && p instanceof OCardBase base){
				if(base.panelById(panel.id)!=panel) return false;
			}
			else if(!(x instanceof OCardBase) && p instanceof OCardBase base){
				if(base.partsList==null) return false;
				boolean in = false;
				for(OObject q : base.partsList) if(q==x){ in = true; break; }
				if(!in) return false;
			}
		}
		return true;
	}

	/** invoke closure <variable> [with <arguments>] [into <variable>] */
	static Result invoke(TTalk talk, ArrayList<String> words, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) throws xTalkException {
		int n = words.size();
		if(n<3 || types[2]==TTalk.wordType.STRING) throw invokeForm();
		String variable = words.get(2);
		int into = -1, with = -1;
		int depth = 0;
		for(int k=3; k<n; k++){
			TTalk.wordType t = types[k];
			if(t==TTalk.wordType.STRING) continue;
			String w = words.get(k);
			if(opens(t, w)) depth++;
			else if(closes(t, w)) depth--;
			else if(depth==0 && w.equalsIgnoreCase("into")) into = k;
		}
		if(n>3 && types[3]!=TTalk.wordType.STRING && words.get(3).equalsIgnoreCase("with")) with = 3;
		int argsEnd = into<0 ? n : into;
		if(with<0 && argsEnd!=3) throw invokeForm();
		if(into>=0 && into+2!=n) throw invokeForm();
		if(with>=0 && with+1>=argsEnd) throw invokeForm();
		//the arguments, in order, in the caller
		ArrayList<String> args = new ArrayList<String>();
		if(with>=0){
			int from = with+1;
			depth = 0;
			for(int k=with+1; k<=argsEnd; k++){
				boolean cut = k==argsEnd;
				if(!cut){
					TTalk.wordType t = types[k];
					String w = words.get(k);
					if(t!=TTalk.wordType.STRING){
						if(opens(t, w)) depth++;
						else if(closes(t, w)) depth--;
						else if(depth==0 && t==TTalk.wordType.COMMA && w.equals(",")) cut = true;
					}
				}
				if(cut){
					if(k>from){
						ArrayList<String> part = new ArrayList<String>(words.subList(from, k));
						TTalk.wordType[] partTypes = java.util.Arrays.copyOfRange(types, from, k);
						args.add(TTalk.Evalution(part, partTypes, 0, part.size()-1, mem, object, target));
					}
					else args.add("");
					from = k+1;
				}
			}
		}
		String value = TTalk.getVariable(mem, variable);
		if(!isToken(value)) throw new xTalkException("{0} does not hold a closure", variable);
		Def d = lookup(value);
		if(d==null || !alive(d)){
			if(d!=null) forget(value);
			throw new xTalkException("The closure in {0} has expired: its script was changed, its object deleted or its stack closed", variable);
		}
		Template t = d.template;
		if(args.size()!=t.parameters.length) throw new xTalkException("The closure takes {0} arguments, not {1}", t.parameters.length, args.size());
		Result r = run(talk, d, args, target);
		if(r.ret==-1) return r;
		TTalk.setVariable(mem, into>=0 ? words.get(into+1) : "it", r.theResult==null ? "" : r.theResult);
		Result done = new Result();
		done.theResult = "";
		return done;
	}

	private static boolean opens(TTalk.wordType t, String w) {
		return t==TTalk.wordType.LFUNC || t==TTalk.wordType.LBRACKET || t==TTalk.wordType.LCOLLECTION || t==TTalk.wordType.LDICTIONARY || w.equals("(");
	}
	private static boolean closes(TTalk.wordType t, String w) {
		return t==TTalk.wordType.RFUNC || t==TTalk.wordType.RBRACKET || t==TTalk.wordType.RCOLLECTION || t==TTalk.wordType.RDICTIONARY || w.equals(")");
	}

	private static xTalkException invokeForm() {
		return new xTalkException("invoke closure needs the form: invoke closure <variable> [with <arguments>] [into <variable>]");
	}

	/** The body with its own memory: the parameters, the captured values as they were made, its locals and its it */
	private static Result run(TTalk talk, Def d, List<String> args, OObject target) throws xTalkException {
		Template t = d.template;
		MemoryData m = new MemoryData();
		m.treeset = new java.util.TreeSet<String>();
		m.nameList = new ArrayList<String>();
		m.valueList = new ValueList();
		m.namesInSet = true;
		for(int i=0; i<t.parameters.length; i++) TTalk.setVariable(m, t.parameters[i], args.get(i));
		for(int i=0; i<t.captures.length; i++){
			TTalk.setVariable(m, t.captures[i], d.values[i]);
			if(d.raw[i]){
				if(m.rawNumbers==null) m.rawNumbers = new HashSet<String>();
				m.rawNumbers.add(t.captures[i]);
			}
		}
		m.message = "closure";
		m.params = args.toArray(new String[0]);
		if(ScriptDebugger.frameDepth()>=TTalk.MAX_HANDLER_DEPTH)
			throw new xTalkException("Too much handler recursion: {0} [{1}]", "closure "+t.into, ScriptDebugger.frameTrail(6));
		OObject owner = d.owner;
		//the debugger's call stack: where it was made (its variable and line), called from the frame below
		ScriptDebugger.Frame frame = ScriptDebugger.pushFrame(owner, TTalk.scriptOwner(owner, d.script),
			"closure "+t.into+" (line "+(t.line+1)+")", m, false);
		int callerEvalDepth = TTalk.evalDepth;
		TTalk.evalDepth = 0;
		Result outer = TTalk.lastResult;
		Result r;
		try{
			r = talk.doScriptLines(owner, target, "closure", d.script, t.line+1, t.endLine-1, m, m.params, 0);
			if(r.ret==3){ Result v = new Result(); v.theResult = r.theResult==null ? "" : r.theResult; r = v; }
			else if(r.ret!=-1){ r = new Result(); r.theResult = ""; }
		}
		catch(xTalkException e){
			//the error dialog has been shown (or the scripts stopped): the caller ends too
			r = new Result();
			r.ret = -1;
		}
		finally{
			TTalk.evalDepth = callerEvalDepth;
			TTalk.lastResult = outer; //the closure's the result is its own
			ScriptDebugger.popFrame(frame);
		}
		return r;
	}
}
