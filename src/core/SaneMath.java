import java.math.BigInteger;

/**
 * The functions of Apple's numerics libraries that java.lang.Math lacks (PowerPC MathLib's fp.h, SANE's Elems68K, the
 * 68881's FATANH and FLOG2; HyperTalk's log2, annuity and compound are SANE's), without the lost digits and the overflows on
 * the way of the textbook formulas: a few units in the last place over the whole range (tests/PpcMathLibTest). Zeros, infinities, NaNs and arguments outside the domain
 * answer what "Inside Macintosh: PowerPC Numerics" lists (chapters 6, 9 and 10), which for gamma and lgamma is not what C99 says.
 */
final class SaneMath {
	private SaneMath(){}

	private static final double LN2=0.6931471805599453,SQRT2=1.4142135623730951;

	// ------------------------------------------------------------------ exponents and whole numbers

	/** The exponent of a finite number other than zero, a subnormal one's as though it were first normalized. */
	static int exponent(double x){
		int e=Math.getExponent(x);
		return e<Double.MIN_EXPONENT?Math.getExponent(x*0x1p64)-64:e;
	}
	/** logb: the exponent; -infinity for a zero, +infinity for both infinities. */
	static double logb(double x){
		if(Double.isNaN(x))return x;
		return x==0?Double.NEGATIVE_INFINITY:Double.isInfinite(x)?Double.POSITIVE_INFINITY:exponent(x);
	}
	/** round: the nearest whole number, halves away from zero. |x|+0.5 itself rounds: up to 1 just below a half, to the even neighbour from 2^52. */
	static double round(double x){
		double a=Math.abs(x);
		if(!(a<0x1p52))return x; // whole already, infinite, or a NaN
		double f=Math.floor(a);
		return Math.copySign(a-f>=0.5?f+1:f,x);
	}
	/** rint in a rounding direction of the PowerPC's FPSCR (fenv.h's FE_ values): 0 to the nearest, halves to even; 1 toward zero; 2 up; 3 down. */
	static double rint(double x,int direction){
		switch(direction&3){
			case 1:return x<0?Math.ceil(x):Math.floor(x);
			case 2:return Math.ceil(x);
			case 3:return Math.floor(x);
			default:return Math.rint(x);
		}
	}
	/** The low seven bits of |x/y| as a whole number, cut off or rounded to the nearest (halves to even): exact for quotients
	 *  of any size, which x/y rounded to a double is not. 0 where x/y has no remainder (a NaN, x infinite, y zero). */
	static int quotient7(double x,double y,boolean nearest){
		double a=Math.abs(x),b=Math.abs(y);
		if(!(a<Double.POSITIVE_INFINITY)||!(b>0&&b<Double.POSITIVE_INFINITY))return 0;
		if(b*128<Double.POSITIVE_INFINITY)a%=b*128; // exact, as each subtraction below
		int q=0;
		for(int bit=64;bit!=0;bit>>=1)if(a>=b*bit){a-=b*bit;q|=bit;}
		if(nearest){double rest=b-a;if(a>rest||(a==rest&&(q&1)!=0))q++;}
		return q&0x7f;
	}

	// ------------------------------------------------------------------ logarithms and exponentials to base 2

	/** log2: the exponent plus the logarithm of what is left (sqrt(1/2) to sqrt(2)), so a power of two gives a whole number. */
	static double log2(double x){
		if(!(x>0&&x<Double.POSITIVE_INFINITY))return Math.log(x); // zero, the infinities, a negative number, a NaN
		int e=exponent(x);double m=Math.scalb(x,-e);
		if(m>SQRT2){m/=2;e++;}
		return e+Math.log(m)/LN2;
	}
	/** SANE's Log21: log2(1+x). */
	static double log21(double x){return x>-0.5&&x<1?Math.log1p(x)/LN2:log2(1+x);}
	/** SANE's Exp21: 2^x-1. */
	static double exp21(double x){return Math.abs(x)<1?Math.expm1(x*LN2):Math.pow(2,x)-1;}

	// ------------------------------------------------------------------ financial functions

