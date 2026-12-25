import java.io.ByteArrayOutputStream;

/**
 * The PowerPC interpreter (PpcCpu) instruction by instruction - integer arithmetic with carry and overflow, rotates and
 * shifts, compares and branches, the load/store forms (update, indexed, byte-reversed, multiple, string, reservation),
 * the condition register, the floating-point unit (arithmetic, fused multiply-add, conversions, raw NaN moves, FPSCR) -
 * plus calls from Java through transition vectors, the host gate, longjmp-style unwinding, and a PEF container built
 * by hand (pattern-initialized data, relocations against sections and imports, exports). Headless.
 */
public class PpcCpuTest {
	static M68kMemory memory;
	static PpcCpu cpu;
	static int code,data;
	static int lastGate=-1;

	// ---- a tiny assembler
	static int d(int op,int rt,int ra,int imm){return op<<26|rt<<21|ra<<16|(imm&0xffff);}
	static int x(int rt,int ra,int rb,int xo,int rc){return 31<<26|rt<<21|ra<<16|rb<<11|xo<<1|rc;}
	static int xo(int rt,int ra,int rb,int oe,int xo,int rc){return 31<<26|rt<<21|ra<<16|rb<<11|oe<<10|xo<<1|rc;}
	static int m(int op,int rs,int ra,int sh,int mb,int me,int rc){return op<<26|rs<<21|ra<<16|sh<<11|mb<<6|me<<1|rc;}
	static int bc(int bo,int bi,int disp,int aa,int lk){return 16<<26|bo<<21|bi<<16|(disp&0xfffc)|aa<<1|lk;}
	static int b(int disp,int lk){return 18<<26|(disp&0x03fffffc)|lk;}
	static int fa(int op,int d,int a,int b,int c,int xo,int rc){return op<<26|d<<21|a<<16|b<<11|c<<6|xo<<1|rc;}
	static int fx(int d,int a,int b,int xo,int rc){return 63<<26|d<<21|a<<16|b<<11|xo<<1|rc;}
	static final int BLR=0x4e800020,MFLR0=0x7c0802a6;
	static int addi(int rt,int ra,int v){return d(14,rt,ra,v);}
	static int li(int rt,int v){return addi(rt,0,v);}
	static int lis(int rt,int v){return d(15,rt,0,v);}
	static int ori(int ra,int rs,int v){return d(24,rs,ra,v);}

	/** Runs {@code words} (followed by blr) as a function from Java; r3.. from {@code args}; returns r3. */
	static int run(int[] words,int... args) throws Exception {
		for(int i=0;i<words.length;i++)memory.writeLong(code+4*i,words[i]);
		memory.writeLong(code+4*words.length,BLR);
		int tv=data;memory.writeLong(tv,code);memory.writeLong(tv+4,0x1234);
		return cpu.call(tv,args);
	}
	/** Runs {@code words}, then returns the CPU with its registers as the code left them (no restore). */
	static PpcCpu runRaw(int[] words,int... args) throws Exception {
		for(int i=0;i<words.length;i++)memory.writeLong(code+4*i,words[i]);
		memory.writeLong(code+4*words.length,BLR);
		for(int i=0;i<args.length;i++)cpu.r[3+i]=args[i];
		cpu.lr=PpcCpu.RETURN_SENTINEL;cpu.pc=code;
		cpu.run();
		return cpu;
	}
	static void eq(String what,long want,long got){if(want!=got)throw new AssertionError(what+": want $"+Long.toHexString(want)+" got $"+Long.toHexString(got));}
	static void eqd(String what,double want,double got){if(Double.compare(want,got)!=0&&Math.abs(want-got)>1e-12*Math.abs(want))throw new AssertionError(what+": want "+want+" got "+got);}

	public static void main(String[] args) throws Exception {
		memory=new M68kMemory(32*1024*1024,0x10000);
		cpu=new PpcCpu(memory,(c,index)->{lastGate=index;c.r[3]=index*2;});
		code=memory.allocate(0x10000,4);data=memory.allocate(0x10000,4);
		int stack=memory.allocate(0x40000,4);cpu.r[1]=stack+0x3ff00;

		integer();branches();loadsAndStores();conditionRegister();floating();callsAndGates();exceptions();pef();
		System.out.println("PpcCpuTest passed.");
	}

