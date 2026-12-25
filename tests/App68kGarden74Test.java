import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;

/**
 * MacintoshGarden74-88 sweep (Nov 3 2026):
 * <ul>
 * <li>SetCtlValue pins the value as the ROM does - raised to the minimum, then lowered to the maximum - so the maximum wins when
 * it is below the minimum: REALbasic sets a new PopupMenu's ListIndex to 0 (value 1) before it has rows (min 1, max 0), and its
 * Text getter reads row ListIndex when ListIndex is not -1. Art Directors Toolkit 3 read Text of an empty pop-up in its Open
 * event and stopped with "Runtime Failure: Failed Assertion array.cpp:73".</li>
 * <li>A suitcase holding only some strikes of a classic Roman family (Microsoft's "Equation Editor Fonts": Times 7 plain and
 * Times italics) does not turn the family's other sizes into scaled bitmaps: the host outline stands in for the System's
 * TrueType Times, and RealFont says yes. DOCMaker documents said "fonts not available: Times 14".</li>
 * <li>A Disk Copy 4.2 image of a PC floppy (FAT boot sector) is reported as an MS-DOS disk, not as "Disk Copy 6 (NDIF)"
 * (Apple Media Tool's Windows runtime disks).</li>
 * </ul>
 * Headless: no display needed.
 */
public class App68kGarden74Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden74-test").toFile();
		File fonts=new File(root,"fonts");fonts.mkdirs();
		System.setProperty("user.home",root.getPath());System.setProperty("hz68k.fonts",fonts.getPath());
		popupValuePinnedToMaximum();
		partialClassicSuitcase(fonts);
		fatFloppyImage(root);
		System.out.println("App68kGarden74Test passed");
		System.exit(0);
	}

	static void popupValuePinnedToMaximum() throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		int portVar=memory.allocate(4,2);cpu.a[7]=top-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x7400);
		Toolbox68k tb=api.application();tb.initializeLowMemory();
		// REALbasic's PopupMenu: NewControl(value 0, min = a menu ID with an empty menu, max 0, popupMenuProc+fixedWidth+useWFont),
		// then SetControlValue(1) for ListIndex 0 while it has no rows
		int popup=tb.controls.create(0,0,0,20,200,new byte[]{0},false,0,-12346,0,0x3f9,0);
		setValue(api,cpu,top,popup,1,0x7402);
		check(tb.controls.value(popup)==0,"SetCtlValue(1) on an empty pop-up (min 1, max 0) leaves 0: "+tb.controls.value(popup));
		int bar=tb.controls.create(0,0,0,16,100,new byte[]{0},false,3,5,2,16,0);
		setValue(api,cpu,top,bar,9,0x7404);
		check(tb.controls.value(bar)==2,"min 5 max 2: a value above both comes out as the maximum: "+tb.controls.value(bar));
		setValue(api,cpu,top,bar,0,0x7406);
		check(tb.controls.value(bar)==2,"min 5 max 2: a value below both comes out as the maximum too: "+tb.controls.value(bar));
		int normal=tb.controls.create(0,0,0,16,100,new byte[]{0},false,3,0,10,16,0);
		setValue(api,cpu,top,normal,15,0x7408);check(tb.controls.value(normal)==10,"min 0 max 10: 15 -> 10");
		setValue(api,cpu,top,normal,-3,0x740a);check(tb.controls.value(normal)==0,"min 0 max 10: -3 -> 0");
		setValue(api,cpu,top,normal,7,0x740c);check(tb.controls.value(normal)==7,"min 0 max 10: 7 stays");
	}
	static void setValue(Mac68kApi api,M68kCpu cpu,int top,int control,int value,int pc) throws Exception {
		cpu.a[7]=top-6;api.memory().writeWord(cpu.a[7],value);api.memory().writeLong(cpu.a[7]+2,control);api.handle(cpu,0xa963,pc);
	}

	static void partialClassicSuitcase(File fonts) throws Exception {
		// Times (20) with a 7-point plain strike only, and a family of its own number with the same single strike
		InstalledFonts68kTest.writeSuitcase(new File(fonts,"Equation Fonts"),
			new ResourceFile68k.Resource(ResourceFile68k.fourcc("FOND"),20,"Times",0,InstalledFonts68kTest.fond(20,new int[][]{{7,0,2567}})),
			new ResourceFile68k.Resource(ResourceFile68k.fourcc("NFNT"),2567,null,0,InstalledFonts68kTest.nfnt()),
			new ResourceFile68k.Resource(ResourceFile68k.fourcc("FOND"),3100,"Zebra Seven",0,InstalledFonts68kTest.fond(3100,new int[][]{{7,0,3101}})),
			new ResourceFile68k.Resource(ResourceFile68k.fourcc("NFNT"),3101,null,0,InstalledFonts68kTest.nfnt()));
		InstalledFonts68k.reload();
		check(Fonts68k.font(20,7,0) instanceof BitmapFont68k&&Fonts68k.realFont(20,7),"Times 7: the suitcase's strike");
		check(!(Fonts68k.font(20,14,0) instanceof BitmapFont68k),"Times 14: the host outline, not the 7 strike scaled: "+Fonts68k.font(20,14,0));
		check(Fonts68k.realFont(20,14),"RealFont(Times, 14) is true");
		check(Fonts68k.font(3100,14,0) instanceof BitmapFont68k&&!Fonts68k.realFont(3100,14),"a family of its own still scales its only strike (not real)");
	}

	static void fatFloppyImage(File root) throws Exception {
		File image=new File(root,"PC Disk.image");
		byte[] header=new byte[84];String name="PC Disk";header[0]=(byte)name.length();System.arraycopy(name.getBytes("US-ASCII"),0,header,1,name.length());
		int size=1474560;header[64]=(byte)(size>>>24);header[65]=(byte)(size>>>16);header[66]=(byte)(size>>>8);header[67]=(byte)size;header[80]=3;header[81]=0x22;header[82]=1;
		byte[] boot=new byte[512];boot[0]=(byte)0xEB;boot[1]=0x3C;boot[2]=(byte)0x90;System.arraycopy("MSDOS5.0".getBytes("US-ASCII"),0,boot,3,8);
		boot[11]=0;boot[12]=2;boot[13]=1;boot[14]=1;boot[16]=2;boot[510]=0x55;boot[511]=(byte)0xAA;
		try(RandomAccessFile f=new RandomAccessFile(image,"rw")){f.write(header);f.write(boot);f.setLength(84+size);}
		check(!DiskImage.recognizes(image),"a PC floppy is no Macintosh volume");
		check("MS-DOS (FAT) disk".equals(DiskImage.unsupportedKind(image)),"reported as an MS-DOS disk: "+DiskImage.unsupportedKind(image));
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("  ok  "+what);}
}
