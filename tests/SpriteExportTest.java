import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Sprites made buttons for OpenXTalk (SpriteExport, SPRITE-GAMELOOP-SPEC-ja.md §7.3): a sprite with an icon becomes a
 * transparent button with that icon, a filled one an opaque button of its colour, at their places with their names, scripts
 * and the custom properties hzSprite, hzX, hzY, hzVelocity; a spawned one is dropped; the card gets the loop script, which
 * (run here as plain HyperTalk) moves the moving button by its velocity and sends stepFrame to the button and to the card.
 */
public class SpriteExportTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-sprite-export");
		Path folder = dir.resolve("Export.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard card = stack.curCard;
		card.setScript("on stepFrame\n  global gCard\n  add 1 to gCard\nend stepFrame");
		OSprite ship = SpriteLayer.create(card, "Ship");
		ship.icon = "30001"; ship.x = 100; ship.y = 100; ship.vx = 60;
		ship.setScript("on stepFrame\n  global gShip\n  add 1 to gShip\nend stepFrame");
		OSprite box = SpriteLayer.create(card, "Box");
		box.fill = 0xFFFF0000; box.w = 20; box.h = 10; box.x = 300; box.y = 50;
		box.setScript("on mouseUp\n  beep\nend mouseUp");
		SpriteLayer.makeTemplate("Crate", box);
		SpriteLayer.spawn(card, card, "Temp", null);

		check(SpriteExport.toButtons(card) == 2, "two kept sprites made buttons");
		check(card.sprites.isEmpty(), "no sprites left");
		OButton sb = null, bb = null;
		for (OButton b : card.btnList) { if (b.name.equals("Ship")) sb = b; if (b.name.equals("Box")) bb = b; }
		check(sb != null && sb.icon == 30001 && sb.style == 1 && sb.left == 84 && sb.width == 32, "Ship: a transparent button with its icon");
		check(bb != null && String.join("\n", bb.scriptList).contains("from template2D \"Crate\"") && String.join("\n", bb.scriptList).contains("beep"), "the template's script in the button's");
		check(bb != null && bb.style == 2 && bb.bgColor.getRGB() == 0xFFFF0000 && bb.left == 290 && bb.width == 20, "Box: an opaque button of its colour");
		check("true".equals(sb.userProp("hzsprite")) && "60,0".equals(sb.userProp("hzvelocity")), "the custom properties");
		check(String.join("\n", card.scriptList).contains("\"Ship,60,0\""), "the moving button written into the loop");
		check(String.join("\n", card.scriptList).startsWith("-- HyperZebra's game loop"), "the loop script on the card");

		CorePlayerTest.msg(sim, "go next card");
		CorePlayerTest.msg(sim, "go prev card");
		CorePlayerTest.msg(sim, "put 0 into gShip");
		CorePlayerTest.msg(sim, "put 0 into gCard");
		run(sim, 1_000_000_000L);
		int x = Integer.parseInt(fn(sim, "item 1 of the loc of button \"Ship\""));
		check(x > 140 && x < 170, "the button moved by its velocity: " + x);
		check(Integer.parseInt(fn(sim, "gShip")) > 30 && Integer.parseInt(fn(sim, "gCard")) > 30, "stepFrame to the button and the card: " + fn(sim, "gShip") + " " + fn(sim, "gCard"));
		// the action names (INPUT-TOUCH-PWA-SPEC-ja.md §6): functions of their own on each card whose scripts read them (keys only)
		stack.actions = "jump: space, k, pad 1, touch";
		check(SpriteExport.actionsToCards(stack) == 0, "no card reads actions yet");
		sb.setScript("on stepFrame\n  if actionHeld(\"jump\") then beep\nend stepFrame");
		check(SpriteExport.actionsToCards(stack) == 1, "the card whose button reads them");
		String cs = String.join("\n", card.scriptList);
		check(cs.startsWith("-- HyperZebra's action names for OpenXTalk") && cs.contains("case \"jump\"") && cs.contains("hzKeysHeld(tDown, \"32,107\")")
			&& cs.contains("case \"move x\"") && cs.contains("hzKeysHeld(tDown, \"65363,100\") - hzKeysHeld(tDown, \"65361,97\")")
			&& cs.contains("function actionPressed pName") && cs.contains("function actionVector pName") && cs.contains("-- HyperZebra's game loop"), "the functions before the card's own script");
		// the save words (SAVE-INSPECT-SPEC-ja.md §6): after then of a one-line if, without the, in the function's form, a name
		// that is a function call (2026-12-12: 2D Game Frameworks, Prism Isles)
		check(SpriteExport.rewriteSaveWords("  if n > best then set savedValue(\"best\") to n").equals("  if n > best then hzSetSavedValue \"best\", n")
			&& SpriteExport.rewriteSaveWords("  put the savedValue of recordKey(\"moves\") into m").equals("  put savedValue(recordKey(\"moves\")) into m")
			&& SpriteExport.rewriteSaveWords("  set savedValue of (\"a\" & n) to 3").equals("  hzSetSavedValue (\"a\" & n), 3")
			&& SpriteExport.rewriteSaveWords("  if done then save game").equals("  if done then hzSaveGame"), "save words rewritten");
		// the functions on the cards that use them; in the stack's script once the stack's script does (its handlers' calls
		// do not pass the cards)
		card.setScript("on openCard\n  set the savedValue of \"best\" to 1\nend openCard\n" + String.join("\n", card.scriptList));
		check(SpriteExport.savesToScripts(stack) == 1 && String.join("\n", card.scriptList).startsWith("-- HyperZebra's save data for OpenXTalk"), "the card's");
		stack.setScript("on markVisited\n  set the savedValue of \"seen\" to true\nend markVisited");
		check(SpriteExport.savesToScripts(stack) == 1 && String.join("\n", stack.scriptList).contains("on hzSetSavedValue pName, pValue")
			&& String.join("\n", stack.scriptList).startsWith("on markVisited\n  hzSetSavedValue \"seen\", true"), "the stack's: " + stack.scriptList);
		System.out.println("SpriteExportTest ok");
	}
}
