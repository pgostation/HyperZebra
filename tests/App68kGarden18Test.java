import java.io.File;

/**
 * MacintoshGarden18-20 sweep (Oct 31 2026): _StackSpace is the room between SP and the top of the application heap
 * (HeapEnd), not SP minus the start of memory. Apple Dylan's 68K runtime sets its stack limit to ApplLimit (lowered by its
 * 'mem!' stack size) + StackSpace at start-up; the whole memory below SP put the limit far above the stack and every
 * Dylan program stopped with "Dylan error type 12 was signalled and not handled" (its stack-overflow check).
 * Apple Dylan's IDEs (Macintosh Common Lisp) also need: the 32-bit block header of a Handle's block written when the block sits
 * at an aligned address after a gap (PowerPC programs' 32-byte alignment), and the system script's itl2 in the System file.
 * Run with a display and a scratch user.home (test.sh).
 */
public class App68kGarden18Test {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0xa065,0x2b40,0xfe7c);                            // StackSpace -> -$184(A5)
		a.w(0x2b4f,0xfe80);                                   // MOVE.L SP,-$180(A5)
		a.w(0x7001,0x2b40,0xfe78);                            // done mark -$188(A5)
		a.label("idle");a.w(0x4267,0x2f3c,0x0000,0xffff,0x486d,0xfe40,0x2f3c,0x0000,0x0010,0x42a7,0xa860,0x544f,0x60e8); // WaitNextEvent loop
		return a.assemble();
	}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.write();return file;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-garden18-test");
		if(dir.exists())DiskImages.deleteTree(dir);
		dir.mkdirs();
		MacApp68k p=MacApp68k.launch(build(new File(dir,"StackSpaceApp")),null);
		if(!App68kSmokeTest.waitForLong(p,-0x188,15000))throw new AssertionError("the program did not reach its done mark: "+p.exitMessage);
		int a5=p.a5;
		int space=p.memory.readLong(a5-0x184),sp=p.memory.readLong(a5-0x180),heapEnd=p.memory.readLong(0x114),applLimit=p.memory.readLong(0x130);
		System.out.println(String.format("StackSpace %d (SP $%X, HeapEnd $%X, ApplLimit $%X)",space,sp,heapEnd,applLimit));
		if(space<=0||space!=sp-heapEnd)throw new AssertionError("StackSpace is not SP - HeapEnd: "+space);
		// Apple Dylan's limit: ApplLimit + StackSpace must not lie above the stack
		if(Integer.compareUnsigned(applLimit+space,sp)>0)throw new AssertionError("ApplLimit + StackSpace lies above SP: the Dylan runtime would signal a stack overflow");
		// MCL validates Handles by their 12-byte header: tag $80 at block-12, relative handle (handle - zone) at block-4
		M68kMemory m=new M68kMemory(16<<20,0x3040);m.blockHeaders=true;m.headerZone=0x3000;m.setBlockAlignment(32);
		int handle=m.allocate(4,4);
		for(int i=0;i<4;i++){
			int block=m.allocate(10,2);m.noteHandleBlock(handle,block,10);
			int tag=m.readByte(block-12),rel=m.readLong(block-4);
			System.out.println(String.format("aligned block $%X: tag $%02X relative handle $%X",block,tag,rel));
			if(tag!=0x80||rel!=handle-0x3000)throw new AssertionError("no 32-bit block header before an aligned block at $"+Integer.toHexString(block));
		}
		// the system script's itl2 (16384 Japanese, 0 Roman): GetResource of the script bundle's itlbSort ID finds one
		int itl2=p.toolbox.resources.internationalResource(2);
		byte[] data=itl2==0?null:p.toolbox.api.handleContents(itl2);
		if(data==null||data.length<10||data[0]!=0||data[1]!=10)throw new AssertionError("no itl2 in the System file");
		p.forceQuit();
		System.out.println("68K MacintoshGarden18-20 test passed");
		System.exit(0);
	}
}