	static void integer() throws Exception {
		eq("add",7,run(new int[]{x(3,3,4,266,0)},3,4));
		eq("addi negative",-2,run(new int[]{addi(3,3,-5)},3));
		eq("addis",0x12340005,run(new int[]{d(15,3,3,0x1234)},5));
		eq("li with ra=0 ignores r0",42,run(new int[]{li(0,99),addi(3,0,42)}));
		eq("subf",-1,run(new int[]{x(3,4,3,40,0)},3,4)); // r3 = r3 - r4 = 3 - 4 (subf rt,ra,rb = rb - ra)
		eq("neg",5,run(new int[]{x(3,3,0,104,0)},-5));
		eq("mullw",-12,run(new int[]{x(3,3,4,235,0)},3,-4));
		eq("mulhw",-1,run(new int[]{x(3,3,4,75,0)},-3,4));
		eq("mulhwu",3,run(new int[]{x(3,3,4,11,0)},0xffffffff,4));
		eq("mulli",-30,run(new int[]{d(7,3,3,-10)},3));
		eq("divw",-3,run(new int[]{x(3,3,4,491,0)},-7,2));
		eq("divwu",0x7fffffff,run(new int[]{x(3,3,4,459,0)},0xfffffffe,2));
		// carries: addc sets CA, adde adds it; 64-bit add of 0x00000001_FFFFFFFF + 1
		eq("addc/adde",2,run(new int[]{x(5,4,5,10,0),x(3,3,7,138,0)},1,0xffffffff,1,0,0)); // r5 = r4+r6 (CA=1); r3 = r3+r7+CA
		eq("subfc/subfe borrow",0xffffffff,run(new int[]{x(5,6,4,8,0),x(3,7,3,136,0)},0,0,0,1,0)); // (r3:r4) - (r7:r6): 0:0 - 0:1 -> high word -1
		eq("addic CA",1,run(new int[]{d(12,5,3,1),li(3,0),x(3,3,3,202,0)},0xffffffff)); // addze r3 = 0 + CA
		eq("subfic",-5,run(new int[]{d(8,3,3,5)},10)); // 5 - 10
		eq("addme",4,run(new int[]{d(12,5,5,0),x(3,3,0,234,0)},5)); // CA=0 (0+0): r3 = 5 + 0 - 1
		// overflow and XER
		PpcCpu c=runRaw(new int[]{xo(3,3,4,1,266,1)},0x7fffffff,1); // addo. overflows
		eq("addo. result",0x80000000,c.r[3]);eq("XER OV|SO",0xc0000000,c.xer&0xc0000000);eq("CR0 LT|SO",0x9,c.cr>>>28);
		c.xer=0;
		// logical and extension
		eq("and",0x0f00,run(new int[]{x(3,3,4,28,0)},0xff00,0x0ff0));
		eq("andc",0xf000,run(new int[]{x(3,3,4,60,0)},0xff00,0x0ff0));
		eq("nor",~0xfff0,run(new int[]{x(3,3,4,124,0)},0xff00,0x0ff0));
		eq("eqv",~(0xff00^0x0ff0),run(new int[]{x(3,3,4,284,0)},0xff00,0x0ff0));
		eq("nand",~0x0f00,run(new int[]{x(3,3,4,476,0)},0xff00,0x0ff0));
		eq("orc",0xff00|~0x0ff0,run(new int[]{x(3,3,4,412,0)},0xff00,0x0ff0));
		eq("andi.",0x34,run(new int[]{d(28,3,3,0x00ff)},0x1234));
		eq("andis.",0x12340000,run(new int[]{d(29,3,3,0xffff)},0x12345678));
		eq("xoris",0xedcb5678,run(new int[]{d(27,3,3,0xffff)},0x12345678));
		eq("extsb",-128,run(new int[]{x(3,3,0,954,0)},0x80));
		eq("extsh",-32768,run(new int[]{x(3,3,0,922,0)},0x8000));
		eq("cntlzw",8,run(new int[]{x(3,3,0,26,0)},0x00ff0000));
		eq("cntlzw 0",32,run(new int[]{x(3,3,0,26,0)},0));
		// rotates and shifts
		eq("rlwinm extract",0x34,run(new int[]{m(21,3,3,16,24,31,0)},0x12345678)); // (x rotl 16) & 0xff = byte 2
		eq("rlwinm slwi",0x23456780,run(new int[]{m(21,3,3,4,0,27,0)},0x12345678));
		eq("rlwinm wrap mask",0xf000000f,run(new int[]{m(21,3,3,0,28,3,0)},0xffffffff));
		eq("rlwimi",0x12ab5678,run(new int[]{m(20,4,3,16,8,15,0)},0x12345678,0x000000ab)); // insert r4's low byte at bits 8-15
		eq("rlwnm",0x34567812,run(new int[]{m(23,3,3,4,0,31,0)},0x12345678,8)); // rotate by r4 (field sh = rb)
		eq("slw",0x34567800,run(new int[]{x(3,3,4,24,0)},0x12345678,8));
		eq("slw 32+",0,run(new int[]{x(3,3,4,24,0)},0x12345678,40));
		eq("srw",0x00123456,run(new int[]{x(3,3,4,536,0)},0x12345678,8));
		eq("sraw",0xfff12345,run(new int[]{x(3,3,4,792,0)},0xf1234567,8));
		c=runRaw(new int[]{x(3,3,1,824,0)},-5);eq("srawi -5>>1",-3,c.r[3]);eq("srawi CA (1 shifted out)",1,(c.xer>>>29)&1);
		c=runRaw(new int[]{x(3,3,1,824,0)},-4);eq("srawi -4>>1",-2,c.r[3]);eq("srawi no CA",0,(c.xer>>>29)&1);
	}

