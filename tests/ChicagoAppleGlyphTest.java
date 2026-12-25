import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/**
 * The glyphs Chicago, Charcoal and Osaka keep at $11..$14 (⌘ ✓ ◆ Apple): button names (HomeStack Suite's Apple-menu
 * button, named just $14) and field text show them; other fonts and other control codes are left alone.
 */
public class ChicagoAppleGlyphTest {
	public static void main(String[] args) {
		OButton b = new OButton(null, 2);
		b.textFont = "Chicago";
		check("", StackTranslation.buttonName(b, "\u0014"), "Chicago $14");
		b.textFont = "Osaka";
		check("⌘Q ✓ ◆", StackTranslation.buttonName(b, "\u0011Q \u0012 \u0013"), "Osaka $11-$13");
		b.textFont = "Geneva";
		check("\u0014", StackTranslation.buttonName(b, "\u0014"), "Geneva $14");
		b.textFont = "Chicago";
		check("OK", StackTranslation.buttonName(b, "OK"), "plain name");
		check("\u0010\u0015\u001d", ClassicGlyphs.map("Chicago", "\u0010\u0015\u001d"), "unmapped control codes");
		check("⌘", String.valueOf(ClassicGlyphs.map("Osaka−等幅", '\u0011')), "Osaka monospace $11");

		//the Apple logo is drawn as a shape where the font has none, keeping the measured advance
		BufferedImage img = new BufferedImage(60, 30, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setFont(new java.awt.Font("Dialog", java.awt.Font.PLAIN, 24));
		StringBuilder drawn = new StringBuilder();
		ClassicGlyphs.drawString(g, "ab", 0, 24, (gg, s, x, y) -> drawn.append(s).append('@').append(x).append(' '));
		if(ClassicGlyphs.needsAppleShape(g, "")){
			int aw = g.getFontMetrics().stringWidth("a"), lw = g.getFontMetrics().charWidth('');
			check("a@0 b@"+(aw+lw)+" ", drawn.toString(), "pieces around the Apple shape");
		}else{
			check("ab@0 ", drawn.toString(), "text drawn at once");
		}
		g.dispose();
		System.out.println("Chicago Apple glyph test passed.");
	}

	private static void check(String expected, String actual, String what){
		if(!expected.equals(actual)) throw new AssertionError(what+": "+escape(actual)+" (expected "+escape(expected)+")");
	}

	private static String escape(String s){
		StringBuilder sb = new StringBuilder();
		for(char c : s.toCharArray()) sb.append(c<0x20||c>0x7e ? String.format("\\u%04X", (int)c) : String.valueOf(c));
		return sb.toString();
	}
}
