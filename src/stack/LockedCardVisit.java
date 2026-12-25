import java.util.ArrayList;
import java.util.Objects;

/**
 * A card of a HyperCard stack that can't be modified, as it was when it opened. HyperCard J-2.3 / 2.4 let a script change
 * such a card (put into a field, set the name or the hilite, New Button / Field; with the userModify false too) and put it
 * back when it is left - measured Dec 12 2026 in the 68K VM (lock probe). Kept: the card's and its background's names,
 * scripts and part lists, their buttons' and fields' HyperCard properties, and this card's own background text and hilites.
 * Taken by {@link OStack#beginLockedVisit}, put back by {@link #revert} once the card's views are gone.
 * (Plain fields, no reflection: the browser player has this too. AuthoringUndo's snapshot, made for editing, is the JVM's.)
 */
final class LockedCardVisit {
	final OCard card;
	private final Layer cardLayer, bgLayer;
	private final ArrayList<boolean[]> bgHilites = new ArrayList<>();
	private final ArrayList<OBgButtonData> bgButtons;
	private final ArrayList<OBgFieldData> bgFields;
	private final ArrayList<Object[]> bgTexts = new ArrayList<>();

	LockedCardVisit(OCard card) {
		this.card = card;
		cardLayer = new Layer(card);
		bgLayer = card.bg != null ? new Layer(card.bg) : null;
		bgButtons = card.bgbtnList != null ? new ArrayList<>(card.bgbtnList) : null;
		bgFields = card.bgfldList != null ? new ArrayList<>(card.bgfldList) : null;
		if (bgButtons != null) for (OBgButtonData b : bgButtons) bgHilites.add(new boolean[]{b.check_hilite});
		if (bgFields != null) for (OBgFieldData f : bgFields) bgTexts.add(new Object[]{f.text, styles(f.styleList)});
	}

	void revert() {
		cardLayer.revert();
		if (bgLayer != null && bgLayer.owner == card.bg) bgLayer.revert();
		if (bgButtons != null) {
			card.bgbtnList = new ArrayList<>(bgButtons);
			for (int i = 0; i < bgButtons.size(); i++) bgButtons.get(i).check_hilite = bgHilites.get(i)[0];
		}
		if (bgFields != null) {
			card.bgfldList = new ArrayList<>(bgFields);
			for (int i = 0; i < bgFields.size(); i++) {
				OBgFieldData f = bgFields.get(i);
				f.text = (String) bgTexts.get(i)[0];
				f.styleList = styles((ArrayList<?>) bgTexts.get(i)[1]);
			}
		}
	}

	/** {textPosition, styleId} pairs copied: a style run list is changed in place */
	@SuppressWarnings("unchecked")
	private static ArrayList<styleClass> styles(ArrayList<?> list) {
		if (list == null) return null;
		ArrayList<styleClass> r = new ArrayList<>();
		for (Object o : (ArrayList<Object>) list) {
			styleClass s = (styleClass) o;
			r.add(new styleClass(s.textPosition, s.styleId));
		}
		return r;
	}

	/** A card or background: its name, script and parts */
	private static final class Layer {
		final OCardBase owner;
		final String name, script;
		final boolean changed;
		final ArrayList<OObject> parts;
		final ArrayList<OButton> buttons;
		final ArrayList<OField> fields;
		final ArrayList<OObject> layered;
		final ArrayList<Part> states = new ArrayList<>();

		Layer(OCardBase owner) {
			this.owner = owner;
			name = owner.name;
			script = script(owner);
			changed = owner.changed;
			parts = owner.partsList != null ? new ArrayList<>(owner.partsList) : null;
			buttons = owner.btnList != null ? new ArrayList<>(owner.btnList) : null;
			fields = owner.fldList != null ? new ArrayList<>(owner.fldList) : null;
			layered = owner.layeredParts != null ? new ArrayList<>(owner.layeredParts) : null;
			boolean bg = "background".equals(owner.objectType);
			if (buttons != null) for (OButton b : buttons) states.add(new Part(b, bg));
			if (fields != null) for (OField f : fields) states.add(new Part(f, bg));
		}

