import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * P1 S9 check: the core's own XML parser and writer (HzPullParser, PlainXmlOut) against the JDK's StAX ones the desktop
 * uses (StaxXml), on real stacks.
 *
 * Reading: every stack's _stack.xml (an .hzb folder, an .hzb ZIP or an .xml) goes through both parsers, prepared as
 * XMLRead prepares it; the event lists (kind, name, attributes, text with adjacent text events joined) must be equal.
 * Cut copies (the file ended at a few places) must fail in both, after the same events.
 * Writing: each stack's events are written again through both writers, and random text with every character that needs
 * care; the output must be the same text.
 *
 *   java -cp build/classes:build/wasm-core/xmlcheck XmlCheck [--cuts N] list.txt|path ...
 */
public class XmlCheck {
	static int files, bothFail, differ, splitText, cutsChecked, cutsDiffer;

	public static void main(String[] args) throws Exception {
		int cuts = 6;
		List<String> paths = new ArrayList<>();
		for (int i = 0; i < args.length; i++) {
			if (args[i].equals("--cuts")) { cuts = Integer.parseInt(args[++i]); continue; }
			File f = new File(args[i]);
			if (f.isFile() && args[i].endsWith(".txt")) paths.addAll(Files.readAllLines(f.toPath()));
			else paths.add(args[i]);
		}
		Set<String> seen = new HashSet<>();
		Random random = new Random(1);
		for (String path : paths) {
			byte[] xml = stackXml(new File(path));
			if (xml == null) continue;
			String key = Arrays.hashCode(xml) + ":" + xml.length;
			if (!seen.add(key)) continue;
			files++;
			byte[] prepared = prepare(xml);
			List<String> stax = events(() -> StaxXml.in(new ByteArrayInputStream(prepared)));
			List<String> own = events(() -> HzPullParser.of(new ByteArrayInputStream(prepared)));
			if (!stax.equals(own)) { differ++; report(path, stax, own); continue; }
			if (stax.get(stax.size() - 1).equals("ERROR")) { bothFail++; continue; } // a sealed or broken file: both refuse it
			writeCheck(path, prepared);
			for (int c = 0; c < cuts && prepared.length > 10; c++) {
				int at = 1 + random.nextInt(prepared.length - 1);
				byte[] cut = Arrays.copyOf(prepared, at);
				List<String> a = events(() -> StaxXml.in(new ByteArrayInputStream(cut)));
				List<String> b = events(() -> HzPullParser.of(new ByteArrayInputStream(cut)));
				cutsChecked++;
				if (!a.equals(b)) {
					// a cut inside a UTF-8 sequence or a text event may legally end one event earlier or later; compare up to the error
					if (!sameUpToError(a, b)) { cutsDiffer++; if (cutsDiffer <= 5) report(path + " cut at " + at, a, b); }
				}
			}
		}
		fuzzWriters(random);
		System.out.println("stacks " + files + " (both parsers refuse " + bothFail + "), differ " + differ + ", StAX split text events " + splitText
			+ "; cut copies " + cutsChecked + ", differ " + cutsDiffer + "; writer differences " + writerDiffer);
		if (differ > 0 || cutsDiffer > 0 || writerDiffer > 0) System.exit(1);
	}

	/** Both failed, and the events before the failure agree except for the last one or two (where the text was cut). */
	static boolean sameUpToError(List<String> a, List<String> b) {
		String ea = a.isEmpty() ? "" : a.get(a.size() - 1), eb = b.isEmpty() ? "" : b.get(b.size() - 1);
		if (!ea.startsWith("ERROR") || !eb.startsWith("ERROR")) return false;
		int n = Math.min(a.size(), b.size()) - 1;
		int same = 0;
		while (same < n && a.get(same).equals(b.get(same))) same++;
		return same >= Math.max(a.size(), b.size()) - 3;
	}

	static byte[] stackXml(File f) throws IOException {
		if (f.isDirectory()) f = new File(f, "_stack.xml");
		if (!f.isFile()) return null;
		byte[] head = new byte[4];
		try (InputStream in = new FileInputStream(f)) { if (in.read(head) < 4) return null; }
		if (head[0] == 'P' && head[1] == 'K') {
			try (ZipFile z = new ZipFile(f)) {
				ZipEntry e = z.getEntry("_stack.xml");
				if (e == null) return null;
				try (InputStream in = z.getInputStream(e)) { return in.readAllBytes(); }
			} catch (ZipException e) { return null; }
		}
		if (!f.getName().endsWith(".xml")) return null;
		return Files.readAllBytes(f.toPath());
	}

	/** As XMLRead.readTocBody: raw control bytes to the private use area, the DOCTYPE skipped. Null for a sealed file. */
	static byte[] prepare(byte[] data) {
		data = XMLRead.encodeRawControlBytes(data);
		StringBuilder s = new StringBuilder();
		for (int i = 0; i < 256 && i < data.length; i++) {
			s.append((char) (data[i] & 0xFF));
			int off = s.indexOf("DOCTYPE");
			if (off >= 0 && s.substring(off).indexOf(">") >= 0) return Arrays.copyOfRange(data, i + 1, data.length);
		}
		return data;
	}

	interface Maker { XmlIn make() throws Exception; }

