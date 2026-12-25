import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * HyperZebra HD is one folder on every platform: the VM's startup disk (FileSystem68k.bootVolumeDirectory, holding the
 * virtual System Folder) is the same folder the launcher's Open HyperZebra HD shows (AppPaths.platformDirectory). Up to 3.0.2
 * Windows and Linux put the startup disk in <home>/Library/Application Support/HyperZebra while the launcher showed
 * %LOCALAPPDATA%\HyperZebra; the first use there moves the old folder's contents, keeping whatever is already in the new one.
 */
public class AppPathsBootVolumeTest {
	public static void main(String[] args) throws Exception {
		String os=System.getProperty("os.name"),home=System.getProperty("user.home");
		File scratch=Files.createTempDirectory("hz-bootvolume").toFile();
		try{
			mac(new File(scratch,"mac"));
			windows(new File(scratch,"windows"));
			linux(new File(scratch,"linux"));
		}finally{
			System.setProperty("os.name",os);System.setProperty("user.home",home);
			delete(scratch);
		}
		System.out.println("AppPathsBootVolumeTest passed");
	}

	private static void mac(File home) throws Exception {
		use("Mac OS X",home);
		File legacy=legacy(home);write(new File(legacy,"System Folder/Preferences/p"),"mac");
		check(AppPaths.bootVolumeDirectory().equals(legacy),"the Mac keeps ~/Library/Application Support/HyperZebra: "+AppPaths.bootVolumeDirectory());
		check(new File(legacy,"System Folder/Preferences/p").isFile(),"nothing moves on the Mac");
	}

	private static void windows(File home) throws Exception {
		use("Windows 10",home);
		if(System.getenv("LOCALAPPDATA")!=null&&System.getenv("USERPROFILE")==null){TestSkip.part("Windows: LOCALAPPDATA without USERPROFILE");return;}
		File legacy=legacy(home),hd=new File(home,"AppData"+File.separator+"Local"+File.separator+"HyperZebra");
		write(new File(legacy,"System Folder/Preferences/Blah Prefs"),"old prefs");
		write(new File(legacy,"System Folder/Extensions/QuickTime"),"ext");
		write(new File(legacy,"Desktop DB"),"old desktop");
		write(new File(hd,"Desktop DB"),"new desktop");            // already there: the new one stays, the old one is left
		write(new File(hd,"System Folder/Fonts/Osaka"),"font");      // a folder in both: merged
		write(new File(hd,"launcher.properties"),"state");
		File boot=FileSystem68k.bootVolumeDirectory();
		check(boot.equals(hd),"Windows: HyperZebra HD is AppData\\Local\\HyperZebra: "+boot);
		check(read(new File(hd,"System Folder/Preferences/Blah Prefs")).equals("old prefs"),"the old Preferences moved");
		check(new File(hd,"System Folder/Extensions/QuickTime").isFile(),"the old Extensions moved");
		check(new File(hd,"System Folder/Fonts/Osaka").isFile(),"the new System Folder's own files stay");
		check(read(new File(hd,"Desktop DB")).equals("new desktop"),"an entry already in the new folder is not overwritten");
		check(read(new File(legacy,"Desktop DB")).equals("old desktop"),"the old copy of a clash is left where it was");
		check(!new File(legacy,"System Folder").exists(),"the moved System Folder is gone from the old place");
		check(new File(InstalledFonts68k.folder().getPath()).equals(new File(hd,"System Folder"+File.separator+"Fonts")),"fonts are read from the same System Folder");
		check(QuickTimeService.systemFolder().equals(new File(hd,"System Folder")),"QuickTime looks in the same System Folder");
	}

	private static void linux(File home) throws Exception {
		use("Linux",home);
		if(System.getenv("XDG_STATE_HOME")!=null&&System.getenv("HOME")==null){TestSkip.part("Linux: XDG_STATE_HOME without HOME");return;}
		File legacy=legacy(home),hd=new File(home,".local"+File.separator+"state"+File.separator+"HyperZebra");
		write(new File(legacy,"System Folder/Preferences/p"),"linux");
		check(AppPaths.bootVolumeDirectory().equals(hd),"Linux: HyperZebra HD is ~/.local/state/HyperZebra: "+AppPaths.bootVolumeDirectory());
		check(new File(hd,"System Folder/Preferences/p").isFile(),"the old System Folder moved");
		check(!new File(home,"Library").exists(),"the emptied Library/Application Support/HyperZebra folders are removed");
	}

	private static void use(String os,File home){System.setProperty("os.name",os);home.mkdirs();System.setProperty("user.home",home.getAbsolutePath());}
	private static File legacy(File home){return new File(home,"Library"+File.separator+"Application Support"+File.separator+"HyperZebra");}
	private static void write(File f,String s) throws Exception {f.getParentFile().mkdirs();Files.write(f.toPath(),s.getBytes(StandardCharsets.UTF_8));}
	private static String read(File f) throws Exception {return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
	private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
	private static void delete(File f){File[] k=f.listFiles();if(k!=null)for(File c:k)delete(c);f.delete();}
}
