import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden850-853 sweep (Nov 7 2026):
 * <ul>
 * <li>A bare OpenResFile also looks in the System Folder of the program's own disk: The Ancient Art of War at Sea came on a boot disk
 * with its 'sres' file in there, and asked for a second disk nobody has.</li>
 * <li>The table OpenCPort copied from an 8-bit screen stays the screen's: Al Unser Jr. started at 8 bits opens its offscreen port before
 * its palette, and its menu, top bar and cockpit came out white.</li>
 * <li>A seed put back after a fade brings its colours back, also for a table copied from the device: AmoebArena makes its GWorlds from
 * the device's table while the screen is black, and its pictures came out black and white (in colour only by the luck of the timing).</li>
 * <li>What a CopyBits covers before the update event is not erased at BeginUpdate: AmoebArena closes its player dialog, copies the board
 * in, and has nothing to draw at the update; a white box stayed where the dialog had been.</li>
 * </ul>
 */
public class App68kGarden850Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden850-test").toFile();
		System.setProperty("user.home",root.getPath());
		System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("bootdisk"))PpcCarbonHarness.run("qdappGarden850BootDisk",App68kGarden850Test::bootDisk);
		System.setProperty("hz68k.depth","8");QuickDraw68k.screenDepth=8;
		if(only.isEmpty()||only.equals("porttable"))PpcCarbonHarness.run("qdappGarden850PortTable",App68kGarden850Test::portTable);
		if(only.isEmpty()||only.equals("seed"))PpcCarbonHarness.run("qdappGarden850Seed",App68kGarden850Test::seedPutBack);
		if(only.isEmpty()||only.equals("erase"))PpcCarbonHarness.run("qdappGarden850Erase",App68kGarden850Test::copiedBeforeUpdate);
		System.out.println("App68kGarden850Test passed");
		System.exit(0);
	}

	static void bootDisk(PpcCarbonHarness h) throws Exception {
		FileManager68k fm=h.rt.toolbox.files.fileManager;File root=FileSystem68k.bootVolumeDirectory();
		File disk=new File(root,"War Disk"),folder=new File(disk,"Game"),system=new File(disk,"System Folder");h.check("folders",folder.mkdirs()&&system.mkdirs());
		File sres=new File(system,"sres");h.check("its file",sres.createNewFile());
		int pb=h.alloc(122);h.memory.fill(pb,122,0);h.memory.writeLong(pb+18,h.pstr(fm.volumeNameOf(root)+":War Disk:Game"));h.memory.writeLong(pb+28,0x4a4f4a4f);
		h.eq("OpenWD",0,(short)h.call("PBOpenWDSync",pb));
		h.eq("SetVol",0,(short)h.call("SetVol",0,(short)h.memory.readWord(pb+22)));
		h.eq("found in the System Folder of the disk",sres.getCanonicalFile(),h.rt.toolbox.files.searchSystemFolder("sres",null).getCanonicalFile());
		h.check("nothing else",h.rt.toolbox.files.searchSystemFolder("other",null)==null);
		h.check("a path is not searched",h.rt.toolbox.files.searchSystemFolder("Disk 2:sres",null)==null);
	}

	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {
		int r=h.alloc(8);h.memory.writeWord(r,top);h.memory.writeWord(r+2,left);h.memory.writeWord(r+4,bottom);h.memory.writeWord(r+6,right);return r;
	}
	static int[] windowPixels(PpcCarbonHarness h,int window) throws Exception {return h.rt.toolbox.api.quickDraw().windowPortPixels(h.call("GetWindowPort",window));}
	static int deviceTable(PpcCarbonHarness h) throws Exception {
		int device=h.readLong(h.call("GetGDevice")),map=h.readLong(h.readLong(device+22));return h.readLong(map+42);
	}
	/** An OpenCPort port turned into an 8x8 buffer of one pixel value, as Al Unser Jr. does. */
	static int bufferPort(PpcCarbonHarness h,int value) throws Exception {
		int port=h.alloc(0x6c);h.call("OpenCPort",port);
		int map=h.readLong(h.readLong(port+2)),buffer=h.alloc(64);h.memory.fill(buffer,64,value);
		h.memory.writeLong(map,buffer);h.memory.writeWord(map+4,0x8000|8);h.memory.writeWord(map+6,0);h.memory.writeWord(map+8,0);h.memory.writeWord(map+10,8);h.memory.writeWord(map+12,8);
		return port;
	}
	static void copy(PpcCarbonHarness h,int port,int window,int top,int left) throws Exception {
		h.call("SetPortWindowPort",window);
		h.call("CopyBits",port+2,h.call("GetPortBitMapForCopyBits",h.call("GetWindowPort",window)),rect(h,0,0,8,8),rect(h,top,left,top+8,left+8),0,0);
	}

	static void portTable(PpcCarbonHarness h) throws Exception {
		int window=h.call("NewCWindow",0,rect(h,40,0,140,100),h.pstr("Screen"),1,0,-1,0,0);h.check("window",window!=0);
		int port=bufferPort(h,200);
		int colors=h.alloc(8*256);h.memory.fill(colors,8*256,0);h.call("SetEntries",0,255,colors); // its own palette, black yet
		copy(h,port,window,10,10);
		int[] pixels=windowPixels(h,window);h.eq("an 8-bit window",8,pixels[4]);
		h.eq("the pixel value arrives as it is",200,h.readByte(pixels[0]+12*pixels[1]+12));
		int table=h.readLong(h.readLong(port+2));table=h.readLong(table+42);h.memory.writeWord(h.readLong(table)+8+200*8+2,0x8000); // a table of its own now
		h.memory.fill(windowPixels(h,window)[0],pixels[1]*40,0);
		copy(h,port,window,10,10);
		h.check("a table the program changed is matched by colour",h.readByte(pixels[0]+12*pixels[1]+12)!=200);
	}

	static void seedPutBack(PpcCarbonHarness h) throws Exception {
		int window=h.call("NewCWindow",0,rect(h,40,0,140,100),h.pstr("Screen"),1,0,-1,0,0);h.check("window",window!=0);h.call("SetPortWindowPort",window);
		int table=deviceTable(h),data=h.readLong(table),seed=h.readLong(data),entry=data+8+77*8;
		int rgb=h.alloc(6);for(int i=0;i<6;i++)h.memory.writeByte(rgb+i,h.readByte(entry+2+i));
		int colors=h.alloc(8*256);h.memory.fill(colors,8*256,0);
		for(int step=0;step<80;step++)h.call("SetEntries",0,255,colors);
		h.memory.writeLong(h.readLong(table),seed); // the fade is over, the seed goes back
		int world=h.alloc(4),bounds=rect(h,0,0,16,16);
		h.eq("NewGWorld",0,(short)h.call("NewGWorld",world,8,bounds,table,0,0));
		h.call("SetGWorld",h.readLong(world),0);
		h.call("RGBForeColor",rgb);h.call("PaintRect",rect(h,0,0,16,16));
		int map=h.call("GetGWorldPixMap",h.readLong(world));h.call("LockPixels",map);
		int base=h.call("GetPixBaseAddr",map);
		h.eq("matched with the seed's colours, not the black ones",77,h.readByte(base));
	}

	static void copiedBeforeUpdate(PpcCarbonHarness h) throws Exception {
		int window=h.call("NewCWindow",0,rect(h,40,0,140,100),h.pstr("Board"),1,0,-1,0,0);h.check("window",window!=0);
		h.call("SetPortWindowPort",window);
		int rgb=h.alloc(6);h.memory.fill(rgb,6,0);h.call("RGBForeColor",rgb);h.call("PaintRect",rect(h,0,0,100,100));
		int dialog=h.call("NewCWindow",0,rect(h,40,0,140,100),h.pstr("Dialog"),1,0,-1,0,0);h.check("dialog",dialog!=0);
		int port=bufferPort(h,200);
		h.call("DisposeWindow",dialog);
		copy(h,port,window,10,10);
		h.call("BeginUpdate",window);h.call("EndUpdate",window);
		int[] pixels=windowPixels(h,window);
		h.eq("what was copied stays",200,h.readByte(pixels[0]+12*pixels[1]+12));
		h.eq("the rest is erased",0,h.readByte(pixels[0]+40*pixels[1]+40));
	}
}
