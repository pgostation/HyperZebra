import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The author's tools for sound channels (SOUND-MIXER-SPEC-ja.md §9, stage 3). The stats line says how many sounds there are,
 * and the Game Monitor's list and its TSV each channel's volume and what plays on it. How loud a channel is: the mixer
 * measures it while the monitor is open, and what is heard is the same to the sample with and without. The script check: a
 * sound begun again at every step, a value of a channel nothing plays on; and what is right is not reported.
 */
public class SoundToolsTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void is(String got, String want, String what) { SoundChannelTest.is(got, want, what); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-sound-tools");
		Path folder = dir.resolve("Channels.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		SoundChannelTest.sound(9001, "Coin", 1);
		SoundChannelTest.sound(9002, "Cave", 2);
		listed(sim);
		everyStep();
		names(sim);
		loudness();
		System.out.println("SoundToolsTest: OK");
		System.exit(0);
	}

	/** The line over the card and the monitor's list */
	private static void listed(PlayerSim sim) throws Exception {
		OCard cd = HZ.stack().curCard;
		check(!GameStats.line(cd).contains("sounds") && SoundChannels.shown().isEmpty(), "nothing yet: " + GameStats.line(cd));
		check(GameStats.tsv(cd).contains("\nsounds\t0\n") && !GameStats.tsv(cd).contains("sound channel"), "nor in the TSV");
		SoundChannelTest.msg(sim, "play \"Cave\" on soundChannel \"Music\" looping");
		SoundChannelTest.msg(sim, "set the volume of soundChannel \"Music\" to 35.5");
		SoundChannelTest.msg(sim, "play \"Coin\" on soundChannel \"Effects\"");
		SoundChannelTest.msg(sim, "play \"Cave\" on soundChannel \"Effects\"");
		SoundChannelTest.msg(sim, "set the muted of soundChannel \"Voice\" to true");
		SoundChannelTest.msg(sim, "play \"Coin\"");
		check(GameStats.line(cd).endsWith("  sounds 4"), "the line: " + GameStats.line(cd));
		String tsv = GameStats.tsv(cd);
		check(tsv.contains("\nsound channel\tvolume\tmuted\tsounds\tplaying\nMusic\t35.5\tfalse\t1\tCave\nEffects\t100\tfalse\t2\tCoin, Cave\nVoice\t100\ttrue\t0\t\n1\t100\tfalse\t1\tCoin\n\nfps\t")
			&& tsv.contains("\nsounds\t4\n"), "the TSV: " + tsv);
		check(SoundChannels.shown().stream().allMatch(s -> s.loudest() < 0), "how loud: not known in the player");
		SoundChannels.close();
		UiHost.get().stopAllSounds();
		check(SoundChannels.shown().isEmpty() && !GameStats.line(cd).contains("sounds"), "the stack closed: none");
	}

	// ------------------------------------------------------------------ the script check

	private static List<String> lint(ScriptLint.Names names, String... lines) {
		List<String> said = new ArrayList<>();
		ScriptLint.check(new ArrayList<>(List.of(lines)), names, (line, warning, message, args) -> {
			check(warning, "a warning: " + message);
			said.add(line + " " + International.format(message, args));
		});
		return said;
	}

