import java.awt.Color;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

/**
 * A window opened to look and closed again changes nothing: Shape Info with values finer than its fields show or outside its
 * sliders (a line of 1.375 became 1.38, a blur of 0.4 became 0), the Font window with a size its list lacks, a panel's data
 * and the variable watcher with values of several lines (the cell opened made them one). And what is changed there is written.
 * Needs a display.
 */
public class OpenCloseKeepsTest {
	static void shape(OShape s, String what) throws Exception {
		String before = EditorFixture.xml(s);
		ShapeInfoPanel info = new ShapeInfoPanel(s);
		info.finish();
		EditorFixture.equal(EditorFixture.xml(s), before, what + ": opened and closed");
		// one thing changed: the others stay as fine as they were
		info = new ShapeInfoPanel(s);
		info.name.setText("Named");
		info.finish();
		EditorFixture.equal(EditorFixture.xml(s), before.replace("name=\"" + s.kind + "\"", "name=\"Named\""), what + ": only the name changed");
	}
	static OShape make(int id, String kind) {
		OShape s = OShape.create(IdeTest.card, id, kind);
		s.name = kind;
		s.left = 20; s.top = 20; s.width = 81; s.height = 63;
		IdeTest.card.shapeList.add(s);
		return s;
	}
	static void shapes() throws Exception {
		OShape s = make(71, "ellipse");
		s.strokeWidth = 1.375f; s.opacity = 0.335f; s.rotation = 30.4f;
		s.outlines.add(new OShape.Outline(2.125f, Color.RED));
		s.shadows.add(new OShape.Shadow(1.625f, -2.375f, 3.4375f, 0.625f, new Color(10, 20, 30, 77)));
		shape(s, "line, opacity, turn, outline, shadow");
		String[] steps = {"<feGaussianBlur stdDeviation=\"0.4\"/>", "<feGaussianBlur stdDeviation=\"3 1\"/>", "<feGaussianBlur stdDeviation=\"45\"/>",
			"<feColorMatrix type=\"saturate\" values=\"0.355\"/>", "<feColorMatrix type=\"hueRotate\" values=\"12.7\"/>",
			"<feDropShadow dx=\"1.3\" dy=\"70\" stdDeviation=\"0.7\" flood-color=\"#123456\" flood-opacity=\"0.333\"/>", "<feMorphology operator=\"dilate\" radius=\"1.4\"/>"};
		int id = 80;
		for (String step : steps) {
			OShape f = make(id++, "rectangle");
			f.svgFilter = SvgFilter.fromSvgText("<filter>" + step + "</filter>");
			EditorFixture.check(!f.svgFilter.primitives.isEmpty(), "a filter: " + step);
			shape(f, step);
		}
		OShape all = make(id++, "rectangle");
		all.svgFilter = SvgFilter.fromSvgText("<filter>" + String.join("", steps) + "</filter>");
		shape(all, "all the filters");
		OShape g = make(id++, "rectangle");
		g.gradientStart = Color.YELLOW; g.gradientEnd = Color.BLUE;
		g.gradientX1 = 0.123f; g.gradientY1 = 0.077f; g.gradientX2 = 0.913f; g.gradientY2 = 0.881f;
		shape(g, "a gradient");

		// changed: written
		ShapeInfoPanel info = new ShapeInfoPanel(s);
		info.opacity.setValue(50); info.rotation.setValue(45); info.strokeWidth.setValue(3.0);
		info.finish();
		EditorFixture.check(Math.abs(s.opacity - 0.5f) < 1e-6 && s.rotation == 45 && s.strokeWidth == 3, "changed values are written: " + s.opacity + ", " + s.rotation + ", " + s.strokeWidth);
		OShape f = (OShape) IdeTest.card.shapeList.get(1);
		info = new ShapeInfoPanel(f);
		info.filters.steps.get(0).values[0].setValue(7);
		info.finish();
		EditorFixture.check(EditorFixture.xml(f).contains("stdDeviation=\"7\""), "a filter's changed value is written: " + EditorFixture.xml(f));
	}

	static void font(String font, int size, int style, int align, boolean change) throws Exception {
		GFontDialog.selectedFont = "?"; GFontDialog.selectedSize = -1; GFontDialog.selectedStyle = -1; GFontDialog.selectedAlign = -1;
		SwingUtilities.invokeLater(() -> new GFontDialog(PCARD.pc, font, size, style, align)); // (modal)
		EditorFixture.until(() -> EditorFixture.window(GFontDialog.class) != null, "the Font window");
		EditorFixture.edt(() -> {
			GFontDialog window = EditorFixture.window(GFontDialog.class);
			if (change) for (AbstractButton b : EditorFixture.all(window, AbstractButton.class)) if ("Italic".equals(b.getActionCommand())) b.doClick();
			window.dispose();
		});
		EditorFixture.until(() -> EditorFixture.window(GFontDialog.class) == null, "the Font window closes");
		EditorFixture.equal(GFontDialog.selectedFont + " " + GFontDialog.selectedSize + " " + GFontDialog.selectedStyle + " " + GFontDialog.selectedAlign,
			font + " " + size + " " + (change ? style ^ 2 : style) + " " + align, "the Font window closed as it opened" + (change ? " but for Italic" : ""));
	}

