import java.awt.Color;
import java.awt.Graphics2D;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Vision Pro immersive video (ApmpVideo; VR-SPEC-ja.md §8): the 'vexu' box is what Apple's projected media profile asks for
 * (360°: proj/prji equi; VR180: eyes/stri both eyes, hero left, cams/blin baseline, proj/prji hequ, pack/pkin side); options
 * refuse sizes that are not the layout's shape; with FFmpeg (libx265), written and converted movies are HEVC 'hvc1' that FFmpeg
 * reads back as equirectangular / half-equirectangular side-by-side stereo with the baseline, with AAC sound, decoding to the
 * end; the same frames give the same movie twice; a movie whose box is before its samples, or already marked, is refused;
 * a cancelled export leaves nothing behind and the old file as it was.
 */
public class ApmpVideoTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		boxes();
		options();
		eyes();
		video();
		System.out.println("ApmpVideoTest: ok");
	}

	static void boxes() {
		String mono = new String(ApmpVideo.vexu(ApmpVideo.Layout.MONO_360, 0), java.nio.charset.StandardCharsets.ISO_8859_1);
		check(mono.length() == 8 + 8 + 16 && mono.startsWith("\0\0\0 vexu\0\0\0\u0018proj\0\0\0\u0010prji\0\0\0\0equi"), "360° mono: vexu/proj/prji equi: " + mono);
		byte[] s = ApmpVideo.vexu(ApmpVideo.Layout.STEREO_180, 64_000);
		String st = new String(s, java.nio.charset.StandardCharsets.ISO_8859_1);
		int stri = st.indexOf("stri"), hero = st.indexOf("hero"), blin = st.indexOf("blin");
		check(st.indexOf("eyes") > 0 && stri > 0 && s[stri + 8] == 3, "both eyes");
		check(hero > 0 && s[hero + 8] == 1, "the left eye is the hero");
		check(blin > 0 && ((s[blin + 8] & 255) << 24 | (s[blin + 9] & 255) << 16 | (s[blin + 10] & 255) << 8 | (s[blin + 11] & 255)) == 64_000, "baseline 64 mm in micrometres");
		check(st.contains("prji\0\0\0\0hequ") && st.contains("pkin\0\0\0\0side"), "half equirectangular, side by side");
		check(((s[0] & 255) << 24 | (s[1] & 255) << 16 | (s[2] & 255) << 8 | (s[3] & 255)) == s.length, "one box of its size");
	}

	/** VR180 from a 3D scene: each eye the half sphere ahead, the eyes apart: a near box seen more to the right by the left eye */
	static void eyes() {
		Render3DScene s = Panorama3DTest.scene();
		Render3DScene.Node near = new Render3DScene.Node();
		near.mesh = Primitives3D.box(0.02f, 0.02f, 0.02f);
		Render3DScene.Material m = new Render3DScene.Material();
		m.unlit = true; m.baseColor = new float[]{1, 1, 1, 1};
		near.mesh.slots.add(m);
		near.world = Math3D.trs(new float[]{0, 0, -0.5f}, Math3D.quatIdentity(), new float[]{1, 1, 1});
		s.nodes.add(near);
		int e = 256;
		int[] p = Panorama3D.render180(Renderer3D.software(), s, e, 0.064);
		check(p.length == 2 * e * e, "two square eyes side by side");
		int mid = e / 2;
		for (int eye = 0; eye < 2; eye++) {
			int o = eye * e;
			check(near(p[(mid - 2) * 2 * e + o + mid], Panorama3DTest.AHEAD), "ahead in the middle of eye " + eye);
			check(near(p[mid * 2 * e + o + 1], Panorama3DTest.LEFT) && near(p[mid * 2 * e + o + e - 2], Panorama3DTest.RIGHT), "left and right at the edges of eye " + eye);
			check(near(p[2 * 2 * e + o + mid], Panorama3DTest.UP) && near(p[(e - 3) * 2 * e + o + mid], Panorama3DTest.DOWN), "up and down of eye " + eye);
		}
		for (int x = 0; x < 2 * e; x++) check(!near(p[mid * 2 * e + x], Panorama3DTest.BEHIND), "nothing behind in VR180");
		double[] at = new double[2];
		for (int eye = 0; eye < 2; eye++) {
			int n = 0; double sum = 0;
			for (int x = 0; x < e; x++) if (near(p[mid * 2 * e + eye * e + x], 0xffffffff)) { n++; sum += x; }
			check(n > 0, "the near box seen by eye " + eye);
			at[eye] = sum / n;
		}
		// 3.2 cm aside at 0.5 m: atan(0.032/0.5) = 3.7° each way, about 5 pixels of 256 over 180°
		check(at[0] - at[1] > 6 && at[0] - at[1] < 15, "the left eye sees it to the right, the right eye to the left: " + at[0] + " " + at[1]);
	}
	private static boolean near(int a, int b) {
		for (int k = 0; k < 24; k += 8) if (Math.abs(((a >> k) & 255) - ((b >> k) & 255)) > 40) return false;
		return true;
	}

	static void options() {
		for (int[] bad : new int[][]{{1024, 1024}, {1025, 512}, {1024, 511}, {9000, 4500}}) {
			boolean refused = false;
			try { new ApmpVideo.Options(ApmpVideo.Layout.MONO_360, bad[0], bad[1], 30, 0); } catch (IllegalArgumentException e) { refused = true; }
			check(refused, "360° refuses " + bad[0] + "x" + bad[1]);
		}
		boolean refused = false;
		try { new ApmpVideo.Options(ApmpVideo.Layout.STEREO_180, 512, 256, 30, 0); } catch (IllegalArgumentException e) { refused = true; }
		check(refused, "VR180 needs a camera distance");
		new ApmpVideo.Options(ApmpVideo.Layout.STEREO_180, 512, 256, 30, 64_000);
	}

	static String probe(Path file) throws Exception {
		Process p = new ProcessBuilder(ButtonVideoTools.tool("ffprobe"), "-v", "error", "-show_streams", "-show_entries",
			"stream=codec_name,codec_tag_string,width,height,nb_frames:stream_side_data", file.toString()).redirectErrorStream(true).start();
		String info = new String(p.getInputStream().readAllBytes());
		p.waitFor();
		return info;
	}
	static boolean decodes(Path file) throws Exception {
		Process p = new ProcessBuilder(ButtonVideoTools.tool("ffmpeg"), "-v", "error", "-i", file.toString(), "-f", "null", "-").redirectErrorStream(true).start();
		String out = new String(p.getInputStream().readAllBytes());
		return p.waitFor() == 0 && out.isBlank();
	}

	static ApmpVideo.Frames frames(int width) {
		return (i, img) -> {
			Graphics2D g = img.createGraphics();
			g.setColor(Color.DARK_GRAY); g.fillRect(0, 0, img.getWidth(), img.getHeight());
			g.setColor(Color.RED); g.fillRect(i * 8 % width, img.getHeight() / 2 - 8, 16, 16);
			g.dispose();
		};
	}

	static void video() throws Exception {
		String ffmpeg = ButtonVideoTools.tool("ffmpeg");
		if (!new java.io.File(ffmpeg).isFile()) { TestSkip.part("no FFmpeg: the videos are not checked"); return; }
		Process enc = new ProcessBuilder(ffmpeg, "-hide_banner", "-encoders").redirectErrorStream(true).start();
		if (!new String(enc.getInputStream().readAllBytes()).contains("libx265")) { enc.waitFor(); TestSkip.part("FFmpeg has no libx265: the videos are not checked"); return; }
		enc.waitFor();
		Path dir = Files.createTempDirectory("hz-apmp");
		Path wav = dir.resolve("beeps.wav");
		Files.write(wav, beeps(2));

		Path mono = dir.resolve("mono.mov");
		ApmpVideo.write(new ApmpVideo.Options(ApmpVideo.Layout.MONO_360, 256, 128, 10, 0), 20, frames(256), ApmpVideo.file(wav), mono, false, new MovieExport.Job(), p -> {});
		String info = probe(mono);
		check(info.contains("codec_name=hevc") && info.contains("codec_tag_string=hvc1") && info.contains("width=256") && info.contains("nb_frames=20"), "HEVC hvc1, 20 frames: " + info);
		check(info.contains("Spherical Mapping") && info.contains("projection=equirectangular") && !info.contains("Stereo 3D"), "360° mono: " + info);
		check(info.contains("codec_name=aac"), "with AAC: " + info);
		check(decodes(mono), "decodes to the end");

		Path stereo = dir.resolve("stereo.mov");
		ApmpVideo.write(new ApmpVideo.Options(ApmpVideo.Layout.STEREO_180, 256, 128, 10, 63_000), 20, frames(256), null, stereo, false, new MovieExport.Job(), p -> {});
		info = probe(stereo);
		check(info.contains("projection=half equirectangular") && info.contains("type=side by side") && info.contains("baseline=63000")
			&& info.contains("primary_eye=left"), "VR180: half equirectangular, side by side, 63 mm, left hero: " + info);
		check(!info.contains("codec_name=aac"), "no sound asked for, none written");
		check(decodes(stereo), "decodes to the end");

		// the same frames twice: the same movie
		Path again = dir.resolve("again.mov");
		ApmpVideo.write(new ApmpVideo.Options(ApmpVideo.Layout.STEREO_180, 256, 128, 10, 63_000), 20, frames(256), null, again, false, new MovieExport.Job(), p -> {});
		check(java.util.Arrays.equals(frameHashes(stereo), frameHashes(again)), "the same pictures from the same frames");

		// converting: a top-bottom VR180 made elsewhere becomes side by side; a 360° one stays as it is
		Path tb = dir.resolve("tb.mp4");
		run(ffmpeg, "-v", "error", "-f", "lavfi", "-i", "testsrc=s=128x256:r=10:d=1", "-f", "lavfi", "-i", "sine=f=440:d=1", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-shortest", tb.toString());
		Path tbOut = dir.resolve("tb.mov");
		ApmpVideo.convert(tb, ApmpVideo.Layout.STEREO_180, ApmpVideo.SourcePacking.TOP_BOTTOM, 64_000, tbOut, false, new MovieExport.Job(), p -> {});
		info = probe(tbOut);
		check(info.contains("width=256") && info.contains("height=128") && info.contains("type=side by side") && info.contains("codec_name=aac"), "top-bottom made side by side, with its sound: " + info);
		String refused = null;
		try { ApmpVideo.convert(tb, ApmpVideo.Layout.MONO_360, ApmpVideo.SourcePacking.SIDE_BY_SIDE, 0, dir.resolve("bad.mov"), false, new MovieExport.Job(), p -> {}); }
		catch (java.io.IOException e) { refused = e.getMessage(); }
		check(refused != null && refused.contains("not twice as wide") && !Files.exists(dir.resolve("bad.mov")), "a tall video is not a 360° one: " + refused);

		// marking: already marked, box before the samples
		refused = null;
		try { ApmpVideo.mark(Files.readAllBytes(mono), ApmpVideo.vexu(ApmpVideo.Layout.MONO_360, 0)); } catch (java.io.IOException e) { refused = e.getMessage(); }
		check(refused != null && refused.contains("already"), "marked once only: " + refused);
		Path fast = dir.resolve("fast.mov");
		run(ffmpeg, "-v", "error", "-i", mono.toString(), "-c", "copy", "-movflags", "+faststart", fast.toString());
		refused = null;
		try { ApmpVideo.mark(Files.readAllBytes(fast), ApmpVideo.vexu(ApmpVideo.Layout.MONO_360, 0)); } catch (java.io.IOException e) { refused = e.getMessage(); }
		check(refused != null, "a movie box before the samples is refused");

		// cancelled: the old file stays, nothing else is left
		byte[] old = Files.readAllBytes(mono);
		MovieExport.Job job = new MovieExport.Job();
		boolean cancelled = false;
		try {
			ApmpVideo.write(new ApmpVideo.Options(ApmpVideo.Layout.MONO_360, 256, 128, 10, 0), 50, (i, img) -> { if (i == 5) job.cancel(); }, null, mono, true, job, p -> {});
		} catch (java.util.concurrent.CancellationException e) { cancelled = true; }
		check(cancelled && java.util.Arrays.equals(old, Files.readAllBytes(mono)), "cancelled: the old movie is kept");
		try (var files = Files.list(dir)) {
			List<String> names = files.map(p -> p.getFileName().toString()).filter(n -> n.startsWith(".hyperzebra-apmp-")).toList();
			check(names.isEmpty(), "no work folder left: " + names);
		}
	}

	static String[] frameHashes(Path file) throws Exception {
		Process p = new ProcessBuilder(ButtonVideoTools.tool("ffmpeg"), "-v", "error", "-i", file.toString(), "-f", "framemd5", "-").redirectErrorStream(true).start();
		String out = new String(p.getInputStream().readAllBytes());
		p.waitFor();
		return out.lines().filter(l -> !l.startsWith("#")).toArray(String[]::new);
	}
	static void run(String... command) throws Exception {
		Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
		String out = new String(p.getInputStream().readAllBytes());
		check(p.waitFor() == 0, String.join(" ", command) + ": " + out);
	}
	static byte[] beeps(int seconds) {
		int rate = ApmpVideo.AUDIO_RATE, n = seconds * rate;
		java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes()).putInt(36 + n * 2).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
			.putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(n * 2);
		for (int i = 0; i < n; i++) b.putShort((short) (i % rate < 2400 ? Math.sin(2 * Math.PI * 1000 * i / rate) * 8000 : 0));
		return b.array();
	}
}
