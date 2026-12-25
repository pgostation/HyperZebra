import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * hz mcp's tools for a stack's own translations (StackLanguages: Languages/&lt;tag&gt;.po in the stack, msgid the text as the
 * stack has it, msgstr the text in that language): get_translations reads the catalogs and the texts the stack shows that have
 * none yet, set_translations changes one catalog entry by entry (what its author wrote around them stays: comments, the
 * header, the order). The catalogs are files of the stack, not of its _stack.xml: a change is an authoring change kept for
 * save_stack and done again by reset_stack.
 */
final class HzMcpLanguages {
	private HzMcpLanguages() {}

	/** At most this many texts in one list of a reply */
	private static final int LIST_MAX = 200;

	// ------------------------------------------------------------------------------------------------ what the stack shows

	/**
	 * The texts the stack shows that a catalog translates, each once, with what it is: the names of buttons that show them,
	 * pop-up choices, the lines of fields (card fields, shared text and each card's text of a background field), the texts
	 * of answer and ask in its scripts (with the ones put together at run time as {1} templates), the lines of text shapes
	 * the texts its scripts give localizedText, and the talk, the names and the choices of its dialogues.
	 */
	static Map<String, String> shownTexts(OStack st) {
		Map<String, String> out = new LinkedHashMap<>();
		for (Translation.ProgramText t : StackTranslation.stackTexts(st, new LinkedHashSet<>(), false)) {
			String kind = t.kind == Translation.Kind.MENU ? "choice" : t.kind == Translation.Kind.TEXT ? "line" : t.joinWrapped ? "name" : "dialog";
			for (String s : t.lines) add(out, s, kind);
		}
		Pattern localized = Pattern.compile("(?i)localizedText\\s*\\(\\s*\"([^\"\\n]*)\"");
		for (OObject o : HzMcp.allObjects(st)) {
			if (o instanceof OCardBase base) {
				for (OShape s : new ArrayList<>(base.shapeList))
					if ("text".equals(s.kind) && s.text != null) for (String line : s.text.split("\r\n|\r|\n")) add(out, line, "shape");
			}
			String script = scriptOf(o);
			if (script == null || script.indexOf('"') < 0) continue;
			// (a dialogue's talk whole, with the lines that go on in the same window: DIALOGUE-SPEC-ja.md §6)
			for (DialogueScript d : DialogueScript.of(List.of(script.split("\r\n|\r|\n", -1)))) for (String text : d.texts()) add(out, text, "dialogue");
			Matcher m = localized.matcher(script);
			while (m.find()) add(out, m.group(1), "script");
		}
		return out;
	}
	private static String scriptOf(OObject o) {
		try { return HzMcp.scriptText(o); } catch (RuntimeException e) { return null; }
	}
	private static void add(Map<String, String> out, String text, String kind) {
		if (text == null) return;
		String t = text.strip();
		if (t.isEmpty() || t.length() >= 400 || out.containsKey(t)) return;
		boolean letter = false;
		for (int i = 0; i < t.length() && !letter; i++) letter = Character.isLetter(t.charAt(i));
		if (letter) out.put(t, kind);
	}

	/** The language the stack is written in, by its texts: Japanese kana, Hangul, Han alone (Chinese), else the stack's guess */
	static String writtenIn(OStack st, Iterable<String> texts) {
		int kana = 0, hangul = 0, han = 0, latin = 0;
		for (String t : texts) {
			boolean k = false, h = false, c = false, l = false;
			for (int i = 0; i < t.length(); i++) {
				char ch = t.charAt(i);
				if (ch >= 0x3040 && ch <= 0x30ff) k = true;
				else if (ch >= 0xac00 && ch <= 0xd7af) h = true;
				else if (ch >= 0x4e00 && ch <= 0x9fff) c = true;
				else if (ch < 0x250 && Character.isLetter(ch)) l = true;
			}
			if (k) kana++; else if (h) hangul++; else if (c) han++; else if (l) latin++;
		}
		int most = Math.max(Math.max(kana, hangul), Math.max(han, latin));
		if (most == 0) return StackTranslation.languageGuess(st);
		if (kana == most || kana > 0 && kana + han >= most) return "ja";
		if (hangul == most) return "ko";
		if (han == most) return "zh";
		return "en";
	}

	// ------------------------------------------------------------------------------------------------ reading

