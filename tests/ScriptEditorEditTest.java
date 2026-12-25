import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.swing.*;
import javax.swing.text.DefaultEditorKit;

/**
 * Editing in the Script Editor, in its real window (a tab of the IDE): Find and Replace through their dialogs in every
 * language, Replace All that puts in what it looks for, a dialog closed without a choice, one undo step for each
 * replacement, redo, scripts pasted with tabs, Windows' line ends; and what becomes of an open script when its object's
 * script is set elsewhere or the object is deleted.
 */
public class ScriptEditorEditTest {
	static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
	static void same(String expected, String actual, String label) {
		check(expected.equals(actual), label + ": expected [" + expected.replace("\n", "\\n") + "] got [" + actual.replace("\n", "\\n").replace("\t", "\\t") + "]");
	}
	static void edt(Runnable r) throws Exception {
		try { SwingUtilities.invokeAndWait(r); }
		catch (java.lang.reflect.InvocationTargetException e) { if (e.getCause() instanceof Error x) throw x; throw e; }
	}
	static void until(BooleanSupplier s, String what) throws Exception {
		boolean[] ok = {false};
		for (long end = System.currentTimeMillis() + 10000; !ok[0]; Thread.sleep(20)) {
			check(System.currentTimeMillis() < end, "in time: " + what);
			edt(() -> ok[0] = s.getAsBoolean());
		}
	}
	/** The turns of the event queue an edit leaves behind (the indentation comes on the next one) */
	static void settle() throws Exception { for (int i = 0; i < 4; i++) edt(() -> {}); }

	static ScriptArea area;
	static ScriptEditor editor() { return PCARD.pc.stack.scriptEditor; }

	static void menu(String english) {
		String shown = PCARD.pc.intl.getText(english);
		JMenuBar bar = bar();
		for (int i = 0; i < bar.getMenuCount(); i++) for (Component c : bar.getMenu(i).getMenuComponents())
			if (c instanceof JMenuItem mi && shown.equals(mi.getText())) { mi.setEnabled(true); mi.doClick(0); return; }
		throw new AssertionError("menu item " + english);
	}
	/** Replace All (a button of the Replace dialog, no menu item) with the strings as they are */
	static void replaceAll() { new SEMenuListener().actionPerformed(new java.awt.event.ActionEvent(area, 0, "Replace All")); }
	static JMenuBar bar() {
		JMenuBar bar = editor().getRootPane().getJMenuBar();
		return bar != null ? bar : editor().getJMenuBar();
	}

	static List<JButton> buttons(Container c, List<JButton> into) {
		for (Component k : c.getComponents()) { if (k instanceof JButton b) into.add(b); else if (k instanceof Container q) buttons(q, into); }
		return into;
	}
	/** Chooses the menu item, fills in the dialog that comes and presses its button with this name (null: closes it). */
	static void dialog(String item, String find, String by, String button) throws Exception {
		SwingUtilities.invokeLater(() -> menu(item));
		JDialog[] found = {null};
		until(() -> {
			for (Window w : Window.getWindows()) if ((w instanceof FindDialog || w instanceof ReplaceDialog) && w.isShowing()) found[0] = (JDialog) w;
			return found[0] != null;
		}, "the dialog of " + item);
		boolean[] pressed = {button == null};
		edt(() -> {
			if (found[0] instanceof FindDialog f && find != null) f.area.setText(find);
			if (found[0] instanceof ReplaceDialog r) { if (find != null) r.area1.setText(find); if (by != null) r.area2.setText(by); }
			if (button == null) { found[0].dispose(); return; }
			String shown = PCARD.pc.intl.getDialogText(button);
			for (JButton b : buttons(found[0].getContentPane(), new ArrayList<>())) if (shown.equals(b.getText())) { pressed[0] = true; SwingUtilities.invokeLater(() -> b.doClick(0)); }
		});
		check(pressed[0], "the button " + button);
		until(() -> !found[0].isShowing(), "the dialog closes, the edit ends: " + item);
		settle();
	}

	/** The script as opened: nothing to undo */
	static void set(String text) throws Exception {
		edt(() -> { area.setText(text); area.undobuf.clear(); area.undobuf.add(text); area.redobuf.clear(); area.setCaretPosition(0); });
		settle();
	}
	static String text() throws Exception { String[] t = {null}; edt(() -> t[0] = area.getText()); return t[0]; }

	static final String SOURCE = "on mouseUp\n  put foo into bar\n  put Foo into baz\nend mouseUp";

