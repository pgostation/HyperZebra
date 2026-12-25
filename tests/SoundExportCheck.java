import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * The sound channels of the Godot export (SOUND-MIXER-SPEC-ja.md §16), HyperZebra's side: a stack with three sounds and a 3D
 * node, played by tests/data/mixer/steps.txt as the tweens are ({@link TweenExportCheck#play}); in Godot
 * tests/data/godot/tween.gd plays the same steps on the exported project. What plays on each channel, the results, the values
 * and the errors have to be the same (how it sounds: tools/godot/mixer.sh sound).
 * <pre>
 * SoundExportCheck make &lt;stack folder.hzb&gt; [flat]   (flat: without the 3D nodes, for OpenXTalk)
 * SoundExportCheck play &lt;stack folder.hzb&gt; &lt;steps.txt&gt;
 * SoundExportCheck compare &lt;play output&gt; &lt;Godot's output&gt;   exit 1 when anything differs
 * SoundExportCheck oxt &lt;stack.oxtstack&gt; &lt;log.txt&gt;   the OpenXTalk script that looks whether each script of the converted stack compiles
 * </pre>
 * tools/godot/mixer.sh runs them; GodotInteropTest too; tools/oxt-export/mixer-check.sh the last one.
 */
public class SoundExportCheck {
	private static PlayerSim sim;

	public static void main(String[] a) throws Exception {
		switch (a[0]) {
			case "make": make(Path.of(a[1]), a.length == 2); break;
			case "play": for (String l : TweenExportCheck.play(Path.of(a[1]), Path.of(a[2]), List.of())) System.out.println(l); break;
			case "compare": {
				List<String> hz = Files.readAllLines(Path.of(a[1]));
				List<String> bad = TweenExportCheck.compare(hz, Files.readAllLines(Path.of(a[2])));
				bad.forEach(System.out::println);
				System.out.println(bad.isEmpty() ? "CHANNELS SAME (" + TweenExportCheck.values(hz).size() + " values)" : "CHANNELS DIFFER (" + bad.size() + ")");
				System.exit(bad.isEmpty() ? 0 : 1);
			}
			case "oxt": System.out.println(compiles(a[1], a[2])); break;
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

	/** Each script of the converted stack set again in OpenXTalk: the result tells why one does not compile */
	private static String compiles(String stack, String log) {
		return "script \"hzMixerCheck\"\non startup\n  try\n    go stack \"" + stack + "\"\n    wait 100 milliseconds with messages\n"
			+ "    hzCompiles the long id of this stack\n    repeat with c = 1 to the number of cards\n      hzCompiles the long id of card c\n"
			+ "      repeat with k = 1 to the number of controls of card c\n        hzCompiles the long id of control k of card c\n      end repeat\n    end repeat\n"
			+ "    hzLog \"END\"\n  catch tError\n    hzLog \"ERROR \" & tError\n  end try\n  quit 0\nend startup\n"
			+ "on hzCompiles pObject\n  put the script of pObject into tScript\n  if tScript is empty then exit hzCompiles\n  set the script of pObject to tScript\n"
			+ "  put the result into tWhy\n  if tWhy is empty then hzLog \"compiles \" & the number of lines of tScript & \" lines: \" & pObject\n"
			+ "  else hzLog \"ERROR does not compile: \" & pObject & \": \" & tWhy\nend hzCompiles\n"
			+ "on hzLog pText\n  put pText & return after URL \"file:" + log + "\"\nend hzLog";
	}

	static void make(Path folder, boolean nodes) throws Exception {
		Path blank = Files.createTempDirectory("hz-mixer-blank").resolve("Blank.hzb");
		if (!PlayerSaving.newStack(blank.toFile(), 512, 342, null)) throw new AssertionError("no new stack");
		NavigationTest.copyDir(HzMigrate.unzipped(blank.toFile()).toPath(), folder);
		sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		msg("set the name of this card to \"Room\"");
		SoundChannelTest.sound(9001, "Coin", 1);
		SoundChannelTest.sound(9002, "Cave", 2);
		SoundChannelTest.sound(9003, "Field", 3);
		if (nodes) {
			msg("create model3D \"Crate\"");
			msg("set the mesh of model3D \"Crate\" to \"box\"");
			msg("create camera3D \"Eye\"");
		}
		msg("set the stepRate of this card to 60");
		stack.setScript(Files.readString(Path.of(System.getProperty("hz.root", "."), "tests/data/mixer/stack.ht"), StandardCharsets.UTF_8).stripTrailing());
		msg("choose browse tool");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		if (!stack.saveXML.saveStackNow()) throw new AssertionError("not saved");
		System.out.println("made " + folder);
	}
}
