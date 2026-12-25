import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * MacintoshGarden839-843 sweep (Nov 4 2026):
 * <ul>
 * <li>Carbon's GetPortPenPixPat on a port without the colour layout (a GetNewDialog/NewWindow window, a classic GrafPort) gives
 * the port's 8-byte pattern as a pattern PixPat: Asshole II's dialog had pnPat's black bytes read as the PixPat Handle
 * FFFFFFFF and CopyPixPat crashed the game at its first frame.</li>
 * <li>SetPortPenPixPat/SetPortBackPixPat copy the pattern into the port's own PixPat: the program saves the pattern into a
 * NewPixPat, puts it back and disposes of it, and the port kept the disposed Handle.</li>
 * <li>DrawThemeTextBox draws the text over what is there (no erase) and, with wrapToWidth false, still justifies it in the box:
 * Asshole II's white player names on black plates were white bars, and its right-justified score-board names were drawn at
 * x = 32000 - width.</li>
 * <li>DrawPicture's bit-map opcodes keep to the shape of the clipRgn, not its bounding box: A Farewell to Kings draws its About
 * picture through a clipRgn with a hole cut for each text box, and the picture went over the registration texts.</li>
 * <li>An FSSpec (vRefNum, fsRtParID, volume name) is that volume: StuffIt InstallerMaker's "Install into" with a volume
 * chosen at the desktop level opened the volume in the Standard File dialog instead of installing (Akeyan Enigma).</li>
 * <li>A window grown by SizeWindow is filled with its content colour at its new size: Air Hockey makes its black 'wctb'
 * backdrop the size of the screen while hidden, and all but the WIND's 240x200 stayed white around the game.</li>
 * <li>A disk image's copy-protected file (MFS flFlags / HFS filFlags bit 6) shows that bit in ioFlAttrib: Airborne! (1984)
 * checks it on "Please don't steal me!" and took the disk for a pirated copy.</li>
 * </ul>
 * Headless.
 */
