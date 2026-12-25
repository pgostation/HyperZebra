import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * hz mcp's text and card tools: get_text (a field's text with its style runs), set_text_style (the style of ranges of a
 * field's text: characters, lines, words or each place a text is found), replace_text (find and replace through the fields
 * of the cards) and, for sort_cards and mark_cards, the HyperZebraTalk statement they run and the changes that record what
 * it did (the order of the cards, which are marked), done again by save_stack mode "changes".
 */
final class HzMcpText {
	private HzMcpText() {}

	/** A field as a tool names it: the field, the card whose text (a background field's own per card), and its view there */
	record Target(OField field, OCard card, OField view) {
		int cardId() { return card == null ? 0 : card.id; }
	}

	/** The field (field) on the card (card; default the card shown) that a background field's text is of */
	static Target target(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		OObject o = mcp.objectOf(HzMcp.need(a, "field"));
		if (!(o instanceof OField f)) throw new HzMcp.ToolError(HzMcp.need(a, "field") + " is not a field");
		String cardRef = HzMcp.str(a, "card");
		if (f.card instanceof OBackground bg && !Boolean.TRUE.equals(f.sharedText)) {
			OCard cd = cardRef == null || cardRef.isBlank() ? st.curCard : mcp.cardOf(cardRef);
			if (cd == null) throw new HzMcp.ToolError("card: the card whose text of the background field (none is shown)");
			if (cd.bgid != bg.id) throw new HzMcp.ToolError(HzMcp.key(cd) + " is not on " + HzMcp.key(bg) + ", the field's background");
			return new Target(f, cd, f.forCard(cd));
		}
		return new Target(f, null, f);
	}

	static OField view(OStack st, String key, int cardId) throws HzMcp.ToolError {
		OObject o = HzMcp.byKey(st, key);
		if (!(o instanceof OField f)) throw new HzMcp.ToolError(key + " is not in the stack");
		if (cardId == 0) return f;
		OCard cd = st.cardIdList.contains(cardId) ? st.GetCardbyId(cardId) : null;
		if (cd == null) throw new HzMcp.ToolError("card:" + cardId + " is not in the stack");
		return f.forCard(cd);
	}

	/** What a change of a field's text or styles marks as changed (the card's or background's, the stack) */
	static void changed(OStack st, OField f, int cardId) {
		if (f.card != null) f.card.changed = true;
		if (cardId != 0) { OCard cd = st.GetCardbyId(cardId); if (cd != null) cd.changed = true; }
		st.changed = true;
	}

	// ------------------------------------------------------------------------------------------------ get_text

	/** get_text: the text and its style runs (from, to: characters from 1; only what differs from the field's own style) */
	static Map<String, Object> getText(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		Target t = target(mcp, st, a);
		OField v = t.view();
		String text = v.getText();
		if (text == null) text = "";
		List<Object> runs = new ArrayList<>();
		int start = 0;
		OField.TextStyleSpec cur = text.isEmpty() ? null : v.textStyleAt(0);
		for (int i = 1; i <= text.length(); i++) {
			OField.TextStyleSpec s = i < text.length() ? v.textStyleAt(i) : null;
			if (s != null && same(s, cur)) continue;
			Map<String, Object> run = differs(v, cur);
			if (!run.isEmpty()) {
				Map<String, Object> r = LspJson.obj("from", start + 1, "to", i);
				r.putAll(run);
				runs.add(r);
			}
			start = i;
			cur = s;
		}
		Map<String, Object> m = LspJson.obj("field", HzMcp.key(t.field()));
		if (t.card() != null) m.put("card", HzMcp.key(t.card()));
		m.put("text", text);
		m.put("length", text.length());
		m.put("fieldStyle", LspJson.obj("textFont", v.textFont, "textSize", v.textSize, "textStyle", TUtil.textStyleName(v.textStyle)));
		m.put("runs", runs);
		if (runs.isEmpty()) m.put("note", "All of the text is in the field's own style");
		return m;
	}

