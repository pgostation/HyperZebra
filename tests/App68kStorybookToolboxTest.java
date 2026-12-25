import java.io.File;

/**
 * The Toolbox behaviour Storybook Weaver 1.0 relies on. It makes its offscreen ports as Tech Note 120 does: OpenCPort, then
 * DisposHandle(portPixMap) and a PixMap of its own - the freed screen PixMap must not stay a screen port's (its next colour
 * window got the block and drew through the screen into itself without end). Its Help window handles a mouse-up in a button
 * like a mouse-down, which only works because TrackControl takes the mouse-up that ends the tracking out of the queue.
 */
public class App68kStorybookToolboxTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// port = NewPtrClear(108) -> -150(A5); OpenCPort(port)
		a.w(0x203c,0x0000,0x006c,0xa31e,0x2b48,0xff6a,0x2f08,0xaa00);
		// h = port->portPixMap; its data pointer -> -154(A5); DisposHandle(h); port->portPixMap = NewPixMap()
		a.w(0x206d,0xff6a,0x2068,0x0002,0x2b50,0xff66,0xa023);
		a.w(0x42a7,0xaa03,0x201f,0x206d,0xff6a,0x2140,0x0002);
		// NewCWindow(nil, &rect, "Story", true, 0, -1, false, 0) -> -160(A5); SetPort; PaintRect(&small)
		a.w(0x42a7,0x42a7);a.peaPc("rect");a.peaPc("title");a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7,0xaa45,0x2b5f,0xff60);
		a.w(0x2f2d,0xff60,0xa873);
		a.peaPc("small");a.w(0xa8a2);
		// NewControl(window, &ctlRect, "Help", true, 0, 0, 1, pushButProc, 0) -> -164(A5)
		a.w(0x42a7,0x2f2d,0xff60);a.peaPc("ctlrect");a.peaPc("help");a.w(0x3f3c,0x0100,0x4267,0x4267,0x3f3c,0x0001,0x4267,0x42a7,0xa954,0x2b5f,0xff5c);
		a.w(0x3b7c,0x0001,0xff2e);                                       // ready -> -210(A5)
		a.label("loop");
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xff4c,0x2f3c,0x0000,0x0001,0x42a7,0xa860,0x301f);a.branch(0x67,"loop"); // WaitNextEvent -> -180(A5)
		a.w(0x302d,0xff4c,0x0c40,0x0002);a.branch(0x66,"notUp");a.w(0x526d,0xff36);a.branch(0x60,"loop"); // mouse-ups -> -202(A5)
		a.label("notUp");a.w(0x0c40,0x0001);a.branch(0x66,"loop");
		a.w(0x486d,0xff56,0xa871);                                        // GlobalToLocal(&where)
		a.w(0x4267,0x2f2d,0xff56,0x2f2d,0xff60,0x486d,0xff42,0xa96c,0x301f);a.branch(0x67,"loop"); // FindControl
		a.w(0x4267,0x2f2d,0xff5c,0x2f2d,0xff56,0x42a7,0xa968,0x301f);a.branch(0x67,"loop");        // TrackControl(ctl, where, nil)
		a.w(0x526d,0xff38);a.branch(0x60,"loop");                          // presses -> -200(A5)
		a.label("rect");a.w(60,60,260,300);
		a.label("small");a.w(10,10,30,30);
		a.label("ctlrect");a.w(100,80,120,160);
		a.label("title");a.pstr("Story");
		a.label("help");a.pstr("Help");
		return a.assemble();
	}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.write();return file;
	}

	@SuppressWarnings("unchecked")
	static java.util.Set<Integer> screenBitmaps(MacApp68k p) throws Exception {
		java.lang.reflect.Field f=QuickDraw68k.class.getDeclaredField("screenBitmaps");f.setAccessible(true);
		return (java.util.Set<Integer>)f.get(p.toolbox.api.quickDraw());
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(new File(System.getProperty("java.io.tmpdir"),"hz68k-test"),"Storybook");dir.mkdirs();
		File app=build(new File(dir,"StorybookApp"));
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+15000;int a5=0;
		while(System.currentTimeMillis()<deadline&&!p.finished){
			if(p.toolbox!=null){a5=p.toolbox.memory.readLong(0x904);if(a5!=0&&p.toolbox.memory.readWord(a5-210)==1)break;}
			Thread.sleep(50);}
		if(p.finished)throw new AssertionError("exited early (drawing into the new window): "+p.exitMessage);
		if(a5==0||p.toolbox.memory.readWord(a5-210)!=1)throw new AssertionError("the window and its button never came up");
		int freed=p.toolbox.memory.readLong(a5-154),window=p.toolbox.memory.readLong(a5-160);
		int windowMap=p.toolbox.memory.readLong(p.toolbox.memory.readLong(window+2));
		java.util.Set<Integer> screens=screenBitmaps(p);
		if(screens.contains(freed))throw new AssertionError(String.format("the disposed PixMap $%X is still a screen port's",freed));
		if(screens.contains(windowMap))throw new AssertionError(String.format("the window's own PixMap $%X is taken for the screen",windowMap));
		Thread.sleep(500);
		// one click on the button: TrackControl reports it, and the program sees no mouse-up after it
		WindowManager68k.Window w=p.toolbox.windows.order.get(0);
		int x=w.left+120,y=w.top+110;
		MacAppHost.of(p).simulateMouse(x,y,true);Thread.sleep(300);
		MacAppHost.of(p).simulateMouse(x,y,false);Thread.sleep(1000);
		int presses=p.toolbox.memory.readWord(a5-200),ups=p.toolbox.memory.readWord(a5-202);
		if(presses!=1)throw new AssertionError("TrackControl results: "+presses);
		if(ups!=0)throw new AssertionError("the program got "+ups+" mouse-up(s) after TrackControl");
		System.out.println("68K Storybook Weaver Toolbox test passed.");
		System.exit(0);
	}
}
