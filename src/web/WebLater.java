import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Export for Web: the files a page can download after its stack has started. The big pictures, sounds, movies and 3D models of
 * a stack the page carries that its first card does not use go beside the page (later/<the stack's place>/<their path>) in
 * place of in its .hzb, so the page starts once the rest of the stack has come. The page then fetches them one after another
 * while the stack plays, and one the stack reads before it came at once, the player waiting for it (LaterFiles; player.js
 * laterChannel). Their list goes into index.html as JSON (script), in the order the page fetches them: as the stack's cards
 * name them.
 */
final class WebLater {
	private WebLater() {}

	/** The folder beside the page the files go into */
	static final String FOLDER = "later";
	/** A file smaller than this stays in the stack: a request of its own would cost more than its bytes */
	static final long MIN_FILE = 32 * 1024;
	/** A stack whose files that could wait come to less than this stays whole */
	static final long MIN_TOTAL = 1024 * 1024;

	/** A file left for later: the stack it belongs to (its place beside the page, as data-stack and data-others name it), its
	 *  path in the stack, its size */
	record Entry(String stack, String path, long size) {}

	/** The kinds of file that can wait: pictures, sounds, movies, 3D models and their textures */
	private static final Set<String> KINDS = Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp", "pict", "pct", "tif", "tiff",
		"wav", "aif", "aiff", "aifc", "ogg", "oga", "opus", "mp3", "m4a", "aac", "flac", "mid", "midi",
		"mp4", "m4v", "mov", "webm", "glb", "gltf", "bin", "ktx2", "hdr", "exr", "obj", "fbx", "usdz");

	/** Whether a file of a stack may come later (its kind and size): not the stack's XML, its translations, the extensions it
	 *  carries, fonts or resources read as it opens */
	static boolean mayWait(String path, long size) {
		if (size < MIN_FILE || path.equals("_stack.xml") || path.equals("mimetype") || path.endsWith("/")) return false;
		String lower = path.toLowerCase(Locale.ROOT);
		if (lower.startsWith("languages/") || lower.startsWith(ThirdPartyExtension.EMBEDDED_FOLDER.toLowerCase(Locale.ROOT) + "/")) return false;
		String base = lower.substring(lower.lastIndexOf('/') + 1);
		int dot = base.lastIndexOf('.');
		String kind = dot < 0 ? "" : base.substring(dot + 1);
		if (kind.equals("data")) return base.startsWith("snd_"); // (a sampled sound kept as its resource's data)
		return KINDS.contains(kind);
	}

	/** The folder's name for this page: FOLDER, unless a file or folder of the stack's work beside it has that name */
	static String folderFor(List<String> others) {
		String name = FOLDER;
		for (int n = 2; taken(others, name); n++) name = FOLDER + "-" + n;
		return name;
	}
	private static boolean taken(List<String> others, String name) {
		for (String o : others) if (o.equals(name) || o.startsWith(name + "/")) return true;
		return false;
	}

	/**
	 * The packed stack at {@code page/place} without the files that can come later, which go to {@code page/folder/place/…}.
	 * Returns them in the order the page should fetch them; none (and the stack as it was) when it is not a stack, or when they
	 * come to less than MIN_TOTAL.
	 */
	static List<Entry> split(Path page, String place, String folder) throws IOException {
		File packed = page.resolve(place).toFile();
		List<Entry> out = new ArrayList<>();
		if (!packed.isFile()) return out;
		String xml;
		Map<String, Long> sizes = new HashMap<>();
		try (ZipFile zip = new ZipFile(packed, StandardCharsets.UTF_8)) {
			ZipEntry stackXml = zip.getEntry("_stack.xml");
			if (stackXml == null) return out;
			xml = new String(zip.getInputStream(stackXml).readAllBytes(), StandardCharsets.UTF_8);
			for (java.util.Enumeration<? extends ZipEntry> en = zip.entries(); en.hasMoreElements(); ) {
				ZipEntry e = en.nextElement();
				if (!e.isDirectory() && e.getSize() >= 0) sizes.put(e.getName(), e.getSize());
			}
		} catch (java.util.zip.ZipException e) {
			return out; // (not a ZIP: a file beside the stack the scripts name)
		}
		Named named = new Named(xml);
		long total = 0;
		for (Map.Entry<String, Long> e : sizes.entrySet()) {
			if (!mayWait(e.getKey(), e.getValue()) || named.byFirstCard(e.getKey())) continue;
			out.add(new Entry(place, e.getKey(), e.getValue()));
			total += e.getValue();
		}
		if (total < MIN_TOTAL) return new ArrayList<>();
		out.sort(Comparator.comparingInt((Entry e) -> named.firstAt(e.path())).thenComparingLong(Entry::size).thenComparing(Entry::path));
		// the stack's files into a folder, those for later out of it, and the rest packed again in its place
		Path work = Files.createTempDirectory(page, ".later.");
		try {
			unzip(packed, work.toFile());
			for (Entry e : out) {
				Path to = page.resolve(folder).resolve(place).resolve(e.path());
				Files.createDirectories(to.getParent());
				Files.move(work.resolve(e.path()), to, StandardCopyOption.REPLACE_EXISTING);
			}
			StackBundle.packFolder(work.toFile(), packed);
		} finally {
			WebExport.deleteTree(work);
		}
		return out;
	}

	/** The stack's entries into a folder (none outside it) */
	private static void unzip(File zip, File folder) throws IOException {
		Path root = folder.toPath().toAbsolutePath().normalize();
		try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new java.io.FileInputStream(zip), StandardCharsets.UTF_8)) {
			for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
				String n = e.getName();
				if (n.equals("mimetype")) continue;
				Path to = root.resolve(n).normalize();
				if (!to.startsWith(root) || to.equals(root)) continue;
				if (e.isDirectory()) { Files.createDirectories(to); continue; }
				Files.createDirectories(to.getParent());
				Files.copy(z, to, StandardCopyOption.REPLACE_EXISTING);
				if (e.getTime() > 0) to.toFile().setLastModified(e.getTime());
			}
		}
	}

	/**
	 * What a stack's XML names. The first card (the first card element) and its background: the files they name by path (their
	 * pictures, their 3D models), by the ID of the resource (a button's icon, a sound or a movie of a timeline) or by its name
	 * in quotes (a script that plays it by name) stay in the stack, as the card shows with them. The others are fetched in the order
	 * the XML first names them, so the next cards' files come first.
	 */
	static final class Named {
		private final String xml, firstCard;
		/** the resources of the stack's media list by file: id, name */
		private final Map<String, String[]> media = new HashMap<>();
		/** where the media list starts (names there are the list's own, not a use) */
		private final int mediaAt;
		private static final Pattern MEDIA = Pattern.compile("(?s)<media>\\s*<id>\\s*(-?\\d+)\\s*</id>\\s*<type>[^<]*</type>\\s*<name>([^<]*)</name>\\s*<file>([^<]*)</file>");

		Named(String xml) {
			this.xml = xml;
			Matcher m = MEDIA.matcher(xml);
			int first = -1;
			while (m.find()) {
				if (first < 0) first = m.start();
				media.put(unescape(m.group(3).trim()), new String[]{m.group(1), unescape(m.group(2))});
			}
			mediaAt = first < 0 ? xml.length() : first;
			String card = element(xml, "card", null);
			String background = null;
			if (card != null) {
				Matcher bg = Pattern.compile("<background>\\s*(-?\\d+)\\s*</background>").matcher(card);
				if (bg.find()) background = element(xml, "background", bg.group(1));
			}
			firstCard = (card == null ? "" : card) + (background == null ? "" : background);
		}

		/** Whether the first card or its background names the file */
		boolean byFirstCard(String path) { return names(firstCard, path, 0, firstCard.length()) >= 0; }

		/** Where the XML first names the file (before its media list), or Integer.MAX_VALUE */
		int firstAt(String path) {
			int at = names(xml, path, 0, mediaAt);
			return at < 0 ? Integer.MAX_VALUE : at;
		}

		/** Where text (from, to) first names the file: by its path, its resource's ID or its resource's name in quotes; else -1 */
		private int names(String text, String path, int from, int to) {
			int best = Integer.MAX_VALUE;
			for (String form : new String[]{path, escape(path)}) {
				int at = text.indexOf(form, from);
				if (at >= 0 && at < to) best = Math.min(best, at);
			}
			String[] r = media.get(path);
			if (r != null) {
				for (String form : new String[]{"<icon>" + r[0] + "</icon>", "resource=\"" + r[0] + "\""}) {
					int at = text.indexOf(form, from);
					if (at >= 0 && at < to) best = Math.min(best, at);
				}
				if (!r[1].isBlank()) for (String q : new String[]{"\"", "&quot;"}) {
					for (String n : new String[]{r[1], escape(r[1])}) {
						int at = indexOfIgnoreCase(text, q + n + q, from);
						if (at >= 0 && at < to) best = Math.min(best, at);
					}
				}
			}
			return best == Integer.MAX_VALUE ? -1 : best;
		}

		/** The element <tag> whose first child is <id>id</id> (any id when null): the first one, with its end tag */
		private static String element(String xml, String tag, String id) {
			Pattern start = Pattern.compile("<" + tag + ">\\s*<id>\\s*" + (id == null ? "-?\\d+" : Pattern.quote(id)) + "\\s*</id>");
			Matcher m = start.matcher(xml);
			if (!m.find()) return null;
			int end = xml.indexOf("</" + tag + ">", m.end());
			return xml.substring(m.start(), end < 0 ? xml.length() : end);
		}
		private static int indexOfIgnoreCase(String text, String what, int from) {
			int at = text.indexOf(what, from);
			if (at >= 0) return at;
			return text.toLowerCase(Locale.ROOT).indexOf(what.toLowerCase(Locale.ROOT), from);
		}
		private static String escape(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
		private static String unescape(String s) { return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&"); }
	}

	/** The list for the page: a script element of JSON index.html carries (player.html reads it as #hz-later) */
	static String script(String folder, List<Entry> entries) {
		StringBuilder s = new StringBuilder("<script type=\"application/json\" id=\"hz-later\">{\"folder\":").append(json(folder)).append(",\"files\":[");
		for (int i = 0; i < entries.size(); i++) {
			Entry e = entries.get(i);
			s.append(i == 0 ? "" : ",").append("\n{\"stack\":").append(json(e.stack())).append(",\"path\":").append(json(e.path())).append(",\"size\":").append(e.size()).append('}');
		}
		return s.append("]}</script>").toString();
	}

	/** index.html with the list in its head */
	static String withScript(String page, String script) {
		int head = page.indexOf("</head>");
		if (head >= 0) return page.substring(0, head) + script + "\n" + page.substring(head);
		Matcher html = Pattern.compile("<html\\b[^>]*>").matcher(page);
		return html.find() ? page.substring(0, html.end()) + "\n" + script + page.substring(html.end()) : script + "\n" + page;
	}

	/** A JSON string; "<" as \\u003c, so that no "</script>" ends the element early */
	static String json(String v) {
		StringBuilder s = new StringBuilder("\"");
		for (int i = 0; i < v.length(); i++) {
			char c = v.charAt(i);
			switch (c) {
				case '"': s.append("\\\""); break;
				case '\\': s.append("\\\\"); break;
				case '<': s.append("\\u003c"); break;
				default:
					if (c < 0x20 || c == 0x2028 || c == 0x2029) s.append(String.format("\\u%04x", (int) c));
					else s.append(c);
			}
		}
		return s.append('"').toString();
	}
}
