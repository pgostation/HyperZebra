import java.io.File;
import java.util.List;

/**
 * The host's native stacking follows the Window Manager's list when a program orders windows itself:
 * Some externals create a full-screen backdrop hidden, send it behind the card window, then show it -
 * it must come up BEHIND the card window, not over it. Also NewWindow's behind argument. Run with a display.
 */
public class App68kSendBehindTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		// visible "Card" window (100,100)-(300,400)
		a.w(0x598f,0x42a7);a.peaPc("card");a.peaPc("cardTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1, goAway false, refCon 0)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		// hidden "Back" backdrop (40,40)-(400,500), created in front by NewCWindow
		a.w(0x598f,0x42a7);a.peaPc("back");a.peaPc("backTitle");
		a.w(0x3f3c,0x0000,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(invisible, plainDBox, behind -1)
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54,0x2f2d,0xff5c,0xa921); // SendBehind(back, card)
		a.w(0x2f2d,0xff54,0xa915);            // ShowWindow(back)
		// visible "Third" window created directly behind the card window
		a.w(0x598f,0x42a7);a.peaPc("third");a.peaPc("thirdTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f2d,0xff5c,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind card)
		a.w(0x2b5f,0xff50);                   // MOVE.L (SP)+,-176(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("card");a.w(100,100,300,400);
		a.label("cardTitle");a.pstr("Card");
		a.label("back");a.w(40,40,400,500);
		a.label("backTitle");a.pstr("Back");
		a.label("third");a.w(150,150,250,350);
		a.label("thirdTitle");a.pstr("Third");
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
		MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"SendBehindApp")),null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<3))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<3)throw new AssertionError("the application did not open its windows: "+process.exitMessage);
		Thread.sleep(1500);
		StringBuilder wm=new StringBuilder();
		for(WindowManager68k.Window w:process.toolbox.windows.order)wm.append(wm.length()==0?"":",").append(w.title).append(w.visible?"":"(hidden)");
		StringBuilder host=new StringBuilder();
		List<MacAppHost.HostWindow> stacking=MacAppHost.of(process).windowsFrontToBack();
		for(MacAppHost.HostWindow hw:stacking)host.append(host.length()==0?"":",").append(hw.title).append(hw.visible?"":"(hidden)");
		System.out.println("Window Manager order: "+wm+"  host order: "+host);
		if(!wm.toString().equals("Card,Third,Back"))throw new AssertionError("Window Manager order: "+wm);
		if(!host.toString().equals("Card,Third,Back"))throw new AssertionError("host stacking does not follow SendBehind / NewWindow's behind argument: "+host);
		MacAppHost.HostWindow front=MacAppHost.of(process).frontWindow();
		if(front!=null&&!"Card".equals(front.title))throw new AssertionError("the active window should still be the card window, not "+front.title);
		System.out.println("68K SendBehind test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
