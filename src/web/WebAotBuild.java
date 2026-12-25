import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Export for Web: the player built again for the stack, with its scripts compiled ahead of time. TalkJitAot compiles every
 * block of the exported stacks' scripts with TalkJit's compiler into classes; TeaVM (in the player folder's compiler
 * subfolder, with the classes the prebuilt player was built from) builds them with the core into the page's player.wasm or
 * player-68k.wasm. So the code runs in the same Wasm module as the interpreter it falls back to, without crossing into
 * JavaScript, and is the code of the JIT the desktop runs: what it does not take is the interpreter's, statement by statement.
 * <p>Without the compiler folder, or when anything fails, the export keeps the prebuilt player: the same results, interpreted.
 */
final class WebAotBuild {
	private WebAotBuild() {}

	/** In the player folder (build/wasm-core/web-player/compiler, Support Files/WebPlayer/compiler): tools/wasm-core/build.sh makes it */
	static final String FOLDER = "compiler";
	private static final String TEAVM = "teavm.jar", TOOL = "tool.jar", WEB = "web.jar", CORE = "core.jar", CORE_68K = "core68k.jar",
		CLASSLIB = "classlib.jar", SERVICES = "services";

	/** The compiler can build that player (player-68k.wasm when with68k) */
	static boolean available(File player, boolean with68k) { return folder(player, with68k) != null; }

	/** The compiler for this player: in the player folder (a release made with it, the project's build), else the one downloaded
	 *  for it into the state folder (WebCompiler/<the first 12 of its SHA-256>/compiler); null if none */
	static File folder(File player, boolean with68k) {
		File here = new File(player, FOLDER);
		if (complete(here, with68k)) return here;
		Download d = download(player);
		if (d == null) return null;
		File got = new File(d.place(), FOLDER);
		return complete(got, with68k) ? got : null;
	}

	private static boolean complete(File c, boolean with68k) {
		for (String n : new String[]{TEAVM, TOOL, WEB, with68k ? CORE_68K : CORE, CLASSLIB}) if (!new File(c, n).isFile()) return false;
		return new File(c, SERVICES).isDirectory();
	}

	// ---- the compiler as a download (a release without it: jpackage.sh/release-jar.sh without --with-web-compiler)

	/** Beside the player (tools/wasm-core/build.sh writes it): url, sha256 and size of the ZIP of this player's compiler folder */
	static final String PROPERTIES = "compiler.properties";

	/** Where this player's compiler comes from; place() is where it goes */
	record Download(String url, String sha256, long size) {
		File place() { return new File(new File(AppPaths.stateDirectory(), "WebCompiler"), sha256.substring(0, 12)); }
		/** "37 MB" */
		String sizeText() { return Math.max(1, Math.round(size / 1048576.0)) + " MB"; }
	}

	/** The download of this player's compiler, or null (no compiler.properties: an old or a hand-made player folder).
	 *  -Dhz.webcompiler.url replaces where it comes from (the SHA-256 stays the player's). */
	static Download download(File player) {
		File f = new File(player, PROPERTIES);
		if (!f.isFile()) return null;
		java.util.Properties p = new java.util.Properties();
		try (java.io.Reader r = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) { p.load(r); }
		catch (IOException e) { return null; }
		String url = System.getProperty("hz.webcompiler.url", p.getProperty("url", "")).trim(), sha = p.getProperty("sha256", "").trim().toLowerCase(java.util.Locale.ROOT);
		long size;
		try { size = Long.parseLong(p.getProperty("size", "0").trim()); } catch (NumberFormatException e) { size = 0; }
		if (url.isEmpty() || !sha.matches("[0-9a-f]{64}")) return null;
		return new Download(url, sha, size);
	}

