import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Graphics fixes from the XCMDs_myssd check (Oct 21 2026): ShowPen raising pnVis past 0 (Anthony's RecordPict hid the pen of the
 * card for good), old-style ForeColor values mapped by their ink planes (MakeBarXCMD's 385 = blue), TEStyleNew taking the port's
 * foreground colour (Textoid), Monaco's classic 6-pixel advance on its host stand-in (Calendar), the Standard Image Compression
 * Dialog component 'scdi' (Caliban's CompressPict), DrawPictureFile (Caliban's RasterizePict) and Index2Color's 16-bit expansion
 * (Caliban's mappedColor). Headless; every fixture is made in code.
 */
public class App68kMyssdGraphicsTest {
	private static final int TOP=0x00fff000;
	private static int pc=0x1000;
	private static M68kMemory memory;private static Mac68kApi api;private static M68kCpu cpu;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-myssd-graphics").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			vm(stack);int world=gworld(64,64);
			showPenAboveZero(world);
			oldStyleColors(world);
			styledTextTakesPortColor(world);
			monacoAdvances(world);
			index2Color16();
			theGDevice(world);
			drawPictureFile(stack,world);
			standardCompression(world);
		}finally{deleteTree(dir);}
		System.out.println("App68kMyssdGraphicsTest passed");
		System.exit(0);
	}

	/** ShowPen; OpenPicture ... ClosePicture; HidePen (RecordPict "new"/"close"): drawn AND recorded, and the pen visible afterwards. */
	static void showPenAboveZero(int world) throws Exception {
		int r=rect(0,0,64,64);trap(0,0xa8a3,0,l(r)); // EraseRect
		trap(0,0xa897,0); // ShowPen: pnVis 1
		int pic=trap(4,0xa8f3,0,l(r)); // OpenPicture: pnVis 0 - drawing still shows
		check(pnVis(world)==0,"OpenPicture after ShowPen leaves pnVis 0: "+pnVis(world));
		rgbFore(0xffff,0,0);trap(0,0xa8a2,0,l(rect(10,10,20,20)));
		trap(0,0xa8f4,0); // ClosePicture: pnVis 1
		check(pnVis(world)==1,"ClosePicture shows the pen again, uncapped: "+pnVis(world));
		trap(0,0xa896,0); // HidePen: 0
		check(pnVis(world)==0,"HidePen after RecordPict's ShowPen: pnVis 0, not -1: "+pnVis(world));
		check(rgb(15,15)==0xff0000,"drawn while the picture recorded: "+Integer.toHexString(rgb(15,15)));
		trap(0,0xa8a2,0,l(rect(30,30,40,40)));
		check(rgb(35,35)==0xff0000,"drawn after RecordPict: "+Integer.toHexString(rgb(35,35)));
		check(api.handleSize(pic)>12,"the PaintRect was recorded too");
		trap(0,0xa896,0);trap(0,0xa896,0);trap(0,0xa897,0); // two HidePens, one ShowPen: still hidden
		rgbFore(0,0,0xffff);trap(0,0xa8a2,0,l(rect(30,30,40,40)));
		check(pnVis(world)==-1&&rgb(35,35)==0xff0000,"pnVis -1 draws nothing");
		trap(0,0xa897,0);check(pnVis(world)==0,"and the last ShowPen makes it 0");
	}

	/** ForeColor with any old-style colour long: its cyan/magenta/yellow/black ink bits give the colour (MakeBarXCMD's demo bars). */
	static void oldStyleColors(int world) throws Exception {
		int[][] cases={{385,0x0000ff},{321,0x00ff00},{257,0x00ffff},{193,0xff0000},{129,0xff00ff},{65,0xffff00},{1,0xffffff},{0,0xffffff},
			{33,0},{30,0xffffff},{409,0x0000ff},{341,0x00ff00},{273,0x00ffff},{205,0xff0000},{137,0xff00ff},{69,0xffff00},{33|256,0}};
		int r=rect(0,0,8,8);
		for(int[] c:cases){
			check(QuickDraw68k.quickDrawColor(c[0])==c[1],"old colour "+c[0]+" maps to "+Integer.toHexString(QuickDraw68k.quickDrawColor(c[0])));
			trap(0,0xa862,0,l(c[1]==0?30:33));trap(0,0xa8a2,0,l(r)); // the opposite first
			trap(0,0xa862,0,l(c[0]));trap(0,0xa8a2,0,l(r));
			check(rgb(4,4)==c[1],"ForeColor("+c[0]+") paints "+Integer.toHexString(rgb(4,4)));
		}
		// a picture's FgColor opcode plays as ForeColor does (a RecordPict of MakeBarXCMD's bars)
		int frame=rect(0,0,8,8),pic=trap(4,0xa8f3,0,l(frame));trap(0,0xa862,0,l(385));trap(0,0xa8a2,0,l(frame));trap(0,0xa8f4,0);
		trap(0,0xa862,0,l(33));trap(0,0xa8a3,0,l(frame));trap(0,0xa8f6,0,l(pic),l(frame));
		check(rgb(4,4)==0x0000ff,"FgColor 385 in a picture plays blue: "+Integer.toHexString(rgb(4,4)));
		// a basic GrafPort answers GetForeColor with the mapped colour as well
		int port=memory.allocate(108,2);trap(0,0xa86f,0,l(port));
		trap(0,0xa862,0,l(193));int color=memory.allocate(6,2);trap(0,0xaa19,0,l(color));
		check(memory.readWord(color)==0xffff&&memory.readWord(color+2)==0&&memory.readWord(color+4)==0,"GetForeColor of a GrafPort after ForeColor(193) is red");
		setGWorld(world);
	}

	/** TEStyleNew's first style is in the port's foreground colour (Textoid: RGBForeColor(white) then TEStyleNew; its text came out black). */
	static void styledTextTakesPortColor(int world) throws Exception {
		rgbFore(0xdd6b,0x08c2,0x06a2);int r=rect(0,0,40,60);
		int te=trap(4,0xa83e,0,l(r),l(r));check(te!=0,"TEStyleNew");
		int record=memory.readLong(te),styleHandle=memory.readLong(record+74);
		check((short)memory.readWord(record+80)==-1&&styleHandle!=0,"a styled record");
		int styleTab=memory.readLong(memory.readLong(styleHandle)+4),element=memory.readLong(styleTab);
		check(memory.readWord(element+12)==0xdd6b&&memory.readWord(element+14)==0x08c2&&memory.readWord(element+16)==0x06a2,
			"the first style's stColor is the port's: "+Integer.toHexString(memory.readWord(element+12))+","+Integer.toHexString(memory.readWord(element+14))+","+Integer.toHexString(memory.readWord(element+16)));
		rgbFore(0,0,0);
	}

	/** Monaco without an installed strike: the host stand-in advances 6 pixels at 9 and 10 points, 7 at 12 (bold one more); Japanese
	 *  fallback characters keep their own width. Calendar measured " 2026" in Monaco 9 as 25 instead of 30. */
	static void monacoAdvances(int world) throws Exception {
		if(InstalledFonts68k.strike(4,9,0)!=null){TestSkip.part("a Monaco strike is installed: the host advances are not checked");return;}
		java.awt.Font monaco9=Fonts68k.font(4,9,0);check(monaco9 instanceof StyledFont68k,"Monaco's host stand-in carries a fixed advance: "+monaco9);
		check(Fonts68k.width(monaco9,"18  19  20")==60,"Monaco 9 is 6 pixels a character: "+Fonts68k.width(monaco9,"18  19  20"));
		check(Fonts68k.width(Fonts68k.font(4,10,0),"abcd")==24,"Monaco 10: 6");
		check(Fonts68k.width(Fonts68k.font(4,12,0),"abcd")==28,"Monaco 12: 7");
		check(Fonts68k.width(Fonts68k.font(4,14,0),"ab")==16,"Monaco 14: 0.6 em rounded");
		check(Fonts68k.charWidth(Fonts68k.font(4,9,1),'W')==7,"bold Monaco 9 is one wider: "+Fonts68k.charWidth(Fonts68k.font(4,9,1),'W'));
		check(Fonts68k.charWidth(Fonts68k.font(4,9,4),'i')==6,"underlined Monaco 9 keeps the fixed advance");
		check(Fonts68k.charWidth(Fonts68k.styled(Fonts68k.font(4,9,1),1|8),'i')==8,"bold outline Monaco 9 (styled again): 6+1+1");
		check(Fonts68k.charWidth(monaco9,'•')==6&&Fonts68k.charWidth(monaco9,'é')==6,"the MacRoman upper half is fixed too");
		StyledFont68k styled=(StyledFont68k)monaco9;char kana='あ';
		check(Fonts68k.charWidth(monaco9,kana)==Fonts68k.charWidth(styled.base,kana),"a two-byte character keeps its own width");
		check(Fonts68k.fontInfo(monaco9)[2]==6,"widMax 6: "+Fonts68k.fontInfo(monaco9)[2]);
		check(Fonts68k.width(Fonts68k.font(22,9,0),"abcd")!=24||Fonts68k.font(22,9,0) instanceof StyledFont68k==false,"Courier keeps its host font");
		// through the trap, as Calendar measures its header
		trap(0,0xa887,0,w(4));trap(0,0xa88a,0,w(9));
		int text=memory.allocate(8,2);pascal(text," 2026");
		check((short)trap(2,0xa88c,0,l(text))==30,"StringWidth(\" 2026\") in Monaco 9 is 30");
		trap(0,0xa887,0,w(0));trap(0,0xa88a,0,w(12));
	}

	/** Index2Color on a 16-bit device repeats the 5 bits as Color QuickDraw does: 19 -> $9CE7 = 40167 (Caliban's mappedColor: 40166). */
	static void index2Color16() throws Exception {
		int world16=gworld(8,8,16);
		int device=memory.allocate(4,2);int saved=memory.allocate(4,2);trap(0,0xab1d,5,l(saved),l(device)); // GetGWorld
		int gd=trap(4,0xab1d,0x0b,l(world16)); // GetGWorldDevice
		trap(0,0xab1d,6,l(world16),l(gd)); // SetGWorld(world16, its device)
		int color=memory.allocate(6,2);trap(0,0xaa34,0,l(19<<10|31<<5),l(color)); // Index2Color(index, VAR rgb)
		check(memory.readWord(color)==40167&&memory.readWord(color+2)==0xffff&&memory.readWord(color+4)==0,"Index2Color 16-bit: "+memory.readWord(color)+","+memory.readWord(color+2)+","+memory.readWord(color+4));
		trap(0,0xab1d,6,l(memory.readLong(saved)),l(memory.readLong(device)));
	}

	/** TheGDevice ($CC8) follows SetGWorld, SetGDevice and DisposeGWorld: QuickTime's ICM reads a world's device there after
	 *  SetGWorld(port, nil), and drew 8-bit movies in a 32-bit world with red = blue on a 16-bit screen while it named the screen. */
	static void theGDevice(int world) throws Exception {
		int main=trap(4,0xaa2a,0),current=0xcc8; // GetMainDevice
		int world8=gworld(8,8,8),own=trap(4,0xab1d,0x12,l(world8)); // GetGWorldDevice
		check(own!=0&&own!=main,"NewGWorld without a device makes the world one of its own");
		setGWorld(world8);check(memory.readLong(current)==own,"SetGWorld(world, nil): TheGDevice is the world's");
		check(trap(4,0xaa32,0)==own,"and GetGDevice says the same");
		int map=memory.readLong(memory.readLong(memory.readLong(memory.readLong(current))+22));check(memory.readWord(map+32)==8,"its depth is the world's: "+memory.readWord(map+32));
		trap(0,0xaa31,0,l(main));check(memory.readLong(current)==main,"SetGDevice(main device)");
		trap(0,0xaa31,0,l(own));check(memory.readLong(current)==own,"SetGDevice(the world's device)");
		trap(0,0xab1d,4,l(world8));check(memory.readLong(current)==main,"DisposeGWorld of the current world: the main device again"); // DisposeGWorld
		setGWorld(world);
	}

	/** DrawPictureFile (ICM $29): the picture of a PICT file drawn in a frame of the current port (Caliban's RasterizePict). */
	static void drawPictureFile(OStack stack,int world) throws Exception {
		int frame=rect(0,0,40,40);trap(0,0xa8a3,0,l(rect(0,0,64,64)));
		int pic=trap(4,0xa8f3,0,l(frame));rgbFore(0,0,0xffff);trap(0,0xa8a2,0,l(rect(0,0,40,20)));rgbFore(0xffff,0,0);trap(0,0xa8a2,0,l(rect(0,20,40,40)));trap(0,0xa8f4,0);
		byte[] picture=api.handleContents(pic);byte[] file=new byte[512+picture.length];System.arraycopy(picture,0,file,512,picture.length);
		Files.write(new File(stack.file.getParentFile(),"Pict.pic").toPath(),file);
		rgbFore(0,0,0);trap(0,0xa8a3,0,l(rect(0,0,64,64)));
		int refNum=open("Pict.pic");check(refNum!=0,"the PICT file opens");
		int err=(short)trap(2,0xaaa3,0x29,w(refNum),l(rect(10,10,30,50)),l(0)); // DrawPictureFile(refNum, frame, progress): scaled into 20x40
		check(err==0,"DrawPictureFile: "+err);
		check(rgb(20,15)==0x0000ff&&rgb(40,25)==0xff0000,"the picture is drawn scaled into the frame: "+Integer.toHexString(rgb(20,15))+" "+Integer.toHexString(rgb(40,25)));
		check(rgb(5,5)==0xffffff&&rgb(20,35)==0xffffff&&rgb(55,15)==0xffffff,"and nowhere else");
		close(refNum);
	}

	/** The native 'scdi'/'imag' component: settings by SCGetInfo/SCSetInfo, SCRequestImageSettings (headless = OK; Cancel = 1),
	 *  SCCompressPicture into a CompressedQuickTime picture that draws back the same. */
	static void standardCompression(int world) throws Exception {
		Toolbox68k tb=api.application();
		int ci=trap(4,0xa82a,0x21,l(0x73636469),l(0x696d6167)); // OpenDefaultComponent('scdi','imag')
		check(ci!=0,"OpenDefaultComponent('scdi','imag') finds the native component");
		int sptl=memory.allocate(14,2);
		check(tb.components.call(ci,0x15,new int[]{0x7370746c,4},new int[]{sptl,4})==0,"SCGetInfo 'sptl'");
		check(memory.readLong(sptl)==0x6a706567&&memory.readLong(sptl+10)==0x200,"default Photo JPEG, normal quality");
		int frame=rect(0,0,16,16);trap(0,0xa8a3,0,l(rect(0,0,64,64)));
		int pic=trap(4,0xa8f3,0,l(frame));rgbFore(0,0xffff,0);trap(0,0xa8a2,0,l(frame));trap(0,0xa8f4,0);rgbFore(0,0,0);
		check(tb.components.call(ci,0x04,new int[]{pic,4},new int[]{0,4},new int[]{1,2})==0,"SCSetTestImagePictHandle");
		if(java.awt.GraphicsEnvironment.isHeadless())check(tb.components.call(ci,0x0a)==0,"SCRequestImageSettings without a screen answers OK");
		try{StandardCompression68k.scriptedAnswer=true;check(tb.components.call(ci,0x0a)==0,"OK keeps the settings");
			StandardCompression68k.scriptedAnswer=false;check(tb.components.call(ci,0x0a)==1,"Cancel is scUserCancelled");}
		finally{StandardCompression68k.scriptedAnswer=null;}
		memory.writeLong(sptl,0x706e6720);memory.writeLong(sptl+10,0x400); // PNG, lossless
		check(tb.components.call(ci,0x16,new int[]{0x7370746c,4},new int[]{sptl,4})==0,"SCSetInfo 'sptl'");
		int state=memory.allocate(4,2);check(tb.components.call(ci,0x15,new int[]{0x73737461,4},new int[]{state,4})==0&&memory.readLong(state)!=0,"SCGetInfo 'ssta' gives a Handle");
		check(tb.components.call(ci,0x15,new int[]{0x78787878,4},new int[]{state,4})==-8971,"an unknown info type is scTypeNotFoundErr");
		int dst=api.createHandle(new byte[0]);
		check(tb.components.call(ci,0x0c,new int[]{pic,4},new int[]{dst,4})==0,"SCCompressPicture");
		byte[] compressed=api.handleContents(dst);
		check(compressed!=null&&compressed.length>40&&indexOf(compressed,new byte[]{(byte)0x82,0})>0&&indexOf(compressed,"png ".getBytes(StandardCharsets.ISO_8859_1))>0,"a CompressedQuickTime picture of PNG data");
		trap(0,0xa8a3,0,l(rect(0,0,64,64)));trap(0,0xa8f6,0,l(dst),l(rect(20,20,36,36))); // DrawPicture
		check(rgb(28,28)==0x00ff00&&rgb(10,10)==0xffffff,"it draws back green: "+Integer.toHexString(rgb(28,28)));
		check(trap(2,0xa82a,8,l(ci))==0,"CloseComponent");
	}

	// ------------------------------------------------------------------ helpers

	private static void vm(OStack stack) throws Exception {
		memory=new M68kMemory();api=new Mac68kApi(memory,stack);cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox is set up
	}
	private static int gworld(int width,int height) throws Exception {int w=gworld(width,height,32);setGWorld(w);return w;}
	private static int gworld(int width,int height,int depth) throws Exception {
		int out=memory.allocate(4,2);
		int err=(short)trap(2,0xab1d,0,l(out),w(depth),l(rect(0,0,height,width)),l(0),l(0),l(0)); // NewGWorld
		check(err==0&&memory.readLong(out)!=0,"NewGWorld "+depth+": "+err);return memory.readLong(out);
	}
	private static void setGWorld(int world) throws Exception {trap(0,0xab1d,6,l(world),l(0));}
	private static int pnVis(int port) throws Exception {return (short)memory.readWord(port+66);}
	private static int rgb(int h,int v) throws Exception {return api.quickDraw().currentPortRgb(h,v);}
	private static void rgbFore(int r,int g,int b) throws Exception {int c=memory.allocate(6,2);memory.writeWord(c,r);memory.writeWord(c+2,g);memory.writeWord(c+4,b);trap(0,0xaa14,0,l(c));}
	private static int rect(int top,int left,int bottom,int right) throws Exception {
		int r=memory.allocate(8,2);memory.writeWord(r,top);memory.writeWord(r+2,left);memory.writeWord(r+4,bottom);memory.writeWord(r+6,right);return r;}
	private static int[] l(int v){return new int[]{v,4};}
	private static int[] w(int v){return new int[]{v,2};}
	/** A Pascal-convention trap: {@code args} {value,size} in declaration order, {@code resultSize} bytes of result space (0, 2 or 4). */
	private static int trap(int resultSize,int trap,int d0,int[]... args) throws Exception {
		int total=0;for(int[] a:args)total+=a[1];
		int sp=TOP-1024-total-resultSize,at=sp+total;
		for(int[] a:args){at-=a[1];if(a[1]==2)memory.writeWord(at,a[0]);else memory.writeLong(at,a[0]);}
		if(resultSize>0)memory.writeLong(sp+total,0);
		cpu.a[7]=sp;cpu.d[0]=d0;pc+=2;api.handle(cpu,trap,pc);
		return resultSize==4?memory.readLong(cpu.a[7]):resultSize==2?memory.readWord(cpu.a[7]):0;
	}
	private static int open(String name) throws Exception {
		int pb=memory.allocate(80,2),n=memory.allocate(64,2);memory.fill(pb,80,0);pascal(n,name);memory.writeLong(pb+18,n);
		cpu.a[0]=pb;pc+=2;api.handle(cpu,0xa000,pc);
		return (short)memory.readWord(pb+16)==0?(short)memory.readWord(pb+24):0;
	}
	private static void close(int refNum) throws Exception {int pb=memory.allocate(80,2);memory.fill(pb,80,0);memory.writeWord(pb+24,refNum);cpu.a[0]=pb;pc+=2;api.handle(cpu,0xa001,pc);}
	private static void pascal(int at,String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(at,b.length);memory.load(at+1,b);}
	private static int indexOf(byte[] data,byte[] part){outer:for(int i=0;i+part.length<=data.length;i++){for(int j=0;j<part.length;j++)if(data[i+j]!=part[j])continue outer;return i;}return -1;}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
