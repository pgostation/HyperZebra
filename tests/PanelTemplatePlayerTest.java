import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Panel templates (OPanelTemplate) in the player core: a stepper saved as a template, inserted twice on one card and on the
 *  background, clicked independently, a shared behavior edited for both, saved and opened again, the source panel deleted,
 *  missing references diagnosed with nothing left behind, exported for the Web and run there. */
public class PanelTemplatePlayerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static void msg(PlayerSim sim, String line) { CorePlayerTest.msg(sim, line); }
	static String eval(PlayerSim sim, String expr) {
		msg(sim, "global probe");
		msg(sim, "put empty into probe");
		msg(sim, "global probe; put (" + expr + ") into probe");
		return CorePlayerTest.global("probe");
	}
	static String value(PlayerSim sim, String panel) { return eval(sim, "field \"Value\" of panel \"" + panel + "\"") + "/" + eval(sim, "the data \"value\" of panel \"" + panel + "\""); }
	/** insert panel template t into this card [as p] from a handler of the stack, the error in the global err */
	static void attempt(PlayerSim sim, String t, String p) {
		msg(sim, "global err; put empty into err");
		msg(sim, "send \"tryInsert \" & quote & \"" + t + "\" & quote & \",\" & quote & \"" + p + "\" & quote to this stack");
	}
	static final String TRY = "on tryInsert t, p\n  global err\n  try\n    if p is empty then insert panel template t into this card\n"
		+ "    else insert panel template t into this card as p\n  catch e\n    put e into err\n  end try\nend tryInsert";
	static void click(PlayerSim sim, String button, String panel) { msg(sim, "click at the loc of button \"" + button + "\" of panel \"" + panel + "\""); }

	static final String BEHAVIOR = "on step delta\n  setValue (the data \"value\" of me + delta)\nend step\n"
		+ "on setValue n\n  put max(the data \"min\" of me, min(the data \"max\" of me, n)) into n\n  set the data \"value\" of me to n\n  put n into field \"Value\" of me\nend setValue";

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-panel-template");
		Path folder = dir.resolve("Templates.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		TTalk.lockErrorDialogs = true;
		msg(sim, "doMenu \"New Card\"");
		OCard card = stack.curCard;
		int cardId = card.id;
		stack.setScript(String.join("\n", stack.scriptList) + "\n" + TRY);

		//the stepper: a field "Value" between "-" and "+", its data and a shared behavior on the panel
		msg(sim, "create panel \"Stepper\"");
		OPanel stepper = card.getPanel("Stepper");
		msg(sim, "create button \"-\" in panel \"Stepper\"");
		msg(sim, "create field \"Value\" in panel \"Stepper\"");
		msg(sim, "create button \"+\" in panel \"Stepper\"");
		msg(sim, "set the rect of button \"-\" to 20,40,60,70");
		msg(sim, "set the rect of field \"Value\" to 64,40,124,70");
		msg(sim, "set the rect of button \"+\" to 128,40,168,70");
		msg(sim, "set the script of button \"-\" to \"on mouseUp\" & return & \"step -1\" & return & \"end mouseUp\"");
		msg(sim, "set the script of button \"+\" to \"on mouseUp\" & return & \"step 1\" & return & \"end mouseUp\"");
		msg(sim, "set the data of panel \"Stepper\" to {value: 1, min: 0, max: 10}");
		msg(sim, "put 1 into field \"Value\"");
		msg(sim, "set the myColor of panel \"Stepper\" to \"teal\"");
		msg(sim, "set the role of button \"+\" to \"increment\"");
		OBehavior behavior = OBehavior.create(stack, "StepperBehavior", BEHAVIOR);
		msg(sim, "set the behavior of panel \"Stepper\" to \"StepperBehavior\"");
		//the panel's own script names a member without "of me": written as "of me" in the template, and reported
		stepper.setScript("on refresh\n  put the data \"value\" of me into field \"Value\"\nend refresh");
		check(stepper.members().size() == 3, "stepper members: " + stepper.members().size());

		OPanelTemplate.Registration reg = OPanelTemplate.register(stepper, "Stepper");
		OPanelTemplate template = reg.template;
		check(template.memberCount == 3 && template.panelName.equals("Stepper"), "template snapshot");
		check(reg.notes.stream().anyMatch(n -> n.contains("field \"Value\" of me")), "unscoped member name reported: " + reg.notes);
		check(stepper.getScriptText().contains("into field \"Value\"\n"), "the panel itself is not rewritten");
		boolean dup = false;
		try { OPanelTemplate.register(stepper, "stepper"); } catch (xTalkException e) { dup = true; }
		check(dup && stack.panelTemplates.size() == 1, "template names are unique ignoring case");

		//two on the same card: new ids, the names given, it = the long id
		msg(sim, "global ids; insert panel template \"Stepper\" into this card as \"Quantity\"; put it into ids");
		msg(sim, "global ids; insert panel template \"Stepper\" into this card as \"Repeat Count\"; put return & it after ids");
		String ids = CorePlayerTest.global("ids");
		OPanel quantity = card.getPanel("Quantity"), repeat = card.getPanel("Repeat Count");
		check(quantity != null && repeat != null, "both inserted");
		check(ids.equals(quantity.getLongId() + "\n" + repeat.getLongId()), "it is the long id: " + ids);
		check(quantity.id != stepper.id && repeat.id != quantity.id, "new panel ids");
		java.util.Set<Integer> partIds = new java.util.HashSet<>();
		for (OObject p : card.partsList) check(partIds.add(p.id), "part ids are unique on the card");
		check(quantity.members().size() == 3 && repeat.members().size() == 3, "members copied");
		for (OObject m : quantity.members()) check(stepper.members().stream().noneMatch(s -> s.id == m.id), "members get new ids");
		check(quantity.members().get(0).name.equals("-") && quantity.members().get(1).name.equals("Value"), "member names and order kept");
		check(quantity.behaviorId == behavior.id, "the behavior is the same definition");
		check(eval(sim, "the myColor of panel \"Quantity\"").equals("teal") && eval(sim, "the role of button \"+\" of panel \"Repeat Count\"").equals("increment"), "custom properties copied");
		check(quantity.getScriptText().contains("field \"Value\" of me"), "the inserted script uses of me");
		//an explicit name that is taken is an error and adds nothing
		int panels = card.panelList.size(), parts = card.partsList.size();
		attempt(sim, "Stepper", "quantity");
		check(CorePlayerTest.global("err").contains("quantity") && card.panelList.size() == panels && card.partsList.size() == parts, "a taken name adds nothing: " + CorePlayerTest.global("err"));
		//no name: the template's panel name, numbered when taken
		msg(sim, "insert panel template \"Stepper\" into this card");
		msg(sim, "insert panel template \"Stepper\" into this card");
		check(card.getPanel("Stepper 2") != null && card.getPanel("Stepper 3") != null, "numbered names: " + card.panelList);
		msg(sim, "delete panel \"Stepper 2\""); msg(sim, "delete panel \"Stepper 3\"");

		//side by side; a click changes its own panel only
		msg(sim, "set the topLeft of panel \"Quantity\" to 20,100");
		msg(sim, "set the topLeft of panel \"Repeat Count\" to 20,160");
		check(quantity.getTop() == 100 && repeat.getTop() == 160, "moved: " + quantity.getTop() + "," + repeat.getTop());
		click(sim, "+", "Quantity"); click(sim, "+", "Quantity");
		click(sim, "-", "Repeat Count");
		check(value(sim, "Quantity").equals("3/3"), "Quantity: " + value(sim, "Quantity"));
		check(value(sim, "Repeat Count").equals("0/0"), "Repeat Count: " + value(sim, "Repeat Count"));
		click(sim, "-", "Repeat Count");
		check(value(sim, "Repeat Count").equals("0/0"), "the minimum holds: " + value(sim, "Repeat Count"));
		check(value(sim, "Stepper").equals("1/1"), "the source panel is untouched: " + value(sim, "Stepper"));

		//the behavior edited: both use it at once
		behavior.setScript(BEHAVIOR.replace("+ delta)", "+ delta * 2)"));
		click(sim, "+", "Quantity"); click(sim, "+", "Repeat Count");
		check(value(sim, "Quantity").equals("5/5") && value(sim, "Repeat Count").equals("2/2"), "edited behavior: " + value(sim, "Quantity") + " " + value(sim, "Repeat Count"));
		//a label and data changed in one stay there; the next insert has the template's
		msg(sim, "set the name of button \"+\" of panel \"Quantity\" to \"More\"");
		msg(sim, "set the data \"max\" of panel \"Quantity\" to 99");
		msg(sim, "insert panel template \"Stepper\" into this card as \"Third\"");
		check(eval(sim, "the short name of button 2 of panel \"Third\"").equals("+") && eval(sim, "the data \"max\" of panel \"Third\"").equals("10")
			&& value(sim, "Third").equals("1/1") && card.getPanel("Third").getTop() == 40, "the next insert has the registered values");
		check(eval(sim, "the short name of button 2 of panel \"Quantity\"").equals("More"), "the label stays in its panel");

		//the background: its own new ids, clickable
		msg(sim, "insert panel template \"Stepper\" into this background as \"Bg Stepper\"");
		OPanel bgStepper = card.bg.getPanel("Bg Stepper");
		check(bgStepper != null && bgStepper.members().size() == 3 && bgStepper.owner == card.bg, "inserted into the background");
		msg(sim, "set the topLeft of panel \"Bg Stepper\" to 200,100");
		msg(sim, "click at the loc of bkgnd button \"+\" of panel \"Bg Stepper\"");
		check(eval(sim, "the data \"value\" of panel \"Bg Stepper\"").equals("3"), "background stepper: " + eval(sim, "the data \"value\" of panel \"Bg Stepper\""));

		//the source panel and its parts deleted: the template still inserts
		for (OObject m : stepper.members()) { card.partsList.remove(m); card.btnList.remove(m); card.fldList.remove(m); }
		msg(sim, "delete panel \"Stepper\"");
		check(card.getPanel("Stepper") == null, "source deleted");
		msg(sim, "insert panel template \"Stepper\" into this card as \"After Delete\"");
		check(card.getPanel("After Delete") != null && card.getPanel("After Delete").members().size() == 3, "inserted after the source was deleted");
		msg(sim, "delete panel \"After Delete\"");

		//saved and opened again: the template, the panels and their state
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		check(stack.saveXML.saveStackNow(), "saved");
		String xml = Files.readString(stack.file.toPath(), StandardCharsets.UTF_8);
		check(xml.contains("<panelTemplates") && xml.contains("name=\"Stepper\""), "the stack file has the template");
		OStack reopened = new OStack(null); reopened.rsrc = new Rsrc(reopened); HZ.setStack(reopened);
		check(HeadlessStacks.open(reopened, folder.toString(), false), "saved stack opens");
		msg(sim, "go card id " + cardId);
		check(reopened.panelTemplates.size() == 1 && OPanelTemplate.byId(reopened, template.id) != null, "template read back by id");
		check(value(sim, "Quantity").equals("5/5") && value(sim, "Repeat Count").equals("2/2"), "state read back");
		msg(sim, "insert panel template \"Stepper\" into this card as \"Reopened\"");
		check(value(sim, "Reopened").equals("1/1") && reopened.curCard.getPanel("Reopened").behaviorId == behavior.id, "insert after reopening");
		click(sim, "More", "Quantity");
		check(value(sim, "Quantity").equals("7/7") && value(sim, "Reopened").equals("1/1"), "independent after reopening");
		msg(sim, "delete panel \"Reopened\"");

		//missing references: a behavior and an icon the stack does not have; nothing is left behind
		OCard here = reopened.curCard;
		OPanel broken = here.newPanel("Broken");
		OButton b = new OButton(here, here.newPartId()); b.name = "Pic"; b.icon = 31999; b.panelId = broken.id;
		b.setRect(300, 40, 340, 80);
		here.partsList.add(b); here.btnList.add(b);
		OBehavior gone = OBehavior.create(reopened, "Gone", "on mouseUp\nend mouseUp");
		OBehavior.assign(b, gone);
		OPanelTemplate.register(broken, "Broken");
		OBehavior.assign(b, null);
		gone.delete();
		int panelsBefore = here.panelList.size(), partsBefore = here.partsList.size(), shapesBefore = here.shapeList.size();
		attempt(sim, "Broken", "");
		String err = CorePlayerTest.global("err");
		check(err.contains("behavior") && err.contains("31999"), "the missing behavior and icon are named: " + err);
		check(here.panelList.size() == panelsBefore && here.partsList.size() == partsBefore && here.shapeList.size() == shapesBefore, "nothing left after the failure");
		attempt(sim, "Nope", "");
		check(CorePlayerTest.global("err").contains("Nope"), "an unknown template: " + CorePlayerTest.global("err"));
		reopened.cantModify = true;
		attempt(sim, "Stepper", "");
		check(CorePlayerTest.global("err").toLowerCase().contains("modify") && here.panelList.size() == panelsBefore, "a protected stack: " + CorePlayerTest.global("err"));
		reopened.cantModify = false;

		//exported for the Web: two independent steppers there, and the template inserts
		File player = Files.createDirectory(dir.resolve("player")).toFile();
		for (String file : WebExport.PLAYER_FILES) Files.writeString(new File(player, file).toPath(), "<html lang=\"en\">test</html>");
		File out = dir.resolve("web").toFile();
		WebExport.export(reopened, player, out);
		File exported = new File(out, WebExport.stackFileName(reopened));
		try (ZipFile zip = new ZipFile(exported)) {
			String web = new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
			check(web.contains("<panelTemplates"), "Web export keeps the templates");
		}
		OStack web = new OStack(null); web.rsrc = new Rsrc(web); HZ.setStack(web);
		check(HeadlessStacks.open(web, exported.toString(), false), "exported stack opens");
		msg(sim, "go card id " + cardId);
		click(sim, "-", "Quantity"); click(sim, "+", "Repeat Count");
		check(value(sim, "Quantity").equals("5/5") && value(sim, "Repeat Count").equals("4/4"), "web: " + value(sim, "Quantity") + " " + value(sim, "Repeat Count"));
		msg(sim, "insert panel template \"Stepper\" into this card as \"Web\"");
		msg(sim, "set the topLeft of panel \"Web\" to 300,200");
		click(sim, "+", "Web");
		check(value(sim, "Web").equals("3/3") && value(sim, "Quantity").equals("5/5"), "web insert: " + value(sim, "Web"));
		System.out.println("PanelTemplatePlayerTest OK");
	}
}
