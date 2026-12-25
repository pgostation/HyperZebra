import java.nio.file.Files;
import java.nio.file.Path;

/**
 * HyperCard 2.4's built-in Movie XCMD in the browser 68K player (MovieWindows, MoviePlayer68k; TQTMovie on the desktop), on
 * the browser's parts of the 68K VM (-Dhz.portable68k=true): open movie and Movie make a window over the card, centred,
 * stopped at its first frame, with openMovie; movie N and its properties; play moves the frames on the player's clock,
 * pause and set the currTime stop it, loop starts it again; a click in it sends mouseDownInMovie / mouseUpInMovie; close
 * movie takes it away with closeMovie; a movie with only sound has no window and plays through the mixer; a missing file is
 * told in the result.
 */
public class CorePlayerMovieTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static String eval(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "probe " + TTalk.quoteLiteral(expr));
		return CorePlayerTest.global("gResult");
	}
	/** turns until the player's clock is that much further on */
	static void advance(PlayerSim sim, long millis) {
		long end = sim.nanoTime() + millis * 1_000_000L;
		while (sim.nanoTime() < end) sim.turns(1);
	}

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		Path dir = Files.createTempDirectory("hzplayermovie");
		Path main = dir.resolve("Main.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), main);
		Files.copy(TestData.file("quicktime/video/video-rle-8.mov").toPath(), dir.resolve("Clip.mov"));
		Files.copy(TestData.file("quicktime/video/._video-rle-8.mov").toPath(), dir.resolve("._Clip.mov")); // its movie resource
		Files.createDirectories(dir.resolve("BGMs"));
		Files.copy(TestData.file("quicktime/audio/audio-twos16.mov").toPath(), dir.resolve("BGMs").resolve("Tune.mov"));
		Files.copy(TestData.file("quicktime/audio/._audio-twos16.mov").toPath(), dir.resolve("BGMs").resolve("._Tune.mov"));
		Externals68k.Runner.current = new PlayerExternals68k();
		PlayerSim sim = PlayerSim.open(main.toString());
		TTalk.lockErrorDialogs = true;
		check(MoviePlayer.current != null, "the 68K player has movies");
		OStack st = HZ.stack();
		st.setScript("on probe e\nglobal gResult\nput value(e) into gResult\nend probe\n"
			+ "on openMovie n, i\nglobal gLog\nput \"open \" & n & \" \" & i & \";\" after gLog\nend openMovie\n"
			+ "on closeMovie n, i\nglobal gLog\nput \"close \" & n & \" \" & i & \";\" after gLog\nend closeMovie\n"
			+ "on mouseDownInMovie n, i, p\nglobal gLog\nput \"down \" & n & \" \" & p & \";\" after gLog\nend mouseDownInMovie\n"
			+ "on mouseUpInMovie n, i, p\nglobal gLog\nput \"up \" & n & \" \" & p & \";\" after gLog\nend mouseUpInMovie\n"
			+ "on missingMovie\nglobal gR\nopen movie \"No Such.mov\"\nput the result into gR\nend missingMovie");
		st.curCard.setScript("");
		CorePlayerTest.msg(sim, "put empty into gLog");

		// open movie: a window, centred on the card, stopped at the start
		CorePlayerTest.msg(sim, "open movie \"Clip.mov\"");
		sim.turns(5);
		check(eval(sim, "the number of movies").equals("1"), "one movie: " + eval(sim, "the number of movies"));
		check(CorePlayerTest.global("gLog").startsWith("open Clip.mov "), "openMovie with its name and id: " + CorePlayerTest.global("gLog"));
		OWindow w = MovieWindows.scriptWindows().get(0);
		MovieWindows.Playback pb = MovieWindows.of(w);
		PictureWindows.Pict p = pb.pict;
		check(p != null && p.visible && p.width == pb.movie.width() && p.width > 0, "a window the movie's size, on show");
		check(Math.abs(p.left + p.outerWidth() / 2 - st.width / 2) <= 1 && Math.abs(p.top + p.outerHeight() / 2 - st.height / 2) <= 1, "centred: " + p.left + "," + p.top);
		check(eval(sim, "the rate of movie 1").equals("0") && eval(sim, "the currTime of movie \"Clip.mov\"").equals("0"), "stopped at the start");
		int duration = Integer.parseInt(eval(sim, "the duration of movie 1")), scale = Integer.parseInt(eval(sim, "the timeScale of movie 1"));
		check(duration > 0 && scale > 0, "a duration " + duration + " in " + scale + " a second");
		long length = duration * 1000L / scale;
		check(eval(sim, "the loc of movie 1").equals(p.left + "," + p.top), "the loc of the window: its top left");
		// on the screen: the movie's first frame
		int cx = p.contentX() + p.width / 2, cy = p.contentY() + p.height / 2;
		HzImage first = pb.movie.frameAt(0);
		check((sim.image.getRGB(cx, cy) & 0xffffff) == (first.argb[(p.height / 2) * first.width + p.width / 2] & 0xffffff), "the first frame on the screen");

		// play: the frames follow the clock
		CorePlayerTest.msg(sim, "play movie 1");
		check(eval(sim, "the rate of movie 1").equals("1"), "playing");
		java.util.Set<HzImage> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		long half = Math.max(50, length / 2);
		for (long t = 0; t < half; t += 20) { advance(sim, 20); seen.add(p.image); }
		long now = Long.parseLong(eval(sim, "the currTime of movie 1"));
		check(now > 0 && now < duration, "it went on: " + now + " of " + duration);
		check(seen.size() >= 2, "the frames changed as it played: " + seen.size());
		// pause, set the currTime
		CorePlayerTest.msg(sim, "pause movie 1");
		long paused = Long.parseLong(eval(sim, "the currTime of movie 1"));
		advance(sim, 200);
		check(eval(sim, "the currTime of movie 1").equals(Long.toString(paused)) && eval(sim, "the rate of movie 1").equals("0"), "paused stays");
		CorePlayerTest.msg(sim, "set the currTime of movie 1 to " + duration / 4);
		check(Long.parseLong(eval(sim, "the currTime of movie 1")) == duration / 4, "set the currTime: " + eval(sim, "the currTime of movie 1"));
		// to the end: a one-shot stops there; a loop goes round
		CorePlayerTest.msg(sim, "play movie 1");
		advance(sim, length + 200);
		check(eval(sim, "the rate of movie 1").equals("0") && eval(sim, "the currTime of movie 1").equals(Integer.toString(duration)), "it stopped at the end");
		CorePlayerTest.msg(sim, "set the loop of movie 1 to true");
		CorePlayerTest.msg(sim, "play movie 1");
		advance(sim, length + 200);
		check(eval(sim, "the rate of movie 1").equals("1") && eval(sim, "the loop of movie 1").equals("true"), "looping goes on");
		CorePlayerTest.msg(sim, "pause movie 1");

		// a click in the movie
		CorePlayerTest.msg(sim, "put empty into gLog");
		sim.click(p.contentX() + 3, p.contentY() + 4);
		sim.turns(5);
		check(CorePlayerTest.global("gLog").equals("down Clip.mov 3,4;up Clip.mov 3,4;"), "mouseDownInMovie / mouseUpInMovie: " + CorePlayerTest.global("gLog"));

		// set the loc, hide and show
		CorePlayerTest.msg(sim, "set the loc of movie 1 to 10,30");
		check(p.left == 10 && p.top == 30, "moved: " + p.left + "," + p.top);
		CorePlayerTest.msg(sim, "hide movie 1");
		check(!p.visible, "hidden");
		CorePlayerTest.msg(sim, "show movie 1");
		check(p.visible, "shown");

		// close movie: away, with closeMovie
		CorePlayerTest.msg(sim, "put empty into gLog");
		CorePlayerTest.msg(sim, "close movie 1");
		sim.turns(5);
		check(eval(sim, "the number of movies").equals("0") && !PictureWindows.list.contains(p), "closed");
		check(CorePlayerTest.global("gLog").startsWith("close Clip.mov "), "closeMovie: " + CorePlayerTest.global("gLog"));

		// a movie with only sound: in the BGMs folder beside the stack, no window, its sound through the mixer
		CorePlayerTest.msg(sim, "Movie \"Tune.mov\", \"windoid\", \"0,0\", \"invisible\"");
		check(eval(sim, "the number of movies").equals("1"), "the sound movie is movie 1");
		MovieWindows.Playback tune = MovieWindows.of(MovieWindows.scriptWindows().get(0));
		check(tune.pict == null && !tune.movie.hasVideo(), "no window for a movie without video");
		long before = sim.audioFrames;
		CorePlayerTest.msg(sim, "play movie \"Tune.mov\"");
		advance(sim, 300);
		// (the mixer is sent its sound by the real clock, a little ahead: PlayerExternals68k.audio)
		check(sim.audioFrames - before >= 2048 && sim.audioPeak > 100, "its sound plays: " + (sim.audioFrames - before) + " frames, peak " + sim.audioPeak);
		check(tune.durationMillis() > 300 && eval(sim, "the rate of movie 1").equals("1"), "still playing (" + tune.durationMillis() + " ms)");
		advance(sim, tune.durationMillis());
		check(eval(sim, "the rate of movie 1").equals("0"), "stopped at its end");
		CorePlayerTest.msg(sim, "close movie \"Tune.mov\"");
		check(eval(sim, "the number of movies").equals("0"), "closed");

		// a file that is not there
		CorePlayerTest.msg(sim, "missingMovie");
		check(CorePlayerTest.global("gR").contains("No Such.mov") && eval(sim, "the number of movies").equals("0"), "the result tells the file is not there: " + CorePlayerTest.global("gR"));
		// Web exports unpack the stack into its own folder. Keep resolving files inside it as on the desktop.
		Path clips=Files.createDirectories(main.resolve("Clips"));
		Path embedded=clips.resolve("Embedded.mov");
		Files.copy(TestData.file("quicktime/video/video-rle-8.mov").toPath(),embedded);
		Files.copy(TestData.file("quicktime/video/._video-rle-8.mov").toPath(),clips.resolve("._Embedded.mov"));
		Path packed=dir.resolve("Embedded.hzb");
		StackBundle.packFolder(main.toFile(),packed.toFile());
		Externals68k.Runner.current=new PlayerExternals68k();
		HeadlessStacks.unpack=true;
		PlayerSim bundled=PlayerSim.open(packed.toString());
		OStack bundle=HZ.stack();
		CorePlayerTest.msg(bundled,"open movie \":Clips:Embedded.mov\"");
		check(MovieWindows.scriptWindows().size()==1 &&
			MovieWindows.find(":Clips:Embedded.mov",bundle).toPath().startsWith(bundle.file.toPath().getParent()),
			"a Movie XCMD path can name a movie inside its packed stack");
		CorePlayerTest.msg(bundled,"close movie 1");
		System.out.println("CorePlayerMovieTest OK");
		System.exit(0);
	}
}
