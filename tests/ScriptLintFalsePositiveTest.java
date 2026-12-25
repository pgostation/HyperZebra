import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/**
 * The Script Editor's checks (ScriptArea.analyzeScript, ScriptLint) on what runs: lines HyperCard and HyperZebra run without
 * an error are never errors (Dec 2026 sweep of 510 stacks: exit to top, global (x), if … then repeat, repeat with i = 1to 5,
 * if( … ), setProp/Command calls inside a handler, notes outside handlers, a built-in command a handler on the path takes);
 * a quote not closed is a warning; and the real mistakes next to them are still errors.
 */
public class ScriptLintFalsePositiveTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** The diagnostics, as "line E|W text" (line from 1) */
	private static List<String> lint(ScriptLint.Names names, String... lines) {
		List<String> out = new ArrayList<>();
		for (ScriptArea.ScriptDiagnostic d : ScriptArea.analyzeScript(String.join("\n", lines), names))
			out.add((d.line + 1) + " " + (d.warning ? "W " : "E ") + d.english);
		return out;
	}
	private static List<String> errors(List<String> all) {
		List<String> e = new ArrayList<>();
		for (String s : all) if (s.contains(" E ")) e.add(s);
		return e;
	}
	private static boolean has(List<String> all, int line, String kind, String text) {
		for (String s : all) if (s.startsWith(line + " " + kind + " ") && s.contains(text)) return true;
		return false;
	}

	public static void main(String[] args) throws Exception {
		Method init = TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		ScriptLint.Names names = new ScriptLint.Names();

		// ---- what runs: no errors
		List<String> d = lint(names,
			"This stack (c) 1990. Notes: 1) remember \"quotes",   // notes outside handlers: never read
			"repeat this later",
			"else see above",
			"on fp1",
			"  exit to top",                                       // LiveCode's exit to HyperCard
			"end fp1",
			"on fp2 a",
			"  global (gB17Paren)",                                // HC J-2.3 declares gB17Paren
			"  global (the short name of me)",
			"  if a then repeat 2",                                // runs to its end repeat (TTalk.openRepeatEnd)
			"    put 1 into x",
			"  end repeat",
			"  if a = 1",
			"  then repeat 3 times",
			"    add 1 to n",
			"  end repeat",
			"  repeat with i = 1to 5",                             // 1 and to
			"    put i into y",
			"  end repeat",
			"  if( a < 1700 ) then put 4 into w",                  // DateTime's if(
			"  else if a < 1800 then put 5 into w",
			"  else put 9 into w",
			"  setProp a, b",                                      // a call of a handler named setProp inside a handler
			"  Command the result",                                // HyperBird: a handler named command
			"  put exists(x) into e",
			"end fp2",
			"private command undo.Store p",                        // RevRefactor: two handlers, not one twice
			"end undo.Store",
			"private command undo.Push p",
			"end undo.Push");
		check(errors(d).isEmpty(), "correct HyperTalk has no errors: " + d);
		check(!d.toString().contains("exists") && !d.toString().contains("already defined"), "exists is a function; undo.Store and undo.Push differ: " + d);

		// a quote not closed: the runtime reads text to the end of the line, so a warning
		d = lint(names, "on q", "  put \"abc into z", "end q");
		check(d.size() == 1 && has(d, 2, "W", "String literal is not closed."), "unclosed quote: " + d);

		// a built-in command a handler on the message path keeps: that handler's call (築地より鯛を込めて's TYPE)
		ScriptLint.Names typing = new ScriptLint.Names();
		typing.takenOnPath.add("type");
		check(errors(lint(typing, "on mouseUp", "  TYPE", "end mouseUp")).isEmpty(), "TYPE alone for the stack's on TYPE");
		check(has(lint(names, "on mouseUp", "  type", "end mouseUp"), 2, "E", "type needs more words."), "type alone with no handler");
		check(has(lint(names, "on mouseUp", "  throw", "end mouseUp"), 2, "E", "throw needs more words."), "throw without a text (the run refuses it too)");
		check(lint(names, "on mouseUp", "  try", "    throw \"x\" & 1", "  catch e", "    throw e", "  end try", "end mouseUp").isEmpty(), "throw <text>");
		check(errors(lint(names, "on add", "end add", "on mouseUp", "  add 5", "end mouseUp")).isEmpty(), "the script's own on add");
		// keywords are never messages: do alone is wrong even beside an on do
		check(has(lint(names, "on do", "end do", "on mouseUp", "  do", "end mouseUp"), 4, "E", "do needs more words."), "do alone");

		// which handlers keep a message: one that passes it hands the same words to HyperZebra
		HashSet<String> kept = new HashSet<>();
		ScriptLint.takenHandlers(Arrays.asList("on type", "  beep", "end type", "on set p", "  pass set -- on", "end set",
			"function put", "end put", "on go x", "  if x is empty then pass go", "end go", "on answer -- pass answer", "end answer"), kept);
		check(kept.equals(new HashSet<>(Arrays.asList("type", "answer"))), "kept: " + kept);

		// into/after/before as a variable: a handler runs it (Mosslight's put eDrafts into before … put before into eDrafts),
		// HyperCard J-2.3 does not compile the name: a warning on both lines, no error
		d = lint(names, "on keep", "  put eDrafts into before", "  put before into eDrafts", "  put into into y", "end keep");
		check(errors(d).isEmpty() && has(d, 2, "W", "before is a keyword") && has(d, 3, "W", "before is a keyword")
			&& has(d, 4, "W", "into is a keyword"), "a keyword as a variable: " + d);
		// with no value at all it is still the error
		check(has(lint(names, "on keep", "  put before x", "end keep"), 2, "E", "put needs a value before before"), "put before x");

		// ---- the real mistakes stay errors
		d = lint(names,
			"on bad1",
			"  exit to",
			"  put x into",
			"  set the hilite of me",
			"  do",
			"  put (1 + 2 into y",                                 // brackets are matched line by line now
			"  put 1 + 2) into y",
			"  repeat with i = 1 5",
			"  end repeat",
			"  else repeat with x = 1 to 2",                       // HC J-2.3 rejects else repeat … end if (A28)
			"    put 1 into q",
			"  end repeat",
			"  end if",
			"end bad1");
		check(has(d, 2, "E", "exit must be followed by") && has(d, 3, "E", "into needs a container") && has(d, 4, "E", "set needs to")
			&& has(d, 5, "E", "do needs more words") && has(d, 6, "E", "Opening parenthesis is not closed")
			&& has(d, 7, "E", "Closing parenthesis has no matching") && has(d, 8, "E", "repeat with requires")
			&& has(d, 10, "E", "else has no matching if") && has(d, 13, "E", "end if has no matching if"), "mistakes: " + d);
		d = lint(names, "on a", "  if x then", "    beep", "end a", "on b", "  repeat 3", "end b");
		check(has(d, 2, "E", "not closed with end if") && has(d, 6, "E", "repeat"), "an if and a repeat not closed: " + d);
		d = lint(names, "on c", "  put 1 into x", "on d", "end d");
		check(has(d, 1, "E", "Handler \"c\" is not closed"), "a handler not closed: " + d);
		System.out.println("ScriptLintFalsePositiveTest OK");
	}
}
