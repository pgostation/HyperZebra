import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.TreeSet;

/**
 * A chunk number that is not whole stops the script, as in HyperCard (J-2.2, J-2.3 and 2.4: "Expected integer here"):
 * char 2.7 of "abcd", char -0.2, char 1 to 3.7, word/item/line 2.5, put into / delete char 2.5, a fraction in the outer
 * chunk of a nested one. HyperZebra took the floor (char 2.7 = "b", char -0.2 = all of the text). A whole number written with
 * a fraction part (2.0, 4 / 2, -1.0) is that number. A stack converted from OpenXTalk keeps reading a fraction without an
 * error, as OpenXTalk does. The HyperCard side is the Probe stack's groups group_fc_* (tools/probestack/scripts). Headless.
 */
public class FractionalChunkNumberTest {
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

	/** The script stops with HyperCard's "Expected integer here" */
	private static void integerError(String script, String label) throws Exception {
		String got;
		try{ got = "no error: ["+run(script)+"]"; }
		catch(xTalkException e){
			if("An integer is required here".equals(e.template())) return; //the English text, whatever the language shown
			got = "another error: "+e.sourceMessage();
		}
		throw new AssertionError(label+": expected the error \"An integer is required here\", "+got);
	}

	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk=new TTalk();
		init.invoke(TTalk.talk);

		// whole numbers, also written with a fraction part (HC J-2.2: char 2.0 / char (4 / 2) of "abcd" is "b")
		equal("b", run("return char 2 of \"abcd\""), "char 2");
		equal("b", run("return char 2.0 of \"abcd\""), "char 2.0");
		equal("b", run("return char 2.00 of \"abcd\""), "char 2.00");
		equal("b", run("return char (4 / 2) of \"abcd\""), "char (4 / 2)");
		equal("b", run("put 4 / 2 into n\nreturn char n of \"abcd\""), "char n, n = 4 / 2");
		equal("b", run("put 2.0 into n\nreturn char n of \"abcd\""), "char n, n = 2.0");
		equal("abc", run("return char 1.0 to 3.0 of \"abcdef\""), "char 1.0 to 3.0");
		equal("", run("return char 0.0 of \"abcd\""), "char 0.0 (as char 0)");
		equal("", run("return char 0 of \"abcd\""), "char 0");
		equal("abcd", run("return char -1.0 of \"abcd\""), "char -1.0 (the ordinal code for all of the text)");
		equal("d", run("return char -2.0 of \"abcd\""), "char -2.0 (the ordinal code for the last)");
		equal("b", run("return word 2.0 of \"a b c\""), "word 2.0");
		equal("b", run("return item 2.0 of \"a,b,c\""), "item 2.0");
		equal("b", run("return line 2.0 of (\"a\" & return & \"b\")"), "line 2.0");
		equal("c", run("return char 1 of item 2.0 of \"ab,cd\""), "char 1 of item 2.0");
		equal("aXcd", run("put \"abcd\" into z\nput \"X\" into char 2.0 of z\nreturn z"), "put into char 2.0");
		equal("acd", run("put \"abcd\" into z\ndelete char 2.0 of z\nreturn z"), "delete char 2.0");
		equal("ab,Xd", run("put \"ab,cd\" into z\nput \"X\" into char 1 of item 2.0 of z\nreturn z"), "put into char 1 of item 2.0");

		// not whole: HyperCard stops with "Expected integer here" (HyperZebra took the floor)
		integerError("return char 2.7 of \"abcd\"", "char 2.7");
		integerError("return char 2.5 of \"abcd\"", "char 2.5");
		integerError("return char 0.7 of \"abcd\"", "char 0.7 (was empty)");
		integerError("return char -0.2 of \"abcd\"", "char -0.2 (was all of the text)");
		integerError("return char -1.5 of \"abcd\"", "char -1.5");
		integerError("return char 1.5 to 3 of \"abcdef\"", "char 1.5 to 3");
		integerError("return char 1 to 3.7 of \"abcdef\"", "char 1 to 3.7");
		integerError("return word 2.5 of \"a b c\"", "word 2.5");
		integerError("return item 2.5 of \"a,b,c\"", "item 2.5");
		integerError("return line 2.5 of (\"a\" & return & \"b\" & return & \"c\")", "line 2.5");
		integerError("return char 1 of item 1.5 of \"ab,cd\"", "char 1 of item 1.5");
		integerError("put 2.5 into n\nreturn char n of \"abcd\"", "char n, n = 2.5");
		integerError("put 5 into n\nreturn char n / 2 of \"abcdef\"", "char n / 2, n = 5");
		integerError("put \"abcd\" into z\nput \"X\" into char 2.5 of z\nreturn z", "put into char 2.5");
		integerError("put \"ab,cd\" into z\nput \"X\" into char 1 of item 1.5 of z\nreturn z", "put into char 1 of item 1.5");
		integerError("put \"abcd\" into z\ndelete char 2.5 of z\nreturn z", "delete char 2.5");

		// a stack converted from OpenXTalk: no error, as before (OpenXTalk takes a number where an integer is wanted)
		OStack stack = new OStack(null);
		OCard card = new OCard(stack); card.id = 1; stack.curCard = card;
		OBackground bg = new OBackground(stack); card.bg = bg;
		bg.viewCard = card; card.parent = bg; bg.parent = stack;
		HZ.setStack(stack);
		integerError("return char 2.7 of \"abcd\"", "a HyperCard-style stack in use");
		stack.oxtOrigin = true;
		equal("b", run("return char 2.7 of \"abcd\""), "char 2.7 in a stack from OpenXTalk");
		equal("aXcd", run("put \"abcd\" into z\nput \"X\" into char 2.5 of z\nreturn z"), "put into char 2.5 in a stack from OpenXTalk");
		stack.oxtOrigin = false;
		HZ.setStack(null);

		System.out.println("FractionalChunkNumberTest: ok");
	}
}
