import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * The state-machine checks of the exports (STATE-MACHINE-SPEC-ja.md §9), HyperZebra's side: a stack (tests/data/states/) with
 * a card without a game (a button "Lamp") and a game card (stepRate 60: a sprite "Bug", a model3D "Cube", a template2D "Bat" in
 * a state), played by tests/data/states/steps.txt as the tweens are ({@link TweenExportCheck#play}); in Godot
 * tests/data/godot/tween.gd plays the same steps on the exported project (hz_states.gd). The order of exitState and enterState,
 * the states, their times read in the game's steps and the errors have to be the same.
 * OpenXTalk plays the steps up to the errors on the converted stack (StateExport): the card Plain, and the game card's times
 * read in its steps (SpriteExport's game loop moves the states' clock on by each step's 1/60 s).
 * <pre>
 * StatesExportCheck make &lt;stack folder.hzb&gt; [steps.txt]   (with the steps: for OpenXTalk, each step a handler of the stack's
 *     script, the card Game with its sprite "Bug" alone: no template2D, no 3D)
 * StatesExportCheck play &lt;stack folder.hzb&gt; &lt;steps.txt&gt; [card names…]
 * StatesExportCheck compare &lt;play output&gt; &lt;the other's output&gt; [oxt]   exit 1 when anything differs
 * StatesExportCheck steps &lt;steps.txt&gt; &lt;stack.oxtstack&gt; &lt;log.txt&gt;   the OpenXTalk script that plays the converted stack
 * </pre>
 * tools/godot/states.sh and tools/oxt-export/states-check.sh run them; GodotInteropTest too.
 */
public class StatesExportCheck {
	private static PlayerSim sim;

	public static void main(String[] a) throws Exception {
		switch (a[0]) {
			case "make": make(Path.of(a[1]), a.length > 2 ? Path.of(a[2]) : null); break;
			case "play": for (String l : TweenExportCheck.play(Path.of(a[1]), Path.of(a[2]), List.of(a).subList(3, a.length))) System.out.println(l); break;
			case "compare": {
				boolean oxt = a.length > 3 && a[3].equals("oxt");
				List<String> hz = Files.readAllLines(Path.of(a[1])), other = Files.readAllLines(Path.of(a[2]));
				if (oxt) { hz = noCurves(TweenExportCheck.asOxt(hz)); other = noCurves(TweenExportCheck.asOxt(other)); }
				List<String> bad = TweenExportCheck.compare(hz, other);
				bad.forEach(System.out::println);
				System.out.println(bad.isEmpty() ? "STATES SAME (" + TweenExportCheck.values(hz).size() + " values)" : "STATES DIFFER (" + bad.size() + ")");
				System.exit(bad.isEmpty() ? 0 : 1);
			}
			case "steps": System.out.println(TweenExportCheck.driver(Files.readAllLines(Path.of(a[1])), a[2], a[3], false)); break;
			default: throw new IllegalArgumentException(a[0]);
		}
		System.exit(0);
	}

	/** The values without the tweens' curves (a stack without tweens has none in OpenXTalk) */
	private static List<String> noCurves(List<String> lines) {
		List<String> out = new java.util.ArrayList<>();
		for (String l : lines) if (!l.startsWith("CURVE")) out.add(l);
		return out;
	}

	private static void msg(String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase(Locale.ROOT).contains("error")) throw new AssertionError(line + " → " + sim.posts.get(i));
	}
	static String script(String name) throws Exception {
		return Files.readString(Path.of(System.getProperty("hz.root", "."), "tests/data/states", name), StandardCharsets.UTF_8).stripTrailing();
	}

	/** Plain (a button "Lamp"), then Game of another background: a sprite, a model3D, a template2D in a state with its states
	 *  (with steps: for OpenXTalk, Game a card of its own without them, the steps handlers of the stack's script) */
	static void make(Path folder, Path steps) throws Exception {
		Path blank = Files.createTempDirectory("hz-states-blank").resolve("Blank.hzb");
		if (!PlayerSaving.newStack(blank.toFile(), 512, 342, null)) throw new AssertionError("no new stack");
		NavigationTest.copyDir(HzMigrate.unzipped(blank.toFile()).toPath(), folder);
		sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		msg("set the name of this card to \"Plain\"");
		msg("create card button \"Lamp\"");
		stack.curCard.setScript(script("plain.ht"));
		msg("doMenu \"New Background\"");
		CorePlayerTest.msg(sim, "set the editBkgnd to false");
		msg("set the name of this card to \"Game\"");
		if (steps == null) {
			msg("create sprite \"Bat\"");
			msg("set the states of sprite \"Bat\" to \"home,chase\"");
			msg("set the state of sprite \"Bat\" to \"home\"");
			msg("create template2D \"Bat\" from sprite \"Bat\"");
			msg("delete sprite \"Bat\"");
		}
		msg("create sprite \"Bug\"");
		msg("set the width of sprite \"Bug\" to 20");
		msg("set the height of sprite \"Bug\" to 20");
		// (saved in a state: what the export carries)
		msg("set the states of sprite \"Bug\" to \"walk,idle\"");
		msg("set the state of sprite \"Bug\" to \"idle\"");
		if (steps == null) {
			msg("create model3D \"Cube\"");
			msg("create camera3D \"Eye\"");
		}
		stack.curCard.setScript(script("game.ht"));
		msg("set the stepRate of this card to 60");
		stack.setScript(script("stack.ht") + (steps == null ? "" : TweenExportCheck.handlers(Files.readAllLines(steps))));
		msg("go card \"Plain\"");
		msg("choose browse tool");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		if (!stack.saveXML.saveStackNow()) throw new AssertionError("not saved");
		System.out.println("made " + folder);
	}
}
