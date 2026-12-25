import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Where the address of URL ends: the operand after it alone, in put URL … into|before|after, in get URL … and anywhere in an
 * expression (put URL f & return into x reads f and adds a return; before, put URL and get URL took all of it as the address
 * and read nothing). An address made of parts goes in parentheses, and the script check warns of one that does not
 * (ScriptLint.urlAddressParts). A variable named url is a variable. Headless; files only in a temporary folder.
 */
public class UrlAddressTest {
	private static void equal(String expected, String actual, String label) {
		if(!expected.equals(actual)) throw new AssertionError(label+": expected ["+expected+"], got ["+actual+"]");
	}
	private static void check(boolean ok, String message) { if(!ok) throw new AssertionError(message); }

	private static String run(String script) throws Exception {
		Method method=TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class,
			String.class, String.class, MemoryData.class, String[].class, int.class);
		method.setAccessible(true);
		MemoryData data=new MemoryData();
		data.treeset=new TreeSet<>();
		data.nameList=new ArrayList<>();
		data.valueList=new ValueList();
		try{
			Result r=(Result)method.invoke(TTalk.talk, null, null, "test", script, data, new String[0], 1);
			return r.theResult;
		}catch(InvocationTargetException e){ throw e.getCause() instanceof Exception ex ? ex : e; }
	}

	private static List<String> warnings(String body) {
		List<String> found=new ArrayList<>();
		ScriptLint.check(new ArrayList<>(List.of("on mouseUp", body, "end mouseUp")), new ScriptLint.Names(), (line, warning, message, args) -> {
			if(message.contains("as the address here")) { check(warning && line==1, "a warning of its line"); found.add(International.format(message, args)); }
		});
		return found;
	}

	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk=new TTalk();
		init.invoke(TTalk.talk);
		boolean sandbox=Sandbox.enabled, jit=TalkJit.enabled;
		Sandbox.enabled=false;
		File dir=Files.createTempDirectory("hz-url").toFile(), file=new File(dir, "a.txt");
		try{
			for(boolean on : new boolean[]{false, true}){
				TalkJit.enabled=on;
				Files.writeString(file.toPath(), "AB");
				reading("file:"+file.getAbsolutePath(), on ? " (compiled)" : " (interpreted)");
			}
		}finally{
			Sandbox.enabled=sandbox;
			TalkJit.enabled=jit;
			for(File f : dir.listFiles()) f.delete();
			dir.delete();
		}
		checking();
		System.out.println("UrlAddressTest passed.");
	}

	private static void reading(String url, String how) throws Exception {
		String u="\""+url+"\"", set="put "+u+" into f\nput \"file:\" into h\nput \""+url.substring(5)+"\" into n\n";
		String[][] puts={
			{"URL f", "AB"}, {"URL f & \"x\"", "ABx"}, {"URL "+u+" & \"x\"", "ABx"}, {"URL f && \"x\"", "AB x"},
			{"URL (h & n)", "AB"}, {"URL (h & n) & \"x\"", "ABx"}, {"(URL f) & \"x\"", "ABx"}, {"\"a\" & URL f & \"x\"", "aABx"},
			{"URL f & URL f", "ABAB"}, {"URL f is \"AB\"", "true"}, {"URL f contains \"B\"", "true"}, {"URL f & 1 + 2", "AB3"},
			{"the number of chars of URL f + 1", "3"}, {"char 2 of URL f & \"x\"", "Bx"}, {"URL value(\"f\") & \"x\"", "ABx"},
			{"URL f & random(1)", "AB1"}, {"URL char 1 to 999 of f & \"x\"", "ABx"},
		};
		for(String[] p : puts) {
			equal(p[1], run(set+"put "+p[0]+" into r\nreturn r"), "put "+p[0]+how);
			equal(p[1], run(set+"get "+p[0]+"\nreturn it"), "get "+p[0]+how);
			equal("0"+p[1], run(set+"put 0 into r\nput "+p[0]+" after r\nreturn r"), "put "+p[0]+" after"+how);
			equal(p[1]+"0", run(set+"put 0 into r\nput "+p[0]+" before r\nreturn r"), "put "+p[0]+" before"+how);
		}
		// an address that is a chunk (an operator in its number is the chunk's) or an element, in the middle too
		String list="put \"no\" & return & f into v\nput [\"no\", f] into a\nput 1 into i\n";
		for(String address : new String[]{"line 2 of v", "line i+1 of v", "last line of v", "the last line of v", "a[2]", "a[i+1]", "item 1 of line 2 of v"}) {
			equal("ABx", run(set+list+"put URL "+address+" & \"x\" into r\nreturn r"), "put URL "+address+how);
			equal("aABx", run(set+list+"put \"a\" & URL "+address+" & \"x\" into r\nreturn r"), "in the middle: URL "+address+how);
			equal("ABx", run(set+list+"get URL "+address+" & \"x\"\nreturn it"), "get URL "+address+how);
		}
		equal("z,AB", run(set+list+"put \"z\" into t\nput URL f into line 2 of t\nreturn line 1 of t & \",\" & line 2 of t"), "put URL into a chunk"+how);
		// a variable named url, as any HyperCard script may have
		equal("v,vx,v,vx,xv", run("put \"v\" into url\nput url into a\nput url & \"x\" into b\nget url\nput it into c\nget url & \"x\"\nput it into d\n"
			+"put \"x\" into e\nput url after e\nreturn a & \",\" & b & \",\" & c & \",\" & d & \",\" & e"), "a variable named url"+how);
		equal("AB", run(set+"put f into url\nput URL url into r\nreturn r"), "URL of a variable named url"+how);
		// what is no whole address is an error, not an empty text
		for(String bad : new String[]{"put URL h & n into r", "get URL h & n", "put URL into r", "get URL", "put URL f"}) {
			try{ run(set+bad); throw new AssertionError(bad+how+": accepted"); } catch(xTalkException e) { /* as it should */ }
		}
		// writing: the value before it is read the same way, the address after into|after to the end of the line
		equal("ABY", run(set+"put URL f & \"Y\" into URL f\nput URL f into r\nreturn r"), "put URL … into URL"+how);
		equal("ABYZ", run(set+"put \"Z\" after URL h & n\nput URL f into r\nput \"AB\" into URL f\nreturn r"), "put … after URL"+how);
	}

	private static void checking() {
		List<String> w=warnings("put URL \"https://example.com/?q=\" & it into page");
		check(w.size()==1 && w.get(0).startsWith("URL takes only \"https://example.com/?q=\" as the address") && w.get(0).endsWith("URL (\"https://example.com/?q=\" & …)"), "an address in parts: "+w);
		for(String bad : new String[]{"get URL \"file:\" & f", "put \"a\" & URL \"https://example.com/\" & page & return into x", "if a then put URL \"binfile:\" & f into x"})
			check(warnings(bad).size()==1, "warned: "+bad);
		for(String good : new String[]{"put URL (\"https://example.com/?q=\" & it) into page", "put URL \"https://example.com/\" & return into x",
				"put URL \"file:a.txt\" & b into x", "put URL \"https://example.com/\" into x", "open URL \"https://example.com/?q=\" & it",
				"load URL \"https://example.com/\" & it", "put x into URL \"file:\" & f", "put url & \"x\" into y", "put URL base & it into x"})
			check(warnings(good).isEmpty(), "nothing to say of: "+good+" "+warnings(good));
	}
}
