import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * A headless PowerPC Carbon program for testing CarbonLib's native routines from Java: a hand-built PEF application that
 * imports one function from CarbonLib, "HZSelfTest", and calls it from its main routine. The test's body runs inside
 * that call (on the emulation thread, with the Toolbox initialized as CarbonLib does for a Carbon program) and calls any
 * CarbonLib function by name through its transition vector, as PowerPC code would - so the arguments beyond r10 go to
 * the parameter area and bridged Toolbox calls run through the 68K Toolbox.
 * <pre>
 * PpcCarbonHarness.run("CFArray", h -> {
 *     int a = h.call("CFArrayCreateMutable", 0, 0, h.data("kCFTypeArrayCallBacks"));
 *     h.eq("count", 0, h.call("CFArrayGetCount", a));
 * });
 * </pre>
 * With -Dhz.portable68k=true (and -Dhz.appledouble=true) the program runs in ClassicPlayer with the browser's parts: CarbonLib
 * as the browser's player has it (CarbonHost's plain text breaks, collation, XML).
 */
public final class PpcCarbonHarness {
	/** The test's body. */
	public interface Body { void run(PpcCarbonHarness h) throws Exception; }

	public final PpcRuntime rt;
	public final M68kMemory memory;
	private PpcCarbonHarness(PpcRuntime rt){this.rt=rt;this.memory=rt.memory;}

	// ------------------------------------------------------------------ calls

	/** The transition vector of CarbonLib's {@code name} (bound as a program's import would be). */
	public int tvector(String name) throws Exception {return rt.nativeSymbol("CarbonLib",name,Pef.CLASS_TVECTOR,false);}
	/** Calls CarbonLib's {@code name} with integer arguments (r3.., then the parameter area); returns r3. */
	public int call(String name,int... args) throws Exception {return rt.cpu.call(tvector(name),args,null);}
	/** Calls {@code name} with integer and double arguments (a double also takes two integer slots in the PowerPC calling
	 *  convention: pass placeholders for them in {@code args}); returns r3. */
	public int call(String name,int[] args,double[] fargs) throws Exception {return rt.cpu.call(tvector(name),args,fargs);}
	/** f1 after the last call (a double result). */
	public double lastDouble(){return Double.longBitsToDouble(rt.cpu.lastF1);}
	/** r4 after the last call (the low word of a 64-bit result). */
	public int lastR4(){return rt.cpu.lastR4;}
	/** The address of CarbonLib's data item {@code name} (kCFTypeArrayCallBacks, kCFBooleanTrue ...). */
	public int data(String name) throws Exception {return rt.nativeSymbol("CarbonLib",name,Pef.CLASS_DATA,false);}

	// ------------------------------------------------------------------ memory

