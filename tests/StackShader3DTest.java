import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;

/**
 * A stack's own shaders (SHADER-SPEC-ja.md §5.3, §6, H2): a "pulsing red rim" made from shader text and chosen by a model
 * draws a red rim that comes and goes with the scene's time; the software renderer and the graphics card's (wgpu, when there
 * is one) draw it alike, and the graphics card's code is made again when the shader is edited (a blue rim then) or given up
 * (drawn as if none were chosen, the name kept). Saved and opened again it draws the same; a stack whose shader text a later version
 * wrote (this one can't read it) draws its saved graph and writes the text back as it was; the git text form keeps the text
 * in shaders3d/pulse.hzshader. And tests/hts/shaders3d-own.test.hts passes under hz test.
 */
public class StackShader3DTest {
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
	private static int[] draw(OStack st, Renderer3D r, float time) {
		Render3DScene s = Scene3DWorld.of(st.curCard, false).scene();
		s.time = time;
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
	/** How much more of that channel (16 red, 0 blue) the picture has than the other, summed over the pixels */
	private static long more(int[] a, int[] than, int shift) {
		long sum = 0;
		for (int i = 0; i < a.length; i++) sum += Math.max(0, (a[i] >>> shift & 255) - (than[i] >>> shift & 255));
		return sum;
	}

	static String pulse(String glow) {
		return String.join("\n",
			"shader3D \"pulse\"",
			"  lighting pbr",
			"  param glow color " + glow,
			"  param speed number 0..10 default 2",
			"  -- a rim that glows, brighter and darker as time goes",
			"  emissive = glow * fresnel(3) * (0.5 + 0.5 * sin(time * speed))",
			"end shader3D", "");
	}
	/** time * 2 = pi/2 (sin 1: the rim at its brightest) and 3 pi/2 (sin -1: none) */
	static final float BRIGHT = (float) (Math.PI / 4), DARK = (float) (3 * Math.PI / 4);

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-stack-shader");
		Path folder = dir.resolve("Pulse.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);

		// ---- the script words under hz test
		Path work = dir.resolve("cli");
		Files.createDirectories(work);
		HzCliTest.Run run = HzCliTest.hz(work, "test", Path.of("tests/hts/shaders3d-own.test.hts").toAbsolutePath().toString(),
			"--stack", TestData.file("HyperTalk Probe.hzb").getAbsolutePath());
		check(run.code == 0 && run.out.contains("5 passed"), "tests/hts/shaders3d-own.test.hts under hz test:\n" + run.out + run.err);

		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,0,3");
		msg(sim, "create light3D \"Sun\"");
		msg(sim, "create model3D \"Ball\"");
		msg(sim, "set the primitive of model3D \"Ball\" to \"sphere 0.9\"");
		msg(sim, "set the color of model3D \"Ball\" to 90,90,110");

		try (Renderer3D sw = Renderer3D.software()) {
			int[] plain = draw(stack, sw, BRIGHT);
			check(StackShaders3D.create(stack, "pulse", pulse("255,40,30")).equals("pulse"), "made");
			check(stack.changed, "the stack is changed");
			msg(sim, "set the shader of model3D \"Ball\" to \"pulse\"");
			int[] bright = draw(stack, sw, BRIGHT), dark = draw(stack, sw, DARK);
			save("pulse-sw-bright", bright); save("pulse-sw-dark", dark); save("plain", plain);
			check(differing(bright, plain, 8) > 100 && more(bright, plain, 16) > 20 * more(bright, plain, 0),
				"a red rim: " + differing(bright, plain, 8) + " pixels, red " + more(bright, plain, 16) + " blue " + more(bright, plain, 0));
			check(differing(dark, plain, 2) * 100 <= W * H, "no rim at the dark of the pulse: " + differing(dark, plain, 2) + " pixels");

			// ---- the graphics card's renderer: the same; its code made again when the shader is edited or given up
			Renderer3D gpu = Renderer3D.openGpu();
			if (gpu != null) {
				try (gpu) {
					int[] g = draw(stack, gpu, BRIGHT);
					save("pulse-gpu-bright", g);
					check(differing(g, bright, 8) * 100 <= 3 * W * H, gpu.name() + ": " + differing(g, bright, 8) + " pixels differ from the software renderer's red rim");
					check(differing(draw(stack, gpu, DARK), dark, 8) * 100 <= 3 * W * H, gpu.name() + " at the dark of the pulse");

					StackShaders3D.create(stack, "pulse", pulse("30,60,255"));
					int[] blue = draw(stack, gpu, BRIGHT), blueSw = draw(stack, sw, BRIGHT);
					save("pulse-gpu-blue", blue);
					check(more(blueSw, plain, 0) > 20 * more(blueSw, plain, 16), "edited: a blue rim (software)");
					check(differing(blue, blueSw, 8) * 100 <= 3 * W * H, gpu.name() + " draws the edited shader: " + differing(blue, blueSw, 8) + " pixels differ");

					StackShaders3D.delete(stack, "pulse");
					check(fn(sim, "the shader of model3D \"Ball\"").equals("pulse"), "the name kept");
					int[] none = draw(stack, gpu, BRIGHT), noneSw = draw(stack, sw, BRIGHT);
					check(differing(noneSw, plain, 2) * 100 <= W * H, "given up: drawn as if none were chosen (software)");
					check(differing(none, noneSw, 8) * 100 <= 3 * W * H, gpu.name() + " draws it as if none were chosen");
					StackShaders3D.create(stack, "pulse", pulse("255,40,30"));
					check(differing(draw(stack, gpu, BRIGHT), bright, 8) * 100 <= 3 * W * H, gpu.name() + ": made again, the red rim again");
					System.out.println("StackShader3DTest: " + gpu.name() + " draws the stack's shader as the software renderer does, edited and given up");
				}
			} else {
				StackShaders3D.delete(stack, "pulse");
				check(differing(draw(stack, sw, BRIGHT), plain, 2) * 100 <= W * H, "given up: drawn as if none were chosen");
				StackShaders3D.create(stack, "pulse", pulse("255,40,30"));
			}
			check(Arrays.equals(draw(stack, sw, BRIGHT), bright), "made again: the same red rim");

			// ---- a copy of each built-in shader (the shader window's New, Edit… on a built-in one) draws as the built-in one
			for (int i = 1; i < Shaders3D.BUILTIN; i++) {
				String b = Shaders3D.name(i), name = StackShaders3D.of(stack).unusedName(b + " copy");
				check(StackShaders3D.create(stack, name, StackShaders3D.builtInText(b, name)).equals(name), b + " copied");
				msg(sim, "set the shader of model3D \"Ball\" to \"" + b + "\"");
				int[] a = draw(stack, sw, 0.5f);
				msg(sim, "set the shader of model3D \"Ball\" to \"" + name + "\"");
				int[] c = draw(stack, sw, 0.5f);
				check(Arrays.equals(a, c), b + ": its copy draws the same (" + differing(a, c, 0) + " pixels differ)");
				StackShaders3D.delete(stack, name);
			}
			String example = StackShaders3D.of(stack).unusedName("shader");
			StackShaders3D.create(stack, example, StackShaders3D.builtInText("", example));
			msg(sim, "set the shader of model3D \"Ball\" to \"" + example + "\"");
			check(differing(draw(stack, sw, 0), plain, 8) > 50, "the short example glows at the rim");
			StackShaders3D.delete(stack, example);
			msg(sim, "set the shader of model3D \"Ball\" to \"pulse\"");
			check(Arrays.equals(draw(stack, sw, BRIGHT), bright), "the red rim again");
			msg(sim, "set the shaderParam \"speed\" of model3D \"Ball\" to 2");

			// ---- saved and opened again
			check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
			Path xml = folder.resolve("_stack.xml");
			String saved = Files.readString(xml);
			check(saved.contains("<shader3d name=\"pulse\" version=\"1\">") && saved.contains("<graph>{") && saved.contains("fresnel(3)"), "the text and the graph saved");
			sim = PlayerSim.open(folder.toString());
			stack = HZ.stack();
			CorePlayerTest.msg(sim, "go to " + cardId);
			check(fn(sim, "the shaders3D").endsWith("\npulse"), "the stack's shader back: " + fn(sim, "the shaders3D"));
			check(fn(sim, "the shaderParams of model3D \"Ball\"").equals("speed=2"), "the model's choice back");
			check(Arrays.equals(draw(stack, sw, BRIGHT), bright), "the same picture after saving and opening again");

			// ---- the git text form: the text in a file of its own, put back together the same
			LinkedHashMap<String, byte[]> files = StackText.split(saved.getBytes(StandardCharsets.UTF_8));
			check(files.containsKey("shaders3d/pulse.hzshader") && new String(files.get("shaders3d/pulse.hzshader"), StandardCharsets.UTF_8).contains("fresnel(3)"),
				"shaders3d/pulse.hzshader: " + files.keySet());
			check(files.containsKey("shaders3d/pulse.json"), "shaders3d/pulse.json");
			check(StackText.canonical(StackText.assemble(files::get)).equals(StackText.canonical(saved.getBytes(StandardCharsets.UTF_8))), "put back together the same");

			// ---- a text a later version wrote: drawn from the saved graph, the text written back as it was
			String later = saved.replace("  -- a rim that glows", "  future_word 3\n  -- a rim that glows");
			check(!later.equals(saved), "the text changed");
			Files.writeString(xml, later);
			sim = PlayerSim.open(folder.toString());
			stack = HZ.stack();
			CorePlayerTest.msg(sim, "go to " + cardId);
			StackShaders3D.Entry e = StackShaders3D.of(stack).get("pulse");
			check(e != null && e.error != null && e.graph() != null, "drawn from the graph, its error told: " + (e == null ? null : e.error));
			check(Arrays.equals(draw(stack, sw, BRIGHT), bright), "the saved graph draws the same picture");
			stack.changed = true;
			check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved again");
			String back = Files.readString(xml);
			check(back.contains("future_word 3") && back.contains("<graph>{"), "the later text and its graph written back");
		}
		System.out.println("StackShader3DTest ok");
	}
}