	static void branches() throws Exception {
		// count down with bdnz: r3 = 10 iterations of +3
		eq("bdnz loop",30,run(new int[]{li(4,10),x(4,9,0,467,0)|0,li(3,0),addi(3,3,3),bc(16,0,-4,0,0)}));
		// cmpwi + blt taken / not taken
		eq("blt taken",1,run(new int[]{d(11,0,3,5),li(3,0),bc(12,0,12,0,0),li(3,2),BLR,li(3,1)},4));
		eq("blt not taken",2,run(new int[]{d(11,0,3,5),li(3,0),bc(12,0,12,0,0),li(3,2),BLR,li(3,1)},6));
		// unsigned compare: 0xffffffff > 1 unsigned
		eq("cmplw",1,run(new int[]{x(0,3,4,32,0),li(3,0),bc(12,1,12,0,0),BLR,BLR,li(3,1)},0xffffffff,1));
		// bl / blr through LR with mflr/mtlr, b forward
		eq("bl/blr",77,run(new int[]{MFLR0,b(16,1),0x7c0803a6,BLR,0,li(3,77),BLR})); // mflr r0; bl +12 -> li 77; blr back; mtlr r0; blr
		// bctr through CTR
		int target=code+20;
		eq("bctr",5,run(new int[]{lis(4,(target+0x8000)>>>16),addi(4,4,target),x(4,9,0,467,0),0x4e800420,li(3,1),li(3,5)}));
	}