	/** The stack's catalogs (Languages/*.po of its folder) by tag, in name order */
	static Map<String, File> catalogs(OStack st) {
		Map<String, File> out = new LinkedHashMap<>();
		File folder = StackLanguages.folderOf(st);
		File[] files = folder == null ? null : new File(folder, StackLanguages.FOLDER).listFiles((d, n) -> n.endsWith(".po"));
		if (files == null) return out;
		java.util.Arrays.sort(files);
		for (File f : files) out.put(f.getName().substring(0, f.getName().length() - 3), f);
		return out;
	}

	/** msgid → msgstr of one catalog as it is (no fallback to the language's other catalogs), without the header */
	static Map<String, String> entries(File po) throws HzMcp.ToolError {
		Map<String, String> out = new LinkedHashMap<>();
		if (po == null || !po.isFile()) return out;
		for (Po.Block b : Po.read(po).blocks) if (b.id != null && !b.id.isEmpty() && b.context == null && !b.fuzzy && b.str != null && !b.str.isEmpty()) out.put(b.id, b.str);
		return out;
	}

	/** get_translations */
	static Map<String, Object> get(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		Map<String, File> catalogs = catalogs(st);
		Map<String, String> shown = shownTexts(st);
		String inUse = International.language();
		String written = writtenIn(st, shown.keySet());
		String asked = HzMcp.str(a, "language");
		Map<String, Object> m = new LinkedHashMap<>();
		if (asked == null || asked.isBlank()) {
			List<Object> langs = new ArrayList<>();
			for (Map.Entry<String, File> e : catalogs.entrySet()) {
				Map<String, String> en = entries(e.getValue());
				int missing = 0;
				for (String t : shown.keySet()) if (StackLanguages.lookup(en, t) == null) missing++;
				langs.add(LspJson.obj("language", e.getKey(), "entries", en.size(), "missing", sameLanguage(e.getKey(), written) ? 0 : missing,
					"file", StackLanguages.FOLDER + "/" + e.getValue().getName()));
			}
			m.put("languages", langs);
			m.put("writtenIn", written);
			m.put("shownIn", inUse);
			m.put("texts", shown.size());
			m.put("note", catalogs.isEmpty()
				? "The stack has no translations yet. get_translations with a language lists what to translate; set_translations writes Languages/<tag>.po in the stack."
				: "get_translations with a language reads one catalog and what is still missing; screenshot with language shows the card in it.");
			return m;
		}
		String tag = tag(asked);
		File po = catalogs.get(tag);
		Map<String, String> en = entries(po);
		m.put("language", tag);
		m.put("file", StackLanguages.FOLDER + "/" + tag + ".po");
		m.put("exists", po != null);
		int offset = Math.max(0, HzMcp.num(a, "offset", 0)), limit = Math.max(1, Math.min(1000, HzMcp.num(a, "limit", LIST_MAX)));
		Map<String, Object> shownEntries = new LinkedHashMap<>();
		int i = 0;
		for (Map.Entry<String, String> e : en.entrySet()) { if (i >= offset && i < offset + limit) shownEntries.put(e.getKey(), e.getValue()); i++; }
		m.put("entries", shownEntries);
		m.put("total", en.size());
		if (offset + limit < en.size()) m.put("more", "offset " + (offset + limit) + " reads the next ones");
		boolean same = sameLanguage(tag, written);
		List<Object> missing = new ArrayList<>();
		int missingCount = 0;
		if (!same) for (Map.Entry<String, String> t : shown.entrySet()) {
			if (StackLanguages.lookup(en, t.getKey()) != null) continue;
			missingCount++;
			if (missing.size() < limit) missing.add(LspJson.obj("text", t.getKey(), "kind", t.getValue()));
		}
		m.put("missing", missing);
		m.put("missingCount", missingCount);
		if (same) m.put("writtenIn", "The stack is written in " + written + " already: it is shown as it is in " + tag + " (a catalog only adds what differs)");
		List<Object> notFound = new ArrayList<>();
		for (String id : en.keySet()) {
			if (notFound.size() >= 50) break;
			if (shown.containsKey(id) || id.indexOf('{') >= 0) continue;
			boolean inside = false;
			for (String t : shown.keySet()) if (t.contains(id)) { inside = true; break; }
			if (!inside) notFound.add(id);
		}
		if (!notFound.isEmpty()) {
			m.put("notFoundInStack", notFound);
			m.put("notFoundNote", "Not among the texts the stack shows now: a script may still show them at run time (put … into a field), or the stack no longer has them");
		}
		List<Object> problems = problems(en);
		if (!problems.isEmpty()) m.put("problems", problems);
		m.put("shownIn", inUse);
		return m;
	}

