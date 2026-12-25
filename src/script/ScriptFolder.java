import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

/**
 * A stack's scripts as files for another editor (VS Code with the HyperTalk extension, or any editor that speaks the
 * Language Server Protocol: HyperTalkLanguageServer). "&lt;stack&gt; Scripts" beside the stack file holds one .hts file per
 * object with a script and hzscripts.json: which object each file is, the stack's cards, backgrounds and parts, its XCMDs,
 * the handlers of Home and the stacks in use (what the server needs for completion and checks), and how to start the
 * server. While the stack is open the folder is linked: a file saved there comes into its object (as a save, kept in the
 * history); a script saved in the Script Editor is written to its file. A file changed on both sides keeps the stack's
 * text and leaves the file's next to it as .hts.conflict. The link comes back when the stack is opened again.
 * <p>
 * A stack in the text form for git (StackText: a folder with hzstack.txt) has its scripts as .hts files already: that
 * folder itself is linked, always while the stack is open, and no "Scripts" folder is made. A file saved there comes in
 * the same way (also one made for an object that had no script); the stack's own save writes its scripts there
 * (StackBundle), so nothing is written here but the manifest, hidden as .hzscripts.json (kept out of git: .gitignore). A
 * file changed on both sides keeps the stack's text, the file's kept in .hzconflicts/.
 */
final class ScriptFolder {
	static final String EXTENSION = ".hts";
	static final String FORMAT = "hyperzebra-scripts";
	private static final long POLL_MILLIS = 700;

	private static final Map<OStack,ScriptFolder> linked = new WeakHashMap<OStack,ScriptFolder>();
	private static ScheduledExecutorService poller;

	final OStack stack;
	final Path folder;
	/** folder is the stack itself in the text form for git */
	final boolean textForm;
	/** relative file path → its object and the text both sides last agreed on */
	private final Map<String,Link> links = new LinkedHashMap<String,Link>();
	private ScheduledFuture<?> task;
	/** what the last link or check did (for the editor's notice and tests) */
	int imported, written, conflicts;

	private static final class Link {
		final String file;
		final String key;
		OObject object;
		String synced;
		long modified;
		Link(String file, String key, OObject object, String synced){ this.file = file; this.key = key; this.object = object; this.synced = synced; }
	}

	private ScriptFolder(OStack stack, Path folder){
		this.stack = stack;
		this.folder = folder;
		this.textForm = StackBundle.isTextForm(folder.toFile());
	}

	/** Where the manifest is: hzscripts.json, or .hzscripts.json in a text-form stack (not part of the stack) */
	Path manifest(){ return folder.resolve(textForm ? LspWorkspace.HIDDEN_MANIFEST : LspWorkspace.MANIFEST); }

	//---------------------------------------------------------------- where

	/** The stack's file (the .hzb, or a stack folder), as the user sees it */
	static File stackFile(OStack stack){
		File f = stack.file!=null ? stack.file : stack.path==null || stack.path.isEmpty() ? null : new File(stack.path);
		if(f==null) return null;
		f = StackBundle.host(f).getAbsoluteFile();
		if(f.getName().equals("_stack.xml") || f.getName().equals("toc.xml")) f = f.getParentFile();
		return f;
	}

	/** "&lt;stack name&gt; Scripts" beside the stack file; a stack in the text form: its own folder */
	static Path defaultFolder(OStack stack){
		File f = stackFile(stack);
		if(f!=null && StackBundle.isTextForm(f)) return f.toPath();
		if(f==null || f.getParentFile()==null) return null;
		String base = f.getName();
		int dot = base.lastIndexOf('.');
		if(dot>0) base = base.substring(0, dot);
		return f.getParentFile().toPath().resolve(safe(base)+" Scripts");
	}

	static ScriptFolder of(OStack stack){
		synchronized(linked){ return linked.get(stack); }
	}

	//---------------------------------------------------------------- linking

	/**
	 * Links the stack to its scripts folder, writing it the first time: afterwards each side's changes reach the other.
	 * Returns the link (the folder could not be written: IOException).
	 */
	static ScriptFolder link(OStack stack) throws IOException {
		ScriptFolder sf = of(stack);
		if(sf!=null){ sf.sync(); return sf; }
		Path folder = defaultFolder(stack);
		if(folder==null) throw new IOException("The stack has not been saved as a file yet.");
		sf = new ScriptFolder(stack, folder.toAbsolutePath().normalize());
		sf.sync();
		synchronized(linked){ linked.put(stack, sf); }
		sf.start();
		return sf;
	}

