import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden854-857 sweep (Nov 7 2026):
 * <ul>
 * <li>GetPixBaseAddr and CopyBits follow a program's own PixMap whose pmVersion says baseAddr is a Handle: Coldstone (Anira) wrote its
 * decoded PNGs over the master pointers and crashed.</li>
 * <li>CheckUpdate answers from the update regions: Coldstone redraws only when it says TRUE, and its window stayed white.</li>
 * <li>A DrawChar into a GWorld is plain black glyphs: Coldstone reads its font sheet back pixel by pixel and keeps only black ones.</li>
 * <li>A program that tests pixelSize against 16, 24 or 32 and goes to _ExitToShell starts on an 8-bit screen: Anyone for Cards left
 * without a word on a 32-bit one.</li>
 * <li>"." and ".." are names like any other: Attack of the Ma-Ma's installer creates a folder called ".".</li>
 * <li>'sdec' '.mp3' can be found: Age of Empires II wants it at start.</li>
 * </ul>
 */
public class App68kGarden854Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden854-test").toFile();
		System.setProperty("user.home",root.getPath());
		System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("pixmap"))PpcCarbonHarness.run("qdappGarden854PixMap",App68kGarden854Test::pixMapHandle);
		if(only.isEmpty()||only.equals("checkupdate"))PpcCarbonHarness.run("qdappGarden854CheckUpdate",App68kGarden854Test::checkUpdate);
		if(only.isEmpty()||only.equals("glyphs"))PpcCarbonHarness.run("qdappGarden854Glyphs",App68kGarden854Test::plainGlyphs);
		if(only.isEmpty()||only.equals("dotnames"))PpcCarbonHarness.run("qdappGarden854DotNames",App68kGarden854Test::dotNames);
		if(only.isEmpty()||only.equals("mp3"))PpcCarbonHarness.run("qdappGarden854Mp3",App68kGarden854Test::mp3Component);
		if(only.isEmpty()||only.equals("leaves"))leavesDirectScreen(root);
		System.out.println("App68kGarden854Test passed");
		System.exit(0);
	}

	/** A program that ends at once, with {@code words} behind its _ExitToShell. */
	static boolean leaves(File dir,String name,int... words) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);a.w(0x0000,0x0001);a.w(0xa9f4);for(int word:words)a.w(word);
		File file=new File(dir,name);ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,a.assemble()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);process.thread.join(20000);
		return process.leavesDirectScreen();
	}
	static void leavesDirectScreen(File dir) throws Exception {
		if(!leaves(dir,"Leaves16",0x0c68,0x0010,0x0020,0x6604,0xa9f4))throw new AssertionError("cmpi.w #16,32(a0); bne.s; _ExitToShell");
		if(!leaves(dir,"Leaves32",0x0c6c,0x0020,0x0020,0x6602,0xa9f4))throw new AssertionError("cmpi.w #32,32(a4); bne.s; _ExitToShell");
		if(leaves(dir,"Stays",0x0c68,0x0010,0x0020,0x6604,0x4e71,0x4e71))throw new AssertionError("no _ExitToShell behind the test");
		if(leaves(dir,"Other",0x0c68,0x0008,0x0020,0x6604,0xa9f4))throw new AssertionError("8 bits are what it wants");
	}

	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {
		int r=h.alloc(8);h.memory.writeWord(r,top);h.memory.writeWord(r+2,left);h.memory.writeWord(r+4,bottom);h.memory.writeWord(r+6,right);return r;
	}

	static void pixMapHandle(PpcCarbonHarness h) throws Exception {
		int pixels=h.call("NewHandle",16*16*4),handle=h.call("NewHandle",50),map=h.readLong(handle),data=h.readLong(pixels);
		h.memory.fill(map,50,0);h.memory.fill(data,16*16*4,0);
		h.memory.writeLong(map,pixels);h.memory.writeWord(map+4,0x8000|64);h.memory.writeWord(map+10,16);h.memory.writeWord(map+12,16);h.memory.writeWord(map+14,2);
		h.memory.writeLong(map+22,0x480000);h.memory.writeLong(map+26,0x480000);h.memory.writeWord(map+30,16);h.memory.writeWord(map+32,32);h.memory.writeWord(map+34,3);h.memory.writeWord(map+36,8);
		h.eq("GetPixBaseAddr follows the Handle",data,h.call("GetPixBaseAddr",handle));
		h.memory.writeWord(map+14,0);h.eq("pmVersion 0: baseAddr is taken as it is",pixels,h.call("GetPixBaseAddr",handle));h.memory.writeWord(map+14,2);
		h.memory.writeLong(data+4*(3*16+3),0xffc9c4ba);
		int world=h.alloc(4);h.eq("NewGWorld",0,(short)h.call("NewGWorld",world,32,rect(h,0,0,16,16),0,0,0));
		int to=h.call("GetGWorldPixMap",h.readLong(world));h.call("LockPixels",to);
		h.call("SetGWorld",h.readLong(world),0);h.call("CopyBits",map,h.call("GetPortBitMapForCopyBits",h.readLong(world)),rect(h,0,0,16,16),rect(h,0,0,16,16),0,0);
		int base=h.call("GetPixBaseAddr",to),rowBytes=h.readWord(h.readLong(to)+4)&0x3fff;
		h.eq("CopyBits reads the Handle's block",0xc9c4ba,h.readLong(base+3*rowBytes+12)&0xffffff);
	}

	static void checkUpdate(PpcCarbonHarness h) throws Exception {
		int window=h.call("NewCWindow",0,rect(h,40,0,140,100),h.pstr("Screen"),1,0,-1,0,0);h.check("window",window!=0);
		h.call("SetPortWindowPort",window);
		int event=h.alloc(16),r=rect(h,0,0,50,50);
		h.call("BeginUpdate",window);h.call("EndUpdate",window);
		h.eq("nothing to update",0,h.call("CheckUpdate",event)&0xff);
		h.call("InvalWindowRect",window,r);
		h.eq("something to update",1,h.call("CheckUpdate",event)&0xff);
		h.eq("what",6,h.readWord(event));h.eq("message",window,h.readLong(event+2));
		h.eq("still there: BeginUpdate takes it",1,h.call("CheckUpdate",event)&0xff);
		h.call("BeginUpdate",window);h.call("EndUpdate",window);
		h.eq("done",0,h.call("CheckUpdate",event)&0xff);
	}

	static void plainGlyphs(PpcCarbonHarness h) throws Exception {
		Fonts68k.smoothText=true;
		int world=h.alloc(4);h.eq("NewGWorld",0,(short)h.call("NewGWorld",world,32,rect(h,0,0,40,40),0,0,0));
		int map=h.call("GetGWorldPixMap",h.readLong(world));h.call("LockPixels",map);h.call("SetGWorld",h.readLong(world),0);
		h.call("TextFont",1);h.call("TextSize",10);h.call("TextMode",0);h.call("EraseRect",rect(h,0,0,40,40));h.call("MoveTo",5,20);
		for(int c:new int[]{'A','e','g','S','W'})h.call("DrawChar",c);
		int base=h.call("GetPixBaseAddr",map),rowBytes=h.readWord(h.readLong(map)+4)&0x3fff,black=0;
		for(int y=0;y<40;y++)for(int x=0;x<40;x++){int p=h.readLong(base+y*rowBytes+4*x)&0xffffff;if(p==0)black++;else h.eq("no grey at "+x+","+y,0xffffff,p);}
		h.check("glyphs drawn",black>10);
	}

	static void dotNames(PpcCarbonHarness h) throws Exception {
		FileManager68k fm=h.rt.toolbox.files.fileManager;File root=FileSystem68k.bootVolumeDirectory(),parent=new File(root,"Dots");h.check("folder",parent.mkdirs());
		int spec=h.alloc(70),id=h.alloc(4);
		String path=fm.volumeNameOf(root)+":Dots:";
		for(String name:new String[]{".",".."}){
			int asked=h.pstr(path+name);
			h.eq("not there yet",-43,(short)h.call("FSMakeFSSpec",0,0,asked,spec));
			h.eq("created",0,(short)h.call("FSpDirCreate",spec,0,id));
			h.eq("found again",0,(short)h.call("FSMakeFSSpec",0,0,asked,spec));
			h.eq("its name",name.length(),h.readByte(spec+6));
		}
		String[] listed=parent.list();java.util.Arrays.sort(listed);
		h.eq("the host holds two folders under other names",2,listed.length);
		h.check("nothing went up a level",new File(root,"Dots").isDirectory()&&!new File(parent,".").getName().isEmpty());
		h.eq("no file yet in the folder called .",-43,(short)h.call("FSMakeFSSpec",0,0,h.pstr(path+".:inner"),spec));
		h.eq("created inside it",0,(short)h.call("FSpCreate",spec,0x3f3f3f3f,0x3f3f3f3f,0));
		h.check("beside no other file",new File(new File(parent,"․"),"inner").isFile());
	}

	static void mp3Component(PpcCarbonHarness h) throws Exception {
		int cd=h.alloc(20);h.memory.fill(cd,20,0);h.memory.writeLong(cd,0x73646563);h.memory.writeLong(cd+4,0x2e6d7033);
		h.check("sdec .mp3",h.call("FindNextComponent",0,cd)!=0);
	}
}
