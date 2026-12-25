import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.JFileChooser;
import javax.swing.JOptionPane;

/**
 * "Export as Application…": a portable program ({@link PortableProgram}) made into an application that starts on its own -
 * a copy of a HyperZebra runtime with the portable program inside and a start-up option that runs it:
 * <ul>
 * <li>macOS: "Name.app" (HyperZebra's jpackage bundle renamed, the program's icon, signed ad hoc on a Mac),</li>
 * <li>Windows: a folder "Name" with "Name.exe" (the launcher reads app\Name.cfg),</li>
 * <li>Linux: a folder "Name" with bin/Name,</li>
 * <li>Java: a folder with HyperZebra.jar and start scripts for all three (needs Java 25 installed).</li>
 * </ul>
 * The runtime is this HyperZebra when it is a packaged application, or a HyperZebra release folder (or the .app, or the jar)
 * the user picks - a Mac can make the Windows application from the Windows release. The resource forks and Finder info go
 * into AppleDouble sidecars (a Mac bundle cannot be signed with forks in it; the first run turns them into native forks). The portable program goes into the runtime's app folder as "Portable": a run
 * from a place it cannot write to (a Mac bundle always) copies it to the user's folder first (PortableProgram.runFolder).
 */
final class PortableExport {
	private PortableExport(){}

	enum Kind { MAC, WINDOWS, LINUX, JAR }

	/** A HyperZebra runtime to export with: where it is and what kind. */
	static final class Runtime {
		final Kind kind; final File root;
		Runtime(Kind kind, File root){ this.kind = kind; this.root = root; }
		/** The folder the launcher calls $APPDIR (jar, resource/, the .cfg). */
		File appDir(){ return kind==Kind.MAC ? new File(root, "Contents/app") : kind==Kind.WINDOWS ? new File(root, "app") : kind==Kind.LINUX ? new File(root, "lib/app") : root; }
		String label(){
			switch(kind){
				case MAC: return "macOS ("+root.getName()+")";
				case WINDOWS: return "Windows";
				case LINUX: return "Linux";
				default: return text("Java (any OS with Java 25)");
			}
		}
	}

	/** The runtime this HyperZebra is: its jpackage application, or the jar it runs from with its resource folder. */
	static Runtime current(){
		String launcher = System.getProperty("jpackage.app-path");
		if(launcher!=null && !launcher.isEmpty()){
			File exe = new File(launcher).getAbsoluteFile();
			for(File d = exe.getParentFile(); d!=null; d = d.getParentFile()) if(d.getName().endsWith(".app")){ Runtime r = detect(d); if(r!=null) return r; }
			Runtime r = detect(exe.getParentFile()); if(r!=null) return r;
			if(exe.getParentFile()!=null){ r = detect(exe.getParentFile().getParentFile()); if(r!=null) return r; }
		}
		for(String entry: System.getProperty("java.class.path", "").split(java.util.regex.Pattern.quote(File.pathSeparator))){
			File jar = new File(entry).getAbsoluteFile();
			if(jar.getName().equals("HyperZebra.jar") && jar.isFile() && (new File(jar.getParentFile(), "resource").isDirectory() || new File("resource").isDirectory())) return new Runtime(Kind.JAR, jar);
		}
		return null;
	}

	/** What kind of HyperZebra runtime {@code f} is - a .app, an application folder, a release folder holding one, a jar - or null. */
	static Runtime detect(File f){
		if(f==null) return null;
		f = f.getAbsoluteFile();
		if(f.isFile() && f.getName().endsWith(".jar")) return new Runtime(Kind.JAR, f);
		if(!f.isDirectory()) return null;
		if(new File(f, "Contents/app/HyperZebra.cfg").isFile() && new File(f, "Contents/MacOS/HyperZebra").isFile()) return new Runtime(Kind.MAC, f);
		if(new File(f, "app/HyperZebra.cfg").isFile() && new File(f, "HyperZebra.exe").isFile()) return new Runtime(Kind.WINDOWS, f);
		if(new File(f, "lib/app/HyperZebra.cfg").isFile() && new File(f, "bin/HyperZebra").isFile()) return new Runtime(Kind.LINUX, f);
		File[] children = f.listFiles();
		if(children!=null) for(File c: children){
			if(c.getName().equals("HyperZebra.app") || c.getName().equals("HyperZebra")){ Runtime r = detect(c); if(r!=null) return r; }
		}
		if(new File(f, "HyperZebra.jar").isFile() && new File(f, "resource").isDirectory()) return new Runtime(Kind.JAR, new File(f, "HyperZebra.jar"));
		return null;
	}

