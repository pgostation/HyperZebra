import java.io.File;

/**
 * SendBehind on the active front window deactivates it and activates the window that comes up in front, as the ROM does:
 * NewsWatcher's "Cycle Windows" only calls SendBehind(front, nil) and enables its News menu items (Subscribe) from the
 * activate event that follows - without it the window in front stayed unhighlighted and the items stayed disabled. Run with a display.
 */
public class App68kSendBehindActivateTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		// visible "Under" window
		a.w(0x598f,0x42a7);a.peaPc("under");a.peaPc("underTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		// visible "Top" window in front of it, then SendBehind(Top, nil)
		a.w(0x598f,0x42a7);a.peaPc("top");a.peaPc("topTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54,0x42a7,0xa921);     // SendBehind(top, nil)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("under");a.w(100,100,300,400);
		a.label("underTitle");a.pstr("Under");
		a.label("top");a.w(150,150,350,450);
		a.label("topTitle");a.pstr("Top");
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
		MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"SendBehindActivateApp")),null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<2))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<2)throw new AssertionError("the application did not open its windows: "+process.exitMessage);
		Thread.sleep(1500);
		StringBuilder wm=new StringBuilder();
		int under=0,top=0;
		for(WindowManager68k.Window w:process.toolbox.windows.order){wm.append(wm.length()==0?"":",").append(w.title);if("Under".equals(w.title))under=w.record;if("Top".equals(w.title))top=w.record;}
		if(!wm.toString().equals("Under,Top"))throw new AssertionError("Window Manager order: "+wm);
		if(process.memory.readByte(under+111)==0)throw new AssertionError("the window that came up in front was not activated (hilited byte 0)");
		if(process.memory.readByte(top+111)!=0)throw new AssertionError("the window sent behind is still highlighted");
		System.out.println("68K SendBehind activate test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
