import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

/**
 * "Export as Application…" of a program: packs it into a portable program ({@link PortableProgram}) - the application alone
 * or every file of its folder, the parts of the virtual System Folder it uses (extensions, control panels, fonts, its
 * preferences…), the disk images mounted now and its Application Settings, with the VM settings it follows written in so it
 * starts the same elsewhere - and makes that into an application ({@link PortableExport}).
 */
final class PortableMaker {
	private PortableMaker(){}

	/** Tests: answers the folder choosers (the title → the folder, null = cancel) and takes the made folder instead of the dialog that offers it. */
	static volatile java.util.function.Function<String, File> folderChooser;
	static volatile java.util.function.Consumer<File> madeListener;

	/** One thing from HyperZebra HD that may go into the portable program. */
	static final class Item {
		final File file; final String group; boolean included, fixed; long bytes = -1;
		Item(File file, String group, boolean included){ this.file = file; this.group = group; this.included = included; }
	}

	/** What to pack. */
	static final class Plan {
		File program, source; String name;
		/** The program file, or the Mac OS 9 package ("X.app" folder) that holds it: what "the application only" copies. */
		File unit;
		/** The folder the application is in (its other files), or null when that is no folder of its own (the disk's top, Documents…). */
		File folder;
		/** Copy the folder's files ({@link #folderItems} that are included) rather than the application alone. */
		boolean wholeFolder;
		/** The folder's own entries; the one holding the application is always included ({@link Item#fixed}). */
		final List<Item> folderItems = new ArrayList<Item>();
		final List<Item> items = new ArrayList<Item>();
		final List<File> disks = new ArrayList<File>();
		/** The mounted disk images as rows (the user may leave some out); {@link #disks} is used when there are none (tests). */
		final List<Item> diskItems = new ArrayList<Item>();
		/** Resource forks into AppleDouble sidecars (for Windows and Linux) instead of this host's way. */
		boolean sidecars;
		/** For the web (ClassicAppWebExport): forks as sidecars, no disk images, the System Folder's items left out unless checked */
		boolean web;
		/** For the web, a 3D program: its depth in a headset (manifest "stereo") */
		ClassicAppWebExport.Stereo stereo = ClassicAppWebExport.Stereo.DEFAULT;
	}

	private static final String[] COMMON_WORDS = {"the", "and", "for", "pro", "plus", "demo", "lite", "deluxe", "edition", "version", "app", "application", "program", "player", "mac", "macintosh", "68k", "ppc", "fat"};

	/** A plan with sensible choices: the program's own folder, every extension, control panel and font, its own preferences. */
	static Plan plan(File program){
		Plan p = new Plan();
		p.program = MacApp68k.programOf(program).getAbsoluteFile();
		p.name = StackFiles.displayName(p.program);
		p.source = source(p.program);
		p.unit = p.program;
		for(File f = p.program.getParentFile(); f!=null; f = f.getParentFile()) if(f.getName().toLowerCase(Locale.ROOT).endsWith(".app")){ p.unit = f; break; }
		p.folder = p.source.isDirectory() && !p.source.equals(p.unit) ? p.source : ownFolder(p.unit.getParentFile()) ? p.unit.getParentFile() : null;
		p.wholeFolder = p.folder!=null && p.source.isDirectory();
		if(p.folder!=null){
			File holder = p.unit; while(holder.getParentFile()!=null && !canonical(holder.getParentFile()).equals(canonical(p.folder))) holder = holder.getParentFile();
			for(File c: sorted(p.folder.listFiles())){
				String n = c.getName();
				if(n.startsWith(".") || n.equals("__MACOSX")) continue;
				Item it = new Item(c, "", true);
				it.fixed = canonical(c).equals(canonical(holder));
				p.folderItems.add(it);
			}
		}
		File hd = FileSystem68k.bootVolumeDirectory(), sys = new File(hd, "System Folder");
		int creator = FinderInfo68k.creator(p.program);
		List<String> words = words(p.name);
		// shown folder by folder: what belongs to the program first (its preferences and support files), then what all programs share
		String[] order = {"Preferences", "Application Support", "Extensions", "Control Panels", "Fonts", "System Folder"};
		java.util.Map<String, List<Item>> groups = new java.util.LinkedHashMap<String, List<Item>>();
		for(String g: order) groups.put(g, new ArrayList<Item>());
		for(File f: sorted(sys.listFiles())){
			String n = f.getName();
			if(n.startsWith(".")) continue;
			if(n.equals("Extensions") || n.equals("Control Panels") || n.equals("Fonts")){
				for(File c: sorted(f.listFiles())) if(!c.getName().startsWith(".")) groups.get(n).add(new Item(c, n, true));
			}else if(n.equals("Preferences") || n.equals("Application Support")){
				for(File c: sorted(f.listFiles())) if(!c.getName().startsWith(".")) groups.get(n).add(new Item(c, n, belongs(c, creator, words)));
			}else{
				boolean disabled = n.contains("Disabled") || n.contains("使用停止");
				boolean system = n.equals("System") || n.equals("Finder") || n.equals("Text Encodings") || n.equals("ColorSync Profiles") || n.equals("Apple Menu Items");
				groups.get("System Folder").add(new Item(f, "System Folder", !disabled && (system || belongs(f, creator, words))));
			}
		}
		for(List<Item> g: groups.values()) p.items.addAll(g);
		for(DiskImages.Mounted m: DiskImages.mounted()) if(m.image!=null && m.image.isFile()) p.diskItems.add(new Item(m.image, "Disk images", true));
		p.sidecars = !ResourceFile68k.nativeForks();
		return p;
	}