	/** Exports {@code portable} with {@code runtime} into {@code parent}; returns the application (or its folder). */
	static File export(File portable, Runtime runtime, File parent, PortableMaker.Progress progress) throws IOException {
		PortableProgram p = PortableProgram.read(portable);
		if(!supportsPortable(runtime)) throw new IOException(text("This HyperZebra is too old to run portable programs. Use HyperZebra 3.0.4 or later."));
		String name = PortableProgram.safeName(p.name());
		boolean mac = runtime.kind==Kind.MAC;
		File out = PortableMaker.unique(parent, mac ? name+".app" : name);
		File part = new File(parent, "."+out.getName()+".part");
		PortableProgram.deleteTree(part);
		try{
			if(progress!=null) progress.update("HyperZebra");
			if(runtime.kind==Kind.JAR) copyJarRuntime(runtime.root, part);
			else copyRuntime(runtime.root, part);
			Runtime made = new Runtime(runtime.kind, part);
			File app = made.appDir();
			if(progress!=null) progress.update(p.name());
			PortableProgram.copyTree(p.folder, new File(app, "Portable"), true); // sidecars everywhere: codesign refuses forks and Finder info in a bundle
			AssetCredits.addTo(new File(app, "Portable")); // the assets' credits and licence documents (ENGINE-ASSETS-SPEC-ja.md §7.4)
			switch(runtime.kind){
				case MAC: finishMac(part, p, name); break;
				case WINDOWS: rename(made, name, new File(part, "HyperZebra.exe"), new File(part, name+".exe")); break;
				case LINUX: rename(made, name, new File(part, "bin/HyperZebra"), new File(part, "bin/"+name)); break;
				case JAR: writeScripts(part, name); break;
			}
			Files.move(part.toPath(), out.toPath());
		}catch(IOException | RuntimeException e){
			PortableProgram.deleteTree(part);
			throw e;
		}
		if(mac && macHost()) sign(out);
		return out;
	}

	/** Whether this Java has jlink and jpackage (a JDK, not a packaged HyperZebra's runtime). */
	static boolean canBuild(){ return java.util.spi.ToolProvider.findFirst("jpackage").isPresent() && java.util.spi.ToolProvider.findFirst("jlink").isPresent(); }