	private static boolean same(OField.TextStyleSpec x, OField.TextStyleSpec y) {
		return x != null && y != null && java.util.Objects.equals(x.font, y.font) && x.size == y.size && x.style == y.style && x.color == y.color;
	}

	private static Map<String, Object> differs(OField v, OField.TextStyleSpec s) {
		Map<String, Object> m = new LinkedHashMap<>();
		if (s == null) return m;
		if (s.font != null && !s.font.equalsIgnoreCase(v.textFont == null ? "" : v.textFont)) m.put("textFont", s.font);
		if (s.size != v.textSize) m.put("textSize", s.size);
		if (s.style != v.textStyle) m.put("textStyle", TUtil.textStyleName(s.style));
		if (s.color != -1) m.put("textColor", String.format("#%06X", s.color & 0xFFFFFF));
		return m;
	}

	// ------------------------------------------------------------------------------------------------ set_text_style

	/** The styles of ranges of a field's text ([start, end) characters from 0); null: kept as each run has it (color -1: the field's) */
	record SetTextStyle(String key, int cardId, List<int[]> ranges, String font, Integer size, Integer style, Integer color) implements HzMcpAuthoring.Op {
		public String what() { return "set the text style of " + ranges.size() + " range(s) of " + key + (cardId != 0 ? " on card:" + cardId : ""); }
		public void apply(OStack st) throws HzMcp.ToolError {
			OField v = view(st, key, cardId);
			String text = v.getText() == null ? "" : v.getText();
			for (int[] r : ranges) if (r[0] < 0 || r[1] > text.length() || r[0] >= r[1]) throw new HzMcp.ToolError("the text of " + key + " is not as it was");
			for (int[] r : ranges) v.restyleText(r[0], r[1], s -> {
				if (font != null) s.font = font;
				if (size != null) s.size = size;
				if (style != null) s.style = style;
				if (color != null) s.color = color;
			});
			changed(st, v.viewOf != null ? v.viewOf : v, cardId);
		}
	}

	/** set_text_style: chars, lines or words [from, to] (from 1), or each place text is found (occurrence), or all of it */
	static Map<String, Object> setTextStyle(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		Target t = target(mcp, st, a);
		au.needInFile(t.field());
		if (t.card() != null) au.needInFile(t.card());
		String text = t.view().getText() == null ? "" : t.view().getText();
		if (text.isEmpty()) throw new HzMcp.ToolError(HzMcp.key(t.field()) + " has no text" + (t.card() != null ? " on " + HzMcp.key(t.card()) : ""));
		List<int[]> ranges = ranges(text, a);
		String font = HzMcp.str(a, "textFont");
		Integer size = null, style = null, color = null;
		if (a.get("textSize") != null) {
			try { size = (int) Math.round(Double.parseDouble(HzMcpAuthoring.value(a.get("textSize")))); }
			catch (NumberFormatException e) { size = 0; }
			if (size < 1 || size > 512) throw new HzMcp.ToolError("textSize: a size in points, 1 to 512");
		}
		if (a.get("textStyle") != null) {
			String s = HzMcpAuthoring.value(a.get("textStyle")).trim();
			style = TUtil.textStyleValue(s);
			if (style == 0 && !s.equalsIgnoreCase("plain")) throw new HzMcp.ToolError("textStyle: plain, or bold, italic, underline, outline, shadow, condense, extend, group (several: \"bold,italic\")");
		}
		if (a.get("textColor") != null) {
			String c = HzMcpAuthoring.value(a.get("textColor")).trim();
			if (c.isEmpty() || c.equalsIgnoreCase("none") || c.equalsIgnoreCase("default")) color = -1;
			else {
				try { color = TUtil.colorValue("textColor", c).getRGB() & 0xFFFFFF; }
				catch (xTalkException e) { throw new HzMcp.ToolError("textColor: a colour name, #RRGGBB or r,g,b of 0-255 (none: the field's)"); }
			}
		}
		if (font != null && font.isBlank()) font = null;
		if (font == null && size == null && style == null && color == null) throw new HzMcp.ToolError("Give textStyle, textFont, textSize or textColor");
		au.did(st, new SetTextStyle(HzMcp.key(t.field()), t.cardId(), ranges, font == null ? null : font.trim(), size, style, color));
		Map<String, Object> m = LspJson.obj("field", HzMcp.key(t.field()));
		if (t.card() != null) m.put("card", HzMcp.key(t.card()));
		List<Object> l = new ArrayList<>();
		for (int[] r : ranges.subList(0, Math.min(ranges.size(), 50)))
			l.add(LspJson.obj("from", r[0] + 1, "to", r[1], "text", shortText(text.substring(r[0], r[1]))));
		m.put("styled", l);
		if (ranges.size() > 50) m.put("more", ranges.size() - 50);
		return m;
	}

