import java.io.File;

/**
 * CopyBits through a copy of a never-shown window's portBits (a record the program made itself, not &thePort->portBits) is
 * clipped by the port as drawing through it is, and a hidden window's visRgn is empty: nothing shows, neither on the screen nor
 * in the window later (measured with tools/vmtest on System 7.5.3 and Mac OS 9.0, Dec 24 2026). VISE's list definition copies the
 * installer dialog's portBits and CopyBits its check boxes through the copy before the dialog is shown: kept in the window's
 * buffer they showed between the list's rows once it came up, and drawn on the screen they stayed on the desktop. Here a hidden
 * colour window at (100,100) gets a black 16x16 square through such a copy and is then shown: it and the visible window behind it
 * must both be white there. Then the program gives the hidden port a visRgn of its own, as some game runtimes do, and draws
 * again before the window is shown: that does reach the screen. Run with a display.
 */
public class App68kHiddenWindowCopyTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		// visible backdrop window (60,60)-(260,360)
		a.w(0x598f,0x42a7);a.peaPc("back");a.peaPc("backTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1, goAway false, refCon 0)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		// hidden colour plain-box window (100,100)-(150,200), not shown yet
		a.w(0x598f,0x42a7);a.peaPc("front");a.peaPc("frontTitle");
		a.w(0x3f3c,0x0000,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xaa45); // NewCWindow(invisible, plainDBox)
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54,0xa873);            // SetPort(hidden)
		// its portBits (14 bytes at offset 2: PixMap Handle, portVersion, grafVars) copied to -240(A5)
		a.w(0x206d,0xff54);                   // MOVEA.L -172(A5),A0
		a.w(0x41e8,0x0002);                   // LEA 2(A0),A0
		a.w(0x43ed,0xff10);                   // LEA -240(A5),A1
		a.w(0x22d8,0x22d8,0x22d8,0x32d8);     // MOVE.L (A0)+,(A1)+ (3x); MOVE.W (A0)+,(A1)+
		// a black 16x16 BitMap at -260(A5)
		a.leaPc("bits",0);                    // LEA bits(PC),A0
		a.w(0x2b48,0xfefc);                   // MOVE.L A0,-260(A5): baseAddr
		a.w(0x3b7c,0x0002,0xff00);            // MOVE.W #2,-256(A5): rowBytes
		a.w(0x42ad,0xff02);                   // CLR.L -254(A5): bounds top, left
		a.w(0x2b7c,0x0010,0x0010,0xff06);     // MOVE.L #$00100010,-250(A5): bounds bottom, right
		// CopyBits(bitmap, copy of the hidden window's portBits, (0,0,16,16), (10,10,26,26), srcCopy, nil)
		a.w(0x486d,0xfefc,0x486d,0xff10);a.peaPc("rect");a.peaPc("target");
		a.w(0x4267,0x42a7,0xa8ec);            // CLR.W -(SP); CLR.L -(SP); _CopyBits
		// the same at (40,10) with a visRgn of the program's own
		a.w(0x206d,0xff54,0x2f28,0x0018);a.peaPc("wide");a.w(0xa8df); // MOVEA.L -172(A5),A0; RectRgn(24(A0): visRgn, wide)
		a.w(0x486d,0xfefc,0x486d,0xff10);a.peaPc("rect");a.peaPc("second");
		a.w(0x4267,0x42a7,0xa8ec);            // _CopyBits
		a.w(0x2f2d,0xff54,0xa915);            // ShowWindow(hidden)
		a.w(0x7001,0x2b40,0xfe5c);            // MOVEQ #1,D0; MOVE.L D0,-420(A5): done
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("back");a.w(60,60,260,360);
		a.label("backTitle");a.pstr("Back");
		a.label("front");a.w(100,100,150,200);
		a.label("frontTitle");a.pstr("Hidden");
		a.label("rect");a.w(0,0,16,16);
		a.label("target");a.w(10,10,26,26);
		a.label("second");a.w(10,40,26,56);
		a.label("wide");a.w(0,0,50,100);
		a.label("bits");for(int i=0;i<16;i++)a.w(0xffff);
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
		MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"HiddenWindowCopyApp")),null);
		if(!App68kSmokeTest.waitForLong(process,-420,20000))throw new AssertionError("the program did not finish: "+process.exitMessage);
		Thread.sleep(1000);
		WindowManager68k.Window back=null,hidden=null;
		for(WindowManager68k.Window w:process.toolbox.windows.order){if("Back".equals(w.title))back=w;if("Hidden".equals(w.title))hidden=w;}
		if(back==null||hidden==null)throw new AssertionError("windows not found");
		int own=TestPixels.rgb(process,hidden.record,15,15);
		// hidden window local (15,15) = global (115,115) = backdrop local (55,55)
		int under=TestPixels.rgb(process,back.record,55,55),second=TestPixels.rgb(process,back.record,85,55);
		System.out.println("hidden window pixel after ShowWindow="+Integer.toHexString(own)+", backdrop under it="+Integer.toHexString(under)+", with a visRgn of its own="+Integer.toHexString(second));
		if(own!=0xffffff)throw new AssertionError("the copy drew into the never-shown window's buffer");
		if(under!=0xffffff)throw new AssertionError("the copy was drawn on the screen although the hidden window's visRgn is empty");
		if(second!=0)throw new AssertionError("with a visRgn of its own the hidden window did not draw on the screen");
		System.out.println("68K hidden window portBits copy test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
