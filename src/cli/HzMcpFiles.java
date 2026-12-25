import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's file maintenance tools: the git text form of a stack (GIT-TEXT-FORMAT-SPEC-ja.md) as hz unpack, hz pack, hz cat and
 * hz check give it, and hz migrate (FORMAT-VERSIONING-SPEC-ja.md):
 *
 *   unpack_stack     a stack file into the text form (a folder for git)
 *   pack_stack       a text-form folder into a stack file
 *   get_stack_text   the text form's files, or one of them (hz cat, a page at a time)
 *   check_stack      what a merge may have broken, and whether HyperZebra opens the stack (hz check --json, a child process)
 *   migrate_stacks   stacks of an earlier format brought to the current one in place (hz migrate --json, a child process)
 *
 * check and migrate open stacks in a headless session of their own: a child hz, as run_tests and export_stack do, so that this
 * server's open stack stays as it is. Nothing is written over the stack open here, over the one in front of the app while
 * attached, nor over a stack another running HyperZebra has open (Here.guard: its saves would write over it).
 */
final class HzMcpFiles {
	private HzMcpFiles() {}

	/** What the tools need of the server */
	interface Here {
		/** The stack a tool reads when none is given (this server's stack file, or a copy of the app's while attached): never null */
		Source source() throws HzMcp.ToolError;
		/** Before writing over a stack (a file or a folder): refused when it is open here, in front of the app or in another HyperZebra */
		void guard(File target) throws HzMcp.ToolError;
		/** The server, for a child hz's progress and cancel */
		HzMcp server();
	}

	/** A stack to read: its path, what to tell about it (null: nothing), and what to do when done (a copy goes) */
	record Source(File file, String note, Runnable done) {
		static Source of(File f) { return new Source(f, null, () -> {}); }
	}

	private static Source stackOf(Here here, Map<String, Object> a) throws HzMcp.ToolError {
		String path = HzMcp.str(a, "stack");
		if (path == null || path.isBlank()) return here.source();
		File f = new File(path).getAbsoluteFile();
		if (!f.exists()) throw new HzMcp.ToolError("No such stack: " + f.getPath());
		return Source.of(f);
	}

	private static File absolute(Map<String, Object> a, String key) throws HzMcp.ToolError {
		String p = HzMcp.str(a, key);
		if (p == null || p.isBlank()) return null;
		return new File(p.trim()).getAbsoluteFile();
	}

	private static HzMcp.ToolError error(Exception e) {
		return new HzMcp.ToolError(e.getMessage() == null ? e.toString() : e.getMessage());
	}

	// ------------------------------------------------------------------------------------------------ unpack_stack

	static Map<String, Object> unpack(Here here, Map<String, Object> a) throws HzMcp.ToolError {
		Source src = stackOf(here, a);
		try {
			File to = absolute(a, "to");
			boolean replace = HzMcp.bool(a, "replace", false);
			File from = src.file();
			boolean oldFolder = from.isDirectory() && new File(from, "_stack.xml").isFile();
			if (to == null && !(oldFolder && HzMcp.str(a, "stack") != null))
				throw new HzMcp.ToolError("to: the folder to write the text form into (a new or empty folder, or a git checkout of the stack with replace: true)");
			here.guard(to == null ? from : to);
			HzStackText.Unpacked u;
			try { u = HzStackText.unpackTo(from, to, replace); }
			catch (HzStackText.Refused | StackFiles.NotAStack | IOException | XmlException e) { throw error(e); }
			Map<String, Object> m = LspJson.obj("unpacked", HzMcp.str(a, "stack") == null ? "the open stack" : from.getPath(), "to", u.to().getPath());
			if (u.inPlace()) m.put("inPlace", true);
			if (u.replaced()) m.put("replaced", true);
			m.put("cards", u.cards());
			m.put("scripts", u.scripts());
			m.put("textFiles", u.textFiles());
			m.put("otherFiles", u.otherFiles());
			if (src.note() != null) m.put("stackNote", src.note());
			m.put("note", "The stack's text form for git: scripts are .hts files, cards and parts .xml, texts .txt (.gitattributes and .gitignore are written). "
				+ "New parts and cards get spread-out ids, so two people adding one each seldom clash. open_stack opens the folder as a stack (save_stack writes "
				+ "only the files that changed); pack_stack makes a stack file of it; check_stack after a merge.");
			return m;
		} finally { src.done().run(); }
	}

	// ------------------------------------------------------------------------------------------------ pack_stack

