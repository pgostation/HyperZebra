import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Sounds placed in 3D (Scene3DSound, 3D-BASIC-SPEC-ja.md §4.5): play "Bleep" at model3D … gives the host a voice of its own,
 * as loud in both ears straight ahead of the camera, in the left ear on the left, quieter far away and silent past the
 * node's soundRange, its soundVolume on top; the gains follow the node as it moves; the sound of a node, looping, one
 * sound a node, play stop at a node and play stop, a node hidden stops, a sound that is not there; saved.
 */
public class Sound3DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror")) throw new AssertionError(expression + " → " + sim.posts.get(i));
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression);
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error")) throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static float[] gains(String node) {
		for (OShape sh : HZ.stack().curCard.shapeList) if (sh.scene3d != null) for (ONode3D n : sh.scene3d.nodes) if (n.name.equals(node)) return Scene3DSound.gainsOf(n);
		Scene3DPart w = Scene3DWorld.shown(HZ.stack().curCard);
		if (w != null) for (ONode3D n : w.shownNodes()) if (n.name.equals(node)) return Scene3DSound.gainsOf(n);
		return null;
	}
	private static String lastVoice(PlayerSim sim) { return sim.voices.isEmpty() ? "" : sim.voices.get(sim.voices.size() - 1); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-sound3d");
		Path folder = dir.resolve("Sound3D.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		java.io.File sndFile = new java.io.File(HZ.stack().file.getParentFile(), "SND_9001.data");
		Files.write(sndFile.toPath(), CorePlayerTest.snd(22050, 60, 22050));
		HZ.stack().rsrc.addResource(9001, "SND", "Bleep", "SND_9001.data", "0", "0");
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,0,0");
		msg(sim, "create model3D \"Bell\"");
		msg(sim, "set the position of model3D \"Bell\" to 0,0,-2");

		// straight ahead, 2 m: as loud in both ears, half as loud as at 1 m
		msg(sim, "play \"Bleep\" at model3D \"Bell\" looping");
		check(sim.voices.size() >= 2 && sim.voices.get(0).equals("start 1 1 looping"), "the host is given a voice of its own: " + sim.voices);
		float[] g = gains("Bell");
		check(g != null && Math.abs(g[0] - g[1]) < 1e-3 && Math.abs(g[0] - 0.5f) < 1e-3, "ahead at 2 m: both ears, half: " + (g == null ? null : g[0] + "," + g[1]));
		check(lastVoice(sim).startsWith("gains 1 0.500 0.500"), "the gains told the host: " + lastVoice(sim));
		check(fn(sim, "the sound3D of model3D \"Bell\"").equals("Bleep"), "the sound of the node");
		// to the left: the left ear; after the node moves the gains follow by themselves
		msg(sim, "set the position of model3D \"Bell\" to -1,0,0");
		sim.turns(5);
		g = gains("Bell");
		check(g[0] > 0.99f && g[1] < 0.01f, "on the left: the left ear: " + g[0] + "," + g[1]);
		msg(sim, "set the position of model3D \"Bell\" to 3,0,0");
		sim.turns(5);
		g = gains("Bell");
		check(g[1] > 0.3f && g[1] < 0.34f && g[0] < 0.01f, "on the right at 3 m: the right ear, a third: " + g[0] + "," + g[1]);
		// the camera turned to face it: ahead again
		msg(sim, "set the rotation of camera3D \"Eye\" to 0,-90,0");
		sim.turns(5);
		g = gains("Bell");
		check(Math.abs(g[0] - g[1]) < 0.01f, "the camera turned to it: both ears: " + g[0] + "," + g[1]);
		msg(sim, "set the rotation of camera3D \"Eye\" to 0,0,0");
		// its volume and range
		msg(sim, "set the soundVolume of model3D \"Bell\" to 50");
		msg(sim, "set the position of model3D \"Bell\" to 0,0,-1");
		sim.turns(5);
		g = gains("Bell");
		check(Math.abs(g[0] - 0.5f) < 1e-3, "soundVolume 50 at 1 m: half: " + g[0]);
		msg(sim, "set the soundRange of model3D \"Bell\" to 5");
		msg(sim, "set the position of model3D \"Bell\" to 0,0,-6");
		sim.turns(5);
		g = gains("Bell");
		check(g[0] == 0 && g[1] == 0, "past its range: silent: " + g[0]);
		check(fn(sim, "the soundVolume of model3D \"Bell\"").equals("50") && fn(sim, "the soundRange of model3D \"Bell\"").equals("5"), "volume and range read back");
		// looping, it goes on past its length (1 s)
		long t0 = sim.now;
		while (sim.now - t0 < 1_500_000_000L) sim.turns(1);
		check(fn(sim, "the sound3D of model3D \"Bell\"").equals("Bleep"), "a looping sound goes on");
		// one sound a node; play stop at the node
		msg(sim, "play \"Bleep\" at model3D \"Bell\"");
		check(sim.voices.contains("stop 1") && sim.voices.contains("start 2 1"), "a new sound stops the node's last: " + sim.voices);
		msg(sim, "play stop at model3D \"Bell\"");
		check(lastVoice(sim).equals("stop 2") && fn(sim, "the sound3D of model3D \"Bell\"").equals("done"), "play stop at the node: " + lastVoice(sim));
		// not looping: done after its length
		msg(sim, "play \"Bleep\" at model3D \"Bell\"");
		t0 = sim.now;
		while (sim.now - t0 < 1_200_000_000L) sim.turns(1);
		check(fn(sim, "the sound3D of model3D \"Bell\"").equals("done"), "played once, it is done");
		// play stop stops them all; a hidden node's sound stops
		msg(sim, "play \"Bleep\" at model3D \"Bell\" looping");
		msg(sim, "play stop");
		check(fn(sim, "the sound3D of model3D \"Bell\"").equals("done"), "play stop stops the 3D sounds too");
		msg(sim, "play \"Bleep\" at model3D \"Bell\" looping");
		msg(sim, "hide model3D \"Bell\"");
		sim.turns(5);
		check(fn(sim, "the sound3D of model3D \"Bell\"").equals("done") && lastVoice(sim).startsWith("stop "), "hidden, its sound stops: " + lastVoice(sim));
		msg(sim, "show model3D \"Bell\"");
		// from the node's own script: at me; a sound that is not there
		msg(sim, "set the script of model3D \"Bell\" to \"on mouseUp\" & return & \"play \" & quote & \"Bleep\" & quote & \" at me\" & return & \"end mouseUp\"");
		msg(sim, "send mouseUp to model3D \"Bell\"");
		check(fn(sim, "the sound3D of model3D \"Bell\"").equals("Bleep"), "play … at me in the node's script");
		msg(sim, "do \"play \" & quote & \"Nothing\" & quote & \" at model3D \" & quote & \"Bell\" & quote & return & \"put the result into msg\"");
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: Couldn't load sound"), "a sound that is not there: " + sim.posts.get(sim.posts.size() - 1));
		// leaving the card stops it
		msg(sim, "play \"Bleep\" at model3D \"Bell\" looping");
		CorePlayerTest.msg(sim, "go next card");
		sim.turns(5);
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "the sound3D of model3D \"Bell\"").equals("done"), "leaving the card stops the node's sound");
		// saved
		OStack st = HZ.stack();
		st.changed = true;
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "the soundVolume of model3D \"Bell\"").equals("50") && fn(sim, "the soundRange of model3D \"Bell\"").equals("5"), "volume and range are kept");
		// closing the stack stops it (a game's music played at its camera went on after the stack was closed: Hozuki Night)
		msg(sim, "play \"Bleep\" at model3D \"Bell\" looping");
		check(fn(sim, "the sound3D of model3D \"Bell\"").equals("Bleep"), "playing before the close");
		PCARD.stopStackSounds();
		check(fn(sim, "the sound3D of model3D \"Bell\"").equals("done") && lastVoice(sim).startsWith("stop "), "closing the stack stops the 3D sounds: " + lastVoice(sim));
		System.out.println("Sound3DTest ok");
	}
}
