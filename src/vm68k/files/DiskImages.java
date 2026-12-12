import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Disk images mounted for Mac programs. Mounting reads the image ({@link DiskImage}) and writes its volume, both forks and
 * the Finder information of every file, into a hidden cache folder in the state directory. That folder becomes a volume
 * of every 68K/PowerPC program launched afterwards, and of those already running (they get a disk-inserted event).
 * Edits belong to the working copy. The extracted copy lives only while it is needed: it is
 * deleted when the disk is unmounted (or, when a running program still has it, once that program quits), when HyperZebra
 * quits, and - for copies a crash left behind - at the next start. "Extract" writes the same tree into a folder the user
 * chooses, as ordinary writable files.
 */
class DiskImages {
	private DiskImages(){}
	enum Mode { AUTO, READ_ONLY, WORKING_COPY }

	/** A mounted image: its volume name as programs see it and the host folder that holds the volume. */
	static final class Mounted {
		final File image,folder;final String name,description;final int files;
		/** Size of the volume in bytes (a floppy is 1.44 MB, a CD 600 MB): what the File Manager reports as its capacity. */
		final long capacity;
		/** Optical images need a CD driver identity even when their HFS contents look like a hard disk. */
		final boolean optical,readOnly;
		String savedSignature;
		Mounted(File image,File folder,String name,String description,int files,long capacity,boolean optical,boolean readOnly){
			this.image=image;this.folder=folder;this.name=name;this.description=description;this.files=files;this.capacity=capacity;
			this.optical=optical;this.readOnly=readOnly;
		}
		@Override public String toString(){return name;}
	}

	/** Progress of a long extraction: files done out of all, the name at hand. */
	interface Progress{void update(int done,int total,String name);}

	static final List<Mounted> mounted=Collections.synchronizedList(new ArrayList<Mounted>());
	/** The extracted files of mounted volumes whose entry carried {@link DiskImage.Entry#attributes}: canonical path -> bits. */
	private static final java.util.Map<String,Integer> fileAttributes=new java.util.concurrent.ConcurrentHashMap<String,Integer>();
	/** The ioFlAttrib bits besides the lock and the open forks that {@code file} of a mounted image has on its volume (0 for any other file). */
	static int attributesOf(File file){if(fileAttributes.isEmpty()||file==null)return 0;Integer bits=fileAttributes.get(canonical(file).getPath());return bits==null?0:bits;}
	/** The file numbers (catalog node IDs) the extracted files of mounted images had on their volume: canonical path -> ID. */
	private static final java.util.Map<String,Integer> fileIds=new java.util.concurrent.ConcurrentHashMap<String,Integer>();
	/** The file number {@code file} of a mounted image has on its volume, or 0 (any other file): a master disk is told from a
	 *  copy by it - Autoscore's installer keeps its own file number, parent ID and the volume's date ("not a valid copy of your
	 *  Autoscore master disk" with the session's numbers). */
	static int fileIdOf(File file){if(fileIds.isEmpty()||file==null)return 0;Integer id=fileIds.get(canonical(file).getPath());return id==null?0:id;}
	private static boolean purged;

	/** The images mounted now, in mounting order. */
	static List<Mounted> mounted(){synchronized(mounted){return new ArrayList<Mounted>(mounted);}}
	/** The mounted image read from {@code image}, or null. */
	static Mounted mountedFrom(File image){
		File a=canonical(image);
		for(Mounted m:mounted())if(canonical(m.image).equals(a))return m;
		return null;
	}

	/** Whether {@code file} is a disk image that can be mounted (by its contents, whatever its name). */
	static boolean recognizes(File file){return DiskImage.recognizes(file);}
	/** A disk-image kind that is recognised but not read yet, or null. */
	static String unsupportedKind(File file){return DiskImage.unsupportedKind(file);}

