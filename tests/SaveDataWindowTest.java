import java.awt.Color;
import java.awt.Dimension;
import java.awt.Window;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JDialog;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

/**
 * The desktop's Save Data window (SAVE-INSPECT-SPEC-ja.md §3.3): File has "Save Data…"; the window lists the slots of the stack's
 * saveId (newest first, with the version and size) and lists them again after one is deleted from outside. Saves go to a
 * temporary folder (hz.saves.dir).
 */
public class SaveDataWindowTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		try { run(); System.out.println("SaveDataWindowTest: OK"); }
		catch (Throwable e) { e.printStackTrace(); System.exit(1); }
		finally { SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) w.dispose(); }); }
		System.exit(0);
	}

	static void run() throws Exception {
		Path dir = Files.createTempDirectory("save-window-test");
		System.setProperty("hz.saves.dir", dir.resolve("Saves").toString());
		SwingUtilities.invokeAndWait(() -> { try {
			PCARD frame = new PCARD(); PCARD.pc = frame;
			frame.intl = new International("English");
			frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
			frame.stack = new OStack(frame); frame.stack.createdByVersion = "3.0"; frame.stack.name = "Game";
			HZ.setStack(frame.stack);
			File folder = dir.resolve("Game.hzb").toFile(); folder.mkdirs();
			frame.stack.file = new File(folder, "_stack.xml");
			frame.stack.width = 320; frame.stack.height = 200;
			frame.stack.saveId = "window-test";
			OCard card = AuthoringUndoTest.setup(frame.stack);
			frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
			frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
			frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
			frame.toolbar = new GToolBar(frame);
			frame.mainPane.setPreferredSize(new Dimension(320, 200));
			frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		} catch (Exception e) { throw new RuntimeException(e); } });
		JMenuItem[] item = {null};
		SwingUtilities.invokeAndWait(() -> item[0] = GMenu.searchMenuItem(PCARD.pc.menu.mb, "File", "Save Data…"));
		check(item[0] != null, "File has Save Data…");

		check(SaveData.Files.write("window-test", "1", "{\"format\":1,\"version\":1,\"saved\":1000,\"values\":{\"best\":\"5\"}}"), "slot 1 written");
		check(SaveData.Files.write("window-test", "2", "{\"format\":1,\"version\":3,\"saved\":2000,\"values\":{\"best\":\"9\"}}"), "slot 2 written");
		SwingUtilities.invokeAndWait(() -> SaveDataWindow.openWindow(PCARD.pc));
		DefaultTableModel rows = field("rows");
		JDialog window = field("window");
		check(window.isVisible(), "the window is shown");
		check(rows.getRowCount() == 2 && rows.getValueAt(0, 0).equals("2") && rows.getValueAt(0, 2).equals("3"), "two slots, newest first: " + rows.getRowCount() + " " + rows.getValueAt(0, 0));
		check(String.valueOf(rows.getValueAt(1, 3)).endsWith(" B"), "a size: " + rows.getValueAt(1, 3));
		SaveData.deleteOutside("window-test", "2");
		SwingUtilities.invokeAndWait(SaveDataWindow::refresh);
		check(rows.getRowCount() == 1 && rows.getValueAt(0, 0).equals("1"), "listed again after a delete: " + rows.getRowCount());
	}

	@SuppressWarnings("unchecked")
	private static <T> T field(String name) throws Exception {
		java.lang.reflect.Field f = SaveDataWindow.class.getDeclaredField(name);
		f.setAccessible(true);
		return (T) f.get(null);
	}
}
