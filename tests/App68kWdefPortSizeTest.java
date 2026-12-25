import java.io.File;

/**
 * A WDEF that sizes its window itself: the program creates the window with an empty rectangle and the WDEF's wNew makes
 * the portRect 64x40 (Pictoid XCMD's "Picture Window" WDEF 16 sizes its window to its picture that way). Showing the window
 * must keep that size; it used to shrink the portRect back to the 1x1 of the NewWindow rectangle, so Pictoids 2.0's movies
 * played in 1x1 windows. Run with a display.
 */
public class App68kWdefPortSizeTest {
	static byte[] wdef(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4e56,0xfff8);                          // LINK A6,#-8
		a.w(0x206e,0x000e,0x42ae,0x0014);            // A0 = window; result = 0
		a.w(0x302e,0x000c);                          // D0 = message
		a.w(0x0c40,0x0003);a.branch(0x67,"new");     // wNew
		a.w(0x0c40,0x0002);a.branch(0x67,"calc");    // wCalcRgns
		a.w(0x0c40,0x0001);a.branch(0x67,"hit");     // wHit
		a.branch(0x60,"done");
		a.label("new");
		a.w(0x317c,0x0028,0x0014,0x317c,0x0040,0x0016); // portRect.bottom = 40, portRect.right = 64
		a.branch(0x60,"done");
		a.label("calc");
		// the structure = the portRect in global coordinates
		a.w(0x3228,0x0008,0x4441,0x3d41,0xfff8);     // top = -portBits.bounds.top
		a.w(0x3428,0x000a,0x4442,0x3d42,0xfffa);     // left = -portBits.bounds.left
		a.w(0x3028,0x0014,0xd041,0x3d40,0xfffc);     // bottom = top + portRect.bottom
		a.w(0x3028,0x0016,0xd042,0x3d40,0xfffe);     // right = left + portRect.right
		a.w(0x2f28,0x0072,0x486e,0xfff8,0xa8df);     // RectRgn(strucRgn, &rect)
		a.w(0x206e,0x000e,0x2f28,0x0072,0x2f28,0x0076,0xa8dc); // CopyRgn(strucRgn, contRgn)
		a.branch(0x60,"done");
		a.label("hit");
		a.w(0x7001,0x2d40,0x0014);                   // wInContent
		a.label("done");
		a.w(0x4e5e,0x205f,0x4fef,0x000c,0x4ed0);     // UNLK; return popping 12 bytes
		return a.assemble();
	}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0800,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, procID 128*16, behind -1, no goAway)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);     // keep it; SetPort
		a.w(0x3b7c,0x0001,0xfe5e);                   // done flag
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f);
		a.branch(0x60,"loop");
		a.label("bounds");a.w(80,80,80,80);          // an empty rectangle: the WDEF decides the size
		a.label("title");a.pstr("Sized");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WdefPortSizeApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WDEF"),128,null,0,wdef()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		final MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("no window");
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);Thread.sleep(500);
		if(!w.custom)throw new AssertionError("the window is not run by the program's WDEF");
		int pr=w.record+16;
		int bottom=(short)process.memory.readWord(pr+4)-(short)process.memory.readWord(pr),right=(short)process.memory.readWord(pr+6)-(short)process.memory.readWord(pr+2);
		System.out.println("portRect "+right+"x"+bottom+" window "+w.width+"x"+w.height+" frame "+w.frameWidth+"x"+w.frameHeight);
		if(right!=64||bottom!=40)throw new AssertionError("showing the window undid the portRect its WDEF set at wNew: "+right+"x"+bottom);
		if(w.width!=64||w.height!=40||w.frameWidth!=64||w.frameHeight!=40)throw new AssertionError("the window does not have the WDEF's size");
		System.out.println("68K WDEF port size test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
