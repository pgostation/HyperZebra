import java.nio.file.Files;
import java.nio.file.Path;

/** beep, dial, speak, the voices, the speech and stop speech in the web player (PlayerSpeech, DialTones): the text, its language and the voice go to the
 *  browser's speech engine, and a script can wait for its end. Run by test.sh. */
public class PlayerSpeechTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
	static PlayerSim sim;
	static String run(String line) { CorePlayerTest.msg(sim, line); return sim.spoken.isEmpty() ? "" : sim.spoken.get(sim.spoken.size() - 1); }

	/** How much of a frequency is in the samples (Goertzel) */
	static double tone(short[] s, double hz) {
		double k = 2 * Math.cos(2 * Math.PI * hz / DialTones.RATE), a = 0, b = 0;
		for (int i = 0; i < DialTones.RATE / 10; i++) { double c = s[i] + k * a - b; b = a; a = c; }
		return a * a + b * b - k * a * b;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzspeech");
		Path stack = dir.resolve("Talk.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		sim = PlayerSim.open(stack.toString(), "en");
		OCard card = HZ.stack().curCard;
		HZ.stack().setScript(""); if (card.bg != null) card.bg.setScript("");
		card.setScript("on tWait\nglobal gOut\nput the speech into gOut\nspeak \"One\"\nput \",\" & the speech after gOut\nwait 5 ticks\nstop speech\nput \",\" & the speech after gOut\nend tWait");

		// no voices: the text goes with its language; MacinTalk's commands are taken out
		check(run("speak \"Hello \" & 3").equals("|en|Hello 3"), "speak: " + sim.spoken);
		check(run("speak \"こんにちは\"").equals("|ja-JP|こんにちは"), "kana: " + sim.spoken);
		check(run("speak \"東京\"").equals("|han|東京"), "kanji: " + sim.spoken);
		check(run("speak \"Grüße\"").equals("||Grüße"), "another language: " + sim.spoken);
		check(run("speak \"[[rate 150]]Hi [[emph +]]there\"").equals("|en|Hi  there"), "commands: " + sim.spoken);
		int n = sim.spoken.size();
		run("speak \"[[slnc 500]]\"");
		check(sim.spoken.size() == n, "only commands say nothing: " + sim.spoken);
		CorePlayerTest.msg(sim, "put the voices into gVoices");
		check(CorePlayerTest.global("gVoices").isEmpty(), "no voices: " + CorePlayerTest.global("gVoices"));

		// the browser's voices by name, the classic ones, a kind of voice; one it does not have: its default
		sim.speechVoices = "Samantha\ten-US\nMicrosoft David - English (United States)\ten-US\nKyoko\tja-JP\nOtoya (Enhanced)\tja-JP\nFred\ten-US";
		CorePlayerTest.msg(sim, "put the number of lines in the voices && line 6 of the voices into gVoices");
		check(CorePlayerTest.global("gVoices").equals("7 まさこ"), "the voices: " + CorePlayerTest.global("gVoices"));
		check(run("speak \"Hi\" with voice \"samantha\"").startsWith("Samantha|"), "by name: " + sim.spoken);
		check(run("speak \"Hi\" with \"Zarvox\"").startsWith("|en|"), "one it does not have: " + sim.spoken);
		check(run("speak \"はい\" with voice \"ひろし\"").equals("Otoya (Enhanced)|ja-JP|はい"), "a classic Japanese voice: " + sim.spoken);
		check(run("speak \"Hi\" with male voice").startsWith("Fred|"), "a male voice: " + sim.spoken);
		check(run("speak \"Hi\" with female voice").startsWith("Samantha|"), "a female voice: " + sim.spoken);

		// the speech, stop speech
		sim.speaking = false;
		CorePlayerTest.msg(sim, "tWait");
		check(CorePlayerTest.global("gOut").equals("done,speaking,done"), "the speech: " + CorePlayerTest.global("gOut"));
		check(sim.spoken.get(sim.spoken.size() - 1).equals("stop"), "stop speech: " + sim.spoken);
		// an empty text stops it too, as the desktop does
		run("speak \"Two\"");
		check(run("speak empty").equals("stop"), "speak empty: " + sim.spoken);

		// beep: one notice each to the page; dial: the touch-tones of the number's keys, at the dialingVolume, waited for
		int beeps = java.util.Collections.frequency(sim.posts, "beep: ");
		CorePlayerTest.msg(sim, "beep 3");
		check(java.util.Collections.frequency(sim.posts, "beep: ") == beeps + 3, "beep 3: " + sim.posts);
		check(DialTones.keys("(408) 996-1010 #*").equals("4089961010#*"), "keys: " + DialTones.keys("(408) 996-1010 #*"));
		short[] one = DialTones.samples("1");
		check(one.length == (int) (DialTones.RATE * 0.1) + (int) (DialTones.RATE * 0.06) && tone(one, 697) > 10 * tone(one, 770) && tone(one, 1209) > 10 * tone(one, 1336), "the tones of 1");
		int notes = sim.notes.size(), sounds = sim.sounds.size();
		long from = sim.nanoTime();
		CorePlayerTest.msg(sim, "dial \"555-1212\"");
		check(sim.notes.size() == notes + 1 && sim.sounds.get(sounds).contains(DialTones.samples("5551212").length + " mono"), "dial: " + sim.notes + sim.sounds);
		check(sim.nanoTime() - from >= 1_000_000_000L, "the script waits for the tones: " + (sim.nanoTime() - from));
		CorePlayerTest.msg(sim, "dial empty with modem \"ATZ\""); CorePlayerTest.msg(sim, "set the dialingVolume to 0"); CorePlayerTest.msg(sim, "dial 12");
		check(sim.notes.size() == notes + 1, "with modem, and at volume 0, nothing is heard: " + sim.notes);
		System.out.println("PlayerSpeechTest passed");
		Runtime.getRuntime().halt(0);
	}
}
