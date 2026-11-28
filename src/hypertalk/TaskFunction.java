import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * start task function <name> with <list> (HyperZebra extension, specs/hypertalk-extension/04-background-computation.md):
 * a HyperTalk function of numbers run away from the scripts - on a thread of its own on the desktop, in a Worker of its own
 * in the browser - with a copy of its input.
 *
 * <p>What such a function may do: read the elements of its one parameter (values[i], the number of elements of values),
 * keep numbers in local variables (put, add, subtract), compute with numeric literals, +, - and *, compare numbers in an if
 * (=, is, is not, <>, <, >, <=, >=, and, or, not), repeat with a counter between two bounds, and return a number. Anything
 * else - a card or a part, a global, the stack, an external, do or value(), a call of another handler, text - is reported
 * with its line when the task starts ({@link #parse}); the same check runs in the Script Editor (ScriptLint).
 *
 * <p>The function runs in two ways that give the same result and the same errors: {@link #interpret} (the reference, plain
 * Java, binary64) and the WebAssembly module {@link #module} makes (the fast path: TalkWasmJvm on the desktop, the browser's
 * engine there). The input is one block of numbers in the module's memory. A step is a statement or a turn of a repeat; every
 * 65536 steps both look whether the task was cancelled and whether the steps went past the budget. A result that is not a
 * finite number, an element that is not there, a function that ends without return: computationError, with the line.
 */
final class TaskFunction {
	static final String COMPUTATION_ERROR = "computationError";
	/** failures the module and the interpreter give (the module writes it at ERROR_CODE) */
	static final int OK = 0, NOT_FINITE = 1, NO_ELEMENT = 2, BUDGET = 3, CANCELLED = 4, NO_RETURN = 5;
	/** how often (in steps) the budget and the cancel word are looked at */
	static final int TICK = 65536;
	/** the module's memory, in f64 slots: the count, the cancel word, the failure, its line, its value; the elements after */
	static final int COUNT = 0, CANCEL = 1, ERROR_CODE = 2, ERROR_LINE = 3, ERROR_VALUE = 4, FIRST = 5;

	/** the largest list (-Dhz.task.maxElements) */
	static int maxElements() { return intProperty("hz.task.maxElements", 1_000_000, 0, 16_000_000); }
	/** the steps a task may take (-Dhz.task.computeSteps) */
	static long maxSteps() {
		String v = System.getProperty("hz.task.computeSteps");
		try { return v == null ? 1_000_000_000L : Math.max(1, Long.parseLong(v.trim())); } catch (NumberFormatException e) { return 1_000_000_000L; }
	}
	private static int intProperty(String name, int byDefault, int min, int max) {
		String v = System.getProperty(name);
		try { return v == null ? byDefault : Math.max(min, Math.min(max, Integer.parseInt(v.trim()))); } catch (NumberFormatException e) { return byDefault; }
	}

	/** The name as declared (the task's name) */
	final String name;
	/** The function's lines as they were when the task started (the key of its module) */
	final String source;
	private final Stmt[] body;
	private final int locals;
	/** the script line (1-based) of "end <name>" */
	private final int endLine;

	private TaskFunction(String name, String source, Stmt[] body, int locals, int endLine) {
		this.name = name; this.source = source; this.body = body; this.locals = locals; this.endLine = endLine;
	}

	// ================================================================ diagnostics

	/** Why the function cannot be a task: the script line (1-based; 0 none) and the text. */
	static final class Problem extends Exception {
		private static final long serialVersionUID = 1L;
		final int line;
		final String template;
		final Object[] args;
		Problem(int line, String template, Object... args) {
			super(International.t(template, args));
			this.line = line; this.template = template; this.args = args;
		}
	}

	/** The function named in the script's lines, checked: or the first problem with it. */
	static TaskFunction parse(List<String> script, String name) throws Problem {
		if (script == null) throw new Problem(0, "There is no function {0} in this script", name);
		String want = name.toLowerCase(Locale.ROOT);
		int start = -1;
		boolean command = false;
		for (int i = 0; i < script.size(); i++) {
			String[] w = words(script.get(i));
			int k = w.length > 0 && w[0].equals("private") ? 1 : 0;
			if (w.length > k + 1 && w[k + 1].equals(want)) {
				if (w[k].equals("function")) { start = i; break; }
				if (w[k].equals("on") || w[k].equals("command")) command = true;
			}
		}
		if (start < 0) throw new Problem(0, command ? "{0} is a command handler: start task function needs a function" : "There is no function {0} in this script", name);
		return new Parser(script, start, want).parse();
	}

	/** The words of a line in lower case (for finding handlers) */
	private static String[] words(String line) {
		String t = line == null ? "" : line.trim();
		int c = t.indexOf("--");
		if (c >= 0) t = t.substring(0, c);
		t = t.trim().toLowerCase(Locale.ROOT);
		return t.isEmpty() ? new String[0] : t.split("[\\s,]+");
	}

	// ================================================================ the tree

	private abstract static class Node { int line; }
	private abstract static class Expr extends Node {}
	private static final class Num extends Expr { final double value; Num(double v) { value = v; } }
	private static final class Local extends Expr { final int slot; Local(int s) { slot = s; } }
	private static final class Count extends Expr {}
	private static final class Element extends Expr { final Expr index; Element(Expr i) { index = i; } }
	private static final class Neg extends Expr { final Expr a; Neg(Expr a) { this.a = a; } }
	private static final class Bin extends Expr { final char op; final Expr a, b; Bin(char op, Expr a, Expr b) { this.op = op; this.a = a; this.b = b; } }
	private abstract static class Cond extends Node {}
	/** op: = ≠ < > ≤ ≥ */
	private static final class Compare extends Cond { final char op; final Expr a, b; Compare(char op, Expr a, Expr b) { this.op = op; this.a = a; this.b = b; } }
	private static final class Logic extends Cond { final boolean and; final Cond a, b; Logic(boolean and, Cond a, Cond b) { this.and = and; this.a = a; this.b = b; } }
	private static final class Not extends Cond { final Cond a; Not(Cond a) { this.a = a; } }
	private abstract static class Stmt extends Node {}
	/** put e into v (add: v + e, subtract: v - e) */
	private static final class Assign extends Stmt { final int slot; final Expr value; Assign(int s, Expr v) { slot = s; value = v; } }
	private static final class If extends Stmt { final Cond cond; final Stmt[] yes, no; If(Cond c, Stmt[] y, Stmt[] n) { cond = c; yes = y; no = n; } }
	private static final class Repeat extends Stmt {
		final int counter; final Expr from, to; final boolean down; final Stmt[] body;
		Repeat(int c, Expr f, Expr t, boolean d, Stmt[] b) { counter = c; from = f; to = t; down = d; body = b; }
	}
	private static final class Return extends Stmt { final Expr value; Return(Expr v) { value = v; } }

	// ================================================================ the parser

	private static final Set<String> COMMANDS = Set.of("put", "add", "subtract", "if", "else", "repeat", "return", "end", "local");

	private static final class Parser {
		final List<String> script;
		final int header;
		final String name;
		/** the function's lines: tokens, and the script line each starts on (1-based) */
		final ArrayList<String[]> lines = new ArrayList<>();
		final ArrayList<Integer> numbers = new ArrayList<>();
		final StringBuilder source = new StringBuilder();
		final HashMap<String, Integer> slots = new HashMap<>();
		String parameter, declaredName;
		Set<String> assigned = new HashSet<>();
		int at, endLine;

		Parser(List<String> script, int header, String name) { this.script = script; this.header = header; this.name = name; }

		TaskFunction parse() throws Problem {
			int i = header;
			String[] head = null;
			boolean ended = false;
			while (i < script.size()) {
				int first = i;
				StringBuilder text = new StringBuilder(strip(script.get(i), i + 1));
				// a line continued with ¬ (or \ as OpenXTalk writes it) goes on on the next
				while (endsContinued(text) && i + 1 < script.size()) { text.setLength(text.length() - 1); text.append(' ').append(strip(script.get(++i), i + 1)); }
				i++;
				source.append(text).append('\n');
				String[] t = tokens(text.toString(), first + 1);
				if (first == header) { head = t; continue; }
				if (t.length == 0) continue;
				if (t[0].equals("end") && t.length == 2 && t[1].equals(name)) { endLine = first + 1; ended = true; break; }
				lines.add(t);
				numbers.add(first + 1);
			}
			if (!ended) throw new Problem(header + 1, "The function {0} has no end {0}", name);
			// function name param: one parameter, the list
			int k = head.length > 0 && head[0].equals("private") ? 1 : 0;
			declaredName = declared(script.get(header));
			ArrayList<String> params = new ArrayList<>();
			for (int j = k + 2; j < head.length; j++) if (!head[j].equals(",")) params.add(head[j]);
			if (params.size() != 1) throw new Problem(header + 1, "A task function takes one parameter, the list of numbers ({0} has {1})", declaredName, params.size());
			parameter = params.get(0);
			checkName(parameter, header + 1);
			Stmt[] body = block(false);
			if (at < lines.size()) throw new Problem(numbers.get(at), "{0} does not belong here", String.join(" ", lines.get(at)));
			return new TaskFunction(declaredName, source.toString(), body, slots.size(), endLine);
		}

		private static boolean endsContinued(StringBuilder b) { int n = b.length(); return n > 0 && (b.charAt(n - 1) == '¬' || b.charAt(n - 1) == '\\'); }

		/** the name as the function line writes it */
		private String declared(String line) {
			String[] parts = line.trim().split("\\s+");
			int k = parts.length > 0 && parts[0].equalsIgnoreCase("private") ? 1 : 0;
			return parts.length > k + 1 ? parts[k + 1].replace(",", "") : name;
		}

		/** the line without its comment; text in quotes is no number */
		private String strip(String line, int number) throws Problem {
			String t = line == null ? "" : line;
			int c = t.indexOf("--");
			if (c >= 0) t = t.substring(0, c);
			if (t.indexOf('"') >= 0) throw new Problem(number, "Text in quotes cannot be used in a task function: only numbers");
			return t.trim();
		}

		private String[] tokens(String text, int number) throws Problem {
			ArrayList<String> out = new ArrayList<>();
			for (int i = 0; i < text.length(); ) {
				char c = text.charAt(i);
				if (Character.isWhitespace(c)) { i++; continue; }
				int j = i + 1;
				if (c >= '0' && c <= '9' || c == '.' && i + 1 < text.length() && Character.isDigit(text.charAt(i + 1))) {
					while (j < text.length() && (Character.isDigit(text.charAt(j)) || text.charAt(j) == '.')) j++;
				} else if (Character.isLetter(c) || c == '_') {
					while (j < text.length() && (Character.isLetterOrDigit(text.charAt(j)) || text.charAt(j) == '_')) j++;
				} else if ("+-*/()[]=<>≤≥≠,&^".indexOf(c) >= 0) {
					if (j < text.length() && (c == '<' && (text.charAt(j) == '=' || text.charAt(j) == '>') || c == '>' && text.charAt(j) == '=')) j++;
				} else throw new Problem(number, "\"{0}\" cannot be used in a task function", String.valueOf(c));
				out.add(text.substring(i, j).toLowerCase(Locale.ROOT));
				i = j;
			}
			return out.toArray(new String[0]);
		}

		private void checkName(String n, int number) throws Problem {
			if (!n.matches("[a-z_][a-z0-9_]*")) throw new Problem(number, "{0} cannot be a variable of a task function", n);
			if (n.equals("me") || n.equals("the") || n.equals("target") || isConstant(n) || COMMANDS.contains(n))
				throw new Problem(number, "{0} cannot be a variable of a task function", n);
		}

		private int slot(String n, int number) throws Problem {
			checkName(n, number);
			if (n.equals(parameter)) throw new Problem(number, "The list {0} cannot be changed: put the number into a local variable", n);
			Integer s = slots.get(n);
			if (s == null) { s = slots.size(); slots.put(n, s); }
			return s;
		}

		// ---- statements

		/** statements up to "else" or "end …" (not taken) or the end of the function */
		private Stmt[] block(boolean nested) throws Problem {
			ArrayList<Stmt> out = new ArrayList<>();
			while (at < lines.size()) {
				String[] t = lines.get(at);
				if (t[0].equals("else") || t[0].equals("end")) {
					if (!nested) throw new Problem(numbers.get(at), "{0} does not belong here", String.join(" ", t));
					break;
				}
				int number = numbers.get(at++);
				Stmt s = statement(t, 0, number, true);
				if (s != null) out.add(s);
			}
			return out.toArray(new Stmt[0]);
		}

		/** the statement in t from k; block: it is a line of its own (if and repeat may open a block) */
		private Stmt statement(String[] t, int k, int number, boolean block) throws Problem {
			String w = t[k];
			Stmt s;
			switch (w) {
				case "put": {
					int into = lastTop(t, k + 1, "into");
					if (into < 0) throw new Problem(number, "put in a task function needs the form: put <number> into <variable>");
					if (into != t.length - 2) throw new Problem(number, "put in a task function puts a number into a local variable only");
					Expr e = expression(t, k + 1, into, number);
					int v = slot(t[into + 1], number);
					assigned.add(t[into + 1]);
					s = new Assign(v, e);
					break;
				}
				case "add": case "subtract": {
					String join = w.equals("add") ? "to" : "from";
					int j = lastTop(t, k + 1, join);
					if (j < 0 || j != t.length - 2) throw new Problem(number, "{0} in a task function needs the form: {0} <number> {1} <variable>", w, join);
					Expr e = expression(t, k + 1, j, number);
					String var = t[j + 1];
					int v = slot(var, number);
					if (!assigned.contains(var)) throw new Problem(number, "{0} has no number yet on this line: put one into it first", var);
					Local l = new Local(v); l.line = number;
					s = new Assign(v, bin(w.equals("add") ? '+' : '-', l, e, number));
					break;
				}
				case "return": {
					if (t.length == k + 1) throw new Problem(number, "return in a task function needs a number");
					s = new Return(expression(t, k + 1, t.length, number));
					break;
				}
				case "if": s = conditional(t, k, number, block); break;
				case "repeat":
					if (!block) throw new Problem(number, "repeat must start its own line");
					s = repeat(t, k, number);
					break;
				case "local":
					for (int j = k + 1; j < t.length; j++) if (!t[j].equals(",")) slot(t[j], number);
					return null;
				case "global": throw new Problem(number, "Global variables cannot be used in a task function");
				case "exit": case "next": case "pass": case "throw":
					throw new Problem(number, "{0} cannot be used in a task function", w);
				default:
					throw new Problem(number, "{0} cannot be used in a task function: only put, add, subtract, if, repeat with and return", w);
			}
			s.line = number;
			return s;
		}

		private Stmt conditional(String[] t, int k, int number, boolean block) throws Problem {
			int then = firstTop(t, k + 1, "then");
			if (then < 0) throw new Problem(number, "if needs then");
			Cond c = condition(t, k + 1, then, number);
			Set<String> before = new HashSet<>(assigned);
			Stmt[] yes, no = new Stmt[0];
			boolean single = then + 1 < t.length;
			if (single) yes = new Stmt[] {statement(t, then + 1, number, false)};
			else {
				if (!block) throw new Problem(number, "if … then on one line needs its statement after then");
				yes = block(true);
			}
			Set<String> afterYes = assigned;
			assigned = new HashSet<>(before);
			boolean closed = false;
			if (block && at < lines.size() && lines.get(at)[0].equals("else")) {
				String[] e = lines.get(at);
				int eNumber = numbers.get(at++);
				if (e.length == 1) {
					no = block(true);
					closed = needEndIf(eNumber);
				} else if (e[1].equals("if")) {
					// else if …: the if that follows takes the end if
					Stmt inner = conditional(e, 1, eNumber, true);
					inner.line = eNumber;
					no = new Stmt[] {inner};
					closed = true;
				} else {
					no = new Stmt[] {statement(e, 1, eNumber, false)};
					if (!single) closed = needEndIf(eNumber);
				}
			}
			if (!single && !closed) needEndIf(number);
			afterYes.retainAll(assigned);
			assigned = afterYes;
			return new If(c, yes, no);
		}

		private boolean needEndIf(int number) throws Problem {
			if (at < lines.size() && lines.get(at).length == 2 && lines.get(at)[0].equals("end") && lines.get(at)[1].equals("if")) { at++; return true; }
			throw new Problem(number, "This if has no end if");
		}

		private Stmt repeat(String[] t, int k, int number) throws Problem {
			if (t.length < k + 2 || !t[k + 1].equals("with"))
				throw new Problem(number, "A task function repeats only with a counter and two bounds: repeat with <variable> = <number> to <number>");
			if (t.length < k + 6 || !t[k + 3].equals("="))
				throw new Problem(number, "repeat with needs the form: repeat with <variable> = <number> to <number>");
			String var = t[k + 2];
			int to = firstTop(t, k + 4, "to");
			if (to < 0) throw new Problem(number, "repeat with needs to and the last value");
			boolean down = t[to - 1].equals("down");
			Expr from = expression(t, k + 4, down ? to - 1 : to, number);
			Expr end = expression(t, to + 1, t.length, number);
			int counter = slot(var, number);
			Set<String> before = new HashSet<>(assigned);
			assigned.add(var);
			Stmt[] body = block(true);
			if (at >= lines.size() || !(lines.get(at).length == 2 && lines.get(at)[0].equals("end") && lines.get(at)[1].equals("repeat")))
				throw new Problem(number, "This repeat has no end repeat");
			at++;
			assigned = before; // (a repeat may not run once: what it puts is not known after it)
			return new Repeat(counter, from, end, down, body);
		}

		// ---- expressions: t[from, to)

		private Cond condition(String[] t, int from, int to, int number) throws Problem {
			int[] p = {from};
			Cond c = or(t, p, to, number);
			if (p[0] != to) throw new Problem(number, "\"{0}\" cannot be used here in a task function", t[p[0]]);
			return c;
		}
		private Cond or(String[] t, int[] p, int to, int number) throws Problem {
			Cond a = and(t, p, to, number);
			while (p[0] < to && t[p[0]].equals("or")) { p[0]++; Cond b = and(t, p, to, number); a = new Logic(false, a, b); a.line = number; }
			return a;
		}
		private Cond and(String[] t, int[] p, int to, int number) throws Problem {
			Cond a = not(t, p, to, number);
			while (p[0] < to && t[p[0]].equals("and")) { p[0]++; Cond b = not(t, p, to, number); a = new Logic(true, a, b); a.line = number; }
			return a;
		}
		private Cond not(String[] t, int[] p, int to, int number) throws Problem {
			if (p[0] < to && t[p[0]].equals("not")) { p[0]++; Cond c = new Not(not(t, p, to, number)); c.line = number; return c; }
			if (p[0] < to && t[p[0]].equals("(") && isConditionInParens(t, p[0], to)) {
				int close = matching(t, p[0], to, number);
				Cond c = condition(t, p[0] + 1, close, number);
				p[0] = close + 1;
				return c;
			}
			Expr a = sum(t, p, to, number);
			if (p[0] >= to) throw new Problem(number, "if in a task function compares numbers: =, <>, <, >, <= or >=");
			String op = t[p[0]++];
			char code;
			switch (op) {
				case "=": code = '='; break;
				case "is":
					if (p[0] < to && t[p[0]].equals("not")) { p[0]++; code = '≠'; } else code = '=';
					break;
				case "<>": case "≠": code = '≠'; break;
				case "<": code = '<'; break;
				case ">": code = '>'; break;
				case "<=": case "≤": code = '≤'; break;
				case ">=": case "≥": code = '≥'; break;
				default: throw new Problem(number, "\"{0}\" cannot be used here in a task function", op);
			}
			Expr b = sum(t, p, to, number);
			Cond c = new Compare(code, a, b); c.line = number;
			return c;
		}
		/** ( … ) holds a comparison (not a number) */
		private boolean isConditionInParens(String[] t, int open, int to) {
			int depth = 0;
			for (int i = open; i < to; i++) {
				String w = t[i];
				if (w.equals("(") || w.equals("[")) depth++;
				else if (w.equals(")") || w.equals("]")) { if (--depth == 0) return false; }
				else if (depth == 1 && (w.equals("=") || w.equals("<") || w.equals(">") || w.equals("<=") || w.equals(">=") || w.equals("<>") || w.equals("is")
					|| w.equals("and") || w.equals("or") || w.equals("not") || w.equals("≤") || w.equals("≥") || w.equals("≠"))) return true;
			}
			return false;
		}

		private Expr expression(String[] t, int from, int to, int number) throws Problem {
			if (from >= to) throw new Problem(number, "A number is missing here");
			int[] p = {from};
			Expr e = sum(t, p, to, number);
			if (p[0] != to) {
				String w = t[p[0]];
				if ("= < > <= >= <> is ≤ ≥ ≠ and or".contains(w))
					throw new Problem(number, "A comparison gives true or false, no number: a task function compares only in if");
				throw new Problem(number, "\"{0}\" cannot be used here in a task function", w);
			}
			return e;
		}
		private Expr sum(String[] t, int[] p, int to, int number) throws Problem {
			Expr a = product(t, p, to, number);
			while (p[0] < to && (t[p[0]].equals("+") || t[p[0]].equals("-"))) { char op = t[p[0]++].charAt(0); a = bin(op, a, product(t, p, to, number), number); }
			return a;
		}
		private Expr product(String[] t, int[] p, int to, int number) throws Problem {
			Expr a = unary(t, p, to, number);
			while (p[0] < to) {
				String w = t[p[0]];
				if (w.equals("*")) { p[0]++; a = bin('*', a, unary(t, p, to, number), number); continue; }
				if (w.equals("/") || w.equals("div") || w.equals("mod") || w.equals("^"))
					throw new Problem(number, "{0} cannot be used in a task function: only +, - and *", w);
				break;
			}
			return a;
		}
		private Expr unary(String[] t, int[] p, int to, int number) throws Problem {
			if (p[0] < to && t[p[0]].equals("-")) { p[0]++; Expr e = new Neg(unary(t, p, to, number)); e.line = number; return e; }
			return primary(t, p, to, number);
		}
		private Expr primary(String[] t, int[] p, int to, int number) throws Problem {
			if (p[0] >= to) throw new Problem(number, "A number is missing here");
			String w = t[p[0]++];
			Expr e;
			if (w.equals("(")) {
				int close = matching(t, p[0] - 1, to, number);
				e = expression(t, p[0], close, number);
				p[0] = close + 1;
				return e;
			}
			if (Character.isDigit(w.charAt(0)) || w.charAt(0) == '.') {
				if (!w.matches("[0-9]+(\\.[0-9]*)?|\\.[0-9]+")) throw new Problem(number, "{0} is not a number", w);
				double v = Double.parseDouble(w);
				if (!Double.isFinite(v)) throw new Problem(number, "{0} is too large a number", w);
				e = new Num(v);
			}
			// the number of elements of|in values (the may be left out)
			else if (w.equals("the") || w.equals("number")) {
				int q = w.equals("the") ? p[0] : p[0] - 1; // (at "number")
				boolean count = q + 3 < to && t[q].equals("number") && t[q + 1].equals("of")
					&& (t[q + 2].equals("elements") || t[q + 2].equals("items")) && (t[q + 3].equals("of") || t[q + 3].equals("in"));
				if (!count) throw new Problem(number, "{0} cannot be used in a task function: only the number of elements of {1}",
					w.equals("the") && p[0] < to ? "the " + t[p[0]] : w, parameter);
				if (q + 4 >= to || !t[q + 4].equals(parameter))
					throw new Problem(number, "A task function counts only the elements of its list {0}", parameter);
				p[0] = q + 5;
				e = new Count();
			}
			else if (w.equals(parameter)) {
				if (p[0] >= to || !t[p[0]].equals("["))
					throw new Problem(number, "The list {0} is read an element at a time: {0}[i]", parameter);
				int close = matching(t, p[0], to, number);
				Expr index = expression(t, p[0] + 1, close, number);
				p[0] = close + 1;
				e = new Element(index);
			}
			else if (Character.isLetter(w.charAt(0)) || w.charAt(0) == '_') {
				if (p[0] < to && t[p[0]].equals("("))
					throw new Problem(number, "{0}() cannot be called from a task function: it only computes with its own numbers", w);
				if (isConstant(w)) throw new Problem(number, "The constant {0} cannot be used in a task function: write the number", w);
				if (isObjectWord(w)) throw new Problem(number, "{0} cannot be used in a task function: it has no cards, parts or stacks", w);
				if (!slots.containsKey(w) || !assigned.contains(w)) throw new Problem(number, "{0} has no number yet on this line: put one into it first", w);
				e = new Local(slots.get(w));
			}
			else throw new Problem(number, "\"{0}\" cannot be used here in a task function", w);
			e.line = number;
			return e;
		}

		private int matching(String[] t, int open, int to, int number) throws Problem {
			String o = t[open], c = o.equals("(") ? ")" : "]";
			int depth = 0;
			for (int i = open; i < to; i++) {
				if (t[i].equals("(") || t[i].equals("[")) depth++;
				else if (t[i].equals(")") || t[i].equals("]")) { if (--depth == 0) { if (!t[i].equals(c)) break; return i; } }
			}
			throw new Problem(number, "{0} is not closed", o);
		}
		private int lastTop(String[] t, int from, String word) {
			int depth = 0, found = -1;
			for (int i = from; i < t.length; i++) {
				if (t[i].equals("(") || t[i].equals("[")) depth++;
				else if (t[i].equals(")") || t[i].equals("]")) depth--;
				else if (depth == 0 && t[i].equals(word)) found = i;
			}
			return found;
		}
		private int firstTop(String[] t, int from, String word) {
			int depth = 0;
			for (int i = from; i < t.length; i++) {
				if (t[i].equals("(") || t[i].equals("[")) depth++;
				else if (t[i].equals(")") || t[i].equals("]")) depth--;
				else if (depth == 0 && t[i].equals(word)) return i;
			}
			return -1;
		}
		private Expr bin(char op, Expr a, Expr b, int number) { Expr e = new Bin(op, a, b); e.line = number; return e; }
	}

	private static final Set<String> OBJECT_WORDS = Set.of("card", "cd", "background", "bkgnd", "bg", "button", "btn", "field", "fld",
		"stack", "me", "target", "it", "msg", "window", "menu", "shape", "panel", "selection", "url", "file", "this", "word", "char",
		"character", "line", "item");
	private static final Set<String> CONSTANTS = Set.of("pi", "empty", "true", "false", "quote", "return", "space", "tab",
		"comma", "colon", "linefeed", "formfeed", "cr", "lf", "crlf", "eof", "up", "down", "zero", "one", "two", "three", "four",
		"five", "six", "seven", "eight", "nine", "ten", "infinity");
	/** a HyperTalk constant (the script engine's list once it is set up) */
	private static boolean isConstant(String w) { return CONSTANTS.contains(w) || TTalk.constantSet != null && TTalk.constantSet.contains(w); }
	private static boolean isObjectWord(String w) { return OBJECT_WORDS.contains(w) && !w.equals("it"); }

	// ================================================================ the input

	/**
	 * The numbers of one list (a 1-based array without gaps, or a dictionary keyed 1 … n), each a finite number as HyperTalk
	 * reads it; empty is an empty list. A copy: the variable may change afterwards.
	 */
	static double[] numbers(String value) throws xTalkException {
		if (value == null || value.isEmpty()) return new double[0];
		if (!TalkCollection.isCollection(value))
			throw new xTalkException("start task function needs a list of numbers, such as [3, 8, 21]");
		TalkCollection c = TalkCollection.decode(value);
		List<String> items = c.arrayItems();
		if (items == null) {
			// one pass over the entries, each put at its key's place: looking each key up costs a scan of the whole map in the
			// web player (TeaVM's unmodifiable map is an AbstractMap), 7.5 s for 40,000 elements
			java.util.Map<String, String> entries = c.dictionaryEntries();
			int n = entries.size();
			String[] ordered = new String[n];
			for (java.util.Map.Entry<String, String> e : entries.entrySet()) {
				int k = keyIndex(e.getKey(), n);
				if (k < 0) throw new xTalkException("start task function needs a list whose keys are 1 to {0} without gaps", n);
				ordered[k] = e.getValue();
			}
			items = java.util.Arrays.asList(ordered); // (n distinct keys, each 1 to n: no gaps)
		}
		if (items.size() > maxElements()) throw new xTalkException("The list has {0} elements; a task takes {1} at most", items.size(), maxElements());
		double[] out = new double[items.size()];
		for (int i = 0; i < out.length; i++) {
			String s = items.get(i), t = s.trim();
			if (!isNumber(t)) throw new xTalkException("Element {0} of the list is not a number: {1}", i + 1, s.length() > 40 ? s.substring(0, 40) + "…" : s);
			double d = TTalk.parseNumber(t);
			if (!Double.isFinite(d)) throw new xTalkException("Element {0} of the list is not a finite number", i + 1);
			out[i] = d;
		}
		return out;
	}

	/** The place of a key "1" to "n" written as Integer.toString writes it (so "01" or " 1" is no such key), or -1 */
	static int keyIndex(String key, int n) {
		int len = key.length();
		if (len == 0 || len > 10 || key.charAt(0) == '0') return -1;
		long v = 0;
		for (int i = 0; i < len; i++) {
			char ch = key.charAt(i);
			if (ch < '0' || ch > '9') return -1;
			v = v * 10 + (ch - '0');
		}
		return v >= 1 && v <= n ? (int) (v - 1) : -1;
	}

	/** TTalk.isNumberString of a trimmed text, without the regular expression (-?(digits.?digits*|.digits+): no + or
	 *  exponent); a list of 200,000 numbers is read in a third of the time */
	static boolean isNumber(String t) {
		int n = t.length(), i = n > 0 && t.charAt(0) == '-' ? 1 : 0, digits = 0;
		while (i < n && t.charAt(i) >= '0' && t.charAt(i) <= '9') { i++; digits++; }
		if (i < n && t.charAt(i) == '.') {
			i++;
			while (i < n && t.charAt(i) >= '0' && t.charAt(i) <= '9') { i++; digits++; }
		}
		return i == n && digits > 0;
	}

	/** The memory a run starts with: the count, the cancel word, room for a failure, the numbers */
	static double[] io(double[] numbers) {
		double[] io = new double[FIRST + numbers.length];
		io[COUNT] = numbers.length;
		System.arraycopy(numbers, 0, io, FIRST, numbers.length);
		return io;
	}

	// ================================================================ the reference: plain Java

	/** A failure of a run: the code (NOT_FINITE …), its script line and value */
	static final class Fault extends Exception {
		private static final long serialVersionUID = 1L;
		final int code, line; final double value;
		Fault(int code, int line, double value) { super(null, null, false, false); this.code = code; this.line = line; this.value = value; }
	}

	/** Runs the function on io (as {@link #io} makes it; io[CANCEL] may be set meanwhile by another thread: a volatile read
	 *  through {@code cancelled}). */
	double interpret(double[] io, long budget, java.util.function.BooleanSupplier cancelled) throws Fault {
		Run r = new Run(io, budget, cancelled, locals);
		try { r.block(body); }
		catch (Returned v) { return v.value; }
		throw new Fault(NO_RETURN, endLine, 0);
	}

	private static final class Returned extends Exception {
		private static final long serialVersionUID = 1L;
		final double value;
		Returned(double v) { super(null, null, false, false); value = v; }
	}

	private static final class Run {
		final double[] io, vars;
		final int n;
		final long budget;
		final java.util.function.BooleanSupplier cancelled;
		int tick = TICK;
		long total;
		Run(double[] io, long budget, java.util.function.BooleanSupplier cancelled, int locals) {
			this.io = io; this.budget = budget; this.cancelled = cancelled; vars = new double[locals]; n = (int) io[COUNT];
		}
		void step() throws Fault {
			if (--tick == 0) {
				tick = TICK;
				total += TICK;
				if (total > budget) throw new Fault(BUDGET, 0, 0);
				if (cancelled != null && cancelled.getAsBoolean()) throw new Fault(CANCELLED, 0, 0);
			}
		}
		void block(Stmt[] list) throws Fault, Returned { for (Stmt s : list) stmt(s); }
		void stmt(Stmt s) throws Fault, Returned {
			step();
			if (s instanceof Assign) { Assign a = (Assign) s; vars[a.slot] = eval(a.value); }
			else if (s instanceof If) { If i = (If) s; block(test(i.cond) ? i.yes : i.no); }
			else if (s instanceof Repeat) {
				Repeat r = (Repeat) s;
				double cur = eval(r.from), bound = eval(r.to);
				while (true) {
					step();
					if (r.down ? cur < bound : cur > bound) break;
					vars[r.counter] = cur;
					block(r.body);
					cur = finite(r.down ? cur - 1 : cur + 1, r.line);
				}
			}
			else throw new Returned(eval(((Return) s).value));
		}
		boolean test(Cond c) throws Fault {
			if (c instanceof Compare) {
				Compare k = (Compare) c;
				double a = eval(k.a), b = eval(k.b);
				switch (k.op) {
					case '=': return a == b;
					case '≠': return a != b;
					case '<': return a < b;
					case '>': return a > b;
					case '≤': return a <= b;
					default: return a >= b;
				}
			}
			if (c instanceof Logic) { Logic l = (Logic) c; return l.and ? test(l.a) && test(l.b) : test(l.a) || test(l.b); }
			return !test(((Not) c).a);
		}
		double eval(Expr e) throws Fault {
			if (e instanceof Num) return ((Num) e).value;
			if (e instanceof Local) return vars[((Local) e).slot];
			if (e instanceof Count) return n;
			if (e instanceof Neg) return -eval(((Neg) e).a);
			if (e instanceof Element) {
				double i = eval(((Element) e).index);
				if (i != Math.floor(i) || i < 1 || i > n) throw new Fault(NO_ELEMENT, e.line, i);
				return io[FIRST + (int) i - 1];
			}
			Bin b = (Bin) e;
			double x = eval(b.a), y = eval(b.b);
			return finite(b.op == '+' ? x + y : b.op == '-' ? x - y : x * y, b.line);
		}
		static double finite(double v, int line) throws Fault {
			if (v - v != 0) throw new Fault(NOT_FINITE, line, v);
			return v;
		}
	}

	// ================================================================ the fast path: one WebAssembly module

	/** The pages of memory a list of n numbers needs (a power of two, so lists of near sizes share a module) */
	static int pages(int n) {
		long bytes = (FIRST + (long) n) * 8;
		int p = 1;
		while ((long) p * 65536 < bytes) p <<= 1;
		return p;
	}

	/**
	 * The module: one exported function run() -> f64 and its own memory "mem" of {@code pages} (the io: COUNT, CANCEL, the
	 * failure's code, line and value, the elements). A failure writes its code, line and value and returns NaN.
	 */
	byte[] module(int pages, long budget) {
		Emit m = new Emit(locals, budget);
		m.block(body);
		m.fail(NO_RETURN, endLine);
		m.code.op(0x0b);
		TalkWasm.Bytes module = new TalkWasm.Bytes().data(new byte[] {0, 97, 115, 109, 1, 0, 0, 0});
		module.section(1, new TalkWasm.Bytes().u(1).op(0x60).u(0).u(1).op(0x7c));
		module.section(3, new TalkWasm.Bytes().u(1).u(0));
		module.section(5, new TalkWasm.Bytes().u(1).op(0).u(pages));
		module.section(6, new TalkWasm.Bytes().u(1).op(0x7f).op(0).op(0x41).op(1).op(0x0b));
		module.section(7, new TalkWasm.Bytes().u(3).text("run").op(0).u(0).text("mem").op(2).u(0).text("numeric").op(3).u(0));
		// local 0: the i32 step counter; then the f64s (the variables from 1)
		TalkWasm.Bytes fn = new TalkWasm.Bytes().u(2).u(1).op(0x7f).u(m.next - 1).op(0x7c).data(m.code.toByteArray());
		module.section(10, new TalkWasm.Bytes().u(1).u(fn.size()).data(fn.toByteArray()));
		return module.toByteArray();
	}

	private static final class Emit {
		final TalkWasm.Bytes code = new TalkWasm.Bytes();
		final int scratch, total, tick = 0;
		/** the next f64 local (0 is the i32 tick; variable slot s is local s + 1) */
		int next;
		final long budget;
		Emit(int locals, long budget) {
			this.budget = budget;
			next = 1 + locals;
			scratch = next++;
			total = next++;
			code.op(0x41); sleb(TICK); code.set(tick);
		}
		int temp() { return next++; }
		static int var(int slot) { return slot + 1; }
		void sleb(long v) {
			while (true) {
				int b = (int) (v & 127); v >>= 7;
				boolean done = v == 0 && (b & 64) == 0 || v == -1 && (b & 64) != 0;
				code.op(done ? b : b | 128);
				if (done) return;
			}
		}
		void i32(int v) { code.op(0x41); sleb(v); }
		/** f64.store/load at a slot of the io */
		void store(int slot) { code.op(0x39).u(3).u(slot * 8); }
		void load(int slot) { code.op(0x2b).u(3).u(slot * 8); }
		/** the failure: code, line (and the value in scratch when withValue), then return NaN */
		void fail(int c, int line) { fail(c, line, false); }
		void fail(int c, int line, boolean withValue) {
			i32(0); code.number(c); store(ERROR_CODE);
			i32(0); code.number(line); store(ERROR_LINE);
			i32(0); if (withValue) code.get(scratch); else code.number(0); store(ERROR_VALUE);
			code.number(Double.NaN).op(0x0f);
		}
		void step() {
			code.get(tick); i32(1); code.op(0x6b).op(0x22).u(tick).op(0x45).op(0x04).op(0x40);
			i32(TICK); code.set(tick);
			code.get(total).number(TICK).op(0xa0).op(0x22).u(total).number((double) budget).op(0x64).op(0x04).op(0x40); fail(BUDGET, 0); code.op(0x0b);
			i32(0); load(CANCEL); code.number(0).op(0x62).op(0x04).op(0x40); fail(CANCELLED, 0); code.op(0x0b);
			code.op(0x0b);
		}
		/** the f64 on the stack must be finite (x - x is 0 only then) */
		void finite(int line) {
			code.op(0x22).u(scratch).get(scratch).op(0xa1).number(0).op(0x62).op(0x04).op(0x40); fail(NOT_FINITE, line, true); code.op(0x0b);
			code.get(scratch);
		}
		void block(Stmt[] list) { for (Stmt s : list) stmt(s); }
		void stmt(Stmt s) {
			step();
			if (s instanceof Assign) { Assign a = (Assign) s; expr(a.value); code.set(var(a.slot)); }
			else if (s instanceof If) {
				If i = (If) s;
				cond(i.cond);
				code.op(0x04).op(0x40);
				block(i.yes);
				if (i.no.length > 0) { code.op(0x05); block(i.no); }
				code.op(0x0b);
			}
			else if (s instanceof Repeat) {
				Repeat r = (Repeat) s;
				int cur = temp(), bound = temp();
				expr(r.from); code.set(cur);
				expr(r.to); code.set(bound);
				code.op(0x02).op(0x40).op(0x03).op(0x40);
				step();
				code.get(cur).get(bound).op(r.down ? 0x63 : 0x64).op(0x0d).u(1);
				code.get(cur).set(var(r.counter));
				block(r.body);
				code.get(cur).number(1).op(r.down ? 0xa1 : 0xa0); finite(r.line); code.set(cur);
				code.op(0x0c).u(0).op(0x0b).op(0x0b);
			}
			else { expr(((Return) s).value); code.op(0x0f); }
		}
		void cond(Cond c) {
			if (c instanceof Compare) {
				Compare k = (Compare) c;
				expr(k.a); expr(k.b);
				code.op(k.op == '=' ? 0x61 : k.op == '≠' ? 0x62 : k.op == '<' ? 0x63 : k.op == '>' ? 0x64 : k.op == '≤' ? 0x65 : 0x66);
			} else if (c instanceof Logic) {
				Logic l = (Logic) c;
				cond(l.a);
				code.op(0x04).op(0x7f);
				if (l.and) { cond(l.b); code.op(0x05); i32(0); }
				else { i32(1); code.op(0x05); cond(l.b); }
				code.op(0x0b);
			} else { cond(((Not) c).a); code.op(0x45); }
		}
		void expr(Expr e) {
			if (e instanceof Num) code.number(((Num) e).value);
			else if (e instanceof Local) code.get(var(((Local) e).slot));
			else if (e instanceof Count) { i32(0); load(COUNT); }
			else if (e instanceof Neg) { expr(((Neg) e).a); code.op(0x9a); }
			else if (e instanceof Element) {
				expr(((Element) e).index);
				code.set(scratch);
				// not whole, below 1 or past the count: no element
				code.get(scratch).get(scratch).op(0x9c).op(0x62);
				code.get(scratch).number(1).op(0x63).op(0x72);
				code.get(scratch); i32(0); load(COUNT); code.op(0x64).op(0x72);
				code.op(0x04).op(0x40); fail(NO_ELEMENT, e.line, true); code.op(0x0b);
				code.get(scratch).op(0xaa); i32(8); code.op(0x6c);
				code.op(0x2b).u(3).u((FIRST - 1) * 8);
			}
			else {
				Bin b = (Bin) e;
				expr(b.a); expr(b.b);
				code.op(b.op == '+' ? 0xa0 : b.op == '-' ? 0xa1 : 0xa2);
				finite(b.line);
			}
		}
	}

	// ================================================================ results

	/** The task's value: the number in HyperTalk's default numberFormat (0.######), as a function's result prints */
	static String text(double v) {
		if (v == 0) return "0";
		if (TTalk.isPlainWholeNumber(v)) return Long.toString((long) v);
		if (Math.abs(v) < TalkNumbers.FRACTION) return TalkNumbers.text(v);
		return TTalk.negativeSignTakesZero(Platform.get().formatNumber(TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE, v), TTalk.DEFAULT_NUMBER_FORMAT);
	}

	/** taskFailed's text for a failure (the function's name and the line it ran) */
	String faultText(int code, int line, double value) {
		switch (code) {
			case NOT_FINITE: return new xTalkException("{0}, line {1}: the result is not a finite number", name, line).getMessage();
			case NO_ELEMENT: return new xTalkException("{0}, line {1}: the list has no element {2}", name, line, TTalk.formatRawNumber(value)).getMessage();
			case BUDGET: return new xTalkException("{0}: the computation took more than {1} steps", name, maxStepsText()).getMessage();
			case NO_RETURN: return new xTalkException("{0}, line {1}: the function ended without returning a number", name, line).getMessage();
			default: return new xTalkException("{0}: the computation could not run", name).getMessage();
		}
	}
	private String maxStepsText() { return Long.toString(maxSteps()); }

	/** One run with either path: the outcome as ScriptTasks reports it (cancelled: null) */
	ScriptTasks.Outcome outcome(double result, int code, int line, double value) {
		if (code == CANCELLED) return null;
		if (code != OK) return ScriptTasks.Outcome.failed(COMPUTATION_ERROR, faultText(code, line, value));
		if (!Double.isFinite(result)) return ScriptTasks.Outcome.failed(COMPUTATION_ERROR, faultText(NOT_FINITE, endLine, result));
		return ScriptTasks.Outcome.done(text(result));
	}

	// ================================================================ the desktop's runs (and the tests')

	/** How the last run went: the path ("wasm"/"interpreter"), nanoseconds to get ready (module, memory) and to compute */
	static volatile String lastPath = "";
	static volatile long lastPrepareNanos, lastComputeNanos;

	/** Compiled modules waiting to be used again, by their bytes (a module's memory belongs to one run at a time) */
	private static final HashMap<String, ArrayList<TalkWasm.Code>> idle = new HashMap<>();

	private static String key(byte[] module) { return java.util.Base64.getEncoder().encodeToString(module); }

	/** -Dhz.task.compute: auto (the module when the backend translates it), interpreter, wasm (the module or a failure) */
	static String computeMode() { return System.getProperty("hz.task.compute", "auto").trim().toLowerCase(Locale.ROOT); }

	/**
	 * Runs the work here, on the calling thread (the desktop's task thread): the module through TalkWasm.backend
	 * (TalkWasmJvm) unless the mode is interpreter or it cannot be made, else the interpreter. {@code running} gets the
	 * compiled code while it runs (its cancel word is set through Code.signal).
	 */
	ScriptTasks.Outcome runHere(double[] numbers, ScriptTasks.Work work, java.util.function.Consumer<TalkWasm.Code> running) {
		long t0 = System.nanoTime();
		long budget = maxSteps();
		double[] io = io(numbers);
		String mode = computeMode();
		TalkWasm.Code code = null;
		byte[] module = null;
		if (!mode.equals("interpreter") && TalkWasm.backend != null) {
			module = module(pages(numbers.length), budget);
			String k = key(module);
			synchronized (idle) { ArrayList<TalkWasm.Code> list = idle.get(k); if (list != null && !list.isEmpty()) code = list.remove(list.size() - 1); }
			if (code == null) { try { code = TalkWasm.backend.compile(module); } catch (RuntimeException e) { code = null; } }
		}
		if (code == null && mode.equals("wasm")) return ScriptTasks.Outcome.failed(COMPUTATION_ERROR, faultText(-1, 0, 0));
		if (code != null) {
			running.accept(code);
			long t1 = System.nanoTime();
			double r;
			try { r = code.runMemory(io); }
			catch (RuntimeException e) { r = Double.NaN; io[ERROR_CODE] = -1; }
			long t2 = System.nanoTime();
			running.accept(null);
			lastPath = "wasm"; lastPrepareNanos = t1 - t0; lastComputeNanos = t2 - t1;
			if (io[ERROR_CODE] != CANCELLED && module != null) {
				code.signal(CANCEL, 0);
				String k = key(module);
				synchronized (idle) { idle.computeIfAbsent(k, x -> new ArrayList<>()).add(code); if (idle.size() > 64) idle.clear(); }
			}
			if (work.cancelled) return null;
			return outcome(r, (int) io[ERROR_CODE], (int) io[ERROR_LINE], io[ERROR_VALUE]);
		}
		long t1 = System.nanoTime();
		try {
			double r = interpret(io, budget, () -> work.cancelled);
			lastPath = "interpreter"; lastPrepareNanos = t1 - t0; lastComputeNanos = System.nanoTime() - t1;
			return outcome(r, OK, 0, 0);
		} catch (Fault f) {
			lastPath = "interpreter"; lastPrepareNanos = t1 - t0; lastComputeNanos = System.nanoTime() - t1;
			return work.cancelled ? null : outcome(Double.NaN, f.code, f.line, f.value);
		}
	}
}
