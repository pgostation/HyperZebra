import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The user's side of the disk images (DiskImages): opening one from the launcher or a drop, the Disks menu, unmounting,
 * exporting and extracting, with their dialogs and the launcher's status line.
 */
final class DiskImagesUI {
	private DiskImagesUI(){}


	private static String text(String key){International intl=HZ.intl();return intl!=null?intl.getDialogText(key):key;}
	private static java.awt.Frame owner(){return PCARD.pc;}

	/**
	 * A file the user opened or dropped: a disk image is DiskImages.mounted (in the background, progress in the launcher) and what is on
	 * it offered; a kind of image not read yet is reported. False when the file is not a disk image at all.
	 */
	static boolean openFromUser(final File file){
		return openFromUser(file,DiskImages.Mode.AUTO);
	}

	private static boolean openFromUser(final File file,DiskImages.Mode mode){
		if(file==null||!file.isFile())return false;
		if(!DiskImages.recognizes(file)){
			final String kind=DiskImages.unsupportedKind(file);
			if(kind==null)return false;
			javax.swing.SwingUtilities.invokeLater(()->new GDialog(owner(),text("This kind of disk image can't be opened yet.")+"\n\""+file.getName()+"\" ("+kind+")",null,"OK",null,null));
			return true;
		}
		final String title=text("Mounting the disk image")+" \""+file.getName()+"\"";
		GLauncher.showStatus(title+"…");
		Thread worker=new Thread(()->{
			long[] last={0};
			try{
				List<DiskImages.Mounted> before=DiskImages.mounted();
				DiskImages.Mounted m=DiskImages.mount(file,(done,total,name)->{long now=System.currentTimeMillis();if(now-last[0]<200)return;last[0]=now;GLauncher.showStatus(title+"… "+done+"/"+total);},mode);
				javax.swing.SwingUtilities.invokeLater(()->{GLauncher.showStatus("");if(!TTalk.offerMountedDisk(m.folder))showMounted(m,!before.contains(m));}); // "Where is …?" open: the disk goes there
			}catch(IOException|RuntimeException e){
				javax.swing.SwingUtilities.invokeLater(()->{GLauncher.showStatus("");new GDialog(owner(),text("Can't mount the disk image.")+"\n"+file.getName()+"\n"+e.getMessage(),null,"OK",null,null);});
			}
		},"Disk image "+file.getName());
		worker.setDaemon(true);worker.start();
		return true;
	}

	/** Tells the user a disk is DiskImages.mounted and offers what to do with it: show its contents, open the one program (or stack) on it. */
	private static void showMounted(DiskImages.Mounted m,boolean fresh){
		File program=soleItem(m.folder,true),stack=program==null?soleItem(m.folder,false):null;
		String status=m.readOnly?text(fresh?"The disk \"%1\" was mounted (locked).":"The disk \"%1\" is mounted (locked).").replace("%1",m.name)
			:International.t("The disk \"{0}\" is mounted as a writable copy.",m.name);
		String message=status
			+"\n"+text("Mac programs see it from now on, the ones running now included.")
			+"\n"+m.files+" "+text("files")+" · "+m.description;
		String show=text("Show Contents"),open=null;
		if(program!=null)open=text("Launch %1").replace("%1",FileManager68k.displayName(program.getName()));
		else if(stack!=null)open=text("Open %1").replace("%1",FileManager68k.displayName(stack.getName()));
		new GDialog(owner(),message,null,show,open,"OK");
		String clicked=GDialog.clicked;
		if(show.equals(clicked)){if(!OStack.revealInFileManager(m.folder))new GDialog(owner(),m.folder.getPath(),null,"OK",null,null);}
		else if(open!=null&&open.equals(clicked))PCARD.openFiles(Collections.singletonList(program!=null?program:stack));
	}
	/** The single program (else the single stack) in the top folder of a disk, or in the one folder that holds everything; null when there are several or none. */
	private static File soleItem(File volume,boolean program){
		for(int depth=0;depth<2&&volume!=null;depth++){
			File[] children=FileManager68k.catalogEntries(volume);if(children==null)return null;
			File found=null;int count=0;List<File> folders=new ArrayList<File>();
			for(File c:children){
				if(c.isDirectory()){folders.add(c);continue;}
				if(isInvisible(c))continue;
				boolean match=program?UiHost.get().macApp68kIsApplication(c)&&!isSystemSoftware(c):OStack.looksLikeHyperCardStack(c.getPath());
				if(match){found=c;count++;}
			}
			if(count==1)return found;
			if(count>1)return null;
			List<File> visible=new ArrayList<File>();for(File f:folders)if(!isInvisible(f))visible.add(f);
			volume=visible.size()==1&&children.length-folders.size()<=3?visible.get(0):null;
		}
		return null;
	}
	private static boolean isInvisible(File f){byte[] info=FinderInfo68k.stored(f);return info!=null&&(info[8]&0x40)!=0;}
	/** The System, the Finder and other system files are programs by their resources, not what the user wants launched. */
	private static boolean isSystemSoftware(File f){
		int type=FinderInfo68k.type(f);
		String t=ResourceFile68k.typeName(type);
		return t.equals("ZSYS")||t.equals("FNDR")||t.equals("INIT")||t.equals("cdev")||t.equals("RDEV")||t.equals("PRER")||t.equals("appe")||t.equals("dfil")||t.equals("thng");
	}

