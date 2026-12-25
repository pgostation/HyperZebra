import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Export for Web's script compiler downloaded later (WebAotBuild.download/install): from a local server, a ZIP whose SHA-256 is
 * not the player's is refused and installs nothing; the player's own one goes into the state folder, where the export finds it,
 * and the compiler of another version there is removed.
 */
public class WebCompilerDownloadTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

	static byte[] zip(String marker) throws Exception {
		ByteArrayOutputStream b = new ByteArrayOutputStream();
		try (ZipOutputStream z = new ZipOutputStream(b)) {
			for (String n : new String[]{"teavm.jar", "tool.jar", "web.jar", "core.jar", "core68k.jar", "classlib.jar", "services/META-INF/x.properties"}) {
				z.putNextEntry(new ZipEntry("compiler/" + n));
				z.write((n + marker).getBytes(StandardCharsets.UTF_8));
				z.closeEntry();
			}
			z.putNextEntry(new ZipEntry("../outside.txt")); //not under compiler/: skipped
			z.write(1);
			z.closeEntry();
		}
		return b.toByteArray();
	}

	public static void main(String[] a) throws Exception {
		File root = Files.createTempDirectory("webcompilertest").toFile();
		File state = new File(root, "state");
		System.setProperty("hz.state.dir", state.getPath());
		PCARD.language = "en";
		HZ.setIntl(new International("English"));
		byte[] good = zip("good"), bad = zip("bad");
		com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		for (String[] r : new String[][]{{"/good.zip", "g"}, {"/bad.zip", "b"}}) {
			byte[] body = r[1].equals("g") ? good : bad;
			server.createContext(r[0], x -> { x.sendResponseHeaders(200, body.length); x.getResponseBody().write(body); x.close(); });
		}
		server.start();
		try {
			String base = "http://127.0.0.1:" + server.getAddress().getPort();
			File player = new File(root, "WebPlayer");
			player.mkdirs();
			check(!WebAotBuild.available(player, false) && WebAotBuild.download(player) == null, "no compiler, nothing to download");
			String sha = Downloads.sha256(write(new File(root, "good.zip"), good));
			Files.writeString(new File(player, WebAotBuild.PROPERTIES).toPath(), "version=0\nurl=" + base + "/good.zip\nsha256=" + sha + "\nsize=" + good.length + "\n");
			WebAotBuild.Download d = WebAotBuild.download(player);
			check(d != null && d.sha256().equals(sha) && d.size() == good.length, "the download is described");
			Downloads.Progress quiet = new Downloads.Progress() {
				public void report(String text, double fraction) {}
				public boolean cancelled() { return false; }
			};
			// another download than the player's: refused, nothing there
			System.setProperty("hz.webcompiler.url", base + "/bad.zip");
			String refused = WebAotBuild.install(player, quiet);
			check(refused != null && refused.contains("checksum"), "a ZIP of another build is refused: " + refused);
			check(!d.place().exists() && !WebAotBuild.available(player, false), "nothing installed after a refused download");
			System.clearProperty("hz.webcompiler.url");
			// the player's own
			File old = new File(d.place().getParentFile(), "000000000000");
			old.mkdirs();
			Files.writeString(new File(old, "x").toPath(), "old");
			String problem = WebAotBuild.install(player, quiet);
			check(problem == null, "installed: " + problem);
			check(WebAotBuild.available(player, false) && WebAotBuild.available(player, true), "found for both players");
			File c = WebAotBuild.folder(player, false);
			check(c.getCanonicalFile().equals(new File(d.place(), "compiler").getCanonicalFile()), "in the state folder: " + c);
			check(Files.readString(new File(c, "core.jar").toPath()).equals("core.jargood"), "the files are the ZIP's");
			check(!old.exists(), "the compiler of another version is removed");
			check(!new File(d.place().getParentFile().getParentFile(), "outside.txt").exists() && !new File(state, "outside.txt").exists(), "nothing outside compiler/");
			// the player folder's own compiler comes first
			new File(player, "compiler/services").mkdirs();
			for (String n : new String[]{"teavm.jar", "tool.jar", "web.jar", "core.jar", "classlib.jar"}) Files.writeString(new File(player, "compiler/" + n).toPath(), "");
			check(WebAotBuild.folder(player, false).getCanonicalFile().equals(new File(player, "compiler").getCanonicalFile()), "a release's own compiler first");
		} finally {
			server.stop(0);
			WebExport.deleteTree(root.toPath());
		}
		System.out.println("WebCompilerDownloadTest OK");
		System.exit(0);
	}

	static File write(File f, byte[] b) throws Exception { Files.write(f.toPath(), b); return f; }
}
