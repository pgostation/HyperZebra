import java.io.File;

/**
 * Where a hosted program's menu bar goes on platforms without a screen menu bar (Windows, Linux: the bar sits inside a frame).
 * The document window carries it, a modal dialog over it does not (every alert and Standard File dialog showed the program's
 * menus), and a plainDBox left as the program's only window (a game) keeps it. On macOS the test runs as Windows (os.name).
 * Run with a display.
 */
public class App68kDialogMenuBarTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(1,"File")
		a.w(0x2b5f,0xff50);                   // MOVE.L (SP)+,-176(A5)
		a.w(0x2f2d,0xff50);a.peaPc("items");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff50,0x4267,0xa935);     // InsertMenu(menu,0)
		a.w(0xa937);                          // DrawMenuBar
		a.w(0x598f,0x42a7);a.peaPc("docBounds");a.peaPc("docTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(visible, documentProc, goAway)
		a.w(0x2b5f,0xff54);                   // document -> -172(A5)
		a.w(0x598f,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa97c); // GetNewDialog(128,nil,-1): dBoxProc
		a.w(0x2b5f,0xff5c);                   // dialog -> -164(A5)
		a.label("modal");
		a.w(0x42a7,0x486d,0xff58,0xa991);      // ModalDialog(nil,&item)
		a.w(0x302d,0xff58,0x0c40,0x0001);a.branch(0x66,"modal"); // until item 1 (OK)
		a.w(0x2f2d,0xff5c,0xa983);             // DisposeDialog
		a.w(0x2f2d,0xff54,0xa916);             // HideWindow(document)
		a.w(0x598f,0x42a7);a.peaPc("gameBounds");a.peaPc("gameTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, plainDBox, no goAway)
		a.w(0x2b5f,0xff5c);                   // game window -> -164(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x302d,0xff60,0x0c40,0x0006);a.branch(0x66,"loop"); // not an update: ignored
		a.w(0x2f2d,0xff62,0xa922);            // BeginUpdate(event.message)
		a.w(0x2f2d,0xff62,0xa923);            // EndUpdate
		a.branch(0x60,"loop");
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("Quit/Q");
		a.label("docBounds");a.w(60,60,260,360);
		a.label("docTitle");a.pstr("Document");
		a.label("gameBounds");a.w(80,80,280,380);
		a.label("gameTitle");a.pstr("");
		return a.assemble();
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"),128,null,0,App68kDialogTest.dlog()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),128,null,0,App68kDialogTest.ditl()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("PICT"),128,null,0,App68kDialogTest.pict()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	/** Menus in the host bar of a program window (0: none, or no bar), read on the EDT. */
	static int menus(MacApp68k p,int record) throws Exception {
		final MacAppHost.HostWindow hw=MacAppHost.of(p).window(record);final int[] n={-1};
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){
			javax.swing.JMenuBar bar=hw.frame!=null?hw.frame.getJMenuBar():hw.dialog!=null?hw.dialog.getJMenuBar():null;
			n[0]=bar==null?0:bar.getMenuCount();}});
		return n[0];
	}
	static WindowManager68k.Window waitForWindow(MacApp68k p,int procId,int notRecord) throws Exception {
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline){
			synchronized(p.toolbox.windows){for(WindowManager68k.Window w:p.toolbox.windows.order)if(w.procId==procId&&w.record!=notRecord&&w.visible)return w;}
			Thread.sleep(50);
		}
		throw new AssertionError("no visible window of procId "+procId+": "+p.exitMessage);
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);} // the AWT threads would keep a failed run alive
		System.exit(0);
	}
	static void run() throws Exception {
		if(GMenu.isMacOSX())System.setProperty("os.name","Windows 10"); // the in-window menu bar of Windows and Linux
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		MacApp68k p=App68kCloseBoxTest.launch(buildApplication(new File(dir,"DialogMenuBarApp")));
		WindowManager68k.Window doc=waitForWindow(p,0,0),dialog=waitForWindow(p,1,0);
		Thread.sleep(800);
		int docMenus=menus(p,doc.record),dialogMenus=menus(p,dialog.record);
		System.out.println("document window menus="+docMenus+", modal dialog menus="+dialogMenus);
		if(docMenus==0)throw new AssertionError("the document window lost the menu bar");
		if(dialogMenus!=0)throw new AssertionError("the modal dialog carries the menu bar");

		// OK: the dialog goes, the document window is hidden and a plainDBox is the program's only window (a game's)
		p.toolbox.events.postMouse(true,dialog.left+230,dialog.top+130,0,System.currentTimeMillis());Thread.sleep(80);
		p.toolbox.events.postMouse(false,dialog.left+230,dialog.top+130,0x80,System.currentTimeMillis());
		WindowManager68k.Window game=waitForWindow(p,2,dialog.record);
		Thread.sleep(800);
		int gameMenus=menus(p,game.record);
		System.out.println("plainDBox as the only window menus="+gameMenus);
		if(gameMenus==0)throw new AssertionError("a plainDBox as the program's only window has no menu bar");
		System.out.println("68K dialog menu bar test passed.");
	}
}
