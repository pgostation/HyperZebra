import java.util.ArrayList;
import java.util.List;

/**
 * The words of dialogues (DIALOGUE-SPEC-ja.md §3.3), read here and run by {@link Dialogues}:
 * <pre>
 * start dialogue name [with value, value …] [in panel name | in field …]
 * advance dialogue [with choice number|text]
 * stop dialogue
 * set the dialogueAuto|dialogueSkip|dialogueLog to value
 * </pre>
 */
final class DialogueWords {
	private DialogueWords() {}

	/** start dialogue: its name, the values for its parameters, the panel or the field it is shown in (null: not said) */
	record Request(String name, List<String> values, String panel, OField field) { }

	/** start dialogue …: whether the statement is one */
	static boolean start(ArrayList<String> list, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) throws xTalkException {
		TweenWords.Words w = new TweenWords.Words(list, types, mem, object, target);
		if (!w.at(1).equals("dialogue")) return false;
		Dialogues.start(request(w), object);
		return true;
	}

	static Request request(TweenWords.Words w) throws xTalkException {
		int[] depth = w.depths();
		int n = w.size(), with = -1, in = -1;
		for (int k = 2; k < n; k++) {
			if (depth[k] != 0) continue;
			String s = w.at(k);
			if (s.equals("with") && with < 0 && in < 0) with = k;
			else if (s.equals("in") && k + 2 < n && (w.at(k + 1).equals("panel") || fieldWord(w.at(k + 1)) || cardWord(w.at(k + 1)) && fieldWord(w.at(k + 2)))) in = k;
		}
		int end = in >= 0 ? in : n, nameEnd = with >= 0 ? with : end;
		if (nameEnd <= 2 || with >= 0 && with + 1 >= end) throw usage();
		String name = w.value(2, nameEnd - 1).strip();
		List<String> values = with >= 0 ? values(w, with + 1, end - 1, depth) : List.of();
		String panel = null;
		OField field = null;
		if (in >= 0) {
			if (w.at(in + 1).equals("panel")) panel = w.value(in + 2, n - 1).strip();
			else {
				OObject o = TTalk.getObject(new ArrayList<>(w.list()), w.types().clone(), in + 1, n - 1, w.mem(), w.object(), w.target());
				if (!(o instanceof OField f)) throw usage();
				field = f;
			}
		}
		return new Request(name, values, panel, field);
	}
	private static boolean fieldWord(String w) { return w.equals("field") || w.equals("fld"); }
	private static boolean cardWord(String w) { return w.equals("card") || w.equals("cd") || w.equals("background") || w.equals("bkgnd") || w.equals("bg"); }
	private static xTalkException usage() { return new xTalkException("Use start dialogue \"name\" [with <values>] [in panel \"name\"]"); }

	/** Values with commas between them, each worked out */
	static List<String> values(TweenWords.Words w, int from, int to, int[] depth) throws xTalkException {
		ArrayList<String> out = new ArrayList<>();
		int start = from;
		for (int k = from; k <= to + 1; k++) {
			if (k <= to && !(w.types()[k] == TTalk.wordType.COMMA && depth[k] == 0)) continue;
			if (start > k - 1) throw usage();
			out.add(w.value(start, k - 1));
			start = k + 1;
		}
		return out;
	}

	private static final java.util.Set<String> PROPERTIES = java.util.Set.of("dialogueauto", "dialogueskip", "dialoguelog");

	/** set the dialogueAuto|dialogueSkip|dialogueLog to …: whether the statement is one (§3.5) */
	static boolean set(ArrayList<String> list, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) throws xTalkException {
		TweenWords.Words w = new TweenWords.Words(list, types, mem, object, target);
		int at = w.at(1).equals("the") ? 2 : 1, n = w.size();
		if (!PROPERTIES.contains(w.at(at)) || !w.at(at + 1).equals("to") || at + 2 >= n) return false;
		Dialogues.set(w.at(at), w.value(at + 2, n - 1));
		return true;
	}

	/** advance dialogue [with choice …] */
	static void advance(ArrayList<String> list, TTalk.wordType[] types, MemoryData mem, OObject object, OObject target) throws xTalkException {
		TweenWords.Words w = new TweenWords.Words(list, types, mem, object, target);
		int n = w.size();
		if (w.at(1).equals("dialogue") && n == 2) { Dialogues.advance(null); return; }
		if (!w.at(1).equals("dialogue") || !w.at(2).equals("with") || !w.at(3).equals("choice") || n < 5)
			throw new xTalkException("Use advance dialogue, or advance dialogue with choice <number or text>");
		Dialogues.advance(w.value(4, n - 1).strip());
	}
}
