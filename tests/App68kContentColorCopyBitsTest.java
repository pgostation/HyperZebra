import java.io.File;

/**
 * CopyBits under a window whose 'wctb' content colour is not white copies a colour source unchanged (srcCopy, black
 * foreground). The content colour is the Window Manager's erase colour; colorizing by it (QuickDraw68k.colorizingInks)
 * darkened ウルティメイト・スペル's battle scene: its battle dialog (dctb, purple content) is the port while it restores
 * sprite rectangles from 32-bit scene buffers with srcCopy. Run with a display.
 */
public class App68kContentColorCopyBitsTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                // PEA -4(A5); _InitGraf
		a.w(0x42a7,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xaa46,0x2b5f,0xfff0); // GetNewCWindow(128, NIL, -1) -> -$10(A5): window A (wctb 128)
		// window B at (200,300,300,500), no colour table
		a.w(0x41ed,0xffe0,0x30bc,0x00c8,0x317c,0x012c,0x0002,0x317c,0x012c,0x0004,0x317c,0x01f4,0x0006);
		a.w(0x426d,0xffd8);                                       // CLR.W -$28(A5): an empty title
		a.w(0x42a7,0x42a7,0x486d,0xffe0,0x486d,0xffd8);           // result, wStorage NIL, bounds, title
		a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7); // visible, documentProc, behind -1, goAway FALSE, refCon 0
		a.w(0xaa45,0x2b5f,0xffec);                                // _NewCWindow -> -$14(A5): window B
		a.w(0x2f2d,0xffec,0xa873);                                // SetPort(B)
		a.w(0x41ed,0xffa8,0x30bc,0x3333,0x317c,0x6666,0x0002,0x317c,0x9999,0x0004,0x486d,0xffa8,0xaa14); // RGBForeColor($3333,$6666,$9999)
		a.w(0x41ed,0xffc8,0x30bc,0x000a,0x317c,0x000a,0x0002,0x317c,0x0014,0x0004,0x317c,0x0014,0x0006); // (10,10,20,20) at -$38(A5)
		a.w(0x486d,0xffc8,0xa8a2);                                // PaintRect
		a.w(0x41ed,0xffa8,0x4250,0x4268,0x0002,0x4268,0x0004,0x486d,0xffa8,0xaa14); // RGBForeColor(black)
		a.w(0x41ed,0xffd0,0x30bc,0x001e,0x317c,0x001e,0x0002,0x317c,0x0028,0x0004,0x317c,0x0028,0x0006); // (30,30,40,40) at -$30(A5)
		a.w(0x2f2d,0xfff0,0xa873);                                // SetPort(A): the purple-content window is the port
		// CopyBits(&B->portBits, &B->portBits, (10,10,20,20), (30,30,40,40), srcCopy, NIL)
		a.w(0x206d,0xffec,0x4868,0x0002,0x206d,0xffec,0x4868,0x0002,0x486d,0xffc8,0x486d,0xffd0,0x3f3c,0x0000,0x42a7,0xa8ec);
		a.w(0x2f2d,0xffec,0xa873);                                // SetPort(B)
		a.w(0x3f3c,0x0023,0x3f3c,0x0023,0x486d,0xffc0,0xaa17);    // GetCPixel(35, 35, -$40(A5))
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);                         // MOVE.W #$1234,-$50(A5); ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"ContentColorCopyBitsTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		// WIND 128: (50,50,150,250), documentProc, visible, no close box, empty title
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),128,null,0,new byte[]{0,50,0,50,0,(byte)150,0,(byte)250,0,0,1,0,0,0,0,0,0,0,0,0}));
		// wctb 128: one entry, wContentColor = $5BEB $0799 $86D7 (the battle dialog's dctb colour)
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("wctb"),128,null,0,new byte[]{0,0,0,0,0,0,0,0,0,0,0x5b,(byte)0xeb,0x07,(byte)0x99,(byte)0x86,(byte)0xd7}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		int window=m.readLong(a5-0x10);
		int red=m.readWord(a5-0x40),green=m.readWord(a5-0x3e),blue=m.readWord(a5-0x3c);
		System.out.printf("window A rgbBkColor %04X %04X %04X; pixel copied in srcCopy under it: %04X %04X %04X%n",
			m.readWord(window+42),m.readWord(window+44),m.readWord(window+46),red,green,blue);
		if(red>>>8!=0x33||green>>>8!=0x66||blue>>>8!=0x99)
			throw new AssertionError("CopyBits srcCopy with a wctb content colour window as the port should copy $336699 unchanged");
		System.out.println("68K content colour CopyBits test passed.");
		System.exit(0);
	}
}
