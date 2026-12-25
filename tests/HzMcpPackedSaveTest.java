import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * hz mcp's save_stack mode "all" on a single-file .hzb (a ZIP that starts with an uncompressed "mimetype" entry). The CLI's
 * working folder of a packed stack used to get the archive's mimetype as a file, and packing it wrote "mimetype" twice
 * ("duplicate entry: mimetype"). Checked: the save works after a run that made a part (doMenu "New Button"); the saved file
 * has one mimetype entry, first, stored, with the type; it opens again with the new button. Also: packing a folder that
 * holds a mimetype file of its own (one unpacked by hand) writes it once. Everything is under a temporary folder.
 */
public class HzMcpPackedSaveTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** The archive's entries in order, checked for the one mimetype marker at the head */
	static List<String> checkArchive(File hzb, String what) throws Exception {
		List<String> names = new ArrayList<>();
		try (ZipFile z = new ZipFile(hzb, StandardCharsets.UTF_8)) {
			for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) names.add(en.nextElement().getName());
			check(!names.isEmpty() && names.get(0).equals("mimetype"), what + ": mimetype is the first entry: " + names);
			check(names.indexOf("mimetype") == names.lastIndexOf("mimetype"), what + ": one mimetype entry: " + names);
			ZipEntry m = z.getEntry("mimetype");
			check(m.getMethod() == ZipEntry.STORED, what + ": mimetype is stored, not deflated");
			String type = new String(z.getInputStream(m).readAllBytes(), StandardCharsets.US_ASCII);
			check(type.equals("application/x-hyperzebra-stack"), what + ": the type: " + type);
		}
		// what a reader of the file's head sees (as Finder/file(1) do): the marker right at the start
		byte[] head = new byte[38];
		try (var in = Files.newInputStream(hzb.toPath())) { check(in.readNBytes(head, 0, head.length) == head.length, what + ": a head"); }
		check(new String(head, 30, 8, StandardCharsets.US_ASCII).equals("mimetype"), what + ": the first local header names mimetype");
		return names;
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-packed-save");
		Files.createDirectories(work.resolve("home"));
		File folder = HzMcpTest.buildNotes(work.toFile());
		// a folder that holds a mimetype file of its own: packed with the marker once
		Files.writeString(folder.toPath().resolve("mimetype"), "application/x-hyperzebra-stack", StandardCharsets.US_ASCII);
		File packed = new File(work.toFile(), "Packed.hzb");
		StackBundle.packFolder(folder, packed);
		checkArchive(packed, "packed from a folder with a mimetype file");

		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("open_stack", "path", "Packed.hzb");
			check(!r.error, "opened: " + r.text());
			r = c.call("run_script", "script", "doMenu \"New Button\"\nset the name of last card button to \"Fresh\"");
			check(!r.error, "a new button: " + r.text());
			r = c.call("save_stack", "mode", "all");
			check(!r.error, "saved all into the packed file: " + r.text());
		}
		List<String> names = checkArchive(packed, "after save_stack all");
		check(names.contains("_stack.xml"), "the stack is in the file: " + names);

		// it opens again, with the button the run made
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("open_stack", "path", "Packed.hzb");
			check(!r.error, "opens again: " + r.text());
			r = c.call("evaluate", "expression", "the short name of last card button");
			check("Fresh".equals(LspJson.str(r.json(), "value")), "the new button was saved: " + r.text());
			// and saves again the same way
			r = c.call("run_script", "script", "doMenu \"New Button\"");
			check(!r.error, "another button: " + r.text());
			r = c.call("save_stack", "mode", "all");
			check(!r.error, "saved all a second time: " + r.text());
		}
		checkArchive(packed, "after the second save");
		System.out.println("HzMcpPackedSaveTest: all checks passed");
		System.exit(0);
	}
}
