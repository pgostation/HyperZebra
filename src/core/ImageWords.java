import java.util.Locale;
import java.util.Map;

/**
 * imageFilter, imageCombine, imageCreate and imageSize without AWT (the browser player; UiHost.talkImage), on the core's own
 * pictures. The app and hz have them in TalkImage, on Java's images; the reading of colours and numbers is this class's for
 * both, and the data that comes out is the same (HzPng, PaintLayers' and HzLayers' blending, TalkPixelScript).
 */
final class ImageWords {
	private ImageWords() {}

	static final int MAX_SIDE = 16384;
	static final long MAX_PIXELS = 50_000_000L;

	// ---- data <-> pictures ----

	/** The pictures of recent image data, by the identity of the string (a variable gives its own string back): a chain of calls,
	 *  or the same sprite every frame, is not decoded again. Few pixels are kept: a page's memory is small */
	private static final int CACHE = 12;
	private static final long CACHE_PIXELS = 4_000_000L;
	private static final java.util.ArrayDeque<Object[]> cache = new java.util.ArrayDeque<>();

	private static HzImage cached(String data) {
		for (Object[] e : cache) if (e[0] == data) return (HzImage) e[1];
		return null;
	}

	/** The picture is kept with its data (nobody changes its pixels) */
	static void remember(String data, HzImage image) {
		cache.addFirst(new Object[] {data, image});
		long pixels = 0; int n = 0;
		for (java.util.Iterator<Object[]> i = cache.iterator(); i.hasNext(); ) {
			pixels += ((HzImage) i.next()[1]).argb.length;
			if (++n > 1 && (n > CACHE || pixels > CACHE_PIXELS)) i.remove();
		}
	}

	/** The picture in image data, not to be changed (it may be shared). An array of pixels itself (imageToArray's form) is taken
	 *  as it is, without PNG between */
	static HzImage image(String data, String function) throws xTalkException {
		HzImage hit = data == null ? null : cached(data);
		if (hit != null) return hit;
		HzImage img = data == null || data.isEmpty() ? null : PlayerUiHost.decodeImageData(TalkBinary.bytes(data));
		if (img == null || img.width <= 0 || img.height <= 0) throw new xTalkException("{0}: not image data (PNG, JPEG, GIF, BMP or PICT)", function);
		if ((long) img.width * img.height > MAX_PIXELS) throw new xTalkException("{0}: the image is too large", function);
		remember(data, img);
		return img;
	}

	/** PNG data of the picture, remembered with it */
	static String data(HzImage image) {
		String data = TalkBinary.string(HzPng.encode(image));
		remember(data, image);
		return data;
	}

	// ---- the functions ----

	/** @param stop asked now and then in long work: true ends it (Command-period) */
	static String function(String function, String[] params, java.util.function.BooleanSupplier stop) throws xTalkException {
		switch (function) {
			case "imageFilter": return imageFilter(params, stop);
			case "imageCombine": return imageCombine(params);
			case "imageCreate": return imageCreate(params);
			default: { HzImage img = image(params[0], "imageSize"); return img.width + "," + img.height; }
		}
	}

	/** imageFilter(data, script [, width, height]): the pixel script (TalkPixelScript) for every pixel of the result */
	private static String imageFilter(String[] params, java.util.function.BooleanSupplier stop) throws xTalkException {
		if (params == null || (params.length != 2 && params.length != 4))
			throw new xTalkException("Wrong number of arguments for {0}: {1}", "imageFilter", "imageFilter(data, \"put 255 - r into r\" [, width, height])");
		HzImage src = image(params[0], "imageFilter");
		Pixels.Program script = Pixels.compileImage(params[1]);
		int w = src.width, h = src.height;
		if (params.length == 4) {
			w = whole(params[2], "imageFilter"); h = whole(params[3], "imageFilter");
			checkSize(w, h);
		}
		HzImage out = new HzImage(w, h);
		script.runImage(src.argb, src.width, src.height, out.argb, w, h, 1, stop);
		return data(out);
	}

