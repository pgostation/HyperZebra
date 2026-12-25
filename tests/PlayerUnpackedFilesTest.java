import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The 68K player's files beside its stack (Nov 13 2026, Import/Export Tools in the browser): the 68K player opens a packed .hzb
 * through a folder of its files (_unpacked/X.hzb, HeadlessStacks.unpack), and relative file names went to that folder's
 * parent. answer file of type "STAK" listed only the stack's own unpacked folder, not the other stacks the page put beside
 * it (the stack to import text into), and the files a script wrote went into /stacks/_unpacked. They are beside the .hzb, as
 * on the desktop and in the core player.
 */
public class PlayerUnpackedFilesTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static void pack(Path folder, Path hzb) throws Exception {
		try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(hzb)); java.util.stream.Stream<Path> w = Files.list(folder)) {
			for (Path p : (Iterable<Path>) w::iterator) {
				if (!Files.isRegularFile(p)) continue;
				z.putNextEntry(new java.util.zip.ZipEntry(p.getFileName().toString())); z.write(Files.readAllBytes(p)); z.closeEntry();
			}
		}
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzunpackedfiles");
		Path src = dir.resolve("src");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), src);
		// the stack and another one beside it, as the page writes them (/stacks/Main.hzb, /stacks/Other.hzb)
		Path stacks = Files.createDirectories(dir.resolve("stacks"));
		pack(src, stacks.resolve("Main.hzb"));
		pack(src, stacks.resolve("Other.hzb"));
		HeadlessStacks.unpack = true;
		PlayerSim sim = PlayerSim.open(stacks.resolve("Main.hzb").toString(), "en");
		TTalk.lockErrorDialogs = true;
		check(HZ.stack().path.contains("_unpacked"), "opened through its unpacked folder: " + HZ.stack().path);
		OCard card = HZ.stack().curCard;
		HZ.stack().setScript("on errorDialog e\nglobal gErr\nput e into gErr\nend errorDialog");
		card.setScript("on tAnswer t\nanswer file \"Which stack?\" of type t\nglobal gOut\nput it & \"|\" & the result into gOut\nend tAnswer");
		if (card.bg != null) card.bg.setScript("");

		// the folder for relative names: the .hzb's
		File folder = PlayerUiHost.documentsFolder().getAbsoluteFile();
		check(folder.equals(stacks.toFile().getAbsoluteFile()), "the stack's folder: " + folder + " (not _unpacked)");
		CorePlayerTest.msg(sim, "open file \"in1.txt\"");
		CorePlayerTest.msg(sim, "write \"a\" & tab & \"b\" & return to file \"in1.txt\"");
		CorePlayerTest.msg(sim, "close file \"in1.txt\"");
		check(CorePlayerTest.global("gErr").isEmpty(), "writing: " + CorePlayerTest.global("gErr"));
		File written = stacks.resolve("in1.txt").toFile();
		check(written.isFile() && new String(Files.readAllBytes(written.toPath()), StandardCharsets.ISO_8859_1).equals("a\tb\r"), "written beside the .hzb: " + written);
		check(!stacks.resolve("_unpacked").resolve("in1.txt").toFile().exists(), "not in _unpacked");
		check(sim.keptDocs.containsKey(written.getAbsolutePath().replace('\\', '/')), "kept: " + sim.keptDocs.keySet());

		// a 3D model made while it runs: written into the unpacked folder, and read from there (hz mcp opens a packed .hzb this
		// way; such models and textures were not drawn and had no triangles: the files were looked for only in the packed .hzb)
		CorePlayerTest.msg(sim, "put \"v 0 0 0\" & return & \"v 1 0 0\" & return & \"v 0 1 0\" & return & \"f 1 2 3\" into tObj");
		CorePlayerTest.msg(sim, "create model3D \"Tri\" from obj tObj");
		CorePlayerTest.msg(sim, "put the number of lines of the triangles of model3D \"Tri\" into gTri");
		check(CorePlayerTest.global("gTri").equals("1"), "the model made while running has its triangle: [" + CorePlayerTest.global("gTri") + "] " + CorePlayerTest.global("gErr"));
		CorePlayerTest.msg(sim, "delete model3D \"Tri\"");

		// answer file of type STAK: both stacks, the other one chosen; of type TEXT: the file just written
		sim.dialogReplies.add(2); sim.dialogTexts.add("Other.hzb");
		CorePlayerTest.msg(sim, "tAnswer \"STAK\"");
		String list = sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1);
		check(list != null && list.contains("Main.hzb") && list.contains("Other.hzb") && !list.contains("in1.txt"), "the stacks: [" + list + "]");
		String got = CorePlayerTest.global("gOut");
		check(got.endsWith(":Other|"), "the other stack's path: " + got);
		sim.dialogReplies.add(2); sim.dialogTexts.add("in1.txt");
		CorePlayerTest.msg(sim, "tAnswer \"TEXT\"");
		list = sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1);
		check(list != null && list.equals("in1.txt"), "the text files: [" + list + "]");
		check(CorePlayerTest.global("gOut").endsWith(":in1.txt|"), "the file's path: " + CorePlayerTest.global("gOut"));
		// and the stack chosen opens (go to it, as Import/Export Tools does)
		CorePlayerTest.msg(sim, "go stack \"" + got.substring(0, got.length() - 1) + "\"");
		check(HZ.stack().getName().startsWith("Other"), "went to the chosen stack: " + HZ.stack().getName() + " " + CorePlayerTest.global("gErr"));
		System.out.println("PlayerUnpackedFilesTest OK");
		System.exit(0);
	}
}
