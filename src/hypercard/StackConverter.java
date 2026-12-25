import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A HyperCard stack made into an .hzb stack without a window, as the desktop converts one it opens (HCConvert.openHCStack):
 * the data fork's cards, backgrounds, pictures and scripts, then every resource of the resource fork (the host's, an
 * AppleDouble ._ file or __MACOSX beside it, PC Exchange's RESOURCE.FRK; or a MacBinary file's own). The text encoding is
 * guessed from the stack's text (StackEncodingDetector) unless given. The HyperCard stack is only read.
 * hz convert (HzConvert), hz mcp's convert_hypercard and Export for Web (WebExport: the HyperCard stacks beside a stack that
 * its scripts name) use it.
 */
final class StackConverter {
	private StackConverter() {}

	/** What a conversion made */
	record Result(File out, String name, String encoding, int cards, int backgrounds, int resources) {}

	/** Whether a file is a HyperCard stack (its data fork, or a MacBinary file of one), by its first bytes */
	static boolean isHyperCardStack(File f) {
		if (f == null || !f.isFile() || f.length() < 256) return false;
		byte[] head = new byte[136];
		try (java.io.InputStream in = new java.io.FileInputStream(f)) { if (in.readNBytes(head, 0, head.length) < head.length) return false; }
		catch (IOException e) { return false; }
		if (stak(head, 4)) return true;
		return head[0] == 0 && head[1] > 0 && head[1] < 64 && stak(head, 65) && stak(head, 132);
	}
	private static boolean stak(byte[] b, int at) { return b[at] == 'S' && b[at + 1] == 'T' && b[at + 2] == 'A' && b[at + 3] == 'K'; }

	/** The encoding a name gives (japanese, roman, korean, simplified_chinese …; case and spaces ignored), else null */
	static StackTextEncoding encodingNamed(String name) {
		if (name == null || name.isBlank()) return null;
		String n = name.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
		if (n.equals("JP") || n.equals("JA") || n.equals("SHIFT_JIS") || n.equals("SJIS")) n = "JAPANESE";
		if (n.equals("EN") || n.equals("MACROMAN") || n.equals("MAC_ROMAN")) n = "ROMAN";
		for (StackTextEncoding e : StackTextEncoding.values()) if (e.name().equals(n)) return e;
		return null;
	}

	/** The encodings' names, for messages */
	static String encodingNames() {
		List<String> n = new ArrayList<>();
		for (StackTextEncoding e : StackTextEncoding.values()) n.add(e.name().toLowerCase(Locale.ROOT));
		return String.join(", ", n);
	}

