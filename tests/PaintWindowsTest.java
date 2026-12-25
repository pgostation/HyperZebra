import java.awt.Color;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JList;

/**
 * The paint windows: a row of the layer palette chosen by the mouse or the arrow keys is the layer painted on, and the eye
 * beside it chooses none; Convert Colors changes the picture once, whatever its preview did, and leaves nothing behind when it
 * is closed; each setting of Emboss changes the picture. Needs a display.
 */
public class PaintWindowsTest {
	static final int RED = 0xFFE02020, BLUE = 0xFF2020E0;
	static BufferedImage twoColours() {
		BufferedImage b = new BufferedImage(60, 40, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 40; y++) for (int x = 0; x < 60; x++) b.setRGB(x, y, x < 35 ? RED : BLUE);
		return b;
	}
	static BufferedImage picture() { return PCARD.pc.floating.image; }
	static int look() { BufferedImage b = picture(); return Arrays.hashCode(b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth())); }
	static String colours() { return Integer.toHexString(picture().getRGB(5, 5)) + " " + Integer.toHexString(picture().getRGB(50, 5)); }
	static void select() {
		IdeTest.tool("Select");
		PaintTool.owner = PCARD.pc;
		PaintTool.pasteAsSelection(twoColours());
	}

	/** What a button of Convert Colors does with the colours chosen, on this thread. */
	static void apply(ColorConvertDialog window, String button) throws Exception {
		Class<?> thread = Class.forName("ColorConvertDialog$ColorConvertThread");
		var make = thread.getDeclaredConstructors()[0];
		make.setAccessible(true);
		var apply = thread.getDeclaredMethod("applyColors");
		apply.setAccessible(true);
		JButton b = new JButton();
		b.setName(button);
		apply.invoke(make.newInstance(window, window, button, button, new ActionEvent(b, 0, button)));
	}
	static ColorConvertDialog swapping() throws Exception {
		ColorConvertDialog window = new ColorConvertDialog(PCARD.pc);
		Color[] from = EditorFixture.get(window, "srcColorBest"), to = EditorFixture.get(window, "dstColorBest");
		to[0] = from[1];
		to[1] = from[0];
		return window;
	}

	static void layers() throws Exception {
		EditorFixture.edt(() -> {
			IdeTest.tool("Pencil");
			PaintTool.owner = PCARD.pc;
			PaintLayers.add(PCARD.pc);
			PaintLayers.add(PCARD.pc);
			GLayerPalette.show(true);
		});
		JList<?> list = EditorFixture.get(GLayerPalette.get(), "list");
		EditorFixture.until(() -> list.isShowing() && list.getModel().getSize() == 3, "three layers listed");
		EditorFixture.edt(() -> {
			int bottom = list.getModel().getSize() - 1;
			EditorFixture.clickRow(list, 0);
			int top = PCARD.pc.activeLayer();
			EditorFixture.equal(list.getSelectedIndex(), 0, "the top row is chosen");
			Rectangle r = list.getCellBounds(bottom, bottom);
			EditorFixture.click(list, 8, r.y + r.height / 2);
			EditorFixture.equal(PCARD.pc.activeLayer() + ", row " + list.getSelectedIndex(), top + ", row 0", "the eye of another layer chooses none");
			EditorFixture.click(list, 8, r.y + r.height / 2); // (shown again)
			for (int row = 1; row <= bottom; row++) {
				list.getActionMap().get("selectNextRow").actionPerformed(new ActionEvent(list, 1, ""));
				EditorFixture.equal(list.getSelectedIndex() + ", layer " + PCARD.pc.activeLayer(), row + ", layer " + (top - row), "an arrow key chooses the layer painted on");
			}
			EditorFixture.clickRow(list, 0);
			EditorFixture.equal(PCARD.pc.activeLayer(), top, "a click too");
			GLayerPalette.show(false);
		});
	}

	static void convert() throws Exception {
		EditorFixture.edt(() -> {
			select();
			EditorFixture.equal(colours(), "ffe02020 ff2020e0", "the picture");
			ColorConvertDialog window = swapping();
			apply(window, "preview");
			String once = colours();
			EditorFixture.check(!once.equals("ffe02020 ff2020e0"), "the preview shows the colours changed");
			apply(window, "preview");
			EditorFixture.equal(colours(), once, "previewed again");
			apply(window, "OK");
			EditorFixture.equal(colours(), once, "OK gives what the preview showed");
			window.dispose();

			select();
			window = swapping();
			apply(window, "preview");
			window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING));
			EditorFixture.check(!window.isDisplayable(), "the close box closes the window");
			EditorFixture.equal(colours(), "ffe02020 ff2020e0", "closed: the picture is as it was");
			EditorFixture.check(!PCARD.pc.previewVisible, "and no preview is left over the card");
		});
	}

	static void emboss() throws Exception {
		EditorFixture.edt(() -> {
			select();
			EmbossDialog window = new EmbossDialog(PCARD.pc);
			for (String name : new String[]{"Highlight-Brightness", "Highlight-Area", "Reflection-Style", "Reflection-Brightness", "Reflection-Angle"}) {
				int before = look(), other = 0;
				int n = EditorFixture.named(window.getContentPane(), JComboBox.class, name).getItemCount();
				// (each choice builds the window's contents again)
				int was = EditorFixture.named(window.getContentPane(), JComboBox.class, name).getSelectedIndex();
				for (int i = 0; i < n; i++) {
					EditorFixture.named(window.getContentPane(), JComboBox.class, name).setSelectedIndex(i);
					if (look() != before) other++;
				}
				EditorFixture.check(other > 0, name + " changes the picture");
				EditorFixture.named(window.getContentPane(), JComboBox.class, name).setSelectedIndex(was);
				EditorFixture.equal(look(), before, name + " as it was gives the picture as it was");
			}
			for (String name : new String[]{"Highlight-Up", "Highlight-Left", "Reflection-Up", "Reflection-Left"}) {
				int before = look();
				for (int i = 0; i < 5; i++) EditorFixture.named(window.getContentPane(), AbstractButton.class, name).doClick();
				EditorFixture.check(look() != before, name + " moves it");
			}
			window.dispose();
		});
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "English");
		layers();
		convert();
		emboss();
		System.out.println("PaintWindowsTest passed");
		Runtime.getRuntime().halt(0);
	}
}
