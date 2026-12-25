import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the Script Editor offers at the caret when completion is called (ScriptCompletionPopup): the reference's syntax
 * lines (HyperTalkReference) brought to the place being typed — "set the " gets properties, "go " the ways a go
 * statement goes on, a placeholder its kind of value — plus the script's own variables and handlers, the stack's
 * handlers and the objects in range ("button &quot;" lists the card's buttons, "send &quot;m&quot; to " the objects
 * whose scripts handle m). Also the argument hint: the syntax being filled in with the current argument marked.
 * No Swing here, so it can be tested headless (ScriptCompletionTest).
 */
final class ScriptCompletion {
	private ScriptCompletion(){}

	//---------------------------------------------------------------- results

	static final int KIND_VARIABLE = 0, KIND_SYNTAX = 1, KIND_PROPERTY = 2, KIND_HANDLER = 3, KIND_OBJECT = 4,
			KIND_COMMAND = 5, KIND_FUNCTION = 6, KIND_CONSTANT = 7, KIND_MESSAGE = 8, KIND_NAME = 9;

	/** One candidate: what the list shows and what replaces the typed part */
	static final class Item {
		final String label;
		final String insert;
		/** the explanation (translated) or where the thing is */
		final String detail;
		final int kind;
		/** placeholders (<x>) to select after inserting */
		final boolean template;
		/** sorts before the others of the list (an object that handles the message being sent) */
		final boolean preferred;
		Item(String label, String insert, String detail, int kind, boolean template, boolean preferred){
			this.label = label;
			this.insert = insert;
			this.detail = detail==null ? "" : detail;
			this.kind = kind;
			this.template = template;
			this.preferred = preferred;
		}
		@Override public String toString(){ return label; }
	}

	/** The argument hint: a syntax with the part being typed marked (start..end in text; -1 when none) */
	static final class Hint {
		final String text;
		final int start, end;
		final String detail;
		Hint(String text, int start, int end, String detail){
			this.text = text;
			this.start = start;
			this.end = end;
			this.detail = detail==null ? "" : detail;
		}
		String current(){ return start>=0 && end<=text.length() && start<end ? text.substring(start, end) : ""; }
		@Override public String toString(){ return text+(start>=0 ? " ["+current()+"]" : ""); }
	}

	static final class Result {
		/** the typed part the chosen item replaces */
		final int replaceStart, replaceEnd;
		final String prefix;
		final List<Item> items;
		final Hint hint;
		Result(int replaceStart, int replaceEnd, String prefix, List<Item> items, Hint hint){
			this.replaceStart = replaceStart;
			this.replaceEnd = replaceEnd;
			this.prefix = prefix;
			this.items = items;
			this.hint = hint;
		}
		boolean isEmpty(){ return items.isEmpty() && hint==null; }
	}

	//---------------------------------------------------------------- what is in range

	/** A handler somewhere in the message path's reach */
	static final class HandlerInfo {
		final String name;
		final boolean function;
		/** the parameter names after the handler name, as written ("a, b"); empty when none */
		final String params;
		/** where it is defined (a label for the list) */
		final String where;
		HandlerInfo(String name, boolean function, String params, String where){
			this.name = name;
			this.function = function;
			this.params = params==null ? "" : params;
			this.where = where==null ? "" : where;
		}
	}

	/** An object as the script refers to it ("card button &quot;OK&quot;") */
	static final class ObjectRef {
		final String name;
		final String ref;
		final String where;
		ObjectRef(String name, String ref, String where){
			this.name = name==null ? "" : name;
			this.ref = ref;
			this.where = where==null ? "" : where;
		}
	}

	/** The world around the script being edited (ScriptCompletionScope reads it from the stack) */
	interface Scope {
		/** kind: "cardButton", "bgButton", "cardField", "bgField", "card", "background", "stack", "shape", "action", "dialogue" */
		List<ObjectRef> objects(String kind);
		/** the handlers of the other scripts of the stack, the stacks in use and Home */
		List<HandlerInfo> handlers();
		/** the objects whose scripts have a handler for the message (lower case or not) */
		List<ObjectRef> handlersOf(String message);
		/** XCMD and XFCN names */
		List<String> externals(boolean functions);
	}

	static final Scope NO_SCOPE = new Scope(){
		public List<ObjectRef> objects(String kind){ return List.of(); }
		public List<HandlerInfo> handlers(){ return List.of(); }
		public List<ObjectRef> handlersOf(String message){ return List.of(); }
		public List<String> externals(boolean functions){ return List.of(); }
	};

	//---------------------------------------------------------------- tokens of the statement being typed

	static final char WORD='w', STRING='s', PUNCT='p';

	static final class Token {
		final char type;
		final String text;
		final int start, end;
		/** a string token without its closing quote (the caret is in it) */
		final boolean open;
		Token(char type, String text, int start, int end, boolean open){
			this.type = type; this.text = text; this.start = start; this.end = end; this.open = open;
		}
		String lower(){ return text.toLowerCase(Locale.ROOT); }
		boolean is(String w){ return type==WORD && text.equalsIgnoreCase(w); }
		/** a string's text without the quotes */
		String content(){
			if(type!=STRING) return text;
			return text.substring(1, open ? text.length() : Math.max(1, text.length()-1));
		}
		@Override public String toString(){ return text; }
	}

	static boolean isWordChar(char c){
		return Character.isLetterOrDigit(c) || c=='_' || (c>=0x3000 && !Character.isWhitespace(c) && c!='　' && c!='「' && c!='」' && c!='（' && c!='）' && c!='、' && c!='。');
	}

	/** Tokens of text from 0 to end; null when end is inside a comment */
	static ArrayList<Token> tokens(String text, int from, int end){
		ArrayList<Token> list = new ArrayList<Token>();
		int i = from;
		while(i<end){
			char c = text.charAt(i);
			if(c==' ' || c=='\t' || c=='¬' || c=='\n' || c=='\r'){ i++; continue; }
			if(c=='-' && i+1<end && text.charAt(i+1)=='-') return null;
			if(c=='"' || c=='“' || c=='”'){
				int j = i+1;
				while(j<end && text.charAt(j)!='"' && text.charAt(j)!='”' && text.charAt(j)!='“' && text.charAt(j)!='\n') j++;
				boolean open = j>=end || text.charAt(j)=='\n';
				int stop = open ? j : j+1;
				list.add(new Token(STRING, text.substring(i, stop), i, stop, open));
				i = stop;
				continue;
			}
			if(isWordChar(c)){
				int j = i;
				while(j<end && (isWordChar(text.charAt(j)) || (text.charAt(j)=='.' && j+1<end && Character.isDigit(text.charAt(j+1)) && Character.isDigit(text.charAt(i))))) j++;
				list.add(new Token(WORD, text.substring(i, j), i, j, false));
				i = j;
				continue;
			}
			//two-character operators read as one
			if(i+1<end){
				String two = text.substring(i, i+2);
				if(two.equals("<=") || two.equals(">=") || two.equals("<>") || two.equals("&&")){
					list.add(new Token(PUNCT, two, i, i+2, false));
					i += 2;
					continue;
				}
			}
			list.add(new Token(PUNCT, String.valueOf(c), i, i+1, false));
			i++;
		}
		return list;
	}

	/** Where the statement around pos starts: its line (and the lines it continues with ¬), after a then or an else */
	static int statementStart(String text, int pos){
		int lineStart = text.lastIndexOf('\n', pos-1)+1;
		//a line continued from the one above (it ends with ¬)
		while(lineStart>1){
			int prevEnd = lineStart-1;
			int k = prevEnd-1;
			while(k>=0 && (text.charAt(k)==' ' || text.charAt(k)=='\t' || text.charAt(k)=='\r')) k--;
			if(k<0 || text.charAt(k)!='¬') break;
			lineStart = text.lastIndexOf('\n', k-1)+1;
		}
		return lineStart;
	}

	//---------------------------------------------------------------- the reference's syntax as patterns

