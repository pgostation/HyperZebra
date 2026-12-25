/**
 * The screenFilter and screenOverlay properties where the core draws the card (the browser player, hz; the app's are
 * TalkImage's): the card shown through a pixel script, then a picture over it, nothing in the stack changed. They belong to
 * the stack that set them and end when it closes.
 */
final class CardScreen {
	private CardScreen() {}

	private static OStack stack;
	private static Pixels.Program filter;
	private static String filterText = "", overlayData = "";
	private static HzImage overlay;

	static boolean active(OStack st) { return (filter != null || overlay != null) && st != null && st == stack; }

	/** set the screenFilter / screenOverlay: a script or data that is wrong is an error, and what was set stays */
	static void set(String property, String value) throws xTalkException {
		OStack st = HZ.stack();
		if (property.equals("screenfilter")) {
			String t = value == null ? "" : value;
			Pixels.Program p = t.trim().isEmpty() || t.trim().equalsIgnoreCase("none") ? null : Pixels.compileImage(t);
			own(st);
			filter = p; filterText = p == null ? "" : t;
		} else {
			HzImage img = value == null || value.isEmpty() ? null : ImageWords.image(value, "screenOverlay");
			own(st);
			PixelOverlay.current = null;
			overlay = img; overlayData = img == null ? "" : value;
		}
		UiHost.get().repaintCardPane();
	}

	/** What another stack left is not this one's */
	private static void own(OStack st) { if (stack != st) { clear(); stack = st; } }

	private static void clear() { stack = null; filter = null; filterText = ""; overlay = null; overlayData = ""; }

	/** import overlay from pixels takes the picture's place */
	static void overlayReplaced() { overlay = null; overlayData = ""; }

	static String get(String property) {
		if (property.equals("screenfilter")) return stack == HZ.stack() ? filterText : "";
		PixelOverlay frame = PixelOverlay.of(HZ.stack());
		if (frame == null) return stack == HZ.stack() ? overlayData : "";
		// (the pixels a script put there, as image data: made only when it is asked for)
		int w = Math.max(1, frame.x + frame.width), h = Math.max(1, frame.y + frame.height);
		if (w > ImageWords.MAX_SIDE || h > ImageWords.MAX_SIDE || (long) w * h > ImageWords.MAX_PIXELS) return "";
		if (frame.x == 0 && frame.y == 0 && frame.width == frame.image.width && frame.height == frame.image.height) return ImageWords.data(frame.image);
		Gfx g = UiHost.get().exportCanvas(w, h);
		if (g == null) return "";
		g.drawImage(frame.image, frame.x, frame.y, frame.width, frame.height, true);
		return ImageWords.data(new HzImage(w, h, g.getPixels(0, 0, w, h)));
	}

	static void stackClosing(OStack st) {
		if (stack == st) clear();
		if (PixelOverlay.current != null && PixelOverlay.current.stack == st) PixelOverlay.current = null;
	}

	/** After the card and all over it are drawn on g: through the filter, then the picture at the card's top left. A filter that
	 *  fails (one that runs too long) is dropped, as the card has to be drawn */
	static void paint(Gfx g, OStack st) {
		if (!active(st)) return;
		if (g instanceof FrameKey key) key.screenFilter(filter == null ? 0 : filterText.hashCode() * 31L + filterText.length());
		else if (filter != null) {
			int w = g.width(), h = g.height();
			int[] out = new int[w * h];
			try {
				filter.runImage(g.getPixels(0, 0, w, h), w, h, out, w, h, 1, () -> false);
				g.putPixels(out, 0, 0, w, h);
			} catch (xTalkException e) {
				filter = null; filterText = "";
				System.err.println("screenFilter: " + e.getMessage());
			}
		}
		if (overlay != null) g.drawImage(overlay, 0, 0);
	}
}
