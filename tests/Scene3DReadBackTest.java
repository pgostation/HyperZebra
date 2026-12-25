import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What a script reads back of the 3D (3D-BASIC-SPEC-ja.md): the imageData of a scene3D is the picture it draws (MetaCard's
 * imageData layout: 4 bytes a pixel, width x height of it), the triangles and vertices of a model made from OBJ text can be
 * read, and the foregroundColor / backgroundColor of a button or field read back as set (0-255).
 */
public class Scene3DReadBackTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror")) throw new AssertionError(expression + " → " + sim.posts.get(i));
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression);
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error")) throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-readback3d");
		Path folder = dir.resolve("ReadBack.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create scene3D \"View\"");
		msg(sim, "set the rect of scene3D \"View\" to 0,0,160,120");
		msg(sim, "set the backgroundColor of scene3D \"View\" to 255,0,0");
		msg(sim, "create model3D \"Box\" in scene3D \"View\"");
		check(fn(sim, "the number of bytes of the imageData of scene3D \"View\"").equals(String.valueOf(160 * 120 * 4)), "a scene3D's imageData: its picture, 4 bytes a pixel");
		check(fn(sim, "charToNum(byte 2 of the imageData of scene3D \"View\")").equals("255") && fn(sim, "charToNum(byte 3 of the imageData of scene3D \"View\")").equals("0"),
			"its corner: the red background (0, red, green, blue): " + fn(sim, "charToNum(byte 2 of the imageData of scene3D \"View\")"));
		// a model from OBJ text: its triangles and vertices
		msg(sim, "put \"v 0 0 0\" & return & \"v 1 0 0\" & return & \"v 0 1 0\" & return & \"v 0 0 1\" & return & \"f 1 3 2\" & return & \"f 1 2 4\" & return & \"f 1 4 3\" & return & \"f 2 3 4\" into tObj");
		msg(sim, "do \"create model3D from obj tObj in scene3D \" & quote & \"View\" & quote & return & \"put it into gObj\"");
		String id = fn(sim, "gObj");
		check(fn(sim, "the number of lines of the triangles of " + id).equals("4"), "an OBJ model's triangles: " + fn(sim, "the triangles of " + id));
		check(fn(sim, "the number of lines of the vertices of " + id).matches("[4-9]|1[0-2]"), "and its vertices: " + fn(sim, "the number of lines of the vertices of " + id));
		check(fn(sim, "line 1 of the triangles of " + id).matches("\\d+,\\d+,\\d+"), "as a script mesh writes them: " + fn(sim, "line 1 of the triangles of " + id));
		// the colours of a button and a field read back (MetaCard's foregroundColor / backgroundColor)
		msg(sim, "create button \"B\"");
		msg(sim, "create field \"F\"");
		msg(sim, "set the foregroundColor of button \"B\" to \"#FF8000\"");
		msg(sim, "set the backgroundColor of field \"F\" to \"10,20,30\"");
		msg(sim, "set the textColor of field \"F\" to \"40,50,60\"");
		check(fn(sim, "the foregroundColor of button \"B\"").equals("255,128,0") && fn(sim, "the foreColor of button \"B\"").equals("255,128,0"), "a button's foregroundColor: " + fn(sim, "the foregroundColor of button \"B\""));
		check(fn(sim, "the backgroundColor of field \"F\"").equals("10,20,30") && fn(sim, "the textColor of field \"F\"").equals("40,50,60"), "a field's background and text colours");
		System.out.println("Scene3DReadBackTest ok");
	}
}
