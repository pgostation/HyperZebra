import java.io.File;
import java.nio.file.Files;

/**
 * "Desktop DB" and "Desktop DF" at the root of the startup disk, as on every Mac volume: Toast CD-ROM Pro looks for the
 * startup disk's Desktop DB when its file list is accepted (Done) and showed "Result Code = -43" and dropped the list without it.
 * The files are made at start-up and, being invisible on a Mac, stay out of the folder walks of programs.
 */
public class App68kDesktopDatabaseTest {
	public static void main(String[] args) throws Exception {
		File boot=FileSystem68k.bootVolumeDirectory();
		new File(boot,"Desktop DB").delete();new File(boot,"Desktop DF").delete();
		File dir=Files.createTempDirectory("hz68k-desktopdb").toFile();
		File file=new File(dir,"DesktopDbApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,App68kDiskImageMountTest.code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k p=MacApp68k.launch(file,null);
		App68kSmokeTest.waitForProgramCode(p,20000);
		if(p.finished)throw new AssertionError("the application stopped: "+p.exitMessage);
		for(String n:new String[]{"Desktop DB","Desktop DF"}){
			File f=new File(boot,n);
			if(!f.isFile())throw new AssertionError(n+" is made at the root of the startup disk");
			if(FileManager68k.catalogEntries(boot)==null)throw new AssertionError("the startup disk lists");
			for(File e:FileManager68k.catalogEntries(boot))if(e.getName().equals(n))throw new AssertionError(n+" stays out of folder walks");
		}
		System.out.println("App68kDesktopDatabaseTest passed");
		System.exit(0);
	}
}
