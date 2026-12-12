import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HyperTalk for other editors (VS Code and anything else that speaks the Language Server Protocol): the Script
 * Editor's own checks (ScriptEditor.analyzeScript + ScriptLint), completion and argument hints (ScriptCompletion), the
 * reference (HyperTalkReference) on hover, HyperCard's indentation as formatting, and the handlers of the workspace's
 * script files for outline, go to definition and references. JSON-RPC over stdin/stdout:
 * {@code java -cp HyperZebra.jar HyperTalkLanguageServer}. A stack's script folder (ScriptFolder, hzscripts.json) adds
 * the stack's objects, XCMDs and the handlers of Home and the stacks in use, as the editor has them.
 */
public final class HyperTalkLanguageServer {
	static final String VERSION = "1";

	private final InputStream in;
	private final OutputStream out;
	final LspWorkspace workspace = new LspWorkspace();
	/** uri → text of the open documents */
	private final Map<String,String> docs = new LinkedHashMap<String,String>();
	/** the messages sent when there is no output stream (tests) */
	final List<Map<String,Object>> sent = new ArrayList<Map<String,Object>>();
	boolean shutdown;
	private boolean snippets = true;

	HyperTalkLanguageServer(InputStream in, OutputStream out){
		this.in = in;
		this.out = out;
	}

