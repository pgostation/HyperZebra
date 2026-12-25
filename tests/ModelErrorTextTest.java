import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A model file that cannot be read says why in HyperZebra's language (3D-BASIC-SPEC-ja.md §6.2): the readers' messages
 * (ModelError) are translated where they are shown, their values in place; English stays English.
 */
public class ModelErrorTextTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String errorOf(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line + ": " + sim.posts.subList(before, sim.posts.size()));
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-model-error");
		// a GLB of glTF version 1
		byte[] glb = new byte[20];
		java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(glb).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		b.putInt(0x46546C67).putInt(1).putInt(20);
		Path old = dir.resolve("old.glb");
		Files.write(old, glb);
		Path obj = dir.resolve("empty.obj");
		Files.writeString(obj, "v 0 0 0\n");

		Path folder = dir.resolve("J.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString(), "ja");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String e = errorOf(sim, "create model3D \"Old\" from file \"" + old + "\"");
		check(e.contains("読めるのは glTF 2.0 のファイルだけです(これはバージョン 1)"), "the reader's message in Japanese, its value in place: " + e);
		e = errorOf(sim, "create model3D \"Empty\" from file \"" + obj + "\"");
		check(e.contains("OBJ ファイルに面がありません"), "an OBJ's: " + e);

		check(new ModelError("Only glTF 2.0 files can be read (this is version {0})", 1).getMessage()
			.equals("Only glTF 2.0 files can be read (this is version 1)"), "getMessage stays English");
		System.out.println("ModelErrorTextTest ok");
	}
}
