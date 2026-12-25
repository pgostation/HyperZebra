import java.awt.image.BufferedImage;
import java.util.Arrays;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * What is a step of Undo, and what an edit does to all it says: the settings of a paint layer (opacity, blending, name, shown,
 * locks), also between two strokes and while a selection is up; the space display of the stack; a sound's pitch, put into the
 * sound by Apply as its volume is; Reverse Selection of a rectangle as of any other shape. Needs a display.
 */
public class EditorUndoTest {
	static PaintLayer layer(int n) { return IdeTest.card.layers.get(n - 1); }
	static String settings(int n) {
		PaintLayer l = layer(n);
		return l.name + " " + l.visible + " " + l.opacity + " " + l.blend + " " + l.alphaLock + " " + l.clipToBelow;
	}
	static void stroke(int x) {
		PaintUndo.snapshot(PCARD.pc);
		PCARD.pc.getSurface().setRGB(x, 5, 0xFFFF0000);
		PaintUndo.flush(PCARD.pc);
	}
	static String strokes() {
		StringBuilder b = new StringBuilder();
		for (int x = 10; x < 14; x++) b.append(layer(1).image.getRGB(x, 5) == 0xFFFF0000 ? '*' : '.');
		return b.toString();
	}
	static boolean undo() { return PaintUndo.undo(PCARD.pc); }
	static boolean redo() { return PaintUndo.redo(PCARD.pc); }

	static void layers() throws Exception {
		EditorFixture.edt(() -> {
			IdeTest.tool("Pencil");
			PaintTool.owner = PCARD.pc;
			PaintLayers.add(PCARD.pc);
			String plain = settings(1);
			stroke(10);
			PaintLayers.setOpacity(PCARD.pc, 40);
			stroke(11);
			PaintLayers.setBlend(PCARD.pc, 1);
			PaintLayers.rename(PCARD.pc, "Sky");
			PaintLayers.setVisible(PCARD.pc, 1, false);
			PaintLayers.setAlphaLock(PCARD.pc, true);
			PaintLayers.setClipToBelow(PCARD.pc, true);
			EditorFixture.equal(settings(1), "Sky false 40 1 true true", "the settings");
			String name = plain.split(" true ")[0];
			String[] back = {"Sky false 40 1 true false", "Sky false 40 1 false false", "Sky true 40 1 false false", name + " true 40 1 false false", name + " true 40 0 false false"};
			for (String s : back) { EditorFixture.check(undo(), "a step"); EditorFixture.equal(settings(1), s, "undone"); }
			EditorFixture.equal(strokes(), "**..", "the strokes are as they were");
			undo();
			EditorFixture.equal(strokes() + " " + settings(1), "*... " + name + " true 40 0 false false", "then the second stroke");
			undo();
			EditorFixture.equal(strokes() + " " + settings(1), "*... " + plain, "then the opacity");
			undo();
			EditorFixture.equal(strokes() + " " + settings(1), ".... " + plain, "then the first stroke");
			for (int i = 0; i < 8; i++) EditorFixture.check(redo(), "done again");
			EditorFixture.equal(strokes() + " " + settings(1), "**.. Sky false 40 1 true true", "all done again");
			IdeTest.card.changed = false;
			undo();
			EditorFixture.check(IdeTest.card.changed, "the card is saved after an Undo");
			for (int i = 0; i < 7; i++) undo();
			EditorFixture.equal(strokes() + " " + settings(1), ".... " + plain, "and all undone again");

			// a script that fades a layer is one step, a setting put back to what it was is none
			PaintLayers.setVisible(PCARD.pc, 1, true);
			for (int i = 90; i >= 10; i -= 10) PaintLayers.setOpacity(PCARD.pc, i);
			undo();
			EditorFixture.equal(settings(1), plain, "a fade by a script is undone at once");
		});
	}

	/** The palette's opacity: a drag of the knob is one step, the next drag another; a layer that is not the current one renamed. */
	static void palette() throws Exception {
		EditorFixture.edt(() -> {
			IdeTest.tool("Pencil");
			PaintTool.owner = PCARD.pc;
			PaintLayers.add(PCARD.pc);
			PaintLayers.add(PCARD.pc);
			GLayerPalette.show(true);
		});
		JSlider opacity = EditorFixture.get(GLayerPalette.get(), "opacity");
		EditorFixture.until(() -> opacity.isShowing() && opacity.isEnabled(), "the palette");
		EditorFixture.edt(() -> {
			for (int[] drag : new int[][]{{90, 70, 50}, {40, 30, 20}}) {
				opacity.setValueIsAdjusting(true);
				for (int v : drag) opacity.setValue(v);
				opacity.setValueIsAdjusting(false);
			}
			EditorFixture.equal(layer(2).opacity, 20, "dragged twice");
			undo();
			EditorFixture.equal(layer(2).opacity + " " + opacity.getValue(), "50 50", "one drag undone, the knob follows");
			undo();
			EditorFixture.equal(layer(2).opacity, 100, "and the other");
			String was = layer(1).name;
			rename(1, "Below");
			EditorFixture.equal(layer(1).name + " " + PCARD.pc.activeLayer(), "Below 2", "a layer below renamed");
			undo();
			EditorFixture.equal(layer(1).name, was, "undone");
			GLayerPalette.show(false);
		});
	}

