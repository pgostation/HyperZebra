import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GradientPaint;
import java.awt.Color;
import java.awt.event.ActionListener;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;

/**
 * Every command does in every language what it does in English. A menu item, a button or a pop-up choice is looked up by its
 * translated text, and two English texts may share one word in a language: Undo did nothing in French and Italian, nor Browse
 * in Portuguese, paint filters and blending modes were dead or another one. So the same menus, info windows and pop-ups are
 * made in English and in each language, and what is found from the texts has to be the same, place by place. Needs a display.
 */
public class MenuLanguagesTest {
	/** The command of a menu text. Clear is HyperCard's name of Delete, one word in Japanese and German: every menu does the same for both. */
	static String english(String shown) {
		String name = PCARD.pc.intl.getEngText(shown);
		return name.equals("Clear") ? "Delete" : name;
	}
	/** The texts whose listener finds its command by the text, as the listener finds it: "Edit/Undo". */
	static List<String> menu(JMenuBar bar) { return menu(bar, true); }
	/** titled: the menus are looked up by their titles too (nothing looks up the script editor's). */
	static List<String> menu(JMenuBar bar, boolean titled) {
		List<String> list = new ArrayList<>();
		for (int i = 0; i < bar.getMenuCount(); i++) if (bar.getMenu(i) != null) {
			String title = titled ? PCARD.pc.intl.getEngText(bar.getMenu(i).getText()) : "menu " + (i + 1);
			list.add(title);
			items(bar.getMenu(i), title, list);
		}
		return list;
	}
	private static void items(JMenu menu, String path, List<String> list) {
		for (int i = 0; i < menu.getItemCount(); i++) {
			JMenuItem item = menu.getItem(i);
			if (item == null) continue;
			boolean byText = false;
			for (ActionListener l : item.getActionListeners()) byText |= l instanceof GMenuBrowse || l instanceof GMenuPaint || l instanceof IEMenuListener || l instanceof SEMenuListener;
			String shown = path + "/" + (byText ? english(item.getActionCommand()) : item instanceof JMenu ? "(a submenu)" : "(its own action)");
			list.add(shown);
			if (item instanceof JMenu sub) items(sub, shown, list);
		}
	}
	/** An info window's buttons and check boxes whose listener finds its command by the text; sorted, as a language with longer words lays them out in another order. */
	static List<String> commands(Container in) {
		List<String> list = new ArrayList<>();
		for (AbstractButton b : EditorFixture.all(in, AbstractButton.class)) for (ActionListener l : b.getActionListeners())
			if (l.getClass().getName().startsWith("AuthDialog$Auth")) list.add(PCARD.pc.intl.getDialogEngText(b.getActionCommand()));
		java.util.Collections.sort(list);
		return list;
	}
	static List<String> pops(JMenuBar bar) { // (the menus a script or HyperZebra itself looks an item up in)
		List<String> wrong = new ArrayList<>();
		for (int i = 0; i < bar.getMenuCount(); i++) if (bar.getMenu(i) != null) {
			JMenu m = bar.getMenu(i);
			String title = PCARD.pc.intl.getEngText(m.getText());
			for (int j = 0; j < m.getItemCount(); j++) if (m.getItem(j) != null) {
				String name = PCARD.pc.intl.getEngText(m.getItem(j).getText());
				JMenuItem found = GMenu.searchMenuItem(bar, title, name);
				if (found == null || !found.getText().equals(m.getItem(j).getText())) wrong.add(title + "/" + name + " finds " + (found == null ? null : found.getText()));
			}
		}
		return wrong;
	}

	static void speak(String language) throws Exception { PCARD.pc.intl = new International(language); HZ.setIntl(PCARD.pc.intl); }

