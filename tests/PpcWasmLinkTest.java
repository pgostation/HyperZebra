import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Compiled PowerPC code linked into the built web player (PpcWasmCode, PpcWasmLink, Unbrotli: "Export as Application…" for
 * the web): the code of PpcLinkCheck's thousands of random programs and directed checks becomes WebAssembly without a region
 * left over, and the prebuilt players (build/wasm-core/web-player, when they are built) take it: the module is
 * valid for Safari's engine (jsc, on macOS). That the code computes what the interpreter does is checked in the browser:
 * tools/wasm-core/ppclinkcheck.sh, for which this class makes the module:
 *   PpcWasmLinkTest link <module with the places for the code> <module to write> <its patch to write>
 * And an application exported with a real player: the player's file as it was built, the code in a file beside it.
 */
public class PpcWasmLinkTest {
	static final String JSC = "/System/Library/Frameworks/JavaScriptCore.framework/Versions/Current/Helpers/jsc";

	public static void main(String[] args) throws Exception {
		System.setProperty("hz.portable68k", "true"); // (before PpcHost is first used: the browser's parts)
		List<PpcWasmLink.Section> sections = programs();
		if (args.length == 4 && args[0].equals("link")) {
			byte[] player = Files.readAllBytes(new File(args[1]).toPath());
			PpcWasmLink.Result r = PpcWasmLink.link(player, sections);
			if (r.left > 0) throw new AssertionError(r.left + " regions not translated: " + r.leftWhy);
			Files.write(new File(args[2]).toPath(), PpcWasmLink.apply(player, r.patch));
			Files.write(new File(args[3]).toPath(), r.patch);
			System.out.println("linked " + r.regions + " regions, " + r.instructions + " instructions, " + r.added + " bytes");
			System.exit(0);
		}
		File folder = new File("build/wasm-core/web-player");
		if (!ClassicAppWebExport.hasPlayer(folder)) { TestSkip.whole("no web player in build/wasm-core/web-player (tools/wasm-core/build.sh)"); System.exit(0); }
		if (!new File(JSC).canExecute()) TestSkip.part("no jsc (macOS): the linked players are not validated");
		for (String name : new String[]{ClassicAppWebExport.CLASSIC_WASM, ClassicAppWebExport.CLASSIC_3D_WASM}) {
			File f = new File(folder, name); if (!f.isFile()) continue;
			byte[] player = Unbrotli.module(f, new File(folder, WebExport.UNBROTLI));
			if (!PpcWasmLink.linkable(player)) throw new AssertionError(name + " has no places for compiled code (build it: tools/wasm-core/build.sh classic)");
			long t = System.nanoTime();
			PpcWasmLink.Result r = PpcWasmLink.link(player, sections);
			System.out.println(name + ": linked " + r.regions + " regions, " + r.instructions + " instructions, " + r.added + " bytes in " + (System.nanoTime() - t) / 1000000 + " ms");
			if (r.left > 0) throw new AssertionError(r.left + " regions not translated: " + r.leftWhy);
			byte[] module = PpcWasmLink.apply(player, r.patch);
			if (module.length != player.length + r.added) throw new AssertionError(name + ": " + module.length + " bytes");
			// what the page downloads beside the player holds what was added, next to nothing of the player itself
			if (r.patch.length > r.added + 4096) throw new AssertionError(name + ": a patch of " + r.patch.length + " bytes for " + r.added + " added ones");
			String why = refusal(module);
			if (why != null) throw new AssertionError(name + " with compiled code: " + why);
			player[player.length / 2] ^= 1; // another player, of the same length: not put together
			try { PpcWasmLink.apply(player, r.patch); throw new AssertionError(name + ": a patch for another player was taken"); } catch (IllegalArgumentException e) { /* as it should */ }
		}
		export(folder);
		System.out.println("PpcWasmLinkTest passed");
		System.exit(0);
	}

