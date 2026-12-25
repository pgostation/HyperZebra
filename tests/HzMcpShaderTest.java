import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The shader spec's H2 finish (SHADER-SPEC-ja.md §9): an AI makes "a pulsing red rim" from shader text through hz mcp, sees
 * it in a screenshot and changes it. As a client runs it: the three shader tools listed; list_shaders3d gives the built-in
 * shaders and the language; describe_shader3d a built-in one's text; set_shader3d with a mistake gives the error and its line
 * and changes nothing; corrected, the model chooses it (set_node3d) and the screenshot has a red rim; changed to blue, the
 * next screenshot has a blue one; reset_stack keeps the changed shader, save_stack writes it into the stack's file (scripts
 * mode), and a shader given up is gone from the file after the next save.
 */
public class HzMcpShaderTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String pulse(String glow, String fresnel) {
		return String.join("\n",
			"shader3D \"pulse\"",
			"  lighting pbr",
			"  param glow color " + glow,
			"  param speed number 0..10 default 2",
			"  emissive = glow * " + fresnel + "(3) * (0.5 + 0.5 * sin(time * speed))",
			"end shader3D");
	}
	/** Pixels whose red (16) or blue (0) is well above the other two */
	static int strong(BufferedImage img, int shift) {
		int n = 0;
		for (int y = 0; y < img.getHeight(); y++)
			for (int x = 0; x < img.getWidth(); x++) {
				int p = img.getRGB(x, y), c = p >>> shift & 255, o1 = p >>> (shift == 16 ? 8 : 16) & 255, o2 = p >>> (shift == 0 ? 8 : 0) & 255;
				if (c > o1 + 70 && c > o2 + 70) n++;
			}
		return n;
	}
	static Path shots;
	static int shotCount;
	static BufferedImage shot(HzMcpTest.Client c) throws Exception {
		HzMcpTest.Result r = c.call("screenshot");
		check(!r.error && r.image != null, "a screenshot: " + r.text());
		Files.write(shots.resolve("shot-" + (++shotCount) + ".png"), r.image);
		return javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(r.image));
	}
	/** Pixels that are not the card's white (the ball) */
	static int drawn(BufferedImage img) {
		int n = 0;
		for (int y = 0; y < img.getHeight(); y++) for (int x = 0; x < img.getWidth(); x++) if ((img.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF) n++;
		return n;
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-shader");
		Files.createDirectories(work.resolve("home"));
		Path stack = work.resolve("Shaders.hzb");
		shots = work;
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);

		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2025-06-18", "capabilities", LspJson.obj(), "clientInfo", LspJson.obj("name", "test", "version", "1")));
			c.send("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
			String tools = LspJson.write(c.request("tools/list", LspJson.obj()));
			for (String n : List.of("list_shaders3d", "describe_shader3d", "set_shader3d")) check(tools.contains("\"" + n + "\""), "the tool " + n + " is listed");

			HzMcpTest.Result r = c.call("open_stack", "path", stack.toString());
			check(!r.error, "opened: " + r.text());
			r = c.call("run_script", "script", String.join("\n",
				"doMenu \"New Card\"",
				"create camera3D \"Eye\"", "set the position of camera3D \"Eye\" to 0,0,3",
				"create light3D \"Sun\"",
				"create model3D \"Ball\"", "set the primitive of model3D \"Ball\" to \"sphere 0.9\"", "set the color of model3D \"Ball\" to 90,90,110"));
			check(!r.error && !r.text().contains("\"error\""), "the ball made: " + r.text());
			BufferedImage plain = shot(c);
			int red0 = strong(plain, 16), blue0 = strong(plain, 0);

			// ---- what there is to choose, and the language
			r = c.call("list_shaders3d");
			Map<String, Object> list = HzMcpTest.m(r.json());
			check(LspJson.write(list.get("builtIn")).contains("\"rim\"") && LspJson.write(list.get("language")).contains("fresnel"), "built-in shaders and the language: " + r.text());
			check(LspJson.list(list, "stack").isEmpty(), "no stack shader yet");
			r = c.call("describe_shader3d", "name", "rim");
			check(!r.error && LspJson.str(r.json(), "text").contains("shader3D \"rim\"") && r.text().contains("\"params\""), "a built-in one's text: " + r.text());

			// ---- a mistake: its line, nothing changed
			r = c.call("set_shader3d", "text", pulse("255,40,30", "frenel"));
			Map<String, Object> m = HzMcpTest.m(r.json());
			check(!r.error && Boolean.FALSE.equals(m.get("applied")), "not applied: " + r.text());
			Object first = LspJson.list(m, "problems").get(0);
			check(LspJson.num(first, "line", 0) == 5 && "error".equals(LspJson.str(first, "severity")) && LspJson.str(first, "message").contains("frenel"),
				"the error and its line: " + r.text());
			check(LspJson.list(HzMcpTest.m(c.call("list_shaders3d").json()), "stack").isEmpty(), "nothing made");

			// ---- corrected: chosen, a red rim in the screenshot
			r = c.call("set_shader3d", "text", pulse("255,40,30", "fresnel"));
			m = HzMcpTest.m(r.json());
			check(Boolean.TRUE.equals(m.get("applied")) && "pulse".equals(m.get("name")) && LspJson.write(m.get("params")).contains("\"speed\"")
				&& Boolean.TRUE.equals(m.get("unsaved")), "made: " + r.text());
			// (speed 0: the pulse held at half - the scene's time is the clock's, and a screenshot at the dark of the pulse has no rim)
			r = c.call("set_node3d", "node", "Ball", "props", LspJson.obj("shader", "pulse", "shaderParams", "speed=0"));
			check(!r.error && HzMcpTest.m(r.json()).get("errors") == null, "chosen: " + r.text());
			BufferedImage red = shot(c);
			if (strong(red, 16) <= red0 + 40) {
				Path keep = Files.createDirectories(Path.of(System.getProperty("java.io.tmpdir"), "hz-mcp-shader-failed"));
				for (int i = 1; i <= shotCount; i++) Files.copy(work.resolve("shot-" + i + ".png"), keep.resolve("shot-" + i + ".png"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				r = c.call("evaluate", "expression", "the shaderParams of model3D \"Ball\" & \"|\" & the shader of model3D \"Ball\" & \"|\" & the shaders3D");
				throw new AssertionError("a red rim: " + strong(red, 16) + " red pixels, " + red0 + " before (drawn " + drawn(red) + ", before " + drawn(plain)
					+ "; pictures in " + keep + "); the model: " + r.text() + "; the server said: " + Files.readString(work.resolve("mcp-stderr.txt")));
			}

			// ---- changed to blue: the next screenshot has a blue rim
			r = c.call("set_shader3d", "name", "pulse", "text", pulse("30,60,255", "fresnel"));
			check(Boolean.TRUE.equals(HzMcpTest.m(r.json()).get("applied")), "made again: " + r.text());
			BufferedImage blue = shot(c);
			check(strong(blue, 0) > blue0 + 40 && strong(blue, 16) <= red0 + 5, "a blue rim now: " + strong(blue, 0) + " blue, " + strong(blue, 16) + " red");
			r = c.call("describe_shader3d", "name", "pulse");
			check(LspJson.str(r.json(), "text").contains("30,60,255"), "its text now: " + r.text());

			// ---- kept over a reset, written by save_stack (scripts), given up
			r = c.call("reset_stack", "run_startup", false);
			check(List.of("pulse").equals(LspJson.list(r.json(), "shadersKept")), "the shader kept: " + r.text());
			r = c.call("evaluate", "expression", "the shaders3D");
			check(LspJson.str(r.json(), "value").endsWith("\npulse"), "the stack has it: " + r.text());
			check(!Files.readString(stack.resolve("_stack.xml")).contains("<shader3d"), "nothing written before save_stack");
			r = c.call("save_stack");
			check(!r.error && List.of("pulse").equals(LspJson.list(r.json(), "shaders")), "saved: " + r.text());
			String xml = Files.readString(stack.resolve("_stack.xml"));
			check(xml.contains("<shader3d name=\"pulse\"") && xml.contains("30,60,255"), "the shader in the stack's file");
			r = c.call("set_shader3d", "name", "pulse", "delete", true);
			check(!r.error && Boolean.TRUE.equals(HzMcpTest.m(r.json()).get("deleted")), "given up: " + r.text());
			r = c.call("save_stack");
			check(!r.error, "saved again: " + r.text());
			check(!Files.readString(stack.resolve("_stack.xml")).contains("<shader3d"), "gone from the file");
		}
		System.out.println("HzMcpShaderTest ok");
	}
}
