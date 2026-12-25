import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * MacintoshGarden831-838 sweep (Nov 4 2026):
 * <ul>
 * <li>A program with a PNG decoder of its own (its code holds "IHDR") gets host PNG files as they are, not the PICT copy:
 * Abbaye des Morts (an SDL port) read "graphics/intro.png" through fopen and IMG_Load failed on the PICT.</li>
 * <li>A file on a locked volume opens with write permission; the first write answers wPrErr (IM Files): the MacPopulous
 * floppy's installer opens the resource fork it copies with fsRdWrPerm, got wPrErr from OpenRF and installed the game
 * without its resource fork.</li>
 * <li>PowerPC StackSpace counts from the application limit when the program raised it into the stack: Abalone 1.5.1 gives
 * the heap all but 64K of its stack (SetApplLimit(GetApplLimit() + 1K) while StackSpace() > 64K) and looped for ever.</li>
 * <li>InitWindows loads the program's 'pltt' 0 into an indexed screen's colour table: Achtung Spitfire opens the port it copies
 * all its pictures through before its first window, and its colour table kept the standard colours (rainbow noise).</li>
 * <li>SndStartFilePlay with fRefNum 0 answers badFormat whatever resNum names, an existing 'snd ' too, as Sound Manager 3.3
 * measured in Basilisk II (SFPTest): it used to play the resource.</li>
 * </ul>
 * The stackspace, palette and fileplay parts launch programs: run with a display.
 */
