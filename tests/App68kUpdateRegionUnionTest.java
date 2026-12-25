import java.io.File;

/**
 * InvalRect is a UnionRgn: the update region keeps the shape of what was invalidated, and BeginUpdate narrows the visRgn to that
 * shape (Nov 1 2026, vector_amusement1 "PUCHI-PUCHI SP"). The program paints its whole window, validates everything, invalidates
 * one pixel at the top left and a "button" at the bottom right, and answers the update with an EraseRect of a huge rectangle,
 * as the FutureBASIC runtime does. Only the two invalidated rectangles may be erased; the bounding box of the two used to be
 * the update region, and the erase wiped the picture between them (all but the bubbles right of the buttons). Run with a display.
 */
public class App68kUpdateRegionUnionTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5): the window
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		a.peaPc("huge");a.w(0xa92a);          // ValidRect(0,0,8191,8191)
		a.peaPc("pixel");a.w(0xa928);         // InvalRect(0,0,1,1)
		a.peaPc("button");a.w(0xa928);        // InvalRect(the button)
		a.w(0x2f3c,0x0000,0x00cd,0xa862);     // ForeColor(redColor)
		a.peaPc("all");a.w(0xa8a2);           // PaintRect(0,0,200,300): drawn outside the update, as a program's picture is
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x0001,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,1,nil)
		a.w(0x4a5f,0x0c6d,0x0006,0xff60);     // TST.W (SP)+; CMPI.W #updateEvt,event.what
		a.branch(0x66,"loop");
		a.w(0x2f2d,0xff62,0xa922);            // BeginUpdate(message)
		a.peaPc("huge");a.w(0xa8a3);          // EraseRect(0,0,8191,8191)
		a.w(0x2f2d,0xff62,0xa923);            // EndUpdate(message)
		a.w(0x526d,0xff48);                   // ADDQ.W #1,-184(A5): updates answered
		a.branch(0x60,"loop");
		a.label("bounds");a.w(100,100,300,400);
		a.label("title");a.pstr("Sheet");
		a.label("huge");a.w(0,0,0x1fff,0x1fff);
		a.label("pixel");a.w(0,0,1,1);
		a.label("button");a.w(180,250,195,295);
		a.label("all");a.w(0,0,200,300);
		return a.assemble();
	}

	static void expect(MacApp68k process,MacAppHost.HostWindow hw,int x,int y,int want,String what) throws Exception {
		int got=App68kPaintWhiteTest.pixel(process,hw,x,y)&0xffffff;
		if(got!=want)throw new AssertionError(String.format("%s: pixel at %d,%d is $%06X, expected $%06X",what,x,y,got,want));
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);} // the program's threads would keep the JVM up
	}
	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"UpdateUnionApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		MacAppHost.HostWindow sheet=null;
		while(System.currentTimeMillis()<deadline&&(sheet==null||!sheet.visible)){Thread.sleep(50);sheet=process.toolbox==null?null:App68kPaintWhiteTest.window(process,"Sheet");}
		if(sheet==null)throw new AssertionError("the application did not show its window: "+process.exitMessage);
		int a5=process.memory.readLong(0x904);
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&process.memory.readWord(a5-184)==0)Thread.sleep(20);
		if(process.memory.readWord(a5-184)==0)throw new AssertionError("the program got no update event");
		Thread.sleep(500);
		expect(process,sheet,150,100,0xff0000,"between the invalidated pixel and button (inside their bounding box)");
		expect(process,sheet,0,0,0xffffff,"the invalidated pixel");
		expect(process,sheet,270,190,0xffffff,"inside the invalidated button");
		expect(process,sheet,240,190,0xff0000,"left of the button");
		System.out.println("68K update region union test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
