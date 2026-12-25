import java.io.File;

/**
 * MBarHook ($A2C): MenuSelect calls it, with TheMenu ($A26) naming the menu being pulled down and the menu's rectangle on the
 * stack, before the choice is returned, and a host menu being opened (EventManager68k.menuOpening) calls it too. Flash 4's
 * Windows layer fills its Libraries menu and enables its items there (WM_INITMENUPOPUP); a choice the hook disabled is no
 * choice. The program's hook counts its calls, keeps TheMenu and the rectangle's top, and disables File's item 2; the main
 * loop keeps MenuSelect's result and quits on item 3. Run with a display.
 */
public class App68kMenuHookTest {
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
		a.w(0xa937);                          // DrawMenuBar
		a.w(0x426d,0xff34);                   // CLR.W -204(A5): hook calls
		a.peaPc("hook");a.w(0x21df,0x0a2c);   // PEA hook(PC); MOVE.L (SP)+,MBarHook
		a.w(0x2b7c,0xffff,0xffff,0xff38);     // MOVE.L #-1,-200(A5): no MenuSelect result yet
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
		a.label("menu");
		a.w(0x598f,0x2f2d,0xff6a,0xa93d);     // MenuSelect(where)
		a.w(0x201f,0x2b40,0xff38);            // MOVE.L (SP)+,D0; MOVE.L D0,-200(A5)
		a.w(0x4267,0xa938);                   // HiliteMenu(0)
		a.w(0x0c40,0x0003);a.branch(0x67,"quit");
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);
		a.label("hook");                      // MBarHook(menuRect): result in D0, the caller removes the argument
		a.w(0x526d,0xff34);                   // ADDQ.W #1,-204(A5)
		a.w(0x3b78,0x0a26,0xff32);            // MOVE.W TheMenu,-206(A5)
		a.w(0x206f,0x0004,0x3b50,0xff30);     // MOVEA.L 4(SP),A0; MOVE.W (A0),-208(A5): the rectangle's top
		a.w(0x2f2d,0xff54,0x3f3c,0x0002,0xa93a); // DisableItem(file,2)
		a.w(0x7000,0x4e75);                   // MOVEQ #0,D0; RTS
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("New;Open;Quit");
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

	static MacApp68k process;
	static int a5(){return process.cpu.a[5];}
	static int calls() throws Exception {return (short)process.memory.readWord(a5()-204);}
	static int result() throws Exception {return process.memory.readLong(a5()-200);}
	static void waitFor(java.util.concurrent.Callable<Boolean> condition,String what) throws Exception {
		long deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline){if(condition.call())return;Thread.sleep(20);}
		throw new AssertionError("timed out waiting for "+what+": "+process.exitMessage);
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		process=MacApp68k.launch(buildApplication(new File(dir,"MenuHookApp")),null);
		waitFor(()->process.toolbox!=null&&process.cpu!=null&&a5()!=0&&process.memory.readLong(0xa2c)!=0&&result()==-1,"the program to install its MBarHook");

		// the host opens the File menu: the hook runs, TheMenu names the menu while it does, the title goes back afterwards
		if(!process.toolbox.events.menuOpening(1,3000))throw new AssertionError("the menu opening was not served");
		if(calls()!=1)throw new AssertionError("opening the menu calls MBarHook once: "+calls());
		int theMenu=(short)process.memory.readWord(a5()-206),top=(short)process.memory.readWord(a5()-208);
		if(theMenu!=1)throw new AssertionError("TheMenu while the hook runs: "+theMenu);
		if(top!=MacAppHost.MENU_BAR_HEIGHT)throw new AssertionError("the menu rectangle starts below the menu bar: "+top);
		if(process.memory.readWord(0xa26)!=0)throw new AssertionError("the title is unhilited after the opening: "+process.memory.readWord(0xa26));

		// a choice of the item the hook disables: MenuSelect calls the hook, then answers 0
		process.toolbox.events.postMenuSelection(1,2);
		waitFor(()->result()!=-1,"MenuSelect");
		if(calls()!=2)throw new AssertionError("MenuSelect calls MBarHook: "+calls());
		if(result()!=0)throw new AssertionError("an item disabled by the hook is no choice: $"+Integer.toHexString(result()));

		// an enabled item is chosen; HiliteMenu(0) clears TheMenu
		process.memory.writeLong(a5()-200,-1);
		process.toolbox.events.postMenuSelection(1,1);
		waitFor(()->result()!=-1,"MenuSelect");
		if(result()!=0x00010001)throw new AssertionError("File > New: $"+Integer.toHexString(result()));
		waitFor(()->process.memory.readWord(0xa26)==0,"HiliteMenu(0)");

		process.toolbox.events.postMenuSelection(1,3);
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the application did not quit: "+process.exitMessage);
		System.out.println("68K MBarHook test passed ("+calls()+" hook calls).");
		System.exit(0);
	}
}
