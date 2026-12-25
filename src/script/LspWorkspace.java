import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the language server knows around one script file: the other script files of the workspace (their handlers) and,
 * for a stack's script folder (ScriptFolder writes it), its hzscripts.json — the stack's cards, backgrounds and parts,
 * which object each file is the script of, the XCMDs and the handlers of Home and the stacks in use. The open editors'
 * text wins over the files on disk.
 */
final class LspWorkspace {
	static final String MANIFEST = "hzscripts.json";
	/** the manifest in a stack in the text form for git (ScriptFolder): hidden, as it is not part of the stack */
	static final String HIDDEN_MANIFEST = ".hzscripts.json";
	/** script file name endings the server reads from disk */
	static final String[] SCRIPT_EXTENSIONS = { ".hts", ".hypertalk" };
	private static final int MAX_FILES = 20000;

	final List<Path> roots = new ArrayList<Path>();
	/** the handler lines of every script file found: path → its text's handlers */
	private final Map<Path,FileInfo> files = new LinkedHashMap<Path,FileInfo>();
	/** text of the documents open in the editor (wins over the file) */
	private final Map<Path,String> open = new HashMap<Path,String>();
	private final Map<Path,Manifest> manifests = new HashMap<Path,Manifest>();

	static final class Handler {
		final String name;
		final boolean function;
		final String params;
		final int line, column, endLine;
		Handler(String name, boolean function, String params, int line, int column, int endLine){
			this.name = name; this.function = function; this.params = params; this.line = line; this.column = column; this.endLine = endLine;
		}
	}

	private static final class FileInfo {
		final long modified;
		final List<Handler> handlers;
		FileInfo(long modified, List<Handler> handlers){ this.modified = modified; this.handlers = handlers; }
	}

	static boolean isScriptFile(Path p){
		String n = p.getFileName()==null ? "" : p.getFileName().toString().toLowerCase(Locale.ROOT);
		for(String e : SCRIPT_EXTENSIONS) if(n.endsWith(e)) return true;
		return false;
	}

	//---------------------------------------------------------------- files

	void addRoot(Path root){
		if(root==null || !Files.isDirectory(root)) return;
		root = root.toAbsolutePath().normalize();
		if(roots.contains(root)) return;
		roots.add(root);
		scan(root);
	}

