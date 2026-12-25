import java.io.File;

/**
 * The host's screen-saver mode (MacAppHost.checkSaverStart: the screen frame in front of the windows) must not start when the
 * windows leave only a sliver of the screen uncovered. Kid Pix 2's windows cover all of its 640x480 screen but one corner, and
 * the single dimming pass of its Wacky TV wrote that whole "outside": 1 of 1 bands, taken for a saver, and the frame then
 * stayed in front with the stale TV after the TV was closed. The program opens a plainDBox from the given top down to the
 * bottom of the screen and keeps inverting the screen above it through the Window Manager port. On the 640x480 screen the
 * VM gives it, the window at 34 leaves the first 32-row band only (20 tiles of 300, under a tenth): no saver. With the
 * window at 200 the strip is 6 bands, 40% of the screen: still a saver, as After Dark's modules need. Run with a display.
 */
public class App68kSaverNarrowOutsideTest {
	static byte[] code1(int top){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		// window rect at -220(A5): top, then screenBits.bounds (-120(A5)) left, bottom, right
		a.w(0x3b7c,top,0xff24);               // MOVE.W #top,-220(A5)
		a.w(0x3b6d,0xff8a,0xff26);            // MOVE.W -118(A5),-218(A5)
		a.w(0x2b6d,0xff8c,0xff28);            // MOVE.L -116(A5),-216(A5)
		// the strip above it at -228(A5): screen top and left, the window's top, screen right
		a.w(0x2b6d,0xff88,0xff1c);            // MOVE.L -120(A5),-228(A5)
		a.w(0x3b7c,top,0xff20);               // MOVE.W #top,-224(A5)
		a.w(0x3b6d,0xff8e,0xff22);            // MOVE.W -114(A5),-222(A5)
		a.w(0x598f,0x42a7,0x486d,0xff24);a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, plainDBox, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x303c,0xffff);a.label("spin");a.dbra(0,"spin"); // let the window come up
		a.w(0x486d,0xff58,0xaa48);            // PEA -168(A5); _GetCWMgrPort
		a.w(0x2f2d,0xff58,0xa873);            // SetPort(the Window Manager port)
		a.label("loop");
		a.w(0x486d,0xff1c,0xa8a4);            // PEA -228(A5); _InvertRect (global coordinates: the port is the whole screen)
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("title");a.pstr("Saver");
		return a.assemble();
	}

	static boolean saverAfterRunning(String name,int top) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1(top)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		MacAppHost host=MacAppHost.of(process.toolbox);boolean saver=false;
		for(deadline=System.currentTimeMillis()+4000;System.currentTimeMillis()<deadline&&!saver;){Thread.sleep(100);saver=host.screenSaverMode();}
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		host.listener().postQuit();
		return saver;
	}

	public static void main(String[] args) throws Exception {
		boolean narrow=saverAfterRunning("SaverNarrowApp",34);
		System.out.println("window from 34 down, the strip above it inverted: saver mode "+narrow);
		if(narrow)throw new AssertionError("the one band above a nearly full-screen window was taken for a screen saver");
		boolean wide=saverAfterRunning("SaverWideApp",200);
		System.out.println("window from 200 down, the strip above it inverted: saver mode "+wide);
		if(!wide)throw new AssertionError("a program painting all of a wide strip outside its windows is no longer taken for a screen saver");
		System.out.println("68K saver narrow outside test passed.");
		System.exit(0);
	}
}
