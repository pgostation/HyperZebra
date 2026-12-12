import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Third-party extensions on the desktop and in hz (EXTENSIONS-ja.md, EXTENSION-AUTHORING-ja.md): the store in HyperZebra HD,
 * digests, signatures, registries, the lock, carrying a package in a stack, and the user's approval of permissions.
 *
 * <ul>
 * <li>The store: HyperZebra HD/Stack Extensions/packages/&lt;id&gt;/&lt;version&gt;.hzext, as installed. Hosted code never
 *     touches the folder (Sandbox: HyperZebra's own).
 * <li>Digest: sha256 of the list "path\nsha256 of the file\n" of its files in order, the signature left out: the same for an .hzext
 *     and for the folder a stack carries, however they were zipped.
 * <li>Signature (hzext.sig): {"key": "ed25519:&lt;X.509, base64&gt;", "digest": …, "signature": &lt;Ed25519 of the digest's text&gt;}.
 *     A wrong one is refused. The first key an id was installed with is kept (publishers.properties): a package of that id
 *     signed by another key, or not signed, is refused until the user removes the old one. Keys the user trusts
 *     (trusted-keys.txt) are shown as such.
 * <li>Registries (registries.txt, one URL a line): an index.json ({"format": 1, "extensions": [{id, name, publisher,
 *     description, key, versions: [{version, url, digest, api, permissions}]}]}); a download must have the index's digest and
 *     key.
 * <li>Approvals (approved.properties): digest → the permissions the user allowed for that exact package.
 * </ul>
 */
final class ExtensionStore {
	private ExtensionStore() {}

	static File folder() { return new File(AppPaths.stateDirectory(), "Stack Extensions"); }
	private static File packages() { return new File(folder(), "packages"); }
	private static File file(String name) { return new File(folder(), name); }

	/** The desktop and hz: packages come from the stack and from the store, checked against the lock */
	static synchronized void install(StackExtensions.Approver approver) {
		StackExtensions.resolver = ExtensionStore::resolve;
		if (approver != null) StackExtensions.approver = approver;
	}

	// ---- digests and signatures

	static String digest(Map<String,byte[]> files) {
		try {
			MessageDigest all = MessageDigest.getInstance("SHA-256");
			for (Map.Entry<String,byte[]> e : new TreeMap<>(files).entrySet()) {
				if (e.getKey().equals(ThirdPartyExtension.SIGNATURE)) continue;
				all.update((e.getKey() + "\n" + hex(MessageDigest.getInstance("SHA-256").digest(e.getValue())) + "\n").getBytes(StandardCharsets.UTF_8));
			}
			return "sha256:" + hex(all.digest());
		} catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
	}
	static String hex(byte[] b) {
		StringBuilder s = new StringBuilder(b.length * 2);
		for (byte x : b) { s.append(Character.forDigit((x >> 4) & 15, 16)); s.append(Character.forDigit(x & 15, 16)); }
		return s.toString();
	}
	/** A key as written in signatures, indexes and trusted-keys.txt */
	static String keyText(PublicKey k) { return "ed25519:" + Base64.getEncoder().encodeToString(k.getEncoded()); }
	static PublicKey publicKey(String text) throws GeneralSecurityException {
		if (text == null || !text.startsWith("ed25519:")) throw new GeneralSecurityException("not an ed25519 key");
		return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(text.substring(8).trim())));
	}
	/** Short form of a key to show (16 hex digits of its sha256) */
	static String fingerprint(String key) {
		if (key == null) return "";
		try { String h = hex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8))); return h.substring(0, 4) + " " + h.substring(4, 8) + " " + h.substring(8, 12) + " " + h.substring(12, 16); }
		catch (GeneralSecurityException e) { return key; }
	}

	/** A new publisher key: the private key written to privateFile (keep it secret), the public key's text returned */
	static String keygen(File privateFile) throws IOException {
		try {
			KeyPair kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
			String pub = keyText(kp.getPublic());
			String text = "# HyperZebra extension signing key (keep this file secret)\n# public " + pub + "\n"
				+ Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded()) + "\n";
			if (privateFile.getParentFile() != null) privateFile.getParentFile().mkdirs();
			Files.write(privateFile.toPath(), text.getBytes(StandardCharsets.UTF_8));
			try { Files.setPosixFilePermissions(privateFile.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException | IOException ignored) {}
			return pub;
		} catch (GeneralSecurityException e) { throw new IOException(e.getMessage(), e); }
	}
	private static String[] readKey(File privateFile) throws IOException {
		String pub = null, priv = null;
		for (String line : Files.readAllLines(privateFile.toPath(), StandardCharsets.UTF_8)) {
			String t = line.trim();
			if (t.startsWith("# public ")) pub = t.substring(9).trim();
			else if (!t.isEmpty() && !t.startsWith("#")) priv = t;
		}
		if (pub == null || priv == null) throw new IOException(privateFile + " is not a key made by hz ext keygen.");
		return new String[] {pub, priv};
	}
	/** The signature file for these files */
	static byte[] sign(Map<String,byte[]> files, File privateFile) throws IOException {
		String[] k = readKey(privateFile);
		try {
			PrivateKey key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(k[1])));
			String digest = digest(files);
			Signature s = Signature.getInstance("Ed25519");
			s.initSign(key);
			s.update(digest.getBytes(StandardCharsets.UTF_8));
			Map<String,Object> sig = new LinkedHashMap<>();
			sig.put("key", k[0]);
			sig.put("digest", digest);
			sig.put("signature", Base64.getEncoder().encodeToString(s.sign()));
			return (HzJson.write(sig, true) + "\n").getBytes(StandardCharsets.UTF_8);
		} catch (GeneralSecurityException | IllegalArgumentException e) { throw new IOException("Cannot sign: " + e.getMessage(), e); }
	}
	/** Works out the digest and checks the signature, if any: x.digest, x.signedBy. A wrong signature is an IOException */
	static ThirdPartyExtension verify(ThirdPartyExtension x) throws IOException {
		x.digest = digest(x.files);
		byte[] sig = x.files.get(ThirdPartyExtension.SIGNATURE);
		x.signedBy = null;
		if (sig == null) return x;
		try {
			Map<String,Object> m = HzJson.object(new String(sig, StandardCharsets.UTF_8));
			String key = HzJson.text(m, "key"), digest = HzJson.text(m, "digest"), signature = HzJson.text(m, "signature");
			if (!x.digest.equals(digest)) throw new IOException(x.key() + ": its files are not the ones that were signed.");
			Signature s = Signature.getInstance("Ed25519");
			s.initVerify(publicKey(key));
			s.update(digest.getBytes(StandardCharsets.UTF_8));
			if (signature == null || !s.verify(Base64.getDecoder().decode(signature))) throw new IOException(x.key() + ": the signature does not match.");
			x.signedBy = key;
			return x;
		} catch (GeneralSecurityException | IllegalArgumentException e) {
			throw new IOException(x.key() + ": the signature cannot be read: " + e.getMessage());
		}
	}

	// ---- packing (authors)

	/** An .hzext of an author's folder (manifest checked), signed with the key when one is given; the package returned */
	static ThirdPartyExtension pack(File dir, File out, File privateKey) throws IOException {
		Map<String,byte[]> files = ThirdPartyExtension.folder(dir);
		files.remove(ThirdPartyExtension.SIGNATURE);
		ThirdPartyExtension.read(files); // (checks the manifest, the script and the module are there)
		if (privateKey != null) files.put(ThirdPartyExtension.SIGNATURE, sign(files, privateKey));
		byte[] zip = zip(files);
		if (out.getParentFile() != null) out.getParentFile().mkdirs();
		Files.write(out.toPath(), zip);
		return verify(ThirdPartyExtension.read(files));
	}
	/** The same bytes for the same files: entries in order, no times */
	static byte[] zip(Map<String,byte[]> files) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream z = new ZipOutputStream(bytes)) {
			for (Map.Entry<String,byte[]> e : new TreeMap<>(files).entrySet()) {
				ZipEntry entry = new ZipEntry(e.getKey());
				entry.setTime(315532800000L); // 1980-01-01, the earliest a ZIP keeps
				z.putNextEntry(entry);
				z.write(e.getValue());
				z.closeEntry();
			}
		}
		return bytes.toByteArray();
	}
	static ThirdPartyExtension readFile(File f) throws IOException {
		ThirdPartyExtension x = f.isDirectory() ? ThirdPartyExtension.read(ThirdPartyExtension.folder(f)) : ThirdPartyExtension.read(ThirdPartyExtension.unzip(Files.readAllBytes(f.toPath())));
		x.source = f.getPath();
		return verify(x);
	}

	// ---- the store

	private static Properties props(String name) {
		Properties p = new Properties();
		File f = file(name);
		if (f.isFile()) try (java.io.Reader r = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) { p.load(r); } catch (IOException e) { System.err.println("[extensions] " + f + ": " + e.getMessage()); }
		return p;
	}
	private static void save(String name, Properties p) throws IOException {
		folder().mkdirs();
		File f = file(name), tmp = new File(f.getPath() + ".tmp");
		try (java.io.Writer w = Files.newBufferedWriter(tmp.toPath(), StandardCharsets.UTF_8)) { p.store(w, "HyperZebra third-party extensions"); }
		Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
	}

	/** The key an id was first installed with (it must stay), or null */
	static String pinnedKey(String id) { return props("publishers.properties").getProperty(id); }
	/** Whether the user trusts this publisher key (trusted-keys.txt) */
	static boolean trustedKey(String key) {
		if (key == null) return false;
		File f = file("trusted-keys.txt");
		if (!f.isFile()) return false;
		try { for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) { String t = line.trim(); if (t.startsWith(key)) return true; } }
		catch (IOException ignored) {}
		return false;
	}
	static void trustKey(String key, String name) throws IOException {
		if (trustedKey(key)) return;
		folder().mkdirs();
		Files.write(file("trusted-keys.txt").toPath(), (key + (name == null || name.isEmpty() ? "" : " " + name) + "\n").getBytes(StandardCharsets.UTF_8),
			java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
	}
	/** What is known of who made it: a trusted publisher, a signed package, not signed */
	static String trustText(ThirdPartyExtension x) {
		if (x.signedBy == null) return International.t("Not signed");
		return (trustedKey(x.signedBy) ? International.t("Signed by a publisher you trust") : International.t("Signed (publisher key {0})", fingerprint(x.signedBy)));
	}

	/** Puts a package in the store (checked: its signature and the key its id was first installed with); the package returned */
	static synchronized ThirdPartyExtension installPackage(byte[] hzext, String source) throws IOException {
		ThirdPartyExtension x = ThirdPartyExtension.read(ThirdPartyExtension.unzip(hzext));
		x.source = source;
		verify(x);
		String pinned = pinnedKey(x.id);
		if (pinned != null && !pinned.equals(x.signedBy))
			throw new IOException(x.signedBy == null
				? International.t("{0} was installed signed by its publisher; this package is not signed. Remove the installed one first if you trust it.", x.id)
				: International.t("{0} was installed signed by another publisher key ({1}); this one is signed by {2}. Remove the installed one first if you trust it.", x.id, fingerprint(pinned), fingerprint(x.signedBy)));
		File dir = new File(packages(), x.id);
		dir.mkdirs();
		File out = new File(dir, x.version + ".hzext"), tmp = new File(dir, x.version + ".hzext.tmp");
		Files.write(tmp.toPath(), zip(x.files));
		Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
		if (pinned == null && x.signedBy != null) { Properties p = props("publishers.properties"); p.setProperty(x.id, x.signedBy); save("publishers.properties", p); }
		x.source = out.getPath();
		cache.clear();
		StackExtensions.forgetAll();
		return x;
	}
	static ThirdPartyExtension installFile(File f) throws IOException {
		if (f.isDirectory()) return installPackage(zip(ThirdPartyExtension.folder(f)), f.getPath());
		return installPackage(Files.readAllBytes(f.toPath()), f.getPath());
	}
	/** Removes one version (null: all of them, and the key its id was pinned to) */
	static synchronized void remove(String id, String version) throws IOException {
		File dir = new File(packages(), id);
		if (version != null) Files.deleteIfExists(new File(dir, version + ".hzext").toPath());
		File[] left = dir.listFiles((d, n) -> n.endsWith(".hzext"));
		if (version == null || left == null || left.length == 0) {
			if (left != null) for (File f : left) Files.deleteIfExists(f.toPath());
			Files.deleteIfExists(dir.toPath());
			Properties p = props("publishers.properties");
			if (p.remove(id) != null) save("publishers.properties", p);
		}
		cache.clear();
		StackExtensions.forgetAll();
	}

	private static final Map<String,ThirdPartyExtension> cache = new java.util.concurrent.ConcurrentHashMap<>();
	private static ThirdPartyExtension stored(File f) throws IOException {
		String key = f.getPath() + "\0" + f.lastModified() + "\0" + f.length();
		ThirdPartyExtension x = cache.get(key);
		if (x == null) { x = readFile(f); cache.put(key, x); }
		return x;
	}
	/** Everything in the store, by id then version */
	static List<ThirdPartyExtension> installed() {
		List<ThirdPartyExtension> out = new ArrayList<>();
		File[] ids = packages().listFiles(File::isDirectory);
		if (ids == null) return out;
		java.util.Arrays.sort(ids);
		for (File d : ids) for (String v : versions(d.getName())) {
			try { out.add(stored(new File(d, v + ".hzext"))); } catch (IOException e) { System.err.println("[extensions] " + d.getName() + " " + v + ": " + e.getMessage()); }
		}
		return out;
	}
	/** The versions of an id in the store, oldest first */
	static List<String> versions(String id) {
		List<String> out = new ArrayList<>();
		String[] names = new File(packages(), id).list((d, n) -> n.endsWith(".hzext"));
		if (names != null) for (String n : names) { String v = n.substring(0, n.length() - 6); if (ThirdPartyExtension.parseVersion(v) != null) out.add(v); }
		out.sort(ThirdPartyExtension::compare);
		return out;
	}
	/** The newest version of the store in the range, or null */
	static ThirdPartyExtension best(String id, String range) throws IOException {
		List<String> vs = versions(id);
		for (int i = vs.size() - 1; i >= 0; i--) if (ThirdPartyExtension.matches(vs.get(i), range)) return stored(new File(new File(packages(), id), vs.get(i) + ".hzext"));
		return null;
	}
	static ThirdPartyExtension exact(String id, String version) throws IOException {
		File f = new File(new File(packages(), id), version + ".hzext");
		return f.isFile() ? stored(f) : null;
	}

	/**
	 * The resolver: the package the stack carries (its lock, if any, must have its digest), else the store's - the locked
	 * version with the locked digest, or without a lock the newest in the range.
	 */
	static ThirdPartyExtension resolve(OStack st, StackExtensions.Declared d, StackExtensions.Locked lock) throws IOException {
		ThirdPartyExtension x = StackExtensions.embedded(st, d.id());
		if (x != null) {
			verify(x);
			if (lock != null && (!lock.version().equals(x.version) || lock.digest() != null && !lock.digest().equals(x.digest)))
				throw new IOException(International.t("The copy of {0} in the stack is not the one it was locked to ({1}).", d.id(), lock.version()));
			if (!ThirdPartyExtension.matches(x.version, d.range())) throw new IOException(d.id() + " " + x.version + " is not " + d.range() + ".");
			return x;
		}
		if (lock != null) {
			x = exact(d.id(), lock.version());
			if (x == null) return null;
			if (lock.digest() != null && !lock.digest().equals(x.digest))
				throw new IOException(International.t("The installed {0} {1} is not the one the stack was locked to (its files differ).", d.id(), lock.version()));
			return x;
		}
		return best(d.id(), d.range());
	}

	/** Declares the package in the stack and locks it; with carry, the stack carries its files (_extensions/&lt;id&gt;) */
	static void addTo(OStack st, ThirdPartyExtension x, String range, boolean carry) throws IOException {
		if (range == null || range.isEmpty()) range = "^" + x.version;
		if (!ThirdPartyExtension.matches(x.version, range)) throw new IOException(x.key() + " is not " + range + ".");
		if (x.digest == null) verify(x);
		if (carry) carry(st, x);
		StackExtensions.declare(st, x.id, range);
		StackExtensions.lock(st, x);
	}
	/** Writes the package's files into the stack's _extensions/&lt;id&gt; (what was there goes) */
	static void carry(OStack st, ThirdPartyExtension x) throws IOException {
		File folder = StackExtensions.folderOf(st);
		if (folder == null) throw new IOException(International.t("Save the stack first: it has no folder to carry the extension in."));
		File dir = new File(new File(folder, ThirdPartyExtension.EMBEDDED_FOLDER), x.id);
		deleteTree(dir);
		for (Map.Entry<String,byte[]> e : x.files.entrySet()) {
			File f = new File(dir, e.getKey());
			f.getParentFile().mkdirs();
			Files.write(f.toPath(), e.getValue());
		}
		st.changed = true;
		StackExtensions.forget(st);
	}
	/** The stack no longer carries it (the declaration stays: the store's is used) */
	static void uncarry(OStack st, String id) throws IOException {
		File folder = StackExtensions.folderOf(st);
		if (folder == null) return;
		File ext = new File(folder, ThirdPartyExtension.EMBEDDED_FOLDER);
		deleteTree(new File(ext, id));
		String[] left = ext.list();
		if (left != null && left.length == 0) Files.deleteIfExists(ext.toPath());
		StackExtensions.forget(st);
	}
	static boolean carries(OStack st, String id) {
		File folder = StackExtensions.folderOf(st);
		return folder != null && new File(new File(new File(folder, ThirdPartyExtension.EMBEDDED_FOLDER), id), ThirdPartyExtension.MANIFEST).isFile();
	}
	private static void deleteTree(File f) throws IOException {
		if (!f.exists()) return;
		File[] in = f.listFiles();
		if (in != null) for (File c : in) deleteTree(c);
		Files.deleteIfExists(f.toPath());
	}

	// ---- approvals

	static boolean approved(ThirdPartyExtension x) {
		if (x.digest == null) return false;
		String v = props("approved.properties").getProperty(x.digest);
		return v != null && v.equals(String.join(" ", x.permissions));
	}
	static void setApproved(ThirdPartyExtension x, boolean on) throws IOException {
		if (x.digest == null) verify(x);
		Properties p = props("approved.properties");
		if (on) p.setProperty(x.digest, String.join(" ", x.permissions)); else p.remove(x.digest);
		save("approved.properties", p);
		StackExtensions.forgetAll();
	}
	/** The permission in words, for the dialogs */
	static String describe(String permission) {
		if (permission.startsWith("network:")) return International.t("Connect to {0}", permission.substring(8));
		return switch (permission) {
			case "files.read" -> International.t("Read files on this computer (each place is still asked for)");
			case "files.write" -> International.t("Read and change files on this computer (each place is still asked for)");
			case "network" -> International.t("Connect to any computer on the network");
			case "programs" -> International.t("Run programs of this computer and AppleScript");
			case "browser" -> International.t("Open web pages in the browser");
			case "microphone" -> International.t("Record from the microphone");
			case "stacks" -> International.t("Change the scripts of stacks");
			default -> permission;
		};
	}

	// ---- registries

	/** One extension as a registry lists it, with its versions */
	record Listing(String registry, String id, String name, String publisher, String description, String key, List<Release> releases) {}
	record Release(String version, String url, String digest, int api, List<String> permissions) {}

	static List<String> registries() {
		List<String> out = new ArrayList<>();
		File f = file("registries.txt");
		if (f.isFile()) try {
			for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) { String t = line.trim(); if (!t.isEmpty() && !t.startsWith("#") && !out.contains(t)) out.add(t); }
		} catch (IOException ignored) {}
		String extra = System.getProperty("hz.extensions.registry");
		if (extra != null) for (String r : extra.split("\\|")) if (!r.isBlank() && !out.contains(r.trim())) out.add(0, r.trim());
		return out;
	}
	static void setRegistries(List<String> urls) throws IOException {
		folder().mkdirs();
		StringBuilder b = new StringBuilder("# HyperZebra extension registries: the URL (or folder) of an index.json a line\n");
		for (String u : urls) if (!u.isBlank()) b.append(u.trim()).append('\n');
		Files.write(file("registries.txt").toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** Reads a URL (http, https, file) or a path */
	static byte[] fetch(String where) throws IOException {
		if (where.startsWith("http://") || where.startsWith("https://")) {
			try {
				java.net.http.HttpClient c = java.net.http.HttpClient.newBuilder().followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
					.connectTimeout(java.time.Duration.ofSeconds(15)).build();
				java.net.http.HttpResponse<byte[]> r = c.send(java.net.http.HttpRequest.newBuilder(URI.create(where)).timeout(java.time.Duration.ofSeconds(60))
					.header("User-Agent", "HyperZebra/" + HZ.version).GET().build(), java.net.http.HttpResponse.BodyHandlers.ofByteArray());
				if (r.statusCode() / 100 != 2) throw new IOException(where + ": HTTP " + r.statusCode());
				return r.body();
			} catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("interrupted", e); }
		}
		File f = where.startsWith("file:") ? new File(URI.create(where)) : new File(where);
		if (f.isDirectory()) f = new File(f, "index.json");
		return Files.readAllBytes(f.toPath());
	}
	private static String resolveUrl(String base, String url) {
		if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("file:")) return url;
		if (base.startsWith("http://") || base.startsWith("https://") || base.startsWith("file:")) return URI.create(base).resolve(url).toString();
		File b = new File(base);
		File dir = b.isDirectory() ? b : b.getParentFile();
		return new File(dir, url).getPath();
	}
	/** What a registry lists (an error: thrown) */
	static List<Listing> index(String registry) throws IOException {
		Map<String,Object> m;
		try { m = HzJson.object(new String(fetch(registry), StandardCharsets.UTF_8)); }
		catch (IllegalArgumentException e) { throw new IOException(registry + ": " + e.getMessage()); }
		String base = registry;
		if (!base.startsWith("http") && !base.startsWith("file:") && new File(base).isDirectory()) base = new File(base, "index.json").getPath();
		List<Listing> out = new ArrayList<>();
		for (Map<String,Object> e : HzJson.objects(m, "extensions")) {
			String id = HzJson.text(e, "id");
			if (!ThirdPartyExtension.validId(id)) continue;
			List<Release> rs = new ArrayList<>();
			for (Map<String,Object> v : HzJson.objects(e, "versions")) {
				String version = HzJson.text(v, "version"), url = HzJson.text(v, "url");
				if (ThirdPartyExtension.parseVersion(version) == null || url == null) continue;
				String api = HzJson.text(v, "api");
				int a;
				try { a = api == null ? 1 : (int) Double.parseDouble(api); } catch (NumberFormatException x) { a = 1; }
				rs.add(new Release(version, resolveUrl(base, url), HzJson.text(v, "digest"), a, HzJson.texts(v, "permissions")));
			}
			rs.sort((x, y) -> ThirdPartyExtension.compare(x.version, y.version));
			out.add(new Listing(registry, id, or(HzJson.text(e, "name"), id), or(HzJson.text(e, "publisher"), ""), or(HzJson.text(e, "description"), ""), HzJson.text(e, "key"), rs));
		}
		return out;
	}
	private static String or(String a, String b) { return a == null ? b : a; }
	/** Every registry's listings that match the words (id, name, publisher, description; empty: all); a registry that fails is skipped */
	static List<Listing> search(String words, List<String> failures) {
		List<Listing> out = new ArrayList<>();
		String q = words == null ? "" : words.trim().toLowerCase(Locale.ROOT);
		for (String r : registries()) {
			try {
				for (Listing l : index(r)) {
					String all = (l.id + " " + l.name + " " + l.publisher + " " + l.description).toLowerCase(Locale.ROOT);
					boolean ok = true;
					for (String w : q.split("\\s+")) if (!w.isEmpty() && !all.contains(w)) ok = false;
					if (ok) out.add(l);
				}
			} catch (IOException | RuntimeException e) { if (failures != null) failures.add(r + ": " + e.getMessage()); }
		}
		return out;
	}
	/** The newest release of the registries in the range (with HyperZebra's extension API), or null */
	static Object[] findRelease(String id, String range, List<String> failures) {
		Listing bestL = null; Release bestR = null;
		for (Listing l : search(id, failures)) {
			if (!l.id.equals(id)) continue;
			for (Release r : l.releases)
				if (r.api <= ThirdPartyExtension.API && ThirdPartyExtension.matches(r.version, range) && (bestR == null || ThirdPartyExtension.compare(r.version, bestR.version) > 0)) { bestL = l; bestR = r; }
		}
		return bestR == null ? null : new Object[] {bestL, bestR};
	}
	/** Downloads and installs a release: it must have the digest and the key its registry gives */
	static ThirdPartyExtension download(Listing l, Release r) throws IOException {
		byte[] b = fetch(r.url);
		ThirdPartyExtension x = verify(ThirdPartyExtension.read(ThirdPartyExtension.unzip(b)));
		if (!x.id.equals(l.id) || !x.version.equals(r.version)) throw new IOException(r.url + " holds " + x.key() + ", not " + l.id + "@" + r.version + ".");
		if (r.digest != null && !r.digest.equals(x.digest)) throw new IOException(International.t("{0}: the download is not the file the registry lists (its digest differs).", x.key()));
		if (l.key != null && !l.key.equals(x.signedBy)) throw new IOException(International.t("{0}: the download is not signed by the publisher key the registry lists.", x.key()));
		return installPackage(b, r.url);
	}
	/** Installs from the registries what the stack declares and the store lacks (the locked version when there is a lock) */
	static List<String> installMissing(OStack st, List<String> failures) {
		List<String> got = new ArrayList<>();
		Map<String,StackExtensions.Locked> locks = StackExtensions.locks(st);
		for (StackExtensions.Declared d : StackExtensions.declared(st)) {
			try {
				if (StackExtensions.embedded(st, d.id()) != null) continue;
				StackExtensions.Locked lock = locks.get(d.id());
				if (lock != null ? exact(d.id(), lock.version()) != null : best(d.id(), d.range()) != null) continue;
				Object[] found = findRelease(d.id(), lock != null ? lock.version() : d.range(), failures);
				if (found == null) { failures.add(International.t("{0} ({1}) is not in the registries.", d.id(), lock != null ? lock.version() : d.range())); continue; }
				ThirdPartyExtension x = download((Listing) found[0], (Release) found[1]);
				if (lock != null && lock.digest() != null && !lock.digest().equals(x.digest)) { failures.add(International.t("The installed {0} {1} is not the one the stack was locked to (its files differ).", x.id, x.version)); continue; }
				got.add(x.key());
			} catch (IOException e) { failures.add(e.getMessage()); }
		}
		StackExtensions.forget(st);
		return got;
	}
	/** Each declaration locked to the newest version of the store in its range (installed from the registries if need be) */
	static List<String> update(OStack st, boolean fromRegistries, List<String> failures) {
		List<String> changed = new ArrayList<>();
		for (StackExtensions.Declared d : StackExtensions.declared(st)) {
			try {
				ThirdPartyExtension now = StackExtensions.embedded(st, d.id());
				boolean carried = now != null;
				if (fromRegistries) {
					Object[] found = findRelease(d.id(), d.range(), failures);
					ThirdPartyExtension have = best(d.id(), d.range());
					if (found != null && (have == null || ThirdPartyExtension.compare(((Release) found[1]).version, have.version) > 0)) download((Listing) found[0], (Release) found[1]);
				}
				ThirdPartyExtension x = best(d.id(), d.range());
				if (x == null) { if (!carried) failures.add(International.t("The extension {0} ({1}) that this stack uses is not installed.", d.id(), d.range())); continue; }
				StackExtensions.Locked lock = StackExtensions.locks(st).get(d.id());
				if (lock != null && lock.version().equals(x.version) && x.digest.equals(lock.digest())) continue;
				if (carried) carry(st, x);
				StackExtensions.lock(st, x);
				changed.add(x.key());
			} catch (IOException e) { failures.add(e.getMessage()); }
		}
		return changed;
	}

	/** index.json for a folder of .hzext files (an author's or a registry's), the files' URLs relative to it */
	static String makeIndex(File dir, String registryName) throws IOException {
		File[] files = dir.listFiles((d, n) -> n.endsWith(".hzext"));
		Map<String,Map<String,Object>> byId = new TreeMap<>();
		if (files != null) {
			java.util.Arrays.sort(files);
			for (File f : files) {
				ThirdPartyExtension x = readFile(f);
				Map<String,Object> e = byId.get(x.id);
				if (e == null) {
					e = new LinkedHashMap<>();
					e.put("id", x.id); e.put("name", x.name); e.put("publisher", x.publisher); e.put("description", x.description);
					e.put("key", x.signedBy); e.put("homepage", x.homepage); e.put("license", x.license);
					e.put("versions", new ArrayList<Object>());
					byId.put(x.id, e);
				} else if (!java.util.Objects.equals(e.get("key"), x.signedBy)) throw new IOException(f.getName() + ": signed by another key than the other versions of " + x.id + ".");
				Map<String,Object> v = new LinkedHashMap<>();
				v.put("version", x.version); v.put("url", f.getName()); v.put("digest", x.digest); v.put("api", (double) x.api); v.put("permissions", new ArrayList<Object>(x.permissions));
				@SuppressWarnings("unchecked") List<Object> vs = (List<Object>) e.get("versions");
				vs.add(v);
			}
		}
		Map<String,Object> index = new LinkedHashMap<>();
		index.put("format", 1.0);
		if (registryName != null) index.put("name", registryName);
		index.put("extensions", new ArrayList<Object>(byId.values()));
		return HzJson.write(index, true) + "\n";
	}

	// ---- the approver

	/** hz (no dialog): approved before (the desktop's dialog, hz ext approve), or -Dhz.extensions.permissions=allow */
	static boolean approveUnattended(OStack st, ThirdPartyExtension x) {
		if ("allow".equalsIgnoreCase(System.getProperty("hz.extensions.permissions", ""))) return true;
		boolean ok = approved(x);
		if (!ok) System.err.println("[extensions] " + x.key() + " asks for " + String.join(", ", x.permissions) + ": not approved (hz ext approve " + x.id + ")");
		return ok;
	}
}
