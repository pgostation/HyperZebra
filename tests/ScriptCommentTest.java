import java.util.Arrays;

/** The script editor's Comment / Uncomment (Command-hyphen / Command-=): whole lines, the insertion point's line without a selection. */
public class ScriptCommentTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static String run(String text, int start, int end, boolean comment) {
        int[] r = SEMenuListener.commentLineRange(text, start, end);
        String lines = text.substring(r[0], r[1]);
        return text.substring(0, r[0]) + (comment ? SEMenuListener.commentLines(lines) : SEMenuListener.uncommentLines(lines)) + text.substring(r[1]);
    }

    public static void main(String[] args) {
        String script = "on mouseUp\n  put 1 into x\n  beep\nend mouseUp";
        // no selection: the insertion point's line, also at the very start of the script
        check(run(script, 15, 15, true).equals("on mouseUp\n  -- put 1 into x\n  beep\nend mouseUp"), "caret line commented");
        check(run(script, 0, 0, true).equals("-- on mouseUp\n  put 1 into x\n  beep\nend mouseUp"), "first line commented");
        check(run("on mouseUp\n  -- put 1 into x\nend mouseUp", 20, 20, false).equals("on mouseUp\n  put 1 into x\nend mouseUp"), "caret line uncommented");
        // a selection: every line it touches; one ending at the start of a line leaves that line out
        String two = run(script, 13, 27, true);
        check(two.equals("on mouseUp\n  -- put 1 into x\n  -- beep\nend mouseUp"), "two lines commented: " + two);
        check(Arrays.equals(SEMenuListener.commentLineRange(script, 11, 26), new int[]{11, 25}), "selection to a line start stops before it");
        check(run(two, 11, 34, false).equals(script), "two lines uncommented");
        // round trip keeps what is after the comment mark; only one -- goes
        check(SEMenuListener.uncommentLines("  -- -1").equals("  -1"), "a minus after the mark stays");
        check(SEMenuListener.uncommentLines("----x").equals("--x"), "one -- at a time");
        // commented blank lines (made by Comment on an empty line) uncomment without an error
        check(SEMenuListener.uncommentLines("  -- ").equals("  "), "blank commented line");
        check(SEMenuListener.uncommentLines("--").equals(""), "bare --");
        check(SEMenuListener.uncommentLines("put x").equals("put x"), "uncommented line stays");
        check(SEMenuListener.commentLines("a\n\nb").equals("-- a\n\n-- b"), "blank lines in a block stay blank");
        check(SEMenuListener.commentLines("").equals("-- "), "a single empty line is commented");
        check(run("x", 5, 9, true).equals("-- x"), "range clamped to the text");
        System.out.println("ScriptCommentTest passed");
    }
}
