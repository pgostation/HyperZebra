import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * hz check --fix: puts right what a git merge of a text-form stack leaves when both sides added a button, field or shape
 * with the same id to one card or background (ids given one after another: OStack.mergeSafeIds off, or an older
 * HyperZebra). git calls the part's file "both added" (no common version) and merges what the two have in common, so
 * the two parts are taken from git itself (the index's stages 2 and 3), not from the conflict marks. Ours keeps the id;
 * theirs gets a free one, with its script, its include line and its field text. Files both sides changed (not added) and
 * conflicts in anything else are not touched: check reports them.
 */
final class HzStackFix {
	private HzStackFix() {}

	static final Pattern PART_FILE = Pattern.compile("(button|field|shape)-(\\d+)\\.xml");
	static final Pattern INCLUDE = Pattern.compile("\\t<hz-include file=\"((button|field|shape)-(\\d+)\\.xml)\"( name=\"[^\"]*\")?/>");
	static final Pattern CONTENT_ID = Pattern.compile("\\t\\t<id>(-?\\d+)</id>");
	static final Pattern TEXT_FILE = Pattern.compile("hz-file=\"((?:bg-)?field-(-?\\d+)\\.txt)\"");
	static final Pattern BACKGROUND = Pattern.compile("\\t<background>(\\d+)</background>");

	/** What was done, what could not be, and scripts to look at */
	static final class Outcome {
		final List<String> fixed = new ArrayList<>(), problems = new ArrayList<>(), warnings = new ArrayList<>();
	}

	// ------------------------------------------------------------------------------------------------ git

	static final class Git {
		final Path dir;
		/** path (relative to dir, '/') → the stages it has in the index (1 base, 2 ours, 3 theirs) */
		final TreeMap<String, HashSet<Integer>> unmerged = new TreeMap<>();
		Git(Path dir) { this.dir = dir; }

		byte[] run(String... args) throws IOException {
			List<String> cmd = new ArrayList<>();
			cmd.add("git");
			cmd.add("-C");
			cmd.add(dir.toString());
			cmd.addAll(List.of(args));
			Process p = new ProcessBuilder(cmd).redirectErrorStream(false).start();
			p.getOutputStream().close();
			byte[] out = p.getInputStream().readAllBytes();
			p.getErrorStream().readAllBytes();
			try { if (p.waitFor() != 0) return null; }
			catch (InterruptedException e) { Thread.currentThread().interrupt(); return null; }
			return out;
		}

		/** false: not in a git work tree, or git is not there */
		boolean read() {
			byte[] out;
			try { out = run("ls-files", "-u", "-z", "--", "."); }
			catch (IOException e) { return false; }
			if (out == null) return false;
			for (String entry : new String(out, StandardCharsets.UTF_8).split("\0")) {
				int tab = entry.indexOf('\t');
				if (tab < 0) continue;
				String[] f = entry.substring(0, tab).split(" ");
				if (f.length < 3) continue;
				unmerged.computeIfAbsent(entry.substring(tab + 1), k -> new HashSet<>()).add(Integer.parseInt(f[2]));
			}
			return true;
		}

		/** both sides added it: no base, ours and theirs */
		boolean bothAdded(String path) {
			HashSet<Integer> s = unmerged.get(path);
			return s != null && !s.contains(1) && s.contains(2) && s.contains(3);
		}
		boolean isUnmerged(String path) { return unmerged.containsKey(path); }

		byte[] stage(int n, String path) throws IOException {
			byte[] b = run("show", ":" + n + ":./" + path);
			if (b == null) throw new IOException("git has no stage " + n + " of " + path);
			return b;
		}
	}

	static List<String> lines(byte[] b) {
		String t = new String(b, StandardCharsets.UTF_8).replace("\r\n", "\n");
		if (t.endsWith("\n")) t = t.substring(0, t.length() - 1);
		ArrayList<String> out = new ArrayList<>();
		for (String l : t.split("\n", -1)) out.add(l);
		return out;
	}
	static List<String> lines(Path p) throws IOException { return lines(Files.readAllBytes(p)); }
	static void write(Path p, List<String> lines) throws IOException {
		Files.writeString(p, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
	}

	// ------------------------------------------------------------------------------------------------ fix

	static Outcome fix(Path root) throws IOException {
		Outcome o = new Outcome();
		Git git = new Git(root);
		if (!git.read()) { o.problems.add("--fix needs git: the stack is not in a git work tree, or git is not installed"); return o; }
		HashMap<String, Map<String, Integer>> bgRenames = new HashMap<>();
		for (String kind : new String[] {"backgrounds", "cards"}) {
			Path top = root.resolve(kind);
			if (!Files.isDirectory(top)) continue;
			List<String> ids = new ArrayList<>();
			try (java.util.stream.Stream<Path> s = Files.list(top)) { s.filter(Files::isDirectory).forEach(p -> ids.add(p.getFileName().toString())); }
			java.util.Collections.sort(ids);
			for (String id : ids) {
				boolean bg = kind.equals("backgrounds");
				Map<String, Integer> renamed = layer(root, git, kind + "/" + id, bg, bgRenames, o);
				if (bg) bgRenames.put(id, renamed);
			}
		}
		return o;
	}

	/** One card's or background's folder (rel: "cards/3001"); gives the parts renamed ("button-99" → the new id) */
	static Map<String, Integer> layer(Path root, Git git, String rel, boolean bg, Map<String, Map<String, Integer>> bgRenames, Outcome o) throws IOException {
		Path dir = root.resolve(rel);
		LinkedHashMap<String, Integer> renamed = new LinkedHashMap<>();
		HashMap<String, List<String>> theirXml = new HashMap<>();
		HashSet<Integer> used = new HashSet<>();
		List<String> names = new ArrayList<>();
		try (java.util.stream.Stream<Path> s = Files.list(dir)) { s.forEach(p -> names.add(p.getFileName().toString())); }
		java.util.Collections.sort(names);
		for (String n : names) { Matcher m = PART_FILE.matcher(n); if (m.matches()) used.add(Integer.parseInt(m.group(2))); }

		// 1. a part both sides added: two files, theirs with a free id
		for (String n : names) {
			Matcher m = PART_FILE.matcher(n);
			if (!m.matches() || !git.bothAdded(rel + "/" + n)) continue;
			String type = m.group(1), id = m.group(2);
			int to = freeId(used);
			List<String> ours = lines(git.stage(2, rel + "/" + n)), theirs = renumber(lines(git.stage(3, rel + "/" + n)), type, id, to);
			write(dir.resolve(n), ours);
			write(dir.resolve(type + "-" + to + ".xml"), theirs);
			renamed.put(type + "-" + id, to);
			theirXml.put(type + "-" + id, theirs);
			companion(git, dir, rel, type + "-" + id + ".hts", type + "-" + to + ".hts", ours, theirs);
			o.fixed.add(rel + ": " + type + " " + id + " was added on both sides: the one merged in is " + type + " " + to + " now");
		}

		// 2. the card's (background's) own file
		String own = bg ? "background.xml" : "card.xml";
		Path ownPath = dir.resolve(own);
		if (!Files.isRegularFile(ownPath)) return renamed;
		List<String> lines = lines(ownPath);
		String bgId = null;
		for (String l : lines) { Matcher m = BACKGROUND.matcher(l); if (m.matches()) bgId = m.group(1); }
		Map<String, Integer> bgRenamed = bg || bgId == null ? Map.of() : bgRenames.getOrDefault(bgId, Map.of());
		// (nothing renamed: still two sides that each only added parts, as the spread-out ids of hz unpack give them)
		if (renamed.isEmpty() && bgRenamed.isEmpty() && !lines.contains("=======")) return renamed;

		// conflicts both of whose sides only add includes and field texts: both kept, theirs following the new ids
		ArrayList<String> out = new ArrayList<>();
		boolean stuck = false, changed = false;
		for (int i = 0; i < lines.size(); i++) {
			String l = lines.get(i);
			if (!l.startsWith("<<<<<<<")) { out.add(l); continue; }
			ArrayList<String> ours = new ArrayList<>(), theirs = new ArrayList<>();
			int part = 0, j = i + 1;
			for (; j < lines.size() && !lines.get(j).startsWith(">>>>>>>"); j++) {
				String x = lines.get(j);
				if (x.startsWith("|||||||")) { part = 1; continue; }
				if (x.equals("=======")) { part = 2; continue; }
				if (part == 0) ours.add(x); else if (part == 2) theirs.add(x);
			}
			List<String> mapped = theirs;
			if (j < lines.size() && keepsBoth(ours) && keepsBoth(theirs)) mapped = follow(theirs, renamed, bgRenamed, bg);
			if (j >= lines.size() || !keepsBoth(ours) || !keepsBoth(theirs) || !disjoint(ours, mapped)) {
				for (int k = i; k <= Math.min(j, lines.size() - 1); k++) out.add(lines.get(k));
				i = j;
				stuck = true;
				continue;
			}
			out.addAll(ours);
			out.addAll(mapped);
			i = j;
			changed = true;
			if (renamed.isEmpty() && bgRenamed.isEmpty()) {
				List<String> parts = new ArrayList<>();
				for (String x : ours) { Matcher m = INCLUDE.matcher(x); if (m.matches()) parts.add(m.group(2) + " " + m.group(3)); }
				for (String x : mapped) { Matcher m = INCLUDE.matcher(x); if (m.matches()) parts.add(m.group(2) + " " + m.group(3)); }
				o.fixed.add(rel + ": the parts both sides added are both kept" + (parts.isEmpty() ? "" : " (" + String.join(", ", parts) + ")"));
			}
		}

		// what git merged as one (the same line on both sides) or put elsewhere: each renamed part included once more
		for (Map.Entry<String, Integer> e : renamed.entrySet()) {
			String type = e.getKey().substring(0, e.getKey().indexOf('-')), id = e.getKey().substring(e.getKey().indexOf('-') + 1);
			String oldFile = e.getKey() + ".xml", newFile = type + "-" + e.getValue() + ".xml";
			int first = -1, newOne = -1;
			List<Integer> olds = new ArrayList<>();
			for (int i = 0; i < out.size(); i++) {
				Matcher m = INCLUDE.matcher(out.get(i));
				if (!m.matches()) continue;
				if (m.group(1).equals(oldFile)) { olds.add(i); if (first < 0) first = i; }
				if (m.group(1).equals(newFile)) newOne = i;
			}
			if (newOne < 0 && olds.size() >= 2) { // two lines, one per side: the second is theirs
				out.set(olds.get(1), out.get(olds.get(1)).replace("file=\"" + oldFile + "\"", "file=\"" + newFile + "\""));
				changed = true;
			} else if (newOne < 0 && first >= 0) {
				String name = nameOf(theirXml.get(e.getKey()));
				out.add(first + 1, "\t<hz-include file=\"" + newFile + "\"" + (name == null ? "" : " name=\"" + name + "\"") + "/>");
				changed = true;
			} else if (newOne < 0) {
				o.problems.add(rel + "/" + own + ": no include of " + oldFile + " (add one for " + newFile + " by hand)");
			}
		}
		// the text of each field renamed: its own content element and text file
		changed |= contents(out, git, dir, rel, bg, renamed, false, o);
		if (!bg) changed |= contents(out, git, dir, rel, bg, bgRenamed, true, o);

		if (changed) write(ownPath, out);
		if (stuck) o.problems.add(rel + "/" + own + ": a merge conflict that is not two parts added (settle it by hand)");
		for (Map.Entry<String, Integer> e : renamed.entrySet()) {
			String type = e.getKey().substring(0, e.getKey().indexOf('-')), id = e.getKey().substring(e.getKey().indexOf('-') + 1);
			mentions(root, type, id, e.getValue(), rel, o);
		}
		return renamed;
	}

	/** The content elements of the fields renamed (onBg: background fields' texts on a card): one each for ours and theirs */
	static boolean contents(List<String> out, Git git, Path dir, String rel, boolean bg, Map<String, Integer> renamed, boolean onBgOfCard, Outcome o) throws IOException {
		boolean changed = false;
		for (Map.Entry<String, Integer> e : renamed.entrySet()) {
			if (!e.getKey().startsWith("field-")) continue;
			String id = e.getKey().substring(6);
			int to = e.getValue();
			List<int[]> blocks = new ArrayList<>();
			boolean hasNew = false;
			for (int i = 0; i < out.size(); i++) {
				if (!out.get(i).equals("\t<content>")) continue;
				int end = i;
				while (end < out.size() && !out.get(end).equals("\t</content>")) end++;
				List<String> block = out.subList(i, Math.min(end + 1, out.size()));
				boolean blockOnBg = bg ? !block.contains("\t\t<layer>card</layer>") : block.contains("\t\t<layer>background</layer>");
				if (blockOnBg == (bg || onBgOfCard)) {
					if (block.contains("\t\t<id>" + id + "</id>")) blocks.add(new int[] {i, end});
					if (block.contains("\t\t<id>" + to + "</id>")) hasNew = true;
				}
				i = end;
			}
			if (hasNew || blocks.isEmpty()) continue;
			int[] b = blocks.size() >= 2 ? blocks.get(1) : blocks.get(0);
			List<String> block = new ArrayList<>(out.subList(b[0], b[1] + 1));
			String oldText = null, newText = null;
			for (int k = 0; k < block.size(); k++) {
				String l = block.get(k);
				if (l.equals("\t\t<id>" + id + "</id>")) block.set(k, "\t\t<id>" + to + "</id>");
				Matcher t = TEXT_FILE.matcher(l);
				if (t.find()) {
					oldText = t.group(1);
					newText = oldText.replace("field-" + id + ".txt", "field-" + to + ".txt");
					block.set(k, l.replace("hz-file=\"" + oldText + "\"", "hz-file=\"" + newText + "\""));
				}
			}
			if (blocks.size() >= 2) { for (int k = 0; k < block.size(); k++) out.set(b[0] + k, block.get(k)); }
			else out.addAll(b[1] + 1, block); // git merged the two (the same lines): a second one for theirs
			if (oldText != null) {
				String p = rel + "/" + oldText;
				if (git.bothAdded(p)) {
					write(dir.resolve(oldText), lines(git.stage(2, p)));
					write(dir.resolve(newText), lines(git.stage(3, p)));
				} else if (Files.isRegularFile(dir.resolve(oldText))) {
					Files.copy(dir.resolve(oldText), dir.resolve(newText), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				}
			}
			changed = true;
		}
		return changed;
	}

	/** A script of a part added on both sides: each side's to its own file (or the one both had, copied) */
	static void companion(Git git, Path dir, String rel, String from, String to, List<String> ours, List<String> theirs) throws IOException {
		boolean theirsUses = uses(theirs, to), oursUses = uses(ours, from);
		String p = rel + "/" + from;
		if (git.bothAdded(p)) {
			write(dir.resolve(from), lines(git.stage(2, p)));
			write(dir.resolve(to), lines(git.stage(3, p)));
			return;
		}
		Path f = dir.resolve(from);
		if (!theirsUses || !Files.isRegularFile(f)) return;
		if (oursUses) Files.copy(f, dir.resolve(to), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		else Files.move(f, dir.resolve(to), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	}

	static boolean uses(List<String> xml, String file) {
		for (String l : xml) if (l.contains("hz-file=\"" + file + "\"")) return true;
		return false;
	}

	static String nameOf(List<String> xml) {
		if (xml == null) return null;
		for (String l : xml) {
			String t = l.trim();
			if (t.startsWith("<name>") && t.endsWith("</name>")) {
				String n = StackText.unescape(t.substring(6, t.length() - 7)).trim();
				return n.isEmpty() ? null : StackText.escape(n).replace("\"", "&quot;");
			}
			if (t.startsWith("name=\"")) return t.substring(6, t.lastIndexOf('"'));
		}
		return null;
	}

	/** Lines of a conflict both of whose sides can simply be kept: includes of parts and contents of fields, nothing else */
	static boolean keepsBoth(List<String> side) {
		boolean inContent = false;
		for (String l : side) {
			if (inContent) { if (l.equals("\t</content>")) inContent = false; continue; }
			if (l.equals("\t<content>")) { inContent = true; continue; }
			if (INCLUDE.matcher(l).matches() || l.isBlank()) continue;
			return false;
		}
		return !inContent;
	}

	/** whether no part is included on both sides (keeping both would put it in twice) */
	static boolean disjoint(List<String> ours, List<String> theirs) {
		HashSet<String> a = new HashSet<>();
		for (String l : ours) { Matcher m = INCLUDE.matcher(l); if (m.matches()) a.add(m.group(1)); }
		for (String l : theirs) { Matcher m = INCLUDE.matcher(l); if (m.matches() && a.contains(m.group(1))) return false; }
		return true;
	}

	/** Their side of a conflict with the new ids: include lines, and content elements of renamed fields */
	static List<String> follow(List<String> theirs, Map<String, Integer> renamed, Map<String, Integer> bgRenamed, boolean bg) {
		ArrayList<String> out = new ArrayList<>();
		for (int i = 0; i < theirs.size(); i++) {
			String l = theirs.get(i);
			Matcher m = INCLUDE.matcher(l);
			if (m.matches()) {
				Integer to = renamed.get(m.group(2) + "-" + m.group(3));
				out.add(to == null ? l : l.replace("file=\"" + m.group(1) + "\"", "file=\"" + m.group(2) + "-" + to + ".xml\""));
				continue;
			}
			if (!l.equals("\t<content>")) { out.add(l); continue; }
			int end = i;
			while (end < theirs.size() && !theirs.get(end).equals("\t</content>")) end++;
			List<String> block = new ArrayList<>(theirs.subList(i, Math.min(end + 1, theirs.size())));
			boolean onBg = bg ? !block.contains("\t\t<layer>card</layer>") : block.contains("\t\t<layer>background</layer>");
			Map<String, Integer> map = onBg && !bg ? bgRenamed : renamed;
			String fid = null;
			for (String b : block) { Matcher c = CONTENT_ID.matcher(b); if (c.matches()) fid = c.group(1); }
			Integer to = fid == null ? null : map.get("field-" + fid);
			if (to != null) {
				for (int k = 0; k < block.size(); k++) {
					String b = block.get(k);
					if (b.equals("\t\t<id>" + fid + "</id>")) block.set(k, "\t\t<id>" + to + "</id>");
					Matcher t = TEXT_FILE.matcher(b);
					if (t.find()) block.set(k, b.replace("field-" + fid + ".txt\"", "field-" + to + ".txt\""));
				}
			}
			out.addAll(block);
			i = end;
		}
		return out;
	}

	/** A part's lines with another id (its own id, its script file) */
	static List<String> renumber(List<String> lines, String type, String id, int to) {
		ArrayList<String> out = new ArrayList<>();
		boolean done = false;
		for (String l : lines) {
			if (!done && type.equals("shape") && (l.equals("\tid=\"" + id + "\"") || l.startsWith("<shape id=\"" + id + "\""))) {
				l = l.replaceFirst("id=\"" + id + "\"", "id=\"" + to + "\"");
				done = true;
			} else if (!done && !type.equals("shape") && l.equals("\t<id>" + id + "</id>")) {
				l = "\t<id>" + to + "</id>";
				done = true;
			}
			l = l.replace("hz-file=\"" + type + "-" + id + ".hts\"", "hz-file=\"" + type + "-" + to + ".hts\"");
			out.add(l);
		}
		return out;
	}

	static int freeId(HashSet<Integer> used) {
		for (int tries = 0; tries < 100000; tries++) {
			int id = 1 + (int) (Math.random() * 32767);
			if (used.add(id)) return id;
		}
		throw new IllegalStateException("no free part id");
	}

	/** Scripts that name the old id: they now mean the part that kept it */
	static void mentions(Path root, String type, String id, int to, String rel, Outcome o) throws IOException {
		Pattern p = Pattern.compile("(?i)\\b(" + (type.equals("field") ? "fld|field" : type.equals("button") ? "btn|button" : "shape") + ")\\s+id\\s+" + id + "\\b");
		List<Path> scripts = new ArrayList<>();
		try (java.util.stream.Stream<Path> s = Files.walk(root)) { s.filter(f -> f.toString().endsWith(".hts")).sorted().forEach(scripts::add); }
		for (Path f : scripts) {
			List<String> ls = lines(f);
			for (int i = 0; i < ls.size(); i++) {
				if (p.matcher(ls.get(i)).find())
					o.warnings.add(root.relativize(f).toString().replace('\\', '/') + ":" + (i + 1) + ": names " + type + " id " + id
						+ " (the one that kept the id; the one merged in is " + type + " id " + to + " in " + rel + ")");
			}
		}
	}
}
