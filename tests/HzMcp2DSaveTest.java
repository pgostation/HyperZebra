import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's new_part for the 2D kinds (shape, panel, sprite, tile layer, picture layer, 2D emitter, the stack's tileset) and
 * delete_part for them, kept as changes: after a run took the first sprite, panel and tileset ids, save_stack writes what
 * the tools made with the ids they gave (keys stay right), not what the run made; get_card lists the tile and picture
 * layers and emitters (layers2D). Everything is under a temporary folder.
 */
public class HzMcp2DSaveTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String keyOf(Object list, String name) {
		if (list instanceof List<?> l) for (Object e : l) if (name.equals(LspJson.str(e, "name"))) return LspJson.str(e, "key");
		return null;
	}

	static void writePng(Path p, int w, int h, int argb) throws Exception {
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, argb);
		javax.imageio.ImageIO.write(img, "png", p.toFile());
	}

	/** a short 8-bit mono WAV at 22050 Hz */
	static void writeWav(Path p) throws Exception {
		int n = 2205;
		java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(44 + n).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes()).putInt(36 + n).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
			.putInt(22050).putInt(22050).putShort((short) 1).putShort((short) 8).put("data".getBytes()).putInt(n);
		for (int i = 0; i < n; i++) b.put((byte) (128 + 60 * Math.sin(i * 2 * Math.PI * 440 / 22050)));
		Files.write(p, b.array());
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-2d-save");
		Files.createDirectories(work.resolve("home"));
		File game = work.resolve("Game.hzb").toFile();
		String hero, box, hud, ground, sky;

		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("new_stack", "path", game.getPath());
			check(!r.error, "made: " + r.text());
			r = c.call("run_script", "script", "create card sprite \"Junk\"\ncreate panel \"JunkPanel\"\ncreate tileset2D \"JunkTiles\"");
			check(!r.error, "a run made a sprite, a panel and a tileset first: " + r.text());

			r = c.call("new_part", "kind", "tileset2D", "name", "Tiles", "tileSize", List.of(16, 16));
			check(!r.error && "tileset2D:2".equals(LspJson.str(r.json(), "made")), "a tileset after the run's: " + r.text());
			r = c.call("new_part", "kind", "sprite", "name", "Hero", "properties", LspJson.obj("loc", "100,120"));
			check(!r.error && HzMcpTest.m(r.json()).get("errors") == null, "a sprite: " + r.text());
			hero = LspJson.str(r.json(), "key");
			check(hero != null && hero.endsWith(":sprite:2"), "after the run's sprite: " + hero);
			r = c.call("new_part", "kind", "shape", "name", "Box", "type", "Oval", "rect", List.of(10, 10, 110, 60));
			check(!r.error, "a shape: " + r.text());
			box = LspJson.str(r.json(), "key");
			r = c.call("new_part", "kind", "panel", "name", "HUD");
			check(!r.error, "a panel: " + r.text());
			hud = LspJson.str(r.json(), "key");
			check(hud != null && hud.endsWith(":panel:2"), "after the run's panel: " + hud);
			r = c.call("new_part", "kind", "tileLayer2D", "name", "Ground", "tileset", "Tiles", "size", List.of(10, 5));
			check(!r.error, "a tile layer: " + r.text());
			ground = LspJson.str(r.json(), "key");
			r = c.call("new_part", "kind", "pictureLayer2D", "name", "Sky");
			check(!r.error, "a picture layer: " + r.text());
			sky = LspJson.str(r.json(), "key");
			r = c.call("new_part", "kind", "emitter2D", "name", "Smoke", "preset", "smoke");
			check(!r.error, "an emitter: " + r.text());
			String smoke = LspJson.str(r.json(), "key");
			check(c.call("new_part", "kind", "gizmo").error, "no such kind: an error");
			check(c.call("new_part", "kind", "shape", "type", "blob").error, "no such shape type: an error");
			r = c.call("evaluate", "expression", "the kind of card shape \"Box\"");
			check(r.text().contains("ellipse"), "oval is an ellipse: " + r.text());

			r = c.call("get_card");
			Map<String, Object> card = HzMcpTest.m(r.json());
			check(keyOf(card.get("layers2D"), "Ground") != null && keyOf(card.get("layers2D"), "Sky") != null && keyOf(card.get("layers2D"), "Smoke") != null,
				"get_card lists the 2D layers: " + r.text());
			check(r.text().replace(" ", "").contains("\"tileset\":\"Tiles\"") && r.text().replace(" ", "").replace("\n", "").contains("\"size\":[10,5]"), "a tile layer's tileset and size: " + r.text());

			// media: an icon, a sound and the card's picture from files (removed before saving: the server keeps its copies)
			Path red = work.resolve("Red Ball.png"), beep = work.resolve("beep.wav"), back = work.resolve("back.png");
			writePng(red, 24, 24, 0xFFFF0000);
			writePng(back, 512, 342, 0xFF0000FF);
			writeWav(beep);
			r = c.call("import_media", "file", red.toString(), "as", "icon");
			check(!r.error && "ICON".equals(LspJson.str(r.json(), "imported")) && "Red Ball".equals(LspJson.str(r.json(), "name")), "an icon: " + r.text());
			int iconId = ((Number) HzMcpTest.m(r.json()).get("id")).intValue();
			r = c.call("import_media", "file", beep.toString(), "as", "sound", "name", "Beep", "id", 9000);
			check(!r.error && ((Number) HzMcpTest.m(r.json()).get("id")).intValue() == 9000, "a sound: " + r.text());
			r = c.call("import_media", "file", back.toString(), "as", "picture");
			check(!r.error && r.text().contains("BMAP_"), "the card's picture: " + r.text());
			check(c.call("import_media", "file", work.resolve("none.png").toString(), "as", "icon").error, "no such file: an error");
			check(c.call("import_media", "file", red.toString(), "as", "movie").error, "not a kind: an error");
			r = c.call("set_properties", "object", hero, "properties", LspJson.obj("icon", "Red Ball"));
			check(!r.error && HzMcpTest.m(r.json()).get("errors") == null, "the sprite shows the icon: " + r.text());
			r = c.call("evaluate", "expression", "the icon of card sprite \"Hero\"");
			check(r.text().contains("Red Ball") || r.text().contains(Integer.toString(iconId)), "the sprite's icon: " + r.text());
			Files.delete(red); Files.delete(beep); Files.delete(back);

			r = c.call("delete_part", "object", smoke);
			check(!r.error, "the emitter deleted: " + r.text());
			r = c.call("set_properties", "object", hero, "properties", LspJson.obj("visible", false));
			check(!r.error, "a sprite's property: " + r.text());
			r = c.call("save_stack");
			check(!r.error && r.text().contains("tileset2D") && r.text().contains("sprite"), "saved the 2D changes: " + r.text());
		}

		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("open_stack", "path", game.getPath(), "run_startup", false);
			check(!r.error, "opened: " + r.text());
			r = c.call("get_stack");
			check(r.text().contains("tilesets2D") && r.text().contains("\"Tiles\"") && !r.text().contains("JunkTiles"), "get_stack lists the tileset: " + r.text());
			r = c.call("get_card");
			Map<String, Object> card = HzMcpTest.m(r.json());
			check(hero.equals(keyOf(card.get("sprites"), "Hero")) && keyOf(card.get("sprites"), "Junk") == null, "the sprite with its id, not the run's: " + r.text());
			check(hud.equals(keyOf(card.get("panels"), "HUD")) && keyOf(card.get("panels"), "JunkPanel") == null, "the panel with its id: " + r.text());
			check(box.equals(keyOf(card.get("cardParts"), "Box")), "the shape: " + r.text());
			check(ground.equals(keyOf(card.get("layers2D"), "Ground")) && sky.equals(keyOf(card.get("layers2D"), "Sky")) && keyOf(card.get("layers2D"), "Smoke") == null,
				"the layers, not the deleted emitter: " + r.text());
			check(r.text().replace(" ", "").contains("\"tileset\":\"Tiles\""), "the tile layer's tileset: " + r.text());
			r = c.call("evaluate", "expression", "the visible of card sprite \"Hero\"");
			check(r.text().contains("false"), "the sprite's property: " + r.text());
			r = c.call("evaluate", "expression", "the icon of card sprite \"Hero\"");
			check(r.text().contains("Red Ball") || r.text().matches("(?s).*\\b1\\d\\d\\d\\b.*"), "the sprite's icon: " + r.text());
		}
		// the files went into the stack
		String xml;
		java.util.Set<String> names = new java.util.HashSet<>();
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(game)) {
			z.stream().forEach(e -> names.add(e.getName().replaceFirst("^[^/]*/", "")));
			java.util.zip.ZipEntry e = z.stream().filter(x -> x.getName().endsWith("_stack.xml")).findFirst().orElseThrow();
			xml = new String(z.getInputStream(e).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
		}
		check(names.stream().anyMatch(n -> n.matches("ICON_\\d+\\.png")), "the icon file: " + names);
		check(names.contains("SND_9000.wav"), "the sound file: " + names);
		check(names.stream().anyMatch(n -> n.matches("BMAP_\\d+\\.png")), "the picture file: " + names);
		check(xml.contains("Red Ball") && xml.contains("Beep"), "the resources are listed");
		System.out.println("HzMcp2DSaveTest: all checks passed");
		System.exit(0);
	}
}
