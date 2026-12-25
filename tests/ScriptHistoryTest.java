import java.awt.*;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import javax.swing.*;

/**
 * The Script Editor's automatic history (ScriptHistory): a save keeps the code it replaces, a Save All is one record
 * that can be taken back whole, unsaved edits come back after a crash, and the comparison. The model runs headless;
 * with a display the editor and the Changes and History window are driven too.
 */
public class ScriptHistoryTest {
    static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }

    static OStack stack;
    static OCard card;
    static OBackground bg;
    static OButton button;

    static void build(File file) {
        stack = new OStack(PCARD.pc);
        stack.name = "Lab";
        stack.path = file.getAbsolutePath();
        stack.scriptList = new ArrayList<String>();
        stack.setScript("on openStack\nend openStack");
        bg = new OBackground(stack);
        bg.id = 10;
        stack.bgCacheList.add(bg);
        card = new OCard(stack);
        card.id = 20;
        card.bg = bg;
        card.bgid = 10;
        stack.AddNewCard(card.id);
        stack.curCard = card;
        card.setScript("on openCard\n  put 1\nend openCard");
        button = new OButton(card, 3);
        button.name = "Go";
        card.partsList.add(button);
        card.btnList.add(button);
        button.setScript("on mouseUp\n  go next\nend mouseUp");
    }

    static void keys() {
        check(ScriptHistory.keyOf(stack).equals("stack"), "stack key");
        check(ScriptHistory.keyOf(card).equals("cd 20"), "card key");
        check(ScriptHistory.keyOf(button).equals("cd 20 btn 3"), "button key: " + ScriptHistory.keyOf(button));
        for (OObject o : new OObject[]{ stack, bg, card, button })
            check(ScriptHistory.find(stack, ScriptHistory.keyOf(o)) == o, "found again: " + ScriptHistory.keyOf(o));
        check(ScriptHistory.find(stack, "cd 20 btn 99") == null, "no such button");
        check(ScriptHistory.find(stack, "cd 77") == null, "no such card");
    }

    static void diffs() {
        ArrayList<ScriptHistory.DiffLine> d = ScriptHistory.diff("a\nb\nc\nd", "a\nB\nc\nd\ne");
        int[] c = ScriptHistory.counts(d);
        check(c[0] == 2 && c[1] == 1, "+2 -1: " + c[0] + " " + c[1]);
        check(d.get(0).kind == ScriptHistory.SAME && d.get(1).kind == ScriptHistory.REMOVED && d.get(1).text.equals("b"), "b removed");
        check(d.get(2).kind == ScriptHistory.ADDED && d.get(2).text.equals("B"), "B added");
        check(d.get(d.size() - 1).kind == ScriptHistory.ADDED && d.get(d.size() - 1).newLine == 4, "e added at line 5");
        check(ScriptHistory.counts(ScriptHistory.diff("x\ny", "x\ny"))[0] == 0, "no change");
        // a long script with scattered edits: the same lines stay the same
        StringBuilder a = new StringBuilder(), b = new StringBuilder();
        for (int i = 0; i < 4000; i++) {
            a.append("line ").append(i).append('\n');
            b.append(i % 500 == 7 ? "changed " : "line ").append(i).append('\n');
        }
        int[] lc = ScriptHistory.counts(ScriptHistory.diff(a.toString(), b.toString()));
        check(lc[0] == 8 && lc[1] == 8, "8 lines changed in 4000: " + lc[0] + " " + lc[1]);
    }

    static void saves(File root) throws IOException {
        ScriptHistory h = ScriptHistory.of(stack);
        check(h.dir != null && h.dir.getParentFile().equals(root), "kept in the history folder");
        // one save
        ScriptHistory.recordSave(stack, button, "on mouseUp\n  go next\nend mouseUp", "on mouseUp\n  go prev\nend mouseUp");
        // the same code again: nothing to keep
        ScriptHistory.recordSave(stack, button, "x", "x");
        check(h.saves.size() == 1, "one save: " + h.saves.size());
        // Save All of two scripts: one record
        ScriptHistory.beginBatch();
        ScriptHistory.recordSave(stack, button, "on mouseUp\n  go prev\nend mouseUp", "on mouseUp\n  go home\nend mouseUp");
        ScriptHistory.recordSave(stack, card, "on openCard\n  put 1\nend openCard", "on openCard\n  put 2\nend openCard");
        ScriptHistory.endBatch();
        check(h.saves.size() == 2 && h.saves.get(1).all && h.saves.get(1).changes.size() == 2, "Save All is one record");
        ArrayList<ScriptHistory.Version> v = h.versionsOf("cd 20 btn 3");
        check(v.size() == 2, "two kept versions of the button: " + v.size());
        check(v.get(0).text.contains("go prev") && v.get(0).savedAt == h.saves.get(0).time && v.get(0).save.all, "newest: go prev, made by the first save, replaced by Save All");
        check(v.get(1).text.contains("go next") && v.get(1).savedAt == 0, "oldest: from before the first save");
        // a script changed outside the editor between saves: that version is from before the save, not made by one
        ScriptHistory.recordSave(stack, button, "on mouseUp\n  set by script\nend mouseUp", "on mouseUp\n  beep\nend mouseUp");
        check(h.versionsOf("cd 20 btn 3").get(0).savedAt == 0, "changed in between: not made by the earlier save");

        // read again, as after a new launch, with a record cut off by a crash at the end
        File log = new File(h.dir, "history.dat");
        long good = log.length();
        try (FileOutputStream out = new FileOutputStream(log, true)) { out.write(new byte[]{ 0x48, 0x53, 0x56, 0x31, 0, 0 }); }
        ScriptHistory.forgetAll();
        ScriptHistory again = ScriptHistory.of(stack);
        check(again != h && again.saves.size() == 3, "read back: " + again.saves.size());
        check(again.saves.get(1).all && again.saves.get(1).changes.get(1).after.contains("put 2"), "the Save All read back");
        check(log.length() == good, "the broken tail was cut off: " + log.length() + " vs " + good);
        ScriptHistory.recordSave(stack, card, "on openCard\n  put 2\nend openCard", "on openCard\n  put 3\nend openCard");
        ScriptHistory.forgetAll();
        check(ScriptHistory.of(stack).saves.size() == 4, "a save after the repair is read too");

        // drafts: written, read back, gone when there are none
        ScriptHistory d = ScriptHistory.of(stack);
        ArrayList<ScriptHistory.Draft> drafts = new ArrayList<ScriptHistory.Draft>();
        drafts.add(new ScriptHistory.Draft("cd 20", "Card", "base", "unsaved edit", 1));
        d.writeDrafts(drafts);
        check(new File(d.dir, "drafts.dat").isFile(), "draft file");
        ScriptHistory.forgetAll();
        ScriptHistory.Draft back = ScriptHistory.of(stack).takeDraft("cd 20");
        check(back != null && back.text.equals("unsaved edit") && back.base.equals("base"), "draft read back");
        ScriptHistory.of(stack).writeDrafts(new ArrayList<ScriptHistory.Draft>());
        check(!new File(d.dir, "drafts.dat").exists(), "no drafts, no file");

        // a stack with no file keeps its history in memory
        OStack fresh = new OStack(PCARD.pc);
        fresh.scriptList = new ArrayList<String>();
        check(ScriptHistory.of(fresh).dir == null, "memory only");
    }

    static void edt(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }

    static void window(File file) throws Exception {
        ScriptWorkspace.usePrefs = false;
        // a fresh history for this part
        ScriptHistory.forgetAll();
        deleteTree(ScriptHistory.rootOverride);
        build(file);
        HZ.setStack(stack);
        PCARD.pc.stack = stack;
        edt(() -> ScriptEditor.openIn(PCARD.pc, button, -1, true, false, true));
        ScriptEditor editor = stack.scriptEditor;
        check(editor != null && editor.isVisible(), "editor open");
        // edit and save: the old code is kept
        edt(() -> {
            ScriptArea a = ScriptEditor.areaFor(button);
            a.replaceAllText("on mouseUp\n  go prev\nend mouseUp");
            check(!a.saved, "edited");
            ScriptEditor.saveScript(a);
            check(a.saved && String.join("\n", button.scriptList).contains("go prev"), "saved as usual");
            ScriptHistory.Version v = editor.history().versionsOf("cd 20 btn 3").get(0);
            check(v.text.contains("go next"), "the code before the save is kept");
        });
        // two scripts edited, Save All: one record, taken back whole
        edt(() -> {
            ScriptArea b = ScriptEditor.areaFor(button);
            b.replaceAllText("on mouseUp\n  go home\nend mouseUp");
            ScriptArea c = ScriptEditor.openIn(PCARD.pc, card, -1, true, false, true);
            c.replaceAllText("on openCard\n  broken(\nend openCard");
            editor.saveAll();
            check(b.saved && c.saved, "both saved");
            ScriptHistory.Save last = editor.history().saves.get(editor.history().saves.size() - 1);
            check(last.all && last.changes.size() == 2, "Save All recorded as one");
            ScriptEditor.openIn(PCARD.pc, button, -1, true, false, true);
            editor.showHistory();
        });
        ScriptHistoryWindow w = editor.historyWindow;
        edt(() -> {
            check(w.isVisible() && w.shown == ScriptEditor.areaFor(button), "the window shows the button");
            check(w.list.getModel().getSize() == 3, "saved + two versions: " + w.list.getModel().getSize());
            check(w.list.getSelectedIndex() == 1, "nothing unsaved: the last change selected");
            check(w.diffPane.getText().contains("go home") && w.diffPane.getText().contains("go prev"), "the diff: " + w.diffPane.getText());
            check(w.takeAllButton.isVisible(), "the whole save can be taken back");
        });
        shot(w.getContentPane(), "history-window");
        edt(() -> {
            w.takeWholeSave();
            ScriptArea b = ScriptEditor.areaFor(button), c = ScriptEditor.areaFor(card);
            if (b == null) throw new AssertionError("no button tab");
            check(b.getText().contains("go prev") && !b.saved, "button back, unsaved");
            check(c.getText().contains("put 1") && !c.saved, "card back, unsaved");
            check(String.join("\n", card.scriptList).contains("broken"), "nothing saved yet: the script runs as saved");
            // the saved code selected: compared with the editor
            w.list.setSelectedIndex(0);
            check(w.diffPane.getText().contains("go home") && w.takeButton.isEnabled(), "saved vs editor");
            w.takeVersion();
            check(b.saved, "taking the saved code back is no change");
        });
        shot(editor.getContentPane(), "editor-after-take");
        // a crash with an unsaved edit: the draft comes back next time
        edt(() -> {
            ScriptArea c = ScriptEditor.areaFor(card);
            check(!c.saved, "card still unsaved");
            editor.writeDrafts();
        });
        File drafts = new File(editor.history().dir, "drafts.dat");
        check(drafts.isFile(), "the unsaved card script is a draft on disk");
        edt(() -> {
            // the crash: the editor goes without asking, nothing more is written
            if (editor.draftTimer != null) editor.draftTimer.stop();
            ScriptEditor.tabPane = null;
            w.dispose();
            editor.dispose();
            stack.scriptEditor = null;
        });
        ScriptHistory.forgetAll();
        build(file);
        // the stack as it was saved before the crash
        button.setScript("on mouseUp\n  go home\nend mouseUp");
        card.setScript("on openCard\n  broken(\nend openCard");
        HZ.setStack(stack);
        PCARD.pc.stack = stack;
        edt(() -> ScriptEditor.openIn(PCARD.pc, button, -1, true, false, true));
        ScriptEditor again = stack.scriptEditor;
        edt(() -> {
            ScriptArea c = ScriptEditor.areaFor(card);
            check(c != null && c.restoredDraft && !c.saved && c.getText().contains("put 1"), "the draft is back, unsaved");
            check(ScriptEditor.selectedArea() == ScriptEditor.areaFor(button), "the script asked for stays selected");
            check(String.join("\n", card.scriptList).contains("put 1") == false, "not saved by the restore");
            ScriptEditor.saveScript(c);
            check(String.join("\n", card.scriptList).contains("put 1"), "saved as usual");
        });
        check(!drafts.exists(), "nothing unsaved: no draft file");
        edt(() -> {
            for (ScriptArea a : ScriptEditor.openAreas()) a.saved = true;
            again.dispose();
        });
    }

    static void shot(Component c, String name) throws Exception {
        String out = System.getProperty("out");
        if (out == null) return;
        edt(() -> {
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(c.getWidth(), c.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            c.paint(g);
            g.dispose();
            try { javax.imageio.ImageIO.write(img, "png", new File(out, name + ".png")); } catch (IOException e) { throw new UncheckedIOException(e); }
        });
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    public static void main(String[] args) throws Exception {
        boolean headless = GraphicsEnvironment.isHeadless();
        PCARD.language = System.getProperty("language", "en");
        Path tmp = Files.createTempDirectory("hz-script-history");
        File root = tmp.resolve("ScriptHistory").toFile();
        ScriptHistory.rootOverride = root;
        File file = tmp.resolve("Lab.hzb").toFile();
        if (!headless) {
            PCARD.pc = new PCARD();
            HZ.setIntl(new International(PCARD.language));
            java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init");
            init.setAccessible(true);
            TTalk.talk = new TTalk();
            init.invoke(TTalk.talk);
        }
        build(file);
        keys();
        diffs();
        saves(root);
        if (!headless) {
            try { window(file); }
            catch (Throwable t) { t.printStackTrace(); System.exit(1); }
        }
        deleteTree(tmp.toFile());
        System.out.println("ScriptHistoryTest OK");
        System.exit(0);
    }
}
