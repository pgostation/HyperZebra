import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 3D part templates (template3D, 3D-BASIC-SPEC-ja.md §8, 0.3): made from a model (its script becomes the template's, the model
 * one of its models), models made from it on another card's scene (its shape, material and properties, a new id), one script
 * for them all (me is the model, a change reaches every one), a model's own script first, the template property, delete only
 * when no model uses it, saved and opened again.
 */
public class Template3DTest {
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
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("answer:") || sim.posts.get(i).toLowerCase().contains("error")) return sim.posts.get(i);
		return null;
	}
	private static void click(PlayerSim sim, String point) {
		String[] xy = fn(sim, "screenLoc3D(" + point + ")").split(",");
		sim.click(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
		sim.turns(5);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-template3d");
		Path folder = dir.resolve("Enemies.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String first = fn(sim, "the id of this card");
		msg(sim, "create scene3D \"Field\"");
		msg(sim, "set the rect of scene3D \"Field\" to 0,0,320,240");
		msg(sim, "create model3D \"Goblin\"");
		msg(sim, "set the primitive of model3D \"Goblin\" to \"capsule 0.3,0.4,16,6\"");
		msg(sim, "set the color of model3D \"Goblin\" to 40,160,60");
		msg(sim, "set the scale of model3D \"Goblin\" to 1.5");
		msg(sim, "set the script of model3D \"Goblin\" to \"on mouseUp\" & return & \"global gHits\" & return & \"put the short name of me & comma after gHits\" & return & \"end mouseUp\"");

		// a template of the goblin
		msg(sim, "create template3D \"Goblin\" from model3D \"Goblin\"");
		check(fn(sim, "it").matches("template3D id \\d+"), "it: the template: " + fn(sim, "it"));
		check(fn(sim, "the name of template3D \"Goblin\"").contains("Goblin"), "a template3D by name");
		check(fn(sim, "the script of model3D \"Goblin\"").isEmpty(), "the model's script moved to the template");
		check(fn(sim, "the script of template3D \"Goblin\"").contains("on mouseUp"), "the template's script");
		check(fn(sim, "the template of model3D \"Goblin\"").equals("template3D \"Goblin\""), "the model is one of the template's: " + fn(sim, "the template of model3D \"Goblin\""));

		// models made from it on another card's scene
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String second = fn(sim, "the id of this card");
		msg(sim, "create scene3D \"Cave\"");
		msg(sim, "set the rect of scene3D \"Cave\" to 0,0,320,240");
		msg(sim, "create model3D \"G1\" from template3D \"Goblin\"");
		check(fn(sim, "it").startsWith("model3D id"), "it: the new model: " + fn(sim, "it"));
		msg(sim, "create model3D from template3D 1");
		msg(sim, "set the position of model3D 2 to 1.5,0,0");
		check(fn(sim, "the name of model3D 2").contains("Goblin"), "unnamed: the template's name");
		check(fn(sim, "the primitive of model3D \"G1\"").startsWith("capsule") && fn(sim, "the color of model3D \"G1\"").equals("40,160,60")
			&& fn(sim, "the scale of model3D \"G1\"").equals("1.5"), "the template's shape, colour and scale");
		check(!fn(sim, "the id of model3D 1").equals(fn(sim, "the id of model3D 2")), "each a new id");

		// one script for all: me is the model clicked
		msg(sim, "put empty into gHits");
		click(sim, "0,0,0");
		click(sim, "1.5,0,0");
		check(fn(sim, "gHits").equals("G1,Goblin,"), "the template's handler runs with me the model: " + fn(sim, "gHits"));
		msg(sim, "set the script of template3D \"Goblin\" to \"on mouseUp\" & return & \"global gHits\" & return & \"put \" & quote & \"new \" & quote & \" & the short name of me & comma after gHits\" & return & \"end mouseUp\"");
		msg(sim, "put empty into gHits");
		click(sim, "0,0,0");
		check(fn(sim, "gHits").equals("new G1,"), "a change to the template reaches every model: " + fn(sim, "gHits"));
		// a model's own handler first; pass on to the template
		msg(sim, "set the script of model3D \"G1\" to \"on mouseUp\" & return & \"global gHits\" & return & \"put \" & quote & \"own \" & quote & \" after gHits\" & return & \"pass mouseUp\" & return & \"end mouseUp\"");
		msg(sim, "put empty into gHits");
		click(sim, "0,0,0");
		check(fn(sim, "gHits").equals("own new G1,"), "the model's own handler, then the template's: " + fn(sim, "gHits"));

		// the template property; delete
		msg(sim, "set the template of model3D 2 to empty");
		check(fn(sim, "the template of model3D 2").isEmpty() && fn(sim, "the primitive of model3D 2").startsWith("capsule"), "no template: the shape stays");
		msg(sim, "set the template of model3D 2 to \"Goblin\"");
		check(fn(sim, "the template of model3D 2").equals("template3D \"Goblin\""), "set by name");
		String e = error(sim, "delete template3D \"Goblin\"");
		check(e != null && fn(sim, "the name of template3D \"Goblin\"").contains("Goblin"), "not deleted while models use it: " + e);
		e = error(sim, "create model3D from template3D \"Orc\"");
		check(e != null, "no such template: " + e);

		// saved and opened again
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), java.nio.charset.StandardCharsets.UTF_8);
		check(xml.contains("<prototype3d>"), "the template's node is kept");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + second);
		check(fn(sim, "the template of model3D \"G1\"").equals("template3D \"Goblin\""), "the template comes back");
		msg(sim, "put empty into gHits");
		click(sim, "1.5,0,0");
		check(fn(sim, "gHits").equals("new Goblin,"), "and its script: " + fn(sim, "gHits"));
		msg(sim, "create model3D \"G3\" from template3D \"Goblin\"");
		check(fn(sim, "the color of model3D \"G3\"").equals("40,160,60"), "a model from the saved template");
		CorePlayerTest.msg(sim, "go " + first);
		check(fn(sim, "the template of model3D \"Goblin\"").equals("template3D \"Goblin\""), "the first model too");
		// in a card's own 3D space (no scene3D part): it names the new model as a plain create does, and can be used as a reference
		// (it was "card model3D id n of card scene3D id 0": the space's hidden part, which no reference reaches)
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create model3D \"G4\" from template3D \"Goblin\"");
		String made = fn(sim, "it");
		check(made.matches("card model3D id \\d+"), "it in a card's space: " + made);
		msg(sim, "put it into tGob");
		msg(sim, "set the position of tGob to 1,2,3");
		check(fn(sim, "the position of model3D \"G4\"").equals("1,2,3"), "it used as the model's reference");
		System.out.println("Template3DTest ok");
	}
}
