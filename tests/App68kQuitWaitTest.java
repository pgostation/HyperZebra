import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * HyperZebra's own Quit waits for a program's "Save changes?" however long the user takes (no kill after a few seconds),
 * and the program's Cancel stops the whole quit (QuitSequence, EventManager68k.quitProgress). The program here answers
 * File > Quit with an alert - item 1 "Don't Save" quits, item 2 "Cancel" goes back to its event loop. Run with a display.
 */
public class App68kQuitWaitTest {
	static volatile boolean exited;

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(1,"File")
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54);a.peaPc("items");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff54,0x4267,0xa935);     // InsertMenu(menu,0)
		a.w(0xa937);                          // DrawMenuBar
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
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
		a.branch(0x60,"loop");
		a.label("menu");
		a.w(0x598f,0x2f2d,0xff6a,0xa93d);     // MenuSelect(where)
		a.w(0x201f,0x0280,0x0000,0xffff);     // MOVE.L (SP)+,D0; ANDI.L #$FFFF,D0
		a.w(0x4267,0xa938);                   // HiliteMenu(0)
		a.w(0x0c40,0x0001);a.branch(0x67,"ask");
		a.branch(0x60,"loop");
		a.label("ask");                       // "Save changes?": Alert(128,nil)
		a.w(0x554f,0x3f3c,0x0080,0x42a7,0xa985); // SUBQ.W #2,SP; MOVE.W #128,-(SP); CLR.L -(SP); _Alert
		a.w(0x301f);                          // MOVE.W (SP)+,D0
		a.w(0x0c40,0x0001);a.branch(0x67,"quit"); // item 1 "Don't Save"
		a.branch(0x60,"loop");                // item 2 "Cancel": back to work
		a.label("quit");
		a.w(0xa9f4);                          // ExitToShell
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("Quit/Q");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Unsaved");
		return a.assemble();
	}
	static byte[] ditl(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();App68kDialogTest.word(o,2);
		App68kDialogTest.item(o,70,20,90,120,4,"Don't Save".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		App68kDialogTest.item(o,70,140,90,240,4,"Cancel".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		App68kDialogTest.item(o,10,20,50,240,8,"Save changes?".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		return o.toByteArray();
	}
	static byte[] alrt(){ByteArrayOutputStream o=new ByteArrayOutputStream();App68kDialogTest.word(o,120);App68kDialogTest.word(o,120);App68kDialogTest.word(o,220);App68kDialogTest.word(o,380);App68kDialogTest.word(o,128);App68kDialogTest.word(o,0x5555);return o.toByteArray();}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ALRT"),128,null,0,alrt()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),128,null,0,ditl()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	/** Waits for the alert, then clicks at (h,v) in it. */
	static void clickAlert(MacApp68k p,int h,int v) throws Exception {
		WindowManager68k.Window alert=waitForAlert(p);
		p.toolbox.events.postMouse(true,alert.left+h,alert.top+v,0,System.currentTimeMillis());Thread.sleep(80);
		p.toolbox.events.postMouse(false,alert.left+h,alert.top+v,0x80,System.currentTimeMillis());
	}
	static WindowManager68k.Window waitForAlert(MacApp68k p) throws Exception {
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline){
			if(p.quitProgress()==EventManager68k.QuitProgress.WAITING_FOR_USER){
				Thread.sleep(300);
				WindowManager68k.Window w=p.toolbox.windows.windows.get(p.toolbox.windows.frontWindow());
				if(w!=null&&w.visible)return w;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("the program's alert did not come up: "+p.quitProgress());
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		PCARD.pc=new PCARD();HZ.setIntl(new International("English"));
		QuitSequence.exitAction=()->exited=true;
		MacApp68k p=App68kCloseBoxTest.launch(build(new File(dir,"UnsavedApp")));

		// 1. Quit: the program asks "Save changes?" and the user takes their time - the quit waits, nothing is killed.
		QuitSequence.start(null);
		waitForAlert(p);
		if(!PCARD.exiting)throw new AssertionError("the quit did not start");
		Thread.sleep(7000); // longer than the old 5-second limit
		if(p.finished)throw new AssertionError("the program was ended while it waited for the user");
		if(!QuitSequence.inProgress()||exited)throw new AssertionError("the quit gave up waiting");
		if(p.quitProgress()!=EventManager68k.QuitProgress.WAITING_FOR_USER)throw new AssertionError("not seen as waiting for the user: "+p.quitProgress());
		// The user answers Cancel: the program goes back to work and HyperZebra's quit stops.
		clickAlert(p,190,80);
		long deadline=System.currentTimeMillis()+8000;
		while(QuitSequence.inProgress()&&System.currentTimeMillis()<deadline)Thread.sleep(50);
		if(QuitSequence.inProgress())throw new AssertionError("the program's Cancel did not stop the quit: "+p.quitProgress());
		if(p.finished||exited||PCARD.exiting)throw new AssertionError("HyperZebra quit although the program cancelled");
		System.out.println("Cancel in the program's dialog stopped HyperZebra's quit.");

		// 2. Quit again, answered "Don't Save": the program quits, then HyperZebra ends.
		QuitSequence.start(null);
		clickAlert(p,70,80);
		p.thread.join(5000);
		if(!p.finished)throw new AssertionError("the program did not quit on Don't Save: "+p.exitMessage);
		deadline=System.currentTimeMillis()+5000;
		while(!exited&&System.currentTimeMillis()<deadline)Thread.sleep(50);
		if(!exited)throw new AssertionError("HyperZebra did not end after the program quit");
		System.out.println("Don't Save quit the program and HyperZebra.");
		System.out.println("68K quit wait test passed.");
		System.exit(0);
	}
}
