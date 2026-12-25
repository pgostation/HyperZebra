import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A model's outline follows its materials: a material3D whose alpha a script sets to 0 takes its part of the outline with it,
 * and set back to 1 the part has its outline again, by the outline of a toon shader and by the outline property, at rest and
 * posed. Before, the outline kept from the first drawing stayed (Hozuki Night's dropped sword: its black rim in the boy's
 * hand). So does a model3D's own alpha: below 1 its outline showed through it, the whole model in the outline's colour (at 0
 * nothing but that). Drawn again with the same materials, the outline is the same mesh, a pose moved in place (no new mesh each frame).
 */
public class OutlineMaterialTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static ONode3D node(OStack st, String name) {
		for (ONode3D n : Scene3DWorld.of(st.curCard, false).nodes) if (n.name.equals(name)) return n;
		throw new AssertionError("no " + name);
	}
	/** The mesh drawn for a model now, its outline in the last slot */
	private static Render3DScene.Mesh drawn(ONode3D n) {
		Render3DScene.Node r = new Render3DScene.Node();
		n.updateMaterial();
		n.toRender(r);
		return r.mesh;
	}
	private static int[] picture(OStack st) { return Scene3DWorld.of(st.curCard, false).picture(160, 120).getRGB(0, 0, 160, 120, null, 0, 160); }
	/** How many pixels are green, the ball's outline */
	private static int green(int[] picture) {
		int c = 0;
		for (int p : picture) if ((p >> 8 & 255) > 180 && (p >> 16 & 255) < 120 && (p & 255) < 120) c++;
		return c;
	}
	/** How many triangles of a mesh are in a slot */
	private static int in(Render3DScene.Mesh m, int slot) {
		int c = 0;
		for (int s : m.triangleSlots) if (s == slot) c++;
		return c;
	}
	/** Draws a model: its outline has the triangles of every slot, but for one (-1: of every slot) */
	private static Render3DScene.Mesh outlined(ONode3D n, int without, String when) {
		Render3DScene.Mesh body = n.mesh(), m = drawn(n);
		int want = 0, slots = body.slots.size();
		for (int s = 0; s < slots; s++) if (s != without && !body.material(s).noOutline && !body.material(s).blend) want += in(body, s);
		check(m.slots.size() == slots + 1, n.name + " " + when + ": an outline in a slot of its own");
		check(in(m, slots) == want, n.name + " " + when + ": " + in(m, slots) + " triangles in the outline, not " + want);
		check(m.triangleCount() == body.triangleCount() + want, n.name + " " + when + ": the model's own triangles all there");
		check(drawn(n) == m, n.name + " " + when + ": drawn again, the same mesh");
		return m;
	}

	public static void main(String[] args) throws Exception {
		Path folder = Files.createTempDirectory("hz-outline").resolve("Outline.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");

		// two materials (the frame, the cushion); the outline of a toon shader, then the outline property
		for (String look : new String[]{"set the shader of model3D \"%s\" to \"toon\"", "set the outline of model3D \"%s\" to \"0.02, 80,40,20\""}) {
			String name = look.contains("shader") ? "Toon" : "Lined", how = look.contains("shader") ? "toon shader" : "outline property";
			msg(sim, "create model3D \"" + name + "\" from preset \"furniture/chair\" with \"cushion true\"");
			msg(sim, String.format(look, name));
			ONode3D n = node(stack, name);
			check(n.mesh().slots.size() == 2 && in(n.mesh(), 0) > 0 && in(n.mesh(), 1) > 0, "two materials in use");
			String alpha = "set the alpha of material3D 2 of model3D \"" + name + "\" to ";
			outlined(n, -1, how + ", first drawn");
			msg(sim, alpha + "0");
			outlined(n, 1, how + ", alpha 0");
			msg(sim, alpha + "1");
			outlined(n, -1, how + ", alpha 1 again");
			msg(sim, alpha + "0.5");
			Render3DScene.Mesh half = outlined(n, 1, how + ", alpha 0.5");
			msg(sim, alpha + "0.25");
			check(drawn(n) == half, how + ": a part fading out makes no new mesh each step");
		}

		// first drawn with the part away: it comes back with its outline
		msg(sim, "create model3D \"Away\" from preset \"furniture/chair\" with \"cushion true\"");
		msg(sim, "set the shader of model3D \"Away\" to \"toon\"");
		msg(sim, "set the alpha of material3D 2 of model3D \"Away\" to 0");
		outlined(node(stack, "Away"), 1, "first drawn at alpha 0");
		msg(sim, "set the alpha of material3D 2 of model3D \"Away\" to 1");
		outlined(node(stack, "Away"), -1, "then alpha 1");

		// a model3D's own alpha: below 1 no outline shows through it, at 0 nothing is drawn; back at 1 its outline too
		msg(sim, "create model3D \"Ball\"");
		msg(sim, "set the primitive of model3D \"Ball\" to \"sphere 0.5\"");
		msg(sim, "hide model3D \"Ball\"");
		for (String n : new String[]{"Toon", "Lined", "Away"}) msg(sim, "hide model3D \"" + n + "\"");
		int[] nothing = picture(stack);
		msg(sim, "show model3D \"Ball\"");
		msg(sim, "set the outline of model3D \"Ball\" to \"0.03, 0,255,0\"");
		ONode3D ball = node(stack, "Ball");
		outlined(ball, -1, "a ball");
		int[] whole = picture(stack);
		check(green(whole) > 0, "its rim is seen");
		msg(sim, "set the alpha of model3D \"Ball\" to 0.5");
		outlined(ball, 0, "half see-through");
		check(green(picture(stack)) == 0, "no outline through it");
		msg(sim, "set the alpha of model3D \"Ball\" to 0");
		outlined(ball, 0, "at alpha 0");
		check(java.util.Arrays.equals(picture(stack), nothing), "alpha 0: nothing drawn, as hidden");
		msg(sim, "set the alpha of model3D \"Ball\" to 1");
		outlined(ball, -1, "at alpha 1 again");
		check(java.util.Arrays.equals(picture(stack), whole), "alpha 1: as before");
		// cut out, it is drawn solid down to the cutoff and not at all below it
		msg(sim, "set the cutout of model3D \"Ball\" to true");
		msg(sim, "set the alpha of model3D \"Ball\" to 0.8");
		outlined(ball, -1, "cut out, above the cutoff");
		msg(sim, "set the alpha of model3D \"Ball\" to 0.2");
		outlined(ball, 0, "cut out, below the cutoff");
		check(java.util.Arrays.equals(picture(stack), nothing), "below the cutoff: nothing drawn");

		// a posed figure: a part put away and back between two poses, and each pose in place
		msg(sim, "create model3D \"Hero\" from preset \"figure/human\" with \"style toon\"");
		msg(sim, "set the animation of model3D \"Hero\" to \"swing\"");
		ONode3D hero = node(stack, "Hero");
		int part = -1;
		for (int s = 1; s < hero.mesh().slots.size() && part < 0; s++) if (in(hero.mesh(), s) > 0 && !hero.mesh().material(s).noOutline && !hero.mesh().material(s).blend) part = s;
		check(part > 0, "a second material with an outline");
		for (int k = 0; k < 3; k++) {
			int without = k == 1 ? part : -1;
			msg(sim, "set the alpha of material3D " + (part + 1) + " of model3D \"Hero\" to " + (k == 1 ? 0 : 1));
			msg(sim, "set the animationTime of model3D \"Hero\" to " + (0.1 + k * 0.2));
			Render3DScene.Mesh m = outlined(hero, without, "swinging, step " + k);
			float[] was = m.positions.clone();
			int version = m.version;
			msg(sim, "set the animationTime of model3D \"Hero\" to " + (0.2 + k * 0.2));
			check(outlined(hero, without, "swinging on, step " + k) == m && m.version != version, "a new pose in the same mesh");
			check(!java.util.Arrays.equals(was, m.positions), "and moved");
			float[] pose = hero.mesh().positions;
			check(java.util.Arrays.equals(pose, java.util.Arrays.copyOf(m.positions, pose.length)), "the model in its pose");
		}
		System.out.println("OutlineMaterialTest ok");
		System.exit(0);
	}
}
