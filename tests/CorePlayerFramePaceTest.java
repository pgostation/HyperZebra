import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 3DCar (PgColorX) in the browser player: a button held down sends mouseStillDown at every turn without a pause, and each
 * turn drew and sent a frame - thousands a second in the browser, whose card canvas then came empty (BEGIN held over the
 * external's picture: the card black or gone). PlayerLoop draws a frame at most every FRAME_PACE when no input came, and the
 * pending one when that time is up. Also CardWindow68k.fillSameColour: the card's own colour inside an external's drawing is
 * drawing (the BEGIN button's frame and name showed through PgColorX's black screen as faint outlines), a large area the
 * external left alone stays clear.
 */
public class CorePlayerFramePaceTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		fillSameColour();
		Path dir = Files.createTempDirectory("hzplayerpace");
		Path stack = dir.resolve("Pace.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OCard cd = HZ.stack().curCard;
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton b = cd.btnList.get(cd.btnList.size() - 1);
		check(b.getAutoHilite(), "a new button hilites itself");
		int x = b.left + b.width / 2, y = b.top + b.height / 2;
		sim.nanosPerLook = 1_000_000L; // a millisecond at each look at the input
		sim.turns(5);
		// held down: mouseStillDown at every turn, frames at most every 16 ms
		sim.mouseX = x; sim.mouseY = y; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, x, y, 0, 0, 0, 1});
		sim.turns(2);
		check(CardRenderer.pressed == b, "the button shows pressed");
		long t0 = sim.now; int f0 = sim.frames, turns = 0;
		while (sim.now - t0 < 400_000_000L && turns < 100_000) { sim.turns(1); turns++; }
		int frames = sim.frames - f0;
		long ms = (sim.now - t0) / 1_000_000L;
		check(turns > 100, "mouseStillDown keeps the loop turning: " + turns + " turns");
		// (the card the same all along: no frame at all since FrameKey, MONOKLOCK - at most one a second, PlayerLoop.draw)
		check(frames <= ms / 16 + 2, frames + " frames in " + ms + " ms (" + turns + " turns) while held");
		// let go: drawn unpressed at once
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, x, y, 0, 0, 0, 1});
		int f1 = sim.frames;
		sim.turns(1);
		check(CardRenderer.pressed == null && sim.frames > f1, "the release is drawn at once");
		// a message that changes the card, sent right after a frame: drawn when the 16 ms are up, not left for later
		sim.turns(20);
		int[] before = new int[1];
		sim.image.getRGB(x, b.top + 2, 1, 1, before, 0, 1);
		sim.typed = "set the hilite of last button to true";
		sim.events.add(new int[]{PlayerHost.MESSAGE_BOX, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(1);
		long t1 = sim.now;
		while (sim.now - t1 < 40_000_000L) sim.turns(1);
		int[] px = new int[1];
		sim.image.getRGB(x, b.top + 2, 1, 1, px, 0, 1);
		check(b.getHilite() && px[0] != before[0], "the hilite drawn within a frame's time: " + Integer.toHexString(before[0]) + " -> " + Integer.toHexString(px[0]));
		System.out.println("CorePlayerFramePaceTest OK");
		System.exit(0);
	}

	/** CardWindow68k.fillSameColour on a black screen drawn over a white card with a black frame and a clear corner */
	static void fillSameColour() {
		int w = 40, h = 20;
		int[] argb = new int[w * h], rgb = new int[w * h];
		boolean[] same = new boolean[w * h];
		// the external made all of it black but the left 12 columns, which it left as the card (white)
		// the card had a black frame at row 10 (x 14..35) and a black 2x2 dot at 20,4: drawn black there too, so "the same"
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
			int i = y * w + x;
			boolean left = x < 12, cardBlack = y == 10 && x >= 14 && x <= 35 || (x == 20 || x == 21) && (y == 4 || y == 5);
			rgb[i] = left ? 0xFFFFFF : 0;
			if (left || cardBlack) same[i] = true; else argb[i] = 0xFF000000;
		}
		CardWindow68k.fillSameColour(argb, rgb, same, w, h);
		check(argb[10 * w + 25] == 0xFF000000, "the frame's pixel inside the drawing is drawing");
		check(argb[4 * w + 20] == 0xFF000000 && argb[5 * w + 21] == 0xFF000000, "the dot inside the drawing is drawing");
		check(argb[10 * w + 11] == 0xFFFFFFFF, "the clear area's pixel next to the drawing is drawing");
		check(argb[10 * w + 5] == 0 && argb[0] == 0 && argb[19 * w + 9] == 0, "the clear area stays clear");
	}
}
