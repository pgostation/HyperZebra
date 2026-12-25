import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * The PowerPC JIT (PpcJit) against the interpreter (PpcCpu): the interpreter's own instruction tests (PpcCpuTest) run with
 * the JIT, then thousands of random programs - integer and carry arithmetic, rotates, compares and branches, a counted loop,
 * calls through bl and bctrl, loads and stores of every width and form, lmw/stmw/lswi/stswi, dcbz, the FPU, CR and XER moves,
 * and instructions the JIT leaves to the interpreter in the middle of compiled code - run once interpreted and once compiled
 * from the same state, and every register and the memory they used must come out the same. Then code that rewrites
 * itself (icbi), a failing memory access inside compiled code, a region freed and reused, code loaded again unchanged (its
 * region revived), natives called through glue from compiled code, and the scheduler poll pace.
 * Run with -Dhzppc.jitthreshold=1 (everything compiles at once). Headless. With -Dhz.portable68k=true the same checks run the
 * browser's decoded-block cache (PpcBlocks) against the interpreter instead of the JIT.
 */
public class PpcJitTest {
	static M68kMemory memory;
	static PpcCpu cpu;
	static int code,buffer,stack;
	static final int BUFFER=1024,CODE_WORDS=4096;

	public static void main(String[] args) throws Exception {
		if(Integer.getInteger("hzppc.jitthreshold",40)!=1)throw new AssertionError("run with -Dhzppc.jitthreshold=1");
		interpreterSuiteWithJit();
		memory=new M68kMemory(32*1024*1024,0x10000);
		cpu=new PpcCpu(memory,(c,index)->{c.r[3]=c.r[3]*3+index;});
		code=memory.allocate(4*CODE_WORDS,16);buffer=memory.allocate(BUFFER+64,32);
		stack=memory.allocate(0x40000,16);cpu.r[1]=stack+0x3ff00;
		selfModifyingCode();
		faultInCompiledCode();
		jumpToZero();
		freedCodeIsDropped();
		sameCodeAgainIsRevived();
		gateCalls();
		pollPace();
		int programs=Integer.getInteger("ppcjittest.programs",4000);
		long seed=Long.getLong("ppcjittest.seed",System.nanoTime());
		System.out.println("PpcJitTest: "+programs+" random programs, seed "+seed);
		Random random=new Random(seed);
		int from=Integer.getInteger("ppcjittest.from",0); // debugging: the programs before it are made but not run
		for(int i=0;i<programs;i++){if(i<from)generate(random);else randomProgram(random,i,seed);}
		cpu.useJit(true);
		System.out.println(cpu.jit.statistics()+(nanPayloads>0?"; "+nanPayloads+" programs parted only in a NaN payload from arithmetic on two NaNs":""));
		System.out.println("PpcJitTest passed.");
	}

	/** PpcCpuTest's instruction tests, with a CPU that compiles everything it runs. */
	static void interpreterSuiteWithJit() throws Exception {
		PpcCpuTest.memory=new M68kMemory(32*1024*1024,0x10000);
		PpcCpuTest.cpu=new PpcCpu(PpcCpuTest.memory,(c,index)->{PpcCpuTest.lastGate=index;c.r[3]=index*2;});
		PpcCpuTest.cpu.useJit(true);
		PpcCpuTest.code=PpcCpuTest.memory.allocate(0x10000,4);PpcCpuTest.data=PpcCpuTest.memory.allocate(0x10000,4);
		int stack=PpcCpuTest.memory.allocate(0x40000,4);PpcCpuTest.cpu.r[1]=stack+0x3ff00;
		PpcCpuTest.integer();PpcCpuTest.branches();PpcCpuTest.loadsAndStores();PpcCpuTest.conditionRegister();PpcCpuTest.floating();PpcCpuTest.callsAndGates();PpcCpuTest.exceptions();
		if(PpcCpuTest.cpu.jit instanceof PpcJit&&((PpcJit)PpcCpuTest.cpu.jit).compiled==0)throw new AssertionError("the JIT compiled nothing");
		System.out.println("PpcCpuTest's instruction tests pass with the JIT ("+PpcCpuTest.cpu.jit.statistics()+")");
	}

	// ------------------------------------------------------------------ assembler

	static int d(int op,int rt,int ra,int imm){return op<<26|rt<<21|ra<<16|(imm&0xffff);}
	static int x(int rt,int ra,int rb,int xo,int rc){return 31<<26|rt<<21|ra<<16|rb<<11|xo<<1|rc;}
	static int m(int op,int rs,int ra,int sh,int mb,int me,int rc){return op<<26|rs<<21|ra<<16|sh<<11|mb<<6|me<<1|rc;}
	static int bc(int bo,int bi,int disp,int lk){return 16<<26|bo<<21|bi<<16|(disp&0xfffc)|lk;}
	static int b(int disp,int lk){return 18<<26|(disp&0x03fffffc)|lk;}
	static int fa(int op,int d,int a,int b,int c,int xo,int rc){return op<<26|d<<21|a<<16|b<<11|c<<6|xo<<1|rc;}
	static int fx(int d,int a,int b,int xo,int rc){return 63<<26|d<<21|a<<16|b<<11|xo<<1|rc;}
	static int li(int rt,int v){return d(14,rt,0,v);}
	static int lis(int rt,int v){return d(15,rt,0,v);}
	static int ori(int ra,int rs,int v){return d(24,rs,ra,v);}
	static int mtspr(int spr,int rs){return x(rs,spr&31,spr>>>5,467,0);}
	static int mfspr(int rd,int spr){return x(rd,spr&31,spr>>>5,339,0);}
	static final int BLR=0x4e800020,ISYNC=0x4c00012c,SYNC=0x7c0004ac;

