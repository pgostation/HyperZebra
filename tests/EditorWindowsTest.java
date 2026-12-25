import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * The editing windows go on showing what is there, and act on what they show: two picture editors and two Content… windows
 * have each their own Undo, their check marks are the settings; a value being typed in the variable list, and the widths of its
 * columns, stay when the list is made again; the lists of behaviors, panel templates and shaders follow the stack; the media
 * window goes with its button; Auto Select makes the lines as high as its box says; a place typed changes that number alone; a
 * pixel effect's new name is a rename that what is drawn with it follows; a font's name typed in Shape Info is taken when the
 * window closes. Needs a display.
 */
public class EditorWindowsTest {
	static JMenuItem item(JFrame window, String menu, String name) {
		JMenuItem mi = GMenu.searchMenuItem(window.getJMenuBar(), PCARD.pc.intl.getText(menu), PCARD.pc.intl.getText(name));
		EditorFixture.check(mi != null, "no item " + menu + "/" + name);
		return mi;
	}
	static boolean marked(JFrame window, String menu, String name) { return ((JCheckBoxMenuItem) item(window, menu, name)).isSelected(); }

	static void pictures() throws Exception {
		EditorFixture.edt(() -> {
			Rsrc work = ResSession.of(PCARD.pc.stack).work;
			IconEditor[] e = new IconEditor[2];
			PaintTool.antialias = false;
			for (int i = 0; i < 2; i++) {
				int id = MediaImport.addIcon(work, "dot " + i, new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), 2000);
				e[i] = new IconEditor(PCARD.pc, work, "ICON", id);
			}
			EditorFixture.check(!item(e[0], "Edit", "Undo Paint").isEnabled() && !item(e[1], "Edit", "Undo Paint").isEnabled(), "nothing to undo yet");
			// drawn in the first one, opened before the second
			PaintTool.owner = e[0];
			PaintUndo.snapshot(e[0]);
			e[0].mainImg.setRGB(3, 3, 0xFF000000);
			PaintUndo.flush(e[0]);
			EditorFixture.check(item(e[0], "Edit", "Undo Paint").isEnabled(), "the picture drawn in has its Undo");
			EditorFixture.check(!item(e[1], "Edit", "Undo Paint").isEnabled(), "the other has none");
			// the marks are the settings, also when they were changed elsewhere
			EditorFixture.equal(marked(e[0], "Paint", "FatBits"), e[0].bit > 1, "FatBits as the picture is shown");
			EditorFixture.check(!marked(e[0], "Paint", "Antialias"), "Antialias off");
			PaintTool.antialias = true;
			for (var l : e[0].getJMenuBar().getMenu(menuAt(e[0], "Paint")).getMenuListeners()) l.menuSelected(new javax.swing.event.MenuEvent(e[0]));
			EditorFixture.check(marked(e[0], "Paint", "Antialias"), "Antialias switched on elsewhere: marked when the menu opens");
			PaintTool.antialias = false;
			for (IconEditor x : e) { x.dropDraft(); x.dispose(); }
			PaintTool.owner = PCARD.pc;
			ResSession.of(PCARD.pc.stack).discard();
		});
	}
	static int menuAt(JFrame w, String title) {
		for (int i = 0; i < w.getJMenuBar().getMenuCount(); i++) if (PCARD.pc.intl.getText(title).equals(w.getJMenuBar().getMenu(i).getText())) return i;
		throw new AssertionError("no menu " + title);
	}

	/** Two Content… windows: each one's Undo is of its own text. */
	static void contents() throws Exception {
		EditorFixture.edt(() -> {
			IdeTest.btn.setText("one");
			IdeTest.hidden.setText("two");
			TextEditor a = new TextEditor(PCARD.pc, IdeTest.btn), b = new TextEditor(PCARD.pc, IdeTest.hidden);
			EditorFixture.check(!item(a, "Edit", "Undo").isEnabled() && !item(a, "Edit", "Redo").isEnabled(), "nothing typed: nothing to undo");
			a.area.append("!");
			b.area.append("?");
			EditorFixture.check(item(a, "Edit", "Undo").isEnabled() && item(b, "Edit", "Undo").isEnabled(), "typed: Undo in each");
			item(a, "Edit", "Undo").doClick(0);
			EditorFixture.equal(a.area.getText() + " " + b.area.getText(), "one two?", "Undo in the first window is the first window's");
			EditorFixture.check(!item(a, "Edit", "Undo").isEnabled() && item(a, "Edit", "Redo").isEnabled() && item(b, "Edit", "Undo").isEnabled(), "and its items follow");
			item(a, "Edit", "Redo").doClick(0);
			EditorFixture.equal(a.area.getText(), "one!", "Redo");
			a.dispose();
			b.dispose();
		});
	}

	static int row(JTable t, String name) {
		for (int i = 0; i < t.getRowCount(); i++) if (name.equals(t.getValueAt(i, 0))) return i;
		return -1;
	}
	/** The list made again (a script's stop) while a value is being typed. */
	static void variables() throws Exception {
		TTalk.setGlobal("mmm", "first");
		EditorFixture.edt(() -> { new VariableWatcher().setVisible(true); VariableWatcher.refresh(); });
		JTable table = EditorFixture.get(VariableWatcher.watcherWindow, "table");
		EditorFixture.until(() -> row(table, "*mmm") >= 0, "the variable is listed");
		EditorFixture.edt(() -> {
			table.getColumnModel().getColumn(0).setPreferredWidth(61);
			table.editCellAt(row(table, "*mmm"), 1);
			JTextComponent field = typing(table);
			field.setText("half ty");
			field.setCaretPosition(4);
		});
		TTalk.setGlobal("aaa", "another"); // (a row more: the places change)
		VariableWatcher.refresh();
		EditorFixture.until(() -> row(table, "*aaa") >= 0, "the list is made again");
		EditorFixture.edt(() -> {
			EditorFixture.equal(OpenCloseKeepsTest.value("mmm"), "first", "what is half typed is not the variable's value");
			EditorFixture.check(table.isEditing() && table.getEditingRow() == row(table, "*mmm"), "the typing goes on, at the variable's row");
			EditorFixture.equal(typing(table).getText() + " " + typing(table).getCaretPosition(), "half ty 4", "with its text and place");
			EditorFixture.equal(table.getColumnModel().getColumn(0).getPreferredWidth(), 61, "the column's width is kept");
			typing(table).setText("typed");
			table.getCellEditor().stopCellEditing();
			EditorFixture.equal(OpenCloseKeepsTest.value("mmm"), "typed", "and is taken when it ends");
			VariableWatcher.watcherWindow.dispose();
		});
	}
	static JTextComponent typing(JTable t) {
		if (t.getEditorComponent() instanceof JTextComponent c) return c;
		return EditorFixture.all((java.awt.Container) t.getEditorComponent(), JTextComponent.class).get(0);
	}

	static List<String> names(JList<?> list) {
		List<String> n = new ArrayList<>();
		for (int i = 0; i < list.getModel().getSize(); i++) {
			Object o = list.getModel().getElementAt(i);
			n.add(o instanceof OObject b ? b.name : o instanceof OPanelTemplate t ? t.name : String.valueOf(o));
		}
		return n;
	}
	/** Objects > Behaviors… and Panel Templates…: what a script or Undo changes, and another stack in the card window. */
	static void lists() throws Exception {
		OStack stack = PCARD.pc.stack;
		EditorFixture.edt(() -> BehaviorChooser.openWindow(PCARD.pc));
		JList<?> behaviors = EditorFixture.named(owned("behaviors"), JList.class, "behaviors");
		EditorFixture.equal(names(behaviors), List.of(), "no behavior yet");
		OBehavior[] made = {null};
		EditorFixture.edt(() -> { var before = AuthoringUndo.capture(); made[0] = OBehavior.create(stack, "walks", ""); AuthoringUndo.commit(before); });
		EditorFixture.until(() -> names(behaviors).equals(List.of("walks")), "a behavior made elsewhere is listed");
		EditorFixture.edt(() -> made[0].rename("runs"));
		EditorFixture.until(() -> names(behaviors).equals(List.of("runs")), "its new name");
		EditorFixture.edt(EditorFixture::undo);
		EditorFixture.until(() -> names(behaviors).isEmpty(), "undone: listed no more");

		EditorFixture.edt(() -> PanelTemplateWindow.openWindow(PCARD.pc));
		JList<?> templates = EditorFixture.named(owned("panelTemplates"), JList.class, "panelTemplates");
		JButton insert = EditorFixture.named(owned("panelTemplates"), JButton.class, "insertTemplate");
		EditorFixture.edt(() -> {
			OPanel p = IdeTest.card.newPanel("Box");
			IdeTest.btn.panelId = p.id;
			var before = AuthoringUndo.capture();
			OPanelTemplate.register(p, "Card part");
			AuthoringUndo.commit(before);
		});
		EditorFixture.until(() -> names(templates).equals(List.of("Card part")), "a template made elsewhere is listed");
		EditorFixture.edt(() -> { templates.setSelectedIndex(0); EditorFixture.check(insert.isEnabled(), "it can be put on the card"); });
		// another stack comes into the card window: its list, not the one the window was opened for
		OStack other = new OStack(null);
		EditorFixture.edt(() -> { OBehavior.create(other, "other's", ""); PCARD.pc.stack = other; });
		try {
			EditorFixture.until(() -> names(templates).isEmpty() && !insert.isEnabled() && names(behaviors).equals(List.of("other's")), "the lists of the stack shown");
		} finally { EditorFixture.edt(() -> PCARD.pc.stack = stack); }
		EditorFixture.until(() -> names(templates).equals(List.of("Card part")), "and back");
		EditorFixture.edt(() -> {
			EditorFixture.undo();
			IdeTest.btn.panelId = 0;
			owned("behaviors").dispose();
			owned("panelTemplates").dispose();
		});
	}
	/** The window on show with a list of that name. */
	static javax.swing.JDialog owned(String list) {
		for (Window w : Window.getWindows()) if (w.isShowing() && w instanceof javax.swing.JDialog d)
			for (JList<?> l : EditorFixture.all(d.getContentPane(), JList.class)) if (list.equals(l.getName())) return d;
		throw new AssertionError("no window with the list " + list);
	}

	static ButtonMediaDialog media() { return EditorFixture.window(ButtonMediaDialog.class); }
	/** The GIF / MP4… window: another button's is another one, and it goes with its button. */
	static void media2() throws Exception {
		IconTypeEditor[] icons = {null};
		EditorFixture.edt(() -> { icons[0] = new IconTypeEditor(PCARD.pc, "ICON", IdeTest.btn); ButtonMediaDialog.open(icons[0], IdeTest.btn, null); });
		EditorFixture.edt(() -> {
			EditorFixture.equal(EditorFixture.<OButton>get(media(), "button").name, "Go", "the button's");
			ButtonMediaDialog first = media();
			ButtonMediaDialog.open(icons[0], IdeTest.btn, null);
			EditorFixture.check(media() == first, "the same button's: the window there is");
			ButtonMediaDialog.open(icons[0], IdeTest.hidden, null);
			EditorFixture.equal(EditorFixture.<OButton>get(media(), "button").name, "Secret", "another button's: its own");
			EditorFixture.check(!first.isDisplayable(), "one at a time");
			var before = AuthoringUndo.capture();
			IdeTest.card.partsList.remove(IdeTest.hidden);
			IdeTest.card.btnList.remove(IdeTest.hidden);
			AuthoringUndo.commit(before);
		});
		EditorFixture.until(() -> media() == null, "the window goes with its button");
		EditorFixture.edt(() -> { EditorFixture.undo(); icons[0].dispose(); ResSession.of(PCARD.pc.stack).discard(); });
	}

	/** Field Info's Auto Select, and the numbers of a place. */
	static void info() throws Exception {
		EditorFixture.edt(() -> {
			OField f = new OField(IdeTest.card, 5);
			f.name = "Words"; f.left = 200; f.top = 20; f.width = 100; f.height = 60;
			AuthoringUndoTest.add(IdeTest.card, f);
			OCard.reloadCurrentCard();
			IdeTest.tool("Field");
			AuthDialog.openAuthDialog(PCARD.pc, "field", f);
			JCheckBox auto = (JCheckBox) EditorFixture.button(AuthDialog.authDialog.getContentPane(), PCARD.pc.intl.getDialogText("Auto select"));
			JCheckBox fixed = (JCheckBox) EditorFixture.button(AuthDialog.authDialog.getContentPane(), PCARD.pc.intl.getDialogText("Fixed line height"));
			EditorFixture.check(!f.autoSelect && !f.fixedLineHeight && !fixed.isSelected(), "a plain field");
			auto.doClick();
			EditorFixture.check(f.autoSelect && fixed.isSelected() && f.fixedLineHeight, "Auto Select: the lines are as high as the box says");
			EditorFixture.undo();
			EditorFixture.check(!f.autoSelect && !f.fixedLineHeight, "one step of Undo");
			AuthDialog.authDialog.dispose();
			AuthDialog.authDialog = null;
			IdeTest.tool("Browse");
		});
	}
	/** (In the IDE.) The part is moved while its place is shown; then its height alone is typed. */
	static void place() throws Exception {
		EditorFixture.edt(() -> { IdeTest.tool("Button"); GIde.pickPart(IdeTest.btn); });
		EditorFixture.edt(() -> {
			JSpinner high = EditorFixture.named(PCARD.pc, JSpinner.class, "height");
			IdeTest.btn.setTopLeft(90, 70);
			high.setValue(IdeTest.btn.height + 9);
			EditorFixture.equal(IdeTest.btn.left + " " + IdeTest.btn.top, "90 70", "the place it was moved to is kept");
		});
	}

	static void type(JTextArea text, int key, int modifiers) {
		Object name = text.getInputMap().get(KeyStroke.getKeyStroke(key, modifiers));
		EditorFixture.check(name != null && text.getActionMap().get(name) != null, "the key does something");
		text.getActionMap().get(name).actionPerformed(new ActionEvent(text, 1, ""));
	}
	/** The shader editor: Undo of the typing, and a list that follows (in the IDE its window never has the focus). */
	static void shaders() throws Exception {
		OStack stack = PCARD.pc.stack;
		String[] one = {null}, two = {null};
		EditorFixture.edt(() -> { one[0] = ShaderEditorWindow.copyOf(stack, "toon"); two[0] = ShaderEditorWindow.copyOf(stack, "toon"); ShaderEditorWindow.open(stack, one[0]); });
		ShaderEditorWindow[] w = {null};
		EditorFixture.until(() -> {
			for (Window x : Window.getWindows()) if (x instanceof ShaderEditorWindow s && s.isDisplayable()) w[0] = s;
			return w[0] != null && EditorFixture.<JList<?>>get(w[0], "list").isShowing();
		}, "the shader editor");
		JTextArea text = EditorFixture.get(w[0], "text");
		JList<String> list = EditorFixture.get(w[0], "list");
		int command = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		EditorFixture.edt(() -> {
			String was = text.getText();
			text.append("// mine");
			type(text, KeyEvent.VK_Z, command);
			EditorFixture.equal(text.getText(), was, "Undo takes the typing back");
			type(text, KeyEvent.VK_Z, command | InputEvent.SHIFT_DOWN_MASK);
			EditorFixture.equal(text.getText(), was + "// mine", "Redo");
			list.setSelectedValue(two[0], true);
			String second = text.getText();
			type(text, KeyEvent.VK_Z, command);
			EditorFixture.equal(text.getText(), second, "another shader's text: nothing of the first one's is undone in it");
		});
		String[] three = {null};
		EditorFixture.edt(() -> three[0] = ShaderEditorWindow.copyOf(stack, "toon"));
		EditorFixture.until(() -> names(list).contains(three[0]), "a shader made elsewhere is listed");
		EditorFixture.edt(() -> w[0].dispose());
	}

	/** A pixel filter's new name: one effect, and the parts and pictures drawn with it, on every card. */
	static void pixelName() throws Exception {
		OStack stack = PCARD.pc.stack;
		OCard far = new OCard(stack);
		far.id = 4711; far.bgid = -5; far.name = "Far"; far.parent = IdeTest.card.parent; far.bg = IdeTest.card.bg;
		OButton there = new OButton(far, 9);
		there.name = "There";
		far.partsList.add(there);
		far.btnList.add(there);
		stack.cardIdList.add(far.id);
		EditorFixture.edt(() -> {
			stack.pixelEffects = stack.pixelEffects.with(PixelEffects.Definition.compile("waves", false, "put 255 - r into r")).with(PixelEffects.Definition.compile("last", false, "put 0 into r"));
			IdeTest.btn.effects = VisualEffects.parse("pixel Waves, 3, 4", 80);
			IdeTest.hidden.effects = VisualEffects.parse("pixel last", 100);
			there.effects = VisualEffects.parse("pixel waves", 100);
			far.pictureEffects = VisualEffects.parse("pixel waves", 100);
			far.changed = false;
		});
		String before = "waves last | pixel Waves, 3, 4 80.0 | pixel last | pixel waves | pixel waves";
		java.util.function.Supplier<String> now = () -> {
			StringBuilder b = new StringBuilder();
			for (var d : stack.pixelEffects.definitions()) b.append(d.name()).append(' ');
			return b + "| " + IdeTest.btn.effects.text + " " + IdeTest.btn.effects.strength + " | " + IdeTest.hidden.effects.text + " | " + there.effects.text + " | " + far.pictureEffects.text;
		};
		EditorFixture.equal(now.get(), before, "drawn with the effect");
		SwingUtilities.invokeLater(() -> PixelEffectDialog.open(PCARD.pc, stack));
		EditorFixture.until(() -> EditorFixture.window(PixelEffectDialog.class) != null, "the pixel effects");
		String after = "ripples last | pixel ripples, 3, 4 80.0 | pixel last | pixel ripples | pixel ripples";
		EditorFixture.edt(() -> {
			PixelEffectDialog d = EditorFixture.window(PixelEffectDialog.class);
			JTextField name = EditorFixture.named(d, JTextField.class, "pixelEffectName");
			EditorFixture.equal(name.getText(), "waves", "the first effect is shown");
			name.setText("ripples");
			EditorFixture.button(d, International.t("Apply")).doClick();
			EditorFixture.equal(now.get(), after, "its new name");
			EditorFixture.check(far.changed, "the other card is saved");
			d.dispose();
			EditorFixture.check(EditorFixture.undo(), "one step of Undo");
			EditorFixture.equal(now.get(), before, "undone, on the other card too");
			EditorFixture.redo();
			EditorFixture.equal(now.get(), after, "done again");
		});
		EditorFixture.edt(() -> { stack.cdCacheList.remove(far); stack.cardIdList.remove(Integer.valueOf(far.id)); IdeTest.btn.effects = VisualEffects.NONE; IdeTest.hidden.effects = VisualEffects.NONE; });
	}

	/** Shape Info's font typed without Return. */
	static void shapeFont() throws Exception {
		EditorFixture.edt(() -> {
			OShape s = OpenCloseKeepsTest.make(71, "rectangle");
			ShapeInfoPanel info = new ShapeInfoPanel(s);
			JComboBox<?> font = EditorFixture.get(info, "font");
			((JTextField) font.getEditor().getEditorComponent()).setText("Courier New");
			info.finish();
			EditorFixture.check(EditorFixture.xml(s).contains("Courier New"), "the font typed is the shape's: " + EditorFixture.xml(s));
			IdeTest.card.shapeList.remove(s);
		});
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, args.length > 0 ? args[0] : "ja");
		pictures();
		contents();
		variables();
		lists();
		media2();
		info();
		pixelName();
		shapeFont();
		GIde.enabled = true;
		place();
		shaders();
		System.out.println("EditorWindowsTest passed");
		Runtime.getRuntime().halt(0);
	}
}
