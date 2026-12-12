import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;

/**
 * The glyphs classic system fonts keep at control codes, which the host fonts standing in for them do not have (a
 * control character draws nothing there). Read from the fonts' strikes: Chicago (and Charcoal, its OS 8 successor) and
 * Osaka have $11 the Command key, $12 a check mark, $13 a diamond and $14 the Apple logo; Geneva, Monaco, Helvetica,
 * New York and the Heisei/細明朝 faces have none. Stacks use them in button names (HomeStack Suite's Apple-menu button,
 * Express Yourself's ◆ buttons) and field text (HyperCard Help's "⌘Q", HyperTalk Reference's "✓"). The text keeps
 * its bytes; only what is drawn and measured changes, one character for one, so offsets and selections stay.
 * Not mapped: Chicago's $10 (a hollow Apple) and Osaka's $1D-$1F (small marks with no clear Unicode counterpart).
 */
final class ClassicGlyphs {
	private ClassicGlyphs(){}

	static final char APPLE = '';
	/** $11..$14 as Unicode: ⌘ ✓ ◆ and the Apple logo (U+F8FF, only in Apple's fonts; see {@link #drawString}) */
	private static final char[] CONTROL = {'⌘', '✓', '◆', APPLE};

	/** Whether the classic font of that name draws $11..$14. */
	static boolean hasControlGlyphs(String font){
		if(font==null) return false;
		String f = font.toLowerCase();
		return f.equals("chicago") || f.equals("charcoal") || f.startsWith("osaka");
	}

	/** One character as the classic font draws it. */
	static char map(String font, char c){
		return c>=0x11 && c<=0x14 && hasControlGlyphs(font) ? CONTROL[c-0x11] : c;
	}

	/** A text as the classic font draws it (the same string when nothing changes). */
	static String map(String font, String text){
		if(text==null || !hasControlGlyphs(font)) return text;
		char[] cs = null;
		for(int i=0; i<text.length(); i++){
			char c = text.charAt(i);
			if(c>=0x11 && c<=0x14){
				if(cs==null) cs = text.toCharArray();
				cs[i] = CONTROL[c-0x11];
			}
		}
		return cs==null ? text : new String(cs);
	}

	/** Draws one piece of text at a pen position. */
	interface Drawer { void draw(Graphics g, String text, int x, int y); }

	/** Whether {@link #drawString} has to draw an Apple logo itself in the graphics' font. */
	static boolean needsAppleShape(Graphics g, String text){
		return text.indexOf(APPLE)>=0 && !g.getFont().canDisplay(APPLE);
	}

	/**
	 * Draws text with {@code drawer}; where the font has no Apple logo (Windows, Linux) each U+F8FF is drawn as a shape
	 * filling the advance the font gives it (its missing glyph's), so the text is laid out as measured.
	 */
	static void drawString(Graphics g, String text, int x, int y, Drawer drawer){
		if(!needsAppleShape(g, text)){ drawer.draw(g, text, x, y); return; }
		FontMetrics fm = g.getFontMetrics();
		int start = 0;
		for(int i=0; i<=text.length(); i++){
			if(i<text.length() && text.charAt(i)!=APPLE) continue;
			if(i>start){ String piece = text.substring(start, i); drawer.draw(g, piece, x, y); x += fm.stringWidth(piece); }
			if(i<text.length()){
				int w = fm.charWidth(APPLE);
				fillApple(g, x, y, w, fm.getAscent());
				x += w;
			}
			start = i+1;
		}
	}

