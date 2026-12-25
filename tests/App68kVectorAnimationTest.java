import java.io.File;
import java.nio.file.Files;

/**
 * vector_gazousound_animation check (Nov 27 2026):
 * <ul>
 * <li>sndver: a 4-byte structure result (NumVersion) comes back in r3 when the caller passes no buffer. MacMASL 1.0.3 (PPC)
 * calls SndSoundManagerVersion with r3 = 0, tests the major version in r3 and stopped with "SoundManager 3.0 以降が必要です".
 * A caller that passes a buffer still gets it filled.</li>
 * <li>pnvis: CopyBits into the current port draws only while the pen is shown (StdBits "IS PNVIS >= 0 ? NO, QUIT"); OpenPicture
 * hides it. Anima+ 1.0 records each stroke's undo tile as a picture of CopyBits(canvas, canvas, stroke, (0,0,w,h)): drawn, the
 * tile landed on the canvas's top left. CopyBits between other bitmaps is not affected.</li>
 * <li>icm: MakeImageDescriptionForPixMap describes a PixMap as 'raw ' (size, depth, padded dataSize), and a decompression
 * sequence of QuickTime's own codecs draws each DecompressSequenceFrameS through the sequence's matrix
 * (SetDSequenceMatrix), graphicsModeStraightAlpha blending by the pixels' alpha. Anima+ stamps its brushes so; without it
 * the pen drew nothing.</li>
 * <li>osaka: IsOutline is false for the host font standing in for Osaka at the sizes KanjiTalk's Osaka has strikes of, with
 * no Osaka suitcase installed. Gif•gIf•giF 1.5.3J measured its Japanese dialog with OutlineMetrics otherwise, counted bytes
 * and made its language dialog 1149 x 829 with the buttons off the window.</li>
 * </ul>
 * Headless: no display needed.
 */
