import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's media tools (list_media with what uses each, delete_media refused while used, rename_media with the parts following,
 * export_media of an icon and a card's picture) and text and card tools (get_text's style runs, set_text_style on a found text,
 * lines and characters, replace_text keeping the style, sort_cards by a background field, mark_cards by an expression and by
 * finding), all kept by save_stack mode "changes" and seen again after reset_stack. Everything is under a temporary folder.
 */
public class HzMcpMediaTextTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	@SuppressWarnings("unchecked")
	static Map<String, Object> map(Object o) { return (Map<String, Object>) o; }
	@SuppressWarnings("unchecked")
	static List<Object> list(Object o) { return (List<Object>) o; }

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-media-text");
		Files.createDirectories(work.resolve("home"));
		File game = work.resolve("Shelf.hzb").toFile();
		HzMcpImportExportTest.writeImage(work.resolve("star.png"), 32, 32, 0xffffcc00, "png");
		HzMcpImportExportTest.writeImage(work.resolve("moon.png"), 32, 32, 0xff3366ff, "png");
		Files.write(work.resolve("chime.wav"), EngineAssetsTest.wav());
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("new_stack", "path", game.getPath());
			check(!r.error, "made: " + r.text());
			r = c.call("get_card");
			String one = LspJson.str(r.json(), "key");
			String bg = LspJson.str(map(HzMcpTest.m(r.json()).get("background")), "key");
			String moonFile = media(c, work, one);
			text(c, one, bg, game, moonFile);
		}
		System.out.println("HzMcpMediaTextTest passed");
	}

	/** The deleted icon's file */
	static String media(HzMcpTest.Client c, Path work, String one) throws Exception {
		HzMcpTest.Result r = c.call("import_media", "file", work.resolve("star.png").toString(), "as", "icon", "name", "Star");
		check(!r.error, "an icon: " + r.text());
		int star = ((Number) HzMcpTest.m(r.json()).get("id")).intValue();
		r = c.call("import_media", "file", work.resolve("moon.png").toString(), "as", "icon", "name", "Moon");
		check(!r.error, "another icon: " + r.text());
		int moon = ((Number) HzMcpTest.m(r.json()).get("id")).intValue();
		r = c.call("import_media", "file", work.resolve("chime.wav").toString(), "as", "sound", "name", "Chime");
		check(!r.error, "a sound: " + r.text());
		r = c.call("new_part", "kind", "button", "name", "Shine", "rect", List.of(10, 10, 60, 60));
		String btn = LspJson.str(r.json(), "key");
		r = c.call("set_properties", "object", btn, "properties", LspJson.obj("icon", star));
		check(!r.error, "the button's icon: " + r.text());
		r = c.call("set_script", "object", btn, "script", "on mouseUp\n  play \"Chime\"\nend mouseUp");
		check(!r.error, "its script: " + r.text());

		// list_media: what uses each
		r = c.call("list_media");
		check(!r.error, "list_media: " + r.text());
		Map<String, Object> starEntry = null, moonEntry = null, chime = null;
		for (Object o : list(HzMcpTest.m(r.json()).get("media"))) {
			Map<String, Object> e = map(o);
			if ("Star".equals(e.get("name"))) starEntry = e;
			if ("Moon".equals(e.get("name"))) moonEntry = e;
			if ("Chime".equals(e.get("name"))) chime = e;
		}
		check(starEntry != null && "icon".equals(starEntry.get("kind")) && String.valueOf(starEntry.get("usedBy")).contains(btn)
			&& List.of(32, 32).toString().equals(String.valueOf(starEntry.get("size"))), "the star icon, used by the button: " + starEntry);
		check(moonEntry != null && Boolean.TRUE.equals(moonEntry.get("unused")), "the moon icon is used by nothing: " + moonEntry);
		check(chime != null && "sound".equals(chime.get("kind")) && String.valueOf(chime.get("namedInScripts")).contains(btn), "the sound, named in the script: " + chime);
		r = c.call("list_media", "type", "icon", "uses", false);
		check(list(HzMcpTest.m(r.json()).get("media")).size() == 2, "only the icons: " + r.text());

		// export_media: the icon's PNG, a card's picture
		r = c.call("export_media", "type", "icon", "name", "Star", "to", work.resolve("out").toString() + File.separator);
		check(r.error, "no such folder yet: " + r.text());
		Files.createDirectories(work.resolve("out"));
		r = c.call("export_media", "type", "icon", "name", "Star", "to", work.resolve("out").toString());
		check(!r.error && "png".equals(LspJson.str(r.json(), "format")), "exported: " + r.text());
		File written = new File(LspJson.str(r.json(), "written"));
		check(written.isFile() && javax.imageio.ImageIO.read(written).getWidth() == 32, "the PNG: " + written);
		r = c.call("export_media", "type", "icon", "name", "Star", "to", work.resolve("out").toString());
		check(r.error && r.text().contains("overwrite"), "not written over without overwrite: " + r.text());
		r = c.call("paint", "card", one, "actions", List.of(LspJson.obj("type", "rect", "rect", List.of(100, 100, 140, 140), "fill", "red")));
		check(!r.error, "painted: " + r.text());
		r = c.call("export_media", "type", "picture", "owner", one, "to", work.resolve("out/card.png").toString());
		check(!r.error && new File(LspJson.str(r.json(), "written")).isFile(), "the card's picture: " + r.text());

		// delete_media: refused while used, the unused one goes
		r = c.call("delete_media", "type", "icon", "name", "Star");
		check(r.error && r.text().contains(btn) && r.text().contains("force"), "refused while the button shows it: " + r.text());
		r = c.call("delete_media", "type", "icon", "id", moon);
		check(!r.error && String.valueOf(LspJson.str(r.json(), "deleted")).contains("Moon"), "deleted: " + r.text());
		r = c.call("delete_media", "type", "icon", "id", moon);
		check(r.error, "gone: " + r.text());

		// rename_media: a new id and name, the button follows
		r = c.call("rename_media", "type", "icon", "name", "Star", "newId", 2000, "newName", "Sun");
		check(!r.error && String.valueOf(HzMcpTest.m(r.json()).get("followed")).contains(btn), "renamed: " + r.text());
		r = c.call("evaluate", "expression", "the icon of card button \"Shine\"");
		check("2000".equals(LspJson.str(HzMcpTest.m(r.json()), "value")), "the button shows the icon by its new id: " + r.text());
		r = c.call("rename_media", "type", "sound", "name", "Chime", "newName", "Bell");
		check(!r.error && String.valueOf(HzMcpTest.m(r.json()).get("namedInScripts")).contains(btn), "a script that names it is said: " + r.text());
		r = c.call("rename_media", "type", "sound", "name", "Bell", "newName", "Chime");
		check(!r.error, "named back: " + r.text());
		return String.valueOf(moonEntry.get("file"));
	}

	static void text(HzMcpTest.Client c, String one, String bg, File game, String moonFile) throws Exception {
		HzMcpTest.Result r = c.call("new_part", "kind", "field", "name", "Body", "rect", List.of(10, 80, 300, 180));
		String body = LspJson.str(r.json(), "key");
		r = c.call("set_properties", "object", body, "properties", LspJson.obj("text", "Hello world\nSecond line says hello"));
		check(!r.error, "the text: " + r.text());

		// set_text_style on each place a text is, on a line, on characters
		r = c.call("set_text_style", "field", body, "text", "hello", "textStyle", "bold");
		check(!r.error && list(HzMcpTest.m(r.json()).get("styled")).size() == 2, "bold twice: " + r.text());
		r = c.call("set_text_style", "field", body, "lines", 2, "textStyle", "italic");
		check(!r.error, "the second line, all italic (its bold hello too, as set the textStyle of line 2 does): " + r.text());
		r = c.call("set_text_style", "field", body, "chars", List.of(7, 11), "textColor", "red", "textSize", 18);
		check(!r.error, "world in red: " + r.text());
		r = c.call("set_text_style", "field", body, "text", "nowhere", "textStyle", "bold");
		check(r.error, "a text not there: " + r.text());
		r = c.call("set_text_style", "field", body, "chars", List.of(1, 3));
		check(r.error, "no style given: " + r.text());
		r = c.call("get_text", "field", body);
		check(!r.error, "get_text: " + r.text());
		String runs = runs(r);
		check(runs.equals("1-5 bold|7-11 red 18|13-34 italic"), "the runs: " + runs + " " + r.text());

		// replace_text: the style there kept
		r = c.call("replace_text", "find", "hello", "replace", "Howdy", "dryRun", true);
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("found")).intValue() == 2, "two places: " + r.text());
		r = c.call("get_text", "field", body);
		check(LspJson.str(r.json(), "text").startsWith("Hello"), "dryRun changed nothing: " + r.text());
		r = c.call("replace_text", "find", "hello", "replace", "Howdy");
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("replaced")).intValue() == 2, "replaced: " + r.text());
		r = c.call("get_text", "field", body);
		check("Howdy world\nSecond line says Howdy".equals(LspJson.str(r.json(), "text")), "the text: " + r.text());
		check(runs(r).equals("1-5 bold|7-11 red 18|13-34 italic"), "the styles stayed with it: " + runs(r));

		// a background field with each card's own text; three cards
		r = c.call("new_part", "kind", "field", "name", "Fruit", "on", bg, "rect", List.of(10, 200, 200, 230));
		String fruit = LspJson.str(r.json(), "key");
		List<String> cards = new ArrayList<>(List.of(one));
		for (int i = 0; i < 2; i++) { r = c.call("new_card"); cards.add(LspJson.str(r.json(), "key")); }
		String[] names = {"cherry", "apple", "banana"};
		for (int i = 0; i < 3; i++) {
			r = c.call("set_properties", "object", fruit, "card", cards.get(i), "properties", LspJson.obj("text", names[i]));
			check(!r.error, "a card's fruit: " + r.text());
		}
		r = c.call("set_text_style", "field", fruit, "card", cards.get(1), "text", "app", "textStyle", "underline");
		check(!r.error, "on one card's text: " + r.text());
		r = c.call("get_text", "field", fruit, "card", cards.get(1));
		check("apple".equals(LspJson.str(r.json(), "text")) && runs(r).equals("1-3 underline"), "that card's runs: " + runs(r));
		r = c.call("get_text", "field", fruit, "card", cards.get(0));
		check("cherry".equals(LspJson.str(r.json(), "text")) && runs(r).isEmpty(), "the other card's text is plain: " + r.text());

		// sort_cards by the field
		r = c.call("sort_cards", "by", "bkgnd field \"Fruit\"");
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("moved")).intValue() > 0, "sorted: " + r.text());
		check(order(c).equals(List.of(cards.get(1), cards.get(2), cards.get(0))), "apple, banana, cherry: " + order(c));
		r = c.call("sort_cards", "by", "bkgnd field \"Fruit\"", "direction", "sideways");
		check(r.error, "a wrong direction: " + r.text());

		// mark_cards by an expression, by finding, a list; unmark
		r = c.call("mark_cards", "where", "bkgnd field \"Fruit\" contains \"an\"");
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("markedCards")).intValue() == 1, "banana marked: " + r.text());
		r = c.call("mark_cards", "finding", "cherry");
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("markedCards")).intValue() == 2, "cherry too: " + r.text());
		r = c.call("mark_cards", "cards", List.of(cards.get(2)), "unmark", true);
		check(!r.error && ((Number) HzMcpTest.m(r.json()).get("markedCards")).intValue() == 1, "banana unmarked: " + r.text());
		r = c.call("mark_cards", "where", "true", "all", true);
		check(r.error, "only one way at a time: " + r.text());

		// all of it kept by save_stack "changes" and there after reset_stack
		r = c.call("save_stack", "mode", "changes");
		check(!r.error, "saved: " + r.text());
		check(!HzMcpImportExportTest.zipHas(game, moonFile) && HzMcpImportExportTest.zipHas(game, "ICON_"), "the deleted icon's file is not in the stack's file: " + moonFile);
		r = c.call("reset_stack");
		check(!r.error, "reset: " + r.text());
		check(order(c).equals(List.of(cards.get(1), cards.get(2), cards.get(0))), "the order kept: " + order(c));
		r = c.call("evaluate", "expression", "the number of marked cards & \",\" & the marked of " + cardRef(cards.get(0)));
		check("1,true".equals(LspJson.str(HzMcpTest.m(r.json()), "value")), "the marks kept: " + r.text());
		r = c.call("get_text", "field", body);
		check("Howdy world\nSecond line says Howdy".equals(LspJson.str(r.json(), "text")) && runs(r).equals("1-5 bold|7-11 red 18|13-34 italic"),
			"the text and its styles kept: " + r.text());
		r = c.call("get_text", "field", fruit, "card", cards.get(1));
		check(runs(r).equals("1-3 underline"), "the card's own runs kept: " + r.text());
		r = c.call("list_media", "type", "icon");
		List<Object> icons = list(HzMcpTest.m(r.json()).get("media"));
		check(icons.size() == 1 && "Sun".equals(map(icons.get(0)).get("name")) && ((Number) map(icons.get(0)).get("id")).intValue() == 2000
			&& String.valueOf(map(icons.get(0)).get("usedBy")).contains(":button:"), "the icon renamed, the moon gone: " + r.text());
		r = c.call("evaluate", "expression", "the icon of card button \"Shine\" of " + cardRef(one));
		check("2000".equals(LspJson.str(HzMcpTest.m(r.json()), "value")), "the button's icon kept: " + r.text());
	}

	static String cardRef(String key) { return "card id " + key.substring(5); }

	/** "from-to style color size|…" of get_text's runs */
	static String runs(HzMcpTest.Result r) {
		StringBuilder b = new StringBuilder();
		for (Object o : list(HzMcpTest.m(r.json()).get("runs"))) {
			Map<String, Object> run = map(o);
			if (b.length() > 0) b.append('|');
			b.append(((Number) run.get("from")).intValue()).append('-').append(((Number) run.get("to")).intValue());
			if (run.get("textStyle") != null) b.append(' ').append(run.get("textStyle"));
			if ("#FF0000".equals(run.get("textColor"))) b.append(" red");
			if (run.get("textSize") != null) b.append(' ').append(((Number) run.get("textSize")).intValue());
		}
		return b.toString();
	}

	static List<String> order(HzMcpTest.Client c) throws Exception {
		HzMcpTest.Result r = c.call("get_stack", "include_parts", false);
		List<String> keys = new ArrayList<>();
		for (Object o : list(HzMcpTest.m(r.json()).get("cards"))) keys.add(LspJson.str(o, "key"));
		return keys;
	}
}