	/** Every language's Find and Replace buttons do what they say (they answered with their translated names). */
	static void languages() throws Exception {
		International before = PCARD.pc.intl;
		for (String tag : new String[] {"en", "ja", "de", "es", "fr", "it", "ko", "pt", "zh-Hans", "zh-Hant"}) {
			International intl = new International(tag);
			set(SOURCE);
			edt(() -> area.setCaretPosition(0));
			// (the menu bar was made in English: only the dialogs are in the language)
			String[] items = {before.getText("Find"), before.getText("Replace")};
			dialogIn(intl, items[0], "foo", null, "Find Next");
			edt(() -> check("foo".equals(area.getSelectedText()) && area.getSelectionStart() == SOURCE.indexOf("foo"), tag + ": Find Next finds: " + area.getSelectedText()));
			edt(() -> area.setCaretPosition(area.getText().length()));
			dialogIn(intl, items[0], "foo", null, "Find Prev");
			edt(() -> check("Foo".equals(area.getSelectedText()), tag + ": Find Prev finds: " + area.getSelectedText()));
			edt(() -> area.setCaretPosition(0));
			dialogIn(intl, items[1], "foo", "x", "Replace Next");
			same(SOURCE.replace("foo", "x"), text(), tag + ": Replace Next");
			set(SOURCE);
			edt(() -> area.setCaretPosition(area.getText().length()));
			dialogIn(intl, items[1], "foo", "x", "Replace Prev");
			same(SOURCE.replace("Foo", "x"), text(), tag + ": Replace Prev");
			set(SOURCE);
			dialogIn(intl, items[1], "foo", "x", "Replace All");
			same(SOURCE.replace("Foo", "x").replace("foo", "x"), text(), tag + ": Replace All");
		}
		PCARD.pc.intl = before;
	}
	static void dialogIn(International intl, String item, String find, String by, String button) throws Exception {
		International before = PCARD.pc.intl;
		String command = before.getEngText(item);
		SwingUtilities.invokeAndWait(() -> PCARD.pc.intl = intl);
		try {
			SwingUtilities.invokeLater(() -> new SEMenuListener().actionPerformed(new java.awt.event.ActionEvent(area, 0, intl.getText(command))));
			pressIn(find, by, button);
		} finally { SwingUtilities.invokeAndWait(() -> PCARD.pc.intl = before); }
	}
	static void pressIn(String find, String by, String button) throws Exception {
		JDialog[] found = {null};
		until(() -> {
			for (Window w : Window.getWindows()) if ((w instanceof FindDialog || w instanceof ReplaceDialog) && w.isShowing()) found[0] = (JDialog) w;
			return found[0] != null;
		}, "the dialog");
		edt(() -> {
			if (found[0] instanceof FindDialog f) f.area.setText(find);
			if (found[0] instanceof ReplaceDialog r) { r.area1.setText(find); r.area2.setText(by); }
			String shown = PCARD.pc.intl.getDialogText(button);
			JButton press = null;
			for (JButton b : buttons(found[0].getContentPane(), new ArrayList<>())) if (shown.equals(b.getText())) press = b;
			check(press != null, "the button " + shown);
			JButton b = press;
			SwingUtilities.invokeLater(() -> b.doClick(0));
		});
		until(() -> !found[0].isShowing(), "the dialog closes");
		settle();
	}