	/** compound: (1+rate)^periods, with what 1+rate loses in rounding put back (a rate of 1e-10 keeps 6 digits in it). A NaN for a rate below -1. */
	static double compound(double rate,double periods){
		if(Double.isNaN(rate)||Double.isNaN(periods)||rate<-1)return Double.NaN;
		if(Double.isInfinite(periods))return rate==0?Double.NaN:rate>0==periods>0?Double.POSITIVE_INFINITY:0;
		double base=1+rate,added=base-1,lost=(1-(base-added))+(rate-added); // 1+rate is base+lost, exactly
		double power=Math.pow(base,periods);
		if(lost==0||Double.isInfinite(rate))return power;
		double rest=periods*(lost/base); // the logarithm of (1+lost/base)^periods
		return Math.abs(rest)<1?power*Math.exp(rest):Math.exp(periods*Math.log1p(rate));
	}
	/** annuity: the present value (1-(1+rate)^-periods)/rate of a payment of 1 for each period; the number of periods at a rate of 0. */
	static double annuity(double rate,double periods){
		if(Double.isNaN(rate)||Double.isNaN(periods)||rate<-1)return Double.NaN;
		if(rate==0)return periods;
		if(periods==0)return 0;
		if(rate==Double.POSITIVE_INFINITY)return periods>0?0:Double.NEGATIVE_INFINITY;
		double power=-periods*Math.log1p(rate);
		return (Math.abs(power)<1?-Math.expm1(power):1-compound(rate,-periods))/rate;
	}

	// ------------------------------------------------------------------ inverse hyperbolic functions

	static double asinh(double x){
		double a=Math.abs(x);
		if(!(a>=0x1p-28&&a<Double.POSITIVE_INFINITY))return x; // x-x^3/6 is x; zeros, infinities and NaNs stay
		return Math.copySign(a>0x1p28?Math.log(a)+LN2:Math.log1p(a+a*a/(1+Math.sqrt(a*a+1))),x);
	}
	/** acosh: a NaN below 1. */
	static double acosh(double x){
		if(x<1)return Double.NaN;
		if(x>0x1p28)return Math.log(x)+LN2;
		double t=x-1;
		return Math.log1p(t+Math.sqrt(t*(t+2)));
	}
	/** atanh: infinite at 1 and -1, a NaN beyond. */
	static double atanh(double x){
		double a=Math.abs(x);
		if(!(a>=0x1p-28))return x; // x+x^3/3 is x; zeros and NaNs stay
		return a>1?Double.NaN:Math.copySign(0.5*Math.log1p(2*a/(1-a)),x);
	}

	// ------------------------------------------------------------------ error function

	private static final double TWO_OVER_SQRT_PI=1.1283791670955126;
	/** The coefficients of x^3, x^5 ... of erf's Taylor series: 2/sqrt(pi) (-1)^n/(n!(2n+1)). */
	private static final double[] ERF=new double[13];
	/** e^(-n^2/4), n from 1: the weights of the sum in erfcTail. */
	private static final double[] ERFC=new double[13];
	static {
		double factorial=1;
		for(int n=1;n<=ERF.length;n++){factorial*=n;ERF[n-1]=((n&1)!=0?-TWO_OVER_SQRT_PI:TWO_OVER_SQRT_PI)/(factorial*(2*n+1));}
		for(int n=1;n<=ERFC.length;n++)ERFC[n-1]=Math.exp(-n*n/4.0);
	}
	static double erf(double x){
		double a=Math.abs(x);
		if(a<0.5){
			double t=x*x,s=0;
			for(int i=ERF.length-1;i>=0;i--)s=(s+ERF[i])*t;
			return x*(TWO_OVER_SQRT_PI+s);
		}
		return Math.copySign(1-erfcTail(a),x);
	}
	static double erfc(double x){
		return Math.abs(x)<0.5?1-erf(x):x<0?2-erfcTail(-x):erfcTail(x);
	}
	/** erfc for x from 0.5: its integral representation 2x/pi e^(-x^2) (integral from 0 to infinity of e^(-t^2)/(t^2+x^2)) summed at steps of a half, which is exact
	 *  to e^(-4 pi^2) of the value once the pole at t=ix is taken off (below x=2 pi); no term cancels another. */
	private static double erfcTail(double x){
		if(x>28)return 0; // below the smallest double
		double s=0,xx=x*x;
		for(int n=ERFC.length;n>0;n--)s+=ERFC[n-1]/(n*n/4.0+xx);
		// e^(-x^2) in two factors: the square of x to ten binary places is exact
		double h=Math.rint(x*1024)/1024;
		double r=Math.exp(-h*h)*(Math.exp((h-x)*(h+x))*((0.5/x+x*s)/Math.PI));
		return x<2*Math.PI?r-2/Math.expm1(4*Math.PI*x):r;
	}

	// ------------------------------------------------------------------ gamma function

