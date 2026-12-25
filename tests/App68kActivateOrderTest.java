import java.io.File;
import java.util.List;

/**
 * An OS activation of a window (the user clicked its frame, or AWT activated it when it was shown) moves it in front of
 * the other VISIBLE windows of the host's stacking list only - hidden windows ahead of it keep their place. HyperCard
 * keeps its palette windoids hidden at the front of the window list and puts every card or picture window right behind
 * the last of them with NewWindow(behind)/SendBehind, never SelectWindow; when the activated Home window jumped to the
 * very front, a stack opened "in a new window" came up behind it. Run with a display.
 */
public class App68kActivateOrderTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		// hidden "Palette" windoid in front of everything
		a.w(0x598f,0x42a7);a.peaPc("pal");a.peaPc("palTitle");
		a.w(0x3f3c,0x0000,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(invisible, plainDBox, behind -1)
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		// visible "Home" card window right behind it
		a.w(0x598f,0x42a7);a.peaPc("home");a.peaPc("homeTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f2d,0xff54,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind palette)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x598f,0xa975,0x2b5f,0xff58);     // -168(A5) = TickCount
		a.label("wait");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.w(0x598f,0xa975,0x201f,0x90ad,0xff58,0x0c80,0x0000,0x0078); // TickCount - start < 120 ?
		a.branch(0x6d,"wait");                // BLT wait: two seconds for the test to activate Home
		// then the "Stack" window, visible, right behind the palette like HyperCard's new stack window
		a.w(0x598f,0x42a7);a.peaPc("stk");a.peaPc("stkTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f2d,0xff54,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind palette)
		a.w(0x2b5f,0xff50);                   // MOVE.L (SP)+,-176(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("pal");a.w(60,60,120,200);
		a.label("palTitle");a.pstr("Palette");
		a.label("home");a.w(100,100,300,400);
		a.label("homeTitle");a.pstr("Home");
		a.label("stk");a.w(150,150,350,450);
		a.label("stkTitle");a.pstr("Stack");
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

	static String order(List<MacAppHost.HostWindow> stacking){
		StringBuilder host=new StringBuilder();
		for(MacAppHost.HostWindow hw:stacking)host.append(host.length()==0?"":",").append(hw.title).append(hw.visible?"":"(hidden)");
		return host.toString();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		final MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"ActivateOrderApp")),null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<2))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<2)throw new AssertionError("the application did not open its windows: "+process.exitMessage);
		Thread.sleep(300);
		MacAppHost.HostWindow home=null;
		for(MacAppHost.HostWindow hw:MacAppHost.of(process).windowsFrontToBack())if("Home".equals(hw.title))home=hw;
		if(home==null)throw new AssertionError("no Home window: "+order(MacAppHost.of(process).windowsFrontToBack()));
		final MacAppHost.HostWindow homeWindow=home;
		// what AWT does when the frame is shown or its title bar clicked: the host learns of it as an OS activation
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){MacAppHost.of(process).activateHost(homeWindow);}});
		String afterActivation=order(MacAppHost.of(process).windowsFrontToBack());
		if(!afterActivation.equals("Palette(hidden),Home"))throw new AssertionError("the activated Home window must stay behind the hidden palette: "+afterActivation);
		deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&process.toolbox.windows.order.size()<3)Thread.sleep(50);
		if(process.toolbox.windows.order.size()<3)throw new AssertionError("the application did not open its third window: "+process.exitMessage);
		Thread.sleep(1500);
		String host=order(MacAppHost.of(process).windowsFrontToBack());
		System.out.println("host order: "+host);
		if(!host.equals("Palette(hidden),Stack,Home"))throw new AssertionError("the window placed behind the palette must come up in front of Home: "+host);
		MacAppHost.HostWindow front=MacAppHost.of(process).frontWindow();
		if(front==null||!"Stack".equals(front.title))throw new AssertionError("the new front window should be active, not "+(front==null?"none":front.title));
		System.out.println("68K activate-order test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