	/**
	 * Mounts {@code image} (or answers the mount there already is). Slow for big images: call it away from the event thread.
	 * Running programs get the volume at their next event call.
	 */
	static Mounted mount(File image,Progress progress) throws IOException {
		return mount(image,progress,Mode.AUTO);
	}
	static synchronized Mounted mount(File image,Progress progress,Mode mode) throws IOException {
		File root=processFolder();
		if(!purged){purged=true;purgeStale();}
		installCleanup();
		File original=canonical(image);
		try(DiskImage disk=DiskImage.open(image)){
			boolean locked=disk.optical||disk.volume.writeProtected;
			if(mode==Mode.WORKING_COPY&&locked)throw new IOException(International.t("This disk is write-protected. Extract its files to edit them."));
			boolean readOnly=locked||mode==Mode.READ_ONLY||(mode==Mode.AUTO&&disk.readOnlyContainer);
			for(Mounted m:mounted())if(m.image.equals(original)&&m.readOnly==readOnly)return m;
			StackTextEncoding encoding=HostMacFiles.encodingOf(disk.volume);
			String name=uniqueVolumeName(HostMacFiles.volumeName(disk.volume,encoding));
			File slot;root.mkdirs();int n=1;do{slot=new File(root,"disk"+n++);}while(slot.exists());slot.mkdirs();
			File folder=new File(slot,HostMacFiles.hostName(name));
			Mounted m=new Mounted(original,folder,name,disk.container+" / "+disk.volume.kind,disk.volume.root.fileCount(),disk.source.length(),disk.optical,readOnly);
			try{
				extract(disk.volume,encoding,folder,progress,readOnly,true);
				if(!readOnly)m.savedSignature=DiskWorkingCopy.signature(folder);
			}
			catch(IOException|RuntimeException e){deleteTree(slot);throw e;}
			mounted.add(m);
			for(MacApp68k app:MacApp68k.runningApplications()){
				final Toolbox68k tb=app.toolbox;if(tb==null)continue;
				tb.laterAtEvent(new Runnable(){@Override public void run(){tb.files.mountImage(m);}});
			}
			return m;
		}
	}

	/**
	 * Copies the volume on a disk a program reads through its own driver (Disk Copy's image driver: _AddDrive then
	 * MountVol) to a locked folder, for that program alone - it is not in {@link #mounted()}, so neither the launcher nor
	 * other programs see it. {@link #release} gives it up; quitting HyperZebra removes it like the other copies.
	 */
	static Mounted extractDrive(String label,DiskImage.Source disk) throws IOException {
		File root=processFolder();
		synchronized(DiskImages.class){if(!purged){purged=true;purgeStale();}}
		installCleanup();
		try(DiskImage image=DiskImage.ofDisk(label,disk)){
			StackTextEncoding encoding=HostMacFiles.encodingOf(image.volume);
			String name=HostMacFiles.volumeName(image.volume,encoding);
			File slot;synchronized(DiskImages.class){root.mkdirs();int n=1;do{slot=new File(root,"drive"+n++);}while(slot.exists());slot.mkdirs();}
			File folder=new File(slot,HostMacFiles.hostName(name));
			try{extract(image.volume,encoding,folder,null,true,true);}
			catch(IOException|RuntimeException e){deleteTree(slot);throw e;}
			return new Mounted(new File(slot,label),folder,name,image.container+" / "+image.volume.kind,image.volume.root.fileCount(),disk.length(),image.optical,true);
		}
	}
	/** An empty, writable folder for a volume a program has just zeroed on its own drive (DIZero on its RAM disk); {@link #release} as for {@link #extractDrive}. */
	static Mounted emptyDrive(String label,String name,long capacity){
		File root=processFolder();
		installCleanup();
		File slot;synchronized(DiskImages.class){root.mkdirs();int n=1;do{slot=new File(root,"drive"+n++);}while(slot.exists());slot.mkdirs();}
		File folder=new File(slot,HostMacFiles.hostName(name));folder.mkdirs();
		return new Mounted(new File(slot,label),folder,name,"zeroed drive",0,capacity,false,false);
	}
	/** Gives up a copy made by {@link #extractDrive}: deleted once no running program has it as a volume. */
	static void release(Mounted m){
		synchronized(released){released.add(m);}
		deleteReleased();
	}

	/**
	 * Takes a disk away from programs launched from now on. Programs running now keep seeing it until they quit (a real Mac
	 * would ask them to let go first); its cache folder is removed the next time HyperZebra mounts an image after a restart.
	 */
	static void unmount(Mounted m){
		mounted.remove(m);
		synchronized(released){released.add(m);}
		deleteReleased();
	}
	/** Unmounts every disk; their copies go now or when the programs using them quit. */
	static void unmountAll(){for(Mounted m:mounted())unmount(m);}

	/** Unmounted disks whose copies are not deleted yet (a running program still has the volume). */
	private static final List<Mounted> released=new ArrayList<Mounted>();
	private static boolean cleanupInstalled;
	/** Deletes the copies of unmounted disks no running program uses any more. */
	static void deleteReleased(){
		List<Mounted> now;synchronized(released){now=new ArrayList<Mounted>(released);}
		for(Mounted m:now){
			if(inUse(m))continue;
			deleteTree(m.folder.getParentFile());
			synchronized(released){released.remove(m);}
		}
	}
	/** Whether a running program has the disk among its volumes. */
	static boolean inUse(Mounted m){
		File folder=canonical(m.folder);
		for(MacApp68k app:MacApp68k.runningApplications()){
			if(app.finished)continue;
			Toolbox68k tb=app.toolbox;if(tb==null||tb.files==null)continue;
			for(File v:new ArrayList<File>(tb.files.fileManager.volumes))if(canonical(v).equals(folder))return true;
		}
		return false;
	}
	/** Program ends retry the pending deletions; quitting HyperZebra removes this process's copies altogether. */
	private static synchronized void installCleanup(){
		if(cleanupInstalled)return;
		cleanupInstalled=true;
		MacApp68k.addListener(new MacApp68k.Listener(){
			@Override public void applicationLaunched(MacApp68k app){}
			@Override public void applicationFinished(MacApp68k app){Thread t=new Thread(DiskImages::deleteReleased,"Disk image cleanup");t.setDaemon(true);t.start();}
		});
		Toolbox68k.PARTS.atQuit(()->deleteTree(processFolder()),"Disk image cleanup at quit");
	}
	private static File processFolder(){return new File(cacheRoot(),Long.toString(Toolbox68k.PARTS.pid()));}

