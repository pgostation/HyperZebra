import java.io.File;

/**
 * Depth and grey through the video driver: programs of the System 6 era switch the screen with Control(cscSetMode) on
 * the driver and turn on its luminance mapping with Control(cscSetGray), bypassing SetDepth. The program here sets mode
 * $83 (8 bits), then grey mode, reads the grey flag back with Status(cscGetGray) and paints a red rectangle: the main
 * device must be 8 bits deep with csBaseAddr = its pixels, and the host must show the red as a grey (the window's own
 * pixels stay the red CLUT entry). Run with a display.
 */
public class App68kVideoModeTest {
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
		// Control(gdRefNum, cscSetMode, &page) with csMode $83
		a.leaPc("pb",0);a.w(0x317c,0xffdf,0x0018,0x317c,0x0002,0x001a); // ioRefNum -33, csCode 2
		a.peaPc("page");a.w(0x215f,0x001c);   // csParam = &page
		a.w(0xa004,0x3b40,0xff38);            // _Control; MOVE.W D0,-200(A5)
		a.leaPc("page",0);a.w(0x2b68,0x0008,0xff3c); // MOVE.L csBaseAddr(A0),-196(A5)
		// Control(gdRefNum, cscSetGray, &gray) with csMode 1
		a.leaPc("pb",0);a.w(0x317c,0x0006,0x001a);a.peaPc("gray");a.w(0x215f,0x001c);
		a.w(0xa004,0x3b40,0xff40);            // _Control; MOVE.W D0,-192(A5)
		// Status(gdRefNum, cscGetGray, &back)
		a.leaPc("pb",0);a.peaPc("back");a.w(0x215f,0x001c);
		a.w(0xa005,0x3b40,0xff42);            // _Status; MOVE.W D0,-190(A5)
		a.leaPc("back",0);a.w(0x1b50,0xff44); // MOVE.B (A0),-188(A5)
		// a red rectangle in the window
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		a.w(0x2f3c,0x0000,0x00cd,0xa862);     // ForeColor(redColor)
		a.peaPc("red");a.w(0xa8a2);           // PaintRect
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f); // WaitNextEvent; TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Video");
		a.label("red");a.w(10,10,90,90);
		a.label("pb");for(int i=0;i<25;i++)a.w(0);   // ParamBlockRec (50 bytes)
		a.label("page");a.w(0x83,0,0,0,0,0);          // VDPageInfo: csMode, csData, csPage, csBaseAddr
		a.label("gray");a.w(0x0100);                   // VDGrayRecord: csMode 1
		a.label("back");a.w(0x0000);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"VideoModeApp");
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
		int a5=process.cpu.a[5];
		int modeResult=(short)process.memory.readWord(a5-200),base=process.memory.readLong(a5-196),grayResult=(short)process.memory.readWord(a5-192),statusResult=(short)process.memory.readWord(a5-190),back=process.memory.readByte(a5-188);
		int[] frame=process.api.quickDraw().mainDeviceFrame();
		System.out.println("cscSetMode -> "+modeResult+" base $"+Integer.toHexString(base)+" (device $"+Integer.toHexString(frame[0])+", "+frame[2]+" bits); cscSetGray -> "+grayResult+"; cscGetGray -> "+statusResult+" csMode "+back);
		if(modeResult!=0)throw new AssertionError("cscSetMode failed");
		if(frame[2]!=8)throw new AssertionError("the screen did not follow cscSetMode $83 (depth "+frame[2]+")");
		if(base!=frame[0])throw new AssertionError("csBaseAddr is not the screen's pixels");
		if(grayResult!=0||statusResult!=0||back!=1)throw new AssertionError("cscSetGray / cscGetGray");
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		int buffer=App68kHiddenWindowTest.pixel(process,w.record,50,50),shown=App68kGammaTest.shown(process,w.record,50,50),white=App68kGammaTest.shown(process,w.record,150,150);
		System.out.println("red rectangle: buffer="+Integer.toHexString(buffer)+" shown="+Integer.toHexString(shown)+" white shown="+Integer.toHexString(white));
		int r=buffer>>>16&255,g=buffer>>>8&255;if(r<0x80||g>0x40)throw new AssertionError("the window's pixels are not red");
		if((shown>>>16&255)!=(shown&255)||(shown>>>8&255)!=(shown&255)||shown==0||shown==0xffffff)throw new AssertionError("the host does not show the red through the grey mapping");
		if(white!=0xffffff)throw new AssertionError("white must stay white in grey mode");
		System.out.println("68K video mode test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