	static void loadsAndStores() throws Exception {
		int p=data+0x100;
		memory.writeLong(p,0x11223344);memory.writeLong(p+4,0x8899aabb);
		eq("lwz",0x11223344,run(new int[]{d(32,3,3,0)},p));
		eq("lhz",0x8899,run(new int[]{d(40,3,3,4)},p));
		eq("lha",(short)0x8899,run(new int[]{d(42,3,3,4)},p));
		eq("lbz",0x33,run(new int[]{d(34,3,3,2)},p));
		eq("lwzu updates",p+4,run(new int[]{d(33,4,3,4),addi(3,3,0)},p));
		eq("lwzx",0x8899aabb,run(new int[]{x(3,3,4,23,0)},p,4));
		eq("lwbrx",0x44332211,run(new int[]{x(3,0,3,534,0)},p));
		eq("lhbrx",0x2211,run(new int[]{x(3,0,3,790,0)},p));
		run(new int[]{x(4,0,3,662,0)},p+8,0x01020304);eq("stwbrx",0x04030201,memory.readLong(p+8));
		run(new int[]{d(36,4,3,0x10),d(44,4,3,0x14),d(38,4,3,0x16)},p,0xcafebabe);
		eq("stw",0xcafebabe,memory.readLong(p+0x10));eq("sth/stb",0xbabebe00,memory.readLong(p+0x14)&0xffffff00);
		eq("stwu updates",p-8,run(new int[]{d(37,4,3,-8)},p,0x55)); // r3 = p-8
		eq("unaligned lwz",0x22334488,run(new int[]{d(32,3,3,1)},p));
		// lmw / stmw: r29..r31
		memory.writeLong(p+0x20,1);memory.writeLong(p+0x24,2);memory.writeLong(p+0x28,3);
		PpcCpu c=runRaw(new int[]{d(46,29,3,0x20)},p);eq("lmw",6,c.r[29]+c.r[30]+c.r[31]);
		c.r[29]=7;c.r[30]=8;c.r[31]=9;runRaw(new int[]{d(47,29,3,0x30)},p);eq("stmw",9,memory.readLong(p+0x38));
		// string instructions: lswi r5,r3,6 (6 bytes into r5,r6), stswi r5,r4,6
		for(int i=0;i<8;i++)memory.writeByte(p+0x40+i,0x61+i);
		c=runRaw(new int[]{x(5,3,6,597,0),x(5,4,6,725,0)},p+0x40,p+0x50);
		eq("lswi r5",0x61626364,c.r[5]);eq("lswi r6 (partial)",0x65660000,c.r[6]);eq("stswi",0x61626364,memory.readLong(p+0x50));eq("stswi tail",0x6566,memory.readWord(p+0x54));
		// lswx / stswx with the byte count in XER
		c.xer=5;c=runRaw(new int[]{x(7,0,3,533,0)},p+0x40);eq("lswx",0x65000000,c.r[8]);c.xer=0;
		// lwarx / stwcx.
		c=runRaw(new int[]{x(4,0,3,20,0),addi(4,4,1),x(4,0,3,150,1)},p+0x60);eq("stwcx. stored",1,memory.readLong(p+0x60));eq("stwcx. CR0 EQ",2,(c.cr>>>28)&2);
		// dcbz clears a 32-byte block (aligned down)
		int z=(data+0x200)&~31;for(int i=0;i<32;i+=4)memory.writeLong(z+i,-1);run(new int[]{x(0,3,4,1014,0)},z,5);eq("dcbz",0,memory.readLong(z+28));
	}

	static void conditionRegister() throws Exception {
		PpcCpu c=runRaw(new int[]{0x7c6ff120},0x12345678); // mtcrf 0xff,r3 (mtcr)
		eq("mtcr",0x12345678,c.cr);
		c=runRaw(new int[]{0x7c600026}); // mfcr r3
		eq("mfcr",0x12345678,c.r[3]);
		c.cr=0;c=runRaw(new int[]{d(11,4<<2,3,0),0x4c000000|(0<<23)|(4<<18)}, -1); // cmpwi cr4,r3,0 ; mcrf cr0,cr4
		eq("mcrf",8,c.cr>>>28);
		c.cr=0x80000000;c=runRaw(new int[]{0x4c000000|(2<<21)|(0<<16)|(1<<11)|(449<<1)}); // cror 2,0,1
		eq("cror",0xa0000000,c.cr);
		c.cr=0x80000000;c=runRaw(new int[]{0x4c000000|(3<<21)|(0<<16)|(0<<11)|(193<<1)}); // crxor 3,0,0 = 0
		eq("crxor",0x80000000,c.cr);
		c.xer=0xe0000000;c=runRaw(new int[]{0x7f800400}); // mcrxr cr7
		eq("mcrxr",0xe,c.cr&15);eq("mcrxr clears XER",0,c.xer>>>28);
	}

