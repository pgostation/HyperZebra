import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Spatial photos (VR-SPEC-ja.md §9; SpatialMedia, SpatialBoard). tests/data/spatial was made by
 * tools/spatial-media/MakeSpatial.swift (ImageIO as the iPhone writes them): photo.heic 640x480 an eye (60°, 64 mm, disparity
 * adjustment 200), photo-grid.heic 1024x768 an eye as grids of tiles (50°, 20 mm, 300). Each eye draws discs 1, 2 and 4 m
 * away with the disparity those distances give, and its own name at the top ("LEFT EYE" on the left, "RIGHT EYE" on the right).
 * <ul>
 * <li>both eyes are read, the left as the left; the field of view, the baseline and the disparity adjustment from Apple's
 *     item properties; the adjustment cuts the eyes so the near disc stands out of the window and the far one behind it;</li>
 * <li>a file that is not a spatial photo is refused with a message;</li>
 * <li>a board in the card's 3D space: a plane in front of the view, unlit, its texture the left eye and its rightTexture the
 *     right, as wide as the field of view at its distance; the card shows the left eye; both kept by a save;</li>
 * <li>a renderer's right eye (Render3DScene.rightEye, Panorama3D's VR180) draws the right texture, the left eye the left one,
 *     and the scene is as it was after.</li>
 * <li>spatial videos (§9.6; video.mov, and video-swapped.mov with the right eye in the base layer): the views, the cameras
 *     and the adjustment read; converted to a side-by-side H.264 MP4, its left half the left eye whichever layer it was in,
 *     cut as the photos; a movie with one view refused;</li>
 * <li>a video board: the MP4 the stack's, played (the desktop's decoder) into the left and right textures, the card showing
 *     the left eye; it loops, pauses, goes to a time; it closes when the card is left and opens again; its MP4's size read
 *     from the MP4 itself when a script sets a video; all kept by a save.</li>
 * </ul>
 */
