import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * hz mcp's extension tools (EXTENSIONS-ja.md): list_extensions (the official ones, the third-party ones the stack declares with
 * their lock and where each comes from, the ones installed on this computer, a registry search), add_extension (an official one,
 * or one already installed: declared and locked, carried in the stack if asked), remove_extension. Installing puts someone
 * else's code on the user's computer: install_extension is done only by the app (attach_app), which asks the user each time;
 * an extension's permissions are allowed by the user alone (the app asks the first time a stack uses it), never here.
 *
 * Making one (EXTENSION-AUTHORING-ja.md): make_extension writes an extension's folder (hzext.json, its script, text files)
 * and packs an .hzext of it, never signed (the signing key stays with the user: hz ext pack --key). A package made here may
 * be tried in the working copy (use: carried by the stack, as an author's own scripts are); someone else's is installed by
 * the user. update_extensions locks the stack's declarations to the newest version installed in their ranges (it installs
 * nothing: registry only says what the registries have that is newer).
 */
final class HzMcpExtensions {
	private HzMcpExtensions() {}

	/** The official extension an id names ("box2d", "timeline/1"), or null */
	static Extensions.Info official(String id) {
		String s = id.trim();
		int slash = s.indexOf('/');
		return Extensions.byId(slash < 0 ? s : s.substring(0, slash));
	}

	/** Its signature for the reply, in English whatever the app's language (ExtensionStore.trustText is the user's text) */
	static String trust(ThirdPartyExtension x) {
		if (x.signedBy == null) return "not signed";
		return ExtensionStore.trustedKey(x.signedBy) ? "signed by a publisher the user trusts" : "signed (publisher key " + ExtensionStore.fingerprint(x.signedBy) + ", not one the user trusts yet)";
	}

	private static List<Object> firstWords(java.util.Collection<String> words, int max) {
		List<Object> out = new ArrayList<>();
		for (String w : new TreeSet<>(words)) { if (out.size() >= max) break; out.add(w); }
		return out;
	}

	/** One package as the replies show it */
	static Map<String, Object> describe(ThirdPartyExtension x) {
		Map<String, Object> m = LspJson.obj("id", x.id, "version", x.version, "name", x.name);
		if (!x.publisher.isEmpty()) m.put("publisher", x.publisher);
		if (!x.description.isEmpty()) m.put("description", x.description);
		m.put("trust", trust(x));
		m.put("permissions", new ArrayList<Object>(x.permissions));
		if (!x.permissions.isEmpty()) m.put("permissionsAllowed", ExtensionStore.approved(x));
		m.put("words", new ArrayList<Object>(x.wordNames));
		return m;
	}

	/** list_extensions */
	static Map<String, Object> list(OStack st, Map<String, Object> a) {
		StringBuilder scripts = new StringBuilder();
		for (OObject o : HzMcp.allObjects(st)) {
			try { scripts.append(HzMcp.scriptText(o)).append('\n'); }
			catch (RuntimeException ignored) {}
		}
		java.util.Set<Extensions.Info> used = Extensions.mentionedIn(scripts.toString());
		List<Object> official = new ArrayList<>();
		for (Extensions.Info i : Extensions.ALL) {
			Map<String, Object> m = LspJson.obj("id", i.id(), "name", i.name(), "version", i.api(), "declared", Extensions.declares(st, i));
			if (used.contains(i)) m.put("usedInScripts", true);
			if (i.prefix() != null) m.put("wordsStartWith", i.prefix());
			else { m.put("words", firstWords(i.words(), 12)); if (i.words().size() > 12) m.put("wordCount", i.words().size()); }
			official.add(m);
		}
		List<Object> declared = new ArrayList<>();
		Map<String, StackExtensions.Locked> locks = StackExtensions.locks(st);
		for (StackExtensions.Declared d : StackExtensions.declared(st)) {
			StackExtensions.Locked lock = locks.get(d.id());
			Map<String, Object> m = LspJson.obj("id", d.id(), "range", d.range());
			if (lock != null) m.put("lock", LspJson.obj("version", lock.version(), "digest", lock.digest()));
			try {
				ThirdPartyExtension x = ExtensionStore.resolve(st, d, lock);
				if (x == null) m.put("status", "not installed (install_extension, attached: the user is asked)");
				else {
					m.put("status", (ExtensionStore.carries(st, d.id()) ? "carried by the stack " : "installed ") + x.version);
					Map<String, Object> about = describe(x);
					about.remove("id"); about.remove("version");
					m.putAll(about);
				}
			} catch (IOException e) { m.put("status", "problem: " + e.getMessage()); }
			declared.add(m);
		}
		List<Object> installed = new ArrayList<>();
		for (ThirdPartyExtension x : ExtensionStore.installed()) installed.add(describe(x));
		Map<String, Object> m = LspJson.obj("official", official, "stack", declared, "installed", installed,
			"registries", new ArrayList<Object>(ExtensionStore.registries()));
		String words = HzMcp.str(a, "search");
		if (words != null) m.putAll(search(words));
		m.put("note", "add_extension uses an official one or one installed here in the stack; installing one puts someone else's code on this "
			+ "computer, which the user decides: install_extension while attached (the app asks each time), File ▸ Extensions…, or hz ext install.");
		return m;
	}

