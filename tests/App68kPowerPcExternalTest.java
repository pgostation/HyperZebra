import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * A 'safe fat' external whose 68K half only reports that it needs a Power Macintosh (PgColorX 1.22, ColorRPGdemo3 - its
 * openStack answered "68K is unsupported"): the external's VM gives it Mixed Mode and its PowerPC code runs. A fat external
 * whose 68K routine does its work runs its PowerPC code too (faster through the JIT), its 68K routine when the fragment cannot
 * be prepared. tests/data/ppc/PgColorX-1.22.xcmd is the XCMD resource (by its author).
 * HyperCard 2.3's native externals - 'xcmd'/'xfcn' resources with PowerPC code only (URLAccess 1.3: "Unimplemented XCMD/XFCN") -
 * run the same way; a hand-made one ({@link #nativeExternal}) calls Gestalt and HyperCard's callbacks from PowerPC code.
 * Not headless: the HyperTalk call needs a PCARD (no window is shown).
 */
public class App68kPowerPcExternalTest {
	private static byte[] code;
	public static void main(String[] args) throws Exception {
		code=Files.readAllBytes(new File("tests/data/ppc/PgColorX-1.22.xcmd").toPath());
		check(PpcRuntime.powerPcOnlyFat(code),"PgColorX's 68K routine is a stub");
		byte[] trapping=code.clone();trapping[0xb0]=(byte)0xa9;trapping[0xb1]=(byte)0xff; // a trap in the 68K routine: it does work
		check(!PpcRuntime.powerPcOnlyFat(trapping)&&PpcRuntime.powerPcFat(trapping),"a 68K routine that calls the Toolbox does its work: a fat external");
		byte[] noPef=code.clone();noPef[0x120]=0; // no PowerPC fragment
		check(!PpcRuntime.powerPcOnlyFat(noPef),"no PowerPC code: not PowerPC-only");
		check(!PpcRuntime.powerPcOnlyFat(new byte[]{0x4e,0x75}),"plain 68K code");

		File dir=Files.createTempDirectory("hz-ppc-external").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			File f=new File(dir,"S/XCMD_68k_15726_PgColorX.data");Files.write(f.toPath(),code);
			String killed=Xcmd68k.execute(f,new String[]{"Kill"},StackTextEncoding.JAPANESE,stack);
			check(killed==null||killed.isEmpty(),"PgColorX \"Kill\" answers nothing (was \"68K is unsupported\"): "+killed);
			String unknown=Xcmd68k.execute(f,new String[]{"NoSuchCommand"},StackTextEncoding.JAPANESE,stack);
			check("Error:This command is not exist".equals(unknown),"the PowerPC code's own error: "+unknown);
			fatExternals(dir,stack);
			nativeExternals(dir);
		}finally{deleteTree(dir);}
		System.out.println("App68kPowerPcExternalTest passed");
		System.exit(0);
	}

	/**
	 * A fat external whose 68K routine does its work (it calls the Toolbox): its PowerPC code runs, as on a Power Macintosh and
	 * faster through the JIT; when the fragment cannot be prepared (a library it imports is not installed) the 68K routine runs.
	 */
	static void fatExternals(File dir,OStack stack) throws Exception {
		byte[] fat=fatExternal(nativeExternal("InterfaceLib"));
		check(PpcRuntime.powerPcFat(fat)&&!PpcRuntime.powerPcOnlyFat(fat),"a fat external with a working 68K routine");
		check(PpcRuntime.powerPcFat(code),"PgColorX 1.22 is fat too");
		File f=new File(dir,"S/XCMD_68k_1848_FatProbe.data");Files.write(f.toPath(),fat);
		String result=Xcmd68k.execute(f,new String[]{"a"},StackTextEncoding.ROMAN,stack);
		check("12338".equals(result),"the fat external's PowerPC code runs (the 68K routine answers nothing): "+result);
		File lacking=new File(dir,"S/XCMD_68k_1849_FatLacking.data");Files.write(lacking.toPath(),fatExternal(nativeExternal("NoSuchLib")));
		result=Xcmd68k.execute(lacking,new String[]{"a"},StackTextEncoding.ROMAN,stack);
		check(result==null||result.isEmpty(),"without its library the fat external's 68K routine runs: "+result);
	}
	/**
	 * A routine descriptor with a 68K record (pascal main(XCmdPtr): calls TickCount, leaves returnValue nil) and a PowerPC
	 * record for {@code pef}, both relative to the descriptor at the resource's start.
	 */
	static byte[] fatExternal(byte[] pef){
		short[] routine68k={0x42a7,(short)0xa975,0x588f,0x205f,0x588f,0x4ed0}; // CLR.L -(SP); _TickCount; ADDQ.L #4,SP; MOVEA.L (SP)+,A0; ADDQ.L #4,SP; JMP (A0)
		int at68k=12+2*20,atPef=(at68k+2*routine68k.length+15)&~15;
		byte[] out=new byte[atPef+pef.length];
		out[0]=(byte)0xaa;out[1]=(byte)0xfe;out[2]=7;out[11]=1; // two routines
		for(int i=0;i<2;i++){int r=12+20*i;out[r+3]=(byte)0xc0;out[r+5]=(byte)i;out[r+7]=(byte)(i==0?0x01:0x07);put(out,r+8,i==0?at68k:atPef);}
		for(int i=0;i<routine68k.length;i++){out[at68k+2*i]=(byte)(routine68k[i]>>>8);out[at68k+2*i+1]=(byte)routine68k[i];}
		System.arraycopy(pef,0,out,atPef,pef.length);
		return out;
	}

	/** HyperCard 2.3's 'xcmd': a routine descriptor with one PowerPC record and the fragment, or (as some tools left it) the bare fragment. */
	static void nativeExternals(File dir) throws Exception {
		byte[] pef=nativeExternal("InterfaceLib");
		byte[] resource=PpcRuntime.withRoutineDescriptor(pef);
		check(resource.length==32+pef.length&&(resource[0]&0xff)==0xaa&&(resource[1]&0xff)==0xfe&&resource[31]==0&&resource[32]=='J',"the descriptor in front of the fragment");
		check(PpcRuntime.powerPcOnlyFat(resource),"a descriptor with only a PowerPC routine is PowerPC-only");
		check(PpcRuntime.withRoutineDescriptor(resource)==resource,"code with a descriptor stays as it is");

		OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"N"),"N");
		// (a file each: a VM called again soon is kept, with its code, for the same file)
		Rsrc.xcmdClass x=external(dir,"1844","NativeProbe",resource),bare=external(dir,"1845","BareProbe",pef),bad=external(dir,"1846","BadProbe",new byte[]{0x4e,0x75,0,0}),
			lacking=external(dir,"1847","LackingProbe",nativeExternal("NoSuchLib"));
		// the PowerPC code gets the XCmdBlock (2 parameters), sees Mac OS 9.2.2 (a Power Macintosh: URLAccess wants 8.6) and its
		// LongToStr/PasToZero callbacks through CallUniversalProc build the result
		String result=Xcmd68k.execute(new File(dir,"N/"+x.filename),new String[]{"a","b"},StackTextEncoding.ROMAN,stack,x);
		check("22338".equals(result),"the native external's result: "+result);
		result=Xcmd68k.execute(new File(dir,"N/"+bare.filename),new String[]{"a"},StackTextEncoding.ROMAN,stack,bare);
		check("12338".equals(result),"a bare fragment runs too: "+result);

		// from HyperTalk: the stack's PowerPC-only external takes the message (was "Unimplemented XCMD/XFCN")
		stack.rsrc.addXcmd(x);stack.rsrc.addXcmd(bad);stack.rsrc.addXcmd(lacking);
		check(TXcmd.has68kExternal(stack,"nativeprobe","command"),"the stack's own xcmd is in the message path");
		PCARD saved=PCARD.pc;
		try{
			PCARD.pc=new PCARD();HZ.setStack(stack);
			Result r=TXcmd.CallExternalCommand("NativeProbe",new String[]{"x","y","z"},null,memory(),false,new Result());
			check(r.ret==0&&"32338".equals(r.theResult),"NativeProbe called from HyperTalk: "+r.ret+" "+r.theResult);
			// a PowerPC external that is neither: refused by name, not run as 68K code
			try{TXcmd.CallExternalCommand("BadProbe",new String[0],null,memory(),false,new Result());check(false,"an unknown PowerPC external runs");}
			catch(xTalkException e){check(e.getMessage().contains("PowerPC external BadProbe"),"the error names it: "+e.getMessage());}
			// one whose library is not there is not prepared, as the CFM refuses it: the error names the library (was an empty result)
			try{TXcmd.CallExternalCommand("LackingProbe",new String[0],null,memory(),false,new Result());check(false,"an external without its library runs");}
			catch(xTalkException e){check(e.getMessage().startsWith("LackingProbe")&&e.getMessage().contains("\"NoSuchLib\""),"the error names the library: "+e.getMessage());}
		}finally{PCARD.pc=saved;}
	}

	/** An xcmd of the stack in dir/N, written there. */
	private static Rsrc.xcmdClass external(File dir,String id,String name,byte[] code) throws Exception {
		Rsrc.xcmdClass x=new Rsrc.xcmdClass(id,"command",name,"xcmd_ppc_"+id+"_"+name+".data","ppc",Integer.toString(code.length));
		Files.write(new File(dir,"N/"+x.filename).toPath(),code);
		return x;
	}
	private static MemoryData memory(){
		MemoryData m=new MemoryData();m.treeset=new java.util.TreeSet<String>();m.nameList=new java.util.ArrayList<String>();m.valueList=new java.util.ArrayList<String>();
		return m;
	}

	// ------------------------------------------------------------------ a native external, built here

	static void put(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
	static int d(int op,int rt,int ra,int imm){return op<<26|rt<<21|ra<<16|(imm&0xffff);}
	/** Calls the import whose TVector pointer is at {@code slot}(r2) (the caller's TOC saved at 20(r1)). */
	private static int[] callImport(int slot){return new int[]{d(32,12,2,slot),d(36,2,1,20),d(32,0,12,0),d(32,2,12,4),0x7c0903a6,0x4e800421,d(32,2,1,20)};}
	/** A HyperCard callback: paramPtr^.request := request; CallUniversalProc(paramPtr^.entryPoint, 0) (HyperXLib's glue). */
	private static int[] callback(int request){
		int[] set={d(14,0,0,request),d(44,0,31,76),d(32,3,31,72),d(14,4,0,0)};
		int[] call=callImport(12);int[] out=new int[set.length+call.length];System.arraycopy(set,0,out,0,set.length);System.arraycopy(call,0,out,set.length,call.length);return out;
	}
	/**
	 * pascal void main(XCmdPtr paramPtr): Gestalt('sysv') + paramCount*10000 goes through LongToStr (request 13) into a Str255 and
	 * PasToZero (7) into the Handle returned. PEF with the imports Gestalt and CallUniversalProc from {@code library} (InterfaceLib).
	 */
	static byte[] nativeExternal(String library){
		final int TV_MAIN=0,IMPORTS=8,DATA_SIZE=16;
		java.util.List<Integer> c=new java.util.ArrayList<Integer>();
		for(int i:new int[]{0x7c0802a6,d(36,0,1,8),d(37,1,1,-400),d(47,29,1,388),0x7c7f1b78, // mflr; stw r0,8(r1); stwu r1,-400(r1); stmw r29,388(r1); mr r31,r3
			d(15,3,0,0x7379),d(24,3,3,0x7376),d(14,4,1,56)})c.add(i);                         // r3 = 'sysv'; r4 = &response
		for(int i:callImport(IMPORTS))c.add(i);                                                 // Gestalt
		for(int i:new int[]{d(32,30,1,56),d(40,29,31,0),d(7,29,29,10000),0x7c000214|30<<21|30<<16|29<<11, // r30 = sysv + paramCount*10000
			d(36,30,31,80),d(14,4,1,64),d(36,4,31,84)})c.add(i);                               // inArgs[0] = r30, inArgs[1] = str
		for(int i:callback(13))c.add(i);                                                        // LongToStr
		for(int i:new int[]{d(14,4,1,64),d(36,4,31,80)})c.add(i);                               // inArgs[0] = str
		for(int i:callback(7))c.add(i);                                                         // PasToZero
		for(int i:new int[]{d(32,4,31,112),d(36,4,31,66),                                       // returnValue = outArgs[0]
			d(46,29,1,388),d(14,1,1,400),d(32,0,1,8),0x7c0803a6,0x4e800020})c.add(i);           // lmw; addi r1,r1,400; lwz r0,8(r1); mtlr; blr
		byte[] codeSection=new byte[c.size()*4];for(int i=0;i<c.size();i++)put(codeSection,4*i,c.get(i));
		byte[] data=new byte[DATA_SIZE];
		ByteArrayOutputStream strings=new ByteArrayOutputStream();
		int libName=strings.size();write(strings,library+"\0");int gestalt=strings.size();write(strings,"Gestalt\0");int cup=strings.size();write(strings,"CallUniversalProc\0");
		short[] relocs={(short)(0x4000|(3<<9)|0),(short)(0x4000|(5<<9)|1)}; // RelocTVector8 x1 (main), RelocImportRun x2
		int symbols=2,relocInstrOffset=56+24+4*symbols+12,stringsOffset=relocInstrOffset+relocs.length*2,hashOffset=(stringsOffset+strings.size()+3)&~3;
		ByteArrayOutputStream loader=new ByteArrayOutputStream();
		byte[] lh=new byte[56];put(lh,0,1);put(lh,4,TV_MAIN);put(lh,8,-1);put(lh,16,-1);
		put(lh,24,1);put(lh,28,symbols);put(lh,32,1);put(lh,36,relocInstrOffset);put(lh,40,stringsOffset);put(lh,44,hashOffset);
		loader.write(lh,0,56);
		byte[] lib=new byte[24];put(lib,0,libName);put(lib,12,symbols);loader.write(lib,0,24);
		for(int name:new int[]{gestalt,cup}){byte[] s=new byte[4];put(s,0,(Pef.CLASS_TVECTOR<<24)|name);loader.write(s,0,4);}
		byte[] rh=new byte[12];rh[1]=1;put(rh,4,relocs.length);loader.write(rh,0,12);
		for(short r:relocs){loader.write(r>>>8);loader.write(r);}
		loader.write(strings.toByteArray(),0,strings.size());
		while(loader.size()<hashOffset)loader.write(0);
		loader.write(new byte[4],0,4);
		byte[] loaderSection=loader.toByteArray();
		int headers=40+3*28,codeOff=headers,dataOff=(codeOff+codeSection.length+15)&~15,loaderOff=(dataOff+data.length+15)&~15;
		byte[] f=new byte[loaderOff+loaderSection.length];
		put(f,0,0x4a6f7921);put(f,4,0x70656666);put(f,8,0x70777063);put(f,12,1);f[33]=3;f[35]=2;
		int h=40;put(f,h,-1);put(f,h+8,codeSection.length);put(f,h+12,codeSection.length);put(f,h+16,codeSection.length);put(f,h+20,codeOff);f[h+24]=Pef.KIND_CODE;f[h+26]=4;
		h+=28;put(f,h,-1);put(f,h+8,data.length);put(f,h+12,data.length);put(f,h+16,data.length);put(f,h+20,dataOff);f[h+24]=Pef.KIND_UNPACKED_DATA;f[h+26]=4;
		h+=28;put(f,h,-1);put(f,h+16,loaderSection.length);put(f,h+20,loaderOff);f[h+24]=Pef.KIND_LOADER;
		System.arraycopy(codeSection,0,f,codeOff,codeSection.length);System.arraycopy(data,0,f,dataOff,data.length);System.arraycopy(loaderSection,0,f,loaderOff,loaderSection.length);
		return f;
	}
	private static void write(ByteArrayOutputStream out,String s){byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);out.write(b,0,b.length);}

	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