	static int fpScratch(){return data+0x800;}
	static void setD(int at,double v) throws Exception {long b=Double.doubleToRawLongBits(v);memory.writeLong(at,(int)(b>>>32));memory.writeLong(at+4,(int)b);}
	static double getD(int at) throws Exception {return Double.longBitsToDouble(((long)memory.readLong(at)<<32)|(memory.readLong(at+4)&0xffffffffL));}
	static void floating() throws Exception {
		int p=fpScratch();
		setD(p,1.5);setD(p+8,2.25);
		// lfd f1,0(r3); lfd f2,8(r3); fadd f3,f1,f2; stfd f3,16(r3)
		run(new int[]{d(50,1,3,0),d(50,2,3,8),fa(63,3,1,2,0,21,0),d(54,3,3,16)},p);eqd("fadd",3.75,getD(p+16));
		run(new int[]{d(50,1,3,0),d(50,2,3,8),fa(63,3,1,0,2,25,0),d(54,3,3,16)},p);eqd("fmul",3.375,getD(p+16));
		run(new int[]{d(50,1,3,0),d(50,2,3,8),fa(63,3,2,1,0,18,0),d(54,3,3,16)},p);eqd("fdiv",1.5,getD(p+16));
		run(new int[]{d(50,1,3,0),d(50,2,3,8),fa(63,3,1,2,1,29,0),d(54,3,3,16)},p);eqd("fmadd",1.5*1.5+2.25,getD(p+16));
		run(new int[]{d(50,1,3,0),d(50,2,3,8),fa(63,3,1,2,1,30,0),d(54,3,3,16)},p);eqd("fnmsub",-(1.5*1.5-2.25),getD(p+16));
		run(new int[]{d(50,1,3,0),d(50,2,3,8),fa(59,3,1,2,0,21,0),d(54,3,3,16)},p);eqd("fadds",3.75,getD(p+16));
		setD(p,0.1);run(new int[]{d(50,1,3,0),fx(3,0,1,12,0),d(54,3,3,16)},p);eqd("frsp",(double)0.1f,getD(p+16));
		// fctiwz / fctiw (round to nearest even) and stfiwx
		setD(p,-2.7);run(new int[]{d(50,1,3,0),fx(2,0,1,15,0),x(2,0,4,983,0)},p,p+24);eq("fctiwz",-2,memory.readLong(p+24));
		setD(p,2.5);run(new int[]{d(50,1,3,0),fx(2,0,1,14,0),x(2,0,4,983,0)},p,p+24);eq("fctiw nearest even",2,memory.readLong(p+24));
		setD(p,1e20);run(new int[]{d(50,1,3,0),fx(2,0,1,15,0),x(2,0,4,983,0)},p,p+24);eq("fctiwz saturates",0x7fffffff,memory.readLong(p+24));
		// lfs/stfs round trip, lfs of a signalling NaN keeps its payload through lfd/stfd moves
		memory.writeLong(p,Float.floatToRawIntBits(3.25f));run(new int[]{d(48,1,3,0),d(52,1,3,4)},p);eq("lfs/stfs",Float.floatToRawIntBits(3.25f),memory.readLong(p+4));
		memory.writeLong(p,0x7ff00000);memory.writeLong(p+4,0x00000001); // a signalling NaN as data
		run(new int[]{d(50,1,3,0),fx(3,0,1,72,0),d(54,3,3,8)},p);eq("fmr keeps NaN bits hi",0x7ff00000,memory.readLong(p+8));eq("fmr keeps NaN bits lo",1,memory.readLong(p+12));
		// fneg / fabs on bits
		setD(p,-0.0);run(new int[]{d(50,1,3,0),fx(2,0,1,264,0),d(54,2,3,8)},p);eq("fabs -0",0,memory.readLong(p+8));
		// fcmpu into cr1 and a branch on it
		setD(p,1.0);setD(p+8,2.0);eq("fcmpu lt",1,run(new int[]{d(50,1,3,0),d(50,2,3,8),fx(1<<2,1,2,0,0),li(3,0),bc(12,4,8,0,0),BLR,li(3,1)},p));
		// fsel: f1 >= 0 ? f2 : f3
		setD(p,-1.0);setD(p+8,10.0);setD(p+16,20.0);
		run(new int[]{d(50,1,3,0),d(50,2,3,8),d(50,3,3,16),fa(63,4,1,3,2,23,0),d(54,4,3,24)},p);eqd("fsel negative",20.0,getD(p+24));
		// mffs / mtfsfi rounding mode then fctiw rounds up
		setD(p,2.1);run(new int[]{0xfc00010c|(7<<23)|(2<<12),d(50,1,3,0),fx(2,0,1,14,0),x(2,0,4,983,0),0xfc00010c|(7<<23)|(0<<12)},p,p+24);eq("fctiw round up",3,memory.readLong(p+24));
		// the magic-number int->double conversion compilers use: (0x43300000_80000000 + i) - 0x43300000_80000000
		memory.writeLong(p,0x43300000);memory.writeLong(p+4,0x80000000^(-7));memory.writeLong(p+8,0x43300000);memory.writeLong(p+12,0x80000000);
		run(new int[]{d(50,1,3,0),d(50,2,3,8),fa(63,3,1,2,0,20,0),d(54,3,3,16)},p);eqd("int to double trick",-7.0,getD(p+16));
	}

