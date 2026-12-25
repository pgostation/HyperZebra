import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * hz mcp's file maintenance and extension making tools. unpack_stack: the open stack's file into the text form (to needed;
 * the unsaved changes noted; a text-form folder only with replace); get_stack_text: the files, one file a page at a time;
 * pack_stack: a .hzb of the folder (never over the stack open here or in another HyperZebra; replace); check_stack: ok, then a conflict left in a file;
 * migrate_stacks: an old-format stack (tests/data/formats) converted with its copy in Stack Backups, the open stack skipped,
 * dry_run. make_extension: written, packed unsigned, its checks (a message as a word, a word with no handler), refusals, use
 * (its word works; kept by save_stack "changes" and reset_stack); add_extension {file} only for a package made here;
 * update_extensions: locked to the newest installed in range (not a new major version), current the second time. Everything is
 * under a temporary folder.
 */
public class HzMcpFilesExtTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static Map<String, Object> map(Object o) { return HzMcpMediaTextTest.map(o); }
	static List<Object> list(Object o) { return HzMcpMediaTextTest.list(o); }

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-files-ext");
		Files.createDirectories(work.resolve("home"));
		// (this JVM finds HyperZebra's state folder where the server does: the extension store, Stack Backups)
		System.setProperty("user.home", work.resolve("home").toString());
		File game = work.resolve("Game.hzb").toFile();
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("new_stack", "path", game.getPath());
			check(!r.error, "made: " + r.text());
			files(c, work, game);
			extensions(c, work, game);
		}
		System.out.println("HzMcpFilesExtTest passed");
	}

	static void files(HzMcpTest.Client c, Path work, File game) throws Exception {
		check(!c.call("new_card").error, "a second card");
		check(!c.call("set_script", "object", "stack", "script", "on openStack\n  put 1 into x\nend openStack").error, "a script");
		check(!c.call("save_stack", "mode", "all").error, "saved");

		// ---- unpack_stack
		HzMcpTest.Result r = c.call("unpack_stack");
		check(r.error && r.text().contains("to:"), "to is needed: " + r.text());
		File text = work.resolve("Game text").toFile();
		check(!c.call("set_script", "object", "stack", "script", "on openStack\n  put 2 into x\nend openStack").error, "a change not saved");
		r = c.call("unpack_stack", "to", text.getPath());
		Map<String, Object> m = map(r.json());
		check(!r.error && ((Number) m.get("cards")).intValue() == 2 && ((Number) m.get("scripts")).intValue() >= 1, "unpacked: " + r.text());
		check(String.valueOf(m.get("stackNote")).contains("save_stack first"), "the unsaved change noted: " + r.text());
		check(new File(text, "stack.xml").isFile() && new File(text, StackText.MARKER).isFile() && new File(text, ".gitattributes").isFile(), "the text form written");
		check(Files.readString(text.toPath().resolve("stack.hts")).contains("put 1 into x"), "the file as saved, not the working copy");
		r = c.call("unpack_stack", "to", text.getPath());
		check(r.error && r.text().contains("replace"), "a text-form folder only with replace: " + r.text());
		Files.writeString(text.toPath().resolve("stray.txt"), "left over");
		Files.writeString(text.toPath().resolve(".git-like"), "kept");
		check(!c.call("save_stack").error, "the change saved");
		r = c.call("unpack_stack", "to", text.getPath(), "replace", true);
		check(!r.error && Boolean.TRUE.equals(map(r.json()).get("replaced")) && map(r.json()).get("stackNote") == null, "replaced: " + r.text());
		check(!new File(text, "stray.txt").exists() && new File(text, ".git-like").isFile(), "made the same as the stack, dot files kept");
		check(Files.readString(text.toPath().resolve("stack.hts")).contains("put 2 into x"), "the saved change in it");
		File notEmpty = work.resolve("Other").toFile();
		notEmpty.mkdirs();
		Files.writeString(notEmpty.toPath().resolve("notes.txt"), "mine");
		r = c.call("unpack_stack", "to", notEmpty.getPath());
		check(r.error && r.text().contains("not empty"), "never into someone's folder: " + r.text());

		// ---- get_stack_text
		r = c.call("get_stack_text", "stack", text.getPath());
		m = map(r.json());
		check(!r.error && Boolean.TRUE.equals(m.get("textForm")) && String.valueOf(m.get("files")).contains("stack.xml"), "files: " + r.text());
		r = c.call("get_stack_text");
		check(!r.error && Boolean.FALSE.equals(map(r.json()).get("textForm")) && String.valueOf(map(r.json()).get("files")).contains("stack.hts"), "the open stack's: " + r.text());
		r = c.call("get_stack_text", "file", "stack.hts");
		check(!r.error && r.texts.get(1).contains("put 2 into x"), "a file's lines: " + r.text());
		r = c.call("get_stack_text", "file", "stack.xml", "limit", 2);
		m = map(r.json());
		check(!r.error && r.texts.get(1).split("\n").length == 2 && ((Number) m.get("to")).intValue() == 2 && String.valueOf(m.get("more")).contains("offset: 3"), "a page: " + r.text());
		r = c.call("get_stack_text", "file", "nothing.xml");
		check(r.error && r.text().contains("No file"), "no such file: " + r.text());

		// ---- pack_stack
		r = c.call("pack_stack", "folder", text.getPath(), "to", game.getPath(), "replace", true);
		check(r.error && r.text().contains("open on this server"), "never over the open stack: " + r.text());
		File packed = work.resolve("Packed.hzb").toFile();
		r = c.call("pack_stack", "folder", text.getPath(), "to", packed.getPath());
		check(!r.error && StackBundle.isPacked(packed), "packed: " + r.text());
		r = c.call("pack_stack", "folder", text.getPath(), "to", packed.getPath());
		check(r.error && r.text().contains("replace"), "not over a file without replace: " + r.text());
		check(!c.call("pack_stack", "folder", text.getPath(), "to", packed.getPath(), "replace", true).error, "replaced");
		// another HyperZebra (this JVM, as the app does) has it open: its saves would write over it
		File held = StackBundle.open(packed);
		r = c.call("pack_stack", "folder", text.getPath(), "to", packed.getPath(), "replace", true);
		check(r.error && r.text().contains("HyperZebra has Packed.hzb open"), "never over a stack open in HyperZebra: " + r.text());
		r = c.call("migrate_stacks", "paths", List.of(packed.getPath()));
		check(!r.error && String.valueOf(map(r.json()).get("skipped")).contains("Packed.hzb open"), "skipped: " + r.text());
		check(!c.call("get_stack_text", "stack", packed.getPath()).error, "but read");
		// its working folder (HyperZebra's Open Stacks) is the app's: never a place to write or a stack to convert
		r = c.call("unpack_stack", "stack", packed.getPath(), "to", held.getPath(), "replace", true);
		check(r.error && r.text().contains("Open Stacks"), "not into a working folder: " + r.text());
		r = c.call("migrate_stacks", "paths", List.of(held.getParentFile().getParent()));
		check(r.error && r.text().contains("Open Stacks"), "a working folder is not converted: " + r.text());
		List<File> found = new ArrayList<>();
		HzMigrate.collect(held.getParentFile().getParentFile().getParentFile(), found, false);
		check(found.stream().noneMatch(StackBundle::inWorkBase), "hz migrate does not go into Open Stacks: " + found);
		StackBundle.discard(new File(held, "_stack.xml"));
		check(!c.call("pack_stack", "folder", text.getPath(), "to", packed.getPath(), "replace", true).error, "closed there: written");

		// ---- check_stack
		r = c.call("check_stack");
		m = map(r.json());
		check(!r.error && Boolean.TRUE.equals(m.get("ok")) && ((Number) m.get("cards")).intValue() == 2, "the open stack is fine: " + r.text());
		r = c.call("check_stack", "stack", packed.getPath());
		check(!r.error && Boolean.TRUE.equals(map(r.json()).get("ok")), "the packed one too: " + r.text());
		Path script = text.toPath().resolve("stack.hts");
		Files.writeString(script, "<<<<<<< ours\non openStack\n=======\non openStack\n  beep\n>>>>>>> theirs\nend openStack\n");
		r = c.call("check_stack", "stack", text.getPath());
		m = map(r.json());
		check(!r.error && Boolean.FALSE.equals(m.get("ok")) && String.valueOf(m.get("problems")).contains("stack.hts"), "a conflict left: " + r.text());
		r = c.call("check_stack", "fix", true);
		check(r.error && r.text().contains("text form"), "fix needs a folder: " + r.text());

		// ---- migrate_stacks
		Path old = work.resolve("old");
		CliSession.copyTree(new File("tests/data/formats/legacy-panels.hzb").toPath(), old.resolve("Legacy.hzb"));
		r = c.call("migrate_stacks", "paths", List.of(old.toString(), game.getPath()), "dry_run", true);
		m = map(r.json());
		check(!r.error && Boolean.TRUE.equals(m.get("dryRun")) && r.text().contains("would convert") && r.text().contains("Legacy.hzb"), "dry run: " + r.text());
		check(String.valueOf(m.get("skipped")).contains("open on this server"), "a dry run shows the open one skipped too: " + r.text());
		check(Files.readString(old.resolve("Legacy.hzb/_stack.xml")).contains("panelData"), "nothing written");
		r = c.call("migrate_stacks", "paths", List.of(old.toString(), game.getPath()));
		m = map(r.json());
		check(!r.error && ((Number) m.get("converted")).intValue() == 1 && String.valueOf(m.get("skipped")).contains("open on this server"), "converted, the open one skipped: " + r.text());
		check(!Files.readString(old.resolve("Legacy.hzb/_stack.xml")).contains("panelData"), "converted in place");
		check(String.valueOf(list(m.get("stacks")).get(0)).contains("asItWas"), "its copy named: " + r.text());
		r = c.call("migrate_stacks", "paths", List.of(old.toString()));
		check(!r.error && ((Number) map(r.json()).get("upToDate")).intValue() == 1, "up to date the second time: " + r.text());
		r = c.call("migrate_stacks", "paths", List.of(work.resolve("nowhere").toString()));
		check(r.error && r.text().contains("No such"), "a path not there: " + r.text());
	}

	static void extensions(HzMcpTest.Client c, Path work, File game) throws Exception {
		File folder = work.resolve("ext/textkit").toFile();
		String script = "function bracket s\n  return \"<<\" & s & \">>\"\nend bracket\n\nfunction helper\n  return 1\nend helper\n";

		// ---- the checks and refusals
		HzMcpTest.Result r = c.call("make_extension", "folder", folder.getPath(), "id", "TextKit", "version", "1.0.0", "script", script);
		check(r.error && r.text().contains("publisher.name"), "an id with a dot: " + r.text());
		r = c.call("make_extension", "folder", folder.getPath(), "id", "example.textkit", "version", "1.0", "script", script);
		check(r.error && r.text().contains("major.minor.patch"), "a version: " + r.text());
		r = c.call("make_extension", "folder", folder.getPath(), "id", "example.textkit", "version", "1.0.0", "script", script, "permissions", List.of("everything"));
		check(r.error && r.text().contains("permissions"), "a permission HyperZebra knows: " + r.text());
		r = c.call("make_extension", "folder", folder.getPath(), "id", "example.textkit", "version", "1.0.0", "script", script, "module", "calc.wasm");
		check(r.error && r.text().contains("not there"), "a module already there: " + r.text());
		check(!folder.exists(), "nothing written while refused");
		r = c.call("make_extension", "folder", folder.getPath(), "id", "example.textkit", "version", "0.9.0",
			"script", script + "on mouseUp\n  beep\nend mouseUp\n", "words", List.of("bracket", "mouseUp", "missing"));
		String problems = String.valueOf(map(r.json()).get("problems"));
		check(!r.error && problems.contains("HyperCard's own messages") && problems.contains("missing has no handler"), "the words checked: " + r.text());

		// ---- made, packed, used
		r = c.call("make_extension", "folder", folder.getPath(), "id", "example.textkit", "version", "1.0.0", "name", "Text Kit",
			"script", script, "words", List.of("bracket"), "files", Map.of("help/en.txt", "bracket(text)"), "use", true);
		Map<String, Object> m = map(r.json());
		File pkg = new File(String.valueOf(m.get("package")));
		check(!r.error && list(m.get("problems")).isEmpty() && Boolean.FALSE.equals(m.get("signed")) && pkg.isFile()
			&& pkg.getName().equals("example.textkit-1.0.0.hzext"), "made: " + r.text());
		check(String.valueOf(m.get("files")).contains("help/en.txt") && String.valueOf(m.get("note")).contains("hz ext pack"), "its files, signing the user's: " + r.text());
		check("example.textkit@^1.0.0".equals(map(m.get("used")).get("declared")), "used: " + r.text());
		check(new File(folder, "hzext.json").isFile() && Files.readString(folder.toPath().resolve("hzext.json")).contains("\"words\""), "the manifest written");
		check(ExtensionStore.readFile(pkg).wordNames.contains("bracket"), "the package reads");
		r = c.call("evaluate", "expression", "bracket(\"hi\")");
		check(r.text().contains("<<hi>>"), "its word works: " + r.text());
		check(!c.call("save_stack", "mode", "changes").error, "saved");
		check(HzMcpLanguagesTest.zipText(game, "_extensions/example.textkit/script.hts").contains("bracket"), "carried in the file");
		check(!c.call("reset_stack").error, "reset");
		r = c.call("evaluate", "expression", "bracket(\"again\")");
		check(r.text().contains("<<again>>"), "still there after a reset: " + r.text());

		// ---- add_extension {file}: only a package made here
		Map<String, byte[]> files = new TreeMap<>();
		files.put("hzext.json", "{\"id\":\"other.thing\",\"name\":\"Thing\",\"version\":\"1.0.0\",\"permissions\":[]}".getBytes(StandardCharsets.UTF_8));
		files.put("script.hts", "function thing\n  return 1\nend thing\n".getBytes(StandardCharsets.UTF_8));
		File foreign = work.resolve("thing.hzext").toFile();
		Files.write(foreign.toPath(), ExtensionStore.zip(files));
		r = c.call("add_extension", "file", foreign.getPath());
		check(r.error && r.text().contains("install_extension"), "someone else's is the user's to install: " + r.text());

		// ---- update_extensions: the newest installed in range
		install("acme.loud", "1.0.0", "\"1.0\"");
		r = c.call("add_extension", "id", "acme.loud");
		check(!r.error && "1.0.0".equals(map(r.json()).get("locked")), "1.0.0: " + r.text());
		install("acme.loud", "1.1.0", "\"1.1\"");
		install("acme.loud", "2.0.0", "\"2.0\"");
		r = c.call("update_extensions");
		m = map(r.json());
		check(!r.error && list(m.get("updated")).size() == 1 && "1.1.0".equals(map(list(m.get("updated")).get(0)).get("to"))
			&& String.valueOf(m.get("current")).contains("example.textkit"), "1.1.0, not 2.0.0: " + r.text());
		r = c.call("evaluate", "expression", "loudVersion()");
		check(r.text().contains("1.1"), "the new version runs: " + r.text());
		r = c.call("update_extensions", "id", "acme.loud");
		check(!r.error && list(map(r.json()).get("updated")).isEmpty() && String.valueOf(map(r.json()).get("current")).contains("acme.loud 1.1.0"), "current: " + r.text());
		r = c.call("update_extensions", "id", "box2d");
		check(r.error && r.text().contains("official"), "official ones come with HyperZebra: " + r.text());
		check(!c.call("save_stack", "mode", "changes").error, "saved");
		check(HzMcpLanguagesTest.zipText(game, "_stack.xml").contains("acme.loud@1.1.0=sha256:"), "locked in the file");
		check(!c.call("reset_stack").error, "reset");
		r = c.call("evaluate", "expression", "loudVersion()");
		check(r.text().contains("1.1"), "kept over a reset: " + r.text());
	}

	/** A package installed on this computer, as the user's File ▸ Extensions… would */
	static void install(String id, String version, String says) throws Exception {
		Map<String, byte[]> files = new TreeMap<>();
		files.put("hzext.json", ("{\"id\":\"" + id + "\",\"name\":\"Loud\",\"version\":\"" + version + "\",\"words\":[\"loudVersion\"],\"permissions\":[]}").getBytes(StandardCharsets.UTF_8));
		files.put("script.hts", ("function loudVersion\n  return " + says + "\nend loudVersion\n").getBytes(StandardCharsets.UTF_8));
		File pkg = new File(new File(new File(ExtensionStore.folder(), "packages"), id), version + ".hzext");
		pkg.getParentFile().mkdirs();
		Files.write(pkg.toPath(), ExtensionStore.zip(files));
	}
}
