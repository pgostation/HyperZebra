import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;

/**
 * The 68K side of SaneMath: the FPU's FATANH and FLOG2 against BigDecimal's results (BigMath), and the quotient byte of FMOD and
 * FREM and SANE's FREMX for quotients too large for the division to give them; SANE's Compound and Annuity.
 */
public final class M68kFpuMathTest {
	private M68kFpuMathTest(){}
	static final double INF=Double.POSITIVE_INFINITY,NAN=Double.NaN;
	static final M68kMemory MEMORY=new M68kMemory();
	static final Mac68kApi API=new Mac68kApi(MEMORY);
	static final M68kCpu CPU=new M68kCpu(MEMORY,0x1000,API);
	static int data,numbers;

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
	static void same(double want,double got,String what){check(Double.doubleToLongBits(want)==Double.doubleToLongBits(got),what+": want "+want+" got "+got);}
	static void put(int p,double v) throws Exception {long b=Double.doubleToRawLongBits(v);MEMORY.writeLong(p,(int)(b>>>32));MEMORY.writeLong(p+4,(int)b);}

	/** FP1 := FP1 op FP0 (an operation of one operand takes FP0); D0 receives the FPSR. */
	static double fpu(int opmode,double source,double destination) throws Exception {
		int[] words={0xf210,0x5400,      // FMOVE.D (A0),FP0
			0xf228,0x5480,0x0008,        // FMOVE.D 8(A0),FP1
			0xf200,0x0080|opmode,        // Fop FP0,FP1
			0xf200,0xa800,               // FMOVE.L FPSR,D0
			0xf228,0x7480,0x0010,        // FMOVE.D FP1,16(A0)
			0x4e75};                     // RTS
		for(int i=0;i<words.length;i++)MEMORY.writeWord(0x10000+2*i,words[i]);
		put(data,source);put(data+8,destination);
		CPU.a[0]=data;CPU.a[7]=0x00fff000-4;MEMORY.writeLong(CPU.a[7],M68kCpu.RETURN_SENTINEL);
		CPU.run(0x10000);
		return Double.longBitsToDouble((long)MEMORY.readLong(data+16)<<32|MEMORY.readLong(data+20)&0xffffffffL);
	}
	/** Elems68K ($A9EC): the opword on top, the result, the number of periods, the rate (SANE.a's FCOMPOUND and FANNUITY). */
	static double financial(int op,double rate,double periods) throws Exception {
		int result=numbers,n=numbers+10,r=numbers+20;
		Sane68k.writeExtended(MEMORY,result,0);Sane68k.writeExtended(MEMORY,n,periods);Sane68k.writeExtended(MEMORY,r,rate);
		CPU.a[7]=0x00fff000-14;MEMORY.writeWord(CPU.a[7],op);MEMORY.writeLong(CPU.a[7]+2,result);MEMORY.writeLong(CPU.a[7]+6,n);MEMORY.writeLong(CPU.a[7]+10,r);
		check(API.handle(CPU,0xa9ec,0x4000)&&CPU.a[7]==0x00fff000,"Elems68K takes its three operands off the stack");
		return Sane68k.readExtended(MEMORY,result);
	}
	static double atanh(double x) throws Exception {return fpu(0x0d,x,0);}
	static double log2(double x) throws Exception {return fpu(0x16,x,0);}