	/** Fills the launcher's "Disk Images" menu: each DiskImages.mounted disk (show, unmount), then extraction. */
	static void fillMenu(javax.swing.JMenu menu){
		menu.removeAll();
		List<DiskImages.Mounted> list=DiskImages.mounted();
		if(list.isEmpty()){javax.swing.JMenuItem none=new javax.swing.JMenuItem(text("No disk image is mounted"));none.setEnabled(false);menu.add(none);}
		for(final DiskImages.Mounted m:list){
			javax.swing.JMenu disk=new javax.swing.JMenu(m.name);
			javax.swing.JMenuItem item=new javax.swing.JMenuItem(text("Show Contents"));
			item.addActionListener(e->{if(!OStack.revealInFileManager(m.folder))new GDialog(owner(),m.folder.getPath(),null,"OK",null,null);});disk.add(item);
			if(!m.readOnly){
				item=new javax.swing.JMenuItem(International.t("Export Mounted Disk to Folder…"));
				item.addActionListener(e->runDiskAction(()->{synchronized(m){exportFromUser(m);}}));
				disk.add(item);
			}
			item=new javax.swing.JMenuItem(text("Unmount"));
			item.addActionListener(e->runDiskAction(()->unmountFromUser(m)));disk.add(item);
			item=new javax.swing.JMenuItem(m.image.getName());item.setEnabled(false);disk.add(item);
			menu.add(disk);
		}
		menu.addSeparator();
		javax.swing.JMenuItem locked=new javax.swing.JMenuItem(text("Open Read-Only")+"…");
		locked.addActionListener(e->chooseImage(DiskImages.Mode.READ_ONLY));menu.add(locked);
		javax.swing.JMenuItem working=new javax.swing.JMenuItem(text("Open a Working Copy…"));
		working.addActionListener(e->chooseImage(DiskImages.Mode.WORKING_COPY));menu.add(working);
		javax.swing.JMenuItem delete=new javax.swing.JMenuItem(text("Delete Extracted Disk Data…"));
		delete.addActionListener(e->deleteFromUser());
		menu.add(delete);
		javax.swing.JMenuItem extract=new javax.swing.JMenuItem(text("Extract Disk Image to Folder…"));
		extract.addActionListener(e->extractFromUser());
		menu.add(extract);
	}

	private static void chooseImage(DiskImages.Mode mode){
		javax.swing.JFileChooser chooser=new javax.swing.JFileChooser();
		chooser.setDialogTitle(text(mode==DiskImages.Mode.READ_ONLY?"Open Read-Only":"Open a Working Copy…"));
		FileChooserPlaces.attach(chooser);
		if(PCARD.showFileChooser(chooser,null,false)!=javax.swing.JFileChooser.APPROVE_OPTION)return;
		if(!openFromUser(chooser.getSelectedFile(),mode))
			new GDialog(owner(),text("This is not a disk image HyperZebra can read."),null,"OK",null,null);
	}

