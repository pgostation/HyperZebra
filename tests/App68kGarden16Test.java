import java.io.File;

/**
 * MacintoshGarden16-17 sweep (Oct 31 2026), in one SIZE-less program:
 * - GetNewCWindow attaches the program's 'pltt' with the 'WIND's ID (IM V "Palette Manager"): AnGST 1.2.2 writes its labels with
 *   PmForeColor(0) of 'pltt' 128 (white) on black bars and they vanished when entry 0 came back black;
 * - FreeMem is at most 2 MB for a program without a SIZE resource: Animation Toolkit's 16-bit frame table (count*4+4, count =
 *   FreeMem / 292) overflowed with 4 MB and it cleared the table through a NIL-returned Handle over its own event loop;
 * - FindFolder knows the Extensions Manager's "(Disabled)" folders and makes them only when asked: AIM 4.3's VISE installer
 *   asks 'extD'/'strD' with kCreateFolder and stopped with "requires a System Folder on the destination disk" (1008:1,-43);
 * - a Save-dialog name with '/' is the host's ':' in the reply (Anubis W/PC's "Atto install W/PC folder" became a folder
 *   "Atto install W" that does not exist, and its DirCreate of "PC folder" failed with dirNFErr -120).
 * Run with a display and a scratch user.home (test.sh).
 */
public class App68kGarden16Test {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42a7,0x3f3c,0x0080,0x42a7,0x70ff,0x2f00,0xaa46); // GetNewCWindow(128, nil, (WindowPtr)-1)
		a.w(0x205f,0x2b48,0xff00);                            // MOVEA.L (SP)+,A0; MOVE.L A0,-$100(A5)
		a.w(0x2f08,0xa873);                                   // SetPort(window)
		a.w(0x4267,0xaa97);                                   // PmForeColor(0)
		a.w(0x206d,0xff00,0x2b68,0x0024,0xfe80,0x3b68,0x0028,0xfe84); // rgbFgColor (CGrafPort +36) -> -$180(A5)
		a.w(0xa01c,0x2b40,0xfe7c);                            // FreeMem -> -$184(A5)
		a.w(0x7001,0x2b40,0xfe78);                            // done mark -$188(A5)
		a.label("idle");a.w(0x4267,0x3f3c,0xffff,0x486d,0xfe40,0x2f3c,0x0000,0x0010,0x42a7,0xa860,0x544f,0x60e8); // WaitNextEvent loop
		return a.assemble();
	}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		// WIND 128: (50,50)-(150,250), documentProc, visible, no go-away, title "P"
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),128,null,0,new byte[]{0,50,0,50,0,(byte)150,0,(byte)250,0,0,0,1,0,0,0,0,0,0,1,'P'}));
		// 'pltt' 128: entry 0 white (pmCourteous), entry 1 black (pmTolerant)
		byte[] pltt=new byte[16+2*16];pltt[1]=2;
		for(int i=0;i<6;i++)pltt[16+i]=(byte)0xff;
		pltt[32+7]=2;
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("pltt"),128,null,0,pltt));
		rf.write();return file;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-garden16-test");
		if(dir.exists())DiskImages.deleteTree(dir);
		dir.mkdirs();
		MacApp68k p=MacApp68k.launch(build(new File(dir,"PaletteApp")),null);
		if(!App68kSmokeTest.waitForLong(p,-0x188,15000))throw new AssertionError("the program did not reach its done mark: "+p.exitMessage);
		int a5=p.a5;
		int red=p.memory.readWord(a5-0x180),green=p.memory.readWord(a5-0x17e),blue=p.memory.readWord(a5-0x17c);
		System.out.println(String.format("PmForeColor(0) after GetNewCWindow(128) with 'pltt' 128: rgbFgColor %04X %04X %04X",red,green,blue));
		if(red!=0xffff||green!=0xffff||blue!=0xffff)throw new AssertionError("the window did not get the 'pltt' with its 'WIND's ID");
		int free=p.memory.readLong(a5-0x184);
		System.out.println("FreeMem of a SIZE-less program: "+free);
		if(free<=0||free>2*1024*1024)throw new AssertionError("FreeMem is not capped at 2 MB without a SIZE resource: "+free);
		if(8191*292<free)throw new AssertionError("Animation Toolkit's frame table would overflow");

		FileSystem68k fs=p.toolbox.files;
		for(int type:new int[]{0x65787444,0x73747244}){ // extD, strD
			File asked=fs.specialFolder(type,false);
			if(asked!=null)throw new AssertionError("a disabled-items folder that is not there is made without kCreateFolder: "+asked);
			File made=fs.specialFolder(type,true);
			System.out.println("FindFolder '"+AppleEvents68k.fourcc(type)+"' kCreateFolder -> "+made);
			if(made==null||!made.isDirectory()||!made.getName().endsWith(" (Disabled)")||!made.getParentFile().equals(fs.specialFolder(0x6d616373,false)))
				throw new AssertionError("FindFolder did not make the Extensions Manager folder in the System Folder: "+made);
			if(!made.delete())throw new AssertionError("could not remove "+made);
		}

		File typed=p.toolbox.standardFile.typedFile(dir,"Atto install W/PC folder");
		System.out.println("Save name with '/' -> "+typed);
		if(!typed.getParentFile().getCanonicalFile().equals(dir.getCanonicalFile())||!typed.getName().equals(HostMacFiles.hostFileName("Atto install W:PC folder")))
			throw new AssertionError("a '/' in a typed Mac name became a host folder separator: "+typed);

		p.forceQuit();
		System.out.println("68K MacintoshGarden16-17 test passed");
		System.exit(0);
	}
}
