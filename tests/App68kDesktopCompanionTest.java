import java.io.File;

/**
 * PBDTGetAPPL (FileManager68k.findApplication) finds a program in the folder holding the asking program's own folder, as a
 * real Desktop Database knows every program on the disk however deep: Analog Helper 68k, in a folder of its own inside
 * "Analog 3.2 ƒ", asks every volume for 'MAG^' (Analog, beside that folder) and said "cannot find a copy of Analog 3 on any
 * mounted disk" while only its own folder and the volumes were walked. Run with a display.
 */
public class App68kDesktopCompanionTest {
	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-dt-companion-test");
		if(dir.exists())DiskImages.deleteTree(dir);
		File helperFolder=new File(dir,"Helper Folder");helperFolder.mkdirs();
		File helper=App68kSmokeTest.buildApplication(new File(helperFolder,"Helper"));
		File companion=App68kSmokeTest.buildApplication(new File(dir,"Companion"));
		byte[] info=new byte[16];System.arraycopy("APPLCMPN".getBytes("ISO-8859-1"),0,info,0,8);FinderInfo68k.write(companion,info);
		MacApp68k p=MacApp68k.launch(helper,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.toolbox==null||p.toolbox.windows.order.isEmpty())throw new AssertionError("the helper did not open a window: "+p.exitMessage);
		File found=p.toolbox.files.fileManager.findApplication(0x434d504e,1);
		System.out.println("PBDTGetAPPL 'CMPN' -> "+found);
		if(found==null||!found.getCanonicalFile().equals(companion.getCanonicalFile()))throw new AssertionError("the program beside the helper's folder is found by its creator");
		System.out.println("68K desktop companion test passed");
		System.exit(0);
	}
}
