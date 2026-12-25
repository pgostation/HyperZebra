import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * An object's state graph read from its stack's scripts (STATE-MACHINE-SPEC-ja.md §8, stage 2): each line
 * {@code set the state of X to "b"} that means the object is an arrow to b, from the state the line stands in - the
 * {@code case "a"} of a {@code switch the state of X} (or of a variable put from it, or of enterState's first parameter),
 * an {@code if the state of X is "a"} (or {@code is among the items of "a,c"}, {@code or}), a guard at the top of its handler
 * ({@code if the state of X is "a" then exit …}: not from a) - or, when the line stands in none, from where its handler is
 * called (a few calls deep), else from any state. A line {@code set the stateTimeout of X to "0.5,b"} (stage 4) is an arrow
 * to b too, from the state it stands in (most often a case of enterState's), marked as the time's. The graph window
 * (StateGraphWindow), the Game Monitor and the script check (ScriptLint: names not among the states, states no line sets)
 * read it; nothing runs.
 */
final class StateGraph {
	private StateGraph() {}

	// ================================================================== what the graph is

	/** A line that sets the state: its script's owner, the line (0-based), its handler, the state it sets ("": none; null:
	 *  worked out as it runs); after: a stateTimeout's seconds ("": worked out as it runs), null for a set state */
	record Place(OObject owner, int line, String handler, String to, String after) {}

	/** An arrow: from a state (null: any state but those in except), to a state, and the lines that make it */
	static final class Edge {
		final String from, to;
		final Set<String> except;
		final List<Place> places = new ArrayList<>();
		Edge(String from, Set<String> except, String to) { this.from = from; this.except = except; this.to = to; }
		String key() { return (from == null ? "*" + String.join(",", new java.util.TreeSet<>(except)) : "=" + lower(from)) + ">" + lower(to); }
		/** Every line that makes it is a stateTimeout's: the state goes on by itself */
		boolean timed() { if (places.isEmpty()) return false; for (Place p : places) if (p.after() == null) return false; return true; }
	}

	static final class Graph {
		/** The states: its states first (in their order), then the other names its lines set or compare */
		final List<String> states = new ArrayList<>();
		/** Of those, the ones not among its states (its states not empty): a line sets or compares a name it can't take */
		final Set<String> unknown = new LinkedHashSet<>();
		final List<Edge> edges = new ArrayList<>();
		/** Its states no arrow comes into (but from itself) */
		final List<String> neverEntered = new ArrayList<>();
		/** Lines that set its state to a value worked out as it runs (no arrow for them) */
		final List<Place> unknownTo = new ArrayList<>();
		String current = "";
		boolean hasAny() { for (Edge e : edges) if (e.from == null) return true; return false; }
	}

	// ================================================================== a script read

	static final int SET = 0, CALL = 1, COMPARE = 2, STATES = 3, TIMEOUT = 4;

	/** What a line of a script says about a state: ref is the object as written (lower case, abbreviations spelt out) */
	static final class Rec {
		final int kind, line;
		final String ref;
		/** SET, TIMEOUT: the state set (null: worked out as it runs); CALL: the handler called (lower case); COMPARE: the name;
		 *  STATES: the names, a line each (null: worked out as it runs) */
		final String name;
		/** TIMEOUT: its seconds ("": worked out as it runs) */
		final String after;
		/** The states the line stands in, outermost first */
		final List<Ctx> ctx;
		Rec(int kind, int line, String ref, String name, List<Ctx> ctx) { this(kind, line, ref, name, ctx, null); }
		Rec(int kind, int line, String ref, String name, List<Ctx> ctx, String after) { this.kind = kind; this.line = line; this.ref = ref; this.name = name; this.ctx = ctx; this.after = after; }
	}

	/** The line stands in one of names (not: in none of them) of the object ref */
	record Ctx(String ref, Set<String> names, boolean not) {}

	static final class Handler {
		/** lower case; shown: as written */
		final String name, shown;
		final int start;
		int end;
		final List<Rec> recs = new ArrayList<>();
		Handler(String shown, int start) { this.shown = shown; this.name = shown.toLowerCase(Locale.ROOT); this.start = start; }
		boolean stateMessage() { return name.equals("enterstate") || name.equals("exitstate"); }
	}

	/** The handlers of a script, each with what its lines say about states */
	static List<Handler> read(List<String> script) {
		List<Handler> out = new ArrayList<>();
		if (script == null) return out;
		List<List<Tok>> lines = new ArrayList<>(script.size());
		for (String s : new ArrayList<>(script)) lines.add(tokens(s));
		Handler h = null;
		Map<String, String> vars = new HashMap<>();
		ArrayDeque<Block> blocks = new ArrayDeque<>();
		List<Ctx> base = new ArrayList<>();
		boolean lastCase = false;
		for (int i = 0; i < lines.size(); i++) {
			List<Tok> t = lines.get(i);
			if (t.isEmpty()) continue;
			int k = t.get(0).is("private") ? 1 : 0;
			if (h == null) {
				if (t.size() > k + 1 && (t.get(k).is("on") || t.get(k).is("function") || t.get(k).is("command") || t.get(k).is("getprop") || t.get(k).is("setprop"))) {
					h = new Handler(t.get(k + 1).text, i);
					vars.clear(); blocks.clear(); base.clear(); lastCase = false;
					// enterState's first parameter is the new state of the object it is about (the target)
					if (h.name.equals("enterstate") && t.size() > k + 2 && t.get(k + 2).kind == Tok.WORD) vars.put(t.get(k + 2).low, "the target");
				}
				continue;
			}
			if (t.get(0).is("end") && t.size() > 1 && t.get(1).low.equals(h.name)) { h.end = i; out.add(h); h = null; continue; }
			boolean thisCase = false;
			Tok first = t.get(0);
			if (first.is("end") && t.size() > 1) {
				String what = t.get(1).low;
				if (what.equals("if")) popTo(blocks, Block.IF);
				else if (what.equals("switch")) popTo(blocks, Block.SWITCH);
				else if (what.equals("repeat")) popTo(blocks, Block.REPEAT);
			}
			else if (first.is("switch")) {
				Block b = new Block(Block.SWITCH, null);
				b.switchRef = subject(t, 1, t.size(), vars);
				blocks.push(b);
			}
			else if (first.is("case") || first.is("default")) {
				Block sw = null;
				for (Block b : blocks) if (b.kind == Block.SWITCH) { sw = b; break; }
				Set<String> names = new LinkedHashSet<>();
				if (first.is("case")) for (int j = 1; j < t.size(); j++) if (t.get(j).kind == Tok.STRING) names.add(t.get(j).text);
				if (lastCase && !blocks.isEmpty() && blocks.peek().kind == Block.CASE && blocks.peek().ctx != null && first.is("case")) {
					Ctx was = blocks.peek().ctx;
					Set<String> more = new LinkedHashSet<>(was.names);
					more.addAll(names);
					blocks.peek().ctx = new Ctx(was.ref, more, false);
				}
				else {
					if (!blocks.isEmpty() && blocks.peek().kind == Block.CASE) blocks.pop();
					blocks.push(new Block(Block.CASE, sw != null && sw.switchRef != null && first.is("case") && !names.isEmpty() ? new Ctx(sw.switchRef, names, false) : null));
				}
				if (sw != null && sw.switchRef != null) for (String n : names) h.recs.add(new Rec(COMPARE, i, sw.switchRef, n, List.of()));
				thisCase = true;
			}
			else if (first.is("repeat")) blocks.push(new Block(Block.REPEAT, null));
			else if (first.is("if")) {
				int then = find(t, 1, "then");
				if (then < 0) { blocks.push(new Block(Block.IF, null)); }
				else {
					Ctx c = condition(t, 1, then, vars);
					compares(t, 1, then, vars, h, i);
					if (then == t.size() - 1) blocks.push(new Block(Block.IF, c));
					else {
						// if … then statement (else statement): a guard at the top of the handler holds for the lines after it
						List<Tok> rest = t.subList(then + 1, t.size());
						int el = find(rest, 0, "else");
						List<Tok> stmt = el < 0 ? rest : rest.subList(0, el);
						if (c != null && blocks.isEmpty() && !stmt.isEmpty() && (stmt.get(0).is("exit") || stmt.get(0).is("return") || stmt.get(0).is("pass")))
							base.add(new Ctx(c.ref, c.names, !c.not));
						statement(stmt, i, h, vars, contexts(base, blocks, c));
						if (el >= 0) statement(rest.subList(el + 1, rest.size()), i, h, vars, contexts(base, blocks, negate(c)));
					}
				}
			}
			else if (first.is("else")) {
				Block top = !blocks.isEmpty() && blocks.peek().kind == Block.IF ? blocks.peek() : null;
				if (t.size() > 1 && t.get(1).is("if")) {
					int then = find(t, 2, "then");
					Ctx c = then < 0 ? null : condition(t, 2, then, vars);
					if (then >= 0) compares(t, 2, then, vars, h, i);
					if (top != null) top.ctx = c;
					if (then >= 0 && then < t.size() - 1) statement(t.subList(then + 1, t.size()), i, h, vars, contexts(base, blocks, top == null ? c : null));
				}
				else {
					if (top != null) top.ctx = negate(top.ctx);
					if (t.size() > 1) {
						statement(t.subList(1, t.size()), i, h, vars, contexts(base, blocks, null));
						// else statement: the if ends here unless an end if follows
						if (top != null && !nextIsEndIf(lines, i)) blocks.pop();
					}
				}
			}
			else statement(t, i, h, vars, contexts(base, blocks, null));
			lastCase = thisCase;
		}
		return out;
	}

	private static boolean nextIsEndIf(List<List<Tok>> lines, int i) {
		for (int j = i + 1; j < lines.size(); j++) {
			List<Tok> t = lines.get(j);
			if (t.isEmpty()) continue;
			return t.get(0).is("end") && t.size() > 1 && t.get(1).is("if");
		}
		return false;
	}

	private static final class Block {
		static final int IF = 0, SWITCH = 1, CASE = 2, REPEAT = 3;
		final int kind;
		Ctx ctx;
		String switchRef;
		Block(int kind, Ctx ctx) { this.kind = kind; this.ctx = ctx; }
	}
	private static void popTo(ArrayDeque<Block> blocks, int kind) {
		while (!blocks.isEmpty()) if (blocks.pop().kind == kind) return;
	}
	private static List<Ctx> contexts(List<Ctx> base, ArrayDeque<Block> blocks, Ctx inner) {
		List<Ctx> out = new ArrayList<>(base);
		java.util.Iterator<Block> it = blocks.descendingIterator();
		while (it.hasNext()) { Block b = it.next(); if (b.ctx != null) out.add(b.ctx); }
		if (inner != null) out.add(inner);
		return out;
	}
	private static Ctx negate(Ctx c) { return c == null ? null : new Ctx(c.ref, c.names, !c.not); }

	/** One statement: set the state(s) of …, put the state of … into v, a call of a handler */
	private static void statement(List<Tok> t, int line, Handler h, Map<String, String> vars, List<Ctx> ctx) {
		if (t.isEmpty()) return;
		Tok first = t.get(0);
		compares(t, 0, t.size(), vars, h, line);
		if (first.is("set") && t.size() > 4 && t.get(1).is("the") && (t.get(2).is("state") || t.get(2).is("states")) && t.get(3).is("of")) {
			int to = find(t, 4, "to");
			if (to < 0) return;
			String ref = ref(t, 4, to);
			if (ref.isEmpty()) return;
			if (t.get(2).is("state")) h.recs.add(new Rec(SET, line, ref, t.size() == to + 2 && t.get(to + 1).kind == Tok.STRING ? t.get(to + 1).text : null, ctx));
			else h.recs.add(new Rec(STATES, line, ref, literalNames(t, to + 1, t.size()), ctx));
			return;
		}
		if (first.is("set") && t.size() > 4 && t.get(1).is("the") && t.get(2).is("statetimeout") && t.get(3).is("of")) {
			int to = find(t, 4, "to");
			if (to < 0 || to + 1 >= t.size()) return;
			String ref = ref(t, 4, to);
			if (ref.isEmpty()) return;
			// "0.5,slash"; or 0.5 / sp & ",slash": the name in the last text, the seconds worked out as it runs
			Tok last = t.get(t.size() - 1);
			String name = null, after = "";
			if (last.kind == Tok.STRING && last.text.indexOf(',') >= 0 && (t.size() == to + 2 || last.text.trim().startsWith(","))) {
				int comma = last.text.indexOf(',');
				name = last.text.substring(comma + 1).trim();
				if (t.size() == to + 2) after = last.text.substring(0, comma).trim();
			}
			if (name != null && name.isEmpty()) return; // (to no state)
			h.recs.add(new Rec(TIMEOUT, line, ref, name, ctx, after));
			return;
		}
		if (first.is("put")) {
			int into = find(t, 1, "into");
			if (into > 1 && into == t.size() - 2 && t.get(into + 1).kind == Tok.WORD) {
				String s = stateOf(t, 1, into);
				if (s != null) vars.put(t.get(into + 1).low, s);
				else vars.remove(t.get(into + 1).low);
			}
			return;
		}
		if (first.kind == Tok.WORD && !KEYWORDS.contains(first.low)) h.recs.add(new Rec(CALL, line, "", first.low, ctx));
	}
	private static final Set<String> KEYWORDS = Set.of("set", "put", "get", "if", "then", "else", "end", "repeat", "exit", "pass", "return", "next",
		"global", "local", "send", "go", "add", "subtract", "multiply", "divide", "wait", "play", "show", "hide", "answer", "ask", "do",
		"switch", "case", "default", "break", "lock", "unlock", "beep", "delete", "create", "spawn", "tween", "stop", "start", "move",
		"walk2d", "walk3d", "choose", "click", "drag", "type", "select", "sort", "find", "mark", "unmark", "open", "close", "read", "write",
		"visual", "flash", "push", "pop", "dial", "convert", "enable", "disable", "hilite", "unhilite", "domenu", "reset", "save", "print");

	/** Names compared with a state: the state of X is "a", v = "a" (v put from the state of X) - for the script check */
	private static void compares(List<Tok> t, int from, int to, Map<String, String> vars, Handler h, int line) {
		for (int j = from; j < to; j++) {
			int op = -1, nameAt = -1;
			String subject = null;
			if (t.get(j).is("the") && j + 2 < to && t.get(j + 1).is("state") && t.get(j + 2).is("of")) {
				op = compareOp(t, j + 3, to);
				if (op > j + 3) subject = ref(t, j + 3, op);
			}
			else if (t.get(j).kind == Tok.WORD && vars.containsKey(t.get(j).low) && (j == from || !t.get(j - 1).is("of"))) {
				op = j + 1 < to && isOp(t, j + 1) ? j + 1 : -1;
				if (op > 0) subject = vars.get(t.get(j).low);
			}
			if (subject == null || op < 0) continue;
			nameAt = op + opLength(t, op);
			if (nameAt < to && t.get(nameAt).kind == Tok.STRING) {
				if (amongItems(t, op)) for (String n : t.get(nameAt).text.split(",")) { if (!n.trim().isEmpty()) h.recs.add(new Rec(COMPARE, line, subject, n.trim(), List.of())); }
				else h.recs.add(new Rec(COMPARE, line, subject, t.get(nameAt).text, List.of()));
			}
		}
	}

	/** The state an if's condition says the lines in it stand in, or null */
	private static Ctx condition(List<Tok> t, int from, int to, Map<String, String> vars) {
		// a and b: the first part about a state holds
		List<int[]> ands = split(t, from, to, "and");
		for (int[] a : ands) {
			List<int[]> ors = split(t, a[0], a[1], "or");
			String ref = null;
			Set<String> names = new LinkedHashSet<>();
			boolean not = false, ok = true;
			for (int[] o : ors) {
				Object[] c = comparison(t, o[0], o[1], vars);
				if (c == null || ref != null && !ref.equals(c[0]) || ors.size() > 1 && (Boolean) c[2]) { ok = false; break; }
				ref = (String) c[0];
				@SuppressWarnings("unchecked") Set<String> n = (Set<String>) c[1];
				names.addAll(n);
				not = (Boolean) c[2];
			}
			if (ok && ref != null) return new Ctx(ref, names, not);
		}
		return null;
	}

	/** subject is [not] "a" / = / <> / is [not] among the items of "a,b": {ref, names, not}, or null */
	private static Object[] comparison(List<Tok> t, int from, int to, Map<String, String> vars) {
		while (from < to && t.get(from).is("(") && t.get(to - 1).is(")")) { from++; to--; }
		int op;
		String ref;
		if (to - from >= 4 && t.get(from).is("the") && t.get(from + 1).is("state") && t.get(from + 2).is("of")) {
			op = compareOp(t, from + 3, to);
			if (op <= from + 3) return null;
			ref = ref(t, from + 3, op);
		}
		else if (to - from >= 3 && t.get(from).kind == Tok.WORD && vars.containsKey(t.get(from).low) && isOp(t, from + 1)) {
			op = from + 1;
			ref = vars.get(t.get(from).low);
		}
		else return null;
		int at = op + opLength(t, op);
		if (at != to - 1 || t.get(at).kind != Tok.STRING) return null;
		boolean not = t.get(op).is("<>") || t.get(op).is("≠") || t.get(op).is("is") && op + 1 < to && t.get(op + 1).is("not");
		Set<String> names = new LinkedHashSet<>();
		if (amongItems(t, op)) { for (String n : t.get(at).text.split(",")) if (!n.trim().isEmpty()) names.add(n.trim()); }
		else names.add(t.get(at).text);
		return new Object[] {ref, names, not};
	}
	private static boolean isOp(List<Tok> t, int i) {
		return i < t.size() && (t.get(i).is("is") || t.get(i).is("=") || t.get(i).is("<>") || t.get(i).is("≠"));
	}
	/** The first is / = / <> after from (before to), or -1 */
	private static int compareOp(List<Tok> t, int from, int to) {
		for (int j = from; j < to; j++) {
			if (t.get(j).is("into") || t.get(j).is("then") || t.get(j).is("and") || t.get(j).is("or") || t.get(j).is(")")) return -1;
			if (isOp(t, j)) return j;
		}
		return -1;
	}
	/** The words of the operator at op: is, is not, is among the items of, is not among the items of, =, <> */
	private static int opLength(List<Tok> t, int op) {
		if (!t.get(op).is("is")) return 1;
		int j = op + 1;
		if (j < t.size() && t.get(j).is("not")) j++;
		if (j + 3 < t.size() && t.get(j).is("among") && t.get(j + 1).is("the") && t.get(j + 2).is("items") && t.get(j + 3).is("of")) j += 4;
		else if (j + 1 < t.size() && t.get(j).is("among") && t.get(j + 1).is("of")) j += 2;
		return j - op;
	}
	private static boolean amongItems(List<Tok> t, int op) {
		return t.get(op).is("is") && (op + 1 < t.size() && t.get(op + 1).is("among") || op + 2 < t.size() && t.get(op + 1).is("not") && t.get(op + 2).is("among"));
	}

	/** {from, to} parts of [from, to) split at the word w outside brackets */
	private static List<int[]> split(List<Tok> t, int from, int to, String w) {
		List<int[]> out = new ArrayList<>();
		int depth = 0, start = from;
		for (int j = from; j < to; j++) {
			if (t.get(j).is("(")) depth++;
			else if (t.get(j).is(")")) depth--;
			else if (depth == 0 && t.get(j).is(w)) { out.add(new int[] {start, j}); start = j + 1; }
		}
		out.add(new int[] {start, to});
		return out;
	}

	/** The object of "the state of X" over [from, to) (the whole of it), or a variable put from one, or null */
	private static String subject(List<Tok> t, int from, int to, Map<String, String> vars) {
		while (from < to && t.get(from).is("(") && t.get(to - 1).is(")")) { from++; to--; }
		if (to - from == 1 && t.get(from).kind == Tok.WORD) return vars.get(t.get(from).low);
		return stateOf(t, from, to);
	}
	private static String stateOf(List<Tok> t, int from, int to) {
		if (to - from >= 4 && t.get(from).is("the") && t.get(from + 1).is("state") && t.get(from + 2).is("of")) {
			String r = ref(t, from + 3, to);
			return r.isEmpty() ? null : r;
		}
		return null;
	}

	/** The object as written, lower case, abbreviations spelt out: model3d "warden", button "w", me, the target, this stack */
	static String ref(List<Tok> t, int from, int to) {
		StringBuilder b = new StringBuilder();
		for (int j = from; j < to; j++) {
			Tok k = t.get(j);
			String w = k.kind == Tok.STRING ? "\"" + k.text.toLowerCase(Locale.ROOT) + "\"" : ABBREVIATIONS.getOrDefault(k.low, k.low);
			if (b.length() > 0) b.append(' ');
			b.append(w);
		}
		return b.toString();
	}
	private static final Map<String, String> ABBREVIATIONS = Map.of("btn", "button", "btns", "buttons", "fld", "field", "cd", "card",
		"bkgnd", "background", "bg", "background", "grc", "graphic");

	/** The names of {@code set the states of X to …}: a string, strings joined by return, replaceText("a,b", comma, return); null:
	 *  worked out as it runs */
	private static String literalNames(List<Tok> t, int from, int to) {
		if (to - from >= 8 && t.get(from).is("replacetext") && t.get(from + 1).is("(") && t.get(from + 2).kind == Tok.STRING && t.get(from + 3).is(",")
			&& t.get(from + 4).is("comma") && t.get(from + 5).is(",") && (t.get(from + 6).is("return") || t.get(from + 6).is("cr") || t.get(from + 6).is("lf"))
			&& t.get(from + 7).is(")") && to == from + 8)
			return States.names(t.get(from + 2).text.replace(',', '\n'));
		StringBuilder b = new StringBuilder();
		boolean name = true;
		int strings = 0;
		for (int j = from; j < to; j++) {
			Tok k = t.get(j);
			if (k.is("&") || k.is("&&")) continue;
			if (name) { if (k.kind != Tok.STRING) return null; b.append(k.text).append('\n'); name = false; strings++; }
			else if (k.is("return") || k.is("cr") || k.is("lf") || k.is("linefeed")) name = true;
			else return null;
		}
		return strings == 1 ? States.listed(b.substring(0, b.length() - 1)) : States.names(b.toString()); //("a,b,c": items)
	}

	// ================================================================== words

	static final class Tok {
		static final int WORD = 0, STRING = 1, SYMBOL = 2;
		final int kind;
		final String text, low;
		Tok(int kind, String text) { this.kind = kind; this.text = text; this.low = kind == STRING ? text : text.toLowerCase(Locale.ROOT); }
		boolean is(String w) { return kind != STRING && low.equals(w); }
	}
	static List<Tok> tokens(String line) {
		List<Tok> out = new ArrayList<>();
		if (line == null) return out;
		int n = line.length();
		for (int i = 0; i < n; ) {
			char c = line.charAt(i);
			if (c == '-' && i + 1 < n && line.charAt(i + 1) == '-') break;
			if (c == '"' || c == '“' || c == '”') {
				int j = i + 1;
				while (j < n && line.charAt(j) != '"' && line.charAt(j) != '”' && line.charAt(j) != '“') j++;
				out.add(new Tok(Tok.STRING, line.substring(i + 1, Math.min(j, n))));
				i = j + 1;
			}
			else if (Character.isLetterOrDigit(c) || c == '_' || c == '.') {
				int j = i;
				while (j < n && (Character.isLetterOrDigit(line.charAt(j)) || line.charAt(j) == '_' || line.charAt(j) == '.')) j++;
				out.add(new Tok(Tok.WORD, line.substring(i, j)));
				i = j;
			}
			else if (Character.isWhitespace(c) || c == '¬') i++;
			else {
				String two = i + 1 < n ? line.substring(i, i + 2) : "";
				if (two.equals("<>") || two.equals("<=") || two.equals(">=") || two.equals("&&")) { out.add(new Tok(Tok.SYMBOL, two)); i += 2; }
				else { out.add(new Tok(Tok.SYMBOL, String.valueOf(c))); i++; }
			}
		}
		return out;
	}
	private static int find(List<Tok> t, int from, String w) {
		int depth = 0;
		for (int j = from; j < t.size(); j++) {
			if (t.get(j).is("(")) depth++;
			else if (t.get(j).is(")")) depth--;
			else if (depth == 0 && t.get(j).is(w)) return j;
		}
		return -1;
	}
	static String lower(String s) { return s == null ? null : s.toLowerCase(Locale.ROOT); }

	// ================================================================== which object a reference is

	/** Whether ref (as read) in a script of owner, in handler, is the object o */
	static boolean means(OObject o, String ref, OObject owner, String handler) {
		if (o == null || ref == null || ref.isEmpty()) return false;
		switch (ref) {
			case "me": return owner == o || owner instanceof OBehavior b && OBehavior.of(o) == b;
			case "the target": case "target":
				if (owner == o || owner instanceof OBehavior b && OBehavior.of(o) == b) return true;
				return (handler.equals("enterstate") || handler.equals("exitstate")) && onPath(o, owner);
			case "this stack": return o instanceof OStack && o == stackOf(owner);
			case "this card": return o instanceof OCard && (o == owner || o == cardOf(owner));
			case "this background": return o instanceof OBackground && (o == owner || cardOf(owner) != null && cardOf(owner).bg == o || o == owner.parent);
			default: break;
		}
		String[] w = ref.split(" ");
		int i = 0;
		// card button "x", background sprite "x", card model3d "x": the layer word is not told apart
		if (w.length > 2 && (w[0].equals("card") || w[0].equals("background"))) i = 1;
		String type = w[i];
		if (i + 1 >= w.length) return false;
		if (!type.equals(typeWord(o))) return false;
		String what = w[i + 1];
		if (stackOf(o) != stackOf(owner)) return false;
		if (what.startsWith("\"")) {
			StringBuilder name = new StringBuilder(what);
			int j = i + 2;
			while (!name.toString().endsWith("\"") || name.length() < 2) { if (j >= w.length) break; name.append(' ').append(w[j++]); }
			String n = name.substring(1, Math.max(1, name.length() - 1));
			return o.name != null && o.name.equalsIgnoreCase(n);
		}
		if (what.equals("id") && i + 2 < w.length) return Integer.toString(o.id).equals(w[i + 2]);
		return false;
	}

	/** The word a script names the object's kind with: button, field, sprite, model3d, card, background, stack … */
	static String typeWord(OObject o) {
		if (o instanceof OStack) return "stack";
		if (o instanceof OCard) return "card";
		if (o instanceof OBackground) return "background";
		String t = o.typeName().toLowerCase(Locale.ROOT);
		int sp = t.lastIndexOf(' ');
		return sp >= 0 ? t.substring(sp + 1) : t;
	}

	/** Whether a message to o goes through owner's script: o, what it is in, its card's background, its stack */
	private static boolean onPath(OObject o, OObject owner) {
		OObject up = o;
		for (int guard = 0; up != null && guard < 12; guard++) {
			if (up == owner) return true;
			if (up instanceof OCard c && c.bg == owner) return true;
			up = up.parent;
		}
		return owner instanceof OStack && owner == stackOf(o);
	}
	private static OCard cardOf(OObject o) {
		for (OObject up = o; up != null; up = up.parent) if (up instanceof OCard c) return c;
		return null;
	}
	static OStack stackOf(OObject o) {
		for (OObject up = o; up != null; up = up.parent) {
			if (up instanceof OStack s) return s;
			if (up instanceof OCardBase cb) return cb.stack;
			if (up instanceof OBehavior b) return b.stack;
		}
		return null;
	}

	// ================================================================== the scripts of a stack

	/** Every object of the stack with a script: the stack, its backgrounds and cards and their parts, sprites, layers,
	 *  3D nodes, its behaviors and templates */
	static List<OObject> scripted(OStack stack) {
		List<OObject> out = new ArrayList<>();
		if (stack == null) return out;
		out.add(stack);
		for (OBackground bg : stack.backgroundsInOrder()) { out.add(bg); parts(out, bg); }
		for (OCard cd : new ArrayList<>(stack.cdCacheList)) if (cd.stack == stack) { out.add(cd); parts(out, cd); }
		out.addAll(stack.behaviors);
		out.removeIf(o -> o.scriptList == null || o.scriptList.isEmpty());
		return out;
	}
	private static void parts(List<OObject> out, OCardBase owner) {
		if (owner.btnList != null) out.addAll(owner.btnList);
		if (owner.fldList != null) out.addAll(owner.fldList);
		if (owner.shapeList != null) out.addAll(owner.shapeList);
		if (owner.panelList != null) out.addAll(owner.panelList);
		out.addAll(new ArrayList<OObject>(owner.sprites));
		if (owner.tileLayers != null) out.addAll(new ArrayList<OObject>(owner.tileLayers));
		if (owner.emitters != null) out.addAll(new ArrayList<OObject>(owner.emitters));
		Scene3DPart world = Scene3DWorld.of(owner, false);
		if (world != null) out.addAll(new ArrayList<OObject>(world.nodes));
	}

	/** A stack's scripts read once: each object's handlers */
	static final class Read {
		final Map<OObject, List<Handler>> handlers = new LinkedHashMap<>();
		/** handler name (lower case) → the lines that call it */
		final Map<String, List<Object[]>> calls = new HashMap<>();
		Read(OStack stack) {
			for (OObject o : scripted(stack)) {
				List<Handler> hs = read(o.scriptList);
				if (hs.isEmpty()) continue;
				handlers.put(o, hs);
				for (Handler h : hs) for (Rec r : h.recs) if (r.kind == CALL) calls.computeIfAbsent(r.name, k -> new ArrayList<>()).add(new Object[] {o, h, r});
			}
		}
	}

	// ================================================================== the graph of an object

	static Graph of(OObject o) { return of(o, new Read(stackOf(o))); }

	static Graph of(OObject o, Read read) {
		Graph g = new Graph();
		States.Rec live = o.stateRec;
		Set<String> declared = new LinkedHashSet<>();
		if (live != null && !live.states.isEmpty()) for (String s : live.states.split("\n")) declared.add(s);
		Map<String, Edge> edges = new LinkedHashMap<>();
		Set<String> seen = new LinkedHashSet<>();
		for (Map.Entry<OObject, List<Handler>> e : read.handlers.entrySet()) {
			OObject owner = e.getKey();
			for (Handler h : e.getValue()) for (Rec r : h.recs) {
				if (r.kind == CALL || !means(o, r.ref, owner, h.name)) continue;
				if (r.kind == STATES) { if (r.name != null && (live == null || live.states.isEmpty())) for (String s : r.name.split("\n")) if (!s.isEmpty()) declared.add(s); continue; }
				if (r.kind == COMPARE) { seen.add(r.name); continue; }
				Place at = new Place(owner, r.line, h.shown, r.name, r.kind == TIMEOUT ? r.after : null);
				if (r.name == null) { g.unknownTo.add(at); continue; }
				if (r.name.isEmpty()) continue;
				seen.add(r.name);
				From from = from(o, owner, h, r.ctx, read, 0, new HashSet<>());
				for (String f : from.names) add(edges, new Edge(f, Set.of(), r.name), at);
				if (from.any) add(edges, new Edge(null, from.except, r.name), at);
			}
		}
		// the names in the order of its states, the others as they come
		Map<String, String> byLow = new LinkedHashMap<>();
		for (String s : declared) byLow.putIfAbsent(lower(s), s);
		for (Edge e : edges.values()) { if (e.from != null) byLow.putIfAbsent(lower(e.from), e.from); byLow.putIfAbsent(lower(e.to), e.to); }
		for (String s : seen) byLow.putIfAbsent(lower(s), s);
		if (live != null && !live.state.isEmpty()) byLow.putIfAbsent(lower(live.state), live.state);
		g.states.addAll(byLow.values());
		if (!declared.isEmpty()) {
			Set<String> d = new HashSet<>();
			for (String s : declared) d.add(lower(s));
			for (String s : g.states) if (!d.contains(lower(s))) g.unknown.add(s);
		}
		g.edges.addAll(edges.values());
		for (String s : g.states) {
			boolean in = false;
			for (Edge e : g.edges) if (lower(e.to).equals(lower(s)) && (e.from == null || !lower(e.from).equals(lower(s)))) { in = true; break; }
			if (!in) g.neverEntered.add(s);
		}
		g.current = live == null ? "" : live.state;
		return g;
	}
	private static void add(Map<String, Edge> edges, Edge e, Place at) {
		Edge has = edges.putIfAbsent(e.key(), e);
		(has == null ? e : has).places.add(at);
	}
	private static Set<String> lowerSet(Set<String> s) { Set<String> out = new HashSet<>(); for (String x : s) out.add(lower(x)); return out; }

	/** The states a line stands in: names, and/or any state but except */
	private static final class From {
		final Set<String> names = new LinkedHashSet<>();
		boolean any;
		Set<String> except = Set.of();
		void addAny(Set<String> ex) {
			if (!any) { any = true; except = new java.util.TreeSet<>(ex); }
			else { Set<String> keep = new java.util.TreeSet<>(); for (String x : except) if (lowerSet(ex).contains(lower(x))) keep.add(x); except = keep; }
		}
	}

	private static final int CALLS_DEEP = 4;

	private static From from(OObject o, OObject owner, Handler h, List<Ctx> ctx, Read read, int depth, Set<Handler> visiting) {
		From out = new From();
		Set<String> except = new LinkedHashSet<>();
		for (int i = ctx.size() - 1; i >= 0; i--) {
			Ctx c = ctx.get(i);
			if (!means(o, c.ref, owner, h.name)) continue;
			if (!c.not) {
				// the innermost names, less those an outer guard rules out
				for (String n : c.names) if (!lowerSet(except).contains(lower(n))) out.names.add(n);
				return out;
			}
			except.addAll(c.names);
		}
		List<Object[]> sites = read.calls.get(h.name);
		if (depth < CALLS_DEEP && sites != null && !sites.isEmpty() && visiting.add(h)) {
			for (Object[] s : sites) {
				Handler caller = (Handler) s[1];
				From f = from(o, (OObject) s[0], caller, ((Rec) s[2]).ctx, read, depth + 1, visiting);
				for (String n : f.names) if (!lowerSet(except).contains(lower(n))) out.names.add(n);
				if (f.any) { Set<String> ex = new LinkedHashSet<>(f.except); ex.addAll(except); out.addAny(ex); }
			}
			visiting.remove(h);
			return out;
		}
		out.addAny(except);
		return out;
	}

	// ================================================================== for the script check

	/** The states a reference in a script of owner names (its states, or the names a set the states line gives it in the
	 *  stack's scripts), or null: not known (no object found, or one without states) */
	static Set<String> statesOf(OStack stack, OObject owner, String ref, String handler, Read read) {
		Set<String> out = new LinkedHashSet<>();
		boolean found = false;
		for (OObject o : objects(stack)) {
			if (!means(o, ref, owner, handler)) continue;
			States.Rec r = o.stateRec;
			if (r == null || r.states.isEmpty()) return null;
			found = true;
			for (String s : r.states.split("\n")) out.add(lower(s));
		}
		if (found) return out;
		// none has states yet (made as the game runs): a set the states line with the same words
		String key = ref.startsWith("card ") || ref.startsWith("background ") ? ref.substring(ref.indexOf(' ') + 1) : ref;
		if (key.equals("me") || key.startsWith("the target") || key.startsWith("this ")) return null;
		for (List<Handler> hs : read.handlers.values()) for (Handler h : hs) for (Rec r : h.recs) {
			if (r.kind != STATES) continue;
			String k = r.ref.startsWith("card ") || r.ref.startsWith("background ") ? r.ref.substring(r.ref.indexOf(' ') + 1) : r.ref;
			if (!k.equals(key)) continue;
			if (r.name == null) return null;
			found = true;
			for (String s : r.name.split("\n")) if (!s.isEmpty()) out.add(lower(s));
		}
		return found ? out : null;
	}

	/** The objects of a stack that may have states (those with a script too, and those without) */
	private static List<OObject> objects(OStack stack) {
		List<OObject> out = new ArrayList<>();
		if (stack == null) return out;
		out.add(stack);
		for (OBackground bg : stack.backgroundsInOrder()) { out.add(bg); parts(out, bg); }
		for (OCard cd : new ArrayList<>(stack.cdCacheList)) if (cd.stack == stack) { out.add(cd); parts(out, cd); }
		out.removeIf(o -> o.stateRec == null);
		return out;
	}

	/** The state names (lower case) some line of the stack sets a state to; null: a line sets one worked out as it runs */
	static Set<String> namesSet(Read read) {
		Set<String> out = new HashSet<>();
		for (List<Handler> hs : read.handlers.values()) for (Handler h : hs) for (Rec r : h.recs) {
			if (r.kind != SET) continue;
			if (r.name == null) return null;
			out.add(lower(r.name));
		}
		return out;
	}
}
