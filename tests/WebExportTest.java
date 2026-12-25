import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * File > Export for Web… (WebExport): the folder has the player's files, README.txt and the stack packed as <its name>.hzb
 * (mimetype first, then the stack file), with the icons its buttons use from a stack it uses (Home) copied in and listed;
 * an icon found nowhere is named in the notes; an existing folder is not overwritten; a folder's own mimetype file is not
 * packed twice. Headless: the stack is opened as the
 * browser player opens it. P4-6: the player with the 68K VM (player-68k.wasm) goes only with a stack that has 68K externals,
 * named on the page (data-wasm) and in the README; a player folder without it gives a note instead. Export for Apple Devices
 * (AppleExport) takes such a stack too, with the 68K player in the app.
 */
public class WebExportTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static void deleteTree(Path p) throws java.io.IOException {
		try (java.util.stream.Stream<Path> all = Files.walk(p)) { for (Path q : (Iterable<Path>) all.sorted(java.util.Comparator.reverseOrder())::iterator) Files.delete(q); }
	}

	/**
	 * A stack shown translated (Translation Settings: Show translation) takes the translations of its texts the cache has
	 * (Resource Translation…, AI Chat…) into the copy as Languages/<tag>.po, which the browser player reads (StackLanguages):
	 * the browser has no cache. Off, nothing is added.
	 */
	static void checkCachedTranslations(OStack stack, File player, Path dir) throws Exception {
		File stackFile = StackTranslation.fileOf(stack);
		String text = null;
		Translation.Kind kind = null;
		for (Translation.ProgramText g : StackTranslation.stackTexts(stack)) for (String l : g.lines) if (text == null && !l.trim().isEmpty()) { text = l; kind = g.kind; }
		check(text != null, "the Probe stack has texts to translate");
		String from = StackTranslation.languageGuess(stack), to = from.equals("ja") ? "en" : "ja";
		String key = (kind == Translation.Kind.MENU ? "M\t" : kind == Translation.Kind.UI ? "U\t" : "T\t") + text.trim();
		Translation.cache(from, to, Translation.ENGINE_TRANSLATION).put(key, "訳された " + text.trim());
		try {
			File off = dir.resolve("Probe Web untranslated").toFile();
			WebExport.export(stack, player, off);
			try (ZipFile zip = new ZipFile(new File(off, WebExport.stackFileName(stack)))) { check(zip.getEntry("Languages/" + to + ".po") == null, "translation off: no catalog added"); }
			StackTranslation.setOn(stackFile, true);
			File on = dir.resolve("Probe Web translated").toFile();
			WebExport.export(stack, player, on);
			try (ZipFile zip = new ZipFile(new File(on, WebExport.stackFileName(stack)))) {
				ZipEntry po = zip.getEntry("Languages/" + to + ".po");
				check(po != null, "the cache's translations go in as Languages/" + to + ".po");
				java.util.Map<String, String> entries = International.Catalog.read(new java.io.InputStreamReader(zip.getInputStream(po), StandardCharsets.UTF_8)).entries;
				check(("訳された " + text.trim()).equals(StackLanguages.lookup(entries, text)), "the text's translation: " + entries);
			}
		} finally {
			for (String n : new String[]{"Probe Web untranslated", "Probe Web translated"}) if (Files.exists(dir.resolve(n))) deleteTree(dir.resolve(n));
			StackTranslation.setOn(stackFile, false);
			Translation.cache(from, to, Translation.ENGINE_TRANSLATION).remove(key);
		}
	}

	/** LUTIA's answer put together from variables: its written lines are texts, its lines with values patterns. */
	static void checkDialogTemplates() {
		java.util.Set<String> out = new java.util.LinkedHashSet<>(), templates = new java.util.LinkedHashSet<>();
		StackTranslation.addDialogTexts(out, templates, List.of(
			"  answer \"　　-操作方法-\"&return& LRKEY&\"で左右に動き、\"&return& JMPKEY&\"でジャンプします。\"&JMPKEY&\"を長く押していると高くジャンプできます。\""));
		check(out.contains("　　-操作方法-"), "the written line: " + out);
		check(templates.equals(new java.util.LinkedHashSet<>(List.of("{1}で左右に動き、", "{1}でジャンプします。{1}を長く押していると高くジャンプできます。"))), "two lines with values: " + templates);
		out.clear(); templates.clear();
		StackTranslation.addDialogTexts(out, templates, List.of(
			"ask JUNI &\"位です！\" & return & \"あなたの名前を入れてください。\" with LASTNAME",
			"answer \"ステージクリア！\" & return & \"タイム：\" & JIKAN"));
		check(out.containsAll(List.of("あなたの名前を入れてください。", "ステージクリア！")), "written lines: " + out);
		check(templates.equals(new java.util.LinkedHashSet<>(List.of("{1}位です！", "タイム：{1}"))), "templates: " + templates);
		// a catalog's templates show texts made at run time with their own values
		java.util.Map<String, String> po = new java.util.HashMap<>();
		po.put("{1}位です！", "You are number {1}!");
		po.put("タイム：{1}", "Time: {1}");
		po.put("{1}でジャンプします。{1}を長く押していると高くジャンプできます。", "Jump with {1}. Hold {1} to jump higher.");
		po.put("{1}", "nothing");
		check("You are number 3!".equals(StackLanguages.lookup(po, "3位です！")), "3位です！");
		check("Time: 12.5".equals(StackLanguages.lookup(po, "タイム：12.5")), "タイム：12.5");
		check("Jump with Z. Hold Z to jump higher.".equals(StackLanguages.lookup(po, "Zでジャンプします。Zを長く押していると高くジャンプできます。")), "same value twice");
		check(StackLanguages.lookup(po, "Zでジャンプします。Xを長く押していると高くジャンプできます。") == null, "different values for {1}");
		check(StackLanguages.lookup(po, "位です！") == null, "an empty value");
		check(StackLanguages.lookup(po, "ほかの文") == null, "{1} alone matches nothing");
		check(!StackLanguages.Template.keepsValues("{1}位です！", "You are number one!"), "a translation that lost {1}");
		check(!StackLanguages.Template.keepsValues("{1}でジャンプ。{1}を長く", "Jump with {1}. { If you press 1} long"), "a value broken up");
		check(StackLanguages.Template.keepsValues("{1}でジャンプ。{1}を長く", "Jump with {1}. Hold {1}"), "both values kept");
	}

	public static void main(String[] args) throws Exception {
		// a stack whose scripts name stack Home itself takes Home along (Window Tools installs itself in Home's script)
		check(WebExport.namesHomeStack(List.of("<script>get the script of stack Home</script>")), "the script of stack Home");
		check(WebExport.namesHomeStack(List.of("<script>set the script of stack &quot;home&quot; to s</script>")), "stack \"home\"");
		check(!WebExport.namesHomeStack(List.of("<script>put the script of stack homeScript into s\ngo home</script>")), "a variable homeScript, go home");
		checkGamepadKeys();
		checkDialogTemplates();
		// 3D (scene3d.js and the VR button): saved in the stack, or made by a script when a card opens (Prism Isles)
		check(WebExport.has3D(List.of("<card><world3d></world3d></card>")), "a saved 3D space");
		check(WebExport.has3D(List.of("<script>on openCard\n  create model3D &quot;Box&quot;\nend openCard</script>")), "a script that makes 3D");
		check(!WebExport.has3D(List.of("<text>model3D in a field</text><script>on mouseUp\n  beep\nend mouseUp</script>")), "3D words outside scripts");
		Path dir = Files.createTempDirectory("hzwebexport");
		Path stackDir = dir.resolve("Probe.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stackDir);
		// (a folder unpacked from a .hzb by hand keeps its mimetype: the packed copy has one only)
		Files.write(stackDir.resolve("mimetype"), StackBundle.MIME_TYPE.getBytes(StandardCharsets.US_ASCII));
		// two buttons get icons the stack does not have: 1011 (in "Home" below) and 4242 (nowhere)
		Path xml = stackDir.resolve("_stack.xml");
		String text = new String(Files.readAllBytes(xml), StandardCharsets.UTF_8);
		text = text.replaceFirst("<icon>0</icon>", "<icon>1011</icon>").replaceFirst("<icon>0</icon>", "<icon>4242</icon>");
		// and a script plays Home's "Boing" and a sound found nowhere
		text = text.replaceFirst("<script></script>", "<script>on mouseUp\nplay \"Boing\" \"c d\"\nplay harpsichord\nend mouseUp</script>");
		Files.write(xml, text.getBytes(StandardCharsets.UTF_8));

		PlayerLoop.setUp(new PlayerSim(), "en");
		OStack stack = new OStack(null);
		stack.rsrc = new Rsrc(stack);
		HZ.setStack(stack);
		check(HeadlessStacks.open(stack, stackDir.toString(), false), "the stack opened");

		Path homeDir = Files.createDirectories(dir.resolve("Home.hzb"));
		byte[] icon = new byte[256];
		for (int i = 0; i < 128; i++) icon[i] = (byte) 0xAA;
		Files.write(homeDir.resolve("ICON_1011.data"), icon);
		OStack home = new OStack(null);
		home.file = homeDir.resolve("_stack.xml").toFile();
		home.rsrc = new Rsrc(home);
		home.rsrc.addResource(1011, "ICON", "", "ICON_1011.data", "0", "0");
		byte[] boing = CorePlayerTest.snd(11025, 74, 500);
		Files.write(homeDir.resolve("SND_129.data"), boing);
		home.rsrc.addResource(129, "SND", "Boing", "SND_129.data", "0", "0");
		stack.usingStacks.add(home);

		File player = Files.createDirectories(dir.resolve("WebPlayer")).toFile();
		for (String n : WebExport.PLAYER_FILES) Files.write(new File(player, n).toPath(), ("<html lang=\"en\">player file " + n).getBytes(StandardCharsets.UTF_8));
		Files.write(new File(player, WebExport.PLAYER_68K).toPath(), "the 68K player".getBytes(StandardCharsets.UTF_8));
		Files.write(new File(player, WebExport.UNBROTLI).toPath(), "the Brotli decoder".getBytes(StandardCharsets.UTF_8));
		check(WebExport.hasPlayer(player), "the player folder is complete");
		// HyperZebra's language catalogs beside the player (tools/wasm-core/build.sh: lang/*.po and index.txt)
		Files.createDirectories(new File(player, WebExport.LANG_FOLDER).toPath());
		Files.write(new File(player, "lang/ja.po").toPath(), "msgid \"Go\"\nmsgstr \"ゴー\"\n".getBytes(StandardCharsets.UTF_8));
		Files.write(new File(player, "lang/index.txt").toPath(), "ja\n".getBytes(StandardCharsets.UTF_8));

		File out = dir.resolve("Probe Web").toFile();
		List<String> notes = WebExport.export(stack, player, out); // (its stand-in sw.js has no files to keep: no app; that is checked below)
		String file = WebExport.stackFileName(stack);
		check(file.equals(stack.name + ".hzb"), "the stack's file is named after it: " + file);
		for (String n : WebExport.PLAYER_FILES) {
			String copied = new String(Files.readAllBytes(new File(out, n).toPath()), StandardCharsets.UTF_8);
			String want = n.equals("index.html") ? "<html lang=\"en\" data-stack=\"" + file + "\">player file " + n : "<html lang=\"en\">player file " + n;
			check(copied.equals(want), "copied " + n + ": " + copied);
		}
		check(new String(Files.readAllBytes(new File(out, "README.txt").toPath()), StandardCharsets.UTF_8).contains("web server"), "README.txt");
		check(notes.size() == 1 && notes.get(0).contains("4242") && !notes.get(0).contains("1011"), "the missing icon is named: " + notes);
		check(!new File(out, WebExport.PLAYER_68K).exists(), "no 68K player for a stack without 68K externals");
		check(new File(out, WebExport.UNBROTLI).isFile(), "the Brotli decoder goes with the (compressed) player");
		check(new String(Files.readAllBytes(new File(out, "lang/ja.po").toPath()), StandardCharsets.UTF_8).contains("ゴー")
			&& new File(out, "lang/index.txt").isFile(), "the language catalogs go with the player");
		// the menu bar: on the page unless the export leaves it out (data-menubar="hidden")
		check(!new String(Files.readAllBytes(new File(out, "index.html").toPath()), StandardCharsets.UTF_8).contains("data-menubar"), "the menu bar shows by default");
		// an app for phones (INPUT-TOUCH-PWA-SPEC-ja.md §5): the manifest, the icons, the page's head, sw.js with this export's
		// version and files (kept for offline), with the player's real sw.js and a page with a head
		File appPlayer = Files.createDirectories(dir.resolve("WebPlayerApp")).toFile();
		for (String n : WebExport.PLAYER_FILES) Files.write(new File(appPlayer, n).toPath(), ("player file " + n).getBytes(StandardCharsets.UTF_8));
		Files.write(new File(appPlayer, "index.html").toPath(), "<!doctype html>\n<html lang=\"en\">\n<head>\n<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>HyperZebra Player</title>\n</head></html>".getBytes(StandardCharsets.UTF_8));
		Files.copy(java.nio.file.Paths.get("tools/wasm-core/web/sw.js"), new File(appPlayer, "sw.js").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		File appOut = dir.resolve("Probe App").toFile();
		WebExport.export(stack, appPlayer, appOut);
		String app = new String(Files.readAllBytes(new File(appOut, "manifest.webmanifest").toPath()), StandardCharsets.UTF_8);
		check(app.contains("\"start_url\": \"index.html\"") && app.contains("\"display\": \"fullscreen\"") && app.contains("\"purpose\": \"maskable\""), "the manifest: " + app);
		for (String iconFile : new String[]{"icon-192.png", "icon-512.png", "maskable-512.png", "apple-touch-icon.png"}) {
			java.awt.image.BufferedImage im = javax.imageio.ImageIO.read(new File(appOut, "icons/" + iconFile));
			check(im != null && im.getWidth() == im.getHeight() && im.getWidth() >= 180, "the icon " + iconFile);
		}
		String appPage = new String(Files.readAllBytes(new File(appOut, "index.html").toPath()), StandardCharsets.UTF_8);
		check(appPage.contains("<link rel=\"manifest\" href=\"manifest.webmanifest\">") && appPage.contains("apple-touch-icon") && appPage.contains("viewport-fit=cover")
			&& appPage.contains("data-pwa=\"1\"") && appPage.contains("<title>" + stack.name.replace("&", "&amp;") + "</title>"), "the page's head: " + appPage);
		String worker = new String(Files.readAllBytes(new File(appOut, "sw.js").toPath()), StandardCharsets.UTF_8);
		check(!worker.contains("const VERSION = \"dev\";") && worker.contains("\"index.html\"") && worker.contains("\"player.wasm\"") && worker.contains("\"manifest.webmanifest\"")
			&& worker.contains("\"icons/icon-192.png\"") && !worker.contains("\"README.txt\""), "sw.js: this export's version and files");
		WebExport.Options noApp = new WebExport.Options();
		noApp.pwa = false;
		File outNoApp = dir.resolve("Probe no app").toFile();
		WebExport.export(stack, appPlayer, outNoApp, noApp);
		check(!new File(outNoApp, "manifest.webmanifest").exists() && new String(Files.readAllBytes(new File(outNoApp, "sw.js").toPath()), StandardCharsets.UTF_8).contains("const VERSION = \"dev\";"), "not an app: as before");
		for (File f : new File[]{appOut, outNoApp, appPlayer})
			try (java.util.stream.Stream<Path> w = Files.walk(f.toPath())) { w.sorted(java.util.Comparator.reverseOrder()).forEach(q -> q.toFile().delete()); }
		WebExport.Options noBar = new WebExport.Options();
		noBar.menuBar = false;
		// the game pad's keys the author chose (the Probe reads none held: no pad of its own)
		noBar.gamepad = List.of("left", "right", "z", "x");
		// the speed limit the page plays at (the stack's Individual Stack Settings by default; none for the Probe)
		noBar.mips = 12.5;
		File outNoBar = dir.resolve("Probe Web no bar").toFile();
		WebExport.export(stack, player, outNoBar, noBar);
		String pageNoBar = new String(Files.readAllBytes(new File(outNoBar, "index.html").toPath()), StandardCharsets.UTF_8);
		check(pageNoBar.startsWith("<html lang=\"en\" data-stack=\"" + file + "\" data-menubar=\"hidden\" data-gamepad=\"left,right,z,x\" data-mips=\"12.5\">"), "no menu bar, the chosen pad keys, the speed: the page says so: " + pageNoBar);
		check(new String(Files.readAllBytes(new File(outNoBar, "README.txt").toPath()), StandardCharsets.UTF_8).contains("12.5 MIPS"), "README.txt names the speed limit");
		check(!new String(Files.readAllBytes(new File(out, "index.html").toPath()), StandardCharsets.UTF_8).contains("data-mips"), "no speed limit: no data-mips");
		try (java.util.stream.Stream<Path> w = Files.walk(outNoBar.toPath())) { w.sorted(java.util.Comparator.reverseOrder()).forEach(q -> q.toFile().delete()); }
		checkCachedTranslations(stack, player, dir);

		try (ZipFile zip = new ZipFile(new File(out, file))) {
			List<String> names = new ArrayList<>();
			for (java.util.Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) names.add(e.nextElement().getName());
			check(names.size() > 2 && names.get(0).equals("mimetype") && names.get(1).equals("_stack.xml"), "mimetype, then the stack file: " + names.subList(0, Math.min(3, names.size())));
			check(names.contains("ICON_1011.data"), "Home's icon is in the stack");
			check(java.util.Arrays.equals(zip.getInputStream(zip.getEntry("ICON_1011.data")).readAllBytes(), icon), "the icon's bytes");
			String packed = new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
			check(packed.matches("(?s).*<media>\\s*<id>1011</id>\\s*<type>ICON</type>\\s*<name></name>\\s*<file>ICON_1011\\.data</file>.*"), "the icon is listed");
			check(!packed.contains("<id>4242</id>"), "no entry for the missing icon");
			check(names.contains("SND_129.data") && java.util.Arrays.equals(zip.getInputStream(zip.getEntry("SND_129.data")).readAllBytes(), boing), "Home's Boing is in the stack");
			check(packed.matches("(?s).*<media>\\s*<id>129</id>\\s*<type>SND</type>\\s*<name>Boing</name>\\s*<file>SND_129\\.data</file>.*"), "Boing is listed");
			check(!packed.toLowerCase().contains("<name>harpsichord</name>"), "nothing for a sound found nowhere");
		}
		// the packed stack opens as the player opens it, and the icon is the stack's own now
		OStack again = new OStack(null);
		again.rsrc = new Rsrc(again);
		HZ.setStack(again);
		check(HeadlessStacks.open(again, new File(out, file).getPath(), false), "the exported stack opens");
		check(again.rsrc.rsrcIdMap.get("ICON1011") != null, "ICON 1011 is the exported stack's");
		check(HzImages.icon(again, 1011) != null, "the player finds the icon");
		check(again.rsrc.findByNameAll("boing", "SND") != null, "the exported stack has Boing");

		boolean refused = false;
		try { WebExport.export(stack, player, out); } catch (java.io.IOException e) { refused = true; }
		check(refused, "an existing folder is not overwritten");

		// play inst … with the sound's name in a global (HyperMusic v1.5: put "flute" into inst): the quoted words that name
		// a sound of a stack in use go along, other quoted words do not
		byte[] flute = CorePlayerTest.snd(11025, 57, 400);
		Files.write(homeDir.resolve("SND_146.data"), flute);
		home.rsrc.addResource(146, "SND", "flute", "SND_146.data", "0", "0");
		Path soundsDir = Files.createTempDirectory("hzwebexportsounds");
		Path varDir = Files.createDirectories(soundsDir.resolve("byvariable"));
		File varXml = varDir.resolve("_stack.xml").toFile();
		Files.write(varXml.toPath(), ("<stackfile><script>on openStack\nglobal inst\nput &quot;flute&quot; into inst\nanswer &quot;Welcome!&quot;\nend openStack</script>"
			+ "<script>on mouseUp\nglobal inst, temp\nplay inst tempo temp cd field &quot;music&quot;\nend mouseUp</script></stackfile>").getBytes(StandardCharsets.UTF_8));
		WebExport.addUsedSounds(stack, varXml);
		String varText = new String(Files.readAllBytes(varXml.toPath()), StandardCharsets.UTF_8);
		check(varText.matches("(?s).*<media>\\s*<id>146</id>\\s*<type>SND</type>\\s*<name>flute</name>\\s*<file>SND_146\\.data</file>.*")
			&& java.util.Arrays.equals(Files.readAllBytes(varDir.resolve("SND_146.data")), flute), "the flute a variable plays is in the stack: " + varText);
		check(!varText.contains("<name>Boing</name>") && !varText.contains("<name>music</name>"), "no other sound: " + varText);
		// a stack that names its sounds after play takes no extra ones from other quoted words
		Path litDir = Files.createDirectories(soundsDir.resolve("byname"));
		File litXml = litDir.resolve("_stack.xml").toFile();
		Files.write(litXml.toPath(), "<stackfile><script>on mouseUp\nplay &quot;Boing&quot;\nput &quot;flute&quot; into x\nend mouseUp</script></stackfile>".getBytes(StandardCharsets.UTF_8));
		WebExport.addUsedSounds(stack, litXml);
		String litText = new String(Files.readAllBytes(litXml.toPath()), StandardCharsets.UTF_8);
		check(litText.contains("<name>Boing</name>") && !litText.contains("<name>flute</name>"), "only the sound play names: " + litText);
		deleteTree(soundsDir);

		// HyperCard 2.4's own Movie XCMD needs the 68K player's decoders too
		check(WebExport.usesBuiltInMovie("<script>on openStack\n  open movie &quot;Intro.mov&quot;\nend openStack</script>")
			&& WebExport.usesBuiltInMovie("<text>x</text><script>on mouseUp\n\tMovie &quot;BGM&quot;,&quot;windoid&quot;\nend mouseUp</script>"), "open movie and Movie use the built-in Movie XCMD");
		check(!WebExport.usesBuiltInMovie("<script>on mouseUp\n  put the movie of window 1 into m\n  -- movie notes\n  play movie 1\nend mouseUp</script><text>Movie を開く</text>"), "other mentions of movies do not, nor a field's text");
		// a stack with a 68K XFCN: the 68K player goes with it
		String withXfcn = new String(Files.readAllBytes(xml), StandardCharsets.UTF_8).replace("</stackfile>",
			"\t<externalcommand type=\"function\" platform=\"mac68k\" id=\"1\" size=\"2\" name=\"Nop\" file=\"XFCN_68k_1_Nop.data\"/>\n</stackfile>");
		Files.write(xml, withXfcn.getBytes(StandardCharsets.UTF_8));
		Files.write(stackDir.resolve("XFCN_68k_1_Nop.data"), new byte[] {0x4e, 0x75});
		File out68k = dir.resolve("Probe Web 68K").toFile();
		List<String> notes68k = WebExport.export(stack, player, out68k);
		check(new String(Files.readAllBytes(new File(out68k, WebExport.PLAYER_68K).toPath()), StandardCharsets.UTF_8).equals("the 68K player"), "the 68K player is copied");
		check(!new File(out68k, "player.wasm").exists(), "the page with the 68K player has no player.wasm (it loads only the 68K one)");
		String page68k = new String(Files.readAllBytes(new File(out68k, "index.html").toPath()), StandardCharsets.UTF_8);
		check(page68k.startsWith("<html lang=\"en\" data-stack=\"" + file + "\" data-wasm=\"player-68k.wasm\">"), "the page names the 68K player: " + page68k);
		String readme68k = new String(Files.readAllBytes(new File(out68k, "README.txt").toPath()), StandardCharsets.UTF_8);
		check(readme68k.contains(WebExport.PLAYER_68K) && readme68k.contains("run as 68K code"), "the README tells of it");
		check(notes68k.equals(notes), "no other note: " + notes68k);
		// Export for Apple Devices (REALITYKIT-SPEC-ja.md §10.12): the app takes the same stack, with the 68K player
		Path appleDir = Files.createTempDirectory("hzwebexport-apple");
		File apple = appleDir.resolve("Probe Apple").toFile();
		AppleExport.Settings appleSettings = new AppleExport.Settings();
		appleSettings.appName = "Probe";
		appleSettings.bundleId = "com.example.probe";
		AppleExport.write(stack, player, new File("native/apple"), apple, appleSettings, new WebExport.Options(), false);
		File appleWeb = new File(apple, "HZPlayer/web");
		check(new String(Files.readAllBytes(new File(appleWeb, WebExport.PLAYER_68K).toPath()), StandardCharsets.UTF_8).equals("the 68K player"), "the app has the 68K player");
		check(new String(Files.readAllBytes(new File(appleWeb, "index.html").toPath()), StandardCharsets.UTF_8).contains(" data-wasm=\"player-68k.wasm\""), "the app's page names it");
		try (ZipFile zip = new ZipFile(new File(appleWeb, file))) { check(zip.getEntry("XFCN_68k_1_Nop.data") != null, "the app's stack has its XFCN"); }
		deleteTree(appleDir);
		// Xcode leaves "._name" files out of an app: kept under another name, which the app's server gives for "._name"
		Path forks = Files.createTempDirectory("hzwebexport-forks");
		Files.createDirectories(forks.resolve("Movies"));
		Files.writeString(forks.resolve("Movies/._Intro"), "fork");
		Files.writeString(forks.resolve("Movies/Intro"), "data");
		AppleExport.renameSidecars(forks);
		check(!Files.exists(forks.resolve("Movies/._Intro")) && Files.readString(forks.resolve("Movies/" + AppleExport.FORK_PREFIX + "Intro")).equals("fork")
			&& Files.readString(forks.resolve("Movies/Intro")).equals("data"), "the resource fork's file is renamed");
		check(Files.readString(Path.of("native/apple/HZPlayer/LocalServer.swift")).contains("\"" + AppleExport.FORK_PREFIX + "\""), "the app's server asks for that name");
		deleteTree(forks);
		// a player folder without it: the externals do nothing, and the note says so
		Files.delete(new File(player, WebExport.PLAYER_68K).toPath());
		File outNo68k = dir.resolve("Probe Web no 68K").toFile();
		List<String> notesNo68k = WebExport.export(stack, player, outNo68k);
		check(!new File(outNo68k, WebExport.PLAYER_68K).exists() && !new String(Files.readAllBytes(new File(outNo68k, "index.html").toPath()), StandardCharsets.UTF_8).contains("data-wasm"), "no 68K player to copy, none named");
		check(notesNo68k.size() == 2 && notesNo68k.stream().anyMatch(n -> n.contains("68K web player")), "the note says the externals do nothing: " + notesNo68k);
		check(!new String(Files.readAllBytes(new File(outNo68k, "README.txt").toPath()), StandardCharsets.UTF_8).contains("run as 68K code"), "the README does not promise them");

		String[] left = dir.toFile().list();
		check(left != null && left.length == 6, "nothing else is left beside the folders: " + java.util.Arrays.toString(left));

		// a stack with a password: its sealed _stack.xml and pictures go plain into the export (the player opens no sealed file)
		Path sealedDir = Files.createTempDirectory("hzwebexport-sealed");
		Path sealedStack = sealedDir.resolve("Sealed.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), sealedStack);
		OStack sealed = new OStack(null);
		sealed.rsrc = new Rsrc(sealed);
		HZ.setStack(sealed);
		check(HeadlessStacks.open(sealed, sealedStack.toString(), false), "the stack to seal opened");
		Path sealedXml = sealedStack.resolve("_stack.xml");
		byte[] plainXml = Files.readAllBytes(sealedXml);
		byte[] picture = "a picture's bytes".getBytes(StandardCharsets.US_ASCII);
		sealed.contentKey = new byte[32];
		for (int i = 0; i < 32; i++) sealed.contentKey[i] = (byte) (i * 7 + 1);
		Files.write(sealedStack.resolve("BMAP_1.png"), StackSeal.sealContent(picture, sealed.contentKey));
		sealed.setPassword("joid");
		Files.write(sealedXml, StackSeal.seal(plainXml, null)); // a password only: HyperZebra's key
		File outSealed = sealedDir.resolve("Sealed Web").toFile();
		List<String> notesSealed = WebExport.export(sealed, player, outSealed);
		check(notesSealed.stream().noneMatch(n -> n.contains("Private Access")), "no Private Access note: " + notesSealed);
		try (ZipFile zip = new ZipFile(new File(outSealed, WebExport.stackFileName(sealed)))) {
			check(java.util.Arrays.equals(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), plainXml), "the stack file is plain");
			check(java.util.Arrays.equals(zip.getInputStream(zip.getEntry("BMAP_1.png")).readAllBytes(), picture), "the picture is plain");
		}
		check(StackSeal.isSealed(Files.readAllBytes(sealedXml)) && StackSeal.isSealed(Files.readAllBytes(sealedStack.resolve("BMAP_1.png"))), "the stack itself stays sealed");
		OStack opened = new OStack(null);
		opened.rsrc = new Rsrc(opened);
		HZ.setStack(opened);
		check(HeadlessStacks.open(opened, new File(outSealed, WebExport.stackFileName(sealed)).getPath(), false), "the exported sealed stack opens");
		// Private Access: sealed with the password it was opened with, and the note says it does not apply in the browser
		sealed.setPrivateAccess(true);
		Files.write(sealedXml, StackSeal.seal(plainXml, "joid"));
		File outPrivate = sealedDir.resolve("Private Web").toFile();
		List<String> notesPrivate = WebExport.export(sealed, player, outPrivate);
		check(notesPrivate.stream().anyMatch(n -> n.contains("Private Access")), "the Private Access note: " + notesPrivate);
		try (ZipFile zip = new ZipFile(new File(outPrivate, WebExport.stackFileName(sealed)))) {
			check(java.util.Arrays.equals(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), plainXml), "the Private Access stack file is plain");
		}
		// the other stacks of the work: the stacks beside it its scripts name ("My Lib"), and those that one names (stack Deep,
		// a single-file .hzb), go with it; a stack no script names does not
		Path workDir = Files.createTempDirectory("hzwebexport-work");
		Path mainStack = workDir.resolve("Main.hzb"), lib = workDir.resolve("My Lib.hzb"), deepFolder = workDir.resolve("deep-src.hzb");
		for (Path p : new Path[] {mainStack, lib, deepFolder, workDir.resolve("Unrelated.hzb")}) NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), p);
		Path mainXml = mainStack.resolve("_stack.xml"), libXml = lib.resolve("_stack.xml");
		Files.write(mainXml, new String(Files.readAllBytes(mainXml), StandardCharsets.UTF_8).replaceFirst("<script></script>", "<script>on openStack\nstart using stack &quot;my lib&quot;\nend openStack</script>").getBytes(StandardCharsets.UTF_8));
		Files.write(libXml, new String(Files.readAllBytes(libXml), StandardCharsets.UTF_8).replaceFirst("<script></script>", "<script>on mouseUp\ngo stack Deep\nend mouseUp</script>").getBytes(StandardCharsets.UTF_8));
		StackBundle.packFolder(deepFolder.toFile(), workDir.resolve("Deep.hzb").toFile());
		// a stack in a folder beside it, given by that folder and name (FROMINE VR2: pathOfMe() & "DATA:fvr2_engine")
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), workDir.resolve("DATA/Engine.hzb"));
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), workDir.resolve("DATA/Unnamed.hzb"));
		Files.write(libXml, new String(Files.readAllBytes(libXml), StandardCharsets.UTF_8).replaceFirst("<script></script>", "<script>on openStack\nstart using stack (myPath() &amp; &quot;DATA:Engine&quot;)\nend openStack</script>").getBytes(StandardCharsets.UTF_8));
		deleteTree(deepFolder);
		OStack mainOpen = new OStack(null);
		mainOpen.rsrc = new Rsrc(mainOpen);
		HZ.setStack(mainOpen);
		check(HeadlessStacks.open(mainOpen, mainStack.toString(), false), "the main stack opened");
		File outWork = workDir.resolve("Main Web").toFile();
		List<String> notesWork = WebExport.export(mainOpen, player, outWork, workDir.toFile(), mainStack.toFile());
		check(new File(outWork, "My Lib.hzb").isFile() && new File(outWork, "Deep.hzb").isFile() && !new File(outWork, "Unrelated.hzb").exists(), "the stacks it names go with it: " + java.util.Arrays.toString(outWork.list()));
		check(new File(outWork, "DATA/Engine.hzb").isFile() && !new File(outWork, "DATA/Unnamed.hzb").exists(), "and the one in its folder: " + java.util.Arrays.toString(new File(outWork, "DATA").list()));
		String pageWork = new String(Files.readAllBytes(new File(outWork, "index.html").toPath()), StandardCharsets.UTF_8);
		check(pageWork.contains(" data-others=\"My Lib.hzb|DATA/Engine.hzb|Deep.hzb\""), "the page names them: " + pageWork.substring(0, Math.min(220, pageWork.length())));
		check(notesWork.isEmpty(), "no note: " + notesWork);
		try (ZipFile zip = new ZipFile(new File(outWork, "Deep.hzb"))) {
			check(zip.entries().nextElement().getName().equals("mimetype") && zip.getEntry("_stack.xml") != null, "a packed stack");
		}
		OStack deepOpen = new OStack(null);
		deepOpen.rsrc = new Rsrc(deepOpen);
		HZ.setStack(deepOpen);
		check(HeadlessStacks.open(deepOpen, new File(outWork, "Deep.hzb").getPath(), false), "it opens as the player opens it");
		// folders the scripts name as path parts go whole, empty ones too (RAVEN -Wings ZERO-: getPath("Res") gives
		// ":Resource Stacks:", MtFilesInFldr lists the stacks there while it runs; FolderCheck needs "BGM Movies")
		check(WebExport.namesFolder("put \":resource stacks:\" after it", "Resource Stacks")
			&& WebExport.namesFolder("put \"resource stacks,bgm movies,maps\" into f", "BGM Movies")
			&& !WebExport.namesFolder("put \"the maps here\" into f", "Maps") && !WebExport.namesFolder("\"ab\"", "ab") && !WebExport.namesFolder("myPath() & \"data:engine\"", "DATA"), "namesFolder");
		Path ravenDir = Files.createTempDirectory("hzwebexport-raven");
		Path raven = ravenDir.resolve("Raven.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), raven);
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), ravenDir.resolve("Resource Stacks/ Rsrc.hzb"));
		Files.write(ravenDir.resolve("Resource Stacks/ Rsrc"), new byte[] {1}); // (the HyperCard stack it came from: stays)
		Files.createDirectories(ravenDir.resolve("BGM Movies"));
		Files.createDirectories(ravenDir.resolve("Saved Games"));
		Files.write(ravenDir.resolve("Saved Games/SavedGame1.txt"), "1".getBytes(StandardCharsets.UTF_8));
		Files.createDirectories(ravenDir.resolve("Other"));
		Files.write(ravenDir.resolve("Other/x.txt"), "x".getBytes(StandardCharsets.UTF_8));
		Path ravenXml = raven.resolve("_stack.xml");
		Files.write(ravenXml, new String(Files.readAllBytes(ravenXml), StandardCharsets.UTF_8).replaceFirst("<script></script>",
			"<script>on openStack\nput &quot;Resource Stacks,BGM Movies,Saved Games&quot; into f\nput &quot;:Resource Stacks:&quot; after p\nend openStack</script>").getBytes(StandardCharsets.UTF_8));
		OStack ravenOpen = new OStack(null);
		ravenOpen.rsrc = new Rsrc(ravenOpen);
		HZ.setStack(ravenOpen);
		check(HeadlessStacks.open(ravenOpen, raven.toString(), false), "the RAVEN-like stack opened");
		File outRaven = ravenDir.resolve("Raven Web").toFile();
		WebExport.export(ravenOpen, player, outRaven, ravenDir.toFile(), raven.toFile());
		String pageRaven = new String(Files.readAllBytes(new File(outRaven, "index.html").toPath()), StandardCharsets.UTF_8);
		check(new File(outRaven, "Resource Stacks/ Rsrc.hzb").isFile() && !new File(outRaven, "Resource Stacks/ Rsrc").exists()
			&& new File(outRaven, "Saved Games/SavedGame1.txt").isFile() && new File(outRaven, "BGM Movies").isDirectory() && !new File(outRaven, "Other").exists(),
			"the named folders go: " + java.util.Arrays.toString(outRaven.list()));
		check(pageRaven.contains(" data-others=\"Resource Stacks/ Rsrc.hzb|Saved Games/SavedGame1.txt|") && pageRaven.contains("|BGM Movies/\""), "the page names them: " + pageRaven.substring(0, Math.min(260, pageRaven.length())));
		deleteTree(ravenDir);
		// an external whose 68K half only says it needs a Power Macintosh (PgColorX 1.22): the note names it
		Path ppcStack = workDir.resolve("Ppc.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), ppcStack);
		Files.copy(TestData.file("ppc/PgColorX-1.22.xcmd").toPath(), ppcStack.resolve("XCMD_68k_1_PgColorX.data"));
		Path ppcXml = ppcStack.resolve("_stack.xml");
		Files.write(ppcXml, new String(Files.readAllBytes(ppcXml), StandardCharsets.UTF_8).replace("</stackfile>",
			"\t<externalcommand type=\"command\" platform=\"mac68k\" id=\"1\" size=\"1\" name=\"PgColorX\" file=\"XCMD_68k_1_PgColorX.data\"/>\n</stackfile>").getBytes(StandardCharsets.UTF_8));
		check(WebExport.powerPcOnlyExternals(ppcStack.toFile()).equals(java.util.List.of("PgColorX")), "PgColorX 1.22 needs PowerPC: " + WebExport.powerPcOnlyExternals(ppcStack.toFile()));
		check(WebExport.powerPcOnlyExternals(stackDir.toFile()).isEmpty(), "the Nop XFCN is 68K code");
		// an external with no code (platform "java", HyperZebra answers it: Mosslight RPG Engine's KStealKeyX) needs no PowerPC
		Files.write(ppcXml, new String(Files.readAllBytes(ppcXml), StandardCharsets.UTF_8).replace("</stackfile>",
			"\t<externalcommand type=\"function\" platform=\"java\" id=\"350\" size=\"0\" name=\"KStealKeyX\" file=\"\"/>\n</stackfile>").getBytes(StandardCharsets.UTF_8));
		check(WebExport.powerPcOnlyExternals(ppcStack.toFile()).equals(java.util.List.of("PgColorX")), "a code-less KStealKeyX is not a PowerPC one: " + WebExport.powerPcOnlyExternals(ppcStack.toFile()));
		checkNamedFiles(player);
		System.out.println("WebExportTest OK (" + notes + ")");
		System.exit(0);
	}

	/**
	 * The files beside a stack that its scripts name go with it (GoldCatcher's FPass & ":GCM" & n & ".Movie", a quoted
	 * "Notes.txt"), but not (Train Set) the raw HyperCard stack it was converted from, though a script gives the stack's own
	 * name (return "Trains"), nor one beside a stack it uses (Lib beside Lib.hzb), nor a file in another folder that only has
	 * the name of one of the stack's own media files (<file>vers_2.data</file>: "2.4 Player Resources/vers_2.data").
	 */
	/** The virtual game pad's keys (data-gamepad): from KStealKeyX's strings, the most used first; GetKeys / arrowKey defaults */
	static void checkGamepadKeys() throws Exception {
		Path dir = Files.createTempDirectory("hzwebexport-pad");
		try {
			File folder = dir.toFile();
			check(WebExport.gamepadKeys(folder, List.of("<script>on mouseUp\ngo next\nend mouseUp</script>")).isEmpty(), "no pad for a plain stack");
			// CarChaser: put KStealKeyX("^op^cm^au^ad") into k
			List<String> car = WebExport.gamepadKeys(folder, List.of("<script>put KStealKeyX(&quot;^op^cm^au^ad&quot;) into k</script>"));
			check(car.equals(List.of("option", "command", "up", "down")), "CarChaser keys " + car);
			// the most used first; a key string kept in a variable counts; Caps Lock is left out
			List<String> k0 = WebExport.gamepadKeys(folder, List.of("<script>get StealKeyX(\"xsadw\")\nget StealKeyX(\"^au^ad^al^ar\")\nget StealKeyX(\"^au ,\")\nput \"^ca^cmG\" into ks</script>"));
			check(k0.equals(List.of("up", "x", "s", "a", "d", "w", "down", "left", "right", "space", "comma", "command", "g")), "K-0 keys " + k0);
			check(WebExport.gamepadKeys(folder, List.of("<script>on arrowKey d\nend arrowKey</script>")).equals(List.of("up", "down", "left", "right")), "arrowKey handler: arrows");
			check(WebExport.gamepadKeys(folder, List.of("<script>get KStealKeyX(keys)</script>")).equals(List.of("up", "down", "left", "right", "space", "return")), "KStealKeyX with no literal");
			// the game loop's keyHeld/keyPressed keys (INPUT-TOUCH-PWA-SPEC-ja.md §7): the most used first
			List<String> held = WebExport.gamepadKeys(folder, List.of("<script>on stepFrame\nif keyHeld(&quot;left&quot;) then x\nif keyHeld(\"right\") then y\nif keyPressed(\"space\") then z\nif keyHeld(\"space\") then w\nif keyReleased(\"Escape\") then q\nend stepFrame</script>"));
			check(held.equals(List.of("space", "left", "right", "esc")), "keyHeld keys " + held);
			// the export dialog's keys: names, short names, commas or spaces, each once; unknown ones left out
			List<String> typed = WebExport.parseGamepadKeys("Up, DOWN  space,cmd opt ctrl escape num5 Z z ; foo ,, return");
			check(typed.equals(List.of("up", "down", "space", "command", "option", "control", "esc", "num5", "z", ";", "return")), "typed keys " + typed);
			check(WebExport.parseGamepadKeys("").isEmpty(), "empty: no pad");
			// keys pressed in the dialog
			javax.swing.JPanel src = new javax.swing.JPanel();
			java.util.function.BiFunction<Integer, Integer, String> token = (code, loc) -> WebExportDialog.gamepadToken(new java.awt.event.KeyEvent(src, java.awt.event.KeyEvent.KEY_PRESSED, 0, 0, code, java.awt.event.KeyEvent.CHAR_UNDEFINED, loc));
			int std = java.awt.event.KeyEvent.KEY_LOCATION_STANDARD, pad = java.awt.event.KeyEvent.KEY_LOCATION_NUMPAD;
			check("up".equals(token.apply(java.awt.event.KeyEvent.VK_UP, std)), "up arrow");
			check("q".equals(token.apply(java.awt.event.KeyEvent.VK_Q, std)), "Q");
			check("option".equals(token.apply(java.awt.event.KeyEvent.VK_ALT, java.awt.event.KeyEvent.KEY_LOCATION_LEFT)), "Option");
			check("command".equals(token.apply(java.awt.event.KeyEvent.VK_META, java.awt.event.KeyEvent.KEY_LOCATION_LEFT)), "Command");
			check("return".equals(token.apply(java.awt.event.KeyEvent.VK_ENTER, std)) && "enter".equals(token.apply(java.awt.event.KeyEvent.VK_ENTER, pad)), "Return, Enter");
			check("num8".equals(token.apply(java.awt.event.KeyEvent.VK_NUMPAD8, pad)) && "8".equals(token.apply(java.awt.event.KeyEvent.VK_8, std)), "keypad 8, 8");
			check("comma".equals(token.apply(java.awt.event.KeyEvent.VK_COMMA, std)) && token.apply(java.awt.event.KeyEvent.VK_F1, std) == null, "comma; F1 none");
			// a 68K external calling GetKeys
			Files.write(dir.resolve("XFCN_68k_1_Keys.data"), new byte[] { 0x4E, 0x56, 0, 0, (byte) 0xA9, 0x76, 0x4E, 0x75 });
			Files.write(dir.resolve("_stack.xml"), "<stack><externalcommand type=\"function\" platform=\"mac68k\" id=\"1\" name=\"Keys\" file=\"XFCN_68k_1_Keys.data\"/></stack>".getBytes(StandardCharsets.UTF_8));
			check(WebExport.gamepadKeys(folder, List.of("<script>get keys()</script>")).size() == 6, "GetKeys external");
			// (not at a word boundary: no call)
			Files.write(dir.resolve("XFCN_68k_1_Keys.data"), new byte[] { 0x4E, (byte) 0xA9, 0x76, 0x75 });
			check(WebExport.gamepadKeys(folder, List.of("<script>get keys()</script>")).isEmpty(), "A976 off a word boundary");
		} finally {
			deleteTree(dir);
		}
	}

	static void checkNamedFiles(File player) throws Exception {
		Path dir = Files.createTempDirectory("hzwebexport-named");
		Path main = dir.resolve("Trains.hzb"), lib = dir.resolve("Lib.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), main);
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), lib);
		Path xml = main.resolve("_stack.xml");
		Files.write(xml, new String(Files.readAllBytes(xml), StandardCharsets.UTF_8)
			.replaceFirst("<script></script>", "<script>function getStackName\nreturn &quot;Trains&quot;\nend getStackName\n"
				+ "on openStack\nstart using stack &quot;Lib&quot;\nput FPass &amp; &quot;:GCM&quot; &amp; n &amp; &quot;.Movie&quot; into m\n"
				+ "put &quot;Notes.txt&quot; into f\nend openStack</script>")
			.replace("</stackfile>", "\t<media>\n\t\t<id>2</id>\n\t\t<type>vers</type>\n\t\t<name></name>\n\t\t<file>vers_2.data</file>\n\t</media>\n</stackfile>")
			.getBytes(StandardCharsets.UTF_8));
		Files.write(main.resolve("vers_2.data"), new byte[32]);
		// the raw stacks (a HyperCard stack file starts with its STAK block), the unrelated folder, the files the scripts name
		byte[] raw = new byte[2048];
		raw[3] = 8; raw[4] = 'S'; raw[5] = 'T'; raw[6] = 'A'; raw[7] = 'K';
		Files.write(dir.resolve("Trains"), raw);
		Files.write(dir.resolve("Lib"), raw);
		Files.write(Files.createDirectories(dir.resolve("2.4 Player Resources")).resolve("vers_2.data"), new byte[32]);
		Files.write(dir.resolve("GCM1.Movie"), "a movie".getBytes(StandardCharsets.US_ASCII));
		Files.write(Files.createDirectories(dir.resolve("Movies")).resolve("GCM2.Movie"), "another movie".getBytes(StandardCharsets.US_ASCII));
		Files.write(dir.resolve("Notes.txt"), "notes".getBytes(StandardCharsets.US_ASCII));
		Files.write(dir.resolve("Unnamed.txt"), "not named".getBytes(StandardCharsets.US_ASCII));
		OStack open = new OStack(null);
		open.rsrc = new Rsrc(open);
		HZ.setStack(open);
		check(HeadlessStacks.open(open, main.toString(), false), "Trains opened");
		File out = dir.resolve("Trains Web").toFile();
		WebExport.export(open, player, out, dir.toFile(), main.toFile());
		String page = new String(Files.readAllBytes(new File(out, "index.html").toPath()), StandardCharsets.UTF_8);
		java.util.regex.Matcher m = java.util.regex.Pattern.compile(" data-others=\"([^\"]*)\"").matcher(page);
		check(m.find(), "the page names other files: " + page.substring(0, Math.min(220, page.length())));
		List<String> others = java.util.Arrays.asList(m.group(1).split("\\|"));
		check(others.contains("Lib.hzb") && others.contains("GCM1.Movie") && others.contains("Movies/GCM2.Movie") && others.contains("Notes.txt"), "the stack it uses and the files its scripts name go with it: " + others);
		check(!others.contains("Trains") && !others.contains("._Trains") && !new File(out, "Trains").exists(), "not the raw stack it was converted from: " + others);
		check(!others.contains("Lib") && !new File(out, "Lib").exists(), "nor the raw stack beside Lib.hzb: " + others);
		check(!others.contains("2.4 Player Resources/vers_2.data") && !new File(out, "2.4 Player Resources").exists(), "nor a file named only as the stack's own media: " + others);
		check(!others.contains("Unnamed.txt"), "nor a file no script names: " + others);
		for (String o : others) check(java.util.List.of("Lib.hzb", "GCM1.Movie", "Movies/GCM2.Movie", "Notes.txt").contains(o.replace("._", "")), "nothing else (and a file's AppleDouble ._ sidecar): " + others);

		// a folder stack not named .hzb (the Git text form, a tool's build folder) whose scripts name its folder: its own files
		// are packed into the .hzb, not sent beside it again (a music video's folder "stack", named by "… of this stack")
		Path work = dir.resolve("Work");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), work);
		Path workXml = work.resolve("_stack.xml");
		Files.write(workXml, new String(Files.readAllBytes(workXml), StandardCharsets.UTF_8)
			.replaceFirst("<script></script>", "<script>on openStack\nput &quot;Work:&quot; into p\nput &quot;Notes.txt&quot; into f\nend openStack</script>")
			.getBytes(StandardCharsets.UTF_8));
		Files.write(work.resolve("Extra.txt"), "in the stack's folder".getBytes(StandardCharsets.US_ASCII));
		OStack workStack = new OStack(null);
		workStack.rsrc = new Rsrc(workStack);
		HZ.setStack(workStack);
		check(HeadlessStacks.open(workStack, work.toString(), false), "Work opened");
		deleteTree(dir.resolve("Trains Web")); // (the export above: its Notes.txt is a file the scripts name too)
		File workOut = dir.resolve("Work Web").toFile();
		WebExport.export(workStack, player, workOut, dir.toFile(), work.toFile());
		String workPage = new String(Files.readAllBytes(new File(workOut, "index.html").toPath()), StandardCharsets.UTF_8);
		java.util.regex.Matcher wm = java.util.regex.Pattern.compile(" data-others=\"([^\"]*)\"").matcher(workPage);
		List<String> workOthers = wm.find() ? java.util.Arrays.asList(wm.group(1).split("\\|")) : List.of();
		check(workOthers.contains("Notes.txt"), "a file beside it its scripts name still goes: " + workOthers);
		for (String o : workOthers) check(!o.startsWith("Work/"), "nothing of its own folder beside the packed stack, nor the folder: " + workOthers);
		check(!new File(workOut, "Work").exists(), "no copy of its folder: " + java.util.Arrays.toString(workOut.list()));
		deleteTree(dir);
	}
}