	/** As a double click on that layer's row does. */
	static void rename(int n, String name) throws Exception {
		var m = PaintLayers.class.getDeclaredMethod("rename", PCARDFrame.class, int.class, String.class);
		m.setAccessible(true);
		m.invoke(null, PCARD.pc, n, name);
	}

	/** A layer's setting changed while a selection is up, before and after it was moved. */
	static void floating() throws Exception {
		EditorFixture.edt(() -> {
			IdeTest.tool("Select");
			PaintTool.owner = PCARD.pc;
			PaintLayers.add(PCARD.pc);
			for (int y = 20; y < 30; y++) for (int x = 20; x < 30; x++) layer(1).image.setRGB(x, y, 0xFF0000FF);
			String before = picture();
			GMenuPaint.doMenu("Select All");
			EditorFixture.check(PCARD.pc.floating != null, "a selection");
			PaintLayers.setOpacity(PCARD.pc, 60);
			PaintTool.commitFloating();
			EditorFixture.equal(picture(), before, "put down where it was");
			for (int i = 0; i < 5 && layer(1).opacity != 100; i++) undo();
			EditorFixture.equal(layer(1).opacity, 100, "the opacity is undone");
			PaintTool.commitFloating();
			EditorFixture.equal(picture(), before, "and the picture is whole");
		});
	}
	static String picture() { BufferedImage b = layer(1).image; return "" + Arrays.hashCode(b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth())); }

	/** Paint > Reverse Selection, of a rectangle. */
	static void reverse() throws Exception {
		EditorFixture.edt(() -> {
			IdeTest.tool("Select");
			PaintTool.owner = PCARD.pc;
			BufferedImage s = PCARD.pc.getSurface();
			for (int y = 0; y < s.getHeight(); y++) for (int x = 0; x < s.getWidth(); x++) s.setRGB(x, y, 0xFF00AA00);
			PaintTool.selectRect(new java.awt.Rectangle(40, 30, 50, 30));
			EditorFixture.check(PCARD.pc.floating.isRectangular(), "a rectangle is selected");
			GMenuPaint.doMenu("Reverse Selection");
			EditorFixture.check(PCARD.pc.floating != null, "something is selected");
			EditorFixture.equal(selected(5, 5) + " " + selected(50, 40) + " " + selected(39, 40) + " " + selected(40, 40), "true false true false", "all but the rectangle");
			GMenuPaint.doMenu("Reverse Selection");
			EditorFixture.equal(selected(5, 5) + " " + selected(50, 40) + " " + selected(39, 40) + " " + selected(40, 40), "false true false true", "and the rectangle again");
			PaintTool.commitFloating();
			EditorFixture.equal(Integer.toHexString(s.getRGB(50, 40)) + " " + Integer.toHexString(s.getRGB(5, 5)), "ff00aa00 ff00aa00", "the picture is as it was");
		});
	}
	static boolean selected(int x, int y) {
		BufferedImage s = PCARD.pc.getSurface();
		return (PCARD.pc.floating.surfaceMask(s.getWidth(), s.getHeight()).getRGB(x, y) >>> 24) != 0;
	}

	/** Stack Info > Space Display…: each change is a step. */
	static void space() throws Exception {
		OStack stack = PCARD.pc.stack;
		SwingUtilities.invokeLater(() -> SpaceStyleDialog.open(PCARD.pc, stack));
		EditorFixture.until(() -> EditorFixture.window(SpaceStyleDialog.class) != null, "the space display");
		EditorFixture.edt(() -> {
			SpaceStyleDialog d = EditorFixture.window(SpaceStyleDialog.class);
			EditorFixture.named(d, JCheckBox.class, "spaceStyle-mixed").doClick();
			EditorFixture.named(d, JComboBox.class, "defaultSpaceStyle").setSelectedIndex(1);
			JTextField volume = EditorFixture.named(d, JTextField.class, "volumeSize");
			volume.setText("2,1,1");
			volume.postActionEvent();
			d.dispose();
		});
		java.util.function.Supplier<String> now = () -> stack.spaceStyles3D + "|" + stack.defaultSpaceStyle3D + "|" + stack.volumeSize3D;
		EditorFixture.edt(() -> {
			EditorFixture.equal(now.get(), "window,mixed|mixed|2,1,1", "the space display");
			for (String s : new String[]{"window,mixed|mixed|", "window,mixed||", "||"}) { EditorFixture.check(EditorFixture.undo(), "a step"); EditorFixture.equal(now.get(), s, "undone"); }
			while (EditorFixture.redo()) { }
			EditorFixture.equal(now.get(), "window,mixed|mixed|2,1,1", "done again");
		});
	}

	/** How often the wave goes up through the middle. */
	static int waves(SoundData s, int from, int to) {
		int n = 0;
		for (int i = Math.max(1, from); i < to; i++) if (s.samples[i - 1] < 0 && s.samples[i] >= 0) n++;
		return n;
	}
	/** The sound editor's Apply: the pitch too, of the whole sound or what is selected of it. */
	static void sound() throws Exception {
		EditorFixture.edt(() -> {
			SoundTypeEditor sounds = new SoundTypeEditor(PCARD.pc, null);
			SoundResourceEditor e = new SoundResourceEditor(sounds, null);
			short[] tone = new short[22050];
			for (int i = 0; i < tone.length; i++) tone[i] = (short) (8000 * Math.sin(i * 2 * Math.PI * 100 / 22050 + 0.1));
			var set = SoundResourceEditor.class.getDeclaredMethod("setSound", SoundData.class);
			set.setAccessible(true);
			set.invoke(e, new SoundData(22050f, 1, tone));
			JSpinner pitch = EditorFixture.get(e, "pitch"), gain = EditorFixture.get(e, "gain");
			var apply = EditorFixture.button(e.getContentPane(), SoundUI.text("Apply"));
			java.util.Deque<?> undo = EditorFixture.get(e, "undo");
			apply.doClick();
			EditorFixture.equal(undo.size(), 0, "as it is: no edit");
			pitch.setValue(12);
			apply.doClick();
			SoundData now = EditorFixture.get(e, "sound");
			double each = waves(now, 0, now.frameCount()) / now.durationSeconds();
			EditorFixture.check(Math.abs(each - 200) < 6, "an octave up: " + each + " waves a second");
			EditorFixture.equal(pitch.getValue(), 0, "Play moves it no further");
			EditorFixture.button(e.getContentPane(), SoundUI.text("Undo")).doClick();
			EditorFixture.check(Arrays.equals(EditorFixture.<SoundData>get(e, "sound").samples, tone), "undone");
			// the selection alone, louder too
			WaveformPanel wave = EditorFixture.get(e, "waveform");
			wave.setSelection(11025, 22050);
			pitch.setValue(12);
			gain.setValue(200);
			apply.doClick();
			SoundData part = EditorFixture.get(e, "sound");
			EditorFixture.check(Arrays.equals(Arrays.copyOf(part.samples, 11025), Arrays.copyOf(tone, 11025)), "what is before the selection is as it was");
			double second = waves(part, 11025, part.frameCount()) / ((part.frameCount() - 11025) / 22050.0);
			int loud = 0;
			for (int i = 11025; i < part.frameCount(); i++) loud = Math.max(loud, part.samples[i]);
			EditorFixture.check(Math.abs(second - 200) < 12 && loud > 14000, "the selection is higher and louder: " + second + ", " + loud);
			EditorFixture.equal(wave.selectionStart() + " " + wave.selectionEnd(), "11025 " + part.frameCount(), "and still selected");
			e.dispose();
			sounds.dispose();
			ResSession.of(PCARD.pc.stack).discard();
		});
	}

	public static void main(String[] args) throws Exception {
		String[] parts = {"layers", "palette", "floating", "reverse", "space", "sound"};
		EditorFixture.start(false, "English");
		for (String p : args.length > 0 ? args : parts) {
			EditorUndoTest.class.getDeclaredMethod(p).invoke(null);
			// each on a card without layers, with nothing to undo
			EditorFixture.edt(() -> {
				PaintUndo.flush(PCARD.pc);
				IdeTest.card.layers.clear();
				PaintLayers.setActive(PCARD.pc, 0);
				IdeTest.card.invalidateComposite();
				EditorFixture.<java.util.Collection<?>>get(PCARD.pc.paintHistory, "past").clear();
				EditorFixture.<java.util.Collection<?>>get(PCARD.pc.paintHistory, "future").clear();
			});
		}
		System.out.println("EditorUndoTest passed");
		Runtime.getRuntime().halt(0);
	}
}
