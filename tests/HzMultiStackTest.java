import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Several stacks in hz run, hz test and hz mcp (the headless core, as HyperCard goes from stack to stack): a stack left keeps
 * what its scripts changed for the session (A → B → A, go back), the stacks the scripts go to or use are found beside the
 * stack (not in the folder hz was started in) and read from copies, so the user's folder and files stay as they are (no
 * _unpacked folder beside them). hz mcp follows the scripts to the other stack: it looks at it and runs it, the tools that
 * change or save a stack wait until the scripts are back, and reset_stack forgets what the other stack changed. hz test:
 * each test starts with the stacks as their files have them. Everything is under a temporary folder.
 */
public class HzMultiStackTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static Map<String, Object> map(Object o) { return HzMcpMediaTextTest.map(o); }

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-multi-stack");
		Files.createDirectories(work.resolve("home"));
		Path stacks = work.resolve("stacks");
		Files.createDirectories(stacks);
		File stackA = stacks.resolve("A.hzb").toFile(), stackB = stacks.resolve("B.hzb").toFile();
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			make(c, stackB, "B on disk", "function fromB\n  return \"B's function\"\nend fromB");
			make(c, stackA, "", "on hello\n  put \"hello from A\" into msg\nend hello");
			Map<String, String> before = files(stacks);
			mcp(c, stackA);
			Map<String, String> after = files(stacks);
			check(after.keySet().equals(before.keySet()), "hz mcp wrote nothing beside the stacks (A and B: their save_stack): " + after);
			before = after;
			run(work, stacks);
			check(files(stacks).equals(before), "hz run wrote nothing beside the stacks: " + files(stacks).keySet());
			test(work, stacks);
			check(files(stacks).equals(before), "hz test wrote nothing beside the stacks: " + files(stacks).keySet());
		}
		System.out.println("HzMultiStackTest passed");
	}

	/** A stack with a field "Note" holding note, and a stack script */
	static void make(HzMcpTest.Client c, File f, String note, String script) throws Exception {
		check(!c.call("new_stack", "path", f.getPath()).error, "made " + f);
		check(!c.call("new_part", "kind", "field", "name", "Note", "rect", List.of(10, 10, 300, 40)).error, "a field");
		if (!note.isEmpty()) check(!c.call("set_properties", "object", "card field \"Note\"", "properties", LspJson.obj("text", note)).error, "its text");
		check(!c.call("set_script", "object", "stack", "script", script).error, "a stack script");
		check(!c.call("save_stack", "mode", "all").error, "saved");
	}

	/** The files in the folder and below, each with its size and time */
	static Map<String, String> files(Path dir) throws Exception {
		Map<String, String> m = new TreeMap<>();
		try (var w = Files.walk(dir)) {
			for (Path p : (Iterable<Path>) w::iterator) {
				File f = p.toFile();
				m.put(dir.relativize(p).toString(), f.isDirectory() ? "dir" : f.length() + "@" + f.lastModified());
			}
		}
		return m;
	}

	static void mcp(HzMcpTest.Client c, File stackA) throws Exception {
		check(!c.call("open_stack", "path", stackA.getPath()).error, "A opened");
		check(!c.call("set_script", "object", "stack", "script", "on hello\n  put \"hello from A, changed\" into msg\nend hello").error, "a change not saved");
		// ---- a run goes to B: the server follows it there, the tools work on B
		HzMcpTest.Result r = c.call("run_script", "script", "put \"changed in A\" into card field \"Note\"\ngo stack \"B\"");
		Map<String, Object> m = map(r.json());
		check(!r.error && "B".equals(m.get("stackNow")) && m.get("awayNote") != null && m.get("card") != null, "in B: " + r.text());
		r = c.call("get_stack");
		m = map(r.json());
		check(!r.error && "B".equals(m.get("stack")) && String.valueOf(m.get("path")).endsWith("B.hzb")
			&& String.valueOf(m.get("openedHere")).endsWith("A.hzb"), "get_stack shows B, where the user has it: " + r.text());
		r = c.call("evaluate", "expression", "card field \"Note\"");
		check(!r.error && "B on disk".equals(map(r.json()).get("value")), "B's field: " + r.text());
		check(!c.call("get_card").error && c.call("screenshot").image != null, "B looked at");
		r = c.call("set_script", "object", "stack", "script", "function fromB\n  return \"B's function, changed\"\nend fromB");
		check(!r.error && r.text().contains("stack \\\"B\\\""), "B's script changed in B: " + r.text());
		r = c.call("list_changes", "diffs", false);
		List<Object> stacks = HzMcpMediaTextTest.list(map(r.json()).get("stacks"));
		check(!r.error && stacks.size() == 2 && "B".equals(map(stacks.get(0)).get("stack")) && Boolean.TRUE.equals(map(stacks.get(0)).get("scriptsAreHere"))
			&& "A".equals(map(stacks.get(1)).get("stack")) && Boolean.TRUE.equals(map(stacks.get(1)).get("openedHere")), "each stack's own changes: " + r.text());
		// ---- back in A: both stacks' changes kept, the tools' changes too
		r = c.call("run_script", "script", "put \"changed in B\" into card field \"Note\"\ngo stack \"A\"\nput card field \"Note\" into msg\nhello");
		m = map(r.json());
		check(!r.error && String.valueOf(m.get("messageBox")).contains("changed in A") && String.valueOf(m.get("messageBox")).contains("hello from A, changed")
			&& "A".equals(m.get("stackNow")) && m.get("awayNote") == null, "back in A, its changes kept: " + r.text());
		r = c.call("get_stack");
		check(!r.error && "A".equals(map(r.json()).get("stack")) && map(r.json()).get("openedHere") == null, "get_stack shows A again: " + r.text());
		r = c.call("run_script", "script", "go stack \"B\"\nput card field \"Note\" && fromB() into msg\ngo back\nput the short name of this stack into msg");
		check(!r.error && r.text().contains("changed in B B's function, changed") && map(r.json()).get("awayNote") == null, "B's changes kept, go back to A: " + r.text());
		r = c.call("open_stack", "path", stackA.getPath());
		check(r.error && r.text().contains("B.hzb") && r.text().contains("The open stack"), "open_stack refused: both stacks have changes: " + r.text());
		// ---- reset_stack: A again with its change; B's change done again when the scripts go there (what runs did is gone)
		r = c.call("reset_stack");
		check(!r.error && String.valueOf(map(r.json()).get("otherStacksKeepChanges")).contains("B.hzb"), "B's changes kept through reset: " + r.text());
		r = c.call("run_script", "script", "go stack \"B\"\nput card field \"Note\" && fromB() into msg");
		check(!r.error && r.text().contains("B on disk B's function, changed"), "B as its file has it, with the tool's change: " + r.text());
		// ---- undo in B, then a change saved to B's file
		check(!c.call("set_script", "object", "stack", "script", "function fromB\n  return \"B, wrong\"\nend fromB").error, "another change in B");
		r = c.call("undo_change");
		check(!r.error && "B.hzb".equals(map(r.json()).get("stack")), "taken back in B: " + r.text());
		check("B's function, changed".equals(map(c.call("evaluate", "expression", "fromB()").json()).get("value")), "B's script as before the wrong change");
		r = c.call("save_stack");
		check(!r.error && String.valueOf(map(r.json()).get("path")).endsWith("B.hzb"), "save_stack wrote B: " + r.text());
		check(text(stackA.getParentFile().toPath().resolve("B.hzb")).contains("B's function, changed"), "in B's file");
		// ---- back home: A's change waits; a stack in use beside it
		r = c.call("run_script", "script", "go stack \"A\"\nstart using stack \"B\"\nput fromB() into msg");
		check(!r.error && r.text().contains("B's function, changed"), "a stack in use beside it, as saved: " + r.text());
		check(!c.call("save_stack").error, "A saved");
		check(((Number) map(c.call("list_changes").json()).get("count")).intValue() == 0, "nothing left to save");
		check(!c.call("reset_stack").error && "A".equals(map(c.call("get_stack").json()).get("stack")), "home again");
	}

	/** A .hzb's _stack.xml */
	static String text(Path hzb) throws Exception {
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(hzb.toFile())) {
			return new String(z.getInputStream(z.getEntry("_stack.xml")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
		}
	}

	static void run(Path work, Path stacks) throws Exception {
		// (started in work, not beside the stacks: B is found beside A all the same)
		HzCliTest.Run r = HzCliTest.hz(work, "run", stacks.resolve("A.hzb").toString(), "-e", String.join("\n",
			"put \"changed in A\" into card field \"Note\"",
			"go stack \"B\"",
			"put \"in \" & the short name of this stack & \": \" & card field \"Note\"",
			"put \"changed in B\" into card field \"Note\"",
			"go stack \"A\"",
			"put \"back: \" & card field \"Note\"",
			"go stack \"B\"",
			"put \"B again: \" & card field \"Note\"",
			"go back",
			"put \"go back: \" & the short name of this stack"));
		check(r.code == 0, "hz run: " + r.out + r.err);
		check(r.out.contains("in B: B on disk") && r.out.contains("back: changed in A") && r.out.contains("B again: changed in B")
			&& r.out.contains("go back: A"), "hz run keeps what each stack changed: " + r.out);
	}

	static void test(Path work, Path stacks) throws Exception {
		Files.writeString(work.resolve("multi.test.hts"), String.join("\n",
			"-- @stack " + stacks.resolve("A.hzb"),
			"on testChangesB",
			"  go stack \"B\"",
			"  put \"changed by a test\" into card field \"Note\"",
			"  go stack \"A\"",
			"  go stack \"B\"",
			"  assertEqual card field \"Note\", \"changed by a test\"",
			"end testChangesB",
			"on testSeesTheFile",
			"  go stack \"B\"",
			"  assertEqual card field \"Note\", \"B on disk\"",
			"end testSeesTheFile", ""));
		HzCliTest.Run r = HzCliTest.hz(work, "test", "multi.test.hts");
		check(r.code == 0 && r.out.contains("2 passed"), "hz test: each test starts with the stacks as their files have them: " + r.out + r.err);
	}
}
