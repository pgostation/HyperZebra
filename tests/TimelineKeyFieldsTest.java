import java.awt.Container;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JSpinner;
import javax.swing.JTextField;

/**
 * The timeline editor's key fields and its keys and buttons that delete, in a window of its own and as a tab of the IDE:
 * what is typed goes to the key it was typed for, also when it is left by a click on another key (that key took the values of
 * the one before), Remove keyframe, Remove motion and Delete work in the IDE's tab (the editor's own window, hidden then, is
 * never the active one), and a letter typed in a field is no command. Needs a display.
 */
public class TimelineKeyFieldsTest {
	static TimelineEditor editor;
	static Container body;
	static JComponent lanes;

	static List<Timeline.Key> keys() throws Exception {
		List<?> motions = EditorFixture.get(EditorFixture.get(editor, "draft"), "motions");
		return List.copyOf(EditorFixture.<List<Timeline.Key>>get(motions.get(0), "keys"));
	}
	static String text() throws Exception {
		StringBuilder s = new StringBuilder();
		for (Timeline.Key k : keys()) s.append(s.length() > 0 ? " " : "").append(k.ms()).append(':').append((int) k.x()).append(',').append((int) k.y()).append(k.curve() == Timeline.Curve.LINEAR ? "" : "~");
		return s.toString();
	}
	static void is(String wanted, String what) throws Exception { EditorFixture.equal(text(), wanted, what); }
	static int rowY(String lane) throws Exception {
		List<?> rows = EditorFixture.get(editor, "rows");
		var ruler = TimelineEditor.class.getDeclaredMethod("rulerH");
		ruler.setAccessible(true);
		int high = EditorFixture.<Integer>get(TimelineEditor.class, "ROW_H");
		for (int i = 0; i < rows.size(); i++) if (rows.get(i).toString().contains(lane)) return (int) ruler.invoke(editor) + i * high + high / 2;
		throw new AssertionError("no row " + lane + ": " + rows);
	}
	/** A click on the first motion's key at that time. */
	static void clickKey(int ms) throws Exception {
		int left = EditorFixture.<Integer>get(TimelineEditor.class, "LABEL_W");
		EditorFixture.click(lanes, left + (int) Math.round(ms * EditorFixture.<Double>get(editor, "pixelsPerMs")), rowY("MOTION"));
	}
	static JTextField x() { return EditorFixture.named(body, JTextField.class, "showKeyX"); }
	static JTextField time() throws Exception {
		JSpinner at = EditorFixture.all(EditorFixture.<Container>get(editor, "details"), JSpinner.class).get(0);
		return ((JSpinner.DefaultEditor) at.getEditor()).getTextField();
	}

	/** The card has one timeline, with this motion. */
	static void card(Timeline.Track motion) {
		IdeTest.card.shows = List.of(new Show.Def("T", false, Show.Start.MANUAL, null, false, -1, null, List.of(),
			List.of(new Show.Motion(0, motion)), List.of(), List.of()));
	}
	static void open() throws Exception {
		Timeline.Track place = new Timeline.Track(Timeline.Target.of(IdeTest.btn), Timeline.Property.POSITION, List.of(
			new Timeline.Key(0, 10, 11, Timeline.Curve.LINEAR), new Timeline.Key(1000, 200, 201, Timeline.Curve.EASE),
			new Timeline.Key(2000, 300, 301, Timeline.Curve.LINEAR), new Timeline.Key(3000, 40, 41, Timeline.Curve.LINEAR)));
		card(place);
		show();
	}
	/** The card's timelines opened for the button. */
	static void show() throws Exception {
		EditorFixture.edt(() -> TimelineEditor.open(PCARD.pc, IdeTest.btn, false));
		EditorFixture.edt(() -> {}); // (in the IDE it becomes a tab on a later turn)
		editor = null;
		for (Window w : Window.getWindows()) if (w instanceof TimelineEditor e && e.isOpen()) editor = e;
		EditorFixture.check(editor != null, "the timeline editor is open");
		body = EditorFixture.get(editor, "body");
		lanes = EditorFixture.get(editor, "lanes");
		EditorFixture.until(() -> lanes.isShowing() && lanes.getWidth() > 0, "the editor is on show");
	}
	static void close() throws Exception { EditorFixture.edt(() -> { editor.dropEdits(); editor.dispose(); EditorFixture.focus(null); }); }

