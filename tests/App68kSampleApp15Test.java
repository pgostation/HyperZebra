import java.io.File;

/**
 * Behaviours the SampleMac68KApp15 games needed (Oct 25 2026), in one program without a SIZE resource:
 * - it paints the whole screen through an OpenPort port and then shows its windows (Uninvited): that is the screen made ready
 *   for the windows, not a screen saver drawing round them - no saver mode (MacAppHost.saverQuietSerial);
 * - 'WIND' 129 carries the extended positioning $A80A, centred on the parent window (Flappy Mac's play area in its centred
 *   $280A backdrop): it lands at the same offset in 'WIND' 128 that its template bounds give (WindowManager68k.positionTemplate);
 * - the OpenPort port is pointed at the second window with SetPortBits(&window->portBits) and then at a 16x16 BitMap of
 *   its own (Shufflepuck Café): PaintRect must fill that BitMap, not the window (QuickDraw68k PortState.classicPort);
 * - its code reads a Handle's 24-bit block header (move.l Lo3Bytes,D0; subq #8,A0; and.l (A0),D0 - Uninvited's resource
 *   cache): it runs 24-bit with real 8-byte headers, the physical size of NewHandle(10) is 8 + 12 (M68kMemory.blockHeaders24).
 * Run with a display.
 */
public class App68kSampleApp15Test {
	static final int WINDOW1=-230,WINDOW2=-234,HANDLE=-238,PHYSICAL=-242,PORT=-360,BITMAP=-400,BITS=-440; // A5-relative

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x486d,PORT&0xffff,0xa86f);       // PEA PORT(A5); _OpenPort
		a.peaPc("everything");a.w(0xa8a2);   // PaintRect: the whole screen, no window up yet
		a.w(0x42a7,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa9bd,0x2b5f,WINDOW1&0xffff); // GetNewWindow(128,nil,-1)
		a.w(0x42a7,0x3f3c,0x0081,0x42a7,0x2f3c,0xffff,0xffff,0xa9bd,0x2b5f,WINDOW2&0xffff); // GetNewWindow(129,nil,-1)
		a.w(0x486d,PORT&0xffff,0xa873);       // SetPort(PORT)
		a.w(0x206d,WINDOW2&0xffff,0x4868,0x0002,0xa875); // SetPortBits(&window2->portBits)
		a.w(0x41ed,BITS&0xffff,0x2b48,BITMAP&0xffff);     // the BitMap: baseAddr = BITS(A5)
		a.w(0x3b7c,0x0002,(BITMAP+4)&0xffff);              // rowBytes 2
		a.w(0x42ad,(BITMAP+6)&0xffff,0x2b7c,0x0010,0x0010,(BITMAP+10)&0xffff); // bounds (0,0,16,16)
		a.w(0x486d,BITMAP&0xffff,0xa875);     // SetPortBits(&bitmap)
		a.peaPc("cell");a.w(0xa8a2);         // PaintRect((0,0,16,16)): into the BitMap
		a.w(0x700a,0xa122,0x2b48,HANDLE&0xffff); // MOVEQ #10,D0; _NewHandle; MOVE.L A0,HANDLE(A5)
		a.w(0x2050,0x2038,0x031a,0x5148,0xc090,0x2b40,PHYSICAL&0xffff); // MOVEA.L (A0),A0; MOVE.L Lo3Bytes,D0; SUBQ.W #8,A0; AND.L (A0),D0; MOVE.L D0,PHYSICAL(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("everything");a.w(0,0,2000,2000);
		a.label("cell");a.w(0,0,16,16);
		return a.assemble();
	}

	/** A 'WIND' with the extended positioning word after its (empty) title: plainDBox, visible. */
	static byte[] wind(int top,int left,int bottom,int right,int positioning){
		return new byte[]{(byte)(top>>8),(byte)top,(byte)(left>>8),(byte)left,(byte)(bottom>>8),(byte)bottom,(byte)(right>>8),(byte)right,
			0,2,1,0,0,0,0,0,0,0,0,0,(byte)(positioning>>8),(byte)positioning};
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"SampleApp15App");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),128,null,0,wind(0,0,342,512,0x280a)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),129,null,0,wind(30,110,312,402,0xa80a)));
		rf.write(); // no SIZE resource: a program from before MultiFinder
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<2))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<2)throw new AssertionError("the application did not open its windows: "+process.exitMessage);
		Thread.sleep(2000);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(!process.addressing24||!process.memory.blockHeaders24)throw new AssertionError("a program reading 24-bit block headers should run 24-bit with real headers");
		int a5=process.memory.readLong(0x904);
		WindowManager68k.Window w1=process.toolbox.windows.window(process.memory.readLong(a5+WINDOW1)),w2=process.toolbox.windows.window(process.memory.readLong(a5+WINDOW2));
		System.out.println("backdrop at "+w1.left+","+w1.top+", play area at "+w2.left+","+w2.top);
		if(w2.left-w1.left!=110||w2.top-w1.top!=30)throw new AssertionError("$A80A did not centre the window on its parent: offset "+(w2.left-w1.left)+","+(w2.top-w1.top));
		byte[] bits=process.memory.readBytes(a5+BITS,32);int black=0;for(byte b:bits)if(b==(byte)0xff)black++;
		int corner=TestPixels.rgb(process,w2.record,5,5);
		System.out.println("16x16 BitMap bytes painted "+black+"/32, window corner="+Integer.toHexString(corner));
		if(black!=32)throw new AssertionError("SetPortBits(&bitmap) after SetPortBits(&window->portBits) was ignored");
		if(corner!=0xffffff)throw new AssertionError("drawing meant for the BitMap landed in the window");
		int physical=process.memory.readLong(a5+PHYSICAL);
		System.out.println("NewHandle(10) block header: physical size "+physical);
		if(physical!=20)throw new AssertionError("the 24-bit block header should give 8 + 12 bytes, got "+physical);
		if(MacAppHost.of(process).screenSaverMode())throw new AssertionError("the screen painted before the windows came up was taken for a screen saver");
		System.out.println("68K SampleMac68KApp15 test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
