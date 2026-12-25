import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Whole-image operations for scripts: imageFilter (a pixel script, TalkPixelScript), imageCombine, imageCreate, imageSize,
 * and the screen effects (the screenFilter and screenOverlay properties) that show the card through a pixel script
 * without changing the stack.
 * Images go in and out as image file data (TalkBinary: PNG out). A decoded picture is kept for the exact string it came
 * from or went out as, so a chain of calls, or the same sprite every frame, is not decoded again.
 */
final class TalkImage {
	private TalkImage() {}

	static final int MAX_SIDE = ImageWords.MAX_SIDE;
	static final long MAX_PIXELS = ImageWords.MAX_PIXELS;

	// ---- data <-> pictures ----

	/** The pictures of recent image data, by the identity of the string (a variable gives its own string back) */
	private static final int CACHE = 12;
	private static final String[] cachedData = new String[CACHE];
	private static final BufferedImage[] cachedImage = new BufferedImage[CACHE];
	private static int nextCache;

	private static synchronized BufferedImage cached(String data) {
		for(int i=0; i<CACHE; i++) if(cachedData[i] == data) return cachedImage[i];
		return null;
	}

	private static synchronized void remember(String data, BufferedImage image) {
		cachedData[nextCache] = data;
		cachedImage[nextCache] = image;
		nextCache = (nextCache + 1) % CACHE;
	}

	/** The picture in image data as TYPE_INT_ARGB, not to be changed (it may be shared through the cache) */
	static BufferedImage image(String data, String function) throws xTalkException {
		if(data == null || data.isEmpty()) throw new xTalkException("{0}: not image data (PNG, JPEG, GIF, BMP or PICT)", function);
		BufferedImage hit = cached(data);
		if(hit != null) return hit;
		BufferedImage read = TalkBinary.image(TalkBinary.bytes(data));
		if(read == null) throw new xTalkException("{0}: not image data (PNG, JPEG, GIF, BMP or PICT)", function);
		if((long)read.getWidth() * read.getHeight() > MAX_PIXELS) throw new xTalkException("{0}: the image is too large", function);
		BufferedImage argb = argb(read);
		remember(data, argb);
		return argb;
	}

	static BufferedImage argb(BufferedImage read) {
		if(read.getType() == BufferedImage.TYPE_INT_ARGB) return read;
		BufferedImage argb = new BufferedImage(read.getWidth(), read.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = argb.createGraphics();
		g.drawImage(read, 0, 0, null);
		g.dispose();
		return argb;
	}

	/** A TYPE_INT_ARGB copy no one else changes (for data(): it is kept with the data) */
	static BufferedImage ownCopy(BufferedImage img) {
		BufferedImage out = blank(img.getWidth(), img.getHeight());
		Graphics2D g = out.createGraphics();
		g.drawImage(img, 0, 0, null);
		g.dispose();
		return out;
	}

	/** PNG data of the picture (fast compression: these are often steps to the next call), remembered with it */
	static String data(BufferedImage image) throws xTalkException {
		// the web player's PNG writer (HzPng: RGB or RGBA, the Up filter, quick deflate): the same bytes on both, ~10x quicker
		// than ImageIO (640 x 480: 7.7 -> 1.2 ms, 400 KB -> 7 KB for a smooth picture) for an animation's frame each time
		int w = image.getWidth(), h = image.getHeight();
		int[] argb = image.getType() == BufferedImage.TYPE_INT_ARGB
			? (int[])image.getRaster().getDataElements(0, 0, w, h, null) // (a copy; the image stays managed)
			: image.getRGB(0, 0, w, h, null, 0, w);
		String data = TalkBinary.string(HzPng.encode(new HzImage(w, h, argb)));
		remember(data, image);
		return data;
	}

	/** A TYPE_INT_ARGB picture over these pixels, not copied (array pixels nobody changes: TalkPixels.lookup, a grid's cells
	 *  read at once) */
	static BufferedImage wrap(int w, int h, int[] argb) {
		java.awt.image.DirectColorModel cm = (java.awt.image.DirectColorModel)java.awt.image.ColorModel.getRGBdefault();
		java.awt.image.WritableRaster r = java.awt.image.Raster.createPackedRaster(new DataBufferInt(argb, w * h), w, h, w, cm.getMasks(), null);
		return new BufferedImage(cm, r, false, null);
	}

	private static int[] pixels(BufferedImage image) { return ((DataBufferInt)image.getRaster().getDataBuffer()).getData(); }

	private static BufferedImage blank(int w, int h) { return new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB); }