	static void replacing() throws Exception {
		// what is put in has what is looked for in it, or is it in other letters, or nothing is looked for: it ends
		set(SOURCE);
		dialog("Replace", "foo", "foo2", "Replace All");
		same("on mouseUp\n  put foo2 into bar\n  put foo2 into baz\nend mouseUp", text(), "foo → foo2 everywhere, once");
		edt(() -> check("foo2".equals(area.getSelectedText()) && area.getSelectionStart() == area.getText().lastIndexOf("foo2"), "the last one is selected"));
		set("on mouseup\n  beep\nend mouseup");
		dialog("Replace", "mouseup", "mouseUp", "Replace All");
		same("on mouseUp\n  beep\nend mouseUp", text(), "only the letters' case changes");
		set(SOURCE);
		dialog("Replace", "", "x", "Replace All");
		same(SOURCE, text(), "nothing to look for: nothing changes");
		dialog("Replace", "", "x", "Replace Next");
		same(SOURCE, text(), "nor with Replace Next");

		// closed without a choice: nothing is done again
		dialog("Replace", "foo", "x", "Replace All");
		set(SOURCE);
		dialog("Replace", null, null, null);
		same(SOURCE, text(), "Replace closed without a choice");
		dialog("Find", "foo", null, "Find Next");
		edt(() -> area.setCaretPosition(0));
		dialog("Find", null, null, null);
		edt(() -> check(area.getSelectedText() == null, "Find closed without a choice: " + area.getSelectedText()));

		// Replace Next goes on past what it put in, Replace Prev looks at letters as Find does and goes back from it
		set(SOURCE);
		edt(() -> { area.parent.FindStr = "foo"; area.parent.ReplaceStr = "foo2"; menu("Replace Next"); menu("Replace Next"); });
		same("on mouseUp\n  put foo2 into bar\n  put foo2 into baz\nend mouseUp", text(), "Replace Next twice");
		edt(() -> menu("Replace Next"));
		same("on mouseUp\n  put foo2 into bar\n  put foo2 into baz\nend mouseUp", text(), "and there is no third");
		set(SOURCE);
		edt(() -> { area.setCaretPosition(area.getText().length()); area.parent.FindStr = "Foo"; menu("Replace Prev"); });
		same("on mouseUp\n  put foo into bar\n  put foo2 into baz\nend mouseUp", text(), "Replace Prev takes the nearest");
		edt(() -> menu("Replace Prev"));
		same("on mouseUp\n  put foo2 into bar\n  put foo2 into baz\nend mouseUp", text(), "then the one before it");
		// a found (selected) text is the one replaced
		set(SOURCE);
		edt(() -> { area.parent.ReplaceStr = "x"; menu("Find Next"); menu("Replace Next"); });
		same(SOURCE.replace("foo", "x"), text(), "the text found is replaced");
	}

	static void undo() throws Exception {
		set(SOURCE);
		edt(() -> { area.parent.FindStr = "foo"; area.parent.ReplaceStr = "qux"; menu("Replace Next"); menu("Replace Next"); menu("Undo"); });
		same(SOURCE.replace("foo", "qux"), text(), "Undo takes the last replacement back");
		edt(() -> menu("Undo"));
		same(SOURCE, text(), "and then the one before");
		// one letter for another: still a step each
		set("a a a");
		edt(() -> { area.parent.FindStr = "a"; area.parent.ReplaceStr = "b"; menu("Replace Next"); menu("Replace Next"); menu("Replace Next"); menu("Undo"); });
		same("b b a", text(), "a step for each replaced letter");
		StringBuilder many = new StringBuilder("on mouseUp\n");
		for (int i = 0; i < 40; i++) many.append("  put foo into v").append(i).append('\n');
		many.append("end mouseUp");
		set(many.toString());
		edt(() -> { area.parent.FindStr = "foo"; area.parent.ReplaceStr = "qux"; replaceAll(); });
		check(!text().contains("foo"), "forty replaced");
		edt(() -> menu("Undo"));
		same(many.toString(), text(), "one Undo for forty replacements");
		edt(() -> menu("Redo"));
		check(!text().contains("foo") && text().contains("qux"), "Redo puts them in again");
		// typing after a replacement is a step of its own
		set("x foo");
		edt(() -> { replaceAll(); area.setCaretPosition(area.getText().length()); area.replaceSelection("s"); menu("Undo"); });
		same("x qux", text(), "typed after it, undone");
		// text put in over a selection: one step
		set("one two");
		edt(() -> { area.select(4, 7); area.replaceSelection("three"); menu("Undo"); });
		same("one two", text(), "pasted over a selection, undone at once");
		// several redos, then an undo
		set("");
		edt(() -> { for (String s : new String[] {"A ", "B ", "C "}) area.replaceSelection(s); menu("Undo"); menu("Undo"); menu("Redo"); menu("Redo"); });
		same("A B C ", text(), "undone and redone twice");
		edt(() -> menu("Undo"));
		same("A B ", text(), "then one step back");
		edt(() -> menu("Redo"));
		same("A B C ", text(), "and forward");
	}