	static final String COMBINE_USAGE = "imageCombine(base, top [, x, y [, \"multiply\" [, 50]]])";

	/** imageCombine(base, top [, x, y | "x,y" [, mode [, opacity]]]): top drawn on base with its top left at x,y */
	private static String imageCombine(String[] params) throws xTalkException {
		if (params == null || params.length < 2 || params.length > 6) throw new xTalkException("Wrong number of arguments for {0}: {1}", "imageCombine", COMBINE_USAGE);
		HzImage base = image(params[0], "imageCombine"), top = image(params[1], "imageCombine");
		int[] place = new int[4];
		int blend = combineArguments(params, place);
		HzImage out = new HzImage(base.width, base.height, base.argb.clone()), layer = new HzImage(base.width, base.height);
		place(top.argb, top.width, top.height, layer.argb, base.width, base.height, place[0], place[1]);
		HzLayers.blendOnto(out, layer, blend, place[2], null);
		return data(out);
	}

	/** top's pixels as they are into the clear layer, its top left at x, y */
	static void place(int[] top, int tw, int th, int[] layer, int w, int h, int x, int y) {
		int x0 = Math.max(0, x), x1 = (int) Math.min(w, (long) x + tw);
		if (x1 <= x0) return;
		for (int row = 0; row < th; row++) {
			long to = (long) y + row;
			if (to >= 0 && to < h) System.arraycopy(top, row * tw + x0 - x, layer, (int) to * w + x0, x1 - x0);
		}
	}

	/** Reads imageCombine's place, mode and opacity: x, y and opacity into place; the blend mode is returned */
	static int combineArguments(String[] params, int[] place) throws xTalkException {
		int i = 2;
		if (i < params.length) {
			if (params[i].contains(",")) {
				String[] p = params[i].split(",");
				if (p.length != 2) throw new xTalkException("Wrong number of arguments for {0}: {1}", "imageCombine", COMBINE_USAGE);
				place[0] = whole(p[0], "imageCombine"); place[1] = whole(p[1], "imageCombine");
				i++;
			} else {
				if (i + 1 >= params.length) throw new xTalkException("Wrong number of arguments for {0}: {1}", "imageCombine", COMBINE_USAGE);
				place[0] = whole(params[i], "imageCombine"); place[1] = whole(params[i + 1], "imageCombine");
				i += 2;
			}
		}
		String mode = i < params.length ? params[i++].trim() : "normal";
		place[2] = i < params.length ? Math.max(0, Math.min(100, whole(params[i], "imageCombine"))) : 100;
		return blend(mode);
	}

	static int blend(String mode) throws xTalkException {
		int blend = mode.isEmpty() || mode.equalsIgnoreCase("normal") ? PaintLayer.NORMAL : PaintLayer.parseBlend(mode);
		if (blend < 0 || mode.equalsIgnoreCase("blend")) throw new xTalkException("imageCombine: unknown mode {0} (normal, add, subtract, multiply, screen, darken, lighten, difference, hue, color, saturation, luminosity)", mode);
		return blend;
	}

	/** imageCreate(width, height [, colour]): clear unless a colour is given */
	private static String imageCreate(String[] params) throws xTalkException {
		if (params == null || params.length < 2 || params.length > 3) throw new xTalkException("Wrong number of arguments for {0}: {1}", "imageCreate", "imageCreate(width, height [, \"#FF0000\"])");
		int w = whole(params[0], "imageCreate"), h = whole(params[1], "imageCreate");
		checkSize(w, h);
		HzImage out = new HzImage(w, h);
		if (params.length > 2 && !params[2].trim().isEmpty()) java.util.Arrays.fill(out.argb, color(params[2].trim()));
		return data(out);
	}

