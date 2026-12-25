import java.io.File;

/**
 * A wide host display must not give a 68K program a screen whose rowBytes exceeds QuickDraw68k.MAX_SCREEN_ROW_BYTES
 * (HyperCard 2.2's dissolve keeps 4*rowBytes in a word) or whose width leaves no room below the word wrap of
 * width*depth (QuickDraw68k.SCREEN_WIDTH_HEADROOM: ClarisWorks 2.1 computes the rowBytes of a window-sized PixMap in
 * 16 bits), and it must not cost the program its colour depth either: the screen it sees stops at 1920 pixels at
 * 32 bits (an even width, as on every real Macintosh: stacks centre their card window with
 * (screen width - window width) / 2, and HyperCard wants an integer). Run with {@code -Dhz68k.screen=2560x1440} (pretends a
 * 2560-pixel display whatever the real one is) and a display for the window. The program calls InitGraf and opens a
 * window; the test then reads what the program would: the main device (depth, rowBytes, bounds), HasDepth,
 * screenBits.bounds below A5, the Window Manager port's portRect and GrayRgn. The second run, at an 8-bit preference,
 * gets the whole width and no 32-bit mode.
 */
public class App68kWideScreenTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, plainDBox, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		// HasDepth(GetMainDevice(), 32, 1, 1) -> -168(A5); HasDepth(GetMainDevice(), 16, 1, 1) -> -170(A5)
		a.w(0x42a7,0xaa2a,0x205f);            // CLR.L -(SP); _GetMainDevice; MOVEA.L (SP)+,A0
		a.w(0x2f08,0x3f3c,0x0020,0x3f3c,0x0001,0x3f3c,0x0001,0x303c,0x0a14,0xaaa2,0x3b5f,0xff58); // MOVE.L A0,-(SP); depth 32; whichFlags 1; flags 1; MOVE.W #$0A14,D0; _PaletteDispatch; MOVE.W (SP)+,-168(A5)
		a.w(0x2f08,0x3f3c,0x0010,0x3f3c,0x0001,0x3f3c,0x0001,0x303c,0x0a14,0xaaa2,0x3b5f,0xff56);
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Wide");
		return a.assemble();
	}

	static MacApp68k launch(File dir,String name) throws Exception {
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		Thread.sleep(800);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		return process;
	}

	/** {depth, rowBytes, device right, screenBits right, WMgrPort portRect right, GrayRgn right, HasDepth 32, HasDepth 16, window left} of a running program. */
	static int[] observe(MacApp68k process) throws Exception {
		int[] frame=process.api.quickDraw().mainDeviceFrame();M68kMemory m=process.memory;
		int qdGlobals=process.a5-4,screenBitsRight=(short)m.readWord(qdGlobals-116+6);
		int wmgrPort=m.readLong(0x9de),portRectRight=(short)m.readWord(wmgrPort+22);
		int grayRgn=m.readLong(0x9ee),grayRight=(short)m.readWord(m.readLong(grayRgn)+8);
		int has32=(short)m.readWord(process.a5-168),has16=(short)m.readWord(process.a5-170);
		return new int[]{frame[2],frame[1],frame[5],screenBitsRight,portRectRight,grayRight,has32,has16,process.toolbox.windows.order.get(0).left};
	}

	public static void main(String[] args) throws Exception {
		java.awt.Rectangle host=MacAppHost.screenBounds();
		if(host.width!=2560)throw new AssertionError("run with -Dhz68k.screen=2560x1440 (host width "+host.width+")");
		System.setProperty("hz68k.autodepth","false"); // the test program uses Color QuickDraw without Gestalt, which MacApp68k would take for a pre-32-Bit QuickDraw program and give a 256-colour screen
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();

		QuickDraw68k.screenDepth=32;
		MacApp68k p=launch(dir,"WideScreenApp32");int[] o=observe(p);
		System.out.println("32-bit preference: depth "+o[0]+" rowBytes "+o[1]+" device right "+o[2]+" screenBits right "+o[3]+" WMgrPort right "+o[4]+" GrayRgn right "+o[5]+" HasDepth(32) "+o[6]+" HasDepth(16) "+o[7]);
		if(o[0]!=32)throw new AssertionError("the screen lost its 32-bit depth on a wide display");
		if(o[1]>QuickDraw68k.MAX_SCREEN_ROW_BYTES)throw new AssertionError("rowBytes "+o[1]+" exceeds "+QuickDraw68k.MAX_SCREEN_ROW_BYTES);
		if(o[1]*4>0x7fff)throw new AssertionError("4*rowBytes does not fit a signed word");
		if(o[2]*32+QuickDraw68k.SCREEN_WIDTH_HEADROOM*32>0x10000)throw new AssertionError("width*depth leaves no headroom below the word wrap: "+o[2]);
		if(o[2]!=1920||o[3]!=1920||o[4]!=1920||o[5]!=1920)throw new AssertionError("the device, screenBits, WMgrPort and GrayRgn must all end at 1920 (even)");
		if(o[6]!=0x85||o[7]!=0x84)throw new AssertionError("HasDepth must still offer 32 and 16 bits (modes $85, $84) on the narrowed screen");
		p.kill();Thread.sleep(300);

		QuickDraw68k.screenDepth=8;
		p=launch(dir,"WideScreenApp8");o=observe(p);
		System.out.println("8-bit preference: depth "+o[0]+" rowBytes "+o[1]+" device right "+o[2]+" screenBits right "+o[3]+" HasDepth(32) "+o[6]+" HasDepth(16) "+o[7]);
		if(o[0]!=8||o[1]!=2560||o[2]!=2560||o[3]!=2560)throw new AssertionError("an 8-bit screen may use the whole 2560-pixel width");
		if(o[6]!=0)throw new AssertionError("HasDepth(32) must answer 0 when 32-bit rows would overflow");
		if(o[7]!=0x84)throw new AssertionError("HasDepth(16) must answer its mode $84 (5120 bytes a row)");
		p.kill();Thread.sleep(300);
		System.out.println("68K wide screen test passed.");
		System.exit(0);
	}
}
