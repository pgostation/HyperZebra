import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * MacintoshGarden60-73 sweep (Nov 2 2026):
 * <ul>
 * <li>DIZero on a drive the program added leaves the new volume mounted, writable and as big as the drive: AppDisk 1.5 zeroes
 * its RAM disk, then creates its icon file with the drive number as vRefNum and polls GetVolInfo of the drive - that was
 * nsvErr (and the icon file went to the startup disk), so it quit at once with "files on the AppDisk still open".</li>
 * <li>UnmountVol of such a volume with nothing open on it is noErr (AppDisk's Quit), fBsyErr while a file on it is open.</li>
 * <li>A register-based PowerPC routine with no result that a 68K trap call reaches (QuickTime's ReserveMem patch: "D1 trap word,
 * D0 size") and that passes the trap on to 68K code: the 68K caller gets that call's D0, the result code - the size stayed
 * there, the Events sample of Developer CD III read it as MemErr 200 and ended up at address $100.</li>
 * <li>GetResource follows ResLoad in low memory when the program writes it itself: Apple File Exchange's translator code does
 * ST ResLoad after a SetResLoad(FALSE), got an empty handle and jumped through it to address 0.</li>
 * <li>A quit for a program with no Quit item that is not high-level-event aware sends it no 'quit' Apple event: Launcher 3.5
 * (Developer CD III, a dialog without menus) indexed its event table with what = 23 and ran into data.</li>
 * <li>Indexed GetWDInfo counts the working directories of process ioWDProcID (on volume ioVRefNum) and returns the reference
 * number in ioVRefNum: the System 6 Finder closes its own ('ERIK') with GetWDInfo(1) + CloseWD until none is left, and with
 * -1 there it looped for ever.</li>
 * </ul>
 * The quit part launches a program: run with a display.
 */
public class App68kGarden60Test {
	public static void main(String[] args) throws Exception {
		dizeroMountsVolume();
		resLoadInLowMemory();
		indexedWorkingDirectories();
		noQuitEventForUnawareProgram();
		PpcCarbonHarness.run("VoidRegisterPatch",App68kGarden60Test::voidRegisterPatch);
		System.out.println("App68kGarden60Test passed");
		System.exit(0);
	}

	static void dizeroMountsVolume() throws Exception {
		File directory=java.nio.file.Files.createTempDirectory("hyperzebra-garden60-test").toFile();OStack stack=new OStack(null);stack.file=new File(directory,"_stack.xml");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		Toolbox68k tb=api.application();
		int portVar=memory.allocate(4,2);cpu.a[7]=top-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x4600); // GetPort: the toolbox gets its CPU
		// the RAM disk of App68k HyperZebraRegressionTest's Disk Copy test: a driver whose Prime copies at dCtlPosition and ends through JIODone
		final int sectors=1600;int disk=memory.allocate(sectors*512,4);memory.fill(disk,sectors*512,0);
		int driver=memory.allocate(160,2);memory.fill(driver,160,0);
		memory.writeWord(driver,0x0f00);
		memory.load(driver+18,new byte[]{4,'.','R','A','M'});
		memory.load(driver+0x20,words(0x48e7,0x00c0,0x2229,0x0010,0x0681,disk>>>16,disk&0xffff,0x2028,0x0024,0x2140,0x0028,0x1428,0x0007,0x0c02,0x0002,
			0x6608,0x2268,0x0020,0x2041,0x6006,0x2241,0x2068,0x0020,0xa02e,0x4cdf,0x0300,0x2228,0x0028,0xd3a9,0x0010,0x7000,0x2f38,0x08fc,0x4e75));
		int others=driver+0x70;memory.load(others,words(0x7000,0x4e75));for(int r=0;r<5;r++)memory.writeWord(driver+8+r*2,r==1?0x20:others-driver);
		cpu.a[0]=driver;cpu.d[0]=~48;api.handle(cpu,0xa03d,0x4602);check((short)cpu.d[0]==0,"DrvrInstall of the RAM disk");
		int element=memory.allocate(24,2);memory.fill(element,24,0);memory.writeWord(element+4,1);memory.writeWord(element+12,sectors);
		cpu.a[0]=element;cpu.d[0]=4<<16|(~48&0xffff);api.handle(cpu,0xa04e,0x4604);check((short)cpu.d[0]==0,"AddDrive 4");
		// DIZero(4, "RAM Disk"): selector, volName, drvNum, result
		int name=memory.allocate(64,2);memory.load(name,new byte[]{8,'R','A','M',' ','D','i','s','k'});
		cpu.a[7]=top-10;memory.writeWord(cpu.a[7],10);memory.writeLong(cpu.a[7]+2,name);memory.writeWord(cpu.a[7]+6,4);memory.writeWord(cpu.a[7]+8,0x7fff);
		api.handle(cpu,0xa9e9,0x4606);
		check(cpu.a[7]==top-2&&(short)memory.readWord(top-2)==0,"DIZero answers noErr");
		check(memory.readWord(disk+1024)==0x4244,"the MDB went to the disk through the driver");
		int index=tb.files.fileManager.volumeNames.indexOf("RAM Disk");
		check(index>0,"the zeroed volume is mounted after the startup volume: "+tb.files.fileManager.volumeNames);
		// HGetVInfo by drive number
		int pb=memory.allocate(128,2),out=memory.allocate(64,2);
		memory.fill(pb,128,0);memory.writeLong(pb+18,out);memory.writeWord(pb+22,4);cpu.a[0]=pb;api.handle(cpu,0xa207,0x4608);
		check((short)cpu.d[0]==0,"HGetVInfo of drive 4: noErr");
		check((short)memory.readWord(pb+22)==-(index+1),"its vRefNum is the volume's");
		check((memory.readWord(pb+38)&0x0080)==0,"the volume is not locked");
		check(memory.readWord(pb+66)==4,"its drive is the program's");
		long total=(long)memory.readWord(pb+46)*memory.readLong(pb+48);
		check(total<=sectors*512L&&total>sectors*512L/2,"its capacity is the drive's: "+total);
		int freeBefore=memory.readWord(pb+62);
		// Create + write a file with the drive number as vRefNum: it lands on the RAM disk
		int file=memory.allocate(16,2);memory.load(file,new byte[]{4,'I','c','o','n'});
		memory.fill(pb,128,0);memory.writeLong(pb+18,file);memory.writeWord(pb+22,4);cpu.a[0]=pb;api.handle(cpu,0xa008,0x460a);
		check((short)cpu.d[0]==0,"Create on drive 4");
		File root=tb.files.fileManager.volumes.get(index);
		check(new File(root,"Icon").isFile(),"the file is on the zeroed volume");
		memory.fill(pb,128,0);memory.writeLong(pb+18,file);memory.writeWord(pb+22,4);memory.writeByte(pb+27,3);cpu.a[0]=pb;api.handle(cpu,0xa000,0x460c);
		check((short)cpu.d[0]==0,"Open it");int refNum=memory.readWord(pb+24);
		int data=memory.allocate(40000,2);memory.fill(data,40000,0x55);
		memory.writeLong(pb+32,data);memory.writeLong(pb+36,40000);memory.writeWord(pb+44,0);cpu.a[0]=pb;api.handle(cpu,0xa003,0x460e);
		check((short)cpu.d[0]==0,"write 40000 bytes");
		// UnmountVol while the file is open: fBsyErr; closed: noErr
		int vpb=memory.allocate(64,2);memory.fill(vpb,64,0);memory.writeWord(vpb+22,4);cpu.a[0]=vpb;api.handle(cpu,0xa00e,0x4610);
		check((short)cpu.d[0]==-47,"UnmountVol with a file open on it: fBsyErr");
		memory.fill(pb,128,0);memory.writeWord(pb+24,refNum);cpu.a[0]=pb;api.handle(cpu,0xa001,0x4612);
		memory.fill(pb,128,0);memory.writeLong(pb+18,out);memory.writeWord(pb+22,4);cpu.a[0]=pb;api.handle(cpu,0xa207,0x4614);
		check(memory.readWord(pb+62)<freeBefore,"the free blocks are the drive's less the file: "+memory.readWord(pb+62)+" < "+freeBefore);
		memory.fill(vpb,64,0);memory.writeWord(vpb+22,4);cpu.a[0]=vpb;api.handle(cpu,0xa00e,0x4616);
		check((short)cpu.d[0]==0,"UnmountVol of the RAM disk, nothing open: noErr");
		memory.fill(vpb,64,0);memory.writeWord(vpb+22,-1);cpu.a[0]=vpb;api.handle(cpu,0xa00e,0x4618);
		check((short)cpu.d[0]==-47,"the startup volume still stays (fBsyErr)");
		new File(root,"Icon").delete();
	}

	static void resLoadInLowMemory() throws Exception {
		File directory=java.nio.file.Files.createTempDirectory("hyperzebra-garden60-res").toFile();OStack stack=new OStack(null);stack.file=new File(directory,"_stack.xml");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		int portVar=memory.allocate(4,2);cpu.a[7]=top-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x4700);
		cpu.a[7]=top-2;memory.writeWord(cpu.a[7],0);api.handle(cpu,0xa99b,0x4702);            // SetResLoad(FALSE)
		check(memory.readWord(0xa5e)==0,"SetResLoad(FALSE) clears ResLoad");
		int[][] candidates={{0x4c444546,0},{0x4d444546,0},{0x5041434b,4},{0x5041434b,7},{0x464f4e54,0},{0x434e544c,0},{0x57444546,0},{0x5041542b,0}}; // LDEF MDEF PACK FONT CNTL WDEF PAT#
		int type=0,id=0,empty=0;
		for(int[] c:candidates){int h=getResource(api,cpu,memory,top,c[0],c[1]);if(h!=0&&memory.readLong(h)==0){type=c[0];id=c[1];empty=h;break;}}
		check(empty!=0,"a system resource comes back as an empty handle while ResLoad is off");
		memory.writeByte(0xa5e,0xff);                                                          // ST ResLoad
		int h=getResource(api,cpu,memory,top,type,id);
		check(h==empty,"the same handle");
		check(memory.readLong(h)!=0,"ResLoad set in low memory: GetResource loads it");
		cpu.a[7]=top-2;memory.writeWord(cpu.a[7],0x0100);api.handle(cpu,0xa99b,0x4704);       // SetResLoad(TRUE)
		check(memory.readWord(0xa5e)==0xffff,"SetResLoad(TRUE) sets both bytes");
	}
	private static int getResource(Mac68kApi api,M68kCpu cpu,M68kMemory memory,int top,int type,int id) throws Exception {
		cpu.a[7]=top-10;memory.writeWord(cpu.a[7],id);memory.writeLong(cpu.a[7]+2,type);memory.writeLong(cpu.a[7]+6,0);
		api.handle(cpu,0xa9a0,0x4706);
		return memory.readLong(top-4);
	}

	static void indexedWorkingDirectories() throws Exception {
		File directory=java.nio.file.Files.createTempDirectory("hyperzebra-garden60-wd").toFile();OStack stack=new OStack(null);stack.file=new File(directory,"_stack.xml");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		int portVar=memory.allocate(4,2);cpu.a[7]=top-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x4800);
		FileManager68k fm=api.application().files.fileManager;
		File folder=new File(directory,"Folder");folder.mkdirs();
		int finderRef=fm.workingDirectoryRefFor(folder);                                        // a Finder ('ERIK') working directory
		int pb=memory.allocate(64,2);
		memory.fill(pb,64,0);memory.writeWord(pb+22,finderRef);cpu.a[0]=pb;cpu.d[0]=7;api.handle(cpu,0xa260,0x4802); // GetWDInfo(finderRef)
		int dirId=memory.readLong(pb+48),volume=(short)memory.readWord(pb+32);
		memory.fill(pb,64,0);memory.writeWord(pb+22,volume);memory.writeLong(pb+48,dirId);memory.writeLong(pb+28,0x54455354);cpu.a[0]=pb;cpu.d[0]=1;api.handle(cpu,0xa260,0x4804); // OpenWD(.., 'TEST')
		check((short)cpu.d[0]==0,"OpenWD for process 'TEST'");int testRef=(short)memory.readWord(pb+22);
		check(testRef!=finderRef,"a working directory of its own");
		// the Finder's loop: GetWDInfo(index 1, 'ERIK') + CloseWD until there is none
		int closed=0;boolean sawFinderRef=false;
		for(int i=0;i<100;i++){
			memory.fill(pb,64,0);memory.writeWord(pb+26,1);memory.writeLong(pb+28,FileManager68k.FINDER_WD_PROC_ID);cpu.a[0]=pb;cpu.d[0]=7;api.handle(cpu,0xa260,0x4806);
			if((short)cpu.d[0]!=0)break;
			int ref=(short)memory.readWord(pb+22);
			check(memory.readLong(pb+28)==FileManager68k.FINDER_WD_PROC_ID,"indexed GetWDInfo returns one of process 'ERIK'");
			check(ref!=-1&&ref!=testRef,"its reference number in ioVRefNum: "+ref);
			if(ref==finderRef)sawFinderRef=true;
			memory.fill(pb,64,0);memory.writeWord(pb+22,ref);cpu.a[0]=pb;cpu.d[0]=2;api.handle(cpu,0xa260,0x4808); // CloseWD
			check((short)cpu.d[0]==0,"CloseWD of it");closed++;
		}
		check(sawFinderRef,"the Finder's working directory was found by index");
		check(closed<100,"the loop ends: "+closed+" closed");
		memory.fill(pb,64,0);memory.writeWord(pb+26,1);memory.writeLong(pb+28,0x54455354);cpu.a[0]=pb;cpu.d[0]=7;api.handle(cpu,0xa260,0x480a);
		check((short)cpu.d[0]==0&&(short)memory.readWord(pb+22)==testRef,"process 'TEST' keeps its own");
		check(memory.readLong(pb+48)==dirId,"with its directory");
	}

	private static final int SEEN=0xff5c,LOOPS=0xff5a;
	/** No menus, SIZE without isHighLevelEventAware: GetNextEvent(everyEvent) in a loop, notes any what = 23. */
	static byte[] menuLessLoopCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0xa970,0x548f);   // GetNextEvent(everyEvent,&event)
		a.w(0x526d,LOOPS);                                       // ADDQ.W #1,loops(A5)
		a.w(0x302d,0xff60,0x0c40,0x0017);                        // CMPI.W #23,event.what
		a.branch(0x66,"loop");
		a.w(0x3b7c,0x1234,SEEN);
		a.branch(0x60,"loop");
		return a.assemble();
	}

	static void noQuitEventForUnawareProgram() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"Garden60NoMenus");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,menuLessLoopCode()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		try{
			long deadline=System.currentTimeMillis()+20000;
			while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.memory.readWord(process.a5-(0x10000-LOOPS))<50))Thread.sleep(50);
			check(!process.finished&&process.memory.readWord(process.a5-(0x10000-LOOPS))>=50,"the program runs its event loop");
			Thread.sleep(2500); // past the wait for a Quit item to appear
			process.requestQuit();
			Thread.sleep(3500);
			check(process.memory.readWord(process.a5-(0x10000-SEEN))!=0x1234,"no high-level event reached it");
			check(!process.finished,"it is still running (HyperZebra's quit offers to force it)");
		}finally{process.kill();}
	}

	static final int RESERVE_MEM_PROC_INFO=0x00033002; // kRegisterBased, no result, D1 word, D0 long

	static void voidRegisterPatch(PpcCarbonHarness h) throws Exception {
		// the "old trap": MOVEQ #0,D0; RTS
		int old=h.alloc(8);h.memory.writeWord(old,0x7000);h.memory.writeWord(old+2,0x4e75);
		int cup=h.rt.nativeSymbol("InterfaceLib","CallUniversalProc",Pef.CLASS_TVECTOR,false);
		h.check("CallUniversalProc is exported",cup!=0);
		// the PowerPC patch: CallUniversalProc(old, procInfo, trap word, size) and return nothing
		int code=h.alloc(96),tvector=h.alloc(8);
		int[] ppc={0x7c0802a6,0x90010008,0x9421ffc0,
			0x3c600000|old>>>16,0x60630000|old&0xffff,0x3c800000|RESERVE_MEM_PROC_INFO>>>16,0x60840000|RESERVE_MEM_PROC_INFO&0xffff,
			0x3ca00000,0x60a5a040,0x38c000c8,
			0x3d800000|cup>>>16,0x618c0000|cup&0xffff,0x800c0000,0x804c0004,0x7c0903a6,0x4e800421,
			0x80010048,0x38210040,0x7c0803a6,0x4e800020};
		for(int i=0;i<ppc.length;i++)h.memory.writeLong(code+4*i,ppc[i]);
		h.memory.writeLong(tvector,code);h.memory.writeLong(tvector+4,0);
		int rd=h.rt.newRoutineDescriptor(tvector,RESERVE_MEM_PROC_INFO,1);
		// the 68K caller: MOVE.L #200,D0; MOVE.W #$A040,D1; MOVEA.L #rd,A0; JSR (A0); MOVE.L D0,out; RTS
		int out=h.alloc(4),caller=h.alloc(40);
		int[] c68={0x203c,0,200,0x323c,0xa040,0x207c,rd>>>16,rd&0xffff,0x4e90,0x23c0,out>>>16,out&0xffff,0x4e75};
		for(int i=0;i<c68.length;i++)h.memory.writeWord(caller+2*i,c68[i]);
		h.memory.writeLong(out,-1);
		h.rt.callUniversal(caller,0,new int[0]);
		h.eq("D0 after the patched trap is the passed-on trap's result",0,h.readLong(out));
		System.out.println("ok - a void register-based PowerPC patch returns the nested trap's D0");
	}

	private static byte[] words(int... words){
		byte[] bytes=new byte[words.length*2];
		for(int i=0;i<words.length;i++){bytes[i*2]=(byte)(words[i]>>>8);bytes[i*2+1]=(byte)words[i];}
		return bytes;
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok - "+what);}
}
