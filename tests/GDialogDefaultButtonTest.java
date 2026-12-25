import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;

/**
 * Return in HyperZebra's own messages and at the end of an export: a message with one button (its OK first, as HyperZebra's
 * own pass it) closes on Return; answer's last button stays the default; two buttons without a third (Cancel and Delete) keep
 * none. Every export ends alike (GDialog.exported): [its own steps] [Show in Finder] [OK], OK answering Return.
 */
public class GDialogDefaultButtonTest {
    public static void main(String[] args) throws Exception {
        File state = Files.createTempDirectory("gdialog-default").toFile();
        System.setProperty("hz.state.dir", state.getPath());
        SwingUtilities.invokeAndWait(() -> {
            try { PCARD.pc = new PCARD(); HZ.setIntl(new International("English")); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        try {
            // HyperZebra's own message: "OK" in b1, nothing else
            GDialog d = open(() -> new GDialog(PCARD.pc, "Message", null, "OK", null, null));
            check(defaultText(d).equals("OK"), "a one-button message has it as the default: " + defaultText(d));
            pressReturn(d);
            check(closed(d) && GDialog.clicked.equals("OK"), "Return closes a one-button message");

            // a stack's answer: the last button is the default, as before
            d = open(() -> new GDialog(PCARD.pc, "Pick", null, "Yes", "No", "Maybe"));
            check(defaultText(d).equals("Maybe"), "answer's last button is the default");
            pressReturn(d);
            check(closed(d) && GDialog.clicked.equals("Maybe"), "Return answers with the last button");

            // two buttons without a third (Cancel and Delete): no default, Return does nothing
            d = open(() -> new GDialog(PCARD.pc, "Delete it?", null, "Cancel", "Delete", null));
            check(defaultText(d).equals("") && GDialog.defaultButton == null, "two buttons without b3 keep no default (not the last dialog's)");
            pressReturn(d);
            check(!closed(d), "Return does not delete");
            click(d, "Cancel");
            check(closed(d) && GDialog.clicked.equals("Cancel"), "a click decides");

            // the end of an export
            final File out = new File(state, "Exported");
            out.mkdir();
            final List<File> revealed = new ArrayList<File>();
            GDialog.revealForTest = revealed::add;
            AtomicReference<String> answer = new AtomicReference<String>();
            d = open(() -> answer.set(GDialog.exported(null, "Done", out, "List…", null, "Try in Browser")));
            check(buttons(d).equals(List.of("List…", "Try in Browser", "Show in Finder", "OK")), "its own steps, Show in Finder, OK: " + buttons(d));
            check(defaultText(d).equals("OK"), "OK is the default of an export's end");
            pressReturn(d);
            check(closed(d) && "".equals(waitFor(answer)) && revealed.isEmpty(), "Return only closes it");

            answer.set(null);
            d = open(() -> answer.set(GDialog.exported(null, "Done", out, "Try in Browser")));
            click(d, "Show in Finder");
            check("".equals(waitFor(answer)) && revealed.size() == 1 && revealed.get(0).equals(out), "Show in Finder shows the export");

            answer.set(null);
            d = open(() -> answer.set(GDialog.exported(null, "Done", out, "Try in Browser")));
            click(d, "Try in Browser");
            check("Try in Browser".equals(waitFor(answer)), "a step answers with its name");

            answer.set(null);
            d = open(() -> answer.set(GDialog.exported(null, "Done", null)));
            check(buttons(d).equals(List.of("OK")), "nothing to show: OK alone");
            pressReturn(d);
            check(closed(d) && "".equals(waitFor(answer)), "and Return closes it");
            System.out.println("GDialogDefaultButtonTest: all passed");
        } finally {
            GDialog.revealForTest = null;
            SwingUtilities.invokeAndWait(() -> { if (PCARD.pc != null) PCARD.pc.dispose(); });
        }
        System.exit(0);
    }

    /** Puts a modal dialog up from the event thread and returns it once it shows. */
    private static GDialog open(Runnable show) throws Exception {
        SwingUtilities.invokeLater(show);
        for (int i = 0; i < 200; i++) {
            Thread.sleep(25);
            AtomicReference<GDialog> found = new AtomicReference<GDialog>();
            SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) if (w instanceof GDialog && w.isShowing()) found.set((GDialog) w); });
            if (found.get() != null) { Thread.sleep(150); return found.get(); }
        }
        throw new AssertionError("no dialog came up");
    }
    private static String defaultText(GDialog d) throws Exception {
        AtomicReference<String> t = new AtomicReference<String>("");
        SwingUtilities.invokeAndWait(() -> { JButton b = d.getRootPane().getDefaultButton(); if (b != null) t.set(b.getText()); });
        return t.get();
    }
    private static List<String> buttons(GDialog d) throws Exception {
        List<String> r = new ArrayList<String>();
        SwingUtilities.invokeAndWait(() -> collect(d.getContentPane(), r));
        return r;
    }
    private static void collect(java.awt.Container c, List<String> r) {
        for (java.awt.Component x : c.getComponents()) {
            if (x instanceof JButton) r.add(((JButton) x).getText());
            else if (x instanceof java.awt.Container) collect((java.awt.Container) x, r);
        }
    }
    /** Return as the keyboard sends it, to the dialog's root pane (its default button's binding). */
    private static void pressReturn(GDialog d) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JRootPane root = d.getRootPane();
            long now = System.currentTimeMillis();
            root.dispatchEvent(new KeyEvent(root, KeyEvent.KEY_PRESSED, now, 0, KeyEvent.VK_ENTER, '\n'));
            root.dispatchEvent(new KeyEvent(root, KeyEvent.KEY_RELEASED, now, 0, KeyEvent.VK_ENTER, '\n'));
        });
        Thread.sleep(150);
    }
    private static void click(GDialog d, String name) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<JButton> all = new ArrayList<JButton>();
            find(d.getContentPane(), all);
            for (JButton b : all) if (b.getText().equals(name)) { b.doClick(); return; }
            throw new AssertionError("no button " + name);
        });
        Thread.sleep(150);
    }
    private static void find(java.awt.Container c, List<JButton> r) {
        for (java.awt.Component x : c.getComponents()) {
            if (x instanceof JButton) r.add((JButton) x);
            else if (x instanceof java.awt.Container) find((java.awt.Container) x, r);
        }
    }
    private static boolean closed(GDialog d) throws Exception {
        AtomicReference<Boolean> s = new AtomicReference<Boolean>();
        SwingUtilities.invokeAndWait(() -> s.set(!d.isShowing()));
        return s.get();
    }
    private static String waitFor(AtomicReference<String> answer) throws Exception {
        for (int i = 0; i < 100 && answer.get() == null; i++) Thread.sleep(20);
        return answer.get();
    }
    private static void check(boolean ok, String what) {
        if (!ok) { System.err.println("FAILED: " + what); System.exit(1); }
        System.out.println("ok - " + what);
    }
}