	static void put(int at,int[] words) throws Exception {for(int i=0;i<words.length;i++)memory.writeLong(at+4*i,words[i]);}
	/** Runs from {@code at} until the code returns (blr to the sentinel); the registers stay as the code left them. */
	static void runAt(int at) throws Exception {cpu.lr=PpcCpu.RETURN_SENTINEL;cpu.pc=at;cpu.run();}
	static void eq(String what,long want,long got){if(want!=got)throw new AssertionError(what+": want $"+Long.toHexString(want)+" got $"+Long.toHexString(got));}

	// ------------------------------------------------------------------ directed tests

	/** A store into compiled code, then icbi: the new instruction runs. */
	static void selfModifyingCode() throws Exception {
		int target=code+4*12;
		int[] w={
			lis(5,0x3860),ori(5,5,0x0002), // r5 = li r3,2
			x(0,4,6,54,0),SYNC, // dcbst
			d(36,5,4,48), // stw r5,48(r4): over the li r3,1 below
			x(0,4,6,982,0),ISYNC, // icbi r4,r6
			li(3,1),li(3,1),li(3,1),li(3,1),li(3,1),
			li(3,1), // code+48: replaced
			BLR};
		for(int mode=0;mode<2;mode++){
			put(code,w);
			cpu.useJit(mode==1);
			cpu.r[4]=code;cpu.r[6]=48;
			// warm the region up first (the JIT compiles the original code), then let it rewrite itself
			memory.writeLong(code+4*4,0x60000000); // the store as a nop
			runAt(code);eq("before rewriting ("+(mode==1?"JIT":"interpreter")+")",1,cpu.r[3]);
			memory.writeLong(code+4*4,d(36,5,4,48));
			runAt(code);eq("rewritten code runs ("+(mode==1?"JIT":"interpreter")+")",2,cpu.r[3]);
			eq("the store reached memory",0x38600002,memory.readLong(target));
		}
		// without icbi (a 601 has one cache): the store rewrites the very next instruction of the running region
		int[] v={lis(5,0x3860),ori(5,5,0x0003),li(3,1),d(36,5,4,16),li(3,1),BLR};
		for(int mode=0;mode<2;mode++){
			put(code,v);cpu.useJit(mode==1);cpu.r[4]=code;
			memory.writeLong(code+12,0x60000000);runAt(code);runAt(code);eq("before ("+(mode==1?"JIT":"interpreter")+")",1,cpu.r[3]);
			memory.writeLong(code+12,d(36,5,4,16));runAt(code);eq("the next instruction rewritten ("+(mode==1?"JIT":"interpreter")+")",3,cpu.r[3]);
		}
		cpu.useJit(true);
		// rewriting it from Java (a block copy over compiled code) drops the region too
		put(code,new int[]{li(3,7),BLR});runAt(code);eq("first",7,cpu.r[3]);
		memory.load(code,new byte[]{0x38,0x60,0x00,0x09});runAt(code);eq("after a load over the code",9,cpu.r[3]);
	}

	/** A failing load inside compiled code: the instructions before it are done, the failing one is not (same as interpreted). */
	static void faultInCompiledCode() throws Exception {
		int bad=memory.size()-2;
		int[] w={li(3,11),li(4,12),lis(5,bad>>>16),ori(5,5,bad&0xffff),d(14,6,6,1),d(32,7,5,0),li(3,99),BLR};
		int[] pc=new int[2];int[][] regs=new int[2][];
		for(int mode=0;mode<2;mode++){
			put(code,w);cpu.useJit(mode==1);cpu.r[6]=100;cpu.r[7]=-5;
			try{runAt(code);throw new AssertionError("no fault");}
			catch(M68kCpuException e){pc[mode]=cpu.pc;regs[mode]=cpu.r.clone();}
		}
		eq("fault pc",pc[0],pc[1]);
		for(int i=0;i<32;i++)eq("r"+i+" at the fault",regs[0][i],regs[1][i]);
		eq("r6 incremented once",101,regs[1][6]);eq("r7 not loaded",-5,regs[1][7]);eq("r3",11,regs[1][3]);
	}

