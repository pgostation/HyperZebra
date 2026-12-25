import java.io.File;
import java.nio.file.Files;

/**
 * Text styles through the QuickDraw traps of a hosted application: TextFace sets the port's txFace (a Style byte - the
 * word read that dropped every style), DrawString synthesizes the face on an installed strike (outline hollows the
 * glyph, clearing its inside even over black, and widens the advance), TextWidth/GetFontInfo report the styled widths and RealFont tells strikes from scaled
 * sizes. Uses the synthetic "Zebra Test" suitcase of InstalledFonts68kTest (solid-block glyphs) under -Dhz68k.fonts.
 * Run with a display.
 */
public class App68kTextStyleTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		a.w(0x3f3c,3000,0xa887);              // TextFont(3000)
		a.w(0x3f3c,12,0xa88a);                // TextSize(12)
		a.w(0x3f3c,0,0xa888);                 // TextFace(plain)
		a.w(0x3f3c,10,0x3f3c,30,0xa893);      // MoveTo(10,30)
		a.peaPc("text");a.w(0xa884);          // DrawString("A")
		a.w(0x4267);a.peaPc("text");a.w(0x3f3c,1,0x3f3c,1,0xa886);a.w(0x3b5f,0xff38); // TextWidth(text,1,1) -> -200(A5): byte 1 of the Pascal string
		a.w(0x3f3c,8,0xa888);                 // TextFace(outline)
		a.w(0x3f3c,10,0x3f3c,60,0xa893);      // MoveTo(10,60)
		a.peaPc("text");a.w(0xa884);          // DrawString("A")
		a.w(0x4267);a.peaPc("text");a.w(0x3f3c,1,0x3f3c,1,0xa886);a.w(0x3b5f,0xff3a); // TextWidth -> -198(A5)
		a.w(0x486d,0xff20,0xa88b);            // GetFontInfo(-224(A5))
		a.w(0x4267,0x3f3c,3000,0x3f3c,12,0xa902);a.w(0x3b5f,0xff3c); // RealFont(3000,12) -> -196(A5)
		a.w(0x4267,0x3f3c,3000,0x3f3c,24,0xa902);a.w(0x3b5f,0xff3e); // RealFont(3000,24) -> -194(A5)
		a.w(0x3f3c,0,0xa888);                 // TextFace(plain)
		a.w(0x3f3c,24,0xa88a);                // TextSize(24): scaled from the 12 strike
		a.w(0x3f3c,10,0x3f3c,110,0xa893);     // MoveTo(10,110)
		a.peaPc("text");a.w(0xa884);          // DrawString("A")
		a.w(0x4267);a.peaPc("text");a.w(0x3f3c,1,0x3f3c,1,0xa886);a.w(0x3b5f,0xff40); // TextWidth -> -192(A5)
		a.peaPc("black");a.w(0xa8a2);         // PaintRect(black): a black card picture under a transparent field
		a.w(0x3f3c,12,0xa88a);                // TextSize(12)
		a.w(0x3f3c,8,0xa888);                 // TextFace(outline), srcOr
		a.w(0x3f3c,40,0x3f3c,150,0xa893);     // MoveTo(40,150)
		a.peaPc("text");a.w(0xa884);          // DrawString("A")
		a.w(0x3f3c,16,0xa888);                // TextFace(shadow)
		a.w(0x3f3c,50,0x3f3c,150,0xa893);     // MoveTo(50,150)
		a.peaPc("text");a.w(0xa884);          // DrawString("A")
		a.w(0x4267);a.peaPc("text");a.w(0x3f3c,1,0x3f3c,1,0xa886);a.w(0x3b5f,0xff42); // TextWidth -> -190(A5): all drawn
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x302d,0xff60,0x0c40,0x0003);a.branch(0x67,"quit"); // keyDown quits
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);                          // ExitToShell
		a.label("bounds");a.w(60,60,260,360);
		a.label("black");a.w(130,30,160,70);
		a.label("title");a.pstr("Styles");
		a.label("text");a.pstr("A");
		return a.assemble();
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	static boolean dark(MacApp68k p,int record,int x,int y) throws Exception {return TestPixels.dark(TestPixels.rgb(p,record,x,y));}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
	}

	static void run() throws Exception {
		File fonts=Files.createTempDirectory("hz68kstyle").toFile();
		InstalledFonts68kTest.writeSuitcase(new File(fonts,"Zebra Test"),
			new ResourceFile68k.Resource(ResourceFile68k.fourcc("FOND"),3000,"Zebra Test",0,InstalledFonts68kTest.fond(3000,new int[][]{{12,0,3001}})),
			new ResourceFile68k.Resource(ResourceFile68k.fourcc("NFNT"),3001,null,0,InstalledFonts68kTest.nfnt()));
		System.setProperty("hz68k.fonts",fonts.getPath());InstalledFonts68k.reload();
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=buildApplication(new File(dir,"TextStyleApp"));
		MacApp68k process=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.cpu.a[5]-190)==0))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		Thread.sleep(300);
		int a5=process.cpu.a[5],record=process.toolbox.windows.order.get(0).record;
		int plainWidth=process.memory.readWord(a5-200),outlineWidth=process.memory.readWord(a5-198),scaledWidth=process.memory.readWord(a5-192);
		int real12=process.memory.readWord(a5-196)>>8&0xff,real24=process.memory.readWord(a5-194)>>8&0xff;
		int[] info={process.memory.readWord(a5-224),process.memory.readWord(a5-222),process.memory.readWord(a5-220),process.memory.readWord(a5-218)};
		System.out.println("TextWidth plain "+plainWidth+" outline "+outlineWidth+" scaled 24 "+scaledWidth+"; RealFont 12 "+real12+" 24 "+real24+"; FontInfo "+java.util.Arrays.toString(info));
		if(plainWidth!=3||outlineWidth!=4)throw new AssertionError("TextWidth: plain A is 3 px, outlined 4 (face reaches the port as a byte)");
		if(scaledWidth!=6)throw new AssertionError("TextWidth at 24 (scaled from 12) should be 6: "+scaledWidth);
		if(real12!=1||real24!=0)throw new AssertionError("RealFont: 12 is a strike, 24 is scaled");
		if(info[0]!=11||info[1]!=3||info[2]!=5)throw new AssertionError("GetFontInfo in outline: ascent 11, descent 3, widMax 4+1: "+java.util.Arrays.toString(info));
		// plain A: a solid 3x14 block from (10,19) to (12,32)
		if(!dark(process,record,11,25)||!dark(process,record,10,19)||!dark(process,record,12,32)||dark(process,record,13,25)||dark(process,record,9,25))throw new AssertionError("plain A should be a solid block at 10..12 x 19..32");
		// outlined A: its rim (9..13 x 48..63), interior clear
		if(dark(process,record,11,55)||!dark(process,record,9,55)||!dark(process,record,13,55)||!dark(process,record,11,48)||!dark(process,record,11,63)||dark(process,record,11,50))throw new AssertionError("outlined A should be hollow with a one-pixel rim");
		// scaled A at 24: a 6x28 block from (10,88) to (15,115)
		if(!dark(process,record,10,88)||!dark(process,record,15,115)||dark(process,record,16,100)||dark(process,record,12,87))throw new AssertionError("A at 24 should be the 12 strike doubled: 6x28 block at 10..15 x 88..115");
		// hollow text over black (srcOr): the rim is black like the picture, the inside is cleared to the background
		if(dark(process,record,41,145)||!dark(process,record,45,145)||dark(process,record,51,145)||!dark(process,record,35,145))throw new AssertionError("outlined/shadowed A over black should show a white inside");
		process.toolbox.events.postKey(EventManager68k.KEY_DOWN,12,'q',0);
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the application did not quit: "+process.exitMessage);
		hugeRunDrawsNothing();
		System.out.println("68K text style test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
	/**
	 * A run too large for memory draws nothing instead of stopping the program: F/A-18 Hornet Classic once asked for one
	 * letter in bold outline at 8924 points (an 11158 x 8927 coverage image and its int arrays: the Java heap ran out).
	 */
	static void hugeRunDrawsNothing(){
		java.awt.Font huge=new java.awt.Font(java.awt.Font.SANS_SERIF,java.awt.Font.PLAIN,8924);
		StyledFont68k styled=new StyledFont68k(huge,TextStyle68k.BOLD|TextStyle68k.OUTLINE);
		java.awt.image.BufferedImage plain=styled.coverage("A",false),smooth=styled.coverage("A",true),zoomed=styled.coverage("A",false,4);
		if(plain.getWidth()*plain.getHeight()!=1||smooth.getWidth()*smooth.getHeight()!=1||zoomed.getWidth()*zoomed.getHeight()!=1)
			throw new AssertionError("a run of more than "+StyledFont68k.MAX_PIXELS+" pixels draws nothing");
		java.awt.image.BufferedImage normal=new StyledFont68k(huge.deriveFont(48f),TextStyle68k.OUTLINE).coverage("A",true,4);
		if(normal.getWidth()<100||normal.getHeight()<100)throw new AssertionError("a 48-point run at four times the size is drawn: "+normal.getWidth()+"x"+normal.getHeight());
	}
}
