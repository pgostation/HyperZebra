import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * What Frédéric Rinaldi's externals (XCMDs_Rinaldi, Oct 18 2026) need around the XCMD bridge: HyperCard's own resources they
 * borrow (MENU 2 for the Menu XCMD, the "Get File" DLOG/DITL 138 for SelectFile, WTLK "Strings" for XRef), a Chooser state that
 * holds together (no printer named without a driver), the PPC Toolbox's computer name and port list (PPCList), AppleTalk in an
 * external's VM (ATalkZones, GetNetworkInfos), the Speech Manager loaded when an external asks for it (SayText), balloons of
 * pictures and styled text and resNotFound for a missing one (FullBalloons), icons recorded into an open picture (ICNToICON),
 * ditherCopy (PictToClip), the E+/E- number format (FormatNum), and file metadata kept on the host: locks, creation dates,
 * Finder comments, physical sizes, one desktop database per volume (SetFinderLock, SetFInfo, FinderComments, DocCreator).
 * Headless; the externals' code is assembled here and the files are made in a temporary folder.
 */
public class App68kRinaldiGapsTest {
	private static final int TOP=0x00fff000;
	private static int pc=0x1000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-rinaldi-gaps").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			hyperCardResources();
			externalEnvironment(stack);
			speechManagerOnDemand(stack);
			balloons(stack);
			iconInPicture(stack);
			ditherCopy(stack);
			numberFormats();
			hostFileAttributes(new File(dir,"attr"));
			fileManagerMetadata(new File(dir,"vol"));
			desktopDatabasePerVolume(new File(dir,"A"),new File(dir,"B"));
		}finally{deleteTree(dir);}
		System.out.println("App68kRinaldiGapsTest passed");
		System.exit(0);
	}

	/** MENU 1-14/21-35 and 101-114, DLOG/DITL 138 "Get File" and WTLK "Strings" in HyperCard's resources, made here. */
	static void hyperCardResources() throws Exception {
		ResourceFile68k roman=HyperCardResources68k.build(StackTextEncoding.ROMAN),japanese=HyperCardResources68k.build(StackTextEncoding.JAPANESE);
		int menu=ResourceFile68k.fourcc("MENU");
		for(int id:new int[]{1,2,3,4,5,6,7,8,9,10,11,12,13,14,21,22,23,24,25,26,27,28,29,30,31,32,33,101,102,103,104,105,106,107,108,109,110,111,112,113,114})
			check(roman.get(menu,id)!=null&&japanese.get(menu,id)!=null,"MENU "+id);
		byte[] file=roman.get(menu,2).data();
		check(u2(file,0)==2&&pascal(file,14).equals("File"),"MENU 2 is HyperCard's File menu: "+pascal(file,14));
		java.util.List<String[]> items=items(file);
		String[] quit=items.get(items.size()-1);
		check(quit[0].equals("Quit HyperCard")&&quit[1].equals("Q"),"its last item is Quit HyperCard, Command-Q: "+Arrays.toString(quit));
		check((u4(file,10)&(1<<5))==0&&(u4(file,10)&(1<<1))!=0,"separators disabled, items enabled");
		byte[] english=roman.get(menu,102).data();
		check(u2(english,0)==2&&pascal(english,14).equals("File"),"MENU 102: menu ID 2, English");
		byte[] jfile=japanese.get(menu,2).data();
		check(Arrays.equals(Arrays.copyOfRange(jfile,15,15+jfile[14]),new byte[]{(byte)0xcc,(byte)0xa7,(byte)0xb2,(byte)0xd9}),"a Japanese stack's File menu is ﾌｧｲﾙ, as in HC J-2.3");
		check(japanese.get(menu,102)!=null&&pascal(japanese.get(menu,102).data(),14).equals("File"),"MENU 102 stays English");
		ResourceFile68k.Resource dlog=roman.get(ResourceFile68k.fourcc("DLOG"),138),ditl=roman.get(ResourceFile68k.fourcc("DITL"),138);
		check(dlog!=null&&"Get File".equals(dlog.name)&&u2(dlog.data(),6)==348&&u2(dlog.data(),4)==200,"DLOG 138 Get File, 348 x 200");
		byte[] d=ditl.data();check(u2(d,0)+1==11,"11 items");
		int p=2;String last="";int lastType=0;for(int i=0;i<11;i++){p+=12;lastType=d[p]&0xff;int n=d[p+1]&0xff;last=new String(d,p+2,n,StandardCharsets.ISO_8859_1);p+=2+n+(n&1);}
		check(last.equals("^0")&&(lastType&0x7f)==8,"item 11 is the ^0 prompt");
		ResourceFile68k.Resource wtlk=roman.get(ResourceFile68k.fourcc("WTLK"),1);
		check(wtlk!=null&&"Strings".equals(wtlk.name),"WTLK 1 \"Strings\"");
		byte[] w=wtlk.data();java.util.Set<String> words=new java.util.HashSet<String>();int count=u2(w,0);p=2;
		for(int i=0;i<count;i++){int n=w[p]&0xff;words.add(new String(w,p+1,n,StandardCharsets.ISO_8859_1));p+=1+n;}
		check(p==w.length&&words.containsAll(Arrays.asList("put","mouseUp","the","answer","selectedText","openStack","on","end")),"HyperTalk's words as Pascal strings");
	}

	/** An external's VM: MENU 2 in its resource chain, a System whose Chooser named no printer, the computer name, AppleTalk on,
	 *  IPCListPorts listing HyperCard (ppcByString "WILDep01"), and `the address`. */
	static void externalEnvironment(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];Toolbox68k tb=api.application();
		check(tb.resources.find(ResourceFile68k.fourcc("MENU"),2)!=null,"externals find HyperCard's MENU 2");
		check(tb.resources.find(ResourceFile68k.fourcc("STR "),-8192)==null,"no chosen printer without a driver file (STR -8192)");
		ResourceFile68k.Resource name=tb.resources.find(ResourceFile68k.fourcc("STR "),-16413);
		check(name!=null&&pascal(tb.resources.data(name),0).equals("HyperZebra"),"the computer's name (STR -16413)");
		int portB=memory.readByte(0x291);
		check((portB&0x80)==0&&(portB&0x0f)==1,"AppleTalk is open for externals (PortBUse $"+Integer.toHexString(portB)+")");
		int pb=memory.allocate(64,2),buffer=memory.allocate(0x4a*8,2);memory.fill(pb,64,0);
		memory.writeWord(pb+42,8);memory.writeLong(pb+54,buffer);
		cpu.a[0]=pb;cpu.d[0]=0x0a;call(api,cpu,0xa0dd);
		check(cpu.d[0]==0&&memory.readWord(pb+44)>=2,"IPCListPorts lists the programs: "+cpu.d[0]+", "+memory.readWord(pb+44));
		String port=pascal(memory.readBytes(buffer+4,33),0);
		check(port.equals("HyperCard")&&memory.readWord(buffer+2+0x24)==2,"HyperCard first, its type a string: "+port);
		check(pascal(memory.readBytes(buffer+2+0x26,9),0).equals("WILDep01"),"\"WILDep01\"");
		check(("*:"+Toolbox68k.COMPUTER_NAME+":HyperCard").equals(TUtil.compatibilityProperty("address")),"the address (HC 2.2: *:HyperZebra:HyperCard)");
	}

	/** The Speech Manager is loaded into an external's VM at its first Gestalt('ttsc'): an extension of that creator, made here, whose INIT installs the selector. */
	static void speechManagerOnDemand(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];Toolbox68k tb=api.application();
		File extensions=new File(tb.files.systemFolder,"Extensions");extensions.mkdirs();
		File ext=new File(extensions,"Test Speech Manager");
		try{
			Mini68kAssembler a=new Mini68kAssembler(0);
			a.leaPc("proc",0);a.w(0x203c).l(0x74747363);a.w(0xa3ad,0x4e75); // LEA proc(PC),A0; MOVE.L #'ttsc',D0; _NewGestalt; RTS
			a.label("proc");a.w(0x206f,0x0004,0x20bc).l(0x01308000);   // pascal gestalt proc: *response = $01308000
			a.w(0x225f,0x508f,0x4257,0x4ed1);                          // MOVEA.L (SP)+,A1; ADDQ.L #8,SP; CLR.W (SP); JMP (A1)
			Files.write(ext.toPath(),new byte[0]);
			ResourceFile68k fork=new ResourceFile68k(ext);fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("INIT"),0,null,0,a.assemble()));
			ResourceFile68k.writeForkBytes(ext,fork.serialize(),ResourceFile68k.Storage.NONE);
			FinderInfo68k.write(ext,new byte[]{'I','N','I','T','t','t','s','c',0,0,0,0,0,0,0,0});
			cpu.d[0]=0x74747363;call(api,cpu,0xa1ad);
			check(cpu.d[0]==0&&cpu.a[0]==0x01308000,"Gestalt('ttsc') after the extension's INIT: "+Integer.toHexString(cpu.d[0])+" "+Integer.toHexString(cpu.a[0]));
			cpu.d[0]=0x74747363;call(api,cpu,0xa1ad);
			check(cpu.d[0]==0&&cpu.a[0]==0x01308000,"answered by the installed proc after that");
		}finally{ext.delete();ResourceFile68k.AppleDouble.deleteWith(ext);}
	}

	/** HMShowBalloon of a missing PICT is resNotFound (FullBalloons: "Resource not found"); styled text is drawn in its colours. */
	static void balloons(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];Toolbox68k tb=api.application();
		cpu.a[7]=TOP-4;memory.writeWord(cpu.a[7],0x0100);cpu.d[0]=0x0104;call(api,cpu,0xa830); // HMSetBalloons(true)
		int msg=memory.allocate(8,2);memory.writeWord(msg,2);memory.writeWord(msg+2,4242);       // khmmPict 4242
		int sp=TOP-2-22;cpu.a[7]=sp;memory.fill(sp,24,0);memory.writeLong(sp+18,msg);memory.writeLong(sp+14,100<<16|100);
		cpu.d[0]=0x0b01;call(api,cpu,0xa830);
		check((short)memory.readWord(TOP-2)==-192,"a balloon of a missing PICT: resNotFound ("+(short)memory.readWord(TOP-2)+")");
		byte[] text="Plain red".getBytes(StandardCharsets.ISO_8859_1);
		byte[] scrap=new byte[2+2*20];scrap[1]=2;
		put(scrap,2,0,4);put(scrap,10,4,2);put(scrap,14,12,2);                               // run 1 at 0: Geneva 12 plain, black
		put(scrap,22,6,4);put(scrap,30,4,2);scrap[32]=1;put(scrap,34,12,2);put(scrap,36,0xffff,2); // run 2 at 6: bold, red
		BufferedImage image=tb.help.styledText(text,scrap);
		boolean red=false,black=false;
		for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){int p=image.getRGB(x,y);if(p>>>24<128)continue;int r=p>>16&255,g=p>>8&255,b=p&255;if(r>150&&g<90&&b<90)red=true;if(r<60&&g<60&&b<60)black=true;}
		check(image.getWidth()>20&&red&&black,"styled text: black and red glyphs ("+image.getWidth()+"x"+image.getHeight()+")");
	}

	/** PlotIcon into a port with a picture open records the icon: the picture plays back its black pixels. */
	static void iconInPicture(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];Toolbox68k tb=api.application();
		int port=openPort(memory,api,cpu);
		int frame=rect(memory,0,0,32,32);
		cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],frame);call(api,cpu,0xa8f3); // OpenPicture(frame)
		int picture=memory.readLong(TOP-4);check(picture!=0,"OpenPicture");
		byte[] icon=new byte[128];for(int i=0;i<64;i++)icon[i]=(byte)0xff; // the top half black
		int handle=api.createHandle(icon);
		cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],handle);memory.writeLong(cpu.a[7]+4,frame);call(api,cpu,0xa94b); // PlotIcon(frame, icon)
		cpu.a[7]=TOP;call(api,cpu,0xa8f4); // ClosePicture
		byte[] data=api.handleContents(picture);
		check(data.length>100,"the picture holds the icon ("+data.length+" bytes; a header and EndPic were 42)");
		BufferedImage played=tb.api.quickDraw().renderPicture(data);int top=0,bottom=0;
		for(int y=0;y<32;y++)for(int x=0;x<32;x++)if((played.getRGB(x,y)&0xffffff)==0){if(y<16)top++;else bottom++;}
		check(top==16*32&&bottom==0,"played back: the black half ("+top+", "+bottom+")");
		check(port!=0,"port");
	}

	/** CopyBits of mid grey from a 32-bit PixMap into a 1-bit BitMap: ditherCopy gives about half black pixels, srcCopy one colour. */
	static void ditherCopy(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		openPort(memory,api,cpu);
		int w=32,h=32,pixels=memory.allocate(w*h*4,4);for(int i=0;i<w*h;i++)memory.writeLong(pixels+i*4,0x00888888);
		int pixMap=memory.allocate(50,2);memory.fill(pixMap,50,0);
		memory.writeLong(pixMap,pixels);memory.writeWord(pixMap+4,0x8000|w*4);memory.writeWord(pixMap+10,h);memory.writeWord(pixMap+12,w);
		memory.writeLong(pixMap+22,0x00480000);memory.writeLong(pixMap+26,0x00480000);memory.writeWord(pixMap+30,16);memory.writeWord(pixMap+32,32);memory.writeWord(pixMap+34,3);memory.writeWord(pixMap+36,8); // hRes vRes pixelType pixelSize cmpCount cmpSize
		for(int mode:new int[]{64,0}){
			int bits=memory.allocate(4*h,2);memory.fill(bits,4*h,0);int bitMap=memory.allocate(14,2);
			memory.writeLong(bitMap,bits);memory.writeWord(bitMap+4,4);memory.writeLong(bitMap+6,0);memory.writeWord(bitMap+10,h);memory.writeWord(bitMap+12,w);
			int r=rect(memory,0,0,h,w);
			cpu.a[7]=TOP-22;memory.writeLong(cpu.a[7],0);memory.writeWord(cpu.a[7]+4,mode);memory.writeLong(cpu.a[7]+6,r);memory.writeLong(cpu.a[7]+10,r);memory.writeLong(cpu.a[7]+14,bitMap);memory.writeLong(cpu.a[7]+18,pixMap);
			call(api,cpu,0xa8ec); // CopyBits(pixMap, bitMap, r, r, mode, nil)
			int black=0;for(int i=0;i<4*h;i++)black+=Integer.bitCount(memory.readByte(bits+i));
			if(mode==64)check(black>w*h*35/100&&black<w*h*65/100,"ditherCopy: about half black ("+black+" of "+w*h+")");
			else check(black==0||black==w*h,"srcCopy: one colour ("+black+")");
		}
		// shrinking between 32-bit PixMaps: ditherCopy averages the covered pixels (ColorizeHC's "Copy with Dithering" mosaic in
		// ColorHCテクニカル), and so does srcCopy (measured on System 7.5.3 and Mac OS 9, Dec 22 2026: tools/vmtest draw.many.scaled)
		int stripes=pixMap32(memory,8,8);for(int i=0;i<64;i++)memory.writeLong(memory.readLong(stripes)+i*4,i%2==0?0x00ff0000:0x000000ff);
		for(int mode:new int[]{64,0}){
			int small=pixMap32(memory,2,2);
			cpu.a[7]=TOP-22;memory.writeLong(cpu.a[7],0);memory.writeWord(cpu.a[7]+4,mode);memory.writeLong(cpu.a[7]+6,rect(memory,0,0,2,2));memory.writeLong(cpu.a[7]+10,rect(memory,0,0,8,8));memory.writeLong(cpu.a[7]+14,small);memory.writeLong(cpu.a[7]+18,stripes);
			call(api,cpu,0xa8ec); // CopyBits(stripes, small, 0,0,8,8 -> 0,0,2,2, mode, nil)
			int pixel=memory.readLong(memory.readLong(small))&0xffffff;
			if(mode==64)check(pixel==0x800080,"ditherCopy shrink averages red and blue: "+Integer.toHexString(pixel));
			else check(pixel==0x800080,"srcCopy shrink averages too: "+Integer.toHexString(pixel));
		}
	}
	/** A 32-bit PixMap of w x h, black. */
	static int pixMap32(M68kMemory memory,int w,int h) throws Exception {
		int pixels=memory.allocate(w*h*4,4);memory.fill(pixels,w*h*4,0);
		int pixMap=memory.allocate(50,2);memory.fill(pixMap,50,0);
		memory.writeLong(pixMap,pixels);memory.writeWord(pixMap+4,0x8000|w*4);memory.writeWord(pixMap+10,h);memory.writeWord(pixMap+12,w);
		memory.writeLong(pixMap+22,0x00480000);memory.writeLong(pixMap+26,0x00480000);memory.writeWord(pixMap+30,16);memory.writeWord(pixMap+32,32);memory.writeWord(pixMap+34,3);memory.writeWord(pixMap+36,8);
		return pixMap;
	}

	static void numberFormats(){
		check("1.23E+04".equals(Toolbox68k.formatNumber("0.00E+00",12345)),"0.00E+00: "+Toolbox68k.formatNumber("0.00E+00",12345));
		check("1.23E-3".equals(Toolbox68k.formatNumber("#.##E-0",0.00123)),"#.##E-0: "+Toolbox68k.formatNumber("#.##E-0",0.00123));
		check("1.00E+1".equals(Toolbox68k.formatNumber("0.00E+0",9.999)),"rounding carries into the exponent: "+Toolbox68k.formatNumber("0.00E+0",9.999));
		check("5E2".equals(Toolbox68k.formatNumber("0E-0",500)),"E- shows no plus: "+Toolbox68k.formatNumber("0E-0",500));
		check("1,234.50".equals(Toolbox68k.formatNumber("#,##0.00",1234.5)),"plain formats unchanged");
	}

	/** The host keeps a lock, a creation date and a Finder comment; the comment is a binary property list on macOS. */
	static void hostFileAttributes(File dir) throws Exception {
		dir.mkdirs();File f=new File(dir,"note.txt");Files.write(f.toPath(),"x".getBytes(StandardCharsets.US_ASCII));
		check(HostFileAttributes68k.setLocked(f,true)&&HostFileAttributes68k.locked(f)&&!f.canWrite(),"locked on the host");
		check(HostFileAttributes68k.setLocked(f,false)&&!HostFileAttributes68k.locked(f),"unlocked");
		long when=631152000000L; // 1990-01-01
		if(HostFileAttributes68k.setCreationTime(f,when)&&GMenu.isMacOSX())
			check(Files.readAttributes(f.toPath(),BasicFileAttributes.class).creationTime().toMillis()==when,"the host's creation time");
		check(HostFileAttributes68k.setComment(f,"Hello comment é")&&HostFileAttributes68k.comment(f).equals("Hello comment é"),"a comment kept: "+HostFileAttributes68k.comment(f));
		check(HostFileAttributes68k.setComment(f,"")&&HostFileAttributes68k.comment(f).isEmpty(),"an empty comment removes it");
		for(String s:new String[]{"Persist me","é is UTF-16",new String(new char[300]).replace('\0','x')})
			check(s.equals(HostFileAttributes68k.plistString(HostFileAttributes68k.plist(s))),"plist round trip: "+s.length());
	}

	/** SetFilLock reaches the host: another VM's File Manager sees the file locked (PBDelete fLckdErr); SetFileInfo's creation date
	 *  is the host's; physical lengths are whole allocation blocks. */
	static void fileManagerMetadata(File volume) throws Exception {
		volume.mkdirs();File f=new File(volume,"plain.txt");Files.write(f.toPath(),"Hello".getBytes(StandardCharsets.US_ASCII));
		Object[] one=fileManager(volume);M68kMemory memory=(M68kMemory)one[0];M68kCpu cpu=(M68kCpu)one[1];FileManager68k fm=(FileManager68k)one[2];
		check(call(memory,cpu,fm,0xa041,"Vol:plain.txt",null)==0,"SetFilLock");
		Object[] two=fileManager(volume);M68kMemory m2=(M68kMemory)two[0];M68kCpu c2=(M68kCpu)two[1];FileManager68k fm2=(FileManager68k)two[2];
		int pb=infoBlock(m2,"Vol:plain.txt");c2.a[0]=pb;fm2.handle(c2,0xa00c);
		check((m2.readByte(pb+30)&1)!=0,"another VM sees the lock (ioFlAttrib bit 0)");
		long logical=m2.readLong(pb+54),physical=m2.readLong(pb+58);
		check(logical==5&&physical>=512&&physical%512==0,"a physical length in allocation blocks: "+physical);
		check(call(m2,c2,fm2,0xa009,"Vol:plain.txt",null)==-45&&f.exists(),"PBDelete of the locked file: fLckdErr");
		check(call(m2,c2,fm2,0xa042,"Vol:plain.txt",null)==0&&f.canWrite(),"RstFilLock unlocks it on the host");
		int created=(int)(631152000L+2_082_844_800L+Toolbox68k.localOffsetSeconds()); // 1990-01-01 00:00 local
		pb=infoBlock(m2,"Vol:plain.txt");c2.a[0]=pb;fm2.handle(c2,0xa00c);m2.writeLong(pb+72,created);m2.writeLong(pb+76,0);c2.a[0]=pb;fm2.handle(c2,0xa00d); // SetFileInfo ioFlCrDat
		Object[] three=fileManager(volume);M68kMemory m3=(M68kMemory)three[0];M68kCpu c3=(M68kCpu)three[1];FileManager68k fm3=(FileManager68k)three[2];
		pb=infoBlock(m3,"Vol:plain.txt");c3.a[0]=pb;fm3.handle(c3,0xa00c);
		if(GMenu.isMacOSX())check(m3.readLong(pb+72)==created,"the creation date is the host's: "+Integer.toUnsignedString(m3.readLong(pb+72))+" vs "+Integer.toUnsignedString(created));
	}

	/** PBDTGetAPPL's search covers the volume of the desktop database only (DocCreator listed one program once per volume). */
	static void desktopDatabasePerVolume(File a,File b) throws Exception {
		a.mkdirs();b.mkdirs();File app=new File(b,"Tool");Files.write(app.toPath(),new byte[0]);
		ResourceFile68k fork=new ResourceFile68k(app);fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR "),0,null,0,new byte[]{1,'x'}));
		ResourceFile68k.writeForkBytes(app,fork.serialize(),ResourceFile68k.Storage.NONE);
		FinderInfo68k.write(app,new byte[]{'A','P','P','L','T','z','T','z',0,0,0,0,0,0,0,0});
		M68kMemory memory=new M68kMemory();new Mac68kApi(memory);
		FileManager68k fm=new FileManager68k(memory,StackTextEncoding.ROMAN,new ArrayList<File>(Arrays.asList(a,b)),new ArrayList<String>(Arrays.asList("A","B")));
		int creator=ResourceFile68k.fourcc("TzTz");
		check(fm.findApplication(creator,1,0)==null,"volume A's database has no such program");
		File found=fm.findApplication(creator,1,1);
		check(found!=null&&found.getCanonicalFile().equals(app.getCanonicalFile()),"volume B's has it: "+found);
	}

	// ------------------------------------------------------------------ helpers

	private static Object[] vm(OStack stack) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox is set up
		return new Object[]{memory,api,cpu};
	}
	private static void call(Mac68kApi api,M68kCpu cpu,int trap) throws Exception {pc+=2;api.handle(cpu,trap,pc);}
	/** A GrafPort of its own (OpenPort) as the current port. */
	private static int openPort(M68kMemory memory,Mac68kApi api,M68kCpu cpu) throws Exception {
		int port=memory.allocate(108,4);memory.fill(port,108,0);
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],port);call(api,cpu,0xa86f); // OpenPort
		return port;
	}
	private static int rect(M68kMemory memory,int top,int left,int bottom,int right) throws Exception {
		int r=memory.allocate(8,2);memory.writeWord(r,top);memory.writeWord(r+2,left);memory.writeWord(r+4,bottom);memory.writeWord(r+6,right);return r;
	}
	private static Object[] fileManager(File volume) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		FileManager68k fm=new FileManager68k(memory,StackTextEncoding.ROMAN,new ArrayList<File>(Arrays.asList(volume)),new ArrayList<String>(Arrays.asList("Vol")));
		fm.setRequester("Rinaldi");fm.setDefaultDirectory(volume);
		return new Object[]{memory,cpu,fm};
	}
	private static int infoBlock(M68kMemory memory,String name) throws Exception {
		int pb=memory.allocate(128,2),n=memory.allocate(256,2);memory.fill(pb,128,0);
		byte[] b=name.getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(n,b.length);memory.load(n+1,b);memory.writeLong(pb+18,n);
		return pb;
	}
	private static int call(M68kMemory memory,M68kCpu cpu,FileManager68k fm,int trap,String name,String newName) throws Exception {
		int pb=infoBlock(memory,name);cpu.a[0]=pb;fm.handle(cpu,trap);return (short)memory.readWord(pb+16);
	}
	private static java.util.List<String[]> items(byte[] menu){
		java.util.List<String[]> out=new ArrayList<String[]>();int p=14+1+(menu[14]&0xff);
		while(p<menu.length&&menu[p]!=0){int n=menu[p]&0xff;String text=new String(menu,p+1,n,StandardCharsets.ISO_8859_1);p+=1+n;
			out.add(new String[]{text,menu[p+1]==0?"":String.valueOf((char)menu[p+1])});p+=4;}
		return out;
	}
	private static String pascal(byte[] b,int at){return new String(b,at+1,Math.min(b[at]&0xff,b.length-at-1),StandardCharsets.ISO_8859_1);}
	private static int u2(byte[] b,int at){return (b[at]&0xff)<<8|b[at+1]&0xff;}
	private static int u4(byte[] b,int at){return u2(b,at)<<16|u2(b,at+2);}
	private static void put(byte[] b,int at,int value,int size){for(int i=0;i<size;i++)b[at+i]=(byte)(value>>>(8*(size-1-i)));}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){
		if(f.isFile()){HostFileAttributes68k.setLocked(f,false);}
		File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();
	}
}
