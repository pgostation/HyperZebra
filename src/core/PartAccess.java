/**
 * What a card's buttons and fields are to a screen reader (VoiceOver, NVDA, the browser's accessibility tree): a role, a name and
 * a description, worked out the same way on the desktop (the Swing parts' AccessibleContexts: OButton/OField views, MyPanel) and in
 * the web player (the page's ARIA layer over the canvas: "access", see {@link #cardText}).
 * <ul>
 * <li>name: the part's name (a button's label when it has one; the desktop shows it translated: StackTranslation), also when showName is off (a transparent
 *     "Next" button over an arrow in the card picture); else its tooltip; else, for a button, the first line of its contents;
 *     else what HyperCard calls it ("Card button 3")</li>
 * <li>description: the tooltip, when the name is not already it</li>
 * <li>a field's value is its text (the Swing text area gives it itself; the page gets it in the description)</li>
 * </ul>
 */
final class PartAccess {
	private PartAccess() {}

	private static String t(String english) {
		International intl = HZ.intl();
		return intl == null ? english : intl.getDialogText(english);
	}
	private static String firstLine(String s) {
		if (s == null) return "";
		int nl = s.indexOf('\n'), cr = s.indexOf('\r');
		int end = nl < 0 ? cr : cr < 0 ? nl : Math.min(nl, cr);
		return (end < 0 ? s : s.substring(0, end)).trim();
	}
	private static boolean background(OObject part) {
		return part.parent != null && "background".equals(part.parent.objectType);
	}

	/** The tooltip the stack gave the part (set the tooltip of …: OpenXTalk), or "" */
	static String tooltip(OObject part) {
		String s = part == null ? null : part.userProp("tooltip");
		return s == null ? "" : s.trim();
	}

	/** The part's accessible name (never empty for a button or field) */
	static String name(OObject part) {
		if (part == null) return "";
		String own = part.name == null ? "" : part.name.trim();
		if (part instanceof OButton b) {
			if (!own.isEmpty()) return b.label != null && !b.label.trim().isEmpty() ? b.label.trim() : own; // (OpenXTalk: the label is the caption)
			String tip = tooltip(part);
			if (!tip.isEmpty()) return tip;
			if (b.style != 8) { String c = firstLine(b.getText()); if (!c.isEmpty()) return c; }
		} else {
			if (!own.isEmpty()) return own;
			String tip = tooltip(part);
			if (!tip.isEmpty()) return tip;
		}
		return kindName(part);
	}

	/** "Card button 3", "Background field 2": the part as HyperCard numbers it */
	static String kindName(OObject part) {
		boolean button = part instanceof OButton;
		String kind = t(button ? (background(part) ? "Background button " : "Card button ") : (background(part) ? "Background field " : "Card field "));
		int number = 0;
		if (part.parent instanceof OCardBase owner) number = button ? owner.GetNumberof((OButton) part) : owner.GetNumberof((OField) part);
		return (kind.trim() + " " + number).trim();
	}

	/** The tooltip when the name is not it, else "" */
	static String description(OObject part) {
		String tip = tooltip(part);
		return tip.isEmpty() || tip.equals(name(part)) ? "" : tip;
	}
	/** A field's text with its rubies' readings after their bases, 漢字(かんじ) (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.3); the
	 *  text alone when it has none */
	static String textWithReadings(OField f) {
		String text = f.getText() == null ? "" : f.getText();
		java.util.ArrayList<Ruby> rubies = f.rubiesNow();
		return rubies == null ? text : Ruby.withReadings(text, rubies);
	}

	/** button, checkbox, radio, popup, scrollbar; textbox (a field one can type into), list (a list field), text (a locked one) */
	static String role(OObject part) {
		if (part instanceof OButton b) {
			switch (b.style) {
			case 8: return "popup";
			case 9: return "checkbox";
			case 10: return "radio";
			case 11: return "scrollbar";
			default: return "button";
			}
		}
		if (part instanceof OField f) {
			if (f.isListField()) return "list";
			return f.enabled ? "text" : "textbox"; // (a field's enabled is its lockText)
		}
		return "";
	}

