import java.io.File;

/**
 * A titled window created with an empty rect at 0,0 (AQUAZONE 1.5's "New Window") shows nothing on a real Mac: its port is
 * empty and its title bar lies above the top of the screen. Its native frame stays hidden (it stood at the screen's corner with
 * its own close button and took the keyboard), while an ordinary window beside it shows; moved down and sized by the program,
 * the window comes into sight. Run with a display.
 */
public class App68kOutOfSightWindowTest {
	static final int EMPTY=-164,DOC=-172,DONE=-0x142;
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("empty");a.peaPc("emptyTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(visible, documentProc, behind -1, goAway, refCon 0)
		a.w(0x2b5f,EMPTY&0xffff);             // MOVE.L (SP)+,EMPTY(A5)
		a.w(0x598f,0x42a7);a.peaPc("doc");a.peaPc("docTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc)
		a.w(0x2b5f,DOC&0xffff);               // MOVE.L (SP)+,DOC(A5)
		a.w(0x42a7,0xa975,0x2e1f,0x0687,0x0000,0x00b4); // D7 = TickCount + 180
		a.label("wait");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x0002,0x42a7,0xa860,0x4a5f); // WaitNextEvent(everyEvent,&event,2,nil)
		a.w(0x42a7,0xa975,0x201f,0xb087);     // CMP.L D7,TickCount
		a.branch(0x6d,"wait");                // BLT wait
		a.w(0x2f2d,EMPTY&0xffff,0x3f3c,100,0x3f3c,150,0x4267,0xa91b);   // MoveWindow(empty, 100, 150, FALSE)
		a.w(0x2f2d,EMPTY&0xffff,0x3f3c,200,0x3f3c,100,0x3f3c,0x0100,0xa91d); // SizeWindow(empty, 200, 100, TRUE)
		a.w(0x3b7c,0x1234,DONE&0xffff);       // MOVE.W #$1234,DONE(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f);
		a.branch(0x60,"loop");
		a.label("empty");a.w(0,0,0,0);
		a.label("emptyTitle");a.pstr("New Window");
		a.label("doc");a.w(100,300,200,500);
		a.label("docTitle");a.pstr("Doc");
		return a.assemble();
	}

	static boolean shown(MacAppHost host,int record) throws Exception {
		final MacAppHost.HostWindow hw=host.window(record);final boolean[] r=new boolean[1];
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){r[0]=hw!=null&&hw.window!=null&&hw.window.isVisible();}});
		return r[0];
	}

	public static void main(String[] args) throws Exception {
		Class.forName("PCARD");MacAppHost.virtualScreen=null;MacAppHost.screenScale=DisplayZoom.ONE;
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"OutOfSightApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<2))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<2)throw new AssertionError("the application did not open its windows: "+process.exitMessage);
		Thread.sleep(700);
		MacAppHost host=MacAppHost.of(process.toolbox);int a5=process.a5;
		int empty=process.memory.readLong(a5+EMPTY),doc=process.memory.readLong(a5+DOC);
		boolean emptyShown=shown(host,empty),docShown=shown(host,doc);
		System.out.println("before: empty window shown natively "+emptyShown+", ordinary window "+docShown);
		if(!docShown)throw new AssertionError("the ordinary window should be on screen");
		if(emptyShown)throw new AssertionError("a titled window with an empty rect at 0,0 shows nothing on a Mac; its native frame should stay hidden");
		deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&process.memory.readWord(a5+DONE)!=0x1234)Thread.sleep(50);
		if(process.memory.readWord(a5+DONE)!=0x1234)throw new AssertionError("the program did not move and size the window: "+process.exitMessage);
		Thread.sleep(800);
		emptyShown=shown(host,empty);
		System.out.println("after MoveWindow/SizeWindow: empty window shown natively "+emptyShown);
		if(!emptyShown)throw new AssertionError("moved onto the screen and sized, the window should show");
		process.kill();Thread.sleep(300);
		System.out.println("68K out-of-sight window test passed.");
		System.exit(0);
	}
}
