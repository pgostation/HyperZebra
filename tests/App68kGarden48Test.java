import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden48-51 sweep (Nov 2 2026):
 * <ul>
 * <li>A program without is32BitCompatible linked with MPW's 24-bit SANE str2dec (movem.l 12(A6),D4-D6; and.l Lo3Bytes,D6)
 * runs in the 24-bit world: the scanner masks the string's address, and a dialog's text on the stack above 16 MB read as
 * NaN (PageMaker 3.01's Page setup: "Not a valid measurement").</li>
 * <li>PStr2Dec scans by byte position with the length byte at 0: FreeHand 3.11 hands it C strings with index 0, so the
 * first digit stands where the length byte would be.</li>
 * <li>SetResLoad keeps the ResLoad word ($A5E) in step, both bytes: FreeHand saves the byte at $A5F around its
 * SetResLoad(false) scan and restores it; a 0 there left loading off and its segment loader spun for ever.</li>
 * <li>FSMakeFSSpec(vRefNum, fsRtParID, volume name) is the volume's own FSSpec (Alias Disk), not dirNFErr.</li>
 * <li>NavChooseVolume hands the volume back as its root folder (vRefNum, 2, ""), the form of a chosen folder: Alias Disk
 * reads it with PBGetCatInfo on parID.</li>
 * <li>A program loading GCS's decompressor ('GCdc') gets its clock before April 2020, when its archives expire ("Archive
 * File has Expired", Alias Sketch! 1.5's installer).</li>
 * </ul>
 */
public class App68kGarden48Test {
	private static final int TOP=0x00fff000;
	static final int DONE=-0x110;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-garden48").toFile().getCanonicalFile();
		try{
			str2dec24World(dir);
			headless(dir);
			chooseVolume(dir);
		}finally{deleteTree(dir);}
		System.out.println("App68kGarden48Test passed");
		System.exit(0);
	}

	/** CODE 1: marks DONE and quits; the str2dec prologue follows as code the program never reaches. */
	static byte[] code1(boolean str2dec){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x3b7c,0x1234,DONE&0xffff,0xa9f4); // MOVE.W #$1234,DONE(A5); ExitToShell
		if(str2dec)a.w(0x4e56,0x0000,0x4cee,0x0070,0x000c,0xccb8,0x031a,0x4e5e,0x4e75); // LINK; MOVEM.L 12(A6),D4-D6; AND.L Lo3Bytes,D6; UNLK; RTS
		return a.assemble();
	}
	static File app(File dir,String name,boolean str2dec,int sizeFlags) throws Exception {
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1(str2dec)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{(byte)(sizeFlags>>8),(byte)sizeFlags,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		rf.write();return file;
	}
	static boolean runsIn24BitWorld(File file) throws Exception {
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		if(process.memory.readWord(process.a5+DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		return process.addressing24;
	}
	static void str2dec24World(File dir) throws Exception {
		check(runsIn24BitWorld(app(dir,"Str2Dec24",true,0x5800)),"a program linked with the 24-bit str2dec and no is32BitCompatible runs 24-bit");
		check(!runsIn24BitWorld(app(dir,"Str2Dec32",true,0x5880)),"is32BitCompatible keeps it in the large world");
		check(!runsIn24BitWorld(app(dir,"Plain",false,0x5800)),"a program without the routine stays in the large world");
	}

	static void headless(File dir) throws Exception {
		OStack stack=App68kRinaldiXcmdTest.stackIn(dir,"S");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox set up
		Toolbox68k tb=api.application();

		// PStr2Dec (Pack7 selector 2): a C string with index 0, then a Pascal string with index 1
		int text=memory.allocate(16,2),index=memory.allocate(2,2),decimal=memory.allocate(32,2),valid=memory.allocate(2,2);
		memory.load(text,new byte[]{'3','6',0,0});memory.writeWord(index,0);
		str2dec(cpu,api,text,index,decimal,valid);
		check(decimalText(memory,decimal).equals("36e0"),"\"36\" with index 0 reads 36: "+decimalText(memory,decimal));
		check(memory.readWord(index)==2,"index after the digits: "+memory.readWord(index));
		memory.load(text,new byte[]{3,'1','.','5',' '});memory.writeWord(index,1);
		str2dec(cpu,api,text,index,decimal,valid);
		check(decimalText(memory,decimal).equals("15e-1"),"Pascal \"1.5\" reads 1.5: "+decimalText(memory,decimal));
		check(memory.readWord(index)==4&&memory.readByte(valid)==1,"Pascal index past the number, valid prefix: "+memory.readWord(index)+" "+memory.readByte(valid));

		// SetResLoad keeps the ResLoad word
		check(memory.readByte(0xa5f)!=0,"ResLoad's low byte is set at start-up");
		setResLoad(cpu,api,false);check(memory.readWord(0xa5e)==0,"SetResLoad(false) clears the ResLoad word");
		int saved=memory.readByte(0xa5f);
		setResLoad(cpu,api,true);check(memory.readWord(0xa5e)==0xffff,"SetResLoad(true) sets both bytes");
		check(saved==0,"the byte FreeHand saves follows SetResLoad");

		// FSMakeFSSpec(vRefNum, fsRtParID, volume name)
		int vRef=tb.files.volumeRefNumFor(dir),spec=memory.allocate(70,2),pb=memory.allocate(80,2),name=memory.allocate(64,2);
		memory.writeByte(name,0);
		check(makeSpec(cpu,api,memory,pb,vRef,2,name,spec)==0,"FSMakeFSSpec of the root");
		check(memory.readLong(spec+2)==1,"the root's parID is fsRtParID: "+memory.readLong(spec+2));
		byte[] volume=memory.readBytes(spec+6,memory.readByte(spec+6)+1);
		memory.load(name,volume);
		int again=memory.allocate(70,2);
		check(makeSpec(cpu,api,memory,pb,vRef,1,name,again)==0,"FSMakeFSSpec(vRefNum, fsRtParID, volume name) is noErr");
		check(java.util.Arrays.equals(memory.readBytes(spec,70),memory.readBytes(again,70)),"and gives the volume's own FSSpec");

		// GCS archives: the clock goes back before April 2020
		final long april2020=3668544000L;
		long before=tb.ownClockShift;
		tb.clockBeforeGcsExpiry();
		check(Toolbox68k.macNow()+tb.ownClockShift<april2020,"the clock is before April 2020");
		check((tb.ownClockShift-before)%Toolbox68k.CLOCK_CYCLE_SECONDS==0,"by whole 28-year cycles");
		System.setProperty("hz68k.yearshift","0");
		try{tb.ownClockShift=0;tb.clockBeforeGcsExpiry();check(tb.ownClockShift==0,"an explicit -Dhz68k.yearshift leaves the clock alone");}
		finally{System.clearProperty("hz68k.yearshift");}
	}
	static void str2dec(M68kCpu cpu,Mac68kApi api,int text,int index,int decimal,int valid) throws Exception {
		M68kMemory m=cpu.memory;int sp=TOP-32;
		m.writeWord(sp,2);m.writeLong(sp+2,valid);m.writeLong(sp+6,decimal);m.writeLong(sp+10,index);m.writeLong(sp+14,text);
		cpu.a[7]=sp;api.handle(cpu,0xa9ee,0x1000);
	}
	static String decimalText(M68kMemory m,int d) throws Exception {
		StringBuilder s=new StringBuilder();for(int i=0;i<m.readByte(d+4);i++)s.append((char)m.readByte(d+5+i));
		return (m.readByte(d)!=0?"-":"")+s+"e"+(short)m.readWord(d+2);
	}
	static void setResLoad(M68kCpu cpu,Mac68kApi api,boolean load) throws Exception {
		cpu.a[7]=TOP-32;cpu.memory.writeWord(cpu.a[7],load?0x0100:0);api.handle(cpu,0xa99b,0x1000);
	}
	static int makeSpec(M68kCpu cpu,Mac68kApi api,M68kMemory m,int pb,int vRef,int dirId,int name,int spec) throws Exception {
		m.fill(pb,80,0);m.writeLong(pb+18,name);m.writeWord(pb+22,vRef);m.writeLong(pb+28,spec);m.writeLong(pb+48,dirId);
		cpu.a[0]=pb;cpu.d[0]=0x1b;cpu.a[7]=TOP-32;api.handle(cpu,0xa260,0x1000);
		return (short)m.readWord(pb+16);
	}

	/** NavChooseVolume: the chosen volume's FSSpec is its root folder (vRefNum, 2, ""). */
	static void chooseVolume(File dir) throws Exception {
		PpcCarbonHarness.run("NavChooseVolume",h->{
			int reply=h.alloc(256);
			System.setProperty("hzppc.navreply",h.rt.toolbox.files.fileManager.volumes.get(0).getPath()); // the startup disk
			try{
				h.eq("NavChooseVolume",0,h.call("NavChooseVolume",0,reply,0,0,0,0));
				h.eq("valid",1,h.readByte(reply+2));
				int key=h.alloc(4),type=h.alloc(4),spec=h.alloc(80),size=h.alloc(4);
				h.eq("AEGetNthPtr",0,h.call("AEGetNthPtr",reply+PpcNavServicesTest.R_SELECTION,1,PpcNavServicesTest.FSS,key,type,spec,70,size));
				h.eq("volume FSSpec parID",2,h.readLong(spec+2));
				h.eq("volume FSSpec name",0,h.readByte(spec+6));
				h.call("NavDisposeReply",reply);
			}finally{System.clearProperty("hzppc.navreply");}
		});
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok - "+what);}
	static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