	/** A stack was opened: its folder (written before for this stack) is linked again, and what changed while it was closed is brought over */
	static void stackOpened(OStack stack){
		if(stack==null || of(stack)!=null) return;
		try{
			Path folder = defaultFolder(stack);
			if(folder!=null && StackBundle.isTextForm(folder.toFile())){ link(stack); return; } //(its scripts are its files)
			if(folder==null || !Files.isRegularFile(folder.resolve(LspWorkspace.MANIFEST))) return;
			Object json = LspJson.parse(LspWorkspace.read(folder.resolve(LspWorkspace.MANIFEST)));
			File f = stackFile(stack);
			if(!FORMAT.equals(LspJson.str(json, "format")) || f==null || !f.getPath().equals(LspJson.str(json, "stack"))) return;
			link(stack);
		}catch(IOException | RuntimeException e){
			System.err.println("ScriptFolder: "+e);
		}
	}

	static void stackClosed(OStack stack){
		ScriptFolder sf;
		synchronized(linked){ sf = linked.remove(stack); }
		if(sf==null) return;
		sf.stop(); //files saved after this come in when the stack is opened again (stackOpened)
	}

	/** A script was saved in the Script Editor (or taken back from the history): its file gets the text */
	static void scriptSaved(OObject obj){
		OStack stack = ScriptCompletionScope.stackOf(obj);
		ScriptFolder sf = stack==null ? null : of(stack);
		if(sf==null) return;
		try{ sf.sync(); }catch(IOException | RuntimeException e){ System.err.println("ScriptFolder: "+e); }
	}

	private void start(){
		synchronized(ScriptFolder.class){
			if(poller==null){
				poller = Executors.newSingleThreadScheduledExecutor(r -> {
					Thread t = new Thread(r, "Script folder");
					t.setDaemon(true);
					return t;
				});
			}
			task = poller.scheduleWithFixedDelay(() -> {
				try{ if(changedOnDisk()) SwingUtilities.invokeLater(this::check); }
				catch(RuntimeException e){ /* next time */ }
			}, POLL_MILLIS, POLL_MILLIS, TimeUnit.MILLISECONDS);
		}
	}

	void stop(){
		if(task!=null) task.cancel(false);
		task = null;
	}

	/** Whether a linked file's time changed (read off the EDT; the check itself runs on the EDT) */
	private boolean changedOnDisk(){
		List<Link> list;
		synchronized(this){ list = new ArrayList<Link>(links.values()); }
		for(Link l : list){
			long m = modified(folder.resolve(l.file));
			if(m!=l.modified) return true;
		}
		return false;
	}

	private static long modified(Path p){
		try{ return Files.getLastModifiedTime(p).toMillis(); }catch(IOException e){ return -1; }
	}

	/** Brings the files saved since the last look into the stack (EDT) */
	void check(){
		try{ sync(); }
		catch(IOException | RuntimeException e){ System.err.println("ScriptFolder: "+e); }
	}

	//---------------------------------------------------------------- the two sides

