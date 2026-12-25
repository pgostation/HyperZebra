import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Sound channels (SOUND-MIXER-SPEC-ja.md, stage 1). In the player's loop (PlayerSim, on a virtual clock), on a stack of level
 * hz1: sounds over each other on a channel with a name, a line of notes one after another, a looping sound that another one
 * replaces with a fade and the same one does not, play stop and its fade, volume, muted, playing, playingSounds, the
 * soundChannels, the soundChannel with a name, the sound, tween, waiting for the end; 16 sounds at most, the same sound within
 * 30 ms once; sounds from 3D nodes on a channel; numbered channels with a queue each; a card change, pause game, a closed stack; the errors;
 * the words as variables and in a HyperCard stack. Then the samples: the desktop's mixer (no click at a fade, a stop or a new
 * volume, a cross-fade no quieter in its middle) and an exported movie's mix, the same loudness all along.
 */
public class SoundChannelTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static void is(String got, String want, String what) { check(got.equals(want), what + ": " + got + " (want " + want + ")"); }
	/** A line typed in the message box and the turn of the loop it takes (a tenth of a second on the clock) */
	private static void type(PlayerSim sim, String line) {
		sim.typed = line;
		sim.events.add(new int[]{PlayerHost.MESSAGE_BOX, 0, 0, 0, 0, 0, line.length()});
		sim.turns(1);
	}
	static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		type(sim, "put " + expression);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror")) throw new AssertionError(expression + " → " + sim.posts.get(i));
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		type(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	/** Lines run at once, one after another (do: no time passes between them) */
	static void together(PlayerSim sim, String... lines) {
		HZ.stack().curCard.setScript(cardScript + "\non together\n" + String.join("\n", lines) + "\nend together");
		msg(sim, "together");
	}
	private static String cardScript = "";
	static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		type(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
	static void run(PlayerSim sim, long millis) { long end = sim.nanoTime() + millis * 1_000_000L; while (sim.nanoTime() < end) sim.turns(1); }
	/** What the page was told since */
	private static List<String> voices(PlayerSim sim, int from) { return new ArrayList<>(sim.voices.subList(from, sim.voices.size())); }
	static void sound(int id, String name, double seconds) throws Exception {
		java.io.File f = new java.io.File(HZ.stack().file.getParentFile(), "SND_" + id + ".data");
		Files.write(f.toPath(), CorePlayerTest.snd(22050, 60, (int) (seconds * 22050)));
		HZ.stack().rsrc.addResource(id, "SND", name, f.getName(), "0", "0");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-channels");
		Path folder = dir.resolve("Channels.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		sound(9001, "Coin", 1);
		sound(9002, "Cave", 2);
		sound(9003, "Field", 3);
		named(sim);
		looping(sim);
		values(sim);
		rules(sim);
		space(sim);
		numbered(sim);
		around(sim);
		words(sim, dir);
		samples();
		System.out.println("SoundChannelTest: OK");
		System.exit(0);
	}

	/** §3.1, §3.2, §3.4: sounds over each other, notes, the sound, waiting */
	private static void named(PlayerSim sim) throws Exception {
		is(fn(sim, "the soundChannels"), "", "no channel with a name yet");
		is(fn(sim, "the volume of soundChannel \"Effects\""), "100", "its volume before anything");
		is(fn(sim, "the playing of soundChannel \"Effects\""), "false", "nothing plays");
		is(fn(sim, "the soundChannels"), "", "asking makes no channel");
		int from = sim.voices.size(), notes = sim.notes.size();
		msg(sim, "play \"Coin\" on soundChannel \"Effects\"");
		run(sim, 100);
		msg(sim, "play \"coin\" on soundChannel \"effects\"");
		List<String> v = voices(sim, from);
		check(v.size() == 2 && v.get(0).matches("play \\d+ \\d+ at 0.000 pitch 1.0000 for 0.000 0-0 gain 1.00 on -1") && v.get(1).substring(7).equals(v.get(0).substring(7)),
			"two voices over each other, the channel's name in any case: " + v);
		check(sim.notes.size() == notes, "nothing in the queue of the numbered channel");
		is(fn(sim, "the soundChannels"), "Effects", "the channels used");
		is(fn(sim, "the playingSounds of soundChannel \"Effects\""), "Coin\ncoin", "what plays, the oldest first");
		is(fn(sim, "the playing of soundChannel \"Effects\""), "true", "it plays");
		run(sim, 1200);
		is(fn(sim, "the playing of soundChannel \"Effects\""), "false", "both have ended");
		// the notes of one line, one after another
		from = sim.voices.size();
		msg(sim, "play \"Coin\" tempo 120 \"c4q r e4h\" on soundChannel \"Effects\"");
		v = voices(sim, from);
		check(v.size() == 2 && v.get(0).contains(" at 0.000 pitch 1.0000 for 0.500 ")
			&& v.get(1).contains(" at 1.000 pitch 1.2599 for 0.000 "), "a line of notes is one voice: " + v);
		check(v.get(0).split(" ")[1].equals(v.get(1).split(" ")[1]), "the notes have the voice's number: " + v);
		msg(sim, "play stop on soundChannel \"Effects\"");
		check(voices(sim, from).get(2).equals("stop " + v.get(0).split(" ")[1]), "play stop on it: " + voices(sim, from));
		// the soundChannel with a name: play as it was written before, the sound, play stop; a number takes it back
		msg(sim, "set the soundChannel to \"Voice\"");
		is(fn(sim, "the soundChannel"), "Voice", "the soundChannel");
		is(fn(sim, "the sound"), "done", "the sound, nothing playing");
		msg(sim, "play \"Field\"");
		run(sim, 40);
		msg(sim, "play \"Coin\"");
		is(fn(sim, "the sound"), "Coin", "the sound: the newest");
		run(sim, 1100);
		is(fn(sim, "the sound"), "Field", "the one still playing");
		msg(sim, "play stop");
		is(fn(sim, "the sound"), "done", "play stop on the channel it is set to");
		msg(sim, "set the soundChannel to 1");
		// a script that waits for the end
		cardScript = "on say\nglobal gT\nput the ticks into gT\nplay \"Coin\" on soundChannel \"Voice\"\nwait until not the playing of soundChannel \"Voice\"\nput the ticks - gT into gT\nend say";
		HZ.stack().curCard.setScript(cardScript);
		msg(sim, "say");
		run(sim, 1300);
		int waited = Integer.parseInt(CorePlayerTest.global("gT"));
		check(waited >= 59 && waited <= 66, "the wait was as long as the sound (60 ticks): " + waited);
		is(result(sim, "play \"Nowhere\" on soundChannel \"Effects\""), "Couldn't load sound", "no such sound");
		is(result(sim, "play \"Coin\" on soundChannel \"Effects\""), "", "a sound that plays");
		msg(sim, "play stop on soundChannel \"Effects\"");
	}
	private static String result(PlayerSim sim, String line) {
		msg(sim, "global gR");
		together(sim, "global gR", line, "put the result into gR");
		return CorePlayerTest.global("gR");
	}

	/** §3.1 looping, with fade */
	private static void looping(PlayerSim sim) throws Exception {
		int from = sim.voices.size();
		msg(sim, "play \"Cave\" on soundChannel \"Music\" looping");
		List<String> v = voices(sim, from);
		check(v.size() == 1 && v.get(0).endsWith(" looping on -3"), "a looping voice: " + v);
		String cave = v.get(0).split(" ")[1];
		run(sim, 5000);
		is(fn(sim, "the playingSounds of soundChannel \"Music\""), "Cave", "it goes on past its end");
		msg(sim, "play \"CAVE\" on soundChannel \"Music\" looping with fade 2 seconds");
		check(voices(sim, from).size() == 1, "the same one again: nothing happens");
		is(result(sim, "play \"Nowhere\" on soundChannel \"Music\" looping"), "Couldn't load sound", "no such sound");
		check(voices(sim, from).size() == 1, "and the one before goes on");
		// the words in any order; a cross-fade
		msg(sim, "play \"Field\" with fade 1500 milliseconds on soundChannel \"Music\" looping");
		v = voices(sim, from);
		check(v.size() == 3 && v.get(1).endsWith(" looping on -3 fade 1.50") && v.get(2).equals("stop " + cave + " fade 1.50"), "in and out over 1.5 s: " + v);
		String field = v.get(1).split(" ")[1];
		is(fn(sim, "the playingSounds of soundChannel \"Music\""), "Cave\nField", "both while they fade");
		run(sim, 1600);
		is(fn(sim, "the playingSounds of soundChannel \"Music\""), "Field", "the first has gone");
		// an effect on the same channel: beside the tune; play stop looping stops the tune only
		msg(sim, "play \"Coin\" on soundChannel \"Music\"");
		is(fn(sim, "the playingSounds of soundChannel \"Music\""), "Field\nCoin", "an effect beside the tune");
		msg(sim, "play stop looping on soundChannel \"Music\" with fade 30 ticks");
		check(sim.voices.get(sim.voices.size() - 1).equals("stop " + field + " fade 0.50"), "play stop looping: " + voices(sim, from));
		from = sim.voices.size();
		// back to the tune while it goes out: from the start, a voice of its own
		msg(sim, "play \"Field\" on soundChannel \"Music\" looping");
		check(voices(sim, from).size() == 1 && voices(sim, from).get(0).startsWith("play "), "the tune that goes out is begun anew: " + voices(sim, from));
		msg(sim, "play stop on soundChannel \"Music\" with fade 1 second");
		is(fn(sim, "the playing of soundChannel \"Music\""), "true", "it is heard while it goes out");
		run(sim, 1100);
		is(fn(sim, "the playing of soundChannel \"Music\""), "false", "over after its fade");
		// a one-shot sound can come in with a fade
		from = sim.voices.size();
		msg(sim, "play \"Field\" on soundChannel \"Music\" with fade 1 second");
		check(voices(sim, from).get(0).endsWith("gain 1.00 on -3 fade 1.00"), "a fade in: " + voices(sim, from));
		msg(sim, "play stop on soundChannel \"Music\"");
		is(fn(sim, "the playing of soundChannel \"Music\""), "false", "over at once");
	}

	/** §3.3: volume, muted, playLoudness, tween */
	private static void values(PlayerSim sim) throws Exception {
		msg(sim, "play \"Cave\" on soundChannel \"Music\" looping");
		msg(sim, "set the volume of soundChannel \"Music\" to 40");
		check(sim.levels.get(-3) == 0.4, "told at once: " + sim.levels);
		is(fn(sim, "the volume of soundChannel \"music\""), "40", "its volume");
		msg(sim, "set the muted of soundChannel \"Music\" to true");
		check(sim.levels.get(-3) == 0, "muted: " + sim.levels);
		is(fn(sim, "the volume of soundChannel \"Music\" & the muted of soundChannel \"Music\""), "40true", "the volume stays");
		msg(sim, "set the volume of soundChannel \"Music\" to 60");
		check(sim.levels.get(-3) == 0, "still muted");
		msg(sim, "set the muted of soundChannel \"Music\" to false");
		check(sim.levels.get(-3) == 0.6, "the volume set meanwhile: " + sim.levels);
		msg(sim, "set the volume of soundChannel \"Music\" to 250");
		is(fn(sim, "the volume of soundChannel \"Music\""), "100", "at most 100");
		// tween, and a set that ends it
		msg(sim, "tween the volume of soundChannel \"Music\" to 20 in 0.5 seconds with easing \"linear\"");
		run(sim, 250);
		double half = Double.parseDouble(fn(sim, "the volume of soundChannel \"Music\""));
		check(half > 35 && half < 70, "half way: " + half);
		run(sim, 500);
		is(fn(sim, "the volume of soundChannel \"Music\""), "20", "the end of the tween");
		check(Math.abs(sim.levels.get(-3) - 0.2) < 1e-9, "the page has it: " + sim.levels);
		msg(sim, "tween the volume of soundChannel \"Music\" to 100 in 5 seconds");
		msg(sim, "set the volume of soundChannel \"Music\" to 30");
		run(sim, 300);
		is(fn(sim, "the volume of soundChannel \"Music\""), "30", "a set ends the tween");
		// its tweenDone: to the card (a sound channel has no script)
		msg(sim, "set the script of this card to \"on tweenDone n, p\" & return & \"global gTold\" & return & \"put n & p & the short name of the target after gTold\" & return & \"end tweenDone\"");
		msg(sim, "set the name of this card to \"Stage\"");
		msg(sim, "tween the volume of soundChannel \"Music\" to 30 in 0.1 seconds as \"down\"");
		run(sim, 300);
		is(CorePlayerTest.global("gTold"), "downvolumeStage", "the card hears of the tween's end");
		msg(sim, "set the script of this card to empty");
		// playLoudness: as loud as it starts
		msg(sim, "set the playLoudness to 50");
		int from = sim.voices.size();
		msg(sim, "play \"Coin\" on soundChannel \"Effects\"");
		check(voices(sim, from).get(0).contains("gain 0.50"), "the playLoudness: " + voices(sim, from));
		msg(sim, "set the playLoudness to 100");
		check(error(sim, "set the volume of soundChannel \"Music\" to \"loud\"").contains("Specify a number for volume"), "a volume that is no number");
		check(error(sim, "set the muted of soundChannel \"Music\" to 3").contains("muted requires true or false"), "muted takes true or false");
		check(error(sim, "set the playing of soundChannel \"Music\" to true").contains("Can't set the playing of a soundChannel"), "playing is only read");
		check(error(sim, "put the colour of soundChannel \"Music\"").contains("Unknown property"), "no such property");
		// a reference in a variable, a name worked out, a number
		msg(sim, "put \"Mu\" into a");
		is(fn(sim, "the volume of soundChannel (\"Mu\" & \"sic\")"), "30", "a name worked out");
		together(sim, "global gR", "put \"Music\" into c", "put the volume of soundChannel c into gR", "put \"soundChannel \" & quote & \"Music\" & quote into d", "set the volume of d to 35",
			"put gR && the volume of d && the name of soundChannel c into gR");
		is(CorePlayerTest.global("gR"), "30 35 Music", "a name and a reference in variables");
		is(fn(sim, "there is a soundChannel \"Anything\""), "true", "a channel is there by its name");
		msg(sim, "set the volume of soundChannel \"Music\" to 100");
		msg(sim, "play stop on soundChannel \"Music\"");
	}

	/** §4 */
	private static void rules(PlayerSim sim) throws Exception {
		run(sim, 4000);
		int from = sim.voices.size();
		together(sim, "repeat 20", "play \"Coin\" on soundChannel \"Effects\"", "end repeat");
		check(voices(sim, from).size() == 1, "the same sound twenty times at once is one: " + voices(sim, from).size());
		run(sim, 60);
		msg(sim, "play \"Coin\" on soundChannel \"Effects\"");
		check(voices(sim, from).size() == 2, "again after 30 ms");
		run(sim, 1200);
		from = sim.voices.size();
		together(sim, "play \"Coin\" \"c4\" on soundChannel \"Effects\"", "play \"Coin\" \"e4\" on soundChannel \"Effects\"", "set the playLoudness to 70",
			"play \"Coin\" \"e4\" on soundChannel \"Effects\"", "set the playLoudness to 100", "play \"Coin\" \"e4\" on soundChannel \"Ambient\"");
		check(voices(sim, from).size() == 4, "another note, another loudness, another channel: sounds of their own: " + voices(sim, from));
		run(sim, 1200);
		// the 17th ends the oldest, but the looping one stays
		from = sim.voices.size();
		together(sim, "play \"Cave\" on soundChannel \"Effects\" looping", "repeat with i = 1 to 15", "play \"Field\" tempo (100 + i) \"c4w\" on soundChannel \"Effects\"", "end repeat");
		check(voices(sim, from).stream().noneMatch(v -> v.startsWith("stop")), "16 at once: " + voices(sim, from));
		String oldest = voices(sim, from).get(1).split(" ")[1];
		msg(sim, "play \"Coin\" on soundChannel \"Effects\"");
		List<String> v = voices(sim, from);
		check(v.size() == 18 && v.get(16).equals("stop " + oldest), "the oldest that does not loop ends: " + v.subList(15, v.size()));
		is(fn(sim, "the number of lines of the playingSounds of soundChannel \"Effects\""), "16", "16 stay");
		msg(sim, "play stop on soundChannel \"Effects\"");
		is(fn(sim, "the playing of soundChannel \"Effects\""), "false", "all stopped");
	}

	/** §3.1 a sound from a 3D node on a channel */
	private static void space(PlayerSim sim) throws Exception {
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,0,0");
		msg(sim, "create model3D \"Falls\"");
		msg(sim, "set the position of model3D \"Falls\" to 0,0,-2");
		int from = sim.voices.size();
		msg(sim, "play \"Cave\" at model3D \"Falls\" on soundChannel \"Ambient\" looping with fade 1 second");
		List<String> v = voices(sim, from);
		check(v.get(0).matches("start \\d+ \\d+ looping on -\\d+ fade 1.00") && v.get(2).contains(" 0.500 0.500"), "a 3D voice on a channel: " + v);
		is(fn(sim, "the sound3D of model3D \"Falls\""), "Cave", "the node's sound");
		is(fn(sim, "the playingSounds of soundChannel \"Ambient\""), "Cave", "the channel's sound");
		msg(sim, "play \"Cave\" on soundChannel \"Ambient\" looping at model3D \"Falls\"");
		check(voices(sim, from).stream().filter(s -> s.startsWith("start")).count() == 1, "the node loops it already");
		msg(sim, "play stop");
		is(fn(sim, "the sound3D of model3D \"Falls\""), "Cave", "play stop on a number leaves the channels with a name");
		msg(sim, "play stop on soundChannel \"Ambient\"");
		is(fn(sim, "the sound3D of model3D \"Falls\""), "done", "play stop on its channel");
		msg(sim, "play \"Cave\" at model3D \"Falls\" looping");
		is(fn(sim, "the playingSounds of soundChannel 1"), "Cave", "without a channel: the soundChannel");
		msg(sim, "play stop at model3D \"Falls\" with fade 0.5 seconds");
		check(sim.voices.get(sim.voices.size() - 1).endsWith(" fade 0.50"), "play stop at a node with a fade: " + sim.voices.get(sim.voices.size() - 1));
		msg(sim, "play \"Cave\" at model3D \"Falls\" looping");
		msg(sim, "play stop");
		is(fn(sim, "the sound3D of model3D \"Falls\""), "done", "play stop on a number stops its 3D sounds");
	}

	/** HyperCard's numbered channels: a queue each, with a level too */
	private static void numbered(PlayerSim sim) throws Exception {
		int from = sim.notes.size(), voices = sim.voices.size();
		msg(sim, "play \"Coin\"");
		msg(sim, "set the soundChannel to 2");
		is(fn(sim, "the sound"), "done", "channel 2 is quiet");
		msg(sim, "play \"Cave\" \"c4q e4q\"");
		is(fn(sim, "the sound"), "Cave", "channel 2");
		List<String> n = new ArrayList<>(sim.notes.subList(from, sim.notes.size()));
		check(n.size() == 3 && !n.get(0).contains(" on ") && n.get(1).endsWith(" on 2") && n.get(2).endsWith(" on 2"), "a queue each: " + n);
		msg(sim, "play stop");
		check(sim.notes.get(sim.notes.size() - 1).equals("stop on 2"), "play stop on channel 2: " + sim.notes.get(sim.notes.size() - 1));
		msg(sim, "set the soundChannel to 1");
		is(fn(sim, "the sound"), "Coin", "channel 1 goes on");
		msg(sim, "set the volume of soundChannel 1 to 25");
		check(sim.levels.get(1) == 0.25, "the level of channel 1: " + sim.levels);
		msg(sim, "play \"Coin\" on soundChannel 3 with fade 0.2 seconds");
		check(sim.notes.get(sim.notes.size() - 1).endsWith(" on 3 fade 0.20"), "one line on another number: " + sim.notes.get(sim.notes.size() - 1));
		is(fn(sim, "the playingSounds of soundChannel 3"), "Coin", "its sounds");
		msg(sim, "play \"Cave\" looping on soundChannel 3");
		msg(sim, "play \"Cave\" looping on soundChannel 3 with fade 1 second");
		check(voices(sim, voices).stream().filter(v -> v.startsWith("start")).count() == 2, "a numbered channel begins the same tune again, as it always has: " + voices(sim, voices));
		msg(sim, "play stop on soundChannel 3 with fade 0.4 seconds");
		check(sim.notes.get(sim.notes.size() - 1).equals("stop on 3 fade 0.40"), "its fade: " + sim.notes.get(sim.notes.size() - 1));
		is(fn(sim, "the soundChannels").replace('\n', ' '), "Effects Voice Music Ambient", "the names only");
		msg(sim, "play stop");
		msg(sim, "set the volume of soundChannel 1 to 100");
	}

	/** §5 */
	private static void around(PlayerSim sim) throws Exception {
		msg(sim, "play \"Cave\" on soundChannel \"Music\" looping");
		msg(sim, "set the volume of soundChannel \"Music\" to 70");
		int from = sim.voices.size();
		String here = fn(sim, "the id of this card");
		msg(sim, "go to card 1");
		msg(sim, "play \"Cave\" on soundChannel \"Music\" looping");
		msg(sim, "go to card id " + here);
		check(voices(sim, from).isEmpty(), "the tune goes on from card to card, begun once: " + voices(sim, from));
		is(fn(sim, "the volume of soundChannel \"Music\""), "70", "its volume too");
		msg(sim, "pause game");
		msg(sim, "play stop on soundChannel \"Music\" with fade 0.5 seconds");
		run(sim, 700);
		is(fn(sim, "the playing of soundChannel \"Music\""), "false", "a fade goes on while the game is paused");
		msg(sim, "resume game");
		// closed: its sounds end, the values are as they were at first; the next sound tells the page
		msg(sim, "play \"Cave\" on soundChannel \"Music\" looping");
		msg(sim, "set the soundChannel to \"Effects\"");
		SoundChannels.close();
		check(SoundChannels.count() == 0 && sim.voices.get(sim.voices.size() - 1).startsWith("stop "), "closed: nothing plays");
		is(fn(sim, "the soundChannel") + " " + fn(sim, "the volume of soundChannel \"Music\"") + " " + fn(sim, "the soundChannels"), "1 100 ", "as they were at first");
		check(sim.levels.get(-3) == 0.7, "a sound going out keeps its level");
		msg(sim, "play \"Coin\" on soundChannel \"Music\"");
		check(sim.levels.get(-3) == 1, "told with the next sound: " + sim.levels);
		msg(sim, "play stop on soundChannel \"Music\"");
	}

	/** The words: errors, variables, a HyperCard stack */
	private static void words(PlayerSim sim, Path dir) throws Exception {
		check(error(sim, "play \"Cave\" on soundChannel \"Music\" looping with fade 2").contains("with fade needs a unit"), "a time without its unit");
		check(error(sim, "play \"Cave\" on soundChannel \"Music\" with fade soon seconds").contains("with fade needs a number"), "a time that is no number");
		check(error(sim, "play \"Cave\" on soundChannel \"\"").contains("soundChannel needs a name or a number"), "no name");
		check(error(sim, "play \"Cave\" on soundChannel").contains("Use play <sound> on soundChannel"), "nothing after it");
		check(error(sim, "play on soundChannel \"Music\"").contains("Use play <sound> on soundChannel"), "no sound");
		check(error(sim, "set the volume of soundChannel 0 to 3").contains("soundChannel needs a name or a number"), "channel 0");
		check(error(sim, "set the soundChannel to \"\"").contains("Specify a number for soundChannel"), "the soundChannel to nothing");
		check(error(sim, "create soundChannel \"X\"").contains("Cannot understand create"), "no create");
		error(sim, "delete soundChannel \"Music\"");
		msg(sim, "set the soundChannel to 0");
		is(fn(sim, "the soundChannel"), "1", "0 changes nothing, as in HyperCard");
		is(fn(sim, "the soundChannel + 1"), "2", "the property in an expression");
		msg(sim, "set the soundChannel to \"Effects\"");
		is(fn(sim, "the soundChannel & \"!\""), "Effects!", "its name in an expression");
		is(fn(sim, "(the soundChannel is \"Effects\")"), "true", "compared");
		msg(sim, "set the soundChannel to 1");
		// the words as variables; a sound whose name has the words
		together(sim, "global gR", "put 3 into soundChannel", "put 4 into looping", "put 5 into fade", "add 1 to soundChannel", "put soundChannel + 1 && looping && fade into gR");
		is(CorePlayerTest.global("gR"), "5 4 5", "variables named like the words");
		sound(9004, "wind with fade on soundChannel", 0.2);
		int from = sim.notes.size();
		msg(sim, "play \"wind with fade on soundChannel\"");
		check(sim.notes.size() == from + 1, "the words in quotes are the sound's name");
		// the script editor's check; what the Godot export says of the lines (nothing: they run there, §16)
		for (String right : new String[]{"play \"Coin\"", "play \"harpsichord\" tempo 200 \"c4q d e\"", "play \"Cave\" on soundChannel \"Music\" looping with fade 2 seconds", "play t with fade 30 ticks on soundChannel c looping",
				"play stop on soundChannel \"Music\" with fade (x / 2) seconds", "play stop looping on soundChannel \"Music\"", "play \"Cave\" at model3D \"Falls\" on soundChannel \"Ambient\" looping",
				"set the volume of soundChannel \"Music\" to 40", "wait until not the playing of soundChannel \"Voice\"", "put the playingSounds of soundChannel c && the soundChannels into x"})
			check(lint(right).isEmpty(), right + " → " + lint(right));
		for (String wrong : new String[]{"play \"Cave\" on soundChannel", "play \"Cave\" on soundChannel looping", "play on soundChannel \"Music\"", "play \"Cave\" on soundChannel with fade 2 seconds"})
			check(lint(wrong).contains("Use play <sound> on soundChannel"), wrong + " → " + lint(wrong));
		check(lint("play \"Cave\" looping with fade 2").contains("with fade needs a unit"), "a time without its unit: " + lint("play \"Cave\" looping with fade 2"));
		for (String now : new String[]{"play \"Coin\"", "play \"Cave\" looping", "set the soundChannel to 2", "put the soundChannel into x", "play \"Coin\" on soundChannel \"Effects\"",
				"set the soundChannel to \"Effects\"", "set the volume of soundChannel \"Music\" to 40", "play \"Cave\" looping with fade 2 seconds"})
			check(godot(now).equals("[]"), "Godot: " + now + " → " + godot(now));
		// a HyperCard stack: numbers only, the line read as HyperCard reads it
		OStack st = HZ.stack();
		String was = st.compatText;
		msg(sim, "set the soundChannel to \"Effects\"");
		st.compatText = StackCompat.HC2.id;
		try {
			is(fn(sim, "the soundChannel"), "1", "a HyperCard stack's play uses the first channel");
			check(error(sim, "set the soundChannel to \"Music\"").contains("Specify a number for soundChannel"), "a number only");
			from = sim.notes.size();
			int voices = sim.voices.size();
			msg(sim, "play \"Coin\" on soundChannel \"Music\"");
			check(sim.voices.size() == voices && sim.notes.size() > from + 1, "the words are notes to HyperCard: " + sim.notes.subList(from, sim.notes.size()));
			msg(sim, "play stop");
			msg(sim, "set the soundChannel to 2");
			is(fn(sim, "the soundChannel"), "2", "its own channels");
			msg(sim, "set the soundChannel to 1");
		} finally { st.compatText = was; }
	}

	private static String lint(String line) {
		StringBuilder said = new StringBuilder();
		ScriptLint.check(new ArrayList<>(List.of("on f t, c, x", line, "end f")), new ScriptLint.Names(), (at, warning, message, args) -> said.append(message).append('\n'));
		return said.toString();
	}
	private static String godot(String line) { return GodotScriptCompiler.compile("on f\n  " + line + "\nend f\n", "HZButton", "b.hts").problems.toString(); }

	// ================================================================== the samples (§10)

	static final double CHUNK = 512 / 44100.0;
	/** What happens at which chunk of the desktop's mixer */
	static final class Scene {
		final java.util.TreeMap<Integer, List<Runnable>> steps = new java.util.TreeMap<>();
		void at(int chunk, Step s) { steps.computeIfAbsent(chunk, k -> new ArrayList<>()).add(() -> { try { s.run(); } catch (xTalkException e) { throw new AssertionError(e.getMessage()); } }); }
	}
	interface Step { void run() throws xTalkException; }
	static long clock;
	/** The right channel of the last {@link #desktop} or {@link #movie} */
	static float[] right;
	/** The left channel as the desktop's mixer makes it (44.1 kHz) */
	static float[] desktop(Scene scene, int chunks) {
		UiHost.set(new UiHost() {
			@Override SoundChannels.Output soundOutput() { return ChannelSound.OUT; }
			@Override boolean playNotes(OStack s, String sound, String[] notes, int tempo, int volume, int channel, double fade) throws xTalkException { return SoundsUI.sound(channel).Play(s, sound, notes, tempo, volume, fade); }
			@Override boolean playLooping(OStack s, String sound, int channel, double fade) { return SoundsUI.sound(channel).playLooping(s, sound, fade); }
			@Override void playStop(int channel, double fade) { SoundsUI.sound(channel).PlayStop(false, fade); }
		});
		float[] out = new float[chunks * 512];
		right = new float[out.length];
		short[] s = new short[1024];
		for (int c = 0; c < chunks; c++) {
			clock = (long) (c * CHUNK * 1e9);
			for (Runnable r : scene.steps.getOrDefault(c, List.of())) r.run();
			SoundMixer68k.get().render(s, 512);
			for (int i = 0; i < 512; i++) { out[c * 512 + i] = s[i * 2]; right[c * 512 + i] = s[i * 2 + 1]; }
		}
		for (int i = 0; SoundMixer68k.get().render(s, 512); i++) if (i == 0) { SoundChannels.close(); SoundsUI.stopAllSounds(); } // (what still plays goes)
		SoundChannels.close();
		return out;
	}
	/** The same in an exported movie (48 kHz) */
	static float[] movie(Scene scene, int chunks) {
		ScriptedMovie.MovieHost host = new ScriptedMovie.MovieHost();
		PlayerSound sound = new PlayerSound(host);
		UiHost.set(new UiHost() {
			@Override SoundChannels.Output soundOutput() { return sound; }
			@Override boolean playNotes(OStack s, String name, String[] notes, int tempo, int volume, int channel, double fade) { return sound.play(s, name, notes, tempo, volume, channel, fade); }
			@Override boolean playLooping(OStack s, String name, int channel, double fade) { return sound.playLooping(s, name, channel, fade); }
			@Override void playStop(int channel, double fade) { sound.stopQueue(channel, fade); }
		});
		long start = host.mix.origin = host.now;
		for (java.util.Map.Entry<Integer, List<Runnable>> e : scene.steps.entrySet()) { host.now = start + (long) (e.getKey() * CHUNK * 1e9); for (Runnable r : e.getValue()) r.run(); }
		host.now = start + (long) (chunks * CHUNK * 1e9);
		SoundChannels.close();
		int frames = (int) (chunks * CHUNK * 48000);
		ByteBuffer b = ByteBuffer.wrap(host.mix.wav(frames)).order(ByteOrder.LITTLE_ENDIAN);
		float[] out = new float[frames];
		right = new float[frames];
		for (int i = 0; i < frames; i++) { out[i] = b.getShort(44 + i * 4); right[i] = b.getShort(46 + i * 4); }
		return out;
	}
	static double rms(float[] s, int from, int to) { double sum = 0; for (int i = from; i < to; i++) sum += s[i] * s[i]; return Math.sqrt(sum / (to - from)); }
	static double[] loudness(float[] s, int windows) { double[] l = new double[windows]; for (int i = 0; i < windows; i++) l[i] = rms(s, (int) ((long) s.length * i / windows), (int) ((long) s.length * (i + 1) / windows)); return l; }
	static double jump(float[] s) { double m = 0; for (int i = 1; i < s.length; i++) m = Math.max(m, Math.abs(s[i] - s[i - 1])); return m; }
	/** Where the greatest step is, in chunks of the mixer (a failing check says it) */
	static String where(float[] s, int chunks) { int at = 1; for (int i = 1; i < s.length; i++) if (Math.abs(s[i] - s[i - 1]) > Math.abs(s[at] - s[at - 1])) at = i; return " at chunk " + (double) at * chunks / s.length; }
	interface Wave { double at(int i); }
	/** A WAV's bytes, as a script has them in a variable */
	static String wav(int frames, Wave w) {
		ByteBuffer b = ByteBuffer.allocate(44 + frames * 2).order(ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes()).putInt(36 + frames * 2).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
			.putInt(44100).putInt(88200).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(frames * 2);
		for (int i = 0; i < frames; i++) b.putShort((short) Math.round(w.at(i)));
		return new String(b.array(), java.nio.charset.StandardCharsets.ISO_8859_1);
	}
	static List<SoundChannels.Written> notes(String... notes) {
		List<SoundChannels.Written> l = new ArrayList<>();
		for (String n : notes) l.add(new SoundChannels.Written(new String[]{n, n.isEmpty() ? "" : n.substring(0, 1), "", n.isEmpty() ? "" : n.substring(1, 2), n.isEmpty() ? "" : n.substring(2), "", ""}, 120, 100));
		return l;
	}

	/** The mixer made by this test, on its clock */
	static void byHand() {
		SoundMixer68k.driven = true;
		Platform.set(new PortablePlatform() { @Override public long nanoTime() { return clock; } });
	}
	private static void samples() throws Exception {
		byHand();
		// a sine that loops without a seam (441 Hz: 100 samples a turn): the next sample is at most 12000·2π/100 = 754 away
		String sine = wav(44100, i -> 12000 * Math.sin(2 * Math.PI * i / 100)), low = wav(44100, i -> 9000 * Math.sin(2 * Math.PI * i / 252));
		java.util.Random random = new java.util.Random(7);
		String a = wav(60000, i -> 5000 * random.nextGaussian()), b = wav(50000, i -> 5000 * random.nextGaussian());
		double step = 12000 * 2 * Math.PI / 100;
		OSoundChannel music = SoundChannels.of("Music"), effects = SoundChannels.of("Effects"), two = SoundChannels.numbered(2);

		Scene calm = new Scene();
		calm.at(2, () -> SoundChannels.loop(null, music, sine, 0.3));
		for (int k = 0; k < 10; k++) { int v = k % 2 == 0 ? 20 : 90; calm.at(40 + k, () -> music.setProperty("volume", "" + v)); }
		calm.at(60, () -> music.setProperty("muted", "true"));
		calm.at(70, () -> music.setProperty("muted", "false"));
		calm.at(80, () -> SoundChannels.loop(null, music, low, 1.5));
		calm.at(110, () -> SoundChannels.loop(null, music, sine, 0.4)); // (in the middle of the one before)
		calm.at(130, () -> SoundChannels.stop(music, 2));
		calm.at(170, () -> SoundChannels.stop(music, SoundChannels.NO_FADE));
		float[] d = desktop(calm, 200);
		check(jump(d) < step * 1.75, "no click in the mixer: the greatest step " + jump(d) + " (a sine's own " + step + ")" + where(d, 200));
		check(rms(d, 190 * 512, 200 * 512) == 0, "quiet after play stop");
		float[] m = movie(calm, 200);
		check(jump(m) < step * 1.75, "nor in the movie: " + jump(m) + where(m, 200));
		alike(d, m, 50, "the calm scene");

		// sounds that start beside it, at any part of a sample, leave it as it was
		String nothing = wav(4000, i -> 0);
		Scene starts = new Scene();
		starts.at(0, () -> SoundChannels.loop(null, music, sine, SoundChannels.NO_FADE));
		for (int k = 3; k < 60; k += 3) starts.at(k, () -> SoundChannels.play(null, effects, nothing, notes(""), SoundChannels.NO_FADE));
		for (float[] s : new float[][]{desktop(starts, 70), movie(starts, 70)}) check(jump(s) < step * 1.1, "a sound that starts is no click in another: " + jump(s) + where(s, 70));

		// a cross-fade between two noises as loud: at no time more than 1 dB quieter
		Scene cross = new Scene();
		cross.at(0, () -> SoundChannels.loop(null, music, a, SoundChannels.NO_FADE));
		cross.at(60, () -> SoundChannels.loop(null, music, b, 2));
		for (float[] s : new float[][]{desktop(cross, 300), movie(cross, 300)}) {
			double[] l = loudness(s, 60);
			StringBuilder all = new StringBuilder();
			double most = 0;
			for (int i = 1; i < 60; i++) { double db = 20 * Math.log10(l[i] / l[0]); all.append(String.format(java.util.Locale.ROOT, " %.1f", db)); most = Math.max(most, Math.abs(db)); }
			check(most < 1, "as loud all through a cross-fade (dB in " + s.length + " samples):" + all);
		}

		// notes on a channel with a name, over each other; a numbered channel's queue beside them; a level set before it plays
		Scene busy = new Scene();
		busy.at(1, () -> effects.setProperty("volume", "50"));
		busy.at(1, () -> SoundChannels.play(null, effects, sine, notes("c4q", "e4q", "r4e", "g3h"), SoundChannels.NO_FADE));
		busy.at(20, () -> SoundChannels.play(null, effects, low, notes(""), 0.5));
		busy.at(30, () -> SoundChannels.play(null, two, sine, notes("c3h"), SoundChannels.NO_FADE));
		busy.at(31, () -> SoundChannels.play(null, two, low, notes("c4q"), SoundChannels.NO_FADE));
		busy.at(50, () -> two.setProperty("volume", "30"));
		busy.at(90, () -> SoundChannels.stop(two, 0.2));
		busy.at(140, () -> SoundChannels.stop(effects, 0.5));
		d = desktop(busy, 220);
		alike(d, movie(busy, 220), 55, "the busy scene");
		double[] l = loudness(desktop(busy, 20), 10);
		check(Math.abs(l[5] - 0.5 * 12000 / Math.sqrt(2)) < 60, "the level set before it plays: " + l[5]);
	}
	/** The same loudness in every window (the waves have other phases: another rate) */
	static void alike(float[] desktop, float[] movie, int windows, String what) {
		double[] x = loudness(desktop, windows), y = loudness(movie, windows);
		StringBuilder b = new StringBuilder();
		boolean ok = true;
		for (int i = 0; i < windows; i++) { b.append(String.format(java.util.Locale.ROOT, " %d:%.0f/%.0f", i, x[i], y[i])); if (Math.abs(x[i] - y[i]) > 120 + 0.04 * x[i]) ok = false; }
		check(ok, what + " is as loud in the mixer as in the movie:" + b);
	}
}
