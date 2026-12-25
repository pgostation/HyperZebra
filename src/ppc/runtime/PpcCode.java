/**
 * The base class of compiled PowerPC code - the desktop's JIT regions ({@link PpcJit}: hidden classes) and the code an
 * export for the web compiled ahead of time ({@link PpcAot}: classes built into the page's player) - and the helpers that
 * code calls. A region runs from cpu.pc (one of its entries) and returns the instructions it ran, with every register back
 * in the CPU and pc where it stopped; -2-n when it stopped before an instruction the interpreter must run next (a failed
 * memory access, a taken trap); -1 when cpu.pc is not one of its entries (nothing changed).
 */
abstract class PpcCode {
	/** Where the code it was compiled from lies now, less where it lay when compiled (0 for the JIT's: compiled in place) */
	int base;
	abstract int run(PpcCpu cpu) throws M68kException;
	/** A new instance of the same code (ahead-of-time code placed a second time); null when it has none */
	PpcCode fresh(){return null;}

	/**
	 * Thrown out of a store by which the running region dropped its own code: its fault handler stops it before the store,
	 * and the interpreter does the store again (stores can be repeated) and runs the code as it is now.
	 */
	static final class Changed extends RuntimeException {
		private static final long serialVersionUID=1L;
		static final Changed INSTANCE=new Changed();
		private Changed(){super("compiled code changed under the running region",null,false,false);}
	}

	// ------------------------------------------------------------------ helpers called by the generated code