	/**
	 * What of the program is copied: its own folder (where it sits in HyperZebra HD: the folder at the top of the disk that holds
	 * it, or the one inside Applications / Working Copies), a Mac OS 9 package as a whole, else its folder when it is its own
	 * (WorkingCopies), else the file alone.
	 */
	static File source(File program){
		File hd = canonical(FileSystem68k.bootVolumeDirectory()), f = canonical(program);
		for(File p = f.getParentFile(); p!=null; p = p.getParentFile()) if(p.getName().toLowerCase(Locale.ROOT).endsWith(".app")){ f = p; break; }
		if(f.getPath().startsWith(hd.getPath()+File.separator)){
			File child = f;
			while(child.getParentFile()!=null && !child.getParentFile().equals(hd)) child = child.getParentFile();
			String n = child.getName();
			if(child.equals(f)) return f; // at the top of the disk: the file alone
			if((n.equals("Applications") || n.equals("Working Copies")) && child.isDirectory()){
				File inner = f; while(inner.getParentFile()!=null && !inner.getParentFile().equals(child)) inner = inner.getParentFile();
				return inner;
			}
			if(n.equals("System Folder")) return f;
			return child;
		}
		return WorkingCopies.source(program);
	}

	/** A folder that may be copied as the application's own: not the top of a disk, nor the user's home or main folders. */
	static boolean ownFolder(File folder){
		if(folder==null || folder.getParentFile()==null) return false;
		File c = canonical(folder), home = canonical(new File(System.getProperty("user.home", ".")));
		if(c.equals(home) || c.equals(canonical(FileSystem68k.bootVolumeDirectory())) || c.getParentFile()==null) return false;
		for(String main: new String[]{"Desktop", "Documents", "Downloads", "Applications", "Library", "Working Copies"})
			if(c.getName().equals(main) && (c.getParentFile().equals(home) || c.getParentFile().equals(canonical(FileSystem68k.bootVolumeDirectory())))) return false;
		return !c.getPath().equals("/Applications") && !c.getPath().equals("/Volumes");
	}

	private static boolean belongs(File f, int creator, List<String> words){
		if(creator!=0 && f.isFile() && FinderInfo68k.creator(f)==creator) return true;
		String n = f.getName().toLowerCase(Locale.ROOT);
		for(String w: words) if(n.contains(w)) return true;
		return false;
	}
	/** The words of a program's name worth matching file names with ("Lode Runner 2.0" → lode, runner). */
	static List<String> words(String name){
		List<String> r = new ArrayList<String>();
		for(String w: name.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")){
			if(w.length()<3 && !(w.length()>=2 && w.codePoints().anyMatch(c -> c>0x2e80))) continue; // short words only in Japanese
			if(w.chars().allMatch(Character::isDigit)) continue;
			boolean common = false; for(String c: COMMON_WORDS) if(c.equals(w)) common = true;
			if(!common) r.add(w);
		}
		return r;
	}
	private static File[] sorted(File[] files){ if(files==null) return new File[0]; java.util.Arrays.sort(files); return files; }
	private static File canonical(File f){ try{ return f.getCanonicalFile(); }catch(IOException e){ return f.getAbsoluteFile(); } }

	/** Progress of {@link #make}: what is being copied. */
	interface Progress {
		void update(String what);
		/** A stage's own words (not a file being copied): update(stage(words)); the web export's mark */
		static String stage(String words){ return STAGE+words; }
		String STAGE = ClassicAppWebExport.Progress.STAGE;
	}