	/** A jump through CTR to address 0 is reported as by the interpreter, with the branch as the last address run. */
	static void jumpToZero() throws Exception {
		int[] w={li(3,1),li(4,2),li(0,0),mtspr(9,0),0x4e800420}; // ... mtctr r0; bctr
		String[] message=new String[2];int[] last=new int[2];
		for(int mode=0;mode<2;mode++){
			put(code,w);cpu.useJit(mode==1);
			for(int warm=0;warm<3;warm++)try{runAt(code);throw new AssertionError("no fault");}
			catch(M68kCpuException e){message[mode]=e.getMessage();last[mode]=cpu.lastPc();}
		}
		if(!message[0].equals(message[1]))throw new AssertionError("jump to 0: "+message[0]+" / "+message[1]);
		eq("the bctr is the last address run",code+16,last[1]);eq("same in both modes",last[0],last[1]);
	}

	/** Compiled code in a block that is freed and reused for other code: the new code runs. */
	static void freedCodeIsDropped() throws Exception {
		cpu.useJit(true);
		int block=memory.allocate(256,16);
		put(block,new int[]{li(3,21),BLR});runAt(block);eq("first code",21,cpu.r[3]);
		memory.free(block);
		int again=memory.allocate(256,16);
		if(again==block){memory.writeByte(again+3,22); // raw-identical layout: only the immediate differs
			put(again,new int[]{li(3,0),BLR});memory.writeByte(again+3,22);runAt(again);eq("reused block's code",22,cpu.r[3]);}
		memory.free(again);
	}

	/** Code written over and then loaded again unchanged gets its old region back; changed code does not. */
	static void sameCodeAgainIsRevived() throws Exception {
		cpu.useJit(true);
		int[] first={li(3,31),d(14,3,3,1),BLR},second={li(3,40),d(14,3,3,1),BLR};
		put(code,first);runAt(code);eq("first code",32,cpu.r[3]);
		boolean jit=cpu.jit instanceof PpcJit; // (the browser's decoded-block cache, -Dhz.portable68k=true: no revival, the same results)
		long revived=jit?((PpcJit)cpu.jit).revived:0;
		put(code,second);runAt(code);eq("other code",41,cpu.r[3]);
		if(jit)eq("other code is not revived",revived,((PpcJit)cpu.jit).revived);
		put(code,first);runAt(code);eq("the first code again",32,cpu.r[3]);
		if(jit)eq("its region is revived",revived+1,((PpcJit)cpu.jit).revived);
		memory.load(code,new byte[]{0x38,0x60,0x00,0x28});runAt(code);eq("loaded over: the second code's region",41,cpu.r[3]);
		if(jit)eq("revived again",revived+2,((PpcJit)cpu.jit).revived);
	}

	/**
	 * A native routine called through glue (bctrl to a host gate) from compiled code runs in place: it sees the registers,
	 * its result comes back, the code goes on after the call; a native that writes over the calling code stops the region,
	 * and the new code runs. Same registers and instruction counts as the interpreter.
	 */
	static void gateCalls() throws Exception {
		int gate=code+4*32;int[] calls=new int[1];boolean[] patch=new boolean[1];
		PpcCpu g=new PpcCpu(memory,(c,index)->{calls[0]++;c.r[3]=c.r[3]*3+index;c.r[7]=c.r[6]; // reads a register the region keeps
			if(patch[0]&&calls[0]==3)memory.writeLong(code+4*9,li(6,77));});
		g.r[1]=stack+0x3ff00;
		int[] w={mfspr(20,8),li(3,1),li(5,4),li(6,0),
			lis(12,gate>>>16),ori(12,12,gate&0xffff),mtspr(9,12),0x4e800421, // loop: bctrl to the gate
			d(14,3,3,1),d(14,6,6,1),d(14,5,5,-1),d(11,0,5,0),bc(4,2,-32,0), // r3++ ; r6++ (patched) ; r5-- ; bne loop
			mtspr(8,20),BLR};
		for(int p=0;p<2;p++){
			int[][] regs=new int[2][];long[] counts=new long[2];
			for(int mode=0;mode<2;mode++){
				put(code,w);memory.writeLong(gate,0x04000000|7);patch[0]=p==1;calls[0]=0;
				g.useJit(mode==1);
				for(int warm=0;warm<(p==0?3:1);warm++){
					if(p==1&&warm==0)put(code,w);
					long before=g.instructions;g.lr=PpcCpu.RETURN_SENTINEL;g.pc=code;g.run();counts[mode]=g.instructions-before;
				}
				regs[mode]=g.r.clone();
			}
			String what=p==0?"gate calls":"a gate writing over its caller";
			for(int i=0;i<32;i++)eq(what+": r"+i,regs[0][i],regs[1][i]);
			eq(what+": instructions",counts[0],counts[1]);
			eq(what+": r6",p==0?4:77,regs[1][6]);
		}
		g.useJit(false);
	}

	/** A long compiled loop still lets the scheduler poll every 4096 instructions. */
	static void pollPace() throws Exception {
		int[] polls=new int[1];
		cpu.setScheduler(c->polls[0]++);
		put(code,new int[]{lis(3,2),mtspr(9,3),li(4,0),d(14,4,4,1),bc(16,0,-4,0),BLR}); // ctr = 0x20000: r4++ ; bdnz
		cpu.useJit(true);long before=cpu.instructions;
		runAt(code);
		long ran=cpu.instructions-before;
		eq("loop count",0x20000,cpu.r[4]);
		if(ran<0x40000||polls[0]<ran/4096-1)throw new AssertionError("ran "+ran+" instructions with "+polls[0]+" polls");
		// switching between the JIT and the interpreter at every poll
		cpu.setScheduler(c->{polls[0]++;c.useJit((polls[0]&1)==0);});
		runAt(code);eq("loop count, switching",0x20000,cpu.r[4]);
		cpu.setScheduler(null);
	}