	static OField field;
	static ScriptEditor script;
	static IconEditor icon;
	static TextEditor text;
	/** Everything in the language in use: what it is → its commands, in English. */
	static TreeMap<String, List<String>> everything() throws Exception {
		TreeMap<String, List<String>> all = new TreeMap<>();
		for (int mode = 0; mode < 2; mode++) {
			JMenuBar bar = new GMenu(PCARD.pc, mode).mb;
			all.put(mode == 0 ? "the card's menus" : "the paint menus", menu(bar));
			EditorFixture.equal(pops(bar), List.of(), PCARD.pc.intl.tag() + ": looked up by the English name");
		}
		new SEMenu(script); all.put("the script editor's menus", menu(script.getJMenuBar(), false));
		new IEMenu(icon); all.put("the picture editor's menus", menu(icon.getJMenuBar()));
		new TEMenu(text); all.put("the text editor's menus", menu(text.getJMenuBar()));
		OPanel panel = IdeTest.card.panelList.get(0);
		for (Object[] of : new Object[][]{{"button", IdeTest.btn}, {"field", field}, {"card", IdeTest.card}, {"background", IdeTest.card.bg}, {"stack", PCARD.pc.stack}, {"panel", panel}}) {
			AuthDialog.openAuthDialog(PCARD.pc, (String) of[0], (OObject) of[1]);
			all.put(of[0] + " info", commands(AuthDialog.body));
		}
		List<String> tools = new ArrayList<>();
		for (String t : TOOLS) tools.add(PCARD.pc.intl.getToolEngText(PCARD.pc.intl.getToolText(t)));
		all.put("the tools", tools);
		return all;
	}
	static final String[] TOOLS = {"Browse", "Button", "Field", "Shape", "Select", "Lasso", "MagicWand", "Pencil", "Brush", "Eraser", "Line", "SprayCan", "Rect", "RoundRect",
		"PaintBucket", "Oval", "Curve", "Type", "RegPoly", "Poly", "Smudge", "Stamp", "Eyedropper", "Transparency", "Paint", "Close"};

	// ------------------------------------------------------------------------------------------------- pop-ups

	/** The filters whose picture is drawn by chance: only that they do something is checked. */
	static final List<String> RANDOM = List.of("Frosted Glass", "Noise");
	/** What each filter of the pop-up makes of the picture selected, by its place. */
	static List<Integer> filters() throws Exception {
		List<Integer> made = new ArrayList<>();
		SwingUtilities.invokeLater(() -> new PaintFilter(PCARD.pc)); // (modal)
		EditorFixture.until(() -> EditorFixture.window(PaintFilter.class) != null, "the filter window");
		EditorFixture.edt(() -> {
			PaintFilter window = EditorFixture.window(PaintFilter.class);
			JComboBox<?> choice = EditorFixture.named(window, JComboBox.class, "Filter");
			EditorFixture.equal(choice.getItemCount(), PaintFilter.FILTERS.length, "the filters");
			int plain = 0;
			for (int i = 0; i < choice.getItemCount(); i++) {
				choice.setSelectedIndex(i);
				EditorFixture.equal(choice.getSelectedIndex(), i, PCARD.pc.intl.tag() + ": the filter " + PaintFilter.FILTERS[i] + " can be chosen (" + choice.getItemAt(i) + ")");
				int hash = hash(PCARD.pc.floating.image);
				if (i == 0) plain = hash;
				else EditorFixture.check(hash != plain, PCARD.pc.intl.tag() + ": the filter " + PaintFilter.FILTERS[i] + " does nothing");
				made.add(RANDOM.contains(PaintFilter.FILTERS[i]) ? 0 : hash);
			}
			EditorFixture.named(window, AbstractButton.class, "Cancel").doClick();
		});
		EditorFixture.until(() -> EditorFixture.window(PaintFilter.class) == null, "the filter window closes");
		return made;
	}
	static int hash(BufferedImage i) { return java.util.Arrays.hashCode(i.getRGB(0, 0, i.getWidth(), i.getHeight(), null, 0, i.getWidth())); }

