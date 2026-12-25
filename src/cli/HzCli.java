import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * HyperZebra's command line: stacks run without a window, for scripts and continuous integration.
 *
 *   hz run <stack> [--handler <name> | --function <name> | --eval <expr> | --script <text> | --file <file>] …
 *   hz test [<file or folder>…] [--stack <stack>] [--junit <report.xml>] …
 *   hz mcp [<stack>]   (an MCP server for AI assistants: HzMcp)
 *   hz unpack | pack | cat | check   (the text form of a stack for git: HzStackText)
 *   hz migrate                       (stacks of an earlier format brought to the current one: HzMigrate)
 *   hz godot check | export | import | compile   (stacks as Godot projects and back: HzGodot)
 *   hz convert <HyperCard stack> [<out.hzb>]   (a HyperCard stack made into an .hzb stack: HzConvert)
 *   hz dialogue <stack>   (what the dialogues say, as a table: HzDialogue)
 *   hz movie <stack> --out <file.mp4> --timeline <name> …   (an MP4 with the scripts running: ScriptedMovie)
 *   hz help | hz version
 *
 * It runs HyperZebra's headless core (the browser player's: HyperTalk, the stack model, no windows), never writes to the
 * stack given (it opens a copy), and ends with an exit code a build can check: 0 all went well, 1 a script error or a
 * test that failed, 2 a mistake in the command line, 3 a stack that could not be opened, 124 a script that did not stop.
 * The texts are in English, whatever the system's language, so that logs read the same everywhere.
 */
public final class HzCli {
	private HzCli() {}

	static final int OK = 0, FAILED = 1, USAGE = 2, NO_STACK = 3, TIMED_OUT = 124;

	/** Whether HyperZebra's own main was started for the command line (java -jar HyperZebra.jar test …) */
	static boolean isCommand(String[] args) {
		if (args.length == 0) return false;
		switch (args[0]) {
			case "run": case "test": case "mcp": case "unpack": case "pack": case "cat": case "check": case "ext": case "import": case "export": case "movie": case "migrate":
			case "godot": case "convert": case "signal": case "dialogue": case "help": case "version": case "--help": case "--version": return true;
			default: return false;
		}
	}

