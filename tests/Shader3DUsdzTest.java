import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The shader spec's H3 (SHADER-SPEC-ja.md §9): H1's room - the floor water, a sign hologram, a flag wave, a crate
 * dissolving - written by export scene3D to file as a USDZ file RealityKit (Quick Look, Reality Composer Pro, an app's
 * Entity(named:)) opens on its own:
 *   the package as USDZ wants it: entries stored, each one's data on a 64-byte boundary, the USD text first;
 *   each node's shader a MaterialX material of its own with what the app gives each draw written in (the flag's
 *   amplitude, the crate's progress), the time RealityKit's Time node, the wave a 2.0 geometry modifier;
 *   none of the inputs RealityKit marks constant (Vision Pro's placed view draws a material that names them grey);
 *   it = what the file leaves out, one a line; a card without 3D and a wrong form are errors.
 * (Both 3D exports - this and export panorama3D - were taken by the editors' export before their branches, 2026-12-06.)
 * Where /usr/bin/usdchecker is (macOS), Apple's checker passes the file.
 */
public class Shader3DUsdzTest {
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
	/** what the line's error says (it must have one) */
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error")) return sim.posts.get(i);
		throw new AssertionError(line + ": no error, " + sim.posts.subList(before, sim.posts.size()));
	}

	/**
	 * The line run with the player's host writing files as the desktop's does (ScriptWeb.store): the player's own, like the
	 * browser's, has no disk to write to and says Cannot open URL
	 */
	private static void desktop(PlayerSim sim, String line) {
		UiHost player = UiHost.get();
		UiHost.set(new PlayerUiHost(sim.loop) {
			@Override void scriptWebStore(String address, String value, boolean append) throws xTalkException { ScriptWeb.store(address, value, append); }
		});
		try { msg(sim, line); }
		finally { UiHost.set(player); }
	}

	/** the package's entries by name, in order, after checking each is stored with its data on a 64-byte boundary */
	static Map<String, byte[]> entries(byte[] zip) {
		Map<String, byte[]> out = new LinkedHashMap<>();
		ByteBuffer b = ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN);
		int at = 0;
		while (at + 30 <= zip.length && b.getInt(at) == 0x04034b50) {
			int method = b.getShort(at + 8) & 0xffff;
			int size = b.getInt(at + 18), stored = b.getInt(at + 22);
			int nameLength = b.getShort(at + 26) & 0xffff, extra = b.getShort(at + 28) & 0xffff;
			String name = new String(zip, at + 30, nameLength, StandardCharsets.UTF_8);
			int data = at + 30 + nameLength + extra;
			check(method == 0 && size == stored, name + ": stored, not compressed (method " + method + ")");
			check(data % 64 == 0, name + ": its data starts at " + data + ", not on a 64-byte boundary");
			out.put(name, java.util.Arrays.copyOfRange(zip, data, data + size));
			at = data + size;
		}
		check(at + 4 <= zip.length && b.getInt(at) == 0x02014b50, "the central directory follows the entries");
		return out;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-shader-usdz");
		Path folder = dir.resolve("Room.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);

		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String error = error(sim, "export scene3D to file \"none.usdz\"");
		check(error.contains("There is no 3D on this card"), "a card without 3D: " + error);
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,1.6,4.5");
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
		msg(sim, "set the shaderParam \"progress\" of model3D \"Crate\" to 0.25");

		error = error(sim, "export scene3D to \"room.usdz\"");
		check(error.contains("Use export scene3D to file"), "the wrong form: " + error);

		// ---- written, it = what was left out
		Path file = dir.resolve("room.usdz");
		desktop(sim, "export scene3D to file \"" + file + "\"");
		String notes = fn(sim, "it");
		check(Files.isRegularFile(file), "the file was written: " + file);
		check(notes.contains(UsdzScene3D.NOTE_LIGHTS) && notes.contains(UsdzScene3D.NOTE_TIME), "it says the lights and the clock: " + notes);
		check(!notes.contains(UsdzScene3D.NOTE_PARTICLES) && !notes.contains(UsdzScene3D.NOTE_FOG) && !notes.contains(UsdzScene3D.NOTE_EMPTY),
			"it says only what is left out: " + notes);

		// ---- the package
		Map<String, byte[]> entries = entries(Files.readAllBytes(file));
		String first = entries.keySet().iterator().next();
		check(first.endsWith(".usda"), "the USD text first: " + entries.keySet());
		String usda = new String(entries.get(first), StandardCharsets.UTF_8);
		java.util.regex.Matcher asset = java.util.regex.Pattern.compile("@([^@]+)@").matcher(usda);
		while (asset.find()) check(entries.containsKey(asset.group(1)), "the file has " + asset.group(1) + ": " + entries.keySet());

		// ---- a material for each node's shader, bound to it, with what the app gives each draw
		for (String[] nodeShader : new String[][]{{"Floor", "Water"}, {"Sign", "Hologram"}, {"Flag", "Wave"}, {"Crate", "Dissolve"}}) {
			check(usda.contains("def Material \"" + nodeShader[1] + "\""), "the " + nodeShader[1] + " material");
			int node = usda.indexOf("def Xform \"" + nodeShader[0] + "\"");
			check(node > 0 && usda.indexOf("rel material:binding = </Root/Materials/" + nodeShader[1] + ">", node) > node,
				nodeShader[0] + " wears " + nodeShader[1]);
		}
		check(usda.contains("float inputs:amplitude = 0.08"), "the flag's amplitude written in");
		check(usda.contains("float inputs:progress = 0.25"), "the crate's progress written in");
		check(usda.contains("\"ND_time_float\""), "the moving shaders go by RealityKit's Time node");
		check(usda.contains("\"ND_realitykit_geometrymodifier_2_0_vertexshader\"") && !usda.contains("\"ND_realitykit_geometrymodifier_vertexshader\""),
			"the wave moves the flag's points with the 2.0 geometry modifier");
		for (String constant : new String[]{"applyPostProcessToneMap", "hasPremultipliedAlpha", "inputs:index"})
			check(!usda.contains(constant), "no " + constant + ": Vision Pro's placed view draws a material that has it grey");

		// ---- export panorama3D, which the same hook had kept from its branch as well
		Path png = dir.resolve("view.png");
		desktop(sim, "export panorama3D to file \"" + png + "\" at 256");
		java.awt.image.BufferedImage view = javax.imageio.ImageIO.read(png.toFile());
		check(view != null && view.getWidth() == 256 && view.getHeight() == 128, "export panorama3D wrote a 256x128 PNG: " + view);

		// ---- a shader that reads the key light (SHADER-SPEC-ja.md §13.4): cel, its light written in, and it says so
		msg(sim, "set the shader of model3D \"Crate\" to \"cel\"");
		Path celFile = dir.resolve("cel.usdz");
		desktop(sim, "export scene3D to file \"" + celFile + "\"");
		check(fn(sim, "it").contains(UsdzScene3D.NOTE_KEY_LIGHT), "it says the key light is written in: " + fn(sim, "it"));
		String celUsda = null;
		for (Map.Entry<String, byte[]> e : entries(Files.readAllBytes(celFile)).entrySet()) if (e.getKey().endsWith(".usda")) { celUsda = new String(e.getValue(), StandardCharsets.UTF_8); break; }
		check(celUsda != null && celUsda.contains("def Material \"Cel") && celUsda.contains("inputs:LightDir") && celUsda.contains("inputs:LightColour"),
			"the cel material with its light written in");
		check(!notes.contains(UsdzScene3D.NOTE_KEY_LIGHT), "the room's shaders read no key light");

		// ---- Apple's checker
		if (Files.isExecutable(Path.of("/usr/bin/usdchecker"))) {
			for (Path f : new Path[] {file, celFile}) {
				Process p = new ProcessBuilder("/usr/bin/usdchecker", f.toString()).redirectErrorStream(true).start();
				String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
				check(p.waitFor() == 0 && out.contains("Success"), "usdchecker " + f.getFileName() + ":\n" + out);
			}
		}
		System.out.println("Shader3DUsdzTest ok (" + entries.size() + " entries, " + usda.length() + " characters of USD)");
	}
}
