import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * A portable program: one classic Mac program (68K or PowerPC) packed with everything it needs to start on its own, in a
 * folder "Name.hzportable" that moves between Macs, Windows and Linux:
 * <pre>
 * Name.hzportable/
 *   Portable.properties   what to run, its Application Settings, the disks to mount (keys below)
 *   HyperZebra HD/        its own startup disk: System Folder (Preferences, Extensions, Control Panels, Fonts, …),
 *                         the program in its folder, and whatever it writes from now on
 *   Disks/                disk images mounted (locked) before the program starts
 *   icon.png              the program's icon (the standalone application's icon)
 * </pre>
 * A HyperZebra that runs one ({@code --portable <folder>} or {@code -Dhz.portable=<folder>}) uses that HyperZebra HD as its
 * startup disk and state folder ({@link AppPaths}), launches the program at once without the launcher and quits when the
 * program quits. Opening a portable program from an ordinary HyperZebra starts such a run as a process of its own
 * ({@link #openInNewProcess}), so the user's own HyperZebra HD is never touched.
 * <p>
 * A folder that cannot be written to (inside a Mac application bundle, a read-only disk) is a template: its first run copies it
 * to "HyperZebra Portable Programs" beside HyperZebra's own folder and runs the copy from then on.
 * <p>
 * Resource forks and Finder info are kept as the host keeps them (native forks on the Mac, AppleDouble "._" sidecars on
 * Windows and Linux; {@link #copyFile}).
 */
final class PortableProgram {
	static final String EXTENSION = ".hzportable", PROPERTIES = "Portable.properties", HD = "HyperZebra HD", DISKS = "Disks", ICON = "icon.png";
	static final int FORMAT = 1;
	private static final String LOCK = ".running";

	final File folder;
	final Properties props;

	private PortableProgram(File folder, Properties props){ this.folder = folder.getAbsoluteFile(); this.props = props; }

	/** A portable program's folder - or its Portable.properties, which a file chooser can pick inside it. */
	static boolean isPortable(File f){
		if(f==null) return false;
		if(f.isFile() && f.getName().equals(PROPERTIES)) f = f.getParentFile();
		return f!=null && f.isDirectory() && new File(f, PROPERTIES).isFile();
	}
	static File folderOf(File f){ return f.isFile() && f.getName().equals(PROPERTIES) ? f.getParentFile() : f; }

	static PortableProgram read(File folder) throws IOException {
		folder = folderOf(folder);
		Properties p = new Properties();
		try(Reader in = new InputStreamReader(Files.newInputStream(new File(folder, PROPERTIES).toPath()), StandardCharsets.UTF_8)){ p.load(in); }
		catch(IllegalArgumentException e){ throw new IOException(e.getMessage()); }
		if(p.getProperty("program")==null) throw new IOException("not a portable program: "+folder);
		return new PortableProgram(folder, p);
	}
	static PortableProgram created(File folder, Properties p){ return new PortableProgram(folder, p); }

	void write() throws IOException {
		File file = new File(folder, PROPERTIES), tmp = new File(folder, PROPERTIES+".tmp");
		try(Writer out = new OutputStreamWriter(Files.newOutputStream(tmp.toPath()), StandardCharsets.UTF_8)){ props.store(out, "HyperZebra portable program"); }
		try{ Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
		catch(IOException e){ Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING); }
	}

	File hd(){ return new File(folder, HD); }
	String name(){ String n = props.getProperty("name"); return n==null||n.isEmpty() ? strip(folder.getName()) : n; }
	String id(){ return props.getProperty("id", ""); }
	File program(){ return resolve(hd(), props.getProperty("program")); }
	File icon(){ return new File(folder, ICON); }
	List<File> disks(){
		List<File> r = new ArrayList<File>();
		int n = intOf("disk.count");
		for(int i=0; i<n; i++){ String d = props.getProperty("disk."+i); if(d!=null && !d.isEmpty()) r.add(resolve(folder, d)); }
		return r;
	}
	AppSettings settings(){ return LauncherStore.readSettings(props, "settings"); }
	void putSettings(AppSettings s){
		props.keySet().removeIf(k -> k.toString().startsWith("settings."));
		AppSettings t = s.copy(); t.grants.clear(); // folders allowed on one computer mean nothing on another
		LauncherStore.writeSettings(props, "settings", t);
	}
	/** The VM settings (colours, screen) of the computer it was made on, for what its own settings leave to them */
	void putVmSettings(int depth, String screen){ props.setProperty("vm.depth", Integer.toString(depth)); props.setProperty("vm.screen", screen==null ? "" : screen); }
	/** 0: not written (made before this was kept apart: the program's own settings have it) */
	int vmDepth(){ return intOf("vm.depth"); }
	String vmScreen(){ return props.getProperty("vm.screen"); }
	private int intOf(String key){ try{ return Integer.parseInt(props.getProperty(key, "0").trim()); }catch(NumberFormatException e){ return 0; } }

	static String strip(String name){ return name.toLowerCase(java.util.Locale.ROOT).endsWith(EXTENSION) ? name.substring(0, name.length()-EXTENSION.length()) : name; }
	/** {@code f} relative to {@code base}, parts joined with '/' (the same on every host). */
	static String relative(File base, File f){ return base.getAbsoluteFile().toPath().relativize(f.getAbsoluteFile().toPath()).toString().replace(File.separatorChar, '/'); }
	static File resolve(File base, String relative){
		File f = base;
		if(relative!=null) for(String part: relative.split("/")) if(!part.isEmpty() && !part.equals(".") && !part.equals("..")) f = new File(f, part);
		return f;
	}

	// ------------------------------------------------------------------ the portable program this run is in

	private static boolean resolved;
	private static PortableProgram active;
	private static FileLock lock;

	/** The portable program this HyperZebra runs (hz.portable), or null for an ordinary run. Worked out once. */
	static synchronized PortableProgram active(){
		if(resolved) return active;
		resolved = true;
		String given = System.getProperty("hz.portable");
		if(given==null || given.trim().isEmpty()) return null;
		try{
			File folder = runFolder(folderOf(new File(given.trim()).getAbsoluteFile()));
			active = read(folder);
		}catch(IOException e){
			System.err.println("Portable program "+given+": "+e.getMessage());
			active = null;
		}
		return active;
	}
	/** Its HyperZebra HD (the startup disk and state folder of this run), or null for an ordinary run. */
	static File activeHd(){ PortableProgram p = active(); return p==null ? null : p.hd(); }

	/** Where portable programs that cannot be run where they are get their own copy: beside HyperZebra's per-user folder. */
	static File copiesFolder(){ return new File(AppPaths.platformDirectory().getParentFile(), "HyperZebra Portable Programs"); }

	/** The folder to run: {@code folder} itself when it can be written to, else its copy in {@link #copiesFolder} (made the first time). */
	private static File runFolder(File folder) throws IOException {
		if(writable(folder)) return folder;
		PortableProgram template = read(folder);
		String id = template.id(); if(id.length()>8) id = id.substring(0, 8);
		File copy = new File(copiesFolder(), safeName(template.name())+(id.isEmpty() ? "" : " "+id)+EXTENSION);
		if(!isPortable(copy)){
			System.err.println("Portable program: first run, copying "+folder+" to "+copy);
			File tmp = new File(copy.getPath()+".part");
			deleteTree(tmp);
			copyTree(folder, tmp, false);
			deleteTree(copy);
			Files.move(tmp.toPath(), copy.toPath());
		}
		return copy;
	}
	/** A folder this run may write into: not inside a Mac application bundle (that breaks its signature), nor translocated, nor locked. */
	private static boolean writable(File folder){
		String p = folder.getPath();
		if(p.contains(".app"+File.separator+"Contents"+File.separator) || p.contains("/AppTranslocation/")) return false;
		File hd = new File(folder, HD);
		if(!Files.isWritable(folder.toPath()) || !Files.isWritable(hd.toPath())) return false;
		try{ File probe = new File(folder, ".write-test"); Files.write(probe.toPath(), new byte[0]); return probe.delete(); }
		catch(IOException e){ return false; }
	}
	static String safeName(String name){
		String s = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
		while(s.startsWith(".")) s = s.substring(1);
		return s.isEmpty() ? "Program" : s;
	}

	/**
	 * The start of a portable run (PCARD.main, before anything is launched): only one run per folder, its disks mounted, its
	 * settings handed to the launcher's store for the program, and HyperZebra quits once the program has quit. The program's
	 * path, or null when it cannot be run (the user has been told; HyperZebra quits).
	 */
	static String startUp(){
		final PortableProgram p = active();
		if(p==null){ fail(null, text("The portable program could not be read.")+"\n"+System.getProperty("hz.portable")); return null; }
		try{
			FileChannel channel = FileChannel.open(new File(p.folder, LOCK).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
			lock = channel.tryLock();
			if(lock==null){ fail(p, text("This portable program is running already.")); return null; }
		}catch(IOException | java.nio.channels.OverlappingFileLockException e){ System.err.println("Portable program: no lock: "+e); }
		final File program = p.program();
		if(!program.exists()){ fail(p, text("The program is missing from the portable program.")+"\n"+program); return null; }
		for(File disk: p.disks()){
			try{ DiskImages.mount(disk, null); }
			catch(IOException | RuntimeException e){ System.err.println("Portable program: cannot mount "+disk+": "+e.getMessage()); }
		}
		LauncherStore store = LauncherStore.get();
		store.putSettings(program, p.settings());
		PCARD.vmScreenForThisRun(p.vmDepth(), p.vmScreen());
		// the settings the user changes while it runs (Application Settings, Fix Garbled Text…) go back into the folder
		LauncherStore.addListener(new LauncherStore.Listener(){
			String last = settingsText(p.settings());
			public void storeChanged(){
				AppSettings s = store.settingsFor(program);
				String now = settingsText(s==null ? new AppSettings() : s);
				if(now.equals(last)) return;
				last = now;
				p.putSettings(s==null ? new AppSettings() : s);
				try{ p.write(); }catch(IOException e){ System.err.println("Portable program: cannot save its settings: "+e.getMessage()); }
			}
		});
		MacApp68k.addListener(new MacApp68k.Listener(){
			public void applicationLaunched(MacApp68k app){}
			public void applicationFinished(MacApp68k app){
				if(app.service) return;
				for(MacApp68k a: MacApp68k.runningApplications()) if(!a.finished && !a.service && a!=app) return;
				PCARD.quitFromMenu();
			}
		});
		return program.getPath();
	}
	private static String settingsText(AppSettings s){
		Properties q = new Properties(); LauncherStore.writeSettings(q, "s", s);
		return new java.util.TreeMap<Object,Object>(q).toString();
	}
	/** Says why the run cannot go on, then quits. */
	static void fail(PortableProgram p, String why){
		System.err.println("Portable program: "+why.replace('\n', ' '));
		if(!java.awt.GraphicsEnvironment.isHeadless()){
			try{ javax.swing.SwingUtilities.invokeAndWait(() -> javax.swing.JOptionPane.showMessageDialog(null, why, p==null ? "HyperZebra" : p.name(), javax.swing.JOptionPane.ERROR_MESSAGE)); }
			catch(Exception ignored){}
		}
		System.exit(1);
	}

	// ------------------------------------------------------------------ opening one from an ordinary HyperZebra

	/**
	 * Runs the portable program in {@code folder} as a HyperZebra process of its own (this one keeps the user's own
	 * HyperZebra HD): the jpackage launcher, or this Java with the same class path.
	 */
	static void openInNewProcess(File folder) throws IOException {
		folder = folderOf(folder).getAbsoluteFile();
		List<String> command = new ArrayList<String>();
		String app = System.getProperty("jpackage.app-path");
		if(app!=null && !app.isEmpty() && new File(app).canExecute()) command.add(app);
		else{
			command.add(new File(new File(System.getProperty("java.home"), "bin"), File.separatorChar=='\\' ? "java.exe" : "java").getPath());
			command.add("--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED");
			command.add("--enable-native-access=ALL-UNNAMED");
			for(String option: new String[]{"hz.appledouble", "hz.language", "hz.zoom"}){ String v = System.getProperty(option); if(v!=null) command.add("-D"+option+"="+v); }
			command.add("-cp"); command.add(System.getProperty("java.class.path"));
			command.add("HyperZebra");
		}
		command.add("--portable"); command.add(folder.getPath());
		ProcessBuilder pb = new ProcessBuilder(command);
		pb.directory(new File(System.getProperty("user.dir", ".")));
		pb.redirectErrorStream(true);
		pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
		pb.environment().remove("HYPERZEBRA_RELAUNCHED");
		pb.start();
	}

	/** Takes {@code --portable <folder>} (or a lone .hzportable folder) out of the start-up arguments into hz.portable. */
	static String[] takeArguments(String[] args){
		List<String> rest = new ArrayList<String>();
		for(int i=0; i<args.length; i++){
			if(args[i].equals("--portable") && i+1<args.length){ System.setProperty("hz.portable", args[++i]); continue; }
			if(args.length==1 && System.getProperty("hz.portable")==null && isPortable(new File(args[i]))){ System.setProperty("hz.portable", args[i]); continue; }
			rest.add(args[i]);
		}
		return rest.toArray(new String[0]);
	}

	// ------------------------------------------------------------------ files

	/**
	 * Copies a file or folder with Mac forks. {@code sidecars}: resource forks and Finder info go into AppleDouble "._" sidecars
	 * (a portable program for Windows or Linux), else as this host keeps them.
	 */
	static void copyTree(File from, File to, boolean sidecars) throws IOException {
		if(from.isDirectory()){
			if(!to.mkdirs() && !to.isDirectory()) throw new IOException("cannot create "+to);
			byte[] info = FinderInfo68k.stored(from);
			if(info!=null && !sidecars) try{ FinderInfo68k.write(to, info); }catch(RuntimeException ignored){}
			if(info!=null && sidecars && !allZero(info)) Files.write(ResourceFile68k.AppleDouble.sidecarOf(to).toPath(), ResourceFile68k.AppleDouble.build(new byte[0], info32(info)));
			File[] children = from.listFiles();
			if(children!=null) for(File c: children){
				String n = c.getName();
				if(n.startsWith("._") || n.equals(".DS_Store") || n.equals("__MACOSX") || n.equals(LOCK)) continue; // sidecars go with their file
				if(Files.isSymbolicLink(c.toPath())) continue;
				copyTree(c, new File(to, n), sidecars);
			}
			return;
		}
		copyFile(from, to, sidecars);
	}
	static void copyFile(File from, File to, boolean sidecars) throws IOException {
		if(!sidecars){ WorkingCopies.copyFile(from, to); return; }
		Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING); // the data alone: no forks or Finder info in extended attributes
		to.setLastModified(from.lastModified());
		ResourceFile68k probe = new ResourceFile68k(from);
		byte[] fork = ResourceFile68k.readForkBytes(from, probe);
		if(probe.storage==ResourceFile68k.Storage.MACBINARY) fork = null; // the container carries it in the data
		byte[] info = FinderInfo68k.stored(from);
		boolean hasFork = fork!=null && fork.length>0, hasInfo = info!=null && !allZero(info);
		if(hasFork || hasInfo) Files.write(ResourceFile68k.AppleDouble.sidecarOf(to).toPath(), ResourceFile68k.AppleDouble.build(hasFork ? fork : new byte[0], info32(info)));
	}
	/** Finder info as a sidecar holds it: FInfo and FXInfo, 32 bytes. */
	private static byte[] info32(byte[] info){ return info==null ? null : java.util.Arrays.copyOf(info, 32); }
	private static boolean allZero(byte[] b){ for(byte x: b) if(x!=0) return false; return true; }
	static long[] size(File f, long[] acc){
		acc[1]++;
		if(f.isFile()){ acc[0] += f.length(); File fork = new File(f, "..namedfork/rsrc"); if(File.separatorChar=='/' && fork.isFile()) acc[0] += fork.length(); return acc; }
		File[] children = f.listFiles();
		if(children!=null) for(File c: children) if(!Files.isSymbolicLink(c.toPath())) size(c, acc);
		return acc;
	}
	static void deleteTree(File f){
		if(f==null || !f.exists() && !Files.isSymbolicLink(f.toPath())) return;
		if(f.isDirectory() && !Files.isSymbolicLink(f.toPath())){ File[] c = f.listFiles(); if(c!=null) for(File x: c) deleteTree(x); }
		if(!f.delete()) System.err.println("Portable program: cannot delete "+f);
	}

	static String text(String s){ return International.t(s); }
}
