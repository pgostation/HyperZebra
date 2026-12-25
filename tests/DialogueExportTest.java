import java.util.ArrayList;
import java.util.List;

/**
 * Dialogues for OpenXTalk (DialogueExport, DIALOGUE-SPEC-ja.md §9, §17): each dialogue a handler that waits with messages, the
 * lines that start, advance and stop one and ask about it, a parameter named item; the handlers put into the stack's script
 * once and the hidden button whose script stands in front; what HyperCard's export counts. How they play in OpenXTalk itself:
 * tools/oxt-export/dialogue-check.sh.
 */
public class DialogueExportTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void line(String hz, String oxt) {
		String now = DialogueExport.rewrite(hz);
		check(now.equals(oxt), hz + "\n  became   " + now + "\n  expected " + oxt);
	}
	private static void script(String hz, String oxt) {
		String now = DialogueExport.script(hz);
		// (the marks of what was read or had once, by their order)
		List<String> marks = new ArrayList<>();
		now = java.util.regex.Pattern.compile("\"[\\w-]{11}\"").matcher(now).replaceAll(m -> {
			if (!marks.contains(m.group())) marks.add(m.group());
			return "\"MARK" + (marks.indexOf(m.group()) + 1) + "\"";
		});
		check(now.equals(oxt), hz + "\n--- became\n" + now + "\n--- expected\n" + oxt);
	}

	public static void main(String[] args) throws Exception {
		String me = "the long id of me";
		// the lines about dialogues
		line("  start dialogue \"gate\"", "  hzTalkStart \"gate\", empty, empty, " + me);
		line("start dialogue \"ga\" & x with \"a,b\", 1 + 2, f(3, 4) in panel \"Talk\" -- now", "hzTalkStart (\"ga\" & x), \"Talk\", empty, " + me + ", \"a,b\", (1 + 2), (f(3, 4)) -- now");
		line("start dialogue tName in card field \"Log\"", "hzTalkStart tName, empty, the long id of card field \"Log\", " + me);
		line("if x then start dialogue \"a\" else stop dialogue", "if x then hzTalkStart \"a\", empty, empty, " + me + " else hzTalkStop");
		line("advance dialogue", "hzTalkAdvance");
		line("advance dialogue with choice \"Pay\" && n", "hzTalkAdvance (\"Pay\" && n)");
		line("set the dialogueAuto to 2 * x", "hzTalkSet \"auto\", (2 * x)");
		line("set dialogueSkip to not the dialogueSkip", "hzTalkSet \"skip\", (not hzTalkGet(\"skip\"))");
		line("set the dialogueLog to empty", "hzTalkSet \"log\", empty");
		line("if the currentDialogue is empty then put the dialogueLog into card field 1", "if hzTalkGet(\"name\") is empty then put hzTalkGet(\"log\") into card field 1");
		for (String same : new String[] {"start dialogue", "start using stack \"dialogue\"", "put \"the currentDialogue\" into x", "-- start dialogue \"gate\"", "on dialogueLine a, b, c", "dialogue", ""}) line(same, same);

		// a dialogue
		script("on mouseUp\n  start dialogue \"Gate\" with 5\nend mouseUp\n\ndialogue \"Gate\" item, n\n  ! global gGold\n  {item} (Happy): 漢字《かんじ》と{item}は{n}。\n    & 次の\"行\"\n  choose\n"
				+ "    - はらう [if gGold > 9] [once]\n      ! subtract 10 from gGold\n      => Story with item, 2\n    - やめる [cancel]\n  end choose\n"
				+ "  ! if n > 1 then beep else start dialogue \"Story\"\n  ! wait 2 seconds\n  ! wait until gGold is 0\n  ! put item 2 of \"a,b\" into item\n  : おわり [if n = 1]\n  ! if n is 3 then exit dialogue\n  ! exit to HyperCard\nend dialogue\nput 1",
			"on mouseUp\n  hzTalkStart \"Gate\", empty, empty, " + me + ", 5\nend mouseUp\n\n" + """
			-- dialogue "Gate"
			on hzTalk_1 hz_item, n
			  hzTalkBegin the long id of me
			  global gGold
			  hzTalkSay (hz_item), "Happy", "漢字と" & (hz_item) & "は" & (n) & "。" & return & "次の" & quote & "行" & quote, true, "MARK1", empty, empty
			  if the result is "over" then
			    exit hzTalk_1
			  end if
			  put -1 into hzChoice1
			  repeat while hzChoice1 is -1
			    hzTalkAsk
			    if hzTalkFirst("MARK2") and (gGold > 9) then
			      hzTalkOption 1, "はらう", true, false, "MARK2"
			    end if
			    hzTalkOption 2, "やめる", true, true, empty
			    hzTalkChoose
			    put the result into hzChoice1
			  end repeat
			  if hzChoice1 is "over" then
			    exit hzTalk_1
			  end if
			  if hzChoice1 is 1 then
			    subtract 10 from gGold
			    hzTalkNext "Story", empty, empty, hz_item, 2
			    exit hzTalk_1
			  else if hzChoice1 is 2 then
			  end if
			  if n > 1 then
			    beep
			  else
			    hzTalkNext "Story", empty, empty
			    exit hzTalk_1
			  end if
			  hzTalkWait 2000
			  if the result is "over" then
			    exit hzTalk_1
			  end if
			  repeat until gGold is 0
			    hzTalkLook
			    if the result is "over" then
			      exit hzTalk_1
			    end if
			  end repeat
			  put item 2 of "a,b" into hz_item
			  if (n = 1) then
			    hzTalkSay empty, empty, "おわり", false, "MARK3", empty, empty
			    if the result is "over" then
			      exit hzTalk_1
			    end if
			  end if
			  if n is 3 then
			    exit hzTalk_1
			  end if
			  hzTalkStop
			  exit hzTalk_1
			end hzTalk_1
			put 1""");
		// the second of two by one name is never played; one that cannot be read says so as it starts
		String two = DialogueExport.script("dialogue \"a\"\n  : one\nend dialogue\ndialogue \"A\"\n  : two\nend dialogue\ndialogue \"bad\"\n  choose\n  : x\nend dialogue");
		check(two.contains("\"one\"") && !two.contains("\"two\"") && two.contains("on hzTalk_2\n  hzTalkBegin the long id of me\n  throw \"The dialogue bad cannot be read at line ") && two.endsWith("end hzTalk_2"), two);

		// a stack
		OStack st = new OStack(null);
		OBackground bg = new OBackground(st);
		bg.id = 2;
		st.bgCacheList.add(bg);
		OCard cd = new OCard(st);
		cd.id = 3; cd.bgid = bg.id; cd.bg = bg;
		st.cdCacheList.add(cd);
		st.setScript("on openStack\n  set the revealSpeed of card field 1 to 60\nend openStack");
		cd.setScript("on mouseUp\n  beep\nend mouseUp");
		check(DialogueExport.toScripts(st)[0] == 0 && st.scriptList.size() == 3 && cd.partsList.isEmpty() && !DialogueExport.in(st), "a stack without dialogues stays as it was");
		cd.setScript("on mouseUp\n  start dialogue \"a\"\n  if actionPressed(\"ok\") then beep\nend mouseUp\ndialogue \"a\"\n  : one\n  => b\nend dialogue");
		bg.setScript("dialogue \"b\"\n  : two [once]\nend dialogue");
		int[] counted = DialogueExport.count(List.of(st, bg, cd)); // (HyperCard's export)
		check(counted[0] == 2 && counted[1] == 1, "counted " + counted[0] + " " + counted[1]);
		int[] n = DialogueExport.toScripts(st);
		check(n[0] == 2 && n[1] == 1, "dialogues " + n[0] + ", lines " + n[1]);
		String own = String.join("\n", st.scriptList);
		check(own.startsWith("on openStack\n  set the hzRevealSpeed of card field 1 to 60\n"), own.substring(0, 100));
		check(own.contains("\non hzTalkStart ") && own.indexOf("on hzTalkStart ") == own.lastIndexOf("on hzTalkStart ") && DialogueExport.in(st), "the handlers once");
		check(own.contains("    case \"a\"\n      return \"hzTalk_1\" & return & \"a\"\n") && own.contains("    case \"b\"\n      return \"hzTalk_2\" & return & \"b\"\n") || own.contains("return \"hzTalk_2\" & return & \"a\""), "the dialogues by their names");
		check(own.contains("    case 32\n      return \"ok\"\n") && own.contains("    case 65362\n      return \"up\"\n") && own.contains("    case 120\n      return \"cancel\"\n"), "the keys of the actions");
		check(own.contains("savedValue(\"dialogueOnce\")"), "[once] in the save data");
		OButton keys = cd.btnList.get(0);
		check(keys.name.equals(DialogueExport.KEYS) && !keys.getVisible(), "the button whose script goes in front");
		blocks(own);
		blocks(String.join("\n", cd.scriptList));
		blocks(String.join("\n", bg.scriptList));
		blocks(String.join("\n", keys.scriptList));
		// the saved marks and the actions are rewritten with the rest
		SpriteExport.savesToScripts(st);
		check(!String.join("\n", st.scriptList).contains("set the savedValue"), "the marks of [once] kept in OpenXTalk's way");
		SpriteExport.actionsToCards(st);
		check(String.join("\n", cd.scriptList).contains("function hzActionValue pName\n  if hzTalkMutes(pName) then return 0"), "an action is the dialogue's while its window shows");
		System.out.println("DialogueExportTest: OK");
		System.exit(0);
	}

	/** OpenXTalk refuses a whole script for one line: each handler closed by its name, its blocks closed, and no one-line if
	 *  right before an else on a line of its own (OpenXTalk gives it that else) */
	private static void blocks(String script) {
		String open = null, before = "";
		List<String> blocks = new ArrayList<>();
		for (String raw : script.split("\n")) {
			String l = raw.strip();
			if (l.startsWith("--") || l.isEmpty()) continue;
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(on|function) (\\w+).*").matcher(l);
			if (open == null) {
				if (l.startsWith("local ")) continue;
				check(m.matches(), "not in a handler: " + l);
				open = m.group(2);
				blocks.clear();
			} else if (l.equals("end " + open)) { check(blocks.isEmpty(), open + " ends in " + blocks); open = null; }
			else if (l.startsWith("if ") && l.endsWith(" then")) blocks.add("if");
			else if (l.startsWith("repeat")) blocks.add("repeat");
			else if (l.startsWith("switch ")) blocks.add("switch");
			else if (l.equals("try")) blocks.add("try");
			else if (l.startsWith("end ")) {
				check(!blocks.isEmpty() && l.equals("end " + blocks.get(blocks.size() - 1)), open + ": " + l + " in " + blocks);
				blocks.remove(blocks.size() - 1);
			} else if (l.startsWith("else")) check(l.equals("else") || l.endsWith(" then"), open + ": " + l);
			if (l.startsWith("else")) check(!(before.startsWith("if ") && !before.endsWith(" then")), open + ": an else after the one-line if: " + before);
			before = l;
		}
		check(open == null, "not closed: " + open);
	}
}
