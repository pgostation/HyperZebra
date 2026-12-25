import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * The image words without AWT (ImageWords, HzBmp, CardScreen: the browser player, and in part hz) against the app's: imageCreate,
 * imageSize, imageFilter and imageCombine give the same data and the same errors as TalkImage; GIF and BMP are read as
 * ImageIO reads them; arrayToImage's four formats are read back by ImageIO; the screenFilter and screenOverlay are drawn over
 * the card, refused when wrong, and gone with their stack; a rectangle made a bezier keeps its outline.
 */
public class CorePlayerImageTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	interface Call { String run() throws Exception; }
	static String said(Call c) { try { return c.run(); } catch (xTalkException e) { return "error " + e.getMessage().replaceAll("at the pixel \\d+,\\d+", "at a pixel"); } catch (Exception e) { throw new AssertionError(e); } }

	static int same;
	/** both say the same of these parameters, data or error */
	static String both(String function, String... params) {
		String app = said(() -> TalkImage.function(function, params)), core = said(() -> ImageWords.function(function, params, () -> false));
		if (function.equals("imageCombine") && !app.equals(core) && !app.startsWith("error") && !core.startsWith("error")) {
			// (normal at 100 is Java's own drawing in the app, which rounds in another way: one step at most, by how solid the pixel is)
			HzImage a = PlayerUiHost.decodeImageData(TalkBinary.bytes(app)), b = PlayerUiHost.decodeImageData(TalkBinary.bytes(core));
			String mode = params.length > 4 ? params[4] : params.length > 3 ? params[3] : "";
			check(!mode.matches("add|subtract|multiply|screen|darken|lighten|difference|hue|color|saturation|luminosity"), "the mode " + mode + " is the same to the bit");
			for (int i = 0; i < a.argb.length; i++) {
				int p = a.argb[i], q = b.argb[i];
				check(Math.abs((p >>> 24) - (q >>> 24)) <= 1, "alpha");
				for (int s = 0; s < 24; s += 8) check(Math.abs((p >> s & 255) * (p >>> 24) - (q >> s & 255) * (q >>> 24)) <= 510, "a colour of a normal combination: " + Integer.toHexString(p) + " " + Integer.toHexString(q));
			}
			same++;
			return core;
		}
		check(app.equals(core), function + " " + java.util.Arrays.toString(java.util.Arrays.stream(params == null ? new String[0] : params).map(p -> p.length() > 60 ? p.length() + " characters" : p).toArray())
			+ ": " + brief(app) + " in the app, " + brief(core) + " in the player");
		same++;
		return core;
	}
	static String brief(String s) { return s.startsWith("error") ? s : s.length() + " characters"; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerimages"), folder = dir.resolve("Images.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		// --web <folder>: a stack exported for the web that tools/wasm-core/web-parity.cjs drives in Chrome
		if (args.length == 2 && args[0].equals("--web")) {
			OStack st = HZ.stack();
			st.setScript(""); st.curCard.setScript(""); if (st.curCard.bg != null) st.curCard.bg.setScript("");
			st.curCard.btnList.clear(); st.curCard.fldList.clear(); st.curCard.partsList.clear();
			OButton go = new OButton(st.curCard, st.curCard.newPartId());
			go.name = "Go"; go.style = 2; go.showName = true; go.left = 20; go.top = 40; go.width = 80; go.height = 24; go.bgColor = java.awt.Color.WHITE;
			st.curCard.btnList.add(go); st.curCard.partsList.add(go);
			go.setScript("on mouseUp\n global gURL, gLog\n open URL gURL\n put \"opened \" & the result & return after gLog\nend mouseUp");
			Extensions.declare(st, Extensions.PIXELS, true);
			st.saveXML = XMLwrite.withoutAutosave(st);
			check(st.saveXML.saveStackNow(), "save the Web fixture");
			WebExport.export(st, new java.io.File("build/wasm-core/web-player"), new java.io.File(args[1]));
			System.exit(0);
		}
		functions();
		formats();
		scripts(sim);
		screen(sim);
		System.out.println("CorePlayerImageTest passed (" + same + " calls the same as the app)");
		System.exit(0);
	}

	static BufferedImage picture(int w, int h, boolean alpha) {
		BufferedImage b = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
		java.util.Random r = new java.util.Random(7);
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
			b.setRGB(x, y, (alpha ? (x * 255 / Math.max(1, w - 1)) << 24 : 0xFF000000) | (x * 7 & 255) << 16 | (y * 11 & 255) << 8 | r.nextInt(256));
		return b;
	}
	static byte[] file(BufferedImage b, String format) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		check(ImageIO.write(b, format, out), "ImageIO writes " + format);
		return out.toByteArray();
	}

	static void functions() throws Exception {
		for (String[] p : new String[][] {{"3", "2"}, {"3", "2", ""}, {"3.4", " 2 ", "red"}, {"4", "4", "#F80"}, {"4", "4", "#12345678"}, {"4", "4", "10,20,300,128"}, {"4", "4", "Clear"},
				{"0", "2"}, {"-1", "2"}, {"20000", "1"}, {"16384", "16384"}, {"x", "2"}, {"2", "2", "#GGG"}, {"2", "2", "nocolour"}, {"2", "2", "1,2"}, {"2"}, {"1", "2", "red", "4"}, null})
			both("imageCreate", p);
		String base = TalkBinary.string(file(picture(37, 23, false), "png")), top = TalkBinary.string(file(picture(20, 30, true), "png")), clear = both("imageCreate", "16", "9", "0,0,255,100");
		both("imageSize", base); both("imageSize", clear); both("imageSize", ""); both("imageSize", "not an image at all"); both("imageSize", base.substring(0, 60));
		for (String script : new String[] {"put 255 - r into r", "put lum(x, y) into r\nput r into g; put r into b", "get pixel x + 3 * sin(y / 4), y", "put a / 2 into a",
				"repeat with i = -1 to 1\nadd red(x + i, y) to t\nend repeat\nput t / 3 into r", "if x > w / 2 then put 0 into b else put 255 into b",
				"put scale * 40 into r; put width into g; put height into b", "nonsense here", "repeat\nend repeat", "", "put time into r"}) {
			both("imageFilter", base, script); both("imageFilter", clear, script);
			both("imageFilter", base, script, "50", "11");
		}
		both("imageFilter", base, "put 1 into r", "5"); both("imageFilter", base); both("imageFilter", base, "put 1 into r", "0", "5"); both("imageFilter", "junk", "put 1 into r");
		String[] modes = {"normal", "add", "subtract", "multiply", "screen", "darken", "lighten", "difference", "hue", "color", "saturation", "luminosity", "Copy", "blend", "wrong", ""};
		for (String mode : modes) { both("imageCombine", base, top, "5", "-4", mode); both("imageCombine", clear, top, "0,0", mode, "40"); both("imageCombine", top, clear, "-3,8", mode); }
		both("imageCombine", base, top); both("imageCombine", base, top, "100", "100"); both("imageCombine", base, top, "-100", "-100"); both("imageCombine", base, top, "2147483600", "0");
		both("imageCombine", base, top, "1"); both("imageCombine", base, top, "1,2,3"); both("imageCombine", base, top, "a,b"); both("imageCombine", base, top, "1", "1", "add", "900");
		both("imageCombine", base); both("imageCombine", base, "junk");
		// a filter that is stopped (Command-period)
		String stopped = said(() -> ImageWords.function("imageFilter", new String[] {base, "put 1 into r"}, () -> true));
		check(stopped.contains("interrupted"), "a stopped filter: " + brief(stopped));
	}

	static void formats() throws Exception {
		// GIF and BMP as ImageIO writes them, read by the core
		for (int[] size : new int[][] {{1, 1}, {7, 5}, {64, 33}}) {
			BufferedImage rgb = picture(size[0], size[1], false);
			equal(HzBmp.decode(file(rgb, "bmp")), ImageIO.read(new ByteArrayInputStream(file(rgb, "bmp"))), "a 24-bit BMP");
			// (not TYPE_BYTE_GRAY: Java reads a grey palette as linear light, not the file's own values)
			for (int type : new int[] {BufferedImage.TYPE_BYTE_BINARY, BufferedImage.TYPE_BYTE_INDEXED, BufferedImage.TYPE_USHORT_565_RGB, BufferedImage.TYPE_USHORT_555_RGB}) {
				BufferedImage b = new BufferedImage(size[0], size[1], type);
				b.createGraphics().drawImage(rgb, 0, 0, null);
				byte[] bmp = file(b, "bmp");
				equal(HzBmp.decode(bmp), ImageIO.read(new ByteArrayInputStream(bmp)), "a BMP of type " + type);
				if (type == BufferedImage.TYPE_BYTE_INDEXED) {
					byte[] gif = file(b, "gif");
					equal(PlayerUiHost.decodeImageData(gif), ImageIO.read(new ByteArrayInputStream(gif)), "a GIF");
					var writer = ImageIO.getImageWritersByFormatName("bmp").next();
					var param = writer.getDefaultWriteParam();
					param.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT); param.setCompressionType("BI_RLE8");
					ByteArrayOutputStream out = new ByteArrayOutputStream();
					try (var stream = ImageIO.createImageOutputStream(out)) { writer.setOutput(stream); writer.write(null, new javax.imageio.IIOImage(b, null, null), param); }
					equal(HzBmp.decode(out.toByteArray()), ImageIO.read(new ByteArrayInputStream(out.toByteArray())), "an RLE8 BMP");
				}
			}
		}
		// broken data is no picture, and no crash
		for (String format : new String[] {"bmp", "gif"}) {
			byte[] whole = file(picture(20, 10, false), format);
			java.util.Random r = new java.util.Random(3);
			for (int n = 0; n < whole.length; n += 7) PlayerUiHost.decodeImageData(java.util.Arrays.copyOf(whole, n));
			for (int k = 0; k < 2000; k++) { byte[] b = whole.clone(); for (int i = 0; i < 3; i++) b[r.nextInt(Math.min(60, b.length))] = (byte) r.nextInt(256); if (small(b, format)) PlayerUiHost.decodeImageData(b); }
		}
	}
	/** (a header that asks for a huge picture is not a crash, only slow) */
	static boolean small(byte[] b, String format) {
		int at = format.equals("bmp") ? 18 : 6, w = format.equals("bmp") ? i32(b, 18) : (b[6] & 255 | (b[7] & 255) << 8), h = format.equals("bmp") ? i32(b, 22) : (b[8] & 255 | (b[9] & 255) << 8);
		return Math.abs((long) w * h) < 1_000_000;
	}
	static int i32(byte[] b, int at) { return b[at] & 255 | (b[at + 1] & 255) << 8 | (b[at + 2] & 255) << 16 | b[at + 3] << 24; }

	static void equal(HzImage got, BufferedImage want, String what) { near(got, want, 0, what); }
	static void near(HzImage got, BufferedImage want, int off, String what) {
		check(got != null, what + " is read");
		check(got.width == want.getWidth() && got.height == want.getHeight(), what + "'s size");
		for (int y = 0; y < got.height; y++) for (int x = 0; x < got.width; x++) {
			int a = got.get(x, y), b = want.getRGB(x, y);
			for (int s = 0; s < 32; s += 8) check(Math.abs((a >> s & 255) - (b >> s & 255)) <= off, what + " at " + x + "," + y + ": " + Integer.toHexString(a) + " for " + Integer.toHexString(b));
		}
	}

	static void run(PlayerSim sim, String script) { CorePlayerTest.msg(sim, script); }

	static void scripts(PlayerSim sim) throws Exception {
		// arrayToImage's formats in the player: read back by ImageIO and by the player itself
		for (String format : new String[] {"png", "jpeg", "jpg", "gif", "bmp"}) {
			run(sim, "global gA, gB, gC\nput imageToArray(imageCreate(8, 6, \"200,40,60\")) into px\nput arrayToImage(px, \"" + format + "\") into gA\nput imageSize(gA) into gB\nput item 1 of px[1][1] into gC");
			check(CorePlayerTest.global("gB").equals("8,6"), format + " made and measured: " + CorePlayerTest.global("gB"));
			BufferedImage b = ImageIO.read(new ByteArrayInputStream(TalkBinary.bytes(CorePlayerTest.global("gA"))));
			check(b != null && b.getWidth() == 8, "ImageIO reads the " + format);
			int c = b.getRGB(3, 3);
			check(Math.abs((c >> 16 & 255) - 200) <= 3 && Math.abs((c >> 8 & 255) - 40) <= 3 && Math.abs((c & 255) - 60) <= 3, "its colour: " + Integer.toHexString(c));
		}
		// clear pixels: kept by GIF, white in JPEG and BMP
		run(sim, "global gA, gB\nput imageToArray(imageCreate(4, 4)) into px\nput arrayToImage(px, \"gif\") into gA\nput arrayToImage(px, \"bmp\") into gB");
		check(PlayerUiHost.decodeImageData(TalkBinary.bytes(CorePlayerTest.global("gA"))).get(1, 1) >>> 24 == 0, "a GIF's clear pixel");
		check(PlayerUiHost.decodeImageData(TalkBinary.bytes(CorePlayerTest.global("gB"))).get(1, 1) == 0xFFFFFFFF, "a BMP's");
		// a rectangle made a path keeps its outline (the player lost it: nothing was drawn)
		OCard cd = HZ.stack().curCard;
		OShape shape = OShape.create(cd, 9001, "rectangle");
		shape.width = 80; shape.height = 40;
		cd.shapeList.add(shape);
		run(sim, "set the kind of card shape id 9001 to \"bezier\"");
		check(shape.kind.equals("bezier") && shape.pathData.length() > 10, "the outline of a rectangle made a bezier: " + shape.kind + " " + shape.pathData + sim.dialogs + sim.posts);
		cd.shapeList.remove(shape);
	}

	static BufferedImage frame(PlayerSim sim) {
		sim.turns(1); sim.loop.markDirty(); sim.loop.draw();
		BufferedImage b = new BufferedImage(sim.image.getWidth(), sim.image.getHeight(), BufferedImage.TYPE_INT_ARGB);
		b.createGraphics().drawImage(sim.image, 0, 0, null);
		return b;
	}

	static void screen(PlayerSim sim) throws Exception {
		BufferedImage plain = frame(sim);
		String script = "put 255 - r into r; put 255 - g into g; put b / 2 into b";
		run(sim, "set the screenFilter to \"" + script + "\"");
		BufferedImage shown = frame(sim), want = TalkPixelScript.compile(script).run(TalkImage.ownCopy(plain), plain.getWidth(), plain.getHeight(), 1);
		equal(new HzImage(shown.getWidth(), shown.getHeight(), shown.getRGB(0, 0, shown.getWidth(), shown.getHeight(), null, 0, shown.getWidth())), want, "the card through the screenFilter");
		run(sim, "global gA, gB\nput the screenFilter into gA\nexport screen to x\nput imageSize(x) into gB");
		check(CorePlayerTest.global("gA").equals(script) && CorePlayerTest.global("gB").equals(plain.getWidth() + "," + plain.getHeight()), "it reads back: " + CorePlayerTest.global("gA") + CorePlayerTest.global("gB"));
		// the same frame is not drawn again; a wrong script is an error and changes nothing
		int frames = sim.frames; sim.loop.draw(); sim.loop.draw();
		check(sim.frames == frames, "an unchanged frame is not drawn again: " + (sim.frames - frames));
		run(sim, "global gA\nput empty into gA\ntry\nset the screenFilter to \"wibble\"\ncatch e\nput e into gA\nend try");
		check(CorePlayerTest.global("gA").contains("image script"), "a wrong filter: " + CorePlayerTest.global("gA"));
		check(CardScreen.get("screenfilter").equals(script), "the one before stays");
		// the overlay goes over the filtered card, as it is
		run(sim, "set the screenOverlay to imageCreate(10, 10, \"#123456\")");
		shown = frame(sim);
		check(shown.getRGB(5, 5) == 0xFF123456 && shown.getRGB(20, 20) == want.getRGB(20, 20), "the overlay over it: " + Integer.toHexString(shown.getRGB(5, 5)));
		run(sim, "global gA\nput imageSize(the screenOverlay) into gA\nset the screenFilter to empty\nset the screenOverlay to empty");
		check(CorePlayerTest.global("gA").equals("10,10"), "it reads back: " + CorePlayerTest.global("gA"));
		same(plain, frame(sim), "without them the card is as before");
		// a filter that never ends is dropped, and the card is drawn
		run(sim, "set the screenFilter to \"repeat;end repeat\"");
		same(plain, frame(sim), "a filter that runs too long is dropped");
		check(CardScreen.get("screenfilter").isEmpty(), "and is empty then");
		// they end with their stack
		run(sim, "set the screenFilter to \"put 0 into r\"\nset the screenOverlay to imageCreate(5, 5, \"red\")");
		check(CardScreen.active(HZ.stack()), "set");
		UiHost.get().externalsAtStackClose(HZ.stack());
		check(!CardScreen.active(HZ.stack()) && CardScreen.get("screenfilter").isEmpty() && CardScreen.get("screenoverlay").isEmpty(), "gone when the stack closes");
	}
	static void same(BufferedImage a, BufferedImage b, String what) {
		for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) check(a.getRGB(x, y) == b.getRGB(x, y), what + " at " + x + "," + y);
	}
}
