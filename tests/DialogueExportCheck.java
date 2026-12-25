import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The dialogue checks of the exports (DIALOGUE-SPEC-ja.md §9, §11), HyperZebra's side: one stack and the same steps
 * (tests/data/dialogue/) played here in the player's loop (PlayerSim), in Godot (tests/data/godot/dialogue.gd, on the
 * exported project) and in OpenXTalk: the lines shown, the choices, the messages and the variables have to be the same.
 * <pre>
 * DialogueExportCheck make &lt;stack folder.hzb&gt; [&lt;steps.txt&gt;]        with the steps: each do and show a handler (OpenXTalk)
 * DialogueExportCheck play &lt;stack folder.hzb&gt; &lt;steps.txt&gt;      "&lt;line&gt; SHOW | case: expression | value" for each look and show
 * DialogueExportCheck compare &lt;play output&gt; &lt;Godot's output&gt;   what differs; exit 1 when anything does
 * DialogueExportCheck prints                                        marks of texts, for the runtime's HZDialogue.print_of
 * DialogueExportCheck oxtsteps &lt;steps.txt&gt;                        the steps OpenXTalk can take (the others empty lines)
 * DialogueExportCheck driver &lt;steps.txt&gt; &lt;stack&gt; &lt;log&gt;            those steps as a script of OpenXTalk's (-ui mode)
 * </pre>
 * tools/godot/dialogue.sh and tools/oxt-export/dialogue-check.sh run them; GodotInteropTest too.
 */
public class DialogueExportCheck {
	static PlayerSim sim;

	public static void main(String[] a) throws Exception {
		PCARD.language = "en"; // (the errors are compared in English)
		switch (a[0]) {
			case "make": make(Path.of(a[1]), a.length > 2 ? Files.readAllLines(Path.of(a[2])) : List.of()); break;
			case "oxtsteps": oxtSteps(Files.readAllLines(Path.of(a[1]))).forEach(System.out::println); break;
			case "driver": System.out.println(driver(Files.readAllLines(Path.of(a[1])), a[2], a[3])); break;
			case "play": for (String l : play(Path.of(a[1]), Path.of(a[2]))) System.out.println(l); break;
			case "compare": {
				List<String> hz = Files.readAllLines(Path.of(a[1])), bad = TweenExportCheck.compare(hz, Files.readAllLines(Path.of(a[2])));
				bad.forEach(System.out::println);
				System.out.println(bad.isEmpty() ? "DIALOGUES SAME (" + hz.stream().filter(l -> l.contains(" SHOW ")).count() + " values)" : "DIALOGUES DIFFER (" + bad.size() + ")");
				System.exit(bad.isEmpty() ? 0 : 1);
			}
			case "prints": for (String s : PRINTS) System.out.println(DialogueScript.print(s)); break;
			default: throw new IllegalArgumentException(a[0]);
		}
		System.exit(0);
	}
	/** (tests/data/godot/dialogue.gd has the same ones) */
	private static final String[] PRINTS = {"", "Guard:Halt!", "門番:止まれ。{1}か。\n何かが来る。", "😀"};

	// ------------------------------------------------------------------------------------------------ the stack