public class SpatialMediaTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		PCARD.language = "en";
		rightEye();
		String ffmpeg = ButtonVideoTools.tool("ffmpeg");
		if (!new File(ffmpeg).isFile()) { System.out.println("(no FFmpeg: the spatial photos are not read)"); System.out.println("SpatialMediaTest: ok"); return; }
		photo();
		grid();
		refused();
		board();
		video();
		videoBoard();
		System.out.println("SpatialMediaTest: ok");
	}

	static File data(String name) { return TestData.file("spatial/" + name); }

	static void photo() throws Exception {
		File f = data("photo.heic");
		check(SpatialMedia.looksLikeHeif(f), "a HEIF file");
		SpatialMedia.Pair p = SpatialMedia.readPhoto(f);
		check(Math.abs(p.fov - 60) < 0.1, "60° field of view: " + p.fov);
		check(p.baselineUm == 64000, "64 mm apart: " + p.baselineUm);
		check(p.disparity == 200, "disparity adjustment 200: " + p.disparity);
		// the adjustment cut 2% off each eye: 640 → 627
		check(p.left.getWidth() == 627 && p.right.getWidth() == 627 && p.left.getHeight() == 480, "cut by the adjustment: " + p.left.getWidth() + "x" + p.left.getHeight());
		check(p.shownFov() < 60 && p.shownFov() > 58.5, "the shown field of view a little less: " + p.shownFov());
		eyes(p, 640, 60, 64);
	}

	static void grid() throws Exception {
		SpatialMedia.Pair p = SpatialMedia.readPhoto(data("photo-grid.heic"));
		check(Math.abs(p.fov - 50) < 0.1 && p.baselineUm == 20000 && p.disparity == 300, "50°, 20 mm, 300: " + p.fov + " " + p.baselineUm + " " + p.disparity);
		check(p.left.getWidth() == 1024 - 31 && p.left.getHeight() == 768, "the tiles put together, cut: " + p.left.getWidth() + "x" + p.left.getHeight());
		// the tiles' seams: the grid lines run straight on across x = 512 (the tile edge), no column of other colour there
		int seam = 512 - 31;
		for (int y = 300; y < 340; y++) {
			int a = p.left.getRGB(seam - 2, y), b = p.left.getRGB(seam + 2, y);
			check(close(a, b, 60), "no seam between the tiles at row " + y + ": " + Integer.toHexString(a) + " " + Integer.toHexString(b));
		}
		eyes(p, 1024, 50, 20);
	}

	/** Which eye is which (the names at the top), and the discs' disparity after the adjustment */
	private static void eyes(SpatialMedia.Pair p, int width, double fov, double baselineMM) {
		int w = p.left.getWidth(), h = p.left.getHeight();
		int[] lw = whiteHalves(p.left), rw = whiteHalves(p.right);
		check(lw[0] > 3 * lw[1] + 10, "the left picture says LEFT EYE on its left: " + lw[0] + " " + lw[1]);
		check(rw[1] > 3 * rw[0] + 10, "the right picture says RIGHT EYE on its right: " + rw[0] + " " + rw[1]);
		double focal = width * 0.5 / Math.tan(Math.toRadians(fov) / 2), cut = width - w;
		double[][] discs = {{1, 0xf24d40}, {4, 0x4d80ff}};
		for (double[] d : discs) {
			double l = centre(p.left, (int) d[1], h / 2), r = centre(p.right, (int) d[1], h / 2);
			double expected = focal * baselineMM / 1000 / d[0] - cut;
			check(Math.abs((l - r) - expected) < 3, "the disc " + d[0] + " m away: left − right " + (l - r) + ", " + expected + " expected");
		}
	}
	private static int[] whiteHalves(BufferedImage img) {
		int w = img.getWidth(), h = img.getHeight();
		int[] n = new int[2];
		for (int y = 0; y < h / 4; y++) for (int x = 0; x < w; x++) if ((img.getRGB(x, y) & 0xffffff) == 0xffffff || close(img.getRGB(x, y), 0xffffffff, 30)) n[x < w / 2 ? 0 : 1]++;
		return n;
	}
	private static double centre(BufferedImage img, int colour, int y) {
		int n = 0; double sum = 0;
		for (int x = 0; x < img.getWidth(); x++) if (close(img.getRGB(x, y), 0xff000000 | colour, 50)) { n++; sum += x; }
		check(n > 3, "the disc " + Integer.toHexString(colour) + " is on row " + y);
		return sum / n;
	}
	private static boolean close(int a, int b, int by) {
		for (int k = 0; k < 24; k += 8) if (Math.abs(((a >> k) & 255) - ((b >> k) & 255)) > by) return false;
		return true;
	}

	static void refused() throws Exception {
		Path dir = Files.createTempDirectory("hz-spatial-bad");
		Path png = dir.resolve("flat.heic");
		BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
		javax.imageio.ImageIO.write(img, "png", png.toFile());
		check(!SpatialMedia.looksLikeHeif(png.toFile()) && !SpatialBoard.takes(png.toFile()), "a PNG named .heic is not taken");
		boolean refused = false;
		try { SpatialMedia.readPhoto(png.toFile()); } catch (java.io.IOException e) { refused = e.getMessage() != null && !e.getMessage().isEmpty(); }
		check(refused, "reading it is refused with a message");
		// a HEIF with one picture only: the grid photo's bytes with its stereo group renamed
		byte[] b = Files.readAllBytes(data("photo.heic").toPath());
		String s = new String(b, java.nio.charset.StandardCharsets.ISO_8859_1);
		int ster = s.indexOf("ster");
		check(ster > 0, "the photo has a stereo group");
		b[ster] = 'x';
		Path one = dir.resolve("one.heic");
		Files.write(one, b);
		refused = false;
		try { SpatialMedia.readPhoto(one.toFile()); } catch (java.io.IOException e) { refused = e.getMessage().contains("left and right"); }
		check(refused, "a HEIF without a stereo pair is not a spatial photo");
	}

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

	static void board() throws Exception {
		Path dir = Files.createTempDirectory("hz-spatial-board");
		Path folder = dir.resolve("S.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "set the skyColor of this card to 0,0,0");
		msg(sim, "create model3D \"Marker\"");
		msg(sim, "set the position of model3D \"Marker\" to 0,-100,0");
		Scene3DPart part = Scene3DWorld.of(HZ.stack().curCard, false);
		check(part != null, "the card has a 3D space");
		Render3DScene.Camera cam = part.scene().camera;
		ONode3D n = SpatialBoard.add(part, data("photo.heic"), cam, null);
		check(n.name.equals("photo"), "named after the file: " + n.name);
		check(fn(sim, "the primitive of model3D \"photo\"").startsWith("plane "), "a plane");
		check(fn(sim, "the unlit of model3D \"photo\"").equals("true"), "unlit");
		String tex = fn(sim, "the texture of model3D \"photo\""), right = fn(sim, "the rightTexture of model3D \"photo\"");
		check(tex.startsWith(Scene3DAssets.FOLDER) && tex.endsWith(".jpg") && right.startsWith(Scene3DAssets.FOLDER) && right.endsWith(".jpg") && !tex.equals(right),
			"its texture the left eye, its rightTexture the right, kept in the stack: " + tex + " " + right);
		check(Files.isRegularFile(folder.resolve(tex)) && Files.isRegularFile(folder.resolve(right)), "both pictures written into the stack's folder");
		// in front of the view, as wide as 58.97° at 2 m
		float[] fwd = Math3D.rotate(cam.rotation, new float[]{0, 0, -1});
		float[] to = {n.position[0] - cam.position[0], n.position[1] - cam.position[1], n.position[2] - cam.position[2]};
		double dist = Math.sqrt(to[0] * to[0] + to[1] * to[1] + to[2] * to[2]);
		check(Math.abs(dist - SpatialBoard.DISTANCE) < 0.01 && Math.abs(to[0] / dist - fwd[0]) < 1e-3 && Math.abs(to[1] / dist - fwd[1]) < 1e-3 && Math.abs(to[2] / dist - fwd[2]) < 1e-3,
			"2 m along the camera's view: " + java.util.Arrays.toString(to) + " " + java.util.Arrays.toString(fwd));
		String[] prim = fn(sim, "the primitive of model3D \"photo\"").substring(6).split(",");
		double wide = 2 * Double.parseDouble(prim[0].trim());
		double expected = 2 * SpatialBoard.DISTANCE * Math.tan(Math.toRadians(SpatialMedia.readPhoto(data("photo.heic")).shownFov()) / 2);
		check(Math.abs(wide - expected) < 0.01, "as wide as the field of view there: " + wide + " " + expected);
		// its face toward the camera, the picture's top up: the board's normal (+Y of the plane) back along the view
		float[] normal = Math3D.rotate(n.rotation, new float[]{0, 1, 0}), top = Math3D.rotate(n.rotation, new float[]{0, 0, -1});
		check(normal[0] * to[0] + normal[2] * to[2] < 0 && top[1] > 0.99f, "facing the camera, upright: " + java.util.Arrays.toString(normal) + " " + java.util.Arrays.toString(top));

		// the card shows the left eye: "LEFT EYE" is white at the top left of the board, nothing white at its top right
		sim.turns(3);
		float hw = (float) wide / 2, hh = Float.parseFloat(prim[1].trim());
		int leftWhite = whiteNear(sim, n, -hw * 0.64f, hh * 0.76f), rightWhite = whiteNear(sim, n, hw * 0.45f, hh * 0.76f);
		check(leftWhite > 0 && rightWhite == 0, "the card shows the left eye's picture: " + leftWhite + " " + rightWhite);

		// saved and opened again: both pictures kept
		OStack st = HZ.stack();
		st.changed = true;
		check(st.saveXML != null ? st.saveXML.saveStackNow() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		check(Files.readString(folder.resolve("_stack.xml")).contains("rightTexture=\"" + right + "\""), "the XML has rightTexture");
		PlayerSim again = PlayerSim.open(folder.toString());
		msg(again, "go " + cardId);
		String r2 = fn(again, "the rightTexture of model3D \"photo\""), t2 = fn(again, "the texture of model3D \"photo\"");
		check(r2.equals(right) && t2.equals(tex), "both kept by the save: " + t2 + " " + r2);
		msg(again, "set the rightTexture of model3D \"photo\" to none");
		check(fn(again, "the rightTexture of model3D \"photo\"").isEmpty(), "none takes the right eye's away");
	}
	/** Light pixels round where a point of the board shows on the card */
	private static int whiteNear(PlayerSim sim, ONode3D n, float x, float y) {
		float[] w = Math3D.transformPoint(Math3D.trs(n.position, n.rotation, new float[]{1, 1, 1}), x, 0, -y);
		String[] s = fn(sim, "screenLoc3D(" + w[0] + "," + w[1] + "," + w[2] + ")").split(",");
		int cx = Integer.parseInt(s[0].trim()), cy = Integer.parseInt(s[1].trim()), count = 0;
		for (int dy = -12; dy <= 12; dy++) for (int dx = -24; dx <= 24; dx++) {
			int px = cx + dx, py = cy + dy;
			if (px < 0 || py < 0 || px >= sim.image.getWidth() || py >= sim.image.getHeight()) continue;
			int c = sim.image.getRGB(px, py);
			if (((c >> 16) & 255) > 170 && ((c >> 8) & 255) > 170 && (c & 255) > 170) count++; // (the names' white, a little dimmed by the card's light)
		}
		return count;
	}

	static void video() throws Exception {
		File f = data("video.mov"), sw = data("video-swapped.mov");
		check(SpatialBoard.takesVideo(f) && SpatialMedia.isSpatialVideo(f) && SpatialMedia.isSpatialVideo(sw), "spatial videos");
		SpatialMedia.VideoInfo i = SpatialMedia.probeVideo(f);
		check(i.width == 320 && i.height == 240, "320x240 an eye: " + i.width + "x" + i.height);
		check(Math.abs(i.fov - 60) < 0.1 && i.baselineUm == 64000 && i.disparity == 200, "the cameras: " + i.fov + " " + i.baselineUm + " " + i.disparity);
		check(i.audio != null && Math.abs(i.seconds - 1) < 0.05, "a second with sound: " + i.seconds + " " + i.audio);
		check(i.eye()[0] == 314 && i.eye()[1] == 240, "each eye cut by the adjustment: " + java.util.Arrays.toString(i.eye()));
		SpatialBoard.Video v = SpatialBoard.convert(f, d -> true), vs = SpatialBoard.convert(sw, d -> true);
		try {
			check(v.movie.width() == 628 && v.movie.height() == 240 && v.movie.audio() && Math.abs(v.movie.durationMs() - 1000) < 60,
				"a side-by-side MP4 with sound: " + v.movie);
			eyes(v.poster, 320, 60, 64);
			eyes(vs.poster, 320, 60, 64); // (the right eye in the base layer: still the left half the left eye)
			long[] own = Scene3DVideo.mp4Info(Files.readAllBytes(v.mp4.toPath()));
			check(own != null && own[0] == 628 && own[1] == 240 && Math.abs(own[2] - v.movie.durationMs()) < 60 && own[3] == 1,
				"its boxes say as much: " + java.util.Arrays.toString(own));
			// a movie with one view is not a spatial video
			boolean refused = false;
			try { SpatialMedia.probeVideo(v.mp4); } catch (java.io.IOException e) { refused = e.getMessage().contains("left and right"); }
			check(refused && !SpatialMedia.isSpatialVideo(v.mp4), "a movie with one view is refused");
			check(Scene3DVideo.mp4Info(Files.readAllBytes(data("photo.heic").toPath())) == null, "a picture has no video size");
		} finally { v.delete(); vs.delete(); }
	}

	/** The player with the desktop's decoder for videos (PlayerSim has none) */
	static final class VideoSim extends PlayerSim {
		@Override public ButtonVideo openButtonVideo(OStack stack, ButtonMedia media) throws java.io.IOException { return new DesktopButtonVideo(stack, media); }
	}
	private static void until(PlayerSim sim, java.util.function.BooleanSupplier ok, String what) {
		long end = System.nanoTime() + 10_000_000_000L;
		while (!ok.getAsBoolean() && System.nanoTime() < end) sim.turns(1);
		check(ok.getAsBoolean(), what);
	}
	private static BufferedImage picture(Render3DScene.Texture t) {
		BufferedImage img = new BufferedImage(t.width, t.height, BufferedImage.TYPE_INT_RGB);
		img.setRGB(0, 0, t.width, t.height, t.argb, 0, t.width);
		return img;
	}
	/** Where the moving bar (yellow, near the bottom) is in a picture: its middle's x, -1 when it is not seen */
	private static double bar(BufferedImage img) {
		int y = img.getHeight() - (int) (img.getHeight() * 0.11), n = 0; double sum = 0;
		for (int x = 0; x < img.getWidth(); x++) if (close(img.getRGB(x, y), 0xffffd933, 60)) { n++; sum += x; }
		return n < 3 ? -1 : sum / n;
	}

	static void videoBoard() throws Exception {
		System.setProperty("hz.video.noAudio", "true"); // (no sound device in tests: the clock runs on its own)
		Path dir = Files.createTempDirectory("hz-spatial-video");
		Path folder = dir.resolve("V.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		VideoSim sim = new VideoSim();
		PlayerSim.open(sim, folder.toString(), "en");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "set the skyColor of this card to 0,0,0");
		msg(sim, "create model3D \"Marker\"");
		msg(sim, "set the position of model3D \"Marker\" to 0,-100,0");
		Scene3DPart part = Scene3DWorld.of(HZ.stack().curCard, false);
		Render3DScene.Camera cam = part.scene().camera;
		SpatialBoard.Video v = SpatialBoard.convert(data("video.mov"), d -> true);
		ONode3D n;
		try { n = SpatialBoard.addVideo(part, v, "clip", cam, null); } finally { v.delete(); }
		OStack st = HZ.stack();
		check(n.video > 0 && st.rsrc.getFileName1(n.video, "VIDE") != null && Files.isRegularFile(folder.resolve(st.rsrc.getFileName1(n.video, "VIDE"))),
			"the MP4 is the stack's: " + n.video);
		check(fn(sim, "the video of model3D \"clip\"").equals(Integer.toString(n.video)) && fn(sim, "the videoLayout of model3D \"clip\"").equals("sideBySide")
			&& fn(sim, "the videoPlaying of model3D \"clip\"").equals("true") && fn(sim, "the videoLoop of model3D \"clip\"").equals("true"),
			"a side-by-side video that plays and loops");
		String tex = fn(sim, "the texture of model3D \"clip\""), right = fn(sim, "the rightTexture of model3D \"clip\"");
		check(tex.endsWith(".jpg") && right.endsWith(".jpg") && !tex.equals(right), "its poster both eyes: " + tex + " " + right);

		// it plays: the textures are the video's halves, the left eye's on the left, the bar moving on
		until(sim, () -> Scene3DVideo.state(n).equals("playing") && Scene3DVideo.shownTextures(n) != null
			&& n.material.baseTexture == Scene3DVideo.shownTextures(n)[0] && n.material.rightTexture == Scene3DVideo.shownTextures(n)[1],
			"the video plays into the textures: " + Scene3DVideo.state(n) + " " + (Scene3DVideo.shownTextures(n) != null));
		check(n.material.baseTexture.width == 314 && n.material.rightTexture.width == 314 && n.material.baseTexture.height == 240, "each a half of the picture");
		Render3DScene.Texture lt = n.material.baseTexture, rt = n.material.rightTexture;
		int[] lw = whiteHalves(picture(lt)), rw = whiteHalves(picture(rt));
		check(lw[0] > 3 * lw[1] + 10 && rw[1] > 3 * rw[0] + 10, "the left texture the left eye, the right the right: " + java.util.Arrays.toString(lw) + " " + java.util.Arrays.toString(rw));
		double t0 = Double.parseDouble(fn(sim, "the videoTime of model3D \"clip\""));
		double b0 = bar(picture(lt));
		until(sim, () -> Scene3DVideo.time(n) > t0 + 0.3, "its time goes on");
		double b1 = bar(picture(lt));
		check(b0 >= 0 && b1 >= 0 && b1 != b0, "the picture moves on: " + b0 + " → " + b1);
		// the card shows the left eye
		String[] prim = fn(sim, "the primitive of model3D \"clip\"").substring(6).split(",");
		float hw = Float.parseFloat(prim[0].trim()), hh = Float.parseFloat(prim[1].trim());
		sim.turns(2);
		int leftWhite = whiteNear(sim, n, -hw * 0.64f, hh * 0.76f), rightWhite = whiteNear(sim, n, hw * 0.45f, hh * 0.76f);
		check(leftWhite > 0 && rightWhite == 0, "the card shows the left eye's picture: " + leftWhite + " " + rightWhite);
		// round again at its end
		until(sim, () -> Scene3DVideo.time(n) > 0.8, "near its end");
		until(sim, () -> Scene3DVideo.time(n) < 0.5 && Scene3DVideo.state(n).equals("playing"), "it loops: " + Scene3DVideo.time(n) + " " + Scene3DVideo.state(n));
		// paused, then at a time
		msg(sim, "set the videoPlaying of model3D \"clip\" to false");
		until(sim, () -> Scene3DVideo.state(n).equals("paused"), "paused: " + Scene3DVideo.state(n));
		msg(sim, "set the videoTime of model3D \"clip\" to 0.5");
		until(sim, () -> Scene3DVideo.state(n).equals("paused") && Math.abs(Scene3DVideo.time(n) - 0.5) < 0.01, "at 0.5 s: " + Scene3DVideo.time(n));
		sim.turns(3);
		double half = bar(picture(n.material.baseTexture));
		// (drawn at x = 0.5 (320 − 14.4) in the 320 wide eye, 14.4 wide; the left eye's 6 columns cut off its left)
		check(Math.abs(half - (0.5 * (320 - 240 * 0.06) + 240 * 0.03 - 6)) < 4, "the picture at 0.5 s: the bar half way: " + half);
		msg(sim, "set the videoVolume of model3D \"clip\" to 40");
		check(fn(sim, "the videoVolume of model3D \"clip\"").equals("40"), "its volume");
		// the card left: closed; back: open again (paused at its start, as it does not play)
		msg(sim, "go card 1");
		until(sim, () -> Scene3DVideo.state(n).equals("closed"), "closed when its card is left: " + Scene3DVideo.state(n));
		msg(sim, "go " + cardId);
		until(sim, () -> Scene3DVideo.state(n).equals("paused"), "open again on its card: " + Scene3DVideo.state(n));

		// a script's board: the stack's MP4 by name, its size read from the MP4 itself
		String name = st.rsrc.getNameAll(n.video, "VIDE");
		msg(sim, "create model3D \"Flat\"");
		msg(sim, "set the primitive of model3D \"Flat\" to plane 1,0.5,1,1");
		msg(sim, "set the video of model3D \"Flat\" to \"" + name + "\"");
		ONode3D flat = (ONode3D) part.find(ONode3D.MODEL, "Flat", false);
		check(flat.videoInfo != null && flat.videoInfo[0] == 628 && flat.videoInfo[1] == 240 && !flat.videoSideBySide, "its size from the MP4: " + java.util.Arrays.toString(flat.videoInfo));
		until(sim, () -> Scene3DVideo.state(flat).equals("playing") && Scene3DVideo.shownTextures(flat) != null && flat.material.baseTexture == Scene3DVideo.shownTextures(flat)[0]
			&& flat.material.baseTexture.width == 628 && flat.material.rightTexture == null, "a mono video: the whole picture for both eyes: " + Scene3DVideo.state(flat));
		boolean refused = false;
		try { msg(sim, "set the video of model3D \"Flat\" to \"no such movie\""); } catch (AssertionError e) { refused = e.getMessage().toLowerCase().contains("mp4"); }
		check(refused, "an MP4 the stack has not is refused");
		msg(sim, "set the video of model3D \"Flat\" to none");
		until(sim, () -> Scene3DVideo.state(flat).equals("none") && !Scene3DVideo.isOpen(flat), "none takes it away");

		// saved and opened again
		st.changed = true;
		check(st.saveXML != null ? st.saveXML.saveStackNow() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		String xml = Files.readString(folder.resolve("_stack.xml"));
		check(xml.contains("video=\"" + n.video + "\"") && xml.contains("videoLayout=\"sideBySide\"") && xml.contains("videoPlaying=\"false\"")
			&& xml.contains("videoVolume=\"40\"") && xml.contains("videoInfo=\"628,240,"), "the XML keeps the video");
		VideoSim again = new VideoSim();
		PlayerSim.open(again, folder.toString(), "en");
		msg(again, "go " + cardId);
		check(fn(again, "the video of model3D \"clip\"").equals(Integer.toString(n.video)) && fn(again, "the videoLayout of model3D \"clip\"").equals("sideBySide")
			&& fn(again, "the videoPlaying of model3D \"clip\"").equals("false") && fn(again, "the videoVolume of model3D \"clip\"").equals("40"), "kept by the save");
		Scene3DVideo.stackClosed(HZ.stack());
	}

	/** A plane ahead, red for the left eye and blue for the right: each eye of VR180 sees its own, and the scene is kept */
	static void rightEye() {
		Render3DScene s = new Render3DScene();
		s.background = 0xff000000;
		s.camera.position = new float[]{0, 0, 0};
		s.camera.rotation = Math3D.quatIdentity();
		Render3DScene.Node n = new Render3DScene.Node();
		n.mesh = Primitives3D.box(1, 1, 0.01f);
		Render3DScene.Material m = new Render3DScene.Material();
		m.unlit = true;
		m.baseColor = new float[]{1, 1, 1, 1};
		m.baseTexture = solid(0xffff0000);
		m.rightTexture = solid(0xff0000ff);
		n.mesh.slots.add(m);
		n.world = Math3D.trs(new float[]{0, 0, -2}, Math3D.quatIdentity(), new float[]{1, 1, 1});
		s.nodes.add(n);
		Render3DScene.Texture left = m.baseTexture;
		int e = 128;
		int[] p = Panorama3D.render180(Renderer3D.software(), s, e, 0.064);
		int mid = e / 2;
		check(close(p[mid * 2 * e + mid], 0xffff0000, 40), "the left eye sees the left picture: " + Integer.toHexString(p[mid * 2 * e + mid]));
		check(close(p[mid * 2 * e + e + mid], 0xff0000ff, 40), "the right eye sees the right picture: " + Integer.toHexString(p[mid * 2 * e + e + mid]));
		check(m.baseTexture == left, "the material has its own texture back after");
		Runnable back = s.rightEye();
		check(m.baseTexture == m.rightTexture, "rightEye puts the right picture in");
		back.run();
		check(m.baseTexture == left, "and takes it out");
		m.rightTexture = null;
		back = s.rightEye();
		check(m.baseTexture == left, "no right picture: both eyes the same");
		back.run();
	}
	private static Render3DScene.Texture solid(int argb) {
		int[] px = new int[16];
		java.util.Arrays.fill(px, argb);
		return new Render3DScene.Texture(4, 4, px);
	}
}