	private static final double HALF_LN_2PI_LESS_HALF=0.4189385332046727,SQRT_2PI=2.5066282746310007;
	/** ln gamma(2+z) = (1-Euler's constant) z + the sum over k from 2 of (-1)^k (zeta(k)-1)/k z^k: the factors of z, z^2 ... */
	private static final double[] LN_GAMMA_2={0.42278433509846713,
		0.3224670334241132,-0.0673523010531981,0.020580808427784546,-0.007385551028673986,0.0028905103307415234,-0.001192753911703261,
		0.0005096695247430425,-0.00022315475845357939,9.945751278180853e-05,-4.492623673813314e-05,2.050721277567069e-05,
		-9.439488275268397e-06,4.374866789907488e-06,-2.039215753801366e-06,9.55141213040742e-07,-4.492469198764566e-07,
		2.1207184805554665e-07,-1.0043224823968099e-07,4.7698101693639804e-08,-2.2711094608943164e-08,1.0838659214896955e-08,
		-5.183475041970047e-09,2.4836745438024785e-09,-1.1921401405860912e-09,5.731367241678862e-10,-2.7595228851242334e-10,
		1.330476437424449e-10};
	/** Stirling's series: the Bernoulli numbers B2k/(2k(2k-1)), the factors of 1/x, 1/x^3 ... (from x=10, 2e-18 off). */
	private static final double[] STIRLING={1/12.0,-1/360.0,1/1260.0,-1/1680.0,1/1188.0,-691/360360.0,1/156.0,-3617/122400.0};

	/** ln gamma(2+z) for |z| up to a half. */
	private static double lnGamma2(double z){
		double s=0;
		for(int i=LN_GAMMA_2.length-1;i>=0;i--)s=s*z+LN_GAMMA_2[i];
		return s*z;
	}
	private static double stirling(double x){
		double r=1/x,t=r*r,s=0;
		for(int i=STIRLING.length-1;i>=0;i--)s=s*t+STIRLING[i];
		return s*r;
	}
	/** lgamma: the natural logarithm of gamma(x) for x above zero; MathLib answers a NaN for the rest. */
	static double lgamma(double x){
		if(!(x>0))return Double.NaN;
		if(x==Double.POSITIVE_INFINITY)return x;
		if(x>=10)return (x-0.5)*(Math.log(x)-1)+HALF_LN_2PI_LESS_HALF+stirling(x);
		if(x>2.5){
			double p=1;
			while(x>2.5){x-=1;p*=x;} // exact: gamma(x) = (x-1) gamma(x-1)
			return lnGamma2(x-2)+Math.log(p);
		}
		if(x>1.5)return lnGamma2(x-2);
		if(x>0.5)return lnGamma2(x-1)-Math.log1p(x-1); // gamma(x) = gamma(x+1)/x
		return lnGamma2(x)-Math.log1p(x)-Math.log(x);
	}

	/** 0! to 170!, rounded once (made when a program first asks for one). */
	private static final class Factorials {
		static final double[] VALUES=new double[171];
		static {
			BigInteger f=BigInteger.ONE;
			for(int n=0;n<VALUES.length;n++){if(n>0)f=f.multiply(BigInteger.valueOf(n));VALUES[n]=f.doubleValue();}
		}
	}
	/** gamma: a NaN at zero, the negative whole numbers and -infinity (MathLib's rule, not C99's). */
	static double gamma(double x){
		if(Double.isNaN(x)||x==Double.POSITIVE_INFINITY)return x;
		if(x==Math.floor(x)){
			if(x<=0)return Double.NaN;
			return x>Factorials.VALUES.length?Double.POSITIVE_INFINITY:Factorials.VALUES[(int)x-1];
		}
		if(x>=10){
			if(x>172)return Double.POSITIVE_INFINITY;
			double w=halfPower(x);
			return w*stirlingRest(x)*w;
		}
		if(x>2.5){
			double p=1;
			while(x>2.5){x-=1;p*=x;}
			return Math.exp(lnGamma2(x-2))*p;
		}
		if(x>1.5)return Math.exp(lnGamma2(x-2));
		if(x>0.5)return Math.exp(lnGamma2(x-1))/x;
		if(x>-0.5)return Math.exp(lnGamma2(x))/(x*(1+x)); // gamma(x+2) = x(x+1) gamma(x)
		// gamma(-a) = -pi/(a sin(pi a) gamma(a)), in steps where gamma(a) alone is too large
		double a=-x,s=sinPi(a);
		if(a>200)return s>0?-0.0:0.0;
		double v=-Math.PI/(a*s);
		if(a<10)return v/gamma(a);
		double w=halfPower(a);
		return v/w/stirlingRest(a)/w;
	}
	/** gamma(x) for x from 10 is halfPower squared times stirlingRest: sqrt(2 pi) x^(x-1/2) e^-x e^(Stirling's series); x^(x-1/2) alone overflows from 144. */
	private static double halfPower(double x){return Math.pow(x,0.5*x-0.25);}
	private static double stirlingRest(double x){return SQRT_2PI*Math.exp(stirling(x))*Math.exp(-x);}
	/** sin(pi a) for a positive a: what is taken off a before the multiplication is taken off exactly. */
	private static double sinPi(double a){
		double r=a%2;boolean negative=r>1;
		if(negative)r-=1;
		if(r>0.5)r=1-r;
		double s=Math.sin(Math.PI*r);
		return negative?-s:s;
	}
}
