import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's new_stack and authoring tools (new_card, delete_card, new_part, delete_part, set_properties), as a client runs
 * them. Checked: new_stack makes a .hzb (never over a file, its folder must exist) and opens it; parts made with properties
 * and scripts work at once (a click runs the new script); a background field's text is per card (refused without card);
 * a new background; errors for script/id/unknown properties; objects a run made are refused, and reset_stack drops them but
 * keeps the tools' changes; open_stack refuses while changes are not saved; save_stack "changes" writes the tools' changes
 * and not what runs did (a field a click filled); mode "scripts" leaves them waiting; delete_card of the card shown and
 * delete_part; an existing stack is copied to Stack Backups before its cards are first written; cantModify refuses.
 * Everything is under a temporary folder.
 */
public class HzMcpAuthoringTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static Map<String, Object> m(Object o) { return HzMcpTest.m(o); }

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-authoring");
		Files.createDirectories(work.resolve("home"));
		File quiz = work.resolve("Quiz.hzb").toFile();
		String buttonKey, fieldKey, bgFieldKey, card1, card2, card3, bg1;

		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));

			// ---- new_stack
			HzMcpTest.Result r = c.call("new_stack", "path", work.resolve("no-such-folder").resolve("X").toString());
			check(r.error && r.text().contains("does not exist"), "a folder that is not there: " + r.text());
			r = c.call("new_stack", "path", work.resolve("Quiz").toString(), "width", 640, "height", 400);
			check(!r.error, "made: " + r.text());
			check(quiz.isFile(), "the .hzb file (.hzb added to the name)");
			Map<String, Object> made = m(r.json());
			check(LspJson.num(made, "cards", 0) == 1 && LspJson.num(made, "backgrounds", 0) == 1, "one card, one background: " + r.text());
			check(LspJson.list(made, "size").equals(List.of(640L, 400L)), "its size: " + r.text());
			check(Boolean.TRUE.equals(made.get("created")), "created: " + r.text());
			check("Quiz".equals(LspJson.str(made, "stack")), "named after its file: " + r.text());
			card1 = LspJson.str(LspJson.map(made, "currentCard"), "key");
			r = c.call("new_stack", "path", quiz.getPath(), "discard_unsaved", true);
			check(r.error && r.text().contains("never writes over"), "never over a file: " + r.text());

			r = c.call("get_stack");
			bg1 = "bg:" + LspJson.num(m(LspJson.list(r.json(), "backgrounds").get(0)), "id", 0);

			// ---- new_part: a button with properties and a script, a card field
			r = c.call("new_part", "kind", "field", "name", "Answer", "rect", List.of(20, 80, 300, 120));
			check(!r.error && "field".equals(LspJson.str(r.json(), "kind")), "a field: " + r.text());
			fieldKey = LspJson.str(r.json(), "key");
			check(fieldKey.startsWith(card1 + ":field:"), "on the current card: " + fieldKey);
			check(LspJson.list(r.json(), "rect").equals(List.of(20L, 80L, 300L, 120L)), "its rect: " + r.text());
			r = c.call("new_part", "kind", "button", "name", "Check", "rect", List.of(20, 20, 120, 52),
				"properties", LspJson.obj("style", "roundRect", "textSize", 14, "showName", true),
				"script", "on mouseUp\n  put \"right!\" into field \"Answer\"\nend mouseUp");
			check(!r.error && "roundRect".equals(LspJson.str(r.json(), "style")), "a round-rect button: " + r.text());
			check(LspJson.list(r.json(), "problems").isEmpty() && LspJson.num(r.json(), "scriptLines", 0) == 3, "its script: " + r.text());
			check(LspJson.num(r.json(), "unsavedChanges", 0) == 5, "new field, new button, three properties: " + r.text());
			buttonKey = LspJson.str(r.json(), "key");
			r = c.call("click", "object", buttonKey);
			check(!r.error, "clicked: " + r.text());
			r = c.call("evaluate", "expression", "field \"Answer\"");
			check("right!".equals(LspJson.str(r.json(), "value")), "the new script ran: " + r.text());

			// ---- set_properties: errors listed, the rest set
			r = c.call("set_properties", "object", card1, "properties", LspJson.obj("name", "Question 1", "script", "on x\nend x", "id", 5, "noSuchThing", 1));
			check(!r.error && LspJson.num(r.json(), "set", 0) == 2, "two of four set (a new name is a custom property): " + r.text());
			List<Object> errors = LspJson.list(r.json(), "errors");
			check(errors.size() == 2 && r.text().contains("set_script") && r.text().contains("id"), "script and id refused: " + r.text());
			r = c.call("evaluate", "expression", "the short name of this card & \"/\" & the noSuchThing of this card");
			check("Question 1/1".equals(LspJson.str(r.json(), "value")), "the card's name and custom property: " + r.text());
			r = c.call("set_properties", "object", buttonKey, "properties", LspJson.obj("textSize", "big"));
			check(!r.error && LspJson.num(r.json(), "set", 0) == 0 && LspJson.list(r.json(), "errors").size() == 1, "a value set cannot take: " + r.text());

			// ---- a background field: its text is per card
			r = c.call("new_part", "kind", "field", "on", bg1, "name", "Title", "rect", List.of(20, 140, 300, 170));
			check(!r.error, "a background field: " + r.text());
			bgFieldKey = LspJson.str(r.json(), "key");
			r = c.call("set_properties", "object", bgFieldKey, "properties", LspJson.obj("text", "First"));
			check(LspJson.list(r.json(), "errors").size() == 1 && r.text().contains("give card"), "text without card: " + r.text());
			r = c.call("set_properties", "object", bgFieldKey, "card", card1, "properties", LspJson.obj("text", "First"));
			check(!r.error && LspJson.num(r.json(), "set", 0) == 1, "text on card 1: " + r.text());

			// ---- new_card: on the same background, then on a new one
			r = c.call("new_card", "name", "Question 2");
			check(!r.error && bg1.equals(LspJson.str(LspJson.map(r.json(), "background"), "key")), "on the same background: " + r.text());
			card2 = LspJson.str(r.json(), "key");
			check(LspJson.num(r.json(), "number", 0) == 2, "after the current card: " + r.text());
			r = c.call("set_properties", "object", bgFieldKey, "card", card2, "properties", LspJson.obj("text", "Second"));
			check(!r.error && LspJson.num(r.json(), "set", 0) == 1, "text on card 2: " + r.text());
			r = c.call("get_card", "card", card2);
			check(r.text().contains("\"text\":\"Second\""), "card 2 shows its own text: " + r.text());
			r = c.call("evaluate", "expression", "the short name of this card");
			check("Question 1".equals(LspJson.str(r.json(), "value")), "the card shown stays: " + r.text());
			r = c.call("new_card", "after", card2, "background", "new", "background_name", "End", "name", "Score");
			check(!r.error && Boolean.TRUE.equals(LspJson.map(r.json(), "background").get("new")), "a new background: " + r.text());
			card3 = LspJson.str(r.json(), "key");

			// ---- what a run makes is not the tools' to change; reset_stack drops it and keeps the tools' changes
			r = c.call("run_script", "script", "go to card \"Score\"\ndoMenu \"New Card\"");
			check(!r.error, "a run made a card: " + r.text());
			r = c.call("new_part", "kind", "button");
			check(r.error && r.text().contains("made while the stack ran"), "refused on the run's card: " + r.text());
			r = c.call("reset_stack");
			check(!r.error && LspJson.num(r.json(), "cards", 0) == 3, "the run's card is gone, the tools' cards stay: " + r.text());
			check(LspJson.list(r.json(), "changesKept").size() >= 10, "the changes done again: " + r.text());
			check(!r.text().contains("changesLeftOut"), "none left out: " + r.text());
			r = c.call("evaluate", "expression", "the style of " + "card button \"Check\" of card \"Question 1\"");
			check("roundrect".equalsIgnoreCase(LspJson.str(r.json(), "value")), "the button again after the reset: " + r.text());

			// ---- open_stack refuses while changes are not saved
			r = c.call("open_stack", "path", quiz.getPath());
			check(r.error && r.text().contains("cards, parts or properties"), "unsaved changes: " + r.text());

			// ---- a field a run fills is not written; the tools' text is
			r = c.call("click", "object", buttonKey);
			check(!r.error, "clicked again: " + r.text());
			r = c.call("save_stack", "mode", "scripts");
			check(!r.error && r.text().contains("unsavedChanges") && r.text().contains("notFound"), "scripts only: the new part's script waits: " + r.text());
			r = c.call("save_stack");
			check(!r.error && LspJson.list(r.json(), "changes").size() >= 10, "saved the changes: " + r.text());
			check(!r.text().contains("\"backup\""), "a new stack needs no backup: " + r.text());
			check(!r.text().contains("notFound"), "the new button's script was written: " + r.text());
		}

		// ---- the file as saved
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("open_stack", "path", quiz.getPath());
			check(!r.error && LspJson.num(r.json(), "cards", 0) == 3 && LspJson.num(r.json(), "backgrounds", 0) == 2, "3 cards on 2 backgrounds: " + r.text());
			r = c.call("get_card", "card", card1);
			check("Question 1".equals(LspJson.str(r.json(), "name")) && r.text().contains("\"text\":\"First\""), "card 1 and its background text: " + r.text());
			check(!r.text().contains("right!"), "what the click put was not written: " + r.text());
			check(r.text().contains("\"style\":\"roundRect\""), "the button's style: " + r.text());
			r = c.call("get_script", "object", buttonKey);
			check(r.text().contains("put \"right!\" into field \"Answer\""), "its script: " + r.text());
			r = c.call("get_card", "card", card2);
			check(r.text().contains("\"text\":\"Second\""), "card 2's text: " + r.text());
			r = c.call("get_card", "card", card3);
			check(r.text().contains("\"name\":\"End\""), "the new background: " + r.text());

			// ---- delete_part, delete_card of the card shown (its background goes with it)
			r = c.call("delete_part", "object", fieldKey);
			check(!r.error && fieldKey.equals(LspJson.str(r.json(), "deleted")), "a field deleted: " + r.text());
			r = c.call("go_card", "card", card3);
			check(!r.error, "on card 3: " + r.text());
			r = c.call("delete_card", "card", card3);
			check(!r.error && r.text().contains("backgroundDeleted"), "the card and its background: " + r.text());
			check(card1.equals(LspJson.str(LspJson.map(r.json(), "currentCard"), "key")), "the next card is shown (the first): " + r.text());
			r = c.call("delete_card", "card", card1);
			check(!r.error, "card 1 deleted: " + r.text());
			r = c.call("delete_card", "card", card2);
			check(r.error && r.text().contains("only card"), "not the only card: " + r.text());
			r = c.call("save_stack");
			check(!r.error, "saved: " + r.text());
		}
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("open_stack", "path", quiz.getPath());
			check(!r.error && LspJson.num(r.json(), "cards", 0) == 1 && LspJson.num(r.json(), "backgrounds", 0) == 1, "one card left: " + r.text());
			check(card2.equals(LspJson.str(LspJson.map(r.json(), "currentCard"), "key")), "card 2: " + r.text());
		}

		// ---- an existing stack: a copy in Stack Backups before its cards are first written; cantModify refuses
		File notes = HzMcpTest.buildNotes(work.toFile());
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("open_stack", "path", notes.getPath());
			check(!r.error, "opened: " + r.text());
			r = c.call("new_card", "name", "Three", "after", "card \"Two\"");
			check(!r.error && LspJson.num(r.json(), "number", 0) == 3, "a third card: " + r.text());
			r = c.call("save_stack");
			check(!r.error && r.text().contains("\"backup\""), "saved with a backup: " + r.text());
			File backup = new File(LspJson.str(r.json(), "backup"));
			check(backup.isDirectory() && new File(backup, "_stack.xml").isFile(), "the stack folder as it was: " + backup);
			check(backup.toPath().startsWith(work.resolve("home")), "in the (test's) state folder: " + backup);
			check(!Files.readString(new File(backup, "_stack.xml").toPath()).contains("Three"), "without the new card");
			r = c.call("set_properties", "object", "stack", "properties", LspJson.obj("cantModify", true));
			check(!r.error, "cantModify set: " + r.text());
			r = c.call("new_card");
			check(r.error && r.text().contains("cantModify"), "refused while it cannot be modified: " + r.text());
			r = c.call("set_properties", "object", "stack", "properties", LspJson.obj("cantModify", false));
			check(!r.error, "cantModify taken off: " + r.text());
			r = c.call("save_stack");
			check(!r.error && !r.text().contains("\"backup\""), "one backup per opened stack: " + r.text());
		}
		System.out.println("HzMcpAuthoringTest: all checks passed");
		System.exit(0);
	}
}
