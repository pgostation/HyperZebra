/** A transient, immutable pixel frame. Placement and scaling belong to the renderer, not to an encoded image. */
final class PixelOverlay {
	static volatile PixelOverlay current;
	final OStack stack;
	final HzImage image;
	final int x, y, width, height;
	/** The desktop's BufferedImage wrapper (no pixel copy), made on first paint. */
	volatile Object desktopImage;
	PixelOverlay(HzImage image, int x, int y, int width, int height) {
		this.stack = HZ.stack(); this.image = image;
		this.x = x; this.y = y; this.width = width; this.height = height;
	}
	static PixelOverlay of(OStack stack) {
		PixelOverlay frame = current;
		return frame != null && frame.stack == stack ? frame : null;
	}
}