	/** The card's accessible name: its name, else "Card 3", with "3 of 12" after */
	static String cardName(OStack st) {
		if (st == null || st.curCard == null) return "";
		OCard cd = st.curCard;
		int n = st.GetNumberof(cd);
		String own = cd.name == null || cd.name.isEmpty() ? t("Card") + " " + n : cd.name;
		return own + " (" + n + " / " + st.cardIdList.size() + ")";
	}
	/** The picture's accessible name ("Card picture", "Background picture") */
	static String pictureName(OCardBase base) {
		return t(base != null && "background".equals(base.objectType) ? "Background picture" : "Card picture");
	}

	/** A name as the stack's own translations show it in HyperZebra's language (StackShown), else as it is */
	private static String shown(OStack st, String text) {
		java.util.Map<String, String> own = StackShown.own(st);
		String s = own == null || text == null || text.isEmpty() ? null : StackLanguages.lookup(own, text);
		return s == null ? text : s;
	}
	private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\r', '\n'); }
	private static String oneLine(String s) { return clean(s).replace('\n', ' '); }

	/**
	 * The current card for the page's ARIA layer: the first line "C&lt;tab&gt;card name&lt;tab&gt;number&lt;tab&gt;count&lt;tab&gt;card width&lt;tab&gt;height",
	 * then a line for
	 * each shown button and field from the back (the background's) to the front:
	 * <pre>role&lt;tab&gt;left&lt;tab&gt;top&lt;tab&gt;width&lt;tab&gt;height&lt;tab&gt;name&lt;tab&gt;description&lt;tab&gt;state&lt;tab&gt;value</pre>
	 * state: 1/0 for a check box's or radio's hilite (also a hilited button's), d for a disabled button, 3 for a part put in the 3D space; value: a field's text
	 * (its lines joined by \u001f) or a pop-up's chosen item; a field then has its line height and scroll after. Empty when
	 * there is no card. Names, a pop-up's choice and a field's lines are as the page draws them: in HyperZebra's language when
	 * the stack has its own translations (StackShown; a screen reader read the Japanese of a stack shown in English).
	 * A dialogue that goes on (DIALOGUE-SPEC-ja.md) adds a last line "L&lt;tab&gt;its line&lt;tab&gt;its choices", which the page says once as they come.
	 */
	static String cardText(OStack st) {
		if (st == null || st.curCard == null) return "";
		OCard cd = st.curCard;
		StringBuilder sb = new StringBuilder();
		String cardName = cd.name == null || cd.name.isEmpty() ? t("Card") + " " + st.GetNumberof(cd) : shown(st, cd.name);
		sb.append("C\t").append(oneLine(cardName)).append('\t').append(st.GetNumberof(cd)).append('\t').append(st.cardIdList.size())
			.append('\t').append(st.width).append('\t').append(st.height).append('\n');
		for (OCardBase owner : new OCardBase[] {cd.bg, cd}) {
			if (owner == null) continue;
			for (OObject o : owner.stacking()) {
				if (!(o instanceof OButton || o instanceof OField) || !o.isShown()) continue;
				OObject part = o;
				String state = "", value = "";
				if (part instanceof OButton b) {
					if (b.style == 9 || b.style == 10 || b.getHilite()) state = b.getHilite() ? "1" : "0";
					if (!b.enabled) state += "d";
					if (b.style == 8) {
						String[] items = b.getText() == null ? new String[0] : b.getText().split("\n");
						int line = b.getSelectedLine();
						if (line >= 1 && line <= items.length) value = StackShown.item(b, items[line - 1]);
					}
				} else {
					TranslatedLines t = part instanceof OField f ? StackShown.field(f, f.getText()) : null;
					value = clean(t != null ? t.text : part instanceof OField f ? textWithReadings(f) : part.getText()).replace('\n', '\u001f'); // (with the rubies' readings)
				}
				String name = part instanceof OButton b ? StackShown.name(b, name(part)) : shown(st, name(part));
				if (part.place3d != null) state += "3"; // (stands in the card's 3D space: its rect is not where it shows)
				sb.append(role(part)).append('\t').append(part.left).append('\t').append(part.top).append('\t').append(part.width).append('\t').append(part.height)
					.append('\t').append(oneLine(name)).append('\t').append(oneLine(description(part))).append('\t').append(state).append('\t').append(value);
				if (part instanceof OField f) sb.append('\t').append(Math.max(1, f.textHeight)).append('\t').append(f.scroll);
				sb.append('\n');
			}
		}
		String[] said = Dialogues.spoken();
		if (said != null) sb.append("L\t").append(oneLine(said[0])).append('\t').append(oneLine(said[1])).append('\n');
		return sb.toString();
	}
}
