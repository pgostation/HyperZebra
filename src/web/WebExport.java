import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;


/**
 * File menu "Export for Web…": a folder that plays the open stack in a web browser once it is put on a web server (the
 * browser player of tools/wasm-core: the HyperTalk core as WebAssembly in a Web Worker, the card drawn on a canvas).
 * The folder holds the player's files (Support Files/WebPlayer of the distribution; build/wasm-core/web-player when run
 * from the project), the stack packed as <its name>.hzb with the Home icons its buttons use (index.html names it), and a README. Changes made while
 * playing are not saved. A stack with 68K external commands gets the player with the 68K VM too (player-68k.wasm, named on
 * the page as data-wasm). What the player does not do yet is listed in the README.
 * The menu command's dialog, the progress window and the test server's window are WebExportDialog's (the app layer).
 */
final class WebExport {
	private WebExport() {}

	/** The player's files, in the order the README names them (index.html is the player's page) */
	static final String[] PLAYER_FILES = {"index.html", "player.js", "worker.js", "sw.js", "player.wasm", "wasm-gc-runtime.min.js", "TeaVM-LICENSE.txt"};
	/** The player with the 68K VM (P4: the stack's own 68K XCMDs and XFCNs run in the browser), copied only for a stack that
	 *  has 68K externals and named on the page (data-wasm); a player folder may lack it */
	static final String PLAYER_68K = "player-68k.wasm";
	/** The browser's side of the 3D scene part (WebGPU: WebScene3d), copied only for a stack that has a scene3D; a player
	 *  folder may lack it (the scenes are then drawn in Java) */
	static final String PLAYER_3D = "scene3d.js";
	/** With it: VR (xr.js: WebXR) and its drawing (scene3d-gl.js: WebXR draws only with WebGL), each copied when there */
	static final String[] PLAYER_3D_MORE = {"scene3d-gl.js", "xr.js"};
	/** The browser's side of the Calls & Network Play extension (WebRTC), copied only for a stack that declares it */
	static final String PLAYER_RTC = "rtc.js";
	/** The official extensions' modules beside the player (extensions/box2d.wasm…), copied only for a stack that declares them */
	static final String EXTENSIONS_FOLDER = "extensions";
	/** Brotli decompression in JavaScript (tools/wasm-core/web/unbrotli.js): the prebuilt players come Brotli-compressed
	 *  (tools/wasm-core/build.sh) and worker.js loads it for a browser whose DecompressionStream cannot unpack them (Chrome);
	 *  copied when the player folder has it */
	static final String UNBROTLI = "unbrotli.js";
	/** HyperZebra's language catalogs beside the player (lang/<tag>.po and index.txt), copied when the player folder has them */
	static final String LANG_FOLDER = "lang";
	private static final Pattern EXTERNAL_68K = Pattern.compile("<externalcommand\\b[^>]*\\bplatform=\"[^\"]*68k[^\"]*\"");

	/** The web player's folder: Support Files/WebPlayer beside the application, or the project's build of it; null if none */
	static File playerFolder() {
		File dist = AppPaths.distributionDirectory();
		File[] places = {
			new File(dist, "Support Files/WebPlayer"),
			new File(dist, "wasm-core/web-player"),              // build/HyperZebra.jar: build/wasm-core/web-player
			new File(dist, "build/wasm-core/web-player"),        // build/classes run from the project folder
		};
		for (File f : places) if (hasPlayer(f)) return f;
		return null;
	}

	static boolean hasPlayer(File dir) {
		if (dir == null || !dir.isDirectory()) return false;
		for (String n : PLAYER_FILES) if (!new File(dir, n).isFile()) return false;
		return true;
	}

	/** What the page shows besides the card */
	static final class Options {
		/** The stack's menu bar above the card (off: none; the Command keys still choose its items) */
		boolean menuBar = true;
		/** With the menu bar off, the "+" button that shows it over the card while asked (off: no menus on the page at all,
		 *  data-menubar="none" - Export for Apple Devices with its menu bar off, 2026-12-06) */
		boolean menuButton = true;
		/** The player built again with the scripts compiled ahead of time (WebAotBuild), when this copy has the compiler (the menu
		 *  command's choice, on by default there; off for the export's other callers, which want it quick) */
		boolean compileScripts = false;
		/** The keys of the game pad the page shows on touch screens (data-gamepad): null finds them in the stack
		 *  (gamepadKeys), empty shows none */
		List<String> gamepad;
		/** The speed limit the page plays at, in million 68K instructions a second (data-mips; 0 = unlimited): null takes the
		 *  stack's own (Individual Stack Settings: Speed, StackSpeed), as the stack runs on the desktop */
		Double mips;
		/** The official extensions the page carries (Extensions.java ids): null takes the ones the stack and the stacks it takes
		 *  along declare; an extension left out costs the page nothing (no file, no download) */
		java.util.Set<String> extensions;
		/** The VR headsets' ways the page offers for a stack with 3D (data-xr): "vr", "ar", "vr,ar", "" for none; null takes the
		 *  stack's own spaceStyles3D (full or progressive: VR, mixed: AR; not set: both). Its VR button is there on every card */
		String xr;
		/** The space styles an Apple app offers in place of the stack's spaceStyles3D (data-styles, "window,mixed"), and the one it
		 *  starts in (data-firststyle); null: the stack's */
		String styles, firstStyle;
		/** The hand pad (REALITYKIT-SPEC-ja.md §9.7) offered in VR: a 手のパッド button on the page's VR bar (data-handpad) */
		boolean handPad = false;
		/** The page as an app for phones (PwaExport: a manifest, icons, the files kept for offline, a new version offered) */
		boolean pwa = true;
		/** The stacks' big pictures, sounds and 3D models that their first card does not use beside the page, downloaded while
		 *  the stack plays (WebLater): the page starts sooner. Off: everything comes before the stack starts (the Apple app's
		 *  files are on the device) */
		boolean later = true;
		/** Told where compiling the scripts is (another thread), or null */
		WebAotBuild.Progress progress;
		/** Set by the export: what compiling the scripts did (null: not tried) */
		WebAotBuild.Outcome compiled;
		/** The folder the stack's other stacks are looked for in, and the stack's own file or folder there; null: its file's
		 *  (hz export on the copy hz mcp writes: the original's place) */
		File around, self;
	}


	/** Whether a stack's XML (or one it takes along) has 3D: a card's 3D space or a scene3D part */
	static boolean has3D(List<String> stackTexts) {
		for (String t : stackTexts) {
			if (t.contains("<world3d") || t.contains("<scene3d")) return true;
			// a card that makes its 3D from its script when it opens has none saved (Prism Isles, 3D Feature Lab): the page then
			// drew it without the graphics card (no scene3d.js) and had no VR button
			java.util.regex.Matcher script = SCRIPT.matcher(t);
			while (script.find()) if (SCRIPT_3D.matcher(script.group(1)).find()) return true;
		}
		return false;
	}
	/** The words of a script that makes or uses the card's 3D space */
	private static final java.util.regex.Pattern SCRIPT_3D =
		java.util.regex.Pattern.compile("(?i)\\b(model3d|camera3d|light3d|emitter3d|scene3d|look3d)\\b");
	/** The VR ways the stack's own spaceStyles3D asks for (data-xr): full or progressive VR, mixed AR; not set: both */
	static String xrOf(OStack stack) {
		String v = stack.spaceStyles3D == null ? "" : stack.spaceStyles3D;
		if (v.isBlank()) return "vr,ar";
		List<String> ways = new ArrayList<>();
		if (v.contains("full") || v.contains("progressive")) ways.add("vr");
		if (v.contains("mixed")) ways.add("ar");
		return String.join(",", ways);
	}








	/**
	 * Writes the folder {@code out} (which must not exist): the player's files from {@code player}, the stack's unsaved
	 * changes saved first and the stack packed as stackFileName (with the icons its buttons use from Home or the stacks it
	 * uses), README.txt. Returns notes for the user (icons that could not be found). Nothing is left at out when it fails.
	 */
	static List<String> export(OStack stack, File player, File out) throws IOException { return export(stack, player, out, new Options()); }
	static List<String> export(OStack stack, File player, File out, Options options) throws IOException {
		if (options.around != null) return export(stack, player, out, options.around, options.self, options);
		File host = StackBundle.host(stack.file); // …/X.hzb/_stack.xml, the packed file's place for a single-file stack
		if (host != null && host.getName().equals("_stack.xml")) host = host.getParentFile();
		return export(stack, player, out, StackBundle.folderAround(stack.file), host == null ? null : host.getAbsoluteFile(), options);
	}

