import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * What 68K externals write - files, Finder information, their stack's resources, the card picture, the Standard File folder - reaches
 * the host and the stack, as it does in HyperCard (found with G-XCollection 1.0's file and resource XCMDs, CompileIt! externals):
 * HyperTalk's own colon form of a host path names a folder to be made even with a stale ioDirID, the File Manager of an external
 * keeps Finder information, a 'TEXT' file kept as UTF-8 that is retyped gets the program's bytes, LongToStr is unsigned, resources
 * added to the current stack's resource file are the stack's, ChangedMaskAndData keeps the pixels the external left alone, and
 * SFSaveDisk/CurDirStore set by an external steer HyperTalk's next file dialog. Headless; fixtures are made here.
 */
public class App68kXcmdStackWritesTest {
	public static void main(String[] args) throws Exception {
		longToStrIsUnsigned();
		File dir=Files.createTempDirectory("hz-xcmd-writes").toFile().getCanonicalFile();
		try{
			OStack stack=stackIn(dir);
			fileManagerWrites(stack,dir);
			stackResources(stack,dir);
			stackFonts(stack,dir);
			readOnlyStack(dir);
			stackByItsPath(dir);
			closedStackByPath(stack,dir);
			usedStackClosedByPath(dir);
			maskAndData();
			externalCalls(stack,dir);
		}finally{deleteTree(dir);}
		System.out.println("App68kXcmdStackWritesTest passed");
		System.exit(0);
	}

	/** LongToStr (request 13) writes an unsigned number: MtGetFInfo's dates (seconds since 1904, past 2^31) read 18446744072247523090. */
	static void longToStrIsUnsigned() throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);
		int block=memory.allocate(128,2),out=memory.allocate(256,2);
		HyperCard68kCallbacks callbacks=new HyperCard68kCallbacks(memory,api,block);
		memory.writeLong(block+80,0xA8DB3712);memory.writeLong(block+84,out);
		callbacks.handle(13);
		check("2832938770".equals(pascal(memory,out)),"LongToStr is unsigned: "+pascal(memory,out));
	}

	static OStack stackIn(File dir){
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();
		stack.legacyTextEncoding=StackTextEncoding.JAPANESE;stack.width=16;stack.height=8;
		return stack;
	}

	/** Parameter-block File Manager calls an external makes with HyperTalk's paths (":private:tmp:…:work:"). */
	static void fileManagerWrites(OStack stack,File dir) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);
		M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		File work=new File(dir,"work");
		// PBDirCreate with the folder's HyperTalk path and the ioDirID a PBHGetVInfo left in the block (ioVAlBlkSiz 32768): -43 before
		int pb=block(memory,colonPath(work)+":",-1,32768);
		cpu.a[0]=pb;cpu.d[0]=6;api.handle(cpu,0xa260,0x2000);
		check(memory.readWord(pb+16)==0&&work.isDirectory(),"PBDirCreate makes a folder named by a HyperTalk path: "+(short)memory.readWord(pb+16));
		// PBHCreate of a file in it, then PBHSetFInfo: the Finder information reaches the host (an external's VM kept it to itself)
		File a=new File(work,"a.dat");
		pb=block(memory,colonPath(a),0,32768);cpu.a[0]=pb;api.handle(cpu,0xa208,0x2002);
		check(memory.readWord(pb+16)==0&&a.isFile(),"PBHCreate makes a file named by a HyperTalk path: "+(short)memory.readWord(pb+16));
		pb=block(memory,colonPath(a),0,0);cpu.a[0]=pb;api.handle(cpu,0xa20c,0x2004);
		memory.load(pb+32,"DATAMtWr".getBytes(StandardCharsets.US_ASCII));cpu.a[0]=pb;api.handle(cpu,0xa20d,0x2006);
		byte[] info=FinderInfo68k.read(a);
		check(memory.readWord(pb+16)==0&&info!=null&&new String(info,0,8,StandardCharsets.US_ASCII).equals("DATAMtWr"),"an external's SetFInfo reaches the host's Finder information");
		// a 'TEXT' file kept as UTF-8 on the host, retyped by the program ('ttro'): from now on it reads the bytes as they are, so they are
		// its Shift-JIS text (MtSetFTC "ttro" then MtCopyFile/MtSwapFile copied UTF-8 mojibake)
		File u=new File(work,"u.txt");Files.write(u.toPath(),"日本語\n二行目".getBytes(StandardCharsets.UTF_8));
		FinderInfo68k.write(u,"TEXTttxt\0\0\0\0\0\0\0\0".getBytes(StandardCharsets.ISO_8859_1));
		Mac68kApi fresh=new Mac68kApi(memory=new M68kMemory(),stack);cpu=new M68kCpu(memory,0x1000,fresh); // another external's VM
		pb=block(memory,colonPath(u),0,0);cpu.a[0]=pb;fresh.handle(cpu,0xa20c,0x2008);
		memory.load(pb+32,"ttrottxt".getBytes(StandardCharsets.US_ASCII));cpu.a[0]=pb;fresh.handle(cpu,0xa20d,0x200a);
		byte[] sjis="日本語\r二行目".getBytes("Shift_JIS");
		check(java.util.Arrays.equals(Files.readAllBytes(u.toPath()),sjis),"a UTF-8 'TEXT' file retyped 'ttro' holds the program's bytes: "+new String(Files.readAllBytes(u.toPath()),StandardCharsets.ISO_8859_1));
		// HyperTalk resolves the volume an external names the stack's folder by ("work:" below "<folder>:", MtSelectFldr's answer)
		check(dir.equals(FileSystem68k.externalsVolume(stack).getCanonicalFile()),"the externals' first volume is the stack's folder");
	}

	/** Resources an external adds, renumbers or removes in the current stack's resource file go into the stack (MtMakeIcon, MtDelRsrc). */
	static void stackResources(OStack stack,File dir) throws Exception {
		byte[] icon=new byte[128];icon[0]=(byte)0x80;Files.write(new File(dir,"ICON_128.data").toPath(),icon);
		stack.rsrc.addResource(128,"ICON","old","ICON_128.data");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);
		M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		byte[] made=new byte[128];made[127]=1;int data=api.createHandle(made);
		int name=memory.allocate(256,2);byte[] nameBytes="アイコン".getBytes("Shift_JIS");memory.writeByte(name,nameBytes.length);memory.load(name+1,nameBytes);
		cpu.a[7]=top-14;memory.writeLong(cpu.a[7],name);memory.writeWord(cpu.a[7]+4,3000);memory.writeLong(cpu.a[7]+6,0x49434f4e);memory.writeLong(cpu.a[7]+10,data);
		api.handle(cpu,0xa9ab,0x3000); // AddResource
		api.application().resources.storeStackFiles();
		Rsrc.rsrcClass added=stack.rsrc.rsrcIdMap.get("ICON3000");
		check(added!=null&&"アイコン".equals(added.name),"an ICON an external adds is the stack's, named in the stack's encoding: "+(added==null?null:added.name));
		check(java.util.Arrays.equals(Files.readAllBytes(new File(dir,added.filename).toPath()),made),"the added ICON is stored as its bytes");
		check(stack.changed,"the stack is to be saved");
		// SetResInfo renumbers and renames the stack's own ICON
		cpu.a[7]=top-10;memory.writeWord(cpu.a[7],128);memory.writeLong(cpu.a[7]+2,0x49434f4e);api.handle(cpu,0xa9a0,0x3002); // GetResource: ID, type, result
		int old=memory.readLong(top-4);check(old!=0,"GetResource finds the stack's ICON");
		int newName=memory.allocate(16,2);memory.writeByte(newName,7);memory.load(newName+1,"renamed".getBytes(StandardCharsets.US_ASCII));
		cpu.a[7]=top-10;memory.writeLong(cpu.a[7],newName);memory.writeWord(cpu.a[7]+4,129);memory.writeLong(cpu.a[7]+6,old);
		api.handle(cpu,0xa9a9,0x3004); // SetResInfo
		api.application().resources.storeStackFiles();
		check(stack.rsrc.rsrcIdMap.get("ICON128")==null&&stack.rsrc.rsrcIdMap.get("ICON129")!=null&&"renamed".equals(stack.rsrc.rsrcIdMap.get("ICON129").name),"SetResInfo renumbers and renames the stack's ICON");
		// RmveResource removes one
		cpu.a[7]=top-10;memory.writeWord(cpu.a[7],3000);memory.writeLong(cpu.a[7]+2,0x49434f4e);api.handle(cpu,0xa9a0,0x3006);
		int h=memory.readLong(top-4);cpu.a[7]=top-4;memory.writeLong(cpu.a[7],h);api.handle(cpu,0xa9ad,0x3008);
		api.application().resources.storeStackFiles();
		check(stack.rsrc.rsrcIdMap.get("ICON3000")==null,"RmveResource removes the ICON from the stack");
	}

	/**
	 * The stack's bitmap fonts (kept as pictures) are 'FONT' resources to externals, as imported, and what an external makes of them
	 * is the stack's (FONT Maker's MakeFont: GetNamedResource of the family, RmveResource + AddResource of the grown strike; with
	 * no FONT to see it took family 128 for every new font and overwrote the stack's own). A strike a FOND lists is an 'NFNT'.
	 */
	static void stackFonts(OStack stack,File dir) throws Exception {
		byte[] strike=strike(65,66);
		HCResource.storeResource(stack,new byte[0],"FONT",16384,"Face");
		HCResource.storeResource(stack,strike,"FONT",16386,"");
		ResourceFile68k f=Mac68kResourceManager.forStack(stack);
		ResourceFile68k.Resource family=f.get(0x464f4e54,16384),size2=f.get(0x464f4e54,16386);
		check(family!=null&&"Face".equals(family.name)&&family.data().length==0,"the family's name record is a 'FONT' to externals");
		check(size2!=null&&java.util.Arrays.equals(size2.data(),strike),"a strike is its 'FONT' bytes again");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);
		M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		int name=memory.allocate(16,2);memory.writeByte(name,4);memory.load(name+1,"Face".getBytes(StandardCharsets.US_ASCII));
		cpu.a[7]=top-12;memory.writeLong(cpu.a[7],name);memory.writeLong(cpu.a[7]+4,0x464f4e54);api.handle(cpu,0xa9a1,0x6000); // GetNamedResource
		check(memory.readLong(top-4)!=0,"GetNamedResource finds the family by its name");
		// the strike grown by one character replaces the old one
		cpu.a[7]=top-10;memory.writeWord(cpu.a[7],16386);memory.writeLong(cpu.a[7]+2,0x464f4e54);api.handle(cpu,0xa9a0,0x6002);
		int h=memory.readLong(top-4);cpu.a[7]=top-4;memory.writeLong(cpu.a[7],h);api.handle(cpu,0xa9ad,0x6004); // RmveResource
		byte[] grown=strike(65,67);int data=api.createHandle(grown);int empty=memory.allocate(2,2);memory.writeByte(empty,0);
		cpu.a[7]=top-14;memory.writeLong(cpu.a[7],empty);memory.writeWord(cpu.a[7]+4,16386);memory.writeLong(cpu.a[7]+6,0x464f4e54);memory.writeLong(cpu.a[7]+10,data);
		api.handle(cpu,0xa9ab,0x6006); // AddResource
		api.application().resources.storeStackFiles();
		Rsrc.rsrcClass kept=stack.rsrc.getResourceAll(16386,"font");
		check(kept!=null&&kept.optionInfo instanceof Rsrc.FontInfo&&((Rsrc.FontInfo)kept.optionInfo).lastChar==67,"the grown strike is the stack's font");
		check("Face".equals(stack.rsrc.getResourceAll(16384,"font").name),"the family keeps its name");
		check(java.util.Arrays.equals(Mac68kResourceManager.forStack(stack).get(0x464f4e54,16386).data(),grown),"and an external sees its bytes");
		// a FOND names its strikes 'NFNT'
		byte[] fond=new byte[60];fond[52]=0;fond[53]=0;fond[54]=0;fond[55]=2;fond[58]=0x40;fond[59]=0x02;
		Files.write(new File(dir,"FOND_128.data").toPath(),fond);stack.rsrc.addResource(128,"FOND","Face","FOND_128.data");
		ResourceFile68k g=Mac68kResourceManager.forStack(stack);
		check(g.get(0x4e464e54,16386)!=null&&g.get(0x464f4e54,16386)==null,"a strike the FOND lists is an 'NFNT'");
		stack.rsrc.deleteResource("FOND",128);
	}
	/** A 2-pixel-high 'FONT' strike of characters first..last, each one pixel wide and set. */
	static byte[] strike(int first,int last) throws Exception {
		int n=last-first+1,count=n+2,rowWords=(n+1+15)/16,height=2;
		java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();java.io.DataOutputStream d=new java.io.DataOutputStream(out);
		d.writeShort(0x9000);d.writeShort(first);d.writeShort(last);d.writeShort(2);d.writeShort(0);d.writeShort(0);d.writeShort(1);d.writeShort(height);
		d.writeShort((26+rowWords*2*height+count*2-16)/2);d.writeShort(height);d.writeShort(0);d.writeShort(0);d.writeShort(rowWords);
		for(int y=0;y<height;y++)for(int b=0;b<rowWords*2;b++){int v=0;for(int bit=0;bit<8;bit++)if(b*8+bit<=n)v|=0x80>>bit;d.writeByte(v);}
		for(int i=0;i<count;i++)d.writeShort(Math.min(i,n+1));
		for(int i=0;i<count-1;i++)d.writeShort(0x0002);d.writeShort(0xffff);
		return out.toByteArray();
	}

	/** A stack that cannot be modified keeps its resources: its resource file is read-only to externals. */
	static void readOnlyStack(File dir) throws Exception {
		OStack locked=stackIn(dir);locked.cantModify=true;
		ResourceFile68k f=Mac68kResourceManager.forStack(locked);
		check(!f.writable&&f.stack==null,"a stack that cannot be modified is a read-only resource file");
	}

	/** OpenResFile of "the long name of this stack" (its .hzb without the extension, no HyperCard file there) is the stack's own
	 *  resource file: MtCRX pathThis(), … copies the stack's externals out, MtSaveTextRsrc pathThis(), … writes into it. */
	static void stackByItsPath(File dir) throws Exception {
		File bundle=new File(dir,"Bundle.hzb");bundle.mkdirs();
		OStack stack=new OStack(null);stack.file=new File(bundle,"_stack.xml");stack.path=stack.file.getPath();stack.legacyTextEncoding=StackTextEncoding.ROMAN;
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);
		M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		byte[] b=colonPath(new File(dir,"Bundle")).getBytes(StandardCharsets.UTF_8);int name=memory.allocate(256,2);memory.writeByte(name,b.length);memory.load(name+1,b);
		cpu.a[7]=top-6;memory.writeLong(cpu.a[7],name);api.handle(cpu,0xa997,0x4000); // OpenResFile
		int ref=(short)memory.readWord(top-2);
		check(ref>0&&api.application().resources.fileOfRefNum(ref)!=null&&Mac68kResourceManager.isStackPath(stack,new File(dir,"Bundle")),"OpenResFile of the stack's long-name path opens the stack's resource file: "+ref);
	}

	/**
	 * A closed HyperZebra stack named by path - "the long name" (its .hzb without the extension) or the .hzb file as "answer file"
	 * gives it - is a 'STAK' file whose resource fork is the stack's resources (G-XCollection's installer: MtCRX into the chosen
	 * stack). What an external adds there is in the stack file when it returns; nothing is written into a fork of the ZIP.
	 */
	static void closedStackByPath(OStack current,File dir) throws Exception {
		File packed=new File(dir,"Other.hzb");
		File folder=StackBundle.create(packed);
		OStack other=StackSavingTest.stack(folder);
		Files.write(new File(folder,"ICON_128.data").toPath(),new byte[128]);other.rsrc.addResource(128,"ICON","icon","ICON_128.data");
		XMLwrite writer=XMLwrite.withoutAutosave(other);other.saveXML=writer;
		check(writer.saveStackNow()&&StackBundle.isPacked(packed),"the other stack file is written");
		StackBundle.forgetAll(); // closed
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,current);
		M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		File longName=new File(dir,"Other");
		int pb=block(memory,colonPath(longName),0,0);cpu.a[0]=pb;api.handle(cpu,0xa20c,0x5000); // PBHGetFInfo
		check(memory.readWord(pb+16)==0&&memory.readLong(pb+32)==0x5354414b&&memory.readLong(pb+36)==0x57494c44,"the stack's long-name path is a 'STAK'/'WILD' file: "+(short)memory.readWord(pb+16));
		check(memory.readLong(pb+64)>=16,"with the stack's resources in its resource fork: "+memory.readLong(pb+64));
		pb=block(memory,packed.getAbsolutePath(),0,0);cpu.a[0]=pb;api.handle(cpu,0xa20c,0x5002);
		check(memory.readWord(pb+16)==0&&memory.readLong(pb+32)==0x5354414b,"so is the .hzb file by the host path answer file gives");
		// OpenResFile, AddResource, UpdateResFile, CloseResFile as MtCRX installs an external into it
		int name=memory.allocate(256,2);byte[] b=colonPath(longName).getBytes(StandardCharsets.UTF_8);memory.writeByte(name,b.length);memory.load(name+1,b);
		cpu.a[7]=top-6;memory.writeLong(cpu.a[7],name);api.handle(cpu,0xa997,0x5004);int ref=(short)memory.readWord(top-2);
		check(ref>0,"OpenResFile opens the stack's long-name path: "+ref);
		cpu.a[7]=top-10;memory.writeWord(cpu.a[7],128);memory.writeLong(cpu.a[7]+2,0x49434f4e);api.handle(cpu,0xa9a0,0x5006);
		check(memory.readLong(top-4)!=0,"the stack's ICON is in it");
		int data=api.createHandle("installed".getBytes(StandardCharsets.US_ASCII)),resName=memory.allocate(16,2);memory.writeByte(resName,4);memory.load(resName+1,"memo".getBytes(StandardCharsets.US_ASCII));
		cpu.a[7]=top-14;memory.writeLong(cpu.a[7],resName);memory.writeWord(cpu.a[7]+4,129);memory.writeLong(cpu.a[7]+6,0x54455854);memory.writeLong(cpu.a[7]+10,data);
		api.handle(cpu,0xa9ab,0x5008); // AddResource
		cpu.a[7]=top-2;memory.writeWord(cpu.a[7],ref);api.handle(cpu,0xa999,0x500a); // UpdateResFile
		cpu.a[7]=top-2;memory.writeWord(cpu.a[7],ref);api.handle(cpu,0xa99a,0x500c); // CloseResFile
		api.application().resources.storeStackFiles(); // the external returns
		check(new String(StackSavingTest.entry(packed,"TEXT_129.data"),StandardCharsets.US_ASCII).equals("installed"),"the resource is in the stack file");
		check(new String(StackSavingTest.entry(packed,"_stack.xml"),StandardCharsets.UTF_8).contains("<type>TEXT</type>"),"and in the stack's resource list");
		byte[] fork=ResourceFile68k.readForkBytes(packed,null);
		check(fork==null||fork.length==0,"nothing is written into a resource fork of the ZIP");
		File[] left=new File(AppPaths.stateDirectory(),".stack-files").listFiles();
		check(left==null||left.length==0,"the stand-in file is gone once the external returned");
	}

	/**
	 * A stack in use, opened by its long-name path (no HyperCard file beside its .hzb, as in the web player) and closed again by
	 * an external, stays in the resource chain, as when its HyperCard file is there: RAVEN -Wings ZERO-'s MtGetRsrcList closed
	 * the map stack in use, and UxReadTXTRes then found none of its TXT resources (the events had no map).
	 */
	static void usedStackClosedByPath(File dir) throws Exception {
		File usedFolder=new File(dir,"Map.hzb");usedFolder.mkdirs();
		OStack used=StackSavingTest.stack(usedFolder);
		Files.write(new File(usedFolder,"ICON_300.data").toPath(),new byte[128]);used.rsrc.addResource(300,"ICON","map icon","ICON_300.data");
		File mainFolder=new File(dir,"Game.hzb");mainFolder.mkdirs();
		OStack main=StackSavingTest.stack(mainFolder);
		main.usingStacks.add(used);
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,main);
		M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00fff000;
		cpu.a[7]=top-10;memory.writeWord(cpu.a[7],300);memory.writeLong(cpu.a[7]+2,0x49434f4e);api.handle(cpu,0xa9a0,0x6000); // GetResource
		check(memory.readLong(top-4)!=0,"the used stack's ICON is in the chain");
		int name=memory.allocate(256,2);byte[] b=colonPath(new File(dir,"Map")).getBytes(StandardCharsets.UTF_8);memory.writeByte(name,b.length);memory.load(name+1,b);
		cpu.a[7]=top-6;memory.writeLong(cpu.a[7],name);api.handle(cpu,0xa997,0x6002); // OpenResFile
		int ref=(short)memory.readWord(top-2);
		check(ref>0,"OpenResFile of the used stack's long-name path: "+ref);
		cpu.a[7]=top-2;memory.writeWord(cpu.a[7],ref);api.handle(cpu,0xa99a,0x6004); // CloseResFile
		check(api.application().resources.isOpen(ref),"its file stays open for the stack in use");
		cpu.a[7]=top-10;memory.writeWord(cpu.a[7],300);memory.writeLong(cpu.a[7]+2,0x49434f4e);api.handle(cpu,0xa9a0,0x6006); // GetResource
		check(memory.readLong(top-4)!=0,"and its ICON is still in the chain after the external closed it");
	}

	/** ChangedMaskAndData takes the pixels the external changed and keeps the others (a colour picture stays colour). */
	static void maskAndData() throws Exception {
		OStack stack=new OStack(null);stack.width=16;stack.height=8;OCard card=new OCard(stack);stack.curCard=card;card.showPict=true;
		BufferedImage picture=new BufferedImage(16,8,BufferedImage.TYPE_INT_ARGB);picture.setRGB(0,0,0xffff0000);card.pict=picture;
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);
		int block=memory.allocate(128,2),mask=memory.allocate(14,2),bits=memory.allocate(14,2);
		HyperCard68kCallbacks callbacks=new HyperCard68kCallbacks(memory,api,block);
		memory.writeLong(block+80,mask);memory.writeLong(block+84,bits);
		callbacks.handle(29); // GetMaskAndData
		check(memory.readWord(block+78)==0,"GetMaskAndData hands out the card picture");
		int data=memory.readLong(bits),rowBytes=memory.readWord(bits+4);
		memory.writeByte(data+3*rowBytes,0x04); // pixel (5,3) black
		callbacks.handle(30); // ChangedMaskAndData
		check((card.pict.getRGB(5,3)&0xffffffffL)==0xff000000L,"the pixel the external drew is black");
		check((card.pict.getRGB(0,0)&0xffffffffL)==0xffff0000L,"a pixel it left alone keeps its colour (was made black)");
		check((card.pict.getRGB(1,0)>>>24)==0,"an unpainted pixel stays transparent");
	}

	/** Through a real external call: a resource it adds is stored when it returns, and its SFSaveDisk/CurDirStore move answer file. */
	static void externalCalls(OStack stack,File dir) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x7004,0xa122);                          // MOVEQ #4,D0; NewHandle
		a.w(0x2f08);                                 // MOVE.L A0,-(SP): theData
		a.w(0x2f3c).l(0x54455854);                   // MOVE.L #'TEXT',-(SP)
		a.w(0x3f3c,3001);                            // MOVE.W #3001,-(SP)
		a.peaPc("name");a.w(0xa9ab);                 // PEA name(PC); AddResource
		a.w(0x31fc,0x0001,0x0214);                   // MOVE.W #1,SFSaveDisk: vRefNum -1, the startup disk
		a.w(0x21fc).l(2).w(0x0398);                  // MOVE.L #2,CurDirStore: its root
		a.w(0x4e75);
		a.label("name");a.pstr("memo");
		TTalk.externalFileDialogFolder=null;
		Xcmd68k.execute(a.assemble(),new String[0],StackTextEncoding.JAPANESE,stack);
		Rsrc.rsrcClass memo=stack.rsrc.rsrcIdMap.get("TEXT3001");
		check(memo!=null&&"memo".equals(memo.name),"a resource an external adds is the stack's when it returns, without UpdateResFile");
		File boot=FileSystem68k.bootVolumeDirectory().getCanonicalFile();
		check(TTalk.externalFileDialogFolder!=null&&boot.equals(TTalk.externalFileDialogFolder.getCanonicalFile()),"SFSaveDisk/CurDirStore an external set become answer file's folder: "+TTalk.externalFileDialogFolder);
		check(boot.equals(TTalk.fileDialogFolder(dir).getCanonicalFile()),"answer/ask file start in that folder");
		TTalk.externalFileDialogFolder=null;
		check(dir.equals(TTalk.fileDialogFolder(dir)),"else in the stack's folder");
	}

	/** A parameter block with a Pascal name, ioVRefNum and ioDirID (the rest zero). */
	static int block(M68kMemory memory,String name,int vRefNum,int dirId) throws Exception {
		int pb=memory.allocate(128,2);memory.fill(pb,128,0);
		byte[] b=name.getBytes("Shift_JIS");int p=memory.allocate(256,2);memory.writeByte(p,b.length);memory.load(p+1,b);
		memory.writeLong(pb+18,p);memory.writeWord(pb+22,vRefNum);memory.writeLong(pb+48,dirId);
		return pb;
	}
	/** HyperTalk's form of a host path (":Users:me:Stacks:x"). */
	static String colonPath(File f){return f.getAbsolutePath().replace('/',':');}
	static String pascal(M68kMemory memory,int p) throws Exception {int n=memory.readByte(p);byte[] b=new byte[n];for(int i=0;i<n;i++)b[i]=(byte)memory.readByte(p+1+i);return new String(b,StandardCharsets.ISO_8859_1);}
	static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
	static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
