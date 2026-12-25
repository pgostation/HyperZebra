import java.io.File;

/**
 * Direct screen writes under a window become the window's pixels. HyperCard's visual effects write the new
 * card straight into the main device PixMap at the window's position and then draw fields into the window
 * port on top; a hosted window keeps a private buffer, so the device bytes written after the window's own
 * drawing must be copied into it before QuickDraw draws there again (MacAppHost.adoptDeviceWrites). Here the
 * program blackens the device bytes under the window's top-left 100x50 pixels, then erases a small rectangle
 * inside that area through QuickDraw: the buffer must hold black around the white rectangle. Run with a display.
 */
public class App68kDirectScreenTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, plainDBox, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		// the main device PixMap: base address, rowBytes and bytes per pixel
		a.w(0x42a7,0xaa2a,0x205f,0x2050);     // CLR.L -(SP); _GetMainDevice; MOVEA.L (SP)+,A0; MOVEA.L (A0),A0
		a.w(0x2068,0x0016,0x2050);            // MOVEA.L gdPMap(A0),A0; MOVEA.L (A0),A0
		a.w(0x2250);                          // MOVEA.L baseAddr(A0),A1
		a.w(0x3228,0x0004,0x0241,0x3fff);     // MOVE.W rowBytes(A0),D1; ANDI.W #$3FFF,D1
		a.w(0x3428,0x0020,0xe64a);            // MOVE.W pixelSize(A0),D2; LSR.W #3,D2 (bytes per pixel)
		a.w(0x303c,0x003b);a.label("rows");a.w(0xd2c1);a.dbra(0,"rows");        // 60 rows down: MOVE.W #59,D0; ADDA.W D1,A1; DBRA
		a.w(0x303c,0x003b);a.label("cols");a.w(0xd2c2);a.dbra(0,"cols");        // 60 pixels right
		a.w(0x3a02,0xcafc,0x0064);            // MOVE.W D2,D5; MULU #100,D5 (bytes per row of the area)
		a.w(0x363c,0x0031);                   // MOVE.W #49,D3 (50 rows)
		a.label("row");a.w(0x2449,0x3805,0x5344);              // MOVEA.L A1,A2; MOVE.W D5,D4; SUBQ.W #1,D4
		a.label("byte");a.w(0x421a);a.dbra(4,"byte");     // CLR.B (A2)+; DBRA D4 (black at 32 bits)
		a.w(0xd2c1);a.dbra(3,"row");                      // ADDA.W D1,A1; DBRA D3
		a.w(0x303c,0xffff);a.label("spin");a.dbra(0,"spin"); // let the scheduler poll adopt the writes
		a.peaPc("hole");a.w(0xa8a3);         // EraseRect((10,10,30,30)): white, through the window port
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Direct");
		a.label("hole");a.w(10,10,30,30);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"DirectScreenApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		Thread.sleep(1500);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		int[] px=process.api.quickDraw().windowPortPixels(w.record);
		int[] frame=process.api.quickDraw().mainDeviceFrame();
		int expected=frame[2]>8?0:process.api.quickDraw().mainDevicePalette()[0]; // what zero bytes mean on the device (black at 16/32 bits)
		int around=App68kHiddenWindowTest.pixel(process,w.record,50,45),hole=App68kHiddenWindowTest.pixel(process,w.record,20,20),elsewhere=App68kHiddenWindowTest.pixel(process,w.record,150,150);
		System.out.println("device depth "+frame[2]+": around hole="+Integer.toHexString(around)+" hole="+Integer.toHexString(hole)+" elsewhere="+Integer.toHexString(elsewhere)+" expected direct="+Integer.toHexString(expected));
		if(around!=expected)throw new AssertionError("direct screen writes under the window were not adopted into its buffer");
		if(hole!=0xffffff)throw new AssertionError("QuickDraw drawing after the direct writes did not win");
		if(elsewhere!=0xffffff)throw new AssertionError("pixels outside the written area changed");
		System.out.println("68K direct screen write test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
