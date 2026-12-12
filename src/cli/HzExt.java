import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * hz ext: third-party extensions on the command line (EXTENSIONS-ja.md, EXTENSION-AUTHORING-ja.md). For authors: keygen,
 * pack (and sign), verify, index (a registry's index.json). For users and CI: install, remove, list, info, search, approve;
 * and the stacks: add (declare + lock, optionally carry), drop, lock, update, sync (install what a stack needs), carry.
 */
final class HzExt {
	private HzExt() {}

	static int main(String[] args) {
		PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8), err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
		if (args.length == 0) { help(out); return HzCli.USAGE; }
		try { HZ.setIntl(new International("en")); } catch (Exception e) { /* (messages stay as written) */ }
		ExtensionStore.install(ExtensionStore::approveUnattended);
		List<String> a = new ArrayList<>(List.of(args).subList(1, args.length));
		try {
			switch (args[0]) {
				case "help": help(out); return HzCli.OK;
				case "keygen": {
					need(a, 1, "hz ext keygen <key file>");
					File f = new File(a.get(0));
					if (f.exists()) { err.println("hz ext: " + f + " is there already (a key is never overwritten)"); return HzCli.FAILED; }
					String pub = ExtensionStore.keygen(f);
					out.println("Private key: " + f + " (keep it secret, never commit it)");
					out.println("Public key:  " + pub);
					out.println("Fingerprint: " + ExtensionStore.fingerprint(pub));
					return HzCli.OK;
				}
				case "pack": {
					String key = option(a, "--key");
					need(a, 1, "hz ext pack <folder> [<out.hzext>] [--key <key file>]");
					File dir = new File(a.get(0));
					ThirdPartyExtension x = ThirdPartyExtension.read(ThirdPartyExtension.folder(dir));
					File o = a.size() > 1 ? new File(a.get(1)) : new File(x.id + "-" + x.version + ".hzext");
					x = ExtensionStore.pack(dir, o, key == null ? null : new File(key));
					out.println(o + ": " + x.key() + " " + x.digest + (x.signedBy == null ? " (not signed)" : " signed " + ExtensionStore.fingerprint(x.signedBy)));
					return HzCli.OK;
				}
				case "verify": case "info": {
					need(a, 1, "hz ext " + args[0] + " <file.hzext | folder | id[@version]>");
					ThirdPartyExtension x = find(a.get(0));
					describe(out, x);
					return HzCli.OK;
				}
				case "index": {
					String name = option(a, "--name");
					need(a, 1, "hz ext index <folder> [--name <registry name>]");
					File dir = new File(a.get(0));
					String text = ExtensionStore.makeIndex(dir, name);
					Files.write(new File(dir, "index.json").toPath(), text.getBytes(StandardCharsets.UTF_8));
					out.println(new File(dir, "index.json") + " written");
					return HzCli.OK;
				}
				case "install": {
					need(a, 1, "hz ext install <file.hzext | folder | id[@range]>");
					String what = a.get(0);
					File f = new File(what);
					ThirdPartyExtension x;
					if (f.exists()) x = ExtensionStore.installFile(f);
					else {
						String[] ir = idRange(what);
						List<String> failures = new ArrayList<>();
						Object[] found = ExtensionStore.findRelease(ir[0], ir[1], failures);
						for (String fl : failures) err.println("hz ext: " + fl);
						if (found == null) { err.println("hz ext: " + what + " is in no registry (hz ext registry lists them)"); return HzCli.FAILED; }
						x = ExtensionStore.download((ExtensionStore.Listing) found[0], (ExtensionStore.Release) found[1]);
					}
					out.println("Installed " + x.key() + " (" + ExtensionStore.trustText(x) + ")");
					if (!x.permissions.isEmpty()) out.println("It asks for: " + String.join(", ", x.permissions) + " (hz ext approve " + x.id + " to allow them)");
					return HzCli.OK;
				}
				case "remove": {
					need(a, 1, "hz ext remove <id>[@version]");
					String[] iv = a.get(0).split("@", 2);
					ExtensionStore.remove(iv[0], iv.length > 1 ? iv[1] : null);
					out.println("Removed " + a.get(0));
					return HzCli.OK;
				}
				case "approve": case "revoke": {
					need(a, 1, "hz ext " + args[0] + " <id>[@version]");
					ThirdPartyExtension x = find(a.get(0));
					ExtensionStore.setApproved(x, args[0].equals("approve"));
					out.println((args[0].equals("approve") ? "Approved " : "Revoked ") + x.key() + ": " + (x.permissions.isEmpty() ? "(no permissions)" : String.join(", ", x.permissions)));
					return HzCli.OK;
				}
				case "trust": {
					need(a, 1, "hz ext trust <ed25519:key> [name]");
					ExtensionStore.publicKey(a.get(0));
					ExtensionStore.trustKey(a.get(0), a.size() > 1 ? String.join(" ", a.subList(1, a.size())) : null);
					out.println("Trusted " + ExtensionStore.fingerprint(a.get(0)));
					return HzCli.OK;
				}
				case "registry": {
					List<String> rs = new ArrayList<>(ExtensionStore.registries());
					if (a.size() >= 2 && a.get(0).equals("add")) { if (!rs.contains(a.get(1))) rs.add(a.get(1)); ExtensionStore.setRegistries(rs); }
					else if (a.size() >= 2 && a.get(0).equals("remove")) { rs.remove(a.get(1)); ExtensionStore.setRegistries(rs); }
					else if (!a.isEmpty()) { err.println("usage: hz ext registry [add|remove <url or folder>]"); return HzCli.USAGE; }
					for (String r : ExtensionStore.registries()) out.println(r);
					return HzCli.OK;
				}
				case "search": {
					List<String> failures = new ArrayList<>();
					for (ExtensionStore.Listing l : ExtensionStore.search(String.join(" ", a), failures)) {
						String newest = l.releases().isEmpty() ? "-" : l.releases().get(l.releases().size() - 1).version();
						out.println(l.id() + "@" + newest + "  " + l.name() + (l.publisher().isEmpty() ? "" : " (" + l.publisher() + ")") + (l.description().isEmpty() ? "" : " - " + l.description()));
					}
					for (String f : failures) err.println("hz ext: " + f);
					return HzCli.OK;
				}
				case "list": {
					if (a.isEmpty()) {
						for (ThirdPartyExtension x : ExtensionStore.installed())
							out.println(x.key() + "  " + x.name + "  " + ExtensionStore.trustText(x) + (x.permissions.isEmpty() ? "" : "  asks: " + String.join(", ", x.permissions) + (ExtensionStore.approved(x) ? " (approved)" : "")));
						return HzCli.OK;
					}
					return withStack(a.get(0), false, st -> {
						for (String d : st.extensions) if (!StackExtensions.isThirdParty(d)) out.println(d + "  (official)");
						Map<String,StackExtensions.Locked> locks = StackExtensions.locks(st);
						for (StackExtensions.Declared d : StackExtensions.declared(st)) {
							StackExtensions.Locked l = locks.get(d.id());
							String from;
							try {
								ThirdPartyExtension x = ExtensionStore.resolve(st, d, l);
								from = x == null ? "NOT INSTALLED" : (ExtensionStore.carries(st, d.id()) ? "carried by the stack" : "store") + " " + x.version;
							} catch (IOException e) { from = "PROBLEM: " + e.getMessage(); }
							out.println(d.text() + "  lock " + (l == null ? "-" : l.version() + " " + (l.digest() == null ? "" : l.digest().substring(0, Math.min(19, l.digest().length())))) + "  " + from);
						}
						return false;
					});
				}
				case "add": {
					boolean carry = flag(a, "--carry");
					need(a, 2, "hz ext add <stack> <id>[@range] [--carry]");
					String[] ir = idRange(a.get(1));
					return withStack(a.get(0), true, st -> {
						ThirdPartyExtension x = ExtensionStore.best(ir[0], ir[1]);
						if (x == null) {
							List<String> failures = new ArrayList<>();
							Object[] found = ExtensionStore.findRelease(ir[0], ir[1], failures);
							for (String f : failures) err.println("hz ext: " + f);
							if (found == null) throw new IOException(ir[0] + " (" + ir[1] + ") is neither installed nor in a registry");
							x = ExtensionStore.download((ExtensionStore.Listing) found[0], (ExtensionStore.Release) found[1]);
						}
						String range = ir[2] == null ? "^" + x.version : ir[1];
						ExtensionStore.addTo(st, x, range, carry);
						out.println("Declared " + ir[0] + "@" + range + ", locked to " + x.version + (carry ? ", carried by the stack" : ""));
						return true;
					});
				}
				case "drop": {
					need(a, 2, "hz ext drop <stack> <id>");
					return withStack(a.get(0), true, st -> {
						ExtensionStore.uncarry(st, a.get(1));
						StackExtensions.undeclare(st, a.get(1));
						out.println("Dropped " + a.get(1));
						return true;
					});
				}
				case "carry": {
					boolean off = flag(a, "--no");
					need(a, 2, "hz ext carry <stack> <id> [--no]");
					return withStack(a.get(0), true, st -> {
						StackExtensions.Declared d = StackExtensions.declaration(st, a.get(1));
						if (d == null) throw new IOException("The stack does not declare " + a.get(1));
						if (off) { ExtensionStore.uncarry(st, d.id()); out.println("The stack no longer carries " + d.id()); return true; }
						ThirdPartyExtension x = ExtensionStore.resolve(st, d, StackExtensions.locks(st).get(d.id()));
						if (x == null) throw new IOException(d.id() + " is not installed (hz ext sync)");
						ExtensionStore.carry(st, x);
						StackExtensions.lock(st, x);
						out.println("The stack carries " + x.key());
						return true;
					});
				}
				case "lock": case "update": {
					boolean registries = flag(a, "--registry");
					need(a, 1, "hz ext " + args[0] + " <stack>" + (args[0].equals("update") ? " [--registry]" : ""));
					return withStack(a.get(0), true, st -> {
						List<String> failures = new ArrayList<>();
						List<String> changed;
						if (args[0].equals("update")) changed = ExtensionStore.update(st, registries, failures);
						else {
							changed = new ArrayList<>();
							Map<String,StackExtensions.Locked> locks = StackExtensions.locks(st);
							for (StackExtensions.Declared d : StackExtensions.declared(st)) {
								if (locks.containsKey(d.id())) continue;
								ThirdPartyExtension x = ExtensionStore.resolve(st, d, null);
								if (x == null) { failures.add(d.id() + " (" + d.range() + ") is not installed"); continue; }
								StackExtensions.lock(st, x);
								changed.add(x.key());
							}
						}
						for (String c : changed) out.println("Locked " + c);
						for (String f : failures) err.println("hz ext: " + f);
						if (changed.isEmpty() && failures.isEmpty()) out.println("Nothing to change");
						if (!failures.isEmpty()) throw new Failed();
						return !changed.isEmpty();
					});
				}
				case "sync": {
					need(a, 1, "hz ext sync <stack>");
					return withStack(a.get(0), false, st -> {
						List<String> failures = new ArrayList<>();
						for (String g : ExtensionStore.installMissing(st, failures)) out.println("Installed " + g);
						for (String f : failures) err.println("hz ext: " + f);
						for (String p : StackExtensions.problems(st)) err.println("hz ext: " + p);
						if (!failures.isEmpty() || !StackExtensions.problems(st).isEmpty()) throw new Failed();
						out.println("Everything the stack declares is here");
						return false;
					});
				}
				default:
					err.println("hz ext: unknown subcommand \"" + args[0] + "\" (hz ext help)");
					return HzCli.USAGE;
			}
		} catch (Usage u) {
			err.println("usage: " + u.getMessage());
			return HzCli.USAGE;
		} catch (Failed f) {
			return HzCli.FAILED;
		} catch (IOException | java.security.GeneralSecurityException | RuntimeException e) {
			err.println("hz ext: " + e.getMessage());
			return HzCli.FAILED;
		}
	}

	private static final class Usage extends RuntimeException { Usage(String m) { super(m); } }
	private static final class Failed extends RuntimeException { Failed() { super("failed"); } }
	private static void need(List<String> a, int n, String usage) { if (a.size() < n) throw new Usage(usage); }
	private static String option(List<String> a, String name) {
		int i = a.indexOf(name);
		if (i < 0) return null;
		if (i + 1 >= a.size()) throw new Usage(name + " needs a value");
		String v = a.get(i + 1);
		a.remove(i + 1); a.remove(i);
		return v;
	}
	private static boolean flag(List<String> a, String name) { return a.remove(name); }
	/** id, range (default *), the range as given (null: none) */
	private static String[] idRange(String s) {
		int at = s.indexOf('@');
		String id = at < 0 ? s : s.substring(0, at), range = at < 0 ? null : s.substring(at + 1);
		if (!ThirdPartyExtension.validId(id)) throw new Usage("an extension id is publisher.name: " + id);
		if (range != null && !ThirdPartyExtension.validRange(range)) throw new Usage("not a version range: " + range);
		return new String[] {id, range == null ? "*" : range, range};
	}
	/** A file or folder, else an installed id[@version] (the newest without one) */
	private static ThirdPartyExtension find(String what) throws IOException {
		File f = new File(what);
		if (f.exists()) return ExtensionStore.readFile(f);
		String[] iv = what.split("@", 2);
		ThirdPartyExtension x = iv.length > 1 && ThirdPartyExtension.parseVersion(iv[1]) != null ? ExtensionStore.exact(iv[0], iv[1]) : ExtensionStore.best(iv[0], iv.length > 1 ? iv[1] : "*");
		if (x == null) throw new IOException(what + " is neither a file nor installed");
		return x;
	}
	private static void describe(PrintStream out, ThirdPartyExtension x) {
		out.println(x.name + " " + x.version + "  (" + x.id + ")");
		if (!x.publisher.isEmpty()) out.println("Publisher:   " + x.publisher);
		if (!x.description.isEmpty()) out.println("Description: " + x.description);
		if (!x.license.isEmpty()) out.println("License:     " + x.license);
		if (!x.homepage.isEmpty()) out.println("Homepage:    " + x.homepage);
		out.println("API:         " + x.api + (x.api > ThirdPartyExtension.API ? " (this HyperZebra speaks " + ThirdPartyExtension.API + ": it does not run)" : ""));
		out.println("Digest:      " + x.digest);
		out.println("Signature:   " + (x.signedBy == null ? "none" : x.signedBy + " (" + ExtensionStore.fingerprint(x.signedBy) + (ExtensionStore.trustedKey(x.signedBy) ? ", trusted" : "") + ")"));
		out.println("Words:       " + (x.words.isEmpty() ? "(every handler of " + x.script + ")" : String.join(", ", x.wordNames)));
		if (x.module != null) out.println("Module:      " + x.module + " (" + x.files.get(x.module).length + " bytes)");
		out.println("Permissions: " + (x.permissions.isEmpty() ? "none" : ""));
		for (String p : x.permissions) out.println("  " + p + "  - " + ExtensionStore.describe(p));
	}

	interface StackWork { boolean run(OStack st) throws IOException; }
	private static final Pattern EXT = Pattern.compile("\\s*<extensions>[^<]*</extensions>"), LOCK = Pattern.compile("\\s*<extensionLock>[^<]*</extensionLock>");
	/**
	 * The stack's declarations to read or change: a stack file (.hzb ZIP), a text-form folder or an old .hzb folder. Its
	 * _stack.xml's &lt;extensions&gt; and &lt;extensionLock&gt; are read into a stack in memory (whose folder is the stack's, so that
	 * carry writes there); when the work changed them they are written back, and a stack file or text-form folder is packed.
	 */
	private static int withStack(String path, boolean write, StackWork work) throws IOException {
		File given = new File(path).getAbsoluteFile();
		if (!given.exists()) throw new IOException("No stack at " + path);
		boolean bundle = StackBundle.opensAsBundle(given);
		File folder = bundle ? StackBundle.open(given) : given.isDirectory() ? given : given.getParentFile();
		File xmlFile = new File(folder, "_stack.xml");
		try {
			if (!xmlFile.isFile()) throw new IOException("Not a HyperZebra stack (no _stack.xml): " + path);
			String xml = new String(Files.readAllBytes(xmlFile.toPath()), StandardCharsets.UTF_8);
			if (!xml.contains("<stackID>")) throw new IOException("The stack is protected with a password: change its extensions in HyperZebra");
			OStack st = new OStack(null);
			st.file = xmlFile;
			st.path = xmlFile.getPath();
			Matcher m = Pattern.compile("<extensions>([^<]*)</extensions>").matcher(xml);
			if (m.find()) st.extensions = List.copyOf(Extensions.parse(unescape(m.group(1))));
			m = Pattern.compile("<extensionLock>([^<]*)</extensionLock>").matcher(xml);
			if (m.find()) st.extensionLock = List.copyOf(StackExtensions.parseLock(unescape(m.group(1))));
			List<String> before = st.extensions, beforeLock = st.extensionLock;
			boolean changed = work.run(st);
			if (!write || !changed && before.equals(st.extensions) && beforeLock.equals(st.extensionLock) && !st.changed) return HzCli.OK;
			String next = LOCK.matcher(EXT.matcher(xml).replaceAll("")).replaceAll("");
			StringBuilder add = new StringBuilder();
			if (!st.extensions.isEmpty()) add.append("<extensions>").append(escape(Extensions.format(st.extensions))).append("</extensions>\n\t\t");
			if (!st.extensionLock.isEmpty()) add.append("<extensionLock>").append(escape(String.join(",", st.extensionLock))).append("</extensionLock>\n\t\t");
			int at = next.indexOf("<stackID>");
			next = next.substring(0, at) + add + next.substring(at);
			Files.write(xmlFile.toPath(), next.getBytes(StandardCharsets.UTF_8));
			if (bundle) {
				String why = StackBundle.sync(given);
				if (why != null) throw new IOException(why);
			}
			return HzCli.OK;
		} finally {
			if (bundle) StackBundle.shutDown();
		}
	}

	private static String escape(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
	private static String unescape(String s) { return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&"); }

	static void help(PrintStream o) {
		o.println("hz ext <subcommand> …   third-party extensions (EXTENSIONS-ja.md; making one: EXTENSION-AUTHORING-ja.md)");
		o.println("For authors:");
		o.println("  keygen <key file>                     a new Ed25519 signing key (the private key file: keep it secret)");
		o.println("  pack <folder> [<out.hzext>] [--key <key file>]   checks hzext.json, packs (and signs) the extension");
		o.println("  verify <file.hzext|folder>            its manifest, digest, signature and permissions");
		o.println("  index <folder> [--name <name>]        index.json of the .hzext files in the folder: a registry to put on the web");
		o.println("In HyperZebra HD (the store):");
		o.println("  install <file.hzext|folder|id[@range]>  from a file or from the registries");
		o.println("  remove <id>[@version]   list   info <id|file>   search [words]");
		o.println("  approve <id>[@version] / revoke …     allow (or stop allowing) the permissions it asks for");
		o.println("  trust <ed25519:key> [name]            a publisher key you trust (shown so in HyperZebra)");
		o.println("  registry [add|remove <url or folder>] the registries searched (an index.json each)");
		o.println("For a stack (a .hzb file, a text-form folder or an .hzb folder; changed in place):");
		o.println("  list <stack>                          what it declares, the lock, where each comes from");
		o.println("  add <stack> <id>[@range] [--carry]    declares and locks it (range default ^version); --carry puts its");
		o.println("                                        files in the stack (_extensions/<id>), so it opens anywhere");
		o.println("  drop <stack> <id>                     takes the declaration, the lock and the carried files away");
		o.println("  carry <stack> <id> [--no]             the stack carries the locked version (or no longer)");
		o.println("  lock <stack>                          locks declarations that have no lock yet");
		o.println("  update <stack> [--registry]           locks each to the newest installed version in its range");
		o.println("  sync <stack>                          installs from the registries what it needs (exit 1 if something is missing)");
	}
}