	static void blending() throws Exception {
		EditorFixture.edt(() -> {
			PaintBlendDialog.showPaintBlendDialog(PCARD.pc);
			JComboBox<?> mode = EditorFixture.named(PaintBlendDialog.dialog, JComboBox.class, "Mode");
			EditorFixture.equal(mode.getItemCount(), MyPanel.blendMode.AlphaChannel + 1, "the blending modes");
			for (int i = 0; i < mode.getItemCount(); i++) {
				mode.setSelectedIndex(i);
				EditorFixture.equal(PCARD.pc.blendMode, i, PCARD.pc.intl.tag() + ": the blending mode " + mode.getItemAt(i));
			}
			mode.setSelectedIndex(0);
			PaintBlendDialog.dialog.dispose();
			PaintBlendDialog.dialog = null;
		});
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "English");
		List<String> languages = International.availableLanguages();
		EditorFixture.check(languages.size() >= 10, "the languages: " + languages);
		OStack stack = PCARD.pc.stack;
		TreeMap<String, List<String>> english = new TreeMap<>();
		EditorFixture.edt(() -> {
			speak("en");
			field = new OField(IdeTest.card, 5);
			field.name = "Words"; field.left = 200; field.top = 20; field.width = 100; field.height = 60;
			AuthoringUndoTest.add(IdeTest.card, field);
			IdeTest.card.newPanel("P");
			OCard.reloadCurrentCard();
			IdeTest.tool("Button");
			int id = MediaImport.addIcon(ResSession.of(stack).work, "dot", new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), 2000);
			icon = new IconEditor(PCARD.pc, ResSession.of(stack).work, "ICON", id);
			text = new TextEditor(PCARD.pc, field);
			ScriptEditor.openScriptEditor(PCARD.pc, IdeTest.card);
		});
		EditorFixture.until(() -> (script = EditorFixture.window(ScriptEditor.class)) != null, "the script editor");
		EditorFixture.edt(() -> english.putAll(everything()));
		EditorFixture.check(english.get("the card's menus").contains("Edit/Undo") && english.get("the paint menus").size() > 40 && english.get("card info").contains("Marked")
			&& english.get("the script editor's menus").size() > 20 && english.get("the picture editor's menus").contains("Edit/Undo Paint") && english.get("the text editor's menus").contains("Edit/(its own action)"),
			"the commands: " + english);
		for (String language : languages) EditorFixture.edt(() -> {
			speak(language);
			TreeMap<String, List<String>> here = everything();
			for (String what : english.keySet()) {
				List<String> wanted = english.get(what), found = here.get(what);
				List<String> wrong = new ArrayList<>();
				for (int i = 0; i < Math.max(wanted.size(), found.size()); i++) {
					String w = i < wanted.size() ? wanted.get(i) : null, f = i < found.size() ? found.get(i) : null;
					if (!java.util.Objects.equals(w, f)) wrong.add(w + " is " + f);
				}
				EditorFixture.equal(wrong, List.of(), language + ", " + what);
			}
		});

		// the paint tools' pop-ups
		EditorFixture.edt(() -> {
			speak("en");
			script.dispose(); icon.dispose(); text.dispose();
			if (AuthDialog.authDialog != null) { AuthDialog.authDialog.dispose(); AuthDialog.authDialog = null; }
			IdeTest.tool("Pencil");
			PaintTool.owner = PCARD.pc;
			Graphics2D g = PCARD.pc.getSurface().createGraphics();
			g.setPaint(new GradientPaint(0, 0, new Color(200, 60, 40), 48, 32, new Color(40, 90, 210)));
			g.fillRect(0, 0, PCARD.pc.getSurface().getWidth(), PCARD.pc.getSurface().getHeight());
			g.setColor(Color.BLACK); g.drawLine(3, 3, 40, 25); g.fillRect(20, 5, 9, 7);
			g.dispose();
		});
		List<Integer> made = filters();
		blending();
		for (String language : languages) {
			if (language.equals("en")) continue;
			speak(language);
			EditorFixture.equal(filters(), made, language + ": the filters' pictures");
			blending();
		}
		System.out.println("MenuLanguagesTest passed (" + languages.size() + " languages)");
		Runtime.getRuntime().halt(0);
	}
}
