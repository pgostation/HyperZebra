import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The 2D camera and parallax (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5, stage 3) in the player's loop (PlayerSim), on a stack of
 * level hz1: spriteFollowLag comes the same way however long the steps; the view stands still while the followed sprite
 * is in spriteDeadzone and moves to keep it at the edge when out; spriteLookAhead looks ahead by the velocity; spritePixelSnap
 * draws at whole pixels; a tile layer's parallax (0 stays, 0.5 half) and a picture layer (repeated, parallax, scrollSpeed
 * flowing while the game runs) drawn where they should be; stageLoc and cardLoc; shake camera (the offset goes to 0 with
 * the square of the time left, the same offsets from the same seed, a second shake keeps the larger strength and the
 * longer time, spriteScroll and stageLoc unchanged, still while the game is paused, ended once its time is out), shake card,
 * stop shaking, the player's "don't shake" (cameraShake 0,0); spriteFollowRect (the view a part of the card: the sprite in
 * its middle, the deadzone there, spriteBounds keeping it inside, zoomed too); saved (the layer's followLag, deadzone,
 * lookAhead, pixelSnap, followRect,
 * the tile layer's parallax, the picturelayer, needs tiles) and read back.
 */
public class Camera2DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	private static int rgb(PlayerSim sim, int x, int y) { sim.turns(3); return sim.image.getRGB(x, y) & 0xFFFFFF; }
	private static boolean near(double a, double b) { return Math.abs(a - b) < 1e-6; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-camera");
		Path folder = dir.resolve("Camera.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		OCard cd = stack.curCard;

		// ---- follow: lag, deadzone, look-ahead (§5.1)
		msg(sim, "create sprite \"Hero\"");
		msg(sim, "set the loc of sprite \"Hero\" to 1000,500");
		msg(sim, "set the spriteFollow of this card to \"Hero\"");
		msg(sim, "set the spriteFollowLag of this card to 0.9");
		check(fn(sim, "the spriteFollowLag of this card").equals("0.9"), "spriteFollowLag read");
		double startX = cd.spriteScrollX, startY = cd.spriteScrollY;
		for (int i = 0; i < 4; i++) SpriteLayer.followCamera(cd, 1 / 60.0);
		double x60 = cd.spriteScrollX, y60 = cd.spriteScrollY;
		cd.spriteScrollX = startX; cd.spriteScrollY = startY;
		for (int i = 0; i < 2; i++) SpriteLayer.followCamera(cd, 1 / 30.0);
		check(near(x60, cd.spriteScrollX) && near(y60, cd.spriteScrollY), "the lag the same at 60 and 30 steps a second: " + x60 + " " + cd.spriteScrollX);
		double goalX = 1000 - stack.width / 2.0;
		check(x60 > startX && x60 < goalX, "the lag comes part of the way: " + x60);
		check(near(x60 - startX, (goalX - startX) * (1 - Math.pow(0.9, 4))), "1 - lag of the way each 60th of a second");
		check(cd.cameraSettling && SpriteLayer.cameraBusy(cd), "a view still on its way keeps the loop going");
		run(sim, 3_000_000_000L);
		check(near(cd.spriteScrollX, goalX) && !cd.cameraSettling, "the loop takes the view there: " + cd.spriteScrollX);
		msg(sim, "set the spriteFollowLag of this card to 0");
		check(error(sim, "set the spriteFollowLag of this card to 1").contains("0.99"), "lag up to 0.99");

		msg(sim, "set the spriteDeadzone of this card to 100,60");
		check(fn(sim, "the spriteDeadzone of this card").equals("100,60"), "spriteDeadzone read");
		double before = cd.spriteScrollX;
		msg(sim, "set the loc of sprite \"Hero\" to 1040,520");
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(cd.spriteScrollX == before, "in the deadzone: the view stays");
		msg(sim, "set the loc of sprite \"Hero\" to 1100,500");
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(near(cd.spriteScrollX, 1100 - 50 - stack.width / 2.0), "out of it: the sprite at its edge: " + cd.spriteScrollX);
		msg(sim, "set the spriteDeadzone of this card to 0,0");
		msg(sim, "set the spriteLookAhead of this card to 0.5,0");
		msg(sim, "set the velocity of sprite \"Hero\" to 100,0");
		OSprite hero = SpriteLayer.find(cd, "Hero", false);
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(near(cd.spriteScrollX, hero.x + 50 - stack.width / 2.0), "looks ahead by velocity × 0.5: " + cd.spriteScrollX);
		msg(sim, "set the velocity of sprite \"Hero\" to 0,0");
		msg(sim, "set the spriteLookAhead of this card to 0");

		// ---- spriteFollowRect: the view is a part of the card (a scene beside a panel); the sprite kept in its middle, the
		// deadzone there, spriteBounds keeping that part inside, at any zoom
		check(fn(sim, "the spriteFollowRect of this card").isEmpty(), "spriteFollowRect empty unless set");
		msg(sim, "put 16 into tLeft");
		msg(sim, "set the spriteFollowRect of this card to tLeft, 72, 736, 600"); // (items computed: middle 376,336)
		check(fn(sim, "the spriteFollowRect of this card").equals("16,72,736,600"), "spriteFollowRect read");
		msg(sim, "set the loc of sprite \"Hero\" to 1000,500");
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(near(cd.spriteScrollX, 1000 - 376) && near(cd.spriteScrollY, 500 - 336), "the sprite in the rect's middle: " + cd.spriteScrollX + "," + cd.spriteScrollY);
		msg(sim, "set the spriteDeadzone of this card to 100,60");
		msg(sim, "set the loc of sprite \"Hero\" to 1040,520");
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(near(cd.spriteScrollX, 1000 - 376), "in the deadzone round the rect's middle: the view stays");
		msg(sim, "set the loc of sprite \"Hero\" to 1100,500");
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(near(cd.spriteScrollX, 1100 - 50 - 376), "out of it: at its edge: " + cd.spriteScrollX);
		msg(sim, "set the spriteDeadzone of this card to 0,0");
		msg(sim, "set the spriteBounds of this card to 0,0,3000,900");
		msg(sim, "set the loc of sprite \"Hero\" to 20,20");
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(near(cd.spriteScrollX, -16) && near(cd.spriteScrollY, -72), "the rect's top left at the bounds' top left: " + cd.spriteScrollX + "," + cd.spriteScrollY);
		msg(sim, "set the loc of sprite \"Hero\" to 2990,890");
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(near(cd.spriteScrollX + 736, 3000) && near(cd.spriteScrollY + 600, 900), "the rect's bottom right at the bounds' bottom right: " + cd.spriteScrollX + "," + cd.spriteScrollY);
		msg(sim, "set the spriteZoom of this card to 2");
		msg(sim, "set the loc of sprite \"Hero\" to 1000,500");
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(near(cd.spriteScrollX, 1000 - 376 / 2.0) && near(cd.spriteScrollY, 500 - 336 / 2.0), "zoomed: still in the rect's middle: " + cd.spriteScrollX);
		msg(sim, "set the spriteZoom of this card to 1");
		check(error(sim, "set the spriteFollowRect of this card to 10,10,5,40").toLowerCase().contains("rectangle"), "a rect with no width");
		check(error(sim, "set the spriteFollowRect of this card to 1,2,3").contains("4"), "four numbers");
		msg(sim, "set the spriteBounds of this card to empty");
		msg(sim, "set the spriteFollowRect of this card to empty");
		SpriteLayer.followCamera(cd, 1 / 60.0);
		check(near(cd.spriteScrollX, 1000 - stack.width / 2.0), "empty: the whole card again");
		msg(sim, "set the spriteFollow of this card to empty");
		msg(sim, "delete sprite \"Hero\"");

		// ---- pixel snap
		msg(sim, "set the spriteScroll of this card to 10.3,0");
		check(SpriteLayer.viewX(cd, 1) == 10 && fn(sim, "the spritePixelSnap of this card").equals("true"), "drawn at whole pixels");
		msg(sim, "set the spritePixelSnap of this card to false");
		check(near(SpriteLayer.viewX(cd, 1), 10.3), "not snapped");
		msg(sim, "set the spriteScroll of this card to 0,0");

		// ---- parallax: a tile layer, a picture layer
		BufferedImage tiles = new BufferedImage(16, 8, BufferedImage.TYPE_INT_ARGB);
		for (int x = 0; x < 16; x++) for (int y = 0; y < 8; y++) tiles.setRGB(x, y, x < 8 ? 0xFFFF0000 : 0xFF0000FF);
		MediaImport.addIcon(stack.rsrc, "Tiles", tiles, 5000);
		BufferedImage sky = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) sky.setRGB(x, y, x < 8 ? 0xFF00FF00 : 0xFF00FFFF);
		MediaImport.addIcon(stack.rsrc, "Sky", sky, 5001);
		SpriteLayer.forget(stack);
		msg(sim, "create tileset2D \"T\" from picture \"Tiles\" with size 8,8");
		msg(sim, "create tileLayer2D \"Far\" with tileset2D \"T\" size 40,30");
		msg(sim, "set the tile of cell 30,19 of tileLayer2D \"Far\" to 2"); // (x 240-248, y 152-160)
		msg(sim, "set the parallax of tileLayer2D \"Far\" to 0");
		check(fn(sim, "the parallax of tileLayer2D \"Far\"").equals("0"), "parallax read");
		msg(sim, "set the spriteScroll of this card to 8,0");
		check(rgb(sim, 244, 156) == 0x0000FF, "parallax 0: stays");
		msg(sim, "set the parallax of tileLayer2D \"Far\" to 0.5,1");
		check(rgb(sim, 240, 156) == 0x0000FF && rgb(sim, 247, 156) != 0x0000FF, "parallax 0.5: half the way");
		msg(sim, "set the spriteScroll of this card to 0,0");
		check(rgb(sim, 244, 156) == 0x0000FF, "at scroll 0 where it is");

		msg(sim, "create pictureLayer2D \"Back\" from picture \"Sky\"");
		check(fn(sim, "it").startsWith("card pictureLayer2D id "), "it: " + fn(sim, "it"));
		msg(sim, "set the depth of pictureLayer2D \"Back\" to -10");
		msg(sim, "set the repeat of pictureLayer2D \"Back\" to xy");
		check(fn(sim, "the size of pictureLayer2D \"Back\"").equals("16,16") && fn(sim, "the repeat of pictureLayer2D \"Back\"").equals("xy"), "the picture layer's size and repeat");
		check(rgb(sim, 4, 4) == 0x00FF00 && rgb(sim, 12, 4) == 0x00FFFF && rgb(sim, 500, 300) == (500 % 16 < 8 ? 0x00FF00 : 0x00FFFF), "repeated across the card");
		check(rgb(sim, 244, 156) == 0x0000FF, "under the tile layer (depth)");
		msg(sim, "set the parallax of pictureLayer2D \"Back\" to 0.5");
		msg(sim, "set the spriteScroll of this card to 16,0");
		check(rgb(sim, 4, 4) == 0x00FFFF, "parallax 0.5: moved by 8");
		msg(sim, "set the spriteScroll of this card to 0,0");
		msg(sim, "set the scrollSpeed of pictureLayer2D \"Back\" to 8,0");
		check(PictureLayers.flowing(cd) && SpriteLayer.cameraBusy(cd), "a flowing layer runs the loop");
		OPictureLayer back = PictureLayers.find(cd, "Back", false);
		run(sim, 500_000_000L);
		check(back.flowX > 3 && back.flowX < 5, "flows 8 pixels a second: " + back.flowX);
		msg(sim, "set the scrollSpeed of pictureLayer2D \"Back\" to 0,0");

		// ---- stageLoc and cardLoc (§5.4)
		msg(sim, "set the spriteZoom of this card to 2");
		msg(sim, "set the spriteScroll of this card to 100,50");
		check(fn(sim, "stageLoc(20, 10)").equals("110,55") && fn(sim, "stageLoc(\"20,10\")").equals("110,55"), "stageLoc: " + fn(sim, "stageLoc(20, 10)"));
		check(fn(sim, "cardLoc(110, 55)").equals("20,10") && fn(sim, "cardLoc(110, 55, 0)").equals("220,110"), "cardLoc: " + fn(sim, "cardLoc(110, 55, 0)"));
		msg(sim, "set the spriteZoom of this card to 1");
		msg(sim, "set the spriteScroll of this card to 0,0");

		// ---- shake (§5.2)
		check(near(CameraShake.decay(0, 1), 1) && near(CameraShake.decay(0.5, 1), 0.25) && CameraShake.decay(1, 1) == 0, "down with the square of the time left");
		check(CameraShake.noise(3, 0, 2.7) == CameraShake.noise(3, 0, 2.7) && CameraShake.noise(3, 0, 2.7) != CameraShake.noise(4, 0, 2.7), "the same seed, the same offsets");
		check(near(CameraShake.noise(3, 1, 5), CameraShake.noise(3, 1, 5.0000001)), "smooth");
		check(fn(sim, "the cameraShake of this card").equals("0,0"), "still");
		msg(sim, "shake camera 10 for 1 second with frequency 20 and rotation 2");
		check(CameraShake.describe(cd, false).equals("10,1") && CameraShake.active(cd), "shaking: " + CameraShake.describe(cd, false));
		run(sim, 100_000_000L);
		String moved = fn(sim, "the cameraShake of this card");
		check(!moved.equals("0,0") && moved.split(",").length == 3, "the offset and turn: " + moved);
		check(fn(sim, "the spriteScroll of this card").equals("0,0") && fn(sim, "stageLoc(20, 10)").equals("20,10"), "spriteScroll and stageLoc as without it");
		msg(sim, "shake camera 4 for 0.2 seconds");
		String two = CameraShake.describe(cd, false);
		double strength = Double.parseDouble(two.split(",")[0]), time = Double.parseDouble(two.split(",")[1]);
		// (the first one's time left, under 0.9 s, is longer than 0.2; its strength left 10 × (time left)², over 4 while more than 0.63 s are left)
		check(time > 0.2 && time < 0.9 && Math.abs(strength - Math.max(4, 10 * Math.pow(time, 2))) < 0.01, "a second shake keeps the larger strength and the longer time: " + two);
		msg(sim, "pause game");
		sim.turns(3);
		String paused = fn(sim, "the cameraShake of this card");
		run(sim, 2_000_000_000L);
		check(fn(sim, "the cameraShake of this card").equals(paused) && CameraShake.active(cd), "still while the game is paused");
		CorePlayerTest.msg(sim, "resume game");
		CameraShake.off = true;
		check(fn(sim, "the cameraShake of this card").equals("0,0") && CameraShake.active(cd), "the player's don't shake: 0,0, the shake still runs");
		CameraShake.off = false;
		run(sim, 1_500_000_000L);
		check(fn(sim, "the cameraShake of this card").equals("0,0") && !CameraShake.active(cd), "over once its time is out");
		msg(sim, "shake card 6 for 0.2 seconds");
		check(CameraShake.offset(cd, true) != null || CameraShake.active(cd), "the card shakes");
		check(CameraShake.describe(cd, false).isEmpty(), "shake card is not the camera");
		msg(sim, "stop shaking card");
		check(CameraShake.describe(cd, true).isEmpty() && CameraShake.offset(cd, true) == null, "stop shaking card");
		msg(sim, "shake camera");
		check(CameraShake.describe(cd, false).equals("8,0.3"), "the default shake: " + CameraShake.describe(cd, false));
		msg(sim, "stop shaking camera");
		check(!CameraShake.active(cd), "stop shaking camera");

		// ---- saved and read back
		msg(sim, "set the spriteFollowLag of this card to 0.8");
		msg(sim, "set the spriteDeadzone of this card to 40,20");
		msg(sim, "set the spriteLookAhead of this card to 0.25,0");
		msg(sim, "set the spriteFollowRect of this card to 16,72,736,600");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(xml.contains("followLag=\"0.8\"") && xml.contains("deadzone=\"40,20\"") && xml.contains("lookAhead=\"0.25,0\"") && xml.contains("pixelSnap=\"false\"")
			&& xml.contains("followRect=\"16,72,736,600\""), "the camera saved");
		check(xml.contains("parallax=\"0.5,1\"") && xml.contains("<picturelayer id=") && xml.contains("picture=\"Sky\" repeat=\"xy\""), "the layers saved");
		byte[] xmlBytes = xml.getBytes(StandardCharsets.UTF_8);
		java.util.LinkedHashMap<String, byte[]> textFiles = StackText.split(xmlBytes);
		check(StackText.canonical(StackText.assemble(textFiles::get)).equals(StackText.canonical(xmlBytes)), "the text form round trip");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "the spriteFollowLag of this card").equals("0.8") && fn(again, "the spriteDeadzone of this card").equals("40,20")
			&& fn(again, "the spriteLookAhead of this card").equals("0.25,0") && fn(again, "the spritePixelSnap of this card").equals("false")
			&& fn(again, "the spriteFollowRect of this card").equals("16,72,736,600"), "the camera read back");
		check(fn(again, "the parallax of pictureLayer2D \"Back\"").equals("0.5") && fn(again, "the parallax of tileLayer2D \"Far\"").equals("0.5,1"), "the parallax read back");
		check(rgb(again, 4, 4) == 0x00FF00, "the picture layer drawn after reading");
		msg(again, "delete pictureLayer2D \"Back\"");
		check(rgb(again, 4, 4) != 0x00FF00, "the picture layer deleted");
		// ---- the OpenXTalk export: shake lines made hzShake, the camera in the loop (tools/oxt-export/sprites-check.sh runs it)
		OStack st2 = HZ.stack();
		OCard c2 = st2.curCard;
		c2.setScript("on mouseUp\n  shake camera 5 for 10 ticks\n  shake card\n  stop shaking camera\nend mouseUp");
		check(SpriteExport.shakesToScripts(st2) == 3, "three shake lines rewritten");
		String sc = String.join("\n", c2.scriptList);
		check(sc.contains("  hzShake 5, (10) / 60 -- (shake camera 5 for 10 ticks)") && sc.contains("  hzShake 8, 0.3 -- (shake card)") && sc.contains("  hzShake 0, 0 -- (stop shaking camera)"), "the hzShake lines: " + sc);
		check(String.join("\n", st2.scriptList).contains("on hzShake pStrength, pSeconds"), "the stack's hzShake");
		OSprite runner = SpriteLayer.create(c2, "Runner");
		runner.vx = 30;
		c2.spriteFollow = "Runner";
		c2.spriteFollowLag = 0.75;
		check(SpriteExport.toButtons(c2) >= 1, "sprites made buttons");
		String loop = String.join("\n", c2.scriptList);
		check(loop.contains("on hzShake pStrength, pSeconds") && loop.contains("add (tCX - tL - tW / 2 - sHzCamX) * 0.25 to sHzCamX") && loop.contains("put sHzX[\"Runner\"] + "), "the camera in the loop: " + loop);
		System.out.println("Camera2DTest: OK");
		System.exit(0);
	}
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
}