	/** The ranges ([start, end) from 0) the arguments name in text */
	static List<int[]> ranges(String text, Map<String, Object> a) throws HzMcp.ToolError {
		List<int[]> out = new ArrayList<>();
		int given = (a.get("chars") != null ? 1 : 0) + (a.get("lines") != null ? 1 : 0) + (a.get("words") != null ? 1 : 0) + (a.get("text") != null ? 1 : 0);
		if (given > 1) throw new HzMcp.ToolError("Give one of chars, lines, words or text");
		if (a.get("chars") != null) {
			int[] ft = fromTo(a.get("chars"), "chars", text.length());
			out.add(new int[] {ft[0] - 1, ft[1]});
		} else if (a.get("lines") != null || a.get("words") != null) {
			boolean lines = a.get("lines") != null;
			List<int[]> parts = lines ? lines(text) : words(text);
			int[] ft = fromTo(a.get(lines ? "lines" : "words"), lines ? "lines" : "words", parts.size());
			int s = parts.get(ft[0] - 1)[0], e = parts.get(ft[1] - 1)[1];
			if (e > s) out.add(new int[] {s, e});
			else throw new HzMcp.ToolError("Those " + (lines ? "lines are" : "words are") + " empty");
		} else if (a.get("text") != null) {
			String find = HzMcpAuthoring.value(a.get("text"));
			if (find.isEmpty()) throw new HzMcp.ToolError("text: the text to style where it is found");
			boolean cs = HzMcp.bool(a, "caseSensitive", false);
			List<int[]> found = find(text, find, cs, HzMcp.bool(a, "wholeWord", false));
			if (found.isEmpty()) throw new HzMcp.ToolError("\"" + find + "\" is not in the field's text");
			Object occ = a.get("occurrence");
			if (occ == null || HzMcpAuthoring.value(occ).trim().equalsIgnoreCase("all")) out.addAll(found);
			else {
				int n;
				try { n = (int) Math.round(Double.parseDouble(HzMcpAuthoring.value(occ))); }
				catch (NumberFormatException e) { n = 0; }
				if (n < 1 || n > found.size()) throw new HzMcp.ToolError("occurrence: 1 to " + found.size() + ", or \"all\"");
				out.add(found.get(n - 1));
			}
		} else out.add(new int[] {0, text.length()});
		return out;
	}

	/** [from, to] (or one number) from 1, within count */
	private static int[] fromTo(Object v, String what, int count) throws HzMcp.ToolError {
		String[] p = HzMcpAuthoring.value(v).split(",");
		int from, to;
		try {
			from = (int) Math.round(Double.parseDouble(p[0].trim()));
			to = p.length > 1 ? (int) Math.round(Double.parseDouble(p[1].trim())) : from;
		} catch (NumberFormatException e) { throw new HzMcp.ToolError(what + ": [from, to] from 1 (or one number)"); }
		if (count == 0) throw new HzMcp.ToolError("The text has no " + what);
		if (from < 1 || to < from || to > count) throw new HzMcp.ToolError(what + ": [from, to] from 1 to " + count);
		return new int[] {from, to};
	}

