import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden52-56 sweep (Nov 2 2026):
 * <ul>
 * <li>An INIT that takes memory for good by lowering BufPtr ($10C) and copying code there (allShare's DesktopInit, its
 * _HFSDispatch patch) gets a block of its own: BufPtr was the stack's top, the code lay in the live stack and was
 * overwritten, and every later extension (QuickTime) failed through the broken patch.</li>
 * <li>PrintDefault/PrValidate on a TPrint the program keeps in its globals, passed through a master pointer it pushed on
 * the stack (MacWrite 1.0): the record is filled in place, not "resized" into a new block that left the program's own
 * zero (page height 0: division by zero at start-up).</li>
 * <li>A check box or radio button no wider than its box shows no title (allShare's 16-pixel radio buttons with
 * static-text labels beside them).</li>
 * </ul>
 */
public class App68kGarden52Test {
	private static final int DONE=0x128,TAKEN=0x12c,CONTENT=0x130,SP=0x134;
	private static final int APPL_SCRATCH=0x0a78,BUF_PTR=0x10c;
	private static final int MAGIC=0xc0dec0de;

	/** The INIT: lowers BufPtr by 64 bytes, writes MAGIC there and leaves the address in ApplScratch. */
	static byte[] init(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x2038,BUF_PTR);                                       // MOVE.L BufPtr,D0
		a.w(0x0480).l(64);                                         // SUBI.L #64,D0
		a.w(0x21c0,BUF_PTR,0x2040);                                // MOVE.L D0,BufPtr; MOVEA.L D0,A0
		a.w(0x20bc).l(MAGIC);                                      // MOVE.L #MAGIC,(A0)
		a.w(0x21c0,APPL_SCRATCH,0x4e75);                           // MOVE.L D0,ApplScratch; RTS
		return a.assemble();
	}

	/** The program: deep stack use (a 32K frame filled), then what the INIT left. */
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x2b78,APPL_SCRATCH,0x10000-TAKEN);                    // MOVE.L ApplScratch,taken(A5)
		a.w(0x2b4f,0x10000-SP);                                    // MOVE.L SP,sp(A5)
		a.w(0x303c,0x1fff);                                        // MOVE.W #$1FFF,D0
		a.label("fill");a.w(0x2f3c).l(0x5a5a5a5a);a.dbra(0,"fill");      // MOVE.L #$5A5A5A5A,-(SP); DBRA D0,fill
		a.w(0x2e6d,0x10000-SP);                                    // MOVEA.L sp(A5),SP
		a.w(0x206d,0x10000-TAKEN,0x2b50,0x10000-CONTENT);          // MOVEA.L taken(A5),A0; MOVE.L (A0),content(A5)
		a.w(0x3b7c,0x1234,0x10000-DONE,0xa9f4);                    // MOVE.W #$1234,done(A5); _ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		bufPtrInit();
		printRecordInGlobals();
		narrowCheckBoxTitle();
		System.out.println("App68kGarden52Test passed");
		System.exit(0);
	}

	static void bufPtrInit() throws Exception {
		File extension=new File(Extensions68k.folder(),"Garden52 Test INIT");
		extension.getParentFile().mkdirs();
		try{
			Files.write(extension.toPath(),new byte[0]);
			ResourceFile68k fork=new ResourceFile68k(extension);fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("INIT"),0,null,0,init()));
			ResourceFile68k.writeForkBytes(extension,fork.serialize(),ResourceFile68k.Storage.NONE);
			FinderInfo68k.write(extension,new byte[]{'I','N','I','T','G','5','2','t',0,0,0,0,0,0,0,0});
			File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
			File file=new File(dir,"Garden52Test");
			ResourceFile68k rf=new ResourceFile68k(file);
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
			rf.write();
			MacApp68k process=MacApp68k.launch(file,null);
			process.thread.join(60000);
			if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
			M68kMemory m=process.memory;int a5=process.a5;
			check(m.readWord(a5-DONE)==0x1234,"the program reached its end");
			int taken=m.readLong(a5-TAKEN);
			check(taken!=0,"the INIT ran and lowered BufPtr");
			check(taken<M68kMemory.LOW_LIMIT,"the memory it took lies below 16 MB, as at boot: $"+Integer.toHexString(taken));
			check(taken<process.stackBottom||taken>=process.stackTop,"and outside the program's stack: $"+Integer.toHexString(taken));
			check(m.readLong(a5-CONTENT)==MAGIC,"what the INIT wrote there survived the program's stack use: $"+Integer.toHexString(m.readLong(a5-CONTENT)));
			check(m.blockContaining(taken)>=0,"and stays allocated");
		}finally{extension.delete();ResourceFile68k.AppleDouble.deleteWith(extension);}
	}

	static void printRecordInGlobals() throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		boolean printing=PrintManager68k.enabled;PrintManager68k.enabled=false;
		try{
			int record=memory.allocate(120,2),master=memory.allocate(4,2);memory.fill(record,120,0);memory.writeLong(master,record);
			cpu.a[7]=top-8;memory.writeLong(cpu.a[7],0xc8000000);api.handle(cpu,0xa8fd,0x2b00); // PrOpen
			cpu.a[7]=top-8;memory.writeLong(cpu.a[7],0x20040480);memory.writeLong(cpu.a[7]+4,master);api.handle(cpu,0xa8fd,0x2b02); // PrintDefault(&&record)
			check(memory.readLong(master)==record,"the master pointer still points at the program's record");
			check(memory.readWord(record)==3,"PrintDefault filled it in place (iPrVersion 3)");
			int height=(short)memory.readWord(record+12)-(short)memory.readWord(record+8);
			check(height>100,"rPage has a height: "+height);
			cpu.a[7]=top-10;memory.writeLong(cpu.a[7],0x52040498);memory.writeLong(cpu.a[7]+4,master);api.handle(cpu,0xa8fd,0x2b04); // PrValidate
			check(memory.readByte(top-2)==0,"PrValidate takes the record as valid");
			check(memory.readLong(master)==record,"and leaves it where it is");
		}finally{PrintManager68k.enabled=printing;}
	}

	static void narrowCheckBoxTitle(){
		check(ControlManager68k.titleClipped(0,2,100,116),"a 16-pixel radio button shows no title");
		check(ControlManager68k.titleClipped(0,1,282,300),"nor an 18-pixel check box");
		check(!ControlManager68k.titleClipped(0,1,100,200),"a wide check box shows its title");
		check(!ControlManager68k.titleClipped(0,0,100,116),"a push button keeps its title");
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok - "+what);}
}
