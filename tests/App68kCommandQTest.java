import java.io.File;

/**
 * Cmd-Q with a hosted program's window in front quits that program, not HyperZebra: macOS hands the keystroke to
 * the application menu's "Quit HyperZebra", whose handler passes it on to the program owning the active window
 * (MacApp68k.forwardCommandQ) while the Command key is down. "Quit HyperZebra" chosen with the mouse (no key
 * down) and windows of HyperZebra itself keep quitting HyperZebra. Run with a display.
 */
public class App68kCommandQTest {
	/** A File menu with Quit/Q; menu clicks go through MenuSelect, Cmd-keys through MenuKey (the way every program does). */
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(1,"File")
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54);a.peaPc("items");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff54,0x4267,0xa935);     // InsertMenu(menu,0)
		a.w(0xa937);                          // DrawMenuBar
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(visible, documentProc, goAway=true)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x302d,0xff60);                   // MOVE.W event.what,D0
		a.w(0x0c40,0x0006);a.branch(0x67,"update");
		a.w(0x0c40,0x0001);a.branch(0x67,"mouse");
		a.w(0x0c40,0x0003);a.branch(0x67,"key");
		a.branch(0x60,"loop");
		a.label("update");
		a.w(0x2f2d,0xff5c,0xa922);            // BeginUpdate
		a.w(0x2f2d,0xff5c,0xa923);            // EndUpdate
		a.branch(0x60,"loop");
		a.label("mouse");
		a.w(0x558f,0x2f2d,0xff6a,0x486d,0xff58,0xa92c); // FindWindow(where,&which)
		a.w(0x301f);                          // MOVE.W (SP)+,D0
		a.w(0x0c40,0x0001);a.branch(0x67,"menu");
		a.branch(0x60,"loop");
		a.label("menu");
		a.w(0x598f,0x2f2d,0xff6a,0xa93d);     // MenuSelect(where)
		a.branch(0x60,"chosen");
		a.label("key");
		a.w(0x302d,0xff6e,0x0240,0x0100);     // MOVE.W event.modifiers,D0; ANDI.W #cmdKey,D0
		a.branch(0x67,"loop");                // plain keys: ignored
		a.w(0x598f,0x3f2d,0xff64,0xa93e);     // MenuKey(low word of event.message: the character)
		a.label("chosen");
		a.w(0x201f,0x0280,0x0000,0xffff);     // MOVE.L (SP)+,D0; ANDI.L #$FFFF,D0
		a.w(0x0c40,0x0002);a.branch(0x67,"quit");
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);                          // ExitToShell
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("New/N;Quit/Q");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("CommandQ");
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
		MacApp68k process=App68kCloseBoxTest.launch(buildApplication(new File(dir,"CommandQApp")));
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		java.awt.Window hostWindow=MacAppHost.of(process).window(w.record).window;
		if(hostWindow==null)throw new AssertionError("the program's window has no host window");

		// A window that is not the program's (HyperZebra's own): the quit goes ahead.
		javax.swing.JFrame other=new javax.swing.JFrame("HyperZebra");
		if(MacApp68k.applicationOwning(other)!=null)throw new AssertionError("a foreign window was attributed to the program");
		MacAppHost.of(process).setKeyState(55,true);
		if(MacAppHost.forwardCommandQ(other))throw new AssertionError("Cmd-Q on a foreign window was handed to the program");
		if(MacAppHost.forwardCommandQ(null))throw new AssertionError("Cmd-Q with no active window was handed to the program");
		other.dispose();

		// The program's window without the Command key down ("Quit HyperZebra" chosen with the mouse): the quit goes ahead.
		if(MacApp68k.applicationOwning(hostWindow)!=process)throw new AssertionError("the host window was not attributed to the program");
		MacAppHost.of(process).setKeyState(55,false);
		if(MacAppHost.forwardCommandQ(hostWindow))throw new AssertionError("a mouse-chosen Quit was handed to the program");
		Thread.sleep(300);
		if(process.finished)throw new AssertionError("the program quit although nothing was posted to it");

		// The program's window with the Command key down: the program gets its File > Quit (Cmd-Q) and exits.
		MacAppHost.of(process).setKeyState(55,true);
		if(!MacAppHost.forwardCommandQ(hostWindow))throw new AssertionError("Cmd-Q on the program's window was not handed to it");
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the program did not quit on Cmd-Q: "+process.exitMessage);
		if(MacApp68k.applicationOwning(hostWindow)!=null)throw new AssertionError("a finished program still claims its window");
		// The keystroke also reached the program through its window's key listener, and the program quit on it before the
		// application menu's "Quit HyperZebra" came (ウルティメイト・スペル): that quit request is not HyperZebra's.
		Thread.sleep(1100);
		MacAppHost.of(process).setKeyState(55,true);
		if(MacAppHost.forwardCommandQ(hostWindow))throw new AssertionError("a Quit long after the last Cmd-Q to a program was cancelled");
		MacAppHost.noteCommandQDelivered();
		if(!MacAppHost.forwardCommandQ(hostWindow))throw new AssertionError("the Quit right after a program took Cmd-Q itself quit HyperZebra");
		System.out.println("Cmd-Q on a hosted program's window quit the program ("+process.cpu.instructions+" instructions).");
		System.out.println("68K Cmd-Q test passed.");
		System.exit(0);
	}
}
