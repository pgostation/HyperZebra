import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Host-side fixes found with Adobe PageMill 3.0 and its QuickHelp viewer. Run with a display.
 * <ul>
 * <li>A window created hidden over the whole screen, then sized and moved before ShowWindow (QuickHelp's help windows), is an
 * ordinary titled window when it comes up: no backdrop, no game-screen frame round the screen.</li>
 * <li>A menu bar that only changes enabled states, marks or texts is brought up to date in the host bar already there
 * (MacAppHost.patchMenuBar): rebuilding the native menus for every window on each EnableItem cost AppKit seconds with
 * PageMill's 500-item bar. A bar whose items change is still built anew.</li>
 * </ul>
 */
public class App68kPageMillHostTest {
	/** NewWindow(invisible, documentProc) over the whole 640x480 screen, SizeWindow 300x200, MoveWindow 50,60, ShowWindow; then waits for events. */
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("r");a.peaPc("t");
		a.w(0x4267,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(nil, rect, title, visible false, documentProc, behind -1, goAway false, refCon 0)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0x3f3c,300,0x3f3c,200,0x4267,0xa91d); // SizeWindow(w, 300, 200, false)
		a.w(0x2f2d,0xff5c,0x3f3c,50,0x3f3c,60,0x4267,0xa91b);   // MoveWindow(w, 50, 60, false)
		a.w(0x2f2d,0xff5c,0xa915);            // ShowWindow(w)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("r");a.w(0,0,480,640);a.label("t");a.pstr("Help");
		return a.assemble();
	}

	static MenuModel68k menu(String... items){
		MenuModel68k m=new MenuModel68k(128,"File",true);
		for(String s:items){ItemModel68k i=new ItemModel68k();i.enabled=!s.startsWith("-");i.text=i.enabled?s:s.substring(1);m.items.add(i);}
		return m;
	}
	static javax.swing.JMenuBar bar(final MacAppHost.HostWindow hw) throws Exception {
		final javax.swing.JMenuBar[] b=new javax.swing.JMenuBar[1];
		javax.swing.SwingUtilities.invokeAndWait(()->b[0]=hw.frame==null?null:hw.frame.getJMenuBar());return b[0];
	}
	static void settle() throws Exception {Thread.sleep(300);javax.swing.SwingUtilities.invokeAndWait(()->{});}

	public static void main(String[] args){
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);} // AWT would keep a failed run alive
		System.exit(0);
	}
	static void run() throws Exception {
		Class.forName("PCARD");MacAppHost.wholeDisplayPreferred=false;MacAppHost.screenScale=DisplayZoom.ONE;
		MacAppHost.virtualScreen=new java.awt.Rectangle(0,0,640,480);
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"PageMillHostTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||!process.toolbox.windows.order.get(0).visible))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the program did not open its window: "+process.exitMessage);
		Thread.sleep(1000);
		MacAppHost host=MacAppHost.of(process.toolbox);
		MacAppHost.HostWindow hw=host.window(process.toolbox.windows.order.get(0).record);
		if(hw.backdrop)throw new AssertionError("a window sized down before it was shown is still a backdrop");
		if(!hw.decorated)throw new AssertionError("the window sized down before it was shown has no title bar");
		final java.awt.Rectangle[] screenBar=new java.awt.Rectangle[1];
		javax.swing.SwingUtilities.invokeAndWait(()->screenBar[0]=host.screenBarBounds());
		if(screenBar[0]!=null)throw new AssertionError("the game-screen frame came up for an ordinary window: "+screenBar[0]);

		List<MenuModel68k> first=new ArrayList<MenuModel68k>();first.add(menu("Open","-Close","Quit"));
		host.setMenuBar(first);settle();
		javax.swing.JMenuBar bar1=bar(hw);
		if(bar1==null||bar1.getMenuCount()!=1||bar1.getMenu(0).getItem(1).isEnabled())throw new AssertionError("the first bar is not the program's: "+bar1);
		List<MenuModel68k> enabled=new ArrayList<MenuModel68k>();enabled.add(menu("Open","Close","Quit"));
		enabled.get(0).items.get(2).checked=true;
		host.setMenuBar(enabled);settle();
		javax.swing.JMenuBar bar2=bar(hw);
		if(bar2!=bar1)throw new AssertionError("only an enabled state and a mark changed, yet the host bar was built anew");
		if(!bar2.getMenu(0).getItem(1).isEnabled())throw new AssertionError("Close was enabled in place: it is still greyed");
		if(!bar2.getMenu(0).getItem(2).getText().startsWith("✓"))throw new AssertionError("the mark did not reach the item: "+bar2.getMenu(0).getItem(2).getText());
		List<MenuModel68k> grown=new ArrayList<MenuModel68k>();grown.add(menu("Open","Close","Save","Quit"));
		host.setMenuBar(grown);settle();
		javax.swing.JMenuBar bar3=bar(hw);
		if(bar3==bar1||bar3.getMenu(0).getItemCount()!=4)throw new AssertionError("an added item needs a new bar: "+(bar3==bar1?"the old one was kept":bar3.getMenu(0).getItemCount()+" items"));
		System.out.println("App68kPageMillHostTest passed");
	}
}
