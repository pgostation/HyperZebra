import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;

/**
 * The resource editors: an icon is saved under a usable ID that no other icon has (an empty one stopped the save with an error,
 * one that was taken wrote over that icon), a string whose name alone is changed keeps its bytes, and a sound of any length
 * shows its wave. Needs a display.
 */
public class ResourceEditorsTest {
	/** Does the work, answers the message it puts up (it waits for that) with OK and gives what it said, or null for none. */
	static String told(Runnable work) throws Exception {
		boolean[] done = {false};
		String[] said = {null};
		SwingUtilities.invokeLater(() -> { try { work.run(); } finally { done[0] = true; } });
		EditorFixture.until(() -> {
			GDialog d = EditorFixture.window(GDialog.class);
			if (d != null && said[0] == null) {
				said[0] = EditorFixture.all(d.getContentPane(), JTextArea.class).get(0).getText().strip();
				SwingUtilities.invokeLater(() -> EditorFixture.button(d.getContentPane(), "OK").doClick());
			}
			return done[0] && EditorFixture.window(GDialog.class) == null;
		}, "the work and its message");
		return said[0];
	}
	static BufferedImage picture(int rgb) {
		BufferedImage b = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
		for (int y = 4; y < 20; y++) for (int x = 4; x < 20; x++) b.setRGB(x, y, rgb);
		return b;
	}
	static String icons(Rsrc r) {
		StringBuilder b = new StringBuilder();
		r.rsrcIdMap.values().stream().filter(c -> c.type.equals("ICON")).sorted((x, y) -> x.id - y.id)
			.forEach(c -> b.append(c.id).append(drawn(r, c.id) ? "* " : " "));
		return b.toString().strip();
	}
	static boolean drawn(Rsrc r, int id) { return (r.getImage(id, "ICON").getRGB(24, 24) >>> 24) == 0xFF; }

	static void icon() throws Exception {
		OStack stack = PCARD.pc.stack;
		File folder = stack.file.getParentFile();
		for (int id : new int[]{128, 200}) {
			javax.imageio.ImageIO.write(picture(0xFF000000), "png", new File(folder, "ICON_" + id + ".png"));
			stack.rsrc.addResource(id, "ICON", "icon " + id, "ICON_" + id + ".png");
		}
		ResSession session = ResSession.of(stack);
		JWindow hold = new JWindow();
		session.attach(hold);
		IconEditor[] editor = {null};
		EditorFixture.edt(() -> {
			editor[0] = new IconEditor(PCARD.pc, session.work, "ICON", 128);
			for (int i = 0; i < 8; i++) editor[0].mainImg.setRGB(24 + i % 4, 24 + i / 4, 0xFF000000);
		});
		boolean[] saved = {true};
		for (String id : new String[]{"", "abc", "99999999999", "0", "40000", "-32769", "200"}) {
			EditorFixture.edt(() -> editor[0].idfld.setText(id));
			String said = told(() -> saved[0] = editor[0].save());
			EditorFixture.equal(said, id.equals("200") ? ResEdit.dialogText("A resource with this ID already exists.") : id.isEmpty() || id.equals("abc") || id.length() > 9
				? ResEdit.dialogText("Please enter a valid numeric ID.") : International.t("An ID is a number from -32768 to 32767, except 0."), "ID “" + id + "”");
			EditorFixture.check(!saved[0], "ID “" + id + "”: not saved");
			EditorFixture.equal(icons(session.work), "128 200", "ID “" + id + "”: no icon is changed");
			EditorFixture.equal(editor[0].idfld.getText(), "128", "the ID it has is shown again");
		}
		// closing the window with an ID that is taken keeps it open
		EditorFixture.edt(() -> editor[0].idfld.setText("200"));
		told(() -> editor[0].dispatchEvent(new java.awt.event.WindowEvent(editor[0], java.awt.event.WindowEvent.WINDOW_CLOSING)));
		EditorFixture.check(editor[0].isDisplayable(), "the window stays");
		// an ID of its own: the picture goes there, once and again
		EditorFixture.edt(() -> editor[0].idfld.setText("129"));
		EditorFixture.equal(told(() -> saved[0] = editor[0].save()), null, "a free ID is taken without a word");
		EditorFixture.check(saved[0], "a free ID: saved");
		EditorFixture.equal(icons(session.work), "128 129* 200", "the picture has the new ID");
		EditorFixture.equal(told(() -> saved[0] = editor[0].save()), null, "saved again under it");
		EditorFixture.check(saved[0], "saved again");
		EditorFixture.edt(() -> { editor[0].dropDraft(); editor[0].dispose(); session.discard(); hold.dispose(); });
	}

