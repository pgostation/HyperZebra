import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The 3D scene part (3D-BASIC-SPEC-ja.md, 0.1's room): in the player's loop (PlayerSim), a scene3D made by `create`, its
 * models, camera and light as HyperTalk objects with properties and scripts; clicks become rays that send mouseUp to the
 * model under the pointer (a hidden one is not hit, a click beside the models goes to the scene and on up the path); the key
 * fills a field, the locked door says so, the open door goes to the next card; the 3D functions; delete; the picture; and
 * all of it saved and opened again.
 */
public class Scene3DTest {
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
	private static int[] loc(String text) {
		String[] p = text.split(",");
		return new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())};
	}
	private static ONode3D node(String name) {
		for (OShape s : HZ.stack().curCard.shapeList) if (s.scene3d != null) { ONode3D n = s.scene3d.find(-1, name, false); if (n != null) return n; }
		return null;
	}

	/**
	 * An asynchronous renderer (as the browser's WebGPU is): its pictures come later, newFrames says so, Scene3DPart.asyncTick
	 * makes every scene take its picture again (the loop draws the card) with nothing in the scene changed
	 */
	private static void asynchronous(Scene3DPart part) {
		final boolean[] back = {false}, fresh = {false};
		Renderer3D fake = new Renderer3D() {
			public String name() { return "fake"; }
			public boolean gpu() { return true; }
			public boolean asynchronous() { return true; }
			public boolean newFrames() { boolean f = fresh[0]; fresh[0] = false; return f; }
			public void render(Render3DScene scene, int w, int h, int[] out) { java.util.Arrays.fill(out, 0, w * h, back[0] ? 0xff112233 : 0xff445566); }
			public void close() {}
		};
		Scene3DPart.forgetRenderer();
		Renderer3D.GpuState.STATE.host = () -> fake;
		try {
			check(part.picture(8, 8).getRGB(1, 1) == 0xff445566, "the picture there is now");
			check(!Scene3DPart.asyncTick(), "nothing new: no redraw");
			check(part.picture(8, 8).getRGB(1, 1) == 0xff445566, "kept while nothing changes");
			back[0] = true; fresh[0] = true;
			int was = Scene3DPart.frameGeneration;
			check(Scene3DPart.asyncTick() && Scene3DPart.frameGeneration == was + 1, "pictures back: the card is drawn again");
			check(part.picture(8, 8).getRGB(1, 1) == 0xff112233, "the scene takes the picture that came back, nothing in it changed");
			check(HzShapes.key(part.shape, 1).contains("|3d" + part.revision + "," + Scene3DPart.frameGeneration), "the player's shape picture is drawn again too");
		} finally {
			Renderer3D.GpuState.STATE.host = null;
			Scene3DPart.forgetRenderer();
		}
	}

	/** Camera switching and shadows (0.2): lookAt toward a node and toward a point, the camera property choosing which looks,
	 *  clicks through the new camera; the sun's shadows and a model's castsShadow, saved */
	/** A 3D reference whose name or id is in a variable or an array element (what converted OpenXTalk handles need) */
	private static void variableRefs(PlayerSim sim) throws Exception {
		msg(sim, "go card \"Room\"");
		HZ.stack().curCard.setScript(String.join("\n",
			"on refTest", "global gOut",
			"put the id of scene3D \"Stage\" into tS",
			"create model3D \"Ref\" in scene3D id tS",
			"put the id of model3D \"Ref\" into tN",
			"set the position of model3D id tN to 1,2,3",
			"put tN into tParts[\"ref\"]",
			"set the color of model3D id tParts[\"ref\"] to 10,20,30",
			"put \"Ref\" into tName",
			"put the position of model3D id tN & \"|\" & the color of model3D id tParts[\"ref\"] & \"|\" & the short name of model3D tName into gOut",
			"put \"|\" & the short name of model3D (\"R\" & \"ef\") & \"|\" & the color of model3D id (tN) after gOut",
			"delete model3D id tN",
			"end refTest"));
		msg(sim, "refTest");
		check(fn(sim, "gOut").equals("1,2,3|10,20,30|Ref|Ref|10,20,30"), "model3D id <variable>, id <array element>, <name in a variable>, bracketed: " + fn(sim, "gOut"));
		// clickNodes false: a click on a model goes to the scene (an image showing a picture, as OpenXTalk stacks expect)
		msg(sim, "set the clickNodes of scene3D \"Stage\" to false");
		HZ.stack().curCard.setScript("on mouseUp\n  global gOut\n  put the short name of the target into gOut\nend mouseUp");
		int[] door = loc(fn(sim, "screenLoc3D(0,1,-1.5)"));
		msg(sim, "put empty into gOut");
		msg(sim, "put empty into card field \"Inventory\"");
		sim.click(door[0], door[1]);
		sim.turns(10);
		check(fn(sim, "gOut").equals("Stage") && fn(sim, "clickNode3D()").equals(node("Door").getLongId()), "clickNodes false: the scene is the target, clickNode3D still the door: " + fn(sim, "gOut"));
		msg(sim, "set the clickNodes of scene3D \"Stage\" to true");
		HZ.stack().curCard.setScript("");
	}

	/** set the alpha of a model below 1: what is behind it shows through; it still takes clicks; saved */
	private static void seeThrough(PlayerSim sim) throws Exception {
		msg(sim, "go card \"Room\"");
		int[] door = loc(fn(sim, "screenLoc3D(0,1,-1.5)"));
		int before = pixel(door), behind;
		msg(sim, "set the alpha of model3D \"Door\" to 0.4");
		check(fn(sim, "the alpha of model3D \"Door\"").equals("0.4"), "the alpha: " + fn(sim, "the alpha of model3D \"Door\""));
		behind = pixel(door);
		msg(sim, "hide model3D \"Door\"");
		int without = pixel(door);
		msg(sim, "show model3D \"Door\"");
		int dr = Math.abs((before >> 16 & 255) - (without >> 16 & 255));
		check(dr > 20, "the door differs from what is behind it: " + Integer.toHexString(before) + " " + Integer.toHexString(without));
		int toBehind = Math.abs((behind >> 16 & 255) - (without >> 16 & 255)), toDoor = Math.abs((behind >> 16 & 255) - (before >> 16 & 255));
		check(toBehind < toDoor, "a door 0.4 opaque is mostly what is behind it: " + Integer.toHexString(behind));
		msg(sim, "put empty into card field \"Inventory\"");
		sim.click(door[0], door[1]);
		sim.turns(10);
		check(fn(sim, "clickNode3D()").equals(node("Door").getLongId()), "a see-through door still takes the click");
		OStack st = HZ.stack();
		check(st.saveXML != null ? st.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(java.nio.file.Path.of(st.file.getParent(), "_stack.xml")), java.nio.charset.StandardCharsets.UTF_8);
		check(xml.contains("#66"), "the alpha is saved in the colour");
		msg(sim, "set the alpha of model3D \"Door\" to 1");
	}
	private static int pixel(int[] at) {
		for (OShape s : HZ.stack().curCard.shapeList) if (s.scene3d != null)
			return s.scene3d.picture(s.width, s.height).getRGB(at[0] - s.left, at[1] - s.top);
		throw new AssertionError("no scene");
	}

	private static void cameras(PlayerSim sim) throws Exception {
		msg(sim, "go card \"Room\"");
		check(fn(sim, "the shadows of light3D \"Sun\"").equals("true"), "a new scene's sun casts shadows");
		check(fn(sim, "the castsShadow of model3D \"Door\"").equals("true"), "a model casts one");
		msg(sim, "set the castsShadow of model3D \"Floor\" to false");
		msg(sim, "create camera3D \"Side\"");
		msg(sim, "set the position of camera3D \"Side\" to 4,1,-1.5");
		msg(sim, "lookAt camera3D \"Side\" toward model3D \"Door\"");
		msg(sim, "set the camera of scene3D \"Stage\" to \"Side\"");
		check(fn(sim, "the camera of scene3D \"Stage\"").equals("Side"), "the scene looks through Side");
		int[] door = loc(fn(sim, "screenLoc3D(0,1,-1.5)"));
		check(Math.abs(door[0] - 180) <= 2 && Math.abs(door[1] - 140) <= 2, "lookAt points the camera at the door: the door is in the middle " + door[0] + "," + door[1]);
		msg(sim, "put empty into card field \"Inventory\""); // (no key: the door stays shut, the card stays)
		sim.click(door[0], door[1]);
		sim.turns(10);
		check(fn(sim, "clickNode3D()").equals(node("Door").getLongId()), "clicks go through the new camera");
		msg(sim, "lookAt camera3D \"Side\" toward (1+1),1,-1.5");
		int[] p = loc(fn(sim, "screenLoc3D(2,1,-1.5)"));
		check(Math.abs(p[0] - 180) <= 2 && Math.abs(p[1] - 140) <= 2, "lookAt toward a point (its items expressions)");
		msg(sim, "put \"0,1,-1.5\" into there");
		msg(sim, "lookAt camera3D \"Side\" toward there");
		check(Math.abs(loc(fn(sim, "screenLoc3D(0,1,-1.5)"))[0] - 180) <= 2, "lookAt toward a variable holding a point");
		msg(sim, "set the camera of scene3D \"Stage\" to \"Camera\"");
		msg(sim, "delete camera3D \"Side\"");
		OStack st = HZ.stack();
		check(st.saveXML != null ? st.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(java.nio.file.Path.of(st.file.getParent(), "_stack.xml")), java.nio.charset.StandardCharsets.UTF_8);
		check(xml.contains("shadows=\"true\"") && xml.contains("castsShadow=\"false\""), "shadows and castsShadow are saved");
		msg(sim, "set the castsShadow of model3D \"Floor\" to true");
	}

	/** Nodes in nodes (0.2): world placement kept when put in, moving and hiding with the parent, the message path through the
	 *  parent, no loops, duplicate with what is inside, delete leaving the children where they are, saved and read back */
	private static void hierarchy(PlayerSim sim) throws Exception {
		msg(sim, "go card \"Room\"");
		msg(sim, "create model3D \"Body\"");
		msg(sim, "set the position of model3D \"Body\" to 2,0.5,0");
		msg(sim, "create model3D \"Arm\"");
		msg(sim, "set the primitive of model3D \"Arm\" to \"box 0.2,0.2,0.2\"");
		msg(sim, "set the position of model3D \"Arm\" to 3,0.5,0");
		msg(sim, "set the parent of model3D \"Arm\" to model3D \"Body\"");
		check(fn(sim, "the parent of model3D \"Arm\"").equals("model3D \"Body\""), "the parent: " + fn(sim, "the parent of model3D \"Arm\""));
		check(fn(sim, "the children of model3D \"Body\"").equals("model3D \"Arm\""), "the children");
		check(fn(sim, "the worldPosition of model3D \"Arm\"").equals("3,0.5,0") && fn(sim, "the position of model3D \"Arm\"").equals("1,0,0"),
			"put in, it stays where it was: its position is now the parent's: " + fn(sim, "the position of model3D \"Arm\""));
		msg(sim, "set the position of model3D \"Body\" to 1.5,0.5,0");
		check(fn(sim, "the worldPosition of model3D \"Arm\"").equals("2.5,0.5,0"), "it moves with the parent");
		msg(sim, "set the rotation of model3D \"Body\" to 0,-90,0");
		check(fn(sim, "the worldPosition of model3D \"Arm\"").equals("1.5,0.5,1"), "and turns with it: " + fn(sim, "the worldPosition of model3D \"Arm\""));
		check(fn(sim, "the worldRotation of model3D \"Arm\"").equals("0,-90,0"), "its world rotation");
		// the message path: arm → body → scene → card
		node("Body").setScript("on mouseUp\n  global gHier\n  put the short name of the target && \"via body\" into gHier\nend mouseUp");
		int[] arm = loc(fn(sim, "screenLoc3D(" + fn(sim, "the worldPosition of model3D \"Arm\"") + ")"));
		sim.click(arm[0], arm[1]);
		sim.turns(10);
		check(fn(sim, "gHier").equals("Arm via body"), "a click on the arm reaches the body's script: " + fn(sim, "gHier"));
		// a hidden parent hides what is in it (drawn and clicked)
		msg(sim, "hide model3D \"Body\"");
		check(fn(sim, "the visible of model3D \"Arm\"").equals("true") && !node("Arm").isShown(), "hidden with its parent, its own visible kept");
		msg(sim, "put empty into gHier");
		sim.click(arm[0], arm[1]);
		sim.turns(10);
		check(!fn(sim, "clickNode3D()").contains("id " + node("Arm").id + " "), "a hidden parent's child is not hit");
		msg(sim, "show model3D \"Body\"");
		// no loops
		CorePlayerTest.msg(sim, "set the parent of model3D \"Body\" to model3D \"Arm\"");
		check(node("Body").parentNode() == null, "a node cannot go inside what is inside it");
		// duplicate: the body and its arm, new ids, the same script
		int before = node("Body").part().nodes.size();
		msg(sim, "duplicate model3D \"Body\"");
		String copy = fn(sim, "it");
		check(copy.startsWith("model3D id ") && node("Body").part().nodes.size() == before + 2, "duplicate copies the node and what is in it: " + copy);
		ONode3D body2 = null;
		for (ONode3D n : node("Body").part().nodes) if (n.name.equals("Body") && n != node("Body")) body2 = n;
		check(body2 != null && body2.children().size() == 1 && body2.children().get(0).name.equals("Arm"), "the copy has its own arm");
		check(body2.id != node("Body").id && body2.children().get(0).id != node("Arm").id, "with new ids");
		check(String.join("\n", body2.scriptList).contains("via body"), "and the same script");
		check(fn(sim, "the worldPosition of " + copy).equals(fn(sim, "the worldPosition of model3D \"Body\"")), "in the same place");
		msg(sim, "set the position of " + copy + " to -3,0.5,0");
		// saved and read back
		OStack st = HZ.stack();
		check(st.saveXML != null ? st.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		check(new String(Files.readAllBytes(java.nio.file.Path.of(st.file.getParent(), "_stack.xml")), java.nio.charset.StandardCharsets.UTF_8).contains("parent=\"" + node("Body").id + "\""), "the parent is saved");
		// delete the body: its arm stays where it is in the world, in the scene
		String armWorld = fn(sim, "the worldPosition of model3D \"Arm\"");
		msg(sim, "delete model3D \"Body\"");
		check(node("Arm").parentNode() == body2 || node("Arm").parentNode() == null, "(the first arm found)");
		ONode3D orphan = null;
		for (ONode3D n : body2.part().nodes) if (n.name.equals("Arm") && n.parentNode() == null) orphan = n;
		check(orphan != null && ONode3D.nums(orphan.worldPosition()).equals(armWorld), "deleting the parent leaves the arm where it was: " + (orphan == null ? "none" : ONode3D.nums(orphan.worldPosition())));
		msg(sim, "delete " + copy);
		msg(sim, "delete model3D \"Arm\""); // (both arms: the copy's went to the scene with its body gone)
		msg(sim, "delete model3D \"Arm\"");
		check(orphan.part().find(-1, "Arm", false) == null, "all gone");
	}

	public static void main(String[] args) throws Exception {
		Path root = Files.createTempDirectory("hz-scene3d"), folder = root.resolve("Room.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "set the name of this card to \"Room\"");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "set the name of this card to \"Hall\"");
		msg(sim, "go card \"Room\"");
		OCard room = stack.curCard;
		check(room.name.equals("Room"), "on the room card");

		// ---- the scene and its things, made by script
		msg(sim, "create scene3D \"Stage\"");
		check(fn(sim, "it").matches("card scene3D id \\d+"), "it names the new scene: " + fn(sim, "it"));
		msg(sim, "set the rect of scene3D \"Stage\" to 20,20,340,260");
		check(fn(sim, "the rect of scene3D \"Stage\"").equals("20,20,340,260"), "the scene's rect");
		check(fn(sim, "the name of scene3D 1").equals("card scene3D \"Stage\""), "its name: " + fn(sim, "the name of scene3D 1"));
		check(fn(sim, "the nodes of scene3D \"Stage\"").equals("camera3D \"Camera\"\nlight3D \"Sun\""), "a new scene has a camera and a sun");
		msg(sim, "create field \"Inventory\"");
		msg(sim, "set the rect of card field \"Inventory\" to 360,20,500,60");

		msg(sim, "create model3D \"Floor\"");
		msg(sim, "set the primitive of model3D \"Floor\" to \"plane 3,3,1,1\"");
		msg(sim, "set the color of model3D \"Floor\" to 120,120,130");
		msg(sim, "create model3D \"Door\" in scene3D \"Stage\"");
		msg(sim, "set the primitive of model3D \"Door\" to \"box 0.5,1,0.05\"");
		msg(sim, "set the position of model3D \"Door\" to 0,1,-1.5");
		msg(sim, "set the color of model3D \"Door\" to 140,80,40");
		msg(sim, "create model3D \"Key\"");
		msg(sim, "set the primitive of model3D \"Key\" to \"box 0.25,0.06,0.25\"");
		msg(sim, "set the position of model3D \"Key\" to 1,0.06,0.5");
		msg(sim, "set the rotation of model3D \"Key\" to 0,30,0");
		msg(sim, "set the color of model3D \"Key\" to 240,200,40");
		msg(sim, "set the metallic of model3D \"Key\" to 1");

		check(fn(sim, "the rotation of model3D \"Key\"").equals("0,30,0"), "rotation reads back: " + fn(sim, "the rotation of model3D \"Key\""));
		check(fn(sim, "the position of model3D 2").equals("0,1,-1.5"), "model3D 2 is the door");
		check(fn(sim, "the number of model3D \"Key\"").equals("3"), "the key is model 3");
		check(fn(sim, "the nodeType of node3D \"Sun\"").equals("light"), "node3D finds any kind");
		check(fn(sim, "the long name of model3D \"Key\"").startsWith("model3D \"Key\" of card scene3D \"Stage\" of card"), "long name: " + fn(sim, "the long name of model3D \"Key\""));
		check(fn(sim, "the id of model3D \"Door\"").matches("\\d+"), "a node has an id");
		String doorId = fn(sim, "the id of model3D \"Door\"");
		msg(sim, "set the name of model3D id " + doorId + " to \"Gate\"");
		check(fn(sim, "the id of model3D \"Gate\"").equals(doorId), "a new name keeps the id");
		msg(sim, "set the name of model3D \"Gate\" to \"Door\"");
		try { CorePlayerTest.msg(sim, "set the primitive of model3D \"Door\" to \"teapot\""); } catch (Throwable ignored) {}
		check(fn(sim, "the primitive of model3D \"Door\"").equals("box 0.5,1,0.05"), "a wrong primitive is refused");
		msg(sim, "set the myHealth of model3D \"Door\" to 7");
		check(fn(sim, "the myHealth of model3D \"Door\"").equals("7"), "custom properties on nodes");

		// scripts on the things themselves (the scene's and card's handlers see what the models do not handle)
		node("Key").setScript(String.join("\n",
			"on mouseUp",
			"  hide me",
			"  put \"key\" into card field \"Inventory\"",
			"end mouseUp"));
		node("Door").setScript(String.join("\n",
			"on mouseUp",
			"  if card field \"Inventory\" contains \"key\" then go card \"Hall\"",
			"  else put \"locked\" into card field \"Inventory\"",
			"end mouseUp"));
		room.setScript(String.join("\n",
			"global gLast",
			"on mouseUp",
			"  put the name of the target into gLast",
			"end mouseUp"));

		// ---- clicks: rays through the camera
		int[] key = loc(fn(sim, "screenLoc3D(1,0.06,0.5)"));
		int[] door = loc(fn(sim, "screenLoc3D(0,1,-1.5)"));
		check(key[0] > 20 && key[0] < 340 && key[1] > 20 && key[1] < 260, "the key is inside the scene part: " + key[0] + "," + key[1]);
		sim.click(door[0], door[1]);
		sim.turns(10);
		check(fn(sim, "card field \"Inventory\"").equals("locked"), "the door is locked without the key: field=" + fn(sim, "card field \"Inventory\"") + " door at " + door[0] + "," + door[1] + " clickNode3D=" + fn(sim, "clickNode3D()") + " gLast=" + fn(sim, "gLast") + " posts=" + sim.posts.subList(Math.max(0,sim.posts.size()-12), sim.posts.size()));
		check(fn(sim, "clickNode3D()").equals(node("Door").getLongId()), "clickNode3D names the door: " + fn(sim, "clickNode3D()"));
		check(fn(sim, "item 3 of clickPoint3D()").startsWith("-1.45"), "the click hit the door's front face: " + fn(sim, "clickPoint3D()"));
		check(fn(sim, "clickNormal3D()").equals("0,0,1"), "its normal faces the camera: " + fn(sim, "clickNormal3D()"));
		check(fn(sim, "the long name of model3D \"Key\"").length() > 0, "(sanity)");

		sim.click(key[0], key[1]);
		sim.turns(10);
		check(fn(sim, "card field \"Inventory\"").equals("key"), "taking the key fills the field");
		check(fn(sim, "the visible of model3D \"Key\"").equals("false"), "the key is hidden");
		// the key is gone: a click there hits the floor, which has no script: the card's handler sees it as the target
		sim.click(key[0], key[1]);
		sim.turns(10);
		check(fn(sim, "gLast").equals("model3D \"Floor\""), "a click on the floor reaches the card with the floor as target: " + fn(sim, "gLast"));
		// beside every model (the sky): the scene itself is the target
		sim.click(30, 25);
		sim.turns(10);
		check(fn(sim, "gLast").equals("card scene3D \"Stage\""), "the sky is the scene: " + fn(sim, "gLast"));
		check(fn(sim, "clickNode3D()").isEmpty(), "clickNode3D is empty for the sky");

		// the 3D functions
		String ray = fn(sim, "ray3D(" + door[0] + "," + door[1] + ")");
		check(ray.startsWith("0,1.6,5,"), "a ray from the camera: " + ray);
		String cast = fn(sim, "rayCast3D(0,1,5,0,0,-1)");
		check(cast.startsWith("0,1,-1.45,6.45,model3D id " + doorId), "rayCast3D hits the door: " + cast);
		check(fn(sim, "rayCast3D(0,5,5,0,1,0)").isEmpty(), "a ray into the sky hits nothing");

		// the picture: the door's colour where the door is (the software renderer: no screen here)
		java.awt.image.BufferedImage pic = node("Door").part().picture(320, 240);
		check(pic != null, "the scene draws");
		int c = pic.getRGB(door[0] - 20, door[1] - 20);
		check((c >> 16 & 255) > (c & 255) + 20, "the door is drawn brown where it is: " + Integer.toHexString(c));

		// ---- saved and opened again
		msg(sim, "set the camera of scene3D \"Stage\" to \"Camera\"");
		msg(sim, "set the fog of scene3D \"Stage\" to 200,210,220,8,30");
		msg(sim, "set the visible of model3D \"Key\" to true");
		msg(sim, "put empty into card field \"Inventory\"");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), java.nio.charset.StandardCharsets.UTF_8);
		check(xml.contains("<scene3d ") && xml.contains("<node3d kind=\"model\""), "the stack's XML has the scene");

		sim = PlayerSim.open(folder.toString());
		stack = HZ.stack();
		msg(sim, "go card \"Room\"");
		check(fn(sim, "the nodes of scene3D \"Stage\"").equals("camera3D \"Camera\"\nlight3D \"Sun\"\nmodel3D \"Floor\"\nmodel3D \"Door\"\nmodel3D \"Key\""), "the nodes come back: " + fn(sim, "the nodes of scene3D \"Stage\""));
		check(fn(sim, "the rotation of model3D \"Key\"").equals("0,30,0"), "the key's turn comes back");
		check(fn(sim, "the color of model3D \"Key\"").equals("240,200,40") && fn(sim, "the metallic of model3D \"Key\"").equals("1"), "its material too");
		check(fn(sim, "the id of model3D \"Door\"").equals(doorId), "the door's id too");
		check(fn(sim, "the fog of scene3D \"Stage\"").equals("200,210,220,8,30"), "the scene's settings too");
		check(fn(sim, "the myHealth of model3D \"Door\"").equals("7"), "custom properties too");
		sim.click(key[0], key[1]);
		sim.turns(10);
		check(fn(sim, "card field \"Inventory\"").equals("key"), "the key's script comes back and is hit where it was drawn");
		sim.click(door[0], door[1]);
		sim.turns(10);
		check(HZ.stack().curCard.name.equals("Hall"), "with the key the door goes to the next card");

		// set with expressions as items, as for rect and loc
		msg(sim, "go card \"Room\"");
		msg(sim, "set the position of model3D \"Door\" to (item 1 of the position of model3D \"Door\" + 0.5),1,-1.5");
		check(fn(sim, "the position of model3D \"Door\"").equals("0.5,1,-1.5"), "set evaluates a vector's items: " + fn(sim, "the position of model3D \"Door\""));
		String renderer = fn(sim, "the renderer of scene3D \"Stage\"");
		check(renderer.equals("software") || renderer.startsWith("wgpu-"), "the renderer says what draws: " + renderer);
		asynchronous(node("Door").part());

		hierarchy(sim);
		cameras(sim);
		seeThrough(sim);
		variableRefs(sim);

		// delete
		msg(sim, "go card \"Room\"");
		msg(sim, "delete model3D \"Key\"");
		check(fn(sim, "the number of model3D \"Door\"").equals("2") && fn(sim, "the nodes of scene3D 1").split("\n").length == 4, "delete takes the node out");
		msg(sim, "delete scene3D \"Stage\"");
		check(HZ.stack().curCard.shapeList.stream().noneMatch(s -> s.scene3d != null), "delete scene3D takes the part out");
		System.out.println("Scene3DTest ok");
	}
}