public class App68kGarden831Test {
	private static final int PB=0x2000,NAME=0x2100,BUFFER=0x4000;
	private static M68kMemory memory;private static M68kCpu cpu;private static FileManager68k fm;

	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden831-test").toFile();
		System.setProperty("user.home",root.getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("png"))pngForPngReaders();
		if(only.isEmpty()||only.equals("locked"))writeOpenOnLockedVolume();
		if(only.isEmpty()||only.equals("stackspace"))PpcCarbonHarness.run("StackSpaceApplLimit",App68kGarden831Test::stackSpaceFromApplLimit);
		if(only.isEmpty()||only.equals("palette"))defaultPaletteAtInitWindows();
		if(only.isEmpty()||only.equals("fileplay"))filePlayWithoutFile();
		System.out.println("App68kGarden831Test passed");
		System.exit(0);
	}

	private static void fileManager(File volume){
		memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);cpu=new M68kCpu(memory,0x1000,api);
		List<File> volumes=new ArrayList<File>(Arrays.asList(volume));List<String> names=new ArrayList<String>(Arrays.asList("Vol"));
		fm=new FileManager68k(memory,StackTextEncoding.ROMAN,volumes,names);fm.setRequester("Prog");
	}

	static void pngForPngReaders() throws Exception {
		File volume=Files.createTempDirectory("hz-garden831-png").toFile();
		BufferedImage image=new BufferedImage(8,4,BufferedImage.TYPE_INT_RGB);
		File photo=new File(volume,"intro.png");Files.write(photo.toPath(),PictureFile68k.png(image));byte[] png=Files.readAllBytes(photo.toPath());
		File reader=new File(volume,"Reader"),older=new File(volume,"Older");
		Files.write(reader.toPath(),"Joy!peff...png_sig_cmp IHDR IDAT".getBytes(StandardCharsets.US_ASCII));
		Files.write(older.toPath(),"Joy!peff...DrawPicture".getBytes(StandardCharsets.US_ASCII));
		check(PictureFile68k.readsPng(reader),"a program with \"IHDR\" in its code reads PNG");
		check(!PictureFile68k.readsPng(older),"a program without it does not");
		FileManager68k.pngPictureFiles=true;

		fileManager(volume);
		check(getFileInfo("intro.png")[0]==0x50494354,"a program that knows no PNG sees a PICT");
		fileManager(volume);fm.setProgramReadsPng(true);
		int[] info=getFileInfo("intro.png");
		check(info[0]==0x504E4766,"a PNG reader sees the PNG's type: "+Integer.toHexString(info[0]));
		check(info[2]==png.length,"and its length: "+info[2]);
		int ref=open("intro.png",1);
		check(Arrays.equals(png,read(ref,png.length)),"a PNG reader reads the PNG's own bytes");
		close(ref);
	}

	static void writeOpenOnLockedVolume() throws Exception {
		File volume=Files.createTempDirectory("hz-garden831-locked").toFile();
		File game=new File(volume,"Game");Files.write(game.toPath(),"DATA".getBytes(StandardCharsets.US_ASCII));
		fileManager(volume);fm.lockVolume(volume);
		int ref=open("Game",3);
		check(ref!=0,"fsRdWrPerm opens a file on a locked volume");
		check(Arrays.equals("DATA".getBytes(StandardCharsets.US_ASCII),read(ref,4)),"and it reads");
		memory.writeWord(PB+24,ref);memory.load(BUFFER,new byte[]{1,2});memory.writeLong(PB+32,BUFFER);memory.writeLong(PB+36,2);memory.writeWord(PB+44,1);memory.writeLong(PB+46,0);
		call(0xa003);check(result()==-44,"the write answers wPrErr: "+result());
		close(ref);
		check(Arrays.equals("DATA".getBytes(StandardCharsets.US_ASCII),Files.readAllBytes(game.toPath())),"the file is unchanged");
		name("Game");memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);memory.writeByte(PB+27,3);call(0xa00a);
		check(result()==0,"OpenRF with fsRdWrPerm on a locked volume: "+result());
		close((short)memory.readWord(PB+24));
		name("New");memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);call(0xa008);
		check(result()==-44,"Create still answers wPrErr: "+result());
	}

	static void stackSpaceFromApplLimit(PpcCarbonHarness h) throws Exception {
		int saved=h.memory.readLong(0x130);
		int whole=PpcSampleApp6Test.lib(h,"StackSpace");
		h.check("the whole stack at first: "+whole,whole>0x20000);
		int sp=h.rt.stackBase+whole;
		h.memory.writeLong(0x130,sp-0x8000);
		int left=PpcSampleApp6Test.lib(h,"StackSpace");
		h.check("StackSpace counts from ApplLimit raised into the stack: "+Integer.toHexString(left),left>0x7000&&left<=0x8000);
		h.memory.writeLong(0x130,h.rt.stackBase-0x1000);
		h.eq("an ApplLimit below the stack leaves it whole",whole,PpcSampleApp6Test.lib(h,"StackSpace"));
		h.memory.writeLong(0x130,saved);
	}

	static byte[] paletteCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42a7,0xaa2a,0x205f);                                     // GetMainDevice -> A0
		a.w(0x2050,0x2068,0x0016,0x2050,0x2068,0x002a,0x2050);        // (**(**gd).gdPMap).pmTable -> its ColorTable
		a.w(0x2b68,0x0032,0xfe80,0x3b68,0x0036,0xfe84);               // entry 5's red/green, blue -> -$180(A5)
		a.w(0x7001,0x2b40,0xfe78);                                     // done mark -$188(A5)
		a.label("idle");a.w(0x4267,0x3f3c,0xffff,0x486d,0xfe40,0x2f3c,0x0000,0x0010,0x42a7,0xa860,0x544f,0x60e8);
		return a.assemble();
	}

	static void defaultPaletteAtInitWindows() throws Exception {
		System.setProperty("hz68k.depth","8");QuickDraw68k.screenDepth=8; // an indexed screen, also when an earlier part loaded QuickDraw68k
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-garden831-test");
		if(dir.exists())DiskImages.deleteTree(dir);
		dir.mkdirs();
		ResourceFile68k rf=new ResourceFile68k(new File(dir,"PaletteFirst"));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,paletteCode()));
		// 'pltt' 0: 256 tolerant entries (tolerance 0) of a green ramp; entry 5 = 0x1212 0x5656 0x9a9a
		byte[] pltt=new byte[16+256*16];pltt[0]=1;
		for(int i=0;i<256;i++){int e=16+i*16;pltt[e+2]=(byte)i;pltt[e+3]=(byte)i;pltt[e+7]=2;}
		byte[] five={0x12,0x12,0x56,0x56,(byte)0x9a,(byte)0x9a};System.arraycopy(five,0,pltt,16+5*16,6);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("pltt"),0,null,0,pltt));
		rf.write();
		MacApp68k p=MacApp68k.launch(rf.file,null);
		if(!App68kSmokeTest.waitForLong(p,-0x188,15000))throw new AssertionError("the program did not reach its done mark: "+p.exitMessage);
		int a5=p.a5,red=p.memory.readWord(a5-0x180),green=p.memory.readWord(a5-0x17e),blue=p.memory.readWord(a5-0x17c);
		System.out.println(String.format("screen colour 5 after InitWindows with 'pltt' 0: %04X %04X %04X",red,green,blue));
		p.forceQuit();
		check(red==0x1212&&green==0x5656&&blue==0x9a9a,"InitWindows did not load the default palette into the screen's colour table");
	}

	static byte[] filePlayCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x4267,0x42a7,0x4267,0x3f3c,0x0080,0x42a7,0x42a7,0x42a7,0x42a7,0x4227); // SndStartFilePlay(NIL, 0, 128, 0, NIL, NIL, NIL, FALSE)
		a.w(0x203c,0x0d00,0x0008,0xa800,0x3b5f,0xfe80);   // its result -> -$180(A5)
		a.w(0x7001,0x2b40,0xfe78);                         // done mark -$188(A5)
		a.label("idle");a.w(0x4267,0x3f3c,0xffff,0x486d,0xfe40,0x2f3c,0x0000,0x0010,0x42a7,0xa860,0x544f,0x60e8);
		return a.assemble();
	}

	static void filePlayWithoutFile() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-garden831-fileplay");
		if(dir.exists())DiskImages.deleteTree(dir);
		dir.mkdirs();
		ResourceFile68k rf=new ResourceFile68k(new File(dir,"FilePlay"));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,filePlayCode()));
		// 'snd ' 128, format 1: sampledSynth, bufferCmd to a 4-sample header at 20
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("snd "),128,null,0,new byte[]{0,1,0,1,0,5,0,0,0,(byte)0x80,0,1,(byte)0x80,0x51,0,0,0,0,0,20,
			0,0,0,0,0,0,0,4,0x56,(byte)0xee,(byte)0x8b,(byte)0xa3,0,0,0,0,0,0,0,0,0,60,(byte)0x80,(byte)0x80,(byte)0x80,(byte)0x80}));
		rf.write();
		MacApp68k p=MacApp68k.launch(rf.file,null);
		if(!App68kSmokeTest.waitForLong(p,-0x188,15000))throw new AssertionError("the program did not reach its done mark: "+p.exitMessage);
		int result=(short)p.memory.readWord(p.a5-0x180);
		System.out.println("SndStartFilePlay(NIL, 0, 128, ...) with 'snd ' 128 there = "+result);
		p.forceQuit();
		check(result==-206,"SndStartFilePlay with fRefNum 0 is badFormat (Sound Manager 3.3), not a resource play: "+result);
	}

	private static void name(String name) throws Exception {byte[] b=name.getBytes(StandardCharsets.US_ASCII);memory.writeByte(NAME,b.length);memory.load(NAME+1,b);}
	private static void call(int trap) throws Exception {cpu.a[0]=PB;fm.handle(cpu,trap);}
	private static int result(){return (short)cpu.d[0];}
	private static int open(String file,int permission) throws Exception {name(file);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);memory.writeByte(PB+27,permission);call(0xa000);check(result()==0,"Open "+file+": "+result());return (short)memory.readWord(PB+24);}
	private static void close(int ref) throws Exception {memory.writeWord(PB+24,ref);call(0xa001);check(result()==0,"Close: "+result());}
	private static byte[] read(int ref,int count) throws Exception {memory.writeWord(PB+24,ref);memory.writeLong(PB+32,BUFFER);memory.writeLong(PB+36,count);memory.writeWord(PB+44,1);memory.writeLong(PB+46,0);call(0xa002);int actual=memory.readLong(PB+40);byte[] b=new byte[actual];for(int i=0;i<actual;i++)b[i]=(byte)memory.readByte(BUFFER+i);return b;}
	private static int[] getFileInfo(String file) throws Exception {name(file);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);memory.writeWord(PB+28,0);call(0xa00c);check(result()==0,"GetFInfo "+file+": "+result());return new int[]{memory.readLong(PB+32),memory.readLong(PB+36),memory.readLong(PB+54)};}
	private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
