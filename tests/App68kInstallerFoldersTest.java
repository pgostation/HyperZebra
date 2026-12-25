import java.io.File;
import java.nio.file.Files;

/**
 * The Mac OS 9 special folders QuickTime 6's installer (Installer VISE) resolves before it installs anything: one FindFolder
 * that came back fnfErr ('sprf', 'ƒnet', 'qtex') stopped it with "This installation requires a System Folder on the
 * destination disk" (1008:1,-43). The System Folder's own subfolders are there whatever createFolder says; 'qtex' lives in
 * the Extensions folder and is made only when asked.
 */
public class App68kInstallerFoldersTest {
	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz68k-installerfolders").toFile();
		File file=new File(dir,"InstallerFoldersApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,App68kDiskImageMountTest.code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k p=MacApp68k.launch(file,null);
		App68kSmokeTest.waitForProgramCode(p,20000);
		if(p.finished)throw new AssertionError("the application stopped: "+p.exitMessage);
		FileSystem68k files=p.toolbox.files;
		File system=files.specialFolder(0x6d616373,false).getCanonicalFile(); // macs
		check(files,0x73707266,new File(system,"Preferences"));           // sprf
		check(files,0x7363746c,new File(system,"Control Panels"));        // sctl
		check(files,0xc46e6574,new File(system,"Internet Plug-Ins"));     // ƒnet
		check(files,0x69737366,new File(system,"Internet Search Sites")); // issf
		check(files,0x636d6e75,new File(system,"Contextual Menu Items")); // cmnu
		check(files,0x66617673,new File(system,"Favorites"));             // favs
		check(files,0xc4746578,new File(system,"Text Encodings"));        // ƒtex
		File qtex=new File(new File(system,"Extensions"),"QuickTime Extensions");
		if(!qtex.exists()&&files.specialFolder(0x71746578,false)!=null)throw new AssertionError("qtex is not made unless asked");
		File found=files.specialFolder(0x71746578,true);
		if(found==null||!found.getCanonicalFile().equals(qtex.getCanonicalFile())||!qtex.isDirectory())throw new AssertionError("FindFolder qtex create: "+found);
		System.out.println("App68kInstallerFoldersTest passed");
		System.exit(0);
	}
	private static void check(FileSystem68k files,int type,File expected) throws Exception {
		File found=files.specialFolder(type,false);
		if(found==null||!found.getCanonicalFile().equals(expected.getCanonicalFile()))throw new AssertionError("FindFolder '"+Integer.toHexString(type)+"': "+found+" (expected "+expected+")");
	}
}
