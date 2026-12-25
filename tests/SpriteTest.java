import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Sprites (SPRITE-GAMELOOP-SPEC-ja.md §3, stage 2) in the player's loop (PlayerSim), on a stack of level hz1: create sprite
 * from an icon and filled; the properties (loc, size, rect, rotation, scale, flips, depth, group, hitBox, custom ones); drawn
 * in the card window (a filled sprite's pixels, turned, behind a button over the layer, moved by the layer's scroll); a click
 * goes to the sprite (mouseUp, the clickSprite) and, at spriteLayer 0, a button over it takes it first; stepFrame to a sprite's
 * own script; velocity and an animation resource moved by the game loop, frame and animationRate; spritesAt, spritesIn,
 * spritesOf, nearestSprite, spriteHits, spritesTouch; the number of (card, bkgnd) sprites; a background's sprite through the
 * card in the message path; duplicate, delete, delete me; saved (sprites element, needs sprites, pauseWhenInactive) and read
 * back; in a HyperCard stack (hc2) sprite is still a variable.
 */
public class SpriteTest {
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
	/** duplicate sprite and create template2D take everything a sprite is saved with: a property added later and left out of
	 *  OSprite.copy (as tileCollide was) is told here */
	private static void copies(PlayerSim sim, OStack stack) throws Exception {
		int templates = stack.behaviors.size();
		msg(sim, "create sprite \"All\" from animation \"Blink\"");
		OSprite all = SpriteLayer.find(stack.curCard, "All", false);
		String[][] set = {{"loc", "40.5,50.25"}, {"width", "30"}, {"height", "20"}, {"rotation", "15"}, {"scale", "1.5,0.5"}, {"flipH", "true"}, {"flipV", "true"},
			{"opacity", "60"}, {"blendingMode", "multiply"}, {"visible", "false"}, {"depth", "7"}, {"icon", "Ship"}, {"frame", "2"}, {"animationRate", "12"},
			{"looping", "false"}, {"fill", "10,20,30"}, {"region", "1,2,9,10"}, {"tint", "200,100,50"}, {"keyColor", "1,2,3"}, {"keyTolerance", "4"}, {"keyFeather", "5"},
			{"velocity", "3,-4"}, {"group", "a,b"}, {"hitBox", "-5,-6,7,8"}, {"hitTest", "pixels"}, {"hitShape", "circle"}, {"pickable", "false"}, {"smooth", "true"},
			{"offscreen", "delete"}, {"offscreenMargin", "12"}, {"tileCollide", "solid"}, {"walkSpeed", "55"}, {"walkWays", "8"}, {"obstacle", "true"},
			{"walkAnimation", "walk-*"}, {"idleAnimation", "idle-*"}};
		for (String[] p : set) msg(sim, "set the " + p[0] + " of sprite \"All\" to \"" + p[1] + "\"");
		msg(sim, "set the uHp of sprite \"All\" to 3");
		msg(sim, "create template2D \"AllOf\" from sprite \"All\"");
		String saved = xml(all), proto = stack.behaviors.get(stack.behaviors.size() - 1).prototype2d;
		for (String a : OSprite.KNOWN_ATTRIBUTES) {
			check(saved.contains(" " + a + "=\""), "this test sets the " + a + " of its sprite (a new property: set it here): " + saved);
			check(a.equals("template") || proto.contains(" " + a + "=\""), "the template has its " + a + ": " + proto);
		}
		msg(sim, "duplicate sprite \"All\"");
		OSprite two = stack.curCard.sprites.get(stack.curCard.sprites.size() - 1);
		String original = saved.replaceFirst(" loc=\"[^\"]*\"", ""), copy = xml(two).replaceFirst(" loc=\"[^\"]*\"", "").replace(" id=\"" + two.id + "\"", " id=\"" + all.id + "\""); // (they move meanwhile)
		check(two != all && copy.equals(original), "the copy is saved as the original:\n" + copy + "\n" + original);
		msg(sim, "create sprite \"Made\" from template2D \"AllOf\"");
		check(fn(sim, "the tileCollide of sprite \"Made\"").equals("solid") && fn(sim, "the obstacle of sprite \"Made\"").equals("true") && fn(sim, "the uHp of sprite \"Made\"").equals("3"), "one made from the template");
		msg(sim, "delete " + "sprite id " + two.id);
		msg(sim, "delete sprite \"All\"");
		msg(sim, "delete sprite \"Made\"");
		msg(sim, "delete template2D \"AllOf\"");
		check(stack.behaviors.size() == templates, "the template gone");
	}
	private static String xml(OSprite s) throws Exception {
		java.io.StringWriter out = new java.io.StringWriter();
		XmlOut w = Platform.get().xmlOut(out);
		s.writeXML(w);
		w.flush();
		return out.toString();
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	private static int rgb(PlayerSim sim, int x, int y) { sim.turns(3); return sim.image.getRGB(x, y) & 0xFFFFFF; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-sprites");
		Path folder = dir.resolve("Sprites.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		check(stack.compat() == StackCompat.HZ1, "the probe stack is hz1: " + stack.compat());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");

		// made and set
		msg(sim, "create sprite \"Ship\" from icon 30001");
		check(fn(sim, "it").equals("sprite id 1"), "it: " + fn(sim, "it"));
		check(fn(sim, "the width of sprite \"Ship\" & \",\" & the height of sprite \"Ship\"").equals("32,32"), "the icon's size");
		check(fn(sim, "the loc of sprite \"Ship\"").equals((stack.width / 2) + "," + (stack.height / 2)), "made in the middle");
		msg(sim, "set the loc of sprite \"Ship\" to 100.5,80");
		check(fn(sim, "the loc of sprite 1").equals("100.5,80"), "fractions kept: " + fn(sim, "the loc of sprite 1"));
		check(fn(sim, "the rect of sprite id 1").equals("84.5,64,116.5,96"), "rect: " + fn(sim, "the rect of sprite id 1"));
		check(fn(sim, "the long id of sprite \"Ship\"").startsWith("card sprite id 1 of card id " + card.replace("card id ", "")), "long id: " + fn(sim, "the long id of sprite \"Ship\""));
		msg(sim, "set the uHp of sprite \"Ship\" to 3");
		check(fn(sim, "the uHp of sprite \"Ship\"").equals("3"), "a custom property");

		msg(sim, "create sprite \"Box\"");
		msg(sim, "set the fill of sprite \"Box\" to 255,0,0");
		msg(sim, "set the width of sprite \"Box\" to 20");
		msg(sim, "set the height of sprite \"Box\" to 10");
		msg(sim, "set the loc of sprite \"Box\" to 200,200");
		check(rgb(sim, 200, 200) == 0xFF0000 && rgb(sim, 208, 200) == 0xFF0000, "drawn filled at its place");
		check(rgb(sim, 200, 208) != 0xFF0000, "not under its height");
		msg(sim, "set the rotation of sprite \"Box\" to 90");
		check(rgb(sim, 200, 208) == 0xFF0000 && rgb(sim, 208, 200) != 0xFF0000, "turned a quarter");
		msg(sim, "set the rotation of sprite \"Box\" to 0");
		msg(sim, "set the spriteScroll of this card to 50,0");
		check(rgb(sim, 150, 200) == 0xFF0000 && rgb(sim, 200, 200) != 0xFF0000, "the layer's scroll moves it on the screen");
		msg(sim, "set the spriteScroll of this card to 0,0");

		// clicks
		HZ.stack().curCard.setScript("on mouseUp\n  global gWhat\n  put \"card\" into gWhat\nend mouseUp");
		msg(sim, "set the script of sprite \"Box\" to \"on mouseUp\" & return & \"global gWhat\" & return & \"put the short name of me into gWhat\" & return & \"end mouseUp\"");
		sim.click(200, 200);
		check(fn(sim, "gWhat").equals("Box"), "a click goes to the sprite: " + fn(sim, "gWhat"));
		check(fn(sim, "the clickSprite").startsWith("card sprite id 2"), "the clickSprite: " + fn(sim, "the clickSprite"));
		sim.click(300, 300);
		check(fn(sim, "gWhat").equals("card"), "elsewhere the card");
		msg(sim, "create button \"Over\"");
		msg(sim, "set the rect of button \"Over\" to 190,190,230,230");
		msg(sim, "set the script of button \"Over\" to \"on mouseUp\" & return & \"global gWhat\" & return & \"put the short name of me into gWhat\" & return & \"end mouseUp\"");
		sim.click(200, 200);
		check(fn(sim, "gWhat").equals("Over"), "a button over the layer takes the click: " + fn(sim, "gWhat"));
		msg(sim, "set the spriteLayer of this card to 1");
		sim.click(200, 200);
		check(fn(sim, "gWhat").equals("Box"), "the layer over the button: " + fn(sim, "gWhat"));
		check(rgb(sim, 200, 200) == 0xFF0000, "and drawn over it");
		msg(sim, "delete button \"Over\"");
		msg(sim, "set the spriteLayer of this card to 0");

		// the pointer: mouseEnter, mouseWithin, mouseLeave
		SpriteLayer.find(stack.curCard, "Box", false).setScript("on mouseEnter\n  global gPtr\n  put \"enter\" after gPtr\nend mouseEnter\n"
			+ "on mouseWithin\n  global gWithin\n  add 1 to gWithin\nend mouseWithin\non mouseLeave\n  global gPtr\n  put \" leave\" after gPtr\nend mouseLeave");
		sim.mouseX = 300; sim.mouseY = 300; // (off it first: the clicks left the pointer on it)
		run(sim, 200_000_000L);
		msg(sim, "put empty into gPtr");
		msg(sim, "put 0 into gWithin");
		sim.mouseX = 200; sim.mouseY = 200;
		run(sim, 300_000_000L);
		check(fn(sim, "gPtr").equals("enter") && Integer.parseInt(fn(sim, "gWithin")) > 0, "mouseEnter and mouseWithin: " + fn(sim, "gPtr") + " " + fn(sim, "gWithin"));
		sim.mouseX = 300; sim.mouseY = 300;
		run(sim, 200_000_000L);
		check(fn(sim, "gPtr").equals("enter leave"), "mouseLeave: " + fn(sim, "gPtr"));

		// the game loop: a sprite's stepFrame, velocity
		msg(sim, "set the script of sprite \"Ship\" to \"on stepFrame dt\" & return & \"global gShip\" & return & \"add 1 to gShip\" & return & \"end stepFrame\"");
		msg(sim, "put 0 into gShip");
		run(sim, 500_000_000L);
		check(Integer.parseInt(fn(sim, "gShip")) > 20, "stepFrame to the sprite: " + fn(sim, "gShip"));
		msg(sim, "set the velocity of sprite \"Box\" to 60,0");
		long t0 = sim.nanoTime();
		run(sim, 1_000_000_000L);
		double moved = Double.parseDouble(fn(sim, "item 1 of the loc of sprite \"Box\"")) - 200, secs = (sim.nanoTime() - t0) / 1e9;
		check(Math.abs(moved - 60 * secs) < 8, "velocity: " + moved + " in " + secs + " s");
		msg(sim, "set the velocity of sprite \"Box\" to 0,0");
		msg(sim, "set the loc of sprite \"Box\" to 200,200");
		// an item of a sprite's own property in the list (2D Game Frameworks' stomp: "velocity requires a number")
		msg(sim, "set the velocity of sprite \"Box\" to 35,12");
		msg(sim, "set the velocity of sprite \"Box\" to item 1 of the velocity of sprite \"Box\", -420");
		check(fn(sim, "the velocity of sprite \"Box\"").equals("35,-420"), "velocity from an item of itself: " + fn(sim, "the velocity of sprite \"Box\""));
		msg(sim, "set the velocity of sprite \"Box\" to 0,0");
		msg(sim, "set the loc of sprite \"Box\" to 200,200");
		msg(sim, "set the scale of sprite \"Box\" to item 2 of the loc of sprite \"Box\" / 100, 1");
		check(fn(sim, "the scale of sprite \"Box\"").equals("2,1"), "scale from an item of a sprite's loc: " + fn(sim, "the scale of sprite \"Box\""));
		msg(sim, "set the scale of sprite \"Box\" to 1");

		// an animation resource (three frames of 100 ms)
		java.util.List<int[]> frames = new java.util.ArrayList<>();
		for (int c : new int[]{0xFFFF0000, 0xFF00FF00, 0xFF0000FF}) { int[] f = new int[64]; java.util.Arrays.fill(f, c); frames.add(f); }
		MediaImport.addAnimation(stack.rsrc, "Blink", GifImport.fromFrames(frames, 8, 8, java.util.List.of(100, 100, 100), 0), 4000);
		SpriteLayer.forget(stack);
		msg(sim, "create sprite \"Light\" from animation \"Blink\"");
		msg(sim, "set the loc of sprite \"Light\" to 40,300");
		check(fn(sim, "the width of sprite \"Light\"").equals("8"), "the animation's size");
		java.util.Set<String> seen = new java.util.HashSet<>();
		for (int i = 0; i < 12; i++) { run(sim, 50_000_000L); seen.add(fn(sim, "the frame of sprite \"Light\"")); }
		check(seen.containsAll(java.util.Set.of("1", "2", "3")), "the animation plays: " + seen);
		msg(sim, "set the frame of sprite \"Light\" to 2");
		run(sim, 400_000_000L);
		check(fn(sim, "the frame of sprite \"Light\"").equals("2") && rgb(sim, 40, 300) == 0x00FF00, "a frame set stays: " + Integer.toHexString(rgb(sim, 40, 300)));

		// finding them
		msg(sim, "set the group of sprite \"Box\" to \"enemy, red\"");
		msg(sim, "set the group of sprite \"Ship\" to \"player\"");
		check(fn(sim, "the group of sprite \"Box\"").equals("enemy,red"), "groups");
		check(fn(sim, "spritesAt(200, 200)").startsWith("card sprite id 2"), "spritesAt: " + fn(sim, "spritesAt(200, 200)"));
		check(fn(sim, "spritesAt(200, 200, \"player\")").isEmpty(), "spritesAt of a group");
		check(fn(sim, "the number of lines of spritesIn(0, 0, 250, 250)").equals("2"), "spritesIn: " + fn(sim, "spritesIn(0, 0, 250, 250)"));
		check(fn(sim, "spritesOf(\"red\")").startsWith("card sprite id 2"), "spritesOf");
		check(fn(sim, "nearestSprite(110, 90, \"player\")").startsWith("card sprite id 1"), "nearestSprite");
		check(fn(sim, "nearestSprite(400, 300, \"player\", 10)").isEmpty(), "nearestSprite not further than most");
		check(fn(sim, "spriteHits(the long id of sprite \"Box\")").isEmpty(), "no hits apart");
		msg(sim, "set the loc of sprite \"Ship\" to 215,200");
		check(fn(sim, "spriteHits(the long id of sprite \"Box\")").startsWith("card sprite id 1"), "spriteHits: " + fn(sim, "spriteHits(the long id of sprite \"Box\")"));
		check(fn(sim, "spritesTouch(\"sprite id 1\", \"sprite id 2\")").equals("true"), "spritesTouch");
		msg(sim, "set the hitBox of sprite \"Ship\" to -2,-2,2,2");
		check(fn(sim, "spritesTouch(\"sprite id 1\", \"sprite id 2\")").equals("false"), "a small hit box");
		// round hit shapes: two circles whose boxes overlap at a corner do not touch
		msg(sim, "create sprite \"C1\"");
		msg(sim, "set the rect of sprite \"C1\" to 0,300,20,320");
		msg(sim, "create sprite \"C2\"");
		msg(sim, "set the rect of sprite \"C2\" to 17,317,37,337");
		check(fn(sim, "spritesTouch(\"sprite \" & quote & \"C1\" & quote, \"sprite \" & quote & \"C2\" & quote)").equals("true"), "boxes: the corners touch");
		msg(sim, "set the hitShape of sprite \"C1\" to circle");
		msg(sim, "set the hitShape of sprite \"C2\" to circle");
		check(fn(sim, "spritesTouch(\"sprite \" & quote & \"C1\" & quote, \"sprite \" & quote & \"C2\" & quote)").equals("false"), "circles: they do not");
		check(fn(sim, "the hitShape of sprite \"C1\"").equals("circle"), "hitShape");
		msg(sim, "delete sprite \"C1\"");
		msg(sim, "delete sprite \"C2\"");
		msg(sim, "set the depth of sprite \"Ship\" to -1");
		check(fn(sim, "spritesAt(205, 200)").startsWith("card sprite id 2"), "depth: the box in front");

		// the background's, the numbers, duplicate, delete
		msg(sim, "create bkgnd sprite \"Cloud\"");
		msg(sim, "set the script of bkgnd sprite \"Cloud\" to \"on hello\" & return & \"pass hello\" & return & \"end hello\"");
		HZ.stack().curCard.setScript("on hello\n  global gHello\n  put \"card\" into gHello\nend hello");
		msg(sim, "put empty into gHello");
		msg(sim, "send \"hello\" to bkgnd sprite \"Cloud\"");
		check(fn(sim, "gHello").equals("card"), "a background's sprite: through the card");
		check(fn(sim, "the number of sprites").equals("4") && fn(sim, "the number of card sprites").equals("3") && fn(sim, "the number of bkgnd sprites").equals("1"),
			"the number of sprites: " + fn(sim, "the number of sprites"));
		msg(sim, "duplicate sprite \"Ship\"");
		String dup = fn(sim, "it");
		check(dup.startsWith("sprite id ") && fn(sim, "the uHp of " + dup).equals("3"), "duplicate: " + dup);
		msg(sim, "delete " + dup);
		check(fn(sim, "there is a " + dup).equals("false"), "deleted");
		copies(sim, stack);
		msg(sim, "set the script of bkgnd sprite \"Cloud\" to \"on goAway\" & return & \"delete me\" & return & \"end goAway\"");
		msg(sim, "send \"goAway\" to bkgnd sprite \"Cloud\"");
		check(fn(sim, "the number of bkgnd sprites").equals("0"), "delete me");

		// the 2D camera (§11): the layer's zoom, a sprite it follows, the bounds it keeps to
		OSprite cam = SpriteLayer.create(stack.curCard, "Cam");
		cam.x = 100; cam.y = 100; cam.w = 10; cam.h = 10; cam.fill = 0xFF00FFFF; cam.changed();
		msg(sim, "set the spriteZoom of this card to 2");
		check(rgb(sim, 200, 200) == 0x00FFFF && rgb(sim, 100, 100) != 0x00FFFF, "zoom 2: drawn twice as far: " + Integer.toHexString(rgb(sim, 200, 200)));
		check(fn(sim, "spritesAt(200, 200)").startsWith("card sprite id " + cam.id), "and hit there");
		msg(sim, "set the spriteFollow of this card to \"Cam\"");
		msg(sim, "set the velocity of sprite \"Cam\" to 100,0");
		run(sim, 500_000_000L);
		String[] both = fn(sim, "item 1 of the loc of sprite \"Cam\" & \",\" & item 1 of the spriteScroll of this card").split(","); // (read together)
		double cx = Double.parseDouble(both[0]), scroll = Double.parseDouble(both[1]);
		check(Math.abs(scroll - (cx - stack.width / 4.0)) < 4, "the view follows it: scroll " + scroll + " for " + cx);
		check(rgb(sim, stack.width / 2 + 2, stack.height / 2 + 2) == 0x00FFFF, "it is in the middle of the card");
		msg(sim, "set the spriteBounds of this card to 0,0,300,300");
		run(sim, 300_000_000L);
		check(Double.parseDouble(fn(sim, "item 1 of the spriteScroll of this card")) <= 300 - stack.width / 2.0 + 0.01, "the view stays in the bounds: " + fn(sim, "the spriteScroll of this card"));
		msg(sim, "set the spriteFollow of this card to empty");
		msg(sim, "set the spriteBounds of this card to empty");
		msg(sim, "set the spriteZoom of this card to 1");
		msg(sim, "set the spriteScroll of this card to 0,0");
		SpriteLayer.delete(cam);

		// a card timeline moves a sprite (its pose, as a part's)
		OSprite mover = SpriteLayer.create(stack.curCard, "Mover");
		mover.x = 60; mover.y = 120; mover.w = 16; mover.h = 16; mover.fill = 0xFF0000FF; mover.changed();
		var position = new Timeline.Track(Timeline.Target.of(mover), Timeline.Property.POSITION,
			java.util.List.of(new Timeline.Key(0, 60, 120, Timeline.Curve.LINEAR), new Timeline.Key(300, 300, 120, Timeline.Curve.LINEAR)));
		stack.curCard.shows = java.util.List.of(new Show.Def("Move", false, Show.Start.MANUAL, null, false, -1, null, java.util.List.of(),
			java.util.List.of(new Show.Motion(0, position)), java.util.List.of(), java.util.List.of()));
		check(rgb(sim, 60, 120) == 0x0000FF, "before the timeline: where it is");
		try (MovieScene preview = MovieScene.capture(stack.curCard, stack.curCard.shows.get(0))) {
			MovieScene.Hit hit = preview.partAt(62, 121);
			check(hit != null && hit.target().type().equals("sprite") && hit.target().id() == mover.id && hit.x() == 60, "the editor's preview picks the sprite: " + hit);
		}
		msg(sim, "animation play \"Move\" of this card");
		run(sim, 600_000_000L);
		check(rgb(sim, 300, 120) == 0x0000FF && rgb(sim, 60, 120) != 0x0000FF, "the timeline moved it: " + Integer.toHexString(rgb(sim, 300, 120)));
		check(fn(sim, "spritesAt(300, 120)").startsWith("card sprite id " + mover.id) && !fn(sim, "spritesAt(60, 120)").contains("id " + mover.id + " "), "its hits follow the timeline: " + fn(sim, "spritesAt(300, 120)"));
		msg(sim, "animation stop \"Move\" of this card");
		SpriteLayer.delete(mover);
		stack.curCard.shows = java.util.List.of();

		// a part of the picture (region) and a colour over it (tint): GODOT-NODES-SPEC-ja.md §9.6
		msg(sim, "create sprite \"Sheet\" from icon 30001");
		msg(sim, "set the loc of sprite \"Sheet\" to 400,300");
		msg(sim, "set the region of sprite \"Sheet\" to 8,4,24,12");
		check(fn(sim, "the width of sprite \"Sheet\" & \",\" & the height of sprite \"Sheet\"").equals("16,8") && fn(sim, "the region of sprite \"Sheet\"").equals("8,4,24,12"),
			"the region's size: " + fn(sim, "the rect of sprite \"Sheet\""));
		msg(sim, "set the region of sprite \"Sheet\" to empty");
		check(fn(sim, "the width of sprite \"Sheet\"").equals("32"), "all of the picture again");
		msg(sim, "set the tint of sprite \"Sheet\" to 255,0,0");
		check(fn(sim, "the tint of sprite \"Sheet\"").equals("255,0,0"), "the tint read back");
		{
			OSprite sheet = SpriteLayer.find(stack.curCard, "Sheet", false);
			HzImage tinted = SpriteLayer.picture(sheet);
			check(tinted != null && tinted.width == 32, "the tinted icon shown");
			// (the part and the colour, on a picture with colours: the icon is black and clear)
			HzImage src = new HzImage(4, 2, new int[]{0xFFFFFFFF, 0xFF808080, 0x00FFFFFF, 0xFF000000, 0xFF00FF00, 0xFFFF0000, 0xFFFFFFFF, 0xFFFFFFFF});
			HzImage looked = SpriteLayer.look(src, new double[]{1, 0, 3, 2}, 0xFFFF0000, null, 0, 0);
			check(looked.width == 2 && looked.height == 2 && java.util.Arrays.equals(looked.argb, new int[]{0xFF800000, 0x00FF0000, 0xFFFF0000, 0xFFFF0000}),
				"a part multiplied by red: " + java.util.Arrays.toString(looked.argb));
			check(SpriteLayer.look(src, new double[]{1, 0, 3, 2}, 0xFFFF0000, null, 0, 0) == looked && SpriteLayer.look(src, null, 0xFF00FF00, null, 0, 0).argb[0] == 0xFF00FF00, "kept, and all of it");
			msg(sim, "set the region of sprite \"Sheet\" to 8,4,24,12");
			HzImage part = SpriteLayer.picture(sheet);
			check(part.width == 16 && part.height == 8 && part != tinted, "a part tinted: " + part.width + "x" + part.height);
			msg(sim, "set the region of sprite \"Sheet\" to empty");
		}
		msg(sim, "set the tint of sprite \"Sheet\" to white");
		check(fn(sim, "the tint of sprite \"Sheet\"").isEmpty(), "white: no tint");

		// colours taken out of the picture (keyColor, keyTolerance, keyFeather): GODOT-NODES-SPEC-ja.md §11
		check(fn(sim, "the keyColor of sprite \"Sheet\"").isEmpty() && fn(sim, "the keyTolerance of sprite \"Sheet\"").equals("0"), "no key colours at first");
		msg(sim, "set the keyColor of sprite \"Sheet\" to \"255,0,255\" & return & \"white\"");
		msg(sim, "set the keyTolerance of sprite \"Sheet\" to 300");
		msg(sim, "set the keyFeather of sprite \"Sheet\" to 12.4");
		check(fn(sim, "the keyColor of sprite \"Sheet\"").equals("255,0,255\n255,255,255") && fn(sim, "the keyTolerance of sprite \"Sheet\"").equals("255")
			&& fn(sim, "the keyFeather of sprite \"Sheet\"").equals("12"), "the key colours read back, a colour a line: " + fn(sim, "the keyColor of sprite \"Sheet\""));
		{
			int before = sim.posts.size();
			CorePlayerTest.msg(sim, "set the keyColor of sprite \"Sheet\" to \"0,0,0;1,1,1;2,2,2;3,3,3;4,4,4;5,5,5;6,6,6;7,7,7;8,8,8\"");
			String said = sim.posts.subList(before, sim.posts.size()).toString();
			check(said.contains("keyColor takes 1 to 8 colours"), "nine colours refused: " + said);
		}
		{
			OSprite sheet = SpriteLayer.find(stack.curCard, "Sheet", false);
			check(sheet.keyColors != null && sheet.keyColors.length == 2, "still two key colours: " + java.util.Arrays.toString(sheet.keyColors));
			check(SpriteLayer.picture(sheet).argb.length == 32 * 32, "the keyed icon shown");
			// (a magenta background with noise: exact, near (within the feather) and far from the key, and a dark pixel)
			HzImage bg = new HzImage(5, 1, new int[]{0xFFFF00FF, 0xFFF008F0, 0xFFE020E0, 0xFF102030, 0x40FF00FF});
			HzImage keyed = SpriteLayer.look(bg, null, 0, new int[]{0xFF00FF}, 10, 20);
			check(keyed.argb[0] == 0x00FF00FF && keyed.argb[1] == (39 << 24 | 0xF008F0) && keyed.argb[2] == 0xFFE020E0 && keyed.argb[3] == 0xFF102030 && keyed.argb[4] == 0x00FF00FF,
				"the key colour gone, the one near it half, the others kept: " + java.util.Arrays.toString(keyed.argb));
			HzImage keyedPart = SpriteLayer.look(bg, new double[]{1, 0, 4, 1}, 0xFF808080, new int[]{0xFF00FF, 0x102030}, 10, 0);
			check(keyedPart.width == 3 && keyedPart.argb[0] == 0xFF780478 && keyedPart.argb[1] == 0xFF701070 && keyedPart.argb[2] == 0x00081018,
				"a part keyed with two colours (no feather), then tinted: " + java.util.Arrays.toString(keyedPart.argb));
			OSprite twin = sheet.copy(77);
			check(java.util.Arrays.equals(twin.keyColors, sheet.keyColors) && twin.keyColors != sheet.keyColors && twin.keyTolerance == 255 && twin.keyFeather == 12, "copied with its key");
		}
		msg(sim, "set the keyColor of sprite \"Sheet\" to none");
		check(fn(sim, "the keyColor of sprite \"Sheet\"").isEmpty(), "none: no key colours");
		msg(sim, "delete sprite \"Sheet\"");

		// saved and read back
		msg(sim, "set the pauseWhenInactive of this stack to false");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(xml.contains("<needs>sprites</needs>"), "needs sprites");
		check(xml.contains("<pauseWhenInactive>false</pauseWhenInactive>"), "pauseWhenInactive saved");
		check(xml.contains("<sprite id=\"1\" name=\"Ship\"") && xml.contains("icon=\"30001\"") && xml.contains("group=\"enemy,red\"") && xml.contains("animation=\"Blink\""), "sprites saved");
		check(xml.contains("hitBox=\"-2,-2,2,2\"") && xml.contains("depth=\"-1\"") && xml.contains("uhp"), "their properties saved");
		// the git text form gives back the same XML (StackText checks its own split too)
		byte[] xmlBytes = xml.getBytes(StandardCharsets.UTF_8);
		java.util.LinkedHashMap<String, byte[]> textFiles = StackText.split(xmlBytes);
		check(StackText.canonical(StackText.assemble(textFiles::get)).equals(StackText.canonical(xmlBytes)), "the text form round trip");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "the loc of sprite \"Ship\"").equals("215,200") && fn(again, "the frame of sprite \"Light\"").equals("2"), "read back: " + fn(again, "the loc of sprite \"Ship\""));
		check(fn(again, "the number of card sprites").equals("3") && fn(again, "the pauseWhenInactive of this stack").equals("false"), "all read back");
		check(fn(again, "the script of sprite \"Ship\"").contains("add 1 to gShip"), "its script");
		check(StackFormat.KNOWN_NEEDS.contains("sprites") && HZ.stack().tooNew == null, "a stack that needs sprites is writable here");

		// a HyperCard stack: sprite is a plain word
		Path hc = dir.resolve("Hc.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), hc);
		String hx = new String(Files.readAllBytes(hc.resolve("_stack.xml")), StandardCharsets.UTF_8);
		Files.writeString(hc.resolve("_stack.xml"), hx.replace("<format>11</format>", "<format>11</format><compat>hc2</compat>"));
		PlayerSim hsim = PlayerSim.open(hc.toString());
		check(HZ.stack().compat() == StackCompat.HC2, "hc2");
		msg(hsim, "put 5 into sprite");
		check(fn(hsim, "sprite + 1").equals("6"), "sprite is a variable in a HyperCard stack: " + fn(hsim, "sprite + 1"));
		msg(hsim, "put \"card sprite id 1\" into v");
		msg(hsim, "delete v");
		check(fn(hsim, "\"[\" & v & \"]\"").equals("[]"), "delete v empties v in a HyperCard stack (no sprite to delete): " + fn(hsim, "v"));
		System.out.println("SpriteTest ok");
	}
}
