import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Dialogues in the author's tools (DIALOGUE-SPEC-ja.md §10): the script editor's indentation and the coloured parts of the
 * lines, what the checker says (lines that cannot be read, the ! lines as a handler's, names that are not there, dialogues
 * nothing starts, more choices than the window has buttons), completion in a dialogue and of its name, the changed handlers
 * the script guard tells, a dialogue gone through by a script of hz run and hz test.
 */
public class DialogueEditorTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void same(Object want, Object got, String what) { check(want.equals(got), what + ":\n" + got + "\n(not)\n" + want); }

	private static List<String> lint(ScriptLint.Names names, String... lines) {
		ArrayList<String> out = new ArrayList<>();
		for (ScriptArea.ScriptDiagnostic d : ScriptArea.analyzeScript(String.join("\n", lines), names)) out.add((d.line + 1) + (d.warning ? " ~ " : " ") + d.english);
		return out;
	}
	private static ScriptLint.Names names(String... dialogues) {
		ScriptLint.Names n = new ScriptLint.Names();
		n.dialogues = new java.util.HashSet<>(List.of(dialogues));
		n.startedDialogues = new java.util.HashSet<>(List.of("gate"));
		return n;
	}

	public static void main(String[] args) throws Exception {
		HZ.setIntl(new International("en"));
		if (Platform.get() == null) Platform.set(new PortablePlatform());
		indentation();
		colours();
		checker();
		completion();
		guard();
		godot();
		java.io.PrintStream out = System.out, err = System.err; // (the session takes them)
		try { commandLine(); }
		catch (Throwable t) { t.printStackTrace(err); err.flush(); System.exit(1); }
		out.println("DialogueEditorTest: OK");
		out.flush();
		System.exit(0);
	}

	private static void indentation() {
		String good = String.join("\n", "on mouseUp", "  start dialogue \"gate\"", "end mouseUp", "",
			"dialogue \"gate\" who",
			"  -- a note",
			"  ! global gKeys",
			"  Guard (Worried): if this then",
			"  & repeat",
			"  choose",
			"    - Show the key [if gKeys > 0]",
			"      ! if gKeys = 1 then beep",
			"      ! if gKeys > 5 then",
			"        Guard: Many!",
			"        ! repeat 3 times",
			"          : clank",
			"        ! end repeat",
			"      ! else if gKeys > 2 then",
			"        : some",
			"      ! else",
			"        choose",
			"          - A",
			"          - B",
			"            : b",
			"        end choose",
			"      ! end if",
			"    - Go",
			"  end choose",
			"  ! if who is empty then beep",
			"  ! else put who",
			"  => \"other\"",
			"end dialogue", "",
			"on idle", "  if x then", "    beep", "  end if", "end idle");
		StringBuilder flat = new StringBuilder();
		for (String l : good.split("\n", -1)) flat.append(flat.length() > 0 ? "\n" : "").append(l.strip());
		same(good, ScriptArea.reindent(flat.toString()), "indented");
		same(good, ScriptArea.reindent(good), "and left as it is");
		// not closed yet: the handler after it is not pulled in
		same("dialogue \"a\"\n  : one\n  \non idle\n  beep\nend idle", ScriptArea.reindent("dialogue \"a\"\n: one\n\non idle\nbeep\nend idle"), "a dialogue without its end");
		same("on x\n  dialogue \"a\"\nend x", ScriptArea.reindent("on x\ndialogue \"a\"\nend x"), "a line in a handler is the handler's");
	}

	private static String spans(String line) {
		StringBuilder b = new StringBuilder();
		for (DialogueLint.Span s : DialogueLint.spans(line, DialogueScript.row(line, 0))) b.append(b.length() > 0 ? "/" : "").append(s.part()).append(' ').append(line, s.from(), s.to());
		return b.toString();
	}
	private static void colours() {
		same("NAME Guard/FACE Worried/VALUE {x + 1}/TAG [if y]", spans("  Guard (Worried): It is {x + 1}, {{no}}. [if y]"), "talk");
		same("MARK :/VALUE {a}", spans("  : {a}"), "without a name");
		same("MARK -/TAG [if a] [enabled if b]", spans("- Go [if a] [enabled if b]"), "a choice");
		same("MARK !", spans("! put 1 into x"), "a statement: its mark");
		same("JUMP => other", spans("  => other"), "=>");
		same("COMMENT -- a: b", spans("  -- a: b"), "a note");
		same("MARK choose", spans("choose"), "choose");
		same("", spans("what"), "a line that cannot be read");
	}

	private static void checker() {
		same(List.of(), lint(names(), "on mouseUp", "  start dialogue \"gate\" with 1, 2", "  advance dialogue", "  advance dialogue with choice 2", "  stop dialogue", "end mouseUp",
			"dialogue \"gate\" a, b", "  Guard: on and -- \"on {a + b} (", "  ! put a into x ¬", "  & b", "  : {x} [if x > 1]", "  ! repeat with i = 1 to 3", "    : {i}", "    ! next repeat", "  ! end repeat",
			"  ! exit dialogue", "end dialogue"), "nothing wrong");
		List<String> got = lint(names(), "dialogue \"gate\"", "  what", "  Guard: x", "  ! nothere 1", "end dialogue");
		same(1, got.size(), "a line that cannot be read, alone: " + got);
		check(got.get(0).startsWith("2 This line of the dialogue cannot be read"), got.get(0));
		got = lint(names(), "dialogue \"gate\"", "  Guard: {nothere(1)}", "  ! nothere 1", "  ! put 1 & into x", "end dialogue");
		check(got.size() == 3 && got.get(0).startsWith("2 ~") && got.get(1).startsWith("3 ~") && got.get(2).startsWith("4 "), "its ! lines and its values as a handler's: " + got);
		got = lint(names(), "dialogue \"gate\"", "  ! if x then", "  : a", "end dialogue");
		check(got.size() == 1 && got.get(0).startsWith("2 "), "an if without its end, told once: " + got);
		got = lint(names(), "dialogue \"gate\"", "  choose", "    - a", "end dialogue");
		same(List.of("2 Cannot find end choose"), got, "choose without its end");
		got = lint(names("there"), "dialogue \"gate\"", "  => there", "  => nowhere", "  ! start dialogue \"none\"", "end dialogue", "on mouseUp", "  start dialogue \"There\"", "  start dialogue \"gone\"", "end mouseUp");
		same(List.of("3 ~ There is no dialogue named \"nowhere\" in this stack", "4 ~ There is no dialogue named \"none\" in this stack", "8 ~ There is no dialogue named \"gone\" in this stack"), got, "names that are not there");
		same(List.of(), lint(null, "dialogue \"x\"", "  => nowhere", "end dialogue"), "a script of no stack: the names are not known");
		got = lint(names(), "dialogue \"lone\"", "  : a", "end dialogue", "dialogue \"Lone\"", "  : b", "end dialogue");
		same(List.of("1 ~ Nothing starts this dialogue: start dialogue \"lone\"", "4 ~ Nothing starts this dialogue: start dialogue \"Lone\"",
			"4 ~ The dialogue \"Lone\" is already on line 1; this one is never shown."), got, "never started; twice");
		same(List.of(), lint(names(), "dialogue \"lone\"", "  : a", "end dialogue", "on x which", "  start dialogue which", "end x"), "one worked out as it runs may be it");
		ScriptLint.Names two = names();
		two.dialogueChoices = 2;
		got = lint(two, "dialogue \"gate\"", "  choose", "    - a", "    - b", "    - c", "  end choose", "  choose", "    - a", "    - b", "    - c [if x]", "  end choose", "end dialogue");
		same(List.of("2 ~ The panel Dialogue has buttons for 2 choices, and here are 3"), got, "more choices than buttons");
		two.startedDialogues.add("gate");
		got = lint(two, "dialogue \"Asked\"", "  choose", "    - a", "    - b", "    - c", "  end choose", "end dialogue", "on mouseUp", "  start dialogue \"asked\" with 3 in panel \"Ask\"", "end mouseUp");
		same(List.of(), got, "a question in a window of its own: its buttons are not the panel Dialogue's");
		got = lint(two, "dialogue \"Asked\"", "  choose", "    - a", "    - b", "    - c", "  end choose", "end dialogue", "on mouseUp", "  start dialogue \"asked\" in panel \"Dialogue\"", "end mouseUp");
		same(List.of("2 ~ The panel Dialogue has buttons for 2 choices, and here are 3"), got, "the panel Dialogue named");
		check(lint(names(), "on mouseUp", "  start dialogue", "  advance dialogue with 2", "end mouseUp").size() == 2, "the forms of the statements");
		check(lint(names(), "on advance n", "  put n", "end advance", "on mouseUp", "  advance 3", "end mouseUp").isEmpty(), "a handler of one's own named advance");
		same(List.of(), lint(names(), "on mouseUp", "  set the dialogueAuto to 2", "  set the dialogueSkip to not the dialogueSkip", "  set the dialogueAuto to empty",
			"  set the rubyText of field \"Log\" to the dialogueLog", "  set the dialogueLog to empty", "end mouseUp"), "the properties of reading on by itself, reading past, and the log");
	}

	private static ScriptCompletion.Result at(String text) {
		int caret = text.indexOf('|');
		return ScriptCompletion.complete(text.substring(0, caret) + text.substring(caret + 1), caret, ScriptCompletionTest.SCOPE);
	}
	private static List<String> inserts(ScriptCompletion.Result r) { ArrayList<String> out = new ArrayList<>(); for (ScriptCompletion.Item i : r.items) out.add(i.insert); return out; }
	private static void completion() {
		String d = "dialogue \"gate\" who\n  : x\nend dialogue\ndialogue \"garden\"\n  : y\nend dialogue\n";
		same(List.of("gate\"", "garden\""), sorted(at(d + "on mouseUp\n  start dialogue \"ga|\nend mouseUp"), "gate\""), "start dialogue \"");
		same(List.of("gate", "garden"), sorted(at(d + "dialogue \"z\"\n  => ga|\nend dialogue"), "gate"), "=>");
		check(at(d + "dialogue \"z\"\n  Guard: pu|\nend dialogue").items.isEmpty(), "nothing in talk");
		same(List.of("if <condition>]", "once]", "voice \"<sound>\"]"), sorted(at(d + "dialogue \"z\"\n  Guard: Halt. [|\nend dialogue"), ""), "the words in [ ] of a line");
		same(List.of("once"), inserts(at(d + "dialogue \"z\"\n  Guard: Halt. [o|]\nend dialogue")), "closed already");
		same(List.of("cancel]", "enabled if <condition>]", "if <condition>]", "once]"), sorted(at(d + "dialogue \"z\"\n choose\n  - Pay [|\n end choose\nend dialogue"), ""), "of a choice");
		check(at(d + "dialogue \"z\"\n  Guard: Halt. [once] pu|\nend dialogue").items.isEmpty(), "past them");
		List<String> got = inserts(at("dialogue \"z\" price\n  ! put pri|\nend dialogue"));
		check(got.contains("price"), "a ! line: the dialogue's parameters: " + got);
		got = inserts(at("dialogue \"z\"\n  ! subt|\nend dialogue"));
		check(!got.isEmpty() && got.get(0).startsWith("subtract"), "a ! line: the commands: " + got);
	}
	private static List<String> sorted(ScriptCompletion.Result r, String first) {
		List<String> l = new ArrayList<>(inserts(r));
		l.sort((a, b) -> a.equals(first) ? -1 : b.equals(first) ? 1 : a.compareTo(b));
		return l;
	}

	private static void guard() {
		String before = "on x\n  beep\nend x\ndialogue \"a\"\n  ! beep\nend dialogue";
		same("", StackGuard.changedHandlers(before, before), "nothing changed");
		check(StackGuard.changedHandlers(before, before.replace("! beep", "! domenu \"Quit\"")).contains("dialogue \"a\""), "a changed dialogue is told");
	}

	/** To Godot: a function that waits for the player for each dialogue; its lines told by their place in the script */
	private static void godot() {
		String handlers = "on mouseUp\n  start dialogue \"a\"\n  advance dialogue\n  advance 3\n  set the dialogueAuto to 2\n  if the dialogueSkip then beep\nend mouseUp\non advance n\n  put n\nend advance\n";
		GodotScriptCompiler.Output o = GodotScriptCompiler.compile(handlers + "dialogue \"a\"\n  門番: 止まれ。\u3000\"ここ\n  choose\n    - {1 + 1} [if 1 is 2]\n      ! beep\n  end choose\nend dialogue\non idle\n  beep\nend idle\n",
			"Node", "a.hts", java.util.Set.of());
		same(0, o.problems.size(), "all of it goes: " + o.problems.stream().map(p -> p.kind + " " + p.line).toList());
		for (String want : new String[] {"const _HZ_DIALOGUES := {\"a\": &\"dialogue_a\"}", "func dialogue_a(m: HZDialogue.Talk) -> Variant:  # hts:11", "await m.ask(\"門番\", \"\", \"止まれ。\u3000\\\"ここ\")  # hts:12",
				"HZ.dialogue.start(m, \"a\"", "await HZ.dialogue.advance(m)", "= await m.choose()", "hts:15", "hts:19"})
			check(o.gdscript.contains(want), want + " in:\n" + o.gdscript);
		// a line the game cannot read stops there, as in HyperZebra; the other dialogues go
		GodotScriptCompiler.Output bad = GodotScriptCompiler.compile("dialogue \"b\"\n  what is this\nend dialogue\ndialogue \"c\"\n  : fine\nend dialogue\n", "Node", "a.hts", java.util.Set.of());
		same(List.of("unsupported 2"), bad.problems.stream().map(p -> p.kind + " " + p.line).toList(), "the line that cannot be read");
		check(bad.gdscript.contains("HZ.unsupported(") && bad.gdscript.contains("await m.say(\"\", \"\", \"fine\")"), "b stops, c goes:\n" + bad.gdscript);
		// a global outside the handlers is declared in all of them and in the dialogues, wherever it stands
		GodotScriptCompiler.Output g = GodotScriptCompiler.compile("dialogue \"b\"\n  ! put line 1 of gPath into x\n  : {gPath}\nend dialogue\non x\n  global gIn\n  put line 1 of gPath into y\nend x\nglobal gPath\n", "Node", "a.hts", java.util.Set.of());
		same(3, g.gdscript.split("HZ\\.global\\(&\"gpath\"\\)", -1).length - 1, "the global in the dialogue and in the handler:\n" + g.gdscript);
		same(1, GodotScriptCompiler.tokens("\u3000a\u3000").size(), "a full-width space is a space");
	}

	/** hz run, hz test: a script goes through a dialogue line by line, no time passes; a played run takes the time */
	private static void commandLine() throws Exception {
		CliSession s = new CliSession(false);
		s.setUp("en", false);
		ArrayList<String> put = new ArrayList<>();
		s.ui.reset();
		s.open(s.blankStack(true), false);
		s.ui.output = put::add;
		CliSession.Outcome o = s.runScript(m -> HzCli.scriptValue("create dialogue window", m));
		check(o.ok(), "create dialogue window");
		String lines = "dialogue \"d\"\n  : one two three four five six seven eight\n  ! wait 1 second\n  A: next\n  choose\n    - Go\n      : gone\n    - Stay\n  end choose\n  : last\nend dialogue\n";
		HZ.stack().curCard.setScript(lines + "on look\n  put the shownChars of card field \"Text\" & \" \" & card field \"Text\"\nend look\n"
			+ "on through\n  advance dialogue\n  look\n  advance dialogue with choice 1\n  look\n  advance dialogue\n  look\n  advance dialogue\n  put \"end\" & the currentDialogue\nend through");
		o = s.runScript(m -> HzCli.scriptValue("start dialogue \"d\"", m));
		check(o.ok(), "start dialogue");
		o = s.runScript(m -> HzCli.scriptValue("through", m));
		check(o.ok(), "a handler goes through it: " + (o.error == null ? "" : o.error.message));
		same(List.of("-1 next", "-1 gone", "-1 last", "end"), put, "line by line");
		put.clear();
		o = s.runScript(m -> HzCli.scriptValue("start dialogue \"d\"", m));
		o = s.runScript(m -> HzCli.scriptValue("stop dialogue", m));
		HZ.stack().curCard.setScript(lines + "on go\n  set the revealSpeed of card field \"Text\" to 10\n  start dialogue \"d\"\nend go\non look\n  put the revealing of card field \"Text\" & \" \" & the currentDialogue\nend look");
		s.runScript(m -> HzCli.scriptValue("go", m));
		s.runScript(m -> HzCli.scriptValue("stop dialogue", m));
		o = s.runScript(m -> HzCli.scriptValue("send \"go\" to this card in 0.1 seconds", m));
		check(o.ok(), "send … in");
		o = s.play(1_000_000_000L, new long[1]);
		check(o.ok(), "played: " + (o.error == null ? "" : o.error.message));
		s.runScript(m -> HzCli.scriptValue("look", m));
		s.play(5_000_000_000L, new long[1]);
		s.runScript(m -> HzCli.scriptValue("look", m));
		same(List.of("true d", "false d"), put, "a played run: letter by letter");
	}
}
