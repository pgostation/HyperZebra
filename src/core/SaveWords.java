import java.util.ArrayList;

/**
 * The commands of the save data (SaveData, SAVE-INSPECT-SPEC-ja.md §3.1), read before the commands they share a first word
 * with: set the savedValue of <name> to <value> (the name an expression, not an object), set the saveData / saveSlot to …,
 * delete save slot <name>, copy save slot <name> to <name>, save game. Each returns false for a line that is not one of them.
 */
final class SaveWords {
	private SaveWords(){}

	private static boolean is(ArrayList<String> w, TTalk.wordType[] t, int i, String word) {
		return i < w.size() && t[i] != TTalk.wordType.STRING && w.get(i).equalsIgnoreCase(word);
	}
	private static int find(ArrayList<String> w, TTalk.wordType[] t, int from, String word) {
		for (int i = from; i < w.size(); i++) if (is(w, t, i, word)) return i;
		return -1;
	}
	private static String eval(TTalk talk, ArrayList<String> w, TTalk.wordType[] t, int from, int to, MemoryData mem, OObject object, OObject target) throws xTalkException {
		if (from > to) throw new xTalkException("Cannot understand {0} here", "save");
		return TTalk.Evalution(new ArrayList<String>(w), t.clone(), from, to, mem, object, target);
	}

	static boolean set(TTalk talk, ArrayList<String> w, TTalk.wordType[] t, MemoryData mem, OObject object, OObject target) throws xTalkException {
		int at = is(w, t, 1, "the") ? 2 : 1;
		if (is(w, t, at, "savedValue") && is(w, t, at + 1, "of")) {
			int to = find(w, t, at + 2, "to");
			if (to < 0) throw new xTalkException("Use set the savedValue of <name> to <value>");
			String name = eval(talk, w, t, at + 2, to - 1, mem, object, target);
			String value = eval(talk, w, t, to + 1, w.size() - 1, mem, object, target);
			SaveData.setValue(name, value);
			return true;
		}
		if ((is(w, t, at, "saveData") || is(w, t, at, "saveSlot")) && is(w, t, at + 1, "to")) {
			String value = eval(talk, w, t, at + 2, w.size() - 1, mem, object, target);
			if (is(w, t, at, "saveData")) SaveData.setAll(value); else SaveData.setSlot(value);
			return true;
		}
		return false;
	}

	/** delete save slot <name> */
	static boolean delete(TTalk talk, ArrayList<String> w, TTalk.wordType[] t, MemoryData mem, OObject object, OObject target) throws xTalkException {
		if (!is(w, t, 1, "save") || !is(w, t, 2, "slot")) return false;
		SaveData.deleteSlot(eval(talk, w, t, 3, w.size() - 1, mem, object, target));
		return true;
	}

	/** copy save slot <name> to <name> */
	static boolean copy(TTalk talk, ArrayList<String> w, TTalk.wordType[] t, MemoryData mem, OObject object, OObject target) throws xTalkException {
		if (!is(w, t, 1, "save") || !is(w, t, 2, "slot")) return false;
		int to = find(w, t, 3, "to");
		if (to < 0) throw new xTalkException("Use copy save slot <name> to <name>");
		SaveData.copySlot(eval(talk, w, t, 3, to - 1, mem, object, target), eval(talk, w, t, to + 1, w.size() - 1, mem, object, target));
		return true;
	}

	/** save game: the slot written now; the result says why not */
	static boolean save(ArrayList<String> w, TTalk.wordType[] t, Result result) throws xTalkException {
		if (w.size() != 2 || !is(w, t, 1, "game")) return false;
		result.theResult = SaveData.save();
		result.ret = 0;
		return true;
	}
}
