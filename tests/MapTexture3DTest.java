import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Normal, occlusion and emissive maps from scripts (3D-BASIC-SPEC-ja.md §4.3): normalTexture, occlusionTexture and
 * emissiveTexture of a model (and of a material3D slot) take what texture takes (checker …, a picture file, none); each
 * changes the picture as glTF's maps do (an emissive map on a model with no emissive colour glows as the picture); none
 * takes it away; all are saved.
 */
public class MapTexture3DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression);
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error")) throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static int[] at;
	private static int luma(PlayerSim sim) {
		sim.turns(3);
		int c = sim.image.getRGB(at[0], at[1]);
		return ((c >> 16) & 255) * 3 + ((c >> 8) & 255) * 6 + (c & 255);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-maps3d");
		Path folder = dir.resolve("M.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		msg(sim, "set the skyColor of this card to 0,0,0");
		msg(sim, "create model3D \"Wall\"");
		msg(sim, "set the primitive of model3D \"Wall\" to \"box 1,1,0.1\"");
		msg(sim, "set the position of model3D \"Wall\" to 0,1,0");
		msg(sim, "set the color of model3D \"Wall\" to 120,120,120");
		String[] p = fn(sim, "screenLoc3D(0.3,1.3,0.1)").split(",");
		at = new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())};
		int plain = luma(sim);

		// emissive: a white map on a model with no emissive colour glows
		msg(sim, "set the emissiveTexture of model3D \"Wall\" to \"checker 2,2,255,255,255,255,255,255\"");
		check(fn(sim, "the emissiveTexture of model3D \"Wall\"").startsWith("checker 2,2"), "emissiveTexture reads back");
		int glowing = luma(sim);
		check(glowing > plain + 300, "the emissive map glows: " + plain + " → " + glowing);
		msg(sim, "set the emissiveTexture of model3D \"Wall\" to none");
		check(fn(sim, "the emissiveTexture of model3D \"Wall\"").isEmpty() && Math.abs(luma(sim) - plain) < 30, "none takes it away");

		// normal: a map that tilts every normal turns the face from the light
		msg(sim, "set the normalTexture of model3D \"Wall\" to \"checker 2,2,255,128,128,255,128,128\"");
		int tilted = luma(sim);
		check(Math.abs(tilted - plain) > 40, "the normal map changes the shading: " + plain + " → " + tilted);
		msg(sim, "set the normalTexture of model3D \"Wall\" to \"checker 2,2,128,128,255,128,128,255\"");
		check(Math.abs(luma(sim) - plain) < 30, "a flat normal map leaves it as it was");
		msg(sim, "set the normalTexture of model3D \"Wall\" to \"checker 2,2,255,128,128,255,128,128\"");

		// occlusion: a black map takes away the ambient light
		msg(sim, "set the ambientIntensity of this card to 2");
		int ambient = luma(sim);
		msg(sim, "set the occlusionTexture of model3D \"Wall\" to \"checker 2,2,0,0,0,0,0,0\"");
		int occluded = luma(sim);
		check(occluded < ambient - 40, "the occlusion map darkens the ambient light: " + ambient + " → " + occluded);

		// saved
		OStack st = HZ.stack();
		st.changed = true;
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "the normalTexture of model3D \"Wall\"").startsWith("checker 2,2,255") && fn(sim, "the occlusionTexture of model3D \"Wall\"").startsWith("checker 2,2,0"), "kept after opening again");
		System.out.println("MapTexture3DTest ok");
	}
}