	// ------------------------------------------------------------------ random programs

	/** Registers the random code changes freely: not r1 (stack), r24-r31 (bases, the loop count, the return). */
	static final int[] FREE={0,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23};
	static int reg(Random r){return FREE[r.nextInt(FREE.length)];}
	static int anyReg(Random r){return r.nextInt(4)==0?24+r.nextInt(8):reg(r);}
	static int interesting(Random r){
		switch(r.nextInt(8)){
			case 0:return 0;case 1:return -1;case 2:return Integer.MIN_VALUE;case 3:return Integer.MAX_VALUE;
			case 4:return r.nextInt(64)-32;case 5:return 1<<r.nextInt(32);default:return r.nextInt();
		}
	}
	static double interestingDouble(Random r){
		switch(r.nextInt(12)){
			case 0:return 0.0;case 1:return -0.0;case 2:return Double.NaN;case 3:return Double.POSITIVE_INFINITY;case 4:return Double.NEGATIVE_INFINITY;
			case 5:return Double.MIN_VALUE*r.nextInt(1000);case 6:return r.nextInt(2001)-1000;case 7:return 1e300*(r.nextDouble()-0.5);
			default:return (r.nextDouble()-0.5)*Math.pow(10,r.nextInt(20)-10);
		}
	}

	/** One random instruction (or a few: their setup) that falls through; {@code w} gets them. */
	static void randomInstruction(Random r,List<Integer> w,boolean inLoop){
		int rd=reg(r),ra=anyReg(r),rb=anyReg(r),rc=r.nextInt(4)==0?1:0;int imm=r.nextInt(5)==0?interesting(r):r.nextInt(65536)-32768;
		int fd=r.nextInt(32),fa1=r.nextInt(32),fb=r.nextInt(32),fc=r.nextInt(32);
		switch(r.nextInt(60)){
			case 0:w.add(d(14,rd,ra,imm));break; // addi
			case 1:w.add(d(15,rd,ra,imm));break; // addis
			case 2:w.add(d(7,rd,ra,imm));break; // mulli
			case 3:w.add(d(8,rd,ra,imm));break; // subfic
			case 4:w.add(d(12+r.nextInt(2),rd,ra,imm));break; // addic(.)
			case 5:w.add(d(10,r.nextInt(8)<<2,ra,imm));break; // cmpli
			case 6:w.add(d(11,r.nextInt(8)<<2,ra,imm));break; // cmpi
			case 7:w.add(d(24+r.nextInt(6),ra,rd,imm));break; // ori oris xori xoris andi. andis.
			case 8:w.add(m(20,ra,rd,r.nextInt(32),r.nextInt(32),r.nextInt(32),rc));break; // rlwimi
			case 9:{int sh=r.nextInt(32);switch(r.nextInt(3)){case 0:w.add(m(21,ra,rd,sh,r.nextInt(32),r.nextInt(32),rc));break;
				case 1:w.add(m(21,ra,rd,sh,0,31-sh,rc));break; case 2:w.add(m(21,ra,rd,sh==0?1:sh,32-(sh==0?1:sh),31,rc));break;}break;} // rlwinm, slwi, srwi
			case 10:w.add(m(23,ra,rd,rb,r.nextInt(32),r.nextInt(32),rc));break; // rlwnm
			case 11:{int[] xos={8,10,11,75,40,104,136,138,200,202,232,234,235,266,459,491};w.add(x(rd,ra,rb,xos[r.nextInt(xos.length)],rc));break;} // XO arithmetic
			case 12:{int[] xos={28,60,124,284,316,412,444,476,26,922,954,24,536,792};w.add(x(ra,rd,rb,xos[r.nextInt(xos.length)],rc));break;} // logical, shifts (rS in the rd field)
			case 13:w.add(x(ra,rd,r.nextInt(32),824,rc));break; // srawi
			case 14:w.add(x(r.nextInt(8)<<2,ra,rb,r.nextInt(2)==0?0:32,0));break; // cmp, cmpl
			case 15:w.add(x(rd,0,0,19,0));break; // mfcr
			case 16:w.add(x(ra,0,0,144,0)|(r.nextInt(256)<<12));break; // mtcrf
			case 17:w.add(x(r.nextInt(8)<<2,0,0,512,0));break; // mcrxr
			case 18:w.add(mfspr(rd,1));break; // mfxer
			case 19:w.add(mtspr(1,ra));break; // mtxer
			case 20:{int[] xos={33,129,193,225,257,289,417,449};w.add(19<<26|r.nextInt(32)<<21|r.nextInt(32)<<16|r.nextInt(32)<<11|xos[r.nextInt(xos.length)]<<1);break;} // CR logical
			case 21:w.add(19<<26|(r.nextInt(8)<<2)<<21|(r.nextInt(8)<<2)<<16);break; // mcrf
			case 22:{int crb=r.nextInt(32);w.add(19<<26|crb<<21|crb<<16|crb<<11|(r.nextBoolean()?193:289)<<1);break;} // crclr, crset
			case 23:if(!inLoop)w.add(mtspr(9,ra));break; // mtctr
			case 24:w.add(mfspr(rd,9));break; // mfctr
			case 25:w.add(mfspr(rd,8));break; // mflr
			case 26:w.add(mfspr(rd,287));break; // mfpvr (through PpcCpu.mfspr)
			// memory: r31 = the buffer, r30 / r29 bases set just before
			case 27:{int[] ops={32,34,40,42};int op=ops[r.nextInt(4)];w.add(d(op,rd,31,align(r,op)));break;} // lwz lbz lhz lha
			case 28:{int[] ops={36,38,44};int op=ops[r.nextInt(3)];w.add(d(op,anyReg(r),31,align(r,op)));break;} // stw stb sth
			case 29:{int[] ops={33,35,41,43,37,39,45};int op=ops[r.nextInt(ops.length)];w.add(d(14,30,31,256));int dd=align(r,op)-256;int s=op==37||op==39||op==45?anyReg(r):rd;w.add(d(op,s==30?3:s,30,dd));break;} // update forms
			case 30:{int[] xos={23,87,279,343,151,215,407,534,790,662,918};int xo=xos[r.nextInt(xos.length)];w.add(li(29,r.nextInt(BUFFER/4)*4));boolean store=xo==151||xo==215||xo==407||xo==662||xo==918;w.add(x(store?anyReg(r):rd,31,29,xo,0));break;} // indexed
			case 31:{int[] xos={55,119,311,375,183,247,439};int xo=xos[r.nextInt(xos.length)];w.add(d(14,30,31,256));w.add(li(29,r.nextInt(64)*4-128));int s=xo==183||xo==247||xo==439?anyReg(r):rd;w.add(x(s==30||s==29?3:s,30,29,xo,0));break;} // indexed update
			case 32:{int first=26+r.nextInt(6);w.add(d(r.nextBoolean()?47:46,first,31,r.nextInt(64)*4));restoreBase(w);break;} // stmw, lmw (r31 back)
			case 33:{int n=r.nextInt(16)+1;w.add(x(r.nextInt(2)==0?20+r.nextInt(4):rd,31,n,r.nextBoolean()?597:725,0));restoreBase(w);break;} // lswi, stswi
			case 34:w.add(li(29,r.nextInt(BUFFER/32)*32));w.add(x(0,31,29,1014,0));break; // dcbz
			case 35:w.add(li(29,r.nextInt(BUFFER/4)*4));w.add(x(rd,31,29,20,0));w.add(x(anyReg(r),31,29,150,1));break; // lwarx, stwcx.
			case 36:w.add(li(29,r.nextInt(BUFFER/4)*4));w.add(x(anyReg(r),31,29,150,1));break; // stwcx. without a reservation (or a stale one)
			case 37:w.add(d(3,r.nextInt(2)==0?0:r.nextInt(31),ra,imm));break; // twi (taken traps continue without a handler)
			// floating point
			case 38:{int[] ops={48,50};w.add(d(ops[r.nextInt(2)],fd,31,r.nextInt(BUFFER/8)*8));break;} // lfs lfd
			case 39:{int[] ops={52,54};w.add(d(ops[r.nextInt(2)],fd,31,r.nextInt(BUFFER/8)*8));break;} // stfs stfd
			case 40:{int[] ops={49,51,53,55};w.add(d(14,30,31,256));w.add(d(ops[r.nextInt(4)],fd,30,r.nextInt(32)*8-128));break;} // FP update forms
			case 41:{int[] xos={535,599,663,727,983};w.add(li(29,r.nextInt(BUFFER/8)*8));w.add(x(fd,31,29,xos[r.nextInt(xos.length)],0));break;} // FP indexed
			case 42:{int[] xos={567,631,695,759};w.add(d(14,30,31,256));w.add(li(29,r.nextInt(32)*8-128));w.add(x(fd,30,29,xos[r.nextInt(xos.length)],0));break;}
			case 43:{int[] xos={18,20,21,22,24,25,28,29,30,31};w.add(fa(59,fd,fa1,fb,fc,xos[r.nextInt(xos.length)],rc));break;} // single
			case 44:{int[] xos={18,20,21,22,23,25,26,28,29,30,31};w.add(fa(63,fd,fa1,fb,fc,xos[r.nextInt(xos.length)],rc));break;} // double
			case 45:{int[] xos={12,14,15,40,72,136,264,583};w.add(fx(fd,0,fb,xos[r.nextInt(xos.length)],rc));break;} // frsp fctiw fneg fmr ... mffs
			case 46:w.add(fx(r.nextInt(8)<<2,fa1,fb,r.nextBoolean()?0:32,0));break; // fcmpu fcmpo
			case 47:w.add(fx(r.nextInt(32),0,0,r.nextBoolean()?38:70,rc));break; // mtfsb1 mtfsb0
			case 48:w.add(fx(r.nextInt(8)<<2,r.nextInt(8)<<2,0,64,0));break; // mcrfs
			case 49:w.add(fx(r.nextInt(8)<<2,0,0,134,rc)|(r.nextInt(16)<<12));break; // mtfsfi
			case 50:w.add(fx(0,0,fb,711,rc)|(r.nextInt(256)<<17));break; // mtfsf
			// left to the interpreter in the middle of compiled code
			case 51:{int[] xos={520,522,552,616,648,650,712,714,744,746,747,778,971,1003,264,360,488};w.add(x(rd,ra,rb,xos[r.nextInt(xos.length)],rc));break;} // overflow-enabled, doz abs nabs
			case 52:w.add(li(29,r.nextInt(9)*4));w.add(mtspr(1,29));w.add(x(20+r.nextInt(3),31,29,533,0));restoreBase(w);break; // lswx (count from XER)
			case 53:w.add(x(rd,ra,rb,107,rc));w.add(mfspr(rd,0));break; // mul, mfmq (the 601's MQ)
			case 54:w.add(0x60000000);break; // nop
			case 55:w.add(x(rd,0,0,83,0));break; // mfmsr
			case 56:w.add(d(14,rd,0,imm));break; // li
			case 57:w.add(x(ra,rd,rd,444,rc));break; // mr(.)
			case 58:w.add(SYNC);break;
			default:w.add(x(rd,ra,rb,266,rc));break; // add
		}
	}
	static int align(Random r,int op){int size=op==32||op==33||op==36||op==37?4:op==34||op==35||op==38||op==39?1:2;return r.nextInt((BUFFER-8)/size)*size;}
	static void restoreBase(List<Integer> w){w.add(lis(31,buffer>>>16));w.add(ori(31,31,buffer&0xffff));}

