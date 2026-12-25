import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * The stack's look of its 3D and the shaders models and material slots choose (SHADER-SPEC-ja.md §11, §12), from HyperTalk:
 * look3D presets and each setting of the stack, a model's shader with its parameters and colour, a material3D's own shader
 * over the model's, wrong values refused, what the renderer is given, the card drawn darker / lighter, saved and opened again.
 */
public class Look3DTest {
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
	private static boolean fails(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error")) return true;
		return false;
	}
	/** The renderer's material of the node named so in the current card's space, slot 0 */
	private static Render3DScene.Material drawn(OStack st, String name) {
		Scene3DPart w = Scene3DWorld.of(st.curCard, false);
		Render3DScene s = w.scene();
		for (ONode3D n : w.nodes) if (n.name.equals(name)) for (Render3DScene.Node r : s.nodes) if (r.id == n.id) return r.material(0);
		throw new AssertionError("not drawn: " + name);
	}
	/** How many materials the node keeps ready for its next frame */
	private static int keptMaterials(OStack st, String name) throws Exception {
		java.lang.reflect.Field kept = ONode3D.class.getDeclaredField("wideMaterials");
		kept.setAccessible(true);
		for (ONode3D n : Scene3DWorld.of(st.curCard, false).nodes) if (n.name.equals(name)) return ((java.util.Map<?, ?>) kept.get(n)).size();
		throw new AssertionError("no such node: " + name);
	}
	private static int middle(OStack st) {
		Scene3DPart w = Scene3DWorld.of(st.curCard, false);
		int[] px = new int[64 * 48];
		new SoftwareRenderer3D().render(w.scene(), 64, 48, px);
		return px[24 * 64 + 32];
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-look3d");
		Path folder = dir.resolve("Look.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,0,4");
		msg(sim, "set the rotation of camera3D \"Eye\" to 0,0,0");
		msg(sim, "create light3D \"Sun\"");
		msg(sim, "create model3D \"Ball\"");
		msg(sim, "set the primitive of model3D \"Ball\" to \"sphere 1\"");
		msg(sim, "set the position of model3D \"Ball\" to 0,0,0");
		msg(sim, "set the color of model3D \"Ball\" to 128,128,128");

		// ---- the stack's look
		check(fn(sim, "the look3D of this stack").equals("standard") && fn(sim, "the exposure3D of this stack").equals("0"), "standard to begin with");
		int plain = middle(stack);
		msg(sim, "set the look3D of this stack to \"film\"");
		check(fn(sim, "the look3D of this stack").equals("film") && fn(sim, "the toneMap3D of this stack").equals("filmic") && fn(sim, "the exposure3D of this stack").equals("0.5"), "a preset sets its values");
		msg(sim, "set the look3D of this stack to \"standard\"");
		msg(sim, "set the exposure3D of this stack to 1.5");
		check(fn(sim, "the look3D of this stack").equals("custom"), "a value changed: custom");
		check(Scene3DWorld.of(stack.curCard, false).scene().look.exposure == 1.5f, "the renderer gets the look");
		int brighter = middle(stack);
		check((brighter >> 16 & 255) > (plain >> 16 & 255) + 30, "the card's 3D brighter: " + Integer.toHexString(brighter) + " against " + Integer.toHexString(plain));
		msg(sim, "set the tint3D of this stack to 255,220,200");
		msg(sim, "set the skyLight3D of this stack to 200,220,255");
		msg(sim, "set the vignette3D of this stack to 0.4");
		check(fn(sim, "the tint3D of this stack").equals("255,220,200") && fn(sim, "the vignette3D of this stack").equals("0.4"), "colours and numbers read back");
		check(fails(sim, "set the toneMap3D of this stack to \"bright\""), "toneMap3D is none or filmic");
		check(fails(sim, "set the defaultShader3D of this stack to \"wave\""), "a wave cannot be every model's");
		check(fails(sim, "set the look3D of this stack to \"sunny\""), "no such look");
		// HyperCard's dots
		msg(sim, "set the dither3D of this stack to \"atkinson\"");
		check(fn(sim, "the dither3D of this stack").equals("atkinson") && fn(sim, "the ditherSize3D of this stack").equals("1"), "dither3D");
		java.awt.image.BufferedImage pic = Scene3DWorld.of(stack.curCard, false).picture(64, 48);
		int odd = 0;
		for (int y = 0; y < 48; y++) for (int x = 0; x < 64; x++) { int p = pic.getRGB(x, y); if (p != 0xff000000 && p != 0xffffffff && p != 0) odd++; }
		check(odd == 0, "the card's 3D in black and white dots: " + odd + " other pixels");
		check(fails(sim, "set the dither3D of this stack to \"floyd\""), "no such dither");
		msg(sim, "set the look3D of this stack to \"hypercard\"");
		check(fn(sim, "the look3D of this stack").equals("hypercard"), "the HyperCard look");
		// bloom and paper (Post3D on the finished picture)
		msg(sim, "set the look3D of this stack to \"standard\"");
		msg(sim, "set the emissive of model3D \"Ball\" to 255,255,255");
		java.awt.image.BufferedImage before = Scene3DWorld.of(stack.curCard, false).picture(64, 48);
		int[] plainPic = before.getRGB(0, 0, 64, 48, null, 0, 64);
		msg(sim, "set the bloom3D of this stack to 1.5");
		check(fn(sim, "the bloom3D of this stack").equals("1.5,0.7,12") && fn(sim, "the look3D of this stack").equals("custom"), "bloom3D: the rest its defaults: " + fn(sim, "the bloom3D of this stack"));
		int[] glowPic = Scene3DWorld.of(stack.curCard, false).picture(64, 48).getRGB(0, 0, 64, 48, null, 0, 64);
		int lighter = 0;
		for (int i = 0; i < plainPic.length; i++) if ((glowPic[i] >> 8 & 255) > (plainPic[i] >> 8 & 255) + 8) lighter++;
		check(lighter > 50, "the glowing ball lights round itself: " + lighter);
		check(fails(sim, "set the bloom3D of this stack to \"a lot\""), "bloom3D needs numbers");
		msg(sim, "set the bloom3D of this stack to empty");
		msg(sim, "set the paper3D of this stack to \"0.8,canvas\"");
		check(fn(sim, "the paper3D of this stack").equals("0.8,canvas"), "paper3D");
		check(fails(sim, "set the paper3D of this stack to \"1,silk\""), "no such paper");
		msg(sim, "set the paper3D of this stack to empty");
		check(Arrays.equals(plainPic, Scene3DWorld.of(stack.curCard, false).picture(64, 48).getRGB(0, 0, 64, 48, null, 0, 64)), "none: the picture as before");
		msg(sim, "set the emissive of model3D \"Ball\" to 0,0,0");
		msg(sim, "set the look3D of this stack to \"watercolor\"");
		check(fn(sim, "the defaultShader3D of this stack").equals("watercolor") && !fn(sim, "the paper3D of this stack").isEmpty(), "the watercolour look");
		msg(sim, "set the look3D of this stack to \"standard\"");
		msg(sim, "set the exposure3D of this stack to 1.5");
		msg(sim, "set the tint3D of this stack to 255,220,200");
		msg(sim, "set the skyLight3D of this stack to 200,220,255");
		msg(sim, "set the vignette3D of this stack to 0.4");
		msg(sim, "set the defaultShader3D of this stack to \"rim\"");
		check(drawn(stack, "Ball").shader == Shaders3D.INHERIT && Shaders3D.of(Scene3DWorld.of(stack.curCard, false).scene(), drawn(stack, "Ball")) == Shaders3D.RIM, "a model that chose none takes the stack's");

		// ---- a model's shader, its parameters and colour
		msg(sim, "set the shader of model3D \"Ball\" to \"toon\"");
		check(fn(sim, "the shader of model3D \"Ball\"").equals("toon") && fn(sim, "the shaderParams of model3D \"Ball\"").equals("steps=3,softness=0.08,highlight=0.05,rim=0.35,outline=0.008"), "toon with its defaults: " + fn(sim, "the shaderParams of model3D \"Ball\""));
		check(fn(sim, "the shaderColor of model3D \"Ball\"").equals("124,134,168"), "the toon shadow's colour");
		check(Scene3DWorld.of(stack.curCard, false).nodes.stream().anyMatch(n -> n.name.equals("Ball") && n.toonOutline().startsWith("0.008")), "a toon model gets an outline");
		msg(sim, "set the shaderParams of model3D \"Ball\" to \"outline=0\"");
		check(Scene3DWorld.of(stack.curCard, false).nodes.stream().anyMatch(n -> n.name.equals("Ball") && n.toonOutline().isEmpty()), "outline 0: none");
		// watercolour: its parameters, its outline
		msg(sim, "set the shader of model3D \"Ball\" to \"watercolor\"");
		check(fn(sim, "the shaderParams of model3D \"Ball\"").equals("steps=3,bleed=0.3,edges=0.5,grain=0.3,mottle=0.35,outline=0.006"), "watercolour with its defaults: " + fn(sim, "the shaderParams of model3D \"Ball\""));
		msg(sim, "set the shaderParams of model3D \"Ball\" to \"mottle=0.8,outline=0.01\"");
		check(drawn(stack, "Ball").shader == Shaders3D.WATERCOLOR && drawn(stack, "Ball").shaderParams[4] == 0.8f, "the renderer gets watercolour");
		check(Scene3DWorld.of(stack.curCard, false).nodes.stream().anyMatch(n -> n.name.equals("Ball") && n.toonOutline().startsWith("0.01")), "a watercolour model gets an outline");
		msg(sim, "set the shader of model3D \"Ball\" to \"rim\"");
		msg(sim, "set the shaderParams of model3D \"Ball\" to \"width=4\"");
		msg(sim, "set the shaderColor of model3D \"Ball\" to 255,0,0");
		check(fn(sim, "the shaderParams of model3D \"Ball\"").equals("strength=1,width=4") && fn(sim, "the shaderColor of model3D \"Ball\"").equals("255,0,0"), "params by name, the rest default");
		msg(sim, "set the shaderParams of model3D \"Ball\" to \"2,5\"");
		check(fn(sim, "the shaderParams of model3D \"Ball\"").equals("strength=2,width=5"), "params by position");
		Render3DScene.Material m = drawn(stack, "Ball");
		check(m.shader == Shaders3D.RIM && m.shaderParams[1] == 5 && m.shaderColor == 0xff0000, "the renderer gets the model's shader");
		check(fails(sim, "set the shader of model3D \"Ball\" to \"plasma\""), "no such shader");
		check(fails(sim, "set the shaderParams of model3D \"Ball\" to \"glow=2\""), "no such parameter");
		// a material slot's own shader wins over the model's
		msg(sim, "set the shader of material3D 1 of model3D \"Ball\" to \"hologram\"");
		check(fn(sim, "the shader of material3D 1 of model3D \"Ball\"").equals("hologram"), "the slot's own");
		check(drawn(stack, "Ball").shader == Shaders3D.HOLOGRAM && Shading3D.blended(drawn(stack, "Ball")), "the slot's shader drawn, see-through");
		msg(sim, "set the shader of material3D 1 of model3D \"Ball\" to empty");
		check(drawn(stack, "Ball").shader == Shaders3D.RIM, "taken away: the model's again");
		check(fails(sim, "set the shaderParams of material3D 1 of model3D \"Ball\" to 1"), "a slot's params need its shader");
		msg(sim, "set the paper3D of this stack to \"0.5,watercolor\"");
		msg(sim, "set the bloom3D of this stack to \"0.8,0.6,20\"");
		msg(sim, "create model3D \"Cat\"");
		msg(sim, "set the shader of model3D \"Cat\" to \"watercolor\"");
		msg(sim, "set the shaderParams of model3D \"Cat\" to \"grain=0.9\"");
		msg(sim, "set the shader of material3D 1 of model3D \"Ball\" to \"dissolve\"");
		msg(sim, "set the shaderParams of material3D 1 of model3D \"Ball\" to \"progress=0.3\"");
		// drawn again and again: the materials made for one frame aren't kept (they filled the memory of a long game)
		for (int i = 0; i < 50; i++) check(drawn(stack, "Ball").shader == Shaders3D.DISSOLVE, "the slot's shader in every frame");
		check(keptMaterials(stack, "Ball") <= 1, "no material of an earlier frame kept: " + keptMaterials(stack, "Ball"));

		// ---- saved and opened again
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		stack = HZ.stack();
		CorePlayerTest.msg(sim, "go to " + cardId);
		check(fn(sim, "the exposure3D of this stack").equals("1.5") && fn(sim, "the tint3D of this stack").equals("255,220,200")
			&& fn(sim, "the defaultShader3D of this stack").equals("rim") && fn(sim, "the look3D of this stack").equals("custom"), "the look back");
		check(fn(sim, "the shader of model3D \"Ball\"").equals("rim") && fn(sim, "the shaderParams of model3D \"Ball\"").equals("strength=2,width=5")
			&& fn(sim, "the shaderColor of model3D \"Ball\"").equals("255,0,0"), "the model's shader back");
		check(fn(sim, "the shader of material3D 1 of model3D \"Ball\"").equals("dissolve") && fn(sim, "the shaderParams of material3D 1 of model3D \"Ball\"").startsWith("progress=0.3,"), "the slot's shader back");
		check(fn(sim, "the paper3D of this stack").equals("0.5,watercolor") && fn(sim, "the bloom3D of this stack").equals("0.8,0.6,20"), "bloom and paper back");
		check(fn(sim, "the shader of model3D \"Cat\"").equals("watercolor") && fn(sim, "the shaderParams of model3D \"Cat\"").contains("grain=0.9"), "the watercolour model back");
		msg(sim, "set the look3D of this stack to empty");
		check(fn(sim, "the look3D of this stack").equals("standard") && stack.look3D.text().isEmpty(), "empty: standard");

		// ---- a model's shader reaches the nodes in it that chose none (a child, a grandchild), not those with their own
		msg(sim, "create model3D \"Body\"");
		msg(sim, "create model3D \"Arm\"");
		msg(sim, "set the parent of model3D \"Arm\" to model3D \"Body\"");
		msg(sim, "create model3D \"Hand\"");
		msg(sim, "set the parent of model3D \"Hand\" to model3D \"Arm\"");
		msg(sim, "create model3D \"Badge\"");
		msg(sim, "set the parent of model3D \"Badge\" to model3D \"Body\"");
		msg(sim, "set the shader of model3D \"Badge\" to \"rim\"");
		msg(sim, "set the shader of model3D \"Body\" to \"hologram\"");
		msg(sim, "set the shaderParams of model3D \"Body\" to \"lines=30\"");
		msg(sim, "set the shaderColor of model3D \"Body\" to 0,255,0");
		Render3DScene.Material hand = drawn(stack, "Hand");
		check(drawn(stack, "Arm").shader == Shaders3D.HOLOGRAM && hand.shader == Shaders3D.HOLOGRAM && hand.shaderParams[0] == 30 && hand.shaderColor == 0x00ff00, "child and grandchild drawn with the model's shader");
		check(fn(sim, "the shader of model3D \"Hand\"").isEmpty(), "a script reads the child's own (none)");
		check(drawn(stack, "Badge").shader == Shaders3D.RIM, "a child with its own keeps it");
		check(Scene3DWorld.of(stack.curCard, false).nodes.stream().filter(n -> n.name.equals("Hand")).allMatch(ONode3D::movingShader), "a moving shader taken from the parent keeps frames coming");
		msg(sim, "set the shader of model3D \"Arm\" to \"toon\"");
		check(drawn(stack, "Hand").shader == Shaders3D.TOON && drawn(stack, "Arm").shader == Shaders3D.TOON, "the nearest one that chose one");
		msg(sim, "set the shader of model3D \"Body\" to empty");
		msg(sim, "set the shader of model3D \"Arm\" to empty");
		check(drawn(stack, "Hand").shader == Shaders3D.INHERIT, "taken away: none again");
		msg(sim, "set the parent of model3D \"Hand\" to empty");
		msg(sim, "set the shader of model3D \"Body\" to \"wave\"");
		check(drawn(stack, "Hand").shader == Shaders3D.INHERIT, "no longer in it: not taken");
		System.out.println("Look3DTest: OK");
		System.exit(0);
	}
}