	/**
	 * The portable program {@code portable} as a folder for a web site in {@code parent} ("name (Web)", another name when that
	 * is taken), from the player files in {@code player} (ClassicAppWebExport). Returns the folder.
	 */
	static File exportWeb(File portable, File player, File parent, Progress progress) throws IOException { return exportWeb(portable, player, parent, progress, null); }
	/** stereo: a 3D program's depth in a headset (null: the default) */
	static File exportWeb(File portable, File player, File parent, Progress progress, ClassicAppWebExport.Stereo stereo) throws IOException {
		PortableProgram p = PortableProgram.read(portable);
		AppSettings s = p.settings();
		ClassicAppWebExport.Program program = new ClassicAppWebExport.Program(p.name(), p.hd(), p.program(), p.icon(),
			ClassicAppWebExport.screen(s==null || s.screenSize==null ? p.vmScreen() : s.screenSize), s==null ? null : ClassicAppWebExport.speed(s.mips, s.realSpeed));
		program.settings(s);
		// (a VM setting of 256 colours or fewer is the page's too; thousands or millions are left to the player, which lowers them for a program that needs it)
		if(program.depth==null && (s==null || s.depth==null) && p.vmDepth()>0 && p.vmDepth()<=8) program.depth = p.vmDepth();
		if(stereo!=null) program.stereo = stereo;
		return ClassicAppWebExport.export(program, player, unique(parent, PortableProgram.safeName(p.name())+" (Web)"), progress==null ? null : progress::update);
	}

	/** Makes the portable program "{@code plan.name}.hzportable" in {@code parent} (a new name when that is taken). */
	static File make(Plan plan, File parent, Progress progress) throws IOException {
		if(plan.web) plan.sidecars = true; // (the browser's files have no forks of their own: "._name" beside each file)
		File folder = unique(parent, PortableProgram.safeName(plan.name)+PortableProgram.EXTENSION);
		File part = new File(parent, "."+folder.getName()+".part");
		PortableProgram.deleteTree(part);
		try{
			File hd = new File(part, PortableProgram.HD), myHd = canonical(FileSystem68k.bootVolumeDirectory());
			File sys = new File(hd, "System Folder");
			for(String n: new String[]{"Preferences", "Extensions", "Control Panels", "Fonts"}) new File(sys, n).mkdirs();
			// the program where it was on HyperZebra HD (paths it stored in its preferences still hold), else in Applications
			File source = canonical(plan.wholeFolder && plan.folder!=null ? plan.folder : plan.unit!=null ? plan.unit : plan.source);
			File target = source.getPath().startsWith(myHd.getPath()+File.separator) ? PortableProgram.resolve(hd, PortableProgram.relative(myHd, source))
				: new File(new File(hd, "Applications"), source.getName());
			target.getParentFile().mkdirs();
			if(progress!=null) progress.update(source.getName());
			if(plan.wholeFolder && plan.folder!=null && !plan.folderItems.isEmpty()){
				target.mkdirs();
				byte[] info = FinderInfo68k.stored(source);
				if(info!=null && !plan.sidecars) try{ FinderInfo68k.write(target, info); }catch(RuntimeException ignored){}
				for(Item it: plan.folderItems){
					if(!it.included && !it.fixed) continue;
					if(progress!=null) progress.update(it.file.getName());
					PortableProgram.copyTree(it.file, new File(target, it.file.getName()), plan.sidecars);
				}
			}else PortableProgram.copyTree(source, target, plan.sidecars);
			File program = source.equals(canonical(plan.program)) ? target : new File(target, source.toPath().relativize(canonical(plan.program).toPath()).toString());
			for(Item it: plan.items){
				if(!it.included || !it.file.exists()) continue;
				File to = PortableProgram.resolve(hd, PortableProgram.relative(myHd, canonical(it.file)));
				if(to.exists()) continue;
				if(progress!=null) progress.update(it.file.getName());
				to.getParentFile().mkdirs();
				PortableProgram.copyTree(it.file, to, plan.sidecars);
			}
			Properties props = new Properties();
			props.setProperty("format", Integer.toString(PortableProgram.FORMAT));
			props.setProperty("name", plan.name);
			props.setProperty("id", java.util.UUID.randomUUID().toString());
			props.setProperty("program", PortableProgram.relative(hd, program));
			props.setProperty("created", java.time.OffsetDateTime.now().withNano(0).toString());
			props.setProperty("createdBy", HZ.AppName+" "+HZ.longVersion);
			props.setProperty("os", System.getProperty("os.name", ""));
			int d = 0;
			List<File> disks = new ArrayList<File>(plan.web ? List.of() : plan.disks);
			if(!plan.web) for(Item it: plan.diskItems) if(it.included) disks.add(it.file);
			for(File disk: disks){
				if(!disk.isFile()) continue;
				File to = unique(new File(part, PortableProgram.DISKS), disk.getName());
				to.getParentFile().mkdirs();
				if(progress!=null) progress.update(disk.getName());
				PortableProgram.copyFile(disk, to, plan.sidecars);
				props.setProperty("disk."+d++, PortableProgram.DISKS+"/"+to.getName());
			}
			props.setProperty("disk.count", Integer.toString(d));
			PortableProgram p = PortableProgram.created(part, props);
			p.putSettings(settingsFor(plan.program));
			p.putVmSettings(PCARD.screenDepth68k, PCARD.screenSize68k);
			p.write();
			writeIcon(plan.program, new File(part, PortableProgram.ICON));
			java.nio.file.Files.move(part.toPath(), folder.toPath());
		}catch(IOException | RuntimeException e){
			PortableProgram.deleteTree(part);
			throw e;
		}
		return folder;
	}

