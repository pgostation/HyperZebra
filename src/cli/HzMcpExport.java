import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * hz mcp's exports: export_stack writes the stack for the web, as an Xcode project of the Apple app or as a HyperCard stack
 * (hz export), export_movie films a timeline or a card animation to MP4, GIF or VR video (hz movie). Each runs in a child
 * process on the stack as save_stack would write it (the tools' unsaved changes in it, not what runs did; over the live
 * link the app's copy of the stack as it is now), so the exports' global state never meets the working copy's, and a
 * cancel ends the process. The stack's other stacks and the files its scripts name are looked for beside the original.
 * Nothing already at the place given is written over.
 */
final class HzMcpExport {
	private HzMcpExport() {}

	static final List<String> FORMATS = List.of("web", "apple", "hypercard");
	static final List<String> MOVIE_FORMATS = List.of("mp4", "gif", "vr360", "vr180");

	/** The command line that starts hz in a child process: this Java, the hz.* settings, this class path */
	static List<String> hz(String command) {
		List<String> cmd = new ArrayList<>();
		cmd.add(ProcessHandle.current().info().command().orElse(new File(System.getProperty("java.home"), "bin/java").getPath()));
		cmd.add("-Djava.awt.headless=true");
		cmd.add("-Dapple.awt.UIElement=true");
		cmd.add("-Xss16m");
		for (String p : System.getProperties().stringPropertyNames())
			if (p.equals("user.home") || p.startsWith("hz.") || p.startsWith("hz68k.")) cmd.add("-D" + p + "=" + System.getProperty(p));
		cmd.add("-cp");
		cmd.add(System.getProperty("java.class.path"));
		cmd.add("HzCli");
		cmd.add(command);
		return cmd;
	}

	/** export_stack: format web, apple or hypercard into to (a new folder; a new file for hypercard) */
	static Map<String, Object> exportStack(HzMcp server, File asSaved, File original, Map<String, Object> a) throws HzMcp.ToolError, IOException {
		String format = HzMcp.need(a, "format").trim().toLowerCase(Locale.ROOT);
		if (!FORMATS.contains(format)) throw new HzMcp.ToolError("format is web, apple or hypercard");
		File to = place(a, original, format.equals("hypercard") ? ".stack" : "");
		List<String> cmd = hz("export");
		cmd.addAll(List.of(format, asSaved.getPath(), to.getPath(), "--json"));
		File around = original.getAbsoluteFile().getParentFile();
		if (around != null) cmd.addAll(List.of("--around", around.getPath(), "--self", original.getAbsolutePath()));
		if (HzMcp.bool(a, "compile", false)) cmd.add("--compile");
		if (format.equals("web")) {
			if (!HzMcp.bool(a, "menuBar", true)) cmd.add("--no-menubar");
			if (!HzMcp.bool(a, "pwa", true)) cmd.add("--no-pwa");
		} else if (format.equals("apple")) {
			if (HzMcp.bool(a, "menuBar", false)) cmd.add("--menubar");
			String name = HzMcp.str(a, "appName"), id = HzMcp.str(a, "bundleId");
			if (name != null && !name.isBlank()) cmd.addAll(List.of("--name", name.trim()));
			if (id != null && !id.isBlank()) cmd.addAll(List.of("--bundle-id", id.trim()));
		} else {
			String encoding = HzMcp.str(a, "encoding");
			if (encoding != null && !encoding.isBlank()) {
				if (StackConverter.encodingNamed(encoding) == null) throw new HzMcp.ToolError("No encoding \"" + encoding + "\": " + StackConverter.encodingNames());
				cmd.addAll(List.of("--encoding", encoding.trim()));
			}
		}
		Ran r = run(server, cmd, original, "exporting");
		Map<String, Object> result = r.lastJson();
		if (result == null) throw new HzMcp.ToolError("The export did not finish" + r.why());
		if (result.get("error") != null) throw new HzMcp.ToolError("The export failed: " + result.get("error"));
		result.put("stack", "as save_stack would write it (the tools' unsaved changes in it, not what runs did)");
		return result;
	}

	/** export_movie: a stack timeline, a card timeline or a card animation filmed with the scripts running (hz movie) */
	static Map<String, Object> exportMovie(HzMcp server, File asSaved, File original, Map<String, Object> a) throws HzMcp.ToolError, IOException {
		String timeline = HzMcp.need(a, "timeline");
		String format = HzMcp.str(a, "format");
		format = format == null || format.isBlank() ? null : format.trim().toLowerCase(Locale.ROOT);
		String file = HzMcp.need(a, "file");
		if (format == null) format = file.toLowerCase(Locale.ROOT).endsWith(".gif") ? "gif" : "mp4";
		if (!MOVIE_FORMATS.contains(format)) throw new HzMcp.ToolError("format is mp4, gif, vr360 or vr180");
		File to = place(a, original, format.equals("gif") ? ".gif" : ".mp4");
		List<String> cmd = hz("movie");
		cmd.addAll(List.of(asSaved.getPath(), "--out", to.getPath(), "--timeline", timeline, "--format", format));
		String scope = HzMcp.str(a, "scope");
		if (scope != null && !scope.isBlank()) {
			scope = scope.trim().toLowerCase(Locale.ROOT);
			if (!List.of("stack", "card", "animation").contains(scope)) throw new HzMcp.ToolError("scope is stack, card or animation");
			cmd.addAll(List.of("--scope", scope));
		}
		Object card = a.get("card");
		if (card != null) {
			int id = card instanceof Number n ? n.intValue() : cardId(String.valueOf(card));
			cmd.addAll(List.of("--card", String.valueOf(id)));
		}
		if (a.get("size") instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number w && l.get(1) instanceof Number h)
			cmd.addAll(List.of("--size", w.intValue() + "x" + h.intValue()));
		for (String k : List.of("fps", "fromMs", "toMs", "plays")) {
			if (!(a.get(k) instanceof Number n)) continue;
			String flag = switch (k) { case "fromMs" -> "--from"; case "toMs" -> "--to"; default -> "--" + k; };
			cmd.addAll(List.of(flag, String.valueOf(n.intValue())));
		}
		String background = HzMcp.str(a, "background");
		if (background != null && !background.isBlank()) cmd.addAll(List.of("--background", background.trim().replace("#", "")));
		if (!HzMcp.bool(a, "sound", true)) cmd.add("--no-sound");
		if (HzMcp.bool(a, "transparent", false)) cmd.add("--transparent");
		Ran r = run(server, cmd, original, "filming");
		String saved = null;
		List<Object> lines = new ArrayList<>();
		for (String line : r.lines) {
			if (line.startsWith("saved ")) saved = line.substring(6).trim();
			else if (!line.startsWith("progress ") && !line.isBlank()) lines.add(line);
		}
		if (saved == null || r.exit != 0) {
			String why = r.errors.isEmpty() ? r.why() : ": " + String.join(" ", r.errors).replaceFirst("^error: ", "");
			if (why.contains("FFmpeg") || why.toLowerCase(Locale.ROOT).contains("ffmpeg"))
				why += " (export_movie needs FFmpeg: Homebrew's brew install ffmpeg puts it where HyperZebra finds it)";
			throw new HzMcp.ToolError("The movie was not made" + why);
		}
		Map<String, Object> m = LspJson.obj("file", saved, "format", format, "timeline", timeline);
		File f = new File(saved);
		if (f.isFile()) m.put("bytes", f.length());
		if (!lines.isEmpty()) m.put("output", lines);
		m.put("stack", "as save_stack would write it (the tools' unsaved changes in it, not what runs did); its scripts ran on the movie's own clock");
		return m;
	}

	/** The place given (file or folder; relative: beside the stack), refused when something is there already */
	private static File place(Map<String, Object> a, File original, String extension) throws HzMcp.ToolError {
		String p = HzMcp.str(a, "to");
		if (p == null || p.isBlank()) p = HzMcp.str(a, "file");
		if (p == null || p.isBlank()) throw new HzMcp.ToolError("The argument \"to\" is needed: where to write it (a path; relative ones are beside the stack)");
		File f = HzMcp.besideStack(p.trim(), original);
		if (!extension.isEmpty() && f.getName().indexOf('.') < 0) f = new File(f.getParentFile(), f.getName() + extension);
		if (f.exists() || java.nio.file.Files.isSymbolicLink(f.toPath()))
			throw new HzMcp.ToolError("There is something at " + f.getPath() + " already: give a new name (nothing is written over)");
		if (f.getParentFile() == null || !f.getParentFile().isDirectory()) throw new HzMcp.ToolError("No such folder: " + f.getParent());
		return f;
	}

	private static int cardId(String s) throws HzMcp.ToolError {
		String t = s.trim();
		if (t.startsWith("card:")) t = t.substring(5);
		try { return Integer.parseInt(t); }
		catch (NumberFormatException e) { throw new HzMcp.ToolError("card: a card's key (card:3001) or id"); }
	}

	/** What a child process printed: its lines (standard output), its error lines, its exit code */
	static final class Ran {
		final List<String> lines = new ArrayList<>(), errors = new ArrayList<>();
		int exit;
		boolean cancelled;
		/** The last line of standard output that is a JSON object, or null */
		Map<String, Object> lastJson() {
			for (int i = lines.size() - 1; i >= 0; i--) {
				String l = lines.get(i).trim();
				if (!l.startsWith("{")) continue;
				try {
					Object o = LspJson.parse(l);
					if (o instanceof Map<?, ?>) {
						@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
						return new java.util.LinkedHashMap<>(m);
					}
				} catch (RuntimeException ignored) { }
			}
			return null;
		}
		String why() {
			if (cancelled) return ": it was cancelled";
			String e = String.join(" ", errors).trim();
			return e.isEmpty() ? " (exit code " + exit + ")" : ": " + (e.length() > 1500 ? e.substring(0, 1500) + "…" : e);
		}
	}

	/** Runs the command (in the stack's folder), its "progress N [stage]" lines told to the client; a cancel ends it */
	static Ran run(HzMcp server, List<String> cmd, File original, String doing) throws HzMcp.ToolError, IOException {
		File home = original.getAbsoluteFile().getParentFile();
		Process p = new ProcessBuilder(cmd).directory(home != null && home.isDirectory() ? home : null).start();
		Ran r = new Ran();
		server.onCancel = () -> { r.cancelled = true; p.destroyForcibly(); };
		Thread errs = new Thread(() -> {
			try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
				for (String line; (line = in.readLine()) != null; ) {
					if (line.startsWith("progress ")) { progress(server, line, doing); continue; }
					synchronized (r.errors) { if (r.errors.size() < 40) r.errors.add(line); }
				}
			} catch (IOException ignored) { }
		}, "hz mcp: " + doing + " errors");
		errs.setDaemon(true);
		errs.start();
		try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
			for (String line; (line = in.readLine()) != null; ) {
				if (line.startsWith("progress ")) progress(server, line, doing);
				r.lines.add(line);
			}
		}
		try {
			r.exit = p.waitFor();
			errs.join(2000);
		} catch (InterruptedException e) {
			p.destroyForcibly();
			throw new HzMcp.ToolError("Interrupted");
		}
		return r;
	}

	/** "progress 40" or "progress 40 compiling the scripts" → the client's progress, out of 100 */
	private static void progress(HzMcp server, String line, String doing) {
		String[] w = line.substring(9).trim().split("\\s+", 2);
		try {
			double done = Double.parseDouble(w[0]);
			server.progress(Math.max(0, Math.min(100, done)), 100, w.length > 1 ? w[1] : doing);
		} catch (NumberFormatException ignored) { }
	}
}
