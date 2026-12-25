import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * The script lint's warning for a negative chunk number written in a script (ScriptLint.negativeChunks): word -1 of x is
 * HyperCard's ordinal code for the whole text in HyperZebraTalk (TTalk.ordinalCode, HC J-2.3), not LiveCode's last word.
 * Warned in a HyperZebra stack, with what the chunk is and the line that counts from the end; not in a stack from OpenXTalk
 * (OStack.oxtOrigin), where the runtime counts from the end; never for values such as put -1 into n or a 3D position.
 */
public class NegativeChunkLintTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** The negative-chunk warnings of a handler's body lines, as "line: text" (English) */
	private static List<String> warnings(ScriptLint.Names names, String... body) {
		ArrayList<String> lines = new ArrayList<>();
		lines.add("on mouseUp");
		for (String b : body) lines.add("  " + b);
		lines.add("end mouseUp");
		List<String> found = new ArrayList<>();
		ScriptLint.check(lines, names, (line, warning, message, args) -> {
			if (message.contains("ordinal code")) {
				check(warning, "a warning, not an error: " + message);
				found.add(line + ": " + International.format(message, args));
			}
		});
		return found;
	}

	private static ScriptLint.Names names(boolean oxt) {
		ScriptLint.Names n = new ScriptLint.Names();
		n.oxt = oxt;
		return n;
	}

	public static void main(String[] args) throws Exception {
		Method init = TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		ScriptLint.Names hz = names(false), oxt = names(true);

		// the Starwell line: word -1 is the whole text, and the warning says how to get the last word
		List<String> w = warnings(hz, "put word -1 of b into cj");
		check(w.size() == 1 && w.get(0).startsWith("1: word -1 is the whole text in HyperZebraTalk, not the last word")
			&& w.get(0).endsWith("For the last word write: the last word of b"), "word -1: " + w);
		check(warnings(oxt, "put word -1 of b into cj").isEmpty(), "an OpenXTalk stack counts from the end: no warning");

		// the other codes: -2 is the last, then the general code list; the line that counts from the end
		w = warnings(hz, "put line -2 of fld \"Log\" into x");
		check(w.size() == 1 && w.get(0).contains("line -2 is the last line in HyperZebraTalk, not the one before it")
			&& w.get(0).endsWith("write: line (the number of lines of fld \"Log\") - 1 of fld \"Log\""), "line -2: " + w);
		w = warnings(hz, "get item -3 of myList");
		check(w.size() == 1 && w.get(0).contains("item -3 is not a count from the end") && w.get(0).contains("-3 the middle item")
			&& w.get(0).endsWith("write: item (the number of items of myList) - 2 of myList"), "item -3 (the script's own case): " + w);
		w = warnings(hz, "delete char - 7 of s");
		check(w.size() == 1 && w.get(0).contains("char -7 is not a count from the end") && w.get(0).endsWith("char (the number of chars of s) - 6 of s"),
			"char - 7 (a space after the minus): " + w);

		// ranges: a negative end ends before the start; a negative start is no count from the end either
		w = warnings(hz, "put char 1 to -2 of x into y");
		check(w.size() == 1 && w.get(0).contains("char 1 to -2 ends before it starts")
			&& w.get(0).endsWith("write: char 1 to (the number of chars of x) - 1 of x"), "char 1 to -2: " + w);
		w = warnings(hz, "put word i + 1 to -1 of x into y");
		check(w.size() == 1 && w.get(0).contains("word i + 1 to -1 ends before it starts")
			&& w.get(0).endsWith("write: word i + 1 to (the number of words of x) of x"), "a start that is an expression: " + w);
		w = warnings(hz, "put character -3 to -1 of line 2 of t into y");
		check(w.size() == 1 && w.get(0).contains("character -3 to -1 does not count from the end")
			&& w.get(0).endsWith("write: character (the number of characters of line 2 of t) - 2 to (the number of characters of line 2 of t) of line 2 of t"),
			"a negative start, a container with of: " + w);
		check(warnings(oxt, "put char 1 to -2 of x into y", "get item -3 to -1 of x").isEmpty(), "ranges in an OpenXTalk stack");

		// in conditions, in a then branch, with in; the container quoted as written; a long container is …
		w = warnings(hz, "if line -1 of fld \"Name\" is empty then beep", "if x then delete item -2 in tList", "put word -1 of (the long name of me & \"x\") into y");
		check(w.size() == 3 && w.get(0).startsWith("1: ") && w.get(0).endsWith("the last line of fld \"Name\"")
			&& w.get(1).startsWith("2: ") && w.get(1).endsWith("item (the number of items of tList) - 1 of tList")
			&& w.get(2).startsWith("3: ") && w.get(2).endsWith("the last word of (the long name of me & \"x\")"), "conditions and branches: " + w);
		w = warnings(hz, "put word -1 of a & b into y", "put word -1 of thisIsMyVariable into y");
		check(w.size() == 2 && w.get(0).endsWith("the last word of a") && w.get(1).endsWith("the last word of thisIsMyVariable"),
			"the container ends at an operator; its case is kept: " + w);

		// not chunk numbers: values, positions, a number worked out, a menu's items, chunks of positive numbers
		w = warnings(hz,
			"put -1 into n",
			"put -1 into item 2 of x",
			"put word 2 of x into y",
			"put word n of x into y",
			"put word -n of x into y",
			"put word 1 - k of x into y",
			"put word -1 + k of x into y",
			"put char 2 to n of x into y",
			"put the number of words of x - 1 into y",
			"set the position of node \"a\" to -12 + i, 0, -9",
			"set the loc of btn (item 1 of x) to -5, 3",
			"set the textSize of char 1 of fld 1 to -2",
			"repeat with i = -1 to -5",
			"disable item -1 of menu \"File\"",
			"put \"word -1 of x\" into y -- word -1 of x in a comment",
			"put word -1.5 of x into y");
		check(w.isEmpty(), "values are not reported: " + w);

		// lines outside handlers are notes (HyperCard does not run them): not checked
		List<String> outside = new ArrayList<>();
		ScriptLint.check(new ArrayList<>(List.of("put word -1 of x into y", "on mouseUp", "end mouseUp")), hz,
			(line, warning, message, a) -> { if (message.contains("ordinal code")) outside.add(message); });
		check(outside.isEmpty(), "a note outside handlers: " + outside);

		// the Script Editor's problems (analyzeScript): a warning only; a script outside a stack (no names) is HyperZebraTalk
		java.util.ArrayList<ScriptArea.ScriptDiagnostic> found = ScriptArea.analyzeScript("on mouseUp\n  put word -1 of b into cj\nend mouseUp", hz);
		check(found.size() == 1 && found.get(0).warning && found.get(0).line == 1 && found.get(0).english.contains("whole text"), "the editor's problem: " + found);
		check(ScriptArea.analyzeScript("on mouseUp\n  put word -1 of b into cj\nend mouseUp", oxt).isEmpty(), "none in the editor of an OpenXTalk stack");
		check(warnings(null, "put word -1 of b into cj").size() == 1, "a script outside a stack, no stack in use: HyperZebraTalk");

		// a real stack (the headless core's): ScriptLint.namesFor (the Script Editor) takes oxtOrigin from the script's stack
		OStack stack = new OStack(null);
		OCard card = new OCard(stack); card.id = 1; stack.curCard = card; HZ.setStack(stack);
		OBackground bg = new OBackground(stack); card.bg = bg;
		bg.viewCard = card; card.parent = bg; bg.parent = stack;
		OButton btn = new OButton(card, 1); btn.name = "Go";
		card.btnList.add(btn); card.partsList.add(btn);
		ScriptLint.Names forHz = ScriptLint.namesFor(btn);
		check(forHz != null && !forHz.oxt, "a HyperZebra stack's names");
		check(warnings(forHz, "put word -1 of b into cj").size() == 1, "warned in a HyperZebra stack");
		stack.oxtOrigin = true;
		ScriptLint.Names forOxt = ScriptLint.namesFor(btn);
		check(forOxt != null && forOxt.oxt, "an OpenXTalk stack's names");
		check(warnings(forOxt, "put word -1 of b into cj").isEmpty(), "not warned in an OpenXTalk stack");
		check(warnings(null, "put word -1 of b into cj").isEmpty(), "a script outside a stack while an OpenXTalk stack is in use");
		HZ.setStack(null);

		// every language has the warnings (translated, the values kept)
		for (String language : List.of("ja", "de", "fr", "zh-Hant")) {
			String saved = PCARD.language;
			try {
				PCARD.language = language;
				International.Catalog.forgetLoaded();
				String shown = found.get(0).message();
				check(!shown.equals(found.get(0).english) && shown.contains("word -1") && shown.contains("the last word of b"), language + ": " + shown);
			} finally { PCARD.language = saved; International.Catalog.forgetLoaded(); }
		}
		System.out.println("Negative chunk lint tests passed.");
	}
}
