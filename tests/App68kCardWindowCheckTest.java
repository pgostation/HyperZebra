import java.io.File;

/**
 * HyperCard 2.0-2.2 (and their stand-alone stacks, Myst Preview) check on every pass of the main event loop that the card
 * window's portBits.baseAddr is screenBits.baseAddr, and stop with "Unexpected error 123453" otherwise: on a real Mac a NewWindow
 * port's portBits is the screen BitMap. The program carries that check's instruction sequence (MacApp68k.checksCardWindowOnScreen),
 * so its classic window shows the screen BitMap while its own code runs; it counts the loop passes at A5-420 and the failed
 * checks at A5-424. A rectangle painted into the window still lands in the window's own buffer. Run with a display.
 */
public class App68kCardWindowCheckTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                       // segment header
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);         // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);                // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x42ad,0xfe5c,0x42ad,0xfe58);         // CLR.L -420(A5); CLR.L -424(A5): the counters
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(nil, bounds, title, visible, noGrowDocProc, front, no close box, 0)
		a.w(0x2b5f,0xfe6c);                       // MOVE.L (SP)+,-404(A5)
		a.w(0x246d,0xfe6c);                       // MOVEA.L -404(A5),A2
		a.w(0x2f0a,0xa873);                       // SetPort(window)
		a.peaPc("mark");a.w(0xa8a2);             // PaintRect((100,100,110,110))
		a.label("loop");
		a.w(0x526d,0xfe5c);                       // ADDQ.W #1,-420(A5): passes
		a.w(0x2f2a,0x0002);                       // MOVE.L portBits.baseAddr(A2),-(SP)
		a.w(0x2f2d,0xff82);                       // MOVE.L -126(A5),-(SP): screenBits.baseAddr
		a.w(0x201f,0xb09f,0x670a);                // MOVE.L (SP)+,D0; CMP.L (SP)+,D0; BEQ.S *+12
		a.w(0x2f3c,0x0001,0xe23d);                // MOVE.L #123453,-(SP) (HyperCard 2.2 calls its error alert with it)
		a.w(0x526d,0xfe58);                       // ADDQ.W #1,-424(A5): failed checks
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                              // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Card");
		a.label("mark");a.w(100,100,110,110);
		return a.assemble();
	}

	/** The window is open and the event loop has made a few passes (the window pointer at A5-404 is set before the first). */
	static boolean inLoop(MacApp68k process) throws M68kCpuException {
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())return false;
		int a5=process.cpu.a[5];
		return a5!=0&&process.memory.readLong(a5-404)!=0&&(process.memory.readWord(a5-420)&0xffff)>=5;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"CardWindowCheckApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!inLoop(process))Thread.sleep(50);
		int a5=process.cpu.a[5];
		if(!inLoop(process))throw new AssertionError("the program did not reach its event loop: "+process.exitMessage);
		int passes=process.memory.readWord(a5-420)&0xffff,failed=process.memory.readWord(a5-424)&0xffff;
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		int corner=TestPixels.rgb(process,w.record,5,5),mark=TestPixels.rgb(process,w.record,105,105);
		System.out.println("passes "+passes+", failed checks "+failed+", window corner="+Integer.toHexString(corner)+" mark="+Integer.toHexString(mark));
		if(!process.checksCardWindowOnScreen())throw new AssertionError("HyperCard 2.2's card window check was not recognised");
		if(failed!=0)throw new AssertionError("the window's portBits.baseAddr is not screenBits.baseAddr (HyperCard 2.2: Unexpected error 123453)");
		if(corner!=0xffffff||!TestPixels.dark(mark))throw new AssertionError("PaintRect did not land in the window's own buffer");
		System.out.println("68K card window check test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
