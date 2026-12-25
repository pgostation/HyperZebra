import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * ask file / answer file in the browser player (Nov 11 2026, HyperWrite's File > Save and Open did nothing: both gave an empty
 * it). ask file names a file in the stack's folder (Replace asked for one that is there), answer file lists the player's files
 * there (stacks for STAK) or takes one from the computer (Upload…); a file the script wrote and closed, and an uploaded one,
 * go to the page to keep (keepFile). open file makes a file that is not there (the browser's RandomAccessFile does not).
 */
public class PlayerFileDialogsTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String run(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put empty into gOut");
		CorePlayerTest.msg(sim, "put " + expr + " into gOut");
		return CorePlayerTest.global("gOut");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzfiledialogs");
		Path stack = dir.resolve("Writer.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString(), "en");
		TTalk.lockErrorDialogs = true;
		OCard card = HZ.stack().curCard;
		HZ.stack().setScript("on errorDialog e\nglobal gErr\nput e into gErr\nend errorDialog");
		card.setScript("on tAsk n\nask file \"Save this file as:\" with n\nglobal gOut\nput it & \"|\" & the result into gOut\nend tAsk\n"
			+ "on tAnswer p, t\nif t is empty then answer file p else answer file p of type t\nglobal gOut\nput it & \"|\" & the result into gOut\nend tAnswer");
		if (card.bg != null) card.bg.setScript("");
		File folder = PlayerUiHost.documentsFolder();

		// ask file: the name typed, in the stack's folder, as HyperCard's path
		sim.dialogReplies.add(2); sim.dialogTexts.add("Letter");
		CorePlayerTest.msg(sim, "ask file \"Save this file as:\" with \"Untitled\"");
		CorePlayerTest.msg(sim, "put it into gPath");
		String path = CorePlayerTest.global("gPath");
		check(path.endsWith(":Letter") && path.contains(":"), "ask file: [" + path + "]");
		check("Untitled".equals(sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1)), "the default name: " + sim.dialogTextsShown);
		// written there (open file makes it), and kept
		CorePlayerTest.msg(sim, "open file gPath");
		CorePlayerTest.msg(sim, "write \"Dear Sir\" & return & \"Hello\" to file gPath");
		CorePlayerTest.msg(sim, "close file gPath");
		check(CorePlayerTest.global("gErr").isEmpty(), "writing: " + CorePlayerTest.global("gErr"));
		File letter = new File(folder, "Letter");
		check(letter.isFile() && new String(Files.readAllBytes(letter.toPath()), StandardCharsets.ISO_8859_1).equals("Dear Sir\rHello"), "the file: " + letter);
		String keptPath = letter.getAbsolutePath().replace('\\', '/');
		check(sim.keptDocs.containsKey(keptPath) && sim.keptDocs.get(keptPath).length == 14, "kept: " + sim.keptDocs.keySet());

		// ask file with that name again: Replace? Cancel there asks for the name again; Cancel then: it empty, result Cancel
		sim.dialogReplies.add(2); sim.dialogTexts.add("Letter");
		sim.dialogReplies.add(1); sim.dialogTexts.add("");
		sim.dialogReplies.add(1); sim.dialogTexts.add("");
		int before = sim.dialogs.size();
		CorePlayerTest.msg(sim, "tAsk \"Letter\"");
		check(sim.dialogs.size() - before == 3 && sim.dialogs.get(before + 1).startsWith("answer: Replace existing “Letter”?"), "replace asked: " + sim.dialogs.subList(before, sim.dialogs.size()));
		check(CorePlayerTest.global("gOut").equals("|Cancel"), "cancelled: " + CorePlayerTest.global("gOut"));

		// answer file of type TEXT: the files there, not the stack; Open gives its path
		sim.dialogReplies.add(2); sim.dialogTexts.add("Letter");
		CorePlayerTest.msg(sim, "answer file \"Select the text file to open:\" of type \"TEXT\" or \"ttro\"");
		CorePlayerTest.msg(sim, "put it into gOut");
		String list = sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1);
		check(list != null && list.contains("Letter") && !list.contains("Writer.hzb"), "the list: [" + list + "]");
		check(CorePlayerTest.global("gOut").equals(path), "answer file: [" + CorePlayerTest.global("gOut") + "] vs " + path);
		CorePlayerTest.msg(sim, "open file gOut");
		CorePlayerTest.msg(sim, "read from file gOut until eof");
		CorePlayerTest.msg(sim, "put it into gRead");
		CorePlayerTest.msg(sim, "close file gOut");
		check(CorePlayerTest.global("gRead").equals("Dear Sir\nHello"), "read back: [" + CorePlayerTest.global("gRead") + "]");
		// of type STAK: the stack
		sim.dialogReplies.add(1);
		CorePlayerTest.msg(sim, "tAnswer \"Stack?\", \"STAK\"");
		list = sim.dialogTextsShown.get(sim.dialogTextsShown.size() - 1);
		check(list != null && list.contains("Writer.hzb") && !list.contains("Letter"), "stacks only: [" + list + "]");
		check(CorePlayerTest.global("gOut").equals("|Cancel"), "answer file Cancel: " + CorePlayerTest.global("gOut"));

		// Upload…: a file from the computer, kept beside the stack and given to the page
		sim.uploadBytes = "From disk".getBytes(StandardCharsets.ISO_8859_1);
		sim.dialogReplies.add(3); sim.dialogTexts.add("notes/today.txt\n9");
		CorePlayerTest.msg(sim, "answer file \"Open:\"");
		CorePlayerTest.msg(sim, "put it into gUp");
		File up = new File(folder, "notes-today.txt");
		check(CorePlayerTest.global("gUp").endsWith(":notes-today.txt") && up.isFile(), "uploaded: [" + CorePlayerTest.global("gUp") + "] " + up.isFile());
		check(sim.keptDocs.containsKey(up.getAbsolutePath().replace('\\', '/')), "the upload kept: " + sim.keptDocs.keySet());
		// a file that cannot be read: Cancel
		sim.uploadBytes = null;
		sim.dialogReplies.add(3); sim.dialogTexts.add("other.txt\n5");
		CorePlayerTest.msg(sim, "tAnswer \"Open:\"");
		check(CorePlayerTest.global("gOut").equals("|Cancel") && !new File(folder, "other.txt").exists(), "an upload that failed: " + CorePlayerTest.global("gOut"));

		// Save to Computer… (Dec 15 2026): the file is the player's too, and goes to the viewer once the handler that wrote it ends
		int given = sim.downloads.size();
		card.setScript("on tExport\nask file \"Export as:\" with \"List\"\nput it into f\nopen file f\nwrite \"One\" to file f\nclose file f\n"
			+ "open file f\nwrite \"Two\" to file f at eof\nclose file f\nend tExport");
		sim.dialogReplies.add(3); sim.dialogTexts.add("List");
		CorePlayerTest.msg(sim, "tExport");
		sim.turns(50);
		check(sim.downloads.size() == given + 1 && sim.downloads.get(given)[0].equals("List"), "handed over once: " + (sim.downloads.size() - given));
		check(new String((byte[]) sim.downloads.get(given)[1], StandardCharsets.ISO_8859_1).equals("OneTwo") && new File(folder, "List").isFile(), "whole: " + new String((byte[]) sim.downloads.get(given)[1], StandardCharsets.ISO_8859_1));
		System.out.println("PlayerFileDialogsTest OK");
		System.exit(0);
	}
}