	/** A piece of a syntax: a literal (one of alts), a placeholder (name), an optional group (sub) */
	static final class Node {
		final String[] alts;
		final String placeholder;
		final boolean quoted;
		final List<Node> sub;
		/** where the piece is in the form's shown text */
		int start, end;
		Node(String[] alts, String placeholder, boolean quoted, List<Node> sub){
			this.alts = alts; this.placeholder = placeholder; this.quoted = quoted; this.sub = sub;
		}
		boolean isLiteral(){ return alts!=null; }
		boolean isPlaceholder(){ return placeholder!=null; }
		boolean isOptional(){ return sub!=null; }
	}

	/** One form of a reference entry, parsed */
	static final class Form {
		final HyperTalkReference.Entry entry;
		final List<Node> nodes;
		/** the form as shown in a hint */
		final String shown;
		Form(HyperTalkReference.Entry entry, List<Node> nodes, String shown){
			this.entry = entry; this.nodes = nodes; this.shown = shown;
		}
	}

	/** The forms of an entry's syntax (two spaces apart); a form stops at its first line break (a block's body) */
	static List<Form> forms(HyperTalkReference.Entry e){
		List<Form> list = new ArrayList<Form>();
		for(String raw : e.syntax.split(" {2,}")){
			StringBuilder shown = new StringBuilder();
			List<Node> nodes = parseForm(raw, shown);
			if(nodes!=null && !nodes.isEmpty()) list.add(new Form(e, nodes, shown.toString().strip()));
		}
		return list;
	}

	private static List<Node> parseForm(String s, StringBuilder shown){
		ArrayList<ArrayList<Node>> stack = new ArrayList<ArrayList<Node>>();
		ArrayList<Integer> openAt = new ArrayList<Integer>();
		stack.add(new ArrayList<Node>());
		int i = 0;
		while(i<s.length()){
			char c = s.charAt(i);
			ArrayList<Node> cur = stack.get(stack.size()-1);
			if(c=='¶') break;
			if(c==' '){ if(shown.length()>0 && shown.charAt(shown.length()-1)!=' ') shown.append(' '); i++; continue; }
			if(c=='…'){ shown.append(c); i++; continue; }
			if(c=='`' && i+1<s.length()){
				Node n = new Node(new String[]{String.valueOf(s.charAt(i+1))}, null, false, null);
				n.start = shown.length(); shown.append(s.charAt(i+1)); n.end = shown.length();
				cur.add(n);
				i += 2;
				continue;
			}
			if(c=='['){
				stack.add(new ArrayList<Node>());
				openAt.add(shown.length());
				shown.append('[');
				i++;
				continue;
			}
			if(c==']' && stack.size()>1){
				ArrayList<Node> sub = stack.remove(stack.size()-1);
				shown.append(']');
				Node n = new Node(null, null, false, sub);
				n.start = openAt.remove(openAt.size()-1); n.end = shown.length();
				stack.get(stack.size()-1).add(n);
				i++;
				continue;
			}
			//"<name>": a string placeholder
			if(c=='"' && i+1<s.length() && s.charAt(i+1)=='<'){
				int close = s.indexOf('>', i+2);
				if(close>0 && close+1<s.length() && s.charAt(close+1)=='"'){
					Node n = new Node(null, s.substring(i+2, close), true, null);
					n.start = shown.length(); shown.append(s, i, close+2); n.end = shown.length();
					cur.add(n);
					i = close+2;
					continue;
				}
			}
			if(c=='<'){
				int close = s.indexOf('>', i+1);
				if(close>i+1 && s.substring(i+1, close).indexOf('<')<0 && !HyperTalkReference.isTag(s, i, close+1)){
					Node n = new Node(null, s.substring(i+1, close), false, null);
					n.start = shown.length(); shown.append(s, i, close+1); n.end = shown.length();
					cur.add(n);
					i = close+1;
					//"<n>|"<name>"": the alternative is the same kind of value
					while(i<s.length() && s.charAt(i)=='|'){
						int j = i+1;
						while(j<s.length() && s.charAt(j)!=' ' && s.charAt(j)!=']') j++;
						shown.append(s, i, j);
						i = j;
					}
					continue;
				}
			}
			if(isWordChar(c) || c=='\''){
				int j = i;
				while(j<s.length() && (isWordChar(s.charAt(j)) || s.charAt(j)=='|' || s.charAt(j)=='\'' || s.charAt(j)=='-')) j++;
				String word = s.substring(i, j);
				ArrayList<String> alts = new ArrayList<String>();
				for(String a : word.split("\\|")) if(!a.isEmpty()) alts.add(a);
				if(!alts.isEmpty()){
					Node n = new Node(alts.toArray(new String[0]), null, false, null);
					n.start = shown.length(); shown.append(word); n.end = shown.length();
					cur.add(n);
				}
				i = j;
				continue;
			}
			if(c=='"'){
				//a literal string ("name"): matches a string token with that text
				int close = s.indexOf('"', i+1);
				if(close>i){
					ArrayList<String> alts = new ArrayList<String>();
					int startShown = shown.length();
					alts.add(s.substring(i, close+1));
					shown.append(s, i, close+1);
					i = close+1;
					//"UTF-8"|"MacRoman": one literal with its alternatives
					while(i+1<s.length() && s.charAt(i)=='|' && s.charAt(i+1)=='"'){
						int c2 = s.indexOf('"', i+2);
						if(c2<0) break;
						alts.add(s.substring(i+1, c2+1));
						shown.append(s, i, c2+1);
						i = c2+1;
					}
					Node n = new Node(alts.toArray(new String[0]), null, false, null);
					n.start = startShown; n.end = shown.length();
					cur.add(n);
					continue;
				}
			}
			if(c=='|'){ shown.append(c); i++; continue; }
			Node n = new Node(new String[]{String.valueOf(c)}, null, false, null);
			n.start = shown.length(); shown.append(c); n.end = shown.length();
			cur.add(n);
			i++;
		}
		//an unclosed [ (a stray bracket): keep what is there
		while(stack.size()>1){
			ArrayList<Node> sub = stack.remove(stack.size()-1);
			stack.get(stack.size()-1).addAll(sub);
		}
		return stack.get(0);
	}

	/** The same word in its short and long spellings: btn = button, cd = card… */
	static String canon(String w){
		String s = w.toLowerCase(Locale.ROOT);
		switch(s){
		case "btn": case "btns": case "buttons": return "button";
		case "fld": case "flds": case "fields": return "field";
		case "cd": case "cds": case "cards": return "card";
		case "bg": case "bkgnd": case "bgs": case "bkgnds": case "backgrounds": return "background";
		case "previous": return "prev";
		case "message": return "msg";
		case "pict": return "picture";
		case "character": case "characters": case "chars": return "char";
		case "eighth": return "eighth";
		default: return s;
		}
	}

	private static boolean literalMatches(Node n, Token t){
		if(t.type==STRING){
			for(String a : n.alts) if(a.startsWith("\"") && a.equalsIgnoreCase(t.text)) return true;
			return false;
		}
		String c = canon(t.text);
		for(String a : n.alts) if(canon(a).equals(c)) return true;
		return false;
	}

	/** What follows in the syntax after the matched part: a chain of node lists */
	private static final class Cont {
		final List<Node> seq;
		final int pos;
		final Cont next;
		Cont(List<Node> seq, int pos, Cont next){ this.seq = seq; this.pos = pos; this.next = next; }
	}

	/** A way the typed tokens fit a form: what is left of it, and how many literal words matched */
	static final class Fit {
		final Form form;
		final List<Node> rest;
		final int literals;
		/** the placeholder the typed text is in (it took the last tokens and could take more), or null */
		final Node inside;
		Fit(Form form, List<Node> rest, int literals, Node inside){
			this.form = form; this.rest = rest; this.literals = literals; this.inside = inside;
		}
	}

	private static final int MAX_STEPS = 4000;

	/** Every way tokens (all of them) fit the beginning of the form */
	static List<Fit> fit(Form form, List<Token> tokens){
		List<Fit> out = new ArrayList<Fit>();
		int[] steps = {0};
		walk(form, form.nodes, 0, null, tokens, 0, 0, null, out, steps);
		return out;
	}

