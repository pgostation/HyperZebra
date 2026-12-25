import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The third-party extensions of the stacks (ThirdPartyExtension; EXTENSIONS-ja.md): what a stack declares, the exact
 * versions it was locked to, and their words at work. Core code: the web player runs a stack's embedded packages too.
 *
 * <p>The declaration is in the same &lt;extensions&gt; as the official ones: {@code box2d/1,acme.tween@^1.2} (id@range). The lock,
 * &lt;extensionLock&gt;, names the version each was resolved to and the digest of its files ({@code acme.tween@1.2.3=sha256:…}):
 * another computer gets the same code or none. Where the code comes from is the {@link #resolver}'s: the core's reads the
 * package the stack carries (its _extensions/&lt;id&gt; folder); the desktop's (ExtensionStore) also looks in HyperZebra HD's
 * store and checks the digest against the lock.
 *
 * <p>Words: the handlers its manifest names, reached as a stack's XCMDs are, at the end of the message path (after every
 * handler of the stack, before HyperTalk's own functions; a handler of the stack of the same name comes first). An
 * extension's script is a stack of its own in memory: its handlers call each other directly, and what they do not handle goes
 * on to the current card's path. While one of its handlers runs, what the Sandbox is asked is asked by the extension (its name
 * in the dialog), and only within the permissions its manifest declares and the user approved (the {@link #approver}): an
 * extension that declared no permissions is refused anything outside, without a dialog.
 */
final class StackExtensions {
	private StackExtensions() {}

	// ---- declarations and the lock

	/** A stack's declaration of a third-party extension */
	record Declared(String id, String range) {
		String text() { return range == null || range.isEmpty() || range.equals("*") ? id + "@*" : id + "@" + range; }
	}
	/** The version a declaration was locked to and the digest of its files */
	record Locked(String id, String version, String digest) {
		String text() { return id + "@" + version + (digest == null || digest.isEmpty() ? "" : "=" + digest); }
	}

	/** Whether an entry of &lt;extensions&gt; is a third-party one (id@range; the official ones are id/version) */
	static boolean isThirdParty(String declaration) { return declaration.indexOf('@') > 0 || declaration.indexOf('.') > 0 && declaration.indexOf('/') < 0; }
	static Declared parseDeclared(String d) {
		int at = d.indexOf('@');
		String id = at < 0 ? d : d.substring(0, at), range = at < 0 ? "*" : d.substring(at + 1);
		return ThirdPartyExtension.validId(id) && ThirdPartyExtension.validRange(range) ? new Declared(id, range) : null;
	}
	static List<Declared> declared(OStack st) {
		List<Declared> out = new ArrayList<>();
		if (st == null) return out;
		for (String d : st.extensions) if (isThirdParty(d)) { Declared x = parseDeclared(d); if (x != null) out.add(x); }
		return out;
	}
	static Declared declaration(OStack st, String id) {
		for (Declared d : declared(st)) if (d.id.equals(id)) return d;
		return null;
	}
	/** Adds (or changes the range of) a declaration; the stack is changed */
	static void declare(OStack st, String id, String range) {
		List<String> next = new ArrayList<>();
		String mine = new Declared(id, range).text();
		boolean put = false;
		for (String d : st.extensions) {
			if (isThirdParty(d) && d.startsWith(id + "@") || d.equals(id)) { if (!put) next.add(mine); put = true; }
			else next.add(d);
		}
		if (!put) next.add(mine);
		if (next.equals(st.extensions)) return;
		st.extensions = List.copyOf(next);
		st.changed = true;
		forget(st);
	}
	/** Takes the declaration and its lock away */
	static void undeclare(OStack st, String id) {
		List<String> next = new ArrayList<>();
		for (String d : st.extensions) if (!(isThirdParty(d) && (d.startsWith(id + "@") || d.equals(id)))) next.add(d);
		if (!next.equals(st.extensions)) { st.extensions = List.copyOf(next); st.changed = true; }
		unlock(st, id);
		forget(st);
	}

	/** One entry of &lt;extensionLock&gt;: id@version=sha256:… */
	static Locked parseLocked(String s) {
		int at = s.indexOf('@');
		if (at <= 0) return null;
		int eq = s.indexOf('=', at);
		String id = s.substring(0, at), version = eq < 0 ? s.substring(at + 1) : s.substring(at + 1, eq), digest = eq < 0 ? null : s.substring(eq + 1);
		if (!ThirdPartyExtension.validId(id) || ThirdPartyExtension.parseVersion(version) == null) return null;
		return new Locked(id, version, digest);
	}
	/** The lock as read from or written to the stack file: entries between commas */
	static List<String> parseLock(String text) {
		List<String> out = new ArrayList<>();
		if (text == null) return out;
		for (String part : text.split(",")) {
			String p = part.trim();
			Locked l = p.isEmpty() ? null : parseLocked(p);
			if (l != null) out.add(l.text());
		}
		return out;
	}
	static Map<String,Locked> locks(OStack st) {
		Map<String,Locked> out = new LinkedHashMap<>();
		if (st == null) return out;
		for (String s : st.extensionLock) { Locked l = parseLocked(s); if (l != null) out.put(l.id, l); }
		return out;
	}
	/** Locks the declaration to this package (its version and digest); the stack is changed */
	static void lock(OStack st, ThirdPartyExtension x) {
		List<String> next = new ArrayList<>();
		String mine = new Locked(x.id, x.version, x.digest).text();
		boolean put = false;
		for (String s : st.extensionLock) {
			Locked l = parseLocked(s);
			if (l != null && l.id.equals(x.id)) { if (!put) next.add(mine); put = true; }
			else next.add(s);
		}
		if (!put) next.add(mine);
		if (next.equals(st.extensionLock)) return;
		st.extensionLock = List.copyOf(next);
		st.changed = true;
		forget(st);
	}
	static void unlock(OStack st, String id) {
		List<String> next = new ArrayList<>();
		for (String s : st.extensionLock) { Locked l = parseLocked(s); if (l == null || !l.id.equals(id)) next.add(s); }
		if (!next.equals(st.extensionLock)) { st.extensionLock = List.copyOf(next); st.changed = true; }
		forget(st);
	}

	// ---- where packages come from

	/** Finds the package for a declaration (the lock: the version it must be, may be null); null when there is none */
	interface Resolver { ThirdPartyExtension find(OStack st, Declared d, Locked lock) throws IOException; }
	/** The core's: the package the stack carries. The desktop and hz put ExtensionStore's here */
	static volatile Resolver resolver = (st, d, lock) -> {
		ThirdPartyExtension x = embedded(st, d.id);
		if (x == null) return null;
		if (lock != null && !lock.version.equals(x.version)) throw new IOException(d.id + ": the stack carries version " + x.version + ", its lock says " + lock.version + ".");
		if (!ThirdPartyExtension.matches(x.version, d.range)) throw new IOException(d.id + ": the stack carries version " + x.version + ", which is not " + d.range + ".");
		return x;
	};

	/** The stack's folder (that of its _stack.xml), or null */
	static File folderOf(OStack st) {
		if (st == null) return null;
		File f = st.file != null ? st.file : st.path == null || st.path.isEmpty() ? null : new File(st.path);
		if (f == null) return null;
		String n = f.getName();
		return n.equals("_stack.xml") || n.equals("toc.xml") ? f.getParentFile() : f.isDirectory() ? f : null;
	}
	/** The package of this id the stack carries in its _extensions folder (a working folder, or the .hzb the player read), or null */
	static ThirdPartyExtension embedded(OStack st, String id) throws IOException {
		String prefix = ThirdPartyExtension.EMBEDDED_FOLDER + "/" + id + "/";
		File folder = folderOf(st);
		if (folder != null) {
			File dir = new File(folder, prefix);
			if (dir.isDirectory()) { ThirdPartyExtension x = ThirdPartyExtension.read(ThirdPartyExtension.folder(dir)); x.source = prefix; return check(x, id); }
		}
		StackSource source = HeadlessStacks.sourceOf(st);
		if (source == null) return null;
		Map<String,byte[]> files = new TreeMap<>();
		for (String p : source.paths()) if (p.startsWith(prefix) && p.length() > prefix.length()) {
			byte[] b = source.read(p);
			if (b != null) files.put(p.substring(prefix.length()), b);
		}
		if (files.isEmpty()) return null;
		ThirdPartyExtension x = ThirdPartyExtension.read(files);
		x.source = prefix;
		return check(x, id);
	}
	private static ThirdPartyExtension check(ThirdPartyExtension x, String id) throws IOException {
		if (!x.id.equals(id)) throw new IOException("The folder " + ThirdPartyExtension.EMBEDDED_FOLDER + "/" + id + " holds " + x.id + ".");
		return x;
	}

	/** Whether the user lets this extension have the permissions it declares (asked once per package); null: none granted */
	interface Approver { boolean approve(OStack st, ThirdPartyExtension x); }
	/** The desktop's dialog, hz's command line options; the web player's grants them (the page's author chose the extension) */
	static volatile Approver approver;

	// ---- the extensions of a stack, loaded

	/** An extension at work for a stack: its script as a stack in memory and the words it gives */
	static final class Loaded {
		final ThirdPartyExtension x;
		final OStack owner, library;
		final Set<String> commands = new HashSet<>(), functions = new HashSet<>();
		/** Its permissions were approved (none declared: nothing to approve, nothing granted) */
		final boolean approved;
		final String requester;
		Extensions.Module module;
		Loaded(ThirdPartyExtension x, OStack owner, boolean approved) {
			this.x = x; this.owner = owner; this.approved = approved;
			requester = International.t("Extension {0}", x.name) + " (" + x.id + ")";
			library = new OStack();
			library.name = x.name;
			library.rsrc = new Rsrc(library);
			library.setScript(x.scriptText());
			library.changed = false;
			handlerWords(x, library.scriptList, commands, functions);
		}
	}
	/** The words an extension gives: the handlers of its script its manifest lists (all when it lists none), not HyperCard's
	 *  own messages, no command in place of a built-in one */
	private static void handlerWords(ThirdPartyExtension x, List<String> script, Set<String> commands, Set<String> functions) {
		Set<String> words = new HashSet<>(x.words);
		for (String line : script) {
			String t = line.trim();
			String lower = t.toLowerCase(Locale.ROOT);
			boolean on = lower.startsWith("on "), fn = lower.startsWith("function ");
			if (!on && !fn) continue;
			String rest = t.substring(on ? 3 : 9).trim();
			int end = 0;
			while (end < rest.length() && (Character.isLetterOrDigit(rest.charAt(end)) || rest.charAt(end) == '_')) end++;
			String name = rest.substring(0, end).toLowerCase(Locale.ROOT);
			if (name.isEmpty() || !(words.isEmpty() || words.contains(name))) continue;
			if (TUtil.isSystemMessage(name)) continue;                    // (no hooks into HyperCard's own messages)
			if (on && TTalk.commandSet != null && TTalk.commandSet.contains(name)) continue; // (nor in place of a command)
			(on ? commands : functions).add(name);
		}
	}

	/**
	 * The words a stack's third-party extensions give, for the Script Editor's checks (ScriptLint): [0] commands, [1] functions.
	 * Those loaded already; a declared one not loaded yet is read from its package without loading it (no permission asked
	 * for, no script set up). One that cannot be found gives none: its run says why.
	 */
	static Set<String>[] words(OStack st) {
		@SuppressWarnings("unchecked")
		Set<String>[] out = new Set[] { new HashSet<String>(), new HashSet<String>() };
		if (st == null || declared(st).isEmpty()) return out;
		StackSet s = sets.get(st);
		if (s != null && s.key.equals(setKey(st))) {
			for (Loaded l : List.copyOf(s.loaded)) { out[0].addAll(l.commands); out[1].addAll(l.functions); }
			return out;
		}
		Map<String,Locked> locks = locks(st);
		for (Declared d : declared(st)) {
			try {
				ThirdPartyExtension x = resolver.find(st, d, locks.get(d.id));
				if (x != null) handlerWords(x, java.util.Arrays.asList(x.scriptText().replace('\r', '\n').split("\n")), out[0], out[1]);
			} catch (IOException | RuntimeException e) {
				// (not found or not the locked one: the run reports it)
			}
		}
		return out;
	}
	/** What was loaded for a stack, for its declarations as they were then */
	private static final class StackSet {
		final String key;
		final List<Loaded> loaded = new ArrayList<>();
		final List<String> problems = new ArrayList<>();
		StackSet(String key) { this.key = key; }
	}
	/** (a Loaded refers to its stack: PerStack) */
	private static final PerStack<StackSet> sets = new PerStack<>();

	/** Loads them again at the next use (the declarations or the store changed) */
	static void forget(OStack st) { sets.remove(st); }
	/** Whether o is the library stack of an extension loaded for this stack (none is loaded to find out) */
	static boolean isLibraryOf(OObject o, OStack st) {
		StackSet s = sets.get(st);
		if (s != null) for (Loaded l : List.copyOf(s.loaded)) if (l.library == o) return true;
		return false;
	}
	static void forgetAll() { sets.clear(); }

	/** What a stack's loaded set was made for: its declarations and locks */
	private static String setKey(OStack st) { return String.join(",", st.extensions) + "|" + String.join(",", st.extensionLock); }
	private static StackSet set(OStack st) {
		String key = setKey(st);
		StackSet s = sets.get(st);
		if (s != null && s.key.equals(key)) return s;
		s = new StackSet(key);
		Map<String,Locked> locks = locks(st);
		for (Declared d : declared(st)) {
			try {
				ThirdPartyExtension x = resolver.find(st, d, locks.get(d.id));
				if (x == null) { s.problems.add(International.t("The extension {0} ({1}) that this stack uses is not installed.", d.id, d.range)); continue; }
				if (x.api > ThirdPartyExtension.API) { s.problems.add(International.t("The extension {0} {1} needs a newer HyperZebra (extension API {2}).", x.id, x.version, x.api)); continue; }
				Approver a = approver;
				boolean approved = !x.permissions.isEmpty() && a != null && a.approve(st, x);
				s.loaded.add(new Loaded(x, st, approved));
			} catch (IOException | RuntimeException e) {
				s.problems.add(International.t("The extension {0} cannot be loaded: {1}", d.id, String.valueOf(e.getMessage())));
			}
		}
		for (String p : s.problems) System.err.println("[extensions] " + p);
		sets.put(st, s);
		return s;
	}
	/** The extensions at work for a stack (loaded now if need be) */
	static List<Loaded> loaded(OStack st) { return st == null || declared(st).isEmpty() ? List.of() : List.copyOf(set(st).loaded); }
	/** What went wrong loading a stack's extensions (not installed, a lock that does not match…) */
	static List<String> problems(OStack st) { return st == null || declared(st).isEmpty() ? List.of() : List.copyOf(set(st).problems); }

	// ---- the words at work

	private static final ThreadLocal<ArrayDeque<Loaded>> running = ThreadLocal.withInitial(ArrayDeque::new);
	/** The messages being handed to an extension now (so that one it passes goes on to HyperTalk, not back to it) */
	private static final ThreadLocal<Set<String>> dispatching = ThreadLocal.withInitial(HashSet::new);

	/** Runs as if the extension's handler were running (tests; the Sandbox's questions in its name) */
	static <T> T runningAs(Loaded l, java.util.function.Supplier<T> work) {
		ArrayDeque<Loaded> r = running.get();
		r.push(l);
		try { return work.get(); } finally { r.pop(); }
	}
	/** The extension whose handler runs on this thread, or null */
	static Loaded running() { ArrayDeque<Loaded> r = running.get(); return r.isEmpty() ? null : r.peek(); }
	/** The Sandbox's requester while an extension's handler runs, else null */
	static String runningRequester() { Loaded l = running(); return l == null ? null : l.requester; }
	/**
	 * Whether the extension running now may ask for this (ThirdPartyExtension.PERMISSIONS; host for network): null when no
	 * extension runs (the stack asks, as before). It may only if its manifest declares it and the user approved.
	 */
	static Boolean permits(String permission, String host) {
		Loaded l = running();
		if (l == null) return null;
		boolean ok = l.approved && l.x.permits(permission, host);
		if (!ok) System.err.println("[extensions] refused: " + l.x.id + " " + permission + (host == null ? "" : " " + host) + (l.x.permits(permission, host) ? " (not approved)" : " (not declared)"));
		return ok;
	}

	/** The stacks whose extensions a message may reach: the running extension's stack, the current one and the stacks it uses
	 *  (a library stack that declares its own) */
	private static List<OStack> stacks() {
		List<OStack> out = new ArrayList<>(4);
		Loaded r = running();
		if (r != null) out.add(r.owner);
		OStack current = HZ.stack();
		if (current != null && !out.contains(current)) out.add(current);
		if (current != null && current.usingStacks != null)
			for (OStack u : new ArrayList<>(current.usingStacks)) if (u != null && !out.contains(u) && !u.extensions.isEmpty()) out.add(u);
		return out;
	}
	/** The extension that takes this message, or null */
	static Loaded owner(String message, boolean isFunc) {
		String m = message.toLowerCase(Locale.ROOT);
		for (OStack st : stacks()) {
			if (declared(st).isEmpty()) continue;
			for (Loaded l : set(st).loaded)
				if ((isFunc ? l.functions : l.commands).contains(m) && !dispatching.get().contains(l.x.id + "\0" + m + "\0" + isFunc)) return l;
		}
		return null;
	}
	/** Whether a stack the message may reach declares an extension that could not be loaded: a note for "cannot understand" */
	static String missingNote() {
		for (OStack st : stacks()) { List<String> p = problems(st); if (!p.isEmpty()) return p.get(0); }
		return null;
	}

	/** Runs the extension's handler of the message (me: the extension; the target stays the caller's) */
	static Result call(Loaded l, String message, String[] params, OObject target, MemoryData memData, boolean isFunc) throws xTalkException {
		String key = l.x.id + "\0" + message.toLowerCase(Locale.ROOT) + "\0" + isFunc;
		ArrayDeque<Loaded> r = running.get();
		boolean added = dispatching.get().add(key);
		r.push(l);
		try {
			Result result = new Result();
			result.ret = 1;
			return TTalk.talk.ReceiveMessage(message, params == null ? new String[0] : params, l.library, target, memData, result, isFunc, false, false, 0);
		} finally {
			r.pop();
			if (added) dispatching.get().remove(key);
		}
	}

	// ---- words for the extensions' own scripts

	/** moduleCall / moduleText / extensionFile: only inside an extension's handler; null: not one of them */
	static String ownFunction(String lowerName, String[] params) throws xTalkException {
		if (!lowerName.equals("modulecall") && !lowerName.equals("moduletext") && !lowerName.equals("extensionfile")) return null;
		Loaded l = running();
		if (l == null) return null;
		if (lowerName.equals("extensionfile")) {
			if (params == null || params.length < 1) throw new xTalkException("extensionFile needs the path of a file of the extension");
			byte[] b = l.x.files.get(params[0]);
			if (b == null || !ThirdPartyExtension.safePath(params[0])) throw new xTalkException("The extension has no file {0}", params[0]);
			return new String(b, StandardCharsets.UTF_8);
		}
		if (params == null || params.length < 1) throw new xTalkException("{0} needs the name of a function of the module", lowerName.equals("modulecall") ? "moduleCall" : "moduleText");
		Extensions.Module m = module(l);
		int f = m.function(params[0]);
		if (f < 0) throw new xTalkException("The module of {0} has no function {1}", l.x.name, params[0]);
		try {
			if (lowerName.equals("modulecall")) {
				double[] args = new double[params.length - 1];
				for (int i = 1; i < params.length; i++) {
					try { args[i - 1] = Double.parseDouble(params[i].trim()); }
					catch (NumberFormatException e) { throw new xTalkException("moduleCall takes numbers: {0}", params[i]); }
				}
				return number(m.call(f, args));
			}
			// moduleText(name, text): the text in the module's memory (hz_alloc), its function (address, length) gives the address
			// of its answer and hz_result_length its length
			int alloc = m.function("hz_alloc"), length = m.function("hz_result_length");
			if (alloc < 0 || length < 0) throw new xTalkException("The module of {0} has no hz_alloc or hz_result_length for moduleText", l.x.name);
			byte[] in = (params.length > 1 ? params[1] : "").getBytes(StandardCharsets.UTF_8);
			int at = (int) m.call(alloc, Math.max(1, in.length));
			m.write(at, in);
			int out = (int) m.call(f, at, in.length);
			int n = (int) m.call(length);
			return n <= 0 ? "" : new String(m.read(out, n), StandardCharsets.UTF_8);
		} catch (xTalkException e) {
			throw e;
		} catch (RuntimeException e) {
			throw new xTalkException("The module of {0} stopped: {1}", l.x.name, String.valueOf(e.getMessage()));
		}
	}
	private static Extensions.Module module(Loaded l) throws xTalkException {
		if (l.module != null) return l.module;
		byte[] wasm = l.x.moduleBytes();
		if (wasm == null) throw new xTalkException("{0} has no module", l.x.name);
		Extensions.BytesLoader b = Extensions.bytesLoader;
		if (b == null) throw new xTalkException("This copy of HyperZebra cannot run the module of {0}", l.x.name);
		try { l.module = b.load(l.x.key(), wasm); }
		catch (IOException | RuntimeException e) { throw new xTalkException("The module of {0} cannot be started: {1}", l.x.name, String.valueOf(e.getMessage())); }
		return l.module;
	}
	private static String number(double d) {
		if (Double.isNaN(d)) return "";
		if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
		return Double.toString(d);
	}
}