	/**
	 * Both sides made the same: a file changed since the last sync comes into its object, an object changed since then
	 * goes to its file, new scripts get files; both changed: the stack's text wins and the file's is kept beside it.
	 * hzscripts.json is written again.
	 */
	synchronized void sync() throws IOException {
		if(textForm){ syncTextForm(); return; }
		imported = written = conflicts = 0;
		Files.createDirectories(folder);
		Map<String,Map<String,Object>> before = previousEntries();
		Map<String,OObject> objects = objectsByKey();
		Set<String> usedFiles = new HashSet<String>();
		for(Link l : links.values()) usedFiles.add(l.file.toLowerCase(Locale.ROOT));
		for(Map<String,Object> e : before.values()){ String f = LspJson.str(e, "file"); if(f!=null) usedFiles.add(f.toLowerCase(Locale.ROOT)); }

		Map<String,Link> now = new LinkedHashMap<String,Link>();
		Map<String,Link> byKey = new HashMap<String,Link>();
		for(Link l : links.values()) byKey.put(l.key, l);
		for(Map.Entry<String,OObject> e : objects.entrySet()){
			String key = e.getKey();
			OObject obj = e.getValue();
			if(obj.osaScript!=null) continue; //a compiled AppleScript: no text to edit
			String text = scriptText(obj);
			Link l = byKey.get(key);
			if(l==null){
				Map<String,Object> old = before.get(key);
				String file = old==null ? null : LspJson.str(old, "file");
				if(file!=null && Files.isRegularFile(folder.resolve(file))){
					String syncedHash = LspJson.str(old, "synced");
					l = new Link(file, key, obj, null);
					String fileText = LspWorkspace.read(folder.resolve(file));
					if(fileText.equals(text)) l.synced = text;
					else if(hash(fileText).equals(syncedHash)) l.synced = fileText; //only the stack changed
					else if(hash(text).equals(syncedHash)) l.synced = text; //only the file changed
					else l.synced = null; //both: a conflict below
				}
				else{
					if(text.isBlank() && !(obj instanceof OStack)) continue; //no script: no file
					file = newFileName(obj, usedFiles);
					l = new Link(file, key, obj, null);
				}
			}
			l.object = obj;
			Path p = folder.resolve(l.file);
			if(!Files.isRegularFile(p)){
				if(text.isBlank() && !(obj instanceof OStack)) continue; //a script emptied here and its file deleted there
				write(p, text);
				l.synced = text;
				written++;
			}
			else{
				String fileText = LspWorkspace.read(p);
				if(fileText.equals(text)) l.synced = text;
				else if(l.synced!=null && text.equals(l.synced)){ importText(obj, fileText); l.synced = fileText; imported++; }
				else if(l.synced!=null && fileText.equals(l.synced)){ write(p, text); l.synced = text; written++; }
				else{
					//changed on both sides: the stack's text stays, the file's is kept for the user to compare
					write(folder.resolve(l.file+".conflict"), fileText);
					write(p, text);
					l.synced = text;
					conflicts++;
				}
			}
			l.modified = modified(p);
			now.put(l.file, l);
		}
		links.clear();
		links.putAll(now);
		writeManifest();
	}

	/**
	 * A text-form stack's files and objects made the same: a file saved since the last look comes in; a script changed in
	 * the stack is left for the stack's save to write (StackBundle). Every object is watched, the ones with no file too: a
	 * file made for one comes in as its script.
	 */
	private void syncTextForm() throws IOException {
		imported = written = conflicts = 0;
		Map<String,Link> byKey = new HashMap<String,Link>();
		for(Link l : links.values()) byKey.put(l.key, l);
		Map<String,Link> now = new LinkedHashMap<String,Link>();
		for(Map.Entry<String,OObject> e : objectsByKey().entrySet()){
			OObject obj = e.getValue();
			if(obj.osaScript!=null) continue;
			String file = textFormFile(obj);
			if(file==null) continue;
			String text = scriptText(obj);
			Path p = folder.resolve(file);
			Link l = byKey.get(e.getKey());
			boolean first = l==null || !l.file.equals(file);
			if(first) l = new Link(file, e.getKey(), obj, null);
			l.object = obj;
			if(!Files.isRegularFile(p)){
				l.synced = text; //(the stack's save writes it)
				l.modified = -1;
				now.put(file, l);
				continue;
			}
			String fileText = textFormScript(p);
			if(first){
				//a file no object's script was read from (made while the stack was closed, or just now): it comes in
				l.synced = fileText.equals(text) || !text.isEmpty() ? fileText : text;
			}
			if(fileText.equals(text)) l.synced = text;
			else if(text.equals(l.synced)){ importText(obj, fileText); l.synced = fileText; imported++; }
			else if(!fileText.equals(l.synced)){
				//changed on both sides: the stack's text stays (its save writes it), the file's is kept
				write(folder.resolve(".hzconflicts").resolve(file), fileText);
				l.synced = fileText;
				conflicts++;
			}
			l.modified = modified(p);
			now.put(file, l);
		}
		links.clear();
		links.putAll(now);
		writeManifest();
		Path ignore = folder.resolve(".gitignore");
		if(!Files.exists(ignore)) write(ignore, HIDDEN_FILES);
	}

	/** What git need not keep of a text-form stack (hz unpack writes it too) */
	static final String HIDDEN_FILES = "# written by HyperZebra for editors and merges: not part of the stack\n.hzscripts.json\n.hzconflicts/\n";

	/** A text-form file's script: the text StackText wrote (one line feed added at the end), CRLF read as LF */
	private static String textFormScript(Path p) throws IOException {
		String t = LspWorkspace.read(p).replace("\r\n", "\n");
		return t.endsWith("\n") ? t.substring(0, t.length()-1) : t;
	}

