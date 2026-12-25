import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Making things while playing (SPRITE-GAMELOOP-SPEC-ja.md §4, §5.2 ⑥ ⑦, stage 3) in the player's loop: create template2D from
 * a sprite (its script moves to the template); spawn sprite from template2D at a place (spawned sent, ids from 1,000,000,
 * not given again in a visit, counted afresh on the next); a change to the template's script reaches every sprite made
 * from it; delete sends despawned; spawned things are not saved and do not change the stack; leaving the card takes them
 * away; delete spawned, delete sprites of group; the limit of 20,000; offscreen delete; hitGroups' spriteHit and
 * spriteHitEnd; spawn model3D from template3D; create sprite from template2D (kept); delete template2D refused while a kept
 * sprite uses it; the template read back.
 */
public class SpawnTest {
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
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return true;
		return false;
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	private static String xml(Path folder) throws Exception { return new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8); }
	private static void save(OStack stack) { check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved"); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-spawn");
		Path folder = dir.resolve("Spawn.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");

		// a template from a sprite
		msg(sim, "create sprite \"Enemy\" from icon 30001");
		msg(sim, "set the group of sprite \"Enemy\" to \"enemy\"");
		msg(sim, "set the uHp of sprite \"Enemy\" to 3");
		msg(sim, "set the loc of sprite \"Enemy\" to 400,40");
		OSprite enemy = SpriteLayer.find(stack.curCard, "Enemy", false);
		enemy.setScript("on spawned\n  set the uKind of me to \"grunt\"\nend spawned\non despawned\n  global gGone\n  add 1 to gGone\nend despawned");
		msg(sim, "create template2D \"Enemy\" from sprite \"Enemy\"");
		check(fn(sim, "it").startsWith("template2D id "), "it: " + fn(sim, "it"));
		check(fn(sim, "the script of sprite \"Enemy\"").isEmpty() && fn(sim, "the script of template2D \"Enemy\"").contains("on spawned"), "the script moved to the template");
		check(fn(sim, "the template of sprite \"Enemy\"").equals("Enemy"), "the sprite is the template's");
		save(stack);
		check(!stack.curCard.changed, "saved: no change");

		// spawn
		msg(sim, "put 0 into gGone");
		msg(sim, "spawn sprite from template2D \"Enemy\" at 100,50");
		check(fn(sim, "it").equals("sprite id 1000000"), "the first spawned id: " + fn(sim, "it"));
		check(fn(sim, "the spawned of sprite id 1000000").equals("true") && fn(sim, "the spawned of sprite \"Enemy\"").equals("false"), "spawned");
		check(fn(sim, "the uKind of sprite id 1000000").equals("grunt"), "spawned sent to it (the template's handler)");
		check(fn(sim, "the loc of sprite id 1000000").equals("100,50") && fn(sim, "the icon of sprite id 1000000").equals("30001")
			&& fn(sim, "the group of sprite id 1000000").equals("enemy") && fn(sim, "the uHp of sprite id 1000000").equals("3"), "a copy of the template's sprite");
		check(!stack.curCard.changed, "spawning is no change of the stack");
		msg(sim, "spawn sprite \"Second\" from template2D \"Enemy\"");
		check(fn(sim, "it").equals("sprite id 1000001") && fn(sim, "the name of sprite id 1000001").contains("Second"), "named");
		msg(sim, "delete sprite id 1000001");
		check(fn(sim, "gGone").equals("1"), "despawned on delete: " + fn(sim, "gGone"));
		msg(sim, "spawn sprite from template2D id " + SpriteLayer.template(stack, "Enemy").id);
		check(fn(sim, "it").equals("sprite id 1000002"), "an id is not given again in a visit: " + fn(sim, "it"));

		// the template's script reaches them all
		msg(sim, "set the script of template2D \"Enemy\" to \"on stepFrame\" & return & \"global gSteps\" & return & \"add 1 to gSteps\" & return & \"end stepFrame\"");
		msg(sim, "put 0 into gSteps");
		run(sim, 500_000_000L);
		int steps = Integer.parseInt(fn(sim, "gSteps"));
		check(steps > 75, "three sprites of the template step: " + steps);

		// not saved
		msg(sim, "set the uHp of sprite id 1000000 to 9");
		check(!stack.curCard.changed, "a spawned sprite's change is no change");
		stack.curCard.changed = true;
		save(stack);
		String x = xml(folder);
		check(!x.contains("id=\"1000000\"") && x.contains("<prototype2d>") && x.contains("<needs>sprites</needs>"), "spawned not saved, the template is");

		// leaving the card
		CorePlayerTest.msg(sim, "go first card");
		run(sim, 100_000_000L);
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "the number of sprites").equals("1"), "left and back: only the kept sprite: " + fn(sim, "the number of sprites"));
		msg(sim, "spawn sprite from template2D \"Enemy\"");
		check(fn(sim, "it").equals("sprite id 1000000"), "a new visit counts again: " + fn(sim, "it"));

		// delete spawned, of group
		msg(sim, "spawn sprite from icon 30001");
		msg(sim, "set the group of it to \"bullet\"");
		msg(sim, "delete sprites of group \"enemy\"");
		check(fn(sim, "the number of sprites").equals("2"), "delete sprites of group: the spawned enemies only: " + fn(sim, "the number of sprites"));
		msg(sim, "delete spawned");
		check(fn(sim, "the number of sprites").equals("1"), "delete spawned");

		// the limit
		boolean stopped = false;
		int made = 0;
		try { for (int i = 0; i < 25000; i++) { SpriteLayer.spawn(stack.curCard, stack.curCard, "", null); made++; } }
		catch (xTalkException e) { stopped = true; }
		check(stopped && made == SpriteLayer.MAX_SPAWNED, "at most 20,000 spawned: " + made);
		msg(sim, "delete spawned");
		check(SpriteLayer.spawnedCount() == 0, "all gone");
		msg(sim, "set the spawnLimit of this stack to 50");
		stopped = false; made = 0;
		try { for (int i = 0; i < 100; i++) { SpriteLayer.spawn(stack.curCard, stack.curCard, "", null); made++; } }
		catch (xTalkException e) { stopped = true; }
		check(stopped && made == 50 && fn(sim, "the spawnLimit of this stack").equals("50"), "the stack's spawnLimit: " + made);
		msg(sim, "delete spawned");

		// offscreen delete (despawned reaches the card: the template's script has no handler for it now)
		stack.curCard.setScript("on despawned\n  global gGone\n  add 1 to gGone\nend despawned");
		msg(sim, "put 0 into gGone");
		msg(sim, "spawn sprite from template2D \"Enemy\" at 400,200");
		msg(sim, "set the velocity of it to 800,0");
		msg(sim, "set the offscreen of it to delete");
		run(sim, 1_000_000_000L);
		check(fn(sim, "there is a sprite id 1000000").equals("false") && fn(sim, "gGone").equals("1"), "off the screen: despawned and gone: "
			+ fn(sim, "there is a sprite id 1000000") + " " + fn(sim, "gGone") + " " + SpriteLayer.spawnedNow());

		// hitGroups: spriteHit, spriteHitEnd
		msg(sim, "set the hitGroups of this card to \"bullet:enemy\"");
		OSprite target = SpriteLayer.find(stack.curCard, "Enemy", false);
		target.setScript("on spriteHit other\n  global gHit\n  put \"hit \" & word 1 to 4 of other after gHit\nend spriteHit\non spriteHitEnd other\n  global gHit\n  put \" end\" after gHit\nend spriteHitEnd");
		msg(sim, "put empty into gHit");
		msg(sim, "spawn sprite \"Shot\" at 340,40");
		msg(sim, "set the fill of it to 255,255,0");
		msg(sim, "set the width of it to 4");
		msg(sim, "set the height of it to 4");
		msg(sim, "set the group of it to \"bullet\"");
		msg(sim, "set the velocity of it to 120,0");
		run(sim, 1_200_000_000L);
		check(fn(sim, "gHit").startsWith("hit card sprite id 10"), "spriteHit with the other's id: " + fn(sim, "gHit"));
		check(fn(sim, "gHit").endsWith(" end"), "spriteHitEnd when it passed: " + fn(sim, "gHit"));
		// two shots reach an enemy in the same step and the first touch deletes it: the second shot is not told about a
		// sprite that is gone (its handler would fail on "the group of other")
		msg(sim, "pause game"); // (both shots set up before either moves)
		msg(sim, "spawn sprite \"E2\" at 400,200");
		msg(sim, "set the group of it to \"enemy\"");
		msg(sim, "set the script of it to \"on spriteHit\" & return & \"delete me\" & return & \"end spriteHit\"");
		for (int y : new int[]{199, 201}) {
			msg(sim, "spawn sprite from template2D \"Enemy\" at 360," + y);
			msg(sim, "set the template of it to empty");
			msg(sim, "set the group of it to \"bullet\"");
			msg(sim, "set the script of it to \"on spriteHit other\" & return & \"global gGroups\" & return & \"put the group of other after gGroups\" & return & \"end spriteHit\"");
			msg(sim, "set the velocity of it to 200,0");
		}
		int postsBefore = sim.posts.size();
		msg(sim, "resume game");
		run(sim, 500_000_000L);
		for (String post : sim.posts.subList(postsBefore, sim.posts.size())) check(!post.toLowerCase().contains("error"), "no touch with a deleted sprite: " + post);
		check(fn(sim, "there is a sprite \"E2\"").equals("false"), "the enemy went at the first touch");
		check(fn(sim, "gGroups").equals("enemy"), "only the first shot was told: " + fn(sim, "gGroups"));

		// spawn model3D from template3D
		msg(sim, "create model3D \"Rock\"");
		msg(sim, "create template3D \"Rock\" from model3D \"Rock\"");
		msg(sim, "delete model3D \"Rock\"");
		msg(sim, "spawn model3D \"Pebble\" from template3D \"Rock\" at 1,2,3");
		check(fn(sim, "the position of model3D \"Pebble\"").equals("1,2,3"), "a spawned model at its place: " + fn(sim, "the position of model3D \"Pebble\""));
		stack.curCard.changed = true;
		save(stack);
		check(!xml(folder).contains("name=\"Pebble\""), "a spawned model is not saved");
		CorePlayerTest.msg(sim, "go first card");
		run(sim, 100_000_000L);
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "there is a model3D \"Pebble\"").equals("false"), "and goes with the card");

		// spawn model3D|camera3D|light3D (GODOT-NODES-SPEC-ja.md §13.1): a box, an empty mesh, one in another, a camera and a light;
		// not saved, the stack not changed, gone with the card
		save(stack);
		msg(sim, "spawn model3D \"Pivot\" from mesh at 0,1,0");
		check(fn(sim, "the primitive of model3D \"Pivot\"").equals("mesh"), "an empty mesh: " + fn(sim, "the primitive of model3D \"Pivot\""));
		msg(sim, "set the rotation of model3D \"Pivot\" to 0,90,0");
		msg(sim, "spawn model3D \"Ball\" on model3D \"Pivot\"");
		check(fn(sim, "the parent of model3D \"Ball\"").contains("\"Pivot\"") && fn(sim, "the worldPosition of model3D \"Ball\"").equals("0,1,0"), "in the node, at its place: "
			+ fn(sim, "the parent of model3D \"Ball\"") + " " + fn(sim, "the worldPosition of model3D \"Ball\""));
		check(fn(sim, "the primitive of model3D \"Ball\"").startsWith("box "), "a box without from: " + fn(sim, "the primitive of model3D \"Ball\""));
		msg(sim, "set the primitive of model3D \"Ball\" to \"sphere 0.5,24,12\"");
		msg(sim, "set the position of model3D \"Ball\" to 0,0,-2");
		check(fn(sim, "item 1 of the worldPosition of model3D \"Ball\"").startsWith("-2") || fn(sim, "item 1 of the worldPosition of model3D \"Ball\"").startsWith("-1.99"),
			"its place in the turned node: " + fn(sim, "the worldPosition of model3D \"Ball\""));
		msg(sim, "spawn camera3D \"Eye\" at 0,2,5");
		check(fn(sim, "the nodeType of node3D \"Eye\"").equals("camera") && fn(sim, "the position of camera3D \"Eye\"").equals("0,2,5"), "a spawned camera");
		msg(sim, "spawn light3D \"Lamp\" at 0,3,0");
		msg(sim, "set the lightType of light3D \"Lamp\" to point");
		check(fn(sim, "the nodeType of node3D \"Lamp\"").equals("light") && fn(sim, "the lightType of light3D \"Lamp\"").equals("point"), "a spawned light");
		msg(sim, "set the vertices of model3D \"Pivot\" to \"0,0,0\" & return & \"1,0,0\" & return & \"0,1,0\"");
		msg(sim, "set the triangles of model3D \"Pivot\" to \"1,2,3\"");
		check(!stack.curCard.changed, "spawning 3D objects and changing them is no change of the stack");
		stack.curCard.changed = true;
		save(stack);
		check(!xml(folder).contains("name=\"Pivot\"") && !xml(folder).contains("name=\"Lamp\""), "spawned 3D objects are not saved");
		msg(sim, "delete model3D \"Pivot\"");
		check(fn(sim, "there is a model3D \"Ball\"").equals("true"), "deleting a spawned node leaves what is in it");
		CorePlayerTest.msg(sim, "go first card");
		run(sim, 100_000_000L);
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "there is a model3D \"Ball\"").equals("false") && fn(sim, "there is a light3D \"Lamp\"").equals("false"), "and they go with the card");

		// spawned parts (§4.4): a copy of a button, not saved, gone with the card; create button no longer builds the card again
		msg(sim, "create button \"Hp\"");
		msg(sim, "set the script of button \"Hp\" to \"on spawned\" & return & \"global gPart\" & return & \"put the short name of me into gPart\" & return & \"end spawned\"");
		msg(sim, "spawn button \"Hp2\" from button \"Hp\" at 200,300");
		check(fn(sim, "it").startsWith("card button id ") && fn(sim, "the loc of button \"Hp2\"").equals("200,300"), "a spawned button at its place: " + fn(sim, "it"));
		check(fn(sim, "gPart").equals("Hp2"), "spawned sent to the copy");
		msg(sim, "create shape \"Dot\"");
		msg(sim, "spawn shape from shape \"Dot\" at 50,50");
		check(fn(sim, "the number of shapes").equals("2"), "a spawned shape");
		stack.curCard.changed = true;
		save(stack);
		check(!xml(folder).contains("Hp2"), "a spawned button is not saved");
		msg(sim, "delete spawned");
		check(fn(sim, "there is a button \"Hp2\"").equals("false") && fn(sim, "there is a button \"Hp\"").equals("true"), "delete spawned takes the copies");
		msg(sim, "spawn button \"Hp3\" from button \"Hp\"");
		CorePlayerTest.msg(sim, "go first card");
		run(sim, 100_000_000L);
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "there is a button \"Hp3\"").equals("false"), "a spawned button goes with the card");
		msg(sim, "delete button \"Hp\"");

		// spawn button|field|shape without from: new ones, not saved, changing them leaves the card saved (§4.4)
		save(stack);
		int partsBefore = Integer.parseInt(fn(sim, "the number of card parts"));
		msg(sim, "spawn shape \"Box\" at 40,60");
		check(!stack.curCard.changed, "spawning leaves the card saved");
		check(fn(sim, "it").startsWith("card shape id ") && fn(sim, "the loc of shape \"Box\"").equals("40,60"), "a new spawned shape: " + fn(sim, "it"));
		msg(sim, "spawn field \"Label\"");
		check(fn(sim, "it").startsWith("card field id ") && fn(sim, "the lockText of field \"Label\"").equals("false"), "a new spawned field as create makes it: " + fn(sim, "it"));
		msg(sim, "spawn button \"Go\" at 100,100");
		check(fn(sim, "the loc of button \"Go\"").equals("100,100"), "a new spawned button: " + fn(sim, "the loc of button \"Go\""));
		msg(sim, "set the kind of shape \"Box\" to \"polygon\"");
		msg(sim, "set the points of shape \"Box\" to \"0,0\" & return & \"20,0\" & return & \"10,20\"");
		check(!stack.curCard.changed, "unchanged after: set the points");
		msg(sim, "set the fill of shape \"Box\" to \"255,0,0\"");
		check(!stack.curCard.changed, "unchanged after: set the fill of shape Box");
		msg(sim, "put \"Score 10\" into field \"Label\"");
		check(!stack.curCard.changed, "unchanged after: put Score 10 into field ");
		check(!stack.curCard.changed, "changing spawned parts leaves the card saved");
		check(fn(sim, "the kind of shape \"Box\"").equals("polygon") && fn(sim, "the rect of shape \"Box\"").equals("0,0,20,20"), "the shape became a polygon: " + fn(sim, "the rect of shape \"Box\""));
		stack.curCard.changed = true;
		save(stack);
		check(!xml(folder).contains("\"Box\"") && !xml(folder).contains("Score 10") && !xml(folder).contains("\"Go\""), "new spawned parts are not saved");
		CorePlayerTest.msg(sim, "go first card");
		run(sim, 100_000_000L);
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "there is a shape \"Box\"").equals("false") && fn(sim, "there is a field \"Label\"").equals("false") && fn(sim, "there is a button \"Go\"").equals("false"), "and go with the card");
		check(Integer.parseInt(fn(sim, "the number of card parts")) == partsBefore, "no parts left behind");

		// kept sprites from a template; deleting the template
		msg(sim, "create sprite \"Kept\" from template2D \"Enemy\"");
		check(fn(sim, "the template of sprite \"Kept\"").equals("Enemy") && fn(sim, "the spawned of sprite \"Kept\"").equals("false"), "create sprite from template2D");
		check(fails(sim, "delete template2D \"Enemy\""), "a template a kept sprite uses is not deleted");
		check(fn(sim, "the number of lines of spritesOf(\"enemy\")").equals("2"), "both kept");
		stack.curCard.changed = true;
		save(stack);
		check(xml(folder).contains("<spawnLimit>50</spawnLimit>"), "the spawnLimit saved");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "the template of sprite \"Kept\"").equals("Enemy") && fn(again, "the script of template2D \"Enemy\"").contains("stepFrame"), "read back");
		check(fn(again, "the hitGroups of this card").equals("bullet:enemy"), "hitGroups read back");
		msg(again, "delete sprite \"Kept\"");
		msg(again, "delete sprite \"Enemy\"");
		msg(again, "spawn sprite from template2D \"Enemy\"");
		msg(again, "delete template2D \"Enemy\"");
		check(fn(again, "there is a template2D \"Enemy\"").equals("false"), "deleted when only spawned ones use it");

		// a stack closed with spawned parts on its card (Box2D Stress Lab closed, then 3D Mix Bug Hunt opened): the card has no
		// lists left (OCardBase.clean), and the game loop's next look forgets them without an error (it ended the script thread)
		msg(again, "spawn shape \"Spark\" at 30,30");
		msg(again, "spawn button \"Tap\" at 60,60");
		check(SpriteLayer.spawnedCount() > 0, "spawned before the close");
		HZ.stack().curCard.clean();
		SpriteLayer.follow(null);
		check(SpriteLayer.spawnedCount() == 0, "the closed card's spawned things are forgotten");
		System.out.println("SpawnTest ok");
	}
}
