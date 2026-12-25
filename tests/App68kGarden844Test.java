import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * MacintoshGarden844-849 sweep (Nov 6-7 2026):
 * <ul>
 * <li>The default directory outlives a working directory that named it: Al Unser Jr. goes OpenWD(its folder), SetVol, CloseWD and its
 * next GetVol read the volume's root, so it found no data file and stayed on a black screen.</li>
 * <li>A file typed 'TEXT' that is mostly control bytes is data: two of its pictures hold no NUL, and their $0A pixels became $0D.</li>
 * <li>An indexed PixMap with an empty colour table (what OpenCPort leaves on a direct screen) moves its pixels as screen indexes: read
 * as a grey ramp, the cockpit came out white and the title screen black.</li>
 * <li>Colours written straight into a blacked-out device table count, their seed unchanged: Alphabet Blocks' pictures were matched to
 * the remembered black table and stayed black and white.</li>
 * <li>"２５６色カラーでお楽しみください" asks for a 256-colour screen (ALICE CATCHER quit on its OK).</li>
 * <li>System Folder:Extensions:QuickTime(TM) answers as an open file while QuickTime is built in (All Good Things... quit at once).</li>
 * </ul>
 * MacApp68k starts Director 4 projectors (creator 'PJ93') at 8 bits and ScreenBitmap takes indexes: they need a hosted program,
 * checked by hand (Dr. Brain's Lost Mind demo, Al Unser Jr. at 1600x1200).
 */
public class App68kGarden844Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden844-test").toFile();
		System.setProperty("user.home",root.getPath());
		System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("textdata"))textData();
		if(only.isEmpty()||only.equals("fullwidth"))fullWidthRequest();
		if(only.isEmpty()||only.equals("defaultdir"))PpcCarbonHarness.run("qdappGarden844DefaultDir",App68kGarden844Test::defaultDirectory);
		if(only.isEmpty()||only.equals("quicktime"))PpcCarbonHarness.run("qdappGarden844QuickTime",App68kGarden844Test::quickTimeFile);
		System.setProperty("hz68k.depth","8");QuickDraw68k.screenDepth=8;
		if(only.isEmpty()||only.equals("emptytable"))PpcCarbonHarness.run("qdappGarden844EmptyTable",App68kGarden844Test::emptyTable);
		if(only.isEmpty()||only.equals("pokedtable"))PpcCarbonHarness.run("qdappGarden844PokedTable",App68kGarden844Test::pokedTable);
		System.out.println("App68kGarden844Test passed");
		System.exit(0);
	}

	static void textData() throws Exception {
		byte[] picture=new byte[1000];for(int i=0;i<picture.length;i++)picture[i]=(byte)(i%7==0?10:1+i%250); // no NUL, line feeds among pixels
		check(TextFile68k.sniff(picture,true)==null,"a picture in a TEXT file stays as it is");
		check(TextFile68k.sniff("one line\ntwo lines\n".getBytes("US-ASCII"),true)!=null,"text with line feeds is converted");
		byte[] jis="\u001b$B$\"$$\u001b(B\n\u001b$B$&$(\u001b(B\n".getBytes("ISO-8859-1");
		check(TextFile68k.sniff(jis,true)!=null,"so is ISO-2022-JP text, escapes and all");
	}

	static void fullWidthRequest() throws Exception {
		Charset sjis=Charset.forName("Shift_JIS");
		check(IndexedScreenText.find("２５６色カラーでお楽しみくださいませ。".getBytes(sjis))!=null,"full-width 256 colours, to enjoy");
		check(IndexedScreenText.find("２５６色パレット".getBytes(sjis))==null,"a palette of 256 colours asks for nothing");
	}

	static void defaultDirectory(PpcCarbonHarness h) throws Exception {
		FileManager68k fm=h.rt.toolbox.files.fileManager;File root=FileSystem68k.bootVolumeDirectory();File folder=new File(root,"Racing");h.check("a folder",folder.mkdirs()||folder.isDirectory());
		int pb=h.alloc(122);h.memory.fill(pb,122,0);h.memory.writeLong(pb+18,h.pstr(fm.volumeNameOf(root)+":Racing"));h.memory.writeLong(pb+28,0x4a4f4a4f);
		h.eq("OpenWD",0,(short)h.call("PBOpenWDSync",pb));
		int wd=(short)h.memory.readWord(pb+22);
		h.eq("SetVol",0,(short)h.call("SetVol",0,wd));
		h.eq("CloseWD",0,(short)h.call("PBCloseWDSync",pb));
		int vRef=h.alloc(2),dir=h.alloc(4);
		h.eq("HGetVol",0,(short)h.call("HGetVol",0,vRef,dir));
		h.eq("the default directory is still the folder",folder.getCanonicalFile(),fm.directoryForId(h.readLong(dir),0).getCanonicalFile());
	}

	static void quickTimeFile(PpcCarbonHarness h) throws Exception {
		FileManager68k fm=h.rt.toolbox.files.fileManager;File root=FileSystem68k.bootVolumeDirectory();new File(root,"System Folder/Extensions").mkdirs();
		String extensions=fm.volumeNameOf(root)+":System Folder:Extensions:";
		int pb=h.alloc(122);h.memory.fill(pb,122,0);h.memory.writeLong(pb+18,h.pstr(extensions+"QuickTimeª"));
		h.eq("it is there",0,(short)h.call("PBGetCatInfoSync",pb));
		h.check("and open",(h.readByte(pb+30)&0x80)!=0);h.eq("an extension",0x494e4954,h.readLong(pb+32));
		h.memory.fill(pb,122,0);h.memory.writeLong(pb+18,h.pstr(extensions+"QuickTimeª"));h.memory.writeWord(pb+28,0);
		h.eq("for PBGetFInfo too",0,(short)h.call("PBGetFInfoSync",pb));
		h.memory.fill(pb,122,0);h.memory.writeLong(pb+18,h.pstr(extensions+"Something Else"));
		h.eq("nothing else is",-43,(short)h.call("PBGetCatInfoSync",pb));
	}

	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {
		int r=h.alloc(8);h.memory.writeWord(r,top);h.memory.writeWord(r+2,left);h.memory.writeWord(r+4,bottom);h.memory.writeWord(r+6,right);return r;
	}
	static int[] windowPixels(PpcCarbonHarness h,int window) throws Exception {return h.rt.toolbox.api.quickDraw().windowPortPixels(h.call("GetWindowPort",window));}
	static int deviceTable(PpcCarbonHarness h) throws Exception {
		int device=h.readLong(h.call("GetGDevice")),map=h.readLong(h.readLong(device+22));return h.readLong(map+42);
	}

	static void emptyTable(PpcCarbonHarness h) throws Exception {
		int window=h.call("NewCWindow",0,rect(h,40,0,140,100),h.pstr("Screen"),1,0,-1,0,0);h.check("window",window!=0);
		int port=h.alloc(0x6c);h.call("OpenCPort",port);
		int map=h.readLong(h.readLong(port+2)),table=h.readLong(map+42),buffer=h.alloc(64);
		h.memory.writeWord(h.readLong(table)+6,0xffff); // what a direct device's PixMap carries
		h.memory.fill(buffer,64,200);
		h.memory.writeLong(map,buffer);h.memory.writeWord(map+4,0x8000|8);h.memory.writeWord(map+6,0);h.memory.writeWord(map+8,0);h.memory.writeWord(map+10,8);h.memory.writeWord(map+12,8);
		int colors=h.alloc(8*256);h.memory.fill(colors,8*256,0);h.call("SetEntries",0,255,colors); // faded out
		h.call("SetPortWindowPort",window);
		int from=rect(h,0,0,8,8),to=rect(h,10,10,18,18),target=h.call("GetWindowPort",window);
		h.call("CopyBits",port+2,h.call("GetPortBitMapForCopyBits",target),from,to,0,0);
		int[] pixels=windowPixels(h,window);h.eq("an 8-bit window",8,pixels[4]);
		h.eq("the pixel value arrives as it is",200,h.readByte(pixels[0]+12*pixels[1]+12));
	}

	static void pokedTable(PpcCarbonHarness h) throws Exception {
		int window=h.call("NewCWindow",0,rect(h,40,0,140,100),h.pstr("Screen"),1,0,-1,0,0);h.check("window",window!=0);
		h.call("SetPortWindowPort",window);
		int colors=h.alloc(8*256);h.memory.fill(colors,8*256,0);h.call("SetEntries",0,255,colors); // all black
		int rgb=h.alloc(6);h.memory.fill(rgb,6,0);h.call("RGBForeColor",rgb);h.call("PaintRect",rect(h,0,0,4,4)); // matched against black
		int data=h.readLong(deviceTable(h)),entry=data+8+77*8;
		h.memory.writeWord(entry+2,0x1200);h.memory.writeWord(entry+4,0x5600);h.memory.writeWord(entry+6,0x9a00); // the palette comes in behind the seed's back
		h.memory.writeWord(rgb,0x1200);h.memory.writeWord(rgb+2,0x5600);h.memory.writeWord(rgb+4,0x9a00);h.call("RGBForeColor",rgb);
		h.call("PaintRect",rect(h,10,10,20,20));
		int[] pixels=windowPixels(h,window);
		h.eq("the colour is found where the table has it now",77,h.readByte(pixels[0]+12*pixels[1]+12));
	}

	private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