	static List<String> events(Maker maker) {
		List<String> out = new ArrayList<>();
		StringBuilder text = null;
		int textEvents = 0;
		try {
			XmlIn r = maker.make();
			while (r.hasNext()) {
				int e = r.next();
				if (e == XmlIn.CHARACTERS || e == XmlIn.CDATA || e == XmlIn.SPACE) {
					if (text == null) { text = new StringBuilder(); textEvents = 0; }
					text.append(r.getText());
					textEvents++;
					continue;
				}
				if (text != null) { out.add("T " + text); if (textEvents > 1) splitText++; text = null; }
				switch (e) {
					case XmlIn.START_ELEMENT: {
						StringBuilder b = new StringBuilder("S ").append(r.getLocalName());
						for (int i = 0; i < r.getAttributeCount(); i++) b.append(' ').append(r.getAttributeLocalName(i)).append("=\"").append(r.getAttributeValue(i)).append('"');
						out.add(b.toString());
						break;
					}
					case XmlIn.END_ELEMENT: out.add("E " + r.getLocalName()); break;
					case XmlIn.COMMENT: out.add("C " + r.getText()); break;
					case XmlIn.PROCESSING_INSTRUCTION: out.add("P"); break;
					case XmlIn.DTD: out.add("D"); break;
					case XmlIn.END_DOCUMENT: out.add("END"); break;
					default: out.add("? " + e);
				}
			}
		} catch (Exception e) {
			if (text != null) out.add("T " + text);
			out.add("ERROR");
		}
		return out;
	}

	static void report(String path, List<String> a, List<String> b) {
		int i = 0;
		while (i < a.size() && i < b.size() && a.get(i).equals(b.get(i))) i++;
		System.out.println("DIFF " + path + " at event " + i + " of " + a.size() + "/" + b.size());
		System.out.println("  stax: " + clip(i < a.size() ? a.get(i) : "(none)"));
		System.out.println("  own:  " + clip(i < b.size() ? b.get(i) : "(none)"));
	}
	static String clip(String s) {
		s = s.replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
		return s.length() > 200 ? s.substring(0, 200) + "…" : s;
	}

	static int writerDiffer;

	/** The stack's elements and text written again by both writers. */
	static void writeCheck(String path, byte[] prepared) throws Exception {
		StringWriter a = new StringWriter(), b = new StringWriter();
		XmlOut wa = StaxXml.out(a), wb = new PlainXmlOut(b);
		XmlIn r = HzPullParser.of(new ByteArrayInputStream(prepared));
		for (XmlOut w : new XmlOut[]{wa, wb}) { w.writeStartDocument("utf-8", "1.0"); w.writeCharacters("\n"); }
		while (r.hasNext()) {
			int e = r.next();
			for (XmlOut w : new XmlOut[]{wa, wb}) {
				if (e == XmlIn.START_ELEMENT) {
					if (r.getAttributeCount() == 0 && r.getLocalName().length() % 3 == 0) w.writeEmptyElement(r.getLocalName());
					else w.writeStartElement(r.getLocalName());
					for (int i = 0; i < r.getAttributeCount(); i++) w.writeAttribute(r.getAttributeLocalName(i), r.getAttributeValue(i));
				}
				else if (e == XmlIn.END_ELEMENT) { if (!(r.getLocalName().length() % 3 == 0)) w.writeEndElement(); }
				else if (e == XmlIn.CHARACTERS || e == XmlIn.CDATA) w.writeCharacters(r.getText());
			}
		}
		for (XmlOut w : new XmlOut[]{wa, wb}) { w.writeEndDocument(); w.flush(); }
		if (!a.toString().equals(b.toString())) { writerDiffer++; firstDiff(path, a.toString(), b.toString()); }
	}

	static void firstDiff(String what, String a, String b) {
		int i = 0;
		while (i < a.length() && i < b.length() && a.charAt(i) == b.charAt(i)) i++;
		System.out.println("WRITER DIFF " + what + " at " + i + ": stax " + clip(a.substring(Math.max(0, i - 40), Math.min(a.length(), i + 60)))
			+ " | own " + clip(b.substring(Math.max(0, i - 40), Math.min(b.length(), i + 60))));
	}

	/** Random documents: text and attribute values from characters that need care, empty elements, nesting. */
	static void fuzzWriters(Random random) throws Exception {
		String alphabet = "ab<>&\"'\t\n\r ]]>\u0000\u0001\u001F\u007F\u00A0é漢\uE001\uD83D\uDE00\uFFFE";
		for (int round = 0; round < 3000; round++) {
			StringWriter a = new StringWriter(), b = new StringWriter();
			XmlOut wa = StaxXml.out(a), wb = new PlainXmlOut(b);
			long seed = random.nextLong();
			for (XmlOut w : new XmlOut[]{wa, wb}) {
				Random g = new Random(seed);
				int depth = 0;
				if (g.nextBoolean()) w.writeStartDocument("utf-8", "1.0");
				w.writeStartElement("root"); depth++;
				for (int k = 0, n = g.nextInt(20); k < n; k++) {
					switch (g.nextInt(6)) {
						case 0: w.writeStartElement("e" + g.nextInt(5)); depth++; break;
						case 1: if (depth > 1) { w.writeEndElement(); depth--; } break;
						case 2: w.writeEmptyElement("m"); if (g.nextBoolean()) w.writeAttribute("k", text(g, alphabet)); break;
						case 3: w.writeCharacters(text(g, alphabet)); break;
						case 4: w.writeStartElement("a"); depth++; w.writeAttribute("x", text(g, alphabet)); w.writeAttribute("y", text(g, alphabet)); break;
						default: w.writeCharacters(""); break;
					}
				}
				if (g.nextBoolean()) w.writeEndDocument();
				w.flush();
			}
			if (!a.toString().equals(b.toString())) { writerDiffer++; if (writerDiffer <= 5) firstDiff("fuzz " + round, a.toString(), b.toString()); }
		}
	}
	static String text(Random g, String alphabet) {
		StringBuilder b = new StringBuilder();
		for (int i = 0, n = g.nextInt(12); i < n; i++) b.append(alphabet.charAt(g.nextInt(alphabet.length())));
		return b.toString();
	}
}
