import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's import and export tools: import_media's cursor, font, GIF on a button, movie on a button and 3D model;
 * import_package (list, a folder with its licence, a ZIP's one file into the background, a package without a licence
 * refused); all kept by save_stack with their ids after a run took node ids first; export_stack as a HyperCard stack,
 * for the web and as the Apple app's project (nothing written over); export_movie of a card timeline as a GIF; get_card
 * listing the card's timelines. Everything is under a temporary folder. The movie parts need FFmpeg (or the OS's video
 * helper) and are skipped without it, as the font part is without a TrueType font on this computer.
 */
public class HzMcpImportExportTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static final String OBJ = "o Rock\nv 0 0 0\nv 1 0 0\nv 0 1 0\nv 0 0 1\nf 1 3 2\nf 1 2 4\nf 1 4 3\nf 2 3 4\n";

	static void write(Path p, byte[] b) throws Exception { Files.createDirectories(p.getParent()); Files.write(p, b); }
	static void write(Path p, String s) throws Exception { write(p, s.getBytes(StandardCharsets.UTF_8)); }

	static void writeImage(Path p, int w, int h, int argb, String format) throws Exception {
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, format.equals("gif") ? java.awt.image.BufferedImage.TYPE_INT_RGB : java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, (x + y) % 4 == 0 ? 0xff000000 : argb);
		Files.createDirectories(p.getParent());
		check(javax.imageio.ImageIO.write(img, format, p.toFile()), "wrote " + p);
	}

	/** a TrueType font of this computer, or null */
	static File someFont() {
		String[] places = {"/System/Library/Fonts/Supplemental/Arial.ttf", "/System/Library/Fonts/Supplemental/Courier New.ttf",
			"C:\\Windows\\Fonts\\arial.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", "/usr/share/fonts/TTF/DejaVuSans.ttf"};
		for (String p : places) { File f = new File(p); if (f.isFile() && f.length() < (16 << 20)) return f; }
		return null;
	}

	static void zip(Path folder, Path zip) throws Exception {
		try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip));
				java.util.stream.Stream<Path> all = Files.walk(folder)) {
			for (Path p : (Iterable<Path>) all.filter(Files::isRegularFile)::iterator) {
				z.putNextEntry(new java.util.zip.ZipEntry(folder.getFileName() + "/" + folder.relativize(p).toString().replace('\\', '/')));
				z.write(Files.readAllBytes(p));
				z.closeEntry();
			}
		}
	}

	static String xmlOf(File hzb) throws Exception {
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(hzb)) {
			return new String(z.getInputStream(z.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
		}
	}
	static boolean zipHas(File hzb, String prefix) throws Exception {
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(hzb)) {
			return z.stream().anyMatch(e -> e.getName().startsWith(prefix));
		}
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-import-export");
		Files.createDirectories(work.resolve("home"));
		File game = work.resolve("Game.hzb").toFile();

		// the files to import
		writeImage(work.resolve("hand.png"), 16, 16, 0xffff0000, "png");
		writeImage(work.resolve("spin.gif"), 32, 32, 0xff00aa00, "gif");
		write(work.resolve("rock.glb"), ObjReader.toGlb(OBJ.getBytes(StandardCharsets.UTF_8), null));
		Path pack = work.resolve("pack");
		write(pack.resolve("LICENSE.txt"), "CC0 1.0 Universal (Creative Commons Zero)\n");
		write(pack.resolve("models/boulder.glb"), ObjReader.toGlb(OBJ.getBytes(StandardCharsets.UTF_8), null));
		writeImage(pack.resolve("textures/brick.png"), 8, 8, 0xffaa5533, "png");
		Files.createDirectories(pack.resolve("sounds"));
		HzMcp2DSaveTest.writeWav(pack.resolve("sounds/beep.wav"));
		zip(pack, work.resolve("pack.zip"));
		Path unlicensed = work.resolve("unlicensed");
		write(unlicensed.resolve("pebble.glb"), ObjReader.toGlb(OBJ.getBytes(StandardCharsets.UTF_8), null));
		File font = someFont();
		File mp4 = TestData.file("formats/spatial-video3d.hzb/VIDE_16000.mp4").getAbsoluteFile();

		String rockNode;
		List<?> packNodes;
		boolean movieDone = false;
		String fontFamily = null;
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("new_stack", "path", game.getPath());
			check(!r.error, "made: " + r.text());
			r = c.call("new_part", "kind", "button", "name", "Spinner", "rect", List.of(10, 10, 74, 74));
			check(!r.error, "a button for the GIF: " + r.text());
			r = c.call("new_part", "kind", "button", "name", "Film", "rect", List.of(100, 10, 260, 130));
			check(!r.error, "a button for the movie: " + r.text());
			// a run takes the first node ids: the tools' ones must come again as they were given
			r = c.call("run_script", "script", "create model3D \"Junk\" from preset \"shape/box\"");
			check(!r.error, "a run made a node first: " + r.text());

			// ---- import_media's new kinds
			r = c.call("import_media", "file", work.resolve("hand.png").toString(), "as", "cursor", "hotspot", List.of(7, 3));
			check(!r.error && "crsr".equals(LspJson.str(r.json(), "imported")) && ((Number) HzMcpTest.m(r.json()).get("id")).intValue() == 128, "a cursor: " + r.text());
			r = c.call("import_media", "file", work.resolve("hand.png").toString(), "as", "cursor", "hotspot", "7,3");
			check(r.error && r.text().contains("hotspot"), "a hotspot is [x, y]: " + r.text());
			writeImage(work.resolve("big.png"), 100, 100, 0xff0000ff, "png");
			r = c.call("import_media", "file", work.resolve("big.png").toString(), "as", "cursor");
			check(r.error && r.text().contains("64"), "a cursor is small: " + r.text());
			if (font != null) {
				r = c.call("import_media", "file", font.getPath(), "as", "font");
				check(!r.error && "sfnt".equals(LspJson.str(r.json(), "imported")), "a font: " + r.text());
				fontFamily = LspJson.str(r.json(), "name");
				check(fontFamily != null && !fontFamily.isBlank() && LspJson.str(r.json(), "use").contains("textFont"), "named by its family: " + r.text());
			} else System.out.println("(no TrueType font found: the font part is skipped)");
			r = c.call("import_media", "file", work.resolve("hand.png").toString(), "as", "font");
			check(r.error && r.text().contains("font"), "a picture is not a font: " + r.text());
			r = c.call("import_media", "file", work.resolve("spin.gif").toString(), "as", "gif", "on", "card button \"Spinner\"", "loop", true);
			check(!r.error && "ANIM".equals(LspJson.str(r.json(), "imported")) && LspJson.str(r.json(), "use").contains("shows it"), "a GIF on a button: " + r.text());
			r = c.call("import_media", "file", work.resolve("hand.png").toString(), "as", "animation");
			check(r.error && r.text().contains("GIF"), "a PNG is not a GIF animation: " + r.text());
			r = c.call("import_media", "file", work.resolve("hand.png").toString(), "as", "movie");
			check(r.error && r.text().contains("MP4"), "nor a movie: " + r.text());
			r = c.call("import_media", "file", work.resolve("spin.gif").toString(), "as", "animation", "on", "this card");
			check(r.error && r.text().contains("button"), "a GIF goes on a button: " + r.text());
			r = c.call("import_media", "file", mp4.getPath(), "as", "movie", "on", "card button \"Film\"", "controller", true);
			if (r.error && (r.text().contains("FFmpeg") || r.text().toLowerCase().contains("ffprobe") || r.text().contains("helper")))
				System.out.println("(no video tools: the movie part is skipped) " + r.text());
			else {
				check(!r.error && "VIDE".equals(LspJson.str(r.json(), "imported")), "a movie on a button: " + r.text());
				check(HzMcpTest.m(r.json()).get("posterIcon") instanceof Number, "with a poster icon: " + r.text());
				movieDone = true;
			}
			r = c.call("import_media", "file", work.resolve("rock.glb").toString(), "as", "model3D");
			check(r.error && r.text().contains("license"), "a model's licence is the user's to give: " + r.text());
			r = c.call("import_media", "file", work.resolve("rock.glb").toString(), "as", "model3D", "license", "CC0-1.0", "origin", "the test");
			check(!r.error, "a model: " + r.text());
			List<?> nodes = LspJson.list(r.json(), "nodes3D");
			check(nodes.size() == 1, "one node: " + r.text());
			rockNode = String.valueOf(nodes.get(0));
			check(!rockNode.endsWith(":node3D:1"), "not the run's node id: " + rockNode);
			r = c.call("import_media", "file", work.resolve("rock.glb").toString(), "as", "model3D", "license", "Whatever-1.0");
			check(r.error && r.text().contains("Unknown licence"), "an unknown licence name: " + r.text());

			// ---- import_package
			r = c.call("import_package", "package", pack.toString(), "list", true);
			check(!r.error, "listed: " + r.text());
			List<?> files = LspJson.list(r.json(), "files");
			check(files.size() >= 3, "its files: " + r.text());
			for (Object f : files) if (!"LICENSE.txt".equals(LspJson.str(f, "path"))) check("CC0-1.0".equals(LspJson.str(f, "license")), "CC0 by its LICENSE: " + f);
			r = c.call("import_package", "package", pack.toString());
			check(!r.error, "a package folder: " + r.text());
			check(LspJson.list(r.json(), "taken").size() >= 3, "the model, the picture and the sound came in: " + r.text());
			packNodes = LspJson.list(r.json(), "nodes3D");
			check(!packNodes.isEmpty(), "its model is a node: " + r.text());
			check(LspJson.str(r.json(), "folder") != null, "told to keep the folder: " + r.text());
			r = c.call("import_package", "package", work.resolve("pack.zip").toString(), "files", List.of("models/boulder.glb"), "background", true);
			check(!r.error && LspJson.list(r.json(), "taken").size() == 1, "one file of a ZIP: " + r.text());
			check(LspJson.str(r.json(), "into").startsWith("bg:"), "into the background: " + r.text());
			r = c.call("import_package", "package", unlicensed.toString());
			check(r.error && r.text().contains("license"), "no licence, nothing taken: " + r.text());
			r = c.call("import_package", "package", work.resolve("hand.png").toString());
			check(r.error && r.text().contains("import_media"), "one file is import_media's: " + r.text());

			r = c.call("save_stack");
			check(!r.error, "saved: " + r.text());

			// ---- exports (of the stack as saved)
			r = c.call("export_stack", "format", "hypercard", "to", "Game HC");
			check(!r.error, "a HyperCard stack: " + r.text());
			check(new File(LspJson.str(r.json(), "file")).isFile(), "its file: " + r.text());
			r = c.call("export_stack", "format", "hypercard", "to", "Game HC");
			check(r.error && r.text().contains("already"), "nothing written over: " + r.text());
			r = c.call("export_stack", "format", "web", "to", "Game Web");
			check(!r.error && new File(work.toFile(), "Game Web/index.html").isFile() && new File(work.toFile(), "Game Web/Game.hzb").isFile(), "for the web: " + r.text());
			r = c.call("export_stack", "format", "apple", "to", "Game App", "bundleId", "net.example.game");
			if (r.error && r.text().contains("template is missing")) System.out.println("(no Apple app template here: skipped) " + r.text());
			else check(!r.error && new File(work.toFile(), "Game App/HZPlayer.xcodeproj").isDirectory() && "net.example.game".equals(LspJson.str(r.json(), "bundleId")), "an Apple app's project: " + r.text());
			r = c.call("export_stack", "format", "apple", "to", "Bad App", "bundleId", "no dots");
			check(r.error && r.text().contains("bundle ID"), "a bad bundle ID: " + r.text());
			r = c.call("export_stack", "format", "pdf", "to", "x");
			check(r.error && r.text().contains("format"), "an unknown format: " + r.text());
		}

		// ---- what save_stack wrote, opened again
		String xml = xmlOf(game);
		check(xml.contains("crsr") && zipHas(game, "crsr_128"), "the cursor's resource and its picture");
		check(xml.matches("(?s).*crsr.*7.*3.*") , "its hot spot");
		if (fontFamily != null) check(xml.contains("sfnt") && xml.contains(fontFamily), "the font: " + fontFamily);
		check(xml.contains("ANIM") && zipHas(game, "ANIM_"), "the GIF");
		check(xml.contains("<buttonMedia"), "a button's media");
		if (movieDone) check(xml.contains("VIDE") && zipHas(game, "VIDE_"), "the movie");
		check(xml.contains("CC0-1.0"), "the ledger has the licences");
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("open_stack", "path", game.getPath(), "run_startup", false);
			check(!r.error, "opened: " + r.text());
			r = c.call("get_scene3d");
			check(!r.error && r.text().contains(rockNode), "the model kept its key " + rockNode + ": " + r.text());
			for (Object k : packNodes) check(r.text().contains(String.valueOf(k)), "the package's node kept its key " + k);
			check(!r.text().contains("Junk"), "the run's node was not saved");

			// ---- export_movie of a card timeline, and get_card listing it
			Path tl = work.resolve("Timeline.hzb");
			NavigationTest.copyDir(TestData.file("formats/timeline-values.hzb").toPath(), tl);
			r = c.call("open_stack", "path", tl.toString(), "run_startup", false);
			check(!r.error, "a stack with a timeline: " + r.text());
			r = c.call("get_card");
			check(!r.error && r.text().contains("\"Values\""), "get_card lists the card's timeline: " + r.text());
			r = c.call("export_movie", "timeline", "Nope", "scope", "card", "file", "nope.gif");
			check(r.error, "no such timeline: " + r.text());
			r = c.call("export_movie", "timeline", "Values", "scope", "card", "file", "values.gif", "fps", 10);
			if (r.error && r.text().contains("FFmpeg")) System.out.println("(no FFmpeg: export_movie skipped) " + r.text());
			else {
				check(!r.error, "a GIF of the timeline: " + r.text());
				File gif = new File(LspJson.str(r.json(), "file"));
				check(gif.isFile() && gif.length() > 0 && gif.getName().equals("values.gif"), "its file: " + gif);
				byte[] head = Files.readAllBytes(gif.toPath());
				check(new String(head, 0, 3, StandardCharsets.US_ASCII).equals("GIF"), "a GIF");
			}
		}
		System.out.println("HzMcpImportExportTest: ok");
	}
}