	static int mask(int mb,int me){int a=-1>>>mb,b=-1<<(31-me);return mb<=me?a&b:a|b;}
	/** Whether {@code target} holds a host gate (compiled code calls it in place, see {@link PpcCpu#jitGate}). */
	static boolean isGate(M68kMemory m,int target){
		if((target&3)!=0||m.physical(target)!=target||target>m.size()-4)return false;
		try{return m.readLong(target)>>>26==PpcCpu.GATE_OPCODE;}catch(M68kCpuException e){return false;}
	}
	static int cmps(int a,int b,int xer){return (a<b?8:a>b?4:2)|(xer>>>31);}
	static int cmpu(int a,int b,int xer){int c=Integer.compareUnsigned(a,b);return (c<0?8:c>0?4:2)|(xer>>>31);}
	static int cr0(int v,int xer){return (v<0?8:v>0?4:2)|(xer>>>31);}
	static boolean trap(int to,int a,int b){
		return (to&16)!=0&&a<b||(to&8)!=0&&a>b||(to&4)!=0&&a==b||(to&2)!=0&&Integer.compareUnsigned(a,b)<0||(to&1)!=0&&Integer.compareUnsigned(a,b)>0;
	}
	static int divw(int a,int b){boolean bad=b==0||a==Integer.MIN_VALUE&&b==-1;return bad?(a<0&&b==0?-1:0):a/b;}
	static int divwu(int a,int b){return b==0?0:Integer.divideUnsigned(a,b);}
	static int slw(int s,int b){int n=b&63;return n>31?0:s<<n;}
	static int srw(int s,int b){int n=b&63;return n>31?0:s>>>n;}
	static int sraw(int s,int b){int n=b&63;return n>31?s>>31:s>>n;}
	static int srawCa(int s,int b){int n=b&63;return (n>31?s<0:s<0&&n>0&&(s&((1<<n)-1))!=0)?1:0;}
	static int srawiCa(int s,int mask){return s<0&&(s&mask)!=0?1:0;}
	static double lfs(int bits){return Double.longBitsToDouble(PpcCpu.singleToDouble(bits));}
	static int stfs(double v){return PpcCpu.doubleToSingle(Double.doubleToRawLongBits(v));}
	static int low(double v){return (int)Double.doubleToRawLongBits(v);}
	static double frsp(double v){return Double.longBitsToDouble(PpcCpu.singleToDouble(PpcCpu.doubleToSingle(Double.doubleToRawLongBits(v))));}
	static double fneg(double v){return Double.longBitsToDouble(Double.doubleToRawLongBits(v)^0x8000000000000000L);}
	static double fabs(double v){return Double.longBitsToDouble(Double.doubleToRawLongBits(v)&0x7fffffffffffffffL);}
	static double fnabs(double v){return Double.longBitsToDouble(Double.doubleToRawLongBits(v)|0x8000000000000000L);}
	static double fctiw(double v,int mode){return Double.longBitsToDouble(0xfff8000000000000L|(PpcCpu.toInt(v,mode)&0xffffffffL));}
	static double mffs(int fpscr){return Double.longBitsToDouble(0xfff8000000000000L|(fpscr&0xffffffffL));}
	static int fcmp(double x,double y){return Double.isNaN(x)||Double.isNaN(y)?1:x<y?8:x>y?4:2;}
	/*
	 * The floating-point arithmetic (A-form) of the interpreter and of compiled code, with the PowerPC's NaN: a NaN result is
	 * frA's NaN, else frB's, else frC's (made quiet), else the default NaN 0x7ff8000000000000 (an invalid operation such as
	 * 0/0). The host's own NaN is not used: from two NaNs it depends on the operand order the host's instruction gets (HotSpot
	 * may swap a commutative one, so the same code gives another NaN once compiled), and its default NaN is negative on x86.
	 */
	static double fadd(double a,double b){double v=a+b;return v==v?v:nan(a,b,0);}
	static double fsub(double a,double b){double v=a-b;return v==v?v:nan(a,b,0);}
	static double fmul(double a,double c){double v=a*c;return v==v?v:nan(a,0,c);}
	static double fdiv(double a,double b){double v=a/b;return v==v?v:nan(a,b,0);}
	static double fsqrt(double b){double v=Math.sqrt(b);return v==v?v:nan(0,b,0);}
	static double fres(double b){double v=1.0/b;return v==v?v:nan(0,b,0);}
	static double frsqrte(double b){double v=1.0/Math.sqrt(b);return v==v?v:nan(0,b,0);}
	/** fmadd: a*c+b with one rounding; fmsub: a*c-b; fnmadd and fnmsub negate the result, but not a NaN (as the hardware) */
	static double fmadd(double a,double c,double b){double v=PpcHost.fma(a,c,b);return v==v?v:nan(a,b,c);}
	static double fmsub(double a,double c,double b){double v=PpcHost.fma(a,c,-b);return v==v?v:nan(a,b,c);}
	static double fnmadd(double a,double c,double b){double v=PpcHost.fma(a,c,b);return v==v?-v:nan(a,b,c);}
	static double fnmsub(double a,double c,double b){double v=PpcHost.fma(a,c,-b);return v==v?-v:nan(a,b,c);}
	/** The NaN result of an A-form instruction from its operands frA, frB, frC (0 for one it does not have) */
	static double nan(double a,double b,double c){
		long q=a!=a?Double.doubleToRawLongBits(a):b!=b?Double.doubleToRawLongBits(b):c!=c?Double.doubleToRawLongBits(c):0x7ff8000000000000L;
		return Double.longBitsToDouble(q|0x0008000000000000L);
	}
	static int mtfsf(int fpscr,int fm,int v){for(int i=0;i<8;i++)if((fm&(0x80>>>i))!=0){int m=0xf0000000>>>(4*i);fpscr=(fpscr&~m)|(v&m);}return fpscr;}
	/** FPSCR[FPRF] for the result {@code v} (PpcCpu.setFprf), when {@code pending}. */
	static int fprfIf(int fpscr,int pending,double v){
		if(pending==0)return fpscr;
		int c;
		if(Double.isNaN(v))c=0x11;else if(Double.isInfinite(v))c=v<0?0x09:0x05;
		else if(v==0)c=(Double.doubleToRawLongBits(v)<0)?0x12:0x02;
		else if(Math.abs(v)<Double.MIN_NORMAL)c=v<0?0x18:0x14;else c=v<0?0x08:0x04;
		return (fpscr&~0x0001f000)|(c<<12);
	}
	static void icbi(PpcCpu cpu,int ea){PpcCpu.Jit j=cpu.jit;if(j!=null)j.invalidate(ea&~31,32);}
}
