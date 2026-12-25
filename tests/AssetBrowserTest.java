import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

/**
 * The import window for asset packages (ENGINE-ASSETS-SPEC-ja.md §8) in the card window: File has Import Game Assets…; the
 * window lists the package's files with their licences, ticks what can come in, cannot tick a file whose licence keeps it
 * out (E10) until its licence is changed, and Import takes the ticked files into the card's 3D space and shows the report.
 */
public class AssetBrowserTest {
	static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }

	static List<Component> all(Container c) {
		List<Component> out = new ArrayList<>();
		for (Component k : c.getComponents()) { out.add(k); if (k instanceof Container kc) out.addAll(all(kc)); }
		return out;
	}
	static <T> T find(Container c, Class<T> type) { for (Component k : all(c)) if (type.isInstance(k)) return type.cast(k); return null; }
	static JButton button(Container c, String text) { for (Component k : all(c)) if (k instanceof JButton b && text.equals(b.getText())) return b; return null; }

	/** The first shown window of that class, waited for */
	static <T extends Window> T waitFor(Class<T> type, java.util.function.Predicate<T> ok) throws Exception {
		for (int i = 0; i < 400; i++) {
			Object[] found = {null};
			SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) if (type.isInstance(w) && w.isShowing() && ok.test(type.cast(w))) found[0] = w; });
			if (found[0] != null) return type.cast(found[0]);
			Thread.sleep(25);
		}
		throw new AssertionError("no " + type.getSimpleName() + " came");
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			run();
			System.out.println("AssetBrowserTest ok");
		} catch (Throwable e) {
			e.printStackTrace();
			System.exit(1);
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
		}
		System.exit(0);
	}

	static void run() throws Exception {
		Path dir = Files.createTempDirectory("asset-browser-test");
		SwingUtilities.invokeAndWait(() -> { try {
			PCARD frame = new PCARD(); PCARD.pc = frame;
			frame.intl = new International("English");
			frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
			frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
			File folder = dir.resolve("Stack.hzb").toFile();
			folder.mkdirs();
			frame.stack.file = new File(folder, "_stack.xml");
			frame.stack.width = 480; frame.stack.height = 320;
			if (frame.stack.rsrc == null) frame.stack.rsrc = new Rsrc(frame.stack);
			OCard card = AuthoringUndoTest.setup(frame.stack);
			card.pict = new BufferedImage(480, 320, BufferedImage.TYPE_INT_ARGB);
			card.bg.pict = new BufferedImage(480, 320, BufferedImage.TYPE_INT_ARGB);
			frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
			frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
			frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
			frame.toolbar = new GToolBar(frame);
			frame.mainPane.setPreferredSize(new Dimension(480 * (int) PCARD.scale(), 320 * (int) PCARD.scale()));
			frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
			OCard.reloadCurrentCard();
		} catch (Exception e) { throw new RuntimeException(e); } });
		JMenuItem[] item = {null};
		SwingUtilities.invokeAndWait(() -> item[0] = GMenu.searchMenuItem(PCARD.pc.menu.mb, "File", "Import Game Assets…"));
		check(item[0] != null, "File has Import Game Assets…");

		// a pack: a CC0 voxel model, and a picture whose read-me forbids redistributing the material
		Path pack = dir.resolve("pack");
		Files.createDirectories(pack.resolve("free"));
		Files.createDirectories(pack.resolve("banned"));
		Files.writeString(pack.resolve("free/LICENSE.txt"), "CC0 1.0 Universal\n");
		Files.write(pack.resolve("free/crate.vox"), EngineAssetsTest.vox(true));
		Files.writeString(pack.resolve("banned/readme.txt"), "素材そのものの再配布は禁止です。", StandardCharsets.UTF_8);
		Files.write(pack.resolve("banned/coin.png"), EngineAssetsTest.png(0xffffcc00));

		SwingUtilities.invokeLater(() -> AssetBrowser.open(pack.toFile()));
		AssetBrowser b = waitFor(AssetBrowser.class, w -> true);
		JTable[] table = {null};
		SwingUtilities.invokeAndWait(() -> table[0] = find(b.getContentPane(), JTable.class));
		JTable t = table[0];
		String[] seen = new String[4];
		SwingUtilities.invokeAndWait(() -> {
			check(t.getRowCount() == 2, "two files listed: " + t.getRowCount());
			for (int r = 0; r < 2; r++) {
				String path = (String) t.getValueAt(r, 1);
				if (path.endsWith("crate.vox")) { seen[0] = String.valueOf(t.getValueAt(r, 0)); seen[1] = (String) t.getValueAt(r, 3); }
				if (path.endsWith("coin.png")) {
					seen[2] = String.valueOf(t.getValueAt(r, 0)); seen[3] = (String) t.getValueAt(r, 5);
					check(!t.isCellEditable(r, 0), "the banned picture cannot be ticked");
				}
			}
		});
		check("true".equals(seen[0]) && "CC0-1.0".equals(seen[1]), "the CC0 model is ticked: " + seen[0] + " " + seen[1]);
		check("false".equals(seen[2]) && seen[3].contains("keeps it out"), "the banned picture is not: " + seen[2] + " " + seen[3]);

		SwingUtilities.invokeLater(() -> button(b.getContentPane(), "Import").doClick());
		JDialog report = waitFor(JDialog.class, d -> d != b && "Import Game Assets".equals(d.getTitle()) && !(d instanceof AssetBrowser));
		String[] text = {null};
		SwingUtilities.invokeAndWait(() -> { JTextArea a = find(report.getContentPane(), JTextArea.class); text[0] = a == null ? null : a.getText(); });
		check(text[0] != null && text[0].contains("crate.vox") && text[0].contains("model3D \"crate\""), "the report: " + text[0]);
		SwingUtilities.invokeAndWait(report::dispose);
		Thread.sleep(100);
		ONode3D[] crate = {null};
		SwingUtilities.invokeAndWait(() -> {
			Scene3DPart world = Scene3DWorld.of(PCARD.pc.stack.curCard, false);
			if (world != null) for (ONode3D n : world.nodes) if (n.name.equals("crate")) crate[0] = n;
		});
		check(crate[0] != null && crate[0].asset.matches("assets/3d/[0-9a-f]{64}\\.glb"), "the model is in the card's 3D space");
		check(PCARD.pc.stack.rsrc.findByNameAll("coin", "ICON") == null, "the banned picture was not taken in");
		AssetLedger led = AssetLedger.of(PCARD.pc.stack, false);
		check(led != null && led.rows.size() == 1 && led.rows.get(0).license.equals("CC0-1.0"), "one ledger row, CC0");
	}
}