	public static void main(String[] args) throws IOException {
		System.setProperty("java.awt.headless", "true");
		String language = null;
		for(int i=0; i<args.length; i++) if(args[i].equals("--language") && i+1<args.length) language = args[++i];
		if(args.length>0 && (args[0].equals("--version") || args[0].equals("-v"))){ System.out.println("HyperZebraTalk language server "+VERSION); return; }
		//stdout carries the protocol: anything the program prints goes to stderr
		PrintStream protocol = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), false, StandardCharsets.UTF_8);
		System.setOut(System.err);
		useLanguage(language);
		new HyperTalkLanguageServer(new BufferedInputStream(System.in), protocol).run();
		System.exit(0);
	}

	/** The language of the messages and explanations (a BCP 47 tag; null: the system's) */
	static void useLanguage(String tag){
		String t = tag;
		if(t==null || t.isBlank()) t = Locale.getDefault().toLanguageTag();
		final String lang = t;
		UiHost.set(new UiHost(){
			@Override String startLanguage(){ return lang; }
			@Override String cardWindowLanguage(){ return lang; }
		});
	}

	//---------------------------------------------------------------- the protocol

	void run() throws IOException {
		while(true){
			String body = readMessage();
			if(body==null) return;
			Object msg;
			try{ msg = LspJson.parse(body); }
			catch(RuntimeException e){ error(null, -32700, "Parse error"); continue; }
			Object id = msg instanceof Map ? ((Map<?,?>)msg).get("id") : null;
			String method = LspJson.str(msg, "method");
			if(method==null) continue; //a response to something we never ask
			Object params = msg instanceof Map ? ((Map<?,?>)msg).get("params") : null;
			if(method.equals("exit")) return;
			try{
				Object result = handle(method, params);
				if(id!=null){
					if(result==NO_METHOD) error(id, -32601, "Method not found: "+method);
					else respond(id, result==NONE ? null : result);
				}
			}catch(RuntimeException e){
				e.printStackTrace();
				if(id!=null) error(id, -32603, String.valueOf(e));
			}
		}
	}

	private static final Object NONE = new Object(), NO_METHOD = new Object();

	private String readMessage() throws IOException {
		int length = -1;
		StringBuilder line = new StringBuilder();
		while(true){
			int c = in.read();
			if(c<0) return null;
			if(c=='\n'){
				String h = line.toString().strip();
				line.setLength(0);
				if(h.isEmpty()){
					if(length<0) continue;
					break;
				}
				int colon = h.indexOf(':');
				if(colon>0 && h.substring(0, colon).equalsIgnoreCase("Content-Length")) length = Integer.parseInt(h.substring(colon+1).strip());
			}
			else line.append((char)c);
		}
		byte[] b = in.readNBytes(length);
		if(b.length<length) return null;
		return new String(b, StandardCharsets.UTF_8);
	}

	private synchronized void send(Map<String,Object> msg){
		msg.put("jsonrpc", "2.0");
		if(out==null){ sent.add(msg); return; } //in-process (tests)
		byte[] body = LspJson.write(msg).getBytes(StandardCharsets.UTF_8);
		try{
			ByteArrayOutputStream b = new ByteArrayOutputStream(body.length+32);
			b.write(("Content-Length: "+body.length+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
			b.write(body);
			out.write(b.toByteArray());
			out.flush();
		}catch(IOException e){
			throw new IllegalStateException(e);
		}
	}

	private void respond(Object id, Object result){
		Map<String,Object> m = new LinkedHashMap<String,Object>();
		m.put("id", id);
		m.put("result", result);
		send(m);
	}

	private void error(Object id, int code, String message){
		Map<String,Object> m = new LinkedHashMap<String,Object>();
		m.put("id", id);
		m.put("error", LspJson.obj("code", code, "message", message));
		send(m);
	}

	private void notify(String method, Object params){
		Map<String,Object> m = new LinkedHashMap<String,Object>();
		m.put("method", method);
		m.put("params", params);
		send(m);
	}

	Object handle(String method, Object params){
		switch(method){
		case "initialize": return initialize(params);
		case "initialized": return NONE;
		case "shutdown": shutdown = true; return NONE;
		case "textDocument/didOpen": {
			Map<String,Object> td = LspJson.map(params, "textDocument");
			opened(LspJson.str(td, "uri"), LspJson.str(td, "text"));
			return NONE;
		}
		case "textDocument/didChange": {
			String uri = LspJson.str(LspJson.map(params, "textDocument"), "uri");
			List<Object> changes = LspJson.list(params, "contentChanges");
			String text = docs.get(uri);
			for(Object c : changes){
				String t = LspJson.str(c, "text");
				Map<String,Object> range = LspJson.map(c, "range");
				if(range==null || text==null) text = t;
				else{
					int s = offset(text, LspJson.map(range, "start")), e = offset(text, LspJson.map(range, "end"));
					text = text.substring(0, s)+t+text.substring(Math.max(s, e));
				}
			}
			opened(uri, text);
			return NONE;
		}
		case "textDocument/didClose": {
			String uri = LspJson.str(LspJson.map(params, "textDocument"), "uri");
			docs.remove(uri);
			Path p = path(uri);
			if(p!=null) workspace.closed(p);
			notify("textDocument/publishDiagnostics", LspJson.obj("uri", uri, "diagnostics", List.of()));
			return NONE;
		}
		case "textDocument/didSave": return NONE;
		case "workspace/didChangeWatchedFiles": {
			for(Object c : LspJson.list(params, "changes")){
				Path p = path(LspJson.str(c, "uri"));
				if(p!=null && !docs.containsKey(LspJson.str(c, "uri"))) workspace.refresh(p);
			}
			for(String uri : new ArrayList<String>(docs.keySet())) publishDiagnostics(uri);
			return NONE;
		}
		case "workspace/didChangeConfiguration": return NONE;
		case "textDocument/completion": return completion(params);
		case "completionItem/resolve": return params;
		case "textDocument/signatureHelp": return signatureHelp(params);
		case "textDocument/hover": return hover(params);
		case "textDocument/documentSymbol": return documentSymbols(params);
		case "workspace/symbol": return workspaceSymbols(params);
		case "textDocument/definition": return definition(params);
		case "textDocument/references": return references(params);
		case "textDocument/formatting": return formatting(params);
		case "$/cancelRequest": case "$/setTrace": return NONE;
		default:
			return method.startsWith("$/") ? NONE : NO_METHOD;
		}
	}

	private Object initialize(Object params){
		List<Object> folders = LspJson.list(params, "workspaceFolders");
		for(Object f : folders){ Path p = path(LspJson.str(f, "uri")); if(p!=null) workspace.addRoot(p); }
		if(folders.isEmpty()){
			Path p = path(LspJson.str(params, "rootUri"));
			if(p==null && LspJson.str(params, "rootPath")!=null) p = Paths.get(LspJson.str(params, "rootPath"));
			if(p!=null) workspace.addRoot(p);
		}
		Map<String,Object> options = LspJson.map(params, "initializationOptions");
		String lang = LspJson.str(options, "language");
		if(lang==null || lang.isBlank()) lang = LspJson.str(params, "locale");
		if(lang!=null && !lang.isBlank()) useLanguage(lang);
		Object snip = LspJson.map(LspJson.map(LspJson.map(LspJson.map(params, "capabilities"), "textDocument"), "completion"), "completionItem");
		snippets = snip==null || Boolean.TRUE.equals(((Map<?,?>)snip).get("snippetSupport"));

		Map<String,Object> caps = new LinkedHashMap<String,Object>();
		caps.put("textDocumentSync", LspJson.obj("openClose", true, "change", 1, "save", false));
		caps.put("completionProvider", LspJson.obj("triggerCharacters", List.of("\""), "resolveProvider", false));
		caps.put("signatureHelpProvider", LspJson.obj("triggerCharacters", List.of("(", ",", " "), "retriggerCharacters", List.of(",")));
		caps.put("hoverProvider", true);
		caps.put("documentSymbolProvider", true);
		caps.put("workspaceSymbolProvider", true);
		caps.put("definitionProvider", true);
		caps.put("referencesProvider", true);
		caps.put("documentFormattingProvider", true);
		return LspJson.obj("capabilities", caps, "serverInfo", LspJson.obj("name", "HyperZebraTalk", "version", VERSION));
	}

	//---------------------------------------------------------------- documents

	static Path path(String uri){
		if(uri==null || !uri.startsWith("file:")) return null;
		//some clients leave spaces and other characters unescaped ("file:///a/Quiz Scripts/x.hts")
		try{ return Paths.get(new URI(uri.replace(" ", "%20").replace("[", "%5B").replace("]", "%5D"))).toAbsolutePath().normalize(); }
		catch(Exception e){ return null; }
	}

	private void opened(String uri, String text){
		if(uri==null) return;
		text = LspWorkspace.normalize(text==null ? "" : text);
		docs.put(uri, text);
		Path p = path(uri);
		if(p!=null) workspace.opened(p, text);
		publishDiagnostics(uri);
	}

	private String text(Object params){
		String uri = LspJson.str(LspJson.map(params, "textDocument"), "uri");
		String t = uri==null ? null : docs.get(uri);
		if(t==null && uri!=null){ Path p = path(uri); if(p!=null) t = workspace.text(p); }
		return t==null ? "" : t;
	}

	private static String uri(Object params){ return LspJson.str(LspJson.map(params, "textDocument"), "uri"); }

	/** A position (line, UTF-16 character) as an index into the text */
	static int offset(String text, Map<String,Object> pos){
		int line = LspJson.num(pos, "line", 0), ch = LspJson.num(pos, "character", 0);
		int i = 0;
		for(int l=0; l<line; l++){
			int n = text.indexOf('\n', i);
			if(n<0) return text.length();
			i = n+1;
		}
		int end = text.indexOf('\n', i);
		if(end<0) end = text.length();
		return Math.min(i+Math.max(0, ch), end);
	}

	static Map<String,Object> position(String text, int offset){
		int line = 0, start = 0;
		offset = Math.max(0, Math.min(offset, text.length()));
		for(int i=0; i<offset; i++) if(text.charAt(i)=='\n'){ line++; start = i+1; }
		return LspJson.obj("line", line, "character", offset-start);
	}

	static Map<String,Object> range(int line1, int ch1, int line2, int ch2){
		return LspJson.obj("start", LspJson.obj("line", line1, "character", ch1), "end", LspJson.obj("line", line2, "character", ch2));
	}

	//---------------------------------------------------------------- diagnostics

	private void publishDiagnostics(String uri){
		String text = docs.get(uri);
		if(text==null) return;
		Path p = path(uri);
		notify("textDocument/publishDiagnostics", LspJson.obj("uri", uri, "diagnostics", diagnostics(text, p==null ? null : workspace.lintNames(p))));
	}

	static List<Object> diagnostics(String text, ScriptLint.Names names){
		List<Object> list = new ArrayList<Object>();
		String[] lines = text.split("\n", -1);
		for(ScriptArea.ScriptDiagnostic d : ScriptArea.analyzeScript(text, names)){
			int line = Math.max(0, Math.min(d.line, lines.length-1));
			String l = lines[line];
			int start = 0;
			while(start<l.length() && Character.isWhitespace(l.charAt(start))) start++;
			int end = LspWorkspace.commentStart(l);
			if(end<0) end = l.length();
			while(end>start && Character.isWhitespace(l.charAt(end-1))) end--;
			if(end<=start){ start = 0; end = l.length(); }
			//a warning about a name (an unknown command, a second handler): just that word
			if(d.warning && d.args!=null && d.args.length>0 && d.args[0] instanceof String){
				int[] w = findWord(l, (String)d.args[0], start, end);
				if(w!=null){ start = w[0]; end = w[1]; }
			}
			list.add(LspJson.obj("range", range(line, start, line, end), "severity", d.warning ? 2 : 1,
					"source", "HyperZebraTalk", "message", d.messageWithFix()));
		}
		return list;
	}

	/** The word as a whole word in line[from, to), case not counted, or null */
	static int[] findWord(String line, String word, int from, int to){
		if(word.isEmpty()) return null;
		String l = line.toLowerCase(Locale.ROOT), w = word.toLowerCase(Locale.ROOT);
		for(int i = l.indexOf(w, from); i>=0 && i+w.length()<=to; i = l.indexOf(w, i+1)){
			boolean before = i==0 || !ScriptCompletion.isWordChar(l.charAt(i-1));
			boolean after = i+w.length()>=l.length() || !ScriptCompletion.isWordChar(l.charAt(i+w.length()));
			if(before && after) return new int[]{ i, i+w.length() };
		}
		return null;
	}

	//---------------------------------------------------------------- completion and hints

	private Object completion(Object params){
		String text = text(params);
		int caret = offset(text, LspJson.map(params, "position"));
		Path p = path(uri(params));
		ScriptCompletion.Result r = ScriptCompletion.complete(text, caret, p==null ? ScriptCompletion.NO_SCOPE : workspace.scope(p));
		List<Object> items = new ArrayList<Object>();
		Map<String,Object> range = LspJson.obj("start", position(text, r.replaceStart), "end", position(text, r.replaceEnd));
		int n = 0;
		for(ScriptCompletion.Item it : r.items){
			Map<String,Object> m = new LinkedHashMap<String,Object>();
			m.put("label", it.label);
			m.put("kind", completionKind(it.kind));
			if(!it.detail.isEmpty()) m.put("detail", it.detail);
			m.put("sortText", String.format("%05d", n++));
			m.put("filterText", r.prefix.isEmpty() ? it.label : it.insert);
			boolean snippet = snippets && (it.template || it.insert.contains("\n\nend "));
			m.put("textEdit", LspJson.obj("range", range, "newText", snippet ? snippet(it.insert) : it.insert));
			m.put("insertTextFormat", snippet ? 2 : 1);
			if(it.preferred) m.put("preselect", true);
			items.add(m);
		}
		return LspJson.obj("isIncomplete", true, "items", items);
	}

	/** CompletionItemKind for the editor's kinds */
	private static int completionKind(int kind){
		switch(kind){
		case ScriptCompletion.KIND_VARIABLE: return 6;
		case ScriptCompletion.KIND_SYNTAX: return 14; //keyword
		case ScriptCompletion.KIND_PROPERTY: return 10;
		case ScriptCompletion.KIND_HANDLER: return 3;
		case ScriptCompletion.KIND_OBJECT: return 7; //class: an object
		case ScriptCompletion.KIND_COMMAND: return 2; //method
		case ScriptCompletion.KIND_FUNCTION: return 3;
		case ScriptCompletion.KIND_CONSTANT: return 21;
		case ScriptCompletion.KIND_MESSAGE: return 23; //event
		case ScriptCompletion.KIND_NAME: return 18; //reference
		default: return 1;
		}
	}

	private static final Pattern PLACEHOLDER = Pattern.compile("<[^<>\\s][^<>]*>");

	/** An inserted text as a snippet: placeholders as tab stops, a handler's empty line as the final caret */
	static String snippet(String insert){
		StringBuilder b = new StringBuilder();
		Matcher m = PLACEHOLDER.matcher(insert);
		int last = 0, n = 1;
		while(m.find()){
			if(HyperTalkReference.isTag(insert, m.start(), m.end())) continue;
			b.append(escapeSnippet(insert.substring(last, m.start())));
			b.append("${").append(n++).append(':').append(escapeSnippet(insert.substring(m.start()+1, m.end()-1)).replace("}", "\\}")).append('}');
			last = m.end();
		}
		b.append(escapeSnippet(insert.substring(last)));
		String s = b.toString();
		int blank = s.indexOf("\n\nend ");
		if(blank>=0) s = s.substring(0, blank)+"\n  $0\nend "+s.substring(blank+"\n\nend ".length());
		return s;
	}

	private static String escapeSnippet(String s){
		return s.replace("\\", "\\\\").replace("$", "\\$").replace("}", "\\}");
	}

	private Object signatureHelp(Object params){
		String text = text(params);
		int caret = offset(text, LspJson.map(params, "position"));
		Path p = path(uri(params));
		ScriptCompletion.Result r = ScriptCompletion.complete(text, caret, p==null ? ScriptCompletion.NO_SCOPE : workspace.scope(p));
		ScriptCompletion.Hint h = r.hint;
		if(h==null) return null;
		Map<String,Object> sig = new LinkedHashMap<String,Object>();
		sig.put("label", h.text);
		if(!h.detail.isEmpty()) sig.put("documentation", h.detail);
		if(h.start>=0 && h.end>h.start && h.end<=h.text.length()) sig.put("parameters", List.of(LspJson.obj("label", List.of(h.start, h.end))));
		else sig.put("parameters", List.of());
		return LspJson.obj("signatures", List.of(sig), "activeSignature", 0, "activeParameter", 0);
	}

	//---------------------------------------------------------------- hover: the reference

	/** The word at an offset as {start, end}, or null */
	static int[] wordAt(String text, int offset){
		int s = Math.max(0, Math.min(offset, text.length())), e = s;
		while(s>0 && ScriptCompletion.isWordChar(text.charAt(s-1))) s--;
		while(e<text.length() && ScriptCompletion.isWordChar(text.charAt(e))) e++;
		return e>s ? new int[]{ s, e } : null;
	}

	private Object hover(Object params){
		String text = text(params);
		int caret = offset(text, LspJson.map(params, "position"));
		int[] w = wordAt(text, caret);
		if(w==null) return null;
		String word = text.substring(w[0], w[1]);
		String md = hoverText(word, text, path(uri(params)));
		if(md==null) return null;
		return LspJson.obj("contents", LspJson.obj("kind", "markdown", "value", md),
				"range", LspJson.obj("start", position(text, w[0]), "end", position(text, w[1])));
	}

	String hoverText(String word, String text, Path file){
		StringBuilder b = new StringBuilder();
		//a handler of the script or of the stack
		for(LspWorkspace.Handler h : LspWorkspace.handlers(text)) if(h.name.equalsIgnoreCase(word)){
			b.append("```hypertalk\n").append(h.function ? "function " : "on ").append(h.name).append(h.params.isEmpty() ? "" : " "+h.params).append("\n```\n");
			b.append(International.t("this script")).append("\n\n");
			break;
		}
		if(b.length()==0 && file!=null){
			LspWorkspace.Manifest m = workspace.manifestFor(file);
			outer:
			for(Path p : workspace.neighbours(file, m)) for(LspWorkspace.Handler h : workspace.handlersOf(p)) if(h.name.equalsIgnoreCase(word)){
				b.append("```hypertalk\n").append(h.function ? "function " : "on ").append(h.name).append(h.params.isEmpty() ? "" : " "+h.params).append("\n```\n");
				b.append(workspace.label(p)).append("\n\n");
				break outer;
			}
		}
		List<HyperTalkReference.Entry> found = referenceEntries(word);
		for(HyperTalkReference.Entry e : found){
			if(b.length()>0) b.append("---\n\n");
			b.append("```hypertalk\n").append(e.display().replace("  ·  ", "\n")).append("\n```\n");
			b.append(e.description());
			if(e.oxt) b.append("  \n*HyperZebra · OpenXTalk*");
			else if(e.hz) b.append("  \n*HyperZebra*");
			b.append("\n\n");
		}
		return b.length()==0 ? null : b.toString().strip();
	}

	/** The reference entries named by a word: the key itself, or keys whose first word it is (at most 4) */
	static List<HyperTalkReference.Entry> referenceEntries(String word){
		String w = ScriptCompletion.canon(word.toLowerCase(Locale.ROOT));
		List<HyperTalkReference.Entry> exact = new ArrayList<HyperTalkReference.Entry>(), first = new ArrayList<HyperTalkReference.Entry>();
		for(HyperTalkReference.Entry e : HyperTalkReference.entries()){
			String k = e.key.toLowerCase(Locale.ROOT);
			if(k.equals(w) || k.equals(word.toLowerCase(Locale.ROOT)) || k.equals("the "+w)) exact.add(e);
			else if(k.startsWith(w+" ") || k.startsWith("the "+w+" ")) first.add(e);
		}
		List<HyperTalkReference.Entry> list = new ArrayList<HyperTalkReference.Entry>(exact);
		for(HyperTalkReference.Entry e : first) if(list.size()<4) list.add(e);
		return list.size()>4 ? list.subList(0, 4) : list;
	}

	//---------------------------------------------------------------- symbols, definition, references

	private Object documentSymbols(Object params){
		String text = text(params);
		String[] lines = text.split("\n", -1);
		List<Object> list = new ArrayList<Object>();
		for(LspWorkspace.Handler h : LspWorkspace.handlers(text)){
			int endLine = Math.max(h.line, Math.min(h.endLine, lines.length-1));
			Map<String,Object> m = new LinkedHashMap<String,Object>();
			m.put("name", h.name);
			if(!h.params.isEmpty()) m.put("detail", h.params);
			m.put("kind", h.function ? 12 : 24); //function, event
			m.put("range", range(h.line, 0, endLine, lines[endLine].length()));
			m.put("selectionRange", range(h.line, h.column, h.line, h.column+h.name.length()));
			list.add(m);
		}
		return list;
	}

	private Object workspaceSymbols(Object params){
		String q = String.valueOf(LspJson.str(params, "query")).toLowerCase(Locale.ROOT);
		List<Object> list = new ArrayList<Object>();
		for(Path p : workspace.files()){
			for(LspWorkspace.Handler h : workspace.handlersOf(p)){
				if(!q.isEmpty() && !h.name.toLowerCase(Locale.ROOT).contains(q)) continue;
				list.add(LspJson.obj("name", h.name, "kind", h.function ? 12 : 24, "containerName", workspace.label(p),
						"location", LspJson.obj("uri", p.toUri().toString(), "range", range(h.line, h.column, h.line, h.column+h.name.length()))));
				if(list.size()>=2000) return list;
			}
		}
		return list;
	}

	private Object definition(Object params){
		String text = text(params);
		int[] w = wordAt(text, offset(text, LspJson.map(params, "position")));
		if(w==null) return List.of();
		String word = text.substring(w[0], w[1]);
		String uri = uri(params);
		List<Object> list = new ArrayList<Object>();
		for(LspWorkspace.Handler h : LspWorkspace.handlers(text)) if(h.name.equalsIgnoreCase(word))
			list.add(LspJson.obj("uri", uri, "range", range(h.line, h.column, h.line, h.column+h.name.length())));
		if(!list.isEmpty()) return list;
		Path self = path(uri);
		if(self==null) return list;
		for(Path p : workspace.neighbours(self, workspace.manifestFor(self)))
			for(LspWorkspace.Handler h : workspace.handlersOf(p)) if(h.name.equalsIgnoreCase(word))
				list.add(LspJson.obj("uri", p.toUri().toString(), "range", range(h.line, h.column, h.line, h.column+h.name.length())));
		return list;
	}

	private Object references(Object params){
		String text = text(params);
		int[] w = wordAt(text, offset(text, LspJson.map(params, "position")));
		if(w==null) return List.of();
		String word = text.substring(w[0], w[1]);
		List<Object> list = new ArrayList<Object>();
		Path self = path(uri(params));
		List<Path> where = new ArrayList<Path>();
		if(self!=null){ where.add(self); where.addAll(workspace.neighbours(self, workspace.manifestFor(self))); }
		if(where.isEmpty()) occurrences(uri(params), text, word, list);
		for(Path p : where){
			String t = p.equals(self) ? text : workspace.text(p);
			if(t!=null) occurrences(p.toUri().toString(), t, word, list);
			if(list.size()>=5000) break;
		}
		return list;
	}

	/** Where the word is written in a script outside strings and comments */
	private static void occurrences(String uri, String text, String word, List<Object> list){
		String[] lines = text.split("\n", -1);
		for(int l=0; l<lines.length; l++){
			String line = lines[l];
			int c = LspWorkspace.commentStart(line);
			int end = c<0 ? line.length() : c;
			boolean q = false;
			for(int i=0; i<end; i++){
				char ch = line.charAt(i);
				if(ch=='"'){ q = !q; continue; }
				if(q || !ScriptCompletion.isWordChar(ch) || (i>0 && ScriptCompletion.isWordChar(line.charAt(i-1)))) continue;
				int e = i;
				while(e<end && ScriptCompletion.isWordChar(line.charAt(e))) e++;
				if(line.substring(i, e).equalsIgnoreCase(word)) list.add(LspJson.obj("uri", uri, "range", range(l, i, l, e)));
				i = e-1;
			}
		}
	}

	//---------------------------------------------------------------- formatting: HyperCard's indentation

	private Object formatting(Object params){
		String text = text(params);
		String formatted = ScriptArea.reindent(text);
		if(formatted.equals(text)) return List.of();
		String[] lines = text.split("\n", -1);
		return List.of(LspJson.obj("range", range(0, 0, lines.length-1, lines[lines.length-1].length()), "newText", formatted));
	}

	//---------------------------------------------------------------- for tests

	/** Runs one request in-process (tests): the result as the client would get it */
	Object request(String method, Object params){
		Object r = handle(method, params);
		return r==NONE || r==NO_METHOD ? null : r;
	}

	static Map<String,Object> params(Object... kv){ return LspJson.obj(kv); }
}
