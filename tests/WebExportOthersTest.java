import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * Export for Web of a work whose other stacks are still HyperCard's own files (as they come out of an archive): the ones the
 * scripts name are converted and go with it, also by a name without the word stack (go Third), by one put together
 * ("Mission" & n) and by one the disk keeps decomposed (ガ as カ and its mark); one no script names stays behind; one that
 * cannot be modified is converted as the others. The icons a script sets go from Home into the stack; a stack that reads
 * Home's script takes Home. hz export web takes a HyperCard stack as it is. Run by test.sh.
 */
public class WebExportOthersTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static OStack open(Path hzb) {
		OStack s = new OStack(null);
		s.rsrc = new Rsrc(s);
		HZ.setStack(s);
		check(HeadlessStacks.open(s, hzb.toString(), false), hzb.getFileName() + " opened");
		return s;
	}
	/** The HyperTalk Probe stack with a script in place of its first empty one */
	static Path probe(Path at, String script) throws Exception {
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), at);
		Path xml = at.resolve("_stack.xml");
		Files.write(xml, new String(Files.readAllBytes(xml), StandardCharsets.UTF_8).replaceFirst("<script></script>",
			java.util.regex.Matcher.quoteReplacement("<script>" + script.replace("&", "&amp;").replace("\"", "&quot;") + "</script>")).getBytes(StandardCharsets.UTF_8));
		return at;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzwebothers"), made = Files.createDirectories(dir.resolve("made")), work = Files.createDirectories(dir.resolve("work"));
		// HyperCard stacks made of the Probe: what hz export hypercard writes
		String decomposed = java.text.Normalizer.normalize("ガメラ", java.text.Normalizer.Form.NFD);
		Path small = probe(made.resolve("Small.hzb"), "on small\nend small");
		Path raw = made.resolve("Raw");
		check(HzCliTest.hz(dir, "export", "hypercard", small.toString(), raw.toString()).code == 0, "a HyperCard stack made");
		check(StackConverter.isHyperCardStack(raw.toFile()), "it is one");
		check(!StackConverter.isHyperCardStack(small.resolve("_stack.xml").toFile()), "a stack file is not");
		for (String n : new String[] {"Second", "Third", "Mission1", "Mission2", "Main.Help", decomposed, "Unnamed"}) Files.copy(raw, work.resolve(n));
		byte[] locked = Files.readAllBytes(raw);
		locked[76] |= (byte) 0x80; // Can't Modify Stack (the STAK block's protection word)
		Files.write(work.resolve("Locked"), locked);

		Path main = probe(work.resolve("Main.hzb"), "on mouseUp\ngo to stack \"Second\"\ngo Third\ngo to stack (\"Mission\" & n)\ngo cd 1 of stack (short name of this stack & \".Help\")\nput \"Unna\" & x into y\ngo to stack \"Locked\"\ngo \"ガメラ\"\nput the script of stack Home into s\n"
			+ "set the icon of cd btn 1 to 1013\nend mouseUp");
		PlayerLoop.setUp(new PlayerSim(), "en");
		OStack stack = open(main);
		Path homeDir = Files.createDirectories(dir.resolve("Home.hzb"));
		Files.write(homeDir.resolve("ICON_1013.data"), new byte[128]);
		Files.copy(small.resolve("_stack.xml"), homeDir.resolve("_stack.xml"));
		OStack home = new OStack(null);
		home.file = homeDir.resolve("_stack.xml").toFile();
		home.rsrc = new Rsrc(home);
		home.rsrc.addResource(1013, "ICON", "Next", "ICON_1013.data", "0", "0");
		stack.usingStacks.add(home);
		HZ.home = home;

		File player = Files.createDirectories(dir.resolve("WebPlayer")).toFile();
		for (String n : WebExport.PLAYER_FILES) Files.write(new File(player, n).toPath(), ("<html lang=\"en\">player file " + n).getBytes(StandardCharsets.UTF_8));
		File out = dir.resolve("Main Web").toFile();
		List<String> notes = WebExport.export(stack, player, out, work.toFile(), main.toFile());
		for (String n : new String[] {"Second.hzb", "Third.hzb", "Mission1.hzb", "Mission2.hzb", "Main.Help.hzb", "Locked.hzb", "Home.hzb"}) check(new File(out, n).isFile(), n + " goes with it: " + java.util.Arrays.toString(out.list()) + notes);
		String kaiju = null;
		for (String n : out.list()) if (java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFC).equals("ガメラ.hzb")) kaiju = n;
		check(kaiju != null, "the stack with a decomposed name: " + java.util.Arrays.toString(out.list()));
		check(!new File(out, "Unnamed.hzb").exists() && !new File(out, "Second").exists(), "one no script names, and the HyperCard files themselves, stay behind");
		check(new File(work.toFile(), "Second").isFile() && !new File(work.toFile(), "Second.hzb").exists(), "nothing is written beside the stacks");
		try (ZipFile zip = new ZipFile(new File(out, "Second.hzb"))) {
			String xml = new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
			check(xml.contains("on small"), "the converted stack has its scripts");
		}
		// (its .hzb had no stack file: a stack that cannot be modified was never written)
		try (ZipFile zip = new ZipFile(new File(out, "Locked.hzb"))) {
			check(zip.getEntry("_stack.xml") != null, "a stack with Can't Modify Stack is converted whole");
			String xml = new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
			check(xml.contains("<cantModify> <true"), "and stays so: " + xml.substring(0, 600));
		}
		String page = new String(Files.readAllBytes(new File(out, "index.html").toPath()), StandardCharsets.UTF_8);
		check(page.contains("Second.hzb") && page.contains("Third.hzb"), "the page names them: " + page.substring(0, Math.min(300, page.length())));
		try (ZipFile zip = new ZipFile(new File(out, WebExport.stackFileName(stack)))) {
			String xml = new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
			check(zip.getEntry("ICON_1013.data") != null && xml.contains("ICON_1013.data"), "the icon a script sets goes into the stack");
		}

		// names put together: only in a statement about a stack, and not the word stack itself
		check(WebExport.stackNameParts("go stack (\"part\" & n)\nput \"abc\" & x\ndo \"go stack \" & it\ngo \"disk:folder:lib\" & n").size() == 3, "parts of stack names");

		// the icons scripts set: numbers after "icon … to", no others
		check(WebExport.iconsSetByScripts("set the icon of me to 1013\nput 1014 into x", home.rsrc).equals(java.util.Set.of(1013)), "icons set by scripts: " + WebExport.iconsSetByScripts("set the icon of me to 1013\nput 1014 into x", home.rsrc));
		check(WebExport.scriptName(decomposed).equals("ガメラ") && WebExport.scriptName("A:B").equals("a/b"), "names as scripts give them");

		// a HyperCard stack given to hz export web itself
		if (WebExport.playerFolder() != null) {
			Path web = dir.resolve("Raw Web");
			HzCliTest.Run r = HzCliTest.hz(dir, "export", "web", work.resolve("Second").toString(), web.toString(), "--no-pwa");
			check(r.code == 0 && Files.isRegularFile(web.resolve("Second.hzb")), "hz export web of a HyperCard stack: " + r.out + r.err);
		}
		System.out.println("WebExportOthersTest passed");
		Runtime.getRuntime().halt(0);
	}
}
