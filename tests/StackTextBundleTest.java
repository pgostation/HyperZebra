import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * A stack in the text form for git opened by HyperZebra (StackBundle with a text-form folder, GIT-TEXT-FORMAT-SPEC-ja.md
 * step 4): it opens into a working folder with its _stack.xml put together and its other files (never git's), paths there
 * are the folder's to the user (host); a write-back splits the _stack.xml again and writes only the files that changed,
 * removes what the stack no longer has and leaves git's files; a change made under it (git pull) is read on the next open
 * when nothing waits to be written, a working folder left by a HyperZebra that stopped is used; a stack with a password
 * is not written into it, a text form with a merge conflict left does not open; the core (hz run) reads the folder too.
 * Headless, in a scratch state folder. Data: tests/data/stacktext/Sample.hzb.
 */
public class StackTextBundleTest {
	private static int failures;
	static void check(boolean ok, String what) { if (!ok) { failures++; System.err.println("FAIL: " + what); } }
	static String read(File f) throws IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

	public static void main(String[] args) throws Exception {
		File state = Files.createTempDirectory("hz-textbundle-state").toFile();
		System.setProperty("hz.state.dir", state.getPath());
		File home = Files.createTempDirectory("hz-textbundle").toFile().getCanonicalFile();

		// a text-form folder as hz unpack makes it, with a picture, a translation and git's files
		byte[] xml = Files.readAllBytes(Path.of("tests/data/stacktext/Sample.hzb/_stack.xml"));
		File text = new File(home, "Sample.hzb");
		for (Map.Entry<String, byte[]> e : StackText.split(StackText.withMergeSafeIds(xml)).entrySet()) {
			File f = new File(text, e.getKey());
			f.getParentFile().mkdirs();
			Files.write(f.toPath(), e.getValue());
		}
		Files.write(new File(text, "BMAP_1447.png").toPath(), new byte[] {(byte) 0x89, 'P', 'N', 'G', 1});
		new File(text, "Languages").mkdirs();
		Files.writeString(new File(text, "Languages/en.po").toPath(), "msgid \"\"\nmsgstr \"\"\n");
		new File(text, ".git").mkdirs();
		Files.writeString(new File(text, ".git/HEAD").toPath(), "ref: refs/heads/main\n");
		Files.writeString(new File(text, ".gitattributes").toPath(), "*.hts text\n");

		check(StackBundle.isTextForm(text) && StackBundle.opensAsBundle(text), "a text-form folder is known");
		check(StackBundle.textFormOf(new File(text, "stack.xml")).equals(text), "its stack.xml names it");
		check(!StackBundle.isTextForm(new File(home, "nothing")), "a folder without hzstack.txt is not one");

		// opened: a working folder holding what an old .hzb folder holds
		File work = StackBundle.open(text);
		check(!work.getAbsolutePath().startsWith(home.getAbsolutePath()) && work.getName().equals("Sample.hzb"), "a working folder elsewhere: " + work);
		File workXml = new File(work, "_stack.xml");
		check(read(workXml).equals(new String(StackText.assemble(path -> { File f = new File(text, path); return f.isFile() ? Files.readAllBytes(f.toPath()) : null; }), StandardCharsets.UTF_8)), "_stack.xml put together");
		check(new File(work, "BMAP_1447.png").isFile() && new File(work, "Languages/en.po").isFile(), "the other files are there");
		check(!new File(work, "cards").exists() && !new File(work, "stack.xml").exists() && !new File(work, StackText.MARKER).exists(), "the text files are not");
		check(!new File(work, ".git").exists() && !new File(work, ".gitattributes").exists(), "git's files are not");
		check(StackBundle.host(workXml).equals(new File(text, "_stack.xml")), "a path there is the folder's: " + StackBundle.host(workXml));
		check(StackBundle.packedOf(workXml).equals(text), "its stack is the folder");
		check(StackBundle.open(new File(text, "stack.xml")).equals(work), "opened again by its stack.xml: the same working folder");

		// a write-back: only what changed
		File hts = new File(text, "cards/1447/button-1.hts"), cardXml = new File(text, "cards/1447/card.xml"), field = new File(text, "cards/1447/field-2.txt");
		long cardTime = cardXml.lastModified(), fieldTime = field.lastModified();
		Thread.sleep(1100);
		check(StackBundle.sync(workXml) == null, "nothing changed: nothing to write");
		Files.writeString(workXml.toPath(), read(workXml).replace("answer \"Button OK\"", "answer \"Changed &amp; saved\""));
		check(StackBundle.sync(workXml) == null, "written back");
		check(read(hts).equals("on mouseUp\n  answer \"Changed & saved\"\nend mouseUp\n"), "the script file changed: " + read(hts));
		check(cardXml.lastModified() == cardTime && field.lastModified() == fieldTime, "files that did not change are not written");
		check(!new File(text, "_stack.xml").exists(), "no _stack.xml in the text form");
		check(new File(text, ".git/HEAD").isFile() && new File(text, ".gitattributes").isFile(), "git's files stay");

		// a picture removed and one added; a part removed (its files go)
		Files.delete(new File(work, "BMAP_1447.png").toPath());
		Files.write(new File(work, "ICON_200.png").toPath(), new byte[] {1, 2});
		String noButton = read(workXml).replaceFirst("(?s)\t\t<part>\n\t\t\t<id>1</id>.*?</part>\n", "");
		check(!noButton.equals(read(workXml)), "(the button taken out)");
		Files.writeString(workXml.toPath(), noButton);
		check(StackBundle.sync(workXml) == null, "written back again");
		check(!new File(text, "BMAP_1447.png").exists() && new File(text, "ICON_200.png").isFile(), "the pictures follow the stack");
		check(!hts.exists() && !new File(text, "cards/1447/button-1.xml").exists(), "a removed button's files go");
		check(!read(cardXml).contains("button-1.xml"), "and its include line");

		// a change under it (git pull): read again on the next open, as nothing waits to be written
		Files.writeString(new File(text, "cards/1447/field-2.txt").toPath(), "pulled text\n");
		File again = StackBundle.open(text);
		check(again.equals(work) && read(workXml).contains("<text>pulled text</text>"), "a pulled change is read");

		// a HyperZebra that stopped with a change not written back: the working folder is used next time
		Files.writeString(workXml.toPath(), read(workXml).replace("<text>pulled text</text>", "<text>not written yet</text>"));
		StackBundle.forgetAll();
		File recovered = StackBundle.open(text);
		check(read(new File(recovered, "_stack.xml")).contains("not written yet"), "the unsaved change survives");
		check(StackBundle.sync(new File(recovered, "_stack.xml")) == null && read(new File(text, "cards/1447/field-2.txt")).equals("not written yet\n"), "and is written back");

		// a stack sealed with its password is not written as text
		byte[] keep = Files.readAllBytes(new File(recovered, "_stack.xml").toPath());
		Files.write(new File(recovered, "_stack.xml").toPath(), new byte[] {0x48, 0x5A, 0x53, 9, 9, 9});
		String why = StackBundle.sync(new File(recovered, "_stack.xml"));
		check(why != null && why.contains("password"), "a sealed stack is refused: " + why);
		check(read(new File(text, "cards/1447/field-2.txt")).equals("not written yet\n"), "and the text form is left as it was");
		Files.write(new File(recovered, "_stack.xml").toPath(), keep);
		check(StackBundle.sync(new File(recovered, "_stack.xml")) == null, "all right again");

		// a conflict git left: it does not open
		StackBundle.shutDown();
		check(!recovered.exists(), "the working folder goes at quit once written back");
		Files.writeString(cardXml.toPath(), read(cardXml).replace("\t<name></name>\n", "<<<<<<< HEAD\n\t<name>A</name>\n=======\n\t<name>B</name>\n>>>>>>> other\n"));
		try {
			StackBundle.open(text);
			check(false, "a text form with a conflict left opened");
		} catch (IOException e) {
			check(e.getMessage().contains("text form cannot be read"), "the conflict is said: " + e.getMessage());
		}

		if (failures > 0) { System.err.println(failures + " failure(s)"); System.exit(1); }
		System.out.println("StackTextBundleTest passed");
		System.exit(0);
	}
}
