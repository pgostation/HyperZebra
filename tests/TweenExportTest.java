import java.util.ArrayList;
import java.util.List;

/**
 * Tweens for OpenXTalk (TweenExport, TWEEN-SPEC-ja.md §14): the lines rewritten as calls of hzTween - the forms of tween, stop
 * tween and stop tweens, the tweening of and the tweens in expressions, values with commas of their own, objects OpenXTalk has
 * and has not, after then and else, a line that goes on - and what stays as it was (a handler of the stack's own named tween,
 * texts, comments, waits of a stack without tweens); the handlers put into the stack's script once. How they move in
 * OpenXTalk itself: tools/oxt-export/tween-check.sh.
 */
public class TweenExportTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	/** One line rewritten */
	private static void line(String hz, String oxt) {
		int[] count = new int[2];
		String now = TweenExport.rewrite(hz, count);
		check(now.equals(oxt), hz + "\n  became   " + now + "\n  expected " + oxt);
		check(hz.equals(oxt) == (count[0] + count[1] == 0), "counted: " + hz + " " + count[0] + " " + count[1]);
	}

	public static void main(String[] args) throws Exception {
		String me = ", the long id of me";
		// the property of an object
		line("  tween the loc of card button \"B\" to 300,200 in 0.5 seconds",
			"  hzTween the long id of card button \"B\", \"loc\", empty, \"300,200\", \"to\", 500, \"ease\", 0, 1, false, empty" + me);
		line("tween the loc of card button \"B\" by 40,-30 in 250 milliseconds with easing \"linear\" -- up",
			"hzTween the long id of card button \"B\", \"loc\", empty, \"40,-30\", \"by\", 250, \"linear\", 0, 1, false, empty" + me + " -- up");
		line("tween the loc of me from 10,10 to 100,50 in 30 ticks with easing \"bounce\" after 0.3 seconds looping 3 times back and forth as \"swing\"",
			"hzTween the long id of me, \"loc\", \"10,10\", \"100,50\", \"from to\", 500, \"bounce\", 300, 3, true, \"swing\"" + me);
		line("tween the opacity of card shape id 5 to 0 in 1 second looping back and forth as \"a\" & i",
			"hzTween the long id of card shape id 5, \"opacity\", empty, 0, \"to\", 1000, \"ease\", 0, 0, true, (\"a\" & i)" + me);
		line("tween the loc of sprite tName of this card to x + 1, (item 2 of y) * 2 in t / 2 seconds",
			"hzTween hzTweenSprite(tName), \"loc\", empty, (x + 1) & \",\" & ((item 2 of y) * 2), \"to\", (t / 2) * 1000, \"ease\", 0, 1, false, empty" + me);
		line("tween the left of it from char 1 to 3 of tText to tEnd in n ticks",
			"hzTween the long id of it, \"left\", (char 1 to 3 of tText), tEnd, \"from to\", (n) * 1000 / 60, \"ease\", 0, 1, false, empty" + me);
		// what OpenXTalk has no object for: its name
		line("tween the position of model3D \"Crate\" to 1,2,3 in 1 second", "hzTween \"model3D Crate\", \"position\", empty, \"1,2,3\", \"to\", 1000, \"ease\", 0, 1, false, empty" + me);
		line("tween the scale of card model3D (\"Tile\" & i) to 2 in 1 second", "hzTween (\"model3D \" & ((\"Tile\" & i))), \"scale\", empty, 2, \"to\", 1000, \"ease\", 0, 1, false, empty" + me);
		line("tween the color of material3D 1 of model3D \"Crate\" to \"0,0,0\" in 1 sec", "hzTween \"material3D 1\", \"color\", empty, \"0,0,0\", \"to\", 1000, \"ease\", 0, 1, false, empty" + me);
		line("tween the loc of sprite \"Hero\" of card 2 to 1,2 in 1 second", "hzTween the long id of sprite \"Hero\" of card 2, \"loc\", empty, \"1,2\", \"to\", 1000, \"ease\", 0, 1, false, empty" + me);
		line("stop tweens of card sprite id 3", "hzStopTweens (\"sprite id \" & (3)), false");
		// a value of its own
		line("tween \"score\" from 0 to 120 in 0.8 seconds with easing \"easeOut\"", "hzTween empty, empty, 0, 120, \"from to\", 800, \"easeOut\", 0, 1, false, \"score\"" + me);
		line("tween \"n\" & i from a by 1,-1 in 1 second", "hzTween empty, empty, a, \"1,-1\", \"from by\", 1000, \"ease\", 0, 1, false, (\"n\" & i)" + me);
		// stop, the functions
		line("stop tween \"go\"", "hzStopTween \"go\", false");
		line("stop tween \"go\" & i at end", "hzStopTween (\"go\" & i), true");
		line("stop tweens", "hzStopTweens empty, false");
		line("stop tweens at end", "hzStopTweens empty, true");
		line("stop tweens of card button \"B\" at end", "hzStopTweens the long id of card button \"B\", true");
		line("put the tweening of sprite \"Boy\" && the tweens into x", "put hzTweening(hzTweenSprite(\"Boy\")) && hzTweens() into x");
		line("if not the tweening of card field id 3 of this card and x then beep", "if not hzTweening(the long id of card field id 3 of this card) and x then beep");
		line("if the tweening of the target then exit mouseUp", "if hzTweening(the long id of the target) then exit mouseUp");
		line("if the tweening of model3D \"Crate\" then exit mouseUp", "if hzTweening(\"model3D Crate\") then exit mouseUp");
		// after then and else; a line that goes on
		line("if x then tween the left of me to 5 in 1 second else stop tweens of me",
			"if x then hzTween the long id of me, \"left\", empty, 5, \"to\", 1000, \"ease\", 0, 1, false, empty" + me + " else hzStopTweens the long id of me, false");
		line("tween the left of me ¬\n  to 5 in 1 second\nbeep", "hzTween the long id of me, \"left\", empty, 5, \"to\", 1000, \"ease\", 0, 1, false, empty" + me + "\nbeep");
		// the waits (OpenXTalk sends no timed message meanwhile), the pause
		line("  wait until not the tweening of me", "  repeat until not hzTweening(the long id of me)\n    hzTweenWait 10\n  end repeat");
		line("wait while the tweens contains \"go\"", "repeat while hzTweens() contains \"go\"\n  hzTweenWait 10\nend repeat");
		line("if x then wait for 2 seconds", "if x then hzTweenWait 2000");
		line("wait 30", "hzTweenWait 500");
		line("wait n ticks", "hzTweenWait (n) * 1000 / 60");
		line("wait 1 second with messages", "wait 1 second with messages");
		line("pause game", "hzPauseTweens");
		line("resume game", "hzResumeTweens");
		// what is none of them
		for (String same : new String[] {"tween x, \"position\", 5", "tween", "on tween a, b", "-- tween the loc of me to 1,2 in 1 second", "put \"stop tweens\" into the tweened of me",
			"tween the loc of me to 1,2", "stop music", "put tweens into x", "the tweenings of x", ""}) line(same, same);

		// a stack: its handlers once, in the stack's script; a stack without tweens as it was
		OStack st = new OStack(null);
		OBackground bg = new OBackground(st);
		bg.id = 2;
		st.bgCacheList.add(bg);
		OCard cd = new OCard(st);
		cd.id = 3; cd.bgid = bg.id; cd.bg = bg;
		st.cdCacheList.add(cd);
		st.setScript("on openStack\n  wait 10 ticks\nend openStack");
		cd.setScript("on mouseUp\n  wait 1 second\nend mouseUp");
		check(TweenExport.toScripts(st) == 0 && cd.scriptList.contains("  wait 1 second"), "a stack without tweens keeps its waits");
		cd.setScript("on mouseUp\n  tween the loc of me to 5,6 in 1 second\n  wait 1 second\nend mouseUp");
		check(TweenExport.toScripts(st) == 1, "one tween line");
		String own = String.join("\n", st.scriptList), card = String.join("\n", cd.scriptList);
		check(own.startsWith("on openStack\n  hzTweenWait ") && own.contains("\non hzTween pObject, ") && own.indexOf("on hzTween pObject") == own.lastIndexOf("on hzTween pObject"), own.substring(0, 200));
		check(card.equals("on mouseUp\n  hzTween the long id of me, \"loc\", empty, \"5,6\", \"to\", 1000, \"ease\", 0, 1, false, empty, the long id of me\n  hzTweenWait 1000\nend mouseUp"), card);
		handlers();
		System.out.println("TweenExportTest: OK");
		System.exit(0);
	}

	/**
	 * OpenXTalk refuses a whole script for one line: each handler closed by its name, and no one-line if right before an else
	 * on a line of its own (OpenXTalk gives it that else).
	 */
	private static void handlers() {
		String open = null;
		List<String> blocks = new ArrayList<>();
		String before = "";
		for (String raw : TweenExport.HANDLERS.split("\n")) {
			String l = raw.strip();
			if (l.startsWith("--") || l.isEmpty()) continue;
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(on|function) (\\w+).*").matcher(l);
			if (open == null) {
				if (l.startsWith("local ")) continue;
				check(m.matches(), "not in a handler: " + l);
				open = m.group(2);
				blocks.clear();
			} else if (l.equals("end " + open)) { check(blocks.isEmpty(), open + " ends in " + blocks); open = null; }
			else if (l.startsWith("if ") && l.endsWith(" then")) blocks.add("if");
			else if (l.startsWith("repeat")) blocks.add("repeat");
			else if (l.startsWith("switch ")) blocks.add("switch");
			else if (l.equals("try")) blocks.add("try");
			else if (l.startsWith("end ")) {
				check(!blocks.isEmpty() && l.equals("end " + blocks.get(blocks.size() - 1)), open + ": " + l + " in " + blocks);
				blocks.remove(blocks.size() - 1);
			} else if (l.startsWith("else")) check(l.equals("else") || l.endsWith(" then"), open + ": " + l);
			if (l.startsWith("else")) check(!(before.startsWith("if ") && !before.endsWith(" then")), open + ": an else after the one-line if: " + before);
			before = l;
		}
		check(open == null, "not closed: " + open);
	}
}
