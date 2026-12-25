import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * hz mcp's search_stacks: text found in the stacks of a folder (the open stack's by default) and the folders in it, without
 * opening them: each stack's text form is read as hz cat reads it (StackFiles.Source: a packed .hzb, a folder stack, a stack
 * in the text form for git), its scripts (.hts), the text of its fields (.txt) and the names of its objects (name elements).
 * Nothing is written; a stack protected with a password is passed over (said so). Done here, attached or not.
 */
final class HzMcpSearch {
	private HzMcpSearch() {}

	static final List<String> KINDS = List.of("scripts", "text", "names");
	private static final Pattern NAME = Pattern.compile("<name>([^<]*)</name>");

	static Map<String, Object> search(Map<String, Object> a, File defaultFolder) throws HzMcp.ToolError {
		String text = HzMcp.needText(a, "text");
		Pattern p = HzMcp.searchPattern(text, HzMcp.bool(a, "regex", false), HzMcp.bool(a, "case_sensitive", false));
		String folderArg = HzMcp.str(a, "folder");
		File folder = folderArg != null && !folderArg.isBlank() ? new File(folderArg) : defaultFolder;
		if (folder == null) throw new HzMcp.ToolError("folder: where the stacks are (no stack is open to take its folder from)");
		folder = folder.getAbsoluteFile();
		if (!folder.isDirectory()) throw new HzMcp.ToolError("folder: " + folder.getPath() + " is not a folder");
		int depth = HzMcp.num(a, "depth", 2);
		if (depth < 0 || depth > 6) throw new HzMcp.ToolError("depth: the folders in folders looked in, 0 to 6 (default 2)");
		int max = HzMcp.num(a, "max_results", 200);
		if (max < 1 || max > 2000) throw new HzMcp.ToolError("max_results: 1 to 2000 (default 200)");
		int maxStacks = HzMcp.num(a, "max_stacks", 200);
		if (maxStacks < 1 || maxStacks > 2000) throw new HzMcp.ToolError("max_stacks: 1 to 2000 (default 200)");
		List<String> in = new ArrayList<>();
		for (Object k : LspJson.list(a, "in")) {
			String s = String.valueOf(k);
			if (!KINDS.contains(s)) throw new HzMcp.ToolError("in: scripts, text or names, not " + s);
			if (!in.contains(s)) in.add(s);
		}
		if (in.isEmpty()) in.addAll(List.of("scripts", "text"));

		List<File> stacks = new ArrayList<>();
		boolean[] more = {false};
		find(folder, depth, stacks, maxStacks, more);
		List<Object> matches = new ArrayList<>(), passed = new ArrayList<>();
		Map<String, Integer> perStack = new LinkedHashMap<>();
		int found = 0;
		for (File f : stacks) {
			Map<String, byte[]> files;
			try {
				StackFiles.Source src = new StackFiles.Source(f);
				if (!src.textForm) {
					byte[] xml = src.read("_stack.xml");
					if (xml != null) {
						try { StackFiles.openable(xml); }
						catch (IOException locked) { passed.add(LspJson.obj("stack", f.getPath(), "why", "protected with a password")); continue; }
					}
				}
				files = src.textFiles();
			} catch (IOException | XmlException | StackFiles.NotAStack | RuntimeException e) {
				passed.add(LspJson.obj("stack", f.getPath(), "why", e.getMessage() == null ? e.toString() : e.getMessage()));
				continue;
			}
			int here = 0;
			for (Map.Entry<String, byte[]> e : files.entrySet()) {
				String path = e.getKey();
				String kind = path.endsWith(".hts") ? "scripts" : path.endsWith(".txt") ? "text" : path.endsWith(".xml") ? "names" : null;
				if (kind == null || !in.contains(kind)) continue;
				String body = new String(e.getValue(), StandardCharsets.UTF_8);
				if (kind.equals("names")) {
					Matcher nm = NAME.matcher(body);
					while (nm.find()) {
						String name = unescape(nm.group(1));
						if (!p.matcher(name).find()) continue;
						found++; here++;
						if (matches.size() < max) matches.add(LspJson.obj("stack", f.getPath(), "in", "name", "object", objectOf(path), "text", shorten(name)));
					}
					continue;
				}
				String[] lines = body.split("\n", -1);
				for (int i = 0; i < lines.length; i++) {
					if (!p.matcher(lines[i]).find()) continue;
					found++; here++;
					if (matches.size() >= max) continue;
					Map<String, Object> m = LspJson.obj("stack", f.getPath(), "in", kind.equals("scripts") ? "script" : "text", "object", objectOf(path), "line", i + 1, "text", shorten(lines[i].strip()));
					matches.add(m);
				}
			}
			if (here > 0) perStack.put(f.getPath(), here);
		}
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("folder", folder.getPath());
		m.put("stacksSearched", stacks.size() - passed.size());
		if (more[0]) m.put("stacksNote", "only the first " + maxStacks + " stacks were searched (max_stacks)");
		m.put("count", found);
		m.put("stacksWithIt", perStack);
		m.put("matches", matches);
		if (found > matches.size()) m.put("truncated", "the first " + matches.size() + " of " + found + " (max_results)");
		if (!passed.isEmpty()) m.put("passedOver", passed);
		m.put("note", "Read from the stacks' files: changes not saved yet are not in them. object: a key as the tools take it once the stack is "
			+ "open (open_stack); a field's text on a card is \"card:<id> field <id>\".");
		return m;
	}

	/** The stacks under folder (packed .hzb files, folder stacks, stacks in the text form), not inside one another */
	private static void find(File dir, int depth, List<File> out, int max, boolean[] more) {
		File[] list = dir.listFiles();
		if (list == null) return;
		java.util.Arrays.sort(list);
		for (File f : list) {
			if (out.size() >= max) { more[0] = true; return; }
			String n = f.getName();
			if (n.startsWith(".") || n.startsWith("._")) continue;
			if (StackBundle.inWorkBase(f)) continue; // (the app's own working copies)
			if (f.isFile()) {
				if (n.toLowerCase(Locale.ROOT).endsWith(".hzb")) out.add(f);
				continue;
			}
			if (!f.isDirectory()) continue;
			if (new File(f, "_stack.xml").isFile() || StackBundle.isTextForm(f)) { out.add(f); continue; }
			if (depth > 0) find(f, depth - 1, out, max, more);
		}
	}

	/** The object a text-form file is of: "stack", "card:1000", "card:1000:button:12", "bg:100:field:3"; a field's text on a
	 *  card "card:1000 field 17" */
	static String objectOf(String path) {
		String[] parts = path.split("/");
		String file = parts[parts.length - 1];
		String base = file.replaceFirst("\\.(hts|xml|txt)$", "");
		if (parts.length == 1) return base.equals("stack") ? "stack" : base;
		if (parts.length != 3) return path;
		String kind = parts[0].equals("cards") ? "card" : parts[0].equals("backgrounds") ? "bg" : parts[0].replaceFirst("s$", "");
		String id = parts[1];
		if (base.equals("card") || base.equals("background") || base.equals(kind)) return kind + ":" + id;
		int dash = base.lastIndexOf('-');
		if (dash > 0) {
			String part = base.substring(0, dash), n = base.substring(dash + 1);
			if (file.endsWith(".txt")) return kind + ":" + id + " " + part + " " + n;
			return kind + ":" + id + ":" + part + ":" + n;
		}
		return path;
	}

	private static String shorten(String s) { return s.length() > 200 ? s.substring(0, 200) + " …" : s; }

	private static String unescape(String s) {
		if (s.indexOf('&') < 0) return s;
		return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
	}

}
