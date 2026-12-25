import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.DoubleUnaryOperator;
import java.util.function.UnaryOperator;

/**
 * MathLib's functions (PpcMathLib, SaneMath) called as a PowerPC program calls them: their results against BigDecimal's
 * (BigMath) over the whole range, in units of the last place; what zeros, infinities, NaNs and arguments outside the domain
 * answer ("Inside Macintosh: PowerPC Numerics", chapters 6, 9 and 10); the functions that store a second result; the
 * conversions to and from the 68K's 80-bit format; rounding in the program's direction; compound and annuity.
 */
public final class PpcMathLibTest {
	private PpcMathLibTest(){}
	static final double INF=Double.POSITIVE_INFINITY,NAN=Double.NaN,MIN=Double.MIN_VALUE,MAX=Double.MAX_VALUE;

	static double d(PpcCarbonHarness h,String name,double... x) throws Exception {
		h.rt.cpu.call(h.rt.nativeSymbol("MathLib",name,Pef.CLASS_TVECTOR,false),new int[2*x.length],x);return h.lastDouble();
	}
	/** With a pointer (or an integer) behind the doubles, which take two integer slots each. */
	static double dp(PpcCarbonHarness h,String name,int last,double... x) throws Exception {
		int[] slots=new int[2*x.length+1];slots[2*x.length]=last;
		h.rt.cpu.call(h.rt.nativeSymbol("MathLib",name,Pef.CLASS_TVECTOR,false),slots,x);return h.lastDouble();
	}
	static int i(PpcCarbonHarness h,String name,double x) throws Exception {return h.rt.cpu.call(h.rt.nativeSymbol("MathLib",name,Pef.CLASS_TVECTOR,false),new int[2],new double[]{x});}
	/** The same double, a zero's sign included (any NaN is as good as another). */
	static void same(PpcCarbonHarness h,String what,double want,double got){h.check(what+": want "+want+" got "+got,Double.doubleToLongBits(want)==Double.doubleToLongBits(got));}
	/** {@code name}(x) for pairs of x and the result, exactly. */
	static void exact(PpcCarbonHarness h,String name,double... pairs) throws Exception {for(int k=0;k<pairs.length;k+=2)same(h,name+"("+pairs[k]+")",pairs[k+1],d(h,name,pairs[k]));}

	/** The largest error of {@code name} at the points, in units of the last place: no more than {@code most}. */
	static void near(PpcCarbonHarness h,String name,double most,UnaryOperator<BigDecimal> right,double[]... points) throws Exception {
		double worst=0,at=0;int n=0;
		for(double[] some:points)for(double x:some){
			double got=d(h,name,x);BigDecimal want=right.apply(BigMath.big(x));double e=BigMath.ulps(got,want);n++;
			if(!(e<=worst)){worst=e;at=x;}
			h.check(name+"("+x+") = "+got+", "+e+" units off "+want.round(new java.math.MathContext(20)),e<=most);
		}
		System.out.printf("%-7s %4d points, at most %.2f units of the last place off (at %s)%n",name,n,worst,at);
	}
	static double[] at(double... x){return x;}
	static final Random RANDOM=new Random(20261215);
	static double[] between(int n,double low,double high){double[] r=new double[n];for(int k=0;k<n;k++)r[k]=low+(high-low)*RANDOM.nextDouble();return r;}
	/** Points of every size from 2^low to 2^high, of both signs if asked. */
	static double[] sizes(int n,int low,int high,boolean both){
		double[] r=new double[n];
		for(int k=0;k<n;k++){r[k]=Math.scalb(1+RANDOM.nextDouble(),low+RANDOM.nextInt(high-low));if(both&&RANDOM.nextBoolean())r[k]=-r[k];}
		return r;
	}
	static double[] map(double[] x,DoubleUnaryOperator f){double[] r=new double[x.length];for(int k=0;k<x.length;k++)r[k]=f.applyAsDouble(x[k]);return r;}