	private static void unmountFromUser(DiskImages.Mounted m){
		synchronized(m){
			if(!DiskImages.mounted.contains(m)||!canRemove(m)||!confirmRemoval(m)||!canRemove(m))return;
			boolean used=DiskImages.inUse(m);
			DiskImages.unmount(m);
			GLauncher.showStatus((used?text("The disk \"%1\" was unmounted. Programs running now keep it until they quit; its extracted files are deleted then.")
				:text("The disk \"%1\" was unmounted and its extracted files deleted.")).replace("%1",m.name));
		}
	}

	private static boolean canRemove(DiskImages.Mounted m){
		if(m.readOnly||!workingCopyInUse(m))return true;
		showFailure(International.t("Close the stacks and programs using \"{0}\" before unmounting it.",m.name));
		return false;
	}

	private static boolean workingCopyInUse(DiskImages.Mounted m){
		if(DiskImages.inUse(m))return true;
		OStack stack=PCARD.pc==null?null:PCARD.pc.stack;
		if(stack!=null&&stack.curCard!=null&&onDisk(m,stack.path))return true;
		synchronized(TTalk.windowStacks){for(TTalk.WindowStack w:TTalk.windowStacks.values())if(onDisk(m,w.path))return true;}
		for(File open:TTalk.openFilePaths())if(DiskImages.containing(open)==m)return true;
		return false;
	}

	private static boolean onDisk(DiskImages.Mounted m,String path){return path!=null&&DiskImages.containing(StackBundle.host(new File(path)))==m;}

	/** Called after the programs and script files close, while the user can still cancel quitting. */
	static boolean confirmQuit(){
		for(DiskImages.Mounted m:DiskImages.mounted())synchronized(m){if(!confirmRemoval(m))return false;}
		return true;
	}

	private static boolean confirmRemoval(DiskImages.Mounted m){
		try{
			if(!DiskWorkingCopy.changed(m))return true;
			String[] options={International.t("Export Mounted Disk to Folder…"),text("Discard"),text("Cancel")};
			int choice=onEdt(()->javax.swing.JOptionPane.showOptionDialog(owner(),
				International.t("Save the changes to the disk \"{0}\"?",m.name),text("Disk Images"),
				javax.swing.JOptionPane.DEFAULT_OPTION,javax.swing.JOptionPane.QUESTION_MESSAGE,null,options,options[0]));
			return choice==1||choice==0&&exportFromUser(m);
		}catch(IOException e){showFailure(e.getMessage());return false;}
	}

	private static boolean exportFromUser(DiskImages.Mounted m){
		try{
			File parent=onEdt(()->{
				javax.swing.JFileChooser chooser=new javax.swing.JFileChooser();
				chooser.setDialogTitle(International.t("Export Mounted Disk to Folder…"));
				chooser.setCurrentDirectory(m.image.getAbsoluteFile().getParentFile());
				chooser.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
				FileChooserPlaces.attach(chooser);
				return PCARD.showFileChooser(chooser,null,false)==javax.swing.JFileChooser.APPROVE_OPTION?chooser.getSelectedFile():null;
			});
			if(parent==null)return false;
			File exported=DiskWorkingCopy.export(m,parent);
			GLauncher.showStatus(International.t("Disk exported to {0}.",exported.getPath()));
			return true;
		}catch(IOException e){showFailure(International.t("Could not export the mounted disk.")+"\n"+e.getMessage());return false;}
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> action) throws IOException {
		java.util.concurrent.FutureTask<T> task=new java.util.concurrent.FutureTask<>(action);
		if(javax.swing.SwingUtilities.isEventDispatchThread())task.run();else javax.swing.SwingUtilities.invokeLater(task);
		try{return task.get();}
		catch(InterruptedException e){task.cancel(false);Thread.currentThread().interrupt();throw new IOException(e);}
		catch(java.util.concurrent.ExecutionException e){throw new IOException(e.getCause());}
	}

	private static void showFailure(String message){
		javax.swing.SwingUtilities.invokeLater(()->new GDialog(owner(),message,null,"OK",null,null));
	}

