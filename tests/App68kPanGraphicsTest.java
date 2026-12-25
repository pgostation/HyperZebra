import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * QuickDraw, dialog and list fixes from the XCMDs_Pan check (Oct 25 2026): the System's colour pattern list 'ppt#' 0 (QuickDraw
 * Utilities' NrPixPats / GetIndPixPat, "Patterned Ovals"), its small icons 'SICN' -4000..-3985 (MegaWindow's SICN objects), the
 * Image Compression Manager's StdPix and (F)DecompressImage (QuickDraw Utilities' StdPix and FastDither), SetOrigin on HyperCard's
 * card port (its PixMap describes the screen and is described again at every call), GetCPixel / CopyBits through the card port
 * seeing a picture window over the card (CSEE's IDColor), LNew with procID 0 running an 'LDEF' 0 above the System's (the Yennie
 * eXternals' showListPatch) and Tab in a dialog without an edit text item (ShowModal's alerts). Headless; every fixture is made
 * in code (the patterns and icons are HyperZebra's own).
 */
public class App68kPanGraphicsTest {
	private static final int TOP=0x00fff000;
	private static int pc=0x1000;
	private static M68kMemory memory;private static Mac68kApi api;private static M68kCpu cpu;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-pan-graphics").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			vm(stack);
			pixelPatternList();
			smallIcons();
			stdPix();
			decompressImage();
			cardPortOrigin();
			readsSeeHyperCardWindows();
			listProcZeroTakesOwnLdef();
			tabWithoutEditText();
		}finally{deleteTree(dir);}
		System.out.println("App68kPanGraphicsTest passed");
		System.exit(0);
	}

	/** 'ppt#' 0: a count, offsets, and whole 'ppat' images (8x8, 4 bits per pixel, a colour table), as a System 7 file has 12;
	 *  each one is a pattern QuickDraw fills with (GetPixPat of the image as a 'ppat' resource, FillCRect). */
	static void pixelPatternList() throws Exception {
		int h=trap(4,0xa9a0,0,l(fourcc("ppt#")),w(0)); // GetResource
		check(h!=0,"GetResource('ppt#',0)");
		byte[] b=api.handleContents(h);int n=u2(b,0);
		check(n==12,"12 colour patterns: "+n);
		for(int i=0;i<n;i++){int o=u4(b,2+i*4);
			check(o>=2+4*n&&o+28<=b.length&&u2(b,o)==1,"pattern "+(i+1)+" is a full PixPat image at "+o);
			int map=o+u4(b,o+2),pixels=o+u4(b,o+6),table=o+u4(b,map+42);
			check((u2(b,map+4)&0x3fff)==4&&u2(b,map+32)==4&&u2(b,map+10)==8&&u2(b,map+12)==8,"pattern "+(i+1)+": 8x8 at 4 bits");
			int entries=u2(b,table+6)+1;check(entries>=2&&entries<=16&&table+8+entries*8<=b.length,"pattern "+(i+1)+" has "+entries+" colours");
			for(int k=0;k<32;k++){int v=b[pixels+k]&255;check((v>>4)<entries&&(v&15)<entries,"pattern "+(i+1)+" indexes its own table");}
		}
		// the first one drawn: its top-left pixel is the red of its stripes
		int world=gworld(16,16);
		int first=u4(b,2),size=(n>1?u4(b,6):b.length)-first;
		int image=api.createHandle(java.util.Arrays.copyOfRange(b,first,first+size));
		trap(0,0xa9ab,0,l(image),l(fourcc("ppat")),w(3000),l(pstr(""))); // AddResource
		int pp=trap(4,0xaa0c,0,w(3000)); // GetPixPat
		check(pp!=0,"GetPixPat of the image");
		trap(0,0xaa0e,0,l(rect(0,0,16,16)),l(pp)); // FillCRect
		check(rgb(0,0)==0xdd2020&&rgb(7,0)==0xffffff,"the pattern fills: "+Integer.toHexString(rgb(0,0))+" "+Integer.toHexString(rgb(7,0)));
		setGWorld(world);
	}

	/** 'SICN' -4000..-3985: lists of 16x16 icons, the icon and its mask or the icon alone (as many as in a real System file). */
	static void smallIcons() throws Exception {
		int[] sizes={64,64,64,32,64,64,32,64,32,64,32,64,64,64,32,32};
		for(int id=-4000;id<=-3985;id++){
			int h=trap(4,0xa9a0,0,l(fourcc("SICN")),w(id));
			check(h!=0,"SICN "+id);byte[] b=api.handleContents(h);
			check(b.length==sizes[id+4000],"SICN "+id+" holds "+b.length+" bytes");
			int bits=0;for(int i=0;i<32;i++)bits+=Integer.bitCount(b[i]&255);check(bits>10,"SICN "+id+" has a picture");
			if(b.length==64)for(int i=0;i<32;i++)check((b[i]&~b[32+i]&255)==0,"SICN "+id+": the mask covers the icon");
		}
	}

	/** StdPix(src, srcRect, matrix, mode, ...): the PixMap drawn into the current port where the matrix puts it (scaled 2x, moved). */
	static void stdPix() throws Exception {
		int source=gworld(16,16);rgbFore(0xffff,0,0);trap(0,0xa8a2,0,l(rect(0,0,16,16)));
		int sourceMap=memory.readLong(trap(4,0xab1d,0x00040017,l(source))); // *GetGWorldPixMap
		int world=gworld(64,64);trap(0,0xa8a3,0,l(rect(0,0,64,64)));
		int matrix=matrix(2,0,0,2,10,20);
		trap(0,0xaaa3,0x0c,l(sourceMap),l(rect(0,0,16,16)),l(matrix),w(0),l(0),l(0),l(0),w(0));
		check(rgb(10,20)==0xff0000&&rgb(41,51)==0xff0000,"StdPix drew the source at 10,20 twice its size: "+Integer.toHexString(rgb(10,20)));
		check(rgb(43,25)==0xffffff&&rgb(9,20)==0xffffff,"and nothing outside: "+Integer.toHexString(rgb(43,25)));
		setGWorld(world);
	}

	/** DecompressImage / FDecompressImage of a 'raw ' image (QuickDraw Utilities' FastDither): drawn into the PixMap through the
	 *  matrix or into dstRect; a codec HyperZebra cannot decode is codecUnimpErr. */
	static void decompressImage() throws Exception {
		int world=gworld(64,64);trap(0,0xa8a3,0,l(rect(0,0,64,64)));
		int dst=trap(4,0xab1d,0x00040017,l(world)); // GetGWorldPixMap
		int data=memory.allocate(64,2);for(int i=0;i<16;i++)memory.writeLong(data+i*4,0x0000ff00);
		int desc=api.createHandle(description("raw ",4,4,32,64));
		int err=(short)trap(2,0xaaa3,0x09,l(data),l(desc),l(dst),l(0),l(matrix(1,0,0,1,30,5)),w(0),l(0),l(0),l(0),l(0),l(0),l(0),l(0),l(0));
		check(err==0,"FDecompressImage: "+err);
		check(rgb(30,5)==0x00ff00&&rgb(33,8)==0x00ff00&&rgb(34,9)==0xffffff&&rgb(29,5)==0xffffff,"FDecompressImage drew at 30,5: "+Integer.toHexString(rgb(30,5)));
		err=(short)trap(2,0xaaa3,0x08,l(data),l(desc),l(dst),l(0),l(rect(40,40,48,48)),w(0),l(0));
		check(err==0&&rgb(40,40)==0x00ff00&&rgb(47,47)==0x00ff00&&rgb(48,48)==0xffffff,"DecompressImage scaled into dstRect: "+err);
		int other=api.createHandle(description("zzzz",4,4,32,64));
		err=(short)trap(2,0xaaa3,0x08,l(data),l(other),l(dst),l(0),l(rect(0,0,4,4)),w(0),l(0));
		check(err==-8961,"an unknown codec is codecUnimpErr: "+err);
		setGWorld(world);
	}

	/** HyperCard's card port describes the screen at the window's place, described again at each call of an external: SetOrigin
	 *  moves the PixMap's bounds and the visRgn, and they stay moved (QuickDraw Utilities: SetOrigin, then PaintRect). */
	static void cardPortOrigin() throws Exception {
		QuickDraw68k qd=api.quickDraw();
		int card=cardPort(qd,64,48,30,40);
		int map=memory.readLong(memory.readLong(card+2)),top=(short)memory.readWord(map+6),left=(short)memory.readWord(map+8);
		int port=qd.currentPortAddress();trap(0,0xa873,0,l(card)); // SetPort
		trap(0,0xa878,0,w(-5),w(-7)); // SetOrigin(-5,-7)
		check(qd.describeScreenPort(card,30,40),"described again");
		qd.setVisRgn(card,QdRegion.rect(0,0,48,64));
		map=memory.readLong(memory.readLong(card+2));int vis=memory.readLong(memory.readLong(card+24));
		check((short)memory.readWord(map+6)==top-7&&(short)memory.readWord(map+8)==left-5,"the bounds keep the origin: "+(short)memory.readWord(map+6)+","+(short)memory.readWord(map+8)+" from "+top+","+left);
		check((short)memory.readWord(vis+2)==-7&&(short)memory.readWord(vis+4)==-5,"the visRgn is in the moved coordinates");
		trap(0,0xa8a3,0,l(rect(-7,-5,41,59)));rgbFore(0,0,0);trap(0,0xa8a2,0,l(rect(-7,-5,-3,-1))); // the window's top left corner
		int[] screen=qd.readScreenRgb(30,40,8,8);
		check(screen[0]==0&&screen[3*8+3]==0&&screen[5*8+5]==0xffffff,"PaintRect at local -7,-5 is the window's corner: "+Integer.toHexString(screen[0])+" "+Integer.toHexString(screen[3*8+3])+" "+Integer.toHexString(screen[5*8+5]));
		trap(0,0xa878,0,w(0),w(0));trap(0,0xa873,0,l(port));
	}

	/** Reads through the card port (GetCPixel, CopyBits from it) see HyperCard's windows in front of the card, as the screen of a
	 *  Mac shows them; drawing through the card port does not reach them. */
	static void readsSeeHyperCardWindows() throws Exception {
		QuickDraw68k qd=api.quickDraw();
		int card=cardPort(qd,64,48,30,40);
		int picture=memory.allocate(WindowManager68k.WINDOW_SIZE,4);memory.fill(picture,WindowManager68k.WINDOW_SIZE,0);qd.newWindowPort(picture,8,8,true,true);
		int port=qd.currentPortAddress();
		trap(0,0xa873,0,l(picture));rgbFore(0,0,0xffff);trap(0,0xa8a2,0,l(rect(0,0,8,8)));
		trap(0,0xa873,0,l(card));rgbFore(0,0,0);trap(0,0xa8a3,0,l(rect(0,0,48,64)));
		int color=memory.allocate(6,2);
		trap(0,0xaa17,0,w(12),w(12),l(color)); // GetCPixel(h 12, v 12)
		check(memory.readWord(color)==0xffff&&memory.readWord(color+4)==0xffff,"the card is white there");
		// the picture window at global 50,40 (card-local 10,10) .. 58,48
		qd.hyperCardWindowsInFront=()->new int[]{picture,50,40,40,50,48,58};
		try{
			trap(0,0xaa17,0,w(12),w(12),l(color));
			check(memory.readWord(color)==0&&memory.readWord(color+4)==0xffff,"GetCPixel sees the picture window: "+memory.readWord(color)+","+memory.readWord(color+4));
			trap(0,0xaa17,0,w(20),w(20),l(color));
			check(memory.readWord(color)==0xffff,"and the card beside it");
			int world=gworld(16,16);
			trap(0,0xa8ec,0,l(card+2),l(world+2),l(rect(8,8,24,24)),l(rect(0,0,16,16)),w(0),l(0)); // CopyBits card -> world
			check(rgb(4,4)==0x0000ff&&rgb(1,1)==0xffffff,"CopyBits from the card port sees it too: "+Integer.toHexString(rgb(4,4)));
			trap(0,0xa873,0,l(card));rgbFore(0xffff,0,0);trap(0,0xa8a2,0,l(rect(10,10,12,12)));
			trap(0,0xa873,0,l(picture));
			check(rgb(0,0)==0x0000ff,"drawing through the card port leaves the picture window alone");
		}finally{qd.hyperCardWindowsInFront=null;}
		trap(0,0xa873,0,l(port));
	}

	/** LNew with procID 0 is GetResource('LDEF',0): one above the System's is the list's own definition (lInitMsg reaches it). */
	static void listProcZeroTakesOwnLdef() throws Exception {
		int world=gworld(64,64);
		int calls=memory.allocate(4,2);memory.writeLong(calls,0);
		// ADDQ.L #1,(calls).L; MOVEA.L (SP)+,A0; ADDA.W #20,SP; JMP (A0)
		int ldef=api.createHandle(new byte[]{0x52,(byte)0xb9,(byte)(calls>>>24),(byte)(calls>>>16),(byte)(calls>>>8),(byte)calls,0x20,0x5f,(byte)0xde,(byte)0xfc,0x00,0x14,0x4e,(byte)0xd0});
		int h0=trap(4,0xa9e7,0,l(rect(0,0,40,40)),l(rect(0,0,0,1)),l(0),w(0),l(world),w(0),w(0),w(0),w(0),w(0x44)); // LNew(procID 0) with the System's only
		check(h0!=0&&memory.readLong(calls)==0,"LNew(0): the standard list");
		trap(0,0xa9e7,0,l(h0),w(0x28));
		trap(0,0xa9ab,0,l(ldef),l(fourcc("LDEF")),w(0),l(pstr("own"))); // AddResource
		int h=trap(4,0xa9e7,0,l(rect(0,0,40,40)),l(rect(0,0,0,1)),l(0),w(0),l(world),w(0),w(0),w(0),w(0),w(0x44));
		check(h!=0&&memory.readLong(calls)==1,"LNew(0) ran the LDEF 0 above the System's: "+memory.readLong(calls));
		check(memory.readLong(memory.readLong(h)+64)==ldef,"listDefProc is that LDEF");
		trap(0,0xa9e7,0,l(h),w(0x28)); // LDispose: lCloseMsg
		check(memory.readLong(calls)==2,"lCloseMsg reached it");
		trap(0,0xa9ad,0,l(ldef)); // RemoveResource
		setGWorld(world);
	}

	/** Tab in a dialog with no edit text item (editItem -1) does nothing: it threw IndexOutOfBounds and killed the external. */
	static void tabWithoutEditText() throws Exception {
		// a button "OK" and a static text (placeholder, rect, type, length, data): ShowModal's alerts; with one item the bad index came out right
		byte[] ditl={0,1, 0,0,0,0, 0,70,0,100,0,90,0,120, 4,2,'O','K', 0,0,0,0, 0,10,0,10,0,40,0,120, 8,4,'T','e','x','t'};
		int items=api.createHandle(ditl);
		int d=trap(4,0xa97d,0,l(0),l(rect(60,60,160,260)),l(pstr("T")),w(0x100),w(1),l(-1),w(0),l(0),l(items)); // NewDialog
		check(d!=0,"NewDialog");
		int event=memory.allocate(16,2);memory.fill(event,16,0);memory.writeWord(event,3);memory.writeLong(event+2,0x3009); // keyDown Tab
		int dialogOut=memory.allocate(4,2),hit=memory.allocate(2,2);memory.writeWord(hit,-1);
		int handled=trap(2,0xa980,0,l(event),l(dialogOut),l(hit)); // DialogSelect
		check((handled&0xff00)==0&&memory.readWord(hit)==0,"Tab hits nothing: "+Integer.toHexString(handled)+" item "+memory.readWord(hit));
		memory.writeLong(event+2,0x240d); // Return still hits the default item
		handled=trap(2,0xa980,0,l(event),l(dialogOut),l(hit));
		check(memory.readWord(hit)==1,"Return hits OK: "+memory.readWord(hit));
		trap(0,0xa983,0,l(d)); // DisposeDialog
	}

	// ------------------------------------------------------------------ helpers

	/** A window port described as the screen at global ({@code left},{@code top}), as HyperCard's card port is (CardWindow68k). */
	private static int cardPort(QuickDraw68k qd,int width,int height,int top,int left) throws Exception {
		int card=memory.allocate(WindowManager68k.WINDOW_SIZE,4);memory.fill(card,WindowManager68k.WINDOW_SIZE,0);
		qd.newWindowPort(card,width,height,true,true);
		check(qd.describeScreenPort(card,top,left),"the VM has a screen device");
		qd.setVisRgn(card,QdRegion.rect(0,0,height,width));
		return card;
	}
	private static byte[] description(String codec,int width,int height,int depth,int dataSize){
		byte[] d=new byte[86];put4(d,0,86);System.arraycopy(codec.getBytes(StandardCharsets.ISO_8859_1),0,d,4,4);
		put2(d,32,width);put2(d,34,height);put4(d,36,0x480000);put4(d,40,0x480000);put4(d,44,dataSize);put2(d,48,1);put2(d,82,depth);put2(d,84,-1);
		return d;
	}
	private static int matrix(double a,double b,double c,double d,int tx,int ty) throws Exception {
		int m=memory.allocate(36,2);memory.fill(m,36,0);
		memory.writeLong(m,(int)(a*65536));memory.writeLong(m+4,(int)(b*65536));memory.writeLong(m+12,(int)(c*65536));memory.writeLong(m+16,(int)(d*65536));
		memory.writeLong(m+24,tx<<16);memory.writeLong(m+28,ty<<16);memory.writeLong(m+32,0x40000000);return m;
	}
	private static void vm(OStack stack) throws Exception {
		memory=new M68kMemory();api=new Mac68kApi(memory,stack);cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox is set up
	}
	private static int gworld(int width,int height) throws Exception {
		int out=memory.allocate(4,2);
		int err=(short)trap(2,0xab1d,0,l(out),w(32),l(rect(0,0,height,width)),l(0),l(0),l(0)); // NewGWorld
		check(err==0&&memory.readLong(out)!=0,"NewGWorld: "+err);int world=memory.readLong(out);setGWorld(world);return world;
	}
	private static void setGWorld(int world) throws Exception {trap(0,0xab1d,6,l(world),l(0));}
	private static int rgb(int h,int v) throws Exception {return api.quickDraw().currentPortRgb(h,v);}
	private static void rgbFore(int r,int g,int b) throws Exception {int c=memory.allocate(6,2);memory.writeWord(c,r);memory.writeWord(c+2,g);memory.writeWord(c+4,b);trap(0,0xaa14,0,l(c));}
	private static int rect(int top,int left,int bottom,int right) throws Exception {
		int r=memory.allocate(8,2);memory.writeWord(r,top);memory.writeWord(r+2,left);memory.writeWord(r+4,bottom);memory.writeWord(r+6,right);return r;}
	private static int pstr(String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);int p=memory.allocate(b.length+2,2);memory.writeByte(p,b.length);memory.load(p+1,b);return p;}
	private static int fourcc(String s){byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);return (b[0]&255)<<24|(b[1]&255)<<16|(b[2]&255)<<8|(b[3]&255);}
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
	private static int u2(byte[] b,int o){return (b[o]&255)<<8|b[o+1]&255;}
	private static int u4(byte[] b,int o){return u2(b,o)<<16|u2(b,o+2);}
	private static void put2(byte[] b,int o,int v){b[o]=(byte)(v>>8);b[o+1]=(byte)v;}
	private static void put4(byte[] b,int o,int v){put2(b,o,v>>>16);put2(b,o+2,v);}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
