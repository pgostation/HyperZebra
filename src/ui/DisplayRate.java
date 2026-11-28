import java.awt.DisplayMode;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;

/**
 * The refresh rate of the screen the card window is on, for the card's animation frames (AnimationDesktop), the merge window
 * of card repaints (CardRepaintManager) and the visual effects' frames (VEffect). A 120 or 144 Hz screen gets a frame at each
 * of its refreshes instead of the old fixed 16 ms timer's 60. Asked again at most twice a second, so moving the window to
 * another screen or changing the screen's mode is followed. -Dhz.fps=N chooses the rate.
 */
final class DisplayRate {
	private DisplayRate() {}
	static final int FALLBACK = 60;
	private static final Integer CHOSEN = Integer.getInteger("hz.fps");
	private static volatile int rate = FALLBACK;
	private static volatile long checkedAt = Long.MIN_VALUE / 2;

	/** Refreshes a second of the card window's screen (30-240). */
	static int hz() {
		if (CHOSEN != null && CHOSEN > 0) return clamp(CHOSEN);
		long now = System.nanoTime();
		if (now - checkedAt >= 500_000_000L) { checkedAt = now; rate = detect(); }
		return rate;
	}

	/** The time between two refreshes. */
	static long periodNanos() { return 1_000_000_000L / hz(); }

	private static int detect() {
		try {
			if (GraphicsEnvironment.isHeadless()) return FALLBACK;
			GraphicsDevice device = null;
			GraphicsConfiguration gc = PCARD.pc != null ? PCARD.pc.getGraphicsConfiguration() : null;
			if (gc != null) device = gc.getDevice();
			if (device == null) device = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
			int r = device.getDisplayMode().getRefreshRate();
			return r == DisplayMode.REFRESH_RATE_UNKNOWN || r <= 0 ? FALLBACK : clamp(r);
		} catch (Throwable t) { return FALLBACK; }
	}

	private static int clamp(int r) { return Math.max(30, Math.min(240, r)); }
}
