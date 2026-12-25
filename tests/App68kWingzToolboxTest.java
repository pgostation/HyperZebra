import java.io.File;

/**
 * Toolbox details Wingz 1.0 (Informix, 1988) depends on. Run with a display.
 * <ul>
 * <li>A PixPat's patMap is a PixMap whatever bit 15 of its rowBytes says: Wingz writes a plain rowBytes 1 into the map NewPixPat
 *     made and colours each fill through the map's two-entry table (read as a 1-bit BitMap the fills came out black and white).</li>
 * <li>SetOrigin while a picture is open records the move (Origin, $000C): Wingz's page preview records the page with every chart
 *     drawn under a SetOrigin to its place, and the charts all played back at the corner.</li>
 * <li>The System's PAT# 0 has the standard patterns in Inside Macintosh's order: Wingz fills its cells with number 20, white.</li>
 * </ul>
 */
public class App68kWingzToolboxTest {
	// A5-relative storage, below QuickDraw's globals (thePort at -4)
	static final int WIN=-0x100,PIX=-0x104,PIC=-0x108,RECT=-0x110,FRAME=-0x118,TITLE=-0x11a,RGB1=-0x120,RGB2=-0x128,RGB3=-0x130,RGB4=-0x138,
		SMALL=-0x140,DONE=-0x142,TABLE=-0x148,DATA=-0x14c;
	static int d(int offset){return offset&0xffff;}
	/** LEA offset(A5),A0, then the rect's four words at (A0). */
	static void rect(Mini68kAssembler a,int offset,int top,int left,int bottom,int right){
		a.w(0x41ed,d(offset),0x30bc,top,0x317c,left,0x0002,0x317c,bottom,0x0004,0x317c,right,0x0006);
	}
	/** GetCPixel(h, v, offset(A5)). */
	static void getPixel(Mini68kAssembler a,int h,int v,int offset){a.w(0x3f3c,h,0x3f3c,v,0x486d,d(offset),0xaa17);}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                     // PEA -4(A5); _InitGraf
		rect(a,FRAME,50,50,150,250);
		a.w(0x426d,d(TITLE));                                          // CLR.W title: empty
		a.w(0x42a7,0x42a7,0x486d,d(FRAME),0x486d,d(TITLE));            // result, wStorage NIL, bounds, title
		a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7);  // visible, documentProc, behind -1, no goAway, refCon 0
		a.w(0xaa45,0x2b5f,d(WIN));                                     // _NewCWindow
		a.w(0x2f2d,d(WIN),0xa873);                                     // SetPort(window)

		// NewPixPat, then Wingz's own set-up: patMap rowBytes 1 (no PixMap flag), 8x8, 1 bit; a two-entry table red/blue; FF00FF00 rows
		a.w(0x42a7,0xaa07,0x2b5f,d(PIX));                              // CLR.L -(SP); _NewPixPat; MOVE.L (SP)+,PIX(A5)
		a.w(0x206d,d(PIX),0x2050,0x2068,0x0002,0x2050);                // A0 = patMap^ (PIX^^.patMap^)
		a.w(0x317c,0x0001,0x0004,0x4268,0x0006,0x4268,0x0008,0x317c,0x0008,0x000a,0x317c,0x0008,0x000c); // rowBytes 1, bounds (0,0,8,8)
		a.w(0x317c,0x0001,0x0020,0x317c,0x0001,0x0022,0x317c,0x0001,0x0024); // pixelSize, cmpCount, cmpSize 1
		a.w(0x2068,0x002a,0x2b48,d(TABLE),0x7018,0xa027);              // A0 = pmTable; save it; ReallocHandle(pmTable, 24) as Wingz does
		a.w(0x206d,d(TABLE),0x2050);                                   // A0 = pmTable^
		a.w(0x4290,0x4268,0x0004,0x317c,0x0001,0x0006);                // ctSeed 0, ctFlags 0, ctSize 1 (two entries)
		a.w(0x4268,0x0008,0x317c,0xffff,0x000a,0x4268,0x000c,0x4268,0x000e); // entry 0: value 0, red
		a.w(0x317c,0x0001,0x0010,0x4268,0x0012,0x4268,0x0014,0x317c,0xffff,0x0016); // entry 1: value 1, blue
		a.w(0x206d,d(PIX),0x2050,0x2068,0x0006,0x2b48,d(DATA),0x7008,0xa027); // patData: ReallocHandle 8 (NewPixPat leaves it empty)
		a.w(0x206d,d(DATA),0x2050,0x20bc,0xff00,0xff00,0x217c,0xff00,0xff00,0x0004); // rows FF 00 FF 00 FF 00 FF 00
		a.w(0x206d,d(PIX),0x2050,0x317c,0xffff,0x000e);                // patXValid = -1
		rect(a,RECT,10,10,20,20);
		a.w(0x486d,d(RECT),0x2f2d,d(PIX),0xaa0e);                      // FillCRect(rect, pixPat)
		getPixel(a,15,10,RGB1);                                        // row 10: pattern row 2 = FF, entry 1
		getPixel(a,15,11,RGB2);                                        // row 11: pattern row 3 = 00, entry 0

		// a picture of a square drawn 30,20 into a moved coordinate system
		rect(a,FRAME,0,0,100,200);
		a.w(0x42a7,0x486d,d(FRAME),0xa8f3,0x2b5f,d(PIC));             // OpenPicture(frame)
		a.w(0x3f3c,0xffe2,0x3f3c,0xffec,0xa878);                       // SetOrigin(-30, -20)
		rect(a,SMALL,0,0,10,10);
		a.w(0x486d,d(SMALL),0xa8a2);                                   // PaintRect((0,0,10,10)): port pixels (30..40, 20..30)
		a.w(0x4267,0x4267,0xa878);                                     // SetOrigin(0, 0)
		a.w(0xa8f4);                                                   // ClosePicture
		a.w(0x206d,d(WIN),0x4868,0x0010,0xa8a3);                       // EraseRect(&window^.portRect)
		a.w(0x2f2d,d(PIC),0x486d,d(FRAME),0xa8f6);                     // DrawPicture(picture, frame)
		getPixel(a,35,25,RGB3);                                        // where the square was drawn
		getPixel(a,5,5,RGB4);                                          // where it lands without the Origin opcode
		a.w(0x3b7c,0x1234,d(DONE),0xa9f4);                             // MOVE.W #$1234,DONE(A5); ExitToShell
		return a.assemble();
	}

	static String rgb(M68kMemory m,int at) throws M68kCpuException {return String.format("%04X %04X %04X",m.readWord(at),m.readWord(at+2),m.readWord(at+4));}

	public static void main(String[] args) throws Exception {
		byte[] pat=SystemResources68k.build(StackTextEncoding.ROMAN).get(ResourceFile68k.fourcc("PAT#"),0).data();
		long p20=0,p21=0,p26=0;for(int i=0;i<8;i++){p20=p20<<8|(pat[2+19*8+i]&0xff);p21=p21<<8|(pat[2+20*8+i]&0xff);p26=p26<<8|(pat[2+25*8+i]&0xff);}
		System.out.printf("PAT# 0: %d patterns, 20 = %016X, 21 = %016X, 26 = %016X%n",(pat[0]&0xff)<<8|(pat[1]&0xff),p20,p21,p26);
		if(((pat[0]&0xff)<<8|(pat[1]&0xff))!=38||p20!=0||p21!=0x8000080080000800L||p26!=0x1122448811224488L)
			throw new AssertionError("PAT# 0 should hold the 38 standard patterns in their order (20 white, 21 sparse dots, 26 diagonal lines)");

		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WingzToolboxTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5+DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		String row10=rgb(m,a5+RGB1),row11=rgb(m,a5+RGB2),moved=rgb(m,a5+RGB3),corner=rgb(m,a5+RGB4);
		System.out.println("FillCRect rows 10/11: "+row10+" / "+row11+"; picture at 35,25: "+moved+", at 5,5: "+corner);
		if(!row10.equals("0000 0000 FFFF")||!row11.equals("FFFF 0000 0000"))
			throw new AssertionError("a PixPat whose patMap lacks the PixMap flag should fill with its table's colours (blue / red), not "+row10+" / "+row11);
		if(!moved.equals("0000 0000 0000")||!corner.equals("FFFF FFFF FFFF"))
			throw new AssertionError("a square drawn after SetOrigin in an open picture should play back where it was drawn (35,25 black, 5,5 white), not "+moved+" / "+corner);
		System.out.println("68K Wingz Toolbox test passed.");
		System.exit(0);
	}
}