	/** What a catalog's entries get wrong: a {1} value lost or broken, line breaks a one-line text does not have */
	static List<Object> problems(Map<String, String> en) {
		List<Object> out = new ArrayList<>();
		for (Map.Entry<String, String> e : en.entrySet()) {
			if (out.size() >= 50) break;
			String why = problem(e.getKey(), e.getValue());
			if (why != null) out.add(LspJson.obj("text", e.getKey(), "translation", e.getValue(), "problem", why));
		}
		return out;
	}
	static String problem(String id, String str) {
		if (!StackLanguages.Template.keepsValues(id, str)) return "it loses or breaks a value {n} the text has: each {1}, {2}… must be in the translation as it is";
		if (id.indexOf('\n') < 0 && id.indexOf('\r') < 0 && (str.indexOf('\n') >= 0 || str.indexOf('\r') >= 0))
			return "the translation has line breaks: a field is translated line by line, so a line's translation is one line";
		return null;
	}

	private static boolean sameLanguage(String tag, String written) {
		return tag.toLowerCase(Locale.ROOT).split("-")[0].equals(written.toLowerCase(Locale.ROOT).split("-")[0]);
	}

	/** A language tag as the catalogs are named ("ja", "pt-BR", "zh-Hant"); an error for anything else */
	static String tag(String given) throws HzMcp.ToolError {
		String s = given == null ? "" : given.trim().replace('_', '-');
		if (!s.matches("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*")) throw new HzMcp.ToolError("language: a language tag (\"ja\", \"en\", \"fr\", \"pt-BR\", \"zh-Hant\"), not " + given);
		String t = International.normalize(s);
		return t == null ? s : t;
	}

	// ------------------------------------------------------------------------------------------------ changing

	/** set_translations: the entries given put into Languages/&lt;tag&gt;.po (added or changed), the ones in remove taken out */
	record SetTranslations(String tag, Map<String, String> entries, List<String> remove) implements HzMcpAuthoring.Op {
		public String what() {
			return "translations " + StackLanguages.FOLDER + "/" + tag + ".po (" + entries.size() + " set" + (remove.isEmpty() ? "" : ", " + remove.size() + " removed") + ")";
		}
		public void apply(OStack st) throws HzMcp.ToolError { write(st, tag, entries, remove); }
	}

