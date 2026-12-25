import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What 3D Mix Bug Hunt (samples, tools/3d-mix-sample) found, fixed Nov 30 2026, on the player's loop:
 * a sphere asking for millions of pieces is refused (it ran out of memory); the boards of a hidden panel are not hit; a
 * template3D is not a button's behavior; delete me in a node's script deletes the node; a stepFrame that ends in an error
 * gets no more steps until its script changes (not an error every step); an error in a handler called inside try is caught
 * and the caller goes on (it stopped silently); "card button 1 is among …" reads the among; a missing node's property names
 * the node; small numbers print short; no joint to itself, no negative collider; physics settings saved while physics is none.
 */
public class Mix3DFixesTest {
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
	/** the error a line gives (its first line), or "" */
	private static String error(PlayerSim sim, String line) {
		CorePlayerTest.msg(sim, "global gErr");
		msg(sim, "put empty into gErr");
		CorePlayerTest.msg(sim, "try" + "\n" + line + "\n" + "catch e" + "\n" + "put line 1 of e into gErr" + "\n" + "end try");
		return fn(sim, "gErr");
	}
	private static int errorsSince(PlayerSim sim, int from) {
		int n = 0;
		for (int i = from; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror")) n++;
		return n;
	}
	private static void run(PlayerSim sim, long nanos) {
		long end = sim.nanoTime() + nanos;
		while (sim.nanoTime() < end) sim.turns(1);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-mix3d");
		Path folder = dir.resolve("Mix.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create model3D \"V\"");

		// too many pieces: refused (it ran out of memory when drawn); the most is fine
		check(error(sim, "set the primitive of model3D \"V\" to \"sphere 1,100000,100000\"").contains("512"), "a sphere of 100000 pieces is refused");
		check(error(sim, "set the primitive of model3D \"V\" to \"capsule 0.2,0.3,600,4\"").contains("512"), "a capsule of 600 pieces round too");
		msg(sim, "set the primitive of model3D \"V\" to \"sphere 1,512,256\"");
		check(fn(sim, "the primitive of model3D \"V\"").equals("sphere 1,512,256"), "the most pieces are kept");
		msg(sim, "set the primitive of model3D \"V\" to \"box 0.5,0.5,0.5\"");

		// no joint to itself, no negative collider; a compound collider with an at still reads
		check(error(sim, "set the jointTo of model3D \"V\" to \"V\"").contains("itself"), "a joint to itself is refused");
		check(!error(sim, "set the collider of model3D \"V\" to \"box -1,1,1\"").isEmpty(), "a negative collider is refused");
		msg(sim, "set the collider of model3D \"V\" to \"box 0.5,0.1,0.5; sphere 0.2 at 0,-0.4,0\"");

		// small numbers print short (not the double's whole binary value), and physics settings are saved while physics is none
		msg(sim, "set the mass of model3D \"V\" to 0.0003");
		check(fn(sim, "the mass of model3D \"V\"").equals("0.0003"), "0.0003 prints as it is: " + fn(sim, "the mass of model3D \"V\""));
		msg(sim, "set the friction of model3D \"V\" to 0.9");

		// a missing node's property names it
		String missing = error(sim, "get the position of model3D \"Nope\"");
		check(missing.contains("Nope"), "a missing node's property names it: " + missing);
		check(fn(sim, "there is a model3D \"Nope\"").equals("false"), "there is a … still answers false");

		// the boards of a hidden panel are not hit
		msg(sim, "create button \"Plate\"");
		msg(sim, "set the rect of button \"Plate\" to 0,0,120,40");
		msg(sim, "set the space3D of button \"Plate\" to world");
		msg(sim, "set the position3D of button \"Plate\" to 0,1.6,0");
		msg(sim, "set the script of button \"Plate\" to \"on mouseUp\" & return & \"global gHit\" & return & \"put 1 into gHit\" & return & \"end mouseUp\"");
		msg(sim, "create panel \"Group\"");
		msg(sim, "set the panel of button \"Plate\" to \"Group\"");
		String at = fn(sim, "screenLoc3D(0,1.6,0)");
		int x = Integer.parseInt(at.split(",")[0].trim()), y = Integer.parseInt(at.split(",")[1].trim());
		msg(sim, "global gHit");
		msg(sim, "put 0 into gHit");
		msg(sim, "hide panel \"Group\"");
		sim.click(x, y);
		check(fn(sim, "gHit").equals("0"), "a hidden panel's board is not hit");
		msg(sim, "show panel \"Group\"");
		sim.click(x, y);
		check(fn(sim, "gHit").equals("1"), "shown again, it is");

		// a template3D is not a button's behavior
		msg(sim, "create model3D \"Proto\"");
		msg(sim, "create template3D \"ProtoT\" from model3D \"Proto\"");
		check(error(sim, "set the behavior of button \"Plate\" to \"ProtoT\"").contains("template3D"), "a template3D is not a button's behavior");

		// "card button N is among …": the among is read, not taken into the number
		check(fn(sim, "the short name of card button 1 is among the items of \"Plate,X\"").equals("true"), "card button 1 is among: " + fn(sim, "the short name of card button 1 is among the items of \"Plate,X\""));
		check(fn(sim, "the number of card button 1 is not among the items of \"0\"").equals("true"), "card button 1 … is not among");

		// an error in a handler called inside try: caught, and the caller goes on
		msg(sim, "set the script of this card to \"on boom\" & return & \"  foo bar baz\" & return & \"end boom\"");
		CorePlayerTest.msg(sim, "global gTry" + "\n" + "put empty into gTry" + "\n" + "try" + "\n" + "boom" + "\n" + "put \"not caught\" into gTry" + "\n" +
			"catch e" + "\n" + "put \"caught\" into gTry" + "\n" + "end try" + "\n" + "put \" and on\" after gTry");
		check(fn(sim, "gTry").equals("caught and on"), "a handler's error inside try is caught and the caller goes on: " + fn(sim, "gTry"));

		// delete me in a node's own script deletes the node
		msg(sim, "create model3D \"Doomed\"");
		msg(sim, "set the script of model3D \"Doomed\" to \"on killMe\" & return & \"  delete me\" & return & \"end killMe\"");
		msg(sim, "send \"killMe\" to model3D \"Doomed\"");
		check(fn(sim, "there is a model3D \"Doomed\"").equals("false"), "delete me deletes the node");

		// a stepFrame that ends in an error: one error, then no more steps until the script changes
		msg(sim, "create model3D \"Faulty\"");
		int from = sim.posts.size();
		CorePlayerTest.msg(sim, "set the script of model3D \"Faulty\" to \"on stepFrame dt\" & return & \"  foo bar baz\" & return & \"end stepFrame\"");
		run(sim, 1_000_000_000L);
		check(errorsSince(sim, from) == 1, "one error, not one a step: " + errorsSince(sim, from));
		msg(sim, "set the script of model3D \"Faulty\" to \"on stepFrame dt\" & return & \"  set the uSteps of me to the uSteps of me + 1\" & return & \"end stepFrame\"");
		run(sim, 500_000_000L);
		check(Integer.parseInt(fn(sim, "the uSteps of model3D \"Faulty\"")) > 0, "a fixed script gets its steps again");
		msg(sim, "delete model3D \"Faulty\"");

		// saved and opened again: the physics settings of a node whose physics is none
		OStack st = HZ.stack();
		String card = fn(sim, "the short id of this card");
		st.changed = true;
		check(st.saveXML != null ? st.saveXML.saveStackNow() : XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go card id " + card);
		check(fn(sim, "the mass of model3D \"V\"").equals("0.0003") && fn(sim, "the friction of model3D \"V\"").equals("0.9"),
			"mass and friction kept with physics none: " + fn(sim, "the mass of model3D \"V\""));
		System.out.println("Mix3DFixesTest ok");
		System.exit(0);
	}
}
