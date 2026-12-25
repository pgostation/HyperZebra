import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * hz unpack / pack / cat / check (HzStackText), run as a user runs them: a stack file unpacked into the text form and packed
 * again (the same stack, an edited script reaching it), an old .hzb folder unpacked in place, a text-form folder made the same
 * as a stack file again (git's files kept), refusals (no folder for a stack file, a folder that is not a stack, a protected
 * stack), cat the same for the same stack, and check finding a merge conflict left in a file, two parts with one id, a file
 * no include names and an include out of the stack. Merge-safe ids (set by unpack) spread new parts' ids out; check --fix
 * keeps both parts two git branches added with one id (needs git; skipped without it). Data: tests/data/stacktext/Sample.hzb, copied to a temporary folder.
 */
public class HzStackTextTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static HzCliTest.Run hz(Path work, String... args) throws Exception {
		HzCliTest.Run r = HzCliTest.hz(work, args);
		return r;
	}

	static String read(Path p) throws Exception { return Files.readString(p, StandardCharsets.UTF_8); }

	static int git(Path dir, String... args) throws Exception {
		java.util.List<String> cmd = new java.util.ArrayList<>(java.util.List.of("git", "-c", "user.name=test", "-c", "user.email=test@example.invalid",
			"-c", "init.defaultBranch=main", "-c", "commit.gpgsign=false"));
		cmd.addAll(java.util.List.of(args));
		try {
			Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
			return p.waitFor();
		} catch (java.io.IOException e) {
			return -1;
		}
	}

	/** One side's additions to card 1447: button 5 and field 6 (with its text) named after the side */
	static void addParts(Path card, String who) throws Exception {
		Files.writeString(card.resolve("button-5.xml"), read(card.resolve("button-1.xml")).replace("<id>1</id>", "<id>5</id>")
			.replace("<name>実行テスト</name>", "<name>" + who + "</name>").replace("button-1.hts", "button-5.hts"));
		Files.writeString(card.resolve("button-5.hts"), "on mouseUp\n  answer \"" + who + "\"\nend mouseUp\n");
		Files.writeString(card.resolve("field-6.xml"), read(card.resolve("field-2.xml")).replace("<id>2</id>", "<id>6</id>")
			.replace("<name>入力欄</name>", "<name>" + who + " note</name>"));
		Files.writeString(card.resolve("field-6.txt"), who + " text\n");
		Files.writeString(card.resolve("card.xml"), read(card.resolve("card.xml"))
			.replace("\t<hz-include file=\"shape-1.xml\"", "\t<hz-include file=\"button-5.xml\" name=\"" + who + "\"/>\n\t<hz-include file=\"field-6.xml\" name=\"" + who + " note\"/>\n\t<hz-include file=\"shape-1.xml\"")
			.replace("\t<name></name>", "\t<content>\n\t\t<id>6</id>\n\t\t<text hz-file=\"field-6.txt\"/>\n\t</content>\n\t<name></name>"));
	}

	/** One side's button with an id of its own (spread out, as hz unpack gives them), its include where the other side's goes */
	static void addButton(Path card, String who, int id) throws Exception {
		Files.writeString(card.resolve("button-" + id + ".xml"), read(card.resolve("button-1.xml")).replace("<id>1</id>", "<id>" + id + "</id>")
			.replace("<name>実行テスト</name>", "<name>" + who + "</name>").replace("button-1.hts", "button-" + id + ".hts"));
		Files.writeString(card.resolve("button-" + id + ".hts"), "on mouseUp\n  answer \"" + who + "\"\nend mouseUp\n");
		Files.writeString(card.resolve("card.xml"), read(card.resolve("card.xml"))
			.replace("\t<hz-include file=\"shape-1.xml\"", "\t<hz-include file=\"button-" + id + ".xml\" name=\"" + who + "\"/>\n\t<hz-include file=\"shape-1.xml\""));
	}

	/** Both sides added a part with ids of their own: git stops only on the card's include lines; --fix keeps both */
	static void fixSpreadIds(Path work) throws Exception {
		Path repo = work.resolve("repo"), card = repo.resolve("S.hzb/cards/1447");
		check(git(repo, "checkout", "-qb", "carol") == 0, "git: Carol's branch");
		addButton(card, "Carol", 31007);
		check(git(repo, "add", "-A") == 0 && git(repo, "commit", "-qm", "carol") == 0, "git: Carol's button");
		check(git(repo, "checkout", "-q", "main") == 0, "git: back to main");
		addButton(card, "Dave", 1709);
		check(git(repo, "add", "-A") == 0 && git(repo, "commit", "-qm", "dave") == 0, "git: Dave's button");
		check(git(repo, "merge", "carol", "-m", "merge") != 0, "git: the merge stops on the include lines");
		HzCliTest.Run r = hz(work, "check", "--fix", "repo/S.hzb");
		check(r.code == 0 && !read(card.resolve("card.xml")).contains("<<<<<<<") && r.out.contains("fixed: cards/1447: the parts both sides added are both kept (button 1709, button 31007)"), "check --fix keeps both includes: " + r.out + r.err);
		check(git(repo, "add", "-A") == 0 && git(repo, "commit", "-qm", "merged") == 0, "git: the merge committed");
		r = hz(work, "run", "repo/S.hzb", "--no-startup", "-e", "put the short name of card button id 1709 && the short name of card button id 31007");
		check(r.code == 0 && r.out.trim().equals("Dave Carol"), "both buttons: " + r.out + r.err);
	}

	static void fixAfterMerge(Path work, Path src) throws Exception {
		Path repo = work.resolve("repo");
		Files.createDirectories(repo);
		CliSession.copyTree(src, repo.resolve("S.hzb"));
		CliSession.deleteTree(repo.resolve("S.hzb/.git"));
		Path card = repo.resolve("S.hzb/cards/1447");
		check(git(repo, "init", "-q") == 0 && git(repo, "add", "-A") == 0 && git(repo, "commit", "-qm", "base") == 0, "git: the base");
		check(git(repo, "checkout", "-qb", "alice") == 0, "git: a branch");
		addParts(card, "Alice");
		check(git(repo, "add", "-A") == 0 && git(repo, "commit", "-qm", "alice") == 0, "git: Alice's parts");
		check(git(repo, "checkout", "-q", "main") == 0, "git: back to main");
		addParts(card, "Bob");
		check(git(repo, "add", "-A") == 0 && git(repo, "commit", "-qm", "bob") == 0, "git: Bob's parts");
		check(git(repo, "merge", "alice", "-m", "merge") != 0, "git: the merge stops on the parts both added");

		HzCliTest.Run r = hz(work, "check", "repo/S.hzb");
		check(r.code == 1 && r.out.contains("a merge conflict is not resolved"), "check finds the conflict: " + r.out);
		r = hz(work, "check", "--fix", "repo/S.hzb");
		check(r.code == 0, "check --fix: " + r.out + r.err);
		check(r.out.contains("fixed: cards/1447: button 5 was added on both sides") && r.out.contains("fixed: cards/1447: field 6 was added on both sides"), "what --fix did: " + r.out);
		check(hz(work, "check", "--fix", "S.hzb").code == 2, "--fix only for the text form");
		check(git(repo, "add", "-A") == 0 && git(repo, "commit", "-qm", "merged") == 0, "git: the merge committed");

		check(hz(work, "pack", "repo/S.hzb", "merged.hzb").code == 0, "pack the merged stack");
		r = hz(work, "run", "merged.hzb", "--no-startup", "-e",
			"put the number of card buttons && the short name of card button id 5 && line 2 of the script of card button id 5\n"
			+ "put the short name of card button 3 && line 2 of the script of card button 3 && (the id of card button 3 is not 5)\n"
			+ "put card field id 6 && the number of card fields && card field 3");
		String[] out = r.out.trim().split("\n");
		check(r.code == 0 && out.length == 3, "run the merged stack: " + r.out + r.err);
		check(out[0].equals("3 Bob   answer \"Bob\""), "ours kept its id: " + out[0]);
		check(out[1].equals("Alice   answer \"Alice\" true"), "theirs is there with its own id and script: " + out[1]);
		check(out[2].equals("Bob text 3 Alice text"), "each field has its own text: " + out[2]);
	}

	public static void main(String[] args) throws Exception {
		Path work = Files.createTempDirectory("hz-stacktext-cli-");
		Path old = work.resolve("Old.hzb");
		CliSession.copyTree(Path.of("tests/data/stacktext/Sample.hzb"), old);
		Files.write(old.resolve("PAT_1.ppat"), new byte[] {1, 2, 3});
		Files.createDirectories(old.resolve("Languages"));
		Files.writeString(old.resolve("Languages/en.po"), "msgid \"\"\nmsgstr \"\"\n");

		// an old folder into a stack file, the stack file into the text form
		HzCliTest.Run r = hz(work, "pack", "Old.hzb", "S.hzb");
		check(r.code == 0 && Files.isRegularFile(work.resolve("S.hzb")), "pack an old folder: " + r.err);
		r = hz(work, "unpack", "S.hzb");
		check(r.code == 2 && r.err.contains("give the folder"), "a stack file needs a folder to unpack into: " + r.code + " " + r.err);
		r = hz(work, "unpack", "S.hzb", "src/S.hzb");
		Path src = work.resolve("src/S.hzb");
		check(r.code == 0 && r.out.contains("1 card(s)"), "unpack: " + r.out + r.err);
		check(read(src.resolve("hzstack.txt")).equals("hyperzebra-stack-text 1\n"), "the marker");
		check(read(src.resolve("cards/1447/button-1.hts")).equals("on mouseUp\n  answer \"Button OK\"\nend mouseUp\n"), "a script file");
		check(read(src.resolve(".gitattributes")).contains("*.hts text eol=lf"), ".gitattributes written");
		check(!Files.exists(src.resolve("_stack.xml")) && !Files.exists(src.resolve("mimetype")), "no _stack.xml or mimetype in the text form");
		check(Files.isRegularFile(src.resolve("PAT_1.ppat")) && Files.isRegularFile(src.resolve("Languages/en.po")), "the other files come along");

		r = hz(work, "check", "src/S.hzb");
		check(r.code == 0 && r.out.contains("ok:") && r.out.contains("1 card(s), 1 background(s)"), "check: " + r.out + r.err);
		r = hz(work, "run", "src/S.hzb", "--no-startup", "--eval", "the number of cards && line 2 of the script of card button 1");
		check(r.code == 0 && r.out.trim().equals("1   answer \"Button OK\""), "hz run opens the text form itself: " + r.out + r.err);
		check(!Files.exists(src.resolve("_stack.xml")), "...and writes nothing into it");

		// packed again: the same stack (cat), an edit reaches it
		r = hz(work, "pack", "src/S.hzb", "again.hzb");
		check(r.code == 0, "pack the text form: " + r.err);
		String catS = hz(work, "cat", "S.hzb").out, catAgain = hz(work, "cat", "again.hzb").out, catSrc = hz(work, "cat", "src/S.hzb").out;
		check(catS.contains("==> stack.xml <==") && catS.contains("==> cards/1447/button-1.hts <==") && catS.contains("==> other files <=="), "cat: " + catS);
		check(catAgain.equals(catSrc), "cat gives the same text for the text form and the stack packed from it");
		check(catS.equals(catSrc.replace("\t\t<mergeSafeIds> <true /> </mergeSafeIds>\n", "")), "...and the stack file it came from, but unpack's merge-safe ids");
		Files.writeString(src.resolve("cards/1447/button-1.hts"), "on mouseUp\n  put 1 < 2 & \"x\"\nend mouseUp\n");
		check(hz(work, "pack", "src/S.hzb", "edited.hzb").code == 0, "pack the edited stack");
		r = hz(work, "run", "edited.hzb", "--no-startup", "--eval", "line 2 of the script of card button 1");
		check(r.code == 0 && r.out.trim().equals("put 1 < 2 & \"x\""), "the edited script is in the stack: " + r.out + r.err);

		// unpacked again into the text-form folder: the same as the stack file; git's files stay
		Files.createDirectories(src.resolve(".git"));
		Files.writeString(src.resolve(".git/HEAD"), "ref: refs/heads/main\n");
		Files.writeString(src.resolve("stray.png"), "x");
		r = hz(work, "unpack", "S.hzb", "src/S.hzb");
		check(r.code == 0, "unpack into a text-form folder: " + r.err);
		check(read(src.resolve("cards/1447/button-1.hts")).contains("Button OK") && !Files.exists(src.resolve("stray.png")), "the folder made the same as the stack");
		check(Files.isRegularFile(src.resolve(".git/HEAD")), "git's folder kept");

		// refusals
		Path other = work.resolve("notes");
		Files.createDirectories(other);
		Files.writeString(other.resolve("todo.txt"), "keep me");
		r = hz(work, "unpack", "S.hzb", "notes");
		check(r.code == 1 && Files.isRegularFile(other.resolve("todo.txt")), "a folder that is not a stack is left alone: " + r.err);
		check(hz(work, "check", "notes").code == 3, "check of something that is not a stack");
		Path sealed = work.resolve("Sealed.hzb");
		CliSession.copyTree(old, sealed);
		Files.write(sealed.resolve("_stack.xml"), new byte[] {0x48, 0x5A, 0x53, 0x01, 0x02, 0x03});
		r = hz(work, "unpack", "Sealed.hzb", "sealed-src");
		check(r.code == 1 && r.err.contains("protected"), "a protected stack is not written out: " + r.err);

		// an old folder unpacked in place
		Path inPlace = work.resolve("InPlace.hzb");
		CliSession.copyTree(old, inPlace);
		r = hz(work, "unpack", "InPlace.hzb");
		check(r.code == 0 && !Files.exists(inPlace.resolve("_stack.xml")) && Files.isRegularFile(inPlace.resolve("stack.xml")), "unpack in place: " + r.err);
		check(hz(work, "check", "InPlace.hzb").code == 0, "check after unpacking in place");
		check(hz(work, "unpack", "InPlace.hzb").code == 2, "a text-form folder is not unpacked again");

		// what a merge may leave
		Path hts = src.resolve("cards/1447/button-1.hts");
		String script = read(hts);
		Files.writeString(hts, "<<<<<<< HEAD\non mouseUp\n=======\non mouseDown\n>>>>>>> other\n  beep\nend mouseUp\n");
		r = hz(work, "check", "src/S.hzb");
		check(r.code == 1 && r.out.contains("cards/1447/button-1.hts:1: a merge conflict is not resolved"), "a conflict left in a script: " + r.out);
		Files.writeString(hts, script);

		Path card = src.resolve("cards/1447/card.xml");
		String cardXml = read(card);
		Files.writeString(src.resolve("cards/1447/button-9.xml"), read(src.resolve("cards/1447/button-1.xml")));
		Files.writeString(card, cardXml.replace("<hz-include file=\"button-1.xml\"", "<hz-include file=\"button-9.xml\"/>\n\t<hz-include file=\"button-1.xml\""));
		r = hz(work, "check", "src/S.hzb");
		check(r.code == 1 && r.out.contains("cards/1447: two buttons or fields have the id 1"), "two parts with one id: " + r.out);
		Files.writeString(card, cardXml);

		r = hz(work, "check", "src/S.hzb");
		check(r.code == 0 && r.out.contains("warning: cards/1447/button-9.xml: not used by the stack"), "a file no include names: " + r.out);
		Files.delete(src.resolve("cards/1447/button-9.xml"));

		Path root = src.resolve("stack.xml");
		String rootXml = read(root);
		Files.writeString(root, rootXml.replace("cards/1447/card.xml", "../../Old.hzb/_stack.xml"));
		r = hz(work, "check", "src/S.hzb");
		check(r.code == 1 && r.out.contains("not a path inside the stack"), "an include out of the stack: " + r.out);
		Files.writeString(root, rootXml);
		check(hz(work, "check", "src/S.hzb").code == 0, "all right again");

		// spread-out ids: unpack turns them on; a stack that never went through unpack keeps HyperCard's next id
		check(rootXml.contains("<mergeSafeIds> <true /> </mergeSafeIds>"), "unpack turns on merge-safe ids: " + rootXml);
		String newParts = "doMenu \"New Button\"\ndoMenu \"New Button\"\nput the id of card button 2 & \",\" & the id of card button 3";
		check(hz(work, "pack", "src/S.hzb", "safe.hzb").code == 0, "pack");
		String spread = hz(work, "run", "safe.hzb", "--no-startup", "-e", newParts).out.trim();
		String next = hz(work, "run", "S.hzb", "--no-startup", "-e", newParts).out.trim();
		check(next.endsWith("3,4"), "without the flag the next ids: " + next);
		check(spread.matches("(?s).*\\d+,\\d+") && !spread.endsWith("3,4"), "with it ids spread out: " + spread);

		// hz check --fix: both sides of a merge added a button and a field with one id (and their scripts and text)
		if (git(work, "--version") != 0) { TestSkip.part("git not found: --fix not checked"); }
		else { fixAfterMerge(work, src); fixSpreadIds(work); }

		CliSession.deleteTree(work);
		System.out.println("HzStackTextTest passed");
	}
}
