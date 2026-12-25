import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The shader spec's H4 (SHADER-SPEC-ja.md §13): a shader reads the key light - lightDirection, lightColor, lightShadow,
 * ambientLight - and the built-in cel lights itself from it. On a card made from HyperZebraTalk (PlayerSim): a cel ball lit
 * from the right is brighter on the right and from the left on the left; a red sun makes it red; a board's shadow on the
 * cel floor darkens it (cast or not); a strong point light close by is the key light, the sun again when the bulb is far;
 * a card with no light of its own is lit from above (its default sun). Each drawn the same by the graphics card's
 * renderer (wgpu, when there is one). And the code: cel lints clean (its outline parameter is the model's), the generated shaders gate the key light
 * with hzReadsLight, and Godot's include takes the model's origin and its shadow.
 */
public class Shader3DKeyLightTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}

	static final int W = 96, H = 72;
	private static int[] draw(OStack st, Renderer3D r) {
		Render3DScene s = Scene3DWorld.of(st.curCard, false).scene();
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
	/** The sum of r+g+b in the columns [from, to) */
	private static long light(int[] px, int from, int to) {
		long sum = 0;
		for (int y = 0; y < H; y++) for (int x = from; x < to; x++) { int c = px[y * W + x]; sum += (c >> 16 & 255) + (c >> 8 & 255) + (c & 255); }
		return sum;
	}
	/** The ball's left half and right half (it is in the middle, 26 pixels across): r+g+b */
	private static long ballLeft(int[] px) { return box(px, W / 2 - 16, W / 2, 16, 50); }
	private static long ballRight(int[] px) { return box(px, W / 2, W / 2 + 16, 16, 50); }
	private static long box(int[] px, int x0, int x1, int y0, int y1) {
		long sum = 0;
		for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) { int c = px[y * W + x]; sum += (c >> 16 & 255) + (c >> 8 & 255) + (c & 255); }
		return sum;
	}
	/** How many pixels of the rows [y0, y1) by the ball are in cel's pink shadow */
	private static int shadowed(int[] px, int y0, int y1) {
		int n = 0;
		for (int y = y0; y < y1; y++) for (int x = W / 2 - 16; x < W / 2 + 16; x++) { int c = px[y * W + x]; if ((c >> 16 & 255) - (c >> 8 & 255) > 15) n++; }
		return n;
	}
	private static long channel(int[] px, int shift) {
		long sum = 0;
		for (int c : px) sum += c >> shift & 255;
		return sum;
	}

	/** Drawn by the software renderer, and the same by the GPU's when there is one */
	private static int[] both(String name, OStack st, Renderer3D sw, Renderer3D gpu) {
		int[] s = draw(st, sw);
		save("keylight-sw-" + name, s);
		if (gpu != null) {
			int[] g = draw(st, gpu);
			save("keylight-gpu-" + name, g);
			int off = differing(g, s, 8);
			check(off * 100 <= 3 * W * H, gpu.name() + " " + name + ": " + off + " of " + W * H + " pixels differ from the software renderer");
		}
		return s;
	}

	public static void main(String[] args) throws Exception {
		// ---- the code
		String cel = Shaders3DBuiltin.TEXTS[Shaders3D.CEL];
		check(Shaders3D.name(Shaders3D.CEL).equals("cel") && Shaders3D.id("cel") == Shaders3D.CEL && Shaders3D.canBeDefault(Shaders3D.CEL), "cel is built in");
		check(Shaders3D.GRAPHS[Shaders3D.CEL].readsLight() && !Shaders3D.GRAPHS[Shaders3D.TOON].readsLight(), "cel reads the key light, toon does not");
		check(ShaderText3D.lint(cel).isEmpty(), "cel lints clean (its outline is the model's): " + ShaderText3D.lint(cel));
		check(!ShaderText3D.lint("shader3D \"x\"\n  param width number 0..1 default 0.5\n  baseColor = baseColor\nend shader3D").isEmpty(), "another unused parameter is still found");
		String wgsl = Shading3DWgsl.SOURCE;
		check(wgsl.contains("fn hzReadsLight(id: i32) -> bool { return id == " + Shaders3D.CEL + "; }") && wgsl.contains("if (hzReadsLight(i32(D.v[15].y)))"), "WGSL gates the key light");
		String glsl = String.join("\n", Shading3DGlsl.sources());
		check(glsl.contains("bool hzReadsLight(int id) { return id == " + Shaders3D.CEL + "; }") && glsl.contains("vec3 ko = D[3].xyz;"), "GLSL gates the key light");
		String godot = GodotShading3D.include(Shaders3D.GRAPHS);
		check(godot.contains("vec3 ko = MODEL_MATRIX[3].xyz;") && godot.contains("shadowLit(ksh, vWpos, kndl, vShadow.x)") && !godot.contains("D[3].xyz"),
			"Godot's include: the model's origin and its shadow");

		// ---- the key light's rule (Shading3D.keyLight, keyLightAt: §13.3): none; the strongest at the draw's origin, a point
		//      light's by its distance; one turned off is not there
		Render3DScene scene = new Render3DScene();
		Shading3D.Lights none = new Shading3D.Lights(scene);
		float[] k = new float[10];
		check(Shading3D.keyLight(none, 0, 0, 0) == -1, "no light: none");
		Shading3D.keyLightAt(none, null, -1, 0, 0, 0, 0, 1, 0, k);
		check(k[0] == 0 && k[1] == 1 && k[2] == 0 && k[3] == 0 && k[4] == 0 && k[5] == 0 && k[6] == 1, "no light: straight up, none, lit");
		Render3DScene.Light sunL = new Render3DScene.Light(), bulbL = new Render3DScene.Light(), offL = new Render3DScene.Light();
		sunL.direction = new float[] {0, -1, 0};
		bulbL.type = Render3DScene.Light.POINT; bulbL.intensity = 4; bulbL.position = new float[] {1, 0, 0};
		offL.intensity = 100; offL.enabled = false;
		scene.lights.add(offL); scene.lights.add(sunL); scene.lights.add(bulbL);
		Shading3D.Lights two = new Shading3D.Lights(scene);
		check(Shading3D.keyLight(two, 0, 0, 0) == 1, "the bulb 1 m away (4) over the sun (1)");
		check(Shading3D.keyLight(two, -3, 0, 0) == 0, "the sun over the bulb 4 m away (0.25)");
		Shading3D.keyLightAt(two, null, 1, 0, 0, 0, 1, 0, 0, k);
		check(Math.abs(k[0] - 1) < 1e-6 && Math.abs(k[3] - 4) < 1e-5 && k[6] == 1, "toward the bulb, its fall-off: " + java.util.Arrays.toString(k));

		// ---- the card
		Path dir = Files.createTempDirectory("hz-key-light");
		Path folder = dir.resolve("Lit.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,1.2,3");
		msg(sim, "set the rotation of camera3D \"Eye\" to -15,0,0");
		msg(sim, "create light3D \"Sun\"");
		msg(sim, "set the direction of light3D \"Sun\" to -1,-1,0"); // shines toward -x: from the right
		msg(sim, "create model3D \"Floor\"");
		msg(sim, "set the primitive of model3D \"Floor\" to \"plane 6,6\"");
		msg(sim, "set the color of model3D \"Floor\" to 200,200,200");
		msg(sim, "set the shader of model3D \"Floor\" to \"cel\"");
		msg(sim, "set the shaderParam \"outline\" of model3D \"Floor\" to 0");
		msg(sim, "create model3D \"Ball\"");
		msg(sim, "set the primitive of model3D \"Ball\" to \"sphere 0.5\"");
		msg(sim, "set the position of model3D \"Ball\" to 0,0.5,0");
		msg(sim, "set the color of model3D \"Ball\" to 255,255,255");
		msg(sim, "set the shader of model3D \"Ball\" to \"cel\"");
		msg(sim, "set the shaderParam \"rim\" of model3D \"Ball\" to 0");

		Renderer3D gpu = Renderer3D.openGpu();
		try (Renderer3D sw = Renderer3D.software()) {
			// ---- lit from the right, then from the left
			int[] right = both("right", stack, sw, gpu);
			check(ballRight(right) > ballLeft(right) * 11 / 10, "lit from the right: " + ballRight(right) + " against " + ballLeft(right));
			msg(sim, "set the direction of light3D \"Sun\" to 1,-1,0");
			int[] left = both("left", stack, sw, gpu);
			check(ballLeft(left) > ballRight(left) * 11 / 10, "lit from the left: " + ballLeft(left) + " against " + ballRight(left));

			// ---- a red sun: the light's colour
			msg(sim, "set the color of light3D \"Sun\" to 255,0,0");
			int[] red = both("red", stack, sw, gpu);
			check(channel(red, 8) * 10 < channel(left, 8) * 7 && channel(red, 16) * 10 > channel(left, 16) * 8, "a red sun: green " + channel(red, 8) + " (white " + channel(left, 8)
				+ "), red " + channel(red, 16) + " (white " + channel(left, 16) + ")");
			msg(sim, "set the color of light3D \"Sun\" to 255,255,255");

			// ---- a board's shadow on the cel floor: lightShadow
			msg(sim, "set the visible of model3D \"Ball\" to false");
			msg(sim, "set the direction of light3D \"Sun\" to 0,-1,-0.2");
			msg(sim, "set the shadows of light3D \"Sun\" to true");
			msg(sim, "create model3D \"Board\"");
			msg(sim, "set the primitive of model3D \"Board\" to \"box 0.9,0.05,0.9\"");
			msg(sim, "set the position of model3D \"Board\" to 0,1.1,0");
			int[] shaded = both("shadow", stack, sw, gpu);
			msg(sim, "set the castsShadow of model3D \"Board\" to false");
			int[] open = both("no-shadow", stack, sw, gpu);
			int off = differing(shaded, open, 24);
			check(off > 40 && light(shaded, 0, W) < light(open, 0, W), "the board's shadow darkens the floor: " + off + " pixels, " + light(shaded, 0, W) + " against " + light(open, 0, W));
			msg(sim, "set the castsShadow of model3D \"Board\" to true");
			msg(sim, "set the shadows of light3D \"Sun\" to false");
			msg(sim, "set the visible of model3D \"Board\" to false");
			msg(sim, "set the visible of model3D \"Ball\" to true");
			msg(sim, "set the direction of light3D \"Sun\" to 1,-1,0");

			// ---- a strong bulb close by is the key light (from the right); far away the sun is again (from the left)
			msg(sim, "set the intensity of light3D \"Sun\" to 0.3");
			msg(sim, "create light3D \"Bulb\"");
			msg(sim, "set the lightType of light3D \"Bulb\" to \"point\"");
			msg(sim, "set the intensity of light3D \"Bulb\" to 5");
			msg(sim, "set the position of light3D \"Bulb\" to 1.2,0.8,0.8");
			int[] bulb = both("bulb", stack, sw, gpu);
			check(ballRight(bulb) > ballLeft(bulb), "the bulb close by is the key light: " + ballRight(bulb) + " against " + ballLeft(bulb));
			msg(sim, "set the position of light3D \"Bulb\" to 20,0.8,0");
			int[] far = both("far", stack, sw, gpu);
			check(ballLeft(far) > ballRight(far), "the bulb far away: the sun is the key light: " + ballLeft(far) + " against " + ballRight(far));

			// ---- no light of the card's own: the sun from above that a card's world has then (3D-BASIC-SPEC-ja.md §4.1)
			msg(sim, "delete light3D \"Bulb\"");
			msg(sim, "delete light3D \"Sun\"");
			int[] above = both("above", stack, sw, gpu);
			check(shadowed(above, 22, 34) < shadowed(above, 34, 46), "lit from above: the shadow below, " + shadowed(above, 22, 34) + " pixels in it above the middle, "
				+ shadowed(above, 34, 46) + " below");
		} finally {
			if (gpu != null) {
				System.out.println("Shader3DKeyLightTest: " + gpu.name() + " draws the key light as the software renderer does");
				gpu.close();
			}
		}
		System.out.println("Shader3DKeyLightTest ok");
	}
}