	static void accuracy(PpcCarbonHarness h) throws Exception {
		near(h,"asinh",2,BigMath::asinh,at(-1e10,1e200,-1e200,MAX,1e-10,0x1p-28,0x1p28,Math.nextUp(0x1p28),1,-1),between(100,-3,3),sizes(200,-60,1023,true));
		near(h,"acosh",2,BigMath::acosh,at(Math.nextUp(1.0),1+0x1p-40,1e200,MAX,0x1p28,Math.nextUp(0x1p28),2),between(100,1,3),map(sizes(80,-52,0,false),x->1+x),sizes(80,1,1023,false));
		near(h,"atanh",2,BigMath::atanh,at(1e-10,-1e-10,0x1p-28,0.5,Math.nextDown(1.0),-Math.nextDown(1.0)),between(150,-1,1),sizes(100,-60,0,true),map(sizes(50,-52,-1,false),x->1-x));
		near(h,"log2",2,BigMath::log2,at(MIN,3*MIN,Double.MIN_NORMAL,MAX,Math.nextUp(1.0),Math.nextDown(1.0),3,10,1000,1e-300),between(150,0.4,2.5),sizes(150,-1074,1024,false));
		near(h,"exp2",1.5,BigMath::exp2,at(0.5,-0.5,1e-10,1023.999,-1021.5,-1073.5,1/3.0),between(150,-1074,1024));
		near(h,"erf",2,BigMath::erf,at(1e-10,-1e-300,0.5,Math.nextDown(0.5),-0.5,1,-1,2,5.9,6,30),between(150,-6,6),sizes(60,-60,-1,true));
		near(h,"erfc",4,BigMath::erfc,at(1e-10,-1e-10,0.5,Math.nextDown(0.5),-0.5,1,5,10,-3,26.5,27.2,27.3,2*Math.PI,Math.nextDown(2*Math.PI)),between(150,-6,6),between(100,6,27.3));
		near(h,"gamma",6,BigMath::gamma,at(0.5,-0.5,1.5,-1.5,2.5,Math.nextUp(2.5),9.999,10.001,143.5,171.6,171.7,1e-10,-1e-10,1e-308,-170.5,-175.5,-183.5,-2.0000000001),between(200,-20,20),between(100,20,171.62),between(60,-178,-20));
		near(h,"lgamma",4,BigMath::lgamma,at(1+1e-10,1-1e-10,2+1e-10,2-1e-10,Math.nextUp(1.0),Math.nextDown(2.0),0.5,1.5,1.4616321449683622,2.5,10,200,1e10,1e100,2.5e305,1e-10,MIN),between(200,0,4),between(100,4,200),sizes(100,-300,1000,false));
		// SANE's two logarithm and exponential functions of 1+x and 2^x-1 (the 68K's Elems68K)
		double worst=0;
		for(double x:sizes(200,-60,9,true)){
			double e=BigMath.ulps(SaneMath.exp21(x),BigMath.exp2(BigMath.big(x)).subtract(BigMath.ONE));
			h.check("2^x-1 at "+x+": "+e,e<=2.5);worst=Math.max(worst,e);
			if(x>-1){e=BigMath.ulps(SaneMath.log21(x),BigMath.log2(BigMath.ONE.add(BigMath.big(x))));h.check("log2(1+x) at "+x+": "+e,e<=3);worst=Math.max(worst,e);}
		}
		System.out.printf("exp21, log21: at most %.2f units off%n",worst);
	}