	private static void walk(Form form, List<Node> seq, int pos, Cont k, List<Token> tokens, int j, int literals,
			Node lastPlaceholder, List<Fit> out, int[] steps){
		if(++steps[0]>MAX_STEPS || out.size()>40) return;
		if(j==tokens.size()){
			out.add(new Fit(form, flatten(seq, pos, k), literals, lastPlaceholder));
			//the last placeholder may still be going on (put x + |): also counted by the caller from inside
			return;
		}
		if(pos>=seq.size()){
			if(k!=null) walk(form, k.seq, k.pos, k.next, tokens, j, literals, null, out, steps);
			return;
		}
		Node n = seq.get(pos);
		if(n.isOptional()){
			walk(form, n.sub, 0, new Cont(seq, pos+1, k), tokens, j, literals, null, out, steps);
			walk(form, seq, pos+1, k, tokens, j, literals, null, out, steps);
			return;
		}
		if(n.isLiteral()){
			if(literalMatches(n, tokens.get(j))) walk(form, seq, pos+1, k, tokens, j+1, literals+1, null, out, steps);
			return;
		}
		//a placeholder takes one or more tokens with balanced parentheses; a string placeholder takes one string
		if(n.quoted){
			Token t = tokens.get(j);
			if(t.type==STRING || t.type==WORD) walk(form, seq, pos+1, k, tokens, j+1, literals, n, out, steps);
			return;
		}
		//a placeholder stops before the word that comes after it in the syntax ("set the textFont of …": the property is
		//textFont, not "textFont of")
		List<Next> after = nexts(flatten(seq, pos+1, k));
		int depth = 0;
		for(int m=j; m<tokens.size(); m++){
			Token t = tokens.get(m);
			if(m>j && depth==0 && t.type==WORD){
				boolean stop = false;
				for(Next a : after) if(a.first!=null && canon(a.first).equals(canon(t.text))){ stop = true; break; }
				if(stop) return;
			}
			if(t.text.equals("(")) depth++;
			else if(t.text.equals(")")){ if(--depth<0) return; }
			//a value never starts with these
			if(m==j && t.type==PUNCT && !t.text.equals("(") && !t.text.equals("-") && !t.text.equals("[")) return;
			if(depth==0) walk(form, seq, pos+1, k, tokens, m+1, literals, n, out, steps);
			if(steps[0]>MAX_STEPS) return;
		}
	}

	private static List<Node> flatten(List<Node> seq, int pos, Cont k){
		ArrayList<Node> rest = new ArrayList<Node>();
		if(pos<seq.size()) rest.addAll(seq.subList(pos, seq.size()));
		for(Cont c = k; c!=null; c = c.next) if(c.pos<c.seq.size()) rest.addAll(c.seq.subList(c.pos, c.seq.size()));
		return rest;
	}

	/** The rest of a form as a script gets it: optional parts out, the first alternative, placeholders kept */
	static String render(List<Node> nodes){
		StringBuilder b = new StringBuilder();
		for(Node n : nodes){
			if(n.isOptional()) continue;
			String piece = n.isLiteral() ? n.alts[0] : n.quoted ? "\""+"<"+n.placeholder+">"+"\"" : "<"+n.placeholder+">";
			appendPiece(b, piece);
		}
		return b.toString();
	}

	private static void appendPiece(StringBuilder b, String piece){
		boolean tight = piece.equals(",") || piece.equals(")") || piece.equals("]");
		boolean afterOpen = b.length()>0 && (b.charAt(b.length()-1)=='(' || b.charAt(b.length()-1)=='[');
		if(b.length()>0 && !tight && !afterOpen && !(piece.equals("(") && b.length()>0 && Character.isLetterOrDigit(b.charAt(b.length()-1))))
			b.append(' ');
		b.append(piece);
	}

	/** The ways the rest can go on: each first word (alternatives and optional parts opened) with what follows it */
	static final class Next {
		/** null: a placeholder comes next */
		final String first;
		final Node placeholder;
		final List<Node> after;
		Next(String first, Node placeholder, List<Node> after){ this.first = first; this.placeholder = placeholder; this.after = after; }
	}

	static List<Next> nexts(List<Node> rest){
		List<Next> out = new ArrayList<Next>();
		nexts(rest, 0, out, 0);
		return out;
	}

	private static void nexts(List<Node> rest, int pos, List<Next> out, int depth){
		if(pos>=rest.size() || depth>6 || out.size()>40) return;
		Node n = rest.get(pos);
		List<Node> after = rest.subList(pos+1, rest.size());
		if(n.isOptional()){
			ArrayList<Node> opened = new ArrayList<Node>(n.sub);
			opened.addAll(after);
			nexts(opened, 0, out, depth+1);
			nexts(rest, pos+1, out, depth+1);
			return;
		}
		if(n.isPlaceholder()){ out.add(new Next(null, n, after)); return; }
		for(String a : n.alts) out.add(new Next(a, null, after));
	}

	//---------------------------------------------------------------- the reference, read once

	private static List<Form> statementForms, expressionForms, allForms;
	/** property names (from "the x|y of …" lines) → the entry */
	private static LinkedHashMap<String,HyperTalkReference.Entry> properties;
	/** functions written name(…) → the form */
	private static LinkedHashMap<String,Form> callForms;
	/** words that start a statement in the reference (commands and control structures) */
	private static Set<String> commandWords;

	private static synchronized void load(){
		if(allForms!=null) return;
		List<Form> st = new ArrayList<Form>(), ex = new ArrayList<Form>(), all = new ArrayList<Form>();
		LinkedHashMap<String,HyperTalkReference.Entry> props = new LinkedHashMap<String,HyperTalkReference.Entry>();
		LinkedHashMap<String,Form> calls = new LinkedHashMap<String,Form>();
		Set<String> cmds = new HashSet<String>();
		for(HyperTalkReference.Entry e : HyperTalkReference.entries()){
			String cat = e.cats.get(0);
			for(Form f : forms(e)){
				all.add(f);
				Node first = f.nodes.get(0);
				if(!first.isLiteral() && !first.isOptional()) continue; //"<a> + <b>": operators are not offered by their start
				boolean statement = cat.equals("cmd") || cat.equals("ctrl") || (cat.startsWith("prop") && first.isLiteral() && first.alts[0].equalsIgnoreCase("set"));
				if(statement){
					st.add(f);
					if(first.isLiteral()) for(String a : first.alts) cmds.add(canon(a));
				}
				else if(!cat.equals("msg")) ex.add(f);
				//name(<x>, …)
				if(first.isLiteral() && f.nodes.size()>1 && f.nodes.get(1).isLiteral() && f.nodes.get(1).alts[0].equals("("))
					for(String a : first.alts) calls.putIfAbsent(a.toLowerCase(Locale.ROOT), f);
			}
			if(cat.startsWith("prop") || (cat.equals("func") && e.syntax.startsWith("the "))){
				for(String p : propertyNames(e)) props.putIfAbsent(p, e);
			}
		}
		statementForms = st; expressionForms = ex; allForms = all;
		properties = props; callForms = calls; commandWords = cmds;
	}

	/** The property names an entry gives: the words after "the" (its alternatives, the optional adjectives skipped) */
	static List<String> propertyNames(HyperTalkReference.Entry e){
		List<String> names = new ArrayList<String>();
		for(Form f : forms(e)){
			List<Node> n = f.nodes;
			int i = 0;
			if(i<n.size() && n.get(i).isLiteral() && n.get(i).alts[0].equalsIgnoreCase("set")) i++;
			if(i<n.size() && n.get(i).isOptional()) i++; //[the]
			if(i<n.size() && n.get(i).isLiteral() && n.get(i).alts[0].equalsIgnoreCase("the")) i++;
			else if(i==0) continue;
			while(i<n.size() && n.get(i).isOptional()) i++; //[long|short]
			if(i<n.size() && n.get(i).isLiteral()) for(String a : n.get(i).alts) if(Character.isLetter(a.charAt(0)) && !names.contains(a)) names.add(a);
		}
		return names;
	}

	static Map<String,HyperTalkReference.Entry> properties(){ load(); return properties; }

	//---------------------------------------------------------------- the script itself

