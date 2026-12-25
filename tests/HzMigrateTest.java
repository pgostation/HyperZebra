import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * hz migrate (HzMigrate): in a folder with a stack folder and a stack file (.hzb ZIP) of the panels of before October 2026,
 * a stack of this format and one of a newer HyperZebra: --dry-run changes nothing; the run converts the two old ones in
 * place (the stack file stays a ZIP with all its files), copies each as it was to Stack Backups first, leaves the current
 * one and the newer one byte for byte; a second run finds nothing to do. Data: tests/data/formats.
 */
public class HzMigrateTest {
	static int failures;
	static void check(boolean ok, String what) { if (!ok) { failures++; System.err.println("FAIL: " + what); } }
	static String s(byte[] b) { return new String(b, StandardCharsets.UTF_8); }

	public static void main(String[] args) throws Exception {
		File formats = new File("tests/data/formats");
		Path dir = Files.createTempDirectory("hz-migrate-test-");
		Path stacks = dir.resolve("stacks");
		Path old = stacks.resolve("Old.hzb"), current = stacks.resolve("Current.hzb"), newer = stacks.resolve("Newer.hzb");
		Path packed = stacks.resolve("sub").resolve("Packed.hzb");
		CliSession.copyTree(new File(formats, "legacy-panels.hzb").toPath(), old);
		CliSession.copyTree(new File(formats, "format-11.hzb").toPath(), current);
		Files.createDirectories(newer);
		Files.writeString(newer.resolve("_stack.xml"), s(Files.readAllBytes(current.resolve("_stack.xml"))).replace("<format>11</format>", "<format>12</format>"));
		Files.createDirectories(packed.getParent());
		Path legacyCopy = dir.resolve("work").resolve("Packed.hzb");
		CliSession.copyTree(new File(formats, "legacy-panels.hzb").toPath(), legacyCopy);
		Files.write(legacyCopy.resolve("Picture.png"), new byte[] {(byte) 0x89, 'P', 'N', 'G'}); // (a file beside _stack.xml)
		StackBundle.packFolder(legacyCopy.toFile(), packed.toFile());

		byte[] oldBefore = Files.readAllBytes(old.resolve("_stack.xml")), packedBefore = Files.readAllBytes(packed),
			currentBefore = Files.readAllBytes(current.resolve("_stack.xml")), newerBefore = Files.readAllBytes(newer.resolve("_stack.xml"));

		check(HzMigrate.main(new String[] {"--dry-run", stacks.toString()}) == HzCli.OK, "dry run: ok");
		check(Arrays.equals(Files.readAllBytes(old.resolve("_stack.xml")), oldBefore) && Arrays.equals(Files.readAllBytes(packed), packedBefore),
			"dry run: nothing written");
		check(!StackBackup.folder().exists() || StackBackup.folder().list().length == 0, "dry run: no copies");

		check(HzMigrate.main(new String[] {stacks.toString()}) == HzCli.OK, "run: ok (a newer stack is not a failure)");
		String oldNow = s(Files.readAllBytes(old.resolve("_stack.xml")));
		check(!oldNow.contains("panelData") && oldNow.contains("<panel id=\"1\" name=\"Group &amp; A\">") && oldNow.contains("<panel>1</panel>"),
			"the stack folder converted");
		check(StackBundle.isPacked(packed.toFile()), "the stack file is still a stack file");
		File unz = HzMigrate.unzipped(packed.toFile());
		String packedNow = s(Files.readAllBytes(unz.toPath().resolve("_stack.xml")));
		check(!packedNow.contains("panelData") && packedNow.contains("panel=\"2\""), "the stack file converted");
		check(new File(unz, "Picture.png").isFile(), "the stack file keeps its other files");
		check(Arrays.equals(Files.readAllBytes(current.resolve("_stack.xml")), currentBefore), "the current stack not rewritten");
		check(Arrays.equals(Files.readAllBytes(newer.resolve("_stack.xml")), newerBefore), "the newer stack never written");

		File[] copies = StackBackup.folder().listFiles();
		check(copies != null && copies.length == 2, "two copies in Stack Backups: " + (copies == null ? null : Arrays.toString(copies)));
		boolean oldKept = false, packedKept = false;
		if (copies != null) for (File c : copies) {
			File f = new File(c, "Old.hzb/_stack.xml"), p = new File(c, "Packed.hzb");
			if (f.isFile() && Arrays.equals(Files.readAllBytes(f.toPath()), oldBefore)) oldKept = true;
			if (p.isFile() && Arrays.equals(Files.readAllBytes(p.toPath()), packedBefore)) packedKept = true;
		}
		check(oldKept && packedKept, "the copies are the files as they were");

		check(HzMigrate.main(new String[] {stacks.toString()}) == HzCli.OK, "second run: ok");
		check(StackBackup.folder().listFiles().length == 2, "second run: nothing more converted or copied");
		check(HzMigrate.main(new String[] {}) == HzCli.USAGE, "no paths: usage");
		check(HzMigrate.main(new String[] {dir.resolve("none").toString()}) == HzCli.USAGE, "a path that is not there: usage");

		if (failures > 0) { System.err.println(failures + " failure(s)"); System.exit(1); }
		System.err.println("HzMigrateTest: OK");
		System.exit(0);
	}
}
