import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Ways of writing 3D in scripts (3D-BASIC-SPEC-ja.md §4.4): the clickNode3D / clickPoint3D / clickNormal3D with "the" (as
 * the clickLoc), bracketed references in expressions and handlers (model3D ("Enemy" & i), model3D id (k), there is a
 * model3D (…), a bracket followed by of scene3D … or of this card, material3D (n) of …, chunks and array elements in them), and OpenXTalk's dispatch in every stack: to a node or the card, with parameters, it = handled / passed /
 * unhandled (a passed or unhandled one is no error). A line of the nodes in a variable (model3D "x", emitter3D "y") reads as the node in the X of v.
 */
public class Script3DSyntaxTest {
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
	private static String script(String... lines) { return "\"" + String.join("\" & return & \"", lines).replace("'", "\" & quote & \"") + "\""; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-script3d");
		Path folder = dir.resolve("S.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create model3D \"Enemy1\"");
		msg(sim, "create model3D \"Enemy2\"");
		msg(sim, "set the position of model3D \"Enemy1\" to -1.5,0.5,0");
		msg(sim, "set the position of model3D \"Enemy2\" to 0,0.6,0");
		msg(sim, "set the color of model3D \"Enemy2\" to 200,40,40");

		// what the last picture cost (drawStats): triangles, pixels, milliseconds
		sim.turns(3);
		String[] stats = fn(sim, "the drawStats of this card").split(",");
		check(stats.length == 3 && Long.parseLong(stats[0]) >= 24 && Long.parseLong(stats[1]) > 0 && Double.parseDouble(stats[2]) >= 0,
			"the drawStats of this card: " + String.join(",", stats));

		// the clickNode3D after a click on a node
		int[] at; { String[] p = fn(sim, "screenLoc3D(0,0.6,0)").split(","); at = new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())}; }
		sim.click(at[0], at[1]);
		String id2 = fn(sim, "the id of model3D \"Enemy2\"");
		check(fn(sim, "the clickNode3D").startsWith("card model3D id " + id2), "the clickNode3D: " + fn(sim, "the clickNode3D"));
		check(fn(sim, "the clickNode3D").equals(fn(sim, "clickNode3D()")), "the same as clickNode3D()");
		check(fn(sim, "the clickPoint3D").split(",").length == 3 && fn(sim, "the clickNormal3D").split(",").length == 3, "the clickPoint3D, the clickNormal3D");

		// bracketed references
		msg(sim, "set the script of this card to " + script(
			"function where i", "return the position of model3D ('Enemy' & i)", "end where",
			"function nameOf k", "return the name of model3D id (k) & '!'", "end nameOf",
			"on fooBar a, b", "global gSum", "put a + b into gSum", "end fooBar",
			"on passMe", "pass passMe", "end passMe",
			"function tryAll", "dispatch 'fooBar' with 1, 2", "put it into r", "dispatch 'passMe'", "put comma & it after r",
			"dispatch 'nothingHere'", "put comma & it after r", "return r", "end tryAll"));
		check(fn(sim, "where(1)").equals("-1.5,0.5,0"), "model3D ('Enemy' & i) in a handler");
		check(fn(sim, "nameOf(" + id2 + ")").equals("card model3D \"Enemy2\"!"), "model3D id (k) in an expression");
		msg(sim, "put 1 into i");
		msg(sim, "set the position of model3D (\"Enemy\" & i) to 2,0,0");
		check(fn(sim, "the position of model3D \"Enemy1\"").equals("2,0,0"), "set … of model3D (…)");
		// a variable typed in the message box (a global there) names the node too
		msg(sim, "put the id of model3D \"Enemy2\" into tWho");
		msg(sim, "set the position of model3D id tWho to 0,0.7,0");
		check(fn(sim, "the position of model3D \"Enemy2\"").equals("0,0.7,0"), "set … of model3D id <message box variable>");
		msg(sim, "set the position of model3D id tWho to 0,0.6,0");
		check(fn(sim, "there is a model3D (\"Enemy\" & 2)").equals("true") && fn(sim, "there is a model3D (\"Enemy\" & 3)").equals("false"), "there is a model3D (…)");
		// a bracket followed by of (a scene3D window, the card), a material3D slot, nested and chunked brackets
		msg(sim, "create scene3D \"Win\"");
		msg(sim, "create model3D \"Inner\" in scene3D \"Win\"");
		msg(sim, "create template3D \"T1\" from model3D \"Enemy1\"");
		msg(sim, "put \"a,Enemy2\" into tList");
		msg(sim, "put \"Enemy1\" into tNames[2]");
		String[][] forms = {
			{"the name of model3D (\"In\" & \"ner\") of scene3D \"Win\"", "model3D \"Inner\""},
			{"the name of model3D (\"In\" & \"ner\") of scene3D (\"Wi\" & \"n\")", "model3D \"Inner\""},
			{"the name of model3D id (the id of model3D \"Inner\" of scene3D \"Win\") of scene3D \"Win\"", "model3D \"Inner\""},
			{"the name of model3D (\"Enemy\" & 1) of this card", "card model3D \"Enemy1\""},
			{"the name of model3D id (tWho) of this card", "card model3D \"Enemy2\""},
			{"the color of material3D (i) of model3D (\"Enemy\" & 1)", fn(sim, "the color of material3D 1 of model3D \"Enemy1\"")},
			{"the name of model3D (\"Enemy\" & (i + 1))", "card model3D \"Enemy2\""},
			{"the name of model3D (item 2 of tList)", "card model3D \"Enemy2\""},
			{"the name of model3D (tNames[2])", "card model3D \"Enemy1\""},
			{"the name of model3D (i + 1)", "card model3D \"Enemy2\""},
			{"the name of template3D (\"T\" & i)", "template3D \"T1\""},
			{"the name of model3D (\"Enemy\" & 1) & \"/\" & the name of model3D (\"Enemy\" & 2)", "card model3D \"Enemy1\"/card model3D \"Enemy2\""},
		};
		for (String[] f : forms) check(fn(sim, f[0]).equals(f[1]), f[0] + ": " + fn(sim, f[0]));

		// dispatch in an ordinary stack
		check(fn(sim, "tryAll()").equals("handled,passed,unhandled"), "it after dispatch: " + fn(sim, "tryAll()"));
		check(fn(sim, "gSum").equals("3"), "the parameters came with it");
		msg(sim, "set the script of model3D \"Enemy2\" to " + script("on hit n", "global gHit", "put n into gHit", "end hit"));
		msg(sim, "dispatch \"hit\" to model3D \"Enemy2\" with 7");
		check(fn(sim, "it").equals("handled") && fn(sim, "gHit").equals("7"), "dispatch to a node with a parameter");
		// a line of the nodes of this card in a variable (model3D "Enemy1"): its properties read, as a part's description does
		msg(sim, "global gN");
		msg(sim, "put line 1 of the nodes of this card into gN");
		check(fn(sim, "gN").startsWith("model3D"), "the nodes give model3D …: " + fn(sim, "gN"));
		check(fn(sim, "the short name of gN").equals("Enemy1"), "the short name of a node in a variable: " + fn(sim, "the short name of gN"));
		check(fn(sim, "the position of gN").equals(fn(sim, "the position of model3D \"Enemy1\"")), "the position of a node in a variable: " + fn(sim, "the position of gN"));
		check(fn(sim, "gN contains \"model3D\" and the template of gN is not empty").equals("true"), "the template of a node in a variable, in an and: " + fn(sim, "gN contains \"model3D\" and the template of gN is not empty") + " / " + fn(sim, "the template of gN"));
		// an emitter's line too (emitter3D "Burst": the nodes after spawn): its name and position read, as a model's do
		msg(sim, "create emitter3D \"Burst\" from preset \"sparkle\"");
		msg(sim, "put line (the number of lines of the nodes of this card) of the nodes of this card into gN");
		check(fn(sim, "gN").startsWith("emitter3D"), "the nodes give emitter3D …: " + fn(sim, "gN"));
		check(fn(sim, "the short name of gN").equals("Burst"), "the short name of an emitter in a variable: " + fn(sim, "the short name of gN"));
		check(fn(sim, "the position of gN").equals(fn(sim, "the position of emitter3D \"Burst\"")), "the position of an emitter in a variable: " + fn(sim, "the position of gN"));
		System.out.println("Script3DSyntaxTest ok");
	}
}