	private static final Set<String> NOT_VARIABLES = new HashSet<String>(java.util.Arrays.asList(
			"the","of","to","into","after","before","in","a","an","it","me","line","lines","item","items","word","words","char",
			"chars","character","characters","field","fld","card","cd","button","btn","msg","message","background","bg","bkgnd",
			"stack","this","next","prev","previous","first","last","middle","any","with","then","else","end","if","repeat","is",
			"not","and","or","by","from","for","times","forever","while","until","down","up","empty","true","false","return",
			"tab","space","quote","comma","colon","formfeed","linefeed","word","shape","panel","window","menu","menuitem","me",
			"target","url","file","short","long","abbrev","abbreviated","number","second","third","fourth","fifth","sixth",
			"seventh","eighth","ninth","tenth","part","on","function","global","pass","exit","do","send","get","put","set"));

	/** The handler around a line: {start line, end line} (end = last line when it has no end), or null outside handlers */
	static int[] handlerAround(String[] lines, int line){
		int start = -1;
		String name = null;
		for(int i=0; i<lines.length; i++){
			String[] w = ScriptIndex.words(lines[i]);
			if(w.length==0) continue;
			String first = w[0].toLowerCase(Locale.ROOT);
			if(name==null){
				if((first.equals("on") || first.equals("function")) && w.length>=2){
					if(i>line) return null;
					name = w[1]; start = i;
				}
				continue;
			}
			if(first.equals("end") && w.length>=2 && w[1].equalsIgnoreCase(name)){
				if(line>=start && line<=i) return new int[]{start, i};
				name = null;
			}
		}
		if(name!=null && line>=start) return new int[]{start, lines.length-1};
		return null;
	}

	/** Variables the handler around the line uses: its parameters, globals, and what is put into, got, counted… */
	static LinkedHashMap<String,String> variables(String text, int line){
		LinkedHashMap<String,String> vars = new LinkedHashMap<String,String>();
		String[] lines = text.split("\n", -1);
		int[] h = handlerAround(lines, line);
		//globals declared outside the handlers count everywhere in the script
		for(int i=0; i<lines.length; i++){
			if(h!=null && i>=h[0] && i<=h[1]) continue;
			String[] w = ScriptIndex.words(lines[i]);
			if(w.length>1 && w[0].equalsIgnoreCase("global") && handlerAround(lines, i)==null) for(int k=1; k<w.length; k++) addVar(vars, w[k], "global");
		}
		if(h==null) return vars;
		ArrayList<Token> head = tokens(lines[h[0]], 0, lines[h[0]].length());
		if(head!=null) for(int k=2; k<head.size(); k++) if(head.get(k).type==WORD) addVar(vars, head.get(k).text, "parameter");
		for(int i=h[0]+1; i<=h[1] && i<lines.length; i++){
			ArrayList<Token> t = tokens(lines[i], 0, lines[i].length());
			if(t==null){
				//a comment: the statement before it still counts
				int c = commentStart(lines[i]);
				t = tokens(lines[i], 0, c);
				if(t==null) continue;
			}
			for(int k=0; k<t.size(); k++){
				Token tk = t.get(k);
				if(tk.type!=WORD) continue;
				String w = tk.lower();
				if(w.equals("global")){
					for(int m=k+1; m<t.size(); m++) if(t.get(m).type==WORD) addVar(vars, t.get(m).text, "global");
					break;
				}
				if((w.equals("into") || w.equals("after") || w.equals("before")) && k+1<t.size() && t.get(k+1).type==WORD
						&& (k+2>=t.size() || !t.get(k+2).is("of")) && !isKeywordAt(t, k+1))
					addVar(vars, t.get(k+1).text, "variable");
				if(w.equals("repeat") && k+2<t.size() && t.get(k+1).is("with") && t.get(k+2).type==WORD) addVar(vars, t.get(k+2).text, "variable");
				if(w.equals("repeat") && k+3<t.size() && t.get(k+1).is("for") && t.get(k+2).is("each")) addVar(vars, "it", "variable");
				if((w.equals("get") || w.equals("ask") || w.equals("answer") || w.equals("read")) && k==firstWordIndex(t)) addVar(vars, "it", "variable");
			}
		}
		return vars;
	}

	private static int firstWordIndex(List<Token> t){
		int k = 0;
		for(int i=0; i<t.size(); i++) if(t.get(i).is("then") || t.get(i).is("else")) k = i+1;
		return k;
	}

	private static boolean isKeywordAt(List<Token> t, int k){
		String w = t.get(k).lower();
		return NOT_VARIABLES.contains(w) || Character.isDigit(w.charAt(0));
	}

	private static void addVar(Map<String,String> vars, String name, String kind){
		if(name.isEmpty() || !Character.isLetter(name.charAt(0))) return;
		String low = name.toLowerCase(Locale.ROOT);
		if(!low.equals("it") && NOT_VARIABLES.contains(low)) return;
		for(String k : vars.keySet()) if(k.equalsIgnoreCase(name)) return;
		vars.put(name, kind);
	}

	private static int commentStart(String line){
		boolean q = false;
		for(int i=0; i+1<line.length(); i++){
			char c = line.charAt(i);
			if(c=='"') q = !q;
			if(!q && c=='-' && line.charAt(i+1)=='-') return i;
		}
		return line.length();
	}

	/** The handlers of the script being edited (its own text, unsaved changes and all) */
	static List<HandlerInfo> ownHandlers(String text){
		List<HandlerInfo> list = new ArrayList<HandlerInfo>();
		for(String line : text.split("\n", -1)){
			HandlerInfo h = handlerLine(line, "");
			if(h!=null) list.add(h);
		}
		return list;
	}

	/** "on name a, b" → a handler with its parameters; null for other lines */
	static HandlerInfo handlerLine(String line, String where){
		String s = line.strip();
		int c = commentStart(s);
		s = s.substring(0, c).strip();
		boolean on = s.regionMatches(true, 0, "on ", 0, 3);
		boolean fn = !on && s.regionMatches(true, 0, "function ", 0, 9);
		if(!on && !fn) return null;
		String rest = s.substring(on ? 3 : 9).strip();
		int end = 0;
		while(end<rest.length() && isWordChar(rest.charAt(end))) end++;
		if(end==0) return null;
		String params = rest.substring(end).strip().replaceAll("\\s*,\\s*", ", ");
		return new HandlerInfo(rest.substring(0, end), fn, params, where);
	}

	//---------------------------------------------------------------- completion

	/** What to offer at caret in text, the script of an object in scope (NO_SCOPE: the script alone) */
	static Result complete(String text, int caret, Scope scope){
		load();
		if(scope==null) scope = NO_SCOPE;
		caret = Math.max(0, Math.min(caret, text.length()));
		int stmtStart = statementStart(text, caret);
		int line = lineOf(text, caret);
		//in a dialogue (DIALOGUE-SPEC-ja.md §10): a ! line completes as a handler's, => the names of dialogues, talk nothing
		List<String> scriptLines = Arrays.asList(text.split("\n", -1));
		DialogueScript.Row row = DialogueLint.rowAt(scriptLines, line);
		if(row!=null){
			int lineStart = text.lastIndexOf('\n', caret-1)+1;
			if(row.kind==DialogueScript.Kind.JUMP) return jumpNames(text, caret, lineStart, scope);
			if(row.kind==DialogueScript.Kind.RUN) stmtStart = Math.max(stmtStart, Math.min(caret, text.indexOf('!', lineStart)+1));
			else if(row.kind!=DialogueScript.Kind.RUN_MORE) return tagWords(text, caret, lineStart, row);
		}
		ArrayList<Token> all = tokens(text, stmtStart, caret);
		if(all==null) return new Result(caret, caret, "", List.of(), null); //in a comment
		Ctx ctx = new Ctx(text, caret, line, scope);
		ctx.dialogue = row!=null;
		//the statement after a then or an else
		int from = 0;
		int depth = 0;
		for(int i=0; i<all.size(); i++){
			Token t = all.get(i);
			if(t.text.equals("(")) depth++;
			else if(t.text.equals(")")) depth = Math.max(0, depth-1);
			else if(depth==0 && (t.is("then") || t.is("else"))) from = i+1;
		}
		List<Token> toks = new ArrayList<Token>(all.subList(from, all.size()));

		//the word being typed is the prefix (a token touching the caret)
		Token last = toks.isEmpty() ? null : toks.get(toks.size()-1);
		if(last!=null && last.type==STRING && last.open) return inString(ctx, toks, last);
		String prefix = "";
		int replaceStart = caret;
		if(last!=null && last.type==WORD && last.end==caret){
			prefix = last.text;
			replaceStart = last.start;
			toks.remove(toks.size()-1);
		}
		int replaceEnd = caret;
		while(replaceEnd<text.length() && isWordChar(text.charAt(replaceEnd))) replaceEnd++;
		ctx.prefix = prefix;

		Hint hint = callHint(ctx, toks);
		List<Item> items = new ArrayList<Item>();
		if(toks.isEmpty()){
			statementStartItems(ctx, items);
		}
		else{
			Hint syntaxHint = syntaxItems(ctx, toks, items);
			if(hint==null) hint = syntaxHint;
			//a user command's arguments: "myCmd 1, |"
			if(hint==null) hint = commandHint(ctx, toks);
		}
		//a number being typed: nothing to complete (the hint still shows)
		if(!prefix.isEmpty() && Character.isDigit(prefix.charAt(0))) items.clear();
		//"the |": the properties and functions without a second the
		if(!toks.isEmpty() && toks.get(toks.size()-1).is("the")) items.removeIf(i -> i.insert.regionMatches(true, 0, "the ", 0, 4));
		return new Result(replaceStart, replaceEnd, prefix, filterSort(items, prefix), hint);
	}

