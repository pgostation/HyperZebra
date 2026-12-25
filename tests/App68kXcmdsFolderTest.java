import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What the externals of the XCMDs folder (Oct 19 2026: Apple's Support Tools eXternals 1.2.5, Matthias Kahlert's XTernal
 * Collection 1.3, Matteo Varisco's stacks, Practical XFCNs, xDraw) need from the XCMD layer: StrToNum/StrToLong reading a number
 * as HyperCard does (HC 2.2 and J-2.3 measured), returnValue NIL on entry, a stack that starts without the last call's locals,
 * MBarHeight after hide menuBar, the MultiFinder process list ($17) and TempTopMem without arguments, SysEnvirons agreeing with
 * Gestalt, NewDialog with no items, GetFileInfo of a folder, TESetText keeping a field's style, the null style of TESetStyle at an
 * insertion point, OpenCPicture's version 2 picture, PAT# 128, the startup disk without HyperZebra's own files, HyperCard's
 * window records at their fixed place, text files made by `open file`, and a stack whose few accented bytes are no Shift-JIS.
 * Headless; the externals are assembled here.
 */
public class App68kXcmdsFolderTest {
	private static final int TOP=0x00fff000;
	private static int pc=0x1000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-xcmds-folder").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			strToNum(stack);
			returnValueStartsNil(stack);
			stackStartsClear(stack);
			menuBarHeight(stack);
			processList(stack);
			sysEnvironsAgreesWithGestalt(stack);
			newDialogWithoutItems(stack);
			fileInfoOfAFolder(new File(dir,"vol"));
			textEditStyles(stack);
			staleUserEvents(stack);
			colorPictureRecording(stack);
			hyperCardResources();
			startupDiskWithoutStateFiles();
			windowRecords(stack);
			newTextFile(new File(dir,"text"));
			encodingOfAccentedBytes();
			externalTicks(stack);
		}finally{deleteTree(dir);}
		System.out.println("App68kXcmdsFolderTest passed");
		System.exit(0);
	}

	/** StrToNum (10) and StrToLong (9): the digits mod 2^32, other characters skipped up to the first "."; StrToNum negates on any "-". */
	static void strToNum(OStack stack) throws Exception {
		for(int request:new int[]{10,9}){
			Mini68kAssembler a=new Mini68kAssembler(0);
			a.w(0x206f,0x0004,0x2268,0x0002,0x2151,0x0050); // inArgs[0] = *params[0]
			a.leaPc("pbuf",1);a.w(0x2149,0x0054);         // inArgs[1] = pbuf
			a.w(0x317c,0x0008,0x004c,0x2268,0x0048,0x4e91); // request 8 ZeroToPas
			a.w(0x206f,0x0004);a.leaPc("pbuf",1);a.w(0x2149,0x0050);
			a.w(0x317c,request,0x004c,0x2268,0x0048,0x4e91); // StrToNum / StrToLong
			a.w(0x206f,0x0004,0x2028,0x0070);               // D0 = outArgs[0]
			returnD0(a);
			a.label("pbuf");for(int i=0;i<128;i++)a.w(0);
			byte[] code=a.assemble();
			String name=request==10?"Num":"Long";
			String[][] cases=request==10?
				new String[][]{{"6","6"},{" 6","6"},{"+6","6"},{"-6","-6"},{"6.0","6"},{"32767.5","32767"},{"1,000","1000"},{"6a","6"},{"a6","6"},{"6e0","60"},{"1 2","12"},
					{"- 5","-5"},{"1-2","-12"},{"12-","-12"},{".5","0"},{"true","0"},{"",  "0"},{"4294967302","6"},{"4294967295","-1"}}:
				new String[][]{{"6","6"},{"-5","5"},{"1.5","1"},{"4294967297","1"},{"12a3","123"}};
			for(String[] c:cases){String got=run(stack,"StrTo"+name,code,c[0]);check(c[1].equals(got),"StrTo"+name+"(\""+c[0]+"\") = "+got+", expected "+c[1]);}
		}
	}

	/** HyperCard calls an external with returnValue NIL: Apple's externals dispose a non-NIL one and build their result only when it is NIL. */
	static void returnValueStartsNil(OStack stack) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004,0x2028,0x0042); // D0 = returnValue
		returnD0(a);
		check("0".equals(run(stack,"RetNil",a.assemble())),"returnValue is NIL when the external starts");
	}

	/** The stack below $FFF000 starts zeroed at each call: XTernal Collection's ListSelect reads its itemHit uninitialised. */
	static void stackStartsClear(OStack stack) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x2239,0x00ff,0xe000);              // MOVE.L $FFE000,D1: what the last call left there
		a.w(0x23fc,0x1234,0x5678,0x00ff,0xe000); // MOVE.L #$12345678,$FFE000
		a.w(0x7004,0xa122);                     // MOVEQ #4,D0; _NewHandle: state left behind, the VM is kept
		a.w(0x2001);                            // MOVE.L D1,D0
		returnD0(a);
		byte[] code=a.assemble();
		String first=run(stack,"Stale",code),second=run(stack,"Stale",code);
		check("0".equals(first)&&"0".equals(second),"the kept VM's stack starts clear: "+first+", "+second);
	}

	/** MBarHeight ($BAA) is 0 while the scripts hid the menu bar (MenuBarShowing, MenuBarVisible, MenuBarHeight read it). */
	static void menuBarHeight(OStack stack) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x7000,0x3038,0x0baa); // MOVEQ #0,D0; MOVE.W $BAA,D0
		returnD0(a);
		byte[] code=a.assemble();
		boolean was=TTalk.menuBarShown;
		try{
			TTalk.menuBarShown=false;check("0".equals(run(stack,"MBar",code)),"MBarHeight 0 after hide menuBar");
			TTalk.menuBarShown=true;check(String.valueOf(MacAppHost.MENU_BAR_HEIGHT).equals(run(stack,"MBar",code)),"MBarHeight back after show menuBar");
		}finally{TTalk.menuBarShown=was;}
	}

	/** _OSDispatch $17 (index, info): HyperCard at index 0 (signature +8, partition +30, name +46), procNotFound past the end;
	 *  $16 TempTopMem takes no arguments and answers Gestalt's RAM; $15 TempMaxMem pops its VAR grow. */
	static void processList(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int info=memory.allocate(80,2);
		int sp=TOP-64;memory.writeWord(sp,0x17);memory.writeLong(sp+2,info);memory.writeWord(sp+6,0);memory.writeWord(sp+8,0x7777);cpu.a[7]=sp;call(api,cpu,0xa88f);
		check(cpu.a[7]==sp+8&&memory.readWord(cpu.a[7])==0,"$17 index 0: noErr");
		check(memory.readLong(info+8)==0x57494c44,"$17: HyperCard's signature WILD");
		check(pascalAt(memory,info+46).equals("HyperCard"),"$17: the name: "+pascalAt(memory,info+46));
		check(memory.readLong(info+30)>0,"$17: a partition size");
		memory.writeWord(sp,0x17);memory.writeLong(sp+2,info);memory.writeWord(sp+6,9);memory.writeWord(sp+8,0x7777);cpu.a[7]=sp;call(api,cpu,0xa88f);
		check((short)memory.readWord(cpu.a[7])==-600,"$17 past the end: procNotFound");
		sp=TOP-64;memory.writeWord(sp,0x16);memory.writeLong(sp+2,0x55555555);cpu.a[7]=sp;call(api,cpu,0xa88f);
		check(cpu.a[7]==sp+2,"TempTopMem pops only its selector");
		Integer ram=api.application().gestaltValue(0x72616d20);
		check(ram!=null&&memory.readLong(cpu.a[7])==ram,"TempTopMem = Gestalt 'ram ': "+memory.readLong(cpu.a[7])+" / "+ram);
		int grow=memory.allocate(4,2);sp=TOP-64;memory.writeWord(sp,0x15);memory.writeLong(sp+2,grow);cpu.a[7]=sp;call(api,cpu,0xa88f);
		check(cpu.a[7]==sp+6&&Integer.toUnsignedLong(memory.readLong(cpu.a[7]))<=Integer.toUnsignedLong(ram),"TempMaxMem within the RAM");
	}

	/** SysEnvirons: machineType = Gestalt 'mach' - 2 (Mac IIvx: 46), keyboardType = Gestalt 'kbd ', atDrvrVersNum = Gestalt 'atlk'. */
	static void sysEnvironsAgreesWithGestalt(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int rec=memory.allocate(16,2);cpu.a[0]=rec;cpu.d[0]=2;cpu.a[7]=TOP-4;call(api,cpu,0xa090);
		Toolbox68k tb=api.application();
		check(memory.readWord(rec+2)==tb.gestaltValue(0x6d616368)-2,"machineType = Gestalt 'mach' - 2: "+memory.readWord(rec+2));
		check(memory.readWord(rec+10)==tb.gestaltValue(0x6b626420),"keyboardType = Gestalt 'kbd ': "+memory.readWord(rec+10));
		check(memory.readWord(rec+12)==tb.gestaltValue(0x61746c6b),"atDrvrVersNum = Gestalt 'atlk': "+memory.readWord(rec+12));
	}

	/** NewDialog with a NIL item list is a dialog with no items (Apple's PrintContainer status window), not a NIL dialog. */
	static void newDialogWithoutItems(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int bounds=memory.allocate(8,2);memory.writeWord(bounds,66);memory.writeWord(bounds+2,128);memory.writeWord(bounds+4,188);memory.writeWord(bounds+6,446);
		int title=memory.allocate(2,2);memory.writeWord(title,0);
		int sp=TOP-64;
		memory.writeLong(sp,0);memory.writeLong(sp+4,0);memory.writeWord(sp+8,0);memory.writeLong(sp+10,-1);memory.writeWord(sp+14,1);memory.writeWord(sp+16,0);
		memory.writeLong(sp+18,title);memory.writeLong(sp+22,bounds);memory.writeLong(sp+26,0);memory.writeLong(sp+30,0);
		cpu.a[7]=sp;call(api,cpu,0xa97d);
		int dialog=memory.readLong(cpu.a[7]);
		check(dialog!=0,"NewDialog(…, items NIL) makes a dialog");
		cpu.a[7]=TOP-64;memory.writeLong(cpu.a[7],dialog);call(api,cpu,0xa983); // DisposeDialog
	}

	/** GetFileInfo of a folder is fnfErr, as on HFS (Apple's HFSCopy creates the folders a path needs that way); a file is found. */
	static void fileInfoOfAFolder(File volume) throws Exception {
		new File(volume,"Folder").mkdirs();Files.write(new File(volume,"file").toPath(),new byte[]{1,2,3});
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		FileManager68k fm=new FileManager68k(memory,StackTextEncoding.ROMAN,new ArrayList<File>(Arrays.asList(volume)),new ArrayList<String>(Arrays.asList("Vol")));
		fm.setRequester("XCMDs");fm.setDefaultDirectory(volume);
		for(String[] c:new String[][]{{"Folder","-43"},{"file","0"},{"Vol:Folder:","-43"}}){
			int pb=memory.allocate(108,2),name=memory.allocate(64,2);memory.fill(pb,108,0);pascal(memory,name,c[0]);
			memory.writeLong(pb+18,name);cpu.a[0]=pb;fm.handle(cpu,0xa00c);
			check(String.valueOf((short)memory.readWord(pb+16)).equals(c[1]),"GetFileInfo \""+c[0]+"\" = "+(short)memory.readWord(pb+16)+", expected "+c[1]);
			memory.fill(pb,108,0);memory.writeLong(pb+18,name);memory.writeLong(pb+32,0x54455854);cpu.a[0]=pb;fm.handle(cpu,0xa00d);
			if(c[1].equals("-43"))check((short)memory.readWord(pb+16)==-43,"SetFileInfo of a folder is fnfErr");
		}
	}

	/** A GetFieldTE record keeps its field's style through TESetText (cReadSimpleTextFile); TESetStyle at an insertion point
	 *  styles the next insertion (Claris XTND's import), and a new selection drops it. */
	static void textEditStyles(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		TextEdit68k te=api.application().textEdit;
		List<int[]> runs=new ArrayList<int[]>();runs.add(new int[]{0,16,0,12});
		int h=te.createForStyledField(0,0,100,200,runs,"Palatino text".getBytes(StandardCharsets.US_ASCII));
		te.setText(h,"read from a plain text file".getBytes(StandardCharsets.US_ASCII));
		List<int[]> after=te.styleRunsOf(h);
		check(after!=null&&!after.isEmpty()&&after.get(0)[1]==16&&after.get(0)[3]==12,"TESetText keeps the field's font: "+(after==null?null:Arrays.toString(after.get(0))));
		// null style: TESetStyle(doFont+doSize) with the insertion point at the end, then TEInsert
		te.setSelection(h,27,27,false);
		int style=memory.allocate(12,2);memory.fill(style,12,0);memory.writeWord(style,20);memory.writeWord(style+4,18);
		int sp=TOP-64;memory.writeWord(sp,1);memory.writeLong(sp+2,h);memory.writeByte(sp+6,0);memory.writeLong(sp+8,style);memory.writeWord(sp+12,1|4);cpu.a[7]=sp;call(api,cpu,0xa83d);
		int text=memory.allocate(4,2);memory.load(text,"+add".getBytes(StandardCharsets.US_ASCII));
		sp=TOP-64;memory.writeLong(sp,h);memory.writeLong(sp+4,4);memory.writeLong(sp+8,text);cpu.a[7]=sp;call(api,cpu,0xa9de);
		int[] last=null;for(int[] r:te.styleRunsOf(h))if(r[0]<=27)last=r;
		check(last!=null&&last[0]==27&&last[1]==20&&last[3]==18,"the inserted text takes the null style: "+Arrays.toString(last));
	}

	/** OpenCPicture records an extended version 2 picture even in a classic port (xDraw records in HyperCard's card window);
	 *  OpenPicture there stays version 1. RGBForeColor in a colour port records RGBFgCol into the version 2 picture. */
	static void colorPictureRecording(OStack stack) throws Exception {
		for(int kind=0;kind<3;kind++){ // 0: classic port + OpenCPicture, 1: classic port + OpenPicture, 2: colour port + OpenCPicture
			Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
			int port=memory.allocate(108,4);memory.fill(port,108,0);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],port);call(api,cpu,kind==2?0xaa00:0xa86f); // OpenCPort / OpenPort
			int params=memory.allocate(24,2);memory.fill(params,24,0);memory.writeWord(params+4,20);memory.writeWord(params+6,30);
			memory.writeLong(params+8,0x00480000);memory.writeLong(params+12,0x00480000);memory.writeWord(params+16,-2);
			cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],params);call(api,cpu,kind==1?0xa8f3:0xaa20);
			int pic=memory.readLong(cpu.a[7]);
			int rgb=memory.allocate(6,2);memory.writeWord(rgb,0xffff);memory.writeWord(rgb+2,0);memory.writeWord(rgb+4,0);
			cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],rgb);call(api,cpu,0xaa14); // RGBForeColor (red)
			cpu.a[7]=TOP-4;call(api,cpu,0xa8f4); // ClosePicture
			byte[] data=api.handleContents(pic);
			boolean v2=data.length>=14&&data[10]==0&&data[11]==0x11&&(data[12]&0xff)==0x02&&(data[13]&0xff)==0xff;
			check(v2==(kind!=1),"kind "+kind+": version "+(v2?2:1));
			if(kind==2){boolean rgbOp=false;for(int i=40;i+1<data.length;i+=2)if(data[i]==0&&data[i+1]==0x1a)rgbOp=true;check(rgbOp,"RGBFgCol recorded");
				// that picture drawn in its own frame while another one records (OpenPicture hides the pen) goes in as its opcodes,
				// not as a rendered image (xDraw's savePic: 700 KB a click)
				int frame=memory.allocate(8,2);memory.writeWord(frame,0);memory.writeWord(frame+2,0);memory.writeWord(frame+4,20);memory.writeWord(frame+6,30);
				cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],params);call(api,cpu,0xaa20);int outer=memory.readLong(cpu.a[7]);
				cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],frame);memory.writeLong(cpu.a[7]+4,pic);call(api,cpu,0xa8f6); // DrawPicture
				cpu.a[7]=TOP-4;call(api,cpu,0xa8f4);
				byte[] nested=api.handleContents(outer);boolean image=false,inner=false;
				for(int i=40;i+1<nested.length;i+=2){if(nested[i]==0&&(nested[i+1]&0xff)==0x9a)image=true;if(nested[i]==0&&nested[i+1]==0x1a)inner=true;}
				check(inner&&!image&&nested.length<200,"a picture drawn in its frame while recording goes in as its opcodes: "+nested.length+" bytes");}
		}
	}

	/** Clicks and keys left in an external's kept VM are HyperCard's once it returns (Dartmouth's PictureShow "onRelease"). */
	static void staleUserEvents(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		cpu.d[0]=2;cpu.a[0]=0;cpu.a[7]=TOP-4;call(api,cpu,0xa02f); // PostEvent(mouseUp)
		cpu.d[0]=3;cpu.a[0]=0x61;cpu.a[7]=TOP-4;call(api,cpu,0xa02f); // PostEvent(keyDown 'a')
		api.application().events.discardUserEvents();
		int event=memory.allocate(16,2);
		int sp=TOP-64;memory.writeLong(sp,event);memory.writeWord(sp+4,0xffff);memory.writeWord(sp+6,0);cpu.a[7]=sp;call(api,cpu,0xa970); // GetNextEvent(everyEvent)
		int what=memory.readWord(event);
		check(what!=2&&what!=3,"no stale mouse-up or key-down: "+what);
	}

	/** HyperCard's resources for externals hold PAT# 128 "HyperPats": its 40 paint patterns (xDraw's "pen pattern,128,n"). */
	static void hyperCardResources() throws Exception {
		ResourceFile68k f=HyperCardResources68k.build(StackTextEncoding.ROMAN);
		ResourceFile68k.Resource pats=f.get(ResourceFile68k.fourcc("PAT#"),128);
		check(pats!=null&&"HyperPats".equals(pats.name),"PAT# 128 HyperPats");
		byte[] d=pats.data();check(d.length==2+40*8&&d[1]==40,"40 patterns");
		boolean black=true;for(int i=0;i<8;i++)if(d[2+11*8+i]!=(byte)0xff)black=false; // pattern 12 is black
		check(black,"pattern 12 is black");
	}

	/** HyperZebra's own state at the top of the startup disk (its state folder) is not in the catalog the programs walk. */
	static void startupDiskWithoutStateFiles() throws Exception {
		File boot=FileSystem68k.bootVolumeDirectory();
		check(FileManager68k.hiddenFromCatalog(new File(boot,"CatalogIDs.txt"))&&FileManager68k.hiddenFromCatalog(new File(boot,"Open Stacks")),"HyperZebra's files are hidden");
		check(!FileManager68k.hiddenFromCatalog(new File(boot,"System Folder")),"the System Folder is shown");
		check(!FileManager68k.hiddenFromCatalog(new File(new File(boot,"Elsewhere"),"CatalogIDs.txt")),"only at the top of the disk");
	}

	/** The card window and message box records lie at their fixed addresses in an external's VM (`the id of card window`). */
	static void windowRecords(OStack stack) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x203c);a.l(Xcmd68k.CARD_WINDOW_RECORD); // MOVE.L #record,D0
		returnD0(a);
		check(String.valueOf(Xcmd68k.CARD_WINDOW_RECORD).equals(run(stack,"Win",a.assemble())),"the window records' block is the heap's first");
		check(Xcmd68k.MESSAGE_WINDOW_RECORD>=Xcmd68k.CARD_WINDOW_RECORD+WindowManager68k.WINDOW_SIZE,"the message box record after the card window's");
	}

	/** A file `open file` makes is TEXT/ttxt, as HyperCard makes it (macOS keeps the Finder info with the file). */
	static void newTextFile(File dir) throws Exception {
		dir.mkdirs();File f=new File(dir,"HZtc1");Files.write(f.toPath(),new byte[0]);
		FinderInfo68k.markNewTextFile(f);
		if(ResourceFile68k.nativeForks()){byte[] info=FinderInfo68k.stored(f);check(info!=null&&new String(info,0,8,StandardCharsets.ISO_8859_1).equals("TEXTttxt"),"TEXT/ttxt");}
	}

	/** Undecided text with a Shift-JIS lead byte and no trail byte ("c'é " in Varisco's stacks) is Roman, whatever the fallback. */
	static void encodingOfAccentedBytes() throws Exception {
		List<byte[]> samples=new ArrayList<byte[]>();samples.add(new byte[]{'c','\'',(byte)0x8e,' '});
		check(StackEncodingDetector.detect(null,samples,null,StackTextEncoding.JAPANESE)==StackTextEncoding.ROMAN,"invalid Shift-JIS is not Japanese");
		List<byte[]> kana=new ArrayList<byte[]>();kana.add(new byte[]{(byte)0x83,(byte)0x58,' '});
		check(StackEncodingDetector.validShiftJis(kana),"katakana with an ASCII-letter trail byte is valid Shift-JIS");
	}

	/** An external's TickCount counts from `the ticks`' origin (LastBoot + the ticks div 60 = the seconds). */
	static void externalTicks(OStack stack) throws Exception {
		Object[] v=vm(stack);Mac68kApi api=(Mac68kApi)v[1];
		long diff=Math.abs(api.application().tickCount()-TUtil.currentTicks());
		check(diff<=2,"TickCount = the ticks: "+diff);
	}

	// ------------------------------------------------------------------ helpers

	private static Object[] vm(OStack stack) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox is set up
		return new Object[]{memory,api,cpu};
	}
	private static void call(Mac68kApi api,M68kCpu cpu,int trap) throws Exception {pc+=2;api.handle(cpu,trap,pc);}
	private static void returnD0(Mini68kAssembler a){
		a.w(0x206f,0x0004);
		a.w(0x2140,0x0050);
		a.leaPc("buf",1);a.w(0x2149,0x0054);
		a.w(0x317c,0x000e,0x004c);         // request 14 NumToStr
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);
		a.leaPc("buf",1);a.w(0x2149,0x0050);
		a.w(0x317c,0x0007,0x004c);         // request 7 PasToZero
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);a.w(0x2168,0x0070,0x0042); // returnValue = outArgs[0]
		a.w(0x4e75);
		a.label("buf");for(int i=0;i<128;i++)a.w(0);
	}
	private static String run(OStack stack,String name,byte[] code,String... params) throws Exception {
		File f=new File(stack.file.getParentFile(),"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),code);
		return Xcmd68k.execute(f,params,StackTextEncoding.ROMAN,stack);
	}
	private static void pascal(M68kMemory memory,int at,String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(at,b.length);memory.load(at+1,b);}
	private static String pascalAt(M68kMemory memory,int at) throws Exception {int n=memory.readByte(at);byte[] b=new byte[n];for(int i=0;i<n;i++)b[i]=(byte)memory.readByte(at+1+i);return new String(b,StandardCharsets.ISO_8859_1);}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
