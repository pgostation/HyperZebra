import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Sprites that walk by themselves (PATHFINDING-2D-SPEC-ja.md, stage 1) in the player's loop (PlayerSim): walk2D to a point, a
 * cell, a sprite (within, at speed), the time it takes (the way's length by the walkSpeed), no wall touched on the way with
 * tileCollide on, walkEnd2D once and walkStep2D at each cell, as near as it gets when it cannot get there; following one that
 * moves, is deleted; a door that shuts and opens, a tile that changes, walkCost, an obstacle; what ends a walk (set, velocity,
 * tween, stop walk2D, another walk2D, delete) and what it waits for (pause game, another card); a wait and a loop that asks;
 * a card without tiles (walkCell); walkPath2D, walkPoint2D, cellPath, cellReach; saved and opened again; the errors; 200 that
 * follow one in the time of a frame.
 */
public class Walk2DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static boolean near(double a, double b, double by) { return Math.abs(a - b) <= by; }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	/** when the last line was sent (a line takes the clock on by itself) */
	private static long sent;
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		sent = sim.nanoTime();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
	private static void run(PlayerSim sim, long millis) { long end = sim.nanoTime() + millis * 1_000_000L; while (sim.nanoTime() < end) sim.turns(1); }
	/** runs until it stands (at most so long); the milliseconds since the last line was sent */
	private static double untilStill(PlayerSim sim, OSprite s, long most) {
		long from = sent;
		while (Walk2D.walking(s)) { sim.turns(1); check(sim.nanoTime() - from < most * 1_000_000L, "still walking after " + most + " ms: " + s.x + "," + s.y); }
		return (sim.nanoTime() - from) / 1e6;
	}
	private static String global(String n) { return CorePlayerTest.global(n); }
	private static String global1(PlayerSim sim, String n) { String v = global(n); msg(sim, "put empty into " + n); return v; }
	private static OSprite sprite(String name) { return SpriteLayer.find(HZ.stack().curCard, name, false); }
	private static double length(double[][] way) { double d = 0; for (int q = 1; q < way.length; q++) d += Math.hypot(way[q][0] - way[q - 1][0], way[q][1] - way[q - 1][1]); return d; }
	/** whether a sprite's box touches a wall of the map now */
	private static boolean inWall(String[] map, OSprite s) {
		double[] b = s.hitRect();
		for (int r = (int) Math.floor((b[1] + 0.01) / 16); r <= (int) Math.floor((b[3] - 0.01) / 16); r++)
			for (int c = (int) Math.floor((b[0] + 0.01) / 16); c <= (int) Math.floor((b[2] - 0.01) / 16); c++) if (map[r].charAt(c) == '#' || map[r].charAt(c) == '~') return true;
		return false;
	}
	private static final String[] MAP = {
		"####################",
		"#........#.........#",
		"#........#.........#",
		"#........#.........#",
		"#........#.........#",
		"#........#.........#",
		"#..................#",
		"#........#.........#",
		"#........#.........#",
		"#..................#",
		"#........#.........#",
		"####################"};
	private static void map(PlayerSim sim, String[] m) {
		msg(sim, "put empty into gMap");
		for (String line : m) msg(sim, "put \"" + line + "\" & return after gMap");
		msg(sim, "set the cells of tileLayer2D \"G\" to tileMapFromText(gMap, \"#=1,-=2,m=3,~=4\")");
	}

	public static void main(String[] args) throws Exception {
		if (System.getProperty("walktest.web") != null) { web(System.getProperty("walktest.web")); System.exit(0); }
		authoring();
		everyStep();
		WasmVm.install(); // (Box2D: a kinematic sprite walks too)
		Path dir = Files.createTempDirectory("hz-walk2d");
		Path folder = dir.resolve("Walk.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard cd = stack.curCard;
		String card = fn(sim, "the id of this card");
		cd.setScript("on walkEnd2D there\nglobal gLog\nput \"end:\" & there & \":\" & the short name of the target & \";\" after gLog\nend walkEnd2D\n"
			+ "on walkStep2D c, r\nglobal gSteps\nput c & \",\" & r & \";\" after gSteps\nend walkStep2D\n"
			+ "on tweenDone n, p\nglobal gLog\nput \"tween;\" after gLog\nend tweenDone\n"
			+ "on spriteHitTile kind, c, r\nglobal gHits\nput kind & \";\" after gHits\nend spriteHitTile\n"
			+ "on waitForIt\nglobal gSaw\nwalk2D sprite \"Cat\" to 60,40 at speed 100\nwait until not the walking of sprite \"Cat\"\nput the loc of sprite \"Cat\" into gSaw\nend waitForIt\n"
			+ "on spinForIt\nglobal gSaw\nwalk2D sprite \"Cat\" to 40,40 at speed 100\nput 0 into k\nrepeat while the walking of sprite \"Cat\"\nadd 1 to k\nend repeat\nput the loc of sprite \"Cat\" into gSaw\nend spinForIt\n"
			+ "on tryResult x, y\nglobal gSaw\nwalk2D sprite \"Cat\" to x,y\nput \"[\" & the result & \"]\" into gSaw\nend tryResult");
		CorePlayerTest.msg(sim, "choose browse tool");
		msg(sim, "global gLog, gSteps, gHits, gSaw, gMap");
		for (String g : new String[] {"gLog", "gSteps", "gHits", "gSaw"}) msg(sim, "put empty into " + g);

		BufferedImage pic = new BufferedImage(64, 16, BufferedImage.TYPE_INT_ARGB);
		int[] colours = {0xFF404040, 0xFF00FF00, 0xFF806040, 0xFF0000FF};
		for (int x = 0; x < 64; x++) for (int y = 0; y < 16; y++) pic.setRGB(x, y, colours[x / 16]);
		MediaImport.addIcon(stack.rsrc, "Tiles", pic, 5000);
		SpriteLayer.forget(stack);
		msg(sim, "create tileset2D \"T\" from picture \"Tiles\" with size 16,16");
		msg(sim, "create tileLayer2D \"G\" with tileset2D \"T\" size 20,12");
		msg(sim, "set the solid of tile 1 of tileset2D \"T\" to true");
		msg(sim, "set the platform of tile 2 of tileset2D \"T\" to true");
		msg(sim, "set the walkCost of tile 4 of tileset2D \"T\" to 0");
		map(sim, MAP);
		for (String n : new String[] {"Cat", "Hero", "Door"}) {
			msg(sim, "create sprite \"" + n + "\"");
			msg(sim, "set the width of sprite \"" + n + "\" to 12");
			msg(sim, "set the height of sprite \"" + n + "\" to 12");
			msg(sim, "set the loc of sprite \"" + n + "\" to 24,168");
		}
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");

		words(sim, cd);
		following(sim, cd);
		ground(sim, cd);
		rules(sim, cd, card);
		clips(sim, cd, card);
		functions(sim, cd);
		plainCard(sim, cd, card);
		parts(sim, cd, card);
		hundreds(sim, cd, card);
		saved(sim, stack, folder, card);
		System.out.println("Walk2DTest: OK");
		System.exit(0);
	}

	/** Check Syntax; the export to Godot has the words too (Walk2DExportCheck plays them there) */
	private static void authoring() {
		for (String good : new String[] {"walk2D sprite \"Cat\" to stageLoc(the clickLoc) at speed 120", "walk2D me to cell 3,4 of tileLayer2D \"G\"", "walk2D me to sprite \"Hero\" within 24 at speed 80", "stop walk2D me",
				"put cellPath(m, 1, 1, 3, 3, \"#\", 8) into p", "walk2D w to p"})
			check(lint(good).isEmpty(), good + ": " + lint(good));
		for (String bad : new String[] {"walk2D sprite \"Cat\"", "walk2D me to", "walk2D me to sprite \"Hero\" within", "walk2D me to 1,2 at speed"})
			check(lint(bad).toString().contains("Use walk2D"), bad + ": " + lint(bad));
		for (String yes : new String[] {"walk2D sprite \"Cat\" to 1,2", "stop walk2D me", "put cellPath(m, 1, 1, 3, 3) into p", "set the walkWays of me to 4"}) {
			String said = GodotScriptCompiler.compile("on f\n  " + yes + "\nend f\n", "HZButton", "b.hts").problems.toString();
			check(!said.contains("unsupported") && !said.contains("approximated"), "Godot: " + yes + ": " + said);
		}
	}
	/** walk2D at every step (§9): said once for the line that is run each time, not for one that waits for something */
	private static void everyStep() {
		String w = "walk2D sprite \"Cat\" to sprite \"Hero\"";
		String[][] said = {{"on stepFrame dt", w, "end stepFrame"}, {"on stepframe", "if the uOn of me then", "beep", "end if", "repeat with i = 1 to 3", w, "end repeat", "end stepframe"}};
		for (String[] s : said) check(lint(s).size() == 1 && lint(s).get(0).contains("every step"), String.join("/", s) + ": " + lint(s));
		String[][] quiet = {{"on mouseDown", w, "end mouseDown"}, {"on stepFrame", "if actionPressed(\"a\") then " + w, "end stepFrame"},
			{"on stepFrame", "if the uOn of me then", w, "else", w, "end if", "end stepFrame"}, {"on stepFrame", "if the walking of me then exit stepFrame", w, "end stepFrame"},
			{"on stepFrame", "if the uOn of me", "then", w, "end if", "end stepFrame"}, {"on stepFrame", "beep", "end stepFrame", "on f", w, "end f"}};
		for (String[] s : quiet) check(lint(s).isEmpty(), String.join("/", s) + ": " + lint(s));
	}
	private static List<String> lint(String line) { return lint("on f", line, "end f"); }
	private static List<String> lint(String... lines) {
		List<String> said = new ArrayList<>();
		ScriptLint.check(new ArrayList<>(List.of(lines)), new ScriptLint.Names(), (at, warning, message, args) -> said.add(at + ": " + message));
		return said;
	}

	/** §3.1-§3.3: the forms, the time, the messages */
	private static void words(PlayerSim sim, OCard cd) throws Exception {
		OSprite cat = sprite("Cat");
		check(fn(sim, "the walkSpeed of sprite \"Cat\"").equals("100") && fn(sim, "the walkWays of sprite \"Cat\"").equals("free") && fn(sim, "the walking of sprite \"Cat\"").equals("false")
			&& fn(sim, "the walkDirection of sprite \"Cat\"").equals("down") && fn(sim, "the obstacle of sprite \"Cat\"").equals("false"), "as they are at first");
		msg(sim, "set the tileCollide of sprite \"Cat\" to solid");
		cd.changed = false;
		msg(sim, "walk2D sprite \"Cat\" to 280,40 at speed 200");
		check(fn(sim, "the walkSpeed of sprite \"Cat\"").equals("200") && fn(sim, "the walking of sprite \"Cat\"").equals("true"), "it walks at its speed");
		double[][] way = Walk2D.wayOf(cat);
		check(way.length > 2 && way[way.length - 1][0] == 280 && way[way.length - 1][1] == 40, "round the wall: " + way.length);
		double d = length(way);
		check(d > 270 && d < 330, "a short way: " + d);
		msg(sim, "set the loc of sprite \"Cat\" to 40,40"); // (the questions took time: again, with the clock)
		check(!Walk2D.walking(cat) && global("gLog").isEmpty(), "a set ends it, no walkEnd2D: " + global("gLog"));
		long from = sim.nanoTime();
		boolean marked = false;
		msg(sim, "walk2D sprite \"Cat\" to 280,40");
		cd.changed = false;
		double before = cat.x;
		while (Walk2D.walking(cat)) {
			sim.turns(1);
			check(!inWall(MAP, cat), "in a wall at " + cat.x + "," + cat.y);
			check(Math.hypot(cat.x - before, 0) < 12, "no jump");
			before = cat.x;
			if (Walk2D.walking(cat)) marked |= cd.changed;
			check(sim.nanoTime() - from < 4_000_000_000L, "never there: " + cat.x + "," + cat.y);
		}
		double took = (sim.nanoTime() - from) / 1e6;
		check(near(took, d / 200 * 1000, 60), "the way's length by the speed: " + took + " ms for " + d);
		check(cat.x == 280 && cat.y == 40, "there: " + cat.x + "," + cat.y);
		check(!marked && cd.changed, "the places on the way are no changes to save, the last one is");
		run(sim, 200);
		check(global1(sim, "gLog").equals("end:true:Cat;"), "told once");
		check(global1(sim, "gHits").isEmpty(), "it touched no wall with tileCollide on");
		check(fn(sim, "the walkDirection of sprite \"Cat\"").equals("right"), "it faces the way it went more on the last leg: " + fn(sim, "the walkDirection of sprite \"Cat\""));
		long still = GameLoop.frameCount();
		msg(sim, "set the tileCollide of sprite \"Cat\" to none");
		run(sim, 100);
		still = GameLoop.frameCount();
		run(sim, 200);
		check(GameLoop.frameCount() == still, "then nothing steps");

		// where it is already: told in the next frame, once
		msg(sim, "walk2D sprite \"Cat\" to 280,40");
		run(sim, 100);
		check(global1(sim, "gLog").equals("end:true:Cat;"), "already there");

		// from cell to cell, walkStep2D
		msg(sim, "set the walkWays of sprite \"Cat\" to 4");
		msg(sim, "set the loc of sprite \"Cat\" to 24,104");
		msg(sim, "walk2D sprite \"Cat\" to cell 4,6");
		check(near(untilStill(sim, cat, 2000), 48 / 200.0 * 1000, 60) && cat.x == 72 && cat.y == 104, "to the middle of a cell: " + cat.x + "," + cat.y);
		run(sim, 50);
		check(global1(sim, "gSteps").equals("2,6;3,6;4,6;") && global1(sim, "gLog").equals("end:true:Cat;"), "each cell once");
		msg(sim, "walk2D sprite \"Cat\" to cell 2,3 of tileLayer2D \"G\" at speed 400");
		for (double[] p : Walk2D.wayOf(cat)) check((p[0] - 8) % 16 == 0 && (p[1] - 8) % 16 == 0, "by the middles: " + p[0] + "," + p[1]);
		untilStill(sim, cat, 2000); run(sim, 50);
		{ String s = global1(sim, "gSteps"); check(s.split(";").length == 5 && s.endsWith("2,3;"), "five steps, one turn: " + s); }
		msg(sim, "put 3 into c");
		msg(sim, "walk2D sprite \"Cat\" to cell c + 1, 2 * 2 of card tileLayer2D \"G\"");
		untilStill(sim, cat, 2000);
		check(cat.x == 72 && cat.y == 72, "a cell worked out: " + cat.x + "," + cat.y);
		msg(sim, "set the walkWays of sprite \"Cat\" to 8");
		global1(sim, "gSteps"); global1(sim, "gLog");
		msg(sim, "walk2D sprite \"Cat\" to cell 7,1");
		check(near(length(Walk2D.wayOf(cat)), 3 * Math.hypot(16, 16), 1e-6), "slantwise");
		untilStill(sim, cat, 2000); run(sim, 50);
		check(global1(sim, "gSteps").equals("5,3;6,2;7,1;"), "three steps");
		msg(sim, "set the walkWays of sprite \"Cat\" to free");
		msg(sim, "walk2D sprite \"Cat\" to 40,40"); untilStill(sim, cat, 3000); run(sim, 50);
		check(global1(sim, "gSteps").isEmpty(), "free: no steps");
		global1(sim, "gLog");

		// a click on the board sends it there
		String script = String.join("\n", cd.scriptList);
		cd.setScript(script + "\non mouseUp\nwalk2D sprite \"Cat\" to stageLoc(the clickLoc)\nend mouseUp");
		sim.click(250, 150);
		run(sim, 50);
		check(Walk2D.walking(cat), "a click sets it walking");
		sent = sim.nanoTime();
		for (; Walk2D.walking(cat); sim.turns(1)) check(!inWall(MAP, cat), "in a wall at " + cat.x + "," + cat.y);
		check(cat.x == 250 && cat.y == 150, "to where the click was: " + cat.x + "," + cat.y);
		cd.setScript(script);
		run(sim, 50); global1(sim, "gLog");

		// the place as a variable, a point of an expression, the card's word before the sprite, the result
		msg(sim, "put \"60,40\" into p");
		msg(sim, "walk2D card sprite \"Cat\" to p"); untilStill(sim, cat, 2000);
		check(cat.x == 60, "a point in a variable: " + cat.x);
		msg(sim, "put \"sprite \" & quote & \"Cat\" & quote into w");
		msg(sim, "walk2D w to 40 + 4, item 2 of p"); untilStill(sim, cat, 2000);
		check(cat.x == 44 && cat.y == 40, "a sprite in a variable, a point of expressions: " + cat.x + "," + cat.y);
		msg(sim, "tryResult 100,40");
		check(global1(sim, "gSaw").equals("[]"), "the result of one that can get there");
		msg(sim, "tryResult 152,40"); // (in the wall)
		check(global1(sim, "gSaw").equals("[unreachable]"), "into a wall");
		untilStill(sim, cat, 3000); run(sim, 50);
		check(global1(sim, "gLog").endsWith("end:false:Cat;") && near(cat.y, 40, 8) && Math.abs(cat.x - 152) < 24 && !inWall(MAP, cat), "as near as it gets: " + cat.x + "," + cat.y);

		// the box that hits is what walks: feet only
		msg(sim, "set the hitBox of sprite \"Cat\" to -6,14,6,26");
		check(cat.hitRect()[1] == cat.y + 14 || cat.hitBox == null, "(the box under its loc: " + cat.hitRect()[1] + ")");
		msg(sim, "set the loc of sprite \"Cat\" to 40,36");
		msg(sim, "walk2D sprite \"Cat\" to 280,36");
		while (Walk2D.walking(cat)) { sim.turns(1); check(!inWall(MAP, cat), "its feet in a wall at " + cat.x + "," + cat.y); }
		check(cat.x == 280 && cat.y == 36, "its loc goes to the point: " + cat.x + "," + cat.y);
		msg(sim, "set the hitBox of sprite \"Cat\" to empty");
		run(sim, 50); global1(sim, "gLog");
	}

	/** §4.4: to a sprite */
	private static void following(PlayerSim sim, OCard cd) throws Exception {
		OSprite cat = sprite("Cat"), hero = sprite("Hero");
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		msg(sim, "set the loc of sprite \"Hero\" to 100,40");
		msg(sim, "walk2D sprite \"Cat\" to sprite \"Hero\" within 24 at speed 100");
		double took = untilStill(sim, cat, 3000);
		check(near(Math.hypot(cat.x - hero.x, cat.y - hero.y), 24, 0.01) && near(took, 360, 60), "stops so near: " + cat.x + "," + cat.y + " after " + took);
		run(sim, 50);
		check(global1(sim, "gLog").equals("end:true:Cat;"), "and is there");
		msg(sim, "walk2D sprite \"Cat\" at speed 100 to sprite \"Hero\" within 24".replace(" at speed 100 to sprite \"Hero\" within 24", " to sprite \"Hero\" at speed 80 within 10"));
		untilStill(sim, cat, 3000);
		check(near(Math.hypot(cat.x - hero.x, cat.y - hero.y), 10, 0.01) && fn(sim, "the walkSpeed of sprite \"Cat\"").equals("80"), "at speed before within");
		run(sim, 50); global1(sim, "gLog");

		// one that walks away: it comes after it, through the gap
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		msg(sim, "walk2D sprite \"Hero\" to 280,40 at speed 120");
		msg(sim, "walk2D sprite \"Cat\" to sprite \"Hero\" at speed 160");
		for (int k = 0; Walk2D.walking(cat); k++) { sim.turns(1); check(!inWall(MAP, cat), "in a wall at " + cat.x + "," + cat.y); check(k < 3000, "never there"); }
		check(Math.hypot(cat.x - hero.x, cat.y - hero.y) < 12, "it caught it: " + cat.x + "," + cat.y + " and " + hero.x + "," + hero.y);
		untilStill(sim, hero, 4000); run(sim, 50);
		{ String l = global1(sim, "gLog"); check(l.contains("end:true:Cat;") && l.contains("end:true:Hero;"), "both told: " + l); }

		// one set somewhere else is looked at within a quarter of a second
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		msg(sim, "walk2D sprite \"Cat\" to sprite \"Hero\"");
		msg(sim, "set the loc of sprite \"Hero\" to 40,168");
		run(sim, 300);
		{ double[][] w = Walk2D.wayOf(cat); check(w != null && w[w.length - 1][0] == 40 && w[w.length - 1][1] == 168, "a new way: " + (w == null ? "none" : w[w.length - 1][0] + "," + w[w.length - 1][1])); }
		// it is deleted: to where it was last
		msg(sim, "create sprite \"Ghost\"");
		msg(sim, "set the loc of sprite \"Ghost\" to 120,120");
		msg(sim, "walk2D sprite \"Cat\" to sprite \"Ghost\" at speed 200");
		msg(sim, "delete sprite \"Ghost\"");
		untilStill(sim, cat, 3000); run(sim, 50);
		check(cat.x == 120 && cat.y == 120 && global1(sim, "gLog").equals("end:false:Cat;"), "to where it was: " + cat.x + "," + cat.y);

		// a handler that follows again at each end: once a frame, no more
		cat.setScript("on walkEnd2D\nglobal gTimes\nadd 1 to gTimes\nwalk2D me to sprite \"Hero\"\nend walkEnd2D");
		msg(sim, "global gTimes");
		msg(sim, "put 0 into gTimes");
		msg(sim, "set the loc of sprite \"Cat\" to 40,168");
		long f0 = GameLoop.frameCount();
		msg(sim, "walk2D sprite \"Cat\" to sprite \"Hero\"");
		run(sim, 500);
		int times = Integer.parseInt(global("gTimes"));
		check(times > 5 && times <= GameLoop.frameCount() - f0 + 1, "once a frame: " + times + " in " + (GameLoop.frameCount() - f0));
		cat.setScript("");
		run(sim, 100);
		check(!Walk2D.walking(cat), "then it stands");
		global1(sim, "gLog");
	}

	/** §4.1: what is open and shut, while it walks too */
	private static void ground(PlayerSim sim, OCard cd) throws Exception {
		OSprite cat = sprite("Cat"), door = sprite("Door");
		msg(sim, "set the loc of sprite \"Cat\" to 120,104");
		msg(sim, "walk2D sprite \"Cat\" to 200,104 at speed 60");
		check(length(Walk2D.wayOf(cat)) == 80, "straight through the gap");
		run(sim, 100);
		// the door shuts
		msg(sim, "set the loc of sprite \"Door\" to 152,104");
		msg(sim, "set the obstacle of sprite \"Door\" to true");
		sim.turns(3);
		check(length(Walk2D.wayOf(cat)) > 110, "round by the other gap: " + length(Walk2D.wayOf(cat)));
		for (; Walk2D.walking(cat); sim.turns(1)) check(!inWall(MAP, cat) && !touch(cat, door), "into the door at " + cat.x + "," + cat.y);
		check(cat.x == 200 && cat.y == 104, "there by the other gap");
		run(sim, 50);
		check(global1(sim, "gLog").equals("end:true:Cat;"), "told once");
		// both shut: it can't get there; one opens while it stands before it
		msg(sim, "set the tile of cell 9,9 of tileLayer2D \"G\" to 1");
		msg(sim, "walk2D sprite \"Cat\" to 60,104 at speed 60");
		check(Walk2D.wayOf(cat)[Walk2D.wayOf(cat).length - 1][0] > 152, "to this side of the door");
		run(sim, 100);
		msg(sim, "set the visible of sprite \"Door\" to false"); // (one that is hidden is no obstacle)
		run(sim, 300);
		untilStill(sim, cat, 5000); run(sim, 50);
		check(cat.x == 60 && global1(sim, "gLog").equals("end:true:Cat;"), "it opened: " + cat.x);
		map(sim, MAP);
		msg(sim, "set the visible of sprite \"Door\" to true");
		msg(sim, "set the obstacle of sprite \"Door\" to false");
		msg(sim, "set the loc of sprite \"Door\" to 24,168");
		// an obstacle that is the one walked to, or that walks itself, is none
		msg(sim, "set the obstacle of sprite \"Hero\" to true");
		msg(sim, "set the loc of sprite \"Hero\" to 72,40");
		msg(sim, "set the loc of sprite \"Cat\" to 24,40");
		msg(sim, "walk2D sprite \"Cat\" to sprite \"Hero\" at speed 400");
		untilStill(sim, cat, 1000);
		check(cat.x == 72 && cat.y == 40, "to an obstacle itself: " + cat.x);
		msg(sim, "set the obstacle of sprite \"Hero\" to false");
		msg(sim, "set the loc of sprite \"Hero\" to 24,168");

		// mud: round it when that is nearer; water: not at all, but a thing flies over it
		String[] mud = {
			"####################",
			"#........m.........#",
			"#........m.........#",
			"#........m.........#",
			"#..................#",
			"#........~.........#",
			"#........~.........#",
			"#........~.........#",
			"#........~.........#",
			"#........~.........#",
			"#........~.........#",
			"####################"};
		map(sim, mud);
		msg(sim, "set the loc of sprite \"Cat\" to 136,56");
		msg(sim, "walk2D sprite \"Cat\" to 168,56");
		check(length(Walk2D.wayOf(cat)) == 32, "mud as dear as the rest");
		msg(sim, "set the walkCost of tile 3 of tileset2D \"T\" to 4");
		check(fn(sim, "the walkCost of tile 3 of tileset2D \"T\"").equals("4") && fn(sim, "the walkCost of tile 1 of tileset2D \"T\"").equals("1"), "walkCost");
		msg(sim, "set the loc of sprite \"Cat\" to 136,56");
		msg(sim, "walk2D sprite \"Cat\" to 168,56");
		check(length(Walk2D.wayOf(cat)) > 36, "round the mud: " + length(Walk2D.wayOf(cat)));
		msg(sim, "set the loc of sprite \"Cat\" to 136,120");
		msg(sim, "walk2D sprite \"Cat\" to 168,120 at speed 300");
		for (; Walk2D.walking(cat); sim.turns(1)) check(!inWall(mud, cat), "in the water at " + cat.x + "," + cat.y);
		check(cat.x == 168, "round the water");
		msg(sim, "set the tileCollide of sprite \"Cat\" to solid");
		msg(sim, "set the velocity of sprite \"Cat\" to -300,0");
		run(sim, 200);
		check(cat.x < 130, "walkCost 0 is no wall: " + cat.x);
		msg(sim, "set the velocity of sprite \"Cat\" to 0,0");
		msg(sim, "set the tileCollide of sprite \"Cat\" to none");

		// a platform: up through it, not down
		String[] roof = MAP.clone();
		for (int r = 1; r < 11; r++) roof[r] = r == 5 ? "#--------#.........#" : "#........#.........#";
		map(sim, roof);
		msg(sim, "set the loc of sprite \"Cat\" to 40,136");
		msg(sim, "tryResult 40,40");
		check(global1(sim, "gSaw").equals("[]"), "up through a platform");
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		msg(sim, "set the walkSpeed of sprite \"Cat\" to 10"); // (on its way while the map changes)
		msg(sim, "tryResult 40,136");
		check(global1(sim, "gSaw").equals("[unreachable]"), "not down through it");
		map(sim, MAP);
		run(sim, 400);
		check(Walk2D.walking(cat) && Walk2D.wayOf(cat)[Walk2D.wayOf(cat).length - 1][1] == 136, "the map has changed: now it can");
		msg(sim, "stop walk2D sprite \"Cat\"");
		run(sim, 50); global1(sim, "gLog"); global1(sim, "gHits");

		// a box of two cells through a gap of two
		String[] wide = MAP.clone();
		for (int r = 1; r < 11; r++) wide[r] = r == 4 || r == 5 ? "#..................#" : "#........##........#";
		map(sim, wide);
		msg(sim, "set the width of sprite \"Cat\" to 28");
		msg(sim, "set the height of sprite \"Cat\" to 32");
		msg(sim, "set the loc of sprite \"Cat\" to 60,140");
		msg(sim, "walk2D sprite \"Cat\" to 260,140 at speed 300");
		for (; Walk2D.walking(cat); sim.turns(1)) check(!inWall(wide, cat), "a big box in a wall at " + cat.x + "," + cat.y);
		check(cat.x == 260 && cat.y == 140, "two cells through two: " + cat.x + "," + cat.y);
		msg(sim, "set the width of sprite \"Cat\" to 12");
		msg(sim, "set the height of sprite \"Cat\" to 12");
		map(sim, MAP);
		run(sim, 50); global1(sim, "gLog");
	}
	private static boolean touch(OSprite a, OSprite b) {
		double[] p = a.hitRect(), q = b.hitRect();
		return p[0] < q[2] - 0.02 && q[0] < p[2] - 0.02 && p[1] < q[3] - 0.02 && q[1] < p[3] - 0.02;
	}

	/** §5 a line at a time, waiting, the errors */
	private static void rules(PlayerSim sim, OCard cd, String card) throws Exception {
		OSprite cat = sprite("Cat"), hero = sprite("Hero");
		String go = "walk2D sprite \"Cat\" to 280,40 at speed 100", home = "set the loc of sprite \"Cat\" to 40,40";
		for (String end : new String[] {"set the left of sprite \"Cat\" to 60", "set the rect of sprite \"Cat\" to 60,60,72,72", "stop walk2D sprite \"Cat\"", "set the walking of sprite \"Cat\" to false"}) {
			msg(sim, home); msg(sim, go); run(sim, 100);
			msg(sim, end);
			double x = cat.x;
			check(!Walk2D.walking(cat), "ended by: " + end);
			run(sim, 200);
			check(cat.x == x && global("gLog").isEmpty(), "and stays, no walkEnd2D: " + end + " " + cat.x + " " + global("gLog"));
		}
		for (String other : new String[] {"set the rotation of sprite \"Cat\" to 90", "set the opacity of sprite \"Cat\" to 50", "set the uHp of sprite \"Cat\" to 3", "tween the rotation of sprite \"Cat\" to 0 in 0.1 seconds"}) {
			msg(sim, home); msg(sim, go);
			msg(sim, other);
			check(Walk2D.walking(cat), "goes on after: " + other);
		}
		run(sim, 200); global1(sim, "gLog");
		msg(sim, home);
		msg(sim, "set the velocity of sprite \"Cat\" to 50,0");
		msg(sim, go);
		check(cat.vx == 0 && cat.vy == 0, "the velocity is 0 as it sets off");
		run(sim, 100);
		msg(sim, "set the velocity of sprite \"Cat\" to 50,0");
		check(!Walk2D.walking(cat), "a velocity ends the walk");
		double x0 = cat.x;
		run(sim, 200);
		check(cat.x > x0 + 5, "and moves it");
		msg(sim, "set the velocity of sprite \"Cat\" to 0,0");
		// a tween and a walk: the later one has it
		msg(sim, home);
		msg(sim, "tween the loc of sprite \"Cat\" to 100,100 in 1 second");
		msg(sim, go);
		check(fn(sim, "the tweening of sprite \"Cat\"").equals("false") && Walk2D.walking(cat), "the walk ends the tween");
		msg(sim, "tween the loc of sprite \"Cat\" to 100,40 in 0.1 seconds");
		check(!Walk2D.walking(cat), "the tween ends the walk");
		run(sim, 300);
		check(cat.x == 100 && global1(sim, "gLog").equals("tween;"), "only the tween's end: " + cat.x);
		// another walk2D from where it is: one end
		msg(sim, home); msg(sim, go); run(sim, 200);
		double at = cat.x;
		msg(sim, "walk2D sprite \"Cat\" to 40,40");
		check(Walk2D.wayOf(cat)[0][0] >= at && Walk2D.wayOf(cat)[0][0] < at + 12, "from where it is");
		untilStill(sim, cat, 3000); run(sim, 50);
		check(global1(sim, "gLog").equals("end:true:Cat;"), "one end");
		// the speed on the way
		msg(sim, go); run(sim, 200);
		at = cat.x;
		msg(sim, "set the walkSpeed of sprite \"Cat\" to 10");
		run(sim, 200);
		check(cat.x - at < 5 && cat.x >= at, "slower from here on, no jump: " + at + " " + cat.x);
		msg(sim, "set the walkSpeed of sprite \"Cat\" to 400");
		at = cat.x;
		sim.turns(2);
		check(cat.x - at < 24, "faster from here on, no jump");
		untilStill(sim, cat, 2000); run(sim, 50); global1(sim, "gLog");
		// the camera is there in the same step
		msg(sim, "set the spriteFollow of this card to \"Cat\"");
		msg(sim, "set the spriteZoom of this card to 3");
		msg(sim, "walk2D sprite \"Cat\" to 40,40 at speed 100");
		run(sim, 300);
		check(near(cd.spriteScrollX + cd.stack.width / 6.0, cat.x, 1.01), "the camera with it: " + cd.spriteScrollX + " " + cat.x);
		msg(sim, "set the spriteFollow of this card to empty");
		msg(sim, "set the spriteZoom of this card to 1");
		msg(sim, "set the spriteScroll of this card to 0,0");
		msg(sim, "stop walk2D sprite \"Cat\"");
		// the pause
		msg(sim, home); msg(sim, go); run(sim, 200);
		msg(sim, "pause game");
		at = cat.x;
		run(sim, 500);
		check(near(cat.x, at, 2) && Walk2D.count() == 1, "stands in the pause: " + at + " " + cat.x);
		msg(sim, "resume game");
		run(sim, 100);
		check(cat.x > at && cat.x - at < 25, "and goes on from there: " + at + " " + cat.x);
		// another card and back
		at = cat.x;
		CorePlayerTest.msg(sim, "go next card");
		run(sim, 500);
		check(Walk2D.count() == 1 && cat.x - at < 4, "stands while the card is away: " + cat.x);
		CorePlayerTest.msg(sim, "go to " + card);
		check(HZ.stack().curCard == cd, "back on the card");
		run(sim, 100);
		check(cat.x > at && cat.x - at < 30 && Walk2D.walking(cat), "goes on when it is back: " + at + " " + cat.x);
		// deleted
		msg(sim, "create sprite \"Gone\"");
		msg(sim, "set the loc of sprite \"Gone\" to 40,60");
		msg(sim, "walk2D sprite \"Gone\" to 100,60");
		msg(sim, "delete sprite \"Gone\"");
		msg(sim, "stop walk2D sprite \"Cat\"");
		run(sim, 100);
		check(Walk2D.none() && global1(sim, "gLog").isEmpty(), "a deleted one goes quietly");

		// a handler that waits, and a loop that does not
		msg(sim, home);
		msg(sim, "waitForIt");
		run(sim, 50);
		check(global1(sim, "gSaw").equals("60,40") && global1(sim, "gLog").equals("end:true:Cat;"), "while a handler waits");
		sim.nanosPerLook = 1_000_000L; // (the simulated clock goes on while a handler runs)
		msg(sim, "spinForIt");
		sim.nanosPerLook = 0;
		run(sim, 50);
		check(global1(sim, "gSaw").equals("40,40") && global1(sim, "gLog").equals("end:true:Cat;"), "a loop that asks comes to its end");

		// two that end together: both in their places before the first is told; what that one does to the other holds
		msg(sim, "set the loc of sprite \"Hero\" to 40,60");
		cat.setScript("on walkEnd2D\nglobal gSaw\nput the loc of sprite \"Hero\" into gSaw\nstop walk2D sprite \"Hero\"\nend walkEnd2D");
		msg(sim, "do \"walk2D sprite \" & quote & \"Cat\" & quote & \" to 60,40 at speed 100\" & return & \"walk2D sprite \" & quote & \"Hero\" & quote & \" to 60,60 at speed 100\"");
		run(sim, 400);
		check(global1(sim, "gSaw").equals("60,60") && global1(sim, "gLog").isEmpty(), "the other is there; stopped, it is not told");
		cat.setScript("");

		// kinematic bodies move with it; those physics moves are not for walking
		msg(sim, "set the physics of sprite \"Cat\" to kinematic");
		msg(sim, "walk2D sprite \"Cat\" to 40,40"); untilStill(sim, cat, 1000);
		check(cat.x == 40, "a kinematic one");
		msg(sim, "set the physics of sprite \"Cat\" to dynamic");
		{ String e = error(sim, "walk2D sprite \"Cat\" to 60,40"); check(e.contains("kinematic"), e); }
		msg(sim, "set the physics of sprite \"Cat\" to none");
		msg(sim, "set the velocity of sprite \"Cat\" to 0,0");
		msg(sim, home);
		run(sim, 50); global1(sim, "gLog");

		String[][] wrong = {
			{"walk2D sprite \"Cat\"", "Use walk2D"}, {"walk2D sprite \"Cat\" to", "Use walk2D"}, {"walk2D sprite \"Nobody\" to 1,2", "Nobody"},
			{"walk2D sprite \"Cat\" to 12", "x,y"}, {"walk2D sprite \"Cat\" to cell 3", "column,row"}, {"walk2D sprite \"Cat\" to sprite \"Cat\"", "itself"},
			{"walk2D sprite \"Cat\" to 60,40 at speed 0", "above 0"}, {"walk2D sprite \"Cat\" to 60,40 within 10", "within"}, {"walk2D sprite \"Cat\" to sprite \"Hero\" within -1", "below 0"},
			{"walk2D this card to 1,2", "sprite"}, {"set the walkWays of sprite \"Cat\" to 5", "free, 8 or 4"}, {"set the walkSpeed of sprite \"Cat\" to -3", "above 0"},
			{"set the walking of sprite \"Cat\" to true", "walk2D"}, {"set the walkDirection of sprite \"Cat\" to up", "walkDirection"}, {"set the walkCost of tile 3 of tileset2D \"T\" to -1", "below 0"},
			{"set the walkCost of tile 3 of tileset2D \"T\" to \"mud\"", "number"}, {"set the walkCell of this card to 1", "2 to 1000"}, {"stop walk2D", "stop walk2D"},
			{"get cellPath(\"...\", 0, 0, 2)", "cellPath"}, {"get cellPath(\"...\", 0, 0, 2, 0, \"#\", 5)", "4 or 8"}, {"get walkPath2D(the long id of sprite \"Cat\")", "walkPath2D"}};
		for (String[] w : wrong) { String e = error(sim, w[0]); check(e.contains(w[1]), w[0] + " → " + e); }
		check(Walk2D.none(), "none of them walks");
	}

	/** §3.4, §3.5 */
	/** -Dwalktest.web=<folder>: a stack of a small board, a board for a crowd and a card without tiles, exported for the web twice,
	 *  <folder>/plain and <folder>/compiled (scripts compiled ahead of time), and <folder>/desktop.json with what the same handlers
	 *  give here: tools/wasm-core/walk2d-browser.cjs plays them in Chrome and compares (stage 2) */
	private static void web(String folder) throws Exception {
		Path stackFolder = Files.createTempDirectory("hz-walk2d-web").resolve("Walk.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stackFolder);
		PlayerSim sim = PlayerSim.open(stackFolder.toString());
		TTalk.lockErrorDialogs = true;
		OStack stack = HZ.stack();
		stack.setScript("");
		BufferedImage pic = new BufferedImage(64, 16, BufferedImage.TYPE_INT_ARGB);
		int[] colours = {0xFF404040, 0xFFC0E0B0, 0xFF806040, 0xFF4060FF};
		for (int x = 0; x < 64; x++) for (int y = 0; y < 16; y++) pic.setRGB(x, y, colours[x / 16]);
		MediaImport.addIcon(stack.rsrc, "Tiles", pic, 5000);
		int id = 5200;
		for (String n : new String[] {"walk-up", "walk-down", "walk-left", "walk-right", "idle-up", "idle-down", "idle-left", "idle-right"}) addClip(stack, n, id++);
		SpriteLayer.forget(stack);
		for (String name : new String[] {"Plain", "Floor", "Crowd", "Board"}) {
			CorePlayerTest.msg(sim, "doMenu \"New Background\"");
			CorePlayerTest.msg(sim, "set the editBkgnd to false");
			CorePlayerTest.msg(sim, "set the name of this card to \"" + name + "\"");
			CorePlayerTest.msg(sim, "choose browse tool");
		}
		// the board: the test's map; ways between points a row of numbers gives (the same here and there)
		msg(sim, "go card \"Board\"");
		OCard board = stack.curCard;
		msg(sim, "global gMap, gWays, gPaths");
		msg(sim, "create tileset2D \"T\" from picture \"Tiles\" with size 16,16");
		msg(sim, "create tileLayer2D \"G\" with tileset2D \"T\" size 20,12");
		msg(sim, "set the solid of tile 1 of tileset2D \"T\" to true");
		msg(sim, "set the platform of tile 2 of tileset2D \"T\" to true");
		msg(sim, "set the walkCost of tile 3 of tileset2D \"T\" to 3");
		msg(sim, "set the walkCost of tile 4 of tileset2D \"T\" to 0");
		map(sim, MAP);
		msg(sim, "set the tile of cells 11,3 to 14,5 of tileLayer2D \"G\" to 3");
		msg(sim, "set the tile of cells 3,7 to 5,9 of tileLayer2D \"G\" to 4");
		for (String n : new String[] {"Cat", "Door"}) {
			msg(sim, "create sprite \"" + n + "\"");
			msg(sim, "set the width of sprite \"" + n + "\" to 12");
			msg(sim, "set the height of sprite \"" + n + "\" to 12");
		}
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		msg(sim, "set the loc of sprite \"Door\" to 152,104");
		msg(sim, "set the walkAnimation of sprite \"Cat\" to \"walk-*\"");
		msg(sim, "set the idleAnimation of sprite \"Cat\" to \"idle-*\"");
		String seven = "function next\n  global gSeed\n  put (gSeed * 137 + 71) mod 65521 into gSeed\n  return gSeed\nend next\n\n";
		board.setScript(seven + "on goCat\n  global gTrack, gEnd, gFrom, gReal, gSteps\n  put empty into gTrack\n  put empty into gEnd\n  put empty into gSteps\n"
			+ "  walk2D sprite \"Cat\" to 280,40 at speed 100\n  put the gameTime into gFrom\n  put the milliseconds into gReal\nend goCat\n\n"
			+ "on stepFrame dt\n  global gTrack, gFrom\n  if the walking of sprite \"Cat\" then put round((the gameTime - gFrom) * 1000, 1) & \":\" & the loc of sprite \"Cat\" & \":\" & the animation of sprite \"Cat\" & return after gTrack\nend stepFrame\n\n"
			+ "on walkEnd2D there\n  global gEnd, gFrom, gReal\n  put there & \",\" & round((the gameTime - gFrom) * 1000) & \",\" & the milliseconds - gReal into gEnd\nend walkEnd2D\n\n"
			+ "on walkStep2D c, r\n  global gSteps\n  put c & \",\" & r & \";\" after gSteps\nend walkStep2D\n\n"
			+ "on waitForIt\n  global gSaw\n  walk2D sprite \"Cat\" to 40,100 at speed 200\n  wait until not the walking of sprite \"Cat\"\n  put the loc of sprite \"Cat\" into gSaw\nend waitForIt\n\n"
			+ "on spinForIt\n  global gSaw\n  walk2D sprite \"Cat\" to 60,40 at speed 400\n  put 0 into k\n  repeat while the walking of sprite \"Cat\"\n    add 1 to k\n  end repeat\n  put the loc of sprite \"Cat\" into gSaw\nend spinForIt\n\n"
			+ "on allWays\n  global gWays, gSeed\n  put empty into gWays\n  put 7 into gSeed\n  repeat for each item w in \"free,8,4\"\n    set the walkWays of sprite \"Cat\" to w\n    repeat 60\n"
			+ "      put next() mod 320 into a\n      put next() mod 192 into b\n      put walkPoint2D(a, b, 12, 12) into s\n      if s is empty then next repeat\n      set the loc of sprite \"Cat\" to s\n"
			+ "      put next() mod 320 into c\n      put next() mod 192 into d\n      put walkPath2D(the long id of sprite \"Cat\", c, d) into p\n      replace return with \" \" in p\n      put p & \"/\" after gWays\n    end repeat\n  end repeat\n"
			+ "  set the walkWays of sprite \"Cat\" to free\n  set the loc of sprite \"Cat\" to 40,40\nend allWays\n\n"
			+ "on allPaths\n  global gPaths, gSeed\n  put empty into gPaths\n  put 11 into gSeed\n  repeat with k = 1 to 40\n    put empty into m\n    repeat 12\n      repeat 18\n        if next() mod 100 < 30 then put \"#\" after m\n        else put \".\" after m\n      end repeat\n      put return after m\n    end repeat\n"
			+ "    put cellPath(m, next() mod 18, next() mod 12, next() mod 18, next() mod 12, \"#\", 4 + 4 * (k mod 2)) into p\n    replace return with \" \" in p\n    put p & \"/\" & the number of lines of cellReach(m, next() mod 18, next() mod 12, 6, \"#\", 4) & \"/\" after gPaths\n  end repeat\nend allPaths");
		msg(sim, "set the stepRate of this card to 60");
		// the crowd: 64 x 42 cells of 8 (the whole card), 200 that follow one that walks to and fro
		msg(sim, "go card \"Crowd\"");
		OCard crowd = stack.curCard;
		BufferedImage small = new BufferedImage(16, 8, BufferedImage.TYPE_INT_ARGB);
		for (int x = 0; x < 16; x++) for (int y = 0; y < 8; y++) small.setRGB(x, y, x < 8 ? 0xFF404040 : 0xFFE8E8D8);
		MediaImport.addIcon(stack.rsrc, "Small", small, 5001);
		SpriteLayer.forget(stack);
		msg(sim, "create tileset2D \"S\" from picture \"Small\" with size 8,8");
		msg(sim, "create tileLayer2D \"M\" with tileset2D \"S\" size 64,42");
		msg(sim, "set the solid of tile 1 of tileset2D \"S\" to true");
		StringBuilder cells = new StringBuilder();
		java.util.Random random = new java.util.Random(5);
		for (int r = 0; r < 42; r++) for (int c = 0; c < 64; c++) cells.append(c == 0 ? "" : ",").append(r == 0 || c == 0 || r == 41 || c == 63 || c % 16 == 0 && r % 10 != 5 || r % 14 == 0 && c % 16 != 8 || random.nextInt(12) == 0 && r % 10 != 5 ? 1 : 2).append(c == 63 ? "\n" : "");
		crowd.tileLayers.get(0).setProperty("cells", cells.toString());
		crowd.setScript(seven + "on crowd n\n  global gSeed, gEnds\n  put 3 into gSeed\n  put 0 into gEnds\n  delete spawned\n  spawn sprite \"Hero\" at 28,44\n  set the rect of it to 24,40,30,46\n  set the fill of it to \"255,0,0\"\n  set the walkSpeed of it to 60\n  set the script of it to \"on walkEnd2D\" & return & \"if item 1 of the loc of me < 200 then walk2D me to 480,300\" & return & \"else walk2D me to 28,44\" & return & \"end walkEnd2D\"\n  walk2D it to 480,300\n"
			+ "  repeat n\n    spawn sprite at 0,0\n    put it into s\n    set the width of s to 6\n    set the height of s to 6\n    set the fill of s to \"0,90,200\"\n    set the group of s to \"chaser\"\n    set the loc of s to walkPoint2D(next() mod 512, next() mod 336, 6, 6)\n    set the walkSpeed of s to 30 + next() mod 40\n    walk2D s to sprite \"Hero\" within 10\n  end repeat\nend crowd\n\n"
			+ "on walkEnd2D there\n  global gEnds\n  add 1 to gEnds\n  walk2D the target to sprite \"Hero\" within 10\nend walkEnd2D\n\non stepFrame dt\n  global gTicks\n  add 1 to gTicks\nend stepFrame");
		msg(sim, "set the stepRate of this card to 60");
		// a card without tiles: only an obstacle, squares of 16
		msg(sim, "go card \"Plain\"");
		for (String n : new String[] {"Cat", "Rock"}) { msg(sim, "create sprite \"" + n + "\""); msg(sim, "set the rect of sprite \"" + n + "\" to " + (n.equals("Cat") ? "90,160,110,180" : "200,60,260,280")); }
		msg(sim, "set the fill of sprite \"Cat\" to \"255,0,0\"");
		msg(sim, "set the fill of sprite \"Rock\" to \"90,90,90\"");
		msg(sim, "set the obstacle of sprite \"Rock\" to true");
		stack.curCard.setScript("on mouseUp\n  walk2D sprite \"Cat\" to the clickLoc at speed 400\nend mouseUp\n\non walkEnd2D there\n  global gEnd\n  put there into gEnd\nend walkEnd2D");

		// a floor of shapes (stage 3): an L, hidden, with an ellipse turned over its corner; a button, a field, an ellipse and a line with
		// obstacle in it; the same ways as it is drawn, then with the L made narrower
		msg(sim, "go card \"Floor\"");
		OCard floorCard = stack.curCard;
		msg(sim, "create shape \"L\"");
		msg(sim, "set the kind of shape \"L\" to \"polygon\"");
		OShape l = floorCard.shapeList.get(0);
		l.setTopLeft(30, 20); l.setSize(440, 290);
		l.pathData = "M 0,0 L 120,0 L 130,150 L 440,170 L 430,290 L 10,280 Z"; // (after the size: that stretches the outline)
		msg(sim, "set the walkable of shape \"L\" to true");
		msg(sim, "hide shape \"L\"");
		msg(sim, "create shape \"Bridge\"");
		msg(sim, "set the kind of shape \"Bridge\" to \"ellipse\"");
		msg(sim, "set the rect of shape \"Bridge\" to 130,110,370,170");
		msg(sim, "set the rotation of shape \"Bridge\" to 35");
		msg(sim, "set the walkable of shape \"Bridge\" to true");
		msg(sim, "create shape \"Pond\"");
		msg(sim, "set the kind of shape \"Pond\" to \"ellipse\"");
		msg(sim, "set the rect of shape \"Pond\" to 70,200,150,240");
		msg(sim, "create shape \"Fence\"");
		msg(sim, "set the kind of shape \"Fence\" to \"line\"");
		msg(sim, "set the rect of shape \"Fence\" to 300,200,340,260");
		msg(sim, "create button \"Box\"");
		msg(sim, "set the rect of button \"Box\" to 200,230,240,270");
		msg(sim, "create field \"Sign\"");
		msg(sim, "set the rect of field \"Sign\" to 60,90,100,110");
		for (String n : new String[] {"shape \"Pond\"", "shape \"Fence\"", "button \"Box\"", "field \"Sign\""}) msg(sim, "set the obstacle of " + n + " to true");
		msg(sim, "create sprite \"Cat\"");
		msg(sim, "set the rect of sprite \"Cat\" to 44,24,56,36");
		msg(sim, "set the fill of sprite \"Cat\" to \"255,0,0\"");
		floorCard.setScript(seven + "on floorWays\n  global gFloor, gSeed\n  put empty into gFloor\n  put 5 into gSeed\n  repeat 80\n    put next() mod 512 into a\n    put next() mod 342 into b\n    set the loc of sprite \"Cat\" to walkPoint2D(a, b, 12, 12)\n"
			+ "    put next() mod 512 into c\n    put next() mod 342 into d\n    put walkPoint2D(c, d, 12, 12) into q\n    put the loc of sprite \"Cat\" & \" \" & q & \" \" & walkPath2D(the long id of sprite \"Cat\", item 1 of q, item 2 of q) into p\n    replace return with \" \" in p\n    put p & \"/\" after gFloor\n  end repeat\n"
			+ "  set the loc of sprite \"Cat\" to 50,30\nend floorWays\n\non mouseUp\n  walk2D sprite \"Cat\" to the clickLoc at speed 400\nend mouseUp\n\non walkEnd2D there\n  global gEnd\n  put there into gEnd\nend walkEnd2D");

		// what the handlers give here
		msg(sim, "global gFloor");
		msg(sim, "send \"floorWays\" to this card");
		String floorWays = global("gFloor");
		msg(sim, "set the width of shape \"L\" to 330");
		msg(sim, "send \"floorWays\" to this card");
		String narrow = global("gFloor");
		msg(sim, "set the width of shape \"L\" to 440");
		check(floorWays.length() > 2500 && !narrow.equals(floorWays), "ways on the floor: " + floorWays.length());
		msg(sim, "go card \"Board\"");
		msg(sim, "global gWays, gPaths, gEnd, gTrack");
		msg(sim, "send \"allWays\" to this card");
		msg(sim, "send \"allPaths\" to this card");
		String way = fn(sim, "walkPath2D(the long id of sprite \"Cat\", 280, 40)").replace("\n", " ");
		msg(sim, "send \"goCat\" to this card");
		for (int k = 0; k < 20000 && global("gEnd").isEmpty(); k++) sim.turns(1);
		String json = "{\"ways\": \"" + global("gWays") + "\",\n\"floor\": \"" + floorWays + "\",\n\"narrow\": \"" + narrow + "\",\n\"paths\": \"" + global("gPaths") + "\",\n\"way\": \"" + way + "\",\n\"end\": \"" + global("gEnd") + "\",\n\"track\": \"" + global("gTrack").replace("\n", " ").trim() + "\"}\n";
		check(!json.contains("\\") && global("gWays").length() > 4000 && global("gPaths").length() > 1000 && global("gEnd").startsWith("true,"), "what the desktop gives: " + json.length() + " " + global("gEnd"));
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		msg(sim, "go card \"Plain\"");
		Walk2D.clear();
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		check(stack.saveXML.saveStackNow(), "save the Web fixture");
		Files.createDirectories(Path.of(folder));
		Files.writeString(Path.of(folder, "desktop.json"), json);
		java.io.File player = new java.io.File("build/wasm-core/web-player");
		WebExport.export(stack, player, new java.io.File(folder, "plain"));
		WebExport.Options options = new WebExport.Options();
		options.compileScripts = true;
		WebExport.export(stack, player, new java.io.File(folder, "compiled"), options);
		check(options.compiled != null && options.compiled.failure == null, "compiled ahead of time: " + (options.compiled == null ? "no compiler" : options.compiled.failure));
		System.out.println("Walk2DTest: exported to " + folder + " (" + options.compiled.summary + ")");
	}

	/** walkAnimation and idleAnimation (§3.2, stage 2) */
	private static void clips(PlayerSim sim, OCard cd, String card) throws Exception {
		OStack stack = cd.stack;
		OSprite cat = sprite("Cat");
		int id = 5200;
		for (String n : new String[] {"walk-up", "walk-down", "walk-left", "walk-right", "idle-down", "idle-right", "idle-left", "side-left", "side-right", "hurt"}) addClip(stack, n, id++);
		SpriteLayer.forget(stack);
		Walk2D.clear();
		map(sim, MAP);
		msg(sim, "set the walkWays of sprite \"Cat\" to 4");
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		msg(sim, "set the walkAnimation of sprite \"Cat\" to \"walk-*\"");
		msg(sim, "set the idleAnimation of sprite \"Cat\" to \"idle-*\"");
		check(fn(sim, "the walkAnimation of sprite \"Cat\"").equals("walk-*") && fn(sim, "the idleAnimation of sprite \"Cat\"").equals("idle-*"), "set and read");
		check(cat.animation.isEmpty(), "shown from the next walk on");
		msg(sim, "walk2D sprite \"Cat\" to cell 5,2 at speed 100");
		check(cat.animation.equals("walk-right"), "walks right: " + cat.animation);
		run(sim, 250);
		check(cat.animationTime > 0.2 && SpriteLayer.frameShown(cat) == (int) (cat.animationTime * 10) % 4, "it plays: " + cat.animationTime + " frame " + SpriteLayer.frameShown(cat));
		untilStill(sim, cat, 2000);
		check(cat.animation.equals("idle-right") && cat.frame == 0 && cat.animationTime < 0.05, "stands facing right: " + cat.animation + " " + cat.animationTime);
		run(sim, 250);
		check(cat.animationTime > 0.2 && cat.animation.equals("idle-right"), "and the idle one plays");

		// the corner: the next way's clip goes on from where the one before was; up has no idle clip: the side it went to last
		msg(sim, "walk2D sprite \"Cat\" to cell 8,9 at speed 100");
		String first = cat.animation;
		double t = 0;
		for (int k = 0; k < 4000 && cat.animation.equals(first); k++) { t = cat.animationTime; sim.turns(1); }
		check(first.matches("walk-(down|right)") && cat.animation.matches("walk-(down|right)") && !cat.animation.equals(first) && t > 0.1 && cat.animationTime >= t, "at the corner " + first + " → " + cat.animation + ", " + t + " → " + cat.animationTime);
		untilStill(sim, cat, 4000);
		msg(sim, "set the loc of sprite \"Cat\" to 72,152");
		msg(sim, "walk2D sprite \"Cat\" to cell 2,9");
		untilStill(sim, cat, 2000);
		check(cat.animation.equals("idle-left"), "left: " + cat.animation);
		msg(sim, "walk2D sprite \"Cat\" to cell 2,5");
		check(cat.animation.equals("walk-up") && cat.walkDirection.equals("up"), "up: " + cat.animation);
		untilStill(sim, cat, 2000);
		check(cat.animation.equals("idle-left"), "no idle-up: the side it went to last: " + cat.animation);

		// one a script sets on the way stays until the walk turns or ends; stop, a set and a tween let it stand
		msg(sim, "walk2D sprite \"Cat\" to cell 2,1");
		msg(sim, "set the animation of sprite \"Cat\" to \"hurt\"");
		run(sim, 200);
		check(cat.animation.equals("hurt") && Walk2D.walking(cat), "a script's own stays");
		untilStill(sim, cat, 2000);
		check(cat.animation.equals("idle-left"), "until the end: " + cat.animation);
		for (String end : new String[] {"stop walk2D sprite \"Cat\"", "set the loc of sprite \"Cat\" to 40,40", "tween the loc of sprite \"Cat\" to 40,40 in 0.05 seconds"}) {
			msg(sim, "set the loc of sprite \"Cat\" to 40,40");
			msg(sim, "walk2D sprite \"Cat\" to cell 8,2");
			run(sim, 60);
			check(cat.animation.equals("walk-right"), "walks: " + cat.animation);
			msg(sim, end);
			check(cat.animation.equals("idle-right"), end + " → " + cat.animation);
			run(sim, 100);
		}

		// a walk right after another (from walkEnd2D): the clip goes on
		String was = String.join("\n", cat.scriptList);
		cat.setScript("on walkEnd2D there\nglobal gSaw\nput the animation of me into gSaw\nif item 1 of the loc of me < 100 then walk2D me to cell 8,2\nend walkEnd2D");
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		msg(sim, "walk2D sprite \"Cat\" to cell 5,2 at speed 100");
		run(sim, 560);
		check(cat.animation.equals("walk-right") && cat.animationTime > 0.5 && global("gSaw").equals("idle-right"), "went on: " + cat.animation + " " + cat.animationTime + " " + global("gSaw"));
		untilStill(sim, cat, 2000);
		cat.setScript(was);

		// no idle clip: the first frame; only clips to the sides; a name that is no animation changes nothing
		msg(sim, "set the idleAnimation of sprite \"Cat\" to empty");
		msg(sim, "set the walkAnimation of sprite \"Cat\" to \"side-*\"");
		msg(sim, "set the loc of sprite \"Cat\" to 72,40");
		msg(sim, "walk2D sprite \"Cat\" to cell 2,2");
		run(sim, 100);
		check(cat.animation.equals("side-left") && cat.frame == 0, "to the left");
		untilStill(sim, cat, 2000);
		check(cat.animation.equals("side-left") && cat.frame == 1, "stands on its first frame");
		msg(sim, "walk2D sprite \"Cat\" to cell 2,5");
		check(cat.animation.equals("side-left") && cat.frame == 0 && cat.walkDirection.equals("down"), "down: as it went last, and it plays");
		untilStill(sim, cat, 2000);
		msg(sim, "set the animation of sprite \"Cat\" to empty");
		msg(sim, "set the walkAnimation of sprite \"Cat\" to \"nothing-*\"");
		msg(sim, "walk2D sprite \"Cat\" to cell 2,2");
		untilStill(sim, cat, 2000);
		check(cat.animation.isEmpty() && cat.frame == 0, "no such animation: as it was");

		// the card left on the way: it stands there (and is kept so); shown again it walks on
		msg(sim, "set the walkAnimation of sprite \"Cat\" to \"walk-*\"");
		msg(sim, "set the idleAnimation of sprite \"Cat\" to \"idle-*\"");
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		msg(sim, "walk2D sprite \"Cat\" to cell 8,2");
		run(sim, 100);
		msg(sim, "go first card");
		check(cat.animation.equals("idle-right"), "left: it stands: " + cat.animation);
		run(sim, 200);
		msg(sim, "go to " + card);
		run(sim, 60);
		check(cat.animation.equals("walk-right") && Walk2D.walking(cat), "shown again: it walks on: " + cat.animation);
		untilStill(sim, cat, 2000);
		for (String p : new String[] {"walkAnimation", "idleAnimation", "animation"}) msg(sim, "set the " + p + " of sprite \"Cat\" to empty");
		msg(sim, "set the walkWays of sprite \"Cat\" to free");
		for (String g : new String[] {"gLog", "gSteps", "gSaw"}) msg(sim, "put empty into " + g);
	}
	/** An animation of four frames of a tenth of a second, each of a colour of its own */
	private static void addClip(OStack stack, String name, int id) throws Exception {
		java.util.List<int[]> frames = new java.util.ArrayList<>();
		for (int f = 0; f < 4; f++) { int[] px = new int[64]; java.util.Arrays.fill(px, 0xFF000000 | id * 7919 + f * 64); frames.add(px); }
		MediaImport.addAnimation(stack.rsrc, name, GifImport.fromFrames(frames, 8, 8, java.util.List.of(100, 100, 100, 100), 0), id);
	}

	private static void functions(PlayerSim sim, OCard cd) throws Exception {
		msg(sim, "set the loc of sprite \"Cat\" to 40,40");
		check(fn(sim, "walkPath2D(the long id of sprite \"Cat\", 100, 40)").equals("40,40\n100,40") || fn(sim, "line 2 of walkPath2D(the long id of sprite \"Cat\", 100, 40)").equals("100,40"), "straight: " + fn(sim, "walkPath2D(the long id of sprite \"Cat\", 100, 40)"));
		check(Integer.parseInt(fn(sim, "the number of lines of walkPath2D(\"sprite \" & quote & \"Cat\" & quote, \"280,40\")")) > 2, "round the wall, the point in one");
		check(fn(sim, "walkPath2D(the long id of sprite \"Cat\", 152, 40) is empty").equals("true"), "none into a wall");
		check(Walk2D.none() && sprite("Cat").x == 40, "only asked: it stands");
		check(fn(sim, "walkPoint2D(60, 60)").equals("60,60"), "where one can stand: " + fn(sim, "walkPoint2D(60, 60)"));
		{ String p = fn(sim, "walkPoint2D(\"4,60\", 12, 12)"); check(near(Double.parseDouble(p.split(",")[0]), 22, 2.1), "out of the wall: " + p); }
		check(fn(sim, "walkPoint2D(60, 60, 900, 900) is empty").equals("true"), "too big anywhere");
		msg(sim, "put \"#####\" & return & \"#...#\" & return & \"#.#.#\" & return & \"#...#\" & return & \"#####\" into gMap");
		check(fn(sim, "the number of lines of cellPath(gMap, 1, 1, 3, 3)").equals("5"), "five cells round the block");
		check(fn(sim, "line 1 of cellPath(gMap, 1, 1, 3, 3)").equals("1,1") && fn(sim, "line 5 of cellPath(gMap, \"1,1\", \"3,3\")").equals("3,3"), "from the first to the last");
		check(fn(sim, "cellPath(gMap, 1, 1, 2, 2) is empty").equals("true") && fn(sim, "the number of lines of cellPath(gMap, 1, 1, 2, 2, \"x\")").equals("3"), "its walls: " + fn(sim, "cellPath(gMap, 1, 1, 2, 2, \"x\")"));
		check(fn(sim, "the number of lines of cellPath(gMap, 1, 1, 3, 3, \"#\", 8)").equals("5") && fn(sim, "the number of lines of cellPath(gMap, 1, 1, 3, 3, \"x\", 8)").equals("3"), "slantwise, not round a corner");
		check(fn(sim, "the number of lines of cellReach(gMap, 1, 1, 2)").equals("5") && fn(sim, "line 1 of cellReach(gMap, 1, 1, 2)").equals("1,1,0"), "within two steps: " + fn(sim, "cellReach(gMap, 1, 1, 2)"));
	}

	/** A card without tile layers: squares of its walkCell, obstacles only */
	private static void plainCard(PlayerSim sim, OCard cd, String card) throws Exception {
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OCard here = HZ.stack().curCard;
		here.setScript("on walkEnd2D there\nglobal gLog\nput \"end:\" & there & \";\" after gLog\nend walkEnd2D");
		check(fn(sim, "the walkCell of this card").equals("16"), "walkCell at first");
		msg(sim, "create sprite \"Dog\"");
		msg(sim, "set the loc of sprite \"Dog\" to 100,100");
		msg(sim, "walk2D sprite \"Dog\" to 200,130 at speed 500");
		check(Walk2D.wayOf(sprite("Dog")).length == 2, "straight over an empty card");
		untilStill(sim, sprite("Dog"), 1000);
		check(sprite("Dog").x == 200 && sprite("Dog").y == 130, "there");
		msg(sim, "create sprite \"Rock\"");
		msg(sim, "set the width of sprite \"Rock\" to 60");
		msg(sim, "set the height of sprite \"Rock\" to 60");
		msg(sim, "set the loc of sprite \"Rock\" to 250,130");
		msg(sim, "set the obstacle of sprite \"Rock\" to true");
		msg(sim, "set the walkCell of this card to 10");
		check(fn(sim, "the walkCell of this card").equals("10"), "walkCell");
		msg(sim, "walk2D sprite \"Dog\" to 320,130");
		for (; Walk2D.walking(sprite("Dog")); sim.turns(1)) check(!touch(sprite("Dog"), sprite("Rock")), "into the rock at " + sprite("Dog").x + "," + sprite("Dog").y);
		check(sprite("Dog").x == 320, "round the rock");
		run(sim, 50); global1(sim, "gLog");
		CorePlayerTest.msg(sim, "go to " + card);
		check(HZ.stack().curCard == cd, "back");
	}

	/** The walker's centre is never out of a floor by more than half a cell across */
	private static boolean over(java.awt.Shape floor, OSprite s, double by) {
		double[] b = s.hitRect();
		double x = (b[0] + b[2]) / 2, y = (b[1] + b[3]) / 2;
		return floor.contains(x, y) || floor.intersects(x - by, y - by, 2 * by, 2 * by);
	}
	private static void walkOver(PlayerSim sim, OSprite s, java.awt.Shape floor, String what) {
		for (int n = 0; Walk2D.walking(s); n++) { sim.turns(1); check(n < 20000, what + ": still walking"); check(over(floor, s, 8), what + ": off the floor at " + s.x + "," + s.y); }
	}
	private static void at(OSprite s, double x, double y, String what) { check(near(s.x, x, 0.01) && near(s.y, y, 0.01), what + ": " + s.x + "," + s.y); }

	/** Stage 3 (§4.1): the walkable shapes are the floor, the buttons, fields and shapes with obstacle are gone round */
	private static void parts(PlayerSim sim, OCard cd, String card) throws Exception {
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OCard here = HZ.stack().curCard;
		String room = fn(sim, "the id of this card");
		here.setScript("on walkEnd2D there\nglobal gLog\nput \"end:\" & there & \";\" after gLog\nend walkEnd2D");
		msg(sim, "create sprite \"Ann\"");
		OSprite ann = sprite("Ann");
		msg(sim, "set the width of sprite \"Ann\" to 12");
		msg(sim, "set the height of sprite \"Ann\" to 12");
		msg(sim, "set the walkSpeed of sprite \"Ann\" to 400");
		msg(sim, "set the loc of sprite \"Ann\" to 60,60");

		// the property: false at first, true or false only, and only where it means something
		msg(sim, "create shape \"Floor\"");
		OShape floor = here.shapeList.get(here.shapeList.size() - 1);
		check(fn(sim, "the walkable of shape \"Floor\"").equals("false") && fn(sim, "the obstacle of shape \"Floor\"").equals("false") && fn(sim, "the walkCell of this card").equals("16"), "as at first");
		msg(sim, "set the walkable of shape \"Floor\" to true");
		check(floor.walkable && fn(sim, "the walkable of shape \"Floor\"").equals("true") && fn(sim, "the walkCell of this card").equals("8"), "walkable, and finer cells");
		msg(sim, "set the walkable of shape \"Floor\" to false");
		check(!floor.walkable && fn(sim, "the walkCell of this card").equals("16"), "not walkable");
		check(error(sim, "set the walkable of shape \"Floor\" to 3").contains("walkable"), "true or false only");
		msg(sim, "create button \"B\"");
		msg(sim, "set the walkable of button \"B\" to true"); // (a button has none: its own property, as any unknown name)
		check(WalkParts.floors(here).isEmpty(), "a button is no floor");
		msg(sim, "delete button \"B\"");

		// an L: from the end of one arm to the other round the inner corner, though the straight way is free
		msg(sim, "set the rect of shape \"Floor\" to 20,20,170,160");
		msg(sim, "set the path of shape \"Floor\" to \"M0 0 L40 0 L40 100 L150 100 L150 140 L0 140 Z\"");
		msg(sim, "set the rect of shape \"Floor\" to 20,20,320,300"); // (twice as big: its outline grows with it)
		msg(sim, "set the walkable of shape \"Floor\" to true");
		java.awt.geom.Path2D ell = new java.awt.geom.Path2D.Double();
		ell.moveTo(20, 20); ell.lineTo(100, 20); ell.lineTo(100, 220); ell.lineTo(320, 220); ell.lineTo(320, 300); ell.lineTo(20, 300); ell.closePath();
		msg(sim, "walk2D sprite \"Ann\" to 300,260");
		check(Walk2D.wayOf(ann).length > 2, "round the corner");
		walkOver(sim, ann, ell, "L");
		at(ann, 300, 260, "L");
		msg(sim, "set the visible of shape \"Floor\" to false"); // (drawn over a picture and hidden: still the floor)
		msg(sim, "walk2D sprite \"Ann\" to 60,60");
		walkOver(sim, ann, ell, "hidden L");
		at(ann, 60, 60, "hidden L");
		run(sim, 50); global1(sim, "gLog");
		msg(sim, "walk2D sprite \"Ann\" to 280,80"); // (off the floor: as near as it gets)
		walkOver(sim, ann, ell, "off");
		run(sim, 50);
		check(global1(sim, "gLog").equals("end:false;") && Math.abs(ann.x - 280) + Math.abs(ann.y - 80) < 200, "as near as it gets: " + ann.x + "," + ann.y);
		String[] near = fn(sim, "walkPoint2D(200,150,12,12)").split(",");
		check(ell.contains(Double.parseDouble(near[0]), Double.parseDouble(near[1])), "walkPoint2D: " + near[0] + "," + near[1]);
		check(fn(sim, "walkPath2D(the long id of sprite \"Ann\", 280, 80) is empty").equals("true"), "no way there");

		// a second floor joins it, one that is an ellipse and turned; the floor of the background counts too
		msg(sim, "set the loc of sprite \"Ann\" to 60,60");
		msg(sim, "create shape \"Bridge\"");
		msg(sim, "set the kind of shape \"Bridge\" to \"ellipse\"");
		msg(sim, "set the rect of shape \"Bridge\" to 60,90,360,130");
		msg(sim, "set the rotation of shape \"Bridge\" to 20");
		msg(sim, "set the walkable of shape \"Bridge\" to true");
		OShape bridge = here.shapeList.get(here.shapeList.size() - 1);
		java.awt.geom.Area both = new java.awt.geom.Area(ell);
		java.awt.geom.AffineTransform turn = java.awt.geom.AffineTransform.getRotateInstance(Math.toRadians(20), 210, 110);
		both.add(new java.awt.geom.Area(turn.createTransformedShape(new java.awt.geom.Ellipse2D.Double(60, 90, 300, 40))));
		double ex = 210 + 125 * Math.cos(Math.toRadians(20)), ey = 110 + 125 * Math.sin(Math.toRadians(20));
		msg(sim, "walk2D sprite \"Ann\" to " + ex + "," + ey);
		walkOver(sim, ann, both, "bridge");
		at(ann, ex, ey, "bridge");
		msg(sim, "set the walkable of shape \"Bridge\" to false");
		msg(sim, "set the loc of sprite \"Ann\" to 60,60");
		OShape back = OShape.create(here.bg, 900, "rectangle");
		back.setSize(200, 40); back.setTopLeft(90, 100); back.walkable = true;
		here.bg.addShapeOnTop(back);
		msg(sim, "walk2D sprite \"Ann\" to 270,120");
		untilStill(sim, ann, 5000);
		at(ann, 270, 120, "the background's floor");
		here.bg.shapeList.remove(back);

		// moved away under its feet: it looks for a way again, and stays where it can
		msg(sim, "set the loc of sprite \"Ann\" to 60,60");
		msg(sim, "walk2D sprite \"Ann\" to 300,260 at speed 200");
		run(sim, 500);
		msg(sim, "set the width of shape \"Floor\" to 80"); // (its outline too: the L is 21 and 80 wide now)
		untilStill(sim, ann, 8000);
		check(ann.x > 60 && ann.x <= 104 && ann.y >= 200, "the floor got smaller: " + ann.x + "," + ann.y);

		// on past the card's edge, both ways; the cells stay where the card's are
		int wide = here.stack.width;
		msg(sim, "set the kind of shape \"Floor\" to \"rectangle\"");
		msg(sim, "set the rect of shape \"Floor\" to -200,100," + (wide + 600) + ",200");
		msg(sim, "set the loc of sprite \"Ann\" to -180,150");
		msg(sim, "walk2D sprite \"Ann\" to " + (wide + 560) + ",150 at speed 2000");
		untilStill(sim, ann, 8000);
		at(ann, wide + 560, 150, "past the card");
		msg(sim, "walk2D sprite \"Ann\" to cell -20,15 at speed 2000");
		untilStill(sim, ann, 8000);
		at(ann, -156, 124, "a cell left of the card");

		// a path that goes on after it closed: from where its first part began
		OShape two = OShape.create(here, 901, "polygon");
		two.setTopLeft(0, 0); two.setSize(30, 30); two.pathData = "M 0,0 L 10,0 L 10,10 Z L 30,0 L 30,30 Z"; two.walkable = true;
		float[] cells = new float[16];
		java.util.Arrays.fill(cells, 1);
		WalkParts.keepInside(List.of(two), cells, 4, 4, 0, 0, 8, 8);
		check(cells[2] == 1 && cells[0] == 1 && cells[2 * 4] == 0 && cells[3] == 1, "the second part of a path: " + java.util.Arrays.toString(cells));

		// points give a shape its box and its outline at once: the outline is not scaled to the box again
		msg(sim, "create shape \"Yard\"");
		OShape yard = here.shapeList.get(here.shapeList.size() - 1);
		for (String by : new String[] {"", "again "}) {
			msg(sim, "set the rect of shape \"Yard\" to 10,10,310,90");
			msg(sim, "set the points of shape \"Yard\" to \"20,30\" & return & \"60,30\" & return & \"40,61\"");
			java.awt.geom.Rectangle2D round = ShapePath.parse(yard.pathData).getBounds2D();
			check(fn(sim, "the rect of shape \"Yard\"").equals("20,30,60,61") && near(round.getWidth(), 40, 0.01) && near(round.getHeight(), 31, 0.01), by + "points: " + fn(sim, "the rect of shape \"Yard\"") + " " + yard.pathData);
		}
		msg(sim, "delete shape \"Yard\"");

		// as in a picture seen in depth: the box at the feet, the scale by how near it is while it walks; the feet stay on the way
		msg(sim, "set the hitBox of sprite \"Ann\" to -10,40,10,48");
		msg(sim, "set the scale of sprite \"Ann\" to 0.5");
		msg(sim, "set the loc of sprite \"Ann\" to 60,88"); // (its feet at 60,110)
		msg(sim, "walk2D sprite \"Ann\" to 300,158 at speed 200"); // (its feet to 300,180)
		double was = ann.x;
		for (int n = 0; Walk2D.walking(ann) && n < 5000; n++) {
			sim.turns(1);
			if (ann.x == was) continue; // (a turn without a step)
			was = ann.x;
			double[] b = ann.hitRect();
			double fx = (b[0] + b[2]) / 2, fy = (b[1] + b[3]) / 2;
			check(near(fy, 110 + (fx - 60) * 70 / 240, 0.01), "its feet on the way: " + fx + "," + fy);
			ann.setProperty("scale", OSprite.num(0.5 + (fy - 110) / 70)); // (what its stepFrame does)
		}
		{ double[] b = ann.hitRect(); check(near(ann.scaleY, 1.5, 0.02) && near((b[0] + b[2]) / 2, 300, 0.5) && near((b[1] + b[3]) / 2, 180, 1.5), "there, three times as big: " + ann.scaleY + " " + (b[0] + b[2]) / 2 + "," + (b[1] + b[3]) / 2); }
		msg(sim, "set the hitBox of sprite \"Ann\" to empty");
		msg(sim, "set the scale of sprite \"Ann\" to 1");
		msg(sim, "set the walkSpeed of sprite \"Ann\" to 2000");

		// with tiles: where both let it
		// (the solid tiles and the floor: the middle of each cell)
		msg(sim, "create tileLayer2D \"R\" with tileset2D \"T\" size 20,12");
		msg(sim, "set the tile of cell 10,9 of tileLayer2D \"R\" to 1");
		msg(sim, "set the loc of sprite \"Ann\" to 24,152");
		msg(sim, "walk2D sprite \"Ann\" to 280,152");
		check(Walk2D.wayOf(ann).length > 2, "round the tile");
		for (; Walk2D.walking(ann); sim.turns(1)) { double[] b = ann.hitRect(); check(b[1] >= 96 - 0.01 && b[3] <= 208.01 && !(b[0] < 176 - 0.01 && b[2] > 160.01 && b[1] < 160 - 0.01 && b[3] > 144.01), "tiles and floor: " + ann.x + "," + ann.y); }
		at(ann, 280, 152, "tiles and floor");
		// (past the layer the floor alone says where: the ground goes as far as the floor)
		msg(sim, "create tileLayer2D \"Small\" with tileset2D \"T\" size 4,4");
		msg(sim, "delete tileLayer2D \"R\"");
		msg(sim, "set the tile of cell 0,0 of tileLayer2D \"Small\" to 1");
		msg(sim, "walk2D sprite \"Ann\" to 24,152");
		check(Walk2D.wayOf(ann) != null, "past the layer");
		for (; Walk2D.walking(ann); sim.turns(1)) { double[] b = ann.hitRect(); check(b[1] >= 96 - 0.01 && b[3] <= 208.01, "on the floor past the layer: " + ann.x + "," + ann.y); }
		at(ann, 24, 152, "past the layer");
		msg(sim, "walk2D sprite \"Ann\" to 280,152");
		for (; Walk2D.walking(ann); ) sim.turns(1);
		msg(sim, "delete tileLayer2D \"Small\"");

		// obstacles: a button, a field, a turned shape, a line; hidden ones are not in the way
		msg(sim, "set the rect of shape \"Floor\" to 0,0,400,300");
		String[][] stones = {
			{"button", "create button \"O\"", "set the rect of button \"O\" to 180,120,220,180"},
			{"field", "create field \"O\"", "set the rect of field \"O\" to 180,120,220,180"},
			{"shape", "create shape \"O\"", "set the rect of shape \"O\" to 190,60,210,240", "set the rotation of shape \"O\" to 45"},
			{"shape", "create shape \"O\"", "set the kind of shape \"O\" to \"line\"", "set the rect of shape \"O\" to 150,50,250,250", "set the strokeWidth of shape \"O\" to 4"}};
		for (String[] o : stones) {
			String what = o[0] + " \"O\"", told = o[0] + " " + o[o.length - 1];
			for (int i = 1; i < o.length; i++) msg(sim, o[i]);
			msg(sim, "set the loc of sprite \"Ann\" to 60,150");
			msg(sim, "walk2D sprite \"Ann\" to 340,150");
			check(Walk2D.wayOf(ann).length == 2, told + ": in nobody's way yet");
			msg(sim, "set the obstacle of " + what + " to true");
			check(fn(sim, "the obstacle of " + what).equals("true"), told);
			OObject p = WalkParts.obstacles(here).get(0);
			java.awt.geom.Area solid;
			if (p instanceof OShape s && s.kind.equals("line")) solid = new java.awt.geom.Area(new java.awt.BasicStroke(4, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_MITER).createStrokedShape(new java.awt.geom.Line2D.Double(150, 50, 250, 250)));
			else {
				solid = new java.awt.geom.Area(new java.awt.Rectangle(p.left, p.top, p.width, p.height));
				if (p instanceof OShape s) solid.transform(java.awt.geom.AffineTransform.getRotateInstance(Math.toRadians(s.rotation), p.left + p.width / 2.0, p.top + p.height / 2.0));
			}
			for (int n = 0; Walk2D.walking(ann); n++) {
				sim.turns(1); check(n < 20000, told + ": still walking");
				double[] b = ann.hitRect();
				check(!solid.intersects(b[0] + 0.02, b[1] + 0.02, b[2] - b[0] - 0.04, b[3] - b[1] - 0.04), told + ": into it at " + ann.x + "," + ann.y);
			}
			at(ann, 340, 150, told);
			msg(sim, "walk2D sprite \"Ann\" to 60,150");
			check(Walk2D.wayOf(ann).length > 2, told + ": round it");
			msg(sim, "hide " + what);
			msg(sim, "set the loc of sprite \"Ann\" to 340,150");
			msg(sim, "walk2D sprite \"Ann\" to 60,150");
			check(Walk2D.wayOf(ann).length == 2, told + ": hidden, not in the way");
			msg(sim, "delete " + what);
		}

		// kept with the part: a copy, saved and opened again (saved() reads them)
		msg(sim, "create shape \"Keep\"");
		OShape keep = here.shapeList.get(here.shapeList.size() - 1);
		keep.setTopLeft(350, 10); keep.setSize(20, 20);
		keep.walkable = keep.obstacle = true; // (undo: AuthoringUndoTest)
		OShape twin = keep.duplicate();
		check(twin.walkable && twin.obstacle, "a copy has them too");
		for (String kind : new String[] {"button", "field"}) { msg(sim, "create " + kind + " \"Keep\""); msg(sim, "set the obstacle of " + kind + " \"Keep\" to true"); }
		msg(sim, "put the id of this card into gSaw");
		check(global1(sim, "gSaw").equals(room), "the same card");
		keptRoom = room;
		CorePlayerTest.msg(sim, "go to " + card);
		check(HZ.stack().curCard == cd, "back");
		check(fn(sim, "the walkCell of this card").equals("16"), "the other card has no floor");
	}
	private static String keptRoom;

	/** Two hundred that follow one on a map of 64 x 64: a step of the game with their walking within a frame (16.7 ms) */
	private static void hundreds(PlayerSim sim, OCard cd, String card) throws Exception {
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OCard here = HZ.stack().curCard;
		msg(sim, "create tileLayer2D \"Big\" with tileset2D \"T\" size 64,64");
		OTileLayer l = here.tileLayers.get(0);
		java.util.Random r = new java.util.Random(5);
		for (int k = 0; k < l.cells.length; k++) { int c = k % 64, y = k / 64; l.cells[k] = c == 0 || y == 0 || c == 63 || y == 63 || (c % 16 == 0 || y % 16 == 0) && r.nextInt(6) != 0 ? 1 : 0; }
		l.revision++;
		List<OSprite> all = new ArrayList<>();
		msg(sim, "create sprite \"Prey\"");
		OSprite prey = sprite("Prey");
		prey.setProperty("width", "12"); prey.setProperty("height", "12"); prey.setProperty("loc", "520,520"); prey.setProperty("walkspeed", "150");
		msg(sim, "create sprite \"E\"");
		sprite("E").setProperty("width", "12"); sprite("E").setProperty("height", "12");
		msg(sim, "create template2D \"E\" from sprite \"E\"");
		for (int k = 0; k < 200; k++) {
			msg(sim, "spawn sprite from template2D \"E\" at " + (24 + 16 * (k % 14)) + "," + (24 + 16 * (k / 15)));
			all.add(here.sprites.get(here.sprites.size() - 1));
		}
		for (OSprite s : all) Walk2D.start(s, null, null, null, prey, 0);
		Walk2D.start(prey, new double[] {900, 900}, null, null, null, 0);
		check(Walk2D.count() == 201, "they walk: " + Walk2D.count());
		run(sim, 1000); // (warm)
		List<Double> took = new ArrayList<>();
		java.util.Random go = new java.util.Random(9);
		for (int k = 0; k < 400; k++) {
			if (k % 60 == 0) { // (it goes somewhere else; a tile changes under them)
				Walk2D.start(prey, new double[] {100 + go.nextInt(800), 100 + go.nextInt(800)}, null, null, null, 0);
				for (OSprite s : all) if (!Walk2D.walking(s)) Walk2D.start(s, null, null, null, prey, 0);
			}
			if (k % 100 == 50) { l.cells[64 * 32 + 5 + k / 100] ^= 1; l.revision++; }
			sim.turns(1);
			long t = System.nanoTime();
			Walk2D.step(here, 0.0167); // (a frame further each time, whatever the loop does)
			took.add((System.nanoTime() - t) / 1e6);
		}
		java.util.Collections.sort(took);
		System.out.printf("200 that follow one on 64 x 64: a step median %.2f ms, 99%% %.2f ms, worst %.2f ms%n", took.get(200), took.get(396), took.get(399));
		check(took.get(396) < 16.7, "within a frame: " + took.get(396));
		long gone = all.stream().filter(s -> inCell(l, s)).count();
		check(gone == 0, gone + " of them in a wall");

		// a door that shuts before many with ways of their own: more than one step searches for; none walks into it meanwhile
		for (int k = 0; k < l.cells.length; k++) { int c = k % 64, y = k / 64; l.cells[k] = c == 0 || y == 0 || c == 63 || y == 63 || c == 32 && y != 8 ? 1 : 0; }
		l.revision++;
		int n = 0;
		for (OSprite s : all) { s.setProperty("loc", (24 + 16 * (n % 28)) + "," + (24 + 16 * (n / 28 * 2))); s.setProperty("walkspeed", "400"); n++; }
		n = 0;
		for (OSprite s : all) { Walk2D.start(s, new double[] {560 + n % 20 * 16, 300 + n / 20 * 40}, null, null, null, 0); n++; }
		for (int k = 0; k < 20; k++) Walk2D.step(here, 0.0167);
		l.cells[8 * 64 + 32] = 1;
		l.revision++;
		java.util.Set<OSprite> inside = new java.util.HashSet<>();
		for (OSprite s : all) if (overDoor(s)) inside.add(s);
		long from = PathGrid2D.looked;
		Walk2D.step(here, 0.0167);
		long first = PathGrid2D.looked - from;
		int steps = 1;
		for (long was = -1; was != PathGrid2D.looked && steps < 60; steps++) {
			was = PathGrid2D.looked;
			for (OSprite s : all) check(!overDoor(s) || inside.contains(s), "into the shut door at " + s.x + "," + s.y + " in step " + steps);
			Walk2D.step(here, 0.0167);
		}
		check(first > 0 && first < 2 * Walk2D.WORK && steps > 3, "shared out among steps: " + first + " places in the first, " + steps + " steps");
		CorePlayerTest.msg(sim, "go to " + card);
		run(sim, 50);
		check(SpriteLayer.spawnedCount() == 0, "the spawned ones are gone with the card");
		run(sim, 50);
	}
	private static boolean overDoor(OSprite s) { double[] b = s.hitRect(); return b[0] < 528 - 0.01 && b[2] > 512 + 0.01 && b[1] < 144 - 0.01 && b[3] > 128 + 0.01; }
	private static boolean inCell(OTileLayer l, OSprite s) {
		double[] b = s.hitRect();
		for (int r = (int) Math.floor((b[1] + 0.01) / 16); r <= (int) Math.floor((b[3] - 0.01) / 16); r++)
			for (int c = (int) Math.floor((b[0] + 0.01) / 16); c <= (int) Math.floor((b[2] - 0.01) / 16); c++) if ((l.cells[r * 64 + c] & OTileLayer.TILE) == 1 && r != 32) return true;
		return false;
	}

	/** §6: kept, only what is not as at first; opened again */
	private static void saved(PlayerSim sim, OStack stack, Path folder, String card) throws Exception {
		msg(sim, "set the walkSpeed of sprite \"Cat\" to 72.5");
		msg(sim, "set the walkWays of sprite \"Cat\" to 4");
		msg(sim, "set the obstacle of sprite \"Door\" to true");
		msg(sim, "set the walkCell of this card to 24");
		msg(sim, "set the walkAnimation of sprite \"Cat\" to \"walk-*\"");
		msg(sim, "set the idleAnimation of sprite \"Cat\" to \"idle-down\"");
		msg(sim, "create template2D \"Walker\" from sprite \"Cat\"");
		stack.changed = true;
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		StringBuilder all = new StringBuilder();
		try (java.util.stream.Stream<Path> f = Files.walk(folder)) { for (Path p : (Iterable<Path>) f.filter(q -> q.toString().endsWith(".xml"))::iterator) all.append(Files.readString(p, StandardCharsets.UTF_8)); }
		String x = all.toString();
		check(x.contains("walkSpeed=\"72.5\"") && x.contains("walkWays=\"4\"") && x.contains("obstacle=\"true\"") && x.contains("walkCell=\"24\""), "written");
		check(x.contains("walkAnimation=\"walk-*\"") && x.contains("idleAnimation=\"idle-down\"") && !x.contains("Animation=\"\""), "its animations too");
		check(x.contains("walkable=\"true\"") && x.split("<obstacle>true</obstacle>", -1).length == 3 && !x.contains("walkable=\"false\"") && !x.contains("<obstacle>false"), "the parts' too");
		check(!x.contains("walkSpeed=\"100\"") && !x.contains("walkWays=\"free\"") && !x.contains("obstacle=\"false\""), "only what is not as at first");
		Walk2D.clear();
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go to " + keptRoom);
		check(fn(again, "the walkable of shape \"Keep\"").equals("true") && fn(again, "the obstacle of shape \"Keep\"").equals("true") && fn(again, "the obstacle of shape \"Floor\"").equals("false")
			&& fn(again, "the obstacle of button \"Keep\"").equals("true") && fn(again, "the obstacle of field \"Keep\"").equals("true") && fn(again, "the walkCell of this card").equals("8"), "the parts read again");
		CorePlayerTest.msg(again, "go to " + card);
		check(fn(again, "the walkSpeed of sprite \"Cat\"").equals("72.5") && fn(again, "the walkWays of sprite \"Cat\"").equals("4") && fn(again, "the obstacle of sprite \"Door\"").equals("true")
			&& fn(again, "the walkCell of this card").equals("24") && fn(again, "the walkCost of tile 4 of tileset2D \"T\"").equals("0"), "read again");
		msg(again, "spawn sprite \"W\" from template2D \"Walker\" at 40,40");
		check(fn(again, "the walkWays of sprite \"W\"").equals("4") && fn(again, "the walkSpeed of sprite \"W\"").equals("72.5"), "a template has them too");
		check(fn(again, "the walkAnimation of sprite \"Cat\"").equals("walk-*") && fn(again, "the idleAnimation of sprite \"W\"").equals("idle-down"), "the animations read again, and in a template");
		msg(again, "set the loc of sprite \"Cat\" to 40,40");
		msg(again, "walk2D sprite \"Cat\" to cell 5,2");
		untilStill(again, sprite("Cat"), 3000);
		check(sprite("Cat").x == 88 && sprite("Cat").y == 40, "and it walks: " + sprite("Cat").x + "," + sprite("Cat").y);
		Walk2D.clear();
	}
}
