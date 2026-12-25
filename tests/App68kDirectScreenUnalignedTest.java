import java.io.File;

/**
 * Direct screen writes adopted by a window that is not byte-aligned on a 1-bit screen (MacAppHost.adoptDeviceWrites).
 * MacPaint 1.5 blits its document rows into the screen memory itself; once its window was dragged off the 8-pixel grid,
 * every 32-pixel tile of the window ended inside a screen byte, the byte was taken as adopted with the tile's last pixel
 * and the next tile skipped the rest of it: each stroke lost a few pixels every 32 - vertical stripes. Here the program
 * blackens 16 screen bytes a row (x 56..183) under the top rows of a window whose content starts at x 61, and every pixel
 * of the window over them must turn black. Run with a display.
 */
public class App68kDirectScreenUnalignedTest {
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
		a.w(0x303c,0x7fff);a.label("settle");a.dbra(0,"settle"); // let the window come up before the writes
		// the main device PixMap: base address and rowBytes
		a.w(0x42a7,0xaa2a,0x205f,0x2050);     // CLR.L -(SP); _GetMainDevice; MOVEA.L (SP)+,A0; MOVEA.L (A0),A0
		a.w(0x2068,0x0016,0x2050);            // MOVEA.L gdPMap(A0),A0; MOVEA.L (A0),A0
		a.w(0x2250);                          // MOVEA.L baseAddr(A0),A1
		a.w(0x3228,0x0004,0x0241,0x3fff);     // MOVE.W rowBytes(A0),D1; ANDI.W #$3FFF,D1
		a.w(0x303c,0x003b);a.label("rows");a.w(0xd2c1);a.dbra(0,"rows");        // 60 rows down: MOVE.W #59,D0; ADDA.W D1,A1; DBRA
		a.w(0x5e49);                          // ADDQ.W #7,A1: byte 7 = x 56
		a.w(0x363c,0x0013);                   // MOVE.W #19,D3 (20 rows)
		a.label("row");a.w(0x2449,0x383c,0x000f);           // MOVEA.L A1,A2; MOVE.W #15,D4 (16 bytes)
		a.label("byte");a.w(0x14fc,0x00ff);a.dbra(4,"byte"); // MOVE.B #$FF,(A2)+ (black at 1 bit); DBRA D4
		a.w(0xd2c1);a.dbra(3,"row");                       // ADDA.W D1,A1; DBRA D3
		a.w(0x303c,0xffff);a.label("spin");a.dbra(0,"spin"); // let the scheduler poll adopt the writes
		a.peaPc("dot");a.w(0xa8a3);          // EraseRect((150,150,151,151)): QuickDraw into the window adopts what is pending
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("bounds");a.w(60,61,260,361);
		a.label("title");a.pstr("Unaligned");
		a.label("dot");a.w(150,150,151,151);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.depth","1");
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"DirectScreenUnalignedApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		Thread.sleep(2000);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		int[] frame=process.api.quickDraw().mainDeviceFrame();
		MacAppHost.HostWindow hw=MacAppHost.of(process).window(w.record);
		int left=hw.contentLeft-frame[3],top=hw.contentTop-frame[4];
		System.out.println("device depth "+frame[2]+", window content at "+left+","+top);
		if(frame[2]!=1)throw new AssertionError("expected a 1-bit screen, got "+frame[2]);
		if((left&7)==0)throw new AssertionError("the window landed byte-aligned at x "+left+": the test needs it off the 8-pixel grid");
		int y=Math.max(0,60-top)+5,from=Math.max(0,56-left),to=184-left;
		StringBuilder missing=new StringBuilder();
		for(int x=from;x<to;x++){int rgb=App68kHiddenWindowTest.pixel(process,w.record,x,y);if(!TestPixels.dark(rgb))missing.append(' ').append(x);}
		System.out.println("window x "+from+".."+(to-1)+" at row "+y+": "+Integer.toHexString(App68kHiddenWindowTest.pixel(process,w.record,from,y)));
		if(missing.length()>0)throw new AssertionError("direct screen writes not adopted at window x"+missing+" (row "+y+")");
		int below=App68kHiddenWindowTest.pixel(process,w.record,from+10,y+40);
		if(below!=0xffffff)throw new AssertionError("pixels below the written rows changed: "+Integer.toHexString(below));
		System.out.println("68K unaligned direct screen write test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
