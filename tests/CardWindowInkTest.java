import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * HyperCard's 1-bit copy of the card that card-colouring externals get (ColorizeHC, HyperTint: CardWindow68k.redrawCard): the
 * card's text keeps its ink. HyperZebra draws text anti-aliased with host fonts, and a thin stroke is lighter than half grey;
 * cut at half grey, the coloured copy of "Hello world" read "He o wor d" (XCMDs_myssd colorizeHC_sample, Oct 21 2026). Light
 * areas, colours and 1-bit pictures stay as they were. Headless.
 */
public class CardWindowInkTest {
	static int failures = 0;
	static void check(boolean ok, String name){ if(!ok){ failures++; System.out.println("FAIL: "+name); } }

	public static void main(String[] args){
		thinStemsKeepTheirInk();
		strokesRunTogether();
		lightAreasAndColoursStayWhite();
		oneBitPicturesAsTheyAre();
		selectionInFieldsIsBlack();
		if(failures==0) System.out.println("CardWindowInkTest passed");
		else System.out.println(failures+" card ink test(s) failed.");
		System.exit(failures==0 ? 0 : 1);
	}

	/** An anti-aliased "l" and the horizontal stroke of "-" at small sizes, drawn as HyperZebra draws text and as the glyph's
	 *  outline at fractional positions: the 1-bit copy has the stem from top to bottom (at most two pixels wide between its
	 *  ends) and the bar across. */
	static void thinStemsKeepTheirInk(){
		String[] fonts = {Font.SANS_SERIF, Font.SERIF, "Hiragino Sans", "Osaka", "Geneva"};
		int lostBefore = 0;
		for(boolean outline : new boolean[]{false, true}) for(String name : fonts) for(int size : new int[]{9, 10, 12}) for(float off : new float[]{0f, 0.25f, 0.5f, 0.75f}){
			Font font = new Font(name, Font.PLAIN, size);
			if(!font.getFamily().equals(name) && !name.equals(Font.SANS_SERIF) && !name.equals(Font.SERIF)) continue; // not on this system
			String what = name+" "+size+" @"+off+(outline ? " outline" : "");
			int w = 24, h = 24;
			int[] rgb = outline ? outline("l", font, 6+off, 18, w, h) : text("l", font, 6+off, 18, w, h);
			boolean[] black = CardWindow68k.hcInk(rgb, w, h);
			int top = -1, bottom = -1;
			for(int y=0; y<h; y++) for(int x=0; x<w; x++) if(lum(rgb[y*w+x])<200){ if(top<0) top = y; bottom = y; }
			check(top>=0, what+": the stem is drawn");
			if(top<0) continue;
			int rows = 0, wide = 0, before = 0;
			for(int y=top; y<=bottom; y++){
				int n = 0;boolean old = false;
				for(int x=0; x<w; x++){ if(black[y*w+x]) n++; if(lum(rgb[y*w+x])<128) old = true; }
				if(n>0) rows++;
				if(n>2 && y>top+1 && y<bottom-1) wide++; // a serif's foot is wider
				if(old) before++;
			}
			if(before<bottom-top+1) lostBefore++;
			check(rows==bottom-top+1, what+": the stem is black in every row: "+rows+" of "+(bottom-top+1));
			check(wide==0, what+": the stem is no wider than two pixels between its ends: "+wide+" wide rows");

			rgb = outline ? outline("-", font, 6+off, 18, w, h) : text("-", font, 6+off, 18, w, h);
			black = CardWindow68k.hcInk(rgb, w, h);
			int left = -1, right = -1;
			for(int y=0; y<h; y++) for(int x=0; x<w; x++) if(lum(rgb[y*w+x])<200){ if(left<0 || x<left) left = x; right = Math.max(right, x); }
			if(left<0) continue;
			int cols = 0;
			for(int x=left; x<=right; x++){ boolean any = false; for(int y=0; y<h; y++) if(black[y*w+x]) any = true; if(any) cols++; }
			check(cols==right-left+1, what+": the hyphen is black in every column: "+cols+" of "+(right-left+1));
		}
		System.out.println("  stems that lost ink cut at half grey: "+lostBefore);
	}

	/** Strokes as anti-aliasing leaves them, measured from Hiragino: two "l"s a pixel apart ran together into 166,143,166,143,
	 *  a stem across a pixel boundary is two equal greys, Mincho's horizontal strokes are 161..174 across one row. */
	static void strokesRunTogether(){
		boolean[] b = line(255, 166, 143, 166, 143, 255);
		check(!b[1] && b[2] && !b[3] && b[4], "two stems run together stay two: "+java.util.Arrays.toString(b));
		b = line(255, 150, 150, 255);
		check(b[1] && !b[2], "a stem of two equal greys is one black pixel: "+java.util.Arrays.toString(b));
		int[] column = {255, 255, 170, 255, 255};
		int[] rgb = new int[5*3];
		for(int y=0; y<5; y++) for(int x=0; x<3; x++) rgb[y*3+x] = grey(column[y]);
		boolean[] k = CardWindow68k.hcInk(rgb, 3, 5);
		check(k[2*3] && k[2*3+1] && k[2*3+2], "a light horizontal stroke is black across");
		check(!k[3+1] && !k[3*3+1], "and only its row");
		b = line(255, 240, 255);
		check(!b[1], "a glyph's faint fringe stays white");
		b = line(255, 100, 255);
		check(b[1], "a dark pixel is black");
	}

