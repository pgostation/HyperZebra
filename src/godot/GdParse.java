import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GDScript (Godot 4) read into a tree, for {@link GodotLogic} (GODOT-INTEROP-SPEC-ja.md §9.6): the tokens with their
 * indents, then the script's classes, members, functions, statements and expressions. A statement it cannot read is kept
 * as its lines ("bad"), so the rest of the function is still read. Also names the anonymous lambdas ({@link #nameLambdas}):
 * the copy Godot plays has them as __hz_lambda_&lt;n&gt;, numbered as this reader numbers them, so a button's pressed
 * signal tells which lambda it calls.
 */
final class GdParse {
	private GdParse() {}

	// ================================================================================================ tokens

	enum T { NAME, NUM, STR, OP, NODE, UNIQUE, ANNOT, NEWLINE, INDENT, DEDENT, EOF }

	static final class Tok {
		final T t; final String s; final int line, start, end;
		/** An anonymous lambda's number in its file (its func token), else -1 */
		int lambda = -1;
		Tok(T t, String s, int line, int start, int end) { this.t = t; this.s = s; this.line = line; this.start = start; this.end = end; }
		Tok with(String text) { Tok k = new Tok(t, text, line, start, end); k.lambda = lambda; return k; }
		boolean op(String x) { return t == T.OP && s.equals(x); }
		boolean word(String x) { return t == T.NAME && s.equals(x); }
		@Override public String toString() { return t + ":" + s; }
	}

	private static final String[] OPS3 = {"**=", "<<=", ">>=", "..."};
	private static final String[] OPS2 = {"**", "->", ":=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "==", "!=", "<=", ">=", "&&", "||", "<<", ">>", ".."};

	/** The tokens of a script: NEWLINE ends a statement (not inside brackets), INDENT and DEDENT its blocks */
	static List<Tok> lex(String src) {
		List<Tok> out = new ArrayList<>();
		Deque<Integer> indents = new ArrayDeque<>();
		indents.push(0);
		int i = 0, n = src.length(), line = 1, depth = 0, lambdas = 0;
		boolean lineStart = true;
		// (a lambda in brackets whose body is a block: its lines are statements, indented from the line it starts on, till a line
		// no deeper or the bracket that closes; {depth, base column, levels…})
		Deque<Deque<Integer>> blocks = new ArrayDeque<>();
		Deque<Integer> blockDepth = new ArrayDeque<>(), heads = new ArrayDeque<>();
		while (i < n) {
			if (lineStart && depth == 0) {
				int col = 0, j = i;
				while (j < n && (src.charAt(j) == ' ' || src.charAt(j) == '\t')) { col += src.charAt(j) == '\t' ? 4 : 1; j++; }
				if (j >= n) { i = j; break; }
				char c = src.charAt(j);
				if (c == '\n' || c == '\r' || c == '#') { // (a blank line or a comment: no indent of its own)
					while (j < n && src.charAt(j) != '\n') j++;
					i = j + 1; line++;
					continue;
				}
				if (col > indents.peek()) { indents.push(col); out.add(new Tok(T.INDENT, "", line, j, j)); }
				else while (col < indents.peek()) { indents.pop(); out.add(new Tok(T.DEDENT, "", line, j, j)); }
				i = j; lineStart = false;
			}
			char c = src.charAt(i);
			if (c == '\n' && depth > 0 && !blocks.isEmpty() && blockDepth.peek() == depth) {
				// (a line of a lambda's block in brackets: a statement; the next line's indent opens or closes its blocks)
				if (!out.isEmpty() && out.get(out.size() - 1).t != T.NEWLINE) out.add(new Tok(T.NEWLINE, "", line, i, i));
				line++; i++;
				int j = i, col = 0;
				while (true) {
					col = 0;
					while (j < n && (src.charAt(j) == ' ' || src.charAt(j) == '\t')) { col += src.charAt(j) == '\t' ? 4 : 1; j++; }
					if (j < n && (src.charAt(j) == '\n' || src.charAt(j) == '\r' || src.charAt(j) == '#')) {
						while (j < n && src.charAt(j) != '\n') j++;
						if (j < n) { j++; line++; }
						continue;
					}
					break;
				}
				Deque<Integer> ind = blocks.peek();
				if (j < n && col > ind.peek()) { ind.push(col); out.add(new Tok(T.INDENT, "", line, j, j)); }
				else {
					while (ind.size() > 1 && col < ind.peek()) { ind.pop(); out.add(new Tok(T.DEDENT, "", line, j, j)); }
					if (ind.size() == 1) { blocks.pop(); blockDepth.pop(); }
				}
				i = j;
				continue;
			}
			if (c == '\n') {
				if (depth == 0 && !out.isEmpty() && out.get(out.size() - 1).t != T.NEWLINE) out.add(new Tok(T.NEWLINE, "", line, i, i));
				line++; i++; lineStart = depth == 0; // (in brackets the statement goes on)
				continue;
			}
			if (c == '\r' || c == ' ' || c == '\t') { i++; continue; }
			if (c == '\\' && i + 1 < n && (src.charAt(i + 1) == '\n' || src.charAt(i + 1) == '\r')) {
				i++;
				if (src.charAt(i) == '\r') i++;
				if (i < n && src.charAt(i) == '\n') i++;
				line++;
				continue;
			}
			if (c == '#') { while (i < n && src.charAt(i) != '\n') i++; continue; }
			int start = i;
			// strings (r"raw", &"StringName", ^"NodePath", """long""")
			int q = i;
			boolean raw = false;
			if ((c == 'r' || c == '&' || c == '^') && i + 1 < n && (src.charAt(i + 1) == '"' || src.charAt(i + 1) == '\'')) { raw = c == 'r'; q = i + 1; }
			if (src.charAt(q) == '"' || src.charAt(q) == '\'') {
				char qc = src.charAt(q);
				boolean triple = q + 2 < n && src.charAt(q + 1) == qc && src.charAt(q + 2) == qc;
				int j = q + (triple ? 3 : 1);
				StringBuilder b = new StringBuilder();
				while (j < n) {
					char x = src.charAt(j);
					if (triple ? (x == qc && j + 2 < n && src.charAt(j + 1) == qc && src.charAt(j + 2) == qc) : x == qc) break;
					if (x == '\n') { line++; if (!triple) break; }
					if (x == '\\' && !raw && j + 1 < n) {
						char e = src.charAt(++j);
						switch (e) {
							case 'n': b.append('\n'); break;
							case 't': b.append('\t'); break;
							case 'r': b.append('\r'); break;
							case '0': b.append('\0'); break;
							case 'u': case 'U': {
								int len = e == 'u' ? 4 : 6, v = 0, k = 0;
								for (; k < len && j + 1 < n && Character.digit(src.charAt(j + 1), 16) >= 0; k++) v = v * 16 + Character.digit(src.charAt(++j), 16);
								b.appendCodePoint(v);
								break;
							}
							case '\n': line++; break;
							default: b.append(e);
						}
						j++;
						continue;
					}
					b.append(x);
					j++;
				}
				i = Math.min(n, j + (triple ? 3 : 1));
				out.add(new Tok(T.STR, b.toString(), line, start, i));
				continue;
			}
			if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(src.charAt(i + 1)))) {
				int j = i;
				String num;
				if (c == '0' && i + 1 < n && (src.charAt(i + 1) == 'x' || src.charAt(i + 1) == 'X' || src.charAt(i + 1) == 'b' || src.charAt(i + 1) == 'B')) {
					boolean hex = src.charAt(i + 1) == 'x' || src.charAt(i + 1) == 'X';
					j = i + 2;
					while (j < n && (Character.digit(src.charAt(j), hex ? 16 : 2) >= 0 || src.charAt(j) == '_')) j++;
					String digits = src.substring(i + 2, j).replace("_", "");
					num = digits.isEmpty() ? "0" : new java.math.BigInteger(digits, hex ? 16 : 2).toString();
				} else {
					while (j < n && (Character.isDigit(src.charAt(j)) || src.charAt(j) == '_')) j++;
					if (j < n && src.charAt(j) == '.' && !(j + 1 < n && src.charAt(j + 1) == '.')) { j++; while (j < n && (Character.isDigit(src.charAt(j)) || src.charAt(j) == '_')) j++; }
					if (j < n && (src.charAt(j) == 'e' || src.charAt(j) == 'E')) {
						int k = j + 1;
						if (k < n && (src.charAt(k) == '+' || src.charAt(k) == '-')) k++;
						if (k < n && Character.isDigit(src.charAt(k))) { j = k; while (j < n && Character.isDigit(src.charAt(j))) j++; }
					}
					num = src.substring(i, j).replace("_", "");
				}
				out.add(new Tok(T.NUM, num, line, start, j));
				i = j;
				continue;
			}
			if (Character.isLetter(c) || c == '_') {
				int j = i;
				while (j < n && (Character.isLetterOrDigit(src.charAt(j)) || src.charAt(j) == '_')) j++;
				Tok t = new Tok(T.NAME, src.substring(i, j), line, start, j);
				if (t.s.equals("func") && isLambda(out)) {
					int k = j;
					while (k < n && (src.charAt(k) == ' ' || src.charAt(k) == '\t')) k++;
					if (k < n && src.charAt(k) == '(') t.lambda = lambdas++;
					if (depth > 0) heads.push(depth);
				}
				out.add(t);
				i = j;
				continue;
			}
			if (c == '$') {
				int j = i + 1;
				String path;
				if (j < n && (src.charAt(j) == '"' || src.charAt(j) == '\'')) {
					char qc = src.charAt(j);
					int k = src.indexOf(qc, j + 1);
					if (k < 0) k = n - 1;
					path = src.substring(j + 1, k);
					j = k + 1;
				} else {
					int k = j;
					while (k < n && (Character.isLetterOrDigit(src.charAt(k)) || src.charAt(k) == '_' || src.charAt(k) == '/' || src.charAt(k) == '%')) k++;
					path = src.substring(j, k);
					j = k;
				}
				out.add(new Tok(T.NODE, path, line, start, j));
				i = j;
				continue;
			}
			if (c == '%' && i + 1 < n && (Character.isLetter(src.charAt(i + 1)) || src.charAt(i + 1) == '_') && !operand(out)) {
				int j = i + 1;
				while (j < n && (Character.isLetterOrDigit(src.charAt(j)) || src.charAt(j) == '_')) j++;
				out.add(new Tok(T.UNIQUE, src.substring(i + 1, j), line, start, j));
				i = j;
				continue;
			}
			if (c == '@') {
				int j = i + 1;
				while (j < n && (Character.isLetterOrDigit(src.charAt(j)) || src.charAt(j) == '_')) j++;
				out.add(new Tok(T.ANNOT, src.substring(i + 1, j), line, start, j));
				i = j;
				continue;
			}
			String op = null;
			for (String o : OPS3) if (src.startsWith(o, i)) { op = o; break; }
			if (op == null) for (String o : OPS2) if (src.startsWith(o, i)) { op = o; break; }
			if (op == null) op = String.valueOf(c);
			// (the bracket or comma that ends a lambda's block on its last line: the block closed first)
			if ((op.equals(")") || op.equals("]") || op.equals("}") || op.equals(",")) && !blocks.isEmpty() && blockDepth.peek() == depth) {
				if (!out.isEmpty() && out.get(out.size() - 1).t != T.NEWLINE) out.add(new Tok(T.NEWLINE, "", line, i, i));
				Deque<Integer> ind = blocks.pop();
				blockDepth.pop();
				while (ind.size() > 1) { ind.pop(); out.add(new Tok(T.DEDENT, "", line, i, i)); }
			}
			if (op.equals("(") || op.equals("[") || op.equals("{")) depth++;
			else if (op.equals(")") || op.equals("]") || op.equals("}")) depth = Math.max(0, depth - 1);
			out.add(new Tok(T.OP, op, line, start, i + op.length()));
			i += op.length();
			// (a lambda's head ends with : and the line: its body is a block)
			if (op.equals(":") && !heads.isEmpty() && heads.peek() == depth) {
				heads.pop();
				int k = i;
				while (k < n && (src.charAt(k) == ' ' || src.charAt(k) == '\t')) k++;
				if (k >= n || src.charAt(k) == '\n' || src.charAt(k) == '\r' || src.charAt(k) == '#') {
					int b = start;
					while (b > 0 && src.charAt(b - 1) != '\n') b--;
					int col = 0;
					while (b < n && (src.charAt(b) == ' ' || src.charAt(b) == '\t')) { col += src.charAt(b) == '\t' ? 4 : 1; b++; }
					Deque<Integer> ind = new ArrayDeque<>();
					ind.push(col);
					blocks.push(ind);
					blockDepth.push(depth);
				}
			}
		}
		if (!out.isEmpty() && out.get(out.size() - 1).t != T.NEWLINE) out.add(new Tok(T.NEWLINE, "", line, n, n));
		while (indents.size() > 1) { indents.pop(); out.add(new Tok(T.DEDENT, "", line, n, n)); }
		out.add(new Tok(T.EOF, "", line, n, n));
		return out;
	}

	/** Whether a func coming after these tokens is a lambda (in an expression), not a function of the class */
	private static boolean isLambda(List<Tok> before) {
		if (before.isEmpty()) return false;
		Tok p = before.get(before.size() - 1);
		return !(p.t == T.NEWLINE || p.t == T.INDENT || p.t == T.DEDENT || p.t == T.ANNOT || p.word("static") || p.op(")"));
	}

	/** Whether the last token ends an operand (so % after it is the remainder) */
	private static boolean operand(List<Tok> before) {
		if (before.isEmpty()) return false;
		Tok p = before.get(before.size() - 1);
		return p.t == T.NAME && !KEYWORDS.contains(p.s) || p.t == T.NUM || p.t == T.STR || p.t == T.NODE || p.t == T.UNIQUE
			|| p.op(")") || p.op("]") || p.op("}");
	}

	private static final java.util.Set<String> KEYWORDS = java.util.Set.of("if", "elif", "else", "for", "while", "match", "when", "break",
		"continue", "pass", "return", "class", "class_name", "extends", "is", "in", "as", "self", "signal", "func", "static", "const", "enum",
		"var", "breakpoint", "preload", "await", "yield", "assert", "void", "and", "or", "not");

	/** The script with its anonymous lambdas named __hz_lambda_&lt;n&gt; (n: their numbers in {@link #lex}); nothing else changed */
	static String nameLambdas(String src) {
		StringBuilder b = new StringBuilder(src);
		List<Tok> toks = lex(src);
		for (int k = toks.size() - 1; k >= 0; k--) {
			Tok t = toks.get(k);
			if (t.lambda >= 0) b.insert(t.end, " __hz_lambda_" + t.lambda);
		}
		return b.toString();
	}

	// ================================================================================================ the tree

	/** An expression: k says which (num str bool null name attr index call un bin tern arr dict lambda node unique await is as self) */
	static final class E {
		final String k; String s; E a, b, c; List<E> l; Fn lam; final int line;
		E(String k, String s, int line) { this.k = k; this.s = s; this.line = line; }
		boolean is(String kind, String text) { return k.equals(kind) && (text == null || text.equals(s)); }
	}

	/** A statement: k says which (expr var const assign if for while match return break continue pass seq bad) */
	static final class St {
		final String k; final int line; int endLine;
		E e, t; String op, name, type;
		List<St> body, els;
		List<E> conds; List<List<St>> blocks;
		List<Branch> branches;
		St(String k, int line) { this.k = k; this.line = line; this.endLine = line; }
	}

	static final class Branch { final List<E> pats = new ArrayList<>(); E guard; List<St> body; boolean bad; int line; }

	static final class Param { String name, type; E def; }

	static final class Fn {
		String name; final List<Param> params = new ArrayList<>(); String ret; boolean isStatic; List<St> body = new ArrayList<>();
		int line, endLine, lambda = -1;
	}

	static final class Member {
		String name, type; E init; boolean isConst, isStatic, onready; int line, endLine;
		/** The functions of its get: and set: (written in it: __get_name / __set_name in the class's functions), or null */
		String getter, setter;
	}

	/** A class: a script or a class inside one */
	static final class Cls {
		String name, path, extendsName; Cls outer;
		final Map<String, Member> members = new LinkedHashMap<>();
		final Map<String, Map<String, Long>> enums = new LinkedHashMap<>();
		/** Values of the enums without a name (their names are constants of the class) */
		final Map<String, Long> loose = new LinkedHashMap<>();
		final Map<String, List<String>> signals = new LinkedHashMap<>();
		final Map<String, Fn> fns = new LinkedHashMap<>();
		final Map<String, Cls> inner = new LinkedHashMap<>();
		/** The lambdas of its functions (by number) */
		final Map<Integer, Fn> lambdas = new LinkedHashMap<>();
		/** Lines at the top that were not read */
		final List<int[]> badTop = new ArrayList<>();
		int lines;
	}

	// ================================================================================================ reading

	static final class Bad extends RuntimeException {
		Bad(String m) { super(m, null, false, false); }
	}

	private final List<Tok> toks = new ArrayList<>();
	private int pos;
	/** The class being read (where its lambdas go) */
	private Cls top;

	/** The script at path (res://…) read; never null */
	static Cls read(String src, String path) {
		GdParse p = new GdParse();
		p.toks.addAll(lex(src));
		p.paths(path);
		Cls c = new Cls();
		c.path = path;
		c.lines = src.split("\n", -1).length;
		p.top = c;
		p.classBody(c, true);
		return c;
	}

	/** preload("./x.gd"), preload("x.gd"): a path from the script's own folder, read as res://… */
	private void paths(String at) {
		if (at == null || !at.startsWith("res://")) return;
		for (int i = 0; i + 2 < toks.size(); i++) {
			if (!toks.get(i).word("preload") || !toks.get(i + 1).op("(") || toks.get(i + 2).t != T.STR) continue;
			String p = toks.get(i + 2).s;
			if (p.isEmpty() || p.contains("://") || p.startsWith("/")) continue;
			java.util.ArrayDeque<String> in = new java.util.ArrayDeque<>(java.util.Arrays.asList(at.substring(6).split("/")));
			in.pollLast();
			boolean out = false;
			for (String w : p.split("/")) {
				if (w.isEmpty() || w.equals(".")) continue;
				if (!w.equals("..")) in.addLast(w); else if (in.pollLast() == null) out = true;
			}
			if (!out) toks.set(i + 2, toks.get(i + 2).with("res://" + String.join("/", in)));
		}
	}

	private Tok peek() { return toks.get(pos); }
	private Tok peek(int k) { return toks.get(Math.min(toks.size() - 1, pos + k)); }
	private Tok next() { Tok t = toks.get(pos); if (pos < toks.size() - 1) pos++; return t; }
	private boolean op(String s) { return peek().op(s); }
	private boolean word(String s) { return peek().word(s); }
	private boolean eatOp(String s) { if (op(s)) { next(); return true; } return false; }
	private boolean eatWord(String s) { if (word(s)) { next(); return true; } return false; }
	private Tok expectOp(String s) { if (!op(s)) throw new Bad("expected " + s + " at " + peek()); return next(); }
	private String name() { if (peek().t != T.NAME) throw new Bad("expected a name at " + peek()); return next().s; }
	private void endLine() {
		if (eatOp(";")) { if (peek().t == T.NEWLINE) next(); return; }
		if (peek().t == T.NEWLINE) { next(); return; }
		if (peek().t == T.EOF || peek().t == T.DEDENT) return;
		throw new Bad("expected the end of the line at " + peek());
	}

	/** Skips the rest of a statement that could not be read (its block too); the last line it was on */
	/** The line of the last token read that is not a line's end or a block's start or end */
	private int lastLine() {
		for (int i = pos - 1; i >= 0; i--) { Tok t = toks.get(i); if (t.t != T.DEDENT && t.t != T.INDENT && t.t != T.NEWLINE) return t.line; }
		return 1;
	}

	private int skipStatement() {
		int depth = 0, last = peek().line;
		while (peek().t != T.EOF) {
			Tok t = next();
			if (t.t != T.DEDENT && t.t != T.INDENT && t.t != T.NEWLINE) last = t.line;
			if (t.t == T.INDENT) depth++;
			else if (t.t == T.DEDENT) { depth--; if (depth <= 0) { if (depth < 0) { pos--; return last; } if (peek().t != T.INDENT && !goesOn()) return last; } }
			else if (t.t == T.NEWLINE && depth == 0) { if (peek().t == T.INDENT || goesOn()) continue; return last; }
		}
		return last;
	}

	/** Whether the next token goes on with the statement before (elif, else) */
	private boolean goesOn() { return word("elif") || word("else"); }

	private void classBody(Cls c, boolean script) {
		while (peek().t != T.EOF && peek().t != T.DEDENT) {
			if (peek().t == T.NEWLINE) { next(); continue; }
			int at = pos, line = peek().line;
			try {
				member(c);
			} catch (Bad x) {
				pos = at;
				int last = skipStatement();
				c.badTop.add(new int[] {line, last});
			}
		}
	}

	private void member(Cls c) {
		boolean onready = false, isStatic = false;
		while (peek().t == T.ANNOT) {
			String a = next().s;
			if (a.equals("onready")) onready = true;
			if (op("(")) skipBrackets();
			if (peek().t == T.NEWLINE) next();
		}
		if (eatWord("static")) isStatic = true;
		Tok t = peek();
		if (t.word("extends")) { next(); c.extendsName = peek().t == T.STR ? next().s : typeName(); endLine(); return; }
		if (t.word("class_name")) { next(); c.name = name(); if (eatWord("extends")) c.extendsName = peek().t == T.STR ? next().s : typeName(); endLine(); return; }
		if (t.word("signal")) {
			next();
			String n = name();
			List<String> ps = new ArrayList<>();
			if (eatOp("(")) {
				while (!op(")")) { ps.add(name()); if (eatOp(":")) typeName(); if (!eatOp(",")) break; }
				expectOp(")");
			}
			c.signals.put(n, ps);
			endLine();
			return;
		}
		if (t.word("enum")) {
			next();
			String n = peek().t == T.NAME ? name() : null;
			expectOp("{");
			Map<String, Long> vals = new LinkedHashMap<>();
			long v = 0;
			while (!op("}")) {
				String k = name();
				if (eatOp("=")) { E e = expr(); v = constLong(e); }
				vals.put(k, v++);
				if (!eatOp(",")) break;
			}
			expectOp("}");
			if (n == null) c.loose.putAll(vals); else c.enums.put(n, vals);
			endLine();
			return;
		}
		if (t.word("const") || t.word("var")) {
			next();
			Member m = new Member();
			m.isConst = t.s.equals("const"); m.isStatic = isStatic; m.onready = onready; m.line = t.line;
			m.name = name();
			if (eatOp(":")) { if (!op("=")) m.type = typeName(); }
			if (eatOp("=") || eatOp(":=")) m.init = expr();
			if (op(":")) { // (set/get: functions of the class, or the ones they name)
				next();
				if (peek().t == T.NEWLINE) {
					next();
					if (peek().t == T.INDENT) {
						next();
						while (peek().t != T.DEDENT && peek().t != T.EOF) {
							if (peek().t == T.NEWLINE) { next(); continue; }
							accessor(c, m);
							if (peek().t == T.NEWLINE) next();
						}
						if (peek().t == T.DEDENT) next();
					}
				} else {
					do accessor(c, m); while (eatOp(","));
					endLine();
				}
				m.endLine = lastLine();
				c.members.put(m.name, m);
				return;
			}
			m.endLine = lastLine();
			endLine();
			c.members.put(m.name, m);
			return;
		}
		if (t.word("func")) {
			Fn f = function();
			f.isStatic = isStatic;
			c.fns.put(f.name, f);
			return;
		}
		if (t.word("class")) {
			next();
			Cls in = new Cls();
			in.name = name(); in.outer = c; in.path = c.path;
			if (eatWord("extends")) in.extendsName = peek().t == T.STR ? next().s : typeName();
			expectOp(":");
			if (peek().t != T.NEWLINE) throw new Bad("a class on one line");
			next();
			if (peek().t != T.INDENT) throw new Bad("an empty class");
			next();
			classBody(in, false);
			if (peek().t == T.DEDENT) next();
			c.inner.put(in.name, in);
			return;
		}
		throw new Bad("not a member: " + t);
	}

	private long constLong(E e) {
		if (e.k.equals("num")) return (long) Double.parseDouble(e.s);
		if (e.k.equals("un") && e.s.equals("-") && e.a.k.equals("num")) return -(long) Double.parseDouble(e.a.s);
		throw new Bad("an enum value that is not a number");
	}

	private void skipBrackets() {
		int d = 0;
		do {
			Tok t = next();
			if (t.op("(") || t.op("[") || t.op("{")) d++;
			else if (t.op(")") || t.op("]") || t.op("}")) d--;
			if (t.t == T.EOF) return;
		} while (d > 0);
	}

	/** A type: Name, Name.Inner, Array[Name], Dictionary[K, V] */
	private String typeName() {
		StringBuilder b = new StringBuilder(name());
		while (op(".") && peek(1).t == T.NAME) { next(); b.append('.').append(next().s); }
		if (eatOp("[")) {
			b.append('[').append(typeName());
			while (eatOp(",")) b.append(',').append(typeName());
			expectOp("]");
			b.append(']');
		}
		return b.toString();
	}

	/** A property's get: or set(value): (a function of the class), or get = f / set = g */
	private void accessor(Cls c, Member m) {
		Tok w = peek();
		boolean get = w.word("get");
		if (!get && !w.word("set")) throw new Bad("a property's " + w);
		next();
		if (eatOp("=")) {
			String f = name();
			if (get) m.getter = f; else m.setter = f;
			return;
		}
		Fn fn = new Fn();
		fn.line = w.line;
		fn.name = (get ? "__get_" : "__set_") + m.name;
		if (!get) params(fn);
		expectOp(":");
		fn.body = block();
		fn.endLine = lastLine();
		c.fns.put(fn.name, fn);
		if (get) m.getter = fn.name; else m.setter = fn.name;
	}

	private Fn function() {
		Tok f = next(); // func
		Fn fn = new Fn();
		fn.line = f.line;
		fn.name = peek().t == T.NAME ? name() : "";
		params(fn);
		if (eatOp("->")) fn.ret = typeName();
		expectOp(":");
		fn.body = block();
		fn.endLine = lastLine();
		return fn;
	}

	private void params(Fn fn) {
		expectOp("(");
		while (!op(")")) {
			Param p = new Param();
			p.name = name();
			if (eatOp(":=")) p.def = expr();
			else {
				if (eatOp(":")) p.type = typeName();
				if (eatOp("=")) p.def = expr();
			}
			fn.params.add(p);
			if (!eatOp(",")) break;
		}
		expectOp(")");
	}

	/** After a ":": the indented block, or the statements on the same line */
	private List<St> block() {
		List<St> out = new ArrayList<>();
		if (peek().t == T.NEWLINE) {
			next();
			if (peek().t != T.INDENT) return out;
			next();
			while (peek().t != T.DEDENT && peek().t != T.EOF) {
				if (peek().t == T.NEWLINE) { next(); continue; }
				out.add(statement());
			}
			if (peek().t == T.DEDENT) next();
			return out;
		}
		out.add(simple());
		while (eatOp(";")) { if (peek().t == T.NEWLINE || peek().t == T.EOF) break; out.add(simple()); }
		if (peek().t == T.NEWLINE) next();
		return out;
	}

	/** One statement (with its block); one that cannot be read becomes "bad" with its lines */
	private St statement() {
		int at = pos, line = peek().line;
		try {
			St s = compound();
			if (s != null) return s;
			s = simple();
			if (op(";")) { // (several on one line: one after the other)
				St seq = new St("seq", line);
				seq.body = new ArrayList<>(List.of(s));
				while (eatOp(";")) { if (peek().t == T.NEWLINE || peek().t == T.EOF) break; seq.body.add(simple()); }
				s = seq;
			}
			s.endLine = Math.max(s.endLine, lastLine());
			if (toks.get(Math.max(0, pos - 1)).t != T.DEDENT) endLine(); // (a lambda's block ended the line)
			return s;
		} catch (Bad x) {
			pos = at;
			St b = new St("bad", line);
			b.op = x.getMessage();
			b.endLine = skipStatement();
			return b;
		}
	}

	private St compound() {
		Tok t = peek();
		if (t.word("if")) {
			next();
			St s = new St("if", t.line);
			s.conds = new ArrayList<>(); s.blocks = new ArrayList<>();
			s.conds.add(expr()); expectOp(":"); s.blocks.add(block());
			while (word("elif")) { next(); s.conds.add(expr()); expectOp(":"); s.blocks.add(block()); }
			if (word("else")) { next(); expectOp(":"); s.els = block(); }
			s.endLine = lastLine();
			return s;
		}
		if (t.word("for")) {
			next();
			St s = new St("for", t.line);
			s.name = name();
			if (eatOp(":")) s.type = typeName();
			if (!eatWord("in")) throw new Bad("expected in");
			s.e = expr();
			expectOp(":");
			s.body = block();
			s.endLine = lastLine();
			return s;
		}
		if (t.word("while")) {
			next();
			St s = new St("while", t.line);
			s.e = expr();
			expectOp(":");
			s.body = block();
			s.endLine = lastLine();
			return s;
		}
		if (t.word("match")) {
			next();
			St s = new St("match", t.line);
			s.e = expr();
			expectOp(":");
			if (peek().t != T.NEWLINE) throw new Bad("match on one line");
			next();
			if (peek().t != T.INDENT) throw new Bad("an empty match");
			next();
			s.branches = new ArrayList<>();
			while (peek().t != T.DEDENT && peek().t != T.EOF) {
				if (peek().t == T.NEWLINE) { next(); continue; }
				Branch b = new Branch();
				b.line = peek().line;
				int at = pos;
				try {
					do {
						if (word("var") || op("[") || op("{") || op("..")) b.bad = true;
						if (word("var")) { next(); name(); b.pats.add(new E("name", "_", b.line)); }
						else b.pats.add(expr());
					} while (eatOp(","));
					if (eatWord("when")) b.guard = expr();
					expectOp(":");
					b.body = block();
				} catch (Bad x) {
					pos = at;
					skipStatement();
					b.bad = true;
					b.body = new ArrayList<>();
				}
				s.branches.add(b);
			}
			if (peek().t == T.DEDENT) next();
			s.endLine = lastLine();
			return s;
		}
		return null;
	}

	/** A statement of one line */
	private St simple() {
		Tok t = peek();
		if (t.word("pass")) { next(); return new St("pass", t.line); }
		if (t.word("break")) { next(); return new St("break", t.line); }
		if (t.word("continue")) { next(); return new St("continue", t.line); }
		if (t.word("breakpoint")) { next(); return new St("pass", t.line); }
		if (t.word("return")) {
			next();
			St s = new St("return", t.line);
			if (peek().t != T.NEWLINE && !op(";") && peek().t != T.EOF && peek().t != T.DEDENT && !op(")") && !op(",")) s.e = expr();
			return s;
		}
		if (t.word("var") || t.word("const")) {
			next();
			St s = new St(t.s, t.line);
			s.name = name();
			if (eatOp(":")) { if (!op("=")) s.type = typeName(); }
			if (eatOp("=") || eatOp(":=")) s.e = expr();
			return s;
		}
		if (t.word("assert")) { next(); expectOp("("); while (!op(")") && peek().t != T.EOF) next(); expectOp(")"); return new St("pass", t.line); }
		E e = expr();
		Tok o = peek();
		if (o.t == T.OP && (o.s.equals("=") || o.s.length() >= 2 && o.s.endsWith("=") && !o.s.equals("==") && !o.s.equals("!=") && !o.s.equals("<=") && !o.s.equals(">="))) {
			next();
			St s = new St("assign", t.line);
			s.t = e; s.op = o.s; s.e = expr();
			return s;
		}
		St s = new St("expr", t.line);
		s.e = e;
		return s;
	}

	// -------------------------------------------------------------------------------------------- expressions

	E expr() {
		E e = ternary();
		while (word("as")) { int l = next().line; E c = new E("as", typeName(), l); c.a = e; e = c; }
		return e;
	}

	private E ternary() {
		E e = or();
		if (word("if") && peek(1).t != T.NEWLINE) {
			int l = next().line;
			E c = or();
			if (!eatWord("else")) throw new Bad("expected else");
			E f = ternary();
			E t = new E("tern", null, l);
			t.a = e; t.b = c; t.c = f;
			return t;
		}
		return e;
	}

	private E or() {
		E e = and();
		while (word("or") || op("||")) { int l = next().line; e = bin("or", e, and(), l); }
		return e;
	}

	private E and() {
		E e = not();
		while (word("and") || op("&&")) { int l = next().line; e = bin("and", e, not(), l); }
		return e;
	}

	private E not() {
		if (word("not") || op("!")) { int l = next().line; E u = new E("un", "not", l); u.a = not(); return u; }
		return in();
	}

	private E in() {
		E e = cmp();
		while (true) {
			if (word("in")) { int l = next().line; e = bin("in", e, cmp(), l); continue; }
			if (word("not") && peek(1).word("in")) { int l = next().line; next(); E u = new E("un", "not", l); u.a = bin("in", e, cmp(), l); e = u; continue; }
			return e;
		}
	}

	private E cmp() {
		E e = bitOr();
		while (peek().t == T.OP && (op("==") || op("!=") || op("<") || op(">") || op("<=") || op(">="))) { Tok o = next(); e = bin(o.s, e, bitOr(), o.line); }
		return e;
	}

	private E bitOr() {
		E e = bitXor();
		while (op("|")) { int l = next().line; e = bin("|", e, bitXor(), l); }
		return e;
	}

	private E bitXor() {
		E e = bitAnd();
		while (op("^")) { int l = next().line; e = bin("^", e, bitAnd(), l); }
		return e;
	}

	private E bitAnd() {
		E e = shift();
		while (op("&")) { int l = next().line; e = bin("&", e, shift(), l); }
		return e;
	}

	private E shift() {
		E e = add();
		while (op("<<") || op(">>")) { Tok o = next(); e = bin(o.s, e, add(), o.line); }
		return e;
	}

	private E add() {
		E e = mul();
		while (op("+") || op("-")) { Tok o = next(); e = bin(o.s, e, mul(), o.line); }
		return e;
	}

	private E mul() {
		E e = unary();
		while (op("*") || op("/") || op("%")) { Tok o = next(); e = bin(o.s, e, unary(), o.line); }
		return e;
	}

	private E unary() {
		if (op("-") || op("+") || op("~")) {
			Tok o = next();
			E x = unary();
			if (o.s.equals("+")) return x;
			if (o.s.equals("-") && x.k.equals("num")) { E n = new E("num", x.s.startsWith("-") ? x.s.substring(1) : "-" + x.s, x.line); return n; }
			E u = new E("un", o.s, o.line);
			u.a = x;
			return u;
		}
		return pow();
	}

	private E pow() {
		E e = isExpr();
		if (op("**")) { int l = next().line; e = bin("**", e, unary(), l); }
		return e;
	}

	private E isExpr() {
		E e = await();
		while (word("is") || word("as")) {
			if (word("as")) { int l = next().line; E c = new E("as", typeName(), l); c.a = e; e = c; continue; } // (a cast: on what is left of it)
			int l = next().line;
			boolean neg = eatWord("not");
			E c = new E("is", typeName(), l);
			c.a = e;
			if (neg) { E u = new E("un", "not", l); u.a = c; c = u; }
			e = c;
		}
		return e;
	}

	private E await() {
		if (word("await")) { int l = next().line; E a = new E("await", null, l); a.a = await(); return a; }
		return postfix(primary());
	}

	private E postfix(E e) {
		while (true) {
			if (op(".")) {
				int l = next().line;
				E a = new E("attr", name(), l);
				a.a = e;
				e = a;
			} else if (op("[")) {
				int l = next().line;
				E x = new E("index", null, l);
				x.a = e; x.b = expr();
				expectOp("]");
				e = x;
			} else if (op("(")) {
				int l = peek().line;
				E c = new E("call", null, l);
				c.a = e; c.l = args("(", ")");
				e = c;
			} else return e;
		}
	}

	private List<E> args(String open, String close) {
		expectOp(open);
		List<E> out = new ArrayList<>();
		while (!op(close)) {
			out.add(expr());
			if (!eatOp(",")) break;
		}
		expectOp(close);
		return out;
	}

	private E primary() {
		Tok t = next();
		switch (t.t) {
			case NUM: return new E("num", t.s, t.line);
			case STR: return new E("str", t.s, t.line);
			case NODE: return new E("node", t.s, t.line);
			case UNIQUE: return new E("unique", t.s, t.line);
			case NAME:
				switch (t.s) {
					case "true": case "false": return new E("bool", t.s, t.line);
					case "null": return new E("null", null, t.line);
					case "self": return new E("self", null, t.line);
					case "super": return new E("name", "super", t.line);
					case "func": return lambda(t);
					default:
						if (KEYWORDS.contains(t.s) && !t.s.equals("preload")) throw new Bad("a keyword in an expression: " + t.s);
						return new E("name", t.s, t.line);
				}
			case OP:
				if (t.s.equals("(")) { E e = expr(); expectOp(")"); return e; }
				if (t.s.equals("[")) { pos--; E a = new E("arr", null, t.line); a.l = args("[", "]"); return a; }
				if (t.s.equals("{")) {
					E d = new E("dict", null, t.line);
					d.l = new ArrayList<>();
					while (!op("}")) {
						E k;
						if (peek().t == T.NAME && peek(1).op("=")) { k = new E("str", next().s, t.line); next(); }
						else { k = expr(); expectOp(":"); }
						d.l.add(k); d.l.add(expr());
						if (!eatOp(",")) break;
					}
					expectOp("}");
					return d;
				}
				break;
			default:
		}
		throw new Bad("not an expression: " + t);
	}

	/** A lambda: func [name](params) [-> type]: body (a block, or statements on the line) */
	private E lambda(Tok f) {
		Fn fn = new Fn();
		fn.line = f.line;
		fn.lambda = f.lambda;
		fn.name = peek().t == T.NAME ? name() : "";
		params(fn);
		if (eatOp("->")) fn.ret = typeName();
		expectOp(":");
		if (peek().t == T.NEWLINE) fn.body = block();
		else {
			// (in brackets the lines of its body run on: statements until the bracket or comma that ends it)
			fn.body = new ArrayList<>();
			int at = pos;
			try {
				while (true) {
					fn.body.add(simple());
					eatOp(";");
					if (op(")") || op(",") || op("]") || op("}") || peek().t == T.NEWLINE || peek().t == T.EOF) break;
				}
			} catch (Bad x) {
				pos = at;
				int d = 0;
				while (peek().t != T.EOF) {
					if (d == 0 && (op(")") || op(",") || op("]") || op("}"))) break;
					if (peek().t == T.NEWLINE && d == 0) break;
					Tok k = next();
					if (k.op("(") || k.op("[") || k.op("{")) d++;
					else if (k.op(")") || k.op("]") || k.op("}")) d--;
				}
				St b = new St("bad", f.line);
				b.op = "a lambda that could not be read";
				fn.body = new ArrayList<>(List.of(b));
			}
		}
		fn.endLine = lastLine();
		if (fn.lambda >= 0) top.lambdas.put(fn.lambda, fn);
		E e = new E("lambda", fn.name, f.line);
		e.lam = fn;
		return e;
	}

	private static E bin(String op, E a, E b, int line) {
		E e = new E("bin", op, line);
		e.a = a; e.b = b;
		return e;
	}
}
