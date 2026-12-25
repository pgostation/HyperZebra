import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A 0.1–0.4 scene3D part moved into the card's own 3D space (3D-BASIC-SPEC-ja.md §4.1.1, 0.5, Scene3DWorld.moveIn): the part
 * goes, its model is the card's (same name, look and place, seen where the part was: its camera's rect is the part's rect),
 * its script is at the top of the card's (a click on the model reaches it), the scripts that still name the part are
 * reported; a background's part's nodes keep each card's own values; all of it saved.
 */
public class Scene3DMoveInTest {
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
	private static int[] point(String loc) { String[] p = loc.split(","); return new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())}; }
	private static int pixel(PlayerSim sim, int[] at) { sim.turns(3); return sim.image.getRGB(at[0], at[1]) & 0xffffff; }
	private static boolean red(int c) { return (c >> 16 & 255) > 120 && (c >> 8 & 255) < 90 && (c & 255) < 90; }
	private static String script(String... lines) { return "\"" + String.join("\" & return & \"", lines) + "\""; }
	private static OShape window(String name) {
		for (OCardBase layer : new OCardBase[]{HZ.stack().curCard, HZ.stack().curCard.bg})
			for (OShape s : layer.shapeList) if (s.scene3d != null && s.name.equals(name)) return s;
		throw new AssertionError("no scene3D " + name);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-move-in");
		Path folder = dir.resolve("MoveIn.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card1 = fn(sim, "the id of this card");

		// a 0.1–0.4 scene part with a model, a script, and a card script that names it
		msg(sim, "create scene3D \"View\"");
		msg(sim, "set the rect of scene3D \"View\" to 40,40,280,220");
		msg(sim, "set the transparent of scene3D \"View\" to false");
		msg(sim, "create model3D \"Box\" in scene3D \"View\"");
		msg(sim, "set the color of model3D \"Box\" to 220,30,30");
		msg(sim, "set the position of model3D \"Box\" to 0,0.5,0");
		msg(sim, "set the script of scene3D \"View\" to " + script("on mouseUp", "set the uHit of this card to view1", "end mouseUp"));
		msg(sim, "set the script of this card to " + script("on fooBar", "put the position of model3D Box of scene3D View", "end fooBar"));
		// (the card script names it without quotes: counted only with them, so name it in a button too)
		msg(sim, "create button \"Uses\"");
		msg(sim, "set the script of button \"Uses\" to " + script("on mouseUp", "hide scene3D " + "\" & quote & \"View\" & quote & \"", "end mouseUp"));
		int[] box = point(fn(sim, "screenLoc3D(0,0.5,0)"));
		check(red(pixel(sim, box)), "the box in the part before");

		OShape view = window("View");
		String naming = Scene3DWorld.moveIn(view);
		OCard.reloadCurrentCard();
		sim.turns(5);
		check(naming.contains("button \"Uses\""), "the scripts that name the part are listed: " + naming);
		check(fn(sim, "the number of shapes").equals("0"), "the part is gone");
		check(fn(sim, "the name of model3D \"Box\"").equals("card model3D \"Box\""), "the box is the card's");
		check(fn(sim, "the color of model3D \"Box\"").equals("220,30,30") && fn(sim, "the position of model3D \"Box\"").equals("0,0.5,0"), "same look and place");
		check(fn(sim, "the rect of camera3D \"Camera\"").equals("40,40,280,220"), "its camera draws where the part was: " + fn(sim, "the rect of camera3D \"Camera\""));
		check(fn(sim, "the camera of this card").equals("Camera"), "the card looks through it");
		int[] box2 = point(fn(sim, "screenLoc3D(0,0.5,0)"));
		check(Math.abs(box2[0] - box[0]) <= 1 && Math.abs(box2[1] - box[1]) <= 1, "seen at the same place: " + box[0] + "," + box[1] + " → " + box2[0] + "," + box2[1]);
		check(red(pixel(sim, box2)), "and drawn there");
		check(fn(sim, "the skyColor of this card").length() > 0, "its background colour is the card's sky");
		check(fn(sim, "the script of this card").startsWith("-- (moved from"), "its script at the top of the card's");
		sim.click(box2[0], box2[1]);
		check(fn(sim, "the uHit of this card").equals("view1"), "a click on the box reaches the moved script");

		// a background's part: each card's own place of its model moves with it
		msg(sim, "create bg scene3D \"Hall\"");
		msg(sim, "create bg model3D \"Pillar\" in bg scene3D \"Hall\"");
		msg(sim, "set the position of model3D \"Pillar\" to 1,0,0");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card2 = fn(sim, "the id of this card");
		msg(sim, "set the position of model3D \"Pillar\" to 2,0,0");
		check(fn(sim, "the position of model3D \"Pillar\"").equals("2,0,0"), "card 2's own place");
		Scene3DWorld.moveIn(window("Hall"));
		OCard.reloadCurrentCard();
		check(fn(sim, "the name of model3D \"Pillar\"").equals("bkgnd model3D \"Pillar\""), "the pillar is the background's");
		check(fn(sim, "the position of model3D \"Pillar\"").equals("2,0,0"), "card 2 keeps its own place: " + fn(sim, "the position of model3D \"Pillar\""));
		CorePlayerTest.msg(sim, "go " + card1);
		check(fn(sim, "the position of model3D \"Pillar\"").equals("1,0,0"), "card 1 the background's: " + fn(sim, "the position of model3D \"Pillar\""));

		// saved
		OStack st = HZ.stack();
		st.changed = true;
		check(st.saveXML != null ? st.saveXML.saveStackNow() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + card1);
		check(fn(sim, "the number of shapes").equals("0") && fn(sim, "the color of model3D \"Box\"").equals("220,30,30"), "the box after opening again");
		check(red(pixel(sim, box2)), "drawn after opening again");
		CorePlayerTest.msg(sim, "go " + card2);
		check(fn(sim, "the position of model3D \"Pillar\"").equals("2,0,0"), "card 2's place after opening again");
		System.out.println("Scene3DMoveInTest ok");
	}
}
