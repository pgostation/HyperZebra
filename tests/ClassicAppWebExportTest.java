import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The Web export of a classic application, step 4: "Export as Application…" > Web (ClassicAppWebExport) on a portable program
 * made here (ClassicPlayerFilesTest's SaveApp in "HyperZebra HD/Apps/Saver", its fork as "._SaveApp", a document with a
 * decomposed Japanese name, the screen setting 800x600) and a stand-in player folder:
 * - the folder "Saver (Web)": index.html (the player's classic.html), the player's files, icon.png, README.txt, manifest.json
 *   (the application's path with the name composed, the startup disk, the screen, app.zip's figures) and app.zip with the
 *   application, its fork and the document; check() finds nothing wrong; no ".part" folder is left
 * - the program's speed setting becomes manifest "mips" (none at the default pace, 0 unpaced, a fixed rate)
 * - exported again: "Saver (Web) 2" with the same id (what visitors saved stays theirs)
 * - a classic PowerPC-only application (PpcHelloApp) and a Carbon one (PpcCarbonHarness's) are exported with cpu "ppc"; one
 *   that imports OpenGL is refused (refusal says why) and nothing is left behind, unless the player folder has the 3D build:
 *   then it is exported with player-classic-3d.wasm and gpu3d.js (manifest "wasm") in place of player-classic.wasm
 * - app.zip unpacked as the page does runs in ClassicPlayer with its own disk as the startup disk (manifest "boot"): the window,
 *   the Counter kept once (not twice: the startup disk is the same folder), 'q' quits
 */
public class ClassicAppWebExportTest {
	/** A PowerPC application: the PEF as its data fork, its cfrg */
	static File pefApp(File f, byte[] pef) throws Exception {
		Files.write(f.toPath(), pef);
		ResourceFile68k rf = new ResourceFile68k(f);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cfrg"), 0, null, 0, PpcCarbonHarness.cfrg()));
		rf.write();
		return f;
	}
	static final String PAGE_MARK = "<!-- stand-in classic.html -->";

	static File player(File dir) throws Exception {
		dir.mkdirs();
		Files.write(new File(dir, ClassicAppWebExport.PAGE).toPath(), (PAGE_MARK + "\n").getBytes(StandardCharsets.UTF_8));
		for (String n : ClassicAppWebExport.PLAYER_FILES) Files.write(new File(dir, n).toPath(), ("stand-in " + n).getBytes(StandardCharsets.UTF_8));
		return dir;
	}

	static File portable(File dir, String name, String rel, File builtApp) throws Exception {
		File hd = new File(dir, PortableProgram.HD);
		File app = new File(hd, rel);
		app.getParentFile().mkdirs();
		PortableProgram.copyFile(builtApp, app, true);
		// a document whose name macOS may give decomposed (テスト書類: the voiced mark apart)
		String nfd = java.text.Normalizer.normalize("テスト書類", java.text.Normalizer.Form.NFD);
		Files.write(new File(app.getParentFile(), nfd).toPath(), "hello".getBytes(StandardCharsets.UTF_8));
		new File(hd, "System Folder/Preferences").mkdirs();
		java.util.Properties props = new java.util.Properties();
		props.setProperty("format", "1"); props.setProperty("name", name); props.setProperty("id", java.util.UUID.randomUUID().toString());
		props.setProperty("program", rel);
		PortableProgram p = PortableProgram.created(dir, props);
		AppSettings s = new AppSettings();
		s.screenSize = "800x600";
		p.putSettings(s);
		p.write();
		return dir;
	}

	static String manifestField(String json, String key) {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*(\"[^\"]*\"|[0-9]+|\\{[^}]*\\}|true|false)").matcher(json);
		return m.find() ? m.group(1) : null;
	}

	static byte[] cfrg() {
		String name = "PpcOnly"; int entrySize = (43 + name.length() + 3) & ~3;
		byte[] b = new byte[32 + entrySize]; b[11] = 1; b[31] = 1;
		int p = 32; b[p] = 'p'; b[p + 1] = 'w'; b[p + 2] = 'p'; b[p + 3] = 'c'; b[p + 11] = 1; b[p + 15] = 1; b[p + 22] = 1; b[p + 23] = 1;
		b[p + 40] = (byte) (entrySize >>> 8); b[p + 41] = (byte) entrySize; b[p + 42] = (byte) name.length();
		for (int i = 0; i < name.length(); i++) b[p + 43 + i] = (byte) name.charAt(i);
		return b;
	}

	/**
	 * A fat application runs in the browser the code it runs on the desktop: its PowerPC code unless its Processor setting says
	 * 68K (manifest "cpu", "fat"), and the player takes the manifest's choice. One that needs OpenGL has its 68K code where the
	 * player has no 3D build.
	 */
	static void fat(File work, File player, File sites) throws Exception {
		File app = fatApp(PpcHelloApp.build(new File(work, "FatApp"))), three = fatApp(pefApp(new File(work, "FatGL"), PpcCarbonHarness.pef("OpenGLLibrary")));
		if (!ClassicAppWebExport.isFat(app) || ClassicAppWebExport.refusal(app, player) != null) throw new AssertionError("no fat application: " + ClassicAppWebExport.refusal(app, player));
		for (Boolean setting : new Boolean[] {null, true, false}) {
			File portable = portable(new File(work, "Fat " + setting + ".hzportable"), "Fat " + setting, "FatApp", app);
			if (setting != null) { PortableProgram p = PortableProgram.read(portable); AppSettings s = new AppSettings(); s.powerPC = setting; p.putSettings(s); p.write(); }
			File site = PortableMaker.exportWeb(portable, player, sites, null);
			String m = new String(Files.readAllBytes(new File(site, "manifest.json").toPath()), StandardCharsets.UTF_8), cpu = setting == null || setting ? "ppc" : "68k";
			if (!("\"" + cpu + "\"").equals(manifestField(m, "cpu")) || !"true".equals(manifestField(m, "fat"))) throw new AssertionError("Processor " + setting + ": cpu " + manifestField(m, "cpu") + " fat " + manifestField(m, "fat"));
			String readme = new String(Files.readAllBytes(new File(site, "README.txt").toPath()), StandardCharsets.UTF_8);
			if (!readme.contains("the browser runs its " + (cpu.equals("ppc") ? "PowerPC" : "68K") + " code")) throw new AssertionError("Processor " + setting + ": the README says another code");
		}
		if (ClassicAppWebExport.refusal(three, player) != null || ClassicAppWebExport.runsPowerPc(three, null, player)) throw new AssertionError("a fat OpenGL application without the 3D player: not its 68K code");
		System.out.println("fat: PowerPC code, 68K when its setting says so or the 3D is missing ok");
	}
	/**
	 * A 3D library can be imported outside the main fragment: by a library in the same data fork (needed when the main fragment
	 * needs that library, else only used if there: Total Immersion Racing, Killing Time 1.3) or by a container in a resource,
	 * after a header of its own (AstroSquid, REALbasic). Then the page gets the 3D player; it is refused without one only when the
	 * program cannot start without the library.
	 */
	static void scattered(File work) throws Exception {
		byte[] main = PpcCarbonHarness.pef(), needing = PpcCarbonHarness.pef("Drawing"), gl = PpcCarbonHarness.pef("OpenGLLibrary");
		check3d("a drawing library that is needed", container(new File(work, "Needed"), needing, gl, null), true, true);
		check3d("one that is loaded later", container(new File(work, "Later"), main, gl, null), true, false);
		byte[] resource = new byte[64 + gl.length]; System.arraycopy(gl, 0, resource, 64, gl.length);
		check3d("one in a resource", container(new File(work, "Resource"), main, null, resource), true, false);
		check3d("other libraries", container(new File(work, "Plain"), needing, main, new byte[300]), false, false);
		System.out.println("3D libraries outside the main fragment ok");
	}
	private static void check3d(String what, File app, boolean uses, boolean needs) throws Exception {
		String any = ClassicAppWebExport.imports3d(app, ResourceFile68k.open(app), false), strong = ClassicAppWebExport.imports3d(app, ResourceFile68k.open(app), true);
		if (!java.util.Objects.equals(any, uses ? "OpenGL" : null) || !java.util.Objects.equals(strong, needs ? "OpenGL" : null)) throw new AssertionError(what + ": uses " + any + ", needs " + strong);
	}
	/** An application whose data fork holds the main fragment and, if given, one named "Drawing"; a resource beside them, if given */
	private static File container(File f, byte[] main, byte[] library, byte[] resource) throws Exception {
		java.io.ByteArrayOutputStream fork = new java.io.ByteArrayOutputStream(); fork.write(main);
		byte[] cfrg = PpcCarbonHarness.cfrg();
		if (library != null) {
			fork.write(library);
			byte[] first = cfrg; int size = first.length - 32; // two entries: the second a copy of the first, an import library
			cfrg = java.util.Arrays.copyOf(first, 32 + 2 * size); cfrg[31] = 2; System.arraycopy(first, 32, cfrg, 32 + size, size);
			java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(cfrg); b.putInt(32 + 28, main.length);
			int p = 32 + size; b.put(p + 22, (byte) 0); b.putInt(p + 24, main.length); b.putInt(p + 28, library.length); b.put(p + 42, (byte) 7);
			for (int i = 0; i < 7; i++) b.put(p + 43 + i, (byte) "Drawing".charAt(i));
		}
		Files.write(f.toPath(), fork.toByteArray());
		ResourceFile68k rf = new ResourceFile68k(f);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cfrg"), 0, null, 0, cfrg));
		if (resource != null) rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 5, null, 0, resource));
		rf.write();
		return f;
	}
	/** A set of 68K code beside the fragment: CODE 0 and a segment larger than the stubs' (MacApp68k.isPowerPcOnly) */
	static File fatApp(File file) throws Exception {
		ResourceFile68k rf = ResourceFile68k.open(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 0, null, 0, App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 1, "Main", 0, new byte[16 * 1024]));
		rf.write();
		return file;
	}

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts, for the run of app.zip)");
		if (!Boolean.getBoolean("hz.appledouble")) throw new AssertionError("run with -Dhz.appledouble=true (forks as ._name, as in the browser)");
		Thread watchdog = new Thread(() -> { try { Thread.sleep(120_000); System.err.println("ClassicAppWebExportTest: timed out"); System.exit(2); } catch (InterruptedException e) {} });
		watchdog.setDaemon(true); watchdog.start();
		File work = Files.createTempDirectory("hzwebexport").toFile();
		File player = player(new File(work, "WebPlayer"));
		if (!ClassicAppWebExport.hasPlayer(player)) throw new AssertionError("the stand-in player is not taken");
		File built = ClassicPlayerFilesTest.build(new File(work, "SaveApp"));
		File portable = portable(new File(work, "Saver.hzportable"), "Saver", "Apps/Saver/SaveApp", built);
		File sites = new File(work, "sites"); sites.mkdirs();

		// 1: the folder
		File site = PortableMaker.exportWeb(portable, player, sites, null);
		if (!site.getName().equals("Saver (Web)")) throw new AssertionError("folder name " + site.getName());
		String index = new String(Files.readAllBytes(new File(site, "index.html").toPath()), StandardCharsets.UTF_8);
		if (!index.startsWith(PAGE_MARK)) throw new AssertionError("index.html is not the player's classic.html");
		for (String n : ClassicAppWebExport.PLAYER_FILES) if (!new File(site, n).isFile()) throw new AssertionError("missing " + n);
		if (!new File(site, "README.txt").isFile()) throw new AssertionError("no README.txt");
		String m = new String(Files.readAllBytes(new File(site, "manifest.json").toPath()), StandardCharsets.UTF_8);
		System.out.println(m);
		if (!"\"/HyperZebra HD/Apps/Saver/SaveApp\"".equals(manifestField(m, "app"))) throw new AssertionError("app " + manifestField(m, "app"));
		if (!"\"/HyperZebra HD\"".equals(manifestField(m, "boot"))) throw new AssertionError("boot " + manifestField(m, "boot"));
		if (!manifestField(m, "screen").replace(" ", "").equals("{\"width\":800,\"height\":600}")) throw new AssertionError("screen " + manifestField(m, "screen"));
		// the speed: none at the default pace; the launcher's fixed rate, or 0 with real speed off (unpaced)
		if (manifestField(m, "mips") != null) throw new AssertionError("a default program has a speed: " + manifestField(m, "mips"));
		AppSettings speed = new AppSettings();
		if (ClassicAppWebExport.speed(speed.mips, speed.realSpeed) != null) throw new AssertionError("no setting: " + ClassicAppWebExport.speed(speed.mips, speed.realSpeed));
		speed.realSpeed = false;
		if (!Double.valueOf(0).equals(ClassicAppWebExport.speed(speed.mips, speed.realSpeed))) throw new AssertionError("real speed off: " + ClassicAppWebExport.speed(speed.mips, speed.realSpeed));
		speed.mips = 2.0;
		if (!Double.valueOf(2).equals(ClassicAppWebExport.speed(speed.mips, speed.realSpeed))) throw new AssertionError("a fixed rate: " + ClassicAppWebExport.speed(speed.mips, speed.realSpeed));
		// the launcher's settings a page follows: the colours below the full depth, the System version told, its language, the fonts
		for (String none : new String[] {"depth", "system", "language", "fonts"}) if (manifestField(m, none) != null) throw new AssertionError("a default program has " + none + ": " + manifestField(m, none));
		AppSettings told = new AppSettings();
		told.depth = 8; told.systemVersion = 0x0755; told.language = "Japanese"; told.fontSubstitutions.add("Osaka\tGeneva");
		ClassicAppWebExport.Program own = new ClassicAppWebExport.Program("Told", null, null, null, null, null).settings(told);
		if (!Integer.valueOf(8).equals(own.depth) || !Integer.valueOf(0x0755).equals(own.systemVersion) || !"Japanese".equals(own.language) || !own.fonts.equals(java.util.List.of("Osaka\tGeneva")))
			throw new AssertionError("settings: " + own.depth + " " + own.systemVersion + " " + own.language + " " + own.fonts);
		told.depth = 32;
		if (new ClassicAppWebExport.Program("Told", null, null, null, null, null).settings(told).depth != null) throw new AssertionError("the full depth is written: a program that needs 256 colours would not get them");
		// what the user left to the VM settings is not a choice for this program (its colours lowered, a compact Macintosh's screen)
		AppSettings left = PortableMaker.settingsFor(new File(work, "none"));
		if (left.depth != null || left.screenSize != null) throw new AssertionError("the VM settings as the program's own: " + left.depth + " " + left.screenSize);
		for (int depth : new int[] {16, 8}) {
			PortableProgram vm = PortableProgram.read(portable);
			AppSettings unset = vm.settings(); unset.screenSize = null; vm.putSettings(unset); vm.putVmSettings(depth, "512x384"); vm.write();
			File there = PortableMaker.exportWeb(portable, player, new File(work, "vm" + depth), null);
			String text = Files.readString(new File(there, "manifest.json").toPath(), StandardCharsets.UTF_8), screen = manifestField(text, "screen");
			if (!screen.contains("512") || !screen.contains("384")) throw new AssertionError("the VM's screen: " + screen);
			if (!java.util.Objects.equals(manifestField(text, "depth"), depth == 8 ? "8" : null)) throw new AssertionError("the VM's " + depth + " bits: " + manifestField(text, "depth"));
		}
		String id = manifestField(m, "id");
		java.util.List<String> problems = ClassicAppWebExport.check(site);
		if (!problems.isEmpty()) throw new AssertionError("check: " + problems);
		java.util.Set<String> names = new java.util.TreeSet<>();
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(new File(site, "app.zip"), StandardCharsets.UTF_8)) {
			for (java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries(); en.hasMoreElements(); ) names.add(en.nextElement().getName());
		}
		System.out.println("app.zip: " + names);
		for (String n : new String[] {"HyperZebra HD/Apps/Saver/SaveApp", "HyperZebra HD/Apps/Saver/._SaveApp", "HyperZebra HD/Apps/Saver/テスト書類", "HyperZebra HD/System Folder/Preferences/"})
			if (!names.contains(n)) throw new AssertionError("app.zip lacks " + n);
		for (File f : sites.listFiles()) if (f.getName().endsWith(".part")) throw new AssertionError("left behind: " + f);

		// 2: again, the same id
		File site2 = PortableMaker.exportWeb(portable, player, sites, null);
		if (!site2.getName().equals("Saver (Web) 2")) throw new AssertionError("second folder " + site2.getName());
		String m2 = new String(Files.readAllBytes(new File(site2, "manifest.json").toPath()), StandardCharsets.UTF_8);
		if (!id.equals(manifestField(m2, "id"))) throw new AssertionError("the id changed: " + id + " / " + manifestField(m2, "id"));

		fat(work, player, sites);
		scattered(work);

		// 3: PowerPC: a classic PowerPC-only application and a Carbon one are exported (manifest cpu "ppc"), one needing OpenGL is refused
		File ppc = PpcHelloApp.build(new File(work, "HelloPPC"));
		if (ClassicAppWebExport.refusal(ppc) != null) throw new AssertionError("a classic PowerPC application was refused: " + ClassicAppWebExport.refusal(ppc));
		File ppcSite = PortableMaker.exportWeb(portable(new File(work, "HelloPPC.hzportable"), "HelloPPC", "HelloPPC", ppc), player, sites, null);
		String pm = new String(Files.readAllBytes(new File(ppcSite, "manifest.json").toPath()), StandardCharsets.UTF_8);
		if (!"\"ppc\"".equals(manifestField(pm, "cpu"))) throw new AssertionError("PowerPC manifest cpu " + manifestField(pm, "cpu"));
		File carbon = pefApp(new File(work, "CarbonApp"), PpcCarbonHarness.pef()); // (imports CarbonLib's HZSelfTest)
		if (ClassicAppWebExport.refusal(carbon) != null) throw new AssertionError("a Carbon application was refused: " + ClassicAppWebExport.refusal(carbon));
		File carbonSite = PortableMaker.exportWeb(portable(new File(work, "CarbonApp.hzportable"), "CarbonApp", "CarbonApp", carbon), player, sites, null);
		String cm = new String(Files.readAllBytes(new File(carbonSite, "manifest.json").toPath()), StandardCharsets.UTF_8);
		if (!"\"ppc\"".equals(manifestField(cm, "cpu"))) throw new AssertionError("Carbon manifest cpu " + manifestField(cm, "cpu"));
		File gl = pefApp(new File(work, "GLApp"), PpcCarbonHarness.pef("OpenGLLibrary"));
		String why = ClassicAppWebExport.refusal(gl, player); // (the stand-in player has no 3D build)
		if (why == null || !why.contains("OpenGL")) throw new AssertionError("an OpenGL application was not refused: " + why);
		File glPortable = portable(new File(work, "GLApp.hzportable"), "GLApp", "GLApp", gl);
		int before = sites.listFiles().length;
		try { PortableMaker.exportWeb(glPortable, player, sites, null); throw new AssertionError("exported an OpenGL application"); }
		catch (java.io.IOException expected) { System.out.println("refused: " + expected.getMessage()); }
		if (sites.listFiles().length != before) throw new AssertionError("something was left behind after the refusal");
		// with the player's 3D build in the player folder the OpenGL application is exported with it (manifest "wasm", gpu3d.js,
		// no player-classic.wasm)
		for (String n : ClassicAppWebExport.PLAYER_3D_FILES) Files.write(new File(player, n).toPath(), ("stand-in " + n).getBytes(StandardCharsets.UTF_8));
		if (ClassicAppWebExport.refusal(gl, player) != null) throw new AssertionError("refused with the 3D player: " + ClassicAppWebExport.refusal(gl, player));
		if (!ClassicAppWebExport.uses3d(gl)) throw new AssertionError("the OpenGL application does not take the 3D player");
		if (ClassicAppWebExport.uses3d(ppc) || ClassicAppWebExport.uses3d(carbon)) throw new AssertionError("a program without 3D takes the 3D player");
		File glSite = PortableMaker.exportWeb(glPortable, player, sites, null);
		String gm = new String(Files.readAllBytes(new File(glSite, "manifest.json").toPath()), StandardCharsets.UTF_8);
		if (!("\"" + ClassicAppWebExport.CLASSIC_3D_WASM + "\"").equals(manifestField(gm, "wasm"))) throw new AssertionError("3D manifest wasm " + manifestField(gm, "wasm"));
		for (String n : ClassicAppWebExport.PLAYER_3D_FILES) if (!new File(glSite, n).isFile()) throw new AssertionError("3D site misses " + n);
		if (new File(glSite, ClassicAppWebExport.CLASSIC_WASM).exists()) throw new AssertionError("the 3D site also carries player-classic.wasm");
		// a headset's depth (VR-SPEC-ja.md §10): the default in the manifest, "false" when it was turned off
		String stereo = manifestField(gm, "stereo");
		if (stereo == null || !stereo.contains("\"strength\": 0.0200") || !stereo.contains("\"convergence\": 0.750")) throw new AssertionError("3D manifest stereo " + stereo);
		if (manifestField(cm, "stereo") != null) throw new AssertionError("a site without 3D has stereo: " + manifestField(cm, "stereo"));
		File flatSite = PortableMaker.exportWeb(glPortable, player, sites, null, ClassicAppWebExport.Stereo.OFF);
		String fm = new String(Files.readAllBytes(new File(flatSite, "manifest.json").toPath()), StandardCharsets.UTF_8);
		if (!"false".equals(manifestField(fm, "stereo"))) throw new AssertionError("stereo turned off: " + manifestField(fm, "stereo"));
		if (!ClassicAppWebExport.check(glSite).isEmpty()) throw new AssertionError("3D site check: " + ClassicAppWebExport.check(glSite));
		if (manifestField(cm, "wasm") != null) throw new AssertionError("a Carbon site names a wasm: " + manifestField(cm, "wasm"));
		System.out.println("3D site: " + glSite.getName());
		for (String n : ClassicAppWebExport.PLAYER_3D_FILES) new File(player, n).delete();

		// 4: app.zip run as the page runs it: its files under a root (the browser's "/"), the startup disk the application's disk
		File root = new File(work, "browser");
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(new File(site, "app.zip"), StandardCharsets.UTF_8)) {
			for (java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
				java.util.zip.ZipEntry e = en.nextElement();
				File into = new File(root, e.getName());
				if (e.isDirectory()) { into.mkdirs(); continue; }
				into.getParentFile().mkdirs();
				try (java.io.InputStream in = z.getInputStream(e)) { Files.copy(in, into.toPath()); }
			}
		}
		File hd = new File(root, "HyperZebra HD");
		System.setProperty("hz.classic.boot", hd.getAbsolutePath());
		java.util.Map<String, Integer> keptPaths = new java.util.TreeMap<>();
		PlayerSim sim = new PlayerSim() {
			@Override public void keepFile(String path, byte[] bytes) { keptPaths.merge(path.substring(hd.getAbsolutePath().length()), 1, Integer::sum); }
		};
		ClassicPlayer p = ClassicPlayer.setUp(sim, "en", 800, 600);
		p.keepFiles(java.util.List.of(hd), -1); // (WebClassicMain: the startup disk inside a volume is not looked at twice)
		final boolean[] shown = {false};
		sim.onPresent = s -> {
			if (!shown[0] && ClassicPlayerTest.darkIn(s.image, 60, 60, 360, 260) > 20) {
				shown[0] = true;
				s.at(800_000_000L, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 81, 'q', 0});
				s.at(850_000_000L, new int[] {PlayerHost.KEY_UP, 0, 0, 0, 81, 'q', 0});
			}
		};
		MacApp68k run = p.run(new File(hd, "Apps/Saver/SaveApp"));
		ClassicPlayer.current = null;
		if (!shown[0]) throw new AssertionError("the exported application showed no window: " + run.exitMessage);
		if (!run.finished || run.exitMessage != null) throw new AssertionError("it did not quit: " + run.exitMessage);
		System.out.println("kept from the run: " + keptPaths);
		if (!keptPaths.containsKey("/Apps/Saver/._Counter")) throw new AssertionError("the Counter was not kept: " + keptPaths);
		if (!new File(hd, "System Folder").isDirectory()) throw new AssertionError("the startup disk's System Folder is not on the application's disk");
		System.out.println("ClassicAppWebExportTest passed: " + site);
		System.exit(0);
	}
}
