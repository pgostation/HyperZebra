import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The text form of a stack for git (StackText, GIT-TEXT-FORMAT-SPEC-ja.md): a stack written by this version is split into
 * files (scripts as .hts with no XML escapes, field text as .txt, one file per card, background, button, field and shape,
 * defaults left out, the stack's counts and modifyVersion worked out again) and put together into the same XML; that XML read
 * and written again gives the same stack. Edits to the files (a script, the order of the parts, an element taken out) reach
 * the XML; paths out of the stack are refused. Data: tests/data/stacktext/Sample.hzb (copied to a temporary folder).
 */
public class StackTextTest {
	static int failures;
	/** (the session sends System.err to its own log) */
	static java.io.PrintStream err = System.err;
	static void check(boolean ok, String what) { if (!ok) { failures++; err.println("FAIL: " + what); } }
	static String s(byte[] b) { return new String(b, StandardCharsets.UTF_8); }

	public static void main(String[] args) throws Exception {
		CliSession session = new CliSession(false);
		session.setUp("en", false);
		err = session.err;
		File data = new File("tests/data/stacktext/Sample.hzb");
		OStack st = session.open(session.copyOf(data, true), false);
		byte[] xml = StackXml.snapshot(st);

		LinkedHashMap<String, byte[]> files = StackText.split(xml);
		check(s(files.get(StackText.MARKER)).equals("hyperzebra-stack-text 1\n"), "the marker file");
		String root = s(files.get("stack.xml"));
		check(root.contains("<hz-include file=\"backgrounds/1690/background.xml\"/>"), "the background included: " + root);
		check(root.contains("<hz-include file=\"cards/1447/card.xml\"/>"), "the card included");
		check(!root.contains("<cardCount>") && !root.contains("<modifyVersion>") && !root.contains("<backgroundCount>"), "the counts and modifyVersion are left out");
		check(root.contains("<listID>18956</listID>"), "the stack's own ids are kept");

		String bgScript = s(files.get("backgrounds/1690/background.hts"));
		check(bgScript.equals("on openCard\n  if the number of cards < 3 && true then put \"a\" & \"b\" into msg\nend openCard\n"), "a script with no XML escapes: " + bgScript);
		check(s(files.get("backgrounds/1690/background.xml")).contains("<script hz-file=\"background.hts\"/>"), "the background's script is a file");
		check(s(files.get("cards/1447/button-1.hts")).equals("on mouseUp\n  answer \"Button OK\"\nend mouseUp\n"), "the button's script");
		check(s(files.get("cards/1447/field-2.txt")).equals("日本語の入力テスト\n2行目：123 ABC\n3行目：保存確認\n"), "the field's text");

		String card = s(files.get("cards/1447/card.xml"));
		int b1 = card.indexOf("<hz-include file=\"button-1.xml\" name=\"実行テスト\"/>"), f2 = card.indexOf("<hz-include file=\"field-2.xml\" name=\"入力欄\"/>");
		check(b1 > 0 && f2 > b1, "the parts in order, with their names: " + card);
		check(card.contains("<hz-include file=\"shape-1.xml\" name=\"楕円テスト\"/>"), "the shape included");

		String button = s(files.get("cards/1447/button-1.xml"));
		check(!button.contains("<enabled>") && !button.contains("<blendingLevel>"), "defaults left out of the button: " + button);
		check(button.contains("<style>checkbox</style>") && button.contains("<showName> <true /> </showName>"), "values that are not the defaults are kept");
		String shape = s(files.get("cards/1447/shape-1.xml"));
		check(shape.contains("\n\tkind=\"ellipse\"\n") && shape.contains("\n\topacity=\"0.7\""), "a shape's attributes one per line: " + shape);

		// put together: the same XML (only the whitespace between elements laid out again)
		byte[] again = StackText.assemble(files::get);
		check(s(again).equals(StackText.canonical(xml)), "put together = the stack's XML");
		check(Arrays.equals(StackText.assemble(StackText.split(again)::get), again), "split again: the same");
		check(Arrays.equals(StackText.split(again).get("stack.xml"), files.get("stack.xml")), "the same files from the same stack");

		// read by the usual reader and written again: the same stack
		check(Arrays.equals(rewrite(session, data, again), rewrite(session, data, xml)), "what was put together reads as the stack");

		// edits in the files reach the XML
		Map<String, byte[]> edited = new LinkedHashMap<>(files);
		edited.put("cards/1447/button-1.hts", "on mouseUp\n  put 1 < 2 & \"x\"\nend mouseUp\n".getBytes(StandardCharsets.UTF_8));
		String moved = card.replace("\t<hz-include file=\"button-1.xml\" name=\"実行テスト\"/>\n", "")
			.replace("<hz-include file=\"field-2.xml\" name=\"入力欄\"/>\n", "<hz-include file=\"field-2.xml\" name=\"入力欄\"/>\n\t<hz-include file=\"button-1.xml\"/>\n");
		check(!moved.equals(card), "(the parts reordered)");
		edited.put("cards/1447/card.xml", moved.getBytes(StandardCharsets.UTF_8));
		edited.put("cards/1447/field-2.txt", "one\r\ntwo\r\n".getBytes(StandardCharsets.UTF_8)); // CRLF from an editor
		String x = s(StackText.assemble(edited::get));
		check(x.contains("<script>on mouseUp\n  put 1 &lt; 2 &amp; \"x\"\nend mouseUp</script>"), "an edited script, escaped again");
		check(x.indexOf("<type>field</type>") < x.indexOf("<type>button</type>"), "the parts in the new order");
		check(x.contains("<text>one\ntwo</text>"), "CRLF read as LF");
		OStack e = openXml(session, data, x.getBytes(StandardCharsets.UTF_8));
		OCard c = e.cdCacheList.get(0);
		check(c.partsList.get(0) instanceof OField && c.partsList.get(1) instanceof OButton, "the reader sees the new order");
		check(String.join("\n", c.partsList.get(1).scriptList).equals("on mouseUp\n  put 1 < 2 & \"x\"\nend mouseUp"), "the reader sees the new script");

		// an element that is not there at all stays out (hz-absent), not given its default
		String noEnabled = s(xml).replaceFirst("\t*<enabled> <true /> </enabled>\n", "");
		check(!noEnabled.equals(s(xml)), "(enabled taken out)");
		LinkedHashMap<String, byte[]> absent = StackText.split(noEnabled.getBytes(StandardCharsets.UTF_8));
		check(s(absent.get("cards/1447/button-1.xml")).contains("<enabled hz-absent=\"\"/>"), "the missing element marked");
		check(!s(StackText.assemble(absent::get)).contains("<enabled>"), "and left out when put together");

		// a script whose escapes this writer does not write stays in the XML
		String quoted = s(xml).replace("answer \"Button OK\"", "answer &quot;Button OK&quot;");
		LinkedHashMap<String, byte[]> q = StackText.split(quoted.getBytes(StandardCharsets.UTF_8));
		check(!q.containsKey("cards/1447/button-1.hts") && s(q.get("cards/1447/button-1.xml")).contains("&quot;Button OK&quot;"), "other escapes kept in the XML");

		// paths out of the stack, missing files
		Map<String, byte[]> bad = new LinkedHashMap<>(files);
		bad.put("stack.xml", root.replace("cards/1447/card.xml", "../outside.xml").getBytes(StandardCharsets.UTF_8));
		check(fails(bad), "an include out of the stack is refused");
		Map<String, byte[]> missing = new LinkedHashMap<>(files);
		missing.remove("cards/1447/button-1.hts");
		check(fails(missing), "a missing file is an error");

		if (failures > 0) { err.println(failures + " failure(s)"); System.exit(1); }
		session.out.println("StackTextTest: ok");
		System.exit(0);
	}

	static boolean fails(Map<String, byte[]> files) {
		try { StackText.assemble(files::get); return false; }
		catch (Exception e) { return true; }
	}

	static OStack openXml(CliSession session, File data, byte[] xml) throws Exception {
		Path dir = Files.createTempDirectory("hz-stacktext-test-");
		Path hzb = dir.resolve("S.hzb");
		CliSession.copyTree(data.toPath(), hzb);
		Files.write(hzb.resolve("_stack.xml"), xml);
		return session.open(hzb.toFile(), false);
	}

	static byte[] rewrite(CliSession session, File data, byte[] xml) throws Exception {
		return StackXml.snapshot(openXml(session, data, xml));
	}
}
