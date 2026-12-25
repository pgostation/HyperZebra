import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * The script lint's warning for lines HyperZebra accepts and runs without any effect (ScriptLint.withoutEffect), so that a
 * script brought from HyperCard or OpenXTalk goes on: insert … into back/front and set … of a player, audioclip, videoclip
 * or widget (OpenXTalk stacks only), set the backgroundColor of part of a field's text, set … of a menuItem of HyperCard's
 * Font/Style/Paint/Options/Patterns menu. The lines that do something (the whole field's colour, a chunk's textColor, insert
 * panel template) get no warning.
 */
public class NoEffectLintTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static final String[] MARKS = {"does nothing"};

	/** The no-effect warnings of a handler's body lines, as "line: text" (English) */
	private static List<String> warnings(boolean oxt, String... body) {
		ArrayList<String> lines = new ArrayList<>();
		lines.add("on mouseUp");
		for (String b : body) lines.add("  " + b);
		lines.add("end mouseUp");
		ScriptLint.Names names = new ScriptLint.Names();
		names.oxt = oxt;
		List<String> found = new ArrayList<>();
		ScriptLint.check(lines, names, (line, warning, message, args) -> {
			for (String m : MARKS) if (message.contains(m)) {
				check(warning, "a warning, not an error: " + message);
				found.add(line + ": " + International.format(message, args));
			}
		});
		return found;
	}

	public static void main(String[] args) throws Exception {
		Method init = TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);

		List<String> w = warnings(true, "insert the script of btn \"Lib\" into back");
		check(w.size() == 1 && w.get(0).startsWith("1: insert … into back or front does nothing"), "insert into back (OpenXTalk): " + w);
		check(warnings(false, "insert panel template \"Bar\" into this card").isEmpty(), "insert panel template does something: " + w);

		w = warnings(true, "set the filename of player \"Intro\" to \"intro.mov\"");
		check(w.size() == 1 && w.get(0).equals("1: HyperZebra has no player objects: setting the filename of one does nothing"), "player: " + w);
		w = warnings(true, "set the visible of widget \"Clock\" of this card to false");
		check(w.size() == 1 && w.get(0).contains("no widget objects"), "widget: " + w);
		check(warnings(false, "set the filename of player \"Intro\" to \"x\"").isEmpty(), "a HyperZebra stack: not checked (its own error at run time)");

		w = warnings(false, "set the textStyle of menuItem 2 of menu \"Style\" to bold");
		check(w.size() == 1 && w.get(0).equals("1: HyperZebra has no Style menu (it is HyperCard's): setting the textstyle of its items does nothing"),
			"HyperCard's Style menu: " + w);
		check(warnings(false, "set the enabled of menuItem 2 of menu \"Edit\" to false").isEmpty(), "the Edit menu is there");

		w = warnings(false, "set the backgroundColor of word 2 of cd fld 1 to \"red\"");
		check(w.size() == 1 && w.get(0).contains("setting the backgroundcolor of part of a field's text does nothing"), "chunk backgroundColor: " + w);
		w = warnings(false, "set the backColor of line 3 to 4 of field \"Log\" to 255,255,0");
		check(w.size() == 1, "chunk backColor: " + w);
		check(warnings(false, "set the backColor of cd fld 1 to \"red\"", "set the textColor of word 2 of fld 1 to \"red\"",
			"set the backgroundColor of btn \"Line\" to \"red\"").isEmpty(), "the whole field, a chunk's text colour, a button: no warning");
		System.out.println("NoEffectLintTest: OK");
	}
}