	public static void main(String[] args) {
		System.setProperty("java.awt.headless", "true");
		// English, whatever the system's language (-Dhz.language= chooses another): the app's catalogs reach the command line
		// through the code it shares with the app (the asset imports' reports: "{0} tile layers on {1}"), and without this
		// they came out in the system's language among the English lines (2026-12-08)
		if (System.getProperty("hz.language") == null) System.setProperty("hz.language", "en");
		// the scripts run on this thread (the core's message loop): with a deep stack, as the desktop's script thread has, so
		// that recursive handlers reach HyperTalk's own recursion limit and not the JVM's
		int[] code = {FAILED};
		Thread t = new Thread(null, () -> {
			try { code[0] = run(args); }
			catch (Throwable e) {
				System.err.println("hz: internal error: " + e);
				e.printStackTrace();
				code[0] = FAILED;
			}
		}, "hz", 1L << 29);
		t.start();
		try { t.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
		System.out.flush();
		System.err.flush();
		// (the core's classes may have started threads of their own: end here, with the code)
		Runtime.getRuntime().halt(code[0]);
	}

	static int run(String[] args) throws Exception {
		if (args.length == 0) { printHelp(new java.io.PrintStream(System.out, true, StandardCharsets.UTF_8)); return USAGE; }
		String command = args[0];
		String[] rest = java.util.Arrays.copyOfRange(args, 1, args.length);
		switch (command) {
			case "help": case "--help": case "-h": printHelp(new java.io.PrintStream(System.out, true, StandardCharsets.UTF_8)); return OK;
			case "version": case "--version": System.out.println("HyperZebra " + HZ.longVersion); return OK;
			case "run": return runCommand(rest);
			case "test": return HzTest.main(rest);
			case "mcp": return HzMcp.main(rest);
			case "unpack": case "pack": case "cat": case "check": return HzStackText.main(command, rest);
			case "ext": return HzExt.main(rest);
			case "import": return HzImport.main(rest);
			case "export": return HzExport.main(rest);
			case "movie": return ScriptedMovie.main(rest);
			case "migrate": return HzMigrate.main(rest);
			case "godot": return HzGodot.main(rest);
			case "convert": return HzConvert.main(rest);
			case "signal": return HzSignal.main(rest);
			case "dialogue": return HzDialogue.main(rest);
			default:
				System.err.println("hz: unknown command \"" + command + "\" (hz help lists them)");
				return USAGE;
		}
	}

	static void printHelp(java.io.PrintStream o) {
		o.println("HyperZebra " + HZ.longVersion + " command line: stacks without a window");
		o.println();
		o.println("hz run <stack> [actions] [options]");
		o.println("  Opens the stack (a copy: the file is never changed), runs its opening messages, then each action in order.");
		o.println("  --handler <name>    send this message to the card (a command handler); prints the result if it sets one");
		o.println("  --function <name>   call this function handler and print its value");
		o.println("  --arg <value>       a parameter of the --handler or --function before it (repeat for more)");
		o.println("  --eval <expr>       print the value of an expression");
		o.println("  --script, -e <text> run HyperZebraTalk statements (lines separated by newlines)");
		o.println("  --file <file>       run the statements of a file (.hts)");
		o.println("  --to <object>       where --handler/--function go: 'card \"Main\"', 'bg btn \"Next\"', 'this stack'");
		o.println("  --card <card>       go to this card first ('\"Main\"', 'id 3001', '2')");
		o.println("  --answer <button>   the button clicked in the next answer dialog (repeat; default: its default button)");
		o.println("  --ask <text>        the text typed into the next ask dialog, then OK (repeat)");
		o.println("  --no-startup        do not send startUp/openStack/openBackground/openCard");
		o.println("  --timeout <s>       stop a script that runs longer (default 60, 0: none); exit 124 if it does not stop");
		o.println("  --real-time         wait takes real time (default: a wait ends at once, the ticks moved on)");
		o.println("  --json              print one JSON object with the results, output, dialogs and error");
		o.println("  --lang <tag>        the language of error messages (default en)");
		o.println("  --verbose           show HyperZebra's own log on stderr");
		o.println("  --warnings          print on stderr what the scripts did that is most likely a mistake: a global without");
		o.println("                      global, a misspelt variable, a chunk past the end, go to a card that is not there…");
		o.println("  What the scripts put into the message box is printed, one line per put. No idle messages are sent.");
		o.println();
		o.println("hz test [<file or folder>…] [options]");
		o.println("  Runs the test handlers (on test…) of *.test.hts files; every test gets a fresh copy of its stack.");
		o.println("  --stack <stack>     the stack for files that name none (-- @stack <path> in the file names one)");
		o.println("  --filter <text>     only tests whose file or handler name contains the text (repeat: any of them)");
		o.println("  --junit <file>      also write a JUnit XML report (most CI systems read it)");
		o.println("  --tap               print TAP instead of the plain report");
		o.println("  --fail-fast         stop at the first failure");
		o.println("  --timeout <s>       the time limit of each test (default 30)");
		o.println("  --list              list the tests without running them");
		o.println("  --real-time, --lang, --verbose, --warnings as for hz run");
		o.println("  Assertions: assert, assertFalse, assertEqual, assertNotEqual, assertContains, assertNotContains,");
		o.println("  assertMatches, assertError, fail, skip; respondWith answers the next dialog; dialogLog() and");
		o.println("  messageLog() return what was shown. setUp and tearDown run around every test.");
		o.println();
		o.println("hz import <package> --into <stack> [options]");
		o.println("  Takes a package of assets (.unitypackage, Godot or Unity project, asset pack ZIP or folder) into the stack");
		o.println("  itself: models into the card's 3D space, pictures and sounds as resources, Godot scenes as 3D nodes, each in");
		o.println("  the stack's asset ledger with its licence. Assets whose licence keeps them out of an open stack are left.");
		o.println("  --card <number>     the card to take them into (default the first)");
		o.println("  --background        into the card's background instead");
		o.println("  --license <name>    the licence of the files whose documents name none (CC0-1.0, CC-BY-4.0, Own work…)");
		o.println("  --origin <text>     where the package came from (kept in the ledger)");
		o.println("  --list              only list the package's files with their licences");
		o.println();
		o.println("hz convert <HyperCard stack> [<out.hzb>] [options]");
		o.println("  Makes a HyperCard stack (with its resource fork beside it, or a MacBinary file) into an .hzb stack, as the");
		o.println("  desktop does when it opens one; without out it goes beside the original (\"<name>.hzb\", \"<name> 2.hzb\"…).");
		o.println("  --encoding <name>   the stack's text encoding (japanese, roman, korean…); default: guessed from its text");
		o.println("  --password <text>   the password of a stack with Private Access");
		o.println("  --json              the result as JSON");
		o.println();
		o.println("hz export web|apple|hypercard <stack> <out> [options]");
		o.println("  The stack as the File menu's exports write it; the stack is only read, and nothing at out is written over.");
		o.println("  web <folder>        a folder that plays it in a web browser once it is on a web server (an app for phones too)");
		o.println("    --no-menubar  --no-menu-button  --no-pwa  --no-later (everything downloaded before it starts)");
		o.println("  apple <folder>      an Xcode project of the app for visionOS, iPhone and iPad, built and signed in Xcode");
		o.println("    --name <app name>  --bundle-id <net.example.stack>  --menubar  --no-hand-pad");
		o.println("  hypercard <file>    a HyperCard 2.x stack (with its resource fork)");
		o.println("    --encoding <name>  the text encoding (japanese, roman…); default: Roman when the text fits it, else Japanese");
		o.println("  --compile           web and apple: the scripts compiled ahead of time into the player (slower to export)");
		o.println("  --around <folder> --self <file>   where its other stacks and the files its scripts name are (default: beside it)");
		o.println("  --json              the result as JSON (the last line)");
		o.println();
		o.println("hz dialogue <stack> [options]");
		o.println("  What the stack's dialogues say (dialogue \"name\" … end dialogue in its scripts), as a table with tabs between the");
		o.println("  columns: object, dialogue, number, kind (talk, choice), name, face, text, voice, when ([if …] [once]…), line.");
		o.println("  For the recording of voices, for proof-reading; a spreadsheet opens it. The stack is only read.");
		o.println("  --ruby              the texts with their readings (｜kanji《kana》)");
		o.println("  --lang <tag>        one more column: the text in that language, from the stack's Languages (empty: it has none)");
		o.println("  --flow              where each dialogue goes on instead: its choices, => and start dialogue, and what starts it");
		o.println("  --json              the same as JSON");
		o.println();
		o.println("hz movie <stack> --out <file.mp4> --timeline <name> [options]");
		o.println("  Films a timeline or a card animation to MP4 with the stack's scripts running (idle, stepFrame, physics, play,");
		o.println("  markers) on a clock of its own: every frame is drawn at its time, however long it takes. Needs FFmpeg.");
		o.println("  --scope stack|card|animation   a stack timeline (default), a card timeline, or a card animation");
		o.println("  --card <id>         the (starting) card");
		o.println("  --size <W>x<H>      even, up to 4K (default: the card's size)");
		o.println("  --format mp4|gif|vr360|vr180   an animated GIF (--plays n: 0 loops for ever; --transparent) or VR video");
		o.println("  --fps <n>  --from <ms>  --to <ms>  --background <rrggbb>  --no-sound  --replace  --lang <tag>");
		o.println("  --loudness          the sound brought to -14 LUFS, no true peak over -1 dBTP (the values measured are printed)");
		o.println("  --audio-bitrate <k> the AAC sound's kbps: 128, 192 (default), 256 or 320");
		o.println();
		o.println("hz signal [options]");
		o.println("  The signaling server of calls and network play (rtcJoin; RTC-ja.md): those of a room find each other through it.");
		o.println("  --port <n>          the port (default 8747)   --bind <address>   only there (default: every address)");
		o.println("  --web <folder>      also serve a stack exported for the web: the page finds its server by itself");
		o.println("  --tls               https and wss with a certificate made here; --keystore <file.p12> with your own (its password in");
		o.println("                      HZ_KEYSTORE_PASSWORD): a page from https:// can only use a wss:// server");
		o.println("  --room <name>       only this room            --max <n>          how many fit in a room (default 16)");
		o.println("  --turn <turn:host:port> --turn-user <name>    a TURN relay to tell the players (password in HZ_TURN_PASSWORD)");
		o.println("  --stun <stun:host:port>                       a further STUN server (this one answers STUN itself)");
		o.println();
		o.println("hz mcp [<stack>] [options]");
		o.println("  An MCP server (Model Context Protocol, JSON-RPC on stdin/stdout) for AI assistants such as Claude: it reads a");
		o.println("  stack's structure and scripts, changes scripts, runs handlers and draws cards, on a working copy; save_stack");
		o.println("  writes the changed scripts back. MCP-ja.md tells how to add it to Claude.");
		o.println("  --timeout <s>       the time limit of each run (default 30)");
		o.println("  --real-time, --lang as for hz run; --quiet keeps HyperZebra's own log off stderr");
		o.println("  --attach            work on the stack open in the HyperZebra app (as attach_app; LIVE-LINK-SPEC-ja.md): the");
		o.println("                      user turns on Script Editor > File > Allow AI Assistant Connections there");
		o.println();
		o.println("The text form of a stack for git (GIT-TEXT-FORMAT-SPEC-ja.md): scripts as .hts files, field texts as .txt, one");
		o.println("folder per card and background, one file per button, field and shape; it merges line by line.");
		o.println("hz unpack <stack> [<folder>]");
		o.println("  A stack file (.hzb) into the text form in <folder>; an old .hzb folder (with _stack.xml) in place when no");
		o.println("  folder is given. A folder in the text form already (a git checkout) is made the same as the stack (git's");
		o.println("  own files at its top stay). Writes .gitattributes when there is none.");
		o.println("hz pack <folder> <file.hzb>");
		o.println("  A stack in the text form (or an old .hzb folder) into a stack file that HyperZebra opens.");
		o.println("hz cat <stack>");
		o.println("  The stack's text form as one text, with the other files' sizes and checksums. As git's textconv,");
		o.println("  git diff shows the changes inside .hzb files: .gitattributes \"*.hzb diff=hzb\" and");
		o.println("  git config diff.hzb.textconv \"hz cat\".");
		o.println("hz check [--fix] [--json] <stack>");
		o.println("  After a merge: conflicts left in files, ids used twice, cards of a missing background, files no");
		o.println("  include names; then whether HyperZebra opens the stack. Exit 1 when there are problems.");
		o.println("  --fix: a button, field or shape both sides added with one id (git's \"both added\" conflict) is kept");
		o.println("  twice, the one merged in with a new id; scripts naming the old id are listed. Other conflicts stay.");
		o.println("  (hz unpack turns on spread-out ids for the stack's new parts and cards, so this seldom happens.)");
		o.println("  --json: one JSON object instead (ok, format, cards, backgrounds, problems, warnings, fixed).");
		o.println();
		o.println("hz migrate [--dry-run] [--json] <stack or folder>…");
		o.println("  Stacks of an earlier format (such as the panels of before October 2026) brought to the current one in");
		o.println("  place, also the stacks in the folders given. Each file is first copied as it was to HyperZebra's Stack");
		o.println("  Backups folder. Stacks of this format are left as they are; stacks of a newer HyperZebra are never written.");
		o.println("  --dry-run: only list what would be converted. --json: one JSON object for all the stacks.");
		o.println();
		o.println("Stacks as Godot 4 projects and back (GODOT-INTEROP-SPEC-ja.md):");
		HzGodot.help(o);
		o.println();
		o.println("hz ext <subcommand> …");
		o.println("  Third-party extensions: install, sign, publish in a registry, declare and lock in a stack (hz ext help).");
		o.println();
		o.println("Exit codes: 0 ok, 1 script error or failed test, 2 bad command line, 3 stack not opened, 124 did not stop");
	}

	// ---- hz run ----

	/** One thing hz run does after the stack opened */
	static final class Action {
		final String kind, text; final List<String> args = new ArrayList<>();
		Action(String kind, String text) { this.kind = kind; this.text = text; }
	}

	static int runCommand(String[] a) throws Exception {
		String stackPath = null, to = null, card = null, lang = "en";
		boolean json = false, verbose = false, startUp = true, realTime = false, warnings = false;
		long timeout = 60_000;
		List<Action> actions = new ArrayList<>();
		List<String[]> replies = new ArrayList<>();
		for (int i = 0; i < a.length; i++) {
			String o = a[i];
			try {
				switch (o) {
					case "--handler": actions.add(new Action("handler", a[++i])); break;
					case "--function": actions.add(new Action("function", a[++i])); break;
					case "--arg": {
						String v = a[++i];
						Action last = actions.isEmpty() ? null : actions.get(actions.size() - 1);
						if (last == null || !(last.kind.equals("handler") || last.kind.equals("function"))) return usage("--arg comes after --handler or --function");
						last.args.add(v); break;
					}
					case "--eval": actions.add(new Action("eval", a[++i])); break;
					case "--script": case "-e": actions.add(new Action("script", a[++i])); break;
					case "--file": {
						File f = new File(a[++i]);
						if (!f.isFile()) return usage("no such file: " + f);
						actions.add(new Action("script", new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8))); break;
					}
					case "--to": to = a[++i]; break;
					case "--card": card = a[++i]; break;
					case "--answer": replies.add(new String[] {a[++i], null}); break;
					case "--ask": replies.add(new String[] {null, a[++i]}); break;
					case "--no-startup": startUp = false; break;
					case "--timeout": timeout = Math.round(Double.parseDouble(a[++i]) * 1000); break;
					case "--real-time": realTime = true; break;
					case "--json": json = true; break;
					case "--lang": lang = a[++i]; break;
					case "--verbose": case "-v": verbose = true; break;
					case "--warnings": warnings = true; break;
					default:
						if (o.startsWith("-")) return usage("unknown option " + o);
						if (stackPath != null) return usage("one stack only (" + stackPath + ", " + o + ")");
						stackPath = o;
				}
			} catch (ArrayIndexOutOfBoundsException e) {
				return usage(o + " needs a value");
			} catch (NumberFormatException e) {
				return usage(o + " needs a number");
			}
		}
		if (stackPath == null) return usage("hz run needs a stack");

		CliSession s = new CliSession(verbose);
		s.setUp(lang, realTime);
		s.timeoutMillis = timeout;
		List<String> output = new ArrayList<>();
		final boolean printLines = !json;
		s.ui.output = line -> { output.add(line); if (printLines) s.out.println(line); };
		for (String[] r : replies) s.ui.replies.add(r);
		TalkWarnings.enabled = false; //the desktop's setting (PCARD) is not the command line's
		List<TalkWarnings.Warning> warned = warnings ? watchWarnings(s, !json) : null;

		JsonOut report = new JsonOut();
		report.field("stack", stackPath);
		try { s.open(s.copyOf(new File(stackPath), false), startUp); }
		catch (java.io.IOException e) {
			if (json) { report.field("ok", false); report.field("error", JsonOut.object("message", e.getMessage())); s.out.println(report); }
			else s.err.println("hz: " + e.getMessage());
			return NO_STACK;
		}
		List<String> results = new ArrayList<>();
		CliSession.Outcome failed = s.runQueued();
		if (failed.ok()) failed = null;
		if (failed == null && card != null) {
			String goCard = "go to card " + cardReference(card);
			CliSession.Outcome o = s.runScript(m -> scriptValue(goCard, m));
			if (!o.ok()) failed = o;
			else if (HZ.stack() == null || HZ.stack().curCard == null) { failed = o; failed.error = new CliSession.ScriptError(); failed.error.message = "No such card: " + card; }
		}
		for (Action act : failed == null ? actions : List.<Action>of()) {
			final String target = to;
			CliSession.Outcome o = s.runScript(m -> perform(act, target, m));
			if (!o.ok()) { failed = o; break; }
			if (!o.value.isEmpty() || act.kind.equals("eval") || act.kind.equals("function")) {
				results.add(o.value);
				if (!json) s.out.println(o.value);
			}
		}
		if (json) {
			report.field("ok", failed == null);
			report.field("results", results);
			report.field("output", output);
			report.field("dialogs", s.ui.dialogs);
			OStack now = HZ.stack();
			if (now != null && now.curCard != null) report.field("card", CliSession.describe(now.curCard));
			if (warned != null) report.field("warnings", warningsJson(warned));
			if (failed != null) report.field("error", errorJson(failed.error, null));
			s.out.println(report);
		} else if (failed != null) {
			s.err.println("hz: " + describeError(failed.error, null));
		}
		if (failed != null) return failed.timedOut ? TIMED_OUT : FAILED;
		return OK;
	}