	/**
	 * Converts source into out (an .hzb file that must not exist; null: beside source as the desktop names it). encoding:
	 * a name (encodingNamed), null to guess; fallback: what a guess that finds no telling text takes (null: Roman).
	 */
	static Result convert(File source, File out, String encoding, String password, StackTextEncoding fallback) throws IOException {
		File src = source.getAbsoluteFile();
		if (!src.isFile()) throw new IOException("No such file: " + source);
		StackTextEncoding given = encodingNamed(encoding);
		if (encoding != null && !encoding.isBlank() && given == null) throw new IOException("No such text encoding: " + encoding + " (" + encodingNames() + ")");
		byte[] all = Files.readAllBytes(src.toPath());
		byte[] data, resources;
		int kind = HomeStack.kindOf(all);
		if (kind == 2) {
			long dataLength = HomeStack.unsignedInt(all, 83), resourceLength = HomeStack.unsignedInt(all, 87);
			long resourceOffset = 128L + ((dataLength + 127L) / 128L) * 128L;
			if (dataLength <= 0 || resourceOffset + resourceLength > all.length) throw new IOException("A MacBinary file cut short: " + source);
			data = java.util.Arrays.copyOfRange(all, 128, (int) (128 + dataLength));
			resources = resourceLength == 0 ? null : java.util.Arrays.copyOfRange(all, (int) resourceOffset, (int) (resourceOffset + resourceLength));
		} else if (kind == 1) {
			data = all;
			resources = HCConvert.getResourceForkBytes(src.getPath());
		} else throw new IOException(source + " is not a HyperCard stack (nor a MacBinary one)");

		String name = src.getName().replaceFirst("(?i)\\.bin$", "");
		if (out == null) {
			out = new File(src.getParentFile(), name + ".hzb");
			for (int i = 2; out.exists(); i++) out = new File(src.getParentFile(), name + " " + i + ".hzb");
		}
		out = out.getAbsoluteFile();
		if (out.exists()) throw new IOException(out + " exists already: give another name");
		if (!out.getName().toLowerCase(Locale.ROOT).endsWith(".hzb")) throw new IOException("The new stack's name ends in .hzb: " + out.getName());
		File parent = out.getParentFile();
		if (parent == null || !parent.isDirectory()) throw new IOException("No such folder: " + parent);

		StackTextEncoding enc = given != null ? given
			: StackEncodingDetector.detect(data, resources, null, src.getName(), fallback == null ? StackTextEncoding.ROMAN : fallback);
		File folder = Files.createTempDirectory("hz-convert").resolve(out.getName()).toFile();
		if (!folder.mkdirs()) throw new IOException("Could not make a folder to convert in");
		OStack stack = new OStack();
		stack.file = new File(folder, "_stack.xml");
		stack.path = stack.file.getPath();
		stack.scriptList = new ArrayList<String>();
		stack.name = out.getName().replaceFirst("(?i)\\.hzb$", "");
		stack.legacyTextEncoding = enc;
		StackTextEncoding before = HCData.currentEncoding;
		java.util.function.Function<String, String> hookBefore = StackProtection.promptHook;
		OStack keep = HZ.stack();
		boolean[] asked = {false};
		// (Private Access: the password given, once; none: the conversion stops)
		StackProtection.promptHook = message -> { if (asked[0]) return null; asked[0] = true; return password; };
		HCData.setCurrentEncoding(enc);
		try {
			HCData.useStackFonts(resources);
			boolean read;
			try { read = HCData.readDataFork(new DataInputStream(new ByteArrayInputStream(data)), stack); }
			finally { HCData.useStackFonts(null); }
			if (!read || stack.cdCacheList.isEmpty()) {
				if (asked[0]) throw new IOException(password == null ? "The stack has Private Access: give its password" : "The password is not right for this stack (Private Access)");
				throw new IOException("Could not read the HyperCard stack " + source);
			}
			if (resources != null && !HCResource.readResourceFork(resources, stack)) System.err.println("Some resources of " + source + " could not be converted");
			// (the card and background pictures are decoded by threads the desktop starts as each card opens: all of them now)
			for (Thread t : HCData.threadList.toArray(new Thread[0])) HCData.startIfNew(t);
			if (!HCData.waitForPictures(60_000L)) throw new IOException("The card pictures were still being written after a minute");
			stack.name = out.getName().replaceFirst("(?i)\\.hzb$", "");
			XMLwrite w = XMLwrite.withoutAutosave(stack);
			// (true: the first write of a converted stack, done for a "can't modify" one too: without it the .hzb had no _stack.xml)
			if (!w.saveStackNow(true)) throw new IOException("Not written: " + (w.lastError == null ? "the stack could not be written" : w.lastError));
			StackBundle.packFolder(folder, out);
		} finally {
			HCData.setCurrentEncoding(before);
			StackProtection.promptHook = hookBefore;
			HZ.setStack(keep);
			deleteTree(folder.getParentFile());
		}
		int res = stack.rsrc == null ? 0 : stack.rsrc.rsrcIdMap.size();
		int cards = stack.cardIdList != null && !stack.cardIdList.isEmpty() ? stack.cardIdList.size() : stack.cdCacheList.size();
		return new Result(out, stack.name, enc.name().toLowerCase(Locale.ROOT), cards, stack.bgCacheList.size(), res);
	}

	private static void deleteTree(File f) {
		if (f == null || !f.exists()) return;
		File[] children = f.isDirectory() ? f.listFiles() : null;
		if (children != null) for (File c : children) deleteTree(c);
		f.delete();
	}
}