public class App68kVectorAnimationTest {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-vectoranim-test").toFile();
		File fonts=new File(root,"fonts");fonts.mkdirs();
		System.setProperty("user.home",root.getPath());System.setProperty("hz68k.fonts",fonts.getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("sndver"))PpcCarbonHarness.run("SndSoundManagerVersion",App68kVectorAnimationTest::soundManagerVersion);
		if(only.isEmpty()||only.equals("pnvis"))copyBitsWithPenHidden();
		if(only.isEmpty()||only.equals("icm"))rawSequence();
		if(only.isEmpty()||only.equals("osaka"))osakaStandInIsNotOutline();
		System.out.println("App68kVectorAnimationTest passed");
		System.exit(0);
	}

	static void soundManagerVersion(PpcCarbonHarness h) throws Exception {
		int v=h.call("SndSoundManagerVersion",0);
		h.check("NumVersion in r3 without a buffer: major 3, got $"+Integer.toHexString(v),v>>>24==3);
		h.check("and nothing written at address 0",h.readLong(0)!=v||v==0);
		int buffer=h.alloc(4);h.memory.writeLong(buffer,0);
		int r=h.call("SndSoundManagerVersion",buffer);
		h.check("a buffer passed in r3 gets the version: $"+Integer.toHexString(h.readLong(buffer)),h.readLong(buffer)>>>24==3);
		h.eq("and r3 is the buffer",buffer,r);
	}

	static final int TOP=0x00fff000;
	static M68kMemory memory;static Mac68kApi api;static M68kCpu cpu;static Toolbox68k tb;static int pc=0x7400;
	static void boot() throws Exception {
		memory=new M68kMemory();api=new Mac68kApi(memory);cpu=new M68kCpu(memory,0x1000,api);
		int portVar=memory.allocate(4,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,pc);
		tb=api.application();tb.initializeLowMemory();api.quickDraw().setPreferredScreenDepth(32);
	}
	/** A 32-bit GWorld of width x height, white, made current. */
	static int gworld(int width,int height) throws Exception {
		int out=memory.allocate(4,2);
		int err=(short)trap(2,0xab1d,0,l(out),w(32),l(rect(0,0,height,width)),l(0),l(0),l(0)); // NewGWorld
		check(err==0,"NewGWorld: "+err);
		int world=memory.readLong(out);setGWorld(world);
		for(int y=0;y<height;y++)for(int x=0;x<width;x++)setPixel(world,x,y,0xffffff);
		return world;
	}
	static void setGWorld(int world) throws Exception {trap(0,0xab1d,6,l(world),l(0));}
	static int pixMap(int world) throws Exception {return memory.readLong(memory.readLong(world+2));}
	static int address(int world,int x,int y) throws Exception {int pm=pixMap(world);return memory.readLong(pm)+y*(memory.readWord(pm+4)&0x3fff)+x*4;}
	static void setPixel(int world,int x,int y,int argb) throws Exception {memory.writeLong(address(world,x,y),argb);}
	static int pixel(int world,int x,int y) throws Exception {return memory.readLong(address(world,x,y))&0xffffff;}

	static void copyBitsWithPenHidden() throws Exception {
		boot();
		int canvas=gworld(16,16);setPixel(canvas,0,0,0);
		int pm=pixMap(canvas); // the PixMap itself, as Anima+ passes it
		trap(0,0xa896,0); // HidePen
		trap(0,0xa8ec,0,l(pm),l(pm),l(rect(0,0,1,1)),l(rect(5,5,6,6)),w(0),l(0)); // CopyBits(canvas, canvas, ...)
		check(pixel(canvas,5,5)==0xffffff,"with the pen hidden, CopyBits into the current port draws nothing: "+Integer.toHexString(pixel(canvas,5,5)));
		int other=gworld(16,16);setGWorld(canvas); // another bitmap while the canvas port (pen hidden) is current
		trap(0,0xa8ec,0,l(pm),l(pixMap(other)),l(rect(0,0,1,1)),l(rect(5,5,6,6)),w(0),l(0));
		check(pixel(other,5,5)==0,"CopyBits into a bitmap that is not the port's still draws: "+Integer.toHexString(pixel(other,5,5)));
		trap(0,0xa897,0); // ShowPen
		trap(0,0xa8ec,0,l(pm),l(pm),l(rect(0,0,1,1)),l(rect(5,5,6,6)),w(0),l(0));
		check(pixel(canvas,5,5)==0,"with the pen shown it draws: "+Integer.toHexString(pixel(canvas,5,5)));
	}

	static void rawSequence() throws Exception {
		boot();
		int brush=gworld(4,4);
		for(int y=0;y<4;y++)for(int x=0;x<4;x++)setPixel(brush,x,y,0x80ff0000); // red at half alpha
		setPixel(brush,0,0,0xff0000ff); // one opaque blue
		int canvas=gworld(16,16);
		int descVar=memory.allocate(4,2);
		int err=(short)trap(2,0xaaa3,0x0008007a,l(memory.readLong(brush+2)),l(descVar)); // MakeImageDescriptionForPixMap
		check(err==0,"MakeImageDescriptionForPixMap: "+err);
		int desc=memory.readLong(descVar),d=memory.readLong(desc);
		check(memory.readLong(d+4)==0x72617720,"the description is 'raw '");
		check(memory.readWord(d+32)==4&&memory.readWord(d+34)==4&&memory.readWord(d+82)==32,"4 x 4, depth 32");
		int rowBytes=memory.readWord(pixMap(brush)+4)&0x3fff;
		check(memory.readLong(d+44)==rowBytes*4,"dataSize = the PixMap's rows as padded: "+memory.readLong(d+44));
		int seqVar=memory.allocate(4,2);
		err=(short)trap(2,0xaaa3,0x0d,l(seqVar),l(desc),l(canvas),l(0),l(0),l(0),w(256),l(0),w(0),l(0),l(0)); // DecompressSequenceBegin, straight alpha
		check(err==0,"DecompressSequenceBegin of a 'raw ' description: "+err);
		int seq=memory.readLong(seqVar);
		trap(2,0xa023,0,l(desc)); // DisposeHandle: the sequence keeps its own copy
		int matrix=memory.allocate(36,4);
		for(int i=0;i<9;i++)memory.writeLong(matrix+i*4,i==0||i==4?0x10000:i==8?0x40000000:0);
		memory.writeLong(matrix+24,6<<16);memory.writeLong(matrix+28,3<<16); // translate (6, 3)
		err=(short)trap(2,0xaaa3,0x10,l(seq),l(matrix)); // SetDSequenceMatrix
		check(err==0,"SetDSequenceMatrix: "+err);
		int outFlags=memory.allocate(2,2);
		err=(short)trap(2,0xaaa3,0x00160047,l(seq),l(memory.readLong(pixMap(brush))),l(rowBytes*4),w(0),l(outFlags),l(0)); // DecompressSequenceFrameS
		check(err==0,"DecompressSequenceFrameS: "+err);
		check(pixel(canvas,6,3)==0x0000ff,"the opaque pixel lands at the matrix's offset: "+Integer.toHexString(pixel(canvas,6,3)));
		int blended=pixel(canvas,7,4);
		check((blended>>16&0xff)>=0xf0&&(blended>>8&0xff)>0x60&&(blended>>8&0xff)<0xa0&&(blended&0xff)>0x60&&(blended&0xff)<0xa0,"half-alpha red over white blends to pink: "+Integer.toHexString(blended));
		check(pixel(canvas,5,3)==0xffffff&&pixel(canvas,10,3)==0xffffff&&pixel(canvas,6,2)==0xffffff,"nothing drawn outside the stamp");
		err=(short)trap(2,0xaaa3,0x1b,l(seq)); // CDSequenceEnd
		check(err==0,"CDSequenceEnd: "+err);
	}

	static void osakaStandInIsNotOutline() throws Exception {
		InstalledFonts68k.reload();
		boot();
		int port=memory.allocate(108,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],port);api.handle(cpu,0xa86f,pc+=2); // OpenPort
		check(!(Fonts68k.font(16384,12,0) instanceof BitmapFont68k),"test premise: no Osaka suitcase, Osaka 12 is a host font");
		check(!App68kGarden89Test.isOutline(api,cpu,16384,12),"IsOutline is false for Osaka 12 (KanjiTalk draws it from its strike)");
		check(!App68kGarden89Test.isOutline(api,cpu,16384,9),"and for Osaka 9");
		check(App68kGarden89Test.isOutline(api,cpu,16384,24),"but true at a size Osaka has no strike of");
		check(App68kGarden89Test.isOutline(api,cpu,3,12)||Fonts68k.japaneseSystem,"Geneva 12 under a U.S. System stays an outline");
	}

	static int[] l(int v){return new int[]{v,4};}
	static int[] w(int v){return new int[]{v,2};}
	static int rect(int top,int left,int bottom,int right) throws Exception {int r=memory.allocate(8,2);memory.writeWord(r,top);memory.writeWord(r+2,left);memory.writeWord(r+4,bottom);memory.writeWord(r+6,right);return r;}
	static int trap(int resultSize,int trap,int d0,int[]... args) throws Exception {
		int total=0;for(int[] a:args)total+=a[1];
		int sp=TOP-1024-total-resultSize,at=sp+total;
		for(int[] a:args){at-=a[1];if(a[1]==2)memory.writeWord(at,a[0]);else memory.writeLong(at,a[0]);}
		if(resultSize>0)memory.writeLong(sp+total,0);
		cpu.a[7]=sp;cpu.d[0]=d0;pc+=2;
		if(trap==0xa023){cpu.a[0]=args[0][0];cpu.a[7]=sp+total;api.handle(cpu,trap,pc);return 0;}
		api.handle(cpu,trap,pc);
		return resultSize==4?memory.readLong(cpu.a[7]):resultSize==2?memory.readWord(cpu.a[7]):0;
	}
	static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
}
