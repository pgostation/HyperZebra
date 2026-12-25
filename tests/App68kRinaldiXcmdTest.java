import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/**
 * What Frédéric Rinaldi's externals (XCMDs_Rinaldi, checked Oct 18 2026) need from the XCMD layer: StrToBool fails for a string that
 * is no boolean (HC J-2.3 measured: the externals tell an optional boolean from a file name, an interval or a style by it), a
 * parameter or result longer than 64K, return and lineFeed reaching the external as the bytes 13 and 10 and coming back unchanged
 * (HC J-2.3: RestoreCtrlChars keeps an LF), nsvErr for an unknown volume, PBDelete of an empty folder, a rename whose new name is a
 * pathname or differs only in case, dirNFErr for a file in a missing folder, a backslash in a name, HyperCard in GetNextProcess,
 * ResErr kept by SetResLoad, TEReplaceStyle on the matching runs of a long styled record, and the Script Manager's dates (no
 * 2/30, a time after a comma, proleptic Gregorian) and sort order (é with e), PointToStr's Point by address, QDColors, and no
 * code fragments for an external. Headless; the externals are assembled here.
 */
public class App68kRinaldiXcmdTest {
	private static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-rinaldi").toFile().getCanonicalFile();
		try{
			OStack stack=stackIn(new File(dir,"S"),"S");
			strToBool(stack);
			longParameterAndResult(stack);
			lineBreaksPassThrough(stack);
			fileManager(new File(dir,"vol"));
			nextProcessIsHyperCard(stack);
			setResLoadKeepsResErr(stack);
			replaceStyle(stack);
			scriptManager();
			pointToStr(stack);
			externalEnvironment(stack);
		}finally{deleteTree(dir);}
		System.out.println("App68kRinaldiXcmdTest passed");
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

