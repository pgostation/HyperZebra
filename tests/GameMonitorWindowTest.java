import java.awt.Color;
import java.awt.Dimension;
import java.awt.Window;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

/**
 * Go > Game Monitor… (SAVE-INSPECT-SPEC-ja.md §4.2): counting runs while the window is open; its table lists the handlers
 * (most time first, with their calls and object), the graph a bar per step, the sound channels a row each while there are any; "Show over the card" draws the line at the card's
 * top right; closing stops the counting.
 */
public class GameMonitorWindowTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		try { run(); System.out.println("GameMonitorWindowTest: OK"); }
		catch (Throwable e) { e.printStackTrace(); System.exit(1); }
		finally { SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) w.dispose(); }); }
		System.exit(0);
	}

	static void run() throws Exception {
		Path dir = Files.createTempDirectory("game-monitor-test");
		SwingUtilities.invokeAndWait(() -> { try {
			PCARD frame = new PCARD(); PCARD.pc = frame;
			frame.intl = new International("English");
			frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
			frame.stack = new OStack(frame); frame.stack.createdByVersion = "3.0"; frame.stack.name = "Game";
			HZ.setStack(frame.stack);
			File folder = dir.resolve("Game.hzb").toFile(); folder.mkdirs();
			frame.stack.file = new File(folder, "_stack.xml");
			frame.stack.width = 320; frame.stack.height = 200;
			OCard card = AuthoringUndoTest.setup(frame.stack);
			frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
			frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
			frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
			frame.toolbar = new GToolBar(frame);
			frame.mainPane.setPreferredSize(new Dimension(320, 200));
			frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		} catch (Exception e) { throw new RuntimeException(e); } });
		JMenuItem[] item = {null};
		SwingUtilities.invokeAndWait(() -> item[0] = GMenu.searchMenuItem(PCARD.pc.menu.mb, "Go", "Game Monitor…"));
		check(item[0] != null, "Go has Game Monitor…");
		check(!GameStats.on, "nothing counted before");
		SwingUtilities.invokeAndWait(() -> GameMonitorWindow.openWindow(PCARD.pc));
		check(GameStats.monitorOpen() && GameStats.on && GameStats.handlers, "counting while open");
		// a few steps and handlers, as the game loop and TTalk count them
		OCard card = PCARD.pc.stack.curCard;
		for (int i = 0; i < 5; i++) {
			GameStats.stepBegins();
			GameStats.mark(GameStats.INPUT);
			GameStats.enter(card, "stepFrame"); GameStats.enter(card, "work"); GameStats.exit(); GameStats.exit();
			GameStats.mark(GameStats.STEP);
			GameStats.stepEnds();
		}
		SwingUtilities.invokeAndWait(GameMonitorWindow::refresh);
		DefaultTableModel rows = field("rows");
		check(rows.getRowCount() == 2, "two handlers: " + rows.getRowCount());
		check(rows.getValueAt(0, 1).equals("stepFrame") && rows.getValueAt(0, 2).equals(5L), "stepFrame first, 5 calls: " + rows.getValueAt(0, 1) + " " + rows.getValueAt(0, 2));
		check(String.valueOf(rows.getValueAt(0, 0)).startsWith("card"), "its object: " + rows.getValueAt(0, 0));
		GameMonitorWindow.Graph graph = field("graph");
		check(graph.steps.length == 5, "five bars: " + graph.steps.length);
		// the sound channels (SOUND-MIXER-SPEC-ja.md §9): none yet; then a row each, the level as it sounds now
		DefaultTableModel channels = field("channels");
		javax.swing.JScrollPane pane = field("channelPane");
		check(channels.getRowCount() == 0 && !pane.isVisible(), "no channel used: no list");
		SoundChannels.of("Music").setProperty("volume", "40");
		SoundChannels.of("Voice").setProperty("muted", "true");
		SwingUtilities.invokeAndWait(GameMonitorWindow::refresh);
		check(channels.getRowCount() == 2 && pane.isVisible(), "two channels: " + channels.getRowCount());
		check(channels.getValueAt(0, 0).equals("Music") && channels.getValueAt(0, 1).equals("40") && channels.getValueAt(0, 2).equals(0.0) && channels.getValueAt(0, 3).equals("0"),
			"its volume, nothing playing: " + channels.getDataVector());
		check(channels.getValueAt(1, 1).equals("100 (muted)"), "a muted one: " + channels.getValueAt(1, 1));
		SwingUtilities.invokeAndWait(() -> {}); // (laid out by an event of its own, after the look)
		check(pane.getHeight() > 0 && ((JDialog) field("window")).isShowing(), "shown in the window: " + pane.getBounds() + " " + ((JDialog) field("window")).isShowing());
		SoundChannels.close();
		SwingUtilities.invokeAndWait(GameMonitorWindow::refresh);
		check(channels.getRowCount() == 0 && !pane.isVisible(), "the stack closed: none");
		JCheckBox overlay = field("overlay");
		SwingUtilities.invokeAndWait(overlay::doClick);
		check(GameStats.showing(), "Show over the card");
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(320, 200, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		SwingUtilities.invokeAndWait(() -> { java.awt.Graphics2D g = image.createGraphics(); PCARD.pc.mainPane.paint(g); g.dispose(); });
		int dark = 0;
		for (int x = 200; x < 316; x++) for (int y = 4; y < 20; y++) if ((image.getRGB(x, y) & 0xFF) < 0x80) dark++;
		check(dark > 50, "the line drawn at the card's top right: " + dark);
		SwingUtilities.invokeAndWait(overlay::doClick);
		check(!GameStats.showing(), "and taken away");
		JDialog window = field("window");
		SwingUtilities.invokeAndWait(() -> window.setVisible(false));
		SwingUtilities.invokeAndWait(() -> {});
		check(!GameStats.monitorOpen() && !GameStats.on, "closed: nothing counted");
	}

	@SuppressWarnings("unchecked")
	private static <T> T field(String name) throws Exception {
		java.lang.reflect.Field f = GameMonitorWindow.class.getDeclaredField(name);
		f.setAccessible(true);
		return (T) f.get(null);
	}
}
