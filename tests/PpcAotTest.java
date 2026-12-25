import java.lang.invoke.MethodHandles;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * PowerPC code compiled ahead of time (PpcJit.compileAhead, run by PpcAot: the web export's compiled code) against the
 * interpreter, with the browser's parts (-Dhz.portable68k: PpcHost attaches PpcAot over the decoded-block cache): thousands
 * of PpcJitTest's random programs, each compiled as a code section at the compile origin, its classes defined here as the
 * web player has them built in, then placed where the program lies (another address: the code is relocated) and run - every
 * register and the memory used must come out as interpreted. Then: a section whose bytes differ gets no compiled code, the
 * same section placed elsewhere after the first place was freed, a store into running compiled code, a failing access in
 * compiled code. Headless.
 */
public class PpcAotTest {
	static final MethodHandles.Lookup LOOKUP=MethodHandles.lookup();
	static int sections,regions,ranCompiled;

	public static void main(String[] args) throws Exception {
		System.setProperty("hz.portable68k","true"); // (before PpcHost is first used)
		PpcJitTest.memory=new M68kMemory(32*1024*1024,0x10000);
		M68kMemory memory=PpcJitTest.memory;
		PpcJitTest.cpu=new PpcCpu(memory,(c,index)->{c.r[3]=c.r[3]*3+index;});
		memory.allocate(0x1234,16); // (the code lies elsewhere than the compile origin)
		PpcJitTest.code=memory.allocate(4*PpcJitTest.CODE_WORDS,16);PpcJitTest.buffer=memory.allocate(PpcJitTest.BUFFER+64,32);
		PpcJitTest.stack=memory.allocate(0x40000,16);PpcJitTest.cpu.r[1]=PpcJitTest.stack+0x3ff00;
		if(PpcJitTest.code==PpcJit.AOT_ORIGIN)throw new AssertionError("the code must lie elsewhere than where it was compiled");
		directed();
		int programs=Integer.getInteger("ppcaottest.programs",2000);
		long seed=Long.getLong("ppcaottest.seed",System.nanoTime());
		System.out.println("PpcAotTest: "+programs+" random programs, seed "+seed);
		Random random=new Random(seed);
		int nan=0;
		int only=Integer.getInteger("ppcaottest.only",-1); // debugging: only that program runs (the others are made)
		for(int i=0;i<programs;i++){if(only>=0&&i!=only){PpcJitTest.generate(random);continue;}if(!randomProgram(random,i,seed))nan++;}
		if(ranCompiled<programs*3/4)throw new AssertionError("compiled code ran in only "+ranCompiled+" of "+programs+" programs");
		PpcJitTest.cpu.useJit(true);
		if(!(PpcJitTest.cpu.jit instanceof PpcAot))throw new AssertionError("not the compiled code: "+PpcJitTest.cpu.jit);
		System.out.println(sections+" sections, "+regions+" regions, compiled code ran in "+ranCompiled+" programs; "+PpcJitTest.cpu.jit.statistics()+(nan>0?"; "+nan+" parted only in a NaN payload":""));
		System.out.println("PpcAotTest passed.");
		System.exit(0);
	}

	static int serial;
	/** Compiles {@code words} ahead of time as one code section and registers its classes, as the web player's PpcAotCode does */
	static int compile(int[] words){
		byte[] bytes=new byte[4*words.length];
		for(int i=0;i<words.length;i++){bytes[4*i]=(byte)(words[i]>>>24);bytes[4*i+1]=(byte)(words[i]>>>16);bytes[4*i+2]=(byte)(words[i]>>>8);bytes[4*i+3]=(byte)words[i];}
		List<PpcJit.AotRegion> list=PpcJit.compileAhead(bytes,"PpcAotTestR"+(serial++)+"_",1<<20);
		PpcAot.section(PpcAot.hash(bytes,0,bytes.length),bytes.length);
		for(PpcJit.AotRegion r:list){
			try{PpcAot.region((PpcCode)LOOKUP.defineClass(r.bytes).getDeclaredConstructor().newInstance(),PpcAot.layout(r.entries,r.ranges));}
			catch(ReflectiveOperationException|LinkageError e){throw new AssertionError("region "+r.name+": "+e,e);}
		}
		sections++;regions+=list.size();
		return list.size();
	}

	static boolean randomProgram(Random r,int index,long seed) throws Exception {
		PpcJitTest.Program p=PpcJitTest.generate(r);if(p==null)return true;
		int[] words=p.words;
		compile(words);
		PpcCpu cpu=PpcJitTest.cpu;M68kMemory memory=PpcJitTest.memory;
		byte[][] after=new byte[2][];Throwable[] failed=new Throwable[2];
		int[][] gprAfter=new int[2][];long[][] fprAfter=new long[2][];int[][] special=new int[2][];
		long runsBefore=0;
		for(int mode=0;mode<2;mode++){
			PpcJitTest.load(p);
			cpu.useJit(mode==1);
			if(mode==1){PpcAot.placed(memory,PpcJitTest.code,4*words.length);runsBefore=runs(cpu);}
			try{PpcJitTest.runAt(PpcJitTest.code);}catch(Throwable t){failed[mode]=t;}
			gprAfter[mode]=cpu.r.clone();fprAfter[mode]=cpu.f.clone();special[mode]=new int[]{cpu.cr,cpu.xer,cpu.fpscr,cpu.ctr,cpu.lr,cpu.pc,cpu.reservation?1:0};
			after[mode]=memory.readBytes(PpcJitTest.buffer,PpcJitTest.BUFFER+64);
		}
		String where="random program "+index+" (seed "+seed+")";
		// floating-point arithmetic on two NaNs gives either NaN (HotSpot may swap the operands, by the tier the code runs in):
		// a difference only such a program shows is not the compiled code's (mffs/mtfsf carry the payload into the FPSCR too)
		if(!sameRuns(gprAfter,fprAfter,special,after,failed)&&twoNaNArithmetic(p))return false;
		if(Integer.getInteger("ppcaottest.only",-1)==index)for(int i=0;i<32;i++)if(fprAfter[0][i]!=fprAfter[1][i])System.out.println("f"+i+": "+Long.toHexString(fprAfter[0][i])+" / "+Long.toHexString(fprAfter[1][i]));
		if(runs(cpu)>runsBefore)ranCompiled++; // (not all: a program may begin with an instruction only the interpreter runs)
		if((failed[0]==null)!=(failed[1]==null))throw new AssertionError(where+": interpreter "+failed[0]+", compiled "+failed[1]+"\n"+PpcJitTest.listing(words));
		if(failed[0]!=null&&!String.valueOf(failed[0].getMessage()).equals(String.valueOf(failed[1].getMessage())))throw new AssertionError(where+": "+failed[0]+" / "+failed[1]);
		String[] names={"cr","xer","fpscr","ctr","lr","pc","reservation"};
		for(int i=0;i<32;i++)if(gprAfter[0][i]!=gprAfter[1][i])throw new AssertionError(where+": r"+i+" interpreter $"+Integer.toHexString(gprAfter[0][i])+" compiled $"+Integer.toHexString(gprAfter[1][i])+"\n"+PpcJitTest.listing(words));
		for(int i=0;i<names.length;i++)if(special[0][i]!=special[1][i])throw new AssertionError(where+": "+names[i]+" interpreter $"+Integer.toHexString(special[0][i])+" compiled $"+Integer.toHexString(special[1][i])+"\n"+PpcJitTest.listing(words));
		boolean nanOnly=false;
		for(int i=0;i<32;i++){long a=fprAfter[0][i],b=fprAfter[1][i];
			if(a==b)continue;
			if(Double.isNaN(Double.longBitsToDouble(a))&&Double.isNaN(Double.longBitsToDouble(b))){nanOnly=true;continue;}
			throw new AssertionError(where+": f"+i+" interpreter "+Long.toHexString(a)+" compiled "+Long.toHexString(b)+"\n"+PpcJitTest.listing(words));}
		if(!Arrays.equals(after[0],after[1])){
			int i=0;while(after[0][i]==after[1][i])i++;
			if(!nanOnly)throw new AssertionError(where+": memory differs at buffer+"+i+"\n"+PpcJitTest.listing(words));
		}
		return !nanOnly;
	}
	static boolean sameRuns(int[][] g,long[][] f,int[][] sp,byte[][] m,Throwable[] failed){
		return Arrays.equals(g[0],g[1])&&Arrays.equals(f[0],f[1])&&Arrays.equals(sp[0],sp[1])&&Arrays.equals(m[0],m[1])&&(failed[0]==null)==(failed[1]==null);
	}
	/** The NaNs that meet in a floating-point instruction: its NaN operands, and in a multiply-add the one its product makes
	 *  (infinity times zero). infinity*0+NaN has one NaN operand and still two NaNs to choose from: the same
	 *  PpcHost.fma(infinity,0,NaN) gave the product's NaN at first and the operand's after a few hundred calls, interpreted
	 *  or compiled (seed 21640528712958, program 1768: an fnmadd's, carried into the FPSCR by an mtfsf) */
	static int nans(int op,long[] f){
		int xo=(op>>>1)&31;boolean madd=xo>=28;
		double a=Double.longBitsToDouble(f[(op>>>16)&31]),b=Double.longBitsToDouble(f[(op>>>11)&31]),c=Double.longBitsToDouble(f[(op>>>6)&31]);
		int n=Double.isNaN(a)?1:0;
		if(xo!=25&&Double.isNaN(b))n++;
		if((xo==25||madd)&&Double.isNaN(c))n++;
		if(madd&&(Double.isInfinite(a)&&c==0||a==0&&Double.isInfinite(c)))n++;
		return n;
	}
	/** Whether the program, interpreted one instruction at a time, does floating-point arithmetic where two or more NaNs meet */
	static boolean twoNaNArithmetic(PpcJitTest.Program p) throws Exception {
		PpcCpu cpu=PpcJitTest.cpu;M68kMemory memory=PpcJitTest.memory;
		java.lang.reflect.Method step=PpcCpu.class.getDeclaredMethod("step",int.class,int.class);step.setAccessible(true);
		PpcJitTest.load(p);cpu.useJit(false);
		try{
			for(int n=0;cpu.pc!=PpcCpu.RETURN_SENTINEL&&n<200000;n++){
				int at=cpu.pc,op=memory.readLong(at);
				if(PpcJitTest.nanArithmetic(op)&&nans(op,cpu.f)>=2)return true;
				cpu.pc=at+4;step.invoke(cpu,op,at);
			}
		}catch(java.lang.reflect.InvocationTargetException e){return false;}
		return false;
	}
	/** nans: which instructions leave the NaN they give open, and that each of them gives a NaN */
	static void nansMeeting() throws Exception {
		double inf=Double.POSITIVE_INFINITY,nan=Double.longBitsToDouble(0xfff8000000000015L);
		// {xo, a, c, b, the NaNs that meet}: 18 fdiv, 20 fsub, 21 fadd, 25 fmul (a*c), 28-31 fmsub, fmadd, fnmsub, fnmadd (a*c+b)
		double[][] cases={{21,nan,1,nan,2},{21,nan,1,2,1},{21,inf,1,-inf,0},{18,1,nan,nan,1},{25,nan,nan,1,2},{25,nan,1,nan,1},{25,inf,0,nan,0},
			{31,inf,0,nan,2},{29,0,-inf,nan,2},{28,-0.0,inf,nan,2},{30,nan,inf,1,1},{29,nan,0,nan,2},{29,inf,2,nan,1},{29,1,0,nan,1},{29,inf,0,1,1}};
		PpcCpu cpu=PpcJitTest.cpu;int code=PpcJitTest.code;
		for(int op:new int[]{59,63})for(double[] k:cases){
			int word=PpcJitTest.fa(op,5,1,3,2,(int)k[0],0);
			cpu.f[1]=Double.doubleToRawLongBits(k[1]);cpu.f[2]=Double.doubleToRawLongBits(k[2]);cpu.f[3]=Double.doubleToRawLongBits(k[3]);
			eq("NaNs meeting in "+Integer.toHexString(word)+" of "+Arrays.toString(k),(long)k[4],nans(word,cpu.f));
			if(k[4]==0)continue;
			cpu.useJit(false);PpcJitTest.put(code,new int[]{word,PpcJitTest.BLR});PpcJitTest.runAt(code);
			if(!Double.isNaN(Double.longBitsToDouble(cpu.f[5])))throw new AssertionError("no NaN from "+Arrays.toString(k));
		}
	}
	static long runs(PpcCpu cpu){
		String s=cpu.jit==null?"":cpu.jit.statistics();
		java.util.regex.Matcher m=java.util.regex.Pattern.compile("dropped, (\\d+) runs").matcher(s);
		return m.find()?Long.parseLong(m.group(1)):-1;
	}

	static void eq(String what,long want,long got){if(want!=got)throw new AssertionError(what+": want $"+Long.toHexString(want)+" got $"+Long.toHexString(got));}

	/**
	 * The export's install classes (ClassicAppWebExport.aotClasses) with one region each: a section whose regions come from
	 * several classes gets all of them (PpcAotCode0.install(), PpcAotCode1.install()… as the player's PpcAotCode calls them).
	 */
	static void installClasses() throws Exception {
		PpcCpu cpu=PpcJitTest.cpu;M68kMemory memory=PpcJitTest.memory;int code=PpcJitTest.code;
		// three routines in a row, each its own region (nothing calls them: each is a region of its own)
		int[] w={PpcJitTest.d(14,3,3,1),PpcJitTest.BLR,PpcJitTest.d(14,3,3,2),PpcJitTest.BLR,PpcJitTest.d(14,3,3,3),PpcJitTest.BLR};
		byte[] bytes=new byte[4*w.length];
		for(int i=0;i<w.length;i++){bytes[4*i]=(byte)(w[i]>>>24);bytes[4*i+1]=(byte)(w[i]>>>16);bytes[4*i+2]=(byte)(w[i]>>>8);bytes[4*i+3]=(byte)w[i];}
		ClassicAppWebExport.Compiled out=new ClassicAppWebExport.Compiled();
		java.util.Map<String,byte[]> classes=ClassicAppWebExport.aotClasses(List.of(bytes),1<<20,1,out);
		if(out.regions<2)throw new AssertionError("expected several regions: "+out);
		int parts=0;
		for(Map.Entry<String,byte[]> e:classes.entrySet())if(!e.getKey().startsWith(ClassicAppWebExport.AOT_CODE))LOOKUP.defineClass(e.getValue());
		for(Map.Entry<String,byte[]> e:classes.entrySet())if(e.getKey().matches(ClassicAppWebExport.AOT_CODE+"\\d+")){LOOKUP.defineClass(e.getValue()).getDeclaredMethod("install").invoke(null);parts++;}
		if(parts!=out.regions)throw new AssertionError(parts+" install classes for "+out.regions+" regions");
		cpu.useJit(false);cpu.useJit(true);
		PpcJitTest.put(code,w);PpcAot.placed(memory,code,bytes.length);
		String stats=cpu.jit.statistics();
		if(!stats.contains("compiled ahead of time: "+out.regions+" regions"))throw new AssertionError("not every region was placed: "+stats+" ("+out+")");
		long before=runs(cpu);cpu.r[3]=0;
		for(int i=0;i<3;i++){PpcJitTest.runAt(code+8*i);}
		eq("1+2+3",6,cpu.r[3]);
		if(runs(cpu)<before+out.regions)throw new AssertionError("the regions did not all run: "+cpu.jit.statistics());
	}

	static void directed() throws Exception {
		nansMeeting();
		PpcCpu cpu=PpcJitTest.cpu;M68kMemory memory=PpcJitTest.memory;int code=PpcJitTest.code;
		// a loop summing 1..1000 with a call to a leaf, compiled and placed where the code lies
		int[] w={
			PpcJitTest.li(3,0),PpcJitTest.li(4,1000),PpcJitTest.mtspr(9,4), // ctr = 1000
			PpcJitTest.mfspr(0,8), // r0 = lr
			PpcJitTest.mfspr(5,9),PpcJitTest.b(4*5,1), // loop: r5 = ctr; bl leaf
			PpcJitTest.bc(16,0,-4*2,0), // bdnz loop
			PpcJitTest.mtspr(8,0),PpcJitTest.BLR,
			0,
			PpcJitTest.x(3,3,5,266,0),PpcJitTest.BLR}; // leaf (at +40): add r3,r3,r5
		w[9]=PpcJitTest.ori(0,0,0); // (nop)
		compile(w);
		cpu.useJit(true);
		PpcJitTest.put(code,w);
		PpcAot.placed(memory,code,4*w.length);
		long before=runs(cpu);
		PpcJitTest.runAt(code);eq("sum",500500,cpu.r[3]);
		if(runs(cpu)<=before)throw new AssertionError("the compiled loop did not run: "+cpu.jit.statistics());
		// the same section with one word changed: no compiled code (the interpreter alone, the same answer)
		int[] changed=w.clone();changed[1]=PpcJitTest.li(4,10);
		cpu.useJit(false);cpu.useJit(true);
		PpcJitTest.put(code,changed);PpcAot.placed(memory,code,4*changed.length);
		before=runs(cpu);PpcJitTest.runAt(code);eq("sum of the changed code",55,cpu.r[3]);
		eq("compiled code runs for changed bytes",before,runs(cpu));
		// the section placed at another address once the first place was written over
		int other=memory.allocate(4*w.length+64,16);
		PpcJitTest.put(code,changed); // (code is written over: the regions placed there are dropped)
		PpcJitTest.put(other,w);PpcAot.placed(memory,other,4*w.length);
		before=runs(cpu);PpcJitTest.runAt(other);eq("sum elsewhere",500500,cpu.r[3]);
		if(runs(cpu)<=before)throw new AssertionError("the code placed elsewhere did not run compiled");
		// a store into the running compiled code rewrites its next instruction (as interpreted)
		int[] v={PpcJitTest.lis(5,0x3860),PpcJitTest.ori(5,5,0x0003),PpcJitTest.li(3,1),PpcJitTest.d(36,5,4,16),PpcJitTest.li(3,1),PpcJitTest.BLR};
		compile(v);
		cpu.useJit(false);cpu.useJit(true);
		PpcJitTest.put(code,v);PpcAot.placed(memory,code,4*v.length);cpu.r[4]=code;
		PpcJitTest.runAt(code);eq("the next instruction rewritten",3,cpu.r[3]);
		// a failing load in compiled code: the instructions before it are done, the failing one is not
		int[] f={PpcJitTest.li(3,5),PpcJitTest.d(32,6,7,0),PpcJitTest.li(3,6),PpcJitTest.BLR};
		compile(f);
		int faultPc=0;
		for(int mode=0;mode<2;mode++){
			cpu.useJit(false);if(mode==1)cpu.useJit(true);
			PpcJitTest.put(code,f);if(mode==1)PpcAot.placed(memory,code,4*f.length);
			cpu.r[7]=memory.size()-2;cpu.r[3]=0;
			String msg=null;try{PpcJitTest.runAt(code);}catch(M68kCpuException e){msg=e.getMessage();}
			if(msg==null)throw new AssertionError("the load did not fail");
			eq("done before the fault ("+mode+")",5,cpu.r[3]);if(mode==0)faultPc=cpu.pc;else eq("pc at the fault",faultPc,cpu.pc);
		}
		installClasses();
		cpu.useJit(false);
		System.out.println("PpcAotTest: directed checks pass");
	}
}
