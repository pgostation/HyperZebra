import java.awt.Color;
import java.awt.event.InputEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * An Option-drag's copy of a button or field has everything the part is saved with - its look, effects, behavior, custom
 * properties, panel … (PartCopy; a hand-written list lost what parts learned since) - and is a part of its own. Option-click
 * where there is no part makes none (it added a nameless one and threw). Needs a display.
 */
public class PartCopyTest {
	/** The part's XML without what a copy may have of its own: the id. */
	static String saved(OObject part) throws Exception { return EditorFixture.xml(part).replaceFirst("<id>\\d+</id>", "<id/>"); }
	static OObject copy(OObject part) throws Exception { return part instanceof OButton b ? PartCopy.button(b, IdeTest.card) : PartCopy.field((OField) part, IdeTest.card); }
	static OObject make(boolean button) {
		OObject part = button ? new OButton(IdeTest.card, IdeTest.card.newPartId()) : new OField(IdeTest.card, IdeTest.card.newPartId());
		part.name = button ? "B" : "F";
		part.left = 30; part.top = 40; part.width = 90; part.height = 50;
		if (part.scriptList == null) part.scriptList = new ArrayList<>();
		return part;
	}

	/** Not the part's own settings: who it is, where it hangs, what it is while it runs. */
	static final Set<String> NOT_SETTINGS = Set.of("id", "panelId", "behaviorId", "objectType", "spawned", "wrapFlag", "queuedEdt", "sbAdjusting", "check_hilite", "selectedLine");
	/** Each simple setting on its own, given another value than it has: the copy is saved as the part is. */
	static int eachSetting(boolean button) throws Exception {
		int seen = 0;
		Set<String> lost = new TreeSet<>();
		for (Class<?> c = button ? OButton.class : OField.class; c != Object.class; c = c.getSuperclass()) for (Field f : c.getDeclaredFields()) {
			if (Modifier.isStatic(f.getModifiers()) || Modifier.isTransient(f.getModifiers()) || Modifier.isFinal(f.getModifiers()) || NOT_SETTINGS.contains(f.getName())) continue;
			f.setAccessible(true);
			OObject part = make(button);
			if (f.getName().equals("hilite") && part instanceof OButton b) b.autoHilite = false; // (one that hilites itself is not copied hilited)
			String plain = saved(part);
			Object was = f.get(part);
			if (f.getType() == boolean.class || f.getType() == Boolean.class) f.set(part, was == null || !(Boolean) was);
			else if (f.getType() == int.class) f.set(part, (Integer) was + (f.getName().equals("style") || f.getName().equals("textAlign") ? 1 : 3));
			else if (f.getType() == double.class) f.set(part, (Double) was + 1.5);
			else if (f.getType() == float.class) f.set(part, (Float) was + 1.5f);
			else if (f.getType() == String.class) f.set(part, f.getName().equals("columnWidths") ? "40,60" : f.getName().startsWith("reveal") ? "x=0.4" : "Some " + f.getName());
			else if (f.getType() == Color.class) f.set(part, new Color(10, 120, 200));
			else continue;
			String wanted;
			try { wanted = saved(part); } catch (RuntimeException e) { continue; } // (no such value)
			if (wanted.equals(plain)) continue; // (not saved)
			seen++;
			if (!saved(copy(part)).equals(wanted)) lost.add(f.getName());
		}
		EditorFixture.equal(lost, new TreeSet<String>(), "settings the copy of a " + (button ? "button" : "field") + " lost");
		return seen;
	}

	/** A part with something of everything that is more than a value. */
	static OObject rich(boolean button) throws Exception {
		OObject part = make(button);
		part.effects = VisualEffects.parse("blur 1.5", 80);
		OBehavior shared = OBehavior.create(PCARD.pc.stack, button ? "Shared B" : "Shared F", "on mouseUp\nend mouseUp");
		part.behaviorId = shared.id;
		part.setUserProp("uLevel", "3");
		part.setUserProp("uNote", "a <b> & c");
		part.scriptList = new ArrayList<>(List.of("on mouseEnter", "  beep", "end mouseEnter"));
		part.obstacle = true;
		States.set(part, "states", "idle\nwalk");
		States.set(part, "state", "walk");
		Part3DPlace.setProperty(part, "space3d", "world");
		Part3DPlace.setProperty(part, "position3d", "1,2,-3");
		if (part instanceof OButton b) { b.setText("one\ntwo"); b.textFont = "Courier New"; b.style = 5; b.icon = 1003; b.hiliteColor = Color.ORANGE; b.label = "Label"; }
		else if (part instanceof OField f) {
			f.setText("one\ntwo three"); f.textFont = "Courier New"; f.style = 5; f.scroll = 7; f.tableStyle = true; f.columnWidths = "40,60"; f.columnNames = "A,B";
			f.styleList = new ArrayList<>(List.of(new styleClass(0, 1), new styleClass(4, 2)));
			f.setTextOutline(2, Color.RED);
		}
		OPanel panel = IdeTest.card.panelList.get(0);
		part.panelId = panel.id;
		return part;
	}
	static void everything(boolean button) throws Exception {
		OObject part = rich(button), twin = copy(part);
		String what = button ? "button: " : "field: ";
		String wanted = saved(part);
		EditorFixture.equal(saved(twin), wanted, what + "the copy is saved as the part is");
		EditorFixture.check(wanted.contains("blur 1.5") && wanted.contains("ulevel") && wanted.contains("walk"), what + "the check has something to see: " + wanted);
		EditorFixture.check(twin.id != part.id && IdeTest.card.partsList.contains(twin), what + "a part of its own on the card");
		EditorFixture.equal(twin.getText(), part.getText(), what + "its text");
		EditorFixture.equal(twin.scriptList, part.scriptList, what + "its script");
		EditorFixture.equal(twin.behaviorId, part.behaviorId, what + "its behavior");
		EditorFixture.equal(twin.panelId, part.panelId, what + "its panel");
		if (part instanceof OField f) {
			OField t = (OField) twin;
			EditorFixture.check(t.textFont.equals(f.textFont) && t.scroll == f.scroll && t.styleList.size() == 2 && t.styleList.get(1).styleId == 2, what + "font, scroll and style runs");
			t.styleList.get(1).styleId = 9;
			EditorFixture.equal(f.styleList.get(1).styleId, 2, what + "the copy's style runs are its own");
		} else EditorFixture.equal(((OButton) twin).textFont, ((OButton) part).textFont, what + "its font");
		if (part instanceof OButton b) {
			b.style = 8; b.selectedLine = 2;
			EditorFixture.equal(((OButton) copy(b)).selectedLine, 2, what + "a pop-up's line chosen");
			b.style = 5;
		}
		twin.scriptList.add("-- mine");
		twin.setUserProp("uLevel", "4");
		twin.place3d.position[0] = 9;
		EditorFixture.equal(saved(part), wanted, what + "a change of the copy is not the part's");
		EditorFixture.equal(part.scriptList.size(), 3, what + "nor its script");
		OObject behind = part instanceof OButton b ? PartCopy.button(b, IdeTest.card.bg) : PartCopy.field((OField) part, IdeTest.card.bg);
		EditorFixture.check(behind.panelId == 0 && IdeTest.card.bg.partsList.contains(behind), what + "a copy on the background is in no panel of the card");
	}