	private static int lineOf(String text, int pos){
		int n = 0;
		for(int i=0; i<pos && i<text.length(); i++) if(text.charAt(i)=='\n') n++;
		return n;
	}

	/** What the completion of one place knows */
	private static final class Ctx {
		final String text;
		final int caret, line;
		final Scope scope;
		String prefix = "";
		/** The line is a dialogue's: its variables are those of the lines as a handler's (DialogueLint.asHandlers) */
		boolean dialogue;
		private List<HandlerInfo> handlers;
		private LinkedHashMap<String,String> variables;
		Ctx(String text, int caret, int line, Scope scope){ this.text = text; this.caret = caret; this.line = line; this.scope = scope; }
		/** the script's own handlers first, then the stack's (each name once) */
		List<HandlerInfo> handlers(){
			if(handlers!=null) return handlers;
			handlers = new ArrayList<HandlerInfo>();
			Set<String> seen = new HashSet<String>();
			for(HandlerInfo h : ownHandlers(text)) if(seen.add((h.function ? "f:" : "c:")+h.name.toLowerCase(Locale.ROOT))) handlers.add(h);
			for(HandlerInfo h : scope.handlers()) if(seen.add((h.function ? "f:" : "c:")+h.name.toLowerCase(Locale.ROOT))) handlers.add(h);
			return handlers;
		}
		HandlerInfo handler(String name, boolean function){
			for(HandlerInfo h : handlers()) if(h.function==function && h.name.equalsIgnoreCase(name)) return h;
			return null;
		}
		LinkedHashMap<String,String> variables(){
			if(variables==null && dialogue){
				ArrayList<String> lines = new ArrayList<String>(Arrays.asList(text.split("\n", -1)));
				DialogueLint.asHandlers(lines);
				variables = ScriptCompletion.variables(String.join("\n", lines), line);
			}
			if(variables==null) variables = ScriptCompletion.variables(text, line);
			return variables;
		}
		boolean inHandler(){ return dialogue || handlerAround(text.split("\n", -1), line)!=null; }
	}

	/** After a [ in a line of talk or a choice: the words that may stand in it */
	private static Result tagWords(String text, int caret, int lineStart, DialogueScript.Row row){
		Result none = new Result(caret, caret, "", List.of(), null);
		boolean choice = row.kind==DialogueScript.Kind.OPTION;
		int from = text.lastIndexOf('[', caret-1)+1;
		if(from<=lineStart || !choice && row.kind!=DialogueScript.Kind.SAY) return none;
		String typed = text.substring(from, caret);
		if(!typed.matches("[A-Za-z ]*")) return none;
		String close = caret<text.length() && text.charAt(caret)==']' ? "" : "]";
		List<Item> items = new ArrayList<Item>();
		for(String[] w : choice ? new String[][]{{"if", "if <condition>"}, {"enabled if", "enabled if <condition>"}, {"once", "once"}, {"cancel", "cancel"}}
				: new String[][]{{"if", "if <condition>"}, {"once", "once"}, {"voice", "voice \"<sound>\""}})
			items.add(new Item(w[0], w[1]+close, "", KIND_SYNTAX, w[1].indexOf('<')>=0, false));
		return new Result(from, caret, typed, filterSort(items, typed), null);
	}

	/** The names of the dialogues after =>: this script's, then the stack's */
	private static Result jumpNames(String text, int caret, int lineStart, Scope scope){
		int from = text.indexOf("=>", lineStart)+2;
		if(from<2 || from>caret) return new Result(caret, caret, "", List.of(), null);
		while(from<caret && Character.isWhitespace(text.charAt(from))) from++;
		boolean quoted = from<caret && text.charAt(from)=='"';
		if(quoted) from++;
		String typed = text.substring(from, caret);
		if(typed.indexOf('"')>=0) return new Result(caret, caret, "", List.of(), null); //(past the name)
		List<Item> items = new ArrayList<Item>();
		dialogueItems(text, scope, quoted && !(caret<text.length() && text.charAt(caret)=='"') ? "\"" : "", items);
		return new Result(from, caret, typed, filterSort(items, typed), null);
	}
	private static void dialogueItems(String text, Scope scope, String close, List<Item> items){
		Set<String> seen = new HashSet<String>();
		for(DialogueScript d : DialogueScript.of(Arrays.asList(text.split("\n", -1))))
			if(!d.name.isEmpty() && seen.add(d.name.toLowerCase(Locale.ROOT))) items.add(new Item(d.name, d.name+close, International.t("this script"), KIND_NAME, false, false));
		for(ObjectRef o : scope.objects("dialogue"))
			if(!o.name.isEmpty() && seen.add(o.name.toLowerCase(Locale.ROOT))) items.add(new Item(o.name, o.name+close, o.where, KIND_NAME, false, false));
	}

	//---- in a string: names

	static final Set<String> ACTION_FUNCTIONS = Set.of("actionheld", "actionpressed", "actionreleased", "actionaxis", "actionvector");

