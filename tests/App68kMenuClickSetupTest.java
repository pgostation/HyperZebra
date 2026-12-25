import java.io.File;

/**
 * Menus set up when the menu bar is clicked (EnableItem between the mouse-down and MenuSelect, as Apple's sample AdjustMenus
 * does): Wingz 1.0 disables every item at startup and enables them only there, so the host bar showed them all grey and none
 * could be chosen. The program here disables File's items, enables Open and Quit when the bar is clicked and disables them
 * again after MenuSelect; it counts the clicks and keeps MenuSelect's result. Run with a display.
 * <ul>
 * <li>A host menu opened with no enabled item gets the program's click first (EventManager68k.postMenuProbe): MenuSelect
 *     answers 0 and the menu shows the items the program enabled.</li>
 * <li>A host choice whose menus changed between its mouse-down and MenuSelect marks the program (MenuManager68k.noteMenuSelect):
 *     every menu it opens from then on gets the click first.</li>
 * </ul>
 */
public class App68kMenuClickSetupTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                   // segment header
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(1,"File")
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54);a.peaPc("items");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff54,0x4267,0xa935);     // InsertMenu(menu,0)
		for(int item=1;item<=3;item++)a.w(0x2f2d,0xff54,0x3f3c,item,0xa93a); // DisableItem(file,item)
		a.w(0xa937);                          // DrawMenuBar
		// a document window: the host bar belongs to the program's windows
		a.w(0x41ed,0xff1a,0x30bc,0x003c,0x317c,0x0014,0x0002,0x317c,0x00c8,0x0004,0x317c,0x0190,0x0006); // bounds (60,20,200,400) at -230(A5)
		a.w(0x426d,0xff18);                   // CLR.W -232(A5): an empty title
		a.w(0x42a7,0x42a7,0x486d,0xff1a,0x486d,0xff18); // result, wStorage NIL, bounds, title
		a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7,0xa913,0x2b5f,0xff14); // visible, documentProc, front, no goAway; _NewWindow
		a.w(0x426d,0xff34);                   // CLR.W -204(A5): menu-bar clicks
		a.w(0x2b7c,0xffff,0xffff,0xff38);     // MOVE.L #-1,-200(A5): no MenuSelect result yet
		a.w(0x3b7c,0x1234,0xff2e);            // MOVE.W #$1234,-210(A5): ready
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x302d,0xff60);                   // MOVE.W event.what,D0
		a.w(0x0c40,0x0001);a.branch(0x67,"mouse");
		a.branch(0x60,"loop");
		a.label("mouse");
		a.w(0x558f,0x2f2d,0xff6a,0x486d,0xff58,0xa92c); // FindWindow(where,&which)
		a.w(0x301f);                          // MOVE.W (SP)+,D0
		a.w(0x0c40,0x0001);a.branch(0x67,"menu");
		a.branch(0x60,"loop");
		a.label("menu");                      // AdjustMenus: Open and Quit can be chosen now
		a.w(0x526d,0xff34);                   // ADDQ.W #1,-204(A5)
		a.w(0x2f2d,0xff54,0x3f3c,0x0002,0xa939,0x2f2d,0xff54,0x3f3c,0x0003,0xa939); // EnableItem(file,2); EnableItem(file,3)
		a.w(0x598f,0x2f2d,0xff6a,0xa93d);     // MenuSelect(where)
		a.w(0x201f,0x2b40,0xff38,0x2600);     // MOVE.L (SP)+,D0; MOVE.L D0,-200(A5); MOVE.L D0,D3
		a.w(0x4267,0xa938);                   // HiliteMenu(0)
		a.w(0x2f2d,0xff54,0x3f3c,0x0002,0xa93a,0x2f2d,0xff54,0x3f3c,0x0003,0xa93a); // DisableItem(file,2); DisableItem(file,3)
		a.w(0x0c43,0x0003);a.branch(0x67,"quit"); // CMPI.W #3,D3
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("New;Open;Quit");
		return a.assemble();
	}

	static MacApp68k process;
	static int a5(){return process.cpu.a[5];}
	static int clicks() throws Exception {return (short)process.memory.readWord(a5()-204);}
	static int result() throws Exception {return process.memory.readLong(a5()-200);}
	static void waitFor(java.util.concurrent.Callable<Boolean> condition,String what) throws Exception {
		long deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline){if(condition.call())return;Thread.sleep(20);}
		throw new AssertionError("timed out waiting for "+what+": "+process.exitMessage);
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"MenuClickSetupApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		process=MacApp68k.launch(file,null);
		waitFor(()->process.toolbox!=null&&process.cpu!=null&&a5()!=0&&process.memory.readWord(a5()-210)==0x1234,"the program to set up its menu");
		Thread.sleep(500); // its event loop hands the (all grey) bar to the host

		// the user opens File, whose items are all disabled: the program gets its click, MenuSelect answers 0, Open shows enabled
		String shown=MacAppHost.of(process.toolbox).debugOpenMenu(1);
		System.out.println("File as opened: "+shown);
		if(clicks()!=1)throw new AssertionError("opening an all-grey menu gives the program one menu-bar click: "+clicks());
		if(result()!=0)throw new AssertionError("MenuSelect of that click answers 0: $"+Integer.toHexString(result()));
		if(shown==null||!shown.contains("New(off)")||!shown.contains("Open |")||!shown.contains("Quit |"))
			throw new AssertionError("the opened menu shows Open and Quit enabled, New still disabled: "+shown);

		// a choice: its items were disabled when the mouse-down was taken and enabled at MenuSelect - the program is marked
		process.memory.writeLong(a5()-200,-1);
		process.toolbox.events.postMenuSelection(1,2);
		waitFor(()->result()!=-1,"MenuSelect");
		if(result()!=0x00010002)throw new AssertionError("File > Open: $"+Integer.toHexString(result()));
		waitFor(()->MacAppHost.of(process.toolbox).menusUpdateOnOpening,"the host to give every menu opening the click from now on");

		process.toolbox.events.postMenuSelection(1,3);
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the application did not quit: "+process.exitMessage);
		System.out.println("68K menu click set-up test passed ("+clicks()+" menu-bar clicks).");
		System.exit(0);
	}
}
