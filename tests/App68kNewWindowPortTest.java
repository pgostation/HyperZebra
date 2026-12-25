import java.io.File;

/**
 * NewWindow leaves the caller's port current, visible window or not (as the ROM and Executor do: OpenPort's port change is undone),
 * and BeginUpdate(window) leaves that window's port current. Alone in the Dark 2 sizes its new GetNewCWindow window to thePort's
 * portRect - the screen-sized Window Manager port - and Dark Castle blits its frames through thePort after making a 1-pixel
 * "modal" NewWindow. Nisus Writer 4.03 draws a window's update without a SetPort of its own - with two documents open, the first
 * one's update wiped the second one. The program reads GetPort, makes two windows (the second invisible), reads GetPort after each,
 * then SetPort(first); BeginUpdate(second) and reads it again. NewDialog and GetNewDialog leave the caller's port current: Apple's ShowList XFCN 1.1 centres its dialog on the port it
 * reads right after NewDialog (HyperCard's card window); with the dialog's own port it went to the top left of the screen. The
 * results are in its globals at A5-400... Run with a display.
 */
public class App68kNewWindowPortTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                       // segment header
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);         // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);                // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x486d,0xfe3c,0xa874);                // GetPort(-452(A5)): the port before any window
		a.w(0x598f,0x42a7);a.peaPc("b1");a.peaPc("t1");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(nil, bounds, title, visible, noGrowDocProc, front, no close box, 0)
		a.w(0x2b5f,0xfe6c);                       // MOVE.L (SP)+,-404(A5): first window
		a.w(0x486d,0xfe70,0xa874);                // GetPort(-400(A5))
		a.w(0x598f,0x42a7);a.peaPc("b2");a.peaPc("t2");
		a.w(0x3f3c,0x0000,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // the second window: invisible
		a.w(0x2b5f,0xfe68);                       // MOVE.L (SP)+,-408(A5)
		a.w(0x486d,0xfe64,0xa874);                // GetPort(-412(A5))
		a.w(0x2f2d,0xfe6c,0xa873);                // SetPort(first)
		a.w(0x2f2d,0xfe68,0xa922);                // BeginUpdate(second)
		a.w(0x486d,0xfe60,0xa874);                // GetPort(-416(A5))
		a.w(0x2f2d,0xfe68,0xa923);                // EndUpdate(second)
		a.w(0x2f2d,0xfe6c,0xa873);                // SetPort(first)
		a.w(0x7002,0xa122,0x2250,0x32bc,0xffff,0x2b48,0xfe54); // items = NewHandle(2) holding an empty item list (count-1 = -1) -> -428(A5)
		a.w(0x598f,0x42a7);a.peaPc("b3");a.peaPc("t3");
		a.w(0x3f3c,0x0000,0x3f3c,0x0001,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0x2f2d,0xfe54,0xa97d); // NewDialog(nil, bounds, title, invisible, dBoxProc, front, no close box, 0, items)
		a.w(0x2b5f,0xfe50);                       // MOVE.L (SP)+,-432(A5): the dialog
		a.w(0x486d,0xfe4c,0xa874);                // GetPort(-436(A5))
		a.w(0x598f,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa97c); // GetNewDialog(128, nil, front)
		a.w(0x2b5f,0xfe48);                       // MOVE.L (SP)+,-440(A5)
		a.w(0x486d,0xfe44,0xa874);                // GetPort(-444(A5))
		a.w(0x7001,0x2b40,0xfe5c);                // MOVEQ #1,D0; MOVE.L D0,-420(A5): done
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);
		a.branch(0x60,"loop");
		a.label("b1");a.w(60,60,260,360);
		a.label("t1");a.pstr("One");
		a.label("b2");a.w(100,100,150,200);
		a.label("t2");a.pstr("Two");
		a.label("b3");a.w(80,80,180,280);
		a.label("t3");a.pstr("");
		return a.assemble();
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"),128,null,0,App68kDialogTest.dlog()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),128,null,0,App68kDialogTest.ditl()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"NewWindowPortApp")),null);
		boolean done=App68kSmokeTest.waitForLong(process,-420,20000);int a5=process.a5;
		if(!done)throw new AssertionError("the program did not finish: "+process.exitMessage);
		int first=process.memory.readLong(a5-404),second=process.memory.readLong(a5-408);
		int before=process.memory.readLong(a5-452),afterFirst=process.memory.readLong(a5-400),afterSecond=process.memory.readLong(a5-412),inUpdate=process.memory.readLong(a5-416);
		System.out.println("port before $"+Integer.toHexString(before)+"; first $"+Integer.toHexString(first)+" port after it $"+Integer.toHexString(afterFirst)+"; second (invisible) $"+Integer.toHexString(second)+" port after it $"+Integer.toHexString(afterSecond)+"; port inside BeginUpdate(second) $"+Integer.toHexString(inUpdate));
		if(before==0||before==first)throw new AssertionError("no port before the first window");
		if(afterFirst!=before)throw new AssertionError("NewWindow leaves the caller's port current");
		if(afterSecond!=before)throw new AssertionError("an invisible window leaves the caller's port current too");
		if(inUpdate!=second)throw new AssertionError("BeginUpdate(window) leaves the port of that window current");
		int dialog=process.memory.readLong(a5-432),afterDialog=process.memory.readLong(a5-436),resourceDialog=process.memory.readLong(a5-440),afterResourceDialog=process.memory.readLong(a5-444);
		System.out.println("NewDialog $"+Integer.toHexString(dialog)+" port after it $"+Integer.toHexString(afterDialog)+"; GetNewDialog $"+Integer.toHexString(resourceDialog)+" port after it $"+Integer.toHexString(afterResourceDialog));
		if(dialog==0||resourceDialog==0)throw new AssertionError("no dialog made");
		if(afterDialog!=first)throw new AssertionError("NewDialog leaves the caller's port current");
		if(afterResourceDialog!=first)throw new AssertionError("GetNewDialog leaves the caller's port current");
		System.out.println("68K NewWindow/BeginUpdate/NewDialog port test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
