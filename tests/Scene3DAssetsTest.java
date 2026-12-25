import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Housekeeping of a stack's 3D files (3D-BASIC-SPEC-ja.md §6.1): a model file or texture no model uses any more is removed at
 * a save - not in the session that used it (undo, the clipboard), but at a save of a later one; files in use and files of
 * other names stay. Copy Card / Paste Card into another stack brings the card's 3D files. A deleted node's id is never given
 * again, also after the stack is saved and opened again.
 */
public class Scene3DAssetsTest {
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
	private static void save() {
		OStack st = HZ.stack();
		st.changed = true;
		check(st.saveXML != null ? st.saveXML.saveStackNow() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
	}

	/**
	 * A model file not found is asked for again: a stack being opened asked before its file was readable (a saved material3D
	 * override of a template's model wants its slot names while the XML is read, the stack's file still its bundle folder),
	 * and the miss was kept, so the desktop never drew those models (3D Feature Lab's gems after a save)
	 */
	private static void missingNotKept(Path glb) throws Exception {
		Path folder = Files.createTempDirectory("hz-assets3d-missing");
		OStack st = new OStack(null);
		st.file = folder.resolve("_stack.xml").toFile();
		String name = Scene3DAssets.FOLDER + "late.glb";
		check(Scene3DAssets.model(st, name) == null, "no model while the file is not there");
		check(Scene3DAssets.problem(st, name) != null && Scene3DAssets.problem(st, name).contains("missing"), "and the reason says so");
		Files.createDirectories(folder.resolve(Scene3DAssets.FOLDER));
		Files.copy(glb, folder.resolve(name));
		check(Scene3DAssets.model(st, name) != null, "the model once the file is there (the miss was not kept)");
		check(Scene3DAssets.problem(st, name) == null, "and no reason left");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-assets3d");
		GltfTest.Made made = GltfTest.model(null, null);
		Path glbA = dir.resolve("a.glb"), glbB = dir.resolve("b.glb");
		Files.write(glbA, GltfTest.glb(made.json, made.bin));
		Files.write(glbB, GltfAnimationTest.model());
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, 0xff00ff00);
		Path png = dir.resolve("t.png");
		javax.imageio.ImageIO.write(img, "png", png.toFile());

		Path folder = dir.resolve("Assets.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "create model3D \"A\" from file \"" + glbA + "\"");
		msg(sim, "create model3D \"B\" from file \"" + glbB + "\"");
		msg(sim, "create model3D \"Tex\"");
		msg(sim, "set the texture of model3D \"Tex\" to \"" + png + "\"");
		String a = fn(sim, "the asset of model3D \"A\""), b = fn(sim, "the asset of model3D \"B\""), t = fn(sim, "the texture of model3D \"Tex\"");
		Files.writeString(folder.resolve("assets/3d/notes.txt"), "the author's own file");
		check(Files.isRegularFile(folder.resolve(a)) && Files.isRegularFile(folder.resolve(b)) && Files.isRegularFile(folder.resolve(t)), "three files kept");

		// create … from asset: another model on the file the stack already keeps (no new copy; works in a packed .hzb too)
		long kept;
		try (var s = Files.list(folder.resolve("assets/3d"))) { kept = s.count(); }
		msg(sim, "put the asset of model3D \"B\" into k");
		msg(sim, "create model3D \"B2\" from asset k");
		check(fn(sim, "the asset of model3D \"B2\"").equals(b), "from asset: the same kept file: " + fn(sim, "the asset of model3D \"B2\""));
		check(fn(sim, "the modelProblem of model3D \"B2\"").isEmpty() && fn(sim, "the animations of model3D \"B2\"").contains("Slide"), "from asset: the model reads");
		try (var s = Files.list(folder.resolve("assets/3d"))) { check(s.count() == kept, "from asset: no new file"); }
		msg(sim, "delete model3D \"B2\"");

		// node ids are not given again
		String idA = fn(sim, "the id of model3D \"Tex\"");
		msg(sim, "delete model3D \"Tex\"");
		msg(sim, "create model3D \"Next\"");
		check(Integer.parseInt(fn(sim, "the id of model3D \"Next\"")) > Integer.parseInt(idA), "a deleted node's id is not given again");
		msg(sim, "delete model3D \"Next\"");
		String gone = fn(sim, "the id of this card"); // (any reply: the delete ran)

		// a model deleted in this session: its file stays at a save (undo could bring the model back)
		msg(sim, "delete model3D \"A\"");
		save();
		check(Files.isRegularFile(folder.resolve(a)) && Files.isRegularFile(folder.resolve(t)), "used in this session: kept at its save");

		// a later session: what no model uses goes at its save; what one uses and other files stay
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + card);
		msg(sim, "create model3D \"Again\"");
		int last = Integer.parseInt(fn(sim, "the id of model3D \"Again\""));
		check(last > Integer.parseInt(idA) + 1, "ids not given again after the stack was opened again: " + last);
		save();
		check(!Files.exists(folder.resolve(a)) && !Files.exists(folder.resolve(t)), "no model uses them: removed at a later session's save");
		check(Files.isRegularFile(folder.resolve(b)), "the model still using its file keeps it");
		check(Files.isRegularFile(folder.resolve("assets/3d/notes.txt")), "a file of another name is left alone");

		// Copy Card into another stack: the 3D files come along
		CorePlayerTest.msg(sim, "doMenu \"Copy Card\"");
		Path other = dir.resolve("Other.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), other);
		sim = PlayerSim.open(other.toString());
		CorePlayerTest.msg(sim, "doMenu \"Paste Card\"");
		check(Files.isRegularFile(other.resolve(b)), "the pasted card's model file is in the other stack: " + b);
		check(fn(sim, "the modelProblem of model3D \"B\"").isEmpty() && fn(sim, "the animations of model3D \"B\"").contains("Slide"), "and the model reads from it");
		missingNotKept(glbA);
		System.out.println("Scene3DAssetsTest ok");
	}
}