	/** A zeroed guest block. */
	public int alloc(int size) throws Exception {return rt.allocate(size,4);}
	public int cstr(String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);int p=alloc(b.length+1);memory.load(p,b);return p;}
	public int pstr(String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);int p=alloc(b.length+2);memory.writeByte(p,b.length);memory.load(p+1,b);return p;}
	public String readC(int p) throws Exception {return rt.cString(p);}
	public String readP(int p) throws Exception {return rt.pString(p);}
	public int readLong(int p) throws Exception {return memory.readLong(p);}
	public int readWord(int p) throws Exception {return memory.readWord(p);}
	public int readByte(int p) throws Exception {return memory.readByte(p);}
	/** A CFString of {@code s} (CFStringCreateWithCString, MacRoman). */
	public int cfstr(String s) throws Exception {return call("CFStringCreateWithCString",0,cstr(s),0);}
	/** The text of a CFString. */
	public String text(int cfString) throws Exception {int n=call("CFStringGetLength",cfString);int buf=alloc(2*n+2);call("CFStringGetCharacters",cfString,0,n,buf);StringBuilder sb=new StringBuilder();for(int i=0;i<n;i++)sb.append((char)memory.readWord(buf+2*i));return sb.toString();}

	// ------------------------------------------------------------------ checks

	public void eq(String what,long want,long got){if(want!=got)throw new AssertionError(what+": want "+want+" ($"+Long.toHexString(want)+") got "+got+" ($"+Long.toHexString(got)+")");}
	public void eq(String what,Object want,Object got){if(want==null?got!=null:!want.equals(got))throw new AssertionError(what+": want "+want+" got "+got);}
	public void check(String what,boolean ok){if(!ok)throw new AssertionError(what);}

	// ------------------------------------------------------------------ running

	/** The page of a run in ClassicPlayer (its clock moves only as the player sleeps; a test of sound makes its own) */
	static java.util.function.Supplier<PlayerSim> page=PlayerSim::new;
	/** Runs {@code body} inside a Carbon program; throws what the body threw (or when the program failed). */
	public static void run(String name,Body body) throws Exception {run(name,java.util.Collections.<ResourceFile68k.Resource>emptyList(),body);}
	/** As above, with {@code resources} (DLOG, DITL ...) in the program's resource fork. */
	public static void run(String name,java.util.List<ResourceFile68k.Resource> resources,Body body) throws Exception {
		final Throwable[] failure={null};final boolean[] ran={false};
		PpcLibraries.selfTest=(r,c)->{
			ran[0]=true;
			try{body.run(new PpcCarbonHarness(r));}catch(Throwable t){failure[0]=t;}
			r.ret(0);
		};
		try{
			File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
			File file=new File(dir,"CarbonTest-"+name.replaceAll("[^A-Za-z0-9]","")) ;file.delete();
			java.nio.file.Files.write(file.toPath(),pef());
			ResourceFile68k rf=new ResourceFile68k(file);
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cfrg"),0,null,0,cfrg()));
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,0x40,0,0,0,0x40,0,0}));
			for(ResourceFile68k.Resource r:resources)rf.add(r);
			rf.write();
			MacApp68k process;
			if(Boolean.getBoolean("hz.portable68k")){ // the browser's parts: the program run as the browser's classic player runs it
				process=ClassicPlayer.setUp(page.get(),"en",640,480).run(file);ClassicPlayer.current=null;
			}else{process=MacApp68k.launch(file,null);process.thread.join(120000);}
			if(!ran[0])throw new AssertionError(name+": the test program did not reach HZSelfTest: "+process.exitMessage);
			if(failure[0] instanceof Exception)throw (Exception)failure[0];
			if(failure[0] instanceof Error)throw (Error)failure[0];
			if(!process.finished)throw new AssertionError(name+": the program did not finish");
			if(process.exitMessage!=null)throw new AssertionError(name+": the program failed: "+process.exitMessage);
		}finally{PpcLibraries.selfTest=null;}
		System.out.println(name+": passed");
	}

	// ------------------------------------------------------------------ the program

	static void put(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
	static void write(ByteArrayOutputStream out,String s){byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);out.write(b,0,b.length);}
	static int d(int op,int rt,int ra,int imm){return op<<26|rt<<21|ra<<16|(imm&0xffff);}

	/** main: calls the import through its slot at data+8, returns 0. */
	static byte[] pef(){return pef("CarbonLib");}
	/** The same program with its one import (HZSelfTest) from another library (ClassicAppWebExportTest: OpenGLLibrary) */
	static byte[] pef(String library){
		final int TV_MAIN=0,IMPORTS=8,DATA_SIZE=16;
		int[] code={0x7c0802a6,d(36,0,1,8),d(37,1,1,-64),                 // mflr r0; stw r0,8(r1); stwu r1,-64(r1)
			d(32,12,2,IMPORTS),d(36,2,1,20),d(32,0,12,0),d(32,2,12,4),0x7c0903a6,0x4e800421,d(32,2,1,20), // call HZSelfTest
			d(14,3,0,0),d(14,1,1,64),d(32,0,1,8),0x7c0803a6,0x4e800020};  // li r3,0; addi r1,r1,64; lwz r0,8(r1); mtlr r0; blr
		byte[] codeSection=new byte[code.length*4];for(int i=0;i<code.length;i++)put(codeSection,4*i,code[i]);
		byte[] data=new byte[DATA_SIZE];put(data,TV_MAIN,0);
		ByteArrayOutputStream strings=new ByteArrayOutputStream();
		int libName=strings.size();write(strings,library+"\0");int symName=strings.size();write(strings,"HZSelfTest\0");
		short[] relocs={(short)(0x4000|(3<<9)|0),(short)(0x4000|(5<<9)|0)}; // RelocTVector8 x1, RelocImportRun x1
		int relocInstrOffset=56+24+4+12,stringsOffset=relocInstrOffset+relocs.length*2,hashOffset=(stringsOffset+strings.size()+3)&~3;
		ByteArrayOutputStream loader=new ByteArrayOutputStream();
		byte[] lh=new byte[56];put(lh,0,1);put(lh,4,TV_MAIN);put(lh,8,-1);put(lh,16,-1);
		put(lh,24,1);put(lh,28,1);put(lh,32,1);put(lh,36,relocInstrOffset);put(lh,40,stringsOffset);put(lh,44,hashOffset);
		loader.write(lh,0,56);
		byte[] lib=new byte[24];put(lib,0,libName);put(lib,12,1);loader.write(lib,0,24);
		byte[] s=new byte[4];put(s,0,(Pef.CLASS_TVECTOR<<24)|symName);loader.write(s,0,4);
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
	static byte[] cfrg(){
		String name="CarbonTest";int entrySize=(43+name.length()+3)&~3;
		byte[] b=new byte[32+entrySize];put(b,8,1);b[31]=1;
		int p=32;put(b,p,0x70777063);put(b,p+8,1);put(b,p+12,1);b[p+22]=1;b[p+23]=1;
		b[p+40]=(byte)(entrySize>>>8);b[p+41]=(byte)entrySize;b[p+42]=(byte)name.length();
		for(int i=0;i<name.length();i++)b[p+43+i]=(byte)name.charAt(i);
		return b;
	}

	/** Smoke test of the harness itself: a CFString round trip and a Toolbox call. */
	public static void main(String[] args) throws Exception {
		run("harness",h->{
			int s=h.cfstr("Hello");
			h.eq("CFStringGetLength",5,h.call("CFStringGetLength",s));
			h.eq("text","Hello",h.text(s));
			int r=h.alloc(8);h.call("SetRect",r,1,2,3,4);h.eq("SetRect right",3,h.readWord(r+6));
		});
		System.exit(0);
	}
}
