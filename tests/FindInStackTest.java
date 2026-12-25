import java.util.ArrayList;

/** Script Editor > Find in Stack: every script in the stack (stack, backgrounds, cards, their parts) is searched. */
public class FindInStackTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    static void add(OCardBase owner, OObject part) {
        owner.partsList.add(part);
        if (part instanceof OButton) owner.btnList.add((OButton) part);
        else owner.fldList.add((OField) part);
    }
    public static void main(String[] args) throws Exception {
        OStack stack = new OStack(null);
        stack.scriptList = new ArrayList<String>();
        stack.setScript("on openStack\n  put \"Hello\"\nend openStack");
        OCard card = new OCard(stack);
        card.id = 1;
        card.bg = new OBackground(stack);
        card.bg.id = card.bgid = 10;
        stack.bgCacheList.add(card.bg);
        stack.AddNewCard(card.id);
        card.setScript("on openCard\n  hello\n  put hello && hello\nend openCard");
        card.bg.setScript("-- background\non hello\n  beep\nend hello");
        OButton b = new OButton(card, 2);
        b.name = "Go";
        add(card, b);
        b.setScript("on mouseUp\n  HELLO\nend mouseUp");
        OField f = new OField(card.bg, 3);
        add(card.bg, f);
        f.setScript("on closeField\n  put empty into me\nend closeField");

        ArrayList<ScriptEditor.StackMatch> m = ScriptEditor.findInStack(stack, "hello", false);
        check(m.size() == 7, "case-insensitive matches: " + m.size());
        // order: stack, background, its parts, card, its parts
        check(m.get(0).object == stack && m.get(0).line == 1 && m.get(0).column == 7, "stack match");
        check(m.get(1).object == card.bg && m.get(1).line == 1, "bg 'on hello'");
        check(m.get(2).object == card.bg && m.get(2).line == 3, "bg 'end hello'");
        check(m.get(3).object == card && m.get(3).line == 1, "card 'hello'");
        check(m.get(4).object == card && m.get(4).line == 2 && m.get(4).column == 6, "card 'put hello && hello' first");
        check(m.get(5).object == card && m.get(5).line == 2 && m.get(5).column == 15, "card second hello on the same line");
        check(m.get(6).object == b && m.get(6).line == 1, "card button's HELLO found when ignoring case");
        for (ScriptEditor.StackMatch x : m) check(x.object != f, "field must not match");

        ArrayList<ScriptEditor.StackMatch> cs = ScriptEditor.findInStack(stack, "Hello", true);
        check(cs.size() == 1 && cs.get(0).object == stack, "case-sensitive: only the stack's \"Hello\"");
        check(ScriptEditor.findInStack(stack, "", false).isEmpty(), "empty needle finds nothing");
        check(ScriptEditor.findInStack(stack, "put empty", false).get(0).object == f, "bg field found");
        System.out.println("FindInStackTest OK");
    }
}
