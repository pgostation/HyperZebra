import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The decoded sounds kept (SOUND-MIXER-SPEC-ja.md §17). In the player's loop (PlayerSim): long sounds over the budget are let
 * go of, the one played longest ago first, and come back with the same samples when they are played again; short ones stay; one
 * that loops, waits in a queue, goes out with a fade or plays at a 3D node stays, however long ago it began; a host that keeps
 * them all (a movie) is not given them twice; sound data. Then the desktop's cache of decoded files.
 */
public class SoundMemoryTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static void is(Object got, Object want, String what) { check(got.equals(want), what + ": " + got + " (want " + want + ")"); }

	/** The page: each sound it has, by id, and what it was given and let go of, by name */
	static final class Page extends PlayerSim {
		record Given(String name, int hash) {}
		final Map<Integer, Given> has = new LinkedHashMap<>();
		final List<String> given = new ArrayList<>(), gone = new ArrayList<>();
		long most;
		/** the sounds are told apart by their lengths */
		static String name(int frames) { return frames >= LONG ? "Long" + (frames - LONG) : frames == 100 ? "data" : "Short" + (frames - 1000); }
		@Override public void soundData(int id, short[] left, short[] right, double rate) {
			super.soundData(id, left, right, rate);
			has.put(id, new Given(name(left.length), Arrays.hashCode(left)));
			given.add(name(left.length));
			most = Math.max(most, samples());
		}
		long samples() { long n = 0; for (Given g : has.values()) if (g.name.startsWith("Long")) n += LONG; return n; }
		@Override public boolean soundDrop(int id) {
			if (!super.soundDrop(id)) return false;
			check(has.containsKey(id), "let go of once: " + id);
			gone.add(has.remove(id).name);
			return true;
		}
		private int has(int id) { check(id == 0 || has.containsKey(id), "a note of a sound the page has not: " + id); return id; }
		@Override public void playNote(int channel, int id, double pitch, double seconds, int loopStart, int loopEnd, double gain, double fade) { super.playNote(channel, has(id), pitch, seconds, loopStart, loopEnd, gain, fade); }
		@Override public void voice(int voice, int channel, int sound, double at, double pitch, double seconds, int loopStart, int loopEnd, boolean looping, double gain, double fade) { super.voice(voice, channel, has(sound), at, pitch, seconds, loopStart, loopEnd, looping, gain, fade); }
		@Override public void voice3D(int voice, int channel, int sound, boolean loop, double left, double right, double fade) { super.voice3D(voice, channel, has(sound), loop, left, right, fade); }
		int hash(String name) { for (Given g : has.values()) if (g.name.equals(name)) return g.hash; throw new AssertionError(name + " is not there: " + has); }
	}
	/** Six of these are the budget (a little more than a sixth would let only five stay) */
	static final int LONG = HzSound.KEPT_SAMPLES / 6 - 100;

	static Page page;
	static void sound(int id, String name, int frames) throws Exception {
		java.io.File f = new java.io.File(HZ.stack().file.getParentFile(), "SND_" + id + ".data");
		byte[] b = CorePlayerTest.snd(22050, 60, frames);
		new java.util.Random(id).nextBytes(noise);
		System.arraycopy(noise, 0, b, 100, noise.length); // (each its own samples)
		Files.write(f.toPath(), b);
		HZ.stack().rsrc.addResource(id, "SND", name, f.getName(), "0", "0");
	}
	private static final byte[] noise = new byte[500];
	/** play and play stop on a silent channel: read ahead (the sample game's musicReady) */
	static void ready(String... names) throws Exception {
		for (String n : names) { msg("play \"" + n + "\" on soundChannel \"Ready\""); msg("play stop on soundChannel \"Ready\""); }
	}
	static void msg(String line) { SoundChannelTest.msg(page, line); }
	static List<String> since(List<String> all, int from) { return new ArrayList<>(all.subList(from, all.size())); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-sound-memory"), folder = dir.resolve("Memory.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		page = new Page();
		PlayerSim.open(page, folder.toString(), "en");
		TTalk.lockErrorDialogs = true;
		for (int i = 1; i <= 14; i++) sound(9000 + i, "Long" + i, LONG + i);
		for (int i = 1; i <= 40; i++) sound(9100 + i, "Short" + i, 1000 + i);
		budget();
		playing();
		data();
		movie();
		desktop();
		System.out.println("SoundMemoryTest: OK");
		System.exit(0);
	}

	private static void budget() throws Exception {
		for (int i = 1; i <= 40; i++) msg("play \"Short" + i + "\" on soundChannel \"Effects\"");
		int given = page.given.size();
		ready("Long1", "Long2", "Long3", "Long4", "Long5", "Long6");
		is(page.gone, List.of(), "six tunes stay");
		int one = page.hash("Long1"), two = page.hash("Long2");
		check(one != two, "each has its own samples");
		ready("Long1"); // (played again: now Long2 is the one played longest ago)
		is(since(page.given, given), List.of("Long1", "Long2", "Long3", "Long4", "Long5", "Long6"), "each read once");
		ready("Long7");
		is(page.gone, List.of("Long2"), "a seventh: the one played longest ago goes");
		ready("Long2");
		is(page.gone, List.of("Long2", "Long3"), "it is read again in the place of the next");
		is(page.hash("Long2"), two, "with the same samples");
		is(page.hash("Long1"), one, "Long1 as it was");
		for (int i = 1; i <= 40; i++) msg("play \"Short" + i + "\" on soundChannel \"Effects\"");
		is(page.given.stream().filter(n -> n.startsWith("Short")).count(), 40L, "short sounds stay, however long ago they played");
		check(page.most <= HzSound.KEPT_SAMPLES, "at no time over the budget: " + page.most);
	}

	private static void playing() throws Exception {
		// Long1 loops, Long2 waits in the queue of a numbered channel behind a short one, Long3 plays at a 3D node (as play … at model3D
		// starts it), all begun longest ago; the others come and go beside them
		msg("play stop");
		msg("play \"Long1\" on soundChannel \"Music\" looping");
		msg("play \"Short1\" \"c4w\"");
		msg("play \"Long2\"");
		SoundChannels.Playing node = SoundChannels.play3D(HZ.stack(), SoundChannels.of("Music"), "Long3", true, 0);
		int gone = page.gone.size();
		ready("Long4", "Long5", "Long6", "Long7", "Long8", "Long9", "Long10");
		List<String> went = since(page.gone, gone);
		for (String n : List.of("Long1", "Long2", "Long3")) { check(!went.contains(n), n + " plays and stays: " + went); page.hash(n); }
		is(new java.util.HashSet<>(went).containsAll(List.of("Long4", "Long5", "Long6", "Long7")), true, "the others go: " + went);
		// a cross-fade: Long1 goes out over 5 seconds and stays till then
		msg("play \"Long10\" on soundChannel \"Music\" looping with fade 5 seconds");
		SoundChannels.stop(node, 0);
		msg("play stop with fade 5 seconds"); // (Short1's note may still sound: Long2 behind it is dropped)
		gone = page.gone.size();
		ready("Long11", "Long12", "Long13", "Long14");
		check(!since(page.gone, gone).contains("Long1"), "going out it stays: " + since(page.gone, gone));
		check(since(page.gone, gone).containsAll(List.of("Long2", "Long3")), "stopped ones go: " + since(page.gone, gone));
		SoundChannelTest.run(page, 5500);
		gone = page.gone.size();
		ready("Long4", "Long5", "Long6", "Long7", "Long8");
		check(since(page.gone, gone).contains("Long1"), "gone out it goes: " + since(page.gone, gone));
		check(!since(page.gone, gone).contains("Long10"), "the new tune goes on: " + since(page.gone, gone));
		// a tune that went on for long and stops now was not played long ago
		msg("play \"Long11\" on soundChannel \"Music\" looping");
		ready("Long1", "Long2", "Long3", "Long4", "Long5");
		msg("play stop on soundChannel \"Music\"");
		gone = page.gone.size();
		ready("Long6");
		is(since(page.gone, gone), List.of("Long1"), "one read before goes, not the tune just heard");
		// the queue's note going out with a fade
		msg("play \"Long2\"");
		msg("play stop with fade 5 seconds");
		gone = page.gone.size();
		ready("Long3", "Long4", "Long5", "Long6", "Long7", "Long8", "Long9");
		check(!since(page.gone, gone).contains("Long2"), "a queue's note going out stays: " + since(page.gone, gone));
		SoundChannelTest.run(page, 5500);
		ready("Long11", "Long12", "Long13", "Long14", "Long1", "Long3");
		check(since(page.gone, gone).contains("Long2"), "and goes then: " + since(page.gone, gone));
		check(page.most <= HzSound.KEPT_SAMPLES, "never over the budget: " + page.most);
		// more at once than the budget: all of them play on
		for (int i = 1; i <= 8; i++) msg("play \"Long" + i + "\" on soundChannel \"Layer" + i + "\" looping");
		for (int i = 1; i <= 8; i++) page.hash("Long" + i);
		for (int i = 1; i <= 8; i++) msg("play stop on soundChannel \"Layer" + i + "\"");
		ready("Long9");
		check(page.samples() <= HzSound.KEPT_SAMPLES, "within the budget again: " + page.samples());
	}

	/** Sounds made by scripts: the last 64 are kept, one that loops too */
	private static void data() throws Exception {
		int gone = page.gone.size();
		SoundChannels.loop(HZ.stack(), SoundChannels.of("Tone"), tone(0), 0);
		for (int i = 1; i <= 80; i++) { SoundChannels.play(HZ.stack(), SoundChannels.of("Ready"), tone(i), SoundChannelTest.notes(""), 0); SoundChannels.stop(SoundChannels.of("Ready"), 0); }
		is(page.gone.size() - gone, 81 - 64, "sound data let go of");
		is(page.has.values().stream().filter(g -> g.name.equals("data")).count(), 64L, "sound data kept");
		int given = page.given.size();
		SoundChannels.play(HZ.stack(), SoundChannels.of("Ready"), tone(0), SoundChannelTest.notes(""), 0);
		is(page.given.size(), given, "the looping one was kept");
		SoundChannels.stop(SoundChannels.of("Tone"), 0); SoundChannels.stop(SoundChannels.of("Ready"), 0);
	}
	private static String tone(int k) { return SoundChannelTest.wav(100, i -> 100 * k + i); }

	/** A host that mixes at the end lets go of none, and is given none twice */
	private static void movie() throws Exception {
		page.dropped = null;
		int given = page.given.size(), gone = page.gone.size();
		ready("Long1", "Long2", "Long3", "Long4", "Long5", "Long6", "Long7", "Long8");
		int first = page.given.size() - given;
		ready("Long1", "Long2", "Long3", "Long4", "Long5", "Long6", "Long7", "Long8");
		is(page.given.size() - given, first, "a movie's sounds are given once");
		is(page.gone.size(), gone, "and stay");
	}

	/** The desktop's decoded files (TSound): the same budget, short ones by number, one that plays stays */
	private static void desktop() throws Exception {
		SoundMixer68k.driven = true;
		TSound files = new TSound();
		OStack stack = HZ.stack();
		SoundMixer68k.Voice one = (SoundMixer68k.Voice) files.find(stack, "Long1").samples();
		int hash = Arrays.hashCode(one.left);
		check(files.playLooping(stack, "Long2"), "Long2 loops");
		for (int i = 3; i <= 6; i++) files.find(stack, "Long" + i);
		is(TSound.decodedFiles(), snds(1, 2, 3, 4, 5, 6), "six tunes");
		files.find(stack, "Long7"); files.find(stack, "Long8");
		is(TSound.decodedFiles(), snds(2, 4, 5, 6, 7, 8), "the ones played longest ago go, not the one that loops");
		is(Arrays.hashCode(((SoundMixer68k.Voice) files.find(stack, "Long1").samples()).left), hash, "read again as it was");
		files.stopLooping();
		short[] s = new short[1024];
		for (int i = 0; i < 20; i++) SoundMixer68k.get().render(s, 512);
		files.find(stack, "Long9");
		check(!TSound.decodedFiles().contains("SND_9002.data"), "stopped it goes: " + TSound.decodedFiles());
		List<String> tunes = TSound.decodedFiles();
		for (int i = 1; i <= 40; i++) files.find(stack, "Short" + i);
		List<String> now = TSound.decodedFiles();
		check(now.containsAll(tunes), "short sounds take no tune's place: " + now);
		is(now.size(), tunes.size() + 24, "the last 24 short ones");
	}
	private static List<String> snds(int... ids) { List<String> l = new ArrayList<>(); for (int i : ids) l.add("SND_" + (9000 + i) + ".data"); return l; }
}