	/**
	 * The letters' shape of a text drawn with g.drawString at (x, y), for a field's outline (textOutlineWidth): drawString
	 * takes a character the font lacks from a fallback font with that font's advance (♥ ★ × in Helvetica: 28 at 28 points),
	 * where a TextLayout of the font gives its own (20), so an outline from the TextLayout drifted off the letters. When the
	 * two widths differ, each character is placed where drawString puts it, in the installed font that gives it the same
	 * advance (else the font's shape, centred in drawString's advance).
	 * <p>
	 * The letters' outlines are taken at the origin and moved to (x, y) in doubles: the same text at another place is the very
	 * same shape moved by whole pixels (the outline text's kept pictures, OField's OutlinePictures, are used again there). Moved
	 * in floats, a font whose points are not on a binary grid (Hiragino's 1000 units an em) came out a rounding apart from place
	 * to place, and a picture used again at another place differed from drawing there by a step in a pixel.
	 */
	static Shape textOutline(Graphics2D g, String text, int x, int y){
		java.awt.Font font = g.getFont();
		java.awt.font.FontRenderContext frc = g.getFontRenderContext();
		java.awt.font.TextLayout whole = new java.awt.font.TextLayout(text, font, frc);
		FontMetrics fm = g.getFontMetrics();
		if(Math.abs(whole.getAdvance() - fm.stringWidth(text)) < 0.5) return new Path2D.Double(whole.getOutline(null), AffineTransform.getTranslateInstance(x, y));
		Path2D.Double out = new Path2D.Double();
		for(int i=0; i<text.length(); ){
			int cp = text.codePointAt(i), next = i + Character.charCount(cp);
			String ch = text.substring(i, next);
			if(!Character.isWhitespace(cp)){
				int px = x + fm.stringWidth(text.substring(0, i));
				int advance = fm.stringWidth(ch);
				java.awt.Font f = fontLike(font, cp, advance, frc);
				java.awt.font.TextLayout one = new java.awt.font.TextLayout(ch, f, frc);
				float shift = Math.abs(one.getAdvance() - advance) < 0.5 ? 0 : (advance - one.getAdvance()) / 2;
				out.append(one.getOutline(null).getPathIterator(AffineTransform.getTranslateInstance(px + (double)shift, y)), false);
			}
			i = next;
		}
		return out;
	}
	/** The font drawString takes a character from: the font itself when its TextLayout gives the advance drawString gave,
	 *  else the first installed fallback that does (by font, size, style and character, remembered) */
	private static java.awt.Font fontLike(java.awt.Font font, int cp, int advance, java.awt.font.FontRenderContext frc){
		if(fits(font, cp, advance, frc)) return font;
		String key = font.getFontName() + "/" + font.getStyle() + "/" + font.getSize2D() + "/" + cp + "/" + advance;
		java.awt.Font known = FALLBACK.get(key);
		if(known != null) return known;
		java.awt.Font found = font;
		java.util.Set<String> installed = installedFamilies();
		for(String name : FALLBACK_NAMES){
			if(!installed.contains(name)) continue;
			java.awt.Font f = new java.awt.Font(name, font.getStyle(), 1).deriveFont(font.getSize2D());
			if(f.canDisplay(cp) && fits(f, cp, advance, frc)){ found = f; break; }
		}
		if(FALLBACK.size() > 512) FALLBACK.clear();
		FALLBACK.put(key, found);
		return found;
	}
	private static boolean fits(java.awt.Font f, int cp, int advance, java.awt.font.FontRenderContext frc){
		return Math.abs(new java.awt.font.TextLayout(new String(Character.toChars(cp)), f, frc).getAdvance() - advance) < 0.5;
	}
	private static final java.util.Map<String, java.awt.Font> FALLBACK = new java.util.concurrent.ConcurrentHashMap<>();
	/** Where the systems take symbols and kana from (macOS, Windows, Linux) */
	private static final String[] FALLBACK_NAMES = {"Hiragino Sans", "Hiragino Kaku Gothic ProN", "Apple Symbols", "Lucida Grande",
		"Menlo", "PingFang SC", "Apple SD Gothic Neo", "Arial Unicode MS", "Segoe UI Symbol", "Segoe UI", "Meiryo", "Yu Gothic",
		"MS Gothic", "Malgun Gothic", "Microsoft YaHei", "DejaVu Sans", "Noto Sans CJK JP", "Noto Sans Symbols", "Noto Sans"};
	private static volatile java.util.Set<String> installed;
	private static java.util.Set<String> installedFamilies(){
		java.util.Set<String> s = installed;
		if(s == null){
			s = new java.util.HashSet<>(java.util.Arrays.asList(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(java.util.Locale.ROOT)));
			installed = s;
		}
		return s;
	}

	/** An Apple logo standing on the baseline at x, fitted to a w-wide advance and the font's ascent. */
	private static void fillApple(Graphics g, int x, int y, int w, int ascent){
		double h = Math.max(1, Math.min(ascent*0.9, w*14.0/12/0.85));
		double s = h/14, aw = 12*s;
		Graphics2D g2 = (Graphics2D)g.create();
		try{
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.fill(appleShape(x+(w-aw)/2, y-h, s));
		}finally{ g2.dispose(); }
	}

	/** The Apple logo (body with a bite, stem leaf) in a 12x14 box at (x,y), scaled by s. */
	static Shape appleShape(double x, double y, double s){
		Area body = new Area(new Ellipse2D.Double(0.5, 3.6, 6.4, 9.9));
		body.add(new Area(new Ellipse2D.Double(5.1, 3.6, 6.4, 9.9)));
		body.subtract(new Area(new Ellipse2D.Double(9.4, 5.6, 4.4, 4.4))); //the bite
		Path2D leaf = new Path2D.Double();
		leaf.moveTo(6.0, 3.4); leaf.curveTo(6.0, 1.6, 7.2, 0.4, 9.0, 0.2); leaf.curveTo(9.0, 2.0, 7.8, 3.2, 6.0, 3.4); leaf.closePath();
		body.add(new Area(leaf));
		AffineTransform t = new AffineTransform(); t.translate(x, y); t.scale(s, s);
		return t.createTransformedShape(body);
	}
}