	/** What the registries the user set offer for the words (over the network: off the app's event thread) */
	static Map<String, Object> search(String words) {
		List<String> failures = new ArrayList<>();
		List<Object> found = new ArrayList<>();
		for (ExtensionStore.Listing l : ExtensionStore.search(words, failures)) {
			if (l.releases().isEmpty()) continue;
			ExtensionStore.Release r = l.releases().get(l.releases().size() - 1);
			Map<String, Object> f = LspJson.obj("id", l.id(), "version", r.version(), "name", l.name());
			if (!l.publisher().isEmpty()) f.put("publisher", l.publisher());
			if (!l.description().isEmpty()) f.put("description", l.description());
			f.put("signed", l.key() != null);
			f.put("permissions", new ArrayList<Object>(r.permissions()));
			f.put("registry", l.registry());
			found.add(f);
		}
		Map<String, Object> m = LspJson.obj("found", found);
		if (!failures.isEmpty()) m.put("searchProblems", new ArrayList<Object>(failures));
		if (ExtensionStore.registries().isEmpty()) m.put("searchNote", "No registries are set: the user adds one in File ▸ Extensions… ▸ Registries (or hz ext registry add)");
		return m;
	}

	// ------------------------------------------------------------------------------------------------ the changes

	/** An official extension declared or no longer declared */
	record Official(String id, boolean on) implements HzMcpAuthoring.Op {
		public String what() { return (on ? "extension " : "no extension ") + id; }
		public void apply(OStack st) throws HzMcp.ToolError {
			Extensions.Info i = Extensions.byId(id);
			if (i == null) throw new HzMcp.ToolError("No official extension " + id);
			Extensions.declare(st, i, on);
		}
	}
	/** A third-party extension declared in a range and locked to one installed package (its version and digest), carried or not */
	record Use(String id, String range, String version, String digest, boolean carry) implements HzMcpAuthoring.Op {
		public String what() { return "extension " + id + "@" + range + " (locked to " + version + (carry ? ", carried" : "") + ")"; }
		public void apply(OStack st) throws HzMcp.ToolError {
			try {
				ThirdPartyExtension x = ExtensionStore.exact(id, version);
				if (x == null) throw new HzMcp.ToolError(id + " " + version + " is no longer installed on this computer");
				if (x.digest == null) ExtensionStore.verify(x);
				if (digest != null && !digest.equals(x.digest)) throw new HzMcp.ToolError("The installed " + id + " " + version + " is not the one it was (its files differ)");
				ExtensionStore.addTo(st, x, range, carry);
			} catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
		}
	}
	/** A third-party extension no longer declared (nor locked, nor carried) */
	record Drop(String id) implements HzMcpAuthoring.Op {
		public String what() { return "no extension " + id; }
		public void apply(OStack st) throws HzMcp.ToolError {
			try { ExtensionStore.uncarry(st, id); } catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
			StackExtensions.undeclare(st, id);
		}
	}

