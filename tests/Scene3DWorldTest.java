import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The card's 3D space (3D-BASIC-SPEC-ja.md §4.1, D10, 0.5): models put straight on the card (no scene3D part) are seen in the
 * card window over the background's picture and under the parts; a click on one goes to it, a click beside it to the card, a
 * button over it takes its own click. A background's nodes are seen on each of its cards (each card's own position kept),
 * the 3D settings are card and background properties (the card's over the background's), all of it saved; stepFrame comes
 * to the card.
 */
public class Scene3DWorldTest {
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
	private static int[] point(String loc) {
		String[] p = loc.split(",");
		return new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())};
	}
	private static int pixel(PlayerSim sim, int[] at) {
		sim.turns(3);
		return sim.image.getRGB(at[0], at[1]) & 0xffffff;
	}
	private static boolean reddish(int rgb) { return (rgb >> 16 & 255) > 120 && (rgb >> 8 & 255) < 90 && (rgb & 255) < 90; }
	private static void drag(PlayerSim sim, int[] a, int[] b) {
		sim.mouseX = a[0]; sim.mouseY = a[1]; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, a[0], a[1], 0, 0, 0, 1});
		sim.turns(3);
		for (int i = 1; i <= 4; i++) { sim.mouseX = a[0] + (b[0] - a[0]) * i / 4; sim.mouseY = a[1] + (b[1] - a[1]) * i / 4; sim.turns(2); }
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, b[0], b[1], 0, 0, 0, 1});
		sim.turns(5);
	}
	private static String script(String... lines) { return "\"" + String.join("\" & return & \"", lines) + "\""; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-world3d");
		Path folder = dir.resolve("World.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card1 = fn(sim, "the id of this card");

		// a model put on the card itself
		msg(sim, "create model3D \"Box\"");
		check(fn(sim, "the name of model3D \"Box\"").equals("card model3D \"Box\""), "named as a card part: " + fn(sim, "the name of model3D \"Box\""));
		check(fn(sim, "the long name of model3D \"Box\"").startsWith("card model3D \"Box\" of card"), "its long name: " + fn(sim, "the long name of model3D \"Box\""));
		check(fn(sim, "the number of shapes").equals("0"), "no scene3D part was made");
		msg(sim, "create light3D \"Lamp\" in this card");
		check(fn(sim, "the nodes of this card").equals("model3D \"Box\"\nlight3D \"Lamp\"") || fn(sim, "the nodes of this card").replace("\r", "\n").equals("model3D \"Box\"\nlight3D \"Lamp\""),
			"create … in this card, the nodes of this card: " + fn(sim, "the nodes of this card"));
		msg(sim, "delete light3D \"Lamp\"");
		String it = fn(sim, "the id of card model3D \"Box\"");
		check(fn(sim, "the name of card model3D id " + it).equals("card model3D \"Box\""), "found as card model3D id");
		msg(sim, "set the primitive of model3D \"Box\" to \"box 0.6,0.6,0.6\"");
		msg(sim, "set the color of model3D \"Box\" to 220,30,30");
		msg(sim, "set the position of model3D \"Box\" to 0,0.6,0");
		int[] box = point(fn(sim, "screenLoc3D(0,0.6,0)"));
		check(reddish(pixel(sim, box)), "the box is drawn in the card window: " + Integer.toHexString(pixel(sim, box)));
		int[] corner = {3, 3};
		check(!reddish(pixel(sim, corner)), "beside it the card shows (no sky colour)");

		// clicks
		msg(sim, "set the script of model3D \"Box\" to " + script("on mouseUp", "set the uHit of this card to box", "end mouseUp"));
		msg(sim, "set the uSteps of this card to 0");
		msg(sim, "set the script of this card to " + script("on mouseUp", "set the uHit of this card to card1", "end mouseUp",
			"on stepFrame dt", "set the uSteps of this card to the uSteps of this card + 1", "end stepFrame"));
		sim.click(box[0], box[1]);
		check(fn(sim, "the uHit of this card").equals("box"), "a click on the box goes to it: " + fn(sim, "the uHit of this card"));
		check(fn(sim, "clickNode3D()").contains("model3D id " + it), "clickNode3D: " + fn(sim, "clickNode3D()"));
		sim.click(corner[0], corner[1]);
		check(fn(sim, "the uHit of this card").equals("card1"), "a click beside it goes to the card");
		msg(sim, "create button \"HUD\"");
		msg(sim, "set the rect of button \"HUD\" to " + (box[0] - 6) + "," + (box[1] - 6) + "," + (box[0] + 6) + "," + (box[1] + 6));
		msg(sim, "set the script of button \"HUD\" to " + script("on mouseUp", "set the uHit of this card to button1", "end mouseUp"));
		sim.click(box[0], box[1]);
		check(fn(sim, "the uHit of this card").equals("button1"), "a button over the box takes its click");
		msg(sim, "delete button \"HUD\"");

		// mouseWithin comes to the node under the pointer while it rests there
		msg(sim, "set the uWithin of this card to 0");
		msg(sim, "set the script of model3D \"Box\" to " + script("on mouseUp", "set the uHit of this card to box", "end mouseUp",
			"on mouseWithin", "set the uWithin of this card to the uWithin of this card + 1", "end mouseWithin"));
		sim.mouseX = box[0]; sim.mouseY = box[1];
		sim.events.add(new int[]{PlayerHost.MOVE, box[0], box[1], 0, 0, 0, 0});
		sim.turns(40);
		int within = Integer.parseInt(fn(sim, "the uWithin of this card"));
		check(within > 0, "mouseWithin reaches the node: " + within);
		sim.mouseX = corner[0]; sim.mouseY = corner[1];
		sim.events.add(new int[]{PlayerHost.MOVE, corner[0], corner[1], 0, 0, 0, 0});
		sim.turns(5);
		int after = Integer.parseInt(fn(sim, "the uWithin of this card"));
		sim.turns(40);
		check(Integer.parseInt(fn(sim, "the uWithin of this card")) == after, "and stops when the pointer leaves it");

		// stepFrame comes to the card
		sim.turns(30);
		check(Integer.parseInt(fn(sim, "the uSteps of this card")) > 0, "stepFrame reaches the card");

		// settings: the background's, the card's over them
		msg(sim, "set the skyColor of this background to 0,0,255");
		check((pixel(sim, corner) & 0xff) > 200 && (pixel(sim, corner) >> 16 & 255) < 40, "the background's sky: " + Integer.toHexString(pixel(sim, corner)));
		msg(sim, "set the skyColor of this card to 0,255,0");
		check((pixel(sim, corner) >> 8 & 255) > 200 && (pixel(sim, corner) & 0xff) < 40, "the card's sky over it");
		check(fn(sim, "the skyColor of this card").equals("0,255,0") && fn(sim, "the skyColor of this background").equals("0,0,255"), "both read back");

		// a background's model on every card of it, each card's own position
		msg(sim, "create bg model3D \"Wall\"");
		check(fn(sim, "the name of model3D \"Wall\"").equals("bkgnd model3D \"Wall\""), "a background's node: " + fn(sim, "the name of model3D \"Wall\""));
		msg(sim, "set the position of model3D \"Wall\" to -2,0.5,0");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card2 = fn(sim, "the id of this card");
		check(fn(sim, "the position of model3D \"Wall\"").equals("-2,0.5,0"), "seen on the next card: " + fn(sim, "the position of model3D \"Wall\""));
		check(fn(sim, "the skyColor of this card").equals("0,0,255"), "the new card takes the background's sky");
		msg(sim, "set the position of model3D \"Wall\" to 2,0.5,0");
		CorePlayerTest.msg(sim, "go " + card1);
		check(fn(sim, "the position of model3D \"Wall\"").equals("-2,0.5,0"), "each card keeps its own position: " + fn(sim, "the position of model3D \"Wall\""));

		// saved and opened again
		OStack st = HZ.stack();
		st.changed = true;
		check(st.saveXML != null ? st.saveXML.saveStackNow() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		String xml = Files.readString(folder.resolve("_stack.xml"));
		check(xml.contains("<world3d>"), "the worlds are saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + card1);
		check(fn(sim, "the color of model3D \"Box\"").equals("220,30,30"), "the box after opening again");
		check(fn(sim, "the skyColor of this card").equals("0,255,0") && fn(sim, "the skyColor of this background").equals("0,0,255"), "the settings too");
		check(fn(sim, "the position of model3D \"Wall\"").equals("-2,0.5,0"), "the wall on card 1");
		CorePlayerTest.msg(sim, "go " + card2);
		check(fn(sim, "the position of model3D \"Wall\"").equals("2,0.5,0"), "and on card 2: " + fn(sim, "the position of model3D \"Wall\""));
		box = point(fn(sim, "screenLoc3D(0,0.6,0)"));
		CorePlayerTest.msg(sim, "go " + card1);
		check(reddish(pixel(sim, box)), "drawn after opening again");

		// a button and a field put in the 3D space (§4.6)
		msg(sim, "create button \"Sign\"");
		msg(sim, "set the rect of button \"Sign\" to 20,20,140,60");
		msg(sim, "set the script of button \"Sign\" to " + script("on mouseUp", "set the uHit of this card to sign1", "end mouseUp"));
		msg(sim, "set the space3D of button \"Sign\" to world");
		check(fn(sim, "the space3D of button \"Sign\"").equals("world"), "the button is in the 3D space");
		check(!fn(sim, "the position3D of button \"Sign\"").isEmpty(), "placed where it was seen: " + fn(sim, "the position3D of button \"Sign\""));
		msg(sim, "set the position3D of button \"Sign\" to 1.5,1.2,0");
		msg(sim, "set the rotation3D of button \"Sign\" to 0,0,0");
		int[] sign = point(fn(sim, "screenLoc3D(1.5,1.2,0)"));
		int signPx = pixel(sim, sign);
		check((signPx >> 8 & 255) < 200 || (signPx >> 16 & 255) > 200, "the board is drawn over the green sky: " + Integer.toHexString(signPx));
		sim.click(sign[0], sign[1]);
		check(fn(sim, "the uHit of this card").equals("sign1"), "a click on the board goes to the button: " + fn(sim, "the uHit of this card"));
		sim.click(30, 30);
		check(fn(sim, "the uHit of this card").equals("card1"), "its old place on the screen is the card's now");

		msg(sim, "create field \"Note\"");
		msg(sim, "set the rect of field \"Note\" to 20,100,220,140");
		msg(sim, "set the space3D of field \"Note\" to world");
		msg(sim, "set the position3D of field \"Note\" to -1.5,1.2,0");
		msg(sim, "set the rotation3D of field \"Note\" to 0,0,0");
		int[] note = point(fn(sim, "screenLoc3D(-1.5,1.2,0)"));
		sim.click(note[0], note[1]);
		for (char ch : "hi".toCharArray()) sim.key(ch, ch);
		check(fn(sim, "field \"Note\"").equals("hi"), "typed into the field on its board: " + fn(sim, "field \"Note\""));
		// a drag across the board selects in the field (each point of the drag found on the board's plane)
		msg(sim, "put \"hello wide world\" into field \"Note\"");
		int[] from = point(fn(sim, "screenLoc3D(-2.42,1.2,0)")), to = point(fn(sim, "screenLoc3D(-0.62,1.2,0)"));
		drag(sim, from, to);
		OField nf = null;
		for (OField of : HZ.stack().curCard.fldList) if (of.name.equals("Note")) nf = of;
		int s0 = nf.view().getSelectionStart(), s1 = nf.view().getSelectionEnd();
		check(s0 <= 1 && s1 >= 12, "dragged from near its left to near its right: " + s0 + "-" + s1);
		// past the board's right edge: to the end of the line
		drag(sim, from, new int[]{to[0] + 80, to[1]});
		check(nf.view().getSelectionEnd() == "hello wide world".length(), "past the edge: to the end " + nf.view().getSelectionEnd());

		st = HZ.stack();
		st.changed = true;
		check(st.saveXML != null ? st.saveXML.saveStackNow() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved again");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + card1);
		check(fn(sim, "the space3D of button \"Sign\"").equals("world") && fn(sim, "the position3D of button \"Sign\"").equals("1.5,1.2,0"), "kept in the 3D space");
		sim.click(sign[0], sign[1]);
		check(fn(sim, "the uHit of this card").equals("sign1"), "and clicked there after opening again");
		msg(sim, "set the space3D of button \"Sign\" to screen");
		sim.click(30, 30);
		check(fn(sim, "the uHit of this card").equals("sign1"), "back on the screen at its rect");
		System.out.println("Scene3DWorldTest ok");
	}
}
