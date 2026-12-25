import java.io.File;

/**
 * HyperCard's background mode: its DrawMenuBar patch calls the real DrawMenuBar and then hatches the menu bar's edges in the
 * Window Manager port (PenPat + MoveTo/LineTo). The host's menu bar hides that, so the front window's host title shows
 * "/// title ///" while the hatching is drawn, and the plain title once a DrawMenuBar is no longer followed by it. The program
 * (creator 'WILD', as HyperCard) does the same on a command word at -204(A5): 1 = DrawMenuBar + hatching, 2 = DrawMenuBar
 * alone. The program's own title stays "Card". Run with a display.
 */
public class App68kMenuBarHatchTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                   // segment header
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("card");a.peaPc("cardTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(1,"File")
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54);a.peaPc("items");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff54,0x4267,0xa935);     // InsertMenu(menu,0)
		a.w(0xa937);                          // DrawMenuBar
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.w(0x302d,0xff34);                   // MOVE.W -204(A5),D0: the command
		a.branch(0x67,"loop");
		a.w(0x426d,0xff34);                   // CLR.W -204(A5)
		a.w(0x3f00,0xa937,0x301f);            // MOVE.W D0,-(SP); _DrawMenuBar; MOVE.W (SP)+,D0
		a.w(0x0c40,0x0001);a.branch(0x66,"loop"); // CMP.W #1,D0; BNE loop
		a.w(0x486d,0xff30,0xa874);            // GetPort(-208(A5))
		a.w(0x486d,0xff2c,0xa910);            // GetWMgrPort(-212(A5))
		a.w(0x2f2d,0xff2c,0xa873);            // SetPort(WMgrPort)
		a.peaPc("hatch");a.w(0xa89d);         // PenPat(hatch)
		a.w(0x3f3c,0x0005,0x4267,0xa893);     // MoveTo(5,0)
		a.w(0x3f3c,0x0258,0x4267,0xa891);     // LineTo(600,0)
		a.w(0x2f2d,0xff30,0xa873);            // SetPort(saved)
		a.branch(0x60,"loop");
		a.label("hatch");a.w(0x3060,0xc081,0x0306,0x0c18); // HyperCard J-2.3's pattern
		a.label("card");a.w(100,100,300,400);
		a.label("cardTitle");a.pstr("Card");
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
		byte[] info=new byte[16];System.arraycopy("APPLWILD".getBytes("ISO-8859-1"),0,info,0,8);FinderInfo68k.write(file,info);
		return file;
	}

	static MacApp68k process;
	static int a5(){return process.cpu.a[5];}
	static MacAppHost.HostWindow card(){for(MacAppHost.HostWindow hw:MacAppHost.of(process).windowsFrontToBack())if("Card".equals(hw.title))return hw;return null;}
	static String shownTitle() throws Exception {
		MacAppHost.HostWindow hw=card();if(hw==null||hw.frame==null)return null;
		String[] t=new String[1];javax.swing.SwingUtilities.invokeAndWait(()->t[0]=hw.frame.getTitle());return t[0];
	}
	static void command(int c) throws Exception {process.memory.writeWord(a5()-204,c);}
	static void waitForTitle(String expected) throws Exception {
		long deadline=System.currentTimeMillis()+5000;String shown=null;
		while(System.currentTimeMillis()<deadline){shown=shownTitle();if(expected.equals(shown))return;Thread.sleep(20);}
		throw new AssertionError("host title "+shown+", expected "+expected+": "+process.exitMessage);
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		process=MacApp68k.launch(buildApplication(new File(dir,"MenuBarHatchApp")),null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.cpu==null||a5()==0||card()==null||!card().visible))Thread.sleep(50);
		if(card()==null)throw new AssertionError("the application did not open its window: "+process.exitMessage);
		waitForTitle("Card");

		command(1); // background mode: DrawMenuBar, then the hatching
		waitForTitle("/// Card ///");
		if(!"Card".equals(card().title))throw new AssertionError("the program's title changed: "+card().title);
		command(1); // the bar redrawn in background mode: still marked
		Thread.sleep(300);waitForTitle("/// Card ///");

		command(2); // DrawMenuBar without the hatching: card mode again
		waitForTitle("Card");
		command(1);
		waitForTitle("/// Card ///");
		command(2);
		waitForTitle("Card");
		System.out.println("68K menu bar hatching test passed.");
		System.exit(0);
	}
}