	/** --warnings: the scripts' warnings (TalkWarnings) are looked for; each one printed on stderr the first time its line gives
	 *  it, when print; the list (counted) for the JSON report */
	static List<TalkWarnings.Warning> watchWarnings(CliSession s, boolean print) {
		List<TalkWarnings.Warning> list = java.util.Collections.synchronizedList(new ArrayList<>());
		TalkWarnings.enabled = true;
		TalkWarnings.listener = (w, first) -> {
			if (collect(list, w) && print) s.err.println("warning: " + warningPlace(w) + ": " + w.english());
		};
		return list;
	}

	/** Lists w unless the list has it, true then: a warning of a line kept in a script is the same one again (TalkWarnings
	 *  counts it); one from no handler's line (a statement given to hz) is made anew each time, counted here on the one listed */
	static boolean collect(List<TalkWarnings.Warning> list, TalkWarnings.Warning w) {
		synchronized (list) {
			for (TalkWarnings.Warning o : list) {
				if (o == w) return false;
				if (w.object == null && o.object == null && o.same(w)) { o.count++; return false; }
			}
			list.add(w);
			return true;
		}
	}

	static String warningPlace(TalkWarnings.Warning w) {
		return w.object == null ? CliSession.describe(null) : CliSession.place(w.object, w.line);
	}