	/**
	 * The program's Application Settings with what it leaves to the VM settings written in (speed, dialogs…), so it
	 * starts the same on a computer whose settings differ. The display zoom stays the host's: it depends on the display.
	 * Colours and screen the user did not choose for this program are kept apart (PortableProgram.putVmSettings): written
	 * here they would look chosen, and a program that needs 256 colours or a compact Macintosh's screen would not get it.
	 */
	static AppSettings settingsFor(File program){
		AppSettings own = LauncherStore.enabled ? LauncherStore.get().settingsFor(program) : null;
		AppSettings s = own==null ? new AppSettings() : own.copy();
		s.grants.clear(); s.readOnly = null;
		if(s.screenTopLeft==null) s.screenTopLeft = PCARD.screenTopLeft68k;
		if(s.smoothZoom==null) s.smoothZoom = PCARD.smoothZoom68k;
		if(s.wideDialogs==null) s.wideDialogs = PCARD.wideFileDialogs68k;
		if(s.controlKeys==null) s.controlKeys = PCARD.controlKeysToPrograms68k;
		if(s.realSpeed==null && s.mips==null) s.realSpeed = PCARD.realSpeed68k;
		if(s.ppcJit==null) s.ppcJit = PCARD.ppcJit;
		return s;
	}

	/** The program's Processor setting (a fat one's: PowerPC or 68K code), null for the standard. */
	private static Boolean processor(File program){ AppSettings s = LauncherStore.enabled ? LauncherStore.get().settingsFor(program) : null; return s==null ? null : s.powerPC; }
	/** The program's icon (its bundle's, as the launcher shows it), 32 pixels: the standalone application's icon. */
	static void writeIcon(File program, File png){
		try{
			BufferedImage image = FinderIcons68k.ofDocument(program, FinderIcons68k.APPL, 32);
			if(image==null) image = FinderIcons68k.of(program);
			if(image!=null) javax.imageio.ImageIO.write(image, "png", png);
		}catch(IOException | RuntimeException e){ System.err.println("Portable program: no icon: "+e); }
	}

	static File unique(File dir, String name){
		File first = new File(dir, name);
		if(!first.exists()) return first;
		String base = name, ext = "";
		if(name.endsWith(PortableProgram.EXTENSION)){ base = name.substring(0, name.length()-PortableProgram.EXTENSION.length()); ext = PortableProgram.EXTENSION; }
		else{ int dot = name.lastIndexOf('.'); if(dot>0){ base = name.substring(0, dot); ext = name.substring(dot); } }
		for(int i=2;; i++){ File f = new File(dir, base+" "+i+ext); if(!f.exists()) return f; }
	}

	static String megabytes(long bytes){ return bytes<0 ? "" : bytes<1024*1024 ? Math.max(1, (bytes+1023)/1024)+" KB" : String.format(Locale.ROOT, "%.1f MB", bytes/1048576.0); }
	private static String text(String s){ return International.t(s); }

	// ------------------------------------------------------------------ the dialog

	/** A row of the dialog's list: an item of the plan under a heading ("The application's folder", "Disk images", "Preferences"…). */
	private static final class Row {
		final Item item; final String heading;
		Row(Item item, String heading){ this.item = item; this.heading = heading; }
	}

