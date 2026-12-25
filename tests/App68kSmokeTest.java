import java.io.File;
import java.util.List;

/**
 * Builds a small classic Macintosh application (CODE 0 + CODE 1) with the mini
 * assembler, launches it through MacApp68k and exercises windows, menus, text
 * drawing, events and quitting. Run with a display.
 */
public class App68kSmokeTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(1,"File")
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54);a.peaPc("items");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff54,0x4267,0xa935);     // InsertMenu(menu,0)
		a.w(0xa937);                          // DrawMenuBar
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x302d,0xff60);                   // MOVE.W event.what,D0
		a.w(0x0c40,0x0006);a.branch(0x67,"update");
		a.w(0x0c40,0x0001);a.branch(0x67,"mouse");
		a.w(0x0c40,0x0003);a.branch(0x67,"key");
		a.branch(0x60,"loop");
		a.label("update");
		a.w(0x2f2d,0xff5c,0xa922);            // BeginUpdate
		a.w(0x3f3c,0x0014,0x3f3c,0x0028,0xa893); // MoveTo(20,40)
		a.peaPc("hello");a.w(0xa884);        // DrawString
		a.w(0x2f2d,0xff5c,0xa923);            // EndUpdate
		a.branch(0x60,"loop");
		a.label("mouse");
		a.w(0x558f,0x2f2d,0xff6a,0x486d,0xff58,0xa92c); // FindWindow(where,&which)
		a.w(0x301f);                          // MOVE.W (SP)+,D0
		a.w(0x0c40,0x0006);a.branch(0x67,"goaway");
		a.w(0x0c40,0x0001);a.branch(0x67,"menu");
		a.branch(0x60,"loop");
		a.label("goaway");
		a.w(0x558f,0x2f2d,0xff58,0x2f2d,0xff6a,0xa91e); // TrackGoAway(which,where)
		a.w(0x4a5f);a.branch(0x67,"loop");
		a.w(0xa9f4);                          // ExitToShell
		a.label("menu");
		a.w(0x598f,0x2f2d,0xff6a,0xa93d);     // MenuSelect(where)
		a.w(0x201f,0x0280,0x0000,0xffff);     // MOVE.L (SP)+,D0; ANDI.L #$FFFF,D0
		a.w(0x0c40,0x0002);a.branch(0x67,"quit");
		a.branch(0x60,"loop");
		a.label("key");
		a.w(0x302d,0xff64,0x0240,0x00ff,0x0c40,0x0071);a.branch(0x67,"quit"); // char == 'q'
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("New/N;Quit/Q");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Hello");
		a.label("hello");a.pstr("Hello, 68K!");
		return a.assemble();
	}

	static byte[] code0(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.l(40).l(512).l(8).l(32);            // above A5, below A5, JT size, JT offset
		a.w(0x0000,0x3f3c,0x0001,0xa9f0);     // unloaded entry: offset 0, MOVE.W #1,-(SP); _LoadSeg
		return a.assemble();
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	/**
	 * Waits until the program's own code runs and returns its A5. While the extensions' INITs run (a System Folder with
	 * extensions in it: QuickTime, the Speech Manager...) cpu.a[5] and CurrentA5 are an INIT's, and start-up may take seconds.
	 */
	static int waitForProgramCode(MacApp68k p,long timeoutMs) throws Exception {
		long deadline=System.currentTimeMillis()+timeoutMs;
		while(System.currentTimeMillis()<deadline&&!p.finished&&p.codeStartedAt==0)Thread.sleep(20);
		if(p.codeStartedAt==0)throw new AssertionError("the program's code did not start: "+p.exitMessage);
		return p.a5;
	}
	/** Waits until the long at {@code offset}(A5) of the program is non-zero (its "done" mark); false at the time-out or its exit. */
	static boolean waitForLong(MacApp68k p,int offset,long timeoutMs) throws Exception {
		long deadline=System.currentTimeMillis()+timeoutMs;
		int a5=waitForProgramCode(p,timeoutMs);
		while(System.currentTimeMillis()<deadline&&!p.finished&&p.memory.readLong(a5+offset)==0)Thread.sleep(20);
		return p.memory.readLong(a5+offset)!=0;
	}

	/**
	 * The same CODE 0 in a file the Finder never launches - a THINK C project ('PROJ'/'KAHL'), a ResEdit file of a program's
	 * sources ('rsrc'), a THINK library ('LIB ') - is no program; as an 'APPL', or with no Finder type at all, it is one.
	 */
	static void notProgramsByType(File dir) throws Exception {
		File copy=buildApplication(new File(dir,"Built.π"));
		String[][] kinds={{"PROJ","KAHL","no"},{"rsrc","RSED","no"},{"LIB ","KAHL","no"},{"APPL","????","yes"}};
		for(String[] k:kinds){
			byte[] info=new byte[16];System.arraycopy((k[0]+k[1]).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1),0,info,0,8);
			FinderInfo68k.write(copy,info);
			if(FinderInfo68k.type(copy)!=ResourceFile68k.fourcc(k[0]))throw new AssertionError("the Finder type is set: "+k[0]);
			if(MacApp68k.isApplication(copy)!=k[2].equals("yes"))throw new AssertionError("a file of type '"+k[0]+"' with CODE 0 is "+(k[2].equals("yes")?"":"no ")+"program");
		}
		copy.delete();new File(copy.getParentFile(),"._"+copy.getName()).delete();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=buildApplication(new File(dir,"HelloApp"));
		if(!MacApp68k.isApplication(app))throw new AssertionError("built file is not recognized as an application");
		notProgramsByType(dir);
		MacApp68k process=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		Thread.sleep(800);
		int[] px=process.api.quickDraw().windowPortPixels(w.record);
		int dark=0;byte[] raw=process.memory.raw();
		for(int y=0;y<px[3];y++)for(int x=0;x<px[2];x++)if(TestPixels.dark(TestPixels.rgb(process,w.record,x,y)))dark++;
		System.out.println("window "+w.width+"x"+w.height+" title='"+w.title+"' dark pixels="+dark+" instructions="+process.cpu.instructions);
		if(dark<20)throw new AssertionError("DrawString did not draw into the window");
		if(!"Hello".equals(w.title))throw new AssertionError("window title");
		// NewWindow gives a classic GrafPort on a real Mac: portBits.bounds (offset 8) is the screen in local coordinates,
		// so its top/left are minus the window's global position (HyperCard 2.2 locates its card window that way).
		int boundsTop=(short)process.memory.readWord(w.record+8),boundsLeft=(short)process.memory.readWord(w.record+10);
		System.out.println("portBits.bounds top,left="+boundsTop+","+boundsLeft+" window at "+w.left+","+w.top);
		if(boundsTop!=-w.top||boundsLeft!=-w.left)throw new AssertionError("classic portBits.bounds should be minus the window position");
		// The system's exception vectors point into the ROM with ROMBase's high word: Sierra's AGI StartSound/SoundDone glue keeps
		// its I/O Handle in vector 57 ($E4) and takes "high word equals ROMBase's" as "no sound playing" (Space Quest was silent).
		// (Other vectors may hold handlers the System Folder's extensions installed.)
		if(process.memory.readWord(0xe4)!=process.memory.readWord(0x2ae))throw new AssertionError("vector 57 = $"+Integer.toHexString(process.memory.readLong(0xe4))+" outside ROMBase's first 64 KB");
		// quit through the menu: File > Quit is item 2 of menu 1
		process.toolbox.events.postMenuSelection(1,2);
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the application did not quit: "+process.exitMessage);
		System.out.println("68K application smoke test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
