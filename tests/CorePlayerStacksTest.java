import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Existing stacks in the browser player (PlayerSim; what the sample sweep, tools/wasm-core/playersweep.sh, found): a script
 * error shows HyperCard's dialog with its text (it was silent, and "can't understand" had no text); Home beside the stack
 * (Export for Web packs it when the stack calls its handlers) is in use, and so is a stack it starts using by name; HyperCard
 * J's menu titles name the menus in English (delete menu "編集", enable menu "ｺﾞｰ"); hide variable watcher with no watcher
 * window does nothing; hide message window hides the message box; go home goes to that Home.
 */
public class CorePlayerStacksTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String lastDialog(PlayerSim sim) { return sim.dialogs.isEmpty() ? "" : sim.dialogs.get(sim.dialogs.size() - 1); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerstacks");
		Path main = dir.resolve("Main.hzb"), home = dir.resolve("Home.hzb"), lib = dir.resolve("My Lib.hzb");
		for (Path p : new Path[] {main, home, lib}) NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), p);
		// Home's and the library's handlers, in their stack scripts
		for (Object[] s : new Object[][] {{home, "on homeHello\nglobal gLog\nput \"home;\" after gLog\nend homeHello"},
				{lib, "on libHello\nglobal gLog\nput \"lib;\" after gLog\nend libHello"}}) {
			Path xml = ((Path) s[0]).resolve("_stack.xml");
			String text = new String(Files.readAllBytes(xml), java.nio.charset.StandardCharsets.UTF_8);
			int at = text.indexOf("<script>", text.indexOf("<stack>"));
			text = text.substring(0, at) + "<script>" + s[1] + "</script>" + text.substring(text.indexOf("</script>", at) + 9);
			Files.write(xml, text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		}
		PlayerSim sim = PlayerSim.open(main.toString());
		TTalk.lockErrorDialogs = false;
		OStack st = HZ.stack();
		st.setScript("");
		st.curCard.setScript("");
		check(HZ.home != null && st.usingStacks.contains(HZ.home), "Home beside the stack is Home, in use");

		CorePlayerTest.msg(sim, "global gLog; put empty into gLog");
		CorePlayerTest.msg(sim, "homeHello");
		check(CorePlayerTest.global("gLog").equals("home;"), "Home's handler: " + CorePlayerTest.global("gLog"));
		CorePlayerTest.msg(sim, "start using stack \"My Lib\"");
		CorePlayerTest.msg(sim, "libHello");
		check(CorePlayerTest.global("gLog").equals("home;lib;"), "the library's handler: " + CorePlayerTest.global("gLog"));

		// a script error: the dialog, with the text
		int before = sim.dialogs.size();
		CorePlayerTest.msg(sim, "noSuchHandlerHere");
		check(sim.dialogs.size() == before + 1 && lastDialog(sim).contains("Script Error") && lastDialog(sim).contains("noSuchHandlerHere"),
			"the script error's dialog, with what went wrong: " + lastDialog(sim));
		check(sim.posts.stream().anyMatch(p -> p.startsWith("scripterror:") && p.contains("noSuchHandlerHere")), "and to the page's console");

		// HyperCard J's menu titles
		before = sim.dialogs.size();
		CorePlayerTest.msg(sim, "enable menu \"ｺﾞｰ\"");
		CorePlayerTest.msg(sim, "delete menu \"編集\"");
		check(sim.dialogs.size() == before, "no error: " + sim.dialogs.subList(before, sim.dialogs.size()));
		st.setScript("on probe e\nglobal gResult\nput value(e) into gResult\nend probe");
		CorePlayerTest.msg(sim, "probe \"there is a menu \" & quote & \"Edit\" & quote");
		check(CorePlayerTest.global("gResult").equals("false"), "Edit was deleted by its Japanese title");

		// no watcher windows here; the message box's window
		before = sim.dialogs.size();
		CorePlayerTest.msg(sim, "hide variable watcher");
		CorePlayerTest.msg(sim, "show message watcher");
		check(sim.dialogs.size() == before, "the watchers: nothing to do " + sim.dialogs.subList(before, sim.dialogs.size()));
		CorePlayerTest.msg(sim, "show msg");
		CorePlayerTest.msg(sim, "hide message window");
		check(sim.dialogs.size() == before && sim.posts.get(sim.posts.lastIndexOf("msgVisible: false")).equals("msgVisible: false")
			&& sim.posts.lastIndexOf("msgVisible: false") > sim.posts.lastIndexOf("msgVisible: true"), "hide message window hides the box");
		// doMenu's authoring items, by HyperCard J's names too (keiba, HyperEmblem: 新規フィールド, select cd fld n, 消去 フィールド)
		CorePlayerTest.msg(sim, "choose browse tool");
		st.setScript("on probe e\nglobal gResult\nput value(e) into gResult\nend probe");
		CorePlayerTest.msg(sim, "probe \"the number of cd flds\"");
		int fields = Integer.parseInt(CorePlayerTest.global("gResult"));
		before = sim.dialogs.size();
		CorePlayerTest.msg(sim, "doMenu \"新規フィールド\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "probe \"the number of cd flds\"");
		check(CorePlayerTest.global("gResult").equals(Integer.toString(fields + 1)), "New Field by its Japanese name: " + CorePlayerTest.global("gResult"));
		CorePlayerTest.msg(sim, "select cd fld " + (fields + 1));
		CorePlayerTest.msg(sim, "doMenu \"消去 フィールド\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "probe \"the number of cd flds\"");
		check(CorePlayerTest.global("gResult").equals(Integer.toString(fields)), "Delete Field on the selected field: " + CorePlayerTest.global("gResult"));
		int cards = st.cardIdList.size(), from = st.curCard.id;
		CorePlayerTest.msg(sim, "doMenu \"新規カード\"");
		check(st.cardIdList.size() == cards + 1 && st.curCard.id != from && st.cardIdList.indexOf(st.curCard.id) == st.cardIdList.indexOf(from) + 1, "New Card: after this one, shown");
		CorePlayerTest.msg(sim, "doMenu \"Delete Card\"");
		check(st.cardIdList.size() == cards && st.GetCardbyId(st.curCard.id) != null, "Delete Card");
		check(sim.dialogs.size() == before, "no error: " + sim.dialogs.subList(before, sim.dialogs.size()));
		// Copy Card / Paste Card / Cut Card (Train Set's New Card: Copy Card on its first card, Paste Card, then it clears the
		// pasted card's track; doing nothing, it cleared the track on show): the copy after this card with its parts and its
		// picture under the new id's name, shown; the card copied left as it was
		OCard original = st.curCard;
		CorePlayerTest.msg(sim, "set the name of this card to \"Template\"");
		CorePlayerTest.msg(sim, "choose button tool");
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "set the name of last cd btn to \"Piece\"");
		byte[] png = HzPng.encode(new HzImage(4, 3, new int[] {0xFF000000, -1, -1, -1, -1, 0xFF000000, -1, -1, -1, -1, 0xFF000000, -1}));
		HeadlessStacks.writeFile(st, "BMAP_template.png", png);
		original.bitmapName = "BMAP_template.png";
		int originalButtons = original.btnList.size();
		CorePlayerTest.msg(sim, "doMenu \"コピーカード\"");
		CorePlayerTest.msg(sim, "doMenu \"Paste Card\"");
		OCard pasted = st.curCard;
		check(st.cardIdList.size() == cards + 1 && pasted != original && st.cardIdList.indexOf(pasted.id) == st.cardIdList.indexOf(original.id) + 1,
			"Paste Card: after the card, shown (" + st.cardIdList.size() + " cards, on " + pasted.id + ")");
		check("Template".equals(pasted.name) && pasted.btnList.size() == originalButtons && "Piece".equals(pasted.btnList.get(pasted.btnList.size() - 1).name),
			"Paste Card: the card's name and parts (" + pasted.name + ", " + pasted.btnList.size() + " buttons)");
		check(("BMAP_" + pasted.id + ".png").equals(pasted.bitmapName) && java.util.Arrays.equals(png, HzImages.bytes(st, pasted.bitmapName)),
			"Paste Card: its picture under the new id's name (" + pasted.bitmapName + ")");
		CorePlayerTest.msg(sim, "set the name of last cd btn to \"Changed\"");
		check("Piece".equals(original.btnList.get(original.btnList.size() - 1).name) && "BMAP_template.png".equals(original.bitmapName), "the card copied is left as it was");
		CorePlayerTest.msg(sim, "doMenu \"Cut Card\"");
		check(st.cardIdList.size() == cards && st.GetCardbyId(pasted.id) == null, "Cut Card: the card deleted");
		CorePlayerTest.msg(sim, "go card \"Template\"");
		CorePlayerTest.msg(sim, "doMenu \"Paste Card\"");
		check(st.cardIdList.size() == cards + 1 && "Changed".equals(st.curCard.btnList.get(st.curCard.btnList.size() - 1).name)
			&& st.cardIdList.indexOf(st.curCard.id) == st.cardIdList.indexOf(original.id) + 1, "Paste Card after Cut Card: the card cut, after this one");
		CorePlayerTest.msg(sim, "doMenu \"Delete Card\"");
		CorePlayerTest.msg(sim, "go card \"Template\"");
		CorePlayerTest.msg(sim, "select last cd btn");
		CorePlayerTest.msg(sim, "doMenu \"Clear Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		original.bitmapName = "";
		check(sim.dialogs.size() == before, "no error: " + sim.dialogs.subList(before, sim.dialogs.size()));

		// go home goes to the Home beside the stack (the player has no Home folder): it closed the stack, a blank card with no
		// message box (HyperPiece 2's 終了 > Home); go back returns
		CorePlayerTest.msg(sim, "go home");
		check(HZ.stack() != null && "Home".equalsIgnoreCase(HZ.stack().name) && HZ.stack().curCard != null, "go home: Home's card, " + (HZ.stack() == null ? "no stack" : HZ.stack().name + " card " + HZ.stack().curCard));
		CorePlayerTest.msg(sim, "go stack \"Main\"");
		check(HZ.stack() != null && "Main".equals(HZ.stack().name) && HZ.stack().curCard != null, "back to the stack from Home: " + (HZ.stack() == null ? "no stack" : HZ.stack().name));
		check(sim.dialogs.size() == before, "no error: " + sim.dialogs.subList(before, sim.dialogs.size()));

		// the generated table of Japanese menu names (tools/wasm-core/japanesemenus.py) is ja.po's
		String po = new String(Files.readAllBytes(java.nio.file.Paths.get("lang/ja.po")), java.nio.charset.StandardCharsets.UTF_8);
		java.util.List<String> pairs = new java.util.ArrayList<>();
		for (java.util.regex.Matcher m = java.util.regex.Pattern.compile("msgctxt \"menu\"\nmsgid \"((?:[^\"\\\\]|\\\\.)*)\"\nmsgstr \"((?:[^\"\\\\]|\\\\.)*)\"").matcher(po); m.find(); )
			if (!m.group(2).isEmpty() && !m.group(1).equals(m.group(2))) { pairs.add(m.group(1).replace("\\\"", "\"").replace("\\\\", "\\")); pairs.add(m.group(2).replace("\\\"", "\"").replace("\\\\", "\\")); }
		check(pairs.equals(java.util.Arrays.asList(JapaneseMenuNames.PAIRS)), "JapaneseMenuNames is lang/ja.po's menu names: run tools/wasm-core/japanesemenus.py (" + pairs.size() / 2 + " / " + JapaneseMenuNames.PAIRS.length / 2 + ")");
		System.out.println("CorePlayerStacksTest OK");
		System.exit(0);
	}
}
