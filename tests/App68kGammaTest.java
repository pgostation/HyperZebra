import java.io.File;

/**
 * Gamma fades: games darken the screen by scaling the video driver's gamma table (Status cscGetGamma for the current
 * table, Control cscSetGamma with a scaled copy), and put the original back afterwards. The program here opens a white
 * window, fetches the driver's table (which must be a linear 8-bit table), installs a half-brightness table for about
 * three seconds and then restores the original: the host must show the window mid-grey meanwhile and white again at
 * the end, the window's own pixels staying white throughout. Run with a display.
 */
public class App68kGammaTest {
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
		// Status(gdRefNum, cscGetGamma, &rec): the driver's current table
		a.leaPc("pb",0);a.w(0x317c,0xffdf,0x0018,0x317c,0x0008,0x001a); // ioRefNum -33 (the main screen's video driver), csCode 8
		a.peaPc("rec");a.w(0x215f,0x001c);    // csParam = &rec
		a.w(0xa005,0x3b40,0xff38);            // _Status; MOVE.W D0,-200(A5)
		// a private copy of it (the driver's storage is what cscSetGamma overwrites, as on a real Mac: games copy before scaling)
		a.leaPc("rec",0);a.w(0x2050);a.leaPc("orig",1);a.w(0x203c,0x0000,0x010c,0xa02e); // MOVEA.L rec.csGTable,A0; LEA orig,A1; MOVE.L #268,D0; _BlockMove
		a.leaPc("orig",0);a.w(0x2b48,0xff3c); // MOVE.L A0,-196(A5)
		// a half-brightness table: one 8-bit channel, entry i = i/2
		a.leaPc("tbl",0);a.w(0x43e8,0x000c,0x7000); // LEA 12(A0),A1; MOVEQ #0,D0
		a.label("fill");a.w(0x3200,0xe249,0x12c1,0x5240,0x0c40,0x0100);a.branch(0x66,"fill"); // MOVE.W D0,D1; LSR.W #1,D1; MOVE.B D1,(A1)+; ADDQ.W #1,D0; CMPI.W #256,D0; BNE
		// Control(gdRefNum, cscSetGamma, &rec) with the half table
		a.leaPc("rec",0);a.peaPc("tbl");a.w(0x209f);           // rec.csGTable = tbl
		a.leaPc("pb",0);a.w(0x317c,0x0004,0x001a,0xa004);     // csCode 4; _Control
		a.w(0x3b40,0xff40);                   // MOVE.W D0,-192(A5)
		a.w(0x3e3c,0x003b);                   // MOVE.W #59,D7: about three seconds of WaitNextEvent(sleep 3)
		a.label("loop1");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x0003,0x42a7,0xa860,0x4a5f); // WaitNextEvent(everyEvent,&event,3,nil); TST.W (SP)+
		a.dbra(7,"loop1");
		// the original table back
		a.leaPc("rec",0);a.w(0x20ad,0xff3c);  // rec.csGTable = saved pointer
		a.leaPc("pb",0);a.w(0xa004,0x3b40,0xff44); // _Control (csCode still 4); MOVE.W D0,-188(A5)
		a.label("loop2");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f);
		a.branch(0x60,"loop2");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Gamma");
		a.label("pb");for(int i=0;i<25;i++)a.w(0);   // ParamBlockRec (50 bytes)
		a.label("rec");a.w(0,0);                       // VDGammaRecord: csGTable
		a.label("tbl");a.w(0,0,0,1,256,8);for(int i=0;i<128;i++)a.w(0); // GammaTbl: version, type, formulaSize, chanCnt 1, dataCnt 256, dataWidth 8, data
		a.label("orig");for(int i=0;i<134;i++)a.w(0);   // the driver's table as found (268 bytes)
		return a.assemble();
	}

	/** The host's display copy of the window (what the user sees) at {@code x,y}, refreshed on the EDT. */
	static int shown(final MacApp68k p,final int record,final int x,final int y) throws Exception {
		final int[] out=new int[1];
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){MacAppHost.HostWindow hw=MacAppHost.of(p).window(record);MacAppHost.of(p).refreshDisplay(hw);out[0]=hw.display.getRGB(x,y)&0xffffff;}});
		return out[0];
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"GammaApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		// the fade goes at the 68K program's own pace, and pending events shorten its WaitNextEvent calls: caught when it starts
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&process.api.quickDraw().gammaLookup()==null)Thread.sleep(5);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		Thread.sleep(50); // _Control has returned its result
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		int a5=process.cpu.a[5];
		int statusResult=(short)process.memory.readWord(a5-200),table=process.memory.readLong(a5-196),controlResult=(short)process.memory.readWord(a5-192);
		System.out.println("cscGetGamma -> "+statusResult+" table $"+Integer.toHexString(table)+"; cscSetGamma -> "+controlResult);
		if(statusResult!=0||table==0)throw new AssertionError("cscGetGamma must hand out the driver's table");
		if(process.memory.readWord(table+6)!=1||process.memory.readWord(table+8)!=256||process.memory.readWord(table+10)!=8)throw new AssertionError("the default table (copied) is one 8-bit channel of 256 entries");
		for(int i=0;i<256;i++)if((process.memory.readByte(table+12+i)&0xff)!=i)throw new AssertionError("the default table is linear (entry "+i+")");
		if(controlResult!=0)throw new AssertionError("cscSetGamma failed: "+controlResult);
		int buffer=App68kHiddenWindowTest.pixel(process,w.record,100,100),shown=shown(process,w.record,100,100);
		System.out.println("during the fade: buffer="+Integer.toHexString(buffer)+" shown="+Integer.toHexString(shown));
		if(buffer!=0xffffff)throw new AssertionError("the gamma table changed the window's pixels");
		if(shown!=0x7f7f7f)throw new AssertionError("the host does not show the window through the half-brightness table");
		int[] lut=process.api.quickDraw().gammaLookup();if(lut==null||lut[255]!=127||lut[256+200]!=100||lut[512]!=0)throw new AssertionError("gamma lookup");
		// the original table restored: white again
		deadline=System.currentTimeMillis()+15000;
		while(System.currentTimeMillis()<deadline&&process.api.quickDraw().gammaLookup()!=null)Thread.sleep(100);
		int restoreResult=(short)process.memory.readWord(a5-188);
		if(process.api.quickDraw().gammaLookup()!=null)throw new AssertionError("the original table was not restored (result "+restoreResult+")");
		Thread.sleep(300);shown=shown(process,w.record,100,100);
		System.out.println("after the fade: shown="+Integer.toHexString(shown)+" restore -> "+restoreResult);
		if(restoreResult!=0)throw new AssertionError("restoring the table failed: "+restoreResult);
		if(shown!=0xffffff)throw new AssertionError("the window is not white again after the fade");
		System.out.println("68K gamma fade test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