	static List<JsonOut> warningsJson(List<TalkWarnings.Warning> warned) {
		List<JsonOut> out = new ArrayList<>();
		synchronized (warned) {
			for (TalkWarnings.Warning w : warned) {
				JsonOut j = JsonOut.object("message", w.english());
				j.field("kind", w.kind);
				j.field("at", warningPlace(w));
				if (w.line >= 0) j.field("line", w.line + 1);
				j.field("count", w.count);
				out.add(j);
			}
		}
		return out;
	}

	static int usage(String message) {
		System.err.println("hz: " + message + " (hz help shows the options)");
		return USAGE;
	}

	/** "Main" → card "Main"; id 3001 / 2 / "x" as they are */
	static String cardReference(String card) {
		String c = card.trim();
		if (c.startsWith("\"") || c.matches("(?i)id\\s+\\d+") || c.matches("\\d+") || c.matches("(?i)(first|last|next|prev|previous)")) return c;
		return TTalk.quoteLiteral(c);
	}

	/** One action, on the script thread: its value */
	static String perform(Action act, String to, MemoryData memData) throws xTalkException {
		switch (act.kind) {
			case "eval": {
				String v = TTalk.messageBoxValue(act.text, System.currentTimeMillis());
				return v == null ? "" : v;
			}
			case "script": return scriptValue(act.text, memData);
			default: {
				OObject receiver = to == null ? HZ.stack().curCard : TTalk.getObject(to, memData, HZ.stack().curCard);
				if (receiver == null) throw new xTalkException("No such object: {0}", to);
				String[] params = act.args.toArray(new String[0]);
				TTalk.messageReachedSystem = false;
				Result r = act.kind.equals("function")
					? TTalk.talk.callFunction(act.text, params, receiver, receiver, memData)
					: TTalk.talk.ReceiveMessage(act.text, params, receiver, receiver, memData);
				if (!act.kind.equals("function") && TTalk.messageReachedSystem && !hasHandler(receiver, act.text))
					throw new xTalkException("No handler took the message {0}", act.text);
				return r == null || r.theResult == null ? "" : r.theResult;
			}
		}
	}