	private static BufferedImage copy(BufferedImage src) {
		BufferedImage out = blank(src.getWidth(), src.getHeight());
		System.arraycopy(pixels(src), 0, pixels(out), 0, src.getWidth() * src.getHeight());
		return out;
	}

	// ---- the functions ----

	/** imageFilter(data, script [, width, height]): the pixel script (TalkPixelScript) for every pixel of the result */
	static String imageFilter(String[] params) throws xTalkException {
		String usage = "imageFilter(data, \"put 255 - r into r\" [, width, height])";
		if(params == null || (params.length != 2 && params.length != 4)) throw new xTalkException("Wrong number of arguments for {0}: {1}", "imageFilter", usage);
		BufferedImage src = image(params[0], "imageFilter");
		TalkPixelScript script = TalkPixelScript.compile(params[1]);
		int w = src.getWidth(), h = src.getHeight();
		if(params.length == 4) {
			w = ImageWords.whole(params[2], "imageFilter"); h = ImageWords.whole(params[3], "imageFilter");
			if(w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE || (long)w*h > MAX_PIXELS) throw new xTalkException("imageCreate: the image is too large or empty: {0} x {1}", w, h);
		}
		return data(script.run(src, w, h, 1));
	}

	/** imageCombine(base, top [, x, y | "x,y" [, mode [, opacity]]]): top drawn on base with its top left at x,y */
	static String imageCombine(String[] params) throws xTalkException {
		if(params == null || params.length < 2 || params.length > 6) throw new xTalkException("Wrong number of arguments for {0}: {1}", "imageCombine", ImageWords.COMBINE_USAGE);
		BufferedImage base = image(params[0], "imageCombine"), top = image(params[1], "imageCombine");
		int[] place = new int[4];
		int blend = ImageWords.combineArguments(params, place);
		return data(combine(base, top, place[0], place[1], blend, place[2]));
	}

	static BufferedImage combine(BufferedImage base, BufferedImage top, int x, int y, int blend, int opacity) {
		BufferedImage out = copy(base);
		BufferedImage layer = blank(base.getWidth(), base.getHeight());
		// (its pixels as they are: drawImage rounds the colour of half-clear ones, and the browser player has no Graphics2D)
		ImageWords.place(pixels(top), top.getWidth(), top.getHeight(), pixels(layer), layer.getWidth(), layer.getHeight(), x, y);
		PaintLayers.blendOnto(out, layer, blend, opacity, null);
		return out;
	}

	/** imageCreate(width, height [, colour]): clear unless a colour is given */
	/** imageFilter, imageCombine, imageCreate or imageSize (UiHost.talkImage of the app and of the command line) */
	static String function(String function, String[] params) throws xTalkException {
		switch (function) {
			case "imageFilter": return imageFilter(params);
			case "imageCombine": return imageCombine(params);
			case "imageCreate": return imageCreate(params);
			default: return imageSize(params[0]);
		}
	}

	static String imageCreate(String[] params) throws xTalkException {
		if(params == null || params.length < 2 || params.length > 3) throw new xTalkException("Wrong number of arguments for {0}: {1}", "imageCreate", "imageCreate(width, height [, \"#FF0000\"])");
		int w = ImageWords.whole(params[0], "imageCreate"), h = ImageWords.whole(params[1], "imageCreate");
		if(w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE || (long)w*h > MAX_PIXELS) throw new xTalkException("imageCreate: the image is too large or empty: {0} x {1}", w, h);
		BufferedImage out = blank(w, h);
		if(params.length > 2 && !params[2].trim().isEmpty()) java.util.Arrays.fill(pixels(out), ImageWords.color(params[2].trim()));
		return data(out);
	}

	/** imageSize(data): "width,height" */
	static String imageSize(String data) throws xTalkException {
		BufferedImage img = image(data, "imageSize");
		return img.getWidth() + "," + img.getHeight();
	}

	// ---- screen effects ----

	/** set the screenFilter: the card window shows the card through this pixel script (nothing in the stack changes) */
	static volatile TalkPixelScript screenFilter;
	static volatile String screenFilterText = "";
	/** set the screenOverlay: a picture over the card window, its top left at the card's */
	static volatile BufferedImage screenOverlay;
	static volatile String screenOverlayData = "";

	static void setScreenFilter(String script) throws xTalkException {
		String t = script == null ? "" : script;
		screenFilter = t.trim().isEmpty() || t.trim().equalsIgnoreCase("none") ? null : TalkPixelScript.compile(t);
		screenFilterText = screenFilter == null ? "" : t;
		repaintCard();
	}

