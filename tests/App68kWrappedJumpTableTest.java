import java.io.File;

/**
 * Segment Loader with a jump table wrapped below A5 (MPW Link -wrap): a table that fills the 32K above A5 continues in
 * the application globals, where the program's JSR d16(A5) calls reach entries with negative displacements, and a
 * segment's header lists its first entry with an offset past $8000 (Strata StudioPro 1.1's CODE 66: $8C10). The program
 * writes the unloaded entry into its globals itself (the linker's data initialization does that for a real one), calls
 * it twice, unloads the segment and calls it again.
 */
public class App68kWrappedJumpTableTest {
	/** The entry's place: A5 - $100, i.e. CurJTOffset ($20) + $FEE0 as a 16-bit displacement. */
	static final int ENTRY=-0x100;

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                       // segment header: first JT entry offset 0, 1 entry
		a.w(0x2b7c,0x0000,0x3f3c,ENTRY&0xffff);   // MOVE.L #$00003F3C,-256(A5): [offset 0][MOVE.W #imm,-(SP)
		a.w(0x2b7c,0x0002,0xa9f0,(ENTRY+4)&0xffff); // MOVE.L #$0002A9F0,-252(A5):  #2 ][_LoadSeg]
		a.w(0x42ad,0xfff8);                       // CLR.L -8(A5): calls
		a.w(0x4ead,(ENTRY+2)&0xffff,0x4ead,(ENTRY+2)&0xffff); // JSR -254(A5) twice: loads segment 2, then runs it directly
		a.w(0x0cad,0x0000,0x0002,0xfff8);a.branch(0x66,"fail"); // CMPI.L #2,-8(A5); BNE fail
		a.w(0x0c6d,0x4ef9,(ENTRY+2)&0xffff);a.branch(0x66,"fail"); // the wrapped entry now reads JMP
		a.w(0x0c6d,0x0002,ENTRY&0xffff);a.branch(0x66,"fail");     // after the segment number
		a.w(0x486d,(ENTRY+2)&0xffff,0xa9f1);     // PEA -254(A5); _UnloadSeg
		a.w(0x0c6d,0x3f3c,(ENTRY+2)&0xffff);a.branch(0x66,"fail"); // unloaded again: MOVE.W #seg,-(SP)
		a.w(0x4ead,(ENTRY+2)&0xffff);             // JSR -254(A5): reloads
		a.w(0x0cad,0x0000,0x0003,0xfff8);a.branch(0x66,"fail");
		a.w(0xa9f4);                              // ExitToShell
		a.label("fail");a.w(0x7063,0xa9c9);       // MOVEQ #99,D0; _SysError
		return a.assemble();
	}

	static byte[] code2(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0xfee0,0x0001);                       // first JT entry offset $FEE0: CurJTOffset + it wraps to A5 - $100
		a.w(0x52ad,0xfff8,0x4e75);                // ADDQ.L #1,-8(A5); RTS
		return a.assemble();
	}

	static byte[] code0(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.l(0x8000).l(0x200).l(0x7fe0).l(0x20);  // above A5 (the whole 32K), below A5, JT size, JT offset
		a.w(0x0000,0x3f3c,0x0001,0xa9f0);         // entry 0: segment 1 offset 0 (the rest of the table is zero)
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WrappedJumpTableApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),2,"Wrapped",ResourceFile68k.RES_PURGEABLE,code2()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(10000);
		if(!process.finished){System.err.println("the application did not finish");System.exit(1);}
		if(process.exitMessage!=null){System.err.println("wrapped jump table program failed: "+process.exitMessage);System.exit(1);}
		System.out.println("App68kWrappedJumpTableTest passed");
		System.exit(0);
	}
}
