import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * The git text form of 3D scenes (3D-BASIC-SPEC-ja.md §6.1): a card's 3D space and a scene3D part are written one child a
 * line, and StackText keeps their nodes as JSON (world3d.json, shape-N.scene3d.json: one block a node, the attributes in
 * their order, child elements as XML text) and the nodes' scripts as .hts files; put together again it is the same XML,
 * and a stack opened from the text form has the same nodes. A changed node changes only its own block.
 */
public class StackText3DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression);
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error")) throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static String script(String... lines) { return "\"" + String.join("\" & return & \"", lines) + "\""; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-stacktext3d");
		Path folder = dir.resolve("T.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the short id of this card");
		msg(sim, "create model3D \"Box\"");
		msg(sim, "set the color of model3D \"Box\" to 220,30,30");
		msg(sim, "set the script of model3D \"Box\" to " + script("on mouseUp", "beep", "end mouseUp"));
		msg(sim, "set the uNote of model3D \"Box\" to \"a <note> & \" & quote & \"quotes\" & quote");
		msg(sim, "create light3D \"Lamp\"");
		msg(sim, "set the skyColor of this card to 10,20,30");
		msg(sim, "create scene3D \"Window\"");
		msg(sim, "create model3D \"Gem\" in scene3D \"Window\"");
		msg(sim, "set the script of model3D \"Gem\" to " + script("on mouseUp", "put 1 into gemmy", "end mouseUp"));
		OStack st = HZ.stack();
		st.changed = true;
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		byte[] xml = Files.readAllBytes(folder.resolve("_stack.xml"));
		String text = new String(xml, StandardCharsets.UTF_8);
		check(text.contains("<world3d>\n<scene3d"), "the 3D space is written one child a line");

		Map<String, byte[]> files = StackText.split(xml);
		String cdir = "cards/" + cardId + "/";
		check(files.containsKey(cdir + "world3d.json"), "the 3D space's nodes as JSON: " + files.keySet().stream().filter(k -> k.startsWith(cdir)).toList());
		String json = new String(files.get(cdir + "world3d.json"), StandardCharsets.UTF_8);
		check(json.contains("\"name\": \"Box\"") && json.contains("\"name\": \"Lamp\""), "its nodes in it:\n" + json);
		check(json.contains("<userProps>") && json.contains("a &lt;note&gt; &amp;"), "a node's custom properties kept as XML text:\n" + json);
		check(json.indexOf("\"node3d\"") != json.lastIndexOf("\"node3d\""), "one block a node");
		check(files.containsKey(cdir + "world3d/node-1.hts"), "a node's script in its own file");
		check(new String(files.get(cdir + "world3d/node-1.hts"), StandardCharsets.UTF_8).equals("on mouseUp\nbeep\nend mouseUp\n"), "the script itself");
		String cardXml = new String(files.get(cdir + "card.xml"), StandardCharsets.UTF_8);
		check(cardXml.contains("hz-json=\"world3d.json\"") && !cardXml.contains("node3d"), "card.xml points to the JSON:\n" + cardXml);
		String shapeJson = files.keySet().stream().filter(k -> k.startsWith(cdir) && k.endsWith(".scene3d.json")).findFirst().orElse(null);
		check(shapeJson != null, "a scene3D part's nodes as JSON too: " + files.keySet().stream().filter(k -> k.startsWith(cdir)).toList() + "\n" + files.entrySet().stream().filter(e -> e.getKey().startsWith(cdir + "shape")).map(e -> new String(e.getValue(), StandardCharsets.UTF_8)).toList());
		check(new String(files.get(shapeJson), StandardCharsets.UTF_8).contains("\"name\": \"Gem\""), "the window's node in it");

		// put together again: the same XML
		byte[] again = StackText.assemble(files::get);
		check(new String(again, StandardCharsets.UTF_8).equals(StackText.canonical(xml)), "the text form gives the same stack");
		check(StackText.paths(files::get).contains(cdir + "world3d.json") && StackText.paths(files::get).contains(cdir + "world3d/node-1.hts"), "its files are the text form's");

		// a node changed: only its block of the JSON changes
		msg(sim, "set the position of model3D \"Box\" to 1,2,3");
		st.changed = true;
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "saved again");
		Map<String, byte[]> files2 = StackText.split(Files.readAllBytes(folder.resolve("_stack.xml")));
		String json2 = new String(files2.get(cdir + "world3d.json"), StandardCharsets.UTF_8);
		String[] a = json.split("\n"), b = json2.split("\n");
		int changed = 0;
		for (int i = 0; i < Math.min(a.length, b.length); i++) if (!a[i].equals(b[i])) changed++;
		check(a.length == b.length && changed == 1, "one line of the JSON changed: " + changed);

		// opened from the text form: the same nodes and scripts
		Path textForm = dir.resolve("Text.hzb");
		Files.createDirectories(textForm);
		for (Map.Entry<String, byte[]> e : files2.entrySet()) {
			Path p = textForm.resolve(e.getKey());
			Files.createDirectories(p.getParent());
			Files.write(p, e.getValue());
		}
		for (String f : new String[]{"ICON_30001.png"}) if (Files.exists(folder.resolve(f))) Files.copy(folder.resolve(f), textForm.resolve(f));
		sim = PlayerSim.open(textForm.toString());
		CorePlayerTest.msg(sim, "go card id " + cardId);
		check(fn(sim, "the position of model3D \"Box\"").equals("1,2,3") && fn(sim, "the color of model3D \"Box\"").equals("220,30,30"), "the box from the text form");
		check(fn(sim, "the script of model3D \"Box\"").contains("beep"), "its script from its .hts");
		check(fn(sim, "the skyColor of this card").equals("10,20,30"), "the space's settings");
		check(fn(sim, "the script of model3D \"Gem\" of scene3D \"Window\"").contains("gemmy"), "the window's node and script");
		System.out.println("StackText3DTest ok");
	}
}
