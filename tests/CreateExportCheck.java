import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * The create checks of the Godot export (GODOT-INTEROP-SPEC-ja.md §5.5), HyperZebra's side: create tileset2D, tileLayer2D,
 * pictureLayer2D, template2D and sprite, duplicate sprite and spawn button, field and shape in a stack that has some of each
 * saved already, played by tests/data/create2d/steps.txt as the tweens are ({@link TweenExportCheck#play}); in Godot tests/data/godot/tween.gd plays the same steps on the exported
 * project. The ids, numbers, sizes and properties of what they make, it, and the errors have to be the same.
 * <pre>
 * CreateExportCheck make &lt;stack folder.hzb&gt;
 * CreateExportCheck play &lt;stack folder.hzb&gt; &lt;steps.txt&gt;
 * CreateExportCheck compare &lt;play output&gt; &lt;Godot's output&gt;   exit 1 when anything differs
 * </pre>
 * tools/godot/create2d.sh runs them, GodotInteropTest too.
 */
public class CreateExportCheck {
	private static PlayerSim sim;

	public static void main(String[] a) throws Exception {
		switch (a[0]) {
			case "make": make(Path.of(a[1])); break;
			case "play": for (String l : TweenExportCheck.play(Path.of(a[1]), Path.of(a[2]), List.of())) System.out.println(l); break;
			case "compare": {
				List<String> hz = Files.readAllLines(Path.of(a[1]));
				List<String> bad = TweenExportCheck.compare(hz, Files.readAllLines(Path.of(a[2])));
				bad.forEach(System.out::println);
				System.out.println(bad.isEmpty() ? "MADE THINGS SAME (" + TweenExportCheck.values(hz).size() + " values)" : "MADE THINGS DIFFER (" + bad.size() + ")");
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

	/** One and Two of one background, with a tileset, a template and layers saved in the stack, and the last ids given gone again
	 *  (a deleted sprite, a deleted template): what create makes counts on from them */
	static void make(Path folder) throws Exception {
		Path blank = Files.createTempDirectory("hz-create-blank").resolve("Blank.hzb");
		if (!PlayerSaving.newStack(blank.toFile(), 512, 342, null)) throw new AssertionError("no new stack");
		NavigationTest.copyDir(HzMigrate.unzipped(blank.toFile()).toPath(), folder);
		sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		BufferedImage tiles = new BufferedImage(128, 32, BufferedImage.TYPE_INT_ARGB), slime = new BufferedImage(24, 18, BufferedImage.TYPE_INT_ARGB);
		for (int x = 0; x < 128; x++) for (int y = 0; y < 32; y++) tiles.setRGB(x, y, 0xFF000000 | x * 40503);
		for (int x = 0; x < 24; x++) for (int y = 0; y < 18; y++) slime.setRGB(x, y, 0xFF30A040);
		MediaImport.addIcon(stack.rsrc, "Tiles", tiles, 5000);
		MediaImport.addIcon(stack.rsrc, "Slime", slime, 5001);
		Walk2DExportCheck.clip(stack, "walk", 5200);
		SpriteLayer.forget(stack);
		msgs("set the name of this card to \"One\"", "create card button \"B\"",
			"create tileset2D \"Kept\" from picture \"Tiles\" with size 16,16", "set the solid of tile 1 of tileset2D \"Kept\" to true",
			"create tileLayer2D \"Old\" with tileset2D \"Kept\" size 3,2", "create pictureLayer2D \"Far\" from picture \"Tiles\"",
			"create sprite \"Old\"", "create bkgnd sprite \"Shared\"",
			"create sprite \"M\" from icon \"Slime\"", "set the group of sprite \"M\" to \"slimes\"", "set the depth of sprite \"M\" to 3",
			"set the script of sprite \"M\" to \"on hop\" & return & \"send \" & quote & \"hopped\" & quote & \" to me\" & return & \"end hop\"",
			"create template2D \"Saved\" from sprite \"M\"", "delete sprite \"M\"",
			"create sprite \"N\"", "create template2D \"Was\" from sprite \"N\"", "delete sprite \"N\"", "delete template2D \"Was\"",
			"doMenu \"New Card\"", "set the name of this card to \"Two\"", "set the stepRate of this card to 60",
			"doMenu \"New Card\"", "set the name of this card to \"Three\"");
		// (the parts spawn copies: a button with a script, a pop-up with its lines, a field, a background's, a shape)
		msgs("create card button \"Coin\"", "set the rect of card button \"Coin\" to 20,30,120,54", "set the style of card button \"Coin\" to roundRect",
			"set the textSize of card button \"Coin\" to 18", "set the textStyle of card button \"Coin\" to bold", "set the icon of card button \"Coin\" to 5001",
			"set the script of card button \"Coin\" to \"on mouseUp\" & return & \"send \" & quote & \"pressed\" & quote & \" to me\" & return & \"end mouseUp\"",
			"create card button \"Pop\"", "set the style of card button \"Pop\" to popup", "put \"one\" & return & \"two\" & return & \"three\" into card button \"Pop\"",
			"select line 2 of card button \"Pop\"",
			"create card field \"Bubble\"", "set the rect of card field \"Bubble\" to 200,20,300,60", "set the style of card field \"Bubble\" to shadow",
			"set the textAlign of card field \"Bubble\" to center", "set the lockText of card field \"Bubble\" to true", "put \"Hello\" & return & \"there\" into card field \"Bubble\"",
			// (a button and a sprite whose own handlers delete them and go on)
			"create card button \"Once\"", "set the rect of card button \"Once\" to 20,300,60,320",
			"set the script of card button \"Once\" to \"on mouseUp\" & return & \"delete card button id (the id of me)\" & return & \"wait 3 ticks\" & return & \"send pressed to this card\" & return & \"end mouseUp\"",
			"create sprite \"Own\"", "set the script of sprite \"Own\" to \"on hop\" & return & \"delete me\" & return & \"wait 3 ticks\" & return & \"send pressed to this card\" & return & \"end hop\"",
			"create bkgnd field \"Note\"", "put \"Three's own\" into bkgnd field \"Note\"",
			"create shape \"Disc\"", "set the kind of card shape \"Disc\" to ellipse", "set the fill of card shape \"Disc\" to 10,200,30",
			"set the strokeWidth of card shape \"Disc\" to 5", "set the rect of card shape \"Disc\" to 300,200,340,260");
		stack.setScript(Files.readString(Path.of(System.getProperty("hz.root", "."), "tests/data/create2d/stack.ht"), StandardCharsets.UTF_8).stripTrailing());
		msgs("go card \"One\"", "choose browse tool");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		if (!stack.saveXML.saveStackNow()) throw new AssertionError("not saved");
		System.out.println("made " + folder);
	}
}