	/** Writes the changes into the stack's catalog; what each did, by text: "added", "changed", "same", "removed", "absent" */
	static Map<String, String> write(OStack st, String tag, Map<String, String> set, List<String> remove) throws HzMcp.ToolError {
		File folder = StackLanguages.folderOf(st);
		if (folder == null) throw new HzMcp.ToolError("The stack has no folder for its Languages yet: save it first");
		File po = new File(new File(folder, StackLanguages.FOLDER), tag + ".po");
		Po file = po.isFile() ? Po.read(po) : Po.made(st, tag);
		Map<String, String> did = new LinkedHashMap<>();
		for (Map.Entry<String, String> e : set.entrySet()) did.put(e.getKey(), file.put(e.getKey(), e.getValue()));
		for (String r : remove) did.put(r, file.remove(r) ? "removed" : "absent");
		boolean any = false;
		for (String v : did.values()) if (!v.equals("same") && !v.equals("absent")) any = true;
		if (any || !po.isFile()) {
			try {
				po.getParentFile().mkdirs();
				File tmp = new File(po.getPath() + ".tmp");
				Files.write(tmp.toPath(), file.text().getBytes(StandardCharsets.UTF_8));
				Files.move(tmp.toPath(), po.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException e) { throw new HzMcp.ToolError("Could not write " + po + ": " + e.getMessage()); }
			StackLanguages.changed(st);
			st.changed = true;
		}
		return did;
	}

	/** set_translations: checked, done and recorded; the reply */
	static Map<String, Object> set(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String tag = tag(HzMcp.need(a, "language"));
		Map<String, String> set = new LinkedHashMap<>();
		Object given = a.get("entries");
		if (given != null && !(given instanceof Map<?, ?>)) throw new HzMcp.ToolError("entries: an object of texts as the stack has them and their translations");
		if (given instanceof Map<?, ?> gm) for (Map.Entry<?, ?> e : gm.entrySet()) {
			String id = String.valueOf(e.getKey());
			if (id.strip().isEmpty()) throw new HzMcp.ToolError("entries: an empty text is the catalog's header, not a text to translate");
			if (!(e.getValue() instanceof String s) || s.isEmpty())
				throw new HzMcp.ToolError("entries: the translation of \"" + id + "\" is not a text (take an entry out with remove)");
			set.put(id, s);
		}
		List<String> remove = new ArrayList<>();
		Object r = a.get("remove");
		if (r != null && !(r instanceof List<?>)) throw new HzMcp.ToolError("remove: a list of texts whose translations go");
		if (r instanceof List<?> rl) for (Object o : rl) remove.add(String.valueOf(o));
		if (set.isEmpty() && remove.isEmpty()) throw new HzMcp.ToolError("Nothing to do: give entries (text → translation) or remove");
		List<Object> problems = new ArrayList<>();
		for (Map.Entry<String, String> e : set.entrySet()) {
			String why = problem(e.getKey(), e.getValue());
			if (why != null) problems.add(LspJson.obj("text", e.getKey(), "translation", e.getValue(), "problem", why));
		}
		SetTranslations op = new SetTranslations(tag, set, remove);
		Map<String, String> did = write(st, tag, set, remove); // (done here to report each; recorded without being done again)
		au.ops.add(op);
		int added = 0, changed = 0, same = 0, removed = 0;
		List<Object> absent = new ArrayList<>();
		for (Map.Entry<String, String> e : did.entrySet()) {
			switch (e.getValue()) {
				case "added" -> added++;
				case "changed" -> changed++;
				case "same" -> same++;
				case "removed" -> removed++;
				default -> absent.add(e.getKey());
			}
		}
		Map<String, String> now = entries(catalogs(st).get(tag));
		Map<String, String> shown = shownTexts(st);
		int missing = 0;
		if (!sameLanguage(tag, writtenIn(st, shown.keySet()))) for (String t : shown.keySet()) if (StackLanguages.lookup(now, t) == null) missing++;
		Map<String, Object> m = LspJson.obj("language", tag, "file", StackLanguages.FOLDER + "/" + tag + ".po", "added", added, "changed", changed);
		if (same > 0) m.put("unchanged", same);
		if (removed > 0) m.put("removed", removed);
		if (!absent.isEmpty()) m.put("notInCatalog", absent);
		m.put("total", now.size());
		m.put("missing", missing);
		if (!problems.isEmpty()) m.put("problems", problems);
		String inUse = International.language();
		m.put("note", sameLanguage(tag, inUse)
			? "The stack is shown in " + tag + " now: screenshot shows the translations"
			: "screenshot with language \"" + tag + "\" shows the card in it (the stack is shown in " + inUse + " here)");
		return m;
	}

	// ------------------------------------------------------------------------------------------------ the .po file

	/**
	 * A gettext catalog as the blocks it is written in: each entry with its comment lines and the lines of its strings, kept as
	 * they were unless the entry changes; text before the first entry and after the last kept too. Entries with a context
	 * (msgctxt) or plural forms are left alone: a stack's catalog has none.
	 */
	static final class Po {
		static final class Block {
			final List<String> lines = new ArrayList<>();
			/** The comment lines (#…), for an entry written again */
			final List<String> comments = new ArrayList<>();
			String context, id, str;
			boolean fuzzy, plural;
			/** Written again from its fields (the lines no longer say it) */
			boolean changed;
		}
		final List<Block> blocks = new ArrayList<>();

		static Po read(File f) throws HzMcp.ToolError {
			try { return parse(Files.readString(f.toPath(), StandardCharsets.UTF_8)); }
			catch (IOException | RuntimeException e) { throw new HzMcp.ToolError("Could not read " + f + ": " + e.getMessage()); }
		}

		/** A new catalog: its header only */
		static Po made(OStack st, String tag) {
			String name = st.name == null || st.name.isBlank() ? "the stack" : "\"" + st.name.trim() + "\"";
			return parse("# " + name + " in " + tag + ": HyperZebra shows the stack in this language (Languages/" + tag + ".po)\n"
				+ "msgid \"\"\nmsgstr \"\"\n\"Language: " + tag + "\\n\"\n\"Content-Type: text/plain; charset=UTF-8\\n\"\n");
		}

		static Po parse(String text) {
			Po po = new Po();
			if (text.startsWith("\uFEFF")) text = text.substring(1);
			String[] lines = text.split("\r\n|\r|\n", -1);
			int n = lines.length;
			if (n > 0 && lines[n - 1].isEmpty()) n--; // (the file's last line break)
			Block b = new Block();
			String field = null;
			StringBuilder value = new StringBuilder();
			boolean hasStr = false;
			for (int i = 0; i < n; i++) {
				String line = lines[i], s = line.trim();
				if (s.startsWith("\"") && field != null) { value.append(unquote(s)); b.lines.add(line); continue; }
				if (field != null) { put(b, field, value.toString()); field = null; }
				boolean starts = s.startsWith("#") || s.startsWith("msgctxt") || s.startsWith("msgid ") || s.startsWith("msgid\"");
				if (hasStr && (starts || s.isEmpty())) {
					po.blocks.add(b);
					b = new Block();
					hasStr = false;
				}
				b.lines.add(line);
				if (s.isEmpty()) continue;
				if (s.startsWith("#")) {
					b.comments.add(line);
					if (s.startsWith("#,") && s.contains("fuzzy")) b.fuzzy = true;
					continue;
				}
				int space = s.indexOf(' ');
				String keyword = space < 0 ? s : s.substring(0, space);
				if (keyword.equals("msgid_plural") || keyword.startsWith("msgstr[")) { b.plural = true; if (keyword.startsWith("msgstr[")) hasStr = true; field = keyword.equals("msgstr[0]") ? "msgstr" : "ignored"; }
				else if (keyword.equals("msgctxt") || keyword.equals("msgid") || keyword.equals("msgstr")) { field = keyword; if (keyword.equals("msgstr")) hasStr = true; }
				else continue;
				value.setLength(0);
				value.append(space < 0 ? "" : unquote(s.substring(space + 1).trim()));
			}
			if (field != null) put(b, field, value.toString());
			if (!b.lines.isEmpty()) po.blocks.add(b);
			return po;
		}
		private static void put(Block b, String field, String v) {
			switch (field) {
				case "msgctxt" -> b.context = v;
				case "msgid" -> b.id = v;
				case "msgstr" -> b.str = v;
				default -> {}
			}
		}
		private static String unquote(String s) {
			if (s.length() < 2 || s.charAt(0) != '"' || s.charAt(s.length() - 1) != '"') return "";
			StringBuilder out = new StringBuilder();
			for (int i = 1; i < s.length() - 1; i++) {
				char c = s.charAt(i);
				if (c != '\\' || i + 1 >= s.length() - 1) { out.append(c); continue; }
				char e = s.charAt(++i);
				out.append(switch (e) { case 'n' -> '\n'; case 't' -> '\t'; case 'r' -> '\r'; default -> e; });
			}
			return out.toString();
		}

		private boolean mine(Block b, String id) { return b.id != null && b.id.equals(id) && b.context == null && !b.plural; }

		/** Sets an entry's translation: "added", "changed" or "same" */
		String put(String id, String str) {
			String did = null;
			for (Block b : blocks) {
				if (!mine(b, id)) continue;
				if (did != null) { b.id = null; b.changed = true; continue; } // (a second entry of the text: it goes)
				if (str.equals(b.str) && !b.fuzzy) { did = "same"; continue; }
				b.str = str;
				b.fuzzy = false;
				b.changed = true;
				did = "changed";
			}
			if (did != null) return did;
			Block b = new Block();
			b.id = id;
			b.str = str;
			b.changed = true;
			blocks.add(b);
			return "added";
		}
		/** Takes an entry out: whether it was there */
		boolean remove(String id) {
			boolean was = false;
			for (Block b : blocks) if (mine(b, id)) { b.id = null; b.changed = true; was = true; }
			return was;
		}

		/** The file's text: unchanged blocks as they were written, changed ones written again with their comments */
		String text() {
			StringBuilder out = new StringBuilder();
			for (Block b : blocks) {
				if (!b.changed) { for (String l : b.lines) out.append(l).append('\n'); continue; }
				if (b.id == null) continue; // (removed)
				if (out.length() > 0 && !out.toString().endsWith("\n\n")) out.append('\n');
				for (String c : b.comments) {
					String t = c.trim();
					if (t.startsWith("#,")) {
						// the fuzzy flag goes: the translation is the one meant now
						List<String> flags = new ArrayList<>();
						for (String f : t.substring(2).split(",")) if (!f.trim().isEmpty() && !f.trim().equals("fuzzy")) flags.add(f.trim());
						if (!flags.isEmpty()) out.append("#, ").append(String.join(", ", flags)).append('\n');
						continue;
					}
					out.append(c).append('\n');
				}
				out.append("msgid ").append(International.Catalog.quote(b.id)).append('\n');
				out.append("msgstr ").append(International.Catalog.quote(b.str)).append('\n');
			}
			return out.toString();
		}
	}
}