	static void indenting() throws Exception {
		same("on mouseUp\n  if x then\n    beep\n  end if\nend mouseUp", ScriptArea.reindent("on mouseUp\n\tif x then\n\t\t  beep\n\tend if\nend mouseUp"), "tabs before a line are its indentation");
		same("on a\n  put \"x\ty\"\t-- z\nend a", ScriptArea.reindent("on a\n\tput \"x\ty\"\t-- z\nend a"), "tabs in a line stay");
		set("");
		edt(() -> area.replaceSelection("on mouseUp\n\tif true then\n\t\tbeep\n\t\tput 1 into x\n\tend if\nend mouseUp"));
		settle();
		same("on mouseUp\n  if true then\n    beep\n    put 1 into x\n  end if\nend mouseUp", text(), "pasted with tabs");
		edt(() -> check(area.getCaretPosition() == area.getText().length(), "the insertion point after what was pasted: " + area.getCaretPosition()));
		edt(() -> menu("Undo"));
		same("", text(), "one Undo for the paste");
		// the Tab key: indented again, the insertion point stays in its word
		set("on mouseUp\nput 1 into x\nend mouseUp");
		edt(() -> { area.setCaretPosition("on mouseUp\nput".length()); area.replaceSelection("\t"); });
		settle();
		same("on mouseUp\n  put 1 into x\nend mouseUp", text(), "Tab indents");
		edt(() -> check(area.getCaretPosition() == "on mouseUp\n  put".length(), "after “put”: " + area.getCaretPosition()));
		// Return: the next line is indented, typing goes on there
		set(SOURCE);
		edt(() -> { area.setCaretPosition("on mouseUp\n  put foo into bar".length()); area.replaceSelection("\n"); });
		settle();
		edt(() -> area.replaceSelection("beep"));
		same("on mouseUp\n  put foo into bar\n  beep\n  put Foo into baz\nend mouseUp", text(), "Return, then a line");
		edt(() -> menu("Undo"));
		same("on mouseUp\n  put foo into bar\n  \n  put Foo into baz\nend mouseUp", text(), "the word undone: the line stays indented");

		// a document that ends its lines as Windows does: the text and its offsets are the same
		set(SOURCE);
		edt(() -> {
			area.getDocument().putProperty(DefaultEditorKit.EndOfLineStringProperty, "\r\n");
			same(SOURCE, area.getText(), "one character for each line's end");
			area.parent.FindStr = "into baz"; area.setCaretPosition(0); menu("Find Next");
			same("into baz", String.valueOf(area.getSelectedText()), "Find Next on the third line");
			area.setCaretPosition("on mouseUp\n  put foo into bar".length());
			area.replaceSelection("\n");
		});
		settle();
		same("on mouseUp\n  put foo into bar\n  \n  put Foo into baz\nend mouseUp", text(), "Return in it");
		edt(() -> check(area.caretLine() == 2 && area.caretColumn() == 2, "the insertion point on the new line: " + area.caretLine() + "," + area.caretColumn()));
	}

	static String script(OObject o) { return String.join("\n", o.scriptList); }