	/** rint, nearbyint and rinttol in the direction fesetround chose (the FPSCR's lowest bits), and what __fpclassifyf says of small floats. */
	static void directions(PpcCarbonHarness h) throws Exception {
		// to the nearest, toward zero, up, down
		double[][] rint={{1.5,2,1,2,1},{2.5,2,2,3,2},{-2.2,-2,-2,-2,-3},{-2.5,-2,-2,-2,-3},{0.3,0,0,1,0},{-0.3,-0.0,-0.0,-0.0,-1},{0,0,0,0,0},{-0.0,-0.0,-0.0,-0.0,-0.0},
			{300.1,300,300,301,300},{-300.1,-300,-300,-300,-301},{1e300,1e300,1e300,1e300,1e300},{INF,INF,INF,INF,INF},{-INF,-INF,-INF,-INF,-INF},{NAN,NAN,NAN,NAN,NAN}};
		int before=h.rt.cpu.fpscr;
		try{
			for(int direction=0;direction<4;direction++){
				h.rt.cpu.fpscr=before&~3|direction;
				for(double[] r:rint){
					same(h,"rint("+r[0]+"), direction "+direction,r[1+direction],d(h,"rint",r[0]));
					same(h,"nearbyint("+r[0]+"), direction "+direction,r[1+direction],d(h,"nearbyint",r[0]));
					if(Math.abs(r[0])<1000){
						h.eq("rinttol("+r[0]+"), direction "+direction,(int)r[1+direction],i(h,"rinttol",r[0]));
						h.eq("rinttoll("+r[0]+"), direction "+direction,(int)r[1+direction],h.call("rinttoll",new int[4],new double[]{r[0],0}));
						h.call("rintl",new int[4],new double[]{r[0],0});same(h,"rintl("+r[0]+"), direction "+direction,r[1+direction],h.lastDouble());
					}
				}
				same(h,"round(2.5) whatever the direction",3,d(h,"round",2.5));
			}
		}finally{h.rt.cpu.fpscr=before;}
		double[][] kinds={{0,3},{-0.0,3},{1,4},{Float.MIN_NORMAL,4},{Math.nextDown(Float.MIN_NORMAL),5},{Float.MIN_VALUE,5},{-Float.MIN_VALUE,5},{INF,2},{NAN,1}};
		for(double[] k:kinds)h.eq("__fpclassifyf("+k[0]+")",(int)k[1],i(h,"__fpclassifyf",k[0]));
		h.eq("the same number as a double is normal",4,i(h,"__fpclassifyd",Float.MIN_VALUE));
	}

