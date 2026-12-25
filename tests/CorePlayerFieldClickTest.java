import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * What the Extension Kit sample found in the browser player (Dec 16 2026), through PlayerSim:
 * <ul>
 * <li>a click on a button while the field typed into closes: the release comes while its closeField runs, and the button still
 *     gets mouseDown and mouseUp after it (it got no mouseUp and stayed hilited)</li>
 * <li>a click while an idle handler runs is a click (it was only a mouseClick); the mouseClick in that handler takes it</li>
 * <li>the menu of a pop-up button is in the stack's language, its value stays the original</li>
 * <li>URL "file:…" and "binfile:…" read and write the player's files, which the page keeps</li>
 * </ul>
 */
public class CorePlayerFieldClickTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String run(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put empty into gOut");
		CorePlayerTest.msg(sim, "put " + expr + " into gOut");
		return CorePlayerTest.global("gOut");
	}

	/** A press now, its release after that many looks at the input (a handler looks every 256 statements) */
	static void clickWith(PlayerSim sim, OObject part, int looks) {
		int x = part.left + part.width / 2, y = part.top + part.height / 2;
		sim.nanosPerLook = 1_000_000L;
		sim.at(0, new int[] {PlayerHost.DOWN, x, y, 0, 0, 0, 1});
		sim.at(looks * 1_000_000L, new int[] {PlayerHost.UP, x, y, 0, 0, 0, 1});
		for (int i = 0; i < 200 && !CorePlayerTest.global("gLog").contains("up"); i++) sim.turns(5);
		sim.nanosPerLook = 0;
		sim.turns(10);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerfieldclick");
		Path stack = dir.resolve("FieldClick.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		Files.createDirectories(stack.resolve("Languages"));
		Files.writeString(stack.resolve("Languages").resolve("ja.po"), String.join("\n",
			"msgid \"\"", "msgstr \"Content-Type: text/plain; charset=UTF-8\\n\"", "",
			"msgid \"Daily\"", "msgstr \"毎日\"", "",
			"msgid \"Weekly\"", "msgstr \"毎週\"", ""), StandardCharsets.UTF_8);
		PlayerSim sim = PlayerSim.open(stack.toString(), "ja");
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		st.setScript("function urlOf a\ntry\nreturn URL a\ncatch e\nreturn \"error: \" & e\nend try\nend urlOf");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard cd = st.curCard;
		if (cd.bg != null) cd.bg.setScript("");
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField f = cd.fldList.get(cd.fldList.size() - 1);
		OButton b = cd.btnList.get(cd.btnList.size() - 1);
		CorePlayerTest.msg(sim, "set the rect of cd fld id " + f.id + " to 20,20,220,60");
		CorePlayerTest.msg(sim, "set the rect of cd btn id " + b.id + " to 20,100,120,130");
		CorePlayerTest.msg(sim, "set the autoHilite of cd btn id " + b.id + " to true");
		String log = "global gLog\nput \"%s,\" after gLog\n";
		f.setScript("on closeField\n" + log.formatted("close") + "repeat with i = 1 to 20000\nput i into x\nend repeat\n" + log.formatted("closed") + "end closeField");
		b.setScript("on mouseDown\n" + log.formatted("down") + "end mouseDown\non mouseUp\n" + log.formatted("up") + "end mouseUp");

		// ---- the click that leaves the field: released at once, while closeField runs, after it
		for (int looks : new int[] {0, 5, 40, 400}) {
			CorePlayerTest.msg(sim, "put empty into gLog");
			sim.click(f.left + 30, f.top + 12);
			check(TTalk.openField == f, "the field is open");
			sim.key(0, 'a');
			clickWith(sim, b, looks);
			check(CorePlayerTest.global("gLog").equals("close,closed,down,up,"), "released after " + looks + " looks: " + CorePlayerTest.global("gLog"));
			check(CardRenderer.pressed == null && TTalk.openField == null, "the button is up again and the field closed");
		}

		// ---- a click while an idle handler runs
		cd.setScript("on idle\nrepeat with i = 1 to 3000\nput i into x\nend repeat\nend idle");
		CorePlayerTest.msg(sim, "put empty into gLog");
		for (int k = 0; k < 10; k++) {
			sim.nanosPerLook = 1_000_000L;
			int x = b.left + 20, y = b.top + 10;
			sim.at((20 + 3 * k) * 1_000_000L, new int[] {PlayerHost.DOWN, x, y, 0, 0, 0, 1});
			sim.at((24 + 5 * k) * 1_000_000L, new int[] {PlayerHost.UP, x, y, 0, 0, 0, 1});
			sim.turns(20);
		}
		sim.nanosPerLook = 0;
		sim.turns(10);
		check(CorePlayerTest.global("gLog").equals("down,up,".repeat(10)), "ten clicks while idle runs: " + CorePlayerTest.global("gLog"));
		// the handler that asks for the mouseClick has the click: no mouseDown or mouseUp for it
		cd.setScript("on idle\nglobal gTaken\nrepeat with i = 1 to 3000\nif the mouseClick then add 1 to gTaken\nend repeat\nend idle");
		CorePlayerTest.msg(sim, "put empty into gLog");
		CorePlayerTest.msg(sim, "put 0 into gTaken");
		sim.nanosPerLook = 1_000_000L;
		// (a press between two idles is a click on the button as before: ten at different times, each is one or the other)
		for (int k = 0; k < 10; k++) {
			sim.at((20 + 3 * k) * 1_000_000L, new int[] {PlayerHost.DOWN, b.left + 20, b.top + 10, 0, 0, 0, 1});
			sim.at((22 + 3 * k) * 1_000_000L, new int[] {PlayerHost.UP, b.left + 20, b.top + 10, 0, 0, 0, 1});
			sim.turns(20);
		}
		sim.nanosPerLook = 0;
		sim.turns(10);
		int taken = Integer.parseInt(CorePlayerTest.global("gTaken")), given = CorePlayerTest.global("gLog").split("up,", -1).length - 1;
		check(taken >= 5 && taken + given == 10, "each click once, most to the handler's mouseClick: " + taken + " and " + CorePlayerTest.global("gLog"));
		cd.setScript("");

		// ---- the pop-up's menu in Japanese, its value in the stack's own words
		CorePlayerTest.msg(sim, "set the style of cd btn id " + b.id + " to popup");
		CorePlayerTest.msg(sim, "put \"Daily\" & return & \"Weekly\" & return & \"-\" & return & \"Never\" into cd btn id " + b.id);
		sim.click(b.left + 20, b.top + 10);
		String menu = CorePlayerTest.lastPost(sim, "popup: ");
		check(menu != null && menu.endsWith("\n毎日\n毎週\n-\nNever"), "the menu's choices: " + menu);
		sim.typed = "2";
		sim.events.add(new int[] {PlayerHost.POPUP, 0, 0, 0, 0, 0, 1});
		sim.turns(5);
		check(run(sim, "the selectedText of cd btn id " + b.id).equals("Weekly"), "the chosen one, in the stack's own words: " + CorePlayerTest.global("gOut"));

		// ---- URL "file:…" and "binfile:…"
		File folder = PlayerUiHost.documentsFolder();
		check(run(sim, "\"[\" & URL \"file:Nothing.txt\" & \"]\"").equals("[]"), "a file that is not there is empty: " + CorePlayerTest.global("gOut"));
		CorePlayerTest.msg(sim, "put \"first\" & return & \"second\" into URL \"file:Note.txt\"");
		CorePlayerTest.msg(sim, "put return & \"third\" after URL \"file:Note.txt\"");
		File note = new File(folder, "Note.txt");
		check(note.isFile() && Files.readString(note.toPath()).equals("first\rsecond\rthird"), "written: " + note);
		String keptPath = note.getAbsolutePath().replace('\\', '/');
		check(sim.keptDocs.containsKey(keptPath) && sim.keptDocs.get(keptPath).length == 18, "kept by the page: " + sim.keptDocs.keySet());
		check(run(sim, "line 2 of URL \"file:Note.txt\"").equals("second"), "read: " + CorePlayerTest.global("gOut"));
		Files.writeString(new File(folder, "UTF8.csv").toPath(), "﻿名前,数\r\nりんご,3\r\n");
		CorePlayerTest.msg(sim, "get URL \"file:UTF8.csv\"");
		CorePlayerTest.msg(sim, "put it into gText");
		check(CorePlayerTest.global("gText").replace('\r', '\n').equals("名前,数\nりんご,3\n"), "UTF-8, without its mark: " + CorePlayerTest.global("gText"));
		byte[] bytes = new byte[256];
		for (int i = 0; i < 256; i++) bytes[i] = (byte) i;
		Files.write(new File(folder, "all.bin").toPath(), bytes);
		CorePlayerTest.msg(sim, "put URL \"binfile:all.bin\" into gBytes");
		check(run(sim, "the length of gBytes").equals("256"), "256 bytes: " + CorePlayerTest.global("gOut"));
		CorePlayerTest.msg(sim, "put gBytes into URL \"binfile:copy.bin\"");
		CorePlayerTest.msg(sim, "put gBytes after URL \"binfile:copy.bin\"");
		byte[] copy = Files.readAllBytes(new File(folder, "copy.bin").toPath());
		check(copy.length == 512 && List.of(0, 256).stream().allMatch(at -> java.util.Arrays.equals(bytes, java.util.Arrays.copyOfRange(copy, at, at + 256))), "the same bytes, twice: " + copy.length);
		check(run(sim, "urlOf(\"file:Note.txt\")").startsWith("first"), "in a handler: " + CorePlayerTest.global("gOut"));
		check(run(sim, "urlOf(\"http://localhost/none\")").matches("error: .*http://localhost/none.*"), "http: is not a file: " + CorePlayerTest.global("gOut"));
		System.out.println("CorePlayerFieldClickTest ok");
		System.exit(0);
	}
}