	static void run(String where) throws Exception {
		String start = "0:10,11 1000:200,201~ 2000:300,301 3000:40,41";
		open();
		EditorFixture.edt(() -> {
			EditorFixture.equal(editor.isShowing(), !GIde.enabled, where + "a window of its own, or a tab");
			// looked at only
			clickKey(0); EditorFixture.focus(x()); clickKey(1000); EditorFixture.focus(x()); clickKey(2000);
			is(start, where + "clicking through the keys changes none");
			EditorFixture.check(editor.unapplied() == null, where + "and leaves nothing to apply");
			// typed, then another key is clicked
			clickKey(0); EditorFixture.focus(x()); x().setText("55");
			clickKey(1000);
			is("0:55,11 1000:200,201~ 2000:300,301 3000:40,41", where + "the value typed is the first key's, the key clicked keeps its own");
			EditorFixture.equal(x().getText(), "200", where + "the fields show the key clicked");
			// typed and Return, then another
			EditorFixture.focus(x()); x().setText("77"); x().postActionEvent();
			clickKey(2000);
			is("0:55,11 1000:77,201~ 2000:300,301 3000:40,41", where + "Return, then another key clicked");
			// a time, which the spinner takes only when it is left
			EditorFixture.focus(time()); time().setText("2400");
			clickKey(0);
			is("0:55,11 1000:77,201~ 2400:300,301 3000:40,41", where + "the time typed is the third key's");
			// a time past another key: the order changes, the key stays the one edited
			clickKey(1000); EditorFixture.focus(time()); time().setText("2700"); EditorFixture.key(KeyEvent.VK_ENTER, '\n');
			EditorFixture.focus(x()); x().setText("78"); x().postActionEvent();
			is("0:55,11 2400:300,301 2700:78,201~ 3000:40,41", where + "a key moved past another is still the one edited");
			// the letters that mark the range are letters in a field
			int from = EditorFixture.<Integer>get(editor, "rangeFrom");
			EditorFixture.focus(x()); EditorFixture.key(KeyEvent.VK_B, 'b');
			EditorFixture.equal(EditorFixture.<Integer>get(editor, "rangeFrom"), from, where + "b typed in a field marks no range");
			EditorFixture.key(KeyEvent.VK_BACK_SPACE, '\b');
			EditorFixture.equal(keys().size(), 4, where + "Backspace in a field deletes no key");
			clickKey(2400); EditorFixture.key(KeyEvent.VK_B, 'b');
			EditorFixture.equal(EditorFixture.<Integer>get(editor, "rangeFrom"), 2400, where + "b outside a field marks the range");
			// deleting
			EditorFixture.key(KeyEvent.VK_DELETE, (char) 127);
			is("0:55,11 2700:78,201~ 3000:40,41", where + "Delete deletes the key chosen");
			clickKey(2700); EditorFixture.named(body, JButton.class, "showRemoveKey").doClick();
			is("0:55,11 3000:40,41", where + "Remove keyframe");
			EditorFixture.press(lanes, 60, rowY("MOTION"), 0); EditorFixture.release(lanes, 60, rowY("MOTION"), 0);
			EditorFixture.named(body, JButton.class, "showRemoveMotion").doClick();
			EditorFixture.equal(EditorFixture.<List<?>>get(EditorFixture.get(editor, "draft"), "motions").size(), 0, where + "Remove motion");
		});
		close();
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "English");
		run("own window: ");
		GIde.enabled = true;
		EditorFixture.edt(() -> { IdeTest.tool("Button"); GIde.pickPart(IdeTest.btn); });
		run("IDE tab: ");
		System.out.println("TimelineKeyFieldsTest passed");
		Runtime.getRuntime().halt(0);
	}
}
