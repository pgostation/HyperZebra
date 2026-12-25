import java.io.File;

/**
 * Segment Loader regression: a program that patches _LoadSeg and chains to the original with JMP (some applications
 * pre-loads its segments that way) must still land in the jump-table entry's routine, UnloadSeg must put the
 * entry back into its unloaded form, and the next call must reload the segment. LoadSeg(0) leaves the jump table alone.
 */
public class App68kSegmentTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                       // segment header: first JT entry offset 0, 1 entry
		a.w(0x4267,0xa9f0);                       // CLR.W -(SP); _LoadSeg: CODE 0 (DAE preloads every CODE ID, 0 included)
		a.w(0x0c6d,0x3f3c,0x002a);a.branch(0x66,"fail"); // the jump table is untouched: segment 2's entry is still unloaded
		a.w(0x303c,0xa9f0,0xa746);                // MOVE.W #_LoadSeg,D0; _GetTrapAddress,newTool
		a.w(0x2b48,0xfff4);                       // MOVE.L A0,-12(A5): original LoadSeg
		a.leaPc("patch",0);a.w(0x303c,0xa9f0,0xa647); // LEA patch,A0; _SetTrapAddress,newTool
		a.w(0x42ad,0xfff8,0x42ad,0xfff0);         // CLR.L -8(A5) (calls), CLR.L -16(A5) (patch invocations)
		a.w(0x4ead,0x002a,0x4ead,0x002a);         // JSR 42(A5) twice: second JT entry (segment 2), loads then runs
		a.w(0x0cad,0x0000,0x0002,0xfff8);a.branch(0x66,"fail"); // CMPI.L #2,-8(A5); BNE fail
		a.w(0x486d,0x0028,0xa9f1);                // PEA 40(A5); _UnloadSeg
		a.w(0x0c6d,0x3f3c,0x002a);a.branch(0x66,"fail"); // the entry reads MOVE.W #seg,-(SP) again
		a.w(0x4ead,0x002a);                       // JSR 42(A5): reloads through the patch
		a.w(0x0cad,0x0000,0x0003,0xfff8);a.branch(0x66,"fail");
		a.w(0x0cad,0x0000,0x0002,0xfff0);a.branch(0x66,"fail"); // the patch ran for both loads
		a.w(0xa9f4);                              // ExitToShell
		a.label("fail");a.w(0x7063,0xa9c9);       // MOVEQ #99,D0; _SysError
		a.label("patch");
		a.w(0x52ad,0xfff0);                       // ADDQ.L #1,-16(A5)
		a.w(0x206d,0xfff4,0x4ed0);                // MOVEA.L -12(A5),A0; JMP (A0): chain with the entry's stack intact
		return a.assemble();
	}

	static byte[] code2(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0008,0x0001);                       // first JT entry offset 8, 1 entry
		a.w(0x52ad,0xfff8,0x4e75);                // ADDQ.L #1,-8(A5); RTS
		return a.assemble();
	}

	static byte[] code0(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.l(64).l(512).l(16).l(32);               // above A5, below A5, JT size, JT offset
		a.w(0x0000,0x3f3c,0x0001,0xa9f0);         // entry 0: segment 1 offset 0
		a.w(0x0000,0x3f3c,0x0002,0xa9f0);         // entry 1: segment 2 offset 0
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"SegmentApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),2,"Sub",ResourceFile68k.RES_PURGEABLE,code2()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(10000);
		if(!process.finished){System.err.println("the application did not finish");System.exit(1);}
		if(process.exitMessage!=null){System.err.println("segment test program failed: "+process.exitMessage);System.exit(1);}
		System.out.println("68K segment loader test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