	/** SANE's compound and annuity, which HyperTalk's are too. */
	static void financial(PpcCarbonHarness h) throws Exception {
		double worst=0,bound=5;
		for(int n=0;n<600;n++){
			double rate=n%3==0?Math.scalb(1+RANDOM.nextDouble(),-RANDOM.nextInt(70)-1):n%3==1?RANDOM.nextInt(200)/1000.0+0.001:-RANDOM.nextDouble()*0.9;
			double periods=n%2==0?1+RANDOM.nextInt(400):RANDOM.nextDouble()*60-30;
			BigDecimal r=BigMath.big(rate),growth=BigMath.exp(BigMath.big(periods).multiply(BigMath.ln(BigMath.ONE.add(r))));
			h.call("compound",new int[4],new double[]{rate,periods});double e=BigMath.ulps(h.lastDouble(),growth);
			h.check("compound("+rate+", "+periods+") = "+h.lastDouble()+": "+e,e<=bound);worst=Math.max(worst,e);
			h.call("annuity",new int[4],new double[]{rate,periods});
			e=BigMath.ulps(h.lastDouble(),BigMath.ONE.subtract(BigMath.ONE.divide(growth,BigMath.MC)).divide(r,BigMath.MC));
			h.check("annuity("+rate+", "+periods+") = "+h.lastDouble()+": "+e,e<=bound);worst=Math.max(worst,e);
		}
		for(double[] c:new double[][]{{1e-20,1e20},{3e-18,-2e18},{0x1p-52+0x1p-54,1e17}}){ // the rate itself is lost in 1+rate
			h.call("compound",new int[4],new double[]{c[0],c[1]});double e=BigMath.ulps(h.lastDouble(),BigMath.exp(BigMath.big(c[1]).multiply(BigMath.ln(BigMath.ONE.add(BigMath.big(c[0]))))));
			h.check("compound("+c[0]+", "+c[1]+") = "+h.lastDouble()+": "+e,e<=20);
		}
		System.out.printf("compound, annuity: at most %.2f units of the last place off%n",worst);
		double[][] compound={{-2,12,NAN},{-INF,1,NAN},{-1,3,0},{-1,-1,INF},{0,7,1},{-0.0,7,1},{0.3,0,1},{0.3,-0.0,1},{0,INF,NAN},{0,-INF,NAN},{NAN,1,NAN},{NAN,0,NAN},{1,NAN,NAN},{INF,2,INF},{INF,-2,0},{0.1,INF,INF},{0.1,-INF,0},
			{1,10,1024},{0.5,3,3.375}};
		for(double[] c:compound){h.call("compound",new int[4],new double[]{c[0],c[1]});same(h,"compound("+c[0]+", "+c[1]+")",c[2],h.lastDouble());}
		double[][] annuity={{-2,-2,NAN},{-INF,1,NAN},{-1,5,INF},{-1,-5,-1},{0,5,5},{-0.0,5,5},{0.1,0,0},{0.1,-0.0,0},{NAN,1,NAN},{1,NAN,NAN},{INF,3,0},{INF,-3,-INF},{0.5,INF,2},{0.5,-INF,-INF},{1,3,0.875}};
		for(double[] a:annuity){h.call("annuity",new int[4],new double[]{a[0],a[1]});same(h,"annuity("+a[0]+", "+a[1]+")",a[2],h.lastDouble());}
	}

	static void special(PpcCarbonHarness h) throws Exception {
		exact(h,"asinh",0,0,-0.0,-0.0,INF,INF,-INF,-INF,NAN,NAN,MIN,MIN,-1e-300,-1e-300);
		exact(h,"acosh",1,0,0,NAN,-0.0,NAN,0.9999999999999999,NAN,-5,NAN,-1e10,NAN,INF,INF,-INF,NAN,NAN,NAN);
		exact(h,"atanh",0,0,-0.0,-0.0,1,INF,-1,-INF,1.0000000000000002,NAN,-2,NAN,INF,NAN,-INF,NAN,NAN,NAN,MIN,MIN);
		exact(h,"log2",1,0,0,-INF,-0.0,-INF,-1,NAN,-INF,NAN,INF,INF,NAN,NAN);
		for(int n=-1074;n<=1023;n++)same(h,"log2(2^"+n+")",n,d(h,"log2",Math.scalb(1.0,n)));
		for(int n=-1074;n<=1023;n++)same(h,"exp2("+n+")",Math.scalb(1.0,n),d(h,"exp2",n));
		exact(h,"exp2",0,1,-0.0,1,INF,INF,-INF,0,NAN,NAN,1024,INF,-1080,0);
		exact(h,"logb",0,-INF,-0.0,-INF,INF,INF,-INF,INF,NAN,NAN,1,0,-10,3,0.75,-1,MAX,1023,MIN,-1074,-Double.MIN_NORMAL,-1022,Double.MIN_NORMAL/2,-1023);
		exact(h,"round",0,0,-0.0,-0.0,0.5,1,-0.5,-1,0.49999999999999994,0,-0.49999999999999994,-0.0,-0.9,-1,2.5,3,-2.5,-3,1.4999999999999998,1,
			4503599627370495.5,4503599627370496.0,4503599627370497.0,4503599627370497.0,-9007199254740991.0,-9007199254740991.0,1e300,1e300,INF,INF,-INF,-INF,NAN,NAN);
		h.eq("roundtol(0.5)",1,i(h,"roundtol",0.5));h.eq("roundtol(-0.9)",-1,i(h,"roundtol",-0.9));h.eq("roundtol(0.49999999999999994)",0,i(h,"roundtol",0.49999999999999994));
		h.eq("roundtol(-2.5)",-3,i(h,"roundtol",-2.5));h.eq("roundtol(2147483646.5)",2147483647,i(h,"roundtol",2147483646.5));h.eq("roundtol(-2147483648.4)",-2147483648,i(h,"roundtol",-2147483648.4));
		exact(h,"erf",0,0,-0.0,-0.0,INF,1,-INF,-1,NAN,NAN,7,1,-30,-1,1,0.8427007929497149);
		exact(h,"erfc",0,1,-0.0,1,INF,0,-INF,2,NAN,NAN,-7,2,30,0);
		exact(h,"gamma",0,NAN,-0.0,NAN,-1,NAN,-2,NAN,-1e300,NAN,INF,INF,-INF,NAN,NAN,NAN,1,1,2,1,5,24,23,1124000727777607680000.0,171,7.257415615307999e306,172,INF,1e10,INF,MIN,INF,-MIN,-INF,-250.5,-0.0,-251.5,0);
		exact(h,"lgamma",1,0,2,0,0,NAN,-0.0,NAN,-1,NAN,-0.5,NAN,-INF,NAN,NAN,NAN,INF,INF,MAX,INF);
		double[][] fdim={{3,1,2},{1,3,0},{-0.0,0,0},{NAN,1,NAN},{1,NAN,NAN},{INF,1,INF},{INF,INF,0},{1,-INF,INF}};
		for(double[] f:fdim)same(h,"fdim("+f[0]+", "+f[1]+")",f[2],d(h,"fdim",f[0],f[1]));
	}