	static void setScreenOverlay(String data) throws xTalkException {
		BufferedImage decoded = data == null || data.isEmpty() ? null : image(data, "screenOverlay");
		PixelOverlay.current = null;
		screenOverlay = decoded; screenOverlayData = decoded == null ? "" : data;
		repaintCard();
	}

	/** Only an explicit read of the property needs image-file data. Normal presentation never calls data(). */
	static String screenOverlayData() throws xTalkException {
		PixelOverlay frame = PixelOverlay.of(HZ.stack());
		if (frame == null) return screenOverlayData;
		int w = Math.max(1, frame.x + frame.width), h = Math.max(1, frame.y + frame.height);
		if (w > MAX_SIDE || h > MAX_SIDE || (long)w * h > MAX_PIXELS) throw new xTalkException("screenOverlay: the image is too large");
		BufferedImage out = blank(w, h);
		Graphics2D g = out.createGraphics();
		try { drawPixelOverlay(g, frame, new java.awt.Rectangle(frame.x, frame.y, frame.width, frame.height)); }
		finally { g.dispose(); }
		return data(out);
	}

	static void presentPixels(PixelOverlay frame) {
		screenOverlay = null; screenOverlayData = "";
		PixelOverlay.current = frame;
		repaintCard();
	}

	/** Draw the original-size buffer into its destination rectangle; no enlarged bitmap is made. */
	static void paintPixelOverlay(java.awt.Graphics graphics) {
		PixelOverlay frame = PixelOverlay.of(HZ.stack());
		if (frame == null) return;
		Graphics2D g = (Graphics2D)graphics.create();
		try { drawPixelOverlay(g, frame, PCARD.toPhysical(frame.x, frame.y, frame.width, frame.height)); }
		finally { g.dispose(); }
	}

	private static void drawPixelOverlay(Graphics2D g, PixelOverlay frame, java.awt.Rectangle r) {
		BufferedImage image = (BufferedImage)frame.desktopImage;
		if (image == null) {
			image = wrap(frame.image.width, frame.image.height, frame.image.argb);
			frame.desktopImage = image;
		}
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(image, r.x, r.y, r.width, r.height, null);
	}

	/** A stack closes: the next one starts without them */
	static void resetScreen() {
		if(screenFilter == null && screenOverlay == null && PixelOverlay.current == null) return;
		PixelOverlay.current = null;
		screenFilter = null; screenFilterText = "";
		screenOverlay = null; screenOverlayData = "";
		repaintCard();
	}

	private static void repaintCard() {
		PCARD pc = PCARD.pc;
		if(pc != null && pc.mainPane != null) CardRepaintManager.repaintThroughLock(pc.mainPane);
	}

	/** The card window's picture through the screenFilter (GPaintPanel.paint); a script that fails (one that runs too long)
	 *  is dropped, as the card has to be drawn */
	static BufferedImage filterScreen(BufferedImage shown) {
		TalkPixelScript script = screenFilter;
		if(script == null) return shown;
		try { return script.run(shown, shown.getWidth(), shown.getHeight(), PCARD.scale()); }
		catch(xTalkException | RuntimeException e) {
			if(screenFilter == script) { screenFilter = null; screenFilterText = ""; }
			System.err.println("screenFilter: "+e.getMessage());
			return shown;
		}
	}

	/** export screen to <variable>: the card window as it looks, in card pixels */
	static BufferedImage screenImage() {
		final BufferedImage[] shot = new BufferedImage[1];
		PCARD.runOnEDT(() -> {
			PCARD pc = PCARD.pc;
			if(pc == null || pc.mainPane == null) return;
			int w = pc.mainPane.getWidth(), h = pc.mainPane.getHeight();
			if(w <= 0 || h <= 0) return;
			BufferedImage full = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = full.createGraphics();
			try { VEffect.paintCurrentPanel(g); }finally{ g.dispose(); }
			double s = PCARD.scale();
			if(s == 1) { shot[0] = full; return; }
			BufferedImage card = new BufferedImage(Math.max(1, (int)Math.round(w / s)), Math.max(1, (int)Math.round(h / s)), BufferedImage.TYPE_INT_ARGB);
			Graphics2D cg = card.createGraphics();
			cg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			cg.drawImage(full, 0, 0, card.getWidth(), card.getHeight(), null);
			cg.dispose();
			shot[0] = card;
		});
		return shot[0];
	}
}
