import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Files a script names by a relative path in a packed stack (3D-BASIC-SPEC-ja.md §6.1, §13.5): the path is inside the stack,
 * the same as when the stack is a folder. A texture's picture is read as the stack's other pictures are, so the player that
 * reads the .hzb as it is (the browser) finds it; a model's file is read from the folder the stack is worked on in (hz mcp's
 * unpacked folder, the desktop's working folder). Before, both looked under the .hzb's own path, where there is no file:
 * Prism Isles' sliding puzzle worked as a folder and failed as a .hzb and on the web ("A texture is image data, a file …").
 */
public class PackedStackFiles3DTest {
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
			if (sim.posts.get(i).toLowerCase().contains("error")) throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-packed3d");
		Path folder = dir.resolve("Files");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		// the stack's own files: a picture and an OBJ model
		Files.createDirectories(folder.resolve("pictures"));
		BufferedImage im = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) im.setRGB(x, y, (x + y) % 2 == 0 ? 0xE04040 : 0x4040E0);
		javax.imageio.ImageIO.write(im, "png", folder.resolve("pictures").resolve("tile.png").toFile());
		Files.createDirectories(folder.resolve("models"));
		Files.writeString(folder.resolve("models").resolve("tri.obj"), "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n");
		// packed: one .hzb ZIP
		Path hzb = dir.resolve("Files.hzb");
		try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(hzb)); java.util.stream.Stream<Path> w = Files.walk(folder)) {
			for (Path p : (Iterable<Path>) w::iterator) {
				if (Files.isDirectory(p)) continue;
				z.putNextEntry(new java.util.zip.ZipEntry(folder.relativize(p).toString().replace('\\', '/')));
				z.write(Files.readAllBytes(p)); z.closeEntry();
			}
		}

		// the player reading the .hzb as it is (the browser): the texture's picture inside the stack
		PlayerSim sim = PlayerSim.open(hzb.toString());
		check(HeadlessStacks.sourceOf(HZ.stack()) != null, "read from the .hzb as it is");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create model3D \"Tile\"");
		msg(sim, "set the texture of model3D \"Tile\" to \"pictures/tile.png\"");
		String t = fn(sim, "the texture of model3D \"Tile\"");
		check(t.matches("assets/3d/[0-9a-f]{64}\\.png"), "the picture inside the .hzb became the texture: " + t);
		// a path that leaves the stack is not read from it
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "set the texture of model3D \"Tile\" to \"../Files/pictures/tile.png\"");
		check(String.join("\n", sim.posts.subList(before, sim.posts.size())).toLowerCase().contains("error"), "../ is not inside the stack");

		// hz mcp: the .hzb opened as its unpacked folder; the model's file and the texture inside the stack
		HeadlessStacks.unpack = true;
		PlayerSim sim2 = PlayerSim.open(hzb.toString());
		check(HZ.stack().file.getAbsolutePath().contains("_unpacked"), "opened unpacked: " + HZ.stack().file);
		CorePlayerTest.msg(sim2, "doMenu \"New Card\"");
		msg(sim2, "create model3D \"Tri\"");
		msg(sim2, "set the file of model3D \"Tri\" to \"models/tri.obj\"");
		String a = fn(sim2, "the asset of model3D \"Tri\"");
		check(a.matches("assets/3d/[0-9a-f]{64}\\.glb"), "the OBJ inside the .hzb became the model: " + a);
		msg(sim2, "create model3D \"Tile\"");
		msg(sim2, "set the texture of model3D \"Tile\" to \"pictures/tile.png\"");
		check(fn(sim2, "the texture of model3D \"Tile\"").matches("assets/3d/[0-9a-f]{64}\\.png"), "texture unpacked");
		HeadlessStacks.unpack = false;
		System.out.println("PackedStackFiles3DTest ok");
		System.exit(0);
	}
}
