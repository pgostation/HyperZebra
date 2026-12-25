import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * Card, Background and Stack Info: a name, a check box or the stack's size changed there is in the saved stack even when nothing
 * else was changed, and is a step of Undo (they changed the object without marking it, so the save left them out). Needs a
 * display.
 */
public class InfoWindowSaveTest {
	static OStack stack;
	static XMLwrite writer;
	/** The files of the stack after a save that writes only what is marked as changed. */
	static String saved() throws Exception {
		EditorFixture.check(writer.saveIfNeeded(), "the stack is saved");
		StringBuilder text = new StringBuilder();
		try (Stream<Path> files = Files.walk(stack.file.toPath().getParent())) {
			for (Path f : (Iterable<Path>) files::iterator) if (f.toString().endsWith(".xml")) text.append(Files.readString(f)).append('\n');
		}
		return text.toString();
	}
	static void clean(String what) throws Exception {
		saved();
		EditorFixture.check(!StackXml.needsSave(stack), "nothing to save before " + what);
	}

	static void name(String kind, OObject object) throws Exception {
		String before = object.name;
		clean(kind + " name");
		EditorFixture.edt(() -> {
			AuthDialog.openAuthDialog(PCARD.pc, kind, object);
			JTextField name = EditorFixture.named(AuthDialog.body, JTextField.class, "name");
			EditorFixture.focus(name);
			name.setText("Renamed " + kind);
		});
		EditorFixture.check(StackXml.needsSave(stack), kind + ": a new name has to be saved");
		EditorFixture.check(saved().contains("Renamed " + kind), kind + ": the new name is in the saved stack");
		EditorFixture.edt(() -> {
			EditorFixture.focus(null);
			for (int i = 0; i < 3 && !object.name.equals(before); i++) EditorFixture.check(EditorFixture.undo(), kind + ": Undo has the name");
			EditorFixture.equal(object.name, before, kind + ": Undo takes the name back");
			while (!object.name.equals("Renamed " + kind)) EditorFixture.check(EditorFixture.redo(), kind + ": Redo has the name");
		});
	}
	static void box(String kind, OObject object, String label, Supplier<Boolean> value) throws Exception {
		boolean before = value.get();
		clean(kind + " " + label);
		EditorFixture.edt(() -> {
			AuthDialog.openAuthDialog(PCARD.pc, kind, object);
			((JCheckBox) EditorFixture.button(AuthDialog.body, PCARD.pc.intl.getDialogText(label))).doClick();
		});
		EditorFixture.equal(value.get(), !before, kind + ": " + label);
		String text = saved();
		EditorFixture.edt(() -> EditorFixture.check(EditorFixture.undo(), kind + ": " + label + " is a step of Undo"));
		EditorFixture.equal(value.get(), before, kind + ": Undo of " + label);
		EditorFixture.check(!saved().equals(text), kind + ": " + label + " was in the saved stack, and its Undo is");
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "English");
		stack = PCARD.pc.stack;
		OCard card = IdeTest.card;
		if (stack.scriptList == null) stack.scriptList = new java.util.ArrayList<>();
		writer = new XMLwrite(stack);
		EditorFixture.edt(() -> stack.changed = true);
		EditorFixture.check(writer.saveStackNow(true), "the stack is written");
		EditorFixture.edt(() -> StackXml.clearChanges(stack));
		EditorFixture.edt(() -> IdeTest.tool("Button"));

		name("card", card);
		name("background", card.bg);
		// (the stack's name is its file's: StackNameTest)
		box("card", card, "Show picture", () -> card.showPict);
		box("card", card, "Marked", () -> card.marked);
		box("card", card, "Don't search", () -> card.dontSearch);
		box("card", card, "Can't delete", () -> card.cantDelete);
		box("background", card.bg, "Show picture", () -> card.bg.showPict);
		box("background", card.bg, "Don't search", () -> card.bg.dontSearch);
		box("background", card.bg, "Can't delete", () -> card.bg.cantDelete);

		// Stack Info ▸ Size…
		clean("the size");
		EditorFixture.edt(() -> AuthDialog.openAuthDialog(PCARD.pc, "stack", stack));
		SwingUtilities.invokeLater(() -> EditorFixture.button(AuthDialog.body, PCARD.pc.intl.getDialogText("Size…")).doClick());
		EditorFixture.until(() -> EditorFixture.window(AuthDialog.SizeDialog.class) != null, "the size window");
		EditorFixture.edt(() -> {
			JDialog size = EditorFixture.window(AuthDialog.SizeDialog.class);
			EditorFixture.<JTextField>get(size, "widthField").setText("432");
			EditorFixture.<JTextField>get(size, "heightField").setText("321");
			EditorFixture.button(size, "OK").doClick();
		});
		EditorFixture.until(() -> stack.width == 432 && stack.height == 321, "the new size");
		String text = saved();
		EditorFixture.check(text.contains("432") && text.contains("321"), "the size is in the saved stack");
		EditorFixture.edt(() -> EditorFixture.check(EditorFixture.undo(), "the size is a step of Undo"));
		EditorFixture.equal(stack.width + "x" + stack.height, "400x280", "Undo of the size");
		System.out.println("InfoWindowSaveTest passed");
		Runtime.getRuntime().halt(0);
	}
}
