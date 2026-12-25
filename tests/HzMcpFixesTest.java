import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp (HzMcp), bugs found by using it as an assistant does (2026-12-23): a card whose name begins with a word of go's
 * ("Back Cover", "Card List"), a card that is not there, a part of another card clicked, one picture for a click, changes
 * just the same taken back one at a time, a stack gone to and come back to before save_stack (the changes were done twice,
 * and what runs changed got into the file), save_stack mode "all" kept in the scripts' history, a tool refused before it has
 * made anything, text of spaces only, and lines that must not end the server (JSON nested deep, a batch).
 */
public class HzMcpFixesTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** A tool's reply: its first text, "ERR " before it when the tool failed */
	private static String call(HzMcpTest.Client c, String tool, Object... args) throws Exception {
		Map<String, Object> r = LspJson.map(c.request("tools/call", LspJson.obj("name", tool, "arguments", LspJson.obj(args))), "result");
		pictures = 0;
		String text = "";
		for (Object o : LspJson.list(r, "content")) {
			@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
			if ("image".equals(m.get("type"))) pictures++;
			else if (text.isEmpty()) text = String.valueOf(m.get("text"));
		}
		return (Boolean.TRUE.equals(r.get("isError")) ? "ERR " : "") + text;
	}
	private static int pictures;

	@SuppressWarnings("unchecked")
	private static Map<String, Object> json(String text) {
		check(!text.startsWith("ERR "), "the tool failed: " + text);
		return (Map<String, Object>) LspJson.parse(text);
	}
	private static String cardNow(String text) { return String.valueOf(LspJson.map(json(text), "card").get("name")); }

	/** A stack's _stack.xml as its file has it */
	private static String xml(File hzb) throws Exception {
		if (hzb.isDirectory()) return Files.readString(hzb.toPath().resolve("_stack.xml"));
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(hzb)) {
			return new String(z.getInputStream(z.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	public static void main(String[] args) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-fixes");
		try {
			Files.createDirectories(work.resolve("home"));
			try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
				cards(c, work);
				parts(c);
				undo(c);
				stacks(c, work);
				lines(c);
			}
			System.out.println("HzMcpFixesTest passed");
		} finally {
			CliSession.deleteTree(work);
		}
	}

	private static void cards(HzMcpTest.Client c, Path work) throws Exception {
		json(call(c, "new_stack", "path", work.resolve("Cards.hzb").toString()));
		String first = String.valueOf(json(call(c, "get_card")).get("key"));
		for (String n : new String[] {"Back Cover", "Card List", "Next Steps", "Plain"}) json(call(c, "new_card", "name", n));
		for (String n : new String[] {"Back Cover", "Card List", "Next Steps", "Plain", "card list"})
			check(cardNow(call(c, "go_card", "card", n)).equalsIgnoreCase(n), "go_card goes to the card named " + n);
		check("Card List".equals(json(call(c, "get_card", "card", "Card List")).get("name")), "get_card finds the card named Card List");
		check(cardNow(call(c, "go_card", "card", "card \"Plain\"")).equals("Plain"), "go_card takes a reference");
		check(cardNow(call(c, "go_card", "card", "first")).isEmpty(), "go_card first");
		check(cardNow(call(c, "go_card", "card", "next")).equals("Plain"), "go_card next");
		check(cardNow(call(c, "go_card", "card", "id " + first.substring(5))).isEmpty(), "go_card id");
		for (String n : new String[] {"nowhere", "99", "id 99", "card \"nowhere\""}) {
			check(call(c, "go_card", "card", n).startsWith("ERR "), "go_card says that there is no card " + n);
			check(call(c, "screenshot", "card", n).startsWith("ERR ") && pictures == 0, "screenshot shows no other card for " + n);
		}
	}

	private static void parts(HzMcpTest.Client c) throws Exception {
		json(call(c, "go_card", "card", "first"));
		Map<String, Object> made = json(call(c, "new_part", "kind", "button", "name", "B", "script", "on mouseUp\n  put \"hi\"\nend mouseUp"));
		String b = String.valueOf(made.get("key"));
		check(call(c, "click", "object", b, "screenshot", true).contains("hi") && pictures == 1, "a click gives one picture: " + pictures);
		json(call(c, "go_card", "card", "Plain"));
		for (String t : new String[] {"click", "double_click"}) check(call(c, t, "object", b).startsWith("ERR "), t + " on a part of another card is refused");
		check(call(c, "hover", "to", b).startsWith("ERR "), "hover over a part of another card is refused");
		check(!call(c, "play", "seconds", 0.2, "inputs", List.of(LspJson.obj("at", 0.1, "click", b))).startsWith("ERR "), "play may click a part of a card it goes to");
		// refused before anything is made
		check(call(c, "new_part", "kind", "button", "name", "Bad", "card", "nowhere").startsWith("ERR "), "new_part with a card that is not there");
		check(call(c, "new_part", "kind", "button", "name", "Bad", "card", "Plain", "properties", LspJson.obj("hilite", true)).startsWith("ERR "), "card is for a background's part");
		check(call(c, "new_part", "kind", "shape", "name", "Bad", "rect", List.of(100, 100, 20, 20)).startsWith("ERR "), "a shape's rect the wrong way round");
		check(!call(c, "get_stack").contains("\"Bad\""), "no part is left of a new_part refused");
		json(call(c, "new_part", "kind", "shape", "type", "line", "name", "Flat", "rect", List.of(10, 10, 90, 10)));
		String beh = call(c, "set_behavior", "name", "Beh", "script", "on foo\nend foo", "assign", List.of("card button \"none\"", b));
		check(LspJson.list(json(beh), "assigned").equals(List.of(b)) && LspJson.list(json(beh), "errors").size() == 1, "set_behavior does the rest: " + beh);
		// text of spaces only
		String f = String.valueOf(json(call(c, "new_part", "kind", "field", "name", "F")).get("key"));
		check(" ".equals(json(call(c, "type_text", "text", " ", "field", f)).get("fieldText")), "a space is typed");
		json(call(c, "set_properties", "object", f, "properties", LspJson.obj("text", "a b")));
		check(json(call(c, "replace_text", "find", " ", "replace", "_")).get("replaced").toString().equals("1"), "a space is replaced");
	}

	private static void undo(HzMcpTest.Client c) throws Exception {
		String b = "card button \"B\" of card 1";
		int start = count(c);
		for (String n : new String[] {"X", "Y", "X"}) json(call(c, "set_properties", "object", n.equals("X") && count(c) == start ? b : "card button 1 of card 1", "properties", LspJson.obj("name", n)));
		check(count(c) == start + 3, "three changes");
		json(call(c, "undo_change"));
		check(count(c) == start + 2, "one of two changes just the same is taken back: " + (count(c) - start));
		check("Y".equals(json(call(c, "evaluate", "expression", "the short name of card button 1 of card 1")).get("value")), "the name is the one before");
		for (String n : new String[] {"1", "2", "1", "2"}) json(call(c, "set_script", "object", "stack", "script", "-- " + n));
		json(call(c, "undo_change"));
		check(count(c) == start + 5, "one script change is taken back: " + (count(c) - start));
		check(call(c, "get_stack_text", "file", "nothing").startsWith("ERR "), "(the server goes on)");
		// save_stack "all" keeps the code it replaced
		json(call(c, "save_stack", "mode", "all"));
		Map<String, Object> h = json(call(c, "get_script_history", "object", "stack"));
		check(LspJson.list(h, "versions").size() == 1, "the save of everything is in the history: " + h);
	}
	private static int count(HzMcpTest.Client c) throws Exception { return ((Number) json(call(c, "list_changes", "diffs", false)).get("count")).intValue(); }

	/** The scripts go to another stack and back before save_stack */
	private static void stacks(HzMcpTest.Client c, Path work) throws Exception {
		File one = work.resolve("One.hzb").toFile(), two = work.resolve("Two.hzb").toFile();
		json(call(c, "new_stack", "path", two.getPath(), "discard_unsaved", true));
		json(call(c, "new_stack", "path", one.getPath(), "discard_unsaved", true));
		String f = String.valueOf(json(call(c, "new_part", "kind", "field", "name", "F", "properties", LspJson.obj("text", "by the tool"))).get("key"));
		json(call(c, "new_part", "kind", "button", "name", "Made"));
		json(call(c, "run_script", "script", "put \"by a run\" into card field \"F\"\ngo stack \"Two\""));
		json(call(c, "new_part", "kind", "button", "name", "MadeInTwo"));
		check("One".equals(json(call(c, "run_script", "script", "go stack \"One\"")).get("stackNow")), "back in One");
		String saved = call(c, "save_stack");
		check(!saved.startsWith("ERR "), "save_stack after going away and back: " + saved);
		String x = xml(one);
		check(x.contains("Made") && x.contains("by the tool") && !x.contains("by a run"), "the file has the tools' changes, not the runs'");
		check(call(c, "get_text", "field", f).contains("by a run"), "the working copy keeps what the run changed");
		json(call(c, "run_script", "script", "go stack \"Two\""));
		json(call(c, "save_stack"));
		check(xml(two).contains("MadeInTwo"), "the other stack is saved too");
	}

	private static void lines(HzMcpTest.Client c) throws Exception {
		c.send("[".repeat(200000));
		check(c.out.readLine().contains("-32700"), "JSON nested too deeply is a parse error");
		c.send("[{\"jsonrpc\":\"2.0\",\"id\":\"p\",\"method\":\"ping\"},{\"jsonrpc\":\"2.0\",\"method\":\"notifications/x\"},{\"jsonrpc\":\"2.0\",\"id\":\"q\",\"method\":\"none\"}]");
		List<?> replies = (List<?>) LspJson.parse(c.out.readLine());
		check(replies.size() == 2, "a batch is answered in one array");
		check("2".equals(json(call(c, "evaluate", "expression", "1+1")).get("value")), "the server goes on");
	}
}
