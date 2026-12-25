import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import javax.swing.*;

/**
 * walk2D on the desktop (PATHFINDING-2D-SPEC-ja.md §7.2), with a real card window, script thread and clock: a click on a tile
 * board sends the sprite there round the wall, never into it, in the time its way takes; walkEnd2D comes once; the same while a
 * handler waits and in a loop without a wait; the script thread is idle again, with nothing more to wake for.
 */
public class Walk2DDesktopTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static OCard card; static PCARD frame;

	static void open() throws Exception {
		frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4"; frame.stack.compatText = "hz1";
		frame.stack.file = new File(Files.createTempDirectory("walk2d-desktop-test").toFile(), "_stack.xml");
		frame.stack.width = 480; frame.stack.height = 320;
		frame.stack.setScript(""); // (a stack whose script is not read ends the path of a function's call: stageLoc)
		frame.stack.pauseWhenInactive = false; // (they stand still while another test's window is in front: GameLoop.inactive)
		card = AuthoringUndoTest.setup(frame.stack);
		frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		frame.mainPane.setPreferredSize(new Dimension((int) (480 * PCARD.scale()), (int) (320 * PCARD.scale())));
		frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		BufferedImage pic = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		for (int k = 0; k < 256; k++) pic.setRGB(k % 16, k / 16, 0xFF404040);
		MediaImport.addIcon(frame.stack.rsrc, "Tiles", pic, 5000);
		OCard.reloadCurrentCard();
		card = frame.stack.curCard;
		// a wall at x 240 to 256 from the top down to y 256
		card.setScript("on board\nglobal gReady\ncreate tileset2D \"T\" from picture \"Tiles\" with size 16,16\ncreate tileLayer2D \"G\" with tileset2D \"T\" size 30,20\n"
			+ "set the solid of tile 1 of tileset2D \"T\" to true\nset the tile of cells 15,0 to 15,15 of tileLayer2D \"G\" to 1\n"
			+ "create sprite \"Cat\"\nset the width of sprite \"Cat\" to 14\nset the height of sprite \"Cat\" to 14\nset the loc of sprite \"Cat\" to 100,100\n"
			+ "set the walkSpeed of sprite \"Cat\" to 600\nput \"yes\" into gReady\nend board\n"
			+ "on mouseUp\nglobal gWent\nput the clickLoc into gWent\nwalk2D sprite \"Cat\" to stageLoc(the clickLoc)\nend mouseUp\n"
			+ "on walkEnd2D there\nglobal gEnds\nput there & \";\" after gEnds\nend walkEnd2D\n"
			+ "on goAndWait\nglobal gSaw\nput empty into gSaw\nwalk2D sprite \"Cat\" to 100,100\nwait until not the walking of sprite \"Cat\"\nput the loc of sprite \"Cat\" into gSaw\nend goAndWait\n"
			+ "on goAndSpin\nglobal gSaw\nput empty into gSaw\nwalk2D sprite \"Cat\" to 200,100\nrepeat while the walking of sprite \"Cat\"\nend repeat\nput the loc of sprite \"Cat\" into gSaw\nend goAndSpin");
	}
	static String global(String name) { String v = CorePlayerTest.global(name); return v == null ? "" : v; }
	static void send(String message) { TTalk.CallMessage(message, card); }
	static void waitFor(String what, java.util.function.BooleanSupplier ok) throws InterruptedException {
		for (long end = System.nanoTime() + 10_000_000_000L; !ok.getAsBoolean(); Thread.sleep(2)) check(System.nanoTime() < end, "waited 10 seconds for " + what);
	}
	static void mouse(int id, int x, int y) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Point p = SwingUtilities.convertPoint(frame.mainPane, (int) (x * PCARD.scale()), (int) (y * PCARD.scale()), frame);
			frame.dispatchEvent(new MouseEvent(frame, id, System.currentTimeMillis(), id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0, p.x, p.y, 1, false, MouseEvent.BUTTON1));
		});
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { open(); } catch (Exception e) { throw new RuntimeException(e); } });
			for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> {}); // (what the card's building put off)
			if (!TTalk.talk.isAlive()) TTalk.talk.start();
			send("board");
			waitFor("the board", () -> global("gReady").equals("yes"));
			OSprite cat = card.sprites.get(0);

			// a click on the other side of the wall
			long t0 = System.nanoTime();
			mouse(MouseEvent.MOUSE_PRESSED, 400, 100);
			mouse(MouseEvent.MOUSE_RELEASED, 400, 100);
			Set<Double> xs = new HashSet<>();
			boolean[] inWall = {false};
			waitFor("walkEnd2D after a click", () -> {
				double x = cat.x, y = cat.y; // (two reads while the script thread moves it: the wall's own edges are left out)
				xs.add(x);
				if (x > 237 && x < 259 && y < 250) inWall[0] = true;
				return !global("gEnds").isEmpty();
			});
			double took = (System.nanoTime() - t0) / 1e9, straight = Math.hypot(150, 163) + Math.hypot(150, 163);
			check(global("gWent").equals("400,100"), "the click: " + global("gWent"));
			check(cat.x == 400 && cat.y == 100, "there: " + cat.x + "," + cat.y);
			check(!inWall[0], "never in the wall");
			check(took >= straight / 600 * 0.98 && took < straight / 600 + 2, "in the time of its way: " + took + " of " + straight / 600);
			check(xs.size() >= 10, "in many steps: " + xs.size());
			Thread.sleep(100);
			check(global("gEnds").equals("true;"), "told once: " + global("gEnds"));

			send("goAndWait");
			waitFor("the handler that waits", () -> !global("gSaw").isEmpty());
			check(global("gSaw").equals("100,100"), "it goes on while a handler waits: " + global("gSaw"));
			send("goAndSpin");
			waitFor("the loop without a wait", () -> global("gSaw").startsWith("200"));
			check(global("gSaw").equals("200,100"), "a loop without a wait ends with the walk: " + global("gSaw"));
			waitFor("idle", () -> TTalk.idle);
			check(Walk2D.none(), "nobody walks");
			long steps = GameLoop.frameCount();
			Thread.sleep(300);
			check(GameLoop.frameCount() - steps <= 1, "and nothing steps: " + (GameLoop.frameCount() - steps));
			System.out.println("Walk2DDesktopTest: OK");
			System.exit(0);
		} catch (Throwable e) {
			e.printStackTrace();
			System.exit(1);
		}
	}
}
