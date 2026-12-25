import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's 3D tools kept as changes: what make_model3d, make_emitter3d and set_node3d do is done again on the stack's file
 * by save_stack (mode "changes", the default) and on a fresh copy by reset_stack, with the same node ids, even when a run
 * took ids first (a script made a node and a button, as a game spawning things does); a shop's sign (a board: a button in
 * the 3D space) keeps its button id too. Nodes are named by name in the tools (on, inside, node) and kept by key. What runs
 * made is not written, and a change to a node a run made is done but not kept. Everything is under a temporary folder.
 */
public class HzMcp3DSaveTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** Every node of the card's 3D space (the tree flattened): key → node */
	@SuppressWarnings("unchecked")
	static Map<String, Map<String, Object>> nodes(Object scene) {
		Map<String, Map<String, Object>> out = new java.util.LinkedHashMap<>();
		List<Object> todo = new ArrayList<>(LspJson.list(LspJson.map(scene, "card"), "nodes"));
		while (!todo.isEmpty()) {
			Map<String, Object> n = (Map<String, Object>) todo.remove(0);
			out.put(LspJson.str(n, "key"), n);
			todo.addAll(LspJson.list(n, "children"));
		}
		return out;
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-3d-save");
		Files.createDirectories(work.resolve("home"));
		File scene = work.resolve("Scene.hzb").toFile();
		String table, ball, fire, shop, sign;

		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("new_stack", "path", scene.getPath());
			check(!r.error, "made: " + r.text());

			// a run takes the first node id and the first part id
			r = c.call("run_script", "script", "create model3D \"Junk\" from preset \"shape/box\"\ncreate button \"Runs\"");
			check(!r.error, "a run made a node and a button: " + r.text());

			r = c.call("make_model3d", "preset", "shape/box", "name", "Table", "position", List.of(0, 0, 0));
			check(!r.error, "a table: " + r.text());
			table = LspJson.str(r.json(), "key");
			check(LspJson.num(r.json(), "unsavedChanges", 0) == 1, "kept as a change: " + r.text());
			r = c.call("make_model3d", "preset", "shape/sphere", "name", "Ball", "on", "Table");
			check(!r.error, "a ball on the table (by its name): " + r.text());
			ball = LspJson.str(r.json(), "key");
			r = c.call("make_emitter3d", "preset", "fire", "name", "Fire", "inside", "Ball");
			check(!r.error, "a fire inside the ball: " + r.text());
			fire = LspJson.str(r.json(), "key");
			r = c.call("make_model3d", "preset", "building/shop", "name", "Shop", "position", List.of(12, 0, 0));
			check(!r.error, "a shop: " + r.text());
			shop = LspJson.str(r.json(), "key");
			r = c.call("get_card");
			sign = null;
			for (Object p : LspJson.list(r.json(), "cardParts")) if (!"Runs".equals(LspJson.str(p, "name")) && "button".equals(LspJson.str(p, "kind"))) sign = LspJson.str(p, "key");
			check(sign != null && !sign.endsWith(":button:1"), "the shop's sign is a button, after the run's: " + r.text());
			r = c.call("set_node3d", "node", "Table", "props", LspJson.obj("position", List.of(1, 0, 2)));
			check(!r.error && LspJson.num(r.json(), "unsavedChanges", 0) == 5, "the table moved (by its name): " + r.text());
			r = c.call("set_node3d", "node", "Junk", "props", LspJson.obj("visible", false));
			check(!r.error && Boolean.FALSE.equals(HzMcpTest.m(r.json()).get("kept")) && r.text().contains("made while the stack ran")
				&& LspJson.num(r.json(), "unsavedChanges", 0) == 5, "the run's node changed in the working copy, not kept: " + r.text());

			// reset: the run's node and button go, the changes are done again with the same ids
			r = c.call("reset_stack");
			check(!r.error && LspJson.list(r.json(), "changesKept").size() == 5 && !r.text().contains("changesLeftOut"), "kept: " + r.text());
			r = c.call("get_scene3d");
			Map<String, Map<String, Object>> ns = nodes(r.json());
			check(ns.containsKey(table) && ns.containsKey(ball) && ns.containsKey(fire) && ns.containsKey(shop), "the same keys again: " + ns.keySet() + " " + List.of(table, ball, fire, shop));
			check("Table".equals(LspJson.str(ns.get(table), "name")) && LspJson.list(ns.get(table), "position").equals(List.of(1L, 0L, 2L)), "the table where it was put: " + ns.get(table));
			for (Map<String, Object> n : ns.values()) check(!"Junk".equals(LspJson.str(n, "name")), "the run's node is gone");

			// a run takes ids again before the save: the file still gets the tools' ids
			r = c.call("run_script", "script", "create model3D \"Junk2\" from preset \"shape/box\"\ncreate button \"Runs2\"");
			check(!r.error, "another run: " + r.text());
			r = c.call("save_stack");
			check(!r.error && r.text().contains("make_model3d") && r.text().contains("set_node3d"), "saved the 3D changes: " + r.text());
		}

		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("open_stack", "path", scene.getPath());
			check(!r.error, "opened: " + r.text());
			r = c.call("get_scene3d");
			Map<String, Map<String, Object>> ns = nodes(r.json());
			check(ns.containsKey(table) && ns.containsKey(ball) && ns.containsKey(fire) && ns.containsKey(shop), "the file's nodes have the keys the tools gave: " + ns.keySet());
			check(LspJson.list(ns.get(table), "position").equals(List.of(1L, 0L, 2L)), "the table's place: " + ns.get(table));
			check("emitter3D".equalsIgnoreCase(LspJson.str(ns.get(fire), "kind")) || ns.get(fire).containsKey("emitter"), "the fire: " + ns.get(fire));
			boolean fireInBall = false;
			for (Object k : LspJson.list(ns.get(ball), "children")) if (fire.equals(LspJson.str(k, "key"))) fireInBall = true;
			check(fireInBall, "the fire is inside the ball: " + ns.get(ball));
			for (Map<String, Object> n : ns.values()) check(!String.valueOf(n.get("name")).startsWith("Junk"), "no run's node: " + n);
			r = c.call("get_card");
			check(r.text().contains("\"key\":\"" + sign + "\"") && !r.text().contains("Runs"), "the sign's button with its id, no run's button: " + r.text());
		}
		System.out.println("HzMcp3DSaveTest: all checks passed");
		System.exit(0);
	}
}
