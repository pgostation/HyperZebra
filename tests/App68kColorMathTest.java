import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Colour arithmetic against values measured with Apple's own QuickDraw (Mac OS 9.0.4 in SheepShaver, Dec 22 2026): the pixel value
 * a colour gets in the standard tables, the arithmetic modes at 8 and 5 bits a component, 32 bits to one, and text in an
 * arithmetic mode, which is black on white boxes whatever the port's colours are. tools/vmtest (color.*) tries every mode and depth.
 */
public class App68kColorMathTest {
	private static final int TOP=0x700000;
	private static M68kMemory memory;private static Mac68kApi api;private static M68kCpu cpu;

	public static void main(String[] args) throws Exception {
		matching();arithmetic();
		File dir=Files.createTempDirectory("hz-color-math").toFile().getCanonicalFile();
		try{
			memory=new M68kMemory();api=new Mac68kApi(memory,App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S"));cpu=new M68kCpu(memory,0x1000,api);
			cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000);
			copies();text();
		}finally{deleteTree(dir);}
		System.out.println("App68kColorMathTest passed");System.exit(0);
	}

	/** The first pixels of the measured sheets, as 0xRRGGBB. */
	private static final int[] SOURCE={0x48c592,0x46e666,0x8c0efb,0x35df5c,0x764b77},DEST={0x7bfc23,0x241fce,0xe4ffb6,0xb49dc9,0xa94cd4};

	private static void matching(){
		int[] table=new int[256];for(int i=0;i<256;i++)table[i]=MacSystemPalette.rgb(i);
		ColorMatch match=new ColorMatch(table);int[] want={0x98,0x93,0x66,0x99,0x87};
		for(int i=0;i<5;i++)same(want[i],match.copied(SOURCE[i],32),"32 to 8 bits "+i);
		check(table[0]==0xffffff&&table[255]==0&&table[224]==0x110000&&table[254]==0x111111,"the darkest of each ramp in 'clut' 8 is $1111");
		int[] greys=new int[16];for(int i=0;i<16;i++)greys[i]=(15-i)*0x111111;
		ColorMatch grey=new ColorMatch(greys);
		same(15,grey.index(0),"black");same(0,grey.index(0xffffff),"white");
		same(10,grey.copied(0xff0000,32),"red onto greys is its luminance, 5/16"); // 79: nearest is $55
		same(ColorMatch.rgb555(0x4210),0x848484,"five bits to eight");same(ColorMatch.rgb555(0x7fff),0xffffff,"all ones");
	}

	private static void arithmetic(){
		int[] half={0x8000,0x8000,0x8000},op={0x7fff,0x4000,0xc000};
		rows("blend with half",32,half,0x61e05a,0x35829a,0xb886d8,0x74be92,0x8f4ba5);
		rows("blend",32,op,0x62ee76,0x355180,0xb8c3ea,0x75ae77,0x904c8e);
		rows("addPin",33,op,0x7f40b5,0x6a40c0,0x7f40c0,0x7f40c0,0x7f40c0);
		rows("subPin",35,op,0x7f40c0,0x7f40c0,0x7ff1c0,0x7f40c0,0x7f40c0);
		check(ColorMatch.half(0x7fff,0x8000,0x8001)&&ColorMatch.half(0x8010,0x7ff0,0x8000)&&!ColorMatch.half(0x7f00,0x8000,0x8000)&&!ColorMatch.half(0x8080,0x8080,0x8080),"what counts as half");
		int[] s={0x2104,0x3d71,0x2257,0x5d6f,0x3b25},d={0x2b68,0x5b13,0x52b0,0x1c1d,0x335b},blend={0x26c5,0x4eb2,0x3a95,0x3c73,0x374b},over={0x486c,0x1464,0x70e7,0x796c,0x6a60};
		for(int i=0;i<5;i++){
			int b=0,o=0;for(int c=0;c<3;c++){int at=10-5*c;b|=ColorMatch.arithmetic(32,s[i]>>>at&31,d[i]>>>at&31,op[c],5,false)<<at;o|=ColorMatch.arithmetic(34,s[i]>>>at&31,d[i]>>>at&31,0,5,false)<<at;}
			same(blend[i],b,"blend at 16 bits "+i);same(over[i]&0x7fff,o,"addOver at 16 bits "+i);}
	}
	private static void rows(String what,int mode,int[] op,int... want){
		boolean half=ColorMatch.half(op[0],op[1],op[2]);
		for(int i=0;i<5;i++){int v=0;for(int c=0;c<3;c++){int at=16-8*c;v|=ColorMatch.arithmetic(mode,SOURCE[i]>>>at&255,DEST[i]>>>at&255,op[c],8,half)<<at;}
			same(want[i],v,what+" "+i);}
	}

