import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What the AOL XCMD collection (checked Oct 24 2026) needs from the File Manager, the Desktop Database, the Apple Event Manager,
 * the PPC Browser and the Movie Toolbox: an unknown volume in PBOpenWD is nsvErr, not a Java exception that stopped the
 * handler (FileList), PBSetCatInfo with no name sets the folder ioDirID (Core Collection's ChangeType), PBDTGetComment
 * without ioDTReqCount (GetComment), PBDTGetAPPL finds HyperCard ('WILD': HyperZebra) for an external (GetAppPath), a
 * HyperZebra stack file is a 'STAK' file (DevStack's Files(...,"STAK")), an Apple event an external sends HyperCard reaches
 * HyperCard (SendAEData) also by a TargetID, the PPC Browser lists this machine's programs (ShowPPCBrowser), and the
 * Movie Toolbox's Copy/Paste/Add/ClearMovieSelection (QTAssemble), IUMagString's Roman order with "_" after the letters
 * (HyperHIT's relation directory) and small process serial numbers for HyperCard and the Finder (Process Monitor). Headless;
 * fixtures are made here.
 */
public class App68kAolFilesTest {
	private static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-aolfiles").toFile().getCanonicalFile();
		try{
			OStack stack=stackIn(new File(dir,"S"),"S");
			unknownVolumeIsNsvErr(new File(dir,"vol"));
			setCatInfoOfTheFolder(new File(dir,"vol2"));
			folderCustomIconNeedsIconFile(new File(dir,"vol3"));
			foldersMadeAtOnce(new File(dir,"vol4"));
			stackFileIsStak(dir);
			getCommentWithoutRequestCount(stack);
			hyperCardInTheDesktopDatabase(stack);
			appleEventToHyperCard(stack);
			ppcBrowser(stack);
			movieEditing(stack,new File(dir,"movies"));
			magStringRomanOrder(stack);
			processSerialNumbersAreSmall(stack);
		}finally{AppleEvents68k.hyperCardReceiver=null;PpcBrowser68k.chooser=null;deleteTree(dir);}
		System.out.println("App68kAolFilesTest passed");
		System.exit(0);
	}

	static OStack stackIn(File dir,String name){
		dir.mkdirs();
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();stack.name=name;
		stack.legacyTextEncoding=StackTextEncoding.ROMAN;stack.width=16;stack.height=8;
		return stack;
	}
	/** An external's VM for {@code stack}, its Toolbox set up (low memory, the resource chain) by a first trap. */
	private static Object[] vm(OStack stack) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount
		return new Object[]{memory,api,cpu};
	}

	/** FileList("Nowhere:"): PBOpenWD, PBGetCatInfo and PBHOpen on a volume that is not mounted answer nsvErr; the trap returns. */
	static void unknownVolumeIsNsvErr(File volume) throws Exception {
		volume.mkdirs();
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		FileManager68k fm=fileManager(memory,volume);
		int pb=block(memory,"Nowhere:");
		cpu.d[0]=1;cpu.a[0]=pb;fm.handle(cpu,0xa260); // PBOpenWD (it threw FileManager68k$NoSuchVolume)
		check((short)memory.readWord(pb+16)==-35,"PBOpenWD on an unknown volume: nsvErr, was "+(short)memory.readWord(pb+16));
		pb=block(memory,"Nowhere:Folder:");
		cpu.d[0]=9;cpu.a[0]=pb;fm.handle(cpu,0xa260); // PBGetCatInfo
		check((short)memory.readWord(pb+16)==-35,"PBGetCatInfo on an unknown volume: "+(short)memory.readWord(pb+16));
	}

	/** StuffIt Expander restoring a folder (HyperDungeon.sit) sets kHasCustomIcon: it reaches the host folder when "Icon\r" is there, not otherwise. */
	static void folderCustomIconNeedsIconFile(File volume) throws Exception {
		File withIcon=new File(volume,"With Icon"),without=new File(volume,"Without");withIcon.mkdirs();without.mkdirs();
		Files.write(new File(withIcon,"Icon\r").toPath(),new byte[0]);
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);
		FileManager68k fm=fileManager(memory,volume);
		byte[] info=new byte[16];info[8]=0x05; // kHasCustomIcon | kHasBeenInited
		check(fm.setCatalogEntry(withIcon,null,info,null,0,0,null)==0,"set the Finder info of the folder with an Icon file");
		byte[] host=FinderInfo68k.read(withIcon);
		check(host!=null&&(host[8]&0x04)!=0,"the host folder with an Icon file got its custom icon flag");
		check(fm.setCatalogEntry(without,null,info,null,0,0,null)==0,"set the Finder info of the folder without an Icon file");
		host=FinderInfo68k.read(without);
		check(host==null||(host[8]&0x04)==0,"no stray custom icon flag on a folder with no Icon file");
		info[8]=0x40; // kIsInvisible stays the host's
		fm.setCatalogEntry(withIcon,null,info,null,0,0,null);
		host=FinderInfo68k.read(withIcon);
		check(host==null||(host[8]&0x40)==0,"a program still cannot hide a host folder");
	}

	/** PBSetCatInfo with ioFDirIndex 0 and an empty name sets the folder ioDirID names, as PBGetCatInfo reads it (it was fnfErr). */
	static void setCatInfoOfTheFolder(File volume) throws Exception {
		new File(volume,"Folder").mkdirs();
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		FileManager68k fm=fileManager(memory,volume);
		int pb=block(memory,"Vol:Folder");
		cpu.d[0]=9;cpu.a[0]=pb;fm.handle(cpu,0xa260);
		check((short)memory.readWord(pb+16)==0,"GetCatInfo of the folder");
		int dirId=memory.readLong(pb+48),modified=memory.readLong(pb+76)-86400*3; // three days earlier
		memory.writeByte(memory.readLong(pb+18),0);memory.writeWord(pb+28,0);memory.writeLong(pb+48,dirId);memory.writeLong(pb+76,modified);
		cpu.d[0]=10;cpu.a[0]=pb;fm.handle(cpu,0xa260); // PBSetCatInfo(ioDirID, no name)
		check((short)memory.readWord(pb+16)==0,"PBSetCatInfo of the folder ioDirID with no name: "+(short)memory.readWord(pb+16));
		pb=block(memory,"Vol:Folder");cpu.d[0]=9;cpu.a[0]=pb;fm.handle(cpu,0xa260);
		check(memory.readLong(pb+76)==modified,"the folder took the modification date");
	}

	/** SweetMail makes its folders within a millisecond of each other and walks their folder with indexed PBGetCatInfo after each:
	 *  every one is there at once (the listing kept from the walk before stood for the same time stamp). */
	static void foldersMadeAtOnce(File volume) throws Exception {
		volume.mkdirs();
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		FileManager68k fm=fileManager(memory,volume);
		int pb=memory.allocate(128,2),name=memory.allocate(256,2);
		for(int made=1;made<=60;made++){
			byte[] n=String.format("F%02d",made).getBytes(StandardCharsets.ISO_8859_1);
			memory.fill(pb,128,0);memory.writeLong(pb+18,name);memory.writeByte(name,n.length);memory.load(name+1,n);memory.writeWord(pb+22,-1);memory.writeLong(pb+48,2);
			cpu.d[0]=6;cpu.a[0]=pb;fm.handle(cpu,0xa260); // PBDirCreate
			check((short)memory.readWord(pb+16)==0,"PBDirCreate "+made+": "+(short)memory.readWord(pb+16));
			memory.fill(pb,128,0);memory.writeLong(pb+18,name);memory.writeWord(pb+22,-1);memory.writeLong(pb+48,2);memory.writeWord(pb+28,made); // ioFDirIndex: the newest is the last by name
			cpu.d[0]=9;cpu.a[0]=pb;fm.handle(cpu,0xa260); // PBGetCatInfo
			check((short)memory.readWord(pb+16)==0&&Arrays.equals(memory.readBytes(name+1,memory.readByte(name)),n),"entry "+made+" of the folder: "+(short)memory.readWord(pb+16));
		}
	}

	/** A packed .hzb is a HyperCard stack ('STAK'/'WILD') to externals, also with Finder info that holds only flags (its custom icon). */
	static void stackFileIsStak(File dir) throws Exception {
		File hzb=new File(dir,"Stack.hzb");
		try(java.util.zip.ZipOutputStream z=new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(hzb))){
			z.putNextEntry(new java.util.zip.ZipEntry("mimetype"));z.write("application/x-hyperzebra-stack".getBytes(StandardCharsets.US_ASCII));z.closeEntry();
			z.putNextEntry(new java.util.zip.ZipEntry("_stack.xml"));z.write("<stack/>".getBytes(StandardCharsets.US_ASCII));z.closeEntry();
		}
		byte[] info=FinderInfo68k.read(hzb);
		check(info!=null&&new String(info,0,8,StandardCharsets.ISO_8859_1).equals("STAKWILD"),"a .hzb is STAK/WILD: "+(info==null?null:new String(info,0,8,StandardCharsets.ISO_8859_1)));
		byte[] flags=new byte[16];flags[8]=0x04; // kHasCustomIcon only
		FinderInfo68k.write(hzb,flags);
		info=FinderInfo68k.read(hzb);
		if(FinderInfo68k.stored(hzb)!=null)check(info!=null&&new String(info,0,8,StandardCharsets.ISO_8859_1).equals("STAKWILD")&&(info[8]&0x04)!=0,"flags-only Finder info keeps its flags and gets the stack's type");
		File txt=new File(dir,"note.txt");Files.write(txt.toPath(),"x".getBytes(StandardCharsets.US_ASCII));
		check(new String(FinderInfo68k.read(txt),0,4,StandardCharsets.ISO_8859_1).equals("TEXT"),"other files keep their guess");
	}

	/** PBDTGetComment fills ioDTBuffer whatever ioDTReqCount holds (Core Collection's GetComment never sets it). */
	static void getCommentWithoutRequestCount(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		File f=new File(stack.file.getParentFile(),"commented.txt");Files.write(f.toPath(),"c".getBytes(StandardCharsets.US_ASCII));
		String path=FileSystem68k.macPathOf(f);check(path!=null,"the fixture is on a volume");
		byte[] comment="hello comment".getBytes(StandardCharsets.US_ASCII);
		int pb=block(memory,path),buffer=memory.allocate(256,2);memory.load(buffer,comment);
		memory.writeWord(pb+24,0);memory.writeLong(pb+32,buffer);memory.writeLong(pb+36,comment.length);
		cpu.d[0]=0x28;cpu.a[0]=pb;api.handle(cpu,0xa260,0x1000); // PBDTSetComment
		if((short)memory.readWord(pb+16)!=0){TestSkip.part("no Finder comments on this host: GetComment not checked");return;}
		pb=block(memory,path);memory.fill(buffer,256,0);memory.writeWord(pb+24,0);memory.writeLong(pb+32,buffer);memory.writeLong(pb+36,0); // ioDTReqCount 0
		cpu.d[0]=0x2a;cpu.a[0]=pb;api.handle(cpu,0xa260,0x1002); // PBDTGetComment
		check((short)memory.readWord(pb+16)==0&&memory.readLong(pb+40)==comment.length,"PBDTGetComment answers the comment: act="+memory.readLong(pb+40));
		check(Arrays.equals(memory.readBytes(buffer,comment.length),comment),"the comment's bytes");
	}

	/** PBDTGetAPPL('WILD') for an external finds HyperCard: HyperZebra's own program when no HyperCard is on the volumes. */
	static void hyperCardInTheDesktopDatabase(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		Toolbox68k tb=api.application();
		File program=FileSystem68k.hyperZebraProgram();
		check(program!=null&&program.exists(),"HyperZebra's program is known: "+program);
		int volume=tb.files.fileManager.volumeIndexOf(program);
		if(volume<0){TestSkip.part("HyperZebra's program is on no mounted volume: PBDTGetAPPL not checked");return;}
		int pb=block(memory,""),name=memory.allocate(64,2);memory.writeLong(pb+18,name);
		memory.writeWord(pb+24,-32700-volume);memory.writeWord(pb+26,1);memory.writeLong(pb+52,0x57494c44);
		cpu.d[0]=0x27;cpu.a[0]=pb;api.handle(cpu,0xa260,0x1000);
		check((short)memory.readWord(pb+16)==0,"PBDTGetAPPL 'WILD' finds HyperCard: "+(short)memory.readWord(pb+16));
		check(memory.readByte(name)>0,"with the application's name");
	}

	/**
	 * AESend from an external to HyperCard (its own process by its PSN, or by signature, or a TargetID naming it) is HyperCard's
	 * to handle: the event's class, ID and parameters reach it as text and its reply comes back (SendAEData had procNotFound).
	 */
	static void appleEventToHyperCard(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		List<String> seen=new ArrayList<String>();
		AppleEvents68k.hyperCardReceiver=e->{
			check(AppleEvents68k.currentHyperCardEvent()==e,"the event is the current one while HyperCard handles it");
			seen.add(e.request("class",null)+"/"+e.request("id",null)+" "+e.request("data",null)+" "+e.request("data","kwd2")+" "+e.request("sender",null));
			e.reply("pong "+e.request("data",null),null,false);return 0;};
		byte[] psn={0,0,0,1,0,0,(byte)(Toolbox68k.HYPERCARD_SERIAL>>8),(byte)Toolbox68k.HYPERCARD_SERIAL};
		String reply=sendToHyperCard(memory,api,cpu,0x70736e20,psn,"hello there");
		check(seen.size()==1&&seen.get(0).equals("Demo/NewC hello there 7 HyperCard"),"HyperCard got the event: "+seen);
		check("pong hello there".equals(reply),"the reply comes back: "+reply);
		check(AppleEvents68k.currentHyperCardEvent()==null,"no current event afterwards");
		reply=sendToHyperCard(memory,api,cpu,0x7369676e,new byte[]{'W','I','L','D'},"by signature");
		check("pong by signature".equals(reply),"by signature: "+reply);
		byte[] target=new byte[4+0x48+102+0x48];target[4+2]=9;System.arraycopy("HyperCard".getBytes(StandardCharsets.US_ASCII),0,target,4+3,9);target[4+0x24+1]=1; // a TargetID: PPCPortRec named HyperCard
		reply=sendToHyperCard(memory,api,cpu,0x74617267,target,"by target");
		check("pong by target".equals(reply),"by TargetID: "+reply);
		AppleEvents68k.hyperCardReceiver=e->-1708;
		int[] result={0};String none=sendToHyperCard(memory,api,cpu,0x70736e20,psn,"nobody",result);
		// as Apple's AESend XCMD ("errn in reply is") and SendAEData ("Reply error:") expect: AESend succeeds, the error is the reply's keyErrorNumber
		check(result[0]==0&&"(error -1701)".equals(none),"an event HyperCard does not handle: AESend noErr, no direct object in the reply - was "+result[0]+" "+none);
	}
	private static String sendToHyperCard(M68kMemory memory,Mac68kApi api,M68kCpu cpu,int addressType,byte[] address,String text) throws Exception {
		int[] result={0};String reply=sendToHyperCard(memory,api,cpu,addressType,address,text,result);
		check(result[0]==0,"AESend to HyperCard: "+result[0]);return reply;
	}
	private static String sendToHyperCard(M68kMemory memory,Mac68kApi api,M68kCpu cpu,int addressType,byte[] address,String text,int[] result) throws Exception {
		int addr=memory.allocate(8,2),event=memory.allocate(8,2),reply=memory.allocate(8,2),data=memory.allocate(256,2),out=memory.allocate(256,2),type=memory.allocate(4,2),size=memory.allocate(4,2);
		memory.load(data,address);
		pack8(memory,api,cpu,0x0825,new int[]{addressType,4,data,4,address.length,4,addr,4}); // AECreateDesc(type, ptr, size, &desc)
		pack8(memory,api,cpu,0x0b14,new int[]{0x44656d6f,4,0x4e657743,4,addr,4,-1,2,0,4,event,4}); // AECreateAppleEvent('Demo', 'NewC', addr, kAutoGenerateReturnID, kAnyTransactionID, &event)
		byte[] t=text.getBytes(StandardCharsets.US_ASCII);memory.load(data,t);
		pack8(memory,api,cpu,0x0a0f,new int[]{event,4,0x2d2d2d2d,4,0x54455854,4,data,4,t.length,4}); // AEPutParamPtr(&event, '----', 'TEXT', ptr, size)
		memory.writeLong(data,7);
		pack8(memory,api,cpu,0x0a0f,new int[]{event,4,0x6b776432,4,0x6c6f6e67,4,data,4,4,4}); // a long parameter 'kwd2' reads as text
		result[0]=pack8(memory,api,cpu,0x0d17,new int[]{event,4,reply,4,3,4,0,2,600,4,0,4,0,4}); // AESend(&event, &reply, kAEWaitReply, normal, 600, nil, nil)
		if(result[0]!=0)return null;
		int r=pack8(memory,api,cpu,0x0e11,new int[]{reply,4,0x2d2d2d2d,4,0x54455854,4,type,4,out,4,255,4,size,4}); // AEGetParamPtr(&reply, '----', 'TEXT', &type, buf, 255, &size)
		return r!=0?"(error "+r+")":new String(memory.readBytes(out,memory.readLong(size)),StandardCharsets.US_ASCII);
	}
	/** A Pack8 call: the arguments in Pascal order as value/size pairs; the OSErr result. */
	private static int pack8(M68kMemory memory,Mac68kApi api,M68kCpu cpu,int selector,int[] args) throws Exception {
		int bytes=0;for(int i=1;i<args.length;i+=2)bytes+=args[i];
		cpu.a[7]=TOP-2-bytes;memory.writeWord(TOP-2,0);int at=TOP-2;
		for(int i=0;i<args.length;i+=2){at-=args[i+1];if(args[i+1]==4)memory.writeLong(at,args[i]);else memory.writeWord(at,args[i]);}
		cpu.d[0]=selector;api.handle(cpu,0xa816,0x1100);
		return (short)memory.readWord(TOP-2);
	}

	/** PPCBrowser lists HyperCard for an external and answers the chosen port and this machine (it was userCanceledErr at once). */
	static void ppcBrowser(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		List<List<String>> offered=new ArrayList<List<String>>();
		PpcBrowser68k.chooser=(prompt,names)->{offered.add(names);return names.indexOf("HyperCard");};
		int prompt=memory.allocate(32,2),location=memory.allocate(128,2),port=memory.allocate(128,2);memory.writeByte(prompt,4);memory.load(prompt+1,"Pick".getBytes(StandardCharsets.US_ASCII));
		int sp=TOP-2-26;cpu.a[7]=sp;memory.writeWord(TOP-2,1);
		memory.writeLong(sp,0);memory.writeLong(sp+4,0);memory.writeLong(sp+8,port);memory.writeLong(sp+12,location);memory.writeWord(sp+16,0);memory.writeLong(sp+18,0);memory.writeLong(sp+22,prompt);
		cpu.d[0]=0x0d00;api.handle(cpu,0xa82b,0x1000);
		check((short)memory.readWord(TOP-2)==0&&cpu.a[7]==TOP-2,"PPCBrowser answers noErr: "+(short)memory.readWord(TOP-2));
		check(offered.size()==1&&offered.get(0).contains("HyperCard"),"HyperCard is offered: "+offered);
		String name=new String(memory.readBytes(port+5,memory.readByte(port+4)),StandardCharsets.US_ASCII);
		check(name.equals("HyperCard")&&memory.readLong(port+2+0x26)==0x57494c44,"the port is HyperCard's: "+name);
		check(memory.readWord(location)==1&&new String(memory.readBytes(location+3,memory.readByte(location+2)),StandardCharsets.US_ASCII).equals("HyperZebra"),"the location is this machine");
		PpcBrowser68k.chooser=(p,names)->-1;
		cpu.a[7]=sp;memory.writeWord(TOP-2,1);cpu.d[0]=0x0d00;api.handle(cpu,0xa82b,0x1002);
		check((short)memory.readWord(TOP-2)==-128,"Cancel is userCanceledErr");
	}

	/**
	 * QTAssemble's editing: CopyMovieSelection of a file movie is a movie of the selection over the file's samples; pasted into a
	 * NewMovie at the selection, the pieces go into one track in the order pasted (a paste inserts); AddMovieSelection lays
	 * another movie's track over it; ClearMovieSelection takes time out; a disabled track is left out of a copy. The copy's
	 * samples stay in the source file, which the editing never changes.
	 */
	static void movieEditing(OStack stack,File dir) throws Exception {
		dir.mkdirs();
		File source=movieFile(dir,"Scenes.mov",6),other=movieFile(dir,"Other.mov",3);
		byte[] before=Files.readAllBytes(source.toPath());
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		QuickTime68k qt=api.application().quickTime;
		QuickTime68k.Movie scenes=qt.newMovie(source),sound=qt.newMovie(other);
		check(scenes.duration()==600,"the source lasts 600: "+scenes.duration());
		cpu.a[7]=TOP-4;memory.writeLong(TOP-4,0);cpu.d[0]=0x0187;api.handle(cpu,0xaaaa,0x1000); // NewMovie(0)
		QuickTime68k.Movie dest=qt.movie(memory.readLong(cpu.a[7]));
		check(dest!=null&&dest.edit!=null,"NewMovie");
		int[][] cuts={{100,200},{400,100}};
		for(int[] cut:cuts){
			scenes.selectionTime=cut[0];scenes.selectionDuration=cut[1];
			int copy=qt.copyMovieSelection(scenes.handle,false);QuickTime68k.Movie c=qt.movie(copy);
			check(c!=null&&c.duration()==cut[1],"the copy lasts as long as the selection: "+(c==null?null:c.duration()));
			dest.selectionTime=(int)dest.duration();dest.selectionDuration=0;
			qt.pasteMovieSelection(dest.handle,copy,false);
		}
		check(dest.duration()==300&&dest.edit.tracks.size()==1,"two pieces in one track: "+dest.duration()+" / "+dest.edit.tracks.size());
		List<MovieWriter68k.EditData> edits=dest.edit.tracks.get(0).edits;
		check(edits.size()==2&&edits.get(0).duration==200&&edits.get(0).mediaTime==100&&edits.get(1).duration==100&&edits.get(1).mediaTime==400,"the pieces' edits: "+describe(edits));
		check(dest.selectionTime==200&&dest.selectionDuration==100,"the pasted piece is the selection: "+dest.selectionTime+","+dest.selectionDuration);
		// a paste at the start goes in front
		scenes.selectionTime=0;scenes.selectionDuration=50;int first=qt.copyMovieSelection(scenes.handle,false);
		dest.selectionTime=0;dest.selectionDuration=0;qt.pasteMovieSelection(dest.handle,first,false);
		edits=dest.edit.tracks.get(0).edits;
		check(dest.duration()==350&&edits.get(0).mediaTime==0&&edits.get(0).duration==50&&edits.get(1).mediaTime==100,"a paste at 0 inserts: "+describe(edits));
		// another movie's track laid over it
		sound.selectionTime=0;sound.selectionDuration=300;int over=qt.copyMovieSelection(sound.handle,false);
		dest.selectionTime=0;dest.selectionDuration=0;qt.pasteMovieSelection(dest.handle,over,true);
		check(dest.edit.tracks.size()==2&&dest.duration()==350,"AddMovieSelection adds a track: "+dest.edit.tracks.size()+" / "+dest.duration());
		// clearing takes the time out of every track
		dest.selectionTime=0;dest.selectionDuration=50;qt.clearSelection(dest);
		check(dest.duration()==300&&dest.edit.tracks.get(0).edits.get(0).mediaTime==100,"ClearMovieSelection: "+describe(dest.edit.tracks.get(0).edits));
		// a disabled track stays out of a copy
		cpu.a[7]=TOP-8;memory.writeLong(TOP-8,1);memory.writeLong(TOP-4,scenes.handle);cpu.d[0]=0x0117;api.handle(cpu,0xaaaa,0x1002); // GetMovieIndTrack(scenes, 1)
		int track=memory.readLong(cpu.a[7]);
		cpu.a[7]=TOP-6;memory.writeWord(TOP-6,0);memory.writeLong(TOP-4,track);cpu.d[0]=0x0046;api.handle(cpu,0xaaaa,0x1004); // SetTrackEnabled(track, false)
		scenes.selectionTime=0;scenes.selectionDuration=100;
		QuickTime68k.Movie empty=qt.movie(qt.copyMovieSelection(scenes.handle,false));
		check(empty!=null&&empty.edit.tracks.isEmpty(),"a disabled track is not copied");
		// the result written as a flat movie plays the pieces from the source's samples
		File out=new File(dir,"out.mov");MovieWriter68k.flatten(dest.edit,out);
		QuickTimeFile q=QuickTimeFile.open(out);
		try{check(q.tracks.size()==2&&q.tracks.get(0).edits.size()==2&&q.tracks.get(0).edits.get(0).mediaTime==100,"the written movie has the edits: "+q.tracks.size());
			check(Arrays.equals(q.tracks.get(0).media.readSample(1),sample(1)),"and the source's samples");}
		finally{q.close();}
		check(Arrays.equals(before,Files.readAllBytes(source.toPath())),"the source movie file is unchanged");
	}
	private static String describe(List<MovieWriter68k.EditData> edits){StringBuilder b=new StringBuilder();for(MovieWriter68k.EditData e:edits)b.append("[").append(e.duration).append("@").append(e.mediaTime).append("]");return b.toString();}
	/** A flat movie of {@code frames} 16x16 'raw ' frames of 100 units each (time scale 600), frame i filled with the byte i. */
	private static File movieFile(File dir,String name,int frames) throws Exception {
		File data=new File(dir,name+".data");MovieWriter68k.startData(data);
		MovieWriter68k.MovieData m=new MovieWriter68k.MovieData(null);
		MovieWriter68k.TrackData t=new MovieWriter68k.TrackData(m.nextTrackId++,16<<16,16<<16,0);
		MovieWriter68k.MediaData md=new MovieWriter68k.MediaData(MovieWriter68k.VIDE,600,data);t.media=md;
		byte[] d=new byte[86];put4(d,0,86);put4(d,4,0x72617720);d[15]=1;put4(d,24,0x200);put4(d,28,0x200);d[33]=16;d[35]=16;put4(d,36,0x00480000);put4(d,40,0x00480000);d[49]=1;d[83]=8;d[84]=-1;d[85]=-1;
		int desc=md.describe(d);
		for(int i=0;i<frames;i++){byte[] s=sample(i);long at=MovieWriter68k.append(data,s,0,s.length);md.chunks.add(new MovieWriter68k.Chunk(data,at,s.length,1,100,desc,true));}
		t.edits.add(new MovieWriter68k.EditData(frames*100L,0,0x10000));m.tracks.add(t);
		File out=new File(dir,name);MovieWriter68k.flatten(m,out);data.delete();
		return out;
	}
	private static byte[] sample(int i){byte[] s=new byte[16*16];Arrays.fill(s,(byte)i);return s;}
	private static void put4(byte[] d,int at,int v){d[at]=(byte)(v>>24);d[at+1]=(byte)(v>>16);d[at+2]=(byte)(v>>8);d[at+3]=(byte)v;}

	// ------------------------------------------------------------------ helpers

	/**
	 * IUMagString folds case to the capitals' places, so [ \ ] ^ _ ` sort after Z: HyperHIT Deluxe's relation directory (made on a
	 * Mac, 30-byte NUL-padded keys) holds "orderHeaders" before "Order_Items", and its openCollection walked it for ever when "_"
	 * sorted before the letters. Accents and case still only break ties.
	 */
	static void magStringRomanOrder(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		String[] directory={"!!!!!!!!!!HyperHIT-R!!!!!!!!!!","Help","inventory","orderHeaders","Order_Items"};
		for(int i=0;i+1<directory.length;i++)check(magString(memory,api,cpu,directory[i],directory[i+1],30)<0,"the directory is in order: "+directory[i]+" < "+directory[i+1]);
		check(magString(memory,api,cpu,"Order_Items","inventory",30)>0,"Order_Items after inventory (case does not count)");
		check(magString(memory,api,cpu,"_","Z",1)>0&&magString(memory,api,cpu,"_","z",1)>0&&magString(memory,api,cpu,"[","a",1)>0,"[ and _ after the letters");
		check(magString(memory,api,cpu,"@","A",1)<0&&magString(memory,api,cpu,"9","a",1)<0,"@ and digits before them");
		check(magString(memory,api,cpu,"abc","ABD",3)<0&&magString(memory,api,cpu,"Help","help",4)!=0&&magString(memory,api,cpu,"order","Order",5)!=0,"case breaks ties only");
		check(magString(memory,api,cpu,"Order_Items","Order_Items",30)==0,"equal keys");
	}
	/** IUMagString(aPtr, bPtr, aLen, bLen) through _Pack6 on strings padded with NULs to {@code length} bytes. */
	private static int magString(M68kMemory memory,Mac68kApi api,M68kCpu cpu,String a,String b,int length) throws Exception {
		int pa=memory.allocate(length,2),pb=memory.allocate(length,2);
		memory.load(pa,Arrays.copyOf(a.getBytes(StandardCharsets.US_ASCII),length));memory.load(pb,Arrays.copyOf(b.getBytes(StandardCharsets.US_ASCII),length));
		int sp=TOP-2-14;cpu.a[7]=sp;memory.writeWord(TOP-2,0x7777);
		memory.writeWord(sp,0x000a);memory.writeWord(sp+2,length);memory.writeWord(sp+4,length);memory.writeLong(sp+6,pb);memory.writeLong(sp+10,pa);
		api.handle(cpu,0xa9ed,0x1000);
		check(cpu.a[7]==TOP-2,"IUMagString pops its arguments");
		memory.free(pa);memory.free(pb);
		return (short)memory.readWord(TOP-2);
	}

	/**
	 * GetNextProcess for an external lists HyperCard and the Finder stand-in with small serial numbers as a Mac's (8192 + n): they
	 * were 'WILD'/'Find' as longs and Process Monitor printed 1464421444 over the process names. GetProcessInformation still
	 * names each with its signature, and AESend by that serial reaches HyperCard (above).
	 */
	static void processSerialNumbersAreSmall(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int psn=memory.allocate(8,2),info=memory.allocate(60,2),name=memory.allocate(32,2);memory.writeLong(psn,0);memory.writeLong(psn+4,0);
		List<String> seen=new ArrayList<String>();
		for(int n=0;n<20;n++){
			cpu.a[7]=TOP-8;memory.writeWord(cpu.a[7],0x38);memory.writeLong(cpu.a[7]+2,psn);api.handle(cpu,0xa88f,0x1002); // GetNextProcess
			if((short)memory.readWord(TOP-2)!=0||memory.readLong(psn+4)==0)break;
			int low=memory.readLong(psn+4);
			check(low>0&&low<0x10000,"a small serial number: "+low);
			memory.writeLong(info,60);memory.writeLong(info+4,name);memory.writeLong(info+56,0);
			cpu.a[7]=TOP-12;memory.writeWord(cpu.a[7],0x3a);memory.writeLong(cpu.a[7]+2,info);memory.writeLong(cpu.a[7]+6,psn);api.handle(cpu,0xa88f,0x1004); // GetProcessInformation
			check((short)memory.readWord(TOP-2)==0,"GetProcessInformation of "+low);
			check(memory.readLong(info+12)==low,"the record carries the serial number");
			seen.add(new String(memory.readBytes(name+1,memory.readByte(name)),StandardCharsets.US_ASCII)+"/"+AppleEvents68k.fourcc(memory.readLong(info+20))+"/"+low);
		}
		check(seen.size()>=2&&seen.get(0).equals("HyperCard/WILD/"+Toolbox68k.HYPERCARD_SERIAL)&&seen.contains("Finder/MACS/"+Toolbox68k.FINDER_SERIAL),"HyperCard first, the Finder too: "+seen);
	}

	private static FileManager68k fileManager(M68kMemory memory,File volume) throws Exception {
		FileManager68k fm=new FileManager68k(memory,StackTextEncoding.ROMAN,new ArrayList<File>(Arrays.asList(volume)),new ArrayList<String>(Arrays.asList("Vol")));
		fm.setRequester("AOL");fm.setDefaultDirectory(volume);return fm;
	}
	/** A zeroed 128-byte parameter block whose ioNamePtr is {@code name}. */
	private static int block(M68kMemory memory,String name) throws Exception {
		int pb=memory.allocate(128,2),n=memory.allocate(256,2);memory.fill(pb,128,0);
		byte[] b=name.getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(n,b.length);memory.load(n+1,b);memory.writeLong(pb+18,n);
		return pb;
	}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
