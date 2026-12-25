import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The command line (src/cli: hz run, hz test), as a build server runs it: each command in a JVM of its own, from a work
 * folder with a stack made here (the "Inventory" stack of tools/cli-example). Checked: the exit codes, what is printed,
 * the place of a failure (the test file's line) and of a script error (the handlers that led there), the JUnit and TAP
 * reports, the time limit, that every test gets the stack as it was and that the stack file itself is never written.
 *
 *   java -cp build/classes:build/test-classes HzCliTest                 the test
 *   java -cp build/classes:build/test-classes HzCliTest build <dir>     writes Inventory.hzb into dir (the example's stack)
 */
public class HzCliTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** A stack of two cards: Main with a field Items and a button Add, Settings; its script keeps a list of items */
	static File buildInventory(File dir) throws Exception {
		File hzb = new File(dir, "Inventory.hzb");
		hzb.mkdirs();
		OStack stack = new OStack(null);
		stack.file = new File(hzb, "_stack.xml");
		stack.name = "Inventory";
		stack.rsrc = new Rsrc(stack);
		stack.scriptList = new ArrayList<String>();
		stack.width = 512; stack.height = 342; stack.userLevel = 5;
		stack.createdByVersion = HZ.longVersion; stack.lastCompactedVersion = HZ.longVersion; stack.firstEditedVersion = HZ.longVersion;
		for (int i = 0; i < stack.Pattern.length; i++) stack.Pattern[i] = "";
		stack.setScript(String.join("\n",
			"-- Inventory: a list of items and how many of each, one per line of field \"Items\" (name tab quantity)",
			"on openStack",
			"  global gOpened",
			"  put \"yes\" into gOpened",
			"end openStack",
			"",
			"on addItem pName, pQty",
			"  if pName is empty then",
			"    answer \"An item needs a name.\"",
			"    exit addItem",
			"  end if",
			"  if pQty is empty then put 1 into pQty",
			"  if pQty is not a number then return \"bad quantity\"",
			"  if cd fld \"Items\" of cd \"Main\" is not empty then put return after cd fld \"Items\" of cd \"Main\"",
			"  put pName & tab & pQty after cd fld \"Items\" of cd \"Main\"",
			"  return empty",
			"end addItem",
			"",
			"function itemCount",
			"  return the number of lines of cd fld \"Items\" of cd \"Main\"",
			"end itemCount",
			"",
			"function totalQuantity",
			"  put 0 into total",
			"  set the itemDelimiter to tab",
			"  repeat for each line l in cd fld \"Items\" of cd \"Main\"",
			"    add item 2 of l to total",
			"  end repeat",
			"  return total",
			"end totalQuantity",
			"",
			"on clearItems",
			"  put empty into cd fld \"Items\" of cd \"Main\"",
			"end clearItems",
			"",
			"on restock",
			"  checkSupplier \"north\"",
			"end restock",
			"",
			"on checkSupplier pName",
			"  put supplierCode(pName) into code",
			"end checkSupplier"));
		HZ.setStack(stack);
		OBackground bg = new OBackground(stack);
		bg.id = 2305; bg.bitmapName = "";
		stack.AddNewBg(bg);
		stack.firstBg = bg.id;
		OCard main = card(stack, bg, 3001, "Main");
		OField items = new OField(main, 1);
		items.name = "Items"; items.style = 3; items.left = 20; items.top = 20; items.width = 300; items.height = 200;
		items.textFont = "Geneva"; items.textSize = 12; items.textHeight = 16;
		main.partsList.add(items); main.fldList.add(items);
		items.setText("apple\t3\rpear\t2");
		OButton add = new OButton(main, 2);
		add.name = "Add"; add.style = 1; add.left = 340; add.top = 20; add.width = 120; add.height = 24;
		add.textFont = "Chicago"; add.textSize = 12;
		add.setScript("on mouseUp\n  ask \"Which item?\"\n  if it is not empty then addItem it\nend mouseUp");
		main.partsList.add(add); main.btnList.add(add);
		OCard settings = card(stack, bg, 3002, "Settings");
		settings.setScript("on openCard\n  global gSettingsShown\n  add 1 to gSettingsShown\nend openCard");
		if (!XMLwrite.withoutAutosave(stack).saveStackNow()) throw new IllegalStateException("could not write " + hzb);
		return hzb;
	}

	/** A stack whose two cards talk (hz dialogue), with its English */
	static File buildTalk(File dir) throws Exception {
		File hzb = new File(dir, "Talk.hzb");
		hzb.mkdirs();
		OStack stack = new OStack(null);
		stack.file = new File(hzb, "_stack.xml");
		stack.name = "Talk";
		stack.rsrc = new Rsrc(stack);
		stack.scriptList = new ArrayList<String>();
		stack.width = 512; stack.height = 342; stack.userLevel = 5;
		stack.createdByVersion = HZ.longVersion; stack.lastCompactedVersion = HZ.longVersion; stack.firstEditedVersion = HZ.longVersion;
		for (int i = 0; i < stack.Pattern.length; i++) stack.Pattern[i] = "";
		HZ.setStack(stack);
		OBackground bg = new OBackground(stack);
		bg.id = 2305; bg.bitmapName = "";
		stack.AddNewBg(bg);
		stack.firstBg = bg.id;
		card(stack, bg, 3001, "Gate").setScript(String.join("\n",
			"on openCard",
			"  start dialogue \"gate\"",
			"end openCard",
			"",
			"dialogue \"gate\"",
			"  ｜門番《もんばん》 (Angry): ｜止《と》まれ。 [voice \"Stop\"]",
			"  & ここは｜通《とお》せない。",
			"  choose",
			"    - 頼む [once]",
			"      => inside",
			"    - 帰る [cancel]",
			"  end choose",
			"end dialogue"));
		card(stack, bg, 3002, "Hall").setScript("dialogue \"inside\"\n  : 静かだ。\n  => cellar\nend dialogue");
		if (!XMLwrite.withoutAutosave(stack).saveStackNow()) throw new IllegalStateException("could not write " + hzb);
		write(hzb.toPath().resolve("Languages/en.po"), "msgid \"\"", "msgstr \"Content-Type: text/plain; charset=UTF-8\\n\"", "",
			"msgid \"止まれ。\\nここは通せない。\"", "msgstr \"Halt.\\nNo one passes.\"", "", "msgid \"頼む\"", "msgstr \"Please\"");
		return hzb;
	}

	static OCard card(OStack stack, OBackground bg, int id, String name) {
		OCard c = new OCard(stack);
		c.id = id; c.name = name; c.bgid = bg.id; c.bg = bg; c.parent = bg; c.bitmapName = "";
		stack.AddNewCard(id);
		if (stack.firstCard == 0) stack.firstCard = id;
		return c;
	}

	// ---- running the command line ----

	static final class Run { int code; String out, err; }

	static Run hz(Path work, String... args) throws Exception {
		List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
			"-Duser.home=" + work.resolve("home"), "-Xss16m", "-cp", absoluteClassPath(), "HzCli"));
		cmd.addAll(List.of(args));
		ProcessBuilder pb = new ProcessBuilder(cmd).directory(work.toFile());
		pb.environment().remove("GITHUB_ACTIONS");
		Path out = work.resolve("stdout.txt"), err = work.resolve("stderr.txt");
		pb.redirectOutput(out.toFile()).redirectError(err.toFile());
		Process p = pb.start();
		check(p.waitFor(120, java.util.concurrent.TimeUnit.SECONDS), "hz " + String.join(" ", args) + " ended within 120 s");
		Run r = new Run();
		r.code = p.exitValue();
		r.out = Files.readString(out, StandardCharsets.UTF_8);
		r.err = Files.readString(err, StandardCharsets.UTF_8);
		return r;
	}

	static String absoluteClassPath() {
		StringBuilder b = new StringBuilder();
		for (String e : System.getProperty("java.class.path").split(File.pathSeparator)) {
			if (b.length() > 0) b.append(File.pathSeparator);
			b.append(Path.of(e).toAbsolutePath());
		}
		return b.toString();
	}

	static void write(Path f, String... lines) throws Exception {
		Files.createDirectories(f.getParent());
		Files.writeString(f, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
	}

	static String digest(Path dir) throws Exception {
		java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
		try (var w = Files.walk(dir)) {
			for (Path f : (Iterable<Path>) w.sorted()::iterator) {
				md.update(dir.relativize(f).toString().getBytes(StandardCharsets.UTF_8));
				if (Files.isRegularFile(f)) md.update(Files.readAllBytes(f));
			}
		}
		return java.util.HexFormat.of().formatHex(md.digest());
	}

	public static void main(String[] a) throws Exception {
		if (a.length == 2 && a[0].equals("build")) {
			System.out.println("wrote " + buildInventory(new File(a[1])));
			System.exit(0);
		}
		Path work = Files.createTempDirectory("hz-cli-test");
		Files.createDirectories(work.resolve("home"));
		buildInventory(work.toFile());
		String before = digest(work.resolve("Inventory.hzb"));

		runChecks(work);
		testChecks(work);
		dialogueChecks(work);

		check(before.equals(digest(work.resolve("Inventory.hzb"))), "the stack file was never written");

		// the example project (tools/cli-example) passes as it is
		Path example = work.resolve("example");
		CliSession.copyTree(Path.of("tools/cli-example"), example);
		Files.createDirectories(example.resolve("home"));
		Run r = hz(example, "test", "--junit", "out.xml");
		check(r.code == 0 && r.out.contains("OK: 10 passed"), "the example's tests pass:\n" + r.out + r.err);
		System.out.println("HzCliTest: all checks passed");
		System.exit(0);
	}

	static void runChecks(Path work) throws Exception {
		// values, in the order given; put prints a line
		Run r = hz(work, "run", "Inventory.hzb", "--eval", "the short name of this card", "--function", "itemCount",
			"--handler", "addItem", "--arg", "plum", "--arg", "5", "--function", "totalQuantity", "-e", "put \"done\" & return & \"two\"");
		check(r.code == 0, "run: exit 0: " + r.code + " " + r.err);
		check(r.out.equals("Main\n2\n10\ndone\ntwo\n"), "run: the values and the put, in order: [" + r.out + "]");

		// the result a handler returns
		r = hz(work, "run", "Inventory.hzb", "--handler", "addItem", "--arg", "fig", "--arg", "many");
		check(r.code == 0 && r.out.equals("bad quantity\n"), "run: the result of a handler: " + r.code + " [" + r.out + "]");

		// the selectedLine and selectedField after select (they were empty without a window; 3D Mix Bug Hunt card 08)
		r = hz(work, "run", "Inventory.hzb", "-e", "put \"a\" & return & \"b\" & return & \"c\" into cd fld \"Items\"\n"
			+ "select line 2 of cd fld \"Items\"\nput the selectedLine\nput the selectedField\nput the selectedText");
		check(r.code == 0 && r.out.matches("line 2 of (card|cd) field \\d+\n(card|cd) field \\d+\nb\n"),
			"run: the selectedLine / selectedField after select: " + r.code + " [" + r.out + "] " + r.err);
		// select button, then doMenu Copy / Paste Button (select chose nothing for the Edit menu without a window)
		r = hz(work, "run", "Inventory.hzb", "-e", "put the number of cd btns into n\nchoose button tool\nselect cd btn \"Add\"\n"
			+ "doMenu \"Copy Button\"\ndoMenu \"Paste Button\"\nchoose browse tool\nput the number of cd btns - n");
		check(r.code == 0 && r.out.equals("1\n"), "run: select, Copy Button, Paste Button: " + r.code + " [" + r.out + "] " + r.err);

		// the long name is a full path on a volume, as in the app ("Macintosh HD:…", "Home:…"), and a file beside the stack named
		// from it is made there (it was ":var:folders:…:Inventory", a partial path: "open file" of its folder & "Scores.txt" looked
		// for that whole path under the stack's folder, "File is not open"; Glyph Corridor's benchmark file)
		r = hz(work, "run", "Inventory.hzb", "-e", String.join("\n",
			"put the long name of this stack into p",
			"delete char 1 to offset(quote, p) of p",
			"delete last char of p",
			"put (char 1 of p is \":\") & \",\" & (\":\" is in p)",
			"repeat with i = the length of p down to 1",
			"  if char i of p is \":\" then exit repeat",
			"end repeat",
			"put char 1 to i of p & \"Scores.txt\" into f",
			"open file f",
			"write \"beside\" to file f",
			"close file f",
			"open file f",
			"read from file f for 6",
			"close file f",
			"put it"));
		check(r.code == 0 && r.out.equals("false,true\nbeside\n"),
			"run: the long name is a full path and a file named from it is written beside the stack: " + r.code + " [" + r.out + "] " + r.err);

		// --to, --card, and the opening messages
		r = hz(work, "run", "Inventory.hzb", "--card", "Settings", "--eval", "the short name of this card", "--eval", "gSettingsShown",
			"-e", "global gOpened\nput gOpened");
		check(r.code == 0 && r.out.equals("Settings\n1\nyes\n"), "run: --card and the opening messages: [" + r.out + "] " + r.err);
		r = hz(work, "run", "Inventory.hzb", "--no-startup", "-e", "global gOpened\nput \"[\" & gOpened & \"]\"");
		check(r.code == 0 && r.out.equals("[]\n"), "run: --no-startup: [" + r.out + "]");
		r = hz(work, "run", "Inventory.hzb", "--to", "card button \"Add\" of card \"Main\"", "--handler", "mouseUp", "--ask", "kiwi",
			"--function", "itemCount", "--eval", "line 3 of cd fld \"Items\"");
		check(r.code == 0 && r.out.equals("3\nkiwi\t1\n"), "run: --to a button, --ask: [" + r.out + "] " + r.err);

		// a script error: exit 1, the message, the place and the handlers that led there
		r = hz(work, "run", "Inventory.hzb", "--handler", "restock");
		check(r.code == 1, "run: a script error exits 1: " + r.code);
		check(r.err.contains("suppliercode") && r.err.contains("at checkSupplier (stack \"Inventory\", line 41): put supplierCode(pName) into code")
			&& r.err.contains("in restock (stack \"Inventory\", line 37)"), "run: the error, its place and the handlers: " + r.err);
		r = hz(work, "run", "Inventory.hzb", "--handler", "noSuchHandler");
		check(r.code == 1 && r.err.contains("noSuchHandler"), "run: a message no handler takes is an error: " + r.code + " " + r.err);

		// --json
		r = hz(work, "run", "Inventory.hzb", "--json", "--eval", "2*21", "-e", "put \"x\"\nanswer \"Sure?\" with \"No\" or \"Yes\"", "--answer", "No");
		check(r.code == 0 && r.out.trim().startsWith("{") && r.out.contains("\"ok\":true") && r.out.contains("\"results\":[\"42\"]")
			&& r.out.contains("\"output\":[\"x\"]") && r.out.contains("Sure? [No, Yes] -> No"), "run: --json: " + r.out);
		r = hz(work, "run", "Inventory.hzb", "--json", "--handler", "restock");
		check(r.code == 1 && r.out.contains("\"ok\":false") && r.out.contains("\"error\":{\"message\":"), "run: --json error: " + r.out);

		// the time limit
		long t0 = System.nanoTime();
		r = hz(work, "run", "Inventory.hzb", "--timeout", "2", "-e", "put 0 into x\nrepeat forever\nadd 1 to x\nend repeat");
		check(r.code == 124 && r.err.contains("Timed out after 2 s"), "run: --timeout: " + r.code + " " + r.err);
		check((System.nanoTime() - t0) / 1e9 < 30, "run: the time limit stopped the loop");
		// a handler that queues itself again and again (each run of it short) stops at the limit too
		t0 = System.nanoTime();
		r = hz(work, "run", "Inventory.hzb", "--timeout", "2",
			"-e", "set the script of this stack to \"on again\" & return & \"send \" & quote & \"again\" & quote & \" to me in 0 ticks\" & return & \"end again\"",
			"-e", "send \"again\" to this stack");
		check(r.code == 124 && r.err.contains("Timed out after 2 s"), "run: a message that queues itself stops at the limit: " + r.code + " " + r.err);
		check((System.nanoTime() - t0) / 1e9 < 10, "run: it stopped at the limit, not at the hard one");

		// mistakes in the command line, a stack that is not there
		check(hz(work, "run").code == 2, "run without a stack: exit 2");
		check(hz(work, "run", "Inventory.hzb", "--bogus").code == 2, "an unknown option: exit 2");
		check(hz(work, "frobnicate").code == 2, "an unknown command: exit 2");
		check(hz(work, "run", "Nowhere.hzb").code == 3, "a missing stack: exit 3");
		r = hz(work, "version");
		check(r.code == 0 && r.out.startsWith("HyperZebra "), "version: " + r.out);
	}

	/** hz dialogue: the table of what is said, with the readings, with a translation, where each goes on, as JSON */
	static void dialogueChecks(Path work) throws Exception {
		buildTalk(work.toFile());
		String before = digest(work.resolve("Talk.hzb"));
		Run r = hz(work, "dialogue", "Talk.hzb");
		check(r.code == 0 && !r.err.contains("hz dialogue"), "dialogue: exit 0: " + r.err);
		String[] t = r.out.split("\n");
		check(t.length == 5 && t[0].equals("object\tdialogue\tnumber\tkind\tname\tface\ttext\tvoice\twhen\tline"), "dialogue: a heading and four lines:\n" + r.out);
		check(t[1].equals("card \"Gate\"\tgate\t1\ttalk\t門番\tAngry\t止まれ。\\nここは通せない。\tStop\t\t6"), "dialogue: a line with its face, its voice and the one that goes on from it: " + t[1]);
		check(t[2].equals("card \"Gate\"\tgate\t2\tchoice\t\t\t頼む\t\t[once]\t9"), "dialogue: a choice: " + t[2]);
		check(t[4].startsWith("card \"Hall\"\tinside\t1\ttalk\t\t\t静かだ。"), "dialogue: no one's line, of another card: " + t[4]);
		r = hz(work, "dialogue", "Talk.hzb", "--ruby", "--lang", "en");
		t = r.out.split("\n");
		check(r.code == 0 && t[0].endsWith("\tline\ten") && t[1].contains("\t｜門番《もんばん》\t") && t[1].endsWith("\t6\tHalt.\\nNo one passes."), "dialogue --ruby --lang: " + r.out);
		check(t[2].endsWith("\tPlease") && t[3].endsWith("\t11\t"), "dialogue --lang: a choice with its English, one without: " + r.out);
		r = hz(work, "dialogue", "Talk.hzb", "--flow");
		check(r.code == 0 && r.out.contains("gate\t2\tstart\tcard \"Gate\", on openCard\t\t\n") && r.out.contains("gate\t9\tchoice\t頼む\tinside\t\n")
			&& r.out.contains("gate\t11\tchoice\t帰る\t\t\n") && r.out.contains("inside\t3\tgo\t=> cellar\tcellar (not found)\t\n"), "dialogue --flow:\n" + r.out);
		r = hz(work, "dialogue", "Talk.hzb", "--json");
		check(r.code == 0 && LspJson.parse(r.out) instanceof List<?> l && l.size() == 4, "dialogue --json: " + r.out);
		r = hz(work, "dialogue", "Inventory.hzb");
		check(r.code == 0 && r.out.split("\n").length == 1 && r.err.contains("no dialogues"), "dialogue: a stack without any: " + r.out + r.err);
		check(hz(work, "dialogue").code == 2 && hz(work, "dialogue", "Talk.hzb", "--lang", "!").code == 2, "dialogue: mistakes in the command line: exit 2");
		check(hz(work, "dialogue", "Nowhere.hzb").code == 3, "dialogue: a missing stack: exit 3");
		check(before.equals(digest(work.resolve("Talk.hzb"))), "dialogue: the stack was only read");
	}

	static void testChecks(Path work) throws Exception {
		Path tests = work.resolve("tests");
		write(tests.resolve("inventory.test.hts"),
			"-- @stack ../Inventory.hzb",
			"on setUp",
			"  clearItems",
			"end setUp",
			"",
			"on testStartsEmpty",
			"  assertEqual itemCount(), 0",
			"end testStartsEmpty",
			"",
			"on testAddItem",
			"  addItem \"plum\", 4",
			"  assertEqual itemCount(), 1",
			"  assertEqual line 1 of cd fld \"Items\", \"plum\" & tab & 4",
			"  assertEqual the result, empty",
			"end testAddItem",
			"",
			"on testTotal",
			"  addItem \"a\", 2",
			"  addItem \"b\", 3.5",
			"  assertEqual totalQuantity(), 5.5",
			"end testTotal",
			"",
			"on testNeedsAName",
			"  addItem empty",
			"  assertEqual itemCount(), 0",
			"  assertContains dialogLog(), \"needs a name\"",
			"end testNeedsAName",
			"",
			"on testButton",
			"  respondWith \"OK\", \"kiwi\"",
			"  send \"mouseUp\" to cd btn \"Add\"",
			"  assertEqual line 1 of cd fld \"Items\", \"kiwi\" & tab & 1",
			"end testButton",
			"",
			"on testOpenStackRan",
			"  global gOpened",
			"  assertEqual gOpened, \"yes\"",
			"end testOpenStackRan",
			"",
			"on testWrongTotal",
			"  addItem \"a\", 2",
			"  assertEqual totalQuantity(), 3, \"the total\"",
			"end testWrongTotal",
			"",
			"on testRestock",
			"  restock",
			"end testRestock",
			"",
			"on testSkipped",
			"  skip \"needs a printer\"",
			"end testSkipped",
			"",
			"on testErrors",
			"  assertError \"get nothing(\", \"(\"",
			"  assertError \"restock\", \"supplierCode\"",
			"end testErrors",
			"",
			"on testSlow",
			"  put 0 into x",
			"  repeat forever",
			"    add 1 to x",
			"  end repeat",
			"end testSlow");
		write(tests.resolve("settings.test.hts"),
			"-- @stack ../Inventory.hzb",
			"-- @card Settings",
			"on testStartsOnSettings",
			"  global gSettingsShown",
			"  assertEqual the short name of this card, \"Settings\"",
			"  assertEqual gSettingsShown, 1",
			"  go card \"Main\"",
			"  assertEqual the short name of this card, \"Main\"",
			"end testStartsOnSettings",
			"",
			"on testFieldUntouched",
			"  -- the stack again as it was: the first test's changes are gone",
			"  assertEqual the number of lines of cd fld \"Items\" of cd \"Main\", 2",
			"  put empty into cd fld \"Items\" of cd \"Main\"",
			"end testFieldUntouched",
			"",
			"on testFieldUntouchedAgain",
			"  assertEqual the number of lines of cd fld \"Items\" of cd \"Main\", 2",
			"end testFieldUntouchedAgain");
		write(tests.resolve("nostack.test.hts"),
			"function square x",
			"  return x * x",
			"end square",
			"on testSquare",
			"  assertEqual square(7), 49",
			"  assert square(2) = 4",
			"  assertFalse square(2) = 5",
			"  assertNotEqual square(3), 10",
			"  assertMatches \"ab12\", \"^[a-z]+\\d+$\"",
			"end testSquare");

		Run r = hz(work, "test", "--timeout", "3", "--junit", "out/junit.xml");
		check(r.code == 1, "test: failures exit 1: " + r.code + "\n" + r.out + r.err);
		String o = r.out;
		for (String pass : new String[] {"testStartsEmpty", "testAddItem", "testTotal", "testNeedsAName", "testButton", "testOpenStackRan",
				"testErrors", "testStartsOnSettings", "testFieldUntouched", "testFieldUntouchedAgain", "testSquare"})
			check(o.contains("  PASS  " + pass + " ("), "test: " + pass + " passed:\n" + o);
		check(o.contains("  FAIL  testWrongTotal") && o.contains("the total: expected \"3\" but was \"2\"")
			&& o.contains("at tests/inventory.test.hts:42") && o.contains("42 | assertEqual totalQuantity(), 3, \"the total\""),
			"test: the failure with its line:\n" + o);
		check(o.contains("  ERROR testRestock") && o.contains("suppliercode") && o.contains("at checkSupplier (stack \"Inventory\", line 41): put supplierCode(pName) into code")
			&& o.contains("in restock (stack \"Inventory\", line 37)") && o.contains("in testRestock (tests/inventory.test.hts:46)") && o.contains("46 | restock"),
			"test: a script error in the stack, with the handlers:\n" + o);
		check(o.contains("  SKIP  testSkipped: needs a printer"), "test: skipped:\n" + o);
		check(o.contains("  ERROR testSlow") && o.contains("Timed out after 3 s"), "test: the time limit:\n" + o);
		check(o.contains("FAILED: 11 passed, 1 failed, 2 errors, 1 skipped"), "test: the summary:\n" + o);

		// the JUnit report: well formed, with the counts and the failure's line
		org.w3c.dom.Document doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(work.resolve("out/junit.xml").toFile());
		org.w3c.dom.Element root = doc.getDocumentElement();
		check(root.getTagName().equals("testsuites") && root.getAttribute("tests").equals("15") && root.getAttribute("failures").equals("1")
			&& root.getAttribute("errors").equals("2") && root.getAttribute("skipped").equals("1"), "junit: the counts: " + Files.readString(work.resolve("out/junit.xml")));
		check(doc.getElementsByTagName("testsuite").getLength() == 3, "junit: a suite per file");
		boolean lineFound = false;
		org.w3c.dom.NodeList cases = doc.getElementsByTagName("testcase");
		for (int i = 0; i < cases.getLength(); i++) {
			org.w3c.dom.Element c = (org.w3c.dom.Element) cases.item(i);
			if (c.getAttribute("name").equals("testWrongTotal")) lineFound = c.getAttribute("line").equals("42") && c.getElementsByTagName("failure").getLength() == 1;
		}
		check(lineFound, "junit: the failure at its line");

		// --filter, --list, --tap, --fail-fast, all passing
		r = hz(work, "test", "--filter", "settings", "--filter", "testSquare");
		check(r.code == 0 && r.out.contains("OK: 4 passed, 0 failed, 0 errors, 0 skipped"), "test: --filter, all passing exits 0:\n" + r.out + r.err);
		r = hz(work, "test", "tests/inventory.test.hts", "--list");
		check(r.code == 0 && r.out.contains("tests/inventory.test.hts:10 testAddItem") && !r.out.contains("PASS"), "test: --list:\n" + r.out);
		r = hz(work, "test", "tests/inventory.test.hts", "--tap", "--timeout", "3");
		check(r.out.startsWith("TAP version 13\n1..11\n") && r.out.contains("ok 2 - tests/inventory.test.hts testAddItem")
			&& r.out.contains("not ok 7 - tests/inventory.test.hts testWrongTotal") && r.out.contains("# SKIP needs a printer"), "test: --tap:\n" + r.out);
		r = hz(work, "test", "tests/inventory.test.hts", "--fail-fast");
		check(r.code == 1 && r.out.contains("testWrongTotal") && !r.out.contains("testRestock"), "test: --fail-fast stops:\n" + r.out);

		// no tests, no such folder, a file that names a missing stack
		check(hz(work, "test", "--filter", "nothing-matches-this").code == 2, "test: no tests: exit 2");
		check(hz(work, "test", "no-such-folder").code == 2, "test: a missing folder: exit 2");
		write(work.resolve("broken/missing.test.hts"), "-- @stack ../Gone.hzb", "on testA", "end testA");
		r = hz(work, "test", "broken");
		check(r.code == 1 && r.out.contains("No such stack"), "test: a missing stack is an error:\n" + r.out);
	}
}
