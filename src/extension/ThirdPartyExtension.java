import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * An extension made by someone other than HyperZebra (EXTENSIONS-ja.md, EXTENSION-AUTHORING-ja.md): a package of files
 * (an .hzext file is a ZIP of them; a stack that carries one has them in its _extensions/&lt;id&gt;/ folder):
 * <ul>
 * <li>hzext.json, the manifest: id (publisher.name, lower case, with a dot: the official ones have none), name, version
 *     (major.minor.patch), api (the extension API it was made for, {@link #API}), the HyperTalk words it gives the stacks
 *     that declare it, the permissions it needs (what of this computer its handlers may ask the Sandbox for), publisher,
 *     description, license, homepage;
 * <li>its script (script.hts): HyperTalk handlers. The words are handlers there; the others are its own helpers;
 * <li>optionally a WebAssembly module (module.wasm) without imports: pure computation its handlers call (moduleCall);
 * <li>hzext.sig, the publisher's Ed25519 signature of the others (ExtensionStore), and any other files (LICENSE…).
 * </ul>
 * This class is core code (the web player reads a stack's embedded packages): reading and checking the manifest, versions and
 * ranges. Digests, signatures, the store and the registries are the desktop's (ExtensionStore).
 */
final class ThirdPartyExtension {
	/** The extension API this HyperZebra speaks: what the words of an extension's script may use (moduleCall, extensionFile…) */
	static final int API = 1;
	static final String MANIFEST = "hzext.json", SIGNATURE = "hzext.sig", DEFAULT_SCRIPT = "script.hts";
	/** The folder of a stack (beside _stack.xml) that holds the packages it carries, one folder each by id */
	static final String EMBEDDED_FOLDER = "_extensions";
	/** What an extension may ask for. network may name its hosts (network:api.example.com); without, any host */
	static final List<String> PERMISSIONS = List.of("files.read", "files.write", "network", "programs", "browser", "microphone", "stacks");

	final String id, name, version, description, publisher, license, homepage, script, module;
	final int api;
	final List<String> words, permissions;
	/** The words as the manifest spells them (titleCase), for showing */
	final List<String> wordNames;
	/** Every file of the package by its path (the manifest and the signature too) */
	final Map<String,byte[]> files;
	/** "sha256:…" of its files (ExtensionStore.digest), when the one who read it worked it out; null otherwise */
	String digest;
	/** The publisher's key that signed it ("ed25519:…"), null when it is not signed or not checked */
	String signedBy;
	/** Where it was read from, for messages (the stack's _extensions folder, the store) */
	String source = "";

	private ThirdPartyExtension(Map<String,Object> m, Map<String,byte[]> files) throws IOException {
		this.files = Collections.unmodifiableMap(new TreeMap<>(files));
		id = lower(HzJson.text(m, "id"));
		if (!validId(id)) throw new IOException("The extension's id \"" + id + "\" is not publisher.name (lower case letters, digits and -, with a dot).");
		String v = HzJson.text(m, "version");
		if (parseVersion(v) == null) throw new IOException("The version \"" + v + "\" of " + id + " is not major.minor.patch.");
		version = v;
		name = or(HzJson.text(m, "name"), id);
		description = or(HzJson.text(m, "description"), "");
		publisher = or(HzJson.text(m, "publisher"), "");
		license = or(HzJson.text(m, "license"), "");
		homepage = or(HzJson.text(m, "homepage"), "");
		String a = HzJson.text(m, "api");
		int api0;
		try { api0 = a == null ? 1 : (int) Double.parseDouble(a); } catch (NumberFormatException e) { api0 = 1; }
		api = api0;
		script = or(HzJson.text(m, "script"), DEFAULT_SCRIPT);
		module = HzJson.text(m, "module");
		if (!files.containsKey(script)) throw new IOException(id + " has no script " + script + ".");
		if (module != null && !files.containsKey(module)) throw new IOException(id + " has no module " + module + ".");
		List<String> w = new ArrayList<>(), shown = new ArrayList<>();
		for (String s : HzJson.texts(m, "words")) {
			String l = lower(s.trim());
			if (!l.isEmpty() && validWord(l) && !w.contains(l)) { w.add(l); shown.add(s.trim()); }
		}
		words = Collections.unmodifiableList(w);
		wordNames = Collections.unmodifiableList(shown);
		List<String> p = new ArrayList<>();
		for (String s : HzJson.texts(m, "permissions")) {
			String l = s.trim();
			if (!validPermission(l)) throw new IOException(id + " asks for a permission HyperZebra does not know: " + l);
			if (!p.contains(l)) p.add(l);
		}
		permissions = Collections.unmodifiableList(p);
	}
	private static String or(String a, String b) { return a == null || a.isEmpty() ? b : a; }
	private static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }

	/** The package of these files (path → bytes) */
	static ThirdPartyExtension read(Map<String,byte[]> files) throws IOException {
		byte[] manifest = files.get(MANIFEST);
		if (manifest == null) throw new IOException("Not an extension package: it has no " + MANIFEST + ".");
		Map<String,Object> m;
		try { m = HzJson.object(new String(manifest, StandardCharsets.UTF_8)); }
		catch (IllegalArgumentException e) { throw new IOException(MANIFEST + ": " + e.getMessage()); }
		return new ThirdPartyExtension(m, files);
	}
	/** The files of an .hzext (ZIP); one top folder that holds the manifest is taken off */
	static Map<String,byte[]> unzip(byte[] zip) throws IOException {
		Map<String,byte[]> files = new TreeMap<>();
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
			for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
				if (e.isDirectory()) continue;
				String path = e.getName().replace('\\', '/');
				if (path.startsWith("__MACOSX/") || path.endsWith("/.DS_Store") || path.equals(".DS_Store")) continue;
				if (!safePath(path)) throw new IOException("The package has a file outside it: " + path);
				files.put(path, in.readAllBytes());
			}
		}
		if (!files.containsKey(MANIFEST)) {
			String top = null;
			for (String p : files.keySet()) if (p.endsWith("/" + MANIFEST) && p.indexOf('/') == p.length() - MANIFEST.length() - 1) top = p.substring(0, p.indexOf('/') + 1);
			if (top != null) {
				Map<String,byte[]> inner = new TreeMap<>();
				for (Map.Entry<String,byte[]> e : files.entrySet()) if (e.getKey().startsWith(top)) inner.put(e.getKey().substring(top.length()), e.getValue());
				files = inner;
			}
		}
		return files;
	}
	/** The files of a package's folder (an author's source folder, a stack's _extensions/&lt;id&gt;) */
	static Map<String,byte[]> folder(File dir) throws IOException {
		Map<String,byte[]> files = new TreeMap<>();
		collect(dir, "", files);
		return files;
	}
	private static void collect(File dir, String prefix, Map<String,byte[]> files) throws IOException {
		File[] list = dir.listFiles();
		if (list == null) return;
		for (File f : list) {
			String n = f.getName();
			if (n.startsWith(".")) continue; // .DS_Store, .git…
			if (f.isDirectory()) collect(f, prefix + n + "/", files);
			else try (java.io.InputStream in = new java.io.FileInputStream(f)) { files.put(prefix + n, in.readAllBytes()); } // (no File.toPath in the web player)
		}
	}
	/** A path inside the package: relative, no .. */
	static boolean safePath(String p) {
		if (p.isEmpty() || p.startsWith("/") || p.indexOf(':') >= 0) return false;
		for (String part : p.split("/")) if (part.equals("..") || part.isEmpty()) return false;
		return true;
	}

	String scriptText() {
		String s = new String(files.get(script), StandardCharsets.UTF_8);
		if (s.startsWith("﻿")) s = s.substring(1);
		return s.replace("\r\n", "\n").replace('\r', '\n');
	}
	byte[] moduleBytes() { return module == null ? null : files.get(module); }
	/** id@version */
	String key() { return id + "@" + version; }
	@Override public String toString() { return key(); }

	/** Whether its declared permissions let it ask for this (a permission of PERMISSIONS; host: for network, may be null) */
	boolean permits(String permission, String host) {
		for (String p : permissions) {
			if (p.equals(permission)) return true;
			if (permission.equals("files.read") && p.equals("files.write")) return true;
			if (permission.equals("network") && p.startsWith("network:") && host != null && hostMatches(p.substring(8), host)) return true;
		}
		return false;
	}
	private static boolean hostMatches(String list, String host) {
		String h = host.toLowerCase(Locale.ROOT);
		for (String one : list.split(",")) {
			String o = one.trim().toLowerCase(Locale.ROOT);
			if (o.isEmpty()) continue;
			if (h.equals(o)) return true;
			if (o.startsWith("*.") && h.endsWith(o.substring(1))) return true;
		}
		return false;
	}

	// ---- ids, words, permissions

	/** publisher.name: lower-case letters, digits and -, at least one dot, 3-64 characters (the official ones have no dot) */
	static boolean validId(String id) {
		if (id == null || id.length() < 3 || id.length() > 64 || id.indexOf('.') < 0) return false;
		for (String part : id.split("\\.", -1)) {
			if (part.isEmpty() || part.charAt(0) == '-') return false;
			for (int i = 0; i < part.length(); i++) {
				char c = part.charAt(i);
				if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-')) return false;
			}
		}
		return true;
	}
	/** A HyperTalk name: a letter, then letters, digits and _ */
	static boolean validWord(String w) {
		if (w.isEmpty() || !(w.charAt(0) >= 'a' && w.charAt(0) <= 'z')) return false;
		for (int i = 0; i < w.length(); i++) {
			char c = w.charAt(i);
			if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_')) return false;
		}
		return true;
	}
	static boolean validPermission(String p) {
		if (PERMISSIONS.contains(p)) return true;
		if (!p.startsWith("network:") || p.length() <= 8) return false;
		for (String h : p.substring(8).split(",")) {
			String t = h.trim();
			if (t.isEmpty()) return false;
			for (int i = 0; i < t.length(); i++) {
				char c = t.charAt(i);
				if (!(Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '*' || c == ':')) return false;
			}
		}
		return true;
	}

	// ---- versions and ranges

	/** major, minor, patch, and 1 for a release / 0 for a pre-release (1.0.0-beta < 1.0.0); null if not one */
	static int[] parseVersion(String v) {
		if (v == null) return null;
		String core = v, pre = null;
		int dash = v.indexOf('-');
		if (dash >= 0) { core = v.substring(0, dash); pre = v.substring(dash + 1); if (pre.isEmpty()) return null; }
		int plus = core.indexOf('+');
		if (plus >= 0) core = core.substring(0, plus);
		String[] p = core.split("\\.", -1);
		if (p.length != 3) return null;
		int[] out = new int[4];
		for (int i = 0; i < 3; i++) {
			if (p[i].isEmpty() || p[i].length() > 9) return null;
			for (int k = 0; k < p[i].length(); k++) if (p[i].charAt(k) < '0' || p[i].charAt(k) > '9') return null;
			out[i] = Integer.parseInt(p[i]);
		}
		out[3] = pre == null ? 1 : 0;
		return out;
	}
	static int compare(String a, String b) {
		int[] x = parseVersion(a), y = parseVersion(b);
		if (x == null || y == null) return x == null ? (y == null ? 0 : -1) : 1;
		for (int i = 0; i < 4; i++) if (x[i] != y[i]) return Integer.compare(x[i], y[i]);
		return a.compareTo(b); // two pre-releases
	}
	/**
	 * Whether a version is in a range: * or empty (any), 1.2.3 (that one), ^1.2 / ^1.2.3 (the same major version, at least
	 * that: 1.x for 1 and up, 0.2.x for ^0.2), ~1.2 / ~1.2.3 (the same minor version), &gt;=1.2 (that or later), 1 / 1.2 (any 1.x /
	 * 1.2.x). A pre-release is in a range only when the range names it.
	 */
	static boolean matches(String version, String range) {
		int[] v = parseVersion(version);
		if (v == null) return false;
		String r = range == null ? "" : range.trim();
		if (r.isEmpty() || r.equals("*")) return v[3] == 1;
		if (r.startsWith(">=")) { int[] lo = loose(r.substring(2).trim()); return lo != null && v[3] == 1 && atLeast(v, lo); }
		char op = r.charAt(0);
		if (op == '^' || op == '~') {
			int[] lo = loose(r.substring(1));
			if (lo == null) return false;
			if (v[3] == 0 && !version.equals(r.substring(1))) return false;
			if (!atLeast(v, lo)) return false;
			if (op == '~') return v[0] == lo[0] && v[1] == lo[1];
			if (lo[0] > 0 || lo[4] < 2) return v[0] == lo[0];
			if (lo[1] > 0 || lo[4] < 3) return v[0] == 0 && v[1] == lo[1];
			return v[0] == 0 && v[1] == 0 && v[2] == lo[2];
		}
		if (parseVersion(r) != null) return version.equals(r);
		int[] lo = loose(r);
		if (lo == null || v[3] == 0) return false;
		if (lo[4] >= 1 && v[0] != lo[0]) return false;
		if (lo[4] >= 2 && v[1] != lo[1]) return false;
		if (lo[4] >= 3 && v[2] != lo[2]) return false;
		return true;
	}
	/** 1 / 1.2 / 1.2.3 (x for a part: missing): major, minor, patch, release, how many parts were given */
	private static int[] loose(String s) {
		int dash = s.indexOf('-');
		String core = dash >= 0 ? s.substring(0, dash) : s;
		String[] p = core.split("\\.", -1);
		if (p.length < 1 || p.length > 3) return null;
		int[] out = new int[5];
		int given = 0;
		for (int i = 0; i < p.length; i++) {
			if (p[i].equals("x") || p[i].equals("*")) break;
			if (p[i].isEmpty() || p[i].length() > 9) return null;
			for (int k = 0; k < p[i].length(); k++) if (p[i].charAt(k) < '0' || p[i].charAt(k) > '9') return null;
			out[i] = Integer.parseInt(p[i]);
			given++;
		}
		out[3] = dash >= 0 ? 0 : 1;
		out[4] = given;
		return out;
	}
	private static boolean atLeast(int[] v, int[] lo) {
		for (int i = 0; i < 3; i++) if (v[i] != lo[i]) return v[i] > lo[i];
		return v[3] >= lo[3];
	}
	static boolean validRange(String r) {
		if (r == null) return false;
		String t = r.trim();
		if (t.isEmpty() || t.equals("*")) return true;
		if (t.startsWith(">=")) return loose(t.substring(2).trim()) != null;
		if (t.charAt(0) == '^' || t.charAt(0) == '~') return loose(t.substring(1)) != null;
		return parseVersion(t) != null || loose(t) != null;
	}
}