	/** Whether a handler on the object's path is named so (a message nothing took is an error for hz run --handler) */
	static boolean hasHandler(OObject o, String name) {
		List<OObject> path = new ArrayList<>();
		for (OObject p = o; p != null; p = p.parent) path.add(p);
		OStack st = HZ.stack();
		if (st != null) { path.add(st); if (st.usingStacks != null) path.addAll(st.usingStacks); }
		for (OObject p : path) if (p != null && p.scriptList != null && TTalk.handlerEntry(p, name, false) != null) return true;
		return false;
	}

	/** Statements run as the message box runs them (on the current card): the value of the last line when it was one */
	static String scriptValue(String script, MemoryData memData) throws xTalkException {
		Result r = TTalk.doScriptforMenuResult(script.replace("\r\n", "\n"));
		if (r == null) return "";
		if (r.evaluated && r.theResult != null) return r.theResult;
		return "";
	}

	// ---- errors as the reader sees them ----

	/** "Can't understand foo (card "Main", line 3: foo 1)" and the handlers that led there; testFile: how to name the
	 *  test file's own lines (null: none) */
	static String describeError(CliSession.ScriptError e, java.util.function.BiFunction<OObject, Integer, String> testFile) {
		if (e == null) return "unknown error";
		StringBuilder b = new StringBuilder(e.message);
		List<Object[]> frames = e.frames;
		int last = frames.size() - 1;
		// the statement's own handler: "at checkSupplier (stack "Inventory", line 41): put …"
		boolean own = last >= 0 && frames.get(last)[1] == e.object;
		if (e.object != null || e.line >= 0) {
			b.append("\n    at ");
			if (own) b.append(handlerName(frames.get(last))).append(" (").append(place(e.object, e.line, testFile)).append(")");
			else b.append(place(e.object, e.line, testFile));
			if (!e.statement.isEmpty()) b.append(": ").append(e.statement);
		}
		for (int i = own ? last - 1 : last; i >= 0; i--) {
			Object[] f = frames.get(i);
			b.append("\n    in ").append(handlerName(f)).append(" (").append(place((OObject) f[1], (Integer) f[3], testFile)).append(")");
		}
		return b.toString();
	}