	static int parts() { return IdeTest.card.partsList.size() + IdeTest.card.btnList.size() + IdeTest.card.fldList.size(); }
	/** Option-click with the button or field tool, on the card and on a part. */
	static void clicks(boolean button) throws Exception {
		OObject part = button ? IdeTest.btn : make(false);
		String what = button ? "button tool: " : "field tool: ";
		EditorFixture.edt(() -> {
			if (!button) AuthoringUndoTest.add(IdeTest.card, part);
			part.effects = VisualEffects.parse("blur 1.5", 80);
			part.setUserProp("uLevel", "3");
			part.setVisible(true);
			OCard.reloadCurrentCard();
			IdeTest.tool(button ? "Button" : "Field");
		});
		EditorFixture.edt(() -> {
			int before = parts();
			// (the listener itself: an exception in it is the test's)
			java.awt.Component card = PCARD.pc.mainPane;
			java.awt.event.MouseEvent press = new java.awt.event.MouseEvent(card, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
				InputEvent.BUTTON1_DOWN_MASK | InputEvent.ALT_DOWN_MASK, 350, 250, 1, false, java.awt.event.MouseEvent.BUTTON1);
			if (button) ButtonGUI.gui.mousePressed(press); else FieldGUI.gui.mousePressed(press);
			EditorFixture.equal(parts(), before, what + "Option-press where there is no part makes none");
			java.awt.event.MouseEvent release = new java.awt.event.MouseEvent(card, java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(),
				InputEvent.ALT_DOWN_MASK, 350, 250, 1, false, java.awt.event.MouseEvent.BUTTON1);
			if (button) ButtonGUI.gui.mouseReleased(release); else FieldGUI.gui.mouseReleased(release);
			EditorFixture.equal(parts(), before, what + "nor does letting go");
		});
		EditorFixture.edt(() -> {
			int before = parts();
			java.awt.Component view = part instanceof OButton b ? b.getComponent() : ((OField) part).getComponent();
			EditorFixture.press(view, 5, 5, InputEvent.ALT_DOWN_MASK);
			EditorFixture.equal(parts(), before + 2, what + "Option-press on a part makes its copy");
			OObject twin = button ? ButtonGUI.gui.tgtOBtn : FieldGUI.gui.tgtOFld;
			EditorFixture.check(twin != part && twin.id != part.id, what + "the copy is the part dragged");
			// (it is where the pointer has it)
			String rect = "<rect>[\\s\\S]*?</rect>";
			EditorFixture.equal(saved(twin).replaceFirst(rect, ""), saved(part).replaceFirst(rect, ""), what + "the copy is as the part");
			EditorFixture.release(view, 5, 5, InputEvent.ALT_DOWN_MASK);
		});
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "English");
		int[] seen = new int[2];
		EditorFixture.edt(() -> {
			IdeTest.card.newPanel("P");
			seen[0] = eachSetting(true);
			seen[1] = eachSetting(false);
			everything(true);
			everything(false);
			// what was made for these checks goes
			IdeTest.card.partsList.removeIf(p -> p != IdeTest.btn && p != IdeTest.hidden);
			IdeTest.card.btnList.removeIf(p -> p != IdeTest.btn && p != IdeTest.hidden);
			IdeTest.card.fldList.clear();
		});
		EditorFixture.check(seen[0] >= 20 && seen[1] >= 25, "settings compared: " + seen[0] + ", " + seen[1]);
		clicks(true);
		clicks(false);
		System.out.println("PartCopyTest passed (" + seen[0] + " settings of a button, " + seen[1] + " of a field)");
		Runtime.getRuntime().halt(0);
	}
}
