import java.io.File;

/**
 * A compact-Macintosh program (no SIZE resource, reads ScreenRow) gets the 512x342 1-bit screen, and its classic window's
 * portBits shows the screen BitMap (QuickDraw68k.leaveToolbox). MacPaint 1.5 renders its tool cursors by storing a BitMap
 * of its own straight into the desk window's record - baseAddr and rowBytes by hand, the bounds with SetRect on
 * portBits.bounds - drawing the icon, and storing the saved screen BitMap back. Those stores must act as SetPortBits: the
 * drawing lands in the program's 16x16 buffer (not in the window), and the window draws into its own buffer again after
 * the saved BitMap is put back. Run with a display.
 */
public class App68kPokedPortBitsTest {
	static final int SAVED=-300,CURSOR=-400; // A5-relative: the saved portBits (14 bytes) and the 16x16 BitMap (32 bytes)

	static byte[] code1(){return code1(true);}
	/** readsScreenRow false: no ScreenRow read, but a loop storing through (A2) and stepping it by the compact screen's 64-byte rows instead. */
	static byte[] code1(boolean readsScreenRow){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		if(readsScreenRow)a.w(0x3038,0x0106); // MOVE.W ScreenRow,D0: steps through the screen itself (compact Mac program)
		else{a.branch(0x60,"rows");a.label("cells");a.w(0x3481,0xd4fc,0x0040);a.dbra(0,"cells");a.label("rows");} // MOVE.W D1,(A2); ADDA.W #$40,A2; DBRA D0 (Labyrinthe's maze cells)
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, documentProc, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		a.w(0x246d,0xff5c);                   // MOVEA.L -164(A5),A2
		// save the portBits the program sees (the screen BitMap)
		a.w(0x41ed,SAVED&0xffff,0x43ea,0x0002); // LEA SAVED(A5),A0; LEA portBits(A2),A1
		a.w(0x20d9,0x20d9,0x20d9,0x3091);     // MOVE.L (A1)+,(A0)+ x3; MOVE.W (A1),(A0)
		// point the port at a 16x16 BitMap of its own by storing into the record
		a.w(0x41ed,CURSOR&0xffff,0x2548,0x0002); // LEA CURSOR(A5),A0; MOVE.L A0,portBits.baseAddr(A2)
		a.w(0x357c,0x0002,0x0006);            // MOVE.W #2,portBits.rowBytes(A2)
		a.w(0x486a,0x0008,0x4267,0x4267,0x3f3c,0x0010,0x3f3c,0x0010,0xa8a7); // SetRect(portBits.bounds,0,0,16,16)
		a.peaPc("cell");a.w(0xa8a2);         // PaintRect((0,0,16,16)): into the 16x16 BitMap
		// put the saved screen BitMap back the same way
		a.w(0x43ed,SAVED&0xffff,0x41ea,0x0002); // LEA SAVED(A5),A1; LEA portBits(A2),A0
		a.w(0x20d9,0x20d9,0x20d9,0x3091);     // MOVE.L (A1)+,(A0)+ x3; MOVE.W (A1),(A0)
		a.peaPc("mark");a.w(0xa8a2);         // PaintRect((100,100,110,110)): into the window again
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Poked");
		a.label("cell");a.w(0,0,16,16);
		a.label("mark");a.w(100,100,110,110);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"PokedPortBitsApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.write(); // no SIZE resource: a program from before MultiFinder
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		Thread.sleep(1500);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(!process.compactScreen)throw new AssertionError("a ScreenRow reader without a SIZE resource should get the compact 1-bit screen");
		int a5=process.memory.readLong(0x904);
		byte[] cursor=process.memory.readBytes(a5+CURSOR,32);int black=0;for(byte b:cursor)if(b==(byte)0xff)black++;
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		int corner=TestPixels.rgb(process,w.record,5,5),mark=TestPixels.rgb(process,w.record,105,105);
		System.out.println("16x16 BitMap bytes painted "+black+"/32, window corner="+Integer.toHexString(corner)+" mark="+Integer.toHexString(mark));
		if(black!=32)throw new AssertionError("drawing through the stored BitMap did not reach the program's buffer");
		if(corner!=0xffffff)throw new AssertionError("drawing meant for the program's BitMap landed in the window");
		if(!TestPixels.dark(mark))throw new AssertionError("after the saved BitMap was stored back the port no longer draws into the window");
		// the Guided Tour's Labyrinthe reads neither ScrnBase nor ScreenRow: it ORs its cells into the screen 64 bytes a row
		File rows=new File(dir,"CompactRowsApp");
		ResourceFile68k rr=new ResourceFile68k(rows);
		rr.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rr.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1(false)));
		rr.write();
		MacApp68k stepper=MacApp68k.launch(rows,null);
		deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(stepper.toolbox==null||stepper.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(!stepper.compactScreen)throw new AssertionError("a program stepping through 64-byte screen rows without a SIZE resource should get the compact 1-bit screen");
		System.out.println("68K poked portBits test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