	static void callsAndGates() throws Exception {
		// the host gate: opcode 1 with the routine number, continues at LR
		eq("gate",46,run(new int[]{MFLR0,0x04000000|23}));
		eq("gate index",23,lastGate);
		// call() restores the interrupted registers; arguments beyond eight come from the parameter area
		cpu.r[31]=0x5555;
		eq("ninth argument",9,run(new int[]{d(32,3,1,24+4*8)},1,2,3,4,5,6,7,8,9));
		eq("registers restored",0x5555,cpu.r[31]);
		// longjmp-style unwinding: an Unwind thrown by a native at a deeper level resumes the level it names
		final int[] level={0};
		PpcCpu c2=new PpcCpu(memory,(c,index)->{
			if(index==1){level[0]=c.nestingDepth();int tv=data+0x40;memory.writeLong(tv,code+0x400);c.call(tv);} // nested call
			else if(index==2){final int target=level[0];throw new PpcCpu.Unwind(target,()->{c.r[3]=99;c.pc=c.lr;});} // longjmp out of the nested level
		});
		c2.r[1]=cpu.r[1];
		memory.writeLong(code+0x400,0x04000000|2);memory.writeLong(code+0x404,BLR);
		memory.writeLong(code+0x300,0x04000000|1);memory.writeLong(code+0x304,BLR);
		int tv=data+0x48;memory.writeLong(tv,code+0x300);
		eq("unwind to the outer level",99,c2.call(tv));
	}

