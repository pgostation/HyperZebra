import java.io.File;

/**
 * A program that writes the screen memory itself gets the visRgns of the ROM's CalcVisBehind: a window's content minus the
 * structure of every visible window in front of it. PlayerPRO 4.5 draws its oscilloscope straight into the screen when the
 * window's visRgn is its portRect and pixel by pixel through PtInRgn otherwise; with the whole portRect it drew over its
 * Pattern window, About box and Help in front. Here a "Back" window is half covered by a "Front" window, the program writes
 * one byte of the screen, and Back's visRgn must leave out Front's structure (Front's own stays its portRect); once Front is
 * hidden, Back's visRgn is the whole portRect again and the part Front covered is in Back's update region. Run with a display.
 */
public class App68kCalcVisTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("back");a.peaPc("backTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x598f,0x42a7);a.peaPc("front");a.peaPc("frontTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		// one byte of the main device's pixels: the program writes the screen itself
		a.w(0x42a7,0xaa2a,0x205f,0x2050);     // CLR.L -(SP); _GetMainDevice; MOVEA.L (SP)+,A0; MOVEA.L (A0),A0
		a.w(0x2068,0x0016,0x2050,0x2250);     // MOVEA.L gdPMap(A0),A0; MOVEA.L (A0),A0; MOVEA.L baseAddr(A0),A1
		a.w(0x4211);                          // CLR.B (A1)
		a.label("wait");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x0001,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,1,nil)
		a.w(0x4a5f,0x0c6d,0x0006,0xff60);     // TST.W (SP)+; CMPI.W #updateEvt,event.what
		a.branch(0x66,"counted");
		a.w(0x2f2d,0xff62,0xa922,0x2f2d,0xff62,0xa923); // BeginUpdate(message); EndUpdate(message)
		a.label("counted");
		a.w(0x4a6d,0xff4c);                   // TST.W -180(A5): the test says when the visRgns are checked
		a.branch(0x67,"wait");
		a.w(0x2f2d,0xff54,0xa916);            // HideWindow(front)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("back");a.w(100,100,300,400);
		a.label("backTitle");a.pstr("Back");
		a.label("front");a.w(150,150,250,350);
		a.label("frontTitle");a.pstr("Front");
		return a.assemble();
	}

	static int[] bounds(MacApp68k p,int handle) throws Exception {int data=p.memory.readLong(handle);return new int[]{(short)p.memory.readWord(data+2),(short)p.memory.readWord(data+4),(short)p.memory.readWord(data+6),(short)p.memory.readWord(data+8)};}
	static int size(MacApp68k p,int handle) throws Exception {return p.memory.readWord(p.memory.readLong(handle));}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"CalcVisApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<2))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<2)throw new AssertionError("the application did not open its windows: "+process.exitMessage);
		WindowManager68k.Window back=null,front=null;
		for(WindowManager68k.Window w:process.toolbox.windows.order){if(w.title.equals("Back"))back=w;if(w.title.equals("Front"))front=w;}
		int backVis=process.memory.readLong(back.record+24),frontVis=process.memory.readLong(front.record+24);
		// the screen write is seen at a scheduler poll: Back's visRgn loses the part under Front
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&size(process,backVis)<=10)Thread.sleep(20);
		if(!front.visible)throw new AssertionError("Front was hidden before the visRgns could be checked");
		QdRegion shape=process.api.quickDraw().regionShapeOf(backVis);
		System.out.println("Back visRgn size "+size(process,backVis)+" box "+java.util.Arrays.toString(bounds(process,backVis))+", Front visRgn size "+size(process,frontVis)+" box "+java.util.Arrays.toString(bounds(process,frontVis)));
		if(size(process,backVis)<=10)throw new AssertionError("Back's visRgn still a rectangle while Front covers part of it (the program wrote the screen; device written "+process.memory.deviceWritten()+", extensions done "+MacAppHost.of(process).extensionsDone()+")");
		if(!java.util.Arrays.equals(bounds(process,backVis),new int[]{0,0,200,300}))throw new AssertionError("Back's visRgn box is not its portRect: "+java.util.Arrays.toString(bounds(process,backVis)));
		// local (h,v): Front's structure is global (149,130)-(351,251), Back's content starts at global (100,100)
		if(!shape.contains(10,10)||!shape.contains(25,60))throw new AssertionError("uncovered parts of Back left out of its visRgn");
		if(shape.contains(100,100)||shape.contains(60,40))throw new AssertionError("Front's content or title bar left in Back's visRgn");
		Thread.sleep(300); // the updates the change posted are answered by the program's loop
		int[] answered=bounds(process,process.memory.readLong(back.record+122));
		if(answered[2]>answered[0]&&answered[3]>answered[1])throw new AssertionError("Back's first update not answered: "+java.util.Arrays.toString(answered));
		if(size(process,frontVis)!=10||!java.util.Arrays.equals(bounds(process,frontVis),new int[]{0,0,100,200}))throw new AssertionError("Front's visRgn is not its portRect: size "+size(process,frontVis)+" "+java.util.Arrays.toString(bounds(process,frontVis)));
		process.memory.writeWord(process.memory.readLong(0x904)-180,1); // CurrentA5: the program may hide Front now
		// HideWindow(Front): Back is whole again, and what Front covered waits for Back's update
		deadline=System.currentTimeMillis()+15000;
		while(System.currentTimeMillis()<deadline&&front.visible)Thread.sleep(50);
		if(front.visible)throw new AssertionError("the program did not hide Front");
		Thread.sleep(300);
		System.out.println("after HideWindow: Back visRgn size "+size(process,backVis)+" box "+java.util.Arrays.toString(bounds(process,backVis))+", updateRgn "+java.util.Arrays.toString(bounds(process,process.memory.readLong(back.record+122))));
		if(size(process,backVis)!=10||!java.util.Arrays.equals(bounds(process,backVis),new int[]{0,0,200,300}))throw new AssertionError("Back's visRgn not its whole portRect after Front was hidden");
		int[] update=bounds(process,process.memory.readLong(back.record+122));
		if(update[0]>130||update[1]>149||update[2]<251||update[3]<351)throw new AssertionError("the part Front covered is not in Back's update region: "+java.util.Arrays.toString(update));
		System.out.println("68K CalcVis test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
