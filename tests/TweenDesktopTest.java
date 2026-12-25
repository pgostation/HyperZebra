import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import javax.swing.*;

/**
 * Tweens on the desktop (TWEEN-SPEC-ja.md §7.2), with a real card window, script thread and clock: on a plain card a button's
 * view goes across in many steps and its tweenDone comes, the value is the model's and the view's; the same while a handler
 * waits (wait until not the tweening of …) and in a loop without a wait; a sprite on a card whose game loop ticks; the script
 * thread is idle again, with nothing more to wake for.
 */
public class TweenDesktopTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static OCard card; static OButton b; static PCARD frame;

	static void open() throws Exception {
		frame = new PCARD(); PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
		frame.stack = new OStack(frame); frame.stack.createdByVersion = "2.4"; frame.stack.compatText = "hz1";
		frame.stack.file = new File(Files.createTempDirectory("tween-desktop-test").toFile(), "_stack.xml");
		frame.stack.width = 480; frame.stack.height = 320;
		frame.stack.pauseWhenInactive = false; // (the tweens stand still while another test's window is in front: GameLoop.inactive)
		card = AuthoringUndoTest.setup(frame.stack);
		frame.stack.cdCacheList.add(card); frame.stack.cardIdList.add(card.id);
		b = new OButton(card, 1); b.name = "Sign"; b.left = 20; b.top = 20; b.width = 60; b.height = 20; b.style = 1;
		AuthoringUndoTest.add(card, b);
		frame.menu = new GMenu(frame, 0); frame.paintMenu = new GMenu(frame, 1);
		frame.setJMenuBar(new JMenuBar()); GMenu.menuUpdate(frame.menu.mb);
		frame.toolbar = new GToolBar(frame);
		frame.mainPane.setPreferredSize(new Dimension((int) (480 * PCARD.scale()), (int) (320 * PCARD.scale())));
		frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
		OCard.reloadCurrentCard();
		card = frame.stack.curCard;
		card.setScript("on slide\nglobal gDone\nput empty into gDone\ntween the loc of card button \"Sign\" to 350,230 in 0.6 seconds as \"slide\"\nend slide\n"
			+ "on tweenDone n, p\nglobal gDone\nput n & \":\" & p & \";\" after gDone\nend tweenDone\n"
			+ "on slideAndWait\nglobal gSaw\nput empty into gSaw\ntween the loc of card button \"Sign\" to 50,30 in 0.5 seconds\nwait until not the tweening of card button \"Sign\"\nput the loc of card button \"Sign\" into gSaw\nend slideAndWait\n"
			+ "on slideAndSpin\nglobal gSaw\nput empty into gSaw\ntween the loc of card button \"Sign\" to 200,100 in 0.3 seconds\nrepeat while the tweening of card button \"Sign\"\nend repeat\nput the loc of card button \"Sign\" into gSaw\nend slideAndSpin\n"
			+ "on fly\nglobal gDone\nput empty into gDone\ncreate sprite \"Bird\"\nset the loc of sprite \"Bird\" to 10,10\ntween the loc of sprite \"Bird\" to 400,200 in 0.5 seconds as \"fly\"\nend fly");
	}
	static String global(String name) { return CorePlayerTest.global(name); }
	static void send(String message) { TTalk.CallMessage(message, card); }
	static void waitFor(String what, java.util.function.BooleanSupplier ok) throws InterruptedException {
		for (long end = System.nanoTime() + 10_000_000_000L; !ok.getAsBoolean(); Thread.sleep(2)) check(System.nanoTime() < end, "waited 10 seconds for " + what);
	}
	/** The places the button's view was seen at until the condition holds (looked at on the event thread) */
	static Set<Point> seen(String what, java.util.function.BooleanSupplier ok) throws Exception {
		Set<Point> at = new LinkedHashSet<>();
		for (long end = System.nanoTime() + 10_000_000_000L; !ok.getAsBoolean(); Thread.sleep(4)) {
			SwingUtilities.invokeAndWait(() -> at.add(b.getComponent().getLocation()));
			check(System.nanoTime() < end, "waited 10 seconds for " + what);
		}
		return at;
	}

	public static void main(String[] args) throws Exception {
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { open(); } catch (Exception e) { throw new RuntimeException(e); } });
			for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> {}); // (what the card's building put off)
			if (!TTalk.talk.isAlive()) TTalk.talk.start();

			check(!GameLoop.drives(card), "a plain card");
			long t0 = System.nanoTime();
			send("slide");
			Set<Point> at = seen("slide's tweenDone", () -> global("gDone").contains("slide"));
			double took = (System.nanoTime() - t0) / 1e9;
			check(at.size() >= 10, "the view goes across in many steps: " + at.size());
			check(took >= 0.59, "in its time: " + took);
			check(global("gDone").equals("slide:loc;") && b.left + b.width / 2 == 350 && b.top + b.height / 2 == 230, "there, told once: " + global("gDone") + " " + b.left + "," + b.top);
			Point[] view = new Point[1];
			SwingUtilities.invokeAndWait(() -> view[0] = b.getComponent().getLocation());
			Point end = view[0];
			check(Math.abs(end.x - b.left * PCARD.scale()) <= 4 * PCARD.scale() && Math.abs(end.y - b.top * PCARD.scale()) <= 4 * PCARD.scale(), "the view is where the model is: " + end);

			send("slideAndWait");
			at = seen("the handler that waits", () -> !global("gSaw").isEmpty());
			check(global("gSaw").equals("50,30") && at.size() >= 8, "it goes on while the handler waits: " + global("gSaw") + " " + at.size());
			send("slideAndSpin");
			waitFor("the loop without a wait", () -> !global("gSaw").isEmpty() && !global("gSaw").equals("50,30"));
			check(global("gSaw").equals("200,100"), "a loop without a wait ends with the tween: " + global("gSaw"));

			send("fly");
			Set<Double> xs = new HashSet<>();
			waitFor("the sprite's tweenDone", () -> { if (card.sprites != null && !card.sprites.isEmpty()) xs.add(card.sprites.get(0).x); return global("gDone").contains("fly"); });
			OSprite s = card.sprites.get(0);
			check(s.x == 400 && s.y == 200 && xs.size() >= 8, "the sprite flew: " + s.x + "," + s.y + " in " + xs.size());
			waitFor("idle", () -> TTalk.idle);
			check(Tweens.none(), "nothing left going on");
			System.out.println("TweenDesktopTest: OK");
			System.exit(0);
		} catch (Throwable e) {
			e.printStackTrace();
			System.exit(1);
		}
	}
}
