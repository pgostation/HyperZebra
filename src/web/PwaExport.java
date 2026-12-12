import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * The web export as an app for phones (INPUT-TOUCH-PWA-SPEC-ja.md §5): a web app manifest, its icons, the page's head for
 * home screens, and the service worker stamped with this export's version and files so that the page opens offline and an
 * export put on the server later is offered as a new version.
 * <pre>
 *   manifest.webmanifest            name, short_name, start_url, display (the stack's webDisplay), orientation, colours, icons
 *   icons/icon-192.png icon-512.png maskable-512.png apple-touch-icon.png
 *   sw.js                           VERSION and FILES filled in (the player's sw.js has "dev" and none: it only adds headers)
 *   index.html                      &lt;link rel="manifest"&gt;, theme-color, the home screen's title and icon, viewport-fit=cover,
 *                                   the stack's name as the title, data-pwa, data-orientation
 * </pre>
 * The icons are the stack's own (icon.png beside its _stack.xml, the one the Finder shows), else its first card's picture,
 * else its name's first letter.
 */
final class PwaExport {
	private PwaExport(){}

	static final String MANIFEST = "manifest.webmanifest", ICONS = "icons";

	/** The export's folder made an app: call when every other file is in it (they are listed for the offline cache) */
	static void write(OStack stack, Path folder) throws IOException {
		// (a player of before - or a stand-in without its sw.js - cannot keep the files: no app then, the page as it was)
		Path sw0 = folder.resolve("sw.js");
		if (!Files.isRegularFile(sw0)) return;
		String worker0 = new String(Files.readAllBytes(sw0), StandardCharsets.UTF_8);
		if (!worker0.contains("const VERSION = \"dev\";") || !worker0.contains("const FILES = [];")) return;
		String name = stack.name == null || stack.name.isBlank() ? "HyperZebra" : stack.name.trim();
		String shortName = name.length() <= 12 ? name : name.substring(0, 12).trim();
		String orientation = stack.orientation == null || stack.orientation.isEmpty() ? "any" : stack.orientation;
		String display = stack.webDisplay == null || stack.webDisplay.isEmpty() ? "fullscreen" : stack.webDisplay;
		BufferedImage art = StackIcon.art(stack);
		Color back = StackIcon.edgeColour(art);
		String backText = String.format("#%02x%02x%02x", back.getRed(), back.getGreen(), back.getBlue());

		Path icons = folder.resolve(ICONS);
		Files.createDirectories(icons);
		ImageIO.write(StackIcon.icon(art, 192, false, back), "png", icons.resolve("icon-192.png").toFile());
		ImageIO.write(StackIcon.icon(art, 512, false, back), "png", icons.resolve("icon-512.png").toFile());
		ImageIO.write(StackIcon.icon(art, 512, true, back), "png", icons.resolve("maskable-512.png").toFile());
		ImageIO.write(StackIcon.icon(art, 180, false, back), "png", icons.resolve("apple-touch-icon.png").toFile());

		String manifest = "{\n"
			+ "  \"name\": " + json(name) + ",\n"
			+ "  \"short_name\": " + json(shortName) + ",\n"
			+ "  \"start_url\": \"index.html\",\n"
			+ "  \"scope\": \"./\",\n"
			+ "  \"display\": " + json(display) + ",\n"
			+ "  \"orientation\": " + json(orientation) + ",\n"
			+ "  \"background_color\": " + json(backText) + ",\n"
			+ "  \"theme_color\": " + json(backText) + ",\n"
			+ "  \"icons\": [\n"
			+ "    {\"src\": \"icons/icon-192.png\", \"sizes\": \"192x192\", \"type\": \"image/png\"},\n"
			+ "    {\"src\": \"icons/icon-512.png\", \"sizes\": \"512x512\", \"type\": \"image/png\"},\n"
			+ "    {\"src\": \"icons/maskable-512.png\", \"sizes\": \"512x512\", \"type\": \"image/png\", \"purpose\": \"maskable\"}\n"
			+ "  ]\n}\n";
		Files.write(folder.resolve(MANIFEST), manifest.getBytes(StandardCharsets.UTF_8));

		// the page's head
		Path index = folder.resolve("index.html");
		String page = new String(Files.readAllBytes(index), StandardCharsets.UTF_8);
		String head = "<link rel=\"manifest\" href=\"" + MANIFEST + "\">\n"
			+ "<meta name=\"theme-color\" content=\"" + backText + "\">\n"
			+ "<meta name=\"mobile-web-app-capable\" content=\"yes\">\n"
			+ "<meta name=\"apple-mobile-web-app-capable\" content=\"yes\">\n"
			+ "<meta name=\"apple-mobile-web-app-status-bar-style\" content=\"black-translucent\">\n"
			+ "<meta name=\"apple-mobile-web-app-title\" content=\"" + html(shortName) + "\">\n"
			+ "<link rel=\"apple-touch-icon\" href=\"" + ICONS + "/apple-touch-icon.png\">\n"
			+ "<link rel=\"icon\" href=\"" + ICONS + "/icon-192.png\">\n";
		page = page.replaceFirst("(<meta name=\"viewport\" content=\")([^\"]*)\"", "$1$2, viewport-fit=cover\"");
		page = page.replaceFirst("<title>[^<]*</title>", java.util.regex.Matcher.quoteReplacement("<title>" + html(name) + "</title>\n" + head));
		page = page.replaceFirst("<html( [^>]*)?>", "<html$1" + java.util.regex.Matcher.quoteReplacement(" data-pwa=\"1\"" + (orientation.equals("any") ? "" : " data-orientation=\"" + orientation + "\"")) + ">");
		Files.write(index, page.getBytes(StandardCharsets.UTF_8));

		// the service worker: this export's version and its files (kept for offline)
		List<String> files = new ArrayList<>();
		try (var walk = Files.walk(folder)) {
			for (Path p : (Iterable<Path>) walk::iterator) {
				if (!Files.isRegularFile(p)) continue;
				String rel = folder.relativize(p).toString().replace(File.separatorChar, '/');
				if (rel.equals("sw.js") || rel.equals("README.txt") || rel.startsWith(".")) continue;
				files.add(rel);
			}
		}
		java.util.Collections.sort(files);
		Path sw = folder.resolve("sw.js");
		String worker = new String(Files.readAllBytes(sw), StandardCharsets.UTF_8);
		StringBuilder list = new StringBuilder("[");
		for (int i = 0; i < files.size(); i++) list.append(i == 0 ? "" : ", ").append(json(files.get(i)));
		list.append("]");
		String version = Long.toString(System.currentTimeMillis(), 36) + "-" + Integer.toHexString(java.util.Objects.hash(files, Files.size(index)));
		worker = worker.replace("const VERSION = \"dev\";", "const VERSION = " + json(version) + ";").replace("const FILES = [];", "const FILES = " + list + ";");
		Files.write(sw, worker.getBytes(StandardCharsets.UTF_8));
	}


	static String json(String s) {
		StringBuilder b = new StringBuilder("\"");
		for (char c : s.toCharArray()) {
			switch (c) {
				case '"': b.append("\\\""); break;
				case '\\': b.append("\\\\"); break;
				case '\n': b.append("\\n"); break;
				default: if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
			}
		}
		return b.append('"').toString();
	}
	private static String html(String s) { return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;"); }
}