	public static void main(String[] args) throws Exception {
		data=MEMORY.allocate(24,2);numbers=MEMORY.allocate(30,2);Random r=new Random(68881);
		// FATANH and FLOG2
		double[][] atanh={{0,0},{-0.0,-0.0},{1,INF},{-1,-INF},{1.5,NAN},{-INF,NAN},{NAN,NAN}},log2={{1,0},{0,-INF},{-0.0,-INF},{-1,NAN},{INF,INF},{NAN,NAN}};
		for(double[] p:atanh)same(p[1],atanh(p[0]),"FATANH "+p[0]);
		for(double[] p:log2)same(p[1],log2(p[0]),"FLOG2 "+p[0]);
		for(int n=-1074;n<=1023;n++)same(n,log2(Math.scalb(1.0,n)),"FLOG2 of 2^"+n);
		double worst=0;
		for(int n=0;n<300;n++){
			double x=n==0?1e-10:Math.scalb(r.nextDouble(),-r.nextInt(40))*(r.nextBoolean()?1:-1);
			double e=BigMath.ulps(atanh(x),BigMath.atanh(BigMath.big(x)));check(e<=2,"FATANH "+x+": "+e+" units of the last place off");worst=Math.max(worst,e);
			x=n%2==0?0.5+r.nextDouble():Math.scalb(1+r.nextDouble(),r.nextInt(2000)-1000);
			e=BigMath.ulps(log2(x),BigMath.log2(BigMath.big(x)));check(e<=2,"FLOG2 "+x+": "+e+" units of the last place off");worst=Math.max(worst,e);
		}
		System.out.printf("FATANH, FLOG2: at most %.2f units of the last place off%n",worst);

		// FMOD $21, FREM $25: the sign of the quotient and its low seven bits in the FPSR's bits 23-16; FREMX ($A9EB, opword $000C): in D0
		int extended=MEMORY.allocate(10,2),divisor=MEMORY.allocate(10,2);
		for(int n=0;n<2000;n++){
			double x=Math.scalb(1+r.nextDouble(),r.nextInt(120)-20),y=Math.scalb(1+r.nextDouble(),r.nextInt(20)-10);
			if(n%4==0){x=r.nextInt(1000);y=2*(1+r.nextInt(20));} // halves too
			if(n==1){x=1e17;y=3;}
			if(r.nextBoolean())x=-x;if(r.nextBoolean())y=-y;
			for(boolean nearest:new boolean[]{false,true}){
				BigDecimal q=BigMath.big(x).divide(BigMath.big(y),0,nearest?RoundingMode.HALF_EVEN:RoundingMode.DOWN);
				int low=q.abs().toBigInteger().intValue()&127;
				same(nearest?Math.IEEEremainder(x,y):x%y,fpu(nearest?0x25:0x21,y,x),(nearest?"FREM ":"FMOD ")+x+", "+y);
				int want=low|(q.signum()<0?0x80:0);
				check((CPU.d[0]>>>16&0xff)==want,"the quotient byte of "+x+" / "+y+(nearest?" to the nearest":" cut off")+": want "+want+" got "+(CPU.d[0]>>>16&0xff));
				if(nearest){
					Sane68k.writeExtended(MEMORY,extended,x);Sane68k.writeExtended(MEMORY,divisor,y);
					CPU.a[7]=0x00fff000-10;MEMORY.writeWord(CPU.a[7],0x000c);MEMORY.writeLong(CPU.a[7]+2,extended);MEMORY.writeLong(CPU.a[7]+6,divisor);
					check(API.handle(CPU,0xa9eb,0x4000),"FREMX is handled");
					same(Math.IEEEremainder(x,y),Sane68k.readExtended(MEMORY,extended),"FREMX "+x+", "+y);
					check((short)CPU.d[0]==(q.signum()<0?-low:low),"FREMX's quotient of "+x+" / "+y+": want "+(q.signum()<0?-low:low)+" got "+(short)CPU.d[0]);
				}
			}
		}
		System.out.println("FMOD, FREM, FREMX: the low seven bits of the quotient");

		// Compound $C014 and Annuity $C016, also with a rate so small that 1+rate loses most of it
		for(double rate:new double[]{0.1,0.005,1e-6,1e-10,3e-15,-0.02})for(double periods:new double[]{1,12,360,-7.5}){
			BigDecimal growth=BigMath.exp(BigMath.big(periods).multiply(BigMath.ln(BigMath.ONE.add(BigMath.big(rate)))));
			check(BigMath.ulps(financial(0xc014,rate,periods),growth)<=4,"Compound("+rate+", "+periods+") = "+financial(0xc014,rate,periods));
			BigDecimal value=BigMath.ONE.subtract(BigMath.ONE.divide(growth,BigMath.MC)).divide(BigMath.big(rate),BigMath.MC);
			check(BigMath.ulps(financial(0xc016,rate,periods),value)<=4,"Annuity("+rate+", "+periods+") = "+financial(0xc016,rate,periods));
		}
		same(5,financial(0xc016,0,5),"Annuity(0, 5)");same(1,financial(0xc014,0,5),"Compound(0, 5)");
		same(NAN,financial(0xc016,-2,2),"Annuity(-2, 2)");same(NAN,financial(0xc014,-2,2),"Compound(-2, 2)");
		System.out.println("Compound, Annuity: the digits of a small rate kept");
	}
}
