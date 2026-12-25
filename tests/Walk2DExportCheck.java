import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * The walk2D checks of the Godot export (PATHFINDING-2D-SPEC-ja.md §10), HyperZebra's side: a stack with a maze of tiles, a
 * card without tiles whose parts are in the way and one whose shapes are the floor, played by tests/data/walk2d/steps.txt as
 * the tweens are ({@link TweenExportCheck#play}); in Godot tests/data/godot/tween.gd plays the same steps on the exported
 * project. Every point of every way has to be the same.
 * <pre>
 * Walk2DExportCheck make &lt;stack folder.hzb&gt; [steps.txt]   (with the steps: for OpenXTalk, cellPath and cellReach of them handlers
 *     of the stack's script)
 * Walk2DExportCheck play &lt;stack folder.hzb&gt; &lt;steps.txt&gt;
 * Walk2DExportCheck compare &lt;play output&gt; &lt;Godot's output&gt;   exit 1 when anything differs
 * Walk2DExportCheck steps &lt;steps.txt&gt; &lt;stack.oxtstack&gt; &lt;log.txt&gt;   the OpenXTalk script that plays the converted stack: the
 *     cells of cellPath and cellReach, their errors, and whether each script compiles
 * Walk2DExportCheck compare-oxt &lt;play output&gt; &lt;OpenXTalk's output&gt;
 * </pre>
 * tools/godot/walk2d.sh runs them (GodotInteropTest too), tools/oxt-export/walk2d-check.sh the OpenXTalk ones.
 */
public class Walk2DExportCheck {
	private static PlayerSim sim;

	public static void main(String[] a) throws Exception {
		switch (a[0]) {
			case "make": make(Path.of(a[1]), a.length > 2 ? Files.readAllLines(Path.of(a[2])) : List.of()); break;
			case "steps": System.out.println(driver(Files.readAllLines(Path.of(a[1])), a[2], a[3])); break;
			case "compare-oxt": {
				List<String> oxt = Files.readAllLines(Path.of(a[2])), lines = TweenExportCheck.values(oxt), hz = new java.util.ArrayList<>();
				for (String l : TweenExportCheck.values(Files.readAllLines(Path.of(a[1])))) // (the steps OpenXTalk takes)
					if (lines.stream().anyMatch(o -> o.split(" \\| ", 2)[0].equals(l.split(" \\| ", 2)[0]))) hz.add(l);
				List<String> bad = new java.util.ArrayList<>(TweenExportCheck.compare(plain(hz), plain(lines)));
				for (String l : oxt) if (l.startsWith("ERROR")) bad.add(l);
				bad.forEach(System.out::println);
				System.out.println(bad.isEmpty() && lines.size() >= 9 ? "CELLS SAME (" + lines.size() + " values)" : "CELLS DIFFER (" + bad.size() + ", " + lines.size() + " values)");
				System.exit(bad.isEmpty() && lines.size() >= 9 ? 0 : 1);
			}
			case "play": for (String l : TweenExportCheck.play(Path.of(a[1]), Path.of(a[2]), List.of())) System.out.println(l); break;
			case "compare": {
				List<String> hz = Files.readAllLines(Path.of(a[1]));
				List<String> bad = TweenExportCheck.compare(hz, Files.readAllLines(Path.of(a[2])));
				bad.forEach(System.out::println);
				System.out.println(bad.isEmpty() ? "WALKS SAME (" + TweenExportCheck.values(hz).size() + " values)" : "WALKS DIFFER (" + bad.size() + ")");
				System.exit(bad.isEmpty() ? 0 : 1);
			}
			default: throw new IllegalArgumentException(a[0]);
		}
		System.exit(0);
	}

	private static void msg(String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase(Locale.ROOT).contains("error")) throw new AssertionError(line + " → " + sim.posts.get(i));
	}
	private static void msgs(String... lines) { for (String l : lines) msg(l); }
	private static String script(String name) throws Exception {
		return Files.readString(Path.of(System.getProperty("hz.root", "."), "tests/data/walk2d", name), StandardCharsets.UTF_8).stripTrailing();
	}
	/** The card shown now: its name, its sprites (they walk with a box of 12 by 12), its script */
	private static void card(String name, String script) throws Exception {
		msg("set the name of this card to \"" + name + "\"");
		for (String s : new String[] {"Cat", "Hero"}) {
			msg("create sprite \"" + s + "\"");
			msg("set the width of sprite \"" + s + "\" to 12");
			msg("set the height of sprite \"" + s + "\" to 12");
		}
		msg("set the stepRate of this card to 60");
		if (script != null) HZ.stack().curCard.setScript(script(script));
	}
	private static void newCard() { msg("doMenu \"New Background\""); CorePlayerTest.msg(sim, "set the editBkgnd to false"); }
	private static void shape(String name, String kind, String rect, String... more) {
		msgs("create shape \"" + name + "\"", "set the kind of card shape \"" + name + "\" to \"" + kind + "\"", "set the rect of card shape \"" + name + "\" to " + rect);
		for (String m : more) msg("set the " + m.replaceFirst(" to ", " of card shape \"" + name.replace("$", "\\$") + "\" to "));
	}
	static void clip(OStack stack, String name, int id) throws Exception {
		BufferedImage p = new BufferedImage(12, 12, BufferedImage.TYPE_INT_ARGB);
		ByteArrayOutputStream png = new ByteArrayOutputStream(), b = new ByteArrayOutputStream();
		javax.imageio.ImageIO.write(p, "png", png);
		DataOutputStream d = new DataOutputStream(b);
		for (int v : new int[] {FrameAnimation.MAGIC, 12, 12, 2, 0, 0}) d.writeInt(v);
		for (int i = 0; i < 2; i++) { d.writeInt(100); d.writeInt(png.size()); d.write(png.toByteArray()); }
		MediaImport.addAnimation(stack.rsrc, name, b.toByteArray(), id);
	}

	/** The steps OpenXTalk has the words for: the line's number, its expression (null: the maps by chance, then how many) */
	private static List<String[]> cells(List<String> lines) {
		List<String[]> out = new java.util.ArrayList<>();
		for (int i = 0; i < lines.size(); i++) {
			String l = lines.get(i).strip();
			if (l.startsWith("do someBoards ")) out.add(new String[] {Integer.toString(i + 2), null, l.substring(14)});
			else if (l.startsWith("show cell")) out.add(new String[] {Integer.toString(i + 1), l.substring(5)});
			else if (l.startsWith("do get cell")) out.add(new String[] {Integer.toString(i + 2), l.substring(7)});
		}
		return out;
	}
	/** Without the case and the expression: OpenXTalk's output has the line's number and the value */
	private static List<String> plain(List<String> lines) {
		return lines.stream().map(l -> { String[] p = l.split(" \\| ", 3); return p.length < 3 ? l : p[0] + " | | " + p[2]; }).toList();
	}
	private static String driver(List<String> lines, String stack, String log) {
		StringBuilder b = new StringBuilder("script \"hzWalkCheck\"\non startup\n  global gOut, gSaw\n  try\n    go stack \"" + stack + "\"\n    wait 100 milliseconds with messages\n"
			+ "    hzCompiles the long id of this stack\n    repeat with c = 1 to the number of cards\n      hzCompiles the long id of card c\n"
			+ "      repeat with k = 1 to the number of controls of card c\n        hzCompiles the long id of control k of card c\n      end repeat\n    end repeat\n    go card \"Boards\"\n");
		for (String[] s : cells(lines)) {
			b.append("    put empty into gOut\n    try\n");
			if (s[1] == null) b.append("      send \"someBoards ").append(s[2]).append("\" to this card\n      put gSaw into gOut\n");
			else b.append("      send \"hzCheck").append(s[0]).append("\" to this card\n");
			b.append("    catch tError\n      put tError into gOut\n    end try\n    replace return with \" / \" in gOut\n    hzLog \"").append(s[0]).append(" SHOW | | \" & gOut\n");
		}
		return b.append("    hzLog \"END\"\n  catch tError\n    hzLog \"ERROR \" & tError\n  end try\n  quit 0\nend startup\n"
			+ "on hzCompiles pObject\n  put the script of pObject into tScript\n  if tScript is empty then exit hzCompiles\n  set the script of pObject to tScript\n"
			+ "  put the result into tWhy\n  if tWhy is not empty then hzLog \"ERROR does not compile: \" & pObject & \": \" & tWhy\nend hzCompiles\n"
			+ "on hzLog pText\n  put pText & return after URL \"file:" + log + "\"\nend hzLog").toString();
	}

	static void make(Path folder, List<String> oxt) throws Exception {
		Path blank = Files.createTempDirectory("hz-walk-blank").resolve("Blank.hzb");
		if (!PlayerSaving.newStack(blank.toFile(), 512, 342, null)) throw new AssertionError("no new stack");
		NavigationTest.copyDir(HzMigrate.unzipped(blank.toFile()).toPath(), folder);
		sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();

		// tiles: walls, platforms, a floor that costs three times as much and one half as much, one nobody walks on; a second
		// layer with bigger tiles that begins somewhere else
		card("Maze", "maze.ht");
		BufferedImage pic = new BufferedImage(96, 16, BufferedImage.TYPE_INT_ARGB);
		for (int x = 0; x < 96; x++) for (int y = 0; y < 16; y++) pic.setRGB(x, y, 0xFF000000 | x * 40503);
		MediaImport.addIcon(stack.rsrc, "Tiles", pic, 5000);
		int id = 5200;
		for (String n : new String[] {"walk-up", "walk-down", "walk-left", "walk-right", "idle-down", "idle-left", "idle-right"}) clip(stack, n, id++);
		SpriteLayer.forget(stack);
		msgs("create tileset2D \"T\" from picture \"Tiles\" with size 16,16", "create tileset2D \"Big\" from picture \"Tiles\" with size 24,16",
			"create tileLayer2D \"G\" with tileset2D \"T\" size 20,12", "create tileLayer2D \"H\" with tileset2D \"Big\" size 3,2",
			"set the solid of tile 1 of tileset2D \"T\" to true", "set the platform of tile 2 of tileset2D \"T\" to true",
			"set the walkCost of tile 3 of tileset2D \"T\" to 3", "set the walkCost of tile 4 of tileset2D \"T\" to 0",
			"set the walkCost of tile 5 of tileset2D \"T\" to 0.35", "set the solid of tile 2 of tileset2D \"Big\" to true",
			"set the origin of tileLayer2D \"H\" to 250,112", "set the tile of cell 1,0 of tileLayer2D \"H\" to 2");
		String[] map = {
			"####################",
			"#........#.........#",
			"#...mm...#....--...#",
			"#...mm...#.........#",
			"#........#..oooooo.#",
			"#..--....#..o...~..#",
			"#...........o...~..#",
			"#........#..o...~..#",
			"#..mm.#..#..o......#",
			"#.....#....mmm.....#",
			"#.....#..#.........#",
			"####################"};
		msgs("global gMap", "put empty into gMap");
		for (String line : map) msg("put \"" + line + "\" & return after gMap");
		msgs("set the cells of tileLayer2D \"G\" to tileMapFromText(gMap, \"#=1,-=2,m=3,~=4,o=5\")", "create sprite \"Stone\"", "create sprite \"Gone\"",
			"set the width of sprite \"Stone\" to 16", "set the height of sprite \"Stone\" to 16");

		// no tiles: the parts in the way, outlines of every kind
		newCard();
		card("Open", "open.ht");
		msgs("create card button \"B\"", "set the rect of card button \"B\" to 160,135,240,165", "set the obstacle of card button \"B\" to true",
			"create card field \"F\"", "set the rect of card field \"F\" to 300,40,420,90", "set the obstacle of card field \"F\" to true");
		shape("Wall", "line", "100,200,360,230", "strokeWidth to 5", "obstacle to true");
		shape("Star", "polygon", "400,120,480,200", "path to \"M40 0 L55 30 L80 40 L55 50 L40 80 L25 50 L0 40 L25 30 Z\"", "rotation to 17", "obstacle to true");
		shape("Wave", "line", "20,250,140,310", "path to \"M0 30 Q30 -20 60 30 T120 30\"", "fill to \"\"", "strokeWidth to 8", "obstacle to true");
		shape("Arc", "polygon", "240,260,320,320", "path to \"M0 60 A40 30 0 1 1 80 60 C70 20 10 20 0 60 Z\"", "obstacle to true");
		shape("Round", "rectangle", "60,90,120,150", "radius to 18", "rotation to 33.3", "obstacle to true");

		// shapes to walk on
		newCard();
		card("Floor", "floor.ht");
		shape("Ell", "polygon", "20,20,320,300", "path to \"M0 0 L80 0 L80 200 L300 200 L300 280 L0 280 Z\"", "walkable to true");
		shape("Egg", "ellipse", "240,90,420,250", "rotation to 20", "walkable to true", "visible to false");
		shape("Hex", "regularPolygon", "380,30,500,130", "sides to 7", "walkable to true");
		shape("Lane", "rectangle", "300,230,500,330", "radius to 40", "walkable to true");
		shape("Pond", "ellipse", "330,140,380,190", "obstacle to true");

		// tiles and shapes to walk on that go past them
		newCard();
		card("Shore", "floor.ht");
		shape("Land", "polygon", "20,30,420,300", "path to \"M0 0 L400 0 L400 270 L0 270 Z M120 100 L120 180 L260 180 L260 100 Z\"", "walkable to true", "visible to false");
		msgs("create tileLayer2D \"Pier\" with tileset2D \"T\" size 6,5", "set the origin of tileLayer2D \"Pier\" to 203,37",
			"set the tile of cells 1,1 to 1,4 of tileLayer2D \"Pier\" to 1", "set the tile of cells 3,0 to 5,2 of tileLayer2D \"Pier\" to 3");

		newCard();
		card("Boards", null);
		StringBuilder own = new StringBuilder(script("stack.ht"));
		for (String[] s : cells(oxt)) if (s[1] != null) own.append("\n\non hzCheck").append(s[0]).append("\n  global gOut\n  put ").append(s[1]).append(" into gOut\nend hzCheck").append(s[0]);
		stack.setScript(own.toString());
		msgs("go card \"Boards\"", "choose browse tool");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		if (!stack.saveXML.saveStackNow()) throw new AssertionError("not saved");
		System.out.println("made " + folder);
	}
}
