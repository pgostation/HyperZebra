import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Shared behaviors in the player core (the browser player's engine, PlayerSim): saved and opened again with the same ids,
 *  then exported for the Web and run from the exported stack. */
public class BehaviorPlayerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String run(PlayerSim sim, String line) {
		CorePlayerTest.msg(sim, "global log");
		CorePlayerTest.msg(sim, "put empty into log");
		CorePlayerTest.msg(sim, line);
		return CorePlayerTest.global("log");
	}

	/** Two buttons with one behavior, a panel with another, the card after them; me / the target / locals logged */
	static String path(PlayerSim sim) {
		return run(sim, "send \"probe\" to button \"One\"") + "|" + run(sim, "send \"probe\" to button \"Two\"")
			+ "|" + run(sim, "send \"count\" to button \"One\"") + run(sim, "send \"count\" to button \"One\"") + run(sim, "send \"count\" to button \"Two\"");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-behavior-player");
		Path folder = dir.resolve("Behaviors.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard card = stack.curCard;
		CorePlayerTest.msg(sim, "doMenu \"New Button\""); CorePlayerTest.msg(sim, "doMenu \"New Button\""); CorePlayerTest.msg(sim, "choose browse tool");
		OButton one = card.btnList.get(card.btnList.size() - 2), two = card.btnList.get(card.btnList.size() - 1);
		one.name = "One"; two.name = "Two";
		CorePlayerTest.msg(sim, "create panel \"Box\"");
		OPanel box = card.getPanel("Box");
		one.panelId = box.id; two.panelId = box.id;
		OBehavior shared = OBehavior.create(stack, "Shared",
			"local n\non probe\nglobal log\nput \"beh:\" & the short name of me & \";\" after log\npass probe\nend probe\n"
			+ "on count\nadd 1 to n\nglobal log\nput the short name of me & n & \";\" after log\nend count");
		OBehavior boxBehavior = OBehavior.create(stack, "BoxBehavior",
			"on probe\nglobal log\nput \"box:\" & the short name of me & \"/\" & the short name of the target & \";\" after log\npass probe\nend probe");
		one.setScript("on probe\nglobal log\nput \"own;\" after log\npass probe\nend probe");
		card.setScript("on probe\nglobal log\nput \"card;\" after log\nend probe");
		CorePlayerTest.msg(sim, "set the behavior of button \"One\" to \"Shared\"");
		CorePlayerTest.msg(sim, "set the behavior of button \"Two\" to \"Shared\"");
		CorePlayerTest.msg(sim, "set the behavior of panel \"Box\" to \"BoxBehavior\"");
		String expected = "own;beh:One;box:Box/One;card;|beh:Two;box:Box/Two;card;|One1;One2;Two1;";
		check(expected.equals(path(sim)), "player core path: " + path(sim));

		//saved and opened again: the same ids and assignments, the same path (script locals start again)
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		check(stack.saveXML.saveStackNow(), "saved");
		String xml = Files.readString(stack.file.toPath(), StandardCharsets.UTF_8);
		check(xml.contains("<behaviors") && xml.contains("name=\"Shared\""), "the stack file has the definitions");
		int cardId = card.id;
		OStack reopened = new OStack(null); reopened.rsrc = new Rsrc(reopened); HZ.setStack(reopened);
		check(HeadlessStacks.open(reopened, folder.toString(), false), "saved stack opens");
		CorePlayerTest.msg(sim, "go card id " + cardId);
		check(reopened.behaviors.size() == 2 && OBehavior.byId(reopened, shared.id) != null && OBehavior.byId(reopened, boxBehavior.id) != null, "definitions read back by id");
		check(reopened.curCard.GetBtnbyId(one.id).behaviorId == shared.id && reopened.curCard.getPanel("Box").behaviorId == boxBehavior.id, "assignments read back");
		check(expected.equals(path(sim)), "path after reopening: " + path(sim));

		//exported for the Web: the exported stack has them and runs them in the core
		File player = Files.createDirectory(dir.resolve("player")).toFile();
		for (String file : WebExport.PLAYER_FILES) Files.writeString(new File(player, file).toPath(), "<html lang=\"en\">test</html>");
		File out = dir.resolve("web").toFile();
		WebExport.export(reopened, player, out);
		File exported = new File(out, WebExport.stackFileName(reopened));
		try (ZipFile zip = new ZipFile(exported)) {
			String web = new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
			check(web.contains("<behaviors") && web.contains("<behavior>" + shared.id + "</behavior>"), "Web export keeps the behaviors");
			check(WebAotBuild.scripts(web).stream().anyMatch(s -> s.contains("on count")), "ahead-of-time compiling sees the behavior scripts");
		}
		OStack web = new OStack(null); web.rsrc = new Rsrc(web); HZ.setStack(web);
		check(HeadlessStacks.open(web, exported.toString(), false), "exported stack opens");
		CorePlayerTest.msg(sim, "go card id " + cardId);
		check(expected.equals(path(sim)), "path in the exported stack: " + path(sim));
		System.out.println("BehaviorPlayerTest OK");
	}
}