	/** export, with the folder the stack is in (where the other stacks of its work are) and the stack's own file or folder there */
	static List<String> export(OStack stack, File player, File out, File around, File self) throws IOException { return export(stack, player, out, around, self, new Options()); }
	static List<String> export(OStack stack, File player, File out, File around, File self, Options options) throws IOException {
		if (out.exists()) throw new IOException("It exists already: " + out.getPath());
		if (!hasPlayer(player)) throw new IOException("The web player's files are missing: " + player);
		List<String> notes = new ArrayList<>();
		File work = TempFiles.createDirectory("webexport"), conversions = TempFiles.createDirectory("webexport-converted");
		Path parent = out.getAbsoluteFile().getParentFile().toPath();
		Path temp = Files.createTempDirectory(parent, "." + out.getName() + ".");
		try {
			File source = stack.file.getAbsoluteFile().getParentFile();
			String stackFile = stack.file.getName();
			XMLwrite writer = stack.saveXML;
			Object lock = writer != null ? writer : stack;
			SaveData.fixSaveId(stack); // (a stack that uses save data: its saveId in the copy, SAVE-INSPECT-SPEC-ja.md §3.2)
			synchronized (lock) { // the autosave does not write while the files are copied
				if (writer != null && !writer.saveIfNeeded()) throw new IOException(writer.lastError != null ? writer.lastError : "The stack could not be saved.");
				copyStackFolder(source.toPath(), work.toPath());
			}
			// a stack with a password has its _stack.xml (and pictures) sealed, which the browser player cannot open
			if (StackSeal.sealsXml(stack)) {
				StackSeal.unsealCopy(work, stack);
				if (stack.getPrivateAccess()) notes.add(dialogText("The stack's Private Access does not apply in the browser: anyone who has the page can open the stack."));
			}
			notes.addAll(addUsedIcons(stack, new File(work, stackFile)));
			addUsedSounds(stack, new File(work, stackFile));
			notes.addAll(LinkedMediaExport.icons(stack, new File(work, stackFile)));
			String file = stackFileName(stack);
			// the other stacks of the work (start using stack "X", go stack "X"): beside it, unsealed and packed as they are named
			List<String> others = new ArrayList<>();
			Set<String> powerPc = new LinkedHashSet<>(powerPcOnlyExternals(work));
			boolean othersHave68k = false;
			String mainXml = new String(Files.readAllBytes(new File(work, stackFile).toPath()), StandardCharsets.UTF_8);
			Set<File> converted = new LinkedHashSet<>(); // the HyperCard stacks that go as .hzb: not as files of their own below
			for (Other o : otherStacks(around, self, file, mainXml, stack.legacyTextEncoding, conversions, notes)) {
				File other = o.file;
				if (o.original != null) converted.add(o.original);
				File otherWork = new File(work.getParentFile(), work.getName() + "-" + others.size());
				String place = o.place;
				try {
					if (other.isDirectory()) copyStackFolder(other.toPath(), otherWork.toPath());
					else unzip(other, otherWork);
					StackSeal.unsealCopy(otherWork);
					// (the icons and sounds it borrows from Home, as the main stack's)
					Rsrc homes = HZ.home != null && HZ.home.file != null ? HZ.home.rsrc : null;
					notes.addAll(addUsedIcons(homes, new File(otherWork, "_stack.xml")));
					addUsedSounds(homes, new File(otherWork, "_stack.xml"));
					notes.addAll(LinkedMediaExport.icons(other, new File(otherWork, "_stack.xml")));
					othersHave68k |= has68kExternals(new File(otherWork, "_stack.xml"));
					powerPc.addAll(powerPcOnlyExternals(otherWork));
					File packed = temp.resolve(place).toFile();
					packed.getParentFile().mkdirs();
					StackBundle.packFolder(otherWork, packed);
					others.add(place);
				} catch (IOException e) {
					notes.add(String.format(dialogText("A stack this stack uses was left out: %s"), other.getName() + " (" + e.getMessage() + ")"));
					Files.deleteIfExists(temp.resolve(place));
				} finally {
					deleteTree(otherWork.toPath());
				}
			}
			// Home, when the stack calls handlers only Home has (its utilities: lastHCItem, setUserLevelFive…) or names stack Home
			// itself (Window Tools reads and sets the script of stack Home); the player opens it as Home, in use by the stack
			// (HeadlessStacks.openPlayerStack)
			OStack home = HZ.home;
			if (home != null && home.file != null && home != stack && !others.contains(HOME_FILE)) {
				File homeFolder = home.file.getAbsoluteFile().getParentFile();
				File homeXml = new File(homeFolder, "_stack.xml");
				List<String> texts = new ArrayList<>();
				texts.add(mainXml);
				for (String o : others) { String x = stackXml(temp.resolve(o).toFile()); if (x != null) texts.add(x); }
				if (homeXml.isFile() && (namesHomeStack(texts) || !homeHandlersCalled(new String(Files.readAllBytes(homeXml.toPath()), StandardCharsets.UTF_8), texts).isEmpty())) {
					File homeWork = new File(work.getParentFile(), work.getName() + "-home");
					try {
						copyStackFolder(homeFolder.toPath(), homeWork.toPath());
						StackSeal.unsealCopy(homeWork);
						notes.addAll(LinkedMediaExport.icons(home, new File(homeWork, "_stack.xml")));
						StackBundle.packFolder(homeWork, temp.resolve(HOME_FILE).toFile());
						others.add(HOME_FILE);
					} finally {
						deleteTree(homeWork.toPath());
					}
				}
			}
			// the movies, sounds and other files beside it the scripts name (GoldCatcher's GCM1.Movie: FPass & ":GCM" & n & ".Movie"),
			// with their resource fork and Finder info as an AppleDouble ._name file (a movie's 'moov' is often in its fork)
			List<String> stackTexts = new ArrayList<>();
			stackTexts.add(mainXml);
			for (String o : others) { String x = stackXml(temp.resolve(o).toFile()); if (x != null) stackTexts.add(x); }
			long total = 0;
			for (File media : namedFiles(around, scriptText(withoutOwnFiles(String.join("\n", stackTexts))), stack.name == null ? null : stack.name.trim(), self)) {
				if (converted.contains(media)) continue;
				if (total + media.length() > MAX_FILES_BYTES) { notes.add(String.format(dialogText("A file this stack uses was left out: %s"), media.getName() + " (" + (media.length() >> 20) + " MB)")); continue; }
				String place = media.getParentFile().getAbsoluteFile().equals(around.getAbsoluteFile()) ? media.getName() : media.getParentFile().getName() + "/" + media.getName();
				File copy = temp.resolve(place).toFile();
				copy.getParentFile().mkdirs();
				Files.copy(media.toPath(), copy.toPath());
				total += media.length();
				others.add(place);
				byte[] fork = ResourceFile68k.readForkBytes(media, null), info = FinderInfo68k.read(media);
				boolean noInfo = info == null; if (info != null) { noInfo = true; for (byte b : info) if (b != 0) noInfo = false; }
				if ((fork == null || fork.length == 0) && noInfo) continue;
				String sidecar = (place.contains("/") ? place.substring(0, place.lastIndexOf('/') + 1) : "") + "._" + media.getName();
				Files.write(temp.resolve(sidecar), ResourceFile68k.AppleDouble.build(fork == null ? new byte[0] : fork, noInfo ? null : java.util.Arrays.copyOf(info, 32))); // (FInfo, then FXInfo)
				others.add(sidecar);
			}
			// the folders the scripts name, made in the browser though nothing of theirs went (RAVEN's FolderCheck: "BGM Movies")
			for (File folder : namedFolders(around, scriptText(withoutOwnFiles(String.join("\n", stackTexts))), self)) {
				String prefix = folder.getName() + "/";
				boolean any = false;
				for (String o : others) any |= o.startsWith(prefix);
				if (!any) { others.add(prefix); Files.createDirectories(temp.resolve(folder.getName())); }
			}
			// HyperCard 2.4's built-in Movie XCMD (open movie, Movie f,…) plays in the 68K player too (MoviePlayer68k's decoders)
			boolean has68k = has68kExternals(new File(work, stackFile)) || othersHave68k || usesBuiltInMovie(String.join("\n", stackTexts));
			boolean with68k = has68k && new File(player, PLAYER_68K).isFile();
			if (!powerPc.isEmpty()) notes.add(String.format(dialogText("These external commands need PowerPC code, which the web player does not run: %s"), String.join(", ", powerPc)));
			if (has68k && !with68k) notes.add(dialogText("The stack's 68K external commands need the 68K web player, which is not in this copy of HyperZebra: they do nothing in the browser."));
			addCachedTranslations(stack, work);
			List<String> thirdParty = carryThirdParty(stack, work, notes);
			StackBundle.packFolder(work, temp.resolve(file).toFile());
			// the assets' credits and licence documents beside the page (ENGINE-ASSETS-SPEC-ja.md §7.4)
			AssetCredits.write(AssetLedger.of(stack, false), stack.name, temp);
			// (a page with the 68K player loads that one alone: player.wasm would only take room, and a PWA's download time)
			for (String n : PLAYER_FILES) if (!(with68k && n.equals("player.wasm"))) Files.copy(new File(player, n).toPath(), temp.resolve(n), StandardCopyOption.COPY_ATTRIBUTES);
			if (new File(player, UNBROTLI).isFile()) Files.copy(new File(player, UNBROTLI).toPath(), temp.resolve(UNBROTLI), StandardCopyOption.COPY_ATTRIBUTES);
			boolean has3d = has3D(stackTexts);
			if (has3d && new File(player, PLAYER_3D).isFile()) {
				Files.copy(new File(player, PLAYER_3D).toPath(), temp.resolve(PLAYER_3D), StandardCopyOption.COPY_ATTRIBUTES);
				for (String n : PLAYER_3D_MORE) if (new File(player, n).isFile()) Files.copy(new File(player, n).toPath(), temp.resolve(n), StandardCopyOption.COPY_ATTRIBUTES);
			}
			// the official extensions the stacks declare (Box2D: extensions/box2d.wasm and its license), and only those: a page
			// without one downloads nothing of it
			List<String> extensionIds = new ArrayList<>();
			// the built-in ones (Timelines, Pixel Editing, Calls & Network Play) the stacks declare: the player compiled for the page has only those
			List<Extensions.Info> builtIns = new ArrayList<>();
			Set<Extensions.Info> declared = new LinkedHashSet<>();
			for (String x : stackTexts) declared.addAll(Extensions.declaredIn(x));
			for (Extensions.Info info : Extensions.ALL) {
				boolean wanted = options.extensions != null ? options.extensions.contains(info.id()) : declared.contains(info);
				if (!wanted) {
					if (Extensions.mentionedIn(scriptText(String.join("\n", stackTexts))).contains(info))
						notes.add(String.format(dialogText("The scripts use the %s extension, which this page leaves out: its words are errors in the browser."), info.shownName()));
					else for (String x : stackTexts) if (Extensions.dataIn(x).contains(info)) {
						notes.add(String.format(dialogText("The stack has data of the %s extension, which this page leaves out: it does nothing in the browser."), info.shownName()));
						break;
					}
					continue;
				}
				if (info.builtIn()) {
					builtIns.add(info);
					if (info == Extensions.RTC) {
						if (new File(player, PLAYER_RTC).isFile()) Files.copy(new File(player, PLAYER_RTC).toPath(), temp.resolve(PLAYER_RTC), StandardCopyOption.COPY_ATTRIBUTES);
						else notes.add(String.format(dialogText("The %s extension is not in this copy of HyperZebra's web player: its words are errors in the browser."), info.shownName()));
					}
					continue;
				}
				File module = new File(player, EXTENSIONS_FOLDER + "/" + info.module());
				if (!module.isFile()) { notes.add(String.format(dialogText("The %s extension is not in this copy of HyperZebra's web player: its words are errors in the browser."), info.name())); continue; }
				Files.createDirectories(temp.resolve(EXTENSIONS_FOLDER));
				Files.copy(module.toPath(), temp.resolve(EXTENSIONS_FOLDER + "/" + info.module()), StandardCopyOption.COPY_ATTRIBUTES);
				File license = new File(player, EXTENSIONS_FOLDER + "/" + info.id() + "-LICENSE.txt");
				if (license.isFile()) Files.copy(license.toPath(), temp.resolve(EXTENSIONS_FOLDER + "/" + license.getName()), StandardCopyOption.COPY_ATTRIBUTES);
				extensionIds.add(info.id());
			}
			if (with68k) Files.copy(new File(player, PLAYER_68K).toPath(), temp.resolve(PLAYER_68K), StandardCopyOption.COPY_ATTRIBUTES);
			// the scripts compiled ahead of time into the player the page loads (the 68K one when it has that); the prebuilt one
			// when it cannot be done
			if (options.compileScripts && WebAotBuild.available(player, with68k)) {
				List<String> scripts = new ArrayList<>();
				for (String x : stackTexts) scripts.addAll(WebAotBuild.scripts(x));
				options.compiled = WebAotBuild.build(player, scripts, with68k, temp.resolve(with68k ? PLAYER_68K : "player.wasm").toFile(), options.progress, builtIns);
				if (options.compiled.failure != null)
					notes.add(String.format(dialogText("The scripts were not compiled (they run as they are, more slowly): %s"), options.compiled.failure));
			}
			// HyperZebra's language catalogs: the page shows the stack in the viewer's language (its menus, the words of its dialogs,
			// the stack's own Languages/*.po translations)
			File langs = new File(player, LANG_FOLDER);
			if (langs.isDirectory()) copyStackFolder(langs.toPath(), temp.resolve(LANG_FOLDER));
			// the stacks' big files the first card does not use, beside the page: fetched while the stack plays (WebLater). Not with
			// the 68K player, whose externals read the stack's files from a folder of them
			List<WebLater.Entry> later = new ArrayList<>();
			String laterFolder = WebLater.folderFor(others);
			if (options.later && !with68k) {
				List<String> stacks = new ArrayList<>();
				stacks.add(file);
				for (String o : others) if (o.toLowerCase(java.util.Locale.ROOT).endsWith(".hzb")) stacks.add(o);
				for (String place : stacks) later.addAll(WebLater.split(temp, place, laterFolder));
			}
			// the page opens the stack by its own name (HyperCard names a stack after its file), with the 68K player when it needs it
			Path index = temp.resolve("index.html");
			String page = new String(Files.readAllBytes(index), StandardCharsets.UTF_8);
			if (!later.isEmpty()) page = WebLater.withScript(page, WebLater.script(laterFolder, later));
			// the CD the stack came on, by the name its scripts give it ("Cosmic Osmo CD:Cosmic Osmo Files:CO.Resource"): the
			// stack's folder in the browser (namedVolumes)
			List<String> volumes = namedVolumes(around, withoutOwnFiles(String.join("\n", stackTexts)).replace("&quot;", "\"").replace("&amp;", "&"));
			List<String> gamepad = options.gamepad != null ? options.gamepad : gamepadKeys(work, stackTexts);
			// the stack's speed limit (StackSpeed: its scripts, its card display and its XCMDs at the pace of a Mac of the time)
			double mips = options.mips != null ? Math.max(0, options.mips) : StackSpeed.limitOf(stack);
			String attributes = " data-stack=\"" + htmlAttribute(file) + "\"" + (with68k ? " data-wasm=\"" + PLAYER_68K + "\"" : "")
				+ (others.isEmpty() ? "" : " data-others=\"" + htmlAttribute(String.join("|", others)) + "\"")
				+ (volumes.isEmpty() ? "" : " data-volumes=\"" + htmlAttribute(String.join("|", volumes)) + "\"")
				// (the page has no menu bar; "none": nor the "+" that shows it while asked)
				+ (options.menuBar ? "" : options.menuButton ? " data-menubar=\"hidden\"" : " data-menubar=\"none\"")
				// the VR headsets' ways (xr.js), for a stack with 3D: the VR button on every card, the title's too
				+ (has3D(stackTexts) ? " data-xr=\"" + htmlAttribute(options.xr != null ? options.xr : xrOf(stack)) + "\"" : "")
				+ (options.handPad && has3D(stackTexts) ? " data-handpad=\"on\"" : "")
				+ (options.styles == null ? "" : " data-styles=\"" + htmlAttribute(options.styles) + "\"")
				+ (options.firstStyle == null ? "" : " data-firststyle=\"" + htmlAttribute(options.firstStyle) + "\"")
				// the keys of the virtual game pad a touch screen shows, for a stack that reads held keys (gamepadKeys)
				+ (gamepad.isEmpty() ? "" : " data-gamepad=\"" + htmlAttribute(String.join(",", gamepad)) + "\"")
				+ (mips > 0 ? " data-mips=\"" + mipsText(mips) + "\"" : "")
				+ (stack.keepChanges ? "" : " data-save=\"off\"") // (keepChanges false: the stack's changes are not kept, SAVE-INSPECT-SPEC-ja.md §3.4)
				+ (extensionIds.isEmpty() ? "" : " data-extensions=\"" + htmlAttribute(String.join(",", extensionIds)) + "\"");
			Files.write(index, page.replaceFirst("<html( [^>]*)?>", "<html$1" + java.util.regex.Matcher.quoteReplacement(attributes) + ">").getBytes(StandardCharsets.UTF_8));
			// an app for phones (INPUT-TOUCH-PWA-SPEC-ja.md §5): with every other file in place, as they are listed for offline
			if (options.pwa) PwaExport.write(stack, temp);
			String readmeText = readme(stack, with68k, options.compiled != null && options.compiled.failure == null, !gamepad.isEmpty(), mips);
			if (Files.isRegularFile(temp.resolve(PwaExport.MANIFEST))) readmeText += String.join("\n",
				"- An app for phones and tablets (manifest.webmanifest, icons/, sw.js): opened in Safari or Chrome, Add to Home Screen",
				"  (Share > Add to Home Screen on an iPhone) puts it there with its icon; from there it opens full screen" + (stack.orientation == null || stack.orientation.isEmpty() ? "" : ", held " + stack.orientation) + ".",
				"  Once opened it works without the network (sw.js keeps every file of this folder: after the first visit it downloads",
				"  what the stack has not used yet in the background). Other exports in other folders of the same site keep their own",
				"  files. Put a new export of the stack on",
				"  the server in place of this one: the page offers it (\"A new version is ready\" - Reload) the next time it opens.",
				"  The page must come from https:// (or this computer's localhost). The stack's orientation and webDisplay say how it",
				"  holds the screen and opens (set them in HyperZebra before the export).") + "\n";
			boolean compiledPlayer = options.compiled != null && options.compiled.failure == null;
			for (Extensions.Info info : builtIns)
				readmeText += "- " + (with68k ? PLAYER_68K : "player.wasm") + " has the " + info.name() + " extension the stack uses (built in)\n";
			for (Extensions.Info info : Extensions.ALL)
				if (info.builtIn() && !builtIns.contains(info))
					readmeText += compiledPlayer ? "- The " + info.name() + " extension, which the stack does not use, is left out of the player\n"
						: "- The player has the " + info.name() + " extension, which the stack does not use (its scripts were not compiled at the export): the stack's calls of it are errors\n";
			for (String id : extensionIds) {
				Extensions.Info info = Extensions.byId(id);
				readmeText += "- " + EXTENSIONS_FOLDER + "/" + info.module() + ": the " + info.name() + " extension the stack uses (WebAssembly; its license: "
					+ EXTENSIONS_FOLDER + "/" + id + "-LICENSE.txt)\n";
			}
			for (String x : thirdParty) readmeText += "- " + file + " carries the third-party extension " + x + " the stack uses (" + ThirdPartyExtension.EMBEDDED_FOLDER + "/)\n";
			if (!later.isEmpty()) {
				long bytes = 0;
				for (WebLater.Entry e : later) bytes += e.size();
				readmeText += "- " + laterFolder + "/: " + later.size() + " big files of the stack (pictures, sounds, 3D models; " + String.format(java.util.Locale.ROOT, "%.1f", bytes / 1048576.0)
					+ " MB) that its first card does not use. The page starts without them and downloads them while the stack plays;\n"
					+ "  one the stack needs before it came is downloaded at once. Keep the folder beside index.html.\n";
			}
			if (Files.isRegularFile(temp.resolve(PLAYER_RTC))) readmeText += "- rtc.js: calls and network play (WebRTC). Those who play connect directly with each other; they find each other through a\n"
				+ "  signaling server (hz signal of HyperZebra, or rtcHost in the program), which an https:// page reaches only at a wss:// address.\n"
				+ "  The microphone works on https:// (or this computer's localhost) only.\n";
			if (has3d && Files.isRegularFile(temp.resolve(PLAYER_3D))) readmeText += "- scene3d.js: the card's 3D drawn with the graphics card (WebGPU; without it, in the player)\n"
				+ (Files.isRegularFile(temp.resolve("xr.js")) ? "- xr.js, scene3d-gl.js: VR (WebXR, drawn with WebGL) - in a headset's browser (Meta Quest, Apple Vision Pro) the page has a VR button (and AR on Quest 3):\n"
					+ "  the card's 3D all round you from its camera's place; a controller, a hand or a look-and-pinch clicks what it points at,\n"
					+ "  a thumbstick gives the arrow keys. The page must come from https:// (or this computer's localhost).\n" : "");
			Files.write(temp.resolve("README.txt"), readmeText.getBytes(StandardCharsets.UTF_8));
			Files.move(temp, out.toPath());
		} finally {
			deleteTree(temp);
			deleteTree(work.toPath());
			deleteTree(conversions.toPath());
		}
		return notes;
	}

