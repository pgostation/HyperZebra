import java.nio.file.Files;
import java.nio.file.Path;

/**
 * import paint in the browser player (PlayerUiHost "import", HzPaint.importPicture), the way a script shows an animation it
 * computes: import paint from px (an array of pixels taken as numbers), from arrayToImage's data, from PNG data with
 * transparent pixels (drawn over what is there), and with a paint tool in hand (the selection). The card shows each frame.
 */
public class CorePlayerImportPaintTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static int px(OCardBase cb, int x, int y) { HzImage img = HzImages.picture(cb); return img == null ? 0 : img.get(x, y); }
	static String hex(int c) { return Integer.toHexString(c); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerimport");
		Path stack = dir.resolve("Import.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		st.setScript("");
		CorePlayerTest.msg(sim, "global gResult");
		CorePlayerTest.msg(sim, "global px");
		CorePlayerTest.msg(sim, "global gpng");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard card = st.curCard;
		card.setScript(String.join("\n",
			"on makeFrame f",
			"  global px",
			"  put [] into px",
			"  repeat with y = 1 to 4",
			"    put [] into row",
			"    repeat with x = 1 to 6",
			"      put (x * 10 + f) mod 256 & \",\" & y * 20 & \",\" & f & \",255\" into row[x]",
			"    end repeat",
			"    put row into px[y]",
			"  end repeat",
			"  repeat with y = 1 to 4",
			"    repeat with x = 1 to 6",
			"      put (x * 10 + f) mod 256 & \",\" & y * 20 & \",\" & f & \",255\" into px[y][x]",
			"    end repeat",
			"  end repeat",
			"end makeFrame",
			"on direct f",
			"  global px",
			"  makeFrame f",
			"  import paint from px",
			"end direct",
			"on viaPng f",
			"  global px",
			"  makeFrame f",
			"  put arrayToImage(px) into img",
			"  import paint from img",
			"end viaPng",
			""));
		check(card.bitmapName == null || card.bitmapName.isEmpty(), "a new card without a picture");

		// an array of pixels as it is: x = 3, y = 2 is (30 + f, 40, f)
		CorePlayerTest.msg(sim, "direct 7");
		check(px(card, 2, 1) == (0xFF000000 | 37 << 16 | 40 << 8 | 7), "import paint from px: " + hex(px(card, 2, 1)));
		check(px(card, 6, 0) == 0, "nothing beyond the picture's 6 x 4: " + hex(px(card, 6, 0)));
		sim.turns(3);
		check((sim.image.getRGB(2, 1) & 0xFFFFFF) == (37 << 16 | 40 << 8 | 7), "the card shows the frame: " + hex(sim.image.getRGB(2, 1)));
		// the next frame over it, each frame shown
		CorePlayerTest.msg(sim, "direct 8");
		check(px(card, 2, 1) == (0xFF000000 | 38 << 16 | 40 << 8 | 8), "the next frame: " + hex(px(card, 2, 1)));
		sim.turns(3);
		check((sim.image.getRGB(2, 1) & 0xFFFFFF) == (38 << 16 | 40 << 8 | 8), "the card shows the next frame: " + hex(sim.image.getRGB(2, 1)));

		// arrayToImage's PNG data: the same pixels
		CorePlayerTest.msg(sim, "viaPng 9");
		check(px(card, 2, 1) == (0xFF000000 | 39 << 16 | 40 << 8 | 9), "import paint from arrayToImage(px): " + hex(px(card, 2, 1)));
		CorePlayerTest.msg(sim, "put arrayToImage(px) into gResult");
		String data = CorePlayerTest.global("gResult");
		HzImage decoded = PngDecoder.decode(TalkBinary.bytes(data));
		check(decoded != null && decoded.width == 6 && decoded.height == 4 && decoded.get(2, 1) == px(card, 2, 1), "arrayToImage still makes PNG data");

		// PNG data with a transparent pixel and a half transparent one: drawn over the picture
		// (made, then another arrayToImage, so this data is decoded, not the pixels arrayToImage remembered)
		CorePlayerTest.msg(sim, "put [] into r");
		CorePlayerTest.msg(sim, "put [] into o");
		CorePlayerTest.msg(sim, "put \"0,0,0,0\" into r[1]");
		CorePlayerTest.msg(sim, "put \"255,0,0,128\" into r[2]");
		CorePlayerTest.msg(sim, "put r into o[1]");
		CorePlayerTest.msg(sim, "put arrayToImage(o) into gpng");
		CorePlayerTest.msg(sim, "get arrayToImage(px)");
		int under0 = px(card, 0, 0), under1 = px(card, 1, 0);
		CorePlayerTest.msg(sim, "import paint from gpng");
		check(px(card, 0, 0) == under0, "a transparent pixel leaves the picture: " + hex(px(card, 0, 0)) + " vs " + hex(under0));
		check(px(card, 1, 0) == HzPaint.over(under1, 0x80FF0000) && px(card, 1, 0) != under1, "a half transparent one over it: " + hex(px(card, 1, 0)));

		// with a paint tool in hand: the selection at the top left
		CorePlayerTest.msg(sim, "choose brush tool");
		CorePlayerTest.msg(sim, "direct 20");
		check(HzPaint.floating != null && HzPaint.floating.img.width == 6 && HzPaint.floating.x == 0 && HzPaint.floating.y == 0, "a paint tool: the imported picture is the selection");
		CorePlayerTest.msg(sim, "put the tool into gResult");
		check(CorePlayerTest.global("gResult").equals("select tool"), "the select tool then: " + CorePlayerTest.global("gResult"));
		CorePlayerTest.msg(sim, "choose browse tool");
		check(px(card, 2, 1) == (0xFF000000 | 50 << 16 | 40 << 8 | 20), "the selection goes into the picture: " + hex(px(card, 2, 1)));

		// A transient overlay: the same integer frame is placed and scaled by Gfx, without changing the paint.
		int painted = px(card, 2, 1);
		CorePlayerTest.msg(sim, "import overlay from px at 20,30 size 12,8");
		PixelOverlay overlay = PixelOverlay.current;
		check(overlay != null && overlay.image.width == 6 && overlay.image.height == 4, "only source-size pixels are retained");
		sim.turns(3);
		check((sim.image.getRGB(20, 30) & 0xFFFFFF) == (30 << 16 | 20 << 8 | 20), "the core renderer places and scales integer pixels");
		check(px(card, 2, 1) == painted, "overlay leaves card paint unchanged");
		CorePlayerTest.msg(sim, "put \"255,0,0,255\" into px[1][1]");
		sim.turns(3);
		check(PixelOverlay.current == overlay && overlay.image.get(0, 0) != 0xFFFF0000, "the published frame is immutable");
		CorePlayerTest.msg(sim, "import overlay from px at 20,30 size 12,8");
		sim.turns(3);
		check((sim.image.getRGB(20, 30) & 0xFFFFFF) == 0xFF0000, "the next frame is uploaded and drawn");
		CorePlayerTest.msg(sim, "set the screenOverlay to empty");
		sim.turns(3);
		check(PixelOverlay.current == null && (sim.image.getRGB(20, 30) & 0xFFFFFF) == 0xFFFFFF, "clearing removes the transient frame");

		System.out.println("CorePlayerImportPaintTest OK");
		System.exit(0);
	}
}