	/** Strings of bytes that no text encoding gives back as they were. */
	static Object[][] strings() throws Exception {
		OStack stack = PCARD.pc.stack;
		File folder = stack.file.getParentFile();
		byte[] one = new byte[41], list = new byte[2 + 41 + 3], text = new byte[60];
		one[0] = 40;
		for (int i = 1; i < 41; i++) one[i] = (byte) (0x80 + i * 3);
		list[1] = 2;
		System.arraycopy(one, 0, list, 2, 41);
		list[43] = 2; list[44] = (byte) 0xFD; list[45] = (byte) 0x81;
		for (int i = 0; i < 60; i++) text[i] = (byte) (0x7E + i * 2);
		Object[][] kinds = {{"STR ", one}, {"STR#", list}, {"TEXT", text}};
		for (Object[] k : kinds) {
			String file = ((String) k[0]).trim().replace("#", "n") + "_300.data";
			Files.write(new File(folder, file).toPath(), (byte[]) k[1]);
			stack.rsrc.addResource(300, (String) k[0], "old", file);
		}
		return kinds;
	}
	static void string(Object[][] kinds) throws Exception {
		ResSession session = ResSession.of(PCARD.pc.stack);
		JWindow hold = new JWindow();
		session.attach(hold);
		for (Object[] k : kinds) {
			String type = (String) k[0];
			StrTypeEditor[] types = {null};
			EditorFixture.edt(() -> types[0] = new StrTypeEditor(PCARD.pc, type, null));
			SwingUtilities.invokeLater(() -> new StrResourceEditor(types[0], session.work.getResource1(300, type)));
			EditorFixture.until(() -> EditorFixture.window(StrResourceEditor.class) != null, type + " is open");
			EditorFixture.edt(() -> {
				StrResourceEditor e = EditorFixture.window(StrResourceEditor.class);
				EditorFixture.<JTextField>get(e, "nameField").setText("new name");
				EditorFixture.button(e.getContentPane(), StrUI.text("Apply to Resource")).doClick();
				EditorFixture.equal(session.work.getResource1(300, type).name, "new name", type + ": the name is changed");
				EditorFixture.check(Arrays.equals(Files.readAllBytes(new File(session.work.getFilePathAll(300, type)).toPath()), (byte[]) k[1]), type + ": and not a byte of its text");
				// an edit of the text is written
				JTextArea area = EditorFixture.get(e, type.equals("STR#") ? "entryArea" : "textArea");
				area.setText("Hello");
				// (of the list, the strings beside it still hold bytes that are no characters: asked before they are lost)
				boolean[] asked = {false};
				javax.swing.Timer yes = new javax.swing.Timer(50, tick -> {
					for (Window w : Window.getWindows()) if (w.isShowing() && w instanceof javax.swing.JDialog d && d != e)
						for (javax.swing.JOptionPane p : EditorFixture.all(d.getContentPane(), javax.swing.JOptionPane.class)) { asked[0] = true; p.setValue(javax.swing.JOptionPane.OK_OPTION); }
				});
				yes.start();
				EditorFixture.button(e.getContentPane(), StrUI.text("Apply to Resource")).doClick();
				yes.stop();
				EditorFixture.equal(asked[0], type.equals("STR#"), type + ": asked about characters that would be lost");
				String now = new String(Files.readAllBytes(new File(session.work.getFilePathAll(300, type)).toPath()), "ISO-8859-1");
				EditorFixture.check(now.contains("Hello") && !Arrays.equals(now.getBytes("ISO-8859-1"), (byte[]) k[1]), type + ": the text typed is written");
				e.dispose();
			});
			EditorFixture.edt(types[0]::dispose);
		}
		EditorFixture.edt(() -> { session.discard(); hold.dispose(); });
	}

	static void sound() throws Exception {
		EditorFixture.edt(() -> {
			for (int seconds : new int[]{1, 70, 600}) {
				short[] samples = new short[44100 * seconds];
				Arrays.fill(samples, samples.length / 2, samples.length, Short.MAX_VALUE); // (silence, then loud)
				WaveformPanel wave = new WaveformPanel();
				wave.setSize(760, 200);
				wave.setSound(new SoundData(44100f, 1, samples));
				BufferedImage b = new BufferedImage(760, 200, BufferedImage.TYPE_INT_ARGB);
				wave.paint(b.createGraphics());
				int quiet = b.getRGB(300, 60), loud = b.getRGB(500, 60), last = b.getRGB(757, 60);
				EditorFixture.check(quiet != loud && loud == last, seconds + " s: the wave is where the sound is");
			}
		});
	}

	public static void main(String[] args) throws Exception {
		EditorFixture.start(false, "English");
		Object[][] strings = strings();
		icon();
		string(strings);
		sound();
		for (Window w : Window.getWindows()) EditorFixture.check(!(w instanceof GDialog) || !w.isShowing(), "no message is left");
		System.out.println("ResourceEditorsTest passed");
		Runtime.getRuntime().halt(0);
	}
}
