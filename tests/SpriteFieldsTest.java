import java.util.Locale;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.JTextField;

/**
 * The Sprites window's fields: what is typed belongs to the sprite it was typed for, also when it is left by a click on
 * another one in the list (the sprite clicked took the name or the value). Needs a display.
 */
public class SpriteFieldsTest {
	static JTextField field(String property) throws Exception {
		String[][] fields = EditorFixture.get(SpriteWindow.class, "FIELDS");
		JTextField[] inputs = EditorFixture.get(SpriteWindow.class, "inputs");
		for (int i = 0; i < fields.length; i++) if (fields[i][0].equals(property)) return inputs[i];
		throw new AssertionError("no field " + property);
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "English");
		EditorFixture.edt(() -> {
			OSprite one = SpriteLayer.create(IdeTest.card, "One"), two = SpriteLayer.create(IdeTest.card, "Two");
			one.setProperty("rotation", "10");
			two.setProperty("rotation", "20");
			SpriteWindow.openWindow(PCARD.pc);
			SpriteWindow.select(one);
			JList<?> list = EditorFixture.get(SpriteWindow.class, "spriteList");
			int first = ((DefaultListModel<?>) list.getModel()).indexOf(one), second = ((DefaultListModel<?>) list.getModel()).indexOf(two);

			EditorFixture.focus(field("name")); field("name").setText("Hero");
			EditorFixture.clickRow(list, second);
			EditorFixture.equal(one.name + ", " + two.name, "Hero, Two", "the name typed is the first sprite's");
			EditorFixture.equal(field("name").getText(), "Two", "the form shows the sprite clicked");
			EditorFixture.equal(list.getSelectedValue(), two, "and the list has it chosen");

			SpriteWindow.select(two);
			EditorFixture.focus(field("rotation")); field("rotation").setText("45");
			EditorFixture.clickRow(list, first);
			EditorFixture.equal(one.property("rotation") + ", " + two.property("rotation"), "10, 45", "the turn typed is the second sprite's");

			// looked at only
			for (String p : new String[]{"name", "loc", "width", "scale", "fill"}) {
				String before = one.name + one.property("loc") + one.property(p.toLowerCase(Locale.ROOT)) + two.name + two.property("loc") + two.property(p.toLowerCase(Locale.ROOT));
				EditorFixture.clickRow(list, first); EditorFixture.focus(field(p));
				EditorFixture.clickRow(list, second); EditorFixture.focus(field(p));
				EditorFixture.clickRow(list, first);
				EditorFixture.equal(one.name + one.property("loc") + one.property(p.toLowerCase(Locale.ROOT)) + two.name + two.property("loc") + two.property(p.toLowerCase(Locale.ROOT)),
					before, "a field only looked at changes nothing: " + p);
			}
		});
		System.out.println("SpriteFieldsTest passed");
		Runtime.getRuntime().halt(0);
	}
}