	private static void msg(String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase(Locale.ROOT).contains("error")) throw new AssertionError(line + " → " + sim.posts.get(i));
	}
	private static String script(String name) throws Exception {
		return Files.readString(Path.of(System.getProperty("hz.root", "."), "tests/data/dialogue", name), StandardCharsets.UTF_8).stripTrailing();
	}

	/** Talk with the window, a field and a button of its own; Next of the same background with a window too; Bare without one */
	static void make(Path folder, List<String> steps) throws Exception {
		Path blank = Files.createTempDirectory("hz-dialogue-blank").resolve("Blank.hzb");
		if (!PlayerSaving.newStack(blank.toFile(), 512, 342, null)) throw new AssertionError("no new stack");
		NavigationTest.copyDir(HzMigrate.unzipped(blank.toFile()).toPath(), folder);
		Files.createDirectories(folder.resolve("Languages"));
		Files.writeString(folder.resolve("Languages/en.po"), "msgid \"\"\nmsgstr \"Content-Type: text/plain; charset=UTF-8\\n\"\n\n"
			+ "msgid \"店主\"\nmsgstr \"Keeper\"\n\nmsgid \"{1}枚だ。\"\nmsgstr \"{1} coins.\"\n\nmsgid \"買う\"\nmsgstr \"Buy\"\n", StandardCharsets.UTF_8);
		sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		msg("set the name of this card to \"Talk\"");
		msg("create dialogue window");
		msg("hide card panel \"Dialogue\"");
		msg("create card field \"F\"");
		msg("set the rect of card field \"F\" to 20,20,200,60");
		msg("create card button \"Own\"");
		msg("set the rect of card button \"Own\" to 220,20,300,44");
		stack.curCard.setScript(script("talk.ht"));
		for (OButton b : stack.curCard.btnList) if (b.name.equals("Own"))
			b.setScript("on mouseUp\n  global gSeen\n  put \"o\" after gSeen\nend mouseUp\n\non talkToMe\n  start dialogue \"mine\"\nend talkToMe\n\n"
				+ "dialogue \"mine\"\n  Own: {the short name of me}\n  ! get greet()\n  : {it}\nend dialogue");
		msg("doMenu \"New Card\"");
		msg("set the name of this card to \"Next\"");
		msg("create dialogue window");
		msg("hide card panel \"Dialogue\"");
		msg("doMenu \"New Card\"");
		msg("set the name of this card to \"Bare\"");
		stack.setScript(script("stack.ht") + handlers(steps));
		msg("go card \"Talk\"");
		msg("choose browse tool");
		msg("set the stepRate of this card to 60");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		if (!stack.saveXML.saveStackNow()) throw new AssertionError("not saved");
		System.out.println("made " + folder);
	}

	// ------------------------------------------------------------------------------------------------ the steps

	private static String name;
	private static boolean ran;
	private static void turn() { TTalk.lockErrorDialogs = true; sim.turns(1); }
	/** A handler sent to the card shown, and turns of the loop until it has ended */
	private static void send(String handler) {
		ran = false;
		TTalk.runOnScriptThread(() -> {
			TTalk.lockErrorDialogs = true; // (an error goes to the stack's errorDialog)
			try { TTalk.talk.ReceiveMessage(handler, new String[0], HZ.stack().curCard, null, false); }
			catch (xTalkException e) { /* (the errorDialog has it) */ }
			finally { ran = true; TTalk.stop = false; }
		}, true);
		for (int i = 0; i < 100_000 && !ran; i++) turn();
		if (!ran) throw new AssertionError(handler + " did not end");
	}
	private static void global(String name, String value) {
		MemoryData g = TTalk.globalData;
		for (int i = 0; i < g.nameList.size(); i++) if (g.nameList.get(i).equalsIgnoreCase(name)) { g.valueList.set(i, value); return; }
		g.nameList.add(name);
		g.valueList.add(value);
	}
	private static void ticks(int n) { for (long end = sim.nanoTime() + n * 1_000_000_000L / 60; sim.nanoTime() < end; ) turn(); }
	private static OObject part(String name) {
		for (OObject o : HZ.stack().curCard.fldList) if (o.name.equals(name)) return o;
		for (OObject o : HZ.stack().curCard.btnList) if (o.name.equals(name)) return o;
		return null;
	}
	/** The keys of the steps: the key's code, its character */
	private static final Map<String, int[]> KEYS = new LinkedHashMap<>();
	static {
		KEYS.put("space", new int[] {32, ' '});
		KEYS.put("up", new int[] {38, 30});
		KEYS.put("down", new int[] {40, 31});
		KEYS.put("x", new int[] {88, 'x'});
		for (char c = '1'; c <= '9'; c++) KEYS.put(String.valueOf(c), new int[] {c, c});
	}
	private static void key(boolean down, String name) {
		int[] k = KEYS.get(name);
		if (k == null) throw new AssertionError("no key " + name);
		sim.events.add(new int[] {down ? PlayerHost.KEY_DOWN : PlayerHost.KEY_UP, 0, 0, 0, k[0], down ? k[1] : 0, 0});
		ticks(3);
	}
	private static void show(List<String> out, int line, String what) {
		out.add(line + " SHOW | " + name + ": " + what + " | " + CorePlayerTest.global("gOut").replace("\n", " / "));
	}

	static List<String> play(Path folder, Path steps) throws Exception {
		sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		// (an error in a line of a dialogue, with no handler that locked the dialogs)
		TTalk.scriptErrorListener = (e, object, script, line) -> { if (!TTalk.lockErrorDialogs) global("gErr", e.getMessage()); };
		CorePlayerTest.msg(sim, "global gLog, gErr, gOut, gExpr, gLine, gKeys, gSeen");
		List<String> out = new ArrayList<>(), lines = Files.readAllLines(steps);
		for (int i = 0; i < lines.size(); i++) {
			String l = lines.get(i).strip();
			if (l.isEmpty() || l.startsWith("#")) continue;
			int sp = l.indexOf(' ');
			String verb = sp < 0 ? l : l.substring(0, sp), rest = sp < 0 ? "" : l.substring(sp + 1).strip();
			switch (verb) {
				case "card": CorePlayerTest.msg(sim, "go card \"" + rest + "\""); ticks(2); break;
				case "case": name = rest; send("clean"); ticks(2); break;
				case "send": send(rest); ticks(2); break;
				case "do": global("gLine", rest); send("runLine"); ticks(2); break;
				case "ticks": ticks(Integer.parseInt(rest)); break;
				case "out": for (String f : new String[] {"Text", "F"}) if (part(f) instanceof OField p) for (int k = 0; k < 600 && Reveals.revealing(p); k++) ticks(1); ticks(6); break;
				case "ok": key(true, "space"); key(false, "space"); break;
				case "key": key(true, rest); key(false, rest); break;
				case "hold": key(true, rest); break;
				case "release": key(false, rest); break;
				case "click": {
					int x, y;
					OObject o = part(rest);
					if (o != null) { x = o.left + o.width / 2; y = o.top + o.height / 2; }
					else { x = Integer.parseInt(rest.split(",")[0]); y = Integer.parseInt(rest.split(",")[1]); }
					sim.click(x, y);
					ticks(6);
					break;
				}
				case "look": send("look"); show(out, i + 1, "look"); break;
				case "show": global("gExpr", rest); send("tell"); show(out, i + 1, rest); break;
				default: throw new AssertionError("no such step: " + l);
			}
		}
		out.add("END");
		return out;
	}

	// ------------------------------------------------------------------------------------------------ OpenXTalk

	/** What OpenXTalk has not, or has another way (DIALOGUE-SPEC-ja.md §17): the translations, the game's pause and its
	 *  steps, sounds by these names, click at without a window; a line advanced in the handler that started it is shown after it; HyperZebra's own errors */
	private static final java.util.Set<String> NOT_IN_OXT = java.util.Set.of("translated", "paused", "steps", "voices", "advance", "saved", "errors", "wrong", "wrong value", "click at");
	private static final java.util.regex.Pattern NOT_ASKED = java.util.regex.Pattern.compile("gSeen|rubyText|savedValue|actionHeld");

	/** The steps it takes, in their places */
	static List<String> oxtSteps(List<String> lines) {
		List<String> out = new ArrayList<>();
		boolean on = true;
		for (String raw : lines) {
			String l = raw.strip();
			if (l.startsWith("case ")) on = !NOT_IN_OXT.contains(l.substring(5).strip());
			if (l.startsWith("card ")) on = true;
			out.add(on && !l.startsWith("#") && !(l.startsWith("show ") && NOT_ASKED.matcher(l).find()) ? l : "");
		}
		return out;
	}
	/** Each do and show a handler of the stack's script: the export rewrites them with the rest */
	private static String handlers(List<String> lines) {
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < lines.size(); i++) {
			String l = lines.get(i);
			if (!l.startsWith("do ") && !l.startsWith("show ")) continue;
			b.append("\n\non hzCheck").append(i + 1).append("\n  global gOut, gLog, gErr, gKeys, gSeen\n  ");
			b.append(l.startsWith("do ") ? "put empty into gErr\n  " + l.substring(3) : "put " + l.substring(5) + " into gOut").append("\nend hzCheck").append(i + 1);
		}
		return b.toString();
	}
	/** The steps as a script: the output of play, line for line, into the log. Each step is sent after the one before: a
	 *  dialogue waits with messages, so what was called as it waits (a step) has to end before it goes on */
	private static String driver(List<String> lines, String stack, String log) {
		List<String> steps = new ArrayList<>(); // (what each does, "\n", the milliseconds to the next)
		String at = "";
		for (int i = 0; i < lines.size(); i++) {
			String l = lines.get(i);
			if (l.isEmpty()) continue;
			int sp = l.indexOf(' ');
			String verb = sp < 0 ? l : l.substring(0, sp), rest = sp < 0 ? "" : l.substring(sp + 1).strip();
			String note = "  hzLog \"AT " + (i + 1) + " " + l.replace("\"", "'") + "\"\n";
			switch (verb) {
				case "card": steps.add(note + "  go card \"" + rest + "\"\n50"); break;
				case "case": at = rest; steps.add(note + "  hzTo \"clean\"\n50"); break;
				case "send": steps.add(note + "  hzTo \"" + rest + "\"\n50"); break;
				case "do": steps.add(note + "  hzTo \"hzCheck" + (i + 1) + "\"\n50"); break;
				case "ticks": steps.add(note + "\n" + Integer.parseInt(rest) * 1000 / 60); break;
				case "out": steps.add(note + "\n30"); steps.add("  put true into sOut\n100"); break;
				case "ok": case "key": case "hold": case "release": {
					int code = switch (verb.equals("ok") ? "space" : rest) { case "space" -> 32; case "up" -> 65362; case "down" -> 65364; default -> rest.charAt(0); };
					if (!verb.equals("release")) steps.add(note + "  dispatch \"rawKeyDown\" to this card with " + code + "\n50");
					if (!verb.equals("hold")) steps.add("  dispatch \"rawKeyUp\" to this card with " + code + "\n50");
					break;
				}
				case "click": {
					String to = Character.isDigit(rest.charAt(0)) ? "this card" : "button \"" + rest + "\" of this card";
					steps.add(note + "  put the long id of " + to + " into sClicked\n  dispatch \"mouseDown\" to sClicked with 1\n40");
					steps.add("  if there is a sClicked then dispatch \"mouseUp\" to sClicked with 1\n100");
					break;
				}
				default: {
					String what = verb.equals("look") ? "look" : rest;
					steps.add("  put empty into gOut\n  hzTo \"" + (verb.equals("look") ? "look" : "hzCheck" + (i + 1)) + "\"\n  replace return with \" / \" in gOut\n  hzLog \""
						+ (i + 1) + " SHOW | " + (at + ": " + what).replace("\"", "\" & quote & \"") + " | \" & gOut\n5");
				}
			}
		}
		StringBuilder b = new StringBuilder("script \"hzDialogueCheck\"\nlocal sOut, sClicked, sStack\n"
			+ "on startup\n  try\n    go stack \"" + stack + "\"\n    put the long id of this stack into sStack\n    hzCompile\n  catch tError\n    hzLog \"ERROR \" & tError\n  end try\n"
			+ "  send \"hzStep 1\" to me in 200 milliseconds\n  wait until sOut is \"end\" with messages\n  hzLog \"END\"\n  quit 0\nend startup\n"
			// (out: the line is all out before the next step; 10 seconds at most)
			+ "on hzStep pStep, pTries\n  set the defaultStack to the short name of sStack\n  if sOut is true then\n    if value(\"hzTalkGet(\" & quote & \"shown\" & quote & \")\", this stack) is not empty and pTries < 600 then\n"
			+ "      send \"hzStep\" && pStep & comma & (pTries + 1) to me in 16 milliseconds\n      exit hzStep\n    end if\n    put false into sOut\n  end if\n"
			+ "  put 5 into tNext\n  try\n    dispatch \"hzDo\" & pStep to me\n    put the result into tNext\n  catch tError\n    hzLog \"ERROR step \" & pStep & \": \" & tError\n  end try\n"
			+ "  if tNext is not a number then put 5 into tNext\n  if pStep < " + steps.size() + " then\n    send \"hzStep\" && (pStep + 1) & \",0\" to me in tNext milliseconds\n  else\n    put \"end\" into sOut\n  end if\nend hzStep\n");
		for (int k = 0; k < steps.size(); k++) {
			String one = steps.get(k);
			int cut = one.lastIndexOf('\n');
			b.append("on hzDo").append(k + 1).append("\n  global gOut\n  set the defaultStack to the short name of sStack\n").append(one, 0, cut).append("\n  return ").append(one.substring(cut + 1)).append("\nend hzDo").append(k + 1).append('\n');
		}
		return b.append("on hzTo pHandler\n  global gErr\n  set the defaultStack to the short name of sStack\n  try\n    send pHandler to this card\n  catch tError\n    put tError into gErr\n    hzLog \"ERROR \" & pHandler & \": \" & tError\n  end try\nend hzTo\n"
			// (every script of the stack has to compile)
			+ "on hzCompile\n  hzScript the long id of this stack\n  repeat with i = 1 to the number of cards\n    hzScript the long id of card i\n"
			+ "    repeat with k = 1 to the number of controls of card i\n      hzScript the long id of control k of card i\n    end repeat\n  end repeat\nend hzCompile\n"
			+ "on hzScript pObject\n  put the script of pObject into tScript\n  if tScript is empty then exit hzScript\n  set the script of pObject to tScript\n  put the result into tError\n  if tError is empty then exit hzScript\n"
			+ "  hzLog \"ERROR compile \" & word 1 to 3 of pObject & \": \" & line 1 of tError & \": \" & line (item 2 of line 1 of tError) of tScript\nend hzScript\n"
			+ "on errorDialog pError\n  global gErr\n  put pError into gErr\n  hzLog \"ERROR dialog \" & pError\nend errorDialog\n"
			+ "on hzLog pText\n  put textEncode(pText & return, \"UTF-8\") after URL \"binfile:" + log + "\"\nend hzLog").toString();
	}
}