	/** A frame's handler as its script spells it (the interpreter keeps message names in lower case) */
	static String handlerName(Object[] frame) {
		String message = String.valueOf(frame[2]);
		OObject code = (OObject) frame[1];
		if (code == null || code.scriptList == null) return message;
		for (String line : code.scriptList) {
			String[] w = line.trim().split("\\s+");
			if (w.length >= 2 && (w[0].equalsIgnoreCase("on") || w[0].equalsIgnoreCase("function")) && w[1].equalsIgnoreCase(message)) return w[1];
		}
		return message;
	}

	static String place(OObject o, int line, java.util.function.BiFunction<OObject, Integer, String> testFile) {
		String own = testFile == null ? null : testFile.apply(o, line);
		return own != null ? own : CliSession.place(o, line);
	}

	static JsonOut errorJson(CliSession.ScriptError e, java.util.function.BiFunction<OObject, Integer, String> testFile) {
		JsonOut j = new JsonOut();
		j.field("message", e == null ? "" : e.message);
		if (e != null) {
			if (e.object != null || e.line >= 0) j.field("at", place(e.object, e.line, testFile));
			if (e.line >= 0) j.field("line", e.line + 1);
			if (!e.statement.isEmpty()) j.field("statement", e.statement);
			if (e.timedOut) j.field("timedOut", true);
		}
		return j;
	}