	/** add_extension */
	static Map<String, Object> add(HzMcpAuthoring au, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		if (HzMcp.str(a, "file") != null) return useMade(au, st, new File(HzMcp.str(a, "file")).getAbsoluteFile(), HzMcp.str(a, "range"));
		String id = HzMcp.need(a, "id").trim();
		Extensions.Info off = official(id);
		if (off != null) {
			if (Extensions.declares(st, off)) return LspJson.obj("declared", off.declaration(), "unchanged", true, "note", "The stack declares it already");
			au.did(st, new Official(off.id(), true));
			return LspJson.obj("declared", off.declaration(), "name", off.name(),
				"note", "Its words work in the stack's scripts; Export for Web puts only the declared extensions in the page's player.");
		}
		int at = id.indexOf('@');
		String range = HzMcp.str(a, "range");
		if (at > 0) { if (range == null) range = id.substring(at + 1); id = id.substring(0, at); }
		if (!ThirdPartyExtension.validId(id))
			throw new HzMcp.ToolError("id: an official extension (" + officialIds() + ") or a third-party one, publisher.name (list_extensions lists them)");
		if (range != null && !ThirdPartyExtension.validRange(range)) throw new HzMcp.ToolError("range: versions as ^1.2, ~1.2.3, 1.2.3 or *, not " + range);
		ThirdPartyExtension x;
		try { x = ExtensionStore.best(id, range == null ? "*" : range); } catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
		if (x == null)
			throw new HzMcp.ToolError(id + (range == null ? "" : " (" + range + ")") + " is not installed on this computer. Installing it puts someone else's code "
				+ "on it, which the user decides: attach_app and install_extension (HyperZebra asks the user), or the user installs it in File ▸ Extensions…");
		if (x.digest == null) { try { ExtensionStore.verify(x); } catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); } }
		String r = range == null ? "^" + x.version : range;
		boolean carry = HzMcp.bool(a, "carry", false);
		au.did(st, new Use(id, r, x.version, x.digest, carry));
		Map<String, Object> m = LspJson.obj("declared", id + "@" + r, "locked", x.version, "carried", carry);
		Map<String, Object> about = describe(x);
		about.remove("id"); about.remove("version");
		m.putAll(about);
		m.put("note", (x.permissions.isEmpty() ? "It asks for no permissions: anything outside the stack is refused to it. "
			: "It asks for " + String.join(", ", x.permissions) + (ExtensionStore.approved(x) ? " (the user allowed them)" : ": the user allows that the first time the stack uses it (HyperZebra asks) or in File ▸ Extensions…; until then it runs, but anything outside the stack is refused") + ". ")
			+ (carry ? "The stack carries its files, so it opens on any computer and in the browser." : "Other computers need it installed (carry: true puts its files in the stack)."));
		return m;
	}

	/** remove_extension */
	static Map<String, Object> remove(HzMcpAuthoring au, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String id = HzMcp.need(a, "id").trim();
		int at = id.indexOf('@');
		if (at > 0) id = id.substring(0, at);
		Extensions.Info off = official(id);
		if (off != null) {
			if (!Extensions.declares(st, off)) throw new HzMcp.ToolError("The stack does not declare " + off.id());
			au.did(st, new Official(off.id(), false));
			Map<String, Object> m = LspJson.obj("removed", off.declaration());
			StringBuilder scripts = new StringBuilder();
			for (OObject o : HzMcp.allObjects(st)) { try { scripts.append(HzMcp.scriptText(o)).append('\n'); } catch (RuntimeException ignored) {} }
			if (Extensions.mentionedIn(scripts.toString()).contains(off))
				m.put("note", "The stack's scripts still use its words: HyperZebra declares it again when they run, and the web player refuses them");
			return m;
		}
		if (StackExtensions.declaration(st, id) == null) throw new HzMcp.ToolError("The stack does not declare " + id + " (list_extensions lists what it does)");
		boolean carried = ExtensionStore.carries(st, id);
		au.did(st, new Drop(id));
		return LspJson.obj("removed", id, "wasCarried", carried, "note", "It stays installed on this computer; only this stack no longer uses it");
	}

	// ------------------------------------------------------------------------------------------------ making one

	/** The digests of the packages make_extension made on this server: those may be carried into the working copy */
	static final Set<String> MADE = java.util.concurrent.ConcurrentHashMap.newKeySet();

	/** The functions only an extension's handlers have (EXTENSION-AUTHORING-ja.md) */
	static final List<String> OWN_FUNCTIONS = List.of("modulecall", "moduletext", "extensionfile");

	/** make_extension: the folder written, the package packed (not signed), what the checks found; used when asked */
	static Map<String, Object> make(HzMcpAuthoring au, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String folderPath = HzMcp.need(a, "folder");
		File folder = new File(folderPath.trim()).getAbsoluteFile();
		String id = HzMcp.need(a, "id").trim().toLowerCase(Locale.ROOT);
		if (!ThirdPartyExtension.validId(id))
			throw new HzMcp.ToolError("id: publisher.name — lower-case letters, digits and -, with a dot (\"example.textkit\"; the official extensions have no dot)");
		String version = HzMcp.need(a, "version").trim();
		if (ThirdPartyExtension.parseVersion(version) == null) throw new HzMcp.ToolError("version: major.minor.patch (1.0.0, 1.3.0-beta)");
		String script = HzMcp.need(a, "script").replace("\r\n", "\n").replace('\r', '\n');
		if (!script.endsWith("\n")) script += "\n";
		boolean use = HzMcp.bool(a, "use", false);
		if (use && st == null) throw new HzMcp.ToolError("use: true tries it in the open stack: open_stack or new_stack first");

		// the manifest, in the order EXTENSION-AUTHORING-ja.md shows it
		Map<String, Object> manifest = new LinkedHashMap<>();
		manifest.put("id", id);
		manifest.put("name", text(a, "name", id));
		manifest.put("version", version);
		manifest.put("api", ThirdPartyExtension.API);
		for (String k : List.of("publisher", "description", "license", "homepage")) { String v = text(a, k, null); if (v != null) manifest.put(k, v); }
		manifest.put("script", ThirdPartyExtension.DEFAULT_SCRIPT);
		String module = text(a, "module", null);
		if (module != null) {
			if (!StackFiles.safe(module) || !new File(folder, module).isFile())
				throw new HzMcp.ToolError("module: the name of a WebAssembly file already in the folder (" + module + " is not there): it is built with "
					+ "clang and wasm-ld (EXTENSION-AUTHORING-ja.md), not made here");
			manifest.put("module", module);
		}
		List<Object> words = new ArrayList<>();
		if (a.get("words") instanceof List<?> l) for (Object o : l) if (o != null && !String.valueOf(o).isBlank()) words.add(String.valueOf(o).trim());
		if (!words.isEmpty()) manifest.put("words", words);
		List<Object> permissions = new ArrayList<>();
		if (a.get("permissions") instanceof List<?> l) for (Object o : l) if (o != null && !String.valueOf(o).isBlank()) permissions.add(String.valueOf(o).trim());
		for (Object o : permissions)
			if (!ThirdPartyExtension.validPermission((String) o))
				throw new HzMcp.ToolError("permissions: " + o + " is not one HyperZebra knows (" + String.join(", ", ThirdPartyExtension.PERMISSIONS)
					+ ", or network:host,host)");
		manifest.put("permissions", permissions);
		Map<String, byte[]> extra = new LinkedHashMap<>();
		if (a.get("files") instanceof Map<?, ?> fm) {
			for (Map.Entry<?, ?> e : fm.entrySet()) {
				String path = String.valueOf(e.getKey()).trim();
				if (!StackFiles.safe(path) || path.equals(ThirdPartyExtension.MANIFEST) || path.equals(ThirdPartyExtension.SIGNATURE)
					|| path.equals(ThirdPartyExtension.DEFAULT_SCRIPT) || path.equals(module))
					throw new HzMcp.ToolError("files: " + path + " is not a file of the package's own (a relative path inside it, not hzext.json, hzext.sig, the script or the module)");
				extra.put(path, String.valueOf(e.getValue()).getBytes(StandardCharsets.UTF_8));
			}
		}

		// checked in memory before anything is written
		Map<String, byte[]> files = new LinkedHashMap<>();
		files.put(ThirdPartyExtension.MANIFEST, (HzJson.write(manifest, true) + "\n").getBytes(StandardCharsets.UTF_8));
		files.put(ThirdPartyExtension.DEFAULT_SCRIPT, script.getBytes(StandardCharsets.UTF_8));
		files.putAll(extra);
		if (module != null) {
			try { files.put(module, Files.readAllBytes(new File(folder, module).toPath())); } catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
		}
		try { ThirdPartyExtension.read(files); } catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
		List<Object> problems = checkWords(script, words);
		ScriptLint.Names names = new ScriptLint.Names();
		names.functions.addAll(OWN_FUNCTIONS);
		problems.addAll(HzMcp.lintText(script, names));

		// the folder: a new one, or this extension's own (its other files stay)
		File manifestFile = new File(folder, ThirdPartyExtension.MANIFEST);
		if (folder.isFile()) throw new HzMcp.ToolError(folder.getPath() + " is a file, not a folder");
		String[] there = folder.list();
		if (manifestFile.isFile()) {
			try {
				ThirdPartyExtension was = ThirdPartyExtension.read(ThirdPartyExtension.folder(folder));
				if (!was.id.equals(id) && !HzMcp.bool(a, "replace", false))
					throw new HzMcp.ToolError(folder.getPath() + " holds the extension " + was.id + ", not " + id + ": replace: true writes " + id + " there instead");
			} catch (IOException e) { /* (a broken manifest: written anew) */ }
		} else if (there != null && there.length > 0) {
			boolean onlyDot = true;
			for (String n : there) if (!n.startsWith(".")) onlyDot = false;
			if (!onlyDot) throw new HzMcp.ToolError(folder.getPath() + " is not empty and is not an extension's folder (no hzext.json): give a new folder");
		}
		File out = HzMcp.str(a, "to") == null ? new File(folder.getParentFile(), id + "-" + version + ".hzext") : new File(HzMcp.str(a, "to").trim()).getAbsoluteFile();
		if (out.isDirectory()) throw new HzMcp.ToolError("to: " + out.getPath() + " is a folder (the package is a file, Name.hzext)");
		if (out.exists()) {
			try {
				ThirdPartyExtension was = ExtensionStore.readFile(out);
				if (!was.id.equals(id) && !HzMcp.bool(a, "replace", false))
					throw new HzMcp.ToolError(out.getPath() + " is the package of " + was.id + ": replace: true writes over it (or give another to)");
			} catch (IOException e) {
				if (!HzMcp.bool(a, "replace", false)) throw new HzMcp.ToolError(out.getPath() + " is there and is not an extension package: replace: true writes over it");
			}
		}
		ThirdPartyExtension x;
		try {
			folder.mkdirs();
			for (Map.Entry<String, byte[]> e : files.entrySet()) {
				if (e.getKey().equals(module)) continue; // (its own file, already there)
				StackFiles.write(folder, e.getKey(), e.getValue());
			}
			Files.deleteIfExists(new File(folder, ThirdPartyExtension.SIGNATURE).toPath()); // (a signature of other files would not match)
			x = ExtensionStore.pack(folder, out, null);
		} catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
		MADE.add(x.digest);

		Map<String, Object> m = LspJson.obj("folder", folder.getPath(), "package", out.getPath(), "id", x.id, "version", x.version, "name", x.name, "digest", x.digest, "signed", false);
		m.put("words", x.words.isEmpty() ? handlers(script) : new ArrayList<Object>(x.wordNames));
		if (x.words.isEmpty()) m.put("wordsNote", "No words listed: every handler of the script is a word (helpers too); list the words to keep helpers inside");
		m.put("permissions", new ArrayList<Object>(x.permissions));
		List<Object> packed = new ArrayList<>(new TreeSet<>(x.files.keySet()));
		m.put("files", packed);
		m.put("problems", problems);
		if (use) m.put("used", useMade(au, st, out, null));
		m.put("note", "Not signed: the signing key stays with the user (hz ext keygen, then hz ext pack <folder> --key <key file>). "
			+ (use ? "The open stack carries it now: its words work in run_handler and evaluate, and save_stack writes it into the stack (_extensions/" + id + "). "
				: "use: true (or add_extension {file}) tries it in the open stack, carried by it. ")
			+ "Installing it on this computer for other stacks is the user's choice: install_extension {file} while attached (HyperZebra asks), or File ▸ Extensions…"
			+ (x.permissions.isEmpty() ? "" : " Its permissions are allowed by the user alone, when a stack first uses it; until then anything outside the stack is refused to it."));
		return m;
	}

	private static String text(Map<String, Object> a, String key, String otherwise) {
		String v = HzMcp.str(a, key);
		return v == null || v.isBlank() ? otherwise : v.trim();
	}

	/** The script's handlers by name as written (on and function), in order */
	static List<Object> handlers(String script) {
		List<Object> out = new ArrayList<>();
		java.util.Set<String> seen = new java.util.HashSet<>();
		for (String line : script.split("\n", -1)) {
			ScriptCompletion.HandlerInfo h = ScriptCompletion.handlerLine(line, "");
			if (h != null && seen.add(h.name.toLowerCase(Locale.ROOT))) out.add(h.name);
		}
		return out;
	}

	/** The words listed: each a handler of the script, none of HyperCard's own messages, no command in place of a built-in one */
	static List<Object> checkWords(String script, List<Object> words) {
		Map<String, Boolean> handlers = new LinkedHashMap<>(); // name → is a function
		String[] lines = script.split("\n", -1);
		Map<String, Integer> lineOf = new LinkedHashMap<>();
		for (int i = 0; i < lines.length; i++) {
			ScriptCompletion.HandlerInfo h = ScriptCompletion.handlerLine(lines[i], "");
			if (h == null) continue;
			String n = h.name.toLowerCase(Locale.ROOT);
			if (!handlers.containsKey(n)) { handlers.put(n, h.function); lineOf.put(n, i + 1); }
		}
		List<Object> out = new ArrayList<>();
		java.util.Collection<String> check = new ArrayList<>();
		if (words.isEmpty()) check.addAll(handlers.keySet());
		else for (Object w : words) check.add(String.valueOf(w));
		for (String w : check) {
			String n = w.toLowerCase(Locale.ROOT);
			Integer line = lineOf.get(n);
			if (!ThirdPartyExtension.validWord(n)) { out.add(LspJson.obj("severity", "error", "message", "\"" + w + "\" is not a word: a letter, then letters, digits and _")); continue; }
			if (!handlers.containsKey(n)) { out.add(LspJson.obj("severity", "error", "message", "The word " + w + " has no handler in the script (on " + w + " or function " + w + ")")); continue; }
			if (TUtil.isSystemMessage(n))
				out.add(LspJson.obj("line", line, "severity", "error", "message", w + " is one of HyperCard's own messages: an extension gives no such word (name it otherwise)"));
			else if (!handlers.get(n) && TTalk.commandSet != null && TTalk.commandSet.contains(n))
				out.add(LspJson.obj("line", line, "severity", "error", "message", w + " is a built-in command: an extension's command does not take its place (name it otherwise)"));
		}
		return out;
	}

	/** A package made here, carried by the stack: the Op keeps its file and digest (reset_stack and save mode "changes" do it again) */
	record Carry(String file, String digest, String range) implements HzMcpAuthoring.Op {
		public String what() { return "extension " + new File(file).getName() + " (made here, carried)"; }
		public void apply(OStack st) throws HzMcp.ToolError {
			try {
				ThirdPartyExtension x = ExtensionStore.readFile(new File(file));
				if (!x.digest.equals(digest)) throw new HzMcp.ToolError(file + " is no longer the package that was used (its files changed): make_extension again");
				ExtensionStore.addTo(st, x, range, true);
			} catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
		}
	}

	/** add_extension {file} and make_extension {use}: a package made on this server, carried by the open stack */
	static Map<String, Object> useMade(HzMcpAuthoring au, OStack st, File f, String range) throws HzMcp.ToolError {
		ThirdPartyExtension x;
		try { x = ExtensionStore.readFile(f); } catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
		if (!MADE.contains(x.digest))
			throw new HzMcp.ToolError(f.getPath() + " was not made by make_extension here: someone else's package is installed by the user — attach_app and "
				+ "install_extension {file} (HyperZebra shows what it is and asks), then add_extension {id}");
		if (range != null && !ThirdPartyExtension.validRange(range)) throw new HzMcp.ToolError("range: versions as ^1.2, ~1.2.3, 1.2.3 or *, not " + range);
		String r = range == null ? "^" + x.version : range;
		if (!ThirdPartyExtension.matches(x.version, r)) throw new HzMcp.ToolError(x.key() + " is not " + r);
		au.did(st, new Carry(f.getPath(), x.digest, r));
		Map<String, Object> m = LspJson.obj("declared", x.id + "@" + r, "locked", x.version, "carried", true);
		m.put("words", x.words.isEmpty() ? new ArrayList<Object>() : new ArrayList<Object>(x.wordNames));
		return m;
	}

	// ------------------------------------------------------------------------------------------------ update_extensions

	/** The lock of one declaration moved to another installed version (carried again when the stack carried it) */
	record Relock(String id, String version, String digest, boolean carry) implements HzMcpAuthoring.Op {
		public String what() { return "extension " + id + " locked to " + version; }
		public void apply(OStack st) throws HzMcp.ToolError {
			try {
				ThirdPartyExtension x = ExtensionStore.exact(id, version);
				if (x == null) throw new HzMcp.ToolError(id + " " + version + " is no longer installed on this computer");
				if (x.digest == null) ExtensionStore.verify(x);
				if (digest != null && !digest.equals(x.digest)) throw new HzMcp.ToolError("The installed " + id + " " + version + " is not the one it was (its files differ)");
				if (carry) ExtensionStore.carry(st, x);
				StackExtensions.lock(st, x);
			} catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
		}
	}

	/** update_extensions: each third-party declaration (or the one id) locked to the newest installed version in its range */
	static Map<String, Object> update(HzMcpAuthoring au, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String only = HzMcp.str(a, "id");
		if (only != null) {
			only = only.trim();
			if (official(only) != null) throw new HzMcp.ToolError(only + " is an official extension: it comes with HyperZebra (its version is HyperZebra's)");
			if (StackExtensions.declaration(st, only) == null) throw new HzMcp.ToolError("The stack does not declare " + only + " (list_extensions lists what it does)");
		}
		List<Object> updated = new ArrayList<>(), current = new ArrayList<>(), problems = new ArrayList<>();
		Map<String, StackExtensions.Locked> locks = StackExtensions.locks(st);
		for (StackExtensions.Declared d : StackExtensions.declared(st)) {
			if (only != null && !only.equals(d.id())) continue;
			try {
				StackExtensions.Locked lock = locks.get(d.id());
				ThirdPartyExtension best = ExtensionStore.best(d.id(), d.range());
				if (best == null) {
					// (one the stack carries and this computer lacks, as a package make_extension made: that copy stays in use)
					if (ExtensionStore.carries(st, d.id())) current.add(d.id() + " " + (lock == null ? "" : lock.version() + " ") + "(carried by the stack; none installed on this computer)");
					else problems.add(d.id() + " (" + d.range() + ") is not installed on this computer: install_extension while attached");
					continue;
				}
				if (best.digest == null) ExtensionStore.verify(best);
				String was = lock == null ? null : lock.version();
				if (was != null && ThirdPartyExtension.compare(best.version, was) <= 0) { current.add(d.id() + " " + was); continue; }
				boolean carried = ExtensionStore.carries(st, d.id());
				au.did(st, new Relock(d.id(), best.version, best.digest, carried));
				Map<String, Object> u = LspJson.obj("id", d.id(), "from", was, "to", best.version, "range", d.range());
				if (carried) u.put("carried", true);
				if (!best.permissions.isEmpty()) {
					u.put("permissions", new ArrayList<Object>(best.permissions));
					u.put("permissionsAllowed", ExtensionStore.approved(best));
				}
				updated.add(u);
			} catch (IOException e) { problems.add(d.id() + ": " + e.getMessage()); }
		}
		Map<String, Object> m = LspJson.obj("updated", updated, "current", current);
		if (!problems.isEmpty()) m.put("problems", problems);
		if (updated.isEmpty() && current.isEmpty() && problems.isEmpty()) m.put("none", "The stack declares no third-party extension" + (only == null ? "" : " " + only));
		m.put("note", (updated.isEmpty() ? "Nothing changed. " : "The stack is locked to the versions above (a carried one carries the new files): save_stack keeps it. ")
			+ "Only versions installed on this computer are used: a newer one in a registry (registry: true lists them) is installed by the user — "
			+ "install_extension while attached, File ▸ Extensions… — and a version a new major number brings is not in a ^ range (add_extension with a range).");
		return m;
	}

	/** What the registries the user set have that is newer than the newest installed in each declaration's range (the network) */
	static Map<String, Object> newerInRegistries(List<StackExtensions.Declared> declared, String only) {
		List<Object> newer = new ArrayList<>();
		List<String> failures = new ArrayList<>();
		for (StackExtensions.Declared d : declared) {
			if (only != null && !only.trim().equals(d.id())) continue;
			Object[] found = ExtensionStore.findRelease(d.id(), d.range(), failures);
			if (found == null) continue;
			ExtensionStore.Release r = (ExtensionStore.Release) found[1];
			ThirdPartyExtension have;
			try { have = ExtensionStore.best(d.id(), d.range()); } catch (IOException e) { have = null; }
			if (have != null && ThirdPartyExtension.compare(r.version(), have.version) <= 0) continue;
			Map<String, Object> f = LspJson.obj("id", d.id(), "version", r.version(), "installed", have == null ? null : have.version);
			f.put("permissions", new ArrayList<Object>(r.permissions()));
			f.put("registry", ((ExtensionStore.Listing) found[0]).registry());
			newer.add(f);
		}
		Map<String, Object> m = LspJson.obj("inRegistries", newer);
		if (!failures.isEmpty()) m.put("registryProblems", new ArrayList<Object>(failures));
		if (ExtensionStore.registries().isEmpty()) m.put("registryNote", "No registries are set: the user adds one in File ▸ Extensions… ▸ Registries");
		return m;
	}

	static String officialIds() {
		List<String> ids = new ArrayList<>();
		for (Extensions.Info i : Extensions.ALL) ids.add(i.id());
		return String.join(", ", ids);
	}

	/** install_extension on this server: only the app installs, asking the user */
	static HzMcp.ToolError notHere() {
		return new HzMcp.ToolError("Installing an extension puts someone else's code on the user's computer, which the user decides: attach_app "
			+ "(HyperZebra running, AI connections allowed) and call install_extension again — the app shows what it is and asks the user each time — "
			+ "or the user installs it in File ▸ Extensions… (hz ext install on the command line).");
	}
}
