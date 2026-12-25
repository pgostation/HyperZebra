import java.io.File;

/**
 * Three Toolbox details MetaCard 2.5 (68K) depends on. Run with a display.
 * <ul>
 * <li>SizeWindow sets portRect from its top left even when the window keeps its size: MetaCard writes the NewCWindow bounds'
 *     right/bottom into portRect and relies on the SizeWindow that follows (its 424x24 message box opened 886x522).</li>
 * <li>NewHandle,SYS blocks lie in the first 16 MB: QuickTime 4's code loader allocates its code Handles so and calls them through
 *     addresses masked with $FFFFFF (MetaCard's dissolve effect jumped into the wrong block once the low heap had filled).</li>
 * <li>CopyBits colorizes a colour source too (Inside Macintosh: Imaging with QuickDraw, Boolean transfer modes with colour
 *     pixels): a black square copied in srcOr under a blue foreground lands blue - MetaCard's brush strokes painted black.</li>
 * </ul>
 */
public class App68kMetaCardToolboxTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                // PEA -4(A5); _InitGraf
		a.w(0x41ed,0xffe0,0x30bc,0x0032,0x317c,0x0032,0x0002,0x317c,0x0096,0x0004,0x317c,0x00fa,0x0006); // bounds (50,50,150,250) at -$20(A5)
		a.w(0x426d,0xffd8);                                       // CLR.W -$28(A5): an empty title
		a.w(0x42a7,0x42a7,0x486d,0xffe0,0x486d,0xffd8);           // CLR.L -(SP) (result); CLR.L -(SP) (wStorage); PEA bounds; PEA title
		a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7); // visible TRUE, documentProc, behind -1, goAway FALSE, refCon 0
		a.w(0xaa45,0x2b5f,0xfff0);                                // _NewCWindow; MOVE.L (SP)+,-$10(A5): window A
		// portRect.bottom/right = 999 as MetaCard leaves them, then SizeWindow(A, 200, 100, FALSE): the size it already has
		a.w(0x206d,0xfff0,0x317c,0x03e7,0x0014,0x317c,0x03e7,0x0016);
		a.w(0x2f2d,0xfff0,0x3f3c,0x00c8,0x3f3c,0x0064,0x4267,0xa91d);
		a.w(0x206d,0xfff0,0x2b68,0x0010,0xffb8,0x2b68,0x0014,0xffbc); // portRect -> -$48(A5)
		// a black square (10,10,20,20) in window A
		a.w(0x2f2d,0xfff0,0xa873);                                // SetPort(A)
		a.w(0x41ed,0xffc8,0x30bc,0x000a,0x317c,0x000a,0x0002,0x317c,0x0014,0x0004,0x317c,0x0014,0x0006); // (10,10,20,20) at -$38(A5)
		a.w(0x486d,0xffc8,0xa8a2);                                // PaintRect
		// window B at (200,300,300,500)
		a.w(0x41ed,0xffe0,0x30bc,0x00c8,0x317c,0x012c,0x0002,0x317c,0x012c,0x0004,0x317c,0x01f4,0x0006);
		a.w(0x42a7,0x42a7,0x486d,0xffe0,0x486d,0xffd8);
		a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7);
		a.w(0xaa45,0x2b5f,0xffec);                                // _NewCWindow; MOVE.L (SP)+,-$14(A5): window B
		a.w(0x2f2d,0xffec,0xa873);                                // SetPort(B)
		a.w(0x41ed,0xffa8,0x4250,0x317c,0x0000,0x0002,0x317c,0xffff,0x0004,0x486d,0xffa8,0xaa14); // RGBForeColor(0,0,$FFFF)
		// CopyBits(&A->portBits, &B->portBits, square, square, srcOr, NIL)
		a.w(0x206d,0xfff0,0x4868,0x0002,0x206d,0xffec,0x4868,0x0002,0x486d,0xffc8,0x486d,0xffc8,0x3f3c,0x0001,0x42a7,0xa8ec);
		a.w(0x3f3c,0x000f,0x3f3c,0x000f,0x486d,0xffc0,0xaa17);    // GetCPixel(15, 15, -$40(A5))
		// NewPtr 7028 until a block lies above 16 MB (or none is left): no room of that size stays below; then NewHandle,SYS 7028
		a.w(0x203c,0x0000,0x1b74,0xa11e,0x2208,0x6708,0xb2bc,0x0100,0x0000,0x65ec); // L: MOVE.L #7028,D0; _NewPtr; MOVE.L A0,D1; BEQ.S +8; CMP.L #$1000000,D1; BCS.S L
		a.w(0x2b41,0xffa0);                                       // MOVE.L D1,-$60(A5): the last NewPtr block
		a.w(0x203c,0x0000,0x1b74,0xa522,0x2b50,0xffb4);           // MOVE.L #7028,D0; _NewHandle,SYS; MOVE.L (A0),-$4C(A5)
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);                         // MOVE.W #$1234,-$50(A5); ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"MetaCardToolboxTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		int[] portRect={(short)m.readWord(a5-0x48),(short)m.readWord(a5-0x46),(short)m.readWord(a5-0x44),(short)m.readWord(a5-0x42)};
		int red=m.readWord(a5-0x40),green=m.readWord(a5-0x3e),blue=m.readWord(a5-0x3c);
		int lastPtr=m.readLong(a5-0x60),sysBlock=m.readLong(a5-0x4c)&0x7fffffff;
		System.out.printf("portRect after SizeWindow: %s; pixel copied in srcOr under blue: %04X %04X %04X; last NewPtr $%X, NewHandle,SYS block $%X%n",
			java.util.Arrays.toString(portRect),red,green,blue,lastPtr,sysBlock);
		if(portRect[0]!=0||portRect[1]!=0||portRect[2]!=100||portRect[3]!=200)
			throw new AssertionError("SizeWindow to the same size should set portRect to (0,0,100,200), not "+java.util.Arrays.toString(portRect));
		if(red!=0||green!=0||blue!=0xffff)throw new AssertionError("CopyBits srcOr under a blue foreground should colorize the black source blue");
		if(lastPtr<M68kMemory.LOW_LIMIT)throw new AssertionError("the heap never reached past 16 MB (last block $"+Integer.toHexString(lastPtr)+"): the NewHandle,SYS check proves nothing");
		if(sysBlock==0||sysBlock+7028>M68kMemory.LOW_LIMIT)throw new AssertionError("NewHandle,SYS should lie in the first 16 MB, not at $"+Integer.toHexString(sysBlock));
		System.out.println("68K MetaCard Toolbox test passed.");
		System.exit(0);
	}
}