	static void checkSize(int w, int h) throws xTalkException {
		if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE || (long) w * h > MAX_PIXELS) throw new xTalkException("imageCreate: the image is too large or empty: {0} x {1}", w, h);
	}

	static int whole(String s, String function) throws xTalkException {
		try { return (int) Math.round(Double.parseDouble(s.trim())); }
		catch (NumberFormatException e) { throw new xTalkException("{0}: a number is required here: {1}", function, s); }
	}

	private static int c255(double v) { return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5); }

	// ---- colours ----

	private static final Map<String, Integer> NAMES = Map.ofEntries(
		Map.entry("black", 0xFF000000), Map.entry("white", 0xFFFFFFFF), Map.entry("red", 0xFFFF0000), Map.entry("green", 0xFF00FF00),
		Map.entry("blue", 0xFF0000FF), Map.entry("yellow", 0xFFFFFF00), Map.entry("cyan", 0xFF00FFFF), Map.entry("magenta", 0xFFFF00FF),
		Map.entry("gray", 0xFF808080), Map.entry("grey", 0xFF808080), Map.entry("orange", 0xFFFF8000), Map.entry("purple", 0xFF800080),
		Map.entry("pink", 0xFFFFC0CB), Map.entry("brown", 0xFF8B4513), Map.entry("transparent", 0x00000000), Map.entry("clear", 0x00000000));

	/** #RGB, #RRGGBB, #RRGGBBAA, a name, or "r,g,b[,a]" (0-255) as ARGB */
	static int color(String s) throws xTalkException {
		String t = s.trim().toLowerCase(Locale.ROOT);
		Integer named = NAMES.get(t);
		if (named != null) return named;
		if (t.startsWith("#")) {
			String h = t.substring(1);
			try {
				if (h.length() == 3) { int v = Integer.parseInt(h, 16); return 0xFF000000 | ((v >> 8 & 15) * 17) << 16 | ((v >> 4 & 15) * 17) << 8 | (v & 15) * 17; }
				if (h.length() == 6) return 0xFF000000 | Integer.parseInt(h, 16);
				if (h.length() == 8) { long v = Long.parseLong(h, 16); return (int) ((v & 0xFF) << 24 | v >>> 8); }
			} catch (NumberFormatException e) { /* below */ }
		}
		String[] p = t.split(",");
		if (p.length == 3 || p.length == 4) {
			try {
				int r = c255(Double.parseDouble(p[0].trim())), g = c255(Double.parseDouble(p[1].trim())), b = c255(Double.parseDouble(p[2].trim()));
				int a = p.length == 4 ? c255(Double.parseDouble(p[3].trim())) : 255;
				return a << 24 | r << 16 | g << 8 | b;
			} catch (NumberFormatException e) { /* below */ }
		}
		throw new xTalkException("Not a colour: {0} (a name, #RRGGBB or r,g,b)", s);
	}

	// ---- arrayToImage's formats ----

	/** The pixels as image file data: png, jpeg, gif or bmp (the last two characters of a name already checked). JPEG and BMP have
	 *  no transparency: on white, as the app writes them */
	static byte[] encode(HzImage img, String format) throws xTalkException {
		int w = img.width, h = img.height;
		if (format.equals("png")) return HzPng.encode(img);
		if (format.equals("gif")) {
			try {
				java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
				GifWriter gif = new GifWriter(out, w, h, 1);
				gif.frame(img.argb, 0);
				gif.finish(0);
				return out.toByteArray();
			} catch (java.io.IOException | IllegalArgumentException e) { throw new xTalkException("arrayToImage: cannot write {0}", format); }
		}
		int[] rgb = new int[img.argb.length];
		for (int i = 0; i < rgb.length; i++) {
			int c = img.argb[i], a = c >>> 24, white = 255 * (255 - a);
			rgb[i] = a == 255 ? c : 0xFF000000 | ((c >> 16 & 255) * a + white + 127) / 255 << 16 | ((c >> 8 & 255) * a + white + 127) / 255 << 8 | ((c & 255) * a + white + 127) / 255;
		}
		try { return format.equals("bmp") ? HzBmp.encode(rgb, w, h) : JpegEncoder.encode(rgb, w, h, 0.75f); }
		catch (ArithmeticException | IllegalArgumentException e) { throw new xTalkException("arrayToImage: cannot write {0}", format); }
	}
}
