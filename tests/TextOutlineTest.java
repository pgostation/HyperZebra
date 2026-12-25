import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

/**
 * The outline round a field's letters (textOutlineWidth, textOutlineColor; 2026-12-11, GODOT-INTEROP-SPEC-ja.md §17): the
 * words (read, set, their errors), drawn in the player (the outline's colour round the letters, the letters over it, the ink
 * wider by about the width on each side; none at 0), saved only when there is one (no needs), the text form's round trip,
 * read back.
 */
public class TextOutlineTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
	static boolean red(int rgb) { int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255; return r > 200 && g < 90 && b < 90; }
	static boolean blue(int rgb) { int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255; return b > 200 && r < 90 && g < 90; }
	/** {red pixels, blue pixels, ink left, top, right, bottom} in the rectangle */
	static int[] ink(BufferedImage im, int x0, int y0, int x1, int y1) {
		int reds = 0, blues = 0, l = Integer.MAX_VALUE, t = Integer.MAX_VALUE, r = -1, b = -1;
		for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
			int c = im.getRGB(x, y) & 0xFFFFFF;
			if (red(c)) reds++;
			if (blue(c)) blues++;
			if (c != 0xFFFFFF) { l = Math.min(l, x); t = Math.min(t, y); r = Math.max(r, x); b = Math.max(b, y); }
		}
		return new int[] {reds, blues, l, t, r, b};
	}

	/** An 8-point strike "HZ Outline Tiles" (NFNT 1000, FOND 300) in the stack: 'A' a 6 × 8 block with an advance of 8, the
	 *  missing glyph 1 pixel wide (as HyperZebraRegressionTest.testStackStrikeFont builds one) */
	static void storeTiles(OStack stack) throws Exception {
		java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
		java.io.DataOutputStream d = new java.io.DataOutputStream(bytes);
		// fontType, first and last char, widMax, kernMax, nDescent, fRectWidth, fRectHeight, owTLoc, ascent, descent, leading, rowWords
		d.writeShort(0x9000); d.writeShort('A'); d.writeShort('A'); d.writeShort(8); d.writeShort(0); d.writeShort(0);
		d.writeShort(6); d.writeShort(8); d.writeShort(16); d.writeShort(7); d.writeShort(1); d.writeShort(0); d.writeShort(1);
		for (int y = 0; y < 8; y++) d.writeShort(0xFE00); // (A: columns 0-5, the missing glyph column 6)
		for (int loc : new int[] {0, 6, 7}) d.writeShort(loc);
		for (int ow : new int[] {0x0008, 0x0002, 0xFFFF}) d.writeShort(ow);
		HCResource.storeResource(stack, bytes.toByteArray(), "NFNT", 1000, "");
		byte[] fond = new byte[60];
		fond[2] = 0x01; fond[3] = 0x2C; fond[55] = 8; fond[58] = 0x03; fond[59] = (byte) 0xE8;
		HCResource.storeResource(stack, fond, "FOND", 300, "HZ Outline Tiles");
		HzStrikeFont.forget();
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-text-outline");
		Path folder = dir.resolve("Outline.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		OCard cd = stack.curCard;
		for (OField f : new ArrayList<>(cd.fldList)) f.setVisible(false);
		for (OButton b : new ArrayList<>(cd.btnList)) b.setVisible(false);
		if (cd.bg != null) {
			for (OField f : new ArrayList<>(cd.bg.fldList)) f.setVisible(false);
			for (OButton b : new ArrayList<>(cd.bg.btnList)) b.setVisible(false);
		}
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField f = cd.fldList.get(cd.fldList.size() - 1);
		String ref = "card field id " + f.id;
		msg(sim, "set the rect of " + ref + " to 20,20,300,120");
		msg(sim, "set the style of " + ref + " to transparent");
		msg(sim, "set the textSize of " + ref + " to 36");
		msg(sim, "set the textHeight of " + ref + " to 48");
		msg(sim, "set the textAlign of " + ref + " to center");
		msg(sim, "set the lockText of " + ref + " to true");
		msg(sim, "set the textColor of " + ref + " to \"0,0,255\"");
		msg(sim, "put \"Hoi\" into " + ref);

		// ---- the words
		check(fn(sim, "the textOutlineWidth of " + ref).equals("0") && fn(sim, "the textOutlineColor of " + ref).equals("0,0,0"), "none by default, black");
		sim.turns(3);
		int[] plain = ink(sim.image, 20, 20, 300, 120);
		check(plain[1] > 50 && plain[0] == 0, "the letters drawn, no outline: " + plain[0] + " red, " + plain[1] + " blue");
		msg(sim, "set the textOutlineColor of " + ref + " to \"255,0,0\"");
		sim.turns(3);
		check(ink(sim.image, 20, 20, 300, 120)[0] == 0, "a colour without a width draws none");
		msg(sim, "set the textOutlineWidth of " + ref + " to 3");
		check(fn(sim, "the textOutlineWidth of " + ref).equals("3") && fn(sim, "the textOutlineColor of " + ref).equals("255,0,0"), "read back: "
			+ fn(sim, "the textOutlineWidth of " + ref) + " / " + fn(sim, "the textOutlineColor of " + ref));
		check(f.textOutlineWidth == 3f && f.textOutlineColor.getRGB() == 0xFFFF0000, "the field's own");
		check(error(sim, "set the textOutlineWidth of " + ref + " to 101").contains("100"), "over 100: an error");
		check(error(sim, "set the textOutlineWidth of " + ref + " to -1").contains("100"), "below 0: an error");
		check(error(sim, "set the textOutlineColor of " + ref + " to \"1,2\"").toLowerCase().contains("r,g,b"), "a colour that is no colour: an error");

		// ---- drawn: red round the blue letters, the ink wider by about the width
		sim.turns(3);
		int[] outlined = ink(sim.image, 20, 20, 300, 120);
		check(outlined[0] > 100, "the outline's colour round the letters: " + outlined[0]);
		check(outlined[1] > plain[1] / 2, "the letters over it: " + outlined[1] + " of " + plain[1]);
		check(outlined[2] <= plain[2] - 2 && outlined[4] >= plain[4] + 2 && outlined[3] <= plain[3] - 2 && outlined[5] >= plain[5] + 2,
			"the ink wider all round: " + java.util.Arrays.toString(plain) + " → " + java.util.Arrays.toString(outlined));
		check(outlined[2] >= plain[2] - 5 && outlined[4] <= plain[4] + 5, "by about the width: " + plain[2] + " → " + outlined[2]);
		msg(sim, "set the textOutlineWidth of " + ref + " to 0");
		sim.turns(3);
		check(ink(sim.image, 20, 20, 300, 120)[0] == 0, "0: none again");
		msg(sim, "set the textOutlineWidth of " + ref + " to 2.5");
		check(fn(sim, "the textOutlineWidth of " + ref).equals("2.5"), "a part of a pixel");

		// ---- a stack's own bitmap font (HzStrikeFont): the outline made once, so a see-through colour is equally see-through
		// all round (the text stamped at every point of the disc laid the colour over itself and darkened it)
		storeTiles(stack);
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField t = cd.fldList.get(cd.fldList.size() - 1);
		String tref = "card field id " + t.id;
		msg(sim, "set the rect of " + tref + " to 20,130,300,230");
		msg(sim, "set the style of " + tref + " to transparent");
		msg(sim, "set the lockText of " + tref + " to true");
		msg(sim, "set the textFont of " + tref + " to \"HZ Outline Tiles\"");
		msg(sim, "set the textSize of " + tref + " to 16");
		msg(sim, "set the textHeight of " + tref + " to 24");
		msg(sim, "set the textAlign of " + tref + " to center");
		msg(sim, "set the textColor of " + tref + " to \"0,0,255\"");
		msg(sim, "put \"AA\" into " + tref);
		check(HzStrikeFont.has("HZ Outline Tiles"), "the field's font comes from the stack's strike");
		sim.turns(3);
		int[] tiles = ink(sim.image, 20, 130, 300, 230);
		check(tiles[1] > 100 && tiles[0] == 0, "the strike's letters, no outline: " + tiles[1] + " blue, " + tiles[0] + " red");
		t.setTextOutline(3, new java.awt.Color(255, 0, 0, 128));
		sim.turns(3);
		int[] ringed = ink(sim.image, 20, 130, 300, 230);
		int ring = 0, lightest = 0, darkest = 255;
		for (int y = 130; y < 230; y++) for (int x = 20; x < 300; x++) {
			int c = sim.image.getRGB(x, y), r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
			if (r > 200 && g < 245 && Math.abs(g - b) <= 12) { ring++; lightest = Math.max(lightest, g); darkest = Math.min(darkest, g); }
		}
		check(ring > 100, "the outline round the strike's letters: " + ring);
		check(darkest >= 110 && lightest <= 145, "half red over the white card everywhere, not darker where it overlapped: green " + darkest + " to " + lightest);
		// (the letters reach the line's top: the field's edge cuts the outline off there)
		check(ringed[2] == tiles[2] - 3 && ringed[4] == tiles[4] + 3 && ringed[5] == tiles[5] + 3, "3 pixels round the letters: "
			+ java.util.Arrays.toString(tiles) + " → " + java.util.Arrays.toString(ringed));
		check(ringed[1] >= tiles[1] * 9 / 10, "the letters over it: " + ringed[1] + " of " + tiles[1]);
		t.setTextOutline(0, java.awt.Color.BLACK);
		t.setVisible(false);

		// ---- saved (only the field with one), no needs, the text form, read back
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(xml.contains("<textOutlineWidth>2.5</textOutlineWidth>") && xml.contains("<textOutlineColor>#FFFF0000</textOutlineColor>"), "saved with the field");
		check(xml.split("<textOutlineWidth>", -1).length == 2 && xml.split("<textOutlineColor>", -1).length == 2, "only where there is one");
		check(StackFormat.needsToWrite(stack).isEmpty() || !StackFormat.needsToWrite(stack).toString().toLowerCase().contains("outline"), "a plain addition: no needs");
		byte[] xmlBytes = xml.getBytes(StandardCharsets.UTF_8);
		java.util.LinkedHashMap<String, byte[]> textFiles = StackText.split(xmlBytes);
		check(StackText.canonical(StackText.assemble(textFiles::get)).equals(StackText.canonical(xmlBytes)), "the text form round trip");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "the textOutlineWidth of " + ref).equals("2.5") && fn(again, "the textOutlineColor of " + ref).equals("255,0,0"), "read back");
		again.turns(3);
		check(ink(again.image, 20, 20, 300, 120)[0] > 50, "and drawn");

		// ---- exported for Godot: the field node's outline (hz_field.gd draws it as Godot's font outline, twice as wide)
		Path godot = dir.resolve("godot");
		HzCliTest.Run r = HzCliTest.hz(dir, "godot", "export", folder.toString(), godot.toString());
		check(r.code == HzCli.OK, "exported: " + r.out + r.err);
		boolean found = false;
		try (java.util.stream.Stream<Path> files = Files.walk(godot)) {
			for (Path p : (Iterable<Path>) files.filter(x -> x.toString().endsWith(".tscn"))::iterator) {
				String scene = Files.readString(p);
				if (scene.contains("text_outline_width = 2.5") && scene.contains("text_outline_color = Color(1, 0, 0, 1)")) found = true;
			}
		}
		check(found, "the field's outline in its scene");
		System.out.println("TextOutlineTest: OK");
		System.exit(0);
	}
}