	/**
	 * The third-party extensions the stack declares go into the page's copy of the stack (its _extensions folder, as if the stack
	 * carried them): the browser has no store to find them in. The locked version, checked against the lock; one that cannot
	 * be found is a note (its words are errors in the browser). Returns id@version of each.
	 */
	private static List<String> carryThirdParty(OStack stack, File work, List<String> notes) {
		List<String> out = new ArrayList<>();
		if (stack == null) return out;
		java.util.Map<String,StackExtensions.Locked> locks = StackExtensions.locks(stack);
		for (StackExtensions.Declared d : StackExtensions.declared(stack)) {
			try {
				ThirdPartyExtension x = ExtensionStore.resolve(stack, d, locks.get(d.id()));
				if (x == null) { notes.add(String.format(dialogText("The extension %s that the stack uses is not installed: its words are errors in the browser."), d.id())); continue; }
				File dir = new File(new File(work, ThirdPartyExtension.EMBEDDED_FOLDER), x.id);
				if (!new File(dir, ThirdPartyExtension.MANIFEST).isFile()) {
					for (java.util.Map.Entry<String,byte[]> e : x.files.entrySet()) {
						File f = new File(dir, e.getKey());
						f.getParentFile().mkdirs();
						Files.write(f.toPath(), e.getValue());
					}
				}
				out.add(x.key());
			} catch (IOException e) {
				notes.add(String.format(dialogText("The extension %s cannot be put in the page: %s"), d.id(), e.getMessage()));
			}
		}
		return out;
	}

