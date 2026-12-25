import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Buttons, fields and shapes made by scripts and by hz mcp (Dec 15 2026).
 * Layers: each new one goes over those there were, whatever the kinds, also on a card or background never drawn and when several
 * are made in one run (a shape came out under the buttons made before it, or over those made after it), and stays so in the file.
 * Fonts: a textFont the stack's font table does not have is kept by a save, in a copy of the part and in a HyperCard export (it
 * was written as font 0); parts without a font of their own add nothing to the table.
 */
public class NewPartFontLayerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String names(OCardBase owner) {
		StringBuilder b = new StringBuilder();
		for (OObject o : owner.stacking()) b.append(b.length() == 0 ? "" : ",").append(o.name);
		return b.toString();
	}

	static OStack read(File hzb) throws Exception {
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(hzb)) {
			return read(z.getInputStream(z.getEntry("_stack.xml")).readAllBytes());
		}
	}

	/** The stack of a _stack.xml: its fonts, backgrounds and cards */
	static OStack read(byte[] xml) throws Exception {
		OStack st = new OStack(null);
		XmlIn r = XmlText.decodingReader(Platform.get().xmlIn(new java.io.ByteArrayInputStream(xml)));
		while (r.hasNext()) {
			if (r.next() != XmlIn.START_ELEMENT) continue;
			String e = r.getLocalName();
			if (e.equals("font")) st.readFontXML(r);
			else if (e.equals("background")) { OBackground bg = new OBackground(st); bg.readXML(r); st.bgCacheList.add(bg); }
			else if (e.equals("card")) { OCard cd = new OCard(st); cd.readXML(r); st.cdCacheList.add(cd); st.cardIdList.add(cd.id); }
		}
		return st;
	}

	static void mcp() throws Exception {
		Path work = Files.createTempDirectory("hz-new-part");
		Files.createDirectories(work.resolve("home"));
		File file = work.resolve("Parts.hzb").toFile();
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			HzMcpTest.Result r = c.call("new_stack", "path", file.getPath(), "width", 400, "height", 300);
			check(!r.error, "made: " + r.text());
			r = c.call("get_stack");
			String bg = "bg:" + LspJson.num(HzMcpTest.m(LspJson.list(r.json(), "backgrounds").get(0)), "id", 0);
			String[][] parts = {{"shape", "BS1"}, {"button", "BB"}, {"shape", "BS2"}, {"field", "BF"}};
			for (String[] p : parts) { r = c.call("new_part", "kind", p[0], "name", p[1], "on", bg, "rect", List.of(20, 20, 120, 60)); check(!r.error, p[1] + ": " + r.text()); }
			parts = new String[][] {{"shape", "CS1"}, {"button", "CB"}, {"field", "CF"}, {"shape", "CS2"}};
			for (String[] p : parts) { r = c.call("new_part", "kind", p[0], "name", p[1], "rect", List.of(20, 20, 120, 60)); check(!r.error, p[1] + ": " + r.text()); }
			// one run, the screen locked: nothing is drawn between them
			r = c.call("run_script", "script", "lock screen\ncreate button \"RB1\"\ncreate shape \"RS1\"\ncreate field \"RF\"\ncreate shape \"RS2\"\ncreate button \"RB2\"\n"
				+ "set the textFont of card button \"CB\" to \"Monospaced\"\nset the textFont of card field \"CF\" to \"Serif\"");
			check(!r.error, "the run: " + r.text());
			r = c.call("save_stack", "mode", "all");
			check(!r.error, "saved: " + r.text());
			r = c.call("open_stack", "path", file.getPath());
			check(!r.error, "opened again: " + r.text());
			r = c.call("evaluate", "expression", "the textFont of card button \"CB\" & \"/\" & the textFont of card field \"CF\"");
			check("Monospaced/Serif".equals(LspJson.str(r.json(), "value")), "the fonts a script set are kept by the save: " + r.text());
		}
		OStack saved = read(file);
		check(names(saved.bgCacheList.get(0)).equals("BS1,BB,BS2,BF"), "the background's parts in the order made: " + names(saved.bgCacheList.get(0)));
		check(names(saved.cdCacheList.get(0)).equals("CS1,CB,CF,CS2,RB1,RS1,RF,RS2,RB2"), "the card's parts in the order made: " + names(saved.cdCacheList.get(0)));
		List<String> fonts = new ArrayList<>();
		for (OStack.fontClass f : saved.fontList) fonts.add(f.name);
		check(fonts.stream().filter(f -> f.equals("Monospaced")).count() == 1 && fonts.stream().filter(f -> f.equals("Serif")).count() == 1 && !fonts.contains(""), "each font once in the table: " + fonts);
	}

	static void model() throws Exception {
		OStack st = new OStack(null);
		st.width = 400; st.height = 300; st.name = "Fonts"; st.scriptList = new ArrayList<>();
		OCard cd = AuthoringUndoTest.setup(st);
		cd.bgid = cd.bg.id;
		st.cdCacheList.add(cd); st.cardIdList.add(cd.id); st.firstCard = cd.id; st.firstBg = cd.bgid;
		st.fontList.add(st.new fontClass(3, "Geneva"));
		OButton b = new OButton(cd, 1); b.name = "B"; b.textFont = "Monospaced";
		OButton plain = new OButton(cd, 2); plain.name = "P";
		OField f = new OField(cd.bg, 1); f.name = "F"; f.textFont = "Geneva";
		OButton gone = new OButton(cd, 3); gone.name = "G"; gone.textFont = "Dialog"; gone.spawned = true;
		AuthoringUndoTest.add(cd, b); AuthoringUndoTest.add(cd, plain); AuthoringUndoTest.add(cd, gone); AuthoringUndoTest.add(cd.bg, f);

		// a HyperCard export before any save
		byte[] hc = HCExport.exportDataFork(st, StackTextEncoding.ROMAN);
		check(new String(hc, StandardCharsets.ISO_8859_1).contains("Monospaced\0"), "the export's font table has the button's font");
		check(st.fontList.size() == 2, "Geneva and Monospaced, nothing for a part without a font or a spawned one: " + st.fontList.size());
		check(st.fontList.get(0).id == 3 && st.partFontId("Geneva") == 3 && st.partFontId("") == 0 && st.partFontId(null) == 0, "the ids there were stay");

		OStack back = read(StackXml.write(st, null));
		OCard cd2 = back.cdCacheList.get(0);
		check(cd2.btnList.get(0).textFont.equals("Monospaced") && cd2.btnList.get(1).textFont.isEmpty() && back.bgCacheList.get(0).fldList.get(0).textFont.equals("Geneva"),
			"read back: " + cd2.btnList.get(0).textFont + "/" + cd2.btnList.get(1).textFont);

		st.fontList.add(st.new fontClass(40, "")); // (a styled run of a field without a font)
		check(st.partFontId("") == 40 && read(StackXml.write(st, null)).cdCacheList.get(0).btnList.get(1).textFont.isEmpty(), "no font is the table's nameless entry when there is one");

		// the layers: parts added at the end, one deleted, a shape read without a layer (an old file's)
		OShape s = OShape.create(cd, 10, "rectangle"); s.name = "S"; cd.addShapeOnTop(s);
		OButton late = new OButton(cd, 4); late.name = "L"; AuthoringUndoTest.add(cd, late);
		OShape t = OShape.create(cd, 11, "rectangle"); t.name = "T"; cd.addShapeOnTop(t);
		check(names(cd).equals("B,P,G,S,L,T"), "each over those before it: " + names(cd));
		cd.partsList.remove(plain); cd.btnList.remove(plain);
		OShape u = OShape.create(cd, 12, "rectangle"); u.name = "U"; cd.addShapeOnTop(u);
		check(names(cd).equals("B,G,S,L,T,U"), "a part gone meanwhile: " + names(cd));
		String xml = new String(StackXml.write(st, null), StandardCharsets.UTF_8).replaceAll(" layer=\"\\d+\"", "");
		OCard old = read(xml.getBytes(StandardCharsets.UTF_8)).cdCacheList.get(0);
		OButton over = new OButton(old, 20); over.name = "N"; AuthoringUndoTest.add(old, over);
		check(names(old).equals("B,L,S,T,U,N"), "a button made on a card of an old file goes over its shapes: " + names(old));
	}

	public static void main(String[] a) throws Exception {
		System.setProperty("java.awt.headless", "true");
		model();
		mcp();
		System.out.println("NewPartFontLayerTest passed");
	}
}