	private static Result inString(Ctx ctx, List<Token> toks, Token str){
		String typed = str.content();
		int start = str.start+1;
		int end = ctx.caret;
		boolean closed = end<ctx.text.length() && (ctx.text.charAt(end)=='"' || ctx.text.charAt(end)=='”');
		String close = closed ? "" : "\"";
		List<Item> items = new ArrayList<Item>();
		int k = toks.size()-1;
		String w1 = k>=1 && toks.get(k-1).type==WORD ? canon(toks.get(k-1).text) : "";
		String w2 = k>=2 && toks.get(k-2).type==WORD ? canon(toks.get(k-2).text) : "";
		String kind = null;
		switch(w1){
		case "button": kind = w2.equals("background") ? "bgButton" : "cardButton"; break;
		case "field": kind = w2.equals("card") ? "cardField" : "bgField"; break;
		case "card": kind = "card"; break;
		case "background": kind = "background"; break;
		case "stack": kind = "stack"; break;
		case "shape": kind = "shape"; break;
		case "send": kind = "message"; break;
		case "pass": kind = "message"; break;
		default: break;
		}
		if(w1.equals("of") || w1.equals("on")) kind = null;
		if(w1.equals("dialogue") && w2.equals("start")){ //start dialogue "|"
			dialogueItems(ctx.text, ctx.scope, close, items);
			return new Result(start, end, typed, filterSort(items, typed), null);
		}
		//actionHeld("|"), actionPressed, actionReleased, actionAxis: the stack's action names; actionVector: the pairs (x and y)
		if(kind==null && k>=2 && toks.get(k-1).type==PUNCT && toks.get(k-1).text.equals("(") && toks.get(k-2).type==WORD){
			String f = canon(toks.get(k-2).text);
			if(ACTION_FUNCTIONS.contains(f)){
				Set<String> seen = new HashSet<String>();
				for(ObjectRef o : ctx.scope.objects("action")){
					String n = o.name;
					if(f.equals("actionvector")){
						String low = n.toLowerCase(Locale.ROOT);
						if(!low.endsWith(" x") && !low.endsWith(" y")) continue;
						n = n.substring(0, n.length()-2);
					}
					if(seen.add(n.toLowerCase(Locale.ROOT))) items.add(new Item(n, n+close, o.where, KIND_NAME, false, false));
				}
				return new Result(start, end, typed, filterSort(items, typed), null);
			}
		}
		if("message".equals(kind)){
			messageItems(ctx, items, close, true);
		}
		else if(kind!=null){
			for(ObjectRef o : ctx.scope.objects(kind)){
				if(o.name.isEmpty()) continue;
				items.add(new Item(o.name, o.name+close, o.where, KIND_NAME, false, false));
			}
		}
		Hint hint = null;
		if(kind==null || "message".equals(kind)){
			//a quoted argument of a syntax ("send "|): the hint still helps
			List<Token> before = new ArrayList<Token>(toks.subList(0, toks.size()-1));
			before.add(new Token(STRING, "\"x\"", str.start, str.end, false));
			hint = bestHint(ctx, before.subList(0, before.size()-1));
		}
		return new Result(start, end, typed, filterSort(items, typed), hint);
	}

	/** Messages: the handlers of the script and the stack, then HyperCard's messages */
	private static void messageItems(Ctx ctx, List<Item> items, String close, boolean inQuotes){
		Set<String> seen = new HashSet<String>();
		for(HandlerInfo h : ctx.handlers()){
			if(h.function || !seen.add(h.name.toLowerCase(Locale.ROOT))) continue;
			String q = inQuotes ? "" : "\"";
			items.add(new Item(h.name, q+h.name+(inQuotes ? close : "\""), h.where.isEmpty() ? International.t("this script") : h.where, KIND_HANDLER, false, false));
		}
		for(HyperTalkReference.Entry e : HyperTalkReference.entries()){
			if(!e.cats.get(0).equals("msg")) continue;
			for(Form f : forms(e)){
				if(f.nodes.size()<2 || !f.nodes.get(1).isLiteral()) continue;
				for(String a : f.nodes.get(1).alts){
					if(!seen.add(a.toLowerCase(Locale.ROOT))) continue;
					String q = inQuotes ? "" : "\"";
					items.add(new Item(a, q+a+(inQuotes ? close : "\""), e.description(), KIND_MESSAGE, false, false));
				}
			}
		}
	}

	//---- the start of a statement

	private static void statementStartItems(Ctx ctx, List<Item> items){
		boolean inHandler = ctx.inHandler();
		if(!inHandler){
			//between handlers: a new handler, for a message or a name of one's own
			for(HyperTalkReference.Entry e : HyperTalkReference.entries()){
				String cat = e.cats.get(0);
				if(cat.equals("msg")){
					for(Form f : forms(e)){
						if(f.nodes.size()<2 || !f.nodes.get(1).isLiteral()) continue;
						for(String a : f.nodes.get(1).alts){
							String rest = render(f.nodes.subList(2, f.nodes.size()));
							String head = "on "+a+(rest.isEmpty() ? "" : " "+rest);
							items.add(new Item(head, head+"\n\nend "+a, e.description(), KIND_MESSAGE, rest.contains("<"), false));
						}
					}
				}
				else if(e.key.equals("on") || e.key.equals("function"))
					items.add(new Item(e.key, e.template(), e.description(), KIND_SYNTAX, true, false));
			}
			//"on mouseUp" typed as "mo": the message names alone match too
			return;
		}
		Set<String> seen = new HashSet<String>();
		for(HyperTalkReference.Entry e : HyperTalkReference.entries()){
			String cat = e.cats.get(0);
			if(!(cat.equals("cmd") || cat.equals("ctrl"))) continue;
			if(e.key.equals("on") || e.key.equals("function") || e.key.equals("continuation") || e.key.equals("comment") || e.key.equals("it")) continue;
			String t = e.template();
			if(!seen.add(t)) continue;
			items.add(new Item(t.indexOf('\n')>=0 ? t.substring(0, t.indexOf('\n')) : t, t, e.description(), KIND_SYNTAX, true, false));
		}
		for(HandlerInfo h : ctx.handlers()){
			if(h.function) continue;
			String args = placeholders(h.params);
			String ins = h.name+(args.isEmpty() ? "" : " "+args);
			items.add(new Item(h.name+(h.params.isEmpty() ? "" : " "+h.params), ins, whereOf(h), KIND_COMMAND, !args.isEmpty(), false));
		}
		for(String x : ctx.scope.externals(false)) items.add(new Item(x, x, "XCMD", KIND_COMMAND, false, false));
		//a statement may also start with a variable being set up for a later line? No: HyperTalk statements start with a command
	}

	private static String whereOf(HandlerInfo h){ return h.where.isEmpty() ? International.t("this script") : h.where; }

	/** "a, b" → "<a>, <b>" */
	static String placeholders(String params){
		if(params==null || params.isBlank()) return "";
		StringBuilder b = new StringBuilder();
		for(String p : params.split("\\s*,\\s*")){
			if(p.isBlank()) continue;
			if(b.length()>0) b.append(", ");
			b.append('<').append(p.strip()).append('>');
		}
		return b.toString();
	}

	//---- inside a statement: the reference's syntax lines

	/** The candidates where the statement's tokens leave off; the hint of the syntax being filled in */
	private static Hint syntaxItems(Ctx ctx, List<Token> toks, List<Item> items){
		List<Fit> fits = new ArrayList<Fit>();
		//the whole statement against the commands' forms
		for(Form f : statementForms) if(startsLike(f, toks.get(0))) fits.addAll(fit(f, toks));
		//the end of it against expressions: "put the long |", "put line 1 of |"
		for(int s=1; s<toks.size(); s++){
			Token t = toks.get(s);
			if(t.type!=WORD) continue;
			//"set the …": the properties come from set's own syntax
			if(s==1 && t.is("the") && toks.get(0).is("set")) continue;
			for(Form f : expressionForms) if(startsLike(f, t)){
				List<Token> sub = toks.subList(s, toks.size());
				for(Fit fi : fit(f, sub)) fits.add(fi);
			}
		}
		//best fits first: more of the statement read as the syntax's words
		fits.sort((a, b) -> Integer.compare(b.literals, a.literals));
		//after an operator or a comma a value must follow: the value being typed goes on
		if(wantsValue(toks)){
			for(Fit fi : fits) if(fi.inside!=null){
				valueItems(ctx, toks, fi.inside, items, new HashSet<String>());
				return new Hint(fi.form.shown, fi.inside.start, fi.inside.end, fi.form.entry.description());
			}
			expressionItems(ctx, items, new HashSet<String>());
			return null;
		}
		Set<String> seen = new HashSet<String>();
		Fit hintFit = null;
		Node hintNode = null;
		boolean valuesAdded = false;
		int best = fits.isEmpty() ? 0 : fits.get(0).literals;
		for(Fit fi : fits){
			if(fi.literals<best-1 && !items.isEmpty()) break;
			for(Next n : nexts(fi.rest)){
				if(n.first!=null){
					String rest = render(n.after);
					String ins = n.first;
					if(!rest.isEmpty()) ins = joinPieces(n.first, rest);
					if(!seen.add(ins.toLowerCase(Locale.ROOT))) continue;
					//a statement that would just end here reads well without its optional words after
					items.add(new Item(ins, ins, fi.form.entry.description(), KIND_SYNTAX, ins.indexOf('<')>=0, false));
				}
				else{
					if(hintFit==null){ hintFit = fi; hintNode = n.placeholder; }
					if(!valuesAdded || !seen.contains("ph:"+n.placeholder.placeholder)){
						seen.add("ph:"+n.placeholder.placeholder);
						valueItems(ctx, toks, n.placeholder, items, seen);
						valuesAdded = true;
					}
				}
			}
			//the typed value may go on (put x |): offer what can follow it as well, but the hint shows the value
			if(fi.inside!=null && hintFit==null){ hintFit = fi; hintNode = fi.inside; }
		}
		if(fits.isEmpty()){
			//nothing in the reference reads like this: values are still useful (an argument of a handler of one's own)
			expressionItems(ctx, items, seen);
			return null;
		}
		if(!valuesAdded && items.isEmpty() && hintFit!=null && hintFit.inside!=null) expressionItems(ctx, items, seen);
		return hintFit==null ? null : new Hint(hintFit.form.shown, hintNode.start, hintNode.end, hintFit.form.entry.description());
	}

