import java.util.ArrayList;
import java.util.List;

/**
 * How much of CarbonLib a PowerPC program can bind: every export of the CarbonLib stub libraries of the MPW Universal
 * Interfaces 3.3 and 3.4 (CarbonLib, CarbonFrameworkLib) and every public export of the CarbonLib 1.6 extension itself
 * (their names and symbol classes listed in tests/data/ppc/carbonlib-exports.txt) is looked up as a program's import
 * would be - a Java native, a Toolbox bridge through 68K inline words, or a data item. Lists what is left and fails when
 * more is missing than the known exceptions.
 * Headless.
 */
public class PpcCarbonCoverageTest {
	/** Exports deliberately left to the "not implemented" stand-in. */
	static final java.util.Set<String> KNOWN=new java.util.HashSet<String>(java.util.Arrays.asList());

	public static void main(String[] args) throws Exception {
		// "name code" or "name data", # comments
		List<String[]> exports=new ArrayList<String[]>();
		for(String l:java.nio.file.Files.readAllLines(TestData.file("ppc/carbonlib-exports.txt").toPath())){l=l.trim();if(l.isEmpty()||l.startsWith("#"))continue;
			String[] w=l.split("\\s+");if(w.length!=2||!w[1].matches("code|data"))throw new AssertionError("carbonlib-exports.txt: bad line "+l);exports.add(w);}
		if(exports.size()<5800)throw new AssertionError("carbonlib-exports.txt: only "+exports.size()+" exports");
		PpcCarbonHarness.run("CarbonCoverage",h->{
			int total=0;List<String> missing=new ArrayList<String>();java.util.Set<String> seen=new java.util.HashSet<String>();
			for(String[] e:exports){
				if(!seen.add(e[0]))continue;total++;
				// a function import falls back to a data item of that name, as PpcRuntime.nativeSymbol binds it (the 3.3 stub marks the constant pi as code)
				boolean ok=e[1].equals("data")?h.rt.libraries.data("CarbonLib",e[0])!=0:h.rt.libraries.function("CarbonLib",e[0])!=null||h.rt.glue(e[0])!=null||h.rt.libraries.data("CarbonLib",e[0])!=0;
				if(!ok&&!KNOWN.contains(e[0]))missing.add(e[0]);
			}
			java.util.Collections.sort(missing);
			System.out.println("CarbonLib exports: "+total+", bound: "+(total-missing.size())+", missing: "+missing.size());
			if(!missing.isEmpty())System.out.println("missing: "+String.join(" ",missing));
			h.check(missing.size()+" CarbonLib exports have no implementation",missing.isEmpty());
		});
		System.exit(0);
	}
}
