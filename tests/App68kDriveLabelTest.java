import java.io.File;

/**
 * Finder-facing facts a program asks the System for: the disk driver's Control csCode 23 (kDriveInfo) answers a fixed
 * internal SCSI disk ($0601), and GetLabel (_IconDispatch $050B) fills in a label's colour and name ('lstr' of the
 * System file) instead of returning noErr with both left as they were. No window; run with a display.
 */
public class App68kDriveLabelTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// Control(-39 the host volumes' disk driver, kDriveInfo 23)
		a.leaPc("pb",0);a.w(0x317c,0xffd9,0x0018,0x317c,0x0017,0x001a);
		a.w(0xa004,0x3b40,0xff38);            // _Control; MOVE.W D0,-200(A5)
		a.w(0x2b68,0x001c,0xff3c);            // MOVE.L csParam(A0),-196(A5)
		// GetLabel(2, -220(A5), -500(A5))
		a.w(0x554f,0x3f3c,0x0002,0x486d,0xff24,0x486d,0xfe0c,0x303c,0x050b,0xabc9);
		a.w(0x3b5f,0xff40);                   // MOVE.W (SP)+,-192(A5)
		a.w(0x7001,0x2b40,0xff44);            // MOVEQ #1,D0; MOVE.L D0,-188(A5): done
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f);
		a.branch(0x60,"loop");
		a.label("pb");for(int i=0;i<25;i++)a.w(0);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"DriveLabelApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k p=MacApp68k.launch(file,null);
		boolean done=App68kSmokeTest.waitForLong(p,-188,20000); // past the extensions' INITs and the two calls
		if(p.finished)throw new AssertionError("the application stopped: "+p.exitMessage);
		if(!done)throw new AssertionError("the program did not get past GetLabel");
		int a5=p.a5;M68kMemory m=p.memory;
		int driveResult=(short)m.readWord(a5-200),driveInfo=m.readLong(a5-196),labelResult=(short)m.readWord(a5-192);
		int red=m.readWord(a5-220),green=m.readWord(a5-218),blue=m.readWord(a5-216);String name=p.toolbox.encoding.decode(m.readBytes(a5-499,m.readByte(a5-500)&0xff));
		System.out.println("kDriveInfo -> "+driveResult+" $"+Integer.toHexString(driveInfo)+"; GetLabel(2) -> "+labelResult+" "+Integer.toHexString(red)+"/"+Integer.toHexString(green)+"/"+Integer.toHexString(blue)+" \""+name+"\"");
		if(driveResult!=0||driveInfo!=0x601)throw new AssertionError("kDriveInfo must say a fixed internal SCSI disk");
		if(labelResult!=0||red!=0xdddd||green!=0x0909||blue!=0x0707||!name.equals("Hot"))throw new AssertionError("GetLabel(2) is Hot, red");
		System.out.println("68K drive info / label test passed.");
		System.exit(0);
	}
}