	private void scan(Path root){
		try{
			Files.walkFileTree(root, new SimpleFileVisitor<Path>(){
				@Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a){
					String n = dir.getFileName()==null ? "" : dir.getFileName().toString();
					if(!dir.equals(root) && (n.startsWith(".") || n.equals("node_modules") || n.equals("build"))) return FileVisitResult.SKIP_SUBTREE;
					return files.size()>=MAX_FILES ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
				}
				@Override public FileVisitResult visitFile(Path f, BasicFileAttributes a){
					if(isScriptFile(f)) refresh(f.toAbsolutePath().normalize());
					return FileVisitResult.CONTINUE;
				}
				@Override public FileVisitResult visitFileFailed(Path f, IOException e){ return FileVisitResult.CONTINUE; }
			});
		}catch(IOException e){
			//an unreadable folder: what was found so far
		}
	}

	/** Reads (again) a file's handlers; a file that went away is forgotten */
	void refresh(Path f){
		f = f.toAbsolutePath().normalize();
		if(f.getFileName()!=null && (f.getFileName().toString().equals(MANIFEST) || f.getFileName().toString().equals(HIDDEN_MANIFEST))){ manifests.clear(); return; }
		if(!isScriptFile(f)) return;
		try{
			if(!Files.isRegularFile(f)){ files.remove(f); return; }
			long m = Files.getLastModifiedTime(f).toMillis();
			FileInfo old = files.get(f);
			if(old!=null && old.modified==m) return;
			files.put(f, new FileInfo(m, handlers(read(f))));
		}catch(IOException e){
			files.remove(f);
		}
	}

	void opened(Path f, String text){
		f = f.toAbsolutePath().normalize();
		open.put(f, text);
		files.put(f, new FileInfo(-1, handlers(text)));
	}

	void closed(Path f){
		f = f.toAbsolutePath().normalize();
		open.remove(f);
		files.remove(f);
		refresh(f);
	}

	static String read(Path f) throws IOException {
		return normalize(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
	}

	static String normalize(String text){
		if(text.startsWith("\uFEFF")) text = text.substring(1);
		return text.indexOf('\r')<0 ? text : text.replace("\r\n", "\n").replace('\r', '\n');
	}

	String text(Path f){
		f = f.toAbsolutePath().normalize();
		String t = open.get(f);
		if(t!=null) return t;
		try{ return read(f); }catch(IOException e){ return null; }
	}

	/** The lines of a script file, as it is being edited (none when it cannot be read) */
	private List<String> linesOf(Path f){
		String t = text(f);
		return t==null ? new ArrayList<String>() : java.util.Arrays.asList(t.split("\n", -1));
	}

	/** The files known, in the order found */
	List<Path> files(){ return new ArrayList<Path>(files.keySet()); }

	List<Handler> handlersOf(Path f){
		FileInfo fi = files.get(f.toAbsolutePath().normalize());
		return fi==null ? List.of() : fi.handlers;
	}

	/** The on/function handlers of a script with the line of their end */
	static List<Handler> handlers(String text){
		List<Handler> list = new ArrayList<Handler>();
		String[] lines = text.split("\n", -1);
		for(int i=0; i<lines.length; i++){
			String[] w = TTalk.handlerKeywords(words(lines[i]));
			if(w.length<2 || !(w[0].equals("on") || w[0].equals("function"))) continue;
			String raw = lines[i];
			int col = raw.toLowerCase(Locale.ROOT).indexOf(w[1]);
			ScriptCompletion.HandlerInfo info = ScriptCompletion.handlerLine(raw.substring(Math.max(0, Math.min(raw.length(), indexOfWord(raw, w[0])))), "");
			String name = info!=null ? info.name : raw.substring(Math.max(0, col), Math.max(0, col)+w[1].length());
			String params = info!=null ? info.params : "";
			int end = lines.length-1;
			for(int j=i+1; j<lines.length; j++){
				String[] e = words(lines[j]);
				if(e.length>=2 && e[0].equals("end") && e[1].equals(w[1])){ end = j; break; }
				String[] h = TTalk.handlerKeywords(e);
				if(h.length>=1 && (h[0].equals("on") || h[0].equals("function"))){ end = j-1; break; }
			}
			list.add(new Handler(name, w[0].equals("function"), params, i, Math.max(0, col), end));
		}
		return list;
	}

	private static int indexOfWord(String line, String word){
		int i = line.toLowerCase(Locale.ROOT).indexOf(word);
		return i<0 ? 0 : i;
	}

	/** A line's words in lower case without the comment ("on mouseUp -- x" → on, mouseup) */
	static String[] words(String line){
		int c = commentStart(line);
		String s = (c>=0 ? line.substring(0, c) : line).strip().toLowerCase(Locale.ROOT);
		return s.isEmpty() ? new String[0] : s.split("[ \\t\u3000,]+");
	}

	/** Where "--" starts a comment outside strings, or -1 */
	static int commentStart(String line){
		boolean q = false;
		for(int i=0; i<line.length(); i++){
			char c = line.charAt(i);
			if(c=='"') q = !q;
			else if(!q && c=='-' && i+1<line.length() && line.charAt(i+1)=='-') return i;
		}
		return -1;
	}

	//---------------------------------------------------------------- the stack's script folder

	/** hzscripts.json: the stack around the files of its folder */
	static final class Manifest {
		final Path folder;
		final long modified;
		final Object json;
		final Map<String,Map<String,Object>> scripts = new HashMap<String,Map<String,Object>>();
		final Map<Long,Map<String,Object>> cards = new LinkedHashMap<Long,Map<String,Object>>();
		final Map<Long,Map<String,Object>> backgrounds = new LinkedHashMap<Long,Map<String,Object>>();
		@SuppressWarnings("unchecked")
		Manifest(Path folder, long modified, Object json){
			this.folder = folder; this.modified = modified; this.json = json;
			for(Object o : LspJson.list(json, "scripts")){
				String f = LspJson.str(o, "file");
				if(f!=null) scripts.put(f.replace('\\', '/'), (Map<String,Object>)o);
			}
			for(Object o : LspJson.list(json, "cards")) cards.put((long)LspJson.num(o, "id", 0), (Map<String,Object>)o);
			for(Object o : LspJson.list(json, "backgrounds")) backgrounds.put((long)LspJson.num(o, "id", 0), (Map<String,Object>)o);
		}
		/** the manifest's entry for a file of the folder */
		Map<String,Object> script(Path f){
			return scripts.get(folder.relativize(f.toAbsolutePath().normalize()).toString().replace('\\', '/'));
		}
		boolean contains(Path f){ return f.toAbsolutePath().normalize().startsWith(folder); }
	}

	/** The hzscripts.json in the file's folder or a folder above it (stopping at the workspace roots), or null */
	Manifest manifestFor(Path f){
		Path dir = f.toAbsolutePath().normalize().getParent();
		while(dir!=null){
			Path m = dir.resolve(MANIFEST);
			if(Files.isRegularFile(m)) return manifest(dir, m);
			m = dir.resolve(HIDDEN_MANIFEST);
			if(Files.isRegularFile(m)) return manifest(dir, m);
			if(roots.contains(dir)) break;
			dir = dir.getParent();
		}
		return null;
	}

	private Manifest manifest(Path dir, Path file){
		try{
			long mod = Files.getLastModifiedTime(file).toMillis();
			Manifest m = manifests.get(dir);
			if(m!=null && m.modified==mod) return m;
			m = new Manifest(dir, mod, LspJson.parse(read(file)));
			manifests.put(dir, m);
			return m;
		}catch(IOException | RuntimeException e){
			return null;
		}
	}

	/** The files whose handlers the given file can reach: the same stack's folder, or every file without one */
	List<Path> neighbours(Path f, Manifest m){
		List<Path> list = new ArrayList<Path>();
		Path self = f.toAbsolutePath().normalize();
		for(Path p : files.keySet()){
			if(p.equals(self)) continue;
			if(m!=null ? m.contains(p) : manifestFor(p)==null) list.add(p);
		}
		return list;
	}

	/**
	 * The names lint checks commands and functions against (ScriptLint.Names), or null when the world around the file is
	 * not known (a lone file: no "unknown command" warnings, as for a script outside a stack in the editor).
	 */
	ScriptLint.Names lintNames(Path f){
		Manifest m = manifestFor(f);
		if(m==null) return null;
		ScriptLint.Names names = new ScriptLint.Names();
		names.oxt = m.json instanceof Map && Boolean.TRUE.equals(((Map<?,?>)m.json).get("oxtOrigin")); //(ScriptFolder writes it)
		for(Path p : neighbours(f, m)) for(Handler h : handlersOf(p)) (h.function ? names.functions : names.commands).add(h.name.toLowerCase(Locale.ROOT));
		Map<String,Object> ext = LspJson.map(m.json, "externals");
		for(Object o : LspJson.list(ext, "commands")) if(o instanceof String) names.commands.add(((String)o).toLowerCase(Locale.ROOT));
		for(Object o : LspJson.list(ext, "functions")) if(o instanceof String) names.functions.add(((String)o).toLowerCase(Locale.ROOT));
		names.dialogues = new HashSet<String>();
		names.startedDialogues = new HashSet<String>();
		for(Path p : neighbours(f, m)){ DialogueLint.names(linesOf(p), names.dialogues); DialogueLint.started(linesOf(p), names.startedDialogues); }
		Map<String,Object> other = LspJson.map(m.json, "otherHandlers");
		for(Object o : LspJson.list(other, "dialogues")) if(o instanceof String) names.dialogues.add(((String)o).toLowerCase(Locale.ROOT)); //(those of the stacks in use)
		for(Object o : LspJson.list(other, "commands")) if(o instanceof String) names.commands.add(((String)o).toLowerCase(Locale.ROOT));
		for(Object o : LspJson.list(other, "functions")) if(o instanceof String) names.functions.add(((String)o).toLowerCase(Locale.ROOT));
		return names;
	}

	/** What the file is the script of, for labels ("card button "OK" of card "Intro"") */
	String label(Path f){
		Manifest m = manifestFor(f);
		Map<String,Object> s = m==null ? null : m.script(f);
		String ref = LspJson.str(s, "ref");
		if(ref!=null) return ref;
		Path base = null;
		for(Path r : roots) if(f.toAbsolutePath().normalize().startsWith(r)){ base = r; break; }
		return base!=null ? base.relativize(f.toAbsolutePath().normalize()).toString() : String.valueOf(f.getFileName());
	}

	//---------------------------------------------------------------- completion scope

	ScriptCompletion.Scope scope(Path f){
		final Manifest m = manifestFor(f);
		final Map<String,Object> entry = m==null ? null : m.script(f);
		final List<Path> others = neighbours(f, m);
		return new ScriptCompletion.Scope(){
			public List<ScriptCompletion.ObjectRef> objects(String kind){
				List<ScriptCompletion.ObjectRef> list = new ArrayList<ScriptCompletion.ObjectRef>();
				if(m==null) return list;
				switch(kind){
				case "card":
					for(Map<String,Object> c : m.cards.values()) list.add(ref(c, "card"));
					break;
				case "background":
					for(Map<String,Object> b : m.backgrounds.values()) list.add(ref(b, "background"));
					break;
				case "dialogue":
					for(Path p : others) for(DialogueScript d : DialogueScript.of(linesOf(p))) list.add(new ScriptCompletion.ObjectRef(d.name, null, label(p)));
					break;
				case "stack":
					list.add(new ScriptCompletion.ObjectRef(String.valueOf(LspJson.str(m.json, "stackName")), "this stack", ""));
					for(Object o : LspJson.list(m.json, "stacksInUse")) if(o instanceof String)
						list.add(new ScriptCompletion.ObjectRef((String)o, ScriptCompletion.quoteName("stack", (String)o, 0), ""));
					break;
				default:
					Map<String,Object> card = card();
					Map<String,Object> bg = card==null ? null : m.backgrounds.get((long)LspJson.num(card, "background", 0));
					boolean onBg = kind.startsWith("bg") || kind.equals("shape");
					boolean onCard = !kind.startsWith("bg");
					if(onCard && card!=null) parts(card, kind, list);
					if(onBg && bg!=null) parts(bg, kind.equals("shape") ? "bgShape" : kind, list);
					break;
				}
				return list;
			}
			private Map<String,Object> card(){
				long id = LspJson.num(entry, "card", 0);
				Map<String,Object> c = id!=0 ? m.cards.get(id) : null;
				if(c==null && !m.cards.isEmpty()) c = m.cards.values().iterator().next();
				return c;
			}
			private void parts(Map<String,Object> owner, String kind, List<ScriptCompletion.ObjectRef> list){
				for(Object p : LspJson.list(owner, "parts")){
					if(!kind.equals(LspJson.str(p, "kind"))) continue;
					String ref = LspJson.str(p, "ref");
					if(ref==null) continue;
					list.add(new ScriptCompletion.ObjectRef(LspJson.str(p, "name"), ref, ""));
				}
			}
			private ScriptCompletion.ObjectRef ref(Map<String,Object> o, String kind){
				String name = LspJson.str(o, "name");
				return new ScriptCompletion.ObjectRef(name, ScriptCompletion.quoteName(kind, name, LspJson.num(o, "id", 0)), "");
			}
			public List<ScriptCompletion.HandlerInfo> handlers(){
				List<ScriptCompletion.HandlerInfo> list = new ArrayList<ScriptCompletion.HandlerInfo>();
				Set<String> seen = new HashSet<String>();
				for(Path p : others){
					String where = label(p);
					for(Handler h : LspWorkspace.this.handlersOf(p))
						if(seen.add((h.function ? "f:" : "c:")+h.name.toLowerCase(Locale.ROOT)))
							list.add(new ScriptCompletion.HandlerInfo(h.name, h.function, h.params, where));
				}
				Map<String,Object> other = m==null ? null : LspJson.map(m.json, "otherHandlers");
				for(String k : new String[]{"commands", "functions"})
					for(Object o : LspJson.list(other, k)) if(o instanceof String && seen.add((k.equals("functions") ? "f:" : "c:")+((String)o).toLowerCase(Locale.ROOT)))
						list.add(new ScriptCompletion.HandlerInfo((String)o, k.equals("functions"), "", "Home / stacks in use"));
				return list;
			}
			public List<ScriptCompletion.ObjectRef> handlersOf(String message){
				List<ScriptCompletion.ObjectRef> list = new ArrayList<ScriptCompletion.ObjectRef>();
				if(message==null) return list;
				for(Path p : others) for(Handler h : LspWorkspace.this.handlersOf(p)){
					if(h.function || !h.name.equalsIgnoreCase(message)) continue;
					Map<String,Object> s = m==null ? null : m.script(p);
					String ref = LspJson.str(s, "ref");
					if(ref!=null) list.add(new ScriptCompletion.ObjectRef(LspJson.str(s, "name"), ref, label(p)));
					break;
				}
				return list;
			}
			public List<String> externals(boolean functions){
				List<String> list = new ArrayList<String>();
				Map<String,Object> ext = m==null ? null : LspJson.map(m.json, "externals");
				for(Object o : LspJson.list(ext, functions ? "functions" : "commands")) if(o instanceof String) list.add((String)o);
				return list;
			}
		};
	}
}