	static Map<String, Object> pack(Here here, Map<String, Object> a) throws HzMcp.ToolError {
		File folder = absolute(a, "folder"), to = absolute(a, "to");
		if (folder == null) throw new HzMcp.ToolError("folder: the stack in the text form (or an .hzb folder) to pack");
		if (to == null) throw new HzMcp.ToolError("to: the stack file to make (Name.hzb)");
		if (!folder.isDirectory()) throw new HzMcp.ToolError("No such folder: " + folder.getPath());
		if (to.exists() && !HzMcp.bool(a, "replace", false))
			throw new HzMcp.ToolError(to.getPath() + " is there already: replace: true writes over it (or give another name)");
		here.guard(to);
		try { HzStackText.packTo(folder, to); }
		catch (HzStackText.Refused | StackFiles.NotAStack | IOException | XmlException e) { throw error(e); }
		Map<String, Object> m = LspJson.obj("packed", folder.getPath(), "to", to.getPath(), "bytes", to.length());
		m.put("note", "A stack file (.hzb) of the folder: open_stack opens it, HyperZebra and the web player read it. The folder stays as it was.");
		return m;
	}

	// ------------------------------------------------------------------------------------------------ get_stack_text

	static final int TEXT_LIMIT = 400;

	static HzMcp.Reply text(Here here, Map<String, Object> a) throws HzMcp.ToolError {
		Source src = stackOf(here, a);
		try {
			StackFiles.Source s;
			LinkedHashMap<String, byte[]> texts, others;
			try {
				s = new StackFiles.Source(src.file());
				texts = s.textFiles();
				others = s.otherFiles();
			} catch (StackFiles.NotAStack | IOException | XmlException e) { throw error(e); }
			String file = HzMcp.str(a, "file");
			Map<String, Object> m = LspJson.obj("stack", HzMcp.str(a, "stack") == null ? "the open stack" : src.file().getPath(), "textForm", s.textForm);
			if (src.note() != null) m.put("stackNote", src.note());
			if (file == null || file.isBlank() || file.endsWith("/")) {
				String under = file == null ? "" : file.trim();
				List<Object> list = new ArrayList<>(), rest = new ArrayList<>();
				for (Map.Entry<String, byte[]> e : texts.entrySet())
					if (e.getKey().startsWith(under)) list.add(LspJson.obj("path", e.getKey(), "lines", lines(e.getValue())));
				for (String p : new java.util.TreeSet<>(others.keySet()))
					if (p.startsWith(under)) rest.add(LspJson.obj("path", p, "bytes", others.get(p).length, "sha256", HzStackText.digest(others.get(p))));
				m.put("files", list);
				m.put("otherFiles", rest);
				m.put("note", (s.textForm ? "The stack's files in the text form" : "The stack as hz unpack would write it in the text form (it is a stack file)")
					+ ": stack.xml includes the backgrounds and cards in order, a card's .xml its parts, .hts files are scripts, .txt files texts. "
					+ "get_stack_text {file} gives one (\"cards/3001/\" lists a folder); git diff shows the same text with hz cat as the .hzb files' textconv.");
				return new HzMcp.Reply().json(m);
			}
			byte[] b = texts.get(file.trim());
			if (b == null) {
				if (others.containsKey(file.trim())) throw new HzMcp.ToolError(file + " is not a text file of the stack (a picture, a sound …): export_media gives media files");
				throw new HzMcp.ToolError("No file " + file + " in the stack's text form: get_stack_text without file lists them");
			}
			String[] ls = new String(b, StandardCharsets.UTF_8).split("\n", -1);
			int total = ls.length > 0 && ls[ls.length - 1].isEmpty() ? ls.length - 1 : ls.length;
			int offset = Math.max(1, HzMcp.num(a, "offset", 1)), limit = Math.max(1, Math.min(2000, HzMcp.num(a, "limit", TEXT_LIMIT)));
			int end = Math.min(total, offset - 1 + limit);
			StringBuilder t = new StringBuilder();
			for (int i = offset - 1; i < end; i++) t.append(ls[i]).append('\n');
			m.put("file", file.trim());
			m.put("lines", total);
			if (offset > 1 || end < total) { m.put("from", offset); m.put("to", end); }
			if (end < total) m.put("more", "get_stack_text {file, offset: " + (end + 1) + "} gives the next lines");
			return new HzMcp.Reply().json(m).text(t.toString());
		} finally { src.done().run(); }
	}

	private static int lines(byte[] b) {
		int n = 0;
		for (byte x : b) if (x == '\n') n++;
		return b.length > 0 && b[b.length - 1] != '\n' ? n + 1 : n;
	}

	// ------------------------------------------------------------------------------------------------ check_stack

