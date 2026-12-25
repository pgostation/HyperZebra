import java.io.File;

/**
 * The host window's close button on a program that never answers inGoAway (its window has no close
 * box): the window must still go away, the program keeps running while it has a menu bar (closing the
 * stand-in then quits it through its Quit item), and is terminated when nothing is left to reach it.
 * Run with a display.
 */
public class App68kCloseBoxTest {
	static byte[] code1(boolean menuBar){return code1(menuBar,false);}
	/** {@code dialogInFront}: a dialog (DLOG 128) opened in front of the window, as a "save changes?" alert or a modal dialog run
	 *  by the program's own loop would be. */
	static byte[] code1(boolean menuBar,boolean dialogInFront){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		if(menuBar){
			a.w(0x598f,0x3f3c,0x0001);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(1,"File")
			a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
			a.w(0x2f2d,0xff54);a.peaPc("items");a.w(0xa933); // AppendMenu
			a.w(0x2f2d,0xff54,0x4267,0xa935);     // InsertMenu(menu,0)
			a.w(0xa937);                          // DrawMenuBar
		}
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, goAway=false)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		if(dialogInFront)a.w(0x42a7,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa97c,0x588f); // GetNewDialog(128,nil,-1), result dropped
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x302d,0xff60);                   // MOVE.W event.what,D0
		a.w(0x0c40,0x0006);a.branch(0x67,"update");
		a.w(0x0c40,0x0001);a.branch(0x67,"mouse");
		a.branch(0x60,"loop");
		a.label("update");
		a.w(0x2f2d,0xff5c,0xa922);            // BeginUpdate
		a.w(0x2f2d,0xff5c,0xa923);            // EndUpdate
		a.branch(0x60,"loop");
		a.label("mouse");
		a.w(0x558f,0x2f2d,0xff6a,0x486d,0xff58,0xa92c); // FindWindow(where,&which)
		a.w(0x301f);                          // MOVE.W (SP)+,D0
		a.w(0x0c40,0x0001);a.branch(0x67,"menu");
		a.branch(0x60,"loop");                // inGoAway and everything else: ignored
		a.label("menu");
		a.w(0x598f,0x2f2d,0xff6a,0xa93d);     // MenuSelect(where)
		a.w(0x201f,0x0280,0x0000,0xffff);     // MOVE.L (SP)+,D0; ANDI.L #$FFFF,D0
		a.w(0x0c40,0x0002);a.branch(0x67,"quit");
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);                          // ExitToShell
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("New/N;Quit/Q");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("NoCloseBox");
		return a.assemble();
	}

	static File buildApplication(File file,boolean menuBar) throws Exception {return buildApplication(file,menuBar,false);}
	static File buildApplication(File file,boolean menuBar,boolean dialogInFront) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1(menuBar,dialogInFront)));
		if(dialogInFront){
			// DLOG 128: rect, dBoxProc, visible, no close box, refCon 0, DITL 128, no title; DITL 128: one static text item
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"),128,null,0,new byte[]{0,100,0,100,0,(byte)160,1,(byte)144,0,1,1,0,0,0,0,0,0,0,0,(byte)128,0}));
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),128,null,0,new byte[]{0,0,0,0,0,0,0,10,0,10,0,30,1,(byte)134,8,4,'S','a','v','e'}));
		}
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	static MacApp68k launch(File app) throws Exception {
		MacApp68k process=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		Thread.sleep(800);
		return process;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();

		// With a menu bar: the window is hidden, the program lives on, closing the stand-in quits it via File > Quit.
		MacApp68k process=launch(buildApplication(new File(dir,"NoCloseBoxApp"),true));
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		if(!w.visible||w.goAway)throw new AssertionError("expected a visible window without a close box");
		process.toolbox.events.postGoAway(w.record);
		long deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&process.toolbox.windows.isVisible(w.record))Thread.sleep(50);
		if(process.toolbox.windows.isVisible(w.record))throw new AssertionError("the window stayed visible after its close button");
		Thread.sleep(300);
		if(process.finished)throw new AssertionError("the program was terminated although it has a menu bar");
		process.toolbox.events.postQuit();
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the program did not quit through its Quit menu item: "+process.exitMessage);
		System.out.println("close box on a window without one: hidden, then quit via the menu ("+process.cpu.instructions+" instructions).");

		// Without a menu bar: nothing would be left to reach the program, so the close button terminates it.
		process=launch(buildApplication(new File(dir,"NoCloseBoxNoMenuApp"),false));
		w=process.toolbox.windows.order.get(0);
		process.toolbox.events.postGoAway(w.record);
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the program without a menu bar kept running after its only window was closed: "+process.exitMessage);
		System.out.println("close box on the only window of a menu-less program: terminated.");
		// A dialog in front of the window took the click (it refuses clicks elsewhere): the program did not ignore the close box,
		// and the window stays. SimpleText's unsaved document was hidden while its "save changes?" alert was up, and stayed out of
		// sight after Cancel.
		process=launch(buildApplication(new File(dir,"DialogInFrontApp"),true,true));
		w=null;for(WindowManager68k.Window x:process.toolbox.windows.order)if(x.visible&&(short)process.memory.readWord(x.record+108)!=2)w=x;
		if(w==null||process.toolbox.windows.order.size()<2)throw new AssertionError("expected the window behind a dialog: "+process.toolbox.windows.order.size()+" windows");
		process.toolbox.events.postGoAway(w.record);
		Thread.sleep(2500);
		if(!process.toolbox.windows.isVisible(w.record))throw new AssertionError("the window was hidden behind the dialog that took its close-box click");
		process.toolbox.events.postQuit();process.thread.join(5000);
		System.out.println("close box of a window behind a dialog: the window stays.");
		System.out.println("68K close box test passed.");
		System.exit(0);
	}
}
