import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden89-92 sweep (Nov 4 2026):
 * <ul>
 * <li>IsOutline says false when the port's font is an installed bitmap strike (of that size or scaled from another): the Font
 * Manager draws the bitmap. A Smaller GIF 1.2.2J measured its Osaka 12 text with OutlineMetrics because IsOutline said true,
 * counted the Japanese text in bytes for its arrays, summed their unwritten tail entries and broke its language dialog after
 * every character or two (the buttons off the bottom of a 637 x 439 window).</li>
 * <li>A host name with C1 controls (U+0080-U+009F) is the Mac name's bytes read as ISO Latin-1 by the tool that unpacked it:
 * programs see the Mac OS Roman name ("Asant\u008E Install" is "Asanté Install") and find the file by it.</li>
 * <li>A name handed out with '?' for what the program's encoding cannot hold names the file it was handed out for: Asanté's
 * EtherTalk installer (under the Japanese System) listed "Asant? Install" for the misread name, opened it by that name and
 * stopped with "A disk error has occurred".</li>
 * </ul>
 * Headless: no display needed.
 */
public class App68kGarden89Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden89-test").toFile();
		File fonts=new File(root,"fonts");fonts.mkdirs();
		System.setProperty("user.home",root.getPath());System.setProperty("hz68k.fonts",fonts.getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("outline"))isOutlineForStrikes(fonts);
		if(only.isEmpty()||only.equals("latin1"))latin1Names(root);
		if(only.isEmpty()||only.equals("replaced"))replacedNames(root);
		System.out.println("App68kGarden89Test passed");
		System.exit(0);
	}

	static final int TOP=0x00fff000;

	static void isOutlineForStrikes(File fonts) throws Exception {
		InstalledFonts68kTest.writeSuitcase(new File(fonts,"Zebra Fonts"),
			new ResourceFile68k.Resource(ResourceFile68k.fourcc("FOND"),3100,"Zebra Seven",0,InstalledFonts68kTest.fond(3100,new int[][]{{7,0,3101}})),
			new ResourceFile68k.Resource(ResourceFile68k.fourcc("NFNT"),3101,null,0,InstalledFonts68kTest.nfnt()));
		InstalledFonts68k.reload();
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		int portVar=memory.allocate(4,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x7400);
		Toolbox68k tb=api.application();tb.initializeLowMemory();
		int port=memory.allocate(108,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],port);api.handle(cpu,0xa86f,0x7402); // OpenPort
		check(Fonts68k.font(3100,7,0) instanceof BitmapFont68k,"test premise: Zebra Seven 7 is the suitcase's strike");
		check(!isOutline(api,cpu,3100,7),"IsOutline is false for the installed strike of the size");
		check(!isOutline(api,cpu,3100,14),"and for that strike scaled to another size");
		check(!(Fonts68k.font(3,12,0) instanceof BitmapFont68k),"test premise: Geneva 12 is drawn from a host outline");
		check(isOutline(api,cpu,3,12),"IsOutline is true for a family the host outlines draw");
	}
	/** TextFont(family), TextSize(size), then IsOutline(numer 1/1, denom 1/1). */
	static boolean isOutline(Mac68kApi api,M68kCpu cpu,int family,int size) throws Exception {
		M68kMemory memory=api.memory();
		cpu.a[7]=TOP-2;memory.writeWord(cpu.a[7],family);api.handle(cpu,0xa887,0x7404);
		cpu.a[7]=TOP-2;memory.writeWord(cpu.a[7],size);api.handle(cpu,0xa88a,0x7406);
		cpu.a[7]=TOP-10;memory.writeLong(cpu.a[7],0x00010001);memory.writeLong(cpu.a[7]+4,0x00010001);memory.writeWord(cpu.a[7]+8,0x5555);cpu.d[0]=0;
		api.handle(cpu,0xa854,0x7408);
		check(cpu.a[7]==TOP-2,"IsOutline pops its two Points");
		return memory.readByte(TOP-2)!=0;
	}

	static void latin1Names(File root) throws Exception {
		check("Asanté Install".equals(FileManager68k.programName(StackTextEncoding.ROMAN,"Asant\u008e Install")),"a Latin-1 misread host name reads as its Mac OS Roman bytes");
		check("Asanté Install".equals(FileManager68k.displayName("Asant\u008e Install")),"and the user reads it so too");
		check("Café".equals(FileManager68k.programName(StackTextEncoding.ROMAN,"Café")),"a plain accented name is not reread");
		File dir=new File(root,"latin1");dir.mkdirs();Files.write(new File(dir,"Asant\u008e Install").toPath(),new byte[]{1,2});
		FileManager68k roman=new FileManager68k(new M68kMemory(),StackTextEncoding.ROMAN,java.util.Collections.singletonList(dir),java.util.Collections.singletonList("Roman"));
		File found=roman.resolveBytes(dir,StackTextEncoding.ROMAN.encode("Asanté Install"));
		check(found!=null&&found.isFile()&&found.getName().equals("Asant\u008e Install"),"a Roman program finds the host file by \"Asanté Install\" ($8E): "+found);
	}

	static void replacedNames(File root) throws Exception {
		File dir=new File(root,"replaced");dir.mkdirs();Files.write(new File(dir,"Asant\u008e Install").toPath(),new byte[]{1,2,3});
		Files.write(new File(dir,"Zebra \uD83E\uDD93 Data").toPath(),new byte[]{4,5,6,7}); // a zebra emoji: no Mac encoding has it
		FileManager68k japanese=new FileManager68k(new M68kMemory(),StackTextEncoding.JAPANESE,java.util.Collections.singletonList(dir),java.util.Collections.singletonList("Japanese"));
		byte[] asante=StackTextEncoding.JAPANESE.encodeReplacing(japanese.programName("Asant\u008e Install"));
		File found=japanese.resolveBytes(dir,asante);
		check(found!=null&&found.isFile()&&found.length()==3,"a Japanese program finds the Latin-1 misread file by the name it is handed: "+found);
		byte[] handedOut=StackTextEncoding.JAPANESE.encodeReplacing(japanese.programName("Zebra \uD83E\uDD93 Data"));
		check(new String(handedOut,"ISO-8859-1").equals("Zebra ? Data"),"test premise: the program is handed \"Zebra ? Data\": "+new String(handedOut,"ISO-8859-1"));
		found=japanese.resolveBytes(dir,handedOut);
		check(found!=null&&found.isFile()&&found.length()==4,"the name handed out with '?' finds the file again: "+found);
		File other=japanese.resolveBytes(dir,"Zebra ? Info".getBytes("ISO-8859-1"));
		check(other==null||!other.exists(),"a '?' name that was not handed out names nothing");
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("  ok  "+what);}
}
