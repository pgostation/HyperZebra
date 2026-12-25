import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz export: the stack as the File menu's exports write it, without a window. hz mcp's export_stack runs it in a child
 * process on the stack as save_stack would write it (HzMcpExport), with --around and --self naming the original's place.
 * <pre>
 *   hz export web <stack> <folder> [--no-menubar] [--no-menu-button] [--no-pwa] [--no-later] [--compile] [--json]
 *   hz export apple <stack> <folder> [--name <app name>] [--bundle-id <id>] [--menubar] [--no-hand-pad] [--compile] [--json]
 *   hz export hypercard <stack> <file> [--encoding japanese|roman|…] [--json]
 *   --around <folder> --self <file>   where the stack's other stacks (go stack "X") and the files its scripts name are
 *                                     looked for (default: beside the stack)
 * </pre>
 * The stack itself is only read. A folder or file already at the place is not written over. With --json the last line of
 * standard output is the result as one JSON object; the lines before it are "progress …" while the scripts are compiled.
 */
final class HzExport {
	private HzExport() {}

	static final String USAGE = "hz export web|apple|hypercard <stack> <out> [options] (hz help lists them)";

	static int main(String[] args) {
		if (args.length < 3) return HzCli.usage(USAGE);
		String format = args[0];
		if (!List.of("web", "apple", "hypercard").contains(format)) {
			System.err.println("hz export: the format is web, apple or hypercard, not \"" + format + "\"");
			return HzCli.USAGE;
		}
		String stackPath = null, outPath = null, name = null, bundleId = null, encodingName = null, around = null, self = null;
		boolean json = false, menuBar = !format.equals("apple"), menuButton = true, pwa = true, later = true, compile = false, handPad = true;
		for (int i = 1; i < args.length; i++) {
			String a = args[i];
			switch (a) {
				case "--json": json = true; break;
				case "--no-menubar": menuBar = false; break;
				case "--menubar": menuBar = true; break;
				case "--no-menu-button": menuButton = false; break;
				case "--no-pwa": pwa = false; break;
				case "--no-later": later = false; break;
				case "--compile": compile = true; break;
				case "--no-hand-pad": handPad = false; break;
				case "--name": case "--bundle-id": case "--encoding": case "--around": case "--self":
					if (++i >= args.length) { System.err.println("hz export: " + a + " needs a value"); return HzCli.USAGE; }
					switch (a) {
						case "--name": name = args[i]; break;
						case "--bundle-id": bundleId = args[i]; break;
						case "--encoding": encodingName = args[i]; break;
						case "--around": around = args[i]; break;
						default: self = args[i];
					}
					break;
				default:
					if (a.startsWith("--")) { System.err.println("hz export: unknown option " + a); return HzCli.USAGE; }
					if (stackPath == null) stackPath = a;
					else if (outPath == null) outPath = a;
					else { System.err.println("hz export: one stack and one place to write it"); return HzCli.USAGE; }
			}
		}
		if (stackPath == null || outPath == null) return HzCli.usage(USAGE);
		File sf = new File(stackPath).getAbsoluteFile();
		if (!sf.exists()) { System.err.println("hz export: no such stack: " + stackPath); return HzCli.NO_STACK; }
		File target = new File(outPath).getAbsoluteFile();
		if (target.exists() || Files.isSymbolicLink(target.toPath())) {
			System.err.println("hz export: there is something at " + target.getPath() + " already: give a new name (nothing is written over)");
			return HzCli.USAGE;
		}
		if (target.getParentFile() == null || !target.getParentFile().isDirectory()) {
			System.err.println("hz export: no such folder: " + target.getParent());
			return HzCli.USAGE;
		}

		// (the session sends the interpreter's own prints aside: the result goes to the real standard output)
		PrintStream stdout = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
		PrintStream stderr = new PrintStream(new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8);
		// the stack's other stacks and the files its scripts name are looked for beside the stack given, not its copy
		if (around == null) {
			File beside = sf.getParentFile();
			around = beside == null ? null : beside.getPath();
			self = sf.getPath();
		}
		OStack stack;
		CliSession session = new CliSession(false);
		File unpacked = null, converted = null;
		try {
			session.setUp("en", false);
			// a HyperCard stack as it is: converted first, as hz convert does (the stacks beside it are looked for where it is)
			if (StackConverter.isHyperCardStack(sf)) {
				converted = Files.createTempDirectory("hz-export").toFile();
				String stackName = sf.getName().replaceFirst("(?i)\\.bin$", "");
				sf = StackConverter.convert(sf, new File(converted, stackName + ".hzb"), format.equals("hypercard") ? null : encodingName, null, null).out();
			}
			// a copy as a folder of files (the exports copy the stack's folder): the stack given is only read
			File copy;
			if (sf.isFile()) copy = unpacked = HzMigrate.unzipped(sf);
			else {
				copy = session.copyOf(sf, true);
				if (copy.isDirectory() && StackBundle.isTextForm(copy)) copy = StackBundle.open(copy);
			}
			stack = session.open(copy, false);
			if (!format.equals("hypercard")) useHome(stack);
		} catch (Exception e) {
			stderr.println("hz export: cannot open the stack " + stackPath + ": " + (e.getMessage() == null ? e : e.getMessage()));
			return HzCli.NO_STACK;
		}

		Map<String, Object> result = LspJson.obj("format", format);
		final boolean printJson = json;
		try {
			return export(format, stack, target, result, printJson, stdout, stderr, name, bundleId, encodingName, around, self,
				menuBar, menuButton, pwa, later, compile, handPad);
		} finally {
			for (File f : new File[] {unpacked == null ? null : unpacked.getParentFile(), converted})
				if (f != null) try { CliSession.deleteTree(f.toPath()); } catch (IOException ignored) { }
		}
	}

