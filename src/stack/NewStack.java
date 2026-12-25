import java.io.File;
import java.util.ArrayList;

/**
 * A new stack in memory, as File ▸ New Stack makes it: one background, one card on it, the card size, the version marks and
 * user level 5, the stack's font table with the one text font. Written by the caller (XMLwrite) into the folder of
 * {@code xmlFile}; the desktop's New Stack (GMenu.createNewStack) adds its patterns and a template background, the web player's
 * (PlayerSaving.newStack) the background, hz mcp's
 * new_stack and the command line's blank stack (CliSession) use it as it is (no pattern files: HyperCard's own patterns).
 */
final class NewStack {
	private NewStack() {}

	/**
	 * The stack, its card {@code cardId} on background {@code bgId}. {@code pc} is the desktop's card window, or null
	 * (OStack(Object)). The font table gets {@code fontName} as font {@code fontId} (Chicago 0, or Osaka 16384 in Japanese).
	 */
	static OStack make(Object pc, File xmlFile, int width, int height, int cardId, int bgId, int fontId, String fontName) {
		OStack st = new OStack(pc);
		st.file = xmlFile;
		st.rsrc = new Rsrc(st);
		st.scriptList = new ArrayList<String>();
		st.width = width;
		st.height = height;

		OBackground bg = new OBackground(st);
		bg.id = bgId;
		bg.bitmapName = "";
		OCard cd = new OCard(st);
		cd.id = cardId;
		cd.bgid = bg.id;
		cd.bg = bg;
		cd.parent = bg;
		cd.bitmapName = "";

		st.AddNewCard(cd.id);
		st.AddNewBg(bg);
		st.firstCard = cd.id;
		st.firstBg = bg.id;

		st.createdByVersion = HZ.longVersion;
		st.lastCompactedVersion = HZ.longVersion;
		st.firstEditedVersion = HZ.longVersion;
		st.userLevel = 5;
		if (fontName != null) st.fontList.add(st.new fontClass(fontId, fontName));
		return st;
	}

	/** create stack … with background: the name, script, panels, buttons and fields of a background put into the new stack's
	 *  (its picture is the caller's: the desktop's is an image, the web player's a file of the stack) */
	static void copyBackground(OBackground template, OBackground bg) {
		bg.name = template.name;
		if (template.scriptList != null) bg.scriptList = new ArrayList<String>(template.scriptList);
		bg.osaScript = template.osaScript;
		for (OPanel panel : template.panelList) bg.panelList.add(panel.copyFor(bg));
		for (OObject part : template.partsList) {
			try {
				OObject copy;
				if (part instanceof OField) {
					OField dst = ((OField) part).copyForBackground(bg);
					if (dst == null) continue;
					dst.panelId = part.panelId;
					bg.fldList.add(dst);
					copy = dst;
				} else if (part instanceof OButton) {
					OButton src = (OButton) part;
					OButton dst = new OButton(bg, src.id);
					dst.name = src.name; dst.panelId = src.panelId; dst.style = src.style;
					dst.setRect(src.left, src.top, src.left + src.width, src.top + src.height);
					if (src.scriptList != null) dst.scriptList = new ArrayList<String>(src.scriptList);
					dst.osaScript = src.osaScript;
					dst.setText(src.getText());
					bg.btnList.add(dst);
					copy = dst;
				} else continue;
				bg.partsList.add(copy);
			} catch (Exception e) {
				e.printStackTrace();
			}
		}
	}

	/** A card id for a new stack (1000…9999) and a background id above it, as New Stack has always chosen them */
	static int[] randomIds() {
		int card = (int) (Math.random() * 9000 + 1000);
		return new int[] {card, (int) (Math.random() * 1000 + card + 1)};
	}
}