	static void pairs(PpcCarbonHarness h) throws Exception {
		int p=h.alloc(16);
		double[][] frexp={{1,0.5,1},{-10,-0.625,4},{1e308,0.5562684646268003,1024},{MAX,0.9999999999999999,1024},{MIN,0.5,-1073},{-Double.MIN_NORMAL,-0.5,-1021},{0,0,0},{-0.0,-0.0,0}};
		for(double[] f:frexp){same(h,"frexp("+f[0]+")",f[1],dp(h,"frexp",p,f[0]));h.eq("its exponent",(int)f[2],h.readLong(p));}
		same(h,"frexp(infinity)",INF,dp(h,"frexp",p,INF));same(h,"frexp(NaN)",NAN,dp(h,"frexp",p,NAN));
		double[][] modf={{3.25,0.25,3},{-3.25,-0.25,-3},{-3,-0.0,-3},{3,0,3},{0,0,0},{-0.0,-0.0,-0.0},{-0.5,-0.5,-0.0},{INF,0,INF},{-INF,-0.0,-INF},{NAN,NAN,NAN}};
		for(double[] m:modf){same(h,"modf("+m[0]+")",m[1],dp(h,"modf",p,m[0]));same(h,"its whole part",m[2],Double.longBitsToDouble((long)h.readLong(p)<<32|h.readLong(p+4)&0xffffffffL));}
		// remquo: the remainder with the sign of x when it is zero; the quotient's low seven bits with the quotient's sign
		double[][] remquo={{-3,1,-0.0,-3},{7,2,-1,4},{5,2,1,2},{-5,-2,-1,2},{1000,3,1,333&127},{-1000,3,-1,-(333&127)},{1,INF,1,0},{0x1p60+256,3,-1,0}};
		for(double[] q:remquo){
			BigDecimal quotient=Double.isInfinite(q[1])?BigDecimal.ZERO:BigMath.big(q[0]).divide(BigMath.big(q[1]),0,java.math.RoundingMode.HALF_EVEN);
			same(h,"remquo("+q[0]+", "+q[1]+")",Math.IEEEremainder(q[0],q[1]),dp(h,"remquo",p,q[0],q[1]));
			h.eq("its quotient",quotient.signum()*(quotient.abs().toBigInteger().intValue()&127),h.readLong(p));
		}
		for(int n=0;n<2000;n++){
			double x=sizes(1,-30,90,true)[0],y=sizes(1,-30,90,true)[0];if(n%4==0){x=RANDOM.nextInt(1000)-500;y=2*(1+RANDOM.nextInt(20));} // halves too
			BigDecimal quotient=BigMath.big(x).divide(BigMath.big(y),0,java.math.RoundingMode.HALF_EVEN);
			same(h,"remquo("+x+", "+y+")",Math.IEEEremainder(x,y),dp(h,"remquo",p,x,y));
			h.eq("the quotient of "+x+" and "+y,quotient.signum()*(quotient.abs().toBigInteger().intValue()&127),h.readLong(p));
			BigDecimal cut=BigMath.big(x).divide(BigMath.big(y),0,java.math.RoundingMode.DOWN);
			h.eq("cut off",cut.abs().toBigInteger().intValue()&127,SaneMath.quotient7(x,y,false));
		}
		for(double[] bad:new double[][]{{1,0},{INF,2},{NAN,2},{2,NAN}})same(h,"remquo("+bad[0]+", "+bad[1]+")",NAN,dp(h,"remquo",p,bad));
	}