	/** Home in use as in the desktop's Export for Web: HyperCard's own icons and sounds (the arrows and the house of most
	 *  stacks' buttons, boing, harpsichord) are its resources, and the stack may call its handlers. The Home the application
	 *  has (HomeStack.folder), which is only read; none where HyperZebra never started */
	private static void useHome(OStack stack) {
		if (HZ.home != null || !HomeStack.exists()) return;
		try {
			OStack home = new OStack(null);
			home.rsrc = new Rsrc(home);
			if (!HeadlessStacks.open(home, HomeStack.folder().getAbsolutePath(), true)) return;
			HZ.home = home;
			if (!stack.usingStacks.contains(home)) stack.usingStacks.add(home);
		} catch (RuntimeException e) { System.err.println("hz export: Home could not be read: " + e.getMessage()); }
	}

	private static int export(String format, OStack stack, File out, Map<String, Object> result, boolean printJson, PrintStream stdout,
			PrintStream stderr, String name, String bundleId, String encodingName, String around, String self, boolean menuBar,
			boolean menuButton, boolean pwa, boolean later, boolean compile, boolean handPad) {
		try {
			switch (format) {
				case "web": {
					File player = WebExport.playerFolder();
					if (player == null) throw new IOException("The web player's files are missing (Support Files/WebPlayer beside the application)");
					WebExport.Options o = webOptions(menuBar, menuButton, pwa, later, compile, around, self, printJson ? stdout : stderr);
					List<String> notes = WebExport.export(stack, player, out, o);
					result.put("folder", out.getPath());
					result.put("open", new File(out, "index.html").getPath());
					putCompiled(result, o);
					result.put("notes", new ArrayList<Object>(notes));
					result.put("note", "Put the folder on a web server (a page opened from the disk cannot load the player); README.txt in it says how");
					break;
				}
				case "apple": {
					File player = WebExport.playerFolder(), template = AppleExport.templateFolder();
					if (player == null) throw new IOException("The web player's files are missing (Support Files/WebPlayer beside the application)");
					if (template == null) throw new IOException("The Apple app's template is missing (Support Files/AppleApp beside the application)");
					AppleExport.Settings s = new AppleExport.Settings();
					s.appName = name == null || name.isBlank() ? (stack.name == null || stack.name.isBlank() ? "Stack" : stack.name) : name.trim();
					s.bundleId = bundleId == null || bundleId.isBlank() ? AppleExport.suggestedBundleId(s.appName) : bundleId.trim();
					if (!AppleExport.validBundleId(s.bundleId)) throw new IOException("Not a bundle ID: " + s.bundleId + " (two or more parts of letters, digits and hyphens with dots between: net.example.mystack)");
					s.compileScripts = compile;
					s.menuBar = menuBar;
					s.handPad = handPad;
					WebExport.Options o = webOptions(menuBar, false, false, false, compile, around, self, printJson ? stdout : stderr);
					List<String> notes = AppleExport.write(stack, player, template, out, s, o, false);
					result.put("folder", out.getPath());
					result.put("project", new File(out, "HZPlayer.xcodeproj").getPath());
					result.put("appName", s.appName);
					result.put("bundleId", s.bundleId);
					putCompiled(result, o);
					result.put("notes", new ArrayList<Object>(notes));
					result.put("note", "Open HZPlayer.xcodeproj in Xcode, choose the team that signs it, then build for visionOS, iPhone or iPad");
					break;
				}
				default: {
					StackTextEncoding encoding;
					if (encodingName != null) {
						encoding = StackConverter.encodingNamed(encodingName);
						if (encoding == null) throw new IOException("No encoding \"" + encodingName + "\": " + StackConverter.encodingNames());
					} else encoding = guessEncoding(stack);
					HCExport.Result r = HCExport.exportStack(stack, out, encoding);
					File written = r.outputFile != null ? r.outputFile : out;
					result.put("file", written.getPath());
					result.put("encoding", encoding.name().toLowerCase(java.util.Locale.ROOT));
					result.put("cards", r.cardCount);
					result.put("backgrounds", r.backgroundCount);
					result.put("pictures", r.pictureCount);
					result.put("resources", r.resourceCount);
					if (r.zipPackage) result.put("zip", "The place cannot keep Macintosh resource forks, so the stack and its fork are in a ZIP");
					if (r.sidecar != null) result.put("resourceFork", r.sidecar.getPath());
					result.put("warnings", new ArrayList<Object>(r.warnings));
					result.put("note", "A HyperCard 2.x stack: what HyperCard has no place for (3D, sprites, panels, colours of parts…) is left out or listed in warnings");
				}
			}
		} catch (IOException | RuntimeException e) {
			String message = e.getMessage() == null ? e.toString() : e.getMessage();
			if (printJson) stdout.println(LspJson.write(LspJson.obj("error", message)));
			stderr.println("hz export: " + message.replace('\n', ' '));
			return HzCli.FAILED;
		}
		if (printJson) stdout.println(LspJson.write(result));
		else {
			Object where = result.containsKey("file") ? result.get("file") : result.get("folder");
			stdout.println("exported " + where);
			for (String k : List.of("notes", "warnings"))
				if (result.get(k) instanceof List<?> l) for (Object n : l) stdout.println("  " + n);
		}
		return HzCli.OK;
	}

