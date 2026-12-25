import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * The right answers for the numerics tests (PpcMathLibTest, M68kFpuMathTest): logarithms, the exponential, the error function and the
 * gamma function in BigDecimal, to some 60 digits, from their series - no formula the programs' functions use.
 */
final class BigMath {
	private BigMath(){}

	static final MathContext MC=new MathContext(90,RoundingMode.HALF_EVEN);
	static final BigDecimal ONE=BigDecimal.ONE,TWO=BigDecimal.valueOf(2),HALF=new BigDecimal("0.5");
	private static final BigDecimal HUGE=TWO.pow(1000);
	static final BigDecimal LN2=ln(TWO);

	static BigDecimal big(double x){return new BigDecimal(x);}

	/** e^x: the Taylor series of x/2^k, squared k times. */
	static BigDecimal exp(BigDecimal x,MathContext mc){
		int k=Math.max(0,(int)Math.ceil(Math.log(Math.max(1e-300,x.abs().doubleValue()))/Math.log(2))+8);
		MathContext m=new MathContext(mc.getPrecision()+k+5);
		BigDecimal r=x.divide(new BigDecimal(BigInteger.ONE.shiftLeft(k)),m),sum=ONE,term=ONE;
		for(int n=1;term.signum()!=0&&term.scale()-term.precision()<m.getPrecision();n++){term=term.multiply(r,m).divide(BigDecimal.valueOf(n),m);sum=sum.add(term,m);}
		for(int i=0;i<k;i++)sum=sum.multiply(sum,m);
		return sum.round(mc);
	}
	static BigDecimal exp(BigDecimal x){return exp(x,MC);}
	/** ln x: Halley's steps on e^y = x, each trebling the digits of a double's first guess. */
	static BigDecimal ln(BigDecimal x){
		if(x.compareTo(HUGE)>0)return ln(x.divide(HUGE)).add(LN2.multiply(BigDecimal.valueOf(1000)),MC); // 2x may be more than a double holds
		BigDecimal y=big(Math.log(x.doubleValue()));
		for(int i=0;i<3;i++){BigDecimal e=exp(y);y=y.add(TWO.multiply(x.subtract(e)).divide(x.add(e),MC),MC);}
		return y;
	}
	/** pi = 16 atan(1/5) - 4 atan(1/239). */
	static BigDecimal pi(MathContext mc){return atanInverse(5,mc).multiply(BigDecimal.valueOf(16)).subtract(atanInverse(239,mc).multiply(BigDecimal.valueOf(4)),mc);}
	private static BigDecimal atanInverse(int n,MathContext mc){
		MathContext m=new MathContext(mc.getPrecision()+10);BigDecimal power=ONE.divide(BigDecimal.valueOf(n),m),sum=power;
		for(int k=3;power.scale()-power.precision()<m.getPrecision();k+=2){power=power.divide(BigDecimal.valueOf(-(long)n*n),m);sum=sum.add(power.divide(BigDecimal.valueOf(k),m),m);}
		return sum;
	}

	static BigDecimal asinh(BigDecimal x){
		BigDecimal a=x.abs(),r=ln(a.add(a.multiply(a).add(ONE).sqrt(MC),MC));
		return x.signum()<0?r.negate():r;
	}
	static BigDecimal acosh(BigDecimal x){return ln(x.add(x.multiply(x).subtract(ONE).sqrt(MC),MC));}
	static BigDecimal atanh(BigDecimal x){return ln(ONE.add(x).divide(ONE.subtract(x),MC)).multiply(HALF);}
	static BigDecimal log2(BigDecimal x){return ln(x).divide(LN2,MC);}
	static BigDecimal exp2(BigDecimal x){return exp(x.multiply(LN2,MC));}

	/** erfc x = 1 - 2/sqrt(pi) (x - x^3/3 + x^5/10 - ...), with as many digits more as the terms and the difference take. */
	static BigDecimal erfc(BigDecimal x){return ONE.subtract(erf(x));}
	static BigDecimal erf(BigDecimal x){
		double size=x.doubleValue();MathContext m=new MathContext(80+(int)(size*size));
		BigDecimal xx=x.multiply(x).negate(),term=x,sum=x;
		for(int n=1;term.signum()!=0&&term.scale()-term.precision()<m.getPrecision();n++){term=term.multiply(xx,m).divide(BigDecimal.valueOf(n),m);sum=sum.add(term.divide(BigDecimal.valueOf(2*n+1),m),m);}
		return sum.multiply(TWO).divide(pi(m).sqrt(m),m);
	}

	private static final BigDecimal[] BERNOULLI=bernoulli(44);
	/** B0, B1 ...: the sum over k to m of (m+1 over k) B(k) is 0. */
	private static BigDecimal[] bernoulli(int n){
		MathContext m=new MathContext(150);BigDecimal[] b=new BigDecimal[n+1];b[0]=ONE;
		for(int i=1;i<=n;i++){
			BigDecimal sum=BigDecimal.ZERO;BigInteger choose=BigInteger.ONE;
			for(int k=0;k<i;k++){sum=sum.add(b[k].multiply(new BigDecimal(choose)));choose=choose.multiply(BigInteger.valueOf(i+1-k)).divide(BigInteger.valueOf(k+1));}
			b[i]=sum.negate().divide(BigDecimal.valueOf(i+1),m);
		}
		return b;
	}
	/** x (x+1) ... up to the first of them past 60, which {@code end[0]} receives. */
	private static BigDecimal rising(BigDecimal x,BigDecimal[] end){
		BigDecimal p=ONE;
		while(x.compareTo(BigDecimal.valueOf(60))<0){p=p.multiply(x,MC);x=x.add(ONE);}
		end[0]=x;return p;
	}
	/** ln gamma(x) for x from 60: Stirling's series. */
	private static BigDecimal lnGammaLarge(BigDecimal x){
		BigDecimal r=x.subtract(HALF).multiply(ln(x)).subtract(x).add(ln(pi(MC).multiply(TWO)).multiply(HALF)),power=x,xx=x.multiply(x);
		for(int k=2;k<BERNOULLI.length;k+=2){r=r.add(BERNOULLI[k].divide(power.multiply(BigDecimal.valueOf((long)k*(k-1))),MC));power=power.multiply(xx,MC);}
		return r;
	}
	/** gamma(x), negative x too. */
	static BigDecimal gamma(BigDecimal x){BigDecimal[] end=new BigDecimal[1];BigDecimal p=rising(x,end);return exp(lnGammaLarge(end[0])).divide(p,MC);}
	/** ln gamma(x) for x above zero. */
	static BigDecimal lgamma(BigDecimal x){BigDecimal[] end=new BigDecimal[1];BigDecimal p=rising(x,end);return lnGammaLarge(end[0]).subtract(ln(p));}

	/** How far {@code got} is from {@code want}, in units of the last place of the double nearest to it (infinite: one is out of a double's range, the other not). */
	static double ulps(double got,BigDecimal want){
		double nearest=want.doubleValue();
		if(got==nearest)return 0.5;
		if(Double.isNaN(got)||Double.isInfinite(got)||Double.isInfinite(nearest))return Double.POSITIVE_INFINITY;
		return big(got).subtract(want).abs().divide(big(Math.ulp(nearest)),new MathContext(10)).doubleValue();
	}
}
