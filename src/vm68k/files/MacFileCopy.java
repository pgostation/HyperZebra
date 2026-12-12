import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Copies of Mac files on the host: data, resource fork, Finder info, the lock (Working Copies, a mounted disk's working copy). */
final class MacFileCopy {
	private MacFileCopy(){}

	/** A file or folder with its forks and Finder info; keepLinks: a disk's tree, links and locks kept (DiskWorkingCopy) */
	static void copyTree(File from, File to, boolean keepLinks) throws IOException {
		if(keepLinks && Files.isSymbolicLink(from.toPath())){
			Files.copy(from.toPath(),to.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS);
			return;
		}
		if(from.isDirectory()){
			if(!to.mkdirs() && !to.isDirectory()) throw new IOException("cannot create "+to);
			byte[] info = FinderInfo68k.stored(from);
			if(info!=null) try{ FinderInfo68k.write(to, info); }catch(RuntimeException ignored){}
			File[] children = from.listFiles();
			if(keepLinks && children==null)throw new IOException("cannot read "+from);
			if(children!=null) for(File c: children){
				String n = c.getName();
				if(n.startsWith("._") || n.equals(".DS_Store")) continue; // sidecars go with their file (copyFile)
				copyTree(c, new File(to, n), keepLinks);
			}
			return;
		}
		if(keepLinks && HostFileAttributes68k.locked(from)){
			Files.copy(from.toPath(), to.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
			if(HostFileAttributes68k.locked(to) && !HostFileAttributes68k.setLocked(to,false))
				throw new IOException("cannot unlock "+to);
			copyForkAndFinderInfo(from, to);
			if(!HostFileAttributes68k.setLocked(to,true))
				throw new IOException("cannot lock "+to);
		}else copyFile(from, to);
	}

	/** Copies one Mac file: its data, its resource fork (whatever way it is stored here) and its Finder info. */
	static void copyFile(File from, File to) throws IOException {
		Files.copy(from.toPath(), to.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
		copyForkAndFinderInfo(from, to);
	}

	private static void copyForkAndFinderInfo(File from, File to) throws IOException {
		ResourceFile68k probe = new ResourceFile68k(from);
		byte[] fork = ResourceFile68k.readForkBytes(from, probe);
		if(fork!=null && fork.length>0 && probe.storage!=ResourceFile68k.Storage.MACBINARY)
			ResourceFile68k.writeForkBytes(to, fork, ResourceFile68k.Storage.NONE);
		byte[] info = FinderInfo68k.stored(from);
		if(info!=null) FinderInfo68k.write(to, info);
	}
}
