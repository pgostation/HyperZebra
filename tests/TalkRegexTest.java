import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.TreeSet;

/** matchText / matchChunk / replaceText (TalkRegex) from HyperTalk. */
public class TalkRegexTest {
	private static void equal(String expected, String actual, String label) {
		if(!expected.equals(actual)) throw new AssertionError(label+": expected ["+expected+"], got ["+actual+"]");
	}

	private static MemoryData memory() {
		MemoryData data=new MemoryData();
		data.treeset=new TreeSet<>();
		data.nameList=new ArrayList<>();
		data.valueList=new ArrayList<>();
		return data;
	}

	private static String run(String script) throws Exception {
		Method method=TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class,
			String.class, String.class, MemoryData.class, String[].class, int.class);
		method.setAccessible(true);
		Result r=(Result)method.invoke(TTalk.talk, null, null, "test", script, memory(), new String[0], 1);
		return r.theResult;
	}

	private static void expectError(String script, String label) throws Exception {
		try { run(script); throw new AssertionError(label+": accepted"); }
		catch(InvocationTargetException e) {
			if(!(e.getCause() instanceof xTalkException)) throw e;
		}
	}

	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk=new TTalk();
		init.invoke(TTalk.talk);

		equal("true", run("return matchText(\"Order 2026-09-26 shipped\", \"[0-9]{4}-[0-9]{2}\")"), "matchText true");
		equal("false", run("return matchText(\"no date\", \"[0-9]{4}\")"), "matchText false");
		equal("true,2026,09,26", run("get matchText(\"Order 2026-09-26\", \"(\\d{4})-(\\d\\d)-(\\d\\d)\", y, m, d)\nreturn it & \",\" & y & \",\" & m & \",\" & d"), "matchText groups into variables");
		equal("false,,", run("put \"old\" into y\nput \"old\" into m\nget matchText(\"none\", \"(\\d+)-(\\d+)\", y, m)\nreturn it & \",\" & y & \",\" & m"), "variables emptied when nothing matches");
		equal("true,ab,", run("get matchText(\"ab\", \"(ab)(x)?\", a, b)\nreturn it & \",\" & a & \",\" & b"), "a group that took no part is empty");
		equal("true", run("return matchText(\"HELLO\", \"(?i)hello\")"), "(?i) ignores case");
		equal("true,7,10", run("get matchChunk(\"Order 2026-09\", \"(\\d{4})\", s, e)\nreturn it & \",\" & s & \",\" & e"), "matchChunk group positions");
		equal("3,5", run("get matchChunk(\"abcdef\", \"cde\", s, e)\nreturn s & \",\" & e"), "matchChunk without groups gives the whole match");
		equal("true", run("return matchChunk(\"abc\", \"b\")"), "matchChunk with two arguments");
		equal("2026/09/26", run("return replaceText(\"2026-09-26\", \"-\", \"/\")"), "replaceText every match");
		equal("26.09.2026", run("return replaceText(\"2026-09-26\", \"(\\d+)-(\\d+)-(\\d+)\", \"\\3.\\2.\\1\")"), "backslash group references");
		equal("26.09.2026", run("return replaceText(\"2026-09-26\", \"(\\d+)-(\\d+)-(\\d+)\", \"$3.$2.$1\")"), "dollar group references");
		equal("2026年", run("return replaceText(\"2026\", \"(?<y>\\d+)\", \"${y}年\")"), "named group reference");
		equal("price $5.00", run("return replaceText(\"price X\", \"X\", \"$5.00\")"), "a dollar without such a group stays");
		equal("a\\b", run("return replaceText(\"a/b\", \"/\", \"\\\\\")"), "double backslash is one backslash");
		equal("-a-b-", run("return replaceText(\"ab\", \"x*\", \"-\")"), "empty matches step through the text");
		equal("日本語", run("return replaceText(\"日本 語\", \"\\s\", empty)"), "Japanese text");
		equal("Taro", run("get matchText(\"name=Taro;\", \"name=([^;]+)\", who)\nreturn who"), "extract a value");
		equal("7", run("if matchText(\"a7\", \"(\\d)\", n) then\nreturn n\nend if\nreturn \"no\""), "matchText with variables in an if");
		equal("a-B", run("put \"a\" into x\nreturn x & \"-\" & replaceText(\"b\", \"b\", \"B\")"), "replaceText inside an expression");
		expectError("return matchText(\"abc\", \"(\")", "bad pattern is a script error");
		expectError("get matchText(\"abc\", \"(b)\", \"notAVariable\")", "a quoted string is not a variable");
		expectError("return replaceText(\"abc\", \"b\")", "replaceText needs three arguments");
		System.out.println("TalkRegex tests passed.");
	}
}