	/** A random program and the state it starts from. */
	static final class Program {int[] words;int[] gpr;long[] fpr;int cr,xer,fpscr,ctr;byte[] mem;boolean reservation;}
	/** Puts the program and its starting state into the CPU and memory. */
	static void load(Program p) throws Exception {
		put(code,p.words);memory.load(buffer,p.mem);
		System.arraycopy(p.gpr,0,cpu.r,0,32);System.arraycopy(p.fpr,0,cpu.f,0,32);
		cpu.cr=p.cr;cpu.xer=p.xer;cpu.fpscr=p.fpscr;cpu.ctr=p.ctr;cpu.reservation=p.reservation;
		cpu.lr=PpcCpu.RETURN_SENTINEL;cpu.pc=code;
	}
	static void randomProgram(Random r,int index,long seed) throws Exception {
		Program p=generate(r);if(p==null)return;
		int[] words=p.words;
		byte[][] after=new byte[2][];Throwable[] failed=new Throwable[2];
		int[][] gprAfter=new int[2][];long[][] fprAfter=new long[2][];int[][] special=new int[2][];
		for(int mode=0;mode<2;mode++){
			load(p);
			cpu.useJit(mode==1);
			try{runAt(code);}catch(Throwable t){failed[mode]=t;}
			gprAfter[mode]=cpu.r.clone();fprAfter[mode]=cpu.f.clone();special[mode]=new int[]{cpu.cr,cpu.xer,cpu.fpscr,cpu.ctr,cpu.lr,cpu.pc,cpu.reservation?1:0};
			after[mode]=memory.readBytes(buffer,BUFFER+64);
		}
		String explained=explain(p);
		if(explained==NAN_PAYLOAD){nanPayloads++;return;}
		String where="random program "+index+" (seed "+seed+")"+explained;
		if((failed[0]==null)!=(failed[1]==null))throw new AssertionError(where+": interpreter "+failed[0]+", JIT "+failed[1]+"\n"+listing(words));
		if(failed[0]!=null&&!String.valueOf(failed[0].getMessage()).equals(String.valueOf(failed[1].getMessage())))throw new AssertionError(where+": "+failed[0]+" / "+failed[1]);
		String[] names={"cr","xer","fpscr","ctr","lr","pc","reservation"};
		for(int i=0;i<32;i++)if(gprAfter[0][i]!=gprAfter[1][i])throw new AssertionError(where+": r"+i+" interpreter $"+Integer.toHexString(gprAfter[0][i])+" JIT $"+Integer.toHexString(gprAfter[1][i])+"\n"+listing(words));
		for(int i=0;i<names.length;i++)if(special[0][i]!=special[1][i])throw new AssertionError(where+": "+names[i]+" interpreter $"+Integer.toHexString(special[0][i])+" JIT $"+Integer.toHexString(special[1][i])+"\n"+listing(words));
		for(int i=0;i<32;i++){long a=fprAfter[0][i],b=fprAfter[1][i];
			if(a!=b&&!(Double.isNaN(Double.longBitsToDouble(a))&&Double.isNaN(Double.longBitsToDouble(b))))
				throw new AssertionError(where+": f"+i+" interpreter "+Long.toHexString(a)+" JIT "+Long.toHexString(b)+"\n"+listing(words));}
		if(!Arrays.equals(after[0],after[1])){int i=0;while(after[0][i]==after[1][i])i++;
			throw new AssertionError(where+": memory differs at buffer+"+i+"\n"+listing(words));}
	}
	/** explain's answer when the runs first part in the payload of a NaN that floating-point arithmetic made from two NaNs:
	 *  which of the two NaNs the result is depends on the order of the operands, which HotSpot may swap (Java leaves NaN
	 *  payloads open) - the interpreter's own result changes with the tier its code runs in. */
	static final String NAN_PAYLOAD="(NaN payload)";
	static int nanPayloads;
	/** Floating-point arithmetic of two or three operands (whose NaN result HotSpot may take from either NaN). */
	static boolean nanArithmetic(int op){
		if(op>>>26==59)return true;
		if(op>>>26!=63)return false;
		switch((op>>>1)&31){case 18:case 20:case 21:case 25:case 28:case 29:case 30:case 31:return true;default:return false;}
	}
	/** On a difference: the program again, the interpreter one instruction at a time against the JIT one region at a time
	 *  (with the regions compiled so far), and the first region whose result differs. */
	static String explain(Program p){
		try{
			java.lang.reflect.Method step=PpcCpu.class.getDeclaredMethod("step",int.class,int.class);step.setAccessible(true);
			load(p);cpu.useJit(false);
			List<int[]> refRegs=new ArrayList<int[]>();List<byte[]> refMem=new ArrayList<byte[]>();
			while(cpu.pc!=PpcCpu.RETURN_SENTINEL&&refRegs.size()<100000){refRegs.add(state());refMem.add(memory.readBytes(buffer,BUFFER+64));int at=cpu.pc;int op=memory.readLong(at);cpu.pc=at+4;step.invoke(cpu,op,at);}
			refRegs.add(state());refMem.add(memory.readBytes(buffer,BUFFER+64));
			load(p);cpu.useJit(true);
			List<long[]> refFprs=new ArrayList<long[]>();List<Integer> refOps=new ArrayList<Integer>();
			load(p);cpu.useJit(false); // again, for the raw FPR bits and the instructions run
			while(cpu.pc!=PpcCpu.RETURN_SENTINEL&&refFprs.size()<100000){refFprs.add(cpu.f.clone());int at=cpu.pc;int op=memory.readLong(at);refOps.add(op);cpu.pc=at+4;step.invoke(cpu,op,at);}
			refFprs.add(cpu.f.clone());refOps.add(0);
			load(p);cpu.useJit(true);
			int pos=0,from=-1,previous=0;
			for(int guard=0;guard<100000;guard++){
				int[] st=state();byte[] mem=memory.readBytes(buffer,BUFFER+64);
				int k=Math.min(pos,refRegs.size()-1);while(k>0&&refRegs.get(k)[0]!=cpu.pc)k--;
				if(!Arrays.equals(refFprs.get(k),cpu.f)){ // NaNs parted: from arithmetic on two NaNs since the last boundary?
					boolean nanOnly=true;for(int i=0;i<32;i++){long a=refFprs.get(k)[i],b=cpu.f[i];if(a!=b&&!(Double.isNaN(Double.longBitsToDouble(a))&&Double.isNaN(Double.longBitsToDouble(b))))nanOnly=false;}
					boolean arithmetic=false;for(int i=previous;i<k;i++)arithmetic|=nanArithmetic(refOps.get(i));
					if(nanOnly&&arithmetic&&Arrays.equals(refRegs.get(k),st)&&Arrays.equals(refMem.get(k),mem))return NAN_PAYLOAD;
				}
				previous=k;
				if(!Arrays.equals(refRegs.get(k),st)||!Arrays.equals(refMem.get(k),mem)){
					StringBuilder sb=new StringBuilder(String.format("%n  first difference at %08X, after the region from %08X:",cpu.pc,from));
					String[] names=names();int[] ref=refRegs.get(k);
					for(int i=0;i<ref.length;i++)if(ref[i]!=st[i])sb.append(String.format(" %s %08X/%08X",names[i],ref[i],st[i]));
					if(!Arrays.equals(refMem.get(k),mem)){int i=0;while(refMem.get(k)[i]==mem[i])i++;sb.append(" memory at buffer+"+i);}
					return sb.append(" (interpreter/JIT)").toString();}
				pos=k;
				if(cpu.pc==PpcCpu.RETURN_SENTINEL)return "\n  (no difference one region at a time)";
				from=cpu.pc;
				PpcJit.Code code=((PpcJit)cpu.jit).lookup(cpu.pc);
				cpu.jitStop=1<<30;
				int n=code!=null&&code!=PpcJit.NONE?code.run(cpu):-1;
				if(n>=0)pos+=n;
				else{if(n<-1)pos+=-2-n;do{int at=cpu.pc;int op=memory.readLong(at);cpu.pc=at+4;step.invoke(cpu,op,at);pos++;if(cpu.pc!=at+4)break;}while(true);}
			}
			return "";
		}catch(Throwable t){return "\n  (explain: "+t+")";}
	}
	/** pc, the GPRs, the FPRs (as two words), CR, XER, CTR, LR, FPSCR, the reservation. */
	static int[] state(){
		int[] s=new int[1+32+64+6];s[0]=cpu.pc;System.arraycopy(cpu.r,0,s,1,32);
		for(int i=0;i<32;i++){long f=cpu.f[i];if(Double.isNaN(Double.longBitsToDouble(f)))f=0x7ff8000000000000L;s[33+2*i]=(int)(f>>>32);s[34+2*i]=(int)f;}
		s[97]=cpu.cr;s[98]=cpu.xer;s[99]=cpu.ctr;s[100]=cpu.lr;s[101]=cpu.fpscr;s[102]=cpu.reservation?1:0;return s;
	}
	static String[] names(){String[] n=new String[103];n[0]="pc";for(int i=0;i<32;i++)n[1+i]="r"+i;for(int i=0;i<32;i++){n[33+2*i]="f"+i+"hi";n[34+2*i]="f"+i+"lo";}
		n[97]="cr";n[98]="xer";n[99]="ctr";n[100]="lr";n[101]="fpscr";n[102]="reservation";return n;}
	static Program generate(Random r){
		List<Integer> w=new ArrayList<Integer>();
		List<int[]> branches=new ArrayList<int[]>(); // {at, kind} patched later: forward branches over a few instructions
		List<Integer> starts=new ArrayList<Integer>(); // where each top-level group starts: the only places a branch may land
		int leaf=-1;
		int n=10+r.nextInt(80);
		for(int i=0;i<n;i++){
			starts.add(w.size());
			int k=r.nextInt(20);
			if(k==0&&i+3<n){ // a conditional or unconditional forward branch
				branches.add(new int[]{w.size(),r.nextInt(4)});w.add(0);
			}else if(k==1){ // a counted loop
				w.add(li(25,1+r.nextInt(5)));w.add(mtspr(9,25));
				int top=w.size();int body=1+r.nextInt(6);
				for(int j=0;j<body;j++)randomInstruction(r,w,true);
				int bo=r.nextInt(3)==0?(r.nextBoolean()?0:8):16; // bdnz, or bdnzf/bdnzt on a CR bit
				w.add(bc(bo,r.nextInt(32),4*(top-w.size()),0));
			}else if(k==2){w.add(-1);} // bl to the leaf (patched)
			else if(k==3){w.add(-2);w.add(-3);w.add(mtspr(9,24));w.add(0x4e800421);} // bctrl to the leaf: lis/ori r24 (patched), mtctr, bctrl
			else randomInstruction(r,w,false);
		}
		// return: LR may have been changed by the code (mtlr from random registers is not generated, but calls set it)
		starts.add(w.size());
		w.add(lis(26,0xffff));w.add(ori(26,26,0xfff0));w.add(mtspr(8,26));w.add(BLR);
		leaf=w.size();
		for(int j=0,count=1+r.nextInt(5);j<count;j++)randomInstruction(r,w,true);
		w.add(BLR);
		int[] words=new int[w.size()];
		for(int i=0;i<words.length;i++)words[i]=w.get(i);
		for(int[] br:branches){
			int at=br[0];int want=at+2+r.nextInt(8),target=leaf-4; // the next group start at or after want, never past the return sequence
			for(int st:starts)if(st>=want){target=Math.min(st,leaf-4);break;}
			int disp=4*(target-at);
			switch(br[1]){
				case 0:words[at]=b(disp,0);break;
				case 1:words[at]=bc(r.nextBoolean()?12:4,r.nextInt(32),disp,0);break; // bt / bf
				case 2:words[at]=bc(r.nextBoolean()?16:18,0,disp,0);break; // bdnz / bdz
				default:words[at]=bc(r.nextInt(32)&~1|((r.nextInt(32)&0x10)),r.nextInt(32),disp,0);break; // any BO
			}
		}
		for(int i=0;i<words.length;i++){
			if(words[i]==-1)words[i]=b(4*(leaf-i),1);
			else if(words[i]==-2){int a=code+4*leaf;words[i]=lis(24,a>>>16);words[i+1]=ori(24,24,a&0xffff);}
		}
		if(words.length>CODE_WORDS)return null;
		Program p=new Program();p.words=words;
		p.gpr=new int[32];for(int i=0;i<32;i++)p.gpr[i]=interesting(r);
		p.gpr[1]=stack+0x3ff00;p.gpr[31]=buffer;
		p.fpr=new long[32];for(int i=0;i<32;i++)p.fpr[i]=r.nextInt(8)==0?r.nextLong():Double.doubleToRawLongBits(interestingDouble(r));
		p.cr=r.nextInt();p.xer=r.nextInt()&0xe000007f;p.fpscr=r.nextInt()&0xfff7f0ff;p.ctr=interesting(r);
		p.mem=new byte[BUFFER+64];r.nextBytes(p.mem);
		p.reservation=r.nextBoolean();
		return p;
	}
	static String listing(int[] words){StringBuilder sb=new StringBuilder();for(int i=0;i<words.length;i++)sb.append(String.format("  %08X: %08X%n",code+4*i,words[i]));return sb.toString();}
}
