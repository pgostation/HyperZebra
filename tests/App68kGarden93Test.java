import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden93-100 sweep (Nov 4 2026):
 * <ul>
 * <li>GetPixPat of a direct (32-bit) 'ppat' whose pmTable offset points at the resource's end, with no colour table after it:
 * @-time 1.1's window background (ResEdit-made 'ppat' 256) came back NIL and FillCRect painted the window black.</li>
 * <li>A control panel answering cdevGenErr at initDev closes without an error of HyperZebra's own, and the notification it
 * queued gets its system task time before the process ends: ATM Deluxe 4.0's panel queues a response that launches the panel
 * file as the ATM Deluxe program, then closes itself.</li>
 * <li>A program launched from a 'cdev' file runs that file's INIT first, as at boot (ATM Deluxe 4.0 said "ATM Deluxe was not
 * loaded when you last restarted" without it).</li>
 * <li>Driver Read/Write of a volume's boot blocks: System 7's boot blocks on the startup volume, writes kept; other raw blocks
 * still readErr. At Ease 1.1's control panel reads them ("error reading the At Ease Preferences file" before).</li>
 * <li>Pack14 $0512 puts a string in for "^n" (At Ease's "“^0” arrancará con el ^1.").</li>
 * <li>The Apple CD-ROM driver's WhoIsThere (Status 97) names the CD drive's SCSI ID, the one whose unit is the CD driver's
 * refNum: Audiodeck 1.0.5 stopped at "Unable to locate the CD-ROM player".</li>
 * <li>A high-level-event-aware program (SIZE $0040) launched with a document has AppParmHandle NIL - the document comes in
 * the Open Documents event only (measured: System 7.5.3 Finder, AppParmsTest); others keep the list. AtariVD Editor opened a
 * dropped disk twice.</li>
 * </ul>
 * The control-panel and program parts launch processes: run with a display.
 */
public class App68kGarden93Test {
	static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden93-test").toFile();
		System.setProperty("user.home",root.getPath());System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		try{
			if(only.isEmpty()||only.equals("ppat"))directPatternWithoutTable();
			if(only.isEmpty()||only.equals("bootblocks"))bootBlocks();
			if(only.isEmpty()||only.equals("helpparam"))helpParamText();
			if(only.isEmpty()||only.equals("whoisthere"))whoIsThere();
			if(only.isEmpty()||only.equals("cdevgenerr"))panelClosingItselfRunsNotification();
			if(only.isEmpty()||only.equals("cdevinit"))programFromPanelFileRunsInit();
			if(only.isEmpty()||only.equals("appparms"))appParmsOnlyForClassicPrograms();
		}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.out.println("App68kGarden93Test passed");
		System.exit(0);
	}

	private static M68kMemory memory;private static M68kCpu cpu;private static Mac68kApi api;private static Toolbox68k tb;
	private static void toolbox() throws Exception {
		if(api!=null)return;
		File directory=Files.createTempDirectory("hyperzebra-garden93-stack").toFile();OStack stack=new OStack(null);stack.file=new File(directory,"_stack.xml");
		memory=new M68kMemory();api=new Mac68kApi(memory,stack);cpu=new M68kCpu(memory,0x1000,api);tb=api.application();
		int portVar=memory.allocate(4,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x4600); // GetPort: the toolbox gets its CPU
	}

	/** @-time's 'ppat' 256: type 1, PixMap at $1C (32 x 32, 32-bit direct, pmTable = $104E = the resource size), pixels at $4E. */
	static byte[] directPattern(){
		byte[] d=new byte[0x4e+128*32];
		w2(d,0,1);w4(d,2,0x1c);w4(d,6,0x4e);
		for(int i=0;i<8;i+=2){d[20+i]=(byte)0xaa;d[21+i]=0x55;}
		int m=0x1c;w2(d,m+4,0x8080);w2(d,m+10,32);w2(d,m+12,32);w2(d,m+14,1);w4(d,m+22,0x480000);w4(d,m+26,0x480000);
		w2(d,m+30,16);w2(d,m+32,32);w2(d,m+34,3);w2(d,m+36,8);w4(d,m+42,d.length);
		for(int i=0x4e;i<d.length;i+=4){d[i]=0;d[i+1]=(byte)0xdd;d[i+2]=(byte)0xdd;d[i+3]=(byte)0xdd;}
		return d;
	}
	static void directPatternWithoutTable() throws Exception {
		toolbox();
		int handle=api.quickDraw().pixPatFromResource(directPattern());
		check(handle!=0,"a direct 'ppat' with pmTable at the resource's end makes a PixPat");
		int pat=memory.readLong(handle);
		check(memory.readWord(pat)==1,"a full-colour pattern (patType 1)");
		int map=memory.readLong(memory.readLong(pat+2));
		check(memory.readWord(map+32)==32,"its PixMap is 32-bit");
		check(memory.readLong(memory.readLong(memory.readLong(pat+6)))==0x00dddddd,"its pixels are the resource's");
	}

	/** Driver Read/Write ($A002/$A003) on the fixed-disk driver: refNum, drive, offset, count, buffer. */
	static int driverIo(int trap,int drive,int offset,int count,int buffer) throws Exception {
		int pb=memory.allocate(80,2);memory.fill(pb,80,0);
		memory.writeWord(pb+24,FileManager68k.DISK_DRIVER_REF);memory.writeWord(pb+22,drive);memory.writeLong(pb+32,buffer);memory.writeLong(pb+36,count);
		memory.writeWord(pb+44,1);memory.writeLong(pb+46,offset);
		cpu.a[0]=pb;api.handle(cpu,trap,0x4620);return (short)cpu.d[0];
	}
	static void bootBlocks() throws Exception {
		toolbox();
		int drive=tb.files.fileManager.driveOf(0),buffer=memory.allocate(1024,2);
		check(driverIo(0xa002,drive,0,1024,buffer)==0,"the startup volume's boot blocks can be read");
		check(memory.readWord(buffer)==0x4c4b,"they begin with 'LK'");
		check("System".equals(tb.readPascal(buffer+10)),"bbSysName is System");
		check("Finder".equals(tb.readPascal(buffer+26)),"bbShellName is Finder");
		memory.load(buffer+26,new byte[]{7,'A','t',' ','E','a','s','e'});
		check(driverIo(0xa003,drive,26,16,buffer+26)==0,"bbShellName can be written");
		int again=memory.allocate(1024,2);
		check(driverIo(0xa002,drive,0,1024,again)==0&&"At Ease".equals(tb.readPascal(again+26)),"and reads back as written");
		check(driverIo(0xa002,drive,1024,512,again)==-19,"blocks after the boot blocks are still not offered (readErr)");
	}

	static void helpParamText() throws Exception {
		toolbox();
		int text=memory.allocate(256,2),param=memory.allocate(64,2);
		tb.writePascal(text,"\u201c^0\u201d will start up with the ^1.",255);tb.writePascal(param,"Finder",63);
		cpu.a[7]=TOP-12;memory.writeWord(cpu.a[7],'1');memory.writeLong(cpu.a[7]+2,param);memory.writeLong(cpu.a[7]+6,text);memory.writeWord(cpu.a[7]+10,0x5555);
		cpu.d[0]=0x0512;api.handle(cpu,0xa830,0x4622);
		check(cpu.a[7]==TOP-2&&memory.readWord(TOP-2)==0,"Pack14 $0512 pops its arguments and answers noErr");
		tb.writePascal(param,"HyperZebra HD",63);
		cpu.a[7]=TOP-12;memory.writeWord(cpu.a[7],'0');memory.writeLong(cpu.a[7]+2,param);memory.writeLong(cpu.a[7]+6,text);
		cpu.d[0]=0x0512;api.handle(cpu,0xa830,0x4624);
		check("\u201cHyperZebra HD\u201d will start up with the Finder.".equals(tb.readPascal(text)),"\"^1\" and \"^0\" are replaced: "+tb.readPascal(text));
	}

	static void whoIsThere() throws Exception {
		toolbox();
		int pb=memory.allocate(80,2);memory.fill(pb,80,0);memory.writeWord(pb+24,FileManager68k.CD_DRIVER_REF);memory.writeWord(pb+26,97);
		cpu.a[0]=pb;api.handle(cpu,0xa005,0x4626);
		check((short)cpu.d[0]==0,"WhoIsThere answers noErr");
		int ids=memory.readWord(pb+28);
		check(Integer.bitCount(ids)==1,"one CD drive: "+Integer.toBinaryString(ids));
		check(-(33+Integer.numberOfTrailingZeros(ids))==FileManager68k.CD_DRIVER_REF,"its unit (32 + SCSI ID) is the CD driver's refNum");
	}

	/** initDev: NewPtrClear an NMRec whose nmResp writes 7 to $A78, NMInstall it, answer cdevGenErr (-1). */
	static byte[] closingCdev(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4e56,0x0000,0x302e,0x001a,0x4a40);a.branch(0x66,"other"); // LINK A6,#0; MOVE.W message,D0; TST.W D0; BNE other
		a.w(0x7024,0xa31e);a.leaPc("resp",1);                        // MOVEQ #36,D0; _NewPtrClear; LEA resp(PC),A1
		a.w(0x317c,0x0008,0x0004,0x2149,0x001c,0xa05e);              // MOVE.W #nmType,qType(A0); MOVE.L A1,nmResp(A0); _NMInstall
		a.w(0x2d7c,0xffff,0xffff,0x001c);a.branch(0x60,"done");      // MOVE.L #cdevGenErr,result
		a.label("other");a.w(0x2d6e,0x000c,0x001c);
		a.label("done");a.w(0x4e5e,0x205f,0x4fef,0x0014,0x4ed0);
		a.label("resp");a.w(0x31fc,0x0007,0x0a78,0x2e9f,0x4e75);     // MOVE.W #7,$A78; MOVE.L (SP)+,(SP); RTS
		return a.assemble();
	}
	static void panelClosingItselfRunsNotification() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"Garden93ClosingPanel");
		ResourceFile68k rf=new ResourceFile68k(file);int id=ControlPanelHost68k.CPANEL_ID;
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cdev"),id,"Test cdev",0,closingCdev()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("mach"),id,null,0,new byte[]{(byte)0xff,(byte)0xff,0,0}));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("nrct"),id,null,0,new byte[]{0,1,(byte)0xff,(byte)0xff,0,87,0,99,0,(byte)187}));
		rf.write();
		MacApp68k process=MacApp68k.launchControlPanel(file);
		process.thread.join(20000);
		check(process.finished,"the panel's process ends");
		check(process.exitMessage==null,"cdevGenErr is no error of HyperZebra's: "+process.exitMessage);
		check(process.memory.readWord(0xa78)==7,"the notification response the panel queued has run");
	}

	/** A program in a file of type 'cdev' (ATM Deluxe 4.0): CODE 0/1 that just returns, INIT 128 writing 'INIT' to $A78. */
	static void programFromPanelFileRunsInit() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"Garden93PanelProgram");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,new byte[]{0,0,0,1,0x4e,0x75}));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("INIT"),128,null,0,new byte[]{0x21,(byte)0xfc,0x49,0x4e,0x49,0x54,0x0a,0x78,0x4e,0x75}));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cdev"),ControlPanelHost68k.CPANEL_ID,null,0,closingCdev()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		FinderInfo68k.write(file,"cdevTEST\0\0\0\0\0\0\0\0".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(20000);
		check(process.finished,"the program ends: "+process.exitMessage);
		check(process.memory.readLong(0xa78)==0x494e4954,"the INIT of its file ran before it");
	}

	/** A program whose CODE 1 copies AppParmHandle to $A78 (with $FFFFFFFF there first) and returns; {@code sizeFlags} in its SIZE. */
	static long appParmHandleOf(String name,int sizeFlags,File document) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,new byte[]{0,0,0,1,0x21,(byte)0xf8,0x0a,(byte)0xec,0x0a,0x78,0x4e,0x75})); // MOVE.L $AEC.W,$A78.W; RTS
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{(byte)(sizeFlags>>>8),(byte)sizeFlags,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,new java.util.ArrayList<File>(java.util.Arrays.asList(document)));
		process.thread.join(20000);
		check(process.finished,name+" ends: "+process.exitMessage);
		return process.memory.readLong(0xa78)&0xffffffffL;
	}
	static void appParmsOnlyForClassicPrograms() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File document=new File(dir,"Garden93 Document");Files.write(document.toPath(),"text".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
		check(appParmHandleOf("Garden93 HLE",0x00c0,document)==0,"a high-level-event-aware program has AppParmHandle NIL");
		check(appParmHandleOf("Garden93 Classic",0x0080,document)!=0,"another one gets its documents in AppParmHandle");
	}

	private static void w2(byte[] d,int o,int v){d[o]=(byte)(v>>>8);d[o+1]=(byte)v;}
	private static void w4(byte[] d,int o,int v){w2(d,o,v>>>16);w2(d,o+2,v);}
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok - "+what);}
}
