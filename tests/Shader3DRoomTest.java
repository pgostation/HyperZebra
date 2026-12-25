import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * The shader spec's H1 finish (SHADER-SPEC-ja.md §9): a room - the floor water, a sign hologram, a flag wave, a crate
 * dissolving - made from HyperZebraTalk on a card in the player's loop (PlayerSim). The card's stepFrame moves the crate's
 * dissolve progress until it is gone (drawn as if it were not there); the room is drawn the same by the software renderer and
 * the graphics card's (wgpu, when there is one); saved and opened again it draws the same picture. And
 * tests/hts/shaders3d.test.hts passes under hz test (the same room from a test file).
 */
public class Shader3DRoomTest {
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

	static final int W = 96, H = 72;
	/**
	 * The card's 3D at that scene time (NaN: as it is), without antialiasing: both renderers multisample (each pixel shaded
	 * once), but where a triangle is shaded in a pixel it only partly covers differs (the software renderer: the middle of the
	 * samples it covers), so a shader's lines finer than a pixel (the hologram's) could come out with another contrast
	 */
	private static int[] draw(OStack st, Renderer3D r, float time) {
		Render3DScene s = Scene3DWorld.of(st.curCard, false).scene();
		if (!Float.isNaN(time)) s.time = time;
		s.antialias = 1;
		int[] px = new int[W * H];
		r.render(s, W, H, px);
		return px;
	}
	/** -Dhz.render3d.out=folder writes the pictures compared */
	private static void save(String name, int[] px) {
		String dir = System.getProperty("hz.render3d.out");
		if (dir != null) try {
			java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			img.setRGB(0, 0, W, H, px, 0, W);
			javax.imageio.ImageIO.write(img, "png", new java.io.File(dir, name + ".png"));
		} catch (java.io.IOException e) { throw new RuntimeException(e); }
	}
	private static int differing(int[] a, int[] b, int levels) {
		int off = 0;
		for (int i = 0; i < a.length; i++)
			for (int k = 0; k < 32; k += 8) if (Math.abs((a[i] >>> k & 255) - (b[i] >>> k & 255)) > levels) { off++; break; }
		return off;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-shader-room");
		Path folder = dir.resolve("Room.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);

		// ---- the same room from a test file, under hz test
		Path work = dir.resolve("cli");
		Files.createDirectories(work);
		HzCliTest.Run run = HzCliTest.hz(work, "test", Path.of("tests/hts/shaders3d.test.hts").toAbsolutePath().toString(),
			"--stack", TestData.file("HyperTalk Probe.hzb").getAbsolutePath());
		check(run.code == 0 && run.out.contains("3 passed"), "tests/hts/shaders3d.test.hts under hz test:\n" + run.out + run.err);

		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,1.6,4.5");
		msg(sim, "set the rotation of camera3D \"Eye\" to -12,0,0");
		msg(sim, "create light3D \"Sun\"");
		msg(sim, "create model3D \"Floor\"");
		msg(sim, "set the primitive of model3D \"Floor\" to \"plane 3,3,4,4,8\"");
		msg(sim, "set the shader of model3D \"Floor\" to \"water\"");
		msg(sim, "create model3D \"Sign\"");
		msg(sim, "set the primitive of model3D \"Sign\" to \"box 0.6,0.3,0.02\"");
		msg(sim, "set the position of model3D \"Sign\" to -1.1,1.4,0");
		msg(sim, "set the shader of model3D \"Sign\" to \"hologram\"");
		msg(sim, "create model3D \"Flag\"");
		msg(sim, "set the primitive of model3D \"Flag\" to \"plane 0.6,0.4,1,1,16\"");
		msg(sim, "set the position of model3D \"Flag\" to 1.1,1.4,0");
		msg(sim, "set the rotation of model3D \"Flag\" to 90,0,0");
		msg(sim, "set the shader of model3D \"Flag\" to \"wave\"");
		msg(sim, "set the shaderParam \"amplitude\" of model3D \"Flag\" to 0.08");
		msg(sim, "create model3D \"Crate\"");
		msg(sim, "set the primitive of model3D \"Crate\" to \"box 0.3\"");
		msg(sim, "set the position of model3D \"Crate\" to 0,0.4,1");
		msg(sim, "set the color of model3D \"Crate\" to 200,120,60");
		msg(sim, "set the shader of model3D \"Crate\" to \"dissolve\"");
		msg(sim, "set the shaderParam \"progress\" of model3D \"Crate\" to 0");
		stack.curCard.setScript(String.join("\n",
			"on stepFrame dt",
			"  set the shaderParam \"progress\" of model3D \"Crate\" to min(1, the shaderParam \"progress\" of model3D \"Crate\" + dt * 0.5)",
			"end stepFrame"));

		try (Renderer3D sw = Renderer3D.software()) {
			int[] whole = draw(stack, sw, 0);
			msg(sim, "set the visible of model3D \"Crate\" to false");
			int[] without = draw(stack, sw, 0);
			msg(sim, "set the visible of model3D \"Crate\" to true");
			check(differing(whole, without, 8) > 100, "the crate is in the picture: " + differing(whole, without, 8) + " pixels");

			// ---- the card's stepFrame dissolves it: half way some of it, at 1 none
			long end = sim.nanoTime() + 1_000_000_000L;
			while (sim.nanoTime() < end) sim.turns(1);
			float half = Float.parseFloat(fn(sim, "the shaderParam \"progress\" of model3D \"Crate\""));
			check(half > 0.3f && half < 0.8f, "half way: " + half);
			int[] partly = draw(stack, sw, 0);
			int gone = differing(partly, without, 8), there = differing(whole, without, 8);
			check(gone > 10 && gone < there, "half dissolved: " + gone + " of " + there + " pixels of the crate left");
			end = sim.nanoTime() + 2_000_000_000L;
			while (sim.nanoTime() < end) sim.turns(1);
			check(fn(sim, "the shaderParam \"progress\" of model3D \"Crate\"").equals("1"), "dissolved: " + fn(sim, "the shaderParam \"progress\" of model3D \"Crate\""));
			check(Arrays.equals(draw(stack, sw, 0), without), "dissolved away: drawn as if it were not there");

			// ---- moving: the water, the hologram's lines and the flag move with the game's time
			int[] later = draw(stack, sw, 0.6f);
			check(differing(draw(stack, sw, 0), later, 8) > 100, "the room moves with time");

			// ---- the graphics card's renderer draws the same room
			Renderer3D gpu = Renderer3D.openGpu();
			if (gpu != null) {
				try (gpu) {
					for (float t : new float[]{0, 0.6f, 1.7f}) {
						int[] g = draw(stack, gpu, t), s = draw(stack, sw, t);
						save("room-gpu-" + t, g); save("room-sw-" + t, s);
						int off = differing(g, s, 8);
						check(off * 100 <= 3 * W * H, gpu.name() + " at " + t + " s: " + off + " of " + W * H + " pixels differ from the software renderer");
					}
					msg(sim, "set the shaderParam \"progress\" of model3D \"Crate\" to 0.5");
					int off = differing(draw(stack, gpu, 0), draw(stack, sw, 0), 8);
					check(off * 100 <= 3 * W * H, gpu.name() + " half dissolved: " + off + " pixels differ");
					msg(sim, "set the shaderParam \"progress\" of model3D \"Crate\" to 1");
					System.out.println("Shader3DRoomTest: " + gpu.name() + " draws the room as the software renderer does");
				}
			}

			// ---- saved and opened again: the same picture
			int[] before = draw(stack, sw, 0.6f);
			check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
			sim = PlayerSim.open(folder.toString());
			stack = HZ.stack();
			CorePlayerTest.msg(sim, "go to " + cardId);
			check(fn(sim, "the shader of model3D \"Floor\"").equals("water") && fn(sim, "the shaderParam \"amplitude\" of model3D \"Flag\"").equals("0.08")
				&& fn(sim, "the shaderParam \"progress\" of model3D \"Crate\"").equals("1"), "the shaders back");
			check(Arrays.equals(draw(stack, sw, 0.6f), before), "the same picture after saving and opening again");
		}
		System.out.println("Shader3DRoomTest ok");
	}
}
