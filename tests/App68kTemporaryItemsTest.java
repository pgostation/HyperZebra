import java.io.File;
import java.nio.file.Files;

/**
 * Temporary Items as a Mac starts up with it: what an earlier run left in the startup disk's Temporary Items moves to
 * "Rescued items from <disk>" in its Trash the first time a program asks for the folder (FindFolder 'temp'); what this run
 * puts there stays. Before, the folder kept everything for good, and 「謎」-REMIX-'s MIDI XFCN, which looks for a free
 * MIDI_XCMD_TEMP.1 … .9 (.10 is cut back to .1), hung at the open of the stack after nine runs.
 */
public class App68kTemporaryItemsTest {
	public static void main(String[] args) throws Exception {
		File temp=new File(FileSystem68k.bootVolumeDirectory(),"Temporary Items");
		temp.mkdirs();
		File old=new File(temp,"MIDI_XCMD_TEMP.1");
		Files.write(old.toPath(),new byte[]{1,2,3});
		old.setLastModified(System.currentTimeMillis()-3600_000L); // left by an earlier run
		File dir=Files.createTempDirectory("hz68k-tempitems").toFile();
		File file=new File(dir,"TempItemsApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,App68kDiskImageMountTest.code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k p=MacApp68k.launch(file,null);
		App68kSmokeTest.waitForProgramCode(p,20000);
		if(p.finished)throw new AssertionError("the application stopped: "+p.exitMessage);
		File found=p.toolbox.files.specialFolder(0x74656d70,true);
		if(found==null||!found.getCanonicalFile().equals(temp.getCanonicalFile()))throw new AssertionError("FindFolder temp: "+found);
		if(old.exists())throw new AssertionError("an earlier run's temporary file is rescued at start-up");
		File[] rescued=new File(new File(temp.getParentFile(),"Trash"),"Rescued items from "+p.toolbox.files.fileManager.volumeNameOf(temp)).listFiles();
		if(rescued==null||rescued.length!=1||!rescued[0].getName().equals("MIDI_XCMD_TEMP.1"))
			throw new AssertionError("it is in the Trash's Rescued items folder: "+java.util.Arrays.toString(rescued));
		File now=new File(temp,"MIDI_XCMD_TEMP.1");
		Files.write(now.toPath(),new byte[]{4});
		p.toolbox.files.specialFolder(0x74656d70,true);
		if(!now.exists())throw new AssertionError("a temporary file of this run stays");
		System.out.println("App68kTemporaryItemsTest passed");
		System.exit(0);
	}
}
