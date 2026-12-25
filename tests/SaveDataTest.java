import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Save data apart from the stack (SAVE-INSPECT-SPEC-ja.md §3) in the player's loop: a value set and read; save game writes the
 * slot's JSON under the save folder by the stack's saveId (made from its name and kept in the stack); a copy of the stack in
 * another place reads the same save; arrays kept as JSON and read back as arrays; slots switched, listed, copied, deleted; an
 * older version's slot sends saveDataUpgrade; a write broken off leaves the slot as it was; bad names refused; keepChanges
 * false keeps what playing changed out of the stack's file (the author's edits and save stack still written).
 */
public class SaveDataTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static boolean fails(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error")) return true;
		return false;
	}

	/** a slot's line in the saveSlots (name,saved,version: a time can end in the same digits) */
	private static boolean hasSlot(String slots, String name) { return ("\n" + slots).contains("\n" + name + ","); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-save");
		Path saves = dir.resolve("Saves");
		System.setProperty("hz.saves.dir", saves.toString());
		Path folder = dir.resolve("Game.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();

		// a value
		check(fn(sim, "the savedValue of \"best\"").isEmpty(), "nothing saved yet");
		CorePlayerTest.msg(sim, "set the savedValue of \"best\" to 1200");
		check(fn(sim, "the savedValue of \"Best\"").equals("1200"), "read back (any case): " + fn(sim, "the savedValue of \"Best\""));
		check(fn(sim, "savedValue(\"best\") + 1").equals("1201"), "as a function too");
		check(fn(sim, "the saveSlot").equals("1"), "slot 1 unless set");
		String id = fn(sim, "the saveId of this stack");
		check(!id.isEmpty() && stack.saveId.equals(id), "a saveId made and kept in the stack: " + id);
		CorePlayerTest.msg(sim, "save game");
		check(fn(sim, "the result").isEmpty(), "save game: " + fn(sim, "the result"));
		Path slot1 = saves.resolve(id).resolve("1.json");
		check(Files.isRegularFile(slot1), "the slot's file: " + slot1);
		String json = new String(Files.readAllBytes(slot1), StandardCharsets.UTF_8);
		check(json.contains("\"format\":1") && json.contains("\"version\":1") && json.contains("\"best\":\"1200\""), "its JSON: " + json);

		// arrays
		stack.curCard.setScript(String.join("\n", "on keepBag", "  put 3 into tBag[\"sword\"]", "  put \"a b\" into tBag[\"name\"]",
			"  set the savedValue of \"bag\" to tBag", "end keepBag",
			"function bagSword", "  put the savedValue of \"bag\" into tBag", "  return tBag[\"sword\"] & \"/\" & tBag[\"name\"]", "end bagSword",
			"on saveDataUpgrade v", "  global gUp", "  put v into gUp", "end saveDataUpgrade"));
		CorePlayerTest.msg(sim, "keepBag");
		check(fn(sim, "bagSword()").equals("3/a b"), "an array kept and read back: " + fn(sim, "bagSword()"));
		CorePlayerTest.msg(sim, "save game");
		json = new String(Files.readAllBytes(slot1), StandardCharsets.UTF_8);
		check(json.contains("\"bag\":{\"sword\":\"3\",\"name\":\"a b\"}"), "an array as JSON: " + json);
		check(Files.isRegularFile(saves.resolve(id).resolve("1.json.bak")), "the one before kept");

		// another place, the same save (the saveId is the stack's, not its path)
		CorePlayerTest.msg(sim, "save stack");
		XMLwrite.withoutAutosave(stack).saveStackNow();
		Path moved = dir.resolve("Moved").resolve("Game.hzb");
		NavigationTest.copyDir(folder, moved);
		SaveData.reset();
		PlayerSim again = PlayerSim.open(moved.toString());
		check(fn(again, "the savedValue of \"best\"").equals("1200") && fn(again, "the saveId of this stack").equals(id), "the stack moved: the same save");

		// slots
		CorePlayerTest.msg(again, "set the saveSlot to \"2\"");
		check(fn(again, "the savedValue of \"best\"").isEmpty() && fn(again, "the saveSlot").equals("2"), "slot 2: empty");
		CorePlayerTest.msg(again, "set the savedValue of \"best\" to 5");
		CorePlayerTest.msg(again, "copy save slot \"1\" to \"3\"");
		String slots = fn(again, "the saveSlots");
		check(slots.split("\n").length == 3 && hasSlot(slots, "2") && hasSlot(slots, "3") && hasSlot(slots, "1"), "three slots: " + slots.replace("\n", " | "));
		CorePlayerTest.msg(again, "set the saveSlot to \"3\"");
		check(fn(again, "the savedValue of \"best\"").equals("1200"), "slot 3 a copy of 1");
		CorePlayerTest.msg(again, "delete save slot \"2\"");
		check(!hasSlot(fn(again, "the saveSlots"), "2"), "slot 2 deleted: " + fn(again, "the saveSlots").replace("\n", " | "));
		check(fails(again, "set the saveSlot to \"a/b\""), "a slot name with / refused");
		check(fails(again, "set the saveId of this stack to \"no spaces here!\""), "a bad save id refused");
		check(fails(again, "copy save slot \"9\" to \"8\""), "copying a slot that is not there");

		// the Save Data window's and the page's calls: list, export, import (checked), delete from outside
		java.util.List<String[]> rows = SaveData.slotsOf(id);
		check(rows.size() == 2 && rows.stream().anyMatch(r -> r[0].equals("1")) && rows.stream().anyMatch(r -> r[0].equals("3")), "slotsOf: " + rows.size());
		check(Long.parseLong(rows.get(0)[1]) >= Long.parseLong(rows.get(1)[1]) && Integer.parseInt(rows.get(0)[3]) > 0, "newest first, with sizes");
		String exported = SaveData.exportSlot(id, "1");
		check(exported != null && exported.contains("\"best\":\"1200\""), "exportSlot: " + exported);
		check(SaveData.importSlot(id, "4", "{\"nope\":1}").equals("This is not a save slot"), "not a slot refused");
		check(SaveData.importSlot(id, "4", "not json").equals("This is not a save slot"), "not JSON refused");
		check(!SaveData.importSlot(id, "a/b", exported).isEmpty(), "a bad slot name refused");
		check(SaveData.importSlot(id, "4", exported).isEmpty(), "imported as slot 4");
		check(hasSlot(fn(again, "the saveSlots"), "4"), "slot 4 listed: " + fn(again, "the saveSlots").replace("\n", " | "));
		// imported into the slot in use: read again at once
		String changed = exported.replace("\"best\":\"1200\"", "\"best\":\"77\"");
		check(SaveData.importSlot(id, "3", changed).isEmpty() && fn(again, "the savedValue of \"best\"").equals("77"), "the slot in use read again: " + fn(again, "the savedValue of \"best\""));
		check(SaveData.deleteOutside(id, "3") && fn(again, "the savedValue of \"best\"").isEmpty(), "the slot in use deleted from outside: empty");
		check(!SaveData.deleteOutside(id, "3"), "deleting it again: nothing there");
		SaveData.deleteOutside(id, "4");

		// an older version's slot
		CorePlayerTest.msg(again, "set the saveSlot to \"1\"");
		OStack upgraded = HZ.stack();
		upgraded.setScript(String.join("\n", upgraded.scriptList) + "\n" + String.join("\n", "on saveDataUpgrade v", "  global gUp", "  put v into gUp", "end saveDataUpgrade"));
		CorePlayerTest.msg(again, "set the saveVersion of this stack to 2");
		SaveData.reset();
		CorePlayerTest.msg(again, "put empty into gUp");
		CorePlayerTest.msg(again, "get the savedValue of \"best\"");
		again.turns(10);
		check(fn(again, "gUp").equals("1"), "saveDataUpgrade 1: " + fn(again, "gUp"));
		CorePlayerTest.msg(again, "set the savedValue of \"best\" to 1300");
		CorePlayerTest.msg(again, "save game");
		Path movedSlot = saves.resolve(id).resolve("1.json");
		check(new String(Files.readAllBytes(movedSlot), StandardCharsets.UTF_8).contains("\"version\":2"), "written as version 2");

		// a write broken off: the slot as it was
		String before = new String(Files.readAllBytes(movedSlot), StandardCharsets.UTF_8);
		SaveData.Files.writeHook = () -> { throw new RuntimeException("the power went"); };
		HZ.stack().curCard.setScript(String.join("\n", "on trySave", "  global gRes", "  save game", "  put the result into gRes", "end trySave"));
		CorePlayerTest.msg(again, "set the savedValue of \"best\" to 9999");
		CorePlayerTest.msg(again, "trySave");
		SaveData.Files.writeHook = null;
		check(!fn(again, "gRes").isEmpty(), "save game says it was not written: " + fn(again, "gRes"));
		check(new String(Files.readAllBytes(movedSlot), StandardCharsets.UTF_8).equals(before), "the slot as it was");
		check(SaveData.Files.read(id, "1").contains("1300"), "and read as it was");

		// keepChanges false: playing changes nothing in the file; the author's edits are written
		OStack st = HZ.stack();
		CorePlayerTest.msg(again, "set the keepChanges of this stack to false");
		check(!st.keepChanges, "keepChanges false");
		st.userEdited = true; // (setting it is the author's edit; the headless player's own autosave took the mark meanwhile)
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "the author's setting written");
		Path xml = moved.resolve("_stack.xml");
		check(new String(Files.readAllBytes(xml), StandardCharsets.UTF_8).contains("<keepChanges>false</keepChanges>"), "<keepChanges> written");
		check(new String(Files.readAllBytes(xml), StandardCharsets.UTF_8).contains("<saveId>" + id + "</saveId>"), "<saveId> written");
		CorePlayerTest.msg(again, "set the name of this card to \"PlayedHere\"");
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "a write that keeps nothing");
		check(!new String(Files.readAllBytes(xml), StandardCharsets.UTF_8).contains("PlayedHere"), "what playing changed is not in the file");
		st.userEdited = true; // (the author's edit: a menu, the info window)
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "the author's edit");
		check(new String(Files.readAllBytes(xml), StandardCharsets.UTF_8).contains("PlayedHere"), "written then");
		// an export fixes the saveId in a stack whose scripts use save data (its copy may be named otherwise)
		st.saveId = ""; st.userEdited = false;
		SaveData.fixSaveId(st);
		check(!st.saveId.isEmpty() && st.userEdited, "the export's saveId kept in the stack: " + st.saveId);
		System.out.println("SaveDataTest: OK");
		System.exit(0);
	}
}
