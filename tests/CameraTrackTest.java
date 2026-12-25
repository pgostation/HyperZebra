import java.util.EnumMap;
import java.util.List;

/**
 * The 3D camera track of a timeline and the VR export's frames (Camera3DTrack, ImmersiveExport; VR-SPEC-ja.md §8.4):
 * POSITION3D/TURN3D keys only on a node3d target (and only POSITION3D has a z); they ease between keys and round trip in a
 * card's XML; sampled at a time and put into the renderer's camera they turn and move what the frame sees (heading 90 puts
 * the right-hand box in the middle of the 360° picture, a move to x 3 puts it in front in VR180); the same time gives the
 * same frame; the camera node's own pose comes back from pose()/rotation().
 */
public class CameraTrackTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static boolean near(int a, int b) {
		for (int k = 0; k < 24; k += 8) if (Math.abs(((a >> k) & 255) - ((b >> k) & 255)) > 40) return false;
		return true;
	}

	public static void main(String[] args) throws Exception {
		Timeline.Target cam = new Timeline.Target(0, Timeline.NODE3D, 7);
		// what the tracks take
		boolean refused = false;
		try { new Timeline.Track(cam, Timeline.Property.POSITION, List.of(new Timeline.Key(0, 1, 2, Timeline.Curve.LINEAR))); } catch (IllegalArgumentException e) { refused = true; }
		check(refused, "a 3D camera has no 2D position");
		refused = false;
		try { new Timeline.Track(new Timeline.Target(0, "button", 1), Timeline.Property.POSITION3D, List.of(new Timeline.Key(0, 1, 2, 3, Timeline.Curve.LINEAR))); } catch (IllegalArgumentException e) { refused = true; }
		check(refused, "a button has no 3D position");
		refused = false;
		try { new Timeline.Track(cam, Timeline.Property.TURN3D, List.of(new Timeline.Key(0, 10, 2, 40000, Timeline.Curve.LINEAR))); } catch (IllegalArgumentException e) { refused = true; }
		check(refused, "a turn's z (its roll, which a camera does not take) within ±36000");
		refused = false;
		try { new Timeline.Track(cam, Timeline.Property.TURN3D, List.of(new Timeline.Key(0, 10, 95, Timeline.Curve.LINEAR))); } catch (IllegalArgumentException e) { refused = true; }
		check(refused, "pitch within ±90");

		Timeline.Track move = new Timeline.Track(cam, Timeline.Property.POSITION3D, List.of(
			new Timeline.Key(0, 0, 0, 0, Timeline.Curve.LINEAR), new Timeline.Key(1000, 3, 0, -1, Timeline.Curve.EASE)));
		Timeline.Track turn = new Timeline.Track(cam, Timeline.Property.TURN3D, List.of(
			new Timeline.Key(0, 0, 0, Timeline.Curve.LINEAR), new Timeline.Key(1000, 90, 0, Timeline.Curve.LINEAR)));
		Timeline.Key half = move.at(500_000);
		check(Math.abs(half.x() - 1.5) < 1e-9 && Math.abs(half.z() + 0.5) < 1e-9, "z goes along with x: " + half);
		check(Math.abs(turn.at(250_000).x() - 22.5) < 1e-9, "the heading goes linearly");

		Show.Def show = new Show.Def("Fly", false, Show.Start.MANUAL, null, false, 2000, null, List.of(),
			List.of(new Show.Motion(0, move), new Show.Motion(0, turn)), List.of(), List.of());
		// round trip
		var out = new StackXml.Utf8Out(1024);
		XmlOut xml = Platform.get().xmlOut(out);
		xml.writeStartElement("root");
		Show.write(xml, List.of(show));
		xml.writeEndElement();
		xml.close();
		check(new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8).contains("z=\"-1.0\""), "z saved");
		XmlIn in = XmlText.decodingReader(Platform.get().xmlIn(new java.io.ByteArrayInputStream(out.toByteArray())));
		List<Show.Def> read = new java.util.ArrayList<>();
		while (in.hasNext()) if (in.next() == XmlIn.START_ELEMENT && in.getLocalName().equals("shows")) read.addAll(Show.read(in));
		check(read.equals(List.of(show)), "the camera track round trips: " + read);

		// sampled for the card (card 0 in a card timeline), before the first key the first key's value
		EnumMap<Timeline.Property, Timeline.Key> v = Camera3DTrack.at(show, 5, cam, 1_000_000);
		check(v.get(Timeline.Property.TURN3D).x() == 90 && v.get(Timeline.Property.POSITION3D).x() == 3, "at 1 s: " + v);
		check(Camera3DTrack.at(show, 5, new Timeline.Target(0, Timeline.NODE3D, 8), 0).isEmpty(), "another camera is not moved");

		// the frames
		Renderer3D r = Renderer3D.software();
		ImmersiveExport.Options mono = new ImmersiveExport.Options(ApmpVideo.Layout.MONO_360, 128, 30, 0, 2000, 0, false, 7);
		int w = 256, h = 128;
		int[] f0 = ImmersiveExport.frame(r, Panorama3DTest.scene(), mono, new float[]{0, 0, 0}, Math3D.quatIdentity(), turnOnly(show, cam, 0), 0);
		check(near(f0[(h / 2) * w + w / 2], Panorama3DTest.AHEAD), "at 0: ahead in the middle");
		int[] f1 = ImmersiveExport.frame(r, Panorama3DTest.scene(), mono, new float[]{0, 0, 0}, Math3D.quatIdentity(), turnOnly(show, cam, 1_000_000), 1_000_000);
		check(near(f1[(h / 2) * w + w / 2], Panorama3DTest.RIGHT), "at 1 s turned right 90°: the right box in the middle");
		int[] again = ImmersiveExport.frame(r, Panorama3DTest.scene(), mono, new float[]{0, 0, 0}, Math3D.quatIdentity(), turnOnly(show, cam, 1_000_000), 1_000_000);
		check(java.util.Arrays.equals(f1, again), "the same time, the same frame");
		// moved 3 m right (and 1 m ahead), facing right: the right box (at x 5) is 2 m ahead, bigger than from 5 m
		ImmersiveExport.Options vr180 = new ImmersiveExport.Options(ApmpVideo.Layout.STEREO_180, 128, 30, 0, 2000, 64_000, false, 7);
		int[] near = ImmersiveExport.frame(r, Panorama3DTest.scene(), vr180, new float[]{0, 0, 0}, Math3D.quatIdentity(), v, 1_000_000);
		int[] far = ImmersiveExport.frame(r, Panorama3DTest.scene(), vr180, new float[]{0, 0, 0}, Math3D.quatIdentity(), turnOnly(show, cam, 1_000_000), 1_000_000);
		check(width(near, 128, Panorama3DTest.RIGHT) > width(far, 128, Panorama3DTest.RIGHT) * 2, "nearer, bigger: " + width(near, 128, Panorama3DTest.RIGHT) + " " + width(far, 128, Panorama3DTest.RIGHT));

		// a camera's pose and back
		float[] q = Camera3DTrack.rotation(30, -10);
		float[] fwd = Math3D.rotate(q, new float[]{0, 0, -1});
		check(fwd[0] > 0.4 && fwd[1] < -0.1, "heading 30 looks right, pitch -10 down: " + java.util.Arrays.toString(fwd));
		check(Math.abs(-Panorama3D.yawOf(q) - 30) < 0.01, "heading back");
		smoothScreen();
		export();
		System.out.println("CameraTrackTest: ok");
	}

	/**
	 * The card's 2D in VR is filtered (ImmersiveExport.onScreen): a picture of one-pixel black lines on white, made smaller on
	 * the screen, comes out as even greys, every column of the screen's middle row, not as some black and some white columns
	 * (the nearest pixel); and the 2D is drawn larger when the VR is finer (screenScale).
	 */
	static void smoothScreen() {
		int pw = 960, ph = 540;
		int[] lines = new int[pw * ph];
		for (int i = 0; i < lines.length; i++) lines[i] = (i % pw) % 2 == 0 ? 0xff000000 : 0xffffffff;
		ImmersiveExport.Options o = new ImmersiveExport.Options(ApmpVideo.Layout.STEREO_180, 512, 30, 0, 1000, 64_000, false, 0, 70);
		int[] out = ImmersiveExport.onScreen(null, lines, pw, ph, o);
		int e = 512, row = e / 2, extreme = 0, inside = 0;
		for (int x = e / 2 - 60; x < e / 2 + 60; x++) {
			int g = out[row * 2 * e + x] & 255;
			inside++;
			if (g < 60 || g > 195) extreme++;
		}
		check(extreme == 0, "the lines come out grey, not broken up: " + extreme + " of " + inside + " columns black or white");
		check(ImmersiveExport.screenScale(new ImmersiveExport.Options(ApmpVideo.Layout.STEREO_180, 1920, 30, 0, 1000, 64_000, false, 0, 70), 960) == 2
			&& ImmersiveExport.screenScale(new ImmersiveExport.Options(ApmpVideo.Layout.STEREO_180, 1920, 30, 0, 1000, 64_000, false, 0, 120), 960) == 4
			&& ImmersiveExport.screenScale(new ImmersiveExport.Options(ApmpVideo.Layout.MONO_360, 256, 30, 0, 1000, 0, false, 0, 70), 960) == 1,
			"drawn larger for finer VR");
	}

	/** A card with a 3D space and a camera: its timeline turns the camera; exported, the first frame looks ahead, the last right. */
	static void export() throws Exception {
		String ffmpeg = ButtonVideoTools.tool("ffmpeg");
		if (!new java.io.File(ffmpeg).isFile()) { TestSkip.part("no FFmpeg: the export is not checked"); return; }
		java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("hz-vr");
		java.nio.file.Path folder = dir.resolve("Vr.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		for (String[] m : new String[][]{{"Ahead", "0,1.6,-5", "#FF0000"}, {"Right", "5,1.6,0", "#FFFF00"}}) {
			CorePlayerTest.msg(sim, "create model3D \"" + m[0] + "\"");
			CorePlayerTest.msg(sim, "set the position of model3D \"" + m[0] + "\" to " + m[1]);
			CorePlayerTest.msg(sim, "set the color of model3D \"" + m[0] + "\" to \"" + m[2] + "\"");
			CorePlayerTest.msg(sim, "set the unlit of model3D \"" + m[0] + "\" to true");
		}
		CorePlayerTest.msg(sim, "create camera3D \"Eye\"");
		CorePlayerTest.msg(sim, "set the position of camera3D \"Eye\" to 0,1.6,0");
		OCard card = HZ.stack().curCard;
		ONode3D eye = Camera3DTrack.camera(card);
		check(eye != null && eye.name.equals("Eye"), "the card's camera: " + eye);
		double[] pose = Camera3DTrack.pose(eye);
		check(Math.abs(pose[1] - 1.6) < 1e-4 && Math.abs(pose[3]) < 1e-3, "its pose: " + java.util.Arrays.toString(pose));
		Timeline.Target cam = Camera3DTrack.target(eye);
		Show.Def show = new Show.Def("Look round", false, Show.Start.MANUAL, null, false, 1000, null, List.of(),
			List.of(new Show.Motion(0, new Timeline.Track(cam, Timeline.Property.TURN3D, List.of(
				new Timeline.Key(0, 0, 0, Timeline.Curve.LINEAR), new Timeline.Key(900, 90, 0, Timeline.Curve.LINEAR))))), List.of(), List.of());
		// played on the card: the camera the card draws from turns with it; the node itself stays
		card.shows = List.of(show);
		Scene3DPart part = Scene3DPanorama.shown(card);
		check(Math.abs(Panorama3D.yawOf(part.scene().camera.rotation)) < 0.01, "before: ahead");
		CorePlayerTest.msg(sim, "animation seek \"Look round\" of this card to 900\nput the result");
		check(Math.abs(-Panorama3D.yawOf(part.scene().camera.rotation) - 90) < 0.01, "sought to 900 ms: turned right: " + Panorama3D.yawOf(part.scene().camera.rotation));
		check(Math.abs(Camera3DTrack.pose(eye)[3]) < 1e-3, "the camera node itself has not turned");
		CorePlayerTest.msg(sim, "animation stop \"Look round\" of this card");
		check(Math.abs(Panorama3D.yawOf(part.scene().camera.rotation)) < 0.01, "stopped: ahead again");
		leftCard(sim, card, eye, part);
		stackVr(dir, card, eye);
		java.nio.file.Path mov = dir.resolve("look.mov");
		ImmersiveExport.write(card, show, new ImmersiveExport.Options(ApmpVideo.Layout.MONO_360, 128, 10, 0, 1000, 0, false, eye.id),
			mov, false, new MovieExport.Job(), p -> {});
		String info = ApmpVideoTest.probe(mov);
		check(info.contains("nb_frames=10") && info.contains("width=256") && info.contains("projection=equirectangular"), "ten 360° frames: " + info);
		for (int[] f : new int[][]{{0, 0xff0000}, {9, 0xffff00}}) {
			java.nio.file.Path png = dir.resolve("f" + f[0] + ".png");
			Process p = new ProcessBuilder(ffmpeg, "-v", "error", "-i", mov.toString(), "-vf", "select=eq(n\\," + f[0] + ")", "-frames:v", "1", png.toString()).redirectErrorStream(true).start();
			String said = new String(p.getInputStream().readAllBytes());
			check(p.waitFor() == 0, said);
			java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(png.toFile());
			int c = img.getRGB(128, 64);
			check(near(c, 0xff000000 | f[1]), "frame " + f[0] + " middle: " + Integer.toHexString(c));
		}
	}

	/**
	 * A stack timeline turned the card's camera, then the stack went to another card: the card left is drawn again (each frame
	 * of a visual effect: LiveCardTransition, CardRenderer.transitionCard) while the next is current. Its 3D is drawn from where
	 * the timeline left the camera, not from the camera node's own place (it showed the node's view for the whole effect).
	 */
	static void leftCard(PlayerSim sim, OCard card, ONode3D eye, Scene3DPart part) {
		OStack st = HZ.stack();
		Timeline.Target cam = Camera3DTrack.target(eye);
		st.shows = List.of(new Show.Def("Tour", true, Show.Start.MANUAL, null, false, 1000, null, List.of(),
			List.of(new Show.Motion(card.id, new Timeline.Track(cam, Timeline.Property.TURN3D, List.of(
				new Timeline.Key(0, 0, 0, Timeline.Curve.LINEAR), new Timeline.Key(900, 90, 0, Timeline.Curve.LINEAR))))), List.of(), List.of()));
		CorePlayerTest.msg(sim, "animation seek \"Tour\" of this stack to 900");
		check(Math.abs(-Panorama3D.yawOf(part.scene().camera.rotation) - 90) < 0.01, "the stack timeline turned it");
		CorePlayerTest.msg(sim, "go prev card");
		check(st.curCard != card, "on the other card");
		check(Math.abs(Panorama3D.yawOf(part.scene().camera.rotation)) < 0.01, "not the card drawn: the camera's own place");
		float[][] turned = new float[1][];
		Camera3DTrack.drawing(card, () -> turned[0] = part.scene().camera.rotation);
		check(Math.abs(-Panorama3D.yawOf(turned[0]) - 90) < 0.01, "drawn as the card left: where the timeline left it: " + Panorama3D.yawOf(turned[0]));
		// the effect's own drawing of the card left: the right-hand (yellow) box in the middle, not the red one ahead
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(st.width, st.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		CardRenderer.transitionCard(new Java2DGfx(img), st, card, null);
		int c = img.getRGB(st.width / 2, st.height / 2);
		check(near(c, 0xffffff00), "the card left, drawn for the effect, looks right: " + Integer.toHexString(c));
		CorePlayerTest.msg(sim, "animation stop \"Tour\" of this stack");
		st.shows = List.of();
		CorePlayerTest.msg(sim, "go to card id " + card.id);
	}

	/**
	 * A stack timeline in VR (ImmersiveExport.writeStack): it starts on a card without 3D, shown on a screen ahead in a dark
	 * room, then goes to the 3D card, whose camera the timeline turns right: at the end the right-hand (yellow) box is ahead.
	 * The 3D card's own 2D (a blue button in its top left quarter) is over the 3D ahead, as wide as screenDegrees says.
	 */
	static void stackVr(java.nio.file.Path dir, OCard card, ONode3D eye) throws Exception {
		OStack st = HZ.stack();
		int first = st.cardIdList.get(0);
		check(first != card.id && Scene3DPanorama.shown(st.GetCardbyId(first)) == null, "the first card has no 3D");
		Timeline.Target cam = Camera3DTrack.target(eye);
		Show.Def show = new Show.Def("Visit", true, Show.Start.MANUAL, null, false, 1000, null, List.of(),
			List.of(new Show.Motion(card.id, new Timeline.Track(cam, Timeline.Property.TURN3D, List.of(
				new Timeline.Key(500, 0, 0, Timeline.Curve.LINEAR), new Timeline.Key(900, 90, 0, Timeline.Curve.LINEAR))))),
			List.of(new Show.Cut(500, card.id, "")), List.of());
		clearEffect(st);
		OButton blue = new OButton(card, card.newPartId());
		blue.name = "Blue"; blue.left = 0; blue.top = 0; blue.width = st.width / 4; blue.height = st.height / 4;
		blue.style = 2; blue.showName = false; blue.bgColor = new java.awt.Color(0x0000ff); blue.setScript("");
		card.btnList.add(blue); card.partsList.add(blue);
		int wide = blueIn(dir, st, show, first, 70, "visit.mov");
		int narrow = blueIn(dir, st, show, first, 30, "narrow.mov");
		check(wide > 20 && narrow > 0 && narrow * 3 < wide, "the 3D card's 2D over its 3D, smaller at 30° than at 70°: " + narrow + " " + wide);
		// a switch with a visual effect: the 2D goes with the effect ahead, the dark room into the 3D round it
		Show.Def dissolve = new Show.Def("Visit slowly", true, Show.Start.MANUAL, null, false, 1000, null, List.of(), show.motions(),
			List.of(new Show.Cut(300, card.id, "dissolve slowly")), List.of());
		java.nio.file.Path slow = dir.resolve("slow.mov");
		try (StackMovie movie = StackMovie.capture(st, dissolve, first)) {
			ImmersiveExport.writeStack(movie, new ImmersiveExport.Options(ApmpVideo.Layout.MONO_360, 128, 10, 0, 1000, 0, false, 0),
				slow, false, new MovieExport.Job(), p -> {});
		}
		check(ApmpVideoTest.probe(slow).contains("nb_frames=10"), "the switch with its effect in VR");
		card.btnList.remove(blue); card.partsList.remove(blue);
		java.nio.file.Path mov = dir.resolve("visit.mov");
		check(ApmpVideoTest.probe(mov).contains("nb_frames=10") && ApmpVideoTest.probe(mov).contains("projection=equirectangular"), "ten 360° frames");
		String ffmpeg = ButtonVideoTools.tool("ffmpeg");
		java.awt.image.BufferedImage[] f = new java.awt.image.BufferedImage[10];
		for (int i : new int[]{2, 9}) {
			java.nio.file.Path png = dir.resolve("visit" + i + ".png");
			Process p = new ProcessBuilder(ffmpeg, "-v", "error", "-i", mov.toString(), "-vf", "select=eq(n\\," + i + ")", "-frames:v", "1", png.toString()).redirectErrorStream(true).start();
			String said = new String(p.getInputStream().readAllBytes());
			check(p.waitFor() == 0, said);
			f[i] = javax.imageio.ImageIO.read(png.toFile());
		}
		check(near(f[2].getRGB(5, 64), ImmersiveExport.SCREEN_BACKGROUND) && !near(f[2].getRGB(128, 64), ImmersiveExport.SCREEN_BACKGROUND),
			"0.2 s: the first card on a screen ahead in a dark room: " + Integer.toHexString(f[2].getRGB(128, 64)));
		check(near(f[9].getRGB(128, 64), 0xffffff00), "0.9 s: the 3D card, its camera turned right: " + Integer.toHexString(f[9].getRGB(128, 64)));
	}
	/**
	 * A visual effect on 2D that is clear in places (ImmersiveExport.effect2D, a card switch in VR): a wipe from a clear
	 * picture to an opaque red one leaves half red, half clear, and the red exactly red (no dark edge from the clear
	 * pixels' colour); a dissolve half way from clear to red is red at about half its alpha.
	 */
	static void clearEffect(OStack st) {
		int w = 64, h = 32;
		int[] clear = new int[w * h], red = new int[w * h];
		java.util.Arrays.fill(red, 0xffff0000);
		CardVisualEffect wipe = StackMovie.effect(st, "wipe left"), dissolve = StackMovie.effect(st, "dissolve");
		check(wipe != null && dissolve != null, "the effects");
		int[] half = ImmersiveExport.effect2D(wipe, -1, st, clear, red, w, h, 0.5, 0.25);
		int opaque = 0, gone = 0, other = 0;
		for (int c : half) { if (c == 0xffff0000) opaque++; else if ((c >>> 24) == 0) gone++; else other++; }
		check(opaque > w * h / 4 && gone > w * h / 4 && other < w, "wipe: red and clear, nothing between: " + opaque + " " + gone + " " + other);
		int[] fade = ImmersiveExport.effect2D(dissolve, -1, st, clear, red, w, h, 0.5, 0.25);
		long alpha = 0; boolean redOnly = true;
		for (int c : fade) { alpha += c >>> 24; if ((c >>> 24) > 0 && (c & 0xffffff) != 0xff0000) redOnly = false; }
		check(redOnly, "dissolve: what shows is red");
		check(Math.abs(alpha / (double) (w * h) - 127) < 50, "dissolve half way: about half there: " + alpha / (w * h));
	}

	/** The stack timeline in VR with the 2D this many degrees wide: how many blue pixels the last frame has */
	static int blueIn(java.nio.file.Path dir, OStack st, Show.Def show, int first, int degrees, String name) throws Exception {
		java.nio.file.Path mov = dir.resolve(name);
		try (StackMovie movie = StackMovie.capture(st, show, first)) {
			ImmersiveExport.writeStack(movie, new ImmersiveExport.Options(ApmpVideo.Layout.MONO_360, 128, 10, 0, 1000, 0, false, 0, degrees),
				mov, false, new MovieExport.Job(), p -> {});
		}
		java.nio.file.Path png = dir.resolve(name + ".png");
		Process p = new ProcessBuilder(ButtonVideoTools.tool("ffmpeg"), "-v", "error", "-i", mov.toString(), "-vf", "select=eq(n\\,9)", "-frames:v", "1", png.toString()).redirectErrorStream(true).start();
		String said = new String(p.getInputStream().readAllBytes());
		check(p.waitFor() == 0, said);
		java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(png.toFile());
		int n = 0;
		for (int y = 0; y < img.getHeight(); y++) for (int x = 0; x < img.getWidth(); x++) if (near(img.getRGB(x, y), 0xff0000ff)) n++;
		return n;
	}

	static EnumMap<Timeline.Property, Timeline.Key> turnOnly(Show.Def show, Timeline.Target cam, long us) {
		EnumMap<Timeline.Property, Timeline.Key> v = Camera3DTrack.at(show, 0, cam, us);
		v.remove(Timeline.Property.POSITION3D);
		return v;
	}
	/** how many pixels across the middle row of the left eye are this colour */
	static int width(int[] p, int e, int colour) {
		int n = 0;
		for (int x = 0; x < e; x++) if (near(p[(e / 2) * 2 * e + x], colour)) n++;
		return n;
	}
}
