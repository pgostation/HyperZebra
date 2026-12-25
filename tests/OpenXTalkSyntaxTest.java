import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.TreeSet;

/**
 * OpenXTalk syntax that stacks converted from OpenXTalk need: is [not] an array, try/catch/finally, elements of empty variables,
 * nested element assignment that makes the dictionaries on the way, the keys of an array, repeat for each key, a chunk of an
 * element as the destination of put, a colour as #rrggbb, the constant cr, throw (caught in the same handler, from a handler
 * and a function it called, again from a catch, without a try). Headless.
 */
public class OpenXTalkSyntaxTest {
	private static void equal(String expected, String actual, String label) {
		if(!expected.equals(actual)) throw new AssertionError(label+": expected ["+expected+"], got ["+actual+"]");
	}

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

	/** throw <text>: the error's text as the script wrote it; interpreted and compiled (TalkJit) */
	private static void throwing() throws Exception {
		boolean jit=TalkJit.enabled;
		try{
			for(boolean on : new boolean[]{false, true}){
				TalkJit.enabled=on;
				String how=on ? " (compiled)" : " (interpreted)";
				equal("my error", run("try\nthrow \"my error\"\nput \"not reached\" into e\ncatch e\nend try\nreturn e"), "throw, catch"+how);
				equal("7", run("put 3 into a\ntry\nthrow a + 4\ncatch e\nend try\nreturn e"), "throw an expression"+how);
				equal("in brackets", run("try\nthrow (\"in\" && \"brackets\")\ncatch e\nend try\nreturn e"), "throw (…)"+how);
				equal("a {0} in {1} and Cancel", run("try\nthrow \"a {0} in {1} and Cancel\"\ncatch e\nend try\nreturn e"), "the text as it is"+how);
				equal("inner,inner again,done", run("try\ntry\nthrow \"inner\"\ncatch e\nput e & \",\" after r\nthrow e && \"again\"\nend try\ncatch f\nput f & \",\" after r\nfinally\nput \"done\" after r\nend try\nreturn r"), "throw again in a catch, finally"+how);
				equal("200200", run("put 0 into n\nrepeat with i = 1 to 400\ntry\nif i mod 2 = 0 then throw \"even\" & i\nadd 1 to n\ncatch e\nif e is \"even\" & i then add 1000 to n\nend try\nend repeat\nreturn n"), "throw in a loop"+how);
				equal(International.t("{0} needs more words.", "throw"), run("try\nthrow\ncatch e\nend try\nreturn e"), "throw without a text"+how);
				try{
					run("throw \"not caught\"\nreturn \"went on\"");
					throw new AssertionError("an uncaught throw is a script error"+how);
				}catch(xTalkException e){ equal("not caught", e.getMessage(), "an uncaught throw"+how); }
				// from the handlers of a card: a command's and a function's throw reach the caller's catch; a stack's own on throw comes first
				OStack stack=new OStack(null);
				OCard card=new OCard(stack);
				card.setScript("on deeper x\nthrow \"deep\" && x\nput \"went on\" into y\nend deeper\nfunction half n\nif n mod 2 = 1 then throw \"odd\" && n\nreturn n/2\nend half\n"
					+"function trial\ntry\ndeeper 5\nput \"not reached\" into r\ncatch e\nput e into r\nend try\ntry\nput half(8) into a\nput half(3) into b\ncatch e\nput \"|\" & a & \"|\" & e after r\nend try\nreturn r\nend trial");
				TTalk.stop=false;
				Result called=TTalk.talk.ReceiveMessage("trial", new String[0], card, card, new MemoryData(), new Result(), true, false, false, 0);
				equal("deep 5|4|odd 3", called.theResult, "throw in a called handler and function"+how);
				card.setScript("on throw a, b\nreturn \"mine:\" & a & b\nend throw\nfunction trial\nthrow 1, 2\nreturn the result\nend trial");
				called=TTalk.talk.ReceiveMessage("trial", new String[0], card, card, new MemoryData(), new Result(), true, false, false, 0);
				equal("mine:12", called.theResult, "a stack's own on throw"+how);
			}
		}finally{ TalkJit.enabled=jit; }
	}

	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk=new TTalk();
		init.invoke(TTalk.talk);
		equal("true", run("put {a:1} into d\nreturn d is an array"), "is an array");
		equal("true", run("put \"x\" into s\nreturn s is not an array"), "is not an array");
		equal("false", run("put {a:1} into d\nreturn d is not an array"), "dictionary is not 'not an array'");
		equal("true", run("put empty into e\nreturn (e[\"a\"][\"b\"] is empty)"), "chained element of an empty variable");
		equal("80", run("put 80 into t[\"master\"][\"vol\"]\nreturn t[\"master\"][\"vol\"]"), "nested put makes the dictionaries");
		equal("a\nb", run("put {a:1,b:2} into d\nreturn the keys of d"), "the keys of");
		equal("", run("put empty into d\nreturn the keys of d"), "the keys of an empty variable");
		// a computed whole number is the same key as its text, reading and writing (a[4/2] is a[2]); a fraction stays its own key
		equal("y", run("put empty into d\nput \"y\" into d[2]\nreturn d[4/2]"), "computed key reads");
		equal("x|x|2", run("put empty into d\nput 4/2 into j\nput \"x\" into d[j]\nreturn d[j] & \"|\" & d[2] & \"|\" & the keys of d"), "computed key writes");
		equal("b", run("put empty into d\nput \"a\" into d[1]\nput \"b\" into d[2]\nput 7 into s\nput 1 + s mod 2 into j\nput d[j] into t\nreturn d[2]"), "computed key in a swap");
		equal("h", run("put empty into d\nput \"h\" into d[0.5]\nreturn d[1/2]"), "fraction keys");
		equal("a,b,", run("put {a:1,b:2} into d\nrepeat for each key k in d\nput k & \",\" after r\nend repeat\nreturn r"), "repeat for each key");
		equal("aXYdef", run("put \"abcdef\" into s[\"k\"][2]\nput \"XY\" into char 2 to 3 of s[\"k\"][2]\nreturn s[\"k\"][2]"), "chunk of an element");
		// delete a chunk of an element takes its delimiter like a variable's (it left ",2,3")
		equal("2,3", run("put empty into d\nput \"1,2,3\" into d[5]\ndelete item 1 of d[5]\nreturn d[5]"), "delete item of an element");
		equal("1,3|b", run("put [] into a\nput \"1,2,3\" after a\nput \"a\" & return & \"b\" after a\ndelete item 2 of a[1]\ndelete line 1 of a[2]\nreturn a[1] & \"|\" & a[2]"), "delete item/line of array elements");
		equal("x,z", run("put \"x,y,z\" into t[\"k\"][2]\ndelete item 2 of t[\"k\"][2]\nreturn t[\"k\"][2]"), "delete item of a nested element");
		equal("2,3", run("put \"1,2,3\" into x\ndelete item 1 of x\nreturn x"), "a variable as before");
		equal("1\n2", run("return 1 & cr & 2"), "cr");
		String tried=run("put \"before\" into r\ntry\nget fld \"no such field\"\nput \"not reached\" into r\ncatch tErr\nput \"caught\" into r\nfinally\nput r & \" finally\" into r\nend try\nreturn r");
		equal("caught finally", tried, "try catch finally");
		equal("ok", run("try\nput 1 into x\ncatch e\nput \"bad\" into x\nend try\nreturn \"ok\""), "try without an error");
		throwing();
		System.out.println("OpenXTalkSyntaxTest: ok");
	}
}
