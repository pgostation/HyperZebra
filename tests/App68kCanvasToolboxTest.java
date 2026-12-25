import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * Toolbox details Canvas 3.5.4 (Deneba, 68K side of the fat program) depends on. Run with a display.
 * <ul>
 * <li>GetNewDialog of an item list with a picture item whose PICT does not exist leaves ResError noErr, as GetPicture of a
 *     missing resource does: Canvas's tool palettes have such items (it draws them itself) and checks ResError after
 *     GetNewDialog - resNotFound was "Error loading palette" (-192) at start-up.</li>
 * <li>CopyBits with a colour screen port's portBits (the CGrafPort field, &amp;port-&gt;portBits) as the source reads the
 *     screen - the windows on it: Canvas saves the screen under its pop-up palettes so and puts it back; read as the raw
 *     device pixels it was black, and so was the window after the palette closed.</li>
 * <li>A classic GrafPort (OpenPort) takes RGBForeColor/RGBBackColor as one of the eight classic colours and draws with them
 *     (bit 0 of fgColor/bkColor, as QuickDraw's ColorMap does): Canvas's Gradient Fill tool masks its gradient with a 1-bit
 *     OpenPort bitmap that Canvas paints under RGBForeColor(white), RGBBackColor(black) and an all-zero pen pattern - every
 *     bit set. Drawn black on white whatever the colours, the mask stayed empty and the sample "Gear" lost its blue
 *     background (white drawing on white). patOr still leaves the pattern's 0 bits alone under a black background.</li>
 * </ul>
 */
public class App68kCanvasToolboxTest {
	static void word(ByteArrayOutputStream o,int v){o.write(v>>>8);o.write(v);}

	/** GetNewDialog(128) -> -$10(A5), then ResError -> -$12(A5). */
	static byte[] dialogCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x598f,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa97c,0x2b5f,0xfff0); // GetNewDialog(128,nil,-1) -> -$10(A5)
		a.w(0x4267,0xa9af,0x3b5f,0xffee);                         // ResError -> -$12(A5)
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);
		return a.assemble();
	}
	/** An OK button and a picture item of PICT 30703, which the file does not have (Canvas's DITL 18982 has five such). */
	static byte[] ditl(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,1);
		for(int[] item:new int[][]{{120,200,140,260,4},{20,20,40,200,64}}){o.write(0);o.write(0);o.write(0);o.write(0);for(int i=0;i<4;i++)word(o,item[i]);o.write(item[4]);
			byte[] data=item[4]==4?"OK".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1):new byte[]{0x77,(byte)0xef};o.write(data.length);o.write(data,0,data.length);}
		return o.toByteArray();
	}
	static byte[] dlog(){ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,100);word(o,100);word(o,260);word(o,400);word(o,1);word(o,0);word(o,0);word(o,0);word(o,0);word(o,128);o.write(0);o.write(0);return o.toByteArray();}

	/**
	 * A window with a red rectangle at (10,10)-(30,40); an OpenCPort port; CopyBits from that port's portBits, the window's
	 * local (15,15) on the screen, to the window's (40,40); GetCPixel(42,42) -> -$40(A5), GetCPixel(15,15) -> -$48(A5).
	 */
	static byte[] screenCopyCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x41ed,0xffe0,0x30bc,0x0032,0x317c,0x0032,0x0002,0x317c,0x0096,0x0004,0x317c,0x00fa,0x0006); // bounds (50,50,150,250)
		a.w(0x426d,0xffd8);                                       // empty title
		a.w(0x42a7,0x42a7,0x486d,0xffe0,0x486d,0xffd8,0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7);
		a.w(0xaa45,0x2b5f,0xfff0,0x2f2d,0xfff0,0xa873);           // NewCWindow -> -$10(A5); SetPort
		a.w(0x41ed,0xffa8,0x30bc,0xffff,0x4268,0x0002,0x4268,0x0004,0x486d,0xffa8,0xaa14); // RGBForeColor(red)
		a.w(0x41ed,0xffc8,0x30bc,0x000a,0x317c,0x000a,0x0002,0x317c,0x001e,0x0004,0x317c,0x0028,0x0006,0x486d,0xffc8,0xa8a2); // PaintRect (10,10,30,40)
		a.w(0x41ed,0xfef0,0x30bc,0x000f,0x317c,0x000f,0x0002,0x486d,0xfef0,0xa870); // LocalToGlobal((15,15)) at -$110
		a.w(0x41ed,0xfee8,0x30ad,0xfef0,0x316d,0xfef2,0x0002);   // source rect at -$118: the point ...
		a.w(0x302d,0xfef0,0x5a40,0x3140,0x0004,0x302d,0xfef2,0x5a40,0x3140,0x0006); // ... 5 pixels square
		a.w(0x41ed,0xfee0,0x30bc,0x0028,0x317c,0x0028,0x0002,0x317c,0x002d,0x0004,0x317c,0x002d,0x0006); // (40,40,45,45) at -$120
		a.w(0x203c,0x0000,0x006c,0xa11e,0x2b48,0xff00,0x2f08,0xaa00); // NewPtr(108) -> -$100(A5); OpenCPort
		a.w(0x206d,0xff00,0x4868,0x0002,0x206d,0xfff0,0x4868,0x0002,0x486d,0xfee8,0x486d,0xfee0,0x4267,0x42a7,0xa8ec); // CopyBits(&screen port->portBits, &window->portBits, src, dst, srcCopy, NIL)
		a.w(0x2f2d,0xfff0,0xa873);                               // SetPort(window)
		a.w(0x3f3c,0x002a,0x3f3c,0x002a,0x486d,0xffc0,0xaa17);    // GetCPixel(42,42) -> -$40
		a.w(0x3f3c,0x000f,0x3f3c,0x000f,0x486d,0xffb8,0xaa17);    // GetCPixel(15,15) -> -$48
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);
		return a.assemble();
	}

	/**
	 * OpenPort; a cleared 1-bit 32x16 bitmap (SetPortBits); RGBForeColor(white), RGBBackColor(black), PenPat(all zeros),
	 * PaintRect of the whole bitmap: its first and last longs -> -$44/-$48(A5). Then a second cleared bitmap painted the same
	 * way in patOr: first long -> -$4C. GetForeColor -> -$98, GetBackColor -> -$90, the port's fgColor/bkColor -> -$A0/-$A4.
	 */
	static byte[] classicMaskCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x203c,0x0000,0x006c,0xa11e,0x2b48,0xff00,0x2f08,0xa86f); // NewPtr(108) -> -$100(A5); OpenPort
		a.w(0x203c,0x0000,0x0040,0xa31e,0x2b48,0xffd0);           // NewPtrClear(64): bitmap at -$30 ...
		a.w(0x3b7c,0x0004,0xffd4,0x42ad,0xffd6,0x3b7c,0x0010,0xffda,0x3b7c,0x0020,0xffdc); // ... rowBytes 4, bounds (0,0,16,32)
		a.w(0x486d,0xffd0,0xa875);                               // SetPortBits
		a.w(0x3b7c,0xffff,0xffa0,0x3b7c,0xffff,0xffa2,0x3b7c,0xffff,0xffa4,0x486d,0xffa0,0xaa14); // RGBForeColor(white)
		a.w(0x42ad,0xff98,0x426d,0xff9c,0x486d,0xff98,0xaa15);   // RGBBackColor(black)
		a.w(0x42ad,0xff90,0x42ad,0xff94,0x486d,0xff90,0xa89d);   // PenPat(all zeros)
		a.w(0x486d,0xffd6,0xa8a2);                               // PaintRect(bounds)
		a.w(0x206d,0xffd0,0x2b50,0xffbc,0x2b68,0x003c,0xffb8);   // first long -> -$44, last long -> -$48
		a.w(0x203c,0x0000,0x0040,0xa31e,0x2b48,0xff80);           // a second cleared bitmap at -$80 ...
		a.w(0x3b7c,0x0004,0xff84,0x42ad,0xff86,0x3b7c,0x0010,0xff8a,0x3b7c,0x0020,0xff8c,0x486d,0xff80,0xa875);
		a.w(0x3f3c,0x0009,0xa89c,0x486d,0xff86,0xa8a2);          // ... PenMode(patOr); PaintRect
		a.w(0x206d,0xff80,0x2b50,0xffb4);                         // first long -> -$4C
		a.w(0x486d,0xff68,0xaa19,0x486d,0xff70,0xaa1a);          // GetForeColor -> -$98, GetBackColor -> -$90
		a.w(0x206d,0xff00,0x2b68,0x0050,0xff60,0x2b68,0x0054,0xff5c); // fgColor -> -$A0, bkColor -> -$A4
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		MacApp68k p=App68kSoftWindowsToolboxTest.launch("CanvasDialogResErrorTest",dialogCode(),new Object[][]{{"DLOG",128,dlog()},{"DITL",128,ditl()}});
		p.thread.join(30000);
		M68kMemory m=p.memory;int a5=p.a5;
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("did not reach the end: "+p.exitMessage);
		int dialog=m.readLong(a5-0x10),error=(short)m.readWord(a5-0x12);
		System.out.printf("GetNewDialog with a missing picture item: dialog $%X, ResError %d%n",dialog,error);
		if(dialog==0)throw new AssertionError("GetNewDialog should make the dialog");
		if(error!=0)throw new AssertionError("a picture item whose PICT is missing should leave ResError noErr (GetPicture's rule), not "+error);

		p=App68kSoftWindowsToolboxTest.launch("CanvasScreenCopyTest",screenCopyCode(),new Object[0][]);
		p.thread.join(30000);
		m=p.memory;a5=p.a5;
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("did not reach the end: "+p.exitMessage);
		int copied=App68kSoftWindowsToolboxTest.rgb(m,a5-0x40),original=App68kSoftWindowsToolboxTest.rgb(m,a5-0x48);
		System.out.printf("window pixel %06X; copied from the screen through the screen port's portBits: %06X%n",original,copied);
		if(original!=0xff0000)throw new AssertionError("the window's red rectangle was not drawn");
		if(copied!=0xff0000)throw new AssertionError("CopyBits from a colour screen port's portBits should read the window on the screen (red), not "+String.format("%06X",copied));

		p=App68kSoftWindowsToolboxTest.launch("CanvasClassicMaskTest",classicMaskCode(),new Object[0][]);
		p.thread.join(30000);
		m=p.memory;a5=p.a5;
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("did not reach the end: "+p.exitMessage);
		int first=m.readLong(a5-0x44),last=m.readLong(a5-0x48),or=m.readLong(a5-0x4c),fgColor=m.readLong(a5-0xa0),bkColor=m.readLong(a5-0xa4);
		int fore=App68kSoftWindowsToolboxTest.rgb(m,a5-0x98),back=App68kSoftWindowsToolboxTest.rgb(m,a5-0x90);
		System.out.printf("classic port: fgColor %d bkColor %d (GetForeColor %06X, GetBackColor %06X); zero pattern painted: %08X..%08X, in patOr: %08X%n",fgColor,bkColor,fore,back,first,last,or);
		if(fgColor!=30||bkColor!=33)throw new AssertionError("RGBForeColor(white)/RGBBackColor(black) in a GrafPort should set fgColor whiteColor (30) and bkColor blackColor (33), not "+fgColor+"/"+bkColor);
		if(fore!=0xffffff||back!=0)throw new AssertionError(String.format("GetForeColor/GetBackColor should give the GrafPort's colours back (FFFFFF/000000), not %06X/%06X",fore,back));
		if(first!=-1||last!=-1)throw new AssertionError(String.format("a zero pattern under a black background should set every bit of the 1-bit bitmap, not %08X..%08X",first,last));
		if(or!=0)throw new AssertionError(String.format("patOr should leave the pattern's 0 bits alone whatever the background colour, not %08X",or));
		System.out.println("68K Canvas Toolbox test passed.");
		System.exit(0);
	}
}
