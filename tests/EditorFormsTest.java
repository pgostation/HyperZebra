import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.FocusEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;

/**
 * The forms beside a list (tiles, input actions, pixel effects, particles, a timeline's path): what is typed belongs to the
 * thing it was typed for, a name that is taken is refused and not given twice, and a window opened shows what is set now. Needs
 * a display.
 */
public class EditorFormsTest {
	static OStack stack;
	static OCard card;
	static String told(Class<?> window) throws Exception { return EditorFixture.<JLabel>get(window, "problem").getText().trim(); }
	static void enter(JTextField f, String text) { EditorFixture.focus(f); f.setText(text); f.postActionEvent(); }

	static void tiles() throws Exception {
		BufferedImage picture = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) picture.setRGB(x, y, 0xFF000040 | x / 16 * 60 << 16 | y / 16 * 60 << 8);
		javax.imageio.ImageIO.write(picture, "png", new File(stack.file.getParentFile(), "tiles.png"));
		OTileset[] set = {null};
		EditorFixture.edt(() -> {
			IdeTest.tool("Button");
			IdeTest.find(PCARD.pc.getContentPane(), JToggleButton.class, "Tile").doClick();
			set[0] = TileLayers.createTileset(stack, "Blocks", "tiles.png", 16, 16);
			TileCardEdit.chooseTileset(set[0]);
			TileCardEdit.newLayer("Ground");
			TileCardEdit.newLayer("Second");
			TilePane.refresh(true);
		});
		JComponent palette = EditorFixture.named(PCARD.pc.getContentPane(), JComponent.class, "tilePalette");
		EditorFixture.until(() -> palette.isShowing() && palette.getWidth() > 0, "the tiles are on show");
		EditorFixture.edt(() -> {
			JTextField type = EditorFixture.named(PCARD.pc.getContentPane(), JTextField.class, "tile:type");
			int first = TileCardEdit.chosenTile, zoom = Math.max(1, Math.min(4, (GIde.inspectorWidth() - 24) / 64));
			EditorFixture.focus(type);
			type.setText("water");
			EditorFixture.click(palette, 16 * zoom + 3, 16 * zoom + 3);
			int second = TileCardEdit.chosenTile;
			EditorFixture.check(first != second, "another tile is chosen");
			EditorFixture.equal(set[0].type(first) + "|" + set[0].type(second), "water|", "the type typed is the first tile's");
			EditorFixture.equal(type.getText(), "", "the field shows the tile chosen");
			EditorFixture.focus(null);
			EditorFixture.equal(set[0].type(first) + "|" + set[0].type(second), "water|", "also when the field is left later");

			JList<?> layers = EditorFixture.named(PCARD.pc.getContentPane(), JList.class, "tileLayers");
			for (String key : new String[]{"selectNextRow", "selectPreviousRow"}) {
				Object was = TileCardEdit.layer;
				layers.getActionMap().get(key).actionPerformed(new ActionEvent(layers, 1, ""));
				EditorFixture.check(TileCardEdit.layer != was, key + " chooses another layer");
				EditorFixture.equal(layers.getSelectedValue(), TileCardEdit.layer, key + ": the layer painted on is the row chosen");
			}
		});
	}

	static void actions() throws Exception {
		EditorFixture.edt(() -> {
			String start = "jump: space, z\nfire: x, \"Fire\"";
			stack.actions = start;
			ActionWindow.openWindow(PCARD.pc);
			JList<String> list = EditorFixture.get(ActionWindow.class, "list");
			JTextField name = EditorFixture.get(ActionWindow.class, "nameField"), keys = EditorFixture.get(ActionWindow.class, "bindingsField");
			list.setSelectedValue("jump", true);
			enter(name, "fire");
			EditorFixture.equal(stack.actions, start, "a name that is taken is refused");
			EditorFixture.equal(told(ActionWindow.class), International.t("That action name is already used."), "and told");

			ActionWindow.refresh("jump");
			EditorFixture.focus(keys);
			keys.setText("up");
			int fire = 0;
			for (int i = 0; i < list.getModel().getSize(); i++) if (list.getModel().getElementAt(i).equals("fire")) fire = i;
			EditorFixture.clickRow(list, fire);
			EditorFixture.check(stack.actions.contains("jump: up") && stack.actions.contains("fire: x"), "the keys typed are the first action's: " + stack.actions);
			EditorFixture.equal(list.getSelectedValue() + " " + keys.getText(), "fire x", "the action clicked is shown");
			EditorFixture.focus(null);
			EditorFixture.<Window>get(ActionWindow.class, "window").dispose();
		});
	}

	static String effects() {
		StringBuilder b = new StringBuilder();
		for (PixelEffects.Definition d : stack.pixelEffects.definitions()) b.append(d.name()).append('=').append(d.source().strip()).append(' ');
		return b.toString().strip();
	}
	static void pixelEffects() throws Exception {
		SwingUtilities.invokeLater(() -> PixelEffectDialog.open(PCARD.pc, stack));
		EditorFixture.until(() -> EditorFixture.window(PixelEffectDialog.class) != null, "the pixel effects");
		EditorFixture.edt(() -> {
			JDialog window = EditorFixture.window(PixelEffectDialog.class);
			JTextField name = EditorFixture.named(window, JTextField.class, "pixelEffectName");
			JTextArea script = EditorFixture.named(window, JTextArea.class, "pixelEffectScript");
			AbstractButton apply = EditorFixture.button(window, International.t("Apply"));
			name.setText("wave"); apply.doClick();
			EditorFixture.button(window, International.t("New")).doClick();
			name.setText("blue"); apply.doClick();
			String two = effects();
			EditorFixture.check(two.contains("wave=") && two.contains("blue="), "two effects: " + two);
			name.setText("wave"); script.setText("put 0 into r"); apply.doClick();
			EditorFixture.equal(effects(), two, "an effect's name is not given to another one (it was gone)");
			name.setText("blue"); apply.doClick();
			EditorFixture.check(effects().contains("blue=put 0 into r"), "its own name keeps: " + effects());
			window.dispose();
		});
	}

	static void particles() throws Exception {
		OEmitter[] fires = new OEmitter[2];
		EditorFixture.edt(() -> {
			fires[0] = Emitters.create(card, "E", "fire");
			fires[1] = Emitters.create(card, "F", "fire");
			ParticleWindow.open(fires[0]);
		});
		EditorFixture.edt(() -> {
			JComponent[][] controls = EditorFixture.get(ParticleWindow.class, "CONTROLS");
			Object[] rows = EditorFixture.get(ParticleWindow.class, "ROWS");
			boolean one = false;
			for (int i = 0; i < rows.length; i++) if (controls[i].length == 2 && controls[i][0] instanceof JSlider slider && !one) {
				one = true;
				String property = EditorFixture.<String>get(rows[i], "prop").toLowerCase(java.util.Locale.ROOT);
				JTextField number = (JTextField) controls[i][1];
				String was = number.getText();
				enter(number, "abc");
				EditorFixture.equal(number.getText(), was, property + ": a word is refused");
				EditorFixture.check(!told(ParticleWindow.class).isEmpty(), property + ": and it is told why");
				int at = slider.getValue();
				String half = OSprite.num(Double.parseDouble(was) * 0.5 + 1);
				enter(number, half);
				EditorFixture.equal(fires[0].property(property), half, property + " typed");
				EditorFixture.check(slider.getValue() != at, property + ": the slider goes with the number");
				EditorFixture.equal(told(ParticleWindow.class), "", property + ": nothing more to tell");

				// typed, and another emitter opened
				EditorFixture.focus(number);
				number.setText("7");
				ParticleWindow.open(fires[1]);
				EditorFixture.equal(fires[0].property(property) + ", " + fires[1].property(property), "7, " + was, property + " typed is the first emitter's");
			}
			EditorFixture.check(one, "a slider with its number");
			// fields only passed through
			int steps = EditorFixture.<java.util.ArrayDeque<?>>get(stack.authoringUndo, "undo").size();
			for (JComponent[] row : controls) for (JComponent c : row) if (c instanceof JTextField f)
				for (var l : f.getFocusListeners()) l.focusLost(new FocusEvent(f, FocusEvent.FOCUS_LOST));
			EditorFixture.equal(EditorFixture.<java.util.ArrayDeque<?>>get(stack.authoringUndo, "undo").size(), steps, "fields passed through change nothing");
			// the emitter goes
			card.emitters.remove(fires[1]);
			for (int i = 0; i < rows.length; i++) if (controls[i].length == 2 && controls[i][0] instanceof JSlider) { enter((JTextField) controls[i][1], "3"); break; }
			EditorFixture.check(EditorFixture.get(ParticleWindow.class, "target") == null, "the window lets an emitter go that is gone");
			EditorFixture.<Window>get(ParticleWindow.class, "window").dispose();
			EditorFixture.focus(null);
		});
	}

	static void path() throws Exception {
		OShape first = OShape.create(card, 71, "line"), second = OShape.create(card, 72, "oval");
		for (OShape s : new OShape[]{first, second}) { s.left = 20; s.top = 20; s.width = 60; s.height = 60; card.shapeList.add(s); }
		first.name = "First";
		second.name = "Second";
		Timeline.Track along = new Timeline.Track(Timeline.Target.of(IdeTest.btn), Timeline.Property.PATH,
			List.of(new Timeline.Key(0, 0, 0, Timeline.Curve.LINEAR), new Timeline.Key(1000, 100, 0, Timeline.Curve.LINEAR)),
			new Timeline.PathBinding(Timeline.Target.of(second), true, false, 0, 0));
		TimelineKeyFieldsTest.card(along);
		TimelineKeyFieldsTest.show();
		EditorFixture.edt(() -> TimelineKeyFieldsTest.clickKey(0));
		SwingUtilities.invokeLater(() -> EditorFixture.named(TimelineKeyFieldsTest.body, AbstractButton.class, "showPath").doClick());
		JDialog[] asked = {null};
		EditorFixture.until(() -> {
			for (Window w : Window.getWindows()) if (w instanceof JDialog d && w.isShowing() && !EditorFixture.all(d, JComboBox.class).isEmpty() && d.isModal()) asked[0] = d;
			return asked[0] != null;
		}, "the path's settings");
		EditorFixture.edt(() -> {
			EditorFixture.check(String.valueOf(EditorFixture.all(asked[0], JComboBox.class).get(0).getSelectedItem()).contains("Second"), "the path it follows now is chosen");
			SwingUtilities.invokeLater(() -> EditorFixture.button(asked[0], "OK").doClick());
		});
		EditorFixture.until(() -> !asked[0].isShowing(), "OK closes it");
		EditorFixture.edt(() -> {
			List<?> motions = EditorFixture.get(EditorFixture.get(TimelineKeyFieldsTest.editor, "draft"), "motions");
			EditorFixture.equal(EditorFixture.<Timeline.PathBinding>get(motions.get(0), "path").source(), Timeline.Target.of(second), "OK alone keeps the path");
		});
		TimelineKeyFieldsTest.close();
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(true, "English");
		stack = PCARD.pc.stack;
		card = IdeTest.card;
		tiles();
		actions();
		pixelEffects();
		particles();
		path();
		System.out.println("EditorFormsTest passed");
		Runtime.getRuntime().halt(0);
	}
}
