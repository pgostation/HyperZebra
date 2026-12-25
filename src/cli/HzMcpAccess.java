import java.awt.Color;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * hz mcp's check_access: what a screen reader (VoiceOver, NVDA, the web player's ARIA layer) makes of the stack's buttons and
 * fields, by the same rules as the app and the page (PartAccess: a part's name, else its tooltip, else a button's first line
 * of contents, else "Card button 3"). It finds:
 * <ul>
 * <li>unnamed (error): a part read only as "Card button 3", "Background field 2" (an icon or a picture with no name)</li>
 * <li>sameName (warning): two parts of one card read with the same name and doing different things</li>
 * <li>lowContrast (warning): text in its colours below 4.5:1 (WCAG 1.4.3), on an opaque part with colours of its own</li>
 * <li>small (advice): a button smaller than 24 × 24 points to click or tap (WCAG 2.5.8)</li>
 * </ul>
 * Shown parts only (a hidden one is checked when it is shown). With a card, also what a screen reader reads there, in order.
 */
final class HzMcpAccess {
	private HzMcpAccess() {}

	static Map<String, Object> check(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String cardRef = HzMcp.str(a, "card");
		int max = Math.max(1, Math.min(500, HzMcp.num(a, "max", 100)));
		List<OCard> cards = new ArrayList<>();
		if (cardRef != null && !cardRef.isBlank()) cards.add(mcp.cardOf(cardRef));
		else for (int id : new ArrayList<>(st.cardIdList)) { OCard cd = st.GetCardbyId(id); if (cd != null) cards.add(cd); }
		List<Object> problems = new ArrayList<>();
		Map<String, Integer> counts = new LinkedHashMap<>();
		java.util.Set<OObject> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		int parts = 0;
		for (OCard cd : cards) {
			List<OObject> shown = new ArrayList<>();
			for (OCardBase owner : new OCardBase[] {cd.bg, cd}) {
				if (owner == null) continue;
				for (OObject o : owner.stacking()) if ((o instanceof OButton || o instanceof OField) && o.isShown()) shown.add(o);
			}
			// each part once (a background's are on each of its cards), the names compared on each card
			for (OObject o : shown) {
				if (!seen.add(o)) continue;
				parts++;
				String name = PartAccess.name(o);
				if (name.equals(PartAccess.kindName(o)))
					add(problems, counts, max, o, cd, "unnamed", "error", "A screen reader says only \"" + name + "\": nothing tells what it is"
						+ (o instanceof OButton b && b.icon != 0 ? " (an icon with no name)" : ""),
						"Give it a name (set_properties {\"name\": …}; showName can stay off) or a tooltip (set_properties {\"tooltip\": …})");
				double ratio = contrast(o);
				if (ratio > 0 && ratio < 4.5)
					add(problems, counts, max, o, cd, "lowContrast", "warning", String.format(Locale.ROOT, "Its text and background colours are %.1f:1 (4.5:1 is needed to read them)", ratio),
						"Darken the text or lighten the background (textColor, backColor)");
				if (o instanceof OButton b && b.enabled && (b.width < 24 || b.height < 24))
					add(problems, counts, max, o, cd, "small", "advice", "It is " + b.width + " × " + b.height + " points: under 24 × 24, it is hard to click or tap",
						"Make it at least 24 × 24, or leave room round it");
			}
			Map<String, OObject> byName = new LinkedHashMap<>();
			for (OObject o : shown) {
				if (!(o instanceof OButton)) continue;
				String name = PartAccess.name(o);
				if (name.equals(PartAccess.kindName(o))) continue;
				OObject other = byName.putIfAbsent(name.toLowerCase(Locale.ROOT), o);
				if (other != null && !HzMcp.scriptText(other).equals(HzMcp.scriptText(o)))
					add(problems, counts, max, o, cd, "sameName", "warning", "It is read as \"" + name + "\", as " + mcp.ref(other) + " on the same card is, and does something else",
						"Give each its own name, or a tooltip that tells them apart");
			}
		}
		Map<String, Object> m = LspJson.obj("cards", cards.size(), "parts", parts, "count", counts.values().stream().mapToInt(Integer::intValue).sum(),
			"byKind", counts, "problems", problems);
		if ((int) m.get("count") > problems.size()) m.put("more", (int) m.get("count") - problems.size());
		if (cards.size() == 1) m.put("reads", reading(mcp, st, cards.get(0)));
		m.put("note", "As VoiceOver, NVDA and the web player read them (a part's name, else its tooltip, else a button's first line, "
			+ "else \"Card button 3\"). Shown parts only." + (cards.size() == 1 ? " reads: what a screen reader says on this card, back to front." : ""));
		return m;
	}

	private static void add(List<Object> problems, Map<String, Integer> counts, int max, OObject o, OCard cd, String kind, String severity, String message, String fix) {
		counts.merge(kind, 1, Integer::sum);
		if (problems.size() >= max) return;
		Map<String, Object> p = LspJson.obj("object", HzMcp.key(o), "card", HzMcp.key(cd), "kind", kind, "severity", severity,
			"role", PartAccess.role(o), "name", PartAccess.name(o), "rect", List.of(o.left, o.top, o.left + o.width, o.top + o.height),
			"message", message, "fix", fix);
		problems.add(p);
	}

	/** What a screen reader says on the card: each shown button and field from the back, its role, name and description */
	private static List<Object> reading(HzMcp mcp, OStack st, OCard cd) {
		List<Object> out = new ArrayList<>();
		for (OCardBase owner : new OCardBase[] {cd.bg, cd}) {
			if (owner == null) continue;
			for (OObject o : owner.stacking()) {
				if (!(o instanceof OButton || o instanceof OField) || !o.isShown()) continue;
				Map<String, Object> e = LspJson.obj("object", HzMcp.key(o), "role", PartAccess.role(o), "name", PartAccess.name(o));
				String d = PartAccess.description(o);
				if (!d.isEmpty()) e.put("description", d);
				if (o instanceof OButton b && !b.enabled) e.put("disabled", true);
				out.add(e);
			}
		}
		return out;
	}

	/** The text's contrast with its background (1 to 21), or 0 when it is not known: a transparent part (over the card's
	 *  picture), or one in black on white (the colours it was given none of) */
	static double contrast(OObject o) {
		Color fg, bg;
		if (o instanceof OButton b) {
			if (b.style == 1 || b.style >= 8 || b.icon != 0 && !b.showName) return 0;
			fg = b.color; bg = b.bgColor;
		} else if (o instanceof OField f) {
			if (f.style <= 1) return 0;
			fg = f.color; bg = f.bgColor;
		} else return 0;
		if (fg == null || bg == null || Color.BLACK.equals(fg) && Color.WHITE.equals(bg)) return 0;
		double l1 = luminance(fg), l2 = luminance(bg);
		return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
	}

	private static double luminance(Color c) {
		return 0.2126 * channel(c.getRed()) + 0.7152 * channel(c.getGreen()) + 0.0722 * channel(c.getBlue());
	}
	private static double channel(int v) {
		double s = v / 255.0;
		return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
	}
}