	/** play … on soundChannel in stepFrame */
	private static void everyStep() {
		String play = "play \"Engine\" on soundChannel \"Effects\"", again = " play here starts the sound again at every step. Play it once, when something happens (mouseDown, a touch), or looping";
		is(lint(new ScriptLint.Names(), "on stepFrame dt", play, "end stepFrame").toString(), "[1" + again + "]", "each step");
		is(lint(new ScriptLint.Names(), "on stepFrame dt", "if x then", "beep", "end if", "switch y", "case 1", "beep", "end switch", "play \"Cave\" at model3D \"Falls\" on soundChannel \"Ambient\"", "end stepFrame").toString(), "[8" + again + "]", "after what not every step does");
		for (String[] right : new String[][]{
			{"on stepFrame dt", "if x then " + play, "end stepFrame"},
			{"on stepFrame dt", "if x then", play, "end if", "end stepFrame"},
			{"on stepFrame dt", "switch y", "case 1", play, "break", "end switch", "end stepFrame"},
			{"on stepFrame dt", "repeat with i = 1 to the number of lines of q", play, "end repeat", "end stepFrame"},
			{"on stepFrame dt", "if x then exit stepFrame", play, "end stepFrame"},
			{"on stepFrame dt", play + " looping", "end stepFrame"},
			{"on stepFrame dt", "play stop on soundChannel \"Effects\"", "end stepFrame"},
			{"on mouseDown", play, "end mouseDown"},
			{"on stepFrame dt", "beep", "end stepFrame", "on mouseDown", play, "end mouseDown"}})
			check(lint(new ScriptLint.Names(), right).isEmpty(), String.join(" / ", right) + " → " + lint(new ScriptLint.Names(), right));
	}

	/** A value of a channel no script plays on */
	private static void names(PlayerSim sim) throws Exception {
		OStack st = HZ.stack();
		OCard cd = st.curCard;
		String set = "set the volume of soundChannel \"Musik\" to 40", nothing = " No script of this stack plays on soundChannel “Musik”: setting its ";
		cd.setScript("on mouseUp\nplay \"Cave\" on soundChannel \"Music\" looping\nend mouseUp");
		is(lint(named(st), "on openStack", set, "tween the reverbSize of soundChannel \"Musik\" to 40 in 1 second", "end openStack").toString(),
			"[1" + nothing + "volume changes nothing. Check the name, 2" + nothing + "reverbSize changes nothing. Check the name]", "a name written wrong");
		for (String right : new String[]{"set the volume of soundChannel \"MUSIC\" to 40", "set the volume of soundChannel 2 to 40", "set the volume of soundChannel \"2\" to 40", "set the volume of soundChannel c to 40",
				"set the volume of soundChannel \"Mus\" & c to 40", "put the volume of soundChannel \"Musik\"", "play stop on soundChannel \"Musik\""})
			check(lint(named(st), "on openStack", right, "end openStack").isEmpty(), right + " → " + lint(named(st), "on openStack", right, "end openStack"));
		check(lint(new ScriptLint.Names(), "on openStack", set, "end openStack").isEmpty(), "a script of no stack: nothing is known");
		check(lint(null, "on openStack", set, "end openStack").isEmpty(), "nor here");
		// played on in this very script, in a sprite's, by the soundChannel; by a name that is only known as it runs
		for (String played : new String[]{"play \"Coin\" on soundChannel \"Musik\" with fade 2 seconds", "play \"Coin\" at model3D \"Falls\" on soundChannel \"musik\"", "set the soundChannel to \"Musik\"", "set soundChannel to \"Musik\"",
				"play \"Coin\" on soundChannel c", "play \"Coin\" on soundChannel (\"Mu\" & c)", "play \"Coin\" on soundChannel \"Mu\" & c", "set the soundChannel to c", "do \"play Coin on soundChannel\" && c"})
			check(lint(named(st), "on openStack", set, played, "end openStack").isEmpty(), played + " → " + lint(named(st), "on openStack", set, played, "end openStack"));
		for (String not : new String[]{"play stop on soundChannel \"Musik\"", "if x then play stop on soundChannel \"Musik\" with fade 1 second", "set the soundChannel to 2", "put the soundChannel into c", "-- play \"Coin\" on soundChannel \"Musik\""})
			check(lint(named(st), "on openStack", set, not, "end openStack").size() == 1, not + " → " + lint(named(st), "on openStack", set, not, "end openStack"));
		CorePlayerTest.msg(sim, "create sprite \"Band\"");
		HZ.stack().curCard.sprites.get(0).setScript("on mouseDown\nplay \"Cave\" on soundChannel \"Musik\"\nend mouseDown");
		check(lint(named(st), "on openStack", set, "end openStack").isEmpty(), "a sprite plays on it");
		CorePlayerTest.msg(sim, "delete sprite \"Band\"");
		// as the object's own script: what is in the editor counts, not what was saved
		check(lint(named(cd), "on mouseUp", "set the volume of soundChannel \"Music\" to 40", "end mouseUp").size() == 1, "its line of before is gone");
	}
	/** The names the editor checks a script with (kept a few seconds: asked again here) */
	private static ScriptLint.Names named(OObject o) throws Exception {
		java.lang.reflect.Field kept = ScriptLint.class.getDeclaredField("stackNames");
		kept.setAccessible(true);
		((PerStack<?>) kept.get(null)).clear();
		return ScriptLint.namesFor(o);
	}

