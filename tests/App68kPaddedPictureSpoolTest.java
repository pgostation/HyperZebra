import java.io.File;

/**
 * A picture played through the port's own getPicProc whose version 2 opcodes follow NOP padding: PixelPaint Pro (like
 * Infini-D) reserves 40 bytes after the file header instead of 10, so 30 NOPs precede $0011 $02FF, and the Handle's picSize
 * (the low word of the real length) is far smaller than the picture. The spool used to take such a picture for version 1,
 * read picSize bytes only and drew nothing (PixelPaint's art disk PICTs came up as a few garbled rows). The program
 * installs a getPicProc that serves the opcodes from its own buffer (picSize says 20, the picture is 82 bytes), makes
 * a 10-byte Handle with the header and DrawPictures it; the PaintRect after the padding must reach the window. Run with a display.
 */
public class App68kPaddedPictureSpoolTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		a.w(0x486d,0xfed4,0xa8ea);            // PEA -300(A5); _SetStdProcs
		a.leaPc("myGet",0);a.w(0x2b48,0xff00); // getPicProc (index 11) at -256(A5)
		a.w(0x206d,0xff5c,0x43ed,0xfed4,0x2149,0x0068); // grafProcs(window) = -300(A5)
		a.w(0x2b7c,0x0000,0x000a,0xfe52);     // MOVE.L #10,-430(A5): the getPicProc's position (the header comes from the Handle)
		a.w(0x700a,0xa122,0x2b48,0xff58);     // MOVEQ #10,D0; _NewHandle -> A0; MOVE.L A0,-168(A5)
		a.w(0x2250);                          // MOVEA.L (A0),A1
		a.leaPc("pic",0);                     // A0 = the picture
		a.w(0x700a,0xa02e);                   // MOVEQ #10,D0; _BlockMove: header into the Handle
		a.w(0x2f2d,0xff58);a.peaPc("bounds2");a.w(0xa8f6); // DrawPicture(handle, bounds2)
		a.w(0x3b7c,0x0001,0xfe5e);            // MOVE.W #1,-418(A5): done
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f); // WaitNextEvent
		a.branch(0x60,"loop");
		// pascal getPicProc(dataPtr: Ptr; byteCount: INTEGER): copy byteCount bytes of the picture from the position at -430(A5)
		a.label("myGet");
		a.w(0x302f,0x0004,0x48c0);            // MOVE.W count,D0; EXT.L D0
		a.w(0x226f,0x0006);                   // MOVEA.L dataPtr,A1
		a.leaPc("pic",0);a.w(0xd1ed,0xfe52);  // ADDA.L -430(A5),A0
		a.w(0x2200);                          // MOVE.L D0,D1
		a.label("copy");
		a.w(0x5381);                          // SUBQ.L #1,D1
		a.branch(0x6b,"copied");              // BMI copied
		a.w(0x12d8);                          // MOVE.B (A0)+,(A1)+
		a.branch(0x60,"copy");
		a.label("copied");
		a.w(0xd1ad,0xfe52);                   // ADD.L D0,-430(A5)
		a.w(0x205f,0x5c8f,0x4ed0);            // MOVE.L (SP)+,A0; ADDQ.L #6,SP; JMP (A0)
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Padded");
		a.label("bounds2");a.w(0,0,20,30);
		a.label("pic");
		a.w(0x0014,0,0,20,30);                // picSize 20 (low word only), picFrame 0,0,20,30
		for(int i=0;i<15;i++)a.w(0);          // 30 NOP bytes
		a.w(0x0011,0x02ff,0x0c00);            // VersionOp, HeaderOp
		a.w(0xffff,0xffff,0,0,0,0,0,0,0,0,0,0); // header opcode data (24 bytes)
		a.w(0x0031,0x000a,0x000a,0x001e,0x0032); // PaintRect 10,10,30,50
		a.w(0x00ff);                          // EndPic
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable e){e.printStackTrace();System.exit(1);}
	}

	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"PaddedPictureApp");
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
		int position=process.memory.readLong(process.a5-430);
		int painted=App68kHiddenWindowTest.pixel(process,w.record,20,20),outside=App68kHiddenWindowTest.pixel(process,w.record,100,100);
		System.out.println("getPicProc position="+position+" painted="+Integer.toHexString(painted)+" outside="+Integer.toHexString(outside));
		if(position!=82)throw new AssertionError("the spool should read the whole 82-byte picture to OpEndPic, not picSize's 20: "+position);
		if(painted!=0)throw new AssertionError("the PaintRect after the NOP padding was not drawn");
		if(outside!=0xffffff)throw new AssertionError("something was drawn outside the rectangle");
		System.out.println("68K padded picture spool test passed.");
		System.exit(0);
	}
}
