import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp with what stacks gained after the server was first written: sprites and the nodes of a card's 3D space as objects
 * with scripts (listed, read, changed with their problems, searched, saved with the scripts; a reference to one no longer
 * fails), panels and sprites in a card's description, play (the stack runs on: stepFrame ticks, keys held, a send in time),
 * save data kept out of the player's own folder, and stacks with a password (sealed: one opens as on the desktop, one with
 * Private Access needs its password, and is saved sealed again). Run as a client runs it, like HzMcpTest.
 */
public class HzMcpGameTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static OStack newStack(File hzb, String name) {
		hzb.mkdirs();
		OStack stack = new OStack(null);
		stack.file = new File(hzb, "_stack.xml");
		stack.name = name;
		stack.rsrc = new Rsrc(stack);
		stack.scriptList = new ArrayList<String>();
		stack.width = 400; stack.height = 300; stack.userLevel = 5;
		stack.createdByVersion = HZ.longVersion; stack.lastCompactedVersion = HZ.longVersion; stack.firstEditedVersion = HZ.longVersion;
		for (int i = 0; i < stack.Pattern.length; i++) stack.Pattern[i] = "";
		HZ.setStack(stack);
		return stack;
	}

	/** A game card: a sprite with a script, a panel of two buttons, a 3D node with a script, a stepFrame that counts */
	static File buildGame(File dir) throws Exception {
		File hzb = new File(dir, "Game.hzb");
		OStack stack = newStack(hzb, "Game");
		OBackground bg = new OBackground(stack);
		bg.id = 2400; bg.name = "Field"; bg.bitmapName = "";
		stack.AddNewBg(bg);
		stack.firstBg = bg.id;
		OCard cd = HzCliTest.card(stack, bg, 3001, "Play");
		cd.setScript(String.join("\n",
			"on openCard",
			"  global gTicks, gRight",
			"  put 0 into gTicks",
			"  put 0 into gRight",
			"  set the stepRate of this card to 60",
			"end openCard",
			"on stepFrame dt",
			"  global gTicks, gRight",
			"  add 1 to gTicks",
			"  if keyHeld(\"right\") then add 1 to gRight",
			"end stepFrame",
			"on startLater",
			"  send \"arrive\" to me in 2 seconds",
			"end startLater",
			"on arrive",
			"  global gArrived",
			"  put \"yes\" into gArrived",
			"end arrive",
			"on keepScore",
			"  set the savedValue of \"best\" to 7",
			"  save game",
			"end keepScore"));
		OSprite ship = new OSprite(cd, 1);
		ship.name = "Ship"; ship.x = 100; ship.y = 200; ship.w = 20; ship.h = 10;
		ship.setScript("on mouseUp\n  put \"ship\" into msg\nend mouseUp");
		cd.sprites.add(ship);
		OPanel menu = new OPanel(cd, 1, "Menu");
		cd.panelList.add(menu);
		for (int i = 1; i <= 2; i++) {
			OButton b = new OButton(cd, i);
			b.name = "B" + i; b.style = 3; b.left = 10 + 60 * i; b.top = 10; b.width = 50; b.height = 20;
			b.textFont = "Chicago"; b.textSize = 12;
			b.panelId = menu.id;
			cd.partsList.add(b); cd.btnList.add(b);
		}
		ONode3D box = Scene3DWorld.of(cd, true).addNode(ONode3D.MODEL, "Box");
		box.setScript("on mouseUp\n  put \"box\" into msg\nend mouseUp");
		if (!XMLwrite.withoutAutosave(stack).saveStackNow()) throw new IllegalStateException("could not write " + hzb);
		return hzb;
	}

	/** A stack with a password: sealed with HyperZebra's key, or (privateAccess) with the password itself */
	static File buildProtected(File dir, String name, boolean privateAccess) throws Exception {
		File hzb = new File(dir, name + ".hzb");
		OStack stack = newStack(hzb, name);
		OBackground bg = new OBackground(stack);
		bg.id = 2400; bg.bitmapName = "";
		stack.AddNewBg(bg);
		stack.firstBg = bg.id;
		OCard cd = HzCliTest.card(stack, bg, 3001, "One");
		cd.setScript("on hello\n  return \"hello from " + name + "\"\nend hello");
		stack.setPassword("secret");
		stack.setPrivateAccess(privateAccess);
		if (!XMLwrite.withoutAutosave(stack).saveStackNow()) throw new IllegalStateException("could not write " + hzb);
		return hzb;
	}

	static boolean sealed(File hzb) throws Exception {
		return StackSeal.isSealed(Files.readAllBytes(hzb.toPath().resolve("_stack.xml")));
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-game-test");
		Files.createDirectories(work.resolve("home"));
		File game = buildGame(work.toFile());
		File plain = buildProtected(work.toFile(), "Locked", false);
		File secret = buildProtected(work.toFile(), "Secret", true);
		check(sealed(plain) && sealed(secret), "the protected stacks are written sealed");

		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2025-06-18", "capabilities", LspJson.obj()));
			List<String> names = new ArrayList<>();
			for (Object t : LspJson.list(LspJson.map(c.request("tools/list", LspJson.obj()), "result"), "tools")) names.add(LspJson.str(t, "name"));
			check(names.contains("play"), "play is listed: " + names);

			HzMcpTest.Result r = c.call("open_stack", "path", "Game.hzb");
			check(!r.error, "opened: " + r.text());

			// the card's sprites and panels, the parts' panel, the 3D space counted
			r = c.call("get_card");
			String card = r.text();
			check(card.contains("\"sprites\"") && card.contains("\"key\":\"card:3001:sprite:1\"") && card.contains("\"ref\":\"card sprite id 1 of card id 3001\""),
				"the sprite with its key and reference: " + card);
			check(card.contains("\"panels\"") && card.contains("\"members\":[\"card:3001:button:1\",\"card:3001:button:2\"]"), "the panel and its members: " + card);
			check(card.contains("\"panel\":\"card:3001:panel:1\""), "a part says its panel: " + card);
			check(card.contains("\"nodes3D\""), "the 3D space's nodes counted: " + card);
			r = c.call("get_stack");
			check(r.text().contains("\"card:3001:sprite:1\"") && r.text().contains("\"card:3001:panel:1\""), "get_stack has them too: " + r.text());

			// scripts of sprites and 3D nodes: listed, read by key and by reference, searched
			r = c.call("list_scripts", "within", "card:3001");
			check(r.text().contains("\"key\":\"card:3001:sprite:1\"") && r.text().contains("\"key\":\"card:3001:node3D:"), "sprite and node scripts listed: " + r.text());
			String nodeKey = null;
			for (Object e : LspJson.list(r.json(), "scripts")) if (LspJson.str(e, "key").contains(":node3D:")) nodeKey = LspJson.str(e, "key");
			r = c.call("get_script", "object", "sprite \"Ship\"");
			check(!r.error && r.texts.get(1).contains("put \"ship\" into msg"), "a sprite's script by reference (no failure): " + r.text());
			r = c.call("get_script", "object", "model3D \"Box\"");
			check(!r.error && r.texts.get(1).contains("put \"box\" into msg") && nodeKey.equals(LspJson.str(r.json(), "key")), "a node's script by reference: " + r.text());
			r = c.call("search_scripts", "text", "into msg");
			check(LspJson.num(r.json(), "count", 0) == 2, "search finds the sprite's and the node's lines: " + r.text());

			// changed, with problems; a node's script through set_node3d too; run
			r = c.call("set_script", "object", "card:3001:sprite:1", "script", "on mouseUp\n  put \"ship hit\" into msg\n  frobnicate\nend mouseUp");
			check(!r.error && LspJson.list(r.json(), "problems").size() == 1, "a sprite's script set, its problem given: " + r.text());
			r = c.call("set_node3d", "node", nodeKey, "props", LspJson.obj("script", "on mouseUp\n  put \"box hit\" into msg\nend mouseUp"));
			check(!r.error && LspJson.list(r.json(), "problems").isEmpty() && Boolean.FALSE.equals(LspJson.map(LspJson.obj("r", r.json()), "r").get("scriptSaved")), "a node's script set: " + r.text());
			r = c.call("run_handler", "message", "mouseUp", "target", nodeKey);
			check(!r.error && r.text().contains("box hit"), "the node's new handler runs: " + r.text());
			r = c.call("check_scripts");
			check(LspJson.num(r.json(), "warnings", 0) == 1 && r.text().contains("card:3001:sprite:1"), "check_scripts sees the sprite: " + r.text());

			// play: the ticks of a stepRate card, a key held, a send in time
			r = c.call("play", "seconds", 1);
			check(!r.error, "play: " + r.text());
			long frames = LspJson.num(r.json(), "frames", 0);
			check(frames >= 55 && frames <= 80, "about 60 ticks a second: " + r.text());
			r = c.call("evaluate", "expression", "gTicks & \",\" & gRight");
			String[] tr = LspJson.str(r.json(), "value").split(",");
			check(Integer.parseInt(tr[0]) >= 55 && "0".equals(tr[1]), "stepFrame ran, no key held: " + r.text());
			r = c.call("play", "seconds", 0.5, "keys", List.of("right"));
			r = c.call("evaluate", "expression", "gRight");
			check(Integer.parseInt(LspJson.str(r.json(), "value")) >= 25, "the key held while it played: " + r.text());
			r = c.call("play", "seconds", 0.2);
			r = c.call("evaluate", "expression", "keyHeld(\"right\")");
			check("false".equals(LspJson.str(r.json(), "value")), "let go after the play: " + r.text());
			r = c.call("play", "seconds", 1, "keys", List.of("nosuchkey"));
			check(r.error && r.text().contains("nosuchkey"), "an unknown key: " + r.text());
			c.call("run_handler", "message", "startLater");
			r = c.call("play", "seconds", 1);
			check(!"yes".equals(LspJson.str(c.call("evaluate", "expression", "gArrived").json(), "value")), "not yet after 1 s");
			r = c.call("play", "seconds", 1.5);
			check("yes".equals(LspJson.str(c.call("evaluate", "expression", "gArrived").json(), "value")), "the send came in its time");

			// save data: in the server's own folder, not the player's
			r = c.call("run_handler", "message", "keepScore");
			check(!r.error && "7".equals(LspJson.str(c.call("evaluate", "expression", "the savedValue of \"best\"").json(), "value")), "saved and read back: " + r.text());
			for (String root : List.of("Library/Application Support/HyperZebra/Saves", "AppData/Local/HyperZebra/Saves", ".local/state/HyperZebra/Saves"))
				check(!Files.exists(work.resolve("home").resolve(root)), "nothing in the player's save folder " + root);

			// saved with the scripts
			r = c.call("save_stack");
			check(!r.error && LspJson.num(r.json(), "saved", 0) == 2, "the sprite's and the node's scripts saved: " + r.text());
			String xml = Files.readString(game.toPath().resolve("_stack.xml"), StandardCharsets.UTF_8);
			check(xml.contains("put \"ship hit\" into msg") && xml.contains("put \"box hit\" into msg"), "both in the file");

			// a spawned sprite: its template's script is the one to change
			r = c.call("run_script", "script", "spawn sprite \"Shot\" at 50,50");
			check(!r.error, "spawned: " + r.text());
			r = c.call("set_script", "object", "sprite \"Shot\"", "script", "on mouseUp\nend mouseUp");
			check(r.error && r.text().contains("spawned"), "a spawned sprite's script is refused with the reason: " + r.text());

			// stacks with a password
			r = c.call("open_stack", "path", "Locked.hzb");
			check(!r.error, "a password without Private Access opens as on the desktop: " + r.text());
			r = c.call("run_handler", "message", "hello", "function", false);
			check(r.text().contains("hello from Locked"), "and runs: " + r.text());
			r = c.call("open_stack", "path", "Secret.hzb");
			check(r.error && r.text().contains("password"), "Private Access: the password is asked for: " + r.text());
			r = c.call("open_stack", "path", "Secret.hzb", "password", "wrong");
			check(r.error && r.text().contains("not right"), "a wrong password: " + r.text());
			r = c.call("open_stack", "path", "Secret.hzb", "password", "secret");
			check(!r.error, "the right password: " + r.text());
			r = c.call("edit_script", "object", "card:3001", "old_text", "hello from", "new_text", "greetings from");
			check(!r.error, "edited: " + r.text());
			r = c.call("save_stack");
			check(!r.error && LspJson.num(r.json(), "saved", 0) == 1, "saved: " + r.text());
			check(sealed(secret), "still sealed after the save");
			byte[] data = Files.readAllBytes(secret.toPath().resolve("_stack.xml"));
			String text = new String(StackSeal.unseal(data, "secret"), StandardCharsets.UTF_8);
			check(text.contains("greetings from Secret"), "the change is inside the sealed file");
		}
		System.out.println("HzMcpGameTest: all checks passed");
		System.exit(0);
	}
}