	private static String joinPieces(String first, String rest){
		StringBuilder b = new StringBuilder(first);
		if(rest.startsWith(",") || rest.startsWith(")") || first.endsWith("(")) b.append(rest);
		else if(rest.startsWith("(") && Character.isLetterOrDigit(first.charAt(first.length()-1))) b.append(rest);
		else b.append(' ').append(rest);
		return b.toString();
	}

	private static final Set<String> OPERATOR_WORDS = Set.of("and", "or", "not", "is", "mod", "div", "contains", "&", "&&",
			"+", "-", "*", "/", "^", "=", "<", ">", "<=", ">=", "<>", "≠", "≤", "≥", "(", ",");

	/** Whether the statement ends in an operator, a comma or an open parenthesis */
	private static boolean wantsValue(List<Token> toks){
		if(toks.isEmpty()) return false;
		Token t = toks.get(toks.size()-1);
		return OPERATOR_WORDS.contains(t.lower());
	}

	/** Whether a form can start with the token (its first word, or one after its leading optional parts) */
	private static boolean startsLike(Form f, Token t){
		for(Next n : nexts(f.nodes)) if(n.first!=null && (t.type==WORD || t.type==STRING) && canon(n.first).equals(canon(t.text))) return true;
		return false;
	}

	/** The hint of the syntax best fitting the tokens, with the place after them marked */
	private static Hint bestHint(Ctx ctx, List<Token> toks){
		if(toks.isEmpty()) return null;
		List<Fit> fits = new ArrayList<Fit>();
		for(Form f : statementForms) if(startsLike(f, toks.get(0))) fits.addAll(fit(f, toks));
		fits.sort((a, b) -> Integer.compare(b.literals, a.literals));
		for(Fit fi : fits) for(Next n : nexts(fi.rest)) if(n.placeholder!=null)
			return new Hint(fi.form.shown, n.placeholder.start, n.placeholder.end, fi.form.entry.description());
		return null;
	}

	/** Values for a placeholder: by its name (and the word before it) */
	private static void valueItems(Ctx ctx, List<Token> toks, Node ph, List<Item> items, Set<String> seen){
		String name = ph.placeholder.toLowerCase(Locale.ROOT);
		String before = toks.isEmpty() || toks.get(toks.size()-1).type!=WORD ? "" : canon(toks.get(toks.size()-1).text);
		if(name.contains("property")){
			for(Map.Entry<String,HyperTalkReference.Entry> p : properties.entrySet())
				if(seen.add("p:"+p.getKey())) items.add(new Item(p.getKey(), p.getKey(), p.getValue().description(), KIND_PROPERTY, false, false));
			return;
		}
		if(name.equals("message") || name.equals("handler")){
			if(ph.quoted || name.equals("handler")){
				for(HandlerInfo h : ctx.handlers()){
					if(name.equals("handler") ? false : h.function) continue;
					String ins = ph.quoted ? "\""+h.name+"\"" : h.name;
					if(seen.add("h:"+h.name.toLowerCase(Locale.ROOT))) items.add(new Item(h.name, ins, whereOf(h), KIND_HANDLER, false, false));
				}
				if(ph.quoted) messageItems(ctx, items, "\"", false);
			}
			else{
				//pass <message> / exit <handler>: the handler being written
				String[] lines = ctx.text.split("\n", -1);
				int[] h = handlerAround(lines, ctx.line);
				if(h!=null){
					HandlerInfo own = handlerLine(lines[h[0]], "");
					if(own!=null && seen.add("h:"+own.name)) items.add(new Item(own.name, own.name, International.t("this handler"), KIND_HANDLER, false, true));
				}
			}
			return;
		}
		String objectKind = null;
		switch(before){
		case "button": objectKind = toks.size()>=2 && canon(toks.get(toks.size()-2).text).equals("background") ? "bgButton" : "cardButton"; break;
		case "field": objectKind = toks.size()>=2 && canon(toks.get(toks.size()-2).text).equals("card") ? "cardField" : "bgField"; break;
		case "card": objectKind = "card"; break;
		case "background": objectKind = "background"; break;
		case "stack": objectKind = "stack"; break;
		case "shape": objectKind = "shape"; break;
		default: break;
		}
		if(objectKind!=null && (name.equals("n") || name.equals("name") || name.equals("object") || name.equals("card") || name.equals("field") || name.equals("button") || name.equals("stack"))){
			for(ObjectRef o : ctx.scope.objects(objectKind)){
				if(o.name.isEmpty() || o.name.indexOf('"')>=0) continue;
				String ins = "\""+o.name+"\"";
				if(seen.add("o:"+objectKind+":"+o.name)) items.add(new Item(ins, ins, o.where, KIND_NAME, false, false));
			}
			return;
		}
		if(name.contains("object") || name.equals("button") || name.equals("field") || name.equals("card") || name.equals("part") || name.equals("target")){
			//send "m" to |: the objects that handle m come first
			String message = sentMessage(toks);
			Set<String> handling = new HashSet<String>();
			if(message!=null){
				for(ObjectRef o : ctx.scope.handlersOf(message)){
					handling.add(o.ref);
					if(seen.add("r:"+o.ref)) items.add(new Item(o.ref, o.ref, International.t("handles {0}", message)+"  · "+o.where, KIND_OBJECT, false, true));
				}
			}
			String[] fixed = {"me", "this card", "this background", "this stack", "the target"};
			for(String f : fixed) if(seen.add("r:"+f)) items.add(new Item(f, f, "", KIND_OBJECT, false, false));
			String[] kinds = name.equals("button") ? new String[]{"cardButton", "bgButton"} : name.equals("field") ? new String[]{"bgField", "cardField"}
					: name.equals("card") ? new String[]{"card"} : new String[]{"cardButton", "bgButton", "bgField", "cardField", "card", "background", "shape"};
			for(String kind : kinds) for(ObjectRef o : ctx.scope.objects(kind))
				if(!handling.contains(o.ref) && seen.add("r:"+o.ref)) items.add(new Item(o.ref, o.ref, o.where, KIND_OBJECT, false, false));
			return;
		}
		if(name.contains("container") || name.equals("var") || name.equals("variable")){
			for(Map.Entry<String,String> v : ctx.variables().entrySet())
				if(seen.add("v:"+v.getKey().toLowerCase(Locale.ROOT))) items.add(new Item(v.getKey(), v.getKey(), kindWord(v.getValue()), KIND_VARIABLE, false, false));
			if(seen.add("v:it")) items.add(new Item("it", "it", kindWord("variable"), KIND_VARIABLE, false, false));
			for(String f : new String[]{"field <n>", "card field <n>", "line <n> of <container>", "item <n> of <container>", "word <n> of <container>", "char <n> of <container>", "the message box"})
				if(seen.add("s:"+f)) items.add(new Item(f, f, "", KIND_SYNTAX, f.indexOf('<')>=0, false));
			return;
		}
		expressionItems(ctx, items, seen);
	}

	/** "send "mouseUp" to …": the message being sent */
	private static String sentMessage(List<Token> toks){
		for(int i=0; i+1<toks.size(); i++){
			if(!toks.get(i).is("send")) continue;
			Token m = toks.get(i+1);
			String s = m.type==STRING ? m.content() : m.type==WORD ? m.text : null;
			if(s==null) return null;
			s = s.strip();
			int sp = s.indexOf(' ');
			return sp>0 ? s.substring(0, sp) : s;
		}
		return null;
	}

