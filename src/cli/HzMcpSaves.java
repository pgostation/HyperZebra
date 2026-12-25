import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's save data tools (SAVE-INSPECT-SPEC-ja.md §3): the save slots of the stack the scripts are in, as HyperZebra's
 * File ▸ Save Data… window shows them. get_save_data lists the slots and reads one's values; set_save_data writes values into
 * a slot (a game tried from level 5, with a best score …), delete_save_data deletes one. The server's slots are its own (the
 * work folder: -Dhz.saves.dir), never the player's; attached to the app, get_save_data reads the user's (the app does it),
 * and the user changes them in the app's window.
 * <p>
 * A slot is the JSON SaveData writes: {"format":1,"version":n,"saved":seconds,"values":{name: value}}. A value is a text, a
 * number, true/false, or an array or object (a HyperZebraTalk array: arrayEncode's).
 */
final class HzMcpSaves {
	private HzMcpSaves() {}

	/** get_save_data: the slots (newest first) and one slot's values (slot, else the one in use) */
	static Map<String, Object> get(OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String id = SaveData.idOf(st);
		String inUse = SaveData.slotOf(st);
		List<Object> slots = new ArrayList<>();
		for (String[] r : SaveData.slotsOf(id)) {
			long saved = Long.parseLong(r[1]);
			slots.add(LspJson.obj("slot", r[0], "saved", saved == 0 ? null : java.time.Instant.ofEpochSecond(saved).toString(),
				"version", Integer.parseInt(r[2]), "bytes", Integer.parseInt(r[3])));
		}
		String slot = HzMcp.str(a, "slot");
		if (slot == null || slot.isBlank()) slot = inUse;
		Map<String, Object> m = LspJson.obj("saveId", id, "slotInUse", inUse, "saveVersion", SaveData.saveVersion(st), "slots", slots);
		if (!SaveData.usedBy(st)) m.put("note", "The scripts read so far use no save data words (savedValue, saveData, saveSlot, save game).");
		String json = SaveData.exportSlot(id, slot.trim());
		Map<String, Object> one = LspJson.obj("slot", slot.trim());
		if (json == null) one.put("exists", false);
		else {
			Object o = parse(json);
			if (o instanceof Map<?, ?> sm) {
				one.put("version", sm.get("version"));
				one.put("values", sm.get("values") instanceof Map<?, ?> v ? v : new LinkedHashMap<>());
			} else one.put("damaged", true);
		}
		m.put("read", one);
		return m;
	}

	/** set_save_data: values written into a slot (merged with its values, or in place of them: replace); "" values deleted */
	static Map<String, Object> set(OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String id = SaveData.idOf(st);
		String slot = HzMcp.str(a, "slot");
		if (slot == null || slot.isBlank()) slot = SaveData.slotOf(st);
		slot = slot.trim();
		if (!(a.get("values") instanceof Map<?, ?> given)) throw new HzMcp.ToolError("values is an object: {\"level\": 5, \"best\": 1200}");
		LinkedHashMap<String, Object> values = new LinkedHashMap<>();
		boolean replace = HzMcp.bool(a, "replace", false);
		String was = SaveData.exportSlot(id, slot);
		if (!replace && was != null && parse(was) instanceof Map<?, ?> sm && sm.get("values") instanceof Map<?, ?> v)
			for (Map.Entry<?, ?> e : v.entrySet()) values.put(String.valueOf(e.getKey()), e.getValue());
		List<Object> deleted = new ArrayList<>();
		for (Map.Entry<?, ?> e : given.entrySet()) {
			String name = String.valueOf(e.getKey()).trim();
			if (name.isEmpty()) throw new HzMcp.ToolError("A value needs a name");
			// (the slot's names are kept as written, found whatever their case: savedValue's)
			String known = null;
			for (String k : values.keySet()) if (k.equalsIgnoreCase(name)) known = k;
			if (known != null) values.remove(known);
			Object v = e.getValue();
			if (v == null || "".equals(v)) { if (known != null) deleted.add(known); continue; }
			values.put(name, v);
		}
		Map<String, Object> slotJson = LspJson.obj("format", SaveData.FORMAT, "version", SaveData.saveVersion(st),
			"saved", System.currentTimeMillis() / 1000, "values", values);
		String json = LspJson.write(slotJson);
		if (json.getBytes(StandardCharsets.UTF_8).length > SaveData.MAX_BYTES) throw new HzMcp.ToolError("The save slot would be larger than 1 MB");
		String why = SaveData.importSlot(id, slot, json);
		if (!why.isEmpty()) throw new HzMcp.ToolError(why);
		Map<String, Object> m = LspJson.obj("saveId", id, "slot", slot, "values", values, "written", true);
		if (!deleted.isEmpty()) m.put("deleted", deleted);
		m.put("note", (slot.equals(SaveData.slotOf(st)) ? "The scripts read the slot again now (the savedValue of …)" : "The scripts read it when they choose it (set the saveSlot to \"" + slot + "\")")
			+ ". It is this server's own save data, not the player's.");
		return m;
	}

	/** delete_save_data: a slot deleted */
	static Map<String, Object> delete(OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String id = SaveData.idOf(st);
		String slot = HzMcp.need(a, "slot").trim();
		boolean was = SaveData.deleteOutside(id, slot);
		if (!was) throw new HzMcp.ToolError("There is no save slot \"" + slot + "\" (get_save_data lists them)");
		return LspJson.obj("saveId", id, "slot", slot, "deleted", true);
	}

	private static Object parse(String json) {
		try { return LspJson.parse(json); } catch (RuntimeException e) { return null; }
	}
}