	private static WebExport.Options webOptions(boolean menuBar, boolean menuButton, boolean pwa, boolean later, boolean compile,
			String around, String self, PrintStream progressTo) {
		WebExport.Options o = new WebExport.Options();
		o.menuBar = menuBar;
		o.menuButton = menuButton;
		o.pwa = pwa;
		o.later = later;
		o.compileScripts = compile;
		if (compile) {
			String[] last = {""};
			o.progress = (stage, done) -> {
				String line = "progress " + Math.round(done * 100) + " " + stage;
				if (!line.equals(last[0])) { last[0] = line; progressTo.println(line); }
			};
		}
		if (around != null) {
			o.around = new File(around).getAbsoluteFile();
			o.self = self == null ? null : new File(self).getAbsoluteFile();
		}
		return o;
	}

	private static void putCompiled(Map<String, Object> result, WebExport.Options o) {
		if (o.compiled == null) return;
		result.put("compiled", o.compiled.failure == null
			? LspJson.obj("ok", true, "summary", o.compiled.summary, "cached", o.compiled.cached)
			: LspJson.obj("ok", false, "why", o.compiled.failure, "note", "The page plays with the prebuilt player (the scripts interpreted)"));
	}

	/** Mac OS Roman when the stack's text fits it, else Japanese when Shift-JIS holds it, else Roman (the warnings list what
	 *  could not be written) */
	static StackTextEncoding guessEncoding(OStack stack) {
		String text;
		try {
			File xml = stack.file;
			text = xml != null && xml.isFile() ? new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8) : "";
		} catch (IOException e) { text = ""; }
		if (fits(text, "x-MacRoman")) return StackTextEncoding.ROMAN;
		if (fits(text, "Shift_JIS")) return StackTextEncoding.JAPANESE;
		return StackTextEncoding.ROMAN;
	}
	private static boolean fits(String text, String charset) {
		try { return Charset.forName(charset).newEncoder().canEncode(text); }
		catch (RuntimeException e) { return false; }
	}
}