		void revert() {
			owner.name = name;
			if (!Objects.equals(script(owner), script)) owner.setScript(script);
			boolean listsChanged = !Objects.equals(owner.partsList, parts) || !Objects.equals(owner.btnList, buttons)
				|| !Objects.equals(owner.fldList, fields);
			if (listsChanged) {
				if (parts != null) owner.partsList = new ArrayList<>(parts);
				if (buttons != null) owner.btnList = new ArrayList<>(buttons);
				if (fields != null) owner.fldList = new ArrayList<>(fields);
				owner.layeredParts = layered != null ? new ArrayList<>(layered) : null;
			}
			for (Part p : states) p.revert();
			owner.changed = changed;
		}
	}

	private static String script(OObject o) {
		return o.scriptList == null ? null : String.join("\n", o.scriptList);
	}

	/** A button's or field's HyperCard properties (a background part's text and hilite are each card's: the background data) */
	private static final class Part {
		final OObject part;
		final boolean ownText;
		final String name, text, script;
		final boolean visible, enabled;
		final int left, top, width, height;
		// buttons
		boolean hilite, autoHilite, multipleLines;
		Boolean checkHilite, sharedHilite, showName;
		int icon, style, textAlign, textHeight, textSize, textStyle, titleWidth, selectedLine, group, selectedStart, selectedEnd, scroll;
		String textFont;
		// fields
		Boolean autoTab, autoSelect, dontSearch, dontWrap, fixedLineHeight, sharedText, showLines;
		boolean wideMargins;
		ArrayList<styleClass> styleList;

		Part(OObject part, boolean bg) {
			this.part = part;
			name = part.name;
			script = script(part);
			visible = part.getVisible();
			enabled = part.enabled;
			left = part.left; top = part.top; width = part.width; height = part.height;
			if (part instanceof OButton b) {
				ownText = true;
				text = part.getText();
				hilite = b.hilite; autoHilite = b.autoHilite; checkHilite = b.check_hilite; sharedHilite = b.sharedHilite;
				showName = b.showName; icon = b.icon; style = b.style; textAlign = b.textAlign; textFont = b.textFont;
				textHeight = b.textHeight; textSize = b.textSize; textStyle = b.textStyle; titleWidth = b.titleWidth;
				selectedLine = b.selectedLine; group = b.group;
			} else {
				OField f = (OField) part;
				ownText = !bg || Boolean.TRUE.equals(f.sharedText);
				text = ownText ? part.getText() : null;
				styleList = ownText ? styles(f.styleList) : null;
				autoTab = f.autoTab; autoSelect = f.autoSelect; dontSearch = f.dontSearch; dontWrap = f.dontWrap;
				fixedLineHeight = f.fixedLineHeight; sharedText = f.sharedText; showLines = f.showLines; wideMargins = f.wideMargins;
				scroll = f.scroll; style = f.style; textAlign = f.textAlign; textFont = f.textFont; textHeight = f.textHeight;
				textSize = f.textSize; textStyle = f.textStyle; selectedLine = f.selectedLine; selectedStart = f.selectedStart;
				selectedEnd = f.selectedEnd; multipleLines = f.multipleLines; hilite = f.hilite;
			}
		}

		void revert() {
			part.name = name;
			if (!Objects.equals(script(part), script)) part.setScript(script == null ? "" : script);
			part.setVisibleInternal(visible);
			part.enabled = enabled;
			part.left = left; part.top = top; part.width = width; part.height = height;
			if (ownText && !Objects.equals(part.getText(), text)) part.setTextInternal(text);
			if (part instanceof OButton b) {
				b.hilite = hilite; b.autoHilite = autoHilite; b.check_hilite = checkHilite; b.sharedHilite = sharedHilite;
				b.showName = showName; b.icon = icon; b.style = style; b.textAlign = textAlign; b.textFont = textFont;
				b.textHeight = textHeight; b.textSize = textSize; b.textStyle = textStyle; b.titleWidth = titleWidth;
				b.selectedLine = selectedLine; b.group = group;
			} else {
				OField f = (OField) part;
				if (ownText) f.styleList = styles(styleList);
				f.autoTab = autoTab; f.autoSelect = autoSelect; f.dontSearch = dontSearch; f.dontWrap = dontWrap;
				f.fixedLineHeight = fixedLineHeight; f.sharedText = sharedText; f.showLines = showLines; f.wideMargins = wideMargins;
				f.scroll = scroll; f.style = style; f.textAlign = textAlign; f.textFont = textFont; f.textHeight = textHeight;
				f.textSize = textSize; f.textStyle = textStyle; f.selectedLine = selectedLine; f.selectedStart = selectedStart;
				f.selectedEnd = selectedEnd; f.multipleLines = multipleLines; f.hilite = hilite;
			}
		}
	}
}
