import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import javax.swing.*;

/**
 * The desktop's view of a card's 3D space across a go (3D-BASIC-SPEC-ja.md §9): a go builds the new card's views before it
 * becomes the current card, and a redraw asked meanwhile for the card being left (a torch's flame playing on it, a model its
 * last frame moved: Scene3DPart.repaint → PartViews.worldView) put that card's 3D view back into the emptied card pane. It
 * stayed over the new card until the next go: Starwell, going back and forth between two rooms, sometimes showed the room
 * left, seen from the new room's camera, over the hearts, or the title card's village round the hero.
 */
public class World3DCardChangeDesktopTest {
	static int checks;
	static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

	static PCARD frame; static OCard a, b;

	/** The card pane's views of 3D spaces (a card shows one: its own, with its background's nodes in it) */
	static java.util.List<OShape> worldViews() {
		java.util.List<OShape> out = new java.util.ArrayList<>();
		for (Component c : frame.mainPane.getComponents())
			if (c instanceof OShape.ShapeView v && Scene3DWorld.is(v.shape)) out.add(v.shape);
		return out;
	}
	static void edt(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }
	static void settle() throws Exception { for (int i = 0; i < 3; i++) edt(() -> {}); }

	static void setUp() throws Exception {
		frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4";
		File folder = Files.createTempDirectory("world3d-card-change-test").toFile();
		frame.stack.file = new File(folder, "_stack.xml");
		frame.stack.width = 480; frame.stack.height = 320;
		a = AuthoringUndoTest.setup(frame.stack);
		frame.stack.cdCacheList.add(a); frame.stack.cardIdList.add(a.id);
		b = new OCard(frame.stack); b.id = 2; b.bgid = a.bgid;
		frame.stack.cdCacheList.add(b); frame.stack.cardIdList.add(b.id);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		frame.mainPane.setPreferredSize(new Dimension(480 * (int) PCARD.scale(), 320 * (int) PCARD.scale()));
		frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		// each card its own model, the background a camera both cards see by (as a game's hero and camera)
		Scene3DWorld.newNode(a, ONode3D.MODEL).name = "Rock A";
		Scene3DWorld.newNode(b, ONode3D.MODEL).name = "Rock B";
		Scene3DWorld.newNode(a.bg, ONode3D.CAMERA).name = "Cam";
		OCard.reloadCurrentCard();
		a = frame.stack.curCard;
	}

	/** A go from the current card to another as TTalk's go does it, with the card being left asking to be drawn again on the EDT
	 *  after the pane was emptied (before the new card's views are in, and after) */
	static OCard go(OCard to) throws Exception {
		OStack st = frame.stack;
		OCard departing = st.curCard;
		HZ.lockedScreen = true;
		departing.removeData();
		if (departing.bg != null) departing.bg.removeData();
		departing.bg = null;
		edt(() -> PartViews.worldView(departing)); // (the pane is empty: the card being left is still the current card)
		OCard cd = OCard.getOCard(st, to.id, false);
		cd.bg = OBackground.getOBackground(st, cd, cd.bgid, false);
		cd.parent = cd.bg;
		edt(() -> PartViews.worldView(departing)); // (the new card's views are in, the current card not changed yet)
		st.curCard = cd;
		HZ.lockedScreen = false;
		settle();
		return cd;
	}

	static void run() throws Exception {
		edt(() -> { try { setUp(); } catch (Exception e) { throw new RuntimeException(e); } });
		settle();
		check(worldViews().equals(java.util.List.of(a.world3d)), "card 1 shows its own 3D space: " + worldViews());

		for (int i = 0; i < 3; i++) {
			b = go(b);
			check(worldViews().equals(java.util.List.of(b.world3d)), "after a go, only card 2's 3D space shows: " + worldViews());
			int z = frame.mainPane.getComponentZOrder(b.world3d.view), label = frame.mainPane.getComponentZOrder(b.bg.label);
			check(z >= 0 && z < label, "just in front of the background's picture");
			a = go(a);
			check(worldViews().equals(java.util.List.of(a.world3d)), "and back, only card 1's: " + worldViews());
		}

		// the current card's own redraw still puts its view in when it has none (its first node came)
		edt(() -> frame.mainPane.remove(a.world3d.view));
		edt(() -> PartViews.worldView(a));
		check(worldViews().equals(java.util.List.of(a.world3d)), "the current card's 3D view is put back in");
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			run();
			System.out.println("World3DCardChangeDesktopTest ok (" + checks + " checks)");
		} catch (Throwable e) {
			e.printStackTrace();
			System.exit(1);
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
		}
		System.exit(0);
	}
}
