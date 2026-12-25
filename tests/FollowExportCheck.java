import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * The follow-camera checks of the Godot export (FOLLOW-CAMERA-3D-SPEC-ja.md §10), HyperZebra's side: a card with a floor, a
 * boy, a post, a wall and two cameras, played by tests/data/follow3d/steps.txt as the tweens are ({@link TweenExportCheck#play});
 * in Godot tests/data/godot/tween.gd plays the same steps on the exported project (hz_follow3d.gd). The boy moves by the card's
 * stepFrame, the same at each step in both, and the camera's place and turn at each of those steps have to be the same.
 * <pre>
 * FollowExportCheck make &lt;stack folder.hzb&gt;
 * FollowExportCheck play &lt;stack folder.hzb&gt; &lt;steps.txt&gt;
 * FollowExportCheck compare &lt;play output&gt; &lt;Godot's output&gt;   exit 1 when anything differs
 * </pre>
 * tools/godot/follow3d.sh runs them, GodotInteropTest too.
 */
public class FollowExportCheck {
	private static PlayerSim sim;

	public static void main(String[] a) throws Exception {
		switch (a[0]) {
			case "make": make(Path.of(a[1])); break;
			case "play": for (String l : TweenExportCheck.play(Path.of(a[1]), Path.of(a[2]), List.of())) System.out.println(l); break;
			case "compare": {
				List<String> hz = Files.readAllLines(Path.of(a[1]));
				List<String> bad = TweenExportCheck.compare(hz, Files.readAllLines(Path.of(a[2])));
				bad.forEach(System.out::println);
				System.out.println(bad.isEmpty() ? "FOLLOWS SAME (" + TweenExportCheck.values(hz).size() + " values)" : "FOLLOWS DIFFER (" + bad.size() + ")");
				System.exit(bad.isEmpty() ? 0 : 1);
			}
			default: throw new IllegalArgumentException(a[0]);
		}
		System.exit(0);
	}

	private static void msg(String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase(Locale.ROOT).contains("error")) throw new AssertionError(line + " → " + sim.posts.get(i));
	}
	private static void msgs(String... lines) { for (String l : lines) msg(l); }
	private static String script(String name) throws Exception {
		return Files.readString(Path.of(System.getProperty("hz.root", "."), "tests/data/follow3d", name), StandardCharsets.UTF_8).stripTrailing();
	}
	private static void box(String name, String size, String at) {
		msgs("create model3D \"" + name + "\"", "set the primitive of model3D \"" + name + "\" to \"box " + size + "\"",
			"set the position of model3D \"" + name + "\" to " + at);
	}

	/** One card: a floor, the boy, a post beside his way, a wall behind the camera, the camera that follows and one that does not */
	static void make(Path folder) throws Exception {
		Path blank = Files.createTempDirectory("hz-follow-blank").resolve("Blank.hzb");
		if (!PlayerSaving.newStack(blank.toFile(), 512, 342, null)) throw new AssertionError("no new stack");
		NavigationTest.copyDir(HzMigrate.unzipped(blank.toFile()).toPath(), folder);
		sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		msg("set the name of this card to \"Follow\"");
		box("Floor", "20,0.2,20", "0,-0.1,0");
		box("Boy", "0.5,1.6,0.5", "0,0.8,0");
		box("Post", "0.4,2,0.4", "6,1,-2");
		box("Wall", "8,4,0.4", "0,2,3.5");
		msgs("set the rotation of model3D \"Boy\" to 0,180,0", "create camera3D \"Eye\"", "create camera3D \"Side\"",
			"set the view of camera3D \"Side\" to 4,2.5,4,-20,45,0,60", "set the camera of this card to \"Eye\"",
			"set the followTarget of camera3D \"Eye\" to \"Boy\"", "set the stepRate of this card to 60");
		stack.curCard.setScript(script("card.ht"));
		stack.setScript(script("stack.ht"));
		msg("choose browse tool");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		if (!stack.saveXML.saveStackNow()) throw new AssertionError("not saved");
		System.out.println("made " + folder);
	}
}