	/** Each line's [start, end) (without its return) */
	static List<int[]> lines(String text) {
		List<int[]> l = new ArrayList<>();
		int s = 0;
		for (int i = 0; i <= text.length(); i++) {
			if (i == text.length() || text.charAt(i) == '\n' || text.charAt(i) == '\r') {
				l.add(new int[] {s, i});
				if (i < text.length() && text.charAt(i) == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
				s = i + 1;
			}
		}
		if (l.size() > 1 && text.endsWith("\n")) l.remove(l.size() - 1); // (a last return ends the last line, as in HyperTalk)
		return l;
	}

	/** Each word's [start, end): what is between spaces, tabs and returns, as HyperTalk's words */
	static List<int[]> words(String text) {
		List<int[]> l = new ArrayList<>();
		int s = -1;
		for (int i = 0; i <= text.length(); i++) {
			boolean space = i == text.length() || Character.isWhitespace(text.charAt(i));
			if (space && s >= 0) { l.add(new int[] {s, i}); s = -1; }
			else if (!space && s < 0) s = i;
		}
		return l;
	}

	/** Each place find is in text */
	static List<int[]> find(String text, String find, boolean caseSensitive, boolean wholeWord) {
		List<int[]> l = new ArrayList<>();
		if (find.isEmpty()) return l;
		for (int i = 0; i + find.length() <= text.length(); i++) {
			if (!text.regionMatches(!caseSensitive, i, find, 0, find.length())) continue;
			int e = i + find.length();
			if (wholeWord && (i > 0 && Character.isLetterOrDigit(text.charAt(i - 1)) || e < text.length() && Character.isLetterOrDigit(text.charAt(e)))) continue;
			l.add(new int[] {i, e});
			i = e - 1;
		}
		return l;
	}

	static String shortText(String s) {
		String one = s.replace('\n', ' ').replace('\r', ' ');
		return one.length() <= 60 ? one : one.substring(0, 57) + "…";
	}

	// ------------------------------------------------------------------------------------------------ replace_text

	/** One field's places (on a card, or 0: its own text) */
	record FieldEdit(String key, int cardId, List<int[]> at) {}

	/** Text put in place of each place found (the style there carried over, as when the user types over a selection) */
	record ReplaceText(String find, String replace, List<FieldEdit> edits) implements HzMcpAuthoring.Op {
		public String what() {
			int n = 0;
			for (FieldEdit e : edits) n += e.at.size();
			return "replace \"" + shortText(find) + "\" with \"" + shortText(replace) + "\" in " + n + " place(s)";
		}
		public void apply(OStack st) throws HzMcp.ToolError {
			for (FieldEdit e : edits) {
				OField v = view(st, e.key, e.cardId);
				String text = v.getText() == null ? "" : v.getText();
				for (int i = e.at.size() - 1; i >= 0; i--) {
					int[] r = e.at.get(i);
					if (r[1] > text.length() || !text.substring(r[0], r[1]).equalsIgnoreCase(find))
						throw new HzMcp.ToolError("the text of " + e.key + (e.cardId != 0 ? " on card:" + e.cardId : "") + " is not as it was");
					String now = text.substring(0, r[0]) + replace + text.substring(r[1]);
					// (as typing over a selection: the new text takes the style of the first character it replaces; a put's
					// rule would give it the style of the character after)
					if (replace.isEmpty()) OField.changeForNextText(new int[] {r[0], r[1], 0});
					else OField.typedChangeForNextText(r[0], r[1], replace.length());
					v.setText(now);
					text = now;
				}
				changed(st, v.viewOf != null ? v.viewOf : v, e.cardId);
			}
		}
	}

	/** replace_text: in the fields of the cards (all, the marked ones, or one), or in one field; dryRun lists the places */
	static Map<String, Object> replaceText(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String find = HzMcp.needText(a, "find");
		Object rv = a.get("replace");
		if (rv == null) throw new HzMcp.ToolError("replace: the text put in its place (\"\" takes it out)");
		String replace = HzMcpAuthoring.value(rv);
		boolean cs = HzMcp.bool(a, "caseSensitive", false), whole = HzMcp.bool(a, "wholeWord", false), dry = HzMcp.bool(a, "dryRun", false);
		// the cards
		String which = HzMcp.str(a, "cards");
		List<Integer> cards = new ArrayList<>();
		if (which == null || which.isBlank() || which.trim().equalsIgnoreCase("all")) cards.addAll(st.cardIdList);
		else if (which.trim().equalsIgnoreCase("marked")) {
			for (int id : new ArrayList<>(st.cardIdList)) { OCard cd = st.GetCardbyId(id); if (cd != null && Boolean.TRUE.equals(cd.marked)) cards.add(id); }
		} else cards.add(mcp.cardOf(which).id);
		OField only = null;
		if (HzMcp.str(a, "field") != null && !HzMcp.str(a, "field").isBlank()) {
			OObject o = mcp.objectOf(HzMcp.str(a, "field"));
			if (!(o instanceof OField f)) throw new HzMcp.ToolError(HzMcp.str(a, "field") + " is not a field");
			only = f.viewOf != null ? f.viewOf : f;
		}
		// the fields with their texts, each once
		List<FieldEdit> edits = new ArrayList<>();
		List<Object> fields = new ArrayList<>(), skipped = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>();
		int total = 0;
		for (int id : cards) {
			OCard cd = st.GetCardbyId(id);
			if (cd == null) continue;
			List<OField> list = new ArrayList<>();
			if (cd.fldList != null) list.addAll(cd.fldList);
			OBackground bg = cd.getBg();
			if (bg != null && bg.fldList != null) list.addAll(bg.fldList);
			for (OField f : list) {
				if (only != null && f != only) continue;
				boolean perCard = f.card instanceof OBackground && !Boolean.TRUE.equals(f.sharedText);
				String key = HzMcp.key(f);
				if (key == null || !seen.add(key + (perCard ? "@" + id : ""))) continue;
				OField v = perCard ? f.forCard(cd) : f;
				String text = v.getText() == null ? "" : v.getText();
				List<int[]> at = find(text, find, cs, whole);
				if (at.isEmpty()) continue;
				if (!au.isInFile(f) || perCard && !au.isInFile(cd)) { skipped.add(key + (perCard ? " on card:" + id : "")); continue; }
				total += at.size();
				if (total > 5000) throw new HzMcp.ToolError("More than 5000 places: narrow it (field, cards, wholeWord, caseSensitive)");
				edits.add(new FieldEdit(key, perCard ? id : 0, at));
				if (fields.size() < 100) {
					int[] r = at.get(0);
					String around = text.substring(Math.max(0, r[0] - 20), Math.min(text.length(), r[1] + 20));
					Map<String, Object> e = LspJson.obj("field", key);
					if (perCard || f.card instanceof OCard) e.put("card", "card:" + (perCard ? id : f.card.id));
					e.put("count", at.size());
					e.put("first", shortText(around));
					fields.add(e);
				}
			}
		}
		Map<String, Object> m = LspJson.obj(dry ? "found" : "replaced", total, "fields", fields);
		if (edits.size() > fields.size()) m.put("moreFields", edits.size() - fields.size());
		if (!skipped.isEmpty()) m.put("skipped", LspJson.obj("fields", skipped, "why", "made while the stack ran (by a script), not by these tools: the stack's file does not have them"));
		if (total == 0) { m.put("note", "\"" + find + "\" is not in those fields"); return m; }
		if (dry) { m.put("note", "Nothing was changed (dryRun)"); return m; }
		au.did(st, new ReplaceText(find, replace, edits));
		return m;
	}

	// ------------------------------------------------------------------------------------------------ sort_cards, mark_cards

	/** The order of the cards a sort left (the cards of the file; others keep their places) */
	record CardOrder(List<Integer> ids) implements HzMcpAuthoring.Op {
		public String what() { return "sort the cards (" + ids.size() + ")"; }
		public void apply(OStack st) throws HzMcp.ToolError {
			List<Integer> places = new ArrayList<>();
			Set<Integer> mine = new LinkedHashSet<>(ids);
			for (int i = 0; i < st.cardIdList.size(); i++) if (mine.contains(st.cardIdList.get(i))) places.add(i);
			if (places.size() != ids.size()) throw new HzMcp.ToolError("the stack's cards are not as they were");
			for (int i = 0; i < places.size(); i++) st.cardIdList.set(places.get(i), ids.get(i));
			st.firstCard = st.cardIdList.get(0);
			st.changed = true;
		}
	}

	/** Cards marked or unmarked */
	record SetMarks(Map<Integer, Boolean> marks) implements HzMcpAuthoring.Op {
		public String what() {
			int on = 0;
			for (boolean b : marks.values()) if (b) on++;
			return "mark " + on + " card(s), unmark " + (marks.size() - on);
		}
		public void apply(OStack st) throws HzMcp.ToolError {
			for (Map.Entry<Integer, Boolean> e : marks.entrySet()) {
				OCard cd = st.cardIdList.contains(e.getKey()) ? st.GetCardbyId(e.getKey()) : null;
				if (cd == null) throw new HzMcp.ToolError("card:" + e.getKey() + " is not in the stack");
				cd.marked = e.getValue();
				cd.changed = true;
			}
			st.changed = true;
		}
	}

	/** Each card's mark */
	static Map<Integer, Boolean> marks(OStack st) {
		Map<Integer, Boolean> m = new LinkedHashMap<>();
		for (int id : new ArrayList<>(st.cardIdList)) { OCard cd = st.GetCardbyId(id); if (cd != null) m.put(id, Boolean.TRUE.equals(cd.marked)); }
		return m;
	}

	/** sort_cards' statement: sort [marked] cards [of bkgnd id n] direction type by expression */
	static String sortStatement(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String by = HzMcp.need(a, "by").trim();
		if (by.isEmpty() || by.contains("\n")) throw new HzMcp.ToolError("by: one expression, evaluated on each card (field \"Name\", the short name of this card …)");
		String dir = HzMcp.str(a, "direction");
		dir = dir == null || dir.isBlank() ? "ascending" : dir.trim().toLowerCase(java.util.Locale.ROOT);
		if (!dir.equals("ascending") && !dir.equals("descending")) throw new HzMcp.ToolError("direction: ascending or descending");
		String type = HzMcp.str(a, "type");
		type = type == null || type.isBlank() ? "text" : type.trim().toLowerCase(java.util.Locale.ROOT);
		if (!List.of("text", "numeric", "international", "datetime").contains(type)) throw new HzMcp.ToolError("type: text, numeric, international or dateTime");
		StringBuilder b = new StringBuilder("sort ");
		if (HzMcp.bool(a, "marked", false)) b.append("marked ");
		b.append("cards ");
		String bg = HzMcp.str(a, "background");
		if (bg != null && !bg.isBlank()) {
			OObject o = mcp.objectOf(bg);
			if (!(o instanceof OBackground)) throw new HzMcp.ToolError(bg + " is not a background");
			b.append("of bkgnd id ").append(o.id).append(' ');
		}
		return b.append(dir).append(' ').append(type.equals("datetime") ? "dateTime" : type).append(" by ").append(by).toString();
	}

	/** mark_cards' statement(s): the cards given, all, those where an expression is true, or those a text is found on */
	static String markStatement(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String verb = HzMcp.bool(a, "unmark", false) ? "unmark" : "mark";
		List<Object> cards = LspJson.list(a, "cards");
		String where = HzMcp.str(a, "where"), finding = HzMcp.str(a, "finding");
		boolean all = HzMcp.bool(a, "all", false);
		int given = (cards.isEmpty() ? 0 : 1) + (where != null ? 1 : 0) + (finding != null ? 1 : 0) + (all ? 1 : 0);
		if (given != 1) throw new HzMcp.ToolError("Give one of cards (a list), all: true, where (an expression true on the cards to mark) or finding (a text)");
		if (all) return verb + " all cards";
		if (!cards.isEmpty()) {
			if (cards.size() > 1000) throw new HzMcp.ToolError("cards: at most 1000 (where or finding marks more)");
			StringBuilder b = new StringBuilder();
			for (Object c : cards) b.append(verb).append(" card id ").append(mcp.cardOf(HzMcpAuthoring.value(c)).id).append('\n');
			return b.toString().trim();
		}
		if (where != null) {
			if (where.isBlank() || where.contains("\n")) throw new HzMcp.ToolError("where: one expression, true or false on each card");
			return verb + " cards where " + where.trim();
		}
		if (finding.isEmpty()) throw new HzMcp.ToolError("finding: the text to find on the cards");
		String mode = HzMcp.str(a, "mode");
		StringBuilder b = new StringBuilder(verb).append(" cards by finding ");
		if (mode != null && !mode.isBlank()) {
			String m = mode.trim().toLowerCase(java.util.Locale.ROOT);
			if (!List.of("whole", "word", "chars", "string").contains(m)) throw new HzMcp.ToolError("mode: whole, word, chars or string (as find has them)");
			b.append(m).append(' ');
		}
		b.append(HzMcpMenus.literal(finding));
		String in = HzMcp.str(a, "in");
		if (in != null && !in.isBlank()) {
			OObject o = mcp.objectOf(in);
			if (!(o instanceof OField f)) throw new HzMcp.ToolError(in + " is not a field");
			b.append(" in ").append(f.card instanceof OBackground ? "bkgnd" : "card").append(" field id ").append(f.id);
		}
		return b.toString();
	}

	/** After sort_cards' or mark_cards' run: what changed recorded (cards made by the run's scripts left out; au null: attached
	 *  to the app, which saves the stack itself) and told */
	static void recordRun(HzMcpAuthoring au, OStack st, boolean sort, List<Integer> orderBefore, Map<Integer, Boolean> marksBefore,
			Map<String, Object> m) throws HzMcp.ToolError {
		// a handler of that name in the message path takes the command, as in HyperCard (it decides unless it passes it)
		String word = String.valueOf(m.get("ran")).split(" ", 2)[0];
		if (st.curCard != null && HzCli.hasHandler(st.curCard, word))
			m.put("handlerNote", "The stack's scripts have an \"on " + word + "\" handler in the message path: it took the command "
				+ "first, as in HyperCard (what it did unless it passed it is what happened)");
		if (sort) {
			List<Integer> before = new ArrayList<>(), after = new ArrayList<>();
			for (int id : orderBefore) if (au == null || au.isInFile("card:" + id)) before.add(id);
			for (int id : st.cardIdList) if (au == null || au.isInFile("card:" + id)) after.add(id);
			int moved = 0;
			for (int i = 0; i < Math.min(before.size(), after.size()); i++) if (!before.get(i).equals(after.get(i))) moved++;
			if (au != null && moved > 0 && new LinkedHashSet<>(before).equals(new LinkedHashSet<>(after))) au.did(st, new CardOrder(after));
			m.put("moved", moved);
			List<Object> order = new ArrayList<>();
			for (int i = 0; i < Math.min(st.cardIdList.size(), 50); i++) {
				OCard cd = st.GetCardbyId(st.cardIdList.get(i));
				order.add(LspJson.obj("number", i + 1, "key", "card:" + st.cardIdList.get(i), "name", cd == null || cd.name == null ? "" : cd.name));
			}
			m.put("order", order);
			if (st.cardIdList.size() > 50) m.put("moreCards", st.cardIdList.size() - 50);
		} else {
			Map<Integer, Boolean> now = marks(st), change = new LinkedHashMap<>();
			int marked = 0;
			for (Map.Entry<Integer, Boolean> e : now.entrySet()) {
				if (e.getValue()) marked++;
				if (!e.getValue().equals(marksBefore.get(e.getKey())) && (au == null || au.isInFile("card:" + e.getKey()))) change.put(e.getKey(), e.getValue());
			}
			if (au != null && !change.isEmpty()) au.did(st, new SetMarks(change));
			m.put("changed", change.size());
			m.put("markedCards", marked);
		}
	}
}
