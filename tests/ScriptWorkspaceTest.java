import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.ArrayList;
import javax.imageio.ImageIO;
import javax.swing.*;

/**
 * The Script Editor's workspace: the stack-wide script list (objects, handlers, search), the predicted message path and
 * the path as run, preview tabs and back/forward. The model part runs headless; with a display, the editor window is
 * opened too (-Dout=dir writes screenshots).
 */
public class ScriptWorkspaceTest {
    static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }

    static OStack stack;
    static OCard question, result;
    static OBackground bg;
    static OButton answer, bgNext;
    static OPanel answers;

    static void add(OCardBase owner, OObject part) {
        owner.partsList.add(part);
        if (part instanceof OButton) owner.btnList.add((OButton) part);
        else owner.fldList.add((OField) part);
    }

    /** Quiz: stack ← background "Common" ← cards "Question" (button "Answer" in panel "Answers") and "Result" */
    static void build() {
        stack = new OStack(PCARD.pc);
        stack.name = "Quiz";
        stack.scriptList = new ArrayList<String>();
        stack.setScript("on mouseUp\n  beep\nend mouseUp\n\non openStack\n  show menuBar\nend openStack");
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
        bg.setScript("on mouseUp\n  put \"bg\"\nend mouseUp");
        question.setScript("on mouseUp\n  if the target is \"x\" then pass mouseUp\n  checkAnswer\nend mouseUp\n\non checkAnswer\n  answer \"ok\"\nend checkAnswer");
        result.setScript("on openCard\n  answer \"おつかれさまでした\"\nend openCard");
        answer = new OButton(question, 3);
        answer.name = "Answer";
        add(question, answer);
        answer.setScript("on mouseUp\n  -- a comment with pass mouseUp\n  pass mouseUp\nend mouseUp");
        answers = question.newPanel("Answers");
        answers.setScript("");
        answer.setPanel(answers);
        bgNext = new OButton(bg, 4);
        bgNext.name = "Next";
        add(bg, bgNext);
        bgNext.setScript("on mouseUp\n  go next\nend mouseUp");
    }

    static void handlers() {
        String[] lines = ("on a\n  pass a\nend a\n"
                + "on b\n  if x then pass b\nend b\n"
                + "on c\n  if x then\n    pass c\n  end if\n  send \"z\" to me\nend c\n"
                + "function d x -- pass d\n  return x\nend d\n"
                + "on e\n  repeat 3\n    pass e\n  end repeat\nend e\n"
                + "on f\n  if x then beep\n  else pass f\nend f\n"
                + "on g\n  -- pass g\n  put \"pass g\" into y\nend g\n"
                + "on h\n  if x\n  then pass h\nend h").split("\n", -1);
        ArrayList<ScriptIndex.Handler> hs = ScriptIndex.handlers(lines);
        check(hs.size() == 8, "eight handlers: " + hs.size());
        // an exit or return before the pass: it may never get there
        String[] leave = ("on mouseUp\n  if x then exit mouseUp\n  pass mouseUp\nend mouseUp\n"
                + "on j\n  exit j\n  pass j\nend j\n"
                + "on k\n  repeat 3\n    exit repeat\n  end repeat\n  pass k\nend k\n"
                + "on m\n  if x then\n    return 1\n  end if\n  pass m\nend m\n"
                + "on n\n  exit to HyperCard\nend n").split("\n", -1);
        ArrayList<ScriptIndex.Handler> ls = ScriptIndex.handlers(leave);
        check(ls.size() == 5, "five handlers: " + ls.size());
        check(ls.get(0).pass == ScriptIndex.PASS_MAYBE, "if … then exit, then pass: may pass");
        check(ls.get(1).pass == ScriptIndex.PASS_NONE, "exit at the top level: the pass after it never runs");
        check(ls.get(2).pass == ScriptIndex.PASS_ALWAYS, "exit repeat does not leave the handler");
        check(ls.get(3).pass == ScriptIndex.PASS_MAYBE, "return in a block if, then pass: may pass");
        check(ls.get(4).pass == ScriptIndex.PASS_NONE, "exit to HyperCard");
        check(hs.get(0).pass == ScriptIndex.PASS_ALWAYS, "a: pass at the top level");
        check(hs.get(1).pass == ScriptIndex.PASS_MAYBE, "b: pass after then");
        check(hs.get(2).pass == ScriptIndex.PASS_MAYBE && hs.get(2).dynamic, "c: pass in a block if, send");
        check(hs.get(3).function && hs.get(3).name.equals("d") && hs.get(3).pass == ScriptIndex.PASS_NONE, "d: function, comment ignored");
        check(hs.get(4).pass == ScriptIndex.PASS_MAYBE, "e: pass in a repeat");
        check(hs.get(5).pass == ScriptIndex.PASS_MAYBE, "f: pass after else");
        check(hs.get(6).pass == ScriptIndex.PASS_NONE, "g: pass in a comment or a string is no pass");
        check(hs.get(7).pass == ScriptIndex.PASS_MAYBE, "h: then on the next line");
        check(hs.get(2).line == 6 && hs.get(2).endLine == 11, "c spans its lines");
        check(ScriptIndex.handlerAt(hs, 8) == hs.get(2), "line in c");
    }

    static ArrayList<OObject> objects(ArrayList<ScriptIndex.Step> steps) {
        ArrayList<OObject> list = new ArrayList<OObject>();
        for (ScriptIndex.Step s : steps) list.add(s.object);
        return list;
    }

    static void paths() {
        // card button in a panel: button → panel → card → background → stack → HyperCard
        ArrayList<ScriptIndex.Step> p = ScriptIndex.predict(answer, "mouseUp", false);
        check(objects(p).equals(java.util.Arrays.asList(answer, answers, question, bg, stack, null)), "panel part path: " + objects(p));
        check(p.get(0).state == ScriptIndex.DEFINED_PASS, "button passes");
        check(p.get(1).state == ScriptIndex.NOT_DEFINED, "empty panel goes on");
        check(p.get(2).state == ScriptIndex.DEFINED_MAYBE_PASS && p.get(2).handler.line == 0, "card may pass (pass after then)");
        check(p.get(3).state == ScriptIndex.DEFINED_ENDS && p.get(3).reached == 1, "background reached only if the card passes, ends there");
        check(p.get(4).state == ScriptIndex.NOT_REACHED && p.get(5).state == ScriptIndex.NOT_REACHED, "stack and HyperCard not reached");
        // background button: button → the card on show → background
        ArrayList<ScriptIndex.Step> q = ScriptIndex.predict(bgNext, "mouseUp", false);
        check(objects(q).equals(java.util.Arrays.asList(bgNext, question, bg, stack, null)), "bg part goes through the current card: " + objects(q));
        check(q.get(1).role != null, "the card is marked as the one on show");
        check(q.get(0).state == ScriptIndex.DEFINED_ENDS && q.get(1).state == ScriptIndex.NOT_REACHED, "go next ends it");
        // a message nobody handles reaches HyperCard
        ArrayList<ScriptIndex.Step> r = ScriptIndex.predict(result, "closeCard", false);
        check(r.get(r.size() - 1).state == ScriptIndex.BUILT_IN, "unhandled → HyperCard's own handling");
        check(r.get(0).state == ScriptIndex.NOT_DEFINED, "no closeCard handler");
        // functions only meet functions
        check(ScriptIndex.predict(question, "checkAnswer", true).get(0).handler == null, "a function call does not meet on checkAnswer");
        check(ScriptIndex.predict(question, "checkAnswer", false).get(0).handler != null, "a command does");
        check(ScriptIndex.onPathFrom(answer, stack) && !ScriptIndex.onPathFrom(answer, result), "on the path from the button");
    }

    static void snapshot() {
        ScriptIndex.Snapshot snap = ScriptIndex.snapshot(stack);
        check(snap.groups.size() == 4, "groups: stack, background, two cards: " + snap.groups.size());
        check(snap.groups.get(1).owner == bg && snap.groups.get(1).items.size() == 2, "bg group: bg and its button");
        ArrayList<ScriptIndex.Site> mouseUps = snap.handlerSites.get("mouseup");
        check(mouseUps != null && mouseUps.size() == 5, "five mouseUp handlers: " + (mouseUps == null ? 0 : mouseUps.size()));
        check(snap.cardsOnBackground.get(bg) == 2, "the background is used by two cards");
        ArrayList<ScriptIndex.Site> defs = ScriptIndex.definitions(snap, answer, "mouseUp");
        check(defs.get(0).item.object == answer && defs.get(1).item.object == question, "definitions on the path come first");
        check(ScriptIndex.label(answer).contains("Answer") && ScriptIndex.location(answer).contains("Answers"), "panel membership shown");
    }

    static void runs() {
        MessagePathTrace.clear();
        MessagePathTrace.handlerRan(7, "mouseUp", answer, answer, false, 1);
        MessagePathTrace.handlerRan(7, "mouseUp", question, answer, false, 0);
        MessagePathTrace.handlerRan(7, "idle", question, question, false, 0);
        MessagePathTrace.handlerRan(8, "openCard", result, result, false, 1);
        ArrayList<MessagePathTrace.Event> events = MessagePathTrace.recent();
        check(events.size() == 2, "two events (idle left out): " + events.size());
        check(events.get(0).message.equals("openCard") && events.get(1).visits.size() == 2, "newest first, one event per message");
        ArrayList<ScriptIndex.Step> run = ScriptIndex.fromRun(events.get(1));
        check(run.get(0).state == ScriptIndex.RAN_PASSED && run.get(1).state == ScriptIndex.WENT_THROUGH
                && run.get(2).state == ScriptIndex.RAN_ENDED && run.get(3).state == ScriptIndex.NOT_REACHED, "as run: passed, through, ended, not reached");
        ArrayList<ScriptIndex.Step> open = ScriptIndex.fromRun(events.get(0));
        check(open.get(open.size() - 1).state == ScriptIndex.BUILT_IN, "passed by the last handler: HyperCard gets it");
        for (int i = 1; i < open.size() - 1; i++)
            check(open.get(i).state == ScriptIndex.WENT_THROUGH && open.get(i).reached == 2, "no handler after the pass: went through, not 'not reached': " + i + " " + open.get(i).state);
        // passed on, but the next stop with a handler has no record: what came after is not filled in
        MessagePathTrace.handlerRan(10, "mouseUp", answer, answer, false, 1);
        ArrayList<ScriptIndex.Step> cut = ScriptIndex.fromRun(MessagePathTrace.recent().get(0));
        check(cut.get(1).state == ScriptIndex.WENT_THROUGH, "the empty panel went through");
        check(cut.get(2).state == ScriptIndex.NOT_REACHED && cut.get(cut.size() - 1).state == ScriptIndex.NOT_REACHED,
                "the card's handler did not run: it and HyperCard are not shown as reached");
        // a handler off the static path (the dynamic path) is put in after the stop before it
        MessagePathTrace.handlerRan(9, "mouseUp", answer, answer, false, 1);
        MessagePathTrace.handlerRan(9, "mouseUp", result, answer, false, 0);
        ArrayList<ScriptIndex.Step> dyn = ScriptIndex.fromRun(MessagePathTrace.recent().get(0));
        check(dyn.get(1).object == result && dyn.get(1).state == ScriptIndex.RAN_ENDED && dyn.get(1).role != null, "dynamic stop inserted");
        MessagePathTrace.clear();
    }

    static void shot(Component c, String name) throws Exception {
        if (System.getProperty("out") == null) return;
        Path out = Path.of(System.getProperty("out"));
        Files.createDirectories(out);
        BufferedImage image = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        c.paint(g);
        g.dispose();
        ImageIO.write(image, "png", out.resolve(name + ".png").toFile());
    }

    static void edt(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }

    /** The editor's timers bring its list and path up to date a moment later, on a busy machine much later: waits for it
     *  (up to 20 s), then says what is there instead */
    static void until(java.util.function.BooleanSupplier ready, String label, java.util.function.Supplier<String> found) throws Exception {
        long end = System.nanoTime() + 20_000_000_000L;
        boolean[] ok = {false};
        while (true) {
            edt(() -> ok[0] = ready.getAsBoolean());
            if (ok[0]) return;
            if (System.nanoTime() > end) break;
            Thread.sleep(20);
        }
        String[] now = {""};
        edt(() -> now[0] = found.get());
        throw new AssertionError(label + ": " + now[0]);
    }

    /** What the list shows: the selected tab, the selected row, the filter and the rows */
    static String listed(ScriptEditor editor) {
        ScriptArea area = ScriptEditor.selectedArea();
        StringBuilder s = new StringBuilder("tab " + (area == null ? null : ScriptIndex.label(area.object)) + ", row "
                + editor.browser.list.getSelectedIndex() + ", filter “" + editor.browser.filter.getText() + "”, rows");
        for (int i = 0; i < editor.browser.model.size(); i++) s.append(" | ").append(editor.browser.model.get(i).title);
        return s.toString();
    }

    static void window() throws Exception {
        ScriptWorkspace.usePrefs = false; // both shown (the defaults); the user's preferences stay as they are
        edt(() -> ScriptEditor.openIn(PCARD.pc, answer, -1, true, false, true));
        ScriptEditor editor = stack.scriptEditor;
        check(editor != null && editor.isVisible(), "editor open");
        edt(() -> { editor.browser.refreshNow(); editor.pathPanel.update(); editor.validate(); });
        // the list: groups and the selected script's row
        until(() -> editor.browser.list.getSelectedValue() != null && editor.browser.list.getSelectedValue().object == answer,
                "the list follows the tab", () -> listed(editor));
        Thread.sleep(300);
        edt(() -> {
            // the path below the script: the button's mouseUp
            check(editor.pathPanel.shown.size() == 6 && editor.pathPanel.shown.get(0).object == answer, "path shown: " + editor.pathPanel.shown.size());
            // one short row under the script (it was about 140 px); short of room, the stops the message reaches stay whole
            check(editor.pathPanel.getHeight() <= 44, "the path is one row: " + editor.pathPanel.getHeight() + " px");
            java.awt.Container row = editor.pathPanel.steps;
            int was = row.getWidth();
            row.setSize(row.getPreferredSize().width, row.getHeight());
            row.doLayout();
            for (java.awt.Component c : row.getComponents())
                check(c.getWidth() == c.getPreferredSize().width, "with the room, every stop whole: " + c.getWidth() + "/" + c.getPreferredSize().width);
            row.setSize(row.getPreferredSize().width * 2 / 3, row.getHeight());
            row.doLayout();
            java.util.List<MessagePathPanel.StepBox> boxes = new java.util.ArrayList<>();
            for (java.awt.Component c : row.getComponents()) if (c instanceof MessagePathPanel.StepBox box) boxes.add(box);
            for (MessagePathPanel.StepBox r : boxes) for (MessagePathPanel.StepBox n : boxes)
                if (r.step.state != ScriptIndex.NOT_REACHED && n.step.state == ScriptIndex.NOT_REACHED)
                    check(r.getWidth() >= Math.min(r.getPreferredSize().width, n.getWidth()), "a reached stop is not narrower than one not reached: " + r.getText() + " " + r.getWidth() + ", " + n.getText() + " " + n.getWidth());
            int sum = 0;
            for (java.awt.Component c : row.getComponents()) sum += c.getWidth();
            check(sum <= row.getWidth(), "short of room, the stops fit it: " + sum + " in " + row.getWidth());
            row.setSize(was, row.getHeight());
            row.doLayout();
            // jump bar: Quiz › Card “Question” › Button “Answer” › handler pop-up
            check(editor.jumpBar.crumbs.getComponentCount() == 8, "crumbs: " + editor.jumpBar.crumbs.getComponentCount());
            // opening from the list does not go to the card
            check(stack.curCard == question, "still on the first card");
        });
        shot(editor.getContentPane(), "workspace-objects");
        // preview: two scripts looked at from the list share one tab
        edt(() -> ScriptEditor.openIn(PCARD.pc, result, -1, true, true, false));
        edt(() -> ScriptEditor.openIn(PCARD.pc, bg, -1, true, true, false));
        edt(() -> {
            check(ScriptEditor.tabPane.getTabCount() == 2, "preview tab taken over: " + ScriptEditor.tabPane.getTabCount());
            check(ScriptEditor.previewArea() != null && ScriptEditor.previewArea().object == bg, "background in the preview");
            check(stack.curCard == question, "reading the result card's script did not go there");
        });
        // an edited preview stays
        edt(() -> { ScriptArea a = ScriptEditor.areaFor(bg); a.setCaretPosition(0); a.replaceSelection("-- note\n"); });
        Thread.sleep(100);
        edt(() -> ScriptEditor.openIn(PCARD.pc, result, -1, true, true, false));
        edt(() -> {
            check(ScriptEditor.tabPane.getTabCount() == 3, "an edited preview is kept: " + ScriptEditor.tabPane.getTabCount());
            check(!ScriptEditor.areaFor(bg).preview, "edited → kept");
        });
        // back goes to the background, then the button
        edt(() -> editor.navigation.goBack());
        edt(() -> check(ScriptEditor.selectedArea().object == bg, "back: background, was " + ScriptIndex.label(ScriptEditor.selectedArea().object)));
        edt(() -> editor.navigation.goBack());
        edt(() -> check(ScriptEditor.selectedArea().object == result || ScriptEditor.selectedArea().object == answer, "back again"));
        edt(() -> editor.navigation.goForward());
        edt(() -> check(ScriptEditor.selectedArea().object == bg, "forward: background"));
        // undo back to the saved text is saved again; a new handler shows in the list while typing
        edt(() -> {
            ScriptArea a = ScriptEditor.selectedArea();
            a.savedScript();
            a.setCaretPosition(0);
            a.replaceSelection("on brandNew\nend brandNew\n");
            check(!a.saved, "typed: unsaved");
        });
        until(() -> {
            ScriptIndex.Item item = editor.browser.snapshot.item(bg);
            return item != null && ScriptIndex.find(item.handlers, "brandNew", false) != null;
        }, "new handler in the list before saving", () -> listed(editor));
        edt(() -> {
            ScriptArea a = ScriptEditor.selectedArea();
            a.undo();
            check(a.saved, "undone to the saved text: saved");
            a.redo();
            check(!a.saved, "redone: unsaved again");
            a.undo();
        });
        until(() -> ScriptIndex.find(editor.browser.snapshot.item(bg).handlers, "brandNew", false) == null,
                "undone handler gone from the list", () -> listed(editor));
        // handler view and search
        edt(() -> {
            editor.browser.setMode(ScriptBrowser.HANDLERS);
            int heads = 0;
            for (int i = 0; i < editor.browser.model.size(); i++) if (editor.browser.model.get(i).kind == ScriptBrowser.Row.HEADER) heads++;
            check(heads == 4, "handler names: mouseUp, openStack, checkAnswer, openCard: " + heads);
            editor.browser.list.setSelectedIndex(1);
        });
        Thread.sleep(400);
        shot(editor.getContentPane(), "workspace-handlers");
        edt(() -> {
            editor.browser.filter.setText("answer");
            editor.browser.setMode(ScriptBrowser.SEARCH);
            check(editor.browser.model.size() > 3, "search rows");
        });
        Thread.sleep(400);
        shot(editor.getContentPane(), "workspace-search");
        // as run
        MessagePathTrace.handlerRan(11, "mouseUp", answer, answer, false, 1);
        MessagePathTrace.handlerRan(11, "mouseUp", question, answer, false, 0);
        edt(() -> {
            editor.browser.filter.setText("");
            editor.browser.setMode(ScriptBrowser.OBJECTS);
            ScriptEditor.openIn(PCARD.pc, answer, -1, true, false, true);
            editor.pathPanel.asRunButton.doClick();
            check(editor.pathPanel.shown.get(0).state == ScriptIndex.RAN_PASSED, "as run shown");
        });
        shot(editor.getContentPane(), "workspace-asrun");
        edt(() -> { editor.pathPanel.predictedButton.doClick(); });
        // ⌘-click style jump to definition: checkAnswer in the card script
        edt(() -> {
            ScriptArea a = ScriptEditor.openIn(PCARD.pc, question, -1, true, false, true);
            int at = a.getText().indexOf("checkAnswer");
            a.setCaretPosition(at + 2);
            editor.jumpToDefinition(a);
            check(a.caretLine() == 5, "jumped to on checkAnswer in the same script: " + a.caretLine());
        });
        edt(() -> {
            for (ScriptArea a : ScriptEditor.openAreas()) a.saved = true;
            editor.dispose();
        });
    }

    public static void main(String[] args) throws Exception {
        boolean headless = GraphicsEnvironment.isHeadless();
        PCARD.language = System.getProperty("language", "en");
        if (!headless) {
            PCARD.pc = new PCARD();
            HZ.setIntl(new International(PCARD.language));
            java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init");
            init.setAccessible(true);
            TTalk.talk = new TTalk();
            init.invoke(TTalk.talk);
        }
        build();
        HZ.setStack(stack);
        if (PCARD.pc != null) PCARD.pc.stack = stack;
        handlers();
        paths();
        snapshot();
        runs();
        if (!headless) {
            try { window(); }
            catch (Throwable t) { t.printStackTrace(); System.exit(1); }
        }
        System.out.println("ScriptWorkspaceTest OK");
        System.exit(0);
    }
}
