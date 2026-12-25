import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden57-59 sweep (Nov 2 2026):
 * <ul>
 * <li>A desk accessory's window run by a WDEF answers FindWindow inSysWindow in its content, as one with a host frame does:
 * Writing Guide DA (a HyperCard stack reader) got inContent, the DA Handler never called SystemClick and its tabs ignored
 * every click.</li>
 * <li>A file of Finder type 'cdev' is a control panel even with CODE of its own (CinéMac for Director savers carry their
 * Director projector as CODE + PEF): run as a program, the projector stopped at "Problem with the file" (27).</li>
 * <li>GetFrontProcess asked by another program while the front one has not made its first event call waits for that call,
 * as on a Mac where the asker did not run in between (CinéMac's saver INIT typed its file 'cdev' again before the projector
 * it had launched looked at its type).</li>
 * <li>A backdrop window larger than the program's screen is cut to the screen on the display (Amorphium's 2048x2048 window
 * on its 800x600 screen covered the display far past the screen).</li>
 * <li>The extensions loading in a program's process leave the program's own file's Finder info alone (CinéMac's helper INIT
 * retyped the projector its saver had just typed 'APPL' and launched).</li>
 * </ul>
 * Run with a display.
 */
public class App68kGarden57Test {
	private static final int WINDOW=0xff5c,PART_PLAIN=0xff56,PART_DA=0xff54,DONE=0xfe5e;
	private static final int FRONT_PSN=0xff00,FIRST_CALL=0xfefc;