public class App68kGarden839Test {
	private static final int PB=0x2000,NAME=0x2100;
	private static M68kMemory memory;private static M68kCpu cpu;private static FileManager68k fm;

	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden839-test").toFile();
		System.setProperty("user.home",root.getPath());
		System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("pixpat"))PpcCarbonHarness.run("qdappGarden839PixPat",App68kGarden839Test::portPatterns);
		if(only.isEmpty()||only.equals("themetext"))PpcCarbonHarness.run("qdappGarden839ThemeText",App68kGarden839Test::themeTextBox);
		if(only.isEmpty()||only.equals("pictclip"))PpcCarbonHarness.run("qdappGarden839PictClip",App68kGarden839Test::pictureThroughShapedClip);
		if(only.isEmpty()||only.equals("volumespec"))PpcCarbonHarness.run("qdappGarden839VolumeSpec",App68kGarden839Test::volumeSpec);
		if(only.isEmpty()||only.equals("copyprotect"))copyProtectedFile();
		if(only.isEmpty()||only.equals("growfill")){System.setProperty("hz68k.depth","8");QuickDraw68k.screenDepth=8;PpcCarbonHarness.run("qdappGarden839GrowFill",App68kGarden839Test::grownWindowFill);}
		System.out.println("App68kGarden839Test passed");
		System.exit(0);
	}

	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {
		int r=h.alloc(8);h.memory.writeWord(r,top);h.memory.writeWord(r+2,left);h.memory.writeWord(r+4,bottom);h.memory.writeWord(r+6,right);return r;
	}
	static void color(PpcCarbonHarness h,int rgb,int value) throws Exception {
		h.memory.writeWord(rgb,(value>>>16&255)*257);h.memory.writeWord(rgb+2,(value>>>8&255)*257);h.memory.writeWord(rgb+4,(value&255)*257);
	}
	/** A 32-bit world over a buffer of ours, {@code width} x {@code height}; returns {world, buffer, rowBytes}. */
	static int[] world(PpcCarbonHarness h,int width,int height) throws Exception {
		int rowBytes=width*4,buf=h.alloc(rowBytes*height),slot=h.alloc(4);
		h.eq("NewGWorldFromPtr",0,(short)h.call("NewGWorldFromPtr",slot,32,rect(h,0,0,height,width),0,0,0,buf,rowBytes));
		return new int[]{h.readLong(slot),buf,rowBytes};
	}
	static int pixel(PpcCarbonHarness h,int[] w,int x,int y) throws Exception {return h.readLong(w[1]+y*w[2]+x*4)&0xffffff;}
	static void fill(PpcCarbonHarness h,int[] w,int width,int height,int value) throws Exception {
		int rgb=h.alloc(6);h.call("SetGWorld",w[0],0);color(h,rgb,value);h.call("RGBForeColor",rgb);h.call("PaintRect",rect(h,0,0,height,width));
	}

	static void portPatterns(PpcCarbonHarness h) throws Exception {
		int w=h.call("NewWindow",0,rect(h,50,60,150,260),h.pstr("Classic"),1,0,-1,1,0);h.check("window",w!=0);
		int port=h.call("GetWindowPort",w);
		int saved=h.call("NewPixPat");
		h.eq("GetPortPenPixPat answers the Handle",saved,h.call("GetPortPenPixPat",port,saved));
		int data=h.readLong(saved);
		h.eq("a classic port's pen comes out as a pattern PixPat",0,(short)h.readWord(data));
		h.eq("holding pnPat's black (pat1Data)",0xffffffff,h.readLong(data+20));h.eq("all of it",0xffffffff,h.readLong(data+24));
		h.call("DisposePixPat",saved);

		int[] gw=world(h,16,8);fill(h,gw,16,8,0xffffff);
		int pen=h.call("NewPixPat");h.call("GetPortPenPixPat",gw[0],pen);
		int white=h.alloc(8);h.memory.fill(white,8,0);h.call("SetGWorld",gw[0],0);h.call("PenPat",white); // the pen changed meanwhile
		h.call("SetPortPenPixPat",gw[0],pen);
		h.call("DisposePixPat",pen);
		h.check("the port keeps a PixPat of its own, not the program's disposed one",h.readLong(gw[0]+58)!=pen);
		h.call("SetGWorld",gw[0],0);h.call("ForeColor",33);h.call("PaintRect",rect(h,1,1,4,4)); // blackColor ink: the pattern decides
		h.eq("the pattern put back paints (black)",0,pixel(h,gw,2,2));
		h.eq("outside the rectangle untouched",0xffffff,pixel(h,gw,10,6));
	}

	static void themeTextBox(PpcCarbonHarness h) throws Exception {
		int[] gw=world(h,80,20);fill(h,gw,80,20,0xff0000);
		int rgb=h.alloc(6);color(h,rgb,0xffffff);h.call("RGBForeColor",rgb);
		h.call("DrawThemeTextBox",h.cfstr("Abc"),0,1,0,rect(h,2,2,18,78),-1,0); // kThemeSystemFont, active, no wrap, teFlushRight
		h.eq("the box is not erased (left of the right-justified text)",0xff0000,pixel(h,gw,4,10));
		int lit=0;for(int y=2;y<18;y++)for(int x=50;x<78;x++)if(pixel(h,gw,x,y)!=0xff0000)lit++;
		h.check("the text is in the box, at its right edge ("+lit+" pixels)",lit>8);
	}

	static void pictureThroughShapedClip(PpcCarbonHarness h) throws Exception {
		int[] source=world(h,16,16);fill(h,source,16,16,0x0000ff);
		int[] gw=world(h,16,16);fill(h,gw,16,16,0xff0000);
		h.call("SetGWorld",gw[0],0);
		int frame=rect(h,0,0,16,16);
		int picture=h.call("OpenPicture",frame);h.check("picture",picture!=0);
		h.call("CopyBits",h.call("GetPortBitMapForCopyBits",source[0]),h.call("GetPortBitMapForCopyBits",gw[0]),frame,frame,0,0);
		h.call("ClosePicture");
		fill(h,gw,16,16,0xff0000);
		int clip=h.call("NewRgn"),hole=h.call("NewRgn");
		h.call("RectRgn",clip,frame);h.call("RectRgn",hole,rect(h,4,4,8,8));h.call("DiffRgn",clip,hole,clip);
		h.call("SetGWorld",gw[0],0);h.call("SetClip",clip);
		h.call("DrawPicture",picture,frame);
		h.eq("the picture is drawn where the clip allows",0x0000ff,pixel(h,gw,1,1));
		h.eq("and not in the hole the clip has",0xff0000,pixel(h,gw,5,5));
	}

	static void volumeSpec(PpcCarbonHarness h) throws Exception {
		FileSystem68k files=h.rt.toolbox.files;File root=files.fileManager.directoryForId(2,0);h.check("a boot volume",root!=null);
		String name=files.fileManager.volumeNameOf(root);int vRef=files.fileManager.volumeRefNumFor(root);
		h.eq("(vRefNum, fsRtParID, its name) is the volume's root",root.getCanonicalFile(),files.fileFor(vRef,1,name).getCanonicalFile());
		h.eq("so is (0, fsRtParID, its name)",root.getCanonicalFile(),files.fileFor(0,1,name).getCanonicalFile());
	}

	static void grownWindowFill(PpcCarbonHarness h) throws Exception {
		int w=h.call("NewCWindow",0,rect(h,40,0,240,240),h.pstr("Backdrop"),0,2,-1,0,0);h.check("window",w!=0);
		int table=h.call("NewHandle",48),t=h.readLong(table);h.memory.fill(t,48,0);h.memory.writeWord(t+6,4);for(int i=0;i<5;i++)h.memory.writeWord(t+8+i*8,i); // every part black
		h.call("SetWinColor",w,table);
		h.call("MoveWindow",w,0,0,0);h.call("SizeWindow",w,800,600,1);h.call("ShowWindow",w);
		int[] buffer=h.rt.toolbox.api.quickDraw().windowPortPixels(h.call("GetWindowPort",w));
		h.eq("an 8-bit window buffer",8,buffer[4]);
		h.eq("the WIND's own area is the content colour (black, index 255)",255,h.readByte(buffer[0]+10*buffer[1]+10));
		h.eq("so is what SizeWindow added",255,h.readByte(buffer[0]+500*buffer[1]+700));
	}

	/** An 800K MFS disk with two empty files: "Please don't steal me!" copy-protected (flFlags $C0), "Open" not ($80). */
	static byte[] mfsDisk(){
		byte[] d=new byte[819200];
		int m=1024;w2(d,m,0xD2D7);w2(d,m+12,2);w2(d,m+14,4);w2(d,m+16,12);w2(d,m+18,391);w4(d,m+20,1024);w4(d,m+24,8192);w2(d,m+28,16);w4(d,m+30,3);w2(d,m+34,391);
		byte[] name="Protected".getBytes(StandardCharsets.US_ASCII);d[m+36]=(byte)name.length;System.arraycopy(name,0,d,m+37,name.length);
		int at=4*512;at=entry(d,at,0xC0,"ZEROSBSI",0xC000,1,"Please don't steal me!");entry(d,at,0x80,"TEXTttxt",0,2,"Open");
		return d;
	}
	private static int entry(byte[] d,int at,int flags,String typeCreator,int finderFlags,int number,String name){
		d[at]=(byte)flags;System.arraycopy(typeCreator.getBytes(StandardCharsets.US_ASCII),0,d,at+2,8);w2(d,at+10,finderFlags);w4(d,at+18,number);
		byte[] n=name.getBytes(StandardCharsets.US_ASCII);d[at+50]=(byte)n.length;System.arraycopy(n,0,d,at+51,n.length);
		at+=51+n.length;return at+(at&1);
	}
	private static void w2(byte[] d,int o,int v){d[o]=(byte)(v>>>8);d[o+1]=(byte)v;}
	private static void w4(byte[] d,int o,int v){w2(d,o,v>>>16);w2(d,o+2,v);}

	static void copyProtectedFile() throws Exception {
		File dir=Files.createTempDirectory("hz-garden839-mfs").toFile();
		File image=new File(dir,"Protected.dsk");Files.write(image.toPath(),mfsDisk());
		DiskImages.Mounted mounted=DiskImages.mount(image,null);
		memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);cpu=new M68kCpu(memory,0x1000,api);
		List<File> volumes=new ArrayList<File>(Arrays.asList(mounted.folder));List<String> names=new ArrayList<String>(Arrays.asList(mounted.name));
		fm=new FileManager68k(memory,StackTextEncoding.ROMAN,volumes,names);fm.setRequester("Prog");fm.lockVolume(mounted.folder);
		int attributes=fileAttributes("Please don't steal me!");
		check((attributes&0x40)!=0,"the copy-protected file has ioFlAttrib bit 6: $"+Integer.toHexString(attributes));
		check((memory.readWord(PB+40)&0xc000)==0xc000,"its Finder flags come through: $"+Integer.toHexString(memory.readWord(PB+40)));
		check((fileAttributes("Open")&0x40)==0,"the other file has not");
	}
	private static int fileAttributes(String file) throws Exception {
		byte[] b=file.getBytes(StandardCharsets.US_ASCII);memory.writeByte(NAME,b.length);memory.load(NAME+1,b);
		memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);memory.writeWord(PB+28,0);cpu.a[0]=PB;fm.handle(cpu,0xa00c);
		check((short)cpu.d[0]==0,"GetFInfo "+file+": "+(short)cpu.d[0]);return memory.readByte(PB+30);
	}
	private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
