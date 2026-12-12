import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * A stack as it is on disk, read without opening it: a stack file (.hzb ZIP), an old .hzb folder (_stack.xml) or a folder
 * in the text form (StackText, GIT-TEXT-FORMAT-SPEC-ja.md). The command line's hz unpack/pack/cat/check (HzStackText) and
 * the Godot converter (GodotExport, GodotReturn) read stacks through it. Needs the JVM's files and ZIP, no window
 * (layer jvm, src/layers.txt).
 */
final class StackFiles {
	private StackFiles() {}

	/** the folders only the text form writes into */
	static final String[] OWN_FOLDERS = {"cards/", "backgrounds/", "behaviors/"};

	static final class NotAStack extends Exception {
		private static final long serialVersionUID = 1L;
		NotAStack(String m) { super(m); }
	}

	// ------------------------------------------------------------------------------------------------ a stack given

	/** A stack on the command line: a stack file (ZIP), an old .hzb folder (_stack.xml) or a text-form folder (hzstack.txt). */
	static final class Source {
		final File path;
		final boolean zip, textForm;
		final Map<String, byte[]> entries; // the ZIP's

		Source(File given) throws IOException, NotAStack {
			File f = given.getAbsoluteFile();
			if (f.getName().equals("_stack.xml") || f.getName().equals(StackText.MARKER) || f.getName().equals(StackText.ROOT_FILE)) {
				if (f.getParentFile() != null) f = f.getParentFile();
			}
			path = f;
			if (!f.exists()) throw new NotAStack("No such stack: " + given.getPath());
			if (f.isFile()) {
				zip = true;
				textForm = false;
				entries = new LinkedHashMap<>();
				try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(Files.newInputStream(f.toPath()))) {
					for (java.util.zip.ZipEntry e; (e = in.getNextEntry()) != null; ) {
						if (e.isDirectory()) continue;
						String p = e.getName().replace('\\', '/');
						int slash = p.indexOf('/');
						if (slash > 0 && p.substring(0, slash).toLowerCase(Locale.ROOT).endsWith(".hzb")) p = p.substring(slash + 1);
						if (p.isEmpty() || p.startsWith("__MACOSX/")) continue;
						if (!safe(p)) throw new IOException("The stack file has an entry outside it: " + e.getName());
						entries.put(p, in.readAllBytes());
					}
				} catch (java.util.zip.ZipException e) {
					throw new NotAStack("Not a HyperZebra stack file (.hzb): " + given.getPath());
				}
				if (!entries.containsKey("_stack.xml")) throw new NotAStack("Not a HyperZebra stack file (no _stack.xml): " + given.getPath());
			} else {
				zip = false;
				entries = null;
				textForm = new File(f, StackText.MARKER).isFile();
				if (!textForm && !new File(f, "_stack.xml").isFile())
					throw new NotAStack("Not a HyperZebra stack (an .hzb file or folder): " + given.getPath()
						+ " (a HyperCard stack is converted by opening it in HyperZebra first)");
			}
		}

		byte[] read(String p) throws IOException {
			if (!safe(p)) return null;
			if (zip) return entries.get(p);
			File f = new File(path, p.replace('/', File.separatorChar));
			return f.isFile() ? Files.readAllBytes(f.toPath()) : null;
		}

		/** The XML the stack is read from (put together from the text form) */
		byte[] xml() throws IOException, XmlException {
			if (textForm) return StackText.assemble(this::read);
			return read("_stack.xml");
		}

		/** The text form's files (stack.xml first), for a stack in the text form or split now */
		LinkedHashMap<String, byte[]> textFiles() throws IOException, XmlException {
			LinkedHashMap<String, byte[]> out = new LinkedHashMap<>();
			if (textForm) {
				for (String p : StackText.paths(this::read)) out.put(p, read(p));
				return out;
			}
			LinkedHashMap<String, byte[]> split = StackText.split(openable(read("_stack.xml")));
			for (String p : StackText.paths(split::get)) out.put(p, split.get(p));
			return out;
		}

