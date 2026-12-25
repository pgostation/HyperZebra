import java.io.File;

/**
 * What a window gets back when it comes into view again, and what HideControl leaves to update - HyperCard's script window
 * grew darker letters at every switch between it and the card window (Oct 31 2026):
 * (1) the part of "Back" that "Front" covered is erased when Back is brought to the front, as PaintOne erases it, by the
 * BeginUpdate of the update that follows (Back answers it with BeginUpdate/EndUpdate alone, as if it drew nothing): white
 * there, while the part never covered keeps the red Back painted. Before, the buffer kept its pixels and a program that
 * draws its text over what is there (TEUpdate never erases) drew its smoothed letters over themselves.
 * (2) HideControl erases and invalidates the control's rectangle only (IM I-322): a scroll bar hidden and its rectangle then
 * validated - what HyperCard does at each deactivate - leaves no update, and the red beside it stays. The 4 pixels round
 * every control used to stay invalid and made one update of the whole window. Run with a display.
 */
public class App68kExposeEraseTest {
	/** WaitNextEvent once; an update event is answered with BeginUpdate/EndUpdate, counted in -184(A5) when it is Back's. */
	static void eventStep(Mini68kAssembler a,String id){
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x0001,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,1,nil)
		a.w(0x4a5f,0x0c6d,0x0006,0xff60);     // TST.W (SP)+; CMPI.W #updateEvt,event.what
		a.branch(0x66,"done"+id);
		a.w(0x2f2d,0xff62,0xa922,0x2f2d,0xff62,0xa923); // BeginUpdate(message); EndUpdate(message)
		a.w(0x202d,0xff62,0xb0ad,0xff5c);     // MOVE.L message,D0; CMP.L back,D0
		a.branch(0x66,"done"+id);
		a.w(0x526d,0xff48);                   // ADDQ.W #1,-184(A5)
		a.label("done"+id);
	}
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("back");a.peaPc("backTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5): back
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(back)
		a.w(0x2f3c,0x0000,0x00cd,0xa862);     // ForeColor(redColor)
		a.peaPc("all");a.w(0xa8a2);           // PaintRect(0,0,200,300)
		a.w(0x42a7,0x2f2d,0xff5c);a.peaPc("ctlRect");a.peaPc("empty");
		a.w(0x3f3c,0x0100,0x4267,0x4267,0x3f3c,0x000a,0x3f3c,0x0010,0x42a7,0xa954,0x2b5f,0xff50); // NewControl(back, visible scrollBarProc 0..10) -> -176(A5)
		a.w(0x598f,0x42a7);a.peaPc("front");a.peaPc("frontTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5): front
		a.label("phase1");                    // until the test sets -180(A5)
		eventStep(a,"1");
		a.w(0x4a6d,0xff4c);a.branch(0x67,"phase1"); // TST.W -180(A5); BEQ phase1
		a.w(0x2f2d,0xff5c,0xa920);            // BringToFront(back)
		a.label("phase2");                    // until the test sets -180(A5) to 2
		eventStep(a,"2");
		a.w(0x0c6d,0x0002,0xff4c);a.branch(0x66,"phase2"); // CMPI.W #2,-180(A5); BNE phase2
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(back)
		a.w(0x2f2d,0xff50,0xa958);            // HideControl(control)
		a.peaPc("ctlRect");a.w(0xa92a);       // ValidRect(the control's rectangle), as HyperCard does after hiding its scroll bars
		a.w(0x3b6d,0xff48,0xff44);            // MOVE.W -184(A5),-188(A5): Back's updates so far
		a.w(0x3b7c,0x0003,0xff4c);            // MOVE.W #3,-180(A5): hidden
		a.label("loop");
		eventStep(a,"3");
		a.branch(0x60,"loop");
		a.label("back");a.w(100,100,300,400);
		a.label("backTitle");a.pstr("Back");
		a.label("front");a.w(150,150,250,350);
		a.label("frontTitle");a.pstr("Front");
		a.label("all");a.w(0,0,200,300);
		a.label("ctlRect");a.w(10,270,190,286);
		a.label("empty");a.pstr("");
		return a.assemble();
	}

	static int rgb(MacApp68k process,MacAppHost.HostWindow hw,int x,int y) throws Exception {return App68kPaintWhiteTest.pixel(process,hw,x,y)&0xffffff;}
	static void expect(MacApp68k process,MacAppHost.HostWindow hw,int x,int y,int want,String what) throws Exception {
		int got=rgb(process,hw,x,y);if(got!=want)throw new AssertionError(String.format("%s: Back's pixel at %d,%d is $%06X, expected $%06X",what,x,y,got,want));
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);} // the program's threads would keep the JVM up
	}
	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"ExposeEraseApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||App68kPaintWhiteTest.window(process,"Front")==null||!App68kPaintWhiteTest.window(process,"Front").visible))Thread.sleep(50);
		MacAppHost.HostWindow back=process.toolbox==null?null:App68kPaintWhiteTest.window(process,"Back");
		if(back==null||App68kPaintWhiteTest.window(process,"Front")==null)throw new AssertionError("the application did not show its windows: "+process.exitMessage);
		Thread.sleep(1000); // the first updates answered
		if(back.imageDepth!=32)throw new AssertionError("expected 32-bit window buffers, got "+back.imageDepth);
		expect(process,back,150,100,0xff0000,"Back's first update must not erase what the program painted before it");
		int a5=process.memory.readLong(0x904);
		// (1) Back in front again: the part Front's structure covered (local 49..251 x 30..151) is erased by the update
		process.memory.writeWord(a5-180,1);
		Thread.sleep(1000);
		expect(process,back,150,100,0xffffff,"the part Front covered, after Back's update");
		expect(process,back,150,10,0xff0000,"a part above Front's title bar");
		expect(process,back,260,100,0xff0000,"a part right of Front");
		// (2) HideControl, then ValidRect of the control's rectangle: no update left, nothing round the control erased
		process.memory.writeWord(a5-180,2);
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&process.memory.readWord(a5-180)!=3)Thread.sleep(20);
		if(process.memory.readWord(a5-180)!=3)throw new AssertionError("the program did not hide its scroll bar");
		Thread.sleep(500);
		if(process.memory.readWord(a5-184)!=process.memory.readWord(a5-188))throw new AssertionError("Back got an update after HideControl + ValidRect of the control's rectangle");
		expect(process,back,278,100,0xffffff,"inside the hidden scroll bar");
		expect(process,back,268,100,0xff0000,"two pixels left of the hidden scroll bar");
		System.out.println("68K expose erase test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