	/** A small JSON writer (no library: the program has none) */
	static final class JsonOut {
		private final StringBuilder b = new StringBuilder("{");
		static JsonOut object(String k, Object v) { JsonOut j = new JsonOut(); j.field(k, v); return j; }
		JsonOut field(String key, Object value) {
			if (b.length() > 1) b.append(',');
			quote(b, key); b.append(':'); value(b, value);
			return this;
		}
		static void value(StringBuilder b, Object v) {
			if (v == null) b.append("null");
			else if (v instanceof Boolean || v instanceof Integer || v instanceof Long) b.append(v);
			else if (v instanceof Double) b.append(v);
			else if (v instanceof JsonOut) b.append(v);
			else if (v instanceof List) {
				b.append('[');
				boolean first = true;
				for (Object e : (List<?>) v) { if (!first) b.append(','); first = false; value(b, e); }
				b.append(']');
			} else quote(b, v.toString());
		}
		static void quote(StringBuilder b, String s) {
			b.append('"');
			for (int i = 0; i < s.length(); i++) {
				char c = s.charAt(i);
				switch (c) {
					case '"': b.append("\\\""); break;
					case '\\': b.append("\\\\"); break;
					case '\n': b.append("\\n"); break;
					case '\r': b.append("\\r"); break;
					case '\t': b.append("\\t"); break;
					default:
						if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
				}
			}
			b.append('"');
		}
		@Override public String toString() { return b + "}"; }
	}
}