	/**
	 * Builds a native application for this computer from HyperZebra's jar with this JDK's jlink and jpackage, as jpackage.sh
	 * --slim does: "Name.app" on a Mac (the program's icon, signed ad hoc), a folder "Name" with Name.exe or bin/Name elsewhere.
	 * The portable program goes in as $APPDIR/Portable (sidecars), the option -Dhz.portable runs it. Takes a minute or so.
	 */
	static File build(File portable, File jar, File parent, PortableMaker.Progress progress) throws IOException {
		PortableProgram p = PortableProgram.read(portable);
		String name = PortableProgram.safeName(p.name());
		boolean mac = macHost();
		File out = PortableMaker.unique(parent, mac ? name+".app" : name);
		File work = Files.createTempDirectory("hz-portable-app").toFile();
		try{
			File input = new File(work, "input"), runtime = new File(work, "runtime"), dest = new File(work, "dest");
			if(progress!=null) progress.update("HyperZebra");
			copyJarRuntime(jar, input);
			if(progress!=null) progress.update(p.name());
			PortableProgram.copyTree(p.folder, new File(input, "Portable"), true);
			AssetCredits.addTo(new File(input, "Portable"));
			if(progress!=null) progress.update("Java (jlink)");
			// as jpackage.sh: the modules by name, no --bind-services (it pulls in javac, jshell, jlink, jpackage and more: about
			// 30 MB of the application), the dates and sorting of the UI's languages only
			String modules = "java.base,java.desktop,java.prefs,java.logging,java.management,java.naming,java.net.http,java.xml,jdk.charsets,jdk.localedata,jdk.management,jdk.naming.dns,jdk.httpserver";
			StringBuilder present = new StringBuilder();
			for(String m: modules.split(",")) if(ModuleLayer.boot().findModule(m).isPresent() || java.lang.module.ModuleFinder.ofSystem().find(m).isPresent()){ if(present.length()>0) present.append(','); present.append(m); }
			java.util.LinkedHashSet<String> locales = new java.util.LinkedHashSet<String>();
			locales.add("en");
			for(String tag: International.availableLanguages()) locales.add(Locale.forLanguageTag(tag).getLanguage());
			locales.remove("");
			List<String> link = new ArrayList<String>(java.util.Arrays.asList("--add-modules", present.toString()));
			if((","+present+",").contains(",jdk.localedata,")){ link.add("--include-locales"); link.add(String.join(",", locales)); }
			link.addAll(java.util.Arrays.asList("--strip-debug", "--no-header-files", "--no-man-pages", "--compress", "zip-6", "--output", runtime.getPath()));
			run("jlink", link.toArray(new String[0]));
			List<String> args = new ArrayList<String>(java.util.Arrays.asList("--type", "app-image", "--name", name, "--input", input.getPath(),
				"--main-jar", "HyperZebra.jar", "--main-class", "HyperZebra", "--dest", dest.getPath(), "--runtime-image", runtime.getPath(),
				"--app-version", HZ.longVersion, "--vendor", "HyperZebra",
				"--java-options", "--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED",
				"--java-options", "--enable-native-access=ALL-UNNAMED",
				"--java-options", "-Duser.dir=$APPDIR",
				"--java-options", "-Dhz.portable=$APPDIR"+File.separator+"Portable"));
			File icon = null;
			if(mac){
				args.add("--mac-package-identifier"); args.add("HyperZebra.portable."+identifier(name, p.id()));
				args.add("--mac-package-name"); args.add(p.name().length()>15 ? name.substring(0, Math.min(15, name.length())) : p.name());
				byte[] icns = icns(p.icon());
				if(icns!=null){ icon = new File(work, "icon.icns"); Files.write(icon.toPath(), icns); }
			}else if(!ResourceFile68k.WINDOWS && p.icon().isFile()) icon = p.icon();
			if(icon!=null){ args.add("--icon"); args.add(icon.getPath()); }
			if(progress!=null) progress.update(name+" (jpackage)");
			run("jpackage", args.toArray(new String[0]));
			File made = new File(dest, mac ? name+".app" : name);
			if(!made.exists()) throw new IOException("jpackage made nothing: "+made);
			if(mac) copyRuntime(made, out, false); else Files.move(made.toPath(), out.toPath());
		}finally{
			PortableProgram.deleteTree(work);
		}
		if(mac) sign(out);
		return out;
	}
	private static void run(String tool, String... args) throws IOException {
		java.util.spi.ToolProvider t = java.util.spi.ToolProvider.findFirst(tool).orElseThrow(() -> new IOException(tool+" is not in this Java"));
		java.io.StringWriter text = new java.io.StringWriter();
		java.io.PrintWriter w = new java.io.PrintWriter(text);
		int status = t.run(w, w, args);
		w.flush();
		if(status!=0) throw new IOException(tool+" failed ("+status+"): "+text.toString().trim());
	}

