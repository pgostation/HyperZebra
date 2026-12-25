import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The 3D modeler's remaining pieces (3D-MODELER-SPEC-ja.md §14.2, §15.3): fog in the sky's colour, triplanar mapping, moving
 * water, roughness maps, the dungeon (rooms3D), the street network and the town district, the shop's sign as a button in the
 * 3D space (it follows the shop, goes with it), and drawing a path by clicking the ground in the 3D editor.
 */
public class Modeler3DRestTest {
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
	private static ONode3D node(OStack st, String name) {
		for (ONode3D n : Scene3DWorld.of(st.curCard, false).nodes) if (n.name.equals(name)) return n;
		return null;
	}

	public static void main(String[] args) throws Exception {
		// ---- the places, without a stack: the same each time, pinned
		String[] pinned = {"room/dungeon seed 3", "road/network", "town/district blocksx 2, blocksz 2 seed 5"};
		StringBuilder got = new StringBuilder();
		for (String p : pinned) got.append(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe(p, null)))).append("L, ");
		if (EXPECTED.length == 0) System.out.println("Modeler3DRestTest: hashes now: " + got);
		else for (int k = 0; k < pinned.length; k++)
			check(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe(pinned[k], null))) == EXPECTED[k], pinned[k] + " changed without a new version: " + got);
		Presets3D.Made dungeon = Presets3D.made(Presets3D.recipe("room/dungeon rooms 6 seed 3", null));
		check(dungeon.rooms != null && dungeon.rooms.size() >= 4, "a dungeon's rooms: " + (dungeon.rooms == null ? 0 : dungeon.rooms.size()));
		Presets3D.Made town = Presets3D.made(Presets3D.recipe("town/district blocksx 2, blocksz 2, perblock 3, trees true", null));
		check(town.parts.size() == 1 + 4 * 3 + 4 * 4, "streets, 12 buildings, 16 trees: " + town.parts.size());
		check(town.parts.get(1).slotLooks.size() > 0, "a flattened building keeps its materials");
		Presets3D.Made shop = Presets3D.made(Presets3D.recipe("building/shop", null));
		check(shop.part("sign") != null && shop.part("sign").board != null && shop.part("sign").mesh == null, "the shop's sign is a board");
		// a roughness map: green from the height, blue kept whole
		int[] rough = NoiseTexture.pixels(NoiseTexture.recipe("brick size 32", null), NoiseTexture.ROUGHNESS);
		check((rough[0] & 255) == 255, "metallic kept: " + Integer.toHexString(rough[0]));

		Path dir = Files.createTempDirectory("hz-modeler3drest");
		Path folder = dir.resolve("Rest.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");

		// ---- fog in the sky's colour
		msg(sim, "set the sky3D of this card to \"day sunheight 10\"");
		msg(sim, "set the fog of this card to \"sky, 20, 200\"");
		check(fn(sim, "the fog of this card").equals("sky,20,200"), "fog sky: " + fn(sim, "the fog of this card"));
		Scene3DPart world = Scene3DWorld.of(stack.curCard, false);
		Render3DScene sc = world.scene();
		int horizon = world.skyMade().fog & 0xffffff;
		check(sc.fogColor == horizon, "the fog's colour is the sky's at the horizon: " + Integer.toHexString(sc.fogColor) + " " + Integer.toHexString(horizon));

		// ---- triplanar, roughness maps, moving water
		msg(sim, "create model3D \"Rock\" from preset \"nature/rock\"");
		msg(sim, "set the texture of model3D \"Rock\" to \"noise rock\"");
		msg(sim, "set the mapping of model3D \"Rock\" to \"triplanar\"");
		msg(sim, "set the mappingSize of model3D \"Rock\" to 0.5");
		msg(sim, "set the roughnessTexture of model3D \"Rock\" to the texture of model3D \"Rock\"");
		ONode3D rock = node(stack, "Rock");
		rock.updateMaterial();
		check(rock.material.triplanar && rock.material.triplanarSize == 0.5f && rock.material.metallicRoughnessTexture != null, "triplanar and a roughness map on the material");
		float[] u = Shading3DWgsl.drawUniform(new Render3DScene(), Math3D.identity(), false, rock.material);
		check(u[56] == 1 && u[57] == 0.5f && u[50] == 0, "the GPU gets triplanar (and no normal map with it)");
		check(fn(sim, "the mapping of model3D \"Rock\"").equals("triplanar"), "mapping");
		msg(sim, "create model3D \"Lake\" from preset \"ground/water\"");
		check(!fn(sim, "the textureFlow of model3D \"Lake\"").isEmpty(), "water moves: " + fn(sim, "the textureFlow of model3D \"Lake\""));
		ONode3D lake = node(stack, "Lake");
		lake.updateMaterial();
		float u0 = lake.material.uvOffsetU;
		sim.turns(20);
		lake.updateMaterial();
		check(lake.material.uvOffsetU != u0, "its texture moved on");
		msg(sim, "set the textureFlow of model3D \"Lake\" to \"\"");
		lake.updateMaterial();
		check(lake.material.uvOffsetU == 0, "stopped");

		// ---- the shop's sign: a button in the 3D space
		msg(sim, "create model3D \"Shop\" from preset \"building/shop\"");
		check(fn(sim, "the number of buttons").equals("1") && fn(sim, "the space3D of button 1").equals("world"), "the sign is a button in the 3D space");
		msg(sim, "set the name of button 1 to \"BAKERY\"");
		String p0 = fn(sim, "the position3D of button \"BAKERY\"");
		msg(sim, "set the position of model3D \"Shop\" to 10,0,0");
		world.scene();
		String p1 = fn(sim, "the position3D of button \"BAKERY\"");
		check(Float.parseFloat(p1.split(",")[0]) - Float.parseFloat(p0.split(",")[0]) > 9.9f, "the sign follows the shop: " + p0 + " → " + p1);
		msg(sim, "set the recipe of model3D \"Shop\" to \"building/shop width 8\"");
		check(fn(sim, "the number of buttons").equals("1") && fn(sim, "there is a button \"BAKERY\"").equals("true"), "the same sign, its text kept");

		// ---- drawing a path in the editor
		msg(sim, "create model3D \"Ground\" from preset \"ground/plane\"");
		msg(sim, "create model3D \"Path\" from preset \"road/path\"");
		ONode3D path = node(stack, "Path");
		Scene3DEditor ed = new Scene3DEditor(world);
		ed.width = 400; ed.height = 300;
		ed.target = new float[]{0, 0, 0}; ed.distance = 30; ed.pitch = 50;
		ed.startPath(path);
		java.lang.reflect.Method cam = Scene3DEditor.class.getDeclaredMethod("camera"); cam.setAccessible(true); cam.invoke(ed);
		float[][] pts = {{-5, 0, 0}, {5, 0, 0}, {5, 0, 6}};
		for (float[] p : pts) { float[] s = ed.screen(p[0], p[1], p[2]); ed.press(Math.round(s[0]), Math.round(s[1]), false, false); ed.release(); }
		float[] s = ed.screen(5, 0, 6);
		ed.press(Math.round(s[0]), Math.round(s[1]), false, false); // the last point again: done
		check(ed.pathOf == null, "the path is done");
		String drawn = fn(sim, "the path3D of model3D \"Path\"");
		String[] lines = drawn.split("\n");
		check(lines.length >= 3 && Math.abs(Float.parseFloat(lines[0].split(",")[0]) + 5) < 0.3f, "the path where it was clicked: " + drawn);

		// ---- saved and opened again
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		stack = HZ.stack();
		CorePlayerTest.msg(sim, "go to " + cardId);
		check(fn(sim, "the fog of this card").equals("sky,20,200") && fn(sim, "the mapping of model3D \"Rock\"").equals("triplanar"), "fog and mapping back");
		check(!fn(sim, "the roughnessTexture of model3D \"Rock\"").isEmpty() && fn(sim, "the textureFlow of model3D \"Lake\"").isEmpty(), "the roughness map back, the lake still");
		check(fn(sim, "there is a button \"BAKERY\"").equals("true"), "the sign back");
		msg(sim, "delete model3D \"Shop\"");
		check(fn(sim, "the number of buttons").equals("0"), "the sign goes with the shop");
		System.out.println("Modeler3DRestTest: OK");
		System.exit(0);
	}

	/** The hashes of the pinned recipes, in order */
	static final long[] EXPECTED = {4863186396699373758L, -5915989819503797467L, -8577969524560496047L};
}
