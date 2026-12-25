import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import javax.swing.JTextArea;

/**
 * Shadow-style fields (ShadowFieldBorder): the frame and shadow where real HyperCard J-2.3 draws them (measured in the 68K VM:
 * frame around (left,top,right-2,bottom-2), a 2-pixel shadow along the right and bottom from 3 pixels in, the corners the shadow
 * leaves out not drawn), the field's colour only inside the frame, and a black shadow whatever the field's colour.
 */
public class ShadowFieldTest {
	static int checks;
	static void check(boolean ok, String label){ checks++; if(!ok) throw new AssertionError(label); }
	static String hex(int rgb){ return String.format("%06x", rgb&0xffffff); }
	static void pixel(BufferedImage img, int x, int y, int expected, String label){
		int actual = img.getRGB(x, y)&0xffffff;
		check(actual==(expected&0xffffff), label+" at ("+x+","+y+"): expected "+hex(expected)+" got "+hex(actual));
	}

	static final int UNTOUCHED = 0xff00ff;

	/** The border of a w×h shadow field at (0,0) drawn over UNTOUCHED. */
	static BufferedImage drawBorder(OField f, int w, int h){
		f.left = 0; f.top = 0; f.width = w; f.height = h;
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(new Color(UNTOUCHED)); g.fillRect(0, 0, w, h);
		new ShadowFieldBorder(f).paintBorder(new JTextArea(), g, 0, 0, w, h);
		g.dispose();
		return img;
	}

	static void geometry(){
		OField f = new OField(null, 1);
		f.style = 4;
		f.color = Color.BLACK;
		int w = 100, h = 40;
		BufferedImage img = drawBorder(f, w, h);
		for(int y=0; y<h; y++){
			for(int x=0; x<w; x++){
				boolean frame = (x<=w-3 && y<=h-3) && (x==0 || y==0 || x==w-3 || y==h-3);
				boolean shadow = (x>=w-2 && y>=3) || (y>=h-2 && x>=3);
				int expected = frame || shadow ? 0x000000 : UNTOUCHED;
				pixel(img, x, y, expected, frame ? "frame" : shadow ? "shadow" : "not drawn");
			}
		}
		check(ShadowFieldBorder.interior(w, h, 1).equals(new Rectangle(1, 1, w-4, h-4)), "the field's colour fills the inside of the frame");
		check(ShadowFieldBorder.interior(2*w, 2*h, 2).equals(new Rectangle(2, 2, 2*w-8, 2*h-8)), "inside of the frame at 2x");

		//the frame takes the field's colour, the shadow does not
		f.color = new Color(0x003399);
		img = drawBorder(f, w, h);
		pixel(img, 0, 0, 0x003399, "frame in the field's colour");
		pixel(img, w-1, h-1, 0x000000, "shadow stays a shadow");
	}

	static void insets(){
		OField f = new OField(null, 1);
		f.style = 4;
		f.width = 100; f.height = 40;
		JTextArea area = new JTextArea();
		area.setMargin(new Insets(1, 3, 1, 3));
		Insets in = new ShadowFieldBorder(f).getBorderInsets(area);
		check(in.left==3 && in.top==1, "text being edited starts at left+3 like the own drawing: "+in);
		check(in.right==7, "and wraps 4 pixels earlier for the shadow: "+in);
	}

	public static void main(String[] args){
		geometry();
		insets();
		System.out.println("Shadow field tests passed ("+checks+" checks).");
		System.exit(0);
	}
}
