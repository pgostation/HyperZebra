import java.io.File;
import java.nio.file.Files;

/** Regression coverage for behavior which differs on case-sensitive Linux file systems. */
public class LinuxPortabilityTest {
	public static void main(String[] args) throws Exception {
		File directory=Files.createTempDirectory("hyperzebra-linux-portability-").toFile();
		OStack stack=new OStack(null);stack.file=new File(directory,"_stack.xml");
		FileManager68k files=new FileManager68k(new M68kMemory(),stack);
		files.addVolume(directory,"Test"); // FileSystem68k mounts the volumes that hold the stack's folder

		File mixed=new File(directory,"ReadMe.Data");Files.write(mixed.toPath(),new byte[]{1,2,3});
		File caseResolved=files.resolveClassicPath(directory,"readme.data");
		check(caseResolved.getCanonicalFile().equals(mixed.getCanonicalFile()),"File Manager must resolve a name with different case");
		check(caseResolved.exists(),"Create must see a case-only duplicate as an existing file");

		String composed="Caf\u00e9";String decomposed="Cafe\u0301";
		File unicode=new File(directory,composed);Files.write(unicode.toPath(),new byte[]{4});
		check(files.resolveClassicPath(directory,decomposed).getCanonicalFile().equals(unicode.getCanonicalFile()),"File Manager must normalize Unicode names");

		String oldState=System.getProperty("hz.state.dir");File state=new File(directory,"state");System.setProperty("hz.state.dir",state.getPath());
		try{
			check(AppPaths.recentFile().getParentFile().equals(new File(state,"resource_trash")),"state files must live outside the application directory");
			File resource=new File(directory,"PICT_128.data");Files.write(resource.toPath(),new byte[]{5});
			File trashed=AppPaths.moveResourceToTrash(resource);
			check(!resource.exists()&&trashed.isFile()&&trashed.getParentFile().equals(AppPaths.resourceTrashDirectory()),"resource deletion must move the file to writable state storage");
		}
		finally{if(oldState==null)System.clearProperty("hz.state.dir");else System.setProperty("hz.state.dir",oldState);}
		System.out.println("Linux portability tests passed.");
	}
	private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
