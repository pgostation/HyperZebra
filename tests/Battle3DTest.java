import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The parts of the 3D RPG sample's real-time battle (3D-RPG-SAMPLE-SPEC-ja.md §2.3, stage 3) put together as a stack's script
 * would: the boy walks to an enemy (walk3D … to model3D … within: it follows the enemy as it moves), the enemy drifts toward
 * him (walk3D on its own), in range the boy hits on his own each half second (stepFrame on the game loop, distance3D), out
 * of range he stops; an HP bar (a button put in the 3D space, billboard) follows the enemy; the special-move button hits
 * every enemy near (nodesNear3D) and then waits (cooldown); the enemy at 0 HP is gone and the battle is won. (A node held in a
 * variable is deleted by do "delete" && n: delete n empties the variable, as in HyperCard.)
 */
public class Battle3DTest {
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
			if (sim.posts.get(i).toLowerCase().contains("error")) throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void run(PlayerSim sim, double seconds) {
		long end = sim.nanoTime() + Math.round(seconds * 1e9);
		while (sim.nanoTime() < end) sim.turns(1);
	}
	private static void noErrors(PlayerSim sim, int from) {
		for (int i = from; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error")) throw new AssertionError("script error: " + sim.posts.get(i));
	}
	private static String lines(String... l) {
		StringBuilder sb = new StringBuilder();
		for (String s : l) { if (sb.length() > 0) sb.append(" & return & "); sb.append('"').append(s.replace("\"", "\" & quote & \"")).append('"'); }
		return sb.toString();
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-battle3d");
		Path folder = dir.resolve("Battle.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,8,8");
		msg(sim, "set the rotation of camera3D \"Eye\" to -45,0,0");
		msg(sim, "create light3D \"Moon\"");
		msg(sim, "create model3D \"Field\"");
		msg(sim, "set the primitive of model3D \"Field\" to \"plane 6,6\"");
		msg(sim, "set the walkable of model3D \"Field\" to true");
		msg(sim, "create model3D \"Boy\"");
		msg(sim, "set the primitive of model3D \"Boy\" to \"box 0.3,0.9,0.3\"");
		msg(sim, "set the position of model3D \"Boy\" to -4,0,0");
		msg(sim, "set the walkSpeed of model3D \"Boy\" to 2");
		for (String w : new String[]{"Wisp 1", "Wisp 2"}) {
			msg(sim, "create model3D \"" + w + "\"");
			msg(sim, "set the primitive of model3D \"" + w + "\" to \"sphere 0.25\"");
			msg(sim, "set the emissive of model3D \"" + w + "\" to 120,200,255");
			msg(sim, "set the walkSpeed of model3D \"" + w + "\" to 0.6");
		}
		msg(sim, "set the position of model3D \"Wisp 1\" to 4,0,0");
		msg(sim, "set the position of model3D \"Wisp 2\" to 4,0,1.5");
		// the HP bar over Wisp 1: a button put in the 3D space, facing the camera
		msg(sim, "doMenu \"New Button\"");
		msg(sim, "set the name of last card button to \"HP\"");
		msg(sim, "set the style of card button \"HP\" to opaque");
		msg(sim, "set the rect of card button \"HP\" to 0,0,60,8");
		msg(sim, "set the space3D of card button \"HP\" to world");
		msg(sim, "set the billboard of card button \"HP\" to true");
		// the special move
		msg(sim, "doMenu \"New Button\"");
		msg(sim, "set the name of last card button to \"Special\"");
		msg(sim, "set the rect of card button \"Special\" to 420,280,500,330");
		msg(sim, "set the cooldown of card button \"Special\" to 3");
		CorePlayerTest.msg(sim, "set the script of card button \"Special\" to " + lines(
			"on mouseUp",
			"  repeat for each line n in nodesNear3D(\"Boy\", 3, \"Wisp\")",
			"    hurt n, 15",
			"  end repeat",
			"end mouseUp"));
		CorePlayerTest.msg(sim, "set the script of this card to " + lines(
			"on hurt n, amount",
			"  global gHP, gWon",
			"  put the short name of n into w",
			"  add amount to gHP[w]",
			"  if gHP[w] >= 30 then",
			"    do \"delete\" && n",
			"    if w is \"Wisp 1\" then hide card button \"HP\"",
			"    if nodesNear3D(0,0,0, 100, \"Wisp\") is empty then put true into gWon",
			"  end if",
			"end hurt",
			"on stepFrame dt",
			"  global gAtk, gHP, gHits",
			"  put line 1 of nodesNear3D(\"Boy\", 100, \"Wisp\") into foe",
			"  if foe is empty then exit stepFrame",
			"  -- the enemies drift toward the boy",
			"  repeat for each line w in nodesNear3D(\"Boy\", 100, \"Wisp\")",
			"    if not the walking of w then walk3D w to model3D \"Boy\" within 0.8",
			"  end repeat",
			"  -- the boy goes to the nearest one; in range he hits it each half second",
			"  if distance3D(\"Boy\", foe) <= 1.6 then",
			"    if the walking of model3D \"Boy\" then stop walk3D model3D \"Boy\"",
			"    add dt to gAtk",
			"    if gAtk >= 0.5 then",
			"      subtract 0.5 from gAtk",
			"      add 1 to gHits",
			"      hurt foe, 5",
			"    end if",
			"  else",
			"    put 0 into gAtk",
			"    if not the walking of model3D \"Boy\" then walk3D model3D \"Boy\" to foe within 1.2",
			"  end if",
			"  if there is a model3D \"Wisp 1\" then",
			"    get the position of model3D \"Wisp 1\"",
			"    set the position3D of card button \"HP\" to item 1 of it, item 2 of it + 0.7, item 3 of it",
			"    set the width of card button \"HP\" to max(1, 60 - gHP[\"Wisp 1\"] * 2)",
			"  end if",
			"end stepFrame"));
		msg(sim, "choose browse tool");
		int from = sim.posts.size();

		// the boy and the enemies come together; the boy's walk follows the enemy that moves
		run(sim, 1.0);
		check(fn(sim, "the walking of model3D \"Boy\"").equals("true"), "the boy walks to the enemy");
		run(sim, 3.0);
		noErrors(sim, from);
		float d = Float.parseFloat(fn(sim, "distance3D(\"Boy\", \"Wisp 1\")"));
		check(d <= 1.7f, "they met: " + d);
		int hits = Integer.parseInt(fn(sim, "gHits"));
		check(hits >= 1, "in range, he hits on his own: " + hits);
		// the HP bar follows the enemy and gets shorter
		String bar = fn(sim, "the position3D of card button \"HP\"");
		String w1 = fn(sim, "the position of model3D \"Wisp 1\"");
		check(Math.abs(Float.parseFloat(bar.split(",")[0]) - Float.parseFloat(w1.split(",")[0])) < 0.05f, "the bar over the enemy: " + bar + " / " + w1);
		check(Integer.parseInt(fn(sim, "the width of card button \"HP\"")) < 60, "the bar shorter: " + fn(sim, "the width of card button \"HP\""));

		// the special move: both enemies near take 15, then the button waits
		int before = Integer.parseInt(fn(sim, "gHits"));
		String hp1 = fn(sim, "gHP[\"Wisp 1\"]");
		sim.click(460, 305);
		noErrors(sim, from);
		check(Double.parseDouble(fn(sim, "the cooldownLeft of card button \"Special\"")) > 2, "the special move waits");
		String hp1after = fn(sim, "gHP[\"Wisp 1\"]");
		check(fn(sim, "there is a model3D \"Wisp 1\"").equals("false") || Integer.parseInt(hp1after) >= Integer.parseInt(hp1) + 15, "the special hit Wisp 1: " + hp1 + " → " + hp1after);
		sim.click(460, 305); // (waiting: nothing)
		run(sim, 6);
		noErrors(sim, from);
		check(fn(sim, "gWon").equals("true"), "every enemy gone: won (" + fn(sim, "gHits") + " hits)");
		check(fn(sim, "there is a model3D \"Wisp 1\"").equals("false") && fn(sim, "the visible of card button \"HP\"").equals("false"), "the enemy and its bar gone");
		check(Integer.parseInt(fn(sim, "gHits")) > before, "more hits after the special");
		System.out.println("Battle3DTest ok");
	}
}
