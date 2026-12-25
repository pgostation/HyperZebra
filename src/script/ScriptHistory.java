import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Script Editor's automatic history of a stack's scripts. Saving works as it always did; behind it the code that
 * the save replaces is kept (one record per save, and one record for a Save All of several scripts, so that it can be
 * taken back as a whole), and unsaved edits are kept as drafts so that they come back after a crash.
 * <p>Kept in the user's state folder ({@code <state>/ScriptHistory/<hash of the stack's place>/}), never in the stack
 * itself: a stack passed on does not carry its old code. A stack that has no file yet keeps its history in memory.
 * <ul>
 * <li>history.dat: an append-only log of saves (a cut-off last record, as after a crash, is ignored); trimmed to the
 * newest {@link #MAX_SAVES} saves and {@link #MAX_CHARS} characters when read.</li>
 * <li>drafts.dat: the unsaved scripts of the editor, rewritten whenever they change (none: no file).</li>
 * </ul>
 * Objects are known by a key from their ids ({@link #keyOf}), so a record still names the script after the stack was
 * closed and opened again.
 */
final class ScriptHistory {
	static final int MAX_SAVES = 400;
	static final int MAX_CHARS = 12_000_000;
	private static final int MAGIC = 0x48535631; // HSV1
	private static final int DRAFT_MAGIC = 0x48534431; // HSD1

	/** One script changed by a save */
	static final class Change {
		final String key, label, before, after;
		Change(String key, String label, String before, String after){
			this.key = key; this.label = label; this.before = before; this.after = after;
		}
	}

	/** One save: a script, or the scripts of a Save All */
	static final class Save {
		final long time;
		final boolean all;
		final ArrayList<Change> changes = new ArrayList<Change>();
		Save(long time, boolean all){ this.time = time; this.all = all; }
		Change changeOf(String key){
			for(Change c : changes) if(c.key.equals(key)) return c;
			return null;
		}
	}

	/** An unsaved script of the editor: its text and the saved text it was edited from */
	static final class Draft {
		final String key, label, base, text;
		final long time;
		Draft(String key, String label, String base, String text, long time){
			this.key = key; this.label = label; this.base = base; this.text = text; this.time = time;
		}
	}

	/**
	 * A kept version of one script: the code a save replaced. {@code save} is the save that replaced it;
	 * {@code savedAt} the save that made it (0: it was there before the first save on record, or came from outside the
	 * editor, as a set the script)
	 */
	static final class Version {
		final String text;
		final Save save;
		final long savedAt;
		final boolean savedAll;
		Version(String text, Save save, long savedAt, boolean savedAll){
			this.text = text; this.save = save; this.savedAt = savedAt; this.savedAll = savedAll;
		}
	}

	//---------------------------------------------------------------- a stack's history

	/** Tests: a folder instead of the state folder's ScriptHistory */
	static volatile File rootOverride;
	private static final Map<String,ScriptHistory> open = new HashMap<String,ScriptHistory>();
	private static final Map<OStack,ScriptHistory> unnamed = new java.util.WeakHashMap<OStack,ScriptHistory>();

	/** The folder this history is kept in, or null: in memory only */
	volatile File dir;
	final ArrayList<Save> saves = new ArrayList<Save>();
	/** Drafts read from disk and not yet back in the editor */
	final LinkedHashMap<String,Draft> pendingDrafts = new LinkedHashMap<String,Draft>();
	/** The drafts as last written (no write when nothing changed) */
	private List<Draft> lastWritten = new ArrayList<Draft>();

	private ScriptHistory(File dir){
		this.dir = dir;
		if(dir!=null){
			readSaves();
			readDrafts();
		}
	}

	/** The history of a stack (read from disk the first time) */
	static synchronized ScriptHistory of(OStack stack){
		String identity = identity(stack);
		if(identity==null) return unnamed.computeIfAbsent(stack, s -> new ScriptHistory(null));
		ScriptHistory h = open.get(identity);
		if(h==null){
			File dir = folderFor(identity);
			h = new ScriptHistory(dir);
			open.put(identity, h);
		}
		return h;
	}

	/** A stack's file was renamed ({@link #identityOf}: what it was called and is called now): its history goes with it. */
	static synchronized void stackMoved(String was, String now){
		if(was==null || now==null || was.equals(now)) return;
		ScriptHistory h = open.remove(was);
		File from = folderFor(was), to = folderFor(now);
		if(from!=null && to!=null){
			//(a history already there is that of a stack of this name that is gone: set aside)
			String[] there = to.list();
			boolean free = there!=null && there.length<=1 ? new File(to, "stack.txt").delete() | to.delete()
				: to.renameTo(new File(to.getPath()+"-"+System.currentTimeMillis()));
			if(free && from.renameTo(to)){
				try{ Files.write(new File(to, "stack.txt").toPath(), (now+"\n").getBytes(StandardCharsets.UTF_8)); }catch(IOException ignored){}
				if(h!=null) h.dir = to;
			}
		}
		open.remove(now);
		if(h!=null) open.put(now, h);
	}

	/** Tests: forget what was read, as a new launch would */
	static synchronized void forgetAll(){
		open.clear();
		unnamed.clear();
	}

	private static String identity(OStack stack){
		if(stack==null || stack.path==null || stack.path.isEmpty()) return null;
		return identityOf(new File(stack.path));
	}

	/** The name a stack's history is kept under, given its file (a .hzb, its working folder, a folder stack or its _stack.xml):
	 *  the launcher's (LauncherStore.identity: the stack file, canonical), so that the app and hz mcp keep one history */
	private static String identityOf(File f){
		try{
			String id = UiHost.get().launcherStoreIdentity(f);
			if(id!=null) return id;
		}catch(RuntimeException e){ /* no host in a test: the path itself */ }
		return f.getAbsolutePath();
	}

	/**
	 * What is on record for the stack in this file now, read from disk each time (another program's saves too: the app's
	 * beside hz mcp's), in memory only: nothing is written, not even a broken tail mended. Empty when there is none.
	 */
	static ScriptHistory peek(File stackFile){
		ScriptHistory h = new ScriptHistory(null);
		if(stackFile==null) return h;
		File root = rootOverride;
		if(root==null){
			try{ root = new File(AppPaths.stateDirectory(), "ScriptHistory"); }
			catch(RuntimeException e){ return h; }
		}
		File log = new File(new File(root, hash(identityOf(stackFile))), "history.dat");
		if(log.isFile()) readLog(log, h.saves);
		h.trim();
		return h;
	}

	/** The save made at this time (its id: get_script_history), or null */
	synchronized Save saveAt(long time){
		for(int i=saves.size()-1; i>=0; i--) if(saves.get(i).time==time) return saves.get(i);
		return null;
	}

	private static File folderFor(String identity){
		File root = rootOverride;
		if(root==null){
			try{ root = new File(AppPaths.stateDirectory(), "ScriptHistory"); }
			catch(RuntimeException e){ return null; }
		}
		File dir = new File(root, hash(identity));
		if(!dir.isDirectory() && !dir.mkdirs()) return null;
		File place = new File(dir, "stack.txt");
		if(!place.isFile()){
			try{ Files.write(place.toPath(), (identity+"\n").getBytes(StandardCharsets.UTF_8)); }catch(IOException ignored){}
		}
		return dir;
	}

	private static String hash(String s){
		try{
			byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
			StringBuilder b = new StringBuilder();
			for(int i=0; i<10; i++) b.append(String.format("%02x", d[i]&0xFF));
			return b.toString();
		}catch(java.security.NoSuchAlgorithmException e){
			return Integer.toHexString(s.hashCode());
		}
	}

	//---------------------------------------------------------------- recording saves

	/** The Save All being recorded (EDT only), or null: each save is a record of its own */
	private static Save batch;
	private static ScriptHistory batchHistory;

	/** A Save All starts: the saves until {@link #endBatch} are one record */
	static void beginBatch(){
		batch = new Save(System.currentTimeMillis(), true);
		batchHistory = null;
	}

	static void endBatch(){
		Save s = batch;
		ScriptHistory h = batchHistory;
		batch = null;
		batchHistory = null;
		if(s!=null && h!=null && !s.changes.isEmpty()) h.add(s);
	}

	/** obj's script is about to change from before to after by a save in the editor */
	static void recordSave(OStack stack, OObject obj, String before, String after){
		if(obj==null || before==null || after==null || before.equals(after)) return;
		ScriptHistory h = of(stack);
		Change c = new Change(keyOf(obj), labelOf(obj), before, after);
		if(batch!=null && (batchHistory==null || batchHistory==h)){
			batchHistory = h;
			batch.changes.add(c);
			return;
		}
		Save s = new Save(System.currentTimeMillis(), false);
		s.changes.add(c);
		h.add(s);
	}

	private synchronized void add(Save s){
		saves.add(s);
		trim();
		if(dir!=null) append(s);
	}

	private void trim(){
		long chars = 0;
		int keep = 0;
		for(int i=saves.size()-1; i>=0; i--){
			for(Change c : saves.get(i).changes) chars += c.before.length()+c.after.length();
			if(keep>=MAX_SAVES || (chars>MAX_CHARS && keep>0)) break;
			keep++;
		}
		if(keep<saves.size()) saves.subList(0, saves.size()-keep).clear();
	}

	/** The kept versions of one script, newest first */
	synchronized ArrayList<Version> versionsOf(String key){
		ArrayList<Version> list = new ArrayList<Version>();
		Change newer = null;
		Save newerSave = null;
		ArrayList<Save> touching = new ArrayList<Save>();
		for(Save s : saves) if(s.changeOf(key)!=null) touching.add(s);
		for(int i=touching.size()-1; i>=0; i--){
			Save s = touching.get(i);
			Change c = s.changeOf(key);
			Save older = i>0 ? touching.get(i-1) : null;
			Change o = older==null ? null : older.changeOf(key);
			//the code this save replaced was made by the save before it, unless the script changed in between
			boolean made = o!=null && o.after.equals(c.before);
			list.add(new Version(c.before, s, made ? older.time : 0, made && older.all));
		}
		return list;
	}

	/** The newest save of a script, or null */
	synchronized Save lastSaveOf(String key){
		for(int i=saves.size()-1; i>=0; i--) if(saves.get(i).changeOf(key)!=null) return saves.get(i);
		return null;
	}

	//---------------------------------------------------------------- the log on disk

	private File logFile(){ return new File(dir, "history.dat"); }
	private File draftFile(){ return new File(dir, "drafts.dat"); }

	private void append(Save s){
		try(DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(logFile(), true)))){
			write(out, s);
		}catch(IOException e){
			System.err.println("Script history: "+e);
		}
	}

	private static void write(DataOutputStream out, Save s) throws IOException {
		out.writeInt(MAGIC);
		out.writeLong(s.time);
		out.writeBoolean(s.all);
		out.writeInt(s.changes.size());
		for(Change c : s.changes){
			str(out, c.key); str(out, c.label); str(out, c.before); str(out, c.after);
		}
	}

	private void readSaves(){
		File f = logFile();
		if(!f.isFile()) return;
		boolean broken = readLog(f, saves);
		int before = saves.size();
		trim();
		//a broken tail would hide every record appended after it: the good ones are written again
		if(saves.size()<before || broken) rewrite();
	}

	/** The records of a log, into saves; whether its tail is broken */
	private static boolean readLog(File f, List<Save> saves){
		try(DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))){
			while(true){
				int magic;
				try{ magic = in.readInt(); }catch(EOFException e){ return false; }
				if(magic!=MAGIC) return true;
				Save s = new Save(in.readLong(), in.readBoolean());
				int n = in.readInt();
				if(n<0 || n>100000) return true;
				for(int i=0; i<n; i++) s.changes.add(new Change(str(in), str(in), str(in), str(in)));
				saves.add(s);
			}
		}catch(IOException e){
			//a record cut off by a crash (or being written by another program now): the ones before it stand
			return true;
		}
	}

	private void rewrite(){
		File tmp = new File(dir, "history.dat.tmp");
		try(DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){
			for(Save s : saves) write(out, s);
		}catch(IOException e){
			System.err.println("Script history: "+e);
			return;
		}
		try{ Files.move(tmp.toPath(), logFile().toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
		catch(IOException e){
			try{ Files.move(tmp.toPath(), logFile().toPath(), StandardCopyOption.REPLACE_EXISTING); }catch(IOException e2){ System.err.println("Script history: "+e2); }
		}
	}

	//---------------------------------------------------------------- drafts

	private void readDrafts(){
		File f = draftFile();
		if(!f.isFile()) return;
		try(DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))){
			if(in.readInt()!=DRAFT_MAGIC) return;
			int n = in.readInt();
			for(int i=0; i<n && i<10000; i++){
				Draft d = new Draft(str(in), str(in), str(in), str(in), in.readLong());
				pendingDrafts.put(d.key, d);
			}
		}catch(IOException e){
			//a broken draft file: what was read stands
		}
		lastWritten = new ArrayList<Draft>(pendingDrafts.values());
	}

	/** A draft read from disk for this script, taken out of the pending ones (it is the editor's now), or null */
	synchronized Draft takeDraft(String key){
		return pendingDrafts.remove(key);
	}

	/** An unsaved script kept while its stack is left (StackParking): pending until the stack's editor opens it again */
	synchronized void keepDraft(Draft d){
		pendingDrafts.put(d.key, d);
	}

	synchronized boolean hasPending(String key){
		return pendingDrafts.containsKey(key);
	}

	/** The drafts as they are now go to disk (pending ones included) */
	synchronized void flushPending(){
		writeDrafts(new ArrayList<Draft>());
	}

	synchronized ArrayList<Draft> pending(){
		return new ArrayList<Draft>(pendingDrafts.values());
	}

	/** Drafts whose script is gone (the object was deleted) are dropped */
	synchronized void dropPending(String key){
		pendingDrafts.remove(key);
	}

	/** The editor's unsaved scripts now: written so that they come back after a crash (with the pending ones) */
	synchronized void writeDrafts(List<Draft> drafts){
		ArrayList<Draft> all = new ArrayList<Draft>(drafts);
		for(Draft d : pendingDrafts.values()){
			boolean there = false;
			for(Draft e : drafts) if(e.key.equals(d.key)) there = true;
			if(!there) all.add(d);
		}
		if(sameDrafts(all, lastWritten)) return;
		lastWritten = all;
		if(dir==null) return;
		File f = draftFile();
		if(all.isEmpty()){
			if(f.exists() && !f.delete()) System.err.println("Script history: could not remove "+f);
			return;
		}
		File tmp = new File(dir, "drafts.dat.tmp");
		try(DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){
			out.writeInt(DRAFT_MAGIC);
			out.writeInt(all.size());
			for(Draft d : all){
				str(out, d.key); str(out, d.label); str(out, d.base); str(out, d.text); out.writeLong(d.time);
			}
		}catch(IOException e){
			System.err.println("Script history: "+e);
			return;
		}
		try{ Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
		catch(IOException e){
			try{ Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING); }catch(IOException e2){ System.err.println("Script history: "+e2); }
		}
	}

	private static boolean sameDrafts(List<Draft> a, List<Draft> b){
		if(a.size()!=b.size()) return false;
		for(int i=0; i<a.size(); i++){
			Draft x = a.get(i), y = b.get(i);
			if(!x.key.equals(y.key) || !x.text.equals(y.text) || !x.base.equals(y.base)) return false;
		}
		return true;
	}

	private static void str(DataOutputStream out, String s) throws IOException {
		byte[] b = (s==null ? "" : s).getBytes(StandardCharsets.UTF_8);
		out.writeInt(b.length);
		out.write(b);
	}

	private static String str(DataInputStream in) throws IOException {
		int n = in.readInt();
		if(n<0 || n>64_000_000) throw new IOException("bad length");
		byte[] b = new byte[n];
		in.readFully(b);
		return new String(b, StandardCharsets.UTF_8);
	}

	//---------------------------------------------------------------- objects by key

	/** stack · bg 10 · cd 20 · cd 20 btn 3 · bg 10 fld 2 · cd 20 shape 1 · cd 20 panel 1 */
	static String keyOf(OObject obj){
		if(obj==null) return "";
		if(obj instanceof OStack) return "stack";
		if(obj instanceof OBackground) return "bg "+obj.id;
		if(obj instanceof OCard) return "cd "+obj.id;
		String owner = obj.parent==null ? "?" : keyOf(obj.parent);
		String type = obj.objectType==null ? "?" : obj.objectType;
		switch(type){
		case "button": type = "btn"; break;
		case "field": type = "fld"; break;
		default: break;
		}
		return owner+" "+type+" "+obj.id;
	}

	/** The object a key names in the stack, or null when it is not there any more */
	static OObject find(OStack stack, String key){
		if(stack==null || key==null) return null;
		String[] w = key.split(" ");
		if(w.length==1) return "stack".equals(w[0]) ? stack : null;
		if(w.length!=2 && w.length!=4) return null;
		OCardBase owner;
		try{
			int id = Integer.parseInt(w[1]);
			if(w[0].equals("bg")) owner = stack.GetBackgroundbyId(id);
			else if(w[0].equals("cd")) owner = stack.GetCardbyId(id);
			else return null;
		}catch(RuntimeException e){ return null; }
		if(owner==null || w.length==2) return owner;
		int id;
		try{ id = Integer.parseInt(w[3]); }catch(NumberFormatException e){ return null; }
		switch(w[2]){
		case "btn": return owner.btnList==null ? null : byId(owner.btnList, id);
		case "fld": return owner.fldList==null ? null : byId(owner.fldList, id);
		case "shape": return owner.shapeList==null ? null : byId(owner.shapeList, id);
		case "panel": return owner.panelList==null ? null : byId(owner.panelList, id);
		default: return null;
		}
	}

	private static OObject byId(List<? extends OObject> list, int id){
		for(OObject o : list) if(o.id==id) return o;
		return null;
	}

	/** Button “OK” ‹ Card “Q”: what the records show for a script whose object is gone */
	static String labelOf(OObject obj){
		String label = ScriptIndex.label(obj);
		OObject own = ScriptIndex.owner(obj);
		if(own!=null && !(own instanceof OStack)) label += "  ‹ "+ScriptIndex.label(own);
		return label;
	}

	/** The saved script of obj, as one text */
	static String savedText(OObject obj){
		if(obj==null || obj.scriptList==null) return "";
		return String.join("\n", obj.scriptList);
	}

	//---------------------------------------------------------------- comparing

	static final int SAME = 0, REMOVED = 1, ADDED = 2;

	/** One line of a comparison: the same in both, only in the old text, or only in the new one */
	static final class DiffLine {
		final int kind;
		final String text;
		/** 0-based line in the old text (SAME, REMOVED) and in the new one (SAME, ADDED), else -1 */
		final int oldLine, newLine;
		DiffLine(int kind, String text, int oldLine, int newLine){
			this.kind = kind; this.text = text; this.oldLine = oldLine; this.newLine = newLine;
		}
	}

	/** The lines of a and b compared (Myers; a very long run of changes is shown as all removed, then all added) */
	static ArrayList<DiffLine> diff(String a, String b){
		String[] x = a.split("\n", -1), y = b.split("\n", -1);
		ArrayList<DiffLine> out = new ArrayList<DiffLine>();
		int start = 0;
		while(start<x.length && start<y.length && x[start].equals(y[start])){
			out.add(new DiffLine(SAME, x[start], start, start));
			start++;
		}
		int ex = x.length, ey = y.length;
		while(ex>start && ey>start && x[ex-1].equals(y[ey-1])){ ex--; ey--; }
		middle(x, start, ex, y, start, ey, out);
		for(int i=ex, j=ey; i<x.length; i++, j++) out.add(new DiffLine(SAME, x[i], i, j));
		return out;
	}

	private static final int MAX_D = 3000;

	private static void middle(String[] x, int x0, int x1, String[] y, int y0, int y1, ArrayList<DiffLine> out){
		int n = x1-x0, m = y1-y0;
		if(n==0 && m==0) return;
		int max = n+m;
		int limit = Math.min(max, MAX_D);
		int offset = limit+1;
		int[] v = new int[2*limit+3];
		ArrayList<int[]> trace = new ArrayList<int[]>();
		int found = -1;
		for(int d=0; d<=limit && found<0; d++){
			trace.add(v.clone());
			for(int k=-d; k<=d; k+=2){
				int i;
				if(k==-d || (k!=d && v[offset+k-1]<v[offset+k+1])) i = v[offset+k+1];
				else i = v[offset+k-1]+1;
				int j = i-k;
				while(i<n && j<m && x[x0+i].equals(y[y0+j])){ i++; j++; }
				v[offset+k] = i;
				if(i>=n && j>=m){ found = d; break; }
			}
		}
		if(found<0){
			for(int i=0; i<n; i++) out.add(new DiffLine(REMOVED, x[x0+i], x0+i, -1));
			for(int j=0; j<m; j++) out.add(new DiffLine(ADDED, y[y0+j], -1, y0+j));
			return;
		}
		//walk back through the trace
		ArrayList<DiffLine> rev = new ArrayList<DiffLine>();
		int i = n, j = m;
		for(int d=found; d>0; d--){
			int[] pv = trace.get(d);
			int k = i-j;
			int prevK;
			if(k==-d || (k!=d && pv[offset+k-1]<pv[offset+k+1])) prevK = k+1;
			else prevK = k-1;
			int pi = pv[offset+prevK];
			int pj = pi-prevK;
			while(i>pi && j>pj){ i--; j--; rev.add(new DiffLine(SAME, x[x0+i], x0+i, y0+j)); }
			if(i==pi){ j--; rev.add(new DiffLine(ADDED, y[y0+j], -1, y0+j)); }
			else{ i--; rev.add(new DiffLine(REMOVED, x[x0+i], x0+i, -1)); }
		}
		while(i>0 && j>0){ i--; j--; rev.add(new DiffLine(SAME, x[x0+i], x0+i, y0+j)); }
		for(int r=rev.size()-1; r>=0; r--) out.add(rev.get(r));
	}

	/** Lines added and removed */
	static int[] counts(List<DiffLine> d){
		int add = 0, rem = 0;
		for(DiffLine l : d){
			if(l.kind==ADDED) add++;
			else if(l.kind==REMOVED) rem++;
		}
		return new int[]{ add, rem };
	}
}
