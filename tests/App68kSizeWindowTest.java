import java.io.File;

/**
 * SizeWindow keeps what the window shows and only adds the content it uncovers to the update region (IM Toolbox Essentials
 * 4-104). The new buffer used to get its pixels from itself (the old record had already been replaced), so every resize
 * blanked the window, and the whole content went into the update region: SoundApp's PowerPlant playlist erased its column
 * header on every grow and never redrew it, as the header pane itself had not changed. Run with a display.
 */
public class App68kSizeWindowTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                // PEA -4(A5); _InitGraf
		a.w(0x41ed,0xffe0,0x30bc,0x0032,0x317c,0x0032,0x0002,0x317c,0x0096,0x0004,0x317c,0x00fa,0x0006); // bounds (50,50,150,250) at -$20(A5)
		a.w(0x426d,0xffd8);                                       // CLR.W -$28(A5): an empty title
		a.w(0x42a7,0x42a7,0x486d,0xffe0,0x486d,0xffd8);           // CLR.L -(SP) (result); CLR.L -(SP) (wStorage); PEA bounds; PEA title
		a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7); // visible TRUE, documentProc, behind -1, goAway FALSE, refCon 0
		a.w(0xaa45,0x2b5f,0xfff0);                                // _NewCWindow; MOVE.L (SP)+,-$10(A5)
		a.w(0x2f2d,0xfff0,0xa873);                                // SetPort(window)
		a.w(0x2f2d,0xfff0,0xa922,0x2f2d,0xfff0,0xa923);           // BeginUpdate/EndUpdate: the update region is empty now
		a.w(0x41ed,0xffc8,0x30bc,0x000a,0x317c,0x000a,0x0002,0x317c,0x0014,0x0004,0x317c,0x0014,0x0006); // (10,10,20,20) at -$38(A5)
		a.w(0x486d,0xffc8,0xa8a2);                                // PaintRect: black
		a.w(0x2f2d,0xfff0,0x3f3c,0x012c,0x3f3c,0x0096,0x4267,0xa91d); // SizeWindow(window, 300, 150, FALSE)
		a.w(0x3f3c,0x000f,0x3f3c,0x000f,0x486d,0xffc0,0xaa17);    // GetCPixel(15, 15, -$40(A5))
		a.w(0x2f2d,0xfff0,0x3f3c,0x012c,0x3f3c,0x00c8,0x3f3c,0x0100,0xa91d); // SizeWindow(window, 300, 200, TRUE)
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);                         // MOVE.W #$1234,-$50(A5); ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"SizeWindowTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(20000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		int red=m.readWord(a5-0x40),green=m.readWord(a5-0x3e),blue=m.readWord(a5-0x3c);
		int window=m.readLong(a5-0x10),data=m.readLong(m.readLong(window+122));
		int[] update={(short)m.readWord(data+2),(short)m.readWord(data+4),(short)m.readWord(data+6),(short)m.readWord(data+8)};
		System.out.printf("pixel after SizeWindow: %04X %04X %04X; update region after growing 150 -> 200: %s%n",red,green,blue,java.util.Arrays.toString(update));
		if(red!=0||green!=0||blue!=0)throw new AssertionError("SizeWindow lost the window's pixels (the black square is gone)");
		if(update[0]!=200||update[1]!=50||update[2]!=250||update[3]!=350)
			throw new AssertionError("SizeWindow(fUpdate) should add only the uncovered rows (200,50,250,350 global), not "+java.util.Arrays.toString(update));
		System.out.println("68K SizeWindow test passed.");
		System.exit(0);
	}
}
