import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A glTF file's punctual lights (KHR_lights_punctual) become light3D nodes inside the model that read it (3D-BASIC-SPEC-ja.md
 * §6.2): placed as in the file, so they move with the model; colour, intensity, range and type kept, a spot light a spot light with
 * its cone. Reading a file again replaces them (no doubles), also after the stack is saved and opened again.
 */
public class GltfLightsTest {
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
	private static boolean near(String nums, double... want) {
		String[] p = nums.split(",");
		if (p.length != want.length) return false;
		for (int i = 0; i < want.length; i++) if (Math.abs(Double.parseDouble(p[i].trim()) - want[i]) > 1e-3) return false;
		return true;
	}
	private static int count(String lines, String what) {
		int n = 0;
		for (String l : lines.split("\n")) if (l.equals(what)) n++;
		return n;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-gltf-lights");
		GltfTest.Made made = GltfTest.model(null, null);
		String lights = "\"extensionsUsed\":[\"KHR_lights_punctual\"],\"extensions\":{\"KHR_lights_punctual\":{\"lights\":["
			+ "{\"name\":\"Lamp\",\"type\":\"point\",\"color\":[1,0.2140411,0],\"intensity\":40,\"range\":8},"
			+ "{\"name\":\"Daylight\",\"type\":\"directional\",\"intensity\":2},"
			+ "{\"name\":\"Spot\",\"type\":\"spot\",\"spot\":{\"outerConeAngle\":0.5}}]}},";
		String json = made.json.replaceFirst("^\\{", "{" + lights)
			.replace("\"scenes\":[{\"nodes\":[0]}]", "\"scenes\":[{\"nodes\":[0,4]}]")
			.replace("\"children\":[1,2]}", "\"children\":[1,2,3,5]}")
			.replace("\"translation\":[3,0,0]}]", "\"translation\":[3,0,0]},"
				+ "{\"name\":\"LampNode\",\"translation\":[0,2,0],\"extensions\":{\"KHR_lights_punctual\":{\"light\":0}}},"
				+ "{\"name\":\"SunNode\",\"rotation\":[-0.7071068,0,0,0.7071068],\"extensions\":{\"KHR_lights_punctual\":{\"light\":1}}},"
				+ "{\"name\":\"SpotNode\",\"translation\":[1,0,0],\"extensions\":{\"KHR_lights_punctual\":{\"light\":2}}}]");
		check(!json.equals(made.json) && json.contains("SpotNode") && json.contains("[0,4]") && json.contains("[1,2,3,5]"), "test file made: " + json);
		Path glb = dir.resolve("lit.glb");
		Files.write(glb, GltfTest.glb(json, made.bin));

		Path folder = dir.resolve("Lights.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "create model3D \"Room\" from file \"" + glb + "\"");

		String nodes = fn(sim, "the nodes of scene3D \"Stage\"");
		check(count(nodes, "light3D \"Lamp\"") == 1 && count(nodes, "light3D \"Daylight\"") == 1 && count(nodes, "light3D \"Spot\"") == 1,
			"the file's three lights are light3Ds: " + nodes);
		check(fn(sim, "the parent of light3D \"Lamp\"").equals("model3D \"Room\""), "inside the model");
		check(fn(sim, "the lightType of light3D \"Lamp\"").equals("point"), "a point light");
		check(near(fn(sim, "the position of light3D \"Lamp\""), 0, 3, 0), "placed as in the file (Root's translation too): " + fn(sim, "the position of light3D \"Lamp\""));
		check(fn(sim, "the intensity of light3D \"Lamp\"").equals("40") && fn(sim, "the range of light3D \"Lamp\"").equals("8"), "intensity and range");
		String colour = fn(sim, "the color of light3D \"Lamp\"");
		check(colour.equals("255,128,0"), "linear colour as sRGB: " + colour);
		check(fn(sim, "the lightType of light3D \"Daylight\"").equals("directional") && fn(sim, "the intensity of light3D \"Daylight\"").equals("2"), "directional");
		check(near(fn(sim, "the direction of light3D \"Daylight\""), 0, -1, 0), "the node's -Z turned down: " + fn(sim, "the direction of light3D \"Daylight\""));
		check(fn(sim, "the lightType of light3D \"Spot\"").equals("spot"), "a spot light: " + fn(sim, "the lightType of light3D \"Spot\""));
		check(Math.abs(Double.parseDouble(fn(sim, "the outerConeAngle of light3D \"Spot\"")) - Math.toDegrees(0.5)) < 0.01, "its cone from the file: " + fn(sim, "the outerConeAngle of light3D \"Spot\""));

		// they move with the model
		msg(sim, "set the position of model3D \"Room\" to 10,0,0");
		check(near(fn(sim, "the worldPosition of light3D \"Lamp\""), 10, 3, 0), "moves with the model");

		// a light the author added to the model stays; reading the file again replaces only the file's lights
		msg(sim, "create light3D \"Mine\"");
		msg(sim, "set the parent of light3D \"Mine\" to model3D \"Room\"");
		msg(sim, "set the file of model3D \"Room\" to \"" + glb + "\"");
		nodes = fn(sim, "the nodes of scene3D \"Stage\"");
		check(count(nodes, "light3D \"Lamp\"") == 1 && count(nodes, "light3D \"Mine\"") == 1, "no doubles; the author's light kept: " + nodes);

		// kept through a save
		OStack st = HZ.stack();
		st.changed = true;
		check(st.saveXML != null ? st.saveXML.saveStackNow() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + card);
		msg(sim, "set the file of model3D \"Room\" to \"" + glb + "\"");
		nodes = fn(sim, "the nodes of scene3D \"Stage\"");
		check(count(nodes, "light3D \"Lamp\"") == 1 && count(nodes, "light3D \"Daylight\"") == 1 && count(nodes, "light3D \"Mine\"") == 1,
			"after opening again too: " + nodes);
		check(fn(sim, "the modelProblem of model3D \"Room\"").isEmpty(), "the model reads");
		System.out.println("GltfLightsTest ok");
	}
}
