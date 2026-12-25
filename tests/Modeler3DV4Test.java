import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The 3D modeler's version 4 (3D-MODELER-SPEC-ja.md §8, §18): the author's own shapes. A vase turned from a drawn outline,
 * baked, a vertex moved, saved and opened again (the spec's completion check); extrusions from a shape and from a picture
 * (its holes kept), a height map from a picture; the triangles of a face with holes; merge3D and baking the merged models
 * into one mesh with their materials; a baked preset's parts; a stack's own preset (a template3D of a preset's model).
 */
public class Modeler3DV4Test {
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
	/** The area of a mesh's triangles that face +z at z (a front face) */
	private static double frontArea(Render3DScene.Mesh m, float z) {
		double a = 0;
		for (int t = 0; t < m.triangleCount(); t++) {
			float[][] p = new float[3][];
			boolean on = true;
			for (int k = 0; k < 3; k++) { int v = m.indices[t * 3 + k]; p[k] = new float[]{m.positions[v * 3], m.positions[v * 3 + 1], m.positions[v * 3 + 2]}; if (Math.abs(p[k][2] - z) > 1e-4f) on = false; }
			if (!on) continue;
			double c = (p[1][0] - p[0][0]) * (p[2][1] - p[0][1]) - (p[1][1] - p[0][1]) * (p[2][0] - p[0][0]);
			if (c > 0) a += c / 2;
		}
		return a;
	}

	public static void main(String[] args) throws Exception {
		// ---- pinned recipes
		String[] pinned = {"shape/lathe", "shape/extrude bevel 0.02", "shape/extrude outline 0,0;0.6,0;0.6,0.4;0,0.4|0.1,0.1;0.1,0.3;0.25,0.3;0.25,0.1, depth 0.1",
			"ground/heightmap", "ground/heightmap base 0.2, height 1"};
		StringBuilder got = new StringBuilder();
		for (String p : pinned) got.append(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe(p, null)))).append("L, ");
		if (EXPECTED.length == 0) System.out.println("Modeler3DV4Test: hashes now: " + got);
		else for (int k = 0; k < pinned.length; k++)
			check(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe(pinned[k], null))) == EXPECTED[k], pinned[k] + " changed without a new version: " + got);
		// a face with holes: its area is the outline's less the holes'
		Presets3D.Made plate = Presets3D.made(Presets3D.recipe(pinned[2], null));
		double area = frontArea(plate.mesh, 0.05f);
		check(Math.abs(area - (0.6 * 0.4 - 0.15 * 0.2)) < 1e-4, "the front face less its hole: " + area);
		// a lathe: as tall and as wide as its profile, open at the top
		float[] vb = Presets3D.made(Presets3D.recipe("shape/lathe", null)).mesh.bounds();
		check(Math.abs(vb[4] - 0.55f) < 1e-4f && Math.abs(vb[3] - 0.2f) < 1e-3f && vb[1] == 0, "the vase's size: " + java.util.Arrays.toString(vb));
		// a height map: its heights for height3D when square
		Presets3D.Made hill = Presets3D.made(Presets3D.recipe("ground/heightmap", null));
		check(hill.heights != null && Math.abs(hill.heightAt(0, 0) - 2) < 0.2f && hill.heightAt(9.9f, 9.9f) < 0.01f, "height3D of the height map");
		check(Presets3D.recipe("ground/heightmap heights !!!", null).text("heights").isEmpty(), "heights are base64");

		Path dir = Files.createTempDirectory("hz-modeler3dv4");
		Path folder = dir.resolve("V4.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");

		// ---- a vase from a drawn outline: the shape goes, the vase stays
		msg(sim, "create shape \"Profile\"");
		msg(sim, "set the rect of shape \"Profile\" to 100,40,160,180");
		msg(sim, "set the path of shape \"Profile\" to \"M 0,140 L 30,140 C 60,110 70,70 40,40 L 30,10 L 40,0\"");
		msg(sim, "create model3D \"Vase\" from lathe of card shape \"Profile\" segments 40");
		String recipe = fn(sim, "the recipe of model3D \"Vase\"");
		check(recipe.startsWith("shape/lathe@1 profile 0,0;0.3,0;") && recipe.contains("segments 40"), "the outline in the recipe: " + recipe);
		msg(sim, "delete shape \"Profile\"");
		check(fn(sim, "the recipe of model3D \"Vase\"").equals(recipe) && node(stack, "Vase").mesh().vertexCount() > 0, "the vase stays without its shape");
		// baked, a vertex moved
		msg(sim, "bake3D model3D \"Vase\"");
		check(fn(sim, "the recipe of model3D \"Vase\"").isEmpty() && fn(sim, "the bakedFrom of model3D \"Vase\"").equals(recipe), "baked: the recipe kept in bakedFrom");
		String vertices = fn(sim, "the vertices of model3D \"Vase\"");
		int count = vertices.split("\n").length;
		check(count == node(stack, "Vase").mesh().vertexCount() && count > 1000, "its vertices: " + count);
		msg(sim, "put the vertices of model3D \"Vase\" into v");
		msg(sim, "put \"0,2,0\" into line 1 of v");
		msg(sim, "set the vertices of model3D \"Vase\" to v");
		check(fn(sim, "line 1 of the vertices of model3D \"Vase\"").equals("0,2,0"), "a vertex moved");
		check(node(stack, "Vase").mesh().bounds()[4] >= 2, "the mesh changed");

		// ---- an extrusion from a shape, with depth and bevel
		msg(sim, "create shape \"Badge\"");
		msg(sim, "set the rect of shape \"Badge\" to 300,40,420,100");
		msg(sim, "set the kind of shape \"Badge\" to \"ellipse\"");
		msg(sim, "create model3D \"Disc\" from extrude of card shape \"Badge\" depth 0.05 bevel 0.01");
		Recipe3D disc = Presets3D.recipe(fn(sim, "the recipe of model3D \"Disc\""), null);
		check(disc.number("depth") == 0.05f && disc.number("bevel") == 0.01f && disc.contours("outline").length == 1, "the ellipse's outline, its depth and bevel");
		float[] db = node(stack, "Disc").mesh().bounds();
		check(Math.abs(db[3] - db[0] - 1.2f) < 0.02f && Math.abs(db[5] - db[2] - 0.05f) < 1e-4f, "1.2 m across (120 px), 5 cm thick: " + java.util.Arrays.toString(db));

		// ---- from the card's picture: a ring (its hole kept) and a height map
		BufferedImage ring = new BufferedImage(stack.width, stack.height, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = ring.createGraphics();
		g.setColor(java.awt.Color.BLACK); g.fillOval(100, 60, 200, 200);
		g.setComposite(java.awt.AlphaComposite.Clear); g.fillOval(160, 120, 80, 80);
		g.dispose();
		stack.curCard.pict = ring;
		msg(sim, "create model3D \"Ring\" from extrude of card picture depth 0.2");
		Recipe3D rr = Presets3D.recipe(fn(sim, "the recipe of model3D \"Ring\""), null);
		check(rr.contours("outline").length == 2, "the ring's outline and its hole: " + rr.contours("outline").length);
		double ringArea = frontArea(node(stack, "Ring").mesh(), 0.1f);
		double want = Math.PI * (1 * 1 - 0.4 * 0.4);
		check(Math.abs(ringArea - want) < want * 0.05, "the ring's face less its hole: " + ringArea + " of " + want);
		BufferedImage ramp = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < 200; y++) for (int x = 0; x < 200; x++) ramp.setRGB(x, y, (x * 255 / 199) * 0x010101);
		stack.curCard.pict = ramp;
		msg(sim, "create model3D \"Relief\" from heightmap of card picture resolution 32 height 0.5");
		Recipe3D hr = Presets3D.recipe(fn(sim, "the recipe of model3D \"Relief\""), null);
		check(hr.data("heights").length == 32 * 32 && hr.number("width") == 2 && hr.number("height") == 0.5f, "the picture's brightness at 32 × 32: " + hr.number("width"));
		float[] rb = node(stack, "Relief").mesh().bounds();
		check(Math.abs(rb[4] - 0.5f) < 0.02f && rb[1] < 0.02f, "dark low, bright high: " + java.util.Arrays.toString(rb));

		// ---- merge3D, then baked into one mesh with every material
		msg(sim, "create model3D \"Pot\" from preset \"shape/lathe\"");
		msg(sim, "set the materialPreset of model3D \"Pot\" to \"ceramic/terracotta\"");
		msg(sim, "create model3D \"Lid\" from preset \"furniture/chair\"");
		msg(sim, "set the position of model3D \"Lid\" to 1,0,0");
		int potTris = node(stack, "Pot").mesh().triangleCount(), chairTris = node(stack, "Lid").mesh().triangleCount();
		int chairSlots = node(stack, "Lid").mesh().slots.size();
		msg(sim, "merge3D model3D \"Pot\" and model3D \"Lid\" into \"Set\"");
		check(fn(sim, "the parent of model3D \"Pot\"").contains("Set") && fn(sim, "the recipe of model3D \"Pot\"").startsWith("shape/lathe"), "merged: in one model, recipes kept");
		msg(sim, "bake3D model3D \"Set\"");
		ONode3D set = node(stack, "Set");
		check(node(stack, "Pot") == null && node(stack, "Lid") == null, "baked into one: the models gone");
		check(set.mesh().triangleCount() == potTris + chairTris, "every triangle: " + set.mesh().triangleCount());
		check(set.scriptMesh().slotCount() == 1 + chairSlots && set.mesh().slots.size() == 1 + chairSlots && fn(sim, "the color of material3D 1 of model3D \"Set\"").equals("180,96,60"), "every material: " + set.scriptMesh().slotCount() + " " + fn(sim, "the color of material3D 1 of model3D \"Set\""));

		// ---- a preset's model with parts baked: the parts each baked, the door still a node
		msg(sim, "create model3D \"Room\" from preset \"room/openings\"");
		int parts = node(stack, "Room").children().size();
		msg(sim, "bake3D model3D \"Room\"");
		ONode3D room = node(stack, "Room");
		check(room.children().size() == parts && room.children().stream().allMatch(c -> c.partKey.isEmpty()), "its parts kept as nodes of their own");
		check(room.children().stream().filter(c -> c.kind == ONode3D.MODEL).allMatch(c -> c.isScriptMesh()), "each a mesh");

		// ---- the stack's own preset: a template3D of a preset's model
		msg(sim, "create model3D \"Jar\" from preset \"shape/lathe\" with \"segments 12\"");
		msg(sim, "create template3D \"Jar Kind\" from model3D \"Jar\"");
		OBehavior t = Scene3DTemplates.find(stack, "Jar Kind", false);
		check(Scene3DTemplates.recipeOf(t) != null && Scene3DTemplates.recipeOf(t).contains("segments 12"), "its recipe: " + Scene3DTemplates.recipeOf(t));
		msg(sim, "create model3D \"Jar 2\" from template3D \"Jar Kind\"");
		check(fn(sim, "the recipe of model3D \"Jar 2\"").contains("segments 12"), "made from it");

		// ---- saved and opened again: the moved vertex, bakedFrom
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		stack = HZ.stack();
		CorePlayerTest.msg(sim, "go to " + cardId);
		check(fn(sim, "line 1 of the vertices of model3D \"Vase\"").equals("0,2,0") && fn(sim, "the bakedFrom of model3D \"Vase\"").equals(recipe), "the baked vase back, as it was changed");
		check(fn(sim, "the number of lines of the vertices of model3D \"Vase\"").equals(Integer.toString(count)), "all its vertices");
		check(Presets3D.recipe(fn(sim, "the recipe of model3D \"Ring\""), null).contours("outline").length == 2, "the ring without its picture");
		// and back to the recipe
		msg(sim, "set the recipe of model3D \"Vase\" to the bakedFrom of model3D \"Vase\"");
		check(!node(stack, "Vase").isScriptMesh() && node(stack, "Vase").mesh().bounds()[4] < 2, "made from the recipe again");
		System.out.println("Modeler3DV4Test: OK");
		System.exit(0);
	}

	/** The hashes of the pinned recipes, in order */
	static final long[] EXPECTED = {-755800997957303989L, -8943428191112931561L, 5503253374692481355L, -2220935538037577994L, 3346174529472630262L};
}