	/**
	 * "Export as Application…" of a program, in one step: what goes in (the application alone or every file of its folder, the
	 * System Folder items, the disk images - all listed, with a running total), what to export with, then where. A portable
	 * program is made in a temporary folder and put into the application (PortableExport).
	 */
	static void show(final Component owner, File program){
		final Plan plan = plan(program);
		// (owner null: the Apple menu of a program with no window open, MacAppHost.addHostAppleItems)
		final JDialog dialog = new JDialog(owner==null ? null : SwingUtilities.getWindowAncestor(owner), text("Export as Application"), java.awt.Dialog.ModalityType.MODELESS);
		JPanel content = new JPanel(new BorderLayout(8, 8));
		content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

		JPanel top = new JPanel(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.insets = new Insets(2, 2, 2, 6); c.anchor = GridBagConstraints.WEST;
		final JLabel intro = new JLabel("<html><body style='width:520px'>"+text("Makes an application that starts this program with a double-click. Everything checked in the list below goes into it, with the program's settings: the application needs nothing else from this computer.")+"</body></html>");
		c.gridx = 0; c.gridy = 0; c.gridwidth = 2; top.add(intro, c);
		c.gridwidth = 1; c.gridy = 1; top.add(new JLabel(text("Name:")), c);
		final JTextField name = new JTextField(plan.name, 28);
		c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; top.add(name, c);
		c.gridx = 0; c.gridy = 2; c.fill = GridBagConstraints.NONE; c.weightx = 0; c.anchor = GridBagConstraints.NORTHWEST;
		top.add(new JLabel(text("Program:")), c);
		final javax.swing.JRadioButton alone = new javax.swing.JRadioButton(text("The application only")+"  ("+StackFiles.composed(plan.unit.getName())+")");
		final javax.swing.JRadioButton whole = new javax.swing.JRadioButton(plan.folder==null ? text("All the files in the application's folder") : text("All the files in the application's folder")+"  (\""+StackFiles.composed(plan.folder.getName())+"\", "+plan.folderItems.size()+" "+text("items")+")");
		javax.swing.ButtonGroup g = new javax.swing.ButtonGroup(); g.add(alone); g.add(whole);
		(plan.wholeFolder ? whole : alone).setSelected(true);
		if(plan.folder==null){ whole.setEnabled(false); whole.setToolTipText(text("The application is not in a folder of its own.")); }
		JPanel radios = new JPanel(new java.awt.GridLayout(0, 1));
		radios.add(alone); radios.add(whole);
		c.gridx = 1; top.add(radios, c);
		c.gridx = 0; c.gridy = 3; c.anchor = GridBagConstraints.WEST; top.add(new JLabel(text("Export as:")), c);
		final javax.swing.JComboBox<PortableExport.Target> how = new javax.swing.JComboBox<PortableExport.Target>(PortableExport.targets().toArray(new PortableExport.Target[0]));
		c.gridx = 1; top.add(how, c);
		// a 3D program for the web: its depth in a headset (VR-SPEC-ja.md §10); shown with the web chosen
		final JPanel vr = stereoRow(plan);
		final JLabel vrLabel = new JLabel(text("In VR:"));
		final boolean threeD = vr!=null;
		if(threeD){ c.gridx = 0; c.gridy = 4; top.add(vrLabel, c); c.gridx = 1; top.add(vr, c); vr.setVisible(false); vrLabel.setVisible(false); }
		content.add(top, BorderLayout.NORTH);

		final List<Row> rows = new ArrayList<Row>();
		final Item unitItem = new Item(plan.unit, "", true); unitItem.fixed = true;
		final Runnable fillRows = () -> {
			rows.clear();
			if(plan.wholeFolder) for(Item it: plan.folderItems) rows.add(new Row(it, text("The application's folder")));
			else rows.add(new Row(unitItem, text("The application")));
			if(!plan.web) for(Item it: plan.diskItems) rows.add(new Row(it, text("Disk images"))); // (the browser mounts none)
			for(Item it: plan.items) rows.add(new Row(it, StackFiles.composed(it.group)));
		};
		fillRows.run();
		final JLabel summary = new JLabel(" ");
		final AbstractTableModel model = new AbstractTableModel(){
			public int getRowCount(){ return rows.size(); }
			public int getColumnCount(){ return 4; }
			public String getColumnName(int col){ return col==0 ? "" : text(col==1 ? "Item" : col==2 ? "Where" : "Size"); }
			public Class<?> getColumnClass(int col){ return col==0 ? Boolean.class : String.class; }
			public boolean isCellEditable(int row, int col){ return col==0 && !rows.get(row).item.fixed; }
			public Object getValueAt(int row, int col){
				Item it = rows.get(row).item;
				if(col==0) return it.included || it.fixed;
				if(col==1) return StackFiles.composed(it.file.getName())+(it.file.isDirectory() && !it.file.getName().toLowerCase(Locale.ROOT).endsWith(".app") ? " ▸" : "")+(it.fixed ? "  "+text("(always)") : "");
				if(col==2) return rows.get(row).heading;
				return megabytes(it.bytes);
			}
			public void setValueAt(Object v, int row, int col){ rows.get(row).item.included = Boolean.TRUE.equals(v); fireTableRowsUpdated(row, row); }
		};
		final Runnable sum = () -> {
			long[] prog = new long[2], system = new long[2], disks = new long[2];
			boolean pending = false;
			for(Row r: rows){
				Item it = r.item;
				if(!(it.included || it.fixed)) continue;
				long b = it.bytes; if(b<0){ pending = true; b = 0; }
				long[] acc = plan.items.contains(it) ? system : plan.diskItems.contains(it) ? disks : prog;
				acc[0] += b; acc[1]++;
			}
			PortableExport.Target t = (PortableExport.Target)how.getSelectedItem();
			long extra = t==null ? 0 : t.runtimeBytes();
			String s = text("Goes into the application:")+" "+text("program")+" "+prog[1]+" "+text("items")+" "+megabytes(prog[0])
				+" · "+text("System Folder")+" "+system[1]+" "+text("items")+" "+megabytes(system[0])
				+" · "+text("disk images")+" "+disks[1]+(disks[1]>0 ? " "+megabytes(disks[0]) : "")
				+" · "+text("about")+" "+megabytes(prog[0]+system[0]+disks[0]+extra)+" "+text(t!=null && t.web ? "with the web player" : "with HyperZebra and Java")+(pending ? " …" : "");
			if(t!=null && t.web) s += "\n"+text("Anyone who opens the page can download everything checked here.");
			summary.setText("<html><body style='width:600px'>"+s.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>")+"</body></html>");
		};
		model.addTableModelListener(e -> sum.run());
		how.addActionListener(e -> sum.run());
		// the web: the System Folder's items (preferences, extensions, fonts…) left out unless checked, as they were again after
		// another choice; an application the browser cannot run, and which code a fat one runs there, are said under the list
		final java.util.Map<Item, Boolean> beforeWeb = new java.util.HashMap<Item, Boolean>();
		final String webRefusal = ClassicAppWebExport.refusal(plan.program);
		final boolean fat = ClassicAppWebExport.isFat(plan.program);
		final boolean fatPpc = fat && ClassicAppWebExport.runsPowerPc(plan.program, processor(plan.program), ClassicAppWebExport.playerFolder());
		final JLabel webNote = new JLabel(" ");
		final JTable table = new JTable(model);
		table.getColumnModel().getColumn(0).setMaxWidth(28);
		table.getColumnModel().getColumn(1).setPreferredWidth(270);
		table.getColumnModel().getColumn(2).setPreferredWidth(170);
		table.getColumnModel().getColumn(3).setPreferredWidth(70);
		table.getColumnModel().getColumn(3).setMaxWidth(90);
		// each heading's first row stands out, so the list reads as sections
		table.setDefaultRenderer(String.class, new javax.swing.table.DefaultTableCellRenderer(){
			@Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col){
				Component comp = super.getTableCellRendererComponent(t, v, sel, focus, row, col);
				boolean first = row==0 || !rows.get(row).heading.equals(rows.get(row-1).heading);
				comp.setFont(comp.getFont().deriveFont(col==2 && first ? java.awt.Font.BOLD : java.awt.Font.PLAIN));
				if(col==2 && !first && !sel) setForeground(java.awt.Color.GRAY); else if(!sel) setForeground(t.getForeground());
				return comp;
			}
		});
		alone.addActionListener(e -> { plan.wholeFolder = false; fillRows.run(); model.fireTableDataChanged(); });
		whole.addActionListener(e -> { plan.wholeFolder = true; fillRows.run(); model.fireTableDataChanged(); });

		JPanel middle = new JPanel(new BorderLayout(4, 4));
		JPanel heading = new JPanel(new BorderLayout());
		heading.add(new JLabel(text("Contents of the application (the program's own preferences are chosen):")), BorderLayout.WEST);
		JPanel all = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
		JButton every = new JButton(text("Select All")), none = new JButton(text("Select None"));
		every.setToolTipText(text("Checks the rows that are selected, or every row."));
		none.setToolTipText(text("Unchecks the rows that are selected, or every row."));
		all.add(every); all.add(none);
		heading.add(all, BorderLayout.EAST);
		final java.util.function.Consumer<Boolean> check = on -> {
			int[] sel = table.getSelectedRows();
			if(sel.length<=1){ for(Row r: rows) r.item.included = on; }
			else for(int r: sel) rows.get(r).item.included = on;
			model.fireTableDataChanged();
		};
		every.addActionListener(e -> check.accept(true));
		none.addActionListener(e -> check.accept(false));
		middle.add(heading, BorderLayout.NORTH);
		JScrollPane scroll = new JScrollPane(table);
		scroll.setPreferredSize(new Dimension(620, 320));
		middle.add(scroll, BorderLayout.CENTER);
		middle.add(summary, BorderLayout.SOUTH);
		content.add(middle, BorderLayout.CENTER);

		final JLabel status = new JLabel(" ");
		final JButton export = new JButton(text("Export…")), cancel = new JButton(text("Cancel"));
		JPanel bottom = new JPanel(new BorderLayout());
		bottom.add(status, BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
		buttons.add(cancel); buttons.add(export);
		bottom.add(buttons, BorderLayout.EAST);
		content.add(bottom, BorderLayout.SOUTH);
		final Runnable webMode = () -> {
			PortableExport.Target t = (PortableExport.Target)how.getSelectedItem();
			boolean web = t!=null && t.web;
			if(web!=plan.web){
				plan.web = web;
				if(web){ beforeWeb.clear(); for(Item it: plan.items){ beforeWeb.put(it, it.included); it.included = false; } }
				else for(Item it: plan.items){ Boolean b = beforeWeb.get(it); if(b!=null) it.included = b; }
				fillRows.run(); model.fireTableDataChanged();
			}
			intro.setText("<html><body style='width:520px'>"+text(web ? "Makes a folder for a web site that runs this program in the browser. Everything checked in the list below goes into it, and visitors can download it."
				: "Makes an application that starts this program with a double-click. Everything checked in the list below goes into it, with the program's settings: the application needs nothing else from this computer.")+"</body></html>");
			export.setEnabled(!(web && webRefusal!=null));
			if(threeD && vr.isVisible()!=(web && webRefusal==null)){ vr.setVisible(web && webRefusal==null); vrLabel.setVisible(web && webRefusal==null); if(dialog.isVisible()) dialog.pack(); }
			webNote.setForeground(web && webRefusal!=null ? new java.awt.Color(0xB3261E) : java.awt.Color.GRAY);
			webNote.setText(!web ? " " : webRefusal!=null ? text("Cannot export for the web:")+" "+webRefusal
				: !fat ? " " : fatPpc ? text("It has PowerPC and 68K code: the browser runs its PowerPC code. Try it there before you publish it.")
				: text("It has PowerPC and 68K code: the browser runs its 68K code. Try it there before you publish it."));
		};
		how.addActionListener(e -> webMode.run());
		JPanel headingAndNote = new JPanel(new BorderLayout());
		headingAndNote.add(heading, BorderLayout.NORTH); headingAndNote.add(webNote, BorderLayout.SOUTH);
		middle.add(headingAndNote, BorderLayout.NORTH);
		dialog.setContentPane(content);
		dialog.getRootPane().setDefaultButton(export);
		webMode.run();
		sum.run();
		dialog.pack();
		dialog.setLocationRelativeTo(owner);
		dialog.setVisible(true);

		// sizes in the background: Extensions can hold hundreds of files
		Thread sizes = new Thread(() -> {
			List<Item> measured = new ArrayList<Item>();
			measured.add(unitItem); measured.addAll(plan.folderItems); measured.addAll(plan.diskItems); measured.addAll(plan.items);
			for(Item it: measured){
				it.bytes = PortableProgram.size(it.file, new long[2])[0];
				SwingUtilities.invokeLater(model::fireTableDataChanged);
			}
		}, "Export sizes");
		sizes.setDaemon(true); sizes.start();

		cancel.addActionListener(e -> dialog.dispose());
		export.addActionListener(e -> {
			String n = name.getText().trim();
			plan.name = n.isEmpty() ? plan.name : n;
			final PortableExport.Target target = (PortableExport.Target)how.getSelectedItem();
			PortableExport.Runtime picked = null;
			if(target.pick){ picked = runtimePicker!=null ? runtimePicker.get() : PortableExport.pickRuntime(dialog); if(picked==null) return; }
			final PortableExport.Runtime runtime = picked;
			final File parent = chooseFolder(dialog, text(target.web ? "Where to save the web folder" : "Where to save the application"));
			if(parent==null) return;
			export.setEnabled(false); cancel.setEnabled(false); table.setEnabled(false); alone.setEnabled(false); whole.setEnabled(false); how.setEnabled(false);
			Thread t = new Thread(() -> {
				File work = null;
				try{
					work = java.nio.file.Files.createTempDirectory("hz-export").toFile();
					Progress progress = what -> SwingUtilities.invokeLater(() -> status.setText(what.startsWith(Progress.STAGE) ? what.substring(Progress.STAGE.length())
						: text("Copying")+" "+StackFiles.composed(what)+"…"));
					File portable = make(plan, work, progress);
					final File made = target.web ? exportWeb(portable, ClassicAppWebExport.playerFolder(), parent, progress, plan.stereo)
						: PortableExport.export(portable, target, runtime, parent, progress);
					SwingUtilities.invokeLater(() -> { dialog.dispose(); done(owner, made, target); });
				}catch(IOException | RuntimeException ex){
					ex.printStackTrace();
					SwingUtilities.invokeLater(() -> {
						status.setText(" "); export.setEnabled(true); cancel.setEnabled(true); table.setEnabled(true); alone.setEnabled(true); whole.setEnabled(plan.folder!=null); how.setEnabled(true);
						JOptionPane.showMessageDialog(dialog, text("The application could not be exported.")+"\n"+ex.getMessage(), text("Export as Application"), JOptionPane.ERROR_MESSAGE);
					});
				}finally{
					PortableProgram.deleteTree(work);
				}
			}, "Export as application");
			t.start();
		});
	}

	/**
	 * The depth row of a 3D program (null for one without 3D): "the 3D with depth" on or off, how deep, where the screen
	 * sits; each change goes into plan.stereo at once. A headset's wearer can change both again there (kept in that browser).
	 */
	static JPanel stereoRow(final Plan plan){
		if(plan.program==null || !ClassicAppWebExport.uses3d(plan.program, processor(plan.program))) return null;
		final ClassicAppWebExport.Stereo s0 = plan.stereo;
		final javax.swing.JCheckBox on = new javax.swing.JCheckBox(text("3D with depth"), s0.on);
		on.setToolTipText(text("In a headset each eye sees its own picture."));
		final javax.swing.JSlider strength = new javax.swing.JSlider(0, 50, (int)Math.round(s0.strength*1000));
		strength.setToolTipText(text("How deep the 3D looks."));
		final javax.swing.JSlider screen = new javax.swing.JSlider(0, 100, (int)Math.round(s0.convergence*100));
		screen.setToolTipText(text("How much of the scene is behind the screen."));
		for(javax.swing.JSlider sl: new javax.swing.JSlider[]{strength, screen}) sl.setPreferredSize(new Dimension(120, sl.getPreferredSize().height));
		final Runnable apply = () -> {
			double st = strength.getValue()/1000.0;
			plan.stereo = new ClassicAppWebExport.Stereo(on.isSelected(), st, screen.getValue()/100.0, st);
			strength.setEnabled(on.isSelected()); screen.setEnabled(on.isSelected());
		};
		on.addActionListener(e -> apply.run());
		strength.addChangeListener(e -> apply.run());
		screen.addChangeListener(e -> apply.run());
		JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		row.add(on);
		row.add(new JLabel(text("Depth:"))); row.add(strength);
		row.add(new JLabel(text("Screen position:"))); row.add(screen);
		apply.run();
		return row;
	}

	/** Tests: the release to export with when the target picks one. */
	static volatile java.util.function.Supplier<PortableExport.Runtime> runtimePicker;

	/** After exporting: where it is, what to do with it. */
	static void done(Component owner, File made, PortableExport.Target target){
		java.util.function.Consumer<File> l = madeListener;
		if(l!=null){ l.accept(made); return; }
		long[] size = PortableProgram.size(made, new long[2]);
		// the end every export has (GDialog.exported): [Try in Browser] [Show in Finder] [OK], Return = OK
		java.awt.Window window = owner==null ? null : owner instanceof java.awt.Window ? (java.awt.Window)owner : SwingUtilities.getWindowAncestor(owner);
		String message = text(target.web ? "The web folder was exported:" : "The application was exported:")+"\n"+made.getPath()+" ("+megabytes(size[0])+")\n\n"+target.note();
		String tryIt = target.web ? text("Try in Browser") : null;
		String clicked = GDialog.exported(window, message, made, tryIt);
		if(tryIt!=null && tryIt.equals(clicked)) WebExportDialog.startTestServer(made);
	}

	static File chooseFolder(Component owner, String title){
		java.util.function.Function<String, File> c = folderChooser;
		if(c!=null) return c.apply(title);
		JFileChooser chooser = new JFileChooser(new File(System.getProperty("user.home"), "Desktop").isDirectory() ? new File(System.getProperty("user.home"), "Desktop") : new File(System.getProperty("user.home")));
		chooser.setDialogTitle(title);
		chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
		chooser.setAcceptAllFileFilterUsed(false);
		return chooser.showDialog(owner, text("Choose"))==JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
	}
}
