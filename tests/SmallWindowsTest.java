import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JWindow;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * The small windows the editors open: they come up over the editor they belong to (in the single-window IDE its tab, whose own
 * window is hidden somewhere else), their Cancel is in the person's language, and Escape and the close box are Cancel. A size
 * or a point that cannot be is told and what was typed stays. The font window's sample is bold and italic when both are
 * chosen; the string editor says which characters the encoding does not have. Needs a display.
 */
public class SmallWindowsTest {
	static Rectangle onScreen(Component c) {
		Point p = c.getLocationOnScreen();
		return new Rectangle(p.x, p.y, c.getWidth(), c.getHeight());
	}
	/** Opened from that component: over it, with a Cancel that is translated; Escape closes it. */
	static <T extends JDialog> void small(Class<T> type, Runnable open, Component over) throws Exception {
		String what = type.getName();
		T d = opened(type, open);
		EditorFixture.edt(() -> {
			Rectangle at = d.getBounds(), of = onScreen(over);
			EditorFixture.check(of.contains(at.x + at.width / 2, at.y + at.height / 2), what + " is over what it belongs to: " + at + " in " + of);
			boolean cancel = false;
			for (AbstractButton b : EditorFixture.all(d.getContentPane(), AbstractButton.class)) {
				EditorFixture.check(!"Cancel".equals(b.getText()), what + ": Cancel is translated");
				cancel |= International.t("Cancel").equals(b.getText());
			}
			EditorFixture.check(cancel, what + " has a Cancel button");
			escape(d);
		});
		EditorFixture.until(() -> !d.isShowing(), what + " is closed by Escape");
	}
	static <T extends JDialog> T opened(Class<T> type, Runnable open) throws Exception {
		SwingUtilities.invokeLater(open); // (modal)
		EditorFixture.until(() -> EditorFixture.window(type) != null, "the window " + type.getName());
		return EditorFixture.window(type);
	}
	static void escape(JDialog d) {
		KeyStroke key = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
		ActionListener does = d.getRootPane().getActionForKeyStroke(key);
		EditorFixture.check(does != null, d.getClass().getName() + ": Escape does something");
		does.actionPerformed(new java.awt.event.ActionEvent(d.getRootPane(), 1, ""));
	}
	static void ok(JDialog d) { SwingUtilities.invokeLater(() -> EditorFixture.button(d.getContentPane(), "OK").doClick()); }
	static String dialogText(String s) { return PCARD.pc.intl.getDialogText(s); }

	static BufferedImage picture() {
		BufferedImage b = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
		for (int y = 4; y < 20; y++) for (int x = 4; x < 20; x++) b.setRGB(x, y, 0xFF000000);
		return b;
	}

