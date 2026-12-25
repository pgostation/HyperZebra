import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.InputMethodEvent;
import java.awt.event.KeyEvent;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** The script editor's completion (ScriptCompletion): what is offered where, and the argument hints; with a display also
 * the popup in a real editor (typing, choosing, an input method composing). -Dout=dir writes a screenshot. */
public class ScriptCompletionTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    /** text with | as the caret */
    static ScriptCompletion.Result at(String text, ScriptCompletion.Scope scope) {
        int caret = text.indexOf('|');
        return ScriptCompletion.complete(text.substring(0, caret) + text.substring(caret + 1), caret, scope);
    }

    static boolean has(ScriptCompletion.Result r, String insert) {
        for (ScriptCompletion.Item i : r.items) if (i.insert.equals(insert)) return true;
        return false;
    }

    static int indexOf(ScriptCompletion.Result r, String insert) {
        for (int k = 0; k < r.items.size(); k++) if (r.items.get(k).insert.equals(insert)) return k;
        return -1;
    }

    static String show(ScriptCompletion.Result r) {
        StringBuilder b = new StringBuilder("prefix=" + r.prefix + " hint=" + r.hint + " items=");
        for (int k = 0; k < Math.min(25, r.items.size()); k++) b.append(k == 0 ? "" : " | ").append(r.items.get(k).insert.replace("\n", "⏎"));
        return b.toString();
    }

    /** A small stack: two buttons and a field on the card, a bg button, cards, a handler elsewhere */
    static final ScriptCompletion.Scope SCOPE = new ScriptCompletion.Scope() {
        public List<ScriptCompletion.ObjectRef> objects(String kind) {
            switch (kind) {
            case "cardButton": return List.of(new ScriptCompletion.ObjectRef("OK", "card button \"OK\"", ""),
                    new ScriptCompletion.ObjectRef("Cancel", "card button \"Cancel\"", ""));
            case "bgButton": return List.of(new ScriptCompletion.ObjectRef("Next", "bg button \"Next\"", ""));
            case "bgField": return List.of(new ScriptCompletion.ObjectRef("Title", "field \"Title\"", ""));
            case "card": return List.of(new ScriptCompletion.ObjectRef("Start", "card \"Start\"", ""),
                    new ScriptCompletion.ObjectRef("Quiz", "card \"Quiz\"", ""));
            default: return List.of();
            }
        }
        public List<ScriptCompletion.HandlerInfo> handlers() {
            return List.of(new ScriptCompletion.HandlerInfo("showScore", false, "points, total", "Card “Quiz”"),
                    new ScriptCompletion.HandlerInfo("average3", true, "a, b, c", "Stack"));
        }
        public List<ScriptCompletion.ObjectRef> handlersOf(String message) {
            if (message.equalsIgnoreCase("showScore")) return List.of(new ScriptCompletion.ObjectRef("Quiz", "card \"Quiz\"", ""));
            return List.of();
        }
        public List<String> externals(boolean functions) { return functions ? List.of("FileExists") : List.of("PlaySnd"); }
    };

    public static void main(String[] args) throws Exception {
        PCARD.language = "en";
        String head = "on mouseUp tries\n  global gScore\n  put 3 into count\n  repeat with i = 1 to 3\n";
        String tail = "\n  end repeat\nend mouseUp\n";

        // statement start: commands with templates, the stack's handlers, XCMDs
        ScriptCompletion.Result r = at(head + "    |" + tail, SCOPE);
        System.out.println("start: " + show(r));
        check(has(r, "put <expr>"), "put template at statement start");
        check(has(r, "showScore <points>, <total>"), "stack handler as a command");
        check(has(r, "PlaySnd"), "XCMD");
        r = at(head + "    an|" + tail, SCOPE);
        System.out.println("an: " + show(r));
        check(r.prefix.equals("an") && has(r, "answer <text>") && r.items.stream().allMatch(it -> it.insert.startsWith("an")), "prefix filters: " + show(r));

        // set the → properties
        r = at(head + "    set the tex|" + tail, SCOPE);
        System.out.println("set the tex: " + show(r));
        check(has(r, "textFont") && has(r, "textSize"), "properties after set the");
        check(r.hint != null && r.hint.current().equals("<property>"), "hint marks <property>: " + r.hint);
        r = at(head + "    set the textFont of |" + tail, SCOPE);
        System.out.println("set the textFont of: " + show(r));
        check(has(r, "card button \"OK\"") && has(r, "field \"Title\""), "objects after of");
        r = at(head + "    set the textFont of field \"Title\" |" + tail, SCOPE);
        System.out.println("… field \"Title\": " + show(r));
        check(has(r, "to <value>"), "the rest of set: " + show(r));

        // names in quotes
        r = at(head + "    hide button \"|" + tail, SCOPE);
        System.out.println("button \": " + show(r));
        check(has(r, "OK\"") && has(r, "Cancel\"") && !has(r, "Next\""), "card buttons in quotes: " + show(r));
        r = at(head + "    hide bg btn \"N|" + tail, SCOPE);
        check(r.items.size() == 1 && r.items.get(0).insert.equals("Next\""), "bg buttons, prefix: " + show(r));
        r = at(head + "    put empty into fld \"|\"" + tail, SCOPE);
        check(has(r, "Title"), "closing quote already there: " + show(r));
        r = at(head + "    go to card \"Q|" + tail, SCOPE);
        check(r.items.size() == 1 && r.items.get(0).insert.equals("Quiz\""), "card names: " + show(r));

        // go …: the ways go goes on
        r = at(head + "    go |" + tail, SCOPE);
        System.out.println("go: " + show(r));
        check(has(r, "next") && has(r, "stack <name>") && has(r, "back"), "go's forms: " + show(r));
        r = at(head + "    go to card |" + tail, SCOPE);
        System.out.println("go to card: " + show(r));
        check(has(r, "\"Start\""), "card names after go to card: " + show(r));

        // send
        r = at(head + "    send \"sh|" + tail, SCOPE);
        System.out.println("send \": " + show(r));
        check(r.items.get(0).insert.equals("showScore\""), "messages in send: " + show(r));
        check(has(at(head + "    send \"|" + tail, SCOPE), "mouseUp\""), "HyperCard messages too");
        r = at(head + "    send \"showScore 1,2\" to |" + tail, SCOPE);
        System.out.println("send to: " + show(r));
        check(r.items.get(0).insert.equals("card \"Quiz\"") && r.items.get(0).preferred, "the handling object first: " + show(r));
        check(r.hint != null && r.hint.current().equals("<object>"), "hint <object>: " + r.hint);

        // variables
        r = at(head + "    put count + | " + tail, SCOPE);
        System.out.println("put count +: " + show(r));
        check(has(r, "count") && has(r, "i") && has(r, "gScore") && has(r, "tries"), "variables: " + show(r));
        r = at(head + "    put 1 into |" + tail, SCOPE);
        System.out.println("put 1 into: " + show(r));
        check(indexOf(r, "count") >= 0 && indexOf(r, "count") < 6, "container: variables first: " + show(r));
        check(r.hint != null && r.hint.current().equals("<container>"), "hint <container>: " + r.hint);

        // the …: functions and properties
        r = at(head + "    put the mouse|" + tail, SCOPE);
        System.out.println("the mouse: " + show(r));
        check(has(r, "mouseLoc") || has(r, "mouseLoc"), "the-functions after the: " + show(r));

        // argument hints
        r = at(head + "    put offset(\"a\", |" + tail, SCOPE);
        System.out.println("offset(: " + show(r));
        check(r.hint != null && r.hint.current().equals("<text>"), "second argument of offset: " + r.hint);
        r = at(head + "    put average3(1, 2|" + tail, SCOPE);
        check(r.hint != null && r.hint.current().equals("b") && r.hint.text.equals("average3(a, b, c)"), "user function's parameters: " + r.hint);
        check(r.items.isEmpty(), "no completion of a number: " + show(r));
        check(has(at(head + "    put av|" + tail, SCOPE), "average3(<a>, <b>, <c>)"), "function template");
        r = at(head + "    showScore 10, |" + tail, SCOPE);
        System.out.println("showScore: " + show(r));
        check(r.hint != null && r.hint.current().equals("total"), "user command's parameters: " + r.hint);
        r = at(head + "    answer \"Hi\" |" + tail, SCOPE);
        System.out.println("answer: " + show(r));
        check(has(r, "with <button>"), "answer … with: " + show(r));

        // outside handlers: messages as handler skeletons
        r = at("on a\nend a\n\nmouse|", SCOPE);
        System.out.println("outside: " + show(r));
        check(has(r, "on mouseUp\n\nend mouseUp"), "handler skeleton outside handlers: " + show(r));

        // nothing in comments
        r = at(head + "    -- put |" + tail, SCOPE);
        check(r.isEmpty(), "comment: " + show(r));

        // after then
        r = at(head + "    if count > 2 then set the |" + tail, SCOPE);
        check(has(r, "textFont"), "statement after then: " + show(r));

        // every form of the reference parses and completion never throws on its own templates
        int forms = 0;
        for (ScriptCompletion.Form f : ScriptCompletion.allForms()) forms++;
        check(forms > 400, "forms: " + forms);
        for (HyperTalkReference.Entry e : HyperTalkReference.entries()) {
            String t = e.template();
            for (int k = 0; k <= t.length(); k += Math.max(1, t.length() / 5)) {
                String text = "on x\n  " + t + "\nend x";
                ScriptCompletion.complete(text, Math.min(text.length(), 7 + k), SCOPE);
                ScriptCompletion.complete(text, Math.min(text.length(), 7 + k), ScriptCompletion.NO_SCOPE);
            }
        }
        long t0 = System.nanoTime();
        for (int k = 0; k < 200; k++) at(head + "    set the textFont of field \"Title\" to |" + tail, SCOPE);
        long us = (System.nanoTime() - t0) / 200 / 1000;
        System.out.println("one completion: " + us + " µs");
        check(us < 20000, "fast enough: " + us + " µs");
        // the stack's own scope: objects as the script refers to them
        PCARD.pc = GraphicsEnvironment.isHeadless() ? null : new PCARD();
        build();
        ScriptCompletionScope sc = new ScriptCompletionScope(answer);
        check(sc.objects("cardButton").get(0).ref.equals("card button \"Answer\""), "card button ref: " + sc.objects("cardButton").get(0).ref);
        check(sc.objects("bgButton").get(0).ref.equals("bg button \"Next\""), "bg button ref");
        check(sc.objects("card").size() == 2 && sc.objects("card").get(1).ref.equals("card \"Result\""), "cards");
        check(sc.handlersOf("checkAnswer").size() == 1 && sc.handlersOf("checkAnswer").get(0).ref.equals("card \"Question\""), "who handles checkAnswer");
        check(sc.handlers().stream().anyMatch(h -> h.name.equals("checkAnswer")), "stack handlers");
        r = at("on mouseUp\n  send \"checkAnswer\" to |\nend mouseUp", sc);
        check(r.items.get(0).insert.equals("card \"Question\"") && r.items.get(0).preferred, "send to the handling card: " + show(r));
        if (!GraphicsEnvironment.isHeadless()) {
            try { window(); }
            catch (Throwable t) { t.printStackTrace(); System.exit(1); }
        }
        System.out.println("ScriptCompletionTest OK");
        System.exit(0);
    }

    static OStack stack;
    static OCard question, result;
    static OBackground bg;
    static OButton answer, bgNext;

    static void add(OCardBase owner, OObject part) {
        owner.partsList.add(part);
        if (part instanceof OButton) owner.btnList.add((OButton) part);
        else owner.fldList.add((OField) part);
    }

    static void build() throws Exception {
        if (PCARD.pc != null) {
            HZ.setIntl(new International(PCARD.language));
            java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init");
            init.setAccessible(true);
            TTalk.talk = new TTalk();
            init.invoke(TTalk.talk);
        }
        stack = new OStack(PCARD.pc);
        stack.name = "Quiz";
        stack.scriptList = new ArrayList<String>();
        stack.setScript("on openStack\n  show menuBar\nend openStack");
        bg = new OBackground(stack);
        bg.id = 10;
        bg.name = "Common";
        stack.bgCacheList.add(bg);
        question = new OCard(stack);
        question.id = 20;
        question.name = "Question";
        question.bg = bg;
        question.bgid = 10;
        stack.AddNewCard(question.id);
        stack.curCard = question;
        result = new OCard(stack);
        result.id = 21;
        result.name = "Result";
        result.bg = bg;
        result.bgid = 10;
        stack.AddNewCard(result.id);
        question.setScript("on checkAnswer which, score\n  answer which\nend checkAnswer");
        answer = new OButton(question, 3);
        answer.name = "Answer";
        add(question, answer);
        answer.setScript("on mouseUp\n  put 1 into tries\n  \nend mouseUp");
        bgNext = new OButton(bg, 4);
        bgNext.name = "Next";
        add(bg, bgNext);
        bgNext.setScript("on mouseUp\n  go next\nend mouseUp");
        HZ.setStack(stack);
        if (PCARD.pc != null) PCARD.pc.stack = stack;
    }

    static void edt(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }

    static void type(ScriptArea a, String s) throws Exception {
        edt(() -> a.replaceSelection(s));
        Thread.sleep(120); // the list follows after a short delay
        edt(() -> {});
    }

    static void key(ScriptArea a, int code) throws Exception {
        edt(() -> a.dispatchEvent(new KeyEvent(a, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED)));
        Thread.sleep(80);
        edt(() -> {});
    }

    static void window() throws Exception {
        ScriptWorkspace.usePrefs = false;
        ScriptArea[] holder = new ScriptArea[1];
        // a script stored without indentation and without a return after its last line is shown indented, with no
        // trailing space, and is no change to save until it is edited (it asked to be saved when its stack was left)
        bgNext.setScript("on mouseUp\ngo next\nend mouseUp");
        edt(() -> holder[0] = ScriptEditor.openIn(PCARD.pc, bgNext, -1, true, false, true));
        Thread.sleep(300);
        edt(() -> {
            ScriptArea s = holder[0];
            check(s.getText().equals("on mouseUp\n  go next\nend mouseUp"), "shown indented, nothing added: [" + s.getText() + "]");
            s.syncSavedState();
            check(s.saved && stack.scriptEditor.unsavedCount() == 0, "the indentation as shown is not an unsaved change");
            s.replaceSelection("-- ");
            s.syncSavedState();
            check(!s.saved, "an edit is");
            s.setText("on mouseUp\n  go next\nend mouseUp");
            s.syncSavedState();
            check(s.saved, "and typing it back is not");
        });
        bgNext.setScript("on mouseUp\n  go next\nend mouseUp");
        edt(() -> holder[0] = ScriptEditor.openIn(PCARD.pc, answer, -1, true, false, true));
        ScriptArea a = holder[0];
        ScriptEditor editor = stack.scriptEditor;
        check(editor != null && editor.isVisible(), "editor open");
        Thread.sleep(300);
        ScriptCompletionPopup p = ScriptCompletionPopup.of(a);
        check(p != null, "completion installed");
        int lineEnd = "on mouseUp\n  put 1 into tries\n  ".length();
        edt(() -> { a.requestFocusInWindow(); a.setCaretPosition(lineEnd); });
        type(a, "set the textF");
        edt(editor::complete);
        Thread.sleep(150);
        edt(() -> {
            check(p.listShowing(), "list shown");
            check(p.selectedItem() != null && p.selectedItem().insert.equals("textFont"), "textFont first: " + p.selectedItem());
            check(p.hintShowing() && p.hintText().contains("property"), "hint: " + p.hintText());
        });
        shot(editor, p, "completion-properties");
        // typing on filters the list; a space ends the word and the list
        type(a, "o");
        edt(() -> check(p.listShowing() && p.result().prefix.equals("textFo"), "follows typing: " + p.result().prefix));
        key(a, KeyEvent.VK_ENTER);
        edt(() -> check(a.getText().contains("set the textFont\n"), "chosen with Return: " + a.getText()));
        edt(() -> check(!p.listShowing(), "list closed after choosing"));
        type(a, " of button \"");
        edt(editor::complete);
        Thread.sleep(150);
        edt(() -> check(p.listShowing() && p.selectedItem().insert.equals("Answer\""), "the card's buttons: " + p.selectedItem()));
        shot(editor, p, "completion-names");
        // an input method composing: Return is the input method's, not a choice
        AttributedString composed = new AttributedString("あ");
        composed.addAttribute(TextAttribute.INPUT_METHOD_UNDERLINE, TextAttribute.UNDERLINE_LOW_ONE_PIXEL);
        edt(() -> a.dispatchEvent(new InputMethodEvent(a, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, composed.getIterator(), 0, null, null)));
        Thread.sleep(80);
        key(a, KeyEvent.VK_ENTER);
        // (a real input method keeps that Return; this made-up one reaches the text and breaks the line)
        edt(() -> check(!a.getText().contains("Answer\""), "no choice while composing: " + a.getText()));
        edt(() -> a.dispatchEvent(new InputMethodEvent(a, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, new AttributedString("あ").getIterator(), 1, null, null)));
        Thread.sleep(150);
        edt(() -> check(a.getText().contains("あ"), "committed: " + a.getText()));
        edt(() -> a.setText("on mouseUp\n  put 1 into tries\n  set the textFont of button \"\nend mouseUp"));
        edt(() -> a.setCaretPosition(a.getText().indexOf("\nend mouseUp")));
        // Escape closes
        edt(editor::complete);
        Thread.sleep(100);
        key(a, KeyEvent.VK_ESCAPE);
        edt(() -> check(!p.isShowing(), "esc closes"));
        // Show Parameters in a call
        edt(() -> { a.setCaretPosition(a.getText().indexOf("\nend mouseUp")); a.replaceSelection("\n  put offset(\"a\", "); });
        edt(editor::showParameters);
        Thread.sleep(150);
        edt(() -> check(p.hintShowing() && p.hintText().contains("<u>&lt;text&gt;</u>"), "offset's second argument: " + p.hintText()));
        shot(editor, p, "completion-hint");
        edt(p::close);
        textSize(a, editor, p);
        edt(editor::dispose);
    }

    /** Navigate > Text Size and ⌘-wheel: every open script gets the size, the gutter grows with it, a plain wheel scrolls. */
    static void textSize(ScriptArea a, ScriptEditor editor, ScriptCompletionPopup p) throws Exception {
        int before = PCARD.scriptFontSize;
        try {
            edt(() -> {
                ScriptEditor.setTextSize(20);
                check(a.getFont().getSize() == 20, "the text at 20 pt: " + a.getFont());
                check(a.getMargin().left > ScriptArea.MARKER_MARGIN, "the gutter grows: " + a.getMargin().left);
                java.awt.Font drawn = ((javax.swing.text.StyledDocument) a.getDocument()).getFont(
                    ((javax.swing.text.StyledDocument) a.getDocument()).getCharacterElement(3).getAttributes());
                check(drawn.getSize() == 20, "the lines are drawn at 20 pt: " + drawn);
                int mod = System.getProperty("os.name").toLowerCase().startsWith("mac") ? java.awt.event.InputEvent.META_DOWN_MASK : java.awt.event.InputEvent.CTRL_DOWN_MASK;
                a.dispatchEvent(new java.awt.event.MouseWheelEvent(a, java.awt.event.MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), mod,
                    80, 20, 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -1));
                check(PCARD.scriptFontSize == 21 && a.getFont().getSize() == 21, "⌘-wheel up: larger: " + a.getFont());
                a.dispatchEvent(new java.awt.event.MouseWheelEvent(a, java.awt.event.MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0,
                    80, 20, 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1));
                check(PCARD.scriptFontSize == 21, "a plain wheel leaves the size");
                ScriptEditor.setTextSize(200);
                check(PCARD.scriptFontSize == ScriptEditor.MAX_TEXT_SIZE, "at most " + ScriptEditor.MAX_TEXT_SIZE);
                ScriptEditor.setTextSize(20);
            });
            shot(editor, p, "text-size-20");
        } finally {
            edt(() -> ScriptEditor.setTextSize(before));
        }
        edt(() -> check(a.getFont().getSize() == before && a.getMargin().left == ScriptArea.MARKER_MARGIN, "back to " + before));
    }

    /** The editor with the popup windows drawn where they are on the screen */
    static void shot(ScriptEditor editor, ScriptCompletionPopup p, String name) throws Exception {
        if (System.getProperty("out") == null) return;
        Path out = Path.of(System.getProperty("out"));
        Files.createDirectories(out);
        edt(() -> {
            try {
                BufferedImage image = new BufferedImage(editor.getWidth(), editor.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = image.createGraphics();
                editor.getRootPane().paint(g);
                Point origin = editor.getRootPane().getLocationOnScreen();
                for (java.awt.Window w : editor.getOwnedWindows()) {
                    if (!w.isVisible() || !(w instanceof javax.swing.JWindow)) continue;
                    Point at = w.getLocationOnScreen();
                    Graphics2D h = (Graphics2D) g.create(at.x - origin.x, at.y - origin.y, w.getWidth(), w.getHeight());
                    ((javax.swing.JWindow) w).getRootPane().paint(h);
                    h.dispose();
                }
                g.dispose();
                ImageIO.write(image, "png", out.resolve(name + ".png").toFile());
            } catch (Exception e) { throw new RuntimeException(e); }
        });
    }
}
