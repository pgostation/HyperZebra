import java.awt.Container;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * No editor lets go of edits that are not applied without asking: a timeline, a card animation, a shader whose text has an
 * error, a pixel effect, a sound, a picture's name, ID or hot spot. Closing the editor, showing something else in it and
 * closing the stack ask (Apply, Don't Apply, Cancel) and do what is answered; with nothing changed nothing is asked. A
 * shader deleted and a paint layer deleted come back with Undo. Needs a display.
 */
public class UnappliedEditsTest {
	static int asked, answer;
	/** What the user answers from here on. */
	static void answers(int a) { answer = a; asked = 0; }
	static void askedOnce(String what) { EditorFixture.equal(asked, 1, what + ": asked once"); asked = 0; }
	static void notAsked(String what) { EditorFixture.equal(asked, 0, what + ": not asked"); }
	static void closeBox(Window w) { w.dispatchEvent(new WindowEvent(w, WindowEvent.WINDOW_CLOSING)); }
	static List<UnappliedEdits> open() { return UnappliedQuestion.of(PCARD.pc.stack, false); }
	/** The stack closes: may it? */
	static boolean closes() { return UnappliedQuestion.settle(PCARD.pc.stack, false); }

	static <T extends Window> T shown(Class<T> type, Runnable open) throws Exception {
		SwingUtilities.invokeLater(open); // (some are modal)
		EditorFixture.until(() -> EditorFixture.window(type) != null, "the window " + type.getSimpleName());
		return EditorFixture.window(type);
	}

	static void timeline() throws Exception {
		OCard card = IdeTest.card;
		card.shows = List.of(new Show.Def("T", false, Show.Start.MANUAL, null, false, -1, null, List.of(), List.of(), List.of(), List.of()));
		TimelineEditor e = shown(TimelineEditor.class, () -> TimelineEditor.open(PCARD.pc, IdeTest.btn, false));
		var checkpoint = TimelineEditor.class.getDeclaredMethod("checkpoint");
		checkpoint.setAccessible(true);
		Runnable edit = () -> {
			try {
				List<Object> markers = EditorFixture.get(EditorFixture.get(e, "draft"), "markers");
				markers.add(new Timeline.Marker(500 + markers.size(), "m" + markers.size()));
				checkpoint.invoke(e);
			} catch (Exception x) { throw new RuntimeException(x); }
		};
		EditorFixture.edt(() -> {
			answers(UnappliedQuestion.CANCEL);
			EditorFixture.check(open().isEmpty() && closes(), "timeline: nothing to apply");
			notAsked("timeline");
			edit.run();
			EditorFixture.check(open().size() == 1 && open().get(0) == e && e.unapplied().contains("T"), "timeline: its edits are known");
			EditorFixture.check(!closes(), "timeline: Cancel keeps the stack open");
			askedOnce("timeline");
			EditorFixture.check(e.unapplied() != null && card.shows.get(0).markers().isEmpty(), "timeline: and the edits");
			answers(UnappliedQuestion.APPLY);
			EditorFixture.check(closes() && card.shows.get(0).markers().size() == 1 && e.unapplied() == null, "timeline: Apply puts them into the card");
			edit.run();
			answers(UnappliedQuestion.DONT_APPLY);
			EditorFixture.check(closes() && card.shows.get(0).markers().size() == 1 && e.unapplied() == null, "timeline: Don't Apply leaves the card as it is");
			askedOnce("timeline, Don't Apply");
			EditorFixture.check(closes(), "timeline: nor asks again");
			notAsked("timeline, again");
			e.dispose();
		});
	}

	static void animation() throws Exception {
		OCard card = IdeTest.card;
		TimelineDialog d = shown(TimelineDialog.class, () -> TimelineDialog.open(PCARD.pc, IdeTest.btn));
		EditorFixture.edt(() -> {
			JTextField name = EditorFixture.named(d, JTextField.class, "timelineName");
			JButton close = EditorFixture.named(d, JButton.class, "timelineClose"), track = EditorFixture.named(d, JButton.class, "timelineAddTrack"), fresh = EditorFixture.named(d, JButton.class, "timelineNew");
			answers(UnappliedQuestion.CANCEL);
			name.setText("Mine");
			track.doClick();
			close.doClick();
			askedOnce("animation, Close");
			EditorFixture.check(d.isShowing() && name.getText().equals("Mine"), "animation: Cancel keeps it");
			closeBox(d);
			askedOnce("animation, close box");
			fresh.doClick();
			askedOnce("animation, New");
			EditorFixture.equal(name.getText(), "Mine", "animation: New with Cancel");
			EditorFixture.check(!closes() && card.timelines.isEmpty(), "animation: the stack's close asks too");
			answers(UnappliedQuestion.APPLY);
			fresh.doClick();
			askedOnce("animation, New with Apply");
			EditorFixture.check(card.timelines.size() == 1 && card.timelines.get(0).name().equals("Mine") && !name.getText().equals("Mine"), "animation: Apply saves it, New goes on");
			EditorFixture.<JSpinner>get(d, "duration").setValue(1234);
			answers(UnappliedQuestion.DONT_APPLY);
			close.doClick();
			askedOnce("animation, Close with Don't Apply");
			EditorFixture.check(!d.isDisplayable() && card.timelines.size() == 1, "animation: Don't Apply closes it, nothing more is saved");
		});
		TimelineDialog again = shown(TimelineDialog.class, () -> TimelineDialog.open(PCARD.pc, IdeTest.btn));
		EditorFixture.edt(() -> {
			answers(UnappliedQuestion.CANCEL);
			EditorFixture.named(again, JButton.class, "timelineClose").doClick();
			notAsked("animation only looked at");
			EditorFixture.check(!again.isDisplayable(), "animation: closed");
		});
	}

	static void shader() throws Exception {
		OStack stack = PCARD.pc.stack;
		EditorFixture.edt(() -> {
			String one = ShaderEditorWindow.copyOf(stack, Shaders3D.NAMES[0]), two = ShaderEditorWindow.copyOf(stack, Shaders3D.NAMES[0]);
			ShaderEditorWindow.open(stack, one);
			ShaderEditorWindow w = EditorFixture.window(ShaderEditorWindow.class);
			JTextArea text = EditorFixture.get(w, "text");
			JList<String> list = EditorFixture.get(w, "list");
			String good = text.getText(), bad = good + "\nthis is half written (";
			text.setText(bad);
			list.setSelectedValue(two, true);
			EditorFixture.check(!text.getText().contains("half written"), "shader: the other's text");
			list.setSelectedValue(one, true);
			EditorFixture.equal(text.getText(), bad, "shader: a text with an error is there again when its shader is chosen again");
			EditorFixture.check(open().size() == 1 && w.unapplied().contains(one) && !w.unapplied().contains(two), "shader: " + w.unapplied());
			answers(UnappliedQuestion.CANCEL);
			closeBox(w);
			askedOnce("shader, close box");
			EditorFixture.check(w.isDisplayable() && text.getText().equals(bad), "shader: Cancel keeps it");
			// Delete, and Undo brings it back where it was
			list.setSelectedValue(two, true);
			int before = StackShaders3D.of(stack).entries().size(), at = names(stack).indexOf(two);
			String saved = StackShaders3D.of(stack).get(two).text;
			EditorFixture.<JButton>get(w, "delete").doClick();
			EditorFixture.check(StackShaders3D.of(stack).get(two) == null, "shader: deleted");
			EditorFixture.check(EditorFixture.undo(), "shader: Delete is a step of Undo");
			EditorFixture.check(names(stack).size() == before && names(stack).indexOf(two) == at && StackShaders3D.of(stack).get(two).text.equals(saved), "shader: Undo brings it back: " + names(stack));
			EditorFixture.check(EditorFixture.redo() && StackShaders3D.of(stack).get(two) == null, "shader: Redo");
			EditorFixture.undo();
			answers(UnappliedQuestion.DONT_APPLY);
			EditorFixture.check(closes(), "shader: Don't Apply lets the stack close");
			askedOnce("shader, the stack");
			EditorFixture.equal(StackShaders3D.of(stack).get(one).text, good, "shader: the stack has the text that works");
			closeBox(w);
			notAsked("shader, nothing left");
			EditorFixture.check(!w.isDisplayable(), "shader: closed");
		});
	}
	static List<String> names(OStack stack) {
		List<String> list = new ArrayList<>();
		for (StackShaders3D.Entry e : StackShaders3D.of(stack).entries()) list.add(e.name());
		return list;
	}

	static void pixelEffect() throws Exception {
		OStack stack = PCARD.pc.stack;
		PixelEffectDialog d = shown(PixelEffectDialog.class, () -> PixelEffectDialog.open(PCARD.pc, stack));
		EditorFixture.edt(() -> {
			JTextField name = EditorFixture.named(d, JTextField.class, "pixelEffectName");
			JTextArea code = EditorFixture.named(d, JTextArea.class, "pixelEffectScript");
			var apply = EditorFixture.button(d, International.t("Apply"));
			var close = EditorFixture.button(d, International.t("Close"));
			var fresh = EditorFixture.button(d, International.t("New"));
			var library = EditorFixture.named(d, javax.swing.JComboBox.class, "pixelEffectLibrary");
			name.setText("wave"); code.setText("put 0 into r"); apply.doClick();
			fresh.doClick();
			name.setText("blue"); code.setText("put 255 into b"); apply.doClick();
			EditorFixture.equal(stack.pixelEffects.definitions().size(), 2, "pixel effects");
			answers(UnappliedQuestion.CANCEL);
			code.setText("put 128 into b");
			library.setSelectedItem(stack.pixelEffects.find("wave", false));
			askedOnce("pixel effect, another chosen");
			EditorFixture.check(name.getText().equals("blue") && code.getText().equals("put 128 into b") && library.getSelectedItem() == stack.pixelEffects.find("blue", false), "pixel effect: Cancel keeps it");
			close.doClick();
			askedOnce("pixel effect, Close");
			closeBox(d);
			askedOnce("pixel effect, close box");
			EditorFixture.check(d.isShowing(), "pixel effect: Cancel keeps the window");
			answers(UnappliedQuestion.APPLY);
			library.setSelectedItem(stack.pixelEffects.find("wave", false));
			askedOnce("pixel effect, Apply");
			EditorFixture.equal(stack.pixelEffects.find("blue", false).source(), "put 128 into b", "pixel effect: Apply saves it");
			EditorFixture.equal(name.getText() + ": " + code.getText(), "wave: put 0 into r", "pixel effect: then the one chosen is shown");
			code.setText("put 1 into r");
			answers(UnappliedQuestion.DONT_APPLY);
			close.doClick();
			askedOnce("pixel effect, Don't Apply");
			EditorFixture.check(!d.isDisplayable() && stack.pixelEffects.find("wave", false).source().equals("put 0 into r"), "pixel effect: Don't Apply closes it");
		});
	}

	static void sound() throws Exception {
		EditorFixture.edt(() -> {
			ResSession session = ResSession.of(PCARD.pc.stack);
			SoundTypeEditor sounds = new SoundTypeEditor(PCARD.pc, null);
			var insert = SoundResourceEditor.class.getDeclaredMethod("insertSilence");
			insert.setAccessible(true);
			SoundResourceEditor e = new SoundResourceEditor(sounds, null);
			answers(UnappliedQuestion.CANCEL);
			EditorFixture.check(e.unapplied() == null, "sound: nothing to apply");
			insert.invoke(e);
			EditorFixture.check(e.unapplied() != null && open().contains(e) && session.hasUnsaved(), "sound: its edit is known");
			closeBox(e);
			askedOnce("sound, close box");
			EditorFixture.check(e.isDisplayable() && e.unapplied() != null, "sound: Cancel keeps it");
			answers(UnappliedQuestion.APPLY);
			int before = count(session, "SND");
			EditorFixture.check(e.applyEdits() && e.unapplied() == null && count(session, "SND") == before + 1, "sound: applied");
			insert.invoke(e);
			answers(UnappliedQuestion.DONT_APPLY);
			EditorFixture.check(UnappliedQuestion.settle(List.of(e), session, PCARD.pc) && e.unapplied() == null, "sound: Don't Apply gives it up");
			e.dispose();
			sounds.dispose();
		});
	}
	static int count(ResSession session, String type) {
		int n = 0;
		for (Rsrc.rsrcClass r : session.work.rsrcIdMap.values()) if (type.equals(r.type)) n++;
		return n;
	}

	static void picture() throws Exception {
		EditorFixture.edt(() -> {
			ResSession session = ResSession.of(PCARD.pc.stack);
			int id = MediaImport.addCursor(session.work, "arrow", new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), 1, 1, 2100);
			IconEditor e = new IconEditor(PCARD.pc, session.work, "crsr", id);
			EditorFixture.check(!e.hasDraft(), "picture: nothing changed");
			for (JTextField f : new JTextField[]{e.namefld, e.idfld, e.hotXfld, e.hotYfld}) {
				String was = f.getText();
				f.setText(f == e.namefld ? "pointer" : f == e.idfld ? "2101" : "3");
				EditorFixture.check(e.hasDraft() && open().contains(e), "picture: a changed name, ID or hot spot is an edit (" + was + ")");
				f.setText(was);
				EditorFixture.check(!e.hasDraft(), "picture: typed back");
			}
			e.namefld.setText("pointer");
			answers(UnappliedQuestion.APPLY);
			EditorFixture.check(UnappliedQuestion.settle(List.of(e), session, PCARD.pc) && !e.hasDraft(), "picture: applied");
			EditorFixture.equal(session.work.getResource1(id, "crsr").name, "pointer", "picture: its new name");
			e.dispose();
		});
	}

	/** The IDE's one question lists them and its answers reach them. */
	static void ide() throws Exception {
		GIde.enabled = true;
		EditorFixture.edt(() -> { IdeTest.tool("Button"); GIde.pickPart(IdeTest.btn); });
		TimelineEditor[] found = {null};
		EditorFixture.edt(() -> TimelineEditor.open(PCARD.pc, IdeTest.btn, false));
		EditorFixture.until(() -> {
			for (Window w : Window.getWindows()) if (w instanceof TimelineEditor e && e.isOpen() && GIde.isHosted(e)) found[0] = e;
			return found[0] != null;
		}, "the timeline is a tab");
		EditorFixture.edt(() -> {
			TimelineEditor e = found[0];
			ResSession.of(PCARD.pc.stack).save();
			List<Object> markers = EditorFixture.get(EditorFixture.get(e, "draft"), "markers");
			int had = IdeTest.card.shows.get(0).markers().size();
			markers.add(new Timeline.Marker(900, "late"));
			int[] times = {0};
			EditorFixture.check(GIde.unsavedItems().contains(e.unapplied()), "IDE: the close question lists the timeline: " + GIde.unsavedItems());
			GIde.closeAnswerForTest = () -> { times[0]++; return 2; };
			EditorFixture.check(!GIde.confirmStackClose() && times[0] == 1 && e.unapplied() != null, "IDE: Cancel keeps it");
			GIde.closeAnswerForTest = () -> { times[0]++; return 1; };
			answers(UnappliedQuestion.CANCEL);
			EditorFixture.check(GIde.confirmStackClose() && times[0] == 2 && IdeTest.card.shows.get(0).markers().size() == had, "IDE: Don't Save gives it up");
			EditorFixture.check(closes(), "IDE: and the stack closes");
			notAsked("IDE, a second time");
			GIde.closeAnswerForTest = null;
			e.dispose();
		});
	}

	static void layers() throws Exception {
		EditorFixture.edt(() -> {
			OCard card = IdeTest.card;
			IdeTest.tool("Pencil");
			PaintTool.owner = PCARD.pc;
			PaintLayers.add(PCARD.pc); PaintLayers.add(PCARD.pc);
			EditorFixture.equal(card.layers.size(), 2, "layers");
			GMenuPaint.setUndo();
			fill(5, 0xFFFF0000);
			GMenuPaint.setUndo();
			PaintLayer top = card.layers.get(1), below = card.layers.get(0);
			PaintLayers.setOpacity(PCARD.pc, 40);
			PaintLayers.delete(PCARD.pc);
			EditorFixture.check(card.layers.size() == 1 && card.layers.get(0) == below, "the layer drawn on is deleted");
			EditorFixture.check(PaintUndo.undo(PCARD.pc) && card.layers.size() == 2 && card.layers.get(1) == top && PCARD.pc.activeLayer() == 2, "Undo brings the layer back, at its place and drawn on");
			EditorFixture.check(top.image.getRGB(7, 7) == 0xFFFF0000 && top.opacity == 40, "with its picture and opacity");
			EditorFixture.check(PaintUndo.undo(PCARD.pc) && top.opacity == 100 && top.image.getRGB(7, 7) == 0xFFFF0000, "then the opacity is undone");
			EditorFixture.check(PaintUndo.undo(PCARD.pc) && (top.image.getRGB(7, 7) >>> 24) == 0, "and what was drawn before is undone after it");
			EditorFixture.check(PaintUndo.redo(PCARD.pc) && top.image.getRGB(7, 7) == 0xFFFF0000 && PaintUndo.redo(PCARD.pc) && top.opacity == 40
				&& PaintUndo.redo(PCARD.pc) && card.layers.size() == 1, "Redo draws, changes the opacity and deletes again");
			PaintUndo.undo(PCARD.pc);
			// Merge Down and Flatten
			PaintLayers.setOpacity(PCARD.pc, 100);
			PaintLayers.mergeDown(PCARD.pc);
			EditorFixture.check(card.layers.size() == 1 && below.image.getRGB(7, 7) == 0xFFFF0000, "merged down");
			EditorFixture.check(PaintUndo.undo(PCARD.pc) && card.layers.size() == 2 && (below.image.getRGB(7, 7) >>> 24) == 0, "Undo of Merge Down");
			PaintLayers.flattenAll(PCARD.pc);
			EditorFixture.check(card.layers.isEmpty() && PCARD.pc.mainImg.getRGB(7, 7) == 0xFFFF0000, "flattened");
			EditorFixture.check(PaintUndo.undo(PCARD.pc) && card.layers.size() == 2 && PCARD.pc.mainImg.getRGB(7, 7) != 0xFFFF0000, "Undo of Flatten");
			// a layer that came back is saved again
			PaintTool.saveCdPictures();
			EditorFixture.check(new File(PCARD.pc.stack.file.getParentFile(), "BMAP_" + card.id + "_L2.png").isFile(), "the layer's file is written");
		});
	}
	static void fill(int at, int colour) {
		BufferedImage i = PCARD.pc.getSurface();
		for (int y = at; y < at + 20; y++) for (int x = at; x < at + 20; x++) i.setRGB(x, y, colour);
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "English");
		UnappliedQuestion.answerForTest = () -> { asked++; return answer; };
		timeline();
		animation();
		shader();
		pixelEffect();
		sound();
		picture();
		ide();
		layers();
		System.out.println("UnappliedEditsTest passed");
		Runtime.getRuntime().halt(0);
	}
}