	/** The object's script set while its tab is open; the object deleted. */
	static void elsewhere() throws Exception {
		OButton btn = IdeTest.btn;
		edt(() -> { area.replaceAllText("on mouseUp\n  beep 1\nend mouseUp"); check(ScriptEditor.saveScript(area) && area.saved, "saved"); });
		same("on mouseUp\n  beep 1\nend mouseUp", script(btn), "in the object");
		// no unsaved edits: the tab shows the new script
		btn.setScript("on mouseUp\nbeep 99\nend mouseUp");
		until(() -> area.getText().equals("on mouseUp\n  beep 99\nend mouseUp"), "the tab shows the script set elsewhere");
		edt(() -> check(area.saved, "with nothing to save"));
		same("on mouseUp\nbeep 99\nend mouseUp", script(btn), "and the object's script as it was set");
		edt(() -> { menu("Undo"); same("on mouseUp\n  beep 1\nend mouseUp", area.getText(), "Undo brings the text before back"); check(!area.saved, "unsaved"); menu("Redo"); check(area.saved, "saved again"); });
		// unsaved edits stay; saving asks
		edt(() -> area.replaceAllText("on mouseUp\n  beep 2\nend mouseUp"));
		btn.setScript("on mouseUp\n  beep 77\nend mouseUp");
		int[] asked = {0};
		boolean[] answer = {false};
		ScriptEditor.replaceAlertForTest = () -> { asked[0]++; return answer[0]; };
		edt(() -> {
			ScriptEditor.followObjects();
			same("on mouseUp\n  beep 2\nend mouseUp", area.getText(), "the edits stay");
			menu("Save");
			check(asked[0] == 1 && !area.saved, "Save asks; Cancel keeps the edits unsaved");
			same("on mouseUp\n  beep 77\nend mouseUp", script(btn), "and the script set elsewhere");
			answer[0] = true;
			menu("Save");
			check(asked[0] == 2 && area.saved, "Replace saves");
			same("on mouseUp\n  beep 2\nend mouseUp", script(btn), "the tab's text");
			area.replaceAllText("on mouseUp\n  beep 3\nend mouseUp");
			menu("Save");
			check(asked[0] == 2 && area.saved, "a save with nothing changed elsewhere asks nothing");
		});
		// Save just after it was set elsewhere, with no edits here: the new script stays, no question
		edt(() -> {
			btn.setScript("on mouseUp\n  beep 88\nend mouseUp");
			menu("Save");
			check(asked[0] == 2, "nothing to ask");
			same("on mouseUp\n  beep 88\nend mouseUp", script(btn), "the script set elsewhere stays");
			same("on mouseUp\n  beep 88\nend mouseUp", area.getText(), "and shows");
			area.replaceAllText("on mouseUp\n  beep 3\nend mouseUp");
			menu("Save");
		});
		// the same text set again is no change
		btn.setScript("on mouseUp\n  beep 3\nend mouseUp");
		edt(() -> { area.replaceAllText("on mouseUp\n  beep 4\nend mouseUp"); menu("Save"); check(asked[0] == 2, "the same script set again asks nothing"); });
		ScriptEditor.replaceAlertForTest = null;

		// deleted with unsaved edits: the tab stays, nothing says it was saved; back again (Undo) it can be
		String[] told = {null};
		ScriptEditor.goneAlertForTest = m -> told[0] = m;
		OCardBase owner = (OCardBase) btn.parent;
		edt(() -> {
			area.replaceAllText("on mouseUp\n  beep 5\nend mouseUp");
			owner.partsList.remove(btn); owner.btnList.remove(btn);
			ScriptEditor.followObjects(); ScriptEditor.followObjects(); ScriptEditor.followObjects();
			check(ScriptEditor.openAreas().contains(area), "the tab with edits stays");
			menu("Save");
			check(told[0] != null && !area.saved, "the user is told, the text is not saved: " + told[0]);
			same("on mouseUp\n  beep 4\nend mouseUp", script(btn), "nothing written");
			owner.partsList.add(btn); owner.btnList.add(btn);
			menu("Save");
			check(area.saved, "put back, it is saved");
			same("on mouseUp\n  beep 5\nend mouseUp", script(btn), "in the button");
			// out of the list for a moment (sent back, brought closer): nothing
			owner.partsList.remove(btn); owner.btnList.remove(btn);
			ScriptEditor.followObjects();
			check(ScriptEditor.openAreas().contains(area), "gone for a moment: the tab stays");
			owner.partsList.add(btn); owner.btnList.add(btn);
			ScriptEditor.followObjects();
			// deleted with nothing to save: the tab goes, the other script's stays
			owner.partsList.remove(btn); owner.btnList.remove(btn);
		});
		until(() -> !ScriptEditor.openAreas().contains(area), "the deleted button's tab closes");
		edt(() -> check(ScriptEditor.openAreas().size() == 1 && ScriptEditor.openAreas().get(0).object == IdeTest.hidden, "the other script stays open"));
		ScriptEditor.goneAlertForTest = null;
		edt(() -> { owner.partsList.add(btn); owner.btnList.add(btn); });
	}

	/** Two scripts asked for in one turn: both open (the first one's object was lost). */
	static void opening() throws Exception {
		edt(() -> {
			IdeTest.tool("Button");
			ScriptEditor.openScriptEditor(PCARD.pc, IdeTest.btn);
			ScriptEditor.openScriptEditor(PCARD.pc, IdeTest.hidden);
		});
		until(() -> ScriptEditor.areaFor(IdeTest.btn) != null && ScriptEditor.areaFor(IdeTest.hidden) != null, "both scripts open");
		edt(() -> ScriptEditor.openScriptEditor(PCARD.pc, IdeTest.btn));
		settle();
		edt(() -> area = ScriptEditor.areaFor(IdeTest.btn));
		until(() -> ScriptEditor.selectedArea() == area, "the button's in front");
	}

	public static void main(String[] args) throws Exception {
		GIde.enabled = true;
		GIde.usePrefs = false;
		CompactColorChooserPanel.usePrefs = false;
		PCARD.autoPartTool = false;
		ScriptWorkspace.usePrefs = false;
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		int code = 0;
		try {
			edt(() -> { try { IdeTest.setUp(); } catch (Exception e) { throw new RuntimeException(e); } });
			opening();
			languages();
			replacing();
			undo();
			indenting();
			elsewhere();
			System.out.println("Script editor editing tests passed.");
		} catch (Throwable t) { t.printStackTrace(); code = 1; }
		System.exit(code);
	}
}