	/** A flat light grey area and its edges, a grey ramp, light colours and a coloured picture's texture: nothing goes black;
	 *  a dark colour does. */
	static void lightAreasAndColoursStayWhite(){
		int w = 40, h = 40;
		int[] rgb = new int[w*h];
		java.util.Arrays.fill(rgb, 0xffffff);
		for(int y=10; y<30; y++) for(int x=10; x<30; x++) rgb[y*w+x] = 0xc0c0c0;
		check(none(CardWindow68k.hcInk(rgb, w, h)), "a light grey area stays white, edges too");
		for(int y=0; y<h; y++) for(int x=0; x<w; x++) rgb[y*w+x] = grey(130+x*3);
		check(none(CardWindow68k.hcInk(rgb, w, h)), "a grey ramp lighter than half grey stays white");
		java.util.Arrays.fill(rgb, 0xffffff);
		for(int y=0; y<h; y++){ rgb[y*w+5] = 0x80c0ff; rgb[y*w+9] = 0xffc0cb; rgb[y*w+13] = 0xffff80; } // 1-pixel colour lines
		for(int x=0; x<w; x++) rgb[20*w+x] = 0x90e090;
		check(none(CardWindow68k.hcInk(rgb, w, h)), "light colour lines stay white");
		java.util.Random random = new java.util.Random(7);
		for(int i=0; i<rgb.length; i++){ int r = 150+random.nextInt(106), g = 150+random.nextInt(106); rgb[i] = r<<16|g<<8|(r+g)/4; }
		boolean[] k = CardWindow68k.hcInk(rgb, w, h);
		int n = 0; for(boolean v : k) if(v) n++;
		check(n==0, "a light coloured picture stays white: "+n+" black pixels");
		java.util.Arrays.fill(rgb, 0xffffff);
		rgb[5*w+5] = 0x800000;
		check(CardWindow68k.hcInk(rgb, w, h)[5*w+5], "a dark colour is black");
	}

	/** A card that is 1-bit already (HyperCard's pictures, a pattern) is the same in the copy. */
	static void oneBitPicturesAsTheyAre(){
		int w = 32, h = 16;
		int[] rgb = new int[w*h];
		for(int y=0; y<h; y++) for(int x=0; x<w; x++) rgb[y*w+x] = ((x^y)&1)==0 || x%7==0 ? 0 : 0xffffff;
		boolean[] k = CardWindow68k.hcInk(rgb, w, h);
		boolean same = true;
		for(int i=0; i<rgb.length; i++) if(k[i]!=(rgb[i]==0)) same = false;
		check(same, "a 1-bit pattern is the same in the copy");
	}

	/** A list field's selected line in the host's highlight with its text, inside the field: black with the text (HyperCard's
	 *  inverted line; ColorizeHC Technical Scripts' drawing-mode list showed no selection). The same colour outside the field
	 *  (a picture's light blue) and without a field stays white. */
	static void selectionInFieldsIsBlack(){
		int w = 120, h = 40, hl = 0xa5cdff;
		int[] rgb = text("AdMax", new Font(Font.SANS_SERIF, Font.PLAIN, 12), 8, 26, w, h);
		for(int y=14; y<30; y++) for(int x=2; x<100; x++) if(rgb[y*w+x]==0xffffff) rgb[y*w+x] = hl; // the line's highlight under its text
		for(int y=2; y<10; y++) for(int x=104; x<118; x++) rgb[y*w+x] = hl; // the same colour outside the field
		java.util.List<int[]> fields = java.util.List.of(new int[]{10, 0, 34, 102});
		boolean[] k = CardWindow68k.hcInk(rgb, w, h, hl, fields);
		boolean all = true; for(int y=14; y<30; y++) for(int x=2; x<100; x++) if(!k[y*w+x]) all = false;
		check(all, "the selected line and its text are black in the copy");
		check(!k[5*w+110], "the highlight's colour outside a field stays white");
		check(!CardWindow68k.hcInk(rgb, w, h)[20*w+50], "without the highlight given the line stays white");
		check(!CardWindow68k.hcInk(rgb, w, h, hl, fields)[12*w+50], "the field above the line stays white");
	}

	static int[] text(String s, Font font, float x, float baseline, int w, int h){
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		g.setColor(Color.white); g.fillRect(0, 0, w, h);
		g.setColor(Color.black);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setFont(font);
		g.drawString(s, x, baseline);
		g.dispose();
		int[] rgb = image.getRGB(0, 0, w, h, null, 0, w);
		for(int i=0; i<rgb.length; i++) rgb[i] &= 0xffffff;
		return rgb;
	}
	/** The middle one of three equal rows of these greys (a vertical stroke's cross-section). */
	/** The glyphs' outline filled anti-aliased at {@code x} (a fractional position, which drawString rounds on some systems). */
	static int[] outline(String s, Font font, float x, float baseline, int w, int h){
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		g.setColor(Color.white); g.fillRect(0, 0, w, h);
		g.setColor(Color.black);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.fill(font.createGlyphVector(g.getFontRenderContext(), s).getOutline(x, baseline));
		g.dispose();
		int[] rgb = image.getRGB(0, 0, w, h, null, 0, w);
		for(int i=0; i<rgb.length; i++) rgb[i] &= 0xffffff;
		return rgb;
	}
	static boolean[] line(int... greys){
		int w = greys.length;
		int[] rgb = new int[w*3];
		for(int y=0; y<3; y++) for(int i=0; i<w; i++) rgb[y*w+i] = grey(greys[i]);
		return java.util.Arrays.copyOfRange(CardWindow68k.hcInk(rgb, w, 3), w, 2*w);
	}
	static int grey(int v){ v = Math.min(255, v); return v<<16|v<<8|v; }
	static int lum(int rgb){ return (((rgb>>16)&255)*30+((rgb>>8)&255)*59+(rgb&255)*11)/100; }
	static boolean none(boolean[] k){ for(boolean v : k) if(v) return false; return true; }
}