	/**
	 * Downloads this player's compiler, checks it is exactly the one built with the player (its SHA-256), and unpacks it into
	 * the state folder; older downloads for other players are removed. Another thread: Downloads.Progress reports.
	 * @return null when it is there, else what went wrong
	 */
	static String install(File player, Downloads.Progress progress) {
		Download d = download(player);
		if (d == null) return International.t("This copy of HyperZebra does not say where its script compiler is.");
		File zip = null;
		try {
			zip = TempFiles.createFile("webcompiler", ".zip");
			Downloads.download(d.url(), zip, International.t("Downloading the script compiler ({0})…", d.sizeText()), progress);
			if (progress.cancelled()) return International.t("Cancelled.");
			if (!d.sha256().equals(Downloads.sha256(zip)))
				return International.t("The downloaded script compiler is not the one of this HyperZebra (its checksum differs).");
			progress.report(International.t("Unpacking the script compiler…"), -1);
			File place = d.place(), part = new File(place.getParentFile(), place.getName() + ".part");
			WebExport.deleteTree(part.toPath());
			Files.createDirectories(part.toPath());
			try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.FileInputStream(zip))) {
				String root = part.getCanonicalPath() + File.separator;
				for (java.util.zip.ZipEntry e; (e = in.getNextEntry()) != null; ) {
					String name = e.getName();
					if (!name.startsWith(FOLDER + "/") || name.contains("/._")) continue;
					File out = new File(part, name);
					if (!out.getCanonicalPath().startsWith(root)) throw new IOException("bad entry " + name);
					if (e.isDirectory()) { out.mkdirs(); continue; }
					out.getParentFile().mkdirs();
					Files.copy(in, out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				}
			}
			if (!complete(new File(part, FOLDER), false)) { WebExport.deleteTree(part.toPath()); return International.t("The download has no script compiler."); }
			WebExport.deleteTree(place.toPath());
			Files.move(part.toPath(), place.toPath());
			// one compiler is enough: the ones of other HyperZebra versions go
			File[] others = place.getParentFile().listFiles();
			if (others != null) for (File o : others) if (!o.getName().equals(place.getName())) WebExport.deleteTree(o.toPath());
			return null;
		} catch (IOException e) {
			return International.t("Downloading failed: {0}", e.getMessage() == null ? e.toString() : e.getMessage());
		} finally {
			if (zip != null) zip.delete();
		}
	}

	/** The scripts of a stack's _stack.xml as the player reads them (each script element's text, OObject.setScript's text) */
	static List<String> scripts(String xml) throws IOException {
		List<String> out = new ArrayList<>();
		try {
			XmlIn r = XmlText.decodingReader(Platform.get().xmlIn(new StringReader(xml)));
			while (r.hasNext()) {
				if (r.next() == XmlIn.START_ELEMENT && r.getLocalName().equals("script")) out.add(r.getElementText());
			}
		} catch (XmlException e) {
			throw new IOException(e.getMessage());
		}
		return out;
	}

	/** What a build did */
	static final class Outcome {
		/** null: built; else why the prebuilt player is kept */
		String failure;
		String summary = "";
		long millis;
		/** the player came from the cache (the same compiled scripts built by the same compiler before) */
		boolean cached;
	}

	/** Where a build is (another thread): the stage's words and how far the whole build is, 0..1 */
	interface Progress { void report(String stage, double done); }

	/** Every build's player, by what it was built from (cacheKey); the least recently used go past CACHE_MAX */
	static File cacheFolder() { return new File(AppPaths.stateDirectory(), "WebCompilerCache"); }
	private static final int CACHE_MAX = 12;
	/** changes when what the key covers changes */
	private static final String CACHE_FORMAT = "hzaot-cache-1";

	// how far the whole build is at each stage's end (HyperTalk Probe into player.wasm: classes 0.3 s, analysis 2.5 s,
	// compiling 10 s, writing the module 4 s with no word from TeaVM)
	private static final double AT_CLASSES = 0.03, AT_ANALYSIS = 0.16, AT_COMPILING = 0.76;

	static Outcome build(File player, Collection<String> scripts, boolean with68k, File wasm) { return build(player, scripts, with68k, wasm, null, null); }
	static Outcome build(File player, Collection<String> scripts, boolean with68k, File wasm, Progress progress) { return build(player, scripts, with68k, wasm, progress, null); }

	/**
	 * Builds the player into {@code wasm} (overwriting the prebuilt copy there) with the scripts compiled. Runs TeaVM in this
	 * process (15-30 s, under 1 GB of heap), unless the same compiled classes were built by the same compiler before: then the
	 * player of that build (cacheFolder) is copied at once. Leaves {@code wasm} as it was when it fails.
	 * <p>builtIns: the built-in official extensions the player has (their installers in a WebExtensionSet of the stack's own,
	 * so TeaVM leaves the others' code out); null keeps the prebuilt player's (all of them).
	 */
	static Outcome build(File player, Collection<String> scripts, boolean with68k, File wasm, Progress progress, Collection<Extensions.Info> builtIns) {
		Progress p = progress != null ? progress : (stage, done) -> {};
		Outcome o = new Outcome();
		long t0 = System.currentTimeMillis();
		File work = null;
		try {
			work = TempFiles.createDirectory("webaot");
			File gen = new File(work, "classes");
			String making = International.t("Compiling the handlers…");
			p.report(making, 0);
			TalkJitAot.Output compiled = TalkJitAot.compile(new LinkedHashSet<>(scripts), gen, (seen, all) -> p.report(making, AT_CLASSES * seen / Math.max(1, all)));
			o.summary = compiled.toString();
			boolean fewerExtensions = builtIns != null && builtIns.size() < builtInCount();
			if (compiled.scripts == 0 && !fewerExtensions) { o.failure = "no handler to compile"; return o; }
			if (builtIns != null) {
				byte[] set = extensionSet(builtIns);
				compiled.classes.put(EXTENSION_SET, set);
				Files.write(new File(gen, EXTENSION_SET + ".class").toPath(), set);
			}
			teavm(player, compiled.classes, gen, with68k ? "Web68kMain" : "WebMain", with68k ? WebExport.PLAYER_68K : "player.wasm", with68k, wasm, p, o, work);
		} catch (Throwable e) {
			if (e instanceof InvocationTargetException ite && ite.getCause() != null) e = ite.getCause();
			o.failure = e.toString();
		} finally {
			o.millis = System.currentTimeMillis() - t0;
			if (work != null) WebExport.deleteTree(work.toPath());
		}
		return o;
	}

	/**
	 * Builds the classic player (player-classic.wasm: an application exported for the web, ClassicAppWebExport) into {@code wasm}
	 * with {@code classes} (the PowerPC code compiled ahead of time and the PpcAotCode that lists it), as build() does with
	 * compiled scripts: TeaVM in this process, or the player of the same classes built before. Leaves {@code wasm} as it was
	 * when it fails.
	 */
	static Outcome buildClassic(File player, java.util.Map<String, byte[]> classes, File wasm, Progress progress) { return buildClassic(player, classes, wasm, false, progress); }
	/** with3d: the player's 3D build (WebClassic3dMain, player-classic-3d.wasm: QuickDraw 3D, RAVE, OpenGL) */
	static Outcome buildClassic(File player, java.util.Map<String, byte[]> classes, File wasm, boolean with3d, Progress progress) {
		Progress p = progress != null ? progress : (stage, done) -> {};
		Outcome o = new Outcome();
		long t0 = System.currentTimeMillis();
		File work = null;
		try {
			work = TempFiles.createDirectory("webaot");
			File gen = new File(work, "classes");
			for (java.util.Map.Entry<String, byte[]> e : classes.entrySet()) {
				File f = new File(gen, e.getKey() + ".class");
				f.getParentFile().mkdirs();
				Files.write(f.toPath(), e.getValue());
			}
			teavm(player, classes, gen, with3d ? "WebClassic3dMain" : "WebClassicMain", with3d ? ClassicAppWebExport.CLASSIC_3D_WASM : ClassicAppWebExport.CLASSIC_WASM, true, wasm, p, o, work);
		} catch (Throwable e) {
			if (e instanceof InvocationTargetException ite && ite.getCause() != null) e = ite.getCause();
			o.failure = e.toString();
		} finally {
			o.millis = System.currentTimeMillis() - t0;
			if (work != null) WebExport.deleteTree(work.toPath());
		}
		return o;
	}

	/** The player built for the page as the page downloads it: gzip-compressed, about a third (worker.js unpacks it with the
	 *  browser's DecompressionStream, as it does the prebuilt players, which come Brotli-compressed): a server that compresses
	 *  nothing sends that much less. The cache keeps it as TeaVM made it. */
	static void writeForPage(File built, File wasm) throws IOException { writeForPage(Files.readAllBytes(built.toPath()), wasm); }
	static void writeForPage(byte[] module, File wasm) throws IOException {
		try (java.io.OutputStream out = ParallelDeflater.gzip(new java.io.FileOutputStream(wasm))) { out.write(module); }
	}

	/** TeaVM over the classes in {@code gen} (the player's own before the compiler's) with the main class {@code entry}: the
	 *  module {@code name} into {@code wasm}; o.failure says why not */
	private static void teavm(File player, java.util.Map<String, byte[]> classes, File gen, String entry, String name, boolean with68k, File wasm,
			Progress p, Outcome o, File work) throws Exception {
			ByteArrayOutputStream log = new ByteArrayOutputStream();
			File out = new File(work, "out");
			File c = folder(player, with68k);
			if (c == null) { o.failure = "no script compiler"; return; }
			boolean names = Boolean.getBoolean("hz.aot.names");
			// the same classes, the same compiler: the same player (TeaVM's output depends on nothing else)
			File cached = new File(cacheFolder(), cacheKey(classes, c, name, names) + ".wasm");
			if (cached.isFile()) {
				writeForPage(cached, wasm);
				cached.setLastModified(System.currentTimeMillis()); // (recently used)
				o.cached = true;
				p.report(entry.startsWith("WebClassic") ? International.t("The code is unchanged: using the player built before.") : International.t("The scripts are unchanged: using the player built before."), 1);
				return;
			}
			File teavm = new File(c, TEAVM);
			// TeaVM and the build tool on their own loader: nothing of the application's own classes (TeaVM reads the player's)
			try (URLClassLoader tools = new URLClassLoader(new URL[]{new File(c, TOOL).toURI().toURL(), teavm.toURI().toURL()}, ClassLoader.getPlatformClassLoader())) {
				// the core's slow String calls go to the class library's HzFast, as build.sh does with the core's classes
				tools.loadClass("WasmRewrite").getMethod("main", String[].class).invoke(null, (Object) new String[]{gen.getPath()});
				Class<?> coreBuild = tools.loadClass("CoreBuild");
				List<File> path = List.of(gen, new File(c, WEB), new File(c, with68k ? CORE_68K : CORE), new File(c, CLASSLIB), teavm);
				PrintStream logStream = new PrintStream(log, true, StandardCharsets.UTF_8);
				Object[] result = new Object[1];
				Throwable[] thrown = new Throwable[1];
				Object[] args = {entry, out, name, path, new File(c, SERVICES), "FULL", names, logStream, null};
				Method m;
				try {
					m = coreBuild.getMethod("build", String.class, File.class, String.class, List.class, File.class, String.class,
						boolean.class, PrintStream.class, java.util.function.ObjIntConsumer.class);
					args[8] = teavmProgress(p, AT_CLASSES);
				} catch (NoSuchMethodException old) { // a compiler from before progress reports
					m = coreBuild.getMethod("build", String.class, File.class, String.class, List.class, File.class, String.class,
						boolean.class, PrintStream.class);
					args = java.util.Arrays.copyOf(args, 8);
				}
				Method build = m;
				Object[] buildArgs = args;
				// TeaVM recurses deeply (build.sh runs it with -Xss16m)
				Thread t = new Thread(null, () -> {
					try { result[0] = build.invoke(null, buildArgs); }
					catch (Throwable e) { thrown[0] = e instanceof InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : e; }
				}, "web-aot-build", 256L << 20);
				t.start();
				t.join();
				if (thrown[0] != null) { o.failure = thrown[0].toString(); return; }
				File built = new File(out, name);
				if (!Boolean.TRUE.equals(result[0]) || !built.isFile()) { o.failure = lastLines(log.toString(StandardCharsets.UTF_8), 3); return; }
				writeForPage(built, wasm);
				putInCache(built, cached);
				p.report(writing(), 1);
			}
	}

	/** TeaVM's phases onto the whole build's progress: the analysis counts classes reached (about 1100 for player.wasm, a
	 *  few more for the 68K one: the bar slows as it nears the end), compiling counts to its count, then writing the module
	 *  says nothing for a fifth of the time: the bar creeps on (Export's window moves it with the clock, creep) */
	private static java.util.function.ObjIntConsumer<String> teavmProgress(Progress p, double from) {
		String building = International.t("Building the web player…"), writing = writing();
		return new java.util.function.ObjIntConsumer<>() {
			String phase = "";
			int count;
			@Override public void accept(String started, int n) {
				if (started != null) { phase = started; count = n; return; }
				if (phase.equals("DEPENDENCY_ANALYSIS")) {
					double f = n / (n + 400.0); // (n=1100: 0.73)
					p.report(building, from + (AT_ANALYSIS - from) * f);
				} else if (phase.equals("COMPILING")) {
					// by the clock: 0 to ~550 of 1000 in half a second, then on to ~955 in 9 s, then nothing while the module is written
					double x = count > 0 ? n / (double) count : 0, knee = 0.55, end = 0.955;
					double f = x <= knee ? 0.06 * x / knee : Math.min(1, 0.06 + 0.94 * (x - knee) / (end - knee));
					p.report(f >= 0.98 ? writing : building, AT_ANALYSIS + (AT_COMPILING - AT_ANALYSIS) * f);
				}
			}
		};
	}

	private static String writing() { return International.t("Writing the web player…"); }

	/** How far the bar moves on its own each tenth of a second (about 5 % a second while the module is written) */
	static double creepStep(double done) { return done >= AT_COMPILING - 0.005 ? 0.005 : 0.0015; }

	/** Where the bar may go on its own while TeaVM says nothing (it writes the module after compiling: up to almost the end) */
	static double creepLimit(double done) {
		if (done >= AT_COMPILING - 0.005) return 0.98;
		if (done >= AT_ANALYSIS) return Math.min(AT_COMPILING, done + 0.03);
		return Math.min(AT_ANALYSIS, done + 0.02);
	}

	/** The class the web player installs its built-in extensions with (tools/wasm-core/web-src/WebExtensionSet.java) */
	static final String EXTENSION_SET = "WebExtensionSet";
	private static int builtInCount() {
		int n = 0;
		for (Extensions.Info i : Extensions.ALL) if (i.builtIn()) n++;
		return n;
	}
	/** WebExtensionSet with install() calling Extensions.chooseBuiltIns() and the installers of these extensions only */
	static byte[] extensionSet(Collection<Extensions.Info> builtIns) {
		JitClassFile cf = new JitClassFile(EXTENSION_SET, "java/lang/Object");
		JitClassFile.Code c = cf.method(0x0009, "install", "()V");
		c.invokestatic("Extensions", "chooseBuiltIns", "()V");
		for (Extensions.Info i : Extensions.ALL) if (i.builtIn() && builtIns.contains(i)) c.invokestatic(i.installer(), "install", "()V");
		c.op(JitClassFile.RETURN);
		c.finish();
		return cf.toBytes();
	}

	/** What the player is built from: the compiled classes, the compiler's files, which player, with names or not */
	private static String cacheKey(java.util.Map<String, byte[]> classes, File compiler, String name, boolean names) throws IOException {
		java.security.MessageDigest d;
		try { d = java.security.MessageDigest.getInstance("SHA-256"); } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
		java.util.function.Consumer<String> text = s -> { byte[] b = s.getBytes(StandardCharsets.UTF_8); d.update(intBytes(b.length)); d.update(b); };
		text.accept(CACHE_FORMAT);
		text.accept(name);
		text.accept(names ? "names" : "");
		for (java.util.Map.Entry<String, byte[]> e : new java.util.TreeMap<>(classes).entrySet()) { text.accept(e.getKey()); d.update(intBytes(e.getValue().length)); d.update(e.getValue()); }
		// the compiler: each file's name, size and time (the folder is made whole, by build.sh or by unpacking a download)
		List<File> files = new ArrayList<>();
		listFiles(compiler, files);
		files.sort(java.util.Comparator.comparing(File::getPath));
		String root = compiler.getPath();
		for (File f : files) text.accept(f.getPath().substring(root.length()) + "|" + f.length() + "|" + f.lastModified());
		StringBuilder b = new StringBuilder();
		for (byte x : d.digest()) b.append(String.format("%02x", x & 0xff));
		return b.toString();
	}

	private static void listFiles(File dir, List<File> into) {
		File[] in = dir.listFiles();
		if (in == null) return;
		for (File f : in) {
			if (f.getName().startsWith(".")) continue; // (.DS_Store)
			if (f.isDirectory()) listFiles(f, into); else into.add(f);
		}
	}

	private static byte[] intBytes(int n) { return new byte[]{(byte) (n >>> 24), (byte) (n >>> 16), (byte) (n >>> 8), (byte) n}; }

	/** Keeps the built player for next time (whole or not at all), and only the CACHE_MAX used last */
	private static void putInCache(File built, File cached) {
		try {
			File folder = cached.getParentFile();
			Files.createDirectories(folder.toPath());
			File part = new File(folder, cached.getName() + ".part");
			Files.copy(built.toPath(), part.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			Files.move(part.toPath(), cached.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
			File[] all = folder.listFiles((dir, n) -> n.endsWith(".wasm"));
			if (all != null && all.length > CACHE_MAX) {
				java.util.Arrays.sort(all, java.util.Comparator.comparingLong(File::lastModified).reversed());
				for (int i = CACHE_MAX; i < all.length; i++) all[i].delete();
			}
		} catch (IOException e) {
			// (no cache this time: the export has its player)
		}
	}

	private static String lastLines(String text, int n) {
		String[] lines = text.trim().split("\n");
		StringBuilder b = new StringBuilder();
		for (int i = Math.max(0, lines.length - n); i < lines.length; i++) b.append(b.length() == 0 ? "" : " / ").append(lines[i].trim());
		return b.toString();
	}
}