	private static final Pattern EXTERNAL = Pattern.compile("<externalcommand\\b([^>]*)>");
	private static String attribute(String attrs, String name) {
		Matcher m = Pattern.compile("\\b" + name + "=\"([^\"]*)\"").matcher(attrs);
		return m.find() ? m.group(1) : "";
	}
	/**
	 * The externals of a stack folder whose code is PowerPC only: listed for PowerPC alone (macppc), or with a 68K half that
	 * only reports it needs a Power Macintosh (a "safe fat" one: PgColorX 1.22 answers "68K is unsupported"). The desktop
	 * runs their PowerPC code; the web player runs 68K code only. One with no code (platform "java", answered by HyperZebra
	 * itself) is not one.
	 */
	static List<String> powerPcOnlyExternals(File folder) throws IOException {
		File xml = new File(folder, "_stack.xml");
		if (!xml.isFile()) return new ArrayList<>();
		java.util.Map<String, Boolean> runs = new java.util.LinkedHashMap<>(); // name (type) -> has 68K code that works
		for (Matcher m = EXTERNAL.matcher(new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8)); m.find(); ) {
			String a = m.group(1), name = attribute(a, "name"), platform = attribute(a, "platform").toLowerCase(java.util.Locale.ROOT);
			String key = name + " (" + attribute(a, "type") + ")";
			if (!platform.contains("68k") && !platform.contains("ppc")) continue; // no code: HyperZebra's own ("java": Mosslight's KStealKeyX)
			boolean works = false;
			if (platform.contains("68k")) {
				File code = new File(folder, attribute(a, "file"));
				works = !code.isFile() || !PpcRuntime.powerPcOnlyFat(Files.readAllBytes(code.toPath()));
			}
			runs.merge(key, works, Boolean::logicalOr);
		}
		List<String> out = new ArrayList<>();
		for (java.util.Map.Entry<String, Boolean> e : runs.entrySet()) if (!e.getValue()) out.add(e.getKey().replaceFirst(" \\(.*\\)$", ""));
		return out;
	}

	/** Home's file beside the stack in the export (the player opens a stack of that name as Home) */
	static final String HOME_FILE = "Home.hzb";
	private static final Pattern HANDLER = Pattern.compile("(?im)^[ \\t]*(?:on|function)[ \\t]+([a-z_][a-z0-9_]*)");
	private static final Pattern SCRIPT = Pattern.compile("(?s)<script>(.*?)</script>");

	/**
	 * Home's handlers that a stack's scripts call (a statement that starts with the name, or name( for a function) and do not
	 * define themselves. HyperCard's own messages do not count (Home handling openStack is not why a stack needs it).
	 */
	static Set<String> homeHandlersCalled(String homeXml, List<String> stackXmls) {
		Set<String> homes = new LinkedHashSet<>(), own = new LinkedHashSet<>(), called = new LinkedHashSet<>();
		for (Matcher m = HANDLER.matcher(scripts(homeXml)); m.find(); ) homes.add(m.group(1).toLowerCase(java.util.Locale.ROOT));
		StringBuilder all = new StringBuilder();
		for (String x : stackXmls) all.append(scripts(x)).append('\n');
		String text = all.toString().toLowerCase(java.util.Locale.ROOT);
		for (Matcher m = HANDLER.matcher(text); m.find(); ) own.add(m.group(1));
		for (String h : homes) {
			if (own.contains(h) || TUtil.isSystemMessage(h)) continue;
			String q = Pattern.quote(h);
			if (Pattern.compile("(?m)^[ \\t]*" + q + "(?![a-z0-9_])").matcher(text).find() || Pattern.compile("(?<![a-z0-9_])" + q + "[ \\t]*\\(").matcher(text).find()) called.add(h);
		}
		return called;
	}
	private static final Pattern HOME_STACK = Pattern.compile("(?<![a-z0-9_])(?:stack[ \\t]+(?:\"home\"|home)|(?:script|name|id|size|cards|cds|backgrounds|bkgnds|bgs|\\d|\")[ \\t]+(?:of|in)[ \\t]+home)(?![a-z0-9_])");
	/** Whether a stack's scripts name stack Home as an object (the script of stack Home, stack "Home", the script of home: E.A.T.):
	 *  HyperCard always has one */
	static boolean namesHomeStack(List<String> stackXmls) {
		for (String x : stackXmls) if (HOME_STACK.matcher(scripts(x).toLowerCase(java.util.Locale.ROOT)).find()) return true;
		return false;
	}
	/** The scripts of a stack file, one after another (the text between <script> and </script>, entities as they are read) */
	private static String scripts(String xml) {
		StringBuilder b = new StringBuilder();
		for (Matcher m = SCRIPT.matcher(xml); m.find(); ) b.append(m.group(1).replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")).append('\n');
		return b.toString();
	}

	/** The files beside a stack that go with it come to at most this much */
	static final long MAX_FILES_BYTES = 256L << 20;
	private static final java.util.Set<String> MEDIA_EXTENSIONS = java.util.Set.of("mov", "moov", "movie", "qt", "mp3", "mid", "midi", "aif", "aiff", "aifc", "wav", "snd");
	private static final java.util.Set<String> MEDIA_TYPES = java.util.Set.of("MooV", "Midi", "AIFF", "AIFC", "sfil", "MPG3", "WAVE");

	/**
	 * The files (not stacks) beside a stack, or in a folder beside it, that its scripts name: the name as it is ("Original.TTR",
	 * "BGM:Title"), or for a movie or sound file a numbered name whose other parts the scripts give ("GCM" and ".Movie" for
	 * GCM1.Movie: a script puts the number in while it runs). {@code text} is the scripts' text as scriptText gives it, with
	 * the stack's own files left out (withoutOwnFiles). Not a stack's source: a file with the name of the stack (stackName,
	 * may be null) beside it, or one beside a .hzb of its name (Train Set beside Train Set.hzb: the raw HyperCard stack it
	 * was converted from), though a script gives that name (Train Set's getStackName: return "Train Set"). Nor the files of
	 * the stack's own folder (self, a folder stack: they are packed into the .hzb), though its scripts name the folder: a music
	 * video's folder "stack" was named by "… of this stack" texts and went with the export a second time, unpacked.
	 */
	static List<File> namedFiles(File around, String text) { return namedFiles(around, text, null, null); }
	static List<File> namedFiles(File around, String text, String stackName) { return namedFiles(around, text, stackName, null); }
	static List<File> namedFiles(File around, String text, String stackName, File self) {
		List<File> found = new ArrayList<>();
		if (around == null || !around.isDirectory()) return found;
		List<File> candidates = new ArrayList<>();
		java.io.FileFilter plain = f -> f.isFile() && !f.getName().startsWith(".") && !f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") && !f.getName().equals("Icon\r");
		File[] beside = around.listFiles(plain);
		if (beside != null) candidates.addAll(java.util.Arrays.asList(beside));
		File own = self == null ? null : self.getAbsoluteFile();
		File[] folders = around.listFiles(f -> f.isDirectory() && !f.getName().startsWith(".") && !f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") && !f.getName().equals("_unpacked")
			&& !f.getAbsoluteFile().equals(own));
		if (folders != null) for (File folder : folders) { File[] in = folder.listFiles(plain); if (in != null) candidates.addAll(java.util.Arrays.asList(in)); }
		java.util.Collections.sort(candidates);
		for (File f : candidates) {
			String name = scriptName(f.getName());
			boolean inFolder = !f.getParentFile().getAbsoluteFile().equals(around.getAbsoluteFile());
			String path = inFolder ? scriptName(f.getParentFile().getName()) + ":" + name : name;
			if (!inFolder && stackName != null && name.equals(scriptName(stackName)) || new File(f.getParentFile(), f.getName() + ".hzb").exists()) continue;
			boolean named = inFolder && namesFolder(text, f.getParentFile().getName()) || text.contains("\"" + name + "\"") || text.contains(":" + name + "\"") || inFolder && text.contains(path + "\"")
				// the whole text of a field or button, or a line of it (M.J.DASH's song list: cd fld "songs" holds justice-gu.Movie)
				|| text.contains(">" + name + "<") || text.contains(">" + name + "\n") || text.contains("\n" + name + "<") || text.contains("\n" + name + "\n");
			if (!named && isMedia(f)) {
				// the parts between the numbers, each long enough to mean something, all in the scripts
				String[] parts = name.split("[0-9]+");
				boolean all = parts.length > 1 || !name.equals(parts[0]);
				for (String part : parts) if (part.length() >= 2 && !text.contains(part)) all = false; else if (part.length() < 2 && !part.isEmpty()) all = false;
				named = all && parts.length > 0;
			}
			if (named) found.add(f);
		}
		return found;
	}
	/**
	 * A stack file's text without the names of the stack's own files in its folder: its <media> entries (Train Set's
	 * <file>vers_2.data</file>, which is not a file of "2.4 Player Resources" beside it), the pictures of cards and
	 * backgrounds (<bitmap>), its patterns, its externals' file="…". What is left is the scripts and the objects' texts.
	 */
	static String withoutOwnFiles(String xml) {
		return OWN_FILES.matcher(xml).replaceAll("");
	}
	private static final Pattern OWN_FILES = Pattern.compile("(?s)<media>.*?</media>|<(bitmap|pattern|file)>[^<]*</\\1>| file=\"[^\"]*\"");
	private static boolean isMedia(File f) {
		String n = f.getName();
		int dot = n.lastIndexOf('.');
		if (dot > 0 && MEDIA_EXTENSIONS.contains(n.substring(dot + 1).toLowerCase(java.util.Locale.ROOT))) return true;
		byte[] info = FinderInfo68k.read(f);
		return info != null && info.length >= 4 && MEDIA_TYPES.contains(new String(info, 0, 4, StandardCharsets.ISO_8859_1));
	}

	/** At most this many other stacks go with a stack */
	static final int MAX_OTHER_STACKS = 30;

	/** A stack that goes with the exported one: its .hzb (a file or a folder), the HyperCard stack it was converted from for
	 *  the export (null: it is an .hzb already), its place in the export ("Items.hzb", "DATA/fvr2_engine.hzb") */
	static final class Other {
		final File file, original; final String place;
		Other(File file, File original, String place) { this.file = file; this.original = original; this.place = place; }
	}
	/**
	 * The other stacks of a stack's work: the stacks beside it whose names its scripts give, quoted ("DD lib") or after the
	 * word stack (go stack Items) or put together from a quoted part and a value ("Mission" & n: stackNameParts), the stacks in a
	 * folder beside it that the scripts give by that folder and name
	 * ("DATA:fvr2_engine": FROMINE VR2 and KYMG keep their engines there), and the stacks those name in turn. Names a script
	 * puts together from values alone are not known here. self (the stack's own file or folder) and a stack with the main stack's
	 * name are left out.
	 * Beside the .hzb stacks, the HyperCard stacks as they came (a work of several stacks of which only the first was opened
	 * yet: the desktop converts the others when a script goes to them): converted into convertIn, which has no such desktop
	 * after the export. One that cannot be converted (Private Access) is a note. encoding: what one whose text does not tell
	 * its encoding takes (the main stack's).
	 */
	static List<Other> otherStacks(File around, File self, String mainFile, String mainXml, StackTextEncoding encoding, File convertIn, List<String> notes) {
		List<Other> found = new ArrayList<>();
		java.io.FileFilter hzb = f -> { String n = f.getName(); return n.toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") && !n.startsWith("."); };
		java.io.FileFilter plain = f -> f.isFile() && !f.getName().startsWith(".") && !hzb.accept(f) && f.length() <= MAX_FILES_BYTES
			&& !new File(f.getParentFile(), f.getName() + ".hzb").exists() && StackConverter.isHyperCardStack(f);
		java.io.FileFilter stackFile = f -> hzb.accept(f) || plain.accept(f);
		File[] beside = around == null ? null : around.listFiles(stackFile);
		if (beside == null) return found;
		List<File> list = new ArrayList<>(java.util.Arrays.asList(beside));
		File[] folders = around.listFiles(f -> f.isDirectory() && !hzb.accept(f) && !f.getName().startsWith(".") && !f.getName().equals("_unpacked"));
		if (folders != null) for (File folder : folders) { File[] in = folder.listFiles(stackFile); if (in != null) list.addAll(java.util.Arrays.asList(in)); }
		// (the .hzb stacks first: a HyperCard stack of the same name is what one was made from)
		list.sort((a, b) -> hzb.accept(a) != hzb.accept(b) ? (hzb.accept(a) ? -1 : 1) : a.compareTo(b));
		Set<File> left = new LinkedHashSet<>();
		Set<String> places = new LinkedHashSet<>();
		for (File f : list) if (self == null || !f.getAbsoluteFile().equals(self)) left.add(f);
		java.util.ArrayDeque<String> texts = new java.util.ArrayDeque<>();
		texts.add(scriptText(mainXml));
		while (!texts.isEmpty() && found.size() < MAX_OTHER_STACKS) {
			String text = texts.poll();
			List<String[]> parts = stackNameParts(text);
			for (java.util.Iterator<File> it = left.iterator(); it.hasNext() && found.size() < MAX_OTHER_STACKS; ) {
				File f = it.next();
				boolean inFolder = !f.getParentFile().getAbsoluteFile().equals(around.getAbsoluteFile()), raw = !hzb.accept(f);
				String folder = f.getParentFile().getName(), named = null;
				for (String base : baseNames(f, raw)) {
					if (!inFolder && (base + ".hzb").equalsIgnoreCase(mainFile)) { named = null; break; }
					if (named == null && (inFolder ? text.contains(scriptName(folder + ":") + scriptName(base) + "\"") || namesFolder(text, folder)
						: namesStack(text, scriptName(base)) || namesByPart(parts, scriptName(base)))) named = base;
				}
				if (named == null) continue;
				it.remove();
				String place = (inFolder ? folder + "/" : "") + named + ".hzb";
				if (!places.add(place.toLowerCase(java.util.Locale.ROOT))) continue;
				File stack = f;
				if (raw) try {
					File in = new File(convertIn, Integer.toString(found.size()));
					if (!in.mkdirs()) throw new IOException("Could not make a folder to convert in");
					stack = StackConverter.convert(f, new File(in, named + ".hzb"), null, null, encoding).out();
				} catch (IOException | RuntimeException e) {
					notes.add(String.format(dialogText("A stack this stack uses was left out: %s"), f.getName() + " (" + (e.getMessage() == null ? e.toString() : e.getMessage()) + ")"));
					continue;
				}
				found.add(new Other(stack, raw ? f : null, place));
				String xml = stackXml(stack);
				if (xml != null) texts.add(scriptText(xml));
			}
		}
		return found;
	}
	/** The names scripts may give a stack file: an .hzb's without that; a HyperCard stack's own, then without the ending an
	 *  archive or a download gave it ("Items.stak") */
	private static List<String> baseNames(File f, boolean raw) {
		String n = f.getName();
		if (!raw) return List.of(n.substring(0, n.length() - 4));
		String bare = n.replaceFirst("(?i)\\.(stak|stack|bin|hc)$", "");
		return bare.equals(n) || bare.isEmpty() ? List.of(n) : List.of(bare, n);
	}
	/** A host file's name as scripts give it, in lower case: composed (a disk gives ガ as two characters), "/" for the host's ":" */
	static String scriptName(String hostName) {
		boolean end = hostName.endsWith(":"); // (a folder with its colon)
		String n = Platform.get().normalize(end ? hostName.substring(0, hostName.length() - 1) : hostName, UnicodeNorm.Form.NFC).replace(':', '/');
		return (end ? n + ":" : n).toLowerCase(java.util.Locale.ROOT);
	}
	/**
	 * Whether a script text gives a folder's name as a path part ("Resource Stacks", ":Maps:", the list
	 * "Resource Stacks,BGM Movies,Maps,Saved Games"): between quotes, colons or commas. RAVEN -Wings ZERO- finds its
	 * resource and map stacks by listing such folders while it runs (MtFilesInFldr(getPath("Res"),"T:STAK")), so all that
	 * is in them goes with it.
	 */
	static boolean namesFolder(String text, String folder) {
		String name = scriptName(folder);
		if (name.length() < 3) return false;
		for (int at = text.indexOf(name); at >= 0; at = text.indexOf(name, at + 1)) {
			int end = at + name.length();
			char before = at == 0 ? ' ' : text.charAt(at - 1), after = end >= text.length() ? ' ' : text.charAt(end);
			// (":Maps:" ends the string there: "DATA:fvr2_engine" names one stack in DATA, not all of it)
			if ("\":,".indexOf(before) >= 0 && (after == '"' || after == ',' || after == ':' && end + 1 < text.length() && text.charAt(end + 1) == '"')) return true;
		}
		return false;
	}
	/**
	 * The volume names the scripts give before a path to the files beside the stack: "Cosmic Osmo CD" from
	 * "Cosmic Osmo CD:Cosmic Osmo Files:CO.Resource", where Cosmic Osmo Files/CO.Resource (or CO.Resource.hzb, its conversion)
	 * is there. A CD-ROM title checks for its CD by such a path ("Can't find required resources…" and quits); the browser
	 * has no such disk, so the page names the stack's folder so (data-volumes, PlayerUiHost.pageVolumes). Only a name with a
	 * path after it that is found there counts, so a volume the scripts merely mention ("Macintosh HD:System Folder:") is
	 * not one. In the scripts' own case (the first seen).
	 */
	static List<String> namedVolumes(File around, String text) {
		List<String> found = new ArrayList<>();
		if (around == null || !around.isDirectory()) return found;
		for (int at = text.indexOf('"'); at >= 0; ) {
			int end = text.indexOf('"', at + 1);
			if (end < 0) break;
			String s = text.substring(at + 1, end);
			at = text.indexOf('"', end + 1);
			int colon = s.indexOf(':');
			if (colon <= 0 || colon > 27 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) continue;
			String volume = s.substring(0, colon), rest = s.substring(colon + 1);
			while (rest.endsWith(":")) rest = rest.substring(0, rest.length() - 1);
			if (rest.isEmpty() || volume.trim().isEmpty() || volume.equalsIgnoreCase("Macintosh HD") || volume.equalsIgnoreCase(FileSystem68k.BOOT_VOLUME_NAME) || volume.equalsIgnoreCase("Home")) continue;
			boolean known = false;
			for (String v : found) known |= v.equalsIgnoreCase(volume);
			if (known || !existsBeside(around, rest.split(":"))) continue;
			found.add(volume);
		}
		return found;
	}
	/** Whether the Mac path parts name a file or folder in that folder (each part in any case; the last as name or name.hzb) */
	private static boolean existsBeside(File folder, String[] parts) {
		File at = folder;
		for (int i = 0; i < parts.length; i++) {
			String part = parts[i].replace('/', ':'); // (a "/" in a Mac name is a ":" in the host's)
			if (part.isEmpty()) return false;
			File[] in = at.listFiles();
			if (in == null) return false;
			File next = null;
			for (File f : in) {
				String n = f.getName();
				if (n.equalsIgnoreCase(part) || i == parts.length - 1 && n.equalsIgnoreCase(part + ".hzb")) { next = f; break; }
			}
			if (next == null) return false;
			at = next;
		}
		return true;
	}
	/** The folders beside a stack whose names its scripts give (namesFolder): they go with it, empty ones too (not the stack's
	 *  own folder, self: it is the packed .hzb) */
	static List<File> namedFolders(File around, String text) { return namedFolders(around, text, null); }
	static List<File> namedFolders(File around, String text, File self) {
		List<File> found = new ArrayList<>();
		File own = self == null ? null : self.getAbsoluteFile();
		File[] folders = around == null ? null : around.listFiles(f -> f.isDirectory() && !f.getName().startsWith(".")
			&& !f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") && !f.getName().equals("_unpacked") && !f.getAbsoluteFile().equals(own));
		if (folders == null) return found;
		java.util.Arrays.sort(folders);
		for (File f : folders) if (namesFolder(text, f.getName())) found.add(f);
		return found;
	}
	/** A stack file's text as scripts give names: lower case, quotes as they are */
	/** Whether the stack holds data of a built-in extension: a timeline (of a card or of the stack), a pixel effect */
	static boolean holdsData(OStack stack, Extensions.Info info) {
		if (info == Extensions.TIMELINE) {
			if (!stack.shows.isEmpty()) return true;
			if (stack.cdCacheList != null) for (OCard c : stack.cdCacheList) if (!c.timelines.isEmpty() || !c.shows.isEmpty()) return true;
			return false;
		}
		if (info == Extensions.PIXELS) return stack.pixelEffects != PixelEffects.EMPTY;
		return false;
	}
	/** The scripts of the stack, its cards and backgrounds and their parts, one text (Extensions.mentionedIn) */
	static String stackScripts(OStack stack) {
		StringBuilder b = new StringBuilder();
		java.util.function.Consumer<OObject> add = o -> { if (o != null && o.scriptList != null) for (String line : o.scriptList) b.append(line).append('\n'); };
		add.accept(stack);
		List<OCardBase> owners = new ArrayList<>();
		if (stack.cdCacheList != null) owners.addAll(stack.cdCacheList);
		if (stack.bgCacheList != null) owners.addAll(stack.bgCacheList);
		for (OCardBase owner : owners) {
			add.accept(owner);
			if (owner.partsList != null) for (OObject p : owner.partsList) add.accept(p);
			if (owner.shapeList != null) for (OObject p : owner.shapeList) add.accept(p);
		}
		return b.toString();
	}
	private static String scriptText(String xml) {
		return Platform.get().normalize(xml.replace("&quot;", "\"").replace("&amp;", "&"), UnicodeNorm.Form.NFC).toLowerCase(java.util.Locale.ROOT);
	}
	/** Whether a script text gives that stack name: "name", or stack name / stack "name" ending there */
	static boolean namesStack(String text, String name) {
		if (name.isEmpty()) return false;
		if (text.contains("\"" + name + "\"")) return true;
		// a path ending in it: "Cosmic Osmo CD:Cosmic Osmo Help" (go to the stack on the CD the work came on)
		if (text.contains(":" + name + "\"")) return true;
		String key = "stack " + name;
		for (int at = text.indexOf(key); at >= 0; at = text.indexOf(key, at + 1)) {
			int end = at + key.length();
			if (end >= text.length() || !Character.isLetterOrDigit(text.charAt(end))) return true;
		}
		// go Verb Conjugation, go to File Index: the bare words of the line, a stack's name (TTalk: goDestinationAsWritten)
		for (int at = text.indexOf(name); at >= 0; at = text.indexOf(name, at + 1)) {
			int end = at + name.length(), line = text.lastIndexOf('\n', at) + 1;
			while (end < text.length() && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) end++;
			if (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r' && text.charAt(end) != '<' && !text.startsWith("--", end)) continue;
			if (GO_BEFORE.matcher(text.substring(Math.max(line, at - 200), at)).find()) return true;
		}
		return false;
	}
	private static final Pattern STACK_LINE = Pattern.compile("(?<![a-z0-9_])(?:go|stack|using)(?![a-z0-9_])");
	/**
	 * The quoted parts of stack names the scripts put together: go to stack ("Mission" & n) (OneShot), go cd "Pref" of stack
	 * (the destination & ".Help") (MarukanSTACK), in the statements that go to a stack or name one: {start, end} of a name, one
	 * of them null. Of three letters or more, and not the word stack itself (do "go stack " & it).
	 */
	static List<String[]> stackNameParts(String text) {
		List<String[]> found = new ArrayList<>();
		for (String line : text.split("[\r\n]")) {
			if (line.indexOf('&') < 0 || line.indexOf('"') < 0 || line.length() > 1000 || !STACK_LINE.matcher(line).find()) continue;
			for (int at = line.indexOf('"'); at >= 0; ) {
				int end = line.indexOf('"', at + 1);
				if (end < 0) break;
				String part = line.substring(line.lastIndexOf(':', end) > at ? line.lastIndexOf(':', end) + 1 : at + 1, end);
				boolean joinedBefore = line.substring(0, at).stripTrailing().endsWith("&"), joinedAfter = line.substring(end + 1).stripLeading().startsWith("&");
				if (part.strip().length() >= 3 && !part.strip().equals("stack")) {
					if (joinedAfter) found.add(new String[] {part, null});
					if (joinedBefore) found.add(new String[] {null, part});
				}
				at = line.indexOf('"', end + 1);
			}
		}
		return found;
	}
	private static boolean namesByPart(List<String[]> parts, String name) {
		for (String[] p : parts) if (p[0] != null && name.length() > p[0].length() && name.startsWith(p[0]) || p[1] != null && name.length() > p[1].length() && name.endsWith(p[1])) return true;
		return false;
	}
	private static final Pattern GO_BEFORE = Pattern.compile("(?:^|[ \\t>])go[ \\t]+(?:to[ \\t]+)?$");
	/** The _stack.xml of a stack folder or a single-file .hzb, unsealed with HyperZebra's key; null when it cannot be read */
	private static String stackXml(File stack) {
		try {
			byte[] data;
			if (stack.isDirectory()) {
				File x = new File(stack, "_stack.xml");
				if (!x.isFile()) return null;
				data = Files.readAllBytes(x.toPath());
			} else {
				try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack)) {
					java.util.zip.ZipEntry e = z.getEntry("_stack.xml");
					if (e == null) return null;
					try (java.io.InputStream in = z.getInputStream(e)) { data = in.readAllBytes(); }
				}
			}
			if (StackSeal.isSealed(data)) {
				if (StackSeal.needsPassword(data)) return null;
				data = StackSeal.unseal(data, null);
			}
			return new String(data, StandardCharsets.UTF_8);
		} catch (IOException | java.security.GeneralSecurityException | RuntimeException e) {
			return null;
		}
	}
	/** A single-file .hzb's entries into a folder */
	private static void unzip(File zip, File folder) throws IOException {
		try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new java.io.FileInputStream(zip))) {
			for (java.util.zip.ZipEntry e; (e = z.getNextEntry()) != null; ) {
				String n = e.getName();
				if (e.isDirectory() || n.contains("..") || n.equals("mimetype")) continue;
				File f = new File(folder, n);
				f.getParentFile().mkdirs();
				Files.copy(z, f.toPath(), StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}

	private static final Pattern MOVIE_COMMAND = Pattern.compile("(?im)^[ \\t]*(?:open[ \\t]+movie|movie)[ \\t]+\\S");
	private static final Pattern SCRIPT_ELEMENT = Pattern.compile("(?s)<script>(.*?)</script>");
	/** Whether the stack XML's scripts (not its fields' text) open movies with HyperCard 2.4's own Movie XCMD (open movie f /
	 *  Movie f,style,…) */
	static boolean usesBuiltInMovie(String xml) {
		if (xml == null) return false;
		for (Matcher m = SCRIPT_ELEMENT.matcher(xml); m.find(); ) if (MOVIE_COMMAND.matcher(m.group(1)).find()) return true;
		return false;
	}

	/**
	 * The keys of the page's virtual game pad (player.html shows it on touch screens: a phone has no keyboard), for a stack
	 * that reads keys as they are held: one that calls KStealKeyX (its keys from the strings it is given, the most used first:
	 * "^op^cm^au^ad" = option, command, up, down), one whose 68K externals call GetKeys ($A976: they poll the keyboard), or
	 * one with an arrowKey handler. Tokens: up down left right space return tab esc delete fwddelete shift option control
	 * command, num0…num9 (the keypad), a letter, a digit or another character (comma for ","). Empty: no pad.
	 */
	static List<String> gamepadKeys(File folder, List<String> stackXmls) throws IOException {
		StringBuilder all = new StringBuilder();
		for (String x : stackXmls) all.append(scripts(x)).append('\n');
		String text = all.toString();
		boolean steal = STEAL_CALL.matcher(text).find(), getKeys = false;
		for (String x : stackXmls) for (Matcher m = EXTERNAL.matcher(x); m.find(); ) if (attribute(m.group(1), "name").toLowerCase(java.util.Locale.ROOT).contains("stealkey")) steal = true;
		// the stack's own 68K externals that poll the keyboard (GetKeys at a word boundary in their code)
		File xml = new File(folder, "_stack.xml");
		if (xml.isFile()) {
			for (Matcher m = EXTERNAL.matcher(new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8)); m.find() && !getKeys; ) {
				String a = m.group(1);
				if (!attribute(a, "platform").toLowerCase(java.util.Locale.ROOT).contains("68k")) continue;
				File code = new File(folder, attribute(a, "file"));
				if (!code.isFile() || code.length() > (4 << 20)) continue;
				byte[] b = Files.readAllBytes(code.toPath());
				for (int i = 0; i + 1 < b.length; i += 2) if (b[i] == (byte) 0xA9 && b[i + 1] == (byte) 0x76) { getKeys = true; break; }
			}
		}
		boolean arrowKey = ARROWKEY_HANDLER.matcher(text).find();
		// the game loop's keyHeld("space"), keyPressed, keyReleased (INPUT-TOUCH-PWA-SPEC-ja.md §7): their keys, each counted
		java.util.Map<String, Integer> count = new java.util.LinkedHashMap<>();
		for (Matcher m = KEY_HELD_CALL.matcher(text); m.find(); ) { String t = heldKeyToken(m.group(1)); if (t != null) count.merge(t, 1, Integer::sum); }
		boolean held = !count.isEmpty();
		if (!steal && !getKeys && !arrowKey && !held) return new ArrayList<>();
		// the keys named in KStealKeyX's strings (its calls' literals, and any string of its ^xx names), each counted
		if (steal) {
			for (Matcher m = STEAL_LITERAL.matcher(text); m.find(); ) for (String t : stealTokens(m.group(1))) count.merge(t, 1, Integer::sum);
			for (Matcher m = STEAL_QUOTED.matcher(text); m.find(); ) if (STEAL_NAME.matcher(m.group(1)).find() && !STEAL_LITERAL_AT.matcher(text.substring(Math.max(0, m.start() - 24), m.start() + 1)).find())
				for (String t : stealTokens(m.group(1))) count.merge(t, 1, Integer::sum);
		}
		List<String> out = new ArrayList<>(count.keySet());
		// the most used first (a key in every call is the game's main one), then as they first came
		List<String> order = new ArrayList<>(out);
		out.sort((p, q) -> count.get(q) - count.get(p) != 0 ? count.get(q) - count.get(p) : order.indexOf(p) - order.indexOf(q));
		if (out.isEmpty()) out.addAll(steal || getKeys ? List.of("up", "down", "left", "right", "space", "return") : List.of("up", "down", "left", "right"));
		return out;
	}
	private static final Pattern KEY_HELD_CALL = Pattern.compile("(?i)\\bkey(?:held|pressed|released)\\s*\\(\\s*\"([^\"]{1,12})\"");
	/** A key as keyHeld names it, as the game pad's token (null: one the pad does not have) */
	static String heldKeyToken(String key) {
		String k = key.trim().toLowerCase(java.util.Locale.ROOT);
		switch (k) {
			case "left": case "right": case "up": case "down": case "space": case "return": case "shift": case "option": case "command": case "control": return k;
			case "alt": return "option"; case "cmd": return "command"; case "ctrl": return "control";
			case "escape": case "esc": return "esc";
			case "backspace": return "delete"; case "delete": return "fwddelete";
		}
		if (k.length() == 1 && (Character.isLetterOrDigit(k.charAt(0)) || k.charAt(0) == ',')) return k.equals(",") ? "comma" : k;
		return null;
	}

	private static final java.util.Set<String> PAD_NAMES = java.util.Set.of("up", "down", "left", "right", "space", "return", "enter", "tab", "esc",
		"delete", "fwddelete", "comma", "shift", "option", "command", "control");
	private static final String PAD_CHARACTERS = "abcdefghijklmnopqrstuvwxyz0123456789;=-./`[\\]'";
	/** The game pad's keys as typed in the export dialog (names, commas or spaces between): the ones the page knows, each once */
	static List<String> parseGamepadKeys(String text) {
		List<String> out = new ArrayList<>();
		for (String t : (text == null ? "" : text).split("[\\s,]+")) {
			t = t.toLowerCase(java.util.Locale.ROOT);
			if (t.equals("cmd")) t = "command"; else if (t.equals("opt") || t.equals("alt")) t = "option"; else if (t.equals("ctrl")) t = "control";
			else if (t.equals("escape")) t = "esc";
			boolean ok = PAD_NAMES.contains(t) || t.matches("num[0-9]") || t.length() == 1 && PAD_CHARACTERS.indexOf(t.charAt(0)) >= 0;
			if (ok && !out.contains(t)) out.add(t);
		}
		return out;
	}
	private static final Pattern STEAL_CALL = Pattern.compile("(?i)stealkey[a-z0-9]*[ \\t]*\\(");
	private static final Pattern STEAL_LITERAL = Pattern.compile("(?i)stealkey[a-z0-9]*[ \\t]*\\([ \\t]*\"([^\"\\r\\n]*)\"");
	private static final Pattern STEAL_LITERAL_AT = Pattern.compile("(?i)stealkey[a-z0-9]*[ \\t]*\\([ \\t]*\"$");
	private static final Pattern STEAL_QUOTED = Pattern.compile("\"([^\"\\r\\n]*)\"");
	private static final Pattern STEAL_NAME = Pattern.compile("\\^(?:au|ad|al|ar|re|sh|sf|op|ct|cm|es|de|dl|t[0-9])");
	private static final Pattern ARROWKEY_HANDLER = Pattern.compile("(?im)^[ \\t]*on[ \\t]+arrowkey\\b");
	/** KStealKeyX's key string as pad tokens (HzKStealKeyX's names; Caps Lock is no key to press) */
	static List<String> stealTokens(String keys) {
		List<String> out = new ArrayList<>();
		for (int i = 0; i < keys.length(); i++) {
			char c = keys.charAt(i);
			String t = null;
			if (c == '^' && i + 2 < keys.length()) {
				String k = keys.substring(i + 1, i + 3).toLowerCase(java.util.Locale.ROOT);
				i += 2;
				switch (k) {
					case "au": t = "up"; break; case "ad": t = "down"; break; case "al": t = "left"; break; case "ar": t = "right"; break;
					case "re": t = "return"; break; case "sh": case "sf": t = "shift"; break; case "op": t = "option"; break;
					case "ct": t = "control"; break; case "cm": t = "command"; break; case "es": t = "esc"; break;
					case "de": t = "delete"; break; case "dl": t = "fwddelete"; break;
					default: if (k.charAt(0) == 't' && Character.isDigit(k.charAt(1))) t = "num" + k.charAt(1);
				}
			} else if (c == ' ') t = "space";
			else if (c == ',') t = "comma";
			else if (c > 32 && c < 127) t = String.valueOf(Character.toLowerCase(c));
			if (t != null && !out.contains(t)) out.add(t);
		}
		return out;
	}

	/** Whether the stack file lists externals of 68K code (platform mac68k; a fat one with PowerPC code too counts) */
	static boolean has68kExternals(File xml) throws IOException {
		return EXTERNAL_68K.matcher(new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8)).find();
	}

	private static String dialogText(String english) {
		International intl = HZ.intl();
		return intl != null ? intl.getDialogText(english) : english;
	}

	/** The packed stack's name in the folder: the stack's name (characters a web address or a file system dislikes as _)
	 *  and .hzb; stack.hzb for a stack without a name */
	static String stackFileName(OStack stack) {
		String n = stack.name == null ? "" : stack.name.trim();
		n = n.replaceAll("[\\\\/:*?\"<>|#%&+\\p{Cntrl}]", "_");
		if (n.isEmpty() || n.startsWith(".")) n = "stack";
		return n + ".hzb";
	}

	private static String htmlAttribute(String s) {
		return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/** The stack's folder without what a packed stack leaves out (the movie cache, unfinished writes, the working folder's mark,
	 *  the mimetype of a folder unpacked from a .hzb by hand) */
	/**
	 * The stack's machine and AI-chat translations (StackTranslation's cache, which the browser does not have) into the copy
	 * as its own translations, Languages/<tag>.po: the page shows the stack in the viewer's language (?lang=en) as
	 * HyperZebra does with Show translation on. A catalog the stack has already keeps its entries; the others are added to it.
	 */
	static void addCachedTranslations(OStack stack, File work) throws IOException {
		java.util.Map<String, java.util.Map<String, String>> all = StackTranslation.cachedTranslations(stack);
		for (java.util.Map.Entry<String, java.util.Map<String, String>> lang : all.entrySet()) {
			File po = new File(new File(work, StackLanguages.FOLDER), lang.getKey() + ".po");
			java.util.Map<String, String> own = java.util.Collections.emptyMap();
			if (po.isFile()) {
				try (java.io.Reader r = new java.io.InputStreamReader(new java.io.FileInputStream(po), StandardCharsets.UTF_8)) { own = International.Catalog.read(r).entries; }
			}
			StringBuilder sb = new StringBuilder();
			if (!po.isFile()) {
				sb.append("# ").append(stack.name == null ? "" : stack.name.trim()).append(": machine/AI translation (HyperZebra's translation cache), written by Export for Web\n");
				sb.append("msgid \"\"\nmsgstr \"\"\n\"Language: ").append(lang.getKey()).append("\\n\"\n\"Content-Type: text/plain; charset=UTF-8\\n\"\n");
			} else sb.append("\n# machine/AI translation (HyperZebra's translation cache), added by Export for Web\n");
			int added = 0;
			for (java.util.Map.Entry<String, String> e : lang.getValue().entrySet()) {
				if (own.containsKey(e.getKey())) continue;
				sb.append("\nmsgid ").append(International.Catalog.quote(e.getKey())).append("\nmsgstr ").append(International.Catalog.quote(e.getValue())).append('\n');
				added++;
			}
			if (added == 0) continue;
			po.getParentFile().mkdirs();
			Files.write(po.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		}
	}

	static void copyStackFolder(Path from, Path to) throws IOException {
		Files.createDirectories(to);
		try (Stream<Path> all = Files.walk(from)) {
			for (Path p : (Iterable<Path>) all::iterator) {
				if (p.equals(from)) continue;
				Path rel = from.relativize(p);
				String n = p.getFileName().toString(), top = rel.getName(0).toString();
				if (top.equals("_qtmovie_cache") || rel.getNameCount() == 1 && (n.equals("bundle.properties") || n.equals("mimetype"))) continue; // (packing writes the mimetype)
				if (n.equals(".DS_Store") || n.equals("Thumbs.db") || n.matches("(?s).+\\.-?[0-9]+\\.tmp")) continue;
				Path q = to.resolve(rel.toString());
				if (Files.isDirectory(p)) Files.createDirectories(q);
				else Files.copy(p, q, StandardCopyOption.COPY_ATTRIBUTES);
			}
		}
	}

	private static final Pattern ICON_OF_BUTTON = Pattern.compile("<icon>\\s*(-?\\d+)\\s*</icon>");
	private static final Pattern ICON_MEDIA = Pattern.compile("<media>\\s*<id>\\s*(-?\\d+)\\s*</id>\\s*<type>\\s*ICON\\s*</type>");

	/**
	 * The icons the stack's buttons show that are not its own (HyperCard's standard ones live in Home): their files copied
	 * into the stack's folder and listed in its stack file, so that the browser, which has no Home, finds them. With them the
	 * ones its scripts set while they run, where a script gives the id or the name (iconsSetByScripts).
	 */
	static List<String> addUsedIcons(OStack stack, File xml) throws IOException { return addUsedIcons(stack.rsrc, xml); }
	/** addUsedIcons with the resources to look in: the stack's (its own, then Home's and the stacks' it uses), or Home's for
	 *  another stack of the work, which the export does not open */
	static List<String> addUsedIcons(Rsrc rsrc, File xml) throws IOException {
		List<String> notes = new ArrayList<>();
		String text = new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8);
		Set<Integer> own = new LinkedHashSet<>(), used = new LinkedHashSet<>();
		for (Matcher m = ICON_MEDIA.matcher(text); m.find(); ) own.add(Integer.parseInt(m.group(1)));
		for (Matcher m = ICON_OF_BUTTON.matcher(text); m.find(); ) { int id = Integer.parseInt(m.group(1)); if (id != 0 && id != -1) used.add(id); } // (-1: a button that shows its picture)
		Set<Integer> shown = new LinkedHashSet<>(used);
		used.addAll(iconsSetByScripts(scripts(text), rsrc));
		StringBuilder media = new StringBuilder();
		List<Integer> missing = new ArrayList<>();
		File dir = xml.getParentFile();
		for (int id : used) {
			if (own.contains(id)) continue;
			String path = rsrc == null ? null : rsrc.getFilePathAll(id, "ICON"), title = path == null ? null : rsrc.getNameAll(id, "ICON");
			File f = path == null ? null : new File(path);
			if (f == null || !f.isFile()) { if (shown.contains(id)) missing.add(id); continue; }
			String name = "ICON_" + id + ".data";
			for (int k = 2; new File(dir, name).exists(); k++) name = "ICON_" + id + "_" + k + ".data";
			Files.copy(f.toPath(), new File(dir, name).toPath());
			media.append("\t<media>\n\t\t<id>").append(id).append("</id>\n\t\t<type>ICON</type>\n\t\t<name>").append(title == null ? "" : htmlAttribute(title)).append("</name>\n\t\t<file>")
				.append(name).append("</file>\n\t\t<attrs>32</attrs>\n\t</media>\n");
		}
		if (media.length() > 0) {
			int end = text.lastIndexOf("</");
			if (end < 0) throw new IOException("The stack file has no end: " + xml.getPath());
			text = text.substring(0, end) + media + text.substring(end);
			Files.write(xml.toPath(), text.getBytes(StandardCharsets.UTF_8));
		}
		if (!missing.isEmpty()) notes.add(String.format(dialogText("Icons not found (the buttons show none): %s"), missing.toString()));
		return notes;
	}

	private static final Pattern SETS_ICON = Pattern.compile("(?im)\\bicon\\b[^\\r\\n]*\\bto\\b");
	private static final Pattern ICON_NUMBER = Pattern.compile("(?<![\\w.])-?\\d{1,5}(?![\\w.])");
	/**
	 * The icons scripts may set (set the icon of me to 2162, to "Next Arrow", or a value put together from such ones: a list
	 * "1011,1013" a loop goes through) and the stack has from Home or a stack it uses: every number and every quoted text of
	 * the scripts that is the id or the name of one. None when no script sets an icon.
	 */
	static Set<Integer> iconsSetByScripts(String scripts, Rsrc rsrc) {
		Set<Integer> found = new LinkedHashSet<>();
		if (rsrc == null || !SETS_ICON.matcher(scripts).find()) return found;
		Set<String> tried = new java.util.HashSet<>();
		for (Matcher m = ICON_NUMBER.matcher(scripts); m.find(); ) {
			if (!tried.add(m.group())) continue;
			int id = Integer.parseInt(m.group());
			if (id != 0 && id != -1 && id >= -32768 && id <= 32767 && rsrc.getFilePathAll(id, "ICON") != null) found.add(id);
		}
		for (Matcher m = QUOTED.matcher(scripts); m.find(); ) {
			String name = m.group(1);
			if (name.isBlank() || !tried.add("\"" + name)) continue;
			int id = rsrc.getRsrcIdAll(name, "ICON");
			if (id != 0 && id != -1) found.add(id);
		}
		return found;
	}

	private static final Pattern PLAY_NAME = Pattern.compile("(?i)\\bplay\\s+(?:\"|&quot;)([^\"&\\r\\n]+)(?:\"|&quot;)|(?i)\\bplay\\s+([A-Za-z_][A-Za-z0-9_]*)");
	private static final Pattern VOICE_NAME = Pattern.compile("(?i)\\[\\s*voice\\s+(?:\"|&quot;)([^\"&\\r\\n]+)(?:\"|&quot;)\\s*\\]");
	private static final Pattern QUOTED = Pattern.compile("(?:\"|&quot;)([^\"&<\\r\\n]{1,63}?)(?:\"|&quot;)");
	private static final Pattern SND_MEDIA = Pattern.compile("<media>\\s*<id>\\s*(-?\\d+)\\s*</id>\\s*<type>\\s*SND\\s*</type>\\s*<name>([^<]*)</name>");

	/**
	 * The sounds the scripts play by name ("play \"boing\"", "play harpsichord") that are not the stack's own but a stack in
	 * use has (HyperCard's Harpsichord, Boing and flute are Home's): their files copied into the stack's folder and listed,
	 * as addUsedIcons does for icons. When a word after play names no sound (a variable), the quoted words of the scripts
	 * that name one are taken instead. Names a script builds from pieces while it runs are not known here.
	 */
	static void addUsedSounds(OStack stack, File xml) throws IOException { addUsedSounds(stack.rsrc, xml); }
	/** addUsedSounds with the resources to look in (Home's for another stack of the work) */
	static void addUsedSounds(Rsrc rsrc, File xml) throws IOException {
		if (rsrc == null) return;
		String text = new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8);
		Set<String> own = new LinkedHashSet<>(), used = new LinkedHashSet<>();
		Set<Integer> ownIds = new LinkedHashSet<>();
		for (Matcher m = SND_MEDIA.matcher(text); m.find(); ) { ownIds.add(Integer.parseInt(m.group(1))); own.add(m.group(2).trim().toLowerCase(java.util.Locale.ROOT)); }
		boolean byVariable = false;
		for (Matcher m = PLAY_NAME.matcher(text); m.find(); ) {
			String n = (m.group(1) != null ? m.group(1) : m.group(2)).trim();
			String low = n.toLowerCase(java.util.Locale.ROOT);
			if (!n.isEmpty() && !low.equals("stop") && !low.equals("movie") && !own.contains(low)) used.add(n);
			if (m.group(2) != null && !own.contains(low) && rsrc.findByNameAll(n, "SND") == null) byVariable = true;
		}
		// (the voices of dialogues: [voice "guard-01"], DIALOGUE-SPEC-ja.md §3.5)
		for (Matcher m = VOICE_NAME.matcher(text); m.find(); ) { String n = m.group(1).trim(); if (!n.isEmpty() && !own.contains(n.toLowerCase(java.util.Locale.ROOT))) used.add(n); }
		// play inst … with the name in a variable (HyperMusic: put "flute" into inst): the scripts' quoted words that name a
		// sound of a stack in use are taken as well
		if (byVariable) for (Matcher s = SCRIPT.matcher(text); s.find(); )
			for (Matcher q = QUOTED.matcher(s.group(1)); q.find(); ) {
				String n = q.group(1).trim();
				if (!n.isEmpty() && !own.contains(n.toLowerCase(java.util.Locale.ROOT)) && rsrc.findByNameAll(n, "SND") != null) used.add(n);
			}
		StringBuilder media = new StringBuilder();
		File dir = xml.getParentFile();
		for (String n : used) {
			Rsrc.rsrcClass r = rsrc.findByNameAll(n, "SND");
			String path = r == null ? null : rsrc.getFilePathAll(n, "SND");
			File f = path == null ? null : new File(path);
			if (f == null || !f.isFile() || ownIds.contains(r.id)) continue;
			String ext = f.getName().contains(".") ? f.getName().substring(f.getName().lastIndexOf('.')) : ".data";
			String file = "SND_" + r.id + ext;
			for (int k = 2; new File(dir, file).exists(); k++) file = "SND_" + r.id + "_" + k + ext;
			Files.copy(f.toPath(), new File(dir, file).toPath());
			ownIds.add(r.id); own.add(n.toLowerCase(java.util.Locale.ROOT));
			media.append("\t<media>\n\t\t<id>").append(r.id).append("</id>\n\t\t<type>SND</type>\n\t\t<name>").append(htmlAttribute(r.name == null ? n : r.name))
				.append("</name>\n\t\t<file>").append(file).append("</file>\n\t\t<attrs>32</attrs>\n\t</media>\n");
		}
		if (media.length() == 0) return;
		int end = text.lastIndexOf("</");
		text = text.substring(0, end) + media + text.substring(end);
		Files.write(xml.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	/** README.txt of the folder (English, as the release READMEs); with68k: the folder has the 68K player */
	/** A rate as the page's attribute gives it: 12, 2.5 */
	static String mipsText(double mips) {
		return mips == Math.rint(mips) ? Long.toString((long) mips) : java.math.BigDecimal.valueOf(mips).stripTrailingZeros().toPlainString();
	}

	static String readme(OStack stack, boolean with68k) { return readme(stack, with68k, false); }
	static String readme(OStack stack, boolean with68k, boolean compiled) { return readme(stack, with68k, compiled, false); }
	static String readme(OStack stack, boolean with68k, boolean compiled, boolean gamepad) { return readme(stack, with68k, compiled, gamepad, 0); }
	static String readme(OStack stack, boolean with68k, boolean compiled, boolean gamepad, double mips) {
		String name = stack.name == null || stack.name.isEmpty() ? "the stack" : stack.name;
		List<String> lines = new ArrayList<>(List.of(
			"This folder plays " + name + " in a web browser (HyperZebra web player).",
			"",
			"How to use it",
			"- Put the whole folder on a web server and open index.html there.",
			"  Opened from the disk (file://), it does not run: browsers do not run web workers and WebAssembly from files.",
			"  To try it on your own computer: open a terminal in this folder, run  python3 -m http.server 8000",
			"  and open http://localhost:8000/ in the browser.",
			"- No server settings are needed: sw.js gives the page the isolation it needs (it reloads once the first time).",
			"- Needs a recent browser with WebAssembly GC: Chrome or Edge 119, Firefox 120, Safari 18.2 or later.",
			"",
			"What it does",
			"- Clicks, typing (also Japanese input), the message box, the menus, answer and ask, wait, idle, visual effects,",
			"  play (the stack's sounds and notes), beep, colour (AddColor), PICT pictures, shapes, paint layers,",
			"  the other stacks this one goes to.",
			"- Command-period (Ctrl-period) stops a running handler.",
			"- A stack with translations (Languages/<tag>.po) has a language button (a globe at the right of the menu bar):",
			"  Original shows it as it is, the others in that language (HyperZebra's menus and dialogs too). The choice is kept",
			"  for the page; index.html?lang=en or ?lang=original chooses in a link; <html data-langmenu=\"off\"> leaves it out.",
			"- Changes are kept in the browser, for this page, as HyperCard keeps a stack's changes: the stack opens again",
			"  as it was left (a stack that can't be modified keeps only what its scripts save with \"save stack\").",
			"  File > Save a Copy... downloads the stack with its changes. index.html?reset forgets them; a new export of",
			"  the stack starts afresh; <html data-save=\"off\"> in index.html keeps nothing.",
			"- A page without the menu bar (left out at export, or hidden by the stack) has a + button at its top right:",
			"  it shows the menus over the card (File > Save a Copy... and the tools too) until it is pressed again."));
		if (with68k) lines.addAll(List.of(
			"- The stack's own 68K external commands (XCMD/XFCN) run as 68K code: the keys they read, what they draw on the",
			"  card, their windows over the card."));
		if (compiled) lines.addAll(List.of(
			"- The stack's scripts were compiled into the player when it was exported (" + (with68k ? PLAYER_68K : "player.wasm") + "): the same",
			"  results as the interpreter, faster. A script changed while it plays (set the script) runs interpreted."));
		if (gamepad) lines.addAll(List.of(
			"- The stack reads keys as they are held (a game): on a touch screen (a phone, a tablet) the page shows a game pad",
			"  under or beside the card, its keys those chosen at the export (data-gamepad in index.html lists them: up, down,",
			"  left, right, space, return, shift, option, command, a letter...; change it to choose others). index.html?gamepad=1 shows",
			"  it on any screen, ?gamepad=0 never; its small button hides it and shows it again."));
		if (mips > 0) lines.addAll(List.of(
			"- The stack plays at the speed limit of its Individual Stack Settings (" + mipsText(mips) + " MIPS, about the speed of a Mac",
			"  of its time): its scripts, its card display and its external commands. <html data-mips=\"...\"> in index.html sets",
			"  another rate (0 or no attribute: as fast as it goes); index.html?prop=hz.stack.mips=0 plays it unlimited in a link."));
		lines.addAll(List.of(
			"",
			"Not yet",
			"- The paint tools, shapes' SVG filters, PowerPC external commands"
				+ (with68k ? "." : ", 68K external commands, movies."),
			"",
			"Files",
			"- index.html, player.js, worker.js, sw.js: the page and its scripts"));
		if (with68k) lines.add("- " + PLAYER_68K + ": HyperZebraTalk core with HyperZebra's 68K Macintosh emulation, for the stack's external commands, built with TeaVM");
		else lines.add("- player.wasm: HyperZebraTalk core, built with TeaVM");
		lines.add("  (compressed - Brotli, or gzip when the scripts were compiled - and unpacked by the page: unbrotli.js where the browser cannot)");
		lines.addAll(List.of(
			"- wasm-gc-runtime.min.js: TeaVM's runtime (Apache License 2.0, see TeaVM-LICENSE.txt)",
			"- " + stackFileName(stack) + ": the stack",
			""));
		return String.join("\n", lines);
	}

	static void deleteTree(Path p) {
		if (p == null || !Files.exists(p)) return;
		try (Stream<Path> all = Files.walk(p)) {
			all.sorted(java.util.Comparator.reverseOrder()).forEach(q -> { try { Files.delete(q); } catch (IOException ignored) {} });
		} catch (IOException ignored) {}
	}
}