	// ------------------------------------------------------------------ how loud a channel is

	private static void loudness() throws Exception {
		SoundChannelTest.byHand();
		String low = SoundChannelTest.wav(44100, i -> 12000 * Math.sin(2 * Math.PI * i / 100)), high = SoundChannelTest.wav(9000, i -> 8000 * Math.sin(2 * Math.PI * i / 60));
		OSoundChannel music = SoundChannels.of("Music"), effects = SoundChannels.of("Effects");
		double[][] heard = new double[60][];
		SoundChannelTest.Scene scene = new SoundChannelTest.Scene();
		scene.at(2, () -> SoundChannels.loop(null, music, low, 0.1));
		scene.at(20, () -> SoundChannels.play(null, effects, high, SoundChannelTest.notes(""), SoundChannels.NO_FADE));
		scene.at(22, () -> SoundChannels.play(null, effects, high, SoundChannelTest.notes("c4q"), SoundChannels.NO_FADE));
		scene.at(30, () -> music.setProperty("volume", "50"));
		scene.at(46, () -> { effects.setProperty("reverb", "60"); effects.setProperty("reverbSize", "30"); });
		scene.at(48, () -> SoundChannels.play(null, effects, high, SoundChannelTest.notes(""), SoundChannels.NO_FADE));
		for (int k = 0; k < heard.length; k++) { int c = k; scene.at(k, () -> heard[c] = new double[]{ChannelSound.OUT.loudest(music), ChannelSound.OUT.loudest(effects)}); }
		float[] without = SoundChannelTest.desktop(scene, 60), right = SoundChannelTest.right;
		for (int k = 0; k < heard.length; k++) check(heard[k][0] == 0 && heard[k][1] == 0, "not measured while the monitor is closed: " + k);
		GameStats.monitor(true);
		float[] with;
		try { with = SoundChannelTest.desktop(scene, 60); } finally { GameStats.monitor(false); }
		check(java.util.Arrays.equals(without, with) && java.util.Arrays.equals(right, SoundChannelTest.right), "the same sound to the sample with the monitor open");
		// each is what was mixed since the last time it was asked
		check(heard[2][0] == 0 && heard[3][0] > 0 && heard[3][0] < heard[6][0], "it comes in: " + heard[3][0] + " " + heard[6][0]);
		near(heard[25][0], 12000 / 32768.0, "the tune"); near(heard[35][0], 6000 / 32768.0, "at half its volume");
		check(heard[19][1] == 0 && heard[21][1] > 0.2, "the other channel by itself: " + heard[19][1] + " " + heard[21][1]);
		near(heard[26][1], 16000 / 32768.0, "two sounds together", 0.06);
		check(heard[45][1] == 0 && heard[59][1] > 0.05, "through its reverb: " + heard[45][1] + " " + heard[59][1]);
	}
	private static void near(double got, double want, String what) { near(got, want, what, 0.01); }
	private static void near(double got, double want, String what, double by) { check(Math.abs(got - want) <= by, what + ": " + got + " (want " + want + ")"); }
}
