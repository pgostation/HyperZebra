import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javax.swing.JDialog;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * Stack Info: the name typed there is the stack's from now on - its file is renamed (the name is the file's: it was the old one
 * again when the stack was opened the next time), with its changes, its place in the launcher, its settings and its script
 * history; a name that is taken or that no file can have is refused; Undo and Redo rename it too. A size the program cannot
 * draw is refused (65536 × 65536 was taken). Needs a display.
 */
public class StackNameTest {
	static OStack stack;
	static File home;

	static JTextField name() { return EditorFixture.named(AuthDialog.body, JTextField.class, "name"); }
	/** The name typed into Stack Info and Return pressed (or the field left); what was told, or null. */
	static String type(String text, boolean enter) throws Exception {
		EditorFixture.edt(() -> { AuthDialog.openAuthDialog(PCARD.pc, "stack", stack); EditorFixture.focus(name()); name().setText(text); });
		return ResourceEditorsTest.told(() -> { if (enter) name().postActionEvent(); EditorFixture.focus(null); });
	}
	static File file(String name) { return new File(home, name + ".hzb"); }
	static String files() {
		String[] names = home.list((d, n) -> !n.startsWith("."));
		java.util.Arrays.sort(names);
		return String.join(" ", names);
	}
	static void is(String name, String when) throws Exception {
		EditorFixture.edt(() -> {}); // (Stack Info is made again a turn later)
		EditorFixture.equal(stack.name, name, when + ": the stack's name");
		EditorFixture.equal(StackBundle.host(stack.file.getParentFile()), file(name), when + ": its file");
		EditorFixture.check(stack.file.isFile() && stack.path.equals(stack.file.getPath()), when + ": its place to work in");
		EditorFixture.equal(PCARD.pc.getTitle(), name, when + ": the window's title");
		EditorFixture.edt(() -> {
			EditorFixture.equal(name().getText(), name, when + ": Stack Info's name");
			boolean path = false;
			for (JTextArea a : EditorFixture.all(AuthDialog.body, JTextArea.class)) if (a.getText().contains(file(name).getPath())) path = true;
			EditorFixture.check(path, when + ": Stack Info's path");
		});
		// opened from the file, as the next time
		OStack next = new OStack(null);
		next.path = stack.path;
		String folder = new File(next.path).getParentFile().getName();
		EditorFixture.equal(folder, name + ".hzb", when + ": what the name is made of when it is opened");
	}
	static void save() { EditorFixture.check(stack.saveXML.saveStackNow(), "the stack is saved"); }
	static String text(File packed) throws Exception {
		if (packed.isDirectory()) return Files.readString(new File(packed, "_stack.xml").toPath());
		try (var zip = new java.util.zip.ZipFile(packed)) { return new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), "UTF-8"); }
	}

	/** The stack is this file (made now): a .hzb, or a folder of the older kind. */
	static void open(String name, boolean packed) throws Exception {
		File folder = packed ? StackBundle.create(file(name)) : file(name);
		folder.mkdirs();
		stack.file = new File(folder, "_stack.xml");
		stack.path = stack.file.getPath();
		stack.name = name;
		stack.changed = true;
		javax.imageio.ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", new File(folder, "ICON_128.png"));
		save();
	}

	static void run(boolean packed) throws Exception {
		String kind = packed ? "a stack file: " : "a folder: ";
		open("Diary", packed);
		EditorFixture.equal(files(), "Diary.hzb", kind + "there is one file");
		LauncherStore store = LauncherStore.get();
		store.recordOpened(file("Diary"), LauncherStore.KIND_STACK);
		store.addToDock(file("Diary"));
		AppSettings settings = new AppSettings();
		settings.mips = 2.0;
		store.putSettings(file("Diary"), settings);
		if (IdeTest.btn.scriptList == null) IdeTest.btn.scriptList = new java.util.ArrayList<>();
		ScriptHistory.recordSave(stack, IdeTest.btn, "on mouseUp\n  go next\nend mouseUp", "on mouseUp\n  go prev\nend mouseUp");
		TTalk.PushedCard pushed = new TTalk.PushedCard();
		pushed.stackPath = TTalk.stackIdentityPath(stack.path);
		pushed.cardId = IdeTest.card.id;
		TTalk.pushCardList.add(pushed);

		// typed letter by letter it changes nothing yet
		Object step = stack.authoringUndo.newest();
		EditorFixture.edt(() -> { AuthDialog.openAuthDialog(PCARD.pc, "stack", stack); EditorFixture.focus(name()); name().setText("Dia"); });
		EditorFixture.equal(stack.name + " " + files(), "Diary Diary.hzb", kind + "half typed");
		EditorFixture.edt(() -> { name().setText("Diary"); EditorFixture.focus(null); });
		EditorFixture.check(stack.authoringUndo.newest() == step, kind + "and is no step of Undo");

		IdeTest.card.name = "Changed"; IdeTest.card.changed = true; // (not saved yet)
		EditorFixture.equal(type("Journal 日記", true), null, kind + "renamed without a word");
		is("Journal 日記", kind + "renamed");
		EditorFixture.equal(files(), "Journal 日記.hzb", kind + "the old name is gone");
		save();
		EditorFixture.equal(files(), "Journal 日記.hzb", kind + "saved under the new name");
		EditorFixture.check(text(file("Journal 日記")).contains("Changed"), kind + "with its changes");
		EditorFixture.check(new File(stack.file.getParentFile(), "ICON_128.png").isFile(), kind + "and its pictures");
		String now = LauncherStore.identity(file("Journal 日記"));
		EditorFixture.equal(store.recentItems().stream().map(i -> i.path).toList(), java.util.List.of(now), kind + "the history");
		EditorFixture.equal(store.dockItems().stream().map(File::getPath).toList(), java.util.List.of(now), kind + "the dock");
		EditorFixture.check(AppSettings.of(file("Journal 日記")) != null && Double.valueOf(2).equals(AppSettings.of(file("Journal 日記")).mips), kind + "its settings");
		EditorFixture.equal(TTalk.pushCardList.get(TTalk.pushCardList.size() - 1).stackPath, TTalk.stackIdentityPath(stack.path), kind + "the card pushed");
		ScriptHistory.forgetAll();
		EditorFixture.equal(ScriptHistory.of(stack).saves.size(), 1, kind + "its script history");

		// refused
		Files.writeString(file("Taken").toPath(), "another file");
		for (String bad : new String[]{"Taken", "", "a/b", "a:b", ".hidden"}) {
			EditorFixture.check(type(bad, bad.length() % 2 == 1) != null, kind + "“" + bad + "” is refused");
			is("Journal 日記", kind + "after “" + bad + "”");
		}
		EditorFixture.equal(Files.readString(file("Taken").toPath()), "another file", kind + "the file that has the name");
		Files.delete(file("Taken").toPath());

		EditorFixture.equal(type("journal 日記", false), null, kind + "other letters' case, by leaving the field");
		is("journal 日記", kind + "its case");
		EditorFixture.edt(() -> EditorFixture.check(EditorFixture.undo(), kind + "a step of Undo"));
		is("Journal 日記", kind + "Undo");
		EditorFixture.edt(() -> EditorFixture.check(EditorFixture.undo(), kind + "another"));
		is("Diary", kind + "Undo again");
		EditorFixture.equal(files(), "Diary.hzb", kind + "the file is called as before");
		EditorFixture.edt(() -> EditorFixture.check(EditorFixture.redo(), kind + "Redo"));
		is("Journal 日記", kind + "Redo");
		save();
		EditorFixture.equal(files(), "Journal 日記.hzb", kind + "one file at the end");
		store.clearRecent();
		store.removeFromDock(file("Journal 日記"));
		if (packed) { StackBundle.discard(stack.file); Files.delete(file("Journal 日記").toPath()); }
	}

	static void size() throws Exception {
		int w = stack.width, h = stack.height;
		EditorFixture.edt(() -> AuthDialog.openAuthDialog(PCARD.pc, "stack", stack));
		SwingUtilities.invokeLater(() -> EditorFixture.button(AuthDialog.body, PCARD.pc.intl.getDialogText("Size…")).doClick());
		EditorFixture.until(() -> EditorFixture.window(AuthDialog.SizeDialog.class) != null, "the size window");
		JDialog size = EditorFixture.window(AuthDialog.SizeDialog.class);
		for (String[] bad : new String[][]{{"65536", "65536"}, {"100000", "100"}, {"9000", "9000"}, {"0", "300"}, {"-400", "-300"}, {"wide", "300"}, {"46341", "46341"}}) {
			String said = ResourceEditorsTest.told(() -> {
				try {
					EditorFixture.<JTextField>get(size, "widthField").setText(bad[0]);
					EditorFixture.<JTextField>get(size, "heightField").setText(bad[1]);
				} catch (Exception e) { throw new AssertionError(e); }
				EditorFixture.button(size, "OK").doClick();
			});
			EditorFixture.equal(said, PCARD.pc.intl.getDialogText("Illegal size."), bad[0] + " × " + bad[1]);
			EditorFixture.equal(stack.width + "×" + stack.height, w + "×" + h, bad[0] + " × " + bad[1] + " is not taken");
			EditorFixture.check(size.isShowing(), "the window stays, to put it right");
		}
		EditorFixture.edt(() -> {
			EditorFixture.<JTextField>get(size, "widthField").setText("1920");
			EditorFixture.<JTextField>get(size, "heightField").setText("1080");
			EditorFixture.button(size, "OK").doClick();
		});
		EditorFixture.equal(stack.width + "×" + stack.height + " " + size.isShowing(), "1920×1080 false", "a full HD card");
	}

	/** In the IDE: its header follows, and the button clicked to leave the field still gets the click. */
	static void ide() throws Exception {
		GIde.enabled = true;
		EditorFixture.edt(() -> { IdeTest.tool("Button"); IdeTest.tool("Browse"); IdeTest.tool("Button"); });
		EditorFixture.check(GIde.active, "the IDE is on");
		open("Ledger", true);
		EditorFixture.edt(() -> {
			AuthDialog.openAuthDialog(PCARD.pc, "stack", stack);
			EditorFixture.focus(name());
			name().setText("Accounts");
			var size = EditorFixture.button(AuthDialog.body, PCARD.pc.intl.getDialogText("Size…"));
			EditorFixture.focus(size); // (pressed there)
			EditorFixture.check(size.isShowing() && SwingUtilities.isDescendingFrom(size, AuthDialog.body), "the button is still there to be let go");
		});
		is("Accounts", "in the IDE");
		EditorFixture.until(() -> EditorFixture.<javax.swing.JLabel>get(GIde.class, "stackLabel").getText().equals("Accounts"), "the IDE's header");
	}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz.state.dir", Files.createTempDirectory("hz-name-state").toRealPath().toString());
		home = Files.createTempDirectory("hz-name").toRealPath().toFile();
		LauncherStore.enabled = true;
		EditorFixture.start(false, "English");
		stack = PCARD.pc.stack;
		if (stack.scriptList == null) stack.scriptList = new java.util.ArrayList<>();
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		EditorFixture.edt(() -> IdeTest.tool("Button"));
		run(true);
		run(false);
		size();
		ide();
		System.out.println("StackNameTest passed");
		Runtime.getRuntime().halt(0);
	}
}
