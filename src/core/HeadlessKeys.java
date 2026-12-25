/**
 * A key pressed without a screen, as the player sends it (PlayerLoop.key): in the open field the key goes through the message
 * path from it (keyDown, returnInField, enterInField, tabKey) and HyperCard types it at the end; elsewhere keyDown, then
 * arrowKey, returnKey, enterKey, tabKey or going back when it is passed; with Command commandKeyDown, with Control (and a
 * letter) controlKey. hz mcp's type_text and press_keys press keys with it, one at a time, each key's messages run before the
 * next (CliSession.runInTurn).
 */
final class HeadlessKeys {
	private HeadlessKeys() {}

	/** The keys press takes by name (else one character) */
	static final String NAMES = "return, enter, tab, left, right, up, down, delete, forwardDelete, escape";

	/** Whether name is a key press knows */
	static boolean known(String name) {
		if (name == null || name.isEmpty()) return false;
		if (name.codePointCount(0, name.length()) == 1) return true;
		for (String n : NAMES.split(", ")) if (n.equalsIgnoreCase(name)) return true;
		return name.equalsIgnoreCase("space");
	}

	/** One key (a character or a name, see NAMES) with the modifier keys held (command, control, option, shift) */
	static void press(String key, boolean command, boolean control, boolean option, boolean shift) {
		OStack st = HZ.stack();
		OCard cd = st == null ? null : st.curCard;
		if (cd == null) return;
		String[] keys = {"commandkey", "cmdkey", "controlkey", "optionkey", "shiftkey"};
		boolean[] down = {command, command, control, option, shift};
		String[] was = new String[keys.length];
		for (int i = 0; i < keys.length; i++) if (down[i]) { was[i] = HeadlessProps.get(keys[i]); HeadlessProps.set(keys[i], "down"); }
		try { send(key.equalsIgnoreCase("space") ? " " : key, command, control, cd); }
		finally { for (int i = 0; i < keys.length; i++) if (was[i] != null) HeadlessProps.set(keys[i], was[i]); }
	}

	private static void send(String key, boolean command, boolean control, OCard cd) {
		OField f = TTalk.openField;
		boolean one = key.codePointCount(0, key.length()) == 1;
		int ch = one ? key.codePointAt(0) : 0;
		if (one && ch == '\n') { key = "return"; one = false; }
		else if (one && ch == '\t') { key = "tab"; one = false; }
		if (one && control && !command && ch >= 32 && ch < 128) {
			TTalk.CallMessage("controlKey", Integer.toString(TUtil.controlKeyNumber(ch)), cd, false, false);
			return;
		}
		if (one && command) { TTalk.fieldKeyCommand("commandKeyDown " + (key.equals("\"") ? "quote" : "\"" + key + "\""), cd); return; }
		if (!one) {
			switch (key.toLowerCase(java.util.Locale.ROOT)) {
				case "return":
					if (f != null) TTalk.callKeyDown("\n", "returnInField", f); else TTalk.callKeyDown("\n", "returnKey", cd);
					return;
				case "enter":
					if (f != null) TTalk.callKeyDown("\u0003", "enterInField", f); else TTalk.callKeyDown("\u0003", "enterKey", cd);
					return;
				case "tab": TTalk.callKeyDown("\t", "tabKey", f != null ? f : cd); return;
				case "left": TTalk.callKeyDown(String.valueOf((char) 28), "left", f != null ? f : cd); return;
				case "right": TTalk.callKeyDown(String.valueOf((char) 29), "right", f != null ? f : cd); return;
				case "up": TTalk.callKeyDown(String.valueOf((char) 30), "up", f != null ? f : cd); return;
				case "down": TTalk.callKeyDown(String.valueOf((char) 31), "down", f != null ? f : cd); return;
				case "delete":
					if (f != null) TTalk.fieldKeyCommand("keyDown numToChar(8)", f); else TTalk.callKeyDown(String.valueOf((char) 8), null, cd);
					return;
				case "forwarddelete": TTalk.callKeyDown(String.valueOf((char) 127), f != null ? "forwardDelete" : null, f != null ? f : cd); return;
				case "escape": TTalk.callKeyDown(String.valueOf((char) 27), "back", f != null ? f : cd); return;
				default: return;
			}
		}
		String quoted = key.equals("\"") ? "quote" : "\"" + key + "\"";
		if (f != null) TTalk.fieldKeyCommand("keyDown " + quoted, f);
		else TTalk.callKeyDown(key, null, cd);
	}
}
