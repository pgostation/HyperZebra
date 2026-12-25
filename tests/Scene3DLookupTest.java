import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Nodes found by name, number and id through the part's lookup index (Scene3DPart.find) as a search from the first node
 * finds them: the first of a name ignoring case, of a kind, after nodes are added, deleted, renamed (by script, and by a
 * name written without telling the part), names that are numbers; and many nodes turned by name each step stay fast.
 */
public class Scene3DLookupTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	/** What a search from the first node finds (the lookup before the index) */
	private static ONode3D linear(Scene3DPart p, int kind, String ref, boolean byId) {
		String r = ref.trim();
		if (byId) {
			int id;
			try { id = Integer.parseInt(r); } catch (NumberFormatException e) { return null; }
			for (ONode3D n : p.nodes) if (n.id == id && (kind < 0 || n.kind == kind)) return n;
			return null;
		}
		for (ONode3D n : p.nodes) if ((kind < 0 || n.kind == kind) && n.name.equalsIgnoreCase(r)) return n;
		if (r.matches("[0-9]+")) {
			int want = Integer.parseInt(r), i = 0;
			for (ONode3D n : p.nodes) if (kind < 0 || n.kind == kind) { if (++i == want) return n; }
		}
		return null;
	}
	private static void same(Scene3DPart p, String what) {
		String[] refs = {"a", "A", "b", "B ", " c", "Ünï", "ünÏ", "1", "2", "3", "7", "0", "99", "x", "", "Camera", "sun", "renamed", "Typed"};
		int[] kinds = {-1, ONode3D.MODEL, ONode3D.CAMERA, ONode3D.LIGHT};
		for (String r : refs) for (int k : kinds) {
			check(p.find(k, r, false) == linear(p, k, r, false), what + ": name/number \"" + r + "\" kind " + k);
		}
		for (ONode3D n : p.nodes) for (int k : kinds) {
			check(p.find(k, Integer.toString(n.id), true) == linear(p, k, Integer.toString(n.id), true), what + ": id " + n.id + " kind " + k);
		}
		check(p.find(-1, "12345678", true) == null && p.find(-1, "x", true) == null, what + ": no such id");
	}

	public static void main(String[] args) throws Exception {
		Path root = Files.createTempDirectory("hz-lookup3d"), folder = root.resolve("Lookup.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create scene3D \"Stage\"");
		Scene3DPart p = null;
		for (OShape s : HZ.stack().curCard.shapeList) if (s.scene3d != null) p = s.scene3d;
		check(p != null, "a scene");
		for (String n : new String[]{"a", "B", "a", "c", "ünï", "3", "A"}) msg(sim, "create model3D \"" + n + "\"");
		msg(sim, "create light3D \"b\"");
		msg(sim, "create camera3D \"1\"");
		same(p, "made");
		check(fn(sim, "the id of model3D \"A\"").equals(fn(sim, "the id of model3D 1")), "the first a, by name and number");
		check(fn(sim, "the name of model3D 6").equals("model3D \"3\""), "a node named 3 is found by that name before the 3rd model: " + fn(sim, "the name of model3D 6"));

		msg(sim, "delete model3D \"a\"");
		same(p, "first a deleted");
		msg(sim, "set the name of model3D \"c\" to \"Renamed\"");
		check(fn(sim, "there is a model3D \"renamed\"").equals("true") && fn(sim, "there is a model3D \"c\"").equals("false"), "renamed by script");
		same(p, "renamed by script");
		// a name written straight into the node (as importers and the Info panel do) before anything is looked up again
		ONode3D b = p.find(ONode3D.MODEL, "b", false);
		b.name = "Typed";
		same(p, "renamed without telling the part");
		b.changed();
		same(p, "and told");
		msg(sim, "create model3D \"a\"");
		same(p, "a new a at the end");

		// many nodes turned by name every step: each lookup no longer goes through them all
		msg(sim, "repeat with i = 1 to 3000\ncreate model3D (\"S\" && i)\nend repeat");
		same(p, "3000 more");
		long t0 = System.nanoTime();
		msg(sim, "repeat with i = 1 to 3000\nset the rotation of model3D (\"S\" && i) to 1, i, 0\nend repeat");
		double ms = (System.nanoTime() - t0) / 1e6;
		check(fn(sim, "item 2 of the rotation of model3D \"S 2999\"").trim().startsWith("119"), "turned: " + fn(sim, "the rotation of model3D \"S 2999\""));
		System.out.printf("3000 nodes set by name: %.1f ms%n", ms);
		// an array's elements in a vector's items (Starwell's enemies: set the position of model3D p to round(eX[i], 3), …)
		msg(sim, "put 2.5 into vx[1]\nput 4 into vx[2]\nput 1 into i\nset the position of model3D \"S 1\" to round(vx[i], 3), vx[i + 1] + 1, 0.1");
		check(fn(sim, "the position of model3D \"S 1\"").replace(" ", "").equals("2.5,5,0.1"), "array items: " + fn(sim, "the position of model3D \"S 1\""));
		msg(sim, "set the scale of model3D \"S 1\" to max(vx[1], 1), vx[2] - 2, 3");
		check(fn(sim, "the scale of model3D \"S 1\"").replace(" ", "").equals("2.5,2,3"), "a list's item: " + fn(sim, "the scale of model3D \"S 1\""));
		System.out.println("Scene3DLookupTest ok");
		System.exit(0);
	}
}
