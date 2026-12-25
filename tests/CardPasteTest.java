import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

/**
 * Paste Card into another stack (CardClipboard, CardPaste; the headless and browser players' in HeadlessMenus): the card brings
 * its background with the fields' texts, once for all its cards, also when the other stack has a background of the same number;
 * fonts and text styles by what they are, not by their numbers in the stack's tables; a copy of the stack keeps its own.
 */
public class CardPasteTest {
	static int failures;
	static void check(boolean ok, String name) { if (!ok) failures++; System.out.println((ok ? "ok: " : "FAIL: ") + name); }

	static OStack stack(Path dir, String name, int card, int bg, int fontId, String font) throws Exception {
		Files.createDirectories(dir.resolve(name));
		File xml = dir.resolve(name).resolve("_stack.xml").toFile();
		OStack st = NewStack.make(null, xml, 512, 342, card, bg, fontId, font);
		st.file = xml;
		return st;
	}
	static OBackground bg(OStack st, int id) { for (OBackground b : st.bgCacheList) if (b.id == id) return b; return null; }
	static OField field(OCardBase b, int id, String name, String font) {
		OField f = new OField(b, id);
		f.name = name; f.textFont = font; f.left = 10; f.top = 20 * id; f.width = 100; f.height = 20;
		b.fldList.add(f); b.partsList.add(f);
		return f;
	}
	static OBgFieldData text(OCard cd, int id, String text) {
		OBgFieldData d = new OBgFieldData(cd, id);
		d.text = text; cd.bgfldList.add(d);
		return d;
	}
	interface Clip { OCard copyPaste(OCard from, OCard after) throws Exception; }

	static void both(String which, Path dir, Clip clip) throws Exception {
		OStack a = stack(dir, which + "A", 1000, 2000, 3, "Geneva");
		OBackground address = bg(a, 2000);
		address.name = "Address";
		field(address, 1, "Name", "Times"); field(address, 2, "Phone", "Geneva");
		OCard one = a.GetCardbyId(1000);
		int bold = a.addCompleteTextStyle("Courier", 18, 1);
		OBgFieldData name = text(one, 1, "Taro");
		name.styleList = new ArrayList<>(); name.styleList.add(new styleClass(0, bold));
		text(one, 2, "090");
		// the other stack: a background with the same number that is not the same, and other fonts under A's numbers
		OStack b = stack(dir, which + "B", 5000, 2000, 3, "Monaco");
		b.addCompleteTextStyle("Monaco", 9, 2);
		OCard first = b.GetCardbyId(5000);

		OCard pasted = clip.copyPaste(one, first);
		OBackground here = bg(b, pasted.bgid);
		check(b.bgCacheList.size() == 2 && here != null && here.id != 2000 && "Address".equals(here.name) && here.fldList.size() == 2, which + ": the background comes with the card, beside the one with its number");
		check(pasted.bgfldList.size() == 2 && "Taro".equals(pasted.bgfldList.get(0).text), which + ": with the texts of its fields");
		check("Times".equals(here.fldList.get(0).textFont) && "Geneva".equals(here.fldList.get(1).textFont), which + ": the fields' fonts: " + here.fldList.get(0).textFont + ", " + here.fldList.get(1).textFont);
		OStack.styleClass run = null;
		for (OStack.styleClass s : b.styleList) if (s.id == pasted.bgfldList.get(0).styleList.get(0).styleId) run = s;
		String font = null;
		if (run != null) for (OStack.fontClass f : b.fontList) if (f.id == run.font) font = f.name;
		check(run != null && run.style == 1 && run.size == 18 && "Courier".equals(font), which + ": the styled text's font, size and style: " + font);
		check(first.bgid == 2000 && bg(b, 2000).fldList.isEmpty(), which + ": the other stack's own card and background are as before");

		// another card of that background: the background pasted before
		one.bgfldList.get(0).text = "Jiro";
		OCard second = clip.copyPaste(one, pasted);
		check(second.bgid == pasted.bgid && b.bgCacheList.size() == 2 && "Jiro".equals(second.bgfldList.get(0).text), which + ": a second card shares it");
		// in the stack itself nothing is added
		OCard same = clip.copyPaste(one, one);
		check(same.bgid == 2000 && a.bgCacheList.size() == 1 && same.bgfldList.get(0).styleList.get(0).styleId == bold, which + ": in the same stack the background stays");
		// a copy of the stack has that background already
		OStack c = stack(dir, which + "C", 1000, 2000, 3, "Geneva");
		bg(c, 2000).name = "Address";
		field(bg(c, 2000), 1, "Name", "Times"); field(bg(c, 2000), 2, "Phone", "Geneva");
		OCard inCopy = clip.copyPaste(one, c.GetCardbyId(1000));
		check(inCopy.bgid == 2000 && c.bgCacheList.size() == 1, which + ": a copy of the stack uses its own");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzcardpaste").toRealPath();
		System.setProperty("hz.state.dir", dir.resolve("state").toString());
		PlayerSim.open(copy(dir).toString());
		both("desktop", dir, (from, after) -> { CardClipboard.copy(from); return CardClipboard.paste(after); });
		both("headless", dir, (from, after) -> {
			java.lang.reflect.Method copy = HeadlessMenus.class.getDeclaredMethod("copyCard", OCard.class), paste = HeadlessMenus.class.getDeclaredMethod("pasteCard", OStack.class);
			copy.setAccessible(true); paste.setAccessible(true);
			copy.invoke(null, from);
			OStack st = after.stack;
			st.curCard = after;
			java.util.Set<OCard> before = new java.util.HashSet<>(st.cdCacheList);
			try { paste.invoke(null, st); } catch (java.lang.reflect.InvocationTargetException e) { System.out.println("   (then " + e.getCause() + ")"); }
			for (OCard cd : st.cdCacheList) if (!before.contains(cd)) return cd;
			throw new AssertionError("nothing pasted");
		});
		System.out.println(failures == 0 ? "CardPasteTest: all passed" : "CardPasteTest: " + failures + " failure(s)");
		if (failures > 0) throw new AssertionError(failures + " failure(s)");
		System.exit(0);
	}
	private static Path copy(Path dir) throws Exception {
		Path to = dir.resolve("Main.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), to);
		return to;
	}
}
