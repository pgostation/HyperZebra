import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The 3D modeler's version 3 (3D-MODELER-SPEC-ja.md §5, §17): people and animals. Recipes pinned; one topology for every
 * body; three bodies dressed and walking with their feet on the ground and no skin drawn under their clothes; a toon person
 * gripping a sword and swinging it, its outline following (the same shell for every renderer, the toon steps in each
 * shader's uniform); a dog walking and sitting; the tall old person made over MCP; expressions, hand poses, gaze,
 * attach3D, walk speed, build3D; saved and opened again.
 */
public class Modeler3DV3Test {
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
	private static ONode3D node(OStack st, String name) {
		for (ONode3D n : Scene3DWorld.of(st.curCard, false).nodes) if (n.name.equals(name)) return n;
		return null;
	}
	/** The lowest point of a figure's posed mesh (model space) */
	private static float lowest(Presets3D.Made m, String clip, float t) {
		Render3DScene.Mesh posed = m.mesh.posable();
		m.rig.pose(m.rig.clip(clip), t, posed, null);
		float low = Float.MAX_VALUE;
		for (int i = 1; i < posed.positions.length; i += 3) low = Math.min(low, posed.positions[i]);
		return low;
	}

	/** The bounds of an animal's mesh but for its tail (held up standing, laid back sitting): {least x, y, z, greatest x, y, z} */
	private static float[] withoutTail(Presets3D.Made m, Render3DScene.Mesh mesh) {
		GltfAnimation.Piece piece = m.rig.pieces.get(0);
		float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		for (int v = 0; v < mesh.vertexCount(); v++) {
			boolean tail = false;
			for (int q = 0; q < 4; q++) tail |= piece.jointWeights[v * 4 + q] > 0 && m.bones.get(piece.joints[v * 4 + q]).startsWith("tail");
			for (int k = 0; k < 3 && !tail; k++) { b[k] = Math.min(b[k], mesh.positions[v * 3 + k]); b[k + 3] = Math.max(b[k + 3], mesh.positions[v * 3 + k]); }
		}
		return b;
	}

	/** how wide the clothes are at the waist (half; the arms, further out, left out) */
	private static float waist(Presets3D.Made m) {
		float hips = m.skeleton.place("hips")[1], y = hips + 0.45f * (m.skeleton.place("neck")[1] - hips), arm = m.skeleton.place("leftUpperArm")[0] * 0.93f, w = 0;
		for (int v = 0; v < m.mesh.vertexCount(); v++) {
			float x = Math.abs(m.mesh.positions[v * 3]);
			if (Math.abs(m.mesh.positions[v * 3 + 1] - y) < 0.02f && x < arm) w = Math.max(w, x);
		}
		return w;
	}

	public static void main(String[] args) throws Exception {
		// ---- pinned recipes: the same each time
		// (the first version's too: a recipe saved as @1 keeps its shape)
		String[] pinned = {"figure/human@1", "figure/human@1 heads 3, style toon, hair ponytail, bottom skirt", "figure/dog@1", "figure/horse@1", "figure/bird@1", "figure/fish@1",
			"figure/human@2", "figure/human@2 heads 3, style toon, hair ponytail, bottom skirt", "figure/dog@2", "figure/horse@2", "figure/bird@2", "figure/fish@2",
			"figure/human@2 sex female"};
		Presets3D.made(Presets3D.recipe("figure/human face anime", null)); // (made first: its nets are not used for the others)
		StringBuilder got = new StringBuilder();
		for (String p : pinned) got.append(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe(p, null)))).append("L, ");
		if (EXPECTED.length == 0) System.out.println("Modeler3DV3Test: hashes now: " + got);
		else for (int k = 0; k < pinned.length; k++)
			check(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe(pinned[k], null))) == EXPECTED[k], pinned[k] + " changed without a new version: " + got);

		// ---- one topology: every body the same vertices, triangles and bones (with the same clothes)
		String[] bodies = {"figure/human", "figure/human height 1.2, heads 4, build 1, legs 0.2", "figure/human height 2.1, build 0, muscle 1, shoulders 1, age 0.9",
			"figure/human sex female", "figure/human sex female, hips 1, chest 1, build 1"};
		Presets3D.Made[] made = new Presets3D.Made[bodies.length];
		for (int i = 0; i < bodies.length; i++) made[i] = Presets3D.made(Presets3D.recipe(bodies[i], null));
		for (int i = 1; i < bodies.length; i++) {
			check(made[i].mesh.vertexCount() == made[0].mesh.vertexCount() && java.util.Arrays.equals(made[i].mesh.indices, made[0].mesh.indices), "the same topology: " + bodies[i]);
			check(made[i].bones.equals(made[0].bones), "the same bones");
		}
		check(made[0].bones.size() >= 50 && made[0].bones.contains("rightIndexDistal") && made[0].bones.contains("leftThumbMetacarpal") && made[0].bones.contains("upperChest"), "VRM-named bones with fingers: " + made[0].bones.size());
		check(made[0].mesh.triangleCount() > 3000, "a detailed body: " + made[0].mesh.triangleCount());
		for (String clip : new String[]{"idle", "walk", "run", "jump", "sit", "wave", "point", "pickup", "fall", "swim", "dance", "swing"})
			check(made[0].rig.clip(clip) >= 0, "the motion " + clip);
		// three bodies dressed, walking the same walk: the feet stay on the ground, the clothes go with them
		for (Presets3D.Made m : made)
			for (float t = 0; t < 1.1f; t += 0.1f) {
				float low = lowest(m, "walk", t);
				check(Math.abs(low) < 0.04f, "walking feet on the ground: " + low + " at " + t);
			}
		// no skin drawn under the clothes: the shirt and trousers are the body's own surface (in the clothes' slots)
		for (int i : new int[]{0, 3, 4}) {
			Render3DScene.Mesh body = made[i].mesh;
			int skinUnderShirt = 0;
			float hipY = made[i].skeleton.place("hips")[1], neck = made[i].skeleton.place("neck")[1];
			for (int t = 0; t < body.triangleCount(); t++) {
				if (body.triangleSlots[t] != 0) continue;
				float y = 0, x = 0;
				for (int k = 0; k < 3; k++) { y += body.positions[body.indices[t * 3 + k] * 3 + 1] / 3; x += body.positions[body.indices[t * 3 + k] * 3] / 3; }
				if (y > hipY && y < neck - 0.05f && Math.abs(x) < 0.1f) skinUnderShirt++;
			}
			check(skinUnderShirt == 0, "no skin under the shirt: " + skinUnderShirt + " " + bodies[i]);
		}
		// a woman's body: shoulders and waist narrower than a man's; the first version has one body for both
		check(made[3].skeleton.place("leftUpperArm")[0] < made[0].skeleton.place("leftUpperArm")[0] * 0.95f, "a woman's shoulders");
		check(waist(made[3]) < waist(made[0]) * 0.92f, "a woman's waist: " + waist(made[3]) + " " + waist(made[0]));
		check(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe("figure/human@1 sex female", null))) == Modeler3DTest.hash(Presets3D.made(Presets3D.recipe("figure/human@1", null))), "version 1 takes no notice of it");
		check(Presets3D.recipe("figure/human sex female", null).canonical().contains("sex female"), "saved with the recipe");
		// a cartoon's face: the same bones and expressions; version 1 takes no notice of it
		Presets3D.Made cartoon = Presets3D.made(Presets3D.recipe("figure/human face anime, hair twintails, style toon", null));
		check(cartoon.bones.equals(made[0].bones) && cartoon.morphs.equals(made[0].morphs), "a cartoon's head on the same body");
		for (String h : new String[] {"short", "long", "ponytail", "bun", "spiky", "none", "twintails", "bob"}) for (String hat : new String[] {"none", "cap"}) for (String style : new String[] {"smooth", "lowpoly"}) {
			Presets3D.Made m = Presets3D.made(Presets3D.recipe("figure/human face anime, hair " + h + ", hat " + hat + ", style " + style, null));
			for (float v : m.mesh.positions) if (!Float.isFinite(v)) { check(false, "a cartoon's hair " + h + " " + hat + " " + style); break; }
		}
		check(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe("figure/human@1 face anime", null))) == Modeler3DTest.hash(Presets3D.made(Presets3D.recipe("figure/human@1", null))), "version 1 takes no notice of a cartoon's face");
		// uniforms and a hoodie: on every body the same net, sound places; version 1 wears the nearest it has
		for (String top : new String[] {"sailor", "blazer", "hoodie"}) for (String bottom : new String[] {"skirt", "trousers"}) for (String more : new String[] {"", ", face anime", ", style lowpoly"}) {
			String t = "figure/human top " + top + ", bottom " + bottom + ", socks knee" + more;
			Presets3D.Made m = Presets3D.made(Presets3D.recipe(t, null)), w = Presets3D.made(Presets3D.recipe(t + ", sex female, height 1.3, heads 4.5, build 1, hips 1, chest 1, age 0.9", null));
			check(m.mesh.triangleCount() == w.mesh.triangleCount(), "the same net: " + t + " " + m.mesh.triangleCount() + " " + w.mesh.triangleCount());
			for (Presets3D.Made q : new Presets3D.Made[] {m, w}) for (float v : q.mesh.positions) if (!(Math.abs(v) < 3)) { check(false, "a place out of the figure: " + t); break; }
		}
		check(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe("figure/human@1 top sailor", null))) == Modeler3DTest.hash(Presets3D.made(Presets3D.recipe("figure/human@1 top longsleeve", null))), "version 1's sailor");
		// a hand pose bends the finger bones; an expression moves the face
		Map<String, String> hp = Scene3DFigures.handPose(made[0], "grip,right, point,left", null);
		check(hp.get("right").equals("grip") && hp.get("left").equals("point"), "hand poses by side: " + hp);
		check(Scene3DFigures.handPose(made[0], "fist", null) == null && Scene3DFigures.expression(made[0], "smirk", null) == null, "unknown poses and expressions");
		check(Scene3DFigures.expression(made[0], "笑う,0.8", null).get("smile") == 0.8f, "an expression by its Japanese name");

		// ---- animals: every one, its motions; the dog walks and sits with its feet on the ground
		for (String a : new String[]{"quadruped", "dog", "cat", "horse", "cow", "deer", "sheep", "pig", "rabbit", "bear"}) {
			Presets3D.Made m = Presets3D.made(Presets3D.recipe("figure/" + a, null));
			check(m.rig != null && m.rig.clip("walk") >= 0 && m.rig.clip("sit") >= 0 && m.rig.clip("lie") >= 0, a + "'s motions");
			check(m.bones.equals(Presets3D.made(Presets3D.recipe("figure/dog", null)).bones), a + " shares the dog's bones");
		}
		Presets3D.Made dog = Presets3D.made(Presets3D.recipe("figure/dog", null));
		for (float t = 0; t < 0.9f; t += 0.15f) check(Math.abs(lowest(dog, "walk", t)) < 0.03f, "the dog's feet on the ground walking at " + t + ": " + lowest(dog, "walk", t));
		Render3DScene.Mesh sitting = dog.mesh.posable();
		dog.rig.pose(dog.rig.clip("sit"), 1.2f, sitting, null);
		float[] rest = withoutTail(dog, dog.mesh), sat = withoutTail(dog, sitting);
		check(Math.abs(lowest(dog, "sit", 1.2f)) < 0.04f, "sitting on the ground: " + lowest(dog, "sit", 1.2f));
		check(sat[4] > rest[4] + 0.05f && sat[5] - sat[2] < rest[5] - rest[2] - 0.1f, "sitting up: taller and shorter: " + java.util.Arrays.toString(sat));
		check(Presets3D.made(Presets3D.recipe("figure/bird", null)).rig.clip("fly") >= 0 && Presets3D.made(Presets3D.recipe("figure/fish", null)).rig.clip("swim") >= 0, "the bird flies, the fish swims");

		// ---- toon: the steps in every renderer's shading, the same value from the CPU's formula
		Render3DScene.Material toon = new Render3DScene.Material();
		toon.toonSteps = 3;
		check(Shading3DWgsl.drawUniform(new Render3DScene(), Math3D.identity(), false, toon)[60] == 3 && Shading3DWgsl.DRAW_VEC4S == 20, "the GPU gets the steps");
		check(Shading3DWgsl.SOURCE.contains("D.v[15].x") && Shading3DGlsl.class.getDeclaredFields().length > 0, "the WGSL shader rounds the light");
		Render3DScene lit = new Render3DScene();
		lit.lights.add(new Render3DScene.Light());
		Shading3D.Lights lights = new Shading3D.Lights(lit);
		float[] a1 = new float[3], a2 = new float[3], a3 = new float[3];
		float c45 = (float) Math.cos(Math.toRadians(50)), c55 = (float) Math.cos(Math.toRadians(58)), s45 = (float) Math.sin(Math.toRadians(50)), s55 = (float) Math.sin(Math.toRadians(58));
		Shading3D.shade(lights, false, 0.5f, 0.5f, 0.5f, 0, 1, -1, 32, 1, 0, 0, 0, 0, 0, 0, s45, c45, 0, 0, -1, 0, 1, null, 3, a1);
		Shading3D.shade(lights, false, 0.5f, 0.5f, 0.5f, 0, 1, -1, 32, 1, 0, 0, 0, 0, 0, 0, s55, c55, 0, 0, -1, 0, 1, null, 3, a2);
		Shading3D.shade(lights, false, 0.5f, 0.5f, 0.5f, 0, 1, -1, 32, 1, 0, 0, 0, 0, 0, 0, s55, c55, 0, 0, -1, 0, 1, null, 0, a3);
		check(Math.abs(a1[0] - a2[0]) < 1e-5f && Math.abs(a2[0] - a3[0]) > 1e-3f, "toon light in steps: " + a1[0] + " " + a2[0] + " " + a3[0]);

		// ---- in a stack
		Path dir = Files.createTempDirectory("hz-modeler3dv3");
		Path folder = dir.resolve("V3.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "create model3D \"Hero\" from preset \"figure/human\" with \"style toon\"");
		ONode3D hero = node(stack, "Hero");
		check(fn(sim, "the toonSteps of model3D \"Hero\"").equals("3") && fn(sim, "the outline of model3D \"Hero\"").startsWith("0.008"), "toon style: steps and an outline");
		check(fn(sim, "the animations of model3D \"Hero\"").contains("swing") && fn(sim, "the expressions of model3D \"Hero\"").contains("smile"), "its motions and expressions");
		// a sword in its right hand: the fingers close on it, it follows the hand through a swing
		msg(sim, "create model3D \"Sword\" from preset \"prop/sword\"");
		msg(sim, "attach3D model3D \"Sword\" to model3D \"Hero\" at \"rightHand\"");
		check(fn(sim, "the attachBone of model3D \"Sword\"").equals("rightHand") && fn(sim, "the parent of model3D \"Sword\"").contains("Hero"), "held at the right hand");
		ONode3D sword = node(stack, "Sword");
		float[] handAtRest = Scene3DFigures.bone(hero, "rightHand");
		float[] s0 = sword.worldPosition();
		check(Math.abs(s0[0] - handAtRest[12]) < 0.01f && Math.abs(s0[1] - handAtRest[13]) < 0.01f, "the sword in the grip");
		msg(sim, "set the animation of model3D \"Hero\" to \"swing\"");
		msg(sim, "set the animationTime of model3D \"Hero\" to 0.36");
		float[] s1 = sword.worldPosition();
		check(s1[1] > s0[1] + 0.5f, "raised with the arm: " + s1[1] + " from " + s0[1]);
		Render3DScene.Node rn = new Render3DScene.Node();
		hero.toRender(rn);
		Render3DScene.Mesh drawn = rn.mesh;
		Render3DScene.Mesh posed = hero.mesh();
		check(drawn.triangleCount() > posed.triangleCount() * 1.6f && drawn.material(drawn.slots.size() - 1).unlit, "its outline: a shell in an unlit slot");
		check(Math.abs(drawn.positions[1] - posed.positions[1]) < 1e-6f, "the shell made from the pose (it follows the swing)");
		check(rn.material(0).toonSteps == 3 && rn.material(1).toonSteps == 3, "every slot toon");
		Map<String, String> grip = Scene3DFigures.handPose(Scene3DFigures.figure(hero), "grip", null);
		check(grip.size() == 2, "grip");
		// an expression, a hand pose, a gaze
		msg(sim, "set the expression of model3D \"Hero\" to \"smile,0.8\"");
		check(fails(sim, "set the expression of model3D \"Hero\" to \"smirk\""), "no such expression");
		msg(sim, "set the handPose of model3D \"Hero\" to \"point,left\"");
		check(fails(sim, "set the handPose of model3D \"Hero\" to \"fist\""), "no such hand pose");
		msg(sim, "lookAt model3D \"Hero\" toward 3,1.6,2");
		check(fn(sim, "the gaze of model3D \"Hero\"").equals("3,1.6,2") && fn(sim, "the rotation of model3D \"Hero\"").equals("0,0,0"), "lookAt turns a figure's head, not its body");
		float[] headLooking = Scene3DFigures.bone(hero, "head");
		check(headLooking[8] > 0.2f, "the head turned toward +x: " + headLooking[8]);
		// walk speed: as fast as its steps carry it
		msg(sim, "play animation \"walk speed 2.8\" of model3D \"Hero\" looping");
		float pace = Scene3DFigures.figure(hero).paces.get("walk");
		check(Math.abs(Float.parseFloat(fn(sim, "the animationSpeed of model3D \"Hero\"")) - 2.8f / pace) < 0.01f && fn(sim, "the animation of model3D \"Hero\"").equals("walk"), "walk speed 2.8: " + fn(sim, "the animationSpeed of model3D \"Hero\""));
		msg(sim, "stop animation of model3D \"Hero\"");

		// ---- the dog
		msg(sim, "create model3D \"Rex\" from preset \"figure/dog\"");
		msg(sim, "play animation \"sit\" of model3D \"Rex\"");
		check(fn(sim, "the animation of model3D \"Rex\"").equals("sit"), "the dog sits");

		// ---- MCP: a tall old person by numbers
		@SuppressWarnings("unchecked")
		Map<String, Object> old = (Map<String, Object>) HzMcp3D.make(stack, new java.util.LinkedHashMap<>(Map.of("preset", "figure/human", "name", "Elder",
			"params", Map.of("height", 1.95, "age", 0.95, "hat", "brim", "glasses", true), "position", List.of(2, 0, 0))));
		check(String.valueOf(old.get("recipe")).contains("height 1.95") && String.valueOf(old.get("recipe")).contains("age 0.95"), "made over MCP: " + old.get("recipe"));
		List<?> bounds = (List<?>) old.get("bounds");
		check(((Number) bounds.get(4)).doubleValue() > 1.85, "tall: " + bounds);
		ONode3D elder = node(stack, "Elder");
		// set_node3d's script (the tool lists it): as set the script of model3D … does
		@SuppressWarnings("unchecked")
		Map<String, Object> scripted = (Map<String, Object>) HzMcp3D.set(stack, new java.util.LinkedHashMap<>(Map.of("node", "Elder",
			"props", Map.of("script", "on mouseUp\n  beep\nend mouseUp"))));
		check(!scripted.containsKey("errors") && String.join("\n", node(stack, "Elder").scriptList).contains("beep"), "a script set over MCP: " + scripted);
		check(Scene3DPresets.slotLooks(elder).stream().anyMatch(l -> l.startsWith("hair ") && Integer.parseInt(l.substring(5).split(",")[0]) > 150), "grey hair: " + Scene3DPresets.slotLooks(elder));
		@SuppressWarnings("unchecked")
		Map<String, Object> described = (Map<String, Object>) HzMcp3D.describe(Map.of("preset", "figure/human"));
		check(((List<?>) described.get("animations")).contains("walk") && ((List<?>) described.get("handPoses")).contains("grip"), "MCP describes what a figure can do");

		// ---- build3D: a figure walking with a sword in its hand
		Map<String, Object> plan = Map.of("main", List.of(new java.util.LinkedHashMap<>(Map.of("name", "Knight", "preset", "figure/human", "params", Map.of("style", "toon"),
			"animation", "walk", "expression", "angry", "holds", List.of(Map.of("preset", "prop/sword", "at", "rightHand"))))));
		Map<String, Object> result = Scene3DBuild.build(stack.curCard, plan, false);
		check(!result.containsKey("problems") || ((List<?>) result.get("problems")).isEmpty(), "built: " + result);
		ONode3D knight = node(stack, "Knight");
		check(knight.animation.equals("walk") && knight.animationRunning() && knight.expression.equals("angry"), "walking, angry");
		check(knight.children().size() == 1 && knight.children().get(0).attachBone.equals("rightHand"), "holding the sword");

		// ---- saved and opened again
		msg(sim, "set the toonSteps of model3D \"Rex\" to 2");
		msg(sim, "set the outline of model3D \"Rex\" to \"0.02, 80,40,20\"");
		check(fails(sim, "set the outline of model3D \"Rex\" to \"thick\""), "an outline is a width");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		stack = HZ.stack();
		CorePlayerTest.msg(sim, "go to " + cardId);
		check(fn(sim, "the expression of model3D \"Hero\"").equals("smile,0.8") && fn(sim, "the handPose of model3D \"Hero\"").equals("point,left"), "expression and hands back");
		check(fn(sim, "the gaze of model3D \"Hero\"").equals("3,1.6,2") && fn(sim, "the attachBone of model3D \"Sword\"").equals("rightHand"), "gaze and the sword back");
		check(fn(sim, "the toonSteps of model3D \"Rex\"").equals("2") && fn(sim, "the outline of model3D \"Rex\"").equals("0.02, 80,40,20"), "toon back");
		msg(sim, "attach3D model3D \"Sword\" to none");
		check(fn(sim, "the attachBone of model3D \"Sword\"").isEmpty() && fn(sim, "the parent of model3D \"Sword\"").isEmpty(), "let go");
		System.out.println("Modeler3DV3Test: OK");
		System.exit(0);
	}

	/** The hashes of the pinned recipes, in order */
	static final long[] EXPECTED = {-4712268553719157743L, 3683966306379217816L, 2487024642942030661L, -4197329009790548411L, 4013807037234245363L, 5585896261702921870L, 533733789469546805L, 1242751737115673183L, 4042496052611612423L, -4482626393705615415L, 6986368293001664796L, -5676337752520453045L, -3789684957488648192L};
}
