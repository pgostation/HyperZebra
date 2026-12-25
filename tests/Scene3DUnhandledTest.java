import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The 3D system messages with nothing to handle them end quietly, as HyperCard's own do (TUtil): the stepFrames already
 * queued when the card's stepFrame handler is taken away, enterTrigger3D / exitTrigger3D to a trigger and to a model and a
 * camera that have no script, and animationEnd3D to a model without a handler. No script error, no "Cannot interpret".
 */
public class Scene3DUnhandledTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	/** The player's loop for a while of its clock */
	private static void run(PlayerSim sim, long nanos) {
		long end = sim.nanoTime() + nanos;
		while (sim.nanoTime() < end) sim.turns(1);
	}
	/** What went to System.err (still printed too): a queued message's error is only printed there (TTalk.dispatch), not posted */
	private static final ByteArrayOutputStream ERR = new ByteArrayOutputStream();
	private static void teeErr() {
		PrintStream original = System.err;
		System.setErr(new PrintStream(new OutputStream() {
			@Override public void write(int b) { original.write(b); synchronized (ERR) { ERR.write(b); } }
			@Override public void write(byte[] b, int off, int len) { original.write(b, off, len); synchronized (ERR) { ERR.write(b, off, len); } }
			@Override public void flush() { original.flush(); }
		}, true, StandardCharsets.UTF_8));
	}
	private static int errMark() { synchronized (ERR) { return ERR.size(); } }
	private static String errSince(int mark) {
		byte[] all;
		synchronized (ERR) { all = ERR.toByteArray(); }
		return new String(all, mark, all.length - mark, StandardCharsets.UTF_8);
	}
	/** Where the posts and System.err are now */
	private static int[] mark(PlayerSim sim) { return new int[]{sim.posts.size(), errMark()}; }
	/** The parts that were not quiet (all of them are told at the end) */
	private static final List<String> PROBLEMS = new java.util.ArrayList<>();
	/** No script error posted or printed since {@code from} */
	private static void quiet(PlayerSim sim, int[] from, String what) {
		List<String> since = sim.posts.subList(from[0], sim.posts.size());
		for (String p : since)
			if (p.startsWith("scripterror") || p.contains("Cannot interpret") || p.startsWith("answer:")) { PROBLEMS.add(what + ": " + p); return; }
		String err = errSince(from[1]);
		int at = err.indexOf("Cannot interpret"), count = 0;
		for (int i = at; i >= 0; i = err.indexOf("Cannot interpret", i + 1)) count++;
		if (at >= 0) {
			int end = err.indexOf('\n', at);
			PROBLEMS.add(what + ": " + count + " x " + err.substring(at, end < 0 ? err.length() : end));
		}
	}
	private static int steps(PlayerSim sim) { String s = fn(sim, "gSteps"); return s.isEmpty() ? 0 : Integer.parseInt(s); }

	public static void main(String[] args) throws Exception {
		teeErr();
		Path dir = Files.createTempDirectory("hz-unhandled3d");
		Path glbFile = dir.resolve("moves.glb");
		Files.write(glbFile, GltfAnimationTest.model());
		Path folder = dir.resolve("Unhandled.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");

		// stepFrame: the card steps at 60 a second, then its handler is taken away while steps are on their way
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "set the rect of scene3D \"Stage\" to 0,0,320,240");
		msg(sim, "put 0 into gSteps");
		msg(sim, "set the script of this card to \"on stepFrame dt\" & return & \"global gSteps\" & return & \"add 1 to gSteps\" & return & \"end stepFrame\"");
		run(sim, 500_000_000L);
		check(steps(sim) > 10, "the card steps: " + steps(sim));
		int[] from = mark(sim);
		msg(sim, "set the script of this card to empty");
		run(sim, 1_500_000_000L);
		quiet(sim, from, "stepFrames left in the queue after the handler went");
		// a node's own handler taken away the same way
		msg(sim, "create model3D \"Runner\"");
		msg(sim, "set the script of model3D \"Runner\" to \"on stepFrame dt\" & return & \"set the position of me to (item 1 of the position of me + dt),0,0\" & return & \"end stepFrame\"");
		run(sim, 500_000_000L);
		check(Float.parseFloat(fn(sim, "item 1 of the position of model3D \"Runner\"")) > 0.2f, "the runner moved itself");
		from = mark(sim);
		msg(sim, "set the script of model3D \"Runner\" to empty");
		run(sim, 1_500_000_000L);
		quiet(sim, from, "a node's stepFrames after its handler went");
		msg(sim, "delete model3D \"Runner\"");

		// enterTrigger3D / exitTrigger3D: a trigger, a model and a camera, none with a script
		from = mark(sim);
		msg(sim, "create model3D \"Zone\"");
		msg(sim, "set the primitive of model3D \"Zone\" to \"box 0.5,0.5,0.5\"");
		msg(sim, "set the position of model3D \"Zone\" to 2,0,0");
		msg(sim, "set the trigger of model3D \"Zone\" to true");
		msg(sim, "hide model3D \"Zone\"");
		msg(sim, "create model3D \"Ball\"");
		msg(sim, "set the primitive of model3D \"Ball\" to \"sphere 0.5,16,8\"");
		msg(sim, "set the position of model3D \"Ball\" to 2,0,0");
		sim.turns(5);
		check(fn(sim, "the occupants of model3D \"Zone\"").startsWith("model3D"), "the ball is inside: " + fn(sim, "the occupants of model3D \"Zone\""));
		msg(sim, "set the position of model3D \"Ball\" to 6,0,0");
		sim.turns(5);
		msg(sim, "set the position of camera3D 1 to 2,0,0");
		sim.turns(5);
		check(fn(sim, "the occupants of model3D \"Zone\"").startsWith("camera3D"), "the camera is inside: " + fn(sim, "the occupants of model3D \"Zone\""));
		msg(sim, "set the position of camera3D 1 to 0,0,8");
		sim.turns(5);
		quiet(sim, from, "enterTrigger3D / exitTrigger3D with no handler");
		msg(sim, "delete model3D \"Zone\"");
		msg(sim, "delete model3D \"Ball\"");

		// animationEnd3D: a clip played once to its end, the model without a handler
		from = mark(sim);
		msg(sim, "create model3D \"M\" from file \"" + glbFile + "\"");
		msg(sim, "play animation \"Slide\" of model3D \"M\"");
		check(fn(sim, "the animationPlaying of model3D \"M\"").equals("true"), "playing");
		run(sim, 1_500_000_000L);
		sim.turns(10);
		check(fn(sim, "the animationPlaying of model3D \"M\"").equals("false"), "played to its end");
		quiet(sim, from, "animationEnd3D with no handler");

		// a message of a script's own still gets its error when nothing handles it
		from = mark(sim);
		CorePlayerTest.msg(sim, "send \"noSuchMessage3D\" to model3D \"M\"");
		sim.turns(5);
		boolean said = errSince(from[1]).contains("Cannot interpret nosuchmessage3d");
		for (String p : sim.posts.subList(from[0], sim.posts.size())) if (p.toLowerCase().contains("nosuchmessage3d")) said = true;
		check(said, "an unknown message is still an error: " + sim.posts.subList(from[0], sim.posts.size()));
		check(PROBLEMS.isEmpty(), "script errors for messages nothing handles:\n  " + String.join("\n  ", PROBLEMS));
		System.out.println("Scene3DUnhandledTest ok");
	}
}