	static IconEditor editor;
	/** The icon editor a tab of the IDE, its own window hidden in a corner of the screen. */
	static void icon() throws Exception {
		OStack stack = PCARD.pc.stack;
		javax.imageio.ImageIO.write(picture(), "png", new File(stack.file.getParentFile(), "cicn_128.png"));
		stack.rsrc.addResource(128, "cicn", "picture", "cicn_128.png");
		ResSession session = ResSession.of(stack);
		EditorFixture.edt(() -> editor = new IconEditor(PCARD.pc, session.work, "cicn", 128));
		EditorFixture.until(() -> GIde.isHosted(editor) && editor.mainPane.isShowing(), "the icon editor is a tab");
		EditorFixture.edt(() -> editor.setLocation(0, 0));
		Component tab = editor.mainPane.getParent().getParent();
		small(IconSizeDialog.class, () -> new IconSizeDialog(editor), tab);
		small(HotSpotDialog.class, () -> new HotSpotDialog(editor), tab);
		message(tab);

		// sizes and points that cannot be: told, and the window stays with what was typed
		IconSizeDialog size = opened(IconSizeDialog.class, () -> new IconSizeDialog(editor));
		for (String[] wh : new String[][]{{"65536", "65536"}, {"abc", "32"}, {"0", "10"}, {"70000", "70000"}}) {
			EditorFixture.edt(() -> { size.widthField.setText(wh[0]); size.heightField.setText(wh[1]); });
			EditorFixture.equal(said(() -> EditorFixture.button(size.getContentPane(), "OK").doClick()), dialogText("Illegal size."), wh[0] + " × " + wh[1]);
			EditorFixture.check(size.isShowing() && size.widthField.getText().equals(wh[0]), wh[0] + " × " + wh[1] + ": the window stays");
		}
		EditorFixture.edt(() -> escape(size));
		HotSpotDialog spot = opened(HotSpotDialog.class, () -> new HotSpotDialog(editor));
		EditorFixture.edt(() -> { spot.xField.setText("99"); spot.yField.setText("3"); });
		EditorFixture.equal(said(() -> EditorFixture.button(spot.getContentPane(), "OK").doClick()), dialogText("Illegal point."), "a point outside the picture");
		EditorFixture.check(spot.isShowing() && spot.xField.getText().equals("99"), "a point outside: the window stays");
		EditorFixture.edt(() -> escape(spot));
		EditorFixture.edt(() -> { editor.dropDraft(); editor.dispose(); session.discard(); });
	}
	/** A message of the hosted editor (a GDialog) is over its tab too. */
	static void message(Component tab) throws Exception {
		SwingUtilities.invokeLater(() -> new GDialog(editor, "?", null, "OK", null, null));
		EditorFixture.until(() -> EditorFixture.window(GDialog.class) != null, "a message");
		EditorFixture.edt(() -> {
			GDialog d = EditorFixture.window(GDialog.class);
			Rectangle at = d.getBounds(), of = onScreen(tab);
			EditorFixture.check(of.contains(at.x + at.width / 2, Math.min(at.y + at.height / 2, of.y + of.height - 1)) && at.y >= of.y - 1, "a message is over the tab: " + at + " in " + of);
			SwingUtilities.invokeLater(() -> EditorFixture.button(d.getContentPane(), "OK").doClick());
		});
		EditorFixture.until(() -> EditorFixture.window(GDialog.class) == null, "the message is closed");
	}
	/** Does it and answers its message with OK: what it said. */
	static String said(Runnable work) throws Exception { return ResourceEditorsTest.told(work); }

	/** Stack Info's Size… and the encoding question. */
	static void stack() throws Exception {
		EditorFixture.edt(() -> AuthDialog.openAuthDialog(PCARD.pc, "stack", PCARD.pc.stack));
		var make = AuthDialog.SizeDialog.class.getDeclaredConstructor(JDialog.class);
		make.setAccessible(true);
		small(AuthDialog.SizeDialog.class, () -> { try { make.newInstance(AuthDialog.authDialog); } catch (ReflectiveOperationException e) { throw new RuntimeException(e); } }, AuthDialog.authDialog);
		EditorFixture.edt(() -> { AuthDialog.authDialog.dispose(); AuthDialog.authDialog = null; });
		small(GEncodingDialog.class, () -> GEncodingDialog.choose(PCARD.pc, StackTextEncoding.JAPANESE), PCARD.pc);
	}

	/** Paint > Scale Selection. */
	static void scale() throws Exception {
		EditorFixture.edt(() -> {
			IdeTest.tool("Select");
			PaintTool.owner = PCARD.pc;
			PaintTool.pasteAsSelection(picture());
		});
		small(PaintScaleDialog.class, () -> new PaintScaleDialog(PCARD.pc), PCARD.pc);
		var before = PCARD.pc.selectaf;
		PaintScaleDialog d = opened(PaintScaleDialog.class, () -> new PaintScaleDialog(PCARD.pc));
		JTextField wide = EditorFixture.get(d, "widthfield"), high = EditorFixture.get(d, "heightfield");
		EditorFixture.edt(() -> wide.setText("99999"));
		EditorFixture.until(() -> high.getText().length() >= 5, "the height follows");
		EditorFixture.equal(high.getText(), "99999", "the proportions kept, also when it is large");
		EditorFixture.equal(said(() -> EditorFixture.button(d.getContentPane(), "OK").doClick()), dialogText("Illegal size."), "99999 × 99999");
		EditorFixture.check(d.isShowing() && PCARD.pc.floating.image.getWidth() == 32, "no picture of that size is made");
		EditorFixture.edt(() -> wide.setText("64"));
		EditorFixture.until(() -> high.getText().equals("64"), "the height follows again");
		EditorFixture.edt(() -> {
			EditorFixture.check(PCARD.pc.selectaf != null && PCARD.pc.selectaf.getScaleX() == 2, "the preview is twice as large");
			d.dispatchEvent(new WindowEvent(d, WindowEvent.WINDOW_CLOSING));
			EditorFixture.equal(PCARD.pc.selectaf, before, "the close box takes the preview back");
			PaintTool.discardFloating();
			IdeTest.tool("Browse");
		});
	}