	/**
	 * At start-up (in the background): copies left by a HyperZebra that did not quit normally. Cheap when there are none.
	 */
	static void purgeStaleInBackground(){
		if(!new File(UiHost.get().appPathsStateDirectory(),".Disk Images").isDirectory())return;
		Thread t=new Thread(()->{synchronized(DiskImages.class){if(!purged){purged=true;purgeStale();}}},"Disk image cleanup at start");
		t.setDaemon(true);t.start();
	}
	/** Bytes the extracted copies take now (all of them: mounted, waiting for a program to quit, left over). */
	static long extractedBytes(){return sizeOf(cacheRoot());}
	static long sizeOf(File f){
		if(!f.exists())return 0;
		if(f.isFile()){long n=f.length();if(ResourceFile68k.nativeForks())n+=ResourceFile68k.nativeForkLength(f);return n;}
		long n=0;File[] children=f.listFiles();if(children!=null)for(File c:children)if(!Files68k.isSymbolicLink(c))n+=sizeOf(c);return n;
	}
	/**
	 * Unmounts every disk and deletes every extracted copy that nothing uses: this process's, and any another HyperZebra left.
	 * Copies of running programs' disks follow when they quit. Returns how many bytes are still kept for running programs.
	 */
	static long deleteAllExtracted(){
		unmountAll();
		synchronized(DiskImages.class){purgeStale();}
		deleteReleased();
		return extractedBytes();
	}

	/** Writes the volume in {@code image} into a new folder inside {@code parent} (named after the volume); returns that folder. */
	static File extractTo(File image,File parent,Progress progress) throws IOException {
		try(DiskImage disk=DiskImage.open(image)){
			StackTextEncoding encoding=HostMacFiles.encodingOf(disk.volume);
			String name=HostMacFiles.hostName(HostMacFiles.volumeName(disk.volume,encoding));if(name.isEmpty())name="Disk";
			File folder=new File(parent,name);for(int i=2;folder.exists();i++)folder=new File(parent,name+" "+i);
			extract(disk.volume,encoding,folder,progress,false,false);
			return folder;
		}
	}

	/**
	 * Removes the mounted volumes of HyperZebra processes that are gone (one folder per process id, so a second HyperZebra - or
	 * a test run - never takes a disk away from one that is running).
	 */
	static void purgeStale(){
		File[] slots=cacheRoot().listFiles();if(slots==null)return;
		long self=Toolbox68k.PARTS.pid();
		for(File slot:slots){
			long pid;try{pid=Long.parseLong(slot.getName());}catch(NumberFormatException e){deleteTree(slot);continue;}
			if(pid==self){ // this process: only what no mounted or still-used disk lives in
				File[] disks=slot.listFiles();if(disks==null)continue;
				for(File disk:disks)if(!inUseHere(disk))deleteTree(disk);
				continue;
			}
			if(!Toolbox68k.PARTS.alive(pid))deleteTree(slot);
		}
	}

	/** Whether a "diskN" folder of this process holds a mounted disk or one a running program still uses. */
	private static boolean inUseHere(File disk){
		File d=canonical(disk);
		for(Mounted m:mounted())if(canonical(m.folder.getParentFile()).equals(d))return true;
		synchronized(released){for(Mounted m:released)if(canonical(m.folder.getParentFile()).equals(d))return true;}
		return false;
	}

	/** Where mounted volumes live: hidden in the state directory (programs and the File Manager skip dot folders). */
	static File cacheRoot(){return new File(UiHost.get().appPathsStateDirectory(),".Disk Images");}
	/** The mount containing this path. Released disks can still be in use by a classic program. */
	static Mounted containing(File file){
		if(file==null)return null;
		List<Mounted> active=mounted();
		synchronized(released){if(active.isEmpty()&&released.isEmpty())return null;}
		File path=canonical(file);
		for(Mounted m:active)if(under(path,canonical(m.folder)))return m;
		synchronized(released){for(Mounted m:released)if(under(path,canonical(m.folder)))return m;}
		return null;
	}
	private static boolean under(File file,File root){
		for(File path=file;path!=null;path=path.getParentFile())if(path.equals(root))return true;
		return false;
	}
	static boolean isMountedReadOnly(File file){Mounted m=containing(file);return m!=null&&m.readOnly;}

