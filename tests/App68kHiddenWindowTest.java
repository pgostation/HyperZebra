import java.io.File;

/**
 * Drawing into a window that was created invisible and never shown reaches the screen (a real Mac's
 * port for such a window has the screen as its bits and the visRgn OpenPort left there), clipped by
 * whatever visRgn the program sets itself - some game runtimes blit their frames that way over a
 * black full-screen window. Here the hidden window at (100,100) paints a black rectangle, with its
 * visRgn narrowed to the left half, over a visible window at (60,60). Run with a display.
 */
public class App68kHiddenWindowTest {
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
		// hidden plain-box window (100,100)-(150,200), never shown
		a.w(0x598f,0x42a7);a.peaPc("front");a.peaPc("frontTitle");
		a.w(0x3f3c,0x0000,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(invisible, plainDBox)
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54,0xa873);            // SetPort(hidden)
		a.w(0x206d,0xff54,0x2f28,0x0018);a.peaPc("half");a.w(0xa8df); // RectRgn(hidden->visRgn, (0,0,50,50))
		a.peaPc("all");a.w(0xa8a2);           // PaintRect((0,0,50,100)): black, only the left half passes the visRgn
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("back");a.w(60,60,260,360);
		a.label("backTitle");a.pstr("Back");
		a.label("front");a.w(100,100,150,200);
		a.label("frontTitle");a.pstr("Hidden");
		a.label("half");a.w(0,0,50,50);
		a.label("all");a.w(0,0,50,100);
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

	/** RGB of a pixel of the window's own buffer (32-bit ports in the test environment). */
	static int pixel(MacApp68k p,int record,int x,int y) throws Exception {
		return TestPixels.rgb(p,record,x,y);
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"HiddenWindowApp")),null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<2))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<2)throw new AssertionError("the application did not open its windows: "+process.exitMessage);
		Thread.sleep(1000);
		WindowManager68k.Window back=null,hidden=null;
		for(WindowManager68k.Window w:process.toolbox.windows.order){if("Back".equals(w.title))back=w;if("Hidden".equals(w.title))hidden=w;}
		if(back==null||hidden==null)throw new AssertionError("windows not found");
		if(!back.visible||hidden.visible)throw new AssertionError("visibility: back="+back.visible+" hidden="+hidden.visible);
		// hidden window local (10,10) = global (110,110) = backdrop local (50,50): inside the visRgn half -> black
		int inside=pixel(process,back.record,50,50);
		// hidden window local (70,20) = global (170,120) = backdrop local (110,60): outside the visRgn -> untouched white
		int outside=pixel(process,back.record,110,60);
		// backdrop local (30,30) = global (90,90): not under the hidden window at all
		int elsewhere=pixel(process,back.record,30,30);
		System.out.println("backdrop pixels: under hidden window inside visRgn="+Integer.toHexString(inside)+" outside visRgn="+Integer.toHexString(outside)+" elsewhere="+Integer.toHexString(elsewhere));
		if(inside!=0)throw new AssertionError("drawing into the never-shown window did not reach the visible window behind it");
		if(outside!=0xffffff)throw new AssertionError("the hidden window's visRgn was not honoured");
		if(elsewhere!=0xffffff)throw new AssertionError("pixels outside the hidden window were touched");
		System.out.println("68K hidden window test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