	private static String kindWord(String kind){
		switch(kind){
		case "global": return International.t("global");
		case "parameter": return International.t("parameter");
		default: return International.t("variable");
		}
	}

	/** Any value: variables, the script's and stack's functions, the reference's functions and constants */
	private static void expressionItems(Ctx ctx, List<Item> items, Set<String> seen){
		for(Map.Entry<String,String> v : ctx.variables().entrySet())
			if(seen.add("v:"+v.getKey().toLowerCase(Locale.ROOT))) items.add(new Item(v.getKey(), v.getKey(), kindWord(v.getValue()), KIND_VARIABLE, false, false));
		if(seen.add("v:it")) items.add(new Item("it", "it", kindWord("variable"), KIND_VARIABLE, false, false));
		for(HandlerInfo h : ctx.handlers()){
			if(!h.function) continue;
			String ins = h.name+"("+placeholders(h.params)+")";
			if(seen.add("f:"+h.name.toLowerCase(Locale.ROOT))) items.add(new Item(h.name+"("+h.params+")", ins, whereOf(h), KIND_FUNCTION, !h.params.isEmpty(), false));
		}
		for(String x : ctx.scope.externals(true)) if(seen.add("f:"+x.toLowerCase(Locale.ROOT))) items.add(new Item(x+"()", x+"()", "XFCN", KIND_FUNCTION, false, false));
		for(HyperTalkReference.Entry e : HyperTalkReference.entries()){
			String cat = e.cats.get(0);
			if(!(cat.equals("func") || cat.equals("const") || cat.equals("chunk") || cat.equals("coll") || cat.equals("bin"))) continue;
			if(cat.equals("chunk") && (e.key.equals("put chunk") || e.key.equals("itemDelimiter"))) continue;
			if(cat.equals("const")){
				for(Form f : forms(e)) for(Node n : f.nodes) if(n.isLiteral()) for(String a : n.alts)
					if(seen.add("c:"+a.toLowerCase(Locale.ROOT))) items.add(new Item(a, a, e.description(), KIND_CONSTANT, false, false));
				continue;
			}
			String t = e.template();
			if(t.indexOf('\n')>=0 || t.startsWith("put ") || t.startsWith("set ") || t.startsWith("get ")) continue;
			if(seen.add("t:"+t.toLowerCase(Locale.ROOT))) items.add(new Item(t, t, e.description(), KIND_FUNCTION, t.indexOf('<')>=0, false));
		}
	}

	//---- argument hints of calls

	/** Inside name(…): the function's syntax with the argument being typed marked */
	private static Hint callHint(Ctx ctx, List<Token> toks){
		int depth = 0;
		int commas = 0;
		for(int i=toks.size()-1; i>=0; i--){
			Token t = toks.get(i);
			if(t.text.equals(")")) depth++;
			else if(t.text.equals(",") && depth==0) commas++;
			else if(t.text.equals("(")){
				if(depth>0){ depth--; continue; }
				if(i==0 || toks.get(i-1).type!=WORD) return null;
				String fn = toks.get(i-1).text;
				HandlerInfo h = ctx.handler(fn, true);
				if(h!=null) return paramHint(h.name+"(", h.params, ")", commas, whereOf(h));
				Form f = callForms.get(fn.toLowerCase(Locale.ROOT));
				if(f==null) return null;
				List<Node> args = new ArrayList<Node>();
				collectPlaceholders(f.nodes, args);
				if(args.isEmpty()) return new Hint(f.shown, -1, -1, f.entry.description());
				Node a = args.get(Math.min(commas, args.size()-1));
				if(commas>=args.size() && !f.shown.contains("…")) return new Hint(f.shown, -1, -1, f.entry.description());
				return new Hint(f.shown, a.start, a.end, f.entry.description());
			}
		}
		return null;
	}

	private static void collectPlaceholders(List<Node> nodes, List<Node> out){
		for(Node n : nodes){
			if(n.isPlaceholder()) out.add(n);
			else if(n.isOptional()) collectPlaceholders(n.sub, out);
		}
	}

	/** "myCmd 1, |": a command handler of the script or the stack, its parameters with the current one marked */
	private static Hint commandHint(Ctx ctx, List<Token> toks){
		Token first = toks.get(0);
		if(first.type!=WORD || commandWords.contains(canon(first.text))) return null;
		HandlerInfo h = ctx.handler(first.text, false);
		if(h==null) return null;
		int commas = 0, depth = 0;
		for(int i=1; i<toks.size(); i++){
			String s = toks.get(i).text;
			if(s.equals("(")) depth++;
			else if(s.equals(")")) depth = Math.max(0, depth-1);
			else if(s.equals(",") && depth==0) commas++;
		}
		return paramHint(h.name+" ", h.params, "", commas, whereOf(h));
	}

	private static Hint paramHint(String head, String params, String tail, int index, String detail){
		String[] p = params.isBlank() ? new String[0] : params.split("\\s*,\\s*");
		StringBuilder b = new StringBuilder(head.strip());
		if(head.endsWith("(")) {} else if(p.length>0) b.append(' ');
		int start = -1, end = -1;
		for(int i=0; i<p.length; i++){
			if(i>0) b.append(", ");
			if(i==index){ start = b.length(); }
			b.append(p[i]);
			if(i==index) end = b.length();
		}
		b.append(tail);
		return new Hint(b.toString(), start, end, detail);
	}

	//---------------------------------------------------------------- filtering

	/** Items whose text starts with the prefix (or whose words do), then containing it; the order of kinds kept */
	static List<Item> filterSort(List<Item> items, String prefix){
		String p = prefix==null ? "" : prefix.toLowerCase(Locale.ROOT);
		List<Item> starts = new ArrayList<Item>(), words = new ArrayList<Item>(), contains = new ArrayList<Item>();
		Set<String> seen = new HashSet<String>();
		for(Item it : items){
			if(!seen.add(it.insert.toLowerCase(Locale.ROOT))) continue;
			String l = it.label.toLowerCase(Locale.ROOT);
			String key = l.startsWith("\"") ? l.substring(1) : l;
			if(p.isEmpty() || key.startsWith(p) || canon(firstWord(key)).equals(canon(p))) starts.add(it);
			else if(p.length()>=2 && wordStarts(key, p)) words.add(it);
			else if(p.length()>=3 && key.contains(p)) contains.add(it);
		}
		List<Item> out = new ArrayList<Item>();
		addPreferredFirst(out, starts, p);
		addPreferredFirst(out, words, p);
		addPreferredFirst(out, contains, p);
		if(out.size()>400) return new ArrayList<Item>(out.subList(0, 400));
		return out;
	}

	private static void addPreferredFirst(List<Item> out, List<Item> list, String p){
		//an exact match first, then the preferred ones, then the rest in order
		for(Item it : list) if(!p.isEmpty() && it.label.equalsIgnoreCase(p)) out.add(it);
		for(Item it : list) if(it.preferred && !out.contains(it)) out.add(it);
		for(Item it : list) if(!out.contains(it)) out.add(it);
	}

	private static String firstWord(String s){
		int i = 0;
		while(i<s.length() && isWordChar(s.charAt(i))) i++;
		return s.substring(0, i);
	}

	/** camelCase and spaced words: "Loc" finds "mouseLoc", "fi" finds "answer file" */
	private static boolean wordStarts(String lower, String p){
		for(int i=1; i<lower.length(); i++){
			char c = lower.charAt(i-1);
			if((c==' ' || c=='(' || c=='"') && lower.startsWith(p, i)) return true;
		}
		return false;
	}

	/** For tests and the popup: every parsed form (the reference read once) */
	static List<Form> allForms(){ load(); return allForms; }

	static Map<String,Form> callForms(){ load(); return callForms; }

	/** For the scope's object lists: how a part is referred to ("card button &quot;OK&quot;") */
	static String quoteName(String kindWords, String name, int id){
		if(name==null || name.isEmpty() || name.indexOf('"')>=0) return kindWords+" id "+id;
		return kindWords+" \""+name+"\"";
	}
}