	/** StrToBool (request 11) answers xresFail for anything but true/false in any case (trailing spaces allowed): the external returns result*10+value. */
	static void strToBool(OStack stack) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004,0x2268,0x0002,0x2151,0x0050); // A0 = paramPtr; inArgs[0] = *params[0]
		a.leaPc("pbuf",1);a.w(0x2149,0x0054);         // inArgs[1] = pbuf
		a.w(0x317c,0x0008,0x004c,0x2268,0x0048,0x4e91); // request 8 ZeroToPas
		a.w(0x206f,0x0004);a.leaPc("pbuf",1);a.w(0x2149,0x0050); // inArgs[0] = pbuf
		a.w(0x317c,0x000b,0x004c,0x2268,0x0048,0x4e91); // request 11 StrToBool
		a.w(0x206f,0x0004,0x7000,0x3028,0x004e);         // D0 = result
		a.w(0xc0fc,0x000a,0xd0a8,0x0070);               // D0 = result*10 + outArgs[0]
		returnD0(a);
		a.label("pbuf");for(int i=0;i<128;i++)a.w(0);
		byte[] code=a.assemble();
		String[][] cases={{"true","1"},{"TRUE","1"},{"fAlSe","0"},{"true ","1"},{"maybe","10"},{" true","10"},{"1","10"},{"","10"}};
		for(String[] c:cases)check(c[1].equals(run(stack,"BoolOf",code,c[0])),"StrToBool(\""+c[0]+"\") -> "+run(stack,"BoolOf",code,c[0])+", expected "+c[1]);
	}

	/** A 70000-character parameter reaches the external whole (StringLength) and a result that long comes back (HandToHand of it). */
	static void longParameterAndResult(OStack stack) throws Exception {
		char[] x=new char[70000];Arrays.fill(x,'x');String big=new String(x);
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004,0x2268,0x0002,0x2151,0x0050); // inArgs[0] = *params[0]
		a.w(0x317c,0x0003,0x004c,0x2268,0x0048,0x4e91); // request 3 StringLength
		a.w(0x206f,0x0004,0x2028,0x0070);               // D0 = outArgs[0]
		returnD0(a);
		check("70000".equals(run(stack,"LenOf",a.assemble(),big)),"a 70000-char parameter");
		check(big.equals(run(stack,"Echo",echo(),big)),"a 70000-char result");
	}

	/** return ('\n' in HyperTalk) is byte 13 to the external and lineFeed ('\r') byte 10; both come back as they were, CR LF stays two. */
	static void lineBreaksPassThrough(OStack stack) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004,0x2268,0x0002,0x2251);        // A1 = *params[0]
		a.w(0x7000,0x1029,0x0001);                      // D0 = the second byte
		returnD0(a);
		byte[] second=a.assemble();
		check("10".equals(run(stack,"Byte2",second,"a\rb")),"lineFeed is byte 10: "+run(stack,"Byte2",second,"a\rb"));
		check("13".equals(run(stack,"Byte2",second,"a\nb")),"return is byte 13: "+run(stack,"Byte2",second,"a\nb"));
		String mixed="a\rb\nc\n\rd\r\ne";
		check(mixed.equals(run(stack,"Echo",echo(),mixed)),"line breaks come back unchanged: "+run(stack,"Echo",echo(),mixed).replace("\r","<LF>").replace("\n","<CR>"));
	}

	/** File Manager result codes the externals report: an unknown volume, folders, renames, a missing folder, a backslash name. */
	static void fileManager(File volume) throws Exception {
		volume.mkdirs();new File(volume,"Empty").mkdirs();new File(volume,"Full").mkdirs();
		Files.write(new File(volume,"Full/x.txt").toPath(),"x".getBytes(StandardCharsets.US_ASCII));
		Files.write(new File(volume,"a.txt").toPath(),"a".getBytes(StandardCharsets.US_ASCII));
		Files.write(new File(volume,"Flower.pic").toPath(),"p".getBytes(StandardCharsets.US_ASCII));
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		FileManager68k fm=new FileManager68k(memory,StackTextEncoding.ROMAN,new ArrayList<File>(Arrays.asList(volume)),new ArrayList<String>(Arrays.asList("Vol")));
		fm.setRequester("Rinaldi");fm.setDefaultDirectory(volume);
		check(call(memory,cpu,fm,0xa20c,"NoSuchVol:x.txt",null)==-35,"an unknown volume is nsvErr (was permErr)");
		check(call(memory,cpu,fm,0xa009,"Vol:Empty",null)==0&&!new File(volume,"Empty").exists(),"PBDelete removes an empty folder");
		check(call(memory,cpu,fm,0xa009,"Vol:Full",null)==-47&&new File(volume,"Full/x.txt").exists(),"a folder with items is fBsyErr");
		check(call(memory,cpu,fm,0xa20b,"Vol:a.txt","Vol:b.txt")==0&&new File(volume,"b.txt").exists(),"a rename to a full pathname takes its last component");
		check(call(memory,cpu,fm,0xa20b,"Vol:b.txt",":c.txt")==0&&new File(volume,"c.txt").exists(),"a rename to a partial pathname");
		check(call(memory,cpu,fm,0xa20b,"Vol:Flower.pic","flower.pic")==0&&Arrays.asList(volume.list()).contains("flower.pic"),"a rename that changes only the case");
		check(call(memory,cpu,fm,0xa208,"Vol:Missing:new.txt",null)==-120,"a file in a missing folder is dirNFErr");
		if(File.separatorChar=='/'){
			Files.write(new File(volume,"back\\slash.txt").toPath(),"b".getBytes(StandardCharsets.US_ASCII));
			check(call(memory,cpu,fm,0xa20c,"Vol:back\\slash.txt",null)==0,"a backslash is a name character on this host");
		}
	}
	private static int call(M68kMemory memory,M68kCpu cpu,FileManager68k fm,int trap,String name,String newName) throws Exception {
		int pb=memory.allocate(128,2),n=memory.allocate(256,2),nn=memory.allocate(256,2);memory.fill(pb,128,0);
		pascal(memory,n,name);memory.writeLong(pb+18,n);
		if(newName!=null){pascal(memory,nn,newName);memory.writeLong(pb+28,nn);}
		cpu.a[0]=pb;fm.handle(cpu,trap);
		return (short)memory.readWord(pb+16);
	}

	/** An external runs in HyperCard's process: GetNextProcess starts with it, as GetCurrentProcess names it. */
	static void nextProcessIsHyperCard(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int psn=memory.allocate(8,2),current=memory.allocate(8,2);memory.writeLong(psn,0);memory.writeLong(psn+4,0);
		cpu.a[7]=TOP-8;memory.writeWord(cpu.a[7],0x38);memory.writeLong(cpu.a[7]+2,psn);api.handle(cpu,0xa88f,0x1002); // GetNextProcess
		check((short)memory.readWord(TOP-2)==0&&memory.readLong(psn+4)==Toolbox68k.HYPERCARD_SERIAL,"GetNextProcess lists HyperCard first: "+Integer.toHexString(memory.readLong(psn+4)));
		cpu.a[7]=TOP-8;memory.writeWord(cpu.a[7],0x37);memory.writeLong(cpu.a[7]+2,current);api.handle(cpu,0xa88f,0x1004); // GetCurrentProcess
		check(memory.readLong(current+4)==Toolbox68k.HYPERCARD_SERIAL,"GetCurrentProcess is HyperCard");
	}

	/** SetResLoad (and SetResPurge) leave ResErr as it was: FullResList reads the OpenRFPerm error after SetResLoad(true). */
	static void setResLoadKeepsResErr(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		memory.writeWord(0xa60,-39);
		cpu.a[7]=TOP-2;memory.writeWord(cpu.a[7],0x0100);api.handle(cpu,0xa99b,0x1006); // SetResLoad(true)
		check((short)memory.readWord(0xa60)==-39,"SetResLoad keeps ResErr: "+(short)memory.readWord(0xa60));
		cpu.a[7]=TOP-2;memory.writeWord(cpu.a[7],0x0100);api.handle(cpu,0xa993,0x1008); // SetResPurge(true)
		check((short)memory.readWord(0xa60)==-39,"SetResPurge keeps ResErr");
	}

	/**
	 * A styled record longer than 63 lines keeps its runs (its record grew under setText and the runs went to the old place), and
	 * TEReplaceStyle changes only the runs whose face is exactly the old one (ReplaceAttributes "bold" to "italic" leaves
	 * bold+underline), other runs and attributes untouched.
	 */
	static void replaceStyle(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		TextEdit68k te=api.application().textEdit;
		StringBuilder sb=new StringBuilder();for(int i=0;i<80;i++)sb.append("line ").append(i).append('\r');
		byte[] text=sb.toString().getBytes(StandardCharsets.ISO_8859_1);
		List<int[]> runs=new ArrayList<int[]>();
		runs.add(new int[]{0,3,0,12});runs.add(new int[]{500,3,1,12});runs.add(new int[]{520,20,0,18});runs.add(new int[]{540,3,5,12});runs.add(new int[]{560,3,0,12});
		int h=te.createForStyledField(10,10,100,300,runs,text);
		List<int[]> back=te.styleRunsOf(h);
		check(back!=null&&back.size()==runs.size(),"the runs of a long field: "+(back==null?null:back.size()));
		cpu.a[7]=TOP-12;memory.writeLong(cpu.a[7],h);memory.writeLong(cpu.a[7]+4,text.length);memory.writeLong(cpu.a[7]+8,0);api.handle(cpu,0xa9d1,0x100a); // TESetSelect(0, length)
		int oldStyle=memory.allocate(12,2),newStyle=memory.allocate(12,2);memory.fill(oldStyle,12,0);memory.fill(newStyle,12,0);
		memory.writeByte(oldStyle+2,1);memory.writeByte(newStyle+2,2); // bold -> italic
		cpu.a[7]=TOP-18;memory.writeWord(cpu.a[7],2);memory.writeLong(cpu.a[7]+2,h);memory.writeWord(cpu.a[7]+6,0);memory.writeLong(cpu.a[7]+8,newStyle);memory.writeLong(cpu.a[7]+12,oldStyle);memory.writeWord(cpu.a[7]+16,2);
		api.handle(cpu,0xa83d,0x100c); // TEReplaceStyle(doFace, bold, italic, false, h)
		back=te.styleRunsOf(h);
		check(back!=null&&back.size()==runs.size(),"still five runs: "+(back==null?null:back.size()));
		check(Arrays.equals(back.get(1),new int[]{500,3,2,12}),"the bold run is italic: "+Arrays.toString(back.get(1)));
		check(Arrays.equals(back.get(2),new int[]{520,20,0,18}),"the other font and size stay: "+Arrays.toString(back.get(2)));
		check(Arrays.equals(back.get(3),new int[]{540,3,5,12}),"bold+underline is not bold: "+Arrays.toString(back.get(3)));
		check(Arrays.equals(back.get(0),runs.get(0))&&Arrays.equals(back.get(4),runs.get(4)),"plain runs stay");
		setStyleWholeField(memory,api,cpu,te);
	}

	/**
	 * HyperCard J-2.3 restyles its field record with selStart 0 / selEnd 32767 written into the record (TESetStyle doAll): only the
	 * text's runs change, and style elements with the same attributes are shared. Every offset past the end used to add an element;
	 * nStyles wrapped and HyperCard stopped with "エラーが起きました" (the probe stack's full run, Oct 23 2026).
	 */
	static void setStyleWholeField(M68kMemory memory,Mac68kApi api,M68kCpu cpu,TextEdit68k te) throws Exception {
		List<int[]> runs=new ArrayList<int[]>();runs.add(new int[]{0,22,0,10});runs.add(new int[]{1,3,0,10});
		int h=te.createForStyledField(10,10,100,300,runs,"ab".getBytes(StandardCharsets.ISO_8859_1));
		int style=memory.allocate(12,2);memory.fill(style,12,0);memory.writeWord(style,16384);memory.writeWord(style+4,12);
		for(int i=0;i<3;i++){
			int rec=memory.readLong(h);memory.writeWord(rec+32,0);memory.writeWord(rec+34,32767);
			cpu.a[7]=TOP-14;memory.writeWord(cpu.a[7],1);memory.writeLong(cpu.a[7]+2,h);memory.writeWord(cpu.a[7]+6,0);memory.writeLong(cpu.a[7]+8,style);memory.writeWord(cpu.a[7]+12,15);
			api.handle(cpu,0xa83d,0x100e); // TESetStyle(doAll, Osaka 12, false, h)
		}
		List<int[]> back=te.styleRunsOf(h);
		check(back!=null&&back.size()==1&&Arrays.equals(back.get(0),new int[]{0,16384,0,12}),"one Osaka 12 run: "+(back==null?null:back.size()));
		int rec=memory.readLong(h),st=memory.readLong(memory.readLong(rec+74));
		check(memory.readWord(st+2)<=3,"the style table stays small: "+memory.readWord(st+2));
	}

	/** StringToDate rejects days the month lacks, StringToTime reads the time left after a date and a comma, long dates are
	 *  proleptic Gregorian, and IUMagString sorts é with e. */
	static void scriptManager() throws Exception {
		check(Toolbox68k.parseDate("2/30/2000")==null&&Toolbox68k.parseDate("2/29/1999")==null&&Toolbox68k.parseDate("4/31/1999")==null,"impossible dates");
		check(Toolbox68k.parseDate("2/29/2000")!=null&&Toolbox68k.parseDate("12/31/1999")!=null,"real dates");
		int[] t=Toolbox68k.parseTime(",12:30:45 PM");
		check(t!=null&&t[1]==12&&t[2]==30&&t[3]==45,"a time after a comma: "+Arrays.toString(t));
		Calendar a=Toolbox68k.macCalendar(),b=Toolbox68k.macCalendar();a.clear();b.clear();a.set(1000,0,1);b.set(1001,0,1);
		check((b.getTimeInMillis()-a.getTimeInMillis())/86400000L==365,"the year 1000 has 365 days");
		a.clear();b.clear();a.set(1582,9,4);b.set(1582,9,15);
		check((b.getTimeInMillis()-a.getTimeInMillis())/86400000L==11,"no Julian gap in 1582");
		check(Toolbox68k.macTextOrder("éa","eb")<0&&Toolbox68k.macTextOrder("ea","éa")<0&&Toolbox68k.macTextOrder("ea","Ea")<0&&Toolbox68k.macTextOrder("eb","Ea")>0,
			"é sorts with e, then plain before accented, then lower case first");
	}

	/** PointToStr (request 43) takes the Point's address in inArgs[0], as RectToStr does (Textoid's globalLoc came out as an address). */
	static void pointToStr(OStack stack) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004);a.leaPc("pt",1);a.w(0x2149,0x0050);     // inArgs[0] = &pt
		a.leaPc("pstr",1);a.w(0x2149,0x0054);                       // inArgs[1] = pstr
		a.w(0x317c,0x002b,0x004c,0x2268,0x0048,0x4e91);             // request 43 PointToStr
		a.w(0x206f,0x0004);a.leaPc("pstr",1);a.w(0x2149,0x0050);   // inArgs[0] = pstr
		a.w(0x317c,0x0007,0x004c,0x2268,0x0048,0x4e91);             // request 7 PasToZero
		a.w(0x206f,0x0004,0x2168,0x0070,0x0042,0x4e75);             // returnValue = outArgs[0]
		a.label("pt");a.w(120,-35&0xffff);                          // v 120, h -35
		a.label("pstr");for(int i=0;i<128;i++)a.w(0);
		String text=run(stack,"PtStr",a.assemble());
		check("-35,120".equals(text),"PointToStr gives h,v of the point: "+text);
	}

	/** What an external finds around it: QDColors ($8B0) points at the eight QuickDraw colours (Rinaldi's -oid windows look colour
	 *  names up there), and the Code Fragment Manager has no libraries for it (FullNavigation died of a Java exception). */
	static void externalEnvironment(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int colors=memory.readLong(0x8b0);
		check(colors!=0&&colors!=0xffffffff,"QDColors is set");
		check(memory.readWord(colors+6*8+2)==0&&memory.readWord(colors+6*8+4)==0&&memory.readWord(colors+6*8+6)==0xd400,"QDColors entry 6 is blue");
		check(memory.readWord(colors+1*8+2)==0xfc00&&memory.readWord(colors+7*8+2)==0xffff,"yellow and white");
		int name=memory.allocate(32,2);pascal(memory,name,"NavigationLib");int conn=memory.allocate(4,2),main=memory.allocate(4,2),err=memory.allocate(256,2);
		cpu.a[7]=TOP-2-24-2;int sp=cpu.a[7];memory.writeWord(sp,1); // GetSharedLibrary(libName, archType, loadFlags, &connID, &mainAddr, errMessage)
		memory.writeLong(sp+2,err);memory.writeLong(sp+6,main);memory.writeLong(sp+10,conn);memory.writeLong(sp+14,1);memory.writeLong(sp+18,0x70777063);memory.writeLong(sp+22,name);
		api.handle(cpu,0xaa5a,0x100e);
		check(cpu.a[7]==TOP-2&&(short)memory.readWord(TOP-2)==-2804,"GetSharedLibrary in an external: cfragNoLibraryErr ("+(short)memory.readWord(TOP-2)+")");
	}

	// ------------------------------------------------------------------ helpers

	/** HandToHand(params[0]) becomes the return value. */
	private static byte[] echo(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004,0x2068,0x0002,0xa9e1);        // A0 = params[0]; _HandToHand
		a.w(0x226f,0x0004,0x2348,0x0042,0x4e75);        // returnValue = the copy; RTS
		return a.assemble();
	}
	/** Puts D0 as a decimal string into the external's return value (NumToStr, then PasToZero) and returns. */
	private static void returnD0(Mini68kAssembler a){
		a.w(0x206f,0x0004);                // MOVEA.L 4(SP),A0: paramPtr
		a.w(0x2140,0x0050);                // MOVE.L D0,inArgs[0](A0)
		a.leaPc("buf",1);a.w(0x2149,0x0054); // inArgs[1] = buf
		a.w(0x317c,0x000e,0x004c);         // request 14 NumToStr
		a.w(0x2268,0x0048,0x4e91);         // JSR (entryPoint)
		a.w(0x206f,0x0004);
		a.leaPc("buf",1);a.w(0x2149,0x0050); // inArgs[0] = buf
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
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
