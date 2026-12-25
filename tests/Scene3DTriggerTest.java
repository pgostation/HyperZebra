import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Triggers (3D-BASIC-SPEC-ja.md §4.4, 0.3): a hidden trigger box and a ball its own stepFrame rolls through it on the player's
 * clock: enterTrigger3D and exitTrigger3D to the trigger (the ball's long id) and to the ball (the trigger's), at the times the
 * boxes meet and part; the occupants of the trigger; a camera set inside; a model hidden inside leaves; the trigger saved.
 */
public class Scene3DTriggerTest {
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
	private static void run(PlayerSim sim, long nanos) {
		long end = sim.nanoTime() + nanos;
		while (sim.nanoTime() < end) sim.turns(1);
	}
	private static float ballX(PlayerSim sim) { return Float.parseFloat(fn(sim, "item 1 of the position of model3D \"Ball\"")); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-trigger3d");
		Path folder = dir.resolve("Triggers.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "set the rect of scene3D \"Stage\" to 0,0,320,240");
		msg(sim, "put empty into gLog");
		// a trigger box half a metre each way at x 2, hidden
		msg(sim, "create model3D \"Zone\"");
		msg(sim, "set the primitive of model3D \"Zone\" to \"box 0.5,0.5,0.5\"");
		msg(sim, "set the position of model3D \"Zone\" to 2,0,0");
		msg(sim, "set the trigger of model3D \"Zone\" to true");
		msg(sim, "hide model3D \"Zone\"");
		msg(sim, "set the script of model3D \"Zone\" to \"on enterTrigger3D who\" & return & \"global gLog\" & return & \"put \\\"zone in:\\\" & who & return after gLog\" & return & \"end enterTrigger3D\" & return & \"on exitTrigger3D who\" & return & \"global gLog\" & return & \"put \\\"zone out:\\\" & who & return after gLog\" & return & \"end exitTrigger3D\"".replace("\\\"", "\" & quote & \""));
		// a ball (half a metre round) rolling along x at a metre a second
		msg(sim, "create model3D \"Ball\"");
		msg(sim, "set the primitive of model3D \"Ball\" to \"sphere 0.5,16,8\"");
		msg(sim, "set the script of model3D \"Ball\" to \"on stepFrame dt\" & return & \"set the position of me to (item 1 of the position of me + dt),0,0\" & return & \"end stepFrame\" & return & \"on enterTrigger3D t\" & return & \"global gLog\" & return & \"put \\\"ball in:\\\" & t & return after gLog\" & return & \"end enterTrigger3D\"".replace("\\\"", "\" & quote & \""));
		check(fn(sim, "the trigger of model3D \"Zone\"").equals("true"), "the trigger");
		String ball = "model3D id " + fn(sim, "the id of model3D \"Ball\""), zone = "model3D id " + fn(sim, "the id of model3D \"Zone\"");

		// before: the boxes meet at x 1 (ball 0.5 + zone 0.5 from 2)
		while (ballX(sim) < 0.8f) sim.turns(1);
		check(fn(sim, "gLog").isEmpty(), "not yet: " + fn(sim, "gLog"));
		while (ballX(sim) < 1.2f) sim.turns(1);
		String log = fn(sim, "gLog");
		check(log.contains("zone in:" + ball) && log.contains("ball in:" + zone), "in: to the trigger and to the ball: " + log + " / " + sim.posts.subList(Math.max(0, sim.posts.size() - 12), sim.posts.size()));
		check(fn(sim, "the occupants of model3D \"Zone\"").startsWith("model3D"), "the occupants: " + fn(sim, "the occupants of model3D \"Zone\""));
		check(!log.contains("out"), "not out yet");
		while (ballX(sim) < 3.2f) sim.turns(1);
		log = fn(sim, "gLog");
		check(log.contains("zone out:" + ball), "out past x 3: " + log);
		check(log.indexOf("zone in:" + ball) == log.lastIndexOf("zone in:" + ball), "in once: " + log);
		check(fn(sim, "the occupants of model3D \"Zone\"").isEmpty(), "nothing inside now");

		// a camera set inside; a model hidden inside leaves
		msg(sim, "put empty into gLog");
		msg(sim, "set the script of model3D \"Ball\" to empty");
		msg(sim, "set the position of camera3D 1 to 2,0,0");
		sim.turns(3);
		check(fn(sim, "gLog").contains("zone in:camera3D id"), "a camera comes in: " + fn(sim, "gLog"));
		msg(sim, "set the position of model3D \"Ball\" to 2,0,0");
		sim.turns(3);
		check(fn(sim, "gLog").contains("zone in:" + ball), "set inside: in");
		msg(sim, "hide model3D \"Ball\"");
		sim.turns(3);
		check(fn(sim, "gLog").contains("zone out:" + ball), "hidden: out: " + fn(sim, "gLog"));

		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		check(new String(Files.readAllBytes(folder.resolve("_stack.xml")), java.nio.charset.StandardCharsets.UTF_8).contains("trigger=\"true\""), "the trigger is saved");
		System.out.println("Scene3DTriggerTest ok");
	}
}