	private static void runDiskAction(Runnable action){
		Thread worker=new Thread(action,"Mounted disk");
		worker.setDaemon(true);worker.start();
	}

	/** Asks, then unmounts every disk and deletes the extracted copies (what running programs use goes when they quit). */
	static void deleteFromUser(){
		long bytes=DiskImages.extractedBytes();
		String size=humanSize(bytes);
		if(bytes==0&&DiskImages.mounted().isEmpty()){new GDialog(owner(),text("There is no extracted disk data."),null,"OK",null,null);return;}
		String delete=text("Delete");
		new GDialog(owner(),text("Unmount all disk images and delete their extracted files (%1)?").replace("%1",size)+"\n"
			+text("The image files themselves are not touched. Disks that running programs use are deleted when those programs quit."),null,text("Cancel"),null,delete);
		if(!delete.equals(GDialog.clicked))return;
		runDiskAction(()->{
			List<DiskImages.Mounted> disks=DiskImages.mounted();
			for(DiskImages.Mounted m:disks)synchronized(m){if(!canRemove(m)||!confirmRemoval(m))return;}
			for(DiskImages.Mounted m:disks)if(!canRemove(m))return;
			for(DiskImages.Mounted m:disks)synchronized(m){if(DiskImages.mounted.contains(m))DiskImages.unmount(m);}
			synchronized(DiskImages.class){DiskImages.purgeStale();}
			DiskImages.deleteReleased();
			long kept=DiskImages.extractedBytes();
			GLauncher.showStatus(kept==0?text("Deleted the extracted disk data."):text("Deleted the extracted disk data; %1 stays until the programs using it quit.").replace("%1",humanSize(kept)));
		});
	}
	static String humanSize(long bytes){
		if(bytes<1024)return bytes+" B";
		if(bytes<1024*1024)return (bytes+1023)/1024+" KB";
		if(bytes<1024L*1024*1024)return String.format(Locale.ROOT,"%.1f MB",bytes/1048576.0);
		return String.format(Locale.ROOT,"%.2f GB",bytes/1073741824.0);
	}

	/** Asks for a disk image and writes its contents into a new folder beside it, as ordinary (writable) files. */
	static void extractFromUser(){
		javax.swing.JFileChooser chooser=new javax.swing.JFileChooser();
		chooser.setDialogTitle(text("Extract Disk Image to Folder…"));
		chooser.setFileSelectionMode(javax.swing.JFileChooser.FILES_ONLY);
		FileChooserPlaces.attach(chooser);
		if(PCARD.showFileChooser(chooser,null,false)!=javax.swing.JFileChooser.APPROVE_OPTION)return;
		final File image=chooser.getSelectedFile();
		if(image==null)return;
		if(!DiskImages.recognizes(image)){
			String kind=DiskImages.unsupportedKind(image);
			new GDialog(owner(),kind!=null?text("This kind of disk image can't be opened yet.")+"\n\""+image.getName()+"\" ("+kind+")":text("This is not a disk image HyperZebra can read.")+"\n"+image.getName(),null,"OK",null,null);
			return;
		}
		final String title=text("Extracting the disk image")+" \""+image.getName()+"\"";
		GLauncher.showStatus(title+"…");
		Thread worker=new Thread(()->{
			try{
				File folder=DiskImages.extractTo(image,image.getAbsoluteFile().getParentFile(),(done,total,name)->GLauncher.showStatus(title+"… "+done+"/"+total));
				javax.swing.SwingUtilities.invokeLater(()->{GLauncher.showStatus("");if(!OStack.revealInFileManager(folder))new GDialog(owner(),text("The disk image was extracted to:")+"\n"+folder.getPath(),null,"OK",null,null);});
			}catch(IOException|RuntimeException e){
				javax.swing.SwingUtilities.invokeLater(()->{GLauncher.showStatus("");new GDialog(owner(),text("Can't extract the disk image.")+"\n"+e.getMessage(),null,"OK",null,null);});
			}
		},"Extract "+image.getName());
		worker.setDaemon(true);worker.start();
	}
}
