import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Third-party extensions (ThirdPartyExtension, StackExtensions, ExtensionStore; EXTENSIONS-ja.md): versions and ranges,
 * the declaration and the lock in the stack file, a package the stack carries and one from the store, words at the end of the
 * message path (a stack handler of the same name first, the extension's own helpers private), the module (moduleCall,
 * moduleText), signatures (a changed file, the key an id was pinned to), a registry's index and download, and the Sandbox
 * cap: an extension is refused what its manifest does not declare or the user did not approve, without a dialog.
 */
public class ThirdPartyExtensionsTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String said(PlayerSim sim, String line) {
		int dialogs = sim.dialogs.size(), posts = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		return (String.join("\n", sim.dialogs.subList(dialogs, sim.dialogs.size())) + "\n" + String.join("\n", sim.posts.subList(posts, sim.posts.size()))).trim();
	}
	private static Map<String,byte[]> pkg(String id, String version, String script, String permissions) {
		Map<String,byte[]> f = new TreeMap<>();
		f.put("hzext.json", ("{\"id\":\"" + id + "\",\"name\":\"T " + id + "\",\"version\":\"" + version + "\",\"words\":[\"shout\",\"twice\",\"twiceOf\",\"mouseUp\",\"put\"],\"permissions\":[" + permissions + "]}").getBytes(StandardCharsets.UTF_8));
		f.put("script.hts", script.getBytes(StandardCharsets.UTF_8));
		return f;
	}

	public static void main(String[] args) throws Exception {
		Path root = Files.createTempDirectory("hz-3p-ext");
		System.setProperty("hz.state.dir", root.resolve("state").toString());

		// ---- versions and ranges
		check(ThirdPartyExtension.matches("1.4.2", "^1.2") && !ThirdPartyExtension.matches("2.0.0", "^1.2") && !ThirdPartyExtension.matches("1.1.9", "^1.2"), "^1.2");
		check(ThirdPartyExtension.matches("0.2.5", "^0.2.1") && !ThirdPartyExtension.matches("0.3.0", "^0.2.1"), "^0.2.1");
		check(ThirdPartyExtension.matches("1.2.9", "~1.2.3") && !ThirdPartyExtension.matches("1.3.0", "~1.2.3"), "~1.2.3");
		check(ThirdPartyExtension.matches("3.0.0", ">=1.0") && ThirdPartyExtension.matches("1.2.3", "1.2.3") && !ThirdPartyExtension.matches("1.2.4", "1.2.3"), ">= and exact");
		check(ThirdPartyExtension.matches("1.9.0", "1") && ThirdPartyExtension.matches("1.2.7", "1.2.x") && !ThirdPartyExtension.matches("2.0.0-beta", "*"), "1, 1.2.x, a pre-release is not in *");
		check(ThirdPartyExtension.compare("1.0.0-beta", "1.0.0") < 0 && ThirdPartyExtension.compare("1.10.0", "1.9.9") > 0, "order");
		check(ThirdPartyExtension.validId("acme.tween") && !ThirdPartyExtension.validId("box2d") && !ThirdPartyExtension.validId("Acme.x") && !ThirdPartyExtension.validId("a..b"), "ids");
		check(Extensions.parse("box2d/1, acme.tween@^1.2 ,bad id").equals(List.of("box2d/1", "acme.tween@^1.2")), "parse: " + Extensions.parse("box2d/1, acme.tween@^1.2 ,bad id"));
		check(HzJson.object("{\"a\":[1,\"x\\u00e9\"],\"b\":{\"c\":true}}").get("b") instanceof Map, "json");

		// ---- a stack that carries a package
		Path folder = root.resolve("Ext.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		String script = "function shout x\n  return toUpper(x) & bang()\nend shout\nfunction bang\n  return \"!\"\nend bang\n"
			+ "on twice\n  put \"tw\" into msg\nend twice\non mouseUp\n  put \"hooked\" into msg\nend mouseUp\non put\nend put\n"
			+ "function tryRead\n  open file \"/etc/hosts\"\n  return the result\nend tryRead\n";
		Map<String,byte[]> files = pkg("acme.loud", "1.0.0", script, "");
		File carried = folder.resolve("_extensions/acme.loud").toFile();
		for (Map.Entry<String,byte[]> e : files.entrySet()) { File f = new File(carried, e.getKey()); f.getParentFile().mkdirs(); Files.write(f.toPath(), e.getValue()); }
		Path xml = folder.resolve("_stack.xml");
		Files.writeString(xml, Files.readString(xml).replaceFirst("<stackID>", "<extensions>acme.loud@^1.0</extensions>\n\t\t<stackID>"));

		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		check(StackExtensions.declared(stack).size() == 1, "declared: " + stack.extensions);
		// the Script Editor's checks know its words, read from the package without loading it (no permission asked for)
		java.util.Set<String>[] words = StackExtensions.words(stack);
		check(words[0].contains("twice") && words[1].contains("shout") && !words[0].contains("mouseup") && !words[0].contains("put")
			&& !words[1].contains("bang"), "the words for the lint: " + Arrays.toString(words));
		ScriptLint.Names lintNames = ScriptLint.namesFor(stack);
		check(lintNames != null && lintNames.functions.contains("shout") && lintNames.commands.contains("twice"), "not unknown names in the editor");
		String out = said(sim, "put shout(\"hi\")");
		check(out.contains("HI!"), "the extension's function (its helper too): " + out);
		out = said(sim, "put bang()");
		check(!out.contains("!") || out.toLowerCase().contains("bang"), "the helper is the extension's own: " + out);
		StackExtensions.Loaded loaded = StackExtensions.loaded(stack).get(0);
		check(loaded.commands.contains("twice") && !loaded.commands.contains("mouseup") && !loaded.commands.contains("put"), "no system messages, no built-in commands: " + loaded.commands);

		// a stack handler of the same name comes first
		stack.setScript("function shout x\n  return \"mine\"\nend shout");
		out = said(sim, "put shout(\"hi\")");
		check(out.contains("mine"), "the stack's own handler first: " + out);
		stack.setScript("");

		// ---- the web player: the core's resolver reads what the stack carries
		out = said(sim, "put shout(\"ok\")");
		check(out.contains("OK!"), "core resolver: " + out);

		// ---- the desktop's store, digests, the lock
		ExtensionStore.install(null);
		StackExtensions.approver = null; // (the desktop's approves all with -Dhz.sandbox=allow, as the tests run): nothing granted
		StackExtensions.forgetAll();
		ThirdPartyExtension x = ExtensionStore.resolve(stack, StackExtensions.declared(stack).get(0), null);
		check(x != null && x.digest != null && x.digest.startsWith("sha256:") && x.signedBy == null, "carried, verified: " + x);
		StackExtensions.lock(stack, x);
		check(StackExtensions.locks(stack).get("acme.loud").digest().equals(x.digest), "locked");
		Files.writeString(carried.toPath().resolve("script.hts"), script + "\n-- changed\n");
		StackExtensions.forget(stack);
		out = said(sim, "put shout(\"hi\")");
		check(!out.contains("HI!") && out.contains("acme.loud"), "a carried package that is not the locked one is not loaded, the error says so: " + out);
		Files.writeString(carried.toPath().resolve("script.hts"), script);
		StackExtensions.forget(stack);
		check(said(sim, "put shout(\"hi\")").contains("HI!"), "the locked one again");

		// the stack file keeps the declaration and the lock
		stack.extensionLock = List.copyOf(stack.extensionLock);
		check(StackExtensions.parseLock(String.join(",", stack.extensionLock)).equals(stack.extensionLock), "lock text round trip");

		// ---- signed packages, the store, pinning
		File key = root.resolve("key.txt").toFile(), key2 = root.resolve("key2.txt").toFile();
		String pub = ExtensionStore.keygen(key);
		ExtensionStore.keygen(key2);
		File src = root.resolve("src").toFile();
		for (Map.Entry<String,byte[]> e : pkg("acme.store", "1.2.0", "function twiceOf n\n  return n * 2\nend twiceOf\n", "\"files.read\"").entrySet()) { File f = new File(src, e.getKey()); f.getParentFile().mkdirs(); Files.write(f.toPath(), e.getValue()); }
		File reg = root.resolve("registry").toFile();
		reg.mkdirs();
		ThirdPartyExtension signed = ExtensionStore.pack(src, new File(reg, "acme.store-1.2.0.hzext"), key);
		check(pub.equals(signed.signedBy), "signed with the key");
		byte[] zip = Files.readAllBytes(new File(reg, "acme.store-1.2.0.hzext").toPath());
		check(java.util.Arrays.equals(zip, ExtensionStore.zip(ThirdPartyExtension.unzip(zip))), "the same files, the same zip");
		// a changed file in a signed package is refused
		Map<String,byte[]> bad = new TreeMap<>(ThirdPartyExtension.unzip(zip));
		bad.put("script.hts", "function twiceOf n\n  return 0\nend twiceOf\n".getBytes(StandardCharsets.UTF_8));
		try { ExtensionStore.installPackage(ExtensionStore.zip(bad), "bad"); check(false, "a changed signed package is refused"); } catch (java.io.IOException expected) {}
		// a registry: index, search, download
		Files.writeString(reg.toPath().resolve("index.json"), ExtensionStore.makeIndex(reg, "Test"));
		ExtensionStore.setRegistries(List.of(reg.getPath()));
		List<String> failures = new java.util.ArrayList<>();
		check(ExtensionStore.search("store", failures).size() == 1 && failures.isEmpty(), "search: " + failures);
		Object[] found = ExtensionStore.findRelease("acme.store", "^1", failures);
		ThirdPartyExtension got = ExtensionStore.download((ExtensionStore.Listing) found[0], (ExtensionStore.Release) found[1]);
		check(got.version.equals("1.2.0") && ExtensionStore.versions("acme.store").equals(List.of("1.2.0")) && pub.equals(ExtensionStore.pinnedKey("acme.store")), "downloaded and pinned");
		// another key for the same id is refused; so is an unsigned one
		ThirdPartyExtension other = ExtensionStore.pack(src, root.resolve("other.hzext").toFile(), key2);
		try { ExtensionStore.installFile(root.resolve("other.hzext").toFile()); check(false, "another publisher key is refused"); } catch (java.io.IOException expected) {}
		ExtensionStore.pack(src, root.resolve("plain.hzext").toFile(), null);
		try { ExtensionStore.installFile(root.resolve("plain.hzext").toFile()); check(false, "unsigned after signed is refused"); } catch (java.io.IOException expected) {}
		check(other.signedBy != null, "(other)");

		// a declaration resolved from the store, locked, then the store's file differing from the lock
		ExtensionStore.addTo(stack, got, null, false);
		check(StackExtensions.declaration(stack, "acme.store").range().equals("^1.2.0"), "default range ^version");
		check(said(sim, "put twiceOf(21)").contains("42"), "from the store");

		// ---- the Sandbox cap
		StackExtensions.Loaded loud = null, store = null;
		for (StackExtensions.Loaded l : StackExtensions.loaded(stack)) { if (l.x.id.equals("acme.loud")) loud = l; if (l.x.id.equals("acme.store")) store = l; }
		check(loud != null && store != null && !store.approved, "store asks for files.read, not approved yet: " + StackExtensions.loaded(stack).size() + " " + StackExtensions.problems(stack) + " " + stack.extensions);
		final StackExtensions.Loaded fLoud = loud, fStore = store;
		File hosts = new File("/etc/hosts");
		check(!StackExtensions.runningAs(fLoud, () -> Sandbox.allowFile(hosts, Sandbox.Access.READ, "x")), "no permissions declared: refused (even with -Dhz.sandbox=allow)");
		check(!StackExtensions.runningAs(fLoud, () -> Sandbox.allowNetwork("x", Sandbox.NET_CONNECT, "example.com", 80)), "no network");
		check(!StackExtensions.runningAs(fStore, () -> Sandbox.allowFile(hosts, Sandbox.Access.READ, "x")), "declared but not approved: refused");
		check(StackExtensions.runningAs(fLoud, Sandbox::scriptRequester).contains("acme.loud"), "the requester is the extension");
		ExtensionStore.setApproved(got, true);
		ExtensionStore.install((st, p) -> ExtensionStore.approved(p));
		StackExtensions.forgetAll();
		for (StackExtensions.Loaded l : StackExtensions.loaded(stack)) if (l.x.id.equals("acme.store")) store = l;
		final StackExtensions.Loaded fApproved = store;
		check(fApproved.approved, "approved");
		check(StackExtensions.runningAs(fApproved, () -> Sandbox.allowFile(hosts, Sandbox.Access.READ, "x")), "declared and approved: on to the Sandbox (allow in tests)");
		check(!StackExtensions.runningAs(fApproved, () -> Sandbox.allowFile(hosts, Sandbox.Access.WRITE, "x")), "files.read does not cover writing");
		check(!StackExtensions.runningAs(fApproved, () -> Sandbox.allowProgramChange(hosts, "x")), "never program code");
		check(Sandbox.allowFile(hosts, Sandbox.Access.READ, "x"), "outside an extension: as before");
		// network:host lists
		ThirdPartyExtension net = ThirdPartyExtension.read(pkg("acme.net", "1.0.0", "on twice\nend twice\n", "\"network:api.example.com,*.cdn.example.org\""));
		check(net.permits("network", "api.example.com") && net.permits("network", "a.cdn.example.org") && !net.permits("network", "evil.com"), "network hosts");
		// a web request it starts in the background (start task "fetchURL"): refused in its name, in the browser's player too
		check(StackExtensions.runningAs(fLoud, () -> new ScriptTasks.Work(1, WebRequest.get("https://api.example.com:8080/x"))).refused, "no network: a task is refused");
		StackExtensions.Loaded fNet = new StackExtensions.Loaded(net, stack, true);
		check(!StackExtensions.runningAs(fNet, () -> new ScriptTasks.Work(1, WebRequest.get("https://api.example.com:8080/x"))).refused, "the host it names, whatever the port");
		check(StackExtensions.runningAs(fNet, () -> new ScriptTasks.Work(1, WebRequest.get("https://evil.com/api.example.com"))).refused, "another host");
		check(!new ScriptTasks.Work(1, WebRequest.get("https://evil.com/")).refused, "the stack's own: the Sandbox asks");

		// ---- the module, through the example extension
		File example = new File("tools/extension-example/example.textkit");
		if (example.isDirectory()) {
			WasmVm.install();
			ThirdPartyExtension tk = ExtensionStore.installFile(example);
			ExtensionStore.addTo(stack, tk, null, false);
			check(said(sim, "put gcdOf(12, 18)").contains("6"), "moduleCall");
			out = said(sim, "put reverseText(\"abcあい\")");
			check(out.contains("いあcba"), "moduleText: " + out);
			check(said(sim, "put titleCase(\"the quick fox\")").contains("The Quick Fox"), "the example's titleCase");
			out = said(sim, "put moduleCall(\"gcd\", 1, 2)");
			check(!out.contains("1\n") && !out.equals("1"), "moduleCall outside an extension's handler is not one: " + out);
		}

		// ---- Export for Web: what the stack declares goes into the page's copy of the stack, from the store too
		File player = root.resolve("player").toFile();
		player.mkdirs();
		for (String n : WebExport.PLAYER_FILES) Files.writeString(new File(player, n).toPath(), n.equals("index.html") ? "<html><body></body></html>" : n);
		XMLwrite.withoutAutosave(stack).saveStackNow();
		File page = root.resolve("page").toFile();
		List<String> notes = WebExport.export(stack, player, page);
		File[] zips = page.listFiles((dd, n) -> n.endsWith(".hzb"));
		check(zips != null && zips.length == 1, "the page's stack: " + java.util.Arrays.toString(page.list()));
		Map<String,byte[]> inPage = ThirdPartyExtension.unzip(Files.readAllBytes(zips[0].toPath()));
		check(inPage.containsKey("_extensions/acme.loud/hzext.json") && inPage.containsKey("_extensions/acme.store/script.hts"), "carried and stored ones in the page: " + inPage.keySet().stream().filter(k -> k.startsWith("_ext")).toList() + " " + notes);
		check(Files.readString(new File(page, "README.txt").toPath()).contains("acme.store@1.2.0"), "README names them");
		// the page with the real web player, for tools/wasm-core/extensions-browser.cjs
		String web = System.getProperty("thirdparty.web");
		if (web != null && WebExport.playerFolder() != null) {
			File webOut = new File(web);
			if (webOut.exists()) try (var walk = Files.walk(webOut.toPath())) { walk.sorted(java.util.Comparator.reverseOrder()).forEach(q -> q.toFile().delete()); }
			System.out.println("web page: " + webOut + " " + WebExport.export(stack, WebExport.playerFolder(), webOut));
		}

		// ---- undeclared: gone, and the note for a missing one
		StackExtensions.undeclare(stack, "acme.store");
		check(!said(sim, "put twiceOf(21)").contains("42"), "undeclared: not reached");
		StackExtensions.declare(stack, "acme.missing", "^1");
		out = said(sim, "nothingSuch");
		check(out.contains("acme.missing"), "a declared extension that is not installed is named in the error: " + out);

		System.out.println("ThirdPartyExtensionsTest: OK");
		System.exit(0);
	}
}
