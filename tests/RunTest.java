/**
 * Runs a test class's main (test.sh and test.ps1: java RunTest &lt;TestClass&gt; args...). A test that fails throws out of main,
 * but the windows it opened keep the AWT threads - and the JVM - alive: the run hung instead of failing. Here a failure (also
 * one in the class's static initializer) ends the JVM with exit code 1; a main that returns normally leaves the JVM to end as
 * it would without this launcher. Preferences stay in memory (TestPreferencesFactory): side by side, the test JVMs would share
 * the system's store. Visual effects play at their fastest: the tests wait for what comes after them, not for their time.
 */
public class RunTest {
	public static void main(String[] args) throws Exception {
		if(args.length==0){System.err.println("usage: RunTest <TestClass> [args...]");System.exit(2);}
		System.setProperty("java.util.prefs.PreferencesFactory","TestPreferencesFactory");
		System.setProperty("hz.effects.fastest","true");
		String[] rest=java.util.Arrays.copyOfRange(args,1,args.length);
		try{
			Class.forName(args[0]).getMethod("main",String[].class).invoke(null,(Object)rest);
		}catch(Throwable e){
			Throwable failure=e instanceof java.lang.reflect.InvocationTargetException&&e.getCause()!=null?e.getCause():e;
			System.err.print("Exception in thread \"main\" ");failure.printStackTrace();System.err.flush();System.out.flush();Runtime.getRuntime().halt(1);
		}
	}
}
