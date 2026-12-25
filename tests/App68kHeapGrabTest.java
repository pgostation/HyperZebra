import java.io.File;

/**
 * A program that takes every byte NewHandle gives it can still open windows. Painter 2.0 allocates 57 KB Handles until
 * memFullErr (its own memory manager), frees a few and then opens its palettes; the host makes window pixel buffers in the
 * same heap (a real Mac draws them in screen memory, outside the partition), so GetNewDialog used to stop the program with
 * "out of 68K heap memory". Guest allocations now leave {@link Mac68kApi#hostReserve} free. The window buffers come out of
 * that reserve, not out of what FreeMem promised the program: Painter re-trims its tiles to ~512 KB of FreeMem at every
 * event, and a document window's buffer made after that left its effects "Insufficient Memory". The program counts its
 * Handles (A5-424), gives the last one back, reads FreeMem (A5-428), makes a visible 640x480 window (A5-404) and reads
 * FreeMem again (A5-432). Run with a display.
 */
public class App68kHeapGrabTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                       // segment header
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);         // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);                // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x7e00);                              // MOVEQ #0,D7
		a.label("grab");
		a.w(0x203c,0x0000,0xe120,0xa122);         // MOVE.L #$E120,D0; _NewHandle
		a.w(0x4a40);                              // TST.W D0
		a.branch(0x66,"full");                    // BNE full
		a.w(0x5287,0x2448);                       // ADDQ.L #1,D7; MOVEA.L A0,A2 (the last Handle)
		a.branch(0x60,"grab");
		a.label("full");
		a.w(0x2b47,0xfe58);                       // MOVE.L D7,-424(A5)
		a.w(0x204a,0xa023);                       // MOVEA.L A2,A0; _DisposeHandle: 57 KB free again
		a.w(0xa01c,0x2b40,0xfe54);                // _FreeMem; MOVE.L D0,-428(A5)
		a.w(0x598f,0x42a7);a.peaPc("b1");a.peaPc("t1");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(nil, bounds, title, visible, noGrowDocProc, front, no close box, 0)
		a.w(0x2b5f,0xfe6c);                       // MOVE.L (SP)+,-404(A5)
		a.w(0xa01c,0x2b40,0xfe50);                // _FreeMem; MOVE.L D0,-432(A5)
		a.w(0x7001,0x2b40,0xfe5c);                // MOVEQ #1,D0; MOVE.L D0,-420(A5): done
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);
		a.branch(0x60,"loop");
		a.label("b1");a.w(40,0,520,640);
		a.label("t1");a.pstr("Canvas");
		return a.assemble();
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"HeapGrabApp")),null);
		boolean done=App68kSmokeTest.waitForLong(process,-420,20000);int a5=process.a5;
		if(!done)throw new AssertionError("the program did not finish: "+process.exitMessage);
		int handles=process.memory.readLong(a5-424),free=process.memory.readLong(a5-428),window=process.memory.readLong(a5-404),after=process.memory.readLong(a5-432);
		System.out.println(handles+" Handles of 57 KB, FreeMem then "+free+", window $"+Integer.toHexString(window)+", FreeMem after it "+after);
		if(handles<100)throw new AssertionError("the program should get most of the heap");
		if(free<0xe120||free>2*0xe120)throw new AssertionError("FreeMem should report about the one Handle given back");
		if(window==0)throw new AssertionError("NewWindow failed");
		if(after<free-8192)throw new AssertionError("the window's pixel buffer took the program's free memory ("+free+" -> "+after+")");
		System.out.println("68K heap grab test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