	// ------------------------------------------------------------------ names



	/** A volume name no mounted disk (host disk or image) uses yet. */
	private static String uniqueVolumeName(String name){
		if(name==null||name.isEmpty())name="Untitled";
		List<String> taken=new ArrayList<String>();
		taken.add(FileSystem68k.BOOT_VOLUME_NAME.toLowerCase(Locale.ROOT));taken.add("macintosh hd");taken.add("home");
		File[] volumes=new File("/Volumes").listFiles();if(volumes!=null)for(File v:volumes)taken.add(v.getName().toLowerCase(Locale.ROOT));
		for(Mounted m:mounted())taken.add(m.name.toLowerCase(Locale.ROOT));
		String candidate=name;
		for(int i=2;taken.contains(candidate.toLowerCase(Locale.ROOT));i++){String suffix=" "+i;candidate=(name.length()+suffix.length()>27?name.substring(0,27-suffix.length()):name)+suffix;}
		return candidate;
	}

	// ------------------------------------------------------------------ writing the tree

	private static void extract(DiskImage.Volume volume,StackTextEncoding encoding,File folder,Progress progress,boolean readOnly,boolean mounted) throws IOException {
		if(!folder.mkdirs()&&!folder.isDirectory())throw new IOException("Can't create the folder "+folder.getPath());
		int[] done={0};int total=volume.root.fileCount();
		writeChildren(volume,volume.root,encoding,folder,progress,done,total,readOnly,mounted);
		if(volume.root.finderInfo[8]!=0||volume.root.finderInfo[9]!=0)FinderInfo68k.write(folder,volume.root.finderInfo);
		HostMacFiles.setDates(folder,volume.created!=0?volume.created:volume.root.created,volume.root.modified!=0?volume.root.modified:volume.modified);
	}
	private static void writeChildren(DiskImage.Volume volume,DiskImage.Entry parent,StackTextEncoding encoding,File dir,Progress progress,int[] done,int total,boolean readOnly,boolean mounted) throws IOException {
		for(DiskImage.Entry e:parent.children){
			String name=e.unicodeName!=null?e.unicodeName:HostMacFiles.decodeName(e.name,encoding);
			File target=new File(dir,HostMacFiles.hostName(name));
			for(int i=2;target.exists();i++)target=new File(dir,HostMacFiles.hostName(name)+" #"+i); // two names one host folds together
			if(e.folder){
				if(!target.mkdir())throw new IOException("Can't create the folder "+target.getPath());
				writeChildren(volume,e,encoding,target,progress,done,total,readOnly,mounted);
				if(!HostMacFiles.isZero(e.finderInfo))FinderInfo68k.write(target,e.finderInfo);
				HostMacFiles.setDates(target,e.created,e.modified);
				continue;
			}
			if(progress!=null)progress.update(done[0],total,name);
			try(OutputStream out=new BufferedOutputStream(new FileOutputStream(target),1<<16)){volume.copyFork(e,false,out);}
			byte[] fork=e.resourceLength>0?volume.readFork(e,true):null;
			HostMacFiles.writeMacInfo(target,fork,e.finderInfo);
			HostMacFiles.setDates(target,e.created,e.modified);
			if(readOnly)Files68k.setWritable(target,false,false);
			else if(mounted&&e.locked&&!HostFileAttributes68k.setLocked(target,true))throw new IOException(target.getPath());
			if(mounted&&e.attributes!=0)fileAttributes.put(canonical(target).getPath(),e.attributes);
			if(e.id>0)fileIds.put(canonical(target).getPath(),e.id);
			done[0]++;
		}
	}

	private static File canonical(File f){try{return f.getCanonicalFile();}catch(IOException e){return f.getAbsoluteFile();}}
	/** Removes a folder and everything in it (read-only files included). */
	static void deleteTree(File f){
		if(f==null||!f.exists())return;
		if(!fileAttributes.isEmpty()){String prefix=canonical(f).getPath();fileAttributes.keySet().removeIf(k->k.equals(prefix)||k.startsWith(prefix+File.separator));}
		if(!fileIds.isEmpty()){String prefix=canonical(f).getPath();fileIds.keySet().removeIf(k->k.equals(prefix)||k.startsWith(prefix+File.separator));}
		if(f.isDirectory()&&!Files68k.isSymbolicLink(f)){File[] children=f.listFiles();if(children!=null)for(File c:children)deleteTree(c);}
		if(!Files68k.isSymbolicLink(f))f.setWritable(true);
		if(!f.delete()&&f.isFile()&&!Files68k.isSymbolicLink(f)&&HostFileAttributes68k.setLocked(f,false))f.delete();
	}
}