	/** Through CopyBits: 32 bits onto a one-bit world, by luminance (magenta is dark, yellow light). */
	private static void copies() throws Exception {
		int from=gworld(8,2,32);int[] colors={0xff00ff,0xffff00,0x00ff00,0xff0000,0x808080,0x7f7f7f,0,0xffffff};
		for(int i=0;i<8;i++)setPixel(i,0,colors[i]);
		int to=gworld(8,2,1);
		int box=rect(0,0,1,8);trap(0xa8ec,l(pixMap(from)),l(pixMap(to)),l(box),l(box),w(0),l(0)); // CopyBits srcCopy
		StringBuilder got=new StringBuilder();for(int i=0;i<8;i++)got.append(api.quickDraw().currentPortRgb(i,0)==0?'1':'0');
		check(got.toString().equals("10010110"),"32 bits to one: "+got);
	}

	private static void text() throws Exception {
		int world=gworld(60,20,32);
		int red=color(0xffff,0,0),green=color(0,0xffff,0);
		trap(0xaa14,l(red));trap(0xaa15,l(green)); // RGBForeColor, RGBBackColor
		int[] seen=letters(34);check(seen[0]>0&&seen[1]>0&&seen[2]==0&&seen[3]==0,"addOver: black letters on white boxes "+java.util.Arrays.toString(seen));
		seen=letters(98);check(seen[1]==0&&seen[2]==0,"addOver with the mask bit: only the letters, and black adds nothing "+java.util.Arrays.toString(seen));
		seen=letters(1);check(seen[2]>0&&seen[1]==0,"srcOr: the foreground colour "+java.util.Arrays.toString(seen));
		check(world!=0,"world");
	}
	/** Draws in a text mode on $606060: how many pixels kept it (or had black added), had white added, are red, are anything else. */
	private static int[] letters(int mode) throws Exception {
		for(int v=0;v<20;v++)for(int h=0;h<60;h++)setPixel(h,v,0x606060);
		trap(0xa889,w(mode));trap(0xa893,w(4),w(15)); // TextMode, MoveTo
		byte[] b="HEEH".getBytes(StandardCharsets.ISO_8859_1);int p=memory.allocate(5,2);memory.writeByte(p,4);memory.load(p+1,b);trap(0xa884,l(p)); // DrawString
		int[] n=new int[4];for(int v=0;v<20;v++)for(int h=0;h<60;h++){int c=api.quickDraw().currentPortRgb(h,v);n[c==0x606060?0:c==0x5f5f5f?1:c==0xff0000?2:3]++;}
		return n;
	}

	private static int pixMap(int world) throws Exception {return memory.readLong(memory.readLong(world+2));}
	private static void setPixel(int h,int v,int rgb) throws Exception {trap(0xaa16,w(h),w(v),l(color((rgb>>>16)*257,(rgb>>>8&255)*257,(rgb&255)*257)));} // SetCPixel
	private static int color(int r,int g,int b) throws Exception {int p=memory.allocate(6,2);memory.writeWord(p,r);memory.writeWord(p+2,g);memory.writeWord(p+4,b);return p;}
	private static int gworld(int width,int height,int depth) throws Exception {
		int out=memory.allocate(4,2);cpu.d[0]=0;call(2,0xab1d,l(out),w(depth),l(rect(0,0,height,width)),l(0),l(0),l(0)); // NewGWorld
		int world=memory.readLong(out);check(world!=0,"NewGWorld "+depth);cpu.d[0]=6;call(0,0xab1d,l(world),l(0));return world;} // SetGWorld
	private static int rect(int top,int left,int bottom,int right) throws Exception {
		int r=memory.allocate(8,2);memory.writeWord(r,top);memory.writeWord(r+2,left);memory.writeWord(r+4,bottom);memory.writeWord(r+6,right);return r;}
	private static int[] l(int v){return new int[]{v,4};}
	private static int[] w(int v){return new int[]{v,2};}
	private static void trap(int trap,int[]... args) throws Exception {call(0,trap,args);}
	private static void call(int result,int trap,int[]... args) throws Exception {
		int total=0;for(int[] a:args)total+=a[1];int sp=TOP-1024-total-result,at=sp+total;
		for(int[] a:args){at-=a[1];if(a[1]==4)memory.writeLong(at,a[0]);else memory.writeWord(at,a[0]);}
		cpu.a[7]=sp;api.handle(cpu,trap,0x2000);}
	private static void deleteTree(File f){File[] files=f.listFiles();if(files!=null)for(File c:files)deleteTree(c);f.delete();}
	private static void same(int want,int got,String what){check(want==got,what+": $"+Integer.toHexString(got)+", want $"+Integer.toHexString(want));}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
}