	/** Where StackText puts obj's script in a text-form stack */
	static String textFormFile(OObject o){
		if(o instanceof OStack) return "stack.hts";
		if(o instanceof OBehavior) return "behaviors/behavior-"+o.id+EXTENSION;
		if(o instanceof OBackground) return "backgrounds/"+o.id+"/background"+EXTENSION;
		if(o instanceof OCard) return "cards/"+o.id+"/card"+EXTENSION;
		String dir = o.parent instanceof OBackground ? "backgrounds/"+o.parent.id+"/" : o.parent instanceof OCard ? "cards/"+o.parent.id+"/" : null;
		String type = o instanceof OButton ? "button" : o instanceof OField ? "field" : o instanceof OShape ? "shape" : o instanceof OPanel ? "panel" : null;
		return dir==null || type==null ? null : dir+type+"-"+o.id+EXTENSION;
	}

	/** The text the stack has for obj: the saved script (an open editor's unsaved text is not the stack's yet) */
	private static String scriptText(OObject obj){
		if(obj instanceof OPanel) return ((OPanel)obj).getScriptText();
		return obj.scriptList==null ? "" : String.join("\n", obj.scriptList);
	}

	/** A file's text into its object, as a save in the Script Editor: kept in the history; an open tab shows it */
	private void importText(OObject obj, String text){
		//an open tab with unsaved edits keeps them (saving there writes them to the file); a saved tab shows the new text
		ScriptArea area = ScriptEditor.areaFor(obj);
		ScriptHistory.recordSave(stack, obj, ScriptHistory.savedText(obj), text);
		obj.setScript(text);
		stack.userEdited = true;
		if(area!=null && area.saved){
			area.replaceAllText(text);
			area.tookScript();
			area.savedScript();
		}
		if(stack.scriptEditor!=null){
			stack.scriptEditor.scriptsChanged(true);
			if(stack.scriptEditor.historyWindow!=null) stack.scriptEditor.historyWindow.refresh();
		}
	}

