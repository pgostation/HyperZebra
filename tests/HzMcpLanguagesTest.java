import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * hz mcp's tools for a stack's translations, its Individual Stack Settings and its extensions: get_translations (the texts the
 * stack shows that have no translation, problems), set_translations (Languages/<tag>.po written entry by entry, the file's own
 * comments kept), screenshot in a language, get_stack_settings (read from launcher.properties as the app wrote it) and
 * set_stack_settings refused without the app, list_extensions, add_extension (official, and an installed third-party one carried
 * in the stack: its words then work), remove_extension, install_extension refused without the app; the changes kept by
 * save_stack "changes" and seen again after reset_stack. Everything is under a temporary folder.
 */
public class HzMcpLanguagesTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static Map<String, Object> map(Object o) { return HzMcpMediaTextTest.map(o); }
	static List<Object> list(Object o) { return HzMcpMediaTextTest.list(o); }

	/** A file in the .hzb as text, null when it has none */
	static String zipText(File hzb, String path) throws Exception {
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(hzb)) {
			java.util.zip.ZipEntry e = z.getEntry(path);
			return e == null ? null : new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-languages");
		Files.createDirectories(work.resolve("home"));
		// (this JVM finds HyperZebra's state folder where the server does: the extension store, launcher.properties)
		System.setProperty("user.home", work.resolve("home").toString());
		po();
		File game = work.resolve("Shop.hzb").toFile();
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("new_stack", "path", game.getPath());
			check(!r.error, "made: " + r.text());
			translations(c, game);
			settings(c, game);
			extensions(c, game);
		}
		System.out.println("HzMcpLanguagesTest passed");
	}

	/** The .po editing on its own: comments, the header, the order and a fuzzy flag */
	static void po() {
		String text = "# The shop in Japanese\nmsgid \"\"\nmsgstr \"\"\n\"Language: ja\\n\"\n\n"
			+ "# the title\nmsgid \"Shop\"\nmsgstr \"店\"\n\n"
			+ "#, fuzzy\nmsgid \"Buy\"\nmsgstr \"買\"\n\n"
			+ "msgid \"\"\n\"Two\\n\"\n\"lines\"\nmsgstr \"\"\n\"二\\n\"\n\"行\"\n\n"
			+ "msgid \"Gone\"\nmsgstr \"消\"\n";
		HzMcpLanguages.Po p = HzMcpLanguages.Po.parse(text);
		check(p.text().equals(text), "read and written again as it was:\n" + p.text());
		check(p.put("Shop", "店").equals("same") && p.put("Buy", "買う").equals("changed") && p.put("Sell", "売る").equals("added")
			&& p.remove("Gone") && !p.remove("Nothing"), "put and remove");
		String out = p.text();
		check(out.startsWith("# The shop in Japanese\nmsgid \"\"\nmsgstr \"\"\n\"Language: ja\\n\"\n\n# the title\nmsgid \"Shop\"\nmsgstr \"店\"\n"), "the header and an unchanged entry stay:\n" + out);
		check(out.contains("msgid \"Buy\"\nmsgstr \"買う\"\n") && !out.contains("fuzzy"), "changed, no longer fuzzy:\n" + out);
		check(out.contains("\"Two\\n\"\n\"lines\"") && !out.contains("Gone") && out.endsWith("msgid \"Sell\"\nmsgstr \"売る\"\n"), "the rest:\n" + out);
		Map<String, String> back = new TreeMap<>();
		for (HzMcpLanguages.Po.Block b : HzMcpLanguages.Po.parse(out).blocks) if (b.id != null && !b.id.isEmpty()) back.put(b.id, b.str);
		check(back.equals(new TreeMap<>(Map.of("Shop", "店", "Buy", "買う", "Two\nlines", "二\n行", "Sell", "売る"))), "read again: " + back);
	}

	static void translations(HzMcpTest.Client c, File game) throws Exception {
		HzMcpTest.Result r = c.call("new_part", "kind", "button", "name", "Start", "rect", List.of(20, 20, 140, 50),
			"script", "on mouseUp\n  answer \"Thanks for shopping\"\n  put localizedText(\"Score: {1}\", 3) into card field \"Note\"\nend mouseUp");
		check(!r.error, "a button: " + r.text());
		r = c.call("new_part", "kind", "field", "name", "Note", "rect", List.of(20, 70, 400, 200),
			"properties", LspJson.obj("text", "Welcome to the shop\n  Open every day\n42"));
		check(!r.error, "a field: " + r.text());

		r = c.call("get_translations");
		check(!r.error && list(map(r.json()).get("languages")).isEmpty() && "en".equals(map(r.json()).get("writtenIn")), "none yet: " + r.text());
		r = c.call("get_translations", "language", "ja");
		check(!r.error, "ja: " + r.text());
		String missing = String.valueOf(map(r.json()).get("missing"));
		for (String t : List.of("Start", "Welcome to the shop", "Open every day", "Thanks for shopping", "Score: {1}"))
			check(missing.contains("\"" + t + "\"") || missing.contains("text=" + t), "missing " + t + ": " + missing);
		check(!missing.contains("42"), "no number alone: " + missing);

		byte[] before = c.call("screenshot").image;
		r = c.call("set_translations", "language", "ja", "entries", LspJson.obj("Start", "スタート", "Welcome to the shop", "ようこそ",
			"Open every day", "毎日営業", "Score: {1}", "得点：{1}", "Thanks for shopping", "ありがとう", "Lost {1}", "なくした"));
		check(!r.error && ((Number) map(r.json()).get("added")).intValue() == 6, "set: " + r.text());
		check(String.valueOf(map(r.json()).get("problems")).contains("Lost {1}"), "a lost {1} is said: " + r.text());
		check(((Number) map(r.json()).get("missing")).intValue() == 0, "nothing missing: " + r.text());
		r = c.call("set_translations", "language", "ja", "entries", LspJson.obj("Start", "はじめる"), "remove", List.of("Lost {1}", "Never"));
		check(!r.error && ((Number) map(r.json()).get("changed")).intValue() == 1 && ((Number) map(r.json()).get("removed")).intValue() == 1
			&& String.valueOf(map(r.json()).get("notInCatalog")).contains("Never"), "changed and removed: " + r.text());
		r = c.call("set_translations", "language", "ja", "entries", LspJson.obj("Start", ""));
		check(r.error && r.text().contains("remove"), "an empty translation: " + r.text());
		r = c.call("set_translations", "language", "Japanese!", "entries", LspJson.obj("Start", "x"));
		check(r.error && r.text().contains("language tag"), "not a tag: " + r.text());

		r = c.call("get_translations", "language", "ja");
		Map<String, Object> ja = map(r.json());
		check(map(ja.get("entries")).get("Start").equals("はじめる") && ((Number) ja.get("total")).intValue() == 5
			&& ((Number) ja.get("missingCount")).intValue() == 0 && ja.get("problems") == null, "ja now: " + r.text());
		r = c.call("get_translations");
		check(String.valueOf(map(r.json()).get("languages")).contains("ja"), "listed: " + r.text());

		// the card in Japanese: the button and the field drawn from the catalog (the stack keeps its own texts)
		r = c.call("screenshot", "language", "ja");
		check(!r.error && "ja".equals(map(r.json()).get("language")) && r.image != null, "in ja: " + r.text());
		check(!Arrays.equals(before, r.image), "drawn in Japanese");
		check(Arrays.equals(before, c.call("screenshot").image), "in the session's own language again after it");
		r = c.call("screenshot", "language", "fr");
		check(String.valueOf(map(r.json()).get("languageNote")).contains("no translations"), "fr: " + r.text());
		r = c.call("evaluate", "expression", "the short name of card button 1 & \"/\" & line 1 of card field \"Note\"");
		check(r.text().contains("Start/Welcome to the shop"), "the stack's own texts: " + r.text());

		// saved into the stack file, and there after reset_stack
		r = c.call("save_stack");
		check(!r.error && String.valueOf(map(r.json()).get("changes")).contains("Languages/ja.po"), "saved: " + r.text());
		String po = zipText(game, "Languages/ja.po");
		check(po.contains("msgid \"Start\"\nmsgstr \"はじめる\"") && po.contains("Language: ja") && !po.contains("Lost"), "in the file:\n" + po);
		r = c.call("reset_stack");
		check(!r.error, "reset: " + r.text());
		r = c.call("get_translations", "language", "ja");
		check(((Number) map(r.json()).get("total")).intValue() == 5, "read from the file: " + r.text());
	}

	static void settings(HzMcpTest.Client c, File game) throws Exception {
		HzMcpTest.Result r = c.call("get_stack_settings");
		check(!r.error && "default".equals(map(r.json()).get("zoom")) && "unlimited".equals(map(r.json()).get("speed")), "none kept: " + r.text());
		// what the app wrote for the stack (its store, launcher.properties)
		LauncherStore store = new LauncherStore(new File(AppPaths.stateDirectory(), "launcher.properties"));
		AppSettings s = new AppSettings();
		s.screenScale = 200; s.mips = 8.0; s.noShake = true; s.accessPolicy = "deny"; s.grants.add("READ\t/tmp/x");
		store.apps.put(LauncherStore.identity(game), s);
		store.write();
		r = c.call("get_stack_settings");
		Map<String, Object> m = map(r.json());
		check(((Number) m.get("zoom")).intValue() == 200 && ((Number) m.get("speed")).doubleValue() == 8 && Boolean.TRUE.equals(m.get("noShake"))
			&& "default".equals(m.get("controlKeys")) && String.valueOf(m.get("access")).contains("deny") && String.valueOf(m.get("access")).contains("/tmp/x"),
			"as the app wrote them: " + r.text());
		r = c.call("set_stack_settings", "settings", LspJson.obj("zoom", 150));
		check(r.error && r.text().contains("attach_app"), "only the app changes them: " + r.text());
		// (what the app does with them, checked on a copy: the access is never changed)
		AppSettings t = s.copy();
		check(HzMcpSettings.change(t, LspJson.obj("settings", LspJson.obj("zoom", 2, "speed", "unlimited", "instantText", true, "noShake", "default")))
			.equals(List.of("zoom", "speed", "instantText", "noShake")) && t.screenScale == 2 && t.mips == null && Boolean.TRUE.equals(t.instantText)
			&& t.noShake == null && "deny".equals(t.accessPolicy), "changed on a copy");
		for (Object bad : List.of(LspJson.obj("accessPolicy", "allow"), LspJson.obj("zoom", 175), LspJson.obj("speed", 5000), LspJson.obj("volume", 3))) {
			try { HzMcpSettings.change(t, LspJson.obj("settings", bad)); check(false, "refused: " + bad); }
			catch (HzMcp.ToolError e) { check(e.getMessage().contains("Nothing was changed"), "refused " + bad + ": " + e.getMessage()); }
		}
	}

	static void extensions(HzMcpTest.Client c, File game) throws Exception {
		HzMcpTest.Result r = c.call("list_extensions");
		check(!r.error && list(map(r.json()).get("official")).size() == Extensions.ALL.size() && list(map(r.json()).get("stack")).isEmpty(), "list: " + r.text());
		r = c.call("add_extension", "id", "box2d");
		check(!r.error && "box2d/1".equals(map(r.json()).get("declared")), "box2d: " + r.text());
		r = c.call("add_extension", "id", "acme.loud");
		check(r.error && r.text().contains("not installed") && r.text().contains("install_extension"), "not installed: " + r.text());
		r = c.call("install_extension", "id", "acme.loud");
		check(r.error && r.text().contains("attach_app"), "only the app installs: " + r.text());

		// one installed on this computer (as the user's File ▸ Extensions… would): used and carried
		Map<String, byte[]> files = new TreeMap<>();
		files.put("hzext.json", "{\"id\":\"acme.loud\",\"name\":\"Loud\",\"version\":\"1.2.0\",\"publisher\":\"Acme\",\"words\":[\"shout\"],\"permissions\":[]}".getBytes(StandardCharsets.UTF_8));
		files.put("script.hts", "function shout x\n  return toUpper(x) & \"!\"\nend shout\n".getBytes(StandardCharsets.UTF_8));
		File pkg = new File(new File(new File(ExtensionStore.folder(), "packages"), "acme.loud"), "1.2.0.hzext");
		pkg.getParentFile().mkdirs();
		Files.write(pkg.toPath(), ExtensionStore.zip(files));
		r = c.call("list_extensions");
		check(String.valueOf(map(r.json()).get("installed")).contains("acme.loud"), "installed: " + r.text());
		r = c.call("add_extension", "id", "acme.loud", "carry", true);
		Map<String, Object> m = map(r.json());
		check(!r.error && "acme.loud@^1.2.0".equals(m.get("declared")) && "1.2.0".equals(m.get("locked")) && Boolean.TRUE.equals(m.get("carried"))
			&& String.valueOf(m.get("words")).contains("shout"), "used: " + r.text());
		r = c.call("evaluate", "expression", "shout(\"hi\")");
		check(r.text().contains("HI!"), "its word works: " + r.text());
		r = c.call("list_extensions");
		String stack = String.valueOf(map(r.json()).get("stack"));
		check(stack.contains("carried by the stack 1.2.0") && stack.contains("acme.loud") && stack.contains("trust=not signed"), "the stack's: " + stack);
		check(String.valueOf(map(r.json()).get("official")).contains("declared=true"), "box2d declared: " + r.text());
		r = c.call("save_stack");
		check(!r.error, "saved: " + r.text());
		String xml = zipText(game, "_stack.xml");
		check(xml.contains("acme.loud@^1.2.0") && xml.contains("box2d/1") && xml.contains("acme.loud@1.2.0=sha256:"), "declared and locked in the file");
		check(zipText(game, "_extensions/acme.loud/script.hts").contains("shout"), "carried in the file");

		r = c.call("remove_extension", "id", "acme.loud");
		check(!r.error && Boolean.TRUE.equals(map(r.json()).get("wasCarried")), "removed: " + r.text());
		r = c.call("remove_extension", "id", "box2d");
		check(!r.error, "box2d removed: " + r.text());
		r = c.call("remove_extension", "id", "acme.loud");
		check(r.error && r.text().contains("does not declare"), "not twice: " + r.text());
		r = c.call("save_stack");
		check(!r.error, "saved again: " + r.text());
		xml = zipText(game, "_stack.xml");
		check(!xml.contains("acme.loud") && !xml.contains("box2d/1"), "no longer declared");
		check(zipText(game, "_extensions/acme.loud/script.hts") == null, "no longer carried");
		check(pkg.isFile(), "still installed");
	}
}
