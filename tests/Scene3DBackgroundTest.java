import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A background's 3D scene and each card's own values (3D-BASIC-SPEC-ja.md §8, 0.3): the scene made while editing the
 * background is on every card of it; a card's position, rotation, scale and visible of a node are that card's own (the
 * background's shown where a card has none); the material and the script are the same on all; editing the background sets
 * the background's value; sharedProperties; cardValues; clicks and the picture follow the card; saved and opened again.
 */
public class Scene3DBackgroundTest {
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
	private static String pos(PlayerSim sim) { return fn(sim, "the position of model3D \"Enemy\""); }
	private static boolean hits(PlayerSim sim, String point) {
		String[] xy = fn(sim, "screenLoc3D(" + point + ")").split(",");
		sim.click(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
		sim.turns(5);
		return fn(sim, "clickNode3D()").contains("model3D");
	}
	private static int red(PlayerSim sim, String point) {
		String[] xy = fn(sim, "screenLoc3D(" + point + ")").split(",");
		OCard cd = HZ.stack().curCard;
		for (OShape s : cd.bg.shapeList) if (s.scene3d != null)
			return s.scene3d.picture(s.width, s.height).getRGB(Integer.parseInt(xy[0]) - s.left, Integer.parseInt(xy[1]) - s.top) >> 16 & 255;
		throw new AssertionError("no background scene");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-bg3d");
		Path folder = dir.resolve("Rooms.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		// a new background with the room on it, and three cards of it
		CorePlayerTest.msg(sim, "doMenu \"New Background\"");
		String a = fn(sim, "the id of this card");
		msg(sim, "set the editBkgnd to true");
		msg(sim, "create scene3D \"Room\"");
		msg(sim, "set the rect of scene3D \"Room\" to 0,0,320,240");
		msg(sim, "create model3D \"Enemy\"");
		msg(sim, "set the color of model3D \"Enemy\" to 255,0,0");
		msg(sim, "set the script of model3D \"Enemy\" to \"on mouseUp\" & return & \"global gHit\" & return & \"put the short id of this card into gHit\" & return & \"end mouseUp\"");
		msg(sim, "set the editBkgnd to false");
		check(stack.curCard.bg.shapeList.stream().anyMatch(s -> s.scene3d != null), "the scene is on the background");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String b = fn(sim, "the id of this card");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String c = fn(sim, "the id of this card");
		check(pos(sim).equals("0,0,0"), "a new card of the background: the background's room");

		// a card's own position
		msg(sim, "go " + a);
		msg(sim, "set the position of model3D \"Enemy\" to 1.5,0,0");
		check(fn(sim, "the cardValues of model3D \"Enemy\"").equals("position"), "this card's own value: " + fn(sim, "the cardValues of model3D \"Enemy\""));
		msg(sim, "go " + b);
		check(pos(sim).equals("0,0,0") && fn(sim, "the cardValues of model3D \"Enemy\"").isEmpty(), "another card: the background's: " + pos(sim));
		check(hits(sim, "0,0,0") && ("card id " + fn(sim, "gHit").replaceAll("\\D", "")).equals(b), "a click on another card finds it at the background's place, the shared script runs");
		check(red(sim, "0,0,0.5") > 150 && red(sim, "1.5,0,0.5") < 100, "drawn there on this card");
		msg(sim, "go " + a);
		check(pos(sim).equals("1.5,0,0"), "back on the card: its own: " + pos(sim));
		check(hits(sim, "1.5,0,0") && !hits(sim, "0,0,0"), "clicks follow the card's own place");
		check(red(sim, "1.5,0,0.5") > 150, "and the picture");

		// the material is the same on every card; visible is each card's
		msg(sim, "set the color of model3D \"Enemy\" to 0,0,255");
		msg(sim, "go " + b);
		check(fn(sim, "the color of model3D \"Enemy\"").equals("0,0,255"), "the material is shared");
		msg(sim, "hide model3D \"Enemy\"");
		msg(sim, "go " + c);
		check(fn(sim, "the visible of model3D \"Enemy\"").equals("true"), "hidden on one card only");
		msg(sim, "go " + b);
		check(fn(sim, "the visible of model3D \"Enemy\"").equals("false"), "still hidden there");
		msg(sim, "show model3D \"Enemy\"");

		// editing the background sets the background's value (this card's own given up)
		msg(sim, "go " + c);
		msg(sim, "set the editBkgnd to true");
		msg(sim, "set the position of model3D \"Enemy\" to 0,1,0");
		msg(sim, "set the editBkgnd to false");
		msg(sim, "go " + b);
		check(pos(sim).equals("0,1,0"), "the background's value moved for cards without their own: " + pos(sim));
		msg(sim, "go " + a);
		check(pos(sim).equals("1.5,0,0"), "a card with its own keeps it");

		// sharedProperties: position shared from now on
		msg(sim, "set the sharedProperties of model3D \"Enemy\" to \"position\"");
		check(pos(sim).equals("0,1,0") && fn(sim, "the sharedProperties of model3D \"Enemy\"").equals("position"), "shared: the background's on every card");
		msg(sim, "set the position of model3D \"Enemy\" to 0,2,0");
		msg(sim, "go " + b);
		check(pos(sim).equals("0,2,0"), "a shared property set on a card is set for all");
		msg(sim, "set the sharedProperties of model3D \"Enemy\" to empty");
		msg(sim, "go " + a);
		check(pos(sim).equals("1.5,0,0"), "not shared again: the card's own comes back");

		// rotation and scale too; cardValues to empty
		msg(sim, "set the rotation of model3D \"Enemy\" to 0,90,0");
		msg(sim, "set the scale of model3D \"Enemy\" to 2");
		check(fn(sim, "the cardValues of model3D \"Enemy\"").equals("position\nrotation\nscale"), "three of this card's own");

		// saved and opened again
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), java.nio.charset.StandardCharsets.UTF_8);
		check(xml.contains("<scene3dCard>") && xml.contains("position=\"1.5,0,0\""), "the card's own values are in the card");
		check(xml.contains("position=\"0,2,0\""), "the background keeps its own value");
		sim = PlayerSim.open(folder.toString());
		msg(sim, "go " + a);
		check(pos(sim).equals("1.5,0,0") && fn(sim, "the scale of model3D \"Enemy\"").equals("2"), "the card's own come back: " + pos(sim));
		msg(sim, "go " + b);
		check(pos(sim).equals("0,2,0") && fn(sim, "the scale of model3D \"Enemy\"").equals("1"), "the background's on another");
		msg(sim, "go " + a);
		msg(sim, "set the cardValues of model3D \"Enemy\" to empty");
		check(pos(sim).equals("0,2,0") && fn(sim, "the cardValues of model3D \"Enemy\"").isEmpty(), "cardValues empty: the background's again");
		System.out.println("Scene3DBackgroundTest ok");
	}
}
