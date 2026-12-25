import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz dialogue: what the dialogues of a stack say, as a table (DIALOGUE-SPEC-ja.md §10): for who records the voices, checks a
 * translation or reads the talk through, without the scripts. The stack is only read; nothing in it runs.
 *
 *   hz dialogue &lt;stack&gt; [--ruby] [--lang &lt;tag&gt;] [--flow] [--json]
 *
 * One line each, the columns divided by tabs: the object, the dialogue, the line's number in it, talk or choice, the speaker,
 * the face, the text, the voice, its [if …] [once] …, the script's line; with --lang also what the stack's Languages have for
 * it. --flow: where each choice and dialogue goes on, in place of what is said.
 */
final class HzDialogue {
	private HzDialogue() {}

	private static final String USAGE = "hz dialogue <stack> [--ruby] [--lang <tag>] [--flow] [--json]";

	static int main(String[] a) throws Exception {
		String stack = null, lang = null;
		boolean ruby = false, flow = false, json = false;
		for (int i = 0; i < a.length; i++) {
			switch (a[i]) {
				case "--ruby": ruby = true; break;
				case "--flow": flow = true; break;
				case "--json": json = true; break;
				case "--lang": if (++i >= a.length) return HzCli.usage("--lang needs a value"); lang = a[i]; break;
				default:
					if (a[i].startsWith("-")) return HzCli.usage("unknown option " + a[i]);
					if (stack != null) return HzCli.usage(USAGE);
					stack = a[i];
			}
		}
		if (stack == null) return HzCli.usage(USAGE);
		if (lang != null && International.normalize(lang) == null) return HzCli.usage("no such language: " + lang);
		CliSession s = new CliSession(false);
		s.setUp(lang == null ? "en" : lang, false);
		OStack st;
		try { st = s.open(s.copyOf(new File(stack), false), false); }
		catch (IOException e) { s.err.println("hz dialogue: " + e.getMessage()); return HzCli.NO_STACK; }
		DialogueMap map = DialogueMap.of(st);
		if (flow) flow(map, json, s.out); else lines(map, st, ruby, lang, json, s.out);
		if (map.entries.isEmpty()) s.err.println("hz dialogue: no dialogues in " + stack);
		return HzCli.OK;
	}

	// ---- what is said

	private static void lines(DialogueMap map, OStack st, boolean ruby, String lang, boolean json, PrintStream out) {
		List<Object> all = new ArrayList<>();
		if (!json) out.println("object\tdialogue\tnumber\tkind\tname\tface\ttext\tvoice\twhen\tline" + (lang == null ? "" : "\t" + lang));
		for (DialogueMap.Line l : map.lines(ruby)) {
			String there = lang == null ? null : StackLanguages.translation(st, l.key());
			String object = CliSession.describe(l.in().object), kind = l.choice() ? "choice" : "talk";
			if (json) {
				Map<String, Object> m = LspJson.obj("object", object, "dialogue", l.in().name(), "number", l.number(), "kind", kind, "text", l.text(), "line", l.line() + 1);
				for (String[] f : new String[][] {{"name", l.name()}, {"face", l.face()}, {"voice", l.voice()}, {"when", l.when()}}) if (!f[1].isEmpty()) m.put(f[0], f[1]);
				if (there != null) m.put(lang, ruby ? there : DialogueScript.plain(there));
				all.add(m);
			}
			else out.println(String.join("\t", cell(object), cell(l.in().name()), "" + l.number(), kind, cell(l.name()), cell(l.face()), cell(l.text()), cell(l.voice()), cell(l.when()), "" + (l.line() + 1))
				+ (lang == null ? "" : "\t" + (there == null ? "" : cell(ruby ? there : DialogueScript.plain(there)))));
		}
		if (json) out.println(LspJson.write(all));
	}
	/** A text in one cell: a line of talk that goes on in the same window has \n in it */
	private static String cell(String s) { return s.replace("\\", "\\\\").replace("\t", " ").replace("\r", "").replace("\n", "\\n"); }

	// ---- where they go

	private static void flow(DialogueMap map, boolean json, PrintStream out) {
		List<Object> all = new ArrayList<>();
		if (!json) out.println("object\tdialogue\tline\tkind\ttext\tto\tthrough");
		for (DialogueMap.Entry e : map.entries) {
			String object = CliSession.describe(e.object);
			List<Object> spots = new ArrayList<>(), starts = new ArrayList<>();
			for (DialogueMap.Start s : e.starts) {
				String where = CliSession.describe(s.object()) + ", " + s.handler();
				if (json) starts.add(LspJson.obj("object", CliSession.describe(s.object()), "handler", s.handler(), "line", s.line() + 1));
				else out.println(String.join("\t", cell(object), cell(e.name()), "" + (s.line() + 1), "start", cell(where), "", ""));
			}
			for (DialogueMap.Spot s : e.spots) {
				List<Object> to = new ArrayList<>();
				String kind = s.choice ? "choice" : "go";
				if (!json && s.links.isEmpty()) out.println(String.join("\t", cell(object), cell(e.name()), "" + (s.line + 1), kind, cell(s.text), "", ""));
				for (DialogueMap.Link l : s.links) {
					String name = l.name().isEmpty() ? "?" : l.to() == null ? l.name() + " (not found)" : l.to().name();
					if (!json) out.println(String.join("\t", cell(object), cell(e.name()), "" + (s.line + 1), kind, cell(s.text), cell(name), l.through() == null ? "" : l.through()));
					else {
						Map<String, Object> m = LspJson.obj("dialogue", l.name(), "found", l.to() != null);
						if (l.to() != null) m.put("object", CliSession.describe(l.to().object));
						if (l.through() != null) m.put("through", l.through());
						to.add(m);
					}
				}
				spots.add(LspJson.obj("line", s.line + 1, "kind", kind, "text", s.text, "to", to));
			}
			all.add(LspJson.obj("object", object, "dialogue", e.name(), "line", e.script.first + 1, "starts", starts, "goes", spots));
		}
		if (json) out.println(LspJson.write(all));
	}
}
