import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The text form of a stack for git (StackText, GIT-TEXT-FORMAT-SPEC-ja.md) on the command line:
 *
 *   hz unpack <stack> [<folder>]   a stack file (.hzb ZIP) or an old .hzb folder into the text form
 *   hz pack <folder> <file.hzb>    a text-form (or old) folder into a stack file
 *   hz cat <stack>                 the text form as one text (git's textconv for .hzb files: git diff reads them)
 *   hz check <stack>               what a merge may have broken: conflict marks, ids used twice, files left over, and
 *                                  whether the stack opens
 *
 * The stack given is only read, except by unpack into the same folder (an old .hzb folder made a text-form one: its
 * _stack.xml goes once the files are written) and into a text-form folder given as the place (made the same as the stack).
 */
final class HzStackText {
	private HzStackText() {}

	static final String GITATTRIBUTES =
		"# HyperZebra stack in the text form (hz unpack): scripts and texts are merged line by line, pictures never\n"
		+ "*.hts text eol=lf diff=hypertalk\n"
		+ "*.txt text eol=lf\n"
		+ "*.xml text eol=lf\n"
		+ "*.png binary\n*.jpg binary\n*.gif binary\n*.ppat binary\n*.pict binary\n*.snd binary\n*.mp3 binary\n*.wav binary\n*.aiff binary\n";

	static int main(String command, String[] a) {
		PrintStream out = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
		PrintStream err = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true, StandardCharsets.UTF_8);
		List<String> args = new ArrayList<>();
		boolean fix = false, json = false;
		for (String s : a) {
			if (s.equals("--help") || s.equals("-h")) { HzCli.printHelp(out); return HzCli.OK; }
			if (s.equals("--fix") && command.equals("check")) { fix = true; continue; }
			if (s.equals("--json") && command.equals("check")) { json = true; continue; }
			if (s.startsWith("--")) { err.println("hz " + command + ": unknown option " + s); return HzCli.USAGE; }
			args.add(s);
		}
		try {
			switch (command) {
				case "unpack":
					if (args.size() < 1 || args.size() > 2) return usage(err, "hz unpack <stack> [<folder>]");
					return unpack(new File(args.get(0)), args.size() > 1 ? new File(args.get(1)) : null, out, err);
				case "pack":
					if (args.size() != 2) return usage(err, "hz pack <folder> <file.hzb>");
					return pack(new File(args.get(0)), new File(args.get(1)), out, err);
				case "cat":
					if (args.size() != 1) return usage(err, "hz cat <stack>");
					return cat(new File(args.get(0)), out);
				case "check":
					if (args.size() != 1) return usage(err, "hz check [--fix] [--json] <stack>");
					return check(new File(args.get(0)), fix, json, out, err);
				default:
					return HzCli.USAGE;
			}
		} catch (StackFiles.NotAStack e) {
			err.println("hz " + command + ": " + e.getMessage());
			return HzCli.NO_STACK;
		} catch (Refused e) {
			err.println("hz " + command + ": " + e.getMessage());
			return e.code;
		} catch (IOException | XmlException e) {
			err.println("hz " + command + ": " + e.getMessage());
			return HzCli.FAILED;
		}
	}

	/** What unpack, pack or check would not do, and the exit code it gives */
	static final class Refused extends Exception {
		private static final long serialVersionUID = 1L;
		final int code;
		Refused(int code, String message) { super(message); this.code = code; }
	}

	static int usage(PrintStream err, String line) {
		err.println("usage: " + line + " (hz help tells more)");
		return HzCli.USAGE;
	}

	// ------------------------------------------------------------------------------------------------ unpack

	static int unpack(File in, File into, PrintStream out, PrintStream err) throws IOException, XmlException, StackFiles.NotAStack, Refused {
		Unpacked u = unpackTo(in, into, true);
		out.println("Unpacked " + in.getPath() + " into " + u.to().getPath() + ": " + u.cards() + " card(s), " + u.scripts() + " script(s), " + u.textFiles() + " text file(s)");
		return HzCli.OK;
	}

	/** What unpack made: where, whether in place or over a text-form folder that was there, and how much */
	record Unpacked(File to, boolean inPlace, boolean replaced, int cards, int scripts, int textFiles, int otherFiles) {}

	/**
	 * A stack file (or an old .hzb folder) into the text form. into null: the old folder itself. A text-form folder given as
	 * the place is made the same as the stack only when mayReplace (hz unpack does; hz mcp asks for replace).
	 */
	static Unpacked unpackTo(File in, File into, boolean mayReplace) throws IOException, XmlException, StackFiles.NotAStack, Refused {
		StackFiles.Source src = new StackFiles.Source(in);
		if (src.textForm) throw new Refused(HzCli.USAGE, src.path + " is in the text form already");
		if (into == null && src.zip) throw new Refused(HzCli.USAGE, "give the folder to unpack " + in.getName() + " into (hz unpack <file.hzb> <folder>)");
		// new parts, cards and backgrounds of this stack get ids that two people adding one each do not both get (§5)
		LinkedHashMap<String, byte[]> files = StackText.split(StackText.withMergeSafeIds(StackFiles.openable(src.read("_stack.xml"))));
		File target = into == null ? src.path : into.getAbsoluteFile();
		boolean inPlace = target.getCanonicalFile().equals(src.path.getCanonicalFile()), replaced = false;
		int others = 0;
		if (inPlace) {
			for (String p : files.keySet()) {
				if (new File(target, p.replace('/', File.separatorChar)).exists()) throw new Refused(HzCli.FAILED, p + " is in the folder already: not overwritten");
			}
			for (Map.Entry<String, byte[]> e : files.entrySet()) if (!e.getKey().equals(StackText.MARKER)) StackFiles.write(target, e.getKey(), e.getValue());
			StackFiles.write(target, StackText.MARKER, files.get(StackText.MARKER)); // the marker last: the folder is a text-form one from here
			Files.delete(new File(target, "_stack.xml").toPath());
		} else {
			if (target.isFile()) throw new Refused(HzCli.USAGE, target + " is a file, not a folder");
			String[] there = target.list();
			if (there != null && there.length > 0) {
				boolean onlyDot = true;
				for (String n : there) if (!n.startsWith(".")) onlyDot = false;
				if (!onlyDot && !new File(target, StackText.MARKER).isFile())
					throw new Refused(HzCli.FAILED, target + " is not empty and not a stack in the text form: nothing written");
				if (!onlyDot && !mayReplace)
					throw new Refused(HzCli.FAILED, target + " is a stack in the text form already (a git checkout?): replace makes it the same as the stack "
						+ "(its files that are not the stack's go; git's own files at the top stay)");
				replaced = !onlyDot;
				// a text-form folder (a git checkout): made the same as the stack. git's own files at the top stay
				for (String n : there) if (!n.startsWith(".")) CliSession.deleteTree(new File(target, n).toPath());
			}
			LinkedHashMap<String, byte[]> otherFiles = src.otherFiles();
			others = otherFiles.size();
			for (Map.Entry<String, byte[]> e : otherFiles.entrySet()) StackFiles.write(target, e.getKey(), e.getValue());
			for (Map.Entry<String, byte[]> e : files.entrySet()) if (!e.getKey().equals(StackText.MARKER)) StackFiles.write(target, e.getKey(), e.getValue());
			StackFiles.write(target, StackText.MARKER, files.get(StackText.MARKER));
		}
		File attributes = new File(target, ".gitattributes");
		if (!attributes.exists()) Files.writeString(attributes.toPath(), GITATTRIBUTES);
		File ignore = new File(target, ".gitignore"); // what HyperZebra writes there for editors (ScriptFolder), not the stack
		if (!ignore.exists()) Files.writeString(ignore.toPath(), ScriptFolder.HIDDEN_FILES);
		int cards = 0, scripts = 0;
		for (String p : files.keySet()) {
			if (p.startsWith("cards/") && p.endsWith("/card.xml")) cards++;
			if (p.endsWith(".hts")) scripts++;
		}
		return new Unpacked(target, inPlace, replaced, cards, scripts, files.size(), others);
	}

	// ------------------------------------------------------------------------------------------------ pack

	static int pack(File in, File packed, PrintStream out, PrintStream err) throws IOException, XmlException, StackFiles.NotAStack, Refused {
		packTo(in, packed);
		out.println("Packed " + in.getPath() + " into " + packed.getAbsoluteFile().getPath());
		return HzCli.OK;
	}

	/** A text-form (or old) folder into a stack file */
	static void packTo(File in, File packed) throws IOException, XmlException, StackFiles.NotAStack, Refused {
		StackFiles.Source src = new StackFiles.Source(in);
		if (src.zip) throw new Refused(HzCli.USAGE, in.getPath() + " is a stack file already");
		File target = packed.getAbsoluteFile();
		if (target.isDirectory()) throw new Refused(HzCli.USAGE, target + " is a folder");
		if (target.getParentFile() != null) target.getParentFile().mkdirs();
		byte[] xml = src.xml();
		LinkedHashMap<String, byte[]> others = src.otherFiles();
		Path staging = Files.createTempDirectory(target.getParentFile().toPath(), ".hz-pack-");
		try {
			File folder = staging.resolve(src.path.getName().isEmpty() ? "Stack.hzb" : src.path.getName()).toFile();
			folder.mkdirs();
			for (Map.Entry<String, byte[]> e : others.entrySet()) StackFiles.write(folder, e.getKey(), e.getValue());
			Files.write(new File(folder, "_stack.xml").toPath(), xml);
			StackBundle.packFolder(folder, target);
		} finally {
			CliSession.deleteTree(staging);
		}
	}

	// ------------------------------------------------------------------------------------------------ cat

	static int cat(File in, PrintStream out) throws IOException, XmlException, StackFiles.NotAStack {
		StackFiles.Source src = new StackFiles.Source(in);
		byte[] xml = src.textForm ? null : src.read("_stack.xml");
		if (xml != null) {
			try { StackFiles.openable(xml); }
			catch (IOException protectedStack) {
				out.println("==> _stack.xml (protected with a password) <==");
				out.println(xml.length + " bytes " + digest(xml));
				xml = null;
			}
		}
		if (src.textForm || xml != null) {
			for (Map.Entry<String, byte[]> e : src.textFiles().entrySet()) {
				out.println("==> " + e.getKey() + " <==");
				String t = new String(e.getValue(), StandardCharsets.UTF_8);
				out.print(t);
				if (!t.endsWith("\n")) out.println();
			}
		}
		LinkedHashMap<String, byte[]> others = src.otherFiles();
		if (!others.isEmpty()) {
			out.println("==> other files <==");
			for (String p : new java.util.TreeSet<>(others.keySet())) out.println(p + "  " + others.get(p).length + " bytes  " + digest(others.get(p)));
		}
		return HzCli.OK;
	}

	static String digest(byte[] b) {
		try {
			byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(b);
			StringBuilder s = new StringBuilder();
			for (int i = 0; i < 6; i++) s.append(String.format("%02x", d[i] & 0xff));
			return s.toString();
		} catch (java.security.NoSuchAlgorithmException e) {
			return "?";
		}
	}

	// ------------------------------------------------------------------------------------------------ check

	static int check(File in, boolean fix, boolean json, PrintStream out, PrintStream err) throws IOException, StackFiles.NotAStack, Refused {
		if (fix && !new StackFiles.Source(in).textForm) throw new Refused(HzCli.USAGE, "--fix: only a stack in the text form is fixed (hz unpack makes one)");
		Checked c = checkStack(in, fix);
		if (json) {
			Map<String, Object> m = LspJson.obj("ok", c.problems.isEmpty(), "stack", in.getAbsoluteFile().getPath());
			if (c.format != null) m.put("format", c.format);
			if (c.counts != null) { m.put("cards", c.counts[0]); m.put("backgrounds", c.counts[1]); }
			m.put("problems", new ArrayList<Object>(c.problems));
			m.put("warnings", new ArrayList<Object>(c.warnings));
			if (fix) m.put("fixed", new ArrayList<Object>(c.fixed));
			out.println(LspJson.write(m));
			return c.problems.isEmpty() ? HzCli.OK : HzCli.FAILED;
		}
		if (fix) {
			for (String f : c.fixed) out.println("fixed: " + f);
			if (c.fixed.isEmpty() && c.fixProblems == 0) out.println("nothing to fix");
			else if (!c.fixed.isEmpty()) out.println("(the files are fixed in the work tree: git add them to mark the conflicts resolved)");
		}
		if (c.format != null) out.println(c.format);
		for (String w : c.warnings) out.println("warning: " + w);
		for (String p : c.problems) out.println("problem: " + p);
		if (!c.problems.isEmpty()) { out.println(c.problems.size() + " problem(s) in " + in.getPath()); return HzCli.FAILED; }
		out.println("ok: " + in.getPath() + (c.counts == null ? "" : " (" + c.counts[0] + " card(s), " + c.counts[1] + " background(s))")
			+ (c.warnings.isEmpty() ? "" : ", " + c.warnings.size() + " warning(s)"));
		return HzCli.OK;
	}

	/** What check found: the fixes made (--fix), the warnings and problems, the stack's format line and its counts */
	static final class Checked {
		final List<String> fixed = new ArrayList<>(), warnings = new ArrayList<>(), problems = new ArrayList<>();
		/** Of the problems, those --fix gave */
		int fixProblems;
		String format;
		int[] counts;
	}

	/** What a merge may have broken, and whether the stack opens (a headless session: hz mcp runs it as a child process) */
	static Checked checkStack(File in, boolean fix) throws IOException, StackFiles.NotAStack {
		StackFiles.Source src = new StackFiles.Source(in);
		Checked c = new Checked();
		List<String> problems = c.problems, warnings = c.warnings;
		if (fix && src.textForm) {
			HzStackFix.Outcome o = HzStackFix.fix(src.path.toPath());
			c.fixed.addAll(o.fixed);
			warnings.addAll(o.warnings);
			problems.addAll(o.problems);
			c.fixProblems = o.problems.size();
		}
		HashSet<String> used = new HashSet<>();
		byte[] xml = null;
		if (src.textForm) {
			String marker = new String(src.read(StackText.MARKER), StandardCharsets.UTF_8).strip();
			if (!marker.equals(StackText.MARKER_LINE)) problems.add(StackText.MARKER + ": \"" + marker + "\" is not a text form this HyperZebra reads (" + StackText.MARKER_LINE + ")");
			// what git leaves in a file it could not merge
			for (Map.Entry<String, File> e : src.folderFiles().entrySet()) {
				String p = e.getKey();
				if (!(p.endsWith(".xml") || p.endsWith(".hts") || p.endsWith(".txt"))) continue;
				List<String> lines;
				try { lines = Files.readAllLines(e.getValue().toPath(), StandardCharsets.UTF_8); }
				catch (java.nio.charset.MalformedInputException bad) { problems.add(p + ": not UTF-8 text"); continue; }
				for (int i = 0; i < lines.size(); i++) {
					String l = lines.get(i);
					if (l.startsWith("<<<<<<<") || l.startsWith(">>>>>>>") || l.equals("=======") || l.startsWith("||||||| "))
						{ problems.add(p + ":" + (i + 1) + ": a merge conflict is not resolved (" + l.trim() + ")"); break; }
				}
			}
			try {
				ArrayList<String> order = new ArrayList<>();
				xml = StackText.assemble(src::read, StackText.table(), order);
				used.addAll(order);
			} catch (XmlException | IOException e) {
				problems.add(e.getMessage());
			}
			if (xml != null) for (String p : src.folderFiles().keySet()) {
				for (String own : StackFiles.OWN_FOLDERS) {
					if (p.startsWith(own) && !used.contains(p)) { warnings.add(p + ": not used by the stack (no include names it)"); break; }
				}
			}
		} else {
			try {
				xml = StackFiles.openable(src.read("_stack.xml"));
				StackText.split(xml); // (checks that the text form gives the same stack)
			} catch (XmlException | IOException e) {
				problems.add(e.getMessage());
				xml = null;
			}
		}
		int[] counts = null;
		if (xml != null) {
			try { counts = ids(xml, problems, warnings); }
			catch (XmlException e) { problems.add("_stack.xml: " + e.getMessage()); }
			if (problems.isEmpty()) {
				String[] format = {null};
				String failure = opens(src, xml, counts, format);
				if (failure != null) problems.add(failure);
				c.format = format[0];
			}
		}
		c.counts = counts;
		return c;
	}

	/** Ids used twice, cards of a background that is not there, field texts of fields that are not there. */
	static int[] ids(byte[] xml, List<String> problems, List<String> warnings) throws XmlException {
		StackText.Node root = StackText.parse(new String(xml, StandardCharsets.UTF_8)).get(0);
		HashMap<String, String> cards = new HashMap<>(), bgs = new HashMap<>();
		HashMap<String, StackText.Node> bgNodes = new HashMap<>();
		List<StackText.Node> cardNodes = new ArrayList<>();
		for (StackText.Node k : root.elements()) {
			if (!k.tag.equals("card") && !k.tag.equals("background")) continue;
			boolean bg = k.tag.equals("background");
			String id = leaf(k, "id");
			String where = (bg ? "backgrounds/" : "cards/") + id;
			HashMap<String, String> seen = bg ? bgs : cards;
			if (id == null) { problems.add("a " + k.tag + " without an id"); continue; }
			if (seen.put(id, where) != null) problems.add(where + ": two " + (bg ? "backgrounds" : "cards") + " have the id " + id);
			if (bg) bgNodes.put(id, k); else cardNodes.add(k);
			layerIds(k, where, problems);
		}
		for (String id : cards.keySet()) if (bgs.containsKey(id)) warnings.add("cards/" + id + ": a card and a background have the same id " + id);
		for (StackText.Node c : cardNodes) {
			String id = leaf(c, "id"), bg = leaf(c, "background");
			if (bg != null && !bgs.containsKey(bg)) problems.add("cards/" + id + ": its background " + bg + " is not in the stack");
			StackText.Node bgNode = bg == null ? null : bgNodes.get(bg);
			for (StackText.Node content : c.elements()) {
				if (!content.tag.equals("content")) continue;
				String layer = leaf(content, "layer"), fid = leaf(content, "id");
				boolean onBg = "background".equals(layer);
				StackText.Node owner = onBg ? bgNode : c;
				if (owner != null && fid != null && !hasField(owner, fid))
					warnings.add("cards/" + id + ": the text of " + (onBg ? "background " : "") + "field " + fid + ", which is not there");
			}
		}
		return new int[] {cards.size(), bgs.size()};
	}

	static void layerIds(StackText.Node layer, String where, List<String> problems) {
		HashSet<String> parts = new HashSet<>(), shapes = new HashSet<>();
		for (StackText.Node k : layer.elements()) {
			if (k.tag.equals("part")) {
				String id = leaf(k, "id");
				if (id != null && !parts.add(id)) problems.add(where + ": two buttons or fields have the id " + id);
			} else if (k.tag.equals("shape")) {
				String id = k.attr("id");
				if (id != null && !shapes.add(id)) problems.add(where + ": two shapes have the id " + id);
			}
		}
	}

	static boolean hasField(StackText.Node layer, String id) {
		for (StackText.Node k : layer.elements()) if (k.tag.equals("part") && id.equals(leaf(k, "id"))) return true;
		return false;
	}

	static String leaf(StackText.Node n, String tag) {
		StackText.Node c = n.child(tag);
		return c == null || c.hasElements() ? null : StackText.unescape(c.leaf()).trim();
	}

	/** Whether HyperZebra opens the stack (headless, a copy): null, or why not */
	static String opens(StackFiles.Source src, byte[] xml, int[] counts) { return opens(src, xml, counts, new String[1]); }

	/** opens; {@code format[0]} gets the line on the stack's file format (StackFormat.describe) */
	static String opens(StackFiles.Source src, byte[] xml, int[] counts, String[] format) {
		Path dir = null;
		try {
			dir = Files.createTempDirectory("hz-check-");
			File folder = dir.resolve("Check.hzb").toFile();
			folder.mkdirs();
			for (Map.Entry<String, byte[]> e : src.otherFiles().entrySet()) StackFiles.write(folder, e.getKey(), e.getValue());
			Files.write(new File(folder, "_stack.xml").toPath(), xml);
			CliSession session = new CliSession(false);
			session.setUp("en", false);
			OStack st = session.open(folder, false);
			format[0] = StackFormat.describe(st);
			if (counts != null && st.cardIdList.size() != counts[0]) return "the stack opens with " + st.cardIdList.size() + " card(s), not " + counts[0];
			return null;
		} catch (Exception e) {
			return "HyperZebra does not open the stack: " + e.getMessage();
		} finally {
			if (dir != null) try { CliSession.deleteTree(dir); } catch (IOException ignored) {}
		}
	}
}
