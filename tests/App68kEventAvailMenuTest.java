import java.io.File;

/**
 * A program that waits in a loop of its own reading GetKeys but looks into the event queue with EventAvail, fetching an event
 * with GetNextEvent only when there is one (Kid Pix 2 with its Rubber Stamp tool: Button/GetKeys/EventAvail, WaitNextEvent only
 * for an event). A host menu choice must reach it as the menu choice: pressed as the item's Command key instead (the key-polling
 * path for Factory, App68kKeyPollingMenuTest), Kid Pix's File > Print... became Cmd-P in the key map, which it reads only for
 * modifiers, and nothing printed. The program counts MenuSelect results for File > Print (menu 1, item 1) and notes whether
 * GetKeys ever saw P down. Run with a display.
 */
public class App68kEventAvailMenuTest {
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
		a.w(0x426d,0xff34,0x426d,0xff32);     // CLR.W -204(A5): Print chosen; CLR.W -206(A5): P seen down
		a.label("loop");
		a.w(0x486d,0xff24,0xa976);            // PEA -220(A5); _GetKeys
		a.w(0x082d,0x0003,0xff28);a.branch(0x67,"keysDone"); // BTST #3,-216(A5) (key 35 = P); BEQ keysDone
		a.w(0x3b7c,0x0001,0xff32);            // MOVE.W #1,-206(A5)
		a.label("keysDone");
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xff60,0xa971); // EventAvail(everyEvent,&event)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xff60,0xa970); // GetNextEvent(everyEvent,&event)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x0c6d,0x0001,0xff60);a.branch(0x66,"loop"); // CMPI.W #mouseDown,event.what; BNE loop
		a.w(0x42a7,0x2f2d,0xff6a,0xa93d);     // CLR.L -(SP); MOVE.L event.where,-(SP); _MenuSelect
		a.w(0x201f,0x4840,0x0c40,0x0001);a.branch(0x66,"loop"); // MOVE.L (SP)+,D0; SWAP D0; CMPI.W #1,D0; BNE loop
		a.w(0x526d,0xff34);                   // ADDQ.W #1,-204(A5)
		a.w(0x4267,0xa938);                   // HiliteMenu(0)
		a.branch(0x60,"loop");
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("Print.../P");
		return a.assemble();
	}

	static MacApp68k process;
	static int a5(){return process.cpu.a[5];}
	static int word(int offset) throws Exception {return (short)process.memory.readWord(a5()+offset);}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"EventAvailMenuApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&!(process.toolbox!=null&&process.cpu!=null&&a5()!=0&&process.toolbox.menus.hasMenuBar()))Thread.sleep(20);
		if(process.toolbox==null||!process.toolbox.menus.hasMenuBar())throw new AssertionError("the program's menu bar did not come up: "+process.exitMessage);
		Thread.sleep(400); // GetKeys polled all the time, no WaitNextEvent/GetNextEvent while the queue is empty

		process.toolbox.events.postMenuSelection(1,1);
		for(deadline=System.currentTimeMillis()+3000;System.currentTimeMillis()<deadline&&word(-204)==0;)Thread.sleep(20);
		System.out.println("File > Print chosen "+word(-204)+" time(s), P seen down in GetKeys: "+(word(-206)!=0));
		if(word(-206)!=0)throw new AssertionError("the menu choice was pressed as Cmd-P for a program that looks into its event queue");
		if(word(-204)!=1)throw new AssertionError("the menu choice did not reach MenuSelect once: "+word(-204));
		System.out.println("68K EventAvail menu test passed.");
		System.exit(0);
	}
}