	/** The font window's sample, bold and italic. */
	static void font() throws Exception {
		SwingUtilities.invokeLater(() -> new GFontDialog(PCARD.pc, "Dialog", 18, 3, 0));
		EditorFixture.until(() -> EditorFixture.window(GFontDialog.class) != null, "the font window");
		EditorFixture.edt(() -> {
			EditorFixture.equal(GFontDialog.sampleArea.getFont().getStyle(), java.awt.Font.BOLD | java.awt.Font.ITALIC, "the sample is bold and italic");
			GFontDialog d = EditorFixture.window(GFontDialog.class);
			d.dispose();
		});
	}

	/** A Roman string given Japanese: the characters that would be lost are named first. */
	static void lost() throws Exception {
		OStack stack = PCARD.pc.stack;
		Files.write(new File(stack.file.getParentFile(), "TEXT_300.data").toPath(), "plain".getBytes("US-ASCII"));
		stack.rsrc.addResource(300, "TEXT", "t", "TEXT_300.data");
		ResSession session = ResSession.of(stack);
		JWindow hold = new JWindow();
		EditorFixture.edt(() -> session.attach(hold));
		StrTypeEditor[] types = {null};
		EditorFixture.edt(() -> types[0] = new StrTypeEditor(PCARD.pc, "TEXT", null));
		SwingUtilities.invokeLater(() -> new StrResourceEditor(types[0], session.work.getResource1(300, "TEXT")));
		EditorFixture.until(() -> EditorFixture.window(StrResourceEditor.class) != null, "the string editor");
		StrResourceEditor e = EditorFixture.window(StrResourceEditor.class);
		EditorFixture.edt(() -> {
			EditorFixture.<javax.swing.JComboBox<?>>get(e, "encodingCombo").setSelectedItem(StackTextEncoding.ROMAN);
			EditorFixture.<JTextArea>get(e, "textArea").setText("caf\u00E9 \u732B \u732B\u72AC");
		});
		JButton apply = (JButton) EditorFixture.button(e.getContentPane(), StrUI.text("Apply to Resource"));
		for (boolean yes : new boolean[]{false, true}) {
			boolean[] done = {false}, asked = {false};
			SwingUtilities.invokeLater(() -> { apply.doClick(); done[0] = true; });
			EditorFixture.until(() -> {
				for (var w : java.awt.Window.getWindows()) if (!asked[0] && w.isShowing() && w instanceof JDialog d && d != e)
					for (JOptionPane p : EditorFixture.all(d.getContentPane(), JOptionPane.class)) {
						String s = String.valueOf(p.getMessage());
						EditorFixture.check(s.contains("\u732B \u72AC") && !s.contains("\u00E9"), "the characters lost are named: " + s);
						asked[0] = true;
						p.setValue(yes ? JOptionPane.OK_OPTION : JOptionPane.CANCEL_OPTION);
					}
				return done[0];
			}, "the question");
			EditorFixture.check(asked[0], "asked about the characters");
			String now = new String(Files.readAllBytes(new File(session.work.getFilePathAll(300, "TEXT")).toPath()), "ISO-8859-1");
			EditorFixture.equal(now, yes ? "caf\u008E ? ??" : "plain", yes ? "OK writes them as ?" : "Cancel writes nothing");
		}
		EditorFixture.edt(() -> { e.dispose(); types[0].dispose(); session.discard(); hold.dispose(); });
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "ja");
		EditorFixture.edt(() -> PCARD.pc.setLocation(420, 260));
		stack();
		scale();
		font();
		lost();
		GIde.enabled = true;
		EditorFixture.edt(() -> IdeTest.tool("Button"));
		icon();
		System.out.println("SmallWindowsTest passed");
		Runtime.getRuntime().halt(0);
	}
}