	/** PpcHelloApp as a site (-Dhz.appledouble=true: its resource fork beside it) */
	private static void export(File player) throws Exception {
		File work = Files.createTempDirectory("hzlinkexport").toFile();
		try {
			File hd = new File(work, ClassicAppWebExport.HD), app = new File(hd, "Hello"); hd.mkdirs();
			PortableProgram.copyFile(PpcHelloApp.build(new File(work, "Hello")), app, true);
			File site = ClassicAppWebExport.export(new ClassicAppWebExport.Program("Hello", hd, app, null, new int[]{640, 480}, null), player, new File(work, "site"), null);
			File wasm = new File(site, ClassicAppWebExport.CLASSIC_WASM), compiled = new File(site, ClassicAppWebExport.COMPILED);
			if (Files.mismatch(wasm.toPath(), new File(player, ClassicAppWebExport.CLASSIC_WASM).toPath()) != -1) throw new AssertionError("the site's player is not the prebuilt one");
			if (!Files.readString(new File(site, ClassicAppWebExport.MANIFEST).toPath()).contains("\"compiled\": \"" + ClassicAppWebExport.COMPILED + "\"")) throw new AssertionError("the manifest does not name the compiled code");
			byte[] patch; try (java.io.InputStream in = new java.util.zip.GZIPInputStream(Files.newInputStream(compiled.toPath()))) { patch = in.readAllBytes(); }
			String why = refusal(PpcWasmLink.apply(Unbrotli.module(wasm, new File(site, WebExport.UNBROTLI)), patch));
			if (why != null) throw new AssertionError("the exported player with its code: " + why);
			System.out.println("exported: " + wasm.length() + " + " + compiled.length() + " bytes");
			if (!ClassicAppWebExport.check(site).isEmpty()) throw new AssertionError("check: " + ClassicAppWebExport.check(site));
			Files.delete(compiled.toPath());
			if (!ClassicAppWebExport.check(site).toString().contains(ClassicAppWebExport.COMPILED)) throw new AssertionError("the missing code is not noticed");
		} finally { WebExport.deleteTree(work.toPath()); }
	}

	/** PpcLinkCheck's programs, compiled (its checks run here interpreted) */
	private static List<PpcWasmLink.Section> programs() throws Exception {
		List<PpcWasmLink.Section> sections = new ArrayList<>();
		java.util.Set<Long> seen = new java.util.HashSet<>();
		PpcLinkCheck.compiler = words -> {
			byte[] b = new byte[4 * words.length];
			for (int i = 0; i < b.length; i++) b[i] = (byte) (words[i / 4] >>> 24 - 8 * (i % 4));
			long hash = PpcAot.hash(b, 0, b.length);
			if (seen.add(hash)) sections.add(new PpcWasmLink.Section(hash, b.length, PpcJit.compileAhead(b, "R" + sections.size() + "_", Integer.MAX_VALUE)));
		};
		PpcLinkCheck.run(PpcLinkCheck.SEED, PpcLinkCheck.PROGRAMS);
		PpcLinkCheck.compileSpeed();
		return sections;
	}

	/** Why Safari's engine refuses the module (every function checked), or null: it takes it, or is not here */
	static String refusal(byte[] module) throws IOException, InterruptedException {
		if (!new File(JSC).canExecute()) return null;
		File f = File.createTempFile("hzlink", ".wasm"), js = File.createTempFile("hzlink", ".js");
		try {
			Files.write(f.toPath(), module);
			Files.writeString(js.toPath(), "try { new WebAssembly.Module(readFile(arguments[0], 'binary')); print('valid'); } catch (e) { print(e.message); }");
			Process p = new ProcessBuilder(JSC, js.getPath(), "--", f.getPath()).redirectErrorStream(true).start();
			String out = new String(p.getInputStream().readAllBytes()).trim(); p.waitFor();
			return out.equals("valid") ? null : out;
		} finally { f.delete(); js.delete(); }
	}
}
