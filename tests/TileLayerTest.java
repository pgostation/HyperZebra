import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Tile layers (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3, stage 1) in the player's loop (PlayerSim), on a stack of level hz1:
 * create tileset2D from an icon and tileLayer2D with it; its properties (tileCount, columns, size, tileset); cells set one
 * and a range, read back (flips kept), the cells as CSV and tileMapFromText; tile properties (solid, platform, type, frames,
 * a custom one); drawn in the card window under a sprite (and moved by the layer's scroll); an animated tile turns; the
 * functions tileAt, tileTypeAt, solidAt, cellAt, cellRect; a tileCollide sprite falls onto solid ground and stops at a wall
 * (tileContacts, its velocity 0 on that side), lands on a platform from above and goes up through it, and is told
 * spriteHitTile for a typed tile once; saved (tilesets2d, tilelayer, needs tiles, the git text form) and read back; delete;
 * in a HyperCard stack (hc2) tile and cell are still plain words.
 */
public class TileLayerTest {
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
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	private static int rgb(PlayerSim sim, int x, int y) { sim.turns(3); return sim.image.getRGB(x, y) & 0xFFFFFF; }
	private static double num(PlayerSim sim, String e) { return Double.parseDouble(fn(sim, e)); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-tiles");
		Path folder = dir.resolve("Tiles.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		check(stack.compat() == StackCompat.HZ1, "the probe stack is hz1: " + stack.compat());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");

		// the tileset's picture: four 8 x 8 tiles in a row (red, green, blue, yellow)
		BufferedImage pic = new BufferedImage(32, 8, BufferedImage.TYPE_INT_ARGB);
		int[] colours = {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00};
		for (int x = 0; x < 32; x++) for (int y = 0; y < 8; y++) pic.setRGB(x, y, colours[x / 8]);
		MediaImport.addIcon(stack.rsrc, "Tiles", pic, 5000);
		SpriteLayer.forget(stack);

		// made
		msg(sim, "create tileset2D \"T\" from picture \"Tiles\" with size 8,8");
		check(fn(sim, "it").equals("tileset2D id 1"), "it: " + fn(sim, "it"));
		check(fn(sim, "the tileCount of tileset2D \"T\"").equals("4") && fn(sim, "the columns of tileset2D 1").equals("4"), "tileCount and columns");
		check(fn(sim, "the tileSize of tileset2D id 1").equals("8,8"), "tileSize");
		msg(sim, "create tileLayer2D \"G\" with tileset2D \"T\" size 40,30");
		check(fn(sim, "it").startsWith("card tileLayer2D id "), "it: " + fn(sim, "it"));
		check(fn(sim, "the size of tileLayer2D \"G\"").equals("40,30") && fn(sim, "the tileset of tileLayer2D \"G\"").equals("T"), "size and tileset: " + fn(sim, "the tileset of tileLayer2D \"G\""));
		msg(sim, "put it into tLayer");
		check(fn(sim, "the name of tLayer").equals("G"), "it names the layer");

		// cells
		msg(sim, "set the tile of cells 0,20 to 39,20 of tileLayer2D \"G\" to 1"); // the ground (y 160-168)
		msg(sim, "set the tile of cells 35,17 to 35,19 of tileLayer2D \"G\" to 1"); // a wall (x 280-288)
		msg(sim, "set the tile of cells 10,15 to 14,15 of tileLayer2D \"G\" to 2"); // a platform (x 80-120, y 120-128)
		msg(sim, "put 30 into c");
		msg(sim, "set the tile of cell c,19 of tileLayer2D \"G\" to 3"); // a coin (x 240-248, y 152-160)
		msg(sim, "set the tile of cell 5,5 of tileLayer2D \"G\" to 4"); // animated (x 40-48, y 40-48)
		check(fn(sim, "the tile of cell 3,20 of tileLayer2D \"G\"").equals("1"), "a cell read");
		check(fn(sim, "the tile of cells 34,20 to 36,20 of tileLayer2D \"G\"").equals("1,1,1"), "a range read as CSV");
		msg(sim, "set the tile of cell 1,1 of tileLayer2D \"G\" to 2147483650"); // tile 2 flipped across
		check(fn(sim, "the tile of cell 1,1 of tileLayer2D \"G\"").equals("2147483650"), "flips kept: " + fn(sim, "the tile of cell 1,1 of tileLayer2D \"G\""));
		check(fn(sim, "line 21 of the cells of tileLayer2D \"G\"").startsWith("1,1,1,1"), "the cells as CSV");
		msg(sim, "set the tile of cell 1,1 of tileLayer2D \"G\" to 0");
		{ String e = error(sim, "set the tile of cell 40,0 of tileLayer2D \"G\" to 1"); check(e.contains("cell"), "out of the layer: " + e); }

		// tile properties
		msg(sim, "set the solid of tile 1 of tileset2D \"T\" to true");
		msg(sim, "set the platform of tile 2 of tileset2D \"T\" to true");
		msg(sim, "set the type of tile 3 of tileset2D \"T\" to \"coin\"");
		msg(sim, "set the uWorth of tile 3 of tileset2D \"T\" to 10");
		msg(sim, "set the frames of tile 4 of tileset2D \"T\" to \"4,1\"");
		msg(sim, "set the rate of tile 4 of tileset2D \"T\" to 10");
		check(fn(sim, "the solid of tile 1 of tileset2D \"T\"").equals("true") && fn(sim, "the solid of tile 2 of tileset2D \"T\"").equals("false"), "solid");
		check(fn(sim, "the uWorth of tile 3 of tileset2D \"T\"").equals("10"), "a custom tile property");
		check(fn(sim, "the type of cell 30,19 of tileLayer2D \"G\"").equals("coin"), "a cell's type");
		check(fn(sim, "the platform of cell 10,15 of tileLayer2D \"G\"").equals("true") && fn(sim, "the platform of cell 3,20 of tileLayer2D \"G\"").equals("false"),
			"a cell's platform (not the platform function): " + fn(sim, "the platform of cell 10,15 of tileLayer2D \"G\""));

		// the functions
		check(fn(sim, "tileAt(4, 164)").equals("1") && fn(sim, "tileAt(\"4,164\")").equals("1"), "tileAt");
		check(fn(sim, "solidAt(4, 164)").equals("true") && fn(sim, "solidAt(4, 100)").equals("false"), "solidAt");
		check(fn(sim, "tileTypeAt(244, 156)").equals("coin"), "tileTypeAt");
		check(fn(sim, "cellAt(4, 164)").equals("0,20") && fn(sim, "cellAt(4, 164, \"G\")").equals("0,20"), "cellAt");
		check(fn(sim, "cellRect(0, 20)").equals("0,160,8,168"), "cellRect: " + fn(sim, "cellRect(0, 20)"));
		check(fn(sim, "tileMapFromText(\"#-\" & return & \"o#\", \"#=1,-=2,o=3\")").equals("1,2\n3,1".replace("\n", " ")) || fn(sim, "line 2 of tileMapFromText(\"#-\" & return & \"o#\", \"#=1,-=2,o=3\")").equals("3,1"), "tileMapFromText");

		// drawn
		check(rgb(sim, 4, 164) == 0xFF0000, "the ground drawn: " + Integer.toHexString(rgb(sim, 4, 164)));
		check(rgb(sim, 84, 124) == 0x00FF00 && rgb(sim, 244, 156) == 0x0000FF, "the platform and the coin drawn");
		java.util.Set<Integer> seen = new java.util.HashSet<>();
		msg(sim, "create sprite \"Tick\""); // (a sprite of its own makes the loop run; the animated tile does too)
		for (int i = 0; i < 12; i++) { run(sim, 40_000_000L); seen.add(rgb(sim, 44, 44)); }
		check(seen.contains(0xFFFF00) && seen.contains(0xFF0000), "the animated tile turns: " + seen);
		msg(sim, "delete sprite \"Tick\"");
		msg(sim, "set the spriteScroll of this card to 8,0");
		check(rgb(sim, 236, 156) == 0x0000FF, "the layer's scroll moves it");
		msg(sim, "set the spriteScroll of this card to 0,0");

		// collisions
		HZ.stack().curCard.setScript("on spriteHitTile kind, c, r, layer\n  global gHit\n  put kind & \",\" & c & \",\" & r & \",\" & layer & \";\" after gHit\nend spriteHitTile");
		msg(sim, "create sprite \"Hero\"");
		msg(sim, "set the fill of sprite \"Hero\" to 255,255,255");
		msg(sim, "set the width of sprite \"Hero\" to 6");
		msg(sim, "set the height of sprite \"Hero\" to 6");
		msg(sim, "set the loc of sprite \"Hero\" to 200,100");
		msg(sim, "set the tileCollide of sprite \"Hero\" to solid");
		check(fn(sim, "the tileCollide of sprite \"Hero\"").equals("solid"), "tileCollide");
		msg(sim, "set the velocity of sprite \"Hero\" to 0,120");
		run(sim, 1_000_000_000L);
		check(fn(sim, "the loc of sprite \"Hero\"").equals("200,157"), "stands on the ground: " + fn(sim, "the loc of sprite \"Hero\""));
		check(fn(sim, "the tileContacts of sprite \"Hero\"").equals("bottom") && fn(sim, "the velocity of sprite \"Hero\"").equals("0,0"), "contacts and velocity: " + fn(sim, "the tileContacts of sprite \"Hero\"") + " " + fn(sim, "the velocity of sprite \"Hero\""));
		msg(sim, "put empty into gHit");
		msg(sim, "set the velocity of sprite \"Hero\" to 100,0");
		run(sim, 1_500_000_000L);
		check(fn(sim, "the loc of sprite \"Hero\"").equals("277,157"), "stops at the wall: " + fn(sim, "the loc of sprite \"Hero\""));
		check(fn(sim, "the tileContacts of sprite \"Hero\"").equals("right,bottom"), "against the wall: " + fn(sim, "the tileContacts of sprite \"Hero\""));
		check(fn(sim, "gHit").equals("coin,30,19,G;"), "spriteHitTile once: " + fn(sim, "gHit"));
		msg(sim, "set the loc of sprite \"Hero\" to 100,100");
		msg(sim, "set the velocity of sprite \"Hero\" to 0,120");
		run(sim, 500_000_000L);
		check(num(sim, "item 2 of the loc of sprite \"Hero\"") == 117, "lands on the platform: " + fn(sim, "the loc of sprite \"Hero\""));
		msg(sim, "set the loc of sprite \"Hero\" to 100,140");
		msg(sim, "set the velocity of sprite \"Hero\" to 0,-120");
		run(sim, 500_000_000L);
		check(num(sim, "item 2 of the loc of sprite \"Hero\"") < 110, "goes up through the platform: " + fn(sim, "the loc of sprite \"Hero\""));
		// a copy and one made from its template stand on the ground as it does (tileCollide goes with them)
		msg(sim, "set the loc of sprite \"Hero\" to 200,100");
		msg(sim, "set the velocity of sprite \"Hero\" to 0,0");
		msg(sim, "duplicate sprite \"Hero\"");
		msg(sim, "set the name of it to \"Twin\"");
		msg(sim, "create template2D \"Heroes\" from sprite \"Hero\"");
		msg(sim, "spawn sprite \"Third\" from template2D \"Heroes\" at 180,100");
		for (String who : new String[] {"Twin", "Third"}) msg(sim, "set the velocity of sprite \"" + who + "\" to 0,120");
		run(sim, 1_000_000_000L);
		for (String who : new String[] {"Twin", "Third"}) check(num(sim, "item 2 of the loc of sprite \"" + who + "\"") == 157, who + " stands on the ground: " + fn(sim, "the loc of sprite \"" + who + "\""));
		msg(sim, "delete sprite \"Twin\"");
		msg(sim, "delete sprite \"Third\"");
		msg(sim, "set the template of sprite \"Hero\" to empty");
		msg(sim, "delete template2D \"Heroes\"");
		msg(sim, "set the velocity of sprite \"Hero\" to 0,0");
		msg(sim, "set the loc of sprite \"Hero\" to 60,60");
		check(rgb(sim, 60, 60) == 0xFFFFFF, "the sprite over the layer");

		// the tile editor's operations (TileEdit, §3.5): stamps, a rectangle, a fill, a step taken back, a selection moved and mirrored
		msg(sim, "create tileLayer2D \"E\" with tileset2D \"T\" size 10,10");
		msg(sim, "set the origin of tileLayer2D \"E\" to 1000,1000");
		OTileLayer e = TileLayers.find(stack.curCard, "E");
		TileEdit.Change ch = new TileEdit.Change(e);
		TileEdit.stamp(ch, new TileEdit.Stamp(2, 1, new int[]{1, 2}), 0, 0);
		check(e.cell(0, 0) == 1 && e.cell(1, 0) == 2, "a stamp");
		TileEdit.rect(ch, new TileEdit.Stamp(2, 1, new int[]{3, 0}), 0, 2, 4, 3);
		check(e.cell(0, 2) == 3 && e.cell(1, 2) == 0 && e.cell(2, 3) == 3 && e.cell(4, 3) == 3, "a rectangle repeats the stamp (its empty cells leave the layer)");
		check(TileEdit.fill(ch, TileEdit.Stamp.of(4), 9, 9) == 92 && e.cell(1, 2) == 4 && e.cell(0, 0) == 1, "a fill: the joined empty cells");
		ch.undo();
		check(e.cell(0, 0) == 0 && e.cell(9, 9) == 0 && e.cell(0, 2) == 0, "the step taken back");
		ch.redo();
		check(e.cell(0, 0) == 1 && e.cell(9, 9) == 4, "and done again");
		ch.undo();
		check(TileEdit.flippedH(TileEdit.flippedH(5)) == 5 && TileEdit.flippedV(TileEdit.flippedV(5 | OTileLayer.FLIP_D)) == (5 | OTileLayer.FLIP_D), "mirrored twice");
		check(TileEdit.rotated(TileEdit.rotated(TileEdit.rotated(TileEdit.rotated(7)))) == 7, "turned four times");
		check(TileEdit.rotated(1) == (1 | OTileLayer.FLIP_D | OTileLayer.FLIP_H), "a quarter turn as Tiled writes it: " + Integer.toHexString(TileEdit.rotated(1)));
		check(TileEdit.flippedH(0) == 0, "an empty cell stays empty");
		TileEdit.Change c2 = new TileEdit.Change(e);
		TileEdit.stamp(c2, new TileEdit.Stamp(2, 1, new int[]{1, 2}), 0, 6);
		TileEdit.move(c2, 0, 6, 1, 6, 3, 1);
		check(e.cell(0, 6) == 0 && e.cell(3, 7) == 1 && e.cell(4, 7) == 2, "a selection moved");
		TileEdit.flip(c2, 3, 7, 4, 7, "h");
		check(e.cell(3, 7) == (2 | OTileLayer.FLIP_H) && e.cell(4, 7) == (1 | OTileLayer.FLIP_H), "and mirrored in place");
		TileEdit.Stamp copied = TileEdit.copy(e, 3, 7, 4, 7);
		check(copied.w == 2 && copied.at(0, 0) == (2 | OTileLayer.FLIP_H), "copied as a stamp");
		TileEdit.erase(c2, 0, 0, 9, 9);
		check(c2.isEmpty(), "painted and erased again: nothing to undo");
		// terrains (autotile): 16 by the four sides, 47 with the corners; outside the layer counts as the terrain
		StringBuilder t16 = new StringBuilder(), t47 = new StringBuilder();
		for (int i = 1; i <= 16; i++) t16.append(i > 1 ? "," : "").append(100 + i);
		for (int i = 1; i <= 47; i++) t47.append(i > 1 ? "," : "").append(200 + i);
		msg(sim, "set the terrains of tileset2D \"T\" to \"Ground|16|" + t16 + "\" & return & \"Blob|47|" + t47 + "\"");
		OTileset ts = stack.tilesets2d.get(0);
		OTileset.Terrain ground = ts.terrain("Ground"), blob = ts.terrain("Blob");
		check(ground != null && ground.kind() == 16 && blob != null && blob.tiles().length == 47, "the terrains set");
		check(error(sim, "set the terrains of tileset2D \"T\" to \"Bad|16|1,2\"").contains("16"), "a terrain needs all its tiles");
		TileEdit.Change c3 = new TileEdit.Change(e);
		TileEdit.paintTerrain(c3, ground, 2, 4, 4, 4);
		check(e.cell(2, 4) == 103 && e.cell(3, 4) == 111 && e.cell(4, 4) == 109, "a row: its ends and middle by their neighbours: " + e.cell(2, 4) + "," + e.cell(3, 4) + "," + e.cell(4, 4));
		TileEdit.erase(c3, 3, 4, 3, 4);
		check(e.cell(2, 4) == 101 && e.cell(4, 4) == 101 && e.cell(3, 4) == 0, "erased in the middle: the ends take their edges");
		TileEdit.paintTerrain(c3, ground, 0, 9, 0, 9);
		check(e.cell(0, 9) == 113, "at the corner of the layer: the outside is the terrain (south and west)");
		check(TileEdit.MASKS47.length == 47 && TileEdit.MASKS47[0] == 0 && TileEdit.MASKS47[46] == 255, "47 masks");
		TileEdit.paintTerrain(c3, blob, 5, 5, 7, 7);
		check(e.cell(6, 6) == 247, "the middle of a block: the full tile");
		check(e.cell(5, 5) == 201 + java.util.Arrays.binarySearch(TileEdit.MASKS47, TileEdit.E | TileEdit.SE | TileEdit.S), "its corner: " + e.cell(5, 5));
		check(TileEdit.fillTerrain(new TileEdit.Change(e), ground, 9, 0) > 0 && e.cell(9, 0) >= 101 && e.cell(9, 0) <= 116, "a terrain filled");
		msg(sim, "set the locked of tileLayer2D \"E\" to true");
		// the cells of a layer in Running Objects (Play in the IDE): picked on the card, read
		java.util.List<RunningObjects.Group> groups = RunningObjects.groups(stack.curCard);
		check(groups.stream().anyMatch(g -> g.label.equals("Tile Layers") && g.objects.contains(e)), "the tile layers in Running Objects");
		OObject picked = RunningObjects.at(stack.curCard, 244, 156);
		check(picked instanceof OTileCell, "a tile picked on the card: " + picked);
		check(RunningObjects.readNow(picked, RunningObjects.propertyNames(picked))[0].equals("3"), "its tile read");
		check(RunningObjects.bounds(picked) != null && RunningObjects.bounds(picked)[2] == 8, "its frame on the card");

		// saved and read back
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(xml.matches("(?s).*<needs>[^<]*tiles[^<]*</needs>.*"), "needs tiles");
		check(xml.contains("<tileset2d id=\"1\" name=\"T\" picture=\"Tiles\" tileSize=\"8,8\"") && xml.contains("type=\"coin\"") && xml.contains("frames=\"4,1\""), "the tileset saved");
		check(xml.contains("<terrain name=\"Ground\" kind=\"16\" tiles=\"101,102,") && xml.contains("locked=\"true\""), "terrains and the lock saved");
		check(xml.contains("<tilelayer id=") && xml.contains("name=\"G\" tileset=\"1\" size=\"40,30\"") && xml.contains("tileCollide=\"solid\""), "the layer saved");
		byte[] xmlBytes = xml.getBytes(StandardCharsets.UTF_8);
		java.util.LinkedHashMap<String, byte[]> textFiles = StackText.split(xmlBytes);
		check(StackText.canonical(StackText.assemble(textFiles::get)).equals(StackText.canonical(xmlBytes)), "the text form round trip");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "tileAt(244, 156)").equals("3") && fn(again, "the solid of tile 1 of tileset2D \"T\"").equals("true"), "read back");
		check(fn(again, "the uWorth of tile 3 of tileset2D \"T\"").equals("10") && fn(again, "the tileCollide of sprite \"Hero\"").equals("solid"), "its properties read back");
		check(rgb(again, 4, 164) == 0xFF0000, "drawn after reading");
		check(fn(again, "line 1 of the terrains of tileset2D \"T\"").startsWith("Ground|16|101,102,") && fn(again, "the locked of tileLayer2D \"E\"").equals("true"), "terrains and the lock read back");
		check(fn(again, "the tile of cell 0,9 of tileLayer2D \"E\"").equals(Integer.toString(e.cell(0, 9))) && e.cell(0, 9) >= 101 && e.cell(0, 9) <= 116, "the terrain's cells read back");
		msg(again, "delete tileLayer2D \"E\"");

		// deleted
		check(error(again, "delete tileset2D \"T\"").contains("used by"), "a tileset in use stays");
		msg(again, "delete tileLayer2D \"G\"");
		check(rgb(again, 4, 164) != 0xFF0000, "the layer gone");
		msg(again, "delete tileset2D \"T\"");
		check(HZ.stack().tilesets2d.isEmpty(), "the tileset gone");

		// spawned tiles (GODOT-NODES-SPEC-ja.md §9.6): drawn and hit as made ones, not saved, the stack not changed by them,
		// gone when the card is left and by delete spawned
		OStack st2 = HZ.stack();
		check(st2.saveXML != null ? st2.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(st2).saveStackNow(), "saved before spawning");
		msg(again, "spawn tileset2D \"S\" from picture \"Tiles\" with size 8,8");
		check(fn(again, "it").equals("tileset2D id 1000000"), "a spawned tileset: " + fn(again, "it"));
		msg(again, "set the solid of tile 1 of tileset2D \"S\" to true");
		msg(again, "spawn tileLayer2D \"SL\" with tileset2D \"S\" size 40,30");
		check(fn(again, "it").equals("card tileLayer2D id 1000001"), "a spawned layer: " + fn(again, "it"));
		msg(again, "set the tile of cells 0,20 to 39,20 of tileLayer2D \"SL\" to 1");
		check(rgb(again, 4, 164) == 0xFF0000 && fn(again, "solidAt(4, 164)").equals("true"), "a spawned layer drawn and solid");
		check(!st2.changed && !st2.curCard.changed, "spawned tiles change nothing kept: " + st2.changed + " " + st2.curCard.changed);
		{ String ke = error(again, "create tileLayer2D \"K\" with tileset2D \"S\" size 2,2"); check(ke.contains("spawned"), "a kept layer of a spawned tileset: " + ke); }
		msg(again, "spawn bkgnd tileLayer2D \"BL\" size 4,4");
		check(fn(again, "it").startsWith("bkgnd tileLayer2D id ") && st2.curCard.bg.tileLayers.size() == 1, "a spawned background layer: " + fn(again, "it"));
		st2.changed = true;
		check(st2.saveXML != null ? st2.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(st2).saveStackNow(), "saved with spawned tiles");
		String sx = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(!sx.contains("name=\"S\"") && !sx.contains("name=\"SL\"") && !sx.contains("name=\"BL\"") && !sx.contains("1000001"), "spawned tiles not saved");
		String here = "card id " + st2.curCard.id;
		CorePlayerTest.msg(again, "go next card");
		run(again, 50_000_000L);
		check(st2.tilesets2d.isEmpty() && SpriteLayer.spawnedCount() == 0, "gone when the card is left: " + st2.tilesets2d.size());
		CorePlayerTest.msg(again, "go " + here);
		check(rgb(again, 4, 164) != 0xFF0000 && st2.curCard.tileLayers.isEmpty() && st2.curCard.bg.tileLayers.isEmpty(), "not there when it comes back");
		msg(again, "spawn tileset2D from picture \"Tiles\" with size 8,8");
		msg(again, "spawn tileLayer2D size 40,30");
		msg(again, "set the tile of cells 0,20 to 39,20 of tileLayer2D 1 to 1");
		check(rgb(again, 4, 164) == 0xFF0000, "spawned again, the tileset taken by itself");
		msg(again, "delete spawned");
		check(rgb(again, 4, 164) != 0xFF0000 && st2.tilesets2d.isEmpty() && st2.curCard.tileLayers.isEmpty() && SpriteLayer.spawnedCount() == 0, "delete spawned takes them");

		// Tiled and LDtk maps imported as tile layers (§3.6, the default)
		Path pkg = dir.resolve("Maps");
		Files.createDirectories(pkg.resolve("art")); Files.createDirectories(pkg.resolve("maps"));
		Files.writeString(pkg.resolve("LICENSE.txt"), "CC0 1.0 Universal\n");
		Files.write(pkg.resolve("art/tiles.png"), EngineAssetsF3Test.png(48, 16, EngineAssetsF3Test.tilesPixels()));
		Files.writeString(pkg.resolve("maps/blocks.tsx"), EngineAssetsF3Test.tsx());
		Files.writeString(pkg.resolve("maps/room.tmx"), EngineAssetsF3Test.tmx());
		Files.writeString(pkg.resolve("maps/world.ldtk"), EngineAssetsF3Test.ldtk());
		CorePlayerTest.msg(again, "doMenu \"New Card\"");
		int roomCard = HZ.stack().curCard.id;
		msg(again, "importAssets3D \"" + pkg + "\"");
		String rep = fn(again, "it");
		check(rep.contains("room.tmx → 2 tile layers on card " + roomCard) && rep.contains("tileset2D \"blocks\""), "the Tiled map as tile layers: " + rep);
		check(fn(again, "the solid of tile 2 of tileset2D \"blocks\"").equals("true") && fn(again, "the type of tile 2 of tileset2D \"blocks\"").equals("wall"), "its tile properties");
		check(fn(again, "tileAt(4, 8)").equals("2") && fn(again, "tileAt(4, 40, \"ground\")").equals("1") && fn(again, "solidAt(4, 8)").equals("true"), "its cells: " + fn(again, "tileAt(4, 8)"));
		check(fn(again, "the tile of cell 1,0 of tileLayer2D \"walls\"").equals(Long.toString(0x80000002L)), "a flipped tile kept flipped");
		check(rgb(again, 4, 8) == 0x0000FF && rgb(again, 4 + 16, 8) == 0x00FF00 && rgb(again, 8, 40) == 0xFF0000, "drawn, one flipped");
		check(fn(again, "the loc of sprite \"start\"").equals("24,8") && fn(again, "the group of sprite \"start\"").equals("spawn") && fn(again, "the hp of sprite \"start\"").equals("3"), "a point object as a sprite");
		check(fn(again, "the rect of sprite \"door\"").equals("32,16,48,32"), "a rectangle object: " + fn(again, "the rect of sprite \"door\""));
		check(fn(again, "the spriteBounds of this card").equals("0,0,64,48"), "spriteBounds the map's: " + fn(again, "the spriteBounds of this card"));
		OCard level = null;
		for (int id : HZ.stack().cardIdList) { OCard cd = OCard.getOCard(HZ.stack(), id, true); for (OTileLayer l : cd.tileLayers) if (l.name.equals("Floor")) level = cd; }
		check(level != null && level.id != roomCard, "the LDtk level on a card of its own");
		CorePlayerTest.msg(again, "go card id " + level.id);
		check(fn(again, "the visible of tileLayer2D \"Collisions values\"").equals("false") && fn(again, "tileTypeAt(8, 8)").equals("wall") && fn(again, "tileTypeAt(40, 24)").equals("water"), "IntGrid values as a hidden typed layer: " + fn(again, "tileTypeAt(40, 24)"));
		check(fn(again, "tileAt(40, 24, \"Floor\")").equals("3") && rgb(again, 40, 24) == 0xFFFF00, "LDtk tiles drawn");
		check(rgb(again, 20, 24) == 0x00FF00, "an LDtk tile flipped: " + Integer.toHexString(rgb(again, 20, 24)));
		check(fn(again, "the hp of sprite \"Player\"").equals("5"), "an entity as a sprite");
		CorePlayerTest.msg(again, "go card id " + roomCard);

		// a HyperCard stack: tile and cell are plain words
		Path hc = dir.resolve("Hc.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), hc);
		String hx = new String(Files.readAllBytes(hc.resolve("_stack.xml")), StandardCharsets.UTF_8);
		Files.writeString(hc.resolve("_stack.xml"), hx.replace("<format>11</format>", "<format>11</format><compat>hc2</compat>"));
		PlayerSim hsim = PlayerSim.open(hc.toString());
		msg(hsim, "put 7 into tile");
		check(fn(hsim, "tile + 1").equals("8"), "tile a variable in a HyperCard stack");
		msg(hsim, "put \"abc\" into tile");
		check(fn(hsim, "the length of tile").equals("3"), "the length of tile is the function in a HyperCard stack: " + fn(hsim, "the length of tile"));
		System.out.println("TileLayerTest: OK");
		System.exit(0);
	}
}
