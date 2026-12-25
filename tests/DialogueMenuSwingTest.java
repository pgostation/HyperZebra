import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.ArrayList;
import javax.swing.JMenuBar;
import javax.swing.SwingUtilities;

/**
 * Objects &gt; New Dialogue Window in the desktop's card window (DIALOGUE-SPEC-ja.md §3.4): the panel with its parts is made
 * on the card and shown, Undo takes all of it away and Redo brings it back. Dialogue Flow… (§10) opens its window, which follows a saved
 * script. -Dout=<path> keeps pictures (<path>-with.png, -without.png, -flow.png).
 */
public class DialogueMenuSwingTest {
	private static PCARD frame;
	private static OStack stack;
	private static OCard card;
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static void create() throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		UiHost.set(new SwingUiHost()); Host.set(new SwingHost()); Platform.set(new JdkPlatform());
		frame = PCARD.pc = new PCARD(); HZ.setIntl(new International("en")); frame.intl = HZ.intl(); frame.setJMenuBar(new JMenuBar());
		stack = new OStack(frame); HZ.setStack(stack); stack.userLevel = 5; stack.createdByVersion = "3.0"; stack.scriptList = new ArrayList<>();
		stack.width = 512; stack.height = 342; stack.file = Files.createTempDirectory("dialogue-menu").resolve("_stack.xml").toFile();
		card = AuthoringUndoTest.setup(stack); stack.cdCacheList.add(card); stack.cardIdList.add(card.id); card.bitmapName = ""; card.bg.bitmapName = "";
		frame.toolbar = new GToolBar(frame);
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		frame.mainPane.setPreferredSize(new Dimension(Host.get().toPhysical(stack.width), Host.get().toPhysical(stack.height)));
		frame.add(frame.mainPane); frame.pack(); frame.setLocation(80, 100); frame.setVisible(true); OCard.reloadCurrentCard();
	}
	/** Chooses the item; the line it runs takes its turn on the script thread, so this waits for the parts it wants and the line's end
	 *  (the card window takes the new parts in last; an Undo before that would meet a window half made) */
	private static void menu(String item, String wanted, String what) throws Exception {
		Throwable[] failed = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> { try { GMenuBrowse.doMenu(item); } catch (Throwable t) { failed[0] = t; } });
		if (failed[0] != null) throw new AssertionError(item, failed[0]);
		for (long end = System.nanoTime() + 10_000_000_000L; !parts().equals(wanted) && System.nanoTime() < end; ) Thread.sleep(10);
		check(parts().equals(wanted), what + ": " + parts());
		for (long end = System.nanoTime() + 10_000_000_000L; !TTalk.idle && System.nanoTime() < end; ) Thread.sleep(10);
		check(TTalk.idle, item + ": the script thread is still at it");
		SwingUtilities.invokeAndWait(() -> { });
	}
	private static String parts() {
		OPanel p = card.panelNamed("Dialogue");
		return p == null ? "none " + card.btnList.size() + card.fldList.size() + card.shapeList.size() : p.members().size() + " " + card.btnList.size() + card.fldList.size() + card.shapeList.size();
	}
	/** The card window's dark pixels, once there are as many as wanted (the window takes its parts in a moment later) */
	private static int ink(int least, int most) throws Exception {
		int n = ink();
		for (long end = System.nanoTime() + 10_000_000_000L; (n < least || n > most) && System.nanoTime() < end; n = ink()) Thread.sleep(20);
		return n;
	}
	private static int ink() throws Exception {
		BufferedImage image = new BufferedImage(frame.mainPane.getWidth(), frame.mainPane.getHeight(), BufferedImage.TYPE_INT_RGB);
		SwingUtilities.invokeAndWait(() -> { Graphics2D g = image.createGraphics(); g.setColor(Color.WHITE); g.fillRect(0, 0, image.getWidth(), image.getHeight()); try { frame.mainPane.paint(g); } finally { g.dispose(); } });
		if (System.getProperty("out") != null) javax.imageio.ImageIO.write(image, "png", new java.io.File(System.getProperty("out") + (card.panelNamed("Dialogue") == null ? "-without.png" : "-with.png")));
		int dark = 0;
		for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) if ((image.getRGB(x, y) >> 8 & 255) < 128) dark++;
		return dark;
	}

	/** The flow window: a box a dialogue, the way between them; a script saved while it is open is read again */
	private static void flow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			card.setScript("on openCard\n  start dialogue \"gate\"\nend openCard\ndialogue \"gate\"\n  Guard: Halt.\n  choose\n    - Please\n      => inside\n    - Leave [cancel]\n  end choose\nend dialogue\ndialogue \"inside\"\n  : It is quiet.\nend dialogue");
			try { GMenuBrowse.doMenu("Dialogue Flow…"); } catch (Exception e) { throw new RuntimeException(e); }
		});
		SwingUtilities.invokeAndWait(() -> {
			check(DialogueFlowWindow.isOpen(), "the flow window is open");
			check(titles().equals("[gate, inside]"), "a box each: " + titles());
			DialogueFlowWindow.Box a = DialogueFlowWindow.view().boxes.get(0), b = DialogueFlowWindow.view().boxes.get(1);
			check(b.at.x > a.at.x + a.at.width, "the one it goes on to at its right");
			picture();
			card.setScript(String.join("\n", card.getScript()) + "\ndialogue \"garden\"\n  : Birds.\nend dialogue");
			DialogueFlowWindow.scriptSaved();
		});
		for (long end = System.nanoTime() + 10_000_000_000L; !titles().contains("garden") && System.nanoTime() < end; ) { Thread.sleep(10); SwingUtilities.invokeAndWait(() -> { }); }
		check(titles().equals("[gate, inside, garden]"), "read again once a script is saved: " + titles());
		SwingUtilities.invokeAndWait(() -> {
			SwingUtilities.getWindowAncestor(DialogueFlowWindow.view()).dispose();
			check(!DialogueFlowWindow.isOpen(), "closed");
			DialogueFlowWindow.scriptSaved();
			check(!DialogueFlowWindow.isOpen(), "a script saved then opens nothing");
		});
	}
	private static String titles() { return DialogueFlowWindow.view().boxes.stream().map(b -> b.title).toList().toString(); }
	private static void picture() {
		if (System.getProperty("out") == null) return;
		java.awt.Window w = SwingUtilities.getWindowAncestor(DialogueFlowWindow.view());
		BufferedImage image = new BufferedImage(w.getWidth(), w.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics(); w.paint(g); g.dispose();
		try { javax.imageio.ImageIO.write(image, "png", new java.io.File(System.getProperty("out") + "-flow.png")); } catch (java.io.IOException e) { throw new RuntimeException(e); }
	}

	public static void main(String[] args) throws Exception {
		if (java.awt.GraphicsEnvironment.isHeadless()) { System.out.println("TEST SKIPPED: no display"); return; }
		try {
			SwingUtilities.invokeAndWait(() -> { try { create(); } catch (Exception e) { throw new RuntimeException(e); } });
			if (!TTalk.talk.isAlive()) TTalk.talk.start();
			int empty = ink(0, 100);
			check(empty <= 100, "an empty card: " + empty);
			menu("New Dialogue Window", "9 531", "the box, the fields Name, Text and Next, four choices and the Face, all in the panel");
			int shown = ink(empty + 1000, 20_000);
			check(shown > empty + 1000 && shown < 20_000, "and they show: lines and letters, " + shown);
			menu("Undo", "none 000", "Undo takes all of it away");
			int left = ink(0, empty);
			check(left <= empty, "from the window too: " + left);
			menu("Redo", "9 531", "Redo brings it back");
			int again = ink(shown - 200, shown + 200);
			check(Math.abs(again - shown) <= 200, "as it was: " + again + " for " + shown);
			flow();
			System.out.println("DialogueMenuSwingTest: OK");
		} catch (Throwable t) {
			t.printStackTrace();
			System.exit(1);
		} finally {
			SwingUtilities.invokeAndWait(() -> { if (frame != null) frame.dispose(); });
		}
		System.exit(0);
	}
}