	/** The cell opened for editing, a word added to its end or not, and left. */
	static void cell(JTable table, int row, String add) {
		EditorFixture.check(table.editCellAt(row, 1), "the value can be edited");
		JTextArea area = (JTextArea) table.getEditorComponent();
		if (!add.isEmpty()) area.append(add);
		table.getCellEditor().stopCellEditing();
	}
	static void panelData() throws Exception {
		OPanel panel = IdeTest.card.newPanel("P");
		panel.setAllData("");
		String lines = "one\ntwo\n\nthree";
		panel.values.put("list", lines);
		panel.values.put("word", "x");
		for (String add : new String[]{"", "\nfour"}) {
			SwingUtilities.invokeLater(() -> PanelDataDialog.show(panel)); // (modal)
			String title = International.t("Panel Data");
			EditorFixture.until(() -> dialog(title) != null, "the panel's data");
			EditorFixture.edt(() -> {
				JDialog window = dialog(title);
				cell(EditorFixture.all(window, JTable.class).get(0), 0, add);
				EditorFixture.button(window, International.t("OK")).doClick();
			});
			EditorFixture.until(() -> dialog(title) == null, "the panel's data closes");
			EditorFixture.edt(() -> {}); // (it is written as the window is closed)
			EditorFixture.equal(panel.values.get("list"), lines + add, "a panel's value of several lines" + (add.isEmpty() ? " only looked at" : " with one more"));
			EditorFixture.equal(panel.values.get("word"), "x", "the other value");
		}
	}
	static JDialog dialog(String title) {
		for (java.awt.Window w : java.awt.Window.getWindows()) if (w instanceof JDialog d && d.isShowing() && title.equals(d.getTitle())) return d;
		return null;
	}
	static void watcher() throws Exception {
		TTalk.setGlobal("lines", "one\ntwo\nthree");
		EditorFixture.edt(() -> {
			new VariableWatcher().setVisible(true);
			VariableWatcher.refresh();
		});
		JTable table = EditorFixture.get(VariableWatcher.watcherWindow, "table");
		int[] row = {-1};
		EditorFixture.until(() -> {
			for (int i = 0; i < table.getRowCount(); i++) if ("*lines".equals(table.getValueAt(i, 0))) row[0] = i;
			return row[0] >= 0;
		}, "the variable is listed");
		EditorFixture.edt(() -> {
			cell(table, row[0], "");
			EditorFixture.equal(value("lines"), "one\ntwo\nthree", "a variable of several lines only looked at");
			cell(table, row[0], "!");
			EditorFixture.equal(value("lines"), "one\ntwo\nthree!", "a variable of several lines changed");
			// Return ends the edit, Shift-Return is a line more
			table.editCellAt(row[0], 1);
			JTextArea area = (JTextArea) table.getEditorComponent();
			area.setCaretPosition(3);
			EditorFixture.focus(area);
			area.dispatchEvent(new KeyEvent(area, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_ENTER, '\n'));
			EditorFixture.check(table.isEditing() && area.getText().startsWith("one\n\n"), "Shift-Return puts a line in");
			area.dispatchEvent(new KeyEvent(area, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_ENTER, '\n'));
			EditorFixture.check(!table.isEditing(), "Return ends the edit");
			EditorFixture.equal(value("lines"), "one\n\ntwo\nthree!", "and takes the value");
			VariableWatcher.watcherWindow.dispose();
		});
	}
	static String value(String name) {
		int at = TTalk.globalData.nameList.indexOf(name);
		return String.valueOf(TTalk.globalData.valueList.get(at));
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, args.length > 0 ? args[0] : "English");
		EditorFixture.edt(OpenCloseKeepsTest::shapes);
		String family = java.awt.Font.MONOSPACED;
		for (String f : List.of("geneva", "No Such Font", family)) for (int size : new int[]{12, 13, 144, 200}) font(f, size, 5, 2, false);
		font("Courier New", 200, 0, -1, true);
		panelData();
		watcher();
		System.out.println("OpenCloseKeepsTest passed");
		Runtime.getRuntime().halt(0);
	}
}
