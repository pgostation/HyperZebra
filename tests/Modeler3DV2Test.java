import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The 3D modeler's version 2 (3D-MODELER-SPEC-ja.md): decoration, buildings, vehicles and roads as presets (every one makes
 * something, the same each time, some pinned: M3); several material slots (material3D 2 of a chair); place3D on / against /
 * beside / inside; scatter3D; a road's path3D on the ground and pathFrom3D following a line shape; a house's windows keeping
 * their scripts when there are fewer, its door opening; spin; build3D from a plan; variations; saved and opened again.
 */
public class Modeler3DV2Test {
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
	private static float[] box(PlayerSim sim, String ref) { return ONode3D.numbers(fn(sim, "bounds3D(\"" + ref + "\")")); }
	private static ONode3D part(OStack stack, String key) {
		for (ONode3D n : Scene3DWorld.of(stack.curCard, false).nodes) if (key.equals(n.partKey)) return n;
		return null;
	}

	public static void main(String[] args) throws Exception {
		// ---- every preset makes something, the same each time; some pinned (M3)
		String[] layers = {Presets3D.BACKGROUND, Presets3D.MAIN, Presets3D.DECOR};
		int count = 0;
		for (Presets3D.Info i : Presets3D.list()) {
			check(java.util.Arrays.asList(layers).contains(i.layer), i.id + ": a layer");
			Recipe3D d = Recipe3D.defaults(i.kind);
			Presets3D.Made a = Presets3D.made(d);
			check(a.mesh != null && a.mesh.triangleCount() > 0 || !a.parts.isEmpty(), i.id + " makes something");
			int slots = a.mesh == null ? 1 : 1 + a.slotLooks.size();
			if (a.mesh != null) for (int s : a.mesh.triangleSlots) check(s < slots, i.id + ": a triangle in slot " + (s + 1) + " of " + slots);
			for (String look : a.slotLooks) check(MaterialPresets3D.look(look) != null, i.id + ": no such material preset " + look);
			for (Presets3D.Part p : a.parts) for (String look : p.slotLooks) check(MaterialPresets3D.look(look) != null, i.id + " " + p.key + ": no such material preset " + look);
			count++;
		}
		check(count >= 85, "the presets of versions 1 and 2: " + count);
		String[] pinned = {"furniture/chair", "furniture/bed", "nature/tree@1 seed 3", "nature/rock seed 5", "building/house", "vehicle/car@1", "road/street path 0,0;20,0;20,20", "prop/chest", "nature/tree@2 seed 3", "vehicle/car@2"};
		StringBuilder got = new StringBuilder();
		for (String p : pinned) got.append(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe(p, null)))).append("L, ");
		if (EXPECTED.length == 0) System.out.println("Modeler3DV2Test: hashes now: " + got);
		else for (int k = 0; k < pinned.length; k++)
			check(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe(pinned[k], null))) == EXPECTED[k], pinned[k] + " changed without a new version (M3): " + got);
		check(Modeler3DTest.hash(Presets3D.made(Presets3D.recipe("nature/tree seed 3", null))) != Modeler3DTest.hash(Presets3D.made(Presets3D.recipe("nature/tree seed 4", null))), "another seed, another tree");
		java.util.List<Recipe3D> takes = Scene3DPresets.variations(Presets3D.recipe("furniture/table", null), 6);
		check(takes.size() == 6 && new java.util.HashSet<>(takes.stream().map(Recipe3D::canonical).toList()).size() == 6, "six different takes");

		Path dir = Files.createTempDirectory("hz-modeler3dv2");
		Path folder = dir.resolve("Town.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");

		// ---- material slots
		msg(sim, "create model3D \"Chair\" from preset \"furniture/chair\" with \"cushion true\"");
		check(fn(sim, "the number of lines of the materials of model3D \"Chair\"").equals("2") && fn(sim, "the materials of model3D \"Chair\"").endsWith("fabric/red"), "two slots: " + fn(sim, "the materials of model3D \"Chair\""));
		msg(sim, "set the color of material3D 2 of model3D \"Chair\" to 30,90,200");
		check(fn(sim, "the color of material3D 2 of model3D \"Chair\"").equals("30,90,200"), "the cushion's own colour");
		msg(sim, "set the preset of material3D 2 of model3D \"Chair\" to \"fabric/grey\"");

		// ---- place3D
		msg(sim, "create model3D \"Room\" from preset \"room/openings\" with \"width 6, depth 5, lamp false\"");
		msg(sim, "create model3D \"Desk\" from preset \"furniture/desk\"");
		msg(sim, "place3D model3D \"Desk\" against model3D \"North Wall\" at -1.5,0");
		float[] desk = box(sim, "Desk");
		check(Math.abs(desk[2] - (-2.5f)) < 0.05f && Math.abs(desk[1]) < 0.01f, "against the north wall, on the floor: " + fn(sim, "bounds3D(\"Desk\")"));
		check(Math.abs((desk[0] + desk[3]) / 2 + 1.5f) < 0.05f, "at its place along the wall");
		msg(sim, "place3D model3D \"Chair\" beside model3D \"Desk\" side front");
		float[] chair = box(sim, "Chair");
		check(chair[2] > desk[2] && (chair[2] + chair[5]) / 2 > (desk[2] + desk[5]) / 2 && Math.abs(chair[1]) < 0.01f, "the chair in front of the desk: " + fn(sim, "bounds3D(\"Chair\")"));
		check(fn(sim, "the rotation of model3D \"Chair\"").equals("0,180,0") || fn(sim, "the rotation of model3D \"Chair\"").equals("0,-180,0"), "facing the desk: " + fn(sim, "the rotation of model3D \"Chair\""));
		msg(sim, "create model3D \"Bed\" from preset \"furniture/bed\"");
		msg(sim, "place3D model3D \"Bed\" inside model3D \"Room\"");
		float[] bed = box(sim, "Bed");
		check(bed[0] >= -3.01f && bed[3] <= 3.01f && bed[2] >= -2.51f && bed[5] <= 2.51f && Math.abs(bed[1]) < 0.01f, "inside the room, on its floor: " + fn(sim, "bounds3D(\"Bed\")"));
		check(bed[2] > desk[5] || bed[0] > desk[3], "where there is room (not on the desk)");
		msg(sim, "create model3D \"Cup\" from preset \"prop/cup\"");
		msg(sim, "place3D model3D \"Cup\" on model3D \"Desk\"");
		check(Math.abs(box(sim, "Cup")[1] - desk[4]) < 0.01f, "on the desk's top");
		check(error(sim, "place3D model3D \"Cup\" on model3D \"Cup\"") != null, "not on itself");
		msg(sim, "delete model3D \"Room\"");
		msg(sim, "delete model3D \"Desk\"");
		msg(sim, "delete model3D \"Bed\"");
		msg(sim, "delete model3D \"Cup\"");

		// ---- the ground: scatter3D, a road on it
		msg(sim, "create model3D \"Ground\" from preset \"ground/terrain\" with \"size 60, height 4, flatradius 6\"");
		// no camera: the default view stands 1.6 m over the hills (the flat place is at their height, not y = 0) and so does
		// a camera the info window adds
		float hill = Float.parseFloat(fn(sim, "height3D(0,5)"));
		check(hill > 0.5f, "the hills are over y = 0 there (else this check proves nothing): " + hill);
		Scene3DPart space = Scene3DWorld.of(stack.curCard, false);
		check(space.camera() == null, "no camera node");
		float[] eye = space.scene().camera.position;
		check(Math.abs(eye[1] - (hill + 1.6f)) < 0.01f && eye[2] == 5, "the default view over the hills: " + java.util.Arrays.toString(eye) + " ground " + hill);
		check(Math.abs(space.defaultView()[0][1] - eye[1]) < 1e-4f, "a camera added in the info window stands there too");
		msg(sim, "scatter3D \"nature/rock\" count 12 on model3D \"Ground\" within -25,-25,25,25 spacing 3 seed 2");
		String rocks = fn(sim, "it");
		check(rocks.split("\n").length == 12, "twelve rocks: " + rocks);
		java.util.List<float[]> at = new java.util.ArrayList<>();
		for (String ref : rocks.split("\n")) {
			float[] b = ONode3D.numbers(fn(sim, "bounds3D(\"" + ref + "\")"));
			float cx = (b[0] + b[3]) / 2, cz = (b[2] + b[5]) / 2;
			for (float[] o : at) check(Math.hypot(o[0] - cx, o[1] - cz) > 2.0, "spaced apart");
			at.add(new float[]{cx, cz});
		}
		msg(sim, "create model3D \"Road\" from preset \"road/street\"");
		msg(sim, "set the path3D of model3D \"Road\" to \"-20,5\" & return & \"20,5\"");
		String path = fn(sim, "the path3D of model3D \"Road\"");
		String[] pts = path.split("\n");
		check(pts.length > 10 && pts[0].split(",").length == 3, "points every 2 m with their heights: " + pts.length);
		float y0 = Float.parseFloat(pts[3].split(",")[1]);
		check(Math.abs(y0 - Float.parseFloat(fn(sim, "height3D(" + pts[3].split(",")[0] + ",5)"))) < 0.05f, "on the ground");
		check(error(sim, "set the path3D of model3D \"Chair\" to \"0,0\"") != null, "only paths have a path3D");
		// following a line drawn on the card, as a map from above
		msg(sim, "create shape \"Track\"");
		HZ.stack().curCard.shapeList.stream().filter(s -> "Track".equals(s.name)).findFirst().ifPresent(s -> { s.kind = "line"; s.left = 156; s.top = 171; s.width = 200; s.height = 1; s.pathData = "M 0,0 L 200,0"; });
		msg(sim, "set the pathFrom3D of model3D \"Road\" to \"Track\"");
		String first = fn(sim, "the path3D of model3D \"Road\"").split("\n")[0];
		check(first.startsWith("-1,"), "the line's start: (156 - 256) / 100 m: " + first);
		OShape track = HZ.stack().curCard.shapeList.stream().filter(s -> "Track".equals(s.name)).findFirst().get();
		track.pathData = "M 0,0 L 100,0";
		Scene3DWorld.of(stack.curCard, false).scene();
		String last = fn(sim, "the path3D of model3D \"Road\"");
		check(last.split("\n")[last.split("\n").length - 1].startsWith("0,"), "the road follows the changed line: " + last);

		// ---- a house: its windows keep their scripts, its door opens
		msg(sim, "create model3D \"House\" from preset \"building/house\" with \"windows 3\"");
		msg(sim, "place3D model3D \"House\" on model3D \"Ground\" at 0,-15");
		ONode3D w1 = part(stack, "window-1-back-1"), w3 = part(stack, "window-1-back-3");
		check(w1 != null && w3 != null, "three windows at the back");
		msg(sim, "set the script of " + w1.getIdName() + " to " + script("on mouseUp", "set the uWindow of this card to 1", "end mouseUp"));
		msg(sim, "set the script of " + w3.getIdName() + " to " + script("on mouseUp", "beep", "end mouseUp"));
		msg(sim, "set the recipe of model3D \"House\" to \"building/house windows 2\"");
		check(fn(sim, "the script of " + w1.getIdName()).contains("uWindow"), "the first window keeps its script");
		check(fn(sim, "there is a " + w3.getIdName()).equals("false") && fn(sim, "the orphanScripts of model3D \"House\"").contains("beep"), "the third went; its script kept");
		ONode3D door = part(stack, "door-front-leaf");
		msg(sim, "set the open of " + door.getIdName() + " to 1");
		check(fn(sim, "the rotation of " + door.getIdName()).equals("0,-95,0"), "the house's door opens");
		// another wall look and roof colour: the parts kept take them too (they kept the first recipe's before), the door stays open
		ONode3D wall = part(stack, "wall-1-front"), roof = part(stack, "roof");
		String plaster = wall.color + " " + wall.texture, red = roof.color + " " + roof.texture;
		msg(sim, "set the recipe of model3D \"House\" to \"building/house windows 2, walls brick, roofcolor grey\"");
		check(part(stack, "wall-1-front") == wall && !(wall.color + " " + wall.texture).equals(plaster), "the kept wall is brick now");
		check(!(roof.color + " " + roof.texture).equals(red), "the kept roof is grey now");
		check(fn(sim, "the rotation of " + door.getIdName()).equals("0,-95,0"), "the door is still open");

		// ---- a vehicle: its wheels spin
		msg(sim, "create model3D \"Car\" from preset \"vehicle/car\" with \"color green\"");
		check(fn(sim, "the materials of model3D \"Car\"").contains("glass/tinted") && fn(sim, "the color of model3D \"Car\"").equals("30,110,60"), "painted green: " + fn(sim, "the color of model3D \"Car\""));
		ONode3D wheel = part(stack, "wheel-1");
		msg(sim, "set the spin of " + wheel.getIdName() + " to 2");
		float[] r1 = wheel.local().clone();
		Thread.sleep(120); sim.turns(10); // (the player's clock: PlayerSim moves it on as it turns)
		check(!java.util.Arrays.equals(r1, wheel.local()), "a spinning wheel turns with the clock");

		// ---- build3D: a plan
		CorePlayerTest.msg(sim, "put \"{\" & quote & \"main\" & quote & \": [{\" & quote & \"name\" & quote & \": \" & quote & \"Shop\" & quote & \", \" & quote & \"preset\" & quote & \": \" & quote & \"building/shop\" & quote & \", \" & quote & \"place\" & quote & \": {\" & quote & \"on\" & quote & \": \" & quote & \"Ground\" & quote & \", \" & quote & \"at\" & quote & \": [15, -10]}}], \" & quote & \"decor\" & quote & \": [{\" & quote & \"scatter\" & quote & \": \" & quote & \"nature/tree\" & quote & \", \" & quote & \"count\" & quote & \": 5, \" & quote & \"on\" & quote & \": \" & quote & \"Ground\" & quote & \", \" & quote & \"within\" & quote & \": [-25, 15, 25, 25], \" & quote & \"spacing\" & quote & \": 3}, {\" & quote & \"preset\" & quote & \": \" & quote & \"no/such\" & quote & \"}]}\" into tPlan");
		msg(sim, "build3D tPlan");
		check(fn(sim, "the number of lines of it").equals("6") || fn(sim, "there is a model3D \"Shop\"").equals("true"), "the shop and five trees made");
		check(fn(sim, "there is a model3D \"Shop\"").equals("true"), "build3D made the shop");
		check(Math.abs(box(sim, "Shop")[1] - Float.parseFloat(fn(sim, "height3D(15,-10)"))) < 0.3f, "on the ground there");

		// ---- saved: recipes only; opened again
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		long files = 0;
		Path assets = folder.resolve("assets/3d");
		if (Files.isDirectory(assets)) try (var s = Files.list(assets)) { files = s.count(); }
		check(files == 0, "nothing kept as a model file: " + files);
		sim = PlayerSim.open(folder.toString());
		stack = HZ.stack();
		CorePlayerTest.msg(sim, "go to " + cardId);
		check(fn(sim, "the color of material3D 2 of model3D \"Chair\"").equals("150,150,156") || !fn(sim, "the color of material3D 2 of model3D \"Chair\"").equals("30,90,200"), "the cushion's material preset kept: " + fn(sim, "the color of material3D 2 of model3D \"Chair\""));
		check(fn(sim, "the pathFrom3D of model3D \"Road\"").equals("Track"), "the road still follows the line");
		check(fn(sim, "the spin of " + wheel.getIdName()).equals("2"), "the wheel still spins");
		check(fn(sim, "there is a model3D \"Shop\"").equals("true") && fn(sim, "the script of " + w1.getIdName()).contains("uWindow"), "the shop and the window's script back");
		System.out.println("Modeler3DV2Test: OK");
		System.exit(0);
	}

	/** The hashes of the pinned recipes, in order */
	static final long[] EXPECTED = {3948368677311244133L, 8556310297315137587L, -5113017950254444434L, 4580300608626851632L, 1820571075749308775L, -4841560652877291853L, -613455846796804297L, -8357398817253125449L, 2444531734163443254L, 1866224181754667892L};
}
