import java.io.File;

/**
 * The erase of what another window uncovered (WindowManager68k.expose, done at BeginUpdate) in a window whose buffer also
 * holds its frame - a custom WDEF's window (8-pixel frame, 20-pixel title band): the content-local area must be erased at its
 * place in the buffer, below and right of the frame. VocalWriter's Deck window got white bands in its title bar and over the
 * textured margins above the part its Notes window had covered: the erase went to buffer rows 0.. instead of 20.. (Nov 2 2026).
 * "Back" (WDEF 128, painted red) is brought in front of "Front", which covered its content from local row 101 down; Back
 * answers the update with BeginUpdate/EndUpdate alone. Run with a display.
 */
public class App68kWdefExposeEraseTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("back");a.peaPc("backTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0800,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, procID 128*16, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5): back
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(back)
		a.w(0x2f3c,0x0000,0x00cd,0xa862);     // ForeColor(redColor)
		a.peaPc("all");a.w(0xa8a2);           // PaintRect(0,0,200,300)
		a.w(0x598f,0x42a7);a.peaPc("front");a.peaPc("frontTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5): front
		a.label("phase1");                    // until the test sets -180(A5)
		App68kExposeEraseTest.eventStep(a,"1");
		a.w(0x4a6d,0xff4c);a.branch(0x67,"phase1"); // TST.W -180(A5); BEQ phase1
		a.w(0x2f2d,0xff5c,0xa920);            // BringToFront(back)
		a.label("loop");
		App68kExposeEraseTest.eventStep(a,"2");
		a.branch(0x60,"loop");
		a.label("back");a.w(80,80,280,380);
		a.label("backTitle");a.pstr("Back");
		a.label("front");a.w(200,100,260,360);
		a.label("frontTitle");a.pstr("Front");
		a.label("all");a.w(0,0,200,300);
		return a.assemble();
	}

	/** Back's pixel at content-local (x,y): its buffer starts at the frame, 8 pixels left of the content and 20 above it. */
	static void expect(MacApp68k process,MacAppHost.HostWindow hw,int x,int y,int want,String what) throws Exception {
		int got=App68kPaintWhiteTest.pixel(process,hw,x+8,y+20)&0xffffff;
		if(got!=want)throw new AssertionError(String.format("%s: Back's content pixel at %d,%d is $%06X, expected $%06X",what,x,y,got,want));
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);} // the program's threads would keep the JVM up
	}
	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WdefExposeEraseApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WDEF"),128,null,0,App68kWdefTest.wdef(false)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||App68kPaintWhiteTest.window(process,"Front")==null||!App68kPaintWhiteTest.window(process,"Front").visible))Thread.sleep(50);
		MacAppHost.HostWindow back=process.toolbox==null?null:App68kPaintWhiteTest.window(process,"Back");
		if(back==null||App68kPaintWhiteTest.window(process,"Front")==null)throw new AssertionError("the application did not show its windows: "+process.exitMessage);
		Thread.sleep(1000); // the first updates answered
		if(back.imageDepth!=32)throw new AssertionError("expected 32-bit window buffers, got "+back.imageDepth);
		if(back.imageWidth!=316||back.imageHeight!=228)throw new AssertionError("Back's buffer does not hold its frame: "+back.imageWidth+"x"+back.imageHeight);
		expect(process,back,150,90,0xff0000,"before Back comes to the front");
		int a5=process.memory.readLong(0x904);
		// Front's structure (title band from global row 181) covered Back's content from local row 101, columns 19..281
		process.memory.writeWord(a5-180,1);
		Thread.sleep(1000);
		expect(process,back,150,110,0xffffff,"the top of the part Front covered");
		expect(process,back,150,175,0xffffff,"the bottom of the part Front covered");
		expect(process,back,150,90,0xff0000,"a part above Front's title band");
		expect(process,back,10,150,0xff0000,"a part left of Front");
		System.out.println("68K WDEF expose erase test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
