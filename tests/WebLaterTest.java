import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * Export for Web's files for later (WebLater, LaterFiles): the stack's big pictures, sounds and 3D models its first card does
 * not use go beside the page (later/<stack>/<path>) and out of its .hzb, listed in index.html in the order the page fetches
 * them; the first card's own files, small files and the stack's translations stay; a stack with less than 1 MB of them stays
 * whole. The player reads a later file through the stack's source as if it were in the stack (once), also when it unpacks
 * the stack for the 68K player.
 */
public class WebLaterTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static byte[] bytes(int n, int seed) {
		byte[] b = new byte[n];
		new java.util.Random(seed).nextBytes(b);
		return b;
	}

	/** The later files as the browser's page gives them, here from the export's folder on the disk */
	static final class DiskLater implements LaterFiles.Source {
		final File page; final String folder; final Map<String, List<String>> lists = new HashMap<>();
		final List<String> taken = new ArrayList<>();
		DiskLater(File page) throws Exception {
			this.page = page;
			String html = new String(Files.readAllBytes(new File(page, "index.html").toPath()), StandardCharsets.UTF_8);
			Matcher f = Pattern.compile("\"folder\":\"([^\"]*)\"").matcher(html);
			folder = f.find() ? f.group(1) : "later";
			Matcher m = Pattern.compile("\\{\"stack\":\"([^\"]*)\",\"path\":\"([^\"]*)\",\"size\":(\\d+)\\}").matcher(html);
			while (m.find()) lists.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(m.group(2));
		}
		@Override public List<String> paths(String store) { return lists.getOrDefault(store, List.of()); }
		@Override public byte[] take(String store, String path) {
			taken.add(path);
			try { return Files.readAllBytes(new File(page, folder + "/" + store + "/" + path).toPath()); }
			catch (java.io.IOException e) { return null; }
		}
	}

	/** A card picture: noise (so that it stays big as a PNG) with a square of one colour in the middle */
	static byte[] picture(int rgb, int seed) throws java.io.IOException {
		java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(512, 342, java.awt.image.BufferedImage.TYPE_INT_RGB);
		java.util.Random r = new java.util.Random(seed);
		for (int y = 0; y < 342; y++) for (int x = 0; x < 512; x++) im.setRGB(x, y, Math.abs(x - 256) < 60 && Math.abs(y - 171) < 60 ? rgb : r.nextInt(0x1000000));
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		javax.imageio.ImageIO.write(im, "png", out);
		return out.toByteArray();
	}

	/**
	 * For tools/wasm-core/later-browser.cjs: the Probe stack without its parts, the first card's picture blue in the middle,
	 * the second card's red (a file for later), with a sound and a model nothing names (for later too), exported with the
	 * project's web player into the folder given.
	 */
	static void web(File page) throws Exception {
		Path dir = Files.createTempDirectory("hzweblater");
		try {
			Path stackDir = dir.resolve("Later Check.hzb");
			NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stackDir);
			Path xml = stackDir.resolve("_stack.xml");
			String text = new String(Files.readAllBytes(xml), StandardCharsets.UTF_8).replaceAll("(?s)<part>.*?</part>", "");
			text = text.replaceFirst("(<card>\\s*<id>3001</id>\\s*)<bitmap></bitmap>", "$1<bitmap>BMAP_3001.png</bitmap>");
			text = text.replaceFirst("(<card>\\s*<id>3002</id>\\s*)<bitmap></bitmap>", "$1<bitmap>BMAP_3002.png</bitmap>");
			Files.write(xml, text.getBytes(StandardCharsets.UTF_8));
			Files.write(stackDir.resolve("BMAP_3001.png"), picture(0x0000ff, 1));
			Files.write(stackDir.resolve("BMAP_3002.png"), picture(0xff0000, 2));
			Files.write(stackDir.resolve("SND_9000.wav"), bytes(800_000, 3));
			Files.createDirectories(stackDir.resolve("assets/3d"));
			Files.write(stackDir.resolve("assets/3d/abc.glb"), bytes(300_000, 4));
			PlayerLoop.setUp(new PlayerSim(), "en");
			OStack stack = new OStack(null);
			stack.rsrc = new Rsrc(stack);
			HZ.setStack(stack);
			check(HeadlessStacks.open(stack, stackDir.toString(), false), "the stack opened");
			List<String> notes = WebExport.export(stack, new File("build/wasm-core/web-player"), page);
			System.out.println("exported " + page + " " + notes);
		} finally {
			WebExport.deleteTree(dir);
		}
	}

	public static void main(String[] args) throws Exception {
		if (args.length == 2 && args[0].equals("--web")) { web(new File(args[1])); return; }
		// the list's JSON in a script element: nothing in a name ends the element early
		check(WebLater.json("a</script>\"\\b").equals("\"a\\u003c/script>\\\"\\\\b\""), "JSON: " + WebLater.json("a</script>\"\\b"));
		check(WebLater.mayWait("BMAP_3002.png", 600_000) && WebLater.mayWait("assets/3d/x.glb", 40_000) && WebLater.mayWait("SND_129.data", 50_000),
			"pictures, models and sampled sounds may wait");
		check(!WebLater.mayWait("small.png", 1000) && !WebLater.mayWait("Languages/ja.po", 900_000) && !WebLater.mayWait("_stack.xml", 3_000_000)
			&& !WebLater.mayWait("_extensions/x/big.png", 900_000) && !WebLater.mayWait("font.ttf", 900_000) && !WebLater.mayWait("FONT_1.data", 900_000),
			"small files, translations, the XML, extensions, fonts stay");
		check(WebLater.folderFor(List.of("Movie.mov", "later/")).equals("later-2") && WebLater.folderFor(List.of("Home.hzb")).equals("later"), "the folder's name");

		Path dir = Files.createTempDirectory("hzweblater");
		try {
			run(dir);
		} finally {
			WebExport.deleteTree(dir);
			LaterFiles.source = null;
		}
		System.out.println("WebLaterTest OK");
	}

	static void run(Path dir) throws Exception {
		Path stackDir = dir.resolve("Probe.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stackDir);
		Path xml = stackDir.resolve("_stack.xml");
		String text = new String(Files.readAllBytes(xml), StandardCharsets.UTF_8);
		// the first card's picture, its background's, the second card's; a sound the first card's script plays by name, one
		// nothing names, a 3D model nothing names, a small picture and a big translation
		text = text.replaceFirst("(<card>\\s*<id>3001</id>\\s*)<bitmap></bitmap>", "$1<bitmap>BMAP_3001.png</bitmap>");
		text = text.replaceFirst("(<card>\\s*<id>3002</id>\\s*)<bitmap></bitmap>", "$1<bitmap>BMAP_3002.png</bitmap>");
		text = text.replaceFirst("(<background>\\s*<id>2001</id>\\s*)<bitmap></bitmap>", "$1<bitmap>BMAP_2001.png</bitmap>");
		text = text.replaceFirst("(<card>\\s*<id>3001</id>[\\s\\S]*?)<script></script>", "$1<script>on openCard\nplay &quot;Intro&quot;\nend openCard</script>");
		text = text.replace("</stackfile>", "<media>\n\t\t<id>9000</id>\n\t\t<type>SND</type>\n\t\t<name>Theme</name>\n\t\t<file>SND_9000.wav</file>\n\t</media>\n"
			+ "<media>\n\t\t<id>9001</id>\n\t\t<type>SND</type>\n\t\t<name>Intro</name>\n\t\t<file>SND_9001.wav</file>\n\t</media>\n</stackfile>");
		// the second card's 3D: a model with one of its materials changed (read with the stack's XML: Hozuki Night's models)
		text = text.replaceFirst("(<card>\\s*<id>3002</id>[\\s\\S]*?<background>2001</background>)", "$1\n\t\t<world3d>\n<scene3d>\n"
			+ "<node3d kind=\"model\" id=\"1\" name=\"Thing\" position=\"0,0,0\" rotation=\"0,0,0,1\" asset=\"assets/3d/thing.glb\" file=\"thing.glb\">\n"
			+ "<material3d slot=\"2\" color=\"#FFFF0000\"/>\n</node3d>\n</scene3d>\n</world3d>");
		check(text.contains("BMAP_3001.png") && text.contains("BMAP_3002.png") && text.contains("BMAP_2001.png") && text.contains("play &quot;Intro&quot;")
			&& text.contains("assets/3d/thing.glb"), "the stack was changed");
		Files.write(xml, text.getBytes(StandardCharsets.UTF_8));
		Map<String, byte[]> files = new java.util.LinkedHashMap<>();
		files.put("BMAP_3001.png", bytes(200_000, 1));
		files.put("BMAP_2001.png", bytes(150_000, 2));
		files.put("BMAP_3002.png", bytes(600_000, 3));
		files.put("SND_9000.wav", bytes(700_000, 4));
		files.put("SND_9001.wav", bytes(100_000, 5));
		files.put("assets/3d/abc.glb", bytes(500_000, 6));
		GltfTest.Made made = GltfTest.model(null, null); // (materials "Painted" and "Green"; big enough to wait with spaces in its JSON)
		files.put("assets/3d/thing.glb", GltfTest.glb(made.json + " ".repeat(40_000), made.bin));
		files.put("small.png", bytes(10_000, 7));
		files.put("Languages/ja.po", ("msgid \"x\"\nmsgstr \"y\"\n" + "#".repeat(100_000)).getBytes(StandardCharsets.UTF_8));
		for (Map.Entry<String, byte[]> e : files.entrySet()) {
			Path p = stackDir.resolve(e.getKey());
			Files.createDirectories(p.getParent());
			Files.write(p, e.getValue());
		}

		PlayerLoop.setUp(new PlayerSim(), "en");
		OStack stack = new OStack(null);
		stack.rsrc = new Rsrc(stack);
		HZ.setStack(stack);
		check(HeadlessStacks.open(stack, stackDir.toString(), false), "the stack opened");

		File player = Files.createDirectories(dir.resolve("WebPlayer")).toFile();
		for (String n : WebExport.PLAYER_FILES) Files.write(new File(player, n).toPath(), ("<html lang=\"en\"><head><title>t</title></head><body>player file " + n + "</body></html>").getBytes(StandardCharsets.UTF_8));
		WebExport.Options options = new WebExport.Options();
		options.pwa = false;
		File out = dir.resolve("Probe Web").toFile();
		WebExport.export(stack, player, out, options);
		String file = WebExport.stackFileName(stack);

		// beside the page: the second card's picture, the sound nothing names, the model, each as it was
		for (String p : List.of("BMAP_3002.png", "SND_9000.wav", "assets/3d/abc.glb", "assets/3d/thing.glb")) {
			File f = new File(out, "later/" + file + "/" + p);
			check(f.isFile() && java.util.Arrays.equals(Files.readAllBytes(f.toPath()), files.get(p)), "later: " + p);
		}
		// in the stack: the first card's and its background's pictures, the sound its script plays, small files, translations
		try (ZipFile zip = new ZipFile(new File(out, file))) {
			for (String p : List.of("BMAP_3001.png", "BMAP_2001.png", "SND_9001.wav", "small.png", "Languages/ja.po", "_stack.xml"))
				check(zip.getEntry(p) != null, "still in the stack: " + p);
			for (String p : List.of("BMAP_3002.png", "SND_9000.wav", "assets/3d/abc.glb", "assets/3d/thing.glb"))
				check(zip.getEntry(p) == null, "not in the stack: " + p);
			List<String> names = new ArrayList<>();
			zip.stream().forEach(e -> names.add(e.getName()));
			check(names.get(0).equals("mimetype") && names.get(1).equals("_stack.xml"), "packed again as a stack: " + names.subList(0, 2));
			check(java.util.Arrays.equals(zip.getInputStream(zip.getEntry("BMAP_3001.png")).readAllBytes(), files.get("BMAP_3001.png")), "the first card's picture as it was");
		}
		String page = new String(Files.readAllBytes(new File(out, "index.html").toPath()), StandardCharsets.UTF_8);
		int script = page.indexOf("<script type=\"application/json\" id=\"hz-later\">");
		check(script > 0 && script < page.indexOf("</head>"), "the list is in the page's head: " + page);
		// fetched as the cards name them (the second card's picture first), then the rest by size
		int a = page.indexOf("\"BMAP_3002.png\""), t = page.indexOf("\"assets/3d/thing.glb\""), b = page.indexOf("\"assets/3d/abc.glb\""), c = page.indexOf("\"SND_9000.wav\"");
		check(a > 0 && a < t && t < b && b < c, "the order: " + page.substring(script));
		check(page.contains("\"size\":600000"), "sizes listed");
		String readme = new String(Files.readAllBytes(new File(out, "README.txt").toPath()), StandardCharsets.UTF_8);
		check(readme.contains("later/: 4 big files"), "README.txt names the folder: " + readme);

		// the player: a later file read through the stack as if it were in it, asked for once
		DiskLater disk = new DiskLater(out);
		LaterFiles.source = disk;
		OStack again = new OStack(null);
		again.rsrc = new Rsrc(again);
		HZ.setStack(again);
		check(HeadlessStacks.open(again, new File(out, file).getPath(), false), "the exported stack opens");
		check(disk.taken.isEmpty(), "nothing fetched as it opens: " + disk.taken);
		check(java.util.Arrays.equals(HzImages.bytes(again, "BMAP_3002.png"), files.get("BMAP_3002.png")), "the second card's picture");
		check(java.util.Arrays.equals(HzImages.bytes(again, "BMAP_3002.png"), files.get("BMAP_3002.png")) && disk.taken.equals(List.of("BMAP_3002.png")), "asked for once: " + disk.taken);
		check(java.util.Arrays.equals(HzImages.bytes(again, "BMAP_3001.png"), files.get("BMAP_3001.png")) && disk.taken.size() == 1, "the stack's own from the stack");
		boolean listed = false;
		for (String p : HeadlessStacks.sourceOf(again).paths()) listed |= p.equals("SND_9000.wav");
		check(listed, "the later files are among the stack's");
		check(HzImages.bytes(again, "nothing.png") == null && disk.taken.size() == 1, "a file it has not: not asked for");
		check(!disk.taken.contains("assets/3d/thing.glb"), "a later card's model with a changed material is not read as the stack opens");
		OMaterial3D green = null;
		OCard second = OCard.getOCard(again, 3002, false);
		if (second != null && second.world3d != null && second.world3d.scene3d != null)
			for (ONode3D n : second.world3d.scene3d.nodes) if (n.name.equals("Thing")) green = n.materialObject(1, false);
		check(green != null, "the changed material was read");
		check(green.getShortName().equals("material3D \"Green\"") && disk.taken.contains("assets/3d/thing.glb"), "named from the model once it comes: " + green.getShortName());
		check("255,0,0".equals(green.property("color")), "its colour: " + green.property("color"));

		// the 68K player's folder of the stack's files leaves them out; they are still read through the stack
		HeadlessStacks.unpack = true;
		try {
			Path copy = dir.resolve("unpack");
			Files.createDirectories(copy);
			Files.copy(new File(out, file).toPath(), copy.resolve(file));
			OStack unpacked = new OStack(null);
			unpacked.rsrc = new Rsrc(unpacked);
			HZ.setStack(unpacked);
			check(HeadlessStacks.open(unpacked, copy.resolve(file).toString(), false), "opened unpacked");
			File folder = copy.resolve("_unpacked").resolve(file).toFile();
			check(new File(folder, "BMAP_3001.png").isFile() && !new File(folder, "BMAP_3002.png").exists(), "the folder has the stack's own files only");
			check(java.util.Arrays.equals(HzImages.bytes(unpacked, "SND_9000.wav"), files.get("SND_9000.wav")), "a later file read through the stack");
		} finally { HeadlessStacks.unpack = false; }
		LaterFiles.source = null;

		// off, or less than 1 MB of them: the stack whole
		options = new WebExport.Options();
		options.pwa = false;
		options.later = false;
		File off = dir.resolve("Off Web").toFile();
		HZ.setStack(stack);
		WebExport.export(stack, player, off, options);
		check(!new File(off, "later").exists() && !new String(Files.readAllBytes(new File(off, "index.html").toPath()), StandardCharsets.UTF_8).contains("hz-later"), "off: no later files");
		try (ZipFile zip = new ZipFile(new File(off, file))) { check(zip.getEntry("BMAP_3002.png") != null, "off: all in the stack"); }
		for (String p : List.of("BMAP_3002.png", "SND_9000.wav")) Files.delete(stackDir.resolve(p));
		File small = dir.resolve("Small Web").toFile();
		WebExport.export(stack, player, small, new WebExport.Options());
		check(!new File(small, "later").exists(), "under 1 MB: no later files");
		try (ZipFile zip = new ZipFile(new File(small, file))) { check(zip.getEntry("assets/3d/abc.glb") != null, "under 1 MB: the model in the stack"); }
	}
}
