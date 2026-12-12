import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * CREDITS.txt for exported works (ENGINE-ASSETS-SPEC-ja.md §7.4, F4): a stack's asset ledger written where an app or web
 * export puts the work, with the credits the licences ask for, every asset taken in and its licence, and the licence
 * documents that came with the packages (Licenses/). Nothing is written for a stack with no ledger.
 */
final class AssetCredits {
	private AssetCredits() {}

	static final String FILE = "CREDITS.txt", FOLDER = "Licenses";

	/** The ledger's credits and documents into dir (its CREDITS.txt and Licenses/); false when there is nothing to write */
	static boolean write(AssetLedger l, String work, Path dir) throws IOException {
		if (l == null || l.rows.isEmpty()) return false;
		StringBuilder b = new StringBuilder();
		b.append(work).append('\n').append("=".repeat(Math.max(3, Math.min(60, work.length())))).append("\n\n");
		String credits = l.credits();
		if (!credits.isEmpty()) b.append("Credits\n-------\n").append(credits).append("\n\n");
		b.append("Assets taken in (source, licence, author)\n------------------------------------------\n");
		java.util.Set<String> lines = new java.util.LinkedHashSet<>();
		for (AssetLedger.Row r : l.rows) {
			StringBuilder line = new StringBuilder();
			line.append(r.source.isEmpty() ? r.ref : r.source).append(" — ").append(r.license);
			if (!r.author.isEmpty()) line.append(" — ").append(r.author);
			if (!r.origin.isEmpty()) line.append(" — ").append(r.origin);
			if (r.text > 0 && l.texts.containsKey(r.text)) line.append(" — ").append(FOLDER).append('/').append(name(r.text));
			lines.add(line.toString()); // (one line however many files an asset became)
		}
		for (String line : lines) b.append(line).append('\n');
		Files.writeString(dir.resolve(FILE), b.toString(), StandardCharsets.UTF_8);
		if (!l.texts.isEmpty()) {
			Path f = dir.resolve(FOLDER);
			Files.createDirectories(f);
			for (Map.Entry<Integer,String> e : l.texts.entrySet()) Files.writeString(f.resolve(name(e.getKey())), e.getValue(), StandardCharsets.UTF_8);
		}
		return true;
	}
	private static String name(int n) { return "license-" + n + ".txt"; }

	/** The ledgers of the stacks in a folder (a portable program's: stack folders and .hzb files, three levels down) into it */
	static void addTo(File folder) throws IOException {
		List<File> stacks = new ArrayList<>();
		find(folder, stacks, 0);
		AssetLedger merged = new AssetLedger();
		String work = folder.getName();
		for (File s : stacks) {
			String xml = stackXml(s);
			AssetLedger l = xml == null ? null : ledgerIn(xml);
			if (l == null) continue;
			for (AssetLedger.Row r : l.rows) merged.put(r.copy(), r.text == 0 ? null : l.texts.get(r.text));
			if (stacks.size() == 1) work = s.getName().replaceAll("\\.hzb$", "");
		}
		write(merged, work, folder.toPath());
	}
	private static void find(File dir, List<File> out, int depth) {
		File[] in = dir.listFiles();
		if (in == null || depth > 3) return;
		for (File f : in) {
			if (f.isDirectory()) { if (new File(f, "_stack.xml").isFile()) out.add(f); else find(f, out, depth + 1); }
			else if (f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb")) out.add(f);
		}
	}
	/** A stack's _stack.xml text (a folder or a single-file .hzb), or null */
	static String stackXml(File stack) {
		try {
			if (stack.isDirectory()) return Files.readString(new File(stack, "_stack.xml").toPath(), StandardCharsets.UTF_8);
			try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack)) {
				java.util.zip.ZipEntry e = z.getEntry("_stack.xml");
				return e == null ? null : new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8);
			}
		} catch (IOException e) { return null; }
	}
	/** The asset ledger in a stack's XML, or null */
	static AssetLedger ledgerIn(String xml) {
		int a = xml.indexOf("<assetLedger");
		if (a < 0) return null;
		int e = xml.indexOf("</assetLedger>", a);
		String part = e < 0 ? xml.substring(a, xml.indexOf('>', a) + 1) : xml.substring(a, e + "</assetLedger>".length());
		try {
			XmlIn r = Platform.get().xmlIn(new java.io.StringReader(part));
			while (r.hasNext()) if (r.next() == XmlIn.START_ELEMENT && r.getLocalName().equals("assetLedger")) return AssetLedger.read(r);
		} catch (XmlException x) { return null; }
		return null;
	}
}
