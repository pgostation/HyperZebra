import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/** Detects changes to mounted disk files and exports a consistent snapshot of the working copy. */
final class DiskWorkingCopy {
	private DiskWorkingCopy(){}

	static boolean changed(DiskImages.Mounted disk) throws IOException {
		if(disk.readOnly)return false;
		flushStacks(disk);
		return !signature(disk.folder).equals(disk.savedSignature);
	}

	static File export(DiskImages.Mounted disk, File directory) throws IOException {
		Path parent=directory.toPath().toRealPath();
		if(parent.startsWith(DiskImages.cacheRoot().getCanonicalFile().toPath()))
			throw new IOException(International.t("Choose a folder outside the mounted disks."));
		flushStacks(disk);
		String before=signature(disk.folder);
		Path staging=Files.createTempDirectory(parent,".hyperzebra-disk-");
		try{
			Path copy=staging.resolve(disk.folder.getName());
			WorkingCopies.copyDiskTree(disk.folder,copy.toFile());
			if(!before.equals(signature(disk.folder)))
				throw new IOException(International.t("The disk changed during export. Try exporting it again."));
			for(int i=1;;i++){
				Path target=parent.resolve(disk.folder.getName()+(i==1?"":" "+i));
				try{
					Files.move(copy,target);
					disk.savedSignature=before;
					return target.toFile();
				}catch(FileAlreadyExistsException occupied){ /* keep the existing folder */ }
			}
		}finally{DiskImages.deleteTree(staging.toFile());}
	}

	private static void flushStacks(DiskImages.Mounted disk) throws IOException {
		String error=StackBundle.syncUnder(disk.folder);
		if(error!=null)throw new IOException(error);
	}

	/** Uses change time when available, so native Finder info and resource fork edits also count (Files68k.stampTree). */
	static String signature(File folder) throws IOException {
		ByteArrayOutputStream entries=new ByteArrayOutputStream();
		Files68k.stampTree(folder,value->stamp(entries,value));
		return HexFormat.of().formatHex(Platform.get().digest("SHA-256",entries.toByteArray()));
	}

	private static void stamp(ByteArrayOutputStream entries,Object value){
		byte[] b=value.toString().getBytes(StandardCharsets.UTF_8);entries.write(b,0,b.length); // (TeaVM has no writeBytes)
		entries.write(0);
	}
}