	/** A window run by the program's own WDEF (WDEF 128 of App68kWdefTest); FindWindow in its content, then once more after
	 *  windowKind is made a desk accessory's (-13). */
	static byte[] daWindowCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0800,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(visible, procID 128*16, behind -1, goAway)
		a.w(0x2b5f,WINDOW);
		a.w(0x558f,0x2f3c,0x0096,0x00c8,0x486d,0xff58,0xa92c,0x3b5f,PART_PLAIN);  // FindWindow((150,200), w)
		a.w(0x206d,WINDOW,0x317c,0xfff3,0x006c);                                // windowKind := -13
		a.w(0x558f,0x2f3c,0x0096,0x00c8,0x486d,0xff58,0xa92c,0x3b5f,PART_DA);
		a.w(0x3b7c,0x1234,DONE,0xa9f4);                                           // done; _ExitToShell
		a.label("bounds");a.w(80,80,280,380);
		a.label("title");a.pstr("DA");
		return a.assemble();
	}

	/** Waits {@code ticks} ticks without any event call (TickCount only). */
	private static void busyWait(Mini68kAssembler a,int ticks,String label){
		a.w(0x598f,0xa975,0x2e1f);              // D7 = TickCount
		a.w(0x0687).l(ticks);                   // ADDI.L #ticks,D7
		a.label(label);
		a.w(0x598f,0xa975,0x201f,0xbe80);        // D0 = TickCount; CMP.L D0,D7
		a.branch(0x62,label);                   // BHI: not yet
	}

	/** The program launched second (so in front): a long start-up without event calls, then its event loop. */
	static byte[] slowStartCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		busyWait(a,180,"wait");
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f); // WaitNextEvent
		a.branch(0x60,"loop");
		return a.assemble();
	}

	/** The program launched first: asks GetFrontProcess while the other one is still starting. */
	static byte[] askerCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		busyWait(a,30,"wait");
		a.w(0x558f,0x486d,FRONT_PSN,0x70ff,0x2f00,0x3f3c,0x0039,0xa88f,0x4a5f); // GetFrontProcess(psn)
		a.w(0x3b7c,0x1234,DONE,0xa9f4);
		return a.assemble();
	}

	/** A plain window of 2048x2048 at 0,0 (Amorphium's "New Window"), then the event loop. */
	static byte[] bigBackdropCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x4267,0x42a7,0xa913); // NewWindow(visible, plainDBox, behind -1, no goAway)
		a.w(0x2b5f,WINDOW,0x3b7c,0x0001,DONE);
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f);
		a.branch(0x60,"loop");
		a.label("bounds");a.w(0,0,2048,2048);
		a.label("title");a.pstr("Big");
		return a.assemble();
	}

	/** INIT: GetProcessInformation(current process) for its file, then FSpSetFInfo with the type 'XXXX'. */
	static byte[] retypeInit(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4e56,0xff60);                                  // LINK A6,#-160
		a.w(0x41ee,0xff66,0x4298,0x20bc).l(2);               // PSN at -154: {0, kCurrentProcess}
		a.w(0x43ee,0xffc4,0x22bc).l(60);                     // ProcessInfoRec at -60: length 60
		a.w(0x42a9,0x0004,0x41ee,0xff7e,0x2348,0x0038);      // no name; processAppSpec -> FSSpec at -130
		a.w(0x558f,0x486e,0xff66,0x486e,0xffc4,0x3f3c,0x003a,0xa88f,0x4a5f); // GetProcessInformation
		a.w(0x558f,0x486e,0xff7e,0x486e,0xff6e,0x7007,0xaa52,0x4a5f);       // FSpGetFInfo(spec, FInfo at -146)
		a.w(0x2d7c,0x5858,0x5858,0xff6e);                    // fdType := 'XXXX'
		a.w(0x558f,0x486e,0xff7e,0x486e,0xff6e,0x7008,0xaa52,0x4a5f);       // FSpSetFInfo
		a.w(0x4e5e,0x4e75);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		try{
			deskAccessoryWdefWindow();
			backdropCutToScreen();
			controlPanelByType();
			frontProcessWaitsForFirstEventCall();
			programTypeKeptWhileInitsLoad();
		}catch(Throwable t){t.printStackTrace();System.exit(1);} // programs still running would keep the JVM up
		System.out.println("App68kGarden57Test passed");
		System.exit(0);
	}

	static File program(String name,byte[] code1,ResourceFile68k.Resource... extra) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1));
		for(ResourceFile68k.Resource r:extra)rf.add(r);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	static void deskAccessoryWdefWindow() throws Exception {
		File file=program("Garden57DaWindow",daWindowCode(),new ResourceFile68k.Resource(ResourceFile68k.fourcc("WDEF"),128,null,0,App68kWdefTest.wdef()));
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		check(m.readWord(a5-(0x10000-DONE))==0x1234,"the program reached its end");
		check(m.readWord(a5-(0x10000-PART_PLAIN))==WindowManager68k.IN_CONTENT,"an application window's content is inContent: "+m.readWord(a5-(0x10000-PART_PLAIN)));
		check(m.readWord(a5-(0x10000-PART_DA))==WindowManager68k.IN_SYS_WINDOW,"a desk accessory's (WDEF) window content is inSysWindow: "+m.readWord(a5-(0x10000-PART_DA)));
	}

	static void backdropCutToScreen() throws Exception {
		MacApp68k process=MacApp68k.launch(program("Garden57Backdrop",bigBackdropCode()),null);
		long deadline=System.currentTimeMillis()+20000;MacAppHost.HostWindow hw=null;
		while(System.currentTimeMillis()<deadline&&!process.finished){
			M68kMemory m=process.memory;
			int record=m!=null&&process.toolbox!=null&&m.readWord(process.a5-(0x10000-DONE))==1?m.readLong(process.a5-(0x10000-WINDOW)):0;
			hw=record==0||process.host==null?null:MacAppHost.of(process).window(record);
			if(hw!=null&&hw.window!=null&&hw.window.isShowing())break;
			Thread.sleep(50);}
		if(process.finished)throw new AssertionError("the program stopped: "+process.exitMessage);
		check(hw!=null&&hw.window!=null&&hw.window.isShowing(),"the 2048x2048 window is shown");
		Thread.sleep(500);
		MacAppHost host=MacAppHost.of(process);
		check(hw.backdrop,"it covers the program's screen (a backdrop)");
		java.awt.Dimension shown=hw.canvas.getSize();
		check(shown.width<=host.hostLen(host.screenWidth)&&shown.height<=host.hostLen(host.screenHeight),"it is shown no larger than the screen: "+shown.width+"x"+shown.height+" on "+host.screenWidth+"x"+host.screenHeight);
	}

	static void controlPanelByType() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File saver=new File(dir,"Garden57 Saver");
		Files.write(saver.toPath(),new byte[0]);
		ResourceFile68k fork=new ResourceFile68k(saver);
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cdev"),ControlPanelHost68k.CPANEL_ID,null,0,new byte[]{0x70,0,0x4e,0x75}));
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,new byte[]{0,0,0,1,(byte)0xa9,(byte)0xf4}));
		ResourceFile68k.writeForkBytes(saver,fork.serialize(),ResourceFile68k.Storage.NONE);
		FinderInfo68k.write(saver,new byte[]{'c','d','e','v','G','5','7','t',0,0,0,0,0,0,0,0});
		check(MacApp68k.isControlPanel(saver),"a 'cdev' file with CODE of its own is a control panel");
		check(!OStack.launch68kApplication(saver.getPath()),"and is not launched as a program");
		FinderInfo68k.write(saver,new byte[]{'A','P','P','L','G','5','7','t',0,0,0,0,0,0,0,0});
		check(!MacApp68k.isControlPanel(saver),"a program with a 'cdev' resource is no control panel");
		saver.delete();
	}

	static void frontProcessWaitsForFirstEventCall() throws Exception {
		File asker=program("Garden57Asker",askerCode()),slow=program("Garden57SlowStart",slowStartCode());
		MacApp68k first=MacApp68k.launch(asker,null);
		MacApp68k second=MacApp68k.launch(slow,null);
		first.thread.join(30000);
		boolean seen=second.toolbox!=null&&second.toolbox.events.firstEventCallMade();
		if(!first.finished)throw new AssertionError("the asker did not finish: "+first.exitMessage);
		M68kMemory m=first.memory;int a5=first.a5;
		check(m.readWord(a5-(0x10000-DONE))==0x1234,"the asker reached its end");
		check(m.readLong(a5-(0x10000-FRONT_PSN)+4)==second.serialNumber,"the program launched last is in front: "+m.readLong(a5-(0x10000-FRONT_PSN)+4));
		check(seen,"GetFrontProcess returned only after the front program's first event call");
	}

	static void programTypeKeptWhileInitsLoad() throws Exception {
		File extension=new File(Extensions68k.folder(),"Garden57 Retype INIT");
		extension.getParentFile().mkdirs();
		File file=program("Garden57Typed",new byte[]{0,0,0,1,(byte)0xa9,(byte)0xf4});
		FinderInfo68k.write(file,new byte[]{'A','P','P','L','G','5','7','t',0,0,0,0,0,0,0,0});
		try{
			Files.write(extension.toPath(),new byte[0]);
			ResourceFile68k fork=new ResourceFile68k(extension);fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("INIT"),0,null,0,retypeInit()));
			ResourceFile68k.writeForkBytes(extension,fork.serialize(),ResourceFile68k.Storage.NONE);
			FinderInfo68k.write(extension,new byte[]{'I','N','I','T','G','5','7','i',0,0,0,0,0,0,0,0});
			MacApp68k process=MacApp68k.launch(file,null);
			process.thread.join(30000);
			if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
			check(FinderInfo68k.type(file)==ResourceFile68k.fourcc("APPL"),"the program's file keeps its type while its extensions load: "+Integer.toHexString(FinderInfo68k.type(file)));
		}finally{extension.delete();}
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}
}