	static void extended(PpcCarbonHarness h) throws Exception {
		int d=h.alloc(8),x=h.alloc(12);
		List<double[]> none=new ArrayList<>();none.add(at(1,1.5,-2,0.1,0,-0.0,MAX,MIN,-3*MIN,Double.MIN_NORMAL,INF,-INF));none.add(sizes(200,-1074,1024,true));
		for(double[] some:none)for(double v:some)for(String name:new String[]{"dtox80","ldtox80"}){
			long b=Double.doubleToRawLongBits(v);h.memory.writeLong(d,(int)(b>>>32));h.memory.writeLong(d+4,(int)b);
			h.rt.cpu.call(h.rt.nativeSymbol("MathLib",name,Pef.CLASS_TVECTOR,false),d,x);
			h.rt.cpu.call(h.rt.nativeSymbol("MathLib","x80tod",Pef.CLASS_TVECTOR,false),x);
			same(h,name+" and back",v,h.lastDouble());
			if(v==1.5){h.eq("the exponent of 1.5",0x3fff,h.readWord(x));h.eq("its significand",0xc0000000,h.readLong(x+2));h.eq("its low half",0,h.readLong(x+6));}
		}
		// 0.1 to 64 bits rounds up to 0.1 (cut off it was the double below); halves go to the even double
		int[][] words={{0x3ffb,0xcccccccc,0xcccccccd},{0x3fff,0x80000000,0x00000400},{0x3fff,0x80000000,0x00000401},{0x3fff,0x80000000,0x00000c00}};
		double[] want={0.1,1,1+0x1p-52,1+0x1p-51};
		for(int k=0;k<words.length;k++){
			h.memory.writeWord(x,words[k][0]);h.memory.writeLong(x+2,words[k][1]);h.memory.writeLong(x+6,words[k][2]);
			h.rt.cpu.call(h.rt.nativeSymbol("MathLib","x80tod",Pef.CLASS_TVECTOR,false),x);same(h,"x80tod",want[k],h.lastDouble());
		}
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("MathLib accuracy",PpcMathLibTest::accuracy);
		PpcCarbonHarness.run("MathLib special values",PpcMathLibTest::special);
		PpcCarbonHarness.run("MathLib frexp, modf, remquo",PpcMathLibTest::pairs);
		PpcCarbonHarness.run("MathLib 80-bit numbers",PpcMathLibTest::extended);
		PpcCarbonHarness.run("MathLib rounding directions",PpcMathLibTest::directions);
		PpcCarbonHarness.run("MathLib compound and annuity",PpcMathLibTest::financial);
		System.exit(0);
	}
}