	/** Whether the runtime's HyperZebra.jar knows portable programs (has the PortableProgram class). */
	static boolean supportsPortable(Runtime r){
		File jar = r.kind==Kind.JAR ? r.root : new File(r.appDir(), "HyperZebra.jar");
		try(java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)){ return z.getEntry("PortableProgram.class")!=null; }
		catch(IOException e){ return false; }
	}

	/** Copies a runtime folder as it is: symbolic links as links, permissions kept (the launcher and the JVM must stay executable). */
	static void copyRuntime(File from, File to) throws IOException { copyRuntime(from, to, true); }
	/** {@code fresh}: leave out a portable program the runtime carries already and its old seal (a runtime to put another one in). */
	static void copyRuntime(File from, File to, final boolean fresh) throws IOException {
		final Path source = from.toPath(), target = to.toPath();
		Files.walkFileTree(source, new SimpleFileVisitor<Path>(){
			@Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
				String n = dir.getFileName()==null ? "" : dir.getFileName().toString();
				if(fresh && !dir.equals(source) && (n.equals("Portable") || n.equals("_CodeSignature"))) return FileVisitResult.SKIP_SUBTREE; // its own program, the old seal
				Files.createDirectories(target.resolve(source.relativize(dir).toString()));
				return FileVisitResult.CONTINUE;
			}
			@Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Path t = target.resolve(source.relativize(file).toString());
				if(Files.isSymbolicLink(file)) Files.createSymbolicLink(t, Files.readSymbolicLink(file));
				else Files.copy(file, t, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	/** The jar runtime: HyperZebra.jar, its helper programs and resource/ beside it. */
	private static void copyJarRuntime(File jar, File to) throws IOException {
		to.mkdirs();
		File dir = jar.getParentFile();
		Files.copy(jar.toPath(), new File(to, "HyperZebra.jar").toPath(), StandardCopyOption.COPY_ATTRIBUTES);
		File resource = new File(dir, "resource");
		if(!resource.isDirectory()) resource = new File("resource").getAbsoluteFile();
		copyRuntime(resource, new File(to, "resource"));
		for(String helper: new String[]{"hz-video", "hz-translate", "THIRD_PARTY.md"}){ File h = new File(dir, helper); if(h.isFile()) Files.copy(h.toPath(), new File(to, helper).toPath(), StandardCopyOption.COPY_ATTRIBUTES); }
	}

	/** Start scripts for the Java runtime: macOS (.command), Linux (.sh), Windows (.bat). */
	private static void writeScripts(File dir, String name) throws IOException {
		String opts = "--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED --enable-native-access=ALL-UNNAMED";
		String sh = "#!/usr/bin/env sh\nset -eu\ncd \"$(CDPATH= cd -- \"$(dirname -- \"$0\")\" && pwd)\"\n"
			+"if [ -n \"${JAVA_HOME:-}\" ]; then java_command=\"$JAVA_HOME/bin/java\"; else java_command=java; fi\n"
			+"exec \"$java_command\" "+opts+" -Dhz.appledouble=true -jar HyperZebra.jar --portable Portable \"$@\"\n";
		String bat = "@echo off\r\ncd /d \"%~dp0\"\r\nif defined JAVA_HOME (\r\n    start \"\" \"%JAVA_HOME%\\bin\\javaw.exe\" "+opts+" -jar HyperZebra.jar --portable Portable %*\r\n) else (\r\n    start \"\" javaw "+opts+" -jar HyperZebra.jar --portable Portable %*\r\n)\r\n";
		File command = new File(dir, name+".command"), shell = new File(dir, name+".sh");
		Files.write(command.toPath(), sh.getBytes(StandardCharsets.UTF_8));
		Files.write(shell.toPath(), sh.getBytes(StandardCharsets.UTF_8));
		Files.write(new File(dir, name+".bat").toPath(), bat.getBytes(StandardCharsets.UTF_8));
		command.setExecutable(true, false); shell.setExecutable(true, false);
	}

	/** Windows and Linux: the launcher reads the .cfg named after itself, so both get the program's name; the option runs it. */
	private static void rename(Runtime r, String name, File exe, File renamed) throws IOException {
		File cfg = new File(r.appDir(), "HyperZebra.cfg"), newCfg = new File(r.appDir(), name+".cfg");
		addOption(cfg);
		if(!name.equals("HyperZebra")){
			Files.move(exe.toPath(), renamed.toPath());
			Files.move(cfg.toPath(), newCfg.toPath());
		}
		renamed.setExecutable(true, false);
	}

	/** The start-up option that runs the portable program in $APPDIR/Portable, in the cfg's [JavaOptions]. */
	private static void addOption(File cfg) throws IOException {
		String s = new String(Files.readAllBytes(cfg.toPath()), StandardCharsets.UTF_8);
		String nl = s.contains("\r\n") ? "\r\n" : "\n";
		String line = "java-options=-Dhz.portable=$APPDIR"+(cfg.getPath().contains("\\") || s.contains("\r\n") ? "\\" : "/")+"Portable";
		// the jar's path is how a Windows launcher writes $APPDIR too: follow its separator
		int cp = s.indexOf("app.classpath=$APPDIR");
		if(cp>=0 && s.length()>cp+21) line = "java-options=-Dhz.portable=$APPDIR"+s.charAt(cp+21)+"Portable";
		if(s.contains("[JavaOptions]")) s = s.replace("[JavaOptions]"+nl, "[JavaOptions]"+nl+line+nl);
		else s = s+nl+"[JavaOptions]"+nl+line+nl;
		Files.write(cfg.toPath(), s.getBytes(StandardCharsets.UTF_8));
	}

	/** macOS: the start-up option, the bundle's name, identifier and icon; documents of HyperZebra's are no longer claimed. */
	private static void finishMac(File app, PortableProgram p, String name) throws IOException {
		addOption(new File(app, "Contents/app/HyperZebra.cfg"));
		File plist = new File(app, "Contents/Info.plist");
		String s = new String(Files.readAllBytes(plist.toPath()), StandardCharsets.UTF_8);
		s = setKey(s, "CFBundleName", xml(p.name().length()>15 ? name : p.name()));
		s = setKey(s, "CFBundleIdentifier", "HyperZebra.portable."+identifier(name, p.id()));
		s = s.replaceAll("(?s)<key>CFBundleDocumentTypes</key>\\s*<array>.*?</array>(?=\\s*<key>UTExportedTypeDeclarations)", "");
		s = s.replaceAll("(?s)<key>UTExportedTypeDeclarations</key>\\s*<array>.*?</dict>\\s*</array>", "");
		if(!s.contains("<key>CFBundleDisplayName</key>")) s = s.replace("<key>CFBundleName</key>", "<key>CFBundleDisplayName</key>\n  <string>"+xml(p.name())+"</string>\n  <key>CFBundleName</key>");
		Files.write(plist.toPath(), s.getBytes(StandardCharsets.UTF_8));
		byte[] icns = icns(p.icon());
		if(icns!=null) Files.write(new File(app, "Contents/Resources/HyperZebra.icns").toPath(), icns);
	}
	private static String setKey(String plist, String key, String value){
		return plist.replaceFirst("(<key>"+key+"</key>\\s*<string>)[^<]*(</string>)", "$1"+java.util.regex.Matcher.quoteReplacement(value)+"$2");
	}
	private static String xml(String s){ return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
	private static String identifier(String name, String id){
		String s = name.replaceAll("[^A-Za-z0-9]", "");
		if(s.isEmpty()) s = "program";
		String tail = id.replaceAll("[^A-Za-z0-9]", ""); if(tail.length()>8) tail = tail.substring(0, 8);
		return s+(tail.isEmpty() ? "" : "-"+tail);
	}

	/** An .icns of PNG pictures (128-1024 pixels) of the program's icon, enlarged pixel by pixel; null without an icon. */
	static byte[] icns(File png){
		try{
			if(png==null || !png.isFile()) return null;
			BufferedImage icon = javax.imageio.ImageIO.read(png);
			if(icon==null) return null;
			ByteArrayOutputStream body = new ByteArrayOutputStream();
			String[] types = {"ic07", "ic08", "ic09", "ic10"};
			int[] sizes = {128, 256, 512, 1024};
			for(int i=0; i<types.length; i++){
				BufferedImage big = new BufferedImage(sizes[i], sizes[i], BufferedImage.TYPE_INT_ARGB);
				Graphics2D g = big.createGraphics();
				g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
				int inset = sizes[i]/16; // the margin macOS icons keep
				g.drawImage(icon, inset, inset, sizes[i]-2*inset, sizes[i]-2*inset, null);
				g.dispose();
				ByteArrayOutputStream data = new ByteArrayOutputStream();
				javax.imageio.ImageIO.write(big, "png", data);
				body.write(types[i].getBytes(StandardCharsets.US_ASCII));
				writeInt(body, data.size()+8);
				data.writeTo(body);
			}
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			out.write("icns".getBytes(StandardCharsets.US_ASCII));
			writeInt(out, body.size()+8);
			body.writeTo(out);
			return out.toByteArray();
		}catch(IOException e){ return null; }
	}
	private static void writeInt(ByteArrayOutputStream out, int v){ out.write(v>>>24); out.write(v>>>16); out.write(v>>>8); out.write(v); }

	static boolean macHost(){ return System.getProperty("os.name", "").startsWith("Mac"); }

	/** Seals the changed bundle again, ad hoc (it runs on this Mac; to hand it out, sign it with a Developer ID). */
	private static void sign(File app){
		try{
			Process proc = new ProcessBuilder("/usr/bin/codesign", "--force", "--deep", "--sign", "-", app.getPath()).redirectErrorStream(true).start();
			String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if(proc.waitFor()!=0) System.err.println("Portable export: codesign failed: "+output);
		}catch(IOException | InterruptedException e){ System.err.println("Portable export: codesign: "+e); }
	}

	private static String text(String s){ return International.t(s); }

	// ------------------------------------------------------------------ what to export with (PortableMaker's dialog)

	/** One way to export: an application built here with jpackage, this packaged HyperZebra copied, the Java version, or a release the user picks. */
	static final class Target {
		final String label; final Runtime runtime; final boolean build, pick;
		/** A folder for a web site (ClassicAppWebExport): the browser's classic player instead of HyperZebra and Java */
		boolean web;
		Target(String label, Runtime runtime, boolean build, boolean pick){ this.label = label; this.runtime = runtime; this.build = build; this.pick = pick; }
		@Override public String toString(){ return label; }
		/** Roughly what the HyperZebra and Java it brings along add, for the summary (0 when not known). */
		long runtimeBytes(){ return web ? 11L<<20 : build ? 100L<<20 : runtime==null ? 0 : runtime.kind==Kind.JAR ? 20L<<20 : 150L<<20; }
		/** What the user does with what was made. */
		String note(){
			if(web) return text("Put the whole folder on a web server (HTTPS) and open it there; README.txt in it says how. \"Try in Browser\" runs it on this computer now.");
			if(build) return macHost() ? text("Double-click it to start. It is signed for this Mac only. To give it to others, sign and notarize it with your Developer ID.") : text("Copy the whole folder; start the program file inside it.");
			if(runtime!=null && runtime.kind==Kind.MAC) return macHost() ? text("It is signed for this Mac only. To give it to others, sign and notarize it with your Developer ID.") : text("Sign it on a Mac before it runs there (codesign).");
			if(runtime!=null && runtime.kind==Kind.JAR) return text("Start it with the script for your OS; Java 25 must be installed.");
			return text("Copy the whole folder; start the program file inside it.");
		}
	}

	/** The ways to export from this HyperZebra, the usual one first. */
	static List<Target> targets(){
		List<Target> r = new ArrayList<Target>();
		Runtime here = current();
		if(here!=null && here.kind==Kind.JAR && canBuild())
			r.add(new Target(text("This computer")+" — "+text(macHost() ? "a Mac application (.app)" : "an application with its own Java"), here, true, false));
		if(here!=null && here.kind!=Kind.JAR) r.add(new Target(text("This computer")+" — "+here.label(), here, false, false));
		if(here!=null && here.kind==Kind.JAR) r.add(new Target(text("Java (any OS with Java 25)"), here, false, false));
		r.add(new Target(text("Another HyperZebra (a release for Windows, Linux or macOS)…"), null, false, true));
		// a web page: the browser's classic player (68K), when this HyperZebra has it (Support Files/WebPlayer)
		if(ClassicAppWebExport.playerFolder()!=null){ Target w = new Target(text("Web — a folder for a web site (runs in the browser)"), null, false, false); w.web = true; r.add(w); }
		return r;
	}

	/** Asks for the release to export with (a Target that picks one); null when cancelled or nothing usable was chosen (the user was told). */
	static Runtime pickRuntime(Component owner){
		JFileChooser chooser = new JFileChooser(new File(System.getProperty("user.home"), "Downloads"));
		chooser.setDialogTitle(text("Choose the HyperZebra release folder (or HyperZebra.app, or HyperZebra.jar)"));
		chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
		if(chooser.showDialog(owner, text("Choose"))!=JFileChooser.APPROVE_OPTION) return null;
		Runtime r = detect(chooser.getSelectedFile());
		if(r==null) JOptionPane.showMessageDialog(owner, text("No HyperZebra application was found there. Choose an expanded release folder (HyperZebra-…-windows-x64, …-mac-arm64, …), HyperZebra.app or HyperZebra.jar."),
			text("Export as Application"), JOptionPane.WARNING_MESSAGE);
		return r;
	}

	/** Exports the portable folder the way {@code target} says (with {@code runtime} when the target picks one). */
	static File export(File portable, Target target, Runtime runtime, File parent, PortableMaker.Progress progress) throws IOException {
		Runtime r = runtime!=null ? runtime : target.runtime;
		return target.build ? build(portable, r.root, parent, progress) : export(portable, r, parent, progress);
	}

	static Kind kindOf(String os){ String o = os.toLowerCase(Locale.ROOT); return o.contains("win") ? Kind.WINDOWS : o.contains("mac") ? Kind.MAC : Kind.LINUX; }
}