	private static void write(Path p, String text) throws IOException {
		Files.createDirectories(p.getParent());
		Path tmp = p.resolveSibling("."+p.getFileName()+".tmp");
		Files.write(tmp, text.getBytes(StandardCharsets.UTF_8));
		Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	static String hash(String text){
		try{
			byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
			StringBuilder b = new StringBuilder();
			for(int i=0; i<12; i++) b.append(String.format("%02x", d[i]));
			return b.toString();
		}catch(java.security.NoSuchAlgorithmException e){
			throw new IllegalStateException(e);
		}
	}

	//---------------------------------------------------------------- objects and names

	/** Every object that can have a script, by a key that stays when it is renamed or moved in order */
	private Map<String,OObject> objectsByKey(){
		Map<String,OObject> map = new LinkedHashMap<String,OObject>();
		for(OObject o : ScriptEditor.scriptedObjects(stack)){
			String k = key(o);
			if(k!=null) map.putIfAbsent(k, o);
		}
		return map;
	}

	static String key(OObject o){
		if(o instanceof OStack) return "stack";
		if(o instanceof OBehavior) return "behavior:"+o.id;
		if(o instanceof OBackground) return "bg:"+o.id;
		if(o instanceof OCard) return "card:"+o.id;
		String owner = o.parent instanceof OBackground ? "bg:"+o.parent.id : o.parent instanceof OCard ? "card:"+o.parent.id : null;
		if(owner==null) return null;
		String type = o instanceof OButton ? "button" : o instanceof OField ? "field" : o instanceof OShape ? "shape" : o instanceof OPanel ? "panel" : null;
		return type==null ? null : owner+":"+type+":"+o.id;
	}

	private String newFileName(OObject o, Set<String> used){
		String dir, name;
		if(o instanceof OStack){ dir = ""; name = "stack"; }
		else if(o instanceof OBehavior){ dir = "behaviors/"; name = named("behavior", o); }
		else if(o instanceof OBackground){ dir = ownerDir(o); name = "background"; }
		else if(o instanceof OCard){ dir = ownerDir(o); name = "card"; }
		else{
			dir = ownerDir(o.parent);
			String kind = o instanceof OButton ? "button" : o instanceof OField ? "field" : o instanceof OShape ? "shape" : "panel";
			if(o.parent instanceof OBackground) kind = "bg "+kind;
			name = named(kind, o);
		}
		String file = dir+name+EXTENSION;
		for(int n=2; used.contains(file.toLowerCase(Locale.ROOT)); n++) file = dir+name+" "+n+EXTENSION;
		used.add(file.toLowerCase(Locale.ROOT));
		return file;
	}

	/** "cards/0003 Intro/" or "backgrounds/0001 Main/": the number is the place in the stack */
	private String ownerDir(OObject owner){
		if(owner instanceof OBackground){
			int n = 1;
			for(OBackground b : stack.backgroundsInOrder()){ if(b==owner) break; n++; }
			return "backgrounds/"+String.format("%04d", n)+(owner.name==null || owner.name.isEmpty() ? "" : " "+safe(owner.name))+"/";
		}
		int n = stack.cardIdList.indexOf(owner.id)+1;
		if(n<=0) n = 9999;
		return "cards/"+String.format("%04d", n)+(owner.name==null || owner.name.isEmpty() ? "" : " "+safe(owner.name))+"/";
	}

	private static String named(String kind, OObject o){
		String n = o.name==null || o.name.isEmpty() ? "" : " "+safe(o.name);
		return kind+" "+o.id+n;
	}

	/** A name as part of a file name on every system */
	static String safe(String name){
		StringBuilder b = new StringBuilder();
		for(int i=0; i<name.length() && b.length()<48; i++){
			char c = name.charAt(i);
			b.append(c<' ' || "/\\:*?\"<>|".indexOf(c)>=0 ? '_' : c);
		}
		String s = b.toString().strip();
		while(s.endsWith(".")) s = s.substring(0, s.length()-1);
		return s.isEmpty() ? "_" : s;
	}

	//---------------------------------------------------------------- hzscripts.json

	private Map<String,Map<String,Object>> previousEntries(){
		Map<String,Map<String,Object>> map = new HashMap<String,Map<String,Object>>();
		try{
			Path m = manifest();
			if(!Files.isRegularFile(m)) return map;
			Object json = LspJson.parse(LspWorkspace.read(m));
			for(Object o : LspJson.list(json, "scripts")){
				String k = LspJson.str(o, "key");
				if(k!=null && o instanceof Map){
					@SuppressWarnings("unchecked") Map<String,Object> e = (Map<String,Object>)o;
					map.put(k, e);
				}
			}
		}catch(IOException | RuntimeException e){
			//unreadable: as a new folder
		}
		return map;
	}

	private void writeManifest() throws IOException {
		Map<String,Object> m = new LinkedHashMap<String,Object>();
		m.put("format", FORMAT);
		m.put("version", 1);
		File sf = stackFile(stack);
		m.put("stack", sf==null ? "" : sf.getPath());
		m.put("stackName", stack.name==null ? "" : stack.name);
		if(stack.oxtOrigin) m.put("oxtOrigin", true); //the lint's ScriptLint.Names.oxt (LspWorkspace.lintNames)
		m.put("note","Written by HyperZebra. Each .hts file is the script of the object named in \"scripts\"; save a file and the stack gets it while the stack is open in HyperZebra.");
		m.put("server", server());

		List<Object> scripts = new ArrayList<Object>();
		for(Link l : links.values()){
			if(textForm && l.modified<0) continue; //(no file yet)
			Map<String,Object> e = new LinkedHashMap<String,Object>();
			e.put("file", l.file);
			e.put("key", l.key);
			e.put("type", l.object.objectType);
			e.put("id", l.object.id);
			e.put("name", l.object.name==null ? "" : l.object.name);
			e.put("ref", absoluteRef(l.object));
			OCard card = l.object instanceof OCard ? (OCard)l.object : l.object.parent instanceof OCard ? (OCard)l.object.parent : null;
			if(card!=null) e.put("card", card.id);
			else if(l.object instanceof OBackground || l.object.parent instanceof OBackground){
				OBackground bg = l.object instanceof OBackground ? (OBackground)l.object : (OBackground)l.object.parent;
				OCard first = firstCardOf(bg);
				if(first!=null) e.put("card", first.id);
			}
			e.put("synced", l.synced==null ? "" : hash(l.synced));
			scripts.add(e);
		}
		m.put("scripts", scripts);

		List<Object> bgs = new ArrayList<Object>();
		for(OBackground bg : stack.backgroundsInOrder()){
			Map<String,Object> b = LspJson.obj("id", bg.id, "name", bg.name==null ? "" : bg.name, "parts", parts(bg, true));
			bgs.add(b);
		}
		m.put("backgrounds", bgs);
		List<Object> cards = new ArrayList<Object>();
		for(int i=0; i<stack.cardIdList.size() && i<5000; i++){
			OCard cd;
			try{ cd = stack.GetCardbyId(stack.cardIdList.get(i)); }catch(RuntimeException e){ cd = null; }
			if(cd==null) continue;
			OBackground bg = cd.getBg();
			cards.add(LspJson.obj("id", cd.id, "name", cd.name==null ? "" : cd.name, "background", bg==null ? 0 : bg.id, "parts", parts(cd, false)));
		}
		m.put("cards", cards);

		//names the scripts can call that are not in this folder: XCMDs, Home and the stacks in use
		ScriptLint.Names others = othersNames();
		Set<String> extC = new java.util.TreeSet<String>(), extF = new java.util.TreeSet<String>();
		ArrayList<OStack> stacks = new ArrayList<OStack>();
		stacks.add(stack);
		if(stack.usingStacks!=null) for(OStack s : new ArrayList<OStack>(stack.usingStacks)) if(s!=null && !stacks.contains(s)) stacks.add(s);
		if(HZ.home!=null && !stacks.contains(HZ.home)) stacks.add(HZ.home);
		for(OStack s : stacks){
			if(s.rsrc==null) continue;
			try{
				for(Rsrc.xcmdClass x : s.rsrc.getXcmdResources()) if(x.name!=null) ("function".equals(x.type) ? extF : extC).add(x.name);
			}catch(RuntimeException e){ /* resources being changed */ }
		}
		m.put("externals", LspJson.obj("commands", new ArrayList<Object>(extC), "functions", new ArrayList<Object>(extF)));
		m.put("otherHandlers", LspJson.obj("commands", new ArrayList<Object>(new java.util.TreeSet<String>(others.commands)),
				"functions", new ArrayList<Object>(new java.util.TreeSet<String>(others.functions))));
		if(others.dialogues!=null) LspJson.map(m, "otherHandlers").put("dialogues", new ArrayList<Object>(others.dialogues)); //(only when there are: the file as before otherwise)
		List<Object> using = new ArrayList<Object>();
		for(OStack s : stacks) if(s!=stack && s.name!=null) using.add(s==HZ.home ? "Home" : s.name);
		m.put("stacksInUse", using);

		Path p = manifest();
		String text = LspJson.writePretty(m);
		if(Files.isRegularFile(p) && LspWorkspace.read(p).equals(text)) return;
		write(p, text);
	}

	/** The handlers of Home and the stacks in use (this stack's own are in its files) */
	private ScriptLint.Names othersNames(){
		ScriptLint.Names names = new ScriptLint.Names();
		ArrayList<OStack> stacks = new ArrayList<OStack>();
		if(stack.usingStacks!=null) for(OStack s : new ArrayList<OStack>(stack.usingStacks)) if(s!=null && s!=stack && !stacks.contains(s)) stacks.add(s);
		if(HZ.home!=null && HZ.home!=stack && !stacks.contains(HZ.home)) stacks.add(HZ.home);
		for(OStack s : stacks){
			try{
				for(OObject o : ScriptEditor.scriptedObjects(s)){
					if(o.scriptList==null) continue;
					for(String line : new ArrayList<String>(o.scriptList)){
						ScriptCompletion.HandlerInfo h = ScriptCompletion.handlerLine(line, "");
						if(h!=null) (h.function ? names.functions : names.commands).add(h.name);
					}
					for(DialogueScript d : DialogueScript.of(new ArrayList<String>(o.scriptList))){
						if(names.dialogues==null) names.dialogues = new java.util.TreeSet<String>();
						names.dialogues.add(d.name);
					}
				}
			}catch(RuntimeException e){ /* a stack being changed */ }
		}
		return names;
	}

	private OCard firstCardOf(OBackground bg){
		for(int i=0; i<stack.cardIdList.size(); i++){
			try{
				OCard cd = stack.GetCardbyId(stack.cardIdList.get(i));
				if(cd!=null && cd.getBg()==bg) return cd;
			}catch(RuntimeException e){ /* skip */ }
		}
		return null;
	}

	/** The parts of a card or background as the scripts of its card refer to them */
	private static List<Object> parts(OCardBase owner, boolean bg){
		List<Object> list = new ArrayList<Object>();
		if(owner.btnList!=null) for(OButton b : owner.btnList)
			list.add(LspJson.obj("kind", bg ? "bgButton" : "cardButton", "id", b.id, "name", b.name==null ? "" : b.name,
					"ref", ScriptCompletion.quoteName(bg ? "bg button" : "card button", b.name, b.id)));
		if(owner.fldList!=null) for(OField f : owner.fldList)
			list.add(LspJson.obj("kind", bg ? "bgField" : "cardField", "id", f.id, "name", f.name==null ? "" : f.name,
					"ref", ScriptCompletion.quoteName(bg ? "field" : "card field", f.name, f.id)));
		if(owner.shapeList!=null) for(OShape s : owner.shapeList)
			list.add(LspJson.obj("kind", bg ? "bgShape" : "shape", "id", s.id, "name", s.name==null ? "" : s.name,
					"ref", ScriptCompletion.quoteName(bg ? "background shape" : "card shape", s.name, s.id)));
		return list;
	}

	/** How a script elsewhere in the stack refers to the object (for send … to) */
	private static String absoluteRef(OObject o){
		if(o instanceof OStack) return "this stack";
		if(o instanceof OBehavior) return ScriptCompletion.quoteName("behavior", o.name, o.id);
		if(o instanceof OCard) return ScriptCompletion.quoteName("card", o.name, o.id);
		if(o instanceof OBackground) return ScriptCompletion.quoteName("background", o.name, o.id);
		boolean bg = o.parent instanceof OBackground;
		String kind = o instanceof OButton ? (bg ? "bg button" : "card button") : o instanceof OField ? (bg ? "field" : "card field")
				: o instanceof OShape ? (bg ? "background shape" : "card shape") : "panel";
		String owner = o.parent==null ? "" : " of "+ScriptCompletion.quoteName(bg ? "background" : "card", o.parent.name, o.parent.id);
		return ScriptCompletion.quoteName(kind, o.name, o.id)+owner;
	}

	/** How an editor starts the language server with this HyperZebra: its Java and its classes */
	static Map<String,Object> server(){
		String java = System.getProperty("java.home")+File.separator+"bin"+File.separator+(File.separatorChar=='\\' ? "java.exe" : "java");
		String cp = "";
		try{
			java.security.CodeSource src = HyperTalkLanguageServer.class.getProtectionDomain().getCodeSource();
			if(src!=null) cp = new File(src.getLocation().toURI()).getPath();
		}catch(Exception e){ cp = System.getProperty("java.class.path", ""); }
		return LspJson.obj("java", java, "classpath", cp, "main", "HyperTalkLanguageServer");
	}

	//---------------------------------------------------------------- the editor's menu item

	/** Script Editor ▸ File ▸ Edit Scripts in Another Editor…: links the folder and opens it in VS Code (or the file manager) */
	static void openInEditor(OStack stack, ScriptEditor editor){
		if(stack==null) return;
		ScriptFolder sf;
		try{ sf = link(stack); }
		catch(IOException | RuntimeException e){
			if(editor!=null) editor.notice(International.t("The scripts folder could not be written: {0}", e.getMessage()));
			return;
		}
		if(editor!=null) editor.notice(International.t("Scripts are linked with {0}: files saved there come into the stack, scripts saved here are written there", sf.folder.toString()));
		openFolder(sf.folder);
	}

	/** VS Code when it is installed (its code command, or the app on macOS), otherwise the file manager */
	static void openFolder(Path folder){
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		List<List<String>> tries = new ArrayList<List<String>>();
		if(os.contains("mac")) tries.add(List.of("open", "-b", "com.microsoft.VSCode", folder.toString()));
		tries.add(List.of(os.contains("win") ? "code.cmd" : "code", folder.toString()));
		for(List<String> cmd : tries){
			try{
				Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
				if(p.waitFor(5, TimeUnit.SECONDS) && p.exitValue()==0) return;
				if(p.isAlive()) return; //still starting: it is there
			}catch(IOException e){
				//not installed this way
			}catch(InterruptedException e){
				Thread.currentThread().interrupt();
				return;
			}
		}
		try{ java.awt.Desktop.getDesktop().open(folder.toFile()); }catch(Exception e){ /* nothing to open it with */ }
	}
}
