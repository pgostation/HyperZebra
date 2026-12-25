import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JList;
import javax.swing.JTextField;

/**
 * Undo of the Sprites window: a new sprite, one deleted, its name, each value of the form, its state, a template made of it -
 * every change is one step that takes the sprites back as they are saved, Redo makes it again, and the sprites a running card
 * spawned are left alone. Needs a display.
 */
public class SpriteUndoTest {
	static OCard card;
	/** The card's sprites as they are saved. */
	static String saved() throws Exception {
		StringWriter text = new StringWriter();
		XmlOut out = Platform.get().xmlOut(text);
		out.writeStartElement("x");
		for (OSprite s : card.sprites) if (!s.spawned) s.writeXML(out);
		out.writeEndElement();
		out.close();
		return text.toString();
	}
	static void call(String button) throws Exception {
		var m = SpriteWindow.class.getDeclaredMethod(button);
		m.setAccessible(true);
		m.invoke(null);
	}
	interface Edit { void make() throws Exception; }
	/** One edit: one step of Undo that gives back what was, and Redo what it made; the window's list goes along. */
	static void step(String what, Edit edit) throws Exception {
		String before = saved();
		int behaviors = card.stack.behaviors.size();
		StackXml.clearChanges(card.stack);
		edit.make();
		EditorFixture.focus(null);
		String after = saved();
		EditorFixture.check(!after.equals(before), what + " changes the sprites");
		EditorFixture.check(EditorFixture.undo(), what + " is a step");
		EditorFixture.equal(saved(), before, "Undo of " + what);
		EditorFixture.equal(card.stack.behaviors.size(), behaviors, "Undo of " + what + ": the templates");
		EditorFixture.check(card.changed, "Undo of " + what + " has to be saved");
		list(what + " undone");
		EditorFixture.check(EditorFixture.redo(), what + " can be made again");
		EditorFixture.equal(saved(), after, "Redo of " + what);
		list(what + " redone");
	}
	static void list(String when) throws Exception {
		JList<?> list = EditorFixture.get(SpriteWindow.class, "spriteList");
		List<Object> rows = new ArrayList<>();
		for (int i = 0; i < list.getModel().getSize(); i++) rows.add(list.getModel().getElementAt(i));
		EditorFixture.check(rows.size() == card.sprites.size() && rows.containsAll(card.sprites), "the window lists the card's sprites: " + when);
	}
	static void type(String property, String value) throws Exception {
		JTextField f = SpriteFieldsTest.field(property);
		EditorFixture.focus(f);
		f.setText(value);
	}

	static void run() throws Exception {
		EditorFixture.edt(() -> {
			IdeTest.tool("Button");
			SpriteWindow.openWindow(PCARD.pc);
			step("a new sprite", () -> call("newSprite"));
			step("another", () -> call("newSprite"));
			OSprite first = card.sprites.get(0);
			SpriteWindow.select(first);
			step("the name", () -> type("name", "Hero"));
			String[][] values = {{"loc", "33,44"}, {"width", "50"}, {"height", "60"}, {"scale", "2"}, {"rotation", "30"}, {"opacity", "40"}, {"depth", "3"}, {"fill", "255,0,0"},
				{"velocity", "5,6"}, {"group", "a,b"}, {"hitBox", "-5,-5,5,5"}, {"state", "walk"}};
			int tried = 0;
			String[][] fields = EditorFixture.get(SpriteWindow.class, "FIELDS");
			for (String[] v : values) for (String[] field : fields) if (field[0].equalsIgnoreCase(v[0])) {
				SpriteWindow.select(first);
				step(v[0], () -> type(field[0], v[1]));
				tried++;
			}
			EditorFixture.check(tried >= 6, "the values of the form were tried: " + tried);
			// one the form does not show, by a script's words
			step("a tint, key colours and a custom property", () -> {
				AuthoringUndo.Snapshot before = AuthoringUndo.capture();
				first.setProperty("tint", "0,255,0");
				first.setProperty("keycolor", "255,0,255");
				first.setUserProp("score", "7");
				first.changed();
				AuthoringUndo.commit(before);
			});

			// a sprite the running card spawned: no edit of the author's
			OSprite spawned = new OSprite(card, 40001);
			spawned.spawned = true;
			spawned.name = "Shot";
			card.sprites.add(spawned);
			SpriteWindow.refresh();
			SpriteWindow.select(first);
			step("a sprite deleted", () -> call("deleteSprite"));
			EditorFixture.check(!card.sprites.contains(first) && card.sprites.contains(spawned), "the spawned one stays");
			EditorFixture.check(EditorFixture.undo(), "the deletion again");
			EditorFixture.equal(card.sprites.get(0), first, "the sprite is at its place, under the others");
			EditorFixture.check(card.sprites.contains(spawned) && card.sprites.size() == 3, "and the spawned one is there once");

			step("a template", () -> {
				AuthoringUndo.Snapshot before = AuthoringUndo.capture();
				SpriteLayer.makeTemplate("Hero kind", first);
				AuthoringUndo.commit(before);
				SpriteWindow.refresh();
			});
			// all the way back
			while (EditorFixture.undo()) { }
			EditorFixture.equal(card.sprites, List.of(spawned), "all steps taken back: only the spawned one is left");
		});
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "English");
		card = IdeTest.card;
		run();
		System.out.println("SpriteUndoTest passed");
		Runtime.getRuntime().halt(0);
	}
}