		/** All the files, by path ('/'), but what only the stack's machinery keeps (the ZIP's mimetype, git's files…) */
		TreeMap<String, File> folderFiles() throws IOException {
			TreeMap<String, File> out = new TreeMap<>();
			Path root = path.toPath();
			try (java.util.stream.Stream<Path> w = Files.walk(root)) {
				for (Path p : (Iterable<Path>) w::iterator) {
					if (!Files.isRegularFile(p)) continue;
					String rel = root.relativize(p).toString().replace(File.separatorChar, '/');
					if (!skipped(rel)) out.put(rel, p.toFile());
				}
			}
			return out;
		}

		/** The stack's other files (pictures, sounds, resources, Languages/…): path → bytes */
		LinkedHashMap<String, byte[]> otherFiles() throws IOException, XmlException {
			LinkedHashMap<String, byte[]> out = new LinkedHashMap<>();
			HashSet<String> text = new HashSet<>();
			if (textForm) text.addAll(StackText.paths(this::read));
			if (zip) {
				for (Map.Entry<String, byte[]> e : entries.entrySet()) if (other(e.getKey(), text)) out.put(e.getKey(), e.getValue());
			} else {
				for (Map.Entry<String, File> e : folderFiles().entrySet()) if (other(e.getKey(), text)) out.put(e.getKey(), Files.readAllBytes(e.getValue().toPath()));
			}
			return out;
		}

		boolean other(String p, HashSet<String> text) {
			if (p.equals("_stack.xml") || p.equals("mimetype") || p.equals(StackText.MARKER) || text.contains(p)) return false;
			if (textForm) for (String own : OWN_FOLDERS) if (p.startsWith(own)) return false;
			return !skipped(p);
		}
	}

	/** Not part of a stack: the Finder's and git's files, temporary files of writes in progress, the movie cache */
	static boolean skipped(String rel) {
		String name = rel.substring(rel.lastIndexOf('/') + 1);
		if (name.equals(".DS_Store") || name.equals("Thumbs.db")) return true;
		if (rel.startsWith(".")) return true; // .git, .gitattributes, .gitignore at the top
		if (rel.startsWith("_qtmovie_cache/")) return true;
		return name.matches("(?s).+\\.-?[0-9]+\\.tmp");
	}

	static boolean safe(String p) {
		if (p.isEmpty() || p.startsWith("/") || p.contains("\\") || p.contains(":")) return false;
		for (String part : p.split("/")) if (part.equals("..") || part.equals(".")) return false;
		return true;
	}

	/** The XML, refused when it is sealed with the stack's password (the text form would give its contents away) */
	static byte[] openable(byte[] xml) throws IOException {
		int i = 0;
		while (i < xml.length && (xml[i] == ' ' || xml[i] == '\t' || xml[i] == '\n' || xml[i] == '\r' || xml[i] == (byte) 0xEF || xml[i] == (byte) 0xBB || xml[i] == (byte) 0xBF)) i++;
		if (i >= xml.length || xml[i] != '<')
			throw new IOException("The stack is protected with a password: its scripts and texts cannot be written out as text");
		return xml;
	}

	static void write(File dir, String rel, byte[] data) throws IOException {
		File f = new File(dir, rel.replace('/', File.separatorChar));
		f.getParentFile().mkdirs();
		Files.write(f.toPath(), data);
	}

	/** The name of a file as the launcher, the menus and the translations show it: a stack by its file (not its working folder
	 *  or _stack.xml) and without ".hzb", composed */
	static String displayName(File f){
		if(f==null)return "";
		f=StackBundle.host(f);
		if(f.getName().equals("_stack.xml")||f.getName().equals("toc.xml")){File p=f.getParentFile();if(p!=null)f=p;}
		String n=f.getName();
		if(n.toLowerCase(java.util.Locale.ROOT).endsWith(".hzb"))n=n.substring(0,n.length()-4);
		return composed(n);
	}
	/** A file name as it should be drawn: Mac disks hand out decomposed names, where a handakuten is its own combining mark, and
	 *  Windows draws the pair as two glyphs ("ウルティメイトスペル"). Composed, it is the one character the name means.
	 *  Only the label changes: the name on disk is left as it is. */
	static String composed(String name){
		return name==null?null:java.text.Normalizer.normalize(name,java.text.Normalizer.Form.NFC);
	}
}
