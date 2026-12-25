import java.io.File;

/**
 * QuickDraw bottleneck procedures, picture spooling, CopyDeepMask and the Disk Initialization Package. The program
 * calls DILoad/DIUnload, installs its own rectProc (counts the calls, chains to StdRect) and putPicProc (sums the bytes
 * it is handed) through SetStdProcs, then paints two rectangles, records a picture and copies a 1-bit source through a
 * half-black mask with CopyDeepMask. The counters in its A5 world and the window's pixels tell whether every call went
 * through the procedures and was still drawn. Run with a display.
 */
public class App68kBottleneckTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x3f3c,0x0002,0xa9e9,0x3f3c,0x0004,0xa9e9); // DILoad; DIUnload (Pack2)
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, plainDBox, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		// the QDProcs record at -300(A5): standard procedures, then our rectProc (index 2) and putPicProc (index 12)
		a.w(0x486d,0xfed4,0xa8ea);            // PEA -300(A5); _SetStdProcs
		a.leaPc("myRect",0);a.w(0x2b48,0xfedc); // LEA myRect(PC),A0; MOVE.L A0,-292(A5)
		a.leaPc("myPut",0);a.w(0x2b48,0xff04);  // LEA myPut(PC),A0; MOVE.L A0,-252(A5)
		a.w(0x206d,0xff5c,0x43ed,0xfed4,0x2149,0x0068); // MOVE.L window,A0; LEA -300(A5),A1; MOVE.L A1,grafProcs(A0)
		a.w(0x42ad,0xfe70,0x42ad,0xfe6c,0x426d,0xfe6a); // counters: rect calls -400, spooled bytes -404, last verb -406
		// a picture of one CopyBits from an unpacked 6000-row BitMap (rowBytes 6 < 8: 36000 bytes of bits) at -480(A5), drawn
		// into the window's top-left pixel: its data reaches the putPicProc in pieces an INTEGER byteCount can hold
		a.w(0x426d,0xfe1a);                   // CLR.W -486(A5): largest piece
		a.w(0x2b7c,0x0000,0x1000,0xfe20,0x3b7c,0x0006,0xfe24,0x42ad,0xfe26,0x3b7c,0x1770,0xfe2a,0x3b7c,0x0030,0xfe2c); // baseAddr $1000, rowBytes 6, bounds 0,0,6000,48
		a.w(0x598f);a.peaPc("bigRect");a.w(0xa8f3,0x2b5f,0xfe16); // OpenPicture(bigRect) -> -490(A5)
		a.w(0x486d,0xfe20,0x206d,0xff5c,0x4868,0x0002); // PEA bigBM; PEA portBits(window)
		a.peaPc("bigRect");a.peaPc("tinyRect");a.w(0x4267,0x42a7,0xa8ec); // CopyBits(bigBM, window, bigRect, tinyRect, srcCopy, NIL)
		a.w(0xa8f4,0x2f2d,0xfe16,0xa8f5);     // ClosePicture; KillPicture
		a.w(0x2b6d,0xfe6c,0xfe1c,0x42ad,0xfe6c); // MOVE.L -404(A5),-484(A5): its bytes; CLR.L -404(A5)
		a.peaPc("rect1");a.w(0xa8a2);         // PaintRect(rect1) -> rectProc(1)
		a.peaPc("rect2");a.peaPc("gray");a.w(0xa8a5); // FillRect(rect2, gray) -> rectProc(4)
		a.w(0x598f);a.peaPc("frame");a.w(0xa8f3,0x2b5f,0xfe64); // OpenPicture(frame) -> -412(A5): spooled through putPicProc
		a.peaPc("rect3");a.w(0xa8a2);         // PaintRect(rect3)
		a.w(0xa8f4);                          // ClosePicture
		a.w(0x206d,0xfe64,0xa025,0x2b40,0xfe60); // GetHandleSize(picture) -> -416(A5)
		// CopyDeepMask: BitMaps built at -460(A5) (source, all black) and -440(A5) (mask, left half black)
		a.leaPc("srcbits",0);a.w(0x2b48,0xfe34,0x3b7c,0x0002,0xfe38,0x42ad,0xfe3a,0x3b7c,0x0008,0xfe3e,0x3b7c,0x0010,0xfe40);
		a.leaPc("maskbits",0);a.w(0x2b48,0xfe48,0x3b7c,0x0002,0xfe4c,0x42ad,0xfe4e,0x3b7c,0x0008,0xfe52,0x3b7c,0x0010,0xfe54);
		a.w(0x486d,0xfe34,0x486d,0xfe48,0x206d,0xff5c,0x4868,0x0002); // PEA srcBM; PEA maskBM; PEA portBits(window)
		a.peaPc("bitRect");a.peaPc("bitRect");a.peaPc("dstRect");a.w(0x4267,0x42a7,0xaa51); // rects, srcCopy, no maskRgn; _CopyDeepMask
		a.w(0x3b7c,0x0001,0xfe5e);            // MOVE.W #1,-418(A5): done
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f); // WaitNextEvent(everyEvent,&event,10,nil)
		a.branch(0x60,"loop");
		// pascal rectProc(verb: GrafVerb; r: Rect): count, remember the verb word (the byte is its high half), chain to StdRect
		a.label("myRect");
		a.w(0x52ad,0xfe70,0x3b6f,0x0008,0xfe6a); // ADDQ.L #1,-400(A5); MOVE.W verb,-406(A5)
		a.w(0x3f2f,0x0008,0x2f2f,0x0006,0xa8a0); // MOVE.W verb,-(SP); MOVE.L r,-(SP); _StdRect
		a.w(0x205f,0x5c8f,0x4ed0);            // MOVE.L (SP)+,A0; ADDQ.L #6,SP; JMP (A0)
		// pascal putPicProc(dataPtr: Ptr; byteCount: INTEGER): sum the bytes, keep the last one
		a.label("myPut");
		a.w(0x302f,0x0004,0xb06d,0xfe1a,0x6f04,0x3b40,0xfe1a); // MOVE.W count,D0; CMP.W -486(A5),D0; BLE.S +4; MOVE.W D0,-486(A5)
		a.w(0x48c0,0xd1ad,0xfe6c);            // EXT.L D0; ADD.L D0,-404(A5)
		a.w(0x206f,0x0006,0xd1c0,0x1b68,0xffff,0xfe69); // MOVE.L dataPtr,A0; ADDA.L D0,A0; MOVE.B -1(A0),-407(A5)
		a.w(0x205f,0x5c8f,0x4ed0);            // MOVE.L (SP)+,A0; ADDQ.L #6,SP; JMP (A0)
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Bottleneck");
		a.label("rect1");a.w(10,10,30,50);
		a.label("rect2");a.w(40,10,50,50);
		a.label("gray");a.w(0xaa55,0xaa55,0xaa55,0xaa55);
		a.label("frame");a.w(0,0,20,30);
		a.label("rect3");a.w(0,0,10,15);
		a.label("bitRect");a.w(0,0,8,16);
		a.label("dstRect");a.w(60,20,68,36);
		a.label("bigRect");a.w(0,0,6000,48);
		a.label("tinyRect");a.w(0,0,1,1);
		a.label("srcbits");a.w(0xffff,0xffff,0xffff,0xffff,0xffff,0xffff,0xffff,0xffff);
		a.label("maskbits");a.w(0xff00,0xff00,0xff00,0xff00,0xff00,0xff00,0xff00,0xff00);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"BottleneckApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1)throw new AssertionError("the application did not finish its drawing");
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		int rectCalls=process.memory.readLong(process.a5-400),spooled=process.memory.readLong(process.a5-404),lastVerb=(short)process.memory.readWord(process.a5-406);
		int lastByte=process.memory.readByte(process.a5-407),pictureSize=process.memory.readLong(process.a5-416);
		System.out.println("rectProc calls="+rectCalls+" last verb="+lastVerb+" spooled bytes="+spooled+" last byte=$"+Integer.toHexString(lastByte)+" picture handle size="+pictureSize);
		if(rectCalls!=3)throw new AssertionError("PaintRect, FillRect and the recorded PaintRect should each reach the rectProc: "+rectCalls);
		if(lastVerb>>8!=1)throw new AssertionError("the last rectProc call was not a paint verb in the high byte (MOVE.B): $"+Integer.toHexString(lastVerb&0xffff));
		// version (2) + paintRect opcode and rect (9) + end opcode (1); the 10-byte header stays in the Handle (the program writes it itself)
		if(spooled!=12)throw new AssertionError("the putPicProc did not receive the picture's opcodes alone: "+spooled+" bytes");
		if(lastByte!=0xff)throw new AssertionError("the last spooled byte is not the end-of-picture opcode");
		int bigSpooled=process.memory.readLong(process.a5-484),largest=(short)process.memory.readWord(process.a5-486);
		System.out.println("CopyBits picture: spooled bytes="+bigSpooled+" largest piece="+largest);
		if(bigSpooled<36000)throw new AssertionError("the CopyBits picture's 36000 bytes of bits did not all reach the putPicProc: "+bigSpooled);
		if(largest<=0||largest>0x7fff)throw new AssertionError("a putPicProc piece does not fit its INTEGER byteCount: "+largest);
		if(pictureSize!=10)throw new AssertionError("a spooled picture's Handle should hold only the header: "+pictureSize);
		int painted=App68kHiddenWindowTest.pixel(process,w.record,20,20),masked=App68kHiddenWindowTest.pixel(process,w.record,22,62),unmasked=App68kHiddenWindowTest.pixel(process,w.record,34,62);
		System.out.println("pixels: painted="+Integer.toHexString(painted)+" masked copy="+Integer.toHexString(masked)+" outside mask="+Integer.toHexString(unmasked));
		if(painted!=0)throw new AssertionError("PaintRect through the rectProc did not paint");
		if(masked!=0)throw new AssertionError("CopyDeepMask did not copy the source where the mask is black");
		if(unmasked!=0xffffff)throw new AssertionError("CopyDeepMask copied where the mask is white");
		System.out.println("68K bottleneck test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