	/**
	 * Machine exceptions for an InstallExceptionHandler handler (MachineExceptions.h records): a trap taken, an illegal
	 * instruction and a store into a protected page reach it with the excepting PC; the registers it leaves in the records
	 * are the ones execution goes on with. Without a handler a trap is ignored and a protected page written, as before.
	 */
	static void exceptions() throws Exception {
		int h=code+0x800,htv=data+0x80;
		int[] handler={d(32,4,3,0),d(32,5,3,4),d(32,6,5,20),addi(6,6,4),d(36,6,5,20), // kind; machineState->PC += 4
			d(32,7,3,8),li(8,77),d(36,8,7,31*8+4),d(36,4,7,30*8+4), // registerImage: r31 = 77, r30 = kind
			d(32,9,3,16),d(32,9,9,4),d(36,9,7,29*8+4),li(3,0),BLR}; // r29 = memoryInfo->theAddress; noErr
		for(int i=0;i<handler.length;i++)memory.writeLong(h+4*i,handler[i]);
		memory.writeLong(htv,h);memory.writeLong(htv+4,0);
		int sp=cpu.r[1];
		cpu.exceptionHandler=htv;
		try{
			PpcCpu c=runRaw(new int[]{li(31,0),d(3,31,0,0),li(3,5)}); // twi 31,r0,0: always
			eq("trap: handler ran",77,c.r[31]);eq("trap kind",2,c.r[30]);eq("trap: stepped over",5,c.r[3]);eq("trap: r1 kept",sp,c.r[1]);
			c=runRaw(new int[]{li(31,0),0x0000000b,li(3,6)}); // opcode 0: an illegal instruction
			eq("illegal: handler ran",77,c.r[31]);eq("illegal kind",1,c.r[30]);eq("illegal: stepped over",6,c.r[3]);
			int page=(data+0x2fff)&~0xfff;memory.writeLong(page+8,0x1111);
			memory.protect(page,0x1000,true);
			c=runRaw(new int[]{li(31,0),lis(4,page>>>16),ori(4,4,page&0xffff),li(5,0x2222),d(36,5,4,8),li(3,7)}); // stw r5,8(r4)
			eq("protected: handler ran",77,c.r[31]);eq("readOnlyMemoryException",6,c.r[30]);eq("faulting address",page+8,c.r[29]);
			eq("protected: not written",0x1111,memory.readLong(page+8));eq("protected: went on",7,c.r[3]);
			cpu.exceptionHandler=0;
			c=runRaw(new int[]{li(31,0),d(3,31,0,0),lis(4,page>>>16),ori(4,4,page&0xffff),li(5,0x2222),d(36,5,4,8),li(3,8)});
			eq("no handler: trap ignored",0,c.r[31]);eq("no handler: page written",0x2222,memory.readLong(page+8));eq("no handler: went on",8,c.r[3]);
			memory.protect(page,0x1000,false);
		}finally{cpu.exceptionHandler=0;cpu.r[1]=sp;}
		// a transition vector whose code address carries tag bits (Macintosh Common Lisp): bctr ignores the low two bits
		memory.writeLong(code+0xa00,li(3,42));memory.writeLong(code+0xa04,BLR);
		int tv=data+0xa0;memory.writeLong(tv,code+0xa00+2);memory.writeLong(tv+4,0);
		eq("tagged TVector",42,cpu.call(tv));
	}

