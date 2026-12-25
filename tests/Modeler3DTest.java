import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Making 3D things from presets (3D-MODELER-SPEC-ja.md, version 1): recipes (canonical text, defaults, values brought into
 * range, the seed), the same mesh from the same recipe (and the same as when this test was written: a preset changed
 * without a new version fails here, M3), made textures (noise …, the normal map of the same text), material presets, a
 * room's parts as nodes (their scripts kept when the recipe changes, orphanScripts when a part goes, a door that opens),
 * the ground's height3D and bounds3D, sky3D drawn behind everything and its sun, saving only the recipe (no model file) and
 * opening it again, deleting a room with its parts.
 */
public class Modeler3DTest {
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
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("answer:") || sim.posts.get(i).toLowerCase().contains("error")) return sim.posts.get(i);
		return null;
	}
	private static String script(String... lines) { return "\"" + String.join("\" & return & \"", lines) + "\""; }
	private static int pixel(PlayerSim sim, int x, int y) { sim.turns(3); return sim.image.getRGB(x, y) & 0xffffff; }

	/** A mesh's positions and triangles as one number (the same mesh: the same number) */
	static long hash(Render3DScene.Mesh m) {
		long h = 1125899906842597L;
		for (float f : m.positions) h = 31 * h + Math.round(f * 10000);
		for (int i : m.indices) h = 31 * h + i;
		return h;
	}
	static long hash(Presets3D.Made made) {
		long h = made.mesh == null ? 7 : hash(made.mesh);
		for (Presets3D.Part p : made.parts) { h = 31 * h + p.key.hashCode(); if (p.mesh != null) h = 31 * h + hash(p.mesh); }
		return h;
	}

	public static void main(String[] args) throws Exception {
		// ---- recipes, without a stack
		java.util.List<String> problems = new java.util.ArrayList<>();
		Recipe3D r = Presets3D.recipe("room/openings width 99, windows 3, floor tiles, bogus 4 seed 7", problems);
		check(r != null && r.number("width") == 50 && r.integer("windows") == 3 && r.text("floor").equals("tiles") && r.seed == 7, "values read and brought into range: " + r);
		check(problems.size() == 1 && problems.get(0).contains("bogus"), "an unknown parameter is reported, not fatal: " + problems);
		check(r.canonical().startsWith("room/openings@1 width 50, depth 5, height 2.6,") && r.canonical().endsWith(" seed 7"), "canonical: " + r.canonical());
		check(Presets3D.recipe(r.canonical(), null).canonical().equals(r.canonical()), "canonical reads back as itself");
		Recipe3D w = NoiseTexture.recipe("wood rings 8, color1 150,100,60, color2 90,55,30 seed 3", null);
		check(w.colour("color1") == 0x96643C && w.colour("color2") == 0x5A371E && w.integer("rings") == 8, "colours with commas inside: " + w);
		check(Presets3D.recipe("room/box@9", null).version == 1, "a version not made yet is the newest");

		// every preset makes something, the same each time; the shapes' meshes are as they were (M3)
		for (Presets3D.Info i : Presets3D.list()) {
			Recipe3D d = Recipe3D.defaults(i.kind);
			Presets3D.Made a = Presets3D.made(d);
			check(a.mesh != null && a.mesh.triangleCount() > 0 || !a.parts.isEmpty(), i.id + " makes something");
			java.lang.reflect.Method mk = Presets3D.Info.class.getDeclaredField("maker").getType().getMethod("make", Recipe3D.class);
			java.lang.reflect.Field f = Presets3D.Info.class.getDeclaredField("maker"); f.setAccessible(true);
			Presets3D.Made b = (Presets3D.Made) mk.invoke(f.get(i), d);
			check(hash(a) == hash(b), i.id + " made again is the same");
		}
		long[] expected = EXPECTED;
		String[] shapes = {"shape/box", "shape/cone", "shape/torus", "shape/roundbox", "shape/arch", "shape/gem", "room/openings", "ground/terrain"};
		StringBuilder got = new StringBuilder();
		for (int k = 0; k < shapes.length; k++) got.append(hash(Presets3D.made(Recipe3D.defaults(Presets3D.kind(shapes[k]))))).append("L, ");
		if (expected.length == 0) System.out.println("Modeler3DTest: the presets' hashes now: " + got);
		else for (int k = 0; k < shapes.length; k++)
			check(hash(Presets3D.made(Recipe3D.defaults(Presets3D.kind(shapes[k])))) == expected[k], shapes[k] + " changed without a new version (M3): " + got);
		// textures: the same picture from the same text, another from another seed; every preset tiles without a seam
		int[] t1 = NoiseTexture.pixels(NoiseTexture.recipe("brick size 64", null), NoiseTexture.COLOUR);
		int[] t2 = NoiseTexture.pixels(NoiseTexture.recipe("brick size 64", null), NoiseTexture.COLOUR);
		int[] t3 = NoiseTexture.pixels(NoiseTexture.recipe("brick size 64 seed 2", null), NoiseTexture.COLOUR);
		check(java.util.Arrays.equals(t1, t2) && !java.util.Arrays.equals(t1, t3), "the same texture from the same text, another from another seed");
		int[] nm = NoiseTexture.pixels(NoiseTexture.recipe("brick size 64", null), NoiseTexture.NORMAL);
		check((nm[64 * 32 + 32] & 255) > 200, "a normal map faces out: " + Integer.toHexString(nm[64 * 32 + 32]));

		// ---- in a stack
		Path dir = Files.createTempDirectory("hz-modeler3d");
		Path folder = dir.resolve("Modeler.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");

		msg(sim, "create model3D \"Room\" from preset \"room/openings\" with \"width 6, depth 5, windows 2\"");
		check(fn(sim, "the recipe of model3D \"Room\"").startsWith("room/openings@1 width 6, depth 5,"), "the recipe: " + fn(sim, "the recipe of model3D \"Room\""));
		check(fn(sim, "the preset of model3D \"Room\"").equals("room/openings") && fn(sim, "the primitive of model3D \"Room\"").isEmpty(), "its preset, no primitive");
		String kids = fn(sim, "the children of model3D \"Room\"");
		check(kids.split("\n").length == 10, "floor, ceiling, lamp, two windows, a door frame and four walls: " + kids);
		String door = null;
		for (OObject o : Scene3DWorld.of(stack.curCard, false).nodes) if (o instanceof ONode3D n && "door-south-leaf".equals(n.partKey)) door = n.getIdName();
		check(door != null, "the door is a node");
		check(fn(sim, "the open of " + door).equals("0"), "a door opens: " + fn(sim, "the open of " + door));
		msg(sim, "set the open of " + door + " to 1");
		check(fn(sim, "the rotation of " + door).equals("0,-95,0"), "opened about its hinge: " + fn(sim, "the rotation of " + door));
		check(error(sim, "set the open of model3D \"Room\" to 1") != null, "only a door opens");
		msg(sim, "set the script of " + door + " to " + script("on mouseUp", "set the uKnock of this card to 1", "end mouseUp"));
		String win2 = null;
		for (ONode3D n : Scene3DWorld.of(stack.curCard, false).nodes) if ("window-north-2".equals(n.partKey)) win2 = n.getIdName();
		msg(sim, "set the script of " + win2 + " to " + script("on mouseUp", "beep", "end mouseUp"));
		msg(sim, "set the color of " + door + " to 200,10,10");

		// the recipe changed: the parts follow, what the author gave them stays; a part no longer made leaves its script
		msg(sim, "set the recipe of model3D \"Room\" to \"room/openings width 7, windows 1\"");
		check(fn(sim, "the script of " + door).contains("uKnock") && fn(sim, "the color of " + door).equals("200,10,10"), "the door keeps its script and colour");
		check(fn(sim, "the open of " + door).equals("1"), "and how far it is open");
		check(fn(sim, "the orphanScripts of model3D \"Room\"").contains("beep"), "the second window's script is kept: " + fn(sim, "the orphanScripts of model3D \"Room\""));
		check(fn(sim, "there is a " + win2).equals("false"), "the second window went");
		msg(sim, "set the seed of model3D \"Room\" to 4");
		check(fn(sim, "the recipe of model3D \"Room\"").endsWith(" seed 4") && fn(sim, "the seed of model3D \"Room\"").equals("4"), "the seed");
		check(error(sim, "set the recipe of model3D \"Room\" to \"no/such\"") != null, "no such preset: an error");

		// made textures and material presets on a model of its own
		msg(sim, "create model3D \"Crate\" from preset \"shape/roundbox\" with \"width 0.5, height 0.5, depth 0.5\"");
		msg(sim, "set the texture of model3D \"Crate\" to \"noise planks boards 6\"");
		check(fn(sim, "the texture of model3D \"Crate\"").startsWith("noise planks@1 boards 6, pieces 2,"), "a made texture kept as its text: " + fn(sim, "the texture of model3D \"Crate\""));
		msg(sim, "set the normalTexture of model3D \"Crate\" to the texture of model3D \"Crate\"");
		check(error(sim, "set the texture of model3D \"Crate\" to \"noise nothing\"") != null, "no such made texture: an error");
		msg(sim, "set the materialPreset of model3D \"Crate\" to \"metal/copper\"");
		check(fn(sim, "the metallic of model3D \"Crate\"").equals("1") && fn(sim, "the texture of model3D \"Crate\"").isEmpty(), "metal/copper: metallic, no texture");
		check(error(sim, "set the materialPreset of model3D \"Crate\" to \"cheese\"") != null, "no such material preset");
		check(fn(sim, "presets3D(\"material\")").contains("wood/planks") && fn(sim, "presets3D(\"room\")").startsWith("room/box"), "presets3D");

		// the ground: height3D, bounds3D
		msg(sim, "create model3D \"Hills\" from preset \"ground/terrain\" with \"size 40, height 5, flatradius 6\"");
		msg(sim, "set the position of model3D \"Hills\" to 0,-3,30");
		String h = fn(sim, "height3D(0, 30)");
		check(!h.isEmpty() && Math.abs(Double.parseDouble(h) - (Presets3D.made(Presets3D.recipe(fn(sim, "the recipe of model3D \"Hills\""), null)).heightAt(0, 0) - 3)) < 0.01, "height3D on the hills: " + h);
		check(fn(sim, "height3D(500, 500)").isEmpty(), "off every ground: empty");
		check(fn(sim, "the texture of model3D \"Hills\"").equals("preset"), "the hills' own colours");
		String b = fn(sim, "bounds3D(\"Crate\")");
		check(b.split(",").length == 6, "bounds3D: " + b);

		// the sky: behind everything, its sun lights
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,1.5,60");
		msg(sim, "set the rotation of camera3D \"Eye\" to 20,0,0");
		msg(sim, "set the camera of this card to \"Eye\"");
		msg(sim, "set the sky3D of this card to \"day sunheight 50, clouds 0\"");
		check(fn(sim, "the sky3D of this card").startsWith("day@1 sunheight 50, sunangle 135,"), "the sky as kept: " + fn(sim, "the sky3D of this card"));
		int top = pixel(sim, stack.width / 2, 4);
		check((top & 255) > (top >> 16 & 255) + 20, "the sky drawn blue at the top: " + Integer.toHexString(top));
		check(error(sim, "set the sky3D of this card to \"rainbow\"") != null, "no such sky");
		msg(sim, "set the sky3D of this card to \"none\"");
		check(fn(sim, "the sky3D of this card").equals("none"), "no sky");
		msg(sim, "set the sky3D of this card to \"night\"");
		int night = pixel(sim, stack.width / 2, 4);
		check((night >> 16 & 255) < 60 && (night & 255) < 90, "a night sky is dark: " + Integer.toHexString(night));

		// saved: the recipes only, no model file; opened again, the same
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		long glbs = 0;
		Path assets = folder.resolve("assets/3d");
		if (Files.isDirectory(assets)) try (var s = Files.list(assets)) { glbs = s.count(); }
		check(glbs == 0, "nothing made is kept as a file: " + glbs);
		String xml = Files.readString(folder.resolve("_stack.xml"));
		check(xml.contains("recipe=\"room/openings@1 width 7") && xml.contains("presetPart=\"door-south-leaf\"") && xml.contains("sky3d=\"night@1"), "the recipe, the part keys and the sky are saved");
		sim = PlayerSim.open(folder.toString());
		stack = HZ.stack();
		CorePlayerTest.msg(sim, "go to " + cardId); // ("card id N")
		check(fn(sim, "the recipe of model3D \"Room\"").startsWith("room/openings@1 width 7"), "the recipe back");
		check(fn(sim, "the script of " + door).contains("uKnock") && fn(sim, "the open of " + door).equals("1"), "the door back, its script and how open");
		check(fn(sim, "the sky3D of this card").startsWith("night@1"), "the sky back");
		ONode3D room = null;
		for (ONode3D n : Scene3DWorld.of(stack.curCard, false).nodes) if (n.name.equals("Room")) room = n;
		for (ONode3D n : Scene3DWorld.of(stack.curCard, false).nodes) if ("wall-north".equals(n.partKey)) check(n.restMesh() != null && n.restMesh().triangleCount() > 0, "a wall's mesh made again from the room's recipe");
		int before = Scene3DWorld.of(stack.curCard, false).nodes.size();
		msg(sim, "delete model3D \"Room\"");
		int after = Scene3DWorld.of(stack.curCard, false).nodes.size();
		StringBuilder left = new StringBuilder();
		for (ONode3D n : Scene3DWorld.of(stack.curCard, false).nodes) left.append(n.name).append(n.partKey.isEmpty() ? "" : "(" + n.partKey + ")").append(' ');
		check(before - after == 14 && left.indexOf("(") < 0, "the room goes with its 13 parts: " + before + " → " + after + ": " + left);
		check(room != null, "the room was found");
		System.out.println("Modeler3DTest: OK");
		System.exit(0);
	}

	/** The hashes of shape/box, shape/cone, shape/torus, shape/roundbox, shape/arch, shape/gem, room/openings, ground/terrain */
	static final long[] EXPECTED = {-2760685138384939547L, 4536734698654010357L, 8060427480014329219L, -2492301426825377469L, 2743347693574013381L, -4274770499633508045L, -5992852926704520041L, 7498347746110250341L};
}