	static Map<String, Object> check(Here here, Map<String, Object> a) throws HzMcp.ToolError, IOException {
		boolean fix = HzMcp.bool(a, "fix", false);
		if (fix && (HzMcp.str(a, "stack") == null || HzMcp.str(a, "stack").isBlank()))
			throw new HzMcp.ToolError("fix works on a stack in the text form given as stack (the folder of a git checkout with merge conflicts)");
		Source src = stackOf(here, a);
		try {
			if (fix) here.guard(src.file());
			List<String> cmd = HzMcpExport.hz("check");
			cmd.add("--json");
			if (fix) cmd.add("--fix");
			cmd.add(src.file().getPath());
			HzMcpExport.Ran r = HzMcpExport.run(here.server(), cmd, src.file(), "checking the stack");
			Map<String, Object> m = r.lastJson();
			if (m == null) throw new HzMcp.ToolError("hz check gave no answer" + r.why());
			if (HzMcp.str(a, "stack") == null) m.put("stack", "the open stack");
			if (src.note() != null) m.put("stackNote", src.note());
			m.put("note", Boolean.TRUE.equals(m.get("ok"))
				? "Nothing a merge broke, and HyperZebra opens the stack. (Warnings are files no include names and the like: they do no harm.)"
				: "problems: conflicts git left in files, ids used twice, cards of a background that is not there …, then whether it opens. "
					+ (fix ? "" : "fix: true (a text-form folder in a git work tree) settles the conflicts of parts both sides added (renumbering one of two with one id). ")
					+ "Settle the rest in the files (each problem names its line), then check_stack again.");
			return m;
		} finally { src.done().run(); }
	}

	// ------------------------------------------------------------------------------------------------ migrate_stacks

	static Map<String, Object> migrate(Here here, Map<String, Object> a) throws HzMcp.ToolError, IOException {
		List<File> given = new ArrayList<>();
		Object p = a.get("paths");
		if (p instanceof List<?> l) { for (Object o : l) if (o != null && !String.valueOf(o).isBlank()) given.add(new File(String.valueOf(o).trim()).getAbsoluteFile()); }
		else if (p instanceof String s1 && !s1.isBlank()) given.add(new File(s1.trim()).getAbsoluteFile());
		if (given.isEmpty()) throw new HzMcp.ToolError("paths: the stacks (or folders of stacks) to bring to the current format");
		boolean dry = HzMcp.bool(a, "dry_run", false);
		List<File> stacks = new ArrayList<>();
		for (File f : given) {
			if (!f.exists()) throw new HzMcp.ToolError("No such file or folder: " + f.getPath());
			if (StackBundle.inWorkBase(f)) throw new HzMcp.ToolError(f.getPath() + " is in HyperZebra's working folders (Open Stacks): the app's own "
				+ "copies of the stacks it has open, not converted (name the stacks' own files)");
			HzMigrate.collect(f, stacks, false); // (it does not go into the Open Stacks folder either)
		}
		List<Object> skipped = new ArrayList<>();
		List<File> todo = new ArrayList<>();
		for (File f : stacks) {
			try {
				here.guard(f);
				todo.add(f);
			} catch (HzMcp.ToolError e) {
				skipped.add(LspJson.obj("path", f.getPath(), "why", e.getMessage())); // (a dry run shows what the real one would do)
			}
		}
		Map<String, Object> m;
		if (todo.isEmpty()) m = LspJson.obj("stacks", List.of(), "dryRun", dry);
		else {
			List<String> cmd = HzMcpExport.hz("migrate");
			cmd.add("--json");
			if (dry) cmd.add("--dry-run");
			for (File f : todo) cmd.add(f.getPath());
			HzMcpExport.Ran r = HzMcpExport.run(here.server(), cmd, todo.get(0), dry ? "looking at the stacks' formats" : "converting the stacks");
			m = r.lastJson();
			if (m == null) throw new HzMcp.ToolError("hz migrate gave no answer" + r.why());
		}
		if (stacks.isEmpty()) m.put("found", "no HyperZebra stacks in the paths given");
		if (!skipped.isEmpty()) m.put("skipped", skipped);
		m.put("note", dry ? "Nothing was written: migrate_stacks without dry_run converts the stacks marked \"would convert\" (each copied to Stack Backups first)"
				+ (skipped.isEmpty() ? "." : " and skips the ones under skipped.")
			: "Each converted stack was copied as it was to HyperZebra's Stack Backups first (asItWas). Stacks of this format were not rewritten; "
				+ "stacks of a newer HyperZebra are never written. A stack open here is converted when save_stack writes it.");
		return m;
	}
}