	/** A PEF container built by hand: a code section, a pattern-initialized data section with a TVector and a pointer, one import. */
	static void pef() throws Exception {
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		byte[] codeSection=new byte[16];
		int[] codeWords={0x3860002a,BLR,0,0};for(int i=0;i<4;i++)put(codeSection,4*i,codeWords[i]); // li r3,42; blr
		// data: [0] TVector {code+0, data+0} [8] pointer to data+16 [12] import slot, [16..31] "abc..." via pattern ops
		ByteArrayOutputStream pat=new ByteArrayOutputStream();
		pat.write((1<<5)|16); // blockCopy 16 bytes
		byte[] first=new byte[16];put(first,0,0);put(first,4,0);put(first,8,16);put(first,12,0);pat.write(first,0,16);
		pat.write((2<<5)|4);pat.write(3);pat.write(new byte[]{'a','b','c','d'},0,4); // repeatedBlock of 4 bytes, 3+1 times
		pat.write((0<<5)|0);pat.write(0x81);pat.write(0x00); // zero, count 128 as an argument (0x81 0x00)
		byte[] patData=pat.toByteArray();
		// loader: 1 library "Lib" with 1 symbol "imp" (TVector), relocations for section 1, export "main" and "data"
		ByteArrayOutputStream strings=new ByteArrayOutputStream();
		int libName=strings.size();strings.write("Lib\0".getBytes(),0,4);
		int impName=strings.size();strings.write("imp\0".getBytes(),0,4);
		int mainName=strings.size();strings.write("main".getBytes(),0,4);
		int dataName=strings.size();strings.write("data".getBytes(),0,4);
		// relocation instructions for section 1: RelocTVector8 x1 (code, data), RelocBySectD x1 (the pointer), RelocSmByImport 0
		short[] relocs={(short)(0x4000|(3<<9)|0),(short)(0x4000|(1<<9)|0),(short)(0x6000|(0<<9)|0)};
		int loaderHeader=56,libs=24,syms=4,relocHdr=12;
		int relocInstrOffset=loaderHeader+libs+syms+relocHdr;
		int stringsOffset=relocInstrOffset+relocs.length*2;
		int hashOffset=(stringsOffset+strings.size()+3)&~3;
		int hashPower=0;int exportCount=2;
		ByteArrayOutputStream loader=new ByteArrayOutputStream();
		byte[] lh=new byte[56];
		put(lh,0,0);put(lh,4,0); // main: section 0? use export instead: main section -1
		put(lh,0,-1);put(lh,8,-1);put(lh,16,-1);
		put(lh,24,1);put(lh,28,1);put(lh,32,1);put(lh,36,relocInstrOffset);put(lh,40,stringsOffset);put(lh,44,hashOffset);put(lh,48,hashPower);put(lh,52,exportCount);
		loader.write(lh,0,56);
		byte[] lib=new byte[24];put(lib,0,libName);put(lib,12,1);put(lib,16,0);loader.write(lib,0,24);
		byte[] sym=new byte[4];put(sym,0,(Pef.CLASS_TVECTOR<<24)|impName);loader.write(sym,0,4);
		byte[] rh=new byte[12];rh[0]=0;rh[1]=1;put(rh,4,relocs.length);put(rh,8,0);loader.write(rh,0,12);
		for(short r:relocs){loader.write(r>>>8);loader.write(r);}
		loader.write(strings.toByteArray(),0,strings.size());
		while(loader.size()<hashOffset)loader.write(0);
		byte[] hash=new byte[4];put(hash,0,(exportCount<<18)|0);loader.write(hash,0,4);
		byte[] keys=new byte[8];put(keys,0,(4<<16));put(keys,4,(4<<16));loader.write(keys,0,8);
		byte[] exp=new byte[20];put(exp,0,(Pef.CLASS_TVECTOR<<24)|mainName);put(exp,4,0);exp[8]=0;exp[9]=1;put(exp,10,(Pef.CLASS_DATA<<24)|dataName);put(exp,14,16);exp[18]=0;exp[19]=1;
		loader.write(exp,0,20);
		byte[] loaderSection=loader.toByteArray();
		// container: header + 3 section headers, then the section contents
		int headers=40+3*28;
		int codeOff=headers,dataOff=codeOff+codeSection.length,loaderOff=(dataOff+patData.length+3)&~3;
		byte[] c=new byte[loaderOff+loaderSection.length];
		put(c,0,0x4a6f7921);put(c,4,0x70656666);put(c,8,0x70777063);put(c,12,1);c[32]=0;c[33]=3;c[34]=0;c[35]=2;
		int h=40;put(c,h+8,16);put(c,h+12,16);put(c,h+16,16);put(c,h+20,codeOff);c[h+24]=0;c[h+26]=4;
		h+=28;put(c,h+8,160);put(c,h+12,16+16+128);put(c,h+16,patData.length);put(c,h+20,dataOff);c[h+24]=2;c[h+26]=4;
		h+=28;put(c,h+16,loaderSection.length);put(c,h+20,loaderOff);c[h+24]=4;
		System.arraycopy(codeSection,0,c,codeOff,codeSection.length);System.arraycopy(patData,0,c,dataOff,patData.length);System.arraycopy(loaderSection,0,c,loaderOff,loaderSection.length);
		Pef pef=new Pef(c,0,c.length);
		eq("libraries",1,pef.libraries.size());eq("import name","imp".equals(pef.symbols.get(0).name)?1:0,1);
		final int importAddress=0x00abc000;
		Pef.Instance in=pef.instantiate(memory,(size,align)->memory.allocate(size,4),(l,s,i)->importAddress);
		int codeAt=in.sectionAddress[0],dataAt=in.sectionAddress[1];
		eq("TVector code relocated",codeAt,memory.readLong(dataAt));
		eq("TVector TOC relocated",dataAt,memory.readLong(dataAt+4));
		eq("pointer relocated",dataAt+16,memory.readLong(dataAt+8));
		eq("import bound",importAddress,memory.readLong(dataAt+12));
		eq("repeated block",0x61626364,memory.readLong(dataAt+16+12));
		eq("zero run",0,memory.readLong(dataAt+16+16+100));
		java.util.Map<String,Pef.Export> ex=pef.exportMap();
		eq("export main",dataAt,in.exportValue(ex.get("main")));
		eq("export data",dataAt+16,in.exportValue(ex.get("data")));
		eq("call the exported TVector",42,cpu.call(in.exportValue(ex.get("main"))));
	}
	static void put(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
}
